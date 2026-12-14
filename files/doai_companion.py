"""DoAI's portable editor. Tk is optional for checks on saved files."""
from __future__ import annotations
from dataclasses import dataclass
import json
import os
from pathlib import Path
import queue
import re
import sys
import threading
import time
import tkinter as tk
from tkinter import filedialog, font, messagebox, ttk

import doai_checks as checks
import doai_library as library
import doai_marks as marks
import doai_review as ai
from doai_portable import LIMIT, read_source, reply, report_check, report_status, save_copy


INK="#172f42"
SLATE="#526b7a"
TEAL="#006c60"
MINT="#e2f4ef"
BORDER="#dae4e7"
PAPER="#ffffff"
BG="#f3f7f8"
COLORS={"Error":("#ae2b2d","#fee9e7"),"Warning":("#905000","#fff1d7"),"Note":("#275f84","#e7f2fd")}
SHORTCUT="Command" if sys.platform=="darwin" else "Control"
MONO="Menlo" if sys.platform=="darwin" else ("Consolas" if os.name=="nt" else "DejaVu Sans Mono")
SANS="Helvetica Neue" if sys.platform=="darwin" else ("Segoe UI" if os.name=="nt" else "DejaVu Sans")
PAGE=12


def worker(fn):
    threading.Thread(target=fn,daemon=True).start()


def label(parent,text="",color=INK,size=10,bold=False,bg=None,**options):
    return tk.Label(parent,text=text,font=(SANS,size,"bold" if bold else "normal"),
                    bg=bg or parent["bg"],fg=color,anchor="w",borderwidth=0,highlightthickness=0,
                    padx=0,pady=0,**options)


def button(parent,text,fn,main=False,**options):
    # Label buttons keep their fill on macOS, where native buttons ignore bg.
    bg=TEAL if main else parent["bg"]
    b=label(parent,text,PAPER if main else TEAL,10,True,bg,takefocus=True,cursor="hand2")
    b.configure(**{"padx":9,"pady":6,**options})
    def invoke(_):
        if b["state"]!="disabled":fn()
        return "break"
    b.bind("<ButtonRelease-1>",invoke)
    b.bind("<Return>",invoke)
    b.bind("<space>",invoke)
    b.bind("<Enter>",lambda e:b.configure(bg="#00554e" if main else MINT))
    b.bind("<Leave>",lambda e:b.configure(bg=bg))
    b.bind("<FocusIn>",lambda e:b.configure(highlightthickness=1,highlightcolor=TEAL))
    b.bind("<FocusOut>",lambda e:b.configure(highlightthickness=0))
    return b


def readonly(parent,content,*,mono=False):
    area=tk.Frame(parent,bg=PAPER)
    area.pack(fill="both",expand=True)
    scroll=ttk.Scrollbar(area,orient="vertical")
    text=tk.Text(area,wrap="word",font=(MONO if mono else SANS,10),fg=INK,bg=PAPER,bd=0,
                 width=8,height=3,padx=12,pady=10,highlightthickness=0,yscrollcommand=scroll.set)
    scroll.configure(command=text.yview)
    scroll.pack(side="right",fill="y")
    text.pack(fill="both",expand=True)
    text.insert("1.0",content)
    text.configure(state="disabled")
    return text


@dataclass(frozen=True)
class Draft:
    name:str
    text:str
    start:int
    end:int
    live:bool=True
    simple:bool=True

    @property
    def key(self):return ("portable",self.name)
    @property
    def caret(self):
        return self.live and self.start==self.end and (self.end==len(self.text) or self.text[self.end]=="\n")
    @property
    def selected(self):return self.start!=self.end
    @property
    def prefix(self):return self.text[self.text.rfind("\n",0,self.start)+1:self.start]
    def line(self,position):return 1+self.text.count("\n",0,position)


class Companion:
    def __init__(self,root,db,request):
        self.root,self.db,self.request=root,db,request
        self.folder=Path(request.get("folder",Path.home()))
        self.inbox=queue.Queue()
        self.closed=self.dirty=self.paused=self.checking=self.scanning=self.busy=False
        self.source=self.file_stamp=self.panel=self.popout=self.timer=self.paint_timer=None
        self.watch_error=False
        self.tab="Checks"
        self.name="Untitled"
        self.generation=0
        self.checked=-1
        self.page=0
        self.items=[]
        self.by_line={}
        self.ai_items=[]
        self.chips=[]
        self.ai_output="Preview the exact prompt before sending any code."
        self.suggestion=None
        self.cancel=threading.Event()
        self.provider=tk.StringVar(root,value="Codex")
        self.question=tk.StringVar(root)
        self.term=tk.StringVar(root)
        self.term.trace_add("write",lambda *a:self.search())
        self.scale=max(.9,min(2.5,root.winfo_fpixels("1i")/96))
        self.width=min(self.px(1220),root.winfo_screenwidth()-36)
        self.height=min(self.px(760),root.winfo_screenheight()-80)
        root.title("DoAI")
        root.configure(bg=BORDER)
        root.geometry(f"{self.width}x{self.height}")
        root.minsize(min(self.width,self.px(740)),min(self.height,self.px(430)))
        root.protocol("WM_DELETE_WINDOW",self.ask_close)
        root.report_callback_exception=self.on_exception
        self.build_editor()
        self.build_panel()
        self.open_text("","Untitled")
        self.command(request,first=True)
        self.root.after(50,self.tick)
        self.root.after(1050,self.watch_disk)
        self.root.after(300000,self.reindex)
        self.root.after(3000,self.public_due)

    def px(self,n):return round(n*self.scale)

    def on_exception(self,typ,exc,tb):
        if not self.closed:self.notify("DoAI could not complete that action. "+typ.__name__)

    def build_editor(self):
        top=tk.Frame(self.root,bg=PAPER,padx=self.px(14),pady=self.px(10))
        top.pack(fill="x",pady=(0,1))
        logo=tk.Canvas(top,bg=TEAL,width=self.px(28),height=self.px(28),highlightthickness=0)
        logo.pack(side="left",padx=(0,self.px(7)))
        logo.create_line(*(self.px(n) for n in (7,7,13,13,7,19)),width=self.px(2),fill=PAPER)
        logo.create_line(*(self.px(n) for n in (14,20,21,20)),width=self.px(2),fill=PAPER)
        label(top,"DoAI",INK,15,True).pack(side="left")
        self.state=label(top,"  Live  ",TEAL,9,True,MINT)
        self.state.pack(side="left",padx=self.px(12),ipady=3)
        self.pause_btn=button(top,"Pause",self.pause)
        self.pause_btn.pack(side="right")
        self.view_btn=button(top,"Float",self.toggle_view)
        self.view_btn.pack(side="right")
        for name,action in (("Save copy",self.save),("Open",self.open_dialog),("New",self.new)):
            button(top,name,action).pack(side="right",padx=1)
        self.filename=label(top,"Untitled",INK,10,True)
        self.filename.pack(side="left",fill="x",expand=True,padx=4)
        bottom=tk.Frame(self.root,bg=BG,padx=self.px(12),pady=self.px(6))
        bottom.pack(side="bottom",fill="x",pady=(1,0))
        self.position=label(bottom,"",SLATE,9)
        self.position.pack(side="right")
        self.status=label(bottom,"Local checks on",SLATE,9)
        self.status.pack(side="left",fill="x",expand=True,padx=(0,10))
        self.main=tk.Frame(self.root,bg=BORDER)
        self.main.pack(fill="both",expand=True)
        self.bar=tk.Frame(self.main,bg=PAPER,width=min(self.px(380),int(self.width*.39)))
        self.bar.pack(side="right",fill="y",padx=(1,0))
        self.bar.pack_propagate(False)
        body=tk.Frame(self.main,bg=PAPER)
        body.pack(side="left",fill="both",expand=True)
        self.notice=tk.Frame(body,bg=BG,padx=10)
        self.watch_label=label(self.notice,"Watching saved code",SLATE,9)
        self.watch_label.pack(side="left",fill="x",expand=True)
        button(self.notice,"Edit copy",self.edit_copy).pack(side="right")
        self.next=tk.Frame(body,bg=BG,padx=self.px(10),pady=self.px(7))
        self.next.pack(side="bottom",fill="x")
        label(self.next,"Next",TEAL,10,True).pack(side="left")
        self.accept_btn=button(self.next,"Insert",self.accept,True)
        self.accept_btn.pack(side="right")
        self.hint=label(self.next,"",SLATE,10)
        self.hint.pack(side="left",fill="x",expand=True,padx=10)
        self.edit_area=tk.Frame(body,bg=PAPER)
        self.edit_area.pack(fill="both",expand=True)
        xscroll=ttk.Scrollbar(self.edit_area,orient="horizontal")
        xscroll.pack(side="bottom",fill="x")
        self.gutter=tk.Canvas(self.edit_area,width=self.px(54),bg=BG,highlightthickness=0)
        self.gutter.pack(side="left",fill="y")
        scroll=ttk.Scrollbar(self.edit_area)
        scroll.pack(side="right",fill="y")
        self.mono=font.Font(root=self.root,family=MONO,size=12)
        self.code=tk.Text(self.edit_area,undo=True,autoseparators=True,maxundo=250,width=1,height=1,
                     wrap="none",fg=INK,bg=PAPER,font=self.mono,bd=0,highlightthickness=0,
                     tabs=(self.mono.measure("    "),),padx=self.px(10),pady=self.px(10),
                     spacing3=self.px(4),insertbackground=TEAL,selectbackground="#bedfee",
                     selectforeground=INK,exportselection=False)
        self.code.pack(fill="both",expand=True)
        scroll.configure(command=self.code.yview)
        xscroll.configure(command=self.code.xview)
        self.code.configure(yscrollcommand=lambda *a:self.scroll(scroll,a),xscrollcommand=lambda *a:self.scroll(xscroll,a))
        for tag,color in (("verb","#184aa3"),("string","#84344f"),("comment","#187440")):
            self.code.tag_configure(tag,foreground=color)
        for kind,(color,tint) in COLORS.items():
            self.code.tag_configure(kind,foreground=color,background=tint,underline=True)
        self.code.tag_raise("sel")
        self.code.bind("<<Modified>>",self.modified)
        self.code.bind("<Configure>",lambda e:self.schedule_paint())
        for seq in ("<KeyRelease>","<ButtonRelease-1>","<<Selection>>"):
            self.code.bind(seq,lambda e:self.cursor())
        for key,fn in (("o",self.open_dialog),("s",self.save),("n",self.new),("space",self.accept)):
            self.root.bind(f"<{SHORTCUT}-{key}>",lambda e,f=fn:(f(),"break")[1])
        self.root.bind("<Escape>",lambda e:self.set_suggestion(""))


    def scroll(self,bar,args):
        bar.set(*args)
        self.schedule_paint()

    def schedule_paint(self):
        if not self.paint_timer and not self.closed:self.paint_timer=self.root.after_idle(self.paint)

    def paint(self):
        self.paint_timer=None
        if self.closed or not self.code.winfo_ismapped():return
        code=self.code
        self.gutter.delete("all")
        count=0
        first=int(code.index("@0,0").split(".")[0])
        last=int(code.index(f"@0,{code.winfo_height()}").split(".")[0])
        for tag in ("verb","comment","string","Error","Warning","Note"):
            code.tag_remove(tag,f"{first}.0",f"{last+1}.0")
        for n in range(first,min(first+250,last+1)):
            ix=f"{n}.0"
            data=code.dlineinfo(ix)
            if not data:continue
            x,y,width,height,baseline=data
            row=code.get(ix,ix+" lineend")
            if len(row)<8000:
                if row.lstrip().startswith(("*","//")):
                    code.tag_add("comment",ix,ix+" lineend")
                else:
                    cmd=re.match(r"^\s*(\w+)",row)
                    if cmd and cmd[1].lower() in self.db.all:
                        code.tag_add("verb",f"{n}.{cmd.start(1)}",f"{n}.{cmd.end(1)}")
                    for match in re.finditer(r'"[^"\n]*"|(?<!\S)//.*',row):
                        tag="comment" if match[0].startswith("//") else "string"
                        code.tag_add(tag,f"{n}.{match.start()}",f"{n}.{match.end()}")
            issues=self.by_line.get(n,())
            self.gutter.create_text(self.gutter.winfo_width()-self.px(9),y+(height-self.px(3))//2,
                anchor="e",text=str(n),font=(MONO,10),fill=SLATE)
            if not issues or self.paused:continue
            head=issues[0]
            color,tint=COLORS[head.kind]
            mid=y+height//2
            self.gutter.create_oval(self.px(8),mid-self.px(3),self.px(14),mid+self.px(3),outline="",fill=color)
            for f in reversed(issues[:12]):
                if len(row)>80000:continue
                start,end=marks.span(row,f)
                if end>start:code.tag_add(f.kind,f"{n}.{start}",f"{n}.{end}")
            left=x+width+self.px(12)
            room=code.winfo_width()-left-self.px(6)
            if left<0 or room<self.px(58):continue
            if count==len(self.chips):
                chip=label(code,"",size=9,bold=True,cursor="hand2")
                chip.configure(padx=5)
                self.chips.append(chip)
            chip=self.chips[count]
            chip.configure(text=head.kind+"  ·  "+head.title,fg=color,bg=tint)
            if chip.winfo_reqwidth()>room:chip.configure(text=head.kind)
            if chip.winfo_reqwidth()>room:continue
            chip.bind("<Button-1>",lambda e,issue=head:self.reveal(issue))
            chip.place(x=left,y=y,height=max(1,height-self.px(2)),bordermode="outside")
            count+=1
        for chip in self.chips[count:]:chip.place_forget()

    def text(self):return self.code.get("1.0","end-1c")

    def document(self):
        selection=self.code.tag_ranges("sel")
        a,b=selection if selection else ("insert","insert")
        start=len(self.code.get("1.0",a))
        end=start+len(self.code.get(a,b)) if selection else start
        return Draft(self.name,self.text(),start,end,self.source is None)

    def set_suggestion(self,suffix,doc=None):
        self.suggestion=(doc,suffix) if suffix else None
        self.accept_btn.configure(state="normal" if suffix else "disabled",disabledforeground="#b7ded9")
        if suffix:self.hint.configure(text=suffix,font=(MONO,10),fg=INK)
        else:
            msg="Pause at the end of a line for a suggestion"
            if self.source:msg="Edit a copy to enable suggestions"
            if self.paused:msg="Live checks are paused"
            self.hint.configure(text=msg,font=(SANS,9),fg=SLATE)

    def cursor(self):
        ln,col=map(int,self.code.index("insert").split("."))
        self.position.configure(text=f"Line {ln}   Col {col+1}    UTF-8")
        if self.paused or self.source or self.checked!=self.generation or ln in self.by_line:
            self.set_suggestion("")
            return
        doc=self.document()
        self.set_suggestion(checks.predict(doc,self.db),doc)

    def accept(self):
        if not self.suggestion or self.source or self.paused:return
        doc,suffix=self.suggestion
        if self.document()!=doc or not checks.safe_completion(doc,suffix):
            self.set_suggestion("")
            return
        self.code.edit_separator()
        self.code.insert("insert",suffix)
        self.code.edit_separator()
        self.code.see("insert")
        self.code.focus_set()
        self.set_suggestion("")

    def modified(self,event=None):
        if not self.code.edit_modified():return
        self.code.edit_modified(False)
        self.dirty=True
        self.changed()

    def changed(self):
        self.generation+=1
        self.by_line={}
        self.items=[]
        self.ai_items=[]
        self.page=0
        self.ai_output="Preview the exact prompt before sending any code."
        self.filename.configure(text=self.name+(" *" if self.dirty else ""))
        self.root.title(self.filename["text"]+"  -  DoAI")
        self.cursor()
        self.schedule_paint()
        if self.timer:self.root.after_cancel(self.timer)
        self.timer=None
        if not self.paused:self.timer=self.root.after(200,self.analyze)
        self.notify("Local checks paused" if self.paused else "Checking locally…")
        if self.tab=="Checks":self.update_checks()
        elif self.tab=="AI" and hasattr(self,"answer"):self.write_answer()

    def analyze(self):
        self.timer=None
        if self.paused or self.closed:return
        if self.checking:
            self.timer=self.root.after(160,self.analyze)
            return
        version,db,text=self.generation,self.db,self.text()
        if len(text.encode("utf-8"))>LIMIT:
            self.notify("Over 4 MiB. Split the document to resume checks.")
            return
        self.checking=True
        def analyze_text():
            try:self.inbox.put(("checks",version,checks.analyze(text,db)))
            except Exception:self.inbox.put(("checks",version,None))
        worker(analyze_text)

    def receive_checks(self,version,items):
        self.checking=False
        if version!=self.generation or self.paused:return
        if items is None:
            self.notify("The local check failed. Edit the text or reopen DoAI to retry.")
            return
        self.checked=version
        self.items=items
        self.index_findings()
        self.cursor()
        self.notify(f"Checked {int(self.code.index('end-1c').split('.')[0]):,} lines locally    ·    Code was not run")

    def index_findings(self):
        self.by_line={}
        for f in sorted(self.items+self.ai_items,key=lambda f:("Error","Warning","Note").index(f.kind)):
            self.by_line.setdefault(f.line,[]).append(f)
        self.schedule_paint()
        if self.tab=="Checks":self.update_checks()
        else:self.tab_buttons["Checks"].configure(text=self.check_count())

    def pause(self):
        self.paused=not self.paused
        self.pause_btn.configure(text="Resume" if self.paused else "Pause")
        self.state.configure(text="  Paused  " if self.paused else "  Live  ",bg=BG if self.paused else MINT)
        self.changed()

    def notify(self,message):
        self.status.configure(text=message)


    def check_count(self):
        n=len(self.items)+len(self.ai_items)
        return "Checks"+(f" ({n})" if n else "")

    def build_panel(self):
        if self.panel:self.panel.destroy()
        self.panel=tk.Frame(self.popout or self.bar,bg=BG)
        self.panel.pack(fill="both",expand=True)
        strip=tk.Frame(self.panel,bg=PAPER)
        strip.pack(fill="x",side="top",pady=(0,1))
        self.tab_buttons={}
        for name in ("Checks","AI","Library"):
            b=button(strip,self.check_count() if name=="Checks" else name,lambda n=name:self.choose(n))
            b.configure(anchor="center",pady=self.px(11))
            b.pack(side="left",fill="x",expand=True)
            self.tab_buttons[name]=b
        self.content=None
        self.choose(self.tab)

    def toggle_view(self):
        if self.popout:
            self.panel.destroy()
            self.panel=None
            self.popout.destroy()
            self.popout=None
            self.bar.pack(side="right",fill="y",padx=(1,0),before=self.main.winfo_children()[1])
            self.view_btn.configure(text="Float")
        else:
            self.bar.pack_forget()
            self.popout=tk.Toplevel(self.root)
            self.popout.title("DoAI  -  "+self.name)
            self.popout.configure(bg=BG)
            self.popout.geometry(f"{self.px(400)}x{min(self.px(620),self.height)}")
            self.popout.minsize(self.px(300),self.px(330))
            self.popout.protocol("WM_DELETE_WINDOW",self.toggle_view)
            self.view_btn.configure(text="Dock")
            dockbar=tk.Frame(self.popout,bg=PAPER)
            dockbar.pack(side="top",fill="x")
            button(dockbar,"Dock",self.toggle_view).pack(side="right",padx=4)
            label(dockbar,"DoAI",INK,12,True).pack(side="left",padx=12)
        self.build_panel()

    def choose(self,name):
        self.tab=name
        for key,b in self.tab_buttons.items():
            b.configure(fg=TEAL if key==name else SLATE)
            b.bind("<Leave>",lambda e,k=key:e.widget.configure(bg=MINT if k==self.tab else PAPER))
            b.configure(bg=MINT if key==name else PAPER)
        if self.content:self.content.destroy()
        self.content=tk.Frame(self.panel,bg=BG)
        self.content.pack(fill="both",expand=True)
        if name=="Checks":self.update_checks()
        elif name=="Library":self.library_panel()
        else:self.ai_panel()

    def update_checks(self):
        self.tab_buttons["Checks"].configure(text=self.check_count())
        for child in self.content.winfo_children():child.destroy()
        all_items=sorted(self.items+self.ai_items,key=lambda f:f.line)
        if not all_items:
            frame=tk.Frame(self.content,bg=PAPER,padx=self.px(20),pady=self.px(23))
            frame.pack(fill="x",padx=self.px(10),pady=self.px(12))
            text="Checks paused" if self.paused else (
                "No issues found locally" if self.checked==self.generation else "Waiting for local checks")
            label(frame,text,TEAL,11,True).pack(anchor="w")
            explain="Resume to check the current text." if self.paused else (
                "Open a do-file or paste code here. DoAI checks your text without running it." if not self.text().strip()
                else "These checks cover common syntax and spelling mistakes. Data and macros can change the result when Stata runs the file.")
            self.wrapped(frame,explain,SLATE).pack(fill="x",pady=(8,0))
            return
        self.page=min(self.page,(len(all_items)-1)//PAGE)
        start=self.page*PAGE
        row=tk.Frame(self.content,bg=BG,padx=10,pady=6)
        row.pack(fill="x")
        if start+PAGE<len(all_items):button(row,"Next",lambda:self.paginate(1)).pack(side="right")
        if start:button(row,"Back",lambda:self.paginate(-1)).pack(side="right")
        title=(f"{start+1}–{min(start+PAGE,len(all_items))} of {len(all_items)}" if len(all_items)>PAGE
               else "Select a line to see the code")
        label(row,title,SLATE,9).pack(side="left",pady=4)
        canvas=tk.Canvas(self.content,bg=BG,highlightthickness=0,width=20,height=5)
        sb=ttk.Scrollbar(self.content,command=canvas.yview,orient="vertical")
        canvas.configure(yscrollcommand=sb.set)
        sb.pack(side="right",fill="y")
        canvas.pack(fill="both",expand=True)
        inside=tk.Frame(canvas,bg=BG)
        window=canvas.create_window(0,0,anchor="nw",window=inside)
        canvas.bind("<Configure>",lambda e:canvas.itemconfigure(window,width=e.width))
        inside.bind("<Configure>",lambda e:canvas.configure(scrollregion=canvas.bbox("all")))
        def bind_wheel(widget):
            widget.bind("<MouseWheel>",lambda e:canvas.yview_scroll(-1 if e.delta>0 else 1,"units"))
            if self.root.tk.call("tk","windowingsystem")=="x11":
                widget.bind("<Button-4>",lambda e:canvas.yview_scroll(-1,"units"))
                widget.bind("<Button-5>",lambda e:canvas.yview_scroll(1,"units"))
            for w in widget.winfo_children():bind_wheel(w)
        for f in all_items[start:start+PAGE]:
            fg,bg=COLORS[f.kind]
            card=tk.Frame(inside,bg=PAPER,highlightbackground=BORDER,highlightthickness=1,
                          padx=self.px(13),pady=self.px(11))
            card.pack(fill="x",padx=self.px(9),pady=(0,self.px(9)))
            top=tk.Frame(card,bg=PAPER)
            top.pack(fill="x")
            label(top,"  "+f.kind+("  ·  AI" if f.rule=="AI" else "")+"  ",fg,9,True,bg).pack(side="left",ipady=3)
            button(top,f"Line {f.line}",lambda item=f:self.jump(item),padx=3,pady=3).pack(side="right")
            self.wrapped(card,f.title,INK,11,True).pack(fill="x",pady=(self.px(7),self.px(4)))
            self.wrapped(card,f.detail,SLATE).pack(fill="x")
            if f.fix:
                snippet=tk.Frame(card,bg=MINT,padx=6,pady=4)
                snippet.pack(fill="x",pady=(self.px(10),0))
                button(snippet,"Copy",lambda s=f.fix:self.copy(s),pady=3,padx=5).pack(side="right")
                suggest=self.wrapped(snippet,f.fix,TEAL)
                suggest.configure(font=(MONO,10))
                suggest.pack(side="left",fill="x",expand=True)
        bind_wheel(canvas)

    def wrapped(self,parent,text,color=INK,size=10,bold=False):
        item=label(parent,text,color,size,bold,justify="left",wraplength=self.px(235))
        item.bind("<Configure>",lambda e:item.configure(wraplength=max(45,e.width-2)))
        return item

    def paginate(self,direction):
        self.page+=direction
        self.update_checks()

    def copy(self,text):
        self.root.clipboard_clear()
        self.root.clipboard_append(text)
        self.notify("Copied. Replace only the relevant code.")

    def jump(self,f):
        pos=f"{f.line}.0"
        self.code.mark_set("insert",pos)
        self.code.see(pos)
        self.code.focus_set()
        self.cursor()

    def reveal(self,f):
        self.page=sorted(self.items+self.ai_items,key=lambda a:a.line).index(f)//PAGE
        self.choose("Checks")
        self.jump(f)
        if self.popout:self.popout.lift()

    def library_panel(self):
        row=tk.Frame(self.content,bg=BG,padx=9,pady=9)
        row.pack(fill="x")
        button(row,"Refresh",lambda:self.reindex(True)).pack(side="right")
        entry=tk.Entry(row,textvariable=self.term,font=(SANS,11),width=10,fg=INK,bg=PAPER,insertbackground=INK,bd=1,relief="solid")
        entry.pack(side="left",fill="x",expand=True,ipady=5)
        self.matches=tk.Listbox(self.content,height=7,bd=0,bg=PAPER,fg=INK,font=(MONO,11),
                         exportselection=False,selectbackground=MINT,selectforeground=TEAL,highlightthickness=0)
        self.matches.pack(fill="x",padx=10)
        self.matches.bind("<<ListboxSelect>>",lambda e:self.describe())
        self.info=readonly(self.content,"",mono=True)
        self.search()

    def search(self):
        if self.tab!="Library":return
        self.matches.delete(0,"end")
        for term in self.db.search(self.term.get(),100):self.matches.insert("end",term)
        if self.matches.size():self.matches.selection_set(0)
        self.describe()

    def describe(self):
        index=self.matches.curselection()
        result="No matching command. Try a shorter name."
        if index:
            topic=self.matches.get(index[0])
            origin,ref,title,hint,options=self.db.describe(topic)
            result=topic+"  ·  "+origin+"\n\n"+title+"\n\n"+hint
            specs=self.db.option_specs(library.ABBR.get(topic,topic))
            if specs or options:result+="\n\nOptions include\n"+", ".join(specs or options)
            result+="\n\nCheck in Stata\nhelp "+ref+"\nwhich "+topic
        self.info.configure(state="normal")
        self.info.delete("1.0","end")
        self.info.insert("1.0",result)
        self.info.configure(state="disabled")

    def open_text(self,text,name,source=None):
        self.source=Path(source) if source else None
        self.file_stamp=None
        self.watch_error=False
        self.name=name
        self.code.configure(state="normal")
        self.code.delete("1.0","end")
        self.code.insert("1.0",text)
        self.code.edit_reset()
        self.code.edit_modified(False)
        self.code.mark_set("insert","1.0")
        self.code.see("1.0")
        self.code.xview_moveto(0)
        if self.source:
            self.code.configure(state="disabled")
            self.watch_label.configure(text="Read-only   ·   Following saved changes")
            self.notice.pack(side="top",fill="x",before=self.edit_area)
        else:self.notice.pack_forget()
        self.dirty=False
        self.changed()
        self.code.focus_set()

    def open_path(self,path):
        path=Path(path).absolute()
        stamp=path.stat()
        text=read_source(path)
        self.open_text(text,path.name,path)
        self.folder=path.parent
        self.file_stamp=(stamp.st_mtime_ns,stamp.st_size)

    def watch_disk(self):
        if self.closed:return
        if self.source and not self.paused:
            try:
                info=self.source.stat()
                if (info.st_mtime_ns,info.st_size)!=self.file_stamp or self.watch_error:
                    self.open_path(self.source)
            except (OSError,ValueError):
                self.watch_error=True
                self.watch_label.configure(text="Stale copy   ·   Cannot read file")
        self.root.after(1050,self.watch_disk)

    def discard_ok(self):
        return not self.dirty or messagebox.askyesno("Discard unsaved changes?",
            "This draft has unsaved changes. Discard them?",default="no",parent=self.root)

    def edit_copy(self):
        if self.source:self.open_text(self.text(),self.name+"  (copy)")

    def new(self):
        if self.discard_ok():self.open_text("","Untitled")

    def open_dialog(self):
        path=filedialog.askopenfilename(parent=self.root,title="Watch a saved file",initialdir=self.folder,
            filetypes=[("Stata do-files","*.do"),("Stata ado-files","*.ado")])
        if path and self.discard_ok():
            try:self.open_path(path)
            except (OSError,ValueError) as exc:messagebox.showerror("Cannot open",str(exc),parent=self.root)

    def save(self):
        path=filedialog.asksaveasfilename(parent=self.root,title="Save a new copy",initialdir=self.folder,
            defaultextension=".do",filetypes=[("Stata do-files","*.do"),("Stata ado-files","*.ado")])
        if not path:return
        try:save_copy(path,self.text())
        except FileExistsError:
            messagebox.showwarning("Choose a new filename","Save copy keeps existing files intact. Choose an unused filename.",parent=self.root)
            return
        except (OSError,ValueError) as exc:
            messagebox.showerror("Cannot save",str(exc),parent=self.root)
            return
        self.folder=Path(path).parent
        if not self.source:
            self.dirty=False
            self.name=Path(path).name
            self.filename.configure(text=self.name)
            self.root.title(self.name+"  -  DoAI")
        self.notify("Saved a new copy as "+Path(path).name)

    def public_due(self):
        if time.time()-float(self.db.remote.get("checked",0))>=7*86400:self.reindex(True)

    def reindex(self,public=False):
        if self.closed:return
        if not public:self.root.after(300000,self.reindex)
        if self.scanning:return
        self.scanning=True
        version,roots=self.db.version,list(self.db.roots)
        if public:self.notify("Checking public metadata. No do-file is sent.")
        def build():
            failed=False
            if public:
                try:library.refresh_ssc()
                except Exception:failed=True
            try:db=library.Library(roots,version)
            except Exception:db=None
            self.inbox.put(("db",db,failed))
        worker(build)

    def got_db(self,db,failed):
        self.scanning=False
        if db:
            self.db=db
            self.search()
            if not self.paused and not self.timer:self.timer=self.root.after(50,self.analyze)
        if failed or not db:self.notify("Refresh unavailable. The previous catalogue is still usable.")

    def command(self,req,first=False):
        try:self.handle(req)
        except Exception as exc:
            if isinstance(exc,ValueError):message=str(exc)
            elif isinstance(exc,OSError):message="Could not read the specified file."
            else:
                message="Portable DoAI could not complete that action ("+type(exc).__name__+")."
                self.on_exception(type(exc),exc,exc.__traceback__)
            if not Path(req["report"]).exists():reply(req,message,error=True)
            if first:self.root.after_idle(self.close)

    def handle(self,req):
        action=req["action"]
        path=Path(req["source"]) if req.get("source") else None
        running=not path or path==self.source
        if action=="status":report_status(req,self.db,running);return
        if action=="stop":
            if self.dirty:raise ValueError("Save a copy or close your unsaved portable draft before stopping DoAI.")
            reply(req,"Portable DoAI closed.")
            self.close()
            return
        if action=="check":
            if not path and self.watch_error:raise ValueError("Cannot read the watched file. The copy is stale.")
            report_check(req,self.db,self.text(),running)
            return
        if action=="demo" or (path and path!=self.source):
            if self.dirty:raise ValueError("Portable DoAI has unsaved edits. Save a copy or open a new draft first.")
            if action=="demo":
                self.open_text(read_source(req["example"]),"practice.do")
                self.code.mark_set("insert","9.end")
            else:self.open_path(path)
        if req.get("provider"):self.provider.set(req["provider"].capitalize())
        if (action=="float" and not self.popout) or (action=="dock" and self.popout):self.toggle_view()
        if action in ("library","refresh"):
            self.choose("Library")
            if action=="refresh":self.reindex(True)
        elif action=="history":self.history()
        elif action in ("predict","review"):
            self.choose("AI")
            self.root.after_idle(lambda:self.preview(action=="predict"))
        else:self.choose("Checks")
        self.root.deiconify()
        self.root.lift()
        if self.popout:self.popout.lift()
        reply(req,"DoAI  |  Portable editor  |  "+("Watching the saved file" if self.source else "Draft open"),running=True)

    def serve(self,pipe):
        def reader():
            pending=b""
            try:
                while True:
                    data=os.read(pipe.fileno(),8192)
                    if not data:break
                    pending+=data
                    while b"\n" in pending:
                        raw,pending=pending.split(b"\n",1)
                        self.inbox.put(("cmd",json.loads(raw)))
            except (OSError,ValueError):pass
            finally:self.inbox.put(("eof",))
        worker(reader)

    def tick(self):
        while not self.closed:
            try:event,*data=self.inbox.get_nowait()
            except queue.Empty:break
            try:
                if event=="cmd":self.command(*data)
                elif event=="db":self.got_db(*data)
                elif event=="checks":self.receive_checks(*data)
                elif event=="ai":self.got_ai(*data)
                elif event=="eof":
                    if not self.dirty and not self.busy:self.close()
                    else:self.notify("Stata disconnected. Save any changes before closing this draft.")
            except Exception as exc:
                self.on_exception(type(exc),exc,None)
        if not self.closed:self.root.after(65,self.tick)

    def ask_close(self):
        if self.discard_ok():self.close()

    def close(self):
        if self.closed:return
        self.closed=True
        self.cancel.set()
        # This Tk interpreter belongs exclusively to the companion window.
        # Cancel its timers before their Tcl callback commands are destroyed.
        for name in self.root.tk.call("after","info"):
            try:self.root.after_cancel(name)
            except tk.TclError:pass
        self.root.destroy()

    def ai_panel(self):
        controls=tk.Frame(self.content,bg=PAPER,padx=self.px(12),pady=self.px(11))
        controls.pack(fill="x",pady=(1,1))
        row=tk.Frame(controls,bg=PAPER)
        row.pack(fill="x")
        chooser=ttk.Combobox(row,width=8,textvariable=self.provider,values=("Codex","Claude"),state="readonly")
        chooser.pack(side="left")
        label(row,"  CLI default",SLATE,9).pack(side="left")
        button(row,"History",self.history).pack(side="right")
        label(controls,"Question (optional)",SLATE,9).pack(anchor="w",pady=(12,4))
        tk.Entry(controls,textvariable=self.question,fg=INK,bg=BG,font=(SANS,10),bd=1,relief="solid",insertbackground=INK).pack(fill="x",ipady=5)
        actions=tk.Frame(controls,bg=PAPER)
        actions.pack(fill="x",pady=(self.px(8),0))
        if self.busy:
            button(actions,"Cancel request",self.cancel.set).pack(side="left")
        else:
            button(actions,"Preview review",lambda:self.preview(False),True).pack(side="left")
            button(actions,"Predict",lambda:self.preview(True)).pack(side="right")
        self.wrapped(controls,"Select code for a smaller review. Without a selection the provider receives the whole file if you send.",SLATE,9).pack(fill="x",pady=(self.px(8),0))
        self.answer=readonly(self.content,self.ai_output)

    def write_answer(self):
        self.answer.configure(state="normal")
        self.answer.delete("1.0","end")
        self.answer.insert("1.0",self.ai_output)
        self.answer.configure(state="disabled")

    def preview(self,predict):
        if self.busy:return
        if self.paused or self.watch_error:
            self.notify("Resume checks on a current document before previewing AI.")
            return
        try:
            request=ai.prepare(self.document(),self.provider.get(),ai.DEFAULT,self.db,self.question.get(),predict)
        except ai.Refusal as exc:
            self.ai_output=str(exc)
            self.choose("AI")
            return
        generation=self.generation
        top=tk.Toplevel(self.root,bg=PAPER)
        top.title("Preview  -  DoAI")
        top.geometry(f"{min(self.width,self.px(760))}x{min(self.height,self.px(595))}")
        heading=tk.Frame(top,bg=BG,padx=14,pady=13)
        heading.pack(fill="x")
        label(heading,request.provider+"   ·   Default model   ·   "+request.scope,INK,11,True).pack(fill="x")
        self.wrapped(heading,"This prompt will be sent online. Remove confidential data and credentials first. Your plan limits and charges apply. DoAI keeps an encrypted local copy of the request and reply.",SLATE).pack(fill="x",pady=(6,0))
        actions=tk.Frame(top,bg=BG,padx=12,pady=10)
        actions.pack(side="bottom",fill="x")
        readonly(top,request.prompt,mono=True)
        def submit():
            top.destroy()
            if self.closed:return
            if (self.generation!=generation or self.document()!=request.doc or
                    self.provider.get()!=request.provider or self.paused or self.watch_error or self.busy):
                self.notify("The draft or request changed. Preview it again.")
                return
            self.busy=True
            self.cancel=threading.Event()
            event=self.cancel
            self.ai_output="Waiting for "+request.provider+"…"
            self.choose("AI")
            def ask():
                try:answer=ai.review(request,event)
                except ai.Refusal as exc:answer=str(exc)
                except Exception:answer="Review could not finish. Check the CLI and encrypted history."
                self.inbox.put(("ai",generation,request,answer))
            worker(ask)
        button(actions,"Send to "+request.provider,submit,True).pack(side="right")
        cancel=button(actions,"Cancel",top.destroy)
        cancel.pack(side="right",padx=6)
        top.bind("<Escape>",lambda e:top.destroy())
        top.transient(self.root)
        top.grab_set()
        cancel.focus_set()

    def got_ai(self,generation,request,answer):
        self.busy=False
        if self.cancel.is_set():
            self.ai_output="Cancelled. A sent request may still count toward usage."
        elif generation!=self.generation or self.paused or self.watch_error:
            self.ai_output="The code changed. Older results were not applied."
        elif isinstance(answer,str):self.ai_output=answer
        else:
            self.ai_items=answer["items"]
            self.ai_output=answer["provider"]+"   ·   "+answer["model"]+"\n\n"+answer["summary"]
            if self.ai_items:self.ai_output+="\n\nSee Checks for the line-by-line review."
            suffix=answer.get("completion","")
            if suffix and self.document()==request.doc:self.set_suggestion(suffix,request.doc)
            self.index_findings()
        if self.tab=="AI":self.choose("AI")

    def history(self):
        top=tk.Toplevel(self.root,bg=BG)
        top.title("DoAI  -  Encrypted review history")
        top.geometry(f"{min(self.width,self.px(745))}x{min(self.height,self.px(560))}")
        label(top,"Recent reviews on this account",INK,12,True).pack(anchor="w",padx=12,pady=9)
        paths=sorted(ai.REVIEWS.glob("*/*"+ai.SUFFIX),key=lambda p:p.name,reverse=True)[:100]
        listing=tk.Listbox(top,fg=INK,bg=PAPER,font=(MONO,10),height=5,bd=0,exportselection=False)
        listing.pack(fill="x",padx=12,pady=(0,7))
        for path in paths:listing.insert("end",path.name.split(".")[0])
        view=readonly(top,"Choose a review to decrypt." if paths else "No local reviews yet.",mono=True)
        def load(event):
            index=listing.curselection()
            if not index:return
            try:body=json.dumps(ai.load_report(paths[index[0]]),indent=2,ensure_ascii=False)
            except Exception:body="Cannot decrypt this review with the current account."
            view.configure(state="normal")
            view.delete("1.0","end")
            view.insert("1.0",body)
            view.configure(state="disabled")
        listing.bind("<<ListboxSelect>>",load)
        top.bind("<Escape>",lambda e:top.destroy())
