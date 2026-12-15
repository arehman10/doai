package doai;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.BadLocationException;
import javax.swing.undo.UndoManager;
import static doai.Ui.*;

/** Independent editor for a draft, or a read-only view of a saved file. Never overwrite an existing file. */
final class Editor {
    final Panel owner;
    final JFrame window=Ui.window("Do-file editor",1060,738);
    final Code code=new Code();
    final UndoManager undo=new UndoManager();
    final Gutter gutter=new Gutter();
    final JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    final JPanel main=box(0);
    final JLabel name=label("Draft",13,INK,true),position=label("",12,SLATE,false);
    final boolean watching;
    boolean dirty,loading;
    long revision,serial;
    String title="Untitled.do",id="draft/"+UUID.randomUUID(),current;
    Document cached;
    Panel.State marked;
    Editor(Panel p){
        owner=p;watching=p.path!=null;
        code.setEditable(!watching);code.setFont(mono(15));code.setTabSize(4);code.setMargin(new Insets(10,8,10,20));
        code.setForeground(INK);code.setCaretColor(TEAL);code.setSelectionColor(new Color(0xCAEBE9));
        code.getAccessibleContext().setAccessibleName("Stata source");
        code.getDocument().addUndoableEditListener(e->{if(!loading)undo.addEdit(e.getEdit());});
        undo.setLimit(300);
        JPanel bar=box(6);bar.setBorder(BorderFactory.createCompoundBorder(line(),inset(6,7)));
        JPanel controls=row(1);
        if(!watching){
            controls.add(button("New","Start a new draft",()->{if(canDiscard())load("Untitled.do","",false);}));
            controls.add(button("Open copy","Open a do-file as a new draft",this::open));
            controls.add(primary("Save copy","Save under a new filename",this::save));
        }else controls.add(primary("Edit copy","Create a draft from this file",()->owner.editCopy(snapshot())));
        bar.add(name,BorderLayout.CENTER);bar.add(controls,BorderLayout.EAST);main.add(bar,BorderLayout.NORTH);
        JScrollPane sc=scroll(code);sc.setRowHeaderView(gutter);sc.getVerticalScrollBar().setUnitIncrement(18);
        main.add(sc,BorderLayout.CENTER);position.setBorder(inset(5,10));main.add(position,BorderLayout.SOUTH);
        split.setBorder(null);split.setContinuousLayout(true);split.setDividerSize(5);split.setLeftComponent(main);
        split.setResizeWeight(.66);window.setContentPane(split);window.setMinimumSize(new Dimension(525,385));
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent e){owner.close(true);}});
        changed(code,()->{
            if(loading)return;
            revision++;current=null;cached=null;dirty=true;marked=null;
            labels();gutter.revalidate();gutter.repaint();owner.edited();
        });
        code.addCaretListener(e->{if(!loading){labels();owner.edited();}});
        String modifier=System.getProperty("os.name").startsWith("Mac")?"meta ":"control ";
        key(main,modifier+"Z",()->{if(undo.canUndo())undo.undo();});
        key(main,modifier+"Y",()->{if(undo.canRedo())undo.redo();});
        key(main,modifier+"shift Z",()->{if(undo.canRedo())undo.redo();});
        key(main,"F8",()->owner.navigate(false));key(main,"shift F8",()->owner.navigate(true));
        key(main,modifier+"SPACE",owner::insert);key(main,modifier+"F",this::find);
        if(!watching){key(main,modifier+"S",this::save);key(main,modifier+"O",this::open);}
        labels();
    }
    void find(){
        String term=JOptionPane.showInputDialog(window,"Find in this draft",code.getSelectedText());
        if(term==null||term.isEmpty())return;
        String text=code.getText();
        int at=text.indexOf(term,code.getSelectionEnd());if(at<0)at=text.indexOf(term);
        if(at<0){position.setText("No match");return;}
        code.select(at,at+term.length());code.requestFocusInWindow();
    }
    void labels(){
        name.setText(title+(dirty?" *":""));
        try{int i=code.getCaretPosition(),n=code.getLineOfOffset(i);
            position.setText("Line "+(n+1)+"    Column "+(1+i-code.getLineStartOffset(n))+(watching?"      Saved file   ·   Read only":"      Draft   ·   F8 next issue"));
        }catch(BadLocationException ignored){}
    }
    boolean canDiscard(){return !dirty||confirm(window,"Unsaved draft","Discard the unsaved changes in this draft? Choose No to keep editing.");}
    void load(String filename,String source,boolean edited){
        loading=true;
        try{
            if(!watching)id="draft/"+UUID.randomUUID();
            title=filename;int point=watching?code.getCaretPosition():0;
            current=source.replace("\r\n","\n").replace('\r','\n');code.setText(current);
            code.setCaretPosition(Math.min(point,current.length()));
            revision++;serial++;marked=null;cached=null;
            undo.discardAllEdits();dirty=edited;
        }finally{loading=false;}
        labels();gutter.revalidate();gutter.repaint();owner.edited();
    }
    void practice()throws IOException{
        if(!canDiscard())return;
        try(InputStream in=Editor.class.getResourceAsStream("/doai_practice.do")){
            if(in==null)throw new IOException("The practice file is missing. Reinstall DoAI.");
            load("practice.do",new String(in.readAllBytes(),StandardCharsets.UTF_8),false);
            int at=current.indexOf("    \n    count");if(at>=0)code.setCaretPosition(at+4);
        }
    }
    void watch(Document d){
        if(!watching)return;
        String normalized=d.text.replace("\r\n","\n").replace('\r','\n');
        if(!normalized.equals(current)||!title.equals(d.name))load(d.name,normalized,false);
    }
    Document snapshot(){
        if(current==null)current=code.getText();
        int a=code.getSelectionStart(),b=code.getSelectionEnd();
        if(cached==null)cached=new Document(watching?owner.path.toString():id,title,current,0,0,a,b,0,Document.utf8(current,0,current.length()),!watching,true);
        else if(cached.start!=a||cached.end!=b)cached=cached.at(a,b);
        return cached;
    }
    boolean insert(Document d,String suffix){
        if(watching||!d.caret()||!d.sameCursor(snapshot())||!Document.plain(suffix))return false;
        code.insert(suffix,d.start);code.setCaretPosition(d.start+suffix.length());code.requestFocusInWindow();return true;
    }
    boolean go(Document d,int n){
        if(n<1||n>d.count()||!d.same(snapshot()))return false;
        int start=d.lineStart(n);
        code.setCaretPosition(start);
        try{Rectangle r=code.modelToView2D(start).getBounds();r.grow(0,25);code.scrollRectToVisible(r);}catch(BadLocationException ignored){}
        code.requestFocusInWindow();return true;
    }
    JFileChooser choose(){
        JFileChooser fc=new JFileChooser(Path.of(System.getProperty("user.home")).toFile());
        fc.setFileFilter(new FileNameExtensionFilter("Stata source (*.do, *.ado)","do","ado"));return fc;
    }
    void open(){
        if(!canDiscard())return;
        JFileChooser fc=choose();if(fc.showOpenDialog(window)!=JFileChooser.APPROVE_OPTION)return;
        Path p=fc.getSelectedFile().toPath();long rev=revision;
        Background.IO.execute(()->{
            try{Document d=Document.file(p);SwingUtilities.invokeLater(()->{if(!owner.closed&&rev==revision)load(d.name,d.text,false);});}
            catch(Exception e){SwingUtilities.invokeLater(()->error(window,Main.message(e)));}
        });
    }
    void save(){
        if(watching)return;JFileChooser fc=choose();
        fc.setSelectedFile(new File(title.replaceFirst("(?i)\\.(ado|do)$","-copy.$1")));
        if(fc.showSaveDialog(window)!=JFileChooser.APPROVE_OPTION)return;
        Path path=fc.getSelectedFile().toPath();
        if(!path.getFileName().toString().contains("."))path=path.resolveSibling(path.getFileName()+".do");
        final Path output=path;Document d=snapshot();long rev=revision;
        Background.IO.execute(()->{
            try{
                Document.saveNew(output,d.text);
                SwingUtilities.invokeLater(()->{
                    if(rev==revision){dirty=false;title=output.getFileName().toString();cached=null;labels();}
                    position.setText("Saved a copy   ·   "+output.getFileName());
                });
            }catch(IOException ex){
                SwingUtilities.invokeLater(()->error(window,ex instanceof FileAlreadyExistsException?
                    "That file already exists. Choose a new filename.":Main.message(ex)));
            }
        });
    }
    void decorate(Panel.State s){marked=s;code.repaint();gutter.repaint();}
    final class Gutter extends JComponent{
        private static final long serialVersionUID=1;
        @Override public Dimension getPreferredSize(){return new Dimension(23+Math.max(2,Integer.toString(code.getLineCount()).length())*9,code.getPreferredSize().height);}
        @Override protected void paintComponent(Graphics g){
            Rectangle clip=g.getClipBounds();g.setColor(ICE);g.fillRect(clip.x,clip.y,clip.width,clip.height);
            g.setFont(mono(13));FontMetrics fm=g.getFontMetrics();g.setColor(SLATE);
            try{
                int first=code.getLineOfOffset(Math.max(0,code.viewToModel2D(new Point(2,clip.y))));
                for(int n=first;n<code.getLineCount();n++){
                    Rectangle2D r=code.modelToView2D(code.getLineStartOffset(n));if(r==null||r.getY()>clip.getMaxY())break;
                    String s=""+(n+1);g.drawString(s,getWidth()-9-fm.stringWidth(s),(int)r.getY()+fm.getAscent()+1);
                }
            }catch(BadLocationException ignored){}
        }
    }
    final class Code extends JTextArea {
        private static final long serialVersionUID=1;
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Panel.State s=marked;
            if(s==null||owner.paused||!owner.inline||getDocument().getLength()!=s.doc.text.length())return;
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                Rectangle clip=g.getClipBounds();int lo=viewToModel2D(new Point(0,clip.y));
                int hi=viewToModel2D(new Point(getWidth(),clip.y+clip.height));
                int first=s.doc.line(Math.max(0,lo)),last=s.doc.line(Math.max(0,hi));
                int pos=0,end=s.rows.size(),labelLine=0;
                while(pos<end){int mid=(pos+end)>>>1;if(s.rows.get(mid).line<first)pos=mid+1;else end=mid;}
                g.setFont(font(11,true));FontMetrics fm=g.getFontMetrics();
                for(int i=pos;i<s.rows.size();i++){
                    Finding f=s.rows.get(i);if(f.line>last)break;if(f.level==Finding.Level.NOTE)continue;
                    Rectangle a=modelToView2D(f.start).getBounds(),b=modelToView2D(f.end).getBounds();
                    int y=a.y+a.height-2;g.setColor(color(f.level));
                    for(int x=a.x;x<Math.max(a.x+4,b.x);x+=4){g.drawLine(x,y,x+2,y+1);g.drawLine(x+2,y+1,x+4,y);}
                    if(labelLine==f.line)continue;labelLine=f.line;
                    Rectangle after=modelToView2D(s.doc.lineEnd(f.line)).getBounds();
                    int left=after.x+16;
                    String msg=f.level.label()+"  ·  "+f.title;
                    if(left+fm.stringWidth(msg)+14>clip.getMaxX())msg=f.level.label();
                    int width=fm.stringWidth(msg)+12;
                    if(left+width>clip.getMaxX())continue;
                    g.setColor(tint(f.level));g.fillRoundRect(left,after.y,width,after.height,5,5);
                    g.setColor(color(f.level));g.drawString(msg,left+6,after.y+(after.height-fm.getHeight())/2+fm.getAscent());
                }
                if(!s.guess.isEmpty()&&getCaretPosition()==s.doc.start&&labelLine!=s.doc.line(s.doc.start)){
                    Rectangle r=modelToView2D(s.doc.start).getBounds();g.setColor(new Color(0x588985));g.setFont(getFont());
                    g.drawString(s.guess,r.x+2,r.y+g.getFontMetrics().getAscent());
                }
            }catch(BadLocationException ignored){}finally{g.dispose();}
        }
    }
}
