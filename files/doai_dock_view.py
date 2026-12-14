"""Compact Stata pane. All typing happens in independent DoAI dialogs."""
import time
import tkinter as tk
import doai_review as ai
from doai_views import (px,font,frame,label,paragraph,button,toggle,combo,Scroller,_dialog,_wait,
                   INK,MUTED,TEAL,MINT,BG,EDGE,WHITE,ROSE,ORANGE,BLUE)


def action(row,text,fn,side="left",primary=False,flat=True,size=12,pad=7,enabled=True):
    b=button(row,text,fn,primary,flat,size,pad,4)
    b.configure(takefocus=False)
    if not enabled:b.configure(state="disabled")
    b.pack(side=side)
    return b


def row(parent,bg=WHITE,where="top",x=8,y=0):
    r=frame(parent,bg)
    r.pack(side=where,fill="x",padx=px(x),pady=px(y))
    return r


def tile(parent):
    border=frame(parent,WHITE,highlightthickness=1,highlightbackground=EDGE)
    border.pack(fill="x",pady=(0,px(5)))
    return row(border,x=10,y=6)


def clear(w):
    for child in w.winfo_children():child.destroy()


class DockView:
    """Only rebuild changing sections. Keep the results scroll position as the cursor moves."""
    def __init__(self,panel,win):
        self.p=panel
        self.win=win
        self.size=None
        self.kind=None
        self.scroller=None
        self.head_key=self.body_key=self.foot_key=None
        self.side=self.narrow=False

    def arrange(self,kind,width,height):
        self.size=width,height
        self.kind=kind
        self.side=kind=="side"
        self.narrow=width<px(570)
        if self.scroller:self.scroller.dispose()
        self.scroller=None
        clear(self.win)
        self.win.configure(bg=WHITE)
        if self.side:
            frame(self.win,EDGE,width=1).pack(side="left",fill="y")
        else:
            frame(self.win,TEAL,height=px(2)).pack(fill="x")
        self.head=row(self.win,x=6,y=3)
        self.head_key=self.body_key=self.foot_key=None
        if kind!="strip":
            self.nav=row(self.win,x=6) if self.narrow else self.head
            frame(self.win,EDGE,height=1).pack(fill="x")
            self.foot=row(self.win,where="bottom",x=7,y=4)
            frame(self.win,EDGE,height=1).pack(side="bottom",fill="x")
            self.scroller=Scroller(self.win,compact=True)
        self.refresh()

    def later(self,fn):
        # Do not destroy a Tk button while Windows is dispatching its click.
        return lambda:self.p.root.after_idle(fn)

    def switch(self,mode):
        return self.later(lambda:self.p.set_layout(mode))

    def header(self):
        p=self.p
        r=self.head
        clear(r)
        strip=self.kind=="strip"
        if not strip and self.nav!=r:clear(self.nav)
        logo=tk.Canvas(r,width=px(23),height=px(23),highlightthickness=0,bg=TEAL)
        logo.pack(side="left",padx=(px(1),px(5)))
        logo.create_line(*[px(i) for i in (5,7,10,12,5,17)],fill=WHITE,width=px(2),joinstyle="round")
        logo.create_line(px(11),px(16),px(18),px(16),fill=WHITE,width=px(2))
        label(r,"DoAI",15,INK,True).pack(side="left",padx=(0,px(5)))
        action(r,"×",self.later(p.close),"right",size=15,pad=5)
        action(r,"Expand" if strip else "–",self.later(p.collapse),"right",size=12 if strip else 15,pad=5)
        action(r,"Resume" if p.paused else "Pause",self.later(p.toggle_pause),"right",pad=5)
        action(r,"Float",self.switch("float"),"right",flat=False,pad=6)
        if not strip:
            if self.side:
                action(r,"Bottom",self.switch("bottom"),"right",pad=5)
            elif p.host.target:
                from doai_dock import area,layout
                dims=area(p.host.target.view)
                side=layout(*dims,"side")
                if side and side[0]=="side":action(r,"Right",self.switch("side"),"right",pad=5)
        if strip:
            count=len(p.items)+len(p.answer["items"] if p.answer else ())
            info="Paused" if p.paused else "Reviewing…" if p.busy else f"{count} issue"+("" if count==1 else "s")
            if p.auto.key:info+="  ·  Auto AI"
            label(r,info,12,TEAL,True).pack(side="left",padx=px(5))
            return
        n=len(p.items)
        names={"Local":"Checks"+(f" ({n})" if n else ""),"AI":"Reviewing…" if p.busy else "AI review","Library":"Library"}
        for key,text in names.items():
            selected=key==p.tab
            b=action(self.nav,text,self.later(lambda k=key:p.open_tab(k)),flat=not selected,pad=8)
            if not selected:b.config(fg=MUTED)
            if self.narrow:b.pack_configure(expand=True,fill="x")

    def footer(self):
        p=self.p
        clear(self.foot)
        valid=bool(p.doc) and not p.paused
        if p.suffix and p.predicted:
            line=row(self.foot,MINT,x=0,y=1)
            preview=label(line," "+p.suffix,12,INK,mono=True)
            if preview.winfo_reqwidth()>self.size[0]-px(142):
                action(line,"View…",self.completion,"right",flat=False,pad=7)
                preview.config(text=" "+p.nexttitle["text"],font=font(12,True))
            else:
                action(line,"Insert",p.insert,"right",flat=False,pad=7)
                action(line,"Copy",lambda:p.copy(p.suffix),"right",pad=5)
            preview.pack(side="left",fill="x",expand=True)
        status=("Auto AI  ·  "+p.provider.get()+"  ·  "+str(p.auto.calls)+"/10" if p.auto.key else
                "Local checks  ·  Preview before sending" if self.side else "")
        if p.paused:status="Paused"
        elif p.busy:status="Waiting for "+p.provider.get()+"…"
        elif time.monotonic()<p.note_until:status=p.note
        elif p.query.get().strip():status="Question  ·  "+p.query.get().strip()
        elif p.ink.unavailable:status=p.ink.notice
        if status:
            label(self.foot,status,11,TEAL if p.auto.key else MUTED).pack(fill="x",pady=(0,px(2)))
        r=row(self.foot,x=0)
        action(r,p.provider.get()+" ▾",self.options,pad=5,enabled=not p.busy)
        if self.side:
            action(r,"History",p.history,"right",pad=5)
            action(r,"Ask…",self.ask,"right",pad=5,enabled=valid and not p.busy)
            r=row(self.foot,x=0,y=2)
        else:
            action(r,"Ask…",self.ask,pad=7,enabled=valid and not p.busy)
            if self.size[0]>=px(565):action(r,"History",p.history,pad=6)
        action(r,p.review["text"],p.review_action,"right",primary=True,pad=9,enabled=valid or p.busy)
        if valid and p.doc.selected and not p.busy:
            action(r,"Full tab",lambda:p.ask(whole=True),"right",pad=6)
        else:
            action(r,"Predict",lambda:p.ask(predict=True),"right",pad=7,
                   enabled=bool(valid and p.doc.caret and not p.busy))
        if not self.narrow and not status and self.size[0]>=px(665):
            msg="Auto AI on" if p.auto.key else "Local checks"
            label(r,msg,11,TEAL,True).pack(side="right",padx=px(9))

    def info(self,title,desc):
        t=tile(self.scroller.body)
        paragraph(t,title,13,INK,True)
        if desc:paragraph(t,desc,12,MUTED,pady=(px(3),0))
        return t

    def finding(self,f):
        p=self.p
        doc=p.doc
        body=tile(self.scroller.body)
        fg,bg={"Error":(ROSE,"#FCEBE7"),"Warning":(ORANGE,"#FFF1D9"),"Note":(BLUE,"#E7EFF9")}[f.kind]
        r=row(body,x=0)
        label(r,"  "+f.kind+"  ",11,fg,True,bg=bg).pack(side="left",ipady=px(2))
        action(r,f"Line {f.line}  ↗",lambda:p.jump(doc,f.line),pad=7)
        if f.fix:
            caption="Copy "+f.fix if len(f.fix)<=5 else "Copy fix"
            action(r,caption,lambda:p.copy(f.fix),"right",flat=False,pad=7)
        if self.narrow or len(f.title)>44:
            paragraph(body,f.title,13,INK,True,pady=(px(2),0))
        else:
            paragraph(r,f.title,13,INK,True,pady=(px(3),0))
        paragraph(body,f.detail,12,MUTED,pady=(px(2),0))
        if f.fix and len(f.fix)>5:
            paragraph(body,f.fix,12,TEAL,False,True,pady=(px(3),0))

    def results(self,items):
        p=self.p
        page_size=25
        if len(items)>page_size:
            r=row(self.scroller.body,BG,x=1)
            p.page=min(p.page,(len(items)-1)//page_size)
            start=page_size*p.page
            label(r,f"{start+1}–{min(start+page_size,len(items))} of {len(items)}",12,MUTED,True).pack(side="left")
            def change(delta):
                p.page+=delta;p.show();self.refresh()
            if len(items)>start+page_size:action(r,"Next",self.later(lambda:change(1)),"right")
            if p.page:action(r,"Back",self.later(lambda:change(-1)),"right")
            items=items[start:start+page_size]
        for f in items:self.finding(f)

    def library(self):
        p=self.p
        term=p.lookup.get().strip()
        r=row(self.scroller.body,BG,x=0)
        action(r,"Find…",self.find,primary=True)
        action(r,"Refresh",lambda:p.reload(True),"right")
        if term:
            action(r,"Clear",lambda:p.lookup.set(""),"right")
            label(r,term,12,INK,True).pack(side="left",padx=px(8))
        else:
            self.info("Command library",f"{len(p.db.help):,} help topics  ·  {len(p.db.community):,} community entries\nRefresh checks local help and public package metadata.")
        names=p.db.search(term)
        if not names:self.info("No matching topic","Try a different spelling or use findit in Stata.")
        for i,k in enumerate(names):
            tag,ref,title,syntax,opts=p.db.describe(k)
            body=tile(self.scroller.body)
            head=row(body,x=0)
            action(head,k,lambda name=k:p.lookup.set(name),flat=False)
            label(head,tag,11,MUTED,True).pack(side="right")
            if title:paragraph(body,title,12,INK)
            if term and i==0:
                if syntax:paragraph(body,syntax,12,MUTED,False,True,pady=(px(5),0))
                if opts:paragraph(body,"Help keywords   "+", ".join(opts[:30]),12,MUTED,pady=(px(5),0))
                cmd=syntax if tag=="Community" else "help "+ref
                action(body,"Copy  "+cmd,lambda value=cmd:p.copy(value),pad=0)

    def body(self):
        p=self.p
        self.scroller.reset()
        if p.tab=="Library":
            self.library()
        elif p.paused:
            self.info("Checks paused","Resume to read this tab again. Auto AI stays off.")
        elif not p.doc:
            self.info("Waiting for the editor","Activate a do-file to resume checking.")
        elif p.tab=="Local":
            if p.checked!=p.generation:
                self.info("Checking this tab…","")
            elif p.items:
                self.results(p.items)
            else:
                self.info("No local issues found" if p.doc.text.strip() else "Ready when you are",
                          f"Checked {p.lines:,} lines, including unsaved edits. Stata has not run the code.")
                if self.side or self.size[1]>px(200):
                    self.info("Predict the next line","Write a comment describing your goal. Press Enter and choose Predict to preview a request.")
        elif p.busy:
            self.info(p.provider.get()+" is reviewing your code","You can keep typing. Earlier replies stay in History.")
        else:
            if p.feedback:self.info("Review update",p.feedback)
            if p.answer:
                a=p.answer
                self.info(a["provider"]+"  ·  "+a["model"],a["scope"]+"\n"+a["summary"])
                self.results(a["items"])
            elif not p.feedback:
                self.info("Ask "+p.provider.get(),"Use Ask for a question, or select code in Stata and choose Review selection. Check the preview before sending.")
                b=tile(self.scroller.body)
                action(b,"Model and settings",self.options,flat=False)
                action(b,"History",p.history,"right")

    def refresh(self):
        p=self.p
        head=(self.kind,p.tab,len(p.items),p.paused,p.busy,bool(p.auto.key),
              len(p.answer["items"]) if p.answer else 0)
        if self.head_key!=head:
            self.header();self.head_key=head
        if self.kind=="strip":return
        foot=(p.engine(),p.query.get(),p.paused,p.busy,bool(p.auto.key),p.auto.calls,
              p.suffix,p.nexttitle["text"],p.note if time.monotonic()<p.note_until else "",p.ink.notice,
              p.doc and (p.doc.caret,p.doc.selected),p.review["text"])
        if self.foot_key!=foot:
            self.footer();self.foot_key=foot
        body=(p.tab,p.page,p.paused,p.busy,p.generation,p.checked,id(p.items),id(p.answer),p.feedback,
              p.lookup.get(),id(p.db),p.provider.get())
        if self.body_key!=body:
            self.body();self.body_key=body

    def completion(self):
        p=self.p
        if p.modal or p.closed or not p.suffix:return
        accepted=[]
        p.modal=True;p.tip.hide()
        try:
            d,base=_dialog(p.root,"Suggested code",510,234)
            paragraph(base,p.nexttitle["text"],16,TEAL,True)
            paragraph(base,p.suffix,14,INK,False,True,pady=(px(13),0))
            r=row(base,where="bottom",x=0)
            def insert():
                accepted.append(True);d.destroy()
            action(r,"Insert",insert,"right",primary=True)
            action(r,"Copy",lambda:p.copy(p.suffix),"right")
            action(r,"Cancel",d.destroy,"right")
            _wait(d)
        finally:p.modal=False
        if accepted and not p.closed:p.insert()

    def prompt(self,title,hint,var,confirm):
        p=self.p
        if p.modal or p.closed:return False
        p.modal=True;p.tip.hide()
        try:
            d,base=_dialog(p.root,title,510,211)
            paragraph(base,title,18,INK,True)
            paragraph(base,hint,12,MUTED,pady=(px(3),px(10)))
            edit=tk.Entry(base,font=font(14),bg=BG,fg=INK,bd=0,highlightcolor=TEAL,
                          highlightbackground=EDGE,highlightthickness=1,insertbackground=INK)
            edit.pack(fill="x",ipady=px(8))
            edit.insert(0,var.get());edit.select_range(0,"end")
            accepted=[]
            def done(event=None):
                accepted.append(edit.get());d.destroy()
            r=row(base,where="bottom",x=0)
            action(r,confirm,done,"right",primary=True)
            action(r,"Cancel",d.destroy,"right")
            edit.bind("<Return>",done)
            _wait(d,edit)
            if not accepted or p.closed:return False
            var.set(accepted[0]);return True
        finally:p.modal=False

    def ask(self):
        p=self.p
        if self.prompt("Ask "+p.provider.get(),"The next screen previews the code and question before sending.",p.query,"Preview"):
            p.ask()

    def find(self):
        self.prompt("Find a Stata command","Search installed help, aliases and the local community index.",self.p.lookup,"Find")

    def options(self):
        p=self.p
        if p.modal or p.closed or p.busy:return
        p.modal=True;p.tip.hide()
        ok=[]
        try:
            d,base=_dialog(p.root,"Settings",442,425)
            paragraph(base,"DoAI settings",19,INK,True)
            paragraph(base,"Provider and model",12,MUTED,pady=(px(11),px(5)))
            provider=tk.StringVar(d,p.provider.get());model=tk.StringVar(d,p.model.get())
            bar=row(base,x=0)
            def engine():
                model.set(ai.DEFAULT)
                which.configure(values=ai.MODELS[provider.get()])
                auto.set(False)
            who=combo(bar,provider,["Codex","Claude"],9,engine)
            who.pack(side="left",padx=(0,px(7)))
            auto=tk.BooleanVar(d,bool(p.auto.key))
            which=combo(bar,model,ai.MODELS[provider.get()],16,lambda:auto.set(False))
            which.pack(side="left",fill="x",expand=True)
            marks=tk.BooleanVar(d,p.show_marks.get())
            tips=tk.BooleanVar(d,p.show_tips.get())
            frame(base,EDGE,height=1).pack(fill="x",pady=px(14))
            toggle(base,"Show errors and warnings in the editor",marks,None).pack(fill="x")
            toggle(base,"Show code suggestions",tips,None).pack(fill="x",pady=px(8))
            cb=toggle(base,"Auto AI for this tab",auto,None)
            cb.pack(fill="x")
            if p.paused or not p.doc:cb.configure(state="disabled")
            paragraph(base,"Auto AI needs a separate preview and your confirmation. Local checks work with Auto AI off.",12,MUTED,pady=(px(6),0))
            r=row(base,where="bottom",x=0)
            def save():
                ok.append(True);d.destroy()
            action(r,"Apply",save,"right",primary=True)
            action(r,"Cancel",d.destroy,"right")
            _wait(d)
        finally:p.modal=False
        if not ok or p.closed:return
        if p.engine()!=(provider.get(),model.get()):
            p.provider.set(provider.get());p.model.set(model.get())
            p.which.configure(values=ai.MODELS[p.provider.get()])
            p.change_engine(False)
        p.show_marks.set(marks.get());p.show_tips.set(tips.get())
        p.suggest();p.sync_editor()
        if auto.get()!=bool(p.auto.key):
            p.auto_var.set(auto.get());p.toggle_auto()
