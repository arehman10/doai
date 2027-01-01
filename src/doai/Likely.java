package doai;

import java.util.*;
import java.util.regex.*;

/**
 * What the lines above make likely, where Guards asks for a proof.
 * A test such as "x > 5" on its own is reported until a proof rules missing values out. A test inside a longer
 * condition or against a date is reported only when nothing in the file speaks against it: a first value of a
 * group, a merge followed by "keep if _merge==3", a loop over q1-q9, random numbers from any function.
 * These facts silence a finding and never cause one. They end wherever a line can bring missing values back.
 */
final class Likely {
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    private static final String V=Logic.V,OPEN="doai_any_";
    private static final Pattern MADE=Pattern.compile(OPEN+"(\\d+)z"),MACRO=Pattern.compile("`(\\w+)'"),END=Pattern.compile("("+V+")\\[\\s*(\\d{1,4}|_N)\\s*\\]"),BEFORE=Pattern.compile("("+V+")\\[\\s*_n\\s*-\\s*1\\s*\\]");
    /** Commands that say something here although nothing is known yet. */
    static final Set<String> READS=Set.of("save","saveold","use","merge","append","joinby","predict","tsset","xtset","fillin","xtile","mark","marksample","markout","reshape","input","count","preserve","rename","isid","collapse","contract","postfile","frame","frames","cwf","svmat","matrix","mat","matr","sa","sav","u","us","pres","app","appe","mer","merg");
    /** Library.command leaves these short forms as they are. */
    private static final Map<String,String> LONG=Map.ofEntries(Map.entry("mat","matrix"),Map.entry("matr","matrix"),Map.entry("sa","save"),Map.entry("sav","save"),Map.entry("u","use"),Map.entry("us","use"),
        Map.entry("pres","preserve"),Map.entry("app","append"),Map.entry("appe","append"),Map.entry("mer","merge"),Map.entry("merg","merge"),Map.entry("rest","restore"),Map.entry("as","assert"),Map.entry("ass","assert"));
    /** These run code that nobody can read here. Most of it leaves the variables as they are. */
    private static final Set<String> ELSEWHERE=Set.of("do","run","include","mata","python","java","mi","recast");
    private static final Set<String> RANDOM=Set.of("rpoisson","rgamma","rchi2","rt","rbeta","rexponential","rbinomial","rnbinomial","rlogistic","rweibull","rhypergeometric","rcauchy","rlaplace","rigaussian","runiform","runiformint","rnormal","uniform","invnorm"),
        /** With complete numbers in, these give a number in all but odd cases. */
        PASSES=Set.of("abs","int","floor","ceil","trunc","sign","round","exp","mod","normal","normalden","invlogit","ym","yq","yw","yh","mdy","hms","dhms","mdyhms","hours","minutes","seconds","year","month","day","dow","doy","quarter","week","halfyear",
            "mofd","qofd","wofd","hofd","yofd","dofm","dofq","dofw","dofh","dofy","dofc","cofd","hh","mm","ss","sin","cos","atan","max","min"),
        MEANS=Set.of("min","max","mean","median","mode"),EGEN=Set.of("min","max","mean","median","iqr","rank","std","pctile","pc"),ROWS=Set.of("rowmin","rowmax","rowmean","rowmedian","rowfirst","rowlast");
    private static final Pattern XTILE=rx("^xtile\\s+("+V+")\\s*=\\s*([^,\\[]+?)\\s*(?:\\[[^\\]]*\\]\\s*)?(?:,.*)?$"),PREDICT=rx("^predict\\s+(?:(?:double|float)\\s+)?("+V+")\\s*(?:if\\s+e\\(sample\\)\\s*)?(?:,.*)?$"),
        STATS=rx("("+V+")\\s*=\\s*\\(?\\s*(?:[re]\\(N\\)|_N)"),J=rx("\\bj\\s*\\(\\s*("+V+")"),I=rx("\\bi\\s*\\(([^()]*)\\)"),GEN=rx("\\bg(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*("+V+")\\s*\\)"),
        KEEP=rx("\\b(?:keep|assert)\\s*\\(([^()]*)\\)"),EACH=rx("^(foreach|forv\\w*)\\s++("+V+")\\s*+(=|in\\b|of\\s++\\w+)\\s*+(.*+)$"),NONE=rx("^as(?:s(?:e(?:rt?)?)?)?\\s+r\\(N\\)\\s*==\\s*0\\s*$"),
        POSTS=rx("^postfile\\s+\\S+\\s+(.*?)\\s+using\\b.*$"),MOVES=rx("^(?:frames?\\s+cha\\w*\\s+|cwf\\s+)("+V+")\\s*$"),BLOCK=rx("^frames?\\s+("+V+")\\s*\\{$"),CREATES=rx("^frames?\\s+cr\\w*\\s+("+V+")\\s*(.*)$"),INTO=rx("\\binto\\s*\\(\\s*("+V+")"),
        TYPE=rx("byte|int|long|float|double|str(?:\\d+|l)?"),INPUT=rx("^\\s*(?:(?:qui\\w*|cap\\w*|noi\\w*)\\s*:?\\s+)*inp(?:ut?)?\\b([^\\n]*)\\R"),
        USING=rx("\\busing\\s+(.+)$"),SAVE=rx("^\\s*(?:(?:qui\\w*|cap\\w*|noi\\w*)\\s*:?\\s+)*sa(?:v(?:e(?:old)?)?)?\\s+(.+)$"),USE=rx("^\\s*(?:(?:qui\\w*|cap\\w*|noi\\w*)\\s*:?\\s+)*u(?:s(?:e)?)?\\s+(.+)$"),
        STORES=rx("\\bst_(?:s?store|addobs|addvar|drop|keep)|\\bstata\\s*\\(");

    /** Patterns of names, each of them once. A name is compared with them only the first time after a change. */
    private static final class Wide {
        private final Map<String,Shape> shapes=new LinkedHashMap<>();private final Map<String,Boolean> seen=new HashMap<>();
        boolean isEmpty(){return shapes.isEmpty();}
        boolean has(String text){return shapes.containsKey(text);}
        /** True when the pattern is in the list now. A list of 200 takes no more. */
        boolean add(Shape p){
            String t=p.toString();if(shapes.containsKey(t))return true;
            if(shapes.size()>=200)return false;
            shapes.put(t,p);seen.clear();return true;
        }
        void add(Wide other){for(Shape p:other.shapes.values())add(p);}
        void remove(String text){if(shapes.remove(text)!=null)seen.clear();}
        void clear(){shapes.clear();seen.clear();}
        boolean matches(String v){
            if(shapes.isEmpty())return false;
            Boolean b=seen.get(v);if(b!=null)return b;
            b=false;for(Shape p:shapes.values())if(p.matches(v)){b=true;break;}
            seen.put(v,b);return b;
        }
    }
    /** All that is likely at one point, kept for a file, for preserve or for the rows of a merge. */
    private static final class Kept {
        final Set<String> good,bad;final Wide wide=new Wide(),worse=new Wide();final boolean every;final int at;
        Kept(Set<String> good,Set<String> bad,Wide wide,boolean every,int at){this.good=good;this.bad=bad;this.wide.add(wide);this.every=every;this.at=at;}
        boolean test(String v){
            if(good.contains(v))return true;
            if(bad.contains(v)||worse.matches(v))return false;
            if(every)return true;
            if(wide.matches(v))return true;
            return false;
        }
    }
    private static class Names {
        final Set<String> names;final int at;
        Names(Set<String> names,int at){this.names=names;this.at=at;}
    }
    /** gen tax = .2*net if net > 0: the variable has a value wherever one of these conditions holds and none of the open names is missing. */
    private static final class Place {
        final List<Expression> where=new ArrayList<>();final Set<String> open=new LinkedHashSet<>(),names=new LinkedHashSet<>();final int at;final String text;
        Place(Place old,Expression e,String s,Set<String> open,int at){
            if(old!=null){where.addAll(old.where);this.open.addAll(old.open);names.addAll(old.names);}
            if(e!=null){where.add(e);e.names(names);}
            this.open.addAll(open);this.at=old==null?at:old.at;text=(old==null?"":old.text+";")+s;
        }
    }
    private static final class Row extends Names {
        final boolean missing;
        Row(Set<String> names,int at,boolean missing){super(names,at);this.missing=missing;}
        boolean open(){for(String x:names)if(wild(x))return true;return false;}
    }
    private static final class State {
        final Set<String> good=new HashSet<>(),bad=new HashSet<>();
        /** A loop has cleaned q1-q9, or a list that nobody can read (every). */
        final Wide wide=new Wide();boolean every;
        /** The variable is missing only where one of these is, as a month made from a date. */
        final Map<String,Names> from=new HashMap<>();
        /** Where the variable, or e(sample), is true, these are not missing. */
        final Map<String,Names> with=new HashMap<>();
        /** Where the variable is not missing, these are not either: a prediction needs all variables of the model. */
        final Map<String,Names> needs=new HashMap<>();
        /** When a variable last may have gained a missing value, and when it was last written. */
        final Map<String,int[]> times=new HashMap<>();
        int gone(String v){int[] t=times.get(v);return t==null?0:t[0];}
        int wrote(String v){int[] t=times.get(v);return t==null?0:t[1];}
        Set<String> time=Set.of(),aliases=new HashSet<>();
        /** Means and the like, which fill gaps: replace age = mage if age == . */
        final Set<String> means=new HashSet<>();
        final Map<String,Place> placed=new HashMap<>();
        /** gen visit = _n in groups, with the group, and the variables that are missing only in its first row. "size" stands for gen n = _N. */
        final Map<String,String> counters=new HashMap<>(),starts=new HashMap<>();
        /** gen first = _n==1 in groups: 1 and the group. gen later = _n>1: 0 and the group. */
        final Map<String,String> heads=new HashMap<>();
        /** egen m = rowmiss(pay*): where m is 0, all of these are known. */
        final Map<String,Row> rowed=new HashMap<>();
        /** Patterns of names that may have got a missing value again. */
        final Wide worse=new Wide();
        /** The group in which L.x looks for the row before, after xtset id year. */
        String panel;
        /** Every group has at least this many rows: bys id: keep if _N==2. */
        int least=1;
        /** Only observations of the last estimation are left, or it has used all of them. */
        boolean sample,full;
        /** All variables of the last estimation could be read, it had an if, and its residuals exist only where it was run. */
        boolean read,limited,own;
        Kept kept,master,using;String merged="";boolean[] rows;
        /** The variables of the last estimation, the outcome first. */
        List<String> model=List.of();
        Expression counted;
    }
    private final Guards guards;private final Document doc;
    private State now=new State(),outer;
    /** The frames that are not in use now, and those to go back to when a block ends. */
    private final Map<String,State> frames=new HashMap<>();private String frame="default";private final Deque<String> blocks=new ArrayDeque<>();
    private final Map<String,Kept> files=new HashMap<>();
    private final Map<String,String> lists=new HashMap<>();
    /** mat colnames B = b se: svmat B, names(col) makes these variables. */
    private final Map<String,List<String>> columns=new HashMap<>();
    /** The names in all saved files together. A do-file with thousands of files would fill the memory. */
    private int stored;private static final int STORE=200_000;
    /** What the variable of an open loop can stand for. */
    private final Map<String,Integer> loops=new HashMap<>();private final List<Shape> shapes=new ArrayList<>();private final Set<Integer> numbers=new HashSet<>();
    // A Stata name can contain doai_any_0z or even a suffix larger than
    // Integer.MAX_VALUE. Only markers actually issued here denote a loop.
    private final Map<String,Integer> slots=new HashMap<>();
    private final List<String> markers=new ArrayList<>();
    private Set<String> literals;
    private int nextMarker;
    private String marker(int slot){
        if(literals==null){
            literals=new HashSet<>();
            if(doc.text.contains(OPEN))for(Matcher m=MADE.matcher(doc.text);m.find();)literals.add(m.group());
        }
        while(markers.size()<=slot){
            String key;
            do{key=OPEN+(nextMarker++)+"z";}while(literals.contains(key));
            slots.put(key,markers.size());markers.add(key);
        }
        return markers.get(slot);
    }
    private boolean marked(String name){
        if(slots.isEmpty()||!name.contains(OPEN))return false;
        for(Matcher m=MADE.matcher(name);m.find();)if(slots.containsKey(m.group()))return true;
        return false;
    }
    /** The words of a short list, so that pay`k' in a loop over 1/4 is pay1 to pay4. */
    private final Map<Integer,List<String>> members=new HashMap<>();
    private int clock;
    /** The value is used only where there is a row above. */
    private boolean later;
    /** The effect of this line cannot make a missing value. */
    private boolean hold;
    Likely(Guards guards,Document doc){this.guards=guards;this.doc=doc;}

    /** These leave r(N) as it is. */
    static final Set<String> SAME=Set.of("","display","local","global","if","else","generate","replace","assert","continue","label","scalar");
    boolean idle(){return now.counted==null&&now.placed.isEmpty()&&now.counters.isEmpty()&&now.starts.isEmpty()&&now.heads.isEmpty()&&now.rowed.isEmpty()&&now.least<2&&now.good.isEmpty()&&!now.every&&now.wide.isEmpty()&&now.from.isEmpty()&&now.with.isEmpty()&&now.needs.isEmpty()&&now.model.isEmpty()&&now.means.isEmpty()&&now.kept==null&&now.master==null;}
    void enter(){outer=now;now=new State();}
    void leave(){now=outer==null?new State():outer;outer=null;}

    /** pay* or pay?, one text for many variables. */
    private static boolean wild(String v){return v.indexOf('*')>=0||v.indexOf('?')>=0;}
    boolean test(String v){
        if(guards.safe(v)||now.good.contains(v))return true;
        if(wild(v)){String p=Shape.of(v).toString();return now.every&&!now.worse.has(p)||now.wide.has(p);}
        if(v.contains(Guards.EACH_NAME)){List<String> all=guards.stands(v);if(all.isEmpty())return false;for(String x:all)if(!(marked(x)?test(x):one(x)))return false;return true;}
        if(marked(v)){
            List<String> all=named(v);
            if(all.isEmpty()){Shape p=shape(v);return now.every&&!now.worse.has(p.toString())||now.wide.has(p.toString());}
            for(String x:all)if(!one(x))return false;
            return true;
        }
        return one(v);
    }
    private boolean one(String v){return one(v,0);}
    private boolean one(String v,int deep){
        if(guards.safe(v)||now.good.contains(v))return true;
        if(!now.bad.contains(v)&&!now.worse.matches(v)){
            if(now.every||now.wide.matches(v))return true;
        }
        // gen day = mdy(m, d, y), and later drop if m == .
        Set<String> f=deep>4?null:from(v);if(f==null||f.isEmpty())return false;
        for(String x:f)if(!one(x,deep+1))return false;
        return true;
    }
    /** Names that are not missing where this one is true. */
    Set<String> with(String v){return left(now.with.get(now.aliases.contains(v)?Expression.SAMPLE:v));}
    private Set<String> needs(String v){return left(now.needs.get(v));}
    private Set<String> left(Names f){
        if(f==null)return Set.of();
        Set<String> out=new LinkedHashSet<>();for(String x:f.names)if(now.gone(x)<=f.at)out.add(x);
        return out;
    }
    private Set<String> from(String v){
        Names f=now.from.get(v);if(f==null)return null;
        for(String x:f.names)if(now.wrote(x)>f.at)return null;
        return f.names;
    }
    /** The conditions beside a test rule out these missing values. Then a month made from the same date is known as well. */
    boolean follows(String v,Set<String> known){return known.isEmpty()?false:follows(v,known,0);}
    private boolean follows(String v,Set<String> known,int deep){
        if(known.contains(v)||test(v))return true;
        for(String x:known)if(guards.partners(x).contains(v)||needs(x).contains(v)||wild(x)&&Shape.of(x).matches(v))return true;
        Set<String> f=deep>4?null:from(v);if(f==null||f.isEmpty())return false;
        for(String x:f)if(!follows(x,known,deep+1))return false;
        return true;
    }
    /** gen week = wage*hours if hours >= 35, and a test of week in a line that asks for hours >= 35 too. */
    boolean within(String v,Expression.Risk r,Set<String> known){
        // The same line asks for a number of missing values in pay*.
        for(var e:now.rowed.entrySet())if(r.asks(e.getKey()))for(String x:left(e.getValue()))if(x.equals(v)||wild(x)&&Shape.of(x).matches(v))return true;
        Place p=now.placed.get(v);if(p==null||stale(p))return false;
        for(String x:p.open)if(!follows(x,known))return false;
        for(Expression e:p.where)if(r.implies(e))return true;
        return false;
    }
    private boolean stale(Place p){for(String x:p.names)if(now.wrote(x)>p.at||now.gone(x)>p.at)return true;return false;}
    /** visit > 1 leaves out the first row of each group. */
    Set<String> past(String counter,String op,Expression b){
        String group=now.counters.get(counter);if(group==null||now.starts.isEmpty()||!first(op,b))return Set.of();
        Set<String> out=new LinkedHashSet<>();for(var e:now.starts.entrySet())if(e.getValue().equals(group))out.add(e.getKey());
        return out;
    }
    /** The variables that are known where this flag for the first row is true, or false. */
    Set<String> heads(String flag,boolean truth){
        String h=now.heads.get(flag);if(h==null||(h.charAt(0)=='0')!=truth)return Set.of();
        Set<String> out=new LinkedHashSet<>();for(var e:now.starts.entrySet())if(e.getValue().equals(h.substring(1)))out.add(e.getKey());
        return out;
    }
    /** The variables that are known where e is true, or false, because it asks for all of pay* to be there. */
    private Set<String> rowed(Expression e,boolean truth){
        if(e==null||now.rowed.isEmpty())return Set.of();
        Set<String> names=new HashSet<>(),out=new LinkedHashSet<>();e.names(names);
        for(String v:names){
            Row r=now.rowed.get(v);if(r==null)continue;
            int all=r.missing?0:r.open()?2:r.names.size(),less=r.missing?1:all-1;
            Boolean gap=e.at(v,(char)0,less),full=e.at(v,(char)0,all);
            if(gap!=null&&gap!=truth&&(full==null||full==truth||r.open()&&!r.missing))out.addAll(left(r));
        }
        return out;
    }
    private static boolean first(String op,Expression b){
        double n;try{n=b.kind==Expression.Kind.NUMBER?Double.parseDouble(b.text):0;}catch(NumberFormatException e){return false;}
        return op.equals(">")&&n>=1||(op.equals(">=")||op.equals("=="))&&n>=2||op.equals("!=")&&n==1;
    }
    /** This variable is missing only in the first row of its group. */
    void start(String v,String group){now.starts.put(v,group);}
    /** What a finding depends on, for the statements that are checked again only when it changes. It holds everything that follows() and
     * within() can read: with month made from year and m, a line that names only month depends on both. */
    void state(Collection<String> words,String raw,StringBuilder out){
        if(idle())return;
        if(now.least>1&&raw.indexOf('[')>=0)out.append('[').append(now.least);
        Set<String> reach=new LinkedHashSet<>(words);List<String> level=new ArrayList<>(words);
        for(int deep=0;deep<7&&!level.isEmpty();deep++){
            List<String> next=new ArrayList<>();
            for(String w:level){
                if(test(w))out.append(w).append('\u2248');
                Set<String> f=from(w);if(f!=null){out.append(w).append(f);for(String x:f)if(reach.add(x))next.add(x);}
                Place p=now.placed.get(w);if(p!=null&&!stale(p)){out.append(w).append('@').append(p.text).append(p.open);for(String x:p.open)if(reach.add(x))next.add(x);}
            }
            level=next;
        }
        for(String w:words){
            beside(w,reach,out);
            Row row=now.rowed.get(w);if(row!=null)out.append(w).append('m').append(left(row));
            String head=now.heads.get(w);if(head!=null)for(var e:now.starts.entrySet())if(e.getValue().equals(head.substring(1))&&reach.contains(e.getKey()))out.append(w).append(head.charAt(0)).append(e.getKey());
            String group=now.counters.get(w);if(group!=null)for(var e:now.starts.entrySet())if(e.getValue().equals(group)&&reach.contains(e.getKey()))out.append(w).append('>').append(e.getKey());
        }
        if(raw.contains(Expression.SAMPLE))beside(Expression.SAMPLE,reach,out);
    }
    /** The names that a condition on w can show to be known, as far as this line can use them. */
    private void beside(String w,Set<String> reach,StringBuilder out){
        Expression.Facts near=guards.near;Set<String> all=new LinkedHashSet<>();all.add(w);
        for(Set<String> x:List.of(near.implied(w,true),near.cleared(w),near.other(w),near.below(w)))for(String y:x)all.add(y.startsWith(".")?y.substring(1):y);
        out.append('?').append(w);
        for(String x:all){
            if(reach.contains(x))out.append(' ').append(x);
            if(wild(x)){Shape p=Shape.of(x);for(String y:reach)if(p.matches(y))out.append(' ').append(y);}
            for(String y:guards.partners(x))if(reach.contains(y))out.append(' ').append(y);
            for(String y:needs(x))if(reach.contains(y))out.append(' ').append(y);
        }
    }

    // Guards reports here what a line takes away.
    void gone(String v){
        if(hold)return;
        now.good.remove(v);now.from.remove(v);now.with.remove(v);now.needs.remove(v);now.aliases.remove(v);now.means.remove(v);now.placed.remove(v);now.counters.remove(v);now.starts.remove(v);now.heads.remove(v);now.rowed.remove(v);int[] t=now.times.get(v);if(t==null)now.times.put(v,new int[]{clock,clock});else t[0]=t[1]=clock;
        if(now.every||!now.wide.isEmpty())now.bad.add(v);
    }
    /** A variable whose name is put together from macros. */
    void gone(String token,Shape p){
        if(hold)return;
        if(MACRO.matcher(token).find()){
            String t=open(token,true);Shape mine=shape(t);List<String> all=named(t);gone(t);
            // q`j' in a loop over 1/5 is five names. With thousands of names in memory, looking at all of them takes long.
            if(!all.isEmpty()){for(String x:all)gone(x);now.wide.remove(mine.toString());return;}
            if(!mine.all())p=mine;
        }
        if(p.all()){clear();return;}
        Shape q=p;for(String v:List.copyOf(now.good))if(q.matches(v))gone(v);
        now.from.keySet().removeIf(q::matches);now.with.keySet().removeIf(q::matches);now.needs.keySet().removeIf(q::matches);
        now.aliases.removeIf(q::matches);now.placed.keySet().removeIf(q::matches);now.counters.keySet().removeIf(q::matches);now.starts.keySet().removeIf(q::matches);now.heads.keySet().removeIf(q::matches);now.rowed.keySet().removeIf(q::matches);
        now.wide.remove(q.toString());if(now.every||!now.wide.isEmpty())now.worse.add(q);
    }
    void clear(){
        if(hold)return;
        now.good.clear();now.bad.clear();now.wide.clear();now.every=false;now.from.clear();now.with.clear();now.needs.clear();now.model=List.of();now.means.clear();now.aliases.clear();now.sample=now.full=now.read=false;now.counted=null;
        now.placed.clear();now.counters.clear();now.starts.clear();now.heads.clear();now.rowed.clear();now.worse.clear();now.least=1;
    }
    void sure(String v){fact(v);}
    private void fact(Shape p){
        if(p.all()){now.every=true;now.bad.clear();now.worse.clear();}
        else if(now.wide.add(p)){now.bad.removeIf(p::matches);now.worse.remove(p.toString());}
    }
    private void fact(String v){
        if(wild(v)){fact(Shape.of(v));return;}
        if(marked(v)){
            // `v'_`k' in two loops: one name after the other for the first of them.
            if(v.contains(Guards.EACH_NAME))for(String x:guards.stands(v))if(marked(x))fact(x);
            now.good.add(v);fact(shape(v));
            for(String x:named(v)){now.good.add(x);now.bad.remove(x);}
            return;
        }
        now.good.add(v);now.bad.remove(v);
        if(v.contains(Guards.EACH_NAME))for(String x:guards.stands(v)){now.good.add(x);now.bad.remove(x);}
    }
    /** The names that z_`v' stands for when the loop runs over a short list. */
    private List<String> named(String v){
        List<String> out=List.of("");int at=0;Matcher m=MADE.matcher(v);
        while(m.find()){
            Integer slot=slots.get(m.group());if(slot==null)continue;
            List<String> words=members.get(slot);if(words==null||words.size()*out.size()>64)return List.of();
            List<String> next=new ArrayList<>();for(String a:out)for(String w:words)next.add(a+v.substring(at,m.start())+w);
            out=next;at=m.end();
        }
        String rest=v.substring(at);List<String> all=new ArrayList<>();for(String a:out)if(Rx.matches(a+rest,V))all.add(a+rest);
        return all;
    }
    private void put(String file,Kept k){
        // Nobody writes such a file by hand. Without its names, doAI stays silent about them.
        if(stored+k.good.size()+k.bad.size()>STORE)k=new Kept(Set.of(),Set.of(),new Wide(),true,k.at);
        Set<String> all=new LinkedHashSet<>(each(file));boolean open=all.isEmpty();all.add(file.toLowerCase(Locale.ROOT));
        for(String x:all){
            Kept old=files.put(x,k);if(old!=null)stored-=old.good.size()+old.bad.size();
            stored+=k.good.size()+k.bad.size();
        }
        Pattern p=open?any(file):null;if(p!=null&&parts.size()<50)parts.put(p,k);
    }
    /** Files such as part`r' from a loop whose values nobody knows here. */
    private final Map<Pattern,Kept> parts=new LinkedHashMap<>();
    /** part`r' in a loop over 1 and 2 is part1 and part2. Empty when nobody knows the values. */
    private List<String> each(String file){
        List<String> out=List.of(file);
        for(Matcher m=MACRO.matcher(file);m.find();){
            Integer k=loops.get(m.group(1));String one=lists.get(m.group(1));
            List<String> words=k!=null?members.get(k):one!=null&&Rx.matches(one,"\\w+")?List.of(one):null;
            if(words==null||words.size()*out.size()>64)return List.of();
            List<String> next=new ArrayList<>();for(String a:out)for(String w:words)next.add(a.replace(m.group(),w));
            out=next;
        }
        out=new ArrayList<>(out);out.replaceAll(x->x.toLowerCase(Locale.ROOT));return out;
    }
    /** The names that part`r' can stand for, when `r' is the variable of a loop. */
    private Pattern any(String file){
        StringBuilder out=new StringBuilder();int at=0,letters=0;boolean loop=false;Matcher m=MACRO.matcher(file);
        while(m.find()){loop|=loops.containsKey(m.group(1));letters+=m.start()-at;out.append(Pattern.quote(file.substring(at,m.start()))).append("[^/]+");at=m.end();}
        letters+=file.length()-at;return loop&&letters>1?rx(out.append(Pattern.quote(file.substring(at))).toString()):null;
    }
    private Kept find(String file){
        if(file==null)return null;
        Kept k=files.get(file.toLowerCase(Locale.ROOT));if(k!=null)return k;
        List<String> all=each(file);for(String x:all)if((k=files.get(x))!=null)return k;
        for(var e:parts.entrySet())for(String x:all)if(e.getKey().matcher(x).matches())k=e.getValue();
        if(k!=null||!all.isEmpty())return k;
        Pattern p=any(file);if(p!=null)for(var e:files.entrySet())if(p.matcher(e.getKey()).matches())return e.getValue();
        return null;
    }
    private Kept keep(int at){
        Set<String> all=new HashSet<>(now.good);all.addAll(guards.known());for(String v:now.from.keySet())if(one(v))all.add(v);
        Kept k=new Kept(all,new HashSet<>(now.bad),now.wide,now.every,at);k.worse.add(now.worse);return k;
    }
    private void back(Kept k){
        if(k==null)return;
        for(String v:k.good)if(now.gone(v)<=k.at)fact(v);
        if(k.every||!k.wide.isEmpty()){
            now.every|=k.every;now.wide.add(k.wide);now.worse.add(k.worse);
            for(String v:k.bad)if(!now.good.contains(v))now.bad.add(v);
            for(var e:now.times.entrySet())if(e.getValue()[0]>k.at&&!now.good.contains(e.getKey()))now.bad.add(e.getKey());
        }
    }

    /** Guards forgets everything at a line for another frame. Here each frame keeps what is likely in it. */
    void frame(String s,Runnable reset){
        Matcher block=BLOCK.matcher(s),move=block.matches()?block:MOVES.matcher(s);
        boolean opens=s.endsWith("{"),named=move==block||move.matches();
        if(!named&&(opens||Rx.matches(s,"(?i)^frames?\\s+(?:cha|res).*"))){reset.run();if(opens)blocks.push(frame);return;}
        aside(reset);
        if(opens)blocks.push(frame);
        if(named){to(move.group(1));return;}
        Matcher make=CREATES.matcher(s),into=INTO.matcher(s);
        if(make.matches())put(make.group(1),declared(make.group(2)));
        else if(into.find()&&Rx.matches(s,"(?i)^frames?\\s+put\\b.*")){
            // frame put id x if x < ., into(b)
            Set<String> good=keep(0).good;int comma=Checks.topComma(s);String rows=comma<0?s:s.substring(0,comma);Matcher m=Checks.CONDITION.matcher(rows);
            if(m.find()){add.clear();learn(Guards.condition(rows.substring(m.end())),true);good.addAll(add);add.clear();}
            put(into.group(1),good);
        }
    }
    void back(Runnable reset){aside(reset);if(!blocks.isEmpty())to(blocks.pop());}
    private void aside(Runnable reset){
        for(String v:List.copyOf(guards.known()))fact(v);
        boolean was=hold;hold=true;try{reset.run();}finally{hold=was;}
    }
    private void to(String name){frames.put(frame,now);State x=frames.remove(name);frame=name;now=x==null?new State():x;}
    private void put(String name,Set<String> good){State x=new State();x.good.addAll(good);frames.put(name,x);}
    /** The variables that a line declares: str20 name double(b se) n. What a do-file posts there is a result. */
    private static Set<String> declared(String s){
        Set<String> out=new HashSet<>();for(String x:Rx.split(s,"[\\s(),]+"))if(Rx.matches(x,V)&&!TYPE.matcher(x).matches())out.add(x);
        return out;
    }

    // The variable of a loop over q1-q9 becomes a name of its own, so that a condition with it can be read.
    void loop(String s){
        Matcher m=EACH.matcher(s);if(!m.matches())return;
        String how=m.group(3).toLowerCase(Locale.ROOT),list=m.group(4).strip();if(list.endsWith("{"))list=list.substring(0,list.length()-1).strip();
        boolean number=m.group(1).toLowerCase(Locale.ROOT).startsWith("forv")||Rx.matches(how,"of\\s+num\\w*");Shape p;List<String> values=null;
        if(number){values=counted(list);p=values==null?Shape.FULL:new Shape().words(values);}
        else{
            if(Rx.matches(how,"of\\s+(?:loc|glo)\\w*")){number=guards.numeric(list);list=lists.get(list);}
            else if(MACRO.matcher(list).find()){StringBuffer out=new StringBuffer();Matcher x=MACRO.matcher(list);while(x.find())x.appendReplacement(out,Matcher.quoteReplacement(lists.getOrDefault(x.group(1),"*")));list=x.appendTail(out).toString();}
            p=new Shape();
            if(list==null||list.length()>4000||!Rx.matches(list,"[\\w*?\\s-]+"))p.any();
            else{
                List<String> words=new ArrayList<>();
                for(String w:Rx.split(Rx.replaceAll(list,"\\s*-\\s*","-"),"\\s+")){
                    int cut=w.indexOf('-');if(cut<0){words.add(w);continue;}
                    // q1-q9: most of the time all of them start with q.
                    String a=w.substring(0,cut),b=w.substring(cut+1);int n=0;while(n<a.length()&&n<b.length()&&a.charAt(n)==b.charAt(n))n++;
                    words.add(n>0&&(n==a.length()||Rx.matches(a.substring(n),"\\d+\\w?|[a-z]"))?a.substring(0,n)+"*":"*");
                }
                if(words.contains("*")||words.contains("_all"))p.any();else p.words(words);
                if(words.size()<=64&&words.stream().allMatch(w->Rx.matches(w,"\\w+"))){values=words;number|=words.stream().allMatch(w->Rx.matches(w,"\\d+"));}
            }
        }
        if(shapes.size()>5000)return;
        if(values!=null)members.put(shapes.size(),values);
        if(number)numbers.add(shapes.size());loops.put(m.group(2),shapes.size());shapes.add(p);
    }
    private static final Pattern STEPS=Pattern.compile("(\\d{1,8})(?:(?:/|\\((\\d{1,6})\\)|\\[(\\d{1,6})\\])(\\d{1,8}))?");
    /** The numbers in 1/4 or 2000(10)2020 7, or null when there are many of them or they cannot be read. */
    private static List<String> counted(String list){
        List<String> out=new ArrayList<>();
        for(String w:Rx.split(list.strip(),"\\s+")){
            Matcher m=STEPS.matcher(w);if(!m.matches())return null;
            if(m.group(4)==null){out.add(m.group(1));continue;}
            int from=Integer.parseInt(m.group(1)),to=Integer.parseInt(m.group(4)),step=m.group(2)!=null?Integer.parseInt(m.group(2)):m.group(3)!=null?Integer.parseInt(m.group(3)):1;
            if(step<1||(to-from)/step>64)return null;
            for(int i=from;i<=to;i+=step)out.add(Integer.toString(i));
        }
        return out.isEmpty()||out.size()>64?null:out;
    }
    private String open(String s,boolean target){
        if(loops.isEmpty()||s.indexOf('`')<0)return s;
        StringBuffer out=new StringBuffer();Matcher m=MACRO.matcher(s);boolean any=false;
        while(m.find()){
            Integer k=loops.get(m.group(1));
            // `i' of 1/9 is a number on its own and a part of the name in q`i'.
            if(k==null||numbers.contains(k)&&!(m.start()>0&&part(s.charAt(m.start()-1))))continue;
            m.appendReplacement(out,marker(k));any=true;
        }
        return any?m.appendTail(out).toString():s;
    }
    private static boolean part(char c){return Character.isLetterOrDigit(c)||c=='_'||c=='\'';}
    private Shape shape(String name){
        Shape out=new Shape();int at=0;Matcher m=MADE.matcher(name);
        while(m.find()){
            Integer slot=slots.get(m.group());if(slot==null)continue;
            out.text(name.substring(at,m.start()));out.then(shapes.get(slot));at=m.end();
        }
        return out.text(name.substring(at));
    }

    /** This value is a number wherever its variables are. Those that may be missing go into the list. */
    private boolean seems(Expression e,Set<String> known,Set<String> open){
        if(e.never(guards.near))return true;
        switch(e.kind){
            case NAME:if(!known.contains(e.text)&&!guards.near.number(e))open.add(e.text);return true;
            case UNKNOWN:{Matcher m;return e.number(guards.near)||lag&&(m=LAG.matcher(e.text)).matches()&&test(m.group(1));}
            case NEGATE:case SUM:case PRODUCT:return all(e,known,open);
            case POWER:return all(e,known,open);
            case QUOTIENT:{
                Expression by=e.parts.get(1);
                // inc/size is as complete as both are, unless a size is 0.
                return seems(e.parts.get(0),known,open)&&(by.fixed()?!Expression.zero(by.text):by.kind==Expression.Kind.NAME?by.text.equals("_N")||by.text.equals("_n")||seems(by,known,open):by.number(guards.near));
            }
            case CALL:
                if(Moments.DAILY.contains(e.text)&&e.parts.size()==1&&guards.near.moment(e.parts.get(0)))return false;
                if(RANDOM.contains(e.text)||PASSES.contains(e.text))return all(e,known,open);
                if(e.text.equals("cond")&&e.parts.size()==3){
                    Set<String> a=new HashSet<>(known),b=new HashSet<>(known);a.addAll(plain(e.parts.get(0).holds(true,guards.near)));b.addAll(plain(e.parts.get(0).holds(false,guards.near)));
                    return seems(e.parts.get(1),a,open)&&seems(e.parts.get(2),b,open);
                }
                if(e.number(guards.near))return true;
                // ln(1 + x)
                if((e.text.equals("ln")||e.text.startsWith("log"))&&e.parts.size()==1&&e.parts.get(0).kind==Expression.Kind.SUM){
                    boolean plus=false;for(Expression x:e.parts.get(0).parts)plus|=x.kind==Expression.Kind.NUMBER&&!Expression.zero(x.text);
                    if(plus)return all(e,known,open);
                }
                Set<String> names=new HashSet<>();e.names(names);
                return names.isEmpty()&&e.spreads()&&all(e,known,open);
            default:return false;
        }
    }
    /** L.x and D.x are missing in the first row of each group. */
    private static final Pattern LAG=rx("(?:[lds]\\d*)+\\.("+V+")");
    private boolean lag;
    private boolean all(Expression e,Set<String> known,Set<String> open){for(Expression x:e.parts)if(!seems(x,known,open))return false;return true;}
    /** The names without the dot that marks the codes. A code such as .a counts only where this variable has one. */
    private Set<String> plain(Set<String> names){
        Set<String> out=new LinkedHashSet<>();
        for(String x:names)if(!x.startsWith("."))out.add(x);else if(guards.codes(x.substring(1)).isEmpty())out.add(x.substring(1));
        return out;
    }
    Set<String> known(Set<String> names){return plain(names);}
    /** x < ., !missing(x, y) and the like, joined by "and": the names, or null for any other condition. */
    private static Set<String> present(Expression e){
        switch(e.kind){
            case AND:{Set<String> out=new HashSet<>();for(Expression x:e.parts){Set<String> one=present(x);if(one==null)return null;out.addAll(one);}return out;}
            case NOT:{Expression x=e.parts.get(0);if(x.kind!=Expression.Kind.CALL||!x.text.equals("missing")&&!x.text.equals("mi"))return null;Set<String> out=new HashSet<>();for(Expression y:x.parts){if(y.kind!=Expression.Kind.NAME)return null;out.add(y.text);}return out;}
            case COMPARE:return e.parts.get(0).kind==Expression.Kind.NAME&&e.parts.get(1).kind==Expression.Kind.MISSING&&(e.text.equals("<")||e.text.equals("!="))?Set.of(e.parts.get(0).text):null;
            default:return null;
        }
    }

    private final List<String> add=new ArrayList<>();
    private Runnable then;private boolean rehearses;
    /** Read what the line makes likely, let Guards take away what it changes, and put the new facts in place. */
    void run(String cmd,Guards.Note note,String prefix,int line,boolean rehearsal,boolean captured,boolean unknown,Runnable effect){
        clock++;String s=note.text;if(!SAME.contains(cmd))now.counted=null;
        if(cmd.equals("if")||cmd.equals("else")){
            int k=Guards.inner(s);if(k<0||k>=s.length()){effect.run();return;}
            Matcher head=Guards.HEAD.matcher(s).region(k,s.length());if(!head.find()){effect.run();return;}
            note=note.as(s.substring(head.start(1)));cmd=Library.command(Library.lower(head.group(1)));s=note.text;
        }
        cmd=LONG.getOrDefault(cmd,cmd);add.clear();then=null;rehearses=rehearsal;boolean was=hold,still=hold;
        try{still|=plan(cmd,s,note,prefix,line,rehearsal,captured,unknown);}catch(NumberFormatException|IndexOutOfBoundsException e){add.clear();then=null;}
        List<String> facts=add.isEmpty()?List.of():new ArrayList<>(new LinkedHashSet<>(add));Runnable after=then;
        // On its second pass a loop only keeps what it had.
        if(rehearsal){if(!facts.isEmpty())facts.removeIf(v->!test(v));after=null;}
        hold=still;
        try{effect.run();}finally{hold=was;}
        if(hold)return;
        if(after!=null)after.run();
        for(String v:facts)if(!guards.narrow(v))fact(v);
    }
    /** True when the line cannot make a missing value in any variable that exists already. */
    private boolean plan(String cmd,String s,Guards.Note note,String prefix,int line,boolean rehearsal,boolean captured,boolean unknown){
        if(prefix.contains("statsby")&&prefix.contains("clear")){for(Matcher m=STATS.matcher(prefix);m.find();)add.add(m.group(1));return false;}
        switch(cmd){
            case "assert":{
                int comma=Checks.topComma(s);String e=comma<0?s:s.substring(0,comma);
                if(captured||comma>=0&&s.indexOf("rc0",comma)>0)return false;
                if(now.counted!=null&&NONE.matcher(e).matches()){learn(now.counted,false);if(!rehearsal)matched(now.counted,false);}
                else if(!Checks.CONDITION.matcher(e).region(7,e.length()).find()){
                    for(String x:both(Rx.replaceFirst(e,"^\\w+","")))learn(Expression.all(x),true);
                    // assert _merge==3 says the same as keep if _merge==3.
                    if(!rehearsal)matched(Expression.all(Rx.replaceFirst(e,"^\\w+","")),true);
                }
                return false;
            }
            case "isid":
                if(!captured&&!s.contains("miss")&&!s.contains("using"))words(s,1,add);
                return false;
            case "count":{Matcher m=Checks.CONDITION.matcher(s);now.counted=m.find()?Guards.condition(open(s,false).substring(m.end())):null;return false;}
            case "keep":case "drop":{
                boolean keep=cmd.equals("keep");Matcher m=Guards.SUBSET.matcher(s);if(!m.matches()||Guards.IN.matcher(m.group(1)).find())return false;
                for(String x:both(m.group(1)))learn(Guards.condition(x),keep);
                Expression e=Guards.condition(m.group(1));if(e==null||rehearsal)return false;
                matched(e,keep);sizes(e,keep);
                if(keep&&s.contains(Expression.SAMPLE)&&e.kind!=Expression.Kind.OR&&e.kind!=Expression.Kind.NOT)now.sample=true;
                return false;
            }
            case "svmat":{
                Matcher m=SVMAT.matcher(s);if(!m.matches())return false;
                String how=m.group(2)==null?m.group(1):m.group(2);
                if(m.group(2)==null||!Rx.matches(how,"(?i)(?:eq|mat)?col")){Shape p=new Shape().text(how).then(Shape.FULL);if(now.wide.add(p))now.bad.removeIf(p::matches);}
                else add.addAll(columns.getOrDefault(m.group(1),List.of()));
                return false;
            }
            case "matrix":{
                Matcher m=COLUMNS.matcher(s);
                if(m.matches()){List<String> w=new ArrayList<>();for(String x:Rx.split(m.group(2).strip(),"\\s+"))if(Rx.matches(x,V))w.add(x);columns.put(m.group(1),w);}
                return true;
            }
            case "generate":case "replace":case "clonevar":return assign(cmd.equals("clonevar")?note.as("generate"+s.substring(Math.min(8,s.length()))):note,cmd.equals("replace"),rehearsal);
            case "egen":egen(open(s,false),prefix.contains("by"));return false;
            case "xtile":{Matcher m=XTILE.matcher(s);if(m.matches()&&whole(m.group(2)))add.add(m.group(1));return false;}
            case "mark":case "marksample":{List<String> w=new ArrayList<>();words(s,1,w);if(!w.isEmpty())add.add(w.get(0));return false;}
            case "markout":{
                List<String> w=many(s);if(w.size()<2||rehearsal)return false;
                Set<String> names=new LinkedHashSet<>(with(w.get(0)));names.addAll(w.subList(1,w.size()));boolean good=test(w.get(0));
                if(good)add.add(w.get(0));then=()->{now.aliases.remove(w.get(0));now.with.put(w.get(0),new Names(names,clock));};return false;
            }
            case "recode":return recode(note);
            case "mvencode":if(!ROWS_ONLY.matcher(s).find())add.addAll(many(s));return true;
            case "rename":rename(s);return true;
            case "tsset":case "xtset":{List<String> w=new ArrayList<>();words(s,1,w);if(!w.isEmpty()){now.time=Set.copyOf(w);now.panel=w.size()>1?"first "+w.get(0):cmd.equals("tsset")?"first ":null;}return false;}
            case "tsfill":case "tsappend":for(String v:now.time)if(test(v))add.add(v);return false;
            case "fillin":{List<String> w=new ArrayList<>();words(s,1,w);for(String v:w)if(test(v))add.add(v);add.add("_fillin");return false;}
            case "collapse":case "contract":add.addAll(guards.completed(cmd,s,this::test));return false;
            case "reshape":reshape(s,rehearsal);return false;
            case "save":case "saveold":{
                // save `all', emptyok saves data without observations: nothing is missing there.
                String f=file(SAVE,line);if(!rehearsal&&f!=null)put(f,s.contains("emptyok")?new Kept(Set.of(),Set.of(),new Wide(),true,Integer.MAX_VALUE):keep(Integer.MAX_VALUE));return false;
            }
            case "use":{Kept k=find(file(USE,line));if(k!=null)then(k,rehearsal);return false;}
            case "preserve":if(!rehearsal)now.kept=keep(Integer.MAX_VALUE);return false;
            case "restore":{
                Kept k=now.kept;if(rehearsal)return false;
                if(!ProgramUse.retains(s))now.kept=null;
                if(Rx.matches(s,"(?i).*,.*\\bnot\\b.*"))return true;
                if(k!=null)then=()->{clear();back(k);};
                return false;
            }
            case "merge":case "joinby":case "append":return merge(cmd,s,note,line,rehearsal);
            // Checks has told frame() already.
            case "frame":case "frget":case "frlink":return true;
            case "frames":return !Rx.matches(s,"(?i)^frames\\s+(?:cha|res).*");
            case "cwf":{Matcher m=MOVES.matcher(s);if(!m.matches()||rehearsal)return false;then=()->to(m.group(1));return true;}
            case "postfile":{
                String f=file(USING,line);Matcher m=POSTS.matcher(s);
                if(!rehearsal&&f!=null&&m.matches())put(f,new Kept(declared(m.group(1)),Set.of(),new Wide(),false,Integer.MAX_VALUE));
                return false;
            }
            case "predict":{
                Matcher m=PREDICT.matcher(s);if(!m.matches()||rehearsal)return false;
                String v=m.group(1);if(now.sample||now.full)add.add(v);
                // The fitted value does not need the outcome, a residual does.
                boolean fitted=s.indexOf(',')<0||FITTED.matcher(s).find();
                Set<String> model=new LinkedHashSet<>(!fitted||s.contains(Expression.SAMPLE)?now.model:now.model.subList(Math.min(1,now.model.size()),now.model.size()));model.remove(v);
                // After reg y x if a==0, predict gives a value to every row with a known x, also where a is 1.
                boolean everywhere=now.read&&!s.contains(Expression.SAMPLE)&&(!now.limited||fitted||RESIDUAL.matcher(s).find()&&!now.own);
                if(everywhere){boolean all=true;for(String x:model)all&=test(x);if(all)add.add(v);}
                then=()->{
                    Set<String> names=new LinkedHashSet<>(with(Expression.SAMPLE));names.add(v);now.with.put(Expression.SAMPLE,new Names(names,clock));
                    if(!model.isEmpty()){now.needs.put(v,new Names(model,clock));if(everywhere)now.from.put(v,new Names(model,clock));}
                };
                return false;
            }
            default:
                if(Guards.ESTIMATES.contains(cmd)||ESTIMATES.contains(cmd)){
                    // gen used = e(sample) keeps what it said about the last estimation.
                    Names old=now.with.remove(Expression.SAMPLE);if(old!=null)for(String a:now.aliases)now.with.put(a,old);
                    now.aliases.clear();now.sample=false;model(cmd,s);
                    boolean all=now.read&&!now.limited;for(String x:now.model)if(all&&!test(x))all=false;now.full=all;
                    // No estimation changes a variable, also when nobody has installed the command here.
                    return true;
                }
                return unknown||ELSEWHERE.contains(cmd);
        }
    }
    private static final Set<String> ESTIMATES=Set.of("reghdfe","ivregress","ivreg2","ivreg","ivreghdfe","xtivreg","gmm","sureg","reg3","mvreg","heckman","clogit","xtpoisson","xtnbreg","biprobit","truncreg","cnsreg","rreg","stcox","streg","mixed","melogit","meprobit",
        "gsem","sem","ppmlhdfe","teffects","psmatch2","churdle","fracreg","betareg","zip","zinb","tpoisson","npregress","lasso","elasticnet","sqreg","bsqreg","xtgls","xtpcse","xtgee","xtabond","newey","prais","arima","mprobit","asclogit","nl","pca","factor","mean","ratio");
    /** A list that is kept in a macro: local vars income age. */
    void list(String s){
        Matcher m=Guards.LOCAL.matcher(s);if(!m.find())return;
        String value=s.substring(m.end(1)).strip();loops.remove(m.group(1));
        if(Rx.matches(value,"[\\w\\s*?-]+"))lists.put(m.group(1),value);else lists.remove(m.group(1));
    }
    /** The first or the last value of a group: it exists, and x is complete. */
    boolean end(String text){
        Matcher m=END.matcher(text);
        if(m.matches()){int n=m.group(2).equals("_N")?1:Integer.parseInt(m.group(2));return n>0&&n<=now.least&&test(m.group(1));}
        // replace run = run[_n-1] + 1 if _n > 1
        return later&&(m=BEFORE.matcher(text)).matches()&&test(m.group(1));
    }
    /** The condition leaves out the rows with nothing above them: _n > 1, or id == id[_n-1]. */
    private boolean later(Expression e){
        if(e.kind==Expression.Kind.AND){for(Expression x:e.parts)if(later(x))return true;return false;}
        if(e.kind!=Expression.Kind.COMPARE)return false;
        Expression a=e.parts.get(0),b=e.parts.get(1);if(a.kind!=Expression.Kind.NAME)return false;
        if(e.text.equals("==")){Matcher m=BEFORE.matcher(b.text);if(m.matches()&&m.group(1).equals(a.text))return true;}
        return (a.text.equals("_n")||now.counters.containsKey(a.text)&&!now.counters.get(a.text).equals("size"))&&first(e.text,b);
    }
    /** After a merge, the condition says which observations are left: those of the data in memory, those of the file, or both. */
    private void matched(Expression e,boolean keep){
        if(now.rows==null||e==null)return;
        for(int k=1;k<4;k++){Boolean b=e.at(now.merged,(char)0,k);if(b!=null&&b!=keep)now.rows[k]=false;}
        Kept master=now.rows[2]?null:now.master,using=now.rows[1]?null:now.using;
        then=()->{back(master);back(using);};
    }
    /** bys id: keep if _N==2 leaves groups with two rows, so x[2] exists. */
    private void sizes(Expression e,boolean keep){
        Set<String> names=new LinkedHashSet<>();e.names(names);
        for(String v:names)if(v.equals("_N")||"size".equals(now.counters.get(v))){
            int k=1;for(;k<50;k++){Boolean b=e.at(v,(char)0,k);if(b==null||b==keep)break;}
            if(k<50)now.least=Math.max(now.least,k);
        }
    }
    private static final Pattern SVMAT=rx("^svmat\\s+(?:(?:byte|int|long|float|double)\\s+)?("+V+")\\s*(?:,\\s*n\\w*\\s*\\(\\s*("+V+")\\s*\\)\\s*)?$"),COLUMNS=rx("^mat\\w*\\s+coln\\w*\\s+("+V+")\\s*=\\s*(.*)$");
    /** The text as it is, and with the loop variables as names. */
    private List<String> both(String s){String x=open(s,false);return x.equals(s)?List.of(s):List.of(x,s);}
    private void learn(Expression e,boolean truth){
        if(e==null)return;
        for(String v:plain(e.holds(truth,guards.near))){add.add(v);add.addAll(guards.partners(v));add.addAll(needs(v));}
        add.addAll(rowed(e,truth));
    }
    private static final Pattern ROWS_ONLY=rx("\\s(?:if|in)\\s");
    /** The variables behind the command, also those in lists such as pay*, pay1-pay9 and `vars'. */
    private List<String> many(String line){
        String s=open(line,false);int comma=Checks.topComma(s);String t=ROWS_ONLY.split(comma<0?s:s.substring(0,comma),2)[0].strip();
        int cut=0;while(cut<t.length()&&!Character.isWhitespace(t.charAt(cut)))cut++;
        return spread(t.substring(cut));
    }
    private List<String> spread(String list){
        List<String> out=new ArrayList<>();
        for(String w:Rx.split(Rx.replaceAll(filled(list).strip(),"\\s*-\\s*","-"),"\\s+")){
            if(w.isEmpty())continue;
            int cut=w.indexOf('-');
            if(cut>0){String a=w.substring(0,cut),b=w.substring(cut+1);int n=0;while(n<a.length()&&n<b.length()&&a.charAt(n)==b.charAt(n))n++;out.add(n>0&&(n==a.length()||Rx.matches(a.substring(n),"\\d+\\w?|[a-z]"))?a.substring(0,n)+"*":"*");}
            else out.add(w.equals("_all")||!Rx.matches(w,"[A-Za-z_*?~][\\w*?~]*")?"*":w.replace('~','*'));
            if(out.size()>500)break;
        }
        return out;
    }
    private static void words(String s,int from,List<String> out){
        String[] w=Rx.split(s.strip(),"\\s+");
        for(int i=from;i<w.length;i++){
            int cut=w[i].indexOf(',');String x=cut<0?w[i]:w[i].substring(0,cut);if(x.equals("if")||x.equals("in"))return;
            if(Rx.matches(x,V))out.add(x);else if(!x.isEmpty()&&cut<0&&!Rx.matches(x,"[\\w*?-]+"))return;
            if(cut>=0)return;
        }
    }
    private boolean whole(String value){
        if(Checks.CONDITION.matcher(value).find())return false;
        Expression e=Expression.all(value);Set<String> open=new HashSet<>();return e!=null&&seems(e,Set.of(),open)&&open.isEmpty();
    }
    private boolean assign(Guards.Note plain,boolean replace,boolean rehearsal){
        Guards.Note note=plain.as(open(plain.text,true));
        Guards.Assignment a=note.written();if(a==null)return false;
        Expression value=a.result(),where=a.where();String v=a.target;if(value==null||value.kind==Expression.Kind.TEXT)return false;
        Set<String> known=where==null?Set.of():plain(where.holds(true,guards.near)),open=new LinkedHashSet<>();
        boolean ok;later=where!=null&&later(where);
        try{ok=seems(value,known,open);}finally{later=false;}
        boolean good=ok&&open.isEmpty();
        if(replace&&!good&&where!=null&&now.means.containsAll(open)&&plain(where.holds(false,guards.near)).contains(v))good=ok;
        if(replace){
            // An assigned count may still be finite after it stops counting the
            // original columns. Guards and Table keep any surviving implications.
            now.rowed.remove(v);
            // gen tax = .2*net if net > 0, and then replace tax = 0 if net <= 0
            Place old=now.placed.get(v);
            if(old!=null&&!rehearsal){
                Place next=ok&&where!=null&&!a.ranged()&&old.where.size()<12&&!stale(old)?new Place(old,where,place(a),open,clock):null;
                if(next==null){if(!good)then=()->now.placed.remove(v);}
                else{
                    boolean all=next.open.stream().allMatch(this::test)&&Expression.covers(next.where,next.names.stream().allMatch(this::test));
                    if(all)add.add(v);then=()->now.placed.put(v,next);
                }
            }
            now.times.computeIfAbsent(v,k->new int[2])[1]=clock;if(!good)return false;
            if(!a.some()||test(v)||where!=null&&!a.ranged()&&plain(where.holds(false,guards.near)).contains(v))add.add(v);
            return true;
        }
        if(good&&!a.some())add.add(v);
        if(rehearsal)return false;
        if(!good&&!a.some()&&now.panel!=null&&value.kind!=Expression.Kind.NAME){
            // xtset id year: x - L.x is missing in the first row of each id.
            Set<String> rest=new LinkedHashSet<>();boolean lagged;lag=true;try{lagged=seems(value,known,rest);}finally{lag=false;}
            if(lagged&&rest.isEmpty()){String group=now.panel;then=()->now.starts.put(v,group);return false;}
        }
        if(!a.some()&&value.kind==Expression.Kind.COMPARE&&value.parts.get(0).kind==Expression.Kind.NAME){
            Expression x=value.parts.get(0),y=value.parts.get(1);boolean one=value.text.equals("==");Matcher m=BEFORE.matcher(y.text);
            String head=!x.text.equals("_n")?(one||value.text.equals("!="))&&m.matches()&&m.group(1).equals(x.text)?(one?"0first ":"1first ")+x.text:null:
                one&&y.text.equals("1")?"1"+guards.group(false):Boolean.FALSE.equals(value.inner())?"0"+guards.group(false):null;
            if(head!=null){then=()->now.heads.put(v,head);return false;}
        }
        if(!a.some()&&value.kind==Expression.Kind.NAME&&(value.text.equals("_n")||value.text.equals("_N"))){String group=value.text.equals("_n")?guards.group(false):"size";then=()->now.counters.put(v,group);return false;}
        if(!a.some()&&value.kind==Expression.Kind.MISSING){then=()->now.placed.put(v,new Place(null,null,"",Set.of(),clock));return false;}
        Set<String> needs=where==null?Set.of():present(where);
        if(ok&&where!=null&&!a.ranged()&&needs==null){Place p=new Place(null,where,place(a),open,clock);then=()->now.placed.put(v,p);}
        if(ok&&(!a.some()||where!=null&&!a.ranged()&&needs!=null)){
            Set<String> from=new LinkedHashSet<>(open);if(needs!=null)from.addAll(needs);from.remove(v);
            if(!from.isEmpty()&&from.size()<30)then=()->now.from.put(v,new Names(from,clock));
        }
        if(value.kind==Expression.Kind.CALL&&value.text.equals("e")&&!a.some()){
            then=()->now.aliases.add(v);
        }else if(value.logical()&&!a.some()){
            Set<String> names=plain(value.holds(true,guards.near));names.addAll(rowed(value,true));if(!names.isEmpty())then=()->now.with.put(v,new Names(names,clock));
        }
        return false;
    }
    /** The text of the condition, without spaces. */
    private static String place(Guards.Assignment a){return Rx.replaceAll(a.value.substring(a.at()),"\\s+","");}
    private void egen(String s,boolean groups){
        Matcher m=Guards.MAKES.matcher(s);if(!m.matches())return;
        String function=m.group(3).toLowerCase(Locale.ROOT),rest=m.group(4);int close=0,depth=1;
        for(;close<rest.length()&&depth>0;close++){char c=rest.charAt(close);if(c=='(')depth++;else if(c==')')depth--;}
        String args=rest.substring(0,Math.max(0,close-1)).strip(),after=" "+rest.substring(Math.min(close,rest.length())).strip()+" ";
        if(Checks.CONDITION.matcher(after).find())return;
        if(function.equals("rowmiss")||function.equals("rownonmiss")){String v=m.group(2);Row r=new Row(new LinkedHashSet<>(spread(args)),clock,function.equals("rowmiss"));then=()->now.rowed.put(v,r);return;}
        boolean good=EGEN.contains(function)&&whole(args);
        // Over all observations there is a mean as soon as one value is known. In a group, all of them can be missing.
        if(!good&&MEANS.contains(function)&&!rehearses){
            String v=m.group(2);if(groups||after.contains("by"))then=()->now.means.add(v);else good=true;
        }
        if(!good&&ROWS.contains(function)&&!Rx.matches(args,"[\\w\\s]+"))good=row(args);
        if(!good&&(function.equals("group")||ROWS.contains(function))&&Rx.matches(args,"[\\w\\s]+")){
            boolean all=function.equals("group");good=all;Set<String> open=new LinkedHashSet<>();
            for(String v:Rx.split(args,"\\s+"))if(!all)good|=test(v);else if(!test(v)){good=false;open.add(v);}
            // The group is missing only where one of its variables is.
            if(all&&!good&&open.size()<30){String v=m.group(2);then=()->now.from.put(v,new Names(open,clock));}
        }
        if(good)add.add(m.group(2));
    }
    /** rowmean(z_*), rowmean(y1-y5) or rowmean(`zs'): one complete variable among them is enough. */
    private boolean row(String args){
        args=filled(args);
        if(args.length()>4000||!Rx.matches(args,"[\\w\\s*?-]+"))return false;
        for(String w:Rx.split(Rx.replaceAll(args.strip(),"\\s*-\\s*","-"),"\\s+")){
            if(w.isEmpty())continue;
            int cut=w.indexOf('-');
            if(cut>0){for(String x:w.split("-"))if(Rx.matches(x,V)&&test(x))return true;}
            else if(Rx.matches(w,V)){if(test(w))return true;}
            else{
                Shape p=Shape.of(w);if(now.every||now.wide.has(p.toString()))return true;
                for(String x:now.good)if(p.matches(x))return true;
                for(String x:guards.known())if(p.matches(x))return true;
                for(String x:now.from.keySet())if(p.matches(x)&&test(x))return true;
            }
        }
        return false;
    }
    private boolean recode(Guards.Note note){
        note=note.as(open(note.text,true));String text=note.text;
        Matcher m=note.recode();boolean many=m==null;if(many&&!(m=MANY.matcher(text)).matches())return false;
        boolean numbers=true,fills=false;
        for(Matcher r=Guards.RULE.matcher(m.group(2));r.find();){
            String from=" "+(r.group(1)!=null?r.group(1):r.group(3)).strip().toLowerCase(Locale.ROOT)+" ",to=(r.group(2)!=null?r.group(2):r.group(4)).strip();
            numbers&=Guards.NUMBER.matcher(to).matches();fills|=from.contains(" . ")||Rx.matches(from,".* (?:mis|miss\\w*|else|\\*) .*");
        }
        if(!numbers)return false;
        boolean some=Checks.CONDITION.matcher(note.text).find();List<String> old=many?spread(m.group(1)):List.of(Rx.split(m.group(1),"\\s+")),names=old;
        if(m.group(3)!=null&&!m.group(3).isBlank()){
            Matcher g=Guards.NEW.matcher(m.group(3).strip()),start=PREFIX.matcher(m.group(3));
            if(start.find()){names=new ArrayList<>();for(String x:old)names.add(start.group(1)+x);}
            else{if(!g.matches())return true;names=List.of(Rx.split(g.group(1),"\\s+"));if(names.size()!=old.size())return true;}
        }
        for(int i=0;i<names.size();i++)if(!some&&(fills||test(old.get(i)))||some&&names==old&&test(old.get(i)))add.add(names.get(i));
        return true;
    }
    /** recode pay* (.=0), and the same with pay1-pay9 or `vars'. */
    private static final Pattern MANY=rx("^recode\\s+([^(),=]+?)\\s*(\\([^,]*\\)|(?:[\\w./*-]+\\s*=\\s*[\\w.-]+\\s*)+)\\s*(?:,\\s*(.*))?$"),PREFIX=rx("\\bpre(?:fix?)?\\s*\\(\\s*(\\w+)\\s*\\)");
    private void rename(String s){
        Matcher m=Guards.RENAME.matcher(s);List<String> a=new ArrayList<>(),b=new ArrayList<>();
        if(m.matches()){a.add(m.group(1));b.add(m.group(2));}
        else{
            Matcher g=GROUPS.matcher(s);if(!g.find())return;
            a.addAll(List.of(Rx.split(g.group(1).strip(),"\\s+")));b.addAll(List.of(Rx.split(g.group(2).strip(),"\\s+")));if(a.size()!=b.size())return;
        }
        List<String> lost=new ArrayList<>();
        for(int i=0;i<a.size();i++){if(test(a.get(i)))add.add(b.get(i));else if(!a.contains(b.get(i)))lost.add(b.get(i));}
        then=()->{for(String v:lost)gone(v);};
    }
    private static final Pattern GROUPS=rx("^\\w+\\s*\\(([\\w\\s]+)\\)\\s*\\(([\\w\\s]+)\\)");
    /** The rows are copied or put side by side. A variable that is the same in all rows of a group stays as complete as it was. */
    private void reshape(String s,boolean rehearsal){
        boolean wide=Rx.matches(s,"(?i)^reshape\\s+w.*");int comma=s.indexOf(',');String options=comma<0?"":s.substring(comma);
        Matcher j=J.matcher(options),i=I.matcher(options);if(!wide&&j.find())add.add(j.group(1));
        if(i.find())for(String v:Rx.split(i.group(1).strip(),"\\s+"))if(test(v))add.add(v);
        if(rehearsal)return;
        Kept k=keep(clock);List<String> stubs=new ArrayList<>();words(comma<0?s:s.substring(0,comma),2,stubs);
        // income is as complete as income2019 and income2020 are.
        List<String> full=new ArrayList<>();
        if(!wide)for(String v:stubs)for(String x:k.good)if(x.length()>v.length()&&x.startsWith(v)&&Character.isDigit(x.charAt(x.length()-1))){full.add(v);break;}
        if(!wide)for(String v:stubs)if(!full.contains(v)&&k.wide.has(new Shape().text(v).then(Shape.FULL).toString()))full.add(v);
        then=()->{back(k);for(String v:stubs)if(!full.contains(v))gone(v);for(String v:full)fact(v);};
    }
    /** The number of a source: 1 for rows of the data in memory only, 2 for those of the file only, 3 for matches. */
    private static boolean[] rows(String words){
        boolean[] out=new boolean[4];
        for(String w:Rx.split(words.strip().toLowerCase(Locale.ROOT),"\\s+"))if(w.startsWith("mat")||w.equals("3"))out[3]=true;else if(w.startsWith("mas")||w.equals("1"))out[1]=true;else if(w.startsWith("us")||w.equals("2"))out[2]=true;else out[3]=true;
        return out;
    }
    private boolean merge(String cmd,String s,Guards.Note note,int line,boolean rehearsal){
        Kept using=find(file(USING,line)),master=keep(clock);int comma=s.indexOf(',');String options=comma<0?"":s.substring(comma);
        if(cmd.equals("append")){
            if(using!=null)for(String v:master.good)if(using.test(v))add.add(v);
            return false;
        }
        boolean[] rows={false,true,true,true};
        if(cmd.equals("merge")){for(Matcher m=KEEP.matcher(options);m.find();){boolean[] only=rows(m.group(1));for(int i=1;i<4;i++)rows[i]&=only[i];}}
        else{Matcher m=Guards.UNMATCHED.matcher(options);String who=m.find()?m.group(1).toLowerCase(Locale.ROOT):"none";rows[1]=who.startsWith("b")||who.startsWith("m");rows[2]=who.startsWith("b")||who.startsWith("u");}
        String[] w=Rx.split((comma<0?s:s.substring(0,comma)),"\\s+");
        for(int i=1;i<w.length&&!w[i].equalsIgnoreCase("using");i++)if(Rx.matches(w[i],V)&&master.test(w[i])&&using!=null&&using.test(w[i]))add.add(w[i]);
        String merged=note.made().isEmpty()?"_merge":note.made();
        if(rehearsal){if(!rows[2])for(String v:master.good)add.add(v);return false;}
        boolean fill=options.contains("update");
        // A file that this do-file has saved comes from the same data, so it has no observations of its own.
        boolean own=using!=null&&cmd.equals("merge");
        then=()->{
            if((!rows[2]||own)&&!fill)back(master);if(!rows[1]&&!fill)back(using);
            now.master=fill?null:master;now.using=fill?null:using;now.merged=merged;now.rows=rows;fact(merged);
        };
        return false;
    }
    private void then(Kept k,boolean rehearsal){if(rehearsal)add.addAll(k.good);else then=()->back(k);}
    /** The file that a line reads or writes, as the do-file spells it. */
    private String file(Pattern p,int line){
        Matcher m=p.matcher(doc.row(line));if(!m.find())return null;
        String t=m.group(1).strip();Matcher using=p==USE?USING.matcher(t):null;if(using!=null&&using.find())t=using.group(1).strip();
        t=Rx.replaceFirst(t,"^`\"","\"");
        if(t.startsWith("\"")){int end=t.indexOf('"',1);if(end<0)return null;t=t.substring(1,end);}
        else{int cut=t.indexOf(',');if(cut>=0)t=t.substring(0,cut);t=t.strip();if(t.indexOf(' ')>=0)t=t.substring(0,t.indexOf(' '));}
        return t.isEmpty()?null:Rx.replaceFirst(t.replace('\\','/'),"(?i)\\.dta$","");
    }
    private static final Pattern FITTED=rx(",\\s*(?:xb|mu|pr?|n)\\s*$"),RESIDUAL=rx(",\\s*(?:r|re|res\\w*)\\s*$"),TERM=rx("^(?:(?:i|c|o|co|bn|i?b\\w*|\\d\\w*)\\.)?("+V+")$");
    /** Their residuals need the effect of a group, which exists only where the estimation was run. */
    private static final Set<String> EFFECTS=Set.of("areg","xtreg","reghdfe","ivreghdfe","xtivreg","ppmlhdfe","xtabond","mixed","xtgee","xtgls");
    private Boolean predicts;
    /** An estimation in a do-file that uses predict. */
    boolean models(String cmd){
        if(!Guards.ESTIMATES.contains(cmd)&&!ESTIMATES.contains(cmd))return false;
        if(predicts==null)predicts=doc.text.contains("predict");return predicts;
    }
    private static final Pattern FILL=Pattern.compile("`(\\w+)'|\\$_?(\\w+?)_?(?!\\w)");
    /** The text with the lists that the do-file keeps in macros: reg y `controls' $regions. */
    private String filled(String s){
        if(s.indexOf('`')<0&&s.indexOf('$')<0)return s;
        StringBuffer out=new StringBuffer();Matcher m=FILL.matcher(s);
        while(m.find()){String list=lists.get(m.group(1)!=null?m.group(1):m.group(2));m.appendReplacement(out,Matcher.quoteReplacement(list==null?m.group():list));}
        return m.appendTail(out).toString();
    }
    /** The variables of an estimation, the outcome first: reg lw i.union##c.tenure, and ivregress 2sls lw exper (educ = meduc). */
    private void model(String cmd,String s){
        int comma=s.indexOf(',');String t=comma<0?s:s.substring(0,comma);
        t=filled(t);
        String[] w=Rx.split(Rx.replaceAll(t,"[()=]"," ").strip(),"\\s+|#+");List<String> out=new ArrayList<>();
        now.limited=false;now.read=w.length>1;now.own=EFFECTS.contains(cmd);
        for(int i=1;i<w.length&&i<200;i++){
            if(w[i].equals("if")||w[i].equals("in")){now.limited=true;break;}
            if(w[i].startsWith("[")){for(;i<w.length;i++)now.limited|=w[i].equals("if")||w[i].equals("in");break;}
            if(w[i].isEmpty()||Rx.matches(w[i],"(?:i|c|o|bn|i?b\\w*)\\.")||i==1&&cmd.equals("ivregress"))continue;
            Matcher m=TERM.matcher(w[i]);if(m.matches())out.add(m.group(1));else{now.read=false;if(out.isEmpty())out.add("");}
        }
        if(w.length>200)now.read=false;
        now.model=out;
    }
    /** A complementary assignment requires an exact binary domain,
     * including all missing codes. Inspect only a small, complete numeric
     * input directly after clear, and only when the selector needs proof. */
    boolean literalBit(Checks.Item input,Checks.Item after,String field){
        if(!input.foreign||after.pos<=input.pos||after.pos-input.pos>4096)return false;
        String[] rows=Rx.split(doc.text.substring(input.pos,after.pos).strip(),"\\R");
        if(rows.length<3||rows.length>130||!rows[rows.length-1].strip().equals("end"))return false;
        String[] header=Rx.split(rows[0].strip(),"\\s+");
        if(header.length>33||!header[0].equals("input"))return false;
        int column=-1;
        Set<String> names=new HashSet<>();
        for(int k=1;k<header.length;k++){
            String name=header[k];
            if(TYPE.matcher(name).matches()){
                if(name.regionMatches(true,0,"str",0,3)||++k>=header.length||TYPE.matcher(header[k]).matches())return false;
                name=header[k];
            }
            if(!Logic.ARG.matcher(name).matches()||!names.add(name))return false;
            if(field.equals(name))column=names.size()-1;
        }
        if(column<0)return false;
        for(int i=1;i<rows.length-1;i++){
            String[] cells=Rx.split(rows[i].strip(),"\\s+");
            if(cells.length!=names.size()||!cells[column].equals("0")&&!cells[column].equals("1"))return false;
            for(String cell:cells)if(!INPUT_NUMBER.matcher(cell).matches())return false;
        }
        return true;
    }
    private static final Pattern INPUT_NUMBER=Pattern.compile("(?:-?\\d+(?:\\.\\d+)?|\\.[a-z]?)");
    /** The rows after an input statement: a column without a dot is complete. In a block of Mata nothing is lost, unless it writes to the data. */
    void block(String text,int at,Runnable effect){
        clock++;Matcher head=INPUT.matcher(text);
        if(!head.find()){boolean was=hold;hold=!STORES.matcher(text).find();try{effect.run();}finally{hold=was;}return;}
        effect.run();if(text.length()>200_000)return;
        List<String> names=new ArrayList<>();for(String x:Rx.split(Rx.replaceFirst(head.group(1),"//.*$","").strip(),"[\\s,]+"))if(!x.isEmpty()&&!TYPE.matcher(x).matches()&&!Rx.matches(x,"(?i)clear|auto\\w*|label"))names.add(x);
        boolean[] open=new boolean[names.size()];int rows=0;
        for(String row:Rx.split(text.substring(head.end()),"\\R")){
            String t=row.strip();if(t.equals("end"))break;if(t.isEmpty())continue;
            Matcher m=CELL.matcher(t);int n=0;while(m.find()){if(n<open.length&&Rx.matches(m.group(),"\\.[a-z]?"))open[n]=true;n++;}
            if(n!=open.length)return;
            rows++;
        }
        if(rows>0)for(int i=0;i<open.length;i++)if(!open[i]&&Rx.matches(names.get(i),V))fact(names.get(i));
    }
    private static final Pattern CELL=Pattern.compile("\"[^\"]*\"|[^\\s,]+");
}
