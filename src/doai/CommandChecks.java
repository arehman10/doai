package doai;

import java.util.*;
import java.util.regex.*;

/** Recognize repeats only at the command boundary, after the Stata lexer has
 * masked strings and comments. No data or Stata commands are needed here. */
final class CommandChecks {
    private static final Set<String> VARLIST=Set.of(
        "browse","edit","ed","list","li","lis","summarize","tabulate","tab1","tab2","tabstat",
        "describe","codebook","inspect","regress","xtreg","logit","logistic","probit","poisson",
        "areg","ivregress","qreg","reghdfe","correlate","cor","corr","pwcorr","mean","total",
        "proportion","ttest","histogram","scatter","sort","gsort","order","keep","drop","isid",
        "compress","destring","tostring","xtset","tsset","xtdescribe","assert");
    private static final Set<String> STRICT=Set.of("count","preserve","restore","clear","cls");
    private static final Set<String> COPY=Set.of("count","generate","egen","replace","clonevar","scalar");
    private static final Set<String> MODELS=Set.of("regress","xtreg","logit","logistic","probit","poisson","areg","qreg","reghdfe");
    private static final Set<String> ASSIGNMENTS=Set.of("generate","egen","replace","clonevar","scalar");
    private static final Pattern STRUCTURE=Pattern.compile(
        "(?i)(?:est(?:i(?:m(?:a(?:t(?:e(?:s)?)?)?)?)?)?\\s++(?:store|restore|table|stats|dir|drop|save|use|clear|replay)\\b"
        +"|merge\\s++[1m]:[1m]\\b|append\\s++using\\b|reshape\\s++(?:long|wide)\\b"
        +"|forv(?:a(?:l(?:u(?:e(?:s)?)?)?)?)?\\s++[a-z_]\\w*+\\s*+=|foreach\\s++[a-z_]\\w*+\\s++(?:in|of)\\b)");
    private static final Pattern AFTER_REPEAT=Pattern.compile(
        "(?i)\\s++(?:(?:str(?:\\d+|L)|double|long|float|int|byte)\\s+)?[a-z_]\\w*+(?::[a-z_]\\w*+)?\\s*+=");
    private static final Pattern PREFIX_TWICE=Pattern.compile(
        "(?i)("+Checks.SIMPLE_PREFIX+")(?:\\s*+:\\s*+|\\s++)(\\1)(?=\\s|:|$)");
    private static final Pattern INPUT=Pattern.compile("(?i)\\binp(?:u(?:t)?)?\\s++([^,]+)");
    private static final Pattern NAME=Pattern.compile("[a-zA-Z_]\\w{0,31}+");
    private static final Pattern RENAME=Pattern.compile("(?i)ren(?:a(?:m(?:e)?)?)?\\s+([a-z_]\\w*)\\s+([a-z_]\\w*)");
    private static final Pattern OUTPUT=Pattern.compile("(?i)\\bgen(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*([a-z_]\\w*)\\s*\\)");
    private static final Pattern PREDICT=Pattern.compile("(?i)^predict\\s+(?:(?:byte|int|float|long|double)\\s+)?([a-z_]\\w*)\\b");
    private static final Pattern SUMMARY_TARGET=Pattern.compile(
        "\\s++([a-zA-Z_]\\w{0,31}+)(?:\\s++if(?:\\s++|(?=\\())([^,]++))?(?:\\s*+,\\s*+(?:detail|meanonly))?");
    private static final Pattern SINGLE_EQ=Pattern.compile("(?<![=!~<>])=(?!=)");
    private static final Pattern INCOMPLETE_VALUE=Pattern.compile("^(?:[,=<>*/^&|]|(?:if|in)\\b)|[-+*/^&|<>=](?:$|\\s++(?:if|in)\\b|\\s*+,)");
    private static final Pattern SIMPLE=Pattern.compile("(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+");
    private static final Pattern SET_OBS=Pattern.compile("set\\s++obs\\s++[0-9]++");
    private static final Pattern RELEASE=Pattern.compile("restore\\s*+,\\s*+not");
    static boolean releases(String s){return RELEASE.matcher(s).matches();}

    /** Relative positions only. Cached statements must never retain a decision
     * about variables or a copy of a previous draft's text. */
    static final class Repeat {
        final int offset;
        final String token;
        final boolean certain,variable;
        Repeat(int offset,String token,boolean certain,boolean variable){
            this.offset=offset;this.token=token;this.certain=certain;this.variable=variable;
        }
    }
    static Repeat prefix(String key,int at){
        Matcher m=PREFIX_TWICE.matcher(key).region(at,key.length());
        return m.lookingAt()?new Repeat(m.start(2),m.group(2),false,false):null;
    }
    static Repeat repeat(String body,String name,String cmd){
        int n=name.length();
        if(n==0||body.length()<=n||!Character.isWhitespace(body.charAt(n)))return null;
        int at=n+1;
        while(at<body.length()&&Character.isWhitespace(body.charAt(at)))at++;
        if(at==body.length())return null;
        int end=at+n;
        boolean same=body.regionMatches(true,at,name,0,n)
            &&(end==body.length()||Character.isWhitespace(body.charAt(end))||body.charAt(end)==',');
        if(ASSIGNMENTS.contains(cmd)){
            // "gen gen = 1" is legal. Require a separate assignment target
            // before deciding that the second command really is redundant.
            if(!same){
                if(!cmd.equals("generate")||Character.toLowerCase(body.charAt(at))!='g')return null;
                end=at;
                while(end<body.length()&&Character.isLetter(body.charAt(end)))end++;
                if(end-at>8||!Library.command(body.substring(at,end)).equals(cmd))return null;
            }
            if(same&&end==body.length())return new Repeat(at,body.substring(at,end),false,false);
            if(!AFTER_REPEAT.matcher(body).region(end,body.length()).lookingAt())return null;
            return new Repeat(at,body.substring(at,end),true,false);
        }
        if(!same)return null;
        if(STRICT.contains(cmd)||STRUCTURE.matcher(body).region(at,body.length()).lookingAt())
            return new Repeat(at,body.substring(at,end),true,false);
        if(VARLIST.contains(cmd))return new Repeat(at,body.substring(at,end),false,true);
        return null;
    }

    // Positive evidence from this draft only. An unseen variable may still
    // exist, so absence of a declaration can justify at most a warning.
    private final Set<String> possible=new HashSet<>();
    private Set<String> preserved;
    void reset(){possible.clear();preserved=null;}
    private void remember(String v){
        if(VARLIST.contains(Library.command(v)))possible.add(v);
    }
    void input(String line){
        Matcher in=INPUT.matcher(line);
        if(in.find()){
            Matcher word=NAME.matcher(in.group(1));
            while(word.find())remember(word.group());
        }
    }
    void observe(String cmd,String s,String target,Guards.Note note,boolean uncertain){
        // A failed capture or a skipped branch cannot establish a new column.
        if(uncertain)switch(cmd){
            case "generate":case "egen":case "replace":case "clonevar":case "predict":
            case "encode":case "decode":case "destring":case "tostring":return;
            case "rename":possible.clear();return;
            case "preserve":case "restore":reset();return;
        }
        observe(cmd,s,target,note);
    }
    private void forget(String v){
        if(possible.isEmpty())return;
        if(!NAME.matcher(v).matches())possible.clear();
        else if(!possible.remove(v))possible.removeIf(name->name.startsWith(v));
    }
    void observe(String cmd,String s,String target,Guards.Note note){
        if(target!=null){remember(target);return;}
        switch(cmd){
            case "generate":case "egen":case "replace":case "clonevar":{
                var a=note.assign();
                if(a!=null&&a.sign.equals("="))remember(a.target);
                break;
            }
            case "rename":case "ren":case "rena":case "renam":{
                Matcher m=RENAME.matcher(s);
                if(m.matches()){forget(m.group(1));remember(m.group(2));}
                else possible.clear();
                break;
            }
            case "predict":{
                Matcher m=PREDICT.matcher(s);if(m.find())remember(m.group(1));break;
            }
            case "encode":case "decode":case "destring":case "tostring":{
                Matcher m=OUTPUT.matcher(s);if(m.find())remember(m.group(1));break;
            }
            case "drop":case "keep":{
                if(possible.isEmpty())break;
                String[] parts=Rx.split(s,"\\s+");
                if(parts.length<2||parts[1].equals("if")||parts[1].equals("in"))break;
                if(cmd.equals("keep"))possible.retainAll(Arrays.asList(parts).subList(1,parts.length));
                else if(parts[1].equals("_all"))possible.clear();
                else for(int i=1;i<parts.length&&!possible.isEmpty();i++)forget(parts[i]);
                break;
            }
            case "preserve":preserved=new HashSet<>(possible);break;
            case "restore":
                if(releases(s)){preserved=null;break;}
                possible.clear();
                if(preserved!=null)possible.addAll(preserved);
                if(!ProgramUse.retains(s))preserved=null;
                break;
            case "clear":case "use":case "us":case "u":case "webuse":case "sysuse":
            case "import":case "infile":case "infix":case "insheet":case "reshape":
            case "collapse":case "contract":case "do":case "run":case "include":
            case "frame":case "program":case "end":possible.clear();break;
            default:break;
        }
    }
    /** Only a single explicit summary target can earn a copyable correction.
     * An unseen operand may be a name or a unique prefix. Require a complete,
     * short history from clear, and stop at the first unknown change to the data. */
    private static final class Summary {
        final String field,cause;
        final boolean unresolved,incomplete;
        Summary(Checks c,String field,String filter,Expression test){
            this.field=field;
            if(test==null||filter.indexOf('/')<0){cause=null;unresolved=false;incomplete=false;return;}
            List<Expression> seen=new ArrayList<>(),open=new ArrayList<>();
            var cutoffs=SelectionChecks.ratioCutoffs(test);
            for(var entry:cutoffs.divisors.entrySet()){
                int status=c.unknown("observed zero "+entry.getKey());
                if(status==Values.INPUT_LOSS)seen.add(entry.getValue());
                else if(status!=Values.INPUT_SAFE)open.add(entry.getValue());
            }
            // A later term can establish a zero even if the first is unresolved.
            List<Expression> causes=seen.isEmpty()?open:seen;
            unresolved=seen.isEmpty()&&!open.isEmpty();
            // A skipped test can hide a risk even when every mapped divisor is safe.
            incomplete=seen.isEmpty()&&!cutoffs.complete;
            cause=causes.isEmpty()?null:SelectionChecks.ratioCause(c,filter,causes);
        }
    }
    private static Summary summaryTarget(Checks c,String key,int from,String token){
        Matcher selected=SUMMARY_TARGET.matcher(key).region(from,key.length());
        if(!selected.matches())return null;
        Set<String> needed=new HashSet<>();
        String filter=selected.group(2);
        Expression test=null;
        if(filter!=null){
            // The expression reader normalizes a mistyped = to ==. A copy would
            // preserve the typo, or silently retain observations with missing flags.
            test=Expression.all(filter);
            if(SINGLE_EQ.matcher(filter).find()||!selector(test,needed)
                ||!test.holds(true,v->false).containsAll(needed))return null;
        }
        String target=selected.group(1);
        if(target.equals("if")||target.equals("in")||target.equals("_all"))return null;
        Checks.Item here=c.items().get(c.at());
        if(here.inProgram||here.syntax().macro||!SIMPLE.matcher(here.syntax().head).matches())return null;
        boolean found=false;
        for(int i=c.at()-1;i>=0&&i>=c.at()-128;i--){
            Checks.Item item=c.items().get(i);
            if(item.foreign||item.inProgram||item.key.length()>4096||here.pos-item.pos>80000)return null;
            Checks.Parsed p=item.syntax();
            if(p.macro||p.braces||!p.head.isEmpty())return null;
            if(p.body.equals("clear")||p.body.equals("clear all")){
                if(!found||!needed.isEmpty())return null;
                return new Summary(c,target,filter,test);
            }
            if(p.command.equals("order")||SET_OBS.matcher(p.body).matches())continue;
            if(!p.command.equals("generate")||p.variable==null||p.variable.startsWith(token))return null;
            if(needed.remove(p.variable)&&!numericTarget(p.note.assign()))return null;
            if(p.variable.equals(target)){
                if(found||!numericTarget(p.note.assign()))return null;
                found=true;
            }
        }
        return null;
    }
    // A parsed if expression can still name a missing variable, even the putative duplicate.
    private static boolean selector(Expression x,Set<String> needed){
        if(x==null||x.kind==Expression.Kind.UNKNOWN||x.kind==Expression.Kind.TEXT)return false;
        if(x.kind==Expression.Kind.COMPARE&&(x.parts.get(0).logical()||x.parts.get(1).logical()))return false;
        if(x.kind==Expression.Kind.CALL&&(!(x.text.equals("missing")||x.text.equals("mi"))||x.parts.isEmpty()))return false;
        if(x.kind==Expression.Kind.NAME&&!x.text.equals("_n")&&!x.text.equals("_N"))needed.add(x.text);
        for(Expression child:x.parts)if(!selector(child,needed))return false;
        return true;
    }
    private static boolean numericTarget(Guards.Assignment a){
        if(a==null)return false;
        if(!a.type.isEmpty())return !a.type.startsWith("str");
        Expression x=a.result();
        // Stata also joins strings with +. Look for numeric evidence in the sum.
        while(x!=null&&x.kind==Expression.Kind.SUM&&x.text.equals("+"))x=x.parts.get(0);
        if(x==null)return false;
        switch(x.kind){
            case NAME:return x.text.equals("_n")||x.text.equals("_N");
            case CALL:return Set.of("real","mod","round","runiform","rnormal","int").contains(x.text);
            case TEXT:case UNKNOWN:return false;
            default:return true;
        }
    }
    private static String varlistAdvice(String command,String token,String target){
        String keep="Keep "+token+" if it names or abbreviates a variable. ";
        if(target!=null)return keep+"Only remove the second "+token+" if you confirm that "+target+" alone is intended.";
        if(MODELS.contains(command))return keep+"Confirm the intended outcome and spell out "+command+" and the outcome name. Deleting "+token+" can change the model.";
        if(command.equals("summarize"))return keep+"Confirm the intended field and spell out summarize and the variable name. Omitting the field can change r(mean).";
        return keep+"Confirm the intended variable and write its full name before changing this command.";
    }
    private static final String WHOLE=" The suggestion replaces the whole command.";
    static Finding withoutCopy(Finding f){
        return new Finding(f.line,f.start,f.end,f.level,f.code,f.title,f.detail.replace(WHOLE,""),"");
    }
    // A generated input can receive a literal missing code on one branch,
    // even when the source of an arbitrary formula would be uncertain.
    private static boolean writesMissing(Expression e){
        if(e==null)return false;
        if(e.kind==Expression.Kind.MISSING)return true;
        if(e.kind!=Expression.Kind.CALL||!e.text.equals("cond"))return false;
        for(int i=1;i<e.parts.size();i++)if(writesMissing(e.parts.get(i)))return true;
        return false;
    }
    // These commands leave both the data and row order intact. A count or
    // summary may still change returned results. Do not use this for r().
    static final int HISTORY_WRITES=16;
    private static final Pattern NUMERIC_DISPLAY=Pattern.compile("[\\s0-9.+*/()^-]++");
    private static final Pattern COUNT_QUALIFIER=Pattern.compile("\\s++(?:if|in)\\b");
    static boolean readOnly(Checks.Parsed p){
        switch(p.command){
            case "count":case "summarize":case "list":case "display":break;
            default:return false;
        }
        if(p.macro||p.braces||p.repeat!=null||p.head.length()>16||!p.body.startsWith(p.name))return false;
        if(!p.head.isEmpty()){
            String prefix=p.head.strip();
            if(prefix.length()<3||!"quietly".startsWith(prefix))return false;
        }
        int start=p.name.length(),end=p.body.length();
        if(p.command.equals("display"))return end<=256&&NUMERIC_DISPLAY.matcher(p.body).region(start,end).matches();
        if(p.command.equals("count")&&end>start&&!COUNT_QUALIFIER.matcher(p.body).region(start,end).lookingAt())return false;
        return p.body.indexOf('~')<0&&p.body.indexOf(';')<0&&p.body.indexOf(':')<0;
    }
    static int previousWrite(Checks c,int before){
        return before<=0?-1:c.items().get(before).previousWrite;
    }
    // Padding can make a parsed assignment wider than a history window.
    // Keep the existing statement and its source offsets.
    static boolean paddedAssignment(Checks.Item item){
        if(item.foreign||item.inProgram)return false;
        Checks.Parsed p=item.syntax();
        if(!p.head.isEmpty()||p.macro||p.braces||p.repeat!=null||!p.body.startsWith(p.name)
            ||!p.command.equals("generate")&&!p.command.equals("replace"))return false;
        Guards.Assignment a=p.note.assign();
        return a!=null&&a.sign.equals("=")&&!a.type.startsWith("str")&&a.result()!=null
            &&(!a.some()||a.ranged()||a.where()!=null);
    }
    private static final Pattern LOCAL=Pattern.compile(
        "loc(?:a(?:l)?)?\\s++([A-Za-z_]\\w{0,30}+)(?:\\s*+(=)\\s*+|\\s++)([^:;{}]{1,512}+)");
    private static final Pattern NUMBER=Pattern.compile(
        "[+-]?(?:[0-9]{1,15}+(?:\\.[0-9]{0,15}+)?|\\.[0-9]{1,15}+)(?:[eE][+-]?[0-9]{1,2}+)?+");
    private static final Pattern MAY_MISS=Pattern.compile(
        "\\.[a-z]?|[A-Za-z_]\\w{0,31}+\\s*+\\[\\s*+[1-9]\\d{0,8}+\\s*+\\]");
    private static boolean literalLocal(String body){
        Matcher m=LOCAL.matcher(body);
        if(!m.matches())return false;
        String value=m.group(3);
        return NUMBER.matcher(value).matches()||Rx.matches(value,"\\.[a-z]?");
    }
    private static String quotedLocal(Checks c,int i){return quotedLocal(c,i,false);}
    private static String quotedLocal(Checks c,int i,boolean allowEmpty){
        Checks.Item item=c.items().get(i);
        int marker=item.key.indexOf('~');
        return marker<0||marker!=item.key.lastIndexOf('~')?null:c.quotedLiteral(item.pos+marker,allowEmpty);
    }
    private static boolean literalBranch(Checks c,int i){
        Matcher local=LOCAL.matcher(c.items().get(i).key);
        if(!local.matches())return false;
        String value=ungroup(local.group(3));
        if(value.equals("~")){
            String literal=quotedLocal(c,i);
            if(literal==null)return false;
            value=ungroup(literal.strip());
        }
        return NUMBER.matcher(value).matches()||Rx.matches(value,"\\.[a-z]?");
    }
    private static final Pattern COPY_NAME=Pattern.compile("clonevar\\s++([A-Za-z_]\\w{0,31}+)\\s*+=\\s*+([A-Za-z_]\\w{0,31}+)");
    private static final Pattern LABEL=Pattern.compile("label\\s++variable\\s++[A-Za-z_]\\w{0,31}+\\s++~");
    private static boolean plainWrite(Checks.Parsed p){
        return p.repeat==null&&!p.braces&&!p.macro&&p.body.startsWith(p.name)
            &&(p.head.isEmpty()||Rx.matches(p.head,"qui(?:e(?:t(?:l(?:y)?)?)?)?\\s++"));
    }
    private static final Pattern DEFINITION=Pattern.compile(
        "program\\s++(?:de(?:f(?:i(?:n(?:e)?)?)?)?\\s++)?([A-Za-z_]\\w{0,31}+)");
    // A block is transparent to the data history only when its entire
    // body is one literal local assignment. A runtime test does not pick
    // a binding for us, even when the environment here looks familiar.
    private static final Pattern LOCAL_IF=Pattern.compile(
        "if\\s++(0|1|(?:c\\([A-Za-z_]\\w{0,31}+\\)|[A-Za-z_]\\w{0,31}+)\\s*+(?:==|!=|>=?|<=?)\\s*+[+-]?[0-9]{1,12}+)\\s*+\\{");
    /** Names belong to one scope. Data can pass into a simple immediately
     * invoked program, but the caller's local bindings never do. */
    private static final class LocalHistory {
        final Checks c;
        final boolean data;
        final String[] fields;
        // Literal locals count against their own budget. They change
        // bindings in the current scope but cannot write observations.
        int at,remaining=HISTORY_WRITES,bindings=32;
        boolean body,optional;
        LocalHistory(Checks c,String... fields){
            this.c=c;this.fields=fields;data=fields.length>0;
            at=c.at();
            body=c.items().get(at).inProgram;
        }
        private boolean enters(String name){
            int i=c.at()+1;
            if(i+1>=c.items().size())return false;
            // Future commands have been scanned but do not yet have program flags.
            Checks.Item end=c.items().get(i),call=c.items().get(i+1);
            return !end.afterLimit&&!call.afterLimit&&!end.foreign&&!call.foreign
                &&end.key.equals("end")&&call.key.equals(name);
        }
        // An adjacent helper may use private literals or harmless numeric
        // computations. Do not carry caller state across unknown effects.
        private boolean leavesEvidence(Checks.Item item){
            if(item.foreign||item.key.length()>512)return false;
            if(literalLocal(item.key))return true;
            Checks.Parsed p=item.syntax();
            if(!p.head.isEmpty()||!plainWrite(p))return false;
            if(readOnly(p))return true;
            Matcher local=LOCAL.matcher(item.key);
            if(local.matches()&&local.group(2)!=null){
                Expression x=Expression.all(local.group(3));
                return x!=null&&SelectionChecks.arithmetic(x,0)&&x.strict().isEmpty();
            }
            // Creating a separate constant column cannot alter existing
            // operands. Never cross a write to a possible abbreviation.
            if(!p.command.equals("generate"))return false;
            Guards.Assignment a=p.note.assign();
            if(a==null||a.some()||!a.sign.equals("=")||a.type.startsWith("str")||a.result()==null
                ||a.result().kind!=Expression.Kind.NUMBER)return false;
            for(String field:fields)if(a.target.startsWith(field)||field.startsWith(a.target))return false;
            return true;
        }
        int previous(){
            optional=false;
            while(remaining-->0){
                int next=previousWrite(c,at);
                // The scanner resets the link after an inactive statement.
                // Cross only an intact, immediately preceding literal if 0.
                boolean inactive=next==-1&&at>=3;
                if(inactive)next=at-1;
                if(next<0)return -1;
                at=next;
                Checks.Item item=c.items().get(at);
                if(at>=2&&remaining>=2&&item.inProgram==body&&item.key.equals("}")&&!item.afterLimit
                    &&item.previousWrite==(inactive?-1:at-1)){
                    Checks.Item only=c.items().get(at-1),head=c.items().get(at-2);
                    Matcher condition=LOCAL_IF.matcher(head.key);
                    if(!head.foreign&&!only.foreign&&head.inProgram==body&&only.inProgram==body
                        &&only.previousWrite==at-2&&condition.matches()&&inactive==condition.group(1).equals("0")
                        &&literalBranch(c,at-1)){
                        at-=2;
                        remaining-=2;
                        if(data||inactive)continue;
                        optional=!condition.group(1).equals("1");
                        return at+1;
                    }
                }
                if(inactive)return -1;
                if(item.inProgram==body&&bindings>0&&literalLocal(item.key)){
                    bindings--;
                    remaining++;
                    if(data)continue;
                    return at;
                }
                if(body){
                    if(item.inProgram)return at;
                    Matcher head=DEFINITION.matcher(item.key);
                    if(!data||!head.matches()||!enters(head.group(1)))return -1;
                    body=false;
                    continue;
                }
                // A completed definition is inert. A call may be crossed
                // only after every body statement passes the same checks.
                String call=null;
                if(!item.inProgram){
                    int end=previousWrite(c,at);
                    if(end<0||!c.items().get(end).inProgram||!NAME.matcher(item.key).matches())return at;
                    call=item.key;
                    if(--remaining<0)return -1;
                    at=end;
                }
                if(!c.items().get(at).key.equals("end"))return -1;
                do{
                    if(--remaining<0||(at=previousWrite(c,at))<0)return -1;
                    item=c.items().get(at);
                    if(item.inProgram&&call!=null&&!leavesEvidence(item))return -1;
                }while(item.inProgram);
                Matcher head=DEFINITION.matcher(item.key);
                if(!head.matches()||call!=null&&!call.equals(head.group(1)))return -1;
            }
            return -1;
        }
    }
    // Distinguish an initialized zero without presuming that it is a
    // measurement or a placeholder. Never infer its meaning from the type.
    static boolean initialZero(Checks c,String target){
        LocalHistory history=new LocalHistory(c,target);
        for(int i;(i=history.previous())>=0;){
            Checks.Item item=c.items().get(i);
            if(item.foreign||item.key.length()>4096)return false;
            Checks.Parsed p=item.syntax();
            if(!plainWrite(p)||!p.command.equals("generate"))return false;
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("="))return false;
            if(!a.target.equals(target))continue;
            Expression x=a.result();
            return !a.some()&&!a.type.startsWith("str")&&x!=null&&x.kind==Expression.Kind.NUMBER&&x.value()==0;
        }
        return false;
    }
    /** Distinguish an evaluated number from a literal string that may be
     * empty or missing. Follow one alias for caution only. */
    private static final class Local {
        static final Local DOT=new Local(null,true), MAYBE=new Local(null,true), UNBOUND=new Local(null,false);
        static final Local MEASURED=new Local(null,false), INVALID=new Local(null,false);
        final String number;
        final boolean missing;
        Local(String number,boolean missing){this.number=number;this.missing=missing;}
    }
    // Peel a pair only when it encloses the entire token. In particular,
    // (a)+(b) and an incomplete closing delimiter are not literal groups.
    private static String ungroup(String value){
        for(int i=0;i<8&&value.startsWith("(")&&value.endsWith(")");i++){
            int depth=0;
            for(int k=1;k<value.length()-1;k++){
                char ch=value.charAt(k);
                if(ch=='(')depth++;
                if(ch==')'&&--depth<0)return value;
            }
            if(depth!=0)return value;
            value=value.substring(1,value.length()-1).strip();
        }
        return value;
    }
    private static boolean literalCalculation(Expression x,int depth){
        if(x==null||depth>8)return false;
        switch(x.kind){
            case NUMBER:return NUMBER.matcher(x.text).matches();
            case MISSING:return true;
            case SUM:case PRODUCT:case NEGATE:case QUOTIENT:
                for(Expression child:x.parts)if(!literalCalculation(child,depth+1))return false;
                return true;
            default:return false;
        }
    }
    private static Local binding(Checks c,int i,String name,Matcher local,boolean alias){
        String raw=local.group(3);
        boolean evaluated=local.group(2)!=null;
        String value=ungroup(raw);
        boolean quoted=value.equals("~");
        if(quoted){
            String literal=quotedLocal(c,i);
            if(literal==null)return Local.INVALID;
            raw=literal.strip();
            value=ungroup(raw);
            evaluated=false;
        }
        if(value.isEmpty()||!evaluated&&value.startsWith("+")||value.startsWith("="))return quoted?Local.INVALID:Local.UNBOUND;
        if(MAY_MISS.matcher(value).matches()){
            if(value.startsWith("."))return Local.DOT;
            // Evaluate a subscript only for a resolved assignment at the
            // point it ran. Text such as a quoted subscript expands later.
            String token=evaluated&&!alias?Values.localOperand(c,i,name):null;
            if(token==null)return Local.MAYBE;
            if(NUMBER.matcher(token).matches())return new Local(token,false);
            return Rx.matches(token,"\\.[a-z]?")?Local.DOT:Local.MAYBE;
        }
        if(NUMBER.matcher(value).matches())return alias?Local.MEASURED:new Local(value,false);
        if(evaluated&&value.startsWith("cond")&&writesMissing(Expression.all(value)))return Local.MAYBE;
        if(value.length()<=64){
            Expression x=Expression.all(value);
            if(evaluated&&x!=null&&x.kind==Expression.Kind.CALL&&x.parts.size()==1
                &&(x.text.equals("ceil")||x.text.equals("floor")||x.text.equals("int"))
                &&literalCalculation(x.parts.get(0),0)){
                double n=x.parts.get(0).value();
                if(Math.rint(n)==n&&Math.abs(n)<1e15)return new Local(Long.toString((long)n),false);
            }
            if(literalCalculation(x,0)){
                double n=x.value();
                if(!Double.isFinite(n))return Local.MAYBE;
                // Ungrouped text is interpolated before precedence is parsed.
                // Never substitute a computed scalar for that text.
                if(!alias&&(evaluated||!raw.equals(value))&&Math.rint(n)==n&&Math.abs(n)<1e15)
                    return new Local(Long.toString((long)n),false);
                return Local.MEASURED;
            }
        }
        if(quoted&&(!NAME.matcher(value).matches()||!localDeclared(c,value,value)))return Local.INVALID;
        return null;
    }
    // A different local can contain a plain quoted label or literal arithmetic.
    // Do not cross interpolated text, function calls or named expressions.
    private static boolean inertLocal(Checks c,int i,Matcher local){
        String raw=local.group(3);
        if(raw.equals("~")){
            String text=quotedLocal(c,i,true);
            if(text==null)return false;
            raw=text.strip();
            if(raw.isEmpty()||Rx.matches(raw,"[A-Za-z_][A-Za-z0-9_ ]*+"))return true;
        }
        if(raw.length()>64||!literalCalculation(Expression.all(raw),0))return false;
        Local x=binding(c,i,local.group(1),local,false);
        return x==Local.DOT||x!=null&&x.number!=null;
    }
    static String numericLocal(Checks c,String name){
        Local x=localValue(c,name);
        return x==null?null:x.number;
    }
    static boolean localZero(Checks c,String name){
        String number=numericLocal(c,name);
        return number!=null&&Double.parseDouble(number)==0;
    }
    static boolean localDot(Checks c,String name){
        return localValue(c,name)==Local.DOT;
    }
    static boolean localMissing(Checks c,String name){
        Local binding=localValue(c,name);
        return binding!=null&&binding.missing;
    }
    private static Local localValue(Checks c,String name){
        boolean alias=false;
        Local optional=null;
        LocalHistory history=new LocalHistory(c);
        for(int i;(i=history.previous())>=0;){
            Checks.Item item=c.items().get(i);
            if(item.foreign){
                if(item.key.length()<=4096&&INPUT.matcher(item.key).matches()&&item.key.indexOf('`')<0&&item.key.indexOf('$')<0)continue;
                break;
            }
            if(item.key.length()>4096&&!paddedAssignment(item))break;
            Checks.Parsed p=item.syntax();
            if(p.command.equals("args"))return Local.UNBOUND;
            Matcher local=LOCAL.matcher(p.body);
            if(local.matches()&&local.group(1).equals(name)&&!p.braces&&p.repeat==null
                &&(p.head.isEmpty()||plainWrite(p))){
                String value=local.group(3);
                if(value.startsWith("`")&&value.endsWith("'")&&NAME.matcher(value.substring(1,value.length()-1)).matches()){
                    if(alias)return Local.UNBOUND;
                    name=value.substring(1,value.length()-1);
                    alias=true;
                    continue;
                }
                Local x=binding(c,i,name,local,alias);
                if(optional!=null){
                    if(x==null||x==Local.UNBOUND||x==Local.INVALID)return Local.UNBOUND;
                    if(x!=Local.DOT||optional!=Local.DOT)
                        x=x.missing||optional.missing?Local.MAYBE:Local.MEASURED;
                }
                if(!history.optional)return x;
                if(x==null||x==Local.UNBOUND||x==Local.INVALID)return Local.UNBOUND;
                optional=x;
                continue;
            }
            if(!plainWrite(p))break;
            if(local.matches()&&(literalLocal(p.body)||inertLocal(c,i,local)))continue;
            if(p.command.equals("sort")||p.body.equals("clear")||LABEL.matcher(p.body).matches()
                ||COPY_NAME.matcher(p.body).matches()||RENAME.matcher(p.body).matches())continue;
            if(!paddedAssignment(item)&&!(p.command.equals("generate")&&!p.head.isEmpty()&&p.note.assign()!=null))break;
        }
        return alias||optional!=null?Local.UNBOUND:null;
    }
    // A literal scale cannot turn a missing operand into a measurement.
    private static String copiedField(Expression value){
        if(value==null)return null;
        if(value.kind==Expression.Kind.PRODUCT&&value.parts.size()==2){
            int i=value.parts.get(0).kind==Expression.Kind.NAME?0:1;
            Expression scale=value.parts.get(1-i);
            if(scale.kind!=Expression.Kind.NUMBER||!Double.isFinite(scale.value())||scale.value()==0)return null;
            value=value.parts.get(i);
        }
        return value.kind==Expression.Kind.NAME&&NAME.matcher(value.text).matches()?value.text:null;
    }
    // Require local declarations and a possible source of missing values.
    // A declaration before a new file proves nothing.
    static boolean declared(Checks c,String target,String input){
        return declared(c,target,input,c.evident(input));
    }
    // For a conditional advisory only. This proves the names were declared,
    // not that an unevaluated local contains a number.
    static boolean localDeclared(Checks c,String target,String input){
        return declared(c,target,input,true,Scope.LOCAL);
    }
    // Check current row evidence before walking prior declarations.
    // A possible gap does not establish that a selected row lost a value.
    static boolean possibleGap(Checks c,String target,String field){
        return c.unknown("input loss "+target+" "+field)==Range.OPEN
            &&c.unknown("recorded target "+target)!=Values.INPUT_SAFE
            &&(c.unknown(field)!=Range.NEVER||c.unknown("#"+field)!=Range.NEVER)
            &&!c.vague(target)&&!c.vague(field);
    }
    static boolean uncertainGap(Checks c,String target,String field){
        return possibleGap(c,target,field)&&declared(c,target,field,false,Scope.UNCERTAIN);
    }
    private enum Scope { PLAIN, LOCAL, UNCERTAIN }
    private static boolean declared(Checks c,String target,String input,boolean source){
        return declared(c,target,input,source,Scope.PLAIN);
    }
    private static boolean declared(Checks c,String target,String input,boolean source,Scope scope){
        boolean local=scope!=Scope.PLAIN;
        Set<String> needed=new HashSet<>(List.of(target,input));
        String origin=input;
        boolean replaced=false,targetWritten=false;
        LocalHistory history=local?new LocalHistory(c,target,input):null;
        for(int i=c.at(),n=0;n<HISTORY_WRITES;n++){
            i=local?history.previous():previousWrite(c,i);
            if(i<0)return false;
            Checks.Item item=c.items().get(i);
            if(!local&&item.inProgram||item.key.length()>4096&&!paddedAssignment(item))return false;
            if(item.foreign){
                Matcher in=INPUT.matcher(item.key);
                if(!in.lookingAt())return false;
                Matcher name=NAME.matcher(in.group(1));
                while(name.find())needed.remove(name.group());
                if(!needed.isEmpty())return false;
                // The input marker distinguishes a witnessed loss from an
                // excluded row. Unexamined cells retain the earlier evidence.
                int loss=c.unknown("input loss "+target+" "+input);
                return loss==Values.INPUT_LOSS||loss!=Values.INPUT_SAFE&&source;
            }
            Checks.Parsed p=item.syntax();
            if(local&&p.command.equals("local")&&(p.head.isEmpty()||plainWrite(p))&&!p.braces&&p.repeat==null&&p.body.length()<=512
                &&LOCAL.matcher(p.body).matches())continue;
            if(!plainWrite(p))return false;
            if(p.command.equals("sort")||literalLocal(p.body)||LABEL.matcher(p.body).matches())continue;
            // A row change can break alignment while retaining both
            // fields. Cross it only to qualify a possible overwrite.
            if(scope==Scope.UNCERTAIN){
                if(Rx.matches(p.body,"set\\s++obs\\s++[1-9]\\d{0,9}+|drop\\s++if\\s++.++"))continue;
                if(p.body.startsWith("drop ")){
                    String name=p.body.substring(5).strip();
                    if(NAME.matcher(name).matches()&&!name.startsWith("_")
                        &&!target.startsWith(name)&&!origin.startsWith(name))continue;
                }
            }
            Matcher rename=RENAME.matcher(p.body);
            if(local&&rename.matches()&&rename.group(2).equals(input)&&!replaced&&origin.equals(input)){
                if(rename.group(1).equals(target))return false;
                needed.remove(input);
                origin=rename.group(1);
                needed.add(origin);
                continue;
            }
            Matcher clone=COPY_NAME.matcher(p.body);
            if(clone.matches()&&origin.equals(input)&&clone.group(1).equals(input)&&!replaced){
                if(clone.group(2).equals(target)||clone.group(2).equals(input))return false;
                needed.remove(input);
                origin=clone.group(2);
                needed.add(origin);
                continue;
            }
            Guards.Assignment a=p.note.assign();
            if(p.command.equals("generate")&&p.variable!=null)needed.remove(p.variable);
            else if(p.command.equals("generate")&&!p.head.isEmpty()&&a!=null&&a.sign.equals("="))needed.remove(a.target);
            else if(!p.command.equals("replace"))return false;
            // A full write of plain missing leaves no recorded value to lose.
            if(!targetWritten&&a!=null&&a.target.equals(target)){
                if(!a.some()&&a.result()!=null&&a.result().kind==Expression.Kind.MISSING&&a.result().text.equals("."))return false;
                targetWritten=true;
            }
            if(!source&&!replaced&&a!=null&&a.target.equals(origin)){
                Expression value=a.result();
                String copied=copiedField(value);
                // A complete copy freezes its source at this point.
                // Follow one such name only, ignoring later source changes.
                if(origin.equals(input)&&p.command.equals("generate")&&!a.some()&&!a.type.startsWith("str")
                    &&copied!=null&&!copied.equals(input)&&!copied.equals(target)){
                    origin=copied;
                    needed.add(origin);
                }else{
                    source=a.some()&&p.command.equals("generate")||writesMissing(value);
                    replaced=!a.some();
                }
            }
            if(needed.isEmpty())return source;
        }
        return false;
    }
    // A conjunction needs just one proof. Every alternative must have one.
    // Broader missing tests can admit extended codes worth preserving.
    static boolean plainTarget(Guards.Assignment a,Expression test,int depth){
        if(depth>12)return false;
        if(test.kind==Expression.Kind.AND){
            for(Expression part:test.parts)if(plainTarget(a,part,depth+1))return true;
            return false;
        }
        if(test.kind==Expression.Kind.OR){
            for(Expression part:test.parts)if(!plainTarget(a,part,depth+1))return false;
            return true;
        }
        if(test.kind!=Expression.Kind.COMPARE||!test.text.equals("=="))return false;
        Expression left=test.parts.get(0),right=test.parts.get(1);
        boolean direct=left.kind==Expression.Kind.NAME;
        Expression name=direct?left:right,dot=direct?right:left;
        return name.kind==Expression.Kind.NAME&&name.text.equals(a.target)
            &&dot.kind==Expression.Kind.MISSING&&dot.text.equals(".")
            &&a.value.substring(a.at()+left.shut,a.at()+right.open).strip().equals("==");
    }

    /** After a skipped command rely only on current guards and subsequent
     * literal writes. No earlier data state is known across that gap. */
    static String skippedInputs(Checks c,Guards.Assignment a){
        return c.hasSkippedCommand()&&a!=null?unknownInputs(c,a,a.result(),null):"";
    }
    // A local check cannot see the rows left by another do-file. Recognize
    // only literal calls. Never open a path or infer the called file's data.
    private static boolean literalCall(Document doc,Checks.Item item){
        if(item.inProgram||item.foreign||item.key.length()>1024)return false;
        String s=item.key;
        int end=s.startsWith("do")?2:s.startsWith("run")?3:0;
        if(end==0||s.length()<=end+1||!Character.isWhitespace(s.charAt(end)))return false;
        String path=s.substring(end).strip();
        if(path.equals("~"))path=LocalFlow.literal(doc,item.pos+s.indexOf('~'));
        else if(!Rx.matches(path,"[\\w./:\\\\-]++"))return false;
        return !path.isBlank()&&path.indexOf('$')<0&&path.indexOf('`')<0;
    }
    // A numeric local can hide the range proof for an otherwise plain
    // assignment. Require every arm to fit even the narrowest storage.
    private static boolean measuredBranches(Expression x,boolean nonzero,int depth){
        if(x==null||depth>8)return false;
        if(x.kind==Expression.Kind.CALL&&x.text.equals("cond")&&x.parts.size()==3)
            return measuredBranches(x.parts.get(1),nonzero,depth+1)&&measuredBranches(x.parts.get(2),nonzero,depth+1);
        if(x.kind!=Expression.Kind.NUMBER&&!(x.kind==Expression.Kind.NEGATE&&x.parts.get(0).kind==Expression.Kind.NUMBER))
            return false;
        double v=x.value();
        return v>=-127&&v<=100&&(!nonzero||Math.abs(v)>=1);
    }
    // The shared skipped-command check needs only the affected names.
    // On a repeated update also qualify gaps in the locally visible data.
    private static String unknownInputs(Checks c,Guards.Assignment a,Expression value,Document call){
        if(a==null||!a.sign.equals("="))return "";
        Expression where=call==null?a.where():SelectionChecks.localCondition(c,a.where());
        if(value==null||where==null||call==null&&!value.spreads()||!value.smallGuard()||!where.smallGuard())return "";
        Set<String> inputs=call==null?value.strict():SelectionChecks.groupInputs(a.target,value,where);
        if(call==null&&inputs.isEmpty()||inputs.size()>12||!SelectionChecks.arithmetic(value,0))return "";
        Set<String> guarded=where.holds(true,c.guards.own);
        List<String> exposed=new ArrayList<>();
        for(String v:inputs)if(!v.equals(a.target)&&!guarded.contains(v)&&!where.asks(v,true,c.guards.own))exposed.add(v);
        // A test excluding missing values can still admit zero divisors.
        List<String> zeros=new ArrayList<>();
        if(call!=null&&SelectionChecks.division(value))
            for(String v:SelectionChecks.zeroDivisors(value,where))
                if(c.unknown("zero divisor "+a.target+" "+v)!=Values.INPUT_SAFE)zeros.add(v);
        if(exposed.isEmpty()&&zeros.isEmpty()||plainTarget(a,where,0))return "";
        Checks.Item current=c.items().get(c.at());
        int previous=current.previousWrite;
        boolean worker=call!=null,called=false;
        // A worker can inherit data at any point. Only evidence about these
        // particular inputs can establish that the edit is safe.
        if(worker)exposed.removeIf(v->c.unknown("input loss "+a.target+" "+v)==Values.INPUT_SAFE
            ||c.unknown(v)==Range.NEVER&&c.unknown("#"+v)==Range.NEVER
            ||SelectionChecks.screens(c,v,where,a.target));
        if(exposed.isEmpty()&&zeros.isEmpty())return "";
        Set<String> later=new HashSet<>();
        for(int n=0;previous>=0&&n<HISTORY_WRITES;n++){
            Checks.Item item=c.items().get(previous);
            if(worker&&literalCall(call,item)){called=true;break;}
            if(worker&&n==0&&(item.key.equals("clear")||item.key.equals("clear all")))return "";
            if(worker){
                if(item.inProgram!=current.inProgram||item.foreign)break;
                if(literalLocal(item.key)){previous=item.previousWrite;continue;}
                Checks.Parsed p=item.syntax();
                if(p.macro||p.braces||p.repeat!=null||!p.body.startsWith(p.name)
                    ||!p.head.isEmpty()&&!Rx.matches(p.head,"qui(?:e(?:t(?:l(?:y)?)?)?)?\\s++")
                    ||!p.command.equals("generate")&&!p.command.equals("replace"))break;
            }else if(!paddedAssignment(item))return "";
            Guards.Assignment write=item.syntax().note.assign();
            if(write==null||!write.sign.equals("="))break;
            String name=write.target;
            Expression x=write.result();
            if(!worker&&x.kind!=Expression.Kind.MISSING&&x.kind!=Expression.Kind.NUMBER)return "";
            boolean dot=x!=null&&x.kind==Expression.Kind.MISSING&&x.text.equals(".");
            boolean measured=!write.type.startsWith("str")&&measuredBranches(x,false,0);
            boolean rulesOutZero=!zeros.isEmpty()&&(measured&&measuredBranches(x,true,0)
                ||x!=null&&x.kind==Expression.Kind.MISSING);
            if(!write.some()&&!later.contains(name)){
                if(name.equals(a.target)&&dot)return "";
                if(measured)exposed.remove(name);
                if(rulesOutZero)zeros.remove(name);
            }
            // A possible abbreviation can invalidate a proof, never supply it.
            boolean replace=item.syntax().command.equals("replace");
            if(!dot&&(a.target.equals(name)||replace&&a.target.startsWith(name)))later.add(a.target);
            if(!measured)for(String field:exposed)
                if(field.equals(name)||replace&&field.startsWith(name))later.add(field);
            if(!rulesOutZero)for(String field:zeros)
                if(field.equals(name)||replace&&field.startsWith(name))later.add(field);
            previous=item.previousWrite;
        }
        if(!worker)return previous==Checks.SKIPPED_COMMAND?String.join(" or ",exposed):"";
        // Preserve more specific advice when a local write witnesses the risk.
        if(zeros.isEmpty()&&exposed.stream().allMatch(v->declared(c,a.target,v,false)))return "";
        String lead=called?"Check the inputs from the called do-file":"Check the current data";
        // A guard on the cutoff alone need not cover the other arithmetic
        // inputs. Give the full test even when row evidence is incomplete.
        String guard=zeros.isEmpty()&&!SelectionChecks.operands(a.target,value,where).isEmpty()
            ?"!missing("+String.join(", ",inputs)+")":"measured inputs";
        String loss=exposed.isEmpty()?"":String.join(" or ",exposed)+" is missing";
        if(!zeros.isEmpty())loss+=(loss.isEmpty()?"":" or ")+"the divisor "+String.join(" or ",zeros)+" is zero";
        return lead+" before retrying. Removing the duplicate fixes syntax only. "+
            "If "+loss+" on a selected row, this update could overwrite a prior value of "+a.target+" with missing. "+
            "To keep it, require "+guard+(zeros.isEmpty()?"":" and nonzero divisors")+" on every qualifying row.";
    }
    // A local is a separate operand even when a literal condition tests
    // the only named field. The condition does not measure the local.
    static boolean missingLocalInput(Checks c,String target,Expression value,Expression where,Expression local){
        if(local==null||c.vague(target)||!localMissing(c,local.text.substring(1,local.text.length()-1)))return false;
        if(where!=null&&(!where.smallGuard()||SelectionChecks.localGuard(where,local.text)
            ||where.asks(target,true,c.guards.own)||!plainSelection(where)))return false;
        Set<String> names=value.strict();
        if(names.isEmpty())return localDeclared(c,target,target);
        if(names.size()>12)return false;
        for(String name:names)if(!name.equals(target)&&!c.vague(name)&&localDeclared(c,target,name))return true;
        return false;
    }
    private static boolean plainSelection(Expression e){
        if(e.kind==Expression.Kind.AND){
            for(Expression part:e.parts)if(!plainSelection(part))return false;
            return true;
        }
        if(e.kind==Expression.Kind.NOT){
            Expression test=e.parts.get(0);
            return test.kind==Expression.Kind.CALL&&(test.text.equals("missing")||test.text.equals("mi"));
        }
        if(e.kind!=Expression.Kind.COMPARE)return false;
        int i=e.parts.get(0).kind==Expression.Kind.NAME?0:1;
        Expression field=e.parts.get(i),bound=e.parts.get(1-i);
        return field.kind==Expression.Kind.NAME&&(bound.kind==Expression.Kind.NUMBER
            ||bound.kind==Expression.Kind.MISSING&&bound.text.equals("."));
    }
    // An opaque local can expand to a missing value or change the formula.
    // Keep the analyst's selection intact and never invent a numeric expansion.
    private static String localRisk(Checks c,Guards.Assignment a,Expression value,Expression where,
                                    List<Expression> locals,Set<String> divisors,StringBuilder caution){
        if(where!=null&&plainTarget(a,where,0))return "";
        Set<String> fields=SelectionChecks.groupFields(a.target,value.strict(),where);
        Set<String> untested=new LinkedHashSet<>(),zero=new LinkedHashSet<>();
        boolean mightLose=false,invalid=false;
        for(Expression term:locals){
            String name=SelectionChecks.localName(term);
            Local binding=localValue(c,name);
            boolean guarded=SelectionChecks.localGuard(a.where(),term.text);
            // If a measured value is required, a literal dot or extended
            // missing in this scope admits no rows, even for other operands.
            if(guarded&&binding==Local.DOT)return "";
            if(binding!=null&&binding.number!=null){
                if(divisors.contains(name)&&Double.parseDouble(binding.number)==0)zero.add(name);
                continue;
            }
            if(divisors.contains(name)&&binding!=Local.DOT)zero.add(name);
            invalid|=binding==Local.INVALID;
            if(binding==Local.UNBOUND||binding==Local.INVALID||binding!=Local.MEASURED&&!guarded){
                untested.add("local "+name);
                if(binding!=null&&binding.missing&&fields.isEmpty())
                    mightLose|=missingLocalInput(c,a.target,value,where,term);
            }
        }
        if(zero.isEmpty()&&fields.isEmpty()&&!mightLose&&!invalid)return "";
        if(!invalid&&c.unknown("empty repeated update")==Range.NEVER){
            caution.append("Check that each local supplies a valid numeric operand before retrying. ");
            return "";
        }
        List<String> open=new ArrayList<>();
        Set<String> safe=where==null?Set.of():where.holds(true,c.guards.own);
        for(String v:fields){
            if(safe.contains(v)||where.asks(v,true,c.guards.own)
                ||c.unknown("input loss "+a.target+" "+v)==Values.INPUT_SAFE
                ||c.unknown(v)==Range.NEVER&&c.unknown("#"+v)==Range.NEVER
                ||SelectionChecks.screens(c,v,where,a.target))continue;
            open.add(v);
        }
        if(open.isEmpty()&&untested.isEmpty()&&zero.isEmpty())return "";
        open.addAll(untested);
        String risk=open.isEmpty()?"":String.join(" or ",open)+" is missing";
        if(!zero.isEmpty())risk+=(risk.isEmpty()?"":" or ")+"local "+String.join(" or local ",zero)+" is a zero divisor";
        String lead=invalid?"Check whether each quoted local supplies a valid numeric operand. ":"Check each local before retrying. ";
        return lead+"If "+risk+" on a selected row, the calculation could overwrite a prior value of "+
            a.target+" with missing."+initializedAdvice(c,a.target)+" Removing the duplicate fixes syntax only.";
    }
    // An unresolved local cutoff cannot prove who qualifies. Only flag
    // a missing calculation input supported by the local write history.
    private static String localSelection(Checks c,Guards.Assignment a,Expression value,Expression where){
        Set<String> inputs=SelectionChecks.localGroups(c,a.target,value,where);
        if(inputs.isEmpty()||plainTarget(a,where,0))return "";
        Set<String> safe=where.holds(true,c.guards.own);
        List<String> open=new ArrayList<>();
        for(String v:inputs){
            if(v.equals(a.target)||safe.contains(v)||where.asks(v,true,c.guards.own)
                ||c.unknown(v)==Range.NEVER&&c.unknown("#"+v)==Range.NEVER)continue;
            int loss=c.unknown("input loss "+a.target+" "+v);
            if(loss==Values.INPUT_LOSS||uncertainGap(c,a.target,v))open.add(v);
        }
        if(open.isEmpty())return "";
        boolean alternatives=a.value.indexOf('|')>=0;
        String lead=alternatives?"Check the local cutoff and each alternative. If any branch admits a row where ":
            "Check the local cutoff before retrying. If it selects a row where ";
        return lead+String.join(" or ",open)+" is missing, this update could overwrite a prior value of "+a.target+
            " with missing. To keep prior values, require measured inputs on "+
            (alternatives?"every qualifying branch.":"the selected rows.");
    }
    static String initializedAdvice(Checks c,String target){
        return initialZero(c,target)?" If the initial zero is a placeholder, confirm that replacing it with missing is intended.":"";
    }
    /** An otherwise valid assignment can erase a recorded value even when
     * its storage type is wide enough. Require selected-row evidence. */
    static String operandLoss(Checks c,String target,Expression value,Expression where){
        if(!value.smallGuard()||!SelectionChecks.arithmetic(value,0)||value.strict().size()>12)return "";
        List<String> missing=new ArrayList<>(),zeros=new ArrayList<>();
        for(String name:value.strict())
            if(c.unknown("input loss "+target+" "+name)==Values.INPUT_LOSS)missing.add(name);
        if(SelectionChecks.division(value)){
            Set<String> divisors=where==null?SelectionChecks.unqualifiedDivisors(value):SelectionChecks.zeroDivisors(value,where);
            for(String name:divisors)
                if(c.unknown("zero divisor "+target+" "+name)==Values.INPUT_LOSS)zeros.add(name);
        }
        if(missing.isEmpty()&&zeros.isEmpty())return "";
        String cause=missing.isEmpty()?"":String.join(" or ",missing)+" is missing";
        if(!zeros.isEmpty())cause+=(cause.isEmpty()?"":" or ")+"the divisor "+String.join(" or ",zeros)+" is zero";
        return "If "+cause+" on a selected row, this update can overwrite a prior value of "+target+
            " with missing."+initializedAdvice(c,target)+" To keep prior values, require measured inputs"+
            (zeros.isEmpty()?"":" and nonzero divisors")+" before updating.";
    }
    /** An ordered test can admit a missing operand that the update needs.
     * Protect a prior recorded value without changing the analyst's sample. */
    private static String replacementRisk(Checks c,Document doc,Guards.Note single,StringBuilder caution){
        Guards.Assignment a=single.assign();
        if(a==null||!a.sign.equals("=")||a.result()==null||a.where()==null&&a.some())return "";
        // A measured result for every row also covers a selected subset.
        // Width checks on the destination are independent of this proof.
        int indexed=c.unknown("indexed loss "+a.target);
        if(indexed==Values.INPUT_SAFE)return "";
        if(indexed==Values.INPUT_LOSS&&a.where()==null)
            return "Check the indexed value before retrying. A missing entry can overwrite a prior value of "+
                a.target+" with missing."+initializedAdvice(c,a.target)+" To preserve it, require a measured entry.";
        String cause=SelectionChecks.computedDivisor(c,a.result(),a.where());
        if(cause!=null){
            if(cause.isEmpty()||c.unknown("empty repeated update")==Range.NEVER)return "";
            if(a.result().kind==Expression.Kind.COMPARE)
                return cause+" The comparison can set "+a.target+" to true for an undefined ratio. Require a defined ratio before comparing.";
            if(c.unknown("recorded target "+a.target)==Values.INPUT_SAFE||a.where()!=null&&plainTarget(a,a.where(),0))return "";
            return cause+" Running this update could overwrite a prior value of "+a.target+
                " with missing."+initializedAdvice(c,a.target)+" To preserve it, require measured inputs and a nonzero denominator.";
        }
        Expression value=SelectionChecks.localArithmetic(c,a.result());
        Expression where=SelectionChecks.localCondition(c,a.where());
        Checks.Parsed p=c.items().get(c.at()).syntax();
        if(p.macro&&(c.unknown("recorded target "+a.target)==Values.INPUT_SAFE||
            SelectionChecks.excludedZero(c,a.result(),a.where())))return "";
        List<Expression> locals=SelectionChecks.localLeaves(p,a.result());
        if(!locals.isEmpty()){
            Set<String> divisors=SelectionChecks.localDivisors(c,a.result(),a.where());
            if(value==a.result()||divisors.stream().anyMatch(name->localZero(c,name)))
                return localRisk(c,a,value,where,locals,divisors,caution);
        }
        if(p.macro&&c.unknown("recorded target "+a.target)==Values.INPUT_LOSS){
            String risk=operandLoss(c,a.target,value,where);
            if(!risk.isEmpty())return risk;
        }
        if(where==null)return "";
        if(p.macro){
            String risk=localSelection(c,a,value,where);
            if(!risk.isEmpty())return risk;
        }
        Set<String> inputs=value.strict();
        if(inputs.isEmpty())return "";
        String exposed=skippedInputs(c,a);
        if(!exposed.isEmpty()){
            Set<String> divisors=SelectionChecks.zeroDivisors(value,where);
            String also=divisors.isEmpty()?"":" Also check that "+String.join(" and ",divisors)+" cannot be zero before dividing.";
            return "Check the skipped command before retrying. If a selected row has a missing value in "+
                exposed+", this update could overwrite an earlier value in "+a.target+" with missing."+also;
        }
        exposed=unknownInputs(c,a,value,doc);
        if(!exposed.isEmpty())return exposed;
        List<Expression.Risk> risks=new ArrayList<>();
        where.risks(List.of(),risks);
        boolean relevant=false;
        for(Expression.Risk risk:risks)
            if(!risk.name.equals(a.target)&&inputs.contains(risk.name)){relevant=true;break;}
        // A named threshold such as x > limit has no literal comparison risk.
        if(!relevant)relevant=!SelectionChecks.operands(a.target,value,where).isEmpty();
        if(!relevant&&risks.isEmpty()){
            inputs=SelectionChecks.groupInputs(a.target,value,where);
            if(inputs.isEmpty())return "";
        }
        Set<String> measured=where.holds(true,c.guards.own);
        List<String> atRisk=new ArrayList<>();
        for(String v:inputs){
            if(v.equals(a.target)||measured.contains(v)||where.asks(v,true,c.guards.own))continue;
            // At syntax time the preceding command has yet to settle in Guards.
            // Query current row evidence, including extended missing codes.
            if(c.unknown(v)==Range.NEVER&&c.unknown("#"+v)==Range.NEVER)continue;
            // A guard on an unrelated comparison cannot protect a missing
            // arithmetic input. Leave the analyst's choice of sample open.
            if(!relevant){
                // Equality alone may cause no value query at the malformed
                // statement. Require an explicit possible missing write then.
                if(!declared(c,a.target,v,!risks.isEmpty()&&c.evident(v))||c.vague(v)
                    ||c.vague(a.target)||SelectionChecks.screens(c,v,where,a.target))continue;
                atRisk.add(v);
                if(atRisk.size()==12)break;
                continue;
            }
            String fields=String.join(", ",inputs);
            return "If "+v+" is missing on a selected row, this update can overwrite the prior value of "+a.target+
                " with missing. To keep that value, require !missing("+fields+") for the whole update."+
                (single.text.contains("|")?" Keep independent alternatives inside that guard.":"");
        }
        if(atRisk.isEmpty())return "";
        String fields=String.join(", ",atRisk);
        return "Check "+fields+" on the selected rows. A missing input can overwrite a prior value in "+a.target+
            " or change an extended missing code such as .a. To preserve the value or code, require !missing("+fields+") for the whole update.";
    }
    /** A second verb can hide an unguarded comparison from the first pass.
     * Keep a valid syntax correction separate from the choice of sample. */
    private static String missingPolicy(Checks c,String command,Guards.Note single){
        Guards.Assignment a=single.assign();
        List<Expression.Risk> risks=new ArrayList<>();
        if(a!=null&&a.result()!=null)
            a.result().risks(a.where()==null?List.of():List.of(a.where()),risks);
        for(Expression test:single.tests())test.risks(List.of(),risks);
        Set<String> fields=new LinkedHashSet<>();
        for(Expression.Risk risk:risks){
            String v=risk.name;
            if(risk.late()||risk.negated||risk.empty(v)||risk.beside(c.guards.own).contains(v)
                ||!NAME.matcher(v).matches()||v.equals("_n")||v.equals("_N"))continue;
            if(c.unknown(v)==Range.NEVER&&c.unknown("#"+v)==Range.NEVER)continue;
            fields.add(v);
        }
        if(fields.isEmpty())return "";
        String guard="!missing("+String.join(", ",fields)+")";
        String warn="Removing the duplicate fixes syntax only. Before running, decide how to handle numeric missing values that can pass the comparison. ";
        if(command.equals("generate")&&a!=null&&a.result()!=null&&a.result().kind==Expression.Kind.COMPARE)
            return warn+"To leave "+a.target+" missing for unknown inputs, also require "+guard+". Use "+a.target+"==1 for known positives. ";
        return warn+"If only measured inputs should qualify, also require "+guard+". ";
    }
    // Prefix resolution also requires a complete schema. Prove only the
    // session setting here, and do not assume an inherited default.
    static boolean abbreviations(Checks c,int at){
        return Boolean.TRUE.equals(abbreviationMode(c,at));
    }
    private static final Pattern SCALAR_LITERAL=Pattern.compile(
        "sca(?:l(?:a(?:r)?)?)?\\s++[A-Za-z_]\\w{0,31}+\\s*+=\\s*+"+NUMBER.pattern());
    private static final Pattern VARABBREV=Pattern.compile("set\\s++varabbrev\\s++(on|off)");
    // Null means no reliable call. An empty result inherits the setting
    // before the definition. Otherwise the caller set it once before use.
    private static String callerSetting(Checks c,int at,String header){
        List<Checks.Item> items=c.items();
        Matcher head=DEFINITION.matcher(header);
        if(!head.matches()||items.size()-at>128)return null;
        boolean ended=false,called=false;
        String setting="";
        for(int i=at+1;i<items.size();i++){
            Checks.Item item=items.get(i);
            if(item.afterLimit||item.foreign||item.key.length()>4096||item.pos-items.get(at).pos>80000)return null;
            if(!ended&&item.key.equals("end")){ended=true;continue;}
            if(ended&&item.key.equals(head.group(1))){
                if(called)return null;
                called=true;
                continue;
            }
            Checks.Parsed p=item.syntax();
            if(!p.head.isEmpty()||!plainWrite(p))return null;
            if(ended&&!called&&setting.isEmpty()&&p.command.equals("set")){
                Matcher mode=VARABBREV.matcher(p.body);
                if(!mode.matches())return null;
                setting=mode.group(1);
            }else if(!p.command.equals("generate")&&!readOnly(p))return null;
        }
        return called?setting:null;
    }
    static Boolean abbreviationMode(Checks c,int at){
        if(at<=0||at>=c.items().size())return null;
        Checks.Item here=c.items().get(at);
        if(here.afterLimit)return null;
        boolean definition=false,body=here.inProgram;
        for(int i=at-1;i>=0&&i>=at-128;i--){
            Checks.Item item=c.items().get(i);
            if(item.foreign||item.key.length()>4096||here.pos-item.pos>80000)return null;
            // Never import a setting from an intervening stored definition.
            if(definition){
                if(item.afterLimit)return null;
                if(item.inProgram){
                    if(item.key.equals("end"))return null;
                    continue;
                }
                if(!DEFINITION.matcher(item.key).matches())return null;
                definition=false;
                continue;
            }
            if(item.inProgram!=body){
                if(item.afterLimit)return null;
                if(body){
                    String setting=callerSetting(c,at,item.key);
                    if(setting==null)return null;
                    if(!setting.isEmpty())return setting.equals("on");
                    body=false;
                }else{
                    if(!item.key.equals("end"))return null;
                    definition=true;
                }
                continue;
            }
            Checks.Parsed p=item.syntax();
            if(!p.head.isEmpty()||!plainWrite(p))return null;
            Matcher mode=VARABBREV.matcher(p.body);
            if(mode.matches())return mode.group(1).equals("on");
            if(item.afterLimit||!(p.command.equals("generate")||p.body.equals("clear")
                ||SET_OBS.matcher(p.body).matches()||SCALAR_LITERAL.matcher(p.body).matches()||readOnly(p)))return null;
        }
        return null;
    }
    // A missing quotient may be intentional. Require evidence that a zero
    // can reach the next comparison before withholding a syntax correction.
    private static String generatedRatioRisk(Checks c,Guards.Note single,StringBuilder caution){
        Guards.Assignment a=single.assign();
        if(a==null||a.result()==null||a.result().kind!=Expression.Kind.QUOTIENT
            ||a.where()==null||c.at()+1>=c.items().size())return "";
        Expression divisor=a.result().parts.get(1);
        if(divisor.kind!=Expression.Kind.NAME)return "";
        Checks.Item next=c.items().get(c.at()+1);
        if(next.foreign||next.afterLimit||next.key.length()>1024)return "";
        Checks.Parsed p=next.syntax();
        if(!plainWrite(p)||!(p.command.equals("generate")||p.command.equals("replace"))
            ||c.unknown("zero divisor "+a.target+" "+divisor.text)!=Values.INPUT_LOSS)return "";
        Guards.Assignment consumer=p.note.assign();
        if(!SelectionChecks.sameRatioTest(c,a,consumer)){
            Expression high=consumer==null?null:SelectionChecks.upperOperand(consumer.result());
            if(high==null||high.kind!=Expression.Kind.NAME||!a.target.startsWith(high.text))return "";
            String key=a.target+" "+high.text;
            if(c.unknown("selected ratio "+key)!=Values.INPUT_LOSS){
                int possible=c.unknown("possible alias "+key);
                if(possible==Values.INPUT_LOSS)
                    return "Spell out the intended field for "+high.text+". If you mean "+a.target+
                        ", a zero in "+divisor.text+" makes the ratio missing and it can pass the comparison. "+
                        "For defined ratios, require !missing("+a.target+") before comparing.";
                if(possible==Values.INPUT_SAFE)
                    caution.append("If ").append(high.text).append(" is an abbreviation, it must be enabled and unique. ")
                        .append("Spell out the intended field in the comparison and any guard. ");
                else if(c.unknown("unresolved alias "+key)==Values.INPUT_LOSS)
                    caution.append("If you apply this edit, the next comparison cannot resolve ").append(high.text)
                        .append(". Spell out the intended field there. ");
                return "";
            }
        }
        return "A zero in "+divisor.text+" makes "+a.target+" missing. The missing ratio can pass the next comparison. "+
            "For defined ratios, exclude zero on every branch and require !missing("+a.target+") before comparing.";
    }
    // Count padding once for a simple update. The resulting caution never
    // changes the original mark or extends the limit on copyable corrections.
    private static boolean preview(Checks c,String command,String key){
        if(key.length()<=1024)return true;
        if(!command.equals("replace"))return false;
        Checks.Parsed p=c.items().get(c.at()).syntax();
        return !p.macro&&!p.braces&&Expression.fits(key,0,key.length(),1024);
    }
    void report(Checks c,Document doc,Repeat r,int pos,int start,String key){
        if(r==null||r.variable&&possible.contains(r.token))return;
        int a=pos+r.offset,b=a+r.token.length(),finish=start+key.length();
        String command=Library.command(r.token);
        String title=(r.certain?"Repeated command ":"Possible repeat of ")+r.token;
        boolean copy=finish-start<=240&&key.indexOf('~')<0&&doc.line(start)==doc.line(finish-1);
        Summary summary=r.variable&&copy&&command.equals("summarize")?summaryTarget(c,key,b-start,r.token):null;
        String target=summary==null?null:summary.field;
        String why=r.variable?varlistAdvice(command,r.token,target):
            r.certain?"Remove the second "+r.token+" and check the rest of the command.":
            ASSIGNMENTS.contains(command)?"If "+r.token+" is the target, add = and an expression. Otherwise use the intended variable name here.":
            "This prefix appears twice. Keep one copy unless you intended to repeat it.";
        // A nonzero filter can exclude a value made zero by storage.
        // That does not establish which field the analyst meant to summarize.
        String excluded=null;
        if(r.variable&&command.equals("summarize")&&key.indexOf('/')>=0&&(summary==null||summary.cause==null)){
            Checks.Parsed p=c.items().get(c.at()).syntax();
            if(p.note.tests().size()==1)excluded=SelectionChecks.excludedRatio(c,p.note.tests().get(0));
        }
        if(excluded!=null){
            String confirm=target==null?"Confirm the field and filter. Spell out summarize and each name. ":
                "Only remove the second "+r.token+" if you confirm that "+target+" alone is intended. ";
            why="Keep "+r.token+" if it names or abbreviates a variable. The filter excludes zero. "+
                "Dropping a field can change r(mean). "+confirm+excluded;
            copy=false;
        }else if(summary!=null&&(summary.cause!=null||summary.incomplete)){
            String risk=summary.incomplete?"Check for zero divisors on otherwise eligible rows. ":
                summary.unresolved?"If zero passes other filters, a missing ratio can pass. ":"A missing ratio can pass. ";
            String cause=summary.cause==null?"Division by zero makes a ratio missing.":summary.cause;
            why="Keep "+r.token+" if it names or abbreviates a variable. "+risk+
                "Dropping a field can change r(mean). Only remove the second "+r.token+
                " if you confirm that "+target+" alone is intended. "+cause+" "+
                "To select only defined ratios, require measured inputs and nonzero divisors"+
                (summary.incomplete?" on each branch.":".");
            copy=false;
        }else if(summary==null&&r.variable&&command.equals("summarize")){
            // Evidence about a filter cannot resolve an ambiguous variable name.
            Checks.Parsed p=c.items().get(c.at()).syntax();
            if(p.body.indexOf('/')>=0&&p.note.tests().size()==1){
                List<Expression> risks=SelectionChecks.unsafeRatios(c,p.note.tests().get(0));
                String caution=null;
                if(!risks.isEmpty()){
                    caution=SelectionChecks.ratioCause(c,p.body,risks)+" For a sample of defined ratios, "+
                        "require measured inputs and nonzero divisors.";
                }else if(p.macro&&SelectionChecks.missingRatio(c,p.note.tests().get(0))!=null){
                    caution="A missing local makes the ratio undefined. For a sample of defined ratios, "+
                        "check the local and exclude missing results.";
                }
                if(caution!=null){
                    why="Keep "+r.token+" if it names or abbreviates a variable. A missing ratio can pass. "+
                        "Confirm the field and filter. Dropping a field can change r(mean). "+
                        "Spell out summarize and each name. "+caution;
                    copy=false;
                }
            }
        }
        String fix="";
        if(r.certain&&(command.equals("generate")||command.equals("replace"))){
            String risk=StorageCreation.repeated(c);
            if(!risk.isEmpty()){why=risk.strip()+" "+why;copy=false;}
        }
        if(r.certain&&(command.equals("generate")||command.equals("replace")||command.equals("count"))&&preview(c,command,key)){
            Guards.Note single=new Guards.Note(key.substring(a-start));
            StringBuilder caution=new StringBuilder();
            String risk=command.equals("replace")?replacementRisk(c,doc,single,caution):
                command.equals("generate")?generatedRatioRisk(c,single,caution):"";
            if(!risk.isEmpty()){why=risk+" "+why;copy=false;}
            else if(copy)why=caution+missingPolicy(c,command,single)+why;
        }
        // The editor marks just the repeated word. Copyable suggestions replace
        // a whole command, which can be only part of a semicolon-delimited line.
        if(c.items().get(c.at()).semicolon){
            if(target!=null||r.certain)why+=" Keep the semicolon and any other commands on the line.";
            copy=false;
        }
        if(copy&&(!doc.text.startsWith(key,start)||command.equals("count")&&SINGLE_EQ.matcher(key).find()))copy=false;
        if(copy&&r.certain&&ASSIGNMENTS.contains(command)){
            // The duplicate can hide a broken assignment. Its first = must stand
            // alone and have a right side. Another lone = can be a mistyped test.
            int eq=key.indexOf('=',b-start);
            String value=key.substring(eq+1).stripLeading();
            if(eq<0||value.isEmpty()||INCOMPLETE_VALUE.matcher(value).find()||SINGLE_EQ.matcher(value).find())copy=false;
        }
        if(copy&&(target!=null||r.certain&&COPY.contains(command))){
            int next=b;while(next<finish&&Character.isWhitespace(doc.text.charAt(next)))next++;
            String left=doc.text.substring(start,a);
            if(left.indexOf('/')<0)
                fix=next==finish?left.stripTrailing():left+doc.text.substring(next,finish);
            if(!fix.isEmpty())why+=WHOLE;
        }
        if(r.certain)c.err(a,b,"REPEAT",title,why,fix);
        else c.warn(a,b,"REPEAT",title,why,fix);
    }
}
