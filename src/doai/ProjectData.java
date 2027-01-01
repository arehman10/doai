package doai;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import static doai.LocalFlow.V;
import doai.Project.At;

/** Data-dependent project checks. Replay only small facts, in literal do-file order.
 * Do not carry evidence through a change of data or into an unrelated driver. */
final class ProjectData {
    private static Pattern rx(String text){return Pattern.compile(text,Pattern.CASE_INSENSITIVE);}
    static final Set<String> TRACK=Set.of("clear","preserve","restore","frame","frames",
        "drop","keep","rename","ren","label","lab","decode","recode","mvdecode","mvencode","summarize","mean","collapse");
    private static final Pattern CLEAR=rx("^clear(?:\\s+(?:all|frames))?$"),ALL=rx("^drop\\s+_all$"),
        TOTAL=rx("^(?:sum|total)\\(\\s*("+V+")\\s*\\)(?:\\s*,.*)?$"),
        PRES=rx("\\bpres(?:e(?:r(?:v(?:e)?)?)?)?\\b"),NOT=rx("\\bnot\\b"),
        HOLE=rx("^\\(*\\s*(?:(?:mi|missing)\\(\\s*("+V+")\\s*\\)|("+V+")\\s*==\\s*\\.)\\s*\\)*$"),
        DOT=rx("\\.[a-z]?"),NUMBER=rx("-?\\d{1,12}(?:\\.0+)?"),NAME=Pattern.compile(V),
        ONE=rx("^\\(*\\s*("+V+")\\s*==\\s*(-?\\d{1,12}(?:\\.0+)?)\\s*\\)*$"),
        BACK=rx("^\\(*\\s*(-?\\d{1,12}(?:\\.0+)?)\\s*==\\s*("+V+")\\s*\\)*$"),
        LIST=rx("^\\(*\\s*inlist\\(\\s*("+V+")\\s*,\\s*([-0-9.,\\s]++)\\)\\s*(?:==\\s*1)?\\s*\\)*$"),
        DEF=rx("^la\\w*\\s+def\\w*\\s+("+V+")\\s+"),PAIR=rx("\\s*+(-?\\d{1,12})\\s++(~|[^\\s,]++)"),
        ATTACH=rx("^la\\w*\\s++val\\w*\\s++([^,]++)(?:,.*)?$"),
        RENAME_GROUP=rx("^ren\\w*\\s*\\(([^()]++)\\)\\s*\\(([^()]++)\\)\\s*$"),
        DROPPED=rx("^(?:drop\\s++if\\s++|keep\\s++if\\s++[!~]\\s*+)(?:mi|missing)\\(\\s*+("+V+")\\s*+\\)$"),
        SELECT=rx("^(?:drop|keep)\\s++if\\s++("+V+"\\s*+(?:<=|>=|!=|~=|==|<|>)\\s*+-?\\d{1,12})$"),
        READ=rx("^\\w+\\s++(?:\\(\\s*+mean\\s*+\\)\\s*+)?(?:("+V+")\\s*+=\\s*+)?("+V+")\\s*+(?:,.*)?$"),
        REMOVE=rx("^la\\w*\\s+drop\\s+("+V+")$"),DECODE=rx("^\\w+\\s+("+V+")\\b");
    private final Project owner;
    private final boolean metadata;
    private interface Step { void take(Route r)throws IOException; }
    private final Map<String,List<Step>> files=new LinkedHashMap<>();
    private final Map<String,String> unique=new HashMap<>();
    private final Set<String> targets=new HashSet<>(),drivers=new HashSet<>();
    private final List<Runnable> pending=new ArrayList<>();
    private final Map<String,Ratio> exported=new HashMap<>();
    private final Set<String> ambiguous=new HashSet<>();
    private int events,work;
    private long retained;
    private boolean limited;
    private Scan output;
    ProjectData(Project owner){this.owner=owner;metadata=!owner.book.fields.isEmpty();}
    private void add(At at,Step step){
        if(++events>65000){limited=true;return;}
        files.computeIfAbsent(at.file,k->{
            unique.merge(Project.leaf(k),k,(a,b)->"");
            return new ArrayList<>();
        }).add(step);
    }
    private boolean room(int n){
        if((work+=n)>450000){limited=true;return false;}
        return true;
    }
    void call(At at,String next,boolean include){
        targets.add(next);drivers.add(at.file);
        add(at,r->{String path=unique.get(next);if(path!=null&&!path.isEmpty())r.read(path,include);});
    }
    void load(At at,String source){add(at,r->r.data=new State(source,false));}
    void median(At at,String weight){add(at,r->r.median(at,weight));}
    /** Preserve structural evidence for two files without any driver only if
     * the producer is unique and the consumer can still see inherited data. */
    boolean finish(Scan scan)throws IOException{
        output=scan;
        for(String file:files.keySet()){
            output.active();
            if(targets.contains(Project.leaf(file))&&file.equals(unique.get(Project.leaf(file))))continue;
            Route route=new Route(!drivers.contains(file));
            route.read(file,false);
            if(limited)break;
            route.review();
            if(route.single)for(var entry:route.data.ratios.entrySet()){
                if(exported.putIfAbsent(entry.getKey(),entry.getValue())!=null)ambiguous.add(entry.getKey());
            }
        }
        if(!limited)for(Runnable site:pending)site.run();
        return !limited;
    }
    private Ratio prior(At use,String name){
        Ratio a=exported.get(name);
        return a==null||a.at.file.equals(use.file)||ambiguous.contains(name)?null:a;
    }
    private static final class Ratio {
        final At at;final String name,top,base;final boolean percent,share;
        final boolean partial;
        Ratio(At at,String name,Product product,boolean share){
            this.at=at;this.name=name;top=product.top.get(0);base=product.bottom.get(0);
            percent=product.scaled(100);this.share=share;partial=false;
        }
        Ratio(Ratio old){
            at=old.at;name=old.name;top=old.top;base=old.base;
            percent=old.percent;share=old.share;partial=true;
        }
    }
    private static final class Allocation {
        final At at;final Ratio share;final String fund,output;
        final At adjusted;final int changes;final double factor;
        final String operation;
        Allocation(At at,Ratio share,String fund,String output){
            this.at=at;this.share=share;this.fund=fund;this.output=output;
            adjusted=null;changes=0;factor=1;operation="";
        }
        Allocation(Allocation old,At adjusted,double factor,String operation){
            at=old.at;share=old.share;fund=old.fund;output=old.output;
            this.adjusted=adjusted;changes=old.changes+1;this.factor=factor;this.operation=operation;
        }
    }
    private static final class Binding {
        final At at;final String name;
        Binding(At at,String name){this.at=at;this.name=name;}
    }
    private static final class Mapping {
        final At at;String field;
        final Set<String> covered=new HashSet<>();
        int branches;
        Mapping(At at){this.at=at;}
        Mapping(Mapping m){at=m.at;field=m.field;covered.addAll(m.covered);branches=m.branches;}
        boolean record(String name,String code){
            if(field!=null&&!field.equals(name)||covered.size()>=240)return false;
            field=name;covered.add(Codebook.category(code));return true;
        }
        boolean branch(String condition){
            branches++;
            Matcher m=LIST.matcher(condition);
            if(m.matches()){
                for(String item:m.group(2).split(",",-1)){
                    String code=item.strip();
                    if(!NUMBER.matcher(code).matches()||!record(m.group(1),code))return false;
                }
                return true;
            }
            for(String item:condition.split("\\|",-1)){
                m=ONE.matcher(item.strip());
                if(m.matches()){if(!record(m.group(1),m.group(2)))return false;}
                else{
                    m=BACK.matcher(item.strip());
                    if(!m.matches()||!record(m.group(2),m.group(1)))return false;
                }
            }
            return true;
        }
    }
    private static final class State {
        final boolean inherited;final String source;
        final Map<String,Ratio> ratios=new HashMap<>();
        final Map<String,Allocation> amounts=new HashMap<>();
        final Map<String,Binding> sums=new HashMap<>(),bindings=new LinkedHashMap<>();
        final Map<String,At> writes=new HashMap<>();
        final Map<String,Mapping> maps=new LinkedHashMap<>();
        final Set<String> changed=new HashSet<>();
        final Map<String,Map<String,String>> labels=new HashMap<>();
        Set<String> kept;
        boolean filtered,keep;
        Expression selection;
        State(String source,boolean inherited){this.source=source;this.inherited=inherited;}
        State(State s){
            this(s.source,s.inherited);
            ratios.putAll(s.ratios);amounts.putAll(s.amounts);sums.putAll(s.sums);bindings.putAll(s.bindings);
            writes.putAll(s.writes);changed.addAll(s.changed);labels.putAll(s.labels);filtered=s.filtered;
            kept=s.kept;selection=s.selection;keep=s.keep;
            s.maps.forEach((name,m)->maps.put(name,new Mapping(m)));
        }
        void forget(At at,String name){
            writes.put(name,at);sums.remove(name);ratios.remove(name);amounts.remove(name);
            changed.add(name);maps.remove(name);bindings.remove(name);
        }
        boolean external(String name){return inherited&&!writes.containsKey(name)&&(kept==null||kept.contains(name));}
    }
    private final class Route {
        final boolean single;
        final Set<String> path=new HashSet<>();
        State data=new State("",true),saved;
        Route(boolean single){this.single=single;}
        void read(String file,boolean include)throws IOException{
            if(path.size()>=32||!path.add(file)){limited=true;return;}
            State outer=saved;
            if(!include)saved=null;
            for(Step step:files.get(file)){
                if(limited||!room(1))break;
                if((work&255)==0)output.active();
                step.take(this);
            }
            if(!include){
                if(saved!=null)data=saved;
                saved=outer;
            }
            path.remove(file);
        }
        void preserve(){
            if(saved!=null||!room(data.writes.size()+data.labels.size()+data.bindings.size()))return;
            for(Mapping m:data.maps.values())if(!room(m.covered.size()))return;
            saved=new State(data);
        }
        void keep(Set<String> names){
            if(!room(data.writes.size()+data.bindings.size()+names.size()))return;
            data.ratios.keySet().retainAll(names);data.sums.keySet().retainAll(names);
            data.amounts.keySet().retainAll(names);data.maps.keySet().retainAll(names);
            data.bindings.keySet().retainAll(names);
            Set<String> previous=data.kept;
            data.kept=new HashSet<>(names);
            if(previous!=null)data.kept.retainAll(previous);
        }
        void restore(boolean retain,boolean keepCurrent){
            if(!keepCurrent)data=saved==null?new State("",false):saved;
            saved=null;
            if(retain)preserve();
        }
        void median(At at,String name){
            Ratio w=data.ratios.get(name);
            if(w!=null)compare(at,w,name,false);
            else if(single&&data.external(name))pending.add(()->compare(at,prior(at,name),name,true));
        }
        void consume(String field){
            Mapping m=data.maps.get(field);
            if(m!=null&&!data.filtered)gap(field,m,data);
        }
        void rename(At at,String[] left,String[] right){
            // Read all old names before replacing any of them. Object identity
            // connects an allocation to the exact share used to compute it.
            if(!room(left.length*2))return;
            Map<String,Ratio> rates=new HashMap<>();
            Map<String,Allocation> amounts=new HashMap<>();
            for(int i=0;i<left.length;i++){
                String a=left[i],b=right[i];
                if(a.equals(b))continue;
                if(data.ratios.containsKey(a))rates.put(b,data.ratios.get(a));
                if(data.amounts.containsKey(a))amounts.put(b,data.amounts.get(a));
            }
            for(int i=0;i<left.length;i++)if(!left[i].equals(right[i])){
                data.forget(at,left[i]);data.forget(at,right[i]);
            }
            data.ratios.putAll(rates);data.amounts.putAll(amounts);
        }
        void review(){
            if(!metadata)return;
            if(!data.filtered)for(var item:data.maps.entrySet())gap(item.getKey(),item.getValue(),data);
            for(String name:data.bindings.keySet())meaning(name,data);
        }
        /** Preserve an exact copy or a single explicit scalar operation.
         * A reciprocal or an adjustment involving a second column breaks the link. */
        Allocation adjusted(At at,String result){
            if(data.amounts.isEmpty()||result.isEmpty())return null;
            Allocation copy=data.amounts.get(result);
            if(copy!=null||result.indexOf('*')<0&&result.indexOf('/')<0)return copy;
            Expression value=Expression.all(result);
            if(value==null||value.kind!=Expression.Kind.PRODUCT&&value.kind!=Expression.Kind.QUOTIENT)return null;
            boolean divide=value.kind==Expression.Kind.QUOTIENT;
            Expression name=value.parts.get(0),scalar=value.parts.get(1);
            if(!divide&&name.kind==Expression.Kind.NUMBER){Expression swap=name;name=scalar;scalar=swap;}
            if(name.kind!=Expression.Kind.NAME||scalar.kind!=Expression.Kind.NUMBER||scalar.text.length()>32)return null;
            Allocation old=data.amounts.get(name.text);
            if(old==null||old.changes>=8)return null;
            double k;
            try{k=Double.parseDouble(scalar.text);}catch(NumberFormatException ignored){return null;}
            if(k==0||!Double.isFinite(k)||Math.abs(k)>8.9e307)return null;
            double factor=divide?old.factor/k:old.factor*k;
            if(factor==0||!Double.isFinite(factor)||Math.abs(factor)>8.9e307)return null;
            return new Allocation(old,at,factor,(divide?"dividing by ":"multiplying by ")+scalar.text);
        }
        void assign(At at,String target,boolean create,String result,String condition,Product expr,String sum){
            boolean whole=condition.isEmpty();
            Ratio rate=null;
            Allocation allocation=whole?adjusted(at,result):null;
            if(expr!=null&&expr.ratio()&&(expr.scaled(1)||expr.scaled(100))){
                String base=expr.bottom.get(0),top=expr.top.get(0);
                Binding total=data.sums.get(base);
                boolean normalized=expr.scaled(1)&&total!=null&&total.name.equals(top)&&total.at==data.writes.get(top);
                rate=new Ratio(at,target,expr,normalized);
                if(!create&&!whole&&missing(condition,target)){
                    Ratio original=data.ratios.get(target),fallback=rate;
                    if(original!=null)scale(original,fallback,false);
                    else if(single&&data.external(target))pending.add(()->scale(prior(at,target),fallback,true));
                }
            }else if(expr!=null&&expr.pair()&&expr.scaled(1)){
                for(int i=0;i<2;i++){
                    String part=expr.top.get(i),amount=expr.top.get(1-i);
                    Ratio share=data.ratios.get(part);
                    if(share==null||!share.share||share.partial||amount.equals(part))continue;
                    Allocation old=data.amounts.get(amount);
                    if(whole&&old!=null&&old.share==share)again(at,old,amount,part,target);
                    if(whole)allocation=new Allocation(at,share,amount,target);
                }
            }
            Ratio previous=data.ratios.get(target);
            data.writes.put(target,at);
            data.sums.remove(target);data.ratios.remove(target);data.amounts.remove(target);
            if(sum!=null&&whole)data.sums.put(target,new Binding(data.writes.get(sum),sum));
            if(rate!=null&&(create||whole))data.ratios.put(target,rate);
            else if(!create&&!whole&&previous!=null&&previous.share)data.ratios.put(target,new Ratio(previous));
            if(allocation!=null)data.amounts.put(target,allocation);
            if(!metadata)return;
            if(create){
                data.maps.remove(target);data.bindings.remove(target);
                if(whole&&DOT.matcher(result).matches())data.maps.put(target,new Mapping(at));
            }else{
                data.changed.add(target);
                Mapping map=data.maps.get(target);
                if(map!=null)owner.sequential(at);
                if(map!=null&&(whole||!NUMBER.matcher(result).matches()&&!DOT.matcher(result).matches()||
                            !map.branch(condition)))data.maps.remove(target);
            }
        }
    }
    private static boolean missing(String condition,String target){
        if(condition.contains("|")||condition.contains("~(")||condition.contains("!("))return false;
        for(String piece:condition.split("&")){
            Matcher m=HOLE.matcher(piece.strip());
            if(m.matches()&&(target.equals(m.group(1))||target.equals(m.group(2))))return true;
        }
        return false;
    }
    /** A possible overwrite breaks a proof about the whole allocation. */
    void uncertain(At at,String target){
        add(at,r->{
            r.data.amounts.remove(target);
            Ratio share=r.data.ratios.get(target);
            if(share!=null&&share.share&&room(r.data.amounts.size()))
                r.data.amounts.values().removeIf(a->a.share==share);
        });
    }
    void write(At at,String cmd,String target,String result,String condition,Product expr){
        boolean create=!cmd.equals("replace");
        Matcher m=cmd.equals("egen")?TOTAL.matcher(result):null;
        String sum=m!=null&&m.matches()?m.group(1):null;
        if(condition.isEmpty()&&!create&&Guards.IN.matcher(result).find())condition="in";
        boolean trace=!cmd.equals("egen")&&condition.isEmpty()&&result.length()<=192&&
            (NAME.matcher(result).matches()||(expr==null||expr.top.size()==1&&expr.bottom.isEmpty())&&
                (result.indexOf('*')>=0||result.indexOf('/')>=0));
        String code=trace||metadata&&result.length()<=32?result:"";
        String test=condition.isEmpty()?"":create||!metadata&&expr==null?"?":condition;
        if((retained+=test.length()+code.length())>8000000){limited=true;return;}
        add(at,r->r.assign(at,target,create,code,test,expr,sum));
    }
    private void compare(At at,Ratio w,String used,boolean possible){
        if(w==null||!w.share)return;
        owner.warn(at,"MEDWEIGHT","Rounded normalized weights can move the median",
            w.at.ref()+" creates "+w.name+" as "+w.top+" / "+w.base+" using the total of "+w.top+
            ". "+(used.equals(w.name)?"":"The weight now uses the renamed variable "+used+". ")+
            (possible?"If this is the same dataset, check that the weights still come from this calculation. ":"")+
            (w.partial?"A later replacement may have changed some weights. Verify the remaining rows. ":"")+
            "Rounding can move an exact halfway tie even with double precision. Compare medians using the original values of "+
            w.top+" only if available for the same measure and sample with constant rescaling within each group.");
    }
    private void scale(Ratio a,Ratio b,boolean possible){
        if(a==null||a.partial||a.at.file.equals(b.at.file)||a.percent==b.percent||!a.base.equals(b.base))return;
        owner.warn(b.at,"PCTFALL","The fallback ratio may use a different scale",
            (possible?"If these files run together, check the source of "+a.name+". ":"")+
            a.at.ref()+" assigns "+a.name+" as a "+(a.percent?"percentage":"fraction")+
            " but the fallback uses a "+(b.percent?"percentage":"fraction")+
            ". Choose one scale for both ratios and the cutoff. Check zero and missing denominators separately.");
    }
    private void again(At at,Allocation old,String allocated,String part,String target){
        owner.warn(at,"DOUBLEBASE","A normalized share may be applied twice",
            old.at.ref()+" multiplies "+old.fund+" by "+old.share.name+" to form "+old.output+". "+
            (old.adjusted==null?"":old.adjusted.ref()+" rescales the allocation by "+old.operation+". ")+
            (allocated.equals(old.output)?"":allocated+" carries that allocation. ")+
            "This calculation uses "+part+(part.equals(old.share.name)?"":" (formerly "+old.share.name+")")+
            " again in "+target+". If allocating a total, check that shares sum to one "+
            "and allocations reconcile to the "+(old.adjusted==null?"original":"intended adjusted")+
            " total. Repeated weighting may be intentional.");
    }
    void visit(At at,String cmd,String s,Document doc,int pos){
        switch(cmd){
            case "clear":if(CLEAR.matcher(s).matches())load(at,"");break;
            case "frame":case "frames":if(s.matches("(?i)^frames?\\s+(?:change|reset)\\b.*"))load(at,"");break;
            case "preserve":add(at,Route::preserve);break;
            case "restore":{
                boolean retain=PRES.matcher(s).find(),keep=NOT.matcher(s).find();
                add(at,r->r.restore(retain,keep));break;
            }
            case "drop":case "keep":{
                if(ALL.matcher(s).matches()){load(at,"");break;}
                String[] words=s.split("\\s+");
                if(words.length<2)break;
                if(words[1].equals("if")||words[1].equals("in")){
                    if(!metadata)break;
                    // Filtering on the new output consumes it. For an ordinary
                    // simple source filter, only review codes which survive.
                    Matcher discarded=DROPPED.matcher(s),select=SELECT.matcher(s);
                    String field=discarded.matches()?discarded.group(1):null;
                    Expression test=select.matches()?Expression.all(select.group(1)):null;
                    boolean keep=cmd.equals("keep");
                    add(at,r->{
                        if(field!=null)r.consume(field);
                        if(test==null||r.data.selection!=null)r.data.filtered=true;
                        else{r.data.selection=test;r.data.keep=keep;}
                    });
                }else if(cmd.equals("drop")){
                    for(int i=1;i<words.length;i++){
                        String name=words[i];
                        if(NAME.matcher(name).matches())add(at,r->r.data.forget(at,name));
                    }
                }else{
                    Set<String> names=new HashSet<>();
                    for(int i=1;i<words.length;i++){
                        if(!NAME.matcher(words[i]).matches())return;
                        names.add(words[i]);
                    }
                    add(at,r->r.keep(names));
                }
                break;
            }
            case "rename":case "ren":{
                Matcher ren=LocalFlow.RENAME.matcher(s);
                if(ren.matches()){
                    String a=ren.group(1),b=ren.group(2);
                    add(at,r->r.rename(at,new String[]{a},new String[]{b}));
                }else{
                    Matcher group=RENAME_GROUP.matcher(s);
                    if(!group.matches())break;
                    String[] left=group.group(1).strip().split("\\s+"),right=group.group(2).strip().split("\\s+");
                    if(left.length!=right.length||left.length>240)break;
                    for(int i=0;i<left.length;i++)
                        if(!NAME.matcher(left[i]).matches()||!NAME.matcher(right[i]).matches())return;
                    add(at,r->r.rename(at,left,right));
                }
                break;
            }
            case "summarize":case "mean":case "collapse":{
                if(!metadata)break;
                // Inspect the named field while the current population still
                // exists. A later clear cannot undo a mean already computed.
                Matcher read=READ.matcher(s);
                if(!read.matches())break;
                String field=read.group(2);
                add(at,r->r.consume(field));
                break;
            }
            case "recode":case "mvdecode":case "mvencode":{
                if(Guards.option(Guards.MADE,s).lookingAt())break;
                Matcher first=DECODE.matcher(s);
                if(first.find()){String name=first.group(1);add(at,r->r.data.forget(at,name));}
                break;
            }
            case "decode":{
                if(!metadata)break;
                Matcher m=DECODE.matcher(s);
                if(m.find()){String name=m.group(1);add(at,r->meaning(name,r.data));}
                break;
            }
            case "lab":case "label":if(metadata)label(at,s,doc,pos);break;
        }
    }
    private void label(At at,String s,Document doc,int pos){
        Matcher bind=ATTACH.matcher(s),drop=REMOVE.matcher(s),def=DEF.matcher(s);
        if(bind.matches()){
            String[] words=bind.group(1).strip().split("\\s+");
            if(words.length>241)return;
            int n=words.length==1?1:words.length-1;
            String name=words.length==1?".":words[n];
            if(!name.equals(".")&&!NAME.matcher(name).matches())return;
            for(int i=0;i<n;i++){
                String variable=words[i];
                if(!owner.book.fields.containsKey(variable))continue;
                add(at,r->{
                    if(name.equals("."))r.data.bindings.remove(variable);
                    else r.data.bindings.put(variable,new Binding(at,name));
                });
            }
        }else if(drop.matches()){
            String name=drop.group(1);
            add(at,r->{if(name.equals("_all"))r.data.labels.clear();else r.data.labels.remove(name);});
        }else if(def.find()){
            if((retained+=s.length())>8000000){limited=true;return;}
            String name=def.group(1);
            Map<String,String> items=new LinkedHashMap<>();
            Matcher pair=PAIR.matcher(s);
            int i=def.end();
            while(pair.region(i,s.length()).lookingAt()&&items.size()<240){
                String code=pair.group(1),label=pair.group(2);
                if(label.equals("~"))label=LocalFlow.literal(doc,pos+pair.start(2));
                if(label.isEmpty()||label.indexOf('$')>=0||label.indexOf('`')>=0||label.length()>120)break;
                items.put(code,Codebook.label(label));i=pair.end();
            }
            String options=s.substring(i).strip().toLowerCase(Locale.ROOT);
            if(items.isEmpty()||!options.isEmpty()&&!options.startsWith(",")){
                add(at,r->r.data.labels.remove(name));return;
            }
            boolean extend=options.matches(".*\\b(?:mod\\w*|add)\\b.*");
            add(at,r->{
                Map<String,String> prior=extend?r.data.labels.get(name):null;
                if(prior==null)r.data.labels.put(name,items);
                else if(prior.size()+items.size()<=480&&room(prior.size()+items.size())){
                    Map<String,String> all=new LinkedHashMap<>(prior);
                    all.putAll(items);r.data.labels.put(name,all);
                }else r.data.labels.remove(name);
            });
        }
    }
    /** The dictionary describes a population. A later default, a deliberate
     * missing assignment, or a discarded output must not look like a gap. */
    private void gap(String target,Mapping m,State d){
        if(m.field==null||m.covered.size()<2||d.changed.contains(m.field))return;
        Codebook.Variable v=owner.book.get(m.field,d.source);
        if(v==null||v.choices.size()>512||!room(v.choices.size()))return;
        int matches=0;
        Set<String> siblings=new HashSet<>();
        if(m.branches==1)for(String key:m.covered){
            String label=v.choice(key).toLowerCase(Locale.ROOT);
            if(!label.isEmpty())siblings.add(label);
        }
        List<String> missing=new ArrayList<>();
        for(var item:v.choices.entrySet()){
            String value=item.getKey();
            if(m.covered.contains(value)){matches++;continue;}
            if(item.getValue().count<=0||!NUMBER.matcher(value).matches())continue;
            if(d.selection!=null&&!Boolean.valueOf(d.keep).equals(d.selection.at(m.field,(char)0,Double.parseDouble(value))))continue;
            String lab=item.getValue().label;
            if(m.branches==1&&!siblings.contains(lab.toLowerCase(Locale.ROOT)))continue;
            missing.add(value+(lab.isEmpty()?"":" (“"+lab+"”)")+" with frequency "+item.getValue().count);
        }
        if(matches<2||missing.isEmpty())return;
        owner.warn(m.at,"CODEGAP","A populated category has no explicit branch",
            v.origin+" lists "+m.field+" = "+String.join(", ",missing.subList(0,Math.min(3,missing.size())))+
            (missing.size()>3?" and "+(missing.size()-3)+" other omitted categories":"")+
            ". "+target+" starts missing. If the dictionary applies, check which categories belong in this population "+
            "and account for them explicitly before calculating a rate.");
    }
    /** Require a reciprocal exchange of two distinct labels on the same
     * dictionary field. Wording changes alone do not identify a reversal. */
    private void meaning(String field,State d){
        Binding b=d.bindings.get(field);
        if(b==null||d.changed.contains(field))return;
        Map<String,String> labels=d.labels.get(b.name);
        Codebook.Variable v=owner.book.get(field,d.source);
        if(v==null||labels==null||!room(labels.size()))return;
        Map<String,String> original=new HashMap<>();
        for(String key:labels.keySet()){
            String lab=v.choice(key).toLowerCase(Locale.ROOT);
            if(!lab.isBlank())original.merge(lab,key,(a,c)->"");
        }
        for(var e:labels.entrySet()){
            String a=e.getKey(),other=original.get(e.getValue().toLowerCase(Locale.ROOT));
            if(other==null||other.isEmpty()||a.equals(other)||!v.choice(a).equalsIgnoreCase(labels.get(other)))continue;
            owner.warn(b.at,"CODEMEAN","Two value labels reverse the dictionary meanings",
                v.origin+" lists "+field+" = "+a+" as “"+v.choice(a)+"” and "+other+" as “"+v.choice(other)+
                "”. The attached label "+b.name+" swaps them. If these codes retain their meanings, check the labels before decoding. "+
                "Use a distinct variable for a different concept.");
            return;
        }
    }
}
