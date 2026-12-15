package doai;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.*;
import static doai.Ui.*;

/** Search local help without blocking the editor while reading a topic from disk. */
final class Reference {
    final Panel owner;
    final JFrame frame=window("Command library",710,526);
    final JTextField query=new JTextField();
    final JList<String> result=new JList<>();
    final JTextArea info=text("",false,false);
    final JLabel status=label("Reading installed commands…",12,SLATE,false);
    final TimerRef timer;
    final AtomicLong search=new AtomicLong(),detail=new AtomicLong();
    private Library shown;
    private String command="help";
    private static final class TimerRef {
        final javax.swing.Timer input,poll;
        TimerRef(Runnable refresh,Runnable tick){
            input=new javax.swing.Timer(100,e->refresh.run());input.setRepeats(false);
            poll=new javax.swing.Timer(850,e->tick.run());
        }
    }
    Reference(Panel p){
        owner=p;
        JPanel root=box(10);root.setBorder(inset(14,15));frame.setContentPane(root);
        frame.setMinimumSize(new Dimension(465,350));
        JPanel heading=box(8);
        heading.add(label("Command library",19,INK,true),BorderLayout.WEST);
        heading.add(button("Refresh index","Refresh installed help and public names",()->{owner.app.index.refresh(true);tick();}),BorderLayout.EAST);
        query.setFont(mono(15));query.setToolTipText("Type a command, abbreviation or topic");query.getAccessibleContext().setAccessibleName("Find a Stata command");
        query.setBorder(BorderFactory.createCompoundBorder(new javax.swing.border.LineBorder(BORDER),inset(8,9)));
        heading.add(query,BorderLayout.SOUTH);root.add(heading,BorderLayout.NORTH);
        result.setFixedCellHeight(26);result.setFont(mono(14));result.setForeground(INK);result.setSelectionBackground(MINT);result.setSelectionForeground(TEAL);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);result.setBackground(ICE);
        result.setCellRenderer((list,value,i,selected,focus)->{
            var l=label(value,13,selected?TEAL:INK,selected);l.setBorder(inset(2,9));l.setOpaque(true);l.setBackground(selected?MINT:ICE);return l;
        });
        JScrollPane left=scroll(result);left.setPreferredSize(new Dimension(190,200));left.setMinimumSize(new Dimension(118,50));
        JPanel reading=box(5);reading.add(scroll(info),BorderLayout.CENTER);
        reading.add(row(3,button("Copy help command","Copy the command to open Stata's full help",()->clipboard(command,status)),
            button("Copy entry","Copy this library entry",()->clipboard(info.getText(),status))),BorderLayout.SOUTH);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,reading);split.setBorder(null);split.setResizeWeight(.30);split.setDividerSize(4);
        root.add(split,BorderLayout.CENTER);root.add(status,BorderLayout.SOUTH);
        info.setFont(font(14,false));
        timer=new TimerRef(this::find,this::tick);
        changed(query,()->{search.incrementAndGet();timer.input.restart();});
        query.addActionListener(e->find());
        result.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&result.getSelectedValue()!=null)describe(result.getSelectedValue());});
        key(root,"ESCAPE",()->frame.setVisible(false));
    }
    void open(){
        Ui.show(frame);timer.poll.start();tick();find();
        query.requestFocusInWindow();query.selectAll();
    }
    void tick(){
        if(!frame.isVisible()){timer.poll.stop();return;}
        Library db=owner.app.index.current;
        if(shown!=db){shown=db;find();}
        if(db!=null){
            String note=owner.app.index.notice;
            status.setText(note.isBlank()?db.help.size()+" help topics   ·   "+db.community.size()+" community names   ·   "+db.date:note);
        }
    }
    void find(){
        Library db=owner.app.index.current;if(db==null)return;
        String key=query.getText().strip();long seq=search.incrementAndGet();detail.incrementAndGet();
        Background.IO.execute(()->{
            var names=db.search(key,160);
            SwingUtilities.invokeLater(()->{
                if(seq!=search.get())return;
                result.setListData(names.toArray(new String[0]));
                if(!names.isEmpty())result.setSelectedIndex(0);
                else content(info,"No match. Try a shorter term or refresh the local command index.");
            });
        });
    }
    void describe(String name){
        long seq=detail.incrementAndGet();
        Background.IO.execute(()->{
            var topic=owner.app.index.current.describe(name);
            SwingUtilities.invokeLater(()->{
                if(seq!=detail.get())return;
                command=topic.source.startsWith("Community")?"findit "+name:"help "+topic.name;
                content(info,topic.describe()+"\n\nIn Stata\n    "+command);
            });
        });
    }
    void close(){timer.input.stop();timer.poll.stop();search.incrementAndGet();detail.incrementAndGet();frame.dispose();}
}
