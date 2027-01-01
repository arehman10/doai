package doai;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Verify only explicitly requested manifest rows, never search for an input by basename. */
final class Integrity {
    private static final String[] PATHS={"path","relativepath","relpath","filepath","file","filename"};
    private static final String[] HASHES={"sha256","sha256sum","sha256hash","sha256checksum"};
    private final Path csv,base;
    private final Scan owner;
    private final Set<Path> seen=new HashSet<>();
    private final byte[] buffer=new byte[131072];
    private final MessageDigest digest;
    int checked,mismatch,absent,blocked,firstAbsent;
    Integrity(Path csv,Path base,Scan scan)throws IOException{
        this.csv=csv.toAbsolutePath().normalize();this.base=base.toAbsolutePath().normalize();owner=scan;
        if(!LocalTable.attrs(this.base).isDirectory())throw new IOException("root() must name a directory.");
        try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 is unavailable.");}
    }
    private void problem(int line,String rule,String title,String detail)throws IOException{
        owner.extra(csv.getFileName().toString(),line,1,Finding.Level.WARNING,rule,title,detail);
    }
    private Path within(String name){
        name=name.replace('\\','/');
        if(name.isBlank()||name.startsWith("/")||name.contains(":")||name.indexOf(0)>=0)return null;
        try{
            Path path=Path.of(name);
            if(path.isAbsolute())return null;
            for(Path part:path){
                String x=part.toString();
                if(x.equals("..")||!x.equals(x.strip())||x.endsWith(".")&&!x.equals("."))return null;
            }
            Path resolved=base.resolve(path).normalize();
            return resolved.startsWith(base)&&!resolved.equals(base)?resolved:null;
        }catch(InvalidPathException ex){return null;}
    }
    private String calculate(Path path)throws IOException{
        Path p=base;
        for(Path part:base.relativize(path)){
            p=p.resolve(part);
            BasicFileAttributes a=LocalTable.attrs(p);
            if(!p.equals(path)&&!a.isDirectory())throw new IOException("Not a directory");
        }
        BasicFileAttributes a=LocalTable.attrs(path);
        if(!a.isRegularFile()||!path.toRealPath().startsWith(base.toRealPath()))throw new IOException("Unavailable path");
        owner.protect(path,a);
        digest.reset();long total=0;
        try(InputStream in=Files.newInputStream(path,NOFOLLOW_LINKS)){
            int n;
            while((n=in.read(buffer))!=-1){
                if((total&0x7fffff)<buffer.length)owner.active();
                total+=n;digest.update(buffer,0,n);
            }
        }
        BasicFileAttributes after=LocalTable.attrs(path);
        if(total!=a.size()||total!=after.size()||!a.lastModifiedTime().equals(after.lastModifiedTime())
           ||!Objects.equals(a.fileKey(),after.fileKey()))throw new IOException("File changed during hashing.");
        StringBuilder hex=new StringBuilder();
        for(byte b:digest.digest())hex.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        return hex.toString();
    }
    private void verify(LocalTable.Row row)throws IOException{
        owner.active();
        if(!row.has(PATHS)||!row.has(HASHES))throw new IOException("Use a CSV with path and sha256 columns in manifest().");
        String name=row.get(PATHS),expected=row.get(HASHES);
        Path path=within(name);
        if(path!=null)owner.protect(path,null);
        if(path==null||!expected.matches("[0-9A-Fa-f]{64}")){
            blocked++;problem(row.line,"HASHROW","Invalid manifest row","Provide a relative path inside root() and a 64-character hexadecimal SHA-256 value.");return;
        }
        if(!seen.add(path)){
            blocked++;problem(row.line,"HASHROW","Duplicate manifest path","Keep one expected digest for "+name+".");return;
        }
        final String actual;
        try{actual=calculate(path);}
        catch(Scan.Conflict e){throw e;}
        catch(NoSuchFileException e){if(absent++==0)firstAbsent=row.line;return;}
        catch(IOException|SecurityException e){
            owner.active();blocked++;
            problem(row.line,"HASHREAD","Could not verify a listed file","Check permissions, links, changes and the path of "+name+".");return;
        }
        checked++;
        if(!actual.equalsIgnoreCase(expected)){
            mismatch++;
            problem(row.line,"HASH","SHA-256 mismatch",name+" differs from the manifest. Expected "+expected+", found "+actual+". Compare versions before replacing files or updating the manifest.");
        }
    }
    void run()throws IOException{
        LocalTable.csv(csv,this::verify);
        if(absent>0)owner.extra(csv.getFileName().toString(),firstAbsent,1,Finding.Level.NOTE,"ABSENT","Listed files are unavailable",
            absent+" listed files were absent under root(). The first absent entry is on this row. Check the root and whether inputs, generated outputs or restricted files are distributed separately.");
    }
}
