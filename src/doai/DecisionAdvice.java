package doai;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import static doai.Expression.Kind.*;

/** A missing value can be an intentional result, a zero, or a neutral factor.
 * Use the neighboring statements only when their relationship is explicit.
 * Called after replay of any cached warning, before tracking downstream uses. */
final class DecisionAdvice {
    static Checks.Parsed statement(Checks c,int index){
        if(index<0||index>=c.items().size())return null;
        Checks.Item item=c.items().get(index);if(item.foreign)return null;
        Checks.Parsed p=item.syntax();
        String h=p.head.strip();
        if(p.macro||p.braces||!h.isEmpty()&&(h.length()<3||!"quietly".startsWith(h)&&!"noisily".startsWith(h)))return null;
        return p;
    }
    private static Guards.Assignment assignment(Checks.Parsed p,String command){
        if(p==null||!p.command.equals(command))return null;
        Guards.Assignment a=p.note.assign();
        return a==null||!a.sign.equals("=")||a.ranged()||a.result()==null?null:a;
    }
    private static boolean name(Expression e,String n){return e.kind==NAME&&e.text.equals(n);}
    private static boolean number(Expression e){
        return e.kind==NUMBER&&e.text.indexOf('(')<0&&Math.abs(e.value())<=8.9e307;
    }
    // These integer codes fit every numeric storage type exactly.
    private static boolean category(Expression e){
        return number(e)&&e.value()>=-127&&e.value()<=100&&e.value()==Math.rint(e.value());
    }
    private static boolean missing(Expression e,String name){
        if(e==null)return false;
        if(e.kind==CALL&&(e.text.equals("missing")||e.text.equals("mi"))&&e.parts.size()==1)
            return name(e.parts.get(0),name);
        return e.kind==COMPARE&&e.text.equals("==")&&name(e.parts.get(0),name)
            &&e.parts.get(1).kind==MISSING&&e.parts.get(1).text.equals(".");
    }
    private static boolean threshold(Expression e){
        return e!=null&&e.kind==COMPARE&&e.text.startsWith(">")&&e.parts.get(0).kind==NAME&&number(e.parts.get(1));
    }
    /** False must give exactly one. The comparison occupies its own parentheses
     * in arithmetic, or the whole first argument of cond(). */
    private static Expression neutral(Expression e){
        if(e.kind==CALL&&e.text.equals("cond")&&e.parts.size()==3&&number(e.parts.get(1))
            &&number(e.parts.get(2))&&e.parts.get(2).value()==1)return e.parts.get(0);
        if(e.kind!=SUM)return null;
        Expression x=e.parts.get(0),y=e.parts.get(1);
        if(number(x)&&x.value()==1)x=y;
        else if(!e.text.equals("+")||!number(y)||y.value()!=1)return null;
        if(x.kind==QUOTIENT||x.kind==PRODUCT){
            Expression a=x.parts.get(0),b=x.parts.get(1);
            if(number(b)&&b.value()!=0)x=a;
            else if(x.kind==PRODUCT&&number(a)&&a.value()!=0)x=b;
            else return null;
        }
        return x.open<x.from?x:null;
    }
    private static boolean previous(Expression e,String n){
        return e.kind==UNKNOWN&&e.text.replaceAll("\\s+","").equals(n+"[_n-1]");
    }
    /** Only a simple by-prefix may add groups to this calculation.
     * A frame, macro or captured operation can change the meaning. */
    private static Checks.Parsed inChain(Checks c,int index){
        Checks.Parsed p=statement(c,index);
        if(p!=null||index<0||index>=c.items().size())return p;
        Checks.Item item=c.items().get(index);
        if(item.foreign||item.key.length()>1024)return null;
        p=item.syntax();
        if(p.macro||p.braces||p.frameAt>=0||p.prefix!=null)return null;
        String h=p.head.strip();
        return Rx.matches(h,"(?:(?:qui(?:e(?:t(?:ly?)?)?)?|noi(?:s(?:i(?:ly?)?)?)?)\\s+)?"+
            "by(?:s(?:o(?:rt?)?)?)?\\s+[\\w\\s()]+(?:,\\s*s(?:o(?:rt?)?)?\\s*)?:")?p:null;
    }
    private static boolean laterRow(Expression test){
        if(test==null||test.kind!=COMPARE)return false;
        Expression x=test.parts.get(0),k=test.parts.get(1);
        boolean reverse=name(k,"_n");
        if(reverse){Expression b=x;x=k;k=b;}
        if(!name(x,"_n")||!number(k))return false;
        return k.value()==1&&(test.text.equals(reverse?"<":">")||test.text.equals("!="))
            ||k.value()==2&&test.text.equals(reverse?"<=":">=");
    }
    /** A sort does not change the factor. Do not look through other
     * commands that could have changed the accumulator or the sample. */
    private static int afterSort(Checks c,int index){
        Checks.Parsed p=statement(c,index);
        return p!=null&&(p.command.equals("sort")||p.command.equals("gsort"))?index+1:index;
    }
    private static boolean adjacent(Expression e,String n){
        return previous(e,n)||e.kind==UNKNOWN&&e.text.replaceAll("\\s+","").equals(n+"[_n+1]");
    }
    private static Checks.Parsed chain(Checks c,String factor){
        int first=afterSort(c,c.at()+1);
        Guards.Assignment start=assignment(inChain(c,first),"generate");
        if(start==null||start.some()||!name(start.result(),factor)||start.target.equals(factor))return null;
        Checks.Parsed p=inChain(c,afterSort(c,first+1));
        Guards.Assignment step=assignment(p,"replace");
        if(step==null||!step.target.equals(start.target))return null;
        Expression e=step.result();
        if(e.kind!=PRODUCT&&e.kind!=SUM&&e.kind!=QUOTIENT)return null;
        Expression a=e.parts.get(0),b=e.parts.get(1);
        return adjacent(a,start.target)&&name(b,factor)||adjacent(b,start.target)&&name(a,factor)?p:null;
    }
    private static boolean runningProduct(Checks.Parsed p){
        Guards.Assignment step=p.note.assign();
        Expression e=step.result();
        return e.kind==PRODUCT&&laterRow(step.where())&&
            (previous(e.parts.get(0),step.target)||previous(e.parts.get(1),step.target));
    }
    /** The author's later zero assignment does not change a mean already computed. */
    private static boolean zeroAfterMean(Checks c,String flag,String input){
        Checks.Parsed p=statement(c,c.at()+1);
        if(p==null||!p.command.equals("summarize")||!p.body.substring(p.name.length()).strip().equals(flag))return false;
        Guards.Assignment later=assignment(statement(c,c.at()+2),"replace");
        if(later==null||!later.target.equals(flag)||!number(later.result())||later.result().value()!=0)return false;
        Expression w=later.where();
        return w!=null&&w.kind==CALL&&missing(w,input); // ==. alone omits the extended reasons.
    }
    /** A known failure settles an AND. A known success settles an OR. Limit the
     * proof to finite cutoffs with no possible intervening use, edit or recode. */
    private static Finding branch(Checks c,Finding f,String rhs,Expression e,Set<String> sources){
        if(e.kind==AND&&e.parts.size()==2&&threshold(e.parts.get(0))){
            Expression other=e.parts.get(1);
            if(other.kind!=NOT||other.parts.get(0).kind!=CALL||
                !missing(other.parts.get(0),e.parts.get(0).parts.get(0).text))return f;
            e=e.parts.get(0);
        }
        if(!threshold(e))return f;
        String key=e.parts.get(0).text;
        Guards.Assignment a=assignment(statement(c,c.at()-2),"generate"),
            b=assignment(statement(c,c.at()-1),"replace");
        if(a==null||b==null||!a.target.equals(key)||!b.target.equals(key)||!missing(b.where(),key)
            ||!category(a.result())||!category(b.result()))return f;
        double cutpoint=e.parts.get(1).value();
        if(e.text.equals(">")?a.result().value()>cutpoint||b.result().value()<=cutpoint
                             :a.result().value()>=cutpoint||b.result().value()<cutpoint)return f;
        Expression test=a.where();
        if(test==null||test.kind!=AND&&test.kind!=OR||test.parts.size()!=sources.size())return f;
        boolean both=test.kind==AND;
        StringBuilder known=new StringBuilder();
        Set<String> inputs=new LinkedHashSet<>();
        for(Expression part:test.parts){
            if(part.kind!=COMPARE||!part.text.startsWith("<")||part.parts.get(0).kind!=NAME||!number(part.parts.get(1)))return f;
            String n=part.parts.get(0).text,cut=part.parts.get(1).text;
            if(!sources.contains(n)||!inputs.add(n))return f;
            String condition=both?"("+n+(part.text.equals("<")?">=":">")+cut+" & "+n+"<.)":n+part.text+cut;
            known.append(" | ").append(condition);
        }
        String names=String.join(", ",inputs),complete="!missing("+names+")",partial=complete+known;
        String detail="Decide whether to retain outcomes despite missing values of "+names+" or leave the result missing whenever an input is unknown. "
            +(both?"For AND, one observed false condition settles the result. ":"For OR, one observed true condition settles the result. ")
            +"To retain those decisions, use if "+partial+". To require complete cases, use if "+complete+".";
        return new Finding(f.line,f.start,f.end,f.level,f.code,"To keep decisions settled by one observed input",detail,rhs+" if "+partial);
    }
    private static final class Percentile {
        final Guards.Assignment copy;
        final boolean omitted;
        final String emptyInput;
        Percentile(Guards.Assignment copy,boolean omitted,String emptyInput){
            this.copy=copy;this.omitted=omitted;this.emptyInput=emptyInput;
        }
    }
    /** A change from one missing code to another cannot supply a measurement.
     * Stop at any possible write of a number, even on just one row. */
    private static boolean missingWrite(Checks c,int at,String input,boolean requireAll){
        for(int i=at;i>=0&&i>at-16;i--){
            Checks.Parsed p=statement(c,i);
            if(p==null||p.body.length()>2048)return false;
            if(p.command.equals("format")||p.command.equals("display"))continue;
            boolean made=p.command.equals("generate");
            if(!made&&!p.command.equals("replace"))return false;
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("="))return false;
            if(!a.target.equals(input)){
                if(!made&&input.startsWith(a.target))return false;
                continue;
            }
            if(a.type.startsWith("str")||a.result()==null||a.result().kind!=MISSING
                ||!Rx.matches(a.result().text,"\\.[a-z]?"))return false;
            if(!requireAll||made||!a.some())return true;
        }
        return false;
    }
    /** A direct copy from the preceding unweighted, single-variable summary.
     * In particular, a later r-class command or a captured summary breaks the link. */
    private static Percentile absentPercentile(Checks c,Document doc,int at){
        Checks.Parsed p=statement(c,at-1);
        if(p==null||!p.command.equals("summarize")||!p.body.startsWith(p.name))return null;
        Guards.Assignment a=assignment(statement(c,at),"generate");
        if(a==null||a.some()||a.type.startsWith("str")||a.value.indexOf(',')>=0)return null;
        Expression e=a.result();
        if(e.kind!=CALL||!e.text.equals("r")||e.parts.size()!=1||e.parts.get(0).kind!=NAME)return null;
        String key=e.parts.get(0).text;
        Results left=Results.after(p.command,p.body);
        boolean omitted=left.omittedPercentile(key);
        if(!omitted&&(!key.startsWith("p")||!left.has(key,false)))return null;
        int comma=p.body.indexOf(',');
        String variable=p.body.substring(p.name.length(),comma<0?p.body.length():comma).strip();
        if(!Rx.matches(variable,"[A-Za-z_]\\w*")||variable.equals(a.target))return null;
        if(comma>=0){
            String opt=p.body.substring(comma+1).strip();
            if(omitted?opt.length()<4||!"meanonly".startsWith(opt):opt.isEmpty()||!"detail".startsWith(opt))return null;
        }
        int start=c.items().get(at-1).pos+p.skip;
        if(!doc.text.regionMatches(start,p.body,0,p.body.length())||doc.line(start)!=doc.line(start+p.body.length()-1))return null;
        boolean empty=missingWrite(c,at-2,variable,true);
        return omitted||empty?new Percentile(a,omitted,empty?variable:null):null;
    }
    private static final Pattern REFERENCE=Pattern.compile("(?is)^\\w+\\s++("+Logic.V+")(?:\\s++((?:if|in)\\b.*))?$");
    /** The name in r(p50) or scalar(cut) identifies a result, not a column.
     * Recognize explicit finite-value guards on those calls separately. */
    private static String resultCall(Expression e){
        if(e.kind!=CALL||e.parts.size()!=1||e.parts.get(0).kind!=NAME||
            !e.text.equals("scalar")&&Results.percentile(e)==null)return "";
        return e.text+"("+e.parts.get(0).text+")";
    }
    private static boolean guardedCall(Expression e,String id){
        if(e==null)return false;
        if(e.kind==AND||e.kind==OR){
            for(Expression part:e.parts)
                if(guardedCall(part,id)==(e.kind==AND))return e.kind==AND;
            return e.kind==OR;
        }
        if(e.kind==NOT){
            Expression test=e.parts.get(0);
            if(test.kind==CALL&&(test.text.equals("mi")||test.text.equals("missing")))
                for(Expression part:test.parts)if(id.equals(resultCall(part)))return true;
        }
        if(e.kind!=COMPARE||!e.text.equals("<")&&!e.text.equals(">"))return false;
        boolean reverse=e.text.equals(">");
        Expression max=e.parts.get(reverse?0:1);
        return max.kind==MISSING&&max.text.equals(".")&&id.equals(resultCall(e.parts.get(reverse?1:0)));
    }
    private static boolean compared(Expression e){
        if(e.kind!=COMPARE||!e.text.startsWith("<")&&!e.text.startsWith(">"))return false;
        Expression a=e.parts.get(0),b=e.parts.get(1);
        return a.kind==NAME&&(b.kind==NAME||!resultCall(b).isEmpty())||b.kind==NAME&&!resultCall(a).isEmpty();
    }
    /** A restriction alone is not evidence that the reference group is
     * empty. Check self-contained numeric assignments or short input blocks.
     * Unknown conditions cannot rule out a measured reference observation. */
    private static final class ReferenceRows {
        boolean missingScore,noCutoff,checkedScore,noTargets;
        private static final Pattern OBS=Pattern.compile("(?i)^set\\s+obs\\s+([1-9]\\d*)$");
        private static final Pattern CODE=Pattern.compile("\\.[a-z]?");
        private static final Pattern IN=Pattern.compile("(?i)in\\s+([1-9]\\d*)(?:\\s*/\\s*([1-9]\\d*|l))?");
        private static Expression selection(String clause){
            if(clause.length()>200)return null;
            if(clause.regionMatches(true,0,"if",0,2))return Expression.all(clause.substring(2).strip());
            var bounds=IN.matcher(clause);
            if(!bounds.matches())return null;
            String first=bounds.group(1),last=bounds.group(2);
            if(last==null)return Expression.all("_n=="+first);
            if(last.equalsIgnoreCase("l"))return Expression.all("_n>="+first);
            return Expression.all("inrange(_n,"+first+","+last+")");
        }
        /** A rounded value could change membership in the reference group.
         * For unspecified storage accept only values exact in float as well. */
        private static boolean exact(Expression value,String type){
            if(!number(value)&&!(value.kind==NEGATE&&number(value.parts.get(0))))return false;
            if(type.equals("double"))return true;
            double x=value.value();
            if(type.isEmpty()||type.equals("float"))return x==Range.floatValue(x);
            return x>=-127&&x<=100&&x==Math.rint(x);
        }
        /** With _n or constant inputs, a simple selection changes only at
         * numeric boundaries. Test the first row of each resulting interval.
         * Equalities also need the row immediately after a whole-number cut.
         * Unsupported expressions leave the observation's status unknown. */
        private static void cuts(Expression e,double count,Set<Double> starts){
            if(e==null)return;
            if(e.kind==AND||e.kind==OR||e.kind==NOT){
                for(Expression p:e.parts)cuts(p,count,starts);
            }else if(e.kind==COMPARE||e.kind==CALL){
                for(Expression p:e.parts){
                    double n=p.value();
                    if(n>=1&&n<=count){
                        starts.add(Math.ceil(n));
                        if(n<count)starts.add(Math.floor(n)+1);
                    }
                }
            }
        }
        private static boolean possible(Expression test,double row,String column,char code,double x){
            if(test==null)return true;
            Boolean answer=test.at("_n",(char)0,row);
            if(answer==null)answer=test.at(column,code,x);
            return !Boolean.FALSE.equals(answer);
        }
        /** Reconstruct the most recent assignment in each row interval.
         * The summary and the flag can refer to different sets of rows. */
        private void generated(Checks c,int at,String input,String score,Expression where,Expression target){
            int first=at-1;
            for(;first>=1&&first>=at-16;first--){
                Checks.Parsed p=statement(c,first);
                if(p==null||p.body.length()>2048)return;
                if(p.command.equals("generate"))break;
                if(!p.command.equals("replace"))return;
            }
            if(first<1||first<at-16)return;
            Checks.Parsed setup=statement(c,first-1);
            if(setup==null||setup.body.length()>2048)return;
            var n=OBS.matcher(setup.body);
            if(!n.matches())return;
            double count=Table.number(n.group(1));
            // Consecutive row numbers must be distinct in double precision.
            if(!(count>=1&&count<0x1p53))return;
            Set<Double> starts=new LinkedHashSet<>();
            starts.add(1.);
            cuts(where,count,starts);cuts(target,count,starts);
            Expression[] values=new Expression[at-first],selectors=new Expression[at-first];
            String type="";
            for(int i=first;i<at;i++){
                Guards.Assignment a=c.items().get(i).syntax().note.assign();
                if(a==null||!a.target.equals(input)||!a.sign.equals("=")||a.type.startsWith("str"))return;
                if(i==first)type=a.type;
                Expression value=a.result();
                if(value==null)return;
                if(name(value,"_n")){
                    // All integers in this range must survive storage exactly.
                    if((type.isEmpty()||type.equals("float"))&&count>0x1p24||
                        Range.at(count).stored(type).miss!=Range.NEVER)return;
                }else if(!(value.kind==MISSING&&CODE.matcher(value.text).matches())&&!exact(value,type))return;
                Expression selected=a.some()?selection(a.value.substring(value.shut).strip()):null;
                if(a.some()&&selected==null)return;
                cuts(selected,count,starts);
                values[i-first]=value;selectors[i-first]=selected;
            }
            boolean measured=false,classified=false,gap=false;
            int examined=0;
            for(double row:starts){
                if((++examined&63)==0)c.checkpoint();
                Expression last=null;
                for(int i=values.length-1;i>=0;i--){
                    if(selectors[i]!=null){
                        Boolean write=selectors[i].at("_n",(char)0,row);
                        if(write==null)return;
                        if(!write)continue;
                    }
                    last=values[i];break;
                }
                char code=last==null?'.':last.kind==MISSING?last.text.charAt(last.text.length()-1):0;
                double x=code!=0?0:name(last,"_n")?row:last.value()+0.;
                if(code==0&&possible(where,row,input,code,x))measured=true;
                if(input.equals(score)&&possible(target,row,score,code,x)){
                    classified=true;
                    if(code!=0)gap=true;
                }
            }
            noCutoff=!measured;
            if(input.equals(score)){
                checkedScore=true;missingScore=gap;noTargets=!classified;
            }
        }
        void read(Checks c,Document doc,int at,String input,String score,String clause,Expression onFlag){
            if(onFlag!=null&&onFlag.shut-onFlag.open>200)return;
            Expression where=null;
            if(clause!=null){
                where=selection(clause);
                if(where==null)return;
                if(where.value()==0){noCutoff=true;return;}
            }
            if(at<2)return;
            Checks.Item prev=c.items().get(at-1);
            if(!prev.foreign){
                if(where!=null||onFlag!=null)generated(c,at,input,score,where,onFlag);
                return;
            }
            int end=c.items().get(at).pos;
            if(end-prev.pos>8192||!Rx.matches(c.items().get(at-2).key,"(?i)clear(?:\\s+all)?"))return;
            List<String> columns=Sorting.inputFields(prev,true);
            if(columns.isEmpty()||columns.size()>12)return;
            int value=columns.indexOf(input),target=columns.indexOf(score),group=-1;
            if(value<0)return;
            boolean byRow=where!=null&&where.mentions("_n");
            if(where!=null&&!byRow){
                Set<String> names=new LinkedHashSet<>();
                where.names(names);
                if(names.size()!=1||(group=columns.indexOf(names.iterator().next()))<0)return;
            }
            String[] lines=doc.text.substring(prev.pos,end).split("\\r?\\n");
            if(lines.length>68)return;
            boolean cutoff=false,gap=false,classified=false;int observation=0;
            for(int i=1;i<lines.length;i++){
                String row=lines[i].strip();
                if(row.isEmpty())continue;
                if(row.equalsIgnoreCase("end")){
                    noCutoff=!cutoff;missingScore=gap;checkedScore=target>=0;noTargets=checkedScore&&!classified;return;
                }
                observation++;
                String[] fields=Rx.split(row,"[\\s,]+");
                if(fields.length!=columns.size())return;
                for(String s:fields)if(!CODE.matcher(s).matches()){
                    double x=Table.number(s);
                    // Small whole numbers fit all numeric storage types.
                    if(x< -127||x>100||x!=Math.rint(x))return;
                }
                if(target>=0){
                    String s=fields[target];
                    char code=CODE.matcher(s).matches()?s.charAt(s.length()-1):0;
                    if(possible(onFlag,observation,score,code,code==0?Table.number(s)+0.:0)){
                        classified=true;
                        if(code!=0)gap=true;
                    }
                }
                if(CODE.matcher(fields[value]).matches())continue;
                if(byRow){
                    Boolean chosen=where.at("_n",(char)0,observation);
                    if(chosen==null)return;
                    if(!chosen)continue;
                }else if(where!=null){
                    String s=fields[group];
                    char code=CODE.matcher(s).matches()?s.charAt(s.length()-1):0;
                    Boolean chosen=where.at(columns.get(group),code,code==0?Table.number(s)+0.:0);
                    if(chosen==null)return;
                    if(!chosen)continue;
                }
                cutoff=true;
            }
        }
    }
    /** Saving the sample size leaves the same summary and its percentiles
     * in force. A new count, in contrast, replaces those results. */
    private static boolean savesCount(Checks.Parsed p){
        if(p==null||!p.command.equals("local")&&!p.command.equals("scalar"))return false;
        Guards.Assignment saved=assignment(p,p.command);
        if(saved==null||saved.some())return false;
        Expression e=saved.result();
        return e.kind==CALL&&e.text.equals("r")&&e.parts.size()==1&&name(e.parts.get(0),"N");
    }
    /** A comparison against a percentile needs two measured operands.
     * An explicit restriction can leave an empty reference sample even when
     * the rows being classified have measured scores. */
    private static void reference(Checks c,Document doc,int first,List<Finding> findings){
        Checks.Item item=c.items().get(c.at());
        if(item.key.indexOf('>')<0&&item.key.indexOf('<')<0)return;
        Checks.Parsed p=statement(c,c.at());
        Guards.Assignment flag=assignment(p,"generate");
        if(flag==null||flag.type.startsWith("str"))return;
        Expression e=flag.result();
        if(e.kind==AND){
            e=null;
            for(Expression term:flag.result().parts)if(compared(term)){
                if(e!=null)return;
                e=term;
            }
            if(e==null)return;
        }else if(!compared(e))return;
        Expression a=e.parts.get(0),b=e.parts.get(1);
        int at=c.at()-1;
        String cutoff,score,key;
        if(a.kind==NAME&&b.kind==NAME){
            if(a.text.equals(b.text))return;
            Guards.Assignment copy=null;
            for(;at>=1&&at>=c.at()-8;at--){
                Checks.Parsed after=statement(c,at);
                if(after==null||after.body.length()>2048)return;
                if(after.command.equals("display")||after.command.equals("count")||after.command.equals("format"))continue;
                Guards.Assignment write=assignment(after,"generate");
                if(write==null)return;
                if(write.target.equals(a.text)||write.target.equals(b.text)){copy=write;break;}
            }
            if(copy==null||copy.some()||copy.type.startsWith("str"))return;
            key=Results.percentile(copy.result());at--;
            cutoff=copy.target;score=cutoff.equals(a.text)?b.text:a.text;
        }else{
            if(a.kind!=NAME&&b.kind!=NAME)return;
            Expression call=a.kind==NAME?b:a;
            cutoff=resultCall(call);if(cutoff.isEmpty())return;
            score=a.kind==NAME?a.text:b.text;
            if(call.text.equals("scalar")){
                // A saved scalar survives an intervening r-class count.
                // Require an immediate save and no possible intervening write.
                for(;at>=1&&at>=c.at()-8;at--){
                    Checks.Parsed after=statement(c,at);
                    if(after==null||after.body.length()>2048)return;
                    if(!after.command.equals("display")&&!after.command.equals("count")&&!after.command.equals("format"))break;
                }
                if(at<c.at()-8)return;
                Guards.Assignment copy=assignment(statement(c,at--),"scalar");
                if(copy==null||!copy.target.equals(call.parts.get(0).text))return;
                key=Results.percentile(copy.result());
            }else key=Results.percentile(call);
        }
        if(key==null)return;
        Checks.Parsed source=statement(c,at);
        while(at>0&&at>c.at()-12&&savesCount(source))source=statement(c,--at);
        if(source==null||!source.command.equals("summarize")||source.body.length()>2048)return;
        int comma=Checks.topComma(source.body);
        if(comma<0||!Results.after(source.command,source.body).has(key,false))return;
        var ref=REFERENCE.matcher(source.body.substring(0,comma).strip());
        if(!ref.matches())return;
        Set<String> protectedNames=new LinkedHashSet<>();
        if(flag.where()!=null)protectedNames.addAll(flag.where().holds(true,v->false));
        boolean measuredCall=cutoff.indexOf('(')>0&&guardedCall(flag.where(),cutoff);
        if(flag.result().kind==AND)for(Expression term:flag.result().parts)if(term!=e){
            protectedNames.addAll(term.holds(true,v->false));
            if(cutoff.indexOf('(')>0&&guardedCall(term,cutoff))measuredCall=true;
        }
        boolean safeScore=protectedNames.contains(score),safeCutoff=protectedNames.contains(cutoff)||measuredCall;
        if(safeScore&&safeCutoff)return;
        String input=ref.group(1);
        boolean empty=missingWrite(c,at-1,input,true);
        ReferenceRows rows=new ReferenceRows();
        if(!empty)rows.read(c,doc,at,input,score,ref.group(2),flag.where());
        if(rows.noTargets)return;
        boolean missingScore=!safeScore&&(rows.checkedScore?rows.missingScore:missingWrite(c,at-1,score,false));
        if(!missingScore&&(safeCutoff||!empty&&!rows.noCutoff))return;
        String title=empty||rows.noCutoff?"No measured values for r("+key+")":"Check missing values of "+score;
        String detail="Check r(N)>0 immediately after summarize, detail and verify both "+score+" and "+cutoff+
            " before classifying rows. "+(empty?"All values of "+input+" were set to missing. ":
                rows.noCutoff?"The reference group has no measured values. Guarding "+score+" alone still compares measured scores with a missing cutoff. ":
                "A measured cutoff can still be compared with a missing "+score+". ")+
            "Stata orders missing codes above numbers. To leave unknowns missing, require !missing("+score+", "+cutoff+
            ") in the if qualifier along with existing restrictions. An & guard inside the expression gives zero instead.";
        int pos=item.pos+p.skip+flag.from;
        for(int i=first;i<findings.size();i++){
            Finding f=findings.get(i);
            if(f.code.equals("MISS")&&f.start>=pos+e.open&&f.start<pos+e.shut){
                findings.set(i,new Finding(f.line,f.start,f.end,f.level,f.code,title,detail,""));return;
            }
        }
        c.warn(pos+e.from,pos+e.to,"MISS",title,detail,"");
    }
    static void reportPercentile(Checks c,Document doc,int first,List<Finding> findings){
        if(Results.displaced(c))return;
        reference(c,doc,first,findings);
        Percentile source=absentPercentile(c,doc,c.at());
        if(source==null||!source.omitted)return;
        Guards.Assignment a=source.copy;
        Checks.Item item=c.items().get(c.at()-1);
        Checks.Parsed p=item.syntax();
        int start=item.pos+p.skip,comma=p.body.indexOf(',');
        String r="r("+a.result().parts.get(0).text+")";
        if(source.emptyInput!=null){
            c.warn(start,start+p.body.length(),"MISS","No observations for "+r,
                "All values of "+source.emptyInput+" were set to missing. Check the input first. "+
                "The percentile needs detail and a positive r(N). Adding detail alone leaves "+a.target+" missing.","");
            return;
        }
        String fix=(comma<0?p.body:p.body.substring(0,comma).stripTrailing())+", detail";
        c.warn(start,start+p.body.length(),"MISS","summarize did not return "+r,
            "The next command copies "+r+" into "+a.target+", leaving every value missing. "+
            (comma<0?"Add detail":"Use detail in place of meanonly")+
            " to request that percentile. Check that r(N) is positive before using the result.",fix);
    }
    /** Arithmetic propagates a missing input. A function such as min() or
     * cond() can supply a different value, so do not follow its arguments. */
    private static boolean needsRow(Expression e,String x,boolean prior){
        if(prior?previous(e,x):name(e,x))return true;
        if(e.kind!=SUM&&e.kind!=NEGATE&&e.kind!=PRODUCT&&e.kind!=QUOTIENT)return false;
        for(Expression part:e.parts)if(needsRow(part,x,prior))return true;
        return false;
    }
    /** Only explain an existing comparison warning. A few other generated
     * columns, including an already guarded flag, can follow the same update. */
    private static Finding startingRow(Checks c,Document doc,Finding f,Expression e){
        if(e.kind!=COMPARE)return f;
        Expression side;
        if(e.text.startsWith(">")&&number(e.parts.get(1)))side=e.parts.get(0);
        else if(e.text.startsWith("<")&&number(e.parts.get(0)))side=e.parts.get(1);
        else return f;
        for(int k=c.at()-1;k>=1&&k>=c.at()-8;k--){
            Checks.Parsed p=statement(c,k);
            if(assignment(p,"generate")!=null)continue;
            if(p==null||!p.command.equals("replace"))return f;
            Guards.Assignment step=p.note.assign();
            if(step==null||!step.sign.equals("=")||step.result()==null)return f;
            String x=step.target;
            if(!needsRow(side,x,false)||!needsRow(step.result(),x,true))return f;
            String rows=step.value.substring(step.result().shut).strip();
            if(!rows.isEmpty()&&!Rx.matches(rows,"(?i)in\\s+[1f]\\s*/\\s*l"))return f;
            Guards.Assignment seed=assignment(statement(c,k-1),"generate");
            if(seed==null||seed.some()||!seed.target.equals(x)||seed.type.startsWith("str")
                ||!category(seed.result())&&!(seed.type.equals("double")&&number(seed.result())))return f;
            int line=doc.line(c.items().get(k).pos),start=doc.line(c.items().get(k-1).pos);
            return new Finding(f.line,f.start,f.end,f.level,f.code,"Line "+line+" erases the starting value of "+x,
                "On row 1, "+x+"[_n-1] has no previous row to read. Each update leaves "+x+" missing, so this test passes on every row. "+
                "Check the starting value on line "+start+" and the row order. If row 1 should keep that value, begin the update on row 2 "+
                "(in 2/L with at least two rows). Guarding this comparison alone cannot restore "+x+".","");
        }
        return f;
    }
    /** A daily-date function can fail on an observed input. A guard makes no
     * conversion. In particular, do not offer it alone for an explicit source
     * outside the calendar or when the command just parsed milliseconds. */
    private static Finding calendar(Checks c,Finding f,String x){
        Guards.Assignment step=assignment(statement(c,c.at()-1),"generate");
        if(step==null||step.some()||!step.target.equals(x))return f;
        Expression part=step.result();
        if(part.kind!=CALL||!Moments.FROM_DAY.contains(part.text)||part.parts.size()!=1)return f;
        Expression input=part.parts.get(0);
        if(input.kind!=NAME)return f;
        String raw=input.text;
        Guards.Assignment origin=assignment(statement(c,c.at()-2),"generate");
        boolean direct=origin!=null&&!origin.some()&&origin.target.equals(raw);
        boolean incompatible=false;
        String hint="Check the units and range of "+raw+". Convert a compact YYYYMMDD value to a daily date first. "+
            "For milliseconds from clock(), use dofc().";
        String source=Moments.clockSource(c,c.at()-2,input);
        if(source!=null){
            incompatible=true;
            hint=source+"() returns milliseconds. Use "+part.text+"("+Moments.conversion(source)+"("+raw+
                ")) for the daily conversion and verify a known date. Near 1 Jan 1960 a wrong result can look plausible.";
        }else if(direct){
            Expression e=origin.result();
            if((number(e)||e.kind==NEGATE&&number(e.parts.get(0)))&&
                (e.value()<Moments.FIRST_DAY||e.value()>=Moments.AFTER_LAST_DAY)){
                incompatible=true;
                hint="The assigned number is outside the daily date range. Confirm the intended encoding or missing code. "+
                    "If the digits are a date, parse them using the correct order first.";
            }
        }
        return new Finding(f.line,f.start,f.end,f.level,f.code,"Check the daily date passed to "+part.text+"()",
            part.text+"() expects elapsed days. "+hint+" A missing "+x+" passes this test. "+
            "Guarding "+x+" excludes unknown results but cannot recover a date.",incompatible?"":f.fix);
    }
    static final String INLINE_ZERO=" The inline guard counts these rows as zero. To exclude them from a mean or rate, leave the flag missing on those rows instead.";
    /** A second threshold on the same measurement may already have the proposed qualifier. */
    private static boolean measuredFlag(Guards.Assignment a,String input){
        if(a==null||a.type.startsWith("str"))return false;
        Expression e=a.result();
        if(!(threshold(e)&&name(e.parts.get(0),input)
            ||e.kind==COMPARE&&e.text.startsWith("<")&&number(e.parts.get(0))&&name(e.parts.get(1),input)))return false;
        if(!a.some())return true;
        Expression w=a.where();
        return w!=null&&w.kind==NOT&&w.parts.get(0).kind==CALL&&missing(w.parts.get(0),input);
    }
    /** Require both the flag mean and a count of this measurement or one of
     * its flags. Use source names in collapse, including in aliased terms. */
    private static String linkedCount(Checks.Parsed p,String input,String flag,Set<String> flags){
        int comma=Checks.topComma(p.body);
        if(comma>=0){
            String options=p.body.substring(comma+1).strip();
            if(!Rx.matches(options,"(?i)by\\s*\\(\\s*\\w+(?:\\s+\\w+)*\\s*\\)"))return null;
            for(String group:Rx.split(options.substring(options.indexOf('(')+1,options.length()-1).strip(),"\\s+"))
                if(group.equals(input)||flags.contains(group))return null;
        }
        String stat="mean";
        Set<String> means=new LinkedHashSet<>(),counts=new LinkedHashSet<>();
        var terms=Guards.STAT.matcher(p.body).region(p.name.length(),comma<0?p.body.length():comma);
        while(terms.find()){
            if(terms.group(1)!=null){stat=terms.group(1);continue;}
            String x=terms.group(3)!=null?terms.group(3):terms.group(4);
            if(x==null||x.equalsIgnoreCase("if")||x.equalsIgnoreCase("in"))return null;
            if(stat.equalsIgnoreCase("mean"))means.add(x);
            if(stat.equalsIgnoreCase("count"))counts.add(x);
        }
        if(!means.contains(flag))return null;
        if(counts.contains(input))return input;
        for(String x:flags)if(counts.contains(x)&&means.contains(x))return x;
        return null;
    }
    private static final Set<String> REPORTS=Set.of("summarize","tabulate","tabstat","regress","logit","logistic",
        "probit","poisson","nbreg","xtreg","xtlogit","xtprobit","xtpoisson","glm","margins","lroc");
    /** Inspect a short block of independent calculations and reports. Stop at
     * sample changes, writes, unscreened truth tests, or ambiguous syntax. */
    private static Finding measuredMean(Checks c,Document doc,Finding f,String input,String flag,String rhs){
        Set<String> flags=new LinkedHashSet<>();flags.add(flag);
        for(int k=c.at()-1;k>=0&&k>=c.at()-8;k--){
            Guards.Assignment a=assignment(statement(c,k),"generate");
            if(a==null||a.target.equals(input))break;
            if(measuredFlag(a,input))flags.add(a.target);
        }
        for(int k=c.at()+1;k<c.items().size()&&k<=c.at()+16;k++){
            Checks.Item item=c.items().get(k);
            if(item.foreign||item.key.length()>1024)return f;
            Checks.Parsed p=item.syntax();
            if(p.macro||p.braces)return f;
            if(REPORTS.contains(p.command)){
                if(!Rx.matches(p.head,"(?:"+Checks.SIMPLE_PREFIX+"\\s+)*")
                    ||p.body.matches("(?is).*\\bif\\b.*\\b"+flag+"\\b.*"))return f;
                continue;
            }
            p=statement(c,k);
            if(p==null)return f;
            if(p.command.equals("collapse")){
                String count=linkedCount(p,input,flag,flags);
                if(count==null)return f;
                String detail="Extended missing codes can still pass this comparison. Line "+doc.line(item.pos)+
                    " averages "+flag+" and counts nonmissing values of "+count+". You can record zero for missing values of "+
                    input+" or leave "+flag+" missing. This qualifier bases the mean on measured "+input+" only."+
                    " To include unknowns as zeros instead, use "+f.fix+".";
                return new Finding(f.line,f.start,f.end,f.level,f.code,"For a mean over measured "+input+", leave missing flags out",detail,rhs+" if !missing("+input+")");
            }
            Guards.Assignment a=assignment(p,"generate");
            if(a==null||a.target.equals(input)||flags.contains(a.target)||a.names().contains(flag))return f;
            if(measuredFlag(a,input))flags.add(a.target);
        }
        return f;
    }
    static Finding revise(Checks c,Document doc,int pos,Guards.Assignment a,Finding f,Set<String> names,boolean replace){
        if(!f.code.equals("MISS")||replace&&f.fix.isEmpty())return f;
        if(replace){
            if(f.detail.contains(" Then add replace ")&&a.result()!=null&&number(a.result())){
                boolean zero=f.detail.contains(" if "+a.target+" == 0 & ");
                if(zero||a.result().value()==1)return new Finding(f.line,f.start,f.end,f.level,f.code,f.title,
                    "Use the extra command only if a default zero should become unknown "+
                    (zero?"for every missing code in this branch. ":"when the input is missing. ")+f.detail,f.fix);
            }
            return f;
        }
        if(a.some()||a.result()==null)return f;
        boolean grouped=assignment(statement(c,c.at()),"generate")!=a;
        if(grouped&&assignment(inChain(c,c.at()),"generate")!=a)return f;
        Expression e=a.result();int base=pos+a.from;
        if(f.start!=base+e.open||f.end!=base+e.shut)return f;
        String rhs=doc.text.substring(f.start,f.end);
        if(rhs.contains("/*")||rhs.indexOf('\n')>=0)return f;
        Checks.Parsed step=chain(c,a.target);
        if(grouped&&step==null)return f;
        Finding row=startingRow(c,doc,f,e);if(row!=f)return row;
        if(f.fix.isEmpty()||names.isEmpty()||names.size()>4)return f;
        if(step!=null&&(!runningProduct(step)||names.size()>1)){
            return new Finding(f.line,f.start,f.end,f.level,f.code,"Check how missing values affect adjacent rows",
                "A missing input can pass this test. Leaving "+a.target+" missing can also change "+
                step.note.assign().target+" on other rows because the update reads an adjacent value. "+
                "Decide which result to use for this row and for rows that depend on it.","");
        }
        if(names.size()>1)return branch(c,f,rhs,e,names);
        String x=names.iterator().next();
        if(f.detail.endsWith(INLINE_ZERO)&&f.fix.equals(rhs+" & !missing("+x+")")
            &&Rx.matches(a.target,Logic.V)&&measuredFlag(a,x))
            return measuredMean(c,doc,f,x,a.target,rhs);
        if(!f.fix.endsWith(" if !missing("+x+")"))return f;
        boolean mean=step==null&&threshold(e);
        Expression t=mean?e:neutral(e);
        if(step==null&&!mean)return f;
        boolean ordinary=threshold(t)&&name(t.parts.get(0),x);
        boolean mirror=!mean&&t!=null&&t.kind==COMPARE&&t.text.startsWith("<")
            &&number(t.parts.get(0))&&name(t.parts.get(1),x);
        if(!ordinary&&!mirror){
            if(step==null)return f;
            return new Finding(f.line,f.start,f.end,f.level,f.code,"Check how a missing multiplier affects the running product",
                "A missing "+x+" can pass this test. Leaving "+a.target+" missing also makes later products missing, even on rows with measured inputs. "+
                "Decide whether a missing "+x+" should stop the product or contribute a multiplier of 1.","");
        }
        if(mean){
            Percentile source=absentPercentile(c,doc,c.at()-1);
            if(source!=null&&source.copy.target.equals(x)&&source.emptyInput!=null)
                return new Finding(f.line,f.start,f.end,f.level,f.code,"The percentile has no observations",
                    "All values of "+source.emptyInput+" were set to missing. A missing "+x+" passes this test. "+
                    "Check the input and confirm r(N)>0 immediately after summarize, detail. "+
                    "Choose how to handle an empty sample before setting the flag.","");
            if(source!=null&&source.copy.target.equals(x))
                return new Finding(f.line,f.start,f.end,f.level,f.code,f.title,
                    "Every value of "+x+" is missing, so this test passes on every row. "+
                    "Request the percentile with summarize, detail first. A guard alone cannot compute it.","");
            Finding date=calendar(c,f,x);
            if(date!=f)return date;
            Checks.Parsed next=statement(c,c.at()+1);
            if(next!=null&&next.command.equals("count")&&next.body.substring(next.name.length()).strip()
                .replaceAll("\\s+"," ").equals("if "+a.target)){
                // Counting the flag as-is would treat unknowns as true. Offer
                // zero only when this count is its sole remaining consumer.
                if(c.at()+2==c.items().size()){
                    String title="Guard "+x+". If flags can be missing, count "+a.target+"==1";
                    if(title.length()>64)title="Guard input, then count only "+a.target+"==1";
                    return new Finding(f.line,f.start,f.end,f.level,f.code,title,
                        "Missing "+x+" can already set "+a.target+" to 1. Testing "+a.target+"==1 alone still counts those rows. "+
                        "Use the suggested guard to code unknowns as zero. To leave the flag missing instead, use "+
                        rhs+" if !missing("+x+") and count if "+a.target+"==1 together. A bare count if "+a.target+
                        " counts missing flags too.",rhs+" & !missing("+x+")");
                }
                return new Finding(f.line,f.start,f.end,f.level,f.code,"To count known positives, also use "+a.target+"==1",f.detail,f.fix);
            }
            if(!zeroAfterMean(c,a.target,x))return f;
        }
        int lo=base+t.from,hi=base+t.to;
        String fix=doc.text.substring(lo,hi)+" & !missing("+x+")";
        String detail=mean?"The later zero assignment comes after the mean. Leaving the flag missing removes that row from the denominator. If those zeros belong in the mean, use "
            :"A missing factor makes the running product missing on that row and later rows"+
             (step.head.strip().endsWith(":")?" within the same group":"")+", even with known inputs. If an unknown input should multiply by 1, use ";
        return new Finding(f.line,lo,hi,f.level,f.code,mean?"To include the later zeros in the mean":"To use a neutral factor of 1",
            f.detail+" "+detail+fix+" inside the expression.",fix);
    }
}
