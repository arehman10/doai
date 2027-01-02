package doai;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.*;
import static doai.Tests.*;

/** Exercise the actual dock sizes and Swing scroll increments without opening any windows. */
final class PanelLayoutTests {
    static void run()throws Exception{
        for(double scale:new double[]{1,1.25,1.5,1.75,2}){
            int width=(int)Math.ceil(455*scale);
            for(int height:new int[]{293,400,696,699,822}){
                for(String mode:new String[]{"auto","bottom"}){
                    var dock=Dock.layout(width,(int)Math.ceil(height*scale),scale,mode);
                    expect(dock!=null&&dock.kind.equals("bottom"),"Bottom dock at "+height+" and "+scale);
                    expect(ChecksPane.columns((int)Math.round(dock.bar.width/scale),(int)Math.round(dock.bar.height/scale)),
                        "Stacking the findings would hide the advice at "+dock.bar);
                }
            }
        }
        expect(!ChecksPane.columns(318,390),"Stack the narrow side panel");
        expect(!ChecksPane.columns(455,600),"Keep the tall floating layout");
        expect(ChecksPane.columns(514,600),"Keep the wide layout");
        SwingUtilities.invokeAndWait(()->{
            list();
            for(int font:new int[]{12,13,15}){
                scroll(font,false);
                scroll(font,true);
            }
        });
    }

    private static void list(){
        var rows=new ChecksPane.Findings();
        Finding longTitle=new Finding(8,0,1,Finding.Level.WARNING,"TEST",
            "Review <x> & verify the range before converting this variable","","");
        Finding shortTitle=new Finding(9,0,1,Finding.Level.ERROR,"EQ","Use ==","","");
        rows.setListData(new Finding[]{longTitle,shortTitle,longTitle});
        JScrollPane pane=Ui.scroll(rows);
        pane.setSize(180,100);
        pane.doLayout();pane.getViewport().doLayout();pane.doLayout();
        expect(pane.getVerticalScrollBar().isVisible(),"The list must scroll vertically");
        expect(!pane.getHorizontalScrollBar().isVisible(),"The list should fit beside the vertical bar");
        equal(rows.getWidth(),pane.getViewport().getWidth());
        String tip=rows.getToolTipText(new MouseEvent(rows,MouseEvent.MOUSE_MOVED,0,0,12,15,0,false));
        expect(tip!=null&&tip.contains("Review &lt;x&gt; &amp; verify")&&tip.contains("this variable"),"Full title");
        equal(rows.getToolTipText(new MouseEvent(rows,MouseEvent.MOUSE_MOVED,0,0,12,60,0,false)),null);
    }

    private static void scroll(int size,boolean wheel){
        JTextArea text=Ui.text("",false,false);
        text.setBorder(null);text.setFont(Ui.font(size,false));
        int line=text.getFontMetrics(text.getFont()).getHeight();
        JPanel edit=Ui.box(0);
        JButton copy=Ui.button("Copy","Copy",()->{});
        edit.add(copy,BorderLayout.EAST);
        ChecksPane.Advice advice=new ChecksPane.Advice(text,edit);
        JScrollPane pane=advice.scrollPane();
        advice.open("Check first\nSecond\nThird\nFourth\nFifth\nLast line");
        pane.setSize(230,2*line+3);
        JViewport port=pane.getViewport();
        for(int pass=0;pass<4;pass++){
            pane.doLayout();port.doLayout();advice.doLayout();edit.doLayout();
        }
        JScrollBar bar=pane.getVerticalScrollBar();
        equal(port.getViewPosition().y,0);
        equal(bar.getUnitIncrement(1),line);
        expect(bar.isVisible(),"The proposal needs a scroll bar");
        boolean[] read=new boolean[6];
        for(int i=0;i<12;i++){
            Rectangle view=port.getViewRect();
            for(int j=0;j<read.length;j++)
                read[j]|=view.y<=j*line&&view.y+view.height>=(j+1)*line;
            if(view.y+view.height>=port.getViewSize().height)break;
            if(wheel)pane.dispatchEvent(new MouseWheelEvent(pane,MouseEvent.MOUSE_WHEEL,0,0,
                10,10,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,1));
            else bar.setValue(bar.getValue()+bar.getUnitIncrement(1));
            expect(port.getViewPosition().y>view.y,"Scroll must advance");
        }
        for(boolean seen:read)expect(seen,"A complete line was skipped");
        Rectangle button=SwingUtilities.convertRectangle(edit,copy.getBounds(),advice);
        expect(!button.isEmpty()&&port.getViewRect().contains(button),"Copy must be reachable at the end");
    }
}
