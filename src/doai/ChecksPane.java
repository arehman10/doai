package doai;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.border.*;
import static doai.Ui.*;

/** A fixed-height list renders only visible rows, even when a long file has many findings. */
final class ChecksPane extends JPanel {
    private static final long serialVersionUID=1;
    final transient Panel owner;
    final JLabel status=tag("Starting",TEAL,MINT),document=label("Reading the editor…",12,SLATE,false),
        tally=label("Checks",13,TEAL,true),footer=label("Local checks",11,SLATE,false),
        summary=label("Reading Stata help…",14,INK,true),level=tag("Note",TEAL,MINT),
        completion=label("",14,TEAL,false);
    final JTextArea replacement=preview();
    final JButton pause,layout,compact,insert,copy,go,back,forward,agentButton;
    final JPanel change=box(3),suggest=box(5),outer=box(0),centre=box(0),details=box(5),nav=box(0),top=box(2);
    final JList<Finding> list=new JList<>();
    final JScrollPane issues=scroll(list);
    final JTextArea why=text("",false,false);
    final Advice advice=new Advice(why,change);
    final JScrollPane explanation=scroll(advice);
    final JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT);
    final CardLayout cards=new CardLayout();
    final JPanel area=panel(cards,PAPER);
    final JTextArea empty=text("",false,false);
    private transient List<Finding> items=List.of();
    private boolean updating,wide,initialized,showingMessage=true;
    private int divider=-1;
    private String fix="";
    private final transient CopyAction copier;
    private boolean keepRefusal;
    private String copyNotice,normalFooter;
    private final transient javax.swing.Timer copyTimer=new javax.swing.Timer(2500,e->clearCopyNotice());
    private static final String NOT_COPIED="Nothing copied. Check the latest suggestion and retry.";
    /** Sizing the display-only preview repeatedly changes its text. A normal caret
     * then scrolls to that text asynchronously, even after the edit row was hidden. */
    static JTextArea preview(){
        JTextArea t=text("",false,false);
        t.setCaret(new javax.swing.text.DefaultCaret(){
            private static final long serialVersionUID=1;
            @Override protected void adjustVisibility(Rectangle r){}
        });
        return t;
    }
    /** Keep the qualification above its edit, even in a shallow bottom dock.
     * The Copy row follows the explanation when both cannot fit at once. */
    static final class Advice extends JPanel implements Scrollable {
        private static final long serialVersionUID=1;
        private final JTextArea why;
        private int opening;
        Advice(JTextArea text,JPanel edit){
            super(new BorderLayout(0,5));setBackground(PAPER);
            why=text;
            why.setCaret(new javax.swing.text.DefaultCaret(){
                private static final long serialVersionUID=1;
                @Override protected void adjustVisibility(Rectangle r){
                    if(opening==0||getDot()!=0)super.adjustVisibility(r);
                }
            });
            add(text,BorderLayout.CENTER);add(edit,BorderLayout.SOUTH);
        }
        void open(String detail){
            // Suppress queued caret jumps from loading this message. A later
            // reset of the viewport itself would undo a reader's first scroll.
            opening++;content(why,detail);why.setCaretPosition(0);
            SwingUtilities.invokeLater(()->opening--);
        }
        @Override public boolean getScrollableTracksViewportWidth(){return true;}
        @Override public boolean getScrollableTracksViewportHeight(){
            return getParent()!=null&&getPreferredSize().height<=getParent().getHeight();
        }
        @Override public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        @Override public int getScrollableUnitIncrement(Rectangle r,int axis,int direction){return 18;}
        @Override public int getScrollableBlockIncrement(Rectangle r,int axis,int direction){return Math.max(18,r.height-18);}
    }
    private static final class Rows extends AbstractListModel<Finding>{
        private static final long serialVersionUID=1;
        final transient List<Finding> items;
        Rows(List<Finding> rows){items=rows;}
        @Override public int getSize(){return items.size();}
        @Override public Finding getElementAt(int n){return items.get(n);}
    }
    ChecksPane(Panel p){
        super(new BorderLayout());owner=p;setBackground(PAPER);setBorder(new LineBorder(BORDER));
        pause=button("Pause","Pause or resume checking",p::toggle);
        layout=button("Move","Change panel position",this::menu);
        compact=button("−","Collapse or expand the panel",p::strip);
        JButton close=button("×","Close DoAI",()->p.close(true));close.setFont(font(17,true));close.setBorder(inset(2,7));
        JLabel brand=label("DoAI",18,INK,true);
        JPanel left=row(5,brand,status),right=row(0,layout,pause,compact,close);
        top.setBorder(new CompoundBorder(line(),inset(4,4)));top.add(left,BorderLayout.WEST);top.add(right,BorderLayout.EAST);
        add(top,BorderLayout.NORTH);
        outer.setBackground(ICE);add(outer,BorderLayout.CENTER);
        document.setBorder(new EmptyBorder(0,4,3,5));
        agentButton=button("Agent","Ask about your code or preview a review",()->p.agent("agent",""));
        JButton library=button("Library","Search installed Stata help and community names",p::library);
        back=button("‹","Previous finding",()->p.navigate(true));forward=button("›","Next finding",()->p.navigate(false));
        for(JButton b:List.of(back,forward)){b.setFont(font(18,true));b.setBorder(inset(0,7));}
        nav.setBorder(new CompoundBorder(line(),inset(1,5)));
        nav.add(row(2,tally,back,forward),BorderLayout.WEST);nav.add(row(2,agentButton,library),BorderLayout.EAST);
        JPanel head=box(0);head.add(nav,BorderLayout.NORTH);head.add(document,BorderLayout.SOUTH);outer.add(head,BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setFixedCellHeight(44);list.setFixedCellWidth(170);
        list.setCellRenderer(new Renderer());
        list.addListSelectionListener(e->{if(!updating&&!e.getValueIsAdjusting())select();});
        list.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e){
                if(e.getClickCount()==2&&list.locationToIndex(e.getPoint())>=0)jump();
            }
        });
        key(list,"ENTER",this::jump);
        issues.setMinimumSize(new Dimension(145,54));issues.setPreferredSize(new Dimension(230,165));
        go=button("Go to line","Jump to this line in the same snapshot",this::jump);
        copyTimer.setRepeats(false);
        copy=button("Copy","Copy suggested text to the clipboard",()->copyTo(text->{
            clipboard(text,footer);showCopyNotice(footer.getText());
        }));
        copier=new CopyAction(list,copy,()->!owner.closed&&!owner.paused&&copy.isShowing()
            &&owner.state!=null&&owner.state.rows==items&&currentAnswer(list.getSelectedValue(),owner.answer)
            ?owner.state:null,owner::verifyCopy,()->{
                if(owner.closed||owner.paused)return;
                showCopyNotice(NOT_COPIED);owner.refresh();
            });
        JPanel meta=box(3);meta.add(level,BorderLayout.WEST);meta.add(go,BorderLayout.EAST);meta.setPreferredSize(new Dimension(100,26));
        JPanel desc=box(3);desc.add(meta,BorderLayout.NORTH);desc.add(summary,BorderLayout.SOUTH);
        why.setBorder(null);why.setFont(font(13,false));
        details.add(desc,BorderLayout.NORTH);details.add(explanation,BorderLayout.CENTER);
        replacement.setFont(mono(13));replacement.setBorder(inset(2,6));replacement.setOpaque(false);replacement.setFocusable(false);replacement.setCursor(Cursor.getDefaultCursor());change.setBackground(MINT);
        ComponentAdapter fit=new ComponentAdapter(){
            @Override public void componentResized(ComponentEvent e){fitReplacement();}
            @Override public void componentShown(ComponentEvent e){fitReplacement();}
        };
        replacement.addComponentListener(fit);details.addComponentListener(fit);
        explanation.getViewport().addComponentListener(fit);change.addComponentListener(fit);
        change.add(replacement,BorderLayout.CENTER);change.add(copy,BorderLayout.EAST);
        details.setBorder(inset(7,10));details.setMinimumSize(new Dimension(152,90));change.setVisible(false);
        split.setBorder(null);split.setDividerSize(3);split.setBackground(BORDER);split.setContinuousLayout(true);
        split.setLeftComponent(issues);split.setRightComponent(details);split.setResizeWeight(.45);
        area.add(split,"list");empty.setForeground(SLATE);empty.setBorder(inset(15,14));area.add(scroll(empty),"empty");
        centre.add(area,BorderLayout.CENTER);outer.add(centre,BorderLayout.CENTER);
        insert=primary("Insert","Insert this suffix at the unchanged cursor. Undo in Stata.",p::insert);
        completion.setFont(mono(13));
        suggest.add(label("Next",12,TEAL,true),BorderLayout.WEST);suggest.add(completion,BorderLayout.CENTER);suggest.add(insert,BorderLayout.EAST);
        suggest.setBorder(inset(3,8));suggest.setBackground(MINT);suggest.setVisible(false);
        footer.setBorder(inset(4,8));footer.setOpaque(true);footer.setBackground(ICE);
        footer.addPropertyChangeListener("text",e->{
            if(copyNotice!=null&&!copyNotice.equals(e.getNewValue()))clearCopyNotice();
        });
        JPanel foot=box(0);foot.add(suggest,BorderLayout.NORTH);foot.add(footer,BorderLayout.SOUTH);outer.add(foot,BorderLayout.SOUTH);
        addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){arrange();}});
        area.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){arrange();}});
        refreshLayout();
    }
    void refreshLayout(){
        boolean strip=owner.mode.equals("strip");compact.setText(strip?"+":"−");
        compact.setVisible(owner.nativeTab()&&!owner.mode.equals("float"));layout.setVisible(owner.nativeTab()||owner.portable);
        outer.setVisible(!strip);pause.setText(owner.paused?"Resume":"Pause");
        refreshStatus();
        revalidate();repaint();
    }
    private void menu(){
        JPopupMenu pop=new JPopupMenu();
        if(owner.nativeTab()){
            option(pop,"Fit to editor",()->owner.position("auto"));
            option(pop,"Right side",()->owner.position("side"));
            option(pop,"Bottom",()->owner.position("bottom"));
            option(pop,"Floating window",()->owner.position("float"));
        }else{
            option(pop,"Beside code",()->owner.position("auto"));
            option(pop,"Floating window",()->owner.position("float"));
        }
        pop.addSeparator();
        option(pop,owner.inline?"Hide inline warnings":"Show inline warnings",owner::toggleInline);
        option(pop,"Review history",owner::history);
        pop.show(layout,0,layout.getHeight());
    }
    static void option(JPopupMenu menu,String name,Runnable fn){JMenuItem i=new JMenuItem(name);i.addActionListener(e->fn.run());menu.add(i);}
    static int listHeight(int areaHeight,int rows){
        // A single warning only needs one row. Leave the explanation visible below it.
        return Math.max(54,Math.min((int)(areaHeight*.48),44*Math.min(rows,1000)+4));
    }
    void fitReplacement(){
        if(replacement.getWidth()<=12||fix.isEmpty())return;
        int most=Math.max(1,Math.min(4,details.getHeight()/55));
        // A scrolling explanation keeps its full height before the proposal.
        int two=2*replacement.getFontMetrics(mono(11)).getHeight()+4;
        int extent=explanation.getViewport().getExtentSize().height;
        if(most==1&&extent>=two&&(explanation.getVerticalScrollBar().isVisible()
            ||why.getPreferredSize().height+5+two<=extent))most=2;
        int height=previewHeight(replacement,fix.replace('\n',' '),most,copy.getPreferredSize().height);
        if(!replacement.isPreferredSizeSet()||replacement.getPreferredSize().height!=height){
            replacement.setPreferredSize(new Dimension(10,height));change.revalidate();
        }
    }
    static int previewHeight(JTextArea field,String text,int most,int least){
        int height=fitted(field,text,field.getWidth(),most,least);
        // A newly visible scrollbar can wrap the last word after the preferred-span estimate.
        // Outer scrolling cannot expose a line clipped inside the text area.
        int end=field.getDocument().getLength()-1;
        if(end>=0&&field.getHeight()>0)try{
            var last=field.modelToView2D(end);
            if(last!=null)height=Math.max(height,(int)Math.ceil(last.getMaxY())+field.getInsets().bottom);
        }catch(javax.swing.text.BadLocationException ignored){}
        return height;
    }
    /** Puts the text in, and gives the height that it needs. A smaller letter comes before a second line. What does not fit in the lines there may be ends with …, and the tooltip has all of it. */
    static int fitted(JTextArea t,String text,int width,int most,int least){
        int room=Math.max(1,width-12),size=13;
        while(size>11&&t.getFontMetrics(mono(size)).stringWidth(text)>room)size--;
        if(!t.getFont().equals(mono(size)))t.setFont(mono(size));
        int lines=lines(t,text,room);boolean cut=lines>most;
        if(cut){
            int fits=0,over=text.length();
            while(fits+1<over){int n=(fits+over)/2;if(lines(t,text.substring(0,n).strip()+" …",room)<=most)fits=n;else over=n;}
            lines=Math.min(most,lines(t,text.substring(0,fits).strip()+" …",room));
        }
        t.setToolTipText(!cut?null:"<html><div width=420>"+text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")+"</div></html>");
        int height=lines*t.getFontMetrics(t.getFont()).getHeight(),edge=Math.max(2,(least-height)/2);
        if(t.getInsets().top!=edge)t.setBorder(inset(edge,6));
        return height+2*edge;
    }
    private static int lines(JTextArea t,String text,int room){
        if(!t.getText().equals(text))t.setText(text);
        javax.swing.text.View v=t.getUI().getRootView(t);v.setSize(room,Short.MAX_VALUE);
        return Math.max(1,Math.round(v.getPreferredSpan(javax.swing.text.View.Y_AXIS)/t.getFontMetrics(t.getFont()).getHeight()));
    }
    void arrange(){
        int width=getWidth(),height=getHeight();
        if(width<=1||height<=1)return;
        boolean sideBySide=width>=514;
        if(!initialized||sideBySide!=wide){
            initialized=true;wide=sideBySide;
            split.setOrientation(wide?JSplitPane.HORIZONTAL_SPLIT:JSplitPane.VERTICAL_SPLIT);divider=-1;
        }
        document.setVisible(height>=310);summary.setVisible(!wide||height>=250);
        footer.setVisible(height>=255||!suggest.isVisible());
        refreshStatus();
        int size=wide?area.getWidth():area.getHeight();
        if(size>0&&size!=divider){
            divider=size;int n=wide?Math.max(167,(int)(size*.41)):listHeight(size,items.size());
            split.setDividerLocation(n);
        }
    }
    // A user may reset or replace an agent review before the next list is shown.
    static boolean currentAnswer(Finding selected,Agent.Answer answer){
        if(selected==null)return false;
        if(!selected.code.equals("AI"))return true;
        if(answer!=null)for(Finding row:answer.findings)if(row==selected)return true;
        return false;
    }
    /** Only Swing reads or updates the selection. A later Copy supersedes every pending one. */
    static final class CopyAction {
        private static long latest;
        final JList<Finding> list;
        final JButton button;
        final Supplier<Panel.State> current;
        final BiConsumer<Panel.CopyRequest,Consumer<Boolean>> verify;
        final Runnable refused;
        private Panel.State source;
        private Finding row;
        private int index;
        private long version;
        private boolean pending;
        CopyAction(JList<Finding> list,JButton button,Supplier<Panel.State> current,
                   BiConsumer<Panel.CopyRequest,Consumer<Boolean>> verify,Runnable refused){
            this.list=list;this.button=button;this.current=current;this.verify=verify;this.refused=refused;
        }
        boolean selectedReview(){return source!=null&&source.selectionOnly&&row!=null&&row.code.equals("AI");}
        void reset(Panel.State published,String fix){
            version++;source=published;row=list.getSelectedValue();index=list.getSelectedIndex();
            // Cancel a held press before making another suggestion actionable.
            button.getModel().setArmed(false);button.getModel().setPressed(false);
            button.setEnabled(source!=null&&row!=null&&index>=0&&index<source.rows.size()
                &&source.rows.get(index)==row&&!row.fix.isBlank()&&row.fix.equals(fix));
            if(pending){pending=false;refused.run();}
        }
        private boolean unchanged(){
            return source!=null&&current.get()==source&&!list.getValueIsAdjusting()
                &&list.getSelectedIndex()==index&&list.getSelectedValue()==row;
        }
        void copyTo(Consumer<String> sink){
            if(pending||!button.isEnabled())return;
            if(!unchanged()){reset(null,"");refused.run();return;}
            long request=++version,intent=++latest,started=System.nanoTime();
            KeyboardFocusManager focus=KeyboardFocusManager.getCurrentKeyboardFocusManager();
            Window active=focus.getActiveWindow();
            var switched=new java.util.concurrent.atomic.AtomicBoolean();
            java.beans.PropertyChangeListener watch=e->switched.set(true);
            focus.addPropertyChangeListener("activeWindow",watch);
            Panel.CopyRequest expected=new Panel.CopyRequest(source.doc,selectedReview());
            pending=true;button.setEnabled(false);
            verify.accept(expected,ok->{
                focus.removePropertyChangeListener("activeWindow",watch);
                if(request!=version||!pending)return;
                if(!ok||intent!=latest||!unchanged()||System.nanoTime()-started>2_000_000_000L
                    ||switched.get()||focus.getActiveWindow()!=active){
                    reset(null,"");return;
                }
                pending=false;
                try{sink.accept(row.fix);}finally{if(request==version)button.setEnabled(true);}
            });
        }
    }
    // When Next takes the footer's space, show the result on the existing status tag.
    static void setStatus(JLabel status,boolean paused,boolean waiting,boolean footerVisible,String notice){
        String label=paused?"Paused":waiting?"Waiting":"Live",detail=null;
        boolean warning=paused;
        if(!paused&&!waiting&&!footerVisible&&notice!=null){
            warning=!"Copied".equals(notice);
            if(!warning){label="Copied";detail="Suggestion copied to the clipboard.";}
            else if("Clipboard busy".equals(notice)){label="Copy busy";detail="Clipboard busy. Nothing copied. Try again.";}
            else{label="No copy";detail=NOT_COPIED;}
        }
        status.setText(label);status.setForeground(warning?AMBER:TEAL);status.setBackground(warning?HONEY:MINT);
        if(!Objects.equals(status.getToolTipText(),detail)){
            status.setToolTipText(detail);status.getAccessibleContext().setAccessibleName(detail);
        }
    }
    private void refreshStatus(){
        setStatus(status,owner.paused,owner.state==null,footer.isVisible()||!outer.isVisible(),copyNotice);
    }
    private void showCopyNotice(String text){
        copyNotice=text;keepRefusal=NOT_COPIED.equals(text);
        footer.setText(text);refreshStatus();copyTimer.restart();
    }
    private void clearCopyNotice(){
        if(copyNotice==null)return;
        String prior=copyNotice;copyNotice=null;keepRefusal=false;copyTimer.stop();
        if(prior.equals(footer.getText()))footer.setText(normalFooter);
        refreshStatus();
    }
    void copyTo(Consumer<String> sink){clearCopyNotice();copier.copyTo(sink);}
    void sourceChanged(boolean text){
        if(text||copier.selectedReview()){
            if(!keepRefusal)clearCopyNotice();
            copier.reset(null,"");
        }
    }
    void message(String text){
        if(owner.paused||!keepRefusal)clearCopyNotice();
        copier.reset(null,"");
        showingMessage=true;items=List.of();list.setModel(new Rows(items));cards.show(area,"empty");content(empty,text);
        suggest.setVisible(false);tally.setText("Checks");back.setEnabled(false);forward.setEnabled(false);
        normalFooter=owner.paused?"Paused   ·   No automatic reviews":"Local checks   ·   No code sent";
        if(copyNotice==null)footer.setText(normalFooter);
        footer.setVisible(true);
        document.setText(owner.paused?"Checking paused":"Waiting for the editor");refreshLayout();
    }
    /** Another do-file came to the front and its first check is still running. */
    void waiting(String name){
        message("Checking "+name+"…");document.setText(name);
    }
    void display(Panel.State s,boolean inkOff,String note){
        if(s==null)return;
        Document d=s.doc;
        // The first clean scan can reuse List.of() from the waiting or paused state.
        if(showingMessage||items!=s.rows){
            if(!wide&&items.size()!=s.rows.size())divider=-1;
            showingMessage=false;
            Finding prior=list.getSelectedValue();
            items=s.rows;updating=true;list.setModel(new Rows(items));updating=false;
            if(items.isEmpty()){
                content(empty,"No issues found by local checks.\n\nDoAI checks common Stata mistakes without running your code. Use Agent for a second opinion.");
                cards.show(area,"empty");
            }else{
                cards.show(area,"list");
                int choice=0,i=0;
                if(prior!=null)for(Finding f:items){if(prior.line==f.line&&prior.code.equals(f.code)){choice=i;break;}i++;}
                list.setSelectedIndex(choice);list.ensureIndexIsVisible(choice);select();
            }
        }
        back.setEnabled(!items.isEmpty());forward.setEnabled(!items.isEmpty());
        tally.setText("Checks  "+items.size());
        document.setText(d.name+"    ·    "+d.count()+" lines"+(d.editable?"    ·    Line "+d.line(d.start):"    ·    Saved file"));
        suggest.setVisible(d.caret()&&!s.guess.isEmpty());completion.setText(s.guess);
        normalFooter=!note.isEmpty()?note:inkOff?"Underlines unavailable. See Checks.":
            (s.fromAI?"Includes agent review":d.editor!=0?"Includes unsaved edits":d.editable?"Local draft":"Watching saved file")
            +"   ·   "+String.format(Locale.ROOT,"%.1f ms scan",s.ms);
        if(copyNotice!=null&&!keepRefusal&&(copier.source==null||!copier.source.doc.same(d)
            ||copier.row!=list.getSelectedValue()))clearCopyNotice();
        copier.reset(s,fix);
        if(copyNotice==null)footer.setText(normalFooter);
        keepRefusal=false;
        refreshLayout();arrange();
    }
    void select(){
        Finding f=list.getSelectedValue();
        if(!keepRefusal&&f!=copier.row)clearCopyNotice();
        if(f==null){copier.reset(copier.source,fix);return;}
        level.setText((f.code.equals("AI")?"AI  ·  ":"")+f.level.label());level.setBackground(tint(f.level));level.setForeground(color(f.level));
        go.setText("Go to line "+f.line);go.setEnabled(owner.path==null||owner.portable);
        summary.setText(f.title);advice.open(f.detail);
        fix=f.fix;replacement.setText(fix.replace('\n',' '));
        change.setVisible(!fix.isBlank());fitReplacement();copier.reset(copier.source,fix);
        explanation.getViewport().setViewPosition(new Point());
        details.revalidate();details.repaint();
    }
    void focus(int line){for(int i=0;i<items.size();i++)if(items.get(i).line==line){list.setSelectedIndex(i);list.ensureIndexIsVisible(i);break;}}
    void jump(){Finding f=list.getSelectedValue();if(f!=null)owner.jumpTo(f.line);}
    private static final class Renderer extends JPanel implements ListCellRenderer<Finding>{
        private static final long serialVersionUID=1;
        final JLabel title=label("",13,INK,true),meta=label("",11,SLATE,false);
        Renderer(){super(new GridLayout(2,1));add(meta);add(title);}
        @Override public Component getListCellRendererComponent(JList<? extends Finding> list,Finding f,int n,boolean selected,boolean focus){
            Color accent=color(f.level);setBackground(selected?tint(f.level):PAPER);
            setBorder(new CompoundBorder(new MatteBorder(0,3,1,0,selected?accent:BORDER),inset(2,9)));
            meta.setText("Line "+f.line+"     "+f.level.label()+"   ·   "+(f.code.equals("AI")?"Agent":f.code));
            meta.setForeground(accent);title.setText(f.title);return this;
        }
    }
}
