import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.jar.*;

/**
 * Keep the installed JAR free for Stata updates. Read it once, close it,
 * then use only the classes and resources of this package in this worker.
 */
public final class DoaiWorker extends ClassLoader {
    private final Map<String,byte[]> contents=new HashMap<>();
    private DoaiWorker(Path path)throws IOException{
        super(ClassLoader.getPlatformClassLoader());
        try(JarFile jar=new JarFile(path.toFile())){
            Enumeration<JarEntry> entries=jar.entries();long total=0;
            while(entries.hasMoreElements()){
                JarEntry item=entries.nextElement();String key=item.getName();
                if(!(key.matches("doai/[A-Za-z0-9_$]+[.]class")||key.equals("doai_practice.do")||key.equals("doai_community.json")))continue;
                long n=item.getSize();
                if(n<0||n>8_000_000||(total+=n)>32_000_000)throw new IOException("Unexpected package size.");
                try(InputStream in=jar.getInputStream(item)){
                    byte[] data=in.readNBytes((int)n+1);
                    if(data.length!=n||contents.put(key,data)!=null)throw new IOException("Invalid package entry.");
                }
            }
        }
    }
    @Override protected Class<?> findClass(String name)throws ClassNotFoundException{
        byte[] b=contents.get(name.replace('.','/')+".class");
        if(b==null)throw new ClassNotFoundException(name);
        return defineClass(name,b,0,b.length);
    }
    @Override public InputStream getResourceAsStream(String name){
        byte[] b=contents.get(name);
        return b==null?super.getResourceAsStream(name):new ByteArrayInputStream(b);
    }
    private static void remove(Path folder){
        for(String name:new String[]{"DoaiBridge.class","DoaiWorker.class","owner",""})
            try{Files.deleteIfExists(folder.resolve(name));}catch(IOException ignored){}
    }
    /** Stata can load the bridge from this folder at any time while it is open, for example after "discard". */
    private static void clean(Path folder,ProcessHandle stata){
        try{stata.onExit().get(5,TimeUnit.SECONDS);}catch(Exception stillOpen){return;}
        remove(folder);
    }
    /** Remove folders of Stata sessions that ended while no worker was running. */
    private static void sweep(Path temp){
        try(DirectoryStream<Path> old=Files.newDirectoryStream(temp,"*-doai-bridge")){
            for(Path folder:old)try{
                long stata=Long.parseLong(Files.readString(folder.resolve("owner")));
                if(ProcessHandle.of(stata).isEmpty())remove(folder);
            }catch(IOException|RuntimeException unknown){}
        }catch(IOException|RuntimeException unavailable){}
    }
    public static void main(String[] args)throws Exception{
        ProcessHandle stata=ProcessHandle.current().parent().orElseThrow();
        if(args.length!=1||stata.pid()!=Long.parseLong(args[0]))return;
        Path folder=Path.of(System.getProperty("java.class.path")).toAbsolutePath();
        if(folder.getFileName().toString().endsWith("-doai-bridge")){
            Files.writeString(folder.resolve("owner"),args[0]);
            Runtime.getRuntime().addShutdownHook(new Thread(()->clean(folder,stata)));
            Thread tidy=new Thread(()->sweep(folder.getParent()));tidy.setDaemon(true);tidy.start();
        }
        Path packagePath=Path.of(new DataInputStream(System.in).readUTF());
        DoaiWorker loader=new DoaiWorker(packagePath);
        Thread.currentThread().setContextClassLoader(loader);
        var entry=loader.loadClass("doai.Main").getMethod("main",String[].class);
        System.out.write(1);System.out.flush();
        entry.invoke(null,(Object)args);
    }
}
