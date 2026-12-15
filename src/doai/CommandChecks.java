package doai;

import java.util.*;
import java.util.regex.*;

/** Recognize repeats only at the command boundary, after the Stata lexer has
 * masked strings and comments. No data or Stata commands are needed here. */
final class CommandChecks {
    private static final Set<String> VARLIST=Set.of(
        "browse","edit","ed","list","li","lis","summarize","tabulate","tab1","tab2","tabstat",
        "describe","codebook","inspect","regress","xtreg","logit","logistic","probit","poisson",
        "areg","ivregress","qreg","reghdfe","correlate","cor","corr","pwcorr","mean","total",
        "proportion","ttest","histogram","scatter","sort","gsort","order","keep","drop","isid",
        "compress","destring","tostring","xtset","tsset","xtdescribe","assert");
    private static final Set<String> STRICT=Set.of("count","preserve","restore","clear","cls");
    private static final Set<String> COPY=Set.of("browse","summarize","regress","count","generate","egen","replace","clonevar","scalar");
    private static final Set<String> ASSIGNMENTS=Set.of("generate","egen","replace","clonevar","scalar");
    private static final Pattern STRUCTURE=Pattern.compile(
        "(?i)(?:est(?:i(?:m(?:a(?:t(?:e(?:s)?)?)?)?)?)?\\s++(?:store|restore|table|stats|dir|drop|save|use|clear|replay)\\b"
        +"|merge\\s++[1m]:[1m]\\b|append\\s++using\\b|reshape\\s++(?:long|wide)\\b"
        +"|forv(?:a(?:l(?:u(?:e(?:s)?)?)?)?)?\\s++[a-z_]\\w*+\\s*+=|foreach\\s++[a-z_]\\w*+\\s++(?:in|of)\\b)");
    private static final Pattern AFTER_REPEAT=Pattern.compile(
        "(?i)\\s++(?:(?:str(?:\\d+|L)|double|long|float|int|byte)\\s+)?[a-z_]\\w*+(?::[a-z_]\\w*+)?\\s*+=");
    private static final Pattern PREFIX_TWICE=Pattern.compile(
        "(?i)("+Checks.SIMPLE_PREFIX+")(?:\\s*+:\\s*+|\\s++)(\\1)(?=\\s|:|$)");
    private static final Pattern INPUT=Pattern.compile("(?i)\\binp(?:u(?:t)?)?\\s++([^,]+)");
    private static final Pattern NAME=Pattern.compile("[a-zA-Z_]\\w{0,31}+");
    private static final Pattern RENAME=Pattern.compile("(?i)ren(?:a(?:m(?:e)?)?)?\\s+([a-z_]\\w*)\\s+([a-z_]\\w*)");
    private static final Pattern OUTPUT=Pattern.compile("(?i)\\bgen(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?\\s*\\(\\s*([a-z_]\\w*)\\s*\\)");
    private static final Pattern PREDICT=Pattern.compile("(?i)^predict\\s+(?:(?:byte|int|float|long|double)\\s+)?([a-z_]\\w*)\\b");

    /** Relative positions only. Cached statements must never retain a decision
     * about variables or a copy of a previous draft's text. */
    static final class Repeat {
        final int offset;
        final String token;
        final boolean certain,variable;
        Repeat(int offset,String token,boolean certain,boolean variable){
            this.offset=offset;this.token=token;this.certain=certain;this.variable=variable;
        }
    }
    static Repeat prefix(String key,int at){
        Matcher m=PREFIX_TWICE.matcher(key).region(at,key.length());
        return m.lookingAt()?new Repeat(m.start(2),m.group(2),false,false):null;
    }
    static Repeat repeat(String body,String name,String cmd){
        int n=name.length();
        if(n==0||body.length()<=n||!Character.isWhitespace(body.charAt(n)))return null;
        int at=n+1;
        while(at<body.length()&&Character.isWhitespace(body.charAt(at)))at++;
        if(at==body.length())return null;
        int end=at+n;
        boolean same=body.regionMatches(true,at,name,0,n)
            &&(end==body.length()||Character.isWhitespace(body.charAt(end))||body.charAt(end)==',');
        if(ASSIGNMENTS.contains(cmd)){
            // "gen gen = 1" is legal. Require a separate assignment target
            // before deciding that the second command really is redundant.
            if(!same){
                if(!cmd.equals("generate")||Character.toLowerCase(body.charAt(at))!='g')return null;
                end=at;
                while(end<body.length()&&Character.isLetter(body.charAt(end)))end++;
                if(end-at>8||!Library.command(body.substring(at,end)).equals(cmd))return null;
            }
            if(same&&end==body.length())return new Repeat(at,body.substring(at,end),false,false);
            if(!AFTER_REPEAT.matcher(body).region(end,body.length()).lookingAt())return null;
            return new Repeat(at,body.substring(at,end),true,false);
        }
        if(!same)return null;
        if(STRICT.contains(cmd)||STRUCTURE.matcher(body).region(at,body.length()).lookingAt())
            return new Repeat(at,body.substring(at,end),true,false);
        if(VARLIST.contains(cmd))return new Repeat(at,body.substring(at,end),false,true);
        return null;
    }

    // Positive evidence from this draft only. An unseen variable may still
    // exist, so absence of a declaration can justify at most a warning.
    private final Set<String> possible=new HashSet<>();
    private Set<String> preserved;
    void reset(){possible.clear();preserved=null;}
    private void remember(String v){
        if(VARLIST.contains(Library.command(v)))possible.add(v);
    }
    void input(String line){
        Matcher in=INPUT.matcher(line);
        if(in.find()){
            Matcher word=NAME.matcher(in.group(1));
            while(word.find())remember(word.group());
        }
    }
    void observe(String cmd,String s,String target){
        if(target!=null){remember(target);return;}
        switch(cmd){
            case "generate":case "egen":case "replace":case "clonevar":{
                Matcher m=Checks.ASSIGN.matcher(s);
                if(m.find()&&m.group(3).equals("="))remember(m.group(2));
                break;
            }
            case "rename":case "ren":case "rena":case "renam":{
                Matcher m=RENAME.matcher(s);
                if(m.matches()){possible.remove(m.group(1));remember(m.group(2));}
                else possible.clear();
                break;
            }
            case "predict":{
                Matcher m=PREDICT.matcher(s);if(m.find())remember(m.group(1));break;
            }
            case "encode":case "decode":case "destring":case "tostring":{
                Matcher m=OUTPUT.matcher(s);if(m.find())remember(m.group(1));break;
            }
            case "drop":case "keep":{
                if(possible.isEmpty())break;
                String[] parts=s.split("\\s+");
                if(parts.length<2||parts[1].equals("if")||parts[1].equals("in"))break;
                if(cmd.equals("keep"))possible.retainAll(Arrays.asList(parts).subList(1,parts.length));
                else if(parts[1].equals("_all"))possible.clear();
                else for(int i=1;i<parts.length;i++)possible.remove(parts[i]);
                break;
            }
            case "preserve":preserved=new HashSet<>(possible);break;
            case "restore":
                possible.clear();
                if(preserved!=null)possible.addAll(preserved);
                if(!s.contains("preserve"))preserved=null;
                break;
            case "clear":case "use":case "us":case "u":case "webuse":case "sysuse":
            case "import":case "infile":case "infix":case "insheet":case "reshape":
            case "collapse":case "contract":case "do":case "run":case "include":
            case "frame":case "program":case "end":possible.clear();break;
            default:break;
        }
    }
    void report(Checks c,Document doc,Repeat r,int pos,int start,String key){
        if(r==null||r.variable&&possible.contains(r.token))return;
        int a=pos+r.offset,b=a+r.token.length(),finish=start+key.length();
        String command=Library.command(r.token);
        String title=(r.certain?"Repeated command ":"Possible repeat of ")+r.token;
        String why=r.variable?"If "+r.token+" names a variable or abbreviates one, keep it. Otherwise remove the second "+r.token+".":
            r.certain?"Remove the second "+r.token+" and check the rest of the command.":
            ASSIGNMENTS.contains(command)?"If "+r.token+" is the target, add = and an expression. Otherwise use the intended variable name here.":
            "This prefix appears twice. Keep one copy unless you intended to repeat it.";
        String fix="";
        // Never copy a fragment of a continuation, a masked string, or
        // an incomplete destructive command. Suggestions are copy-only.
        if(finish-start<=240&&key.indexOf('~')<0&&doc.line(start)==doc.line(finish-1)&&
            (r.variable||r.certain)&&COPY.contains(command)){
            int next=b;while(next<finish&&Character.isWhitespace(doc.text.charAt(next)))next++;
            String left=doc.text.substring(start,a);
            if(left.indexOf('/')<0)
                fix=next==finish?left.stripTrailing():left+doc.text.substring(next,finish);
        }
        if(r.certain)c.err(a,b,"REPEAT",title,why,fix);
        else c.warn(a,b,"REPEAT",title,why,fix);
    }
}
