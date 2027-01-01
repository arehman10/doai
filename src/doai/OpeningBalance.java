package doai;

import java.util.*;
import java.util.regex.*;
import static doai.Expression.Kind.*;

/** A running replacement reads rows it has just written, including the opening row. */
final class OpeningBalance {
    private static final Pattern PREVIOUS=Pattern.compile("(\\w+)\\[\\s*_n\\s*-\\s*1\\s*\\]");
    private static final Expression LAG=Expression.all("lag");
    private static final Pattern IN_FIRST=Pattern.compile("(?i)in\\s++(?:1|f)(?:\\s*/\\s*(?:1|f))?");
    private static final Pattern FULL=Pattern.compile("(?i)in\\s++[1f]\\s*+/\\s*+l");
    private static final Pattern ORDER=Pattern.compile("\\(\\s*+("+LocalFlow.V+")\\s*+\\)");
    private static final Pattern BY=Pattern.compile("(?:^|\\s|:)by(?:s(?:o(?:r(?:t)?)?)?)?\\s");
    private static final Pattern INPUT=Pattern.compile("(?i)(?:"+Checks.SIMPLE_PREFIX+"\\s++)*+inp(?:u(?:t)?)?\\s++([\\w\\s]++)");
    private static final Pattern TYPE=Pattern.compile("(?i)byte|int|float|long|double|str(?:L|\\d+)");
    private static final Set<String> READ_ONLY=Set.of("assert","list","summarize","count","display","format","label","order","save","describe","sort","gsort","isid");
    private final Map<String,Integer> lost=new HashMap<>();
    void clear(){lost.clear();}
    int prior(int before,String name){
        int line=lost.getOrDefault(name,0);
        return line<before?line:0;
    }

    private static boolean lag(Expression e,String target){
        if(e.kind!=UNKNOWN)return false;
        Matcher m=PREVIOUS.matcher(e.text);
        return m.matches()&&m.group(1).equals(target);
    }
    /** Functions and comparisons can absorb a missing argument. Follow only required arithmetic operands. */
    private static Expression previous(Expression e,String target){
        if(e==null)return null;
        Deque<Expression> terms=new ArrayDeque<>();
        terms.add(e);
        while(!terms.isEmpty()){
            Expression x=terms.removeFirst();
            if(lag(x,target))return x;
            if(x.kind==SUM||x.kind==PRODUCT||x.kind==QUOTIENT||x.kind==NEGATE)terms.addAll(x.parts);
        }
        return null;
    }

    /** A concrete way the condition can include a first row: a measured opening
     * and no change (zero added or subtracted, a unit factor). This is a
     * possible case, never an assertion about the actual data. */
    private static Map<String,Double> operands(Expression e){
        Map<String,Double> inputs=new HashMap<>();
        Deque<Expression> terms=new ArrayDeque<>();
        terms.add(e);
        while(!terms.isEmpty()){
            Expression x=terms.removeFirst();
            if(x.kind!=SUM&&x.kind!=PRODUCT&&x.kind!=QUOTIENT&&x.kind!=NEGATE)continue;
            for(Expression part:x.parts){
                if(part.kind==NAME&&!part.text.equals("_n")&&!part.text.equals("_N"))
                    inputs.put(part.text,x.kind==SUM||x.kind==NEGATE?0d:1d);
                else terms.add(part);
            }
        }
        return inputs;
    }
    private static boolean missing(Expression x){
        return x.kind==CALL&&!x.parts.isEmpty()&&(x.text.equals("missing")||x.text.equals("mi"));
    }
    private static Boolean first(Expression e,String target,Map<String,Double> inputs){
        if(e.kind==AND||e.kind==OR){
            boolean or=e.kind==OR,unknown=false;
            for(Expression x:e.parts){
                Boolean b=first(x,target,inputs);
                if(b==null)unknown=true;
                else if(b==or)return or;
            }
            if(unknown)return null;
            return !or;
        }
        if(e.kind==NOT){
            Boolean x=first(e.parts.get(0),target,inputs);
            if(x==null)return null;
            return !x;
        }
        if(missing(e)){
            boolean unknown=false;
            for(Expression x:e.parts){
                if(lag(x,target)||x.kind==MISSING)return true;
                if(x.kind==NUMBER||x.kind==NAME&&(x.text.equals(target)||inputs.containsKey(x.text)
                    ||x.text.equals("_n")||x.text.equals("_N")))continue;
                unknown=true;
            }
            if(unknown)return null;
            return false;
        }

        if(e.kind==COMPARE){
            Expression a=e.parts.get(0),b=e.parts.get(1);
            // The first observation in a group of at least two is before the last one.
            if(a.kind==NAME&&b.kind==NAME){
                if(a.text.equals("_n")&&b.text.equals("_N"))return e.text.startsWith("<")||e.text.equals("!=");
                if(a.text.equals("_N")&&b.text.equals("_n"))return e.text.startsWith(">")||e.text.equals("!=");
            }
            boolean reversed=a.kind==NUMBER||a.kind==MISSING;
            if(reversed){Expression swap=a;a=b;b=swap;}
            if(lag(a,target)&&(b.kind==MISSING||b.kind==NUMBER)){
                // A subscript before the first row reads plain missing. It can pass a high cutoff.
                Expression test=Expression.comparing(reversed?b:LAG,e.text,reversed?LAG:b);
                return test.at(LAG.text,'.',0);
            }
            if(a.kind==NAME&&inputs.containsKey(a.text)&&!a.text.equals(target))
                return e.at(a.text,(char)0,inputs.get(a.text));
            if(a.kind==NAME&&a.text.equals(target)&&b.kind==MISSING)
                return e.at(target,(char)0,0);
            if(missing(a)&&b.kind==NUMBER&&(e.text.equals("==")||e.text.equals("!="))){
                Boolean truth=first(a,target,inputs);
                if(truth==null)return null;
                return ((truth?1:0)==b.value())==e.text.equals("==");
            }
        }
        return e.at("_n",(char)0,1);
    }
    private static boolean overwrites(Guards.Assignment a,Checks.Item item){
        if(!a.some())return true;
        if(a.ranged())return FULL.matcher(a.value.substring(a.result().shut).strip()).matches();
        if(a.where()==null)return false;
        Map<String,Double> inputs=operands(a.result());
        Checks.Parsed p=item.syntax();
        if(BY.matcher(p.head).find()){
            // A one-based sequence can satisfy a test on the ordering key even at its first row.
            Matcher key=ORDER.matcher(item.key).region(0,p.skip);
            if(key.find())inputs.putIfAbsent(key.group(1),1d);
        }
        Boolean active=first(a.where(),a.target,inputs);
        return Boolean.TRUE.equals(active)||active==null&&a.where().kind==OR&&a.value.substring(a.at()).contains("_n");
    }

    /** An input header gives column names and types, not proof of the starting amount. */
    private static boolean numericInput(String header,String target){
        Matcher m=INPUT.matcher(header);
        if(!m.matches())return false;
        boolean text=false;
        for(String token:Rx.split(m.group(1),"\\s+")){
            if(TYPE.matcher(token).matches()){text=token.regionMatches(true,0,"str",0,3);continue;}
            if(token.equals(target))return !text;
            text=false;
        }
        return false;
    }
    /** A positive line holds the assignment. A negative one identifies an input header. */
    private static int opening(Checks checks,String target,boolean fullRange){
        int at=checks.at();
        for(int i=at-1;i>=0&&at-i<=24;i--){
            Checks.Item item=checks.items().get(i);
            if(item.key.length()>2000)return 0;
            if(item.foreign)return numericInput(item.key,target)?-item.line:0;
            Checks.Parsed p=item.syntax();
            if(p.frameAt>=0||p.macro||p.braces||Checks.captured(p.head))return 0;
            if(READ_ONLY.contains(p.command))continue;
            if(!p.command.equals("generate")&&!p.command.equals("replace"))return 0;
            Guards.Assignment a=p.note.assign();
            if(a==null||!a.sign.equals("="))return 0;
            if(!a.target.equals(target)){
                if(p.command.equals("replace")&&target.startsWith(a.target))return 0;
                continue;
            }
            Expression x=a.result();
            if(x==null||x.kind==MISSING||x.kind==TEXT||a.type.startsWith("str")||previous(x,target)!=null)return 0;
            // A whole-sample range after a constant assignment already has specific comparison advice.
            if(fullRange&&!a.some()&&x.kind==NUMBER)return 0;
            if(!a.some()||a.ranged()&&IN_FIRST.matcher(a.value.substring(x.shut).strip()).matches()
                ||!a.ranged()&&a.where()!=null&&Boolean.TRUE.equals(a.where().at("_n",(char)0,1)))return item.line;
            return 0;
        }
        return 0;
    }

    void visit(Checks checks,Checks.Item item,List<Finding> out,int from){
        Checks.Parsed p=item.syntax();
        boolean replace=p.command.equals("replace");
        boolean candidate=replace&&p.body.indexOf('[')>=0&&p.body.contains("_n");
        if(!candidate&&lost.isEmpty())return;
        if(p.macro||p.frameAt>=0||p.braces||Checks.captured(p.head)||item.key.length()>2000){clear();return;}
        if(READ_ONLY.contains(p.command))return;
        if(!replace&&!p.command.equals("generate")){clear();return;}
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("=")){clear();return;}
        if(!lost.isEmpty()){
            if(from<out.size())comparison(item,a,out,from);
            lost.keySet().removeIf(v->v.startsWith(a.target));
        }
        if(!candidate)return;
        Expression lag=previous(a.result(),a.target);
        if(lag==null||!overwrites(a,item))return;
        int seed=opening(checks,a.target,a.ranged());
        if(seed==0)return;
        String rows=BY.matcher(p.head).find()?" in each group":"";
        String source=seed>0?"the original starting values on line "+seed:"the original "+a.target+" values entered after line "+(-seed);
        String condition=a.where()==null?"":"Check whether the if condition admits the opening row. ";
        int pos=item.pos+p.skip+a.from;
        if(a.where()!=null)for(int j=from;j<out.size();j++){
            Finding f=out.get(j);
            if(f.code.equals("MISS")&&!f.fix.isEmpty()&&f.start>=pos+a.at())
                out.set(j,new Finding(f.line,f.start,f.end,f.level,f.code,f.title,f.detail+
                    " A missing-value guard alone cannot protect the opening value of "+a.target+".",""));
        }
        checks.warn(pos+lag.from,pos+lag.to,"MISS","This update can erase the opening value of "+a.target+rows,
            condition+"On the first row"+rows+", "+a.target+"[_n-1] has no previous row. Missing values can then propagate. "+
            "Check the order"+rows+" and recompute from "+source+". "+
            "If the opening value must stay, restrict the update to _n > 1, keeping any other conditions. "+
            "Guard genuine missing values only after checking the recomputed series.","");
        if(lost.size()<32)lost.put(a.target,item.line);
    }

    /** A guard by itself cannot recover observations lost in the update. */
    private void comparison(Checks.Item item,Guards.Assignment a,List<Finding> out,int from){
        Expression e=a.result();
        if(e==null||e.kind!=COMPARE)return;
        int pos=item.pos+item.syntax().skip+a.from;
        for(Expression side:e.parts){
            if(side.kind!=NAME||!lost.containsKey(side.text))continue;
            int line=lost.get(side.text);
            for(int j=from;j<out.size();j++){
                Finding f=out.get(j);
                if(!f.code.equals("MISS")||f.fix.isEmpty()||f.start>pos+side.from||f.end<pos+side.to)continue;
                out.set(j,new Finding(f.line,f.start,f.end,f.level,f.code,"Check the opening value of "+side.text+" before guarding this test",
                    "The running update on line "+line+" may have erased "+side.text+". Verify the order and recompute from the original opening values first. "+
                    "Numeric missing values pass a high cutoff. Decide how this test should handle genuine missing values after recomputation.",""));
            }
        }
    }
}
