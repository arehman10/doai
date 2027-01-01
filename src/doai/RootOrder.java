package doai;

import doai.Expression.Kind;

/** An ordering proved only on the observations that reach a square root. */
final class RootOrder {
    private RootOrder(){}

    static boolean established(Expression a,Expression b,Table.View rows){
        // A missing first operand can also satisfy a >= b.
        if(a.kind!=Kind.NAME||b.kind!=Kind.NAME
            ||rows.miss(a.text)!=Range.NEVER||rows.miss(b.text)!=Range.NEVER)return false;
        // The table stores assert a >= b if p as !p | a >= b. A later
        // assignment to an operand or to p invalidates this fact in touch().
        for(Table.Atom rule:rows.exclusions(a.text)){
            if(rule.truth&&rule.e.kind==Kind.OR&&rule.names.contains(b.text)
                &&simple(rule.e,0)&&requires(rule.e,a,b,rows))return true;
        }
        return false;
    }

    /** Exclude row indices, shifted values, changing results and opaque predicates. */
    private static boolean simple(Expression e,int depth){
        if(depth>6||e.parts.size()>4)return false;
        switch(e.kind){
            case NAME:return !e.text.startsWith("_")&&!e.text.startsWith("doai_");
            case NUMBER:return true;
            case CALL:if(!e.text.equals("mi")&&!e.text.equals("missing"))return false;break;
            case NOT:case COMPARE:case OR:case AND:break;
            default:return false;
        }
        for(Expression part:e.parts)if(!simple(part,depth+1))return false;
        return true;
    }

    /** Every possible alternative must require the same order. An unknown
     * exemption is still possible, even when a different arm proves the order. */
    private static boolean requires(Expression e,Expression a,Expression b,Table.View rows){
        if(e.kind==Kind.COMPARE){
            Expression left=e.parts.get(0),right=e.parts.get(1);
            if(Values.twin(left,a)&&Values.twin(right,b))return (e.text.equals(">")||e.text.equals(">="))||e.text.equals("==");
            if(Values.twin(left,b)&&Values.twin(right,a))return (e.text.equals("<")||e.text.equals("<="))||e.text.equals("==");
            return false;
        }
        if(e.kind==Kind.AND){
            for(Expression part:e.parts)if(requires(part,a,b,rows))return true;
            return false;
        }
        if(e.kind!=Kind.OR)return false;
        boolean found=false;
        for(Expression part:e.parts){
            if(requires(part,a,b,rows))found=true;
            else if(!Boolean.FALSE.equals(rows.every(part)))return false;
        }
        return found;
    }
}
