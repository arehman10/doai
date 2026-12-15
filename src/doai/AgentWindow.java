package doai;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.*;
import static doai.Ui.*;
import static doai.Provider.*;

/** A modeless conversation and full-prompt preview. Sending is explicit by default. */
final class AgentWindow {
    final Panel owner;
    final JFrame frame=window("Coding agent",674,720);
    final JComboBox<String> provider=new JComboBox<>(new String[]{"Codex","Claude"});
    final JComboBox<String> model=new JComboBox<>(new String[]{DEFAULT});
    final JButton preview,send,stop,copy,reset,automatic;
    final JCheckBox whole=new JCheckBox("Include whole file",false);
    final JTextArea question=text("",true,false),dialog=text("",false,false),snippet=text("",false,true),prompt=text("",false,true);
    final JLabel source=label("Waiting for the editor",12,SLATE,false),status=label("Nothing sent",12,SLATE,false),
        privacy=label("Review what will be sent. Your plan limits apply.",12,SLATE,false);
    final JTabbedPane tabs=new JTabbedPane();
    final History journal=new History();
    final List<Agent.Answer> turns=new ArrayList<>();
    final Agent.Auto auto=new Agent.Auto();
    volatile Cancellation running;
    Agent.Query pending;
    boolean prediction,preparing,switching;
    long revision,version;
    private String id="";
    AgentWindow(Panel owner,String preferred){
        this.owner=owner;
        frame.setMinimumSize(new Dimension(526,510));
        JPanel root=box(10);root.setBorder(inset(13,16));frame.setContentPane(root);
        JPanel top=box(9);JPanel title=box(3);
        title.add(label("Coding agent",19,INK,true),BorderLayout.WEST);
        reset=button("New chat","Clear this conversation and any attached AI findings",this::reset);
        title.add(row(3,button("History","Open local encrypted records",owner::history),reset),BorderLayout.EAST);
        top.add(title,BorderLayout.NORTH);
        provider.setSelectedItem(Provider.title(preferred));provider.setFont(font(13,true));provider.setForeground(TEAL);
        model.setFont(font(13,false));model.setPrototypeDisplayValue("claude-fable-5-2-000");
        provider.getAccessibleContext().setAccessibleName("Signed-in provider");
        model.getAccessibleContext().setAccessibleName("Review model");
        whole.setOpaque(false);whole.setFont(font(12,false));whole.setToolTipText("A selection is sent alone unless you check this box.");
        JPanel choices=box(5);choices.add(row(4,provider,model),BorderLayout.WEST);choices.add(whole,BorderLayout.EAST);
        top.add(choices,BorderLayout.CENTER);top.add(source,BorderLayout.SOUTH);root.add(top,BorderLayout.NORTH);
        tabs.setFont(font(12,true));tabs.setForeground(TEAL);
        tabs.addTab("Conversation",scroll(dialog));tabs.addTab("Suggested code",scroll(snippet));tabs.addTab("Outgoing prompt",scroll(prompt));
        dialog.setFont(font(14,false));prompt.setLineWrap(true);prompt.setWrapStyleWord(true);
        JPanel middle=box(4);middle.add(tabs,BorderLayout.CENTER);
        copy=button("Copy code","Copy the suggested code. Nothing is executed.",()->clipboard(snippet.getText(),status));
        copy.setEnabled(false);
        automatic=button("Auto off","Review this tab after an idle period",this::automatic);
        automatic.setVisible(owner.nativeTab());
        JPanel line=box(2);line.add(status,BorderLayout.CENTER);line.add(row(1,automatic,copy),BorderLayout.EAST);
        middle.add(line,BorderLayout.SOUTH);root.add(middle,BorderLayout.CENTER);
        JPanel foot=box(6);
        question.setRows(3);question.getAccessibleContext().setAccessibleName("Question about this code");
        JScrollPane typing=scroll(question);typing.setBorder(new LineBorder(BORDER));
        foot.add(label("Ask about this code, or leave blank for a full review",12,INK,true),BorderLayout.NORTH);
        foot.add(typing,BorderLayout.CENTER);
        preview=button("Preview","Read the full prompt before sending",this::prepare);
        send=primary("Send to "+provider.getSelectedItem(),"Send only the previewed request to the selected client",this::submit);
        stop=button("Cancel","Cancel the active review",()->suspend("Cancelled. A sent request may still count."));
        JPanel actions=box(4);actions.add(privacy,BorderLayout.CENTER);actions.add(row(3,stop,preview,send),BorderLayout.EAST);
        foot.add(actions,BorderLayout.SOUTH);root.add(foot,BorderLayout.SOUTH);
        key(root,"ESCAPE",()->{if(auto.active())suspend("Automatic review off");frame.setVisible(false);});
        key(root,"control ENTER",this::prepare);
        provider.addActionListener(e->{if(!switching){reset();loadModels();}});
        model.addActionListener(e->{if(!switching)reset();});
        whole.addActionListener(e->{auto.stop();invalidate();scope();});
        changed(question,()->{if(!switching){prediction=false;auto.stop();invalidate();}});
        frame.addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent e){if(auto.active())suspend("Automatic review off");}
        });
        reset();loadModels();
    }
    String provider(){return provider.getSelectedIndex()==0?"codex":"claude";}
    String model(){return Objects.toString(model.getSelectedItem(),DEFAULT);}
    String client(){return provider()+"/"+model();}
    void loadModels(){
        long stamp=++version;String p=provider();
        switching=true;model.setModel(new DefaultComboBoxModel<>(new String[]{DEFAULT}));switching=false;
        Background.IO.execute(()->{
            String available=Provider.description(p);List<String> options=Provider.models(p);
            SwingUtilities.invokeLater(()->{
                if(stamp!=version||owner.closed||!p.equals(provider()))return;
                switching=true;
                String prior=model();model.setModel(new DefaultComboBoxModel<>(options.toArray(new String[0])));
                if(options.contains(prior))model.setSelectedItem(prior);
                switching=false;
                if(running==null&&pending==null&&turns.isEmpty())status.setText(available);
            });
        });
    }
    void open(String intent,String who){
        if(!who.isEmpty()&&!who.equals(provider()))provider.setSelectedItem(Provider.title(who));
        Ui.show(frame);scope();
        if(intent.equals("review")||intent.equals("predict")){
            if(running!=null)return;
            question.setText(intent.equals("predict")?"Predict code at the cursor and explain the suggestion.":"");
            prediction=intent.equals("predict");prepare();
        }else{tabs.setSelectedIndex(0);question.requestFocusInWindow();}
    }
    void scope(){
        Panel.State s=owner.state;
        if(s==null){source.setText("Open a do-file or a draft before previewing.");return;}
        Document d=s.doc;
        if(!id.equals(d.id)){id=d.id;whole.setSelected(false);}
        String which=d.selected()&&!whole.isSelected()?"Selection   ·   lines "+d.line(d.start)+"–"+d.line(Math.max(d.start,d.end-1)):
            d.text.isBlank()?"Question only":"Whole file   ·   "+d.count()+" lines";
        source.setText(which+"    ·    "+d.name+"    ·    "+(d.selected()&&!whole.isSelected()?"No earlier turns included":"Up to 3 earlier turns"));
    }
    void setStatus(String value){status.setText(value);owner.view.footer.setText(value);}
    void buttons(){
        boolean busy=running!=null;
        provider.setEnabled(!busy);model.setEnabled(!busy);question.setEditable(!busy);whole.setEnabled(!busy);
        preview.setEnabled(!busy&&!preparing);send.setEnabled(!busy&&pending!=null&&!preparing);
        send.setText("Send to "+provider.getSelectedItem());stop.setEnabled(busy||preparing);
        reset.setEnabled(!busy);
        automatic.setText(auto.active()?"Auto "+auto.calls+"/10":"Auto off");automatic.setForeground(auto.active()?AMBER:TEAL);
        automatic.setEnabled(!busy||auto.active());
        owner.view.agentButton.setText(busy?"Working…":auto.active()?"Auto on":"Agent");
    }
    void invalidate(){
        revision++;preparing=false;pending=null;content(prompt,"");buttons();
        if(tabs.getSelectedIndex()==2)tabs.setSelectedIndex(0);
    }
    void reset(){
        suspend("");turns.clear();owner.answer=null;owner.refresh();prediction=false;
        switching=true;question.setText("");whole.setSelected(false);switching=false;
        content(snippet,"");copy.setEnabled(false);
        content(dialog,"Ask for a correction, a next line, or an explanation.\n\nSelect code for a smaller review. Choose Preview to inspect the outgoing prompt. Sending uses the selected signed-in client. DoAI never runs the answer.\n\nExample\nWhy does my loop return r(198)? Show a corrected version.");
        tabs.setSelectedIndex(0);status.setText("Local checks stay on while you wait.");buttons();scope();
    }
    void suspend(String why){
        auto.stop();if(running!=null)running.cancel();running=null;invalidate();
        if(!why.isBlank())setStatus(why);
    }
    void unavailable(String why){suspend(why);source.setText("Waiting for the editor");}
    void observed(Panel.State s,boolean focused,long editedAt){
        if(!id.isEmpty()&&!id.equals(s.doc.id)){reset();setStatus("New tab   ·   Conversation cleared.");}
        scope();
        if(pending!=null&&!pending.doc.sameCursor(s.doc)){
            invalidate();setStatus("Source changed. Preview the new version.");
        }
        if(!auto.active())return;
        if(!auto.allowed(s.doc,client())){suspend("Automatic review off");return;}
        if(running==null&&auto.calls>=10){auto.stop();buttons();setStatus("Automatic review reached 10 requests.");return;}
        if(focused&&running==null&&pending==null&&!preparing&&auto.ready(s.doc,client(),System.currentTimeMillis(),editedAt)){
            try{
                var q=Agent.prepare(s.doc,owner.app.index.current,provider(),model(),"",true,false,List.of());
                launch(q,true);
            }catch(Exception e){suspend(Main.message(e));}
        }
    }
    void prepare(){
        if(owner.paused){setStatus("Resume local checks before previewing.");return;}
        if(running!=null||preparing)return;
        auto.stop();invalidate();preparing=true;
        long rev=revision;
        String p=provider(),m=model(),ask=question.getText();
        boolean all=whole.isSelected(),predict=prediction;
        List<Agent.Answer> previous=List.copyOf(turns);
        buttons();setStatus("Preparing a local preview…");
        Background.IO.execute(()->{
            try{
                Document d=owner.fresh();
                var q=Agent.prepare(d,owner.app.index.get(),p,m,ask,all,predict,previous);
                SwingUtilities.invokeLater(()->{
                    if(owner.closed||rev!=revision)return;
                    preparing=false;pending=q;content(prompt,q.prompt);tabs.setSelectedIndex(2);
                    source.setText(q.scope+"    ·    "+q.doc.name+"    ·    "+q.prompt.length()+" characters");
                    status.setText("Preview only   ·   No code sent");buttons();
                });
            }catch(Exception e){SwingUtilities.invokeLater(()->{if(rev==revision){preparing=false;setStatus(Main.message(e));buttons();}});}
        });
    }
    void submit(){if(pending!=null&&running==null)launch(pending,false);}
    private void launch(Agent.Query q,boolean automaticTurn){
        if(running!=null||owner.paused||owner.closed)return;
        Cancellation cancelled=new Cancellation();running=cancelled;pending=null;buttons();
        tabs.setSelectedIndex(0);setStatus("Checking the current snapshot…");
        String who=client();
        Background.IO.execute(()->{
            try{
                Document now=owner.fresh();
                if(!q.doc.sameCursor(now)||automaticTurn&&(now.selected()||owner.w.foreground()!=now.frame))
                    throw new Failure("Source or cursor changed. Preview again. Nothing sent.");
                if(automaticTurn)Main.onUI(()->{if(running==cancelled&&auto.allowed(now,who))auto.sent(now,System.currentTimeMillis());else cancelled.cancel();return null;});
                Agent.Answer a=Agent.send(q,cancelled,journal,value->SwingUtilities.invokeLater(()->{
                    if(running==cancelled&&!owner.closed)setStatus(value);
                }),()->{
                    Document current=owner.fresh();
                    if(!q.doc.sameCursor(current)||owner.paused||owner.closed||
                      automaticTurn&&(current.selected()||owner.w.foreground()!=current.frame))
                        throw new Failure("Source or focus changed during sign-in. Nothing sent.");
                });
                Document latest;
                try{latest=owner.fresh();}catch(Exception e){latest=null;}
                boolean valid=q.stillValid(latest);
                SwingUtilities.invokeLater(()->{
                    if(running!=cancelled||owner.closed)return;
                    running=null;
                    if(!automaticTurn){turns.add(a);while(turns.size()>3)turns.remove(0);}
                    if(valid){owner.answer=a;owner.refresh();}
                    String suffix=valid?"":"   ·   Earlier version";
                    if(!automaticTurn||frame.isVisible()){
                        if(dialog.getText().startsWith("Ask for a correction"))content(dialog,"");
                        String body=dialog.getText();
                        if(body.length()>40000)body=body.substring(body.length()-32000);
                        StringBuilder turn=new StringBuilder();
                        turn.append(q.question.isBlank()?"Review":q.question).append("\n").append(Provider.title(q.provider)).append("   ·   ").append(a.model).append(suffix)
                            .append("\n\n").append(a.summary).append("\n");
                        for(Finding f:a.findings){
                            turn.append("\nLine ").append(f.line).append("    ").append(f.level.label()).append("    ").append(f.title).append("\n").append(f.detail).append("\n");
                            if(!f.fix.isBlank())turn.append(f.fix).append("\n");
                        }
                        if(!a.code.isBlank())turn.append("\nSuggested code\n").append(a.code).append("\n");
                        content(dialog,body+(body.isEmpty()?"":"\n\n")+turn);
                        dialog.setCaretPosition(Math.min(dialog.getDocument().getLength(),body.isEmpty()?0:body.length()+2));
                        content(snippet,a.code);copy.setEnabled(!a.code.isBlank());tabs.setSelectedIndex(0);
                        switching=true;if(!automaticTurn)question.setText("");switching=false;prediction=false;
                    }
                    setStatus(valid?"Review complete   ·   "+a.model:"Source changed. Reply kept in History.");
                    buttons();
                });
            }catch(Exception ex){
                SwingUtilities.invokeLater(()->{
                    if(running!=cancelled||owner.closed)return;
                    running=null;auto.stop();setStatus(Main.message(ex));buttons();
                    if(!automaticTurn){dialog.append("\n\n"+Main.message(ex));dialog.setCaretPosition(dialog.getDocument().getLength());}
                });
            }
        });
    }
    void automatic(){
        if(auto.active()){suspend("Automatic review off");return;}
        if(running!=null||owner.state==null||owner.paused)return;
        Document d=owner.state.doc;
        if(d.editor==0||!d.simple||d.selected()||d.text.isBlank()){
            setStatus("Use a native tab with code and clear any selection first.");return;
        }
        if(pending==null||!pending.doc.sameCursor(d)||!pending.question.isBlank()||!pending.whole||!turns.isEmpty()){
            setStatus("Use New chat and preview a whole tab with a blank question first.");return;
        }
        String who=client();
        if(!confirm(frame,"Allow automatic AI on this tab?",
            "After you edit "+d.name+", DoAI will send the whole tab to "+provider.getSelectedItem()+" ("+model()+") after 12 idle seconds. This includes future edits, without a preview each time.\n\nUp to 10 requests, at least 60 seconds apart. Plan limits apply. Only enable this for nonconfidential code. Closing this agent window, changing tabs, pausing or a failed request stops automatic sending."))return;
        if(owner.state==null||!d.sameCursor(owner.state.doc)||!client().equals(who)||owner.closed||owner.paused)return;
        invalidate();auto.arm(d,who,System.currentTimeMillis());auto.last=d.text;
        setStatus("Automatic review armed for future edits.");buttons();
    }
    void close(){version++;suspend("");turns.clear();content(prompt,"");frame.dispose();}
}
