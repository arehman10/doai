package doai;

import java.awt.GraphicsEnvironment;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;
import static java.util.concurrent.TimeUnit.*;

/** One warm worker per Stata session. Command input is a private pipe from the Java plugin. */
public final class Main {
    static final String VERSION="1.2.0";
    static final ExecutorService IO=Background.IO;
    static final class Request {
        final String action,provider,version;
        final boolean portable;
        boolean published;
        final Path file,reply,output,control,manifest,dataRoot,dictionary;
        final boolean quick,replace,current;
        final Path cwd;
        final Set<String> ignore;
        static Path resolve(Path cwd,String s){return s.isEmpty()?null:cwd.resolve(s).toAbsolutePath().normalize();}
        final String problem;
        final List<Path> roots=new ArrayList<>();
        Request(DataInputStream in)throws IOException{
            String protocol=in.readUTF();
            current=protocol.equals("doai/3");
            if(!current&&!protocol.equals("doai/2")&&!protocol.equals("doai/1"))throw new IOException("Unexpected DoAI bridge version.");
            action=in.readUTF();provider=in.readUTF();portable=!in.readUTF().isEmpty();
            // Read the complete request before interpreting any path. A bad filename must
            // leave the next request aligned and an open editor's unsaved draft alive.
            String input=in.readUTF(),report=in.readUTF(),directory=in.readUTF();version=in.readUTF();
            String[] folders=new String[5];
            for(int i=0;i<folders.length;i++)folders[i]=in.readUTF();
            String rules=current?in.readUTF():"";
            boolean scan=action.equals("scan"),metadata=scan&&!protocol.equals("doai/1");
            String save=scan?in.readUTF():"",stop=scan?in.readUTF():"";
            String list=metadata?in.readUTF():"",data=metadata?in.readUTF():"",book=metadata?in.readUTF():"";
            quick=metadata&&!in.readUTF().isEmpty();
            replace=scan&&current&&!in.readUTF().isEmpty();
            Set<String> codes=Set.of();String wrong="",field="temporary reply";
            Path response=null,base=null,source=null,csv=null,signal=null,checksums=null,root=null,dict=null;
            try{
                response=Path.of(report).toAbsolutePath().normalize();
                field="working directory";base=Path.of(directory);
                field="using";source=resolve(base,input);
                field="Stata command folder";
                for(String s:folders)roots.add(s.isEmpty()?Path.of(".doai-unused"):Path.of(s).toAbsolutePath().normalize());
                if(scan){
                    field="saving()";csv=resolve(base,save);
                    field="temporary control";signal=Path.of(stop).toAbsolutePath().normalize();
                    field="manifest()";checksums=resolve(base,list);
                    field="root()";root=resolve(base,data);
                    field="dictionary()";dict=resolve(base,book);
                }
                codes=Rules.parse(rules);
            }catch(InvalidPathException e){wrong="Invalid path for "+field+". Check the folder and filename.";}
            catch(IllegalArgumentException e){wrong=e.getMessage();}
            reply=response;cwd=base;file=source;output=csv;control=signal;manifest=checksums;dataRoot=root;dictionary=dict;
            ignore=codes;problem=wrong;
        }
        void report(String header,String message)throws IOException{
            if(reply==null)throw new IOException("Invalid temporary reply path.");
            if(Files.exists(reply,LinkOption.NOFOLLOW_LINKS))throw new IOException("The response path is already in use.");
            Path tmp=Files.createTempFile(reply.getParent(),".doai-",".part");
            try{
                Files.writeString(tmp,header+"\n"+message.stripTrailing()+"\n",StandardCharsets.UTF_8);
                Files.move(tmp,reply,StandardCopyOption.ATOMIC_MOVE);
                published=true;
            }finally{Files.deleteIfExists(tmp);}
        }
        /** The command file and this package can be from different releases until Stata restarts. */
        String extra(long value){return current?" "+value:"";}
        void reply(boolean ok,boolean running,String message)throws IOException{
            report((ok?"0":"1")+" 0 0 0 0 "+(running?"1":"0")+" 0 0"+extra(0),message);
        }
        /** A short title alone can lose the condition under which an edit is appropriate. */
        private static final Set<String> CONTEXT=Set.of("REPEAT","STORAGE","MISS","CHAIN","OVERWRITE","FALLBACK",
            "IMPORTTYPE","REGEXCAP","PRESERVE","ORDER","VCE","DATEUNIT","SEED","OVERLAP","SCALE","CODEORDER",
            "DELIM","LANG","LIMIT","UNKNOWN","IGNORE","BARE");
        void result(Document d,List<Finding> findings,int ignored,boolean running,long elapsed)throws IOException{
            int errors=0,warnings=0;
            for(Finding f:findings){if(f.level==Finding.Level.ERROR)errors++;if(f.level==Finding.Level.WARNING)warnings++;}
            StringBuilder s=new StringBuilder("DoAI  |  ").append(d.name).append("  |  ").append(d.count()).append(" lines  |  ")
                .append(errors).append(errors==1?" error, ":" errors, ").append(warnings).append(warnings==1?" warning, ":" warnings, ")
                .append(findings.size()-errors-warnings).append(findings.size()-errors-warnings==1?" note":" notes")
                .append(ignored>0?", "+ignored+" ignored\n":"\n");
            if(findings.isEmpty())s.append("No issues found by local checks. The code was not run.\n");
            for(int i=0;i<Math.min(150,findings.size());i++){
                Finding f=findings.get(i);
                s.append("Line ").append(f.line).append("  ").append(f.level.label()).append(" ").append(f.code).append("  ").append(f.title).append('\n');
                if(f.code.equals("EQ")&&f.detail.startsWith(Checks.UPDATE_CAUTION)){
                    s.append("    ").append(Checks.UPDATE_CAUTION).append('\n');
                }else if(CONTEXT.contains(f.code)){
                    // Never print a copyable fragment when the qualification would be cut off.
                    if(f.detail.isBlank()||f.detail.length()>1000){
                        s.append("    Review this finding in Checks before editing.\n");
                        continue;
                    }
                    s.append("    ").append(f.detail.replace('\r',' ').replace('\n',' ')).append('\n');
                }
                if(!f.fix.isEmpty()&&f.fix.length()<=220)s.append("    Suggestion   ").append(f.fix).append('\n');
                else if(f.code.equals("SSC")||f.code.equals("BUNDLED")){
                    String lookup=Checks.lookup(d.text.substring(f.start,f.end));
                    if(f.detail.endsWith(lookup))s.append("   ").append(lookup).append('\n');
                }
            }
            if(findings.size()>150)s.append("Showing the first 150 findings. Open the Checks tab for the full list.");
            int first=findings.isEmpty()?0:findings.get(0).line;
            report("0 "+findings.size()+" "+errors+" "+warnings+" "+d.count()+" "+(running?1:0)+" "+first+" "+(elapsed/1000)+extra(ignored),s.toString());
        }
    }
    static final class Index {
        volatile Library current;
        volatile String notice="";
        private List<Path> paths=List.of();
        private String version="";
        private CompletableFuture<Library> load;
        private boolean fetching;
        private long lastCheck;
        synchronized void prepare(Request r){
            if(load==null||!paths.equals(r.roots)||!version.equals(r.version)){
                paths=List.copyOf(r.roots);version=r.version;
                start();
            }else if(current!=null&&System.nanoTime()-current.created>MINUTES.toNanos(5)&&load.isDone())start();
        }
        synchronized void start(){
            List<Path> p=paths;String v=version;
            var future=CompletableFuture.supplyAsync(()->new Library(p,v),IO);load=future;
            future.thenAccept(db->{synchronized(this){if(load==future)current=db;}});
        }
        Library get(){
            CompletableFuture<Library> future;
            synchronized(this){future=load;}
            Library db=future.join();
            synchronized(this){if(load==future)current=db;}
            return db;
        }
        synchronized void tick(){
            if(current!=null&&System.nanoTime()-current.created>MINUTES.toNanos(5)&&load.isDone())start();
            refresh(false);
        }
        synchronized void refresh(boolean manual){
            if(fetching||!manual&&lastCheck!=0&&System.nanoTime()-lastCheck<HOURS.toNanos(6))return;
            lastCheck=System.nanoTime();
            if(!manual&&!Catalogue.stale())return;
            fetching=true;notice="Updating public command names…";
            if(manual)start();
            IO.execute(()->{
                try{
                    var catalog=Catalogue.refresh(Catalogue::download,Catalogue.cache);
                    synchronized(this){start();}
                    notice="Command index updated   ·   "+Json.str(catalog.get("date"));
                }catch(Exception e){notice="Update unavailable. Local command names remain available.";}
                finally{synchronized(this){fetching=false;}}
            });
        }
    }
    final long host;
    final Index index=new Index();
    final Map<String,Panel> panels=new ConcurrentHashMap<>();
    final Checks.Engine checks=new Checks.Engine();
    volatile Windows windows;
    /** Stata's working folder at the last doai command. */
    volatile Path home;
    private boolean tried;
    Main(long host){this.host=host;}
    static boolean nativePlatform(){return Background.nativePlatform();}
    synchronized Windows windows(){
        if(!tried){
            tried=true;
            if(nativePlatform())try{windows=new Windows(new WinApi(),host);}catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
        }
        return windows;
    }
    static String message(Throwable e){
        // Both UI tasks and asynchronous scans can wrap a user-facing error.
        for(int depth=0;depth<8&&(e instanceof CompletionException||e instanceof ExecutionException)&&e.getCause()!=null;depth++)
            e=e.getCause();
        if((e instanceof Windows.Unavailable||e instanceof IOException||e instanceof IllegalArgumentException)&&e.getMessage()!=null)
            return e.getMessage().replace('\n',' ').replace('\r',' ');
        return "DoAI could not complete the request. Try doai status or doai check using a saved do-file.";
    }
    static <T> T onUI(Callable<T> action)throws Exception{
        if(SwingUtilities.isEventDispatchThread())return action.call();
        FutureTask<T> task=new FutureTask<>(action);SwingUtilities.invokeLater(task);
        try{return task.get(5,SECONDS);}catch(TimeoutException e){task.cancel(false);throw new IOException("The panel is busy. Finish any open dialog and try again.");}
    }
    /** On a busy computer the editor answers late. Ask again for a while before the command gives up. */
    static <T> T patient(Callable<T> action,long millis)throws Exception{
        long end=System.nanoTime()+MILLISECONDS.toNanos(millis);
        while(true)try{return action.call();}
        catch(Windows.Unavailable e){if(!Document.BUSY.equals(e.getMessage())||System.nanoTime()>end)throw e;Thread.sleep(40);}
    }
    void command(Request r)throws Exception{
        if(!r.problem.isEmpty())throw new IllegalArgumentException(r.problem);
        if(r.cwd.isAbsolute())home=r.cwd.normalize();
        boolean portable=r.portable||!nativePlatform();
        if(r.action.equals("stop")){
            boolean kept=false;
            for(Panel p:List.copyOf(panels.values()))if(!r.portable||p.portable){
                if(!onUI(()->p.close(false)))kept=true;
            }
            r.reply(!kept,!panels.isEmpty(),kept?"Save the draft in DoAI or close its window before stopping. Unsaved changes were kept.":"DoAI stopped.");
            return;
        }
        index.prepare(r);
        if(r.action.equals("scan")){
            if(!r.provider.isEmpty()&&!r.quick&&r.manifest==null&&r.dictionary==null)
                throw new IOException("Restart Stata to load the updated metadata options.");
            var scan=new Scan(r.file,r.output,r.control,index.get(),r.manifest,r.dataRoot,r.dictionary,r.quick,r.replace,r.ignore);
            String result=scan.run();
            r.report("0 "+scan.findings+" "+scan.errors+" "+scan.warnings+" "+scan.lines+" 0 "+scan.files+" "+
                     (scan.nanos/1000)+" "+scan.skipped+" "+scan.extended+" "+scan.hashed+" "+scan.mismatches+
                     " "+scan.absent+" "+scan.blocked+" "+scan.definitions+r.extra(scan.ignored),result);
            return;
        }
        if(r.action.equals("refresh")){index.refresh(true);r.reply(true,!panels.isEmpty(),"DoAI is refreshing installed help and public command names in the background. See doai status.");return;}
        if(!portable&&r.file==null&&!r.action.equals("status")&&windows()==null)portable=true;
        String key=(portable?"draft":"native")+(r.file==null?"":"/"+r.file);
        Panel existing=panels.get(key);
        boolean running=existing!=null;
        if(r.action.equals("status")){
            Library db=index.get();
            String status="DoAI "+VERSION+"  |  Stata "+r.version+"  |  Java "+Runtime.version().feature()+"\n"+
                (portable?"Portable editor":"Windows editor")+"  |  "+(running?"Connected":"No panel for this target")+"  |  "+panels.size()+" open\n"+
                db.help.size()+" help topics, "+db.aliases.size()+" aliases, "+db.ado.size()+" local commands, "+db.community.size()+" community names ("+db.date+")\n"+
                "Codex    "+Agent.installed("codex")+"\nClaude   "+Agent.installed("claude")+"\n"+
                "Encrypted history    "+History.ROOT+"\n"+index.notice;
            r.reply(true,running,status);return;
        }
        if(r.action.equals("check")||r.action.equals("next")||r.action.equals("previous")){
            Document d;
            if(r.file!=null)d=Document.file(r.file);
            else if(portable){
                if(existing==null)throw new IOException("Open a draft with doai, portable or specify a saved file with using.");
                d=onUI(existing::snapshot);
            }else d=patient(()->windows.read(true),2000);
            Library db=index.get();
            long t=System.nanoTime();checks.home=home;
            List<Finding> rows=checks.check(db,d,r.ignore);
            long elapsed=System.nanoTime()-t;
            if(r.action.equals("check"))r.result(d,rows,checks.ignored,running,elapsed);
            else{
                int n=Finding.nextLine(rows,d.line(d.start),r.action.equals("previous"));
                boolean ok=n==0||(portable?onUI(()->existing.jump(d,n)):patient(()->windows.go(d,n),2000));
                r.reply(ok,running,n==0?"No local findings.":ok?"DoAI   Line "+n+"   "+rows.stream().filter(f->f.line==n).findFirst().get().title:"The document changed. Try again.");
            }
            return;
        }
        if(GraphicsEnvironment.isHeadless())throw new IOException("A display is required. For a saved file use doai check using.");
        if(r.file!=null)Document.file(r.file);
        final boolean soft=portable;
        String action=r.action;
        if(action.equals("demo")&&!soft)action="watch";
        final String intent=action;
        onUI(()->{
            Panel p=existing;
            if(p==null){
                p=new Panel(this,key,soft,r.file);
                panels.put(key,p);
            }
            p.open(intent,r.provider);return true;
        });
        index.refresh(false);
        r.reply(true,true,"");
    }
    void finish(){
        for(Panel p:List.copyOf(panels.values()))try{onUI(()->p.close(false));}catch(Exception ignored){}
        if(panels.isEmpty())System.exit(0);
    }
    volatile boolean ended;
    void loop()throws IOException{
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(System.in))){
            while(true){
                Request r;
                try{r=new Request(input);}catch(EOFException end){break;}
                try{command(r);}catch(Exception|LinkageError|StackOverflowError|OutOfMemoryError e){
                    try{r.reply(false,!panels.isEmpty(),message(e));}catch(IOException|RuntimeException ignored){}
                }
                // A published error report also counts as a reply. Older bridges skip either byte.
                if(r.current){System.out.write(r.published?1:2);System.out.flush();}
            }
        }finally{ended=true;finish();}
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=1)return;
        long pid=Long.parseLong(args[0]);
        ProcessHandle parent=ProcessHandle.current().parent().orElseThrow();
        if(pid!=parent.pid())return;
        // Compile the patterns while the command folders are being read.
        IO.execute(Checks::ready);
        Main app=new Main(pid);
        parent.onExit().thenRun(()->{if(!app.ended){app.ended=true;app.finish();}});
        app.loop();
    }
}
