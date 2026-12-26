import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.atomic.*;

/**
 * Check many do-files and ado-files in one Java process, on several processors at once. Nothing is executed.
 *
 *   java tools/CheckMany.java [--jar=files/doai.jar] [--against=OLD.jar] [--edits=N] [--out=NEW.tsv]
 *                             [--ado=FOLDER;FOLDER] [--threads=N] [--limit=30] FILE FOLDER ...
 *
 * --jar      the version to check with: a JAR, or a folder with its classes and the two resource files
 * --against  a second version. Only the findings that differ are shown, - for this one and + for --jar
 * --edits    make N random edits in each file and compare the live checker, which remembers lines it has
 *            seen, with a new checker after each one. They must agree. --seed=N picks other edits
 * --out      save every finding (or every difference) as tab-separated text
 * --ado      folders with help files and ado-files, as Stata would list them. The default is no folder
 * --limit    seconds for one check of a file. A slower file is reported as HANG, and the others go on
 *
 * Each file is checked by itself, as in the editor. Use doai scan for the checks between files.
 * Exit code: 0 done, 1 a difference was found with --against or --edits, 2 a file crashed or did not finish,
 * 3 wrong input.
 */
public final class CheckMany {
    /** One version of DoAI. Its classes are package-private, so reach them by name. */
    static final class Version {
        final Object library;final Constructor<?> engine;final Method check,file,draft;final Field[] fields;final Field text;
        Version(Path code,List<Path> ado)throws Exception{
            var loader=new URLClassLoader(new URL[]{code.toUri().toURL()},ClassLoader.getPlatformClassLoader());
            Class<?> lib=loader.loadClass("doai.Library"),doc=loader.loadClass("doai.Document"),eng=loader.loadClass("doai.Checks$Engine"),row=loader.loadClass("doai.Finding");
            Constructor<?> make=lib.getDeclaredConstructor(List.class,String.class);make.setAccessible(true);library=make.newInstance(ado,"19");
            engine=eng.getDeclaredConstructor();engine.setAccessible(true);
            check=eng.getDeclaredMethod("check",lib,doc);check.setAccessible(true);
            file=doc.getDeclaredMethod("file",Path.class);file.setAccessible(true);
            draft=doc.getDeclaredMethod("draft",String.class,String.class,String.class,int.class,int.class);draft.setAccessible(true);
            text=doc.getDeclaredField("text");text.setAccessible(true);
            String[] names={"line","start","end","level","code","title","detail","fix"};fields=new Field[names.length];
            for(int i=0;i<names.length;i++){fields[i]=row.getDeclaredField(names[i]);fields[i].setAccessible(true);}
        }
        List<String> findings(Object engine,Object document)throws Exception{
            List<String> out=new ArrayList<>();
            for(Object f:(List<?>)check.invoke(engine,library,document)){
                StringBuilder s=new StringBuilder();
                for(Field x:fields)s.append(s.length()==0?"":"\t").append(String.valueOf(x.get(f)).replace("\\","\\\\").replace("\t","\\t").replace("\r","\\r").replace("\n","\\n"));
                out.add(s.toString());
            }
            return out;
        }
        List<String> findings(Path p)throws Exception{return findings(engine.newInstance(),file.invoke(null,p));}
    }
    static final class Outcome {
        final List<String> lines=new ArrayList<>();int found,checks;boolean different,broken;String skipped="";
    }
    static Version now,old;
    static int edits;
    static long seed=1;

    /** Lines only in a, marked -, and lines only in b, marked +. Repeated lines count. */
    static List<String> difference(List<String> a,List<String> b){
        List<String> left=new ArrayList<>(a),out=new ArrayList<>();
        List<String> more=new ArrayList<>();for(String s:b)if(!left.remove(s))more.add("+ "+s);
        for(String s:left)out.add("- "+s);
        out.addAll(more);return out;
    }
    static final String KEYS="=&|(){}\"`', x1.*/";
    static String change(String text,Random r){
        List<String> rows=new ArrayList<>(Arrays.asList(text.split("\n",-1)));int n=r.nextInt(rows.size());String row=rows.get(n);
        switch(r.nextInt(6)){
            case 0:if(rows.size()>1)rows.remove(n);break;
            case 1:rows.add(n,row);break;
            case 2:rows.add(n,rows.get(r.nextInt(rows.size())));break;
            case 3:rows.set(n,rows.get(r.nextInt(rows.size())));break;
            case 4:if(!row.isEmpty()){int k=r.nextInt(row.length());rows.set(n,row.substring(0,k)+row.substring(k+1));}break;
            default:int k=r.nextInt(row.length()+1);rows.set(n,row.substring(0,k)+KEYS.charAt(r.nextInt(KEYS.length()))+row.substring(k));
        }
        return String.join("\n",rows);
    }
    static String crash(String where,Throwable t){return "CRASH"+where+" "+t+(t.getStackTrace().length>0?" at "+t.getStackTrace()[0]:"");}
    /** The findings of one version. If it cannot read the file, or crashes, that is its answer. */
    static List<String> answer(Version v,Path p,Outcome out,String where)throws Exception{
        try{return v.findings(p);}catch(InvocationTargetException e){
            Throwable t=e.getCause();
            if(t instanceof IOException)return List.of("SKIPPED "+(t.getMessage()==null?"Cannot read file.":t.getMessage()));
            out.broken=true;return List.of(crash(where,t));
        }
    }
    static boolean skipped(List<String> rows){return rows.size()==1&&rows.get(0).startsWith("SKIPPED ");}
    /** Check one file. Alive starts the clock again, so the time limit is for one check and not for all checks of a file. */
    static Outcome look(Path p,int id,Runnable alive){
        Outcome out=new Outcome();int i=0;
        try{
            if(edits==0){
                List<String> rows=answer(now,p,out,old==null?"":" in --jar");
                if(old!=null)alive.run();
                List<String> before=old==null?rows:answer(old,p,out," in --against");
                if(skipped(rows)&&before.equals(rows)){out.skipped=rows.get(0);return out;}
                if(!skipped(rows)&&!out.broken)out.found=rows.size();
                if(old==null)out.lines.addAll(rows);
                else if(!before.equals(rows)){
                    List<String> d=difference(before,rows);out.different=true;
                    out.lines.addAll(d.isEmpty()?List.of("the same findings in another order"):d);
                }
                return out;
            }
            String text;
            try{text=(String)now.text.get(now.file.invoke(null,p));}
            catch(InvocationTargetException e){if(e.getCause() instanceof IOException){out.skipped="SKIPPED "+e.getCause().getMessage();return out;}throw e;}
            Object live=now.engine.newInstance();Random r=new Random(seed*1_000_003+id);
            for(i=1;i<=edits;i++){
                alive.run();text=change(text,r);Object d=now.draft.invoke(null,"edit","Draft",text,0,0);
                List<String> a=now.findings(now.engine.newInstance(),d);alive.run();List<String> b=now.findings(live,d);out.checks++;
                if(!a.equals(b)){out.different=true;out.lines.add("edit "+i+"  (- new checker, + live checker)");out.lines.addAll(difference(a,b));break;}
            }
        }catch(InvocationTargetException e){out.broken=true;out.lines.add(crash(i>0?" in edit "+i:"",e.getCause()));}
        catch(Exception|StackOverflowError e){out.broken=true;out.lines.add(crash(i>0?" in edit "+i:"",e));}
        return out;
    }
    /** Folders that Windows or Unix did not let us open. */
    static final List<Path> closed=new ArrayList<>();
    static List<Path> files(List<String> names)throws IOException{
        Set<Path> all=new LinkedHashSet<>();
        for(String name:names){
            Path root=Path.of(name).toAbsolutePath().normalize();List<Path> here=new ArrayList<>();
            if(!Files.exists(root))throw new IOException("Not found: "+root);
            if(Files.isRegularFile(root)&&!root.toString().toLowerCase(Locale.ROOT).matches("(?s).*\\.a?do"))throw new IOException("Not a do-file or ado-file: "+root);
            Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
                public FileVisitResult visitFile(Path p,BasicFileAttributes a){
                    String s=p.toString().toLowerCase(Locale.ROOT);
                    if(a.isRegularFile()&&(s.endsWith(".do")||s.endsWith(".ado")))here.add(p);
                    return FileVisitResult.CONTINUE;
                }
                public FileVisitResult visitFileFailed(Path p,IOException e){closed.add(p);return FileVisitResult.CONTINUE;}
            });
            Collections.sort(here);all.addAll(here);
        }
        return new ArrayList<>(all);
    }
    /** Each worker takes the next file. A worker that is stuck in one file is replaced, so the rest still finish. */
    static Outcome[] all(List<Path> files,int threads,int limit)throws InterruptedException{
        AtomicReferenceArray<Outcome> done=new AtomicReferenceArray<>(files.size());
        AtomicLongArray began=new AtomicLongArray(files.size());AtomicInteger next=new AtomicInteger(),left=new AtomicInteger(files.size());
        Runnable work=()->{
            for(int i;(i=next.getAndIncrement())<files.size();){
                int id=i;began.set(id,System.nanoTime());Outcome o=look(files.get(id),id,()->began.set(id,System.nanoTime()));
                if(!done.compareAndSet(i,null,o))return;
                left.decrementAndGet();
            }
        };
        for(int i=0;i<Math.min(threads,files.size());i++)start(work);
        while(left.get()>0){
            Thread.sleep(20);
            for(int i=0;i<Math.min(next.get(),files.size());i++)if(done.get(i)==null&&began.get(i)!=0&&System.nanoTime()-began.get(i)>limit*1_000_000_000L){
                Outcome o=new Outcome();o.broken=true;o.lines.add("HANG: one check took more than "+limit+" seconds");
                if(done.compareAndSet(i,null,o)){left.decrementAndGet();start(work);}
            }
        }
        Outcome[] out=new Outcome[files.size()];for(int i=0;i<out.length;i++)out[i]=done.get(i);return out;
    }
    static void start(Runnable work){Thread t=new Thread(null,work,"check",1<<20);t.setDaemon(true);t.start();}
    static int work(String[] args)throws Exception{
        Path jar=Path.of("files","doai.jar"),against=null,save=null;List<Path> ado=new ArrayList<>();List<String> names=new ArrayList<>();
        // Leave a processor for the person at the computer.
        int threads=Math.max(1,Runtime.getRuntime().availableProcessors()-1),limit=30;
        for(String a:args){
            String value=a.substring(a.indexOf('=')+1);
            if(a.startsWith("--jar="))jar=Path.of(value);
            else if(a.startsWith("--against="))against=Path.of(value);
            else if(a.startsWith("--edits=")){edits=Integer.parseInt(value);if(edits<1)throw new IOException("--edits needs a number above 0.");}
            else if(a.startsWith("--seed="))seed=Long.parseLong(value);
            else if(a.startsWith("--out="))save=Path.of(value);
            else if(a.startsWith("--ado="))for(String s:value.split(";")){if(!Files.isDirectory(Path.of(s)))throw new IOException("Not a folder: "+s);ado.add(Path.of(s));}
            else if(a.startsWith("--threads="))threads=Math.max(1,Integer.parseInt(value));
            else if(a.startsWith("--limit="))limit=Math.max(1,Integer.parseInt(value));
            else if(a.startsWith("--"))throw new IOException("Unknown option "+a);
            else names.add(a);
        }
        if(against!=null&&edits>0)throw new IOException("Use --against or --edits, not both.");
        for(Path p:against==null?List.of(jar):List.of(jar,against))if(!Files.exists(p))throw new IOException("Not found: "+p.toAbsolutePath());
        if(save!=null&&Files.exists(save))throw new IOException("Choose a new file for --out. This one exists: "+save);
        List<Path> files=files(names);if(files.isEmpty())throw new IOException("Name at least one do-file, ado-file or folder that has some.");
        long start=System.nanoTime();
        now=new Version(jar,ado);if(against!=null)old=new Version(against,ado);
        // Open the file first, so a wrong name does not cost the work.
        try(BufferedWriter out=save==null?null:Files.newBufferedWriter(save,StandardCharsets.UTF_8)){
            Outcome[] all=all(files,threads,limit);
            PrintStream screen=new PrintStream(new FileOutputStream(FileDescriptor.out),true,StandardCharsets.UTF_8);
            int shown=0,different=0,broken=0,skipped=0;long found=0,checks=0;
            for(int i=0;i<all.length;i++){
                Outcome o=all[i];found+=o.found;checks+=o.checks;if(o.different)different++;if(o.broken)broken++;
                if(!o.skipped.isEmpty()){skipped++;o.lines.add(o.skipped);}
                for(String s:o.lines){
                    if(out!=null)out.write(files.get(i)+"\t"+s+"\n");
                    if((out==null||o.different||o.broken)&&++shown<=200)screen.println(files.get(i).getFileName()+"  "+s.replace('\t',' '));
                }
            }
            for(Path p:closed)screen.println("Cannot open "+p);
            if(shown>200)screen.println("First 200 of "+shown+" lines shown. Use --out for all.");
            screen.printf(Locale.ROOT,"%d files, %s%d skipped, %d crashed or not finished, %.1f s on %d threads%n",files.size(),
                edits>0?checks+" random edits, "+different+" files where the two checkers differ, ":old!=null?different+" files with different findings, ":found+" findings, ",
                skipped,broken,(System.nanoTime()-start)*1e-9,threads);
            return broken>0?2:different>0?1:0;
        }
    }
    public static void main(String[] args)throws Exception{
        int code;
        try{code=work(args);}
        catch(FileSystemException e){System.err.println("Cannot open "+e.getMessage());code=3;}
        catch(IOException|IllegalArgumentException e){System.err.println(e.getMessage());code=3;}
        System.exit(code);
    }
}
