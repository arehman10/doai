package doai;

import doai.Expression.Kind;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Recorded only for a fresh assignment. A reassignment or an ambiguous path
 * must lose the link rather than recommend a change to an unrelated variable. */
final class StorageLoss {
    final String title,detail;
    private StorageLoss(String title,String detail){this.title=title;this.detail=detail;}

    /** Time-series and row-indexed reads are distinct from the unindexed
     * column. A name that includes a delayed macro is still unresolved. */
    private static boolean indexed(Expression e){
        String s=e.text;
        if(e.kind!=Kind.UNKNOWN||s.length()>256||s.indexOf('$')>=0||s.indexOf('`')>=0)return false;
        int bracket=s.indexOf('[');
        if(bracket>0&&Character.isWhitespace(s.charAt(bracket-1)))
            s=s.substring(0,bracket).stripTrailing()+s.substring(bracket);
        return Table.shifts(s)||s.indexOf('.')>0
            &&Rx.matches(s,"(?i)[LFDS]\\d{0,3}(?:\\.?[LFDS]\\d{0,3}){0,5}\\.[a-z_]\\w*");
    }

    /** Read the product tree so parentheses and the position of the multiplier
     * do not change the test. Only simple denominators can establish equal
     * units across two writes. Storage checks can also use compound operands. */
    static final class Ratio {
        String top,base;
        double factor=1;
        private int remaining=24;
        private boolean growth,division,measured,compound;
        private Expression upper,lower;
        private Table.View rows;
        // Storage can depend on several factors. A separate signed count
        // avoids confusing x*y/(x*y) with an unbounded measured ratio.
        private Map<String,Integer> factors;
        private double multiplier=1;
        private boolean number(double k,boolean below){
            if(!Double.isFinite(k)||k==0)return false;
            if(!below)multiplier*=k;
            factor=below?factor/k:factor*k;
            return Double.isFinite(factor);
        }
        /** Follow only visible value-producing expressions. Tests inside
         * cond(), and logical or text results, do not make a numeric ratio. */
        private boolean earlierRatio(Expression e,int depth){
            if(e==null||depth>5||--remaining<0||e.to-e.from>1024)return false;
            switch(e.kind){
                case QUOTIENT:return true;
                case NAME:
                    if(rows==null)return false;
                    Table.Val value=Values.storageField(e.text,rows);
                    return value!=null&&value.made!=null&&earlierRatio(value.made.value,depth+1);
                case SUM:case PRODUCT:case NEGATE:case POWER:case CALL:
                    if(e.logical())return false;
                    for(int i=e.kind==Kind.CALL&&e.text.equals("cond")?1:0;i<e.parts.size()&&remaining>=0;i++)
                        if(earlierRatio(e.parts.get(i),depth+1))return true;
                    break;
                default:break;
            }
            return false;
        }
        private boolean name(String field,boolean below){
            if(factors!=null){
                if(!below)measured=true;
                factors.merge(field,below?-1:1,Integer::sum);
            }else if(below){
                if(base!=null)return false;
                base=field;
            }else{
                if(top!=null)return false;
                top=field;
            }
            return true;
        }
        /** Inspect arithmetic under a sum or function without counting a
         * predicate in cond() as a measurement or a numeric multiplier. */
        private boolean measurementInside(Expression e){
            if(--remaining<0)return false;
            int start=0;
            switch(e.kind){
                case NAME:return true;
                case UNKNOWN:return indexed(e);
                case QUOTIENT:division=true;break;
                case NEGATE:case SUM:case PRODUCT:case POWER:break;
                case CALL:
                    if(e.text.equals("cond"))start=1;
                    else if(e.logical())return false;
                    break;
                default:return false;
            }
            boolean found=false;
            for(int i=start;i<e.parts.size()&&remaining>=0;i++)found|=measurementInside(e.parts.get(i));
            return found;
        }
        private boolean operand(Expression e,boolean below){
            if(factors==null||e.logical())return false;
            // A denominator may be an arbitrary numeric expression. It is
            // the computed signed range that decides whether the write fits.
            if(!below&&!measurementInside(e))return false;
            if(below){compound|=lower!=null;lower=e;}
            else{compound|=upper!=null;upper=e;measured=true;}
            return true;
        }
        boolean scaled(Expression e,double outer,Table.View view){
            factors=new HashMap<>();
            rows=view;
            if(!collect(e,false)||!measured
                ||Math.abs(factor*outer)<100&&Math.abs(multiplier*outer)<100)return false;
            if(!division&&(rows==null||!earlierRatio(e,0)))return false;
            if(compound||growth||factor*outer>=101||factor*outer<= -128)return true;
            if(upper!=null||lower!=null)if(upper==null||lower==null||!same(upper,lower))return true;
            // Within a by-group as in the whole table, 1 <= _n <= _N.
            if(factors.size()==2&&factors.getOrDefault("_n",0)==1&&factors.getOrDefault("_N",0)==-1)return false;
            for(int power:factors.values())if(power!=0)return true;
            return false;
        }
        private boolean collect(Expression e,boolean below){
            if(--remaining<0)return false;
            if(factors!=null){
                if(e.kind==Kind.POWER||e.kind==Kind.SUM){
                    double k=e.value();
                    if(Double.isFinite(k))return number(k,below);
                }
                if(rows!=null&&(e.kind==Kind.NAME&&!e.text.equals("_n")&&!e.text.equals("_N")||e.kind==Kind.CALL&&(e.text.equals("scalar")
                    ||!e.parts.isEmpty()&&e.parts.size()<=3&&e.parts.stream().allMatch(Expression::fixed)))){
                    Range r=rows.of(e);
                    if(r.point()&&!r.text()&&r.miss==Range.NEVER&&r.lo!=0){
                        if(e.kind==Kind.NAME)name(e.text,below);
                        return number(r.lo,below);
                    }
                }
            }
            switch(e.kind){
                case NAME:
                    if(factors==null&&(e.text.equals("_n")||e.text.equals("_N")))return false;
                    return name(e.text,below);
                case UNKNOWN:
                    if(factors==null||!indexed(e))return false;
                    if(e.text.indexOf('(')>=0)compound=true;
                    return name(e.text,below);
                case NUMBER:return number(e.value(),below);
                case NEGATE:
                    factor=-factor;
                    return collect(e.parts.get(0),below);
                case PRODUCT: case QUOTIENT:
                    if(e.kind==Kind.QUOTIENT)division=true;
                    return collect(e.parts.get(0),below)&&collect(e.parts.get(1),below^(e.kind==Kind.QUOTIENT));
                case POWER:return operand(e,below);
                case CALL:
                    if(factors==null)return false;
                    if(e.text.equals("cond")&&e.parts.size()==3){
                        Expression x=measurement(e);
                        return x!=e?collect(x,below):operand(e,below);
                    }
                    return operand(e,below);
                case SUM:
                    if(below)return operand(e,true);
                    if(top!=null||growth)return operand(e,false);
                    Expression a=e.parts.get(0),b=e.parts.get(1);
                    if(a.kind==Kind.NAME&&b.kind==Kind.NAME){
                        if(a.text.equals(b.text))return false;
                        if(factors!=null)return operand(e,false);
                        top=a.text+e.text+b.text;
                        return true;
                    }
                    // 100 * (new / old - 1) and 100 * new / old - 100.
                    if(!e.text.equals("-")||b.kind!=Kind.NUMBER||b.value()!=1&&b.value()*factor!=100)
                        return operand(e,false);
                    growth=true;
                    return collect(a,false);
                default:return false;
            }
        }
        static Ratio read(Expression e){
            if(e==null)return null;
            if(e.kind==Kind.CALL&&Set.of("round","ceil","floor","int","trunc","abs").contains(e.text)
                &&(e.parts.size()==1||e.text.equals("round")&&e.parts.size()==2&&e.parts.get(1).kind==Kind.NUMBER))
                e=e.parts.get(0);
            if(e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT&&e.kind!=Kind.NEGATE&&e.kind!=Kind.SUM)return null;
            Ratio r=new Ratio();
            return r.collect(e,false)&&r.top!=null&&r.base!=null&&!r.top.equals(r.base)?r:null;
        }
        boolean comparable(Ratio other){
            return other!=null&&!growth&&!other.growth&&base.equals(other.base)
                &&(factor==1&&other.factor==100||factor==100&&other.factor==1);
        }
    }

    static boolean percentage(Expression e){
        return e!=null&&e.to-e.from<=1024&&percentage(e,0);
    }
    private static boolean percentage(Expression e,int depth){
        if(depth>5)return false;
        if(e.kind==Kind.CALL){
            if(e.text.equals("cond")&&e.parts.size()==3)
                return percentage(e.parts.get(1),depth+1)||percentage(e.parts.get(2),depth+1);
            if((e.text.equals("min")||e.text.equals("max"))&&e.parts.size()==2){
                for(int i=0;i<2;i++)if(e.parts.get(i).kind==Kind.NUMBER)
                    return percentage(e.parts.get(1-i),depth+1);
                return false;
            }
            if(Set.of("round","ceil","floor","int","trunc","abs").contains(e.text)
                &&(e.parts.size()==1||e.text.equals("round")&&e.parts.size()==2&&e.parts.get(1).kind==Kind.NUMBER))
                return percentage(e.parts.get(0),depth+1);
            return false;
        }
        if(e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT&&e.kind!=Kind.NEGATE&&e.kind!=Kind.SUM)return false;
        if(e.kind==Kind.SUM&&(percentage(e.parts.get(0),depth+1)||percentage(e.parts.get(1),depth+1)))return true;
        return new Ratio().scaled(e,1,null);
    }

    private static Expression measurement(Expression e){
        if(e!=null&&e.kind==Kind.CALL&&e.text.equals("cond")&&e.parts.size()==3){
            Expression first=e.parts.get(1),last=e.parts.get(2);
            if(first.kind==Kind.MISSING)return last;
            if(last.kind==Kind.MISSING)return first;
        }
        return e;
    }
    /** A narrow copy can also apply rounding or cap one end of its input. */
    private static Expression wrappedSource(Expression e){
        if(e==null||e.kind!=Kind.CALL)return null;
        if((e.text.equals("min")||e.text.equals("max"))&&e.parts.size()==2){
            for(int i=0;i<2;i++)if(e.parts.get(i).kind==Kind.NUMBER)return e.parts.get(1-i);
        }
        if(Set.of("round","ceil","floor","int","trunc","abs").contains(e.text)
            &&(e.parts.size()==1||e.text.equals("round")&&e.parts.size()==2&&e.parts.get(1).kind==Kind.NUMBER))
            return e.parts.get(0);
        Expression x=measurement(e);
        return x==e?null:x;
    }

    /** Scaling a variable is evidence only when it actually stores a ratio.
     * Multiplying a flag by 100 on its own is a common bounded calculation. */
    private static Ratio multiplier(Expression e){
        e=measurement(e);
        if(e==null)return null;
        if(e.kind==Kind.CALL&&Set.of("round","ceil","floor","int","trunc","abs").contains(e.text)&&e.parts.size()==1)
            e=e.parts.get(0);
        if(e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT)return null;
        Ratio r=new Ratio();
        return r.collect(e,false)&&r.top!=null&&r.base==null&&Math.abs(r.factor)>=100?r:null;
    }
    static boolean percentage(Expression e,Table.View w){
        double outer=1;
        for(int depth=0;depth<5&&e!=null&&e.to-e.from<=1024;depth++){
            if(outer==1&&percentage(e)||new Ratio().scaled(e,outer,w))return true;
            Expression inner=wrappedSource(e);
            if(inner!=null){e=inner;continue;}
            String name;
            if(e.kind==Kind.NAME)name=e.text;
            else{
                Ratio m=multiplier(e);
                if(m==null)return false;
                outer*=m.factor;
                name=m.top;
            }
            Table.Val source=Values.storageField(name,w);
            if(source==null||source.made==null)return false;
            e=source.made.value;
        }
        return false;
    }
    /** Split one term into a numeric factor and at most one measurement on
     * each side of a division. An unknown weight is not a numeric factor. */
    private static final class Term {
        Expression top,base;
        double factor=1;
        int remaining=24;
        boolean read(Expression e,boolean below){
            if(e==null||--remaining<0)return false;
            if(e.kind==Kind.PRODUCT||e.kind==Kind.QUOTIENT)
                return read(e.parts.get(0),below)&&read(e.parts.get(1),below^(e.kind==Kind.QUOTIENT));
            if(e.kind==Kind.NEGATE){factor=-factor;return read(e.parts.get(0),below);}
            if(e.kind==Kind.NUMBER){
                double x=e.value();
                if(!Double.isFinite(x)||x==0)return false;
                if(below&&base==null){base=e;return true;}
                factor=below?factor/x:factor*x;
                return Double.isFinite(factor)&&factor!=0;
            }
            if(e.kind!=Kind.NAME&&!indexed(e)&&e.kind!=Kind.SUM&&e.kind!=Kind.POWER
                &&!(e.kind==Kind.CALL&&!e.logical()))return false;
            if(below){
                if(base!=null){
                    if(base.kind!=Kind.NUMBER)return false;
                    factor/=base.value();
                }
                base=e;
            }else{
                if(top!=null)return false;
                top=e;
            }
            return true;
        }
    }
    /** Independent extremes in two ranges need not occur on the same row.
     * Exact cells are available only on small, fully known tables. */
    private static int paired(Expression e,Table.View rows){
        if(rows.table().n.hi>256)return -1;
        double[] cells=rows.cells(e);
        if(cells==null)return -1;
        for(double x:cells)if(x<=-128||x>=101)return 1;
        return 0;
    }
    private static boolean atMost(Expression where,Expression part,Expression whole,int depth){
        if(where==null||depth>5||where.to-where.from>512)return false;
        if(where.kind==Kind.AND){
            for(Expression test:where.parts)if(atMost(test,part,whole,depth+1))return true;
        }
        if(where.kind!=Kind.COMPARE)return false;
        Expression a=where.parts.get(0),b=where.parts.get(1);
        return where.text.startsWith("<")&&same(a,part)&&same(b,whole)
            ||where.text.startsWith(">")&&same(b,part)&&same(a,whole);
    }
    /** A change relative to its base can exceed the byte limits even when
     * expressed as a fraction. A plain quotient needs stronger range evidence. */
    static boolean relative(Expression e,Expression where,Table.View rows,Range raw,
        Map<Long,Set<Long>> subsets,Set<Long> measuredInputs){
        if(e==null||e.to-e.from>1024||!byteOverflow(raw))return false;
        Expression original=e;
        for(int i=0;i<5;i++){
            Expression inner=wrappedSource(e);
            if(inner!=null){e=inner;continue;}
            if(e.kind!=Kind.NAME)break;
            Table.Val old=Values.storageField(e.text,rows);
            if(old==null||old.made==null||old.made.value==null||old.made.value.to-old.made.value.from>1024)return false;
            e=old.made.value;
        }
        if(e.kind!=Kind.SUM&&e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT&&e.kind!=Kind.NEGATE)return false;
        Term unit=new Term();
        if(!unit.read(e,false)||unit.top==null)return false;
        Expression top=unit.top,base=unit.base;
        if(top.kind!=Kind.SUM||!top.text.equals("-")){
            if(base==null||top.kind!=Kind.NAME||base.kind!=Kind.NAME&&base.kind!=Kind.NUMBER)return false;
            int measured=paired(original,rows);
            if(measured>=0)return measured>0;
            if(same(top,base)||!Double.isFinite(raw.lo)||!Double.isFinite(raw.hi))return false;
            if(raw.point())return true;
            // A type's finite limits are not observations. When input has
            // gaps, a fixed divisor can still use its measured extremes.
            Table.Val numerator=Values.storageField(top.text,rows);
            if(numerator==null||!measuredInputs.contains(numerator.born))return false;
            Range denominator=rows.of(base);
            return denominator.point()&&!denominator.text()&&denominator.lo!=0;
        }
        Expression a=top.parts.get(0),b=top.parts.get(1);
        double scale=unit.factor;
        if((base==null||base.kind==Kind.NUMBER)&&(a.kind==Kind.NUMBER||b.kind==Kind.NUMBER)){
            // (new/base - 1) * k, k*new/base - k and the reverse changes.
            Expression shift=a.kind==Kind.NUMBER?a:b;
            Term other=new Term();
            if(!other.read(a==shift?b:a,false)||other.top==null)return false;
            if(other.base==null){
                if(base==null||other.factor!=1||base.value()!=shift.value())return false;
            }else{
                if(other.factor!=shift.value())return false;
                if(base!=null)scale/=base.value();
                scale*=other.factor;
                base=other.base;
            }
            top=other.top;
        }else{
            // (new - base)/base, with a possible common numeric factor.
            if(base==null)return false;
            Term left=new Term(),right=new Term();
            if(!left.read(a,false)||!right.read(b,false)||left.top==null||right.top==null
                ||left.base!=null||right.base!=null||left.factor!=right.factor)return false;
            if(same(left.top,base))top=right.top;
            else if(same(right.top,base))top=left.top;
            else return false;
            scale*=left.factor;
        }
        if(same(top,base))return false;
        // A subset share lies in [0,1], hence a relative change with a
        // factor of magnitude at most 100 lies within both signed limits.
        if(top.kind==Kind.NAME&&base.kind==Kind.NAME&&Math.abs(scale)<=100){
            if(top.text.equals("_n")&&base.text.equals("_N"))return false;
            if(atMost(where,top,base,0)&&rows.of(top).lo>=0&&rows.of(base).lo>=0)return false;
            if(!subsets.isEmpty()){
                Table.Val part=Values.storageField(top.text,rows),whole=Values.storageField(base.text,rows);
                if(part!=null&&whole!=null&&subsets.getOrDefault(whole.born,Set.of()).contains(part.born))return false;
            }
        }
        return paired(original,rows)!=0;
    }

    static boolean candidate(Checks c,Guards.Assignment a){
        Expression e=a.result();
        boolean direct=percentage(e);
        if(e==null||e.kind==Kind.NUMBER||e.kind==Kind.MISSING||e.logical()||bounded(e,a.where()))return false;
        int status=c.unknown("ratio fits");
        return status>Range.OPEN||direct&&status!=Range.NEVER;
    }

    /** A complete bound on this exact expression protects both signed tails. */
    static boolean bounded(Expression e,Expression where){
        return bounded(e,where,false);
    }
    // Within a single write, a named local has the same expansion in
    // the calculation and the exact inrange test that selects rows.
    static boolean bounded(Expression e,Expression where,boolean sameLocal){
        if(where==null)return false;
        if(where.kind==Kind.AND){
            for(Expression p:where.parts)if(bounded(e,p,sameLocal))return true;
        }
        return where.kind==Kind.CALL&&where.text.equals("inrange")&&where.parts.size()==3
            &&Values.constant(where.parts.get(1))> -128&&Values.constant(where.parts.get(2))<101
            &&same(e,where.parts.get(0),0,sameLocal);
    }
    static boolean byteOverflow(Range r){
        return !r.text()&&!r.empty()&&(r.lo< -128||r.lo== -128&&!r.above||r.hi>101||r.hi==101&&!r.below);
    }
    static boolean same(Expression a,Expression b){return same(a,b,0,false);}
    /** Only the immediate rerun, optionally following a literal recast,
     * can assume that a named local still has the same value. */
    static boolean sameRerun(Expression a,Expression b){return same(a,b,0,true);}
    private static boolean same(Expression a,Expression b,int depth,boolean local){
        if(local&&depth<=24&&a.kind==Kind.UNKNOWN&&b.kind==Kind.UNKNOWN&&a.text.equals(b.text)
            &&Rx.matches(a.text,"`[a-zA-Z_]\\w*'"))return true;
        if(depth>24||a.kind==Kind.UNKNOWN&&(!indexed(a)||a.text.indexOf('(')>=0)||a.kind==Kind.TEXT)return false;
        if(a.kind!=b.kind||!a.text.equals(b.text)||a.parts.size()!=b.parts.size())return false;
        for(int i=0;i<a.parts.size();i++)if(!same(a.parts.get(i),b.parts.get(i),depth+1,local))return false;
        return true;
    }

    static StorageLoss byteRatio(String target,String variable){
        return byteRatio(target,variable,false);
    }
    static StorageLoss byteRatio(String target,String variable,boolean captured){
        String next=target.equals(variable)?"":" This can also leave "+variable+" missing.";
        return new StorageLoss("Check byte range (-127 to 100). Widen and recompute before guarding",
            (captured?"Check whether the captured generation succeeded. ":"")
            +"If overflow is possible, widen and recompute from original inputs before guarding missing values."
            +" Storing "+target+" as byte truncates fractions toward zero. Integers outside -127 to 100 become missing, even with measured inputs."+next
            +" A guard alone can drop those rows. A later recast cannot recover them. Keep the double result and check the cutoff if you keep fractions."
            +" Check the denominator and handle genuine missing values separately. Numeric missing values sort above finite numbers.");
    }

    static StorageLoss argument(String target,boolean replace){
        String action=replace?"Allow promotion or widen "+target+" to double":"Generate "+target+" as double";
        return new StorageLoss("Check the local before storing "+target+" as byte",
            "Check how the local expands. Invalid syntax can stop the command before any value is stored. If the calculation runs and the integer part of its result falls outside -127 to 100, byte storage makes it missing. "
            +action+" if necessary, then rerun from the original inputs before guarding missing values.");
    }
    static StorageLoss integer(String type,Guards.Assignment a,boolean forced,boolean possible){
        return new StorageLoss("Check the "+type+" range before guarding "+a.target,
            (possible?"If the earlier condition matched no rows, "+a.target+" may still be "+type+". ":"")
            +"If this value must be kept, widen "+a.target+" to double and rerun from the original inputs before guarding missing values. "
            +StorageCreation.bounds(type)+" Stata truncates fractions toward zero for "+type+" storage."
            +(forced?" With nopromote, this":" This")
            +" assignment "+(possible?"can store":"stores")+" a missing value on affected rows because the integer part is outside that range."
            +" A later recast cannot recover the value. Missing numbers sort above finite values."
            +" Check genuine missing inputs separately.");
    }
    static StorageLoss forced(String type,Guards.Assignment a,boolean uncertain){
        return new StorageLoss("Allow promotion or widen "+a.target+" before replacing",
            StorageCreation.bounds(type)+(uncertain?" If the earlier condition matched no rows, "+a.target+" may still be "+type+". In that case, with":" With")
            +" nopromote, assigning "+a.result().text+" to "+a.target
            +" stores a missing value on affected rows. Remove nopromote or widen the variable before assignment, then rerun from the original values."
            +" A guard alone cannot recover lost values.");
    }

    static boolean localTarget(String target){
        return target.length()<=34&&target.startsWith("`")&&Rx.matches(target,"`[a-zA-Z_]\\w*'");
    }
    /** Require a literal output or one whole local whose exact expansion
     * reached this assignment in Values. Retain the original source span. */
    static boolean fixedTarget(Checks c,int at,Checks.Parsed p,Guards.Assignment a){
        if(a==null||!a.sign.equals("=")||!p.body.startsWith(a.target,a.start))return false;
        if(!Rx.matches(a.target,"[a-zA-Z_]\\w*")&&(!localTarget(a.target)
            ||(c.at()==at?c.unknown("ratio target"):c.evidenceAt(at,"ratio target"))<=Range.OPEN))return false;
        int end=a.start+a.target.length();
        while(end<p.body.length()&&Character.isWhitespace(p.body.charAt(end)))end++;
        if(end>=p.body.length()||p.body.charAt(end)!='=')return false;
        return p.command.equals("generate")?a.type.equals("byte"):p.command.equals("replace")&&StorageCreation.fixed(p.body);
    }
    /** Ask even if the preceding edit looked safe. The checker caches answers
     * on the comparison line and must notice when its source type changes. */
    static StorageLoss beforeGuard(Checks check,String variable){
        int at=check.unknown("narrow write "+variable)-Range.OPEN-1;
        if(at<0){
            // A conditional inside the narrow assignment can itself compare
            // unguarded operands. Guarding those alone still loses measurements.
            Checks.Parsed here=check.items().get(check.at()).syntax();
            if(!here.command.equals("generate")||here.frameAt>=0)return null;
            Guards.Assignment a=here.note.written();
            if(a==null||!a.type.equals("byte")||a.result()==null||!here.body.contains("cond(")
                ||!a.result().mentions(variable)||here.macro&&!fixedTarget(check,check.at(),here,a)
                ||check.unknown("ratio fits")<=Range.OPEN)return null;
            StorageLoss risk=byteRatio(a.target,a.target,Checks.captured(here.head));
            check.storageInCondition();
            return new StorageLoss(risk.title,risk.detail+" Check missing "+variable+" in the condition too.");
        }
        if(at>=check.at())return null;
        Checks.Parsed p=check.items().get(at).syntax();
        if(p.repeat!=null){
            Guards.Assignment candidate=StorageCreation.repeatedAssignment(p);
            int loss=check.evidenceAt(at,"repeat storage loss");
            if(candidate==null||loss<=Range.OPEN)return null;
            boolean replace=p.command.equals("replace");
            if(loss==StorageCreation.ARGUMENT_RISK)return argument(candidate.target,replace);
            StorageLoss risk=loss==StorageCreation.REPEATED_RATIO?byteRatio(candidate.target,variable):
                integer(StorageCreation.integerType(loss),candidate,replace,check.evidenceAt(at,"possible integer loss")>Range.OPEN);
            String action=replace?"allow promotion or widen "+candidate.target+" to double":"generate "+candidate.target+" as double";
            if(check.unknown("summarized "+variable)==Range.NEVER)
                action+=" and rerun the affected summaries before rebuilding "+variable;
            return new StorageLoss(risk.title,"When removing the duplicate, "+action+". "+risk.detail);
        }
        if(p.command.equals("recast")){
            String target=StorageCreation.forcedByte(check,at,p.body,variable);
            if(target==null)return null;
            if(!check.suppressedHere("MISS")&&!check.suppressedHere("OVERWRITE"))check.storageCandidates.remove(at);
            return byteRatio(target,variable);
        }
        if(!p.command.equals("generate")&&!p.command.equals("replace"))return null;
        Guards.Assignment a=p.note.written();
        if(a!=null&&check.evidenceAt(at,"argument risk")==Range.NEVER)
            return argument(a.target,p.command.equals("replace"));
        String integer=StorageCreation.integerType(check.evidenceAt(at,"integer loss"));
        if(a==null||p.macro&&integer.isEmpty()&&(!fixedTarget(check,at,p,a)||check.evidenceAt(at,"ratio fits")<=Range.OPEN))return null;
        if(!integer.isEmpty()){
            if(check.unknown("summarized "+variable)==Range.NEVER){
                String help="Widen "+a.target+" to double before writing and recompute from the original inputs. "
                    +"Rerun the affected filters and summarize commands, then rebuild "+variable+" before guarding genuine missing values. "
                    +StorageCreation.bounds(integer)+" A guard or later recast cannot recover lost values.";
                return new StorageLoss("Check the "+integer+" range before using "+variable,help);
            }
            if(!check.suppressedHere("MISS")&&!check.suppressedHere("OVERWRITE"))check.storageCandidates.remove(at);
            StorageLoss risk=integer(integer,a,p.command.equals("replace"),check.evidenceAt(at,"possible integer loss")>Range.OPEN);
            if(check.unknown("zero result "+variable)==Values.INPUT_LOSS)
                return new StorageLoss(risk.title,risk.detail+" A zero divisor still gives a missing ratio after widening."
                    +" If only defined ratios belong in the test, require a measured result after recomputing.");
            return risk;
        }
        if(p.command.equals("generate")&&(a.type.equals("byte")||a.type.equals("int"))
            &&StorageCreation.literalLoss(a.result(),a.type))return assignment(check,at,p,a,variable);
        if(p.command.equals("generate")?!a.type.equals("byte"):!StorageCreation.fixed(p.body))return null;
        if(p.command.equals("replace")&&a.result()!=null&&a.result().kind==Kind.NUMBER){
            String type=StorageCreation.destination(check.items(),at,a.target,false,check::evidenceAt);
            boolean uncertain=type.isEmpty();
            if(uncertain)type=StorageCreation.destination(check.items(),at,a.target,true,check::evidenceAt);
            return StorageCreation.literalLoss(a.result(),type)?forced(type,a,uncertain):null;
        }
        if(!check.suppressedHere("MISS")&&!check.suppressedHere("OVERWRITE"))check.storageCandidates.remove(at);
        String target=localTarget(a.target)&&check.evidenceAt(at,"ratio target "+variable)>Range.OPEN?variable:a.target;
        return byteRatio(target,variable,Checks.captured(p.head));
    }

    /** A single measurement scaled by a constant ratio, in any operand order.
     * Let the caller check its signed range after the indicated rounding. */
    static boolean scaledRatio(Expression e){
        boolean multiplied=false,divided=false;
        for(int depth=0;depth<12;depth++){
            if(e.kind==Kind.NAME)return divided&&multiplied&&!e.text.equals("_n")&&!e.text.equals("_N");
            if(e.kind==Kind.NEGATE){e=e.parts.get(0);continue;}
            if(e.kind!=Kind.PRODUCT&&e.kind!=Kind.QUOTIENT||e.parts.size()!=2)return false;
            Expression a=e.parts.get(0),b=e.parts.get(1);
            if(e.kind==Kind.PRODUCT&&a.kind==Kind.NUMBER){Expression tmp=a;a=b;b=tmp;}
            if(b.kind!=Kind.NUMBER||!Double.isFinite(b.value())||b.value()==0)return false;
            if(e.kind==Kind.QUOTIENT)divided=true;
            else if(Math.abs(b.value())>1)multiplied=true;
            e=a;
        }
        return false;
    }

    /** One-based statement index of the narrowing assignment. Follow a sum or
     * difference only when the other operand is known to be present. */
    static int origin(int i,String kind,Expression e,Table.View v){
        if(kind.equals("byte")||kind.equals("int")){
            Range raw=v.of(e);
            if(!raw.empty()&&!raw.text()&&raw.miss==Range.NEVER&&raw.stored(kind).miss>Range.NEVER)return i+1;
        }
        if(e.kind!=Kind.SUM&&e.kind!=Kind.NAME)return 0;
        if(e.kind==Kind.NAME){Table.Val z=v.val(e.text);return z==null?0:z.storageAt;}
        for(int k=0;k<2;k++){
            Expression a=e.parts.get(k);
            Table.Val z=a.kind==Kind.NAME?v.val(a.text):null;
            if(z!=null&&z.storageAt>0&&v.of(e.parts.get(1-k)).miss==Range.NEVER)return z.storageAt;
        }
        return 0;
    }

    /** For a two-sided test the other comparison narrows the branch, not the
     * original field. An out-of-range integer changes the flag precisely when
     * neither comparison accepted that integer before it became a dot. */
    static String outsideTest(Expression test,Table.View v){
        if(test.kind!=Kind.OR||test.parts.size()!=2)return null;
        String name=null;
        double low=Double.NEGATIVE_INFINITY,high=Double.POSITIVE_INFINITY;
        for(Expression p:test.parts){
            if(p.kind!=Kind.COMPARE||!p.text.startsWith("<")&&!p.text.startsWith(">"))return null;
            boolean left=p.parts.get(0).kind==Kind.NAME;
            Expression x=p.parts.get(left?0:1),cut=p.parts.get(left?1:0);
            if(x.kind!=Kind.NAME||name!=null&&!name.equals(x.text)
                ||cut.kind!=Kind.NUMBER&&cut.kind!=Kind.NEGATE)return null;
            name=x.text;
            Range bound=v.of(cut);
            if(bound.text()||bound.miss!=Range.NEVER||!bound.point()||!Double.isFinite(bound.lo))return null;
            double k=bound.lo;
            boolean strict=p.text.length()==1;
            if(p.text.charAt(0)==(left?'<':'>'))low=strict?Math.ceil(k):Math.floor(k)+1;
            else high=strict?Math.floor(k):Math.ceil(k)-1;
        }
        if(!Double.isFinite(low)||!Double.isFinite(high)||low>high)return null;
        Table.Val z=v.val(name);
        if(z==null||z.storageAt<=0||z.made==null||z.made.given!=null||z.made.value==null
            ||!z.stood.isEmpty()||v.miss(name)==Range.NEVER||v.requiredHere(name))return null;
        int top=z.made.ceiling;
        if(top!=100&&top!=32740||low>=-top-27&&high<=top)return null;
        Range raw=v.of(z.made.value);
        if(raw.empty()||raw.text()||!raw.whole||raw.miss!=Range.NEVER)return null;
        low=Math.max(low,raw.lo);high=Math.min(high,raw.hi);
        return low<=high&&(low < -top-27||high>top)?name:null;
    }

    /** Name an adjacent conversion only if the formula still reads that field.
     * Do not infer an earlier assignment across a filter, frame, or rewrite. */
    private static String earlier(Checks check,int at,Checks.Parsed p,Expression formula){
        if(at>0&&p.head.isEmpty()&&formula!=null){
            Checks.Item item=check.items().get(at-1);
            Checks.Parsed q=item.foreign?null:item.syntax();
            if(q!=null&&q.command.equals("generate")&&!q.macro&&q.head.isEmpty()){
                Guards.Assignment b=q.note.assign();
                if(b!=null&&!b.some()&&b.sign.equals("=")&&(b.type.equals("byte")||b.type.equals("int"))
                    &&formula.mentions(b.target)&&b.result()!=null&&b.result().kind==Kind.NAME)
                    return " Check the earlier conversion of "+b.result().text+" to "+b.type+" "+b.target+" for overflow too.";
            }
        }
        return " Check earlier fields for overflow too.";
    }

    static StorageLoss advice(Checks check,String name,Expression test){
        int at=check.unknown("storage "+name)-Range.OPEN-1;
        if(at<0||at>=check.at())return null;
        Checks.Parsed p=check.items().get(at).syntax();
        Guards.Assignment a=p.note.assign();
        if(a==null||a.some()||p.macro)return null;
        if(!a.type.equals("byte")&&!a.type.equals("int")){
            if(!p.command.equals("generate")||!a.target.equals(name))return null;
            String message=Calculation.advice(name,a.result(),test);
            return message.isEmpty()?null:new StorageLoss("Check for overflow before comparing "+name,message);
        }
        return assignment(check,at,p,a,name);
    }
    private static StorageLoss assignment(Checks check,int at,Checks.Parsed p,Guards.Assignment a,String name){
        check.storageCandidates.remove(at); // The comparison already names this assignment.
        String bounds=a.type.equals("byte")?"-127 to 100":"-32767 to 32740";
        String next=name.equals(a.target)?"":" The calculation of "+name+" can then also be missing.";
        Expression formula=a.result();
        boolean rounded=p.command.equals("generate")&&formula!=null&&formula.kind==Kind.CALL
            &&formula.parts.size()==1&&java.util.Set.of("int","round","floor","ceil","trunc").contains(formula.text);
        String repair=rounded
            ?" Recreate "+a.target+" as double and keep the existing "+formula.text+"() operation."
            :" To preserve integer rounding, recreate "+a.target+" in a wider integer type such as long if the full range fits."
                +" Use double for whole-number results or if you intend to keep fractions. Keeping fractions can change which rows pass.";
        String title=StorageCreation.literalLoss(formula,a.type)
            ?"Widen "+a.target+" before assigning "+formula.text+". "+a.type+" spans "+bounds
            :"Widen "+a.target+" before assignment if needed. "+a.type+" spans "+bounds;
        return new StorageLoss(title,"The "+a.type+" field "+a.target+" holds integers from "+bounds+". Whole numbers outside that range become missing on assignment."+next
            +" Stata treats numeric missing values as larger than all finite values."+repair+earlier(check,at,p,formula)
            +" Widen any affected fields and rerun from the original inputs. A missing-value check cannot recover the lost values."
            +" Handle genuine missing inputs separately.");
    }
}
