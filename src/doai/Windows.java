package doai;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import static doai.WinApi.*;

/** Restrict native access to the Stata process which launched this worker. */
final class Windows {
    static final Pattern TITLE=Pattern.compile("^(?:\\d+\\s*-\\s*)?Do-file Editor\\s*-\\s*(.+)$",Pattern.CASE_INSENSITIVE);
    static final class Unavailable extends RuntimeException {
        private static final long serialVersionUID=1;
        Unavailable(String s){super(s,null,false,false);}
    }
    static Unavailable busy(){return new Unavailable(Document.BUSY);}
    final WinApi api;
    final int pid;
    final ThreadLocal<ByteBuffer> scratch=ThreadLocal.withInitial(()->mem(4096));
    private long frame,mdi,child,control;
    private ByteBuffer buffer=mem(16384);
    private long readAt;
    private Document last;
    Windows(WinApi a,long owner){
        api=a;pid=(int)owner;
        ProcessHandle h=ProcessHandle.of(owner).orElseThrow(Windows::busy);
        if(!ProcessHandle.current().parent().map(p->p.equals(h)).orElse(false)||
                !Path.of(h.info().command().orElse("")).getFileName().toString().matches("(?i)Stata(?:MP|SE|BE|IC|Now)?(?:-64)?\\.exe"))
            throw new Unavailable("Start DoAI from Stata.");
    }
    int pid(long h){
        if(h==0)return 0;
        ByteBuffer b=scratch.get();b.putInt(0,0);api.u("GetWindowThreadProcessId","ill",h,b);return b.getInt(0);
    }
    boolean visible(long h){return h!=0&&api.u("IsWindowVisible","il",h)!=0;}
    boolean minimized(long h){return h!=0&&api.u("IsIconic","il",h)!=0;}
    long foreground(){return api.u("GetForegroundWindow","l");}
    long parent(long h){return h==0?0:api.u("GetParent","ll",h);}
    boolean childOf(long h,long root){return h!=0&&root!=0&&api.u("IsChild","ill",root,h)!=0;}
    String property(long h,boolean cls){
        ByteBuffer b=scratch.get();
        int n=(int)api.u(cls?"GetClassNameW":"GetWindowTextW","illi",h,b,b.capacity()/2);
        return n<=0?"":StandardCharsets.UTF_16LE.decode(b.duplicate().limit(n*2)).toString();
    }
    String cls(long h){return property(h,true);}
    String title(long h){return property(h,false);}
    String name(long h){
        Matcher m=TITLE.matcher(title(h));if(!m.matches())return "";
        String s=m.group(1).strip();return s.endsWith("*")?s.substring(0,s.length()-1).strip():s;
    }
    long msg(long h,int id){return msg(h,id,0,0);}
    long msg(long h,int id,long w){return msg(h,id,w,0);}
    long msg(long h,int id,long w,Object l){
        ByteBuffer out=scratch.get();out.putLong(0,0);
        if(api.u("SendMessageTimeoutW","llilliil",h,id,w,l,0x22,180,out)==0)throw busy();
        return out.getLong(0);
    }
    Rectangle rect(long h,boolean client){
        ByteBuffer b=scratch.get();
        if(api.u(client?"GetClientRect":"GetWindowRect","ill",h,b)==0)throw busy();
        int x=b.getInt(0),y=b.getInt(4);
        return new Rectangle(x,y,b.getInt(8)-x,b.getInt(12)-y);
    }
    Point origin(long h,long ancestor){
        ByteBuffer b=scratch.get();b.putLong(0,0);
        if(api.u("ClientToScreen","ill",h,b)==0||ancestor!=0&&api.u("ScreenToClient","ill",ancestor,b)==0)throw busy();
        return new Point(b.getInt(0),b.getInt(4));
    }
    Rectangle relative(long h,long ancestor){
        Rectangle r=rect(h,false);
        if(ancestor!=0){
            Point p=origin(ancestor,0);r.translate(-p.x,-p.y);
        }
        return r;
    }
    boolean move(long h,Rectangle r,int flags){return api.u("SetWindowPos","illiiiii",h,0,r.x,r.y,r.width,r.height,flags|16)!=0;}
    boolean valid(long h){return pid(h)==pid&&"Scintilla".equals(cls(h));}
    long next(long root,long prev){return api.u("FindWindowExW","lllll",root,prev,0,0);}
    long descendant(long root,String type,int depth){
        if(root==0)return 0;
        long h=0;
        for(int i=0;i<100&&(h=next(root,h))!=0;i++)if(visible(h)&&pid(h)==pid){
            if(cls(h).equals(type))return h;
            if(depth>0){long found=descendant(h,type,depth-1);if(found!=0)return found;}
        }
        return 0;
    }
    static final String MINIMIZED="Restore the Do-file Editor to resume checks.";
    private boolean editorFrame(long h){return h!=0&&pid(h)==pid&&visible(h)&&cls(h).startsWith("Afx:")&&!name(h).isEmpty();}
    boolean isEditor(long h){return editorFrame(h)&&!minimized(h);}
    private long current(){
        long focus=foreground();
        if(isEditor(focus))return focus;
        if(isEditor(frame))return frame;
        long h=0;boolean hidden=false;
        for(int i=0;i<3000&&(h=next(0,h))!=0;i++)if(editorFrame(h)){
            if(!minimized(h))return h;
            hidden=true;
        }
        if(hidden)throw new Unavailable(MINIMIZED);
        return 0;
    }
    synchronized long active(long root){
        if(root!=frame||!childOf(mdi,root)||pid(mdi)!=pid||!cls(mdi).equals("MDIClient")){
            mdi=descendant(root,"MDIClient",2);frame=root;child=control=0;
        }
        if(mdi==0)throw busy();
        long sel=msg(mdi,0x229);
        if(sel==0||pid(sel)!=pid)throw busy();
        if(sel!=child||!childOf(control,sel)||!visible(control)||!valid(control)){
            child=sel;control=descendant(child,"Scintilla",3);
        }
        if(control==0||!valid(control))throw busy();
        return control;
    }
    /** An explicit action always forces a fresh read, including same-size edits. */
    synchronized Document read(boolean force){
        long root=current();if(root==0){last=null;throw new Unavailable(Document.WAIT);}
        String title=name(root);
        long h=active(root);
        int bytes=(int)msg(h,2183);
        if(bytes<0||bytes>Document.LIMIT)throw new Unavailable(Document.TOO_LARGE);
        int lo=(int)msg(h,2143),hi=(int)msg(h,2145);
        boolean simple=lo>=0&&lo<=hi&&hi<=bytes&&msg(h,2423)==0&&msg(h,2570)==1;
        long now=System.nanoTime();
        if(!force&&last!=null&&last.editor==h&&last.frame==root&&title.equals(last.name)&&last.bytes==bytes
          &&last.simple==simple&&hi==last.byteCaret&&lo==hi&&last.start==last.end&&now-readAt<(bytes>300000?120000000L:72000000L))
            return last;
        int size=(int)msg(h,14);
        if(size<0||size>Document.LIMIT)throw new Unavailable(Document.TOO_LARGE);
        int len=(size+2)*2;if(buffer.capacity()<len)buffer=mem(Math.min(Document.LIMIT*2+4,len+65536));
        buffer.clear().putChar(0,(char)0).putChar(len-2,(char)0);
        msg(h,13,size+2,buffer);
        int chars=0;while(chars<size+1&&buffer.getChar(chars*2)!=0)chars++;
        if(chars>size)throw busy();
        String text=StandardCharsets.UTF_16LE.decode(buffer.duplicate().limit(2*chars)).toString();
        if(Document.utf8(text,0,chars)!=bytes||active(root)!=h||!name(root).equals(title)||msg(h,2183)!=bytes)throw busy();
        int a=lo,b=hi;
        if(simple&&bytes!=chars){
            a=Document.charAtByte(text,lo);b=lo==hi?a:Document.charAtByte(text,hi);
            simple=a>=0&&b>=a&&msg(h,2137)==65001;
        }
        if(force&&(msg(h,2143)!=lo||msg(h,2145)!=hi))throw busy();
        if(!simple)a=b=0;
        readAt=now;
        String key=pid+"/"+root+"/"+h+"/"+title;
        if(last!=null&&last.id.equals(key)&&last.text.equals(text)){
            if(last.start==a&&last.end==b&&last.simple==simple&&last.byteCaret==hi)return last;
            text=last.text;
        }
        return last=new Document(key,title,text,root,h,a,b,hi,bytes,true,simple);
    }
    synchronized boolean go(Document d,int line){
        if(line<1||line>d.count()||!d.same(read(true)))return false;
        msg(d.editor,2232,line-1);msg(d.editor,2024,line-1);
        api.u("SetForegroundWindow","il",d.frame);return true;
    }
    /** Only an explicit click may append the single visible suggestion. Never run it. */
    synchronized boolean insert(Document d,String suffix){
        if(!d.caret()||!Document.plain(suffix)||!d.sameCursor(read(true)))return false;
        long h=d.editor;
        if(msg(h,2140)!=0||msg(h,2143)!=d.byteCaret||msg(h,2145)!=d.byteCaret)return false;
        if(msg(h,2102)!=0)msg(h,2101);
        msg(h,2078);
        try{
            for(int i=0;i<suffix.length();i++)msg(h,0x102,suffix.charAt(i),1);
        }finally{if(valid(h))msg(h,2079);}
        if(msg(h,2102)!=0)msg(h,2101);
        Document after=read(true);
        boolean ok=after.id.equals(d.id)&&after.text.equals(d.text.substring(0,d.start)+suffix+d.text.substring(d.start));
        if(ok)api.u("SetForegroundWindow","il",d.frame);
        return ok;
    }
}
