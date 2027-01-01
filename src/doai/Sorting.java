package doai;

import java.util.*;
import java.util.regex.*;

/**
 * The order of the observations, as far as the lines say. Stata puts observations that agree on the
 * sort variables in a random order, so x[_n-1] within a group needs a variable that sets the order.
 * The data can be stored in the right order, though, and a sort that finds its order already there moves nothing.
 * So this speaks only when two sorts in the file show that the observations of a group were mixed.
 */
final class Sorting {
    static final class State {
        final List<String> keys;final int line;
        /** Nothing shows that the last sort moved any rows, so the data can be sorted by further variables after these. */
        final boolean more;
        State(List<String> keys,int line,boolean more){this.keys=keys;this.line=line;this.more=more;}
    }
    /** by a b (c), sort: */
    static final class By {
        private static final Pattern FORM=Pattern.compile("\\bby(s|so|sor|sort)? ([^:(,]+?) ?(\\(([^)]*)\\))? ?(?:,([^:]*))?:"),SPACE=Pattern.compile("\\s+");
        List<String> keys,within;boolean sorts,unclear;
        static By read(String prefix){
            if(!prefix.contains("by"))return null;
            // A comment between two variables is blank here, and it can be long.
            Matcher m=FORM.matcher(SPACE.matcher(prefix).replaceAll(" "));if(!m.find())return null;
            By b=new By();b.keys=names(m.group(2));b.within=m.group(3)==null?null:names(m.group(4));
            b.sorts=m.group(1)!=null||m.group(5)!=null&&Rx.matches(m.group(5),"(?s).*\\bs(?:o|or|ort)?\\b.*");
            b.unclear=b.keys==null||m.group(3)!=null&&b.within==null;return b;
        }
    }
    static final Pattern MARK=Pattern.compile("[*?~]|\\w-\\w");
    private static final String NAME="[\\w`'$]+",STEP="\\[\\s*_n\\s*[-+]\\s*\\d+\\s*\\]",SAME="\\s*(?:==|!=|~=)\\s*";
    private static final Pattern NEXT=Pattern.compile("("+NAME+")?\\[\\s*_n\\s*[-+]");
    /** x != x[_n-1] asks whether x is the same in the whole group. In groups of a known size, _n == 1 and _N say which one is meant. */
    private static final Pattern COMPARED=Pattern.compile("(?<![\\w`'$])("+NAME+")"+SAME+"\\1"+STEP+"|(?<![\\w`'$])("+NAME+")"+STEP+SAME+"\\2(?![\\w`'$\\[])"),PLACE=Pattern.compile("\\b_n\\s*==|==\\s*_n\\b|\\b_N\\b");
    private static final Pattern MERGE=Pattern.compile("^mer(?:ge?)?\\s++([1m]:1)\\s++([^,\\s]++(?:\\s++(?!using\\b)[^,\\s]++)*+)\\s++using\\b"),OPTION_BY=Pattern.compile(",.*\\bby\\s*\\(([^)]*)\\)");
    private static final Pattern RENAME=Pattern.compile("^\\w+\\s+(\\w+)\\s+(\\w+)\\s*$"),NOT=Pattern.compile("(?s),.*\\bnot\\b"),COPIES=Pattern.compile(",.*\\b(?:g(?:en\\w*)?|pre\\w*)\\s*\\(");
    private static final Pattern FIXED=Pattern.compile("^set?\\s+sort(?:seed|rngstate)\\b"),SORTS=Pattern.compile("\\b(?:sort|gsort|isid|xtset|tsset|bys\\w*|by|merge|append|joinby|reshape|restore|use|do|run|include)\\b|[`$]\\w+'?\\s*$");
    private static final Set<String> CHANGES=Set.of("destring","tostring","recode","mvdecode","mvencode");
    private static final Set<String> STAYS=Set.of("generate","egen","foreach","forvalues","while","tempvar","tempname","tempfile","tokenize","args","syntax","marksample","markout","gettoken","unab","macro","drop","keep","preserve",
        "encode","decode","split","predict","clonevar","recast","quietly","noisily","tabulate","tab2","table","duplicates","xtile","pctile","misstable","inspect","program","end");
    private final Checks check;private final Document doc;
    /** Null while nobody can tell the order. */
    private State now,outer;private boolean inside,fixed,entered;
    /** Together these identify each observation. */
    private Set<String> unique;
    Sorting(Checks check,Document doc){this.check=check;this.doc=doc;}

    void unknown(){
        now=null;unique=null;entered=false;
        Checks.Item item=check.items().get(check.at());
        // An input block supplies source columns. For sorting purposes they
        // are independent inputs, even though the script created them.
        for(String name:inputFields(item,false))from.put(name,new ArrayList<>(List.of(SELF)));
    }
    static List<String> inputFields(Checks.Item item,boolean numericOnly){
        if(!item.foreign)return List.of();
        Matcher header=INPUT.matcher(item.key);
        if(!header.matches())return List.of();
        List<String> names=new ArrayList<>();
        Matcher word=FIELD.matcher(header.group(1));
        while(word.find()){
            String name=word.group();
            if(!TYPE.matcher(name).matches())names.add(name);
            else if(numericOnly&&name.regionMatches(true,0,"str",0,3))return List.of();
        }
        return names;
    }
    private static final Pattern INPUT=Pattern.compile("(?i)^(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+"+
            "inp(?:u(?:t)?)?\\s++(\\w[\\w\\s]*+)(?://(?!/).*)?$"),
        FIELD=Pattern.compile("[A-Za-z_]\\w*+"),TYPE=Pattern.compile("(?i)byte|int|long|float|double|str(?:L|\\d+)");
    private static final Set<String> RUN=Set.of("do","run","include"),
        SIMPLE_SORT=Set.of("sort","gsort","isid","format","display","list","count","summarize");
    State mark(){return now;}
    /** The end of a branch that may not have run. */
    void leave(State before){unique=null;if(now!=before)now=null;}

    private static final Pattern FIRST_BY=Pattern.compile("(?:^|[:\\s])by\\s++("+Logic.V+")(?=\\s|:|,|\\()");
    /** Descending on the first grouping key conflicts with by when the key
     * varies. A loaded column can be constant, so leave the decision open. */
    private void descending(By by,String prefix,int pos){
        if(by.sorts||by.unclear||now==null||now.keys.isEmpty()||check.at()==0)return;
        String first=by.keys.get(0);
        if(!Logic.ARG.matcher(first).matches()||!now.keys.get(0).equals("-"+first)||!check.origin.raw(first))return;
        Checks.Item prior=check.items().get(check.at()-1);
        if(prior.foreign||prior.syntax().skip!=0||!prior.syntax().command.equals("gsort")||prior.syntax().macro)return;
        Matcher key=FIRST_BY.matcher(prefix);if(!key.find()||!key.group(1).equals(first))return;
        int start=pos-prefix.length();
        check.warn(start+key.start(1),start+key.end(1),"ORDER","Check the order of "+first,
            "Line "+doc.line(prior.pos)+" sorted "+first+" in descending order. If it has different values, by needs them in ascending order and Stata can stop. Check the intended order within each group before sorting.","");
    }

    void visit(int pos,String s,String cmd,Guards.Note note,String prefix,boolean body,boolean loop){
        if(body!=inside){inside=body;unique=null;if(body){outer=now;now=null;}else now=outer;}
        if(!body&&(cmd.equals("use")||cmd.equals("sysuse")||cmd.equals("webuse")
            ||cmd.equals("clear")&&Rx.matches(s,"(?i)clear(?:\\s+all)?"))){
            from.clear();parts.clear();
        }
        if(cmd.equals("set")&&FIXED.matcher(s).find())fixed=true;
        By by=By.read(prefix);
        if(by!=null&&cmd.equals("egen")&&!fixed&&loose(by,pos))rank(pos,note,by);
        if(by!=null&&(cmd.equals("generate")||cmd.equals("replace"))&&s.indexOf('[')>0&&loose(by,pos)&&(unique==null||!by.keys.containsAll(unique))&&!settled(cmd,note,by))report(pos,s,by);
        boolean captured=Checks.captured(prefix.toLowerCase(Locale.ROOT)),stats=prefix.contains("statsby")&&prefix.contains("clear");
        if(by!=null&&!captured&&!stats&&!body&&!loop)descending(by,prefix,pos);
        unique=loop||stats?null:identified(s,cmd,note,by,captured&&!confirmed());
        State next=stats?statistics(prefix,pos):next(by==null?now:grouped(now,by,pos),pos,s,cmd,note);
        now=next!=now&&captured?null:next;
        made(s,cmd,note,by);
        // A helper can change all columns and any earlier order. Start a new
        // sequence of explicit sorts using only the keys named afterwards.
        if(RUN.contains(cmd)&&!body){
            from.clear();parts.clear();now=null;unique=null;
            entered=!captured&&!loop&&by==null&&s.indexOf('$')<0&&s.indexOf('`')<0;
        }else if(body||captured||by!=null||!SIMPLE_SORT.contains(cmd))entered=false;
    }
    private static final Pattern EACH=Pattern.compile("\\bstatsby\\b.*\\bby\\s*\\(([^)]*)\\)");
    /** statsby, by(region year) clear: puts one row for each group in place of the data, in the order of the groups. */
    private State statistics(String prefix,int pos){
        Matcher m=EACH.matcher(prefix);List<String> keys=m.find()?names(m.group(1)):null;return keys==null?null:new State(keys,doc.line(pos),true);
    }
    /** unique assigns distinct ranks to tied scores. An unrelated earlier
     * sort can leave the tie order unspecified. Arbitrary ties may be intended. */
    private void rank(int pos,Guards.Note note,By by){
        Guards.Assignment a=note.assign();
        if(a==null||!a.sign.equals("=")||a.some())return;
        int comma=Checks.topComma(a.value);
        if(comma<0||!a.value.substring(comma+1).strip().equalsIgnoreCase("unique"))return;
        Expression call=a.result();
        if(call==null||call.kind!=Expression.Kind.CALL||!call.text.equals("rank")||call.parts.size()!=1)return;
        Expression x=call.parts.get(0);
        if(x.kind==Expression.Kind.NEGATE)x=x.parts.get(0);
        if(x.kind!=Expression.Kind.NAME||x.text.startsWith("_")||drawn(x.text))return;
        String score=x.text;
        if(unique!=null&&unique.stream().allMatch(v->by.keys.contains(v)||v.equals(score)))return;
        check.note(pos+a.from+call.from,pos+a.from+call.to,"ORDER","Tied scores can receive different ranks",
            "If "+x.text+" ties within "+String.join(" ",by.keys)+", unique assigns distinct ranks and which row gets each rank can vary. "+
            "For reproducible results, order by score and a unique tie-breaker before numbering eligible rows. Keep this if arbitrary ties are intended.","");
    }
    private void report(int pos,String s,By by){
        if(PLACE.matcher(s).find())return;
        String rest=COMPARED.matcher(s).replaceAll(m->" ".repeat(m.end()-m.start()));
        for(Matcher m=NEXT.matcher(rest);m.find();){
            if(m.group(1)==null||by.keys.contains(m.group(1))||drawn(m.group(1)))continue;
            String keys=String.join(" ",by.keys);boolean before=s.charAt(m.end()-1)=='-';
            int end=s.indexOf(']',m.end());if(end<0)return;
            String order=now.keys.size()==1?now.keys.get(0):"";
            String example=Logic.ARG.matcher(order).matches()&&!by.keys.contains(order)?
                " If "+order+" sets the intended order, use bysort "+keys+" ("+order+") before the colon.":
                " Put the intended order variable in parentheses after the grouping variables.";
            check.warn(pos+m.start(),pos+end+1,"ORDER","Check the order within each group",
                "The data were last sorted by "+String.join(" ",now.keys)+" on line "+now.line+". When rows tie on "+keys+", which observation comes "+(before?"before":"after")+" this one "+
                (fixed?"is arbitrary, although it is the same in every run":"can change from run to run")+
                "."+example+" Check that the group and order keys identify each row or add a tie-breaker.","");
            return;
        }
    }
    private static boolean macro(List<String> names){for(String v:names)if(v.indexOf('`')>=0||v.indexOf('$')>=0)return true;return false;}
    private static boolean starts(List<String> all,List<String> first){return all.size()>=first.size()&&all.subList(0,first.size()).equals(first);}
    /** The variables of a list, or null when a wildcard or a range hides them. */
    static List<String> names(String s){
        List<String> out=new ArrayList<>();
        for(String w:Rx.split(s.strip(),"[\\s+]+")){if(MARK.matcher(w).find()||w.equals("-"))return null;if(!w.isEmpty())out.add(w);}
        return out.isEmpty()?null:out;
    }

    // Did a sort move the rows?
    /** The observations of each group stand in the random order that a sort in this file has left. */
    private boolean loose(By by,int pos){
        if(now==null||by.within!=null||by.unclear||macro(by.keys)||!by.sorts&&!starts(now.keys,by.keys))return false;
        State after=grouped(now,by,pos);return !after.more&&by.keys.containsAll(after.keys);
    }
    private State grouped(State st,By by,int pos){
        if(by.unclear)return null;
        if(!by.sorts)return st;
        if(by.within==null)return sorted(st,by.keys,pos);
        List<String> all=new ArrayList<>(by.keys);all.addAll(by.within);return sorted(st,all,pos);
    }
    private State sorted(State st,List<String> keys,int pos){
        if(st!=null&&starts(st.keys,keys))return st;
        return new State(keys,doc.line(pos),st==null||(starts(keys,st.keys)?st.more:!moves(st.keys,keys)));
    }
    /** Sorting data by "keys" that are sorted by "old" surely puts some rows elsewhere. It may not when one variable can follow the other,
     * as a month follows the day, or as all firms of a region can have neighbouring numbers. */
    private boolean moves(List<String> old,List<String> keys){
        int p=0;while(old.get(p).equals(keys.get(p)))p++;
        List<String> was=old.subList(p,old.size()),will=keys.subList(p,keys.size());if(macro(was)||macro(will))return false;
        String x=bare(will.get(0));
        // gsort -id turns the order around.
        if(x.equals(bare(was.get(0))))return true;
        for(String v:will){
            boolean time=time(bare(v)),there=false;
            for(String y:was){if(bare(y).equals(bare(v))){there=true;break;}time|=time(bare(y));}
            if(there&&!time)return false;
        }
        Set<String> of=sortSources(x);if(open(of))return false;
        for(String y:was){
            y=bare(y);if(y.equals(x))continue;
            Set<String> by=sortSources(y);if(time(x)&&time(y)||open(by)||!Collections.disjoint(of,by))return false;
        }
        return true;
    }
    private Set<String> sortSources(String v){
        return entered&&!check.origin.explicit(v)&&Logic.ARG.matcher(v).matches()?Set.of(v):sources(v,true);
    }
    private static String bare(String v){return v.startsWith("-")?v.substring(1):v;}
    private static final Pattern TIME=Pattern.compile("(?i).*(?:year|month|quarter|week|date|time|day|wave|round|period|visit|when|hour|minute|semester|season|phase|cohort).*|(?:.*_)?(?:yr|mon?|qtr|wk|dt|era|[tyqmdw])\\d*");
    private static boolean time(String v){return TIME.matcher(v).matches();}

    // What each variable was made from
    private static final String SELF=".",ANY="*",ROW="_n",DRAWN="#",GROUP="\n";private static final int MANY=40;
    private final Map<String,List<String>> from=new HashMap<>();
    private static final Pattern WORD=Pattern.compile("(?<![\\w.])[\\p{L}_]\\w*+(?!\\s*+\\()");
    private static boolean open(Set<String> sources){return sources.contains(ANY)||sources.contains(ROW);}
    private void add(String v,String text,boolean anew){
        List<String> by=anew?null:from.get(v);
        if(by==null){by=new ArrayList<>(2);if(!anew)by.add(check.origin.apart(v)?SELF:"`");from.put(v,by);}
        by.add(by.size()<MANY?text:"`");if(by.size()>MANY)by.subList(1,by.size()-1).clear();
    }
    private void made(String s,String cmd,Guards.Note note,By by){
        switch(Origin.command(cmd,s)){
            case "generate":case "egen":case "clonevar":case "replace":{
                var a=note.written();if(a==null)return;
                boolean anew=!cmd.equals("replace");add(a.target,a.value,anew);if(by!=null)add(a.target,GROUP+(by.unclear?"`":String.join(" ",by.keys)),false);return;
            }
            case "rename":case "ren":{Matcher m=RENAME.matcher(s);if(m.matches())add(m.group(2),m.group(1),true);return;}
            case "encode":case "decode":case "destring":case "tostring":case "recode":case "xtile":case "pctile":case "split":
                if(!note.made().isEmpty())add(note.made(),s.substring(s.indexOf(' ')+1),true);
                // split tag, p("_") makes tag1, tag2 and so on.
                if(s.startsWith("split")){Matcher m=PARTS.matcher(s);if(m.find())parts.put(note.made().isEmpty()?m.group(1):note.made(),m.group(1));}
                return;
            // The number or name of the old columns is a variable of its own.
            case "reshape":{Matcher m=JAY.matcher(s);if(m.find()&&s.contains("long"))from.put(m.group(1),new ArrayList<>(List.of(SELF)));return;}
            default:
        }
    }
    private final Map<String,String> parts=new HashMap<>();
    private static final Pattern PARTS=Pattern.compile("^split[\\s(]+(\\w+)"),JAY=Pattern.compile("\\bj\\s*\\(\\s*(\\w+)");
    private String part(String v){int n=v.length();while(n>0&&Character.isDigit(v.charAt(n-1)))n--;return n==v.length()||parts.isEmpty()?null:parts.get(v.substring(0,n));}
    /** The variables of the data that this one was made from. */
    private Set<String> sources(String v,boolean groups){
        Set<String> out=new HashSet<>(),seen=new HashSet<>();Deque<String> open=new ArrayDeque<>();open.add(v);
        while(!open.isEmpty()){
            String w=open.poll();if(!seen.add(w))continue;
            List<String> by=from.get(w);if(seen.size()>200){out.add(ANY);return out;}
            if(by==null){String of=part(w);if(of!=null)open.add(of);else out.add(check.origin.apart(w)?w:ANY);continue;}
            for(String t:by){
                if(t.equals(SELF)){out.add(w);continue;}
                if(!groups&&t.startsWith(GROUP))continue;
                if(t.indexOf('`')>=0||t.indexOf('$')>=0){out.add(ANY);return out;}
                if(Conditions.RANDOM.matcher(t).find())out.add(DRAWN);
                for(Matcher m=WORD.matcher(t);m.find();){
                    String x=m.group();if(x.equals("_n")||x.equals("_N"))out.add(ROW);else if(!x.equals("if")&&!x.equals("in"))open.add(x);
                }
            }
        }
        // gen one = 1 follows every variable.
        if(out.isEmpty())out.add(ANY);
        return out;
    }
    /** Made from random numbers and _n alone. The value belongs to a place in the data, whatever observation stands there. */
    private boolean drawn(String v){
        if(!from.containsKey(v))return false;
        for(String x:sources(v,false))if(!x.equals(DRAWN)&&!x.equals(ROW))return false;
        return true;
    }

    /** If the next command would stop on failure, the check must have succeeded to reach any later line. */
    private boolean confirmed(){
        int i=check.at()+1;List<Checks.Item> items=check.items();
        if(i>=items.size()||items.get(i).foreign)return false;
        Checks.Parsed p=items.get(i).syntax();
        return p.skip==0&&p.command.equals("assert")&&Rx.matches(p.body,"\\w+\\s+(?:_rc\\s*==\\s*0|0\\s*==\\s*_rc|!\\s*_rc)\\s*");
    }
    /** Only an assertion about every row can rule out a second observation in the group. */
    private static boolean singleton(String s){
        // fast stops at the first failure. An option such as rc0 can let a failed check pass.
        int comma=s.indexOf(',');
        if(!s.contains("_N"))return false;
        if(comma>=0){
            String option=s.substring(comma+1).strip();
            if(option.isEmpty()||!"fast".startsWith(option))return false;
        }
        Expression e=Expression.all(list(s));if(e==null||e.kind!=Expression.Kind.COMPARE)return false;
        Expression a=e.parts.get(0),b=e.parts.get(1);
        boolean left=a.kind==Expression.Kind.NAME&&a.text.equals("_N");
        if(!left&&(b.kind!=Expression.Kind.NAME||!b.text.equals("_N")))return false;
        Expression n=left?b:a;if(n.kind!=Expression.Kind.NUMBER)return false;
        return n.value()==1&&(e.text.equals("==")||e.text.equals(left?"<=":">="))||n.value()==2&&e.text.equals(left?"<":">");
    }
    /** Which variables identify each observation after this line. */
    private Set<String> identified(String s,String cmd,Guards.Note note,By by,boolean captured){
        List<String> out=null;
        switch(cmd){
            case "assert":
                if(captured||!singleton(s)||by!=null&&(by.unclear||macro(by.keys)))return unique;
                if(by==null)return Set.of();
                out=by.keys;break;
            // A captured check can fail. Keep an earlier key but do not learn a new one.
            case "isid":if(captured||s.contains(" using "))return unique;out=names(list(s));break;
            case "xtset":case "tsset":if(captured)return unique;out=names(list(s));if(out==null||out.size()!=2)return unique;break;
            case "collapse":{if(captured)return null;Matcher k=Guards.option(OPTION_BY,s);if(k.lookingAt())out=names(k.group(1));break;}
            case "duplicates":{
                if(captured)return unique;
                Matcher d=ONE.matcher(s);String k=d.find()?d.group(1).strip():"";
                if(k.isEmpty()||!Character.isLetterOrDigit(k.charAt(k.length()-1))&&!k.endsWith("_"))return unique;
                out=names(k);break;
            }
            case "set":return unique!=null&&Rx.matches(s,"set?\\s+obs\\b.*")?null:unique;
            case "generate":case "egen":case "clonevar":case "replace":{
                if(unique==null)return null;
                var a=note.written();return a==null||unique.contains(a.target)?null:unique;
            }
            case "sort":case "gsort":case "drop":case "keep":case "preserve":case "save":return unique;
            default:return STAYS.contains(cmd)||Conditions.QUIET.contains(cmd)?unique:null;
        }
        if(unique!=null&&out!=null&&out.containsAll(unique))return unique;
        return out==null||macro(out)?null:new HashSet<>(out);
    }
    private static final Pattern ONE=Pattern.compile("^\\w+\\s+drop\\s++([^,]*+),.*\\bforce\\b"),LAST=Pattern.compile("^(?:keep\\s+if\\s+_n\\s*==\\s*_N|drop\\s+if\\s+_n\\s*(?:!=|~=|<)\\s*_N)\\s*$");
    /** A cumulative calculation has to update every row after the first one. */
    private static boolean allSteps(Guards.Assignment a){
        if(!a.some())return true;
        return !a.ranged()&&allSteps(a.where());
    }
    private static boolean allSteps(Expression e){
        if(e==null)return false;
        if(e.kind==Expression.Kind.NUMBER)return e.value()!=0;
        if(e.kind==Expression.Kind.AND){for(Expression part:e.parts)if(!allSteps(part))return false;return true;}
        if(e.kind!=Expression.Kind.COMPARE)return false;
        Expression x=e.parts.get(0),y=e.parts.get(1);
        boolean left=x.kind==Expression.Kind.NAME&&x.text.equals("_n");
        if(!left&&(y.kind!=Expression.Kind.NAME||!y.text.equals("_n")))return false;
        Expression n=left?y:x;if(n.kind!=Expression.Kind.NUMBER)return false;
        double k=n.value();
        if(e.text.equals("!="))return k<2||k!=Math.rint(k);
        return k<2&&e.text.equals(left?">":"<")||k<=2&&e.text.equals(left?">=":"<=");
    }
    /** m = max(m, m[_n-1]), p = p*p[_n-1] and s = s+s[_n-1], when the next lines keep only the last value of each group. It does not depend on the order. */
    private boolean settled(String cmd,Guards.Note note,By by){
        if(!cmd.equals("replace"))return false;
        var a=note.assign();Expression e=a==null?null:a.result();if(e==null)return false;
        boolean fits=e.kind==Expression.Kind.PRODUCT||e.kind==Expression.Kind.SUM&&e.text.equals("+")||e.kind==Expression.Kind.CALL&&(e.text.equals("max")||e.text.equals("min"));
        if(!fits||!allSteps(a)||a.value.indexOf('[')!=a.value.lastIndexOf('['))return false;
        int lags=0;for(Expression x:e.parts)if(x.kind==Expression.Kind.UNKNOWN&&x.text.startsWith(a.target+"[")&&Rx.replaceAll(x.text,"\\s+","").equals(a.target+"[_n-1]"))lags++;
        return lags==1&&ends(a.target,by);
    }
    private boolean ends(String v,By by){
        List<Checks.Item> all=check.items();
        for(int i=check.at()+1;i<all.size()&&i<check.at()+8;i++){
            Checks.Item item=all.get(i);if(item.foreign)return false;
            Checks.Parsed p=item.syntax();if(p.body.isEmpty())continue;
            boolean last=LAST.matcher(p.body).find();if(!last&&!Logic.includes(p.body,v))continue;
            By then=p.skip==0?null:By.read(item.key.substring(0,p.skip));
            if(then==null||then.unclear||then.within!=null||!then.keys.equals(by.keys))return false;
            var a=p.note.assign();
            return last||a!=null&&!a.some()&&Rx.replaceAll(a.value,"\\s+","").equals(v+"[_N]");
        }
        return false;
    }

    /** What stands between the command and its options. */
    private static String list(String s){
        int from=0;while(from<s.length()&&!Character.isWhitespace(s.charAt(from))&&s.charAt(from)!=',')from++;
        int comma=s.indexOf(',',from);return (comma<0?s.substring(from):s.substring(from,comma)).strip();
    }
    private boolean key(State st,String v){
        if(v.indexOf('`')<0&&v.indexOf('$')<0)return st.keys.contains(v)||st.keys.contains("-"+v);
        Shape p=check.guards.shape(v);for(String k:st.keys)if(k.indexOf('`')>=0||k.indexOf('$')>=0||p.matches(bare(k)))return true;
        return false;
    }
    private State next(State st,int pos,String s,String cmd,Guards.Note note){
        switch(cmd){
            case "sort":case "gsort":case "xtset":case "tsset":case "isid":return sort(st,s,cmd,pos);
            case "merge":{
                Matcher k=MERGE.matcher(s);if(!k.find())return null;
                if(k.group(2).strip().equals("_n"))return st;
                List<String> keys=names(k.group(2));return keys==null?null:sorted(st,keys,pos);
            }
            case "collapse":{Matcher k=Guards.option(OPTION_BY,s);List<String> keys=k.lookingAt()?names(k.group(1)):null;return keys==null?null:new State(keys,doc.line(pos),true);}
            default:
        }
        if(st==null)return null;
        switch(cmd){
            case "":return s.startsWith("`")||s.startsWith("$")?null:st;
            case "restore":return Guards.option(NOT,s).lookingAt()?st:null;
            case "rename":case "ren":{
                Matcher m=RENAME.matcher(s);if(!m.matches())return null;
                if(!key(st,m.group(1)))return key(st,m.group(2))?null:st;
                List<String> keys=new ArrayList<>();for(String v:st.keys)keys.add(v.equals(m.group(1))?m.group(2):v.equals("-"+m.group(1))?"-"+m.group(2):v);
                return new State(keys,st.line,st.more);
            }
            case "if":case "else":return !s.endsWith("{")&&SORTS.matcher(s).find()?null:st;
            // A sort variable gets other values.
            case "generate":case "egen":case "clonevar":case "replace":{var a=note.written();return a==null||key(st,a.target)?null:st;}
            default:
        }
        if(CHANGES.contains(cmd)&&!(cmd.equals("recode")||!note.replaces()&&cmd.endsWith("string")?Guards.option(COPIES,s).lookingAt():false)){
            int end=s.indexOf('(');String v=list(end<0?s:s.substring(0,end));
            // Without a list, destring goes through every variable.
            List<String> names=v.isEmpty()?null:names(v);if(names==null||names.contains("_all"))return null;
            for(String x:names)if(key(st,x))return null;
            return st;
        }
        return STAYS.contains(cmd)||Conditions.QUIET.contains(cmd)||CHANGES.contains(cmd)?st:null;
    }
    private State sort(State st,String s,String cmd,int pos){
        int comma=s.indexOf(',');String option=comma<0?"":s.substring(comma),of=list(s);
        if(cmd.equals("isid")&&(!Rx.matches(option,"(?s).*\\bsort\\b.*")||s.contains(" using ")))return st;
        // Without variables, xtset uses the ones that are stored with the data.
        if(of.isEmpty())return cmd.endsWith("set")&&!option.contains("clear")?null:st;
        if(of.contains(" in "))return null;
        if(cmd.equals("gsort"))of=Rx.replaceAll(of,"-\\s+","-");
        List<String> keys=names(of);if(keys==null)return null;
        // A panel variable alone does not sort.
        if(cmd.equals("xtset")&&keys.size()==1)return st;
        State out=sorted(st,keys,pos);return out!=st&&option.contains("stable")?new State(keys,out.line,true):out;
    }
}
