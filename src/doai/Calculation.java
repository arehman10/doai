package doai;

import java.util.List;
import java.util.Set;
import doai.Expression.Kind;

/** Cutoffs on calculated values. The inputs and the result need different proofs. */
final class Calculation {
    private Calculation(){}

    /** A negative odd power outside the type becomes a dot and passes an upper test.
     * The positive tail of a square does not reverse that decision. */
    static boolean overflow(Expression e,Table.View v,String type){
        if(!type.equals("double")&&!type.equals("float"))return false;
        double limit=type.equals("float")?-Range.FLOAT_INPUT_MIN:0x1p1023;
        if(e.kind==Kind.POWER){
            Expression base=e.parts.get(0);double n=e.parts.get(1).value();
            if(base.kind!=Kind.NAME||!(n>=3&&n%2==1))return false;
            Range a=v.of(base);
            if(a.empty()||a.text()||a.lo>=0)return false;
            if(Double.isFinite(a.lo))return Math.pow(-a.lo,n)>limit;
            // No lower bound on a signed input read from disk. Do not extrapolate
            // from a model result or from an opaque user command.
            return v.table().filed(base.text)&&!v.table().dim(base.text)
                &&(!Names.brief(base.text)||Math.pow(32767,n)>limit);
        }
        // exp(x) alone does not say how big x gets. With a large explicit
        // multiplier it can already overflow in the range of a byte.
        if(e.kind!=Kind.CALL||!e.text.equals("exp")||e.parts.size()!=1)return false;
        Expression arg=e.parts.get(0);
        if(arg.kind!=Kind.PRODUCT)return false;
        for(int j=0;j<2;j++){
            Expression base=arg.parts.get(j);double scale=arg.parts.get(1-j).value();
            if(base.kind!=Kind.NAME||!Double.isFinite(scale)||scale*100<=Math.log(limit))continue;
            if(v.of(base).hi==Range.INF&&v.table().filed(base.text)&&!v.table().dim(base.text)
                &&!Names.logarithm(base.text)&&!v.table().logs(base,0))return true;
        }
        return false;
    }

    /** Only after overflow() tagged the original assignment and the ordinary
     * MISS check found an unguarded cutoff. The two plausible decisions differ. */
    static String advice(String name,Expression source,Expression test){
        if(source==null||test==null||test.kind!=Kind.COMPARE)return "";
        int k=test.text.startsWith(">")?0:test.text.startsWith("<")?1:-1;
        if(k<0)return "";
        Expression side=test.parts.get(k),bound=test.parts.get(1-k);
        if(side.kind!=Kind.NAME||!side.text.equals(name))return "";
        double cutoff=bound.value();
        if(!Double.isFinite(cutoff))return "";
        String choice=" If only stored values count, leave the flag missing when "+name+" is missing. Keep any existing row restrictions.";
        if(source.kind==Kind.POWER&&source.parts.get(0).kind==Kind.NAME){
            double n=source.parts.get(1).value();
            if(!(n>=3&&n%2==1))return "";
            String input=source.parts.get(0).text,op=test.text.endsWith("=")?" >= ":" > ";
            String rule=cutoff==0||Math.abs(cutoff)==1
                ?"use "+input+op+(long)cutoff+" if !missing("+input+")"
                :"compare the original nonmissing "+input+" with the real root of order "+(long)n+" of the cutoff"
                    +(cutoff<0?". Take the root of the absolute value and restore the minus sign":"");
            return "The odd power in "+name+" can overflow to a missing value. A large negative input then passes this test. "
                +"Excluding missing "+name+" can also discard genuine highs from large positive inputs. For the mathematical cutoff, work with the inputs as they were before the calculation and "+rule+"."+choice;
        }
        if(source.kind==Kind.CALL&&source.text.equals("exp")&&source.parts.size()==1&&source.parts.get(0).kind==Kind.PRODUCT){
            String rule=cutoff>0?"Compare the original exponent with the natural log of the cutoff on rows with nonmissing inputs."
                :"Every exponential of a finite input is positive and meets this mathematical cutoff.";
            return "The exponential in "+name+" can overflow to a missing value, which passes this test. "
                +"Excluding missing "+name+" can discard genuine highs. "+rule+choice;
        }
        return "";
    }

    private static final Set<String> UNARY=Set.of("abs","floor","ceil","round","trunc","int","sign");
    private static boolean root(Expression x){
        return x.kind==Kind.CALL&&x.text.equals("sqrt")&&x.parts.size()==1
            &&x.parts.get(0).kind==Kind.SUM&&x.parts.get(0).text.equals("-");
    }
    /** Only a direct upper test with a finite cutoff. Do not rewrite a branch,
     * an alternative or a condition whose value can change between evaluations. */
    static Expression side(Expression test){
        if(test==null||test.kind!=Kind.COMPARE)return null;
        int k=test.text.startsWith(">")?0:test.text.startsWith("<")?1:-1;
        if(k<0)return null;
        Expression x=test.parts.get(k);
        if(x.kind!=Kind.CALL||x.to-x.from>160||!Double.isFinite(test.parts.get(1-k).value()))return null;
        if(UNARY.contains(x.text)&&x.parts.size()==1&&x.parts.get(0).kind==Kind.NAME)return x;
        if(root(x)&&!Table.chance(x))return x;
        if(x.text.equals("cond")&&x.parts.size()==3&&!Table.chance(x)
            &&(root(x.parts.get(1))||root(x.parts.get(2))))return x;
        return null;
    }
    static String key(Expression x){return "calculation "+new Table.Atom(x,true,"").key();}
    static final int RISK=0,SCREENED=1,NONE=Range.OPEN;

    private static boolean screened(Expression x,Table.View v){
        for(String name:List.of("missing","mi"))
            if(Boolean.FALSE.equals(v.is(Expression.of(Kind.CALL,name,List.of(x)))))return true;
        return Boolean.TRUE.equals(v.is(Expression.comparing(x,"<",Expression.all("."))));
    }
    static int status(Expression x,Table.View v){
        if(UNARY.contains(x.text)){
            String name=x.parts.get(0).text;Table.Val z=v.val(name);
            if(z==null||z.made==null||z.made.value==null||z.made.given==null||v.table().dim(name))return NONE;
            // The assignment did not run on every row. A test on the same
            // sample or a later fill can establish that the operand is there.
            return v.miss(name)==Range.OPEN&&!v.holds(z.made.given)&&!screened(x,v)?RISK:NONE;
        }
        if(screened(x,v))return SCREENED;
        if(root(x))return unsafe(x,v)?RISK:NONE;
        Expression c=x.parts.get(0);Boolean b=v.is(c);
        for(int j=1;j<=2;j++)if(root(x.parts.get(j))&&(b==null||b==(j==1))
            &&unsafe(x.parts.get(j),v.with(c,j==1)))return RISK;
        return NONE;
    }
    private static boolean unsafe(Expression root,Table.View v){
        Expression delta=root.parts.get(0),a=delta.parts.get(0),b=delta.parts.get(1);
        if(a.kind!=Kind.NAME||b.kind!=Kind.NAME&&b.kind!=Kind.NUMBER||Values.twin(a,b))return false;
        if(v.table().dim(a.text)||b.kind==Kind.NAME&&v.table().dim(b.text))return false;
        Range r=v.of(delta);
        if(r.lo>=0||r.empty()||Boolean.TRUE.equals(v.is(Expression.comparing(a,">=",b))))return false;
        if(RootOrder.established(a,b,v))return false;
        // An interval for independent draws can include a combination that
        // never occurs. Leave those cases to the existing sample analysis.
        if(r.hi>=0&&!v.draws(delta).isEmpty())return false;
        return v.of(root).miss>Range.VOID&&!screened(root,v);
    }
    static boolean partial(Expression x){return UNARY.contains(x.text);}

    /** A guard on cond(P,A,B) also protects cond(P & Q,A,c) for finite c.
     * Whenever the latter selects A, so did the former. The converse fails.
     * For the false branch the corresponding selector is P | Q. */
    static Expression covering(Expression x,Expression where){
        if(where==null)return null;
        Expression choice=x.parts.get(0);
        int branch=choice.kind==Kind.AND?1:choice.kind==Kind.OR?2:0;
        if(branch==0||!root(x.parts.get(branch)))return null;
        Expression fallback=x.parts.get(3-branch);
        if(fallback.kind==Kind.NEGATE)fallback=fallback.parts.get(0);
        if(fallback.kind!=Kind.NUMBER||!(Math.abs(fallback.value())<0x1p1023))return null;
        if(where.kind==Kind.AND){
            for(Expression term:where.parts){
                Expression guard=covering(x,term);
                if(guard!=null)return guard;
            }
            return null;
        }
        Expression guard;
        if(where.kind==Kind.NOT){
            Expression test=where.parts.get(0);
            if(test.kind!=Kind.CALL||test.parts.size()!=1||!test.text.equals("missing")&&!test.text.equals("mi"))return null;
            guard=test.parts.get(0);
        }else if(where.kind==Kind.COMPARE&&where.text.equals("<")&&where.parts.get(1).kind==Kind.MISSING
            &&where.parts.get(1).text.equals("."))guard=where.parts.get(0);
        else return null;
        if(guard.kind!=Kind.CALL||!guard.text.equals("cond")||guard.parts.size()!=3||Table.chance(guard)
            ||!Values.twin(x.parts.get(branch),guard.parts.get(branch)))return null;
        for(Expression term:choice.parts)if(Values.twin(term,guard.parts.get(0)))return guard;
        return null;
    }

    /** Suppress just the shared comparison, and only when its missing input
     * would also make the guard's first branch missing. Other selectors stand. */
    static boolean sharedSelector(Expression x,Expression guard,Expression.Risk risk){
        if(guard==null||!risk.chooses||!guard.parts.get(1).strict().contains(risk.name))return false;
        Expression c=guard.parts.get(0);
        if(c.kind!=Kind.COMPARE)return false;
        if(c.from==risk.from&&c.to==risk.to)return true;
        for(Expression term:x.parts.get(0).parts)
            if(term.from==risk.from&&term.to==risk.to&&Values.twin(term,c))return true;
        return false;
    }

    /** A missing selector that picks the first branch is screened with the
     * result when that branch itself needs the same input. */
    static boolean selector(Expression x,Expression whole,Expression.Risk risk){
        if(!risk.chooses||!x.text.equals("cond")||whole==null
            ||risk.from<whole.from||risk.to>whole.to||!x.parts.get(1).strict().contains(risk.name))return false;
        if(whole.kind==Kind.CALL&&Values.twin(x,whole)){
            Expression c=whole.parts.get(0);
            return c.kind==Kind.COMPARE&&c.from==risk.from&&c.to==risk.to;
        }
        for(Expression child:whole.parts)if(selector(x,child,risk))return true;
        return false;
    }
}
