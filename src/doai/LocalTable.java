package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Bounded local UTF-8 inputs. A cell is text and is never interpreted as a command. */
final class LocalTable {
    private LocalTable(){}
    static BasicFileAttributes attrs(Path p)throws IOException{
        BasicFileAttributes a=Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS);
        if(a.isSymbolicLink()||a.isOther())throw new IOException("Choose a local file or directory without links.");
        return a;
    }
    static String text(Path file,int max)throws IOException{
        BasicFileAttributes a=attrs(file);
        if(!a.isRegularFile()||a.size()>max)throw new IOException("Select a regular metadata file of at most "+max+" bytes.");
        byte[] b;
        try(InputStream in=Files.newInputStream(file,NOFOLLOW_LINKS)){b=in.readNBytes(max+1);}
        if(b.length>max)throw new IOException("Metadata file exceeds the size limit.");
        String s=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString();
        if(s.indexOf(0)>=0)throw new IOException("Use a UTF-8 text file for metadata.");
        return s.startsWith("\ufeff")?s.substring(1):s;
    }
    static String field(String s){return s.strip().toLowerCase(Locale.ROOT).replaceAll("[ _-]","");}
    static final class Row {
        final Map<String,Integer> header;
        final List<String> data;
        final int line;
        Row(Map<String,Integer> header,List<String> data,int line){this.header=header;this.data=data;this.line=line;}
        boolean has(String... names){for(String n:names)if(header.containsKey(n))return true;return false;}
        String get(String... names){
            for(String n:names){Integer i=header.get(n);if(i!=null)return data.get(i).strip();}
            return "";
        }
    }
    interface Read { void accept(Row r)throws IOException; }
    static void csv(Path file,Read receive)throws IOException{
        String source=text(file,12_000_000);
        int start=1,line=1,count=0;
        Map<String,Integer> header=new HashMap<>();
        List<String> data=new ArrayList<>();
        StringBuilder cell=new StringBuilder();
        boolean quote=false,closed=false;
        for(int i=0;i<=source.length();i++){
            char c=i==source.length()?'\n':source.charAt(i);
            boolean eol=c=='\n'||c=='\r';
            if(eol){
                if(c=='\r'&&i+1<source.length()&&source.charAt(i+1)=='\n')i++;
                line++;
            }
            if(quote){
                if(c=='"'){
                    if(i+1<source.length()&&source.charAt(i+1)=='"'){cell.append('"');i++;}
                    else{quote=false;closed=true;}
                }else cell.append(eol?'\n':c);
            }else if(c==','||eol){
                if(data.size()>=256)throw new IOException("Too many metadata columns at line "+start+".");
                data.add(cell.toString());cell.setLength(0);closed=false;
                if(eol){
                    if(data.size()>1||!data.get(0).isBlank()){
                        if(header.isEmpty()){
                            for(int k=0;k<data.size();k++){
                                String name=field(data.get(k));
                                if(name.isBlank()||header.put(name,k)!=null)throw new IOException("Invalid or repeated column at line "+start+".");
                            }
                        }else{
                            if(header.size()!=data.size())throw new IOException("Wrong number of CSV columns at line "+start+".");
                            if(++count>100000)throw new IOException("More than 100,000 metadata rows.");
                            receive.accept(new Row(header,data,start));
                        }
                    }
                    data=new ArrayList<>();start=line;
                }
            }else if(closed)throw new IOException("Unexpected character after quoted field at line "+start+".");
            else if(c=='"'){
                if(cell.length()!=0)throw new IOException("Unexpected quote in CSV at line "+start+".");
                quote=true;
            }else cell.append(c);
            if(cell.length()>262144)throw new IOException("Oversized metadata field at line "+start+".");
        }
        if(quote||count==0)throw new IOException(quote?"Unclosed CSV quote at line "+start+".":"Metadata CSV has no records.");
    }
}
