package doai;

import java.awt.*;
import java.util.*;
import java.nio.file.*;
import javax.swing.*;
import static doai.Ui.*;
import static doai.Json.*;

/** Open and decrypt only the record selected by the user. */
final class ReviewLog {
    final JFrame frame=window("Review history",800,610);
    final JList<Path> entries=new JList<>();
    final History log=new History();
    final JTextArea body=text("",false,false);
    final JLabel status=label(History.ROOT.toString(),11,SLATE,false);
    long selection;
    ReviewLog(){
        frame.setMinimumSize(new Dimension(490,340));
        JPanel root=box(10);root.setBorder(inset(12,14));frame.setContentPane(root);
        JPanel bar=box(2);bar.add(label("Encrypted review history",18,INK,true),BorderLayout.WEST);
        bar.add(button("Refresh","Read the list of saved reviews",this::open),BorderLayout.EAST);root.add(bar,BorderLayout.NORTH);
        entries.setFixedCellHeight(35);
        entries.setCellRenderer((list,value,i,selected,focus)->{
            String name=value.getFileName().toString();
            if(name.matches("\\d{8}-\\d{6}-.+"))name=name.substring(0,4)+"-"+name.substring(4,6)+"-"+name.substring(6,8)+"   "+name.substring(9,11)+":"+name.substring(11,13)+":"+name.substring(13,15);
            var l=label(name,12,selected?TEAL:INK,selected);l.setOpaque(true);l.setBackground(selected?MINT:ICE);l.setBorder(inset(3,7));return l;
        });
        entries.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane left=scroll(entries);left.setPreferredSize(new Dimension(171,200));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,scroll(body));split.setDividerSize(4);split.setBorder(null);
        root.add(split,BorderLayout.CENTER);root.add(status,BorderLayout.SOUTH);
        entries.addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&entries.getSelectedValue()!=null)load(entries.getSelectedValue());});
        frame.addComponentListener(new java.awt.event.ComponentAdapter(){
            @Override public void componentHidden(java.awt.event.ComponentEvent e){selection++;content(body,"");entries.clearSelection();}
        });
        key(root,"ESCAPE",()->frame.setVisible(false));
    }
    void open(){
        Ui.show(frame);long id=++selection;
        entries.clearSelection();content(body,"Select a UTC timestamp to open that request and reply on this computer.");
        Background.IO.execute(()->{
            try{
                var files=log.list();
                SwingUtilities.invokeLater(()->{
                    if(id!=selection)return;
                    entries.setListData(files.toArray(new Path[0]));
                    if(files.isEmpty())content(body,"No saved reviews yet.");
                });
            }catch(Exception ex){SwingUtilities.invokeLater(()->{if(id==selection)content(body,"Could not open the review directory.");});}
        });
    }
    void load(Path path){
        long id=++selection;content(body,"Opening encrypted record…");
        Background.IO.execute(()->{
            String message;
            try{
                Map<String,Object> item=log.read(path);
                String reply=str(item.get("response"));
                message=str(item.get("document"))+"   ·   "+str(item.get("provider"))+"   ·   "+str(item.get("state"))+"\n"+
                    str(item.get("time"))+"   ·   "+str(item.getOrDefault("model",item.get("requested_model")))+
                    (str(item.get("requested_effort")).isEmpty()?"":"   ·   "+str(item.get("requested_effort"))+" effort requested")+"\n"+
                    str(item.get("scope"))+"\n\nReply\n\n"+(reply.isEmpty()?str(item.get("message")):reply)+
                    "\n\nRequest\n\n"+str(item.get("request"));
            }catch(Exception e){message="Could not verify or decrypt this record with the current user account.";}
            final String data=message;
            SwingUtilities.invokeLater(()->{if(id==selection)content(body,data);});
        });
    }
    void close(){selection++;content(body,"");frame.dispose();}
}
