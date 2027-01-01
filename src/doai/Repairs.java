package doai;

import java.util.*;
import java.util.regex.*;

/**
 * A line can look wrong until a later line puts it right. Keep such findings aside
 * and withdraw them when that line turns up. Nothing is withdrawn on a guess: the wrong
 * value must not have been used, saved or passed on in the meantime.
 */
final class Repairs {
    private static final Pattern NAMES=Pattern.compile("missing values of ([\\w, ]+) or leave|Check ([\\w, ]+) before replacing"),
        WEIGHT=Pattern.compile("when (\\w+) is zero or (\\d+) and only"),WORD=Pattern.compile("[\\w*?]+");
    /** These say something about a variable and do not read its values. */
    private static final Set<String> TALK=Set.of("label","lab","format","order","compress","notes","note");
    /** These show the data and change nothing. */
    private static final Set<String> LOOKS=Set.of("tabulate","tab1","tab2","summarize","count","list","describe","codebook","display","misstable","inspect","browse");
    private static final Set<String> HARMLESS=Set.of("generate","egen","label","lab","format","order","compress","destring","notes","note","display");
    /** These work with the data and leave every value as it is. What they don't name cannot spoil anything before it is mended. */
    private static final Set<String> SHOWN=Set.of("tabulate","tab1","tab2","tabstat","table","summarize","count","list","describe","codebook","inspect","misstable","correlate","pwcorr","spearman","ttest","oneway","ranksum","proportion","mean","total",
        "regress","logit","probit","logistic","ologit","oprobit","mlogit","poisson","nbreg","xtreg","xtlogit","areg","ivregress","qreg","tobit","glm","test","testparm","lincom","margins","estimates","estat",
        "histogram","scatter","twoway","graph","kdensity","sort","gsort","xtset","tsset","svyset","set","local","global","scalar","matrix","isid","assert","mark","markout","tempvar","tempname","tempfile","timer","log","version","more","sleep"),
        ALL_VARS=Set.of("summarize","list","codebook","inspect","misstable","correlate","pwcorr","tab1");
    private static final Pattern EVERY=Pattern.compile("(?:^|\\s)(?:\\*|_all)(?=\\s|,|$)"),NO_LIST=Pattern.compile("(?is)^\\s*\\w+\\s*(?:(?:if|in)\\b.*|,.*|sum\\w*\\s*)?$");
    /** The line shows results or drops other variables, and nothing in it needs the variables that wait. */
    private boolean shown(String s,String cmd,boolean selects){
        if(selects)return cmd.equals("drop")&&!EVERY.matcher(s).find();if(cmd.equals("rename"))return s.indexOf('*')<0&&s.indexOf('(')<0;
        return SHOWN.contains(cmd)&&!EVERY.matcher(s).find()&&!(ALL_VARS.contains(cmd)&&NO_LIST.matcher(cmd.equals("misstable")?s.replaceFirst("\\w+\\s+","") :s).matches());
    }
    private static final Set<String> FRESH=Set.of("use","clear","import","merge","append","restore","collapse","reshape","frame","program","end",
        "save","saveold","export","outsheet","outfile","preserve","do","run","include","file","post","putmata","mata");
    private static final class Pending {
        final Finding finding;final String target;final Set<String> tested,open;
        /** The two sides of a weighted average, with the weight at which each one stands alone. */
        final Map<String,String> sides;final Set<String> filled=new HashSet<>();boolean done;
        Guards.Assignment made;
        /** replace se = . if age > 50 took a value away. It stays away, whatever a later line does to se. */
        boolean erases;
        /** The line has a |. A test for the plain dot is enough to mend it, unless the do-file names a code such as .a. */
        boolean bar;
        /** The lines with drop or keep that did not mend it. After 20 of them nobody waits any longer, which keeps long do-files fast. */
        int looks;
        /** replace hi = . if x == ., or replace hi = cond(x == ., ., hi). */
        static boolean empties(Expression e){
            if(e==null)return true;if(e.kind==Expression.Kind.MISSING)return true;
            for(Expression p:e.parts)if(empties(p))return true;
            return false;
        }
        static boolean erases(Expression e){
            if(e==null)return false;if(e.kind==Expression.Kind.MISSING)return true;
            // cond(x > 5, ., y): a missing x takes the first branch.
            if(e.kind==Expression.Kind.CALL&&e.text.equals("cond")&&e.parts.size()>2)return erases(e.parts.get(1));
            for(Expression p:e.parts)if(erases(p))return true;
            return false;
        }
        Pending(Finding f,String target,Set<String> names,Map<String,String> sides){finding=f;this.target=target;tested=names;open=new HashSet<>(names);this.sides=sides;}
    }
    /** replace x = "value" if x == "tested" & place == "somewhere", with a damaged character in one of the strings. */
    private static final class Garbled {
        final Finding finding;final String bad;final Text text;
        Garbled(Finding f,String bad,Text text){finding=f;this.bad=bad;this.text=text;}
    }
    private static final class Text {
        String target,value;
        final Map<String,String> equal=new LinkedHashMap<>();
        final List<String> fragments=new ArrayList<>();
        boolean clear=true;
    }
    private final Document doc;
    private final List<Finding> out;
    /** By the variable that got the wrong value, and then by each variable that was tested. */
    private final TreeMap<String,Map<String,List<Pending>>> pending=new TreeMap<>();
    /** For each tested variable, the variables above that depend on it. */
    private final Map<String,Set<String>> testers=new HashMap<>();
    private void wait(Pending p){
        var of=pending.computeIfAbsent(p.target,k->new HashMap<>(4));
        for(String v:p.tested)of.computeIfAbsent(p.sides.isEmpty()?v:SIDES+v,k->new ArrayList<>(1)).add(p);
        for(String v:p.tested)testers.computeIfAbsent(v,k->new HashSet<>(2)).add(p.target);
        if(p.made!=null&&p.tested.size()==1)for(String v:p.made.names())if(!p.tested.contains(v))changed.putIfAbsent(v,-1);
    }
    private static final Pattern RANGE=Pattern.compile("(?i)(?:=\\s*(?:row\\w+|any\\w+|group|concat|diff|tag)\\s*\\([^)]*?|^destring\\s[^,]*?)\\w\\s*-\\s*[a-z_]");
    /** Averages wait under a key of their own. */
    private static final String SIDES="/";
    /** Where a second input last changed while a finding was waiting. A repeated qualifier
     * only denotes the original rows if its inputs still mean the same thing. */
    private final Map<String,Integer> changed=new HashMap<>();
    private boolean stable(Pending p){
        if(p.made==null||p.made.result()==null)return false;
        if(!changed.isEmpty())for(String v:p.made.names())if(changed.getOrDefault(v,-1)>p.finding.start)return false;
        return true;
    }
    private void settle(){pending.clear();testers.clear();changed.clear();}
    /** An explicit subscript is one expression leaf. A comma can denote a matrix cell. */
    private static boolean indexed(Expression e,String target){
        return e.kind==Expression.Kind.UNKNOWN&&e.text.startsWith(target+"[")&&e.text.endsWith("]")&&e.text.indexOf(',')<0;
    }
    private static boolean identity(Expression e,String target){
        return e!=null&&(e.kind==Expression.Kind.NAME&&e.text.equals(target)
            ||indexed(e,target)&&e.text.substring(target.length()+1,e.text.length()-1).strip().equals("_n"));
    }
    /** Adding zero cannot undo a wrong 1. Arithmetic can still erase a code such as .a,
     * so it counts as a write to an input used by a later condition. */
    private static boolean neutral(Expression e,String target){
        for(int depth=0;e!=null&&depth<8;depth++){
            if(identity(e,target))return true;
            boolean sum=e.kind==Expression.Kind.SUM;
            if(!sum&&e.kind!=Expression.Kind.PRODUCT&&e.kind!=Expression.Kind.QUOTIENT)return false;
            Expression a=e.parts.get(0),b=e.parts.get(1);int unit=sum?0:1;
            if(b.kind==Expression.Kind.NUMBER&&b.value()==unit)e=a;
            else if((e.kind==Expression.Kind.PRODUCT||sum&&e.text.equals("+"))&&a.kind==Expression.Kind.NUMBER&&a.value()==unit)e=b;
            else return false;
        }
        return false;
    }
    /** A direct copy can keep the reason for the missing value. The original
     * comparison and its qualifier must still account for every affected row. */
    private static boolean reason(Expression result,Expression where,String v){
        if(result.kind!=Expression.Kind.NAME||!result.text.equals(v))return false;
        for(Expression x:where.parts)if(x.kind==Expression.Kind.CALL&&(x.text.equals("missing")||x.text.equals("mi"))
            &&x.parts.size()==1&&x.parts.get(0).kind==Expression.Kind.NAME&&x.parts.get(0).text.equals(v))return true;
        return false;
    }
    /** replace high = high[_n-1] can carry a wrong value outside the rows of a later repair. */
    private static boolean otherRow(Expression e,String target){
        if(e==null)return false;
        if(indexed(e,target))return !identity(e,target);
        for(Expression part:e.parts)if(otherRow(part,target))return true;
        return false;
    }
    /** The statement reads a variable by its name, by its first letters or through a wildcard. Its wrong value has been used by now. */
    private static void used(TreeMap<String,?> waits,String key,String target,boolean formula){
        // Any variable can stand between the two ends of d1-d3.
        if(RANGE.matcher(key).find()){waits.clear();return;}
        for(Matcher m=WORD.matcher(key);m.find()&&!waits.isEmpty();){
            String w=m.group();if(w.equals(target))continue;
            if(w.indexOf('*')>=0||w.indexOf('?')>=0){
                for(String x:Rx.split(w,"[*?]+"))if(!x.equals(target))waits.remove(x);
                // In a formula the star multiplies.
                if(w.length()>1&&!formula){Shape p=Shape.of(w);waits.keySet().removeIf(v->!v.equals(target)&&p.matches(v));}
                continue;
            }
            waits.remove(w);
            if(w.length()>2)for(String v=waits.higherKey(w);v!=null&&v.startsWith(w);v=waits.higherKey(v))if(!v.equals(target))waits.remove(v);
        }
    }
    /** Lines that select observations and leave the missing values of a variable in. */
    private final Map<String,Finding> stayed=new HashMap<>();
    private static final Pattern FULL_RANGE=Pattern.compile("(?i)\\sin\\s+(?:1|f)\\s*/\\s*(?:l|-1)(?=\\s+if\\b|\\s*$)");
    private static final Pattern STAYED=Pattern.compile("observations where (\\w+) is missing|missing values of (\\w+) or leave");
    private final TreeMap<String,List<Garbled>> garbled=new TreeMap<>();
    /** drop if x == . leaves the codes such as .a, so the warning stays. The message names that line. */
    private final Map<Finding,Integer> nearly=new IdentityHashMap<>();
    private static final Pattern PLAIN_DOT=Pattern.compile("[=!~]=\\s*\\.(?!\\w)");
    private int row;private boolean dot;
    private void nearly(Finding f){if(dot)nearly.putIfAbsent(f,row);}
    private final Set<Finding> repaired=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Checks check;
    Repairs(Checks check,Document doc,List<Finding> out){this.check=check;this.doc=doc;this.out=out;}
    /** replace high = 0 if missing(id). The earlier comparison can be about a value made from id. */
    static boolean resets(Guards.Assignment a){
        if(a==null||a.where()==null||a.ranged()||a.result()==null||a.result().kind!=Expression.Kind.NUMBER||Table.number(a.result())!=0)return false;
        Set<String> names=new HashSet<>();a.where().names(names);
        if(names.contains(a.target))return false;
        if(a.where().kind==Expression.Kind.NAME)return true;
        if(a.where().kind==Expression.Kind.COMPARE&&names.size()==1){
            String op=a.where().text;
            if(op.equals("==")||op.equals(">=")||op.equals("<="))return true;
        }
        for(String v:names)if(a.where().covers(v,true,true))return true;
        return false;
    }
    /** The next lines take the rows with a missing value out, or the flag itself is missing there now. */
    private void cleaned(String target,List<Expression> tests,boolean drop,Guards guards){
        Set<String> read=new HashSet<>();if(tests!=null)for(Expression e:tests)e.names(read);
        // A replacement can only take back what was wrong in its own variable.
        for(String t:tests==null&&!target.isEmpty()?List.of(target):new ArrayList<>(pending.keySet())){
            if(!pending.containsKey(t))continue;
            // drop if old: the flag itself decides here, and it takes the observations with an unknown age along.
            boolean used=false;for(String n:read)used|=t.startsWith(n);
            Set<Pending> all=new LinkedHashSet<>();for(List<Pending> l:pending.get(t).values())all.addAll(l);
            search:for(Pending p:all){
                if(p.done||!p.sides.isEmpty()||p.tested.isEmpty()||p.tested.contains(target)||!p.finding.code.equals("MISS"))continue;
                for(String v:p.tested)if(!check.mended(p.erases?".":t,v,!p.bar)||used&&(tests.size()!=1||!tests.get(0).covers(v,drop,!guards.codes(v).isEmpty()))){if(dot&&p.tested.size()==1&&!used&&check.mended(p.erases?".":t,v,false))nearly(p.finding);continue search;}
                p.done=true;repaired.add(p.finding);
            }
            if(tests==null)continue;
            boolean old=false;for(Pending p:all)old|=p.done||++p.looks>20;if(!old)continue;
            Map<String,List<Pending>> of=pending.get(t);for(List<Pending> l:of.values())l.removeIf(p->p.done||p.looks>20);
            of.values().removeIf(List::isEmpty);if(of.isEmpty())pending.remove(t);
        }
    }
    void finish(){
        // A partial qualifier may already leave this flag missing. Keep the
        // combined guard and selector advice until the source is repaired.
        linked.forEach((selector,source)->{if(!repaired.contains(source))repaired.add(selector);});
        if(!repaired.isEmpty())out.removeIf(repaired::contains);
        if(!nearly.isEmpty())out.replaceAll(f->{
            Integer n=nearly.get(f);if(n==null||f.detail.contains("codes such as .a"))return f;
            Finding g=new Finding(f.line,f.start,f.end,f.level,f.code,f.title,f.detail+" Line "+n+" finds only a plain missing value (.), not a code such as .a.",f.fix);
            var all=bare.remove(f);if(all!=null)bare.put(g,all);return g;
        });
        if(!bare.isEmpty())out.replaceAll(f->{
            var all=bare.get(f);if(all==null)return f;
            String title=f.title,policy="";
            StringBuilder more=new StringBuilder();
            for(Later x:all.values()){
                more.append(x.text());
                if(policy.isEmpty()&&x.selects&&!x.yes.isEmpty()){
                    if(f.title.startsWith("Check byte range")){
                        title="Check byte range. Widen and recompute before guarding or using "+x.written+"==1";
                        policy="After recomputing from the original inputs, use if "+x.written+"==1 for known positives if the guard leaves unknowns missing. "+
                            "Coding unknowns as zero includes them in the flag mean. ";
                    }else if(f.fix.contains(" if ")){
                        title="Also use "+x.written+"==1 for known positives";
                        policy="A guard leaves unknown flags missing. Use if "+x.written+"==1 to select known positives. "+
                            "Coding unknowns as zero instead includes them in the flag mean. ";
                        if(f.fix.contains(" & ")||f.fix.contains(" | "))
                            policy+="Keep any existing cohort and observation range restrictions. ";
                    }else if(f.title.equals("A missing value can pass this test")){
                        title="Check both inputs before using "+x.written+"==1";
                        policy="If the pair guard leaves unknown flags missing, use if "+x.written+"==1 for known positives. "+
                            "Coding unknowns as zero includes them in the flag mean. ";
                    }
                }
            }
            return new Finding(f.line,f.start,f.end,f.level,f.code,title,policy+f.detail+more,f.fix);
        });
        protectSyntax();
    }
    private static final Set<String> SYNTAX=Set.of("EQ","OPERATOR","OP","PAIR","ASSIGN");
    /** A guard which copies a malformed comparison still fails when pasted.
     * Use the parser's actual error spans, so quoted text, assignments and
     * independent conditions on the same line keep their ordinary edits. */
    private void protectSyntax(){
        TreeMap<Integer,Integer> errors=null;
        for(Finding f:out)if(f.level==Finding.Level.ERROR&&SYNTAX.contains(f.code)){
            if(errors==null)errors=new TreeMap<>();
            errors.merge(f.start,f.end,Math::max);
        }
        if(errors==null)return;
        // Retain the furthest end when syntax errors are nested.
        int end=0;
        for(var e:errors.entrySet()){end=Math.max(end,e.getValue());e.setValue(end);}
        for(int i=0;i<out.size();i++){
            Finding f=out.get(i);
            if(f.fix.isEmpty()||!f.code.equals("MISS")&&!f.code.equals("OVERWRITE"))continue;
            var prior=errors.lowerEntry(f.end);
            if(prior!=null&&prior.getValue()>f.start)
                out.set(i,new Finding(f.line,f.start,f.end,f.level,f.code,f.title,
                    "Correct the syntax in this expression first, then check it again. "+f.detail,""));
        }
    }
    /** The later lines that a missing dummy changes: "if lt" counts it as true, and "drop if !lt" keeps it. */
    private static final class Later {
        boolean selects;
        /** The name of the dummy, and how the later line writes it: `g' in a loop. */
        final String name,written;final TreeSet<Integer> yes=new TreeSet<>(),no=new TreeSet<>(),last=new TreeSet<>(),left=new TreeSet<>(),other=new TreeSet<>(),stops=new TreeSet<>(),adds=new TreeSet<>();
        Later(String name,String written){this.name=name;this.written=written;}
        String text(){
            return (adds.isEmpty()?"":lines(adds,"needs","need")+"| missing("+written+") as well, or the assert stops there.")+(stops.isEmpty()?"":lines(stops,"stops","stop")+"where "+name+" is missing.")
                +(yes.isEmpty()?"":lines(yes,"needs","need")+written+"==1, because a missing "+name+" counts as true there.")+(no.isEmpty()?"":lines(no,"needs","need")+written+"!=1, because a missing "+name+" stays in there.")
                +(left.isEmpty()?"":lines(left,"needs","need")+written+"!=1, because a missing "+name+" is left out there.")+(other.isEmpty()?"":lines(other,"needs","need")+written+"==0, because a missing "+name+" is not 1 either.")
                +(last.isEmpty()?"":" Line "+last.first()+" then reads a missing "+name+" where a group has one, because missing values sort last. egen with max("+name+") skips them.");
        }
        private static String lines(TreeSet<Integer> at,String one,String more){
            List<String> all=new ArrayList<>();for(int n:at)if(all.size()<4)all.add(""+n);
            if(all.size()==1)return " Line "+all.get(0)+" then "+one+" ";
            String last=at.size()>all.size()?"others":all.remove(all.size()-1);
            return " Lines "+String.join(", ",all)+" and "+last+" then "+more+" ";
        }
    }
    /** The suggestion leaves lt = tenure > 10 missing where tenure is. A later "if lt" counts that as true. */
    private final Map<String,Finding> dummies=new HashMap<>();
    private final Map<Finding,Map<String,Later>> bare=new IdentityHashMap<>();
    private final Map<Finding,Finding> linked=new IdentityHashMap<>();
    private Later later(String name,String written){return bare.computeIfAbsent(dummies.get(name),f->new TreeMap<>()).computeIfAbsent(name+" "+written,k->new Later(name,written));}
    /** The dummies that a name stands for: `g' in a loop over lt and ft is both. */
    private List<String> dummies(String v,Guards guards){
        if(dummies.containsKey(v))return List.of(v);
        if(!v.contains(Guards.EACH_NAME))return List.of();
        List<String> out=new ArrayList<>();for(String x:guards.stands(v))if(dummies.containsKey(x))out.add(x);
        return out;
    }
    /** The line before gave this variable a value where lt is true, and the message says so. */
    private String given="";private int givenAt;private List<Later> says=List.of();
    /** replace r = 1 if lt, and then replace r = . if lt == .: the second line takes back what the first one gave to the unknown ones. */
    private void takenBack(String cmd,Guards.Assignment a,Guards guards){
        if(a==null||!a.target.equals(given)){given="";return;}
        if(!cmd.equals("replace")||a.where()==null||a.ranged()||a.result()==null||a.result().kind!=Expression.Kind.MISSING)return;
        for(Later l:says){Set<String> of=dummies.containsKey(l.name)?names(dummies.get(l.name).detail):Set.of();if(a.where().covers(l.name,true,false)||!of.isEmpty()&&of.stream().allMatch(t->a.where().covers(t,true,!guards.codes(t).isEmpty()))){l.yes.remove(givenAt);l.other.remove(givenAt);}}
    }
    private static final Pattern NAMED=Pattern.compile("(?is)^\\s*\\w+\\s+((?!in\\b|if\\b)[\\w*?~\\s-]+)$");
    /** The dummies at the last preserve. A restore brings them back. */
    private Map<String,Finding> aside;
    /** bysort industry (lt): gen any = lt[_N] */
    private static final Pattern SORTED=Pattern.compile("(?i)^\\s*(?:(?:qui|cap|noi)\\w*\\s*:?\\s*)*bys?\\w*\\s[^:(]*\\(([^():]*)\\)");
    private void dummy(int pos,String key,String cmd,Guards.Note line,Guards.Assignment a,Guards guards,int from){
        Guards.Note note=guards.here(line);int row=doc.line(pos);
        if(cmd.equals("rename")){
            Matcher m=Guards.RENAME.matcher(note.text);if(m.matches()&&dummies.containsKey(m.group(1)))dummies.put(m.group(2),dummies.remove(m.group(1)));
            return;
        }
        if(a!=null&&note!=line)a=note.written();
        if(cmd.equals("clonevar"))a=new Guards.Note("generate"+note.text.substring(Math.min(8,note.text.length()))).written();
        // drop lt, and then ren married lt: another variable has the name now.
        if((cmd.equals("drop")||cmd.equals("keep"))&&!dummies.isEmpty()&&note.tests().isEmpty()){
            Matcher m=NAMED.matcher(note.text);
            if(m.matches()){
                boolean drop=cmd.equals("drop");List<String> l=Arrays.asList(Rx.split(m.group(1).strip(),"\\s+"));boolean plain=true;for(String w:l)plain&=Rx.matches(w,"\\w+");
                if(plain)dummies.keySet().removeIf(x->drop==l.contains(x));else if(drop)dummies.keySet().removeIf(x->{for(String w:l)if(w.equals(x)||w.endsWith("*")&&x.startsWith(w.substring(0,w.length()-1)))return true;return false;});
            }
        }
        if(cmd.equals("preserve")){aside=new HashMap<>(dummies);return;}
        if(cmd.equals("restore")&&aside!=null){
            if(!Rx.matches(note.text,"(?is).*\\bnot\\b.*")){dummies.clear();dummies.putAll(aside);}
            if(!ProgramUse.retains(note.text))aside=null;
            return;
        }
        takenBack(cmd,a,guards);List<Later> now=new ArrayList<>();
        for(Expression e:note.tests()){
            // summ wage if lt & !missing(tenure) leaves the unknown ones out.
            Set<String> also=new HashSet<>();e.names(also);
            for(String v:also)for(String x:dummies(v,guards)){
                Set<String> of=names(dummies.get(x).detail);
                boolean not=e.kind==Expression.Kind.NOT&&e.parts.get(0).kind==Expression.Kind.NAME||e.kind==Expression.Kind.COMPARE&&e.text.equals("==")&&e.parts.get(0).kind==Expression.Kind.NAME&&e.parts.get(1).text.equals("0");
                int still=check.still(x,of,cmd.equals("assert")||not?'f':'t');if(still==0)continue;
                if(still<0){
                    if(!Collections.disjoint(of,also))continue;
                    // assert !missing(high) if !missing(price) does not stop anywhere.
                    if(cmd.equals("assert")&&!of.isEmpty()&&note.tests().stream().anyMatch(o->o!=e&&of.stream().allMatch(t->o.covers(t,true,true))))continue;
                }
                Later l=new Later(x,guards.shown(v));
                if(cmd.equals("assert")){
                    // With rc0 it goes on whatever it finds.
                    if(Rx.matches(note.text,"(?is).*,\\s*(?:\\w+\\s+)*rc0\\b.*"))continue;
                    // assert inlist(lt, 0, 1) is false where lt is missing, and that stops the do-file.
                    if(Boolean.FALSE.equals(e.at(v,'.',0))&&Boolean.TRUE.equals(e.at(v,(char)0,0))&&Boolean.TRUE.equals(e.at(v,(char)0,1))&&!key.startsWith("cap"))
                        (e.kind==Expression.Kind.AND||e.kind==Expression.Kind.NOT||e.kind==Expression.Kind.COMPARE&&e.parts.stream().anyMatch(o->o.kind==Expression.Kind.MISSING)||note.text.contains("mi")&&Rx.matches(note.text,"(?s).*\\bmi(?:ssing)?\\(.*")?l.stops:l.adds).add(row);
                }
                else if(not){
                    if(cmd.equals("drop"))l.no.add(row);
                    // replace wage = . if !lt leaves out the rows that are not known.
                    else if(cmd.equals("replace")&&a!=null&&a.result()!=null&&a.result().kind==Expression.Kind.MISSING)l.left.add(row);
                }
                else truths(e,v,row,l,!cmd.equals("drop"),check);
                merge(l);
                if(!l.yes.isEmpty()&&SelectionChecks.selects(cmd,a)){
                    later(l.name,l.written).selects=true;
                    Finding source=dummies.get(x);
                    if(source.fix.contains(" if ")||source.fix.isEmpty())for(int i=from;i<out.size();i++){
                        Finding current=out.get(i);
                        if(current.code.equals("MISS")&&current.end-current.start==v.length()&&doc.text.startsWith(v,current.start)
                            &&(current.fix.equals(v+"==1")||current.fix.isEmpty()&&current.title.endsWith(" before using "+v+"==1")))
                            linked.put(current,source);
                    }
                }
                if(!l.yes.isEmpty()||!l.other.isEmpty())now.add(later(l.name,l.written));
                // The rows that are left hold no missing value any more, or the ones that are left do not matter.
                if(cmd.equals("keep")||cmd.equals("drop"))dummies.remove(x);
            }
        }
        if(a!=null&&!now.isEmpty()){given=a.target;givenAt=row;says=now;}
        // isid id lt stops where lt is missing.
        if(cmd.equals("isid")&&!Rx.matches(note.text,"(?is).*,.*\\bmisso.*")&&!key.startsWith("cap"))
            for(Matcher m=WORD.matcher(note.text);m.find();)for(String x:dummies(m.group(),guards))if(check.still(x,names(dummies.get(x).detail),'a')==1){Later l=new Later(x,guards.shown(m.group()));l.stops.add(row);merge(l);}
        // recode lt (. = 0) and mvencode lt, mv(0) fill the holes.
        if((cmd.equals("recode")||cmd.equals("mvencode"))&&!Rx.matches(note.text,"(?is).*,.*\\bg\\w*\\(.*"))
            for(Matcher m=WORD.matcher(note.text);m.find();)for(String x:dummies(m.group(),guards))dummies.remove(x);
        if(a!=null){
            Matcher sorted=note.text.indexOf("[_N]")<0?null:SORTED.matcher(key);
            if(sorted!=null&&sorted.find())for(String v:Rx.split(sorted.group(1).strip(),"\\s+"))
                if(dummies.containsKey(v)&&note.text.contains(v+"[_N]"))later(v,v).last.add(row);
            Expression value=a.result();Finding copy=null;
            if(value!=null&&value.kind!=Expression.Kind.NAME){
                Set<String> also=new HashSet<>();value.names(also);
                for(String v:also)for(String x:dummies(v,guards)){if(check.still(x,names(dummies.get(x).detail),'a')==0)continue;Later l=new Later(x,guards.shown(v));truths(value,v,row,l,true);choices(value,v,row,l);merge(l);}
            }
            // gen old = lt only copies it, and "if old" then counts the unknown ones too.
            else if(value!=null&&!cmd.equals("replace"))copy=dummies.get(value.text);
            // Another line gives it a value. After replace lt = 0 if married == 0 it can still be missing in the other rows.
            Finding f=dummies.get(a.target);
            if(f!=null){Set<String> of=new HashSet<>();if(a.where()!=null&&cmd.equals("replace"))a.where().names(of);if(of.isEmpty()||of.contains(a.target)||!Collections.disjoint(of,names(f.detail)))dummies.remove(a.target);}
            if(copy!=null)dummies.put(a.target,copy);
        }else if(FRESH.contains(cmd)&&!cmd.equals("merge")&&!cmd.startsWith("save"))dummies.clear();
    }
    private void merge(Later l){
        if(l.yes.isEmpty()&&l.no.isEmpty()&&l.left.isEmpty()&&l.other.isEmpty()&&l.stops.isEmpty()&&l.adds.isEmpty())return;
        Later all=later(l.name,l.written);all.yes.addAll(l.yes);all.no.addAll(l.no);all.left.addAll(l.left);all.other.addAll(l.other);all.stops.addAll(l.stops);all.adds.addAll(l.adds);
    }
    /** The name stands alone where the answer is yes or no: if lt, lt & old, lt != 0, but not !lt, which is false where lt is missing. */
    private static void truths(Expression e,String v,int row,Later l,boolean chosen){
        truths(e,v,row,l,chosen,null);
    }
    private static void truths(Expression e,String v,int row,Later l,boolean chosen,Checks check){
        if(check!=null){
            if(e.kind==Expression.Kind.OR&&e.covers(v,true,false))return;
            if(e.kind==Expression.Kind.AND){
                Set<String> known=e.holds(true,check.guards.own);
                if(known.contains(v)||known.contains("."+v)||SelectionChecks.needsMissing(e,v)||
                    SelectionChecks.excluded(check,v,known))return;
            }
        }
        if(e.kind==Expression.Kind.NAME){if(e.text.equals(v))l.yes.add(row);}
        else if(e.kind==Expression.Kind.COMPARE){
            // Without "drop", the rows with lt != 1 are the ones that count.
            if(e.text.equals("!=")&&e.parts.get(0).kind==Expression.Kind.NAME&&e.parts.get(0).text.equals(v)){String x=e.parts.get(1).text;if(x.equals("0"))l.yes.add(row);else if(x.equals("1")&&chosen)l.other.add(row);}
        }
        else if(e.kind==Expression.Kind.NOT){if(e.parts.get(0).kind!=Expression.Kind.NAME)truths(e.parts.get(0),v,row,l,chosen);}
        else if(e.kind==Expression.Kind.AND||e.kind==Expression.Kind.OR)for(Expression x:e.parts)truths(x,v,row,l,chosen,check);
    }
    /** cond(lt, wage, 0) gives wage where lt is missing. */
    private static void choices(Expression e,String v,int row,Later l){
        if(e.kind==Expression.Kind.CALL&&e.text.equals("cond")&&e.parts.size()==3)truths(e.parts.get(0),v,row,l,true);
        for(Expression x:e.parts)choices(x,v,row,l);
    }

    static Set<String> names(String detail){
        Matcher m=NAMES.matcher(detail);
        return m.find()?new HashSet<>(Arrays.asList(Rx.split((m.group(1)!=null?m.group(1):m.group(2)),", "))):Set.of();
    }
    // A local can change on the very next line. Only cross a simple label of
    // this variable, inspecting even its quoted text for macro side effects.
    private static final Pattern LOCAL_LABEL=Pattern.compile("(?:lab|label)\\s+(?:var(?:iable)?\\s+(\\S+)\\s+\"([^\"]*)\"|val(?:ues)?\\s+(\\S+)\\s+\\w+)\\s*");
    private static boolean localLabel(String s,String target,String ref){
        Matcher m=LOCAL_LABEL.matcher(s);
        if(!m.matches())return false;
        if(m.group(3)!=null)return target.equals(m.group(3));
        String text=m.group(2).replace(ref,"");
        return target.equals(m.group(1))&&text.indexOf('`')<0&&text.indexOf('$')<0;
    }
    /** The repair has to reach extended missings too. Equality to . falls short. */
    private static boolean allLocalMissings(Expression e,String ref){
        if(e.kind==Expression.Kind.CALL&&(e.text.equals("missing")||e.text.equals("mi"))&&e.parts.size()==1
            ||e.kind==Expression.Kind.COMPARE&&e.text.equals(">=")&&e.parts.get(1).kind==Expression.Kind.MISSING&&e.parts.get(1).text.equals(".")){
            Expression x=e.parts.get(0);
            return x.kind==Expression.Kind.UNKNOWN&&x.text.equals(ref);
        }
        return false;
    }
    /** A plain selection flag or its equality to 0 or 1. No calls or other locals. */
    private static String selection(Guards.Assignment a,Expression e){
        String t=a.value.substring(a.at()+e.from,a.at()+e.to);
        return Rx.matches(t,"[A-Za-z]\\w*(?:\\s*==\\s*[01])?")?Rx.replaceAll(t,"\\s+",""):null;
    }
    private boolean localRepair(Guards.Assignment made){
        Expression test=made.result();
        if(test==null||test.kind!=Expression.Kind.COMPARE||!test.text.startsWith(">")||test.parts.get(1).kind!=Expression.Kind.NUMBER
            ||test.parts.get(1).text.indexOf('(')>=0||test.parts.get(0).kind!=Expression.Kind.UNKNOWN)return false;
        String ref=test.parts.get(0).text;
        if(!Rx.matches(ref,"`[A-Za-z_]\\w*'")||!Rx.matches(made.target.replace(ref,"v"),"[A-Za-z_]\\w*")
            ||!made.sign.equals("=")||made.ranged()||check.items().get(check.at()).syntax().skip!=0
            ||check.unknown("local column "+ref)!=Range.NEVER)return false;
        if(!made.some()&&!made.value.substring(test.shut).isBlank())return false;
        String rows=null;
        if(made.some()){
            if(made.where()==null||(rows=selection(made,made.where()))==null
                ||!made.value.substring(made.at()+made.where().shut).isBlank())return false;
            // The new name could change what an abbreviation selects.
            String field=rows.split("==")[0],prefix=made.target.split("`",-1)[0];
            if(field.startsWith(prefix)||prefix.startsWith(field))return false;
        }
        for(int i=check.at()+1;i<check.items().size()&&i<=check.at()+4;i++){
            Checks.Item item=check.items().get(i);
            if(item.foreign||item.key.length()>512)return false;
            Checks.Parsed p=item.syntax();
            if(p.skip!=0||p.braces)return false;
            if(p.name.startsWith("lab")&&localLabel(Silent.code(doc,item.pos,item.key),made.target,ref))continue;
            if(!p.command.equals("replace"))return false;
            Guards.Assignment a=p.note.written();
            if(a==null||!a.target.equals(made.target)||!a.type.isEmpty()||a.ranged()
                ||!p.body.substring(a.start+a.target.length(),a.from).strip().equals("=")
                ||a.result()==null||a.result().kind!=Expression.Kind.MISSING||!a.result().text.equals("."))return false;
            Expression where=a.where();
            if(where==null||!a.value.substring(a.at()+where.shut).isBlank())return false;
            if(allLocalMissings(where,ref))return true;
            if(rows==null||where.kind!=Expression.Kind.AND||where.parts.size()!=2)return false;
            for(int j=0;j<2;j++)if(allLocalMissings(where.parts.get(j),ref)
                &&rows.equals(selection(a,where.parts.get(1-j))))return true;
            return false;
        }
        return false;
    }

    /** A skipped command may have changed any earlier value. Check the
     * unresolved inputs after ordinary diagnostics and cache replay. */
    private void afterLimit(int pos,Guards.Note note){
        Checks.Item item=check.items().get(check.at());
        if(item.inProgram)return;
        Checks.Parsed p=item.syntax();
        if(p.repeat!=null||!p.head.isEmpty()||p.macro||p.braces)return;
        Guards.Assignment a=note.assign();
        String fields=CommandChecks.skippedInputs(check,a);
        if(fields.isEmpty())return;
        Expression value=a.result();
        check.note(pos+a.from+value.open,pos+a.from+value.shut,"OVERWRITE","Check "+fields+" after a skipped command",
            "If a selected row has a missing value in "+fields+", this update could overwrite an earlier value in "+a.target+
            " with missing. To preserve it, require measured inputs on every qualifying branch.","");
    }
    /** Called after each statement. Its own findings start at the given index. The key includes prefixes such as bysort. */
    void visit(int pos,String key,String s,String cmd,Guards.Note note,Guards guards,int from){
        if(from==out.size()&&cmd.equals("replace")&&check.hasSkippedCommand()){
            afterLimit(pos,note);
            from=out.size();
        }
        if(from==out.size()&&pending.isEmpty()&&garbled.isEmpty()&&stayed.isEmpty()&&dummies.isEmpty()&&aside==null)return;
        boolean selects=cmd.equals("drop")||cmd.equals("keep");
        dot=PLAIN_DOT.matcher(key).find();if(dot)row=doc.line(pos);
        // drop if missing(x) in 1/2 leaves the other rows untouched. A keep removes them.
        if(!stayed.isEmpty()&&!(cmd.equals("drop")&&note.tests().size()==1&&Guards.IN.matcher(s).find()&&!FULL_RANGE.matcher(s).find())){
            // The next line can drop the missing values itself.
            if(selects&&note.tests().size()==1){
                Expression test=note.tests().get(0);Set<String> names=new LinkedHashSet<>();test.names(names);
                for(String v:names)if(stayed.containsKey(v)&&(test.covers(v,cmd.equals("drop"),!guards.codes(v).isEmpty())&&(test.covers(v,cmd.equals("drop"),true)||check.uncoded(v))||test.decides(v,cmd.equals("drop"),guards.facts)))repaired.add(stayed.remove(v));
                else if(stayed.containsKey(v)&&test.covers(v,cmd.equals("drop"),false))nearly(stayed.get(v));
            }
            else if(!TALK.contains(cmd)&&!LOOKS.contains(cmd))stayed.clear();
        }
        if(selects&&!key.startsWith("cap"))for(int i=from;i<out.size();i++){
            Matcher m=STAYED.matcher(out.get(i).detail);
            if(out.get(i).code.equals("MISS")&&m.find()&&(m.group(1)!=null||cmd.equals("keep")))stayed.put(m.group(1)!=null?m.group(1):m.group(2),out.get(i));
        }
        boolean replace=cmd.equals("replace"),brace=s.startsWith("}")||s.endsWith("{");
        var a=replace||cmd.equals("generate")?note.written():null;
        if(!dummies.isEmpty()||aside!=null)dummy(pos,key,cmd,note,a,guards,from);
        boolean unread=a==null&&(s.indexOf('`')>=0||s.indexOf('$')>=0);
        if(replace&&a!=null&&pending.containsKey(a.target)&&s.indexOf('[')>=0
            &&(otherRow(a.result(),a.target)||otherRow(a.where(),a.target)))pending.remove(a.target);
        if(!pending.isEmpty()&&!key.startsWith("cap")&&(selects||replace&&a!=null&&(Pending.empties(a.result())||resets(a))||cmd.equals("foreach"))&&(!selects||!note.tests().isEmpty()))cleaned(a==null?"":a.target,selects?note.tests():null,cmd.equals("drop"),guards);
        if(!pending.isEmpty()){
            // The first row before a sort may be the last one afterwards.
            if(selects&&(!note.tests().isEmpty()||Guards.IN.matcher(s).find())){
                changed.replace("_n",pos);changed.replace("_N",pos);
            }else if(cmd.equals("sort")||cmd.equals("gsort"))changed.replace("_n",pos);
            // drop if age < 18 only takes observations out. What the flag says of the others stays as it is.
            if(brace||unread||!replace&&!HARMLESS.contains(cmd)&&!(selects&&!note.tests().isEmpty())&&!shown(s,cmd,selects))settle();
            else{
                Expression where=a==null?null:a.where();String target=a==null?"":a.target;
                // replace high = high if missing(x) reaches the right rows but changes nothing.
                boolean same=replace&&a!=null&&identity(a.result(),target);
                var own=replace&&!same&&where!=null&&!a.ranged()?pending.get(target):null;
                if(own!=null&&neutral(a.result(),target))own=null;
                if(own!=null){
                    // Only a line that tests the same variable can mend it.
                    Set<String> tested=new HashSet<>();where.names(tested);Set<Pending> asked=new LinkedHashSet<>();
                    for(String v:tested){
                        asked.addAll(own.getOrDefault(SIDES+v,List.of()));
                        // One look at the condition is enough for all lines that wait for this variable.
                        List<Pending> all=own.get(v);if(all==null)continue;
                        boolean codes=bars(all)?!guards.codes(v).isEmpty():coded(target,v,guards);
                        if(where.covers(v,true,codes)&&!check.zero(target,v)){asked.addAll(all);all.clear();}
                        else if(codes&&where.covers(v,true,false)){for(Pending p:all)if(!p.done&&p.tested.size()==1)nearly(p.finding);}
                        // The other half of the condition may only repeat what the first line says.
                        else if(where.kind==Expression.Kind.AND&&a.result()!=null){
                            boolean copy=reason(a.result(),where,v);
                            if(a.result().kind!=Expression.Kind.MISSING&&!copy)continue;
                            for(Pending p:all)if(!p.done&&p.tested.size()==1&&stable(p)
                                &&(!copy||p.made.result().kind==Expression.Kind.COMPARE&&p.made.result().parts.stream().anyMatch(x->x.kind==Expression.Kind.NAME&&x.text.equals(v)))
                                &&Expression.mends(p.made.result(),p.made.where(),v,where,codes||copy)){p.done=true;repaired.add(p.finding);}
                        }
                    }
                    for(Pending p:asked)if(!p.done&&mends(p,a,where,guards)){p.done=true;repaired.add(p.finding);}
                }
                if(!TALK.contains(cmd))used(pending,key,target,a!=null);
                // The tested variable is no longer what it was.
                if(replace&&!same&&!target.isEmpty())changed.replace(target,pos);
                Set<String> after=same?null:testers.remove(target);if(after!=null)for(String v:after)if(!v.equals(target))pending.remove(v);
                if(cmd.equals("rename")||selects&&note.tests().isEmpty())for(Matcher m=WORD.matcher(s);m.find();){changed.replace(m.group(),pos);Set<String> of=testers.remove(m.group());if(of!=null)pending.keySet().removeAll(of);}
                if(cmd.equals("destring"))for(var e:testers.entrySet())if(Logic.includes(s,e.getKey()))pending.keySet().removeAll(e.getValue());
            }
        }
        if(!garbled.isEmpty()){
            if(brace||unread||FRESH.contains(cmd))garbled.clear();
            else{
                String target=replace&&a!=null?a.target:"";
                if(!TALK.contains(cmd))used(garbled,key,a==null?"":a.target,a!=null);
                if(garbled.containsKey(target))rewritten(pos,a);
            }
        }
        if(a==null)return;
        Text text=null;
        for(int i=from;i<out.size();i++){
            Finding f=out.get(i);
            if(f.code.equals("MISS")||f.code.equals("OVERWRITE")){
                Set<String> names=note.named(f.detail);
                Finding scoped=DecisionAdvice.revise(check,doc,pos,a,f,names,replace);
                if(scoped!=f){out.set(i,scoped);f=scoped;}
                // Evaluate after cache replay so changing the next line can restore this warning.
                if(!replace&&f.code.equals("MISS")&&s.indexOf('`')>=0&&localRepair(a)){repaired.add(f);continue;}
                // After "replace hours = 80 if hours > 80" no hours are missing any more, so a later test for that finds none.
                // The suggestion, or the line that the message adds, leaves the new variable missing in some rows.
                if(f.fix.contains("missing(")&&(f.fix.startsWith("cond(missing(")||f.fix.startsWith("cond(!(")||f.fix.contains(" if "))||f.detail.contains(" Then add replace ")||f.detail.contains(" To leave the result missing there, ")
                    ||!replace&&a.result()!=null&&(f.title.startsWith("Check byte range")&&a.result().logical()
                        ||f.title.equals("A missing value can pass this test")&&a.result().kind==Expression.Kind.COMPARE)){
                    if(check.binary(a.target))dummies.put(a.target,f);else dummies.remove(a.target);
                }
                if(!names.isEmpty()&&!names.contains(a.target)){Pending p=new Pending(f,a.target,names,Map.of());p.bar=s.indexOf('|')>=0;p.erases=Pending.erases(a.result());if(!replace)p.made=a;wait(p);}
            }else if(f.code.equals("WEIGHT0")){
                Matcher m=WEIGHT.matcher(f.detail),x=Logic.COMPLEMENT.matcher(s);
                if(m.find()&&x.find())wait(new Pending(f,a.target,new HashSet<>(List.of(m.group(1),x.group(1),x.group(4))),ends(m.group(1),m.group(2),x.group(1),x.group(4))));
            }else if(f.code.equals("ENCODING")&&replace){
                if(text==null)text=read(pos,a);
                int open=doc.text.lastIndexOf('"',f.start-1);String bad=open<0?null:Conditions.literal(doc,open);
                if(bad!=null&&text.clear&&text.value!=null)garbled.computeIfAbsent(a.target,k->new ArrayList<>()).add(new Garbled(f,bad,text));
            }
        }
    }

    private static final Pattern MONTH=Pattern.compile("(?i)month(?!s)");
    /** The weights at which one side stands alone. The month of a year runs from 1 to 12, so it is never zero. */
    private static Map<String,String> ends(String weight,String total,String first,String second){
        Map<String,String> out=new HashMap<>();
        if(!total.equals("12")||!MONTH.matcher(weight).find())out.put(weight+"=0",second);
        out.put(weight+"="+total,first);return out;
    }
    private boolean coded(String flag,String v,Guards guards){return !guards.codes(v).isEmpty()||check.past(flag,v);}
    private static boolean bars(List<Pending> l){for(Pending p:l)if(!p.bar)return false;return true;}
    private boolean mends(Pending p,Guards.Assignment a,Expression where,Guards guards){
        if(p.sides.isEmpty()){
            // Two variables can take two lines.
            p.open.removeIf(v->where.covers(v,true,p.bar?!guards.codes(v).isEmpty():coded(a.target,v,guards)));
            if(p.open.size()==1&&where.covers(p.open.iterator().next(),true,false))nearly(p.finding);
            return p.open.isEmpty();
        }
        // y = a*w/12 + b*(12-w)/12 is missing at w = 12 when b is. "replace y = a if y == . & w == 12" fills it.
        // At w = 0 the same happens when a is missing, so that end needs a line of its own.
        if(where.kind!=Expression.Kind.AND||where.parts.size()!=2||a.result()==null||a.result().kind!=Expression.Kind.NAME)return false;
        boolean gap=false;String end="";
        for(Expression x:where.parts){
            gap|=x.covers(p.target,true,!guards.codes(p.target).isEmpty());
            if(x.kind==Expression.Kind.COMPARE&&x.text.equals("==")&&x.parts.get(0).kind==Expression.Kind.NAME){
                String at=x.parts.get(0).text+"="+x.parts.get(1).text;if(a.result().text.equals(p.sides.get(at)))end=at;
            }
        }
        if(gap&&!end.isEmpty())p.filled.add(end);
        return p.filled.size()==p.sides.size();
    }
    private Text read(int pos,Guards.Assignment a){
        Text t=new Text();t.target=a.target;int from=pos+a.from;
        if(a.result()!=null&&a.result().kind==Expression.Kind.TEXT)t.value=Conditions.literal(doc,from);
        if(a.where()==null||a.ranged()){t.clear=false;return t;}
        parts(from+a.at(),a.where(),t);return t;
    }
    private void parts(int base,Expression e,Text t){
        if(e.kind==Expression.Kind.AND){for(Expression x:e.parts)parts(base,x,t);return;}
        Expression x=e;
        if(x.kind==Expression.Kind.COMPARE&&x.parts.get(0).kind==Expression.Kind.CALL&&(x.text.equals(">")||x.text.equals("!="))&&x.parts.get(1).text.equals("0"))x=x.parts.get(0);
        if(x.kind==Expression.Kind.CALL&&x.text.equals("strpos")&&x.parts.size()==2&&x.parts.get(0).text.equals(t.target)&&x.parts.get(1).kind==Expression.Kind.TEXT){
            String s=Conditions.literal(doc,base+x.parts.get(1).from);
            if(s==null||s.length()<2)t.clear=false;else t.fragments.add(s);
        }else if(x.kind==Expression.Kind.COMPARE&&x.text.equals("==")&&x.parts.get(0).kind==Expression.Kind.NAME&&x.parts.get(1).kind==Expression.Kind.TEXT){
            String s=Conditions.literal(doc,base+x.parts.get(1).from);
            if(s==null)t.clear=false;else t.equal.put(x.parts.get(0).text,s);
        }else t.clear=false;
    }
    /** replace x = "Munchen" if strpos(x, "nchen") > 0 & place == "somewhere" reaches the damaged spelling as well. */
    private void rewritten(int pos,Guards.Assignment a){
        Text fix=read(pos,a);
        if(!fix.clear||fix.value==null||fix.fragments.isEmpty()||Logic.CORRUPT.matcher(fix.value).find())return;
        List<Garbled> list=garbled.get(a.target);
        list.removeIf(g->{
            Text old=g.text;String tested=old.equal.get(old.target);boolean assigned=g.bad.equals(old.value);
            String reached=assigned?old.value:tested;
            if(reached==null||!assigned&&!fix.value.equals(old.value))return false;
            for(String f:fix.fragments)if(!reached.contains(f))return false;
            for(var e:fix.equal.entrySet()){String was=old.equal.get(e.getKey());if(was==null||!same(was,e.getValue()))return false;}
            repaired.add(g.finding);return true;
        });
        if(list.isEmpty())garbled.remove(a.target);
    }
    /** The same text, apart from letters that were damaged. */
    static boolean same(String damaged,String clean){
        if(damaged.equals(clean))return true;
        // All places in the clean text that the part read so far can lead to. In place of a damaged stretch there can be up to three letters.
        BitSet at=new BitSet();at.set(0);boolean gap=false;
        for(int i=0;i<damaged.length()&&!at.isEmpty();){
            BitSet next=new BitSet();int from=i;
            while(i<damaged.length()&&damaged.charAt(i)>127)i++;
            if(i>from){gap=true;for(int k=at.nextSetBit(0);k>=0;k=at.nextSetBit(k+1))next.set(k,Math.min(clean.length(),k+3)+1);}
            else{
                while(i<damaged.length()&&damaged.charAt(i)<128)i++;
                String plain=damaged.substring(from,i);
                for(int k=at.nextSetBit(0);k>=0;k=at.nextSetBit(k+1))if(clean.startsWith(plain,k))next.set(k+plain.length());
            }
            at=next;
        }
        return gap&&at.get(clean.length());
    }
}
