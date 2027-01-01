package doai;

import java.util.Set;
import java.util.regex.Pattern;

/** The extra replace must leave prior answers and all missing reasons alone. */
final class PriorDefault {
    private static final Set<String> READ_ONLY=Set.of("label","format","order","sort","gsort","notes",
        "summarize","count","list");
    private static final Pattern INTEGER=Pattern.compile("-?[0-9]{1,6}");

    /** Return a condition on the target, or "" when no safe default is known.
     * The caller already limits the new value to an unsigned integer literal. */
    static String rows(Checks check,String target,String value,Expression where,boolean requireZero){
        int at=check.at();
        Checks.Parsed now=check.items().get(at).syntax();
        if(!now.command.equals("replace")||!ordinary(now)||now.note.assign()==null
            ||!now.note.assign().target.equals(target)||Integer.parseInt(value)==0)return "";
        boolean binary=value.equals("1");
        // A short sequence of plain assignments is enough. Stop at changes of
        // dataset, branches, calls, possible abbreviations and unknown writes.
        for(int i=at-1;i>=0&&at-i<=24;i--){
            Checks.Item item=check.items().get(i);
            if(item.foreign)return "";
            Checks.Parsed p=item.syntax();
            if(!ordinary(p)||p.macro)return "";
            if(READ_ONLY.contains(p.command))continue;
            boolean gen=p.command.equals("generate");
            if(!gen&&!p.command.equals("replace"))return "";
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("="))return "";
            if(!a.target.equals(target)){
                if(!gen&&target.startsWith(a.target))return "";
                continue;
            }
            Expression e=a.result();
            if(e==null)return "";
            boolean number=e.kind==Expression.Kind.NUMBER&&INTEGER.matcher(e.text).matches();
            if(!a.some()){
                if(!number||e.value()!=0)return "";
                return target+(binary&&!requireZero?" != 1":" == 0");
            }
            if(gen){
                // On a disjoint category the original assignment left plain .
                // already. Preserve the established, harmless category advice.
                if(!requireZero&&i==at-1&&number&&!a.ranged()&&disjoint(a.where(),where))
                    return target+" != "+value;
                return "";
            }
            if(e.kind==Expression.Kind.MISSING)binary&=e.text.equals(".");
            else if(number&&e.value()!=0){
                // Prior categories cannot tell us that a zero is an unresolved flag.
                if(value.equals("1")&&e.value()!=1)return "";
                binary&=e.value()==1;
            }
            else return ""; // A later intentional zero is not a default.
        }
        return "";
    }
    private static boolean ordinary(Checks.Parsed p){
        String h=p.head.strip();
        return h.isEmpty()||h.length()>=3&&("quietly".startsWith(h)||"noisily".startsWith(h));
    }
    /** A literal equality in the current conjunction excludes the only earlier
     * finite category. No intervening command may have changed the key. */
    private static boolean disjoint(Expression prior,Expression now){
        if(now==null||!equality(prior))return false;
        if(now.kind==Expression.Kind.AND){
            for(Expression x:now.parts)if(disjoint(prior,x))return true;
            return false;
        }
        return equality(now)&&prior.parts.get(0).text.equals(now.parts.get(0).text)
            &&prior.parts.get(1).value()!=now.parts.get(1).value();
    }
    private static boolean equality(Expression e){
        return e!=null&&e.kind==Expression.Kind.COMPARE&&e.text.equals("==")
            &&e.parts.get(0).kind==Expression.Kind.NAME&&e.parts.get(1).kind==Expression.Kind.NUMBER
            &&INTEGER.matcher(e.parts.get(1).text).matches();
    }
}
