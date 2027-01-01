package doai;

import java.util.*;
import static doai.Expression.Kind.*;

/** Evidence local to a selection or a conditional replacement. */
final class SelectionChecks {
    private SelectionChecks(){}
    private static final Set<String> UNCHANGED=Set.of("summarize","count","display","list","label","format",
        "tabulate","tabstat","describe","codebook","sort","gsort","assert","order","notes");
    private static Checks.Parsed plain(Checks c,int at){
        Checks.Item item=c.items().get(at);
        if(item.foreign||item.key.length()>1024)return null;
        Checks.Parsed p=item.syntax();
        String head=p.head.strip();
        return p.macro||p.braces||!head.isEmpty()&&(head.length()<3||
            !"quietly".startsWith(head)&&!"noisily".startsWith(head)&&
            !head.matches("by(?:s(?:o(?:r(?:t)?)?)?)?\\s+[a-z_][\\w ()]*:"))?null:p;
    }
    /** A replacement of a source or destination, even conditional, can
     * invalidate the relationship on some rows. Keep unrelated writes. */
    private static int definition(Checks c,int before,String name,Set<String> changed,List<Expression> fills){
        for(int i=before-1;i>=0&&i>=before-16;i--){
            Checks.Parsed p=plain(c,i);
            if(p==null)return -1;
            if(UNCHANGED.contains(p.command))continue;
            boolean write=p.command.equals("replace");
            if(!write&&!p.command.equals("generate")&&!p.command.equals("clonevar"))return -1;
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("=")||a.result()==null)return -1;
            if(a.target.equals(name)){
                // This fill keeps the flag binary but can leave unknowns on
                // rows excluded by the other part of the qualifier.
                if(fills!=null&&write&&a.result().kind==NUMBER&&a.result().value()==0&&a.some()){
                    if(!a.ranged()&&a.where()!=null)fills.add(a.where());
                    continue;
                }
                return write?-1:i;
            }
            if(write){
                if(name.startsWith(a.target)||a.target.startsWith(name))return -1;
                changed.add(a.target);
            }
        }
        return -1;
    }
    private static boolean changed(Set<String> writes,String name){
        for(String field:writes)if(name.startsWith(field)||field.startsWith(name))return true;
        return false;
    }
    private enum Guard { MEASUREMENT, INDICATOR, SAVED, BOTH }
    /** Suppressing an earlier warning requires a raw source. Do not infer
     * that a copy also predates an earlier substitution or transformation. */
    private static boolean rawSource(Checks c,int at,String name,int floor){
        for(int i=at-1;i>=0&&i>=floor;i--){
            Checks.Item item=c.items().get(i);
            if(item.foreign)return item.key.length()<=1024&&
                Rx.matches(item.key.strip(),"(?i)inp(?:u(?:t)?)?\\s+[\\w\\s]*\\b"+java.util.regex.Pattern.quote(name)+"\\b[\\w\\s]*");
            Checks.Parsed p=plain(c,i);
            if(p==null)return false;
            if(UNCHANGED.contains(p.command))continue;
            if(p.command.equals("generate")||p.command.equals("clonevar")){
                Guards.Assignment a=p.note.assign();
                if(a!=null&&!a.target.startsWith(name)&&!name.startsWith(a.target))continue;
            }
            return p.command.equals("use");
        }
        return floor<=0;
    }
    /** A finite recoding of one category leaves the old input guard
     * relevant to the selector. It never proves the new result is valid. */
    private static boolean remap(Guards.Assignment a,String name){
        Expression e=a.where();
        if(e==null||e.kind!=COMPARE||!e.text.equals("==")||a.result().kind!=NUMBER)return false;
        int i=e.parts.get(0).kind==NAME?0:1;
        Expression v=e.parts.get(i);
        return v.kind==NAME&&v.text.equals(name)&&e.parts.get(1-i).kind==NUMBER
            &&a.result().value()>=-127&&a.result().value()<=100;
    }
    private static String recoded(Checks.Parsed p,String tested,String guarded){
        var r=p.note.recode();
        if(r==null||r.group(3)==null)return null;
        String input=r.group(1).strip();
        var output=Checks.IND.matcher(r.group(3).strip());
        if(!Logic.ARG.matcher(input).matches()||!output.matches()||output.group(1).equals(guarded))return null;
        return output.group(1).equals(tested)?input:tested;
    }
    /** Find the historical input for advice only. A filled column may
     * no longer identify the rows on which the original value was missing. */
    static String categoryInput(Checks c,String tested){
        for(int i=c.at()-1;i>=0&&i>=c.at()-16;i--){
            Checks.Parsed p=plain(c,i);
            if(p==null)return null;
            if(UNCHANGED.contains(p.command))continue;
            if(p.command.equals("recode")){
                String input=recoded(p,tested,"");
                if(!tested.equals(input))return input;
            }else{
                if(!p.command.equals("generate")&&!p.command.equals("clonevar")&&!p.command.equals("replace"))return null;
                Guards.Assignment a=p.note.assign();
                if(a==null||tested.startsWith(a.target)||a.target.startsWith(tested))return null;
            }
        }
        return null;
    }
    /** A qualifier can use the original measurement while the comparison
     * uses a recoded category. Follow both sides back to the same version,
     * stopping at intervening writes and at uncertain copies. */
    private static boolean related(Checks c,int before,String tested,String guarded,Guard mode){
        boolean indicator=mode==Guard.INDICATOR,saved=false;
        Checks.Parsed category=null;
        for(int i=before-1;i>=0&&i>=before-16;i--){
            Checks.Parsed p=plain(c,i);
            if(p==null)return false;
            if(UNCHANGED.contains(p.command))continue;
            if(p.command.equals("recode")){
                String input=recoded(p,tested,guarded);
                if(input==null)return false;
                if(!input.equals(tested)){
                    if(category!=null)return false;
                    category=p;
                    tested=input;
                }
            }else if(p.command.equals("replace")){
                Guards.Assignment a=p.note.assign();
                if(a==null||guarded.startsWith(a.target)||a.target.startsWith(guarded))return false;
                if(tested.startsWith(a.target)||a.target.startsWith(tested)){
                    if(category!=null||!a.target.equals(tested)||!a.sign.equals("=")||a.ranged()||
                        a.where()==null||a.result()==null)return false;
                    // An explicit check on both columns can discharge a
                    // newly introduced hole but cannot restore a changed copy.
                    if(mode==Guard.BOTH&&a.result().kind==MISSING)continue;
                    if((mode==Guard.MEASUREMENT||mode==Guard.INDICATOR)&&remap(a,tested))continue;
                    return false;
                }
            }else if(p.command.equals("generate")||p.command.equals("clonevar")){
                Guards.Assignment a=p.note.assign();
                if(a==null)return false;
                if(!a.target.equals(tested)&&!a.target.equals(guarded))continue;
                if(a.some()||!a.sign.equals("=")||a.result()==null)return false;
                if(indicator&&a.target.equals(guarded)){
                    if(!p.command.equals("generate")||a.type.startsWith("str"))return false;
                    guarded=GuardAdvice.measuredName(a.result());
                    if(guarded==null)return false;
                    indicator=false;
                }else{
                    if(a.result().kind!=NAME||!p.command.equals("clonevar")&&!a.type.equals("double"))return false;
                    if(a.target.equals(tested))tested=a.result().text;
                    else {guarded=a.result().text;saved=true;}
                }
            }else return false;
            if(tested.equals(guarded))return !indicator&&(mode!=Guard.SAVED&&mode!=Guard.BOTH||
                saved&&category!=null&&(mode==Guard.BOTH||GuardAdvice.finiteOutputs(category))
                &&rawSource(c,i,tested,before-16));
        }
        return false;
    }
    static boolean savedCategory(Checks c,String tested,String guarded,boolean both){
        return related(c,c.at(),tested,guarded,both?Guard.BOTH:Guard.SAVED);
    }
    private static String indicator(Expression gate){
        if(gate.kind==NAME)return gate.text;
        if(gate.kind!=COMPARE||!gate.text.equals("=="))return null;
        int i=gate.parts.get(0).kind==NAME?0:1;
        Expression field=gate.parts.get(i),b=gate.parts.get(1-i);
        return field.kind==NAME&&b.kind==NUMBER&&b.value()==1?field.text:null;
    }
    /** A conjunction can repeat an eligibility rule using equivalent
     * tests. A bare name implies equality to one only for a proved bit. */
    private static boolean repeated(Expression gate,List<Expression> branch,Set<String> known,
                                    Guards guards,Set<String> binary){
        if(branch.isEmpty()||branch.size()>24||gate.kind==AND&&gate.parts.size()>8)return false;
        terms:for(Expression term:gate.kind==AND?gate.parts:List.of(gate)){
            if(measured(term,true,known,guards)||term.requiredBy(branch)||coveredBounds(term,branch,null))continue;
            String name=indicator(term);
            if(name!=null&&(term.kind==NAME||binary.contains(name)))
                for(Expression p:branch)if(name.equals(indicator(p)))continue terms;
            return false;
        }
        return true;
    }
    private static boolean missingCall(Expression e){
        return e.kind==CALL&&(e.text.equals("missing")||e.text.equals("mi"));
    }
    static boolean singleGuard(Expression gate,String name){
        if(gate==null)return false;
        if(gate.kind==NOT&&missingCall(gate.parts.get(0)))return needsMissing(gate.parts.get(0),name);
        if(gate.kind!=COMPARE)return false;
        int i=gate.parts.get(0).kind==NAME?0:1;
        Expression x=gate.parts.get(i),dot=gate.parts.get(1-i);
        return x.kind==NAME&&x.text.equals(name)&&dot.kind==MISSING&&dot.text.equals(".")&&
            (gate.text.equals("!=")||gate.text.equals(i==0?"<":">"));
    }
    /** missing(a,b) can be true for a measured a. Here a itself must be missing. */
    static boolean needsMissing(Expression e,String name){
        if(e.kind==AND)for(Expression p:e.parts)if(needsMissing(p,name))return true;
        if(missingCall(e)&&e.parts.size()==1){
            Expression p=e.parts.get(0);
            return p.kind==NAME&&p.text.equals(name);
        }
        if(e.kind!=COMPARE)return false;
        int i=e.parts.get(0).kind==NAME?0:1;
        Expression field=e.parts.get(i),dot=e.parts.get(1-i);
        return field.kind==NAME&&field.text.equals(name)&&dot.kind==MISSING
            &&(e.text.equals("==")||e.text.startsWith(i==0?">":"<"));
    }
    private static void fallback(Checks c,int pos,Guards.Assignment a){
        if(a==null||a.ranged()||!a.sign.equals("=")||a.result()==null||a.result().kind!=NAME
            ||a.where()==null||!needsMissing(a.where(),a.target))return;
        Set<String> writes=new HashSet<>();
        int at=definition(c,c.at(),a.target,writes,null);
        if(at<0)return;
        Checks.Parsed p=c.items().get(at).syntax();
        Guards.Assignment copy=p.note.assign();
        if(copy.some()||copy.result().kind!=NAME||!copy.type.isEmpty()&&!copy.type.equals("double"))return;
        String original=copy.result().text,backup=a.result().text;
        if(original.equals(backup)||original.equals(a.target)||backup.equals(a.target)||changed(writes,original)
            ||!a.where().holds(true,c.guards.own).contains(original))return;
        int base=pos+a.from+a.at();
        boolean exact=p.command.equals("clonevar")||copy.type.equals("double");
        c.warn(base+a.where().open,base+a.where().shut,"FALLBACK","The original-value check can block this fallback",
            (exact?"The copy makes this condition impossible. ":"If the copy preserved every measured value, this condition is impossible. ")+
            "A missing "+a.target+" then requires a missing "+original+", but this condition requires "+original+
            " to be observed. If "+backup+" should fill those gaps, remove only the requirement that "+original+
            " be observed. Keep the existing test on "+a.target+", any specific missing code and every other eligibility rule."+
            " The check !missing("+backup+") itself allows zero.","");
    }
    /** Whether the flag's original qualifier follows from what is known here. */
    private static boolean measured(Expression e,boolean truth,Set<String> known,Guards guards){
        if(e.kind==NOT)return measured(e.parts.get(0),!truth,known,guards);
        if(e.kind==AND||e.kind==OR){
            boolean one=(e.kind==OR)==truth;
            for(Expression p:e.parts)if(measured(p,truth,known,guards)==one)return one;
            return !one;
        }
        if(!truth&&missingCall(e)){
            for(Expression p:e.parts)
                if(p.kind!=NAME||!known.contains(p.text)&&!guards.safe(p.text))return false;
            return true;
        }
        if(!truth||e.kind!=COMPARE)return false;
        int i=e.parts.get(0).kind==NAME?0:1;
        Expression p=e.parts.get(i),b=e.parts.get(1-i);
        boolean plain=e.text.equals("!=");
        return p.kind==NAME&&b.kind==MISSING&&b.text.equals(".")&&(plain||e.text.equals(i==0?"<":">"))
            &&(known.contains(p.text)||plain&&known.contains("."+p.text)||guards.safe(p.text));
    }
    /** An alternative such as urgent | !missing(x) can still leave a
     * flag missing. It does not imply that x is observed on every row. */
    private static void guardedInputs(Expression e,boolean truth,Set<String> fields){
        if(e.kind==NOT)guardedInputs(e.parts.get(0),!truth,fields);
        else if(e.kind==AND||e.kind==OR){
            for(Expression p:e.parts)guardedInputs(p,truth,fields);
        }else if(!truth&&missingCall(e)){
            for(Expression p:e.parts)if(p.kind==NAME)fields.add(p.text);
        }else if(truth&&e.kind==COMPARE){
            for(Expression p:e.parts)if(p.kind==NAME&&singleGuard(e,p.text))fields.add(p.text);
        }
    }
    /** Does this fill cover the rows excluded by the original qualifier? */
    private static boolean completeFill(Expression test,String flag,boolean plain,Set<String> fields){
        if(test.covers(flag,true,!plain))return true;
        if(test.kind==AND||test.kind==OR){
            boolean one=test.kind==OR;
            for(Expression p:test.parts)if(completeFill(p,flag,plain,fields)==one)return one;
            return !one;
        }
        if(fields.isEmpty())return false;
        for(String field:fields)if(!test.covers(field,true,true))return false;
        return true;
    }
    private static final class Prerequisite {
        final String title,detail;
        Prerequisite(String title,String detail){this.title=title;this.detail=detail;}
        static final Prerequisite NONE=new Prerequisite("","");
        static final Prerequisite SCOPED=new Prerequisite("","Keep any existing cohort and observation range restrictions. ");
    }
    private static final java.util.regex.Pattern RANGE=java.util.regex.Pattern.compile(
        "(?i)\\sin\\s+((?:f|l|-?\\d+)(?:\\s*/\\s*(?:l|-?\\d+))?)(?=\\s|,|$)");
    /** A repeated observation range is meaningful only in the same order. */
    private static boolean sameRange(Checks c,int at,Checks.Parsed source){
        var m=RANGE.matcher(source.body);
        if(!m.find())return false;
        String range=m.group(1).replaceAll("\\s+","");
        if(range.matches("(?i)[1f]/(?:l|-1)"))return true;
        if(!sameOrder(c,at))return false;
        Checks.Parsed current=c.items().get(c.at()).syntax();
        var next=RANGE.matcher(current.body);
        return next.find()&&range.equalsIgnoreCase(next.group(1).replaceAll("\\s+",""));
    }
    private static boolean sameOrder(Checks c,int at){
        // definition() has already ruled out commands that change the
        // sample. Reads can intervene, but ordering is significant here.
        for(int i=at;i<=c.at();i++){
            Checks.Parsed p=c.items().get(i).syntax();
            if(p.command.equals("sort")||p.command.equals("gsort")||p.head.strip().startsWith("by"))return false;
        }
        return true;
    }
    private static boolean cohort(Expression e){
        if(e.kind==NAME||e.kind==NOT&&e.parts.get(0).kind==NAME)return true;
        if(e.kind==AND&&e.parts.size()<=8){
            for(Expression part:e.parts)if(!cohort(part))return false;
            return true;
        }
        if(e.kind!=COMPARE||!e.text.equals("=="))return false;
        int i=e.parts.get(0).kind==NAME?0:1;
        return e.parts.get(i).kind==NAME&&e.parts.get(1-i).kind==NUMBER;
    }
    /** A numeric bound may restrict the rows where the flag is assigned.
     * Within the flag expression, keep bounds distinct from simple bits. */
    private static boolean subset(Expression gate){
        if(gate.kind==AND){
            if(gate.parts.size()>8)return false;
            for(Expression term:gate.parts)if(!subset(term)){
                // Guarding the bounded field can leave the flag unassigned
                // for its missing codes even when the bound alone held.
                String field=GuardAdvice.measuredName(term);
                if(field==null||gate.parts.stream().noneMatch(p->field.equals(boundField(p))))return false;
            }
            return true;
        }
        return cohort(gate)||boundField(gate)!=null;
    }
    private static boolean literal(Expression e){
        return e.kind==NUMBER&&e.text.length()<=32&&!e.text.startsWith("--")&&e.text.indexOf('(')<0
            &&Double.isFinite(e.value());
    }
    private static String boundField(Expression e){
        if(e.kind==COMPARE){
            int i=e.parts.get(0).kind==NAME?0:1;
            Expression field=e.parts.get(i);
            if(field.kind==NAME&&literal(e.parts.get(1-i)))return field.text;
        }else if(e.kind==CALL&&e.text.equals("inrange")&&e.parts.size()==3&&e.parts.get(0).kind==NAME
                 &&literal(e.parts.get(1))&&literal(e.parts.get(2)))return e.parts.get(0).text;
        return null;
    }
    /** Stata compares both spellings of zero as equal. */
    private static Expression normalZero(Expression bound){
        List<Expression> parts=null;
        for(int i=0;i<bound.parts.size();i++){
            Expression p=bound.parts.get(i);
            if(p.kind!=NUMBER||!p.text.startsWith("-")||p.value()!=0)continue;
            if(parts==null)parts=new ArrayList<>(bound.parts);
            parts.set(i,Expression.of(NUMBER,"0",List.of()));
        }
        return parts==null?bound:Expression.of(bound.kind,bound.text,parts);
    }
    /** On any excluded row the flag is still missing or a previous
     * zero fill has already assigned it. Keep every other restriction. */
    private static Expression fillOnMissing(Expression test,String flag){
        if(test.kind!=AND||test.parts.size()>8)return test;
        Expression rest=null;
        for(Expression part:test.parts)if(!part.covers(flag,true,true)){
            if(rest!=null)return null;
            rest=part;
        }
        return rest;
    }
    /** Outside a numeric qualifier either the branch must fail, or a
     * zero fill must apply. Literal comparisons and inrange change truth
     * only at their endpoints. Include both open sides and missing codes. */
    private static boolean coveredBounds(Expression gate,List<Expression> terms,String flag){
        if(terms.isEmpty()||terms.size()>8)return false;
        if(gate.kind==AND&&gate.parts.size()<=8){
            for(Expression term:gate.parts)if(!coveredBounds(term,terms,flag))return false;
            return true;
        }
        String field=boundField(gate);
        if(field==null){
            if(flag==null)return false;
            String measured=GuardAdvice.measuredName(gate);
            if(measured!=null)for(Expression term:terms)if(term.decides(measured,true,v->false))return true;
            return false;
        }
        boolean fill=flag!=null;
        int count=0;
        List<Expression> tests=null;
        for(Expression term:terms){
            for(Expression test:term.kind==(fill?OR:AND)?term.parts:List.of(term)){
                if(++count>8)return false;
                if(fill)test=fillOnMissing(test,flag);
                if(test==null||!field.equals(boundField(test)))continue;
                if(tests==null)tests=new ArrayList<>();
                tests.add(normalZero(test));
            }
        }
        if(tests==null)return false;
        gate=normalZero(gate);
        if(!coveredAt(field,gate,tests,fill,'.',0))return false;
        for(int i=-1;i<tests.size();i++)for(Expression part:(i<0?gate:tests.get(i)).parts){
            if(part.kind==NAME)continue;
            double x=part.value();
            if(!coveredAt(field,gate,tests,fill,(char)0,x)||
               !coveredAt(field,gate,tests,fill,(char)0,Math.nextDown(x))||
               !coveredAt(field,gate,tests,fill,(char)0,Math.nextUp(x)))return false;
        }
        return true;
    }
    private static boolean coveredAt(String field,Expression gate,List<Expression> tests,boolean fill,char code,double x){
        if(Boolean.TRUE.equals(gate.at(field,code,x)))return true;
        for(Expression test:tests)if(Boolean.valueOf(fill).equals(test.at(field,code,x)))return true;
        return false;
    }
    /** A fill on the other numeric code covers the excluded cohort only
     * if every row has one of the two codes and that column is unchanged. */
    private static boolean oppositeCodes(Expression gate,Expression fill){
        if(gate.kind!=COMPARE||fill.kind!=COMPARE||!gate.text.equals("==")||!fill.text.equals("=="))return false;
        String field=comparedName(gate);
        if(field==null||!field.equals(comparedName(fill)))return false;
        double a=gate.parts.get(gate.parts.get(0).kind==NAME?1:0).value();
        double b=fill.parts.get(fill.parts.get(0).kind==NAME?1:0).value();
        return a==0&&b==1||a==1&&b==0;
    }
    private static boolean binaryInput(Checks c,int at,String field){
        if(at<2||at>16||!c.items().get(0).key.strip().equals("clear"))return false;
        for(int i=at-1;i>=2;i--){
            Checks.Parsed p=plain(c,i);
            if(p==null||!UNCHANGED.contains(p.command))return false;
        }
        return c.guards.likely.literalBit(c.items().get(1),c.items().get(2),field);
    }
    /** The score may be one arm of a flag with an independent override.
     * Never transfer a guard from one arm to another. */
    private static Expression scoreArm(Expression value){
        if(value.kind!=OR)return value;
        if(value.parts.size()>8)return null;
        Expression arm=null;
        for(Expression part:value.parts)if(!cohort(part)){
            if(arm!=null)return null;
            arm=part;
        }
        return arm;
    }
    private static String comparedName(Expression value){
        if(value.kind!=COMPARE)return null;
        int i=value.parts.get(0).kind==NAME?0:1;
        Expression score=value.parts.get(i);
        return score.kind==NAME&&value.parts.get(1-i).kind==NUMBER?score.text:null;
    }
    /** Zero for a missing input applies only where generate runs. */
    private static String inlineScreen(Expression arm){
        if(arm==null||arm.kind!=AND||arm.parts.size()>8)return null;
        String score=null;
        Set<String> measured=new HashSet<>();
        for(Expression part:arm.parts){
            if(part.kind==NOT&&missingCall(part.parts.get(0))){
                for(Expression arg:part.parts.get(0).parts)if(arg.kind==NAME)measured.add(arg.text);
            }else if(!cohort(part)){
                String guard=GuardAdvice.measuredName(part);
                if(guard!=null)measured.add(guard);
                else{
                    if(score!=null)return null;
                    score=comparedName(part);
                    if(score==null)return null;
                }
            }
        }
        return measured.contains(score)?score:null;
    }
    /** Screening the measured score can leave a binary flag unassigned
     * outside the cohort or range. If the score itself is still at risk,
     * keep the original comparison warning and its two-step guidance. */
    private static String screenedScore(Expression value,Set<String> known,List<Expression> fills,Set<String> writes){
        String score=comparedName(value);
        if(score==null)return inlineScreen(scoreArm(value));
        if(changed(writes,score))return null;
        if(known.contains(score))return score;
        for(Expression fill:fills)if(fill.covers(score,true,true))return score;
        return null;
    }
    /** Null means no selector risk. Otherwise identify any upstream problem
     * to address before recommending a stand-alone selector change. */
    private static Prerequisite guardedFlag(Checks c,String name,Set<String> known,List<Expression> branch){
        if(known.contains(name)||c.guards.safe(name))return null;
        Set<String> writes=new HashSet<>();
        List<Expression> fills=new ArrayList<>();
        int at=definition(c,c.at(),name,writes,fills);
        if(at<0)return null;
        Checks.Parsed p=c.items().get(at).syntax();
        if(!p.command.equals("generate"))return null;
        Guards.Assignment a=p.note.assign();
        if(a.type.startsWith("str"))return null;
        Expression value=a.result(),gate=a.where();
        if(gate==null&&a.ranged()&&p.note.tests().size()==1)gate=p.note.tests().get(0);
        boolean plain=true;
        if(gate==null&&value.kind==CALL&&value.text.equals("cond")&&value.parts.size()==3){
            if(value.parts.get(2).kind==MISSING){
                plain=value.parts.get(2).text.equals(".");
                gate=value.parts.get(0);value=value.parts.get(1);
            }else if(value.parts.get(1).kind==MISSING){
                plain=value.parts.get(1).text.equals(".");
                gate=Expression.of(NOT,"!",List.of(value.parts.get(0)));value=value.parts.get(2);
            }
        }
        if(!value.logical()||plain&&known.contains("."+name))return null;
        if(gate==null){
            if(!a.ranged()||!p.note.tests().isEmpty()||!RANGE.matcher(p.body).find()||sameRange(c,at,p))return null;
            gate=Expression.of(NUMBER,"1",List.of());
        }
        Set<String> fields=new LinkedHashSet<>();
        // A qualifier such as x!=. leaves the flag missing at plain dot
        // even when the source cannot contain extended missing codes.
        for(String v:gate.holds(true,c.guards.own))fields.add(v.startsWith(".")?v.substring(1):v);
        Set<String> gateNames=new HashSet<>();
        gate.names(gateNames);
        boolean original=gateNames.stream().noneMatch(field->changed(writes,field))
            &&(!gateNames.contains("_n")&&!gateNames.contains("_N")||sameOrder(c,at));
        boolean scope=!a.ranged()||sameRange(c,at,p);
        if(scope&&original&&(measured(gate,true,known,c.guards)||gate.requiredBy(branch)
            ||(gate.kind==AND?repeated(gate,branch,known,c.guards,Set.of()):coveredBounds(gate,branch,null))))return null;
        // A conditional guard can protect just one part of a compound
        // comparison. A standalone disjunction such as x<. | missing(x)
        // need not exclude any rows.
        if((value.kind==AND||value.kind==OR)&&gateNames.size()>1)
            guardedInputs(gate,true,fields);
        boolean limited=subset(gate);
        if(!fills.isEmpty()){
            Set<String> covered=scope&&original&&measured(gate,true,fields,c.guards)?fields:Set.of();
            boolean group=scope&&original&&limited,opposite=false;
            for(Expression fill:fills){
                if(completeFill(fill,name,plain,covered)
                    ||group&&fill.requiredBy(List.of(Expression.of(NOT,"!",List.of(gate)))))return null;
                if(group&&oppositeCodes(gate,fill))opposite=true;
            }
            if(group&&coveredBounds(gate,fills,name)||opposite&&binaryInput(c,at,comparedName(gate)))return null;
        }
        Set<String> inputs=new LinkedHashSet<>();
        for(String field:fields)if(value.mentions(field))inputs.add(field);
        boolean subgroup=false;
        String screened=null;
        if(inputs.isEmpty()&&(!scope||limited)){
            screened=screenedScore(value,known,fills,writes);
            if(screened!=null)inputs.add(screened);
        }
        if(inputs.isEmpty()){
            Set<String> bits=new LinkedHashSet<>(),binary=new HashSet<>();
            if(gate.kind!=AND||gate.parts.size()<=8)for(Expression term:gate.kind==AND?gate.parts:List.of(gate)){
                String bit=indicator(term);
                if(bit!=null)bits.add(bit);
            }
            // A zero inside the comparison applies only within the
            // generated subset. Outside it the flag remains unassigned.
            Expression arm=scoreArm(value);
            if(arm!=null&&arm.kind==AND&&arm.parts.size()<=8&&(!scope||limited)){
                subgroup=true;
                for(Expression term:arm.parts){
                    String bit=indicator(term);
                    if(bit!=null)bits.add(bit);
                }
            }
            if(bits.isEmpty()&&fields.isEmpty())return null;
            Set<String> tested=new LinkedHashSet<>();
            value.names(tested);
            if(tested.size()+fields.size()+bits.size()<=8)for(String v:tested){
                for(String bit:bits)if(!bit.equals(v)&&related(c,at,v,bit,Guard.INDICATOR)){
                    inputs.add(bit);inputs.add(v);binary.add(bit);
                }
                for(String field:fields)if(related(c,at,v,field,Guard.MEASUREMENT)){inputs.add(field);inputs.add(v);}
            }
            if(!binary.isEmpty()&&scope&&original&&repeated(gate,branch,known,c.guards,binary))return null;
        }
        if(inputs.isEmpty())return null;
        Threshold pair=Threshold.read(value);
        if(pair!=null&&pair.other==null){
            inputs.add(pair.high.text);
            inputs.add(pair.low.text);
        }
        for(String field:inputs){
            // Look at the source when the flag was made. A previous warning
            // can consume the report without repairing the lost values.
            int earlier=c.evidenceAt(at,"narrow source "+field)-Range.OPEN-1;
            if(earlier>=0&&earlier<at){
                Guards.Assignment source=c.items().get(earlier).syntax().note.assign();
                String type=source!=null&&source.type.equals("byte")?"byte":"integer";
                return new Prerequisite("Check "+type+" storage",
                    "If "+(source==null?field:source.target)+" could exceed its original "+type+" range, widen and recompute in double from the original inputs first. ");
            }
            int opening=c.lostOpening(at,field);
            if(opening>0)return new Prerequisite("Check opening balances",
                "Line "+opening+" may erase opening balances of "+field+". Preserve those starting values and recompute the running balance first. ");
        }
        if(pair!=null&&pair.other==null&&!fields.contains(pair.high.text)&&c.evidenceAt(at,pair.high.text)>Range.VOID)
            return new Prerequisite("Check both inputs",
                "A missing "+pair.high.text+" can pass the comparison. For measured pairs check !missing("+
                pair.high.text+", "+pair.low.text+") where the flag is made. ");
        if(screened!=null)return new Prerequisite("","Even with an observed "+screened+", "+name+
            " can be unassigned outside its original cohort or observation range. Keep the other eligibility conditions. ");
        return subgroup||a.ranged()||gate.kind==AND||gate.kind==OR||gate.kind==NOT&&gate.parts.get(0).kind==AND
            ?Prerequisite.SCOPED:Prerequisite.NONE;
    }

    /** Does this exact branch explicitly include or require unknown flags? */
    private static boolean deliberate(Expression test,Expression leaf){
        if(test.kind!=AND&&test.kind!=OR)return false;
        if(test.kind==AND?needsMissing(test,leaf.text):test.covers(leaf.text,true,false))return true;
        for(Expression p:test.parts)if(leaf.from>=p.from&&leaf.to<=p.to)return deliberate(p,leaf);
        return false;
    }
    /** The next write gives the newly selected rows an unknown outcome. */
    private static boolean takenBack(Checks c,String flag){
        Checks.Parsed here=c.items().get(c.at()).syntax();
        if(!here.command.equals("replace")||c.at()+1>=c.items().size())return false;
        Checks.Parsed p=plain(c,c.at()+1);
        if(p==null||!p.command.equals("replace"))return false;
        Guards.Assignment a=p.note.assign();
        return a!=null&&!a.ranged()&&a.result()!=null&&a.result().kind==MISSING&&a.where()!=null
            &&a.target.equals(here.note.assign().target)&&!a.target.equals(flag)&&a.where().covers(flag,true,false);
    }
    private static void selector(Checks c,int pos,Expression e,Expression test,Set<String> known,List<Expression> branch){
        if(e.kind==AND||e.kind==OR){
            if(e.kind==AND){
                known=new HashSet<>(known);
                known.addAll(e.holds(true,c.guards.facts));
                if(branch.isEmpty())branch=e.parts;
                else{branch=new ArrayList<>(branch);branch.addAll(e.parts);}
            }
            for(Expression part:e.parts)selector(c,pos,part,test,known,branch);
            return;
        }
        if(e.kind!=NAME||deliberate(test,e)||takenBack(c,e.text))return;
        Prerequisite first=guardedFlag(c,e.text,known,branch);
        if(first==null)return;
        String exact=e.text+"==1";
        boolean local=first.title.isEmpty();
        c.warn(pos+e.from,pos+e.to,"MISS",local?"Use "+exact+" for known positives":first.title+" before using "+exact,
            first.detail+"A missing "+e.text+" counts as true here. To select only known positives, use "+exact+
            ". Leaving unknown flags missing excludes them from the flag mean. Coding them zero includes them as negatives.",local?exact:"");
    }
    static boolean selects(String cmd,Guards.Assignment a){
        return cmd.equals("keep")||cmd.equals("count")||cmd.equals("drop")||
            cmd.equals("replace")&&a!=null&&a.result()!=null&&a.result().kind==NUMBER&&a.result().value()==1;
    }
    /** The proposed guard can only leave this comparison missing on
     * rows which the same branch already excludes. */
    static boolean excluded(Checks c,String name,Set<String> known){
        if(known.isEmpty())return false;
        Set<String> writes=new HashSet<>();
        int at=definition(c,c.at(),name,writes,null);
        if(at<0)return false;
        Guards.Assignment a=c.items().get(at).syntax().note.assign();
        if(a.some()||a.result().kind!=COMPARE)return false;
        boolean field=false;
        for(Expression x:a.result().parts){
            if(x.kind==NAME){
                if(!known.contains(x.text)||changed(writes,x.text))return false;
                field=true;
            }else if(!x.fixed())return false;
        }
        return field;
    }
    /** Recheck the selector itself even when its source comparison has a
     * complete guard and no longer generates a missing-value warning. */
    static void inspect(Checks c,int pos,String cmd,Guards.Note note){
        if(c.at()==0||note.text.length()>1024)return;
        Guards.Assignment a=cmd.equals("replace")?note.assign():null;
        if(a!=null&&note.text.indexOf('&')>=0&&plain(c,c.at())!=null)fallback(c,pos,a);
        if(selects(cmd,a)&&note.tests().size()==1&&plain(c,c.at())!=null){
            Expression test=note.tests().get(0);
            if(test.kind==NAME||test.kind==AND||test.kind==OR)
                selector(c,pos,test,test,Set.of(),List.of());
        }
    }
    /** A missing out-of-range subscript is a plain dot. A row that exists
     * can instead hold an extended code. Assess that possibility on the
     * column itself, before pooling a lag with the current observation. */
    static Set<String> referenced(Checks c,int pos,Expression e){
        if(e==null||e.kind!=AND||e.parts.size()>24||e.shut-e.open>1024)return Set.of();
        Set<String> plain=new HashSet<>(),complete=new HashSet<>(),current=new HashSet<>();
        Map<String,Expression> tests=new LinkedHashMap<>();
        for(Expression part:e.parts){
            if(part.kind==NOT&&missingCall(part.parts.get(0)))
                for(Expression x:part.parts.get(0).parts)if(x.kind==UNKNOWN)complete.add(x.text);
            if(part.kind!=COMPARE)continue;
            Expression left=part.parts.get(0),right=part.parts.get(1);
            int i=left.kind==UNKNOWN||left.kind==NAME?0:1;
            Expression field=i==0?left:right,bound=i==0?right:left;
            boolean higher=part.text.startsWith(i==0?">":"<");
            if(field.kind==NAME&&higher&&bound.fixed())current.add(field.text);
            if(field.kind!=UNKNOWN||!Table.shifts(field.text))continue;
            String ref=field.text;
            if(bound.kind==MISSING&&bound.text.equals(".")){
                if(part.text.equals("!="))plain.add(ref);
                if(part.text.equals(i==0?"<":">"))complete.add(ref);
            }else if(bound.fixed()){
                if(higher)tests.put(ref,part);
                else if(part.text.startsWith(i==0?"<":">")||part.text.equals("=="))complete.add(ref);
            }
        }
        if(plain.isEmpty()||tests.isEmpty())return Set.of();
        Set<String> handled=new HashSet<>();
        for(Map.Entry<String,Expression> t:tests.entrySet()){
            String ref=t.getKey();
            if(!plain.contains(ref)||complete.contains(ref))continue;
            java.util.regex.Matcher m=Table.SUB.matcher(ref);
            if(!m.matches()||!m.group(2).matches("\\s*_n\\s*[+-]\\s*\\d{1,3}\\s*"))continue;
            String name=m.group(1);
            if(!c.origin.raw(name)||e.asks(name,true,c.guards.own)||c.absentFromData(name))continue;
            handled.add(name);
            if(c.unknown("#source column "+name)<=Range.VOID)continue;
            boolean both=current.contains(name)&&!e.holds(true,c.guards.own).contains(name);
            String guard="!missing("+(both?name+", ":"")+ref+")";
            Expression test=t.getValue();
            c.note(pos+test.from,pos+test.to,"MISS","Check the referenced row for extended missing codes",
                "Excluding . handles an absent row. On a row that exists, an extended missing code such as .a can still pass."+
                " If measured values are required, check "+guard+". Decide whether unknown flags should be zero or missing.","");
        }
        return handled;
    }
    /** The sole local leaf in a strict numeric expression, before lookup.
     * Presence alone does not establish the expansion or its value. */
    static Expression localTerm(Checks c,Expression e){
        return localTerm(c.items().get(c.at()).syntax(),e);
    }
    static Expression localTerm(Checks.Parsed p,Expression e){
        List<Expression> terms=localLeaves(p,e);
        return terms.size()==1?terms.get(0):null;
    }
    static List<Expression> localLeaves(Checks.Parsed p,Expression e){
        if(!p.macro||p.braces||p.frameAt>=0||e==null||!e.smallGuard()||!e.spreads()||p.body.indexOf('$')>=0)return List.of();
        List<Expression> terms=new ArrayList<>();
        ArrayDeque<Expression> todo=new ArrayDeque<>();
        todo.add(e);
        while(!todo.isEmpty()){
            Expression part=todo.removeLast();
            switch(part.kind){
                case SUM:case PRODUCT:case QUOTIENT:case NEGATE:todo.addAll(part.parts);break;
                case NAME:case NUMBER:break;
                case UNKNOWN:
                    if(terms.size()>=4||localName(part)==null)return List.of();
                    terms.add(part);break;
                default:return List.of();
            }
        }
        return terms;
    }
    static String localName(Expression part){
        if(part.kind!=UNKNOWN||part.text.length()<3||!part.text.startsWith("`")||!part.text.endsWith("'"))return null;
        String name=part.text.substring(1,part.text.length()-1);
        return Logic.ARG.matcher(name).matches()?name:null;
    }
    static Set<String> localTerms(Checks c,Expression e){
        Set<String> names=new LinkedHashSet<>();
        for(Expression leaf:localLeaves(c.items().get(c.at()).syntax(),e))names.add(localName(leaf));
        return names;
    }
    /** The macro itself must be measured on every admitted branch. */
    static boolean localGuard(Expression where,String token){
        return where!=null&&where.smallGuard()&&localGuard(where,token,0);
    }
    private static boolean localGuard(Expression e,String token,int depth){
        if(depth>12)return false;
        if(e.kind==AND||e.kind==OR){
            for(Expression part:e.parts){
                boolean held=localGuard(part,token,depth+1);
                if(e.kind==AND&&held)return true;
                if(e.kind==OR&&!held)return false;
            }
            return e.kind==OR&&!e.parts.isEmpty();
        }
        if(e.kind==NOT&&missingCall(e.parts.get(0)))
            for(Expression part:e.parts.get(0).parts)if(part.kind==UNKNOWN&&part.text.equals(token))return true;
        return false;
    }
    /** For evidence only. Leave the original expression intact if a
     * required binding is unresolved. Parent spans stay on the source. */
    private static Expression localNumbers(Checks c,Expression e,List<Expression> terms){
        Expression out=e;
        for(Expression term:terms){
            String value=CommandChecks.numericLocal(c,localName(term));
            Expression n=value==null?null:Expression.all(value);
            if(n==null||!literal(n))return e;
            out=out.instead(term,n);
        }
        return out;
    }
    static Expression localArithmetic(Checks c,Expression e){
        return localNumbers(c,e,localLeaves(c.items().get(c.at()).syntax(),e));
    }
    static Expression localCondition(Checks c,Expression where){
        return localNumbers(c,where,localBounds(c,where,null));
    }
    private static List<Expression> localBounds(Checks c,Expression where,Set<String> inputs){
        Checks.Parsed p=c.items().get(c.at()).syntax();
        if(!p.macro||where==null||!where.smallGuard()||p.braces||p.frameAt>=0||p.body.indexOf('$')>=0)return List.of();
        List<Expression> terms=new ArrayList<>();
        ArrayDeque<Expression> todo=new ArrayDeque<>();
        todo.add(where);
        while(!todo.isEmpty()){
            Expression test=todo.removeFirst();
            // Only substitute required bounds. For conditional advice,
            // inspect alternatives but keep their original logical scope.
            if(test==where&&test.kind==AND||inputs!=null&&(test.kind==AND||test.kind==OR)){
                todo.addAll(test.parts);
                continue;
            }
            if(test.kind!=COMPARE)continue;
            int i=test.parts.get(0).kind==NAME?0:1;
            Expression term=test.parts.get(1-i);
            if(test.parts.get(i).kind!=NAME)continue;
            if(inputs!=null&&(inputs.contains(test.parts.get(i).text)||test.text.equals("!=")))continue;
            // Keep textual arithmetic intact. Substitution here could
            // regroup an unparenthesized expression such as 2+3.
            if(localName(term)==null&&(inputs==null||!term.strict().isEmpty()||localLeaves(p,term).isEmpty()))continue;
            if(terms.size()>=4)return List.of();
            terms.add(term);
        }
        return terms;
    }
    /** A subgroup or alternative can expose independent inputs even
     * when the cutoff cannot be evaluated. Never infer the cutoff. */
    static Set<String> localGroups(Checks c,String target,Expression value,Expression where){
        if(where==null||!where.smallGuard()||value==null||!value.smallGuard()||!arithmetic(value,0))return Set.of();
        Set<String> inputs=value.strict();
        if(inputs.isEmpty()||inputs.size()>12)return Set.of();
        List<Expression> bounds=localBounds(c,where,inputs);
        if(bounds.isEmpty())return Set.of();
        boolean simple=false;
        for(Expression term:bounds){
            String name=localName(term);
            if(name==null)continue;
            simple=true;
            if(localGuard(where,term.text)&&CommandChecks.localDot(c,name))return Set.of();
        }
        if(!simple){
            // Prefer the expanded condition on known rows. If alignment
            // is unknown, callers still need a source of missing values.
            Set<String> exposed=new LinkedHashSet<>();
            for(String field:inputs)if(!field.equals(target)&&
                (c.unknown("input loss "+target+" "+field)==Values.INPUT_LOSS
                    ||CommandChecks.possibleGap(c,target,field)))exposed.add(field);
            return exposed;
        }
        if(!inputs.contains(target))return inputs;
        Set<String> names=new LinkedHashSet<>(inputs);
        names.remove(target);
        return names;
    }
    /** A direct quotient with a constant shift in its denominator. A
     * measured local can still make the shift zero. Null leaves ordinary
     * checks in force. Empty means the entire update is screened out. */
    static String computedDivisor(Checks c,Expression value,Expression where){
        if(value==null||value.kind!=QUOTIENT&&value.kind!=COMPARE||!value.smallGuard()
            ||where!=null&&!where.smallGuard())return null;
        Expression q=value;
        if(value.kind==COMPARE){
            int high=value.text.startsWith(">")?0:value.text.startsWith("<")?1:-1;
            if(high<0||!literal(value.parts.get(1-high)))return null;
            q=value.parts.get(high);
        }
        if(q.kind!=QUOTIENT)return null;
        Expression d=q.parts.get(1);
        if(d.kind!=SUM)return null;
        Expression n=q.parts.get(0);
        if(!arithmetic(n,0)){
            n=n.kind==UNKNOWN?constantTerm(c,n):localArithmetic(c,n);
            if(n==null||!arithmetic(n,0))return null;
        }
        Expression a=constantTerm(c,d.parts.get(0)),b=constantTerm(c,d.parts.get(1));
        if(a==null||b==null)return null;
        boolean missing=a.kind==MISSING||b.kind==MISSING;
        if(!missing&&a.value()!=(d.text.equals("-")?b.value():-b.value()))return null;
        if(screenedDivision(where,d,a,b,0))return "";
        return missing?"The denominator is missing, so the quotient is missing.":
            "The denominator evaluates to zero, so division returns missing.";
    }
    private static Expression constantTerm(Checks c,Expression term){
        String name=localName(term);
        if(name!=null){
            String number=CommandChecks.numericLocal(c,name);
            if(number==null)return CommandChecks.localDot(c,name)?Expression.of(MISSING,".",List.of()):null;
            term=Expression.all(number);
        }
        if(term==null)return null;
        return term.kind==MISSING||literal(term)&&Math.abs(term.value())<8.9e307?term:null;
    }
    /** A strict arithmetic term containing the same missing operand or
     * the same undefined division cannot pass a whole-term measurement. */
    private static boolean shiftedMissing(Expression p,Expression d,Expression a,Expression b,int depth){
        if(depth>12)return false;
        if(p.kind==QUOTIENT&&sameTerms(p.parts.get(1),d)||a.kind==MISSING&&sameTerms(p,d.parts.get(0))
            ||b.kind==MISSING&&sameTerms(p,d.parts.get(1)))return true;
        if(p.kind==SUM||p.kind==PRODUCT||p.kind==QUOTIENT||p.kind==NEGATE)
            for(Expression x:p.parts)if(shiftedMissing(x,d,a,b,depth+1))return true;
        return false;
    }
    private static boolean screenedDivision(Expression gate,Expression d,
                                             Expression a,Expression b,int depth){
        if(gate==null||depth>12)return false;
        if(literal(gate))return gate.value()==0;
        if(gate.kind==AND||gate.kind==OR){
            for(Expression p:gate.parts){
                boolean safe=screenedDivision(p,d,a,b,depth+1);
                if(gate.kind==AND&&safe)return true;
                if(gate.kind==OR&&!safe)return false;
            }
            return gate.kind==OR&&!gate.parts.isEmpty();
        }
        if(gate.kind==NOT&&missingCall(gate.parts.get(0))){
            for(Expression p:gate.parts.get(0).parts)
                if(shiftedMissing(p,d,a,b,0))return true;
        }
        if(gate.kind!=COMPARE)return false;
        for(int i=0;i<2;i++){
            Expression p=gate.parts.get(i),limit=gate.parts.get(1-i);
            if(!literal(limit)&&!(limit.kind==MISSING&&limit.text.equals(".")&&gate.text.equals(i==0?"<":">")))continue;
            char code=0;
            double x=0;
            if(shiftedMissing(p,d,a,b,0))code='.';
            else if(!sameTerms(p,d)){
                Expression v=sameTerms(p,d.parts.get(0))?a:sameTerms(p,d.parts.get(1))?b:null;
                if(v==null)continue;
                x=v.value();
            }
            Expression bound=gate.instead(p,Expression.of(NAME,"divisor",List.of()));
            if(Boolean.FALSE.equals(normalZero(bound).at("divisor",code,x==0?0:x)))return true;
        }
        return false;
    }
    static Set<String> localDivisors(Checks c,Expression value,Expression where){
        if(where!=null&&!where.smallGuard()||localLeaves(c.items().get(c.at()).syntax(),value).isEmpty())return Set.of();
        Set<String> divisors=new LinkedHashSet<>();
        ArrayDeque<Expression> todo=new ArrayDeque<>();
        todo.add(value);
        while(!todo.isEmpty()){
            Expression part=todo.removeLast();
            if(part.kind==QUOTIENT){
                Expression d=zeroFactor(part.parts.get(1));
                String name=localName(d);
                if(name!=null&&!localNonzero(where,d,0))divisors.add(name);
            }
            todo.addAll(part.parts);
        }
        return divisors;
    }
    /** If a literal zero is ruled out by the selector, no row can reach
     * this update, including a row with other missing inputs. */
    static boolean excludedZero(Checks c,Expression value,Expression where){
        if(value==null||where==null||!where.smallGuard()||!division(value))return false;
        Set<String> all=localDivisors(c,value,null);
        if(all.isEmpty())return false;
        Set<String> admitted=localDivisors(c,value,where);
        for(String name:all)if(!admitted.contains(name)&&CommandChecks.localZero(c,name))return true;
        return false;
    }
    private static boolean localNonzero(Expression e,Expression divisor,int depth){
        if(e==null||depth>12)return false;
        if(e.kind==AND||e.kind==OR){
            for(Expression part:e.parts){
                boolean safe=localNonzero(part,divisor,depth+1);
                if(safe&&e.kind==AND)return true;
                if(!safe&&e.kind==OR)return false;
            }
            return e.kind==OR&&!e.parts.isEmpty();
        }
        return testsDivisor(e,divisor);
    }
    /** A strict numeric calculation. Functions with
     * their own missing-value policies need a different proof. */
    static boolean arithmetic(Expression e,int depth){
        if(depth>12)return false;
        switch(e.kind){
            case NAME:return Logic.ARG.matcher(e.text).matches()&&!e.text.equals("_n")&&!e.text.equals("_N");
            case NUMBER:return true;
            case NEGATE:case SUM:case PRODUCT:case QUOTIENT:break;
            default:return false;
        }
        for(Expression part:e.parts)if(!arithmetic(part,depth+1))return false;
        return true;
    }
    /** A guard on one comparison cannot protect a different arm that
     * admits a missing input and can still replace a measured target. */
    private static boolean bypass(Expression e,String target,String input,int from,int to,Expression.Facts facts){
        if(e==null||from<e.from||to>e.to)return false;
        while(e.kind==AND||e.kind==OR){
            Expression here=null;
            boolean other=false;
            for(Expression part:e.parts){
                if(part.from<=from&&part.to>=to)here=part;
                else if(e.kind==OR&&!part.holds(true,facts).contains(input)&&!needsMissing(part,target))other=true;
            }
            if(here==null)return false;
            if(other)return true;
            e=here;
        }
        return false;
    }
    /** When the repeated verb masks the assignment, a local guard can
     * still leave a different arithmetic input missing on eligible rows. */
    static String exposed(Checks c,String target,Expression e,Expression where,Expression.Risk risk,boolean repeated){
        if(e==null||where==null||!arithmetic(e,0)||risk.name.equals(target))return null;
        Set<String> fields=e.strict();
        if(!fields.contains(risk.name))return null;
        if(bypass(where,target,risk.name,risk.from,risk.to,c.guards.own))return risk.name;
        if(!repeated||fields.size()==1)return null;
        Set<String> measured=where.holds(true,c.guards.own);
        for(String field:fields){
            if(field.equals(target)||field.equals(risk.name)||measured.contains(field)
                ||where.asks(field,true,c.guards.own))continue;
            if(c.unknown(field)!=Range.NEVER||c.unknown("#"+field)!=Range.NEVER)return field;
        }
        return null;
    }
    private static boolean cutoff(Expression e,Set<String> inputs,Set<String> required,String target,Expression alternative){
        if(e.kind==AND||e.kind==OR){
            boolean found=false;
            if(e.kind==OR&&alternative==null)alternative=e;
            for(Expression part:e.parts)found|=cutoff(part,inputs,required,target,alternative);
            return found;
        }
        if(e.kind!=COMPARE||!e.text.startsWith(">")&&!e.text.startsWith("<"))return false;
        int high=e.text.startsWith(">")?0:1;
        Expression a=e.parts.get(high),b=e.parts.get(1-high);
        if(a.kind!=NAME||!inputs.contains(a.text))return false;
        if(b.kind==NAME&&!b.text.equals(a.text)&&Logic.ARG.matcher(b.text).matches()){
            if(required!=null)required.add(b.text);
            return true;
        }
        return b.fixed()&&(inputs.size()>1||alternative!=null&&target!=null&&!target.equals(a.text)
            &&bypass(alternative,target,a.text,e.from,e.to,v->false));
    }
    static Set<String> required(Expression where,Set<String> inputs){
        Set<String> required=new LinkedHashSet<>(inputs);
        cutoff(where,inputs,required,null,null);
        return required;
    }
    static Set<String> operands(String target,Expression e,Expression where){
        if(e==null||where==null||!e.smallGuard()||!where.smallGuard()||!arithmetic(e,0))return Set.of();
        if(!e.spreads()&&(e.kind!=NAME||e.text.equals(target)||where.kind!=OR))return Set.of();
        Set<String> all=e.strict();
        if(all.isEmpty()||all.size()>12||!cutoff(where,all,null,target,null)||Logic.overwriteInput(target,e,where)!=null)return Set.of();
        return all;
    }
    /** Strict input names for a numeric update selected by a literal
     * subgroup or cutoff. Keep the comparison policy independent. */
    static Set<String> groupInputs(String target,Expression e,Expression where){
        if(e==null||where==null||!where.smallGuard()||!arithmetic(e,0))return Set.of();
        return groupFields(target,e.strict(),where);
    }
    static Set<String> groupFields(String target,Set<String> inputs,Expression where){
        if(where==null||!where.smallGuard()||inputs.isEmpty()||inputs.size()>12||groupTest(where,inputs,target)==null)return Set.of();
        // A comparison on the sole operand already has its own guard.
        if(inputs.size()==1&&Logic.thresholdOf(where,inputs.iterator().next()))return Set.of();
        if(!inputs.contains(target))return inputs;
        if(inputs.size()==1)return Set.of();
        Set<String> other=new LinkedHashSet<>(inputs);
        other.remove(target);
        return other;
    }
    /** Every selected row must meet each conjunct. A comparison on
     * one arm of a disjunction cannot establish the subgroup. */
    private static Expression groupTest(Expression where,Set<String> inputs,String target){
        if(where.kind==AND){
            for(Expression part:where.parts){
                Expression e=groupTest(part,inputs,target);
                if(e!=null)return e;
            }
        }else if(where.kind==COMPARE&&!where.text.equals("!=")){
            String name=boundField(where);
            if(name!=null&&(inputs.size()>1||!inputs.contains(name)||name.equals(target)))return where;
        }
        return null;
    }
    /** A literal equality already requires its field to be measured.
     * Checking that same field separately does not guard another input. */
    static String measuredGroup(Expression where){
        if(where==null||!where.smallGuard())return null;
        Expression test=groupTest(where,Set.of(),null);
        return test!=null&&test.text.equals("==")?boundField(test):null;
    }
    /** A direct row test used to assign one exceptional value. */
    private static double rowNumber(Expression e){
        if(e.kind!=CALL||!e.text.equals("cond")||e.parts.size()!=3)return Double.NaN;
        Expression test=e.parts.get(0);
        if(test.kind!=COMPARE||!test.text.equals("=="))return Double.NaN;
        int i=test.parts.get(0).kind==NAME?0:1;
        Expression row=test.parts.get(i),n=test.parts.get(1-i);
        if(row.kind!=NAME||!row.text.equals("_n")||!literal(n))return Double.NaN;
        double k=n.value();
        return k>0&&k==Math.rint(k)?k:Double.NaN;
    }
    /** Exactly representable even in the narrowest numeric storage. */
    private static boolean exactInteger(Expression e){
        if(!literal(e))return false;
        double d=e.value();
        return d>=-127&&d<=100&&d==Math.rint(d);
    }
    /** A lone missing input cannot erase a recorded value when its row
     * fails a cutoff or the original value on that row is already plain dot. */
    static boolean screens(Checks c,String input,Expression where,String target){
        return Boolean.FALSE.equals(selectedGap(c,input,where,target,false));
    }
    /** False rules out loss through this field. True requires a known row
     * with the missing input, a measured target and every condition met.
     * Otherwise a conditional warning may still be appropriate. */
    static Boolean selectedGap(Checks c,String input,Expression where,String target,boolean verify){
        if(where==null||!where.smallGuard()||groupTest(where,Set.of(),null)==null)return null;
        Map<String,Expression> facts=new HashMap<>();
        Set<String> needed=new HashSet<>();
        where.names(needed);
        needed.add(input);
        needed.add(target);
        int filled=0,observations=0;
        boolean restored=false;
        // Use the same bounded read history as the declaration check.
        // Reordering rows still invalidates the _n proof.
        for(int i=c.at(),n=0;n<CommandChecks.HISTORY_WRITES&&(verify||!needed.isEmpty());n++){
            i=CommandChecks.previousWrite(c,i);
            if(i<0)break;
            Checks.Item item=c.items().get(i);
            Checks.Parsed p=item.key.length()>1024&&CommandChecks.paddedAssignment(item)?item.syntax():plain(c,i);
            if(p==null||!p.head.isEmpty()||item.inProgram||p.repeat!=null)break;
            if(verify&&p.command.equals("set")){
                String[] words=Rx.split(p.body.strip(),"\\s+");
                if(words.length==3&&words[0].equals("set")&&words[1].equals("obs")&&Rx.matches(words[2],"[1-9][0-9]{0,8}"))
                    observations=Integer.parseInt(words[2]);
                break;
            }
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("=")||a.result()==null||a.type.startsWith("str"))break;
            // One literal fill can cover a single missing slot, whether
            // introduced by cond() or by a write to that exact observation.
            if(!restored&&needed.contains(input)&&p.command.equals("replace")&&a.target.equals(input)
                &&a.ranged()&&a.where()==null&&(filled==0?exactInteger(a.result()):a.result().kind==MISSING)){
                String tail=a.value.substring(a.result().shut);
                var range=RANGE.matcher(tail);
                if(!range.find()||!tail.substring(0,range.start()).isBlank()||!tail.substring(range.end()).isBlank()
                    ||!Rx.matches(range.group(1),"[1-9][0-9]{0,8}"))break;
                int at=Integer.parseInt(range.group(1));
                if(filled==0)filled=at;
                else if(at==filled)restored=true;
                else break;
                continue;
            }
            if(!p.command.equals("generate")||a.some())break;
            if(needed.remove(a.target))facts.put(a.target,a.result());
        }
        Expression source=facts.get(input),prior=facts.get(target);
        if(source==null)return null;
        if(restored)return prior!=null&&exactInteger(source)?Boolean.FALSE:null;
        double row=rowNumber(source);
        if(Double.isNaN(row)||source.parts.get(1).kind!=MISSING||!exactInteger(source.parts.get(2)))return null;
        if(filled!=0)return prior!=null&&row==filled?Boolean.FALSE:null;
        if(prior!=null&&rowNumber(prior)==row&&prior.parts.get(1).kind==MISSING
            &&prior.parts.get(1).text.equals("."))return false;
        Boolean selected=admits(where,facts,row);
        if(Boolean.FALSE.equals(selected))return false;
        if(observations==0)return null;
        if(row>observations)return false;
        Expression recorded=atRow(prior,row);
        return recorded!=null&&exactInteger(recorded)?selected:null;
    }
    /** Only evaluate literal branches at an established observation. */
    private static Expression atRow(Expression value,double row){
        while(value!=null&&value.kind==CALL){
            double at=rowNumber(value);
            if(Double.isNaN(at))return null;
            value=value.parts.get(at==row?1:2);
        }
        return value;
    }
    private static Boolean admits(Expression e,Map<String,Expression> facts,double row){
        if(e.kind==AND||e.kind==NOT&&missingCall(e.parts.get(0))){
            boolean known=true;
            for(Expression part:e.kind==AND?e.parts:e.parts.get(0).parts){
                if(e.kind==AND){
                    Boolean selected=admits(part,facts,row);
                    if(Boolean.FALSE.equals(selected))return false;
                    if(selected==null)known=false;
                }else{
                    Expression value=part.kind==NAME?atRow(facts.get(part.text),row):null;
                    if(value!=null&&value.kind==MISSING)return false;
                    if(value==null||!exactInteger(value))known=false;
                }
            }
            return known?Boolean.TRUE:null;
        }
        if(e.kind!=COMPARE)return null;
        String name=boundField(e);
        if(name==null){
            Expression value=atRow(facts.get(GuardAdvice.measuredName(e)),row);
            if(value!=null&&value.kind==MISSING)return false;
            return value!=null&&exactInteger(value)?Boolean.TRUE:null;
        }
        Expression value=atRow(facts.get(name),row);
        if(value==null||value.kind!=MISSING&&!exactInteger(value))return null;
        int i=e.parts.get(0).kind==NAME?0:1;
        double x=value.kind==MISSING?Double.POSITIVE_INFINITY:value.value(),limit=e.parts.get(1-i).value();
        double a=i==0?x:limit,b=i==0?limit:x;
        switch(e.text){
            case "==":return a==b;
            case ">":return a>b;
            case ">=":return a>=b;
            case "<":return a<b;
            case "<=":return a<=b;
            default:return null;
        }
    }
    /** If a finite high side wins an ordered comparison, the low side must
     * also be finite. A finite low side alone gives no such protection. */
    private static boolean belowFinite(Expression e,String input,Table.View rows){
        if(e.kind==AND)for(Expression part:e.parts)if(belowFinite(part,input,rows))return true;
        if(e.kind!=COMPARE||!e.text.startsWith(">")&&!e.text.startsWith("<"))return false;
        int high=e.text.startsWith(">")?0:1;
        Expression a=e.parts.get(high),b=e.parts.get(1-high);
        return b.kind==NAME&&b.text.equals(input)&&a.kind==NAME&&rows.miss(a.text)==Range.NEVER;
    }
    static boolean division(Expression e){
        if(e.kind==QUOTIENT)return true;
        for(Expression part:e.parts)if(division(part))return true;
        return false;
    }
    /** Restrict indirect denominators to simple forms where a zero
     * in one named field necessarily makes the denominator zero. */
    private static String zeroSource(Expression d){
        if(d.kind!=PRODUCT&&(d.kind!=SUM||!d.text.equals("+")))return null;
        Expression a=d.parts.get(0),b=d.parts.get(1);
        if(d.kind==SUM)return a.kind==NAME&&b.kind==NAME&&a.text.equals(b.text)?a.text:null;
        if(b.kind==NAME){Expression t=a;a=b;b=t;}
        return a.kind==NAME&&literal(b)&&b.value()!=0&&Math.abs(b.value())<=8.9e307?a.text:null;
    }
    private static void divisors(Expression e,Set<String> out,boolean scaled){
        if(e.kind==QUOTIENT&&e.parts.size()==2){
            Expression d=e.parts.get(1);
            String name=d.kind==NAME?d.text:scaled?zeroSource(d):null;
            if(name!=null)out.add(name);
        }
        for(Expression part:e.parts)divisors(part,out,scaled);
    }
    /** A measured denominator may be zero. Consider named
     * divisors only, and leave row reachability to the caller. */
    static Set<String> zeroDivisors(Expression e,Expression where){
        if(where==null||!where.smallGuard())return Set.of();
        Set<String> names=unqualifiedDivisors(e);
        if(!names.isEmpty())names.removeIf(name->excludesZero(where,name));
        return names;
    }
    static Set<String> unqualifiedDivisors(Expression e){
        if(e==null||!e.smallGuard()||!arithmetic(e,0))return Set.of();
        Set<String> names=new LinkedHashSet<>();
        divisors(e,names,true);
        return names.size()>12?Set.of():names;
    }
    private static boolean excludesZero(Expression where,String name){
        if(where.kind==AND){
            for(Expression p:where.parts)if(excludesZero(p,name))return true;
            return false;
        }
        if(where.kind==OR){
            for(Expression p:where.parts)if(!excludesZero(p,name))return false;
            return true;
        }
        return name.equals(boundField(where))&&Boolean.FALSE.equals(normalZero(where).at(name,(char)0,0));
    }
    /** Collect quotients throughout strict arithmetic only. In particular,
     * multiplying a missing quotient by zero still gives missing. */
    private static boolean ratioTerms(Expression e,int depth,List<Expression> out){
        if(depth>12||out.size()>12)return false;
        switch(e.kind){
            case NAME:return true;
            case NUMBER:return literal(e);
            case QUOTIENT:out.add(e.parts.get(1));break;
            case SUM:case PRODUCT:case NEGATE:break;
            default:return false;
        }
        for(Expression part:e.parts)if(!ratioTerms(part,depth+1,out))return false;
        return true;
    }
    /** A literal cutoff against a field or expression on the high side. */
    static Expression upperOperand(Expression test){
        if(test==null||test.kind!=COMPARE||!test.smallGuard())return null;
        int i=test.text.startsWith(">")?0:test.text.startsWith("<")?1:-1;
        if(i<0)return null;
        Expression cut=test.parts.get(1-i);
        return literal(cut)&&Math.abs(cut.value())<8.9e307?test.parts.get(i):null;
    }
    /** An admitted zero can affect the next threshold only when that
     * comparison covers the same rows. A narrower test needs its own proof. */
    static boolean sameRatioTest(Checks c,Guards.Assignment producer,Guards.Assignment consumer){
        if(producer==null||consumer==null||producer.ranged()||consumer.ranged()
            ||!producer.sign.equals("=")||!consumer.sign.equals("="))return false;
        Expression high=upperOperand(consumer.result());
        if(high==null||high.kind!=NAME||producer.target==null)return false;
        // A prefix alone cannot distinguish an exact name, an ambiguous
        // spelling or disabled abbreviations. Require a resolved alias.
        if(!high.text.equals(producer.target)&&(!producer.target.startsWith(high.text)
            ||c.unknown("zero alias "+producer.target+" "+high.text)!=Values.INPUT_LOSS))return false;
        if(!consumer.some())return true;
        Expression a=producer.where(),b=consumer.where();
        return a!=null&&b!=null&&a.smallGuard()&&b.smallGuard()&&sameTerms(a,b);
    }
    /** Qualify an existing loss warning only when the following flag
     * tests this field without restricting it to the updated rows. */
    static String retainedFlag(Checks c,String target){
        int i=c.at()+1;
        if(i>=c.items().size()||c.items().get(i).afterLimit)return "";
        Checks.Parsed p=plain(c,i);
        if(p==null||!p.command.equals("generate")||p.repeat!=null||!p.head.isEmpty())return "";
        Guards.Assignment a=p.note.assign();
        if(a==null||a.ranged()||!a.sign.equals("=")||a.type.startsWith("str")
            ||a.target.equals(target)||a.some()&&!singleGuard(a.where(),target))return "";
        Expression high=upperOperand(a.result());
        if(high==null||high.kind!=NAME||!high.text.equals(target))return "";
        return " Guarding "+a.target+" alone cannot protect "+target+
            ". If "+a.target+" should classify only new ratios, restrict it to the updated rows.";
    }
    /** A later selector can read a zero row even if the producer skipped
     * that row. Distinguish unassigned results from division by zero. */
    static String quotientReason(Checks c,Expression high){
        if(high.kind==NAME){
            if(c.unknown("zero result "+high.text)==Values.INPUT_LOSS)
                return "The condition admits a zero divisor. This makes "+high.text+" missing.";
            if(c.unknown("skipped zero "+high.text)==Values.INPUT_LOSS)
                return "The earlier assignment leaves "+high.text+" missing on a row this condition selects.";
        }else if(high.kind==QUOTIENT){
            Expression d=high.parts.get(1);
            if(d.kind==NAME&&c.unknown("zero read "+d.text)==Values.INPUT_LOSS)
                return "The condition admits a zero divisor. This makes the quotient missing.";
        }
        return null;
    }
    private static List<Expression> highDivisors(Expression test){
        if(test.kind!=COMPARE||!test.text.startsWith(">")&&!test.text.startsWith("<"))return List.of();
        int high=test.text.startsWith(">")?0:1;
        if(!literal(test.parts.get(1-high)))return List.of();
        List<Expression> out=new ArrayList<>();
        return ratioTerms(test.parts.get(high),0,out)?out:List.of();
    }
    /** Strip only factors that preserve the implication of a zero.
     * In particular, a literal zero factor is itself part of the
     * denominator and a measurement guard cannot exclude it. */
    private static Expression zeroFactor(Expression d){
        while(true){
            if(d.kind==NEGATE){d=d.parts.get(0);continue;}
            if(d.kind!=SUM&&d.kind!=PRODUCT)return d;
            Expression a=d.parts.get(0),b=d.parts.get(1);
            if(d.kind==SUM&&d.text.equals("+")&&a.kind==NAME&&b.kind==NAME&&a.text.equals(b.text))return a;
            if(literal(a)){Expression t=a;a=b;b=t;}
            if(!literal(b))return d;
            double x=Math.abs(b.value());
            if(d.kind==SUM?x!=0:x<1||x>8.9e307)return d;
            d=a;
        }
    }
    private static boolean sameTerms(Expression a,Expression b){
        if(a.kind!=b.kind||!a.text.equals(b.text)||a.parts.size()!=b.parts.size())return false;
        for(int i=0;i<a.parts.size();i++)if(!sameTerms(a.parts.get(i),b.parts.get(i)))return false;
        return true;
    }
    private static boolean testsDivisor(Expression test,Expression d){
        if(test.kind!=COMPARE)return false;
        int i=literal(test.parts.get(1))?0:1;
        Expression side=test.parts.get(i);
        if(!literal(test.parts.get(1-i))||!sameTerms(d,side))return false;
        Expression bound=test.instead(side,Expression.of(NAME,"divisor",List.of()));
        return Boolean.FALSE.equals(normalZero(bound).at("divisor",(char)0,0));
    }
    /** Only explicit, mandatory measurement tests can turn a named cutoff
     * into an ordered bound. Values checks them on the candidate rows. */
    private static boolean measuredCutoff(Expression where,String name){
        if(where==null||where.kind!=AND)return false;
        for(Expression test:where.parts){
            if(test.kind==NOT&&missingCall(test.parts.get(0))){
                for(Expression arg:test.parts.get(0).parts)if(arg.kind==NAME&&arg.text.equals(name))return true;
            }else if(test.kind==COMPARE&&(test.parts.get(0).kind==MISSING||test.parts.get(1).kind==MISSING)
                &&name.equals(GuardAdvice.measuredName(test)))return true;
        }
        return false;
    }
    private static Expression namedRatio(Expression e){
        if(e==null||e.kind!=QUOTIENT||!literal(e.parts.get(0)))return null;
        Expression d=e.parts.get(1);
        return d.kind==NAME?d:null;
    }
    private static Expression unequalOperand(Expression test,Expression where){
        for(int i=0;i<2;i++){
            Expression bound=test.parts.get(i);
            if(literal(bound)&&Math.abs(bound.value())<8.9e307
                ||bound.kind==NAME&&measuredCutoff(where,bound.text))return test.parts.get(1-i);
        }
        return null;
    }
    private static final class RatioArm{
        final Expression operand,gate;
        RatioArm(Expression operand,Expression gate){this.operand=operand;this.gate=gate;}
    }
    /** Only measurement required outside the disjunction applies to every arm. */
    private static Expression measuredOperand(Expression test,Expression where){
        if(test.kind!=COMPARE)return null;
        if(test.text.equals("!="))return unequalOperand(test,where);
        int i=test.text.startsWith(">")?0:test.text.startsWith("<")?1:-1;
        if(i<0)return null;
        Expression bound=test.parts.get(1-i);
        return bound.kind==NAME&&measuredCutoff(where,bound.text)?test.parts.get(i):null;
    }
    private static Expression armOperand(Expression test,Expression where){
        Expression high=upperOperand(test);
        return high!=null?high:measuredOperand(test,where);
    }
    /** All ratios here must use one divisor. At its zero, exactly one
     * arm must remain possible. Never assume a row number for that arm. */
    private static RatioArm decisiveArm(Expression test,Expression where){
        if(test.parts.size()>4)return null;
        Expression d=null;
        for(Expression arm:test.parts)
            for(Expression p:arm.kind==AND?arm.parts:List.of(arm))if(division(p)){
                Expression field=namedRatio(armOperand(p,where));
                if(field==null||d!=null&&!sameTerms(d,field))return null;
                d=field;
            }
        if(d==null)return null;
        RatioArm winner=null;
        for(Expression arm:test.parts){
            Expression operand=null,gate=null;
            boolean active=true;
            for(Expression p:arm.kind==AND?arm.parts:List.of(arm)){
                if(division(p)){
                    if(operand!=null)return null;
                    operand=armOperand(p,where);
                    continue;
                }
                if(d.text.equals(GuardAdvice.measuredName(p)))continue;
                String field=boundField(p);
                if("_n".equals(field)&&p.kind==COMPARE&&gate==null){gate=p;continue;}
                if(!d.text.equals(field))return null;
                Boolean result=normalZero(p).at(d.text,(char)0,0);
                if(result==null)return null;
                active&=result;
            }
            if(!active)continue;
            if(winner!=null||operand==null)return null;
            winner=new RatioArm(operand,gate);
        }
        return winner;
    }
    /** Return only a surviving arm's explicit row test. Values evaluates
     * that original comparison on the actual candidate zero rows. */
    static Expression zeroGate(Expression test,Expression d,Expression where){
        if(where.kind!=AND||test.kind!=OR)return null;
        RatioArm arm=decisiveArm(test,where);
        return arm!=null&&arm.gate!=null&&sameTerms(namedRatio(arm.operand),d)?arm.gate:null;
    }
    /** A different quotient in a rival arm requires actual evidence from
     * the same row. Values must test each such arm before attributing entry. */
    static Expression orderedArm(Expression test,Expression d,Expression where){
        if(where==null||where.kind!=AND||test.kind!=OR||test.parts.size()>4)return null;
        for(Expression other:where.parts)if(other!=test&&division(other))return null;
        Expression winner=null;
        for(Expression arm:test.parts){
            if(arm.kind!=COMPARE)return null;
            int i=arm.text.startsWith(">")?0:arm.text.startsWith("<")?1:-1;
            if(i<0)return null;
            Expression high=arm.parts.get(i),low=arm.parts.get(1-i);
            Expression field=namedRatio(high);
            if(field!=null&&literal(low)){
                if(winner!=null||d!=null&&!sameTerms(field,d))return null;
                winner=arm;
            }else if(!literal(high)||namedRatio(low)==null)return null;
        }
        return winner;
    }
    private static Expression extraOperand(Expression test,Expression where,boolean discover){
        if(test.kind==QUOTIENT)return test;
        if(test.kind==OR){
            RatioArm arm=decisiveArm(test,where);
            if(arm==null||arm.gate!=null&&(!discover||where.kind!=AND))return null;
            return arm.operand;
        }
        return measuredOperand(test,where);
    }
    /** Missing passes an ordered high-side test, a bare truth test or
     * inequality against a measured number. Evaluate a row gate separately. */
    static boolean cutoffIncludes(Expression test,Expression d,Expression where){
        if(!division(test))return false;
        for(Expression v:highDivisors(test))if(sameTerms(zeroFactor(v),d))return true;
        Expression extra=extraOperand(test,where,false);
        return extra!=null&&ratioUses(extra,d);
    }
    private static boolean excludesMissingRatio(Expression test,Expression d){
        if(test.kind==NOT&&missingCall(test.parts.get(0))){
            for(Expression a:test.parts.get(0).parts)if(ratioUses(a,d))return true;
        }else if(test.kind==COMPARE){
            int low=test.text.startsWith("<")?0:test.text.startsWith(">")?1:-1;
            if(low<0)return false;
            Expression limit=test.parts.get(1-low);
            if(literal(limit)||limit.kind==MISSING&&limit.text.equals(".")&&test.text.length()==1)
                return ratioUses(test.parts.get(low),d);
        }
        return false;
    }
    private static boolean ratioUses(Expression e,Expression d){
        List<Expression> out=new ArrayList<>();
        if(!ratioTerms(e,0,out))return false;
        for(Expression v:out)if(sameTerms(zeroFactor(v),d))return true;
        return false;
    }
    // Use the same row key for _n-(2+3) and a local bound to 5.
    // Only the parsed right operand may be folded. Text expanding to
    // _n-2+3 remains a different expression.
    private static boolean rowOffset(Expression e){
        if(literal(e))return true;
        if(e.kind!=SUM)return false;
        for(Expression term:e.parts)if(!literal(term)||Math.abs(term.value())>Integer.MAX_VALUE
            ||Math.rint(term.value())!=term.value())return false;
        return true;
    }
    /** A complete scan may have no candidates after applying guards.
     * A partial scan can retain positive evidence, but cannot authorize an edit. */
    static final class Cutoffs {
        final Map<String,Expression> divisors;
        final boolean complete;
        private Cutoffs(Map<String,Expression> divisors,boolean complete){
            this.divisors=Collections.unmodifiableMap(divisors);
            this.complete=complete;
        }
    }
    private static final Cutoffs UNRESOLVED=new Cutoffs(Map.of(),false);
    private static final Cutoffs SCREENED=new Cutoffs(Map.of(),true);

    /** Extra tests must match the direct arithmetic accepted by quotientRows.
     * A measurement test must cover the whole quotient, not a comparison. */
    private static boolean simpleCutoff(Expression test){
        Expression high=upperOperand(test);
        if(test.kind==NOT&&missingCall(test.parts.get(0))&&test.parts.get(0).parts.size()==1)
            high=test.parts.get(0).parts.get(0);
        return simpleQuotient(high);
    }
    private static boolean simpleQuotient(Expression high){
        if(high==null||high.kind!=QUOTIENT)return false;
        for(Expression part:high.parts)if(part.kind!=NAME&&!literal(part))return false;
        return true;
    }

    // Missing strict arithmetic cannot equal a finite number or differ
    // from plain dot. Ordered low-side tests are handled by excludesMissingRatio.
    private static boolean rejectsMissing(Expression test){
        if(test.kind!=COMPARE)return false;
        for(int i=0;i<2;i++){
            Expression other=test.parts.get(1-i);
            if(test.text.equals("==")&&literal(other)
                ||test.text.equals("!=")&&other.kind==MISSING&&other.text.equals("."))
                return ratioTerms(test.parts.get(i),0,new ArrayList<>());
        }
        return false;
    }
    // An OR, a bare quotient or an unsupported comparison is not a row
    // witness. Its denominators must still be checked before offering a copy.
    private static boolean otherDivisors(Expression e,int depth,List<Expression> out,boolean branch){
        if(depth>12||out.size()>12)return false;
        int first=out.size();
        if(e.kind==QUOTIENT)out.add(e.parts.get(1));
        boolean nested=branch&&(e.kind==AND||e.kind==OR);
        for(Expression part:e.parts)if(!otherDivisors(part,depth+1,out,nested))return false;
        // A branch-local test guards only occurrences in that conjunction.
        // Never export a guard to the other side of an OR.
        if(branch&&e.kind==AND)for(int i=out.size()-1;i>=first;i--){
            Expression d=out.get(i);
            if(d.kind==NAME&&excludesZero(e,d.text))out.remove(i);
        }
        return true;
    }
    static Cutoffs ratioCutoffs(Expression where){
        return ratioCutoffs(where,true);
    }
    static Map<String,Expression> cutoffDivisors(Expression where){
        return ratioCutoffs(where,false).divisors;
    }
    /** A missing quotient on the high side passes the cutoff.
     * Every other conjunct must admit the same zero row. */
    private static Cutoffs ratioCutoffs(Expression where,boolean checkCopy){
        if(where==null||!where.smallGuard())return UNRESOLVED;
        List<Expression> tests=where.kind==AND?where.parts:List.of(where);
        List<Expression> divisors=new ArrayList<>(),other=checkCopy?new ArrayList<>():List.of();
        // Keep all copy eligibility and earlier term keys unchanged. Additional
        // witnesses are appended only to the row and direct diagnostic paths.
        List<Expression> extra=null;
        int calculations=0;
        boolean simple=true,complete=true;
        for(Expression test:tests){
            if(!division(test))continue;
            if(++calculations>12)return UNRESOLVED;
            List<Expression> high=highDivisors(test);
            Expression operand=null;
            if(!checkCopy&&high.isEmpty()){
                operand=extraOperand(test,where,true);
                if(operand==null&&test.kind==OR){
                    Expression arm=orderedArm(test,null,where);
                    if(arm!=null)operand=upperOperand(arm);
                }
                if(operand!=null){
                    List<Expression> terms=new ArrayList<>();
                    if(!ratioTerms(operand,0,terms))operand=null;
                    else{
                        if(extra==null)extra=new ArrayList<>();
                        extra.addAll(terms);
                    }
                }
            }
            simple=simple&&(operand==null?simpleCutoff(test):simpleQuotient(operand));
            if(!checkCopy&&calculations>2&&!simple)return UNRESOLVED;
            if(checkCopy&&high.isEmpty()&&!rejectsMissing(test)&&!otherDivisors(test,0,other,true))
                complete=false;
            divisors.addAll(high);
            int total=divisors.size()+(extra==null?0:extra.size());
            if(total>12||!checkCopy&&calculations>2&&total>4)return UNRESOLVED;
        }
        if(extra!=null)divisors.addAll(extra);
        boolean bounded=calculations<=2||simple&&divisors.size()<=4;
        // Append unsupported terms after the real candidates. They must
        // never take an observed-zero key or shift a later term number.
        int candidates=bounded?divisors.size():0;
        if(divisors.size()+other.size()>12)complete=false;
        if(complete)divisors.addAll(other);
        if(divisors.isEmpty())return complete?SCREENED:UNRESOLVED;
        Map<String,Expression> out=new LinkedHashMap<>();
        next:for(int index=0;index<divisors.size();index++){
            Expression raw=divisors.get(index);
            Expression d=zeroFactor(raw);
            if(literal(d)&&d.value()!=0)continue;
            String key="term "+out.size(),field=null;
            double zero=0;
            if(d.kind==NAME){
                key=field=d.text;
                if(key.equals("_n")||key.equals("_N")||key.equals("_pi"))continue;
            }else if(d.kind==SUM&&d.text.equals("-")&&d.parts.get(0).kind==NAME
                &&d.parts.get(0).text.equals("_n")&&rowOffset(d.parts.get(1))){
                zero=d.parts.get(1).value();
                if(zero<1||zero>Integer.MAX_VALUE||zero!=Math.rint(zero))continue;
                field="_n";
                key="_n-"+(int)zero;
            }
            for(Expression test:tests){
                if(field!=null&&field.equals(boundField(test))
                    &&Boolean.FALSE.equals(normalZero(test).at(field,(char)0,zero)))continue next;
                if(raw.kind!=NAME&&testsDivisor(test,raw))continue next;
                if(division(test)&&excludesMissingRatio(test,d))continue next;
            }
            if(index>=candidates){complete=false;continue;}
            out.putIfAbsent(key,d);
        }
        // Four distinct simple comparisons cost at most 4 * 3 sibling
        // checks. Count measurement tests too, after screening candidates.
        if(calculations>2&&out.size()*(calculations-1)>12)return UNRESOLVED;
        if(out.isEmpty())return complete?SCREENED:UNRESOLVED;
        return new Cutoffs(out,complete);
    }
    /** The row evidence uses the expanded summary condition. Match its
     * numeric local operands without moving any diagnostic to expanded text.
     * An unresolved binding leaves the original condition in force. */
    private static Expression ratioLocals(Checks c,Expression where,Map<Expression,Expression> source){
        Expression resolved=where;
        ArrayDeque<Expression> todo=new ArrayDeque<>();
        todo.add(where);
        while(!todo.isEmpty()){
            Expression part=todo.removeLast();
            if(part.kind!=UNKNOWN){todo.addAll(part.parts);continue;}
            String name=localName(part);
            if(name==null||source.size()>=4)return where;
            String number=CommandChecks.numericLocal(c,name);
            if(number==null)return where;
            // Equal literals at different positions need distinct spans.
            Expression n=Expression.of(NUMBER,number,List.of());
            if(!literal(n)||Math.abs(n.value())>=8.9e307)return where;
            source.put(n,part);
            resolved=resolved.instead(part,n);
        }
        return resolved;
    }
    static List<Expression> unsafeRatios(Checks c,Expression where){
        if(where==null||!where.smallGuard())return List.of();
        Checks.Parsed p=c.items().get(c.at()).syntax();
        Map<Expression,Expression> source=Map.of();
        if(p.macro&&!p.braces&&p.frameAt<0&&p.body.length()<=1024&&p.body.indexOf('$')<0){
            source=new IdentityHashMap<>(4);
            where=ratioLocals(c,where,source);
        }
        List<Expression> found=new ArrayList<>();
        for(Map.Entry<String,Expression> d:cutoffDivisors(where).entrySet())
            if(c.unknown("observed zero "+d.getKey())==Values.INPUT_LOSS)
                found.add(source.getOrDefault(d.getValue(),d.getValue()));
        return found;
    }
    /** A bound missing local in a strict denominator makes the quotient
     * missing. Other tests can restrict the sample, so this does not
     * establish which rows, if any, are summarized. */
    static Expression missingRatio(Checks c,Expression where){
        Checks.Parsed p=c.items().get(c.at()).syntax();
        if(!p.macro||p.body.length()>1024||where==null||!where.smallGuard())return null;
        List<Expression> tests=where.kind==AND?where.parts:List.of(where);
        int ratios=0;
        for(Expression test:tests){
            if(test.kind!=COMPARE)continue;
            int high=test.text.startsWith(">")?0:test.text.startsWith("<")?1:-1;
            if(high<0)continue;
            Expression ratio=test.parts.get(high);
            if(ratio.kind!=QUOTIENT)continue;
            if(++ratios>2)return null;
            Expression cutoff=constantTerm(c,test.parts.get(1-high));
            if(cutoff==null||!literal(cutoff))continue;
            Expression d=ratio.parts.get(1);
            boolean missing=false;
            for(Expression part:localLeaves(p,ratio)){
                Expression bound=constantTerm(c,part);
                if(bound==null){missing=false;break;}
                if(bound.kind==MISSING&&usesLocal(p,d,part.text)){
                    if(measuredLocal(p,tests,part.text))return null;
                    missing=true;
                }
            }
            if(missing)return d;
        }
        return null;
    }
    private static boolean usesLocal(Checks.Parsed p,Expression e,String token){
        if(e.kind==UNKNOWN)return e.text.equals(token);
        for(Expression leaf:localLeaves(p,e))if(leaf.text.equals(token))return true;
        return false;
    }
    private static boolean measuredLocal(Checks.Parsed p,List<Expression> tests,String token){
        for(Expression test:tests){
            if(literal(test)&&test.value()==0)return true;
            if(test.kind==NOT&&missingCall(test.parts.get(0))){
                for(Expression part:test.parts.get(0).parts)if(usesLocal(p,part,token))return true;
            }
            if(test.kind!=COMPARE)continue;
            for(int i=0;i<2;i++){
                Expression limit=test.parts.get(1-i);
                if(!literal(limit)&&!(limit.kind==MISSING&&limit.text.equals(".")))continue;
                if(!test.text.equals(i==0?"<":">")&&!(literal(limit)
                    &&(test.text.equals(i==0?"<=":">=")||test.text.equals("=="))))continue;
                if(usesLocal(p,test.parts.get(i),token))return true;
            }
        }
        return false;
    }
    /** The row analysis separately proves a conversion to zero and its
     * exclusion. Use the written divisor for the location and lookup. */
    static Expression filteredDivisor(Expression where){
        if(where==null||where.kind!=AND||where.parts.size()<2||where.parts.size()>4||!where.smallGuard())return null;
        for(Expression test:where.parts){
            Expression high=upperOperand(test);
            if(high!=null&&high.kind==QUOTIENT&&high.parts.get(1).kind==NAME)return high.parts.get(1);
        }
        return null;
    }
    static String excludedRatio(Checks c,Expression where){
        Expression d=filteredDivisor(where);
        return d!=null&&c.unknown("excluded zero "+d.text)==Values.INPUT_LOSS?storageAdvice(c,d):null;
    }
    private static String storageAdvice(Checks c,Expression d){
        String storage=Values.zeroStorage(c,d.text);
        return storage==null?null:storage+" If you need the original precision, recompute in double from the source values before filtering.";
    }
    /** Use the original span of the proved divisor, including a local
     * bound to a number, to explain the operator in its own arm. */
    static String ratioAdmission(Expression where,List<Expression> divisors){
        boolean truth=false,unequal=false;
        for(Expression d:divisors){
            Expression test=where;
            for(int depth=0;depth<12&&(test.kind==AND||test.kind==OR);depth++){
                Expression inner=null;
                for(Expression part:test.parts)if(part.open<=d.open&&d.shut<=part.shut){inner=part;break;}
                if(inner==null)break;
                test=inner;
            }
            if(test.kind==QUOTIENT)truth=true;
            if(test.kind==COMPARE&&test.text.equals("!="))unequal=true;
        }
        if(truth&&unequal)return " A missing number counts as true and differs from a finite value.";
        if(truth)return " In a filter, a missing number by itself counts as true.";
        if(unequal)return " A missing result is unequal to a finite value.";
        return " Stata ranks it above a finite cutoff.";
    }
    /** Ordinary and repeated summaries must explain the same zero rows. */
    static String ratioCause(Checks c,String source,List<Expression> divisors){
        String cause=ratioEffect(source,divisors);
        // A repeated summary can also include unresolved names. Only an
        // admitted zero with an identified conversion warrants recovery.
        for(Expression d:divisors)if(d.kind==NAME&&c.unknown("observed zero "+d.text)==Values.INPUT_LOSS){
            String storage=storageAdvice(c,d);
            if(storage!=null)return storage+" "+cause;
        }
        return cause;
    }
    private static String ratioEffect(String source,List<Expression> divisors){
        StringJoiner names=new StringJoiner(" or ");
        for(Expression d:divisors){
            if(d.kind==NUMBER&&d.value()==0)return "The formula divides by zero, so the result is missing.";
            if(d.shut-d.open>64)return "Division by zero makes the result missing.";
            names.add(source.substring(d.open,d.shut));
            if(names.length()>96)return "Division by zero makes the result missing.";
        }
        if(divisors.size()>1)return "A zero in "+names+" makes the result missing.";
        return "When "+names+" is zero, division gives a missing result.";
    }
    /** Inspect the selected rows before replacement. Arithmetic can
     * also turn an existing extended missing code into plain dot. */
    static Set<String> losses(String target,Expression e,Expression where,Table.View rows,Set<String> scalars){
        Set<String> inputs=operands(target,e,where);
        boolean coded=false;
        if(inputs.isEmpty()){
            inputs=groupInputs(target,e,where);
            if(!inputs.isEmpty())coded=rows.recorded(target,where);
        }
        if(inputs.isEmpty()||rows.value(target).text()||!coded&&rows.value(target).empty())return Set.of();
        for(String x:inputs)if(scalars.contains(x)||rows.value(x).text())return Set.of();
        Set<String> unresolved=new LinkedHashSet<>();
        Table.View measured=null;
        for(String x:inputs){
            if(x.equals(target)||rows.miss(x)<=Range.RARE||rows.requiredHere(x)||belowFinite(where,x,rows))continue;
            if(coded&&rows.with(Expression.all("missing("+x+")"),true).recorded(target,where)){
                unresolved.add("code "+x);
                continue;
            }
            if(measured==null)measured=rows.with(Expression.all("!missing("+target+")"),true);
            if(measured.miss(x)>Range.RARE&&!rows.with(Expression.all("missing("+x+")"),true).value(target).empty())
                unresolved.add(x);
        }
        // Once the missing inputs are guarded, a measured divisor can
        // still be zero. Keep its evidence separate from a missing field.
        if(unresolved.isEmpty()){
            Set<String> divisors=new LinkedHashSet<>();
            divisors(e,divisors,false);
            for(String x:divisors)if(!rows.value(x).nonzero()){
                if(measured==null)measured=rows.with(Expression.all("!missing("+target+")"),true);
                if(!measured.value(x).nonzero()&&!rows.with(Expression.all(x+"==0"),true).value(target).empty())
                    unresolved.add("zero "+x);
            }
        }
        return unresolved;
    }
}
