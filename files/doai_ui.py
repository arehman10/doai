"""Live whole-file checks and explicit AI actions for one Stata session."""
import queue
import threading
import time
import tkinter as tk
from tkinter import ttk, messagebox
from pathlib import Path
import traceback
import os
import sys

import doai_editor as editor
import doai_review as ai
import doai_checks as checks
import doai_library as library
import doai_dock as dock
import doai_marks as marks
from doai_dock_view import DockView
from doai_views import (setup,px,font,frame,label,paragraph,button,toggle,combo,card,Scroller,history,preview,
                   Suggestion,INK,MUTED,TEAL,MINT,BLUE,BG,EDGE,WHITE,ROSE,ORANGE)


class Panel:
    def __init__(self,owner,path,settings,bus):
        self.owner,self.path,self.args,self.bus=owner,path,settings,bus
        self.db=library.Library(settings.roots,settings.stata)
        self.root=r=setup()
        r.title("DoAI for Stata")
        r.configure(bg=BG)
        r.report_callback_exception=self.error
        w,h=px(426),min(px(797),r.winfo_screenheight()-px(115))
        r.geometry(f"{w}x{h}+{max(0,r.winfo_screenwidth()-w-px(20))}+{px(25)}")
        r.minsize(min(w,px(389)),min(h,px(530)))
        self.closed=self.paused=self.modal=self.checking=self.busy=self.scanning=self.refreshing=False
        self.doc=self.answer=self.ai_at=self.predicted=self.problem=self.cancel=None
        self.items=[]
        self.suffix=self.ai_suffix=self.feedback=self.note=""
        self.pending=settings.mode
        self.layout="float" if path or settings.mode=="float" else "auto"
        self.host=dock.Host(r)
        self.ink=marks.Ink(owner)
        self.inline=dock.Inline(r)
        self.show_marks=tk.BooleanVar(r,True)
        self.fallback_at=time.monotonic()+1.25
        self.running=False
        self.bad_target=None
        self.waiting_since=None
        self.view_key=None
        self.tab="Local"
        self.page=0
        self.edited=self.moved=self.note_until=self.generation=0
        self.auto=ai.Auto()
        self.results=queue.SimpleQueue()
        self.auto_var=tk.BooleanVar(r,False)
        self.show_tips=tk.BooleanVar(r,True)
        self.provider=tk.StringVar(r,settings.provider.title() or "Codex")
        self.model=tk.StringVar(r,ai.DEFAULT)
        self.query=tk.StringVar(r)
        self.lookup=tk.StringVar(r)
        self.current_action=""
        self.anchor_at=time.monotonic()+1.4
        self.next_owner=0;self.check_public=time.monotonic()+30
        self.raised=False;self.session=0;self.checked=-1
        self.heading()
        self.bottom()
        self.list=Scroller(r)
        self.tip=Suggestion(r,self.insert)
        self.show()
        r.protocol("WM_DELETE_WINDOW",self.close)
        r.bind("<Control-Return>",lambda e:self.ask() if not self.modal and not self.busy else None)
        self.worker("models",ai.codex_models)

    def error(self,typ,exc,tb):
        self.stop_auto()
        self.tip.hide()
        self.notify("Panel error. See the local diagnostics file.")
        try:
            library.HOME.mkdir(exist_ok=True,parents=True)
            with (library.HOME/"diagnostics.txt").open("a",encoding="utf-8") as f:
                f.write(time.strftime("%Y-%m-%d %H:%M:%S")+"  "+typ.__name__+" "+
                        " > ".join(f"{Path(s.filename).name}:{s.lineno}" for s in traceback.extract_tb(tb))+"\n")
        except OSError:pass

    def heading(self):
        top=frame(self.root,WHITE)
        top.pack(fill="x")
        inner=frame(top)
        inner.pack(fill="x",padx=px(17),pady=(px(14),0))
        row=frame(inner);row.pack(fill="x")
        logo=tk.Canvas(row,width=px(32),height=px(32),highlightthickness=0,bg=TEAL)
        logo.pack(side="left")
        logo.create_line(*[px(i) for i in (8,10,14,16,8,22)],fill=WHITE,width=px(2.3),joinstyle="round")
        logo.create_line(px(16),px(22),px(25),px(22),fill=WHITE,width=px(2.3))
        label(row,"DoAI",20,INK,True).pack(side="left",padx=(px(8),px(8)))
        self.badge=label(row,"  ●  Live  ",12,TEAL,True,bg=MINT)
        self.badge.pack(side="left",ipady=px(3))
        self.pause=button(row,"Pause",self.toggle_pause,pady=5)
        self.pause.pack(side="right")
        button(row,"Move",self.switch_side,flat=True,padx=7,pady=5).pack(side="right")
        if not self.path:
            button(row,"Dock",lambda:self.set_layout("auto"),flat=True,padx=7,pady=5).pack(side="right")
        self.name=label(inner,"Waiting for Stata",17,INK,True)
        self.name.pack(fill="x",pady=(px(10),px(1)))
        self.meta=label(inner,"Open a do-file to start",12,MUTED)
        self.meta.pack(fill="x",pady=(0,px(6)))
        self.tabs={}
        nav=frame(top);nav.pack(fill="x",padx=px(12))
        for i,key in enumerate(("Local","AI","Library")):
            nav.columnconfigure(i,weight=1,uniform="nav")
            b=button(nav,key,lambda name=key:self.open_tab(name),flat=True,size=13,padx=2,pady=9)
            b.grid(row=0,column=i,sticky="nsew")
            line=frame(nav,WHITE,height=px(3));line.grid(row=1,column=i,sticky="ew")
            self.tabs[key]=(b,line)
        frame(top,EDGE,height=1).pack(fill="x")
        self.searchbar=frame(top)
        self.searchentry=tk.Entry(self.searchbar,textvariable=self.lookup,font=font(13),bg=BG,fg=INK,highlightcolor=TEAL,highlightthickness=1,
                                  highlightbackground=EDGE,bd=0,insertbackground=INK)
        self.searchentry.pack(side="left",expand=True,fill="x",ipady=px(7))
        self.lookup.trace_add("write",lambda *a:self.search())
        button(self.searchbar,"Refresh",lambda:self.reload(True),padx=9).pack(side="left",padx=(px(7),0))

    def bottom(self):
        box=frame(self.root,WHITE)
        box.pack(side="bottom",fill="x")
        frame(box,EDGE,height=1).pack(fill="x")
        inner=frame(box);inner.pack(fill="x",padx=px(16),pady=(px(11),px(10)))
        q=frame(inner,"#F9FBFC",highlightbackground="#C3D2D7",highlightthickness=1)
        q.pack(fill="x",pady=(0,px(9)))
        self.entry=tk.Entry(q,font=font(13),bg=q["background"],fg=INK,textvariable=self.query,relief="flat",highlightthickness=0,
                            bd=0,insertbackground=INK)
        self.entry.pack(fill="x",padx=px(10),pady=px(7))
        self.hint=label(q,"Ask a question about the code (optional)",13,"#657982",cursor="xterm")
        self.hint.place(x=px(10),rely=.50,anchor="w")
        self.hint.bind("<Button-1>",lambda e:self.entry.focus_set())
        self.entry.bind("<FocusIn>",lambda e:self.hint.place_forget())
        self.entry.bind("<FocusOut>",lambda e:self.prompt_hint())
        self.query.trace_add("write",lambda *a:self.prompt_hint())
        controls=frame(inner);controls.pack(fill="x")
        self.who=combo(controls,self.provider,["Codex","Claude"],8,self.change_engine)
        self.who.pack(side="left")
        self.which=combo(controls,self.model,ai.MODELS[self.provider.get()],13,lambda:self.change_engine(False))
        self.which.pack(side="left",padx=(px(7),px(8)),expand=True,fill="x")
        self.next_ai=button(controls,"Predict",lambda:self.ask(predict=True),False,padx=13)
        if not self.path:self.next_ai.pack(side="right",fill="y")
        actions=frame(inner);actions.pack(fill="x",pady=(px(8),0))
        self.review=button(actions,"Review tab",self.review_action,True,padx=9,pady=7)
        self.review.pack(side="left",fill="x",expand=True)
        self.whole=button(actions,"Full tab",lambda:self.ask(whole=True),False,padx=9,pady=7)
        button(actions,"History",self.history,flat=True,padx=9,pady=7).pack(side="right",padx=(px(6),0))
        opts=frame(inner)
        self.auto_btn=toggle(opts,"Auto AI for this tab",self.auto_var,self.toggle_auto)
        self.auto_btn.pack(side="left")
        toggle(opts,"Suggestions",self.show_tips,self.suggest).pack(side="left",padx=(px(6),0))
        toggle(opts,"Inline",self.show_marks,self.sync_editor).pack(side="left",padx=(px(6),0))
        if not self.path:opts.pack(fill="x",pady=(px(8),0))
        self.foot=paragraph(inner,"Local checks only. Preview before sending.",12,MUTED,pady=(px(5),0))
        self.slot=frame(self.root,MINT)
        self.nextbar=frame(self.slot)
        button(self.nextbar,"Insert",self.insert,padx=10).pack(side="right")
        button(self.nextbar,"Copy",lambda:self.copy(self.suffix),flat=True,padx=8).pack(side="right",padx=(0,px(6)))
        group=frame(self.nextbar);group.pack(side="left",fill="x",expand=True,padx=(0,px(5)))
        self.nexttitle=label(group,"",12,TEAL,True);self.nexttitle.pack(fill="x")
        self.code=paragraph(group,"",14,INK,False,True,pady=(px(3),0))

    def prompt_hint(self):
        if not self.query.get() and self.root.focus_get()!=self.entry:self.hint.place(x=px(10),rely=.50,anchor="w")
        else:self.hint.place_forget()

    def engine(self):
        return self.provider.get(),self.model.get()

    def change_engine(self,reset=True):
        self.stop_auto()
        if reset:
            self.model.set(ai.DEFAULT);self.which.config(values=ai.MODELS[self.provider.get()])
        self.ai_suffix=""
        self.suggest()
        self.status()
        if self.tab=="AI":self.show()

    def worker(self,kind,fn,tag=None):
        def run():
            try:out=fn()
            except Exception as err:out=err
            self.results.put((kind,tag,out))
        threading.Thread(target=run,daemon=kind!="review").start()

    def finish(self):
        while not self.results.empty():
            kind,tag,out=self.results.get()
            failed=isinstance(out,Exception)
            if kind=="local":
                self.checking=False
                if tag==self.generation and self.doc:
                    self.checked=self.generation
                    self.items=out if not failed else [checks.Finding(1,"Note","CHECK","Local checks incomplete",type(out).__name__)]
                    self.page=0
                    if self.tab=="Local":self.show()
            if kind=="models" and not failed:
                ai.MODELS["Codex"]=out
                if self.provider.get()=="Codex":self.which.configure(values=out)
            if kind=="db":
                self.scanning=False
                if failed:
                    self.notify("Could not update the command index. The last copy is still available.")
                else:
                    changed=out.fingerprint!=self.db.fingerprint or out.remote.get("date")!=self.db.remote.get("date")
                    self.db=out
                    if changed:self.checked=-1
                    if self.tab=="Library":self.show()
            if kind=="remote":
                self.refreshing=False
                if failed:self.notify("Community refresh unavailable. The previous catalogue remains in use.")
                else:
                    self.notify("Metadata checked. No packages installed.")
                    self.reload(False)
            if kind=="review":
                req,automatic,session=tag
                self.busy=False;self.cancel=None
                if self.paused or session!=self.session:continue
                if failed:
                    self.stop_auto()
                    self.feedback=str(out) if isinstance(out,ai.Refusal) else f"Review failed ({type(out).__name__}). Check your CLI, network and local history folder."
                    self.open_tab("AI")
                elif not req.doc.same(self.doc):
                    self.feedback="The source changed. The earlier response is in History."
                else:
                    self.answer=out
                    if req.predict and not out["completion"]:
                        self.feedback="No suitable completion returned. Add a comment with your goal and place the cursor on the next blank line."
                    if out["completion"] and req.doc.same_caret(self.doc):
                        self.ai_at=req.doc;self.ai_suffix=out["completion"];self.suggest()
                    if not automatic or out["items"]:self.open_tab("AI")
                    if self.auto.calls>=10:self.stop_auto();self.notify("10 automatic reviews complete. Auto AI is off.")
                self.show()

    def notify(self,msg):
        self.note=msg;self.note_until=time.monotonic()+8
        self.foot.configure(text=msg)

    def status(self):
        doc=self.doc
        valid=doc is not None and not self.paused
        mode="Paused" if self.paused else "Waiting" if not valid else "Live" if doc.live else "Saved"
        self.badge.configure(text="  ●  "+mode+"  ",bg=MINT if valid else BG,fg=TEAL if valid else MUTED)
        self.pause.configure(text="Resume" if self.paused else "Pause")
        self.name.configure(text="Checks paused" if self.paused else doc.name if valid else "Waiting for Stata" if not self.path else "File unavailable")
        if valid:
            self.meta.configure(text=f"{self.lines:,} lines   ·   "+("Watching saved changes" if not doc.live else
                "Multiple or rectangular selection" if not doc.simple else f"Selection on lines {doc.line(doc.start)}–{doc.line(max(doc.start,doc.end-1))}" if doc.selected else
                f"Cursor on line {doc.line(doc.start)}   ·   Includes unsaved changes"))
        else:self.meta.configure(text="No new code is being checked")
        self.review.configure(text="Cancel review" if self.busy else "Review selection" if valid and doc.selected else
                              "Review file" if self.path else "Review tab",state="normal" if valid or self.busy else "disabled")
        self.next_ai.configure(state="normal" if valid and doc.caret and not self.busy else "disabled")
        self.auto_btn.configure(state="normal" if (valid and not self.busy) or self.auto.key else "disabled")
        self.entry.configure(state="normal" if valid and not self.busy else "disabled")
        for w in (self.who,self.which):w.configure(state="disabled" if self.busy else "readonly")
        if valid and doc.selected and not self.busy:
            if not self.whole.winfo_manager():self.whole.pack(side="left",padx=(px(5),0))
        elif self.whole.winfo_manager():self.whole.pack_forget()
        self.tabs["Local"][0].configure(text="Checks"+(f"  ({len(self.items)})" if self.items else ""))
        self.tabs["AI"][0].configure(text="Reviewing…" if self.busy else "AI review"+(f"  ({len(self.answer['items'])})" if self.answer else ""))
        note=("Paused. No new code is being read." if self.paused else
              f"Waiting for {self.provider.get()}… You can keep typing." if self.busy else
              self.note if time.monotonic()<self.note_until else
              f"Auto AI on   ·   {self.provider.get()}   ·   {self.auto.calls} of 10 requests   ·   Whole tab" if self.auto.key else
              self.ink.notice if self.ink.unavailable else
              "Local checks only. Preview code before sending.")
        self.foot.configure(text=note)

    def open_tab(self,key):
        self.tab=key;self.page=0
        self.show()
        if key=="Library" and self.root.winfo_viewable():self.searchentry.focus_set()

    def info(self,title,text,accent=False):
        body=card(self.list.body)
        paragraph(body,title,15,TEAL if accent else INK,True)
        paragraph(body,text,13,MUTED,pady=(px(5),0))
        return body

    def copy(self,s):
        try:
            self.root.clipboard_clear();self.root.clipboard_append(s)
            self.notify("Copied to the clipboard.")
        except tk.TclError:self.notify("The clipboard is busy. Try again.")

    def jump(self,doc,line):
        try:
            if not editor.go(doc,line):self.notify("The source changed. Try the updated finding.")
        except editor.Unavailable:self.notify("Waiting for the editor to become available.")

    def finding(self,f):
        body=card(self.list.body)
        fg,bg={"Error":(ROSE,"#FCEBE7"),"Warning":(ORANGE,"#FFF1D9"),"Note":(BLUE,"#E7EFF9")}[f.kind]
        row=frame(body);row.pack(fill="x")
        label(row,"  "+f.kind+"  ",12,fg,True,bg=bg).pack(side="left",ipady=px(2))
        doc=self.doc
        if doc and doc.live:
            button(row,f"Line {f.line}   ↗",lambda:self.jump(doc,f.line),flat=True,size=12,padx=5,pady=2).pack(side="right")
        else:label(row,f"Line {f.line}",12,MUTED,True).pack(side="right")
        paragraph(body,f.title,15,INK,True,pady=(px(5),px(3)))
        paragraph(body,f.detail,13)
        if f.fix:
            block=frame(body,"#EAF4F2")
            block.pack(fill="x",pady=(px(8),0))
            button(block,"Copy",lambda:self.copy(f.fix),flat=True,size=12,padx=8,pady=6).pack(side="right")
            code=label(block,f.fix,13,"#134F4C",mono=True,wraplength=px(250))
            code.pack(side="left",fill="x",expand=True,padx=(px(9),0),pady=px(6))
            code.bind("<Configure>",lambda e:code.config(wraplength=max(px(90),e.width-2)))

    def render_items(self,items):
        page_size=25
        if len(items)>page_size:
            row=frame(self.list.body);row.pack(fill="x",pady=(0,px(8)))
            start=self.page*page_size
            label(row,f"{start+1}–{min(start+page_size,len(items))} of {len(items)}",12,MUTED,True).pack(side="left")
            def change(step):
                self.page+=step;self.show()
            if start+page_size<len(items):button(row,"Next",lambda:change(1),pady=3).pack(side="right")
            if self.page:button(row,"Back",lambda:change(-1),pady=3).pack(side="right")
            items=items[start:start+page_size]
        for f in items:self.finding(f)

    def show(self):
        for key,(b,bar) in self.tabs.items():
            b.configure(fg=TEAL if key==self.tab else MUTED)
            bar.configure(bg=TEAL if key==self.tab else WHITE)
        if self.tab=="Library":
            if not self.searchbar.winfo_manager():self.searchbar.pack(fill="x",padx=px(15),pady=px(9))
            self.search();return
        self.searchbar.pack_forget()
        self.list.reset()
        if self.paused:
            self.info("Monitoring is paused","Resume to read the current tab again. Auto AI stays off.");return
        if not self.doc:
            self.info("Connect to Stata",self.problem or editor.WAIT)
            if not self.path:self.info("Try the practice file","Enter doai demo in Stata. Click a finding’s line number to jump to the code.",True)
            return
        if self.tab=="Local":
            if self.checked!=self.generation:
                self.info("Checking the full document…","Local results update as you type.");return
            if self.items:self.render_items(self.items)
            else:
                self.info("No local issues found" if self.doc.text.strip() else "Ready when you are",
                    "The rules check common errors and risks across the file. Stata has not run the code.",True)
                if self.doc.live:self.info("Try a prediction","Pause after a partial command or on a blank line. For an AI prediction, describe the next step in a comment, press Enter and click Predict.")
                self.info("Check a command","Open Library to search installed documentation and the community catalogue.")
        else:
            if self.busy:
                self.info(self.provider.get()+" is reviewing your code","If the code changes, the earlier reply stays in History.",True);return
            if self.feedback:self.info("Review update",self.feedback)
            if self.answer:
                a=self.answer
                self.info(a["provider"]+"  ·  "+a["model"],a["scope"]+"\n"+a["summary"],True)
                self.render_items(a["items"])
            elif not self.feedback:
                self.info("Ask "+self.provider.get(),"Enter a question or request a review. Highlight a block in Stata to send less code. You will be able to preview the prompt.")

    def search(self):
        if self.tab!="Library":return
        self.list.reset()
        term=self.lookup.get().strip()
        if not term:
            stamp=time.strftime("%H:%M",time.localtime(self.db.scanned))
            self.info("Command library",f"{len(self.db.help):,} local help topics  ·  {len(self.db.alias):,} aliases\n"
                f"{len(self.db.community):,} community entries  ·  {self.db.remote.get('date','No snapshot')}\n"
                f"Local index checked at {stamp}. Refresh also checks Zenodo for public package metadata.",True)
        names=self.db.search(term)
        if not names:self.info("No matching topic","Try the full command name or search from Stata with findit.")
        for i,k in enumerate(names):
            tag,ref,title,syntax,opts=self.db.describe(k)
            body=card(self.list.body)
            row=frame(body);row.pack(fill="x")
            button(row,k,lambda key=k:self.lookup.set(key),True if i==0 and term else False,pady=3,padx=7).pack(side="left")
            label(row,tag,12,MUTED,True).pack(side="right")
            if title:paragraph(body,title,13,INK,pady=(px(6),0))
            if term and i==0:
                if syntax:paragraph(body,syntax,13,MUTED,False,True,pady=(px(7),0))
                if opts:paragraph(body,"Help keywords   "+", ".join(opts[:30]),12,MUTED,pady=(px(6),0))
                action=syntax if tag=="Community" else "help "+ref
                button(body,"Copy  "+action,lambda s=action:self.copy(s),flat=True,padx=0,pady=5).pack(anchor="w")

    def reload(self,public=False):
        if not self.scanning:
            self.scanning=True
            self.worker("db",lambda:library.Library(self.args.roots,self.args.stata))
        if public and not self.refreshing:
            self.refreshing=True;self.notify("Checking public metadata. No source code is sent.")
            self.worker("remote",library.refresh_ssc)

    def stop_auto(self):
        self.auto.stop();self.auto_var.set(False)

    def toggle_pause(self):
        self.paused=not self.paused
        self.session+=1
        self.generation+=1
        self.note_until=0
        self.doc=self.answer=self.predicted=self.ai_at=None
        self.query.set("")
        self.items=[];self.ai_suffix=self.suffix=self.feedback=""
        self.tip.hide();self.slot.pack_forget();self.stop_auto()
        if self.cancel:self.cancel.set()
        self.show();self.status()
        if self.paused:self.sync_editor()

    def suggest(self):
        self.predicted=self.doc
        self.suffix=""
        if self.doc and self.doc.caret and self.show_tips.get() and not self.paused:
            ai_match=self.ai_at and self.ai_at.same_caret(self.doc)
            self.suffix=(self.ai_suffix if ai_match else "") or checks.predict(self.doc,self.db)
            if self.suffix:
                source=self.provider.get() if ai_match and self.ai_suffix else "Local"
                what="Complete line" if self.doc.prefix.strip() else "Next line"
                self.nexttitle.config(text=f"{source}  ·  {what} {self.doc.line(self.doc.start)}")
                self.code.config(text=self.suffix)
                self.nextbar.pack(fill="x",padx=px(15),pady=px(9))
                self.slot.pack(side="bottom",fill="x",before=self.list.pane)
                return
        self.slot.pack_forget();self.tip.hide()

    def insert(self):
        if self.paused or self.modal or not self.predicted or not self.suffix:return
        self.tip.hide()
        try:
            if editor.accept(self.predicted,self.suffix):
                self.notify("Inserted in Stata. Ctrl+Z undoes this change.")
                self.predicted=None;self.ai_suffix=self.suffix="";self.slot.pack_forget()
            else:
                self.notify("Insert not confirmed. Check the cursor, then use Copy if needed.")
        except editor.Unavailable:self.notify("Wait for the editor and check the cursor before retrying.")

    def history(self):
        self.modal=True;self.tip.hide()
        try:history(self.root)
        finally:self.modal=False

    def read(self):
        return editor.read(self.owner,self.path)

    def confirm(self,req,recurring):
        self.modal=True;self.tip.hide()
        try:
            if not preview(self.root,req,recurring):return False
            after=self.read()
            if req.doc!=after:
                raise ai.Refusal("Your code, tab or cursor changed. Preview it again.")
            return True
        finally:self.modal=False

    def toggle_auto(self):
        if not self.auto_var.get():
            self.stop_auto()
            if self.cancel:self.cancel.set()
            return
        try:
            source=self.read()
            if not source.live or not source.same(self.doc) or source.selected or not source.simple:
                raise ai.Refusal("Clear the selection and activate a single tab to enable automatic reviews.")
            req=ai.prepare(source,*self.engine(),self.db,whole=True)
            if not self.confirm(req,True):
                self.stop_auto();return
            self.auto.arm(source,self.engine(),time.monotonic())
            self.note_until=0
        except (editor.Unavailable,ai.Refusal) as err:
            self.stop_auto();self.feedback=str(err);self.open_tab("AI")

    def review_action(self):
        if self.busy:
            self.stop_auto()
            if self.cancel:self.cancel.set()
        else:self.ask()

    def ask(self,automatic=False,predict=False,whole=False):
        if self.busy or self.paused or self.closed or self.modal:return
        try:
            source=self.read()
            if not source.same(self.doc):raise ai.Refusal("The code changed. Wait for the panel to refresh and try again.")
            if automatic and (not self.auto.ready(source,self.engine(),time.monotonic(),self.edited) or source.root!=editor.foreground()):return
            req=ai.prepare(source,*self.engine(),self.db,"" if automatic else self.query.get(),predict,whole or automatic)
            if not automatic and not self.confirm(req,False):return
            if automatic:self.auto.sent(source,time.monotonic())
            if predict:self.show_tips.set(True)
            self.busy=True;self.note_until=0
            self.feedback="";self.answer=None
            self.cancel=event=threading.Event()
            self.worker("review",lambda:ai.review(req,event),(req,automatic,self.session))
            if not automatic:self.open_tab("AI")
            self.status()
        except (editor.Unavailable,ai.Refusal) as err:
            if automatic:self.stop_auto()
            self.feedback=str(err);self.answer=None;self.open_tab("AI")

    def command(self,mode):
        if mode in ("dock","float"):
            self.set_layout("auto" if mode=="dock" else "float")
            return
        if self.paused:self.toggle_pause()
        self.host.collapsed=False
        if self.root.state()=="iconic":self.root.deiconify()
        if self.root.state()=="normal":self.root.lift()
        if self.busy and mode.startswith(("review","predict","watchcodex","watchclaude")):
            self.notify("A review is already running. Finish or cancel it first.")
            return
        for engine in ("codex","claude"):
            if mode.endswith(engine):
                mode=mode[:-len(engine)]
                self.provider.set(engine.title());self.change_engine()
        self.pending=mode

    def set_layout(self,mode):
        if self.closed or self.modal or self.path or mode not in ("auto","side","bottom","float"):return
        self.layout=mode
        self.bad_target=None
        self.host.collapsed=False
        self.fallback_at=0
        self.tip.hide()
        self.sync_editor()
        if self.root.winfo_viewable():
            self.root.lift()
            if mode!="float":
                self.notify("Open a larger, single editor view to dock. Float stays available.")

    def collapse(self):
        if self.closed or self.modal:return
        self.host.collapsed=not self.host.collapsed
        self.sync_editor()

    def floating(self):
        if self.running and self.root.state()=="withdrawn":
            self.root.deiconify()
            if not self.path:self.root.after_idle(self.place_float)

    def place_float(self,switch=False):
        if self.closed or not self.root.winfo_viewable() or self.host.active:return
        window=dock.parent(self.root.winfo_id())
        if not window or editor.pid(window)!=os.getpid():return
        doc=self.doc
        live=doc and doc.live and editor.pid(doc.root)==self.owner
        if not switch and not live:return
        work=dock.work_area(doc.root if live and not switch else window)
        if not work:return
        at=dock.float_position(editor.bounds(window),editor.bounds(doc.root) if live else work,work,switch)
        if at:
            dock.move(window,0,*at,0,0,dock.SWP_NOACTIVATE|dock.SWP_NOZORDER|1)

    def remove_marks(self):
        self.inline.close()
        try:self.ink.reset()
        except editor.Unavailable:pass

    def sync_marks(self,target):
        doc=self.doc
        if not self.show_marks.get() or not target or self.paused:
            if self.ink.h or self.inline.pool:self.remove_marks()
            return
        if not all(dock.area(doc.editor)):
            self.inline.hide()
            return
        if self.ink.h and self.ink.h!=doc.editor:
            self.inline.close()
        key=(doc.editor,self.generation,self.checked,id(self.items),id(self.answer))
        findings=()
        if self.ink.key!=key:
            findings=self.items if self.checked==self.generation else []
            if self.answer:findings=findings+self.answer["items"]
        try:
            self.ink.update(doc,key,findings)
            if self.ink.label_ok:
                self.inline.refresh(doc,self.ink)
            else:self.inline.hide()
        except editor.Unavailable:
            if self.ink.key==key:self.inline.hold(doc,self.ink)
            else:self.inline.hide()
        except tk.TclError:
            self.inline.close()

    def sync_editor(self):
        if self.closed:return
        host=self.host
        target=dock.Target.get(self.owner,self.doc) if not self.path else None
        old=host.target
        dormant=old and old.valid() and editor._minimized(old.root) and not self.doc
        if self.paused or dormant:
            self.remove_marks()
            if self.layout!="float" and old and old.valid() and host.child and host.child.valid():
                if editor._minimized(old.root):
                    host.child.hide();return
                if host.position(self.layout):
                    host.surface.refresh();return
            host.release()
            self.floating()
            return
        # Stata publishes the active tab before completing its Windows layout.
        # Wait for real bounds before attaching to a new control. Otherwise the
        # floating fallback can open over the editor for one or two polls.
        if target and target!=self.view_key:
            self.view_key=target
            self.fallback_at=time.monotonic()+3
            self.bad_target=None
        if self.layout!="float" and target and (not all(dock.area(target.view)) or not all(dock.area(target.ctrl))):
            self.inline.hide()
            if host.child:host.release()
            if self.ink.h and self.ink.h!=target.ctrl:self.remove_marks()
            if time.monotonic()>=self.fallback_at:self.floating()
            return
        active=False
        if self.layout!="float" and target and self.bad_target!=target:
            try:
                active=host.update(self.owner,self.doc,self.layout,lambda w:DockView(self,w))
            except (editor.Unavailable,tk.TclError,OSError):
                self.bad_target=target
                self.notify("This view cannot dock. You can retry with Dock.")
            except Exception as exc:
                self.bad_target=target
                self.error(type(exc),exc,exc.__traceback__)
        if active:
            if self.root.state()!="withdrawn":self.root.withdraw()
        else:
            if host.child:host.release()
            if self.layout=="float" or target or time.monotonic()>=self.fallback_at:
                self.floating()
        self.sync_marks(target)
        if active:host.surface.refresh()

    def switch_side(self):
        self.anchor_at=None
        self.place_float(True)

    def process(self):
        now=time.monotonic()
        if now>=self.next_owner:
            if not editor.is_stata(self.owner):
                self.close();return
            self.next_owner=now+2
        for action in self.bus.poll():
            if action=="stop":
                self.close();return
            if not self.modal:self.command(action)
        if self.modal:return
        if not self.paused:
            try:new=self.read();problem=None
            except editor.Unavailable as err:new=None;problem=str(err)
            if problem==editor.BUSY and self.doc and self.doc.live:
                # During a Stata command or tab transition Windows can time out.
                # Avoid repeatedly removing and rebuilding the active dock.
                self.tip.hide();self.inline.hold(self.doc,self.ink)
                if self.auto.key:
                    self.stop_auto()
                    if self.cancel:self.cancel.set()
                if self.waiting_since is None:self.waiting_since=now
                if now-self.waiting_since<1.5:return
            else:self.waiting_since=None
            old=self.doc
            changed=not new.same(old) if new else old is not None or problem!=self.problem
            cursor=changed or old!=new
            self.doc=new;self.problem=problem
            auto_stopped=bool(self.auto.key and not self.auto.allowed(new,self.engine()))
            if auto_stopped:
                if self.cancel:self.cancel.set()
                self.stop_auto();self.notify("Auto AI stopped on an editor or tab change.")
            if cursor:
                self.moved=now;self.predicted=None;self.ai_at=None
                self.ai_suffix=self.suffix=""
                self.tip.reset();self.slot.pack_forget()
            if changed:
                if old and (not new or old.key!=new.key):
                    self.query.set("")
                    if not auto_stopped:self.note_until=0
                    if self.tab!="Library":self.tab="Local"
                self.edited=now
                self.generation+=1
                self.lines=new.line(len(new.text)) if new else 0
                self.items=[];self.answer=None;self.feedback="";self.page=0
                if self.tab!="Library":
                    if not self.busy:self.tab="Local"
                    self.show()
            # A short tab can be checked on the first poll after an edit. Keep
            # the debounce for larger sources and do all parsing off the UI thread.
            if new and not self.checking and self.checked!=self.generation and (
                    len(new.text)<16384 or now-self.edited>=(.10 if len(new.text)<65536 else .24)):
                self.checking=True
                db=self.db
                self.worker("local",lambda:checks.analyze(new.text,db),self.generation)
            if new and new.live and self.anchor_at and now>=self.anchor_at:
                self.anchor_at=None
                self.place_float()
            if new and self.predicted is None and now-self.moved>.30:self.suggest()
            if self.pending:
                action=self.pending;self.pending=None
                if action in ("review","predict"):
                    # Keep polling the Stata close signal even during a preview dialog.
                    self.root.after_idle(lambda:self.ask(predict=action=="predict"))
                if action in ("library","refresh"):
                    self.open_tab("Library")
                    if action=="refresh":self.reload(True)
            if self.auto.ready(new,self.engine(),now,self.edited) and not self.busy and (self.host.active or self.root.state()=="normal") and editor.foreground()==new.root:
                self.ask(automatic=True)
            if now-self.db.scanned>300 and not self.scanning:self.reload(False)
        self.finish()
        if self.closed:return
        self.status()
        self.sync_editor()
        front=editor.foreground()
        above=bool(self.root.state()=="normal" and (editor.pid(front)==self.owner or editor.pid(front)==os.getpid()))
        if above!=self.raised:
            self.raised=above;self.root.attributes("-topmost",above)
        # A visible diagnostic owns the line-end slot. The prediction remains
        # available in the panel, including when Stata or the tip loses focus.
        if (self.suffix and self.doc and self.predicted and self.predicted.same_caret(self.doc)
            and not self.inline.on_line(self.doc.line(self.doc.start))
            and (self.host.active or self.root.state()=="normal")):
            try:self.tip.show(self.doc,self.suffix)
            except editor.Unavailable:self.tip.hide()
        else:self.tip.hide()
        if not self.paused and now>=self.check_public:
            self.check_public=now+86400
            if time.time()-self.db.remote.get("checked",0)>604800:self.reload(True)

    def tick(self):
        if self.closed:return
        try:self.process()
        except Exception as exc:self.error(type(exc),exc,exc.__traceback__)
        if not self.closed:
            pending=(self.doc and self.checked!=self.generation and not self.paused
                     and not self.modal and not self.waiting_since and len(self.doc.text)<65536)
            self.root.after(75 if pending else 280,self.tick)

    def close(self):
        if self.closed:return
        self.closed=True;self.stop_auto()
        if self.cancel:self.cancel.set()
        try:
            self.tip.hide()
            self.remove_marks()
        finally:
            try:self.host.release()
            finally:
                try:self.root.destroy()
                except tk.TclError:pass

    def run(self):
        self.running=True
        if self.layout=="float":self.floating()
        self.root.after(100,self.tick)
        try:self.root.mainloop()
        finally:self.close()
