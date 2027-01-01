package doai;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.*;

/**
 * Stata clocks count milliseconds. Daily functions can return missing or a
 * plausible but wrong date near the epoch. Convert elapsed time to days first.
 */
final class Moments {
    private Moments(){}
    /** Complete eight-digit decimal text from a numeric input. */
    static Expression digitSource(Expression text){
        if(text.kind!=Expression.Kind.CALL||!text.text.equals("string")&&!text.text.equals("strofreal")
            ||text.parts.size()!=2||text.parts.get(1).kind!=Expression.Kind.TEXT)return null;
        String fmt=Values.literal(text.parts.get(1).text);
        if(!"%08.0f".equals(fmt)&&!"%8.0f".equals(fmt))return null;
        return text.parts.get(0);
    }
    static java.time.LocalDate calendarDay(double value){
        if(value!=Math.rint(value)||value<10000101||value>99991231)return null;
        int digits=(int)value;
        try{return java.time.LocalDate.of(digits/10000,digits/100%100,digits%100);}
        catch(java.time.DateTimeException invalid){return null;}
    }
    /** These read days, weeks, months, quarters or years. */
    static final Set<String> DAILY=Set.of("year","month","day","dow","doy","quarter","week","halfyear","mofd","qofd","wofd","hofd","yofd","dofm","dofq","dofw","dofh","dofy");
    /** Daily readers with the full calendar bounds. dow() and wofd() can return values outside them. */
    static final Set<String> FROM_DAY=Set.of("year","month","day","doy","quarter","week","halfyear","mofd","qofd","hofd","yofd");
    static final int FIRST_DAY=-679350,AFTER_LAST_DAY=2936550; // 1 Jan 0100 through 31 Dec 9999
    static boolean outsideDay(double day){return day<FIRST_DAY||day>=AFTER_LAST_DAY;}
    private static final Set<String> METADATA=Set.of("format","label","order","display","list","count","summarize","describe");
    /** Follow a short chain of direct writes in one dataset. Display formats
     * neither convert the value nor prove the units of an imported number. */
    static String clockSource(Checks check,int before,Expression input){
        Expression value=input;
        // Limit the number of writes, not lines of output between them.
        // Every assignment that asks for a date also consumes one write
        // on subsequent scans, bounding revisits to long display blocks.
        for(int i=before,writes=0;;i--){
            if(value.kind==Expression.Kind.CALL)
                return MAKES.contains(value.text)?value.text:null;
            if(value.kind!=Expression.Kind.NAME||i<0||writes==12)return null;
            if((i&127)==0)check.checkpoint();
            Checks.Parsed p=DecisionAdvice.statement(check,i);
            if(p==null||p.body.length()>2048)return null;
            if(METADATA.contains(p.command))continue;
            if((p.command.equals("drop")||p.command.equals("keep"))
                &&Guards.SUBSET.matcher(p.body).matches())continue;
            boolean replace=p.command.equals("replace");
            if(!replace&&!p.command.equals("generate")&&!p.command.equals("clonevar"))return null;
            writes++;
            Guards.Assignment write=p.note.assign();
            if(write==null||!write.sign.equals("="))return null;
            if(!write.target.equals(value.text)){
                if(replace&&value.text.startsWith(write.target))return null;
                continue;
            }
            if(write.some()||write.type.startsWith("str")||write.result()==null)return null;
            value=write.result();
        }
    }
    static String conversion(String source){
        return source.equals("Clock")||source.equals("Cofd")||source.equals("Cofc")?"dofC":"dofc";
    }
    private static final Pattern READER=Pattern.compile("\\b(?:year|month|day|dow|doy|quarter|week|halfyear|[mqwhy]ofd)\\s*\\(");
    private static boolean readsDay(Expression e){
        return e.kind==Expression.Kind.CALL&&e.parts.size()==1
            &&(FROM_DAY.contains(e.text)||e.text.equals("dow")||e.text.equals("wofd"));
    }
    /** Highlight only an identified mismatch. A string containing a call
     * has already been masked, and a conversion is a different expression. */
    static void calendar(Checks check,int pos,Guards.Note note,Map<Integer,Integer> adjacent){
        if(note.text.indexOf('(')<0||!READER.matcher(note.text).find())return;
        Checks.Parsed p=DecisionAdvice.statement(check,check.at());
        if(p==null)return;
        Guards.Assignment a=note.assign();
        if(a==null||!a.sign.equals("=")||a.type.startsWith("str"))return;
        Expression e=a.result();
        if(e==null)return;
        if(e.kind==Expression.Kind.COMPARE||e.kind==Expression.Kind.SUM||e.kind==Expression.Kind.PRODUCT||
            e.kind==Expression.Kind.QUOTIENT){
            // Two dates in the same expression can have different units.
            // Check each operand independently, including mixed conversions.
            calendarCall(check,pos,a,e.parts.get(0),adjacent);
            calendarCall(check,pos,a,e.parts.get(1),adjacent);
        }else calendarCall(check,pos,a,e,adjacent);
    }
    private static void calendarCall(Checks check,int pos,Guards.Assignment a,Expression e,
                                     Map<Integer,Integer> adjacent){
        if(!readsDay(e))return;
        Expression argument=e.parts.get(0);
        String source=clockSource(check,check.at()-1,argument);
        if(source==null)return;
        String days=conversion(source),example=argument.kind==Expression.Kind.NAME?
            "Pass a daily date using "+e.text+"("+days+"("+argument.text+")).":
            "Convert the timestamp with "+days+"() before calling "+e.text+"().";
        int start=pos+a.from+e.from;
        check.warn(start,pos+a.from+e.to,"DATEUNIT",e.text+"() expects days, "+source+"() supplies milliseconds",
            example+" The unconverted value can give a plausible wrong result near 1 Jan 1960 or a missing result. Verify a known date.","");
        // Link one directly dependent threshold. Recheck after later repairs
        // so that fixing its missing policy never hides a units mismatch.
        if(e==a.result()&&argument.kind==Expression.Kind.NAME&&FROM_DAY.contains(e.text)){
            Checks.Parsed next=DecisionAdvice.statement(check,check.at()+1);
            if(next==null||!next.command.equals("generate"))return;
            Guards.Assignment flag=next.note.assign();
            if(flag==null||flag.result()==null)return;
            Expression test=flag.result();
            if(test.kind==Expression.Kind.COMPARE&&test.text.startsWith(">")&&test.parts.get(0).kind==Expression.Kind.NAME
                &&test.parts.get(0).text.equals(a.target)&&test.parts.get(1).kind==Expression.Kind.NUMBER)
                adjacent.put(check.items().get(check.at()+1).pos+next.skip+flag.from+test.open,start);
        }
    }
    static void combine(Map<Integer,Integer> adjacent,List<Finding> findings){
        if(adjacent.isEmpty())return;
        Map<Integer,Finding> dates=new HashMap<>();Set<Integer> combined=new HashSet<>();
        for(Finding f:findings)if(f.code.equals("DATEUNIT"))dates.put(f.start,f);
        for(int i=0;i<findings.size();i++){
            Finding f=findings.get(i);
            if(!f.code.equals("MISS"))continue;
            Finding date=dates.get(adjacent.get(f.start));
            if(date==null)continue;
            combined.add(date.start);
            if(!f.fix.isEmpty()||!f.detail.contains("returns milliseconds"))
                findings.set(i,new Finding(f.line,f.start,f.end,f.level,f.code,date.title,date.detail+
                    " A missing result can pass this test. A guard alone cannot recover the date.",""));
        }
        if(!combined.isEmpty())findings.removeIf(f->f.code.equals("DATEUNIT")&&combined.contains(f.start));
    }
    /** These make a date with time. */
    private static final Set<String> MAKES=Set.of("clock","Clock","mdyhms","dhms","cofd","Cofd","cofC","Cofc","now"),KEEP=Set.of("round","floor","ceil","int","trunc");
    private static final String MILLI="3600000|60000|86400000|1000\\s*\\*\\s*(?:60|3600|86400)|(?:60|3600|24)\\s*\\*\\s*(?:60\\s*\\*\\s*)*1000\\b|msof\\w+\\s*\\(",V="(?<![\\w.`$'}])([A-Za-z_]\\w*)",MAKE="[-+]?\\s*(?:tc|tC|clock|Clock|mdyhms|dhms|cofd|Cofd|cofC|Cofc|now)\\s*\\(";
    private static final Pattern HINT=Pattern.compile("\\bt[cC]\\s*\\(|clock\\s*\\(|Clock\\s*\\(|hms\\s*\\(|ofd\\s*\\(|dof[cC]\\s*\\(|\\bcofC|\\bCofc|\\bnow\\s*\\(|\\b(?:hh|mm|ss)C?\\s*\\(|%-?t[cC]|\\b(?:hours|minutes|seconds|msof\\w+|clock\\w+|Clock\\w+)\\s*\\(|000\\b|\\b[cC]locktime\\b|\\bdelta\\s*\\("),
        COMPARED=Pattern.compile(V+"\\s*(?:[<>]=?|[=!~]=)\\s*"+MAKE),WITHIN=Pattern.compile("\\binrange\\s*\\(\\s*"+V+"\\s*,\\s*"+MAKE),
        READ=Pattern.compile("(?<=[=+\\-*/(<>&|!])\\s*(?:dof[cC]|hhC?|mmC?|ssC?)\\s*\\(\\s*([A-Za-z_]\\w*)\\s*\\)"),
        FORMAT=Pattern.compile("^form(?:at?)?\\s+(.*%-?t[cC].*)$"),PART=Pattern.compile("^([A-Za-z_]\\w*)\\s*\\[.*\\]$|^[LlFf]\\d*\\.([A-Za-z_]\\w*)$"),
        // hours(end-start), clockdiff(start, end, "hour"), (end-start)/3600000 and start+msofhours(5) count milliseconds, too.
        SPAN=Pattern.compile("\\b(?:hours|minutes|seconds)\\s*\\(\\s*([A-Za-z_]\\w*)\\s*-\\s*([A-Za-z_]\\w*)\\s*\\)|\\b[cC]lock(?:diff|diff_frac)\\s*\\(\\s*([A-Za-z_]\\w*)\\s*,\\s*([A-Za-z_]\\w*)|\\b[cC]lockpart\\s*\\(\\s*([A-Za-z_]\\w*)"
            +"|\\(\\s*([A-Za-z_]\\w*)\\s*-\\s*([A-Za-z_]\\w*)\\s*\\)\\s*/\\s*\\(?\\s*(?:"+MILLI+")"),
        SHIFT=Pattern.compile(V+"\\s*[-+]\\s*(?:[\\d.]+\\s*\\*\\s*|\\(\\s*[\\d.]+\\s*\\*\\s*)?(?:"+MILLI+")"),
        STEPS=Pattern.compile("^(?:ts|xt)set\\s+(?:[A-Za-z_]\\w*\\s+)?([A-Za-z_]\\w*)\\s*,.*(?:\\b[cC]locktime\\b|\\bdelta\\s*\\(\\s*\\(?\\s*[\\d.]*\\s*(?:sec|min|hour|hr|h\\b)|\\bformat\\s*\\(\\s*%-?t[cC]).*$"),
        TEXTS=Pattern.compile("^tostring\\s+([^,]*),.*\\bformat\\s*\\(\\s*%-?t[cC].*$"),SHOWN=Pattern.compile("\\b(?:string|strofreal)\\s*\\(\\s*([A-Za-z_]\\w*)\\s*,\\s*(?:`\")?\"?%-?t[cC]"),
        MADE=Pattern.compile("^\\s*(?:\\w+\\s+)*?(\\S+?)\\s*=(?!=)\\s*[^=]*?"+MAKE),
        LOADS=Pattern.compile("(?i)^(?:(?:qui|cap|noi)\\w*\\s*:?\\s+)*(?:u|us|use|import|insheet|infile|infix|odbc|sysuse|webuse|input)\\b"),
        SETS=Pattern.compile("(?i)^(?:.*:\\s*)?(?:(?:qui|cap|noi)\\w*\\s+)*(?:g\\w*|egen|replace|clonevar|rename|ren|recode|destring|encode|decode)\\b(.*)$");
    private static final Pattern ASKED=Pattern.compile("\\b(?:year|month|day|dow|doy|quarter|week|halfyear|[mqwhy]ofd)\\s*\\(\\s*([A-Za-z_]\\w*)\\s*\\)");
    private static final Pattern FILED=Pattern.compile("(?is)^(sav?e?|u|us|use)\\s+(\"[^\"]*\"|`\"[^\"]*\"'|[^\\s,]+)\\s*(?:,.*)?$"),TEMPVAR=Pattern.compile("^tempvar\\s+(.+)$"),HELD=Pattern.compile("`(\\w+)'");
    private static final Pattern RENAMED=Pattern.compile("(?i)^(?:(?:qui|cap|noi)\\w*\\s*:?\\s+)*ren(?:ame?)?\\s+([A-Za-z_]\\w*)\\s+([A-Za-z_]\\w*)$");
    /** The variables that year() and its like are asked about. format *time %tc then says something about these. */
    static Set<String> asked(List<Checks.Item> items){Set<String> out=new LinkedHashSet<>();for(Checks.Item it:items)if(it.key.indexOf('(')>=0)for(Matcher m=ASKED.matcher(it.key);m.find();)out.add(m.group(1));return out;}
    static boolean hint(String code){return code.indexOf('(')>=0||code.indexOf('%')>=0||code.indexOf("000")>=0||code.indexOf("locktime")>=0?HINT.matcher(code).find():false;}
    private static final Pattern DAY=Pattern.compile("^form(?:at?)?\\s+([\\w\\s]*?)\\s+%-?t?d\\w*$"),OF_DAY=Pattern.compile("^(?:g\\w*|egen)\\s+(?:\\w+\\s+)?([A-Za-z_]\\w*)\\s*=\\s*(?:dof[cC]|mdy|date|daily)\\s*\\(.*$");
    /** The variables that a line of their own shows to be days: format startday %td, or gen startday = dofc(start). A format start* %tc says nothing about them. */
    static Set<String> days(List<Checks.Item> items){
        Set<String> out=new HashSet<>();for(Checks.Item it:items){
            String k=it.key.strip();Matcher m=k.indexOf('%')>=0?DAY.matcher(k):null;if(m!=null&&m.matches())out.addAll(Arrays.asList(m.group(1).split("\\s+")));
            m=k.indexOf('(')>=0?OF_DAY.matcher(k):null;if(m!=null&&m.matches())out.add(m.group(1));
        }
        return out;
    }
    /** The variables that this line treats as dates with time: d >= tc(1jan2020 00:00:00), dofc(d), hh(d). */
    static Set<String> signs(String code){
        Set<String> out=new LinkedHashSet<>();
        for(Pattern p:List.of(COMPARED,WITHIN,READ,SPAN,SHIFT))for(Matcher m=p.matcher(code);m.find();)for(int k=1;k<=m.groupCount();k++)if(m.group(k)!=null)out.add(m.group(k));
        Matcher m=STEPS.matcher(code.strip());if(m.matches())out.add(m.group(1));
        m=TEXTS.matcher(code.strip());if(m.matches())for(String x:m.group(1).strip().split("\\s+"))if(Rx.matches(x,"[A-Za-z_]\\w*"))out.add(x);
        return out;
    }
    /** gen day = string(start, "%tcCCYY-NN-DD"), in a line with its texts. */
    static Set<String> shown(String body){
        if(body.indexOf("%t")<0&&body.indexOf("%-t")<0)return Set.of();Set<String> out=new LinkedHashSet<>();for(Matcher m=SHOWN.matcher(body);m.find();)out.add(m.group(1));return out;
    }
    /** The variables in format start end %tc, or null. In format d %td start %tc it is only start, although Stata then uses the first format alone. */
    static List<String> formatted(String code){
        if(code.indexOf('%')<0)return null;Matcher m=FORMAT.matcher(code.strip());if(!m.matches())return null;
        List<String> out=new ArrayList<>(),open=new ArrayList<>();boolean first=false,clock=false;
        for(String w:m.group(1).strip().split("[\\s,]+")){
            if(!w.startsWith("%")){if(first){if(clock)out.add(w);}else open.add(w);continue;}
            boolean c=Rx.matches(w,"%-?t[cC].*");if(open.isEmpty()){first=true;clock=c;}else{if(c)out.addAll(open);open.clear();}
        }
        return out.isEmpty()?null:out;
    }
    /** This value is a date with time, if these variables are. The time between two of them is not. */
    static boolean is(Expression e,Predicate<String> known){return count(e,known)==1;}
    private static int count(Expression e,Predicate<String> known){
        List<Expression> p=e.parts;
        switch(e.kind){
            case NAME:return known.test(e.text)?1:0;
            // start[1] and L.start
            case UNKNOWN:{Matcher m=PART.matcher(e.text);return m.matches()&&known.test(m.group(1)!=null?m.group(1):m.group(2))?1:0;}
            case NUMBER:{double k=e.text.startsWith("tc")||e.text.startsWith("tC")?1e12:Table.number(e);return Math.abs(k)>=1e11&&Math.abs(k)<=1e13?1:0;}
            case NEGATE:return -count(p.get(0),known);
            case SUM:return count(p.get(0),known)+(e.text.equals("-")?-1:1)*count(p.get(1),known);
            case CALL:
                if(MAKES.contains(e.text))return 1;
                if(KEEP.contains(e.text)&&!p.isEmpty())return count(p.get(0),known);
                if((e.text.equals("max")||e.text.equals("min"))&&p.size()>1){for(Expression x:p)if(count(x,known)!=1)return 0;return 1;}
                if(e.text.equals("cond")&&p.size()==3){int a=count(p.get(1),known),b=count(p.get(2),known);return (a==1||p.get(1).kind==Expression.Kind.MISSING)&&(b==1||p.get(2).kind==Expression.Kind.MISSING)&&a+b>0?1:0;}
                return 0;
            default:return 0;
        }
    }
    /** Every name that looks like a date with time somewhere in the do-file. "*" where a macro or a wildcard stands for the name. */
    static Set<String> everywhere(List<Checks.Item> items){
        Set<String> out=new HashSet<>();
        for(Checks.Item it:items){
            String k=it.key;if(!hint(k))continue;out.addAll(signs(k));List<String> l=formatted(k);if(l==null&&k.indexOf('%')>=0&&k.indexOf("form")>=0){int i=k.indexOf("form");l=formatted(k.substring(i));}
            if(l!=null)for(String x:l)out.add(Rx.matches(x,"[A-Za-z_]\\w*")?x:"*");
            Matcher m=MADE.matcher(k);if(m.find()){String x=m.group(1);out.add(Rx.matches(x,"[A-Za-z_]\\w*")?x:"*");}
        }
        return out;
    }
    /** format d %tc can also stand below the line that reads d. That counts for data that are opened only once, and for a variable that no line changes. A merge, an append or restore opens no new data. */
    static Set<String> loaded(List<Checks.Item> items){
        Set<String> out=new LinkedHashSet<>();boolean any=false;for(Checks.Item it:items)if(hint(it.key)){any=true;break;}if(!any)return out;
        // save t2, and then use t2: these are the same data. The number of the last line that shows a name to be a date with time.
        Set<String> saved=new HashSet<>(),temps=new HashSet<>();Map<String,Integer> last=new HashMap<>();
        int loads=0,at=0;for(Checks.Item it:items){
            at++;String k=it.key;Matcher f=FILED.matcher(it.syntax().body.strip());boolean use=false;if(f.matches()){String g=f.group(2).replaceAll("[\"`']","").replaceFirst("\\.dta$","");if(f.group(1).startsWith("s"))saved.add(g);else use=saved.contains(g);}
            Matcher t=TEMPVAR.matcher(k);if(t.find())temps.addAll(Arrays.asList(t.group(1).strip().split("\\s+")));
            if(LOADS.matcher(k).find()&&!use&&++loads>1)return Set.of();if(!hint(k))continue;
            Set<String> now=new LinkedHashSet<>(signs(k));List<String> l=formatted(k);if(l!=null)for(String x:l)if(Rx.matches(x,"[A-Za-z_]\\w*"))now.add(x);out.addAll(now);for(String x:now)last.put(x,at);
        }
        if(out.isEmpty())return out;
        // ren t visit, and format visit %tc further down: t is a date with time in the file.
        Map<String,String> was=new HashMap<>();for(int i=items.size()-1;i>=0;i--){Matcher m=RENAMED.matcher(items.get(i).key.strip());if(m.matches()&&out.contains(m.group(2))&&last.getOrDefault(m.group(2),items.size()+1)>i+1){was.put(m.group(2),m.group(1));out.add(m.group(1));}}
        for(Checks.Item it:items){
            Matcher m=SETS.matcher(it.key);if(!m.matches())continue;String l=m.group(1);
            // tempvar w, and then gen `w' = 1: no name of a variable in the file.
            if(!temps.isEmpty()&&l.indexOf('`')>=0){int k=l.indexOf('=');String to=k<0?l:l.substring(0,k);Matcher w=HELD.matcher(to);StringBuffer b=new StringBuffer();while(w.find())w.appendReplacement(b,temps.contains(w.group(1))?"doai_temp":Matcher.quoteReplacement(w.group()));w.appendTail(b);l=k<0?b.toString():b+"=";}
            if(l.indexOf('`')>=0||l.indexOf('$')>=0||l.indexOf('*')>=0&&l.indexOf('=')<0)return Set.of();int eq=l.indexOf('=');
            Matcher r=RENAMED.matcher(it.key.strip());if(r.matches()&&r.group(1).equals(was.get(r.group(2)))){out.remove(r.group(2));continue;}
            for(String x:(eq<0?l:l.substring(0,eq)).split("\\W+"))for(int k=0;x!=null&&k<5;k++){out.remove(x);x=was.get(x);}
        }
        return out;
    }
}
