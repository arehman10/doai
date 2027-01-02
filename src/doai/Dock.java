package doai;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import static doai.WinApi.*;

/** Place only our own Swing windows in a verified view. Never reparent Stata or modify its source. */
final class Dock {
    static final int MIN_WIDTH=455;
    static final int SHOW=0x40,FRAME=0x20,KEEP=4,ASYNC=0x4000;
    final Windows w;
    final JComponent body;
    final List<Surface> pool=new ArrayList<>();
    Surface pane;
    Target reserved;
    Rectangle code;
    boolean disabled;
    String notice="";
    private long lastFocus,unreadySince;
    static final String WAITING="waiting";
    /** Work and editor rectangles are in Swing desktop coordinates, which may be negative. */
    static Point floatLocation(Rectangle editor,Rectangle work,Dimension size){
        int lastX=work.x+work.width-size.width,lastY=work.y+work.height-size.height;
        int right=editor.x+editor.width+7,left=editor.x-7-size.width;
        int x=right<=lastX?right:left>=work.x?left:lastX;
        return new Point(Math.max(work.x,Math.min(lastX,x)),Math.max(work.y,Math.min(lastY,editor.y+36)));
    }
    static Point floatOnScreen(Rectangle nativeFrame,Dimension size){
        GraphicsEnvironment env=GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsConfiguration chosen=env.getDefaultScreenDevice().getDefaultConfiguration();
        long best=0;
        for(GraphicsDevice dev:env.getScreenDevices()){
            GraphicsConfiguration cfg=dev.getDefaultConfiguration();
            Rectangle r=new Rectangle(cfg.getBounds());
            r.width=(int)Math.round(r.width*cfg.getDefaultTransform().getScaleX());
            r.height=(int)Math.round(r.height*cfg.getDefaultTransform().getScaleY());
            Rectangle overlap=nativeFrame.intersection(r);
            if(!overlap.isEmpty()&&(long)overlap.width*overlap.height>best){
                best=(long)overlap.width*overlap.height;chosen=cfg;
            }
        }
        Rectangle bounds=chosen.getBounds();
        Insets insets=Toolkit.getDefaultToolkit().getScreenInsets(chosen);
        Rectangle work=new Rectangle(bounds.x+insets.left,bounds.y+insets.top,
            bounds.width-insets.left-insets.right,bounds.height-insets.top-insets.bottom);
        double sx=chosen.getDefaultTransform().getScaleX(),sy=chosen.getDefaultTransform().getScaleY();
        Rectangle editor=new Rectangle(bounds.x+(int)Math.round((nativeFrame.x-bounds.x)/sx),
            bounds.y+(int)Math.round((nativeFrame.y-bounds.y)/sy),
            (int)Math.round(nativeFrame.width/sx),(int)Math.round(nativeFrame.height/sy));
        return floatLocation(editor,work,size);
    }
    Dock(Windows w,JComponent body){this.w=w;this.body=body;}
    static boolean same(Rectangle a,Rectangle b){
        return a!=null&&b!=null&&Math.abs(a.x-b.x)<=2&&Math.abs(a.y-b.y)<=2&&Math.abs(a.width-b.width)<=2&&Math.abs(a.height-b.height)<=2;
    }
    static final class Target {
        final long root,ctrl,view,mdi;
        final Windows w;
        Target(Windows w,Document d){
            this.w=w;root=d.frame;ctrl=d.editor;view=w.parent(ctrl);mdi=w.parent(w.parent(view));
        }
        boolean matches(Target other){return other!=null&&ctrl==other.ctrl&&view==other.view&&root==other.root&&mdi==other.mdi;}
        boolean valid(){
            return w.valid(ctrl)&&w.pid(root)==w.pid&&w.pid(view)==w.pid&&w.cls(view).startsWith("AfxFrameOrView")
                &&w.parent(ctrl)==view&&w.parent(w.parent(view))==mdi&&w.cls(mdi).equals("MDIClient")&&w.parent(mdi)==root;
        }
    }
    static final class Layout {
        final String kind;
        final Rectangle code,bar;
        Layout(String kind,Rectangle code,Rectangle bar){this.kind=kind;this.code=code;this.bar=bar;}
    }
    static Layout layout(int width,int height,double scale,String mode){
        if(mode.equals("float")||width<MIN_WIDTH*scale||height<260*scale)return null;
        int size;
        if(mode.equals("strip"))size=(int)Math.ceil(41*scale);
        else if((mode.equals("side")||mode.equals("auto")&&width>=895*scale)&&width>=646*scale&&height>=390*scale){
            size=(int)Math.min(408*scale,Math.max(318*scale,width*.36));
            return new Layout("side",new Rectangle(0,0,width-size,height),new Rectangle(width-size,0,size,height));
        }else{
            size=(int)Math.min(Math.min(300*scale,Math.max(196*scale,height*.365)),height-112*scale);
            if(size<181*scale)return null;
        }
        return new Layout(mode.equals("strip")?"strip":"bottom",new Rectangle(0,0,width,height-size),new Rectangle(0,height-size,width,size));
    }
    static final class Badge {
        final int line,x,y,height,space;
        final Finding.Level level;
        final String text;
        final boolean prediction,editing;
        Badge(int line,int x,int y,int height,int space,Finding.Level l,String text,boolean pred,boolean activeLine){
            this.line=line;this.x=x;this.y=y;this.height=height;this.space=space;level=l;this.text=text;this.prediction=pred;this.editing=activeLine;
        }
    }
    static final class Scene {
        final Target t;
        final List<Badge> badges=new ArrayList<>();
        final double dpi;
        Scene(Target t,double dpi){this.t=t;this.dpi=dpi;}
    }
    /** Called on the checker thread. Position queries may wait briefly for a busy editor. */
    Scene scene(Document d,List<Ink.Mark> marks,String guess){
        Target t=new Target(w,d);
        double dpi=w.api.u("GetDpiForWindow","il",d.frame)/96.0;
        if(dpi<.75||dpi>6)dpi=1;
        Scene scene=new Scene(t,dpi);
        if(!t.valid()||!w.visible(d.editor)||w.minimized(d.frame))return scene;
        if(marks.isEmpty()&&guess.isEmpty())return scene;
        long h=d.editor;
        Rectangle area=w.rect(h,true);
        int height=(int)w.msg(h,2279);
        if(area.isEmpty()||height<10*dpi||height>100*dpi)return scene;
        int first=(int)w.msg(h,2152),left=(int)w.msg(h,2398);
        int low=(int)w.msg(h,2221,first)+1;
        if(low<1)low=1;
        int high=(int)w.msg(h,2221,first+area.height/height+2)+1;
        if(high<low||high>d.count())high=d.count();
        boolean folded=w.msg(h,2236)==0;
        int activeLine=d.simple&&d.start==d.end?d.line(d.start):-1;
        int last=-1;
        int begin=0,end=marks.size();
        while(begin<end){int middle=(begin+end)>>>1;if(marks.get(middle).f.line<low)begin=middle+1;else end=middle;}
        for(int i=begin;i<marks.size()&&scene.badges.size()<32;i++){
            Ink.Mark mark=marks.get(i);Finding f=mark.f;if(f.line>high)break;
            if(f.line==last||folded&&w.msg(h,2228,f.line-1)==0)continue;
            int y=(int)w.msg(h,2165,0,mark.eol);if(y>=area.height)break;
            int x=(int)w.msg(h,2164,0,mark.eol);
            int pad=(int)Math.ceil(12*dpi);x+=pad;
            if(y<0||y+height>area.height||x<35*dpi||x+40*dpi>=area.width)continue;
            scene.badges.add(new Badge(f.line,x,y,height,area.width-x-pad,f.level,f.title,false,f.line==activeLine));last=f.line;
        }
        if(!guess.isEmpty()&&d.caret()&&w.foreground()==d.frame&&w.msg(h,2102)==0&&w.msg(h,2202)==0){
            int y=(int)w.msg(h,2165,0,d.byteCaret),x=(int)w.msg(h,2164,0,d.byteCaret)+2;
            if(x>18*dpi&&x+45*dpi<area.width&&y>=0&&y+height<=area.height&&scene.badges.stream().noneMatch(b->b.y==y))
                scene.badges.add(new Badge(d.line(d.start),x,y,height,area.width-x-(int)(8*dpi),Finding.Level.NOTE,guess,true,false));
        }
        if(w.msg(h,2152)!=first||w.msg(h,2398)!=left||w.msg(h,2183)!=d.bytes||w.active(d.frame)!=h)throw Windows.busy();
        return scene;
    }
    final class Surface {
        final boolean passive;
        final long window;
        final JFrame frame;
        final JLabel label;
        final long style,ex;
        long attached;
        int line;
        boolean showing,owned;
        Rectangle placed;
        Surface(boolean passive){
            this.passive=passive;
            String title="DoAI "+(passive?"hint ":"panel ")+UUID.randomUUID();
            frame=new JFrame(title);
            frame.setUndecorated(true);frame.setType(Window.Type.UTILITY);
            frame.setAutoRequestFocus(false);frame.setFocusableWindowState(false);frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            label=passive?new JLabel(""):null;
            if(passive){
                label.setOpaque(true);label.setHorizontalAlignment(SwingConstants.CENTER);
                label.putClientProperty("html.disable",Boolean.TRUE);frame.setContentPane(label);
            }else frame.setContentPane(body);
            frame.setBounds(-24000,-24000,40,30);frame.addNotify();
            window=w.api.u("FindWindowW","lll",0,wide(title));
            if(!valid()){frame.dispose();throw Windows.busy();}
            style=w.api.u("GetWindowLongPtrW","lli",window,-16);
            ex=w.api.u("GetWindowLongPtrW","lli",window,-20);
        }
        boolean valid(){return window!=0&&w.pid(window)==ProcessHandle.current().pid();}
        int awareness(long h){
            return (int)w.api.u("GetAwarenessFromDpiAwarenessContext","il",w.api.u("GetWindowDpiAwarenessContext","ll",h));
        }
        void attach(long root){
            if(!valid()||w.pid(root)!=w.pid)throw Windows.busy();
            if(attached==root&&w.parent(window)==root)return;
            // A cross-DPI SetParent can reset process awareness. Use an owned,
            // non-activating top-level surface in the reserved space instead.
            hide();
            owned=awareness(root)!=awareness(window);
            long newStyle=(style&~0xd0cf0000L)|(owned?0x86000000L:0x46000000L);
            long newEx=(ex&~0x40000L)|0x08000080L;
            if(passive){newStyle|=0x08000000L;newEx&=~0x20L;}
            w.api.u("SetWindowLongPtrW","llil",window,-16,newStyle);
            w.api.u("SetWindowLongPtrW","llil",window,-20,newEx);
            if(owned)w.api.u("SetWindowLongPtrW","llil",window,-8,root);
            else w.api.u("SetParent","lll",window,root);
            if(w.parent(window)!=root)throw new Windows.Unavailable("Windows could not attach the panel.");
            attached=root;placed=null;
        }
        void place(Rectangle r,boolean force){
            if(!valid()||w.parent(window)!=attached)throw Windows.busy();
            if(showing&&!force&&r.equals(placed)&&w.visible(window)&&same(r,w.relative(window,attached)))return;
            if(!frame.isVisible())frame.setVisible(true);
            Rectangle actual=new Rectangle(r);
            if(owned){Point o=w.origin(attached,0);actual.translate(o.x,o.y);}
            if(!w.move(window,actual,SHOW|(placed==null?FRAME:0)|(owned?KEEP:0)))throw Windows.busy();
            placed=r;showing=true;
            frame.validate();frame.repaint();
        }
        void hide(){
            if(showing&&valid())w.move(window,new Rectangle(),0x80|KEEP|3);
            showing=false;
        }
        void dispose(){
            hide();
            if(valid()&&attached!=0){
                if(owned)w.api.u("SetWindowLongPtrW","llil",window,-8,0);
                else w.api.u("SetParent","lll",window,0);
                w.api.u("SetWindowLongPtrW","llil",window,-16,style);
                w.api.u("SetWindowLongPtrW","llil",window,-20,ex);
            }
            if(!passive)frame.setContentPane(new JPanel());
            frame.dispose();attached=0;
        }
    }
    void restore(){
        if(pane!=null)pane.hide();
        if(code!=null&&reserved!=null&&reserved.valid()){
            try{
                Rectangle full=w.rect(reserved.view,true);
                if(!full.isEmpty()&&same(code,w.relative(reserved.ctrl,reserved.view)))w.move(reserved.ctrl,full,KEEP|ASYNC);
            }catch(Windows.Unavailable ignored){}
        }
        code=null;reserved=null;
    }
    void release(){
        restore();if(pane!=null)pane.dispose();pane=null;
    }
    void hide(){for(Surface b:pool)b.hide();}
    /** Labels on these lines describe text that is no longer there. */
    void hide(int first,int last){for(Surface b:pool)if(b.showing&&b.line>=first&&b.line<=last)b.hide();}
    void close(){
        release();
        for(Surface b:pool)b.dispose();
        pool.clear();
    }
    void suspend(){
        hide();
        if(pane!=null)pane.hide();
    }
    private String waitForLayout(){
        // A tab can exist briefly before its parent and Scintilla bounds are ready.
        // Avoid a floating flash, but keep the fallback on unsupported layouts.
        long now=System.nanoTime();
        if(unreadySince==0)unreadySince=now;
        if(now-unreadySince>900000000L){release();return "";}
        suspend();return WAITING;
    }
    String arrange(Scene scene,String mode){
        Target t=scene.t;
        if(w.minimized(t.root)){suspend();return WAITING;}
        if(disabled){release();return "";}
        if(!t.valid()||!w.visible(t.ctrl))return waitForLayout();
        Rectangle full=w.rect(t.view,true);
        if(full.isEmpty()||w.rect(t.ctrl,true).isEmpty())return waitForLayout();
        unreadySince=0;
        Layout layout=layout(full.width,full.height,scene.dpi,mode);
        if(layout==null){release();return "";}
        if(!t.matches(reserved))restore();
        Rectangle now=w.relative(t.ctrl,t.view);
        if(!same(now,full)&&!same(now,code)&&!same(now,layout.code)){release();return "";}
        Point offset=w.origin(t.view,t.root);Rectangle root=w.rect(t.root,true);
        if(offset.x<0||offset.y<0||offset.x+full.width>root.width+3||offset.y+full.height>root.height+3){release();return "";}
        if(pane!=null&&!pane.valid())release();
        if(pane==null)pane=new Surface(false);
        pane.attach(t.root);
        reserved=t;code=layout.code;
        if(!now.equals(code)&&!w.move(t.ctrl,code,KEEP|ASYNC)){release();return "";}
        Rectangle r=layout.bar;r.translate(offset.x,offset.y);pane.place(r,false);
        return layout.kind;
    }
    private Surface label(int i){
        if(i==pool.size())pool.add(new Surface(true));
        Surface b=pool.get(i);
        if(!b.valid()){b.dispose();pool.set(i,b=new Surface(true));}
        return b;
    }
    private Set<Long> inFront(long mdi){
        Set<Long> front=new HashSet<>();long h=mdi;
        for(int i=0;i<pool.size()+32&&h!=0;i++){
            h=w.api.u("GetWindow","lli",h,3);
            if(h!=0&&w.pid(h)==ProcessHandle.current().pid())front.add(h);
        }
        return front;
    }
    // Leave room for keys entered between snapshots before deciding how much text fits.
    static int typingRoom(boolean editing,int height){
        return editing?2*height:0;
    }
    static int badgeWidth(boolean editing,int height,int available,int full,int brief){
        int budget=available-typingRoom(editing,height);
        if(full<=budget)return full;
        return brief<=budget?brief:0;
    }
    void paint(Scene scene){
        Target t=scene.t;
        if(disabled||scene.badges.isEmpty()||!t.valid()||!w.visible(t.ctrl)||w.minimized(t.root)){hide();return;}
        Point offset=w.origin(t.ctrl,t.root);
        Rectangle area=w.rect(t.ctrl,true);
        Rectangle root=w.rect(t.root,true);
        if(area.isEmpty()||offset.x<0||offset.y<0||offset.x+area.width>root.width+3||offset.y+area.height>root.height+3){hide();return;}
        long focus=w.foreground();
        Set<Long> front=inFront(t.mdi);
        int count=0;
        for(Badge spec:scene.badges){
            if(spec.x>=area.width||spec.y+spec.height>area.height)continue;
            Surface b=label(count);
            double scale=b.frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
            int needed=(int)Math.floor(spec.height/scale);
            int fontSize=Math.min(15,Math.max(8,needed-4));
            Font font=new Font(spec.prediction?"Consolas":"Segoe UI",spec.prediction?Font.PLAIN:Font.BOLD,fontSize);
            FontMetrics fm=b.label.getFontMetrics(font);
            while(fm.getHeight()>needed&&font.getSize()>8){font=font.deriveFont(font.getSize2D()-1);fm=b.label.getFontMetrics(font);}
            if(fm.getHeight()>needed+1)continue;
            boolean error=spec.level==Finding.Level.ERROR;
            String shortName=spec.level.label(),full=spec.prediction?spec.text:shortName+"  ·  "+spec.text;
            int available=Math.min(area.width-spec.x-(int)(6*scale),spec.space);
            int natural=(int)Math.ceil((fm.stringWidth(full)+12)*scale);
            int brief=spec.prediction?0:(int)Math.ceil((fm.stringWidth(shortName)+12)*scale);
            int width=badgeWidth(spec.editing,spec.height,available,natural,brief);
            // The underline and panel still carry the finding when neither label fits.
            if(width==0)continue;
            if(width!=natural)full=shortName;
            b.attach(t.root);b.line=spec.line;
            b.label.setText(full);b.label.setFont(font);
            b.label.setForeground(new Color(spec.prediction?0x376B6A:error?0x9E2630:0x834900));
            b.label.setBackground(new Color(spec.prediction?0xEBF5F4:error?0xFFE7E5:0xFFF0CC));
            int room=typingRoom(spec.editing,spec.height);
            b.place(new Rectangle(offset.x+spec.x+room,offset.y+spec.y,width,spec.height),!b.owned&&!front.contains(b.window)||focus!=lastFocus);
            count++;
        }
        for(int i=count;i<pool.size();i++)pool.get(i).hide();
        lastFocus=focus;
    }
}
