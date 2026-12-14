"""Command bridge for doai.ado. Run with pythonw -I -B, Python 3.10+ on Windows."""
import argparse
import os
from pathlib import Path
import sys
import time

# Pick modules from this package, independently of the current do-file directory.
sys.path.append(str(Path(__file__).resolve().parent))
import doai_editor as editor
from doai_library import Library, HOME


def options():
    p=argparse.ArgumentParser()
    p.add_argument("--mode",choices=["watch","dock","float","review","predict","check","status","stop","history","library","refresh"],default="watch")
    p.add_argument("--file",type=Path)
    p.add_argument("--result",type=Path)
    p.add_argument("--provider",choices=["codex","claude"],default="")
    p.add_argument("--stata",default="19.5")
    p.add_argument("--roots",nargs=5,required=True)
    return p.parse_args()


def report(path, body, rc=0, findings=(), lines=0, running=False):
    errors=sum(x.kind=="Error" for x in findings)
    warnings=sum(x.kind=="Warning" for x in findings)
    header=f"{rc} {len(findings)} {errors} {warnings} {lines} {int(running)}"
    temp=path.with_suffix(path.suffix+f".{os.getpid()}.part")
    with temp.open("x", encoding="utf-8",newline="\n") as f:
        f.write(header+"\n"+body+"\n")
    temp.rename(path)  # in Windows, an existing destination will never be overwritten


def main(settings):
    owner=os.getppid()
    if not editor.is_stata(owner):
        raise editor.Unavailable("Start DoAI by typing doai in Stata's Command window.")
    src=settings.file.absolute() if settings.file else None
    if src and src.suffix.lower() not in (".ado",".do"):
        raise editor.Unavailable("Select a .do or .ado file.")
    bus=editor.Signals(owner,src)
    mode=settings.mode
    if mode=="stop":
        sent=bus.send("stop")
        message="No open panel for this session."
        if sent:
            # Avoid losing a rapid stop/start when Stata is still releasing the
            # editor space. Keep the wait bounded even if a review is canceling.
            deadline=time.monotonic()+2
            while bus.send("stop",probe=True) and time.monotonic()<deadline:
                time.sleep(.05)
            message=("Closing DoAI. Wait for the panel to close before reopening it."
                     if bus.send("stop",probe=True) else "DoAI closed for this Stata session.")
        report(settings.result,message)
        return
    if mode=="history":
        from doai_ui import history
        history()
        return
    if mode in ("check","status"):
        running=bus.send("watch",probe=True)
        catalogue=Library(settings.roots,settings.stata)
        if mode=="status":
            from doai_review import find_cli
            state="open" if running else "closed"
            cli=", ".join(f"{n}: "+("found" if find_cli(n) else "unavailable") for n in ("Codex","Claude"))
            summary=[f"DoAI  |  Stata {settings.stata}  |  Panel {state}",cli,
                     f"{len(catalogue.help):,} help topics, {len(catalogue.ado):,} ado/plugin names, {len(catalogue.alias):,} aliases",
                     f"{len(catalogue.community):,} community names, snapshot {catalogue.remote.get('date','unavailable')}",
                     "Checks run locally. AI uses your CLI subscription sign-in.",
                     "Review history  "+str(HOME/"Reviews")]
            report(settings.result,"\n".join(summary),running=running)
        else:
            from doai_checks import analyze
            doc=editor.read(owner,src)
            findings=analyze(doc.text,catalogue)
            n=doc.line(len(doc.text))
            rows=[f"DoAI  |  {'Active editor' if doc.live else 'Saved file'}  |  {n} lines, {len(findings)} findings"]
            if not findings:rows.append("No local rule matched. Code was not run.")
            for f in findings:
                rows.extend([f"Line {f.line}  {f.kind.upper()}  {f.title}","  "+f.detail])
                if f.fix:rows.append("  Try    "+f.fix)
            report(settings.result,"\n".join(rows),findings=findings,lines=n,running=running)
        return
    try:
        if not bus.claim():
            for _ in range(20):
                if bus.send(mode+settings.provider):return
                time.sleep(.08)
            raise editor.Unavailable("Another DoAI panel is starting. Try again in a moment.")
        from doai_ui import Panel
        Panel(owner,src,settings,bus).run()
    finally:
        bus.close()


if __name__=="__main__":
    config=options()
    try:
        main(config)
    except Exception as exc:
        text=str(exc) if isinstance(exc,editor.Unavailable) else "Could not start DoAI. "+type(exc).__name__+": "+str(exc)[:240]
        if config.result:
            report(config.result,text,rc=1)
        else:
            import tkinter.messagebox as messagebox
            messagebox.showerror("DoAI for Stata",text)
