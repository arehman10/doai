package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read local source and explicitly selected metadata. Never execute the project. */
final class Scan {
    private final Path root,control,output;
    private final Library library;
    private final Path manifest,dataRoot,dictionary;
    private final boolean quick;
    private Project project;
    int extended,hashed,mismatches,absent,blocked,definitions;
    private final StringBuilder alerts=new StringBuilder();
    private final StringBuilder log=new StringBuilder();
    private BufferedWriter csv;
    long files,skipped,lines,findings,errors,warnings,nanos;
    private static final int DISPLAY=70;
    Scan(Path root,Path output,Path control,Library library){
        this(root,output,control,library,null,null,null,false);
    }
    Scan(Path root,Path output,Path control,Library library,Path manifest,Path dataRoot,Path dictionary,boolean quick){
        this.root=root;this.output=output;this.control=control;this.library=library;
        this.manifest=manifest;this.dataRoot=dataRoot;this.dictionary=dictionary;this.quick=quick;
    }
    private static boolean source(Path p){
        if(p.getFileName()==null)return false;
        String s=p.getFileName().toString().toLowerCase(Locale.ROOT);
        return s.endsWith(".do")||s.endsWith(".ado");
    }
    private static String clean(String field){
        String x=field.replace('\r',' ').replace('\n',' ').replace('\t',' ');
        // Avoid spreadsheet formula evaluation even for an untrusted project filename.
        String y=x.stripLeading();
        return !y.isEmpty()&&"=+-@".indexOf(y.charAt(0))>=0?"'"+x:x;
    }
    private void row(String... fields)throws IOException{
        if(csv==null)return;
        int i=0;
        for(String s:fields){
            if(i++!=0)csv.write(',');
            csv.write('"');csv.write(clean(s).replace("\"","\"\""));csv.write('"');
        }
        csv.write("\r\n");
    }
    void extra(String file,int line,int column,Finding.Level level,String code,String title,String detail)throws IOException{
        findings++;extended++;
        if(level==Finding.Level.ERROR)errors++;
        if(level==Finding.Level.WARNING)warnings++;
        row(file,Integer.toString(line),Integer.toString(column),level.label(),code,title,detail);
        if(extended<=25)alerts.append(clean(file)).append("  ").append(line).append("  [").append(code).append("] ").append(title)
            .append("\n    ").append(clean(detail)).append('\n');
    }
    void active()throws IOException{
        if(Thread.currentThread().isInterrupted()||control!=null&&!Files.isRegularFile(control,NOFOLLOW_LINKS))
            throw new IOException("The folder check was interrupted.");
    }
    private String relative(Path p){
        return clean((root.equals(p)?p.getFileName():root.relativize(p)).toString().replace(File.separatorChar,'/'));
    }
    private void skip(Path path,String why)throws IOException{
        String file=relative(path);
        if(++skipped+files<=DISPLAY)log.append("Skipped  ").append(file).append("  |  ").append(why).append('\n');
        row(file,"","","Skipped","SKIP",why,"");
    }
    private void inspect(Path p)throws IOException{
        active();
        String file=relative(p);
        Document d;
        try{
            if(!Files.isRegularFile(p,NOFOLLOW_LINKS)){skip(p,"File no longer available.");return;}
            d=Document.file(p);
        }catch(IOException e){
            skip(p,e.getClass()==IOException.class&&e.getMessage()!=null?e.getMessage():"Cannot read file.");
            return;
        }
        Project.Reader reader=project==null?null:project.new Reader(file,d);
        var results=Checks.inspect(library,d,reader);
        if(reader!=null)reader.finish();
        files++;lines+=d.count();findings+=results.size();
        if(files+skipped<=DISPLAY)log.append(String.format(Locale.ROOT,"%7d  %7d  %s%n",d.count(),results.size(),file));
        for(Finding f:results){
            if(f.level==Finding.Level.ERROR)errors++;
            if(f.level==Finding.Level.WARNING)warnings++;
            row(file,String.valueOf(f.line),String.valueOf(f.start-d.lineStart(f.line)+1),f.level.label(),f.code,f.title,f.detail);
        }
    }
    private void traverse()throws IOException{
        active();
        if(Files.isRegularFile(root,NOFOLLOW_LINKS)&&source(root)){
            inspect(root);return;
        }
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))
            throw new IOException("Choose a folder, a do-file or an ado-file with using.");
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes attrs)throws IOException{
                active();
                if(!p.equals(root)&&(attrs.isOther()||attrs.isSymbolicLink()||
                    Set.of(".git",".hg",".svn").contains(p.getFileName().toString().toLowerCase(Locale.ROOT))))
                    return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFile(Path p,BasicFileAttributes attrs)throws IOException{
                if(source(p)&&attrs.isRegularFile()&&!attrs.isOther()&&!attrs.isSymbolicLink())inspect(p);
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFileFailed(Path p,IOException ex)throws IOException{
                if(p.equals(root))throw new IOException("Cannot open the selected folder.");
                if(source(p)||Files.isDirectory(p,NOFOLLOW_LINKS))skip(p,"Cannot read this path.");
                return FileVisitResult.CONTINUE;
            }
        });
        if(files==0&&skipped==0)throw new IOException("No .do or .ado files found in the selected folder.");
    }
    String run()throws IOException{
        if(root==null)throw new IOException("Specify the source folder with doai scan using.");
        long start=System.nanoTime();Path temp=null;
        try{
            if(output!=null){
                if(output.getFileName()==null||!output.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
                    throw new IOException("Specify a new .csv file with saving().");
                if(Files.exists(output,NOFOLLOW_LINKS))throw new IOException("The CSV already exists. Choose a new name.");
                if(!Files.isDirectory(output.getParent()))throw new IOException("Select an existing folder for saving().");
                temp=Files.createTempFile(output.getParent(),".doai-", ".part");
            }
            try(BufferedWriter stream=temp==null?null:Files.newBufferedWriter(temp,StandardCharsets.UTF_8)){
                csv=stream;
                if(csv!=null)csv.write("file,line,column,severity,rule,title,detail\r\n");
                if(quick&&(manifest!=null||dictionary!=null||dataRoot!=null))throw new IOException("Omit quick when using metadata.");
                if(dataRoot!=null&&manifest==null)throw new IOException("Use root() with manifest().");
                if(!quick){
                    Codebook book=Codebook.load(dictionary);definitions=book.fields.size();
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
            if(temp!=null)Files.move(temp,output);
        }finally{if(temp!=null)Files.deleteIfExists(temp);}
        nanos=System.nanoTime()-start;
        if(files+skipped>DISPLAY)log.append("First "+DISPLAY+" entries shown. Use saving() for every finding.\n");
        if(dictionary!=null)log.append("Dictionary variable names   ").append(definitions).append('\n');
        if(manifest!=null)log.append("SHA-256    checked ").append(hashed).append("    mismatched ").append(mismatches)
            .append("    absent ").append(absent).append("    unverified ").append(blocked).append('\n');
        if(extended>0)log.append("\nProject findings    ").append(extended).append(extended>25?"    First 25 shown. Use saving() for the rest.":"")
            .append('\n').append(alerts);
        if(output!=null)log.append("CSV saved to ").append(clean(output.toString())).append('\n');
        return "DoAI  |  "+files+" files checked  |  "+lines+" lines  |  "+skipped+" skipped\n"+
            errors+" errors, "+warnings+" warnings, "+(findings-errors-warnings)+" notes. No source executed.\n"+
            "  Lines    Local  Source\n"+log;
    }
}
