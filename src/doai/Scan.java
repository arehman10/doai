package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read local source and explicitly selected metadata. Never execute the project. */
final class Scan {
    private final Path root,control,output;
    private BasicFileAttributes originalOutput;
    private final Library library;
    private final Path manifest,dataRoot,dictionary;
    private final boolean quick,replace;
    private final Set<String> ignore;
    /** Comments that accept a finding also apply to what the project checks report later. */
    private final Map<String,Ignore> accepted=new HashMap<>();
    private Project project;
    private ProjectCommands near=ProjectCommands.NONE;
    /** From this many files on, several are checked at once. */
    int together=4;
    int extended,hashed,mismatches,absent,blocked,definitions;
    private final StringBuilder alerts=new StringBuilder();
    private final StringBuilder log=new StringBuilder();
    private BufferedWriter csv;
    long files,skipped,lines,findings,errors,warnings,ignored,nanos;
    private static final int DISPLAY=70;
    Scan(Path root,Path output,Path control,Library library){
        this(root,output,control,library,null,null,null,false);
    }
    Scan(Path root,Path output,Path control,Library library,Path manifest,Path dataRoot,Path dictionary,boolean quick){
        this(root,output,control,library,manifest,dataRoot,dictionary,quick,false,Set.of());
    }
    Scan(Path root,Path output,Path control,Library library,Path manifest,Path dataRoot,Path dictionary,boolean quick,boolean replace,Set<String> ignore){
        this.replace=replace;this.ignore=ignore;
        this.root=root;this.output=output;this.control=control;this.library=library;
        this.manifest=manifest;this.dataRoot=dataRoot;this.dictionary=dictionary;this.quick=quick;
    }
    private static boolean source(Path p){
        if(p.getFileName()==null)return false;
        String s=p.getFileName().toString().toLowerCase(Locale.ROOT);
        return s.endsWith(".do")||s.endsWith(".ado");
    }
    private static final String DETAIL_LEAD="Detail - ";
    private static String clean(String field){return clean(field,false);}
    private static String clean(String field,boolean detail){
        String x=field.replace('\r',' ').replace('\n',' ').replace('\t',' ');
        // A protective apostrophe in an explanation can look like part of a
        // literal name. Reserve the neutral lead even if the text starts with it.
        if(detail&&x.startsWith(DETAIL_LEAD))return DETAIL_LEAD+x;
        // Add one spreadsheet escape to the entire family, including names
        // already starting with a literal apostrophe. Never strip the prefix.
        for(int i=0;i<x.length();i++){
            char c=x.charAt(i);
            if(c=='\''||Character.isWhitespace(c)||Character.isSpaceChar(c)||Character.getType(c)==Character.FORMAT)continue;
            if("=+-@".indexOf(c)>=0)return (detail?DETAIL_LEAD:"'")+x;
            break;
        }
        return x;
    }
    /** Preserve distinct labels even on systems allowing line breaks in names. */
    private static String label(String file){
        return clean(file.replace("\\","\\\\").replace("\r","\\r").replace("\n","\\n").replace("\t","\\t"));
    }
    private void row(String... fields)throws IOException{
        if(csv==null)return;
        for(int i=0;i<fields.length;i++){
            if(i!=0)csv.write(',');
            String text=i==0?label(fields[i]):clean(fields[i],i==fields.length-1);
            csv.write('"');csv.write(text.replace("\"","\"\""));csv.write('"');
        }
        csv.write("\r\n");
    }
    void extra(String file,int line,int column,Finding.Level level,String code,String title,String detail)throws IOException{
        Ignore notes=accepted.get(file);
        if(ignore.contains(code)||notes!=null&&notes.covers(line,column,code)){ignored++;return;}
        findings++;extended++;
        if(level==Finding.Level.ERROR)errors++;
        if(level==Finding.Level.WARNING)warnings++;
        row(file,Integer.toString(line),Integer.toString(column),level.label(),code,title,detail);
        if(extended<=25)alerts.append(label(file)).append("  ").append(line).append("  [").append(code).append("] ").append(title)
            .append("\n    ").append(clean(detail,true)).append('\n');
    }
    void active()throws IOException{
        if(Thread.currentThread().isInterrupted()||control!=null&&!Files.isRegularFile(control,NOFOLLOW_LINKS))
            throw new IOException("The folder check was interrupted.");
    }
    static final class Conflict extends IOException {
        private static final long serialVersionUID=1L;
        Conflict(){super("The report destination is a scan input. Choose a different CSV file in saving().");}
    }
    /** A listed input remains an input even if absent. Check aliases only after the
     * caller has validated the path components without following links. */
    void protect(Path path,BasicFileAttributes attrs)throws IOException{
        if(output==null)return;
        if(output.toAbsolutePath().normalize().equals(path.toAbsolutePath().normalize()))throw new Conflict();
        if(originalOutput==null||attrs==null)return;
        Object key=originalOutput.fileKey();
        if(key==null||attrs.fileKey()==null?Files.isSameFile(output,path):key.equals(attrs.fileKey()))throw new Conflict();
    }
    /** Keep the original identity for literal calls, findings and suppressions. */
    private String relative(Path p){
        return (root.equals(p)?p.getFileName():root.relativize(p)).toString().replace(File.separatorChar,'/');
    }
    private void skip(Path path,String why)throws IOException{
        String file=relative(path);
        if(++skipped+files<=DISPLAY)log.append("Skipped  ").append(label(file)).append("  |  ").append(why).append('\n');
        row(file,"","","Skipped","SKIP",why,"");
    }
    /** One saved file, or the reason it was left out. */
    private static final class Checked {
        final Document doc;final Checks.Result result;final String problem;Project.Reader reader;
        Checked(Document d,Checks.Result r,String problem){doc=d;result=r;this.problem=problem;}
    }
    private Checked check(Path p,Project.Reader[] reader,boolean keep){
        Document d;
        try{
            if(!Files.isRegularFile(p,NOFOLLOW_LINKS))return new Checked(null,null,"File no longer available.");
            d=Document.file(p);
        }catch(IOException e){
            return new Checked(null,null,e.getClass()==IOException.class&&e.getMessage()!=null?e.getMessage():"Cannot read file.");
        }
        if(project!=null)reader[0]=project.new Reader(relative(p),d,keep);
        try{return new Checked(d,Checks.inspect(library,d,reader[0],ignore,near),null);}
        // One file that cannot be read this way must not cost the report on all the others.
        catch(CancellationException e){throw e;}
        catch(RuntimeException|StackOverflowError|OutOfMemoryError e){return unfinished(e);}
    }
    private static Checked unfinished(Throwable e){
        return new Checked(null,null,"The checks could not finish for this file ("+e.getClass().getSimpleName()+").");
    }
    /** What this file adds to the project. An error here also costs only this file, whether the files are read one by one or several at once. */
    private static Checked close(Checked c,Project.Reader reader){
        if(reader==null)return c;
        try{reader.release();}catch(CancellationException e){throw e;}catch(RuntimeException|StackOverflowError|OutOfMemoryError e){c=unfinished(e);}
        try{reader.finish();}catch(CancellationException e){throw e;}catch(RuntimeException|StackOverflowError|OutOfMemoryError e){c=unfinished(e);}
        return c;
    }
    private void record(Path p,Checked c)throws IOException{
        active();
        if(c.problem!=null){skip(p,c.problem);return;}
        String file=relative(p);Document d=c.doc;List<Finding> rows=c.result.rows;
        accepted.put(file,c.result.ignore);ignored+=c.result.ignored;
        files++;lines+=d.count();findings+=rows.size();
        if(files+skipped<=DISPLAY)log.append(String.format(Locale.ROOT,"%7d  %7d  %s%n",d.count(),rows.size(),label(file)));
        for(Finding f:rows){
            if(f.level==Finding.Level.ERROR)errors++;
            if(f.level==Finding.Level.WARNING)warnings++;
            row(file,String.valueOf(f.line),String.valueOf(f.start-d.lineStart(f.line)+1),f.level.label(),f.code,f.title,f.detail);
        }
    }
    private void traverse()throws IOException{
        active();
        if(Files.isRegularFile(root,NOFOLLOW_LINKS)&&source(root)){
            Project.Reader[] reader=new Project.Reader[1];
            near=ProjectCommands.around(root.toAbsolutePath().getParent(),false);
            Checked c=check(root,reader,false);
            record(root,close(c,reader[0]));return;
        }
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))
            throw new IOException("Choose a folder, a do-file or an ado-file with using.");
        List<Path> found=new ArrayList<>();Map<Path,String> unread=new HashMap<>();
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes attrs)throws IOException{
                active();
                if(!p.equals(root)&&(attrs.isOther()||attrs.isSymbolicLink()||
                    Set.of(".git",".hg",".svn").contains(p.getFileName().toString().toLowerCase(Locale.ROOT))))
                    return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFile(Path p,BasicFileAttributes attrs)throws IOException{
                if(source(p)&&attrs.isRegularFile()&&!attrs.isOther()&&!attrs.isSymbolicLink())found.add(p);
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFileFailed(Path p,IOException ex)throws IOException{
                if(p.equals(root))throw new IOException("Cannot open the selected folder.");
                if(source(p)||Files.isDirectory(p,NOFOLLOW_LINKS)){found.add(p);unread.put(p,"Cannot read this path.");}
                return FileVisitResult.CONTINUE;
            }
        });
        if(found.isEmpty())throw new IOException("No .do or .ado files found in the selected folder.");
        near=ProjectCommands.of(found,root);
        if(found.size()<together)for(Path p:found){
            active();
            if(unread.containsKey(p)){skip(p,unread.get(p));continue;}
            Project.Reader[] reader=new Project.Reader[1];
            Checked c=check(p,reader,false);
            record(p,close(c,reader[0]));
        }else parallel(found,unread);
    }
    /** Check several files at once and report them in folder order. The project checks need the files
     * in that order, so each reader keeps what it saw until the files before it are done. */
    private void parallel(List<Path> found,Map<Path,String> unread)throws IOException{
        int threads=Math.max(1,Math.min(8,Runtime.getRuntime().availableProcessors()-1));
        ExecutorService pool=Executors.newFixedThreadPool(threads,r->{Thread t=new Thread(r,"doai-scan");t.setDaemon(true);return t;});
        try{
            Deque<Future<Checked>> waiting=new ArrayDeque<>();Deque<Long> sizes=new ArrayDeque<>();int next=0;long held=0,dense=0;
            for(Path p:found){
                // A short queue keeps only a few documents in memory, and fewer if they are large. A file of
                // 100 KB can already have the most findings, and more than ten such files do not fit.
                while(next<found.size()&&waiting.size()<threads*3&&held<8L<<20&&dense<900_000){
                    Path q=found.get(next++);String why=unread.get(q);long size=0;
                    try{size=Math.min(Files.size(q),Document.LIMIT);}catch(IOException ignored){/* check() reports it. */}
                    sizes.add(size);held+=size;dense+=Math.min(size,100_000);
                    waiting.add(pool.submit(()->{
                        if(why!=null)return new Checked(null,null,why);
                        Project.Reader[] reader=new Project.Reader[1];
                        Checked c=check(q,reader,true);c.reader=reader[0];return c;
                    }));
                }
                Checked c=waiting.remove().get();long size=sizes.remove();held-=size;dense-=Math.min(size,100_000);
                record(p,close(c,c.reader));
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("The folder check was interrupted.");}
        catch(ExecutionException e){
            if(e.getCause() instanceof RuntimeException)throw (RuntimeException)e.getCause();
            if(e.getCause() instanceof Error)throw (Error)e.getCause();
            throw new IOException("The folder check was interrupted.",e.getCause());
        }finally{pool.shutdownNow();}
    }
    /** One live export owns one private sibling. A parent exit can stop this JVM before run() unwinds. */
    static final class Export implements AutoCloseable {
        private final Thread hook=new Thread(this::shutdown,"DoAI export cleanup");
        private Path part;
        private BasicFileAttributes original;
        private BufferedWriter stream;
        private boolean stopped;
        Export(){Runtime.getRuntime().addShutdownHook(hook);}
        private boolean ours()throws IOException{
            if(part==null||original==null)return false;
            BasicFileAttributes now;
            try{now=Files.readAttributes(part,BasicFileAttributes.class,NOFOLLOW_LINKS);}
            catch(NoSuchFileException gone){return false;}
            if(!now.isRegularFile()||now.isOther()||now.isSymbolicLink())return false;
            if(original.fileKey()!=null)return original.fileKey().equals(now.fileKey());
            return now.fileKey()==null&&original.creationTime().equals(now.creationTime());
        }
        synchronized BufferedWriter open(Path output)throws IOException{
            if(stopped||part!=null)throw new IOException("The export is no longer available.");
            part=Files.createTempFile(output.getParent(),".doai-", ".part");
            original=Files.readAttributes(part,BasicFileAttributes.class,NOFOLLOW_LINKS);
            stream=Files.newBufferedWriter(part,StandardCharsets.UTF_8,StandardOpenOption.WRITE,NOFOLLOW_LINKS);
            if(!ours())throw new IOException("The temporary export changed.");
            return stream;
        }
        synchronized void publish(Path output,boolean replace)throws IOException{
            if(stopped||!ours())throw new IOException("The temporary export is no longer available.");
            stream.close();
            if(replace&&Files.exists(output,NOFOLLOW_LINKS)&&!Files.isRegularFile(output,NOFOLLOW_LINKS))
                throw new IOException("The CSV destination is no longer a regular file.");
            if(replace)Files.move(part,output,StandardCopyOption.REPLACE_EXISTING);
            else Files.move(part,output);
            part=null;
            stopped=true;
        }
        private synchronized void discard()throws IOException{
            stopped=true;
            if(part==null)return;
            try{if(stream!=null)stream.close();}
            finally{
                if(ours())Files.deleteIfExists(part);
                part=null;
            }
        }
        void shutdown(){
            try{discard();}catch(IOException|SecurityException unavailable){/* Never search for other files. */}
        }
        public void close()throws IOException{
            try{discard();}
            finally{
                try{Runtime.getRuntime().removeShutdownHook(hook);}
                catch(IllegalStateException ending){/* Shutdown already started. */}
            }
        }
    }
    String run()throws IOException{
        if(root==null)throw new IOException("Specify the source folder with doai scan using.");
        long start=System.nanoTime();
        try(Export export=output==null?null:new Export()){
            if(output!=null){
                if(output.getFileName()==null||!output.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
                    throw new IOException("Specify a new .csv file with saving().");
                if(Files.exists(output,NOFOLLOW_LINKS)&&!(replace&&Files.isRegularFile(output,NOFOLLOW_LINKS)))
                    throw new IOException("The CSV already exists. Choose a new name or use saving(filename.csv, replace).");
                if(!Files.isDirectory(output.getParent()))throw new IOException("Select an existing folder for saving().");
                if(Files.exists(output,NOFOLLOW_LINKS))originalOutput=LocalTable.attrs(output);
                if(manifest!=null)protect(manifest,LocalTable.attrs(manifest));
            }
            try(BufferedWriter stream=export==null?null:export.open(output)){
                csv=stream;
                if(csv!=null)csv.write("file,line,column,severity,rule,title,detail\r\n");
                if(quick&&(manifest!=null||dictionary!=null||dataRoot!=null))throw new IOException("Omit quick when using metadata.");
                if(dataRoot!=null&&manifest==null)throw new IOException("Use root() with manifest().");
                if(!quick){
                    Codebook book=Codebook.load(dictionary,this);definitions=book.fields.size();
                    project=new Project(book);
                }
                traverse();
                if(manifest!=null){
                    Path home=dataRoot!=null?dataRoot:(Files.isRegularFile(root,NOFOLLOW_LINKS)&&source(root)?root.toAbsolutePath().getParent():root);
                    Integrity integrity=new Integrity(manifest,home,this);integrity.run();
                    hashed=integrity.checked;mismatches=integrity.mismatch;absent=integrity.absent;blocked=integrity.blocked;
                }
                if(project!=null)project.finish(this);
            }
            active();
            if(export!=null)export.publish(output,replace);
        }
        nanos=System.nanoTime()-start;
        if(files+skipped>DISPLAY)log.append("First "+DISPLAY+" entries shown. Use saving() for every finding.\n");
        if(dictionary!=null)log.append("Dictionary variable names   ").append(definitions).append('\n');
        if(manifest!=null)log.append("SHA-256    checked ").append(hashed).append("    mismatched ").append(mismatches)
            .append("    absent ").append(absent).append("    unverified ").append(blocked).append('\n');
        if(extended>0)log.append("\nProject findings    ").append(extended).append(extended>25?"    First 25 shown. Use saving() for the rest.":"")
            .append('\n').append(alerts);
        if(output!=null)log.append("CSV saved to ").append(clean(output.toString())).append('\n');
        return "DoAI  |  "+Finding.quantity(files,"file")+" checked  |  "+Finding.quantity(lines,"line")+"  |  "+skipped+" skipped\n"+
            Finding.summary(errors,warnings,findings-errors-warnings)+(ignored>0?", "+ignored+" ignored on request":"")+". No source executed.\n"+
            "  Lines    Local  Source\n"+log;
    }
}
