package doai;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.*;
import static doai.Ui.*;

/** Read-only, selectable replies. The layout uses the available width at every DPI. */
final class ReplyView extends JPanel implements Scrollable {
    private static final long serialVersionUID=1L;
    private static final int PAD=12;
    private final transient List<Turn> history=new ArrayList<>();
    private final transient Consumer<String> copy;
    final JPanel suggested=box(0);
    String latest="";
    final JScrollPane conversation;
    private long version;
    static final class Turn {
        final Agent.Answer answer;
        final boolean current;
        final int size;
        int visible=10;
        /** Notes stay behind a button when the reply also has errors or warnings. */
        boolean notes;
        Turn(Agent.Answer reply,boolean valid){
            answer=reply;current=valid;
            int len=reply.query.question.length()+reply.summary.length()+reply.code.length();
            for(Finding f:reply.findings)len+=f.title.length()+f.detail.length()+f.fix.length();
            size=len;
        }
    }
    ReplyView(Consumer<String> copy){
        super(null);this.copy=copy;
        setBackground(PAPER);setOpaque(true);
        conversation=scroll(this);
        conversation.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        getAccessibleContext().setAccessibleName("Conversation");
        reset();
    }
    @Override public Dimension getPreferredScrollableViewportSize(){return new Dimension(520,350);}
    @Override public boolean getScrollableTracksViewportWidth(){return true;}
    @Override public boolean getScrollableTracksViewportHeight(){return false;}
    @Override public int getScrollableUnitIncrement(Rectangle r,int axis,int direction){return 23;}
    @Override public int getScrollableBlockIncrement(Rectangle r,int axis,int direction){return Math.max(23,r.height-32);}
    int measure(int width,boolean assign){
        int y=PAD,space=Math.max(24,width-PAD*2);
        for(Component c:getComponents()){
            int h;
            if(c instanceof StataCode)h=((StataCode)c).height(space);
            else {
                if(c instanceof JTextArea&&c.getWidth()!=space){
                    Dimension saved=c.getSize();
                    c.setSize(space,Short.MAX_VALUE);
                    h=c.getPreferredSize().height;
                    if(!assign)c.setSize(saved);
                }else h=c.getPreferredSize().height;
            }
            if(assign)c.setBounds(PAD,y,space,h);
            y+=h+8;
        }
        return y+5;
    }
    @Override public Dimension getPreferredSize(){
        int width=getParent()instanceof JViewport?((JViewport)getParent()).getExtentSize().width:getWidth();
        if(width<20)width=getWidth();
        return new Dimension(1,measure(width<20?555:width,false));
    }
    @Override public void doLayout(){measure(getWidth(),true);}
    static JTextArea prose(String value,int size,boolean bold,Color ink){
        JTextArea text=Ui.text(value,false,false);
        text.setFont(font(size,bold));text.setForeground(ink);
        text.setBorder(new EmptyBorder(0,0,0,0));text.setCaretPosition(0);
        return text;
    }
    static String heading(Agent.Answer a){return Provider.title(a.query.provider);}
    void reset(){
        history.clear();removeAll();version++;latest="";
        add(prose("Ask about your Stata code",16,true,INK));
        add(prose("Select a few lines or leave the question blank to review the tab. Preview the outgoing text before sending.",13,false,SLATE));
        add(prose("Try asking",12,true,TEAL));
        add(prose("Why does my loop return r(198)? Show the corrected loop.",14,false,INK));
        add(prose("DoAI never executes a reply. Check each suggestion before using it.",12,false,SLATE));
        setSnippet("");
        refresh(0);
    }
    void setSnippet(String code){
        latest=StataCode.clean(code);
        suggested.removeAll();
        if(!latest.isBlank())suggested.add(new StataCode(latest,"Stata   /   Suggested code",true,copy),BorderLayout.CENTER);
        else{
            JLabel empty=label("No code to display. See Conversation for the explanation.",13,SLATE,false);
            empty.setBorder(inset(18,12));suggested.add(empty,BorderLayout.NORTH);
        }
        suggested.revalidate();suggested.repaint();
    }
    void refresh(int y){
        revalidate();repaint();
        long stamp=++version;
        SwingUtilities.invokeLater(()->{
            if(stamp!=version)return;
            JViewport v=conversation.getViewport();
            v.setViewPosition(new Point(0,Math.min(y,Math.max(0,getPreferredSize().height-v.getHeight()))));
        });
    }
    void failure(String message){
        add(prose(message,13,true,RED));refresh(Integer.MAX_VALUE);
    }
    void answer(Agent.Answer a,boolean valid){
        Turn turn=new Turn(a,valid);
        int size=turn.size;
        for(Turn t:history)size+=t.size;
        while(!history.isEmpty()&&(size>42000||history.size()>=8)){
            size-=history.remove(0).size;
        }
        history.add(turn);
        setSnippet(StataCode.primary(a));
        rebuild(-1);
    }
    void rebuild(int keep){
        removeAll();
        int latestY=0;
        for(int i=0;i<history.size();i++){
            if(i>0) {
                JPanel line=box(0);line.setBorder(new MatteBorder(1,0,0,0,BORDER));
                add(line);
            }
            if(i==history.size()-1)latestY=getComponentCount();
            turn(history.get(i));
        }
        refresh(keep<0?0:keep);
        if(keep<0&&latestY>0){
            long stamp=version;
            final int index=latestY;
            SwingUtilities.invokeLater(()->{
                if(version!=stamp)return;
                JViewport v=conversation.getViewport();
                int y=Math.max(0,getComponent(index).getY()-PAD);
                v.setViewPosition(new Point(0,Math.min(y,Math.max(0,getPreferredSize().height-v.getHeight()))));
            });
        }
    }
    void block(String code,String name){
        add(new StataCode(code,name,false,copy));
    }
    // Only Stata or unlabelled fenced blocks are given a code surface.
    // All other content stays literal. No Markdown, HTML or embedded object renderer.
    void explanation(String value,Set<String> shown){
        String s=value.replace("\r\n","\n").replace('\r','\n');
        int start=0,cursor=0,blocks=0;
        while(cursor<s.length()&&blocks<8){
            int i=s.indexOf("```",cursor);
            if(i<0)break;
            int eol=s.indexOf('\n',i);
            if(eol<0)break;
            if(!s.substring(s.lastIndexOf('\n',i)+1,i).isBlank()){cursor=eol+1;continue;}
            int end=s.indexOf("\n```",eol);
            if(end<0)break;
            cursor=end+4;
            String raw=s.substring(i,cursor),code=StataCode.clean(raw);
            if(code.equals(raw)||code.isBlank())continue;
            String preceding=s.substring(start,i).strip();
            if(!preceding.isEmpty())add(prose(preceding,14,false,INK));
            if(shown.add(code.strip()))block(code,"Stata");
            start=cursor;blocks++;
        }
        String after=s.substring(start).strip();if(!after.isEmpty())add(prose(after,14,false,INK));
    }
    void turn(Turn t){
        Agent.Answer a=t.answer;
        if(!a.query.question.isBlank()){
            JTextArea q=prose(a.query.question,13,true,INK);q.setBackground(ICE);q.setBorder(inset(7,10));add(q);
        }
        JPanel header=box(9);
        header.add(tag(heading(a),TEAL,MINT),BorderLayout.WEST);
        header.add(label(a.model+"   ·   "+a.effort,12,SLATE,false),BorderLayout.CENTER);
        if(!t.current)header.add(tag("Earlier version",AMBER,HONEY),BorderLayout.EAST);
        else if(!a.findings.isEmpty())header.add(label(a.findings.size()==1?"1 finding":a.findings.size()+" findings",12,SLATE,true),BorderLayout.EAST);
        add(header);
        Set<String> shown=new HashSet<>();
        explanation(a.summary,shown);
        String main=StataCode.primary(a);
        if(!main.isBlank()&&shown.add(main.strip())){
            int at=0;
            for(Finding f:a.findings)if(StataCode.clean(f.fix).strip().equals(main.strip())){
                if(at!=0&&at!=f.line){at=0;break;}at=f.line;
            }
            block(main,at>0?"Stata   ·   Line "+at:"Stata   ·   Suggested code");
        }
        List<Finding> rows=new ArrayList<>(a.findings);
        rows.sort(Comparator.comparing((Finding f)->f.level).thenComparingInt(f->f.line));
        int weighty=(int)rows.stream().filter(f->f.level!=Finding.Level.NOTE).count(),limit=t.notes||weighty==0?rows.size():weighty;
        for(int i=0;i<Math.min(t.visible,limit);i++){
            Finding f=rows.get(i);
            JTextArea title=prose("Line "+f.line+"    "+f.level.label()+"    "+f.title,13,true,color(f.level));
            title.setBackground(tint(f.level));
            title.setBorder(new CompoundBorder(new MatteBorder(0,3,0,0,color(f.level)),inset(5,8)));
            add(title);
            if(!f.detail.isBlank())explanation(f.detail,shown);
            String fix=StataCode.clean(f.fix);
            if(!fix.isBlank()&&shown.add(fix.strip()))block(fix,"Stata   ·   Line "+f.line);
        }
        int left=rows.size()-Math.min(t.visible,limit);
        if(left>0){
            boolean only=limit<rows.size()&&t.visible>=limit;
            JButton more=button(only?left==1?"Show 1 note":"Show "+left+" notes":"Show more findings ("+left+" remaining)","Reveal more findings from this reply",()->{
                int y=conversation.getViewport().getViewPosition().y;
                if(only){t.notes=true;t.visible=Math.max(t.visible,limit)+10;}else t.visible+=10;
                rebuild(y);
            });
            add(more);
        }
    }
}
