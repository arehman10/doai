import com.stata.sfi.Macro;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Thin, session-scoped Stata Java plugin. Load this class from a directory,
 * so javacall never locks the installed JAR on Windows. Only a private pipe
 * connects Stata to the child. No shell, TCP port, source on the command line,
 * native access in Stata, or read of the dataset is needed.
 */
public final class DoaiBridge {
    private static Process worker;
    private static DataOutputStream stream;
    private static Path source;
    private static String home;
    private static long modified,bytes;
    private static final String[] keys={"action","provider","portable","using","report","pwd","ver","base","site","personal","plus","oldplace"};
    /** The file that the worker writes its reply to. Stata uses the name of a temporary file again, so a reply that
     *  comes too late would look like the reply to the next call. Each call has a name of its own here. */
    private static Path reply;
    private static long calls;
    // Each doai/3 request gets one byte in order, even after Stata stops waiting.
    private static long pending;
    private static final List<Path> late=new ArrayList<>();
    private static void closePipe(){
        if(stream!=null)try{stream.close();}catch(IOException ignored){}
        stream=null;worker=null;home=null;pending=0;
    }
    private static void start(Path jar)throws IOException{
        boolean win=System.getProperty("os.name").startsWith("Windows");
        Path java=Path.of(System.getProperty("java.home"),"bin",win?"javaw.exe":"java");
        long stamp=Files.getLastModifiedTime(jar).toMillis(),size=Files.size(jar);
        if(worker!=null&&worker.isAlive()&&jar.equals(source)&&stamp==modified&&size==bytes)return;
        closePipe();
        Path launchDir=Path.of(Macro.getLocal("dir")).toAbsolutePath().normalize();
        // Without the launchers, let the command extract them and call again.
        if(!Files.isRegularFile(launchDir.resolve("DoaiWorker.class")))throw new IOException();
        try{
            List<String> cmd=new ArrayList<>();
            cmd.add(java.toString());
            if(win&&Runtime.version().feature()>=21){
                if(Runtime.version().feature()==21)cmd.add("--enable-preview");
                cmd.add("--enable-native-access=ALL-UNNAMED");
                cmd.add("-Dsun.java2d.d3d=false");
            }
            // A single report is ready sooner, and a folder scan takes half the time, with the
            // quick compiler alone. An open panel repeats its checks, so it keeps the full one.
            if(List.of("check","scan","status").contains(Macro.getLocal("action")))cmd.add("-XX:TieredStopAtLevel=1");
            Collections.addAll(cmd,"-XX:+UseSerialGC","-Xms64m","-Xmx384m","-Dfile.encoding=UTF-8","-cp",launchDir.toString(),"DoaiWorker",Long.toString(ProcessHandle.current().pid()));
            ProcessBuilder launch=new ProcessBuilder(cmd).directory(launchDir.getParent().toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
            worker=launch.start();
            stream=new DataOutputStream(new BufferedOutputStream(worker.getOutputStream()));
            stream.writeUTF(jar.toString());stream.flush();
            // Wait only for class loading. Indexing, GUI and agent work stay on the worker.
            InputStream started=worker.getInputStream();
            long limit=System.nanoTime()+8_000_000_000L;
            while(started.available()==0&&worker.isAlive()&&System.nanoTime()<limit){
                try{Thread.sleep(1);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
            }
            if(started.available()==0||started.read()!=1)throw new IOException("The DoAI worker did not start.");
            source=jar;modified=stamp;bytes=size;home=Macro.getLocal("dir");
        }catch(IOException|RuntimeException ex){closePipe();throw ex;}
    }
    public static synchronized int send(String[] ignored){
        try{
            if(Runtime.version().feature()<11)throw new IOException();
            Path jar=Path.of(Macro.getLocal("jar")).toAbsolutePath().normalize();
            if(reply!=null)late.add(reply);
            late.removeIf(p->{try{return Files.deleteIfExists(p);}catch(IOException e){return false;}});
            reply=Path.of(Macro.getLocal("report")+"-"+ ++calls);
            Files.deleteIfExists(reply);
            ByteArrayOutputStream payload=new ByteArrayOutputStream();
            try(DataOutputStream data=new DataOutputStream(payload)){
                data.writeUTF("doai/3");
                for(String key:keys)data.writeUTF(key.equals("report")?reply.toString():Objects.toString(Macro.getLocal(key),""));
                data.writeUTF(Objects.toString(Macro.getLocal("ignore"),""));
                if("scan".equals(Macro.getLocal("action"))){
                    data.writeUTF(Objects.toString(Macro.getLocal("saving"),""));
                    data.writeUTF(Objects.toString(Macro.getLocal("control"),""));
                    for(String k:List.of("manifest","root","dictionary","quick","replace"))
                        data.writeUTF(Objects.toString(Macro.getLocal(k),""));
                }
            }
            start(jar);
            payload.writeTo(stream);stream.flush();pending++;
            Macro.setLocal("worker",Long.toString(worker.pid()));
            // This folder stays until Stata closes. The last worker removes it.
            Macro.setLocal("home",home);
            return 0;
        }catch(IOException|RuntimeException ex){
            closePipe();Macro.setLocal("worker","0");return 0;
        }
    }
    /** Wait up to 0.1 seconds for the reply, then return so Stata can notice Break. */
    public static synchronized int await(String[] ignored){
        Path wanted=Path.of(Macro.getLocal("report")),report=reply==null?wanted:reply;
        long start=System.nanoTime(),seen=0;
        boolean ready=false;
        try{
            while(!ready&&System.nanoTime()-start<100_000_000L){
                // Only a byte for this request can end the wait. Break leaves earlier replies in the pipe.
                int signal=worker==null?0:told(worker.getInputStream());
                if(signal==2){
                    // End this call even with an older command file. The process stays available.
                    reply=null;
                    Macro.setLocal("reportfailed","1");
                    Macro.setLocal("ready","0");
                    Macro.setLocal("worker","0");
                    return 0;
                }
                if(Files.isRegularFile(report)){
                    if(seen==0)seen=System.nanoTime();
                    ready=signal==1||System.nanoTime()-seen>50_000_000L;
                }else if(worker==null||!worker.isAlive())break;
                if(ready)break;
                // Most replies take 2 ms, but a 1 ms sleep inside Stata can take 10 or more.
                if(System.nanoTime()-start<6_000_000L)Thread.yield();else Thread.sleep(1);
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(IOException e){ready=Files.isRegularFile(report);}
        // The last reply can arrive just before the worker ends.
        if(!ready&&(worker==null||!worker.isAlive())){
            ready=Files.isRegularFile(report);
            if(!ready)Macro.setLocal("worker","0");
        }
        // Stata reads and erases the file that it named itself. A virus scanner can hold the new one for a moment.
        if(ready&&reply!=null)try{Files.move(reply,wanted,StandardCopyOption.REPLACE_EXISTING);reply=null;}catch(IOException e){ready=false;}
        Macro.setLocal("ready",ready?"1":"0");
        return 0;
    }
    private static int told(InputStream in)throws IOException{
        int signal=0;
        for(int n=in.available();n>0;n--){
            int b=in.read();
            if(b<0)break;
            if((b==1||b==2)&&pending>0&&--pending==0)signal=b;
        }
        return signal;
    }
}
