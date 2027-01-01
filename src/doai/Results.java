package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Which results in r() hold a number at one point of a do-file. drop, keep, count, egen, merge and append empty r()
 * before they fill it again, while replace, sort, use and save leave it as it is. So after "drop if wage < r(p1)",
 * r(p99) is missing, and "drop if wage > r(p99)" drops nothing. Each command here was run in Stata 19.
 */
final class Results {
    private static final Set<String> KEEPS=Set.of("","display","local","global","scalar","if","else","foreach","forvalues","while","continue","generate","replace","clonevar","cumul","markout","creturn","encode","decode","sort","gsort",
        "label","format","order","aorder","move","rename","assert","preserve","restore","compress","set","version","list","expand","timer","sleep","tempvar","tempfile","tempname","tokenize","gettoken","args","syntax","unab","macro",
        "confirm","matrix","predict","notes","note","char","pwd","cd","which","error","estimates","return","ereturn","save","saveold","use","clear","mata","export","outsheet","svmat","input","fillin","cross","contract",
        "file","postfile","post","postclose","postutil","putexcel","putdocx","putpdf","quietly","noisily","capture","end","program","erase","rm","copy","mkdir","rmdir","shell","type","window","more","about","sysdir",
        "mark","recast","range","frame","frames","stack","insheet","infile","webuse","graph");
    /** estimates store leaves r() alone, estimates restore does not. graph export does, and a new graph does not. */
    private static final Pattern GOES=Pattern.compile("(?i)^(?:lab?e?l?\\s+(?:li?s?t?|dir?)|mat\\w*\\s+(?:gls|op|vec)?ac\\w*|clear\\s+mat\\w*|est\\w*\\s+(?!sto?r?e?\\b|save\\b)\\w+|gr\\w*\\s+(?!export\\b|drop\\b|close\\b|set\\b|query\\b)\\w+|frames?\\s+dir)\\b");
    /** Short forms that Library.command leaves as they are, with the letters that Stata needs. */
    private static final Map<String,Integer> SHORT_FORMS=Map.ofEntries(Map.entry("scalar",3),Map.entry("matrix",3),Map.entry("sort",2),Map.entry("gsort",3),Map.entry("list",1),Map.entry("preserve",4),Map.entry("format",4),Map.entry("order",3),
        Map.entry("save",2),Map.entry("use",1),Map.entry("local",2),Map.entry("assert",2),Map.entry("confirm",4),Map.entry("return",3),Map.entry("ereturn",4),Map.entry("estimates",3),Map.entry("tempvar",5),Map.entry("tempname",5),Map.entry("tempfile",5),
        Map.entry("macro",2),Map.entry("label",2),Map.entry("display",2),Map.entry("version",3),Map.entry("postfile",5),Map.entry("tokenize",5),Map.entry("outsheet",4),Map.entry("compress",3),Map.entry("restore",4));
    /** Storing or retrieving r() can change the available results, never the observations. */
    private static final Pattern STORAGE=Pattern.compile("(?i)^_return\\s+(?:hold|restore)\\s+\\S+\\s*$");
    static boolean storage(String cmd,String s){return cmd.equals("_return")&&STORAGE.matcher(s).matches();}
    static boolean keeps(String cmd,String s){
        Boolean b=KEPT.get(cmd);if(b==null){b=keeps(cmd);if(KEPT.size()<5000)KEPT.put(cmd,b);}
        return b&&!GOES.matcher(s).find();
    }
    private static final Map<String,Boolean> KEPT=new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean keeps(String cmd){
        if(KEEPS.contains(cmd))return true;
        if(cmd.length()<8)for(var e:SHORT_FORMS.entrySet())if(cmd.length()>=e.getValue()&&e.getKey().startsWith(cmd))return true;
        return false;
    }
    private static final Pattern BASIC=Pattern.compile("N|mean|sd|Var|min|max|sum|sum_w"),SHORT=Pattern.compile("N|mean|min|max|sum|sum_w"),
        FULL=Pattern.compile("N|mean|sd|Var|min|max|sum|sum_w|p(?:1|5|10|25|50|75|90|95|99)|skewness|kurtosis"),ANY=Pattern.compile("N|mean|sd|Var|min|max|sum|sum_w|p\\d+|skewness|kurtosis"),NONE=Pattern.compile("(?!)");
    private static final Map<String,Pattern> LEAVES=Map.ofEntries(Map.entry("drop",Pattern.compile("N_drop|k_drop")),Map.entry("keep",Pattern.compile("N_drop|k_drop")),Map.entry("count",Pattern.compile("N")),
        Map.entry("egen",NONE),Map.entry("merge",NONE),Map.entry("append",NONE),Map.entry("joinby",NONE),Map.entry("recode",NONE),Map.entry("collapse",NONE),Map.entry("sysuse",NONE),Map.entry("tsset",NONE),Map.entry("xtset",NONE),
        Map.entry("tabulate",Pattern.compile("N|r|c|chi2|p|p_exact|gamma|taub|CramersV|chi2_lr|p_lr")),Map.entry("levelsof",Pattern.compile("N|r")));
    /** The few other commands that give a result the name it has after summarize. */
    private static final Map<String,Pattern> SHARE=Map.of("ci",Pattern.compile("mean"),"cii",Pattern.compile("mean"),"ameans",Pattern.compile("mean|Var"),"xtsum",BASIC,"stci",Pattern.compile("p\\d+"),"stsum",Pattern.compile("p\\d+"));
    private static final Pattern DETAIL=Pattern.compile("(?i),.*\\bd(?:e(?:t(?:a(?:i(?:l)?)?)?)?)?\\b"),MEANONLY=Pattern.compile("(?i),.*\\bmean(?:o(?:n(?:l(?:y)?)?)?)?\\b");
    private static final Results PLAIN=new Results("s",BASIC,true),BRIEF=new Results("m",SHORT,true),LONG=new Results("d",FULL,true),
        PLAIN_SOME=new Results("si",BASIC,true),BRIEF_SOME=new Results("mi",SHORT,true),LONG_SOME=new Results("di",FULL,true);
    private static final Pattern SOME=Pattern.compile("(?i)\\s(?:if|in)\\s");
    private final String name;private final Pattern known;private final boolean only;
    private Results(String name,Pattern known,boolean only){this.name=name;this.known=known;this.only=only;}
    /** What this command leaves, or null when r() stays as it was. */
    static Results after(String cmd,String s){
        if(keeps(cmd,s))return null;
        if(cmd.equals("summarize")){
            boolean some=SOME.matcher(s).find();
            return s.indexOf(',')<0?some?PLAIN_SOME:PLAIN:Guards.option(DETAIL,s).lookingAt()?some?LONG_SOME:LONG:Guards.option(MEANONLY,s).lookingAt()?some?BRIEF_SOME:BRIEF:some?PLAIN_SOME:PLAIN;
        }
        Pattern p=LEAVES.get(cmd);if(p!=null)return new Results(p==NONE?"-":cmd,p,true);
        p=SHARE.get(cmd);return new Results(p==null?"?":cmd,p==null?NONE:p,false);
    }
    /** r(p99) after "summarize wage, detail" is a number. After any other command, only names that summarize does not use are taken for numbers. */
    boolean has(String result,boolean sure){
        // Only the number of rows is there when no row fits the condition.
        if(sure&&name.endsWith("i")&&name.length()==2&&!result.equals("N")&&!result.startsWith("sum"))return false;
        return known.matcher(result).matches()||!only&&(result.equals("N")||!ANY.matcher(result).matches());
    }
    /** Restrict the edit to percentiles that detail actually returns. */
    boolean omittedPercentile(String key){
        return (this==PLAIN||this==BRIEF)&&key.startsWith("p")&&FULL.matcher(key).matches();
    }
    /** Recognize the percentiles returned by summarize, detail. */
    static String percentile(Expression e){
        if(e==null||e.kind!=Expression.Kind.CALL||!e.text.equals("r")||e.parts.size()!=1)return null;
        Expression key=e.parts.get(0);
        return key.kind==Expression.Kind.NAME&&key.text.startsWith("p")&&FULL.matcher(key.text).matches()?key.text:null;
    }
    private static final Set<String> THROUGH=Set.of("generate","replace","local","global","scalar","display","format",
        "assert","sort","gsort","list","tempname","tempvar","tempfile","order","rename","label","summarize");
    private static final Pattern READ_PERCENTILE=Pattern.compile("\\br\\s*+\\(\\s*+p[1-9]");
    /** Arithmetic propagates a missing percentile. Stay out of calls such
     * as cond() and max() that can choose a different, measured result. */
    private static Expression percentileRead(Expression value){
        if(value==null||value.shut-value.open>2048)return null;
        Deque<Expression> pending=new ArrayDeque<>();
        pending.push(value);
        while(!pending.isEmpty()){
            Expression part=pending.pop();
            if(percentile(part)!=null)return part;
            switch(part.kind){
                case COMPARE:
                    if(part!=value)continue;
                    if(!part.text.startsWith("<")&&!part.text.startsWith(">")){
                        for(Expression x:part.parts)if(percentile(x)!=null)return x;
                        continue;
                    }
                    pending.push(part.parts.get(1));pending.push(part.parts.get(0));break;
                case NEGATE:case SUM:case PRODUCT:case QUOTIENT:
                    for(int k=part.parts.size()-1;k>=0;k--)pending.push(part.parts.get(k));
                    break;
                default:break;
            }
        }
        return null;
    }
    /** An r(p#) read after a known r-class command. Require a visible
     * detailed summary before that command. Neither an unknown command nor
     * a captured command proves which results are still in force. */
    static boolean displaced(Checks c){
        Checks.Item item=c.items().get(c.at());
        if(item.key.indexOf('(')<0||item.key.indexOf('p')<0||!READ_PERCENTILE.matcher(item.key).find())return false;
        Checks.Parsed p=DecisionAdvice.statement(c,c.at());
        if(p==null)return false;
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("=")||a.type.startsWith("str"))return false;
        Expression read=percentileRead(a.result());
        String key=percentile(read);if(key==null)return false;
        int changed=-1;
        for(int k=c.at()-1;k>=0&&k>=c.at()-16;k--){
            Checks.Parsed previous=DecisionAdvice.statement(c,k);
            if(previous==null||previous.body.length()>2048)return false;
            String cmd=previous.command;
            if(!THROUGH.contains(cmd)&&!LEAVES.containsKey(cmd))return false;
            Results left=after(cmd,previous.body);
            if(left==null)continue;
            if(!left.only)return false;
            if(!left.has(key,false)){
                changed=k;
                continue;
            }
            if(changed<0||!cmd.equals("summarize"))return false;
            Checks.Item overwrite=c.items().get(changed);
            String r="r("+key+")";
            int pos=item.pos+p.skip+a.from;
            c.warn(pos+read.from,pos+read.to,"MISS",overwrite.syntax().command+" on line "+overwrite.line+" replaced "+r,
                "For the sample on line "+c.items().get(k).line+", save "+r+
                " in a local or scalar immediately after summarize, detail and use the saved value here. "+
                "This read returns missing. For a different sample, request detail there. Check r(N)>0 and the cutoff before another command replaces the results.","");
            return true;
        }
        return false;
    }
    @Override public String toString(){return name;}
}
