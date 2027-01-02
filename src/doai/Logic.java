package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Data-independent checks for portability, string literals and related replacements.
 * Only inspect simple forms. Unknown macros, joins and conditional branches are not evidence.
 */
final class Logic {
    static void ready(){}
    static Pattern rx(String r){return Pattern.compile(r,Pattern.CASE_INSENSITIVE);}
    static final String V="[a-zA-Z_]\\w{0,31}+";
    static final Pattern LABEL=rx("^la(?:b(?:e(?:l)?)?)?\\s+v(?:a(?:r(?:i(?:a(?:b(?:l(?:e)?)?)?)?)?)?)?\\s+"+V+"\\s+(~)");
    static final Pattern USERPATH=rx("^(?:[a-z]:[/\\\\]users[/\\\\]|/(?:home|users)/)[^/\\\\]+[/\\\\]");
    static final Pattern INSTALL=rx("^ssc\\s+inst(?:all)?\\s+("+V+")\\b");
    static final Pattern CORRUPT=Pattern.compile("(?:Ã[\\u0080-\\u00bf]|Â[\\u0080-\\u00bf]|â[\\u0080-\\u00bf€][\\u0080-\\u00bf\\u2010-\\u203a]|\\ufffd)");
    static final Pattern DUPTEST=Pattern.compile("(?<![\\w.$`])("+V+")\\s*==\\s*(-?\\d+(?:\\.\\d+)?)(?![.\\w])");
    static final Pattern LIST=rx("^replace\\s+("+V+")\\s*=\\s*(~|-?\\d++)\\s+if\\s+inlist\\(\\s*("+V+")\\s*,\\s*([0-9,\\s\\-]++)\\)(?:\\s*==\\s*1)?$");
    static final Pattern CONVERT=rx("^("+V+")\\s*\\+\\s*("+V+")\\s*/\\s*(24|60|100|1000|3600)(?=\\s|$)");
    static final Pattern QUAL=rx("(?<!\\s)\\s++if(?:\\s++|(?=[(!~]))");
    /** An observation with a missing value in any of the variables is left out. */
    private static final Set<String> COMPLETE=Set.of("regress","logit","probit","logistic","poisson","nbreg","ologit","oprobit","mlogit","tobit","ivregress","xtreg","xtlogit","areg","reghdfe","glm","cloglog","qreg","correlate","scatter",
        "oneway","loneway","anova","mixed","xtmixed","melogit","meprobit","mepoisson","xtprobit","xtpoisson","xtnbreg","clogit","rreg","truncreg","betareg","fracreg","cnsreg","mvreg","manova","ivreg2","ivreghdfe","ppmlhdfe","stcox","streg","spearman","pca","factor");
    private static final Pattern PAIRWISE=rx("\\bpw\\b");
    /** The same for a single variable. With two, a missing value in one does not leave out the other. */
    private static final Set<String> SINGLE=Set.of("total","proportion","summarize","histogram","hist","kdensity","centile","_pctile","tabstat","mean","ttest","qnorm","swilk","sktest",
        "ranksum","kwallis","robvar","sdtest","ksmirnov","median","cumul","gladder","ladder","qladder","lv","sfrancia","dotplot","quantile","symplot","stem");
    /** xtile q = income if income > 0: income is what goes in, and where it is missing nothing comes out. signrank a = b needs both. */
    private static final Pattern PUT_IN=rx("^(?:(?:xtile|pctile|gquantiles|fastxtile)\\s+("+V+"\\s*)=\\s*("+V+")|egen\\s+(?:(?:byte|int|long|float|double)\\s+)?"+V+"\\s*=\\s*()(?:rank|std|cut)\\(\\s*("+V+")\\s*\\)|sign(?:rank|test)\\s+("+V+"\\s*)=\\s*("+V+"|-?[\\d.]+))$");
    static final Pattern UPPER=Pattern.compile("(?<![\\w.$`])("+V+")\\s*+(?:<|[!~]=\\s*+\\.)");
    static final Pattern MISSFN=rx("\\b(?:mi(?:ssing)?|inrange)\\s*\\(([^()]*)\\)");
    static final Pattern ARG=Pattern.compile(V);
    static final Pattern EQDOT=Pattern.compile("(?<![\\w.$`])("+V+")\\s*+==\\s*+\\.(?![0-9a-z])");
    static final Pattern REPL=rx("^replace\\s+("+V+")\\s*=\\s*("+V+")\\s+if\\s+("+V+")\\s*>=?\\s*("+V+")\\s*(?=&|$)");
    static final Pattern SETMISS=rx("^replace\\s+("+V+")\\s*=\\s*\\.\\s+if\\s+");
    static final Pattern FLAGS=rx("^\\w+\\s+(?:(?:byte|float|double|long|int)\\s+)?"+V+"\\s*=\\s*\\(?\\s*("+V+")\\s*==\\s*-?\\d+\\s*\\)?\\s*&\\s*(?:("+V+")\\s*[!~]=\\s*\\.|!mi(?:ssing)?\\(\\s*("+V+")\\s*\\))$");
    static final Pattern COMPLEMENT=rx("("+V+")\\s*\\*\\s*("+V+")\\s*/\\s*(\\d{1,4})\\s*\\+\\s*("+V+")\\s*\\*\\s*\\(\\s*(\\d{1,4})\\s*-\\s*("+V+")\\s*\\)\\s*/\\s*(\\d{1,4})\\s*$");
    static final Pattern DIRECT=rx("^\\w+\\s+(?:(?:byte|float|double|long|int)\\s+)?("+V+")\\s*=\\s*("+V+")(?:\\s+if\\s+.*)?$");
    static final Pattern RATIO=rx("^replace\\s+("+V+")\\s*=\\s*("+V+")\\s*/\\s*("+V+")\\s+if\\s+(.+)$");
    static final Pattern CLIP=rx("^replace\\s+("+V+")\\s*=\\s*\\.\\s+if\\s+\\(?\\s*!\\s*inrange\\s*\\(\\s*("+V+")\\s*,\\s*0\\s*,\\s*100\\s*\\)");
    static final Pattern PERCENT=Pattern.compile("\\*\\s*100(?![.\\d])");
    static final Pattern PART=Pattern.compile("(?<![.\\w])("+V+")\\s*/\\s*(24|60|3600)(?![.\\w])");
    static final Pattern POSITIVE=Pattern.compile("(?<![.\\w])("+V+")\\s*>\\s*0(?![.\\w])");
    private String direct="",source="",percent="";
    private int directLine,percentLine;
    private final Checks check;
    private final Document doc;

    private String lastTarget="",lastKey="",lastValue="",converted="",part="",factor="",missingVar="";
    private Set<String> lastList=Set.of();
    private int lastLine,convertLine;
    Logic(Checks check,Document doc){
        this.check=check;this.doc=doc;
    }
    private static final Pattern ASKED=Pattern.compile("(?i)^\\s*(?:(?:qui\\w*|cap\\w*|noi\\w*)\\s+)*(?:else\\s+)?if\\b.*?(?:mi|missing)\\s*\\(([^()]*)\\)");
    /** if !missing(x[1]) gen h = x > 5: the writer asks for missing values of x in this very line. A code such as .a is no reason to add something. */
    boolean prefixed(int pos,String v){
        Matcher m=ASKED.matcher(doc.text.substring(doc.lineStart(doc.line(pos)),pos));
        return m.find()&&Pattern.compile("(?<!\\w)"+Pattern.quote(v)+"(?!\\w)").matcher(m.group(1)).find();
    }
    private String literal(int at){
        if(at<0||at>=doc.text.length()||doc.text.charAt(at)!='"')return "";
        int stop=doc.lineEnd(doc.line(at)),end=doc.text.indexOf('"',at+1);
        return end<0||end>stop||end-at>4000?"":doc.text.substring(at+1,end);
    }
    private void profile(int start,String value){
        Matcher path=USERPATH.matcher(value);
        if(path.find())check.warn(start,start+path.end(),"USERPATH","A user-specific path limits reproducibility",
            "This path points inside a user profile. Derive a project root from the launch folder or pass it as an argument, then check the path before use.","");
    }
    private static final Pattern FILE_USING=rx("\\susing\\s++"),
        FILE_SUB=rx("^(?:graph\\s++(?:export|save)|put(?:docx|pdf)\\s++save|putexcel\\s++set)\\s++"),
        COPY_TO=rx("^copy\\s++[^\\s,]++\\s++");
    /** Only inspect a file argument. The first literal can be a filter, a label or a sheet name. */
    private void fileArgument(int pos,String s,String cmd){
        int i;
        switch(cmd){
            case "save":case "saveold":case "mkdir":case "run":case "include":
                i=0;while(i<s.length()&&!Character.isWhitespace(s.charAt(i)))i++;
                while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;
                break;
            case "graph":case "putdocx":case "putpdf":case "putexcel":case "copy":
                Matcher sub=(cmd.equals("copy")?COPY_TO:FILE_SUB).matcher(s);
                if(!sub.find())return;i=sub.end();break;
            case "export":case "import":case "outfile":case "outsheet":case "file":
            case "log":case "cmdlog":case "postfile":case "merge":case "append":
                Matcher using=FILE_USING.matcher(s);
                if(!using.find())return;i=using.end();break;
            default:return;
        }
        if(i>=s.length())return;
        if(s.charAt(i)=='~'){
            int quote=pos+i;
            if(doc.text.startsWith("`\"",quote))quote++;
            profile(quote+1,literal(quote));
        }else{
            int end=i;
            while(end<s.length()&&!Character.isWhitespace(s.charAt(end))&&",;".indexOf(s.charAt(end))<0)end++;
            profile(pos+i,s.substring(i,end));
        }
    }
    private void strings(int pos,String s,String cmd){
        fileArgument(pos,s,cmd);
        int first=s.indexOf('~');if(first<0)return;
        if(cmd.equals("label")||cmd.equals("lab")){
            Matcher m=LABEL.matcher(s);
            if(m.find()){
                int offset=pos+m.start(1)+1;String value=literal(offset-1).stripTrailing();
                int n=value.codePointCount(0,value.length());
                if(n>80&&value.indexOf('`')<0&&value.indexOf('$')<0){
                    check.warn(offset+value.offsetByCodePoints(0,80),offset+value.length(),"LABEL80",
                        "Variable label exceeds 80 characters","The label has "+n+" characters. Stata truncates variable labels after 80. Shorten it or put the longer definition in a note.","");
                }
            }
        }
        int seen=0;
        for(int i=first;i>=0&&seen++<30;i=s.indexOf('~',i+1)){
            String value=literal(pos+i);if(value.isEmpty())continue;
            if(i==first&&(cmd.equals("global")||cmd.equals("local")||cmd.equals("cd")||cmd.equals("do")||cmd.equals("use")||cmd.equals("sysdir")))
                profile(pos+i+1,value);
            if(ascii(value))continue;
            Matcher m=CORRUPT.matcher(value);
            if(m.find())check.warn(pos+i+1+m.start(),pos+i+1+m.end(),"ENCODING","Possible text encoding mismatch",
                "This literal resembles text decoded with a different encoding. Check the original spelling and compare it with the values in the data.","");
        }
    }
    /** "drop if x < 5" leaves the missing values in, just as "keep if x >= 5" does. Often that is meant. So this speaks only
     * about one plain test of a variable that comes straight from the data, when no line of the file asks for its missing values. */
    void stays(int pos,String s,Guards.Note note,Set<String> special){
        if(note.tests().size()!=1)return;
        Guards guards=check.guards;Expression e=note.tests().get(0);
        if(e.kind!=Expression.Kind.COMPARE||!s.substring(e.shut).isBlank())return;
        boolean less=e.text.startsWith("<"),more=e.text.startsWith(">");if(!less&&!more)return;
        Expression x=e.parts.get(less?0:1),limit=e.parts.get(less?1:0);
        // drop if income < 0 only removes codes such as -9.
        if(x.kind!=Expression.Kind.NAME||!limit.fixed()||limit.value()<=0)return;
        String v=x.text;if(v.length()>64||special.contains(v)||guards.likely.test(v)||outer(v,s))return;
        // An inline input marks its columns as written. Their actual missing
        // values carry the same risk as a gap in a field read from disk.
        if((!check.origin.raw(v)&&check.unknown("entered gap "+v)>Range.VOID)||asked(v))return;
        if(check.unknown(v)<=Range.RARE||check.unused(v))return;String test=s.substring(e.from,e.to);
        check.warn(pos+e.from,pos+e.to,"MISS","Missing values stay in the data",
            "Stata treats a missing value as larger than any number, so this line keeps observations where "+v+" is missing. If they should go too, name them in the condition."+(further(pos+e.from,pos+e.to)?behindIt("| missing("+v+")"):"")+guards.history(v),test+" | missing("+v+")");
    }
    /** This name can stand for a scalar here, or for a cell of a matrix. Where the data have a variable with that name, Stata reads the variable. */
    private boolean outer(String v,String s){
        if(!check.guards.named(v))return false;
        for(int k=s.indexOf(v+"[");k>=0;k=s.indexOf(v+"[",k+1)){int e=s.indexOf(']',k);if((k==0||!Character.isLetterOrDigit(s.charAt(k-1))&&s.charAt(k-1)!='_')&&s.substring(k,e<0?s.length():e).indexOf(',')>=0)return true;}
        return !check.column(v);
    }
    private final Map<String,Boolean> asked=new HashMap<>();
    private Boolean loops;
    private static final Pattern IN_LOOP=Pattern.compile("(?:\\bmi(?:ssing)?\\s*\\(\\s*[`$]|['}]\\s*(?:[=!~]=|<|>=)\\s*\\.(?!\\d))"),LISTS=rx("(?m)^\\s*(?:foreach|local?|gl(?:obal)?|for|unab)\\b.*$");
    /** Some line of the file asks for the missing values of this variable, by its name or through a macro. */
    private boolean asked(String v){
        return asked.computeIfAbsent(v,k->{
            String t=doc.text;
            if(Pattern.compile("(?<!\\w)"+k+"\\s*(?:[=!~]=|<|>=)\\s*\\.(?!\\d)|\\.\\s*(?:[=!~]=|>|<=)\\s*"+k+"(?!\\w)|\\bmi(?:ssing)?\\s*\\([^()\\n]*\\b"+k+"\\b|\\b(?:mv\\w+code|misstable|mdesc|nmissing|npresent|ipolate|isid|codebook|inspect|row(?:miss|nonmiss)|egen\\s+\\w+\\s*=\\s*rowmiss)\\b[^\\n]*\\b"+k+"\\b").matcher(t).find())return true;
            if(loops==null)loops=IN_LOOP.matcher(t).find();
            if(loops)for(Matcher m=LISTS.matcher(t);m.find();)if(includes(m.group(),k))return true;
            return false;
        });
    }
    private static boolean ascii(String s){for(int i=0;i<s.length();i++)if(s.charAt(i)>127)return false;return true;}
    /** Track only consecutive assignments. Never infer units from a field name. */
    private void scale(int pos,String s,String cmd,boolean macro){
        boolean replace=cmd.equals("replace"),gen=cmd.equals("generate");
        if(macro||(!gen&&!replace)){
            direct="";percent="";return;
        }
        if(!percent.isEmpty()&&replace&&s.contains("inrange")){
            Matcher m=CLIP.matcher(s);
            if(m.find()&&percent.equals(m.group(1))&&percent.equals(m.group(2)))
                check.warn(pos+m.start(2),pos+m.end(),"BOUNDARY","Rounding can discard a valid percentage",
                    "The calculation on line "+percentLine+" uses division. A result just above 100 can be a rounding artifact. Inspect values near the limit before assigning missing.","");
        }
        percent="";
        if(s.indexOf('/')>=0&&s.indexOf('*')>=0&&s.contains("100")){
            Matcher a=Checks.ASSIGN.matcher(s);
            if(a.matches()){
                String expr=a.group(4);Matcher q=QUAL.matcher(expr);
                if(q.find())expr=expr.substring(0,q.start());
                if(expr.indexOf('/')>=0&&PERCENT.matcher(expr).find()&&!expr.contains("round(")){
                    percent=a.group(2);percentLine=doc.line(pos);
                }
            }
        }
        if(!direct.isEmpty()&&replace){
            Matcher nulling=SETMISS.matcher(s);
            if(nulling.find()&&direct.equals(nulling.group(1)))return;
            if(s.indexOf('/')>=0&&s.indexOf('|')<0){
                Matcher m=RATIO.matcher(s);
                if(m.matches()&&direct.equals(m.group(1))){
                    Matcher cond=EQDOT.matcher(m.group(4));
                    while(cond.find())if(direct.equals(cond.group(1))){
                        check.note(pos+m.start(2),pos+m.end(3),"SCALE","Check the scale of this fallback ratio",
                            "Line "+directLine+" copied "+source+" directly. This fallback divides "+m.group(2)+" by "+m.group(3)+". If the source is a percentage, the ratio needs the same scale. Check for a zero denominator.","");break;
                    }
                }
            }
        }
        direct="";
        if(gen&&s.indexOf('=')>=0){
            Matcher m=DIRECT.matcher(s);
            if(m.matches()){
                direct=m.group(1);source=m.group(2);directLine=doc.line(pos);
            }
        }
    }
    private void components(int pos,String s){
        Matcher a=Checks.ASSIGN.matcher(s);if(!a.matches())return;
        Matcher q=QUAL.matcher(s).region(a.start(4),s.length());if(!q.find())return;
        Matcher plus=PART.matcher(s).region(a.start(4),q.start());
        int count=0;
        while(count++<32&&plus.find()){
            Matcher gt=POSITIVE.matcher(s).region(q.end(),s.length());
            while(gt.find())if(plus.group(1).equals(gt.group(1))){
                check.warn(pos+gt.start(),pos+gt.end(),"WHOLE","The strict cutoff excludes whole units",
                    "This component is divided by "+plus.group(2)+" and added to another amount. A zero remainder fails the condition. Check whether exact whole units are allowed.","");
                return;
            }
        }
    }
    void resetFrame(){
        direct=source=percent=lastTarget=lastKey=lastValue=converted=part=factor=missingVar="";
        lastList=Set.of();
    }
    /** An invalid divisor makes the whole column missing, even if a later recode gives every row a number. */
    private void modulus(int pos,Guards.Assignment a){
        Expression e=a==null?null:a.result();
        if(e==null||e.kind!=Expression.Kind.CALL||!e.text.equals("mod")||e.parts.size()!=2)return;
        Expression b=e.parts.get(1);
        double d=Values.constant(b);
        if(b.kind==Expression.Kind.QUOTIENT){
            double by=Values.constant(b.parts.get(1));
            if(by!=0)d=Values.constant(b.parts.get(0))/by;
        }
        boolean negativeAbs=b.kind==Expression.Kind.NEGATE&&b.parts.get(0).kind==Expression.Kind.CALL&&b.parts.get(0).text.equals("abs")&&b.parts.get(0).parts.size()==1;
        if(negativeAbs||b.kind==Expression.Kind.MISSING||Double.isFinite(d)&&d<=0)
            check.warn(pos+a.from+b.from,pos+a.from+b.to,"MISS","The divisor in mod() makes the result missing",
                "Stata returns a missing value whenever the second argument of mod() is zero, negative or missing. Check the divisor used to calculate "+a.target+".","");
    }
    /** A constant shift can invalidate the quotient even on rows where
     * all source fields are measured. Keep the remedy on the calculation. */
    private boolean shiftedDivision(int pos,Guards.Assignment write){
        if(write==null||!write.sign.equals("=")||write.ranged()||!ARG.matcher(write.target).matches())return false;
        Checks.Parsed p=check.items().get(check.at()).syntax();
        if(p.repeat!=null||p.braces||p.frameAt>=0||p.body.indexOf('$')>=0)return false;
        Expression rhs=write.result(),gate=write.where();
        if(rhs==null||gate==null&&write.some())return false;
        if(p.macro)quoted=true;
        String reason=SelectionChecks.computedDivisor(check,rhs,gate);
        if(reason==null)return false;
        quoted=true;
        if(reason.isEmpty())return true;
        int start=pos+write.from+rhs.open,end=pos+write.from+rhs.shut;
        String target=write.target;
        if(rhs.kind==Expression.Kind.COMPARE){
            check.note(start,end,"MISS","A missing quotient passes this comparison",
                reason+" Stata ranks missing above finite numbers. If "+target+" should mark only defined ratios, require a measured quotient.","");
        }else{
            if(gate!=null&&CommandChecks.plainTarget(write,gate,0)
                ||check.unknown("recorded target "+target)==Values.INPUT_SAFE)return true;
            if(check.vague(target)||!CommandChecks.localDeclared(check,target,target))return false;
            check.note(start,end,"OVERWRITE","Check the denominator before replacing "+target,
                reason+" This can erase a prior value of "+target+"."+CommandChecks.initializedAdvice(check,target)+
                " To retain prior values, require a defined quotient on this update. Check that the denominator is measured and nonzero.","");
        }
        return true;
    }
    void context(int pos,String s,String cmd,boolean macro,Guards.Note note){
        scale(pos,s,cmd,macro);
        strings(pos,s,cmd);
        if(!macro)SelectionChecks.inspect(check,pos,cmd,note);
        // Without an ordered comparison risks() does not run. Check
        // local operands and divisions even on unrestricted updates.
        if(cmd.equals("replace")&&(macro||s.indexOf('/')>=0||s.indexOf('=')!=s.lastIndexOf('='))&&s.indexOf('>')<0&&s.indexOf('<')<0){
            Guards.Assignment a=note.assign();
            boolean handled=s.indexOf('/')>=0&&shiftedDivision(pos,a);
            if(!handled&&a!=null&&a.sign.equals("=")&&!a.ranged()&&ARG.matcher(a.target).matches()){
                Expression rhs=a.result();
                if(macro)updateInputs(pos+a.from,a.target,rhs,a.where(),Set.of(),true);
                else if(SelectionChecks.measuredGroup(a.where())!=null
                    ||rhs!=null&&rhs.kind==Expression.Kind.QUOTIENT&&s.indexOf('|')>=0
                        &&rhs.parts.get(1).kind==Expression.Kind.NAME
                        &&check.unknown("zero divisor "+a.target+" "+rhs.parts.get(1).text)==Values.INPUT_LOSS){
                    if(rhs==null)longRisk(pos,a,Set.of());
                    else inputRisk(pos+a.from,a.target,rhs,a.where(),Set.of(),null,false);
                }
            }
        }
        if(cmd.equals("ssc")){
            Matcher m=INSTALL.matcher(s);if(m.find()&&check.shipped(m.group(1)))
                check.note(pos+m.start(1),pos+m.end(1),"BUNDLED","This command also ships with the project",
                    "A matching ado-file is present in the project folder. Check which version the project needs before installing it again."+Checks.lookup(m.group(1)),"");
        }
        if(cmd.equals("replace")&&s.contains("inlist")&&!macro){
            Matcher list=note.list();
            if(list!=null){
                Set<String> values=new LinkedHashSet<>();
                for(String v:list.group(4).split(","))values.add(v.strip());
                String target=list.group(1),output=list.group(2),key=list.group(3);
                if(output.equals("~"))output=literal(pos+list.start(2));
                if(check.conditions.overlap!=pos&&!values.contains("")&&target.equals(lastTarget)&&!target.equals(key)&&key.equals(lastKey)&&!output.equals(lastValue)){
                    for(String v:values)if(lastList.contains(v)){
                        check.warn(pos+list.start(4),pos+list.end(4),"OVERLAP","Successive recodes overlap",
                            "Both this line and line "+lastLine+" set "+target+" when "+key+" is "+v+". The later assignment wins. Check the intended group.","");break;
                    }
                }
                lastList=values;lastTarget=target;lastValue=output;lastKey=key;lastLine=doc.line(pos);
            }else lastList=Set.of();
        }else lastList=Set.of();
        if(cmd.equals("generate")||cmd.equals("replace")){
            if(!macro&&s.contains("mod"))modulus(pos,note.assign());
            if(cmd.equals("replace")&&!converted.isEmpty()){
                var a=note.assign();
                if(a!=null&&converted.equals(a.target)){
                    String expression=a.value;Matcher ifs=QUAL.matcher(expression);
                    if(ifs.find()&&expression.substring(0,ifs.start()).strip().equals(part))
                        check.warn(pos+a.from,pos+a.from+part.length(),"UNITS","A fallback may change the unit",
                            "Line "+convertLine+" divided "+part+" by "+factor+" when creating "+converted+". This branch uses it directly. Check whether it needs the same conversion.",part+" / "+factor);
                }else converted="";
            }else{
                converted="";
                if(s.indexOf('+')>=0&&s.indexOf('/')>=0){
                    var a=note.assign();
                    if(a!=null){
                        Matcher conv=CONVERT.matcher(a.value);
                        if(conv.find()){converted=a.target;part=conv.group(2);factor=conv.group(3);convertLine=doc.line(pos);}
                    }
                }
            }
            if(cmd.equals("replace")){
                Matcher m=s.indexOf('.')<0?null:SETMISS.matcher(s);missingVar=m!=null&&m.find()?m.group(1):"";
            }else if(!missingVar.isEmpty()){
                Matcher m=FLAGS.matcher(s);
                if(m.matches()&&missingVar.equals(m.group(1))&&(missingVar.equals(m.group(2))||missingVar.equals(m.group(3))))
                    check.warn(pos+m.start(1),pos+s.length(),"ZEROFLAG","Missing categories become zero",
                        "A recent recode assigned missing to "+missingVar+". An exclusion inside the expression returns 0. To preserve a missing indicator, put the exclusion in an if qualifier instead.","");
                else missingVar="";
            }
        }else{converted="";missingVar="";}
    }
    void independent(int pos,String s,String cmd){
        if(cmd.equals("recode"))RecodeRanges.check(check,pos,s);
        if((cmd.equals("replace")||cmd.equals("generate"))&&s.indexOf('+')>=0&&s.indexOf('/')>=0&&s.indexOf('>')>=0&&s.indexOf('|')<0)
            components(pos,s);
        if(s.indexOf('|')>=0&&s.contains("==")){
            Matcher m=DUPTEST.matcher(s);
            Map<String,Integer> seen=new HashMap<>();
            while(m.find()){
                String term=m.group(1)+"=="+m.group(2);
                Integer prev=seen.put(term,m.end());
                if(prev!=null&&s.substring(prev,m.start()).strip().equals("|")){
                    check.warn(pos+m.start(),pos+m.end(),"DUPTEST","The same test appears twice",
                        "The alternatives repeat "+term+". The second test adds no observations. Check whether another category was intended.","");break;
                }
            }
        }
        if(cmd.equals("replace")&&s.indexOf('>')>=0){
            Matcher m=REPL.matcher(s);
            if(m.find()&&m.group(1).equals(m.group(4))&&m.group(2).equals(m.group(3))&&!m.group(1).equals(m.group(2))&&
                    s.indexOf('|')<0&&!ruled(s).contains(m.group(1))){
                check.warn(pos+m.start(3),pos+m.end(4),"FALLBACK","A missing original blocks replacement",
                    "A finite "+m.group(2)+" cannot be greater than missing "+m.group(1)+". If this is a fallback, explicitly include missing originals and exclude missing candidates.","");
            }
        }
        if(cmd.equals("generate")&&s.contains("+")&&s.contains("-")&&s.contains("*")&&s.contains("/")){
            Matcher x=COMPLEMENT.matcher(s);
            if(x.find()&&x.group(2).equals(x.group(6))&&x.group(3).equals(x.group(5))&&x.group(3).equals(x.group(7))&&!x.group(1).equals(x.group(4))){
                check.warn(pos+x.start(),pos+x.end(),"WEIGHT0","A zero weight can still propagate missing",
                    "In Stata, zero times a missing value is missing. Check the endpoints when "+x.group(2)+" is zero or "+x.group(3)+" and only one value is available.","");
            }
        }
    }
    static boolean includes(String s,String variable){
        for(int at=s.indexOf(variable);at>=0;at=s.indexOf(variable,at+1)){
            int end=at+variable.length();
            if((at==0||!word(s.charAt(at-1)))&&(end==s.length()||!word(s.charAt(end))))return true;
        }
        return false;
    }
    private static boolean word(char c){return Character.isLetterOrDigit(c)||c=='_';}
    /** The variables that this text compares with an upper limit or with a missing value, or gives to missing(). */
    private static Set<String> ruled(String s){
        Set<String> out=new HashSet<>();
        for(Matcher m=UPPER.matcher(s);m.find();)out.add(m.group(1));
        for(Matcher m=MISSFN.matcher(s);m.find();)out.addAll(Conditions.words(m.group(1)));
        return out;
    }
    /** What is left of a condition when only its start can be read, as in x > 5 & y `op' 3 & x < . Empty when a command,
     * an option or nothing at all follows. */
    static String left(String s,Expression e,int end){
        int i=e.to;while(i<end&&(Character.isWhitespace(s.charAt(i))||s.charAt(i)==')'))i++;
        return i>=end||",[{_".indexOf(s.charAt(i))>=0||Character.isLetter(s.charAt(i))?"":s.substring(i,end);
    }
    private static final Pattern MACRO_LAST=Pattern.compile("(?:'|\\$\\w+)$");
    /** What follows a macro in the middle of a condition, as in foreign==0 `cond' & rep78>3. The macro and all that goes with it is left out.
     * Null when an "or" stands there, because nobody can tell which parts belong together, or when another command follows on the same line. */
    private static Expression beyond(String s,Expression e,int end,boolean follows){
        if(e.kind==Expression.Kind.OR)return null;
        int at=e.to;while(at<end&&(Character.isWhitespace(s.charAt(at))||s.charAt(at)==')'))at++;
        // `c' rep78>3: the macro holds the first test together with its &.
        if(!follows&&at<end&&(Character.isLetter(s.charAt(at))||s.charAt(at)=='('||s.charAt(at)=='!')&&!s.startsWith("in ",at)&&MACRO_LAST.matcher(s.substring(e.from,e.to)).find())return Expression.read(s,at,end);
        if(left(s,e,end).isEmpty())return null;
        int depth=0,open=0,from=-1,stop=end;
        for(int i=e.to;i<end;i++){
            char c=s.charAt(i);
            if(c=='`')open++;else if(c=='\''&&open>0)open--;
            else if(open>0)continue;
            else if(follows&&from<0&&(word(c)||c=='~'))return null;
            else if(c=='('||c=='[')depth++;else if(c==')'||c==']')depth=Math.max(0,depth-1);
            else if(depth>0)continue;
            else if(c=='|')return null;
            else if(c==','||c=='{'){stop=i;break;}
            else if(c=='&'&&from<0)from=i+1;
        }
        return from<0?null:Expression.read(s,from,stop);
    }
    /** Read a condition, also the parts that come after a macro. */
    private static void read(String s,Expression e,int end,Expression where,boolean follows,List<Expression> read,List<Expression.Risk> found){
        List<Expression> given=new ArrayList<>();if(where!=null)given.add(where);
        for(int i=0;e!=null&&i<8;i++){
            read.add(e);e.risks(given,found);
            given.add(e);e=beyond(s,e,end,follows);
        }
    }
    /** These calculate their condition once, and not for every row. */
    private static final Set<String> ONCE=Set.of("if","else","while","assert","display","local","global","return","forvalues","exit");
    static final Set<String> ASSIGNS=Set.of("generate","replace","egen","clonevar","scalar");
    private static final Set<String> TABLES=Set.of("tabulate","tab1","levelsof");
    private static final Pattern DRAWS=rx("^(?:tw\\w*|gr(?:a(?:p(?:h)?)?)?|sc(?:a\\w*)?|line|lowess|lpoly)$"),FRONT=rx("^(?:(?:gr(?:a(?:p(?:h)?)?)?|tw\\w*)\\s+)*+"),BARS=rx("^(?:h?bar|h?box|dot|pie|matrix)\\b"),KEEP_MISSING=rx("\\bm(?:i(?:s(?:s(?:i(?:n(?:g)?)?)?)?)?)?\\b(?!\\s*\\()");
    private static final Set<String> SERIES=Set.of("tsline","tsrline","xtline","newey","prais","arima","arch","vec","ucm");
    private static final Pattern A_DATE=Pattern.compile("\\b(?:t[cCdwmqhy]|mdy|dhms|mdyhms|y[wmqh]|date|clock)\\s*\\("),SERIES_PLOT=rx("^tsr?line\\b");
    /** tsline gdp if q >= tq(2000q1): rows without a time are not drawn, and arima leaves them out too.
     * Where the data were tsset before they were saved, a test against a date is about the time variable. */
    private boolean timed(String cmd,String s,Expression.Risk r,String v){
        boolean plot=DRAWS.matcher(cmd).matches();if(!plot&&!SERIES.contains(cmd))return false;
        if(!check.clock(v)&&!(A_DATE.matcher(s).region(r.from,Math.min(s.length(),r.to)).find()&&check.clock("")))return false;
        if(!plot)return true;
        int cut=-1;for(Matcher q=QUAL.matcher(s);q.find()&&q.end()<=r.from;)cut=q.start();if(cut<0)return false;
        int from=0;for(int i=cut-1,depth=0;i>=0;i--){char c=s.charAt(i);if(c==')')depth++;else if(c=='('&&depth-->0)continue;else if(c=='('||c=='|'){from=i+1;break;}}
        return SERIES_PLOT.matcher(FRONT.matcher(s.substring(from,cut).strip()).replaceFirst("").strip()).find();
    }
    /** A regression on a capped value still includes rows missing the original variable,
     * unless the model also requires that variable (including in an interaction). */
    private boolean allLeave(String cmd,String s,int at,String names,boolean plain){
        if(names.isEmpty())return false;
        for(String x:names.split(", "))if(!leaves(cmd,s,at,x,plain))return false;
        return true;
    }
    private static final Pattern GROUP_OPTION=rx("(?:^|[\\s,])(by|ov(?:e(?:r)?)?)\\s*\\(");
    private static final Pattern GROUP_TOKEN=rx("[(),]|\\bmiss(?:i(?:ng?)?)?\\b(?!\\s*\\()");
    /** by(group, missing) keeps missing groups. For over(group) the option
     * belongs to the graph itself. Skip nested options such as legend(off). */
    private static boolean includesMissing(String s,int start){
        Matcher options=GROUP_TOKEN.matcher(s).region(start,s.length());
        int depth=0;boolean comma=false;
        while(options.find()){
            char c=s.charAt(options.start());
            if(c=='(')depth++;
            else if(c==')'){if(depth==0)break;depth--;}
            else if(depth==0){if(c==',')comma=true;else if(comma)return true;}
        }
        return false;
    }
    private static final Pattern PIE=rx("^(?:gr\\w*\\s+)?pie\\b");
    private static final Set<String> COORDINATES=Set.of("line","bar","area","spike","dropline","rbar","rarea","rcap","rline","rspike","rcapsym","rconnected","rscatter","pcarrow");
    private static boolean scatter(String kind){return kind.length()>=2&&"scatter".startsWith(kind);}
    private static boolean plotsPoints(String word){
        String kind=Library.lower(word);
        return scatter(kind)||kind.length()>=3&&"connected".startsWith(kind)||COORDINATES.contains(kind);
    }
    private static final Pattern UNFILTERED=rx("\\(\\s*(\\w++)\\s++("+V+")\\s++("+V+")\\s*[,)]");
    private static final Pattern PLOT_AXIS=rx("\\b([xy])ax(?:i(?:s)?)?\\s*\\(\\s*+([0-9\\s]++)\\)");
    private static int plotEnd(String s,int from){
        int end=from,depth=0;
        for(;end<s.length();end++){
            char c=s.charAt(end);
            if(c=='(')depth++;
            else if(c==')'&&depth--==0)break;
        }
        return end;
    }
    /** Axis numbers for one parenthesized plot. xaxis(1 2) links the scales. */
    private static List<String> plotAxes(String s,int from,String xy){
        Matcher m=PLOT_AXIS.matcher(s).region(from,plotEnd(s,from));
        while(m.find())if(m.group(1).equalsIgnoreCase(xy))return Arrays.asList(Rx.split(m.group(2).strip(),"\\s+"));
        return List.of("1");
    }
    /** In (scatter y x if x>2) (line y t) the second plot already sets the
     * scale of y using every row. The first plot draws no point for missing x. */
    private static boolean sharedAxis(String s,int from,String[] words,String v){
        if(s.charAt(from-1)!='('||words.length!=3||!scatter(Library.lower(words[0])))return false;
        int other=v.equals(words[2])?1:v.equals(words[1])?2:0;
        if(other==0)return false;
        String xy=other==1?"y":"x";
        List<String> axes=plotAxes(s,from,xy);
        Matcher m=UNFILTERED.matcher(s);
        while(m.find()){
            String kind=Library.lower(m.group(1));
            if((scatter(kind)||kind.equals("line"))&&m.group(other+1).equals(words[other])
                    &&!Collections.disjoint(axes,plotAxes(s,m.start()+1,xy)))return true;
        }
        return false;
    }
    /** "regress wage age if age > 18" uses no observation where age is missing. Neither does the part (lfit y x if x >= 0) of a graph.
     * at is where the comparison stands. */
    private boolean leaves(String cmd,String s,int at,String v,boolean plain){
        boolean one=SINGLE.contains(cmd),table=TABLES.contains(cmd),plot=DRAWS.matcher(cmd).matches(),puts=cmd.equals("egen")||cmd.endsWith("tile")||cmd.endsWith("tiles")||cmd.startsWith("sign");
        // A missing value can be the only row that passes in a group. Stata
        // keeps that group in collapse and can give it an empty graph panel.
        boolean grouped=false;
        if(plain&&(plot||cmd.equals("histogram")||cmd.equals("hist")||cmd.equals("collapse"))){
            Matcher g=GROUP_OPTION.matcher(s).region(at,s.length());
            boolean overMissing=false;
            while(g.find()){
                boolean by=g.group(1).equalsIgnoreCase("by");
                if(cmd.equals("collapse"))return false;
                // by(x) itself excludes missing x. The option missing changes that.
                int right=s.indexOf(')',g.end()),comma=s.indexOf(',',g.end());
                if(right>g.end()){
                    int end=comma<0||comma>right?right:comma;
                    if(Conditions.words(s.substring(g.end(),end)).contains(v)){
                        if(by){if(!includesMissing(s,g.end()))return true;}
                        else if(!overMissing){if(!includesMissing(s,0))return true;overMissing=true;}
                    }
                }
                if(by||!PIE.matcher(s.stripLeading()).find())grouped=true;
            }
        }
        if(cmd.equals("collapse")){
            // collapse (mean) income if income > 1000: where income is missing, there is nothing to average.
            int c=-1;for(Matcher q=QUAL.matcher(s);q.find()&&q.end()<=at;)c=q.start();if(c<0)return false;boolean any=false;
            for(String w:Rx.split(s.substring(0,c).replaceAll("\\[[^\\]]*\\]\\s*$","").strip().replaceFirst("^\\w+","").replaceAll("\\([^()]*\\)|"+V+"\\s*="," ").strip(),"\\s+")){if(!w.equals(v))return false;any=true;}
            return any&&!Rx.matches(s,"(?is).*\\(\\s*(?:first|last)\\s*\\).*");
        }
        if(!one&&!table&&!plot&&!puts&&!COMPLETE.contains(cmd))return false;
        int cut=-1;for(Matcher q=QUAL.matcher(s);q.find()&&q.end()<=at;)cut=q.start();
        if(cut<0)return false;
        if(puts){Matcher m=PUT_IN.matcher(s.substring(0,cut).replaceAll("\\[[^\\]]*\\]\\s*$","").strip());return m.find()?v.equals(m.group(2))||v.equals(m.group(4))||m.group(5)!=null&&(v.equals(m.group(5).strip())||v.equals(m.group(6))):one&&alone(Rx.split(s.substring(0,cut).strip(),"\\s+"),v);}
        int from=0;
        if(plot)for(int i=cut-1,depth=0;i>=0;i--){
            char c=s.charAt(i);if(c==')')depth++;else if(c=='('&&depth-->0)continue;else if(c=='('||c=='|'){from=i+1;break;}
        }
        String part=s.substring(from,cut).strip();if(plot)part=FRONT.matcher(part).replaceFirst("");
        if(plot&&(part.isEmpty()||part.startsWith("(")))return !grouped&&everywhere(FRONT.matcher(s.substring(0,cut).strip()).replaceFirst(""),v,plain);
        int weight=part.indexOf('[');if(weight>=0)part=part.substring(0,weight);
        String[] words=Rx.split(part.strip(),"\\s+");int comma=s.indexOf(',',at);
        String layer=s;
        if(plain&&plot&&from>0&&s.charAt(from-1)=='('){
            layer=s.substring(from,plotEnd(s,from));
            // Another plot can cover the scale, but cannot repair a break in this line.
            if(sharedAxis(s,from,words,v))return !(BREAK_LINE.matcher(layer).find()&&JOIN_LINE.matcher(layer).find());
        }
        if(grouped)return false;
        if(table&&comma>0&&KEEP_MISSING.matcher(s).region(comma,s.length()).find())return false;
        // graph bar shows means of all its variables, twoway bar has an x and a y.
        if(one||table&&!cmd.equals("tabulate")||plot&&BARS.matcher(part).find()&&!TWO.matcher(s.stripLeading()).find()){
            return alone(words,v);
        }
        // With two outcomes in one plot, only the variable on the x axis is needed for both.
        if(plot)return axes(words,v,plain,layer);
        // spearman a b c, pw: each pair uses the observations that it has.
        if(cmd.equals("spearman")&&comma>0&&PAIRWISE.matcher(s.substring(comma)).find())return false;
        for(int i=1;i<words.length;i++){
            if(words[i].equals(v)||words[i].matches("[ic]\\."+v))return true;
            if(COMPLETE.contains(cmd)&&words[i].contains("#"))
                for(String term:words[i].split("#+"))if(term.equals(v)||term.matches("[ic]\\."+Pattern.quote(v)))return true;
        }
        return false;
    }
    /** svy, subpop(if wage > 0): mean wage. The command needs wage by itself. This is its name, and then its text. */
    String surveyed="";
    private static final Set<String> JOINT=Set.of("mean","total","proportion","ratio","tabulate");
    private boolean modelled(String v){
        int k=surveyed.indexOf('\n');if(k<0||!COMPLETE.contains(surveyed.substring(0,k))&&!JOINT.contains(surveyed.substring(0,k)))return false;
        String s=surveyed.substring(k+1);Matcher q=QUAL.matcher(s);if(q.find())s=s.substring(0,q.start());int c=s.indexOf(',');if(c>=0)s=s.substring(0,c);c=s.indexOf('[');if(c>=0)s=s.substring(0,c);
        String[] w=Rx.split(s.strip(),"[\\s()/#]+");for(int i=1;i<w.length;i++)if(w[i].equals(v)||w[i].matches("[ic]\\."+Pattern.quote(v)))return true;return false;
    }
    private static final Pattern TWO=rx("^(?:tw\\w*|gr\\w*\\s+tw\\w*)\\b");
    private static boolean alone(String[] words,String v){
        int n=0;boolean own=false;for(int i=1;i<words.length;i++)if(words[i].indexOf('(')<0){n++;own|=words[i].equals(v);}
        return own&&n==1;
    }
    private static final Pattern BREAK_LINE=rx("\\bcm\\w*\\s*\\(\\s*n");
    private static final Pattern JOIN_LINE=rx("\\bc(?:o|on|onn|onne|onnec|onnect)?\\s*\\(\\s*l\\s*\\)");
    private boolean axes(String[] words,String v,boolean plain,String plots){
        // In scatter y x, a missing x hides the point but y can still change
        // the scale. With cmissing(n) a missing point can also break a line.
        if(plain&&words.length>2&&plotsPoints(words[0])){
            // After gen gain=score-base, both coordinates of scatter gain base
            // are missing where base is missing. Neither can change the scale.
            String kind=Library.lower(words[0]);
            boolean pair=words.length==3&&(scatter(kind)||kind.equals("line")||kind.equals("bar"))&&!BREAK_LINE.matcher(plots).find();
            for(int i=1;i<words.length;i++)if(!words[i].equals(v)&&!(pair&&check.guards.tied(words[i],v)))return false;
        }
        return words.length>1&&words[words.length-1].equals(v)||words.length==3&&words[1].equals(v);
    }
    /** scatter y x || lfit y x || if x > 5, and twoway (scatter y x) (lfit y x) if x > 5. The condition is for all plots, so each one has to need the variable. */
    private boolean everywhere(String plots,String v,boolean plain){
        boolean brackets=plots.startsWith("(");int n=0;
        for(int i=0,from=0,depth=0;i<=plots.length();i++){
            char c=i<plots.length()?plots.charAt(i):'|';String one=null;
            if(c=='('){if(depth++==0&&brackets)from=i+1;}
            else if(c==')'){if(--depth==0&&brackets)one=plots.substring(from,i);}
            else if(c=='|'&&depth==0&&!brackets){one=plots.substring(Math.min(from,i),i);from=i+1;}
            if(one==null||one.isBlank())continue;
            one=FRONT.matcher(one.strip()).replaceFirst("");
            Matcher q=QUAL.matcher(one);if(q.find())one=one.substring(0,q.start());
            int comma=one.indexOf(',');if(comma>=0)one=one.substring(0,comma);
            String[] words=Rx.split(one.strip(),"\\s+");n++;
            if(SINGLE.contains(Library.command(Library.lower(words[0])))?!alone(words,v):!axes(words,v,plain,plots))return false;
        }
        return n>0;
    }
    /** The first = that assigns a value. */
    static int equals(String s){
        for(int i=s.indexOf('=');i>=0;i=s.indexOf('=',i+1)){
            if(i+1<s.length()&&s.charAt(i+1)=='='){i++;continue;}
            if(i>0&&"<>!~".indexOf(s.charAt(i-1))<0)return i;
        }
        return -1;
    }
    /** Comparisons in text that cannot be read as one expression. */
    private static void plain(Pattern risk,String s,int from,int end,List<Expression.Risk> out){
        int or=s.indexOf('|',from);if(or>=0&&or<end)return;
        Matcher m=risk.matcher(s).region(from,end).useTransparentBounds(true);Set<String> ruled=null;
        for(int i=0;i<256&&m.find();i++){
            if(ruled==null)ruled=ruled(s);
            if(!ruled.contains(m.group(1)))out.add(new Expression.Risk(m.group(1),m.start(),m.end()));
        }
    }
    private static final Pattern TAIL=rx("(?:in\\s+[^\\s,]+)?\\s*(?:,.*)?");
    /** A part of a value that decides whether the test beside it counts. In a & x > 5 it has to be true, in a | x > 5 it has to be false. */
    private static final class Part {
        final String text;final boolean not;
        Part(String text,boolean not){this.text=text;this.not=not;}
        String holds(){return not?"!("+text+")":text;}
    }
    private static String all(List<Part> parts){StringBuilder out=new StringBuilder();for(Part p:parts)out.append(p.holds()).append(" & ");return out.toString();}
    /** gap = day - day[_n-1] and L.x are missing in the first row on purpose, or at least by design. */
    private static final Pattern SHIFTED=rx("\\[\\s*_n\\s*[-+]|(?<!\\w)[LFDS]\\d*\\.[a-z_]"),ROWS=Pattern.compile("(?<!\\w)_[nN]\\b");
    private static final Set<String> SHOWN=Set.of("string","strofreal");
    private static final Pattern WHOLE=Pattern.compile("\\d{1,6}");
    /** A literal missing code in a test of the same field can partition the
     * unknown rows. Do not carry that partition into the all-code alternative. */
    private static boolean namesCode(Expression e,String name){
        if(e.kind==Expression.Kind.COMPARE||e.kind==Expression.Kind.CALL)
            for(Expression x:e.parts)if(x.kind==Expression.Kind.MISSING&&e.mentions(name))return true;
        for(Expression x:e.parts)if(namesCode(x,name))return true;
        return false;
    }
    /** Keep independent conditions in the optional zero-to-missing command.
     * Only remove simple exclusions on the threshold input itself. */
    private boolean defaultTerms(int pos,String s,Expression e,Expression.Risk r,List<Part> parts,int depth){
        if(depth>12||parts.size()>12)return false;
        if(e.kind==Expression.Kind.COMPARE&&e.from==r.from&&e.to==r.to)return true;
        if(e.kind==Expression.Kind.AND){
            for(Expression x:e.parts)if(!defaultTerms(pos,s,x,r,parts,depth+1))return false;
            return true;
        }
        if(e.mentions(r.name)){
            Expression x=e;boolean yes=true;
            while(x.kind==Expression.Kind.NOT){x=x.parts.get(0);yes=!yes;}
            if(x.kind==Expression.Kind.COMPARE){
                Set<Character> excluded=new HashSet<>();x.without(r.name,yes,excluded);
                if(!excluded.isEmpty())return true;
            }
            if(!yes&&x.kind==Expression.Kind.CALL&&x.text.equals("inlist")&&x.parts.size()>1
                &&x.parts.get(0).kind==Expression.Kind.NAME&&x.parts.get(0).text.equals(r.name)
                &&x.parts.subList(1,x.parts.size()).stream().allMatch(y->y.kind==Expression.Kind.MISSING))return true;
            // A finite exclusion such as score!=70 holds for every missing score.
            // A code range or a more complicated same-field rule can express a separate decision.
            if(x.kind!=Expression.Kind.COMPARE||namesCode(x,r.name)||!Boolean.TRUE.equals(e.at(r.name,'.',0)))return false;
        }
        String term=part(pos,s,e);if(term==null)return false;
        parts.add(new Part(term,false));return true;
    }
    /** Where x is missing, the answer to a & x > 5 is still known wherever a is 0. These parts must hold for the value to be unknown there.
     * An empty list means that it always is, and null that no short form says it, as for sum(x > 5). */
    private List<Part> matters(int pos,String s,Expression e,Expression.Risk r){
        List<Part> out=new ArrayList<>();int length=0;
        for(int deep=0;deep<20;deep++){
            if(e.kind==Expression.Kind.COMPARE&&e.from==r.from&&e.to==r.to)return length>60?null:out;
            int at=0,n=e.parts.size();while(at<n&&(e.parts.get(at).from>r.from||e.parts.get(at).to<r.to))at++;
            if(at==n)return null;
            Expression x=e.parts.get(at);boolean product=e.kind==Expression.Kind.PRODUCT;
            switch(e.kind){
                case NEGATE:case SUM:break;
                case QUOTIENT:if(at>0)return null;break;
                case NOT:if(!x.logical())return null;break;
                case PRODUCT:case AND:case OR:
                    if(!product&&!x.logical())return null;
                    for(int i=0;i<n;i++){
                        Expression y=e.parts.get(i);if(i==at||product&&(y.fixed()||y.kind==Expression.Kind.UNKNOWN&&y.number(check.guards.facts)))continue;
                        if(e.kind==Expression.Kind.OR&&y.mentions(r.name)){if(open(y,r.name))return null;continue;}
                        String t=part(pos,s,y);if(t==null)return null;
                        // price*(x > 5) is 0 in any case where price is 0.
                        out.add(new Part(product&&!y.logical()?t+"!=0":t,e.kind==Expression.Kind.OR));length+=t.length();
                    }
                    break;
                case COMPARE:{
                    Expression y=e.parts.get(1-at);
                    if(!x.logical()||!e.text.equals("==")&&!e.text.equals("!=")||!y.logical()&&!y.text.equals("0")&&!y.text.equals("1"))return null;
                    break;
                }
                case CALL:
                    if(e.text.equals("cond")&&n==3){
                        if(at==0){if(!x.logical())return null;break;}
                        Expression y=e.parts.get(0);if(at==2&&y.mentions(r.name)){if(open(y,r.name))return null;break;}
                        String t=part(pos,s,y);if(t==null)return null;
                        out.add(new Part(t,at==2));length+=t.length();
                    }else if(!e.spreads()&&!SHOWN.contains(e.text))return null;
                    break;
                default:return null;
            }
            e=x;
        }
        return null;
    }
    /** x > 5 | x > 9 is unknown where x is, but x > 5 | (x > 9 | a) is known where a is 1. */
    private static boolean open(Expression e,String v){
        if(e.kind==Expression.Kind.NOT||e.kind==Expression.Kind.OR)return true;
        if(e.kind==Expression.Kind.AND)for(Expression x:e.parts)if(x.mentions(v)&&open(x,v))return true;
        return false;
    }
    /** A part as the do-file has it. In brackets when the next & would split it. */
    private String part(int pos,String s,Expression e){
        String t=written(pos,s,e.from,e.to);if(t==null||Conditions.MOVING.matcher(t).find()||Conditions.RANDOM.matcher(t).find())return null;
        // A macro can hold a | b.
        return e.kind==Expression.Kind.OR||e.kind==Expression.Kind.UNKNOWN&&(t.startsWith("`")||t.startsWith("$"))?"("+t+")":t;
    }
    /** Two parts that look the same are the same in the do-file as well, where quoted texts are spelled out. */
    private boolean same(int pos,String s,Expression a,Expression b){
        String x=written(pos,s,a.from,a.to);
        return x!=null&&x.equals(written(pos,s,b.from,b.to))&&!Conditions.MOVING.matcher(x).find();
    }
    /** sum(x > 5) and total(a & x > 5) go on from the known rows, so an unknown x may count as 0 there. In 1 - (x > 5) it may not. */
    private static boolean adds(Expression e,Expression.Risk r){
        for(int deep=0;deep<20;deep++){
            if(e.kind==Expression.Kind.COMPARE&&e.from==r.from&&e.to==r.to)return true;
            Expression x=null;for(Expression y:e.parts)if(y.from<=r.from&&y.to>=r.to)x=y;
            if(x==null)return false;
            if(e.kind==Expression.Kind.COMPARE){if(!x.logical()||x!=e.parts.get(0)||!(e.text.equals("==")&&e.parts.get(1).text.equals("1")||e.text.equals("!=")&&e.parts.get(1).text.equals("0")))return false;}
            else if(e.kind!=Expression.Kind.AND&&e.kind!=Expression.Kind.OR&&e.kind!=Expression.Kind.PRODUCT)return false;
            e=x;
        }
        return false;
    }
    /** The same inside a running sum, as in sum(x > 5) > 0. */
    private static boolean summed(Expression e,Expression.Risk r){
        if(e.kind==Expression.Kind.CALL&&e.text.equals("sum")&&e.parts.size()==1)return adds(e.parts.get(0),r);
        for(Expression y:e.parts)if(y.from<=r.from&&y.to>=r.to)return summed(y,r);
        return false;
    }
    /** A second test may restrict the rows. It leaves the threshold itself intact. */
    private static boolean thresholdIn(Expression x,Expression.Risk r){
        if(x==null)return false;
        if(x.kind==Expression.Kind.COMPARE)return x.from==r.from&&x.to==r.to;
        if(x.kind==Expression.Kind.AND)for(Expression child:x.parts)if(thresholdIn(child,r))return true;
        return false;
    }
    private static final Pattern MISSING_IN_CALL=Pattern.compile("(?i)\\bmi(?:ssing)?\\s*\\(");
    /** Stata rejects missing() nested inside missing(), including its mi()
     * abbreviation. Compare a single numeric calculation with the lowest
     * missing code instead. Do not compare a comma-separated list with dot. */
    private static String numericGuard(String value,String guard){
        if(guard==null&&value!=null&&value.indexOf('(')>=0
           &&MISSING_IN_CALL.matcher(value).find()&&Checks.topComma(value)<0)return "("+value+")<.";
        return guard;
    }
    private static String unavailable(String name,String guard){
        guard=numericGuard(name,guard);
        return guard==null?"missing("+name+")":"!("+guard+")";
    }
    /** The test with its missing values taken care of. A condition leaves them out. A new value has to stay missing there:
     * x > 5 & !missing(x) would count an unknown x as 0. A new variable gets an "if". With replace the old value would stay,
     * and egen would leave rows out, so there cond() gives the missing value. Empty when no short form is right. */
    private String instead(int pos,String s,String cmd,boolean value,Expression given,Expression where,List<Expression> read,int stop,Expression.Risk r,String v,String guardText,boolean keepCode){
        reach=null;behind="";if(v==null)return "";
        String test=s.substring(r.from,r.to),known="!missing("+v+")";
        // Compute both forms before folding in an outer condition. A previous
        // replacement may have made a missing input look finite on some rows only.
        guardText=numericGuard(v,guardText);
        if(guardText!=null)known=guardText;
        String unknown=unavailable(v,guardText);
        if(test.indexOf('$')>=0||test.indexOf('~')>=0)test=written(pos,s,r.from,r.to);
        if(test==null)return "";
        // A condition leaves the unknown rows out, and sum(x > 5) counts what is known.
        String counts=r.chooses?"":test+" & "+known;
        if(!value)return r.chooses?around(pos,s,read,r,known):counts;
        if(given==null||r.from<given.open||r.to>given.shut)return "";
        // cond(x > 5, 5, x) gives x where the test is false, and that is the missing value itself.
        if(given.kind==Expression.Kind.CALL&&given.text.equals("cond")&&given.parts.size()==3&&given.parts.get(0).from==r.from&&given.parts.get(0).to==r.to&&given.parts.get(2).kind==Expression.Kind.NAME&&given.parts.get(2).text.equals(v))return test+" & "+known;
        if(!cmd.equals("generate")){
            boolean call=cmd.equals("egen")&&given.kind==Expression.Kind.CALL&&given.parts.size()==1;Expression x=call?given.parts.get(0):given;
            if(counting(cmd,given))return "";
            if(x.kind==Expression.Kind.COMPARE&&x.from==r.from&&x.to==r.to)return "cond("+unknown+", "+(keepCode?v:".")+", "+test+")";
            return !SHIFTED.matcher(v).find()&&(call?given.text.equals("total")&&adds(x,r):!cmd.equals("egen")&&summed(given,r))?counts:"";
        }
        List<Part> parts=matters(pos,s,given,r);boolean shifted=SHIFTED.matcher(v).find();
        // cond(x > 5, 1, 0, .): x > 5 always has an answer, so the fourth value never comes. The condition behind the value leaves the unknown rows missing.
        if(parts==null&&given.kind==Expression.Kind.CALL&&given.text.equals("cond")&&given.parts.size()==4&&given.parts.get(0).from==r.from&&given.parts.get(0).to==r.to)parts=new ArrayList<>();
        // sum(!(x > 5)): with & !missing(x) inside the brackets, the unknown ones would count.
        if(parts==null)return shifted||r.negated||r.inside&&!summed(given,r)?"":counts;
        // The first row of a group has no row before it. Only a line that names this row says what it should hold.
        if(shifted&&!ROWS.matcher(all(parts)).find())return "";
        boolean some=stop<s.length();if(some&&where==null)return "";
        if(parts.size()==1&&parts.get(0).not){known=parts.get(0).text+" | "+known;if(some)known="("+known+")";}
        else if(!parts.isEmpty())known="!("+all(parts)+unknown+")";
        if(!TAIL.matcher(s.substring(some?where.shut:given.shut).strip()).matches()||some&&!s.substring(given.shut,stop).isBlank())return "";
        String first=written(pos,s,given.open,given.shut),old=some?written(pos,s,where.open,where.shut):"",tail=written(pos,s,some?where.shut:given.shut,s.length());
        if(first==null||old==null||tail==null)return "";
        boolean falls=some&&where.open==where.from&&(where.kind==Expression.Kind.OR||loose(where));if(falls)old="("+old+")";
        int shut=past(pos,s,given.open,some?where.shut:given.shut);
        if(broken(pos+given.open,pos+shut)){
            // The underlined text stands on one line. What does not fit there goes into the message, unless a new value for the test alone is enough.
            if(given.kind==Expression.Kind.COMPARE&&given.from==r.from&&given.to==r.to&&!further(pos+r.from,pos+r.to))return "cond("+unknown+", ., "+test+")";
            behind=" To leave the result missing there, "+(!some?"add if "+known+" behind the value.":(falls?"put the condition after if in brackets and add & ":"add & ")+known+(falls?" behind it.":" to the condition after if."));
            return "";
        }
        reach=new int[]{given.open,shut};
        return first+" if "+(some?old+" & ":"")+known;
    }
    /** keep if cond(x > 2, 1, 0) == 1: only the whole part can leave out the rows in which x is missing. */
    private String around(int pos,String s,List<Expression> read,Expression.Risk r,String known){
        for(Expression x:read)if(x.from<=r.from&&x.to>=r.to){
            while(x.kind==Expression.Kind.AND||x.kind==Expression.Kind.OR){
                Expression in=null;for(Expression y:x.parts)if(y.from<=r.from&&y.to>=r.to)in=y;
                if(in==null)return "";
                x=in;
            }
            if(!Boolean.TRUE.equals(x.at(r.name,'.',0)))return "";
            int shut=past(pos,s,x.open,x.shut);String t=written(pos,s,x.open,x.shut);
            if(t==null||broken(pos+x.open,pos+shut))return "";
            reach=new int[]{x.open,shut};return t+" & "+known;
        }
        return "";
    }
    /** Quoted text is one character here, and so is ${x}. The end in the do-file is behind its last character. */
    private int past(int pos,String s,int from,int to){
        String t=doc.text;int end=to;
        for(int i=from;i<to;i++)if(s.charAt(i)=='~'){char real=t.charAt(pos+i);int shut=real=='"'||real=='`'?Conditions.close(doc,pos+i):real=='$'?t.indexOf('}',pos+i)+1:0;if(shut>0){end=Math.max(end,shut-pos);i=shut-pos-1;}}
        return end;
    }
    private String names(Set<String> variables){return check.guards.shown(variables.iterator().next());}
    /** The test goes on in the next line, so no suggestion can stand in its place. */
    private boolean further(int from,int to){int line=doc.text.indexOf('\n',Math.min(from,doc.text.length()));return line>=0&&line<to;}
    private static String behindIt(String more){return " The test goes on in the next line. Add "+more+" at its end.";}
    /** This part goes on in the next line, or has a comment in it that must not get lost. */
    private boolean broken(int from,int to){
        // Only this part. A search for a comment would go on to the end of a long do-file.
        String t=doc.text.substring(Math.min(from,doc.text.length()),Math.min(Math.max(from,to+1),doc.text.length()));int line=t.indexOf('\n'),note=t.indexOf("/*");
        return line>=0&&line<to-from||note>=0&&note<to-from;
    }
    /** What the last suggestion replaces, when that is more than the test: the value and the condition behind it. */
    private int[] reach;
    /** The advice for a command on several lines, where no suggestion fits the underlined text. */
    private String behind="";
    /** egen n = count(x > 5) counts every row, because a test is never missing. Stata also refuses missing() inside it. */
    private static boolean counting(String cmd,Expression given){return cmd.equals("egen")&&given!=null&&given.kind==Expression.Kind.CALL&&given.text.equals("count")&&given.parts.size()==1&&given.parts.get(0).logical();}
    /** `cond' can hold a | b. */
    private boolean loose(Expression e){
        if(e.kind==Expression.Kind.AND){for(Expression x:e.parts)if(x.open==x.from&&loose(x))return true;return false;}
        return e.kind==Expression.Kind.UNKNOWN&&(e.text.startsWith("`")||e.text.startsWith("$"))&&!check.guards.single(e.text);
    }
    /** What must be known for the test: x, or all of ln(x), which is missing where x is 0 as well. Null when it is too long to repeat,
     * or when a macro in it moves on with each use. */
    private String needed(int pos,String s,Expression.Risk r){
        if(r.side==null||r.side.only(r.name,check.guards.facts))return r.name;
        String all=written(pos,s,r.side.from,r.side.to);
        return all==null||all.length()>80||Conditions.MOVING.matcher(all).find()||Conditions.RANDOM.matcher(all).find()?null:all;
    }
    /** The last suggestion holds quoted text. It belongs to its own line, so the finding must not be kept for a line that differs only there. */
    boolean quoted;
    /** A part of the statement as the do-file has it, with single spaces outside quoted text. Null when a text has no end. */
    private String written(int pos,String s,int from,int to){
        StringBuilder out=new StringBuilder(to-from+16);String t=doc.text;
        for(int i=from;i<to;i++){
            char c=s.charAt(i),real=t.charAt(pos+i);
            if(c=='~'&&(real=='"'||real=='`')){
                quoted=true;int end=Conditions.close(doc,pos+i);if(end<0)return null;
                out.append(t,pos+i,end);i=end-pos-1;
            }else if(c=='~'&&real=='$'){
                // ${x`=`i'+1'} has no name that can be read.
                int end=t.indexOf('}',pos+i)+1;out.append(t,pos+i,end);i=end-pos-1;
            }else if(c=='_'&&real!=c)out.append(real);
            else if(!Character.isWhitespace(c))out.append(c);
            else if(out.length()>0&&out.charAt(out.length()-1)!=' ')out.append(' ');
        }
        return out.toString().strip();
    }
    /** The name stands right before the sign, and a number follows: x > 5, and also y - x > 5. Of `v'_x > 5 the pattern sees _x. */
    private static boolean direct(Pattern risk,String s,Expression.Risk r){
        for(Matcher m=risk.matcher(s).region(r.from,r.to).useTransparentBounds(true);m.find();){
            int at=m.start(1);
            if(m.group(1).equals(r.name)||at>0&&(s.charAt(at-1)=='\''||s.charAt(at-1)=='}')&&r.name.endsWith(m.group(1)))return true;
        }
        return false;
    }
    /** Nothing but a macro stands before the sign, or missing(`v'_x) or an upper limit stands beside the test. ${v}_x is $_v__x in the text. */
    private boolean ends(int pos,String s,Expression.Risk r){
        String t=r.side==null?null:written(pos,s,r.side.from,r.side.to);if(t==null)return true;
        String last=t.substring(1+Math.max(t.lastIndexOf('\''),t.lastIndexOf('}')));Set<String> ruled=ruled(s);
        return !Rx.matches(last,"[A-Za-z_]\\w*")||ruled.contains(last)||r.name.indexOf('$')>=0&&ruled.contains(r.name.substring(r.name.lastIndexOf('$')+1));
    }
    /** id+wage > 5 with a scalar wage: 1.1.0 warns here, because wage stands right before the sign. The reason is id, but the warning was there. */
    private static boolean shown(Pattern risk,String s,Expression.Risk r,Guards g){
        if(r.side==null||r.side.kind==Expression.Kind.NAME||s.indexOf('|')>=0)return false;
        for(Matcher m=risk.matcher(s).region(r.from,Math.min(s.length(),r.to));m.find();)if(!m.group(1).equals(r.name)&&g.stored(m.group(1))&&!ruled(s).contains(m.group(1)))return true;
        return false;
    }
    /** The plainest form: the name right before the sign, a number after it, no "or" in the line, and no word about missing values.
     * Nothing but a proof silences it. Anything else speaks only when no line of the file points the other way. */
    private static boolean plainly(Pattern risk,String s,Expression.Risk r){return s.indexOf('|')<0&&direct(risk,s,r)&&!ruled(s).contains(r.name);}
    private static final Pattern BAR_LAYER=rx("^\\s*(?:sc|scatter|line)\\s+");
    /** Only local scatter/line overlays. A single |, a final || if or a mixed
     * form stays on its usual path. For axis checks, inserting one opening
     * parenthesis shifts every comparison by one. Each separator keeps its width. */
    private static String barLayers(String cmd,String s){
        if(s.indexOf("||")<0||!DRAWS.matcher(cmd).matches()||s.replace("||","").indexOf('|')>=0)return null;
        Matcher front=FRONT.matcher(s);if(!front.lookingAt())return null;
        String body=s.substring(front.end());
        for(String layer:Rx.split(body,"\\|\\|",-1))if(!BAR_LAYER.matcher(layer).find())return null;
        return s.substring(0,front.end())+"("+body.replace("||",")(")+")";
    }
    /** In "scatter y x || lfit y x || if x>5" the bars separate plots.
     * Apply the same scale check as for (scatter y x) (lfit y x) if x>5. */
    private static boolean plotQualifier(Pattern risk,String cmd,String s,Expression.Risk r){
        if(!DRAWS.matcher(cmd).matches())return false;
        int split=s.lastIndexOf("||",r.from-2);
        return split>=0&&s.substring(split+2,r.from).strip().equalsIgnoreCase("if")
                &&s.replace("||","").indexOf('|')<0&&direct(risk,s,r)&&!ruled(s).contains(r.name);
    }
    /** A row may qualify through an independent override even when its
     * measured pair is incomplete. Guard only the comparison inside total(). */
    private boolean groupedThreshold(int pos,String s,Guards.Note note,Expression given,List<Expression> read,Set<String> special){
        if(given==null||given.kind!=Expression.Kind.CALL||!given.text.equals("total")||given.parts.size()!=1
            ||read.isEmpty()||read.get(read.size()-1)!=given)return false;
        Threshold t=Threshold.grouped(given.parts.get(0));
        if(t==null)return false;
        String n=t.high.text,limit=t.low.text;
        Guards.Assignment a=note.assign();
        if(a==null||a.ranged()||a.target.equals(n)||a.target.equals(limit)||t.other.mentions(a.target))return false;
        int end=given.shut;
        if(a.some()){
            if(a.where()==null||read.size()!=2)return false;
            Expression where=read.get(0);
            if(where.open<end||!s.substring(end,where.open).strip().equalsIgnoreCase("if"))return false;
            end=where.shut;
        }else if(read.size()!=1)return false;
        if(!TAIL.matcher(s.substring(end).strip()).matches())return false;
        if(special.contains(n)||special.contains(limit)||check.guards.named(n)||check.guards.named(limit)
            ||check.absentFromData(n)||check.absentFromData(limit)||check.prefixed(pos,n)
            ||check.unknown(t.groupedKey())!=Range.NEVER)return false;
        int from=pos+t.test.from,to=pos+t.test.to;
        if(storage(from,to,false,List.of(n,limit)))return true;
        String test=s.substring(t.test.from,t.test.to);
        String detail="A missing "+n+" exceeds any finite "+limit+". If only measured pairs should count in this comparison, "
            +"check both values inside total(). The other branch can still qualify on its own.";
        String fix="("+test+" & !missing("+n+", "+limit+"))";
        check.warn(from,to,"MISS","A missing value can pass this test",detail,broken(from,to)?"":fix);
        return true;
    }
    /** In (p > k | override == 1) & active == 1, an inactive row is already
     * zero. A qualifier must retain it even when p is missing. */
    private String decided(int pos,String s,Expression value,Expression other){
        if(broken(pos+value.open,pos+value.shut))return null;
        String alt=part(pos,s,other);
        if(alt==null||value.kind!=Expression.Kind.AND)return alt;
        List<String> terms=new ArrayList<>();
        for(Expression p:value.parts)if(p.kind!=Expression.Kind.OR){
            String term=part(pos,s,p);if(term==null)return null;
            terms.add(term);
        }
        return "!("+String.join(" & ",terms)+") | "+alt;
    }
    /** Changing the whole flag to missing would also change valid zeros.
     * Keep other branches and the rows of a grouped total intact. */
    private boolean threshold(int pos,String s,String cmd,Guards.Note note,Expression given,List<Expression> read,Set<String> special){
        // A separate risk in an if qualifier still needs its usual check.
        if(cmd.equals("egen")&&groupedThreshold(pos,s,note,given,read,special))return read.size()==1;
        boolean total=cmd.equals("egen"),collapse=cmd.equals("collapse");
        boolean paired=cmd.equals("generate")&&given!=null&&given.kind==Expression.Kind.COMPARE
            &&read.size()==2&&note.tests().size()==1;
        if(!paired&&read.size()!=1||!total&&!collapse&&!cmd.equals("generate"))return false;
        Expression value=collapse?read.get(0):given;
        if(value==null||!TAIL.matcher(s.substring(paired?note.tests().get(0).shut:value.shut).strip()).matches())return false;
        if(total){
            if(value.kind!=Expression.Kind.CALL||!value.text.equals("total")||value.parts.size()!=1)return false;
            value=value.parts.get(0);
        }
        Threshold t=Threshold.read(value);
        Threshold.Selector selected=null;
        boolean inline=t==null&&(value.kind==Expression.Kind.AND||value.kind==Expression.Kind.OR)&&cmd.equals("generate");
        if(inline){
            Threshold.Inline flag=new Threshold.Inline();
            t=flag.read(value,note);
            selected=flag.selected;
        }
        if(t==null||total&&t.other!=null||collapse&&(t.other==null||!GROUP_OPTION.matcher(s).region(value.shut,s.length()).find()))return false;
        String n=t.high.text,limit=t.low.text;
        if(!collapse){
            Guards.Assignment a=note.assign();
            if(a==null||a.target.equals(n)||a.target.equals(limit))return false;
            // Guarding the limit alone does not exclude a missing high side.
            if(paired){
                if(a.ranged()||t.other!=null||!SelectionChecks.singleGuard(a.where(),limit)){
                    selected=t.selected(a);
                    if(selected==null)return false;
                }
            }else if(a.some()){
                if(total||!a.ranged())return false;
                selected=t.selected(a);
                if(selected==null)return false;
            }
        }
        if(special.contains(n)||check.guards.named(n)||check.absentFromData(n)||check.prefixed(pos,n))return false;
        if(t.other==null&&(special.contains(limit)||check.guards.named(limit)||check.absentFromData(limit)))return false;
        if(check.unknown(t.key(selected))!=Range.NEVER)return false;
        int from=pos+t.test.from,to=pos+t.test.to;
        if(storage(from,to,false,t.other==null?List.of(n,limit):List.of(n)))return true;
        String test=s.substring(t.test.from,t.test.to),detail,fix="";
        if(t.other==null){
            detail="For numeric data, a missing "+n+" exceeds any finite "+limit+". "+
                (!total&&t.test.text.endsWith("=")?"Missing codes are ordered. Equal codes also pass. ":"Different missing codes are ordered too. ");
            if(total){
                detail+="If only measured pairs should count, check both values inside total().";
                fix=test+" & !missing("+n+", "+limit+")";
            }else if(inline){
                detail+="If only measured pairs should qualify, guard just this comparison with !missing("+n+", "+limit+").";
            }else detail+="Decide whether to exclude missing values of "+n+" or leave the flag missing. For measured pairs check !missing("+n+", "+limit+").";
        }else{
            detail=collapse?"A missing "+n+" can keep a group in the result. "+
                "If only measured values should qualify here, guard this branch. The other branch can still qualify on its own.":
                "A missing "+n+" passes this comparison. "+GuardAdvice.branchPolicy(n,decided(pos,s,value,t.other));
            fix="("+test+" & !missing("+n+"))";
        }
        check.warn(from,to,"MISS","A missing value can pass this test",detail,broken(from,to)?"":fix);
        return true;
    }
    /** With an "if" in the line, gen old`y' = age > 60 if year == `y' is as plain as any other line. */
    private static final Pattern ASKS=Pattern.compile("(?i)(?:\\b(?:if|while|assert)|^as(?:s(?:er?)?)?)\\s");
    private static final Pattern OPERAND=Pattern.compile(V);
    /** One strict calculation. Calls with fallbacks and division by a variable
     * need different proofs. */
    private static boolean arithmetic(Expression e){
        switch(e.kind){
            case NAME:return OPERAND.matcher(e.text).matches()&&!e.text.equals("_n")&&!e.text.equals("_N");
            case NUMBER:return true;
            case NEGATE:case SUM:case PRODUCT:break;
            case QUOTIENT:if(!e.parts.get(1).fixed()||e.parts.get(1).value()==0)return false;break;
            default:return false;
        }
        for(Expression p:e.parts)if(!arithmetic(p))return false;
        return true;
    }
    static boolean thresholdOf(Expression e,String name){
        if(e.kind==Expression.Kind.AND)for(Expression p:e.parts)if(thresholdOf(p,name))return true;
        if(e.kind!=Expression.Kind.COMPARE)return false;
        Expression l=e.parts.get(0),r=e.parts.get(1);
        return e.text.startsWith(">")&&r.fixed()&&l.strict().contains(name)
            ||e.text.startsWith("<")&&l.fixed()&&r.strict().contains(name);
    }
    /** The input that might erase a previous value, or the target itself
     * when arithmetic could erase a recorded code. */
    static String overwriteInput(String target,Expression e,Expression where){
        if(e==null||where==null||!e.spreads()||!arithmetic(e))return null;
        Set<String> used=e.strict();
        if(used.size()==1){
            String input=used.iterator().next();
            if(target.equals(input))return thresholdOf(where,input)?input:null;
            if(where.kind==Expression.Kind.NOT){
                Expression inner=where.parts.get(0);
                if(inner.kind==Expression.Kind.AND&&thresholdOf(inner,input))return input;
            }
        }
        if(e.kind==Expression.Kind.PRODUCT&&used.size()==2&&used.contains(target)){
            for(String input:used)if(!input.equals(target)&&(thresholdOf(where,target)||thresholdOf(where,input)))return input;
        }
        return null;
    }
    /** A comparison guard can hide measured inputs lost to narrow storage.
     * Keep that advice ahead of local edits, including replacement guards. */
    private boolean storage(int from,int to,boolean overwrites,Collection<String> inputs){
        for(String variable:inputs){
            StorageLoss loss=StorageLoss.beforeGuard(check,variable);
            if(loss==null)continue;
            quoted=true;
            check.warn(from,to,overwrites?"OVERWRITE":"MISS",loss.title,loss.detail,"");
            return true;
        }
        return false;
    }
    /** All required arithmetic inputs matter, even if the selection tests
     * only one of them. Keep an independent alternative intact. */
    private boolean combined(int pos,String s,String target,Expression given,Expression where,int stop,Set<String> special){
        Set<String> inputs=SelectionChecks.operands(target,given,where);
        if(inputs.isEmpty()||special.contains(target)||check.absentFromData(target))return false;
        Set<String> required=SelectionChecks.required(where,inputs);
        for(String x:required)if(special.contains(x)||check.absentFromData(x)||check.guards.named(x))return false;
        List<String> open=new ArrayList<>();
        boolean possible=true;
        for(String x:inputs){
            if(x.equals(target))continue;
            String key="overwrite "+target+" "+x;
            if(check.unknown(key)==Range.NEVER){open.add(x);possible=false;}
            else if(Table.CODES>=2&&s.indexOf('.')>=0&&check.origin.raw(x)){
                Set<Character> excluded=new HashSet<>();
                where.without(x,true,excluded);
                if(excluded.size()==1&&excluded.contains('.')&&check.unknown("#"+key)==Range.NEVER)open.add(x);
            }
        }
        boolean division=s.substring(given.open,given.shut).contains("/");
        List<String> zero=new ArrayList<>();
        if(open.isEmpty()){
            if(!division)return false;
            for(String x:inputs)if(check.unknown("overwrite "+target+" zero "+x)==Range.NEVER)zero.add(x);
            if(zero.isEmpty())return false;
        }
        int from=pos+where.open,to=pos+where.shut;
        if(storage(from,to,true,required))return true;
        if(!zero.isEmpty()){
            check.note(from,to,"OVERWRITE","Check divisors before replacing "+target,
                "Division by zero can replace a recorded "+target+" with missing. An observed divisor can still be zero."+
                " If the existing value should survive, check that "+String.join(", ",zero)+" cannot be zero on any row being updated.","");
            return true;
        }
        boolean alternative=s.indexOf('|')>=0;
        String names=String.join(", ",alternative?inputs:required),guard="!missing("+names+")",fix="";
        if(!division&&!alternative&&where.to-where.from<=512&&from>=0&&to<=doc.text.length()&&!broken(from,to)
            &&given.shut<=stop&&s.substring(given.shut,stop).isBlank()&&TAIL.matcher(s.substring(where.shut).strip()).matches()
            &&doc.text.regionMatches(from,s,where.open,where.shut-where.open)&&names.length()<=120)
            fix=doc.text.substring(from,to)+" & "+guard;
        String limits="";
        if(alternative&&required.size()>inputs.size()){
            Set<String> extra=new LinkedHashSet<>(required);
            extra.removeAll(inputs);
            limits=" Check "+String.join(", ",extra)+" only where needed on the comparison branch. Preserve independent alternatives.";
        }
        String detail="Missing inputs can erase a recorded value of "+target+". Check "+String.join(", ",open)+" before replacing "+target+
            ". Numeric missing values exceed finite values, so a comparison alone may admit them."+
            " If the update requires measured values, also require "+guard+" for the whole update."+limits+
            (division?" Check that each divisor is nonzero as well.":"");
        if(possible)check.note(from,to,"OVERWRITE","Excluding . alone can admit .a through .z",
            "If extended missing codes are present, excluding . alone may let this replacement run. "+detail,fix);
        else check.warn(from,to,"OVERWRITE","Check all inputs before replacing "+target,detail,fix);
        return true;
    }
    /** A long numeric formula can exceed the ordinary expression budget.
     * Keep the row history and guard checks, but offer no executable edit. */
    private String longRisk(int pos,Guards.Assignment a,Set<String> special){
        if(a.value.length()<=4000||a.ranged()||a.where()==null||!a.where().smallGuard()
            ||!a.sign.equals("=")||a.result()!=null||a.where().asks(a.target,true,check.guards.own))return "";
        Matcher q=QUAL.matcher(a.value);
        if(!q.find())return "";
        Expression formula=Expression.longArithmetic(a.value,q.start());
        if(formula==null)return "";
        return inputRisk(pos+a.from,a.target,formula,a.where(),special,null,true);
    }
    /** Bind only direct numeric locals. Keep the raw qualifiers for
     * guard checks, and retain the source spans on the calculation. */
    private String updateInputs(int pos,String target,Expression value,Expression where,Set<String> special,boolean context){
        Checks.Parsed p=check.items().get(check.at()).syntax();
        if(!p.macro)return inputRisk(pos,target,value,where,special,null,false);
        if(value==null||special.contains(target))return "";
        int indexed=check.unknown("indexed loss "+target);
        if(indexed==Values.INPUT_SAFE)return "";
        if(where==null&&indexed==Values.INPUT_LOSS){
            quoted=true;
            check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check the indexed value before replacing "+target,
                "A missing operand makes this calculation missing and can erase a prior value of "+target+"."+
                CommandChecks.initializedAdvice(check,target)+" To retain prior values, check the indexed value and require a defined result.","");
            return "";
        }
        int prior=check.unknown("recorded target "+target);
        if(prior==Values.INPUT_SAFE||SelectionChecks.excludedZero(check,value,where))return "";
        Expression gate=SelectionChecks.localCondition(check,where);
        List<Expression> locals=SelectionChecks.localLeaves(p,value);
        if(!locals.isEmpty()){
            Expression rhs=SelectionChecks.localArithmetic(check,value);
            Set<String> zero=new LinkedHashSet<>();
            if(SelectionChecks.division(value))
                for(String name:SelectionChecks.localDivisors(check,value,where))
                    if(CommandChecks.localZero(check,name))zero.add(name);
            if(rhs==value||!zero.isEmpty())return localRisk(pos,target,value,gate,special,locals,zero);
            value=rhs;
        }
        if(gate==where&&gate!=null){
            Set<String> fields=SelectionChecks.localGroups(check,target,value,gate);
            if(!fields.isEmpty())return cutoffRisk(pos,target,value,gate,fields,special);
        }
        if(context&&locals.isEmpty()&&gate==where)return "";
        // A newly initialized zero may be a placeholder. Only advise on
        // a definite operand loss, without assuming which result is wanted.
        if(prior==Values.INPUT_LOSS&&(gate==null||CommandChecks.initialZero(check,target))){
            String loss=CommandChecks.operandLoss(check,target,value,gate);
            if(!loss.isEmpty()){
                quoted=true;
                check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check the inputs before replacing "+target,loss,"");
                return gate==null?"":" Guarding the comparison alone does not ensure a defined result.";
            }
        }
        if(context&&SelectionChecks.measuredGroup(gate)==null)return "";
        return inputRisk(pos,target,value,gate,special,null,false);
    }
    /** A local cutoff may be outside our numeric grammar. The overwrite
     * still needs independent evidence on the target and each input. */
    private String cutoffRisk(int pos,String target,Expression value,Expression where,
                              Set<String> fields,Set<String> special){
        if(check.vague(target))return "";
        quoted=true;
        Checks.Parsed p=check.items().get(check.at()).syntax();
        Guards.Assignment write=p.note.assign();
        // The assignment parser's condition is relative to its own text.
        if(write==null||write.ranged()||write.where()==null||CommandChecks.plainTarget(write,write.where(),0))return "";
        boolean alternative=p.body.indexOf('|')>=0;
        Set<String> held=where.holds(true,check.guards.own);
        List<String> open=new ArrayList<>();
        for(String field:fields){
            if(special.contains(field)||check.guards.named(field)||check.vague(field)
                ||held.contains(field)||where.asks(field,true,check.guards.own))continue;
            int observed=check.unknown("input loss "+target+" "+field);
            if(observed==Values.INPUT_SAFE)continue;
            String key="overwrite "+target+" "+field;
            // An exact selected-row loss remains valid after the source
            // identifier is dropped. Fallbacks need declaration evidence.
            if(observed==Values.INPUT_LOSS)open.add(field);
            else if(check.unknown(key)==Range.NEVER||check.unknown("#"+key)==Range.NEVER){
                if(CommandChecks.localDeclared(check,target,field))open.add(field);
            }else if(CommandChecks.uncertainGap(check,target,field)
                &&!SelectionChecks.screens(check,field,where,target))open.add(field);
        }
        if(open.isEmpty())return "";
        String names=String.join(", ",open);
        String action=alternative?"Check each alternative. If the full condition admits":"Check the local cutoff. If its expansion selects";
        check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check "+names+" before replacing "+target,
            action+" a row with a missing value in "+String.join(" or ",open)+
            ", the update can erase a prior value of "+target+". To retain prior values, require !missing("+names+") for the whole update.","");
        return jointInput(where,open,names);
    }
    /** Keep advice conditional when a local's numeric value is unknown. */
    private String localRisk(int pos,String target,Expression value,Expression where,Set<String> special,
                             List<Expression> locals,Set<String> zero){
        if(check.vague(target))return "";
        Guards.Assignment write=check.items().get(check.at()).syntax().note.assign();
        if(write==null||write.ranged()||where==null&&write.some())return "";
        Set<String> fields=SelectionChecks.groupFields(target,value.strict(),where);
        Set<String> missing=new LinkedHashSet<>();
        for(Expression local:locals){
            String name=SelectionChecks.localName(local);
            if(SelectionChecks.localGuard(where,local.text)){
                // A required literal dot excludes the entire update, even
                // when another operand is an unguarded zero divisor.
                if(CommandChecks.localDot(check,name))return "";
                continue;
            }
            if(fields.isEmpty()?CommandChecks.missingLocalInput(check,target,value,where,local):
                CommandChecks.localMissing(check,name))missing.add(local.text);
        }
        boolean declared=false;
        List<String> open=new ArrayList<>();
        Set<String> measured=where==null?Set.of():where.holds(true,check.guards.own);
        for(String field:fields){
            if(special.contains(field)||check.guards.named(field)||check.vague(field))continue;
            if(!CommandChecks.localDeclared(check,target,field))continue;
            declared=true;
            if(measured.contains(field)||where.asks(field,true,check.guards.own)
                ||check.unknown("input loss "+target+" "+field)==Values.INPUT_SAFE
                ||check.unknown(field)==Range.NEVER&&check.unknown("#"+field)==Range.NEVER)continue;
            String key="overwrite "+target+" "+field;
            if(missing.isEmpty()&&check.unknown(key)!=Range.NEVER&&check.unknown("#"+key)!=Range.NEVER)continue;
            if(!Boolean.FALSE.equals(SelectionChecks.selectedGap(check,field,where,target,false)))open.add(field);
        }
        if(declared||fields.isEmpty())open.addAll(missing);
        if(!zero.isEmpty()&&(declared||CommandChecks.localDeclared(check,target,target))
            &&(where==null||!where.asks(target,true,check.guards.own))){
            String names=String.join(" or ",zero);
            check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check the divisor before replacing "+target,
                "If local "+names+" is zero, the result is missing and can erase a prior value of "+target+"."+
                CommandChecks.initializedAdvice(check,target)+" To retain prior values, require a measured, nonzero divisor"+
                (open.isEmpty()?".":" and !missing("+String.join(", ",open)+")."),"");
            return " Guarding the comparison alone does not exclude a zero divisor.";
        }
        if(open.isEmpty())return "";
        String token=locals.size()==1?locals.get(0).text:"each local";
        return localNotice(pos,target,value,where,token,open);
    }
    private String localNotice(int pos,String target,Expression value,Expression where,String token,List<String> open){
        String inputs=String.join(", ",open);
        check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check the inputs before replacing "+target,
            "Check the expansion of "+token+" first. If "+(token.equals("each local")?"these are numeric operands":"it is a numeric operand")+
            ", a missing value in "+String.join(" or ",open)+" can erase a prior value of "+target+"."+
            CommandChecks.initializedAdvice(check,target)+" To retain prior values, require !missing("+inputs+") on the selected rows.","");
        return where==null?"":jointInput(where,open,inputs);
    }
    private static String jointInput(Expression where,List<String> open,String names){
        String advice=" Guarding the comparison alone does not check "+String.join(" or ",open)+".";
        if(where.kind==Expression.Kind.COMPARE&&names.length()<96){
            Expression field=where.parts.get(0),other=where.parts.get(1);
            if(field.kind!=Expression.Kind.NAME){field=other;other=where.parts.get(0);}
            if(field.kind==Expression.Kind.NAME&&other.kind==Expression.Kind.NUMBER&&!open.contains(field.text))
                return advice+" If the comparison and calculation both need measured inputs, use !missing("+field.text+", "+names+").";
        }
        return advice;
    }
    /** The comparison and the calculation use different measurements.
     * Keep this warning after a comparison-only edit. */
    private String inputRisk(int pos,String target,Expression value,Expression where,Set<String> special,String guarded,boolean limited){
        if(special.contains(target))return "";
        Set<String> fields=SelectionChecks.groupInputs(target,value,where);
        List<String> zero=List.of();
        if(guarded==null&&!limited&&value!=null&&value.smallGuard()&&SelectionChecks.division(value)){
            zero=new ArrayList<>();
            for(String divisor:SelectionChecks.zeroDivisors(value,where))
                if(!special.contains(divisor)&&check.unknown("zero divisor "+target+" "+divisor)==Values.INPUT_LOSS)
                    zero.add(divisor);
        }
        if(fields.isEmpty()&&zero.isEmpty()||check.vague(target))return "";
        Set<String> measured=where.holds(true,check.guards.own);
        List<String> open=new ArrayList<>();
        boolean coded=false,confirmed=false;
        for(String input:fields){
            if(input.equals(guarded)||special.contains(input)||check.guards.named(input)||measured.contains(input)
                ||where.asks(input,true,check.guards.own))continue;
            boolean reason=false;
            if(guarded!=null||limited){
                if(check.unknown(input)==Range.NEVER&&check.unknown("#"+input)==Range.NEVER)continue;
            }else{
                String code="overwrite "+target+" code "+input;
                reason=check.unknown(code)==Range.NEVER||check.unknown("#"+code)==Range.NEVER;
                String key="overwrite "+target+" "+input;
                if(check.items().get(check.at()).syntax().macro){
                    int observed=check.unknown("input loss "+target+" "+input);
                    if(observed==Values.INPUT_SAFE)continue;
                    if(observed!=Values.INPUT_LOSS&&!reason&&check.unknown(key)!=Range.NEVER&&check.unknown("#"+key)!=Range.NEVER)continue;
                }else if(!reason&&check.unknown(key)!=Range.NEVER&&check.unknown("#"+key)!=Range.NEVER)continue;
            }
            if(check.vague(input))continue;
            quoted=true; // The two declarations must still be in the current data block.
            if(!CommandChecks.declared(check,target,input)){
                // An earlier opaque local need not invalidate a newer numeric
                // binding. Require the overwrite evidence above and recheck
                // both declarations before giving conditional advice.
                if(limited||guarded!=null||reason||!zero.isEmpty())continue;
                Checks.Parsed p=check.items().get(check.at()).syntax();
                Guards.Assignment write=p.macro?p.note.assign():null;
                if(write==null||!target.equals(write.target))continue;
                // A resolved local cutoff still has its own declaration
                // history. Recheck the exposed inputs on the original gate.
                Set<String> cutoff=SelectionChecks.localGroups(check,target,value,write.where());
                if(cutoff.contains(input))return cutoffRisk(pos,target,value,where,cutoff,special);
                if(fields.size()!=1)continue;
                Expression local=SelectionChecks.localTerm(p,write.result());
                if(local==null||CommandChecks.numericLocal(check,local.text.substring(1,local.text.length()-1))==null)continue;
                return localRisk(pos,target,value,where,special,List.of(local),Set.of());
            }
            Boolean selected=SelectionChecks.selectedGap(check,input,where,target,limited);
            if(Boolean.FALSE.equals(selected))continue;
            confirmed|=Boolean.TRUE.equals(selected);
            coded|=reason;
            open.add(input);
        }
        if(!zero.isEmpty()){
            quoted=true;
            String divisors=String.join(" or ",zero);
            String cause="A zero in "+divisors+(open.isEmpty()?"":" or a missing value in "+String.join(" or ",open));
            String need="measured, nonzero values of "+String.join(", ",zero)+(open.isEmpty()?"":" and !missing("+String.join(", ",open)+")");
            String flag=value.kind==Expression.Kind.QUOTIENT&&value.parts.get(1).kind==Expression.Kind.NAME
                &&open.isEmpty()?SelectionChecks.retainedFlag(check,target):"";
            String detail=flag.isEmpty()?cause+" can overwrite a value or an extended missing code in "+target+
                " with plain dot. If the prior value should survive, require "+need+
                " on the selected rows. A missing-value check alone permits zero."
                :cause+" can overwrite "+target+" with missing. To preserve prior values, require "+need+"."+flag;
            check.warn(pos+value.open,pos+value.shut,"OVERWRITE","Check divisors before replacing "+target,detail,"");
            return " Guarding the comparison alone does not exclude zero in "+divisors+".";
        }
        if(open.isEmpty())return "";
        String names=String.join(", ",open),input=String.join(" or ",open);
        if(guarded!=null)return " Guarding the comparison alone can still erase "+target+" when "+input+" is missing.";
        String detail="A missing "+input+" on a selected row can erase a recorded value of "+target+
            ". If that value should survive, require !missing("+names+") for the update. Decide separately which rows should qualify.";
        if(coded)detail="A missing "+input+" can overwrite an extended missing code in "+target+
            (value.kind==Expression.Kind.NAME?"":" with plain dot")+
            ". To preserve that code or a recorded value, require !missing("+names+") for the update.";
        if(SelectionChecks.division(value))detail+=" Also check that each divisor is nonzero.";
        if(limited&&!confirmed)check.note(pos+value.open,pos+value.shut,"OVERWRITE","Check inputs before replacing "+target,
            "This long formula exceeds the general expression limit. "+detail,"");
        else check.warn(pos+value.open,pos+value.shut,"OVERWRITE","Check "+names+" before replacing "+target,detail,"");
        return check.items().get(check.at()).syntax().macro?jointInput(where,open,names):
            " Guarding the comparison alone does not check "+input+".";
    }
    /** Put the guard outside the entire qualifier, including any negation. */
    private boolean overwrite(int pos,String s,String target,Expression given,Expression where,int stop,Set<String> special){
        if(combined(pos,s,target,given,where,stop,special))return true;
        String input=overwriteInput(target,given,where);
        if(input==null||special.contains(target)||special.contains(input)||check.absentFromData(input)||check.absentFromData(target)
            ||where.asks(input,true,check.guards.facts)||where.asks(target,true,check.guards.facts))return false;
        boolean self=target.equals(input),both=!self&&given.strict().contains(target);
        boolean reason=(self||both)&&check.unknown("reason "+target)==Range.NEVER;
        boolean finite=!self&&!check.guards.tied(target,input)&&check.unknown("overwrite "+target+" "+input)==Range.NEVER;
        boolean inquired=!reason&&!finite&&(self||both)&&check.unknown("inquired "+target)==Range.NEVER;
        if(!reason&&!finite&&!inquired)return false;
        boolean protectTarget=both&&!where.holds(true,check.guards.facts).contains(target);
        String names=protectTarget?target+", "+input:input;
        String loss=inquired?"An earlier check names a missing code in "+target+". If that code is present, arithmetic can turn it into plain missing."
            :!finite?"Arithmetic can change a recorded missing code in "+target+" to plain missing."
            :"A missing value of "+input+" can erase an existing value of "+target+"."+(protectTarget?" Arithmetic can also change a missing code to plain missing.":"");
        int from=pos+where.open,to=pos+where.shut;
        if(storage(from,to,true,given.strict()))return true;
        String guard="!missing("+names+")",fix="";
        if(from>=0&&to<=doc.text.length()&&!broken(from,to)&&given.shut<=stop
            &&s.substring(given.shut,stop).isBlank()&&TAIL.matcher(s.substring(where.shut).strip()).matches())
            fix=doc.text.substring(from,to)+" & "+guard;
        check.warn(from,to,"OVERWRITE","Missing inputs can overwrite existing values",
            loss+" Check "+names+" before replacing "+target+"."+(fix.isEmpty()?" Add & "+guard+" after the whole condition.":""),fix);
        return true;
    }
    /** A test of the computed value needs a guard on that value. A missing
     * input check alone cannot establish a valid square root or quotient. */
    private void calculation(int pos,String s,Expression given,Expression where,List<Expression> read,
                             int stop,List<Expression.Risk> found){
        Expression high=SelectionChecks.upperOperand(given);
        if(high!=null&&high.kind==Expression.Kind.NAME&&s.length()<=1024
            &&check.unknown("unresolved comparison "+high.text)==Values.INPUT_LOSS){
            check.warn(pos+high.from,pos+high.to,"MISS","Resolve "+high.text+" before checking missing values",
                "Spell out the intended field in this comparison and any missing-value guard. "+
                "If you mean the new ratio, compare it only where it is defined.","");
            found.removeIf(r->r.name.equals(high.text));
            return;
        }
        String quotient=high==null||where==null||s.indexOf('|',stop)<0?null:SelectionChecks.quotientReason(check,high);
        Expression x=quotient==null?Calculation.side(given):high;
        if(x==null)return;
        int status=quotient==null?check.unknown(Calculation.key(x)):Calculation.RISK;
        if(status==Calculation.NONE)return;
        if(quotient==null&&x.text.equals("cond")){
            Expression guard=Calculation.covering(x,where);
            found.removeIf(r->Calculation.selector(x,given,r)||Calculation.selector(x,where,r)
                ||Calculation.sharedSelector(x,guard,r));
            if(guard!=null)return;
        }
        if(status!=Calculation.RISK)return;
        if(storage(pos+given.from,pos+given.to,false,x.strict())){
            found.removeIf(other->other.from==given.from&&other.to==given.to);
            return;
        }
        boolean partial=quotient==null&&Calculation.partial(x);
        String need=partial?x.parts.get(0).text:written(pos,s,x.from,x.to);
        if(need!=null&&(need.length()>80||Conditions.MOVING.matcher(need).find()||Conditions.RANDOM.matcher(need).find()))need=null;
        Expression.Risk r=new Expression.Risk("",given.from,given.to);
        String fix=instead(pos,s,"generate",true,given,where,read,stop,r,need,null,false);
        if(quotient!=null&&singleEqual(s,where,where.open,where.shut))fix="";
        int from=r.from,to=r.to;
        if(!fix.isEmpty()&&reach!=null){from=reach[0];to=reach[1];}
        String detail=quotient!=null?quotient
            :partial?"An earlier assignment sets "+x.parts.get(0).text+" only on some rows. The transformation can be missing on the other rows."
            :"A square root of a negative difference is missing even when both inputs are present. Check the value of the expression used in the comparison.";
        check.warn(pos+from,pos+to,"MISS","Missing values pass this test",
            detail+" A numeric missing value passes this cutoff. Leave the flag missing if the result is unavailable."+behind,fix);
        reach=null;behind="";
        found.removeIf(other->other.from==r.from&&other.to==r.to);
    }
    /** A guard on the current row does not establish a value at a lag or
     * group endpoint. A maximum, a missing flag and a zero are distinct choices. */
    private boolean otherRow(int pos,Expression test){
        if(test.kind!=Expression.Kind.COMPARE||!test.text.startsWith(">"))return false;
        Expression ref=test.parts.get(0);
        if(ref.kind!=Expression.Kind.UNKNOWN||!Table.shifts(ref.text)
            ||check.unknown("other row "+ref.text)!=Range.NEVER)return false;
        String why=ref.text.indexOf('[')<0?"The preceding time period can be absent at the start of a series or after a gap."
            :ref.text.contains("_N")?"Numeric missing values sort last. The endpoint can be missing even when the group contains measured values."
            :"The first observation has no preceding row in its group.";
        check.warn(pos+test.from,pos+test.to,"MISS","A missing value on the referenced row passes this test",
            why+" Stata treats numeric missing values as larger than finite numbers. Check !missing("+ref.text+") if this comparison should require a measured value.","");
        return true;
    }
    /** The expression reader normalizes a single = to ==. A copied guard
     * must not retain that syntax error even when the EQ rule has no edit.
     * Check operator positions only, leaving assignments and strings alone. */
    private static boolean singleEqual(String s,Expression e,int from,int to){
        if(e==null||e.shut<=from||e.open>=to)return false;
        if(e.kind==Expression.Kind.COMPARE&&e.text.equals("==")){
            int i=e.parts.get(0).shut,end=e.parts.get(1).open;
            while(i<end&&Character.isWhitespace(s.charAt(i)))i++;
            if(i>=from&&i<to&&i<end&&s.charAt(i)=='='&&!s.startsWith("==",i))return true;
        }
        for(Expression part:e.parts)if(singleEqual(s,part,from,to))return true;
        return false;
    }
    /** A repeated command can hide the assignment from the regular parser.
     * Recover a name for the explanation only, never as assignment evidence. */
    private String replacementName(String target){
        if(!target.isBlank())return check.guards.shown(target);
        Checks.Parsed p=check.items().get(check.at()).syntax();
        if(p.command.equals("replace")&&p.repeat!=null&&p.repeat.certain&&!p.macro&&p.body.length()<=1024){
            Guards.Assignment a=new Guards.Note(p.body.substring(p.repeat.offset)).written();
            if(a!=null&&a.sign.equals("=")&&ARG.matcher(a.target).matches())return check.guards.shown(a.target);
        }
        return "the target variable";
    }
    /** x > 5 is also true where x is missing. That does no harm if x cannot be missing here,
     * if another part of the condition rules it out, or if the result is missing there anyway. */
    void risks(int pos,String s,String cmd,Guards.Note note,Pattern risk,Set<String> special){
        // "if n > 30 {" can ask for a scalar. "keep if n > 30" asks every row, and there a variable is meant, or it exists as well.
        boolean once=ONCE.contains(cmd)||Scalars.defines(cmd);
        Guards guards=check.guards;
        if(cmd.equals("for")){
            // X stands for each variable in the list.
            Matcher f=Guards.FOR.matcher(s);if(!f.matches())return;
            boolean all=true;for(String v:Rx.split(f.group(1),"\\s+"))all&=guards.safe(v);
            int from=f.start(2);
            for(String part:Rx.split(f.group(2),"\\\\",-1)){
                Matcher head=Guards.HEAD.matcher(part);
                if(head.find()){
                    String inner=part.substring(head.start(1));
                    if(Checks.CONDITION.matcher(inner).find())
                        risks(pos+from+head.start(1),inner,Library.command(Library.lower(head.group(1))),new Guards.Note(inner),risk,all?Set.of("X"):Set.of());
                }
                from+=part.length()+1;
            }
            return;
        }
        int end=s.length();boolean control=cmd.equals("if")||cmd.equals("else");
        if(control){
            // The command after a one-line "if x == 1" is read like any other.
            int at=Guards.inner(s);Matcher head=at<0||at==end?null:Guards.HEAD.matcher(s).region(at,end);
            if(head!=null&&head.find()){
                String inner=s.substring(head.start(1));end=at;
                if((inner.indexOf('>')>=0||inner.indexOf('<')>=0)&&!Checks.NO_CHECK.matcher(inner).find())
                    risks(pos+head.start(1),inner,Library.command(Library.lower(head.group(1))),new Guards.Note(inner),risk,special);
            }
        }
        List<Expression.Risk> found=new ArrayList<>();List<Expression> read=new ArrayList<>();
        int equal=ASSIGNS.contains(cmd)?equals(s):-1,stop=0;
        if(equal>=0){Matcher q=QUAL.matcher(s).region(equal+1,end);stop=q.find()?q.start():end;}
        Expression where=null,given=null;boolean rough=false,follows=(control||cmd.equals("while"))&&!s.endsWith("{");Set<String> beside=new HashSet<>();
        // assert x > 5 if x < . leaves the missing values out.
        if(cmd.equals("assert")){Matcher q=QUAL.matcher(s);if(q.find())where=Expression.read(s,q.end(),end);}
        String layers=barLayers(cmd,s);
        Matcher m=Checks.CONDITION.matcher(s).region(stop,end).useTransparentBounds(true);
        for(int i=0;i<64&&m.find();i++){
            int next=layers==null?-1:s.indexOf("||",m.end()),bound=next<0?end:next;
            Expression e=i==0&&cmd.equals("replace")?Expression.padded(s,m.end(),bound):Expression.read(s,m.end(),bound);
            // The first time covers the rest of the text. While a semicolon is missing, that can be the whole file.
            if(e==null){if(!rough)plain(risk,s,m.end(),bound,found);rough=true;}
            else{
                if(i==0&&equal>=0)where=e;
                read(s,e,bound,i==0&&equal<0?where:null,follows,read,found);
                String left=left(s,e,bound);if(!left.isEmpty())beside.addAll(ruled(left));
            }
        }
        if(equal>=0){
            Expression e=cmd.equals("replace")?Expression.padded(s,equal+1,stop):Expression.read(s,equal+1,stop);
            if(e==null)plain(risk,s,equal+1,stop,found);
            else{
                given=e;read(s,e,stop,where,false,read,found);
                String left=left(s,e,stop);if(!left.isEmpty())beside.addAll(ruled(left));
            }
        }
        // Keep the original spelling in the edit. Values has read the expanded
        // comparison, including any qualifier, in each iteration.
        Expression.Risk localTest=null;
        if(cmd.equals("generate")&&given!=null&&given.kind==Expression.Kind.COMPARE
            &&given.text.startsWith(">")&&given.parts.get(1).kind==Expression.Kind.NUMBER
            &&given.parts.get(0).kind==Expression.Kind.UNKNOWN&&given.shut<=stop&&s.substring(given.shut,stop).isBlank()){
            String ref=given.parts.get(0).text;
            if(Rx.matches(ref,"`[A-Za-z_]\\w*'")&&check.unknown("local column "+ref)==Range.NEVER
                &&check.unknown(ref)>Range.RARE&&!check.vague(ref)){
                localTest=new Expression.Risk(ref,given.from,given.to);
                found.add(localTest);
            }
        }
        Set<String> references=cmd.equals("generate")&&where==null&&s.length()<=1024&&s.indexOf('[')>=0&&s.indexOf('.')>=0
            &&s.indexOf('|')<0?SelectionChecks.referenced(check,pos,given):Set.of();
        if(cmd.equals("generate"))calculation(pos,s,given,where,read,stop,found);
        if(threshold(pos,s,cmd,note,given,read,special))return;
        if(cmd.equals("summarize")&&s.indexOf('/')>=0&&note.tests().size()==1
            &&check.items().get(check.at()).syntax().repeat==null){
            // A changed local can expose a ratio after a quiet first scan.
            if(s.indexOf('`')>=0)quoted=true;
            List<Expression> divisors=SelectionChecks.unsafeRatios(check,note.tests().get(0));
            if(!divisors.isEmpty()){
                quoted=true;
                Expression d=divisors.get(0);
                check.warn(pos+d.open,pos+d.shut,"MISS","A zero divisor can admit an extra row",
                    SelectionChecks.ratioCause(check,s,divisors)+
                    SelectionChecks.ratioAdmission(note.tests().get(0),divisors)+
                    " If this summary should include only defined ratios, require measured inputs and a nonzero divisor"+
                    (divisors.size()>1?" for each ratio.":"."),"");
                return;
            }
            String excluded=SelectionChecks.excludedRatio(check,note.tests().get(0));
            if(excluded!=null){
                quoted=true;
                Expression d=SelectionChecks.filteredDivisor(note.tests().get(0));
                check.warn(pos+d.open,pos+d.shut,"MISS","A stored zero can hide a valid ratio",
                    "The filter excludes zero. "+excluded,"");
                return;
            }
            Expression missing=SelectionChecks.missingRatio(check,note.tests().get(0));
            if(missing!=null){
                check.warn(pos+missing.open,pos+missing.shut,"MISS","Check the missing denominator",
                    "A missing local makes the ratio undefined. The missing result can pass this comparison."+
                    " If only defined ratios should qualify, check the local and exclude missing results.","");
                return;
            }
        }
        if(found.isEmpty()&&!cmd.equals("replace")){
            if(cmd.equals("generate")&&given!=null){
                if(given.kind==Expression.Kind.AND&&given.parts.size()==2){
                    for(Expression test:given.parts)if(otherRow(pos,test))break;
                }else otherRow(pos,given);
            }
            return;
        }
        Guards.Assignment a=equal>=0&&!cmd.equals("egen")&&!cmd.equals("scalar")?guards.here(note).written():null;
        String target=a==null?"":a.target;Expression value=a==null?null:a.result();
        boolean replacing=cmd.equals("replace"),empty=value!=null&&value.kind==Expression.Kind.MISSING,named=target.indexOf('`')<0&&target.indexOf('$')<0;
        if(replacing&&where!=null&&s.contains("inrange")&&check.unknown("closed interval")==Range.NEVER)return;
        boolean shifted=replacing&&s.indexOf('/')>=0&&shiftedDivision(pos,a);
        Set<String> reported=!shifted&&replacing&&named&&a!=null&&overwrite(pos,s,target,given,where,stop,special)?given.strict():Set.of();
        String remaining=shifted?" Check the selection condition and the quotient separately.":"";
        if(!shifted&&replacing&&named&&a!=null&&reported.isEmpty()){
            // A preceding local can change the result without changing this line.
            if(s.indexOf('`')>=0)quoted=true;
            remaining=given==null?longRisk(pos,a,special):
                updateInputs(pos,target,given,where,special,false);
        }
        if(found.isEmpty())return;
        LinkedHashSet<String> variables=new LinkedHashSet<>();
        boolean overwrites=false,several=false,reason=false,possibleOnly=true;
        int from=0,to=0;Expression.Risk first=null;int[] whole=null;
        String advice="",plain="",stays="",broken=null,shown="";boolean again=false;
        search:for(Expression.Risk r:found){
            // The division check covers the result, not an independent qualifier.
            if(shifted&&r.from<stop)continue;
            String v=r.name,known=r.late()?guards.name(v):v;
            if(reported.contains(known))continue;
            if(references.contains(v)&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&thresholdIn(given,r))continue;
            if(first!=null&&variables.contains(v)&&!first.negated&&!r.negated&&!r.late()&&(r.from!=first.from||r.to!=first.to)&&!r.beside(first.from,first.to)&&!r.guarded(guards.facts,(x,y)->same(pos,s,x,y))&&!r.idle((x,y)->same(pos,s,x,y))){
                again=true;
                // A qualifier for the whole value must reach every affected branch.
                // The first test may count on different rows from this one.
                if(!several&&cmd.equals("generate")&&given!=null&&first.to<=stop&&r.to<=stop&&(whole!=null||!stays.isEmpty())){
                    List<Part> needed=matters(pos,s,given,first);
                    if(needed!=null&&!needed.isEmpty()){
                        List<Part> other=matters(pos,s,given,r);
                        if(other==null)several=true;
                        else for(Part p:needed)if(other.stream().noneMatch(q->q.not==p.not&&q.text.equals(p.text))){several=true;break;}
                    }
                }
            }
            if(v.length()>64||special.contains(v)||variables.contains(v)||beside.contains(v)
                ||!r.late()&&check.absentFromData(v))continue;
            boolean safe=guards.safe(known),dots=false,within=false;
            // In a loop, gen high`i' = x > 5 is one of the longer forms too.
            boolean bare=(plainly(risk,s,r)||r.late()&&v.indexOf('$')>=0&&s.indexOf('|')<0)&&!(equal>=0&&r.from<stop&&(s.lastIndexOf('`',equal)>=0||s.lastIndexOf('$',equal)>=0)&&!ASKS.matcher(s).find()),changes=replacing&&r.from>=stop;
            if(r==localTest)bare=true;
            // Check the same storage and division risks for a mirrored cutoff.
            // A rejected zero fallback still leaves a possible missing quotient.
            if(!bare&&!r.late()&&!r.negated&&cmd.equals("generate")&&given!=null
                &&given.kind==Expression.Kind.COMPARE&&given.text.startsWith("<")
                &&given.parts.get(0).fixed()&&given.parts.get(1).kind==Expression.Kind.NAME
                &&v.equals(given.parts.get(1).text)&&(check.unknown("storage "+v)>Range.OPEN
                    ||s.indexOf('|')<0&&!r.asks(v)&&check.unknown("zero numerator "+v)==Range.NEVER))bare=true;
            if(layers!=null&&direct(risk,s,r)&&!ruled(s).contains(v))bare=true;
            // An independent alternative does not protect a missing threshold.
            // Do not cache either result: the preceding write can change by itself.
            if(!bare&&!r.late()&&!r.negated&&cmd.equals("generate")&&given!=null
                &&r.side!=null&&r.side.kind==Expression.Kind.NAME
                &&(given.kind==Expression.Kind.OR&&where==null||given.kind==Expression.Kind.COMPARE
                    &&(given.text.startsWith("<")||where!=null&&where.kind==Expression.Kind.OR))){
                quoted=true;
                if(GuardAdvice.direct(check,given,where,r))bare=true;
            }
            // t<. does not exclude an income that has already been given a finite
            // value. Values checks the actual candidate against all the conditions.
            boolean masked=!bare&&!r.late()&&(safe||check.origin.explicit(v))&&s.indexOf('|')<0&&direct(risk,s,r)&&ruled(s).contains(v)
                &&check.unknown(v)<=Range.RARE&&!check.vague(v)&&check.stands(v)!=null;
            if(!r.late()&&!r.negated&&cmd.equals("generate")&&given!=null&&given.kind==Expression.Kind.OR
                &&where==null&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&check.at()>0
                &&!check.items().get(check.at()-1).foreign&&check.items().get(check.at()-1).syntax().command.equals("recode")){
                quoted=true;
                if(GuardAdvice.screened(check,v))masked=true;
            }
            if(masked)bare=true;
            // The same finite code can pass 5 <= clean and clean >= 5.
            if(!bare&&!r.late()&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&s.indexOf('|')<0
                &&r.to-r.from<96&&Rx.matches(s.substring(r.from,r.to),"\\s*(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)\\s*<=?\\s*[A-Za-z_]\\w*\\s*")
                &&check.unknown(v)<=Range.RARE&&!check.vague(v)&&check.stands(v)!=null)bare=true;
            // A simple alternative can decide the result independently. Only
            // offer a correction when we can preserve that alternative.
            if(!bare&&!r.late()&&!r.negated&&s.indexOf('|')>=0&&cmd.equals("generate")
                &&given!=null&&given.kind==Expression.Kind.OR&&r.side!=null&&r.side.kind==Expression.Kind.NAME
                &&direct(risk,s,r)&&check.inputGuard(v).where!=null&&matters(pos,s,given,r)!=null)bare=true;
            // A result guard can be bypassed even inside a negated conjunction.
            // A plain-dot exclusion can look complete until the extended-code pass.
            if(!bare&&!r.late()&&!r.negated&&(s.indexOf('|')>=0||s.indexOf('&')>=0)&&cmd.equals("generate")
                &&given!=null&&r.from<stop&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&r.asks(v)
                &&(check.unknown("waived quotient "+v)==Range.NEVER
                    ||Table.CODES>1&&s.indexOf('.')>=0&&check.dots(v,Range.VOID)
                        &&check.unknown("#waived quotient "+v)==Range.NEVER))bare=true;
            int most=bare?Range.VOID:Range.RARE;
            // A lone dot on an external measurement cannot establish that
            // every missing value is excluded. Distinguish that possibility
            // from a recorded code which actually reaches the qualifier.
            boolean guarded=!masked&&r.guarded(guards.facts,(x,y)->same(pos,s,x,y));
            boolean flag=cmd.equals("generate")&&where==null&&thresholdIn(given,r);
            boolean qualified=cmd.equals("generate")&&where!=null&&given!=null
                &&given.kind==Expression.Kind.COMPARE&&thresholdIn(given,r);
            boolean selection=(cmd.equals("count")||cmd.equals("keep")||cmd.equals("drop"))
                &&!read.isEmpty()&&thresholdIn(read.get(0),r)
                ||cmd.equals("generate")&&given!=null&&given.kind==Expression.Kind.NUMBER&&thresholdIn(where,r);
            boolean partial=Table.CODES>=2&&!masked&&!r.negated&&!r.late()&&r.side!=null&&r.side.kind==Expression.Kind.NAME
                &&s.indexOf('|')<0
                &&((flag||qualified||selection)&&(r.excludedCodes>0||!guarded)
                    &&guards.extended()&&check.origin.raw(v)&&check.unknown("#listed "+v)==1
                    ||(flag||qualified||selection||changes&&thresholdIn(where,r))
                    // A replacement needs prior safety here. Avoid the history scan when its answer cannot apply.
                    &&(r.excludedCodes>0||(flag||changes)&&!guarded&&bare&&(safe||flag)&&check.direct(known)
                        &&(safe||flag&&check.unknown("#ordered codes "+v)==1))
                    &&(check.unknown("selected code "+v)==Range.NEVER
                        ||flag&&(r.excludedCodes>0||check.dots(v,Range.RARE))
                            &&check.origin.raw(v)&&check.reads(v)&&check.unknown("#extended "+v)==1));
            boolean possible=!partial&&Table.CODES>=2
                &&!r.negated&&!r.late()&&!masked&&r.side!=null&&r.side.kind==Expression.Kind.NAME
                &&(flag||qualified||selection)&&s.indexOf('|')<0&&check.origin.raw(v)
                &&(guarded?r.excludedCodes>0:
                    s.contains("inlist")&&r.excluded()>0||
                    check.unknown(v)<=Range.VOID&&check.dots(v,Range.VOID))
                &&!guards.named(v)&&!check.prefixed(pos,v)&&check.unknown("#"+v)>Range.VOID;
            partial|=possible;
            if(partial){bare=true;most=Range.VOID;dots=true;safe=false;within=true;}
            else if(guarded){
                if(Table.CODES<2||!bare||!check.reads(v)||check.unknown(v)>most||!check.dots(v,most)||safe&&check.direct(known)||r.guarded(guards.own,(x,y)->same(pos,s,x,y))&&Pattern.compile("(?<![\\w`])"+Pattern.quote(v)+"\\s*[!~]=\\s*\\.(?!\\w)|[!~]\\s*\\(\\s*"+Pattern.quote(v)+"\\s*==\\s*\\.\\s*\\)|\\binlist\\s*\\(\\s*"+Pattern.quote(v)+"\\s*,\\s*\\.\\s*\\)|\\binlist\\s*\\(\\s*\\.\\s*,(?:[^()]*[\\s,])?"+Pattern.quote(v)+"\\s*[,)]").matcher(s).find())continue;
                dots=true;safe=false;within=true;
            }
            // What the simple rules know of the lines above is enough where 1.1.0 gives no warning, and in a do-file that is too much to read.
            // The plainest form is only passed over when the do-file itself, line by line, says that the value is there.
            // pay/hours is another matter: both are there, and yet the result is missing where hours is 0.
            // gen byte a = age: nobody knows whether every age fits into a byte, and this alone is no reason for a warning.
            // After a command that nobody can read, the simple rules decide alone.
            // gen byte m = hours*4, and then m > 180 | wage > 90: no byte is that large, however complete the hours are.
            // min(income, 60000) > 40000: where the income is missing, min() gives 60000. top is never missing then, and still nobody knows the income.
            String stands=bare&&!r.late()&&check.unknown(v)<=Range.RARE&&!check.vague(v)?check.stands(v):null;
            if(stands!=null){
                if(stands.isEmpty()&&cmd.equals("generate")&&!r.negated&&r.side!=null&&r.side.kind==Expression.Kind.NAME){
                    quoted=true;
                    if(GuardAdvice.savedCategory(check,v))continue;
                }
                if(cmd.equals("generate")&&!r.negated&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&r.asks(v)){
                    // Identical flags can follow different multipliers, storage types or writes.
                    quoted=true;
                    if(GuardAdvice.excludedScale(check,v,stands))continue;
                }
                safe=false;within=true;
            }
            boolean past=!bare&&s.indexOf('|')>=0&&check.beyond(v);
            if(safe&&(bare||past)&&!check.only(v)&&check.reads(v)&&check.unknown(v)>Range.RARE&&!check.vague(v))safe=false;
            if(Table.CODES>1&&safe&&bare&&check.reads(v)&&check.unknown(v)<=most&&check.dots(v,most)&&!check.direct(known)&&!check.prefixed(pos,v)){dots=true;safe=false;}
            if(safe&&(r.side==null||r.side.kind==Expression.Kind.NAME))continue;
            // `v'_x > 5 speaks only in the plainest form, and _x is what the simple patterns see of it.
            if(r.late()&&r!=localTest&&(!bare||ends(pos,s,r)))continue;
            if((once||r.side!=null&&r.side.kind!=Expression.Kind.NAME)&&guards.stored(v)&&(!bare||guards.counted(v)))continue;
            // mod(id, 3) > 1 splits the data by an identifier.
            if(!bare&&r.side!=null&&r.side.kind==Expression.Kind.CALL&&r.side.text.equals("mod"))continue;
            // if lo > 0 | hi < 0 with a scalar lo: a scalar is no reason for a warning of its own.
            if(!bare&&(outer(v,s)||!past&&guards.likely.test(v)||r.guarded(guards.near,(x,y)->same(pos,s,x,y))))continue;
            // A command, a loop or a list that nobody can read stands above. 1.1.0 never warned about the longer forms, so this alone is no reason.
            if(!bare&&check.dim(v)&&!shown(risk,s,r,guards))continue;
            // z > 1 | n < 5: 1.1.0 is silent wherever an "or" stands in the line. What only a long calculation could show is no reason to be louder.
            // Where another variable gives the reason, the message and the suggestion name both.
            boolean sourced=bare||s.indexOf('|')<0||check.evident(v);
            if(!bare){Set<String> near=guards.likely.known(r.beside(guards.near));if(!past&&guards.likely.follows(v,near)||guards.likely.within(v,r,near))continue;}
            // keep if !(x > 5) leaves the missing values out. gen y = !(x > 5) counts them as 0, and drop if !(x > 5) keeps them.
            if(r.negated&&!(bare&&(equal>=0&&r.from<stop||changes||cmd.equals("drop"))))continue;
            // abs(d) > .2 with a scalar d. Other words in the file, such as the d in "summarize wage, d", say nothing about it.
            if(!direct(risk,s,r)&&outer(v,s))continue;
            // bysort id (day): gen spell = sum(day - day[_n-1] > 1). The first row counts on purpose, and data are sorted by a day that is known.
            if(r.inside&&guards.orders(v)&&SHIFTED.matcher(s).region(r.from,r.to).find())continue;
            // A new variable cannot be read yet. SELFREF says so.
            String scope=layers==null?s:layers;int at=layers==null?r.from:r.from+1;
            if(v.equals(target)&&cmd.equals("generate")||(stands==null?leaves(cmd,scope,at,v,bare||plotQualifier(risk,cmd,s,r)):allLeave(cmd,scope,at,stands,bare))||timed(cmd,s,r,v)||cmd.equals("svy")&&modelled(v))continue;
            // abs(z) > 2, where z was made above: whether z can be missing depends on how it was made.
            // For the plainest form, a/b > 5 with a b that is known still counts where b can be 0.
            if((safe||r.inside&&!check.origin.raw(v))&&!(bare&&check.breaks(v)))continue;
            if(!within)for(Expression e:read)if(e.asks(v,true,dots?guards.own:guards.facts))continue search;
            boolean passes=guards.passes(value,known);
            boolean targetMissing=replacing&&guards.tied(target,known);
            // After w=min(income,60000), w*2 has a value for missing incomes, but
            // income*2 does not. Test the original inputs, including on replace.
            if(stands!=null&&value!=null){
                // Clearing the substitute itself, or putting its source back,
                // already restores a missing value on the affected rows.
                // Clearing a different variable can still erase a known value.
                if(changes&&v.equals(target)&&(empty&&value.text.equals(".")
                    ||value.kind==Expression.Kind.NAME&&value.text.equals(stands)))continue;
                passes=!stands.isEmpty();targetMissing=replacing&&passes;
                if(passes)for(String input:stands.split(", ")){
                    passes&=guards.passes(value,input);
                    targetMissing&=guards.tied(target,input);
                }
            }
            // a & x > 5 | a is a, whatever x is.
            if(r.idle((x,y)->same(pos,s,x,y)))continue;
            // drop if x < 10 | x > 60 keeps what keep if x >= 10 & x <= 60 keeps. Both are silent.
            if(cmd.equals("drop")&&!read.isEmpty()&&read.get(0).outside(v,r.from))continue;
            // The new value is missing where v is. A replacement must not erase a known value there.
            // replace x = .d if x >= 98 gives the code to those as well that were just missing.
            // replace score`i' = . if age > 65 erases a known score where age is missing.
            // A plain dot can erase the recorded reason. A threshold recode can erase it too.
            Expression threshold=changes?where:given;
            boolean keepCode=replacing&&named&&v.equals(target)&&stands==null&&!r.negated&&(!changes||empty&&value.text.equals("."))
                &&thresholdIn(threshold,r)
                &&r.side!=null&&r.side.kind==Expression.Kind.NAME&&check.unknown("reason "+v)==Range.NEVER;
            // A finite substitute does not protect the original missing reason.
            if(changes&&named&&empty&&value.text.equals(".")&&target.equals(stands)&&!r.negated
                &&thresholdIn(where,r)&&r.side!=null&&r.side.kind==Expression.Kind.NAME
                &&check.unknown("source reason "+target)==Range.NEVER)keepCode=true;
            if(!keepCode&&(empty&&value.text.length()<2||passes)&&(!replacing||!named&&!bare||targetMissing||r.empty(target)))continue;
            // price = 1+runiform(): the lines above show that this is a number everywhere, or where the rest of the test holds.
            // Where the simple rules do not clear the line, and only the longer way through the do-file does, that way must hold for codes such as .a too.
            // This is about the plainest form only. 1.1.0 never warned about the others.
            // The other test rules out some kinds of missing value by name. Then the proof has to hold for the codes as well.
            if(!partial&&stands==null&&check.unknown(v)<=most){if(!dots&&(safe||Table.CODES<1||Table.CODES<3&&!bare)||!check.dots(v,most)||check.prefixed(pos,v)||bare&&!within&&check.direct(known))continue;dots=true;}
            // cond(x > 0, sqrt(x - y), 0) > 1: only sqrt(x - y) can be missing there. x itself is known.
            if(stands==null&&(r.side==null||r.side.kind==Expression.Kind.NAME)&&check.only(v))continue;
            if(first==null){
                String needs=stands==null?needed(pos,s,r):stands.isEmpty()?null:stands;first=r;reach=null;
                String guardText=null,factor="";boolean review=false;
                // A rank may be undefined in a one-row group and finite for an
                // unknown sort key. A check on the rank alone misses the latter.
                // A replace that puts the original value back must still be
                // able to restore a missing value in the tested column.
                if(bare&&!r.late()&&!r.negated&&!passes&&!v.equals(target)
                    &&(stands!=null||v.equals(needs)&&check.unknown(v)>Range.RARE&&!check.vague(v))){
                    String source=stands!=null?stands:check.stands(v);
                    Table.InputGuard g=source==null?Table.InputGuard.NONE:check.inputGuard(v);
                    review=g==Table.InputGuard.REVIEW;factor=g.factor;
                    if(review)needs=null;
                    if(g!=Table.InputGuard.NONE&&g.source.equals(source)&&!source.equals(v)&&Rx.matches(source,"[a-zA-Z_]\\w*")){
                        if(g.where!=null){
                            // A previous recode of . alone can leave .a outside the replaced rows.
                            guardText=(stands==null||check.dots(v,most)?"!missing("+v+") & ":"")+"!("+g.condition+" & missing("+source+"))";
                            plain=" An earlier replacement used "+source+" where "+g.condition+". Check the input on those rows.";
                        }else if(stands==null){
                            needs=v+", "+source;
                            if(g.keepZero&&cmd.equals("generate")&&given!=null&&given.kind==Expression.Kind.COMPARE
                                &&given.parts.get(0).kind==Expression.Kind.NAME&&given.parts.get(0).text.equals(v)
                                &&given.text.startsWith(">")&&given.parts.get(1).value()>0)
                                guardText="!missing("+v+") & ("+v+"==0 | !missing("+source+"))";
                            plain=" When "+source+" is missing, "+guards.shown(v)+" can still have a number that passes this test. Check both values.";
                        }
                    }
                }
                // Inline screens give zero. An existing if selects the sample, so
                // require an observed input there and leave excluded results missing.
                from=pos+r.from;to=pos+r.to;advice=r.negated&&changes?"":instead(pos,s,cmd,!(partial&&flag)&&equal>=0&&r.from<stop,given,where,read,stop,r,needs,guardText,keepCode);whole=reach;if(advice.isEmpty()&&!behind.isEmpty())stays=behind;behind="";
                if(keepCode)stays+=" This replacement can erase the reason recorded for a missing value. Keep each existing missing code.";
                if(needs!=null&&changes&&!r.negated&&given!=null&&(given.kind==Expression.Kind.NUMBER||given.kind==Expression.Kind.COMPARE||given.kind==Expression.Kind.TEXT)&&!v.equals(target)&&!guards.tied(target,v)&&!r.empty(target)&&!guards.answered(target,v)){
                    stays=" If you exclude them, "+replacementName(target)+" keeps its old value there."+(given.text.equals("0")||given.kind==Expression.Kind.TEXT?"":" If that is 0, an unknown value still counts as 0.");
                    // Only the rows that the test decides are unknown, and a row that is 1 already stays 1. With "in 1/9" or in groups, one more line would have to say more.
                    boolean byCode=where!=null&&namesCode(where,v);
                    List<Part> parts=null;
                    if(where!=null&&given.kind==Expression.Kind.NUMBER&&WHOLE.matcher(given.text).matches()&&!SHIFTED.matcher(needs).find()){
                        if(!byCode)parts=matters(pos,s,where,r);
                        else if(guardText==null&&v.equals(needs)&&r.side!=null&&r.side.kind==Expression.Kind.NAME&&thresholdIn(where,r)){
                            List<Part> kept=new ArrayList<>();
                            if(defaultTerms(pos,s,where,r,kept,0)&&all(kept).length()<=60)parts=kept;
                        }
                    }
                    String rest=where==null?"":s.substring(where.shut,end).strip();
                    // sex[1] in groups is the first row of each group, and the new line would need the same groups.
                    if(!target.isBlank()&&parts!=null&&(rest.isEmpty()||rest.startsWith(","))&&!ROWS.matcher(all(parts)).find()&&all(parts).indexOf('[')<0&&(given.text.equals("1")||check.few(target))){
                        // The proof depends on earlier assignments. Do not memoize either answer.
                        quoted=true;
                        String rows=PriorDefault.rows(check,target,given.text,where,byCode);
                        if(!rows.isEmpty())stays+=" Then add replace "+guards.shown(target)+" = . if "+rows+" & "+all(parts)+unavailable(needs,guardText)+".";
                    }
                }
                if(stands!=null){
                    shown=stands;
                    if(check.inputGuard(v).unitRank)
                        plain=" The rank share in "+guards.shown(v)+" can pass this cutoff even when "+stands+" is missing. Checking "+stands+
                            " here keeps the original denominator. Excluding rows before ranking can change which measured observations qualify.";
                    else plain=" An earlier line gives "+guards.shown(v)+" a number where "+(stands.isEmpty()?"a value":stands.replaceFirst(",(?!.*,)"," or"))+" is missing, as min() and cond() do, and this number passes the test."+(stands.isEmpty()?" The condition belongs in that line.":"");
                }
                if(guardText!=null&&!factor.isEmpty())
                    plain=" A negative value of "+factor+" reverses the order. A missing input can then make this test pass.";
                if(review)plain=" An earlier replacement can put a number in "+guards.shown(v)+" where an input is missing. Check the input at that replacement, while the original rows are identifiable.";
                if(dots)plain=" A test for . alone does not find codes such as .a, and they count as very large numbers too.";
                if(r.dotted)plain=" The other test rules out . only. This variable also holds codes such as ."+check.guards.codes(v).iterator().next()+", which still pass.";
                if(partial)plain=(possible?" Excluding . alone can still admit extended missing codes .a through .z.":
                    " These tests can still admit extended missing codes.")+" Use !missing("+v+") to require an observed value."
                    +(flag?DecisionAdvice.INLINE_ZERO
                        :qualified?" The guard in the if qualifier leaves the flag missing on those rows."
                        :cmd.equals("count")?" The guard excludes those rows from the count.":"");
                if(review&&check.unknown("finite fill "+v)==Range.NEVER)
                    plain=" A finite code assigned to missing "+guards.shown(v)+" can pass this test. If it means unavailable, record which values were observed before the fill and use that indicator here. Keep the result if this was an intended imputation.";
            // y - x > 5 is one test with two variables. The suggestion is about the whole of y - x.
            }else several|=r.side==null||r.from!=first.from||r.to!=first.to;
            // hours is there in every row, and pay/hours is not where hours is 0. Then the calculation is what the message is about.
            String calculation=r.side!=null&&r.side.kind!=Expression.Kind.NAME&&check.breaks(v)?written(pos,s,r.side.from,r.side.to):null;
            broken=calculation==null||calculation.length()>60||broken!=null&&!broken.equals(calculation)?"":calculation;
            variables.add(v);overwrites|=passes;reason|=sourced;possibleOnly&=possible;
        }
        if(variables.isEmpty()||!reason)return;
        if(storage(from,to,overwrites,variables))return;
        if(shifted)advice="";
        if(replacing&&!several&&!advice.isEmpty()&&first.from>=stop&&(target.isEmpty()||s.indexOf('|',stop)>=0)){
            String destination=replacementName(target);
            String exposed=SelectionChecks.exposed(check,destination,given,where,first,
                target.isEmpty()&&ARG.matcher(destination).matches());
            if(exposed!=null){
                String operands=String.join(", ",given.strict());
                String need=operands.length()<=120?"!missing("+operands+")":"measured calculation inputs";
                boolean alternative=exposed.equals(first.name);
                String danger=alternative?"Another branch can overwrite "+destination+" with missing even if this comparison excludes missing "+first.name
                    :"Guarding "+first.name+" alone can still erase a recorded "+destination+" when "+exposed+" is missing";
                check.warn(from,to,overwrites?"OVERWRITE":"MISS","Check "+(alternative?"every alternative":"all inputs")+" before replacing "+destination,
                    danger+". If the prior value should survive, require "+need+" for the whole update."+
                    (alternative?" Keep branch-specific restrictions on their own alternatives.":""),"");
                return;
            }
            // With bypasses checked above, only other inputs can remain
            // exposed after the proposed comparison guard.
            if(target.isEmpty()&&ARG.matcher(destination).matches())
                remaining=inputRisk(pos,destination,given,where,special,first.name,false);
        }
        // A guard at the comparison would also discard genuine positives.
        if(!overwrites&&!replacing&&variables.size()==1&&plain.isEmpty()&&shown.isEmpty()){
            StorageLoss loss=StorageLoss.advice(check,variables.iterator().next(),cmd.equals("generate")?given:null);
            if(loss!=null){
                quoted=true; // The source type and field name are on another line.
                check.warn(from,to,"MISS",loss.title,loss.detail,"");
                return;
            }
        }
        // An if qualifier selects the rows checked by assert. Requiring a
        // recorded value inside the assertion can reject an admissible row.
        // A risk in the qualifier itself still has its usual advice.
        boolean conditionalAssertion=cmd.equals("assert")&&where!=null&&first.to<=where.open;
        if(conditionalAssertion)advice="";
        // The underlined text is what the suggestion replaces.
        if(!several&&!advice.isEmpty()&&whole!=null){
            from=pos+whole[0];to=pos+whole[1];
            if(singleEqual(s,given,whole[0],whole[1])||singleEqual(s,where,whole[0],whole[1])){
                advice="";
                plain=" Correct the syntax first. Use == for equality in the comparison, then check again."+plain;
            }
        }
        else if(!several&&!advice.isEmpty()&&again)stays=" The other test of "+names(variables)+" in this line needs the same."+stays;
        if(!several&&further(from,to)){int k=advice.lastIndexOf(" & ");if(k>0&&advice.endsWith(")")&&advice.startsWith("!missing(",k+3))stays=behindIt(advice.substring(k+1))+stays;advice="";}
        String names=shown.isEmpty()?String.join(", ",variables):shown,earlier=plain.isEmpty()?guards.history(guards.name(variables.iterator().next())):plain;
        target=guards.shown(target);
        if(names.length()>160)names=names.substring(0,157)+"…";
        if(!broken.isEmpty()){names=broken;earlier=" "+broken+" can be missing although its variables are not, as in 1/0 or ln(0).";}
        if(possibleOnly){
            String guard=names.endsWith("…")?"check all inputs with !missing()":"use !missing("+names+")";
            String policy=cmd.equals("generate")?(where==null?DecisionAdvice.INLINE_ZERO:
                " The guard in the if qualifier leaves the flag missing on those rows."):
                cmd.equals("count")?" The guard excludes those rows from the count.":"";
            check.note(from,to,"MISS","Checking . alone can miss .a through .z",
                "A test for plain . misses extended missing codes .a through .z. If those codes occur, a missing value can still pass here. To require measured values, "+guard+"."+policy,
                several?"":advice);
        }
        else if(overwrites)check.warn(from,to,"OVERWRITE","Missing inputs can overwrite existing values",
            "A numeric missing value passes this comparison. The calculation can then overwrite an existing value of "+target+" with a missing value. Check "+names+" before replacing "+target+"."+earlier,
            several?"":advice);
        else if(conditionalAssertion)check.warn(from,to,"MISS","Missing values pass this test",
            "Stata treats numeric missing values as larger than finite numbers. Decide whether to accept missing values of "+names+
            " or leave those rows out of the check. Requiring nonmissing values inside the assertion can make it fail."+earlier,"");
        else{
            String extended=first.dotted&&!several&&advice.contains("!missing("+names+")")?
                "To exclude extended missing codes as well, use !missing("+names+"). ":"";
            check.warn(from,to,"MISS","Missing values pass this test",
                extended+"Stata treats numeric missing values as larger than finite numbers."+remaining+" Decide whether to exclude missing values of "+names+" or leave the result missing."+(counting(cmd,given)?" count() counts every observation here, because a test is never missing. total() counts those where it is true.":"")+(several?"":stays)+earlier,
                several?"":advice);
        }
    }
}
