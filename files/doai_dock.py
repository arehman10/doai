"""Windows bridge for the Stata Do-file Editor.

Only DoAI-owned widgets become children. Stata keeps its existing parent,
bookmark/fold controls and edit buffer. No DLL loading or subclassing.
"""
from __future__ import annotations
from ctypes import wintypes as w
import ctypes as c
from dataclasses import dataclass
from bisect import bisect_left
import os
import time
import tkinter as tk
import tkinter.font as tkfont
import doai_editor as ed
import doai_marks as marks
from doai_views import px

p=ed.ptr
u=ed.user
I=c.c_int
parent=ed.api(u,"GetParent",p,p)
is_window=ed.api(u,"IsWindow",w.BOOL,p)
get_style=ed.api(u,"GetWindowLongPtrW",ed.signed,p,I)
set_style=ed.api(u,"SetWindowLongPtrW",ed.signed,p,I,ed.signed)
set_parent=ed.api(u,"SetParent",p,p,p)
get_window=ed.api(u,"GetWindow",p,p,ed.uint)
redraw=ed.api(u,"RedrawWindow",w.BOOL,p,p,p,ed.uint)
class MonitorInfo(c.Structure):
    _fields_=[("size",w.DWORD),("monitor",w.RECT),("work",w.RECT),("flags",w.DWORD)]

monitor_from=ed.api(u,"MonitorFromWindow",p,p,w.DWORD)
monitor_info=ed.api(u,"GetMonitorInfoW",w.BOOL,p,c.POINTER(MonitorInfo))
move=ed.api(u,"SetWindowPos",w.BOOL,p,p,I,I,I,I,ed.uint)
client=ed.api(u,"GetClientRect",w.BOOL,p,c.POINTER(w.RECT))
to_client=ed.api(u,"ScreenToClient",w.BOOL,p,c.POINTER(w.POINT))
context=ed.api(u,"GetWindowDpiAwarenessContext",p,p)
awareness=ed.api(u,"GetAwarenessFromDpiAwarenessContext",I,p)
SWP_NOACTIVATE=0x10
SWP_NOZORDER=4
FRAME=0x20
SHOW=0x40
HIDE=0x80
WS_DISABLED=0x08000000
WS_EX_NOACTIVATE=0x08000000
WS_EX_TRANSPARENT=0x20
WS_CLIPCHILDREN=0x02000000
WS_CLIPSIBLINGS=0x04000000
GW_HWNDPREV=3
RDW_INVALIDATE_CHILDREN=0x0001|0x0080


def area(hwnd):
    r=w.RECT()
    if not client(hwnd,c.byref(r)):return 0,0
    return r.right,r.bottom


def origin(hwnd,ancestor):
    pt=w.POINT(0,0)
    if not ed._screen(hwnd,c.byref(pt)) or not to_client(ancestor,c.byref(pt)):
        raise ed.Unavailable(ed.BUSY)
    return pt.x,pt.y


def relative(hwnd,ancestor):
    left,top,right,bottom=ed.bounds(hwnd)
    pt=w.POINT(left,top)
    if not to_client(ancestor,c.byref(pt)):raise ed.Unavailable(ed.BUSY)
    return pt.x,pt.y,right-left,bottom-top


def same(a,b,tolerance=2):
    return all(abs(x-y)<=tolerance for x,y in zip(a,b))


def work_area(hwnd):
    m=MonitorInfo()
    m.size=c.sizeof(m)
    if not monitor_info(monitor_from(hwnd,2),c.byref(m)):return None
    return m.work.left,m.work.top,m.work.right,m.work.bottom


def float_position(window,editor,work,switch=False):
    """Choose free space beside the code, respecting signed monitor coordinates."""
    x,y,r,b=window
    left,top,right,bottom=work
    width=r-x;height=b-y
    if width<1 or height<1:return None
    gap=px(7)
    min_x=left+gap
    max_x=max(min_x,right-width-gap)
    if switch:
        desired=min_x if x+r>=left+right else max_x
    else:
        a,t,z,e=editor
        if z<=a or e<=t or r<=a or x>=z or b<=t or y>=e:return None
        if right-z>=width+2*gap:desired=z+gap
        elif a-left>=width+2*gap:desired=a-width-gap
        elif a-left>right-z:desired=min_x
        else:desired=max_x
    return min(max_x,max(desired,min_x)),max(top,min(y,bottom-height))


def layout(width,height,mode,collapsed=False):
    """Return (placement, code rect, pane rect), all in client pixels."""
    if width<px(455) or height<px(270):return None
    if collapsed:
        size=px(40)
        return "strip",(0,0,width,height-size),(0,height-size,width,size)
    side=mode=="side" or (mode=="auto" and width>=px(890))
    if side and width>=px(610) and height>=px(440):
        size=min(px(397),max(px(305),int(width*.35)))
        return "side",(0,0,width-size,height),(width-size,0,size,height)
    minimum=px(221 if width<px(570) else 185)
    size=min(px(285),max(minimum,int(height*.365)),height-px(118))
    if size<minimum:return None
    return "bottom",(0,0,width,height-size),(0,height-size,width,size)


@dataclass(frozen=True)
class Target:
    root:int
    ctrl:int
    view:int
    owner:int

    def valid(self):
        return (self.owner and self.root and self.ctrl and self.view and
                ed.pid(self.root)==self.owner and ed.pid(self.ctrl)==self.owner and
                parent(self.ctrl)==self.view and ed._cls(self.ctrl)=="Scintilla" and
                ed._cls(self.view).startswith("AfxFrameOrView") and ed.pid(self.view)==self.owner and
                parent(parent(parent(self.view)))==self.root)

    @classmethod
    def get(cls,owner,doc):
        if not doc or not doc.live or ed.pid(doc.editor)!=owner:return None
        obj=cls(doc.root,doc.editor,parent(doc.editor),owner)
        if not obj.valid():return None
        mdi=parent(parent(obj.view))
        if ed._cls(mdi)!="MDIClient" or parent(mdi)!=doc.root:return None
        return obj


class Child:
    """A disposable Tk wrapper. Never reparent Stata or create any remote threads."""
    def __init__(self,root,title,bg,passive=False):
        win=self.win=tk.Toplevel(root,bg=bg)
        win.withdraw()
        win.title(title)
        win.overrideredirect(True)
        win.geometry("1x1+0+0")
        win.update_idletasks()
        self.h=parent(win.winfo_id())
        self.where=None;self.visible=False;self.attached=0
        self.style=get_style(self.h,-16);self.ex=get_style(self.h,-20)
        self.passive=passive

    def valid(self):
        return bool(self.h and is_window(self.h) and ed.pid(self.h)==os.getpid())

    def attach(self,hwnd):
        if not self.valid() or not is_window(hwnd) or awareness(context(hwnd))!=awareness(context(self.h)):
            raise ed.Unavailable("The editor and panel have different display scaling modes.")
        if self.attached==hwnd and parent(self.h)==hwnd:return
        self.hide()
        # WS_CHILD, WS_CLIPSIBLINGS, WS_CLIPCHILDREN. Remove top-level frame bits.
        style=(self.style & ~0x90cf0000)|0x46000000
        ex=(self.ex & ~0x40000)|0x80
        if self.passive:
            # A disabled child leaves input to the underlying editor. Making it
            # paint-transparent would let Scintilla erase it during a redraw.
            style|=WS_DISABLED
            ex=(ex|WS_EX_NOACTIVATE)&~WS_EX_TRANSPARENT
        set_style(self.h,-16,style)
        set_style(self.h,-20,ex)
        set_parent(self.h,hwnd)
        if parent(self.h)!=hwnd:raise ed.Unavailable("Windows did not attach the panel.")
        self.attached=hwnd
        self.where=None

    def matches(self,hwnd,rect):
        return bool(rect and self.visible and self.valid() and self.attached==hwnd
                    and parent(self.h)==hwnd and ed._visible(self.h)
                    and same(relative(self.h,hwnd),rect,0))

    def place(self,rect,force=False):
        if not self.valid() or parent(self.h)!=self.attached:raise ed.Unavailable(ed.BUSY)
        if not force and self.where==rect and self.matches(self.attached,rect):return
        if self.win.state()=="withdrawn":
            self.win.deiconify()
        if not move(self.h,0,*rect,SWP_NOACTIVATE|SHOW|(FRAME if self.where is None else 0)):
            raise ed.Unavailable(ed.BUSY)
        self.where=rect;self.visible=True
        if self.passive:redraw(self.h,None,None,RDW_INVALIDATE_CHILDREN)

    def hide(self):
        if self.visible and self.valid():
            move(self.h,0,0,0,0,0,SWP_NOACTIVATE|SWP_NOZORDER|HIDE|3)
        self.visible=False

    def destroy(self):
        try:
            if self.valid():
                try:self.win.withdraw()
                except tk.TclError:pass
                if self.attached:
                    set_parent(self.h,0)
                    set_style(self.h,-16,self.style);set_style(self.h,-20,self.ex)
            if self.win.winfo_exists():self.win.destroy()
        except tk.TclError:pass
        self.h=self.attached=0


class Host:
    """Keep the Stata control and DoAI as adjacent, non-overlapping rectangles."""
    def __init__(self,root):
        self.root=root;self.target=None;self.child=None;self.surface=None
        self.rect=self.kind=None
        self.collapsed=False

    @property
    def active(self):
        return bool(self.child and self.child.valid() and self.child.visible and self.target)

    def restore(self):
        target=self.target
        if self.child:self.child.hide()
        if self.rect and target and target.valid():
            try:
                w0,h0=area(target.view)
                now=relative(target.ctrl,target.view)
                if w0 and h0 and same(now,self.rect):
                    move(target.ctrl,0,0,0,w0,h0,SWP_NOACTIVATE|SWP_NOZORDER)
            except ed.Unavailable:pass
        self.target=None;self.rect=None;self.kind=None

    def release(self):
        self.restore()
        if self.child:self.child.destroy()
        self.child=self.surface=None

    def update(self,owner,doc,mode,render):
        if mode=="float":self.release();return False
        target=Target.get(owner,doc)
        if not target:
            self.release();return False
        if self.target!=target:
            self.restore()
            self.target=target
        if not self.child or not self.child.valid():
            if self.child:self.child.destroy()
            self.child=Child(self.root,"DoAI · Editor panel","#F4F8F9")
            self.surface=render(self.child.win)
        self.child.attach(target.root)
        return self.position(mode)

    def position(self,mode):
        t=self.target
        if not t or not t.valid() or not self.child or not self.child.valid():return False
        if ed._minimized(t.root) or not ed._visible(t.ctrl):
            self.child.hide();return False
        w0,h0=area(t.view)
        view=layout(w0,h0,mode,self.collapsed)
        if not view:
            self.restore();return False
        kind,code,bar=view
        pos=relative(t.ctrl,t.view)
        # Refuse to take space in a split or unrecognized view.
        if not same(pos,(0,0,w0,h0)) and not (self.rect and same(pos,self.rect)) and not same(pos,code):
            self.restore();return False
        x,y=origin(t.view,t.root)
        rw,rh=area(t.root)
        if x<0 or y<0 or x+w0>rw+3 or y+h0>rh+3:
            self.restore();return False
        if not same(pos,code,0):
            if not move(t.ctrl,0,*code,SWP_NOACTIVATE|SWP_NOZORDER):return False
        self.rect=code
        rect=(x+bar[0],y+bar[1],bar[2],bar[3])
        self.child.place(rect)
        if kind!=self.kind or self.surface.size!=bar[2:]:
            self.kind=kind
            self.surface.arrange(kind,*bar[2:])
        return True


def label_rect(x,y,line_height,width,height,needed):
    """No text overlaps. Drop a badge if even the short label cannot fit."""
    x+=px(14)
    if y<0 or y+line_height>height or x<px(35) or x+needed>width-px(10) or line_height<px(11):
        return None
    return x,y,needed,line_height


def in_front_of(mdi,labels):
    """Return the label HWNDs that Windows has left above the MDI client."""
    found=set()
    current=mdi
    # Only siblings of the MDI client in this editor can be returned.
    for _ in range(len(labels)+32):
        if len(found)==len(labels):break
        current=get_window(current,GW_HWNDPREV)
        if not current:break
        if current in labels:found.add(current)
    return found


def visible_marks(items,send,first,rows,lo,hi,unfolded):
    """One mark per row. Crossing a huge fold must cost at most a screen of reads."""
    start=bisect_left(items,lo,key=lambda m:m.line)
    stop=bisect_left(items,hi+1,lo=start,key=lambda m:m.line)
    if not unfolded and stop-start>rows:
        visible={send(2221,n)+1 for n in range(first,first+rows)}
        for line in sorted(visible):
            i=bisect_left(items,line,lo=start,hi=stop,key=lambda m:m.line)
            if i<stop and items[i].line==line:yield items[i]
        return
    last=0
    for i in range(start,stop):
        m=items[i]
        if m.line==last:continue
        last=m.line
        if not unfolded and not send(2228,m.line-1):continue
        yield m


class Inline:
    """Opaque, non-interactive children of the editor frame, above its MDI client.

    A direct child of Scintilla can be erased when it paints a caret, selection
    or inactive editor. Use the frame's existing clipping, without modifying
    Stata window styles. All positions remain relative to the code viewport.
    """
    MAX_LABELS=64

    def __init__(self,root):
        self.root=root
        self.pool=[]
        self.signature=None
        self.count=0
        self.recheck=0
        self.probe=0
        self.focus=None
        self.fonts={}

    def hide(self):
        for badge in self.pool:badge.hide()
        self.signature=None
        self.count=0
        self.focus=None

    def close(self):
        for badge in self.pool:badge.destroy()
        self.pool=[]
        self.hide()
        self.fonts.clear()

    def hold(self,doc,ink):
        """A transient message timeout is not proof that a label disappeared."""
        try:
            if (doc and self.signature and self.signature[:3]==(doc.root,doc.editor,ink.key)
                and ink.valid() and ed._visible(doc.editor) and not ed._minimized(doc.root)
                and ed._name(doc.root)==doc.name and self.signature[3:7]==
                (*origin(doc.editor,doc.root),*area(doc.editor))):
                return
        except ed.Unavailable:pass
        self.hide()

    def current(self,root,mdi):
        visible=self.pool[:self.count]
        if any(not b.matches(root,b.where) or not b.text.winfo_exists() for b in visible):
            return False
        return len(in_front_of(mdi,{b.h for b in visible}))==self.count

    def on_line(self,line):
        return any(b.visible and b.line==line for b in self.pool[:self.count])

    def metrics(self,height):
        # Keep glyphs wholly inside the code row when the user zooms out.
        size=min(px(11),int(height*.8))
        while size>=9:
            if size not in self.fonts:
                f=tkfont.Font(root=self.root,family="Segoe UI",size=-size,weight="bold")
                self.fonts[size]=(f,f.metrics("linespace"))
            f,linespace=self.fonts[size]
            if linespace<=height:return f
            size-=1
        return None

    def obtain(self,index,root):
        if index<len(self.pool):
            b=self.pool[index]
            if b.valid() and b.text.winfo_exists():
                b.attach(root)
                return b
            b.destroy()
        b=Child(self.root,"DoAI · Diagnostic","#ffffff",True)
        try:
            b.text=tk.Label(b.win,padx=px(5),pady=0,borderwidth=0,highlightthickness=0,
                            anchor="w",takefocus=False)
            b.text.pack(fill="both",expand=True)
            b.content=None
            b.attach(root)
        except Exception:
            b.destroy()
            raise
        if index==len(self.pool):self.pool.append(b)
        else:self.pool[index]=b
        return b

    def refresh(self,doc,ink):
        if not doc or not doc.live or not ink.marks or not ink.valid() or ink.h!=doc.editor:
            self.hide();return
        h,root=doc.editor,doc.root
        target=Target.get(ink.owner,doc)
        if not target or not ed._visible(h) or ed._minimized(root):
            self.hide();return
        mdi=parent(parent(target.view))
        x0,y0=origin(h,root)
        cw,ch=area(h)
        rw,rh=area(root)
        if cw<=0 or ch<=0 or x0<0 or y0<0 or x0+cw>rw+3 or y0+ch>rh+3:
            self.hide();return
        send=lambda *args:ed._msg(h,*args)
        first=send(2152)
        height=send(2279)
        if not px(11)<=height<=px(80):
            self.hide();return
        rows=ch//height+2
        unfolded=send(2236)
        wrap=send(2269)
        lo=send(2221,first)+1 if wrap or not unfolded else first+1
        hi=send(2221,first+rows)+1 if wrap or not unfolded else lo+rows
        if hi<lo or hi>10000000:hi=ink.marks[-1].line
        signature=(root,h,ink.key,x0,y0,cw,ch,first,send(2398),height,wrap,unfolded,lo,hi,send(2121))
        active=ed.foreground()==root
        now=time.monotonic()
        protected=bool((get_style(root,-16)&WS_CLIPCHILDREN) and
                       (get_style(mdi,-16)&WS_CLIPSIBLINGS))
        healthy=self.signature==signature and self.current(root,mdi)
        if healthy and (active!=self.focus or not protected):
            for b in self.pool[:self.count]:redraw(b.h,None,None,RDW_INVALIDATE_CHILDREN)
        self.focus=active
        # Position checks also repair a closed, hidden or demoted child. A slower
        # rescan catches wrap/fold changes that leave the top line unchanged.
        if healthy:
            if now<self.recheck:return
            # Recheck only one anchor on a stable screen. An editor font,
            # margin or late wrap change can shift text without a resize.
            if unfolded and self.count:
                b=self.pool[self.probe%self.count]
                self.probe+=1
                x=ed.signed(send(2164,0,b.eol)).value
                y=ed.signed(send(2165,0,b.eol)).value
                if (x0+x+px(14),y0+y)==b.where[:2]:
                    self.recheck=time.monotonic()+1.5
                    return
        f=self.metrics(height)
        if f is None:self.hide();return
        planned=[]
        # Plan before moving any widgets. A partial editor read cannot publish
        # a mixture of two viewports or move a badge onto a previous tab.
        for mark in visible_marks(ink.marks,send,first,rows,lo,hi,unfolded):
            if len(planned)>=self.MAX_LABELS:break
            y=ed.signed(send(2165,0,mark.eol)).value
            if y>=ch:break
            if y<0 or y+height>ch:continue
            x=ed.signed(send(2164,0,mark.eol)).value
            if x<0:continue
            label=mark.kind
            full=label+"  ·  "+" ".join(mark.title.split())[:110]
            for text in (full,label):
                width=f.measure(text)+2*px(5)
                rect=label_rect(x,y,height,cw,ch,width)
                if rect:
                    left,top,w0,h0=rect
                    planned.append((mark,(x0+left,y0+top,w0,h0),text))
                    break
        if (not target.valid() or not ed._visible(h) or ed._minimized(root)
            or origin(h,root)!=(x0,y0) or area(h)!=(cw,ch)
            or send(2152)!=first or send(2398)!=signature[8] or ed._active(root)!=h
            or send(2183)!=len(doc.text.encode("utf-8"))):
            self.hide();return
        for i,(mark,rect,text) in enumerate(planned):
            b=self.obtain(i,root)
            error=mark.kind=="Error"
            bg,fg=("#FFE7E5","#A0242A") if error else ("#FFF0CC","#8A4800")
            content=(text,bg,str(f))
            if b.content!=content:
                b.text.configure(font=f,bg=bg,fg=fg,text=text)
                b.win.configure(bg=bg)
                b.content=content
            b.line=mark.line
            b.eol=mark.eol
            b.place(rect,force=not healthy and self.signature==signature)
        for spare in self.pool[len(planned):]:spare.hide()
        self.count=len(planned)
        self.signature=signature
        self.recheck=time.monotonic()+1.5
