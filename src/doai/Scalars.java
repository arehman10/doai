package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Which names stand for a scalar and for nothing else. Where a variable has the same name, Stata reads the variable,
 * so the scalar rules nothing out. A name that is used as a variable anywhere in the file does not count, and in doubt it is one.
 */
final class Scalars {
    /** The lines that define and drop each of these names, and those that drop every scalar. */
    private final Map<String,TreeSet<Integer>> made=new HashMap<>(),dropped=new HashMap<>();
    private final TreeSet<Integer> wiped=new TreeSet<>();
    /** What one statement says about names. It is kept with the syntax, so an edit reads only the changed lines again. */
    static final class Use {
        /** Used as a variable, used in a calculation, and defined as a scalar. */
        Set<String> variables=new LinkedHashSet<>(),read=new LinkedHashSet<>(),stored=new LinkedHashSet<>(),dropped=new LinkedHashSet<>();
        /** Variables without the words of the options, and scalars whose value can be missing. */
        Set<String> columns=new LinkedHashSet<>(),open=new LinkedHashSet<>();
        /** loc c top: the only word in this macro is top. */
        String alias,macro;
        /** The results in r() that a scalar takes its value from. */
        Map<String,Set<String>> results=new HashMap<>(2);
        /** The other names in the value of a scalar. */
        Map<String,Set<String>> needs=new HashMap<>(2);
        /** Nothing is added from here on. Most of these are empty, and in a long do-file that makes a third of the memory of a line. */
        Use done(){
            variables=brief(variables);read=brief(read);stored=brief(stored);dropped=brief(dropped);columns=brief(columns);open=brief(open);
            if(results.isEmpty())results=Collections.emptyMap();if(needs.isEmpty())needs=Collections.emptyMap();return this;
        }
        private static Set<String> brief(Set<String> s){return s.isEmpty()?Collections.emptySet():s;}
        /** 1: a program starts here. -1: it ends. */
        int program;
        /** scalar drop _all, and clear all. */
        boolean wipes;
    }
    private static final Pattern STORES=Pattern.compile("(?i)^sca(?:l(?:a(?:r)?)?)?\\s+(?:def(?:i(?:n(?:e)?)?)?\\s+)?("+Logic.V+")\\s*=(?!=)(.*)$"),
        MATA=Pattern.compile("\\bst_numscalar\\s*\\(\\s*\"("+Logic.V+")\"\\s*,"),EACH=Pattern.compile("(?i)^foreach\\s+\\S+\\s+(?:in|of\\s+(var\\w*|new\\w*))\\s(.*)$"),
        DROPS=Pattern.compile("(?i)^sca\\w*\\s+drop\\s+(.*)$"),CLEARS=Pattern.compile("(?i)^clear\\s+(?:all|\\*)\\s*$"),MISSING=Pattern.compile("\\s*\\.[a-z_]?\\s*"),MACRO=Pattern.compile("^\\w+\\s+[^\\s=]+\\s*(=)?"),
        FILE=Pattern.compile("(?i)^postf\\w*\\s+\\S+\\s+(.*?)(?:\\susing\\b.*)?$"),QUOTED=Pattern.compile("(?im)^[ \\t]*(?:loc(?:al?)?|gl(?:o(?:b(?:al?)?)?)?|foreach|unab)\\b[^\\n\"]*\"([^\"\\n]*)\""),IF=Pattern.compile("(?i)(?<![\\w.])if(?!\\w)"),LIST=Pattern.compile("(?i)\\s*(?:row\\w+\\s*\\(.*|\\w+\\s*\\([\\w\\s.]*)");
    /** The names here are those of macros, programs, matrices, files or results. */
    private static final Set<String> OTHER=Set.of("local","global","args","tempname","tempvar","tempfile","program","syntax","macro","gettoken","tokenize","postfile","post","file","timer","estimates","eststo","estadd","version","set","log","do","run","include",
        "return","ereturn","sreturn","matrix","mata","python","java","putexcel","putdocx","putpdf","forvalues","error","exit","which","help","matlist","confirm","sysdir","adopath","cd","end","discard",
        "mat","matr","matri","ret","retu","retur","eret","eretu","eretur","sret","sretu","sretur","tempv","tempva","tempn","tempna","tempnam","tempf","tempfi","tempfil","est","esti","estim","estima","estimat","estimate","conf","confi","confir","ma","mac","macr","token","tokeni","tokeniz");
    private static final Set<String> CALCULATES=Set.of("display","assert","while");
    private static final Pattern COLUMNS=Pattern.compile("(?i)mat\\w*\\s+coln\\w*\\s+[^\\s=]+\\s*=");
    private static final Use NONE=new Use();
    /** What often follows the name of a variable in the name of a scalar. wagesd is no short form of wage. */
    private static final Set<String> RESULTS=Set.of("sd","se","max","min","avg","med","var","sum","obs","lo","hi","n","b","p","t");
    /** sca x = 1 and mat x = (1,2) are commands of their own. They leave a variable x alone. */
    static boolean defines(String cmd){return cmd.length()>2&&("scalar".startsWith(cmd)||"matrix".startsWith(cmd));}

    Scalars(Document doc,List<Checks.Item> items){
        Map<String,Set<String>> needs=new HashMap<>();
        for(int i=0;i<items.size();i++){
            Checks.Item x=items.get(i);if(x.foreign)continue;
            Use u=use(x);for(String v:u.stored)made.computeIfAbsent(v,k->new TreeSet<>()).add(doc.line(x.pos));
            open.addAll(u.open);
            for(var e:u.needs.entrySet())for(String w:e.getValue())
                if(w.indexOf('(')<0)needs.computeIfAbsent(e.getKey(),k->new HashSet<>()).add(w);
                else if(!left(items,i,w))open.add(e.getKey());
            for(var e:u.results.entrySet())for(String w:e.getValue())if(!held(items,i,w,false))lost.add(e.getKey());else if(!held(items,i,w,true))unsure.add(e.getKey());
        }
        if(doc.text.contains("st_numscalar"))for(Matcher m=MATA.matcher(doc.text);m.find();){
            made.computeIfAbsent(m.group(1),k->new TreeSet<>()).add(doc.line(m.start()));if(!PLAIN.matcher(doc.text).region(m.end(),doc.text.length()).lookingAt())open.add(m.group(1));
        }
        if(made.isEmpty())return;
        // sca d=d/2 is a number when all that it reads is one.
        for(boolean more=true;more;){
            more=false;for(var e:needs.entrySet())if(!open.contains(e.getKey()))for(String w:e.getValue())if(!made.containsKey(w)||open.contains(w)){open.add(e.getKey());more=true;break;}
        }
        for(Checks.Item x:items)columns.addAll(x.foreign?input(x.key).variables:use(x).columns);
        // "summarize wag" can mean wage.
        Map<String,List<String>> brief=new HashMap<>();
        for(String v:made.keySet())for(int k=1;k<=3&&v.length()-k>=3;k++){
            String rest=v.substring(v.length()-k);if(!Character.isLetter(rest.charAt(0)))break;
            if(!RESULTS.contains(rest))brief.computeIfAbsent(v.substring(0,v.length()-k),q->new ArrayList<>()).add(v);
        }
        boolean program=false;
        for(Checks.Item x:items){
            if(made.isEmpty())return;
            Use u=x.foreign?input(x.key):use(x);
            if(u.alias!=null&&made.containsKey(u.alias)&&!calculated(doc.text,u.macro))made.remove(u.alias);
            for(String v:u.variables){made.remove(v);for(String w:brief.getOrDefault(v,List.of()))made.remove(w);}
            // Before its first definition the name can only be a variable. A program can run later than the lines below it.
            if(!program)for(String v:u.read){TreeSet<Integer> at=made.get(v);if(at!=null&&doc.line(x.pos)<at.first())made.remove(v);}
            for(String v:u.dropped)if(made.containsKey(v))dropped.computeIfAbsent(v,k->new TreeSet<>()).add(doc.line(x.pos));
            if(u.wipes)wiped.add(doc.line(x.pos));
            if(u.program!=0)program=u.program>0;
        }
        // local y "wage" and foreach v in "wage" "hours"
        if(!made.isEmpty()&&doc.text.indexOf('"')>=0)for(Matcher m=QUOTED.matcher(doc.text);m.find();)for(String w:Rx.split(m.group(1),"\\W+"))made.remove(w);
    }
    /** Every use of this macro stands behind an operator, as in x <= `c', so what it holds can be a scalar. */
    private static boolean calculated(String t,String macro){
        String use=macro.startsWith("$")?macro:"`"+macro+"'";boolean any=false;
        for(int i=t.indexOf(use);i>=0;i=t.indexOf(use,i+1)){
            int k=i-1;while(k>=0&&(t.charAt(k)==' '||t.charAt(k)=='\t'))k--;if(k<0||"<>=+-*/".indexOf(t.charAt(k))<0)return false;any=true;
        }
        return any&&(!macro.startsWith("$")||!t.contains("${"));
    }
    private static final Pattern ALIAS=Pattern.compile("(?i)^(l|g)\\w*\\s+([a-z_0-9]\\w*)\\s+\"?([a-z_]\\w*)\"?\\s*$");
    private final TreeSet<String> columns=new TreeSet<>();private final Set<String> open=new HashSet<>(),lost=new HashSet<>(),unsure=new HashSet<>();
    /** No line gives it a result that is not there, as in sca top=r(p99) after summarize without detail. */
    boolean filled(String v){return !lost.contains(v);}
    /** It comes from a summarize with a condition, and maybe no row fits that. */
    boolean unsure(String v){return unsure.contains(v);}
    /** The last command before this line that changes r() leaves this result. */
    private static boolean held(List<Checks.Item> items,int at,String result,boolean sure){
        for(int i=at-1;i>=0&&at-i<60;i--){
            if(items.get(i).foreign)continue;
            Checks.Parsed p=items.get(i).syntax();if(p.body.startsWith("}")||p.body.endsWith("{"))return true;
            Results r=Results.after(p.command,p.body);if(r!=null)return r.has(result,sure);
        }
        return true;
    }
    private static final Pattern RESULT=Pattern.compile("(?<![\\w.])r\\(\\s*(\\w+)\\s*\\)");
    /** Every line that defines it gives it a number, and it is not the start of a longer variable name. */
    boolean counted(String v){return !open.contains(v)&&alone(v);}
    /** It is not the start of a longer variable name. */
    boolean alone(String v){String next=columns.higher(v);return next==null||!next.startsWith(v);}
    private static final Pattern INPUT=Pattern.compile("(?i)(?:(?:qui\\w*|cap\\w*|noi\\w*)\\s*:?\\s+)*inp(?:ut?)?\\b");
    private static final Pattern PLAIN=Pattern.compile("\\s*-?\\d+(?:\\.\\d*)?\\s*\\)");
    /** These results hold a number after these commands. ttest leaves no r(N), logit no e(df_r), and regress has e(N_clust) only with cluster(). */
    private static final Map<String,Set<String>> NUMBERS=Map.of("r(N)",Set.of("count","summarize","tabulate","describe"),"r(k)",Set.of("describe"),"r(r)",Set.of("tabulate","levelsof"),
        "e(N)",Set.of("regress","areg","xtreg","reghdfe","logit","logistic","probit","ologit","oprobit","mlogit","poisson","nbreg","tobit","glm","qreg","ivregress","anova"),
        "e(df_m)",Set.of("regress","logit","logistic","probit","poisson"),"e(df_r)",Set.of("regress","areg"),"e(rank)",Set.of("regress","logit","logistic","probit","poisson"),"e(N_g)",Set.of("xtreg"));
    /** These leave r() and e() as they are. */
    private static final Set<String> KEEPS=Set.of("scalar","local","global","display");
    private static final Pattern ALOUD=Pattern.compile("(?:(?:qui|noi)\\w*\\s*:?\\s*)*");
    /** The command that leaves this result stands right above, and it runs: not under capture, and not before the block begins. */
    private static boolean left(List<Checks.Item> items,int at,String result){
        for(int i=at-1;i>=0&&at-i<40;i--){
            if(items.get(i).foreign)return false;
            Checks.Parsed p=items.get(i).syntax();
            if(p.body.startsWith("}")||p.body.endsWith("{")||!ALOUD.matcher(p.head).matches())return false;
            if(!KEEPS.contains(p.command))return NUMBERS.get(result).contains(p.command);
        }
        return false;
    }
    private static boolean counts(Expression e,Set<String> needs){
        if(e==null)return false;
        switch(e.kind){
            case NUMBER:case COMPARE:case AND:case OR:case NOT:return true;
            case NAME:if(!e.text.equals("_N")&&!e.text.equals("_pi"))needs.add(e.text);return true;
            case QUOTIENT:return e.parts.get(1).kind==Expression.Kind.NUMBER&&!Expression.zero(e.parts.get(1).text)&&counts(e.parts.get(0),needs);
            case UNKNOWN:return e.text.startsWith("_b[")||e.text.startsWith("_se[")||e.text.startsWith("_coef[");
            case NEGATE:case SUM:case PRODUCT:for(Expression x:e.parts)if(!counts(x,needs))return false;return true;
            case CALL:
                if((e.text.equals("r")||e.text.equals("e"))&&e.parts.size()==1){
                    String result=e.text+"("+e.parts.get(0).text+")";
                    if(NUMBERS.containsKey(result)){needs.add(result);return true;}
                }
                return e.text.equals("rowsof")||e.text.equals("colsof")||(e.text.equals("abs")||e.text.equals("int")||e.text.equals("round"))&&e.parts.size()==1&&counts(e.parts.get(0),needs);
            default:return false;
        }
    }
    /** This name is a scalar on this line, and nothing in the file uses it as a variable. A program can run after the lines below it. */
    boolean has(String v,int line,boolean program){
        TreeSet<Integer> at=made.get(v);if(at==null)return false;
        if(program)return true;
        Integer from=at.lower(line),all=wiped.lower(line),own=dropped.containsKey(v)?dropped.get(v).lower(line):null;
        return from!=null&&(all==null||all<=from)&&(own==null||own<=from);
    }
    /** The scalars that these statements define, also where a comment stands in the middle of the statement. */
    static void names(List<Checks.Item> items,Set<String> out){for(Checks.Item x:items)if(!x.foreign)out.addAll(use(x).stored);}
    /** What this statement calculates with. */
    static Set<String> read(Checks.Item x){return use(x).read;}
    /** The scalars that this statement defines. */
    static Set<String> stored(Checks.Item x){return use(x).stored;}
    /** The variables in the list of this statement, and those that it makes. */
    static Set<String> columns(Checks.Item x){return use(x).columns;}
    private static Use input(String key){
        Matcher m=INPUT.matcher(key);if(!m.lookingAt())return NONE;
        Use u=new Use();words(key,m.end(),key.length(),u.variables,u);return u.done();
    }
    private static Use use(Checks.Item x){
        Checks.Parsed p=x.syntax();if(p.use!=null)return p.use;
        Use u=new Use();
        words(p.head,0,p.head.length(),u.variables,u);
        read(p.body,p.command,p.note,u,0);return p.use=u.done();
    }
    private static void read(String s,String cmd,Guards.Note note,Use u,int deep){
        int n=s.length();
        if(cmd.equals("if")||cmd.equals("else")){
            int at=Guards.inner(s),end=at<0?n:at;words(s,0,end,u.read,u);
            Matcher head=at<0||at==n||deep>4?null:Guards.HEAD.matcher(s).region(at,n);
            if(head!=null&&head.find()){String body=s.substring(head.start(1));read(body,Library.command(Library.lower(head.group(1))),new Guards.Note(body),u,deep+1);}
            return;
        }
        if(cmd.startsWith("sca")&&"scalar".startsWith(cmd)){
            Matcher m=STORES.matcher(s),drop=DROPS.matcher(s);
            // sca p = . is a start. Until another line gives p a value, p > .05 is true.
            if(m.matches()){
                u.stored.add(m.group(1));if(s.contains("r("))for(Matcher r=RESULT.matcher(m.group(2));r.find();)u.results.computeIfAbsent(m.group(1),k->new HashSet<>()).add(r.group(1));if(!counts(Expression.all(m.group(2)),u.needs.computeIfAbsent(m.group(1),k->new HashSet<>())))u.open.add(m.group(1));words(s,m.start(2),n,u.read,u);if(MISSING.matcher(m.group(2)).matches())u.variables.add(m.group(1));}
            else if(drop.matches()){for(String v:Rx.split(drop.group(1).strip(),"\\s+"))if(v.equals("_all"))u.wipes=true;else u.dropped.add(v);}
            return;
        }
        if(cmd.equals("clear")){u.wipes=CLEARS.matcher(s).matches();return;}
        if(cmd.equals("program"))u.program=Rx.matches(s,"\\w+\\s+(?:drop?|dir|list)\\b.*")?0:1;
        if(cmd.equals("end"))u.program=-1;
        if(cmd.startsWith("conf")&&"confirm".startsWith(cmd)&&Rx.matches(s,"(?i)\\w+\\s+(?:\\w+\\s+)?v\\w*\\b.*")){words(s,0,n,u.variables,u);return;}
        if(cmd.equals("local")||cmd.equals("global")){
            Matcher m=ALIAS.matcher(s);if(m.matches()){u.alias=m.group(3);u.macro=(m.group(1).equalsIgnoreCase("g")?"$":"")+m.group(2);return;}
            m=MACRO.matcher(s);if(m.find())words(s,m.end(),n,m.group(1)==null?u.variables:u.read,u);return;
        }
        if(cmd.equals("postfile")){Matcher m=FILE.matcher(s);if(m.matches())words(s,m.start(1),m.end(1),u.variables,u);return;}
        // eststo m1: regress wage age
        if(cmd.equals("eststo")&&s.indexOf(':')>0){words(s,s.indexOf(':'),n,u.variables,u);return;}
        if(OTHER.contains(cmd)){
            // mat colnames R = occ b se: svmat R, names(col) makes variables of these names.
            if(!cmd.startsWith("mat"))words(s,0,n,null,u);else{Matcher m=COLUMNS.matcher(s);if(m.lookingAt())words(s,m.end(),n,u.variables,u);}
            return;
        }
        if(CALCULATES.contains(cmd)){words(s,0,n,u.read,u);return;}
        int from=0;while(from<n&&!Character.isWhitespace(s.charAt(from))&&s.charAt(from)!=',')from++;
        if(cmd.equals("foreach")){
            // The first name is that of the macro. A list of a local or of numbers names no variable.
            Matcher m=EACH.matcher(s);if(m.matches()){words(s,m.start(2),n,u.variables,u);words(s,m.start(2),n,u.columns,u);}return;
        }
        // The rest of the line: names, then a condition, then options.
        int comma=Checks.topComma(s);if(comma<0)comma=n;
        Matcher q=IF.matcher(s).region(from,comma);int cut=q.find()?q.start():comma;
        words(s,cut,comma,u.read,u);
        if(cmd.equals("generate")||cmd.equals("replace")||cmd.equals("egen")){
            int equal=Logic.equals(s);if(equal<0||equal>cut)equal=cut;
            words(s,from,equal,u.variables,u);words(s,from,equal,u.columns,u);
            int open=cmd.equals("egen")?s.indexOf('(',equal):-1;
            // mean(x) reads a variable. total(x > cut) can hold a scalar.
            words(s,equal,cut,open>=0&&open<cut&&LIST.matcher(s.substring(equal+1,Math.max(equal+1,s.lastIndexOf(')',cut-1)))).matches()?u.variables:u.read,u);
        }else{words(s,from,cut,u.variables,u);words(s,from,cut,u.columns,u);}
        words(s,comma,n,u.variables,u);
    }
    /** Add the names in a part of the text. What stands in a macro or next to one is no whole name. Without a list,
     * only the names count that must be variables: x[_n-1], L.x and i.x. */
    private static void words(String s,int from,int to,Set<String> list,Use u){
        for(int i=from;i<to;){
            char c=s.charAt(i);
            if(c=='`'){
                int depth=0;for(;i<to;i++){char x=s.charAt(i);if(x=='`')depth++;else if(x=='\''&&--depth==0){i++;break;}}
                while(i<to&&part(s.charAt(i)))i++;continue;
            }
            if(c=='$'){i++;while(i<to&&part(s.charAt(i)))i++;continue;}
            if(!part(c)){i++;continue;}
            int a=i;while(i<to&&part(s.charAt(i)))i++;
            char next=i<s.length()?s.charAt(i):0;
            if(Character.isDigit(s.charAt(a))||next=='`'||next=='$'||next=='('||next=='.')continue;
            String w=s.substring(a,i);
            if(a>0&&s.charAt(a-1)=='.'&&a>1&&part(s.charAt(a-2))||next=='['&&one(s,i))u.variables.add(w);
            else if(list!=null)list.add(w);
        }
    }
    /** x[3] is one value of a variable, and m[1,2] is one of a matrix. */
    private static boolean one(String s,int open){int shut=s.indexOf(']',open);return shut>0&&s.substring(open,shut).indexOf(',')<0;}
    private static boolean part(char c){return Character.isLetterOrDigit(c)||c=='_';}
}