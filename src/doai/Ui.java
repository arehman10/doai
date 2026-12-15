package doai;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.event.*;

/** Shared UI building blocks. No HTML interpretation of source or model output. */
final class Ui {
    static final Color PAPER=Color.WHITE, INK=new Color(0x173246), SLATE=new Color(0x536979),
        TEAL=new Color(0x006A63), MINT=new Color(0xE0F3EF), ICE=new Color(0xF3F7F8), BORDER=new Color(0xD3E0E4),
        RED=new Color(0xB32331), AMBER=new Color(0x8B4C05), ROSE=new Color(0xFCE9E7), HONEY=new Color(0xFFF1D6);
    static final String FACE=Provider.WIN?"Segoe UI":System.getProperty("os.name").startsWith("Mac")?"Helvetica Neue":"SansSerif";
    static final String MONO=Provider.WIN?"Consolas":System.getProperty("os.name").startsWith("Mac")?"Menlo":"Monospaced";
    static Font font(int size,boolean bold){return new Font(FACE,bold?Font.BOLD:Font.PLAIN,size);}
    static Font mono(int size){return new Font(MONO,Font.PLAIN,size);}
    static Color color(Finding.Level level){return level==Finding.Level.ERROR?RED:level==Finding.Level.WARNING?AMBER:TEAL;}
    static Color tint(Finding.Level level){return level==Finding.Level.ERROR?ROSE:level==Finding.Level.WARNING?HONEY:MINT;}
    static Border inset(int v,int h){return new EmptyBorder(v,h,v,h);}
    static Border line(){return new MatteBorder(0,0,1,0,BORDER);}
    static JPanel panel(LayoutManager layout,Color color){JPanel p=new JPanel(layout);p.setBackground(color);return p;}
    static JPanel box(int gap){return panel(new BorderLayout(gap,gap),PAPER);}
    static JPanel row(int gap,Component... items){
        JPanel r=panel(new FlowLayout(FlowLayout.LEADING,gap,0),PAPER);
        for(Component item:items)r.add(item);return r;
    }
    static JLabel label(String text,int size,Color color,boolean strong){
        JLabel l=new JLabel();l.putClientProperty("html.disable",Boolean.TRUE);l.setText(text);
        l.setForeground(color);l.setFont(font(size,strong));return l;
    }
    static JLabel tag(String text,Color fg,Color bg){
        JLabel l=label(text,12,fg,true);l.setOpaque(true);l.setBackground(bg);l.setBorder(inset(3,7));return l;
    }
    static JButton button(String text,String hint,Runnable fn){
        JButton b=new JButton(text);b.putClientProperty("html.disable",Boolean.TRUE);
        b.setFont(font(12,true));b.setFocusPainted(false);b.setContentAreaFilled(false);b.setOpaque(true);
        b.setForeground(TEAL);b.setBackground(PAPER);b.setBorder(inset(6,8));b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setToolTipText(hint);b.getAccessibleContext().setAccessibleName(hint==null?text:hint);
        b.addActionListener(e->fn.run());
        b.getModel().addChangeListener(e->{
            ButtonModel m=b.getModel();
            if(!b.getForeground().equals(PAPER))b.setBackground(m.isPressed()?new Color(0xCCE7E4):
                m.isRollover()||b.hasFocus()?MINT:PAPER);
        });
        b.addFocusListener(new FocusAdapter(){
            @Override public void focusGained(FocusEvent e){b.setBorder(new CompoundBorder(new LineBorder(TEAL),inset(5,7)));}
            @Override public void focusLost(FocusEvent e){b.setBorder(inset(6,8));}
        });
        return b;
    }
    static JButton primary(String text,String hint,Runnable fn){
        JButton b=button(text,hint,fn);b.setForeground(PAPER);b.setBackground(TEAL);
        b.getModel().addChangeListener(e->b.setBackground(!b.isEnabled()?BORDER:b.getModel().isPressed()?INK:
                b.getModel().isRollover()?new Color(0x008178):TEAL));
        return b;
    }
    static JTextArea text(String initial,boolean edit,boolean code){
        JTextArea t=new JTextArea(initial);t.setFont(code?mono(14):font(13,false));t.setLineWrap(!code);t.setWrapStyleWord(true);
        t.setTabSize(4);t.setEditable(edit);t.setForeground(INK);t.setBackground(PAPER);t.setSelectionColor(new Color(0xBFE3E4));t.setCaretColor(TEAL);
        t.setBorder(inset(6,8));t.setCaretPosition(0);return t;
    }
    static JScrollPane scroll(Component c){
        JScrollPane s=new JScrollPane(c);s.setBorder(null);s.getViewport().setBackground(PAPER);
        s.getVerticalScrollBar().setUnitIncrement(23);return s;
    }
    static void content(JTextArea t,String text){
        if(!t.getText().equals(text)){t.setText(text);t.setCaretPosition(0);}
    }
    static void changed(javax.swing.text.JTextComponent c,Runnable fn){
        c.getDocument().addDocumentListener(new DocumentListener(){
            @Override public void insertUpdate(DocumentEvent e){fn.run();}
            @Override public void removeUpdate(DocumentEvent e){fn.run();}
            @Override public void changedUpdate(DocumentEvent e){fn.run();}
        });
    }
    static void key(JComponent c,String stroke,Runnable fn){
        KeyStroke ks=KeyStroke.getKeyStroke(stroke);if(ks==null)return;
        c.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ks,stroke);
        c.getActionMap().put(stroke,new AbstractAction(){
            private static final long serialVersionUID=1;
            @Override public void actionPerformed(ActionEvent e){fn.run();}
        });
    }
    static void clipboard(String text,JLabel feedback){
        try{
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);
            if(feedback!=null)feedback.setText("Copied");
        }catch(IllegalStateException|SecurityException e){if(feedback!=null)feedback.setText("Clipboard busy");}
    }
    static void error(Component c,String message){JOptionPane.showMessageDialog(c,label(message,13,INK,false),"DoAI",JOptionPane.WARNING_MESSAGE);}
    static boolean confirm(Component c,String title,String message){
        JTextArea t=text(message,false,false);t.setColumns(37);t.setBackground(UIManager.getColor("Panel.background"));
        return JOptionPane.showConfirmDialog(c,t,title,JOptionPane.YES_NO_OPTION,JOptionPane.QUESTION_MESSAGE)==JOptionPane.YES_OPTION;
    }
    static JFrame window(String title,int width,int height){
        JFrame f=new JFrame("DoAI   ·   "+title);f.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        f.setBackground(PAPER);f.getContentPane().setBackground(PAPER);
        Rectangle bounds=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        f.setSize(Math.min(width,bounds.width),Math.min(height,bounds.height));
        f.setMinimumSize(new Dimension(Math.min(width,334),Math.min(height,380)));
        f.setLocationRelativeTo(null);return f;
    }
    static void show(JFrame f){
        if((f.getExtendedState()&Frame.ICONIFIED)!=0)f.setExtendedState(Frame.NORMAL);
        f.setVisible(true);f.toFront();
    }
    static String shorten(String s,int length){
        return s.length()<=length?s:s.substring(0,Math.max(0,length-1))+"…";
    }
}
