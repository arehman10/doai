package doai;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;
import doai.Expression.Kind;

/**
 * What is known about the data at one point of the do-file: the variables with the numbers they can hold,
 * where they can be missing, how large the groups are and in which order the observations stand.
 * View answers what an expression can give in some of the observations.
 */
final class Table {
    /** One condition that is known to hold, or not to hold, in some observations. The row says how the observations were counted when it was written. */
    static final class Atom {
        final Expression e;final boolean truth;final String row;final Set<String> names;
        Atom(Expression e,boolean truth,String row){
            // mi(real(s)), real(s) == . and real(s) >= . all say missing(real(s)), and !mi(real(s)) says that it is not.
            if((e.kind==Kind.CALL&&e.text.equals("mi")&&e.parts.size()==1||e.kind==Kind.COMPARE&&e.parts.get(1).kind==Kind.MISSING&&e.parts.get(1).text.equals("."))&&e.parts.get(0).kind==Kind.CALL&&e.parts.get(0).text.equals("real")&&e.parts.get(0).parts.size()==1&&e.parts.get(0).parts.get(0).kind==Kind.NAME){
                boolean no=e.kind==Kind.COMPARE&&(e.text.equals("!=")||e.text.equals("<"));if(e.kind==Kind.CALL||no||e.text.equals("==")||e.text.equals(">=")){e=Expression.all("missing(real("+e.parts.get(0).parts.get(0).text+"))");truth^=no;}
            }
            this.e=e;this.truth=truth;this.row=row;Set<String> n=e.every;
            if(n==null){n=new HashSet<>();read(e,n);called(e,n);e.every=n=Collections.unmodifiableSet(n);}names=n;
        }
        private String key;
        String key(){
            if(key==null){
                String k=truth?e.yes:e.no;if(k==null){StringBuilder b=new StringBuilder();k=write(e,truth,b)?"+"+b:"-"+b;if(truth)e.yes=k;else e.no=k;}
                key=names.contains("_n")||names.contains("_N")?k+"@"+row:k;
            }
            return key;
        }
        boolean same(Atom x){return this==x||key().equals(x.key());}
    }
    /** Where all of these hold, the variable is not missing. */
    static final class Fact {
        final List<Atom> all;final int level;
        Fact(List<Atom> all,int level){this.all=all;this.level=level;}
        boolean names(String v){for(Atom a:all)if(a.names.contains(v))return true;return false;}
        boolean same(Fact x){
            if(this==x)return true;
            if(level!=x.level||all.size()!=x.all.size())return false;
            for(int i=0;i<all.size();i++)if(!all.get(i).same(x.all.get(i)))return false;
            return true;
        }
    }
    /** The variable is a + b times the number of the observation, counted in this way. */
    static final class Index {
        final double a,b;final String row;
        Index(double a,double b,String row){this.a=a;this.b=b;this.row=row;}
        boolean same(Index x){return x!=null&&a==x.a&&b==x.b&&row.equals(x.row);}
    }
    /** bysort id: gen j = _n: each id has a row with j = 1, and one for each number up to the count that it surely has. Holds as long as no row goes that has one of these. */
    static final class Turns {
        final double first,count;final List<String> keys;final Map<String,Long> at;final String rows;
        Turns(double first,double count,List<String> keys,Map<String,Long> at,String rows){this.first=first;this.count=count;this.keys=keys;this.at=at;this.rows=rows;}
        boolean has(double k){return k>=first&&k<first+count&&(k-first)==Math.rint(k-first);}
    }
    Turns turns(double first,String by){
        if(by.isEmpty())return null;Map<String,Long> at=new HashMap<>();for(String k:by.split(" "))at.put(k,stamp(k));return new Turns(first,1,Arrays.asList(by.split(" ")),at,rows);
    }
    /** What is left of it for these rows, or null. */
    Turns turns(String v){
        Val x=vars.get(v);if(x==null||x.turns==null||!x.turns.rows.equals(rows))return null;for(Map.Entry<String,Long> k:x.turns.at.entrySet())if(stamp(k.getKey())!=k.getValue())return null;return x.turns;
    }
    /** Some codes, such as 98 and 99, were made missing. Before that, the variable had this stamp. */
    static final class Was {
        final long born;final Set<Double> codes;
        Was(long born,Set<Double> codes){this.born=born;this.codes=codes;}
    }
    /** egen n = anycount(q1-q6), values(98 99), or rowmiss(q1-q6) where codes is null: the list as it was then. */
    static final class Count {
        final Map<String,Long> of;final Set<Double> codes;
        /** The function that counted: anycount, rowmiss, rownonmiss or rowtotal. The list can be that of inc_*, as far as the do-file names it. */
        final String kind;final boolean guess;
        Count(Map<String,Long> of,Set<Double> codes,String kind,boolean guess){this.of=of;this.codes=codes;this.kind=kind;this.guess=guess;}
    }
    /** How the variable was made. Where it is not missing, the condition held and all that the value needs was there. */
    static final class Made {
        final Expression value;final Atom given;final String row;final Set<String> names=new HashSet<>();
        /** The source of a cut or quantile. Its nonmissing condition is implicit. */
        String binned;
        /** Upper limit for a generated byte, int or long. Zero for other types. */
        int ceiling;
        Made(Expression value,Atom given,String row){this.value=value;this.given=given;this.row=row;if(value!=null){read(value,names);called(value,names);}if(given!=null)names.addAll(given.names);}
        /** The numbers were stored in another type: 1 as whole numbers, 2 as float. The value itself can lie next to the number that was stored. */
        int rounds;
        Range before(Range r){
            r=r.plain();if(rounds==0||r.empty())return r;
            return rounds==1?Range.of(r.lo-1,r.hi+1):Range.of(r.lo-1e-6*Math.abs(r.lo)-1e-30,r.hi+1e-6*Math.abs(r.hi)+1e-30);
        }
    }
    /** gen g = 0, then replace g = 1 if x > 5: where g is 1, x > 5 holds. Every observation went one of these ways. */
    static final class Way {
        final Range value;final List<Atom> all;
        Way(Range value,List<Atom> all){this.value=value;this.all=all;}
    }
    /** The lowest, the highest, the mean or another statistic of some values. Two of them with the same pool are made of the same numbers. */
    static final class Mark {
        /** The rows that were read, the groups, and the values with the condition. */
        final String rows,keys,what,kind;
        /** 1: the values are not all alike. 2: no two are alike, and there are at least four. */
        final int gap;
        /** The variable whose values these are, or 0. */
        final long of;
        /** Other values that are there only where these are, too: the mean of htn is there where one sbp is, if htn comes from sbp. */
        Set<String> also=Set.of();
        /** The other way round, for a count: one poor needs one cons, if poor comes from cons. */
        Set<String> gives=Set.of();
        /** A total of numbers above 0: one of them is enough for a total above 0. */
        boolean above;
        /** egen byte m = max(x) is missing where x is 500. */
        int lost;
        /** The count is a total of weights. */
        boolean weighed;
        /** egen n = total(!mi(x)), or egen any = max(x < .): each 1 in it stands for a value of the variables in gives. */
        boolean counts;
        boolean count(){return counts||kind.equals("count");}
        /** These are the values of a whole variable, and nobody expects them to be all alike. */
        boolean vary;
        Mark(String rows,String keys,String what,String kind,int gap,long of){this.rows=rows;this.keys=keys;this.what=what;this.kind=kind;this.gap=gap;this.of=of;}
        boolean pool(Mark x){return rows.equals(x.rows)&&what.equals(x.what);}
        Mark at(String now){Mark m=new Mark(now,keys,what,kind,gap,of);m.also=also;m.gives=gives;m.above=above;m.lost=lost;m.weighed=weighed;m.vary=vary;m.counts=counts;return m;}
        /** 0 for the lowest value, 50 for the median, 100 for the highest, and -1 for what has no place among them. */
        double rank(){return kind.equals("min")?0:kind.equals("max")?100:kind.equals("median")?50:Rx.matches(kind,"p\\d+(?:\\.\\d+)?")?Double.parseDouble(kind.substring(1)):-1;}
        /** So many values have to be there for a result. */
        int least(){return kind.startsWith("sd")||kind.startsWith("sem")||kind.equals("Var")||kind.equals("ipolate")?2:Set.of("mean","iqr","mad","mdev","firstnm","lastnm","total.").contains(kind)||rank()>=0?1:0;}
        boolean same(Mark x){return x!=null&&pool(x)&&kind.equals(x.kind)&&gap==x.gap&&of==x.of&&also.equals(x.also)&&gives.equals(x.gives)&&above==x.above&&lost==x.lost&&counts==x.counts;}
    }
    /** What is known about one variable. Nobody changes it after it is in a table. */
    /** gen top = min(income, 60000): where income is missing, top is 60000. src is a copy of income that nobody sees, value is what stands there instead,
     * and text is what a condition has to ask for, as long as at says that nothing has changed it. */
    static final class Stood {
        final String src,text;final Range value;final Map<String,Long> at;
        /** 1: the unknown number can only be lower than what stands there, as after min(). -1: only higher, as after max(). 0: nobody knows. */
        final int way;
        /** recode educ (1/6=1) (7/12=2) (missing=9): the do-file gives the unknown ones a group of their own, and g > 2 asks for them. g > 1 takes in the 2 as well as the 9. */
  double besides=Double.NaN;
  Stood(String src,String text,Range value,Map<String,Long> at,int way){this.src=src;this.text=text;this.value=value;this.at=at;this.way=way;}
  Stood besides(double x){Stood s=new Stood(src,text,value,at,way);s.besides=x;return s;}
        static List<Stood> both(List<Stood> a,List<Stood> b){
            if(a==b||b.isEmpty())return a;if(a.isEmpty())return b;List<Stood> out=new ArrayList<>(a);
            for(Stood x:b){int k=0;while(k<out.size()&&!out.get(k).src.equals(x.src))k++;if(k==out.size())out.add(x);else if(out.get(k)!=x)out.set(k,new Stood(x.src,x.text,x.value.hull(out.get(k).value),x.at,x.way==out.get(k).way?x.way:0).besides(x.besides==out.get(k).besides?x.besides:Double.NaN));}
            return out;
        }
    }
    static final String SRC="doai_src_";
    /** How many such copies there are. */
    int srcs;
    /** Other rows or other names stand here now. The copies stay, with nothing but the answer whether they can be missing. */
    void unghost(){
        if(srcs==0){ghosts.clear();return;}
        Map<String,Val> keep=new HashMap<>();for(String g:ghosts.keySet())if(g.startsWith(SRC))keep.put(g,new Val(ghosts.get(g).range));
        ghosts.clear();for(Map.Entry<String,Val> e:keep.entrySet())ghosts.put(e.getKey(),e.getValue());
    }
    /** The copies that belong to the variables of another file. */
    void lend(Table f){if(f.srcs==0)return;for(String g:f.ghosts.keySet())if(g.startsWith(SRC)&&!ghosts.containsKey(g))ghosts.put(g,new Val(f.ghosts.get(g).range));srcs=Math.max(srcs,f.srcs);}
    /** Which original input a suggested guard may test, and on which rows.
     * A conditional replacement can leave earlier, unrelated values intact. */
    static final class InputGuard {
        static final InputGuard NONE=new InputGuard("",false,false);
        // A partial replacement whose original rows can no longer be identified.
        static final InputGuard REVIEW=new InputGuard("?",false,false);
        // The measurement used before a merge is not identified in the result.
        static final InputGuard MERGED=new InputGuard("?merge",false,false);
        final String source,condition;
        final boolean unitRank,keepZero,nonnegative;
        final String factor;
        final Expression where;
        final Map<String,Long> at;
        InputGuard(String source,boolean unitRank,boolean keepZero){
            this.source=source;this.unitRank=unitRank;this.keepZero=keepZero;
            condition="";where=null;at=Map.of();factor="";nonnegative=false;
        }
        InputGuard(String source,String condition,Expression where,Map<String,Long> at){
            this.source=source;this.condition=condition;this.where=where;this.at=Map.copyOf(at);
            unitRank=false;keepZero=false;factor="";nonnegative=false;
        }
        InputGuard(String source,String factor,long stamp,boolean nonnegative){
            this.source=source;this.factor=factor;this.nonnegative=nonnegative;
            condition=factor+"<0";where=Expression.all(condition);at=Map.of(factor,stamp);
            unitRank=false;keepZero=false;
        }
        boolean current(Table d){
            for(Map.Entry<String,Long> e:at.entrySet())
                if(!d.has(e.getKey())||d.stamp(e.getKey())!=e.getValue())return false;
            return true;
        }
        static InputGuard common(InputGuard a,InputGuard b){
            if(a.equals(b))return a;
            return a==REVIEW||b==REVIEW||a==MERGED||b==MERGED||a.where!=null||b.where!=null?REVIEW:NONE;
        }
        @Override public int hashCode(){return Objects.hash(source,condition,unitRank,keepZero,at,factor,nonnegative);}
        @Override public boolean equals(Object other){
            if(this==other)return true;
            if(!(other instanceof InputGuard))return false;
            InputGuard b=(InputGuard)other;
            return unitRank==b.unitRank&&keepZero==b.keepZero&&source.equals(b.source)
                &&condition.equals(b.condition)&&at.equals(b.at)&&factor.equals(b.factor)&&nonnegative==b.nonnegative;
        }
    }
    static final class Val {
        List<Stood> stood=List.of();Turns turns;
        InputGuard guard=InputGuard.NONE;
        /** expand 2, gen(d): how many old rows there are, where d is 0, and how many copies. The last one names the rows. */
        Range[] doubled;String doubledAt;
        /** gen u = runiform(): the rows that it was drawn for. */
        String uniform;
        Range range;List<Fact> facts=List.of();List<Way> ways=List.of();Index index;String size;Made made;
        /** The variable has one value in each group of these variables. */
        Set<String> same=Set.of();
        /** A missing value in it can only be a plain point, and no code such as .a. */
        boolean plain;
        /** A fresh float can already contain -2^127. A new assignment may change its type,
         * so copy() deliberately drops this fact. */
        boolean floatFloor;
        /** Origin of integer overflow, one-based. copy() drops it on a new write. */
        int storageAt;
        /** Direct floating-point calculation only. Do not propagate its inverse through sums or aliases. */
        int overflowAt;
        /** The kinds of missing value that can stand in it: "." for a plain one, "d" for .d. Null: nobody knows. A copy has to be told again. */
        String gaps;
        /** The kinds that cannot stand in it, where nobody knows all the others: after drop if refused, with refused = income == .a, there is no .a in income. */
        String less="";
        /** Codes assigned here while other, unobserved codes can still exist. */
        String reasons="";
        String recorded(){
            String known=gaps();
            return known==null?gaps(reasons,less,true):known;
        }
        /** The kind of missing value with this letter stands only where the condition holds: replace income = .r if refused == 1. */
        List<Fact> only=List.of();
        String gaps(){return range.miss==Range.NEVER?"":gaps!=null?gaps:plain?".":null;}
        static String gaps(String a,String b){if(a==null||b==null)return null;for(char c:b.toCharArray())if(a.indexOf(c)<0)a+=c;return a;}
        static String gaps(String a,String without,boolean less){if(a==null)return null;StringBuilder out=new StringBuilder();for(char c:a.toCharArray())if(without.indexOf(c)<0)out.append(c);return out.toString();}
        /** The random draws behind the values. */
        Set<String> draws=Set.of();
        /** Those of them that move the value whatever the others give. A ~ behind the name says that several observations share the draw. Null: all, where the values are spread. */
        Set<String> free;
        Mark mark;
        /** Where the value is the number of observations in the group, this holds in all of them: count(x) and x. */
        Atom every;
        /** The values came here from other rows. */
        boolean far;
        /** A count that is stored as byte is missing only where it is larger than this. Every test against a smaller number still gives the right answer. 0: no such limit. */
        double over;
        /** The rows in which the variable was made, once the data hold other rows. */
        String root;
        /** The number of observations when the values were drawn. Copies made later do not add new draws. */
        double drawn;
        /** In one of the ways through the lines above, no observation holds a number. */
        boolean hollow;
        /** Some observation holds a number, as in any variable that came with the data. */
        boolean base;
        /** A text that was made from a number that is never missing. */
        boolean digits;
        /** Special characters or an overlong number assigned directly to text. */
        int textRisk;
        /** The texts themselves, when the do-file types them in after input. Rows may have gone since then. */
        List<String> typedIn;
        /** Some of the texts are there and can be read neither as a number nor as a date: the "." that tostring writes, or "n/a". In the levels of Range. */
        int dumb;
        /** Logarithms, or differences and means of logarithms. */
        boolean logs;
    /** egen pick = tag(id): the rows and the variables that were tagged. No id has two rows with a 1. */
    String tag="";
    /** Some of the numbers can be logarithms. */
        boolean loggy;
        /** The number in every observation, in the order that place names. */
        double[] cells;String place;
        /** These are all the numbers it can hold, and at least one of them is no whole number. */
        double[] few;
        /** The values in a few random copies of the data. */
        Sample.Column col;
        /** Two variables with the same stamp hold the same values, observation by observation. */
        long born;
        /** egen m = rowmean(q*): the list with its values, and what was done with it. */
        String across,part;
        Was was;Count count;
        /** Made from variables about which nobody knows anything since a command that cannot be read. */
        boolean vague;
        /** It was there everywhere until a loop or a list that nobody can read may have changed it. */
        boolean faint;
        /** The do-file has not shown this variable. It stands here because loaded data usually have it. */
        boolean supposed;
        /** The numbers came with the data, or are sums and means of such numbers. All of them together add up to 0 only by chance. */
        boolean came;
        /** Every value can be the 0 that was put into a hole, so there may be no spread at all. */
        boolean voided;
        /** A text that tostring or decode made. "." in it is a missing number, and nothing says so. */
        boolean letters;
        /** A number of rows or of answers. In a balanced panel it is the same everywhere, and then its standard deviation is 0. */
        boolean rowed;
        /** A line has set it to 0 where a condition holds, and that can be in all observations. */
        boolean naught;
        /** A line of the do-file may have put a 0 into it: replace x = 0 if missing(x). */
        boolean nought;
        /** gen gap = missing(x) of a loaded x, in these observations: where gap is 0 nowhere, the whole x is empty. */
        String lack;
        Val(Range r){this(r,next.incrementAndGet());}
        private Val(Range r,long born){range=r;this.born=born;}
        Val copy(){Val v=new Val(range,born);v.plain=plain;v.facts=facts;v.ways=ways;v.index=index;v.size=size;v.made=made;v.same=same;v.draws=draws;v.free=free;v.mark=mark;v.every=every;v.far=far;v.drawn=drawn;v.cells=cells;v.few=few;v.place=place;v.col=col;v.root=root;v.over=over;v.hollow=hollow;v.base=base;v.digits=digits;v.textRisk=textRisk;v.typedIn=typedIn;v.dumb=dumb;v.logs=logs;v.loggy=loggy;v.across=across;v.part=part;v.was=was;v.count=count;v.lack=lack;v.tag=tag;v.came=came;v.voided=voided;v.letters=letters;v.rowed=rowed;v.naught=naught;v.nought=nought;v.faint=faint;v.supposed=supposed;v.stood=stood;v.guard=guard;v.turns=turns;v.doubled=doubled;v.doubledAt=doubledAt;v.uniform=uniform;v.less=gaps(less,".",true);v.only=only;v.reasons=reasons;return v;}
        /** New rows can have no value. */
        Val opened(){Val v=copy();v.faint=false;v.range=range.open(Range.OPEN);v.over=0;v.same=Set.of();return v;}
        Val range(Range r){Val v=copy();v.range=r;if(r.miss==Range.NEVER)v.facts=List.of();return v;}
        /** The values alone, for rows that are others now. */
        Val bare(){Val v=new Val(range.own(false),born);v.plain=plain;v.dumb=dumb;v.faint=faint;v.supposed=supposed;v.stood=stood;v.naught=naught;v.nought=nought;v.root=root;v.draws=draws;v.free=free;v.mark=mark;v.far=true;v.base=base;v.came=came;v.voided=voided;v.letters=letters;v.rowed=rowed;v.logs=logs;v.loggy=loggy;return v;}
        Val with(Sample.Column c){Val v=copy();v.col=c;return v;}
        static boolean equal(Sample.Column a,Sample.Column b){return a==null?b==null:b!=null&&a.id==b.id;}
        private static boolean alike(List<Fact> a,List<Fact> b){for(int i=0;i<a.size();i++)if(!a.get(i).same(b.get(i)))return false;return true;}
        boolean bound(){return !facts.isEmpty()||made!=null||!ways.isEmpty()||every!=null;}
        boolean same(Val x){
            if(this==x)return true;
            if(floatFloor!=x.floatFloor||!guard.equals(x.guard))return false;
            if(!reasons.equals(x.reasons)||!less.equals(x.less)||only!=x.only&&(only.size()!=x.only.size()||!alike(only,x.only)))return false;
            if(plain!=x.plain||faint!=x.faint||nought!=x.nought||!Objects.equals(gaps,x.gaps)||logs!=x.logs||loggy!=x.loggy||over!=x.over||hollow!=x.hollow||base!=x.base||!tag.equals(x.tag)||came!=x.came||voided!=x.voided||letters!=x.letters||rowed!=x.rowed||digits!=x.digits||textRisk!=x.textRisk||!Objects.equals(typedIn,x.typedIn)||dumb!=x.dumb||!range.equal(x.range)||facts.size()!=x.facts.size()||made!=x.made||ways!=x.ways&&!(ways.isEmpty()&&x.ways.isEmpty())||!Objects.equals(size,x.size)||!(index==null?x.index==null:index.same(x.index))||!same.equals(x.same)||!draws.equals(x.draws)||!Objects.equals(free,x.free)||far!=x.far||(every==null?x.every!=null:x.every==null||!every.same(x.every))||(mark==null?x.mark!=null:!mark.same(x.mark))||drawn!=x.drawn||!equal(col,x.col))return false;
            for(int i=0;i<facts.size();i++)if(!facts.get(i).same(x.facts.get(i)))return false;
            return true;
        }
    }
    private static final java.util.concurrent.atomic.AtomicLong next=new java.util.concurrent.atomic.AtomicLong();
    Vals vars=new Vals();
    /** Dropped variables. What they said about the observations is still true. */
    Vals ghosts=new Vals();
    /** These were dropped, or maybe not: nobody can read the list of the line that decided it. */
    Set<String> loose=Set.of();
    /** drop if x == . named these themselves, and this was the version of their values. A merge or a file in between changes nothing about that. */
    /** bysort id: egen n = count(sales), and then keep if n == 3: the do-file asks for all three values of sales. Only the data can tell how many rows an id has. */
    Map<String,Long> sieved=Map.of();
    void sieve(Set<String> names){if(names.isEmpty())return;Map<String,Long> all=new HashMap<>(sieved);for(String v:names)all.put(v,stamp(v));sieved=all;}
    boolean sieved(String v){Long at=sieved.get(v);return at!=null&&at==stamp(v);}
    Map<String,Long> dotless=Map.of();
    void dotless(Set<String> names){if(!CARRIED||names.isEmpty())return;Map<String,Long> all=new HashMap<>(dotless);for(String v:names)all.put(v,stamp(v));dotless=all;}
    boolean undotted(String v){Long at=CARRIED?dotless.get(v):null;return at!=null&&at==stamp(v);}
    /** The version of a column in which the script asked about a named code.
     * A new assignment must establish its own evidence. */
    private Map<String,Long> inquiries=Map.of();
    void inquire(String name,String codes){
        Map<String,Long> next=new HashMap<>(inquiries);
        long at=stamp(name);
        for(char c:codes.toCharArray())next.put(name+"."+c,at);
        inquiries=next;
    }
    /** The values that are dates with time, by the version of the values. */
    Set<Long> moments=Set.of();
    void moment(String v){long at=stamp(v);if(moments.contains(at))return;Set<Long> all=new HashSet<>(moments);all.add(at);moments=all;}
    boolean moment(Expression e){return Moments.is(e,v->!moments.isEmpty()&&moments.contains(stamp(v)));}
    /** gen k = wage/1000: only names that were tested themselves, and arithmetic between them. */
    boolean undotted(Expression e,int depth){
        if(e.kind==Kind.NAME)return undotted(e.text);if(e.kind==Kind.NUMBER)return depth>0;
        if(depth>12||e.kind!=Kind.SUM&&e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT&&e.kind!=Kind.NEGATE)return false;
        boolean any=false;for(Expression x:e.parts){if(!undotted(x,depth+1))return false;any|=x.kind!=Kind.NUMBER;}return any;
    }
    /** The names in x != . where this is so, or x == . where it is not: written as such, in a part that decides alone. */
    static void dots(Expression e,boolean truth,Set<String> out,int depth){
        if(depth>12)return;
        if(e.kind==Kind.NOT){dots(e.parts.get(0),!truth,out,depth+1);return;}
        if((e.kind==Kind.AND||e.kind==Kind.OR)&&(e.kind==Kind.AND)==truth){for(Expression x:e.parts)dots(x,truth,out,depth+1);return;}
        // drop if missing(wage, hours) says even more, and so does keep if wage < .
        if(e.kind==Kind.CALL&&!truth&&(e.text.equals("missing")||e.text.equals("mi"))){for(Expression x:e.parts)if(x.kind==Kind.NAME)out.add(x.text);return;}
        if(e.kind!=Kind.COMPARE)return;Expression a=e.parts.get(0),b=e.parts.get(1);boolean less=e.text.equals(truth?"<":">=");
        if(!less&&!e.text.equals(truth?"!=":"=="))return;
        if(!less&&a.kind==Kind.MISSING){Expression x=a;a=b;b=x;}
        if(a.kind==Kind.NAME&&b.kind==Kind.MISSING&&b.text.equals("."))out.add(a.text);
    }
    /** What is known names these, and the data do not have them: ln(income) was made, and keep id lninc left income behind. */
    Set<String> cited(){
        Set<String> out=new HashSet<>();vars.cited(out);ghosts.cited(out);out.addAll(truths.names.keySet());
        out.removeIf(v->v.isEmpty()||v.startsWith("_")||v.startsWith("doai_")||v.indexOf('(')>=0||v.indexOf('#')>=0||v.indexOf('?')>=0||v.indexOf(' ')>=0||vars.containsKey(v)||ghosts.containsKey(v));return out;
    }
    /** The data get variables from a file that nobody can read here. One of them can have the name of a variable that is gone. */
    void strangers(){strangers(v->true);}
    /** The same when the names of the new variables look like this. */
    void strangers(java.util.function.Predicate<String> like){
        if(!lacks.isEmpty()){lacks=new HashSet<>(lacks);lacks.removeIf(like);}
        // Every name was known until now, so one that nobody knows can only come from the file.
        if(closed)source=next.incrementAndGet();
        report=-1;
        listed();Set<String> all=new HashSet<>(ghosts.keySet());all.removeIf(k->k.indexOf('(')>=0);all.addAll(loose);if(closed)all.addAll(cited());for(String v:gone)if(!vars.containsKey(v))all.add(v);closed=false;all.removeIf(like.negate());if(all.isEmpty())return;
        for(String v:all){boolean gone=!vars.containsKey(v)||loose.contains(v);touch(v);if(gone)vars.put(v,new Val(Range.ANY));}
        if(!loose.isEmpty()){loose=new HashSet<>(loose);loose.removeAll(all);}
    }
    /** The same with a file that is known. */
    void brings(Table f){brings(f,v->true);}
    /** The same when the line says which variables it wants. */
    void brings(Table f,java.util.function.Predicate<String> like){
        if(f==null||!f.closed)strangers(like);if(f==null)return;if(!lacks.isEmpty()){lacks=new HashSet<>(lacks);lacks.removeIf(v->f.vars.containsKey(v)&&like.test(v));}
        for(String v:f.vars.keySet())if(!like.test(v))continue;else if(loose.contains(v)){touch(v);vars.put(v,new Val(Range.ANY));}else if(!vars.containsKey(v)&&(closed||ghosts.containsKey(v)||gone.contains(v)))touch(v);
    }
    /** The data have this variable now, as far as anybody can tell. */
    boolean has(String v){return !loose.contains(v)&&(vars.containsKey(v)||!closed&&!ghosts.containsKey(v)&&!gone.contains(v)&&!lacks.contains(v));}
    /** The line can have dropped some of these, too. */
    void loosen(Collection<String> kept){Set<String> all=new HashSet<>(loose);all.addAll(vars.keySet());all.addAll(cited());all.removeAll(kept);loose=all;}
    /** Every variable of the data is known by name. */
    boolean closed;
    /** The data have no variable with this name here, or it holds text. So a test like x > 5 cannot run, and nothing can go wrong in it. */
    Set<String> lacks=Set.of();
    /** Whether join() keeps the ways of both sides. */
    boolean gather,pass;
    /** The data are a report that the do-file wrote itself, and this is how sure it is that every number in it is there. -1: they are not. */
    int report=-1;
    /** The first line of that report: the names of its columns, "" as long as nothing is written, and null when nobody can tell. at is 0 where a new line begins. */
    String head="";int at;
    private static final Pattern SHOWN_AS=Pattern.compile("%-?0?(\\d+)(?:\\.0)?([fg])(c?)");
    /** string(2015, "%9.0fc") is 2,015, and string(12, "%2.0g") is 1.2e+01. No date can be read from that. */
    static boolean garbled(String w,Range r){
        Matcher m=SHOWN_AS.matcher(w);if(!m.matches()||r.empty()||r.hi<0||r.hi>=1e9)return false;
        int size=Integer.parseInt(m.group(1)),digits=Long.toString((long)r.hi).length();boolean g=m.group(2).equals("g");
        return g&&size<Math.max(4,digits+2)||!m.group(3).isEmpty()&&digits>3&&(!g||size>=digits+3);
    }
    /** The first line of the report holds numbers, so its columns are v1, v2 and so on. */
    static final String NO_NAMES;
    static{StringBuilder b=new StringBuilder("v1");for(int k=2;k<=40;k++)b.append(" v").append(k);NO_NAMES=b.toString();}
    /** What two ways through the do-file wrote into one report. */
    static Table report(Table a,Table b){
        if(alike(a,b))return a;Table t=a.copy();t.report=Math.max(a.report,b.report);if(!Objects.equals(a.head,b.head))t.head=NO_NAMES.equals(a.head)&&"".equals(b.head)||NO_NAMES.equals(b.head)&&"".equals(a.head)?NO_NAMES:null;if(a.at!=b.at)t.at=-1;if(a.rowCells!=b.rowCells)t.rowCells=-1;t.hollowed=a.hollowed||b.hollowed;if(a.rowNumbers!=b.rowNumbers)t.rowNumbers=-1;
        t.links=linked(a.links,b.links);for(Map.Entry<String,Integer> e:b.holes.entrySet())t.hole(e.getKey(),e.getValue());return t;
    }
    /** How many cells the unfinished row has before the last one, and how many of them were calculated. -1: nobody can tell. */
    int rowCells,rowNumbers;
    /** Nothing stands in the last cell of the open row, or nothing in one of the ways to this line: if r(N) > 0 file write h (r(mean)). */
    boolean hollowed;
    /** if _rc==0 file write h "," (_b[x]): without it, the row ends before the column of that number. */
    static Table uneven(Table a,Table b,Table both){
        if(a.at>=0||b.at>=0||a.rowCells<0||b.rowCells<0||a.rowNumbers<0||b.rowNumbers<0||a.rowCells==b.rowCells||a.rowCells>b.rowCells!=a.rowNumbers>b.rowNumbers||a.rowNumbers==b.rowNumbers)return both;
        Table t=both.copy();String[] h=t.head==null||t.head.isEmpty()?null:t.head.split(" ");if(h==null)t.report=Range.OPEN;else for(int j=Math.min(a.rowCells,b.rowCells)+1;j<=Math.max(a.rowCells,b.rowCells)&&j<h.length;j++)t.hole(h[j],Range.OPEN);
        return t;
    }
    static boolean alike(Table a,Table b){return a.report==b.report&&a.at==b.at&&a.rowCells==b.rowCells&&a.rowNumbers==b.rowNumbers&&a.hollowed==b.hollowed&&Objects.equals(a.head,b.head)&&a.holes.equals(b.holes)&&Objects.equals(a.links,b.links);}
    /** "m n" with 1: in each row of the report, m is there where n is at least 1. Null before the first row. */
    Map<String,Integer> links;
    /** What holds in the rows of both. */
    static Map<String,Integer> linked(Map<String,Integer> a,Map<String,Integer> b){
        if(a==null||b==null)return a==null?b:a;Map<String,Integer> out=new HashMap<>();for(Map.Entry<String,Integer> e:a.entrySet()){Integer k=b.get(e.getKey());if(k!=null)out.put(e.getKey(),Math.max(k,e.getValue()));}return out;
    }
    /** The columns of the report in which a cell can be empty. */
    Map<String,Integer> holes=Map.of();
    void hole(String v,int level){if(holes.getOrDefault(v,Range.NEVER)<level){holes=new HashMap<>(holes);holes.put(v,level);}}
    void lack(String v){if(val(v)!=null)touch(v);vars.remove(v);ghosts.remove(v);lacks=new HashSet<>(lacks);lacks.add(v);}
    void perhaps(String v){if(!loose.contains(v)){loose=new HashSet<>(loose);loose.add(v);}}
    /** The order in which the variables stand is the order in vars. */
    boolean ordered=true;
    /** The number of observations in each group of these variables. */
    Sizes sizes=new Sizes();
    /** The names in the groups are kept as well, so that a line about another variable does not have to look at every group. */
    static final class Sizes extends HashMap<String,Range> {
        private static final long serialVersionUID=1;
        private transient Set<String> words;
        Sizes(){}
        Sizes(Map<String,Range> x){super(x);}
        @Override public Range put(String k,Range r){if(words!=null)words.addAll(Arrays.asList(k.split(" ")));return super.put(k,r);}
        @Override public void putAll(Map<? extends String,? extends Range> x){for(Map.Entry<? extends String,? extends Range> e:x.entrySet())put(e.getKey(),e.getValue());}
        boolean names(String v){
            if(isEmpty())return false;
            if(words==null){words=new HashSet<>();for(String k:keySet())words.addAll(Arrays.asList(k.split(" ")));}
            return words.contains(v);
        }
        /** No group of this variable is known any longer. */
        void forget(String v){if(names(v)){keySet().removeIf(k->has(k,v));words.remove(v);}}
    }
    List<String> sort=List.of();
    /** The descending sort key and its group, only when missing values sort last. */
    String down="";
    String descendingKey(String group){
        if(down.isEmpty())return null;
        String prefix=order+":"+group+"|";
        return down.startsWith(prefix)?down.substring(prefix.length()):null;
    }
    /** Ascending keys of an explicit sort, including a bysort prefix. */
    List<String> asSorted=List.of();
    void sortedBy(List<String> by){sort(by,true);asSorted=List.copyOf(by);}
    /** gsort id -miss: the order, the ascending keys and then the first descending one. */
    String fell="";
    /** The rows as they are now, and the order in which they stand. */
    String rows,order;
    /** The same rows in a few random copies of the data, or null when they come from a file. */
    Sample.Rows lay;
    /** Every row here was one of these rows before. */
    Trail within;
    /** Rows and the ones that they were taken from. Copies of the data share what they have in common. */
    static final class Trail {
        final String rows;final Trail before;private final int length;
        Trail(String rows,Trail before){this.rows=rows;this.before=before;length=before==null?1:before.length+1;}
        boolean contains(String r){for(Trail t=this;t!=null;t=t.before)if(t.rows.equals(r))return true;return false;}
        /** What two ways have in common, or null. */
        static Trail common(Trail a,Trail b){
            while(a!=b&&a!=null&&b!=null){int n=a.length,m=b.length;if(n>=m)a=a.before;if(m>=n)b=b.before;}
            return a==b?a:null;
        }
    }
    /** Every value of these variables that occurs in these rows occurs here as well. */
    Set<String> covers=Set.of();
    /** The file that the data were loaded from. */
    long source=next.incrementAndGet();
    /** The line that read these data. Codes such as .a belong to a file: those of another one say nothing about this one. -1: any code of the do-file counts. */
    int load=-1;
    /** The file that holds the same data. isid and assert then speak about the file as well, and the next use of it finds that. A copy does not know its file. */
    String ofFile;boolean told;
    /** Every row of this file is still here, whatever has happened to some variables since. The number is that of the file as it was read. */
    String wholeOf;long wholeAt;
    /** For a file: its number, and the same file before a line said more about it. */
    long filedAt;private Table elder;private int learned;
    long number(){if(filedAt==0)filedAt=next.incrementAndGet();return filedAt;}
    /** The file t, of which a line has now said more. */
    Table after(Table t){filedAt=t.number();elder=t;learned=t.learned+1;wholeOf=null;return this;}
    /** What is known of a file on both ways, or null when it was written on one of them. */
    static Table elder(Table a,Table b){
        if(a==null||b==null||a.filedAt==0||a.filedAt!=b.filedAt)return a==b?a:null;
        while(a!=b&&a!=null&&b!=null){if(a.learned>=b.learned)a=a.elder;else b=b.elder;}return a==b?a:null;
    }
    /** The data came from a text file or from Excel, and those cannot hold a code such as .a. */
    boolean simple;
    /** While this number stays, a list such as x* takes in the same variables, apart from those that are known by name. */
    long listing=next.incrementAndGet();
    void listed(){listing=next.incrementAndGet();}
    /** The variable holds what it held in the file. */
    boolean loaded(String v){Val x=vars.get(v);return x!=null&&x.born==Sample.mix(source,Sample.mix(v));}
    /** What a variable holds, also when only its name is known. */
    long stamp(String v){Val x=val(v);return x!=null?x.born:Sample.mix(source,Sample.mix(v));}
    Val unseen(String v){Val x=new Val(usual(v));if(!vars.containsKey(v)){x.born=stamp(v);x.faint=hazy.contains(v);x.base=!closed&&!v.startsWith("_");x.plain|=simple&&!closed;}return x;}
    /** In data that somebody loaded, each observation has its year. That is a convention and no proof, so it only holds until a line can have changed it. */
    static final Set<String> TIMES=Set.of("year");
    /** Data that were put away: the scalars and matrices of that moment, and the number of r(). */
    Map<String,Long> then;long when;
    /** The data came from a file, and no line has brought new observations or values that nobody can follow. */
    boolean dated;
    /** Rows of another file stand below the loaded ones, and nothing else has changed. */
    boolean stacked;
    /** A command such as simulate, or a file that the do-file wrote itself, has made these data, and nobody could read how. */
    boolean ours;
    /** This variable came with the first file or with one that was appended. */
    boolean below(String v){return stacked&&!closed&&!quit(v);}
    /** The variable has left these data, or it was never there. */
    boolean quit(String v){return gone.contains(v)||lacks.contains(v)||loose.contains(v)||ghosts.containsKey(v)&&!vars.containsKey(v);}
        /** collapse with weights has left out the groups without any, and nobody knows how many remain. */
        boolean lean;
        /** keep if village==3 after preserve: a part of the data, and nobody knows whether anything is in it. */
        boolean sliced;
    /** keep if school==4 in a file that nobody has seen: a variable that is missing in some rows can be empty in this part. */
    boolean picked;
    /** clear, and then svmat F: the data have exactly the rows of this matrix. Its number, and the rows at that time. */
    String asMatrix;
        /** What keep and drop have left since preserve, as a condition on the data that restore brings back. */
        Slice slice;
        static final class Slice {
            final String rows,row,now,cond;final Map<String,Long> stamps;
            Slice(String rows,String row,String now,String cond,Map<String,Long> stamps){this.rows=rows;this.row=row;this.now=now;this.cond=cond;this.stamps=stamps;}
        }
    /** reshape wide wage: the names that begin with wage are the years of it. */
    Set<String> broad=Set.of();
    /** gen wage2021 = ... after reshape wide wage: this is not one of the years in the data. */
    void added(String code,boolean first){
        int e=code.indexOf('=');String t=first&&e>0?code.substring(0,e):code;Matcher m=ENDED.matcher(t);
        while(m.find())if(broad.contains(m.group(1))){broad=new HashSet<>(broad);broad.add(m.group());}
    }
    private static final Pattern ENDED=Pattern.compile("\\b([A-Za-z_]\\w*?)\\d+\\b");
    /** What most data are like, and what no line of the do-file proves: a year in every row, no empty key in a lookup file, one row for each wave. Without this, only proofs count. */
    static final boolean HABITS=true,GUESSES=false;
    /** use hh, and merge 1:1 id using clean: hh can have an income of its own, and then merge keeps its missing values. With false, doAI takes the income for the one from clean,
     * unless the do-file shows that hh has one. */
    static final boolean OVERLAP=false;
    /** The mean or the sum of a variable that came with the data is not 0. True for most data, but not for a column of zeros. */
    static final boolean SUMS=true;
    /** replace year = 2016 if missing(year) & id < 3: the do-file itself says that some years are missing, so year no longer counts as complete. */
    static final boolean REPAIRED=true;
    /** Is x == . enough, although a code such as .a in the data gets past it? A do-file that names a code for the variable always counts.
     * 0: enough. 1: enough where the simple rules see it, and not for the longer ways through a do-file.
     * 2: enough after drop if x == ., keep if x != . or assert x != . and in the line itself, as in 1.1.0. For every longer way, such as replace x = 0 if x == . or a flag, the proof must hold for the codes too. 3: never enough. */
    static final int CODES=2;
    /** drop if x == . is enough for x itself, although a code such as .a gets past it: 1.1.0 is silent there as well. With true, this holds after merge,
     * joinby, save and use, too, and for a copy or a product of x. With false, 1.1.0 and this version warn there. It is off: with codes in data
     * whose do-file never names one, that warning is right. */
    static final boolean CARRIED=false;
    /** A survey weight in loaded data is not negative. Nothing proves that, so it is a habit. */
    private static final Pattern WEIGHT=Pattern.compile("(?:(?:p|f|a|i|s|h|hh|ind|indiv|samp|sample|svy|survey|final|fin|pop|prob|base|design|person|pers|household|norm|nat|resp|main|full)_?)?(?:wt|wgt|weight)s?\\d{0,2}|w(?:strict|median|weak)",Pattern.CASE_INSENSITIVE);
    static boolean weight(String v){
        if(!GUESSES||v.indexOf('w')<0&&v.indexOf('W')<0)return false;
        Boolean b=WEIGHTS.get(v);if(b==null){b=WEIGHT.matcher(v).matches();if(WEIGHTS.size()<20000)WEIGHTS.put(v,b);}return b;
    }
    private static final Map<String,Boolean> WEIGHTS=new java.util.concurrent.ConcurrentHashMap<>();
    /** The mean of these in a group is above 0. Nothing proves that either. */
    private static final Set<String> PAY=Set.of("wage","wages","salary","price","income","earnings","hours"),MUCH=Set.of("pop","population","gdp","gdppc","age","hhsize");
    /** Groups with many observations. One person can well have no wage at all, but not everybody in a region. */
    private static final Set<String> AREAS=Set.of("region","sector","industry","country","state","province","district","county","city","year","wave","round","female","male","sex","gender","occupation","race","quintile","decile","strata","stratum","urban","rural","treat","treated","zone");
    /** What the mean or the total is made of, for a variable of the file that has no groups with nothing but 0. */
    Range above(Range x,String v,boolean mean,List<String> by){
        if(!GUESSES||x.empty()||x.hi<=0||x.lo>0||x.positive()||!mean&&x.miss!=Range.NEVER||!filed(v))return x;String w=v.toLowerCase(Locale.ROOT);
        if(!MUCH.contains(w)){if(!(weight(v)&&x.lo==0||PAY.contains(w)))return x;for(String b:by)if(!AREAS.contains(b.toLowerCase(Locale.ROOT)))return x;}
        return x.from(0,true).nil(Range.VOID);
    }
    private boolean weighs(String v){return dated&&!closed&&weight(v)&&!quit(v);}
    /** A household has somebody in it, and no price index is 0. Nothing proves that. */
    private static final Set<String> FULL=Set.of("hhsize","hh_size","hhsz","hh_sz","famsize","fam_size","familysize","cpi","ppp","deflator","exrate","xrate","exchange_rate","pop","population","gdp","gdppc");
    private boolean filled(String v){return GUESSES&&dated&&!closed&&FULL.contains(v.toLowerCase(Locale.ROOT))&&!quit(v);}
    /** What a variable of the file mostly holds. */
    private Range usual(String v){return report>=0&&!closed?Range.ANY.miss(Math.max(report,Range.VOID)):timely(v)?Range.ANY.miss(Range.VOID):weighs(v)?Range.of(0,Range.INF).miss(Range.OPEN):filled(v)?Range.ANY.filled(true).nil(Range.VOID):Range.ANY;}
    /** The logarithm of such a variable, as it was in the file. */
    private boolean full(String v){return GUESSES&&FULL.contains(v.toLowerCase(Locale.ROOT))&&filed(v);}
    private static final java.util.regex.Pattern IDS=java.util.regex.Pattern.compile("(?i)\\w*(?:id|code|num|nr|no|key|index|psu|cluster|wave|round|year)\\d*");
    /** The variable is as it was in the file. */
    boolean filed(String v){Val x=val(v);return x==null?dated&&!closed&&!quit(v):x.born==Sample.mix(source,Sample.mix(v))&&!x.range.empty();}
    boolean timely(String v){return HABITS&&dated&&!closed&&TIMES.contains(v)&&!quit(v);}
    /** The condition holds in one row of each of these groups, or in none: pick after egen pick = tag(id), and _n == 1 after by id. */
    boolean single(Atom a,List<String> by,String made){
        if(a==null||!a.truth||by.isEmpty())return false;Expression e=a.e;String row=a.row==null||a.row.isEmpty()?made:a.row;
        if(e.kind==Kind.COMPARE&&e.text.equals("==")&&e.parts.get(0).kind==Kind.NAME&&e.parts.get(1).kind==Kind.NUMBER&&number(e.parts.get(1).text)==1)e=e.parts.get(0);
        if(e.kind==Kind.NAME&&!e.text.startsWith("_")){
            Val x=val(e.text);if(x==null)return false;
            if(!x.tag.isEmpty()){String[] p=x.tag.split("\\|");Set<String> all=new HashSet<>();for(String k:by)all.add(""+stamp(k));boolean fine=p[0].equals(rows);for(int k=1;k<p.length;k++)fine&=all.contains(p[k]);return fine;}
            if(x.made==null||x.made.value==null||x.made.given!=null)return false;e=x.made.value;row=x.made.row;
        }
        if(e.kind!=Kind.COMPARE||!e.text.equals("==")||row==null||!current(row))return false;String l=e.parts.get(0).text,r=e.parts.get(1).text;
        if(!l.equals("_n")||!(e.parts.get(1).kind==Kind.NUMBER||e.parts.get(1).kind==Kind.NAME&&r.equals("_N")))return false;
        List<String> keys=new ArrayList<>(Arrays.asList(keys(row).split(" ")));keys.remove("");return !keys.isEmpty()&&by.containsAll(keys);
    }
    private String cover(List<String> keys,String rows){StringBuilder b=new StringBuilder(rows);TreeSet<Long> s=new TreeSet<>();for(String k:keys)s.add(stamp(k));for(long x:s)b.append('|').append(x);return b.toString();}
    /** The rows that are left still have every value of these variables. */
    /** After fillin a b, or contract a b, zero, there is a row for each a with each b. */
    private String crossed;
    void crossed(List<String> keys){crossed=cover(keys,rows);}
    /** Some rows say 0 because fillin, tsfill or contract with zero made them. These names have been held at a value since. In one region and one sector, all that is left can be such a 0. */
    Set<String> fixedOn;
    /** replace x = 0 if _merge==1: the rows without a match say 0. */
    boolean zeroed;
    /** Holes have become 0 somewhere. Only some of the years are left, or the first row of each household. A question that nobody asked in that year is then 0 in every row. */
    boolean gapZero,waved;
    /** These came with a merge since then, so they are for all the rows that are left. */
    Set<String> brought=Set.of();
    void brings(Collection<String> names){if(!picked&&!waved||names.isEmpty())return;brought=new HashSet<>(brought);brought.addAll(names);}
    /** Some rows go, and all that is left can be 0 in what used to be a hole. */
    void emptied(){brought=Set.of();if(gapZero)for(String x:new ArrayList<>(vars.keySet()))if(vars.get(x).came){Val y=vars.get(x).copy();y.came=y.base=false;y.voided=true;vars.put(x,y);}}
    /** The names that were here before the last merge. After keep(1), which leaves only rows without a match, any other name can be empty. */
    Set<String> hosts,unmet;
    private static Set<String> shared(Set<String> a,Set<String> b){if(a==null||b==null||a.equals(b))return a==null?b:a;Set<String> c=new HashSet<>(a);c.retainAll(b);return c;}
    void fixed(String name){if(fixedOn!=null&&!fixedOn.contains(name)){fixedOn=new HashSet<>(fixedOn);fixedOn.add(name);}}
    boolean isCrossed(List<String> keys){return crossed!=null&&crossed.equals(cover(keys,rows));}
    void covered(List<String> keys,String rows){if(rows==null)return;covers=new HashSet<>(covers);covers.add(cover(keys,rows));}
    /** These rows are the ones of holeFrom without those in which one of holeOf is missing. */
    private String holeAt,holeFrom;private Set<String> holeOf=Set.of();
    /** drop if missing(hh), then collapse, by(hh year): every group with a household is in the new data. */
    void coveredBut(List<String> keys,Table from){
        if(from.holeAt==null||!from.holeAt.equals(from.rows)||!keys.containsAll(from.holeOf))return;covers=new HashSet<>(covers);covers.add(cover(keys,from.holeFrom)+"?");
    }
    /** The same as covers, but only where none of these variables is missing. */
    boolean coversBut(List<String> keys,Table x){
        if(keys.isEmpty()||covers.isEmpty())return false;for(String k:keys)if(!vars.containsKey(k)&&closed||!x.vars.containsKey(k)&&x.closed||stamp(k)!=x.stamp(k))return false;
        for(Trail t=x.within;t!=null;t=t.before)if(covers.contains(cover(keys,t.rows)+"?"))return true;return false;
    }
    /** What goes with this condition are rows in which one of these is missing, and no others. */
    private static boolean onlyHoles(Expression e,boolean stays,Set<String> out){
        switch(e.kind){
            case NOT:return onlyHoles(e.parts.get(0),!stays,out);
            case AND:if(!stays)return false;for(Expression x:e.parts)if(!onlyHoles(x,true,out))return false;return true;
            case OR:if(stays)return false;for(Expression x:e.parts)if(!onlyHoles(x,false,out))return false;return true;
            case CALL:if(stays||!e.text.equals("missing")&&!e.text.equals("mi"))return false;for(Expression x:e.parts){if(x.kind!=Kind.NAME)return false;out.add(x.text);}return true;
            case COMPARE:{Expression a=e.parts.get(0),b=e.parts.get(1);if(a.kind!=Kind.NAME||b.kind!=Kind.MISSING||!b.text.equals(".")||!Set.of(stays?"<":">=",stays?"!=":"==").contains(e.text))return false;out.add(a.text);return true;}
            default:return false;
        }
    }
    /** Where the variable was made with this name, it now says so with another expression. */
    void swap(String name,Expression by){
        for(Vals all:List.of(vars,ghosts))for(String v:all.mention(name,z->mentions(z,name))){
            Val y=all.get(v).copy();y.facts=swapped(y.facts,name,by);y.only=swapped(y.only,name,by);
            List<Way> w=new ArrayList<>();for(Way z:y.ways)w.add(new Way(z.value,swapped1(z.all,name,by)));y.ways=w;
            if(y.made!=null&&y.made.names.contains(name)){Made m=y.made;y.made=new Made(m.value==null?null:m.value.swap(name,by),m.given==null?null:swapped1(List.of(m.given),name,by).get(0),m.row);y.made.rounds=m.rounds;y.made.ceiling=m.ceiling;}
            all.put(v,y);
        }
    }
    private static List<Fact> swapped(List<Fact> l,String name,Expression by){List<Fact> out=new ArrayList<>();for(Fact f:l)out.add(f.names(name)?new Fact(swapped1(f.all,name,by),f.level):f);return out;}
    private static List<Atom> swapped1(List<Atom> l,String name,Expression by){List<Atom> out=new ArrayList<>();for(Atom a:l)out.add(a.names.contains(name)?new Atom(a.e.swap(name,by),a.truth,a.row):a);return out;}
    /** Each value of these variables in the other data occurs here as well. */
    boolean covers(List<String> keys,Table x){
        if(keys.isEmpty())return false;boolean same=true;for(String k:keys)same&=(vars.containsKey(k)||!closed)&&(x.vars.containsKey(k)||!x.closed)&&stamp(k)==x.stamp(k);
        if(same){if(x.within.contains(rows))return true;if(!covers.isEmpty())for(Trail t=x.within;t!=null;t=t.before)if(covers.contains(cover(keys,t.rows)))return true;}
        // These rows are the ones in which the variable was made, or they still have all its values. Whatever became of the others, they can only hold some of these.
        if(same&&keys.size()==1){Val y=x.vars.get(keys.get(0));if(y!=null&&y.range.miss==Range.NEVER){String r=y.root!=null?y.root:x.rows;if(r.equals(rows)||covers.contains(cover(keys,r)))return true;}}
        List<double[]> a=new ArrayList<>(),b=new ArrayList<>();for(String k:keys){double[] p=cells(k),q=x.cells(k);if(p==null||q==null)return false;a.add(p);b.add(q);}
        if(!spend(4*(a.get(0).length+b.get(0).length)))return false;
        Set<List<Double>> have=new HashSet<>();for(int i=0;i<a.get(0).length;i++)have.add(values(a,i));for(int i=0;i<b.get(0).length;i++)if(!have.contains(values(b,i)))return false;
        return true;
    }
    private static List<Double> values(List<double[]> c,int i){Double[] v=new Double[c.size()];for(int k=0;k<v.length;k++)v[k]=c.get(k)[i];return Arrays.asList(v);}
    Range n=Range.of(0,Range.INF).wholes();
    /** xtset id t */
    String unit="",time="";
    /** A command ran here that nobody can read, such as one written by a user. What the lines above it said about a variable may still hold. */
    boolean adrift;
    /** Nobody has said anything about this variable since such a command. */
    boolean vague(String v){Val x=val(v);return x==null?adrift:x.vague;}
    /** The weight that svyset names, and "" where it names none. While this is null, nobody knows. */
    String weigh;
    /** The variables without missing values in the estimation sample. */
    Set<String> sample=Set.of();
    /** What holds in every observation: the place it had in its group, and conditions. */
    Map<String,Range> held=new HashMap<>();
    Truths truths=Truths.NONE;
    Table(){fresh();}
    Table copy(){
        Table t=new Table();t.srcs=srcs;t.vars=vars.copy();t.links=links;t.asMatrix=asMatrix;t.ghosts=ghosts.copy();t.loose=loose;t.dotless=dotless;t.sieved=sieved;t.moments=moments;t.closed=closed;t.ordered=ordered;t.sizes=new Sizes(sizes);t.sort=sort;t.rows=rows;t.order=order;t.counted=counted;t.n=n;t.unit=unit;t.time=time;t.weigh=weigh;t.adrift=adrift;t.hazy=hazy;t.sample=sample;t.held=new HashMap<>(held);t.truths=truths;t.some=some;t.front=front;t.placed=placed;t.then=then;t.when=when;t.together=together;t.lay=lay;t.within=within;t.covers=covers;t.source=source;t.gone=gone;t.lacks=lacks;t.shape=shape;t.down=down;t.asSorted=asSorted;t.fell=fell;t.listing=listing;t.dated=dated;t.stacked=stacked;t.ours=ours;t.crossed=crossed;t.fixedOn=fixedOn;t.zeroed=zeroed;t.gapZero=gapZero;t.waved=waved;t.brought=brought;t.hosts=hosts;t.unmet=unmet;t.clocks=clocks;t.kept=kept;t.broad=broad;t.sliced=sliced;t.picked=picked;t.lean=lean;t.slice=slice;t.ends=ends;t.load=load;t.simple=simple;t.wholeOf=wholeOf;t.wholeAt=wholeAt;t.holeAt=holeAt;t.holeFrom=holeFrom;t.holeOf=holeOf;t.report=report;t.head=head;t.at=at;t.rowCells=rowCells;t.rowNumbers=rowNumbers;t.hollowed=hollowed;t.holes=holes;
        t.inquiries=inquiries;
        return t;
    }
    static Table empty(){Table t=new Table();t.closed=true;t.n=Range.at(0);return t;}
    /** From here on, each variable says itself in which rows its values were made. */
    Table rooted(){rooted(vars);rooted(ghosts);return this;}
    private void rooted(Vals vars){for(String v:vars.mention(Vals.FRESH,x->x.root==null))vars.get(v).root=rows;vars.keep(Vals.FRESH,List.of());}
    /** Since these observations were counted, only whole groups of these variables have left the data. */
    private Map<String,Set<String>> kept=Map.of();
    private static String state(String row){int a=row.indexOf('|')+1,b=row.indexOf('.',a);return b<0?row.substring(a):row.substring(a,b);}
    /** The other observations of the group that this row was counted in are still here. */
    boolean intact(String row,String keys){String s=state(row);if(s.equals(rows))return true;Set<String> k=kept.get(s);return k!=null&&k.contains(keys);}
    void fresh(){if(rows!=null)rooted();kept=Map.of();counted=Map.of();some=Map.of();rows="r"+next.incrementAndGet();order=rows+"."+next.incrementAndGet();lay=null;within=new Trail(rows,null);covers=Set.of();}
    /** Some of the old rows stand here now, or copies of them. */
    void from(Trail old){within=new Trail(rows,old);}
    /** The rows of the drawn copies went the same way. Old variables are found again through them, new ones come from the file. */
    void drawn(Sample.Rows r,Map<String,Val> old,Table f){
        lay=r;if(r==null)return;
        for(Map.Entry<String,Val> e:vars.entrySet()){
            Val x=e.getValue(),o=old.get(e.getKey()),b=f==null?null:f.vars.get(e.getKey());Sample.Column c=b!=null?r.sample().joined(r,o==null?null:o.col,b.col,f.lay):o!=null?o.col:null;
            if(b!=null&&(b.col==null||o!=null&&o.col==null))c=null;
            if(x.col!=c)e.setValue(x.with(c));
        }
    }
    Sample.Column col(String v){
        Val x=val(v);if(x==null)return null;if(x.col!=null||lay==null)return x.col;
        double[] c=cells(v);return c==null?null:(x.col=lay.sample().fixed(lay,c));
    }
    List<Sample.Column> cols(Collection<String> v){List<Sample.Column> c=new ArrayList<>();for(String x:v)c.add(col(x));return c;}
    List<Sample.Column> cols(String keys){return keys.isEmpty()?List.of():cols(List.of(keys.split(" ")));}
    /** id|z: each id has an observation in which z lies in this range. |z: the data have one. */
    Map<String,Range> some=Map.of();
    /** The observations of an example file of Stata, where the lowest and the highest number of each variable are known. */
    String ends;
    Range some(String group,String v){return some.get(group+"|"+v);}
    /** The variables that the last order has put in front, and the line with it. */
    List<String> front=List.of();int placed;
    /** The time that orders the observations of a group, for each order that somebody used. */
    private Map<String,String> clocks=new HashMap<>();
    void some(String group,String v,Range r){some=new HashMap<>(some);some.put(group+"|"+v,r);}
    /** Of these variables, at least one is there in every observation. */
    Set<Set<String>> together=Set.of();
    boolean together(Collection<String> n){for(Set<String> s:together)if(n.containsAll(s))return true;return false;}
    void shuffled(){counted=Map.of();order=rows+"."+next.incrementAndGet();lay=null;asSorted=List.of();down=fell="";}
    /** Sorting by id and t can leave each id in an order that was counted before. */
    Map<String,String> counted=Map.of();
    String row(List<String> by){return row(String.join(" ",by));}
    String row(String by){return by+"|"+counted.getOrDefault(by,order);}

    // ---- small data whose numbers can be worked out row by row ----
    private static final ThreadLocal<int[]> WORK=ThreadLocal.withInitial(()->new int[]{0,0,0,Integer.MAX_VALUE,Integer.MAX_VALUE});
    /** An ordinary do-file makes fewer than 20 assumptions a line, and a hard one of 20 lines makes 10,000. One that needs more than this would keep the editor waiting, so the simpler rules answer for it. */
    static void rested(int lines){int[] w=WORK.get();w[0]=0;w[1]=0;w[2]=0;w[3]=200000+(int)Math.min(20L*lines,1000000000L);w[4]=100000+(int)Math.min(15L*lines,1000000000L);}
    /** Work that grows with the number of variables or scalars, as much as so many assumptions. */
    static void charge(int k){int[] w=WORK.get();if(w[2]<=w[3])w[2]+=k;}
    static int assumed(){return WORK.get()[2];}
    /** The work so far, for when the same do-file is read further. */
    static int[] kept(){return WORK.get().clone();}
    static void back(int[] w){System.arraycopy(w,0,WORK.get(),0,w.length);}
    static boolean overdone(){int[] w=WORK.get();return w[2]>w[3];}
    private static boolean onward(){int[] w=WORK.get();return ++w[2]<=w[3];}
    /** How many questions this do-file has led to so far. It depends on the text alone, never on the clock, so the same text always gets the same answers. */
    static int asked(){return WORK.get()[1];}

    private static boolean spend(int k){int[] w=WORK.get();if(w[0]>8000000)return false;w[0]+=k;return true;}
    private boolean small(){return n.point()&&n.lo>=1&&n.lo<=10000;}
    double[] cells(String v){Val x=val(v);return x==null||x.cells==null||!order.equals(x.place)||!small()||x.cells.length!=(int)n.lo?null:x.cells;}
    /** The variable holds exactly these numbers. */
    void exactly(Val x,double[] c){
        double lo=Range.INF,hi=-Range.INF;boolean whole=true,zero=false;for(double y:c){lo=Math.min(lo,y);hi=Math.max(hi,y);whole&=y==Math.rint(y);zero|=y==0;}
        Range r=Range.of(lo,hi);if(whole)r=r.wholes();if(!zero)r=r.filled(true);
        if(r.whole&&r.count()<=Math.min(400,c.length)){int[] k=new int[(int)r.count()];for(double y:c)k[(int)(y-r.lo)]++;int least=c.length;for(int y:k)least=Math.min(least,y);r=r.share(least/(double)c.length);x.drawn=c.length;}
        x.range=r;x.facts=List.of();x.cells=c;x.place=order;
    }
    /** The number of the group that each observation belongs to, or null. */
    int[] groups(String keys){
        if(!small())return null;int size=(int)n.lo;int[] g=new int[size];if(keys.isEmpty())return g;
        for(String k:keys.split(" ")){
            double[] c=cells(k);if(c==null||!spend(size))return null;
            Map<Double,Integer> one=new HashMap<>();int[] a=new int[size];for(int i=0;i<size;i++){Integer q=one.get(c[i]);if(q==null)one.put(c[i],q=one.size());a[i]=q;}
            Map<Long,Integer> two=new HashMap<>();for(int i=0;i<size;i++){long q=g[i]*(long)one.size()+a[i];Integer z=two.get(q);if(z==null)two.put(q,z=two.size());g[i]=z;}
        }
        return g;
    }
    static int[] occurs(int[] g){int most=0;for(int x:g)most=Math.max(most,x);int[] c=new int[most+1];for(int x:g)c[x]++;return c;}
    /** The number of observations with the same values of these variables, or null. */
    Range count(String by){
        if(by.isEmpty())return n;Range r=sizes.get(by);if(r!=null&&r.point())return r;
        int[] g=groups(by);if(g==null)return r;
        int lo=Integer.MAX_VALUE,hi=0;for(int x:occurs(g)){lo=Math.min(lo,x);hi=Math.max(hi,x);}
        r=Range.of(lo,hi).wholes();sizes.put(by,r);return r;
    }
    /** No value of x is there twice in a group, wherever x has a value. */
    boolean once(List<String> by,String x){
        if(by.size()==1&&unit.equals(by.get(0))&&time.equals(x))return true;
        for(Map.Entry<String,Range> e:sizes.entrySet())if(e.getValue().hi==1&&!e.getKey().isEmpty()){List<String> k=List.of(e.getKey().split(" "));if(k.contains(x)&&k.stream().allMatch(z->z.equals(x)||by.contains(z)))return true;}
        return false;
    }
    void counts(){for(String v:counted())count(v);}
    /** The variables whose numbers are known row by row, or were. */
    private List<String> counted(){return vars.mention(Vals.CELLS,x->x.cells!=null);}
    /** The last of these variables counts the observations of the groups that the others make. */
    void indexed(List<String> by){
        if(by.isEmpty())return;String last=by.get(by.size()-1),g=String.join(" ",by.subList(0,by.size()-1)),row=row(g);Val x=vars.get(last);double[] t=x==null?null:cells(last);
        if(t==null||x.index!=null&&x.index.row.equals(row))return;
        int[] c=groups(g);if(c==null)return;double a=Double.NaN,b=Double.NaN;
        for(int i=0;i<t.length;i++){
            if(i==0||c[i]!=c[i-1]){if(Double.isNaN(a))a=t[i];else if(a!=t[i])return;}
            else{double z=t[i]-t[i-1];if(Double.isNaN(b))b=z;else if(b!=z)return;}
        }
        if(Double.isNaN(b)||b==0)return;
        Val y=x.copy();y.index=new Index(a-b,b,row);vars.put(last,y);sizes.put(g.isEmpty()?last:g+" "+last,Range.at(1));
    }
    /** The numbers of all variables that are known row by row. */
    Map<String,double[]> held(){Map<String,double[]> m=new LinkedHashMap<>();for(String v:counted()){double[] c=cells(v);if(c!=null)m.put(v,c);}return m;}
    /** The rows in the order that these variables give, or null. */
    private Integer[] arranged(List<double[]> c){
        int size=(int)n.lo;if(!spend(size*4))return null;Integer[] p=new Integer[size];for(int i=0;i<size;i++)p[i]=i;
        Arrays.sort(p,(i,j)->{for(double[] x:c){int k=Double.compare(x[i],x[j]);if(k!=0)return k;}return 0;});return p;
    }
    private static boolean tied(List<double[]> c,int i,int j){for(double[] x:c)if(x[i]!=x[j])return false;return true;}
    /** The rows change places. Where two rows are alike in these variables, nobody knows which one comes first. */
    private void moved(Integer[] p,List<double[]> by,Map<String,double[]> old){
        if(p==null)return;
        for(Map.Entry<String,double[]> e:old.entrySet()){
            double[] a=e.getValue(),c=new double[p.length];boolean fine=spend(p.length);
            for(int i=0;i<p.length&&fine;i++){c[i]=a[p[i]];fine=i==0||c[i]==c[i-1]||!tied(by,p[i],p[i-1]);}
            if(fine){Val y=vars.get(e.getKey()).copy();y.cells=c;y.place=order;vars.put(e.getKey(),y);}
        }
    }
    /** An order of the same rows that nobody has counted yet. */
    String another(){return rows+"."+next.incrementAndGet();}
    static String keys(String row){return row.substring(0,row.indexOf('|'));}
    
    boolean current(String row){return row.startsWith(rows+".",row.indexOf('|')+1);}
    /** The number of observations in a group that is counted in this way. */
    Range size(String row){
        if(row.startsWith("lag:")||!current(row))return Range.ROW;
        String by=keys(row);if(by.isEmpty())return n.from(1,false);
        Range r=count(by);if(r!=null&&(r.lo>1||r.point()))return r;
        if(lay!=null){double k=lay.sample().size(lay,cols(by));if(k>1)return Range.of(k,Math.max(k,r!=null?r.hi:n.hi)).wholes();}
        // 1,000 draws of one of 10 numbers: about 100 for each, and never fewer than 40.
        double share=1,drawn=n.lo;
        for(String v:by.split(" ")){Val x=vars.get(v);if(x==null||x.range.share<=0||!x.range.whole)return r!=null?r:Range.of(1,Math.max(1,n.hi)).wholes();share*=x.range.share;drawn=Math.min(drawn,x.drawn);}
        double mean=drawn*share,low=mean-6*Math.sqrt(mean);
        return Range.of(Math.max(1,Math.floor(low)),r!=null?r.hi:Math.max(1,n.hi)).wholes();
    }
    /** The variable gets new values. Nothing that names it holds any longer. */
    void touch(String v){
        Val old=val(v);unbind(vars,v,old);unbind(ghosts,v,old);ghosts.remove(v);
        if(!fell.isEmpty()&&(sort.contains(v)||fell.endsWith("|"+v)))down=fell="";
        if(sort.contains(v))sort=sort.subList(0,sort.indexOf(v));
        if(unit.equals(v)||time.equals(v))unit=time="";
        sizes.forget(v);
        truths=truths.without(v);
        if(!clocks.isEmpty()){Map<String,String> c=new HashMap<>(clocks);if(c.entrySet().removeIf(e->e.getValue().equals(v)||has(keys(e.getKey()),v)))clocks=c;}
        if(!some.isEmpty()){some=new HashMap<>(some);some.keySet().removeIf(k->has(k.replace('|',' ').strip(),v));}
        // The groups are others now, so what was said about their size is over.
        if(!held.isEmpty())held.keySet().removeIf(k->{int a=k.indexOf('@'),b=k.indexOf('|');return k.equals(v)||a>0&&(k.substring(0,a).equals(v)||b>a&&has(k.substring(a+1,b),v));});
        if(!counted.isEmpty()&&counted.keySet().stream().anyMatch(k->has(k,v))){counted=new HashMap<>(counted);counted.keySet().removeIf(k->has(k,v));}
        if(!kept.isEmpty()){Map<String,Set<String>> k=new HashMap<>();for(Map.Entry<String,Set<String>> e:kept.entrySet()){Set<String> l=new HashSet<>(e.getValue());l.removeIf(x->has(x,v));if(!l.isEmpty())k.put(e.getKey(),l);}kept=k;}
        if(!together.isEmpty()){together=new HashSet<>(together);together.removeIf(s->s.contains(v));}
        if(sample.contains(v)){sample=new HashSet<>(sample);sample.remove(v);}
    }
    private static boolean mentions(Val x,String v){
        if(x.made!=null&&x.made.names.contains(v)||x.every!=null&&x.every.names.contains(v)||x.index!=null&&has(keys(x.index.row),v)||x.size!=null&&has(keys(x.size),v))return true;
        for(Fact f:x.facts)if(f.names(v))return true;
        for(Fact f:x.only)if(f.names(v))return true;
        for(Way w:x.ways)for(Atom a:w.all)if(a.names.contains(v))return true;
        for(String k:x.same)if(has(k,v))return true;
        return false;
    }
    /** The variable is there only where this holds. A variable that was filled from it still knows that after its name is used again. */
    private static List<Atom> instead(Val x,String v){
        if(x==null||x.made==null&&x.ways.isEmpty())return List.of();List<Atom> out=new ArrayList<>(),every=null;if(x.made!=null&&x.made.given!=null)parts(x.made.given,out);
        // egen t = rank(wage) if region==3: every way to a number says that wage is there.
        for(Way w:x.ways)if(!w.value.empty()){if(every==null)every=new ArrayList<>(w.all);else every.removeIf(a->w.all.stream().noneMatch(a::same));}
        if(every!=null)for(Atom a:every){List<Atom> l=new ArrayList<>();parts(a,l);for(Atom b:l)if(out.size()<5&&out.stream().noneMatch(b::same))out.add(b);}
        if(x.made==null){out.removeIf(a->a.names.contains(v));return out;}
        if(x.made.value!=null&&x.made.value.kind==Kind.NAME)out.add(new Atom(Expression.all("missing("+x.made.value.text+")"),false,x.made.row));
        else if(x.made.value!=null){List<String> l=new ArrayList<>();Values.spread(x.made.value,l,0);for(String k:l)if(out.size()<5)out.add(new Atom(Expression.all("missing("+k+")"),false,x.made.row));}
        out.removeIf(a->a.names.contains(v));return out;
    }
    /** The condition says that v is there: !missing(v), or v < . */
    private static boolean is(Atom a,String v){
        Expression e=a.e;if(e.parts.isEmpty()||e.parts.get(0).kind!=Kind.NAME||!e.parts.get(0).text.equals(v))return false;
        return !a.truth&&e.kind==Kind.CALL&&e.text.equals("missing")&&e.parts.size()==1||e.kind==Kind.COMPARE&&e.parts.size()==2&&e.parts.get(1).kind==Kind.MISSING&&e.parts.get(1).text.equals(".")&&e.text.equals(a.truth?"<":">=");
    }
    /** a & b holds where both do. */
    static void parts(Atom a,List<Atom> out){
        if(a.e.kind==Kind.NOT)parts(new Atom(a.e.parts.get(0),!a.truth,a.row),out);
        else if(a.e.kind==(a.truth?Kind.AND:Kind.OR))for(Expression x:a.e.parts)parts(new Atom(x,a.truth,a.row),out);
        else if(out.size()<5)out.add(a);
    }
    /** It is there if a and c, and also if a and not c: then it is there if a, whatever becomes of c. */
    private static List<Fact> resolved(List<Fact> l,String v){
        List<Fact> out=new ArrayList<>();
        for(Fact p:l){
            Atom c=only(p,v);if(c==null||c.truth)continue;
            for(Fact q:l){
                Atom o=only(q,v);if(o==null||!o.truth||out.size()>3||!o.key().substring(1).equals(c.key().substring(1)))continue;
                Map<String,Atom> all=new LinkedHashMap<>();for(Atom a:p.all)if(a!=c)all.put(a.key(),a);for(Atom a:q.all)if(a!=o)all.put(a.key(),a);
                if(!all.isEmpty())out.add(new Fact(new ArrayList<>(all.values()),Math.max(p.level,q.level)));
            }
        }
        return out;
    }
    /** The one condition that names v, or null. */
    private static Atom only(Fact f,String v){Atom c=null;for(Atom a:f.all)if(a.names.contains(v)){if(c!=null)return null;c=a;}return c;}
    private static void unbind(Vals vars,String v,Val old){
        for(String name:vars.mention(v,z->mentions(z,v))){
            Val x=vars.get(name);boolean list=false;for(String k:x.same)list|=has(k,v);
            Val y=x.copy();boolean changed=false;
            for(Fact q:x.facts)if(q.names(v)){y.facts=new ArrayList<>(x.facts);y.facts.removeIf(f->f.names(v));y.facts.addAll(resolved(x.facts,v));changed=true;break;}
            if(x.made!=null&&x.made.names.contains(v)){
                y.made=null;changed=true;
                // Changing the source breaks a copy's link, but does not change its own missing values.
                if(x.made.given==null&&x.made.value!=null&&x.made.value.kind==Kind.NAME&&x.made.value.text.equals(v)){
                    y.gaps=x.gaps;y.less=x.less;
                }
                if(x.ways.isEmpty()&&x.made.value!=null&&x.made.value.kind==Kind.NAME&&x.made.value.text.equals(v)&&(x.made.given==null||!x.made.given.names.contains(v))){
                    List<Atom> all=new ArrayList<>(instead(old,v));all.removeIf(a->a.names.contains(name));
                    if(!all.isEmpty()){if(x.made.given!=null)all.add(0,x.made.given);y.ways=List.of(new Way(x.range,all),new Way(Range.NONE,List.of()));}
                }
                // gen top = x > r(p99) if !missing(x) and gen z = (x-r(mean))/r(sd): they are there only where x is, whatever r() says by now.
                else if(x.ways.isEmpty()){
                    List<Atom> all=new ArrayList<>();if(x.made.given!=null)all.add(x.made.given);
                    if(x.made.value!=null){List<String> l=new ArrayList<>();Values.spread(x.made.value,l,0);for(String k:l)if(all.size()<5&&!k.equals(v)&&!k.equals(name))all.add(new Atom(Expression.all("missing("+k+")"),false,x.made.row));}
                    all=without(without(all,v),name);
                    if(!all.isEmpty())y.ways=List.of(new Way(x.range,all),new Way(Range.NONE,List.of()));
                }
            }
            for(Fact q:x.only)if(q.names(v)){y.only=List.of();changed=true;break;}
            if(x.every!=null&&x.every.names.contains(v)){y.every=null;changed=true;}
            boolean way=false;for(Way w:x.ways)for(Atom a:w.all)way|=a.names.contains(v);
            if(way){y.ways=new ArrayList<>();for(Way w:x.ways){
                List<Atom> all=new ArrayList<>(w.all);boolean there=all.removeIf(a->is(a,v));all=without(all,v);
                if(there)for(Atom a:instead(old,v))if(!a.names.contains(name)&&all.stream().noneMatch(a::same))all.add(a);y.ways.add(new Way(w.value,all));
            }changed=true;}
            if(list){y.same=new HashSet<>(x.same);y.same.removeIf(k->has(k,v));changed=true;}
            // by id: gen k = _n counts within the old groups.
            if(x.index!=null&&has(keys(x.index.row),v)){y.index=null;changed=true;}
            if(x.size!=null&&has(keys(x.size),v)){y.size=null;changed=true;}
            if(changed)vars.put(name,y);
        }
    }
    /** The pass of a loop with this number is over. What the ways to a value say about anything else stays. */
    void apart(String number){
        for(String v:vars.mention(number,x->mentions(x,number))){
            boolean way=false;for(Way w:vars.get(v).ways)for(Atom a:w.all)way|=a.names.contains(number);if(!way)continue;
            Val y=vars.get(v).copy();List<Way> l=new ArrayList<>();for(Way w:y.ways)l.add(new Way(w.value,without(w.all,number)));y.ways=Values.thin(l);vars.put(v,y);
        }
    }
    /** The ways to a value are the same as before this pass, so nothing about them has changed. */
    void settle(Table old){
        for(String v:vars.changed(old.vars)){Val a=vars.get(v),b=old.vars.get(v);if(a==null||b==null||a.ways==b.ways||a.ways.isEmpty()||a.ways.size()!=b.ways.size())continue;
            boolean same=true;for(Way p:a.ways){boolean one=false;for(Way q:b.ways)one|=p.value.equal(q.value)&&p.all.size()==q.all.size()&&p.all.stream().allMatch(e->q.all.stream().anyMatch(e::same));same&=one;}if(!same)continue;a=a.copy();a.ways=b.ways;vars.put(v,a);}
    }
    /** What is left of these when v is no longer known: of region==3 & price<. it is price<. that stays. */
    private static List<Atom> without(List<Atom> all,String v){
        List<Atom> out=new ArrayList<>();for(Atom a:all)if(!a.names.contains(v))out.add(a);else left(a.e,a.truth,a.row,v,out,0);return out;
    }
    private static void left(Expression e,boolean truth,String row,String v,List<Atom> out,int depth){
        if(depth>6||out.size()>12)return;if(e.kind==Kind.NOT){left(e.parts.get(0),!truth,row,v,out,depth+1);return;}
        if(e.kind!=(truth?Kind.AND:Kind.OR))return;
        for(Expression x:e.parts){Set<String> n=new HashSet<>();read(x,n);if(n.contains(v)){left(x,truth,row,v,out,depth+1);continue;}Atom a=new Atom(x,truth,row);if(out.stream().noneMatch(a::same))out.add(a);}
    }
    /** The variable, also after it was dropped. */
    Val val(String v){Val x=vars.get(v);return x!=null?x:ghosts.get(v);}
    static boolean has(String keys,String v){
        int n=v.length();if(n==0)return keys.isEmpty();
        for(int i=keys.indexOf(v);i>=0;i=keys.indexOf(v,i+1))if((i==0||keys.charAt(i-1)==' ')&&(i+n==keys.length()||keys.charAt(i+n)==' '))return true;
        return false;
    }
    void put(String v,Val x){touch(v);vars.put(v,x);}
    /** The facts that only speak about observations in which x is there. A line that does nothing but take values of x away leaves them true. */
    Map<String,List<Fact>> asking(String x){
        Map<String,List<Fact>> out=new HashMap<>();
        for(String v:vars.mention(x,z->mentions(z,x))){
            if(v.equals(x))continue;List<Fact> f=new ArrayList<>();
            for(Fact o:vars.get(v).facts)if(o.names(x)){
                boolean there=false,fine=true;
                for(Atom a:o.all)if(a.names.contains(x)){there|=!a.truth&&a.e.kind==Kind.CALL&&(a.e.text.equals("missing")||a.e.text.equals("mi"))&&a.e.parts.size()==1&&a.e.parts.get(0).kind==Kind.NAME&&a.e.parts.get(0).text.equals(x);fine&=!a.names.contains("_n")&&!a.names.contains("_N");}
                if(there&&fine)f.add(o);
            }
            if(!f.isEmpty())out.put(v,f);
        }
        return out;
    }
    /** x gets other values where the condition of the view holds. "Where x is there, z is there too" stays true if z is there in all these observations,
     * and in the others anyway. So replace b = _b[x] in 3 and replace se = _se[x] in 3 leave two variables that are there in the same places. */
    Map<String,List<Fact>> mates(String x,boolean blank,Atom off,View w){
        Atom there=new Atom(Expression.all("missing("+x+")"),false,w.row);Map<String,List<Fact>> out=new HashMap<>();
        for(String z:vars.mention(x,y->mentions(y,x))){
            Val y=vars.get(z);if(z.equals(x)||y.range.miss==Range.NEVER)continue;
            for(Fact f:y.facts){
                boolean lone=f.names(x);List<Atom> rest=new ArrayList<>();
                for(Atom a:f.all)if(a.same(there))continue;else{rest.add(a);if(a.names.contains(x))lone=false;}
                if(!lone)continue;
                if((rest.isEmpty()?w:w.with(rest)).miss(z)<=f.level)out.computeIfAbsent(z,k->new ArrayList<>()).add(f);
                else if(off!=null&&f.all.size()<4&&rest.stream().noneMatch(off::same)){List<Atom> a=new ArrayList<>(f.all);a.add(off);out.computeIfAbsent(z,k->new ArrayList<>()).add(new Fact(a,f.level));}
            }
        }
        // Until now x was empty.
        int seen=0;if(blank)for(String z:vars.keySet()){
            Val y=vars.get(z);if(z.equals(x)||y.range.miss!=Range.OPEN||y.facts.size()>20)continue;
            if(y.range.empty()){if(off!=null)out.computeIfAbsent(z,k->new ArrayList<>()).add(new Fact(List.of(there,off),Range.NEVER));}
            else if(!y.facts.isEmpty()&&++seen<60&&w.miss(z)==Range.NEVER)out.computeIfAbsent(z,k->new ArrayList<>()).add(new Fact(List.of(there),Range.NEVER));
        }
        return out;
    }
    /** x is r where the condition holds. A fact that asks for something else of x says nothing about these observations any longer, and in the others it holds without the condition. */
    Map<String,List<Fact>> spared(String x,Range r,Atom off,View w){
        Map<String,List<Fact>> out=new HashMap<>();if(r.miss!=Range.NEVER||r.empty())return out;View z=new View(w.row,w.out,new HashMap<>(),new Said(Truths.NONE));z.split=true;z.now.put(x,r);
        for(String v:vars.mention(x,y->mentions(y,x))){
            Val y=vars.get(v);if(v.equals(x)||y.range.miss==Range.NEVER)continue;
            for(Fact f:y.facts)if(f.names(x)){
                boolean no=false;for(Atom a:f.all)if(a.names.contains(x)&&a.names.size()==1){Boolean b=z.is(a.e);no|=b!=null&&b!=a.truth;}
                if(!no)continue;List<Atom> rest=new ArrayList<>(f.all);if(off!=null)rest.removeIf(off::same);out.computeIfAbsent(v,k->new ArrayList<>()).add(new Fact(rest,f.level));
            }
        }
        return out;
    }
    /** replace x = . if x == 99: there is no 99 left, and what else held for every value of x still does if it holds for the new value r too. */
    List<Atom> noneLeft(String x,Range r,Atom not,View w){
        List<Atom> out=new ArrayList<>(),old=truths.single(x);if(not==null&&old.isEmpty())return out;
        // What held until now is no answer to whether it still does. Nor is what the old values of x rested on, as after bys g (u): replace u = u[_n-1] if missing(u).
        Val was=val(x);Table t=this;if(was!=null&&(!was.facts.isEmpty()||!was.ways.isEmpty()||was.index!=null||was.size!=null)){t=copy();t.put(x,new Val(r));}
        View z=t.new View(w.row,w.out,new HashMap<>(),new Said(Truths.NONE));z.split=true;z.now.put(x,r);
        if(not!=null&&Boolean.FALSE.equals(z.is(not.e)))out.add(not);
        for(Atom a:old)if(out.size()<20){Boolean b=z.is(a.e);if(b!=null&&b==a.truth)out.add(a);}
        return out;
    }
    /** Every value here is a logarithm, or the difference or the mean of some. */
    boolean logs(Expression e,int depth){
        if(e==null||depth>12)return false;
        switch(e.kind){
            case NUMBER:return depth>0;
            case NAME:{Val x=val(e.text);return x!=null&&x.logs;}
            // A line through logarithms, with a residual drawn for it, stands for a logarithm as well.
            case CALL:if(e.text.equals("cond")&&e.parts.size()==3)return logs(e.parts.get(1),depth+1)&&logs(e.parts.get(2),depth+1);if(e.text.equals("rnormal"))return depth>0;return (e.text.equals("ln")||e.text.equals("log")||e.text.equals("log10")||e.text.equals("ln1p")||e.text.equals("log1p"))&&e.parts.size()==1;
            case NEGATE:return logs(e.parts.get(0),depth+1);
            case SUM:return logs(e.parts.get(0),depth+1)&&logs(e.parts.get(1),depth+1);
            case UNKNOWN:{Matcher m=SUB.matcher(e.text);Val x=m.matches()?val(m.group(1)):null;return x!=null&&x.logs;}
            default:return false;
        }
    }
    /** Some of the values can be logarithms. exp() takes that back. */
    boolean loggy(Expression e,int depth){
        if(e==null||depth>12)return false;if(e.kind==Kind.NAME){Val x=val(e.text);return x!=null&&x.loggy;}
        if(e.kind==Kind.CALL){if(e.text.equals("exp")||e.text.equals("missing"))return false;if(e.text.equals("ln")||e.text.equals("log")||e.text.equals("log10"))return true;}
        for(Expression x:e.parts)if(loggy(x,depth+1))return true;return false;
    }
    /** ln(ln(x)): this can be missing in every observation, although x has numbers. */
    boolean twice(Expression e,int depth){
        if(e==null||depth>12)return false;if(e.kind==Kind.CALL&&e.parts.size()==1&&(e.text.equals("ln")||e.text.equals("log")||e.text.equals("log10")||e.text.equals("sqrt"))&&loggy(e.parts.get(0),0))return true;
        for(Expression x:e.parts)if(twice(x,depth+1))return true;return false;
    }
    /** The fact asks for a variable that is empty in this state, so it says nothing wrong here. */
    private static boolean idle(Fact f,Set<String> empty){
        if(empty!=null)for(Atom a:f.all)if(!a.truth&&a.names.size()==1&&a.e.kind==Kind.CALL&&a.e.text.equals("missing")&&a.e.parts.size()==1&&a.e.parts.get(0).kind==Kind.NAME&&empty.contains(a.e.parts.get(0).text))return true;
        return false;
    }
    /** The fact asks for a condition that no observation of this state fulfils. */
    private boolean vain(Fact f,Map<String,Range> at){
        if(at!=null)for(Atom a:f.all)if(a.names.size()==1){
            String w=a.names.iterator().next();Range r=at.get(w);if(r==null)continue;
            View t=new View(a.row,null,new HashMap<>(),new Said(Truths.NONE));t.split=true;t.now.put(w,r);Boolean b=t.is(a.e);if(b!=null&&b!=a.truth)return true;
        }
        return false;
    }
    /** The condition asks only whether v is there. */
    private static boolean asks(Expression e,String v,boolean codes){
        Set<String> n=new HashSet<>();read(e,n);if(!n.contains(v))return true;
        switch(e.kind){
            case NOT:case AND:case OR:for(Expression x:e.parts)if(!asks(x,v,codes))return false;return true;
            case CALL:if(!e.text.equals("missing")&&!e.text.equals("mi"))return false;for(Expression x:e.parts)if(x.kind!=Kind.NAME)return false;return true;
            case COMPARE:return e.parts.get(0).kind==Kind.NAME&&e.parts.get(1).kind==Kind.MISSING&&(codes||e.parts.get(1).text.equals(".")&&(e.text.equals("<")||e.text.equals(">=")));
            default:return false;
        }
    }
    /** gap = missing(v), and then the holes of v are filled: where gap is 0, v was there and still is. */
    List<Fact> flagged(String v,View all,int now){
        List<Fact> out=new ArrayList<>();
        for(String z:vars.mention(v,x->mentions(x,v))){
            if(z.equals(v)||z.startsWith("_")||out.size()>5)continue;Val x=vars.get(z);if(!x.range.whole||x.range.empty()||x.range.lo<0||x.range.hi>1)continue;
            for(String k:List.of("0","1")){Atom a=new Atom(Expression.all(z+"=="+k),true,all.row);int l=all.with(List.of(a)).miss(v);if(l<now)out.add(new Fact(List.of(a),l));}
        }
        return out;
    }
    /** What other variables say about this one, before it gets new values in the observations where it is there. */
    Map<String,Val> firm(String v,boolean codes){
        Map<String,Val> out=new LinkedHashMap<>();
        for(String z:vars.mention(v,x->mentions(x,v))){
            Val x=vars.get(z);if(z.equals(v))continue;boolean some=x.made!=null&&x.made.names.contains(v);
            for(Fact f:x.facts)for(Atom a:f.all)some|=a.names.contains(v)&&asks(a.e,v,codes);for(Way w:x.ways)for(Atom a:w.all)some|=a.names.contains(v)&&asks(a.e,v,codes);
            if(some)out.put(z,x);
        }
        return out;
    }
    /** The new values are there where the old ones were. What only asks for that still holds. */
    void firmly(Map<String,Val> old,String v,boolean codes){
        for(Map.Entry<String,Val> e:old.entrySet()){
            Val x=e.getValue(),now=vars.get(e.getKey());if(now==null)continue;Val y=now.copy();
            List<Fact> f=new ArrayList<>(y.facts);for(Fact o:x.facts)if(o.names(v)&&f.size()<24&&o.all.stream().allMatch(a->asks(a.e,v,codes))&&f.stream().noneMatch(o::same))f.add(o);y.facts=f;
            boolean way=false;for(Way w:x.ways)for(Atom a:w.all)way|=a.names.contains(v);
            if(way){y.ways=new ArrayList<>();for(Way w:x.ways){List<Atom> all=new ArrayList<>(w.all);all.removeIf(a->!asks(a.e,v,codes));y.ways.add(new Way(w.value,all));}}
            if(x.made!=null&&y.made==null&&x.made.names.contains(v)){
                boolean given=x.made.given!=null&&asks(x.made.given.e,v,codes);
                if((given||x.made.given==null)&&(x.made.value==null||asks(x.made.value,v,codes)))y.made=x.made;
                // gen high = hours > 40 if hours < .: only the second part still holds.
                else if(given)y.made=new Made(null,x.made.given,x.made.row);
            }
            vars.put(e.getKey(),y);
        }
    }
    void again(Map<String,List<Fact>> old){
        for(Map.Entry<String,List<Fact>> e:old.entrySet()){
            Val y=vars.get(e.getKey());if(y==null||y.range.miss==Range.NEVER)continue;y=y.copy();y.facts=new ArrayList<>(y.facts);
            for(Fact o:e.getValue()){boolean in=false;for(Fact p:y.facts)in|=p.same(o);if(!in)y.facts.add(o);}
            vars.put(e.getKey(),y);
        }
    }
    /** The new copies of observations are not in e(sample). What holds in e(sample) still does. */
    void unsampled(){
        String e="e(sample)";vars.remove(e);ghosts.remove(e);held.remove(e);truths=truths.without(e);
        for(String v:vars.mention(e,z->mentions(z,e))){
            Val y=vars.get(v).copy();y.facts=new ArrayList<>(y.facts);y.facts.removeIf(f->{for(Atom a:f.all)if(a.names.contains(e)&&!(a.truth&&a.e.kind==Kind.CALL&&a.names.size()==1))return true;return false;});
            if(y.made!=null&&y.made.names.contains(e))y.made=null;
            List<Way> ways=new ArrayList<>();for(Way w:y.ways){List<Atom> all=new ArrayList<>(w.all);all.removeIf(a->a.names.contains(e));ways.add(new Way(w.value,all));}y.ways=ways;vars.put(v,y);
        }
    }
    /** Nothing is in e(sample) any longer, for example in a file that is opened again. */
    void unsample(){String e="e(sample)";parted();touch(e);held.remove(e);vars.remove(e);ghosts.remove(e);sample=Set.of();}
    /** What holds in e(sample): all that the model used is there, and so is its condition. */
    private List<Atom> used(){
        String e="e(sample)",row=row(List.of());List<Atom> in=new ArrayList<>();for(String x:sample){Expression m=Expression.all("missing("+x+")");if(m!=null)in.add(new Atom(m,false,row));}
        Val g=val(e);if(g!=null){Way one=null;int fit=0;for(Way w:g.ways)if(!w.value.meet(Range.at(1)).empty()){one=w;fit++;}if(fit==1)for(Atom a:one.all)if(!a.names.contains(e))in.add(a);}
        return in;
    }
    /** One of these conditions is e(sample), so what holds there holds here, too. */
    private List<Atom> sampled(List<Atom> all){
        boolean in=false;for(Atom a:all)in|=a.truth&&insample(a.e);if(!in)return all;
        List<Atom> out=new ArrayList<>(all);for(Atom a:used())if(out.stream().noneMatch(a::same))out.add(a);return out;
    }
    /** e(sample) will soon mean other observations. What gen s = e(sample) says about the data stays: where s is 1, all that the model used is there. */
    void parted(){
        String e="e(sample)";List<String> all=vars.mention(e,z->mentions(z,e));if(all.isEmpty())return;
        List<Atom> in=used();
        for(String v:all){
            Val x=vars.get(v);if(v.equals(e)||x==null)continue;List<Way> ways=new ArrayList<>();
            if(!x.ways.isEmpty()){boolean named=false;for(Way w:x.ways)for(Atom a:w.all)named|=a.names.contains(e);if(!named)continue;for(Way w:x.ways)ways.add(new Way(w.value,parted(w.all,in)));}
            else if(x.made!=null){
                List<Atom> given=x.made.given==null?List.of():parted(List.of(x.made.given),in);Expression q=x.made.value;
                if(q!=null&&(q.logical()||insample(q))){
                    List<Atom> yes=new ArrayList<>(given),no=new ArrayList<>(given);yes.addAll(parted(List.of(new Atom(q,true,x.made.row)),in));no.addAll(parted(List.of(new Atom(q,false,x.made.row)),in));
                    ways.add(new Way(Range.at(1),yes));ways.add(new Way(Range.at(0),no));
                }else ways.add(new Way(Range.KNOWN,given));
                if(x.range.miss!=Range.NEVER)ways.add(new Way(Range.NONE,List.of()));
            }else continue;
            Val y=x.copy();y.ways=ways;vars.put(v,y);
        }
    }
    private static List<Atom> parted(List<Atom> all,List<Atom> in){List<Atom> out=new ArrayList<>();for(Atom a:all)parted(a.e,a.truth,a,in,out);return out;}
    private static void parted(Expression e,boolean truth,Atom a,List<Atom> in,List<Atom> out){
        Set<String> n=new HashSet<>();read(e,n);if(!n.contains("e(sample)")){out.add(e==a.e&&truth==a.truth?a:new Atom(e,truth,a.row));return;}
        if(e.kind==Kind.NOT){parted(e.parts.get(0),!truth,a,in,out);return;}
        if(e.kind==(truth?Kind.AND:Kind.OR)){for(Expression x:e.parts)parted(x,truth,a,in,out);return;}
        if(e.kind==Kind.COMPARE&&(e.text.equals("==")||e.text.equals("!="))&&insample(e.parts.get(0))&&e.parts.get(1).kind==Kind.NUMBER){
            double k=number(e.parts.get(1));if(k!=0&&k!=1)return;truth=truth==(e.text.equals("==")==(k==1));e=e.parts.get(0);
        }
        if(insample(e)&&truth)out.addAll(in);
    }
    static boolean insample(Expression e){return e.kind==Kind.CALL&&e.text.equals("e")&&e.parts.size()==1&&e.parts.get(0).text.equals("sample");}
    /** What the last reshape was told. */
    String shape;
    /** These came with the data and were dropped before anything else was known about them. */
    Set<String> gone=Set.of();
    /** The groups of this variable can no longer be asked for, but what it said stays. */
    void drop(String v){
        if(!fell.isEmpty()&&(sort.contains(v)||fell.endsWith("|"+v)))down=fell="";
        // gen lc = cons, and then drop cons: the copy keeps the numbers that came with the data.
        Set<String> copies=new LinkedHashSet<>();vars.mention(v,copies);
        for(String x:copies){Val z=vars.get(x);if(z==null||x.equals(v)||z.came||z.made==null||z.made.given!=null||z.made.value==null||!z.made.names.contains(v)||!Values.came(z.made.value,this,0))continue;z=z.copy();z.came=true;vars.put(x,z);}
        Val x=vars.remove(v);if(x==null){touch(v);if(!closed){gone=new HashSet<>(gone);gone.add(v);}return;}
        ghosts.put(v,x);if(!together.isEmpty()){together=new HashSet<>(together);together.removeIf(s->s.contains(v));}
        if(sort.contains(v))sort=sort.subList(0,sort.indexOf(v));
        if(unit.equals(v)||time.equals(v))unit=time="";
        sizes.forget(v);
    }
    /** The year of the data, before a list that nobody can read may have changed it. */
    Set<String> hazy=Set.of();
    /** Nobody knows the values any longer, and only a list or a loop that nobody can read is the reason. */
    Val faded(String v){Val x=val(v),y=new Val(Range.ANY);y.faint=x==null?hazy.contains(v)||timely(v):x.faint||x.vague||x.range.miss<=Range.RARE;return y;}
    /** The same after a command that nobody can read. */
    boolean dim(String v){Val x=val(v);return x==null?adrift||hazy.contains(v):x.vague||x.faint;}
    /** Some variables whose names nobody can read here have other values now. */
    void altered(){source=next.incrementAndGet();covers=Set.of();unghost();}
    /** All values can be others now. The observations are the same. */
    void forget(){Set<String> all=new HashSet<>(hazy);for(String v:TIMES)if(!vars.containsKey(v)&&timely(v))all.add(v);hazy=all;for(String v:new ArrayList<>(vars.keySet()))vars.put(v,faded(v));unghost();truths=Truths.NONE;sample=Set.of();sizes.clear();sort=List.of();some=Map.of();together=Set.of();unit=time="";weigh=null;closed=false;source=next.incrementAndGet();covers=Set.of();lacks=Set.of();dated=false;stacked=false;crossed=null;fixedOn=hosts=unmet=null;zeroed=gapZero=waved=false;brought=Set.of();sliced=picked=false;slice=null;wholeOf=null;dotless=sieved=inquiries=Map.of();report=-1;}
    /** Other observations stand here now. What the variables hold stays, what depends on a place or a group goes. */
    void moved(){
        fresh();sizes=new Sizes();sort=List.of();
        for(String v:placed())if(!vars.get(v).same.isEmpty()){Val y=vars.get(v).copy();y.same=Set.of();vars.put(v,y);}
    }
    /** The variables that say something about groups or places. */
    private List<String> placed(){return vars.mention(Vals.PLACED,x->x.index!=null||x.size!=null||x.mark!=null||!x.same.isEmpty());}
    /** sort id t */
    void sort(List<String> by,boolean up){
        if(by.isEmpty())return;
        if(up&&sort.size()>=by.size()&&sort.subList(0,by.size()).equals(by)){indexed(by);return;}
        if(up&&placed(by)){sort=List.copyOf(by);indexed(by);return;}
        List<double[]> keys=new ArrayList<>();for(String v:by){double[] c=up?cells(v):null;if(c==null){keys=null;break;}keys.add(c);}
        Map<String,double[]> old=keys==null?null:held();Integer[] p=keys==null?null:arranged(keys);
        String same=null,group=String.join(" ",by.subList(0,by.size()-1));Val last=vars.get(by.get(by.size()-1));
        // t already counts the observations of each id, so sorting by id and t gives them back in that order.
        if(up&&last!=null&&last.index!=null&&last.index.b>0&&current(last.index.row)&&keys(last.index.row).equals(group))same=last.index.row.substring(last.index.row.indexOf('|')+1);
        Range each=sizes.get(String.join(" ",by));Sample.Rows drawn=lay==null||!up?null:lay.sample().sorted(lay,cols(by),each!=null&&each.hi==1);
        shuffled();lay=drawn;if(same!=null)counted=Map.of(group,same);
        sort=up?List.copyOf(by):List.of();
        if(p!=null){moved(p,keys,old);indexed(by);}
    }
    /** The observations stand in this order already, and no two of them are alike. */
    private boolean placed(List<String> by){
        List<double[]> c=new ArrayList<>();for(String v:by){Val x=vars.get(v);if(x==null||x.cells==null||!x.place.equals(order))return false;c.add(x.cells);}
        for(int i=1;i<c.get(0).length;i++){int k=0;while(k<c.size()&&c.get(k)[i]==c.get(k)[i-1])k++;if(k==c.size()||c.get(k)[i]<c.get(k)[i-1])return false;}
        return true;
    }
    /** After some observations are gone, a value that every group had can be missing in one of them. */
    void unshared(){
        for(String v:vars.mention(Vals.SHARED,x->x.range.share>0||x.cells!=null)){Val x=vars.get(v),y=x.copy();y.range=x.range.share(0);y.cells=null;y.place=null;vars.put(v,y);}
        vars.keep(Vals.SHARED,List.of());
    }
    /** Some observations stand here more than once. */
    void copied(){for(String v:vars.mention(Vals.OWN,x->x.range.own)){Val y=vars.get(v).copy();y.range=y.range.own(false);vars.put(v,y);}vars.keep(Vals.OWN,List.of());}
    /** The groups are called by another name now. */
    void renamed(String x,String y){
        if(asSorted.contains(x)){
            List<String> keys=new ArrayList<>(asSorted);
            keys.replaceAll(k->k.equals(x)?y:k);asSorted=List.copyOf(keys);
        }
        if(fell.startsWith(order+":")){
            String keys=called(fell.substring(order.length()+1),x,y);
            if(keys.endsWith("|"+x))keys=keys.substring(0,keys.length()-x.length())+y;
            if(down.equals(fell))down=order+":"+keys;
            fell=order+":"+keys;
        }
        for(String name:vars.mention(x,z->mentions(z,x))){
            Val v=vars.get(name),w=null;
            if(v.index!=null&&has(keys(v.index.row),x)){w=v.copy();w.index=new Index(v.index.a,v.index.b,called(v.index.row,x,y));}
            if(v.turns!=null&&v.turns.at.containsKey(x)){if(w==null)w=v.copy();List<String> k=new ArrayList<>(v.turns.keys);k.replaceAll(z->z.equals(x)?y:z);Map<String,Long> at=new HashMap<>(v.turns.at);at.put(y,at.remove(x));w.turns=new Turns(v.turns.first,v.turns.count,k,at,v.turns.rows);}
            if(v.size!=null&&has(keys(v.size),x)){if(w==null)w=v.copy();w.size=called(v.size,x,y);}
            boolean any=false;for(String k:v.same)any|=has(k,x);
            if(any){if(w==null)w=v.copy();Set<String> s=new HashSet<>();for(String k:v.same)s.add(called(k+"|",x,y).replace("|",""));w.same=s;}
            if(w!=null)vars.put(name,w);
        }
        boolean old=false;for(String k:held.keySet())if(k.indexOf('@')>0&&k.indexOf('|')>0&&has(keys(k.substring(k.indexOf('@')+1)),x)){old=true;break;}
        if(old){Map<String,Range> h=new HashMap<>();for(Map.Entry<String,Range> e:held.entrySet()){String k=e.getKey();int a=k.indexOf('@');h.put(a>0&&k.indexOf('|')>0?k.substring(0,a+1)+called(k.substring(a+1),x,y):k,e.getValue());}held=h;}
        if(!counted.isEmpty()){Map<String,String> c=new HashMap<>();for(Map.Entry<String,String> e:counted.entrySet())c.put(called(e.getKey()+"|",x,y).replace("|",""),e.getValue());counted=c;}
    }
    private static String called(String row,String x,String y){StringBuilder b=new StringBuilder();int cut=row.indexOf('|');for(String k:row.substring(0,cut).split(" "))b.append(b.length()>0?" ":"").append(k.equals(x)?y:k);return b+row.substring(cut);}
    /** The variables about which the view can say more than the data do: those in its conditions, and those that depend on them. */
    private Set<String> reached(View w){
        Set<String> seen=new LinkedHashSet<>();ArrayDeque<String> next=new ArrayDeque<>();boolean place=false;
        for(String k:w.now.keySet())if(k.indexOf('@')<0)next.add(k);else place=true;
        if(place){next.add("_n");next.add("_N");next.add(Vals.INDEX);}
        if(w.said.base!=truths)for(Map.Entry<String,Atom> e:w.said.base.all.entrySet())if(!truths.all.containsKey(e.getKey()))next.addAll(e.getValue().names);
        for(Atom a:w.said.more.values())next.addAll(a.names);
        // Hundreds of drop if x3 > 5 & region == 2 each reach every variable that was made by region.
        List<String> more=new ArrayList<>();int[] total=WORK.get();if(total[1]>total[4]){seen.addAll(next);return seen;}
        while(!next.isEmpty()){
            String k=next.poll();if(!seen.add(k))continue;
            more.clear();vars.mention(k,more);ghosts.mention(k,more);for(Atom a:w.said.pairs(k))more.addAll(a.names);
            for(String v:more)if(!seen.contains(v))next.add(v);
        }
        return seen;
    }
    /** Every observation fulfils what the view says. */
    void hold(View w){
        Map<String,Range> found=new HashMap<>();
        for(String v:reached(w)){
            // The condition says nothing about this variable.
            Val x=vars.get(v);if(x==null||x.index==null&&x.size==null&&!w.now.containsKey(v)&&(x.range.miss==Range.NEVER||x.facts.isEmpty()&&w.said.pairs(v).isEmpty()))continue;
            // More knowledge never makes a variable less certain than it was.
            Range r=w.value(v);r=r.miss(Math.min(w.miss(v),x.range.miss));if(!r.equal(x.range))found.put(v,r);
        }
        // Holding a condition only narrows existing rows. It cannot create
        // a new reason code or change which codes were ruled out.
        for(Map.Entry<String,Range> e:found.entrySet()){
            Val x=vars.get(e.getKey()),y=x.range(e.getValue());
            if(y.range.miss!=Range.NEVER){y.gaps=x.gaps;y.less=x.less;}
            vars.put(e.getKey(),y);
        }
        for(Map.Entry<String,Range> e:w.now.entrySet()){
            String k=e.getKey();
            if(k.indexOf('@')>0){held.put(k,e.getValue());if(k.equals("_N@|"+order))n=n.meet(e.getValue());else if(k.startsWith("_N@")&&current(k.substring(3))&&!k.startsWith("_N@|"))sizes.put(keys(k.substring(3)),e.getValue().plain());}
            else if(!vars.containsKey(k)){Val g=ghosts.get(k);if(g!=null)ghosts.put(k,g.range(e.getValue()));else if(k.equals("e(sample)")||!closed&&!k.startsWith("doai_num_"))vars.put(k,unseen(k).range(e.getValue()));}
        }
        if(srcs>0)for(String g:new ArrayList<>(ghosts.keySet()))if(g.startsWith(SRC)){Val x=ghosts.get(g);int l=w.miss(g);if(l<x.range.miss)ghosts.put(g,x.range(x.range.miss(l)));}
        if(w.said.base!=truths)truths=truths.with(w.said.base.all);
        truths=truths.with(w.said.more);
    }
    /** Conditions that hold in all the data, also by the variables that they name. Nobody changes them, so copies of the data share them. */
    static final class Truths {
        static final Truths NONE=new Truths();private static final int MOST=400;
        final Flat<Atom> all;private final Flat<List<Atom>> pairs,ones;private final Flat<Boolean> names;
        private Truths(){this(new Flat<>(),new Flat<>(),new Flat<>(),new Flat<>());}
        private Truths(Flat<Atom> all,Flat<List<Atom>> pairs,Flat<List<Atom>> ones,Flat<Boolean> names){this.all=all;this.pairs=pairs;this.ones=ones;this.names=names;}
        /** Conditions of which one part holds, such as !missing(a) | !missing(b). */
        private boolean several;private List<Atom> ors;private Map<String,List<Integer>> places;private Set<String> calls=Set.of();
        /** The first few of these conditions that name one of these variables. A do-file with hundreds of drop if a & b has as many of them. */
        private List<Atom> ors(Set<String> names,int most){
            if(!several||most<1)return List.of();
            if(places==null){
                ors=new ArrayList<>();places=new HashMap<>();
                for(Map.Entry<String,Atom> q:all.entrySet())if(either(q.getValue())){for(String v:q.getValue().names)places.computeIfAbsent(v,k->new ArrayList<>()).add(ors.size());ors.add(q.getValue());}
            }
            TreeSet<Integer> at=new TreeSet<>();for(String v:names){List<Integer> l=places.get(v);if(l!=null)at.addAll(l.size()<=most?l:l.subList(0,most));}
            List<Atom> out=new ArrayList<>();for(int k:at){if(out.size()>=most)break;out.add(ors.get(k));}return out;
        }
        private boolean several(){ors(Set.of(),1);return several&&!ors.isEmpty();}
        static boolean either(Atom a){return (a.truth?a.e.kind==Kind.OR:a.e.kind==Kind.AND)&&a.e.parts.size()<=4;}
        private void add(String k,Atom a){
            if(all.put(k,a)!=null)return;if(either(a)){several=true;places=null;}for(String v:a.names){names.put(v,true);if(v.indexOf('(')>0&&!v.equals("e(sample)")&&!calls.contains(v)){calls=new TreeSet<>(calls);calls.add(v);}}
            if(single(a))add(ones,a.names.iterator().next(),a);else if(pair(a))for(String v:a.names)add(pairs,v,a);
        }
        private static void add(Flat<List<Atom>> to,String v,Atom a){List<Atom> old=to.get(v),now=old==null?new ArrayList<>(1):new ArrayList<>(old);now.add(a);to.put(v,now);}
        private static Truths of(Collection<Map.Entry<String,Atom>> k){if(k.isEmpty())return NONE;Truths t=new Truths();for(Map.Entry<String,Atom> e:k)t.add(e.getKey(),e.getValue());return t;}
        /** The oldest ones go first in a do-file with hundreds of conditions on the same data. */
        Truths with(Map<String,Atom> more){
            boolean any=false;for(String k:more.keySet())any|=!all.containsKey(k);if(!any)return this;
            Truths t=this==NONE?new Truths():new Truths(all.copy(),pairs.copy(),ones.copy(),names.copy());t.several=several;t.ors=ors;t.places=places;t.calls=calls;for(Map.Entry<String,Atom> e:more.entrySet())if(!t.all.containsKey(e.getKey()))t.add(e.getKey(),e.getValue());
            if(t.all.size()<=MOST)return t;
            List<Map.Entry<String,Atom>> left=new ArrayList<>(t.all.entrySet());return of(left.subList(left.size()-MOST*3/4,left.size()));
        }
        Truths without(String v){
            if(!names.containsKey(v))return this;
            Truths t=new Truths(all.copy(),pairs.copy(),ones.copy(),names.copy());t.several=several;t.ors=ors;t.places=places;t.calls=calls;if(calls.contains(v)){t.calls=new TreeSet<>(calls);t.calls.remove(v);}t.names.remove(v);
            for(Map.Entry<String,Atom> e:all.entrySet()){
                Atom a=e.getValue();if(!a.names.contains(v))continue;t.all.remove(e.getKey());if(either(a))t.places=null;
                if(single(a))cut(t.ones,v,a);else if(pair(a))for(String w:a.names)cut(t.pairs,w,a);
            }
            return t.all.isEmpty()?NONE:t;
        }
        private static void cut(Flat<List<Atom>> from,String v,Atom a){List<Atom> old=from.get(v);if(old==null)return;List<Atom> now=new ArrayList<>(old);now.remove(a);if(now.isEmpty())from.remove(v);else from.put(v,now);}
        /** Those that both say. */
        Truths both(Truths x){
            if(x==this)return this;List<Map.Entry<String,Atom>> left=new ArrayList<>();for(Map.Entry<String,Atom> e:all.entrySet())if(x.all.containsKey(e.getKey()))left.add(e);return left.size()==all.size()?this:of(left);
        }
        boolean same(Truths x){return this==x||all.size()==x.all.size()&&x.all.keySet().containsAll(all.keySet());}
        static boolean single(Atom a){return a.names.size()==1;}
        /** Those that name no other variable than these. */
        Truths about(Collection<String> v){
            List<Map.Entry<String,Atom>> left=new ArrayList<>();for(Map.Entry<String,Atom> e:all.entrySet())if(v.containsAll(e.getValue().names))left.add(e);return left.size()==all.size()?this:of(left);
        }
        /** Those that are about this variable alone. */
        List<Atom> single(String v){List<Atom> l=ones.get(v);return l==null?List.of():l;}
        static boolean pair(Atom a){return a.names.size()==2&&a.e.kind==Kind.COMPARE&&a.e.parts.get(0).kind==Kind.NAME&&a.e.parts.get(1).kind==Kind.NAME;}
    }
    /** Conditions that hold: those that hold in all the data, and those that the view adds. */
    private static final class Said {
        final Truths base;private Map<String,Atom> more=Map.of();private boolean own;
        Said(Truths base){this.base=base;}
        Said copy(){own=false;Said s=new Said(base);s.more=more;return s;}
        void put(Atom a){String k=a.key();if(containsKey(k))return;if(!own){more=new LinkedHashMap<>(more);own=true;}more.put(k,a);}
        boolean isEmpty(){return base.all.isEmpty()&&more.isEmpty();}
        boolean containsKey(String k){return base.all.containsKey(k)||more.containsKey(k);}
        /** The comparisons of this variable with another one. */
        List<Atom> pairs(String v){
            List<Atom> all=base.pairs.get(v);boolean mine=false;if(all==null)all=List.of();
            for(Atom a:more.values())if(a.names.contains(v)&&Truths.pair(a)){if(!mine){all=new ArrayList<>(all);mine=true;}all.add(a);}
            return all;
        }
        /** The first few conditions of which one part holds, among those that name one of these variables. */
        List<Atom> either(Set<String> names,int most){
            List<Atom> all=new ArrayList<>();for(Atom a:more.values())if(all.size()<most&&Truths.either(a)&&!Collections.disjoint(a.names,names))all.add(a);
            all.addAll(base.ors(names,most-all.size()));return all;
        }
        boolean several(){for(Atom a:more.values())if(Truths.either(a))return true;return base.several();}
        /** The conditions about this variable alone. */
        List<Atom> ones(String v){
            List<Atom> all=base.ones.get(v);boolean mine=false;if(all==null)all=List.of();
            for(Atom a:more.values())if(Truths.single(a)&&a.names.contains(v)){if(!mine){all=new ArrayList<>(all);mine=true;}all.add(a);}
            return all;
        }
    }
    /** Only the observations of the view are left. */
    void keep(View all,View w,Expression c,List<String> by){
        Sample.Column which=all.drawn(c,null,"keep");Sample.Rows drawn=lay==null||which==null?null:lay.sample().kept(lay,which);Trail before=within;
        double least=Table.chance(c)&&which!=null?lay.sample().count(lay,which):all.least(c,w),most=n.hi;Range half=all.halves(c);if(half!=null){least=Math.max(least,half.lo);most=Math.min(most,half.hi);}double[] in=all.cells(c);Map<String,double[]> cells=in==null?null:held();
        // by id: keep if _n == 1 leaves every id.
        boolean one=!by.isEmpty()&&c.kind==Kind.COMPARE&&c.text.equals("==")&&c.parts.get(0).kind==Kind.NAME&&c.parts.get(0).text.equals("_n")&&(c.parts.get(1).text.equals("1")||c.parts.get(1).text.equals("_N"));String was=one?rows:null;
        Map<String,Range> now=new HashMap<>();Set<String> whole=new HashSet<>(),lists=new LinkedHashSet<>(sizes.keySet());
        List<String> placed=placed();
        for(String v:placed){Val x=vars.get(v);if(x.index!=null&&current(x.index.row))lists.add(keys(x.index.row));if(x.size!=null&&current(x.size))lists.add(keys(x.size));if(x.mark!=null&&x.mark.rows.equals(rows))lists.add(x.mark.keys);lists.addAll(x.same);}
        if(!by.isEmpty())lists.add(String.join(" ",by));
        String before1=rows;
        lists.remove("");
        for(String k:lists){
            View v=all.counted(row(k));
            if(v.constant(c,k)&&(all.row.equals(v.row)||!placed(c))){whole.add(k);now.put(k,w.counted(row(k)).value("_N").plain());}
            else{Range r=k.equals(String.join(" ",by))?first(c,v.value("_N")):null;now.put(k,r!=null?r:Range.of(1,Math.max(1,size(row(k)).hi)).wholes());}
        }
        hold(w);
        Map<String,String> old=new HashMap<>();for(String k:whole)old.put(k,row(k));
        // bysort id (year): drop if missing(x[1]): the groups that stay are complete, so x[1] is still the same one.
        List<Object[]> first1=new ArrayList<>();
        for(String k:whole){View v=null;for(Atom a:truths.all.values())if(a.row!=null&&a.row.equals(old.get(k))&&(a.names.contains("_n")||a.names.contains("_N"))){if(v==null)v=all.counted(a.row);if(v.constant(a.e,k))first1.add(new Object[]{a,k});}}
        Map<String,Set<String>> left1=new HashMap<>();if(!whole.isEmpty()){left1.put(before1,new HashSet<>(whole));for(Map.Entry<String,Set<String>> e:kept.entrySet()){Set<String> z=new HashSet<>(e.getValue());z.retainAll(whole);if(!z.isEmpty())left1.put(e.getKey(),z);}}
        Set<String> gap=new HashSet<>(),less=new HashSet<>();boolean lost=by.isEmpty()&&onlyHoles(c,true,gap)&&!gap.isEmpty(),on=lost&&rows!=null&&rows.equals(holeAt);
        if(lost)for(String x:covers){String z=x.endsWith("?")?x.substring(0,x.length()-1):x;boolean whole1=true;for(String k:gap)whole1&=(z+"|").contains("|"+stamp(k)+"|");if(whole1)less.add(z+"?");}
        if(on)gap.addAll(holeOf);String origin=on?holeFrom:rows;
        // contract district year, zero, then keep if tot >= 3 with one total for each district: those that stay still have every year.
        List<String> pair=null;
        if(crossed!=null&&rows!=null&&crossed.startsWith(rows+"|")){
            List<String> keys=new ArrayList<>();for(String x:vars.keySet())if((crossed.substring(rows.length())+"|").contains("|"+stamp(x)+"|"))keys.add(x);
            if(keys.size()>1&&cover(keys,rows).equals(crossed))for(String x:keys){List<String> rest=new ArrayList<>(keys);rest.remove(x);String k=String.join(" ",rest);View v=all.counted(row(k));if(v.constant(c,k)&&(all.row.equals(v.row)||!placed(c))){pair=keys;break;}}
        }
        fresh();kept=left1;if(pair!=null)crossed(pair);lay=drawn;from(before);covers=less;if(lost){holeAt=rows;holeFrom=origin;holeOf=gap;}if(one)covered(by,was);unshared();
        if(!first1.isEmpty()){Map<String,Atom> more=new LinkedHashMap<>();for(Object[] f:first1){Atom a=(Atom)f[0],b=new Atom(a.e,a.truth,f[1]+"|"+order);more.put(b.key(),b);}truths=truths.with(more);}sizes=new Sizes(now);n=Range.of(Math.min(least,most),most).wholes();
        for(String v:placed){
            Val x=vars.get(v);if(x.index==null&&x.size==null&&x.mark==null&&x.every==null)continue;Val y=x.copy();boolean changed=false;
            if(x.every!=null&&x.every.row.equals(old.get(keys(x.every.row)))){y.every=new Atom(x.every.e,x.every.truth,keys(x.every.row)+"|"+order);changed=true;}
            // A group that is still complete is counted as before.
            if(x.index!=null&&x.index.row.equals(old.get(keys(x.index.row)))){y.index=new Index(x.index.a,x.index.b,keys(x.index.row)+"|"+order);changed=true;}
            if(x.size!=null&&x.size.equals(old.get(keys(x.size)))){y.size=keys(x.size)+"|"+order;changed=true;}
            if(x.mark!=null&&x.mark.rows.equals(before1)&&whole.contains(x.mark.keys)){y.mark=x.mark.at(rows);changed=true;}
            if(changed)vars.put(v,y);
        }
        for(String k:whole)for(String f:List.of("_n@","_N@","_l@")){Range r=held.get(f+old.get(k));if(r!=null)held.put(f+k+"|"+order,r);}
        if(in!=null){
            int left=0;for(double x:in)if(x!=0)left++;n=Range.at(left);
            if(left>0)for(Map.Entry<String,double[]> e:cells.entrySet()){double[] a=e.getValue(),b=new double[left];int k=0;for(int i=0;i<a.length;i++)if(in[i]!=0)b[k++]=a[i];Val y=vars.get(e.getKey()).copy();exactly(y,b);vars.put(e.getKey(),y);}
            if(left>0){sizes.keySet().removeIf(k->{for(String v:k.split(" "))if(!cells.containsKey(v))return false;return true;});indexed(sort);}
        }
    }
    private static boolean placed(Expression c){Set<String> s=new HashSet<>();read(c,s);return s.contains("_n")||s.contains("_N");}
    /** by id: keep if _n == 1 leaves one observation of each group. */
    private static Range first(Expression c,Range size){
        if(c.kind!=Kind.COMPARE||c.parts.get(0).kind!=Kind.NAME||!c.parts.get(0).text.equals("_n"))return null;
        Expression b=c.parts.get(1);double k=b.kind==Kind.NUMBER?number(b):Double.NaN;boolean end=b.kind==Kind.NAME&&b.text.equals("_N");
        switch(c.text){
            case "==":return k>=1||end?Range.at(1):null;
            case "!=":return (k>=1||end)&&size.lo>1?Range.of(size.lo-1,end||k<=size.lo?Math.max(1,size.hi-1):size.hi).wholes():null;
            case "<=":return k>=1?Range.of(Math.min(k,size.lo),Math.min(k,size.hi)).wholes():null;
            case "<":return end&&size.lo>1?Range.of(size.lo-1,size.hi-1).wholes():k>1?Range.of(Math.min(k-1,size.lo),Math.min(k-1,size.hi)).wholes():null;
            case ">":return k>=0?Range.of(Math.max(1,size.lo-k),Math.max(1,size.hi-k)).wholes():null;
            case ">=":return k>=1?Range.of(Math.max(1,size.lo-k+1),Math.max(1,size.hi-k+1)).wholes():null;
            default:return null;
        }
    }
    /** After x=y-year, a number in x proves that y was present. One
     * branch can still have the formula, while the other has kept only
     * this implication (for example after rounding y). */
    private Val matchingInput(String input,Val known,Table origin){
        if(known.facts.isEmpty()||!origin.has(input)||!rows.equals(origin.rows))return null;
        Val out=null;
        for(Fact f:known.facts){
            if(f.level!=Range.NEVER||f.all.size()!=1)continue;
            Atom a=f.all.get(0);
            if(a.truth||a.e.kind!=Kind.CALL||!a.e.text.equals("missing")||a.e.parts.size()!=1)continue;
            Expression result=a.e.parts.get(0);
            if(result.kind!=Kind.NAME||stamp(result.text)!=origin.stamp(result.text))continue;
            Val z=origin.vars.get(result.text);
            if(z==null||z.made==null||z.made.value==null||!z.made.value.strict().contains(input))continue;
            if(out==null){out=origin.unseen(input);out.facts=new ArrayList<>();}
            out.facts.add(f);
        }
        return out;
    }
    /** Two ways through an if-block meet. Only what both say is left. */
    void join(Table x){
        if(!kept.equals(x.kept)){Map<String,Set<String>> k=new HashMap<>();for(Map.Entry<String,Set<String>> e:kept.entrySet()){Set<String> b=x.kept.get(e.getKey());if(b==null)continue;Set<String> z=new HashSet<>(e.getValue());z.retainAll(b);if(!z.isEmpty())k.put(e.getKey(),z);}kept=k;}
        Sample.Rows both=lay!=null&&x.lay!=null&&lay.id==x.lay.id?lay:null;Trail old=Trail.common(within,x.within);Set<String> cover=covers;if(!covers.equals(x.covers)){cover=new HashSet<>(covers);cover.retainAll(x.covers);}
        Set<String> left=null,right=null;Map<String,Range> one=null,two=null;
        // A help variable of one side, such as the quintiles of one year in a loop, that the other side never had: what was filled from it still says where it came from.
        Map<String,Val> help=null;for(String v:ghosts.changed(x.ghosts)){
            Val p=ghosts.get(v),q=x.ghosts.get(v);Table o=p!=null?x:this;if((p==null)==(q==null)||o.vars.containsKey(v)||!o.vars.mention(v,z->mentions(z,v)).isEmpty())continue;
            if(help==null)help=new HashMap<>();help.put(v,p!=null?p:q);
        }
        // After cap merge, _merge is still the way to say which observations were matched. At the end of a loop, a variable of its last pass says nothing more.
        if(pass)for(String v:vars.changed(x.vars)){
            Val a=vars.get(v),b=x.vars.get(v);if((a==null)==(b==null)||v.indexOf('(')>=0)continue;Table o=a==null?this:x;
            if(o.closed||o.lacks.contains(v)||o.ghosts.containsKey(v)||!o.vars.mention(v,z->mentions(z,v)).isEmpty())continue;if(help==null)help=new HashMap<>();help.put(v,a==null?b:a);
        }
        Map<String,Val> inputs=null;
        for(String v:vars.changed(x.vars)){
            Val a=vars.get(v),b=x.vars.get(v);
            if(a==null||b==null){
                Val match=a==b?null:a==null?x.matchingInput(v,b,this):matchingInput(v,a,x);
                if(match!=null){if(inputs==null)inputs=new HashMap<>();inputs.put(v,match);}
                continue;
            }
            boolean p=a.range.empty(),q=b.range.empty();
            if(a.range.point()&&a.range.miss==Range.NEVER&&!a.range.text()){if(one==null)one=new HashMap<>();one.put(v,a.range);}
            if(b.range.point()&&b.range.miss==Range.NEVER&&!b.range.text()){if(two==null)two=new HashMap<>();two.put(v,b.range);}
            if(p&&!q){if(left==null)left=new HashSet<>();left.add(v);}else if(q&&!p){if(right==null)right=new HashSet<>();right.add(v);}
        }
        for(String v:vars.changed(x.vars)){
            Val a=vars.get(v),b=x.vars.get(v);
            if(inputs!=null){if(a==null)a=inputs.get(v);else if(b==null)b=inputs.get(v);}
            // e(sample) is no variable: where a state says nothing about it, nobody knows it.
            if(v.indexOf('(')>=0&&(a==null||b==null)){if(a!=null)vars.remove(v);continue;}
            // The side that never mentions the year still has one.
            if(a==null&&(timely(v)||weighs(v)||filled(v)))a=unseen(v);if(b==null&&(x.timely(v)||x.weighs(v)||x.filled(v)))b=x.unseen(v);
            if(a==null){if(closed||lacks.contains(v)){vars.put(v,b);perhaps(v);}// cap replace x = sqrt(-1-abs(y)): if the line ran, x holds no number any more.
                else if(b.loggy||b.range.empty()){Val y=new Val(Range.ANY);y.base=b.base&&unseen(v).base;y.loggy=b.loggy;y.hollow=b.hollow||b.range.empty();vars.put(v,y);}
                else if(adrift&&!b.vague&&b.range.miss!=Range.NEVER)vars.put(v,new Val(Range.ANY));continue;}
            // A variable that one side does not know at all can hold anything there.
            if(b==null){if(x.closed||x.lacks.contains(v))perhaps(v);else{Val y=source==x.source&&a.born==x.stamp(v)?x.unseen(v):new Val(Range.ANY);if(x.adrift&&(a.vague||a.range.miss==Range.NEVER)){y=y.copy();y.vague=true;}if(x.hazy.contains(v)&&(a.faint||a.range.miss<=Range.RARE)){y=y.copy();y.faint=true;}y.base=a.base&&x.unseen(v).base;y.loggy=a.loggy;y.hollow=a.loggy&&a.hollow||a.range.empty();vars.put(v,y);}continue;}
            Val y=new Val(a.range.hull(b.range));y.nought=a.nought||b.nought;y.stood=Stood.both(a.stood,b.stood);
            y.guard=InputGuard.common(a.guard,b.guard);
            if(source==x.source&&(a.gaps()==null||b.gaps()==null))
                y.reasons=Val.gaps(a.recorded(),b.recorded());
            y.vague=(a.vague||b.vague)&&(a.vague||a.range.miss==Range.NEVER)&&(b.vague||b.range.miss==Range.NEVER);y.faint=(a.faint||b.faint)&&(a.faint||a.vague||a.range.miss<=Range.RARE)&&(b.faint||b.vague||b.range.miss<=Range.RARE);y.plain=(a.plain||a.range.miss==Range.NEVER)&&(b.plain||b.range.miss==Range.NEVER);if(a.gaps!=null||b.gaps!=null)y.gaps=Val.gaps(a.gaps(),b.gaps());if(y.gaps==null){for(char c:a.less.toCharArray())if(b.less.indexOf(c)>=0)y.less+=c;if(a.only.size()==b.only.size()&&Val.alike(a.only,b.only))y.only=a.only;}y.hollow=a.hollow||b.hollow||a.range.empty()!=b.range.empty();y.base=a.base&&b.base;y.came=a.came&&b.came;y.voided=a.voided||b.voided;y.letters=a.letters||b.letters;y.rowed=a.rowed&&b.rowed;y.digits=a.digits&&b.digits;y.textRisk=a.textRisk|b.textRisk;y.typedIn=Objects.equals(a.typedIn,b.typedIn)?a.typedIn:null;y.dumb=Math.max(a.dumb,b.dumb);y.logs=(a.logs||a.range.empty())&&(b.logs||b.range.empty());y.loggy=a.loggy||b.loggy;
            if(y.range.miss!=Range.NEVER){
                y.facts=new ArrayList<>();
                if(a.range.miss==Range.NEVER)y.facts.addAll(b.facts);else if(b.range.miss==Range.NEVER)y.facts.addAll(a.facts);
                else{
                    for(Fact p:a.facts){boolean in=idle(p,right);if(!in)for(Fact q:b.facts)if(p.same(q)){in=true;break;}if(in||vain(p,two))y.facts.add(p);}
                    if(left!=null||one!=null)for(Fact q:b.facts)if((idle(q,left)||vain(q,one))&&y.facts.stream().noneMatch(q::same))y.facts.add(q);
                }
            }
            y.over=a.over==b.over?a.over:0;y.same=new HashSet<>(a.same);y.same.retainAll(b.same);
            if(a.index!=null&&a.index.same(b.index))y.index=a.index;if(a.turns==b.turns)y.turns=a.turns;
            if(a.size!=null&&a.size.equals(b.size))y.size=a.size;
            if(a.made==b.made)y.made=a.made;if(a.ways==b.ways)y.ways=a.ways;
            // cap replace x = y if year == 2018: it is one or the other.
            else if(gather&&rows.equals(x.rows)){List<Way> l=new ArrayList<>(Values.ways(a));l.addAll(Values.ways(b));l=Values.thin(l);if(l.size()>1&&l.size()<=10)y.ways=l.size()==a.ways.size()&&a.ways.containsAll(l)?a.ways:l;}
            // cap predict r, then if _rc { gen r = . }: where r is there, it was predicted.
            if(a.range.empty()!=b.range.empty()){Val z=a.range.empty()?b:a;y.made=z.made;y.ways=List.of();if(!z.ways.isEmpty()){y.ways=new ArrayList<>(z.ways);y.ways.add(new Way(Range.NONE,List.of()));y.ways=Values.thin(y.ways);}}
            y.draws=a.draws.equals(b.draws)?a.draws:a.draws.contains("?")||b.draws.contains("?")?Set.of("?"):union(a.draws,b.draws);y.free=Objects.equals(a.free,b.free)?a.free:Set.of();if(a.mark!=null&&a.mark.same(b.mark))y.mark=a.mark;if(a.every!=null&&b.every!=null&&a.every.same(b.every))y.every=a.every;y.far=a.far||b.far;y.drawn=Math.min(a.drawn,b.drawn);if(a.born==b.born)y.born=a.born;if(Val.equal(a.col,b.col))y.col=a.col;
            if(a.across!=null&&a.across.equals(b.across)&&a.part.equals(b.part)){y.across=a.across;y.part=a.part;}
            // With another stamp on the other side, nobody can say any longer which of the two values stands here.
            vars.put(v,a.same(y)&&a.stood==y.stood&&a.vague==y.vague&&a.born==y.born&&Objects.equals(a.across,y.across)?a:y);
        }
        some=new HashMap<>(some);some.keySet().removeIf(k->!x.some.containsKey(k)||!some.get(k).equal(x.some.get(k)));together=new HashSet<>(together);together.retainAll(x.together);
        if(!hazy.isEmpty()||!x.hazy.isEmpty()){Set<String> all=new HashSet<>();for(String v:TIMES)if((hazy.contains(v)||x.hazy.contains(v))&&(hazy.contains(v)||timely(v))&&(x.hazy.contains(v)||x.timely(v)))all.add(v);hazy=all;}
        if(help!=null)for(Map.Entry<String,Val> e:help.entrySet())unbind(vars,e.getKey(),e.getValue());
        for(String v:new ArrayList<>(ghosts.changed(x.ghosts))){
            if(!v.startsWith(SRC)){ghosts.remove(v);continue;}
            Val a=ghosts.get(v),b=x.ghosts.get(v);if(a==null)ghosts.put(v,b);else if(b!=null)ghosts.put(v,new Val(a.range.miss(Math.max(a.range.miss,b.range.miss))));
        }
        srcs=Math.max(srcs,x.srcs);loose=union(loose,x.loose);
        if(!sieved.equals(x.sieved)){sieved=new HashMap<>(sieved);sieved.entrySet().retainAll(x.sieved.entrySet());}
        if(!dotless.equals(x.dotless)){dotless=new HashMap<>(dotless);dotless.entrySet().retainAll(x.dotless.entrySet());}
        if(!inquiries.equals(x.inquiries)){inquiries=new HashMap<>(inquiries);inquiries.entrySet().retainAll(x.inquiries.entrySet());}
        if(!moments.equals(x.moments)){
            // cap format start %tc: start is a date with time, whether the line ran or not. The stamp of a variable that no line changed is a large number.
            Set<Long> all=new HashSet<>(moments),now=new HashSet<>(moments);all.addAll(x.moments);now.retainAll(x.moments);for(String v:vars.keySet())if(all.contains(vars.get(v).born))now.add(vars.get(v).born);
            if(source==x.source)for(long k:all)if(k<0||k>1L<<48)now.add(k);moments=now;
        }
        if(!gone.equals(x.gone)){gone=new HashSet<>(gone);gone.retainAll(x.gone);}
        if(!lacks.equals(x.lacks)){lacks=new HashSet<>(lacks);lacks.retainAll(x.lacks);}
        closed&=x.closed;ordered&=x.ordered&&vars.alike(x.vars);
        if(!rows.equals(x.rows))fresh();else if(!order.equals(x.order))shuffled();
        lay=both;within=old!=null&&old.contains(rows)?old:new Trail(rows,old);covers=cover;if(source!=x.source)source=next.incrementAndGet();if(load!=x.load)load=-1;simple&=x.simple;if(listing!=x.listing)listed();dated&=x.dated;stacked&=x.stacked;ours|=x.ours;sliced|=x.sliced;picked|=x.picked;if(!Objects.equals(asMatrix,x.asMatrix))asMatrix=null;if(!Objects.equals(crossed,x.crossed))crossed=null;if(!Objects.equals(holeAt,x.holeAt))holeAt=null;zeroed|=x.zeroed;gapZero|=x.gapZero;waved|=x.waved;report=report<0||x.report<0?-1:Math.max(report,x.report);if(!Objects.equals(head,x.head))head=null;if(at!=x.at)at=-1;for(Map.Entry<String,Integer> e:x.holes.entrySet())hole(e.getKey(),e.getValue());brought=shared(brought,x.brought);hosts=shared(hosts,x.hosts);unmet=shared(unmet,x.unmet);if(!Objects.equals(fixedOn,x.fixedOn)){Set<String> f=new HashSet<>();if(fixedOn!=null)f.addAll(fixedOn);if(x.fixedOn!=null)f.addAll(x.fixedOn);fixedOn=f;}if(slice!=x.slice)slice=null;
        if(!sort.equals(x.sort))sort=List.of();
        n=n.hull(x.n);
        sizes.keySet().retainAll(x.sizes.keySet());for(Map.Entry<String,Range> e:sizes.entrySet())e.setValue(e.getValue().hull(x.sizes.get(e.getKey())));
        held.keySet().retainAll(x.held.keySet());for(Map.Entry<String,Range> e:held.entrySet())e.setValue(e.getValue().hull(x.held.get(e.getKey())));
        truths=truths.both(x.truths);if(wholeAt!=x.wholeAt||!Objects.equals(wholeOf,x.wholeOf))wholeOf=null;
        if(!unit.equals(x.unit)||!time.equals(x.time))unit=time="";if(!Objects.equals(weigh,x.weigh))weigh=null;adrift|=x.adrift;
        if(!sample.equals(x.sample)){sample=new HashSet<>(sample);sample.retainAll(x.sample);}
    }
    static Set<String> union(Set<String> a,Set<String> b){if(a.isEmpty())return b;if(b.isEmpty()||a.equals(b))return a;Set<String> c=new HashSet<>(a);c.addAll(b);return c;}
    /** The two say the same. */
    boolean same(Table x){
        if(closed!=x.closed||dated!=x.dated||stacked!=x.stacked||ours!=x.ours||sliced!=x.sliced||picked!=x.picked||!Objects.equals(asMatrix,x.asMatrix)||!Objects.equals(crossed,x.crossed)||zeroed!=x.zeroed||gapZero!=x.gapZero||waved!=x.waved||report!=x.report||at!=x.at||!Objects.equals(head,x.head)||!Objects.equals(links,x.links)||!holes.equals(x.holes)||!brought.equals(x.brought)||!Objects.equals(hosts,x.hosts)||!Objects.equals(unmet,x.unmet)||!Objects.equals(fixedOn,x.fixedOn)||!Objects.equals(wholeOf,x.wholeOf)||wholeOf!=null&&wholeAt!=x.wholeAt||slice!=x.slice||!lacks.equals(x.lacks)||vars.size()!=x.vars.size()||(lay==null?x.lay!=null:x.lay==null||lay.id!=x.lay.id))return false;
        for(String v:vars.changed(x.vars)){Val a=vars.get(v),b=x.vars.get(v);if(a==null||b==null||!a.same(b))return false;}
        if(!inquiries.equals(x.inquiries)||!sieved.equals(x.sieved)||!dotless.equals(x.dotless)||!moments.equals(x.moments))return false;
        if(!n.equal(x.n)||!sort.equals(x.sort)||!sizes.keySet().equals(x.sizes.keySet())||!held.keySet().equals(x.held.keySet())||!truths.same(x.truths)||!sample.equals(x.sample)||!unit.equals(x.unit)||!time.equals(x.time)||!Objects.equals(weigh,x.weigh)||adrift!=x.adrift||!hazy.equals(x.hazy))return false;
        for(Map.Entry<String,Range> e:sizes.entrySet())if(!e.getValue().equal(x.sizes.get(e.getKey())))return false;
        for(Map.Entry<String,Range> e:held.entrySet())if(!e.getValue().equal(x.held.get(e.getKey())))return false;
        return true;
    }

    /** Every name in an expression, with _n and _N, and with those inside x[_n-1] and L.x. */
    static void read(Expression e,Set<String> out){
        if(e.kind==Kind.NAME){out.add(e.text);return;}
        if(e.kind==Kind.NUMBER)return;
        List<String> l=e.named;if(l==null){Set<String> s=new LinkedHashSet<>();reading(e,s);e.named=l=List.copyOf(s);}
        for(int i=0;i<l.size();i++)out.add(l.get(i));
    }
    private static void reading(Expression e,Set<String> out){
        if(e.kind==Kind.UNKNOWN){Matcher m=WORDS.matcher(e.text);while(m.find())out.add(m.group());if(e.text.indexOf('.')>0||shifts(e.text))out.add("_n");return;}
        if(e.kind==Kind.CALL&&e.text.equals("e")&&e.parts.size()==1&&e.parts.get(0).text.equals("sample")){out.add("e(sample)");return;}
        for(Expression x:e.parts)read(x,out);
    }
    private static final Pattern WORDS=Pattern.compile("[A-Za-z_]\\w*"),CALLED=Pattern.compile("(?<![\\w.])[re]\\(\\w+\\)");
    /** Adds r(p99) and e(rmse), which have another value after another command. */
    private static void called(Expression e,Set<String> out){
        if(e.kind==Kind.NAME||e.kind==Kind.NUMBER||e.kind==Kind.TEXT)return;
        List<String> l=e.cites;if(l==null){Set<String> s=new LinkedHashSet<>();calling(e,s);e.cites=l=List.copyOf(s);}
        for(int i=0;i<l.size();i++)out.add(l.get(i));
    }
    private static void calling(Expression e,Set<String> out){
        if(e.kind==Kind.UNKNOWN){if(e.text.indexOf('(')>0){Matcher m=CALLED.matcher(e.text);while(m.find())out.add(m.group());}return;}
        if(e.kind==Kind.CALL&&e.parts.size()==1&&(e.text.equals("r")||e.text.equals("e"))){String n=e.parts.get(0).text;if(n!=null&&!n.equals("sample"))out.add(e.text+"("+n+")");return;}
        for(Expression x:e.parts)called(x,out);
    }
    /** From here on r(p99), e(rmse) and the like, all names that begin so, have other values. */
    void stale(String with){
        if(truths.calls.isEmpty()&&vars.calls.isEmpty()&&ghosts.calls.isEmpty())return;
        Set<String> all=new TreeSet<>(truths.calls);all.addAll(vars.calls);all.addAll(ghosts.calls);
        for(String k:all)if(k.startsWith(with))touch(k);
    }
    /** Each call gives other numbers, so nothing can be said about the next one. */
    private static final Set<String> CHANCE=Set.of("runiform","uniform","runiformint","rnormal","rlogistic","rt","rcauchy","rchi2","rexponential","rgamma","rbeta","rweibull","rweibullph","rpoisson","rbinomial","rnbinomial","rhypergeometric","rigaussian","rlaplace","invnorm");
    /** A function that gives two results for two numbers, or nearly always. */
    private static final Set<String> SPREAD=Set.of("abs","exp","ln","log","log10","ln1p","log1p","expm1","sqrt","invlogit","logit","normal","invnormal","normalden","sin","cos","asin","acos","atan","tan","tanh","asinh","float","double");
    /** ln(0) and ttail(0,t) are missing. */
    private static final Set<String> ABOVE=Set.of("ln","log","log10","logit","invnormal","lngamma","ttail","chi2tail","chi2","t","F","Ftail","invttail","invt","invchi2","invchi2tail","rexponential","rpoisson","rchi2","rgamma","rt","rbeta");
    static boolean chance(Expression e){
        if(e.kind==Kind.NAME||e.kind==Kind.NUMBER)return false;
        Boolean b=e.random;if(b==null)e.random=b=luck(e);return b;
    }
    private static boolean luck(Expression e){
        if(e.kind==Kind.CALL&&CHANCE.contains(e.text))return true;
        if(e.kind==Kind.UNKNOWN)return e.text.indexOf('(')>=0&&!e.text.startsWith("r(")&&!e.text.startsWith("e(")||e.text.indexOf('`')>=0;
        for(Expression x:e.parts)if(chance(x))return true;
        return false;
    }
    /** The same text for a > b and b < a. The answer says whether the condition is turned around. */
    static boolean write(Expression e,boolean truth,StringBuilder b){
        while(e.kind==Kind.NOT){e=e.parts.get(0);truth=!truth;}
        if(e.kind==Kind.COMPARE){
            Expression x=e.parts.get(0),y=e.parts.get(1);String op=e.text;
            if(op.equals("!=")){op="==";truth=!truth;}
            else if(op.equals(">")){Expression z=x;x=y;y=z;op="<";}
            else if(op.equals("<=")){Expression z=x;x=y;y=z;op="<";truth=!truth;}
            else if(op.equals(">=")){op="<";truth=!truth;}
            b.append('(');write(x,b);b.append(op);write(y,b);b.append(')');return truth;
        }
        write(e,b);return truth;
    }
    private static void write(Expression e,StringBuilder b){
        if(e.kind==Kind.NAME||e.kind==Kind.NUMBER){b.append(e.text);return;}
        String t=e.form;if(t==null){StringBuilder c=new StringBuilder();writing(e,c);e.form=t=c.toString();}
        b.append(t);
    }
    private static void writing(Expression e,StringBuilder b){
        if(e.kind==Kind.COMPARE||e.kind==Kind.NOT){StringBuilder c=new StringBuilder();b.append(write(e,true,c)?"":"!").append(c);return;}
        b.append(e.kind==Kind.NAME||e.kind==Kind.NUMBER||e.kind==Kind.UNKNOWN||e.kind==Kind.MISSING?"":e.kind.name()).append(e.kind==Kind.TEXT?e.text.isEmpty()?"~~":e.text.length()>1?"@"+e.text:"@"+e.from:e.text);
        if(!e.parts.isEmpty()){b.append('(');for(Expression x:e.parts){write(x,b);b.append(',');}b.append(')');}
    }

    /** Numbers that a macro holds, and scalars and results, by name. */
    interface Outside {
        Range value(String name);Range result(Expression call);Sample.Column column(String name);Mark mark(String name);
        /** The draws that this number was made from. ? says that it can be any of them. */
        Set<String> draws(String name);
        /** _b[x], _se[x] and the cell M[1,2] of a matrix, or null when nobody knows. */
        Range stored(String cell);
        /** Nothing in the do-file uses this scalar as a variable, so it can be read although nobody knows the variables of the data. */
        boolean alone(String name);
        /** The codes for missing values in the do-file: .a and .b give ab. */
        String codes(String variable,int load);
        /** Those of them that the do-file itself writes, also where any code is thought possible. */
        String written(String variable,int load);
        /** The condition that this number counts, where the data still are the same, or null. */
        Atom counts(Expression number);
        /** The observations that r(mean), or a macro or scalar with this number, was made from, or null. */
        Heap heap(String name);
        /** In forvalues i = 1/`=_N', x[`i'] is always an observation of these data. */
        boolean row(String number,String rows);
        /** The do-file uses this variable as text. */
        boolean text(String variable);
        /** How many times this line can run. */
        double often();
    }
    /** A count, sum or mean of one variable over the observations with this condition. */
    static final class Heap{final Atom in;final String of,kind;Heap(Atom in,String of,String kind){this.in=in;this.of=of;this.kind=kind;}}
    static final Pattern SUB=Pattern.compile("^([A-Za-z_]\\w*)\\[(.*)\\]$",Pattern.DOTALL),LAG=Pattern.compile("^([LFDS])(\\d{0,2})\\.([A-Za-z_]\\w*)$",Pattern.CASE_INSENSITIVE),DATE=Pattern.compile("(?i)^t([dmqyhw])\\(\\s*(?:(\\d{1,2})\\s*([a-z]{3}))?\\s*(\\d{4})(?:[mqhw](\\d{1,2}))?\\s*\\)$");
    static boolean shifts(String s){return s.indexOf('[')>0?s.indexOf(',')<0&&!s.startsWith("_")&&SUB.matcher(s).matches():s.indexOf('.')>0&&LAG.matcher(s).matches();}
    private static final List<String> MONTHS=List.of("jan","feb","mar","apr","may","jun","jul","aug","sep","oct","nov","dec");
    static double number(Expression e){Double x=e.worth;if(x==null)e.worth=x=number(e.text);return x;}
    static double number(String s){
        try{return Double.parseDouble(s);}catch(NumberFormatException e){}
        Matcher m=DATE.matcher(s);if(!m.matches())return Double.NaN;
        int y=Integer.parseInt(m.group(4));char c=Character.toLowerCase(m.group(1).charAt(0));int p=m.group(5)==null?1:Integer.parseInt(m.group(5));
        try{
            if(c=='d')return LocalDate.of(y,MONTHS.indexOf(m.group(3).toLowerCase(Locale.ROOT))+1,Integer.parseInt(m.group(2))).toEpochDay()+3653;
        }catch(RuntimeException e){return Double.NaN;}
        return c=='y'?y:(y-1960)*(c=='m'?12:c=='q'?4:c=='h'?2:52)+p-1;
    }
    /** Some of the observations, and what is known about them. */
    final class View {
        final String row;private final Outside out;private final Map<String,Range> now;private final Said said;private int deep;private boolean split;
        /** What miss() found out about a variable, and the variables it is at work on. */
        private Map<String,Integer> known=new HashMap<>();private Set<String> busy=new HashSet<>();
        /** Answers that stopped at the limit, with the depth of the question. From the same depth or a greater one nobody gets further. */
        private Map<String,int[]> partly=new HashMap<>();
        private void anew(){known.clear();partly.clear();if(!ends.isEmpty())ends.clear();}
        /** Any observation of the group, its first one and its last one, as long as nothing new is known here. */
        private Map<String,View> ends=new HashMap<>();
        /** The variables whose ways are being followed for any(). x[1] can lead back to the same variable, and then its value has to do. */
        private Set<String> around=new HashSet<>();
        /** The data as they were when the answers were found. */
        private Object[] when=new Object[10];
        private boolean moved(){
            Object[] now={vars.changes(),ghosts.changes(),truths,held.size(),sizes.size(),Table.this.n,order,lay,sort,some};boolean other=false;
            for(int i=0;i<now.length;i++)if(when[i]!=now[i]&&!(now[i] instanceof Number&&now[i].equals(when[i]))){when[i]=now[i];other=true;}
            return other;
        }
        /** How many questions one question led to, how deep they are nested, and whether one of them was left open: 1 at the limit, 2 because it led back to itself. */
        private int[] work=new int[3];
        /** The variables that closer() is at work on. */
        private Set<String> near=new HashSet<>();
        private static final int MOST=500;
        View(String row,Outside out){this(row,out,new HashMap<>(),new Said(truths));}
        private View(String row,Outside out,Map<String,Range> now,Said said){this.row=row;this.out=out;this.now=now;this.said=said;}
        Table table(){return Table.this;}
        View copy(){View v=new View(row,out,new HashMap<>(now),said.copy());v.split=split;v.deep=deep;v.work=work;v.near=near;v.around=around;return v;}
        /** The same, if this variable held these numbers. */
        View where(String v,Range r){View w=copy();w.now.put(w.key(v),r);w.anew();return w;}
        /** The same observations, counted in another way. */
        View counted(String r){if(r.equals(row))return this;View v=new View(r,out,now,said);v.split=split;v.deep=deep;v.known=known;v.partly=partly;v.when=when;v.busy=busy;v.work=work;v.near=near;v.ends=ends;v.around=around;return v;}
        /** Any observation. */
        View any(){return any(keys(row));}
        /** Any observation of the group. What is the same in the whole group holds there as well. */
        View any(String k){
            View v=new View(row,out);v.deep=deep;v.work=work;v.split=split;v.around=around;
            for(Map.Entry<String,Range> e:now.entrySet())if(e.getKey().indexOf('@')<0){
                String z=e.getKey();Val x=val(z);if(x==null||(x.same.isEmpty()||!x.same.contains(k)&&!x.same.contains(""))&&!(" "+k+" ").contains(" "+z+" "))continue;
                if(!around.add(z)){v.now.put(z,e.getValue());v.anew();continue;}
                try{v.narrow(z,e.getValue());}finally{around.remove(z);}
            }
            return v;
        }
        View with(Expression e,boolean truth){View v=copy();v.assume(e,truth);return v;}
        View with(List<Atom> all){View v=copy();for(Atom a:all)v.assume(a);v.gapless(all);return v;}
        /** income != . and refused == 0, each from a line of its own, leave no missing value in income if refused is income == .a. */
        private void gapless(List<Atom> all){
            if(all.size()<2)return;Map<String,String> out=new HashMap<>();for(Atom a:all)barred(a.e,a.truth,out);
            for(Map.Entry<String,String> x:out.entrySet())if(x.getValue().length()>1&&miss(x.getKey())!=Range.NEVER){Expression n=Expression.all(x.getKey());if(n!=null&&closes(n,x.getValue()))present(n);}
        }
        /** The flags that say about each of these rows that it is one of them: refused is 1 where income is -9, after gen refused = income == -9. */
        List<Atom> marks(String x){
            List<Atom> out=new ArrayList<>();
            for(String f:vars.mention(x,z->mentions(z,x))){
                if(f.equals(x)||out.size()>=4)continue;Val y=vars.get(f);
                if(y.made!=null){if(y.made.value!=null&&y.made.given==null&&y.made.value.logical()){Boolean b=is(y.made.value);if(b!=null)out.add(new Atom(Expression.all(f),b,row));}continue;}
                Range r=null;for(Way w:y.ways){boolean no=false;for(Atom a:w.all){Boolean b=is(a.e);no|=b!=null&&b!=a.truth;}if(!no)r=r==null?w.value:r.hull(w.value);}
                if(r!=null&&r.point()&&r.miss==Range.NEVER&&!r.text()){Expression e=Expression.all(f+"=="+(r.lo<0?"("+Values.text(r.lo)+")":Values.text(r.lo)));if(e!=null)out.add(new Atom(e,true,row));}
            }
            return out;
        }
        void assume(Atom a){counted(a.row).assume(a.e,a.truth);}
  /** drop if inlist(educ, 98, 99): no educ here is 99. */
  boolean bars(String v,double x){if(!said.isEmpty())for(Atom a:said.ones(v)){Boolean b=a.e.at(v,(char)0,x);if(b!=null&&b!=a.truth)return true;}return false;}
        /** What only this line says about its observations, and not a filter above it. */
        List<Atom> newly(){return new ArrayList<>(said.more.values());}
        List<Atom> exclusions(String input){
            List<Atom> all=newly();
            all.addAll(said.base.ors(Set.of(input),8));
            return all;
        }
        /** An assertion or filter can require an input only in this branch.
         * For example, !missing(x) | y>5 | missing(y) requires x wherever
         * y is present and y>5 is false. Only use facts still held by the table. */
        boolean requiredHere(String input){
            if(!said.base.several||!said.base.names.containsKey(input))return false;
            for(Atom rule:said.base.ors(Set.of(input),8)){
                if(rule.truth&&rule.e.kind==Kind.OR&&onMissing(rule.e,false,input))return true;
            }
            return false;
        }
        /** Would this expression have the requested truth value for every missing code?
         * Prove each required truth value. For !(missing(x) & home==1)
         * to fail, home==1 must be known on the current path or in the table. */
        private boolean onMissing(Expression e,boolean truth,String input){
            if(e.kind==Kind.NOT)return onMissing(e.parts.get(0),!truth,input);
            if(e.kind==Kind.OR||e.kind==Kind.AND){
                boolean one=(e.kind==Kind.OR)==truth;
                for(Expression p:e.parts)if(onMissing(p,truth,input)==one)return one;
                return !one;
            }
            // An explicit missing test must cover the extended codes too.
            if(e.mentions(input))return e.covers(input,truth,true);
            if(e.kind==Kind.CALL&&(e.text.equals("mi")||e.text.equals("missing"))&&e.parts.size()==1){
                Expression x=e.parts.get(0);
                if(x.kind!=Kind.NAME||x.text.startsWith("_"))return false;
                if(said.containsKey(new Atom(e,truth,row).key()))return true;
                if(truth)return false;
                for(Atom a:said.more.values())if(a.e.covers(x.text,!a.truth,true))return true;
                for(Atom a:said.base.single(x.text))if(a.e.covers(x.text,!a.truth,true))return true;
                return false;
            }
            if(e.kind!=Kind.COMPARE)return false;
            Expression a=e.parts.get(0),b=e.parts.get(1);
            if(b.kind==Kind.NAME){Expression x=a;a=b;b=x;}
            if(a.kind!=Kind.NAME||a.text.startsWith("_")||!b.fixed())return false;
            // Signed keys already normalize strictness and reversed inequalities.
            if(said.containsKey(new Atom(e,truth,row).key()))return true;
            if(!e.text.equals("==")&&!e.text.equals("!="))return false;
            Expression flipped=Expression.of(Kind.COMPARE,e.text,List.of(e.parts.get(1),e.parts.get(0)));
            return said.containsKey(new Atom(flipped,truth,row).key());
        }
        /** This view holds the same observations as another one, so they have the same places. */
        void placed(View x){anew();for(Map.Entry<String,Range> e:x.now.entrySet())if(e.getKey().indexOf('@')>0)now.merge(e.getKey(),e.getValue(),(a,b)->a.meet(b));}
        /** The variables about which this view says more than the data. */
        Set<String> told(){Set<String> s=new HashSet<>();for(String k:now.keySet())if(k.indexOf('@')<0)s.add(k);return s;}
        private String key(String v){return v.equals("_n")||v.equals("_N")?v+"@"+row:v;}
        /** The data were sorted in another way since this count of a group was made. The number is still the same. */
        private String since(String size){String now=Table.this.row(keys(size));return now.equals(size)||!current(size)||!current(now)?null:now;}
        Val val(String v){return Table.this.val(v);}
        private Range base(String key){
            Range h=held.isEmpty()||key.indexOf('@')<0?null:held.get(key);if(h!=null)return h;
            if(key.startsWith("_n@"))return Range.of(1,size(key.substring(3)).hi).wholes();
            if(key.startsWith("_N@"))return size(key.substring(3));
            if(key.startsWith("_l@"))return Range.of(0,Range.INF).wholes();
            if(key.equals("_pi"))return Range.at(Math.PI);
            Val x=val(key);if(x!=null)return x.range;
            if(key.equals("e(sample)"))return Range.BIT;
            Range r=out.value(key);return r!=null&&outer(key)?heaped(key,r):usual(key);
        }
        /** After su inc if village==3, an observation with village==3 and an income is one of those in r(mean), so this number is there. */
        private Range heaped(String key,Range r){
            if(r.empty()||r.miss==Range.NEVER&&(r.nonzero()&&r.nil()==Range.NEVER||r.lo<0))return r;
            Heap h=out.heap(key);if(h==null||!holds(h.in))return r;
            if(h.kind.equals("N"))return r.lo<1&&r.hi>=1?r.from(1,false):r;
            if(h.kind.equals("sum")&&r.lo>=0&&r.hi>0){Range x=with(List.of(h.in)).value(h.of);if(x.positive()&&x.nil()==Range.NEVER)r=r.from(0,true);}
            return r.miss(Range.NEVER);
        }
        /** This name can only be a macro or a scalar. */
        private boolean outer(String v){return closed||v.startsWith("doai_num_")||out.alone(v);}
        /** The numbers that this variable can hold here. The missing level is that of the whole variable. */
        Range value(String v){
            String key=key(v);Range r=now.get(key);Val x=val(key);if(r==null)r=base(key);
            // wage < r(r1) & touse: the first part says little about r(r1), and touse says that it is there.
            else if(x==null&&r.miss>Range.NEVER&&key.indexOf('@')<0&&outer(key))r=heaped(key,r);
            if(x!=null&&x.index!=null){
                Range i=now.get("_n@"+x.index.row);
                if(i!=null&&!i.empty())r=r.meet(i.times(Range.at(x.index.b)).plus(Range.at(x.index.a)).plain());
            }
            if(x!=null&&x.size!=null){Range i=now.get("_N@"+x.size);if(i!=null&&!i.empty())r=r.meet(i.plain());String z=since(x.size);if(z!=null){i=now.get("_N@"+z);if(i!=null&&!i.empty())r=r.meet(i.plain());}}
            return r;
        }
        int miss(String v){
            Range r=value(v);if(r.miss==Range.NEVER)return r.miss;
            Val x=val(v);if((x==null||x.facts.isEmpty())&&said.pairs(v).isEmpty())return r.miss;
            if(work[1]==0){work[0]=0;if(moved())anew();}
            Integer k=known.get(v);if(k!=null)return k;
            int[] p=partly.get(v);if(p!=null&&p[0]<=deep){work[2]|=1;return Math.min(p[1],r.miss);}
            int[] total=WORK.get();
            // Beyond what ordinary do-files need, every new question may lead to fewer others.
            int most=total[1]<total[4]?MOST:(int)Math.max(12,(long)MOST*total[4]/total[1]/4);
            if(deep>30||work[0]>=most){work[2]|=1;return r.miss;}total[1]++;
            // A proof cannot rest on itself: while x is at work, x counts as unknown.
            if(!busy.add(v)){work[2]|=2;return r.miss;}
            int best=r.miss,open=work[2];deep++;work[0]++;work[1]++;work[2]=0;
            if(x!=null){
                for(Fact f:x.facts)if(f.level<best)best=Math.min(best,level(f));
                if(best>Range.NEVER&&!split&&(x.facts.size()>1||x.facts.size()==1&&!said.isEmpty()))best=Math.min(best,cases(v,x));
            }
            if(best>Range.NEVER&&!said.isEmpty())best=Math.min(best,paired(v));
            deep--;work[1]--;busy.remove(v);
            if(work[2]==0||best==Range.NEVER||busy.isEmpty())known.put(v,best);else if(work[2]==1)partly.put(v,new int[]{deep,best});
            if(busy.isEmpty()||best==Range.NEVER)work[2]=open;else work[2]|=open;
            return best;
        }
        /** Where x <= y holds, x is there if y is. */
        private int paired(String v){
            int best=Range.OPEN;
            for(Atom a:said.pairs(v)){
                Expression p=a.e.parts.get(0),q=a.e.parts.get(1);
                String op=a.truth?a.e.text:opposite(a.e.text);if(q.text.equals(v)){op=turned(op);q=p;}
                if(op.equals("<=")||op.equals("=="))best=Math.min(best,miss(q.text));if(best==Range.NEVER)break;
            }
            return best;
        }
        /** How safe this fact makes its variable here. What is missing only where a whole variable is empty leaves just that doubt. */
        private int level(Fact f){
            // A variable about which nothing is known settles it, before the long questions about the others.
            if(f.all.size()>1)for(Atom a:f.all)if(!a.truth&&a.e.kind==Kind.CALL&&a.e.text.equals("missing")&&a.e.parts.size()==1&&a.e.parts.get(0).kind==Kind.NAME&&lost(a.e.parts.get(0).text)&&!said.containsKey(a.key()))return Range.OPEN;
            int worst=f.level;
            for(Atom a:f.all){
                if(holds(a))continue;
                if(Values.later(a)==1&&waited(a.row)){worst=Math.max(worst,Range.VOID);continue;}
                // Nothing proves that hhsize is not 0, but it would be odd.
                if(a.truth&&a.e.kind==Kind.NAME){Range z=counted(a.row).value(a.e.text);if(!z.empty()&&z.nonzero()&&z.nil()<Range.OPEN){worst=Math.max(worst,z.nil());continue;}}
                int odd=odd(a);if(odd<Range.OPEN){worst=Math.max(worst,odd);continue;}
                if(a.truth||a.e.kind!=Kind.CALL||!a.e.text.equals("missing")||a.e.parts.isEmpty())return Range.OPEN;
                View w=counted(a.row);for(Expression p:a.e.parts){int m=p.kind==Kind.NAME?w.miss(p.text):w.of(p).miss;if(m>=Range.OPEN)return Range.OPEN;worst=Math.max(worst,m);}
            }
            return worst;
        }
        /** m > 0 for the mean wage of a region: only a habit says so. In gen pc = cons/hhsize if hhsize > 0, the do-file itself expects a 0. */
        private int odd(Atom a){
            if(a.e.kind!=Kind.COMPARE||a.e.parts.get(0).kind!=Kind.NAME||a.e.parts.get(1).kind!=Kind.NUMBER||number(a.e.parts.get(1))!=0)return Range.OPEN;
            String v=a.e.parts.get(0).text,op=a.truth?a.e.text:opposite(a.e.text);Range z=counted(a.row).value(v);return z.empty()||z.nil()==Range.NEVER||!z.positive()||!op.equals("!=")&&!op.startsWith(">")?Range.OPEN:z.nil();
        }
        /** by id (year): the observations of this order are counted by year. */
        void clock(){
            String k=keys(row);if(k.isEmpty()){if(!row.equals(Table.this.row(k)))return;}else if(!row.equals(Table.this.row(k)))return;List<String> l=k.isEmpty()?List.of():List.of(k.split(" "));
            if(l.isEmpty()||sort.size()<=l.size()||!sort.subList(0,l.size()).equals(l))return;String t=sort.get(l.size());if((t.equals(time)||TIMES.contains(t))&&!t.equals(clocks.get(row))){clocks=new HashMap<>(clocks);clocks.put(row,t);}
        }
        /** keep if n == 3 left only people with all their rows, and the line looks at the years after a certain one: there is a row before this one.
         * Nothing proves that the data begin just there, so this is a habit. */
        private boolean waited(String r){
            if(!GUESSES||now.isEmpty())return false;String k=keys(r),t;if(r.equals(lag())){k=unit;t=time;}else t=clocks.get(r);
            if(t==null||t.isEmpty()||k.isEmpty()||!r.equals(lag())&&!intact(r,k))return false;Range y=now.get(t);if(y==null||y.empty()||y.miss>Range.VOID||y.lo==-Range.INF)return false;
            Val x=vars.get(t);if(x!=null&&x.range.lo>=y.lo)return false;Range z=size(row(k));if(z.point()&&z.lo>=2)return true;
            for(String v:vars.keySet()){Val c=vars.get(v);String w=c.every!=null?c.every.row:c.size;if(w==null||!keys(w).equals(k)||!intact(w,k))continue;Range n=value(v);if(!n.empty()&&n.miss==Range.NEVER&&n.point()&&n.lo>=2)return true;}
            return false;
        }
        private boolean lost(String v){
            if(v.startsWith("_")||value(v).miss<Range.OPEN)return false;Val x=val(v);return (x==null||x.facts.isEmpty())&&said.pairs(v).isEmpty();
        }
        /** _N > 1 in groups that have been sorted again: their size is the same. */
        private boolean sized(Atom a){
            if(a.row==null||a.row.equals(row)||a.e.kind!=Kind.COMPARE||!a.names.equals(Set.of("_N"))||a.e.parts.get(0).kind!=Kind.NAME||a.e.parts.get(1).kind!=Kind.NUMBER)return false;
            if(!state(a.row).equals(state(row)))return false;String k=keys(a.row),l=keys(row);if(k.equals(l))return true;
            // Two people of the same age in this occupation are two people in the occupation.
            return l.length()>k.length()&&(a.truth?a.e.text.startsWith(">"):a.e.text.startsWith("<"))&&(k.isEmpty()||new HashSet<>(Arrays.asList(l.split(" "))).containsAll(Arrays.asList(k.split(" "))));
        }
        boolean holds(Atom a){WORK.get()[1]++;View w=sized(a)?this:counted(a.row);Boolean b=w.is(a.e);return b!=null&&b==a.truth&&!w.borrowed(a.e);}
        /** The answer for all of these observations, or null. What only the example data of Stata show does not count. */
        Boolean every(Expression e){Boolean b=is(e);return b==null||borrowed(e)?null:b;}
        /** This is true in the example data of Stata, and nothing in the do-file says so. */
        private boolean borrowed(Expression e){
            if(e.kind!=Kind.COMPARE&&e.kind!=Kind.AND&&e.kind!=Kind.OR&&e.kind!=Kind.NOT)return false;
            if(!said.isEmpty()){Atom a=new Atom(e,true,row);String k=a.key();if(said.containsKey(k)||said.containsKey((k.charAt(0)=='+'?"-":"+")+k.substring(1)))return false;}
            if(e.kind!=Kind.COMPARE){for(Expression x:e.parts)if(borrowed(x))return true;return false;}
            Expression a=e.parts.get(0),b=e.parts.get(1);if(a.kind==Kind.MISSING||b.kind==Kind.MISSING||a.kind==Kind.TEXT||b.kind==Kind.TEXT)return false;
            Range x=of(a),y=of(b);return x.lent()&&!x.point()||y.lent()&&!y.point();
        }
        /** m = t/n where n < . holds: n is a count in a byte, so above 100 there is none. */
        private boolean below(Val x,String w){
            Val n=val(w);if(n==null||n.over!=100)return false;
            for(Fact f:x.facts)for(Atom a:f.all)if(a.truth&&a.e.kind==Kind.COMPARE&&a.e.text.equals("<")&&a.e.parts.get(0).kind==Kind.NAME&&a.e.parts.get(0).text.equals(w)&&a.e.parts.get(1).kind==Kind.MISSING)return true;return false;
        }
        /** gen g = 1 if a == 1, then replace g = 2 if a == 2: look at each value that a can have. */
        private int cases(String v,Val x){
            Set<String> names=new LinkedHashSet<>();for(Fact f:x.facts)for(Atom a:f.all)names.addAll(a.names);
            int best=x.facts.size()<2?Range.OPEN:tiled(v,x,names);if(best==Range.NEVER)return best;boolean several=said.several();
            for(String w:names){
                if(w.startsWith("_")&&val(w)==null||w.equals("e(sample)")||w.equals(v))continue;
                List<Atom> also=said.ones(w);if(also.isEmpty())also=null;
                if(also==null&&x.facts.size()<2)continue;
                Range r=value(w);double[] few=r.whole||val(w)==null?null:val(w).few;if(few==null&&(!r.whole||r.count()>40||r.count()*x.facts.size()>400)||few!=null&&few.length*x.facts.size()>400)continue;int m=miss(w);if(m==Range.VOID&&below(x,w))m=Range.OPEN;
                int worst=Range.NEVER,most=few==null?(int)(r.hi-r.lo)+1:few.length;
                for(int q=0;q<most&&worst<best;q++){double p=few==null?r.lo+q:few[q];if(few!=null&&(p<r.lo||p>r.hi)||ruled(also,w,Range.at(p)))continue;View e=copy();e.split=true;e.narrow(w,few!=null?Range.at(p):r.from(p,false).to(p,false).miss(Range.NEVER));int k=e.miss(v);if(k>Range.NEVER&&several)k=Math.min(k,e.sides(v,x,names));worst=Math.max(worst,k);}
                if(m>Range.NEVER&&worst<best&&!ruled(also,w,Range.NONE)){View e=copy();e.split=true;e.narrow(w,Range.NONE);worst=Math.max(worst,Math.min(m,e.miss(v)));}
                best=Math.min(best,worst);
            }
            return best==Range.NEVER?best:Math.min(best,sides(v,x,names));
        }
        /** The pieces of a text that date() reads: the words that stand in the do-file, the numbers, and the texts that nobody can see. */
        /** A single exactly stored integer written with all eight digits. A
         * float can change the last day into an invalid date. Accept only
         * a proved value after storage, with no other observations possible. */
        private boolean calendarDigits(Expression text){
            Expression x=Moments.digitSource(text);
            if(x==null)return false;
            if(x.kind!=Kind.NUMBER&&x.kind!=Kind.NAME)return false;
            Range r=of(x);
            // Check what survived assignment, including float rounding.
            return r.point()&&r.miss==Range.NEVER&&Moments.calendarDay(r.lo)!=null;
        }
        private boolean pieces(Expression e,List<Spoken.Piece> l,int depth){
            if(depth>6||l.size()>24)return false;
            switch(e.kind){
                case TEXT:{String w=Values.literal(e.text);l.add(w==null?Spoken.Piece.unseen(Range.NEVER):Spoken.Piece.words(w));return true;}
                case SUM:{if(!e.text.equals("+"))return false;for(Expression x:e.parts)if(!pieces(x,l,depth+1))return false;return true;}
                case NAME:{
                    Val x=val(e.text);Expression y=x!=null&&x.made!=null&&x.made.given==null&&!x.made.names.contains(e.text)?x.made.value:null;
                    if(y!=null&&(y.kind==Kind.SUM&&y.text.equals("+")||y.kind==Kind.CALL&&(TELLS.contains(y.text)||y.text.equals("concat")))){int n=l.size();if(pieces(y,l,depth+1))return true;while(l.size()>n)l.remove(l.size()-1);}
                    l.add(Spoken.Piece.unseen(Math.max(dumb(e.text,x),of(e).miss)));return true;
                }
                case CALL:{
                    int n=e.parts.size();if(n==0)return false;Expression x=e.parts.get(0);
                    if(e.text.equals("string")||e.text.equals("strofreal")){
                        Expression how=n>1?e.parts.get(1):null;String w=how==null||how.kind!=Kind.TEXT?null:Values.literal(how.text);
                        if(how!=null&&(w==null||!Rx.matches(w,"%-?0?\\d*(?:\\.0)?[fg]c?|%-?\\d+\\.\\d+g"))){l.add(Spoken.Piece.unseen(of(x).miss));return true;}
                        if(w!=null&&garbled(w,years(x))){l.add(Spoken.Piece.unseen(Range.OPEN));return true;}
                        int size=0;if(w!=null&&w.startsWith("%0"))for(int i=2;i<w.length()&&Character.isDigit(w.charAt(i));i++)size=size*10+w.charAt(i)-'0';
                        l.add(Spoken.Piece.number(years(x),size,fed(x,0),!draws(x).isEmpty()));return true;
                    }
                    if(e.text.equals("concat")){
                        // egen s = concat(year month day), punct("-")
                        Expression between=e.parts.get(n-1);if(between.kind!=Kind.TEXT)return false;String w=Values.literal(between.text);
                        for(int k=0;k<n-1;k++){if(k>0)l.add(w==null?Spoken.Piece.unseen(Range.NEVER):Spoken.Piece.words(w));l.add(Spoken.Piece.number(years(e.parts.get(k)),0,fed(e.parts.get(k),0),!draws(e.parts.get(k)).isEmpty()));}
                        return true;
                    }
                    if(!TELLS.contains(e.text))return false;
                    int from=l.size();if(!pieces(x,l,depth+1))return false;if(!CUTS.contains(e.text))return true;
                    int worst=Range.NEVER;while(l.size()>from){worst=Math.max(worst,l.get(l.size()-1).level);l.remove(l.size()-1);}
                    l.add(Spoken.Piece.unseen(worst));return true;
                }
                default:return false;
            }
        }
        /** drop if day == "n/a", after replace day = "n/a" if day == "": every text that is left can be read. */
        private int dumb(String v,Val x){
            if(x==null||x.dumb==Range.NEVER)return Range.NEVER;
            for(Atom a:said.ones(v))if(a.e.kind==Kind.COMPARE&&(a.truth?a.e.text:opposite(a.e.text)).equals("!="))for(Expression y:a.e.parts){String w=y.kind==Kind.TEXT?Values.literal(y.text):null;if(w!=null&&!w.isEmpty()&&!Values.numeral(w))return Range.NEVER;}
            return x.dumb;
        }
        /** This number depends on what is in the data. The month of a day is another matter: it runs from 1 to 12 in any data. */
        private boolean fed(Expression e,int depth){
            if(depth>8)return true;
            switch(e.kind){
                case NAME:{Val x=val(e.text);if(e.text.startsWith("_"))return false;if(x==null||filed(e.text))return true;if(!x.draws.isEmpty())return false;return x.made==null||x.made.value==null||x.made.names.contains(e.text)||fed(x.made.value,depth+1);}
                case UNKNOWN:return true;
                case CALL:if(PARTS.contains(e.text))return false;
                default:for(Expression x:e.parts)if(fed(x,depth+1))return true;return false;
            }
        }
        /** gen g = 1 if x <= 2000, then g = 2 if inrange(x, 2000, 4000) and g = 3 if x > 4000: every number falls into one of them. */
        private int tiled(String v,Val x,Set<String> names){
            int best=Range.OPEN;Map<String,List<Fact>> of=new HashMap<>();
            for(Fact f:x.facts){
                if(f.level>Range.NEVER||f.all.isEmpty())continue;
                for(String w:f.all.get(0).names){boolean one=true;for(int k=1;k<f.all.size()&&one;k++)one=f.all.get(k).names.contains(w);if(one)of.computeIfAbsent(w,k->new ArrayList<>(2)).add(f);}
            }
            for(String w:names){
                List<Fact> all=of.get(w);if(all==null||all.size()<2||w.startsWith("_")||w.equals("e(sample)")||w.equals(v))continue;
                TreeSet<Double> at=new TreeSet<>();for(Fact f:all)for(Atom a:f.all)limits(a.e,at);
                if(at.isEmpty()||at.size()>60)continue;
                Range r=value(w);if(r.text()||r.empty())continue;double lo=r.lent()?Double.NEGATIVE_INFINITY:r.lo,hi=r.lent()?Double.POSITIVE_INFINITY:r.hi;
                List<Double> l=new ArrayList<>(at),p=new ArrayList<>(l);p.add(l.get(0)-1);p.add(l.get(l.size()-1)+1);if(!Double.isInfinite(lo))p.add(lo);if(!Double.isInfinite(hi))p.add(hi);
                for(int k=1;k<l.size();k++){double a=l.get(k-1),b=l.get(k),mid=(a+b)/2;if(!r.whole)p.add(mid);else if(Math.floor(a)+1<b)p.add(Math.floor(a)+1);}
                boolean whole=true;for(double q:p)if(q>=lo&&q<=hi&&!(r.whole&&q!=Math.rint(q)))whole&=falls(all,w,(char)0,q);
                if(!whole)continue;int m=miss(w);if(m==Range.VOID&&below(x,w))m=Range.OPEN;if(m==Range.NEVER||falls(all,w,'.',0)&&falls(all,w,'a',0)&&falls(all,w,'z',0))return Range.NEVER;best=Math.min(best,m);
            }
            return best;
        }
        private boolean falls(List<Fact> all,String w,char code,double q){
            for(Fact f:all){boolean yes=true;for(Atom a:f.all){Boolean b=a.e.at(w,code,q);yes&=b!=null&&b==a.truth;}if(yes)return true;}
            return false;
        }
        private void limits(Expression e,Set<Double> out){if(e.kind==Kind.NUMBER||e.kind==Kind.NEGATE){double x=number(e);if(!Double.isNaN(x))out.add(x);return;}for(Expression x:e.parts)limits(x,out);}
        /** Where !missing(a) | !missing(b) holds, look at each of the two. Where one fact asks for a condition and another one for its opposite, look at both sides. */
        private int sides(String v,Val x,Set<String> names){
            int best=Range.OPEN;List<List<Atom>> all=new ArrayList<>();
            for(Atom a:said.either(names,4)){List<Atom> l=new ArrayList<>();for(Expression p:a.e.parts)l.add(new Atom(p,a.truth,a.row));all.add(l);}
            if(x.facts.size()>1){
                Set<String> seen=new HashSet<>();int n=0;
                for(Fact f:x.facts)for(Atom b:f.all)for(Atom a:pieces(b)){
                    String k=a.key(),o=(k.charAt(0)=='+'?"-":"+")+k.substring(1);
                    if(seen.contains(o)&&!seen.contains(k)&&n<3&&!said.containsKey(k)&&!said.containsKey(o)){n++;all.add(List.of(a,new Atom(a.e,!a.truth,a.row)));}
                    seen.add(k);
                }
            }
            for(List<Atom> l:all){
                int worst=Range.NEVER;for(Atom a:l){View e=copy();e.split=true;e.assume(a);worst=Math.max(worst,e.miss(v));if(worst>=best)break;}
                best=Math.min(best,worst);if(best==Range.NEVER)break;
            }
            return best;
        }
        private String signed(double x){String t=Values.text(x);return t.startsWith("-")?"("+t+")":t;}
        /** x > 5 & x < . are two conditions. */
        private List<Atom> pieces(Atom a){
            if(a.truth&&a.e.kind==Kind.CALL&&a.e.text.equals("inrange")&&a.e.parts.size()==3&&a.e.parts.get(0).kind==Kind.NAME&&!a.e.parts.get(0).text.startsWith("_")){
                // inrange(x, 2000, 4000) is x >= 2000 & x <= 4000, and a missing value as the upper limit is no limit.
                String x=a.e.parts.get(0).text;double lo=number(a.e.parts.get(1)),hi=number(a.e.parts.get(2));Expression q=a.e.parts.get(2),one=Double.isNaN(lo)?null:Expression.all(x+">="+signed(lo)),two=q.kind==Kind.MISSING?Expression.all("missing("+x+")"):Double.isNaN(hi)?null:Expression.all(x+"<="+signed(hi));
                if(one!=null&&two!=null)return List.of(new Atom(one,true,a.row),new Atom(two,q.kind!=Kind.MISSING,a.row));
            }
            if(a.e.kind!=(a.truth?Kind.AND:Kind.OR)||a.e.parts.size()>6)return List.of(a);
            List<Atom> l=new ArrayList<>();for(Expression p:a.e.parts){boolean no=p.kind==Kind.NOT;l.add(new Atom(no?p.parts.get(0):p,a.truth!=no,a.row));}return l;
        }
        /** After keep if inlist(g,1,3), g is not 2. */
        private boolean ruled(List<Atom> all,String w,Range r){
            if(all==null)return false;View t=new View(row,out,new HashMap<>(),new Said(Truths.NONE));t.deep=deep;t.work=work;t.now.put(w,r);
            for(Atom a:all){Boolean b=t.is(a.e);if(b!=null&&b!=a.truth)return true;}
            return false;
        }
        /** x and x[`i'] are the same in `i'. */
        private boolean own(Expression x,Expression y){
            if(x.kind!=Kind.NAME||y.kind!=Kind.UNKNOWN||said.isEmpty()||!y.text.startsWith(x.text+"["))return false;Matcher m=SUB.matcher(y.text);if(!m.matches()||!m.group(1).equals(x.text)||!m.group(2).startsWith("doai_num_"))return false;
            Expression e=Expression.all("inrange(_n,"+m.group(2)+","+m.group(2)+")");return e!=null&&said.containsKey(new Atom(e,true,row).key());
        }
        /** How far x[_n-1] reaches: is there always an observation? */
        private int reach(Expression i){
            Range size=value("_N");
            if(i.kind==Kind.NAME&&(i.text.equals("_n")||i.text.equals("_N")||i.text.startsWith("doai_num_")&&out.row(i.text,rows)))return Range.NEVER;
            if(i.kind==Kind.NUMBER){double k=number(i);return k==1||k>=1&&k<=size.lo?Range.NEVER:Range.OPEN;}
            if(i.kind==Kind.SUM&&i.parts.get(1).kind==Kind.NUMBER){
                double k=number(i.parts.get(1));String s=i.parts.get(0).text;if(i.text.equals("+"))k=-k;
                if(i.parts.get(0).kind==Kind.NAME&&s.equals("_n"))return k>=0?value("_n").lo>k?Range.NEVER:k==1&&waited(row)?Range.VOID:Range.OPEN:left().lo>=-k?Range.NEVER:Range.OPEN;
                if(i.parts.get(0).kind==Kind.NAME&&s.equals("_N"))return k>=0&&size.lo>k?Range.NEVER:Range.OPEN;
            }
            if(amid(i,Math.max(1,size.lo)))return Range.NEVER;
            Range r=of(i);return r.miss==Range.NEVER&&r.lo>=1&&r.hi<=size.lo?Range.NEVER:Range.OPEN;
        }
        /** x[ceil(_N/2)]: the middle one of the group, and it always has one. */
        private boolean amid(Expression i,double from){
            for(double k=from;k<=1e7;k=k<from+400?k+1:Math.ceil(k*1.7)){double x=placed(i,k);if(Double.isNaN(x)||x<1||x>=k+1)return false;}return true;
        }
        private double placed(Expression e,double k){
            double a=e.parts.isEmpty()?0:placed(e.parts.get(0),k),b=e.parts.size()<2?0:placed(e.parts.get(1),k);
            switch(e.kind){
                case NUMBER:return number(e);
                case NAME:return e.text.equals("_N")?k:Double.NaN;
                case NEGATE:return -a;
                case SUM:return e.text.equals("-")?a-b:a+b;
                case PRODUCT:return a*b;
                case QUOTIENT:return a/b;
                case CALL:switch(e.text){case "ceil":return e.parts.size()==1?Math.ceil(a):Double.NaN;case "floor":return e.parts.size()==1?Math.floor(a):Double.NaN;case "int":case "trunc":return e.parts.size()==1?a<0?Math.ceil(a):Math.floor(a):Double.NaN;
                    case "round":return e.parts.size()==1?Math.floor(a+.5):Double.NaN;case "max":return e.parts.size()==2?Math.max(a,b):Double.NaN;case "min":return e.parts.size()==2?Math.min(a,b):Double.NaN;default:return Double.NaN;}
                default:return Double.NaN;
            }
        }
        private Range left(){Range r=now.get("_l@"+row);return r==null?base("_l@"):r;}
        /** What the observations with a lag are counted by: the panel, or the time alone. */
        String lag(){
            Val t=vars.get(time);
            if(t!=null&&t.index!=null&&t.index.b==1&&current(t.index.row)&&keys(t.index.row).equals(unit))return t.index.row;
            return "lag:"+unit+"|"+time+"."+rows;
        }
        /** The view of the observation that x[1], x[_N] or x[_n-1] reads. */
        private Range element(String v,Expression i){
            // by id: gen before = x[_n-1], and then drop if x >= .: nobody knows what was in the row that is gone.
            if(!(i.kind==Kind.NAME&&i.text.equals("_n"))&&!intact(row,keys(row)))return Range.ANY;
            View e;
            if(i.kind==Kind.NAME&&i.text.equals("_n"))e=this;
            else{
                boolean first=i.kind==Kind.NUMBER&&number(i)==1,last=i.kind==Kind.NAME&&i.text.equals("_N");String at=(first?"1\t":last?"_N\t":"\t")+row;
                e=ends.get(at);if(e==null){e=any();if(first)e=e.with(FIRST,true).end(true);else if(last)e=e.with(LAST,true).end(false);ends.put(at,e);}
            }
            Range r=e.value(v).miss(e.miss(v)).share(0).own(false);
            // gen c = sum(income), and then c/c[_N]: the last one is the total, as in egen t = total(income).
            if(SUMS&&!sliced&&i.kind==Kind.NAME&&i.text.equals("_N")&&row.startsWith("|")&&!r.nonzero()){Val x=val(v);if(x!=null&&x.made!=null&&x.made.given==null&&x.made.value!=null&&row.equals(x.made.row)&&x.made.value.kind==Kind.CALL&&x.made.value.text.equals("sum")&&x.made.value.parts.size()==1&&!(picked&&of(x.made.value.parts.get(0)).miss!=Range.NEVER)&&Values.came(x.made.value.parts.get(0),Table.this,0))r=r.filled(true).nil(Range.VOID);}
            // Every observation of the group reads the same one.
            return r;
        }
        /** What this expression gives in the drawn copies, or null. */
        Sample.Column drawn(Expression e,Expression where,String name){return drawn(null,e,where,name,0);}
        /** how is 0 for a new variable, 1 for new values in some rows, 2 where each row reads the one above. */
        Sample.Column drawn(Sample.Column old,Expression e,Expression where,String name,int how){
            if(lay==null||e==null||coded(e)||where!=null&&coded(where))return null;
            List<Sample.Column> by=List.of();String k=keys(row);
            if(places(e)||where!=null&&places(where)){
                if(!k.isEmpty()){List<String> l=List.of(k.split(" "));if(!row.equals(Table.this.row(k))||sort.size()<l.size()||!sort.subList(0,l.size()).equals(l))return null;by=cols(l);}
                else if(!row.equals(Table.this.row("")))return null;
            }
            Sample s=lay.sample();return how==0?s.of(lay,e,where,this::column,by,name):how==1?s.changed(lay,old,e,where,this::column,by,name):s.run(lay,old,e,where,this::column,by,name);
        }
        /** x == . is false for .a, and the drawn copies know only one kind of missing value. */
        private boolean coded(Expression e){
            if(e.kind==Kind.COMPARE&&!e.text.equals("<")&&!e.text.equals(">=")){
                Expression a=e.parts.get(0),b=e.parts.get(1);if(a.kind==Kind.MISSING){Expression x=a;a=b;b=x;}
                if(b.kind==Kind.MISSING&&coded(a,""))return true;
            }
            for(Expression x:e.parts)if(coded(x))return true;
            return false;
        }
        private boolean places(Expression e){
            if(e.kind==Kind.NAME)return e.text.equals("_n")||e.text.equals("_N");
            if(e.kind==Kind.UNKNOWN)return SUB.matcher(e.text).matches();
            if(e.kind==Kind.CALL&&e.text.equals("sum"))return true;
            for(Expression x:e.parts)if(places(x))return true;
            return false;
        }
        private Sample.Column column(String v){
            if(v.equals("<unit>"))return unit.isEmpty()?null:col(unit);
            if(v.equals("<time>"))return time.isEmpty()||!unit.isEmpty()&&col(unit)==null?null:col(time);
            return Table.this.val(v)!=null?col(v):v.startsWith("r(")||outer(v)?out.column(v):null;
        }
        /** by id (z): the first observation holds the lowest z of the id, the last one the highest. */
        private View end(boolean first){
            String by=keys(row);List<String> k=by.isEmpty()?List.of():List.of(by.split(" "));
            if(some.isEmpty()||!row.endsWith("|"+order)||sort.size()<=k.size()||!sort.subList(0,k.size()).equals(k))return this;
            String z=sort.get(k.size());Range r=some.get(by+"|"+z),x=value(z);if(r==null)return this;
            // An empty text comes before all others. So it is the last one that is there, where the group has any.
            if(x.text()||r.text()){if(!first&&r.miss==Range.NEVER&&miss(z)!=Range.NEVER)narrow(z,x.miss(Range.NEVER));return this;}
            // The missing values stand at the end of the group, and there is a number before them.
            if(first&&r.miss==Range.NEVER&&miss(z)!=Range.NEVER){x=x.miss(Range.NEVER);if(r.hi<x.hi&&x.lo<=r.hi)x=x.meet(Range.of(-Range.INF,r.hi));narrow(z,x);}
            if(x.miss!=Range.NEVER)return this;
            if(first?x.lo==r.hi:x.hi==r.lo)narrow(z,x.meet(r));
            return this;
        }
        private Range leaf(String s){
            Matcher m=SUB.matcher(s);
            if(m.matches()&&(m.group(1).equals("_b")||m.group(1).equals("_coef")||m.group(1).equals("_se")||m.group(2).indexOf(',')>0&&val(m.group(1))==null)){Range r=out.stored(s);if(r!=null)return r;}
            if(m.matches()&&!m.group(1).startsWith("_")){
                Expression i=Expression.all(m.group(2));if(i==null)return Range.ANY;
                if(val(m.group(1))==null&&(closed||lacks.contains(m.group(1))||outer(m.group(1))))return Range.ANY;
                return element(m.group(1),i).open(reach(i));
            }
            m=LAG.matcher(s);
            if(m.matches()){
                Val x=val(m.group(3));if(x==null&&(closed||lacks.contains(m.group(3)))||time.isEmpty()||!intact(row,unit))return Range.ANY;
                char c=Character.toUpperCase(m.group(1).charAt(0));double k=m.group(2).isEmpty()?1:Double.parseDouble(m.group(2));
                View o=any(unit);Range r=o.value(m.group(3)).miss(o.miss(m.group(3)));if(k==0)return r;
                boolean there=c=='F'?counted(lag()).left().lo>=k:counted(lag()).value("_n").lo>k;
                Range y=r.open(there?Range.NEVER:k==1&&c!='F'&&waited(lag())?Range.VOID:Range.OPEN);
                // D.x is x - L.x, and a line can ask for these two.
                if(c=='D'&&k==1){boolean back=false;for(String t:List.of("L.","L1.","l.","l1."))back|=told(t+m.group(3));if(back)return value(m.group(3)).miss(miss(m.group(3))).plus(r.miss(Range.NEVER).negate()).smooth(false);}
                return c=='L'||c=='F'?y:c=='S'&&k==0?y:r.plus(y.negate()).smooth(false);
            }

            if(s.startsWith("r(")||s.startsWith("e(")||s.startsWith("el("))return Range.KNOWN.miss(Range.RARE);
            return Range.ANY;
        }
        private Range shifted(String s){
            Range r=leaf(s);if(r.text())r=Range.KNOWN.miss(r.miss);if(r.miss>Range.NEVER&&shifts(s)&&told(s))r=r.miss(Range.NEVER);
            // L.x > 0 stands in the same line.
            if(!said.isEmpty()&&!r.nonzero()&&shifts(s)){Expression e=Expression.all(s);if(e!=null&&said.containsKey(new Atom(e,true,row).key()))r=r.without(0);}
            return r;
        }
        /** exp(800) is too large for Stata, and exp(800) > 5 is true all the same. In 1/(1+exp(x)) or 1-exp(x), the missing value stands for a small number, and then the test goes wrong. */
        private Range sunk(Range r,Expression e){return r.miss==Range.VOID&&soars(e,0)?r.miss(Range.RARE):r;}
        private boolean soars(Expression e,int depth){
            if(depth>8)return false;if(e.kind==Kind.CALL&&e.text.equals("exp")&&e.parts.size()==1){Range a=of(e.parts.get(0));if(a.hi>709&&!a.bounded()&&Values.raw(e.parts.get(0),Table.this,0)&&!logs(e.parts.get(0),0))return true;}
            for(Expression x:e.parts)if(soars(x,depth+1))return true;return false;
        }
        /** The numbers that an expression can give here. */
        Range of(Expression e){
            switch(e.kind){
                case NUMBER:{double x=number(e);return Double.isNaN(x)?Range.KNOWN:Range.at(x);}
                case MISSING:return Range.NONE;
                case TEXT:return Range.KNOWN;
                case NAME:{Range r=value(e.text);return (r.text()?Range.KNOWN:r).miss(miss(e.text));}
                case UNKNOWN:return shifted(e.text);
                case COMPARE:case AND:case OR:case NOT:{Boolean b=is(e);return b!=null?Range.at(b?1:0):Range.BIT.share(e.kind==Kind.COMPARE?share(e):0);}
                case NEGATE:return sunk(of(e.parts.get(0)).negate(),e.parts.get(0));
                case SUM:{
                    Range a=of(e.parts.get(0)),b=of(e.parts.get(1));if(!e.text.equals("-"))return apart(e,a.plus(b));
                    Range r=sunk(apart(e,a.plus(b.negate())),e.parts.get(1));int up=over(e.parts.get(0),e.parts.get(1)),down=up>0?0:over(e.parts.get(1),e.parts.get(0));
                    if(up>2||down>2)return (up>0?r.from(0,true):r.to(0,true)).nil(Range.VOID);
                    return up>0?r.from(0,up>1):down>0?r.to(0,down>1):r;
                }
                case PRODUCT:{Range r=apart(e,product(e));for(int k=0;k<2&&r.miss==Range.VOID;k++)if(of(e.parts.get(1-k)).lo<0)r=sunk(r,e.parts.get(k));return r;}
                case QUOTIENT:{
                    Expression a=e.parts.get(0),b=e.parts.get(1);Range r=apart(e,of(a).over(divisor(b)));
                    // exp(x)/(1+exp(x)) is nearly 1 where exp(x) is too large.
                    if(b.kind==Kind.SUM&&!b.text.equals("-"))for(int k=0;k<2;k++)if(b.parts.get(k).kind==Kind.NUMBER&&Values.twin(a,b.parts.get(1-k)))return r;
                    return sunk(r,b);
                }
                case POWER:return apart(e,power(of(e.parts.get(0)),of(e.parts.get(1))));
                default:return call(e);
            }
        }
        private Mark mark(Expression e){
            if(e.kind==Kind.NAME){Val x=val(e.text);return x!=null?x.mark:outer(e.text)?out.mark(e.text):null;}
            return e.kind==Kind.CALL&&e.text.equals("r")&&e.parts.size()==1?out.mark("r("+e.parts.get(0).text+")"):null;
        }
        /** The 75th percentile is not below the 25th, and the maximum is above the minimum unless all values are alike. 0: nobody knows. 1: not below. 2: above. */
        private int over(Expression x,Expression y){
            Mark a=mark(x),b=mark(y);if(a==null&&b==null)return 0;
            if(a==null||b==null){
                // No value of x is below the lowest one.
                Mark m=a==null?b:a;Expression z=a==null?x:y;Val v=z.kind==Kind.NAME?val(z.text):null;
                return v!=null&&!v.far&&m.of==v.born&&m.of!=0&&within.contains(m.rows)&&m.kind.equals(a==null?"min":"max")?1:0;
            }
            if(!a.pool(b))return 0;
            double p=a.rank(),q=b.rank();
            if(p<0||q<0)return a.kind.equals("mean")&&q==0||b.kind.equals("mean")&&p==100?a.gap>0?2:1:0;
            return p<q?0:p-q>=100&&a.gap>0||p-q>=25&&a.gap>1?2:p-q>=100&&a.vary&&b.vary?3:1;
        }
        /** x - x is 0 although x comes from a continuous distribution, and so can x - the mean of x be. x - x*runiform() has a draw of its own. */
        private Range apart(Expression e,Range r){
            if(!r.smooth&&!r.own)return r;
            Expression p=e.parts.get(0),q=e.parts.get(1);if(!common(draws(p),draws(q)))return r;
            // x - r(min) is 0 in one observation, and yet no two observations have the same value.
            Set<String> f=free(e);if(f.isEmpty())return r.own&&!common(draws(p,false),draws(q,false))?r.smooth(false).own(true):r.smooth(false);
            for(String x:f)if(!x.endsWith("~"))return r;
            return r.own(false);
        }
        /** The draws behind a value. *12 stands for the random function at place 12 of the text. */
        Set<String> draws(Expression e){return draws(e,true);}
        private Set<String> draws(Expression e,boolean outside){
            Set<String> names=new HashSet<>(),all=Set.of();read(e,names);
            for(String n:names){Val x=val(n);if(x!=null)all=union(all,x.draws);else if(outside&&outer(n))all=union(all,out.draws(n));}
            Set<String> own=new HashSet<>();calls(e,own);if(outside)numbers(e,own);return union(all,own);
        }
        /** r(min), scalar(a), _b[x] and M[1,2] */
        private void numbers(Expression e,Set<String> all){
            if(e.kind==Kind.CALL&&e.parts.size()==1&&(e.text.equals("r")||e.text.equals("e"))){String k=e.parts.get(0).text;if(!k.equals("sample"))all.addAll(out.draws(e.text+"("+k+")"));return;}
            if(e.kind==Kind.CALL&&e.parts.size()==1&&e.text.equals("scalar")&&e.parts.get(0).kind==Kind.NAME)all.addAll(out.draws(e.parts.get(0).text));
            if(e.kind==Kind.UNKNOWN){Matcher m=SUB.matcher(e.text);if(m.matches()&&val(m.group(1))==null)all.addAll(out.draws(e.text));}
            for(Expression x:e.parts)numbers(x,all);
        }
        private boolean common(Set<String> a,Set<String> b){
            if(a.isEmpty()||b.isEmpty())return false;if(a.contains("?")||b.contains("?"))return true;
            for(String x:b)if(a.contains(x))return true;
            return false;
        }
        private void calls(Expression e,Set<String> out){if(e.kind==Kind.CALL&&CHANCE.contains(e.text))out.add("*"+e.from);for(Expression x:e.parts)calls(x,out);}
        /** The draws that move this value whatever the others give. */
        Set<String> free(Expression e){
            switch(e.kind){
                case NAME:{
                    Val x=val(e.text);if(x==null||!x.range.smooth)return Set.of();
                    Set<String> f=x.free!=null?x.free:x.draws;if(x.range.own||f.isEmpty())return f;
                    Set<String> s=new HashSet<>();for(String k:f)s.add(k.endsWith("~")?k:k+"~");return s;
                }
                case UNKNOWN:{Matcher m=SUB.matcher(e.text);Expression x=m.matches()?Expression.all(m.group(1)):null;if(x==null||x.kind!=Kind.NAME)return Set.of();Set<String> s=new HashSet<>();for(String k:free(x))s.add(k.endsWith("~")?k:k+"~");return s;}
                case NEGATE:return free(e.parts.get(0));
                case SUM:return union(rest(e,0),rest(e,1));
                case PRODUCT:case QUOTIENT:{
                    Set<String> a=of(e.parts.get(1)).nonzero()?rest(e,0):Set.of(),b=of(e.parts.get(0)).nonzero()?rest(e,1):Set.of();return union(a,b);
                }
                case POWER:{Range b=of(e.parts.get(1));return b.point()&&b.nonzero()?free(e.parts.get(0)):Set.of();}
                case CALL:
                    if(CHANCE.contains(e.text))return called(e).smooth?Set.of("*"+e.from):Set.of();
                    return SPREAD.contains(e.text)&&e.parts.size()==1?free(e.parts.get(0)):Set.of();
                default:return Set.of();
            }
        }
        /** The free draws of one part that the other part does not read. */
        private Set<String> rest(Expression e,int k){
            Set<String> f=free(e.parts.get(k)),d=f.isEmpty()?f:draws(e.parts.get(1-k));if(f.isEmpty()||d.isEmpty())return f;if(d.contains("?"))return Set.of();
            Set<String> s=new HashSet<>();for(String x:f)if(!d.contains(x.endsWith("~")?x.substring(0,x.length()-1):x))s.add(x);return s;
        }
        /** x*x is not below 0. */
        private Range product(Expression e){
            Range a=of(e.parts.get(0)),b=of(e.parts.get(1)),r=a.times(b);
            return a.lo<0&&e.parts.get(0).kind==Kind.NAME&&e.parts.get(1).kind==Kind.NAME&&e.parts.get(0).text.equals(e.parts.get(1).text)?r.from(0,a.nonzero()):r;
        }
        /** runiform() < .3 is 1 in 3 of 10 observations. */
        private double share(Expression e){
            Range a=of(e.parts.get(0)),b=of(e.parts.get(1));
            // gen treat = runiform() < .5, and then treat == 1: each of its values has this share at least.
            if(a.share>0&&a.whole&&a.miss==Range.NEVER&&a.bounded()&&b.point()&&b.miss==Range.NEVER&&a.count()<1000){
                boolean in=b.whole&&b.lo>=a.lo&&b.lo<=a.hi;
                switch(e.text){case "==":return in?a.share:0;case "!=":return in&&a.count()<2?0:a.share;case "<":return a.lo<b.lo?a.share:0;case "<=":return a.lo<=b.lo?a.share:0;case ">":return a.hi>b.lo?a.share:0;case ">=":return a.hi>=b.lo?a.share:0;default:return 0;}
            }
            if(!e.text.startsWith("<")&&!e.text.startsWith(">"))return 0;
            if(a.share==0&&drew(e.parts.get(0)))a=Range.of(0,1).smooth(true).share(1);if(b.share==0&&drew(e.parts.get(1)))b=Range.of(0,1).smooth(true).share(1);
            if(b.share>0&&b.smooth&&a.point()){Range c=a;a=b;b=c;}
            if(!(a.share>0&&a.smooth&&b.point()&&a.bounded()))return 0;
            double p=(b.lo-a.lo)/(a.hi-a.lo);return Math.max(0,a.share*Math.min(p,1-p));
        }
        private Range power(Range a,Range b){
            if(a.empty()||b.empty())return Range.NONE;
            int m=Math.max(a.miss,b.miss);
            // (-2)^3 and 0^0 have a result. (-2)^.5 and 0^-1 have none.
            boolean whole=b.point()&&b.whole,fine=a.positive()||b.whole&&(b.lo>=0||a.nonzero())||a.lo>=0&&b.lo>=0;
            boolean tiny=false;if(!fine)m=Math.max(m,a.hi<0||a.bounded()&&b.bounded()?Range.OPEN:Range.RARE);else if(a.lent()&&!whole)m=Math.max(m,Range.RARE);if(b.lo<0)m=Math.max(m,a.nil());
            Range r;
            if(a.lo>=0){
                double[] c={Math.pow(a.lo,b.lo),Math.pow(a.lo,b.hi),Math.pow(a.hi,b.lo),Math.pow(a.hi,b.hi)};
                double low=Range.INF,high=0;for(double x:c){if(Double.isNaN(x)){low=0;high=Range.INF;continue;}low=Math.min(low,x);high=Math.max(high,x);}
                if(a.lo<=1&&a.hi>=1){low=Math.min(low,1);high=Math.max(high,1);}
                if(high>8.9e307&&a.bounded()&&b.bounded()&&!(a.lo==0&&b.lo<0))m=Range.OPEN;
                // (1/40)^40 is too small for Stata to store, so it becomes 0.
                if(a.lo>0&&!b.point()&&low<1e-37){tiny=true;low=0;}
                r=Range.of(low,high);
            }else{
                // (-10)^35 is too large to store.
                double top=Math.max(-a.lo,a.hi),high=b.lo>=0&&a.bounded()&&b.bounded()?Math.max(1,Math.pow(top,b.hi)):Range.INF;if(high>8.9e307&&a.bounded()&&b.bounded()&&b.lo>=0)m=Range.OPEN;
                // (-1)^k is 1 or -1.
                if(a.point()&&a.lo==-1)high=1;
                r=whole&&b.lo%2==0?Range.of(0,b.lo==2?Math.max(a.lo*a.lo,a.hi*a.hi):high):Range.of(-high,high);
            }
            if(b.whole&&a.whole&&(b.lo>=0||a.point()&&Math.abs(a.lo)==1))r=r.wholes();
            if(a.nonzero()&&!tiny)r=r.filled(true).nil(a.nil());
            return r.smooth(a.smooth&&b.point()&&b.nonzero()||b.smooth&&a.positive()&&!(a.point()&&a.lo==1)).miss(m);
        }
        /** The years that came with the data are years, and not 18 or 20181. */
        private Range years(Expression e){
            // mdy(9, 1, year(born) - 1): nobody is born in the year 100.
            if(e.kind==Kind.SUM&&e.parts.size()==2)for(int j=0;j<2;j++){
                Expression o=e.parts.get(1-j),y=e.parts.get(j);if(o.kind!=Kind.NUMBER||j==1&&e.text.equals("-"))continue;double c=number(o);if(c!=Math.rint(c)||c>900)continue;
                Range a=y.kind==Kind.CALL?y.text.equals("year")?of(y):null:y.kind==Kind.NAME?years(y):null;
                if(a!=null&&!a.empty()&&(a.lo==100||a.lo==1000)&&a.hi==9999)return Range.of(1000,9000).wholes().plus(Range.at(e.text.equals("-")?-c:c)).miss(a.miss);
            }
            Range r=of(e);if(!HABITS||e.kind!=Kind.NAME||!TIMES.contains(e.text)||!filed(e.text)||r.empty()||r.hi<1000||r.lo>9999)return r;
            return Range.of(Math.max(r.lo,1000),Math.min(r.hi,9999)).wholes().miss(Math.max(r.miss,Range.VOID));
        }
        /** Is this the year that came with the data? */
        boolean aged(Expression e){return HABITS&&e.kind==Kind.NAME&&TIMES.contains(e.text)&&filed(e.text);}
        private int worst(Expression e){int m=Range.NEVER;for(Expression x:e.parts)m=Math.max(m,of(x).miss);return m;}
        private static final double BIG=6;
        /** The chance of one draw that no longer counts. With the number of rows known, no row has such a draw in 997 of 1,000 runs. */
        private double rare(){double k=Table.this.n.hi*out.often();return k>=1&&k<=1e7?Math.max(1e-9,.003/k):1e-9;}
        /** The number of standard deviations that a normal draw stays within, for the chance above. */
        private double far(){
            double p=rare(),a=3,b=BIG;if(p<=1e-9)return BIG;
            for(int i=0;i<40;i++){double z=(a+b)/2,t=Math.exp(-z*z/2)/(z*2.5066282746310002)*(1-1/(z*z)+3/Math.pow(z,4));if(t>p)a=z;else b=z;}
            return b;
        }
        /** 40 draws on average leave no room for a 0, and 2 do. */
        private double fewest(double mean){
            if(!(mean>0))return 0;if(mean>600)return Math.max(0,Math.floor(mean-12*Math.sqrt(mean)));
            double q=Math.exp(-mean),t=q;int k=0;while(t<1e-9&&k<mean)t+=q*=mean/++k;return k==0&&t<rare()?1:k;
        }
        /** The same for the number of hits in n tries. */
        private double fewest(double n,double p){
            if(!(n>=1&&p>0)||p>=1)return p>=1&&n>=1?Math.floor(n):0;n=Math.floor(n);double mean=n*p;
            if(n>2000||n*Math.log1p(-p)<-600)return Math.max(0,Math.floor(mean-12*Math.sqrt(mean*(1-p))));
            double q=Math.exp(n*Math.log1p(-p)),t=q;int k=0;while(t<1e-9&&k<mean){q*=(n-k)/(k+1)*p/(1-p);t+=q;k++;}return k==0&&t<rare()?1:k;
        }
        /** A result only for some numbers: ln() needs one above 0. */
        /** Stata draws only for parameters in these limits. Where nobody knows how near to 0 a positive number comes, it counts as inside. */
        /** The number of a firm or a person. An empty text would come first in a sorted list, and a name can be empty. */
        private boolean numeric(String v){Range r=value(v);return filed(v)&&!r.text()&&(r.whole||r.lo>-Range.INF||r.hi<Range.INF||v.equals(unit)||v.equals(time)||IDS.matcher(v).matches());}
    // 4*mu with mu=runiform() lies between 0 and 4, so it is below 1 in a quarter of the rows.
        private boolean within(Range x,double lo,double hi){return x.positive()&&!(x.lo>0&&x.lo<lo&&!x.whole)&&!(x.hi<Range.INF&&x.hi>hi)&&!(x.smooth&&x.hi<Range.INF&&(lo-x.lo)/(x.hi-x.lo)>=1e-3);}
    /** mdy(month, day, year) with numbers from the data: a 13th month is possible there, and nothing in the do-file says so. */
        private int only(boolean fine,Range x,int m,Expression e){
            if(!fine&&draws(e).isEmpty())for(Expression y:e.parts)if(fed(y,0))return Math.max(m,Range.RARE);
            return only(fine,x,m);
        }
        private int only(boolean fine,Range x,int m){return fine?x.lent()?Math.max(m,Range.RARE):m:Math.max(m,x.bounded()||x.whole||x.lo==0||x.hi==0?Range.OPEN:Range.RARE);}
        private Range call(Expression e){
            Range r=called(e);if(ABOVE.contains(e.text))for(Expression x:e.parts){int l=of(x).nil();if(l>r.miss)r=r.miss(l);}
            return r.smooth&&CHANCE.contains(e.text)?r.own(true):r;
        }
        /** ln(x + sqrt(x^2 + 1)): the sum is above 0 for every x, and only below minus ten million do the digits of a computer no longer show it. Gives the range of x, or null. */
        private Range arsinh(Expression e){
            if(e.kind!=Kind.SUM||!e.text.equals("+")||e.parts.size()!=2)return null;
            for(int k=0;k<2;k++){
                Expression x=e.parts.get(k),g=e.parts.get(1-k),in=null;if(x.kind!=Kind.NAME)continue;
                if(g.kind==Kind.CALL&&g.text.equals("sqrt")&&g.parts.size()==1)in=g.parts.get(0);else if(g.kind==Kind.POWER&&g.parts.size()==2){Range r=of(g.parts.get(1));if(r.point()&&r.lo==.5)in=g.parts.get(0);}
                if(in==null||in.kind!=Kind.SUM||!in.text.equals("+")||in.parts.size()!=2)continue;
                for(int j=0;j<2;j++){
                    Expression two=in.parts.get(j),one=in.parts.get(1-j);if(one.kind!=Kind.NUMBER||number(one)<=0)continue;
                    boolean square=(two.kind==Kind.POWER&&two.parts.size()==2&&two.parts.get(1).kind==Kind.NUMBER&&number(two.parts.get(1))==2||two.kind==Kind.PRODUCT&&two.parts.size()==2&&two.parts.get(1).kind==Kind.NAME&&two.parts.get(1).text.equals(x.text))&&two.parts.get(0).kind==Kind.NAME&&two.parts.get(0).text.equals(x.text);
                    if(square)return of(x);
                }
            }
            return null;
        }
        /** A finite number can be outside the calendar. An open bound on a loaded
         * column alone says nothing about the dates it actually holds. */
        private boolean badDay(Expression input,Range r){
            if(r.empty()||r.text()||r.lo>=Moments.FIRST_DAY&&r.hi<Moments.AFTER_LAST_DAY)return false;
            if(r.hi<Moments.FIRST_DAY||r.lo>=Moments.AFTER_LAST_DAY)return true;
            if(input.kind!=Kind.NAME)return false;
            String name=input.text;Val x=val(name);if(x==null)return false;
            double[] dates=Table.this.cells(name);
            if(dates!=null)for(double day:dates)
                if(Moments.outsideDay(day)&&!r.meet(Range.at(day)).empty()&&!bars(name,day))return true;
            if(x.ways.isEmpty()||deep>20||!near.add(name))return false;
            deep++;
            try{
                writes:for(Way w:x.ways){
                    Range day=w.value;
                    if(!day.point()||day.text()||!Moments.outsideDay(day.lo)||day.meet(r).empty()||bars(name,day.lo))continue;
                    // A later assignment can replace the bad value on exactly these rows.
                    for(Atom a:w.all){
                        View v=counted(a.row);Boolean held=v.is(a.e);
                        if(held!=null&&held!=a.truth&&!v.borrowed(a.e))continue writes;
                        Atom opposite=new Atom(a.e,!a.truth,a.row);
                        for(Atom b:w.all)if(opposite.same(b))continue writes;
                    }
                    return true;
                }
                return false;
            }finally{deep--;near.remove(name);}
        }
        private Range called(Expression e){
            List<Expression> p=e.parts;int n=p.size();String f=e.text;
            Range a=n>0&&!f.equals("e")&&!f.equals("r")?of(p.get(0)):Range.KNOWN,b=n>1?of(p.get(1)):null;int m=a.miss;
            // A millisecond count used as a day can give a plausible date near the epoch or be outside the calendar.
            if(n==1&&Moments.DAILY.contains(f)&&(moment(p.get(0))||
                (Moments.FROM_DAY.contains(f)?badDay(p.get(0),a):!f.equals("wofd")&&a.lo>2936549&&!Double.isInfinite(a.lo))))return Range.ANY;
            // Somebody is typing, and the second number is still to come.
            if(b==null&&TWO.contains(f))return Range.ANY;
            if(n==1&&!a.empty()&&!a.positive()&&p.get(0).kind==Kind.NAME&&(f.equals("ln")||f.equals("log")||f.equals("log10")||f.equals("sqrt"))&&full(p.get(0).text))a=a.from(0,true).nil(Range.VOID);
            if(!said.isEmpty()&&n==1&&!a.positive()&&(f.equals("ln")||f.equals("log")||f.equals("log10")||f.equals("sqrt")||f.equals("logit")))a=stated(p.get(0),a);
            switch(f){
                case "abs":return a.abs();
                case "int":case "trunc":return a.steps(x->x<0?Math.ceil(x):Math.floor(x),a.share>0&&a.smooth&&(a.lo>=0||a.hi<=0));
                case "floor":return a.steps(Math::floor,a.share>0&&a.smooth);
                case "ceil":return a.steps(Math::ceil,a.share>0&&a.smooth);
                case "round":{
                    // round(2.5) is 3, and round(-2.5) is -2.
                    if(b==null){Range r=a.steps(x->Math.floor(x+.5),false);return a.share>0&&a.smooth&&r.count()<200?r.share(.4/r.count()):r;}
                    if(!b.point()||b.lo<=0)return Range.KNOWN.miss(Math.max(m,b.miss));
                    double y=b.lo;Range r=a.rising(x->Math.floor(x/y+.5)*y,false).miss(m);return b.whole?r.wholes():r;
                }
                case "sign":return Range.of(a.hi<0?-1:a.lo>0?1:a.lo<0?-1:0,a.lo>0?1:a.hi<0?-1:a.hi>0?1:0).wholes().miss(m);
                case "float":return n==1?a.asFloat(-Range.FLOAT_INPUT_MAX):Range.ANY;
                case "double":return a;
                case "mod":{
                    m=Math.max(m,b.miss);if(!b.positive())m=only(false,b,m);
                    Range r=Range.of(0,b.hi).miss(m);if(b.hi<Range.INF)r=r.to(b.hi,true);
                    if(a.whole&&b.whole)r=r.wholes();
                    return b.point()&&b.whole&&a.whole&&line(p.get(0))!=null?r.share(.9/b.lo):r;
                }
                // Stata cannot hold exp(710). A difference of logarithms does not come near it, though nothing proves that.
                // Where it is too large, the true value is above every number, so x > 5 is right for it as well.
                // exp(wage) is too large for Stata as soon as somebody earns 800. exp(lnwage) and exp(xb) are not.
            case "exp":{int l=n>0&&a.hi>709&&!a.bounded()&&!logs(p.get(0),0)&&Values.huge(p.get(0),this)?Range.OPEN:a.hi>709?a.bounded()&&!(HABITS&&n>0&&logs(p.get(0),0))?only(false,a,m):Math.max(m,Range.VOID):m;Range r=a.rising(Math::exp,true).miss(l);return a.lo>=-87.3?r.meet(Range.PLUS):r;}
                case "ln":case "log":{Range x=n==1?arsinh(p.get(0)):null;if(x!=null)return Range.KNOWN.miss(Math.max(m,x.lo>=-1e7?Range.NEVER:Range.VOID));return a.hi<=0?Range.NONE:a.rising(y->y<=0?-Range.INF:Math.log(y),true).miss(only(a.positive(),a,m));}
                case "log10":return a.hi<=0?Range.NONE:a.rising(x->x<=0?-Range.INF:Math.log10(x),true).miss(only(a.positive(),a,m));
                case "ln1p":case "log1p":return a.hi<=-1?Range.NONE:a.rising(x->x<=-1?-Range.INF:Math.log1p(x),true).miss(only(a.lo>-1,a,m));
                case "expm1":return a.rising(Math::expm1,true).miss(a.hi>709?only(false,a,m):m);
                case "sqrt":return a.hi<0?Range.NONE:a.rising(x->x<=0?0:Math.sqrt(x),true).miss(only(a.lo>=0,a,m));
                // invlogit(40) is 1.
                case "invlogit":return a.rising(x->1/(1+Math.exp(-x)),true).from(0,a.lo>=-85).to(1,a.hi<=16);
                case "logit":return a.rising(x->x<=0?-Range.INF:x>=1?Range.INF:Math.log(x/(1-x)),true).miss(only(a.positive()&&(a.hi<1||a.hi==1&&a.below),a,m));
                case "normal":return a.rising(Table::cdf,true).from(0,a.lo>=-13).to(1,a.hi<=BIG);
                case "normalden":{for(Range x:b==null?List.<Range>of():List.of(n>2?of(p.get(2)):b)){m=Math.max(m,x.miss);if(!x.positive())m=only(false,x,m);}return Range.PLUS.miss(Math.max(m,b==null?0:b.miss)).to(b==null?.4:Range.INF,false).smooth(a.smooth);}
                case "invnormal":return a.rising(x->x<=0?-38:x>=1?38:quantile(x),true).miss(only(a.positive()&&(a.hi<1||a.hi==1&&a.below),a,m));
                case "sin":return wave(a,0).miss(m);case "cos":return wave(a,Math.PI/2).miss(m);
                case "asin":return a.rising(x->Math.asin(Math.max(-1,Math.min(1,x))),true).miss(only(a.lo>=-1&&a.hi<=1,a,m));
                case "acos":return Range.of(0,3.2).smooth(a.smooth).miss(only(a.lo>=-1&&a.hi<=1,a,m));
                case "atan":case "tanh":return Range.of(-1.6,1.6).smooth(a.smooth).miss(m);
                case "asinh":return a.rising(x->Double.isInfinite(x)?x:Math.signum(x)*Math.log(Math.abs(x)+Math.sqrt(x*x+1)),true);
                case "tan":return Range.KNOWN.smooth(a.smooth).miss(m);
                case "lnfactorial":return Range.of(0,Range.INF).miss(only(a.whole&&a.lo>=0,a,m));
                case "lngamma":return Range.KNOWN.miss(only(a.positive(),a,m));
                case "comb":return Range.of(0,Range.INF).miss(only(a.whole&&b.whole&&a.lo>=0&&b.lo>=0&&b.hi<=a.lo,a,Math.max(m,b.miss)));
                // clip(x, 0, 10) moves x into these limits.
                case "clip":{if(n!=3)return Range.ANY;Range x=of(p.get(0)),lo=of(p.get(1)),hi=of(p.get(2));if(x.empty())return x;double bottom=lo.miss==Range.NEVER?lo.lo:-Range.INF,top=hi.miss==Range.NEVER?hi.hi:Range.INF;return Range.of(Math.max(bottom,Math.min(x.lo,top)),Math.min(top,Math.max(x.hi,bottom))).miss(lo.miss==Range.NEVER&&hi.miss==Range.NEVER&&lo.hi<=hi.lo?x.miss:Range.OPEN);}
                case "max":case "min":{
                    if(n<2)return Range.ANY;
                    boolean top=f.equals("max");Range r=null;int least=Range.OPEN;
                    for(Expression x:p){
                        Range c=of(x);least=Math.min(least,c.miss);if(c.empty())continue;
                        if(r==null){r=c;continue;}
                        Range h=r.hull(c);boolean both=r.miss==Range.NEVER&&c.miss==Range.NEVER;
                        // Where one of the two is missing, the other one counts.
                        if(top){if(c.miss==Range.NEVER&&c.lo>=r.lo||both)h=c.lo>r.lo?h.from(c.lo,c.above):r.lo>c.lo?h.from(r.lo,r.above):h;else if(r.miss==Range.NEVER)h=h.from(r.lo,r.above);}
                        else{if(c.miss==Range.NEVER&&c.hi<=r.hi||both)h=c.hi<r.hi?h.to(c.hi,c.below):r.hi<c.hi?h.to(r.hi,r.below):h;else if(r.miss==Range.NEVER)h=h.to(r.hi,r.below);}
                        r=h.miss(Math.min(r.miss,c.miss));
                    }
                    return r==null?Range.NONE:r.miss(least).share(0);
                }
                case "cond":{
                    if(n<3)return Range.ANY;
                    // cond(x,a,b,c) gives c where x is missing.
                    if(n>3){int l=of(p.get(0)).miss;if(l!=Range.NEVER){Range x=with(p.get(0),true).of(p.get(1)).hull(with(p.get(0),false).of(p.get(2))),y=of(p.get(3));return x.hull(y).miss(Math.max(x.miss,Math.min(l,y.miss)));}}
                    Boolean t=is(p.get(0));Range x=Boolean.FALSE.equals(t)?null:with(p.get(0),true).of(p.get(1)),y=Boolean.TRUE.equals(t)?null:with(p.get(0),false).of(p.get(2));
                    if(x==null)return y;if(y==null)return x;
                    Range r=x.hull(y);double s=share(p.get(0),0);
                    return x.point()&&y.point()&&s>0&&r.count()==2?r.share(s):r;
                }
                case "string":case "strofreal":return Range.KNOWN;
                // Upper case or lower case: the text has as many letters as before.
                case "upper":case "lower":case "proper":case "strupper":case "strlower":case "strproper":case "ustrupper":case "ustrlower":if(n>0&&(p.get(0).kind==Kind.TEXT&&!p.get(0).text.isEmpty()||of(p.get(0)).miss==Range.NEVER))return Range.KNOWN;return Range.ANY;
                // gen s = "2020-0" + string(m) + "-10", then date(s, "YMD"): the do-file writes the dates itself, from numbers that are always there.
                case "date":case "daily":case "monthly":case "quarterly":case "weekly":case "halfyearly":case "yearly":case "clock":case "Clock":{
                    Val typed=n>1&&p.get(0).kind==Kind.NAME?val(p.get(0).text):null;String mask=n<2||p.get(1).kind!=Kind.TEXT?null:Values.literal(p.get(1).text);
                    if(n==2&&(f.equals("daily")||f.equals("date"))&&"YMD".equals(mask)
                        &&calendarDigits(p.get(0)))return Range.KNOWN.wholes();
                    if(typed!=null&&typed.typedIn!=null&&mask!=null){
                        int worst=of(p.get(0)).miss;for(String w:typed.typedIn)worst=Math.max(worst,Spoken.level(f,List.of(Spoken.Piece.words(w)),mask,n>2));return worst==Range.OPEN?Range.ANY:Range.KNOWN.wholes().miss(worst);
                    }
                    List<Spoken.Piece> l=new ArrayList<>();if(n<2||!pieces(p.get(0),l,0))return Range.ANY;
                    int k=Spoken.level(f,l,mask,n>2);return k==Range.OPEN?Range.ANY:Range.KNOWN.wholes().miss(k);
                }
                case "mdyhms":{
                    if(n!=6)return Range.ANY;Range y=years(p.get(2)),h=of(p.get(3)),k=of(p.get(4)),q=of(p.get(5));
                    boolean fine=a.lo>=1&&a.hi<=12&&b.lo>=1&&(b.hi<=28||b.point()&&a.point()&&b.lo<=(a.lo==2?28:a.lo==4||a.lo==6||a.lo==9||a.lo==11?30:31))&&y.lo>=100&&y.hi<=9999&&h.lo>=0&&h.hi<24&&k.lo>=0&&k.hi<60&&q.lo>=0&&q.hi<60;
                    return Range.KNOWN.miss(only(fine,a,Math.max(worst(e),y.miss),e));
                }
                // Somebody asked whether this text is a number.
                // real(regexs(1)) if regexm(s, "^([0-9]+)"): the part in brackets is a number.
                // real(string(x)) is there where x is.
                case "real":if(n==1&&p.get(0).kind==Kind.NAME){Val x=val(p.get(0).text);if(x!=null&&x.digits)return Range.KNOWN;}if(n==1&&p.get(0).kind==Kind.CALL&&Set.of("string","strofreal").contains(p.get(0).text)&&p.get(0).parts.size()==1)return Range.KNOWN.miss(of(p.get(0).parts.get(0)).miss);
                    if(n==1&&p.get(0).kind==Kind.CALL&&p.get(0).text.equals("regexs")&&p.get(0).parts.size()==2)return (p.get(0).parts.get(1).text.equals("1")?Range.KNOWN:Range.of(0,Range.INF)).miss(Range.VOID);return n==1&&p.get(0).kind==Kind.NAME&&told("real("+p.get(0).text+")")?Range.KNOWN:Range.ANY;
                case "missing":case "mi":case "inlist":case "inrange":case "regexm":case "regexmatch":case "strmatch":case "ustrregexm":{Boolean t=is(e);return t!=null?Range.at(t?1:0):Range.BIT;}
                case "strlen":case "ustrlen":case "udstrlen":case "length":case "strpos":case "ustrpos":case "strrpos":case "ustrrpos":case "wordcount":case "ustrwordcount":return Range.of(0,Range.INF).wholes();
                case "sum":{Range r=a.empty()?Range.at(0):a.lo>=0?Range.of(0,Range.INF):Range.KNOWN;if(a.miss==Range.NEVER&&a.positive())r=r.from(0,true);if(a.lo>0&&a.miss==Range.NEVER)r=r.from(a.lo,a.above);r=r.miss(Range.NEVER);return a.whole?r.wholes():r;}
                case "year":{Range r=a.bounded()&&Math.abs(a.lo)<3e6&&Math.abs(a.hi)<3e6?Range.of(year(a.lo),year(a.hi)):Range.of(100,9999);r=r.wholes().miss(m);return a.share>0&&a.hi-a.lo>=700?r:r;}
                case "month":return part(1,12,a,m);case "day":return part(1,31,a,m);case "dow":return part(0,6,a,m);case "doy":return part(1,366,a,m);case "quarter":return part(1,4,a,m);case "week":return part(1,52,a,m);case "halfyear":return part(1,2,a,m);
                case "hh":case "hhC":return part(0,23,a,m);case "mm":case "ss":case "mmC":case "ssC":return part(0,60,a,m);
                case "mofd":return days(a,x->(year(x)-1960)*12+LocalDate.ofEpochDay((long)x-3653).getMonthValue()-1,m);
                case "qofd":return days(a,x->(year(x)-1960)*4+(LocalDate.ofEpochDay((long)x-3653).getMonthValue()-1)/3,m);
                case "yofd":return days(a,Table::year,m);
                case "dofm":return first(a,1,m);case "dofq":return first(a,3,m);case "dofh":return first(a,6,m);
                case "dofy":return a.lo>=100&&a.hi<=9999?first(a.plus(Range.at(-1960)),12,m):Range.KNOWN.wholes().miss(a.bounded()?only(false,a,m):m);
                case "wofd":case "hofd":case "dofw":case "dofc":case "cofd":case "dofC":case "cofC":case "Cofc":case "Cofd":return Range.KNOWN.wholes().miss(m);
                case "hours":case "minutes":case "seconds":case "msofhours":case "msofminutes":case "msofseconds":{
                    // (stop - start)/msofhours(1) divides by 3600000.
                    if(n==1&&a.point()&&m==Range.NEVER&&Math.abs(a.lo)<1e9){double k=f.endsWith("hours")?3600000:f.endsWith("minutes")?60000:1000;return Range.at(f.startsWith("ms")?a.lo*k:a.lo/k);}
                    return n==1?Range.KNOWN.miss(m):Range.ANY;
                }
                // reldif(., .) is 0, and with one of the two there is no result.
                case "reldif":return n==2?Range.of(0,Range.INF).miss(worst(e)):Range.ANY;
                case "today":case "now":return n==0?Range.ROW:Range.ANY;
                case "isleapyear":return n==1?Range.BIT.miss(m):Range.ANY;
                case "daysinmonth":return n==1?Range.of(28,31).wholes().miss(m):Range.ANY;case "firstdayofmonth":case "lastdayofmonth":return n==1?Range.KNOWN.wholes().miss(m):Range.ANY;
                // dhms(d,25,0,0) has no result.
                case "dhms":case "hms":{int k=f.equals("hms")?0:1;if(n!=k+3)return Range.ANY;Range x=of(p.get(k)),y=of(p.get(k+1)),z=of(p.get(k+2));boolean fine=x.lo>=0&&x.hi<24&&y.lo>=0&&y.hi<60&&z.lo>=0&&z.hi<60;return Range.KNOWN.miss(only(fine,x,worst(e),e));}
                case "datediff":case "datediff_frac":case "clockdiff":case "clockdiff_frac":return n==3&&p.get(2).kind==Kind.TEXT?(f.endsWith("c")?Range.KNOWN:Range.KNOWN.wholes()).miss(Math.max(m,b.miss)):Range.ANY;
                // Nobody has an age on a day before the birthday.
                case "age":case "age_frac":{if(n<2)return Range.ANY;Expression late=p.get(0).kind==Kind.NAME&&p.get(1).kind==Kind.NAME?Expression.all(p.get(1).text+">="+p.get(0).text):null;boolean fine=late!=null&&Boolean.TRUE.equals(is(late))||a.bounded()&&b.bounded()&&a.hi<=b.lo&&a.lo>-6e5&&b.hi<2.9e6;Range r=Range.of(0,Range.INF);return (f.equals("age")?r.wholes():r).miss(only(fine,a,worst(e)));}
                case "mdy":{int l=worst(e);if(n!=3)return Range.ANY;Range y=years(p.get(2));l=Math.max(l,y.miss);boolean fine=a.lo>=1&&a.hi<=12&&b.lo>=1&&(b.hi<=28||b.point()&&a.point()&&b.lo<=(a.lo==2?28:a.lo==4||a.lo==6||a.lo==9||a.lo==11?30:31))&&y.lo>=100&&y.hi<=9999;
                    Range r=fine?Range.of(LocalDate.of((int)y.lo,1,1).toEpochDay()+3653,LocalDate.of((int)y.hi,12,31).toEpochDay()+3653).wholes():Range.KNOWN.wholes();return r.miss(only(fine,a,l,e));}
                case "ym":case "yq":case "yh":case "yw":{int l=worst(e);if(n!=2)return Range.ANY;a=years(p.get(0));l=Math.max(l,a.miss);int k=f.equals("ym")?12:f.equals("yq")?4:f.equals("yh")?2:52;boolean fine=b.lo>=1&&b.hi<=k&&a.lo>=100&&a.hi<=9999;return a.plus(Range.at(-1960)).times(Range.at(k)).plus(b).plus(Range.at(-1)).share(0).miss(only(fine,b,l,e));}
                case "runiform":case "uniform":if(n==0)return Range.between(0,1).share(1);if(n!=2)return Range.ANY;if(a.empty()||b.empty())return Range.NONE;return (a.hi<b.lo?Range.between(a.lo,b.hi):Range.of(Math.min(a.lo,b.hi),Math.max(a.lo,b.hi))).share(a.point()&&b.point()?1:0).miss(only(a.hi<=b.lo,a,worst(e)));
                case "runiformint":{if(n!=2)return Range.ANY;if(a.empty()||b.empty())return Range.NONE;Range r=Range.of(Math.min(a.lo,b.hi),Math.max(a.lo,b.hi)).wholes();return (a.point()&&b.point()&&r.count()<200?r.share(1/r.count()):r).miss(only(a.hi<=b.lo,a,worst(e)));}
                case "rnormal":{
                    if(n==0)return Range.between(-BIG,BIG);
                    Range s=b==null?Range.at(1):b;m=Math.max(m,s.miss);if(a.empty()||s.empty())return Range.NONE;
                    double top=Math.max(0,s.hi),low=a.lo-BIG*top,high=a.hi+BIG*top,z=low<0&&a.lo>3*top||high>0&&a.hi<-3*top?far():BIG;
                    // rnormal(50,10) is above 0 in every row of a small data set.
                    if(low<0&&a.lo-z*top>0)low=a.lo-z*top;if(high>0&&a.hi+z*top<0)high=a.hi+z*top;
                    return (s.positive()?Range.between(low,high):Range.of(low,high)).miss(only(s.lo>=0,s,m));
                }
                case "rlogistic":{Range s=n==0?Range.at(1):n==1?a:b;m=n==0?0:worst(e);if(a.empty()||s.empty())return Range.NONE;if(!s.positive())return Range.KNOWN.miss(only(false,s,m));return (n==2?Range.between(a.lo-40*s.hi,a.hi+40*s.hi):Range.between(-40*s.hi,40*s.hi)).miss(m);}
                case "rt":return Range.KNOWN.smooth(true).miss(only(within(a,1,9e15),a,m));
                case "rcauchy":return Range.KNOWN.smooth(true).miss(worst(e));
                case "rchi2":return Range.PLUS.smooth(true).miss(only(within(a,2e-4,2e8),a,m));
                case "rexponential":return Range.PLUS.smooth(true).to(a.hi*50,false).miss(only(a.positive(),a,m));
                case "rgamma":return Range.PLUS.smooth(true).to((a.hi*10+60)*b.hi,false).miss(only(within(a,1e-4,1e8)&&b.positive(),within(a,1e-4,1e8)?b:a,worst(e)));
                case "rbeta":return Range.between(0,1).miss(only(within(a,.05,1e5)&&within(b,.15,1e5),within(a,.05,1e5)?b:a,worst(e)));
                case "rweibull":{Range r=Range.PLUS.smooth(true);if(!within(a,.01,1e6))m=only(false,a,m);for(Expression x:p.subList(0,Math.min(n,2)))m=only(of(x).positive(),of(x),m);if(n==3&&b!=null)return (of(p.get(2)).lo>=0?r:Range.KNOWN.smooth(true)).miss(Math.max(m,worst(e)));return r.miss(Math.max(m,worst(e)));}
                case "rpoisson":{double top=a.hi+12*Math.sqrt(a.hi)+30;return Range.of(Math.min(top,fewest(a.lo)),top).wholes().miss(only(a.lo>=1e-6,a,m));}
                case "rbinomial":{if(n!=2)return Range.ANY;boolean fine=a.lo>=1&&b.lo>=1e-8&&b.hi<=1-1e-8||a.lo>=1&&b.smooth&&b.lo>=0&&b.hi<=1;double top=Math.max(0,a.hi),low=Math.min(top,fewest(a.lo,b.lo));if(!Double.isInfinite(top))top=Math.max(low,top-fewest(top,1-b.hi));return Range.of(low,top).wholes().share(a.point()&&a.lo==1?Math.max(0,Math.min(b.lo,1-b.hi)):0).miss(only(fine,a.lo>=1?b:a,worst(e)));}
                case "rnbinomial":return Range.of(0,Range.INF).wholes().miss(only(a.lo>=.1&&b.lo>0&&b.hi<1,a,worst(e)));
                // recode(x, 10, 5, 20): the limits have to go up.
                case "irecode":for(int i=1;i+1<n;i++)if(of(p.get(i)).lo>of(p.get(i+1)).hi)return Range.ANY;return Range.of(0,n-1).wholes().miss(worst(e));
                // recode(score, wt, 50) has no result where wt is above 50.
                case "recode":{if(n<2)return Range.ANY;for(int i=1;i+1<n;i++){if(over(p.get(i+1),p.get(i))>0)continue;Range x=of(p.get(i)),y=of(p.get(i+1));if(x.lo>y.hi||x.hi>y.lo&&(p.get(i).kind==Kind.NAME&&val(p.get(i).text)!=null||p.get(i+1).kind==Kind.NAME&&val(p.get(i+1).text)!=null))return Range.ANY;}Range r=b;for(int i=2;i<n;i++)r=r.hull(of(p.get(i)));return r.miss(worst(e));}
                case "autocode":{Range x=n==4?of(p.get(2)):Range.ANY,y=n==4?of(p.get(3)):Range.ANY;return (x.point()&&y.point()&&x.lo<y.lo?Range.of(x.lo,y.lo):Range.KNOWN).miss(worst(e));}
                case "e":if(n==1&&p.get(0).text.equals("sample")){Boolean t=is(e);return t!=null?Range.at(t?1:0):Range.BIT;}return out.result(e);
                case "r":return n==1?heaped("r("+p.get(0).text+")",out.result(e)):out.result(e);
                case "scalar":{Range r=n==1?out.value(p.get(0).text):null;return r==null?Range.KNOWN.miss(Range.RARE):heaped(p.get(0).text,r);}
                case "ttail":case "chi2tail":case "chi2":case "t":return Range.of(0,1).smooth(b!=null&&b.smooth).miss(b==null?Range.OPEN:only(a.positive(),a,worst(e)));
                case "F":case "Ftail":return Range.of(0,1).miss(n!=3?Range.OPEN:only(a.positive()&&b.positive(),a,worst(e)));
                case "invttail":case "invt":case "invchi2":case "invchi2tail":case "invgammap":case "invgammaptail":return (f.startsWith("invt")?Range.KNOWN:Range.of(0,Range.INF)).miss(b==null?Range.OPEN:only(a.positive()&&b.positive()&&b.hi<1,a.positive()?b:a,worst(e)));
                case "binomialp":case "binomial":{
                    // binomialp(10, k, .3) needs a whole k from 0 to 10.
                    if(n==3&&a.miss==Range.NEVER&&a.whole&&a.lo>=1&&a.hi<=1e6&&b.miss==Range.NEVER&&b.whole&&b.lo>=0&&b.hi<=a.lo){Range q=of(p.get(2));if(q.miss==Range.NEVER&&q.lo>=0&&q.hi<=1)return Range.of(0,1);}
                    return Range.KNOWN.miss(Math.max(Range.RARE,worst(e)));
                }
                case "atan2":case "chop":return n!=2?Range.ANY:(f.equals("atan2")?Range.of(-3.2,3.2):Range.KNOWN).miss(worst(e));
                case "invcloglog":return n!=1?Range.ANY:Range.of(0,1).miss(m);
                case "lnnormal":case "lnnormalden":return n!=1?Range.ANY:Range.of(-Range.INF,0).miss(m);
                // Their scale has to be above 0.
                case "logistic":case "logisticden":{Range z=n==2?a:n==3?b:null;return n>3?Range.ANY:Range.of(0,z==null||f.equals("logistic")?1:Range.INF).miss(z==null?m:only(z.positive(),z,worst(e)));}
                case "cauchy":case "cauchyden":case "laplace":case "laplaceden":return n!=3?Range.ANY:Range.of(0,f.endsWith("den")?Range.INF:1).miss(only(b.positive(),b,worst(e)));
                case "invbinomial":case "invpoisson":case "invF":case "invFtail":case "el":case "trace":case "det":case "rowsof":case "colsof":case "c":case "poisson":case "poissonp":if(f.equals("c")&&n==1&&(p.get(0).text.equals("N")||p.get(0).text.equals("k")))return Range.of(0,Range.INF).wholes().nil(Range.VOID);return Range.KNOWN.miss(Math.max(Range.RARE,Set.of("el","c","trace","det","rowsof","colsof").contains(f)?0:worst(e)));
                default:return Range.ANY;
            }
        }
        private double share(Expression e,int x){
            if(e.kind==Kind.COMPARE)return share(e);
            if(e.kind==Kind.NAME){Range r=value(e.text);return r.miss==Range.NEVER&&r.same(Range.BIT)?r.share:0;}
            return 0;
        }
        private Range part(double lo,double hi,Range a,int m){Range r=Range.of(lo,hi).wholes().miss(m);return a.share>0&&a.bounded()&&a.hi-a.lo>=360?r.share(.4/r.count()):r;}
        /** The first day of a month, quarter, half-year or year. */
        private Range first(Range a,int months,int m){return a.bounded()&&!a.empty()&&Math.abs(a.lo)*months<96000&&Math.abs(a.hi)*months<96000&&a.lo*months>-22000?Range.of(start(a.lo*months),start(a.hi*months)).wholes().miss(m):Range.KNOWN.wholes().miss(m);}
        /** sin() between two angles. */
        private Range wave(Range a,double turn){
            if(a.empty())return a;double x=a.lo+turn,y=a.hi+turn,q=Math.PI/2;if(!a.bounded()||y-x>=2*Math.PI)return Range.of(-1,1).smooth(a.smooth);
            double low=Math.min(Math.sin(x),Math.sin(y)),high=Math.max(Math.sin(x),Math.sin(y));
            if(Math.floor((y-q)/(4*q))>=Math.ceil((x-q)/(4*q)))high=1;if(Math.floor((y+q)/(4*q))>=Math.ceil((x+q)/(4*q)))low=-1;
            return Range.of(low,high).smooth(a.smooth);
        }
        private Range days(Range a,Range.Step f,int m){return a.bounded()&&!a.empty()&&Math.abs(a.lo)<3e6&&Math.abs(a.hi)<3e6?Range.of(f.at(a.lo),f.at(a.hi)).wholes().miss(m):Range.KNOWN.wholes().miss(m);}
        /** a and b, where the expression is a + b times the number of the observation. Null for anything else. */
        Index line(Expression e){
            switch(e.kind){
                case NUMBER:return new Index(number(e),0,row);
                case NAME:{if(e.text.equals("_n"))return new Index(0,1,row);Val x=val(e.text);if(x==null)return null;return x.index!=null?x.index:x.range.point()&&x.range.miss==Range.NEVER?new Index(x.range.lo,0,row):null;}
                case NEGATE:case SUM:case PRODUCT:case QUOTIENT:{
                    Index x=line(e.parts.get(0));if(x==null)return null;if(e.kind==Kind.NEGATE)return new Index(-x.a,-x.b,x.row);
                    Index y=line(e.parts.get(1));if(y==null||x.b!=0&&y.b!=0&&!x.row.equals(y.row))return null;
                    String r=x.b!=0?x.row:y.row;
                    if(e.kind==Kind.SUM){int s=e.text.equals("-")?-1:1;return new Index(x.a+s*y.a,x.b+s*y.b,r);}
                    if(e.kind==Kind.QUOTIENT)return y.b!=0||y.a==0?null:new Index(x.a/y.a,x.b/y.a,r);
                    return x.b==0?new Index(x.a*y.a,x.a*y.b,r):y.b==0?new Index(x.a*y.a,x.b*y.a,r):null;
                }
                default:return null;
            }
        }
        /** The value of an expression in every observation, or null when it cannot be worked out. */
        double[] cells(Expression e){
            if(e==null||!small()||chance(e))return null;int size=(int)n.lo;Set<String> names=new HashSet<>();read(e,names);Map<String,double[]> with=new HashMap<>();
            for(String y:names){
                if(y.equals("_pi"))continue;
                double[] c=y.equals("_n")||y.equals("_N")?null:Table.this.cells(y);
                if(y.equals("_n")||y.equals("_N")){
                    String by=keys(row);List<String> k=by.isEmpty()?List.of():List.of(by.split(" "));int[] g=!row.equals(Table.this.row(by))||sort.size()<k.size()||!sort.subList(0,k.size()).equals(k)?null:groups(by);if(g==null)return null;
                    c=new double[size];if(y.equals("_n"))for(int i=0;i<size;i++)c[i]=i>0&&g[i]==g[i-1]?c[i-1]+1:1;else{int[] z=occurs(g);for(int i=0;i<size;i++)c[i]=z[g[i]];}
                }else if(c==null){Range r=value(y);if(!r.point()||r.miss!=Range.NEVER)return null;c=new double[size];Arrays.fill(c,r.lo);}
                with.put(y,c);
            }
            if(!spend(size))return null;
            double[] c=new double[size];for(int k=0;k<size;k++){double r=exact(e,k,with);if(Double.isNaN(r)||Double.isInfinite(r))return null;c[k]=r;}
            return c;
        }
        /** drop if d == 1 after expand 2, gen(d): the old rows stay, and their number is known. */
        Range halves(Expression c){
            Set<String> s=new HashSet<>();read(c,s);if(s.size()!=1)return null;String g=s.iterator().next();Val x=val(g);if(x==null||x.doubled==null||!rows.equals(x.doubledAt))return null;
            Boolean[] b=new Boolean[2];for(int k=0;k<2;k++){View t=any("");t.narrow(g,Range.at(k));b[k]=t.is(c);}
            return b[0]==null||b[1]==null||b[0].equals(b[1])?null:x.doubled[b[0]?0:1];
        }
        /** gen u = runiform() in the rows as they are now. */
        private boolean drew(Expression e){
            Val x=e.kind==Kind.NAME?val(e.text):null;return x!=null&&rows.equals(x.uniform)&&x.range.miss==Range.NEVER&&x.range.lo==0&&x.range.hi==1;
        }
        /** The number of observations that are left at least where this holds. */
        double least(Expression c,View w){
            Boolean b=is(c);if(b!=null)return b?n.lo:0;
            double[] in=cells(c);if(in!=null){int z=0;for(double x:in)if(x!=0)z++;return z;}
            Range k=w.now.get("_n@"+row),size=value("_N");
            // keep in 1/100
            if(keys(row).isEmpty()&&(c.kind==Kind.COMPARE||c.text.equals("inrange"))&&!c.parts.isEmpty()&&c.parts.get(0).text.equals("_n")&&k!=null&&k.bounded())return Math.max(0,Math.min(k.hi,size.lo)-k.lo+1);
            // treat was drawn for 8 villages, and expand 20 made 160 rows of them.
            double p=c.kind==Kind.NOT?share(c.parts.get(0),0):share(c,0),mean=p*n.lo*Values.shareOf(c,Table.this),left=Math.max(0,Math.floor(mean-6*Math.sqrt(mean)));
            if(left<1&&n.lo>=1)for(Map.Entry<String,Range> e:some.entrySet())if(e.getKey().startsWith("|")){View t=any("");t.narrow(e.getKey().substring(1),e.getValue());if(Boolean.TRUE.equals(t.is(c))){left=1;break;}}
            if(lay!=null)left=Math.max(left,lay.sample().count(lay,drawn(c,null,"?")));
            return left;
        }
        /** The value is the same in all observations of a group of these variables. */
        boolean constant(Expression e,String keys){
            switch(e.kind){
                case NUMBER:case MISSING:case TEXT:return true;
                case NAME:return constant(e.text,keys);
                case UNKNOWN:{Matcher m=SUB.matcher(e.text);return m.matches()&&within(keys)&&Rx.matches(m.group(2),"\\s*(?:\\d+|_N|_N\\s*-\\s*\\d+)\\s*")||e.text.startsWith("_b[")||e.text.startsWith("_se[");}
                case CALL:if(chance(e)||e.text.equals("sum")||sample(e))return false;
                default:for(Expression x:e.parts)if(!constant(x,keys))return false;return true;
            }
        }
        boolean constant(String v,String keys){
            if(v.equals("_n"))return false;if(v.equals("_N"))return within(keys);
            if(has(keys,v)||v.equals("_pi"))return true;
            Val x=val(v);return x!=null?x.same.contains(keys)||x.same.contains("")||x.range.point()&&x.range.miss==Range.NEVER:outer(v);
        }
        /** Each of these groups lies in one of the groups that this view counts. */
        private boolean within(String keys){String k=keys(row);return k.isEmpty()||k.equals(keys);}
        /** As above, and it also looks at what a variable is made of. */
        boolean flat(Expression e,String keys,int depth){
            if(e==null||depth>8)return false;if(constant(e,keys))return true;
            if(e.kind==Kind.NAME){
                Val x=val(e.text);Made m=x==null?null:x.made;
                return m!=null&&m.value!=null&&!m.names.contains("_n")&&!m.names.contains("_N")&&flat(m.value,keys,depth+1)&&(m.given==null||flat(m.given.e,keys,depth+1));
            }
            if(e.parts.isEmpty()||e.kind==Kind.UNKNOWN||chance(e)||e.kind==Kind.CALL&&(e.text.equals("sum")||sample(e)))return false;
            for(Expression x:e.parts)if(!flat(x,keys,depth+1))return false;
            return true;
        }
        /** The draws behind this value have nothing to do with the groups and the condition, so it is spread in each group as it is in all of the data. */
        boolean loose(Expression e,List<String> by,Expression where){
            if(by.isEmpty()&&where==null)return true;
            Set<String> a=e==null?Set.of():draws(e);if(a.isEmpty())return false;
            for(String x:by){Expression y=Expression.all(x);if(y==null||common(a,draws(y)))return false;}
            return where==null||!common(a,draws(where));
        }

        /** True, false, or null when it depends on the observation or nobody knows. */
        Boolean is(Expression e){
            if(e.kind==Kind.NOT){Boolean b=is(e.parts.get(0));return b==null?null:!b;}
            if(e.kind==Kind.AND||e.kind==Kind.OR){
                boolean one=e.kind==Kind.OR,every=true;
                for(Expression x:e.parts){Boolean b=is(x);if(b==null)every=false;else if(b==one)return one;}
                if(every)return !one;
            }
            if(!said.isEmpty()){
                Atom a=new Atom(e,true,row);String k=a.key();
                if(said.containsKey(k))return true;
                if(said.containsKey((k.charAt(0)=='+'?"-":"+")+k.substring(1)))return false;
            }
            switch(e.kind){
                case AND:case OR:case TEXT:return null;
                case COMPARE:{
                    // doi > dob is known, and doi >= dob is asked.
                    Expression x=e.parts.get(0),y=e.parts.get(1);
                    if(!said.isEmpty()&&x.kind==Kind.NAME&&y.kind==Kind.NAME){
                        boolean up=tells(x,"<",y),down=!up&&tells(y,"<",x);
                        if(up||down)switch(e.text){case "<":return up;case ">":return down;case "<=":return up;case ">=":return down;case "==":return false;case "!=":return true;default:}
                    }
                    if(own(x,y)||own(y,x))return e.text.equals("==")||e.text.equals("<=")||e.text.equals(">=");
                    return compare(e.text,x,y);
                }
                case CALL:
                    if((e.text.equals("missing")||e.text.equals("mi"))&&!e.parts.isEmpty()){
                        boolean none=true;for(Expression x:e.parts){Range r=of(x);if(r.miss>Range.NEVER){none=false;if(r.empty())return true;}}
                        return none?false:null;
                    }
                    if(e.text.equals("inlist")&&e.parts.size()>1){
                        boolean no=true;
                        for(Expression y:e.parts.subList(1,e.parts.size())){Boolean b=compare("==",e.parts.get(0),y);if(Boolean.TRUE.equals(b))return true;no&=Boolean.FALSE.equals(b);}
                        if(no)return false;
                        Range r=of(e.parts.get(0));if(r.miss!=Range.NEVER||r.count()>40)return null;
                        for(double q=r.lo;q<=r.hi;q++){boolean hit=false;for(Expression y:e.parts.subList(1,e.parts.size())){Range c=of(y);hit|=c.point()&&c.lo==q&&c.miss==Range.NEVER;}if(!hit)return null;}
                        return true;
                    }
                    if(e.text.equals("inrange")&&e.parts.size()==3){
                        Range x=of(e.parts.get(0)),lo=of(e.parts.get(1)),hi=of(e.parts.get(2));
                        if(x.empty())return false;if(e.parts.get(2).kind==Kind.MISSING&&lo.miss==Range.NEVER&&!lo.empty()){if(x.hi<lo.lo)return false;return x.miss==Range.NEVER&&x.lo>=lo.hi?true:null;}
                        if(lo.miss>0||hi.miss>0||lo.empty()||hi.empty())return null;
                        if(x.hi<lo.lo||x.lo>hi.hi)return false;
                        return x.miss==Range.NEVER&&x.lo>=lo.hi&&x.hi<=hi.lo?true:null;
                    }
                    if(e.text.equals("e")&&e.parts.size()==1&&e.parts.get(0).text.equals("sample")){
                        Range r=value("e(sample)");if(r.point())return r.lo!=0;
                        // reg y x if region==2, and nothing is missing: e(sample) says no more than region==2.
                        // reg y x if !(e(sample)): that is the sample of the model before.
                    Val g=val("e(sample)");return g!=null&&g.made!=null&&g.made.given==null&&g.made.value!=null&&!new Atom(g.made.value,true,row).names.contains("e(sample)")?is(g.made.value):null;
                    }
                    if(e.text.equals("e")||e.text.equals("r")||e.text.equals("regexm")||e.text.equals("regexmatch")||e.text.equals("strmatch")||e.text.equals("ustrregexm")||e.text.equals("missing")||e.text.equals("mi")||e.text.equals("inlist")||e.text.equals("inrange"))return null;
                default:
                    Range r=of(e);if(!r.empty()&&!r.sure())r=e.kind==Kind.NAME?closer(e.text,r):stated(e,r);if(r.empty()||r.sure())return true;
                    return r.miss==Range.NEVER&&r.point()&&r.lo==0?false:null;
            }
        }
        private boolean tells(Expression x,String op,Expression y){return said.containsKey("+("+x.text+op+y.text+")");}
        /** gen s = string(x), or tostring x, gen(s): no text is "NA", and none is "." where x is there. */
        private boolean spelt(String v,String text){
            Val s=val(v);if(s==null||s.made==null||s.made.given!=null||s.made.value==null)return false;
            Expression m=s.made.value;if(m.kind!=Kind.CALL||!m.text.equals("string")&&!m.text.equals("strofreal")||m.parts.isEmpty()||m.parts.size()>2)return false;
            String t=Values.literal(text);if(t==null||t.isEmpty()||Values.numeral(t))return false;Expression x=m.parts.get(0);
            if(t.equals(".")||t.length()==2&&t.charAt(0)=='.'&&Character.isLetter(t.charAt(1)))return x.kind==Kind.NAME&&of(x).miss==Range.NEVER;
            if(m.parts.size()==2){String w=m.parts.get(1).kind==Kind.TEXT?Values.literal(m.parts.get(1).text):null;if(w==null||!Rx.matches(w,"%-?0?\\d*(?:\\.\\d+)?[fg]c?"))return false;}
            for(int i=0;i<t.length();i++)if(Character.isLetter(t.charAt(i)))return true;return false;
        }
        /** The number of a text in quotes, or of a choice between some of them. Null when nobody knows the text. */
        Range worded(Expression e){
            if(e.kind==Kind.TEXT){double k=Values.sign(e.text);return e.text.isEmpty()?Range.NONE:Double.isNaN(k)?null:Range.text(k);}
            if(e.kind==Kind.NAME){Range r=value(e.text);return r.text()?r.miss(miss(e.text)):null;}
            if(e.kind!=Kind.CALL||!e.text.equals("cond")||e.parts.size()!=3||deep>25)return null;
            Boolean b=is(e.parts.get(0));if(b!=null)return worded(e.parts.get(b?1:2));
            Range x=with(e.parts.get(0),true).worded(e.parts.get(1)),y=x==null?null:with(e.parts.get(0),false).worded(e.parts.get(2));return y==null?null:x.hull(y);
        }
        private Boolean compare(String op,Expression x,Expression y){
            if(x.kind==Kind.TEXT||y.kind==Kind.TEXT){
                // An empty string is a missing one.
                Expression a=x.kind==Kind.TEXT?y:x,b=x.kind==Kind.TEXT?x:y;if(a.kind!=Kind.NAME||!op.equals("==")&&!op.equals("!="))return null;
                if(!b.text.isEmpty()){
                    if(spelt(a.text,b.text))return op.equals("!=");
                    // gen g = "low" if ...: here g is not "high".
                    Range g=value(a.text),k=worded(b);if(k==null||!g.empty()&&!g.text())return null;
                    if(g.empty()||g.meet(k).empty())return op.equals("!=");g=closer(a.text,g);if(g.meet(k).empty())return op.equals("!=");
                    return g.point()&&miss(a.text)==Range.NEVER?Boolean.valueOf(op.equals("==")):null;
                }
                Range r=of(a);return r.empty()?Boolean.valueOf(op.equals("==")):r.miss==Range.NEVER?Boolean.valueOf(op.equals("!=")):null;
            }
            if(x.kind==Kind.NAME&&y.kind==Kind.NAME&&(x.text.equals("_n")&&y.text.equals("_N")||x.text.equals("_N")&&y.text.equals("_n"))){
                Range l=left();boolean less=l.lo>=1,same=l.point()&&l.lo==0,turned=x.text.equals("_N");
                String o=turned?op.charAt(0)=='<'?">"+op.substring(1):op.charAt(0)=='>'?"<"+op.substring(1):op:op;
                switch(o){case "<":case "!=":return less?Boolean.TRUE:same?Boolean.FALSE:null;case ">=":case "==":return less?Boolean.FALSE:same?Boolean.TRUE:null;case "<=":return true;default:return false;}
            }
            Range a=of(x),b=of(y);Boolean first=decided(op,a,b,x,y);if(first!=null||now.isEmpty())return first;
            Range c=x.kind==Kind.NAME?closer(x.text,a):y.kind==Kind.NUMBER?stated(x,a):a,d=y.kind==Kind.NAME?closer(y.text,b):b;return c==a&&d==b?null:decided(op,c,d,x,y);
        }
        /** What the variable can be here, seen from the line that made it. Where n is above 0, so is total(n), and n/total(n) is above 0 as well. */
        private Range closer(String v,Range r){
            if(split||now.isEmpty()&&said.more.isEmpty()||r.empty()||near.size()>3||deep>25)return r;Val x=val(v);if(x==null||x.ways.isEmpty()&&x.made==null||!near.add(v))return r;
            try{
                Range old=r;deep++;
                if(!x.ways.isEmpty()&&x.ways.size()<=10){
                    Range h=null;int left=0;
                    for(Way w:x.ways){
                        Range c=w.value.meet(r);if(w.value.empty()||c.empty()){if(w.value.miss>Range.NEVER)left++;continue;}boolean no=false;
                        for(Atom a:w.all){View z=counted(a.row);Boolean b=z.is(a.e);if(b!=null&&b!=a.truth&&!z.borrowed(a.e)){no=true;break;}}
                        if(!no){left++;h=h==null?c:h.hull(c);}
                    }
                    if(h!=null&&left<x.ways.size())r=r.meet(h.plain()).miss(old.miss);
                }
                // show = n >= 5, and the line asks for n >= 5.
                if(!r.empty()&&!r.point()&&x.made!=null&&x.made.value!=null&&x.made.value.logical()&&(x.made.given==null||holds(x.made.given))){
                    View z=counted(x.made.row);Boolean b=z.is(x.made.value);if(b!=null&&!z.borrowed(x.made.value)){Range q=r.meet(Range.at(b?1:0));if(!q.empty())r=q.miss(old.miss);}
                }
                // A number that is stored with fewer digits keeps its sign.
                if(!r.empty()&&!r.nonzero()&&x.made!=null&&x.made.value!=null&&!x.made.value.logical()&&(x.made.given==null||holds(x.made.given))){
                    Range m=counted(x.made.row).of(x.made.value);if(!m.empty()&&m.sure()){if(m.positive())r=r.from(0,true).miss(old.miss);else if(m.hi<=0)r=r.to(0,true).miss(old.miss);else r=r.without(0).miss(old.miss);}
                }
                return r.empty()||r.equal(old)?old:r;
            }finally{deep--;near.remove(v);}
        }
        private Range divisor(Expression e){Range b=of(e);return b.nonzero()?b:e.kind==Kind.NAME?closer(e.text,b):stated(e,b);}

        /** Sums, products and functions, but no plain names, numbers or questions. */
        private boolean composed(Expression e){
            switch(e.kind){case SUM:case PRODUCT:case QUOTIENT:case POWER:return true;case CALL:return !e.logical()&&!e.text.equals("r")&&!e.text.equals("e")&&!e.text.equals("missing")&&!e.text.equals("mi");default:return false;}
        }
        /** a - b is not 0 where the line asks for a > b, and b + c is above 0 where it asks for just that. The numbers of the parts alone do not say so. */
        private Range stated(Expression e,Range r){
            if(said.isEmpty()||r.empty()||deep>25||!composed(e)||chance(e))return r;
            Boolean b=said(e,">");if(b!=null)r=b?r.from(0,true):r.to(0,false);
            b=said(e,"<");if(b!=null)r=b?r.to(0,true):r.from(0,false);
            if(said.containsKey(new Atom(e,true,row).key())||Boolean.FALSE.equals(said(e,"==")))r=r.without(0);
            if(!r.empty()&&!r.nonzero()&&e.kind==Kind.SUM&&e.text.equals("-")){
                Expression p=e.parts.get(0),q=e.parts.get(1);deep++;
                b=is(Expression.comparing(p,">",q));if(b!=null)r=b?r.from(0,true):r.to(0,false);
                b=is(Expression.comparing(p,"<",q));if(b!=null)r=b?r.to(0,true):r.from(0,false);
                if(Boolean.FALSE.equals(is(Expression.comparing(p,"==",q))))r=r.without(0);deep--;
            }
            return r;
        }
        private Boolean said(Expression e,String op){
            String k=new Atom(Expression.comparing(e,op,ZERO),true,row).key();return said.containsKey(k)?Boolean.TRUE:said.containsKey((k.charAt(0)=='+'?"-":"+")+k.substring(1))?Boolean.FALSE:null;
        }
        /** This is above 0, so where one factor cannot be below 0, both are above it. */
        private void above(Expression e,int depth){
            if(depth>6)return;
            if(e.kind==Kind.NAME){if(!e.text.startsWith("_")){Range z=value(e.text);if(!z.positive()||z.miss!=Range.NEVER)narrow(e.text,z.from(0,true).miss(Range.NEVER));}return;}
            if((e.kind==Kind.QUOTIENT||e.kind==Kind.PRODUCT)&&(of(e.parts.get(0)).lo>=0||of(e.parts.get(1)).lo>=0)){above(e.parts.get(0),depth+1);above(e.parts.get(1),depth+1);}
        }
        private Boolean decided(String op,Range a,Range b,Expression x,Expression y){
            // No region has a mean wage of 0, but nothing proves that, and replace wage = . if wage <= 0 expects one.
            if(a.nil()>Range.NEVER)a=a.close();if(b.nil()>Range.NEVER)b=b.close();
            switch(op){
                case "<":return less(a,b,y);
                case ">":return less(b,a,x);
                case ">=":{Boolean t=less(a,b,y);return t==null?null:!t;}
                case "<=":{Boolean t=less(b,a,x);return t==null?null:!t;}
                case "==":return equal(a,b);
                default:{Boolean t=equal(a,b);return t==null?null:!t;}
            }
        }
        /** Stata puts a missing value above all numbers. */
        private Boolean less(Range a,Range b,Expression y){
            // . is below .a, and only a code can be above it.
            if(a.empty())return b.miss==Range.NEVER||y.kind==Kind.MISSING&&y.text.equals(".")||!b.empty()&&y.kind!=Kind.MISSING&&!coded(y,"")?Boolean.FALSE:null;
            if(a.miss==Range.NEVER&&(b.empty()||a.hi<b.lo||a.hi==b.lo&&(a.below||b.above)))return true;
            if(b.miss==Range.NEVER&&a.lo>=b.hi)return false;
            return null;
        }
        private Boolean equal(Range a,Range b){
            if(a.empty()&&b.empty())return null;
            if(a.miss==Range.NEVER&&b.miss==Range.NEVER&&a.point()&&b.point()&&a.lo==b.lo)return true;
            boolean both=a.miss>Range.NEVER&&b.miss>Range.NEVER;
            if(a.empty()||b.empty())return both?null:false;
            boolean apart=a.hi<b.lo||b.hi<a.lo||a.hi==b.lo&&(a.below||b.above)||b.hi==a.lo&&(b.below||a.above)||a.whole&&b.point()&&b.lo!=Math.floor(b.lo)||b.whole&&a.point()&&a.lo!=Math.floor(a.lo)||a.sure()&&b.point()&&b.lo==0||b.sure()&&a.point()&&a.lo==0;
            return apart&&!both?false:null;
        }

        /** What all the ways that are left have in common holds here. */
        private void left(String v,Val x,Range r){
            List<Atom> all=null;List<Way> stay=new ArrayList<>();List<Atom> ones=x.ways.size()>1&&!said.isEmpty()?said.ones(v):List.of();
            ways:for(Way w:x.ways){
                Range c=w.value.meet(r);if(c.empty()&&!((r.empty()||r.miss>Range.NEVER)&&w.value.miss>Range.NEVER))continue;
                // drop if d == 1 | d == 2: the ways to 1 and to 2 are gone, also where the numbers on both sides are still there.
                if(w.value.point()&&w.value.miss==Range.NEVER)for(Atom a:ones){Boolean b=a.e.at(v,(char)0,w.value.lo);if(b!=null&&b!=a.truth)continue ways;}
                stay.add(w);
                List<Atom> here=x.ways.size()>1?sampled(w.all):w.all;
                if(all==null)all=here;else if(!all.isEmpty()){all=new ArrayList<>(all);all.removeIf(a->{for(Atom b:here)if(a.same(b))return false;return true;});}
            }
            if(all!=null){for(Atom a:all){View w=counted(a.row);w.deep=deep;w.assume(a.e,a.truth);}gapless(all);}
            if(!split&&deep<10&&all!=null)common(v,stay,r);
        }
        /** A number in the middle is ruled out. The two ends stay as they are, and yet one way less leads here. */
        private void struck(String v){
            Val x=val(v);if(x==null||x.ways.size()<2||deep>20)return;for(Way w:x.ways)if(!w.value.point())return;deep++;try{left(v,x,value(v));}finally{deep--;}
        }
        private void narrow(String v,Range r){
            String key=key(v);Range old=value(v);if(r.equal(old))return;
            now.put(key,r);anew();if(++deep>40){deep--;return;}
            if(key.startsWith("_n@")&&!r.empty()&&r.lo>1){Range s=value("_N");if(s.lo<r.lo)narrow("_N",s.from(r.lo,false));}
            // bys id (year): gen n = _n, and then if n > 1: the second observation of a person is not the first one in the data.
            if(key.startsWith("_n@")&&!r.empty()&&r.lo>1){
                String at=key.substring(3),by=at.indexOf('|')>0?keys(at):"";List<String> k=by.isEmpty()?List.of():List.of(by.split(" "));
                if(!by.isEmpty()&&current(at)&&at.equals(Table.this.row(by))&&sort.size()>=k.size()&&sort.subList(0,k.size()).equals(k)){View w=counted(Table.this.row(""));w.deep=deep;Range z=w.value("_n");if(!z.empty()&&z.lo<r.lo)w.narrow("_n",z.from(r.lo,false));}
            }
            Val x=val(key);
            if(x!=null){
                if(!x.ways.isEmpty())left(v,x,r);
                if(x.index!=null&&!r.empty()&&x.index.b!=0){View w=counted(x.index.row);w.deep=deep;w.narrow("_n",w.value("_n").meet(r.plain().plus(Range.at(-x.index.a)).over(Range.at(x.index.b)).miss(Range.NEVER)));}
                if(x.size!=null&&!r.empty()){View w=counted(x.size);w.deep=deep;w.narrow("_N",w.value("_N").meet(r.plain().miss(Range.NEVER)));String z=since(x.size);if(z!=null){w=counted(z);w.deep=deep;w.narrow("_N",w.value("_N").meet(r.plain().miss(Range.NEVER)));}}
                // by id: egen n = count(x). No group has more than 6 observations, so where n is 6, x is there in all of them.
                if(x.every!=null&&!r.empty()&&r.miss==Range.NEVER&&r.lo>0&&current(x.every.row)){View w=counted(x.every.row);
                    // Three incomes in a group need three observations.
                    Range size=w.value("_N");if(size.lo<r.lo&&r.lo<=size.hi){w.deep=deep;w.narrow("_N",size.from(Math.ceil(r.lo),false));}if(r.lo>=w.value("_N").hi){w.deep=deep;w.assume(x.every.e,x.every.truth);}else if(GUESSES&&r.point()&&r.lo>=2&&!keys(x.every.row).isEmpty())waves(w,x.every);}
                // One observation has no standard deviation.
                if(x.mark!=null&&!r.empty()&&r.miss==Range.NEVER&&x.mark.least()>1&&!x.mark.keys.isEmpty()&&x.mark.rows.equals(rows)){
                    Set<String> at=new LinkedHashSet<>();at.add(Table.this.row(x.mark.keys));for(String q:vars.keySet()){String z=vars.get(q).size;if(z!=null&&current(z)&&keys(z).equals(x.mark.keys))at.add(z);}
                    for(String q:at){View w=counted(q);Range size=w.value("_N");if(size.lo<2&&size.hi>=2){w.deep=deep;w.narrow("_N",size.from(2,false));}}
                }
                // It is missing here, so not everything holds that makes sure of it.
                if(r.empty())for(Fact f:x.facts)if(f.level==Range.NEVER){
                    Atom one=null;int left=0;for(Atom a:f.all)if(!holds(a)){one=a;left++;}
                    if(left==1){View w=counted(one.row);w.deep=deep;w.assume(one.e,!one.truth);}
                }
                if(x.made!=null&&!r.empty()&&r.miss==Range.NEVER){
                    Made d=x.made;if(d.given!=null){View w=counted(d.given.row);w.deep=deep;w.assume(d.given.e,d.given.truth);}
                    if(d.value!=null){
                        View w=counted(d.row);w.deep=deep;
                        if(d.value.logical()||sample(d.value)){if(r.nonzero())w.assume(d.value,true);else if(r.point()&&r.lo==0)w.assume(d.value,false);}
                        // duplicates tag id, gen(t): t is _N-1.
                        else{w.present(d.value);if(d.value.kind==Kind.SUM&&d.value.text.equals("-")&&d.value.parts.get(0).kind==Kind.NAME&&d.value.parts.get(0).text.equals("_N")&&d.value.parts.get(1).kind==Kind.NUMBER){Range z=w.value("_N"),u=z.meet(r.plain().plus(Range.at(number(d.value.parts.get(1)))));if(!u.empty()&&!u.equal(z))w.narrow("_N",u);}
                            if(d.value.kind==Kind.SUM)w.flags(v,d.value,r);else if(d.value.kind==Kind.CALL&&(d.value.text.equals("max")||d.value.text.equals("min")))w.beyond(d.value,r,d.rounds);if((d.value.kind==Kind.QUOTIENT||d.value.kind==Kind.PRODUCT)&&r.lo>=0&&r.nonzero()&&r.nil()==Range.NEVER)w.above(d.value,0);if(d.value.kind==Kind.NAME&&!d.value.text.equals(v))w.narrow(d.value.text,w.value(d.value.text).meet(d.before(r)).miss(Range.NEVER));}
                    }
                }
            }
            if(key.equals("e(sample)")&&r.point()&&r.lo==1)for(String s:sample)narrow(s,value(s).miss(Range.NEVER));
            deep--;
        }
        /** gen g = 1 if x > 5 & x < . and replace g = 2 if x <= 5: where g has a value, x has one too. */
        private void common(String v,List<Way> ways,Range r){
            List<Way> left=new ArrayList<>();Set<String> names=null;
            for(Way w:ways){
                Range c=w.value.meet(r);if(c.empty()&&!((r.empty()||r.miss>Range.NEVER)&&w.value.miss>Range.NEVER))continue;
                Set<String> n=new LinkedHashSet<>();for(Atom a:sampled(w.all)){n.addAll(a.names);if(!a.truth&&a.e.kind==Kind.CALL&&a.names.size()==1){Val z=val(a.names.iterator().next());if(z!=null&&z.made!=null)n.addAll(z.made.names);}}if(names==null)names=n;else names.retainAll(n);left.add(w);if(names.isEmpty()||left.size()>5)return;
            }
            if(left.size()<2)return;names.removeIf(n->n.startsWith("_")||n.indexOf('(')>=0||n.equals(v));if(names.isEmpty()||names.size()>4)return;
            Map<String,Range> all=new LinkedHashMap<>();
            for(Way w:left){View e=copy();e.split=true;for(Atom a:w.all)e.assume(a);for(String n:names){Range z=e.value(n),o=all.get(n);if(z.miss>Range.NEVER)z=z.miss(Math.min(z.miss,e.miss(n)));all.put(n,o==null?z:o.hull(z));}}
            for(Map.Entry<String,Range> e:all.entrySet()){
                Range z=e.getValue(),o=value(e.getKey());if(z.empty()||o.empty())continue;Range t=o.meet(z.plain());if(t.empty())continue;t=t.miss(Math.min(o.miss,z.miss));if(!t.equal(o))narrow(e.getKey(),t);
            }
        }
        /** src = !missing(a) + 2*!missing(b): where src is above 0, one of the two is there, and where it is 3, both are. */
        private void flags(String v,Expression e,Range r){
            List<Expression> all=new ArrayList<>();List<Double> by=new ArrayList<>();double[] more={0};if(!flags(e,1,all,by,more,0)||all.isEmpty()||all.size()>6)return;
            int n=all.size(),on=(1<<n)-1,off=(1<<n)-1;boolean none=false,any=false;List<Atom> of=said.ones(v);if(of.isEmpty())of=null;
            for(int k=0;k<1<<n;k++){double t=more[0];for(int j=0;j<n;j++)if((k>>j&1)==1)t+=by.get(j);if(r.meet(Range.at(t)).empty()||ruled(of,v,Range.at(t)))continue;any=true;on&=k;off&=~k;none|=k==0;}
            if(!any)return;
            for(int j=0;j<n;j++)if((on>>j&1)==1)assume(all.get(j),true);else if((off>>j&1)==1)assume(all.get(j),false);
            if(on==0&&!none){List<Expression> left=new ArrayList<>();for(int j=0;j<n;j++)if((off>>j&1)==0)left.add(all.get(j));if(left.size()>1)assume(Expression.either(left),true);}
        }
        private boolean flags(Expression e,double k,List<Expression> all,List<Double> by,double[] more,int depth){
            if(depth>12||Math.abs(k)>1e5||k!=Math.rint(k))return false;
            if(e.logical()){all.add(e);by.add(k);return true;}
            switch(e.kind){
                case NUMBER:{double x=number(e);if(x!=Math.rint(x)||Math.abs(x)>1e5)return false;more[0]+=k*x;return true;}
                case NAME:{Range x=value(e.text);if(x.empty()||!x.whole||x.lo<0||x.hi>1)return false;all.add(e);by.add(k);return true;}
                case NEGATE:return flags(e.parts.get(0),-k,all,by,more,depth+1);
                case SUM:return flags(e.parts.get(0),k,all,by,more,depth+1)&&flags(e.parts.get(1),e.text.equals("-")?-k:k,all,by,more,depth+1);
                case PRODUCT:for(int i=0;i<2;i++)if(e.parts.get(i).kind==Kind.NUMBER)return flags(e.parts.get(1-i),k*number(e.parts.get(i)),all,by,more,depth+1);return false;
                default:return false;
            }
        }
        /** w = max(0, 1-x/h): where w is above 0, it is the second one, so x is there. */
        private void beyond(Expression e,Range r,int rounds){
            boolean top=e.text.equals("max");
            for(Expression p:e.parts){
                boolean fine=true;
                for(Expression q:e.parts)if(q!=p&&fine){
                    Range c=of(q);if(c.empty())continue;double k=top?c.hi:c.lo;if(rounds==1&&k!=Math.rint(k)){fine=false;continue;}
                    // 99.1 is a little less as a float.
                    k=top?Math.max(k,(float)k):Math.min(k,(float)k);fine=top?r.lo>k||r.lo==k&&r.above:r.hi<k||r.hi==k&&r.below;
                }
                if(fine){present(p);return;}
            }
        }
        private boolean sample(Expression e){return e.kind==Kind.CALL&&e.text.equals("e")&&e.parts.size()==1&&e.parts.get(0).text.equals("sample");}
        /** The expression is not missing here, so nothing that it needs is. */
        void present(Expression e){present(e,Range.NEVER);}
        /** The level says how rarely it can be missing after all. */
        private void present(Expression e,int level){
            if(e.kind==Kind.NAME){if(!e.text.startsWith("_")||val(e.text)!=null){Range r=value(e.text);if(r.miss>level)narrow(e.text,r.miss(level));}}
            else if(e.kind==Kind.UNKNOWN){
                if(level>Range.NEVER)return;
                Matcher m=SUB.matcher(e.text);if(shifts(e.text)){Atom a=absent(e.text);if(a!=null&&!said.containsKey(a.key())){said.put(a);anew();edge(a);}}
                if(m.matches()){
                    Expression i=Expression.all(m.group(2));
                    // Missing values stand at the end, so where the last one is a number, all of them are.
                    if(i!=null&&i.kind==Kind.NAME&&i.text.equals("_N")&&last(m.group(1)))narrow(m.group(1),value(m.group(1)).miss(Range.NEVER));
                    // The whole region has the same number, so the first one speaks for all.
                    else if(i!=null&&(i.kind==Kind.NAME&&i.text.equals("_N")||i.kind==Kind.NUMBER&&i.text.equals("1"))&&val(m.group(1))!=null&&val(m.group(1)).same.contains(keys(row)))narrow(m.group(1),value(m.group(1)).miss(Range.NEVER));
                    if(i!=null&&i.kind==Kind.SUM&&i.parts.get(0).kind==Kind.NAME&&i.parts.get(0).text.equals("_n")&&i.parts.get(1).kind==Kind.NUMBER){
                        double k=number(i.parts.get(1));if(i.text.equals("-"))narrow("_n",value("_n").from(k+1,false));else{now.put("_l@"+row,left().from(k,false));anew();}
                    }
                    return;
                }
                m=LAG.matcher(e.text);
                if(m.matches()&&"LDSlds".indexOf(m.group(1).charAt(0))>=0){
                    double k=m.group(2).isEmpty()?1:Double.parseDouble(m.group(2));char c=Character.toUpperCase(m.group(1).charAt(0));String x=m.group(3);
                    if(!time.isEmpty()){View w=counted(lag());w.deep=deep;w.narrow("_n",w.value("_n").from(k+1,false));}
                    // D.x is x - L.x, and S2.x is x - L2.x.
                    if(c!='L'&&k>0){
                        Range r=value(x);if(r.miss>Range.NEVER)narrow(x,r.miss(Range.NEVER));
                        for(int i=c=='D'?1:(int)k;i<=k;i++)for(String s:i==1?List.of("L.","L1.","l.","l1."):List.of("L"+i+".","l"+i+".")){Atom a=absent(s+x);if(a!=null&&!said.containsKey(a.key())){said.put(a);anew();}}
                    }
                }
            }else if(e.spreads()){
                for(Expression x:e.parts)present(x,level);
                // ln(x) is there, so x is above 0, and a/b is there, so b is not 0.
                if(level==Range.NEVER){
                    if(e.kind==Kind.QUOTIENT)side(e.parts.get(1),"!=",ZERO);
                    else if(e.kind==Kind.CALL&&e.parts.size()==1&&Set.of("ln","log","log10").contains(e.text))side(e.parts.get(0),">",ZERO);
                    else if(e.kind==Kind.CALL&&e.parts.size()==1&&e.text.equals("sqrt"))side(e.parts.get(0),">=",ZERO);
                }
            }else if(e.kind==Kind.CALL&&!e.parts.isEmpty()){
                if(e.text.equals("irecode"))present(e.parts.get(0),level);
                // max(a, b) is there, so one of the two is.
                else if((e.text.equals("max")||e.text.equals("min"))&&level==Range.NEVER&&e.parts.size()>1&&e.parts.size()<5){
                    List<Expression> one=new ArrayList<>();for(Expression x:e.parts)if(x.kind==Kind.NAME){Expression y=Expression.all("!missing("+x.text+")");if(y!=null)one.add(y);}
                    if(one.size()==e.parts.size())assume(Expression.either(one),true);
                }
                else if(Set.of("recode","autocode","float","double").contains(e.text))for(Expression x:e.parts)present(x,level);
            }
        }
        /** x[_n-1] or L.x is there in these observations: somebody asked for it in the same words. */
        /** by id: the last x of the id is there. Where _n==_N, that is the x of this observation. */
        private void edge(Atom a){
            if(a.truth||a.e.kind!=Kind.CALL||!a.e.text.equals("missing")||a.e.parts.size()!=1||a.e.parts.get(0).kind!=Kind.UNKNOWN||!a.row.equals(row))return;
            Matcher m=SUB.matcher(a.e.parts.get(0).text);if(!m.matches())return;String i=m.group(2).strip();
            if((i.equals("1")&&value("_n").hi==1||i.equals("_N")&&left().hi==0)&&value(m.group(1)).miss>Range.NEVER)narrow(m.group(1),value(m.group(1)).miss(Range.NEVER));
        }
        private void edges(){if(!said.isEmpty()&&(value("_n").hi==1||left().hi==0)){for(Atom a:new ArrayList<>(said.more.values()))edge(a);if(said.base.names.containsKey("_n"))for(Atom a:said.base.all.values())edge(a);}}
        private Atom absent(String s){Expression e=Expression.all("missing("+s+")");return e==null?null:new Atom(e,false,row);}
        private boolean told(String s){if(said.isEmpty())return false;Atom a=absent(s);return a!=null&&said.containsKey(a.key());}
        /** by id (x): the observations of each group stand in the order of x. */
        boolean last(String x){
            List<String> k=keys(row).isEmpty()?List.of():List.of(keys(row).split(" "));
            return row.equals(Table.this.row(keys(row)))&&sort.size()>k.size()&&sort.subList(0,k.size()).equals(k)&&sort.get(k.size()).equals(x);
        }
        /** n is the number of x that are there, and it is the number of all observations of the group. */
        /** by id: egen n = count(x), then keep if n == 3: people with all three waves. Somebody with a fourth row could still have a hole there, so this is no proof. */
        private void waves(View group,Atom of){
            View w=group.copy();w.deep=deep;w.assume(of.e,of.truth);Set<String> n=new LinkedHashSet<>(of.names);
            for(String x:of.names){Val y=val(x);if(y==null)continue;if(y.made!=null)n.addAll(y.made.names);for(Way z:y.ways)for(Atom a:z.all)n.addAll(a.names);}
            for(String x:n)if(!x.startsWith("_")){Range z=value(x);if(z.miss>Range.VOID&&w.miss(x)<=Range.VOID)narrow(x,z.miss(Range.VOID));}
        }
        /** In each of these groups, at least two observations have this variable. */
        boolean twice(String v,List<String> by){
            for(String x:counting(v,by)){Range r=value(x);if(!r.empty()&&r.miss==Range.NEVER&&r.lo>=2)return true;}
            return false;
        }
        /** The variables that say how many observations of the group have this one. */
        List<String> counting(String v,List<String> by){
            String k=String.join(" ",by);List<String> out=new ArrayList<>();
            for(String x:vars.keySet()){Val c=vars.get(x);if(c.every!=null&&!c.every.truth&&c.every.e.kind==Kind.CALL&&c.every.e.text.equals("missing")&&c.every.e.parts.size()==1&&c.every.e.parts.get(0).text.equals(v)&&current(c.every.row)&&keys(c.every.row).equals(k))out.add(x);}
            return out;
        }
        private void every(Expression a,Expression b){
            Val x=a.kind==Kind.NAME?val(a.text):null;if(x==null||x.every==null||!current(x.every.row)||b.kind!=Kind.NAME)return;
            Val y=val(b.text);String size=b.text.equals("_N")?row:y==null?null:y.size;
            if(size!=null&&current(size)&&keys(size).equals(keys(x.every.row))){View w=counted(x.every.row);w.deep=deep;w.assume(x.every.e,x.every.truth);}
        }
        /** Look only at the observations where this is true, or where it is false. */
        void assume(Expression e,boolean truth){
            if(++deep>40||!onward()){deep--;return;}
            try{
                switch(e.kind){
                    case NOT:assume(e.parts.get(0),!truth);return;
                    case AND:case OR:
                        if((e.kind==Kind.AND)==truth){for(Expression x:e.parts)assume(x,truth);if(e.parts.size()<=6&&deep<=2)for(Expression x:e.parts)if(x.kind==Kind.OR||x.kind==Kind.AND)assume(x,truth);
                            // k != . & k != .d leaves no hole in a variable that holds these two kinds only.
                            Map<String,String> out=new HashMap<>();barred(e,truth,out);for(Map.Entry<String,String> x:out.entrySet())if((x.getValue().length()>1||val(x.getKey())!=null&&!(val(x.getKey()).less.isEmpty()&&val(x.getKey()).only.isEmpty()))&&miss(x.getKey())!=Range.NEVER){Expression n=Expression.all(x.getKey());if(n!=null&&closes(n,x.getValue()))present(n);}}
                        else either(e,truth);
                        return;
                    default:
                }
                // refused is 0, and refused = income == .a: with drop if income == . before, nothing is left that could be missing.
                if(deep==1&&(e.kind==Kind.NAME||e.kind==Kind.COMPARE||e.kind==Kind.CALL)){
                    Map<String,String> out=new HashMap<>();barred(e,truth,out);
                    for(Map.Entry<String,String> x:out.entrySet()){Val y=val(x.getKey());if(y!=null&&(!y.less.isEmpty()||!y.only.isEmpty())&&miss(x.getKey())!=Range.NEVER){Expression n=Expression.all(x.getKey());if(n!=null&&closes(n,x.getValue(),e))present(n);}}
                }
                say(e,truth);
                switch(e.kind){
                    case COMPARE:compared(e,truth);return;
                    case NAME:{Range r=value(e.text);narrow(e.text,truth?r.without(0):r.meet(Range.at(0)).miss(Range.NEVER));return;}
                    case CALL:asked(e,truth);return;
                    default:if(!truth)present(e);
                }
            }finally{deep--;}
        }
        private void say(Expression e,boolean truth){if(!chance(e)){Atom a=new Atom(e,truth,row);said.put(a);anew();}}
        /** One of several holds. Rule out those that cannot, and keep what all the others have in common. */
        private void either(Expression e,boolean truth){
            say(e,truth);
            List<Expression> left=new ArrayList<>();for(Expression x:e.parts){Boolean b=is(x);if(b==null||b==truth)left.add(x);}
            if(left.size()==1){assume(left.get(0),truth);return;}
            if(left.isEmpty()||left.size()>12)return;
            Map<String,Range> all=null;
            for(Expression x:left){
                View w=copy();w.assume(x,truth);
                if(all==null)all=new HashMap<>(w.now);
                else{all.keySet().retainAll(w.now.keySet());for(Map.Entry<String,Range> q:all.entrySet())q.setValue(q.getValue().hull(w.now.get(q.getKey())));}
                if(all.isEmpty())return;
            }
            now.putAll(all);anew();
        }
        private void compared(Expression e,boolean truth){
            Expression a=e.parts.get(0),b=e.parts.get(1);String op=truth?e.text:opposite(e.text);
            if(a.kind==Kind.TEXT||b.kind==Kind.TEXT){
                Expression x=a.kind==Kind.TEXT?b:a,y=a.kind==Kind.TEXT?a:b;if(x.kind!=Kind.NAME)return;
                if(!y.text.isEmpty()){
                    if(op.equals("==")&&Values.filled(y.text)){present(x);return;}
                    // gen s = string(emp): s is not "." where emp is there.
                    if(op.equals("!=")&&y.text.equals(Values.POINT)){
                        Val s=val(x.text);Expression from=s==null||s.made==null||s.made.value==null||s.made.given!=null||s.made.value.kind!=Kind.CALL||!s.made.value.text.equals("string")&&!s.made.value.text.equals("strofreal")||s.made.value.parts.isEmpty()?null:s.made.value.parts.get(0);
                        if(from!=null&&from.kind==Kind.NAME&&!coded(from,""))present(from);
                    }
                    Range k=worded(y),g=value(x.text);if(k==null||g.empty()||!g.text()&&!Double.isInfinite(g.lo))return;
                    if(op.equals("=="))narrow(x.text,g.meet(k).miss(Range.NEVER));else if(op.equals("!=")&&g.text())narrow(x.text,g.without(k.lo));
                    return;
                }
                if(op.equals("!="))present(x);else if(op.equals("=="))narrow(x.text,Range.NONE);
                return;
            }
            if((a.logical()||sample(a))&&b.kind==Kind.NUMBER&&(op.equals("==")||op.equals("!="))&&(number(b)==0||number(b)==1)){assume(a,(number(b)==1)==op.equals("=="));return;}
            // z <= z holds everywhere, for a missing z too.
            if(a.kind==Kind.NAME&&b.kind==Kind.NAME&&a.text.equals(b.text)&&(op.equals("==")||op.equals("<=")||op.equals(">=")))return;
            if(a.kind==Kind.NAME&&a.text.equals("_n"))counted(op,b);else if(b.kind==Kind.NAME&&b.text.equals("_n"))counted(turned(op),a);
            if(a.kind==Kind.CALL&&a.text.endsWith("strpos")&&b.kind==Kind.NUMBER&&(number(b)==0&&(op.equals("==")||op.equals("<="))||number(b)==1&&op.equals("<"))){asked(a,false);return;}
            side(a,op,b);side(b,turned(op),a);
            if(op.equals("!=")&&a.kind==Kind.NAME&&b.kind==Kind.NUMBER)struck(a.text);
            if(op.equals("==")||op.equals(">="))every(a,b);if(op.equals("==")||op.equals("<="))every(b,a);
        }
        /** count if x < . gives n, and after sort x the first n observations hold an x. */
        private void above(Expression b,String op){
            String by=keys(row);List<String> g=by.isEmpty()?List.of():List.of(by.split(" "));if(!row.equals(Table.this.row(by)))return;
            String x=descendingKey(by);
            if(x==null&&sort.size()>g.size()&&sort.subList(0,g.size()).equals(g))x=sort.get(g.size());
            if(x==null||value(x).miss==Range.NEVER)return;
            Expression c=b;boolean last=false;Atom in=null;
            // drop in -5/l leaves the observations with _n < _N-5+1.
            if(b.kind==Kind.SUM&&op.equals("<")&&b.text.equals("+")&&b.parts.get(1).kind==Kind.NUMBER&&number(b.parts.get(1))==1)c=b.parts.get(0);
            if(c.kind==Kind.SUM&&(c!=b||op.equals("<="))){if(!c.text.equals("-")||c.parts.get(0).kind!=Kind.NAME||!c.parts.get(0).text.equals("_N"))return;c=c.parts.get(1);last=true;}
            else if(c!=b)return;
            Val z=c.kind==Kind.NAME?val(c.text):null;
            if(z!=null){if(last||z.every==null||!current(z.every.row)||!keys(z.every.row).equals(by)||miss(c.text)!=Range.NEVER)return;in=z.every;}
            else if(g.isEmpty())in=out.counts(c);
            if(in==null||in.names.contains("_n")||in.names.contains("_N")||out.text(x))return;
            View w=any();w=last?w.with(in.e,!in.truth):w.with(List.of(in));if(w.miss(x)==Range.NEVER)narrow(x,value(x).miss(Range.NEVER));
        }
        /** _n < _N leaves an observation below. */
        private void counted(String op,Expression b){
            if((op.equals("<=")||op.equals("<")||op.equals("=="))&&(b.kind!=Kind.NAME||!b.text.equals("_N"))&&b.kind!=Kind.NUMBER)above(b,op);
            // The first observation has the number 1, so _n <= n says that n is not below 1.
            if((op.equals("<=")||op.equals("<")||op.equals("=="))&&b.kind==Kind.NAME&&!b.text.startsWith("_")){Range z=value(b.text);if(!z.empty()&&z.lo<1&&z.hi>=1)narrow(b.text,z.from(1,op.equals("<")));}
            double k=0;
            if(b.kind==Kind.SUM&&b.text.equals("-")&&b.parts.get(1).kind==Kind.NUMBER){k=number(b.parts.get(1));b=b.parts.get(0);}
            if(b.kind!=Kind.NAME||!b.text.equals("_N"))return;
            Range l=left();
            switch(op){case "<":l=l.from(k+1,false);break;case "<=":l=l.from(k,false);break;case "==":l=l.from(k,false).to(k,false);break;case "!=":if(k==0)l=l.from(1,false);break;default:}
            now.put("_l@"+row,l);anew();if(l.hi==0)edges();
            if(l.lo>0)narrow("_N",value("_N").from(l.lo+1,false));
        }
        private void side(Expression a,String op,Expression b){
            if(a.kind==Kind.NUMBER||a.kind==Kind.MISSING)return;
            Range y=of(b);
            if(b.kind==Kind.MISSING){
                // x < . leaves out every missing value, x != . leaves the codes in, and x != .a leaves all others in.
                if(b.text.equals(".")&&(op.equals("<")||op.equals("!=")&&!coded(a,""))||op.equals("!=")&&closes(a,kind(b)))present(a);
                else if((op.equals("==")||op.equals(">="))&&a.kind==Kind.NAME)narrow(a.text,Range.NONE);
                return;
            }
            if(y.empty())return;
            boolean full=y.miss==Range.NEVER,order=op.equals("<=")||op.equals("=="),there=op.equals("<")&&(full||!coded(b,""))||order&&full;int level=order||op.equals("<")?y.miss:Range.OPEN;
            if(there)present(a);else if(level<Range.OPEN)present(a,level);
            if(composed(a)&&!y.lent()){
                boolean up=op.equals(">")&&y.lo>=0||(op.equals(">=")||op.equals("=="))&&y.lo>0,down=full&&(op.equals("<")&&y.hi<=0||(op.equals("<=")||op.equals("=="))&&y.hi<0);
                if(up||down||op.equals("!=")&&y.point()&&y.lo==0)say(a,true);
                if(up)say(Expression.comparing(a,">",ZERO),true);else if(down)say(Expression.comparing(a,"<",ZERO),true);else if(op.equals(">=")&&y.lo==0)say(Expression.comparing(a,">=",ZERO),true);
            }
            // firmid == firmid[_n-1] after sort firmid: the first observation has nothing above it, so only an empty firmid could be true there.
            if(op.equals("==")&&a.kind==Kind.NAME&&b.kind==Kind.UNKNOWN&&row.startsWith("|")&&!sort.isEmpty()&&sort.get(0).equals(a.text)&&b.text.replace(" ","").equals(a.text+"[_n-1]")&&value("_n").lo<2&&(value(a.text).miss<=Range.VOID&&!value(a.text).text()||numeric(a.text)))narrow("_n",value("_n").from(2,false));
            // x + 1 > 2 and 2*x > 4 are read as a condition on x.
            for(int i=0;i<4&&(a.kind==Kind.SUM||a.kind==Kind.PRODUCT||a.kind==Kind.QUOTIENT)&&a.parts.get(1).kind==Kind.NUMBER;i++){
                double k=number(a.parts.get(1));if(Double.isNaN(k)||k==0&&a.kind!=Kind.SUM)return;
                y=a.kind==Kind.SUM?y.plus(Range.at(a.text.equals("-")?k:-k)):a.kind==Kind.PRODUCT?y.over(Range.at(k)):y.times(Range.at(k));
                if(k<0&&a.kind!=Kind.SUM)op=turned(op);
                a=a.parts.get(0);
            }
            // abs(t-4000) <= 3000
            if(a.kind==Kind.CALL&&a.text.equals("abs")&&a.parts.size()==1&&a.parts.get(0).kind==Kind.SUM&&a.parts.get(0).parts.get(0).kind==Kind.NAME&&a.parts.get(0).parts.get(1).kind==Kind.NUMBER){
                Expression z=a.parts.get(0);String v=z.parts.get(0).text;double k=number(z.parts.get(1));if(z.text.equals("+"))k=-k;
                if(op.startsWith("<")&&full&&!Double.isNaN(k)&&!Double.isInfinite(y.hi))narrow(v,value(v).from(k-y.hi,y.below||op.equals("<")).to(k+y.hi,y.below||op.equals("<")));
                return;
            }
            if(a.kind==Kind.CALL&&a.text.equals("abs")&&a.parts.size()==1&&a.parts.get(0).kind==Kind.NAME){
                Range x=value(a.parts.get(0).text);String v=a.parts.get(0).text;
                if(op.startsWith("<")&&full)narrow(v,x.from(-y.hi,y.below||op.equals("<")).to(y.hi,y.below||op.equals("<")));
                else if(op.startsWith(">")&&(y.lo>0||y.lo==0&&op.equals(">")))narrow(v,x.without(0));
                return;
            }
            if(a.kind==Kind.UNKNOWN&&shifts(a.text)&&(op.equals(">")&&y.lo>=0||op.equals(">=")&&y.lo>0||op.equals("!=")&&y.point()&&y.lo==0))say(a,true);
            if(a.kind!=Kind.NAME)return;
            Range x=value(a.text);
            switch(op){
                case "<":if(full)x=x.to(y.hi,true);break;
                case "<=":if(full)x=x.to(y.hi,y.below);break;
                case ">":x=x.from(y.lo,true);break;
                case ">=":x=x.from(y.lo,y.above);break;
                case "==":if(full)x=x.meet(y.plain());else x=x.from(y.lo,y.above).to(y.hi,y.below);break;
                default:if(y.point()&&full){Range o=x;x=x.without(y.lo);if(x.equal(o))other(a.text,y.lo);}
            }
            narrow(a.text,there?x.miss(Range.NEVER):x.miss>level?x.miss(level):x);
        }
        /** recode x (1/5=1) (missing=9), gen(g): where g is not 9, x is there. */
        private void other(String v,double c){
            Val x=val(v);if(x==null||x.ways.size()<2||deep>20)return;Range r=value(v);List<Atom> all=null;boolean any=false;
            for(Way w:x.ways){
                if(w.value.point()&&w.value.miss==Range.NEVER&&w.value.lo==c){any=true;continue;}
                Range z=w.value.meet(r);if(z.empty()&&!((r.empty()||r.miss>Range.NEVER)&&w.value.miss>Range.NEVER))continue;
                if(all==null)all=new ArrayList<>(w.all);else all.removeIf(a->{for(Atom b:w.all)if(a.same(b))return false;return true;});
            }
            if(any&&all!=null)for(Atom a:all){View w=counted(a.row);w.deep=deep+1;w.assume(a.e,a.truth);}
        }
        /** The kinds of missing value that a name cannot have where this holds: k != .d, or !inlist(k, ., .d). */
        void barred(Expression e,boolean truth,Map<String,String> out){barred(e,truth,out,0);}
        private void barred(Expression e,boolean truth,Map<String,String> out,int depth){
            if(depth>12)return;
            if(e.kind==Kind.NOT){barred(e.parts.get(0),!truth,out,depth+1);return;}
            if((e.kind==Kind.AND||e.kind==Kind.OR)&&(e.kind==Kind.AND)==truth){for(Expression x:e.parts)barred(x,truth,out,depth+1);return;}
            if(e.kind==Kind.NAME){flagged(e.text,0,!truth,out,depth+1);return;}
            if(e.parts.size()<2)return;Expression a=e.parts.get(0);
            if(e.kind==Kind.COMPARE&&(e.text.equals("==")||e.text.equals("!="))){
                Expression n=a,k=e.parts.get(1);if(n.kind==Kind.NUMBER){Expression x=n;n=k;k=x;}
                if(n.kind==Kind.NAME&&k.kind==Kind.NUMBER){double x=number(k.text);if(!Double.isNaN(x))flagged(n.text,x,e.text.equals("==")==truth,out,depth+1);return;}
            }
            // Extended codes follow the ordinary dot in alphabetical order.
            // For example, drop if x > . rules out each letter but keeps the dot.
            if(e.kind==Kind.COMPARE&&("<".equals(e.text)||">".equals(e.text)||"<=".equals(e.text)||">=".equals(e.text))){
                Expression b=e.parts.get(1);boolean reversed=a.kind==Kind.MISSING;
                Expression name=reversed?b:a,point=reversed?a:b;
                if(name.kind==Kind.NAME&&point.kind==Kind.MISSING){
                    String codes=".abcdefghijklmnopqrstuvwxyz";int at=codes.indexOf(kind(point));
                    if(at>=0){
                        boolean lower=(e.text.charAt(0)=='<')!=reversed,closed=e.text.endsWith("=");
                        int edge=at+(lower==closed?1:0);
                        String excluded=lower==truth?codes.substring(edge):codes.substring(0,edge);
                        if(!excluded.isEmpty())out.merge(name.text,excluded,Val::gaps);
                    }
                    return;
                }
            }
            if(e.kind==Kind.COMPARE&&e.text.equals(truth?"!=":"==")){Expression b=e.parts.get(1);if(a.kind==Kind.MISSING){Expression x=a;a=b;b=x;}if(a.kind==Kind.NAME&&b.kind==Kind.MISSING)out.merge(a.text,kind(b),Val::gaps);}
            else if(e.kind==Kind.CALL&&!truth&&e.text.equals("inlist")&&a.kind==Kind.NAME)for(Expression b:e.parts.subList(1,e.parts.size()))if(b.kind==Kind.MISSING)out.merge(a.text,kind(b),Val::gaps);
        }
        /** The same through a flag: refused == 0 after gen refused = income == .a. The flag is this number, or it is any other. */
        private void flagged(String name,double k,boolean is,Map<String,String> out,int depth){
            Val x=val(name);if(x==null||depth>12)return;
            if(x.made!=null&&x.made.value!=null){
                Kind t=x.made.value.kind;boolean yes=t==Kind.COMPARE||t==Kind.AND||t==Kind.OR||t==Kind.NOT||t==Kind.CALL&&(x.made.value.text.equals("inlist")||x.made.value.text.equals("missing")||x.made.value.text.equals("mi"));
                if(yes&&(k==0||k==1)&&(is||x.made.given==null))barred(x.made.value,(k==1)==is,out,depth+1);
                return;
            }
            Map<String,String> all=null;
            for(Way w:x.ways){
                if(is?w.value.empty()||w.value.text()||k<w.value.lo||k>w.value.hi:w.value.point()&&w.value.lo==k&&w.value.miss==Range.NEVER)continue;
                Map<String,String> one=new HashMap<>();for(Atom a:w.all)barred(a.e,a.truth,one,depth+1);
                if(all==null)all=one;else{all.keySet().retainAll(one.keySet());for(Map.Entry<String,String> z:all.entrySet()){StringBuilder b=new StringBuilder();for(char c:z.getValue().toCharArray())if(one.get(z.getKey()).indexOf(c)>=0)b.append(c);z.setValue(b.toString());}}
            }
            if(all!=null)for(Map.Entry<String,String> z:all.entrySet())if(!z.getValue().isEmpty())out.merge(z.getKey(),z.getValue(),Val::gaps);
        }
        /** This kind of missing value was only given where something held that does not hold here. */
        private boolean elsewhere(Val x,char c){
            boolean any=false;
            for(Fact f:x.only)if(f.level==c){any=true;boolean no=false;for(Atom a:f.all){Boolean b=is(a.e);no|=b!=null&&b!=a.truth;}if(!no)return false;}
            return any;
        }
        private String kind(Expression b){return b.text.length()>1?b.text.substring(1):".";}
        /** A cutoff is not an enumeration of the missing codes. For example, excluding
         * everything from .b onwards says nothing about the presence of .a. */
        private boolean missingBound(Expression e,String name){
            if(e==null||e.kind!=Kind.COMPARE||!(e.text.startsWith("<")||e.text.startsWith(">")))return false;
            Expression a=e.parts.get(0),b=e.parts.get(1);
            if(a.kind==Kind.MISSING){Expression swap=a;a=b;b=swap;}
            return a.kind==Kind.NAME&&a.text.equals(name)&&b.kind==Kind.MISSING&&b.text.length()==2;
        }
        boolean orderedCodes(String name){
            for(Atom a:said.ones(name))if(missingBound(a.e,name))return true;
            return false;
        }
        /** The rows reaching this test exclude . and at least one letter on this field.
         * A cutoff such as x<.b belongs to the ordered-code rule, not the list rule. */
        boolean partialList(String name,boolean strict){
            Map<String,String> removed=null;
            for(Atom a:said.ones(name)){
                Expression e=a.e;
                if(missingBound(e,name))return false;
                if(e.kind==Kind.COMPARE&&e.text.equals(a.truth?"!=":"==")
                    &&(e.parts.get(0).kind==Kind.MISSING||e.parts.get(1).kind==Kind.MISSING)
                    ||e.kind==Kind.CALL&&!a.truth&&e.text.equals("inlist")){
                    if(removed==null)removed=new HashMap<>();
                    barred(e,a.truth,removed);
                }
            }
            if(removed==null)return false;
            String list=removed.getOrDefault(name,"");
            return list.indexOf('.')>=0&&list.length()>1&&list.length()<27
                &&(!strict||miss(name)>Range.RARE&&remainingCode(name,list));
        }
        /** Only predicates whose meaning on a missing value is known exactly.
         * Ignore arithmetic, macros and comparisons against computed cutoffs. */
        private boolean codeTest(Expression e,int depth){
            if(depth>12)return false;
            if(e.kind==Kind.AND||e.kind==Kind.OR||e.kind==Kind.NOT){
                for(Expression x:e.parts)if(!codeTest(x,depth+1))return false;
                return true;
            }
            if(e.kind==Kind.COMPARE){
                Expression a=e.parts.get(0),b=e.parts.get(1);
                return a.kind==Kind.NAME&&b.kind==Kind.MISSING||b.kind==Kind.NAME&&a.kind==Kind.MISSING;
            }
            if(e.kind!=Kind.CALL||e.parts.isEmpty()||e.parts.get(0).kind!=Kind.NAME)return false;
            if(e.text.equals("mi")||e.text.equals("missing"))return e.parts.size()==1;
            if(!e.text.equals("inlist")||e.parts.size()<2)return false;
            for(Expression x:e.parts.subList(1,e.parts.size()))if(x.kind!=Kind.MISSING&&x.kind!=Kind.NUMBER)return false;
            return true;
        }
        /** A previous keep or assert can limit x to observed values, . and .q.
         * Once . and .q are excluded, no unmentioned code can have survived.
         * Use facts held before this test, never its result or a future write. */
        private boolean excludesAll(String name,String removed){
            if(load<0||closed||ours||simple||!filed(name))return false;
            StringBuilder left=null;
            for(Atom a:said.base.single(name)){
                if(!codeTest(a.e,0))continue;
                if(left==null)left=new StringBuilder(Val.gaps(".abcdefghijklmnopqrstuvwxyz",removed,true));
                for(int i=left.length()-1;i>=0;i--){
                    Boolean holds=a.e.at(name,left.charAt(i),0);
                    if(holds!=null&&holds!=a.truth)left.deleteCharAt(i);
                }
                if(left.length()==0)return true;
            }
            return false;
        }
        /** The strict check also sees exclusions made by the current command. */
        boolean remainingCode(String name,String removed){
            if(!coded(Expression.all(name),removed))return false;
            Val x=val(name);
            return !excludesAll(name,x==null?removed:Val.gaps(removed,x.less));
        }
        /** Every kind of missing value that can stand in this variable is one of these. */
        private boolean closes(Expression a,String named){return closes(a,named,null);}
        private boolean closes(Expression a,String named,Expression pending){
            if(a.kind!=Kind.NAME)return false;Val x=val(a.text);String all=x==null?null:x.gaps();if(x!=null)named=Val.gaps(named,x.less);
            if(all==null&&excludesAll(a.text,named))return true;
            // Keep the literal-list convention. An ordered cutoff may have contributed many
            // inferred letters to named, even though the author wrote only its endpoint.
            if(all==null)return named.indexOf('.')>=0&&(!coded(a,named)||CODES<3&&named.length()>1&&!coded(a,named,true)
                &&!(load>=0&&!closed&&!ours&&!simple&&filed(a.text)&&(missingBound(pending,a.text)||orderedCodes(a.text))));
            for(char c:all.toCharArray())if(named.indexOf(c)<0&&!elsewhere(x,c))return false;return true;
        }
        /** A prior code in this column can still reach this assignment.
         * Looking ahead for codes elsewhere in the file would count tests and future writes. */
        boolean recorded(String name,Expression where){
            Val x=val(name);
            if(x==null)return false;
            for(char c:x.recorded().toCharArray())
                if(c!='.'&&!elsewhere(x,c)&&(where==null||!Boolean.FALSE.equals(where.at(name,c,0))))return true;
            return false;
        }
        /** A named code may still be present. Respect exclusions, including
         * count if x == .r followed by assert r(N) == 0. */
        boolean inquired(String name,Expression where){
            if(inquiries.isEmpty())return false;
            Val x=val(name);
            if(x!=null&&x.gaps()!=null)return false;
            long at=stamp(name);
            letters:for(char c='a';c<='z';c++){
                Long then=inquiries.get(name+"."+c);
                if(then==null||then!=at||x!=null&&(x.less.indexOf(c)>=0||elsewhere(x,c))
                    ||Boolean.FALSE.equals(where.at(name,c,0)))continue;
                for(Atom a:truths.single(name)){
                    Boolean holds=a.e.at(name,c,0);
                    if(holds!=null&&holds!=a.truth)continue letters;
                }
                return true;
            }
            return false;
        }
        /** A code that is not among these can stand in this variable. */
        boolean coded(Expression a,String known){return coded(a,known,false);}
        private boolean coded(Expression a,String known,boolean written){
            if(a.kind==Kind.NAME){Val x=val(a.text);if(x!=null&&x.gaps!=null){for(char c:x.gaps.toCharArray())if(c!='.'&&known.indexOf(c)<0&&!elsewhere(x,c))return true;return false;}}
            if(a.kind!=Kind.NAME&&a.kind!=Kind.UNKNOWN)return false;boolean more=false;Val z=a.kind==Kind.NAME?val(a.text):null;for(char c:(written?out.written(a.text,load):out.codes(a.kind==Kind.NAME?a.text:"",load)).toCharArray())more|=known.indexOf(c)<0&&(z==null||z.less.indexOf(c)<0&&!elsewhere(z,c));
            if(!more||a.kind==Kind.UNKNOWN)return more;if(z==null&&simple&&!closed)return false;Val x=val(a.text);return x==null||!x.plain;
        }
        /** inlist(g, "low", "high") */
        private void worded(String v,List<Expression> p,boolean truth){
            Range all=null;for(Expression y:p.subList(1,p.size())){
                Range k=y.kind==Kind.TEXT?worded(y):null;
                if(!truth){Range g=value(v);if(k!=null&&!k.empty()&&g.text())narrow(v,g.without(k.lo));continue;}
                if(k==null)return;all=all==null?k:all.hull(k);
            }
            if(!truth||all==null||all.empty())return;Range g=value(v);if(g.empty()||!g.text()&&!Double.isInfinite(g.lo))return;
            narrow(v,g.meet(all).miss(Math.min(g.miss,all.miss)));
        }
        private void asked(Expression e,boolean truth){
            String f=e.text;List<Expression> p=e.parts;
            if(sample(e)){narrow("e(sample)",Range.at(truth?1:0));return;}
            if(f.equals("missing")||f.equals("mi")){
                if(!truth)for(Expression x:p)present(x);
                else if(p.size()==1&&p.get(0).kind==Kind.NAME)narrow(p.get(0).text,Range.NONE);
                return;
            }
            if(f.equals("inlist")&&p.size()>1){
                Expression x=p.get(0);boolean name=x.kind==Kind.NAME,dot=false;Range r=null;String known="";
                for(Expression y:p.subList(1,p.size())){
                    // inlist(s, "", "na") is false, so s is not empty.
                    if(y.kind==Kind.TEXT){if(!truth&&name)for(Expression z:p.subList(1,p.size()))if(z.kind==Kind.TEXT&&z.text.isEmpty()){present(x);break;}if(name)worded(x.text,p,truth);return;}
                    Range c=of(y);r=r==null?c:r.hull(c);
                    if(!truth){if(y.kind==Kind.MISSING){if(y.text.equals("."))dot=true;else known+=y.text.substring(1);}else if(name&&c.point()&&c.miss==Range.NEVER)narrow(x.text,value(x.text).without(c.lo));}
                }
                if(dot&&!coded(x,known)||!truth&&!known.isEmpty()&&closes(x,dot?"."+known:known))present(x);
                if(truth&&r!=null&&r.miss==Range.NEVER){present(x);if(name)narrow(x.text,value(x.text).meet(r.plain()));}
                if(!truth&&name)struck(x.text);
                return;
            }
            if(f.equals("inrange")&&p.size()==3){
                Expression one=p.get(0),top=p.get(2);
                if(one.kind==Kind.NAME&&one.text.equals("_n")){
                    // in 1/n is the same as _n <= n.
                    if(truth){if(top.kind==Kind.NAME&&!top.text.equals("_N"))say(Expression.all("_n<="+top.text),true);counted("<=",top);}
                    else if(top.kind==Kind.NAME&&top.text.equals("_N"))counted("<",p.get(1));
                }
                if(!truth){
                    // Of 80 observations, those that are not in 75/80 are the first 74.
                    if(one.kind!=Kind.NAME)return;Range x=value(one.text),lo=of(p.get(1)),hi=of(top);
                    if(x.empty()||!lo.point()||!hi.point()||lo.miss>Range.NEVER||hi.miss>Range.NEVER||lo.lo>hi.lo)return;
                    if(x.hi<=hi.lo&&x.lo<lo.lo)narrow(one.text,x.to(lo.lo,true));else if(x.lo>=lo.lo&&x.hi>hi.lo)narrow(one.text,x.from(hi.lo,true));
                    // Below 2000, from 2000 to 4000 and above 4000: every number is in one of the three.
                    else if(x.lo>=lo.lo&&x.hi<=hi.lo&&x.miss==Range.NEVER)narrow(one.text,x.from(hi.lo,true));
                    else if(!one.text.equals("_n")){Expression n=Expression.all(one.text+">="+Values.text(lo.lo).replaceFirst("^(-.*)$","($1)")+" & "+one.text+"<="+Values.text(hi.lo).replaceFirst("^(-.*)$","($1)"));if(n!=null)assume(n,false);}
                    return;
                }
                present(p.get(0));Range lo=of(p.get(1)),hi=of(p.get(2));
                // inrange(x,a,b) takes a missing a for no limit at all.
                if(one.kind==Kind.NAME&&p.get(1).kind==Kind.NAME&&lo.miss==Range.NEVER)say(Expression.all(one.text+">="+p.get(1).text),true);
                if(one.kind==Kind.NAME&&top.kind==Kind.NAME&&hi.miss==Range.NEVER)say(Expression.all(one.text+"<="+top.text),true);
                if(p.get(0).kind==Kind.NAME){Range x=value(p.get(0).text);if(!lo.empty()&&lo.miss==0)x=x.from(lo.lo,false);if(!hi.empty()&&hi.miss==0)x=x.to(hi.hi,false);narrow(p.get(0).text,x.miss(Range.NEVER));}
                return;
            }
            // egen key = concat(region sector): without a point in the key, no part of it is missing.
            if(!truth&&(f.equals("strpos")||f.equals("ustrpos"))&&p.size()==2&&p.get(0).kind==Kind.NAME&&p.get(1).kind==Kind.TEXT&&p.get(1).text.equals(Values.POINT)){
                Val k=val(p.get(0).text);if(k!=null&&k.made!=null&&k.made.value!=null&&k.made.value.kind==Kind.CALL&&k.made.value.text.equals("concat"))for(Expression x:k.made.value.parts)present(x);
                return;
            }
            if(!truth)present(e);
        }
    }
    private static String turned(String op){return op.charAt(0)=='<'?">"+op.substring(1):op.charAt(0)=='>'?"<"+op.substring(1):op;}
    static String opposite(String op){switch(op){case "<":return ">=";case "<=":return ">";case ">":return "<=";case ">=":return "<";case "==":return "!=";default:return "==";}}
    static final Expression FIRST=Expression.all("_n==1"),LAST=Expression.all("_n==_N"),ZERO=Expression.all("0");
    private static final Set<String> TWO=Set.of("mod","comb","rgamma","rbeta","rnbinomial","irecode");
    /** A text made of another text, or of a number. */
    private static final Set<String> TELLS=Set.of("string","strofreal","trim","strtrim","stritrim","itrim","ltrim","rtrim","strltrim","strrtrim","ustrtrim","upper","lower","proper","strupper","strlower","strproper","ustrupper","ustrlower","substr","usubstr","subinstr","usubinstr","word","abbrev"),
        CUTS=Set.of("substr","usubstr","subinstr","usubinstr","word","abbrev"),PARTS=Set.of("month","day","quarter","week","halfyear","doy","dow","hh","mm","ss","year");
    static double year(double day){return LocalDate.ofEpochDay((long)Math.floor(day)-3653).getYear();}
    static double start(double month){return LocalDate.of(1960,1,1).plusMonths((long)Math.floor(month)).toEpochDay()+3653;}
    static double exact(Expression e,int k,Map<String,double[]> with){
        switch(e.kind){
            case NUMBER:return number(e);
            case NAME:if(e.text.equals("_pi"))return Math.PI;double[] c=with.get(e.text);return c==null?Double.NaN:c[k];
            case NEGATE:return -exact(e.parts.get(0),k,with);
            case SUM:{double a=exact(e.parts.get(0),k,with),b=exact(e.parts.get(1),k,with);return e.text.equals("-")?a-b:a+b;}
            case PRODUCT:return exact(e.parts.get(0),k,with)*exact(e.parts.get(1),k,with);
            case QUOTIENT:{double b=exact(e.parts.get(1),k,with);return b==0?Double.NaN:exact(e.parts.get(0),k,with)/b;}
            case POWER:{double a=exact(e.parts.get(0),k,with),b=exact(e.parts.get(1),k,with);return a==0&&b<0?Double.NaN:Math.pow(a,b);}
            case COMPARE:{
                double a=exact(e.parts.get(0),k,with),b=exact(e.parts.get(1),k,with);if(Double.isNaN(a+b))return Double.NaN;boolean t;
                switch(e.text){case "<":t=a<b;break;case "<=":t=a<=b;break;case ">":t=a>b;break;case ">=":t=a>=b;break;case "==":t=a==b;break;default:t=a!=b;}
                return t?1:0;
            }
            case AND:case OR:{boolean and=e.kind==Kind.AND,t=and;for(Expression x:e.parts){double a=exact(x,k,with);if(Double.isNaN(a))return a;if(and)t&=a!=0;else t|=a!=0;}return t?1:0;}
            case NOT:{double a=exact(e.parts.get(0),k,with);return Double.isNaN(a)?a:a==0?1:0;}
            case CALL:{
                int p=e.parts.size();double[] x=new double[p];for(int i=0;i<p;i++){if(e.text.equals("cond")&&i>0)break;x[i]=exact(e.parts.get(i),k,with);if(Double.isNaN(x[i]))return x[i];}
                if(p==0)return Double.NaN;double a=x[0];
                switch(e.text){
                    case "ceil":return Math.ceil(a);case "floor":return Math.floor(a);case "int":case "trunc":return a<0?Math.ceil(a):Math.floor(a);case "abs":return Math.abs(a);
                    case "float":return p==1?Range.floatValue(a):Double.NaN;
                    case "round":return p==1?Math.floor(a+.5):Double.NaN;
                    case "mod":return p==2&&x[1]>0?a-x[1]*Math.floor(a/x[1]):Double.NaN;
                    case "cond":return p==3?exact(e.parts.get(a!=0?1:2),k,with):Double.NaN;
                    case "min":{for(double y:x)a=Math.min(a,y);return a;}case "max":{for(double y:x)a=Math.max(a,y);return a;}
                    case "sqrt":return a<0?Double.NaN:Math.sqrt(a);case "exp":return Math.exp(a);case "ln":case "log":return a<=0?Double.NaN:Math.log(a);
                    case "inlist":{for(int i=1;i<p;i++)if(x[i]==a)return 1;return 0;}case "inrange":return p==3?a>=x[1]&&a<=x[2]?1:0:Double.NaN;
                    case "missing":case "mi":return 0;
                    case "ym":return p==2&&x[1]>=1&&x[1]<=12?(a-1960)*12+x[1]-1:Double.NaN;case "yq":return p==2&&x[1]>=1&&x[1]<=4?(a-1960)*4+x[1]-1:Double.NaN;
                    default:
                }
                if(Math.abs(a)>1e6||Moments.outsideDay(a))return Double.NaN;LocalDate d=LocalDate.ofEpochDay((long)Math.floor(a)-3653);
                switch(e.text){
                    case "year":case "yofd":return d.getYear();case "month":return d.getMonthValue();case "day":return d.getDayOfMonth();case "quarter":return (d.getMonthValue()+2)/3;case "halfyear":return d.getMonthValue()<7?1:2;
                    case "mofd":return (d.getYear()-1960)*12+d.getMonthValue()-1;case "qofd":return (d.getYear()-1960)*4+(d.getMonthValue()-1)/3;
                    case "dofm":return Math.abs(a)<9000?start(a):Double.NaN;case "dofq":return Math.abs(a)<3000?start(a*3):Double.NaN;
                    default:return Double.NaN;
                }
            }
            default:return Double.NaN;
        }
    }
    /** The normal distribution, right to about 15 digits (Hart 1968, as in West 2005). */
    static double cdf(double x){
        if(x<-37)return 0;if(x>8.2)return 1;
        double z=Math.abs(x),e=Math.exp(-z*z/2),p;
        if(z<7.07106781186547){
            double a=((((((3.52624965998911e-2*z+.700383064443688)*z+6.37396220353165)*z+33.912866078383)*z+112.079291497871)*z+221.213596169931)*z+220.206867912376);
            double b=(((((((8.83883476483184e-2*z+1.75566716318264)*z+16.064177579207)*z+86.7807322029461)*z+296.564248779674)*z+637.333633378831)*z+793.826512519948)*z+440.413735824752);
            p=e*a/b;
        }else p=e/(z+1/(z+2/(z+3/(z+4/(z+.65)))))/2.506628274631;
        return x<0?p:1-p;
    }
    static double quantile(double p){double lo=-38,hi=38;for(int i=0;i<60;i++){double m=(lo+hi)/2;if(cdf(m)<p)lo=m;else hi=m;}return (lo+hi)/2;}
}
