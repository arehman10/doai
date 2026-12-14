"""Portable Stata bridge. Only this entry point runs in Stata's Python.

A separate isolated interpreter loads the checker and optional Tk editor.
One private stdin pipe per Stata session. No server, clipboard watcher,
source execution or editing of Stata settings. Saved checks need no Tk.
"""
import json
import os
from pathlib import Path
import subprocess
import sys

LIMIT=4*1024*1024
SESSION="_doai_portable_session_v1"


def send_to_child(req,executable,bridge):
    """Keep the pipe in this Stata interpreter across python script calls."""
    process=getattr(sys,SESSION,None)
    if process is not None and process.poll() is not None:
        delattr(sys,SESSION)
        process=None
    if process is None:
        # A one-shot status, stop or file check must work without a display.
        once=req["action"] in ("status","check","stop")
        process=subprocess.Popen(
            [executable,"-I","-B",bridge,"--once" if once else "--editor"],
            cwd=str(Path(bridge).resolve().parent),
            stdin=subprocess.PIPE,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,
            close_fds=True,shell=False,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
        if not once:setattr(sys,SESSION,process)
    elif str(process.args[3])!=bridge and req["action"]!="stop":
        raise ValueError("The DoAI installation changed. Close the portable window before reopening it.")
    message=json.dumps(req,ensure_ascii=True).encode("ascii")+b"\n"
    process.stdin.write(message)
    process.stdin.flush()
    if process.args[-1]=="--once":
        process.stdin.close()
        try:process.wait(timeout=14)
        except subprocess.TimeoutExpired:
            # This is our own stateless check, never an editor with a draft.
            process.kill()
            process.wait()
            if not Path(req["report"]).exists():raise ValueError("The portable file check timed out.") from None
        if not Path(req["report"]).exists():raise ValueError("The Python helper did not return a result. Check python query.")
    elif req["action"]=="stop":
        # A second doai immediately after stop must not write to an exiting
        # helper. The editor stays open if it has an unsaved draft.
        try:process.wait(timeout=1.25)
        except subprocess.TimeoutExpired:pass
        else:
            process.stdin.close()
            delattr(sys,SESSION)


def stata_entry():
    from sfi import Macro
    local=Macro.getLocal
    folder=Path(local("folder"))
    def fullpath(path):
        return str((folder/Path(path)).absolute()) if path else ""
    req=dict(action=local("action"),provider=local("provider"),folder=str(folder),
             source=fullpath(local("using")),example=fullpath(local("examplefile")),
             report=fullpath(local("report")),version=local("version"),
             roots=[fullpath(local("root_"+d)) for d in ("base","site","personal","plus","oldplace")])
    try:
        send_to_child(req,local("exe"),fullpath(local("bridge")))
    except (OSError,ValueError) as exc:
        reply(req,str(exc) if isinstance(exc,ValueError) else
              "Cannot contact portable DoAI. Check python query and try again.",error=True)


def reply(request,body,*,error=False,items=(),lines=0,running=False):
    """Publish only complete, plain results. Keep code and paths out of arguments."""
    path=Path(request["report"])
    header=" ".join(map(str,(int(error),len(items),sum(f.kind=="Error" for f in items),
                              sum(f.kind=="Warning" for f in items),lines,int(running))))
    tmp=path.with_suffix(path.suffix+f".{os.getpid()}.part")
    with tmp.open("xb") as out:
        out.write((header+"\n"+body+"\n").encode("utf-8"))
    if path.exists():raise FileExistsError("The Stata report already exists.")
    tmp.rename(path)


def read_source(filename):
    path=Path(filename)
    if path.suffix.lower() not in (".ado",".do"):
        raise ValueError("Select a .do or .ado file.")
    try:
        if not path.is_file():raise ValueError("Choose a regular file.")
        with path.open("rb") as stream:data=stream.read(LIMIT+1)
        if len(data)>LIMIT:raise ValueError("The file exceeds the 4 MiB limit. Check smaller sections.")
        text=data.decode("utf-8-sig")
        if "\0" in text:raise ValueError("Choose a plain-text do-file.")
        return text.replace("\r\n","\n").replace("\r","\n")
    except UnicodeError:
        raise ValueError("Save a UTF-8 copy first.") from None
    except OSError:
        raise ValueError("Cannot read this file. Check the path and permissions.") from None


def save_copy(filename,text):
    """Save only to a new name. A watched file may change externally at any time."""
    path=Path(filename)
    if path.suffix.lower() not in (".do",".ado"):
        raise ValueError("Give the new file a .do or .ado extension.")
    data=text.encode("utf-8")
    if b"\0" in data:raise ValueError("Remove the NUL character before saving.")
    with path.open("xb") as f:
        f.write(data)
        f.flush()
        os.fsync(f.fileno())


def report_check(req,db,text=None,running=False):
    from doai_checks import analyze
    if req["source"]:
        text=read_source(req["source"])
        source="Saved file"
    elif text is None:
        raise ValueError('Open doai first or type doai check using "analysis.do".')
    else:source="Portable editor"
    if len(text.encode("utf-8"))>LIMIT:raise ValueError("This draft exceeds the 4 MiB check limit.")
    findings=analyze(text,db)
    lines=1+text.count("\n")
    rows=[f"DoAI  |  {source}  |  {lines} lines, {len(findings)} findings"]
    if not findings:rows.append("No local rule matched. Code was not run.")
    for f in findings:
        rows.extend([f"Line {f.line}  {f.kind.upper()}  {f.title}","  "+f.detail])
        if f.fix:rows.append("  Try    "+f.fix)
    reply(req,"\n".join(rows),items=findings,lines=lines,running=running)


def report_status(req,db,running):
    from doai_review import find_cli, REVIEWS
    from importlib.util import find_spec
    tk="installed" if find_spec("tkinter") else "unavailable"
    rows=[f"DoAI  |  Portable  |  Stata {db.version}  |  Editor "+("open" if running else "closed"),
          f"Python {sys.version.split()[0]}, Tk module {tk}",
          f"{len(db.help):,} help topics, {len(db.ado):,} ado/plugin names, {len(db.community):,} community names",
          ", ".join(p+": "+("found" if find_cli(p) else "unavailable") for p in ("Codex","Claude")),
          "Local checks do not send your code. Review history  "+str(REVIEWS)]
    if os.name!="nt" and not find_spec("cryptography"):
        rows.append("Optional AI requires the Python cryptography package for encrypted history.")
    reply(req,"\n".join(rows),running=running)


def run_child(mode):
    sys.path.append(str(Path(__file__).resolve().parent))
    data=sys.stdin.buffer.readline()
    if not data:return
    req=json.loads(data)
    try:
        if req["action"]=="stop":
            reply(req,"No open portable DoAI editor for this session.")
            return
        from doai_library import Library
        db=Library(req["roots"],req["version"])
        if mode=="--once":
            if req["action"]=="status":report_status(req,db,False)
            else:report_check(req,db)
            return
        try:
            import tkinter as tk
        except ImportError:
            raise ValueError('Install Tk for this Python, or use doai check using "analysis.do".') from None
        try:root=tk.Tk()
        except tk.TclError:
            raise ValueError('A graphical desktop with Tk is required. Saved-file checks work without it.') from None
        from doai_companion import Companion
        window=Companion(root,db,req)
        window.serve(sys.stdin.buffer)
        root.mainloop()
    except Exception as exc:
        if not Path(req["report"]).exists():
            message=(str(exc) if isinstance(exc,ValueError) else "Portable DoAI could not start ("+type(exc).__name__+"). See help doai##install.")
            reply(req,message,error=True)


if __name__=="__main__":
    if len(sys.argv)==2 and sys.argv[1] in ("--once","--editor"):run_child(sys.argv[1])
    else:stata_entry()
