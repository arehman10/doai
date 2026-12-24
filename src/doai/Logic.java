package doai;

import java.nio.file.*;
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
    static final Pattern LABEL=rx("^lab(?:el)?\\s+v(?:a(?:r(?:i(?:a(?:b(?:l(?:e)?)?)?)?)?)?)?\\s+"+V+"\\s+(~)");
    static final Pattern USERPATH=rx("^(?:[a-z]:[/\\\\]users[/\\\\]|/(?:home|users)/)[^/\\\\]+[/\\\\]");
    static final Pattern INSTALL=rx("^ssc\\s+inst(?:all)?\\s+("+V+")\\b");
    static final Pattern CORRUPT=Pattern.compile("(?:Ã[\\u0080-\\u00bf]|Â[\\u0080-\\u00bf]|â[\\u0080-\\u00bf€][\\u0080-\\u00bf\\u2010-\\u203a]|\\ufffd)");
    static final Pattern DUPTEST=Pattern.compile("(?<![\\w.$`])("+V+")\\s*==\\s*(-?\\d+(?:\\.\\d+)?)(?![.\\w])");
    static final Pattern LIST=rx("^replace\\s+("+V+")\\s*=\\s*(~|-?\\d++)\\s+if\\s+inlist\\(\\s*("+V+")\\s*,\\s*([0-9,\\s\\-]++)\\)(?:\\s*==\\s*1)?$");
    static final Pattern CONVERT=rx("^("+V+")\\s*\\+\\s*("+V+")\\s*/\\s*(24|60|100|1000|3600)(?=\\s|$)");
    static final Pattern QUAL=rx("\\s+if\\s++");
    static final Pattern SIMPLE=Pattern.compile("[\\w.() +*/\\t\\-]++");
    static final Pattern FN=Pattern.compile("(?<!\\w)"+V+"\\s*+\\(");
    /** These return missing for a missing argument, so ln(wage) if wage > 0 is already safe. */
    static final Pattern PASSES=Pattern.compile("(?<!\\w)(?:ln|log|log10|ln1p|exp|sqrt|abs|int|floor|ceil|round|trunc|sign|logit|invlogit)\\s*\\(");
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
    private final Path folder;
    private final Map<String,Boolean> available=new HashMap<>();
    private String lastTarget="",lastKey="",lastValue="",converted="",part="",factor="",missingVar="";
    private Set<String> lastList=Set.of();
    private int lastLine,convertLine;
    Logic(Checks check,Document doc){
        this.check=check;this.doc=doc;
        folder=!doc.editable&&doc.editor==0?Path.of(doc.id).getParent():null;
    }
    /** A saved project can ship helpers even before they are on the user's ado-path. Check exact names only. */
    boolean supplied(String name){
        if(folder==null||name.isEmpty()||name.length()>64)return false;
        return available.computeIfAbsent(name,cmd->{
            Path base=folder.resolve("ado"),sub=base.resolve(cmd.substring(0,1));
            String f=cmd+".ado";
            if(Files.isRegularFile(folder.resolve(f),LinkOption.NOFOLLOW_LINKS))return true;
            if(!Files.isDirectory(base,LinkOption.NOFOLLOW_LINKS))return false;
            return Files.isRegularFile(base.resolve(f),LinkOption.NOFOLLOW_LINKS)||
                Files.isDirectory(sub,LinkOption.NOFOLLOW_LINKS)&&Files.isRegularFile(sub.resolve(f),LinkOption.NOFOLLOW_LINKS);
        });
    }
    private String literal(int at){
        if(at<0||at>=doc.text.length()||doc.text.charAt(at)!='"')return "";
        int stop=doc.lineEnd(doc.line(at)),end=doc.text.indexOf('"',at+1);
        return end<0||end>stop||end-at>4000?"":doc.text.substring(at+1,end);
    }
    private void strings(int pos,String s,String cmd){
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
            if(i==first&&(cmd.equals("global")||cmd.equals("local")||cmd.equals("cd")||cmd.equals("do")||cmd.equals("use")||cmd.equals("sysdir"))){
                Matcher path=USERPATH.matcher(value);
                if(path.find())check.warn(pos+i+1,pos+i+1+path.end(),"USERPATH","A user-specific path limits reproducibility",
                    "This path points inside a user profile. Derive a project root from the launch folder or pass it as an argument, then check the path before use.","");
            }
            Matcher m=CORRUPT.matcher(value);
            if(m.find())check.warn(pos+i+1+m.start(),pos+i+1+m.end(),"ENCODING","Possible text encoding mismatch",
                "This literal resembles text decoded with a different encoding. Check the original spelling and compare it with the values in the data.","");
        }
    }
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
    void context(int pos,String s,String cmd,boolean macro,Guards.Note note){
        scale(pos,s,cmd,macro);
        strings(pos,s,cmd);
        if(cmd.equals("ssc")){
            Matcher m=INSTALL.matcher(s);if(m.find()&&supplied(m.group(1)))
                check.note(pos+m.start(1),pos+m.end(1),"BUNDLED","This command also ships with the project",
                    "A matching ado-file is present beside the script or under its ado folder. Check which version the project needs before installing it again.","which "+m.group(1));
        }
        if(cmd.equals("replace")&&s.contains("inlist")&&!macro){
            Matcher list=LIST.matcher(s);
            if(list.matches()){
                Set<String> values=new LinkedHashSet<>();
                for(String v:list.group(4).split(","))values.add(v.strip());
                String target=list.group(1),output=list.group(2),key=list.group(3);
                if(output.equals("~"))output=literal(pos+list.start(2));
                if(!values.contains("")&&target.equals(lastTarget)&&!target.equals(key)&&key.equals(lastKey)&&!output.equals(lastValue)){
                    for(String v:values)if(lastList.contains(v)){
                        check.warn(pos+list.start(4),pos+list.end(4),"OVERLAP","Successive recodes overlap",
                            "Both this line and line "+lastLine+" set "+target+" when "+key+" is "+v+". The later assignment wins. Check the intended group.","");break;
                    }
                }
                lastList=values;lastTarget=target;lastValue=output;lastKey=key;lastLine=doc.line(pos);
            }else lastList=Set.of();
        }else lastList=Set.of();
        if(cmd.equals("generate")||cmd.equals("replace")){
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
                Matcher m=SETMISS.matcher(s);missingVar=m.find()?m.group(1):"";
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
                    s.indexOf('|')<0&&!guarded(s,m.group(1))){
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
    private static boolean guarded(String s,String v){
        Matcher m=UPPER.matcher(s);while(m.find())if(v.equals(m.group(1)))return true;
        Matcher n=MISSFN.matcher(s);
        while(n.find()){
            String a=n.group(1);
            if(includes(a,v))return true;
        }
        return false;
    }
    /** Ignore plain generated arithmetic that already propagates the same missing value.
     * Replacements need closer scrutiny because they may erase a previously known result. */
    void risks(int pos,String s,String cmd,Pattern risk,Set<String> special){
        Matcher m=risk.matcher(s);if(!m.find())return;
        String expression="",target="";
        int qualifier=-1;
        if(cmd.equals("generate")||cmd.equals("replace")){
            Matcher a=Checks.ASSIGN.matcher(s);
            if(a.find()){
                target=a.group(2);Matcher q=QUAL.matcher(s).region(a.start(4),s.length());
                if(q.find()){
                    qualifier=q.start();String value=s.substring(a.start(4),qualifier).strip();
                    if(SIMPLE.matcher(value).matches()&&!FN.matcher(PASSES.matcher(value).replaceAll("(")).find())expression=value;
                }
            }
        }
        boolean replacing=cmd.equals("replace"),fill=false;
        if(replacing&&qualifier>=0){
            Matcher exclude=EQDOT.matcher(s).region(qualifier,s.length());
            while(exclude.find())if(target.equals(exclude.group(1))){fill=true;break;}
            if(expression.equals(".")&&s.substring(qualifier).strip().startsWith("if "+target+">"))return;
        }
        LinkedHashSet<String> variables=new LinkedHashSet<>();
        boolean overwrites=false;
        int from=0,to=0;
        String advice="";
        int budget=0;
        do{
            String v=m.group(1);
            if(++budget>256)break;
            if(v.length()>64||special.contains(v)||variables.contains(v))continue;
            boolean propagate=qualifier>=0&&m.start()>qualifier&&includes(expression,v);
            if(propagate&&(!replacing||fill))continue;
            if(guarded(s,v)||check.guards.safe(v))continue;
            if(variables.isEmpty()){
                from=pos+m.start();to=pos+m.end();advice=m.group()+" & !missing("+v+")";
            }
            variables.add(v);overwrites|=propagate;
        }while(m.find());
        if(variables.isEmpty())return;
        String names=String.join(", ",variables),earlier=check.guards.history(variables.iterator().next());
        if(names.length()>160)names=names.substring(0,157)+"…";
        if(overwrites)check.warn(from,to,"OVERWRITE","Missing inputs can overwrite existing values",
            "A numeric missing value passes this comparison. Missing arithmetic can then erase an existing "+target+". Check "+names+" before replacing it."+earlier,
            variables.size()==1?advice:"");
        else check.warn(from,to,"MISS","Missing values pass this test",
            "Stata treats numeric missing values as larger than finite numbers. Decide whether to exclude missing values of "+names+" or leave the result missing."+earlier,
            variables.size()==1?advice:"");
    }
}
