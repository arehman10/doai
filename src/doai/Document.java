package doai;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable snapshot. Java text offsets are UTF-16. Scintilla addresses UTF-8 bytes. */
final class Document {
    static final int LIMIT=4*1024*1024;
    static final String TOO_LARGE="This document exceeds 4 MiB. Check a smaller section.";
    static final String WAIT="Open a do-file in Stata and select its tab, or type doai demo.";
    static final String BUSY="Waiting for a stable editor snapshot.";
    final String id,name,text;
    final long frame,editor;
    final int start,end,bytes,byteCaret;
    final boolean editable,simple;
    private volatile int[] offsets;

    Document(String id,String name,String text,long frame,long editor,int start,int end,int byteCaret,
             int bytes,boolean editable,boolean simple) {
        this.id=id;this.name=name;this.text=text;this.frame=frame;this.editor=editor;
        this.start=start;this.end=end;this.byteCaret=byteCaret;this.bytes=bytes;
        this.editable=editable;this.simple=simple && start>=0 && start<=end && end<=text.length();
    }
    static Document draft(String id,String name,String text,int start,int end){
        return new Document(id,name,text,0,0,start,end,0,utf8(text,0,text.length()),true,true);
    }
    static Document file(Path path) throws IOException{
        Path p=path.toAbsolutePath().normalize();checkSuffix(p);
        if(!Files.isRegularFile(p))throw new IOException("Select an existing .do or .ado file.");
        if(Files.size(p)>LIMIT)throw new IOException(TOO_LARGE);
        byte[] b;
        try(InputStream in=Files.newInputStream(p)){b=in.readNBytes(LIMIT+1);}
        if(b.length>LIMIT)throw new IOException(TOO_LARGE);
        String t;
        try{t=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();}
        catch(java.nio.charset.CharacterCodingException e){throw new IOException("Save a UTF-8 copy of this file.");}
        if(t.indexOf('\0')>=0)throw new IOException("Select a plain-text do-file.");
        if(t.startsWith("\ufeff"))t=t.substring(1);
        return new Document(p.toString(),p.getFileName().toString(),t,0,0,0,0,0,b.length,false,true);
    }
    static void checkSuffix(Path p)throws IOException{
        if(p.getFileName()==null || !p.getFileName().toString().toLowerCase(Locale.ROOT).matches("(?s).+\\.(ado|do)"))
            throw new IOException("Choose a .do or .ado file.");
    }
    static void saveNew(Path path,String text)throws IOException{
        checkSuffix(path);
        if(text.indexOf('\0')>=0)throw new IOException("Remove NUL characters first.");
        Files.writeString(path,text,StandardCharsets.UTF_8,StandardOpenOption.WRITE,StandardOpenOption.CREATE_NEW);
    }
    static int utf8(String s,int start,int end){
        int n=0;
        for(int i=start;i<end;i++){
            char c=s.charAt(i);
            if(c<128)n++;
            else if(c<2048)n+=2;
            else if(Character.isHighSurrogate(c)&&i+1<end && Character.isLowSurrogate(s.charAt(i+1))){n+=4;i++;}
            else n+=3;
        }
        return n;
    }
    static int charAtByte(String s,int at){
        if(at<0)return -1;
        int i=0,n=0;
        while(n<at && i<s.length()){
            int cp=s.codePointAt(i);i+=Character.charCount(cp);
            n+=cp<128?1:cp<2048?2:cp<65536?3:4;
        }
        return n==at?i:-1;
    }
    boolean selected(){return simple&&start!=end;}
    boolean caret(){return editable&&simple&&start==end&&(end==text.length()||"\r\n".indexOf(text.charAt(end))>=0);}
    boolean same(Document d){return d!=null && id.equals(d.id) && text.equals(d.text);}
    /** The lines of this version that a newer one replaced, as {first, last}. Lines below them have
     * moved when the number of lines differs, so they count as well. Null when nothing changed. */
    int[] replaced(Document newer){
        String a=text,b=newer.text;int p=0,most=Math.min(a.length(),b.length());
        while(p<most&&a.charAt(p)==b.charAt(p))p++;
        if(p==a.length()&&p==b.length())return null;
        if(count()!=newer.count())return new int[]{line(p),count()};
        int z=0;while(z<most-p&&a.charAt(a.length()-1-z)==b.charAt(b.length()-1-z))z++;
        return new int[]{line(p),line(a.length()-z)};
    }
    boolean sameCursor(Document d){return same(d) && simple&&d.simple && start==d.start && end==d.end;}
    String prefix(){
        if(!simple)return "";
        int i=start;while(i>0&&text.charAt(i-1)!='\r'&&text.charAt(i-1)!='\n'&&start-i<=350)i--;
        return text.substring(i,start);
    }
    int[] lines(){
        int[] cached=offsets;
        if(cached!=null)return cached;
        int[] a=new int[128];int count=1;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c=='\r'||c=='\n'){
                if(c=='\r' && i+1<text.length() && text.charAt(i+1)=='\n')i++;
                if(count>=a.length)a=Arrays.copyOf(a,a.length*2);
                a[count++]=i+1;
            }
        }
        return offsets=Arrays.copyOf(a,count);
    }
    int count(){return lines().length;}
    /** The checker asks about the same line many times in a row. */
    private int recent;
    int line(int i){
        int[] a=lines();int h=recent;
        if(h<a.length&&a[h]<=i&&(h+1==a.length||i<a[h+1]))return h+1;
        int k=Arrays.binarySearch(a,i);k=k<0?-k-1:k+1;
        recent=Math.max(0,k-1);return k;
    }
    int lineStart(int n){return lines()[n-1];}
    int lineEnd(int n){
        int end=n<count()?lines()[n]:text.length(),min=lineStart(n);
        while(end>min&&(text.charAt(end-1)=='\r'||text.charAt(end-1)=='\n'))end--;
        return end;
    }
    String row(int n){return text.substring(lineStart(n),lineEnd(n));}
    Document at(int a,int b){
        Document d=new Document(id,name,text,frame,editor,a,b,0,bytes,editable,true);
        d.offsets=offsets;return d;
    }
    static final Pattern BAD_LINE=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    static boolean plain(String x){return !x.isBlank()&&x.length()<=180&&!BAD_LINE.matcher(x).find()&&x.codePoints().noneMatch(c->c>65535);}
}
