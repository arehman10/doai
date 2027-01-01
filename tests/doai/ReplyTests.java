package doai;

import java.awt.Color;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import javax.swing.text.*;
import static doai.Tests.*;

/** Offline tests for the actual Swing reply components. No clipboard, file or network access. */
final class ReplyTests {
    static final String SAMPLE="\tforeach y in price mpg {\n\t    quietly regress ``v'' weight if !missing(price) ///\n"+
        "        , vce(robust) // note\n    display `\"a < b\"' 12.5\n}\n/* outer /* second */ done */\n* end";
    static final String FENCE="```stata\r\n"+SAMPLE.replace("\n","\r\n")+"\r\n```";
    static Color ink(StataCode code,String token){
        int offset=code.code.indexOf(token);
        expect(offset>=0,"missing token");
        return StyleConstants.getForeground(code.editor.getStyledDocument().getCharacterElement(offset).getAttributes());
    }
    static int count(ReplyView view){
        int count=0;
        for(Component c:view.getComponents())if(c instanceof StataCode)count++;
        return count;
    }
    static void run()throws Exception{
        equal(StataCode.clean(FENCE),SAMPLE);
        equal(StataCode.clean("```do\n    di 1\n```"),"    di 1");
        equal(StataCode.clean("```\n```"),"");
        equal(StataCode.clean("```stata\n  gen x=3"),"```stata\n  gen x=3");
        equal(StataCode.clean("```sql\nselect\n```"),"```sql\nselect\n```");
        var d=draft("gen x == 1\ncount if x = 1");
        var q=new Agent.Query(d,"codex",Provider.DEFAULT,Provider.Effort.LOW,1,d.count(),"Whole file","Fix my loop","",true);
        var f=Map.of("line",1,"severity","error","title","A < B","detail","Keep <html> & text literal.","fix",FENCE);
        var a=Agent.parse(q,Json.encode(Map.of("summary","Example\n"+FENCE+"\nAfter","code",FENCE,"completion","","findings",List.of(f))),"");
        equal(a.code,SAMPLE);
        equal(a.findings.get(0).fix,SAMPLE);
        SwingUtilities.invokeAndWait(()->checkView(a));
        SwingUtilities.invokeAndWait(ReplyTests::checkSuggestion);
    }
    /** A long suggestion in the checks panel: smaller letters, then more lines, then … with all of the text in the tooltip. */
    static void checkSuggestion(){
        JTextArea t=Ui.text("",false,false);String brief="wage>5 if !missing(wage)",full="employed==1 & hours>=35 & "+"household_income<9 & ".repeat(12)+"age>65 if !missing(hours, age)";
        int one=ChecksPane.fitted(t,brief,350,4,0);equal(t.getText(),brief);equal(t.getFont().getSize(),13);expect(t.getToolTipText()==null,"no tooltip");
        equal(ChecksPane.fitted(t,brief,350,4,60),60);
        int some=ChecksPane.fitted(t,full,350,40,0);equal(t.getText(),full);equal(t.getFont().getSize(),11);expect(some>4*one&&t.getToolTipText()==null,"all lines");
        int two=ChecksPane.fitted(t,full,350,2,0);expect(two<some/2&&t.getText().endsWith(" …")&&full.startsWith(t.getText().replace(" …",""))&&t.getText().length()>60,"two lines "+t.getText());
        expect(t.getToolTipText().contains("household_income&lt;9 &amp; age&gt;65"),"all of the text in the tooltip");
        for(int width:new int[]{1,12,20,60})expect(ChecksPane.fitted(t,full,width,1,28)>0,"narrow panel");
        equal(ChecksPane.fitted(t,brief,350,4,0),one);equal(t.getText(),brief);
    }
    static void checkView(Agent.Answer a){
        AtomicReference<String> copied=new AtomicReference<>();
        ReplyView r=new ReplyView(copied::set);
        equal(r.latest,"");
        r.answer(a,true);
        equal(count(r),1);
        equal(r.latest,SAMPLE);
        StataCode main=(StataCode)r.suggested.getComponent(0);
        expect(!main.editor.isEditable(),"read-only");
        equal(ink(main,"foreach"),StataCode.COMMAND);
        equal(ink(main,"regress"),StataCode.COMMAND);
        equal(ink(main,"``v''"),StataCode.LOCAL);
        equal(ink(main,"missing"),StataCode.FUNCTION);
        equal(ink(main,"///"),StataCode.COMMENT);
        equal(ink(main,"done"),StataCode.COMMENT);
        equal(ink(main,"* end"),StataCode.COMMENT);
        equal(ink(main,"a < b"),StataCode.STRING);
        equal(ink(main,"12.5"),StataCode.NUMBER);
        main.copy.doClick(0);equal(copied.getAndSet(null),SAMPLE);
        for(Component c:r.getComponents())if(c instanceof StataCode)((StataCode)c).copy.doClick(0);
        equal(copied.get(),SAMPLE);
        var answer=new Agent.Answer(a.query,"claude-fable-5-2","Read the loop.","","",a.findings);
        r.answer(answer,false);
        equal(count(r),2);equal(r.latest,SAMPLE);
        int maxY=0;
        for(int width:new int[]{690,405,800}){
            r.setSize(width,2000);r.doLayout();r.getPreferredSize();
            maxY=0;
            for(Component c:r.getComponents()){
                expect(c.getY()>=maxY&&c.getHeight()>0&&c.getWidth()<=width,"reply bounds "+c.getBounds()+" after "+maxY);
                maxY=c.getY()+c.getHeight();
            }
            expect(maxY<2000,"reasonable reply size");
        }
        r.reset();equal(count(r),0);equal(r.latest,"");
        r.answer(new Agent.Answer(a.query,a.model,"<html><img src='bad'>\n```sh\necho A\n```","","",List.of()),true);
        equal(count(r),0);equal(r.latest,"");
        var rows=new ArrayList<Finding>();
        for(int i=1;i<=11;i++)rows.add(new Finding(i,0,0,Finding.Level.NOTE,"AI","Check "+i,"","di "+i));
        r.reset();
        r.answer(new Agent.Answer(a.query,a.model,"Review","","",rows),true);
        equal(count(r),10);equal(r.latest,"");
        for(Component c:r.getComponents())if(c instanceof JButton)((JButton)c).doClick(0);
        equal(count(r),11);
        // Notes wait behind a button when something weighs more.
        rows.clear();rows.add(new Finding(4,0,0,Finding.Level.NOTE,"AI","Note","","di 4"));rows.add(new Finding(3,0,0,Finding.Level.WARNING,"AI","Risk","","di 3"));rows.add(new Finding(2,0,0,Finding.Level.NOTE,"AI","Note","","di 2"));
        r.reset();r.answer(new Agent.Answer(a.query,a.model,"Review","","",rows),true);
        equal(count(r),1);
        for(Component c:r.getComponents())if(c instanceof JButton){equal(((JButton)c).getText(),"Show 2 notes");((JButton)c).doClick(0);}
        equal(count(r),3);
        String big="display 42\n".repeat(3000)+"display 0";
        StataCode longCode=new StataCode(big,"Stata",false,copied::set);
        longCode.copy.doClick(0);equal(copied.get(),big);
        expect(longCode.height(420)<600,"scroll long examples");
        r.failure("Try again");r.reset();equal(count(r),0);
    }
}
