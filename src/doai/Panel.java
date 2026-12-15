package doai;

import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import static doai.Ui.*;

/** One controller per editor or watched file. Input, analysis and AI have separate work queues. */
final class Panel {
    static final class State {
        final Document doc;
        final List<Finding> rows;
        final String guess;
        final boolean fromAI;
        final double ms;
        State(Document doc,List<Finding> items,String guess,boolean fromAI,double ms){
            this.doc=doc;rows=items;this.guess=guess;this.fromAI=fromAI;this.ms=ms;
        }
    }
    final Main app;
    final String key;
    final boolean portable;
    final Path path;
    final Windows w;
    final Ink ink;
    final Dock dock;
    final Editor editor;
    final ChecksPane view;
    final JFrame floating;
    private final Checks.Engine engine=new Checks.Engine();
    final ScheduledThreadPoolExecutor loop=new ScheduledThreadPoolExecutor(1,r->{
        Thread t=new Thread(r,"DoAI live checks");t.setDaemon(true);return t;
    });
    private ScheduledFuture<?> timer;
    private volatile long revision;
    private volatile boolean inFlight;
    volatile State state;
    volatile boolean closed,paused,inline=true;
    volatile String mode="auto";
    volatile Agent.Answer answer;
    private String beforeStrip="auto",pending="",selected="codex";
    private Library lastLib;
    private Document last;
    private List<Finding> local=List.of(),merged=List.of(),afterTyping;
    private long revealAt;
    private Agent.Answer included;
    private double latency;
    private long refreshed,editedAt,nextIndex;
    private String issue="";
    
    AgentWindow chat;
    Reference reference;
    ReviewLog log;

    Panel(Main app,String key,boolean portable,Path path){
        this.app=app;this.key=key;this.portable=portable;this.path=path;
        w=nativeTab()?app.windows:null;
        ink=w==null?null:new Ink(w);
        view=new ChecksPane(this);
        dock=w==null?null:new Dock(w,view);
        floating=window("Live checks",421,660);floating.setAutoRequestFocus(false);
        floating.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        floating.addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent e){
                if(portable)position("auto");else close(true);
            }
        });
        editor=portable?new Editor(this):null;
        loop.setRemoveOnCancelPolicy(true);loop.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        view.message("Reading Stata's command index…");
    }
    boolean nativeTab(){return !portable&&path==null;}
    Document snapshot(){return editor!=null?editor.snapshot():state==null?null:state.doc;}
    Document fresh()throws Exception{
        if(portable)return Main.onUI(this::snapshot);
        return path==null?w.read(true):Document.file(path);
    }
    void open(String action,String provider)throws IOException{
        if(!provider.isEmpty())selected=provider;
        if(portable&&action.equals("demo")){
            if(editor.dirty)throw new IOException("This draft has unsaved changes. Save or close it before opening the practice file.");
            editor.practice();
        }
        if(portable){
            position(mode);Ui.show(editor.window);
            SwingUtilities.invokeLater(()->{if(!closed)editor.code.requestFocusInWindow();});
        }else if(path!=null)floatView(null);
        if(List.of("dock","side","bottom","float").contains(action))position(action.equals("dock")?"auto":action);
        if(action.equals("history"))history();
        if(action.equals("library"))library();
        if(List.of("agent","review","predict").contains(action)){
            pending=action;
            if(state!=null){pending="";agent(action,selected);}
        }
        if(paused&&action.equals("watch"))toggle();
        view.refreshLayout();schedule(0);
    }
    void editCopy(Document d){
        try{
            Panel draft=app.panels.get("draft");
            if(draft==null){
                draft=new Panel(app,"draft",true,null);app.panels.put("draft",draft);
            }else if(!draft.editor.canDiscard())return;
            draft.editor.load(d.name,d.text,true);draft.open("watch","");
        }catch(Exception e){error(view,Main.message(e));}
    }
    void agent(String action,String provider){
        if(paused){view.footer.setText("Resume checking before requesting a review.");return;}
        if(!provider.isEmpty())selected=provider;
        if(chat==null)chat=new AgentWindow(this,selected);
        chat.open(action,provider);
    }
    void library(){if(reference==null)reference=new Reference(this);reference.open();}
    void history(){if(log==null)log=new ReviewLog();log.open();}
    private boolean placedForEditor;
    private void floatView(Document d){
        if(floating.getContentPane()!=view)floating.setContentPane(view);
        if(d==null)placedForEditor=false;
        else if(w!=null&&(!placedForEditor||!floating.isVisible())){
            floating.setLocation(Dock.floatOnScreen(w.rect(d.frame,false),floating.getSize()));
            placedForEditor=true;
        }
        if(!floating.isVisible())floating.setVisible(true);
    }
    void position(String value){
        mode=value;
        if(portable){
            if(mode.equals("float")){
                editor.split.setRightComponent(null);editor.split.setDividerSize(0);floatView(null);
            }else{
                floating.setVisible(false);editor.split.setRightComponent(view);editor.split.setDividerSize(5);
                SwingUtilities.invokeLater(()->{if(!closed)editor.split.setDividerLocation(Math.max(200,editor.window.getWidth()-374));});
            }
        }else if(dock!=null){
            dock.disabled=false;
            if(mode.equals("float")){
                dock.release();
                // A direct doai float needs the first live editor bounds before display.
                if(state!=null&&!w.minimized(state.doc.frame))floatView(state.doc);
            }
            else if(paused&&state!=null)arrange(new Dock.Scene(new Dock.Target(w,state.doc),w.api.u("GetDpiForWindow","il",state.doc.frame)/96.0),state.doc);
        }
        view.refreshLayout();refresh();
    }
    void strip(){if(!mode.equals("strip")){beforeStrip=mode;position("strip");}else position(beforeStrip);}
    void toggleInline(){
        inline=!inline;
        if(dock!=null&&!inline)dock.hide();
        if(editor!=null)editor.decorate(inline?state:null);refresh();
    }
    void toggle(){
        paused=!paused;
        if(paused){
            if(chat!=null)chat.suspend("Paused");answer=null;
            if(dock!=null)dock.hide();if(editor!=null)editor.decorate(null);
            view.message("Checking is paused. Choose Resume to check the latest version.");
        }else view.message("Checking the latest version…");
        view.refreshLayout();refresh();
    }
    void edited(){revision++;schedule(34);}
    void refresh(){revision++;schedule(0);}
    private synchronized void schedule(int millis){
        if(closed||loop.isShutdown())return;
        if(timer!=null)timer.cancel(false);
        timer=loop.schedule(this::poll,millis,TimeUnit.MILLISECONDS);
    }
    private void later(Runnable fn){
        SwingUtilities.invokeLater(()->{if(!closed)fn.run();});
    }
    private Document read()throws Exception{
        if(path!=null){
            Document file=Document.file(path);
            if(!portable)return file;
            return Main.onUI(()->{if(!closed)editor.watch(file);return snapshot();});
        }
        return portable?Main.onUI(this::snapshot):w.read(false);
    }
    static List<Finding> combine(List<Finding> local,Agent.Answer a){
        if(a==null||a.findings.isEmpty())return local;
        List<Finding> all=new ArrayList<>(local);all.addAll(a.findings);all.sort(Finding.ORDER);
        return List.copyOf(all);
    }
    // Hold only the command token still being typed. A saved file, an
    // explicit check and the rest of the current document remain immediate.
    static List<Finding> whileTyping(Document d,List<Finding> all){
        if(!d.editable||!d.simple||d.start!=d.end||d.end<=0||all.isEmpty())return all;
        int row=d.line(d.end),lo=0,hi=all.size();
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(all.get(mid).line<row)lo=mid+1;else hi=mid;
        }
        for(int i=lo;i<all.size();i++){
            Finding f=all.get(i);
            if(f.line!=row)break;
            if(f.end!=d.end||!(f.code.equals("UNKNOWN")||f.code.equals("TYPO")||
               f.code.equals("SSC")||f.code.equals("REPEAT")&&f.level==Finding.Level.WARNING))continue;
            List<Finding> copy=new ArrayList<>(all);
            copy.remove(i);return List.copyOf(copy);
        }
        return all;
    }
    private void poll(){
        if(closed)return;
        long generation=revision;int delay=portable?350:68;
        try{
            if(paused){
                if(ink!=null)ink.reset();last=null;delay=350;return;
            }
            if(System.nanoTime()>nextIndex){
                nextIndex=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
                app.index.tick();
            }
            Document d=read();if(d==null)return;
            Library lib=app.index.get();
            if(closed||paused)return;
            boolean changed=lastLib!=lib||!d.same(last);
            boolean cursor=changed||!d.sameCursor(last);
            boolean ready=!changed&&afterTyping!=null&&(cursor||System.nanoTime()-revealAt>=0);
            if(changed)editedAt=System.currentTimeMillis();
            if(changed){
                long start=System.nanoTime();
                List<Finding> found=engine.check(lib,d);
                latency=(System.nanoTime()-start)*1e-6;
                // A same-length edit, tab switch or undo can finish during the scan.
                if(w!=null&&(w.msg(d.editor,2183)!=d.bytes||!d.same(w.read(true)))){
                    last=null;delay=8;return;
                }
                if(portable&&!d.same(Main.onUI(this::snapshot))){last=null;delay=8;return;}
                boolean typing=last!=null&&d.id.equals(last.id)&&!d.text.equals(last.text);
                local=typing?whileTyping(d,found):found;
                afterTyping=local==found?null:found;
                if(afterTyping!=null)revealAt=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(300);
                lastLib=lib;editedAt=System.currentTimeMillis();
            }else if(ready){
                local=afterTyping;afterTyping=null;
            }
            Agent.Answer a=answer;
            if(a!=null&&!a.query.stillValid(d))a=null;
            boolean reviewed=included!=a;
            if(changed||reviewed||ready){merged=combine(local,a);included=a;}
            State previous=state;
            boolean publish=cursor||reviewed||previous==null||!issue.isEmpty()||previous.rows!=merged||generation!=shown;
            String suggestion=publish?(a!=null&&a.query.doc.sameCursor(d)&&!a.completion.isEmpty()?a.completion:Predict.get(lib,d)):previous.guess;
            if(closed||paused)return;
            if(ink!=null){if(inline)ink.update(d,merged);else ink.reset();}
            State next=publish?new State(d,merged,suggestion,a!=null,latency):previous;
            last=d;
            boolean active=w!=null&&w.foreground()==d.frame;
            boolean geometry=dock!=null&&(publish||System.nanoTime()-refreshed>(active?95000000L:200000000L));
            if(geometry||publish||System.nanoTime()-refreshed>600000000L){
                Dock.Scene scene=dock==null?null:dock.scene(d,inline?ink.marks():List.of(),inline?suggestion:"");
                long at=editedAt;
                boolean inactiveInk=ink!=null&&ink.unavailable();
                final boolean action=publish;
                if(!closed&&!paused){
                    refreshed=System.nanoTime();
                    later(()->{
                        if(closed||paused||generation!=revision)return;
                        state=next;shown=generation;
                        if(scene!=null)arrange(scene,d);
                        if(action){
                            if(answer!=null&&!answer.query.stillValid(d))answer=null;
                            view.display(next,inactiveInk,dock==null?"":dock.notice);
                            if(portable)editor.decorate(next);
                        }
                        if(!pending.isEmpty()){String request=pending;pending="";agent(request,selected);}
                        if(chat!=null)chat.observed(next,active,at);
                    });
                }
            }
            issue="";
            // Typing or moving the cursor is a better activity signal than system focus
            // during screenshots, input-method popups and remote desktop sessions.
            boolean recent=System.currentTimeMillis()-editedAt<2100;
            delay=afterTyping!=null?28:path!=null?380:portable?420:changed||cursor||recent?22:active?37:88;
        }catch(Throwable ex){
            if(closed)return;
            String msg=Main.message(ex);
            // A tab or caret changed during a snapshot. Avoid an entire extra keystroke of lag.
            delay=msg.equals(Document.BUSY)?(System.currentTimeMillis()-editedAt<2100?17:90):320;
            if(msg.equals(Document.BUSY))return;
            if(msg.equals(Windows.MINIMIZED)&&dock!=null){
                delay=180;
                if(!msg.equals(issue)){
                    issue=msg;
                    later(()->{dock.suspend();floating.setVisible(false);});
                }
                return;
            }
            if(!msg.equals(issue)){
                issue=msg;last=null;
                if(ink!=null)try{ink.reset();}catch(Windows.Unavailable ignored){}
                later(()->{
                    if(paused)return;
                    state=null;answer=null;view.message(msg);
                    if(chat!=null)chat.unavailable(msg);
                    if(dock!=null){dock.hide();dock.release();floatView(null);}
                    if(portable)editor.decorate(null);
                    if(!pending.isEmpty()&&pending.equals("agent")){pending="";agent("agent",selected);}
                });
            }
        }finally{
            synchronized(this){if(!closed&&generation==revision)schedule(delay);}
        }
    }
    private volatile long shown=-1;
    private void arrange(Dock.Scene s,Document d){
        if(dock==null)return;
        try{
            String kind=dock.arrange(s,mode);
            if(kind.equals(Dock.WAITING)){
                if(!mode.equals("float"))floating.setVisible(false);
                return;
            }
            if(kind.isEmpty())floatView(d);
            else floating.setVisible(false);
            if(inline&&!paused)dock.paint(s);else dock.hide();
            dock.notice="";
        }catch(Windows.Unavailable|IllegalComponentStateException ex){
            dock.close();dock.disabled=true;
            dock.notice=ex instanceof Windows.Unavailable?ex.getMessage():"Using the floating panel.";
            floatView(d);
        }
    }
    void navigate(boolean back){
        State s=state;
        if(s==null||s.rows.isEmpty())return;
        int n=Finding.nextLine(s.rows,s.doc.line(s.doc.start),back);
        view.focus(n);jumpTo(n);
    }
    boolean jump(Document d,int n){
        if(editor!=null)return editor.go(d,n);
        return w!=null&&w.go(d,n);
    }
    void jumpTo(int n){
        State s=state;if(s==null||paused)return;
        if(editor!=null){jump(s.doc,n);return;}
        if(w==null)return;
        loop.execute(()->{
            boolean ok=false;try{ok=w.go(s.doc,n);}catch(Windows.Unavailable ignored){}
            if(!ok)later(()->view.footer.setText("Source changed. Choose the new finding."));
            refresh();
        });
    }
    void insert(){
        State s=state;
        if(inFlight||paused||s==null||s.guess.isEmpty()||!s.doc.caret())return;
        if(editor!=null){if(!editor.insert(s.doc,s.guess))view.footer.setText("Cursor changed. No insert.");return;}
        if(w==null)return;inFlight=true;view.insert.setEnabled(false);
        loop.execute(()->{
            boolean ok=false;
            try{ok=w.insert(s.doc,s.guess);}catch(Windows.Unavailable ignored){}
            final boolean result=ok;
            later(()->{inFlight=false;view.insert.setEnabled(true);
                view.footer.setText(result?"Inserted   ·   Undo in Stata":"Cannot confirm insertion. Check the cursor and source.");});
            refresh();
        });
    }
    boolean close(boolean explicit){
        if(closed)return true;
        if(editor!=null&&editor.dirty&&(!explicit||!editor.canDiscard())){
            Ui.show(editor.window);
            editor.position.setText("Draft kept open. Save a copy or close this window.");return false;
        }
        closed=true;app.panels.remove(key,this);
        if(chat!=null)chat.close();if(reference!=null)reference.close();if(log!=null)log.close();
        if(dock!=null)dock.close();
        if(editor!=null)editor.window.dispose();
        floating.dispose();
        synchronized(this){
            if(timer!=null)timer.cancel(false);
            if(ink!=null)loop.execute(()->{
                for(int i=0;i<3;i++)try{ink.reset();return;}catch(Windows.Unavailable ignored){}
            });
            loop.shutdown();
        }
        if(app.ended&&app.panels.isEmpty())Background.IO.execute(()->{
            try{loop.awaitTermination(1,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            System.exit(0);
        });
        return true;
    }
}
