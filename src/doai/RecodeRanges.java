package doai;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;

/** Literal recode rules are inclusive. Test overlapping inputs only when their outputs differ. */
final class RecodeRanges {
    private static final String NUMBER="[+-]?(?:\\d++(?:\\.\\d*+)?|\\.\\d++)(?:[eE][+-]?\\d{1,3}+)?";
    private static final String OUTPUT="("+NUMBER+"|\\.[a-z]?)";
    private static final Pattern RULE=Pattern.compile("\\(\\s*+([^()=]++)=\\s*+"+OUTPUT+"\\s*+(?:~\\s*+)?\\)");
    private static final Pattern PLAIN=Pattern.compile("(?<!\\S)("+NUMBER+"(?:/"+NUMBER+")?)\\s*+=\\s*+"+OUTPUT+"(?=\\s|,|$)");
    private static final Pattern MISSING=Pattern.compile("\\.[a-z]?");
    private static final Pattern ONE=Pattern.compile("(?i:recode)\\s++([a-zA-Z_][a-zA-Z_0-9]{0,31})\\s*+");
    private static final Pattern INPUT=Pattern.compile("\\s*+("+NUMBER+"|min)(?:\\s*+/\\s*+("+NUMBER+"|max))?(?=\\s|$)");
    private static final class Span {
        final BigDecimal low,high;
        final String value;
        Span(BigDecimal a,BigDecimal b,String result){low=a;high=b;value=result;}
        boolean point(){return low!=null&&high!=null&&low.compareTo(high)==0;}
        boolean endpoint(BigDecimal x){return low!=null&&low.compareTo(x)==0||high!=null&&high.compareTo(x)==0;}
    }
    static void check(Checks check,int pos,String s){
        parse(check,pos,s,null,null,null);
    }
    // Record answers before Values applies the recode, so cached diagnostics
    // also change when an earlier assertion, filter or assignment changes.
    static void reachable(String code,Table.View view,Table table,Map<String,Integer> seen){
        parse(null,0,code,view,table,seen);
    }
    private static boolean absent(String name,String literal,double x,Table.View view,Table table){
        if(!Double.isFinite(x))return false;
        Range possible=view.value(name);
        if(possible.text())return false;
        if(possible.meet(Range.at(x)).empty()||view.bars(name,x))return true;
        double[] cells=table.cells(name);
        // A replacement by a missing code can discard the complete column.
        // For short, deterministic sequences the exact nonmissing values can
        // still be available. measuredWithHoles rejects chance and sampled rows.
        if(cells==null&&table.lay!=null&&table.n.point()&&table.n.lo<=64&&possible.bounded()){
            Table.Val value=table.val(name);
            if(value!=null)cells=table.lay.sample().measuredWithHoles(table.lay,value.col);
        }
        if(cells!=null){
            for(double cell:cells)if(cell==x)return false;
            return true;
        }
        Expression eq=Expression.all(name+"==("+literal+")");
        return eq!=null&&Boolean.FALSE.equals(view.every(eq));
    }
    private static void parse(Checks check,int pos,String s,Table.View view,Table table,Map<String,Integer> seen){
        if(s.length()>6000||s.indexOf('/')<0)return;
        int stop=s.indexOf(',');if(stop<0)stop=s.length();
        int first=s.indexOf('(');
        boolean grouped=first>=0&&first<stop;
        Matcher rules=(grouped?RULE:PLAIN).matcher(s).region(grouped?first:0,stop);
        List<Span> prior=new ArrayList<>();
        Set<BigDecimal> exceptions=new HashSet<>();
        String name=null;
        int queries=0;
        while(rules.find()){
            if(prior.isEmpty()){
                Matcher field=ONE.matcher(s).region(0,rules.start());
                if(field.matches())name=field.group(1);
                else if(check==null)return;
            }
            String result=rules.group(2);
            if(result.length()>48)continue;
            if(!MISSING.matcher(result).matches())result=new BigDecimal(result).stripTrailingZeros().toString();
            // Fallback clauses (nonmissing, missing, else) never compete with an earlier literal.
            String inputs=rules.group(1);
            Matcher input=INPUT.matcher(inputs);
            int i=0;
            while(i<inputs.length()&&input.region(i,inputs.length()).lookingAt()){
                String a=input.group(1),b=input.group(2);
                if(a.length()>48||b!=null&&b.length()>48||prior.size()>=128)return;
                BigDecimal low=a.equals("min")?null:new BigDecimal(a);
                BigDecimal high=b==null?low:b.equals("max")?null:new BigDecimal(b);
                if(low==null&&b==null||low!=null&&high!=null&&low.compareTo(high)>0)break;
                Span span=new Span(low,high,result);
                for(Span earlier:prior){
                    // A special code before a wider rule is an explicit exception.
                    // A later single code is a boundary conflict only at an endpoint.
                    if(earlier.point()||earlier.value.equals(result)||span.point()&&!earlier.endpoint(low))continue;
                    BigDecimal start=low==null?earlier.low:earlier.low==null?low:low.max(earlier.low);
                    BigDecimal end=high==null?earlier.high:earlier.high==null?high:high.min(earlier.high);
                    if(start!=null&&end!=null&&start.compareTo(end)>0)continue;
                    BigDecimal shared=start==null?end:start;
                    if(shared==null)continue;
                    shared=shared.stripTrailingZeros();
                    String point=shared.scale()>=-12&&shared.scale()<=18?shared.toPlainString():shared.toString();
                    if(start!=null&&end!=null&&start.compareTo(end)==0){
                        if(exceptions.contains(shared))continue;
                        if(name!=null){
                            if(++queries>16)return;
                            String key="recode boundary "+name+" "+point;
                            if(check==null){
                                boolean missing=absent(name,point,shared.doubleValue(),view,table);
                                seen.merge(key,missing?Range.NEVER:Range.OPEN,Math::max);
                                continue;
                            }
                            if(check.unknown(key)==Range.NEVER)continue;
                        }
                    }
                    if(check==null)return;
                    int from=pos+rules.start(1);
                    check.warn(from+input.start(1),from+input.end(),"OVERLAP","Inclusive recode rules overlap at "+point,
                        "Both rules include "+point+" but assign different values. Stata uses the first matching rule. "+
                        "Decide which group owns the boundary and check fractional values before changing a limit.","");
                    return;
                }
                if(span.point())exceptions.add(low.stripTrailingZeros());
                prior.add(span);i=input.end();
            }
        }
    }
}
