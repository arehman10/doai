package doai;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.*;

/**
 * Remember which variables the code above has already shown to be nonmissing.
 * "income > 5000" is a risk only while nothing earlier rules missing values out.
 * Forget a variable as soon as a statement may change it, and forget all of them
 * when the data may be replaced. When in doubt, forget: a repeated warning costs
 * less than a missed one.
 *
 * What a block proves holds until the block closes. A loop starts its second pass
 * from what its last line leaves behind, so its body is read once in advance.
 */
final class Guards {
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    private static final String V=Logic.V;
    private static final Pattern SIMPLE_XTILE=rx("^xtile\\s+("+V+")\\s*=\\s*("+V+")(?:\\s*,\\s*(?:nq|nquantiles)\\s*\\(\\s*\\d+\\s*\\))?\\s*$");
    private static final Pattern QUALIFIER=rx("\\s(?:if(?:\\s|(?=[(!~]))|in\\s)"),IS_NAME=Pattern.compile("^"+V+"$");
    static final Pattern IN=rx("\\sin\\s"),SUBSET=rx("^\\w+\\s+if\\b\\s*(.+)$"),RENAME=rx("^\\w+\\s+("+V+")\\s+("+V+")\\s*$");
    private static final Pattern EACH=rx("^foreach\\s+("+V+")\\s+(?:in|of\\s+var(?:l(?:i(?:s(?:t)?)?)?)?)\\s+([a-z_][\\w\\s]*?)\\s*\\{$");
    private static final Pattern LOOP=rx("^(foreach|forv\\w*)\\s++("+V+")\\s*+(=|in\\b|of\\s++\\w+)\\s*+(.*+)$");
    static final Pattern FOR=rx("^for\\s++(?:(?-i:X)\\s++in\\s++)?(?:var\\w*|any|new\\w*|num\\w*)\\s++([^:\\\\]++):\\s*+(.+)$");
    static final Pattern HEAD=rx("^\\s*+(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++)|(?:by\\w*|vers\\w*|xi|svy)\\b[^:]*+:\\s*+|nobreak\\s++)*+([a-z_]\\w*)");
    static final Pattern LOCAL=rx("^\\w+\\s+("+V+")");

    static final Pattern MAKES=rx("^egen\\s+(?:(byte|int|long|float|double|str\\w*)\\s+)?("+V+")\\s*=\\s*("+V+")\\s*\\((.*)$");
    private static final Pattern TAG=rx("^dup\\w*\\s+t(?:ag?)?\\b[^,]*,\\s*g(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*("+V+")\\s*\\)\\s*$");
    private static final Pattern CLEARS=rx(",.*\\bclear\\b"),REPLACES=rx(",.*\\breplace\\b"),FORCE=rx(",.*\\bforce\\b"),APART=rx(",.*\\b(?:g|gen|gene\\w*|pre\\w*)\\s*\\(");
    /** For a pattern that starts with the comma before the options. Only the first comma can be that one. A search
     * that starts again at every comma takes seconds in a matrix with thousands of numbers. */
    static Matcher option(Pattern p,String s){int at=s.indexOf(',');return p.matcher(s).region(at<0?s.length():at,s.length());}
    /** The observations or their values can all be different afterwards. */
    private static final Set<String> FRESH=Set.of("use","us","u","sysuse","webuse","clear","import","insheet","infile","infix","input",
        "append","merge","joinby","cross","reshape","collapse","contract","restore","frame","frames","xpose","fillin","tsfill","tsappend",
        "insobs","stack","simulate","bootstrap","statsby","odbc","jdbc","mi","snapshot","do","run","include","edit","ed","python","java","cwf","frget","haver","icd9","getmata");
    /** These can put a missing value into an existing variable. */
    private static final Set<String> CHANGES=Set.of("mvdecode","destring","tostring","impute","ipolate","encode","decode","predict","clonevar","split","drawnorm","recast");
    /** With generate(), these leave the old variables as they are. */
    private static final Pattern NOT=rx(",.*\\bnot\\b");
    static final Pattern MADE=rx(",.*\\bg(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(([^()]*)\\)");
    /** These name a new variable in some other way. */
    private static final Set<String> CREATES=Set.of("xtile","pctile","separate","tabulate","predict","egenmore","matrix","svmat","levelsof","fillin","stset","xi");
    /** Observations with a missing value in one of the variables are not in the estimation sample. */
    static final Set<String> ESTIMATES=Set.of("regress","logit","probit","logistic","poisson","nbreg","ologit","oprobit","mlogit","tobit","xtreg","xtlogit","xtprobit","areg","glm","cloglog","qreg","heckprobit","intreg","mean","total","proportion");
    /** These leave the results of an estimation alone. */
    private static final Set<String> QUIET=Set.of("label","lab","format","order","display","summarize","count","list","sort","gsort","compress","notes","note","describe","codebook","set","local","global","scalar",
        "matrix","predict","margins","test","testparm","lincom","estat","esttab","estout","outreg2","tabulate","tabstat","save","export","graph","twoway","histogram","preserve","version","capture","tempvar","tempname","tempfile");
    /** merge, keep(master match) keeps the values that were in memory. */
    static final Pattern ROWS_KEPT=rx("\\b(?:keep|assert)\\s*\\(\\s*(?:(?:mas\\w*|mat\\w*|[1345])\\s*)+\\)"),UNMATCHED=rx("\\bunm\\w*\\s*\\(\\s*(\\w+)\\s*\\)");
    static final Pattern STAT=rx("\\(\\s*(\\w+)\\s*\\)|("+V+")\\s*=\\s*("+V+")(?![\\w*?-])|("+V+")(?![\\w*?-])|\\S+");
    /** collapse gives these a number even where every value is missing. */
    private static final Set<String> SUMS=Set.of("sum","rawsum","count","percent"),MIDDLES=Set.of("mean","median","min","max","first","last","firstnm","lastnm","iqr");
    /** The replace option of these commands is about a file, not about a variable. */
    private static final Set<String> FILES=Set.of("twoway","scatter","line","histogram","kdensity","coefplot","marginsplot","binscatter","grc1leg","save","saveold","export","outsheet","outfile","graph","log","cmdlog","copy","file","post","postfile","translate","label","lab",
        "putexcel","putdocx","putpdf","collect","estimates","est","table","etable","esttab","estout","outreg","outreg2","tabout","texsave","asdoc","graphexport");
    private static final Set<String> ACTIVE=Set.of("assert","drop","keep","isid","replace","generate","egen","duplicates","clonevar","for","recode","mvencode","markout","collapse","contract");
    /** recode x y (old = new "label") ..., or without parentheses. */
    private static final Pattern RECODE=rx("^recode\\s+([a-z_][\\w\\s]*?)\\s*(\\([^,]*\\)|(?:[\\w./*-]+\\s*=\\s*[\\w.-]+\\s*)+)\\s*(?:,\\s*(.*))?$");
    static final Pattern RULE=rx("\\(([^()=]*)=([^()=]*)\\)|([\\w./*-]+)\\s*=\\s*([\\w.-]+)");static final Pattern NEW=rx("^g(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*([\\w\\s]+?)\\s*\\)\\s*(?:lab\\w*\\s*\\([^()]*\\)\\s*)?$");
    private static final Pattern ENCODE=rx("^mvencode\\s+([a-z_][\\w\\s]*?)\\s*,\\s*mv\\s*\\(\\s*-?\\d+\\s*\\)\\s*(?:o\\w*\\s*)?$");
    static final Pattern NUMBER=Pattern.compile("^-?\\d+(?:\\.\\d*)?\\s*(?:~.*)?$"),LEAVES=rx("\\bcontinue\\b");
    /** egen functions that give a number to every observation, whatever they read. */
    private static final Set<String> COUNTS=Set.of("count","total","sum","tag","rowtotal","rownonmiss","rowmiss","anycount","anymatch","seq");
    /** These are complete when what they read is complete. A standard deviation is not: it needs two observations. */
    private static final Set<String> COMPLETE=Set.of("min","max","mean","median","iqr","rank","group");
    /** One complete variable in the row is enough. */
    private static final Set<String> ROWS=Set.of("rowmin","rowmax","rowmean","rowmedian","rowfirst","rowlast");
    /** Stands for `v' in the body of a foreach with a plain list of names. */
    static final String EACH_NAME="doai_each_";
    private static final int MAX=1200,TIES=4000;
    /** A fact names at most this many other variables. A running total would otherwise carry all that went into it from line to line. */
    private static final int WITH=100;
    /** These split the records of one person or join them. A new record has no value in some variables. */
    private static final Pattern FILLS=rx("^stfill\\s+([^,]*?)(?:\\s+(?:if|in)\\s[^,]*)?(,.*)?$"),BASELINE=rx("\\bb\\w*");
    private static final Set<String> SPLITS=Set.of("stsplit","stfill","snapspan","sttocc");
    /** stset time, failure(died): stsplit leaves died missing in all records of a person but the last. The other variables are copied. */
    private static final Pattern FAILURE=rx(",.*\\bf(?:a(?:i(?:l(?:u(?:r(?:e)?)?)?)?)?)?\\s*\\(\\s*("+V+")");
    private static Set<String> failure(String s){
        Matcher m=option(FAILURE,s);if(m.lookingAt()&&IS_NAME.matcher(m.group(1)).matches())return Set.of(m.group(1));
        return s.indexOf('`')>=0||s.indexOf('$')>=0||s.contains("fail")?null:Set.of();
    }
    /** The failure variables of all stset lines so far. After a merge or restore, one of them can still be the one that counts. */
    private final Set<String> failures=new HashSet<>();
    /** The last stset has it in a macro. */
    private boolean veiled;
    private static final Tie EMPTY=new Tie(Set.of(),true,0);

    private static final Pattern WRITTEN=rx("^(\\w+)\\s+(?:(?:str\\w*|double|long|float|int|byte)\\s+)?((?=\\w*+[`$])(?:\\w++|`[^`']*'|\\$\\w+)++)(?::"+V+")?\\s*(=)(?!=)\\s*(.*)");
    /** What the text of a statement says on its own. It is kept with the parsed statement between edits. */
    static final class Note {
        final String text;
        private Assignment assign;
        private List<Expression> tests;
        private boolean read,options,clears,replaces;
        private Assignment loose;private boolean searched;
        private String made;private Matcher recode,list;private boolean ruled,listed;
        private Boolean random;
        /** The statement draws random numbers. */
        boolean random(){
            if(random==null)random=text.indexOf('(')>=0&&Conditions.RANDOM.matcher(text).find();
            return random;
        }
        /** Conditions keeps here what it reads from a recode, together with the strings that it depends on. */
        Object kept;
        /** Each variable is tested once in every condition. */
        Boolean apart;
        private Map<String,Set<String>> named;
        /** The variables that a finding about this statement names. */
        Set<String> named(String detail){
            if(named==null)named=new HashMap<>(2);else if(named.size()>8)named.clear();
            return named.computeIfAbsent(detail,Repairs::names);
        }
        Note(String text){this.text=text;}
        private Note other;
        /** The same line with a name in place of a loop variable, or the command behind an if. The last one stays, because the next check asks for it again. */
        Note as(String t){if(t.equals(text))return this;if(other==null||!other.text.equals(t))other=new Note(t);return other;}
        /** The variable in gen() or generate(), after a comma. */
        String made(){
            if(made==null){
                Matcher m=text.indexOf('(')<0||text.indexOf(',')<0?null:Checks.IND.matcher(text);
                made=m!=null&&m.find()&&text.lastIndexOf(',',m.start())>=0?m.group(1):"";
            }
            return made;
        }
        Matcher recode(){if(!ruled){Matcher m=RECODE.matcher(text);if(m.matches())recode=m;ruled=true;}return recode;}
        /** replace x = 1 if inlist(y, 2, 3) */
        Matcher list(){if(!listed){Matcher m=Logic.LIST.matcher(text);if(m.matches())list=m;listed=true;}return list;}
        /** The parts of "x = value", or null. */
        Assignment assign(){
            if(!read){
                Matcher m=Checks.ASSIGN.matcher(text);
                if(m.find())assign=new Assignment(m,text);
                read=true;
            }
            return assign;
        }
        /** The same, also when a macro is part of the name, as in high`i'. */
        Assignment written(){
            if(assign()!=null)return assign;
            if(!searched){
                Matcher m=WRITTEN.matcher(text);
                if(m.find())loose=new Assignment(m,text);
                searched=true;
            }
            return loose;
        }
        /** The conditions after if, while or assert. Positions count from the start of the statement. */
        List<Expression> tests(){
            if(tests==null){
                tests=new ArrayList<>(1);Matcher m=Checks.CONDITION.matcher(text);
                for(int i=0;i<16&&m.find();i++){Expression e=Expression.read(text,m.end(),text.length());if(e!=null)tests.add(e);}
            }
            return tests;
        }
        private void options(){
            if(options)return;
            if(text.indexOf(',')>=0){clears=option(CLEARS,text).lookingAt();replaces=option(REPLACES,text).lookingAt();}
            options=true;
        }
        boolean clears(){options();return clears;}
        boolean replaces(){options();return replaces;}
    }
    static final class Assignment {
        final String target,sign,value,type;
        final int start,from;
        private boolean split,some,range;
        private Boolean capped;
        private Set<String> names;private List<String> words;
        /** Every name in the value and the condition. */
        Set<String> names(){
            if(names==null){names=new LinkedHashSet<>();if(result()!=null)result().names(names);if(where()!=null)where().names(names);}
            return names;
        }
        List<String> words(){if(words==null)words=Conditions.words(value);return words;}
        private int at;
        private Expression result,where;
        Assignment(Matcher m,String text){target=m.group(2);sign=m.group(3);value=m.group(4);start=m.start(2);from=m.start(4);type=text.substring(m.end(1),m.start(2)).strip().toLowerCase(Locale.ROOT);}
        private void split(){
            if(split)return;
            Matcher q=QUALIFIER.matcher(value);some=q.find();range=some&&IN.matcher(value).find();
            result=Expression.all(some?value.substring(0,q.start()):Checks.topComma(value)<0?value:value.substring(0,Checks.topComma(value)));
            if(some&&value.regionMatches(true,q.start()+1,"if",0,2)){at=q.end();where=condition(value.substring(at));}
            split=true;
        }
        /** Where the condition starts in the value. Its positions count from there. */
        int at(){split();return at;}
        /** The statement is limited to a range of observations. */
        boolean ranged(){split();return range;}
        /** The new value, or null when it cannot be read. */
        Expression result(){split();return result;}
        /** The if condition, or null when there is none or it cannot be read. */
        Expression where(){split();return where;}
        /** Some observations may be left out. */
        boolean some(){split();return some;}
    }
    /** The condition after if, without a range or options. Null when something else is left over. */
    static Expression condition(String s){
        Expression x=Expression.padded(s,0,s.length());if(x==null)return null;
        int i=x.to;while(i<s.length()&&(Character.isWhitespace(s.charAt(i))||s.charAt(i)==')'))i++;
        return i==s.length()||",[{".indexOf(s.charAt(i))>=0||s.regionMatches(true,i,"in ",0,3)?x:null;
    }
    /** Where one of these variables is missing, the owner is missing too. */
    private static final class Tie {
        final Set<String> names;final boolean all;final int at;
        Tie(Set<String> names,boolean all,int at){this.names=names;this.all=all;this.at=at;}
    }
    /** Where a variable such as touse is 1, these are not missing. "none" means that it is never 1 so far, "unit" that it holds only 0, 1 and missing,
     * and "whole" that it holds no fraction and nothing below 0. */
    private static final class Flag {
        final Set<String> names;final boolean none,unit,whole;final int at;
        Flag(Set<String> names,boolean none,boolean unit,boolean whole,int at){this.names=names;this.none=none;this.unit=unit;this.whole=unit||whole;this.at=at;}
    }
    /** A continue. The lines below it do not run for every name, except where it has shown that a name needs no more. */
    private static final class Stop {
        final int line;
        /** Nothing is missing in these when the pass ends here. */
        final Set<String> fine;
        /** The pass ends here only for these names of the list. Null when nobody knows. */
        final Set<String> skipped;
        Stop(int line,Set<String> fine,Set<String> skipped){this.line=line;this.fine=fine;this.skipped=skipped;}
    }
    /** What was known when a block opened, for the facts that the block changes. */
    private static final class Scope {
        final boolean sure,each;final Object kept;
        /** capture { }: an error can leave the block at any line. */
        boolean caught;
        List<Stop> stops=List.of();
        /** Proved for its name in the list when the loop was over. */
        final Set<String> shown=new HashSet<>();
        /** Every line of the block runs, for every name in the list. */
        boolean whole(){return sure&&stops.isEmpty();}
        /** What a line of the block says about this variable holds for all passes, or for this one. */
        boolean proves(String form,String member,int line){
            if(!sure)return false;
            for(Stop x:stops)if(x.line<=line&&!x.fine.contains(form)&&(x.skipped==null||member!=null&&x.skipped.contains(member)))return false;
            return true;
        }
        final Map<String,Integer> safe=new HashMap<>();final Map<String,Tie> tied=new HashMap<>();final Set<String> partial=new HashSet<>();
        final Map<String,Flag> flags=new HashMap<>();
        /** The names in State.apart when the block opened. */
        final Set<String> apart=new HashSet<>();
        Scope(boolean sure,boolean each,Object kept){this.sure=sure;this.each=each;this.kept=kept;}
    }
    /** The facts at one point. A program body starts with none. */
    private static final class State {
        final Map<String,Integer> safe=new HashMap<>();
        Map<String,Integer> kept;
        /** Complete numbers that a byte or an int may not be able to hold: the line, and the largest number that fits. */
        final Map<String,int[]> narrow=new HashMap<>();
        final Map<String,Integer> partial=new HashMap<>();
        final Map<String,int[]> lost=new HashMap<>();
        Map<String,Tie> tied=new HashMap<>(),keptTies;
        Map<String,Integer> keptApart=Map.of();
        final Map<String,Flag> flags=new HashMap<>();
        int keptAt;
        /** Variables named only through a macro or a wildcard in drop. Another command may create them again. */
        final Set<String> doubtful=new HashSet<>();
        final Deque<Boolean> plain=new ArrayDeque<>();
        final Deque<Scope> scopes=new ArrayDeque<>();
        Map<String,Shape> bound=new HashMap<>();
        String loop="";List<String> members=List.of();Set<String> each=Set.of();
        /** What the loop has proved for its variable before another line changed one of the names. It still holds for the other names. */
        final Map<String,Integer> apart=new HashMap<>();
        /** What the loop body changes, by name or by a pattern. Another pass can undo what this one proves. */
        final Set<String> touched=new HashSet<>();
        final List<Shape> blurred=new ArrayList<>();
        boolean wiped;
        /** Names with the loop variable in them that some fact is about, and the flags that say something about such a name. */
        final Set<String> forms=new HashSet<>(),flagged=new HashSet<>();
        /** The failure variable of the last stset. Null when it is not known. */
        Set<String> failed;
        /** Variables such as x - x[_n-1] that are missing only in the first or the last observation of a by group, with that group. */
        final Map<String,String> edges=new HashMap<>();
        /** The variables that the data were sorted by when these were made. */
        List<String> ordered=List.of();
        /** What a variable holds where another one is missing, by its name: gen size = 9 if emp == . */
        final Map<String,Set<String>> answers=new HashMap<>();
        /** The line that loaded the data in memory. */
        int loaded=-1;
        void loop(String name,List<String> list){loop=name;members=list;each=new HashSet<>(list);touched.clear();blurred.clear();forms.clear();flagged.clear();apart.clear();wiped=false;}
    }
    /** "proof" is for what later lines may rely on. In "x > 5 & x < `top'", the writer has thought of missing values, whatever the macro holds.
     * "drop if x > `top'" removes them only if it holds a number. */
    private class Known implements Expression.Facts {
        final boolean proof;
        Known(boolean proof){this.proof=proof;}

        @Override public boolean quoted(){return !proof;}
        @Override public boolean moment(Expression e){return Guards.this.moment(e);}
        @Override public Set<String> below(String v){Flag f=now.flags.get("!"+v);return f==null||!f.whole?Set.of():valid(f);}
        @Override public boolean test(String v){return safe(v);}
        @Override public Set<String> implied(String v,boolean one){
            // A missing value counts as true, so without "== 1" the flag itself must be complete.
            Flag f=now.flags.get(v);return f==null||!one&&!safe(v)?Set.of():valid(f);
        }
        @Override public Set<String> cleared(String v){Flag f=now.flags.get("!"+v);return f==null?Set.of():valid(f);}
        @Override public Set<String> other(String v){Flag f=now.flags.get("!"+v);return f==null||!f.unit||!safe(v)?Set.of():valid(f);}
        @Override public Set<Character> codes(String v){return Guards.this.codes(v);}
        @Override public Set<String> inner(boolean last){
            if(now.edges.isEmpty())return Set.of();
            Set<String> out=new LinkedHashSet<>();String group=group(last);for(var e:now.edges.entrySet())if(e.getValue().equals(group))out.add(e.getKey());return out;
        }
        @Override public boolean number(Expression e){
            String t=e.text;
            switch(e.kind){
                case NAME:return stored(t)&&stored.filled(t)&&(!proof||!stored.unsure(t));
                case UNKNOWN:
                    if(t.startsWith("$")){Shape g=global(t);return Rx.matches(t,"\\$\\w+")&&(g==null?!proof:g.number());}
                    // r(table)[4,1] is one number of a stored matrix.
                    if(t.startsWith("r(")||t.startsWith("e("))return true;
                    if(!t.startsWith("`")||t.length()<3)return false;
                    int open=0,close=0;for(;close<t.length();close++){char c=t.charAt(close);if(c=='`')open++;else if(c=='\''&&--open==0)break;}
                    if(close!=t.length()-1)return false;
                    // hi_`v' inside a macro name is one of several macros. ``v'' can hold the name of a variable.
                    if(t.indexOf('\'')!=close)return !proof&&Character.isLetter(t.charAt(1));
                    // A loop over variables or a tempvar holds the name of a variable.
                    String v=t.substring(1,close);Shape bound=now.bound.get(v);
                    return !v.equals(now.loop)&&(bound==null?!proof:bound.number());
                case CALL:
                    if(e.parts.size()!=1)return false;
                    // Without the detail option, summarize leaves r(p99) empty, and drop empties all of r().
                    // After "summarize wage if race == 9" nobody knows whether there was such a row.
                    if(t.equals("r"))return results==null||results.has(e.parts.get(0).text,proof);
                    return t.equals("scalar")||t.equals("c")||t.equals("e")&&!e.parts.get(0).text.equals("sample");
                default:return false;
            }
        }
        @Override public boolean full(Expression macro){
            String t=macro.text;int n=t.length();if(n<3||t.charAt(0)!='`'||t.indexOf('\'')!=n-1)return false;
            Shape bound=now.bound.get(t.substring(1,n-1));return bound!=null&&bound.full();
        }
    }
    final Expression.Facts facts=new Known(false);
    private final Expression.Facts proof=new Known(true);
    /** What the line itself says, without the flags and groups of earlier lines. */
    final Expression.Facts own=new Known(false){
        @Override public Set<String> below(String v){return Set.of();}
        @Override public Set<String> implied(String v,boolean one){return Set.of();}
        @Override public Set<String> cleared(String v){return Set.of();}
        @Override public Set<String> other(String v){return Set.of();}
        @Override public Set<String> inner(boolean last){return Set.of();}
    };
    /** What the lines above make likely. That is enough to be silent about a test in a longer condition. */
    final Expression.Facts near=new Known(false){
        @Override public boolean test(String v){return likely.test(v);}
        @Override public Set<String> implied(String v,boolean one){
            if(!one&&!likely.test(v))return Set.of();
            Set<String> out=new LinkedHashSet<>(likely.with(v));Flag f=now.flags.get(v);if(f!=null)out.addAll(valid(f));
            out.addAll(likely.heads(v,true));return out;
        }

        @Override public Set<String> cleared(String v){Set<String> x=likely.heads(v,false),out=super.cleared(v);if(x.isEmpty())return out;out=new LinkedHashSet<>(out);out.addAll(x);return out;}
        @Override public Set<String> other(String v){Set<String> x=likely.heads(v,false),out=super.other(v);if(x.isEmpty())return out;out=new LinkedHashSet<>(out);out.addAll(x);return out;}
        @Override public boolean full(Expression e){return super.full(e)||likely.end(e.text);}
        @Override public Set<String> past(String counter,String op,Expression b){return likely.past(counter,op,b);}
    };
    final Likely likely;
    Set<String> known(){return now.safe.keySet();}
    boolean narrow(String v){return now.narrow.containsKey(v);}
    /** The prefix of the current statement, and what it says about the groups. */
    private String prefix="";private Sorting.By by;private boolean read;
    private Sorting.By by(){if(!read){by=grouped?Sorting.By.read(prefix):null;read=true;}return by;}
    String group(boolean last){Sorting.By b=by();return (last?"last ":"first ")+(b==null?grouped?"?":"":b.unclear?"?":String.join(" ",b.keys));}
    /** These leave the observations in their order. */
    private static final Set<String> STILL=Set.of("generate","replace","egen","clonevar","rename","count","label","lab","format","order","summarize","tabulate","tab1","list","assert","display","drop","keep","local","global","scalar","notes","note","compress",
        "tempvar","describe","codebook","browse","levelsof","mvdecode","mvencode","recode","destring","tostring","encode","decode","");
    /** The statement changes a variable that says which observation comes first in its group. */
    private boolean shifts(String cmd,Note note){
        switch(cmd){
            case "generate":case "egen":case "clonevar":{Assignment a=note.written();return a!=null&&now.ordered.contains(a.target);}
            case "replace":{Assignment a=note.written();return a==null||!plain(a.target)||now.ordered.contains(a.target);}
            case "drop":if(SUBSET.matcher(note.text).matches())return false;break;
            case "recode":case "rename":case "mvencode":case "mvdecode":case "destring":case "tostring":case "encode":case "decode":break;
            default:return false;
        }
        for(String w:Rx.split(note.text,"[\\s,()=]+"))if(now.ordered.contains(w)||w.indexOf('*')>=0||w.indexOf('?')>=0||w.indexOf('`')>=0||w.indexOf('$')>=0||w.indexOf('-')>0||w.equals("_all"))return true;
        return false;
    }
    /** Another sort ends what is known about the first observation of a group. */
    private void sorted(){
        Sorting.By b=by();if(b==null&&grouped||b!=null&&b.unclear){now.edges.clear();return;}
        if(b==null||!b.sorts)return;
        List<String> keys=new ArrayList<>(b.keys);if(b.within!=null)keys.addAll(b.within);
        if(keys.size()>now.ordered.size()||!now.ordered.subList(0,keys.size()).equals(keys))now.edges.clear();
    }
    private static final Pattern NEXT=Pattern.compile("("+V+")\\[\\s*_n\\s*([-+])\\s*1\\s*\\]");
    /** x - x[_n-1] with a complete x: only the first observation of the group has no value. */
    private void edge(Assignment a){
        boolean back=a.value.contains("[");Expression value=a.result(),where=a.where();
        if(!back&&now.edges.isEmpty()||value==null||a.ranged()||a.some()&&(where==null||where.inner()==null))return;
        Sorting.By b=by();if(grouped&&(b==null||b.unclear))return;
        for(boolean last:new boolean[]{false,true}){
            if(where!=null&&where.inner()!=last)continue;
            Set<String> known=facts.inner(last);boolean[] beside={!known.isEmpty()||where!=null};
            Expression.Facts near=new Expression.Facts(){
                @Override public boolean test(String v){return safe(v)||known.contains(v);}
                @Override public boolean moment(Expression e){return Guards.this.moment(e);}
                @Override public boolean full(Expression e){
                    Matcher m=NEXT.matcher(e.text);if(!m.matches())return facts.full(e);
                    beside[0]=true;return m.group(2).equals(last?"+":"-")&&safe(m.group(1));
                }
            };
            if(!value.never(near)||!beside[0])continue;
            if(now.edges.isEmpty()){
                List<String> keys=new ArrayList<>();if(b!=null){keys.addAll(b.keys);if(b.within!=null)keys.addAll(b.within);}
                now.ordered=keys;
            }
            if(now.edges.size()<TIES){now.edges.put(a.target,group(last));if(!last)likely.start(a.target,group(false));form(a.target);track(a.target);}
            return;
        }
    }
    /** What is known about a global macro. ${rate} is read as $_rate_ here. */
    private Shape global(String t){Shape x=now.bound.get(t);return x==null&&t.startsWith("$_")&&t.endsWith("_")&&t.length()>3?now.bound.get("$"+t.substring(2,t.length()-1)):x;}
    /** What is in r() at this line, and what the current statement leaves there. Null when nobody knows, as at the start of a file. */
    private Results results,leaves;
    /** The macro holds a number, or a list of numbers as after levelsof. */
    boolean numeric(String macro){Shape x=now.bound.get(macro);return x!=null&&x.number();}
    private Set<String> scalars;
    /** Scalars and matrices that this file defines. */
    Set<String> scalars(){
        if(scalars==null){
            scalars=new HashSet<>();String s=doc.text;
            for(String word:List.of("sca","mat"))for(int i=s.indexOf(word);i>=0;i=s.indexOf(word,i+1)){
                if(i>0&&part(s.charAt(i-1)))continue;
                // return scalar n = 3 stores a result, not a scalar.
                int k=i-1;while(k>0&&(s.charAt(k)==' '||s.charAt(k)=='\t'))k--;
                if(k<i-1&&k>=2&&(s.startsWith("return",Math.max(0,k-5))||s.startsWith("ret",k-2)||s.startsWith("eret",Math.max(0,k-3))))continue;
                Matcher m=STORES.matcher(s).region(i,Math.min(s.length(),i+120)),form=FORMS.matcher(s).region(i,Math.min(s.length(),i+400));
                if(form.lookingAt()&&forms.size()<200)forms.add(Shape.of(ANY_MACRO.matcher(form.group(1)).replaceAll("*")));
                else if(m.lookingAt())scalars.add(m.group(1));
            }
            if(s.contains("st_num")||s.contains("st_mat"))for(Matcher m=MATA.matcher(s);m.find();)scalars.add(m.group(1));
            if(s.contains("sca"))Scalars.names(items,scalars);
        }
        return scalars;
    }
    private Scalars stored;
    /** The line of the statement that is judged now, also when it changes no data. */
    private int row;
    /** This name is a scalar here, and nothing in the file uses it as a variable. A program can run after the lines below it. */
    boolean stored(String v){
        if(scalars().isEmpty()||!scalars().contains(v))return false;
        if(stored==null)stored=new Scalars(doc,items);
        return stored.has(v,row,inside);
    }
    /** The scalar holds a number for sure, as after sca n=r(N) or sca z=1.96. sca m=r(mean) can be missing, and with a variable
     * tenure in the data, "if ten > 5" reads that one and not the scalar ten. */
    boolean counted(String v){return stored(v)&&stored.counted(v);}
    private final List<Shape> forms=new ArrayList<>();
    /** The data are in the order of this variable here: bysort id (day). */
    boolean orders(String v){Sorting.By b=by();return b!=null&&(b.keys!=null&&b.keys.contains(v)||b.within!=null&&b.within.contains(v));}
    /** Some line of the file makes a scalar or a matrix of this name. scalar m_`v' = r(mean) in a loop can make any name that starts with m_,
     * and Mata can make one that nobody can read here. The name may stand for a variable as well. */
    boolean named(String v){
        if(scalars().contains(v)||unnamed())return true;
        for(Shape p:forms)if(p.matches(v))return true;
        return false;
    }
    private Map<String,Integer> firsts;
    /** A name that some line gives to a scalar or a matrix stands for a variable here: no scalar has it, or the first one comes further down.
     * A matrix cannot stand in a condition without its brackets. */
    boolean column(String v,boolean flat){
        if(unnamed())return false;
        for(Shape p:forms)if(p.matches(v))return false;
        if(firsts==null){
            firsts=new HashMap<>();
            for(Checks.Item x:items)if(!x.foreign)for(String w:Scalars.stored(x))firsts.putIfAbsent(w,doc.line(x.pos));
            if(doc.text.contains("st_num"))for(Matcher m=MATA.matcher(doc.text);m.find();)firsts.merge(m.group(1),doc.line(m.start()),Math::min);
        }
        Integer first=firsts.get(v);return first==null||flat&&!inside&&first>row;
    }
    /** The same for another line, outside programs: some scalar has this name, and all of them come further down. */
    boolean column(String v,int line){Integer first=column(v,false)||firsts==null?null:firsts.get(v);return first!=null&&first>line&&!programs();}
    private Boolean programs;
    private boolean programs(){if(programs==null){programs=false;for(Checks.Item x:items)if(!x.foreign&&x.syntax().command.equals("program")){programs=true;break;}}return programs;}
    private static final Pattern FORMS=rx("(?:sca(?:l(?:a(?:r)?)?)?|mat(?:r(?:i(?:x)?)?)?)[ \\t]+(?:def(?:i(?:n(?:e)?)?)?[ \\t]+)?(\\w*+[`$][\\w`'${}]*+)"),ANY_MACRO=Pattern.compile("`[\\w`]*+'++|\\$\\{?\\w++\\}?|[`'${}]");
    private static final Pattern MATA=rx("\\bst_(?:numscalar|matrix)\\s*\\(\\s*\"("+V+")\"\\s*,"),COMPUTED=rx("st_(?:numscalar|matrix)\\s*\\(\\s*(?!\"[^\"`$]*\"\\s*[,)])");
    private Boolean unnamed;
    /** Mata makes a scalar or a matrix whose name is known only when the line runs. */
    boolean unnamed(){
        if(unnamed==null){
            String s=doc.text;unnamed=false;
            for(int i=s.indexOf("st_");i>=0&&!unnamed;i=s.indexOf("st_",i+3))
                if((i==0||!part(s.charAt(i-1)))&&(s.startsWith("num",i+3)||s.startsWith("mat",i+3)))unnamed=COMPUTED.matcher(s).region(i,Math.min(s.length(),i+400)).lookingAt();
        }
        return unnamed;
    }
    private static final Pattern STORES=rx("(?:sca(?:l(?:a(?:r)?)?)?|mat(?:r(?:i(?:x)?)?)?)[ \\t]+(?:def(?:i(?:n(?:e)?)?)?[ \\t]+)?("+V+")");
    private Boolean sampled;
    private boolean sampled(){if(sampled==null)sampled=doc.text.contains(Expression.SAMPLE);return sampled;}
    private final Map<String,Boolean> written=new HashMap<>();
    /** Stata also accepts the first letters of a variable name. A name that this file writes only once may be such a short form. */
    private List<String> meant(String v){
        if(now.safe.containsKey(v)||each(v))return List.of();
        List<String> out=List.of();
        // A flag such as ok = !missing(bmi) says something about bmi as well.
        flush();
        for(String k:names.tailSet(v,false)){
            if(!k.startsWith(v))break;
            if(out.isEmpty()){
                if(!written.computeIfAbsent(v,this::once))return List.of();
                out=new ArrayList<>();
            }
            out.add(k);
        }
        return out;
    }
    /** The words that stand in the file more than once, found in one pass when many names ask for it. */
    private Set<String> more;private int asked;
    private boolean once(String v){
        int n=0;String s=doc.text;
        if(++asked>30&&more==null)more=repeated(s);
        if(more!=null&&v.chars().allMatch(c->part((char)c)))return !more.contains(v);
        for(int i=s.indexOf(v);i>=0;i=s.indexOf(v,i+1)){
            int end=i+v.length();
            if((i==0||!part(s.charAt(i-1)))&&(end==s.length()||!part(s.charAt(end)))&&++n>1)return false;
        }
        return true;
    }
    /** A table with the place where each word stands first, plus 1. A set of all words would copy every one of them. A negative place belongs to a word that has come again. */
    private static Set<String> repeated(String s){
        Set<String> out=new HashSet<>();int n=s.length(),size=Integer.highestOneBit(n/2+16)*2;int[] first=new int[size];
        for(int i=0;i<n;){
            if(!part(s.charAt(i))){i++;continue;}
            int from=i,hash=0;while(i<n&&part(s.charAt(i)))hash=hash*31+s.charAt(i++);
            int k=(hash^hash>>>15)&(size-1),length=i-from;
            for(;;k=(k+1)&(size-1)){
                if(first[k]==0){first[k]=from+1;break;}
                int at=Math.abs(first[k])-1;if(!s.regionMatches(at,s,from,length)||part(s.charAt(at+length)))continue;
                if(first[k]>0){first[k]=-first[k];out.add(s.substring(from,i));}
                break;
            }
        }
        return out;
    }
    private Set<String> valid(Flag f){
        Set<String> out=new LinkedHashSet<>();
        for(String x:f.names)if(since(x.startsWith(".")?x.substring(1):x)<=f.at)out.add(x);
        return out;
    }
    private Flag flag(Set<String> names,boolean none){return flag(names,none,false,false);}
    private Flag flag(Set<String> names,boolean none,boolean unit,boolean whole){
        // The names that came last are those of this line.
        if(names.size()>2*WITH)names=new LinkedHashSet<>(new ArrayList<>(names).subList(names.size()-2*WITH,names.size()));
        for(String x:names)track(x.startsWith(".")?x.substring(1):x);
        return new Flag(names,none,unit,whole,clock);
    }
    private void mark(String v,Flag f){
        Flag old=now.flags.get(v);if(old==f||f==null&&old==null)return;
        Scope s=now.scopes.peek();if(s!=null&&!s.flags.containsKey(v))s.flags.put(v,old);
        if(f==null)now.flags.remove(v);else if(old!=null||now.flags.size()<2*MAX){now.flags.put(v,f);form(bare(v));if(!v.equals(Expression.SAMPLE))track(bare(v));for(String x:f.names){String of=x.startsWith(".")?x.substring(1):x;form(of);if(each(of))now.flagged.add(v);}}
    }
    /** "!bad" holds what is known where bad is 0. */
    private static String bare(String key){return key.startsWith("!")?key.substring(1):key;}
    private void unmark(String v){if(!now.flags.isEmpty()){mark(v,null);mark("!"+v,null);}}
    private static boolean each(String v){return v.contains(EACH_NAME);}
    private void form(String v){if(each(v))now.forms.add(v);}
    /** The names that a name with the loop variable in it stands for, one for each pass. */
    List<String> stands(String v){
        List<String> out=new ArrayList<>(now.members.size());for(String m:now.members)out.add(v.replace(EACH_NAME,m));return out;
    }
    /** One of the passes gives the form this name. */
    private boolean stands(String form,String v){
        if(form.equals(EACH_NAME))return now.each.contains(v);
        if(!v.startsWith(form.substring(0,Math.max(0,form.indexOf(EACH_NAME)))))return false;
        for(String m:now.members)if(v.equals(form.replace(EACH_NAME,m)))return true;
        return false;
    }
    /** Another pass, or another line in the loop, may change this variable. writes tells how many of the names in the loop can become this one. */
    private boolean doubted(String name,String form,Map<String,Integer> writes){
        if(now.wiped||now.touched.contains(name)||writes.getOrDefault(name,0)>(now.touched.contains(form)?1:0))return true;
        for(Shape p:now.blurred)if(p.matches(name))return true;
        return false;
    }
    private final Document doc;
    private final Predicate<String> foreign;
    /** The statement that will be settled when the next one arrives. */
    private Note note;
    private String text,command;
    private State now=new State(),outer;
    /** When a variable last may have gained a missing value. Only those that some tie names are of interest. */
    private final Map<String,Integer> gained=new HashMap<>();
    private void gain(String v){gained.computeIfPresent(v,(k,old)->clock);}
    /** When every variable may have gained one, because a line changes a variable that can be any of them. */
    private int swept;
    private int since(String v){return Math.max(swept,gained.getOrDefault(v,0));}
    /** Every name that a fact has been about, also written backwards. A line that changes x_`i' or `v'_x then finds
     * these names without a look at all others. */
    private final TreeSet<String> names=new TreeSet<>(),backwards=new TreeSet<>();
    /** New names, until somebody asks for them, and those that nobody has needed backwards. */
    private final List<String> waiting=new ArrayList<>(),forward=new ArrayList<>();
    /** The same for names with the loop variable in them. */
    private final Set<String> looped=new LinkedHashSet<>();
    private void track(String v){
        if(gained.putIfAbsent(v,0)!=null)return;
        if(each(v))looped.add(v);else waiting.add(v);
    }
    private static String reversed(String s){return new StringBuilder(s).reverse().toString();}
    /** Loops go over their lines several times and ask for the same names again. */
    private final Map<String,List<String>> alike=new HashMap<>();
    private void flush(){if(!waiting.isEmpty()){names.addAll(waiting);forward.addAll(waiting);waiting.clear();alike.clear();}}
    private List<String> like(Shape p){
        flush();String key=p.toString();List<String> found=alike.get(key);
        if(found==null){if(alike.size()>500)alike.clear();alike.put(key,found=search(p));}
        return found;
    }
    private List<String> search(Shape p){
        String head=p.head(),tail=p.tail();boolean front=head.length()>=tail.length();String from=front?head:reversed(tail);
        List<String> out=new ArrayList<>();
        if(!front){for(String v:forward)backwards.add(reversed(v));forward.clear();}
        for(String x:(front?names:backwards).tailSet(from)){
            if(!x.startsWith(from))break;
            String v=front?x:reversed(x);if(p.matches(v))out.add(v);
        }
        return out;
    }
    /** In the next loop, the same form stands for other variables. */
    private void fade(){
        if(looped.isEmpty())return;
        clock++;for(String v:looped)gained.put(v,clock);
    }
    private Tie relate(Set<String> names){
        for(String v:names)track(v);
        return new Tie(names,false,clock);
    }
    /** The same when all but a few of the names come from other ties, which have tracked them already. */
    private Tie relate(Set<String> names,List<String> fresh){
        for(String v:fresh)track(v);
        return new Tie(names,false,clock);
    }
    private int line,clock;
    private boolean captured,unknown,inside,rehearsal,dropped,grouped;
    private Boolean extended;
    /** foreign tells whether a command is a program of the user, which can change anything. */
    private final List<Checks.Item> items;
    private Set<String> moments;
    private static final Pattern DAYPART=Pattern.compile("\\b(?:"+String.join("|",Moments.DAILY)+")\\s*\\(");
    /** The do-file shows this as a date with time somewhere. Whether it still is one at this line, only Values can tell. */
    private Set<String> days;
    private boolean moment(Expression e){if(moments==null)moments=Moments.everywhere(items);if(days==null)days=moments.contains("*")?Moments.days(items):Set.of();return Moments.is(e,v->moments.contains(v)||moments.contains("*")&&!days.contains(v));}
    Guards(Document doc,Predicate<String> foreign,List<Checks.Item> items){this.doc=doc;this.foreign=foreign;this.items=items;likely=new Likely(this,doc);}

    /** These clear or save something other than the data in memory. */
    private static final Set<String> SETTINGS=Set.of("svyset","tsset","xtset","stset","set","eststo","estimates","est");
    private static final Pattern BESIDE=rx("^(?:clear\\s+(?:mat\\w*|mata|res\\w*|pro\\w*|ado|rng\\w*|coll\\w*)|snapshot\\s+(?:save|label|list|erase))\\b");
    boolean safe(String v){return now.safe.containsKey(v);}
    private static final Set<String> TESTED=Set.of("drop","keep","assert"),ANEW=Set.of("joinby","append","merge","collapse","reshape");
    private static final Pattern IF_THERE=rx("^([^!<~]*?)(?<!\\s)\\s+if\\s+((?:!\\s*mi(?:ssing)?\\s*\\([\\w\\s,]+\\)|\\w+\\s*(?:<|!=|~=)\\s*\\.(?![\\w]))(?:\\s*&\\s*(?:!\\s*mi(?:ssing)?\\s*\\([\\w\\s,]+\\)|\\w+\\s*(?:<|!=|~=)\\s*\\.(?![\\w])))*)$");
    /** gen k = x * 12 if !missing(x) is gen k = x * 12, as far as the holes of k go. */
    private static String unasked(String b){
        Matcher m=IF_THERE.matcher(b.strip());if(!m.find())return b;Set<String> names=new HashSet<>();int eq=m.group(1).indexOf('=');if(eq<0)return b;
        for(Matcher w=IN_SUM.matcher(m.group(1).substring(eq));w.find();)names.add(w.group());
        for(Matcher w=IN_SUM.matcher(m.group(2));w.find();)if(!Set.of("mi","missing").contains(w.group())&&!names.contains(w.group()))return b;
        return m.group(1);
    }
    private static final Pattern FROM_NAMES=rx("^\\w+\\s+(?:(?:byte|int|long|float|double)\\s+)?[a-z_]\\w*\\s*=((?![^=~\\[]*\\w\\s*\\()[^=~\\[]*)$");
    /** 1.1.0 clears v as well: a drop or keep names it, or a sum of such variables makes it, and no later line loads or joins data. */
    boolean direct(String v){
        return direct(v,0)||now.safe.containsKey(v)&&renamed(v,line,false,0)||cut(v)||droppedAgain(v);
    }
    private static final Pattern REPLACES_WITH=rx("^replace\\s+(\\S+?)\\s*=\\s*(.*?)\\s*(?:\\s(?:if|in)\\s.*)?$"),PLAIN_POINT=Pattern.compile("\\.|-?\\d+(?:\\.\\d+)?");
    /** The queried name is fixed throughout each backward scan. Keep
     * its matcher local and create it only at the first relevant write. */
    private static Matcher generatedWrite(Matcher prior,String v,String body){
        if(prior!=null)return prior.reset(body);
        return Pattern.compile("(?is)^\\w+\\s+(?:(?:byte|int|long|float|double|str\\w*)\\s+)?"+Pattern.quote(v)+"\\s*(?::\\w+\\s*)?=.*").matcher(body);
    }
    /** foreach v in x z, drop if x == ., recode `v' (99=.): the next pass drops what this one has made missing. Values follows the passes and knows whether a point
     * is left. Here it only counts that no line after the drop can give x a code such as .a. */
    private boolean droppedAgain(String v){
        if(extended())return false;
        Matcher writer=null;
        for(int i=first(line)-1,far=Math.max(0,i-400);i>=far;i--){
            Checks.Item x=items.get(i);if(x.foreign||undone(i))return false;String c=x.syntax().command,b=x.syntax().body;
            if(b.startsWith("}")||b.endsWith("{")||c.equals("recode")||c.equals("mvdecode")||c.equals("stfill"))continue;
            if(TESTED.contains(c)){if(plainly(b,c,v))return true;if(!Rx.matches(b,"(?is)^(?:\\w+\\s+(?:if|in)\\s|assert\\s).*"))return false;}
            else if(c.equals("replace")){Matcher m=REPLACES_WITH.matcher(b);if(!m.matches()||(m.group(1).equals(v)||!plain(m.group(1)))&&!PLAIN_POINT.matcher(m.group(2)).matches())return false;}
            else if(c.equals("generate")||c.equals("egen")){
                writer=generatedWrite(writer,v,b);
                if(writer.matches())return false;
            }
            else if(!QUIET.contains(c)&&!ESTIMATES.contains(c))return false;
        }
        return false;
    }
    /** drop if x == . in a do-file that writes .a somewhere. */
    boolean partly(String v){Integer dot=now.partial.get(v);return dot!=null&&direct(v,dot,line,0);}
    /** drop if x == ., and then the two ends are cut: replace x = r(p5) if x < r(p5) and replace x = r(p95) if x > r(p95). The rule of 1.1.0 forgets x there.
     * But a code such as .a is larger than r(p95), so the second line gives it a number as well. Only through lines that are known to leave x alone. */
    private boolean cut(String v){
        if(extended())return false;
        Matcher writer=null;
        boolean cut=false;
        for(int i=first(line)-1,far=Math.max(0,i-400);i>=far;i--){
            Checks.Item x=items.get(i);if(x.foreign)return false;String c=x.syntax().command,b=x.syntax().body;
            if(b.startsWith("}")||b.endsWith("{")||undone(i))return false;
            if(TESTED.contains(c)){if(plainly(b,c,v))return cut;if(!Rx.matches(b,"(?is)^(?:\\w+\\s+(?:if|in)\\s|assert\\s).*"))return false;continue;}
            boolean macro=b.indexOf('`')>=0||b.indexOf('$')>=0;
            if(c.equals("replace")){
                Matcher m=GIVES.matcher(b);if(!m.find()||!mine(b,v,rows[i],1))return false;
                if(!m.group(1).equals(v))continue;
                String value=m.group(2).strip(),rest=b.substring(m.end(2)).strip();
                if(value.isEmpty()||Pattern.compile("(?<!\\w)"+Pattern.quote(v)+"(?!\\w)").matcher(value).find())continue;
                if(Rx.matches(rest,"(?is)^if\\s+\\(?\\s*(?:"+Pattern.quote(v)+"\\s*>=?\\s*"+Pattern.quote(value)+"|"+Pattern.quote(value)+"\\s*<=?\\s*"+Pattern.quote(v)+")\\s*\\)?$"))cut=true;
            }
            else if(c.equals("generate")||c.equals("egen")){
                if(macro)return false;
                writer=generatedWrite(writer,v,b);
                if(writer.matches())return false;
            }
            else if(!QUIET.contains(c)&&!ESTIMATES.contains(c))return false;
        }
        return false;
    }
    private static final Pattern GIVES=rx("^replace\\s+([a-z_]\\w*)\\s*=(.*?)(?:\\s(?:if|in)\\s.*)?$"),WORD=rx("(?<![\\w.])[a-z_]\\w*(?!\\w|\\s*\\()");
    /** This replace changes something else, or it gives v a value that has no codes such as .a either. */
    private boolean mine(String body,String v,int l,int depth){
        Matcher m=GIVES.matcher(body);if(!m.find()||!m.group(1).equals(v))return true;
        // replace x = r(p95) if x > r(p95): a result of a command is a number or a plain point.
        String value=OF_COMMANDS.matcher(m.group(2)).replaceAll("0");
        for(Matcher w=HELD.matcher(value);w.find();)if(!calculated(w.group(1),l))return false;
        value=HELD.matcher(value).replaceAll("0");if(value.indexOf('`')>=0||value.indexOf('$')>=0)return false;
        for(Matcher w=WORD.matcher(value);w.find();){String y=w.group();if(!y.equals(v)&&!y.equals("_n")&&!y.equals("_N")&&!stored(y)&&!was(y,l,depth+1)&&!(value.strip().equals(y)&&plain(y,l)))return false;}
        return true;
    }
    private static final Pattern FILLED=rx("^egen\\s+(?:(?:byte|int|long|float|double)\\s+)?([a-z_]\\w*)\\s*=\\s*(\\w+)");
    /** egen p = pctile(x), p(95) over all rows: a number wherever x has one at all. With by() a group can hold nothing but codes. */
    private boolean plain(String y,int l){
        Pattern name=Pattern.compile("(?<!\\w)"+Pattern.quote(y)+"(?!\\w)");
        for(int i=first(l)-1,far=Math.max(0,i-400);i>=far;i--){
            Checks.Item x=items.get(i);if(x.foreign)return false;String c=x.syntax().command,b=x.syntax().body;
            if(c.equals("egen")){Matcher m=FILLED.matcher(b);if(m.find()&&m.group(1).equals(y))return !x.syntax().head.contains("by")&&!Rx.matches(b,"(?is).*,.*\\bby\\s*\\(.*")&&Set.of("pctile","median","max","min","mean").contains(m.group(2).toLowerCase(Locale.ROOT));}
            if(ANEW.contains(c)||FRESH.contains(c)||!QUIET.contains(c)&&!ESTIMATES.contains(c)&&(name.matcher(b).find()||b.indexOf('`')>=0&&!TESTED.contains(c)))return false;
        }
        return false;
    }
    private static final Pattern OF_COMMANDS=rx("(?<![\\w.])(?:[re]\\(\\w+\\)|_(?:b|se)\\[[^\\]`$]*\\])"),HELD=Pattern.compile("`(\\w+)'"),CALCULATED=rx("^loc\\w*\\s+(\\w+)\\s*(=?)");
    /** loc hi = r(p95): the local holds a number or a plain point. loc hi y can hold the name of a variable. */
    private boolean calculated(String name,int l){
        for(int i=first(l)-1,far=Math.max(0,i-2000);i>=far;i--){
            Checks.Item x=items.get(i);if(x.foreign)continue;String c=x.syntax().command;
            if(c.equals("local")){Matcher m=CALCULATED.matcher(x.syntax().body);if(m.find()&&m.group(1).equals(name))return !m.group(2).isEmpty();if(!m.find(0))return false;}
            else if(!c.equals("replace")&&!c.equals("generate")&&Rx.matches(x.key,"(?is).*(?<![\\w`])"+name+"(?!\\w).*"))return false;
        }
        return false;
    }
    /** This line stands between preserve and a restore that comes before the line that is checked. */
    private boolean undone(int i){return undoes[i]<line;}
    /** The line of each statement, and the line of the restore that takes it back. */
    private int[] rows,undoes;
    /** The first statement that stands in this line or below. */
    private int first(int at){
        if(rows==null){
            int n=items.size(),end=Integer.MAX_VALUE;int[] r=new int[n];undoes=new int[n];
            for(int i=n-1;i>=0;i--){
                Checks.Item x=items.get(i);r[i]=doc.line(x.pos);if(i<n-1)r[i]=Math.min(r[i],r[i+1]);undoes[i]=end;if(x.foreign)continue;String c=x.syntax().command;
                if(c.equals("preserve"))end=Integer.MAX_VALUE;else if(c.equals("restore"))end=x.syntax().body.contains(",")?Integer.MAX_VALUE:r[i];
            }
            rows=r;
        }
        int lo=0,hi=rows.length;while(lo<hi){int m=(lo+hi)>>>1;if(rows[m]<at)lo=m+1;else hi=m;}
        return lo;
    }
    private static final Pattern ONLY_ROWS=Pattern.compile("(?is)\\s(?:if|in)\\s.*$");
    /** drop if x == . | y == ., keep if x != . & y != ., assert x < .: the observations without x are gone. */
    private static boolean plainly(String body,String command,String v){
        String name="(?<![\\w`])"+Pattern.quote(v);
        if(command.equals("drop"))return body.indexOf('&')<0&&Pattern.compile("(?i)^drop\\s+if\\b.*(?:"+name+"\\s*(?:==|>=)\\s*\\.(?![\\w.])|(?<![\\w!~])(?:mi|missing)\\s*\\([^()]*"+name+"(?!\\w)[^()]*\\))").matcher(body).find();
        // assert x >= 0 if x < . speaks about some rows only.
        if(command.equals("assert"))body=ONLY_ROWS.matcher(body).replaceFirst("");
        return body.indexOf('|')<0&&Pattern.compile("(?i)^(?:keep\\s+if\\b|assert\\b).*(?:"+name+"\\s*(?:[!~]=|<)\\s*\\.(?![\\w.])|[!~]\\s*(?:mi|missing)\\s*\\([^()]*"+name+"(?!\\w)[^()]*\\))").matcher(body).find();
    }
    /** foreach v in x z, and in the loop nothing but drop if `v' == .: a test of x and of z. */
    private boolean looped(String v,int end){
        String each=null;
        for(int i=end-1;i>=0&&i>end-8;i--){
            Checks.Item x=items.get(i);if(x.foreign)return false;String c=x.syntax().command,b=x.syntax().body;
            if(b.endsWith("{")){
                Matcher m=EACH_ONE.matcher(b);
                if(each==null)return false;
                if(m.find())return m.group(1).equals(each)&&Arrays.asList(m.group(2).trim().split("\\s+")).contains(v);
                m=EACH_LIST.matcher(b);if(!m.find()||!m.group(1).equals(each))return false;
                String list=named(m,i);
                return list!=null&&Arrays.asList(list.split("\\s+")).contains(v);
            }
            int a=b.indexOf('`'),z=b.indexOf('\'',a+1);if(a<0||z<0||!TESTED.contains(c))return false;
            String name=b.substring(a+1,z);if(each!=null&&!each.equals(name)||!plainly(b,c,"`"+name+"'"))return false;
            each=name;
        }
        return false;
    }
    private static final Pattern EACH_LIST=rx("^foreach\\s+(\\w+)\\s+(?:of\\s+(local|global)\\s+(\\w+)|in\\s+(?:`(\\w+)'|\\$\\{?(\\w+)\\}?))\\s*\\{$"),NAMES=Pattern.compile("[A-Za-z_]\\w*(?:\\s+[A-Za-z_]\\w*)*");
    /** local all wage hours, or global all "wage hours": the names in the list that a loop below it runs over. */
    private String named(Matcher each,int before){
        boolean global=each.group(2)!=null?each.group(2).equalsIgnoreCase("global"):each.group(5)!=null;String macro=each.group(each.group(2)!=null?3:global?5:4);
        Pattern set=Pattern.compile("^\\w+\\s+"+macro+"(?!\\w)\\s*(.*)$",Pattern.DOTALL),word=Pattern.compile("(?<![\\w`$}])(?<!\\$\\{)"+macro+"(?!\\w)");int depth=0;
        for(int i=before-1;i>=0;i--){
            Checks.Item x=items.get(i);if(x.foreign)return null;String c=x.syntax().command;
            if(c.equals("end")||c.equals("program")||c.equals("do")||c.equals("run")||c.equals("include")||c.equals("macro"))return null;
            if(x.key.startsWith("}"))depth++;
            // A loop around this one can change the list for its next turn.
            if(x.key.endsWith("{")&&--depth<0){if(c.startsWith("for")||c.equals("while"))return null;depth=0;}
            if(!c.equals(global?"global":"local")){if(word.matcher(x.key).find())return null;continue;}
            Matcher m=set.matcher(x.syntax().body);if(!m.matches()){if(word.matcher(x.key).find())return null;continue;}
            // Behind if or in another loop, the list is not always this one.
            if(depth>0||!x.key.startsWith(x.syntax().body))return null;
            String l=m.group(1).strip();if(l.startsWith("~")){int p=x.pos+x.key.indexOf('~');if(l.length()>1&&!l.substring(1).isBlank()||doc.text.charAt(p)!='"')return null;int e=doc.text.indexOf('"',p+1);if(e<0)return null;l=doc.text.substring(p+1,e).strip();}
            return NAMES.matcher(l).matches()?l:null;
        }
        return null;
    }
    private static final Pattern EACH_ONE=rx("^foreach\\s+(\\w+)\\s+(?:in|of\\s+varl\\w*)\\s+([^{`$*?-]+)\\{$");
    /** The first line of the block that ends here, if nothing in it can change v. Otherwise -1. */
    private int calm(String v,int end){
        int open=1;
        for(int i=end-1;i>=0&&i>end-200;i--){
            Checks.Item x=items.get(i);if(x.foreign)return -1;String c=x.syntax().command,b=x.syntax().body;
            if(b.endsWith("{")){if(b.startsWith("}"))return -1;if(--open==0)return i;continue;}
            if(b.startsWith("}")){open++;continue;}
            if(QUIET.contains(c)&&!c.equals("preserve")||ESTIMATES.contains(c))continue;
            if(!c.equals("generate")&&!c.equals("replace")&&!c.equals("egen")||b.indexOf('`')>=0||b.indexOf('$')>=0||Pattern.compile("(?<!\\w)"+Pattern.quote(v)+"(?!\\w)").matcher(b).find())return -1;
        }
        return -1;
    }
    /** drop if y == ., and then rename y x: the test was about the same variable under its old name. gen z = x, drop x and rename z x are the same. */
    private boolean renamed(String v,int before,boolean other,int depth){
        if(depth>6)return false;
        for(int i=first(before)-1;i>=0;i--){
            Checks.Item x=items.get(i);int l=rows[i];if(x.foreign)return false;String c=x.syntax().command,b=x.syntax().body;
            if(ANEW.contains(c)||c.equals("use")||c.equals("import")||c.equals("sysuse")||c.equals("webuse")||b.endsWith("{"))return false;
            if(b.startsWith("}")){if(looped(v,i))return other;i=calm(v,i);if(i<0)return false;continue;}
            // What happens between preserve and restore is undone.
            if(c.equals("restore")){if(b.indexOf(',')>=0)return false;do i--;while(i>=0&&!items.get(i).foreign&&!items.get(i).syntax().command.equals("preserve"));if(i<0||items.get(i).foreign)return false;continue;}
            if(c.equals("rename")){Matcher m=RENAME.matcher(b);if(!m.matches())return false;if(m.group(2).equals(v)){v=m.group(1);other=true;}continue;}
            boolean named=Pattern.compile("(?<!\\w)"+Pattern.quote(v)+"(?!\\w)").matcher(b).find();if(!named)continue;
            if(TESTED.contains(c)&&Rx.matches(b,"(?is)^(?:(?:drop|keep)\\s+if\\s|assert\\s).*"))return other;
            if(c.equals("drop"))return false;
            if(c.equals("generate")&&Rx.matches(b,"(?is)^\\w+\\s+(?:(?:byte|int|long|float|double)\\s+)?"+v+"\\s*=.*")){Matcher m=FROM_NAMES.matcher(unasked(b));if(!other||!m.find())return false;boolean any=false;for(Matcher w=IN_SUM.matcher(m.group(1));w.find();){any=true;if(!renamed(w.group(),l,true,depth+1))return false;}return any;}
        }
        return false;
    }
    /** The variables in x*1e3 + _n: only x. */
    private static final Pattern IN_SUM=Pattern.compile("(?<![\\w.])(?!_(?:n|N|pi)\\b)[A-Za-z_]\\w*");
    /** For each line that gives a variable a value: which variables in that value were known to be complete there, and since which line.
     * gen k = x and then replace x = y or drop x: k still holds the x that was tested. */
    private final Map<Integer,Map<String,Integer>> were=new HashMap<>();
    private void remember(){
        int from=text.indexOf('=');if(from<0||text.length()>400||now.safe.isEmpty())return;
        for(Matcher w=IN_SUM.matcher(text).region(from,text.length());w.find();){Integer at=now.safe.get(w.group());if(at!=null)were.computeIfAbsent(line,k->new HashMap<>()).putIfAbsent(w.group(),at);}
    }
    /** At line l, y was directly tested. */
    private boolean was(String y,int l,int depth){
        Map<String,Integer> then=were.get(l);Integer at=then==null?null:then.get(y);
        return at!=null&&(direct(y,at,l,depth)||renamed(y,l,false,depth));
    }
    private boolean direct(String v,int depth){Integer at=now.safe.get(v);return at!=null&&direct(v,at,line,depth);}
    private boolean direct(String v,int at,int line,int depth){
        if(depth>6)return false;boolean out=false;
        for(int i=first(at);i<items.size();i++){
            Checks.Item x=items.get(i);
            int l=rows[i];if(l<at)continue;if(l>=line&&l>at)break;if(x.foreign)continue;String c=x.syntax().command;
            if(l>at){
                if(l>=line)break;
                // What happens between preserve and restore is undone.
                if(ANEW.contains(c)&&!undone(i))return false;
                // replace x = 0 if x == ., and later drop if x == .
                if(TESTED.contains(c)&&!undone(i)&&plainly(x.syntax().body,c,v))out=true;
                // drop if x == ., and later replace x = y: now y has to be free of codes as well.
                if(out&&c.equals("replace")&&!undone(i)&&!mine(x.syntax().body,v,l,depth))out=false;
                continue;
            }
            if(TESTED.contains(c)){String t=x.syntax().body;if(t.indexOf('`')>=0||t.indexOf('$')>=0||Pattern.compile("(?<!\\w)"+Pattern.quote(v)+"(?!\\w)").matcher(t).find())out=true;}
            else if(c.equals("generate")||c.equals("replace")){Matcher m=FROM_NAMES.matcher(unasked(x.syntax().body));if(m.find()){out=true;for(Matcher w=IN_SUM.matcher(m.group(1));w.find();)out&=was(w.group(),l,depth+1);}}
        }
        return out;
    }
    /** This file uses missing values such as .a, so ruling out the plain one is not enough. */
    boolean extended(){
        if(extended==null){
            String s=doc.text;extended=false;
            for(int i=s.indexOf('.');i>=0&&i+1<s.length();i=s.indexOf('.',i+1)){
                char c=s.charAt(i+1),before=i==0?' ':s.charAt(i-1),after=i+2<s.length()?s.charAt(i+2):' ';
                if(c<'a'||c>'z'||part(before)||".)]'\"/".indexOf(before)>=0||part(after)||after=='.')continue;
                extended=true;break;
            }
        }
        return extended;
    }
    /** Which codes such as .a each variable holds at this point. A statement such as drop if x == . is not trusted in a file
     * that uses codes at all. For "x > 5 & x != ." on one line, only these count: the writer has thought of missing values. */
    private final Map<String,Set<Character>> codes=new HashMap<>();
    /** The same for names that are not known exactly, such as inc_`k' or q*, by the letters that all of them start with. */
    private final Map<String,Map<String,Set<Character>>> wide=new HashMap<>();
    private int longest;
    private final Map<String,Shape> shapes=new HashMap<>();
    /** A pattern gave these a code as well, and a later line took it away: mvdecode q*, mv(-9=.a), then drop if q1==.a. */
    private final Map<String,Set<Character>> fewer=new HashMap<>();
    Set<Character> codes(String v){
        if(codes.isEmpty()&&wide.isEmpty())return Set.of();
        Set<Character> out=new TreeSet<>();
        for(String x:each(v)?stands(v):List.of(v)){
            Set<Character> less=fewer.get(x);
            if(!wide.isEmpty())for(int n=Math.min(longest,x.length());n>=0;n--)for(var e:wide.getOrDefault(x.substring(0,n),Map.of()).entrySet())if(shapes.get(e.getKey()).matches(x))for(char c:e.getValue())if(less==null||!less.contains(c))out.add(c);
            out.addAll(codes.getOrDefault(x,Set.of()));
        }
        return out;
    }
    private static final Pattern CODE=Pattern.compile("(?<![\\w.)\\]'])\\.([a-z])(?![\\w.])"),TO=Pattern.compile("=\\s*\\.([a-z])(?![\\w.])"),
        FROM=Pattern.compile("(?:^|[\\s(\\\\])\\.([a-z])(?=[^=()]*=)");
    private static final Set<String> CODING=Set.of("generate","replace","clonevar","recode","mvdecode","mvencode","for","if","else","keep","drop");
    private static Set<Character> letters(Pattern p,String s){Set<Character> out=new TreeSet<>();for(Matcher m=p.matcher(s);m.find();)out.add(m.group(1).charAt(0));return out;}
    private void code(String token,Set<Character> add){
        if(add.isEmpty()||token.isEmpty())return;
        if(IS_NAME.matcher(token).matches()&&!token.equals("_all")){for(String x:each(token)?stands(token):List.of(token))codes.computeIfAbsent(x,k->new TreeSet<>()).addAll(add);return;}
        Shape p=token.equals("_all")?names("*"):names(token);shapes.put(p.toString(),p);longest=Math.max(longest,p.head().length());
        for(var e:fewer.entrySet())if(p.matches(e.getKey()))e.getValue().removeAll(add);
        wide.computeIfAbsent(p.head(),k->new HashMap<>()).computeIfAbsent(p.toString(),k->new TreeSet<>()).addAll(add);
    }
    /** null takes all of them away. In a block that may not run, nothing is taken away. */
    private void decode(String token,Set<Character> less){
        if(rehearsal||!certain()||codes.isEmpty()&&wide.isEmpty())return;
        for(Scope x:now.scopes)if(!x.whole())return;
        if(IS_NAME.matcher(token).matches()&&!token.equals("_all"))for(String x:each(token)?stands(token):List.of(token)){
            if(!wide.isEmpty())fewer.computeIfAbsent(x,k->new TreeSet<>()).addAll(less==null?codes(x):less);
            Set<Character> has=codes.get(x);if(has==null)continue;
            if(less==null)has.clear();else has.removeAll(less);
            if(has.isEmpty())codes.remove(x);
        }else{
            Shape p=token.equals("_all")?names("*"):names(token);var at=wide.getOrDefault(p.head(),Map.of());Set<Character> has=at.get(p.toString());
            if(has!=null){if(less==null)has.clear();else has.removeAll(less);if(has.isEmpty()){at.remove(p.toString());if(at.isEmpty())wide.remove(p.head());}}
            if(less==null)codes.keySet().removeIf(p::matches);
            else for(var e:codes.entrySet())if(p.matches(e.getKey()))e.getValue().removeAll(less);
        }
    }
    private void coding(String cmd,Note note){
        String s=note.text;
        if(cmd.equals("generate")||cmd.equals("replace")||cmd.equals("clonevar")){
            if(cmd.equals("clonevar"))note=note.as("generate"+s.substring(8));
            Assignment a=note.written();if(a==null)return;
            Expression value=a.result(),where=a.where();
            Set<Character> to=value==null?Set.of():value.kind==Expression.Kind.NAME?codes(value.text):value.codes();
            boolean plain=!a.some();
            if(plain)decode(a.target,null);
            // replace x = -9 if x == .c, or if missing(x)
            else if(where!=null&&!a.ranged())rid(where,true,a.target);
            code(a.target,to);
        }else if(cmd.equals("keep")||cmd.equals("drop")){
            Matcher m=SUBSET.matcher(s);Expression e=codes.isEmpty()&&wide.isEmpty()||!m.matches()||IN.matcher(m.group(1)).find()?null:condition(m.group(1));if(e==null)return;
            Set<String> names=new LinkedHashSet<>();e.names(names);for(String v:names)rid(e,cmd.equals("drop"),v);
        }else if(cmd.equals("recode")||cmd.equals("mvdecode")||cmd.equals("mvencode")){
            int stop=s.length();for(int i=0;i<s.length();i++)if("(,=".indexOf(s.charAt(i))>=0){stop=i;break;}
            Set<Character> to=letters(TO,s),from=letters(FROM,s);from.removeAll(to);
            boolean some=QUALIFIER.matcher(s).find();String[] words=Rx.split(s.substring(0,stop).strip(),"\\s+");
            for(int i=1;i<words.length;i++){
                String w=words[i];if(w.equals("if")||w.equals("in"))break;
                if(w.indexOf('.')>=0||Character.isDigit(w.charAt(0)))continue;
                if(cmd.equals("mvencode")){if(!some)decode(w,null);}
                else{if(!some&&!from.isEmpty())decode(w,from);code(w,to);}
            }
        }
    }
    /** cou if income == .d, or inlist(income, .a, .b): whoever asks for a code has it in the data. */
    private static final Pattern ASKED=Pattern.compile("(?<![\\w.`$])([a-zA-Z_]\\w*)\\s*[=!~]=\\s*\\.([a-z])(?![\\w.(])"),AMONG=Pattern.compile("(?i)\\binlist\\(\\s*([a-z_]\\w*)\\s*,([^()]*)\\)");
    private void asked(String s){
        boolean any=false;
        for(int i=s.indexOf('.');i>=0&&!any;i=s.indexOf('.',i+1))any=i+1<s.length()&&s.charAt(i+1)>='a'&&s.charAt(i+1)<='z'&&(i+2==s.length()||!part(s.charAt(i+2)));
        if(!any)return;
        if(s.contains("==")||s.contains("!=")||s.contains("~="))for(Matcher m=ASKED.matcher(s);m.find();)code(m.group(1),Set.of(m.group(2).charAt(0)));
        if(s.contains("inlist"))for(Matcher m=AMONG.matcher(s);m.find();)code(m.group(1),letters(CODE,m.group(2)));
    }
    /** keep id-educ may have dropped income, and then the other file brings it in. The names that link the two files were there. */
    private void brought(String s,int at){
        Map<String,Integer> keys=new HashMap<>();
        for(String w:Rx.split(Rx.split(s,"(?i)\\busing\\b",2)[0],"\\W+")){Integer line=now.safe.get(w);if(line!=null)keys.put(w,line);}
        reset(at);for(var e:keys.entrySet())add(e.getKey(),e.getValue());
    }
    /** The line takes away all observations with these codes in v, or gives them another value. */
    private void rid(Expression e,boolean truth,String v){
        Set<Character> out=new TreeSet<>();for(char c:codes(v)){Boolean b=e.at(v,c,0);if(b!=null&&b==truth)out.add(c);}
        if(!out.isEmpty())decode(v,out);
    }
    private boolean valid(Tie t,String v){return t.names.contains(v)&&since(v)<=t.at;}
    /** Where v is missing, t is missing too. */
    boolean tied(String t,String v){
        if(t.equals(v))return true;
        Tie x=now.tied.get(t);return x!=null&&(x.all||valid(x,v));
    }
    /** Where v is missing, this expression is missing. */
    boolean passes(Expression e,String v){
        if(e==null)return false;
        for(String x:e.strict())if(tied(x,v))return true;
        return false;
    }
    /** Names in the text of the current statement, with the loop variable put in its place. */
    String name(String s){return now.loop.isEmpty()||s.indexOf('`')<0?s:s.replace("`"+now.loop+"'",EACH_NAME);}
    /** The name as it is written in the loop. */
    String shown(String s){return s.replace(EACH_NAME,"`"+now.loop+"'");}
    /** What is known about the variables in this statement. The same text and state give the same findings. */
    String state(String raw){
        if(raw.indexOf('>')<0&&raw.indexOf('<')<0)return "";
        StringBuilder head=new StringBuilder();
        if(extended())head.append('.');
        if(!codes.isEmpty()||!wide.isEmpty()){
            String t=name(raw);
            for(int i=0;i<t.length();){
                if(!part(t.charAt(i))){i++;continue;}
                int from=i;while(i<t.length()&&part(t.charAt(i)))i++;
                String w=t.substring(from,i);Set<Character> has=codes(w);if(!has.isEmpty())head.append('.').append(w).append(has);
            }
        }
        // The same line can stand inside a loop and outside it, or in a loop with another name.
        if(!now.loop.isEmpty()&&raw.indexOf('`')>=0&&raw.contains("`"+now.loop+"'"))head.append('`').append(now.loop);
        if(!now.bound.isEmpty())for(int i=raw.indexOf('`');i>=0;i=raw.indexOf('`',i+1)){
            int e=raw.indexOf('\'',i);if(e<0)break;
            String v=raw.substring(i+1,e);Shape x=now.bound.get(v);if(x!=null)head.append(v).append(x.full()?'0':x.number()?'#':'v');
        }
        if(!now.bound.isEmpty())for(int i=raw.indexOf('$');i>=0;i=raw.indexOf('$',i+1)){
            int e=i+1;while(e<raw.length()&&part(raw.charAt(e)))e++;
            if(global(raw.substring(i,e))!=null)head.append(raw,i,e).append('v');
        }
        if(results!=null&&raw.contains("r("))head.append('r').append(results);
        // format start %tc, in any line: month(start) is missing then, and the suggestion for month(start) > 6 has to say so.
        if(DAYPART.matcher(raw).find()){if(moments==null)moments=Moments.everywhere(items);if(!moments.isEmpty())head.append('t').append(new TreeSet<>(moments));}
        if(!scalars().isEmpty()||!forms.isEmpty()||unnamed()){
            boolean compares=raw.indexOf('>')>=0||raw.indexOf('<')>=0;
            for(String v:Conditions.words(raw)){if(stored(v))head.append(v).append(stored.counted(v)?'#':stored.unsure(v)?'~':stored.filled(v)?'$':'0');if(compares&&named(v))head.append(v).append('%');}
        }
        if(!now.answers.isEmpty())for(String v:Conditions.words(name(raw))){Set<String> x=now.answers.get(v);if(x!=null)head.append(v).append('=').append(x);}
        if(now.safe.isEmpty()&&now.lost.isEmpty()&&now.partial.isEmpty()&&now.tied.isEmpty()&&now.flags.isEmpty()&&now.narrow.isEmpty()&&now.edges.isEmpty()&&likely.idle())return head.toString();
        String s=name(raw);
        List<String> words=new ArrayList<>();
        for(int i=0;i<s.length();){
            if(!part(s.charAt(i))){i++;continue;}
            int from=i;while(i<s.length()&&part(s.charAt(i)))i++;
            if(!Character.isDigit(s.charAt(from))){String w=s.substring(from,i);if(words.size()<200&&!words.contains(w))words.add(w);}
        }
        StringBuilder out=null;
        for(String word:words){
            boolean known=safe(word);int[] gone=now.lost.get(word),narrow=now.narrow.get(word);Integer dot=now.partial.get(word);Tie tie=now.tied.get(word);
            Flag flag=now.flags.get(word),none=now.flags.get("!"+word);String edge=now.edges.get(word);
            if(!known&&gone==null&&dot==null&&tie==null&&flag==null&&none==null&&narrow==null&&edge==null)continue;
            if(out==null)out=head;
            out.append(word).append(known?" safe ":" ");
            if(edge!=null&&edge.equals(group(edge.startsWith("last"))))out.append("edge ").append(edge.charAt(0)).append(' ');
            if(gone!=null)out.append(gone[0]).append(' ').append(gone[1]).append(' ');
            if(dot!=null)out.append("dot ").append(dot).append(' ');
            if(tie!=null){if(tie.all)out.append("empty ");else for(String x:words)if(valid(tie,x))out.append('~').append(x).append(' ');}
            if(flag!=null)for(String x:valid(flag))if(words.contains(x.startsWith(".")?x.substring(1):x))out.append('!').append(x).append(' ');
            if(none!=null)for(String x:valid(none))if(words.contains(x.startsWith(".")?x.substring(1):x))out.append(none.unit?'1':none.whole?'w':'0').append(x).append(' ');
            if(narrow!=null)out.append("narrow ").append(narrow[0]).append(' ').append(narrow[1]).append(' ');
        }
        likely.state(words,raw,head);
        Flag sample=now.flags.get(Expression.SAMPLE);
        if(sample!=null&&raw.contains(Expression.SAMPLE))for(String x:valid(sample))if(words.contains(x))head.append('e').append(x).append(' ');
        return head.toString();
    }
    /** An earlier line says what this variable holds where v is missing. */
    boolean answered(String target,String v){return now.answers.getOrDefault(target,Set.of()).contains(v);}
    private void answer(String cmd,Note note){
        Assignment a=note.written();if(a==null)return;
        Expression value=a.result(),where=a.where();if(cmd.equals("generate"))now.answers.remove(a.target);
        if(where==null||a.ranged()||value==null||value.kind==Expression.Kind.MISSING)return;
        Set<String> names=new LinkedHashSet<>();where.names(names);
        // emp > 50 is true for a missing emp as well, but there nobody meant it.
        for(String v:names)if(!v.equals(a.target)&&Boolean.TRUE.equals(where.at(v,'.',0))&&!Boolean.TRUE.equals(where.at(v,(char)0,1e12)))now.answers.computeIfAbsent(a.target,k->new TreeSet<>()).add(v);
    }
    /** This macro holds one name or one number, so nothing in it can fall apart beside an "and". */
    boolean single(String macro){
        if(macro.startsWith("$"))return global(macro)!=null;
        return macro.length()>2&&macro.indexOf('\'')==macro.length()-1&&(macro.equals("`touse'")||now.bound.get(macro.substring(1,macro.length()-1))!=null);
    }
    /** Why an earlier check of this variable no longer counts. */
    String history(String v){
        int[] change=now.lost.get(v);Integer dot=now.partial.get(v);
        // first = visit[1] of a complete visit: no line has added anything.
        if(change!=null&&(dot==null||dot<change[1]))return likely.test(v)?"":" Line "+change[0]+" ruled out missing values, but line "+change[1]+" can add them back.";
        if(dot!=null)return " Line "+dot+" does not remove every kind of missing value. This file also uses codes such as .a or .b, and at least one of them can still pass.";
        int[] narrow=now.narrow.get(v);
        return narrow==null?"":" Line "+narrow[0]+" stores it as "+(narrow[1]==100?"byte":narrow[1]==32740?"int":"long")+", and a number above "+(narrow[1]==100?"100":narrow[1]==32740?"32,740":"2,147,483,620")+" then becomes missing.";
    }

    /** The current statement is judged with what was known before it, so its own effect waits for the next call. */
    void next(int line,Note note,String cmd,String prefix,boolean unknown,boolean inside){
        settle();row=line;
        // The pass ends before restore, and the next one starts with the data as they are here.
        if(now.kept!=null&&note.text.contains("continue")&&LEAVES.matcher(note.text).find()){now.kept=null;now.keptTies=null;}
        captured=Checks.captured(prefix);grouped=prefix.contains("by");this.prefix=prefix;read=false;clock++;
        if(inside!=this.inside){
            this.inside=inside;results=null;
            if(inside){outer=now;now=new State();likely.enter();}
            else{now=outer==null?new State():outer;outer=null;likely.leave();}
        }
        // statsby ..., clear: replaces the data with its results, whatever command follows the colon.
        if(prefix.contains("statsby")&&prefix.contains("clear"))cmd="clear";
        if(cmd.isEmpty()&&veiled(note.text)){
            Note after=behind(note.text);if(after==null){if(carries(note.text))forget();else if(!note.text.endsWith("{"))hidden();return;}
            note=after;cmd=head;captured=true;
        }
        leaves=unknown?Results.after("?",""):Results.after(cmd,note.text);
        switch(cmd){
            case "tempvar":temporary(note.text);break;
            case "stset":if(note.text.strip().indexOf(' ')>0){now.failed=failure(note.text);veiled=now.failed==null;if(!veiled)failures.addAll(now.failed);}break;
            default:if(MACROS.contains(cmd)){macro(cmd,note.text);if(cmd.equals("local")||cmd.equals("global"))likely.list(note.text);}else if(FRESH.contains(cmd))now.failed=null;break;
        }
        if(grouped&&!now.edges.isEmpty())sorted();
        if((!now.bound.isEmpty()||cmd.equals("levelsof"))&&note.text.contains("loc"))filled(note.text);
        // In a loop, a merge that comes first can undo what the lines below it prove, because it runs again.
        if(now.loop.isEmpty()&&now.safe.isEmpty()&&now.tied.isEmpty()&&now.flags.isEmpty()&&now.edges.isEmpty()&&now.kept==null&&now.narrow.isEmpty()&&!ACTIVE.contains(cmd)&&likely.idle()&&!Likely.READS.contains(cmd)&&!prefix.contains("statsby")&&!(ESTIMATES.contains(cmd)&&sampled())&&!likely.models(cmd)&&!(extended()&&CODING.contains(cmd))&&(now.bound.isEmpty()||!cmd.equals("if")&&!cmd.equals("else")))return;
        this.note=here(note);text=this.note.text;command=cmd;this.line=line;this.unknown=unknown;
        if(Table.CODES>1&&(cmd.equals("generate")||cmd.equals("replace")))remember();
    }
    private void temporary(String s){for(String w:Rx.split(s,"\\s+"))if(!w.equals("tempvar"))now.bound.put(w,Shape.of("__*"));}
    private static final Set<String> MACROS=Set.of("local","global","unab","syntax","gettoken","args");
    private static final Pattern INTO=rx("\\bloc(?:al)?\\s*\\(\\s*("+V+")");
    /** levelsof x, local(k) and st_local() give a macro a new content. */
    private void filled(String s){
        if(s.contains("st_local"))now.bound.values().removeIf(Shape::number);
        // A value of levelsof is a number wherever a line compares it with one.
        else for(Matcher m=INTO.matcher(s);m.find();)if(LEVELS.matcher(s).find())now.bound.put(m.group(1),Shape.DIGITS);else now.bound.remove(m.group(1));
    }
    private static final Pattern LEVELS=rx("^levels(?:of)?\\b"),REALS=rx("("+V+")\\s*\\(\\s*(?:real|int(?:eger)?)\\b");
    /** Results that are numbers. r(varlist) is not. */
    private static final Pattern RESULTS=rx("\\b[re]\\s*\\(\\s*(?!(?:N|mean|sd|Var|min|max|sum|sum_w|p\\d+|skewness|kurtosis|r|c|rho|iqr|df_\\w|rmse|r2\\w*|F|p|t|z|se|lb|ub|level)\\s*\\))"),WORDY=rx("^:\\s*word\\s+(?!count\\b)\\S+\\s+of\\s+(.*)$");
    /** What a macro holds after this definition: a name, a number, or nobody knows (null). */
    private Shape value(String s){
        if(s.startsWith("=")){
            Expression e=Expression.all(s.substring(1));if(e!=null&&results!=null&&empty(e))return Shape.LOST;
            if(e==null||RESULTS.matcher(s).find())return null;
            return e.fixed()?Shape.FULL:e.number(proof)?Shape.DIGITS:null;
        }
        if(s.startsWith(":")){
            if(Rx.matches(s,"(?i):\\s*word\\s+count\\b.*"))return Shape.FULL;
            Matcher m=WORDY.matcher(s);if(!m.matches())return null;
            String list=m.group(1).strip();return word(list)?Shape.WORD:null;
        }
        if(LITERAL.matcher(s).matches())return Shape.FULL;
        if(s.startsWith("`")&&s.indexOf('\'')==s.length()-1)return now.bound.get(s.substring(1,s.length()-1));
        if(word(s))return Shape.WORD;
        // local cut 2*r(mean) keeps the text, and the comparison computes it.
        Expression e=RESULTS.matcher(s).find()?null:Expression.all(s);
        // local smp race==1 | race==2 keeps the text as well. Beside an "and" it falls apart, so it is not one number.
        if(e!=null&&(e.kind==Expression.Kind.OR||e.kind==Expression.Kind.AND||e.kind==Expression.Kind.COMPARE))return null;
        return e!=null&&e.number(proof)?Shape.DIGITS:null;
    }
    /** It reads a result that the last command did not leave. */
    private boolean empty(Expression e){
        if(e.kind==Expression.Kind.CALL&&e.text.equals("r")&&e.parts.size()==1)return !results.has(e.parts.get(0).text,false);
        if(e.spreads())for(Expression x:e.parts)if(empty(x))return true;
        return false;
    }
    private static final Pattern LITERAL=Pattern.compile("-?(?:\\d++(?:\\.\\d*+)?|\\.\\d++)");
    private static final Pattern WORDS=rx("[a-z_]\\w*+(?:\\s++[\\w*?-]++)*+"),UNAB=rx("^\\w+\\s+("+V+")\\s*:"),NAMED=rx("("+V+")\\s*\\(\\s*(?:varn|varl|newvar)"),
        TOKEN=rx("^\\w+\\s+("+V+")(?:\\s+("+V+"))?\\s*:\\s*("+V+")");
    /** Most macros in a condition hold a number. Remember those that hold the name of a variable. */
    private void macro(String cmd,String s){
        Matcher m;
        switch(cmd){
            case "local":case "global":
                m=LOCAL.matcher(s);if(!m.find()||m.group(1).equals(now.loop))return;
                String v=(cmd.equals("global")?"$":"")+m.group(1);Shape old=now.bound.get(v),next=captured&&!rehearsal?null:value(s.substring(m.end(1)).strip());
                // After "if x local v name", or in a block that may not run, it can still hold what it held before.
                if(next!=null&&next.number()&&old!=null&&!old.number()&&!now.scopes.isEmpty())next=null;
                if(next!=null)now.bound.put(v,next);else if(old!=null)now.bound.remove(v);
                return;
            case "args":for(String w:Rx.split(s,"\\s+"))now.bound.remove(w);return;
            case "unab":m=UNAB.matcher(s);if(m.find())now.bound.put(m.group(1),Shape.WORD);return;
            case "syntax":
                if(s.contains("var")||s.contains("anything"))now.bound.put("varlist",Shape.WORD);
                for(m=NAMED.matcher(s);m.find();)now.bound.put(Library.lower(m.group(1)),Shape.WORD);
                for(m=REALS.matcher(s);m.find();)now.bound.put(Library.lower(m.group(1)),Shape.DIGITS);
                return;
            default:
                m=TOKEN.matcher(s);if(!m.find()||now.bound.isEmpty())return;
                boolean word=now.bound.get(m.group(3))==Shape.WORD;
                for(int i=1;i<3;i++)if(m.group(i)!=null&&!m.group(i).equals(now.loop))if(word)now.bound.put(m.group(i),Shape.WORD);else now.bound.remove(m.group(i));
        }
    }
    private boolean word(String value){
        if(value.startsWith("`")&&value.indexOf('\'')==value.length()-1)return now.bound.get(value.substring(1,value.length()-1))==Shape.WORD;
        return WORDS.matcher(value).matches()&&!value.equals("_N")&&!value.equals("_n")&&!value.equals("_pi")&&!stored(value);
    }
    /** What follows a macro at the start of a line, as in `q' replace x = 1, where the macro holds quietly or nothing. Null when no command of Stata follows. */
    private static final Pattern VEIL=Pattern.compile("(?:(?:`(?:[^`']|`[^`']*+')*+'|\\$\\w++)(?:\\s*+:\\s*+|\\s++))++");
    private String head="";
    private Note behind(String s){
        Matcher veil=VEIL.matcher(s);if(!veil.lookingAt())return null;
        Matcher first=HEAD.matcher(s).region(veil.end(),s.length());if(!first.find())return null;
        String name=Library.lower(first.group(1));if(foreign.test(name))return null;
        head=Library.command(name);return new Note(s.substring(first.start(1)));
    }
    private static boolean veiled(String s){return !s.isEmpty()&&(s.charAt(0)=='`'||s.charAt(0)=='$');}
    /** local fix "replace x = . if x > 70", and `fix' on a line of its own. */
    private static final Pattern CARRIES=Pattern.compile("(?m)^[ \\t]*(?:loc(?:al)?|gl(?:o(?:b(?:a(?:l)?)?)?)?)[ \\t]+(\\w+)[ \\t]*=?[ \\t]*`?\"(?:(?:qui|cap|noi)\\w*[ \\t:]+)*(?:replace|recode|mvdecode|merge|append|joinby|use|import|reshape|collapse|restore|set[ \\t]+obs)\\b");
    private Set<String> carriers;
    private boolean carries(String s){
        String name=s.charAt(0)=='$'?s.substring(1):s.endsWith("'")?s.substring(1,s.length()-1):"";if(name.isEmpty()||name.length()>40)return false;
        if(carriers==null){carriers=new HashSet<>();for(Matcher m=CARRIES.matcher(doc.text);m.find();)carriers.add(m.group(1));}
        return carriers.contains(name);
    }
    private static final Pattern CALLS=Pattern.compile("[A-Za-z_]\\w*\\("),SUMMED=rx("^[^=]*=\\s*(?:count|total|sum|tag|rowtotal|rownonmiss|rowmiss)\\s*\\(");
    /** `cmd' y x can be anything. Most of the time it leaves the variables alone, so only what follows from a formula is given up. */
    private void hidden(){
        for(var e:List.copyOf(now.safe.entrySet())){
            String row=doc.row(e.getValue());Matcher m=HEAD.matcher(row);if(!m.find())continue;
            String cmd=Library.command(Library.lower(m.group(1))),rest=row.substring(m.end(1));
            if((cmd.equals("generate")||cmd.equals("replace"))&&CALLS.matcher(rest).find()||cmd.equals("egen")&&!SUMMED.matcher(rest).find())write(e.getKey(),null);
        }
    }
    Note here(Note n){return now.loop.isEmpty()||n.text.indexOf("`"+now.loop+"'")<0?n:n.as(name(n.text));}
    void forget(){text=null;reset(line);now.kept=null;now.keptTies=null;}
    /** A line for another frame. What is only likely here stays likely. */
    void frame(String s,Runnable reset){settle();likely.frame(s,reset);}
    /** The end of a block for another frame. */
    void back(Runnable reset){settle();likely.back(reset);}
    /** The rows after input, or a block in another language, which begins on this line. */
    void block(String body,int at){settle();likely.block(body,at,()->{line=at;forget();});}
    /** A statement ends with a brace. The body is what follows, up to the brace that closes it. */
    void open(String s,List<Checks.Item> all,int at){
        settle();now.edges.clear();
        // A failed assert inside capture { } stops only that block.
        boolean plain=!captured&&(s.startsWith("{")||s.regionMatches(true,0,"qui",0,3)||s.regionMatches(true,0,"noi",0,3));
        now.plain.push(plain);
        if(plain)return;
        boolean loop=s.regionMatches(true,0,"for",0,3),names=false;
        if(loop){
            Matcher each=EACH.matcher(s);
            // A list of names is never empty, so the body runs.
            Matcher held=EACH_LIST.matcher(s);String list=each.matches()?each.group(2):now.loop.isEmpty()&&held.find()?named(held,at):null;
            names=now.loop.isEmpty()&&list!=null&&!Logic.includes(list,"_all");
            if(names){fade();now.loop(each.matches()?each.group(1):held.group(1),List.of(Rx.split(list.strip(),"\\s+")));}
            bind(s);
        }
        if(loop)likely.loop(s);
        List<Stop> stops=names?stops(all,at):List.of();
        now.scopes.push(new Scope(names&&stops!=null,names,now.kept));now.scopes.peek().caught=captured;now.scopes.peek().apart.addAll(now.apart.keySet());if(stops!=null)now.scopes.peek().stops=stops;
        if((loop||s.regionMatches(true,0,"wh",0,2))&&!(now.safe.isEmpty()&&now.tied.isEmpty()&&now.flags.isEmpty()&&likely.idle())){
            // Where a brace is missing, nobody knows what the loop repeats. Very deep loops would be read again for each level.
            if(end(all,at)<0||now.scopes.size()>DEEP)reset(doc.line(all.get(at).pos));else rehearse(all,at);
        }
    }
    private static final int DEEP=40;
    /** The closing brace of each block, or -1 where it is missing. 0: the statement does not end with a brace. */
    private int[] ends;
    private int end(List<Checks.Item> all,int at){
        if(ends==null||ends.length!=all.size()){
            ends=new int[all.size()];Deque<Integer> open=new ArrayDeque<>();
            for(int i=0;i<ends.length;i++)if(!all.get(i).foreign){
                String s=all.get(i).syntax().body;
                if(s.startsWith("}")&&!open.isEmpty())ends[open.pop()]=i;
                if(s.endsWith("{")){ends[i]=-1;open.push(i);}
            }
        }
        return ends[at];
    }
    private static final Pattern ROWS_ONLY=rx("\\w+\\s+in\\b"),RC=rx("^if\\s*\\(?\\s*(?:(!)\\s*)?\\(?\\s*(?:_rc\\b|c\\(rc\\))\\s*(?:(==|!=|~=|>)\\s*0\\b)?"),
        COUNTED=rx("^if\\s*\\(?\\s*(?:(!)\\s*)?\\(?\\s*r\\(N\\)\\s*(?:(==|!=|~=|>|<)\\s*([01])\\b)?");
    /** Every continue of this loop. It ends a pass early, so the lines after it may not run for every name. Null when a brace is missing. */
    private List<Stop> stops(List<Checks.Item> all,int at){
        List<Stop> out=new ArrayList<>();Deque<Integer> open=new ArrayDeque<>();int inner=-1,closed=-1,counted=-1;
        // The condition that an else belongs to.
        Map<Integer,Integer> ifs=new HashMap<>();
        for(int i=at+1;i<all.size();i++){
            if(all.get(i).foreign)continue;
            Checks.Parsed p=all.get(i).syntax();String s=p.body;
            if(s.startsWith("}")){
                if(open.isEmpty())return out;
                closed=open.pop();if(closed==inner)inner=-1;
            }
            if(inner<0&&(p.command.equals("continue")||p.command.equals("if")||p.command.equals("else"))&&LEAVES.matcher(s).find()){
                Stop stop=null;
                // The pass ends only when all conditions around the continue hold, so one harmless condition is enough.
                boolean other=p.command.equals("else");
                if(!p.command.equals("continue"))stop=stop(all,i,!other?i:all.get(i-1).syntax().body.startsWith("}")?closed:i-1,!other,counted);
                for(int k:open)if(stop==null)stop=stop(all,k,ifs.getOrDefault(k,k),!ifs.containsKey(k),counted);
                if(stop==null)stop=new Stop(doc.line(all.get(i).pos),Set.of(),null);
                if(stop.line>0&&out.size()<20)out.add(stop);
            }
            if(p.command.equals("count"))counted=i;else if(!Likely.SAME.contains(p.command))counted=-1;
            if(s.endsWith("{")){
                // An else belongs to the block or the line above it.
                if(p.command.equals("else"))ifs.put(i,all.get(i-1).syntax().body.startsWith("}")?closed:i-1);
                if(inner<0&&(s.regionMatches(true,0,"for",0,3)||s.regionMatches(true,0,"wh",0,2)))inner=i;
                open.push(i);
            }
        }
        return null;
    }
    /** What this condition says about the names for which the pass ends. A line of 0 stands for "nothing is lost", and null for "nobody knows". */
    private Stop stop(List<Checks.Item> all,int i,int test,boolean truth,int counted){
        int line=doc.line(all.get(i).pos);if(test<1||all.get(test).foreign)return null;
        String s=all.get(test).syntax().body;if(!s.regionMatches(true,0,"if",0,2))return null;
        Matcher m=RC.matcher(s);
        if(m.find()){
            boolean failed=(m.group(2)==null||!m.group(2).equals("=="))!=(m.group(1)!=null);if(!truth)failed=!failed;
            Checks.Item item=all.get(test-1);if(item.foreign)return null;
            Checks.Parsed p=item.syntax();
            // After "confirm numeric variable", the loop leaves out variables that no comparison can use.
            if(p.command.equals("confirm"))return failed?new Stop(0,Set.of(),null):null;
            if(!p.command.equals("assert")||failed)return null;
            String e=here(p.note).text;int comma=Checks.topComma(e);if(comma>=0)e=e.substring(0,comma);
            return QUALIFIER.matcher(e).find()?null:fine(line,Expression.all(Rx.replaceFirst(e,"^\\w+","")),true);
        }
        m=COUNTED.matcher(s);
        if(m.find()&&counted>=0){
            String op=m.group(2)==null?"!=":m.group(2).replace("~","!"),n=m.group(3)==null?"0":m.group(3);boolean none;
            if(n.equals("0"))none=op.equals("==");else if(op.equals("<"))none=true;else return null;
            if(op.equals("<")&&n.equals("0"))return null;
            if(m.group(1)!=null)none=!none;
            if(none!=truth)return null;
            Matcher c=SUBSET.matcher(here(all.get(counted).syntax().note).text);
            return c.matches()&&!IN.matcher(c.group(1)).find()?fine(line,condition(c.group(1)),false):null;
        }
        // if "`v'" == "grade" continue
        if(truth&&s.indexOf('~')>=0){
            String row=doc.row(doc.line(all.get(test).pos)),v="\"`"+now.loop+"'\"";int k=row.indexOf(v);Set<String> names=new HashSet<>();
            if(k<0||row.indexOf('|')>=0||row.indexOf('&')>=0||row.indexOf('!')>=0||row.indexOf("~=")>=0)return null;
            String rest=row.substring(k+v.length()).strip();boolean list=Rx.matches(row.substring(0,k),"(?i).*\\binlist\\s*\\(\\s*");
            if(!list&&!rest.startsWith("=="))return null;
            Matcher w=Pattern.compile("\\G\\s*"+(list?",":"==")+"\\s*\"(\\w*)\"").matcher(rest);while(w.find())names.add(w.group(1));
            return names.isEmpty()?null:new Stop(line,Set.of(),names);
        }
        return null;
    }
    private Stop fine(int line,Expression e,boolean truth){
        if(e==null)return null;
        Set<String> out=new HashSet<>();for(String x:e.holds(truth,proof))if(!x.startsWith("."))out.add(x);else if(!extended())out.add(x.substring(1));
        return out.isEmpty()?null:new Stop(line,out,null);
    }
    void close(){
        settle();now.edges.clear();
        if(now.plain.isEmpty()||now.plain.pop()||now.scopes.isEmpty())return;
        Scope s=now.scopes.pop(),up=now.scopes.peek();
        if(s.each)leave(s);
        // What only this block has proved does not hold for the other names either, when the block may not have run.
        if(!s.whole())now.apart.keySet().removeIf(v->!s.apart.contains(v)&&s.safe.get(v)==null);
        for(var e:s.safe.entrySet()){
            String v=e.getKey();Integer before=e.getValue(),after=now.safe.get(v),next=after!=null&&(s.shown.contains(v)||s.proves(v,null,after))?after:before!=null&&after!=null?before:null;
            // An error can end capture { } between the line that loses a value and the one that fills it again.
            if(s.caught&&(before==null||!before.equals(after)))next=null;
            if(up!=null&&!up.safe.containsKey(v))up.safe.put(v,before);
            if(next==null)now.safe.remove(v);else now.safe.put(v,next);
        }
        for(var e:s.tied.entrySet()){
            String v=e.getKey();Tie before=e.getValue(),after=now.tied.get(v),next=s.caught?before==after?after:null:s.whole()?after:both(before,after);
            if(up!=null&&!up.tied.containsKey(v))up.tied.put(v,before);
            if(next==null)now.tied.remove(v);else now.tied.put(v,next);
        }
        for(var e:s.flags.entrySet()){
            String v=e.getKey();Flag before=e.getValue(),after=now.flags.get(v),next=s.caught?before==after?after:null:s.whole()?after:either(before,after);
            if(up!=null&&!up.flags.containsKey(v))up.flags.put(v,before);
            if(next==null)now.flags.remove(v);else now.flags.put(v,next);
        }
        if(!s.whole()){now.partial.keySet().removeAll(s.partial);if(now.kept!=s.kept){now.kept=null;now.keptTies=null;}}
        else if(up!=null)up.partial.addAll(s.partial);
    }
    /** The loop is over. What it proved with the loop variable in the name holds for every name in the list. */
    private void leave(Scope s){
        Map<String,Integer> proved=new LinkedHashMap<>(),writes=new HashMap<>();
        if(s.sure)for(String x:now.touched)if(each(x))for(String v:new HashSet<>(stands(x)))writes.merge(v,1,Integer::sum);
        for(String form:now.forms){
            Integer checked=now.safe.remove(form);boolean last=checked!=null&&!now.members.isEmpty();if(checked==null)checked=now.apart.get(form);now.tied.remove(form);now.flags.remove(form);now.flags.remove("!"+form);now.lost.remove(form);now.partial.remove(form);now.narrow.remove(form);
            s.safe.remove(form);s.tied.remove(form);s.flags.remove(form);s.flags.remove("!"+form);
            if(checked!=null&&s.sure)for(String m:now.members){String v=form.replace(EACH_NAME,m);if(s.proves(form,m,checked)&&!doubted(v,form,writes))proved.put(v,checked);}
            // Nothing comes after the last pass, so what holds at its end stays: append using b_`v', then drop if missing(`v').
            if(last){String m=now.members.get(now.members.size()-1);if(s.proves(form,m,checked))proved.put(form.replace(EACH_NAME,m),checked);}
        }
        for(String key:now.flagged){
            Flag f=now.flags.get(key);if(f==null)continue;
            Set<String> names=new LinkedHashSet<>();boolean some=false;
            for(String x:valid(f)){
                String dot=x.startsWith(".")?".":"",form=x.substring(dot.length());
                if(!each(form)){names.add(x);continue;}
                some=true;
                if(s.whole())for(String v:stands(form))if(!doubted(v,form,writes))names.add(dot+v);
            }
            if(some){if(!s.flags.containsKey(key))s.flags.put(key,null);now.flags.put(key,flag(names,f.none,f.unit,f.whole));}
        }
        fade();now.loop("",List.of());now.answers.keySet().removeIf(Guards::each);
        for(var e:proved.entrySet()){
            String v=e.getKey();s.shown.add(v);if(!s.safe.containsKey(v))s.safe.put(v,now.safe.get(v));
            // A later line can change it through a star or a stub, as in mvdecode inc*, mv(-9).
            now.safe.put(v,e.getValue());track(v);now.lost.remove(v);now.partial.remove(v);
        }
    }
    /** What two flags have in common: the variable has one of them, and nobody knows which. */
    private Flag either(Flag a,Flag b){
        if(a==null||b==null)return null;
        boolean unit=a.unit&&b.unit;
        boolean whole=a.whole&&b.whole;
        if(a.none||b.none){Flag f=a.none?b:a;return f.unit==unit&&f.whole==whole?f:new Flag(f.names,f.none,unit,whole,f.at);}
        Set<String> out=valid(a);out.retainAll(valid(b));return out.isEmpty()?null:flag(out,false,unit,whole);
    }
    private Tie both(Tie a,Tie b){
        if(a==null||b==null)return null;
        if(a==b||a.all)return b;
        if(b.all)return a;
        Set<String> out=new HashSet<>();for(String x:a.names)if(valid(a,x)&&valid(b,x))out.add(x);
        return out.isEmpty()?null:relate(out);
    }
    /** On its second pass, a loop starts from whatever its last line left behind. Only losses count here. */
    private long steps;
    private void rehearse(List<Checks.Item> all,int at){
        // Thousands of loops inside each other would take too long.
        if(steps>40L*all.size()+100_000){reset(doc.line(all.get(at).pos));return;}
        Map<String,Shape> bound=new HashMap<>(now.bound);
        boolean was=captured;rehearsal=true;aside.clear();
        try{
            for(int pass=0;pass<6;pass++){
                int before=now.safe.size(),depth=1;long ties=changes;boolean copy=false,closed=false;
                for(int i=at+1;i<all.size();i++){
                    Checks.Item item=all.get(i);steps++;
                    if(item.foreign){reset(doc.line(item.pos));continue;}
                    Checks.Parsed p=item.syntax();String s=p.body;
                    if(s.startsWith("}")){if(--depth==0){closed=true;break;}}
                    if(s.endsWith("{"))depth++;
                    if(s.isEmpty()||s.startsWith("{")||s.startsWith("}"))continue;
                    // Between preserve and restore the data are a copy.
                    if(p.command.equals("preserve")){copy=true;continue;}
                    if(p.command.equals("restore")){if(!copy||s.indexOf(',')>=0)reset(doc.line(item.pos));copy=false;continue;}
                    if(copy||p.command.equals("assert")||p.command.equals("isid"))continue;
                    // A temporary variable is no other variable.
                    if(p.command.equals("tempvar")){temporary(s);continue;}
                    captured=true;clock++;Note after=p.command.isEmpty()&&veiled(p.body)?behind(p.body):null;
                    int row=doc.line(item.pos);
                    if(after!=null){Note n=here(after);String cmd=head;likely.run(cmd,n,p.head,row,true,true,false,()->effect(cmd,n,row,false));}
                    else{Note n=here(p.note);boolean own=foreign.test(p.name);likely.run(p.command,n,p.head,row,true,true,own,()->effect(p.command,n,row,own));}
                }
                if(!closed||copy){reset(doc.line(all.get(at).pos));break;}
                if(now.safe.size()==before&&ties==changes)break;
            }
        }finally{rehearsal=false;captured=was;now.bound=bound;}
    }
    private long changes;
    /** Complete variables that the loop drops. A pass that makes one again without a missing value leaves it complete:
     * where no line makes it again, nothing can read it. */
    private final Map<String,Integer> aside=new HashMap<>();
    private void again(String v,boolean complete){
        Integer checked=aside.remove(v);
        if(checked!=null&&complete&&!now.safe.containsKey(v))write(v,checked);
    }
    private boolean certain(){return !captured;}
    private void write(String v,Integer at){
        Scope s=now.scopes.peek();
        if(s!=null&&!s.safe.containsKey(v))s.safe.put(v,now.safe.get(v));
        if(at==null)now.safe.remove(v);else{now.safe.put(v,at);form(v);track(v);}
    }
    private void tie(String v,Tie t){
        Tie old=now.tied.get(v);if(old==t)return;
        Scope s=now.scopes.peek();
        if(s!=null&&!s.tied.containsKey(v))s.tied.put(v,old);
        if(t==null)now.tied.remove(v);else if(old!=null||now.tied.size()<TIES){now.tied.put(v,t);form(v);track(v);}
        if(old!=null)changes++;
    }
    private void add(String v,int at){
        if(rehearsal)return;
        likely.sure(v);
        if(now.safe.size()<MAX){write(v,at);now.lost.remove(v);now.partial.remove(v);now.narrow.remove(v);}
    }
    /** The variable may hold a missing value from here on. */
    private void remove(String v,int at){
        clear(v,at);for(String x:meant(v))clear(x,at);
        if(now.loop.isEmpty())return;
        now.touched.add(v);
        if(each(v))for(String x:stands(v))clear(x,at);
        else for(String form:List.copyOf(now.forms))if(stands(form,v)){
            Integer checked=now.safe.getOrDefault(form,now.apart.get(form));clear(form,at);if(checked!=null)now.apart.put(form,checked);
        }
    }
    private void clear(String v,int at){likely.gone(v);lose(v,at);tie(v,null);unmark(v);gain(v);now.narrow.remove(v);now.edges.remove(v);now.apart.remove(v);}
    /** A line gives this variable numbers. What was known about its missing values is over under its other names as well: `v' in a loop and each name that it stands for. */
    private void renewed(String v){
        tie(v,null);unmark(v);if(now.loop.isEmpty())return;
        if(each(v))for(String x:stands(v)){tie(x,null);unmark(x);}
        else for(String form:List.copyOf(now.forms))if(stands(form,v)){tie(form,null);unmark(form);}
    }
    Shape shape(String token){return names(token);}
    private void lose(String v,int at){
        Integer checked=now.safe.get(v);if(checked==null)return;
        write(v,null);
        if(now.lost.size()<MAX&&checked!=at)now.lost.put(v,new int[]{checked,at});
    }
    /** The variable no longer exists, or a new one takes its name. */
    private void vanish(String v){
        likely.gone(v);
        if(now.safe.containsKey(v)){if(rehearsal)aside.put(v,now.safe.get(v));write(v,null);}
        now.lost.remove(v);now.partial.remove(v);now.doubtful.remove(v);now.narrow.remove(v);now.edges.remove(v);now.apart.remove(v);tie(v,null);unmark(v);gain(v);
        if(!now.loop.isEmpty())now.touched.add(v);
    }
    /** Do the data of this line come from input? Then they have a few rows, and svmat easily adds more of them. */
    private boolean typedIn(int line){
        boolean typed=false;for(Checks.Item x:items){if(doc.line(x.pos)>=line)break;String c=x.foreign?"":x.syntax().command;if(FRESH.contains(c))typed=c.equals("input");}return typed;
    }
    private void reset(int at){
        now.wiped=true;likely.clear();
        for(String v:List.copyOf(now.safe.keySet()))lose(v,at);
        for(String v:List.copyOf(now.tied.keySet()))tie(v,null);
        for(String v:List.copyOf(now.flags.keySet()))mark(v,null);
        now.partial.clear();now.doubtful.clear();now.narrow.clear();now.edges.clear();now.apart.clear();dropped=false;
    }
    /** Every name that this text can stand for. An unknown macro can be anything. */
    private Shape names(String token){
        Shape out=new Shape();
        for(int i=0;i<token.length();){
            char c=token.charAt(i);
            if(c=='`'){
                int open=0,from=i;
                while(i<token.length()){char x=token.charAt(i++);if(x=='`')open++;else if(x=='\''&&--open==0)break;}
                Shape known=now.bound.get(token.substring(from+1,Math.max(from+1,i-1)));
                if(known==null)out.any();else out.then(known);
            }else if(token.startsWith(EACH_NAME,i)){out.words(now.members);i+=EACH_NAME.length();}
            else if(c=='$'||c=='~'||c=='*'){out.any();i++;while(c=='$'&&i<token.length()&&part(token.charAt(i)))i++;}
            else if(c=='?'){out.one();i++;}
            else{out.text(String.valueOf(c));i++;}
        }
        return out;
    }
    private static boolean plain(String token){return IS_NAME.matcher(token).matches()&&!each(token);}
    /** One variable changes. Its name may be put together from macros. */
    private void changed(String token,int at){
        if(IS_NAME.matcher(token).matches()){remove(token,at);return;}
        Shape p=names(token);likely.gone(token,p);
        if(!now.loop.isEmpty())now.blurred.add(p);
        if(p.all()){
            for(String v:List.copyOf(now.safe.keySet()))clear(v,at);
            for(String v:List.copyOf(now.tied.keySet()))clear(v,at);
            for(String v:List.copyOf(now.flags.keySet()))if(!v.equals(Expression.SAMPLE))mark(v,null);
            now.narrow.clear();now.edges.clear();swept=clock;return;
        }
        for(String v:like(p))clear(v,at);
        for(String v:List.copyOf(looped))if(p.matches(v)||stands(v).stream().anyMatch(p::matches))clear(v,at);
    }
    /** stfill age, forward copies values from an earlier row of the same subject, so a variable without gaps stays without gaps.
     * With baseline it writes into every row, and what a variable such as touse says about others is over. */
    private void carried(String s,int at){
        Matcher list=FILLS.matcher(s);if(!list.matches()){reset(at);return;}
        boolean all=list.group(2)==null||BASELINE.matcher(list.group(2)).find();
        for(String w:Rx.split(list.group(1).strip(),"\\s+")){
            List<String> meant=List.of(w);
            if(!IS_NAME.matcher(w).matches()){
                Shape p=w.indexOf('-')>=0?new Shape():names(w);if(w.indexOf('-')>=0)p.any();
                Set<String> known=new LinkedHashSet<>(now.tied.keySet());known.addAll(now.partial.keySet());known.addAll(now.safe.keySet());
                // A flag knows something about other variables, and one of those may be meant.
                for(var f:now.flags.entrySet()){known.add(bare(f.getKey()));for(String x:f.getValue().names)known.add(x.startsWith(".")?x.substring(1):x);}
                for(Tie t:now.tied.values())if(t.names!=null)known.addAll(t.names);
                meant=new ArrayList<>();for(String k:known)if(!k.equals(Expression.SAMPLE)&&(p.all()||p.matches(k)))meant.add(k);
            }
            for(String v:meant){
                // In a loop over age and bmi, age stays complete when only bmi has gaps.
                List<String> full=safe(v)?List.of():each(v)?stands(v):meant(v);
                if(full.isEmpty()){if(!safe(v))remove(v,at);else if(all)renewed(v);continue;}
                boolean complete=true;for(String x:new LinkedHashSet<>(full))if(!safe(x)){complete=false;if(each(v))clear(x,at);else remove(x,at);}else if(all)renewed(x);
                if(each(v)&&!now.loop.isEmpty())now.touched.add(v);
                if(!complete)clear(v,at);else if(all)renewed(v);
            }
        }
    }
    /** Several variables change: those before the first option or parenthesis. */
    private void listed(String s,int at){
        int stop=s.length();for(int i=0;i<s.length();i++)if("(,=".indexOf(s.charAt(i))>=0){stop=i;break;}
        String[] words=Rx.split(s.substring(0,stop).strip(),"\\s+");
        for(int i=1;i<words.length;i++){
            String w=words[i];
            if(w.equals("if")||w.equals("in"))break;
            if(w.startsWith("~"))continue;
            // A macro on its own can hold a whole list, and a range covers names that are not written here.
            boolean list=w.indexOf('$')>=0;
            for(int k=w.indexOf('`');k>=0;k=w.indexOf('`',k+1)){int e=w.indexOf('\'',k);Shape x=e<0?null:now.bound.get(w.substring(k+1,e));if(x==null||x==Shape.WORD)list=true;}
            if(list||w.equals("_all")||w.equals("-")||w.indexOf('-')>=0){reset(at);return;}
            changed(w,at);
        }
    }
    /** Remember what a loop variable can stand for. */
    /** 1/3 5 7(2)11, with no missing value and no macro among them. */
    private static final Pattern PLAIN=rx("(?:[-+]?\\d[\\d./()\\[\\]:-]*+\\s*+)++");
    private void bind(String s){
        Matcher m=LOOP.matcher(s);if(!m.matches())return;
        String name=m.group(2),how=m.group(3).toLowerCase(Locale.ROOT),list=m.group(4).strip();if(list.endsWith("{"))list=list.substring(0,list.length()-1).strip();
        Shape values=null;
        if(m.group(1).toLowerCase(Locale.ROOT).startsWith("forv"))values=Shape.FULL;
        else if(Rx.matches(how,"of\\s+num\\w*"))values=PLAIN.matcher(list).matches()?Shape.FULL:Shape.DIGITS;
        else if((how.equals("in")||Rx.matches(how,"of\\s+(?:var|newl)\\w*"))&&list.length()<4000&&Rx.matches(list,"[\\w*?\\s]+"))
            values=new Shape().words(List.of(Rx.split(list,"\\s+")));
        if(values==null&&Rx.matches(how,"of\\s+(?:var|newl)\\w*"))values=Shape.WORD;
        if(values==null)now.bound.remove(name);else now.bound.put(name,values);
    }
    private void settle(){
        if(text!=null){text=null;likely.run(command,note,prefix,line,false,captured,unknown,()->effect(command,note,line,unknown));}
        // drop if wage > r(p99) reads r() before it empties it.
        if(leaves!=null){results=leaves;leaves=null;}
    }
    private void effect(String cmd,Note note,int at,boolean unknown){
        String s=note.text;
        if(!unknown&&Results.storage(cmd,s))return;
        if(!now.edges.isEmpty()&&(!STILL.contains(cmd)||shifts(cmd,note)))now.edges.clear();
        if(extended()){
            // assert income != .d says that there is none.
            if(!cmd.equals("assert"))asked(s);
            if(CODING.contains(cmd))coding(cmd,note);
        }
        if(cmd.equals("stfill")){carried(s,at);return;}
        if(SPLITS.contains(cmd)){
            // Without any stset, the data were stset before they were saved. Then only the variable that says how a record ends can change, and its name is not known.
            if(veiled&&now.failed==null||!cmd.equals("stsplit")&&!cmd.equals("sttocc"))reset(at);else for(String v:now.failed!=null?now.failed:failures)remove(v,at);
            return;
        }
        switch(cmd){
            case "assert":{
                int comma=Checks.topComma(s);
                String e=comma<0?s:s.substring(0,comma);
                if(!certain()||comma>=0&&s.indexOf("rc0",comma)>0||e.length()<8||QUALIFIER.matcher(e).find())return;
                learn(Expression.all(Rx.replaceFirst(e,"^\\w+","")),true,at);return;
            }
            case "isid":
                // Without missok, isid stops when an identifier is missing.
                if(certain()&&s.indexOf(',')<0&&!QUALIFIER.matcher(s).find()&&Rx.matches(s,"(?i)isid[\\s\\w]+")&&!Logic.includes(s,"using")){
                    List<String> names=List.of(Rx.split(s.strip(),"\\s+"));
                    for(String v:names.subList(1,names.size()))add(v,at);
                }
                return;
            case "keep":case "drop":{
                Matcher m=SUBSET.matcher(s);boolean keep=cmd.equals("keep");
                if(m.matches()){if(certain()&&!IN.matcher(m.group(1)).find())learn(condition(m.group(1)),keep,at);return;}
                if(ROWS_ONLY.matcher(s).lookingAt())return;
                if(keep){
                    List<Shape> stay=new ArrayList<>();
                    for(String w:Rx.split(s.strip(),"\\s+")){
                        if(w.equalsIgnoreCase("keep"))continue;
                        if(w.indexOf('-')>=0||w.equals("_all")||w.indexOf('`')>=0||w.indexOf('$')>=0||w.indexOf('~')>=0){dropped=true;return;}
                        // keep inc keeps income as well.
                        stay.add(names(w+"*"));
                    }
                    if(!certain()){dropped=true;return;}
                    for(String v:List.copyOf(now.safe.keySet()))if(stay.stream().noneMatch(p->p.matches(v)))vanish(v);
                    // ln(income) was made and income stays behind. Another file can bring an income of its own.
                    Set<String> named=new TreeSet<>(List.of(Rx.split(s.strip(),"\\s+")));Set<String> all=new TreeSet<>(now.tied.keySet());for(Tie t:now.tied.values())all.addAll(t.names);for(Flag f:now.flags.values())all.addAll(f.names);all.addAll(now.edges.keySet());all.addAll(now.partial.keySet());
                    for(String x:all){String v=x.startsWith(".")||x.startsWith("!")?x.substring(1):x;if(!named.contains(v)&&!v.equals(Expression.SAMPLE)&&!each(v)&&(stay.stream().noneMatch(p->p.matches(v))||!now.safe.containsKey(v))){track(v);vanish(v);}}
                    return;
                }
                // A dropped variable cannot be read. It matters only if some later line creates it again.
                for(String w:Rx.split(s.strip(),"\\s+")){
                    if(w.equals("drop"))continue;
                    if(plain(w)){vanish(w);continue;}
                    if(w.indexOf('-')>=0||w.equals("_all")||w.indexOf('`')>=0||w.indexOf('$')>=0){dropped=true;continue;}
                    Shape p=names(w);for(String v:List.copyOf(now.safe.keySet()))if(p.matches(v)){if(certain())vanish(v);else now.doubtful.add(v);}
                }
                return;
            }
            case "generate":case "replace":if(!rehearsal)answer(cmd,note);assign(cmd,note,at);return;
            case "clonevar":{
                Matcher m=LOCAL.matcher(s);if(!m.find()){dropping(s,at);return;}
                assign("generate",note.as("generate"+s.substring(m.start(1)-1)),at);return;
            }
            case "duplicates":{
                Matcher m=TAG.matcher(s);
                if(m.matches()){vanish(m.group(1));boolean every=!QUALIFIER.matcher(s).find();if(rehearsal)again(m.group(1),every);else if(certain()&&every)add(m.group(1),at);}
                return;
            }
            case "egen":egen(s,at);return;
            case "rename":{
                Matcher m=RENAME.matcher(s);
                if(!m.matches()){listed(s.replace('(',' ').replace(')',' '),at);return;}
                String a=m.group(1),b=m.group(2);
                if(each(a)||each(b)||!certain()){changed(a,at);changed(b,at);return;}
                Integer checked=now.safe.get(a);Tie old=now.tied.get(a);Flag flag=now.flags.get(a),none=now.flags.get("!"+a);String edge=now.edges.get(a);
                vanish(a);vanish(b);if(edge!=null)now.edges.put(b,edge);
                if(checked!=null)add(b,checked);
                if(old!=null)tie(b,old);
                if(flag!=null)mark(b,flag);
                if(none!=null)mark("!"+b,none);
                return;
            }
            case "preserve":
                if(rehearsal)return;
                now.kept=new HashMap<>(now.safe);now.keptTies=new HashMap<>(now.tied);now.keptApart=new HashMap<>(now.apart);now.keptAt=clock;return;
            case "restore":
                if(option(NOT,s).lookingAt()){now.kept=null;now.keptTies=null;return;}
                if(now.kept==null||!certain())reset(at);
                else{
                    Map<String,Integer> kept=now.kept;Map<String,Tie> ties=now.keptTies;
                    for(String v:List.copyOf(now.safe.keySet()))if(!kept.containsKey(v))write(v,null);
                    for(var e:kept.entrySet())write(e.getKey(),e.getValue());
                    for(String v:List.copyOf(now.tied.keySet()))if(!ties.containsKey(v))tie(v,null);
                    for(var e:ties.entrySet())tie(e.getKey(),e.getValue());
                    for(var e:List.copyOf(now.flags.entrySet()))if(e.getValue().at>=now.keptAt)mark(e.getKey(),null);
                    now.lost.clear();now.partial.clear();now.doubtful.clear();now.apart.clear();now.apart.putAll(now.keptApart);
                }
                if(!ProgramUse.retains(s)){now.kept=null;now.keptTies=null;}
                return;
            case "set":if(Rx.matches(s,"(?i)set?\\s+obs\\b.*"))reset(at);return;
            case "mata":if(s.contains("st_"))reset(at);return;
            case "local":{
                Matcher m=LOCAL.matcher(s);if(m.find()&&m.group(1).equals(now.loop)){now.bound.remove(m.group(1));for(String form:List.copyOf(now.forms))clear(form,at);now.wiped=true;now.loop="";}
                macro(cmd,s);return;
            }
            case "foreach":case "forvalues":if(rehearsal)bind(s);return;
            case "for":each(s,at);return;
            case "recode":recode(note,at);return;
            case "mvencode":{
                // It puts numbers in place of missing values and never the other way round.
                Matcher m=ENCODE.matcher(s);
                if(!m.matches()||QUALIFIER.matcher(s).find()){for(String v:List.copyOf(now.tied.keySet()))tie(v,null);return;}
                for(String v:Rx.split(m.group(1),"\\s+")){renewed(v);if(certain())add(v,at);}
                return;
            }
            case "recast":if(option(FORCE,s).lookingAt())listed(s,at);return;
            case "markout":{
                // markout touse a b sets touse to 0 where a or b is missing.
                String[] words=Rx.split(s.strip(),"\\s+");
                if(words.length<2||!plain(words[1])||rehearsal||!certain())return;
                Set<String> names=new LinkedHashSet<>();Flag old=now.flags.get(words[1]);
                if(old!=null)names.addAll(valid(old));
                for(int i=2;i<words.length;i++)if(IS_NAME.matcher(words[i]).matches())names.add(words[i]);else break;
                mark(words[1],flag(names,false));return;
            }
            case "if":case "else":inline(s,at);return;
            case "while":case "program":return;
            case "merge":case "joinby":{
                int comma=s.indexOf(',');String options=comma<0?"":s.substring(comma);Matcher unmatched=UNMATCHED.matcher(options);
                // The rows that stay have the values they had, unless update fills some of them.
                boolean same=cmd.equals("merge")?ROWS_KEPT.matcher(options).find():!unmatched.find()||Rx.matches(unmatched.group(1),"(?i)none|master");
                if(same&&dropped)brought(s,at);
                if(!same)reset(at);
                joined();
                if(same&&options.contains("update")){
                    for(String v:List.copyOf(now.tied.keySet()))tie(v,null);
                    for(String v:List.copyOf(now.flags.keySet()))mark(v,null);
                }
                // The variable that says where each observation comes from has no missing values.
                if(cmd.equals("merge")&&!note.made().isEmpty()){vanish(note.made());if(rehearsal)again(note.made(),true);else if(certain())add(note.made(),at);}
                return;
            }
            case "collapse":case "contract":collapse(cmd,s,at);return;
            default:
                if(ESTIMATES.contains(cmd))estimate(cmd,s);
                else if(now.flags.containsKey(Expression.SAMPLE)&&!QUIET.contains(cmd))mark(Expression.SAMPLE,null);
                // Without if, in or a weight, a missing quantile means that
                // the original value was missing too. Replacing either breaks the link.
                if(cmd.equals("xtile")&&certain()&&!unknown&&!rehearsal){
                    Matcher m=SIMPLE_XTILE.matcher(s);
                    if(m.matches()&&!now.tied.containsKey(m.group(2)))tie(m.group(2),relate(Set.of(m.group(1))));
                }
                if(now.safe.isEmpty()&&now.loop.isEmpty()&&now.partial.isEmpty()&&now.tied.isEmpty()&&now.flags.isEmpty()&&now.narrow.isEmpty()&&likely.idle())return;
                if(BESIDE.matcher(s).find())return;
                if(unknown||FRESH.contains(cmd)||cmd.equals("svmat")&&typedIn(at)||note.clears()&&!SETTINGS.contains(cmd)){
                    reset(at);if(cmd.equals("append"))joined();
                    // After clear, nothing is left that this line could have changed.
                    else if(cmd.equals("clear"))now.lost.clear();
                    else if(!unknown&&!rehearsal){now.loaded=at;now.answers.clear();}
                    return;
                }
                if((dropped||!now.doubtful.isEmpty())&&(CREATES.contains(cmd)||option(MADE,s).lookingAt()))
                    for(String w:Rx.split(s,"\\W+"))if(!w.isEmpty()&&safe(w)&&(dropped||now.doubtful.contains(w)))remove(w,at);
                if(CHANGES.contains(cmd)||note.replaces()&&!FILES.contains(cmd)){
                    Matcher g=note.replaces()?null:option(MADE,s);
                    if(g!=null&&g.lookingAt()){for(String w:Rx.split(g.group(1).strip(),"\\s+"))if(plain(w))vanish(w);return;}
                    // Without a list, destring goes through every variable.
                    if(cmd.equals("destring")&&Rx.matches(s,"(?i)destring\\s*,.*\\bforce\\b.*"))reset(at);else listed(s,at);
                }
        }
    }
    /** After a join a variable can have come from the using file. Neither
     * the last load nor any earlier loss identifies the source reliably.
     * Keep evidence of writes to the current data, including this join. */
    private void joined(){if(now.loaded>=0)now.lost.values().removeIf(x->x[1]<=now.loaded);}
    /** With subpop(), svy counts all other observations as used, whatever they hold. */
    private static final Pattern SUBPOP=rx("\\bsvy\\b[^:]*,[^:]*\\bsub\\w*\\s*\\("),LEVELS_OF=Pattern.compile("\\([^()]*\\)");
    /** regress y x keeps the observations where y and x are known. Later code can ask for them with e(sample). */
    private void estimate(String cmd,String s){
        if(!sampled())return;
        // heckprobit keeps the observations without an outcome.
        if(rehearsal||!certain()||cmd.equals("heckprobit")||SUBPOP.matcher(prefix).find()||cmd.equals("proportion")&&s.contains("miss")){mark(Expression.SAMPLE,null);return;}
        Set<String> names=new LinkedHashSet<>();String[] words=Rx.split(s,"\\s+");
        // intreg low high x: either limit can be missing.
        int free=cmd.equals("intreg")?2:0,depth=0;
        for(int i=1;i<words.length;i++){
            String w=words[i];int cut=w.indexOf(',');if(cut>=0)w=w.substring(0,cut);
            if(w.equals("if")||w.equals("in")||depth==0&&(w.startsWith("[")||w.startsWith("(")||w.startsWith("|")))break;
            // L.(x y) reads other rows of x and y.
            int open=depth;for(int k=0;k<w.length();k++)if(w.charAt(k)=='(')depth++;else if(w.charAt(k)==')')depth=Math.max(0,depth-1);
            if(open==0&&depth==0&&free--<=0)for(String one:Rx.split(w,"#+")){
                // L.x and F.x are the value of another row. D.x needs the one of this row as well, and i.x too.
                int dot=one.lastIndexOf('.');String how=dot<0?"":Library.lower(LEVELS_OF.matcher(one.substring(0,dot)).replaceAll(""));
                String v=one.substring(dot+1);if(how.indexOf('l')<0&&how.indexOf('f')<0&&plain(v))names.add(v);
            }
            if(cut>=0&&depth==0)break;
        }
        mark(Expression.SAMPLE,flag(names,false));
    }
    /** collapse (sum) x puts a number in every row. A mean is complete only if x was. */
    private void collapse(String cmd,String s,int at){
        Map<String,String> links=new HashMap<>();
        Set<String> complete=completed(cmd,s,new HashSet<>(now.safe.keySet())::contains,links);
        reset(at);
        if(certain()){
            for(String v:complete)if(plain(v))add(v,at);
            if(!rehearsal)links.forEach((v,key)->tie(v,relate(Set.of(key))));
        }
    }
    /** The variables without missing values after collapse or contract, given those before it. */
    Set<String> completed(String cmd,String s,Predicate<String> before){
        return completed(cmd,s,before,null);
    }
    private Set<String> completed(String cmd,String s,Predicate<String> before,Map<String,String> links){
        Set<String> complete=new LinkedHashSet<>();
        int comma=Checks.topComma(s);String body=comma<0?s:s.substring(0,comma),options=comma<0?"":s.substring(comma+1);
        Matcher by=(cmd.equals("collapse")?BY:FREQ).matcher(options);boolean grouped=by.find();
        if(cmd.equals("contract")){
            complete.add(grouped?by.group(1).strip():"_freq");
            for(String w:Rx.split(body,"\\s+"))if(before.test(w))complete.add(w);
        }else{
            if(grouped)for(String w:Rx.split(by.group(1).strip(),"\\s+"))if(before.test(w))complete.add(w);
            String key=grouped&&links!=null&&plain(by.group(1).strip())?by.group(1).strip():null;
            String stat="mean";Matcher m=STAT.matcher(body).region(Math.min(8,body.length()),body.length());
            while(m.find()){
                if(m.group(1)!=null){stat=m.group(1).toLowerCase(Locale.ROOT);continue;}
                String made=m.group(2)!=null?m.group(2):m.group(4),old=m.group(3)!=null?m.group(3):m.group(4);
                if(made==null){if(m.group().startsWith("["))break;continue;}
                if(made.equals("if")||made.equals("in"))break;
                // If every missing q implies a missing wage, the mean wage
                // in the missing group of collapse, by(q) is missing as well.
                // A sum or count can be zero in that group.
                boolean middle=MIDDLES.contains(stat)||Rx.matches(stat,"p\\d+");
                if(key!=null&&middle&&tied(old,key))links.put(made,key);
                if(SUMS.contains(stat)||middle&&before.test(old))complete.add(made);
            }
        }
        return complete;
    }
    private static final Pattern BY=rx("\\bby\\s*\\(([^()]*)\\)"),FREQ=rx("\\bf(?:req?)?\\s*\\(([^()]*)\\)");
    /** recode x (.=0) fills the plain missing values. recode x (9=.) makes new ones. */
    private void recode(Note note,int at){
        String s=note.text;Matcher m=note.recode();
        if(m==null||s.indexOf('`')>=0||s.indexOf('$')>=0){
            // With gen(), the old variables stay as they are.
            if(!option(APART,s).lookingAt())listed(s,at);
            return;
        }
        boolean some=QUALIFIER.matcher(s).find(),numbers=true,plain=false,every=false;
        for(Matcher r=RULE.matcher(m.group(2));r.find();){
            String from=" "+(r.group(1)!=null?r.group(1):r.group(3)).strip().toLowerCase(Locale.ROOT)+" ",to=(r.group(2)!=null?r.group(2):r.group(4)).strip();
            if(!NUMBER.matcher(to).matches()){numbers=false;break;}
            plain|=from.contains(" . ");every|=Rx.matches(from,".* (?:mis|miss\\w*|else|\\*) .*");
        }
        List<String> old=List.of(Rx.split(m.group(1),"\\s+")),names=old;String options=m.group(3);
        // recode _all (99 = .) can change every variable.
        if(old.contains("_all")){if(!numbers&&!option(APART,s).lookingAt())changed("*",at);return;}
        if(options!=null&&!options.isBlank()){
            Matcher g=NEW.matcher(options.strip());
            if(!g.matches()){if(!option(APART,s).lookingAt())listed(s,at);return;}
            names=List.of(Rx.split(g.group(1),"\\s+"));
            if(names.size()!=old.size())return;
        }
        boolean fresh=names!=old,full=numbers&&!some;
        for(int i=0;i<names.size();i++){
            String v=names.get(i);boolean complete=full&&(every||plain&&!extended()||safe(old.get(i)));
            if(fresh)vanish(v);
            else if(!numbers){remove(v,at);continue;}
            else renewed(v);
            if(complete&&certain())add(v,at);
        }
    }
    /** What is known where the variable is 1, or where it is 0, after this assignment. */
    private Flag flagged(Assignment a,boolean replace,boolean one){
        Expression value=a.result(),where=a.where();Flag old=replace?now.flags.get(one?a.target:"!"+a.target):null;
        if(value==null||a.some()&&where==null&&!a.ranged())return null;
        boolean number=value.kind==Expression.Kind.NUMBER,other=value.kind==Expression.Kind.MISSING||number&&Expression.zero(value.text)==one;
        if(!one&&!number&&!other&&!value.logical())return null;
        boolean all=!replace||!a.some(),unit=(value.logical()||value.kind==Expression.Kind.MISSING||number&&(value.text.equals("0")||value.text.equals("1")))&&(all||old!=null&&old.unit);
        boolean whole=unit||(value.logical()||value.kind==Expression.Kind.MISSING||number&&Rx.matches(value.text,"\\d+"))&&(all||old!=null&&old.whole);
        if(other){
            if(!a.some())return flag(Set.of(),true,unit,whole);
            if(old==null)return null;
            if(old.none||rehearsal||a.ranged())return old.unit==unit&&old.whole==whole?old:new Flag(old.names,old.none,unit,whole,old.at);
            // "replace touse = 0 if missing(x)" leaves 1 only where x is not missing.
            Set<String> names=valid(old);names.addAll(where.holds(false,proof));names.remove(a.target);names.remove("."+a.target);
            return flag(names,false,unit,whole);
        }
        if(rehearsal)return null;
        Set<String> names=new LinkedHashSet<>(number?Set.of():value.holds(one,proof));
        if(where!=null)names.addAll(where.holds(true,proof));
        names.remove(a.target);names.remove("."+a.target);
        if(replace&&a.some()){
            if(old==null)return null;
            if(!old.none)names.retainAll(valid(old));
        }
        return flag(names,false,unit,whole);
    }
    /** "if x == 1 replace y = ." may or may not run. */
    private void inline(String s,int at){
        if(s.endsWith("{"))return;
        int k=inner(s);if(k<0)loose(s,at);else if(k<s.length())maybe(s.substring(k),at);
    }
    /** Where the command of a one-line "if x == 1 replace y = 2" starts, or the end when none follows. -1 when the line cannot be read or opens a block. */
    static int inner(String s){
        if(s.endsWith("{"))return -1;
        int k=0;
        for(int i=0;i<4;i++){
            if(word(s,k,"else")){k+=4;while(k<s.length()&&Character.isWhitespace(s.charAt(k)))k++;continue;}
            if(!word(s,k,"if"))break;
            Expression e=Expression.read(s,k+2,s.length());if(e==null)return -1;
            k=e.to;while(k<s.length()&&(s.charAt(k)==')'||Character.isWhitespace(s.charAt(k))))k++;
        }
        return word(s,k,"if")||word(s,k,"else")?-1:k;
    }
    private static boolean word(String s,int at,String w){int end=at+w.length();return s.regionMatches(true,at,w,0,w.length())&&(s.length()==end||!part(s.charAt(end)));}
    private void maybe(String s,int at){
        Matcher head=HEAD.matcher(s);if(!head.find()){loose(s,at);return;}
        String name=Library.lower(head.group(1));boolean was=captured;captured=true;
        try{effect(Library.command(name),new Note(s.substring(head.start(1))),at,foreign.test(name));}finally{captured=was;}
    }
    /** The text cannot be read, so every name in it may change. */
    private void loose(String s,int at){
        for(String w:Rx.split(s,"\\W+"))if(FRESH.contains(w)){reset(at);return;}
        if(s.indexOf('`')>=0||s.indexOf('$')>=0){reset(at);return;}
        for(String v:List.copyOf(now.safe.keySet()))if(Logic.includes(s,v))remove(v,at);
        for(String v:List.copyOf(now.tied.keySet()))if(Logic.includes(s,v))remove(v,at);
    }
    private static final Pattern NUMBERS=rx("^for\\s+(?:X\\s+in\\s+)?num");
    /** for var a b: replace X = . runs once for each variable. */
    private void each(String s,int at){
        Matcher m=FOR.matcher(s);if(!m.matches()){reset(at);return;}
        String list=m.group(1),body=m.group(2);
        if(!Rx.matches(list,"[\\w\\s]+")||list.length()>4000){
            // X is a number, or one of the names that the list stands for. Read each command once with a macro in its place.
            Shape old=now.bound.remove("X"),x=NUMBERS.matcher(s).find()?Shape.DIGITS:list.length()<=4000&&Rx.matches(list,"[\\w\\s*?]+")?new Shape().words(List.of(Rx.split(list.strip(),"\\s+"))):null;
            if(x!=null)now.bound.put("X",x);
            for(String one:Rx.split(body,"\\\\"))maybe(one.strip().replace("X","`X'"),at);
            if(old==null)now.bound.remove("X");else now.bound.put("X",old);
            return;
        }
        // for in for: once the names are filled in no X is left, and the rest is the same for each of them.
        if(deep>2&&list.indexOf('X')>=0){loose(s,at);return;}
        String[] words=body.indexOf('X')<0?new String[]{""}:Rx.split(list.strip(),"\\s+");
        deep++;
        try{for(String w:words)for(String one:Rx.split(body,"\\\\")){
            Matcher head=HEAD.matcher(one=Rx.replaceAll(one.strip(),"X",Matcher.quoteReplacement(w)));if(!head.find()){reset(at);return;}
            String name=Library.lower(head.group(1));
            effect(Library.command(name),new Note(one.substring(head.start(1))),at,foreign.test(name));
        }}finally{deep--;}
    }
    private int deep;
    private void learn(Expression e,boolean truth,int at){
        if(e==null||rehearsal)return;
        Set<String> names=new LinkedHashSet<>(e.holds(truth,proof));
        for(String v:List.copyOf(names))if(!v.startsWith(".")||!extended())for(String x:partners(v.startsWith(".")?v.substring(1):v))names.add(x);
        for(String v:names){
            if(!v.startsWith("."))add(v,at);
            else{
                // x != . leaves .a to .z. That matters only where such codes are in use.
                String name=v.substring(1);
                if(names.contains(name)||now.safe.containsKey(name))continue;
                if(extended()){
                    if(now.partial.put(name,at)==null&&!now.scopes.isEmpty())now.scopes.peek().partial.add(name);
                }else add(name,at);
            }
        }
    }
    /** If this variable is not missing, neither are these. */
    Set<String> partners(String v){
        Tie t=now.tied.get(v);if(t==null||t.all)return Set.of();
        Set<String> out=new HashSet<>();for(String x:t.names)if(valid(t,x))out.add(x);
        return out;
    }
    private static boolean part(char c){return Character.isLetterOrDigit(c)||c=='_';}
    /** A new variable with a name that is not known exactly. It can only be one that was dropped before. */
    private void dropping(String s,int at){
        if(!dropped&&now.doubtful.isEmpty())return;
        String[] words=Rx.split(s.strip(),"[\\s=]+");int i=1;
        if(words.length>2&&Rx.matches(words[1],"(?i)byte|int|long|float|double|str(?:\\d+|l)?"))i=2;
        if(words.length<=i)return;
        String token=words[i];int colon=token.indexOf(':');if(colon>0)token=token.substring(0,colon);
        if(dropped){changed(token,at);return;}
        Shape p=names(token);for(String v:List.copyOf(now.doubtful))if(p.matches(v))remove(v,at);
    }
    static final Pattern WORDLESS=Pattern.compile("^[^=\\n]*=\\s*`?\"[^\"\\d`\\n]*\"");
    private void assign(String cmd,Note note,int at){
        Assignment a=note.assign();boolean replace=cmd.equals("replace");
        if(a==null){
            if(!replace){dropping(note.text,at);return;}
            String[] words=Rx.split(note.text.strip(),"[\\s=]+",3);
            if(words.length>1)changed(words[1],at);
            return;
        }
        String target=a.target,zero="!"+target;
        // Text has no numeric missing values, so there is nothing to know about it.
        if(a.result()!=null&&a.result().kind==Expression.Kind.TEXT&&!each(target)){
            // replace day = "" if day == "n/a": from here on, a date made of it can be missing.
            if(!replace)vanish(target);else if(WORDLESS.matcher(doc.row(at)).find())changed(target,at);
            return;
        }
        Flag flag=flagged(a,replace,true),none=flagged(a,replace,false);
        if(captured&&!rehearsal){
            if(flag!=null)flag=replace?either(now.flags.get(target),flag):null;
            if(none!=null)none=replace?either(now.flags.get(zero),none):null;
        }
        assign(a,replace,at);mark(target,flag);mark(zero,none);
        // replace x = . if a == 1 surely adds missing values, and the line that ended the check may not have.
        int[] gone=replace&&!rehearsal&&a.result()!=null&&a.result().kind==Expression.Kind.MISSING?now.lost.get(target):null;
        if(gone!=null&&gone[1]!=at)now.lost.put(target,new int[]{gone[0],at});
    }
    /** A byte holds numbers up to 100 and an int up to 32,740. A larger number becomes missing.
     * Only what the text shows counts: a constant, a row number or a running sum. A large number inside a formula says nothing: 100*poor is a share in percent, and yr-2000 is small. */
    private boolean fits(Expression e,boolean small){
        if(e==null||e.logical())return true;
        double most=most(e);if(!Double.isNaN(most))return most<=(small?100:32740);
        switch(e.kind){
            case NUMBER:return Math.abs(size(e))<=(small?100:32740);
            case NAME:return !small||grouped||!e.text.equals("_n")&&!e.text.equals("_N");
            case NEGATE:case SUM:case PRODUCT:
                // dofc(t)*24: the hours since 1960 are more than an int holds.
                if(!small&&e.kind==Expression.Kind.PRODUCT&&e.parts.size()==2)for(int k=0;k<2;k++)if(e.parts.get(k).kind==Expression.Kind.NUMBER&&Math.abs(size(e.parts.get(k)))>=3&&e.parts.get(1-k).kind==Expression.Kind.CALL&&DAILY.contains(e.parts.get(1-k).text))return false;
                for(Expression x:e.parts)if(x.kind!=Expression.Kind.NUMBER&&!fits(x,small))return false;return true;
            case POWER:return false;
            case CALL:
                if(e.text.equals("sum"))return false;
                if(e.text.equals("cond")&&e.parts.size()==3)return fits(e.parts.get(1),small)&&fits(e.parts.get(2),small);
                // 1 January 2020 is 21915, and a time is counted in milliseconds.
                return !(TIMES.contains(e.text)||small&&DAYS.contains(e.text));
            default:return true;
        }
    }
    private static final Set<String> TIMES=Set.of("clock","tc","now","mdyhms","dhms","cofd","cofC","Cofc","Clock"),DAYS=Set.of("mdy","date","daily","td","today","dofc","dofC","dofm","dofq","dofw","dofy","dofh","dofb","year","doy","yearly","mofd","monthly","ym","tm","qofd","quarterly","yq","tq","wofd","weekly","yw","tw","hofd","yh","birthday","nextbirthday");
    private static final Set<String> DAILY=Set.of("mdy","date","daily","td","today","dofc","dofC","dofm","dofq","dofw","dofy");
    /** The largest absolute value of a formula with random numbers, as in int(130*runiform()). NaN when it holds anything else. */
    private static double most(Expression e){
        List<Expression> in=e.parts;
        switch(e.kind){
            case NUMBER:return Math.abs(size(e));
            case NEGATE:return most(in.get(0));
            case SUM:return most(in.get(0))+most(in.get(1));
            case PRODUCT:return most(in.get(0))*most(in.get(1));
            case QUOTIENT:return in.get(1).kind==Expression.Kind.NUMBER?most(in.get(0))/Math.abs(size(in.get(1))):Double.NaN;
            case CALL:
                switch(e.text){
                    case "runiform":return in.isEmpty()?1:in.size()==2?Math.max(most(in.get(0)),most(in.get(1))):Double.NaN;
                    case "runiformint":return in.size()==2?Math.max(most(in.get(0)),most(in.get(1))):Double.NaN;
                    case "rnormal":return in.isEmpty()?5:in.size()==1?most(in.get(0))+5:most(in.get(0))+5*most(in.get(1));
                    case "int":case "floor":case "ceil":case "trunc":case "abs":return in.size()==1?most(in.get(0)):Double.NaN;
                    case "round":return in.isEmpty()?Double.NaN:most(in.get(0));
                    default:return Double.NaN;
                }
            default:return Double.NaN;
        }
    }
    private static double size(Expression number){try{return Double.parseDouble(number.text);}catch(NumberFormatException e){return 25000;}}
    /** "replace x = top if x > top" never makes a missing value: no number is larger than a missing top. */
    private static boolean capped(Assignment a){if(a.capped==null)a.capped=caps(a);return a.capped;}
    private static boolean caps(Assignment a){
        if(a.where()==null||a.result()==null)return false;
        Expression where=a.where();String top=Rx.replaceAll(a.value.substring(a.result().from,a.result().to),"\\s+",""),test=a.value.substring(a.at());
        for(Expression x:where.kind==Expression.Kind.AND?where.parts:List.of(where))
            if(x.kind==Expression.Kind.COMPARE&&x.text.startsWith(">")&&x.parts.get(0).kind==Expression.Kind.NAME&&x.parts.get(0).text.equals(a.target)
                &&Rx.replaceAll(test.substring(x.parts.get(1).from,x.parts.get(1).to),"\\s+","").equals(top))return true;
        return false;
    }
    private void assign(Assignment a,boolean replace,int at){
        String target=a.target;Expression value=a.result(),where=a.where();
        // "replace x = `top' if x > `top'" gives the largest value to the missing ones. That says nothing in their favour.
        boolean finite=value!=null&&value.never(facts),never=finite||replace&&capped(a),empty=value!=null&&value.kind==Expression.Kind.MISSING;
        // A running sum of sales can become too large for a long as well. A running count can't.
        boolean longer=!replace&&never&&a.type.equals("long")&&value!=null&&value.kind==Expression.Kind.CALL&&value.text.equals("sum")&&value.parts.size()==1&&!value.parts.get(0).logical()&&value.parts.get(0).kind!=Expression.Kind.NUMBER;
        boolean narrow=longer||!replace&&never&&(a.type.equals("byte")||a.type.equals("int"))&&!fits(value,a.type.equals("byte"));
        if(narrow)never=false;
        // Where s is missing, so is the new value, or the condition fails.
        Set<String> with=new LinkedHashSet<>(8);
        if(value!=null)with.addAll(value.strict());
        if(where!=null)for(String x:where.holds(true,proof))if(!x.startsWith(".")||!extended())with.add(x.startsWith(".")?x.substring(1):x);
        List<String> own=List.copyOf(with);for(String v:own)few(with,v);
        if(replace){
            Tie kept=now.tied.get(target);if(never){renewed(target);tie(target,kept);}
            Tie before=now.tied.get(target);boolean itself=value!=null&&value.strict().contains(target);
            Tie after;
            if(empty||itself&&before!=null&&before.all)after=before;
            else if(!a.some())after=null;
            else if(before==null)after=null;
            else if(itself)after=before;
            else if(before.all)after=relate(with,own);
            else{Set<String> keep=new HashSet<>();for(String v:before.names)if(valid(before,v)&&with.contains(v))keep.add(v);after=relate(keep);}
            if(!a.some()&&!captured){
                if(itself&&before!=null&&!before.all)few(with,target);
                with.remove(target);after=empty?EMPTY:relate(with,own);
            }
            if(!never){
                boolean keep=after!=null;
                remove(target,at);
                if(keep&&!rehearsal)tie(target,after.at<clock&&!after.all?refresh(after):after);
                return;
            }
            tie(target,rehearsal?null:after!=null&&after.names.isEmpty()&&!after.all?null:after);
            if(now.safe.containsKey(target))return;
            // "replace x = 0 if missing(x)" fills every gap, so no missing value is left.
            if(certain()&&finite&&(!a.some()||!a.range&&where!=null&&filled(where,target)))add(target,at);
            return;
        }
        // A new variable. If the name was in use before, it was dropped in between.
        if(rehearsal){
            boolean full=never&&(!a.some()||held(a,where));if(!full&&now.safe.containsKey(target))remove(target,at);else tie(target,null);
            again(target,full);return;
        }
        vanish(target);
        if(each(target)&&!never)remove(target,at);
        if(captured)return;
        if(narrow&&now.narrow.size()<MAX)now.narrow.put(target,new int[]{at,a.type.equals("byte")?100:longer?2147483620:32740});
        if(never&&(!a.some()||held(a,where)))add(target,at);
        if(!never&&!narrow)edge(a);
        with.remove(target);
        if(empty)tie(target,EMPTY);else if(!with.isEmpty())tie(target,relate(with,own));
    }
    /** gen k = x * 12 if !missing(x) after drop if missing(x): the condition is true in every row. */
    private boolean held(Assignment a,Expression where){return !a.ranged()&&where!=null&&held(where,0);}
    private boolean held(Expression c,int depth){
        if(depth>6)return false;
        if(c.kind==Expression.Kind.AND){for(Expression x:c.parts)if(!held(x,depth+1))return false;return true;}
        if(c.kind==Expression.Kind.COMPARE)return (c.text.equals("<")||c.text.equals("!=")||c.text.equals("~="))&&c.parts.get(1).kind==Expression.Kind.MISSING&&c.parts.get(1).text.equals(".")&&c.parts.get(0).kind==Expression.Kind.NAME&&safe(c.parts.get(0).text);
        if(c.kind!=Expression.Kind.NOT)return false;Expression m=c.parts.get(0);if(m.kind!=Expression.Kind.CALL||!m.text.equals("missing")&&!m.text.equals("mi")||m.parts.isEmpty())return false;
        for(Expression x:m.parts)if(x.kind!=Expression.Kind.NAME||!safe(x.text))return false;return true;
    }
    /** Add the partners of v until the limit is reached. */
    private void few(Set<String> to,String v){
        Tie t=now.tied.get(v);if(t==null||t.all)return;
        for(String x:t.names){if(to.size()>=WITH)return;if(valid(t,x))to.add(x);}
    }
    /** The target itself changed, so keep only the partners that are still valid and count from now. */
    private Tie refresh(Tie t){
        Set<String> out=new HashSet<>();for(String v:t.names)if(valid(t,v))out.add(v);
        return out.isEmpty()?null:relate(out);
    }
    private boolean filled(Expression where,String target){
        Set<String> left=where.holds(false,proof);
        return left.contains(target)||!extended()&&left.contains("."+target);
    }
    private static final Pattern MISSING=rx("\\bm(?:i(?:s(?:s(?:i(?:n(?:g)?)?)?)?)?)?\\b(?!\\s*\\()");
    private void egen(String s,int at){
        Matcher m=MAKES.matcher(s);
        if(!m.matches()){dropping(s,at);return;}
        String type=m.group(1),target=m.group(2),function=m.group(3).toLowerCase(Locale.ROOT),rest=m.group(4);
        int close=0,depth=1;
        for(;close<rest.length()&&depth>0;close++){char c=rest.charAt(close);if(c=='(')depth++;else if(c==')')depth--;}
        String args=rest.substring(0,Math.max(0,close-1)).strip(),after=rest.substring(Math.min(close,rest.length()));
        // In by(m), the m is a variable.
        String options=after.indexOf(',')<0?"":Rx.replaceAll(after.substring(after.indexOf(',')),"\\([^()]*\\)","()");
        boolean some=QUALIFIER.matcher(" "+after.strip()+" ").find(),missing=MISSING.matcher(options).find();
        boolean never=COUNTS.contains(function)&&!missing;
        if(!never&&COMPLETE.contains(function)){
            if(function.equals("group")){
                never=missing;
                if(!never&&Rx.matches(args,"[\\w\\s]+")){never=true;for(String v:Rx.split(args,"\\s+"))never&=safe(v);}
            }else{Expression e=Expression.all(args);never=e!=null&&e.never(facts);}
        }
        if(!never&&ROWS.contains(function)&&Rx.matches(args,"[\\w\\s]+"))for(String v:Rx.split(args,"\\s+"))never|=safe(v);
        boolean narrow=never&&type!=null&&(type.equalsIgnoreCase("byte")||type.equalsIgnoreCase("int"))&&(function.equals("total")||function.equals("sum")||function.equals("rowtotal"));
        if(narrow)never=false;
        if(rehearsal){
            boolean full=never&&!some;if(!full&&now.safe.containsKey(target))remove(target,at);else tie(target,null);
            again(target,full);return;
        }
        boolean was=now.safe.containsKey(target);
        if(was)remove(target,at);else vanish(target);
        if(each(target)&&!never)remove(target,at);
        if(never&&!some&&certain())add(target,at);
        if(narrow&&certain()&&now.narrow.size()<MAX)now.narrow.put(target,new int[]{at,type.equalsIgnoreCase("byte")?100:32740});
        // Where the count of missing values is 0, none of them is missing.
        if(function.equals("rowmiss")&&!some&&certain()&&Rx.matches(args,"[\\w\\s*?-]+")){
            Set<String> names=new LinkedHashSet<>();for(String v:Rx.split(args,"\\s+"))if(IS_NAME.matcher(v).matches())names.add(v);
            mark("!"+target,flag(names,false,false,true));
        }
    }
    /** Variables that cannot be missing where e is true, or where e is false. */
    static Set<String> holds(String e,boolean truth,int depth){
        Expression x=Expression.all(e);return x==null?Set.of():x.holds(truth,v->false);
    }
}
