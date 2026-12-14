"""Fast, local, whole-document diagnostics. This is a linter, not a Stata interpreter."""
from __future__ import annotations
from dataclasses import dataclass
from collections import defaultdict
from bisect import bisect_right
from functools import lru_cache
import re
from doai_library import ABBR

@dataclass(frozen=True)
class Finding:
    line:int
    kind:str
    rule:str
    title:str
    detail:str
    fix:str=""
    focus:str=""


PREFIX=re.compile(r"(?i)(?:(?:cap(?:ture)?|qui(?:etly)?|noi(?:sily)?)\s*:?\s+|(?:by(?:sort)?|bys|svy|frame|version|bootstrap|statsby|xi)\b[^:]*:\s*|(?:cap(?:ture)?|qui(?:etly)?|noi(?:sily)?):\s*)+")
DELIMIT=re.compile(r"(?i)^\s*#del(?:i(?:m(?:i(?:t)?)?)?)?\s+(;|cr)\s*(?://.*)?$")
FOREIGN=re.compile(r"(?i)^(?:(?:cap(?:ture)?|qui(?:etly)?|noi(?:sily)?)\s+)*(?:(?:mata|python|java)\s*:?\s*;?$|inp(?:u(?:t)?)?\b)")
VAR=r"[A-Za-z_]\w*"
TYPE=r"(?:(?:str(?:\d+|L)|double|long|float|int|byte)\s+)?"
GENERATE="|".join([k for k,v in ABBR.items() if v=="generate"]+["generate"])
ASSIGN=re.compile(r"(?i)^("+GENERATE+r"|egen|replace|local|scalar)\s+"+TYPE+r"("+VAR+r")(?::"+VAR+r")?\s*(==|=)\s*(.*)")
RANGE_HEAD=re.compile(r"(?i)^forv\w*\s+("+VAR+r")\s*=\s*")
EACH_TYPES={name[:n] for name in ("local","global","varlist","newlist","numlist")
            for n in range(3,len(name)+1)}
NUMBER=r"[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[Ee][+-]?[0-9]+)?"
LITERAL=re.compile(NUMBER)
# The four forvalues forms. Keep punctuation separate from the values so a
# list cannot be mistaken for the "first second to last" form of a range.
RANGE=re.compile(NUMBER+r"(?:\s*/\s*|\s*\(\s*"+NUMBER+r"\s*\)\s*|\s+"+
                 NUMBER+r"(?:\s*:\s*|\s+to\s+))"+NUMBER)
DISPLAY_WORDS={"display"[:n] for n in range(2,8)}
STYLE=re.compile(r"(?:^|\s)as\s+([A-Za-z_]\w*)(?=\s|$|[,~])")
# Include legacy colors accepted by display, even though modern help
# recommends text, result, error and input.
STYLES={"text","txt"} | {name[:n] for name in ("result","error","input","green","yellow","red","white","blue","smcl")
                         for n in range(3 if name in ("result","error","input") else 1,len(name)+1)}
COMPARE=re.compile(r"(?i)(?:\b(?:if|while|assert)\s+|[&|]\s*)\(*\s*(?:[a-z_]\w*(?:\s*\[[^\]]*\])?|\([^)]*\)|[a-z_]\w*\([^)]*\))\s*(=)(?!=)")
RISK=re.compile(r"(?<![\w.$\x60])("+VAR+r")\s*(>=?)\s*(-?(?:\d+(?:\.\d*)?|\.\d+)(?:[Ee][+-]?\d+)?)(?![\w.])")
NO_CHECK=re.compile(r"(?i)^(?:local|loc|global|gl|macro|file\s+write|shell|winexec|!|#|notes?|label\s+(?:var|variable)|mata\s*:|python\s*:|java\s*:|display\s+as\s+text)\b")
BLOCK=re.compile(r"(?i)^(?:foreach|forv(?:a(?:l(?:u(?:e(?:s)?)?)?)?)?|while|if|else|cap(?:ture)?|qui(?:etly)?|noi(?:sily)?)\b")
USING=re.compile(r"(?i)^\s*merge\s+(\S+)")
GUARDED={"_n","_N","_rc","_pi","_b","_se","_cons","_merge"}
ACTIONS=("capture","quietly","noisily")


def statements(text, add):
    """Yield cleaned statements paired with mappings back to physical lines."""
    comments=[]
    semi=foreign=False
    continuation=0
    parts,starts,numbers=[],[],[]
    size=0
    def emit():
        nonlocal size
        cmd="".join(parts).rstrip()
        result=cmd,tuple(starts),tuple(numbers)
        parts.clear();starts.clear();numbers.clear();size=0
        return result
    def push(piece,n):
        nonlocal size
        if not parts:piece=piece.lstrip()
        if piece:
            parts.append(piece);starts.append(size);numbers.append(n);size+=len(piece)
    for n,line in enumerate(text.replace("\r\n","\n").replace("\r","\n").split("\n"),1):
        if foreign:
            if re.fullmatch(r"(?i)\s*end\s*;?\s*(?://.*)?",line):foreign=False
            continue
        if not comments and not parts:
            stripped=line.strip()
            if not stripped:continue
            if stripped.startswith("*") and not semi:continue
            m=DELIMIT.fullmatch(line)
            if m:semi=m[1]==";";continue
            if FOREIGN.match(stripped):
                foreign=True
                add(n,"Note","LANG","Embedded block skipped","Input data, Mata, Java and Python block bodies are outside the local Stata checks.")
                continue
            if re.match(r"(?i)^(?:mata|python|java)\s*:",stripped):continue
        if not comments and not semi and not any(c in line for c in ('"','/','`','$')):
            push(line,n)
            if parts:yield emit()
            if line.strip():continuation=0
            continue
        i=depth=0
        quoted=more=False
        buf=[]
        while i<len(line):
            c=line[i]
            pair=line[i:i+2]
            if comments:
                if pair=="/*":comments.append(n);i+=2
                elif pair=="*/":comments.pop();i+=2
                else:i+=1
                continue
            if depth:
                if pair=='`"':depth+=1;i+=2
                elif pair=='"\'':depth-=1;i+=2
                else:i+=1
                continue
            if quoted:
                if c=='"':quoted=False
                i+=1
                continue
            if pair=="/*":
                comments.append(n);buf.append(" ");i+=2
            elif pair=='`"':
                depth=1;buf.append("~");i+=2
            elif c=='"':
                quoted=True;buf.append("~");i+=1
            elif pair=="//" and (i==0 or line[i-1].isspace()):
                more=not semi and line[i:i+3]=="///"
                break
            elif c=="*" and not parts and not "".join(buf).strip():
                if not semi:break
                pos=line.find(";",i)
                if pos<0:break
                i=pos+1
            elif c=="$" and line[i+1:i+2]=="{" and "}" in line[i+2:]:
                buf.append("~");i=line.index("}",i+2)+1
            elif semi and c==";":
                push("".join(buf),n);buf.clear()
                if parts:yield emit()
                i+=1
            else:
                buf.append(c);i+=1
        if (quoted or depth) and not semi:
            add(n,"Warning","QUOTE","Check the closing quote","A quoted string reaches the end of this line. Verify the closing quote.")
        push("".join(buf),n)
        if more:continuation=n
        elif line.strip():continuation=0
        if semi or more or comments:
            if parts:push(" ",n)
        elif parts:yield emit()
    if continuation:add(continuation,"Warning","CONT","Dangling continuation","The /// marker expects more code on the next line.")
    for start in comments:add(start,"Error","COMMENT","Unclosed block comment","A later command may be hidden by this comment.","*/")
    if parts:
        if semi and not comments:add(numbers[0],"Warning","DELIM","Missing semicolon","The active delimiter requires a semicolon.",";")
        yield emit()


@lru_cache(maxsize=2500)
def _guard(var):
    escaped=re.escape(var)
    return re.compile(r"(?:\b(?:mi(?:ssing)?|inrange)\s*\([^)]*?\b"+escaped+r"\b|\b"+escaped+r"\s*(?:<|!=\s*\.|~=\s*\.))")


def range_problem(s,line,add):
    """Validate literal ranges only. Never evaluate expressions or expand macros."""
    header=RANGE_HEAD.match(s)
    if not header:
        literal=s.partition("{")[0]
        if not any(c in literal for c in ("`","$","~","=")):
            add(line(),"Error","FORHEADER","Use a name and = before the range",
                "Write forvalues i = 1/3 { and start the loop body on the next line.","",s.split()[0])
            return True
        return False
    start=header.end()
    value=s[start:].partition("{")[0].rstrip()
    if not value:
        add(line(start),"Error","FORRANGE","Missing range","Supply a numeric range after =, for example 1/3.","","=")
        return True
    # Stata can accept an additional expression introducer before a bound.
    if value.startswith("="):return False
    if re.fullmatch(r"[A-Za-z_]\w*(?:\s+\w+)+",value):
        add(line(start),"Error","FORLIST","Use foreach for this list",
            "For a list of names or words, use foreach with in. A forvalues loop requires a numeric range.",
            ("foreach "+header[1]+" in "+value+" {") if len(value)<180 else "",value)
        return True
    if not re.fullmatch(r"(?:[0-9eE.,():/+= \t\-]|t(?:o|hrough)?)+",value) or RANGE.fullmatch(value):return False
    parts=value.replace(","," ").split()
    pos=line(start)
    focus=value if pos==line(start+len(value)-1) else (parts or ["="])[0]
    if len(parts)==1 and LITERAL.fullmatch(value):
        add(pos,"Error","FORRANGE","Give forvalues a start and end",
            "A single number is not a range. For example, 1/10 visits 1 through 10. Use foreach for a list of values.",
            "",focus)
    elif len(parts)>1 and all(LITERAL.fullmatch(p) for p in parts):
        name=header[1]
        replacement="foreach "+name+" in "+" ".join(parts)+" {"
        title="Use foreach for this list"
        # Only compress an ascending sequence of ordinary integers. Preserve
        # sparse lists, repeats, decimals, leading zeros and their original order.
        if all(re.fullmatch(r"(?:0|-?[1-9][0-9]{0,8})",p) for p in parts) and all(
                int(v)==int(parts[0])+i for i,v in enumerate(parts)):
            span=parts[0]+"/"+parts[-1]
            replacement="forvalues "+name+" = "+span+" {"
            title="Use "+span+" or foreach"
        add(pos,"Error","FORLIST",title,
            "forvalues needs a range after =. To loop over the exact values, use foreach "+name+
            " in followed by a space-separated list. Replace the loop header only.",
            replacement if len(replacement)<=240 else "",focus)
    else:
        add(pos,"Error","FORRANGE","Check the numeric range",
            "Use first/last, first(step)last, first second to last, or first second : last. Use foreach for a list.",
            "",focus)
    return True


def display_styles(s,line,add):
    """Strings and comments have already been removed by statements()."""
    for match in STYLE.finditer(s):
        token=match[1]
        if token in STYLES:continue
        fix=next((w for w in ("text","result","error","input") if w.startswith(token.lower())), "")
        title="Use as text or as txt" if fix=="text" else ("Use as "+fix if fix else "Check the display style")
        add(line(match.start(1)),"Error","DSTYLE",title,
            "After as, display accepts text (or txt), result, error and input. Replace the style word only.",
            fix,token)


def one_edit(a,b):
    """One insertion, deletion, substitution or adjacent transposition."""
    if abs(len(a)-len(b))>1 or a==b:return False
    if len(a)>len(b):a,b=b,a
    i=next((j for j,x in enumerate(a) if x!=b[j]),len(a))
    if len(b)>len(a):return a[i:]==b[i+1:]
    return (a[i+1:]==b[i+1:] or
            (a[i:i+2]==b[i:i+2][::-1] and a[i+2:]==b[i+2:]))


def option_tokens(s):
    """Yield option words after a top-level comma, never in function arguments."""
    options=False
    depth=0
    for m in re.finditer(r"[\[\](),]|[A-Za-z_]\w*",s):
        part=m[0]
        if part in "([":depth+=1
        elif part in ")]":
            if not depth:return
            depth-=1
        elif depth:continue
        elif part==",":options=True
        elif options:
            i,j=m.span()
            if s[i-1] not in " \t," or (j<len(s) and s[j] not in " \t(,"):continue
            yield m


def check_options(s,cmd,db,line,add):
    """Incomplete help tables can suggest a correction, never reject a command."""
    if not hasattr(db,"option_specs") or "`" in s or "$" in s:return
    if cmd in ("export","import","estat","mi","graph","putdocx","collect"):
        head=re.match(r"^\w+\s+([a-z_]\w*)",s,re.I)
        if head:cmd+="_"+head[1].lower()
    specs=db.option_specs(cmd)
    if not specs:return
    for token in option_tokens(s):
        i,j=token.span()
        name=token[0].lower()
        if name in specs:
            # A few commands have alternatives for the same option. Keep
            # these as warnings and only match a spelled-out name.
            if specs[name][1] and (not re.match(r"\s*\(",s[j:]) or re.match(r"\s*\(\s*\)",s[j:])):
                add(line(i),"Warning","OPTARG","Check "+name+"()",
                    "The installed help for "+cmd+" shows "+name+" with an argument in parentheses.",
                    "",token[0])
            continue
        if not 5<=len(name)<=32 or any(x.startswith(name) for x in specs):continue
        close=[x for x in specs if len(x)>=5 and x[0]==name[0] and one_edit(x,name)]
        if len(close)==1:
            suggestion=close[0]
            add(line(i),"Warning","OPTSPELL","Did you mean "+suggestion+"?",
                "The installed help for "+cmd+" lists "+suggestion+". Check the spelling of "+token[0]+
                " and whether this command has other options.",suggestion,token[0])


def analyze(text,db):
    items=[]
    braces=[]
    programs=set()
    program=None
    defined={}
    preserved=None
    def add(n,*a):items.append(Finding(n,*a))
    for raw,starts,lines in statements(text,add):
        if not raw:continue
        if len(raw)>80000:
            add(lines[0],"Note","LIMIT","Long command","The statement exceeds 80,000 characters. It was skipped by local checks.")
            continue
        pre=PREFIX.match(raw)
        offset=pre.end() if pre else 0
        s=raw[offset:]
        if not s:continue
        def line(i=0):return lines[max(0,bisect_right(starts,offset+i)-1)]
        n=line()
        first=re.match(r"([A-Za-z_]\w*)(?=\s|$|[:;,])",s)
        word=first[1].lower() if first else ""
        cmd=ABBR.get(word,word)
        # Limit stateful warnings to simple uninterrupted straight-line code.
        # Never infer a dataset's contents, macro expansion or branches.
        guarded=bool(braces or program or pre or "`" in s or "$" in s)
        if guarded or cmd not in {"generate","replace","egen","drop","rename","merge","count","tabulate",
                                  "summarize","list","regress","assert","display","sort","format","label",
                                  "order","isid","codebook","describe","confirm","local","global","xtset","svyset"}:
            defined.clear()
        if guarded or cmd in ("if","foreach","while","forvalues","do","run","include"):
            preserved=None
        elif cmd=="preserve":
            if preserved:
                add(n,"Warning","PRESERVE","Data may already be preserved",f"A preserve appears on line {preserved} without an intervening restore. Verify that only one preservation is active.")
            preserved=n
        elif cmd=="restore":
            if not re.search(r",\s*preserve\b",s):preserved=None
        if cmd=="program":
            z=re.match(r"(?i)^program\s+(?:def(?:ine)?\s+)?([A-Za-z_]\w*)",s)
            if z and z[1].lower() not in ("dir","drop","list","define","def","properties","classutil"):
                programs.add(z[1].lower());program=n
        if cmd=="end":program=None
        if word and word not in db.all and word not in programs and word not in {"end","else","as","in","noisily","set","_on_colon_parse"}:
            if word in db.community:
                add(n,"Note","SSC","Check the package for "+word,"The catalogue lists "+", ".join(db.community[word])+". No matching help or ado name was found in the indexed folders. A custom path or loaded program may supply it.","which "+first[1])
            elif len(word)>2 and not (pre and "cap" in pre[0]):
                guess=db.typo(word)
                if guess:
                    add(n,"Warning","TYPO","Did you mean "+guess+"?","The command "+first[1]+" is absent from the local and community indexes. Check spelling or a custom command.",guess)
                elif len(word)>3 and not word.startswith("_"):
                    add(n,"Note","UNKNOWN","Unrecognized command "+first[1],"This could be a custom program, a continuation without ///, or a typo. Verify it in Stata.","which "+first[1])
        if cmd in ("local","global","macro") and s.count("`") and "'" not in s:
            add(n,"Warning","MACRO","Check the local macro","A local macro reference needs a closing straight apostrophe.")
        if word in DISPLAY_WORDS:display_styles(s,line,add)
        if NO_CHECK.match(s):continue
        if "," in s and word and cmd not in ("display","foreach","forvalues","if","while","program","syntax","args"):
            check_options(s,cmd,db,line,add)
        if not guarded and cmd=="drop" and not re.match(r"(?i)^drop\s+(if|in)\b",s):
            words=s.split()[1:]
            if all(re.fullmatch(VAR,w) for w in words):
                for w in words:defined.pop(w,None)
            else:defined.clear()
        if not guarded and cmd=="rename":
            ren=re.fullmatch(r"(?i)rename\s+("+VAR+r")\s+("+VAR+")",s)
            if ren:defined.pop(ren[1],None);defined[ren[2]]=n
            else:defined.clear()
        if "`" in s and s.count("`")>s.count("'") and re.search(r"`[A-Za-z_]",s):
            add(line(s.index("`")),"Warning","MACRO","Unclosed local reference","Use a backtick to open a local reference and an apostrophe to close it.")
        if cmd in ("sysuse","webuse","use") and "," in s:
            opts=s.index(",")+1
            pasted=re.search(r"(?i)(?<!\S)(clear[A-Za-z_]\w*)\b",s[opts:])
            if pasted:
                fragment=pasted[1]
                add(line(opts+pasted.start(1)),"Error","LOADOPT","Separate the code after clear",
                    f"{fragment} is not a valid option here. End the load command with clear and put the next calculation on its own line.","clear",fragment)
        for m in COMPARE.finditer(s):
            add(line(m.start(1)),"Error","EQ","Use == for comparison","A single = cannot test equality in a condition. Use two equal signs.","==",m[0])
        assign=ASSIGN.match(s)
        if assign:
            if not guarded and cmd in ("generate","egen") and assign[3]=="=" and assign[4].strip():
                name=assign[2]
                if name in defined:
                    add(n,"Warning","DUPVAR",name+" appears to exist already",
                        f"Line {defined[name]} created {name}. If that succeeded, a second generate will fail. Use replace only if you intend to overwrite it.")
                defined[name]=n
            if assign[3]=="==":
                add(line(assign.start(3)),"Error","ASSIGN","Use = for assignment","Use a single equal sign to assign the expression.","=")
            if not assign[4].strip():
                add(n,"Error","EXPR","Expression missing","Enter an expression after the equal sign or continue the statement with ///.")
        elif cmd in ("generate","replace","egen") and re.match(r"(?i)^\w+\s+"+TYPE+VAR+r"(?:\s+[^=]+)?$",s) and "=" not in s and not re.search(r"[\x60$]",s):
            add(n,"Warning","GEN","Check the assignment","Expected a variable name followed by = and an expression.")
        bad_range=re.match(r"(?i)^forv\w*\s+("+VAR+r")\s+(in|of)\b",s) if cmd=="forvalues" else None
        if bad_range:
            name=bad_range[1]
            add(line(bad_range.start(2)),"Error","FORIN","Use = and a range with forvalues",
                "Write = before a numeric range such as 1/10. For a list, start with foreach "+name+
                " in followed by the values. End the header with { and put the body on the next line.",
                "",bad_range[0])
        elif cmd=="forvalues" and range_problem(s,line,add):
            pass
        elif cmd in ("foreach","forvalues") and "{" not in s and "`" not in s.split()[-1]:
            add(n,"Error","LOOP","Missing opening brace","End the loop header with { and put the body on the next line.","{")
        if word=="foreach" and not any(c in s for c in ("`","$")):
            each=re.match(r"(?i)^foreach\s+\S+\s+(of|in)(?:\s+|$)",s)
            if not each:
                add(n,"Error","EACH","Malformed foreach header","Specify a local name, then in or of and the list.")
            elif each[1].lower()=="of":
                body=s[each.end():].partition("{")[0].split()
                if not body or (body[0]!="~" and body[0] not in EACH_TYPES):
                    add(line(each.end()),"Error","EACHTYPE","Check the list type after of",
                        "Use local, global, varlist, newlist or numlist after of. For literal items use in.",
                        "",body[0] if body else "of")
                elif len(body)==1 and body[0][:3] in ("loc","glo"):
                    add(line(each.end()),"Error","EACHNAME","Supply the macro name",
                        "After of local or of global, supply the name of the macro holding the list.","",body[0])
        if word=="merge":
            if not guarded and re.match(r"(?i)^merge\s+[m1]:[m1]\b",s) and re.search(r"(?i)\busing\b",s) and not re.search(r"(?i)\bnog(?:en(?:erate)?)?\b",s):
                ind=re.search(r"(?i)\bgen(?:erate)?\s*\(\s*("+VAR+r")\s*\)",s)
                name=ind[1] if ind else "_merge"
                if name in defined:
                    add(n,"Warning","MERGEVAR","Check the merge indicator",
                        f"Line {defined[name]} may already have created {name}. Check the earlier merge and use a distinct generate() name for this one.")
                defined[name]=n
            if re.match(r"(?i)^merge\s+m:m\b",s):
                add(n,"Warning","MERGE","Check a many-to-many merge","Stata pairs observations in sequence within each key. Check isid and determine whether 1:1, 1:m or m:1 fits. Use joinby only for all pairs.")
            if re.match(r"(?i)^merge\s+[m1]:[m1]\b",s) and not re.search(r"(?i)\busing\b|[\x60$]",s):
                add(n,"Error","USING","Missing using file","A merge needs a using data file after the key variables.")
        if re.match(r"(?i)^dup(?:licates)?\s+drop\s+[^,]+,\s*force\b",s):
            add(n,"Warning","DUP","Different records may be dropped","Inspect differences outside the key before keeping one row per group.")
        if cmd=="summarize" and "," in s:
            opts=set(s.split(",",1)[1].lower().split())
            if opts.intersection(("d","de","det","deta","detai","detail")) and "meanonly" in opts:
                add(n,"Error","SUMOPT","Incompatible summary options","Choose either detail or meanonly. They cannot be combined.")
        if cmd=="regress" and "," in s:
            opts=s.split(",",1)[1]
            if re.search(r"(?i)\bvce\s*\(",opts) and re.search(r"(?i)(?:^|\s)(?:robust\b|cluster\s*\()",opts):
                add(n,"Warning","VCE","Check the variance options","Specify one variance estimator. For clustered standard errors use vce(cluster groupvar) with your grouping variable.")
        if cmd=="reshape" and re.match(r"(?i)^reshape\s+(?:wide|long)\s+\S+",s) and "," in s and not guarded:
            if not re.search(r"(?i)\bi\s*\(",s.split(",",1)[1]):
                add(n,"Warning","RESHAPE","Check the reshape identifier","For a new reshape specification, supply i() with the variables that identify a record in wide form.")
        if (re.search(r"(?i)\b(?:if|while|assert)\s+",s) or assign) and "|" not in s:
            for m in RISK.finditer(s):
                var=m[1]
                if var in GUARDED or _guard(var).search(s):continue
                add(line(m.start()),"Warning","MISS","Missing values pass this test",
                    f"Stata treats a missing {var} as larger than any finite number. Decide whether to exclude it or leave the result missing.",
                    m[0]+f" & !missing({var})",m[0])
        if re.search(r"(?i)\s+if\s*$",s):add(n,"Error","IF","Incomplete if qualifier","A condition must follow if.")
        if re.search(r"\b(?:if|while)\s+[^,]*?(?:==|!=|>=|<=|~=|>|<|&|\|)\s*$",s):
            add(n,"Error","OP","Incomplete condition","The comparison or logical operator needs a right-hand expression.")
        if re.search(r"(?<![=!~<>])===(?!=)|=>|=<",s):
            add(n,"Warning","OPERATOR","Check this operator","Use ==, >= or <= as appropriate in a Stata expression.")
        stack=[]
        control=BLOCK.match(s) or (pre and s.startswith("{"))
        for token in re.finditer(r"[(){}\[\]]",s):
            c=token[0];i=token.start()
            if c=="{" and control:
                braces.append(line(i))
                if s[i+1:].strip():add(line(i),"Error","INLINE","Move the body to the next line","The opening brace must end the control statement.")
            elif c=="}" and (i==0 or control):
                if braces:braces.pop()
                else:add(line(i),"Error","CLOSE","Unmatched closing brace","Check the preceding loop or condition.")
                if i==0 and s[1:].strip():add(line(i),"Error","AFTER","Keep } on its own line","Start the next command, including else, on a separate line.")
            elif c in "([":
                stack.append((c,line(i)))
            elif c in ")]":
                if not stack or stack[-1][0] != {")":"(","]":"["}[c]:
                    add(line(i),"Error","PAIR","Unmatched "+c,"Check the order of brackets and parentheses.")
                    if stack:stack.pop()
                else:stack.pop()
        for c,lineno in stack:
            want=")" if c=="(" else "]"
            add(lineno,"Error","PAIR","Missing "+want,"The opening "+c+" has no matching closer in this command. Use /// if the command continues on the next line.",want)
    for n in braces:add(n,"Error","OPEN","Missing closing brace","Close the block with } on its own line.","}")
    if program:add(program,"Warning","END","Check the program definition","No matching end was found before the end of the file.","end")
    return sorted(items,key=lambda f:f.line)


def safe_completion(doc,suffix):
    if not doc.caret or not isinstance(suffix,str) or not suffix.strip() or len(suffix)>180 or not suffix.isprintable():
        return ""
    part=doc.prefix.lstrip()
    if len(part)>300 or part.startswith("*") or "//" in part or "/*" in part or part.count('"')%2:return ""
    if len(part)>=3 and suffix.lower().startswith(part.lower()):return ""
    if re.search(r"(?i)(?:^|[\s:])(?:!|shell\b|winexec\b|xshell\b|erase\b|rm\b|rmdir\b|exit\b|clear\s+all\b|discard\b|doai\b|save\b.+,\s*replace|python\b|mata\b|run\b|do\s+|net\s+install|ssc\s+install)",part+suffix):
        return ""
    return suffix


def predict(doc,db):
    if not doc.caret or not doc.start or len(doc.prefix)>240:return ""
    portion=doc.text[max(0,doc.start-32000):doc.start]
    history=[s.strip() for s in portion.replace("\r\n","\n").replace("\r","\n").split("\n")[:-1]
             if s.strip() and not s.strip().startswith(("*","//"))]
    last=history[-1] if history else ""
    part=doc.prefix.lstrip()
    if last.endswith("///") or last.startswith("#delimit ;") or "/*" in last:return ""
    options=[]
    if re.match(r"(?i)^(?:use|sysuse|webuse|import\s+(?:excel|delimited)|odbc\s+load)\s+",last):options.append("describe")
    if re.match(r"(?i)^merge\s+",last) and not re.search(r"(?i)\bnog(?:en(?:erate)?)?\b",last):
        name=re.search(r"(?i)\bgen(?:erate)?\s*\(\s*(\w+)",last)
        options.append("tabulate "+(name[1] if name else "_merge")+", missing")
    m=ASSIGN.match(last)
    if m and m[3]=="=" and m[4] and m[1].lower() not in ("scalar","local"):
        boolean=re.search(r'[<>]|[=!~]=|^inlist\(|^inrange\(|^missing\(|^"',m[4]) or re.match(r"^\w+\s+str",last)
        options.append(("tabulate "+m[2]+", missing") if boolean else "summarize "+m[2])
    for pat,out in [(r"(?:reg|regress)\s+","estat vif"),(r"(?:logit|logistic|probit)\s+","margins, dydx(*)"),
                    (r"xtset\b","xtdescribe"),(r"(?:keep|drop)\s+if\s+","count"),(r"describe$","summarize")]:
        if re.match(pat,last,re.I):options.append(out)
    each=re.match(r"(?i)^foreach\s+(\w+)\s+of\s+varlist\b.*\{$",last)
    if each:options.append("summarize `"+each[1]+"'")
    if len(part)>=2:
        options.extend(("summarize ","generate ","replace ","regress ","tabulate ","describe","codebook ","misstable summarize ",
                        "bysort ","foreach ","forvalues ","estimates store ","estimates table ","egen ","duplicates report ",
                        "confirm variable ","label variable ","label define ","label values ","merge ","collapse ","keep if ",
                        "drop if ","preserve","restore","assert ","isid ","list ","count if ","logit ","margins, dydx(*)",
                        "predict ","xtset ","xtreg ","rename ","order ","capture ","quietly ","import delimited ","export excel "))
    for option in options:
        if option.lower().startswith(part.lower()) and len(option)>len(part):
            return safe_completion(doc,option[len(part):])
    if len(part)>=3 and re.fullmatch(VAR,part):
        candidates=[x for x in db.suggested if x.startswith(part.lower()) and x!=part.lower()]
        if candidates:
            word=min(candidates,key=len)
            name=db.ado.get(word,("",word))[1]
            return safe_completion(doc,name[len(part):]+" ")
    m=re.search(r"\s+("+VAR+r")$",part)
    if m:
        prefix=m[1]
        for old in reversed(history[-150:]):
            v=re.match(r"(?i)^(?:gen(?:erate)?|egen|replace|tab(?:ulate)?|su(?:m(?:marize)?)?|reg(?:ress)?|isid|label\s+variable)\s+"+TYPE+"("+VAR+r")\b",old)
            if v and v[1].startswith(prefix) and len(v[1])>len(prefix):return safe_completion(doc,v[1][len(prefix):])
    return ""
