package doai;

import static doai.Expression.Kind.*;

/** Refine existing warnings and review a proven category collision after an input fill. */
final class GuardAdvice {
    private static Checks.Parsed plain(Checks check,int offset){
        int i=check.at()+offset;
        if(i<0||i>=check.items().size())return null;
        Checks.Item item=check.items().get(i);
        if(item.foreign||item.key.length()>512)return null;
        Checks.Parsed p=item.syntax();
        if(p.macro||p.braces)return null;
        String head=p.head.strip();
        if(head.endsWith(":"))head=head.substring(0,head.length()-1).strip();
        // Display prefixes do not change the rows. A grouped egen still
        // computes the same aggregate within each group. Never admit capture.
        if(head.isEmpty()||head.length()>=3&&("quietly".startsWith(head)||"noisily".startsWith(head)))return p;
        return p.command.equals("egen")&&Rx.matches(head,"by(?:s(?:o(?:r(?:t)?)?)?)?\\s+[\\w ()]+")?p:null;
    }
    private static Guards.Assignment assignment(Checks.Parsed p){
        if(p==null||!p.command.equals("generate")&&!p.command.equals("replace")&&!p.command.equals("egen"))return null;
        Guards.Assignment a=p.note.assign();
        return a!=null&&a.sign.equals("=")&&!a.ranged()&&a.result()!=null&&(!a.some()||a.where()!=null)?a:null;
    }
    private static boolean name(Expression e,String x){return e.kind==NAME&&e.text.equals(x);}
    private static boolean number(Expression e,int x){return e.kind==NUMBER&&e.value()==x;}
    private static boolean call(Expression e,String fn,int n){
        return e!=null&&e.kind==CALL&&e.text.equals(fn)&&e.parts.size()==n;
    }
    private static boolean high(Expression e){
        return e!=null&&e.kind==COMPARE&&(
            e.text.startsWith(">")&&e.parts.get(0).kind==NAME&&e.parts.get(1).kind==NUMBER
            ||e.text.startsWith("<")&&e.parts.get(0).kind==NUMBER&&e.parts.get(1).kind==NAME);
    }
    private static String field(Expression test){return test.parts.get(test.text.startsWith(">")?0:1).text;}
    private static double limit(Expression test){return test.parts.get(test.text.startsWith(">")?1:0).value();}
    private static boolean low(Expression e,String v){
        return e!=null&&e.kind==COMPARE&&(
            e.text.startsWith("<")&&name(e.parts.get(0),v)&&e.parts.get(1).kind==NUMBER
            ||e.text.startsWith(">")&&name(e.parts.get(1),v)&&e.parts.get(0).kind==NUMBER);
    }
    private static boolean guarded(Expression e,String v){return e!=null&&e.covers(v,false,true);}
    private static boolean missing(Expression e,String v){
        return (call(e,"mi",1)||call(e,"missing",1))&&name(e.parts.get(0),v);
    }
    private static Finding change(Finding f,String title,String detail,String fix){
        return new Finding(f.line,f.start,f.end,f.level,f.code,title,detail,fix);
    }
    /** An independent route to a positive flag must survive when the first
     * comparison becomes unknown. Restrict repetition to a literal equality. */
    private static Expression alternative(Expression e,String v){
        if(e==null||e.kind!=OR||e.parts.size()!=2)return null;
        for(int i=0;i<2;i++){
            Expression test=e.parts.get(i),other=e.parts.get(1-i);
            if(!high(test)||!field(test).equals(v)||other.kind!=COMPARE||!other.text.equals("=="))continue;
            Expression x=other.parts.get(0),k=other.parts.get(1);
            if(k.kind==NAME){Expression swap=x;x=k;k=swap;}
            if(x.kind==NAME&&!x.text.equals(v)&&k.kind==NUMBER)return other;
        }
        return null;
    }
    /** A guarded assignment can leave the field missing. A known prior
     * default is a different case. Read only the immediately preceding write. */
    private static String stage(Checks c,int at,Guards.Assignment a,boolean protectedTest){
        Expression x=a.result(),test=a.where();
        boolean cap=test==null&&call(x,"cond",3)&&x.parts.get(1).kind==NUMBER;
        if(cap)test=x.parts.get(0);
        else if(x.kind!=NUMBER||!plain(c,at).command.equals("replace"))return null;
        if(protectedTest){
            if(test==null||test.kind!=AND||test.parts.size()!=2)return null;
            Expression t=test.parts.get(0),g=test.parts.get(1);
            if(!high(t)){Expression swap=t;t=g;g=swap;}
            if(!high(t)||!guarded(g,field(t)))return null;
            test=t;
        }
        if(!high(test))return null;
        String source=field(test);
        if(cap)return name(x.parts.get(2),source)?source:null;
        if(a.target.equals(source))return source;
        Guards.Assignment before=assignment(plain(c,at-1));
        return before!=null&&plain(c,at-1).command.equals("generate")&&before.target.equals(a.target)
            &&low(before.where(),source)?source:null;
    }
    /** Keep a known recode source for a literal alternative only when
     * the other comparison does not test the recoded column. */
    static boolean recodeRoute(Checks.Item previous,Checks.Item current,String v,String source){
        if(source==null||source.isEmpty()||previous.foreign||current.foreign
            ||previous.key.length()>512||current.key.length()>512)return false;
        Checks.Parsed p=previous.syntax(),q=current.syntax();
        if(!p.command.equals("recode")||!q.command.equals("generate")||p.macro||q.macro
            ||p.braces||q.braces||!p.head.isBlank()||!q.head.isBlank())return false;
        var rec=p.note.recode();
        if(rec==null||rec.group(3)==null||!rec.group(1).strip().equals(source)||source.equals(v))return false;
        var to=Checks.IND.matcher(rec.group(3).strip());
        if(!to.matches()||!v.equals(to.group(1)))return false;
        Guards.Assignment a=assignment(q);
        if(a==null||a.some()||a.type.startsWith("str")||a.target.equals(v)||a.target.equals(source))return false;
        return alternative(a.result(),v)!=null||screen(a.result(),v,source)!=null;
    }
    /** A single comparison, optionally guarded or paired with an independent
     * equality. Keep the original screen, and never extend a new screen
     * across the alternative. */
    private static final class Screen {
        final Expression cut,other;
        final String source,column,need;
        final boolean bare;
        Screen(Expression test,Expression alternative,String input,String v,String missing,boolean unguarded){
            cut=test;other=alternative;source=input;column=v;need=missing;bare=unguarded;
        }
    }
    private static Screen screen(Expression e,String v,String input){
        if(e==null||e.parts.size()!=2||e.kind!=OR&&e.kind!=AND)return null;
        Expression other=alternative(e,v);
        if(other!=null){
            Expression cut=e.parts.get(0)==other?e.parts.get(1):e.parts.get(0);
            return new Screen(cut,other,input,v,v,true);
        }
        if(e.kind==OR){
            int i=e.parts.get(0).kind==AND?0:1;
            other=e.parts.get(1-i);
            if(other.kind!=COMPARE||!other.text.equals("=="))return null;
            Expression x=other.parts.get(0),k=other.parts.get(1);
            if(k.kind==NAME){Expression tmp=x;x=k;k=tmp;}
            if(x.kind!=NAME||k.kind!=NUMBER||x.text.equals(v))return null;
            e=e.parts.get(i);
        }
        if(e.kind!=AND||e.parts.size()!=2)return null;
        int i=high(e.parts.get(0))?0:1;
        Expression cut=e.parts.get(i),guard=e.parts.get(1-i);
        if(!high(cut)||!field(cut).equals(v))return null;
        String need=resultGuard(guard,input)?v:resultGuard(guard,v)?input:null;
        return need==null?null:new Screen(cut,other,input,v,need,false);
    }
    private static Screen screen(Checks.Parsed prior,Checks.Parsed current){
        if(prior==null||!prior.command.equals("recode")||!prior.head.isBlank()||current==null
            ||!current.command.equals("generate")||!current.head.isBlank())return null;
        var rec=prior.note.recode();
        if(rec==null||rec.group(3)==null)return null;
        String input=rec.group(1).strip();
        if(!Rx.matches(input,"[A-Za-z_]\\w*"))return null;
        var to=Checks.IND.matcher(rec.group(3).strip());
        if(!to.matches())return null;
        String v=to.group(1);
        Guards.Assignment a=assignment(current);
        if(input.equals(v)||a==null||a.some()||a.type.startsWith("str")||a.target.equals(input)||a.target.equals(v)
            ||Checks.topComma(a.value)>=0||a.value.contains("/*"))return null;
        return screen(a.result(),v,input);
    }
    /** A missing category on an observed value must still be possible
     * after prior restrictions, earlier recode rules and an independent
     * sufficient condition. Only bounded, explicit sentinels qualify. */
    static String observedGap(Checks.Parsed prior,Checks.Parsed current,Table.View view){
        Screen t=screen(prior,current);
        if(t==null||!t.need.equals(t.column)||t.other!=null&&Boolean.TRUE.equals(view.every(t.other)))return null;
        String rules=prior.note.recode().group(2);
        var rule=Guards.RULE.matcher(rules);
        int pos=0;
        java.util.List<Range> taken=new java.util.ArrayList<>();
        boolean reachable=false;
        while(rule.find()){
            if(rule.group(1)==null||!rules.substring(pos,rule.start()).isBlank())return null;
            pos=rule.end();
            String from=rule.group(1).strip(),out=rule.group(2).strip();
            if(from.equals("missing"))continue;
            if(!Rx.matches(from,"(?:min|-?\\d{1,9})(?:\\s*/\\s*(?:max|-?\\d{1,9}))?")||from.equals("min"))return null;
            String[] a=from.split("\\s*/\\s*");
            double lo=a[0].equals("min")?-Range.INF:Double.parseDouble(a[0]);
            double hi=a.length==1?lo:a[1].equals("max")?Range.INF:Double.parseDouble(a[1]);
            if(hi<lo)return null;
            if(lo==hi&&Rx.matches(out,"\\.[a-z]?")&&taken.stream().noneMatch(x->x.lo<=lo&&lo<=x.hi)){
                Expression value=Expression.all(t.source+"=="+a[0]);
                if(value!=null&&!Boolean.FALSE.equals(view.every(value))
                    &&!decided(view,t.source,value,t.other))reachable=true;
            }
            taken.add(Range.of(lo,hi));
        }
        return reachable&&rules.substring(pos).isBlank()?t.column:null;
    }
    private static Screen screen(Checks c){
        Screen t=screen(plain(c,-1),plain(c,0));
        if(t==null)return null;
        if(t.need.equals(t.source))return t.source.equals(c.stands(t.column))?t:null;
        if(t.bare&&c.stands(t.column)!=null)return null;
        return c.unknown(t.column)>Range.RARE&&!c.vague(t.column)
            &&c.unknown("observed recode gap "+t.column)==Range.NEVER?t:null;
    }
    /** The other arm can be mandatory for just the affected rows.
     * A successfully checked "assert priority==1 if code==99" is
     * equivalent to !(code==99) | priority==1 while both are current. */
    private static boolean decided(Table.View view,String input,Expression when,Expression other){
        if(other==null)return false;
        if(Boolean.TRUE.equals(view.every(other))||Boolean.TRUE.equals(view.with(when,true).every(other)))return true;
        if(missing(when,input)&&view.with(other,false).requiredHere(input))return true;
        Table.Atom condition=new Table.Atom(when,false,view.row),required=new Table.Atom(other,true,view.row);
        for(Table.Atom a:view.exclusions(input)){
            if(a.e.kind!=(a.truth?OR:AND)||a.e.parts.size()!=2)continue;
            for(int i=0;i<2;i++)if(equivalent(condition,a.e.parts.get(i),a.truth,a.row)
                &&equivalent(required,a.e.parts.get(1-i),a.truth,a.row))return true;
        }
        return false;
    }
    private static boolean equivalent(Table.Atom expected,Expression e,boolean truth,String row){
        if(e.kind==NOT){e=e.parts.get(0);truth=!truth;}
        // A rule covering a disjunction applies to each disjunct.
        if(!truth&&!expected.truth&&e.kind==OR){
            for(Expression child:e.parts)if(equivalent(expected,child,false,row))return true;
            return false;
        }
        if(expected.same(new Table.Atom(e,truth,row)))return true;
        if(e.kind==COMPARE&&(e.text.equals("==")||e.text.equals("!="))){
            Expression reversed=Expression.of(COMPARE,e.text,java.util.List.of(e.parts.get(1),e.parts.get(0)));
            return expected.same(new Table.Atom(reversed,truth,row));
        }
        return expected.truth==truth&&expected.e.kind==CALL&&expected.e.parts.size()==1
            &&expected.e.parts.get(0).kind==NAME&&missing(expected.e,expected.e.parts.get(0).text)
            &&missing(e,expected.e.parts.get(0).text);
    }
    static boolean independent(Checks.Item item,String v,String input,Table.View view){
        Expression e=item.syntax().note.assign().result();
        Screen t=screen(e,v,input);
        Expression other=t==null?alternative(e,v):t.other;
        Expression absent=Expression.all("missing("+input+")");
        return absent!=null&&decided(view,input,absent,other);
    }
    /** A finite code can also be a measured value preserved by recode.
     * Require that exact collision, omitting broader or ambiguous rules. */
    private static boolean unchanged(String rules,int code,Expression cut){
        var rule=Guards.RULE.matcher(rules);
        int last=0;boolean ordinary=false,substitute=false;
        while(rule.find()){
            if(substitute||rule.group(1)==null||!rules.substring(last,rule.start()).isBlank())return false;
            last=rule.end();
            String from=rule.group(1).strip(),to=rule.group(2).strip();
            if(!Rx.matches(to,"-?\\d{1,3}"))return false;
            int result=Integer.parseInt(to);
            if(result< -127||result>100)return false;
            if(from.equals("missing")){
                if(result!=code)return false;
                substitute=true;
            }else{
                if(!Rx.matches(from,"-?\\d{1,9}(?:\\s*/\\s*-?\\d{1,9})?"))return false;
                String[] ends=from.split("\\s*/\\s*");
                int lo=Integer.parseInt(ends[0]),hi=Integer.parseInt(ends[ends.length-1]);
                if(lo>hi||lo<=code&&code<=hi)return false;
                ordinary|=result<limit(cut)||result==limit(cut)&&cut.text.length()==1;
            }
        }
        return ordinary&&substitute&&rules.substring(last).isBlank();
    }
    /** Evaluate a prior restriction on one proposed row. Both fields must
     * be unchanged. An unproved condition cannot establish the witness. */
    private static Boolean accepts(Expression e,String source,char gap,int measured,String alt,int flag){
        if(e.kind==AND||e.kind==OR){
            boolean some=e.kind==OR,unknown=false;
            for(Expression p:e.parts){
                Boolean b=accepts(p,source,gap,measured,alt,flag);
                if(b==null)unknown=true;
                else if(b==some)return some;
            }
            return unknown?null:!some;
        }
        if(e.kind==NOT){
            Boolean b=accepts(e.parts.get(0),source,gap,measured,alt,flag);
            return b==null?null:!b;
        }
        Boolean b=e.at(source,gap,measured);
        return b!=null?b:e.at(alt,(char)0,flag);
    }
    private static final java.util.regex.Pattern WORD=java.util.regex.Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");
    private static boolean alias(String a,String b){
        return a.length()!=b.length()&&(a.startsWith(b)||b.startsWith(a));
    }
    /** A file field may look unchanged after a round trip through
     * rename, even though a previous assertion is no longer available.
     * Limit the loaded-data proof to a plain load and short restrictions. */
    private static boolean restricted(java.util.List<Checks.Item> items,int rec,String input,String alt,Table d){
        for(int j=rec-1;j>=0&&j>=rec-16;j--){
            Checks.Item it=items.get(j);
            if(it.foreign||it.key.length()>512)return false;
            Checks.Parsed p=it.syntax();
            if(p.macro||p.braces||!p.head.isBlank())return false;
            if(p.command.equals("use"))
                return Rx.matches(p.body,"use\\s+(?:[\\w./\\\\:-]+|\"[^\"]+\")\\s*(?:,\\s*clear)?\\s*");
            if(!p.command.equals("assert")&&!p.command.equals("drop")&&!p.command.equals("keep"))return false;
            if(p.command.equals("assert")&&Checks.topComma(p.body)>=0)return false;
            if(p.body.contains("[")||p.body.contains("]")||p.body.contains("_n")
                ||p.body.contains("_N")&&!(d.n.lo>=2&&Rx.matches(p.body,"assert\\s+_N\\s*==\\s*\\d+")))return false;
            if(!p.command.equals("assert")&&!Rx.matches(p.body,"(?:drop|keep)\\s+if\\s+.+"))return false;
            // Either statement may use the abbreviation. Function names
            // such as mi() do not refer to the column named miles.
            java.util.regex.Matcher words=WORD.matcher(p.body);
            while(words.find()){
                if(words.end()<p.body.length()&&p.body.charAt(words.end())=='(')continue;
                if(alias(words.group(),input)||alias(words.group(),alt))return false;
            }
        }
        return false;
    }
    /** Find both a measured and a missing input consistent with the
     * restrictions on two independently loaded fields. Never invent the
     * contents of a field calculated by the script. */
    private static boolean possible(Table d,Table.View v,String input,int code,String alt,double pass){
        if(d.n.hi<2||!d.filed(input)||!d.filed(alt)||d.ours||d.load<0||d.truths.all.size()>32)return false;
        int flag=pass==0?1:0;
        if(v.value(alt).meet(Range.at(flag)).empty()||v.bars(alt,flag))return false;
        String gaps=d.simple?".":".abcdefghijklmnopqrstuvwxyz";
        for(var fact:d.truths.all.entrySet()){
            Table.Atom a=fact.getValue();
            if(!a.names.contains(input)&&!a.names.contains(alt))continue;
            if(!Boolean.valueOf(a.truth).equals(accepts(a.e,input,(char)0,code,alt,flag)))return false;
            StringBuilder open=new StringBuilder();
            for(int i=0;i<gaps.length();i++){
                char g=gaps.charAt(i);
                if(Boolean.valueOf(a.truth).equals(accepts(a.e,input,g,code,alt,flag)))open.append(g);
            }
            if(open.length()==0)return false;
            gaps=open.toString();
        }
        return true;
    }
    /** Read the unrestricted incoming view before replacing the source.
     * The shared parse contains syntax only. No data-dependent answer lives there. */
    static String beforeFill(java.util.List<Checks.Item> items,int at,String input,Table.View v,Table d,java.util.Map<String,double[]> rows){
        Checks.Item rec=items.get(at-1),fill=items.get(at),flag=items.get(at+1);
        if(rec.foreign||fill.foreign||flag.foreign||rec.key.length()>512||fill.key.length()>512||flag.key.length()>512)return null;
        Checks.Parsed p=rec.syntax(),q=fill.syntax(),r=flag.syntax();
        if(!q.command.equals("replace")||!q.head.isBlank()||q.braces||q.macro)return null;
        Screen t=screen(p,r);
        if(t==null||!t.bare||t.other==null||!input.equals(t.source)||!recodeRoute(rec,flag,t.column,input))return null;
        Guards.Assignment a=assignment(q);
        if(a==null||!a.target.equals(input)||!missing(a.where(),input)||Checks.topComma(a.value)>=0)return null;
        Expression k=a.result();
        if(k.kind!=NUMBER&&!(k.kind==NEGATE&&k.parts.get(0).kind==NUMBER)
            ||!Rx.matches(a.value.substring(k.open,k.shut),"-?\\d{1,3}")||k.value()< -127||k.value()>100)return null;
        int side=t.other.parts.get(0).kind==NAME?0:1;
        String alt=t.other.parts.get(side).text;
        if(!Double.isFinite(t.other.parts.get(1-side).value()))return null;
        if(input.startsWith(alt)||alt.startsWith(input)||t.column.startsWith(alt)||alt.startsWith(t.column)
            ||r.note.assign().target.equals(alt)||!d.has(alt))return null;
        Table.Val z=v.val(t.column);
        if(z==null||z.stood.size()!=1||!d.has(input))return null;
        Table.Stood o=z.stood.get(0);
        if(!o.text.equals(input)||!o.at.containsKey(input)||o.at.get(input)!=d.stamp(input)
            ||!o.value.point()||!Double.isFinite(o.besides)||o.value.lo!=Math.rint(o.value.lo)
            ||o.value.lo< -127||o.value.lo>100||v.miss(input)!=Range.OPEN)return null;
        int code=(int)o.value.lo;
        if(!unchanged(p.note.recode().group(2),code,t.cut)||independent(flag,t.column,input,v))return null;
        if(d.closed||d.lay!=null){
            // A marginal range does not establish that either cohort still
            // needs this comparison after the independent route is evaluated.
            double[] values=rows.get(input),other=rows.get(alt);
            if(values==null||other==null||values.length!=other.length)return null;
            boolean observed=false,absent=false;
            double pass=t.other.parts.get(1-side).value();
            for(int j=0;j<values.length;j++)if(other[j]!=pass){
                observed|=values[j]==code;
                absent|=Double.isNaN(values[j]);
            }
            if(!observed||!absent)return null;
        }else if(!restricted(items,at-1,input,alt,d)||!possible(d,v,input,code,alt,t.other.parts.get(1-side).value()))return null;
        Table.View no=v.with(t.other,false);
        Expression measured=Expression.all(input+"=="+code);
        if(no.miss(input)!=Range.OPEN||no.value(input).meet(Range.at(code)).empty()||no.bars(input,code)
            ||measured==null||Boolean.FALSE.equals(no.every(measured))||decided(v,input,measured,t.other))return null;
        return o.src;
    }
    /** Run after syntax replay, never as a generic standing guard. */
    static void afterFill(Checks c,Checks.Item item){
        if(c.at()<2||item.key.length()>512||item.key.indexOf('|')<0)return;
        Checks.Parsed fill=plain(c,-1);
        if(fill==null||!fill.command.equals("replace"))return;
        Screen t=screen(plain(c,-2),plain(c,0));
        if(t==null||!t.bare||t.other==null||c.unknown("masked category "+t.column)!=Range.NEVER)return;
        int base=item.pos+item.syntax().skip+item.syntax().note.assign().from;
        c.warn(base+t.cut.open,base+t.cut.shut,"MISS","Check the category assigned before replacement",
            "A measured "+t.source+" and an earlier missing value can give the same passing "+t.column+
            ". If both should qualify, keep the rule. Otherwise save the original "+t.source+
            " before replacing it. Require a measurement only for this comparison. Keep the other route independent.","");
    }
    static boolean screened(Checks c,String v){
        Screen t=screen(c);
        return t!=null&&t.other!=null&&t.column.equals(v);
    }
    private static Finding screened(Checks c,Document doc,Checks.Item item,Finding f,Guards.Assignment a,Checks.Parsed p){
        Screen t=screen(c);
        if(t==null||t.other==null&&t.need.equals(t.source))return f;
        int base=item.pos+p.skip+a.from,start=base+t.cut.open,end=base+t.cut.shut;
        if(start<f.start||end>f.end||end<=start||doc.line(start)!=f.line||doc.line(end-1)!=f.line)return f;
        String measured=t.source+", "+t.column;
        if(t.bare){
            String part=doc.text.substring(start,end);
            boolean both=false;
            var rule=Guards.RULE.matcher(plain(c,-1).note.recode().group(2));
            while(rule.find())if(rule.group(1)!=null&&rule.group(1).strip().equals("missing")){
                String out=rule.group(2).strip();
                if(!Rx.matches(out,"-?\\d{1,3}"))return f;
                double value=Integer.parseInt(out);
                both=value>limit(t.cut)||value==limit(t.cut)&&t.cut.text.length()==2;
            }
            String required=both?measured:t.column;
            String advice="An observed "+t.source+" can become a missing "+t.column+" and pass this test."+
                (both?" The recode also assigns a qualifying number to missing inputs.":"")+
                " Count zero for missing values of "+required+" or leave "+a.target+" missing when the other test is false. "+
                branchPolicy(required,a.value.substring(t.other.open,t.other.shut))+" Select positives with if "+a.target+"==1.";
            return new Finding(f.line,start,end,f.level,f.code,"Check "+t.column+" after recoding",advice,
                "("+part+" & !missing("+required+"))");
        }
        String positive=t.other==null?null:a.value.substring(t.other.open,t.other.shut);
        String detail=(t.need.equals(t.source)?
            "The recode can give "+t.column+" a qualifying number when "+t.source+" is missing. Checking "+t.column+" alone still accepts that number.":
            "The recode can turn an observed "+t.source+" into a missing "+t.column+". That missing value passes the cutoff even with the input guard.")+
            " For a measured comparison, keep your existing check and test "+t.need+" too."+
            " Record zero for missing values of "+t.need+" or leave "+a.target+" unassigned when no other test decides it. "+
            (positive==null?"The suggested edit gives zero when either value is missing. To exclude those rows from the mean, qualify the assignment with if !missing("+measured+").":
                branchPolicy(measured,positive))+" Select positives with if "+a.target+"==1.";
        String edit=doc.text.substring(start,end)+" & !missing("+t.need+")";
        return new Finding(f.line,start,end,f.level,f.code,"Check "+t.need+" on the recoded threshold",detail,edit);
    }
    /** A recode can assign a number to the missing input AND mark an
     * observed sentinel as missing. In that case neither guard suffices
     * alone. Require proof of finite outputs to omit the result guard. */
    static boolean finiteOutputs(Checks.Parsed previous){
        var rec=previous.note.recode();
        if(rec==null)return false;
        String rules=rec.group(2);
        var rule=Guards.RULE.matcher(rules);
        int last=0;boolean missing=false;
        while(rule.find()){
            if(rule.group(1)==null||!rules.substring(last,rule.start()).isBlank()
                ||!Rx.matches(rule.group(2).strip(),"-?\\d{1,3}"))return false;
            missing|=rule.group(1).strip().equals("missing");
            last=rule.end();
        }
        return missing&&rules.substring(last).isBlank();
    }
    /** The or can be in a separate qualifier or in the generated flag.
     * Use the ordinary threshold checks only for these bounded dependencies. */
    static boolean direct(Checks c,Expression given,Expression where,Expression.Risk risk){
        Checks.Parsed current=plain(c,0);
        if(current==null||!current.command.equals("generate"))return false;
        String v=risk.name;
        if(where==null&&alternative(given,v)!=null&&c.at()>0&&plain(c,-1)!=null
            &&plain(c,-1).command.equals("recode")&&recodeRoute(c.items().get(c.at()-1),c.items().get(c.at()),v,c.stands(v)))return true;
        Guards.Assignment prior=assignment(plain(c,-1));
        if(prior==null||!prior.target.equals(v)||plain(c,-1).command.equals("egen"))
            return high(given)&&field(given).equals(v)&&risk.from==given.from&&risk.to==given.to
                &&(where==null||!where.mentions(v))&&scale(c,v)!=null;
        if(where==null&&alternative(given,v)!=null)return stage(c,-1,prior,true)!=null;
        if(!high(given)||!field(given).equals(v)||risk.from!=given.from||risk.to!=given.to)return false;
        if(where!=null&&where.mentions(v))return false;
        if(where==null&&stage(c,-1,prior,true)!=null)return true;
        if(prior.some())return false;
        Expression made=prior.result();
        if(made.kind!=QUOTIENT)return !capped(c,made,given).isEmpty();
        Expression top=made.parts.get(0),bottom=made.parts.get(1);
        return scale(c,v)!=null||top.kind==NAME&&!fallback(c,top.text).isEmpty();
    }
    private static Finding follow(Checks c,Document doc,Guards.Assignment a,Finding f){
        Guards.Assignment next=assignment(plain(c,1));
        if(next==null||next.some()||!plain(c,1).command.equals("generate"))return f;
        Expression other=alternative(next.result(),a.target);
        if(other==null&&(!high(next.result())||!field(next.result()).equals(a.target)))return f;
        String unknown=stage(c,0,a,false);
        if(unknown==null||!f.fix.contains("!missing("+unknown+")"))return f;
        int line=doc.line(c.items().get(c.at()+1).pos);
        String guard="!missing("+a.target+")";
        String route=other==null?"":next.value.substring(other.open,other.shut)+" | ";
        return change(f,"Rescan line "+line+" after this guard. Missing "+a.target+" can still pass",
            f.detail+" After this edit, "+a.target+" can be missing. Rescan line "+line+
            " because its comparison treats that as true. Add & "+guard+" to that comparison for a zero, or if "+
            route+guard+" to the assignment to leave only undecided values of "+next.target+" missing."+
            (other==null?"":" Keep the independent alternative even when "+a.target+" is missing."),f.fix);
    }
    /** Which fallback can be read directly before a division? Stop at any
     * unknown operation or a possible abbreviated write to the numerator. */
    private static String fallback(Checks c,String numerator){
        for(int i=2;i<=6;i++){
            Checks.Parsed p=plain(c,-i);
            if(p==null)return "";
            if(p.command.equals("summarize"))continue;
            Guards.Assignment a=assignment(p);
            if(a==null)return "";
            if(!a.target.equals(numerator)){
                if(p.command.equals("replace")&&numerator.startsWith(a.target))return "";
                continue;
            }
            Expression e=a.result();
            if(p.command.equals("replace")&&number(e,0)&&missing(a.where(),numerator))return "fill";
            if(!a.some()&&!p.command.equals("egen")&&call(e,"max",2)
                &&(number(e.parts.get(0),0)&&e.parts.get(1).kind==NAME
                  ||number(e.parts.get(1),0)&&e.parts.get(0).kind==NAME))return "floor";
            return "";
        }
        return "";
    }
    /** An explicit zero fill before a share of the same total or maximum
     * supports a zero-flag example. Keep the usual missing flag elsewhere. */
    private static boolean aggregate(Checks c,String x,Expression divisor){
        Checks.Parsed p=plain(c,-2);
        if(p==null)return false;
        if(p.command.equals("summarize")&&call(divisor,"r",1)){
            String stat=divisor.parts.get(0).text;
            return (stat.equals("sum")||stat.equals("max")||stat.equals("mean"))
                &&p.body.substring(p.name.length()).strip().equals(x);
        }
        Guards.Assignment a=assignment(p);
        if(a==null||a.some()||!p.command.equals("egen")||!name(divisor,a.target))return false;
        Expression e=a.result();
        return (call(e,"total",1)||call(e,"max",1)||call(e,"mean",1))&&name(e.parts.get(0),x);
    }
    private static boolean binaryFlag(Expression e){
        return call(e,"cond",3)&&number(e.parts.get(1),1)&&number(e.parts.get(2),0);
    }
    private static final class Scale {
        final Guards.Assignment ratio;
        final String other;
        final double factor;
        final boolean precise;
        Scale(Guards.Assignment ratio,String other,double factor,boolean precise){
            this.ratio=ratio;this.other=other;this.factor=factor;this.precise=precise;
        }
        /** With the other input absent, the stored double numerator is the
         * divisor itself. Undefined results cannot pass a full result guard.
         * Integral scaling does not lose a subnormal product to underflow.
         * Allow for both binary64 operations unless scaling is exact. */
        boolean excluded(Expression test){
            if(!precise||factor<1||factor>0x1p53||factor!=Math.rint(factor))return false;
            Expression literal=test.parts.get(test.text.startsWith(">")?1:0);
            if(literal.text.indexOf('(')>=0||!Double.isFinite(limit(test)))return false;
            double top=Long.bitCount((long)factor)==1?factor:factor+4*Math.ulp(factor);
            return top<limit(test)||top==limit(test)&&test.text.length()==1;
        }
    }
    /** Follow the same column through two plain writes. Other generated
     * comparisons add flags only. Never step over a possible mutation. */
    private static Scale scale(Checks c,String v){
        Guards.Assignment ratio=null;
        java.util.Set<String> flags=null;
        for(int i=1;i<=10;i++){
            Checks.Parsed p=plain(c,-i);
            Guards.Assignment a=assignment(p);
            if(a==null||Checks.topComma(a.value)>=0)return null;
            Expression e=a.result();
            if(!a.target.equals(v)){
                if(!p.command.equals("generate"))return null;
                if(binaryFlag(e))e=e.parts.get(0);
                if(e.kind!=COMPARE&&(e.kind!=AND||e.parts.size()!=2
                    ||e.parts.get(0).kind!=COMPARE&&e.parts.get(1).kind!=COMPARE))return null;
                if(flags==null)flags=new java.util.HashSet<>();
                if(!flags.add(a.target))return null;
                continue;
            }
            if(a.some())return null;
            if(ratio==null){
                if(!p.command.equals("replace")||e.kind!=QUOTIENT)return null;
                ratio=a;continue;
            }
            if(!p.command.equals("generate")||!call(e,"max",2)
                ||!(a.type.isEmpty()||a.type.equals("double")||a.type.equals("float")))return null;
            Expression top=ratio.result().parts.get(0),bottom=ratio.result().parts.get(1);
            if(bottom.kind!=NAME||name(bottom,v))return null;
            double factor=1;
            if(top.kind==PRODUCT){
                int j=top.parts.get(0).kind==NUMBER?0:1;
                Expression k=top.parts.get(j);
                if(k.kind!=NUMBER||k.text.indexOf('(')>=0||!(k.value()>0)||k.value()>8.9e307)return null;
                factor=k.value();top=top.parts.get(1-j);
            }
            Expression x=e.parts.get(0),y=e.parts.get(1);
            if(!name(top,v)||x.kind!=NAME||y.kind!=NAME||x.text.equals(y.text)||name(x,v)||name(y,v)
                ||flags!=null&&(flags.contains(x.text)||flags.contains(y.text))
                ||!name(x,bottom.text)&&!name(y,bottom.text))return null;
            return new Scale(ratio,name(x,bottom.text)?y.text:x.text,factor,a.type.equals("double"));
        }
        return null;
    }
    /** An immediately following, unconditional command may already clear
     * every undefined ratio. Do not offer an edit that repeats its work. */
    private static boolean clearsUndefined(Checks c,String target,String v){
        Checks.Parsed p=plain(c,1);
        Guards.Assignment next=assignment(p);
        if(next==null||!p.command.equals("replace")||!next.target.equals(target)
            ||next.result().kind!=MISSING||Checks.topComma(next.value)>=0)return false;
        Expression condition=next.where();
        if(condition==null||condition.kind!=CALL
            ||!condition.text.equals("mi")&&!condition.text.equals("missing"))return false;
        boolean mentioned=false;
        for(Expression arg:condition.parts){
            if(arg.kind!=NAME)return false;
            mentioned|=arg.text.equals(v);
        }
        return mentioned;
    }
    /** Admit only an explicit test of this result, including extended codes. */
    private static boolean resultGuard(Expression e,String v){
        if(e==null)return false;
        if(e.kind==NOT)return missing(e.parts.get(0),v);
        if(e.kind!=COMPARE||!(e.text.equals("<")||e.text.equals(">")))return false;
        int j=e.text.equals("<")?0:1;
        Expression dot=e.parts.get(1-j);
        return name(e.parts.get(j),v)&&dot.kind==MISSING&&dot.text.equals(".");
    }
    static String measuredName(Expression guard){
        if(guard==null)return null;
        java.util.Set<String> fields=new java.util.HashSet<>();
        guard.names(fields);
        if(fields.size()!=1)return null;
        String name=fields.iterator().next();
        return resultGuard(guard,name)?name:null;
    }
    /** A saved copy can still describe which inputs were observed when
     * recoding, even after the original column has been filled. */
    static boolean savedCategory(Checks c,String v){
        Checks.Parsed p=plain(c,0);
        Guards.Assignment a=assignment(p);
        if(a==null||!p.command.equals("generate")||a.target.equals(v))return false;
        Expression test=a.result(),gate=a.where();
        if(gate==null&&test.kind==AND&&test.parts.size()==2){
            int i=high(test.parts.get(0))?0:1;
            gate=test.parts.get(1-i);
            test=test.parts.get(i);
        }
        if(!high(test)||!field(test).equals(v)||gate==null)return false;
        // Other eligibility terms can further restrict this sample. Require
        // the source guard on every route and track any result guard separately.
        java.util.Set<String> measured=new java.util.LinkedHashSet<>();
        if(gate.kind==AND&&gate.parts.size()>8)return false;
        for(Expression term:gate.kind==AND?gate.parts:java.util.List.of(gate)){
            if(term.kind==NOT){
                Expression call=term.parts.get(0);
                if(call.kind==CALL&&(call.text.equals("missing")||call.text.equals("mi")))
                    for(Expression arg:call.parts)if(arg.kind==NAME)measured.add(arg.text);
            }else{
                String name=measuredName(term);
                if(name!=null)measured.add(name);
            }
        }
        if(measured.size()>8)return false;
        boolean both=measured.remove(v);
        for(String backup:measured)
            if(!backup.equals(a.target)&&SelectionChecks.savedCategory(c,v,backup,both))return true;
        return false;
    }
    private static Expression guardedCut(Guards.Assignment a,String v){
        Expression e=a.result();
        if(binaryFlag(e))e=e.parts.get(0);
        if(e.kind==AND&&e.parts.size()==2&&!a.some()){
            int j=high(e.parts.get(0))?0:1;
            if(!resultGuard(e.parts.get(1-j),v))return null;
            e=e.parts.get(j);
        }else if(!resultGuard(a.where(),v))return null;
        return high(e)&&field(e).equals(v)?e:null;
    }
    /** Only the intact source already identified by Values can be discharged. */
    static boolean excludedScale(Checks c,String v,String source){
        Checks.Parsed p=plain(c,0);
        Guards.Assignment a=assignment(p);
        if(a==null||!p.command.equals("generate")||a.target.equals(v)||Checks.topComma(a.value)>=0)return false;
        Expression test=guardedCut(a,v);
        if(test==null)return false;
        Scale scaled=scale(c,v);
        return scaled!=null&&scaled.other.equals(source)&&!a.target.equals(source)&&scaled.excluded(test);
    }
    /** For a positive cap that can pass this cutoff, check both the
     * measured input and the logarithm. Neither check implies the other. */
    private static String capped(Checks c,Expression e,Expression test){
        if((!call(e,"ln",1)&&!call(e,"log",1))||e.parts.get(0).kind!=NAME)return "";
        Guards.Assignment a=assignment(plain(c,-2));
        if(a==null||a.some()||!plain(c,-2).command.equals("generate")||!a.target.equals(e.parts.get(0).text)
            ||!call(a.result(),"min",2))return "";
        Expression x=a.result().parts.get(0),k=a.result().parts.get(1);
        if(k.kind==NAME){Expression swap=x;x=k;k=swap;}
        if(x.kind!=NAME||k.kind!=NUMBER||!(k.value()>0))return "";
        double cutoff=limit(test),log=Math.log(k.value());
        return log>cutoff||log==cutoff&&test.text.length()==2?x.text:"";
    }
    /** Preserve a true override and any zero already settled by an outer condition. */
    static String branchPolicy(String v,String decided){
        String text="Adding & !missing("+v+") on this branch gives zero for an undecided flag and keeps independent positives. ";
        if(decided==null||decided.length()>120)return text+
            "To leave them missing, assign the flag only when "+v+" is measured or the other tests decide it.";
        return text+"To leave those flags missing instead, add if "+decided+" | !missing("+v+") to the original assignment. This leaves those rows out of the mean.";
    }
    private static boolean returnedSum(Expression e){
        return call(e,"r",1)&&name(e.parts.get(0),"sum");
    }
    /** Explain a directly observed share without changing its storage or eligibility policy. */
    private static Finding share(Checks c,Guards.Assignment a,Finding f){
        Expression condition=a.result();
        if(a.some()||!high(condition)&&condition.kind!=OR)return f;
        Checks.Parsed before=plain(c,-1);
        Guards.Assignment ratio=assignment(before);
        if(ratio==null||!before.command.equals("generate")||ratio.where()==null||ratio.result().kind!=QUOTIENT)return f;
        Expression top=ratio.result().parts.get(0),denominator=ratio.result().parts.get(1),selected=ratio.where();
        boolean returned=returnedSum(denominator);
        if(top.kind!=NAME||(!returned&&denominator.kind!=NAME)||selected.kind!=COMPARE)return f;
        int i=number(selected.parts.get(0),0)?1:0;
        Expression subject=selected.parts.get(i);
        boolean same=returned?returnedSum(subject):name(subject,denominator.text);
        boolean nonzero=selected.text.equals("!=");
        if(!same||!number(selected.parts.get(1-i),0)
            ||!nonzero&&!selected.text.equals(i==0?">":"<"))return f;
        Expression other=alternative(condition,ratio.target);
        Expression test=condition;
        if(other!=null)test=condition.parts.get(condition.parts.get(0)==other?1:0);
        if(!high(test)||!field(test).equals(ratio.target))return f;
        int base=c.items().get(c.at()).pos+plain(c,0).skip+a.from;
        if(f.start>base+test.from||f.end<base+test.to)return f;
        if(returned){
            // Only the adjacent, unqualified summary of the same variable can supply this r(sum).
            if(other==null||!aggregate(c,top.text,denominator))return f;
        }else{
            Checks.Parsed calc=plain(c,-2);
            Guards.Assignment total=assignment(calc);
            if(total==null||!calc.command.equals("egen")||total.some()||!total.target.equals(denominator.text)
                ||!call(total.result(),"total",1)||!name(total.result().parts.get(0),top.text))return f;
        }
        String v=ratio.target;
        String detail=(nonzero?
            "Even with complete inputs, amounts can cancel to zero. The nonzero condition then leaves ":
            "Even with complete inputs, amounts can cancel or sum to a negative value. The positive-total condition then leaves ")+
            v+" missing. Missing values pass the cutoff. "+
            (other!=null?branchPolicy(v,a.value.substring(other.open,other.shut)):
             "A qualifier leaves the flag missing and excludes it from the mean. Use & !missing("+v+") in the comparison for a zero instead.");
        double cutoff=limit(test);
        if((ratio.type.isEmpty()||ratio.type.equals("float"))&&Math.abs(cutoff)<=1&&cutoff!=(double)(float)cutoff)
            detail+=" At the boundary, float storage can round the share across the cutoff. Check the original ratio in double precision.";
        return change(f,"Check the share when the total is "+(nonzero?"zero":"zero or negative"),detail,f.fix);
    }
    /** A single direct recode with finite category outputs. The preceding
     * source must still be the one that Values traced through this cutoff. */
    private static Finding categoryFlag(Checks c,Document doc,Finding f,Guards.Assignment a,
                                        Expression test,String v,int base){
        Checks.Parsed prev=plain(c,-1);
        if(prev==null||!prev.command.equals("recode")||a.type.startsWith("str")||f.fix.isEmpty()
            ||a.target.equals(v)||Checks.topComma(a.value)>=0)return f;
        Expression rhs=a.result();
        if((rhs!=test||a.some())&&guardedCut(a,v)!=test)return f;
        int end=a.some()?a.at()+a.where().shut:rhs.shut;
        if(f.start!=base+rhs.open||f.end!=base+end||!a.value.substring(end).isBlank())return f;
        String original=doc.text.substring(f.start,f.end);
        if(original.contains("/*")||original.indexOf('\n')>=0)return f;
        var rec=prev.note.recode();
        if(rec==null||rec.group(3)==null)return f;
        var to=Checks.IND.matcher(rec.group(3).strip());
        String input=rec.group(1).strip();
        if(!to.matches()||!v.equals(to.group(1))||input.equals(v)||a.target.equals(input))return f;
        boolean traced=input.equals(c.stands(v));
        // Even without a second passing category, a guard on the result
        // alone cannot resolve an existing warning when a missing input
        // is assigned a passing number. Do not add a new finding here.
        if(!traced&&(rhs!=test||a.some()||!prev.head.isBlank()||!Rx.matches(input,"[A-Za-z_]\\w*")
            ||!f.fix.equals(original+" if !missing("+v+")")||c.unknown("recode input "+input)==Range.NEVER))return f;
        String rules=rec.group(2),code=null;
        var rule=Guards.RULE.matcher(rules);
        int last=0;boolean ordinary=false,upper=false,qualifies=false,gap=false;
        double cutoff=limit(test);
        if(!Double.isFinite(cutoff))return f;
        while(rule.find()){
            if(rule.group(1)==null||!rules.substring(last,rule.start()).isBlank())return f;
            last=rule.end();
            String from=rule.group(1).strip(),out=rule.group(2).strip();
            if(Rx.matches(out,"\\.[a-z]?")&&Rx.matches(from,"(?:min|-?\\d+)(?:\\s*/\\s*(?:max|-?\\d+))?")){
                gap=true;ordinary=true;upper|=from.endsWith("max");continue;
            }
            if(!Rx.matches(out,"-?\\d{1,3}"))return f;
            int value=Integer.parseInt(out);
            if(from.equals("missing")&&(value < -127||value>100))return f;
            boolean passes=value>cutoff||value==cutoff&&test.text.length()==2;
            if(from.equals("missing")){
                if(code!=null||!passes)return f;
                code=out;
            }else{
                if(!Rx.matches(from,"(?:min|-?\\d+)(?:\\s*/\\s*(?:max|-?\\d+))?"))return f;
                ordinary=true;upper|=from.endsWith("max");qualifies|=passes;
            }
        }
        if(code==null||!ordinary||!rules.substring(last).isBlank()||(traced?upper&&!qualifies:!gap))return f;
        String cut=doc.text.substring(base+test.open,base+test.shut);
        if(gap&&c.unknown("recode result "+v)==Range.NEVER)gap=false;
        String needed=gap?input+", "+v:input;
        String zero=cut+" & !missing("+needed+")",unknown=cut+" if !missing("+needed+")";
        boolean inline=!a.some()&&c.at()+1==c.items().size()||truthConsumer(c,a.target);
        String detail="The recode assigns "+code+" to "+v+" when "+input+" is missing."+
            (traced?" This finite code and observed values can both pass.":" This finite code passes the test. Check whether that is intended.")+
            (upper?"":" Values above the listed ranges stay unchanged.")+
            (rhs!=test||a.some()?" Checking "+v+" for missing values still admits "+code+".":"")+
            (gap?" The recode can also make "+v+" missing for an observed "+input+".":"")+
            " Record zero for missing values of "+needed+" or leave "+a.target+" missing. "+
            zero+" includes those zeros in the mean. "+unknown+" excludes those rows from the mean. "+
            "A condition such as if "+a.target+" treats missing as true. Use if "+a.target+"==1 for positives.";
        return change(f,inline?"To count unknowns as zero, check "+input:"For a mean over measured "+input+", leave unknowns missing",
            detail,inline?zero:unknown);
    }
    /** Parentheses and logical operators still take a bare flag as a
     * truth value. An explicit comparison, function or subscript does not. */
    private static boolean truthTerm(Expression e,String flag){
        if(name(e,flag))return true;
        if(e.kind==AND||e.kind==OR||e.kind==NOT)
            for(Expression part:e.parts)if(truthTerm(part,flag))return true;
        return false;
    }
    /** Look through simple reports that never use the flag. Stop at its
     * first use or any command that could change it. */
    private static boolean truthConsumer(Checks c,String flag){
        for(int at=1;at<=8;at++){
            Checks.Parsed p=plain(c,at);
            if(p==null)return false;
            for(Expression test:p.note.tests())if(truthTerm(test,flag))return true;
            switch(p.command){
            case "list":case "display":case "summarize":case "describe":case "count":
                if(Rx.matches(p.body,"(?s).*\\b"+flag+"\\b.*"))return false;
                break;
            default:return false;
            }
        }
        return false;
    }
    /** An immediately preceding merge can affect row coverage. Avoid
     * guessing which file supplied the column or why a row is missing. */
    private static boolean afterMerge(Checks c){
        int i=c.at()-1;
        Checks.Parsed p=plain(c,-1);
        if(p!=null&&p.command.equals("drop")&&p.body.substring(p.name.length()).strip().equals("_merge"))i--;
        if(i<0)return false;
        Checks.Item item=c.items().get(i);
        return !item.foreign&&item.syntax().command.equals("merge");
    }
    /** A high comparison AND (measured OR exempt) can intentionally
     * accept an unknown value. Preserve the measured rows and explain
     * exactly which verdict the existing qualifier changes. */
    private static Finding exception(Guards.Assignment a,Finding f){
        Expression e=a.result();
        if(a.some()||e.kind!=AND||e.parts.size()!=2||f.fix.isEmpty()||!f.code.equals("MISS"))return f;
        int i=high(e.parts.get(0))?0:1;
        Expression cut=e.parts.get(i),gate=e.parts.get(1-i);
        if(!high(cut)||gate.kind!=OR||gate.parts.size()!=2)return f;
        String input=field(cut);
        if(!f.fix.contains(" if !(")||!f.fix.contains("missing("+input+")"))return f;
        int j=resultGuard(gate.parts.get(0),input)?0:1;
        if(!resultGuard(gate.parts.get(j),input))return f;
        Expression other=gate.parts.get(1-j);
        if(other.kind!=COMPARE||!other.text.equals("=="))return f;
        Expression key=other.parts.get(0),value=other.parts.get(1);
        if(key.kind==NUMBER){Expression swap=key;key=value;value=swap;}
        if(key.kind!=NAME||key.text.equals(input)||value.kind!=NUMBER)return f;
        String exempt=a.value.substring(other.open,other.shut);
        String detail="A missing "+input+" passes the cutoff when "+exempt+" is true. "+
            "If that exception is intentional, keep the decision. The suggested qualifier instead leaves "+
            a.target+" missing on those rows. It keeps zero for other missing inputs and preserves measured decisions. "+
            "An unassigned flag is left out of its mean. Select only positives with if "+a.target+"==1.";
        return change(f,"Only if "+exempt+" should not admit missing "+input,detail,f.fix);
    }
    /** In a cutoff OR a flag, a missing flag takes the second branch.
     * Repeating that bare flag in an if qualifier would also admit the row.
     * Revisit this even when a qualifier has removed the cutoff warning. */
    static void indicator(Checks c,Document doc,Checks.Item item,java.util.List<Finding> out,int first){
        Checks.Parsed p=plain(c,0);
        Guards.Assignment a=assignment(p);
        if(a==null||item.inProgram||a.type.startsWith("str"))return;
        Expression rhs=a.result(),where=a.where();
        if(rhs.kind!=OR||rhs.parts.size()!=2)return;
        Expression cut=rhs.parts.get(0),other=rhs.parts.get(1);
        if(!high(cut)){Expression swap=other;other=cut;cut=swap;}
        if(!high(cut))return;
        String score=field(cut);
        boolean bare=other.kind==NAME;
        if(!bare&&(other.kind!=COMPARE||!other.text.equals("==")
            ||other.parts.get(0).kind!=NAME||!number(other.parts.get(1),1)))return;
        String flag=bare?other.text:other.parts.get(0).text;
        if(flag.equals(score)||flag.equals(a.target)||flag.startsWith("_")
            ||where!=null&&where.decides(flag,false,c.guards.own))return;
        Expression gate=null;
        if(where!=null&&where.kind==OR&&where.parts.size()==2){
            for(int i=0;i<2;i++){
                Expression part=where.parts.get(i);
                if(part.kind==NOT&&missing(part.parts.get(0),score))gate=where.parts.get(1-i);
            }
        }
        boolean repeated=gate!=null&&name(gate,flag);
        if(!bare&&!repeated)return;
        int base=item.pos+p.skip+a.from,existing=-1;
        for(int j=first;j<out.size();j++){
            Finding f=out.get(j);
            if(!f.code.equals("MISS")||existing>=0||f.start>base+cut.from||f.end<base+cut.to)return;
            existing=j;
        }
        int seen=c.unknown("flag gap "+flag);
        if(seen>Range.VOID){
            if(existing<0&&!repeated||!c.origin.raw(flag)||c.guards.likely.test(flag)
                ||c.unknown(flag)<=Range.RARE||c.guards.named(flag)&&!c.column(flag))return;
        }
        // Replace the entire expression and qualifier together only on a
        // plain line with no other eligibility restriction or masked text.
        int start=base+rhs.open,end=base+(where==null?rhs.shut:a.at()+where.shut);
        boolean bit=seen==Range.NEVER||!bare;
        boolean whole=where==null||repeated||gate!=null&&gate.kind==COMPARE&&gate.text.equals("==")
            &&name(gate.parts.get(0),flag)&&number(gate.parts.get(1),1);
        String fix="",yes=flag+"==1",known="!missing("+score+")";
        if(bit&&whole&&end<=doc.text.length()&&doc.line(start)==doc.line(end-1)
            &&doc.text.regionMatches(base,a.value,0,end-base)){
            String test=a.value.substring(cut.open,cut.shut);
            fix=(cut.from<other.from?test+" | "+yes:yes+" | "+test)+" if "+yes+" | "+known;
        }
        String detail="Stata treats "+flag+" alone as true for every nonzero value, including . and .a through .z. "+
            "If 1 confirms the override, use "+yes+" in the test"+(whole?" and in the qualifier":"")+". "+
            (bit?"":"If any recorded nonzero value qualifies, use !missing("+flag+") & "+flag+"!=0 in both places. ")+
            (whole?"With a 0/1 flag, if "+yes+" | "+known+" keeps confirmed overrides and leaves "+a.target+
                " missing for other rows without "+score+". Coding them as zero changes the denominator. ":
                "Keep the existing row restriction. Check whether a missing "+score+" should qualify when there is no override. ")+
            "Select positives with if "+a.target+"==1.";
        if(existing>=0)out.remove(existing);
        c.warn(start,end,existing>=0?"MISS":"BARE","A missing "+flag+" counts as true",detail,fix);
    }
    static Finding refine(Checks c,Document doc,Checks.Item item,Finding f){
        Checks.Parsed p=plain(c,0);
        Guards.Assignment a=assignment(p);
        if(a==null)return f;
        Finding later=follow(c,doc,a,f);
        if(later!=f||!p.command.equals("generate"))return later;
        Finding exempt=exception(a,f);
        if(exempt!=f)return exempt;
        Finding denominator=share(c,a,f);
        if(denominator!=f)return denominator;
        Expression rhs=a.result(),condition=rhs;
        if((rhs.kind==AND||rhs.kind==OR)&&c.at()>0&&plain(c,-1)!=null&&plain(c,-1).command.equals("recode")){
            Finding partial=screened(c,doc,item,f,a,p);
            if(partial!=f)return partial;
        }
        if(rhs.kind==OR&&c.at()>0&&!a.some()&&!f.fix.isEmpty()&&rhs.parts.size()==2
            &&plain(c,-1)!=null&&plain(c,-1).command.equals("recode")){
            Expression cut=rhs.parts.get(0);
            if(!high(cut))cut=rhs.parts.get(1);
            if(high(cut)){
                String v=field(cut),source=c.stands(v);
                int base=item.pos+p.skip+a.from,start=base+cut.from,end=base+cut.to;
                if(recodeRoute(c.items().get(c.at()-1),item,v,source)&&f.start<=start&&f.end>=end
                    &&!a.value.contains("/*")&&doc.line(start)==f.line&&doc.line(end-1)==f.line){
                    Expression other=alternative(rhs,v);
                    String positive=a.value.substring(other.open,other.shut);
                    boolean both=!finiteOutputs(plain(c,-1))&&c.unknown("recode result "+v)!=Range.NEVER;
                    String needed=both?source+", "+v:source;
                    String detail="The recode can turn an unknown "+source+" into a number that passes this test on "+v+"."+
                        (both?" Check the recoded result too. It can be missing for an observed input.":"")+
                        " Record zero for missing values of "+needed+" or leave "+a.target+" missing when the other branch is false. "+
                        branchPolicy(needed,positive)+
                        " Use if "+a.target+"==1 to select positives.";
                    return new Finding(f.line,start,end,f.level,f.code,"Check "+source+" on the recoded branch",detail,
                        "("+doc.text.substring(start,end)+" & !missing("+needed+"))");
                }
            }
        }
        boolean binary=binaryFlag(rhs);
        if(binary)condition=rhs.parts.get(0);
        Expression test=condition.kind==AND?condition.parts.get(0):condition;
        boolean reversed=condition.kind==AND&&condition.parts.size()==2&&!high(test)&&high(condition.parts.get(1));
        if(reversed)test=condition.parts.get(1);
        if(!high(test))return f;
        String v=field(test);
        int base=item.pos+p.skip+a.from,start=base+test.from,end=base+test.to;
        if(f.start>start||f.end<end)return f;
        if(!binary){
            Finding category=categoryFlag(c,doc,f,a,test,v,base);
            if(category!=f)return category;
        }
        if(!binary&&f.code.equals("MISS")&&f.fix.isEmpty()&&"".equals(c.stands(v))){
            String input=SelectionChecks.categoryInput(c,v);
            if(input!=null)return change(f,"Save which "+input+" values were observed",
                "For measured positives, save !missing("+input+") before recoding or filling. Keep that indicator unchanged. "+
                "A finite "+v+" can pass for a missing "+input+". Require the saved indicator and !missing("+v+
                ") when making "+a.target+". Keep any cohort restrictions and select "+a.target+"==1. "+
                "Leaving unknowns missing excludes them from the mean. Zero includes them.","");
        }
        if(!binary&&condition==test&&!a.some()&&f.start==start&&f.end==end
            &&f.fix.equals(doc.text.substring(start,end)+" if !missing("+v+")")
            &&afterMerge(c)&&c.stands(v)==null)
            return change(f,"Decide how to count missing "+v+" after the merge",
                f.detail+" Even matched rows can have missing values. Check the source data and the match status when available."+
                " The suggested qualifier leaves "+a.target+" missing and excludes that row from its mean."+
                " If an absent value should count as a negative, use & !missing("+v+") on this test instead."+
                " To select only positives, use if "+a.target+"==1.",f.fix);
        if(!binary&&condition==test&&c.inputGuard(v)==Table.InputGuard.MERGED)
            return change(f,"Check the input used to make "+v+" before the merge",
                "An earlier calculation can turn a missing input into a number that passes this test. "+
                "A matching key alone does not show that a column here holds that original input. "+
                "For a flag based on observed values, carry an indicator of observed inputs with "+v+
                " from the using file and check unmatched rows separately.","");
        Scale identity=scale(c,v);
        if(reversed&&(identity==null||guardedCut(a,v)==null))return f;
        Guards.Assignment prior=identity==null?assignment(plain(c,-1)):identity.ratio;
        if(prior==null||prior.some()||!prior.target.equals(v)||plain(c,-1).command.equals("egen"))return f;
        Expression made=prior.result();
        boolean safe=guarded(condition,v)||guarded(a.where(),v);
        if(condition!=test&&!safe){
            if(!binary||condition.parts.size()!=2)return f;
            Expression other=condition.parts.get(1);
            if(other.kind!=NOT)return f;
            Expression fn=other.parts.get(0);
            if(!(call(fn,"mi",1)||call(fn,"missing",1))||fn.parts.get(0).kind!=NAME)return f;
        }
        String title,detail,needs=v;
        boolean inline=false;
        if(made.kind==QUOTIENT){
            Expression top=made.parts.get(0),bottom=made.parts.get(1);
            boolean scaled=identity!=null;
            String how=scaled?"scale":top.kind==NAME?fallback(c,top.text):"";
            double cutoff=limit(test);
            if(how.isEmpty()||cutoff<0||!scaled&&cutoff==0&&test.text.length()!=1)return f;
            String rule=scaled?"max() can use the available input. A negative divisor reverses the order.":
                how.equals("floor")?"The zero floor gives a missing input a valid zero numerator.":
                "The earlier zero fill can give a valid zero numerator.";
            if(scaled&&!safe&&condition==test&&a.where()==null&&!identity.excluded(test)
                &&clearsUndefined(c,a.target,v))
                return change(f,"Check the fallback when "+identity.other+" is missing",
                    "The next command already clears "+a.target+" for missing "+v+
                    ". A separate decision remains. When "+identity.other+
                    " is missing, max() can still use the divisor. A nonzero divisor can give a ratio near "+
                    Double.toString(identity.factor)+". Keep that value if the fallback is intentional.","");
            if(safe&&scaled){
                if(guardedCut(a,v)==null||!identity.other.equals(c.stands(v)))return f;
                return change(f,"Review the fallback separately from the ratio guard",
                    "The guard already excludes undefined ratios. If "+identity.other+
                    " is missing, max() can use the divisor itself. For a nonzero divisor the ratio can be near "+
                    Double.toString(identity.factor)+". Check rounding at the cutoff. Keep the fallback if it is intentional.","");
            }
            if(safe)return change(f,"Review the fallback separately from the ratio guard",
                "The ratio guard already excludes undefined values from the high group. "+rule+
                " Check whether this fallback is intended before excluding any input.","");
            inline=binary||how.equals("fill")&&a.where()==null&&aggregate(c,top.text,bottom);
            title=inline?"Undefined ratio can pass. This guard gives a zero flag":
                "Undefined ratio can pass. This guard leaves the flag missing";
            detail="A zero or missing denominator makes "+v+" missing, which passes this comparison. "+rule+
                (a.where()!=null&&a.where().kind==COMPARE&&a.where().text.equals("!=")
                    &&a.where().parts.get(1).text.equals(".")?" A test against . alone admits extended codes such as .a.":"")+
                " Decide whether to record zero for missing values of "+v+" or leave the result missing."+
                " Use & !missing("+v+") in the test for zero. Qualifying the assignment with !missing("+v+") excludes undefined ratios from the flag mean."+
                (a.where()==null&&condition==test?"":" Review existing input restrictions separately. They can exclude a valid fallback.");
        }else{
            String source=capped(c,made,test);
            if(source.isEmpty()||source.equals(v)||binary||condition!=test)return f;
            if(!guarded(a.where(),source))needs=safe?source:v+", "+source;
            else if(safe)return f;
            title="Check the measured input and the logarithm";
            detail="The cap can turn missing "+source+" into a high value. A zero or negative input makes "+v+
                " missing, which passes the test too. For a measured flag, require both values."+
                " Keep a separate status for missing values of "+needs+" or leave the result missing.";
        }
        // Replace exactly the marked expression. Do not copy masked strings,
        // comments, ranges, options or a continued line into a one-line fix.
        String fix="";
        if(doc.text.regionMatches(item.pos,item.key,0,item.key.length())&&doc.line(start)==doc.line(end-1)){
            if(inline)fix=doc.text.substring(start,end)+" & !missing("+v+")";
            else{
                start=base+rhs.open;end=base+a.value.length();
                Expression where=a.where();
                if((where==null?rhs.shut:a.at()+where.shut)==a.value.length()&&doc.line(start)==doc.line(end-1)){
                    String text=doc.text.substring(start,end);
                    if(where!=null&&where.kind==OR)text=doc.text.substring(start,base+a.at())+"("+a.value.substring(a.at())+")";
                    fix=text+(where==null?" if ":" & ")+"!missing("+needs+")";
                }
            }
        }
        if(fix.isEmpty())return change(f,made.kind==QUOTIENT?"Check the ratio before setting this flag":title,detail,"");
        return new Finding(f.line,start,end,f.level,f.code,title,detail,fix);
    }
}
