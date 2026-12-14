"""Native Scintilla diagnostics for the active Stata editor, with no source edits."""
from __future__ import annotations
from dataclasses import dataclass
import re
import os
import time
if os.name=="nt":
    import doai_editor as ed

# Values are in the documented container range, away from the indicators used by
# the installed editor. Check style and contents of every candidate before use.
SLOTS=(17,18,15,16,13,14,19,20)
RED="#C92D36"
AMBER="#C07400"
COLOR={"Error":RED,"Warning":AMBER}
STAMP=0x44A170
LINE=re.compile(r"[^\r\n]*(?:\r\n|\r|\n|$)")
EQ=re.compile(r"(?<![!~<>=])=(?!=)")
TOKEN=re.compile(r"[^ \t,;:]+")
LEFT=re.compile(r"(?:\b(?:if|assert|while)\s+|[&|]\s*)([^\s&|,)]+(?:\s*\[[^]]*\])?)\s*$",re.I)
RIGHT=re.compile(r"\s*(?:[-+]?(?:\d+(?:\.\d*)?|\.\d+)\b|[A-Za-z_]\w*)")


def bgr(color):
    return int(color[5:7]+color[3:5]+color[1:3],16)


@dataclass(frozen=True)
class Mark:
    line:int
    kind:str
    start:int
    end:int
    eol:int
    title:str


def span(s,f):
    """Return a visual range in characters. Avoid marking indentation and comments."""
    left=len(s)-len(s.lstrip())
    right=len(s.rstrip())
    if left>=right:return (left,left)
    # The checker has already identified this line. Use only the unquoted part
    # for token lookup, preserving character offsets for compound or UTF-8 text.
    clean=re.sub(r'"[^"]*"|/\*.*?\*/',lambda m:' '*len(m[0]),s)
    comment=re.search(r"(?<!\S)//",clean)
    if comment:
        clean=clean[:comment.start()]
        right=len(s[:comment.start()].rstrip())
    if right<=left:return (left,left)
    rule=f.rule
    focus=getattr(f,"focus","")
    hit=clean.find(focus) if focus else -1
    if rule=="DSTYLE" and focus:
        style=re.search(r"\bas\s+("+re.escape(focus)+r")\b",clean)
        if style:return style.span(1)
    if rule in ("OPTSPELL","OPTARG") and focus:
        after=clean.find(",")+1
        opt=re.compile(r"\b"+re.escape(focus)+r"\b").search(clean,after)
        if opt:return opt.span()
    if rule=="EQ":
        # Include both sides of a short comparison for a visible squiggle.
        pos=hit+len(focus)-1 if hit>=0 and focus.endswith("=") else -1
        if pos<0:
            matches=list(EQ.finditer(clean))
            pos=matches[-1].start() if matches else -1
        if pos>=0:
            term=LEFT.search(clean[:pos])
            end=RIGHT.match(clean,pos+1)
            return term.start(1) if term else pos,end.end() if end else pos+1
    if hit>=0:return hit,hit+len(focus)
    if rule in ("TYPO","UNKNOWN","SSC","EACH","LOOP","END","PRESERVE","MERGEVAR","DUPVAR"):
        word=TOKEN.search(clean)
        if word:return word.span()
    if rule=="ASSIGN" and "==" in clean:
        pos=clean.index("==");return pos,pos+2
    if rule in ("SUMOPT","VCE","RESHAPE") and "," in clean:
        pos=clean.index(",")+1
        if pos<right:return pos,right
    if rule=="MERGE":
        m=re.search(r"\bm:m\b",clean)
        if m:return m.span()
    if rule=="PAIR":
        if f.title.startswith("Missing "):
            opener={")":"(","]":"["}.get(f.title[-1])
            if opener and opener in clean:return clean.index(opener),right
        if f.title[-1:] in ("]",")") and f.title[-1] in clean:
            pos=clean.index(f.title[-1]);return pos,pos+1
    if rule in ("IF","OP","CONT","DELIM","EXPR","OPEN"):
        return max(left,right-8),right
    if rule=="LOADOPT":
        m=re.search(r"(?i)\bclear[a-z_]\w*",clean)
        if m:return m.span()
    return left,right


def plan(text,findings):
    """Map one-based physical lines to absolute UTF-8 byte positions."""
    by_line={}
    for f in findings:
        if f.kind in COLOR and f.line>0:
            by_line.setdefault(f.line,[]).append(f)
    if not by_line:return []
    result=[]
    offset=0
    for n,m in enumerate(LINE.finditer(text),1):
        raw=m[0]
        items=by_line.pop(n,())
        if items:
            code=raw.rstrip("\r\n")
            stop=offset+len(code.encode("utf-8"))
            seen=set()
            for f in sorted(items,key=lambda it:it.kind!="Error"):
                a,b=span(code,f)
                if not (0<=a<b<=len(code)) or (a,b) in seen:continue
                seen.add((a,b))
                start=offset+len(code[:a].encode("utf-8"))
                end=start+len(code[a:b].encode("utf-8"))
                result.append(Mark(n,f.kind,start,end,stop,f.title))
        if not by_line:break
        offset+=len(raw.encode("utf-8"))
    return result


class Ink:
    """Claim only unstyled, empty numeric indicators. No marker or style-table changes."""
    def __init__(self,owner):
        self.owner=owner
        self.h=0;self.slots={}
        self.key=None;self.marks=[]
        self.pending=[];self.pos=0;self.drawn=False
        self.unavailable=False;self.label_ok=False

    def valid(self):
        return bool(self.h and ed.pid(self.h)==self.owner and ed._cls(self.h)=="Scintilla")

    @property
    def notice(self):
        if not self.unavailable:return ""
        return ("Underlines unavailable. See Checks." if self.label_ok else
                "Inline marks unavailable. See Checks.")

    def send(self,code,a=0,b=0):
        return ed._msg(self.h,code,a,b)

    def owned(self,kind):
        i=self.slots[kind]
        return self.send(2081,i)==1 and self.send(2083,i)==bgr(COLOR[kind])

    def claim(self):
        for slot in SLOTS:
            if self.send(2081,slot) or self.send(2083,slot) or self.send(2511,slot):continue
            if self.send(2681,slot) or self.send(2683,slot) or self.send(2685,slot):continue
            if self.send(2507,slot,0):continue
            if self.send(2509,slot,0) not in (0,self.send(2183)):continue
            kind="Error" if not self.slots else "Warning"
            self.slots[kind]=slot
            self.send(2080,slot,1)  # INDIC_SQUIGGLE
            self.send(2082,slot,bgr(COLOR[kind]))
            if not self.owned(kind):return False
            if len(self.slots)==2:return True
        return False

    def wipe(self,release=False):
        if self.slots and self.valid():
            old=self.send(2501);value=self.send(2503)
            try:
                length=self.send(2183)
                for kind,i in self.slots.items():
                    if not self.owned(kind):continue
                    if self.drawn and length:
                        self.send(2500,i)
                        self.send(2505,0,length)
                    if release:
                        self.send(2080,i,0);self.send(2082,i,0)
            finally:
                self.send(2500,old);self.send(2502,value)
        self.pending=[];self.pos=0;self.drawn=False
        if release:self.slots={};self.h=0

    def reset(self):
        try:self.wipe(True)
        except ed.Unavailable:
            # A busy editor may resume later. Keep the target for the next cleanup.
            if self.valid():raise
            self.slots={};self.h=0
        self.key=None;self.marks=[];self.unavailable=False;self.label_ok=False

    def update(self,doc,key,items):
        if not doc or not doc.live:
            if self.h:self.reset()
            return
        if self.h and self.h!=doc.editor:self.reset()
        if self.key!=key:
            if self.drawn:self.wipe()
            self.key=None
            self.marks=plan(doc.text,items)
            self.h=doc.editor
            self.unavailable=False;self.label_ok=False
            self.pending=[];self.pos=0
            if self.marks:
                self.label_ok=self.valid() and self.send(2137)==65001
                if not self.label_ok:
                    self.unavailable=True
                elif not self.slots and not self.claim():
                    # Another extension may own every slot. The line-end
                    # labels use read-only positions and can work on their own.
                    self.wipe(True)
                    self.h=doc.editor
                    self.unavailable=True
                if not self.unavailable:
                    self.pending=sorted(self.marks,key=lambda m:(m.kind!="Error",m.line))
            self.key=key
        if self.pos>=len(self.pending) or not self.valid():return
        # Avoid drawing a previous generation after a document switch or edit.
        if self.send(2183)!=len(doc.text.encode("utf-8")):return
        old=self.send(2501);value=self.send(2503)
        start=time.monotonic()
        current=None
        try:
            count=0
            while self.pos<len(self.pending):
                mark=self.pending[self.pos]
                if current!=mark.kind:
                    if not self.owned(mark.kind):
                        self.unavailable=True;self.pending=[];break
                    current=mark.kind
                    i=self.slots[mark.kind]
                    self.send(2500,i);self.send(2502,STAMP+i)
                self.drawn=True
                self.send(2504,mark.start,mark.end-mark.start)
                self.pos+=1;count+=1
                if count>=250 or (count>=4 and time.monotonic()-start>.021):break
        finally:
            self.send(2500,old);self.send(2502,value)
