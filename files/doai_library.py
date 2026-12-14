"""Index installed Stata help, aliases and filenames. Never run help or ado code."""
from pathlib import Path
import csv
import io
import re
import os
import json
import hashlib
import time
import sys
from collections import defaultdict, Counter
from difflib import get_close_matches
from functools import lru_cache

HOME = ((Path(os.environ.get("LOCALAPPDATA", Path.home())) if os.name=="nt" else
         Path.home()/("Library/Application Support" if sys.platform=="darwin" else ".local/share"))/"DoAI")
SSC = HOME / "community.json"
CONCEPT = "21926099"
BUNDLED_RECORD = "https://zenodo.org/api/records/22809256"
LATEST = "https://zenodo.org/api/records/21953785/versions/latest"
ROOTS = ("Base", "Site", "Personal", "Plus", "Oldplace")
NAME = re.compile(r"[A-Za-z_][A-Za-z_0-9.]{0,80}\Z")
CLEAN = re.compile(r"[A-Za-z0-9_+.-]{1,100}\Z")
BASE = """about ado append args assert by bysort capture cd clear cls cmdlog compress
confirm constraint continue copy count data datasignature describe di dir discard display do
drop edit else encode end erase error estimates exit expand export file for foreach forvalues
frame frames generate gettoken global graph help if import include infile infix input inspect
isid keep label levelsof list local log macro mark markout marksample mata matrix merge mkdir more
noisily order pause post postclose postfile predict preserve program putmata python quietly
recast recode regress rename replace reshape restore return run save scalar search set shell
sleep sort split sreturn summarize syntax sysdir sysuse tabulate tempname tempfile tempvar timer
tokenize trace translate type use version view viewsource webuse which while window winexec
browse codebook duplicates egen destring tostring assert correlate contract collapse
logit logistic probit margins xtset xtreg tabstat test tabdisp twoway tsset svy mixed keep
egen rmdir doedit doai net ssc table collect recast format findfile findit format putexcel
factor histogram quietly noi noisily regress scatter egen unab xtdescribe estat
help xeq sem gsem anova ivregress ivprobit poisson encode decode ereturn replace quietly
drawnorm lowess pca tab1 tab2 tabulate summarize xi stset stcox mi mean proportion
preserve restore infix recode recast tostring fillin adopath discard""".split()
ABBR = {"g":"generate","ge":"generate","gen":"generate","gene":"generate","gener":"generate",
        "genera":"generate","generat":"generate","reg":"regress","regr":"regress","regre":"regress",
        "regres":"regress","sum":"summarize","su":"summarize","summ":"summarize","ta":"tabulate",
        "tab":"tabulate","qui":"quietly","cap":"capture","noi":"noisily","di":"display","disp":"display",
        "desc":"describe","des":"describe","d":"describe",
        "forv":"forvalues","forva":"forvalues","forval":"forvalues","forvalu":"forvalues","forvalue":"forvalues",
        "loc":"local","gl":"global","br":"browse","lab":"label","lev":"levelsof","bys":"bysort"}
COMMON = set(BASE) | set(ABBR) | {"set","clear","noisily","quietly","display","predict","twoway",
        "postutil","duplicates","assert","rename","xtreg","tabstat","xi","ttest","summarize","bysort"}
CHANNEL = {"ssc":"SSC","net":"author site","stata_journal":"Stata Journal","stb":"STB"}

# Short reminders for common syntax families with multiple layouts or cross-links.
# Full forms, exclusions and options remain in the locally installed help.
HINTS = {
    "generate":"generate [type] newvar = expression [if] [in] [, options]",
    "replace":"replace varname = expression [if] [in] [, nopromote]",
    "summarize":"summarize [varlist] [if] [in] [weight] [, detail | meanonly]",
    "regress":"regress depvar [indepvars] [if] [in] [weight] [, options]",
    "tabulate":"tabulate varname [if] [in] [weight] [, options]\ntabulate var1 var2 [if] [in] [weight] [, options]",
    "count":"count [if] [in]",
    "reshape":"reshape long stubnames, i(varlist) j(varname) [string]\nreshape wide stubnames, i(varlist) j(varname) [string]",
    "merge":"merge 1:1 keyvars using filename [, options]\nmerge 1:m keyvars using filename [, options]\nmerge m:1 keyvars using filename [, options]",
    "foreach":"foreach name in list {\n    commands\n}\nforeach name of varlist varlist {\n    commands\n}",
    "forvalues":"forvalues i = 1/3 {\n    display as text `i'\n}\nOther ranges: 1(2)9, 1 3 to 9, 1 3 : 9. For a list use foreach.",
    "display":"display as text \"Sample size = \" as result _N\nStyles include text (txt), result, error and input.",
    "use":"use filename [, clear]\nuse [varlist] [if] [in] using filename [, clear]",
    "append":"append using filename [filename ...] [, options]",
    "egen":"egen [type] newvar = function(arguments) [if] [in] [, options]",
    "doai":"doai [watch | check | review | predict | demo | library | refresh | history | status | stop | menu | help | dock | float] [, portable]"
}


def compact(csv_bytes, builtins, record):
    # Store facts only: command names, package names, aliases, date and attribution.
    packages = defaultdict(set)
    dates = Counter()
    sources = defaultdict(lambda:defaultdict(set))
    for row in csv.DictReader(io.StringIO(csv_bytes.decode("utf-8-sig"))):
        name, pkg = row["command"].strip(), row["package"].strip()
        if row["is_helper"].lower() == "false" and CLEAN.fullmatch(name) and CLEAN.fullmatch(pkg):
            packages[name].add(pkg)
            if row["source"] in CHANNEL:
                sources[name.lower()][row["source"]].add(pkg)
            dates[row["snapshot_date"]] += 1
    if not (5000 <= len(packages) <= 50000) or "estout" not in packages["esttab"]:
        raise ValueError("Unexpected SSC index format.")
    b = json.loads(builtins)
    return {"source": f"https://zenodo.org/records/{record}", "credit":"Gaurav Sood, softverse · CC0",
            "date":dates.most_common(1)[0][0], "checked":time.time(),
            "sources":{k:{source:sorted(v) for source,v in detail.items()} for k,detail in sources.items()},
            "canonical":[i for i in b["canonical"] if NAME.fullmatch(i)],
            "forms":[i for i in b["forms"] if NAME.fullmatch(i)],
            "packages":{k:sorted(v) for k,v in sorted(packages.items())}}


def catalogue_record(get):
    """Use the publisher's last-version flag when its latest redirect is down."""
    try:
        desc=json.loads(get(LATEST,1000000))
    except (OSError,json.JSONDecodeError):
        desc=json.loads(get(BUNDLED_RECORD,1000000))
        versions=desc["metadata"]["relations"]["version"]
        if not any(v.get("is_last") is True and str(v.get("parent",{}).get("pid_value"))==CONCEPT
                   for v in versions):
            raise ValueError("Latest catalogue version could not be confirmed.")
    if (not str(desc["id"]).isdigit() or str(desc.get("conceptrecid"))!=CONCEPT or
            "stata command" not in desc["metadata"]["title"].lower()):
        raise ValueError("Catalogue identity mismatch.")
    return desc


def refresh_ssc():
    """Download public metadata only. No filenames, code, searches or credentials are transmitted."""
    from urllib.request import Request, build_opener, HTTPRedirectHandler
    from urllib.parse import urlparse
    class Zenodo(HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, url):
            u = urlparse(url)
            if u.scheme != "https" or u.hostname not in ("zenodo.org","www.zenodo.org"):
                raise ValueError("Unexpected catalogue redirect.")
            return super().redirect_request(req,fp,code,msg,headers,url)
    client = build_opener(Zenodo)
    def get(url, limit):
        headers={"User-Agent":"DoAI-Stata/1.0 public-metadata"}
        if url in (LATEST,BUNDLED_RECORD):headers["Accept"]="application/json"
        with client.open(Request(url,headers=headers),timeout=12 if url==LATEST else 22) as f:
            data = f.read(limit+1)
        if len(data)>limit:
            raise ValueError("Catalogue too large.")
        return data
    desc = catalogue_record(get)
    rid = str(desc["id"])
    entries = {f["key"]:f for f in desc["files"]}
    def verified(name):
        try:
            payload = get(f"https://zenodo.org/records/{rid}/files/{name}?download=1", 5000000)
        except OSError:
            payload = get(f"https://zenodo.org/api/records/{rid}/files/{name}/content", 5000000)
        alg, expected = entries[name]["checksum"].split(":")
        if alg not in {"md5","sha256"} or hashlib.new(alg,payload).hexdigest()!=expected:
            raise ValueError("Catalogue checksum mismatch.")
        return payload
    result = compact(verified("stata_command_index.csv"), verified("builtins.json"), rid)
    try:
        previous=json.loads(SSC.read_text(encoding="utf-8"))
        if isinstance(previous,dict) and str(previous.get("date",""))>result["date"]:
            raise RuntimeError("Existing command catalogue is newer.")
    except (OSError,ValueError):pass
    HOME.mkdir(exist_ok=True, parents=True)
    tmp = SSC.with_suffix(f".{os.getpid()}.part")
    tmp.write_text(json.dumps(result, ensure_ascii=False),encoding="utf-8")
    tmp.replace(SSC)
    return result


def _read_head(path, size=90000):
    with path.open("rb") as f:
        return f.read(size).decode("utf-8","replace")


# Read only structured option rows. Prose and examples often contain names of
# unrelated commands. A help page is neither an executable file nor a grammar.
OPT_ROW=re.compile(r"(?mi)^[ \t]*\{(?:synopt|p2col(?:dent)?)(?:[ \t0-9]*)\s*:[ \t*+]*"
                   r"\{(?:opt|opth|optab|cmdab)[ :]+([a-z_][a-z_0-9]*:?[a-z_0-9]*)([({\[\s}])")
@lru_cache(maxsize=512)
def documented_options(path,stamp):
    try:source=_read_head(Path(path),180000)
    except OSError:return ()
    head=re.split(r"(?i)\{title:[ \t]*(?:examples?|remarks|stored results|references)\b",source,1)[0]
    result={}
    for token,tail in OPT_ROW.findall(head):
        name=token.replace(":","").lower()
        minimum=len(token.partition(":")[0])
        prev,needs=result.get(name,(minimum,True))
        result[name]=(min(minimum,prev),needs and tail=="(")
    return tuple((name,*rules) for name,rules in result.items())


def plain(smcl):
    """A short unformatted preview, not an SMCL interpreter."""
    s = re.sub(r"\{(?:\*|viewer|mansection|findalias|marker|p2colset|p2colreset|synoptset|help statanow|smcl)[^{}]*\}", "", smcl)
    for a,b in (("{c -(}","{"),("{c )-}","}"),("{c |}"," | "),("{break}"," "),("{ifin}","[if] [in]"),("{dtype}","[type]")):
        s=s.replace(a,b)
    s = re.sub(r"\{(?:cmdab|opt|opth|optab)[: ]([^{}]*)\}", lambda m:m[1].replace(":",""), s)
    s = re.sub(r"\{helpb?\s+[^{}:]+:([^{}]*)\}",r"\1",s)
    s = re.sub(r"\b\w+##(\w+)",r"\1",s)
    s = re.sub(r"\{(?:p |phang|pstd|hline|p_end|p_more|p2col|pmore|synoptline|synopthdr|\.\.\.)[^{}]*\}", " ", s)
    s = re.sub(r"\{(?:cmd|it|bf|ul|hi|res|txt|inp|err|stata|opt|opth|cmdab|helpb?)[: ]", "", s)
    return " ".join(s.replace("{","").replace("}","").split())


@lru_cache(maxsize=1024)
def extract(path, stamp):
    try:
        text = _read_head(Path(path))
    except OSError:
        return "", "", ()
    title = re.search(r"(?mi)^\{p2col:\{bf:.*?\{hline\s+\d+\}\}((?:[^{}]|\{(?!p_end)[^{}]*\}){1,270})\{p_end\}|^\{title:([^}]+)", text)
    summary = plain(next((t for t in title.groups() if t), "")) if title else ""
    if summary.lower() in {"syntax","quick start","overview","title","help","description"}: summary=""
    block = re.split(r"\{title:\s*Syntax\s*\}",text,maxsplit=1,flags=re.I)
    block = block[-1] if len(block)>1 else ""
    section = re.split(r"\{(?:title:|synoptset|marker\s+|syntab:)",block,maxsplit=1)[0]
    forms = [plain(p) for p in re.split(r"\r?\n\s*\r?\n",section) if re.search(r"\{(?:cmd|opt|opth|cmdab)[: ]",p)]
    syntax = "\n".join(p for p in forms[:3] if len(p)<280 and "allowed" not in p and "INCLUDE" not in p)[:470]
    option_section=re.split(r"\{(?:title:|marker\s+(?!syntax))",block,maxsplit=1)[0]
    options = re.findall(r"\{synopt\s*:\s*\{(?:opt|opth|optab|cmdab|cmd)[: ]([a-zA-Z_][\w:]*)",option_section[:44000])
    return summary[:180], syntax, tuple(dict.fromkeys(x.replace(":","") for x in options))


class Library:
    def __init__(self, roots, version):
        self.roots = tuple(Path(p) for p in roots if p)
        self.version = version
        self.help = {}
        self.ado = {}
        self.alias = {}
        self.extra = set()
        self.all = set()
        self.options = {}
        self.commands = set(BASE)
        self.counts = Counter()
        self.remote = {}
        self.community = {}
        self.scanned = 0
        self.fingerprint = ""
        self.build()
        # Each refresh retires the previous index, including its cached misspellings.
        self.typo=lru_cache(maxsize=1500)(self._typo)
        self.option_specs=lru_cache(maxsize=512)(self._option_specs)

    def build(self):
        h = hashlib.sha256()
        for tag, root in zip(ROOTS, self.roots):
            if not root.is_dir(): continue
            try:
                subdirs = [p for p in root.iterdir() if len(p.name)==1 and not p.is_symlink() and p.is_dir()]
            except OSError:
                continue
            for folder in [root]+sorted(subdirs):
                try:
                    with os.scandir(folder) as scan:
                        items = sorted((item for item in scan if item.is_file(follow_symlinks=False)),key=lambda x:x.name.lower())
                except OSError:
                    continue
                for item in items:
                    name, ext = os.path.splitext(item.name)
                    ext = ext.lower()
                    if ext not in (".ado",".sthlp",".hlp",".ihlp",".mata",".plugin",".maint",".key"):continue
                    try:
                        st = item.stat()
                        h.update(f"{item.path}|{st.st_size}|{st.st_mtime_ns}".encode("utf-8"))
                        k = name.lower()
                        if ext in (".ado",".plugin"):
                            self.ado.setdefault(k, (tag,name))
                            self.counts["ado"]+=1
                        elif ext in (".sthlp",".hlp"):
                            self.help.setdefault(k, (tag,item.path,st.st_mtime_ns))
                            self.counts["help"]+=1
                        elif ext in (".mata",".ihlp"):
                            self.extra.add(k)
                        elif ext==".maint" and k.endswith("help_alias"):
                            for line in _read_head(Path(item.path),500000).splitlines():
                                pair = line.lower().split()
                                if len(pair)>=2 and NAME.fullmatch(pair[0]):
                                    self.alias.setdefault(pair[0],pair[1].split("#")[0])
                        elif ext==".key" and tag=="Base":
                            for key in re.findall(r"(?m)^\.c\s+([a-zA-Z_]\w*)",_read_head(Path(item.path),200000)):
                                self.extra.add(key.lower())
                    except OSError:
                        continue
        for path in [SSC,Path(__file__).with_name("doai_community.json"),Path(__file__).resolve().parents[1]/"d"/"doai_community.json"]:
            try:
                data = json.loads(path.read_text(encoding="utf-8"))
                if not isinstance(data["packages"],dict) or not data.get("date"):continue
                self.remote=data
                break
            except (OSError,ValueError,KeyError,TypeError):
                pass
        merged=defaultdict(set)
        for k,pkgs in self.remote.get("packages",{}).items():merged[k.lower()].update(pkgs)
        self.community = {k:sorted(v) for k,v in merged.items()}
        self.sources = self.remote.get("sources",{})
        self.commands.update(x.lower() for x in self.remote.get("canonical",[]))
        self.commands.update(self.ado)
        self.all = (self.commands | set(self.alias) | set(self.help) | set(ABBR) | self.extra |
                    {x.lower() for x in self.remote.get("forms",[])})
        self.fingerprint=h.hexdigest()
        self.scanned=time.time()
        self.suggested=sorted(k for k in self.commands if not k.startswith("_") and NAME.fullmatch(k))
        self.topics=sorted(self.all | set(self.community))

    def resolve(self, name):
        name=name.lower()
        if name in self.help:return name
        return self.alias.get(name,ABBR.get(name,name))

    def _option_specs(self,cmd):
        """Cache by library generation. Help source cache includes its mtime."""
        refs=[self.resolve(cmd)]
        if cmd=="tabulate":refs+=["tabulate_oneway","tabulate_twoway"]
        specs={}
        for ref in refs:
            if ref not in self.help:continue
            _,path,stamp=self.help[ref]
            for name,minimum,argument in documented_options(path,stamp):
                old,required=specs.get(name,(minimum,True))
                specs[name]=(min(minimum,old),argument and required)
        # Widely used legacy options may be documented under vce() only.
        if cmd=="regress":
            specs.update(robust=(1,False),cluster=(2,True))
        if cmd=="predict":
            # Both spellings exist. Available predictions depend on the estimator.
            specs.update(score=(5,False),scores=(6,False))
        return specs

    def describe(self, name):
        k=name.lower()
        ref=self.resolve(k)
        if ref in self.help:
            tag,path,stamp=self.help[ref]
            title,syntax,options=extract(path,stamp)
            hint=HINTS.get(ABBR.get(k,k),HINTS.get(ref,syntax))
            return (tag+" help",ref,title,hint,options)
        if k in self.ado:
            return (self.ado[k][0]+" ado",k,"An ado-file is on the installed path.","",())
        if k in self.community:
            src=self.sources.get(k,{})
            summary="  ·  ".join(CHANNEL[t]+" — "+", ".join(v) for t,v in src.items() if t in CHANNEL)
            lookup="ssc describe "+src["ssc"][0] if src.get("ssc") else "findit "+k
            return ("Community",k,(summary or ", ".join(self.community[k]))+". Check installation in Stata.",lookup,())
        return ("Stata reference",ref,"Verify with help or which in Stata.","help "+ref,())

    def search(self, query, n=30):
        term = query.strip().lower().replace(" ", "_")
        if not term:return ["generate","regress","merge","summarize","reshape","tabulate","egen","foreach","svy","reghdfe"]
        results=[k for k in self.topics if term in k]
        return sorted(results,key=lambda k:(k!=term,not k.startswith(term),k not in self.commands,k not in self.all,len(k),k))[:n]

    def _typo(self, word):
        if word in self.all or word in self.community or len(word)<4 or len(word)>32:return None
        close=get_close_matches(word,COMMON,1,0.79)
        if close:return close[0]
        close=get_close_matches(word,[x for x in self.suggested if x.startswith(word[:1])],1,0.88)
        return close[0] if close else None

    def context(self, code):
        """Give the reviewer relevant command metadata only, never local paths, ado code or help prose."""
        rows,seen=[],set()
        for s in code.splitlines():
            m=re.match(r"(?i)^\s*(?:(?:qui(?:etly)?|cap(?:ture)?|noi(?:sily)?)\s+)*([a-z_]\w*)",s)
            if not m:continue
            k=m[1].lower()
            if k in seen:continue
            seen.add(k)
            if k in self.all:
                tag,ref,_,_,opts=self.describe(k)
                reminder=HINTS.get(ABBR.get(k,k),"")
                rows.append(f"{k}: {tag}, topic {ref}"+(f", common syntax {reminder}" if reminder else "")+(f", example option names {', '.join(opts[:18])}" if opts else ""))
            elif k in self.community:
                rows.append(f"{k}: community package candidate {', '.join(self.community[k])}, installation unverified")
            if len(rows)>=35:break
        return "\n".join(rows)
