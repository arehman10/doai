package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.regex.*;
import static doai.Json.*;

/** Local, signed-in client discovery and bounded, cancellable CLI execution. */
final class Provider {
    static final boolean WIN=System.getProperty("os.name").startsWith("Windows");
    static final Pattern MODEL=Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,75}");
    static final String DEFAULT="Default";
    static final Set<String> NAMES=Set.of("claude","codex");
    /** How long the model may think. More takes longer and uses more of the plan, so each step also waits longer. */
    enum Effort {
        LOW("low","Low effort",180),MEDIUM("medium","Medium effort",600),HIGH("high","High effort",1200),EXTRA("xhigh","Extra high effort",3000);
        /** The word both clients use, the words on screen and the longest wait for a reply in seconds. */
        final String flag,title;final int seconds;
        Effort(String flag,String title,int seconds){this.flag=flag;this.title=title;this.seconds=seconds;}
        @Override public String toString(){return title;}
    }
    static String title(String p){return p.equals("claude")?"Claude":"Codex";}
    static final class Failure extends IOException {
        private static final long serialVersionUID=1;
        Failure(String text){super(text);}
    }
    static boolean executable(Path p){return p.isAbsolute()&&!p.toString().startsWith("\\\\")&&Files.isRegularFile(p)&&Files.isExecutable(p);}
    static Path find(String p){
        if(!NAMES.contains(p))return null;
        String filename=p+(WIN?".exe":"");
        Path home=Path.of(System.getProperty("user.home"));
        Set<Path> candidates=new LinkedHashSet<>();
        String[] path=System.getenv().getOrDefault("PATH","").split(Pattern.quote(File.pathSeparator));
        if(WIN&&p.equals("codex")){
            for(String s:path)if(s.toLowerCase(Locale.ROOT).contains("windowsapps\\openai.codex_"))
                try{candidates.add(Path.of(s.replace("\"",""),filename));}catch(InvalidPathException ignored){}
            // Stata may have started without the app's private PATH entry.
            if(candidates.stream().noneMatch(Provider::executable)){
                try(var stream=ProcessHandle.allProcesses()){
                    stream.map(h->h.info().command().orElse("")).filter(s->s.toLowerCase(Locale.ROOT)
                        .matches(".*\\\\windowsapps\\\\openai\\.codex_[^\\\\]+\\\\app\\\\(?:resources\\\\)?(?:codex|chatgpt)\\.exe"))
                        .map(s->Path.of(s).getParent()).forEach(dir->candidates.add(
                            (dir.getFileName().toString().equalsIgnoreCase("resources")?dir:dir.resolve("resources")).resolve(filename)));
                }catch(SecurityException ignored){}
            }
        }
        if(!WIN){
            if(p.equals("codex"))for(String app:List.of("Codex","ChatGPT"))
                candidates.add(Path.of("/Applications",app+".app/Contents/Resources",filename));
            candidates.add(Path.of("/opt/homebrew/bin",filename));candidates.add(Path.of("/usr/local/bin",filename));
            candidates.add(Path.of("/usr/bin",filename));
        }
        candidates.add(home.resolve(".local/bin").resolve(filename));
        if(WIN&&p.equals("codex")&&System.getenv("APPDATA")!=null){
            Path base=Path.of(System.getenv("APPDATA"),"npm/node_modules/@openai/codex");
            for(Path d:List.of(base.resolve("node_modules/@openai/codex-win32-x64"),base))
                for(String sub:List.of("bin","codex"))candidates.add(d.resolve("vendor/x86_64-pc-windows-msvc").resolve(sub).resolve(filename));
        }
        for(String s:path)try{
            Path dir=Path.of(s.replace("\"",""));if(dir.isAbsolute())candidates.add(dir.resolve(filename));
        }catch(InvalidPathException ignored){}
        for(Path c:candidates)if(executable(c))return c;
        return null;
    }
    static String description(String p){
        Path exe=find(p);if(exe==null)return "Client unavailable. Local checks still work.";
        String path=Library.lower(exe.toString());
        if(p.equals("codex")&&(path.contains("openai.codex_")||path.contains(".app/contents/resources")))return "ChatGPT desktop client found";
        return (p.equals("claude")?"Claude Code":"Codex CLI")+" found";
    }
    static void clean(Map<String,String> env){
        env.keySet().removeIf(k->{
            String name=k.toUpperCase(Locale.ROOT);
            return name.startsWith("ANTHROPIC_")||name.startsWith("OPENAI_")||name.startsWith("CLAUDE_")||
                name.startsWith("CODEX_")&&!name.equals("CODEX_HOME")||name.equals("CLAUDECODE")||
                name.equals("BASH_ENV")||name.equals("NODE_OPTIONS")||name.equals("NODE_PATH")||
                name.endsWith("_API_KEY")||name.endsWith("_AUTH_TOKEN")||name.equals("AWS_SECRET_ACCESS_KEY");
        });
        env.put("NO_COLOR","1");
    }
    static List<String> arguments(String p,String model,Effort effort)throws Failure{
        if(!NAMES.contains(p)||!MODEL.matcher(model).matches())throw new Failure("Select a provider and a valid model.");
        List<String> a=new ArrayList<>();
        if(p.equals("codex")){
            Collections.addAll(a,"exec","--ignore-user-config","--skip-git-repo-check","--ephemeral","--color","never","--sandbox","read-only","--json");
            for(String feature:List.of("shell_tool","apps","plugins","computer_use","hooks","image_generation","multi_agent"))
                Collections.addAll(a,"--disable",feature);
            for(String setting:List.of("approval_policy=never","web_search=disabled","project_doc_max_bytes=0","model_reasoning_effort="+effort.flag))
                Collections.addAll(a,"-c",setting);
            Collections.addAll(a,"--output-schema","format.json");
        }else Collections.addAll(a,"-p","--safe-mode","--permission-mode","dontAsk","--tools","","--strict-mcp-config",
            "--disallowedTools","mcp__*","--disable-slash-commands","--no-session-persistence",
            "--output-format","stream-json","--verbose","--include-partial-messages","--effort",effort.flag);
        if(!DEFAULT.equals(model))Collections.addAll(a,"--model",model);
        if(p.equals("codex"))a.add("-");
        return a;
    }
    /** Claude Code wraps each piece of an answer in a few hundred characters, so a long review streams far more than its text. */
    static final int REPLY=60_000_000,LINE=1_500_000,TAIL=1_000_000;
    static final class Cancellation {
        private volatile boolean cancelled;
        private volatile Process running;
        void cancel(){
            cancelled=true;
            Process process=running;
            if(process!=null)Background.IO.execute(()->terminate(process));
        }
        void check()throws Failure{
            if(cancelled||Thread.currentThread().isInterrupted())throw new Failure("Cancelled. A request already sent may count toward usage.");
        }
        boolean cancelled(){return cancelled;}
    }
    private static void terminate(Process process){
        if(!process.isAlive())return;
        try{process.descendants().forEach(child->{try{child.destroyForcibly();}catch(RuntimeException ignored){}});}
        catch(RuntimeException ignored){}
        process.destroyForcibly();
    }
    static final class Output {
        final int exit;
        final String out,err;
        Output(int exit,String out,String err){this.exit=exit;this.out=out;this.err=err;}
    }
    static String drain(InputStream input,int max,Consumer<String> receive)throws IOException{
        StringBuilder all=new StringBuilder();long total=0;
        try(Reader r=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            char[] buf=new char[4096];int n;StringBuilder part=new StringBuilder();
            while((n=r.read(buf))>=0){
                total+=n;if(total>max)throw new Failure("The client response exceeded the safe size limit.");
                all.append(buf,0,n);
                // The receiver has read each line already. Keep the end, where a failure is explained.
                if(receive!=null&&all.length()>2*TAIL)all.delete(0,all.length()-TAIL);
                if(receive!=null)for(int i=0;i<n;i++){
                    if(buf[i]=='\n'){
                        if(part.length()>0)receive.accept(part.toString());
                        part.setLength(0);
                    }else if(buf[i]!='\r'&&part.length()<=LINE)part.append(buf[i]);
                }
            }
            if(part.length()>0)receive.accept(part.toString());
        }
        return all.toString();
    }
    static Output run(Path exe,List<String> args,Path folder,Cancellation cancel,String prompt,int timeout,Consumer<String> receive)throws Exception{
        cancel.check();
        List<String> cmd=new ArrayList<>();cmd.add(exe.toString());cmd.addAll(args);
        ProcessBuilder pb=new ProcessBuilder(cmd).directory(folder.toFile());clean(pb.environment());
        Process child;
        try{child=pb.start();}
        catch(IOException e){throw new Failure("Could not start the installed client. Verify it can run in a terminal.");}
        cancel.running=child;
        Future<String> out=Background.IO.submit(()->drain(child.getInputStream(),REPLY,receive));
        Future<String> err=Background.IO.submit(()->drain(child.getErrorStream(),500_000,null));
        Future<?> writer=Background.IO.submit(()->{
            try(OutputStream stream=child.getOutputStream()){cancel.check();stream.write(prompt.getBytes(StandardCharsets.UTF_8));}
            return null;
        });
        try{
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);
            while(!child.waitFor(140,TimeUnit.MILLISECONDS)){
                cancel.check();
                if(out.isDone())out.get();if(err.isDone())err.get();
                if(System.nanoTime()>end)throw new Failure(timeout<60?"The client did not respond. Nothing sent.":
                    "No reply within "+timeout/60+" minutes. Choose a lower effort or select less code. The request may count toward usage.");
            }
            cancel.check();
            if(child.exitValue()==0)writer.get(3,TimeUnit.SECONDS);
            return new Output(child.exitValue(),out.get(4,TimeUnit.SECONDS),err.get(4,TimeUnit.SECONDS));
        }catch(ExecutionException|TimeoutException e){
            cancel.check();
            if(e.getCause() instanceof Failure)throw (Failure)e.getCause();
            throw new Failure("Could not finish reading the client response. No automatic retry.");
        }finally{
            cancel.running=null;
            terminate(child);
            out.cancel(true);err.cancel(true);writer.cancel(true);
        }
    }
    static String signIn(String p,Path exe,Path folder,Cancellation stop)throws Exception{
        boolean codex=p.equals("codex");
        Output result=run(exe,codex?List.of("login","status"):List.of("--safe-mode","auth","status","--json"),
            folder,stop,"",20,null);
        if(result.exit==0){
            if(codex&&Library.lower(result.out+result.err).contains("logged in using chatgpt"))return "ChatGPT";
            if(!codex)try{
                Map<String,Object> status=object(result.out);
                if(Boolean.TRUE.equals(status.get("loggedIn"))&&"claude.ai".equals(status.get("authMethod"))&&"firstParty".equals(status.get("apiProvider"))){
                    String plan=str(status.get("subscriptionType"));
                    return "Claude "+(plan.matches("[a-zA-Z]{1,20}")?plan.substring(0,1).toUpperCase(Locale.ROOT)+plan.substring(1):"subscription");
                }
            }catch(IllegalArgumentException ignored){}
        }
        throw new Failure("Could not confirm a subscription sign-in. No code sent. Check "+(codex?"codex login":"claude auth login")+".");
    }
    static void cleanDirectory(Path folder){
        // Only discard files the client created inside this job's fresh scratch folder. Never follow links.
        try(var walk=Files.walk(folder)){
            for(Path p:walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);
        }catch(IOException ignored){}
    }
    static List<String> models(String p){
        if(p.equals("claude"))return List.of(DEFAULT,"sonnet","opus","haiku");
        List<String> options=new ArrayList<>();options.add(DEFAULT);
        Path exe=find("codex");if(exe==null)return options;
        Path folder=null;
        try{
            folder=Files.createTempDirectory("doai-models-");
            var out=run(exe,List.of("debug","models","--bundled"),folder,new Cancellation(),"",8,null);
            if(out.exit==0)usual=catalogue(object(out.out),options);
        }catch(Exception ignored){}finally{if(folder!=null)cleanDirectory(folder);}
        return options;
    }
    private static volatile String usual="";
    /** Add the models that Codex offers. The result is the one it takes when none is chosen: the first by priority. */
    static String catalogue(Map<String,Object> data,List<String> options){
        String first="";long best=Long.MAX_VALUE;
        for(Object item:list(data.get("models"))){
            var m=map(item);String id=str(m.get("slug"));
            if(!"list".equals(m.get("visibility"))||!MODEL.matcher(id).matches())continue;
            if(!options.contains(id))options.add(id);
            if(m.get("priority") instanceof Long&&(long)m.get("priority")<best){best=(long)m.get("priority");first=id;}
        }
        return first;
    }
    /** Codex does not say which model answered, so say what is known and no more. */
    static String unreported(String p,String requested){
        if(!DEFAULT.equals(requested))return "Requested "+requested;
        String known=p.equals("codex")?usual:"";
        return known.isEmpty()?"Client default · model unreported":title(p)+" default, normally "+known;
    }
}
