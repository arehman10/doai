package doai;

import java.util.*;
import static doai.Finding.Level.*;

/** Reserve only empty Scintilla indicators. Never insert a diagnostic in the code. */
final class Ink {
    static final int[] CANDIDATES={17,18,15,16,13,14,19,20},COLORS={0x362DC9,0x0074C0};
    static final int STAMP=0x44A170;
    final Windows w;
    private long h;
    private final int[] slots={-1,-1};
    private List<Mark> marks=List.of();
    private int cursor;
    private boolean disabled;
    private Document source;
    private List<Finding> items;
    Ink(Windows w){this.w=w;}
    static final class Mark {
        final Finding f;
        final int lo,hi,eol,kind;
        Mark(Finding f,int lo,int hi,int eol){
            this.f=f;this.lo=lo;this.hi=hi;this.eol=eol;kind=f.level==ERROR?0:1;
        }
    }
    static List<Mark> plan(Document doc,List<Finding> issues){
        List<Mark> out=new ArrayList<>();
        boolean ascii=doc.bytes==doc.text.length();
        String s=doc.text;int row=-1,at=0,count=0,eol=0;
        for(Finding f:issues){
            if(f.level==NOTE||f.start<0||f.end<=f.start||f.line>doc.count()||f.end>doc.lineEnd(f.line))continue;
            if(f.line!=row){
                int start=doc.lineStart(f.line),end=doc.lineEnd(f.line);
                count=ascii?start:count+Document.utf8(s,at,start);
                eol=ascii?end:count+Document.utf8(s,start,end);
                at=start;row=f.line;
            }
            int lo=ascii?f.start:count+Document.utf8(s,at,f.start);
            int hi=ascii?f.end:lo+Document.utf8(s,f.start,f.end);
            out.add(new Mark(f,lo,hi,eol));
        }
        return out;
    }
    List<Mark> marks(){return marks;}
    boolean unavailable(){return disabled;}
    private boolean owned(int kind){
        int slot=slots[kind];
        return slot>=0&&w.msg(h,2081,slot)==1&&w.msg(h,2083,slot)==COLORS[kind];
    }
    private boolean claim(int len){
        int kind=0;
        for(int k:CANDIDATES){
            if(w.msg(h,2081,k)!=0||w.msg(h,2083,k)!=0||w.msg(h,2511,k)!=0||
              w.msg(h,2681,k)!=0||w.msg(h,2683,k)!=0||w.msg(h,2685,k)!=0||w.msg(h,2507,k,0)!=0)continue;
            long edge=w.msg(h,2509,k,0);if(edge!=0&&edge!=len)continue;
            slots[kind]=k;
            w.msg(h,2080,k,1);w.msg(h,2082,k,COLORS[kind]);
            if(!owned(kind))return false;
            if(++kind==2)return true;
        }
        return false;
    }
    private void wipe(boolean release){
        if(slots[0]>=0&&w.valid(h)){
            long old=w.msg(h,2501),value=w.msg(h,2503),len=w.msg(h,2183);
            try{
                for(int k=0;k<2;k++)if(owned(k)){
                    int slot=slots[k];
                    if(cursor>0&&len>0){w.msg(h,2500,slot);w.msg(h,2505,0,len);}
                    if(release){w.msg(h,2080,slot,0);w.msg(h,2082,slot,0);}
                }
            }finally{if(w.valid(h)){w.msg(h,2500,old);w.msg(h,2502,value);}}
        }
        cursor=0;
        if(release)Arrays.fill(slots,-1);
    }
    synchronized void reset(){wipe(true);h=0;source=null;items=null;marks=List.of();disabled=false;}
    /** Reapply even an identical result after the editor has changed and restored the bytes. */
    synchronized void invalidate(){source=null;}
    /** Use the edited text for byte offsets. Removed lines can shift all subsequent indicators. */
    static int[] span(Document d,int first,int last){
        if(first<1||first>d.count()||last<first)return null;
        int lo=d.lineStart(first),hi=last<d.count()?d.lineStart(last+1):d.text.length();
        if(hi<=lo)return null;
        if(d.text.length()==d.bytes)return new int[]{lo,hi-lo};
        return new int[]{Document.utf8(d.text,0,lo),Document.utf8(d.text,lo,hi)};
    }
    /** A slow check can outlast the visible edit. Clear only our invalidated
     * indicators on the confirmed changed lines. Never cross a completed repaint. */
    synchronized void changed(Document d,int first,int last){
        if(source!=null||cursor==0||disabled||h==0||h!=d.editor||!w.valid(h))return;
        int[] bytes=span(d,first,last);
        if(bytes==null||w.msg(h,2183)!=d.bytes)return;
        long old=w.msg(h,2501),value=w.msg(h,2503);
        try{
            for(int k=0;k<2;k++)if(owned(k)){
                w.msg(h,2500,slots[k]);w.msg(h,2505,bytes[0],bytes[1]);
            }
        }finally{if(w.valid(h)){w.msg(h,2500,old);w.msg(h,2502,value);}}
    }
    synchronized void update(Document d,List<Finding> rows){
        if(h!=0&&h!=d.editor)reset();
        if(items!=rows||!d.same(source)){
            if(cursor>0)wipe(false);
            h=d.editor;disabled=false;items=null;
            source=d;marks=plan(d,rows);
            if(!marks.isEmpty()&&w.valid(h)){
                if(w.msg(h,2137)!=65001){disabled=true;marks=List.of();}
                else if(slots[0]<0&&!claim(d.bytes)){wipe(true);disabled=true;}
            }
            items=rows;
        }
        if(disabled||cursor>=marks.size()||!w.valid(h)||w.msg(h,2183)!=d.bytes)return;
        int kind=-1,first=cursor;long start=System.nanoTime(),old=w.msg(h,2501),value=w.msg(h,2503);
        try{
            while(cursor<marks.size()){
                Mark mark=marks.get(cursor);
                if(mark.kind!=kind){
                    kind=mark.kind;
                    if(!owned(kind)){disabled=true;break;}
                    w.msg(h,2500,slots[kind]);w.msg(h,2502,STAMP+slots[kind]);
                }
                w.msg(h,2504,mark.lo,mark.hi-mark.lo);cursor++;
                if(cursor-first>=160||cursor-first>=8&&System.nanoTime()-start>12000000L)break;
            }
        }finally{if(w.valid(h)){w.msg(h,2500,old);w.msg(h,2502,value);}}
    }
}
