package doai;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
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
        completion=label("",14,TEAL,false),replacement=label("",13,INK,false);
    final JButton pause,layout,compact,insert,copy,go,back,forward,agentButton;
    final JPanel change=box(3),suggest=box(5),outer=box(0),centre=box(0),details=box(5),nav=box(0),top=box(2);
    final JList<Finding> list=new JList<>();
    final JScrollPane issues=scroll(list);
    final JTextArea why=text("",false,false);
    final JScrollPane explanation=scroll(why);
    final JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT);
    final CardLayout cards=new CardLayout();
    final JPanel area=panel(cards,PAPER);
    final JTextArea empty=text("",false,false);
    private transient List<Finding> items=List.of();
    private boolean updating,wide,initialized,showingMessage=true;
    private int divider=-1;
    private String fix="";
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
        copy=button("Copy","Copy suggested text to the clipboard",()->clipboard(fix,footer));
        JPanel meta=box(3);meta.add(level,BorderLayout.WEST);meta.add(go,BorderLayout.EAST);meta.setPreferredSize(new Dimension(100,26));
        JPanel desc=box(3);desc.add(meta,BorderLayout.NORTH);desc.add(summary,BorderLayout.SOUTH);
        why.setBorder(null);why.setFont(font(13,false));
        details.add(desc,BorderLayout.NORTH);details.add(explanation,BorderLayout.CENTER);
        replacement.setFont(mono(13));replacement.setBorder(inset(2,6));change.setBackground(MINT);
        replacement.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){fitReplacement();}});
        change.add(replacement,BorderLayout.CENTER);change.add(copy,BorderLayout.EAST);details.add(change,BorderLayout.SOUTH);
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
        JPanel foot=box(0);foot.add(suggest,BorderLayout.NORTH);foot.add(footer,BorderLayout.SOUTH);outer.add(foot,BorderLayout.SOUTH);
        addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){arrange();}});
        area.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){arrange();}});
        refreshLayout();
    }
    void refreshLayout(){
        boolean strip=owner.mode.equals("strip");compact.setText(strip?"+":"−");
        compact.setVisible(owner.nativeTab()&&!owner.mode.equals("float"));layout.setVisible(owner.nativeTab()||owner.portable);
        outer.setVisible(!strip);pause.setText(owner.paused?"Resume":"Pause");
        status.setText((owner.paused?"Paused":owner.state==null?"Waiting":"Live"));
        status.setForeground(owner.paused?AMBER:TEAL);status.setBackground(owner.paused?HONEY:MINT);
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
        int available=replacement.getWidth()-12;
        if(available<=0||fix.isEmpty())return;
        String text=replacement.getText();
        Font face=mono(13);
        while(face.getSize()>11&&replacement.getFontMetrics(face).stringWidth(text)>available)face=mono(face.getSize()-1);
        if(!face.equals(replacement.getFont()))replacement.setFont(face);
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
        int size=wide?area.getWidth():area.getHeight();
        if(size>0&&size!=divider){
            divider=size;int n=wide?Math.max(167,(int)(size*.41)):listHeight(size,items.size());
            split.setDividerLocation(n);
        }
    }
    void message(String text){
        showingMessage=true;items=List.of();list.setModel(new Rows(items));cards.show(area,"empty");content(empty,text);
        suggest.setVisible(false);tally.setText("Checks");back.setEnabled(false);forward.setEnabled(false);
        footer.setText(owner.paused?"Paused   ·   No automatic reviews":"Local checks   ·   No code sent");
        document.setText(owner.paused?"Checking paused":"Waiting for the editor");refreshLayout();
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
        footer.setText(!note.isEmpty()?note:inkOff?"Underlines unavailable. See Checks.":
            (s.fromAI?"Includes agent review":d.editor!=0?"Includes unsaved edits":d.editable?"Local draft":"Watching saved file")
            +"   ·   "+String.format(Locale.ROOT,"%.1f ms scan",s.ms));
        refreshLayout();arrange();
    }
    void select(){
        Finding f=list.getSelectedValue();if(f==null)return;
        level.setText((f.code.equals("AI")?"AI  ·  ":"")+f.level.label());level.setBackground(tint(f.level));level.setForeground(color(f.level));
        go.setText("Go to line "+f.line);go.setEnabled(owner.path==null||owner.portable);
        summary.setText(f.title);content(why,f.detail);fix=f.fix;replacement.setText(fix.replace('\n',' '));
        change.setVisible(!fix.isBlank());fitReplacement();details.revalidate();details.repaint();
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
