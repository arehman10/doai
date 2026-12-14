"""Native Windows/Tk presentation. Review output is always inert text."""
import tkinter as tk
from tkinter import ttk, messagebox
from datetime import datetime
import ctypes as c
from pathlib import Path
import json

import doai_editor as editor
import doai_review as ai

INK="#152F3C"
MUTED="#536A74"
TEAL="#006F65"
MINT="#E4F4EF"
BLUE="#295972"
BG="#F2F6F7"
EDGE="#D8E3E6"
WHITE="#FFFFFF"
ROSE="#AC352B"
ORANGE="#974E03"
SCALE=1.0


def px(n):
    return round(n*SCALE)


def setup():
    global SCALE
    try:c.windll.user32.SetProcessDPIAware()
    except Exception:pass
    r=tk.Tk()
    r.withdraw()
    SCALE=max(1.,r.winfo_fpixels("1i")/96.)
    r.option_add("*Font",font(13))
    r.configure(bg=WHITE)
    r.option_add("*TCombobox*Listbox.font",font(13))
    r.option_add("*TCombobox*Listbox.background",WHITE)
    r.option_add("*TCombobox*Listbox.selectBackground",TEAL)
    style=ttk.Style(r)
    try:style.theme_use("clam")
    except tk.TclError:pass
    style.configure("TCombobox",padding=(px(6),px(5)),arrowsize=px(12),bordercolor=EDGE,
                    lightcolor=WHITE,darkcolor=WHITE,foreground=INK,fieldbackground=WHITE,background=WHITE)
    style.map("TCombobox",fieldbackground=[("readonly",WHITE)],selectbackground=[("readonly",WHITE)],
              selectforeground=[("readonly",INK)],bordercolor=[("focus",TEAL)])
    style.configure("Vertical.TScrollbar",troughcolor=BG,background="#BCCED2",arrowcolor=MUTED,
                    arrowsize=px(10),gripcount=0,bordercolor=BG,lightcolor=BG,darkcolor=BG)
    # Small vector-like window icon, drawn locally without external assets.
    icon=tk.PhotoImage(width=32,height=32)
    icon.put(TEAL,to=(1,1,31,31))
    for i in range(13):
        x=6+min(i,12-i);icon.put(WHITE,to=(x,i+9,x+3,i+10))
    icon.put(WHITE,to=(16,20,25,23))
    r.iconphoto(True,icon)
    r.icon=icon
    return r


def font(size=13,bold=False,mono=False):
    return ("Consolas" if mono else "Segoe UI",-max(px(size),9),"bold" if bold else "normal")


def frame(p,bg=None,**kw):
    return tk.Frame(p,bg=bg or p["background"],bd=0,**kw)


def label(p,text="",size=13,color=INK,bold=False,mono=False,bg=None,**kw):
    return tk.Label(p,text=text,font=font(size,bold,mono),fg=color,bg=bg or p["background"],
                    anchor="w",justify="left",bd=0,padx=0,pady=0,**kw)


def paragraph(p,text,size=13,color=MUTED,bold=False,mono=False,pady=0):
    widget=label(p,text,size,color,bold,mono,wraplength=px(310))
    widget.pack(fill="x",pady=pady)
    widget.bind("<Configure>",lambda e:widget.configure(wraplength=max(30,e.width-px(2))))
    return widget


def button(p,text,fn,primary=False,flat=False,size=13,padx=10,pady=6):
    bg=TEAL if primary else (p["background"] if flat else "#EAF1F2")
    fg=WHITE if primary else TEAL
    hover="#00584F" if primary else "#D5ECE8"
    b=tk.Button(p,text=text,font=font(size,True),bg=bg,fg=fg,bd=0,relief="flat",overrelief="flat",
                activebackground=hover,activeforeground=fg,disabledforeground=("#AED7D1" if primary else "#93A5AC"),
                highlightthickness=0,padx=px(padx),pady=px(pady),cursor="hand2",command=fn)
    b.bind("<Enter>",lambda e:b.config(bg=hover) if b["state"]!="disabled" else None)
    b.bind("<Leave>",lambda e:b.config(bg=bg))
    return b


def toggle(p,text,v,fn):
    return tk.Checkbutton(p,text=text,command=fn,variable=v,font=font(12),fg=INK,activeforeground=TEAL,
                          bg=p["background"],selectcolor=WHITE,activebackground=p["background"],
                          padx=px(3),pady=0,bd=0,highlightthickness=0,anchor="w",cursor="hand2")


def combo(p,v,choices,width,callback=None):
    w=ttk.Combobox(p,textvariable=v,values=choices,state="readonly",width=width,font=font(13))
    if callback:w.bind("<<ComboboxSelected>>",lambda event:callback())
    w.bind("<MouseWheel>",lambda e:"break")
    return w


def card(parent):
    border=frame(parent,WHITE,highlightthickness=1,highlightbackground=EDGE)
    border.pack(fill="x",pady=(0,px(10)))
    content=frame(border)
    content.pack(fill="both",expand=True,padx=px(14),pady=px(12))
    return content


class Scroller:
    def __init__(self,parent,compact=False):
        pane=self.pane=frame(parent,BG)
        pane.pack(fill="both",expand=True)
        self.canvas=tk.Canvas(pane,highlightthickness=0,bg=BG,bd=0,width=50,height=50)
        self.bar=ttk.Scrollbar(pane,orient="vertical",command=self.canvas.yview)
        self.canvas.configure(yscrollcommand=self.bar.set,yscrollincrement=px(14))
        self.bar.pack(side="right",fill="y")
        self.canvas.pack(side="left",fill="both",expand=True)
        outer=frame(self.canvas,BG)
        self.body=frame(outer)
        self.body.pack(fill="both",expand=True,padx=(px(8 if compact else 15),px(5 if compact else 6)),pady=px(7 if compact else 12))
        self.container=self.canvas.create_window(0,0,anchor="nw",window=outer)
        self.canvas.bind("<Configure>",lambda e:self.canvas.itemconfigure(self.container,width=e.width))
        outer.bind("<Configure>",lambda e:self.canvas.configure(scrollregion=self.canvas.bbox("all")))
        self.owner=parent.winfo_toplevel()
        self.binding=self.owner.bind("<MouseWheel>",self.wheel,add="+")
    def dispose(self):
        if self.binding:
            self.owner.unbind("<MouseWheel>",self.binding)
            self.binding=None
    def wheel(self,event):
        if not str(event.widget).startswith(str(self.canvas)):return
        box=self.canvas.bbox("all")
        if box and box[3]>self.canvas.winfo_height():
            self.canvas.yview_scroll(-int(event.delta/120)*3,"units")
    def reset(self):
        for child in self.body.winfo_children():child.destroy()
        self.canvas.yview_moveto(0)


def _dialog(parent,title,width,height):
    w=tk.Toplevel(parent)
    w.withdraw()
    w.configure(bg=WHITE)
    if parent.winfo_viewable():w.transient(parent)
    w.title("DoAI   ·   "+title)
    sw,sh=parent.winfo_screenwidth(),parent.winfo_screenheight()
    dw=min(px(width),sw-px(40));dh=min(px(height),sh-px(90))
    w.geometry(f"{dw}x{dh}+{(sw-dw)//2}+{max(0,(sh-dh)//2-px(15))}")
    w.minsize(min(px(355),dw),min(px(400),dh))
    base=frame(w)
    base.pack(fill="both",expand=True,padx=px(22),pady=px(20))
    w.bind("<Escape>",lambda e:w.destroy())
    return w,base


def _reader(p,wrap="word"):
    box=frame(p,BG,highlightthickness=1,highlightbackground=EDGE)
    box.pack(fill="both",expand=True,pady=px(14))
    v=ttk.Scrollbar(box,orient="vertical")
    v.pack(side="right",fill="y")
    code=tk.Text(box,width=1,height=1,bd=0,bg=BG,fg=INK,font=font(13,False,True),
                 wrap=wrap,padx=px(12),pady=px(12),highlightthickness=0,yscrollcommand=v.set)
    v.configure(command=code.yview)
    if wrap=="none":
        h=ttk.Scrollbar(box,orient="horizontal",command=code.xview)
        code.configure(xscrollcommand=h.set);h.pack(side="bottom",fill="x")
    code.pack(fill="both",expand=True)
    return code


def _wait(d,focus=None):
    d.deiconify()
    d.lift()
    d.grab_set()
    # User-invoked dialogs have their own top-level window. Keyboard focus
    # must stay here when the originating control is docked in Stata.
    (focus or d).focus_force()
    d.wait_window()


def preview(parent,request,automatic):
    who=request.provider
    d,base=_dialog(parent,"Confirm "+who+" review",680,680)
    paragraph(base,"Enable Auto AI for this tab?" if automatic else "Send this code to "+who+"?",21,INK,True)
    paragraph(base,f"{who}   /   {request.model}   ·   {request.doc.name}   ·   {request.scope}",14,TEAL,True,pady=(px(5),px(10)))
    note=("Send the whole tab, including comments and strings, after 12 seconds of idle time. Only changed versions follow. "
          "At most one automatic request a minute, up to 10. Switching tabs or pausing ends automatic review."
          if automatic else "Check for sensitive data, private paths and credentials. The selected scope, question and relevant command hints will go to the provider.")
    paragraph(base,note,14)
    paragraph(base,"Uses your signed-in plan. Limits and extra usage settings apply. Requests and replies are encrypted in local History.",12,MUTED,pady=(px(8),0))
    ok=[]
    row=frame(base);row.pack(side="bottom",fill="x")
    def send():
        ok.append(True);d.destroy()
    button(row,"Enable for this tab" if automatic else "Send to "+who,send,True).pack(side="right")
    button(row,"Cancel",d.destroy,flat=True).pack(side="right",padx=px(8))
    show=tk.BooleanVar(d,False)
    code=_reader(base)
    def render():
        code.config(state="normal");code.delete("1.0","end")
        code.insert("1.0",request.prompt if show.get() else
                    (("Question\n"+request.question+"\n\n") if request.question else "")+request.code)
        code.config(state="disabled")
    render()
    toggle(row,"Full prompt",show,render).pack(side="left")
    _wait(d)
    return bool(ok)


def history(parent=None):
    root=parent if parent else setup()
    d,base=_dialog(root,"Review history",800,660)
    paragraph(base,"Review history",22,INK,True)
    paragraph(base,"Encrypted for your Windows account. Local checks and quick predictions are not recorded.",13,pady=(px(3),px(11)))
    files=sorted(ai.REVIEWS.glob("*/*.json.dpapi"),key=lambda p:p.name,reverse=True)
    choices=[p.name.split(".")[0]+"  UTC" for p in files]
    choice=tk.StringVar(d,choices[0] if files else "No reviews yet")
    pick=combo(base,choice,choices,50);pick.pack(fill="x")
    row=frame(base);row.pack(side="bottom",fill="x")
    button(row,"Close",d.destroy).pack(side="right")
    paragraph(row,str(ai.REVIEWS),12)
    view=_reader(base)
    def render(event=None):
        text="No AI reviews yet. Request one from the panel to create the first entry."
        if files:
            try:
                path=files[pick.current()]
                r=ai.load_report(path)
                answer=r.get("response") or "No response captured."
                text=(f"{r['provider']}  ·  {r.get('model',r['requested_model'])}  ·  {r['state']}\n"
                      f"{r['document']}  ·  {r['scope']}\n{r['time']}\n\nREPLY\n\n{answer}\n\nREQUEST\n\n"
                      f"{r['request']}\n\n{path}")
            except (ValueError,KeyError,OSError,IndexError):
                text="This record cannot be opened by this Windows account."
        view.config(state="normal");view.delete("1.0","end");view.insert("1.0",text);view.config(state="disabled")
    pick.bind("<<ComboboxSelected>>",render)
    render();_wait(d)
    if not parent:root.destroy()


def place_tip(pos,width,height):
    """Use only the empty space after the caret and never cover adjoining lines."""
    end,top,line_height,right=pos
    x=end+px(7)
    if x<0 or top<0 or width+px(22)>right-x or line_height<px(12) or height>line_height+px(3):
        return None
    h=min(height,line_height)
    return x,top+(line_height-h)//2,width,h


class Suggestion:
    def __init__(self,root,accept):
        self.win=tk.Toplevel(root);self.win.withdraw()
        self.win.overrideredirect(True)
        self.win.attributes("-topmost",True)
        self.win.configure(bg="#123D41")
        self.code=label(self.win,"",13,"#F2FFFA",mono=True,cursor="hand2")
        self.code.pack(side="left",padx=(px(7),px(8)))
        self.action=label(self.win,"Insert",11,"#9AE7D4",True,cursor="hand2")
        self.action.pack(side="left",padx=(px(3),px(8)))
        for el in (self.code,self.action):
            el.bind("<Button-1>",lambda e:accept())
        self.win.bind("<Button-3>",self.dismiss)
        self.current=self.dismissed=self.context=None
    def dismiss(self,event):
        self.dismissed=self.context
        self.hide()
    def reset(self):
        self.dismissed=self.context=None
        self.hide()
    def hide(self):
        if self.current is not None:
            self.win.withdraw()
            self.current=None
    def show(self,doc,suffix):
        self.context=(doc.key,doc.position,suffix)
        if self.dismissed==self.context:
            self.hide();return
        pos=editor.tip_position(doc)
        if not pos:
            self.hide();return
        if self.current==(pos,suffix):return
        self.code.configure(text=suffix)
        self.win.update_idletasks()
        rect=place_tip(pos,self.win.winfo_reqwidth(),self.win.winfo_reqheight())
        if not rect:
            self.hide();return
        self.current=(pos,suffix)
        x,y,width,height=rect
        self.win.geometry(f"{width}x{height}+{x}+{y}")
        self.win.deiconify()
