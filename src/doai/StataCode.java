package doai;

import java.awt.*;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.text.*;
import static doai.Ui.*;

/** A literal, selectable Stata example. Neither code nor comments use HTML. */
final class StataCode extends JPanel {
    private static final long serialVersionUID=1L;
    static final Color NIGHT=new Color(0x102638),HEADER=new Color(0x18364B),FG=new Color(0xF0F5FA),
        COMMAND=new Color(0x87C4FF),LOCAL=new Color(0xFFCF7E),STRING=new Color(0xFEB7AA),
        FUNCTION=new Color(0x79DECA),NUMBER=new Color(0xD3B5FF),COMMENT=new Color(0xA2C8AD);
    static final Set<String> PREFIX=Set.of("qui","quiet","quietly","noi","noisily","cap","capt","capture","bys","bysort","by","svy","bootstrap","mi","statsby","xi");
    static final Set<String> KEY=Set.of("if","in","else","of","using","local","global","forvalues","forval","foreach","while","end","varlist","numlist","with","to","clear");
    final String code;
    final JTextPane editor;
    final JButton copy;
    final JScrollPane area;
    final JPanel head=box(0);
    private final boolean expanded;
    static String clean(String value){
        String s=value.replace("\r\n","\n").replace('\r','\n');
        if(s.isBlank())return "";
        String outer=s.strip();
        int split=outer.indexOf('\n');
        if(split>=3&&outer.startsWith("```")&&outer.endsWith("\n```")&&
            outer.indexOf("\n```")==outer.length()-4&&
            Set.of("","stata","do","do-file","ado").contains(outer.substring(3,split).trim().toLowerCase(Locale.ROOT))){
            s=outer.substring(split+1,Math.max(split+1,outer.length()-4));
        }
        int a=0,b=s.length();
        while(a<b&&s.charAt(a)=='\n')a++;
        while(b>a&&s.charAt(b-1)=='\n')b--;
        return s.isBlank()?"":s.substring(a,b);
    }
    static String primary(Agent.Answer a){
        String main=clean(a.code);
        if(!main.isEmpty())return main;
        // Notes wait behind a button when there is something more important, and so does their code.
        String first="";boolean weighty=a.findings.stream().anyMatch(f->f.level!=Finding.Level.NOTE);
        for(Finding row:a.findings)if(!row.fix.isBlank()&&!(weighty&&row.level==Finding.Level.NOTE)){
            String v=clean(row.fix);
            if(!first.isEmpty()&&!first.equals(v))return "";
            first=v;
        }
        return first.isEmpty()?clean(a.completion):first;
    }
    StataCode(String raw,String label,boolean expanded,Consumer<String> copyAction){
        super(new BorderLayout());
        this.expanded=expanded;
        code=clean(raw);
        setBackground(NIGHT);
        head.setBackground(HEADER);
        head.setBorder(inset(2,9));
        JLabel title=label(label,12,new Color(0xB6F1E6),true);
        head.add(title,BorderLayout.WEST);
        copy=button("Copy","Copy this Stata code without the explanation",()->copyAction.accept(code));
        copy.setEnabled(!code.isBlank());
        copy.setBorder(inset(4,9));
        Runnable color=()->{
            boolean hot=copy.getModel().isRollover()||copy.hasFocus();
            copy.setBackground(hot?new Color(0x365971):HEADER);
            copy.setForeground(PAPER);
        };
        copy.getModel().addChangeListener(e->SwingUtilities.invokeLater(color));
        copy.addFocusListener(new java.awt.event.FocusAdapter(){
            @Override public void focusLost(java.awt.event.FocusEvent e){color.run();}
            @Override public void focusGained(java.awt.event.FocusEvent e){color.run();}
        });
        color.run();
        head.add(copy,BorderLayout.EAST);add(head,BorderLayout.NORTH);
        editor=new JTextPane(){
            private static final long serialVersionUID=1L;
            @Override public boolean getScrollableTracksViewportWidth(){
                return getParent()==null||getUI().getPreferredSize(this).width<=getParent().getWidth();
            }
        };
        editor.setEditable(false);
        editor.setFont(mono(14));editor.setBackground(NIGHT);editor.setForeground(FG);
        editor.setSelectionColor(new Color(0x436389));editor.setSelectedTextColor(Color.WHITE);
        editor.setCaretColor(Color.WHITE);
        editor.setBorder(inset(9,12));editor.getAccessibleContext().setAccessibleName(label);
        StyledDocument doc=editor.getStyledDocument();
        try{doc.insertString(0,code,null);}catch(BadLocationException impossible){throw new AssertionError(impossible);}
        // A large answer stays fully selectable, with bounded highlighting work.
        if(code.length()<=30000)paintTokens(doc,code);
        SimpleAttributeSet para=new SimpleAttributeSet();
        TabStop[] stops=new TabStop[64];
        int width=editor.getFontMetrics(editor.getFont()).charWidth(' ')*4;
        for(int i=0;i<stops.length;i++)stops[i]=new TabStop(width*(i+1));
        StyleConstants.setTabSet(para,new TabSet(stops));
        doc.setParagraphAttributes(0,doc.getLength(),para,false);
        editor.setCaretPosition(0);
        area=scroll(editor);
        area.getViewport().setBackground(NIGHT);
        area.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        area.getHorizontalScrollBar().setUnitIncrement(24);
        add(area,BorderLayout.CENTER);
    }
    int height(int width){
        Dimension p=editor.getPreferredSize();
        int max=editor.getFontMetrics(editor.getFont()).getHeight()*(expanded?28:9)+24;
        int extra=(p.width>width-4?area.getHorizontalScrollBar().getPreferredSize().height:0);
        return head.getPreferredSize().height+Math.min(max,p.height+4)+extra;
    }
    static void color(StyledDocument doc,int a,int b,Color c,boolean bold){
        SimpleAttributeSet style=new SimpleAttributeSet();
        StyleConstants.setForeground(style,c);
        if(bold)StyleConstants.setBold(style,true);
        doc.setCharacterAttributes(a,b-a,style,false);
    }
    static int lineEnd(String s,int from){int end=s.indexOf('\n',from);return end<0?s.length():end;}
    static boolean name(char ch){return ch=='_'||Character.isLetterOrDigit(ch);}
    static void paintTokens(StyledDocument doc,String s){
        boolean first=true,command=true,continuation=false;
        int n=s.length(),tokens=0;
        for(int i=0;i<n&&tokens<2600;){
            char c=s.charAt(i);
            if(c=='\n'){
                i++;first=true;command=!continuation;continuation=false;continue;
            }
            if(Character.isWhitespace(c)){i++;continue;}
            int from=i++;Color style=null;boolean bold=false;
            if((first&&c=='*')||s.startsWith("//",from)){
                continuation=s.startsWith("///",from);i=lineEnd(s,i);style=COMMENT;
            }else if(s.startsWith("/*",from)){
                int depth=1;i++;
                while(i<n&&depth!=0){
                    if(s.startsWith("/*",i)){i+=2;depth++;}
                    else if(s.startsWith("*/",i)){i+=2;depth--;}
                    else i++;
                }
                style=COMMENT;
            }else if(c=='"'||s.startsWith("`\"",from)){
                boolean compound=c=='`';
                if(compound)i++;
                int level=1;
                while(i<n&&s.charAt(i)!='\n'){
                    if(compound&&s.startsWith("`\"",i)){level++;i+=2;continue;}
                    if(compound&&s.startsWith("\"'",i)){i+=2;if(--level==0)break;continue;}
                    if(s.charAt(i++)=='"'&&!compound)break;
                }
                style=STRING;command=false;
            }else if(c=='`'){
                int depth=1;
                while(i<n&&depth>0&&s.charAt(i)!='\n'){
                    char next=s.charAt(i++);if(next=='`')depth++;else if(next=='\'')depth--;
                }
                style=LOCAL;command=false;
            }else if(c=='$'){
                if(i<n&&s.charAt(i)=='{'){
                    i++;while(i<n&&s.charAt(i)!='\n'&&s.charAt(i)!='}')i++;
                    if(i<n&&s.charAt(i)=='}')i++;
                }else while(i<n&&name(s.charAt(i)))i++;
                style=LOCAL;command=false;
            }else if(Character.isDigit(c)||(c=='.'&&i<n&&Character.isDigit(s.charAt(i)))){
                while(i<n&&(Character.isDigit(s.charAt(i))||s.charAt(i)=='.'))i++;
                style=NUMBER;command=false;
            }else if(name(c)||c=='#'){
                while(i<n&&name(s.charAt(i)))i++;
                String word=s.substring(from,i).toLowerCase(Locale.ROOT);
                if(command||KEY.contains(word)){style=COMMAND;bold=true;}
                else if(i<n&&s.charAt(i)=='(')style=FUNCTION;
                command=command&&PREFIX.contains(word)&&!word.startsWith("by");
            }else if(c==':'||c==';'){command=true;}
            if(style!=null){color(doc,from,i,style,bold);tokens++;}
            if(style!=COMMENT)first=false;
        }
    }
}
