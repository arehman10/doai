package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read saved Stata source only. Never load a project, follow symbolic links or run commands. */
final class Scan {
    private final Path root,control,output;
    private final Library library;
    private final StringBuilder log=new StringBuilder();
    private BufferedWriter csv;
    long files,skipped,lines,findings,errors,warnings,nanos;
    private static final int DISPLAY=70;
    Scan(Path root,Path output,Path control,Library library){
        this.root=root;this.output=output;this.control=control;this.library=library;
    }
    private static boolean source(Path p){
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
    private void active()throws IOException{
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
        var results=Checks.analyze(library,d);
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
                traverse();
            }
            active();
            if(temp!=null)Files.move(temp,output);
        }finally{if(temp!=null)Files.deleteIfExists(temp);}
        nanos=System.nanoTime()-start;
        if(files+skipped>DISPLAY)log.append("First "+DISPLAY+" entries shown. Use saving() for every finding.\n");
        if(output!=null)log.append("CSV saved to ").append(clean(output.toString())).append('\n');
        return "DoAI  |  "+files+" files checked  |  "+lines+" lines  |  "+skipped+" skipped\n"+
            errors+" errors, "+warnings+" warnings, "+(findings-errors-warnings)+" notes. No source executed.\n"+
            "  Lines   Issues  Source\n"+log;
    }
}
