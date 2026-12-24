package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Remember which variables the code above has already shown to be nonmissing.
 * "income > 5000" is a risk only while nothing earlier rules missing values out.
 * Forget a variable as soon as a statement may change it, and forget all of them
 * when the data may be replaced. When in doubt, forget: a repeated warning costs
 * less than a missed one.
 */
final class Guards {
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    private static final String V=Logic.V;
    private static final String NUM="-?\\s*(?:\\d++(?:\\.\\d*+)?|\\.\\d++)(?:e[+-]?\\d++)?|t[cdhmqwy]\\([^()]*\\)";
    private static final Pattern CALL=rx("^(!|~)?\\s*(missing|mi|inrange|inlist)\\s*\\(([^()]*(?:\\([^()]*\\)[^()]*)*)\\)\\s*(?:(==|!=|~=)\\s*([01]))?$");
    private static final Pattern COMPARE=rx("^("+V+")\\s*(<=|>=|==|!=|~=|<|>)\\s*("+NUM+"|\\.[a-z]?)$");
    private static final Pattern FLIPPED=rx("^("+NUM+"|\\.[a-z]?)\\s*(<=|>=|==|!=|~=|<|>)\\s*("+V+")$");
    private static final Pattern LITERAL=rx("^(?:"+NUM+")$"),NAME=Pattern.compile(V),IS_NAME=Pattern.compile("^"+V+"$");
    private static final Pattern QUALIFIER=rx("\\s(?:if|in)\\s"),IN=rx("\\sin\\s");
    private static final Pattern SUBSET=rx("^\\w+\\s+if\\s+(.+)$");
    private static final Pattern RENAME=rx("^\\w+\\s+("+V+")\\s+("+V+")\\s*$");
    private static final Pattern EACH=rx("^foreach\\s+("+V+")\\s+(?:in|of\\s+varl(?:i(?:s(?:t)?)?)?)\\s+([a-z_][\\w\\s]*?)\\s*\\{$");
    private static final Pattern HEAD=rx("^\\s*(?:"+Checks.SIMPLE_PREFIX+"\\s*:?\\s+|by\\w*\\b[^:]*:\\s*)*([a-z_]\\w*)");
    private static final Pattern EXTENDED=Pattern.compile("(?<![\\w.)\\]'\"/])\\.[a-z](?![\\w.])");
    private static final Pattern TOTAL=rx("^egen\\s+(?:(?:byte|int|long|float|double)\\s+)?("+V+")\\s*=\\s*(?:count|total|tag|rowtotal|rownonmiss|rowmiss)\\s*\\([^()]*\\)\\s*(?:,\\s*by\\s*\\([^()]*\\)\\s*)?$");
    private static final Pattern CREATES=rx("^egen\\s+(?:(?:byte|int|long|float|double|str\\w*)\\s+)?("+V+")\\s*=");
    private static final Pattern TAG=rx("^dup\\w*\\s+t(?:ag?)?\\b[^,]*,\\s*g(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*("+V+")\\s*\\)\\s*$");
    private static final Pattern CLEARS=rx(",.*\\bclear\\b"),REPLACES=rx(",.*\\breplace\\b");
    /** The observations or their values can all be different afterwards. */
    private static final Set<String> FRESH=Set.of("use","us","u","sysuse","webuse","clear","import","insheet","infile","infix","input",
        "append","merge","joinby","cross","reshape","collapse","contract","restore","frame","frames","xpose","fillin","tsfill","tsappend",
        "insobs","stack","simulate","bootstrap","statsby","odbc","jdbc","mi","snapshot","do","run","include","edit","ed","python","java","cwf","frget","haver","icd9","getmata");
    /** These can put a missing value into an existing variable. */
    private static final Set<String> CHANGES=Set.of("recode","mvdecode","mvencode","destring","tostring","impute","ipolate","encode","decode","predict","clonevar","split","stset","drawnorm");
    private static final Set<String> ACTIVE=Set.of("assert","drop","keep","isid","replace","generate","egen","duplicates");
    /** Stands for `v' in the body of a foreach with a plain list of names. */
    private static final String EACH_NAME="doai_each_";
    private static final int MAX=300;

    /** What the text of a statement says on its own. It is kept with the parsed statement between edits. */
    static final class Note {
        final String text;
        private Assignment assign;
        private boolean read,options,clears,replaces;
        Note(String text){this.text=text;}
        /** The parts of "x = value", or null. */
        Assignment assign(){
            if(!read){
                Matcher m=Checks.ASSIGN.matcher(text);
                if(m.find())assign=new Assignment(m);
                read=true;
            }
            return assign;
        }
        private void options(){
            if(options)return;
            if(text.indexOf(',')>=0){clears=CLEARS.matcher(text).find();replaces=REPLACES.matcher(text).find();}
            options=true;
        }
        boolean clears(){options();return clears;}
        boolean replaces(){options();return replaces;}
    }
    static final class Assignment {
        final String target,sign,value;
        final int from;
        private boolean split,some,range,logical;
        private String expression,condition="",first;
        Assignment(Matcher m){target=m.group(2);sign=m.group(3);value=m.group(4);from=m.start(4);}
        private void split(){
            if(split)return;
            Matcher q=QUALIFIER.matcher(value);some=q.find();range=some&&IN.matcher(value).find();
            expression=some?value.substring(0,q.start()):value;
            if(some)condition=value.substring(q.end());
            logical=logical(expression);first=first(expression);split=true;
        }
        /** The first name in the expression. The result can only be known when this name is. */
        private static String first(String e){
            for(int i=0;i<e.length();){
                char c=e.charAt(i);
                if(!Character.isLetterOrDigit(c)&&c!='_'){i++;continue;}
                int from=i;while(i<e.length()&&(Character.isLetterOrDigit(e.charAt(i))||e.charAt(i)=='_'||e.charAt(i)=='.'))i++;
                if(!Character.isDigit(c))return e.substring(from,i);
            }
            return "";
        }
    }

    private final Document doc;
    private Note note;
    private Map<String,Integer> safe=new HashMap<>(),saved,outer;
    private final Map<String,Integer> partial=new HashMap<>();
    private final Map<String,int[]> lost=new HashMap<>();
    private final Deque<Boolean> blocks=new ArrayDeque<>();
    private String loop="",text,command;
    private List<String> members=List.of();
    /** Names in the list that the loop body also changes directly, in some other pass. */
    private final Set<String> spoiled=new HashSet<>();
    private int line,uncertain;
    private boolean captured,unknown,inside,loopBlock;
    private Boolean extended;
    Guards(Document doc){this.doc=doc;}

    boolean safe(String v){return safe.containsKey(v);}
    /** What is known about the variables in this statement. The same text and state give the same findings. */
    String state(String s){
        if(safe.isEmpty()&&lost.isEmpty()&&partial.isEmpty()||s.indexOf('>')<0)return "";
        StringBuilder out=null;
        for(int i=0;i<s.length();){
            if(!part(s.charAt(i))){i++;continue;}
            int from=i;while(i<s.length()&&part(s.charAt(i)))i++;
            String word=s.substring(from,i);
            boolean known=safe.containsKey(word);int[] gone=lost.get(word);Integer dot=partial.get(word);
            if(!known&&gone==null&&dot==null)continue;
            if(out==null)out=new StringBuilder();
            out.append(word).append(known?" safe ":" ");
            if(gone!=null)out.append(gone[0]).append(' ').append(gone[1]).append(' ');
            if(dot!=null)out.append("dot ").append(dot).append(' ');
        }
        return out==null?"":out.toString();
    }
    /** Why an earlier check of this variable no longer counts. */
    String history(String v){
        int[] change=lost.get(v);
        if(change!=null)return " Line "+change[0]+" ruled out missing values, but line "+change[1]+" can add them back.";
        Integer dot=partial.get(v);
        return dot==null?"":" Line "+dot+" removes . only. This file also uses codes such as .a, which still pass.";
    }

    /** The current statement is judged with what was known before it, so its own effect waits for the next call. */
    void next(int line,Note note,String cmd,String prefix,boolean unknown,boolean inside){
        settle();captured=prefix.contains("cap");
        if(inside!=this.inside){
            this.inside=inside;
            if(inside){outer=safe;safe=new HashMap<>();}
            else{safe=outer==null?new HashMap<>():outer;outer=null;}
        }
        if(safe.isEmpty()&&saved==null&&!ACTIVE.contains(cmd))return;
        if(!loop.isEmpty()&&note.text.indexOf('`')>=0)note=new Note(note.text.replace("`"+loop+"'",EACH_NAME));
        this.note=note;text=note.text;command=cmd;this.line=line;this.unknown=unknown;
    }
    void forget(){text=null;reset(line);saved=null;}
    void open(String s,int at){
        settle();
        // A failed assert inside capture { } stops only that block.
        boolean plain=!captured&&(s.startsWith("{")||s.regionMatches(true,0,"qui",0,3)||s.regionMatches(true,0,"noi",0,3));
        if(!plain){
            Matcher each=EACH.matcher(s);
            if(uncertain==0&&loop.isEmpty()&&each.matches()){
                loop=each.group(1);members=List.of(each.group(2).strip().split("\\s+"));loopBlock=true;spoiled.clear();
            }
            uncertain++;
            if(!safe.isEmpty()&&(s.regionMatches(true,0,"for",0,3)||s.regionMatches(true,0,"while",0,5)))ahead(at);
        }
        blocks.push(plain);
    }
    void close(){
        settle();
        if(blocks.isEmpty()||blocks.pop())return;
        uncertain--;
        if(uncertain==0&&loopBlock){
            Integer checked=safe.remove(EACH_NAME);lost.remove(EACH_NAME);partial.remove(EACH_NAME);
            loop="";loopBlock=false;
            if(checked!=null)for(String v:members)if(!spoiled.contains(v))add(v,checked);
            members=List.of();
        }
    }
    /** On its second pass, a loop starts from whatever its last line left behind. */
    private void ahead(int from){
        int margin=indent(doc.row(from)),last=Math.min(doc.count(),from+400);
        for(int n=from+1;n<=last&&!safe.isEmpty();n++){
            String row=doc.row(n);
            if(row.isBlank())continue;
            if(indent(row)<=margin&&row.stripLeading().startsWith("}"))return;
            Matcher head=HEAD.matcher(row);if(!head.find())continue;
            String cmd=Library.command(head.group(1));
            if(FRESH.contains(cmd))reset(n);
            else if(cmd.equals("replace")||cmd.equals("rename")||CHANGES.contains(cmd))mentioned(row,n);
        }
    }
    private static int indent(String row){
        int n=0;for(int i=0;i<row.length()&&Character.isWhitespace(row.charAt(i));i++)n+=row.charAt(i)=='\t'?4:1;
        return n;
    }
    private boolean certain(){return !captured&&(uncertain==0||uncertain==1&&loopBlock);}
    private void add(String v,int at){
        if(safe.size()<MAX){safe.put(v,at);lost.remove(v);partial.remove(v);}
    }
    private void remove(String v,int at){
        if(loopBlock&&members.contains(v))spoiled.add(v);
        drop(v,at);
        if(v.equals(EACH_NAME))for(String x:members)drop(x,at);
    }
    private void drop(String v,int at){
        Integer checked=safe.remove(v);
        if(checked!=null&&lost.size()<MAX&&checked!=at)lost.put(v,new int[]{checked,at});
    }
    private void reset(int at){
        spoiled.addAll(members);
        for(String v:List.copyOf(safe.keySet()))remove(v,at);
        partial.clear();
    }
    private void mentioned(String s,int at){
        if(s.indexOf('`')>=0||s.indexOf('$')>=0||s.indexOf('*')>=0||s.indexOf('?')>=0||s.indexOf('-')>=0||s.contains("_all")){reset(at);return;}
        for(String v:members)if(Logic.includes(s,v))spoiled.add(v);
        for(String v:List.copyOf(safe.keySet()))if(Logic.includes(s,v))remove(v,at);
    }
    private void settle(){
        if(text==null)return;
        String s=text;text=null;
        switch(command){
            case "assert":{
                int comma=Checks.topComma(s);
                String e=comma<0?s:s.substring(0,comma);
                if(!certain()||comma>=0&&s.indexOf("rc0",comma)>0||e.length()<8||QUALIFIER.matcher(e).find())return;
                learn(holds(e.substring(6),true,0));return;
            }
            case "isid":
                // Without missok, isid stops when an identifier is missing.
                if(certain()&&s.indexOf(',')<0&&!QUALIFIER.matcher(s).find()&&s.matches("(?i)isid[\\s\\w]+")){
                    List<String> names=List.of(s.strip().split("\\s+"));
                    for(String v:names.subList(1,names.size()))add(v,line);
                }
                return;
            case "keep":case "drop":{
                Matcher m=SUBSET.matcher(s);boolean keep=command.equals("keep");
                if(m.matches()){
                    if(certain()&&!IN.matcher(m.group(1)).find())learn(holds(m.group(1),keep,0));
                }else if(!keep)mentioned(s,line);
                return;
            }
            case "generate":case "replace":assign(s);return;
            case "egen":case "duplicates":{
                // Counts, totals and tags are filled for every observation unless if or in leaves some out.
                Matcher m=(command.equals("egen")?TOTAL:TAG).matcher(s);
                if(m.matches()&&certain()&&!QUALIFIER.matcher(s).find())add(m.group(1),line);
                else if(command.equals("egen")){
                    // Only the new variable changes. The ones it is computed from stay as they are.
                    Matcher made=CREATES.matcher(s);
                    if(made.find())remove(made.group(1),line);else mentioned(s,line);
                }
                return;
            }
            case "rename":case "ren":case "rena":case "renam":{
                Matcher m=RENAME.matcher(s);
                if(!m.matches()){mentioned(s,line);return;}
                Integer at=safe.remove(m.group(1));lost.remove(m.group(2));
                if(at==null||!certain())safe.remove(m.group(2));else add(m.group(2),at);
                return;
            }
            case "preserve":saved=new HashMap<>(safe);return;
            case "restore":
                if(s.matches("(?i).*,\\s*not\\b.*")){saved=null;return;}
                if(saved==null||!certain())reset(line);
                else{safe=new HashMap<>(saved);lost.clear();partial.clear();}
                if(!s.contains("preserve"))saved=null;
                return;
            case "set":if(s.matches("(?i)set\\s+obs\\b.*"))reset(line);return;
            case "mata":if(s.contains("st_"))reset(line);return;
            case "if":case "else":
                if(s.endsWith("{"))return;
                for(String w:s.split("\\W+"))if(FRESH.contains(w)){reset(line);return;}
                mentioned(s,line);return;
            default:
                if(safe.isEmpty()&&!loopBlock&&partial.isEmpty())return;
                if(unknown||FRESH.contains(command)||note.clears())reset(line);
                else if(CHANGES.contains(command)||note.replaces())mentioned(s,line);
        }
    }
    private void learn(Set<String> names){
        for(String v:names){
            if(!v.startsWith("."))add(v,line);
            else{
                // x != . leaves .a to .z. That matters only where such codes are in use.
                String name=v.substring(1);
                if(names.contains(name)||safe.containsKey(name))continue;
                if(extended==null)extended=EXTENDED.matcher(doc.text).find();
                if(extended)partial.put(name,line);else add(name,line);
            }
        }
    }
    private static boolean part(char c){return Character.isLetterOrDigit(c)||c=='_';}
    private void assign(String s){
        Assignment a=note.assign();
        if(a==null){mentioned(s,line);return;}
        a.split();
        boolean known=a.first.isEmpty()||a.first.equals("_n")||a.first.equals("_N")||safe.containsKey(a.first);
        boolean finite=a.logical||known&&finite(a.expression),replace=command.equals("replace");
        String target=a.target;
        if(!finite){remove(target,line);return;}
        if(replace&&safe.containsKey(target))return;
        // "replace x = 0 if missing(x)" fills every gap, so no missing value is left.
        if(certain()&&(!a.some||replace&&!a.range&&holds(a.condition,false,0).contains(target)))add(target,line);
    }
    /** A comparison or logical operator outside parentheses makes the whole result 0 or 1. */
    private static boolean logical(String e){
        int depth=0;
        for(int i=0;i<e.length();i++){
            char c=e.charAt(i);
            if(c=='('||c=='[')depth++;else if(c==')'||c==']')depth--;
            else if(depth==0&&(c=='&'||c=='|'||c=='<'||c=='>'||c=='='&&i>0&&"=!~".indexOf(e.charAt(i-1))>=0))return true;
        }
        return false;
    }
    /** Arithmetic on numbers and variables known to be nonmissing stays nonmissing. */
    private boolean finite(String e){
        if(e.isBlank()||e.length()>300)return false;
        for(int i=0;i<e.length();){
            char c=e.charAt(i);
            if(Character.isWhitespace(c)||"+-*()".indexOf(c)>=0){i++;continue;}
            boolean over=c=='/';
            if(over)do i++;while(i<e.length()&&Character.isWhitespace(e.charAt(i)));
            int from=i;
            while(i<e.length()&&(Character.isLetterOrDigit(e.charAt(i))||e.charAt(i)=='_'||e.charAt(i)=='.'))i++;
            String word=e.substring(from,i);
            if(LITERAL.matcher(word).matches()){if(over&&word.matches("[0.]+"))return false;continue;}
            if(over||!safe.containsKey(word)&&!word.equals("_n")&&!word.equals("_N"))return false;
            while(i<e.length()&&Character.isWhitespace(e.charAt(i)))i++;
            if(i<e.length()&&(e.charAt(i)=='('||e.charAt(i)=='['))return false;
        }
        return true;
    }
    /**
     * Variables that cannot be missing where e is true, or where e is false.
     * De Morgan does the work: "not (a | b)" is "not a and not b". A leading
     * dot marks a variable for which only the plain missing value is ruled out.
     */
    static Set<String> holds(String e,boolean truth,int depth){
        e=e.strip();
        if(depth>12||e.isEmpty()||e.length()>2000)return Set.of();
        for(char op:new char[]{'|','&'}){
            List<String> parts=split(e,op);
            if(parts.size()<2)continue;
            // All parts must hold, or only one of them is known to.
            boolean all=(op=='&')==truth;
            Set<String> out=null;
            for(String part:parts){
                Set<String> x=holds(part,truth,depth+1);
                if(out==null)out=new LinkedHashSet<>(x);else if(all)out.addAll(x);else out.retainAll(x);
            }
            return out;
        }
        if(wrapped(e))return holds(e.substring(1,e.length()-1),truth,depth+1);
        if((e.charAt(0)=='!'||e.charAt(0)=='~')&&wrapped(e.substring(1).strip()))return holds(e.substring(1),!truth,depth+1);
        Matcher call=CALL.matcher(e);
        if(call.matches()){
            if(call.group(1)!=null)truth=!truth;
            if(call.group(4)!=null&&call.group(4).equals("==")!=call.group(5).equals("1"))truth=!truth;
            String[] args=call.group(3).split(",");
            Set<String> out=new LinkedHashSet<>();
            if(call.group(2).toLowerCase(Locale.ROOT).startsWith("mi")){
                if(!truth)for(String x:args)if(NAME.matcher(x.strip()).matches())out.add(x.strip());
            }else if(truth&&args.length>1&&NAME.matcher(args[0].strip()).matches()){
                for(int i=1;i<args.length;i++)if(!LITERAL.matcher(args[i].strip()).matches())return Set.of();
                out.add(args[0].strip());
            }
            return out;
        }
        if(IS_NAME.matcher(e).matches())return truth?Set.of():Set.of(e);
        String name,op,value;
        Matcher m=COMPARE.matcher(e);
        if(m.matches()){name=m.group(1);op=m.group(2);value=m.group(3);}
        else{
            m=FLIPPED.matcher(e);if(!m.matches())return Set.of();
            name=m.group(3);value=m.group(1);op=m.group(2);
            op=op.charAt(0)=='<'?'>'+op.substring(1):op.charAt(0)=='>'?'<'+op.substring(1):op;
        }
        if(!truth)op=op.equals("<")?">=":op.equals("<=")?">":op.equals(">")?"<=":op.equals(">=")?"<":op.equals("==")?"!=":"==";
        if(value.startsWith(".")&&value.length()<=2&&!value.matches("\\.\\d"))
            return value.equals(".")?op.equals("<")?Set.of(name):op.equals("!=")||op.equals("~=")?Set.of("."+name):Set.of():Set.of();
        return op.startsWith("<")||op.equals("==")?Set.of(name):Set.of();
    }
    private static List<String> split(String e,char op){
        List<String> out=new ArrayList<>();int depth=0,from=0;
        for(int i=0;i<e.length();i++){
            char c=e.charAt(i);
            if(c=='('||c=='[')depth++;else if(c==')'||c==']')depth--;
            else if(c==op&&depth==0){out.add(e.substring(from,i));from=i+1;}
        }
        out.add(e.substring(from));return out;
    }
    /** One pair of parentheses around the whole expression. */
    private static boolean wrapped(String e){
        if(e.length()<2||e.charAt(0)!='('||e.charAt(e.length()-1)!=')')return false;
        int depth=0;
        for(int i=0;i<e.length()-1;i++){
            char c=e.charAt(i);
            if(c=='(')depth++;else if(c==')'&&--depth==0)return false;
        }
        return true;
    }
}
