package doai;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;
import static doai.LocalFlow.V;

/**
 * Project checks use the same masked statements as the editor. Gather concrete
 * definitions per input block, then join compatible producers and consumers.
 * Matches are review prompts. No globals, do-files or expressions are executed.
 */
final class Project {
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    private static final Pattern LITERAL=Pattern.compile("^"+V+"$");
    private static final Pattern VALUE=Pattern.compile("^(?:-?[0-9]{1,12}|\\.[a-z]?)$");
    private static final Pattern ONE=Pattern.compile("^\\(*\\s*("+V+")\\s*==\\s*(-?[0-9]{1,12})\\s*\\)*$");
    private static final Pattern INLIST=rx("^inlist\\(\\s*("+V+")\\s*,\\s*([-0-9,\\s]++)\\)\\s*(?:==\\s*1)?$");
    private static final Pattern POS=Pattern.compile("^\\s*\\(*\\s*("+V+")\\s*>\\s*0(?:\\.0+)?(?=\\s*(?:[)&]|$))");
    private static final Pattern WEIGHT=rx("\\[\\s*(?:(?:p|a|i|f)(?:w(?:eight)?)?)\\s*=\\s*([^\\]]{1,140})\\]");
    private static final Pattern MEDIAN=rx("\\(\\s*(?:p50|med(?:ian)?)\\s*\\)");
    private static final Pattern BY=rx("\\bby\\s*\\(([^)]{1,260})\\)");
    private static final Pattern SUM=rx("\\(\\s*(?:rawsum|sum|count)\\s*\\)\\s*([^\\[(,]+)");
    private static final Pattern TALLY=rx("^\\w+\\s+(?:(?:byte|float|double|long|int)\\s+)?("+V+")(?:`\\w+')?\\s*=\\s*1\\s+if\\s+(.+)$");
    private static final Pattern TEST_COUNT=rx("^replace\\s+([^\\s=]+)\\s*=\\s*\\.[a-z]?\\s+if\\s+("+V+")(?:`\\w+')?\\s*<=?\\s*\\d");
    private static final Pattern LOCAL=rx("^loc\\w*\\s+("+V+")\\s+(?:=\\s*)?(.+?)\\s*$");
    private static final Pattern MACRO=Pattern.compile("^`("+V+")'$");
    private static final Pattern REPLACE_MISSING=rx("(?<![\\w.$`])("+V+")\\s*==\\s*\\.(?![\\w.])|\\b(?:mi|missing)\\(\\s*("+V+")\\s*\\)");
    private static final Pattern LABEL=rx("^lab(?:el)?\\s+var(?:iable)?\\s+("+V+")\\s+~");
    private static final Pattern INPUT=rx("^(?:u(?:se?)?|sysuse|webuse|do|include|ru(?:n)?|import\\s++(?:delim\\w*|excel|sas|spss|fda))\\s+(?:using\\s+)?([^,\\s]+)");
    private static final Pattern USING=rx("(?<!\\S)using\\s++([^,\\s]++)");
    private static final Pattern DROP=rx("^drop\\s+("+V+")\\s*$");
    private static final Pattern BAD_SIGNAL=rx("(?<![\\w.])(?:if|in)\\b");
    private static final Pattern ALTERNATIVES=Pattern.compile("(?<![\\w.`$])("+V+")\\s*==\\s*(-\\d{1,9}|\\.[a-z])\\s*\\|\\s*\\1\\s*==\\s*(-\\d{1,9}|\\.[a-z])(?![\\w.])");
    private static final int MAX_FACTS=65000,MAX_ALERTS=3500,MAX_MATCHES=450000;
    final Codebook book;
    private int serial,facts,comparisons;
    private boolean budget(){
        if(++comparisons<=MAX_MATCHES)return true;
        limited=true;return false;
    }
    private boolean limited;
    private final Map<String,String> labels=new HashMap<>();
    private final Map<String,Map<String,Integer>> calls=new LinkedHashMap<>();
    private final Map<String,List<Cleanup>> erased=new LinkedHashMap<>();
    private final List<SpecialUse> consumers=new ArrayList<>();
    private final Map<String,Alert> issues=new LinkedHashMap<>();
    private final Map<At,Alert> siblings=new LinkedHashMap<>();
    private final Map<String,List<Rate>> rates=new HashMap<>();
    private final Map<String,List<Alias>> aliases=new HashMap<>();
    private final List<Blend> blends=new ArrayList<>();
    private final ProjectData data;
    private final ProjectImports imports=new ProjectImports();
    private final Map<String,List<Binary>> binaries=new HashMap<>();
    private final List<Flag> pendingZeros=new ArrayList<>();
    private final List<Multiply> amounts=new ArrayList<>();
    Project(Codebook book){this.book=book;data=new ProjectData(this);}
    static final class At {
        final String file;
        final int line,column,block;
        At(String file,int line,int column,int block){this.file=file;this.line=line;this.column=column;this.block=block;}
        String ref(){return file+" line "+line;}
    }
    private static final class Alert {
        final At at;final String rule,title,why;
        Alert(At a,String r,String title,String why){at=a;rule=r;this.title=title;this.why=why;}
    }
    void warn(At ref,String rule,String title,String why){
        if(issues.size()>=MAX_ALERTS){limited=true;return;}
        String key=ref.file+'\n'+ref.line+"/"+ref.column+"/"+rule;
        issues.putIfAbsent(key,new Alert(ref,rule,title,why));
    }
    /** The ordered analysis owns a missing-initialized map, including any
     * subsequent fills in another do-file. Do not report its earlier snapshot. */
    void sequential(At branch){siblings.remove(branch);}
    private static <T> void save(Map<String,List<T>> index,String key,T value){
        index.computeIfAbsent(key,k->new ArrayList<>()).add(value);
    }
    static String leaf(String path){
        String x=path.replace('\\','/');
        return x.substring(x.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
    }
    private static String shortLabel(String text){
        String s=Codebook.label(text);return s.length()>80?s.substring(0,77)+"...":s;
    }
    private String display(String x){String label=labels.get(x);return label==null?x:x+" (“"+label+"”)";}
    private boolean before(At a,At b){
        if(a.file.equals(b.file))return a.block==b.block&&a.line<=b.line;
        boolean first=false,second=false;
        String x=leaf(a.file),y=leaf(b.file);
        if(x.equals(y))return false;
        for(Map<String,Integer> steps:calls.values()){
            if(!budget())return false;
            int i=steps.getOrDefault(x,-1),j=steps.getOrDefault(y,-1);
            if(i>=0&&j>=0)return i<j;
            if(i>=0)first=true;
            if(j>=0)second=true;
        }
        // With no shared driver only consider a structural match across candidate files.
        return !(first&&second);
    }
    private static final class Cleanup {
        final At at,conversion;
        final Set<String> exempt;
        Cleanup(At at,At conversion,Set<String> exempt){this.at=at;this.conversion=conversion;this.exempt=exempt;}
    }
    private static final class SpecialUse {
        final At at;final String variable,code,value;
        SpecialUse(At at,String v,String code,String value){this.at=at;variable=v;this.code=code;this.value=value;}
    }
    private static final class Rate {
        final At at;final String result,numerator,base;final boolean percent;
        At until;
        boolean activeAt(At use){
            if(until==null)return true;
            return use.file.equals(at.file)&&(use.line<until.line||use.line==until.line&&use.column<until.column);
        }
        Rate(At at,String result,Product p){this.at=at;this.result=result;percent=p.scaled(100);numerator=p.top.get(0);base=p.bottom.get(0);}
    }
    private static final class Blend {
        final At at;final String result;final List<Product> terms;
        Blend(At a,String name,List<Product> terms){at=a;result=name;this.terms=terms;}
    }
    private static final class Alias {
        final At at;final Codebook.Variable original,target;
        Alias(At a,Codebook.Variable original,Codebook.Variable target){at=a;this.original=original;this.target=target;}
    }
    private static final class Binary {
        final At at;final String target,field;final Map<String,String> codes=new LinkedHashMap<>();
        Binary(At a,String t,String f){at=a;target=t;field=f;}
    }
    private static final class Flag {
        final At at;final String target,set,base;final Rate rate;
        final Codebook.Variable source;
        Flag(At a,String target,String set,String base,Rate r,Codebook.Variable source){
            at=a;this.target=target;this.set=set;this.base=base;rate=r;this.source=source;
        }
    }
    private static final class Multiply {
        final At at;final String target,a,b;
        final Codebook.Variable left,right;String altA,altB;
        Multiply(At a,String t,Product p,Codebook.Variable x,Codebook.Variable y){
            at=a;target=t;this.a=altA=p.top.get(0);b=altB=p.top.get(1);left=x;right=y;
        }
    }
    private static final class Group {
        final At at;final String field,target;
        final Map<String,At> seen=new LinkedHashMap<>();
        final Map<String,String> values=new HashMap<>();
        final Map<String,At> repeated=new LinkedHashMap<>();
        Group(At a,String field,String target){at=a;this.field=field;this.target=target;}
    }
    private static final class Test {
        final At at;final String field,code;
        Test(At at,String field,String code){this.at=at;this.field=field;this.code=code;}
    }
    private static final class Collapse {
        final At at;final String weight,by,targets;final Set<String> counts=new LinkedHashSet<>();
        Collapse(At a,String w,String group,String names){at=a;weight=w;by=group;targets=names;}
        boolean includes(String name){
            return name.indexOf('`')>=0||name.indexOf('$')>=0||targets.indexOf('$')>=0||
                targets.indexOf('`')>=0||targets.indexOf('*')>=0||Logic.includes(targets,name);
        }
    }
    private static final class Tally {
        final At at;final String condition;int gate;String target="";
        Tally(At a,String s){at=a;condition=s;}
    }
    final class Reader {
        final String file;
        final Document doc;
        int block;
        String input="";
        final Map<String,Codebook.Variable> renamed=new HashMap<>();
        final Map<String,Set<String>> converted=new LinkedHashMap<>();
        final Map<String,At> conversions=new HashMap<>();
        final Set<String> untracked=new HashSet<>();
        final Map<String,String> locals=new HashMap<>(),direct=new HashMap<>();
        final Map<String,Rate> currentRates=new HashMap<>();
        final Map<String,Tally> counts=new LinkedHashMap<>();
        final List<Collapse> collapses=new ArrayList<>();
        final Map<String,Group> groups=new LinkedHashMap<>();
        final Map<String,Binary> recodes=new LinkedHashMap<>();
        final Map<String,Set<String>> any=new HashMap<>();
        final Map<String,List<Test>> all=new LinkedHashMap<>();
        final Map<String,String> initial=new HashMap<>();
        final Map<String,Flag> flags=new LinkedHashMap<>();
        final Map<String,Multiply> products=new LinkedHashMap<>();
        /** Calls kept while several files are checked at once. They need the facts of the files before this one. */
        private List<Runnable> kept;
        Reader(String file,Document doc,boolean keep){
            this.file=file;this.doc=doc;if(keep)kept=new ArrayList<>();else block=++serial;
        }
        private boolean keep(Runnable call){if(kept==null)return false;kept.add(call);return true;}
        /** Make the kept calls. Do this in folder order on one thread, as if the files had been read one by one. */
        void release(){
            if(kept==null)return;
            List<Runnable> calls=kept;kept=null;block=++serial;
            for(Runnable call:calls)call.run();
        }
        At loc(int pos){
            int n=doc.line(pos);return new At(file,n,pos-doc.lineStart(n)+1,block);
        }
        void special(int pos,String[] fields,String code,String value){
            if(keep(()->special(pos,fields,code,value)))return;
            if(facts>=MAX_FACTS||fields.length>1000){limited=true;return;}
            String key=code+" "+value;
            conversions.putIfAbsent(key,loc(pos));
            Collections.addAll(converted.computeIfAbsent(key,k->new HashSet<>()),fields);
            facts+=fields.length;
        }
        void cleanup(int pos,Set<String> codes){
            if(keep(()->cleanup(pos,codes)))return;
            for(var e:converted.entrySet()){
                if(facts>=MAX_FACTS){limited=true;return;}
                String key=e.getKey(),code=key.substring(0,key.indexOf(' '));
                if(codes.contains(code))continue;
                save(erased,key,new Cleanup(loc(pos),conversions.get(key),Set.copyOf(e.getValue())));
                facts+=e.getValue().size();
            }
        }
        void specialUse(int pos,String s){
            if(s.indexOf('|')<0||s.indexOf('-')<0||s.indexOf('.')<0)return;
            Matcher m=ALTERNATIVES.matcher(s);
            while(m.find()&&facts<MAX_FACTS){
                String a=m.group(2),b=m.group(3);
                if(a.startsWith("-")==b.startsWith("-"))continue;
                consumers.add(new SpecialUse(loc(pos+m.start(1)),m.group(1),a.startsWith("-")?a:b,a.startsWith(".")?a:b));facts++;
            }
        }
        Codebook.Variable definition(String name){
            if(untracked.contains(name))return null;
            Codebook.Variable v=renamed.get(name);return v!=null?v:book.get(name,input);
        }
        Codebook.Variable percentage(String name){
            if(untracked.contains(name))return null;
            Codebook.Variable v=renamed.get(name);
            if(v!=null)return v.percentage()?v:null;
            return book.percent(name,input);
        }
        void boundary(){
            if(keep(this::boundary))return;
            for(Group g:groups.values())mapping(g,definition(g.field));
            for(Binary b:recodes.values())if(b.codes.size()==2&&new HashSet<>(b.codes.values()).size()==2)
                save(binaries,b.field,b);
            for(var e:all.entrySet()){
                List<Test> filter=e.getValue();
                Set<String> fields=any.getOrDefault(e.getKey(),Set.of());
                if(fields.size()!=filter.size()||!filter.stream().allMatch(t->fields.contains(t.field)))continue;
                Test zero=null;
                for(Test t:filter){
                    Codebook.Variable v=definition(t.field);
                    if(v!=null&&v.count(t.code)==0){zero=t;break;}
                }
                if(zero!=null){
                    Codebook.Variable v=definition(zero.field);
                    String lab=v.choice(zero.code);
                    warn(zero.at,"EMPTYAND","A required category has zero observed cases",
                        "The branch for "+e.getKey()+" needs all "+filter.size()+" fields. "+zero.field+" = "+zero.code+
                        (lab.isEmpty()?"":" (“"+lab+"”)")+" has zero observations in "+v.origin+
                        ". On those inputs this branch cannot match. Distinguish skipped items from explicit responses.");
                }
            }
            pendingZeros.addAll(flags.values());
            amounts.addAll(products.values());
            renamed.clear();direct.clear();currentRates.clear();groups.clear();recodes.clear();
            converted.clear();conversions.clear();untracked.clear();
            initial.clear();flags.clear();products.clear();any.clear();all.clear();input="";block=++serial;
        }
        void finish(){
            // A comments-only file contributes no visits. Register it in
            // folder order so its physical lines still require validation.
            if(!imports.closed)imports.document(this);
            boundary();
            for(Collapse c:collapses)for(String prefix:c.counts){
                Tally t=counts.get(prefix);if(t==null||t.gate<=0)continue;
                for(Collapse other:collapses){
                    if(!budget())return;
                    if(c==other||other.weight.equals(c.weight)||!other.by.equals(c.by)||other.counts.contains(prefix))continue;
                    if(!other.includes(t.target)||Logic.includes(t.condition,other.weight)||Logic.includes(t.condition,c.weight))continue;
                    warn(t.at,"COUNTBASE","The suppression count and estimate use different weights",
                       "The count for "+prefix+" is formed without the applicable weight. Line "+c.at.line+" aggregates it with "+c.weight+
                       ", while line "+other.at.line+" uses "+other.weight+". The cutoff on line "+t.gate+
                       " may include rows with no usable weight or exclude contributors. Count nonmissing outcomes with a finite positive weight in each estimation sample.");
                    break;
                }
            }
        }
        private String argument(int pos,String s,boolean script){
            // An explicit using follows optional variables and filters. A quoted
            // filter, worksheet option or script argument is not the filename.
            Matcher m=USING.matcher(s);
            if(script||!m.find()){
                m=INPUT.matcher(s);if(!m.find())return "";
            }
            return m.group(1).equals("~")?LocalFlow.literal(doc,pos+m.start(1)):m.group(1);
        }
        private String dataset(int pos,String s){
            String name=argument(pos,s,false),key=Codebook.source(name);
            // For an explicit but unresolved input, consult unscoped definitions
            // only. Empty source also allows a unique, source-specific fallback.
            return key.isEmpty()||name.indexOf('$')>=0||name.indexOf('`')>=0?"?":key;
        }
        void visit(int pos,String s,String cmd){
            visit(pos,s,cmd,true);
        }
        void visit(int pos,String s,String cmd,boolean unconditional){
            if(keep(()->visit(pos,s,cmd,unconditional)))return;
            if(facts>=MAX_FACTS){limited=true;return;}
            if(!imports.closed)imports.visit(this,pos,s,cmd,unconditional);
            if(unconditional&&s.length()<=6000){
                if(cmd.equals("use")||cmd.equals("sysuse")||cmd.equals("webuse")||cmd.equals("import")||
                        cmd.equals("insheet")||cmd.equals("infile")||cmd.equals("infix"))
                    data.load(loc(pos),dataset(pos,s));
                else if(ProjectData.TRACK.contains(cmd))data.visit(loc(pos),cmd,s,doc,pos);
            }
            if(cmd.equals("use")||cmd.equals("clear")||cmd.equals("import")||cmd.equals("end")||cmd.equals("program")){
                boundary();
                if(cmd.equals("use")||cmd.equals("import"))input=dataset(pos,s);
                return;
            }
            if(cmd.equals("do")||cmd.equals("run")||cmd.equals("include")){
                String next=leaf(argument(pos,s,true));
                if(!next.isBlank()&&next.indexOf('`')<0&&next.indexOf('$')<0){
                    if(!next.contains("."))next+=".do";
                    Map<String,Integer> steps=calls.computeIfAbsent(file,k->new LinkedHashMap<>());
                    steps.putIfAbsent(next,steps.size());facts++;
                    if(unconditional)data.call(loc(pos),next,cmd.equals("include"));
                }
                return;
            }
            if(s.length()>6000)return;
            if(cmd.equals("label")||cmd.equals("lab")){
                Matcher a=LABEL.matcher(s);
                if(a.find()&&labels.size()<12000){
                    String label=LocalFlow.literal(doc,pos+s.indexOf('~'));
                    if(!label.isEmpty())labels.putIfAbsent(a.group(1),shortLabel(label));
                }
                return;
            }
            if(cmd.equals("local")){
                Matcher m=LOCAL.matcher(s);
                if(m.matches()){
                    String x=m.group(2);int q=x.indexOf('~');
                    if(q>=0)x=LocalFlow.literal(doc,pos+m.start(2)+q);
                    if(x.length()<=128&&!x.isEmpty())locals.put(m.group(1),x);else locals.remove(m.group(1));
                }
                return;
            }
            if(cmd.equals("collapse")){
                collapse(s,pos,unconditional);
                if(unconditional)data.load(loc(pos),"");
                return;
            }
            if(cmd.equals("rename")||cmd.equals("ren")){
                Matcher m=LocalFlow.RENAME.matcher(s);
                if(m.matches()){
                    String from=m.group(1),to=m.group(2);
                    Codebook.Variable a=definition(from),b=book.domain(to);
                    if(a!=null){
                        renamed.put(to,a);untracked.remove(to);
                        if(b!=null&&a!=b&&!a.choices.isEmpty()&&!b.choices.isEmpty()){
                            save(aliases,to,new Alias(loc(pos+m.start(1)),a,b));facts++;
                        }
                    }else{renamed.remove(to);untracked.add(to);}
                    renamed.remove(from);untracked.add(from);
                    for(Multiply item:products.values()){
                        if(from.equals(item.altA))item.altA=to;
                        if(from.equals(item.altB))item.altB=to;
                    }
                }
                return;
            }
            if(cmd.equals("drop")){
                Matcher m=DROP.matcher(s);if(m.matches()){
                    String x=m.group(1);initial.remove(x);flags.remove(x);renamed.remove(x);direct.remove(x);
                    Rate r=currentRates.remove(x);if(r!=null)r.until=loc(pos);
                    products.remove(x);untracked.add(x);
                }
                return;
            }
            if(!cmd.equals("generate")&&!cmd.equals("replace")&&!cmd.equals("egen"))return;
            specialUse(pos,s);
            if(s.indexOf("if")>=0){
                if(cmd.equals("generate")){
                    Matcher t=TALLY.matcher(s);
                    if(t.matches()&&counts.size()<800)counts.put(t.group(1),new Tally(loc(pos+t.start(1)),t.group(2)));
                }else if(cmd.equals("replace")&&!counts.isEmpty()&&s.indexOf('<')>=0){
                    Matcher t=TEST_COUNT.matcher(s);
                    if(t.find()){
                        Tally count=counts.get(t.group(2));
                        if(count!=null&&count.gate==0){count.gate=doc.line(pos);count.target=t.group(1);}
                    }
                }
            }
            Matcher m=LocalFlow.SET.matcher(s);if(!m.matches())return;
            String target=m.group(2),right=m.group(3).stripTrailing(),cond="";
            Matcher q=LocalFlow.IF.matcher(right);
            if(q.find()){cond=right.substring(q.end()).strip();right=right.substring(0,q.start()).strip();}
            if(right.length()>1536||cond.length()>3000)return;
            At at=loc(pos+m.start(2));
            facts++;
            if(!book.fields.isEmpty()&&(cmd.equals("generate")||cmd.equals("egen")||cond.isEmpty()||
                    !right.startsWith(".")&&!right.startsWith("-")))untracked.add(target);
            List<Product> terms=right.indexOf('/')<0&&right.indexOf('*')<0?List.of():Product.parse(right);
            if(unconditional)data.write(at,cmd,target,right,cond,terms.size()==1?terms.get(0):null);
            else if(cmd.equals("replace"))data.uncertain(at,target);
            if(cmd.equals("egen"))return;
            boolean generate=cmd.equals("generate");
            if(generate||cond.isEmpty()){
                Rate old=currentRates.remove(target);
                if(old!=null)old.until=at;
                direct.remove(target);initial.remove(target);flags.remove(target);products.remove(target);
            }
            if(VALUE.matcher(right).matches()){
                if(generate&&cond.isEmpty()&&(right.startsWith("-")||right.startsWith(".")))initial.put(target,right);
                else if(!generate&&initial.containsKey(target)&&!right.startsWith("-")&&!right.startsWith(".")){
                    Matcher positive=POS.matcher(cond);
                    if(positive.find()&&!cond.contains("|")&&!flags.containsKey(target)){
                        String base=positive.group(1);Rate rate=currentRates.get(base);
                        Codebook.Variable src=definition(rate==null?base:rate.numerator);
                        flags.put(target,new Flag(at,target,right,base,rate,src));
                    }else{initial.remove(target);flags.remove(target);}
                }
                if(!cond.isEmpty()&&!right.startsWith("-")&&!right.startsWith("."))categorical(at,target,right,cond);
                return;
            }
            initial.remove(target);flags.remove(target);
            if(LITERAL.matcher(right).matches()){
                if(generate||cond.isEmpty())direct.put(target,right);
                return;
            }
            if(right.indexOf('/')<0&&right.indexOf('*')<0)return;
            if(terms.size()>1){
                String d=null;
                for(Product term:terms){
                    if(term.top.size()!=2||term.bottom.size()!=1||!term.scaled(1))return;
                    if(d!=null&&!d.equals(term.bottom.get(0)))return;
                    d=term.bottom.get(0);
                }
                blends.add(new Blend(at,target,terms));
            }else if(terms.size()==1){
                Product expr=terms.get(0);
                if(expr.ratio()){
                    Rate rate=new Rate(at,target,expr);currentRates.put(target,rate);
                    if(expr.scaled(100)||expr.scaled(1))save(rates,target,rate);
                    String raw=direct.get(target);
                    if(raw!=null&&expr.scaled(1)&&!raw.equals(rate.numerator)&&!cond.contains("|")){
                        Matcher missing=REPLACE_MISSING.matcher(cond);
                        while(missing.find())if(target.equals(missing.group(1))||target.equals(missing.group(2))){
                            Codebook.Variable pct=percentage(raw);
                            if(pct!=null)warn(at,"PCTFALL","A fraction is being mixed with a reported percentage",
                                pct.cite()+" is a percentage. "+target+" copies it, but "+rate.numerator+"/"+rate.base+
                                " is a fraction. To keep percentage units use 100 * "+rate.numerator+" / "+rate.base+" with a positive denominator and valid counts.");
                            break;
                        }
                    }
                }else if(expr.pair()&&expr.scaled(1)){
                    products.put(target,new Multiply(at,target,expr,percentage(expr.top.get(0)),percentage(expr.top.get(1))));
                }else if(expr.scaled(0.01)&&expr.top.contains(target))products.remove(target);
            }
        }
        private void categorical(At at,String target,String result,String cond){
            String key=target;
            boolean both=cond.indexOf('&')>=0;
            if(both&&cond.indexOf('|')>=0)return;
            List<Test> tests=new ArrayList<>();
            Matcher list=INLIST.matcher(cond);
            if(list.matches()){
                for(String term:list.group(2).split(",")){
                    if(!term.strip().matches("-?\\d{1,12}"))return;
                    tests.add(new Test(at,list.group(1),term.strip()));
                }
            }else{
                if(cond.indexOf("==")<0||cond.indexOf('`')>=0||cond.indexOf('$')>=0)return;
                for(String term:cond.split(both?"&":"\\|",-1)){
                    Matcher pair=ONE.matcher(term.strip());
                    if(!pair.matches()||tests.size()>=80)return;
                    tests.add(new Test(at,pair.group(1),pair.group(2)));
                }
            }
            if(tests.isEmpty())return;
            Test first=tests.get(0);String field=first.field;
            if(tests.size()>1&&tests.stream().allMatch(t->first.code.equals(t.code))){
                Set<String> names=tests.stream().map(t->t.field).collect(Collectors.toSet());
                if(names.size()==tests.size()){
                    if(both)all.put(key,tests);else any.put(key,names);
                    return;
                }
            }
            if(both||tests.stream().anyMatch(t->!t.field.equals(field)))return;
            String id=target+" "+field;
            if(tests.size()==1){
                Binary out=recodes.computeIfAbsent(id,k->new Binary(at,target,field));
                out.codes.put(first.code,result);
            }
            Group group=groups.computeIfAbsent(id,k->new Group(at,field,target));
            for(Test t:tests){
                if(group.seen.putIfAbsent(t.code,t.at)!=null)group.repeated.put(t.code,t.at);
                group.values.put(t.code,result);
            }
        }
        private void collapse(String s,int pos,boolean unconditional){
            Matcher w=WEIGHT.matcher(s);if(!w.find())return;
            String weight=w.group(1).strip();
            Matcher mac=MACRO.matcher(weight);
            if(mac.matches())weight=locals.getOrDefault(mac.group(1),weight);
            At at=loc(pos+w.start(1));
            Matcher by=BY.matcher(s);
            Collapse c=new Collapse(at,weight,by.find()?by.group(1).strip():"",s.substring(0,w.start()));
            if(unconditional&&MEDIAN.matcher(s).find())data.median(at,weight);
            Matcher sum=SUM.matcher(s);
            while(sum.find())for(String name:sum.group(1).strip().split("\\s+")){
                String prefix=name.replaceFirst("[*?].*$","");
                if(!prefix.isEmpty())c.counts.add(prefix);
            }
            if(collapses.size()<2000)collapses.add(c);
            facts++;
        }
    }
    private void mapping(Group g,Codebook.Variable definition){
        if(g.seen.size()<3||g.seen.size()>240)return;
        // Same-label sibling categories give an evidence-based gap, without guessing an offset.
        if(definition!=null&&definition.choices.size()<=512){
            Map<String,String> sibling=new HashMap<>();
            for(String code:g.seen.keySet()){
                var d=definition.categoryOf(code);
                if(d!=null&&!d.meaning().isEmpty())sibling.putIfAbsent(d.meaning(),code);
            }
            for(var entry:definition.choices.entrySet()){
                String code=entry.getKey(),match=sibling.get(entry.getValue().meaning());
                if(match==null||g.seen.containsKey(code)||entry.getValue().count<=0||!code.matches("[0-9]+"))continue;
                At at=g.seen.get(match);
                if(siblings.size()>=MAX_ALERTS){limited=true;return;}
                siblings.put(g.at,new Alert(at,"CODEGAP","A recorded category is missing from the mapping",
                    g.field+" = "+code+" (“"+entry.getValue().label+"”, "+entry.getValue().count+" observed in "+definition.origin+
                    ") shares its label with "+match+". Only "+match+" maps to "+g.target+" = "+g.values.get(match)+
                    ". Check whether these categories belong together."+(g.repeated.isEmpty()?"":" The mapping also repeats "+g.repeated.keySet().iterator().next()+".")));
                return;
            }
        }
        if(g.repeated.isEmpty()||g.seen.size()<6)return;
        // Infer a possible parallel code series only when the mapping repeats a value.
        for(String repeated:g.repeated.keySet()){
            At at=g.repeated.get(repeated);String value=g.values.get(repeated);
            long dup=Long.parseLong(repeated);
            for(String mate:g.seen.keySet()){
                if(!budget())return;
                long offset=dup-Long.parseLong(mate);
                if(offset<=1||!g.values.get(mate).equals(value)||g.seen.get(mate).line!=at.line)continue;
                int pairs=0;
                for(String code:g.seen.keySet()){
                    if(!budget())return;
                    if(g.values.get(code).equals(g.values.get(Long.toString(Long.parseLong(code)+offset))))pairs++;
                }
                if(pairs<3)continue;
                for(String k:g.seen.keySet())if(g.seen.get(k).line==at.line&&!k.equals(mate)&&!k.equals(repeated)){
                    String absent=Long.toString(Long.parseLong(k)-offset);
                    if(Long.parseLong(absent)>0&&!g.seen.containsKey(absent)){
                        warn(at,"PAIRGAP","A repeated value breaks a pattern of paired categories",
                            "There are "+pairs+" matching pairs "+offset+" apart. "+repeated+" repeats while "+k+" lacks its possible partner "+
                            absent+". Confirm the mapping of "+g.field+" before changing "+g.target+".");return;
                    }
                }
            }
        }
    }
    private void denominator(Blend blend){
        String common=blend.terms.get(0).bottom.get(0);
        Map<Integer,Map<Integer,Rate>> matches=new LinkedHashMap<>();
        int limit=0;
        for(int i=0;i<blend.terms.size();i++){
            Product t=blend.terms.get(i);
            for(String x:t.top){
                for(Rate r:rates.getOrDefault(x,List.of())){
                    if(++limit>8000||!budget()){limited=true;return;}
                    if(!r.activeAt(blend.at)||!r.base.equals(common)||t.top.contains(common)||!before(r.at,blend.at))continue;
                    matches.computeIfAbsent(r.at.block,k->new LinkedHashMap<>()).put(i,r);
                }
            }
        }
        for(Map<Integer,Rate> candidate:matches.values()){
            if(candidate.size()<2)continue;
            Set<String> factors=new LinkedHashSet<>(),results=new LinkedHashSet<>(),inputs=new LinkedHashSet<>();
            for(var row:candidate.entrySet()){
                Rate r=row.getValue();
                List<String> pair=blend.terms.get(row.getKey()).top;
                String share=pair.get(0).equals(r.result)?pair.get(1):pair.get(0);
                factors.add(share);results.add(r.result);inputs.add(r.numerator);
            }
            if(factors.size()<2||results.size()<2||inputs.size()<2||!Collections.disjoint(results,factors))continue;
            for(var row:candidate.entrySet()){
                Rate r=row.getValue();List<String> pair=blend.terms.get(row.getKey()).top;
                String share=pair.get(0).equals(r.result)?pair.get(1):pair.get(0);
                warn(r.at,"DOUBLEBASE","A group share may be applied twice",
                    r.result+" already divides "+r.numerator+" by "+common+". "+blend.at.ref()+" multiplies "+r.result+
                    " by "+share+" / "+common+" in "+display(blend.result)+". For a within-group rate, divide by "+share+
                    " here, or combine the counts before dividing by "+common+". Check zero-sized groups.");
            }
        }
    }
    private void responses(){
        for(SpecialUse use:consumers){
            for(Cleanup c:erased.getOrDefault(use.code+" "+use.value,List.of())){
                if(!budget())return;
                if(c.exempt.contains(use.variable)||!before(c.at,use.at))continue;
                warn(use.at,"SPECIALUSE","Check a response code after negative values were cleared",
                    c.conversion.ref()+" converts "+use.code+" to "+use.value+" for a list that omits "+use.variable+
                    ". "+c.at.ref()+" then clears negatives in a computed list. If that includes "+use.variable+
                    ", the later test can lose "+use.code+". Check the mapping before clearing negative codes.");
                break;
            }
        }
    }
    private void meanings(){
        for(var entry:aliases.entrySet())for(Binary out:binaries.getOrDefault(entry.getKey(),List.of())){
            for(Alias a:entry.getValue()){
                if(!budget())return;
                if(!before(a.at,out.at))continue;
                List<String> descriptions=new ArrayList<>();
                for(String code:out.codes.keySet()){
                    Codebook.Category x=a.original.categoryOf(code),y=a.target.categoryOf(code);
                    if(x==null||y==null||x.meaning().isEmpty()||y.meaning().isEmpty()||x.meaning().equals(y.meaning()))continue;
                    descriptions.add(code+" means “"+x.label+"” versus “"+y.label+"”");
                }
                if(descriptions.size()<2)continue;
                warn(out.at,"CODEMEAN","A renamed variable has incompatible category meanings",
                    a.at.ref()+" renames "+a.original.cite()+" to "+a.target.cite()+". "+String.join(", ",descriptions)+
                    ". Verify the source question before using these codes in "+display(out.target)+".");break;
            }
        }
    }
    private void flags(){
        for(Flag flag:pendingZeros){
            for(Binary use:binaries.getOrDefault(flag.target,List.of())){
                if(!budget())return;
                if(!before(flag.at,use.at)||!use.codes.containsKey(flag.set))continue;
                String missing=use.codes.keySet().stream().filter(s->!s.equals(flag.set)).findFirst().orElse("");
                if(missing.isEmpty())continue;
                long zeros=flag.source==null?-1:flag.source.count("0");
                String extra=zeros>=0?" The supplied dictionary lists "+zeros+" zeros for "+flag.source.name+".":"";
                if(flag.rate==null&&zeros<1)continue;
                warn(flag.at,"ZEROCASE","A zero has no branch for the later indicator",
                    flag.target+" starts missing or at a special code and only takes "+flag.set+" for "+flag.base+" > 0. "+
                    use.at.ref()+" needs "+flag.target+" = "+missing+" for the other outcome of "+use.target+"."+extra+
                    " Define the zero case explicitly."+(flag.rate==null?"":" Test the original amount "+flag.rate.numerator+
                    " directly when appropriate. Check "+flag.rate.base+" before dividing and guard against missing ratios."));
                break;
            }
        }
    }
    private void products(){
        for(Multiply p:amounts){
            for(int k=0;k<2;k++){
                String raw=k==0?p.a:p.b,rate=k==0?p.altA:p.altB,base=k==0?p.b:p.a;
                Codebook.Variable v=k==0?p.left:p.right;
                Rate inverse=null;
                for(Rate r:rates.getOrDefault(rate,List.of())){
                    if(!budget())return;
                    if(r.activeAt(p.at)&&r.percent&&r.numerator.equals(p.target)&&r.base.equals(base)&&before(p.at,r.at)){inverse=r;break;}
                }
                if(inverse==null&&v==null)continue;
                if(inverse==null&&p.left!=null&&p.right!=null)continue;
                String evidence=(v!=null?v.cite()+" is recorded in percent. ":"")+
                    (inverse==null?"":inverse.at.ref()+" computes "+rate+" as 100 * "+p.target+" / "+base+". ");
                warn(p.at,"PCTAMOUNT","Check the units of a percentage product",
                    evidence+"For an amount in the units of "+base+", "+raw+" * "+base+" needs division by 100. Otherwise the result can be 100 times too large.");
                break;
            }
        }
    }
    void finish(Scan output)throws IOException{
        output.active();
        for(Blend b:blends)denominator(b);
        meanings();flags();products();responses();
        if(!data.finish(output))limited=true;
        if(!limited)imports.finish(this,output);
        for(Alert a:siblings.values())warn(a.at,a.rule,a.title,a.why);
        List<Alert> ordered=new ArrayList<>(issues.values());
        ordered.sort(Comparator.comparing((Alert a)->a.at.file).thenComparingInt(a->a.at.line).thenComparing(a->a.rule));
        for(Alert a:ordered)output.extra(a.at.file,a.at.line,a.at.column,Finding.Level.WARNING,a.rule,a.title,a.why);
        if(limited)output.extra("(project)",1,1,Finding.Level.NOTE,"FLOWLIMIT","Project analysis reached its limit","Inspect smaller groups of related files. Independent file checks continued.");
    }
}
