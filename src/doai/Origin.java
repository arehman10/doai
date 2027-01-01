package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Which variables come straight from the data, and which ones the do-file has made or changed itself.
 * Some findings are about values that nobody has looked at yet, and they only make sense for the first kind.
 * When a line can change any variable, no variable counts as untouched from there on.
 */
final class Origin {
    private static final Pattern NAME=Pattern.compile(Logic.V),PAIR=Pattern.compile("^\\w+\\s+("+Logic.V+")\\s+("+Logic.V+")\\s*$"),
        KEEPS=Pattern.compile("(?i)\\bkeepus(?:i|in|ing)?\\s*\\(([^()]*)\\)"),JAY=Pattern.compile("\\bj\\s*\\(\\s*("+Logic.V+")"),OPTION=Pattern.compile("(?i)\\b(?:g|gen|gene\\w*|pre\\w*|stub\\w*|new\\w*|res\\w*)\\s*\\(([^()]*)\\)"),SPLIT=Pattern.compile("[\\s,()=<>&|+/~\\[\\]{}!\"]+");
    /** These read variables. What they make stands in an option such as gen(). */
    private static final Set<String> READS=Set.of("label","lab","format","order","sort","gsort","summarize","tabulate","tab1","tab2","list","count","describe","codebook","display","assert","keep","drop","append","merge","joinby",
        "save","saveold","export","outsheet","outfile","local","global","scalar","matrix","foreach","forvalues","while","regress","logit","probit","graph","twoway","scatter","line","histogram","kdensity","set","compress","isid","duplicates",
        "xtset","tsset","preserve","restore","estimates","version","capture","tempvar","tempname","tempfile","pause","log","cd","mkdir","erase","notes","note","char","confirm","levelsof","inspect","browse","tabstat","correlate","ttest","test","lookfor","ds","misstable","exit","timer","macro","more","args","gettoken","tokenize","unab","which","ssc","");
    /** From here on, the data are those of a file. What another do-file did to the old ones is over. */
    private static final Set<String> LOADS=Set.of("use","sysuse","webuse","import","insheet","infile","infix","clear","frame");
    /** Another do-file or another language can change anything. */
    private static final Set<String> HIDDEN=Set.of("do","run","include","mata","python","java","edit");
    private static final int MANY=400;
    private final Set<String> made=new HashSet<>(),forms=new HashSet<>();
    private final List<Shape> wide=new ArrayList<>();
    /** The names in keepusing() come straight from a file, even when nobody knows about the other variables. */
    private final Set<String> loaded=new HashSet<>();private final List<String> arrive=new ArrayList<>();
    /** What the last statement makes. It counts from the next one on. */
    private final List<String> fresh=new ArrayList<>();
    private boolean any,all;
    /** Any variable may have new values, and not only a new name. */
    private boolean hidden,renames;
    private final Guards guards;
    Origin(Guards guards){this.guards=guards;}
    /** A command named this particular variable as an output, not just a wildcard. */
    boolean explicit(String v){return made.contains(v);}
    /** Nothing above has made or changed this variable. */
    boolean raw(String v){
        if(made.contains(v))return false;
        if(any||!loaded.isEmpty()&&loaded.contains(v))return loaded.contains(v);
        return !fits(v);
    }
    /** How many of the forms a name has been compared with, or -1 when one of them fits. The same names come back all the time. */
    private final Map<String,int[]> seen=new HashMap<>();
    private boolean fits(String v){
        int n=wide.size();if(n==0)return false;
        int[] at=seen.computeIfAbsent(v,k->new int[1]);
        while(at[0]>=0&&at[0]<n)at[0]=wide.get(at[0]).matches(v)?-1:at[0]+1;
        return at[0]<0;
    }
    /** No line above has computed this variable, although it may have had another name. */
    boolean apart(String v){
        if(raw(v))return true;
        return !hidden&&!made.contains(v)&&!fits(v);
    }
    /** What the findings about calculations in this statement depend on. */
    String state(String s){
        if(s.indexOf('>')<0&&s.indexOf('<')<0)return "";
        if(any&&loaded.isEmpty()&&made.isEmpty())return "*";
        StringBuilder out=new StringBuilder();
        for(String w:Conditions.words(s))if(!raw(w))out.append(w).append(explicit(w)?'!':' ');
        return out.toString();
    }
    /** A block of data, or of another language. */
    void block(String s){
        settle();
        if(Library.lower(s).startsWith("inp"))for(Matcher m=NAME.matcher(s);m.find();)made.add(m.group());else{hide();hidden=true;}
    }
    private void hide(){any=true;loaded.clear();}
    private void settle(){
        if(all){hide();hidden|=!renames;}all=renames=false;
        for(String s:fresh)if(NAME.matcher(s).matches())made.add(s);
            else if(!loaded.isEmpty()||!forms.contains(s)){
                Shape p=guards.shape(s);boolean anew=forms.add(s);
                if(p.all()||anew&&wide.size()>MANY){hide();hidden=true;}else{if(anew)wide.add(p);loaded.removeIf(p::matches);}
            }
        fresh.clear();
        if(!arrive.isEmpty()){loaded.addAll(arrive);arrive.clear();}
    }
    /** Stata also accepts split(tag), without a space. */
    static String command(String cmd,String s){return s.startsWith("split(")?"split":cmd;}
    void visit(String s,String word,Guards.Note note,boolean foreign){
        settle();String cmd=command(word,s);if(!any||!loaded.isEmpty()||LOADS.contains(cmd)||cmd.equals("merge"))read(s,cmd,note,foreign,0);
    }
    private void read(String s,String cmd,Guards.Note note,boolean foreign,int deep){
        if(HIDDEN.contains(cmd)){all=true;return;}
        if(Scalars.defines(cmd))return;
        if(LOADS.contains(cmd)){any&=wide.size()>MANY;hidden&=any;return;}
        switch(cmd){
            case "generate":case "replace":case "egen":case "clonevar":{
                var a=note.written();if(a==null)words(s,1);else fresh.add(a.target);return;
            }
            case "rename":{
                Matcher m=PAIR.matcher(s);if(m.matches()){if(!raw(m.group(1)))fresh.add(m.group(2));else if(any)arrive.add(m.group(2));return;}
                renames=true;
                // The values move along with the names. This matters only for variables that the file has made.
                if(!any&&made.isEmpty()&&wide.isEmpty())return;
                String[] w=Rx.split(s,"[\\s,]+");int group=s.indexOf(')'),comma=s.indexOf(',');
                if(!any&&wide.isEmpty()&&group<0&&w.length>2){Shape old=guards.shape(w[1]);if(made.stream().noneMatch(old::matches))return;}
                // rename *, lower
                if(comma>=0&&group<0){
                    if(!wide.isEmpty())all=true;
                    for(String v:made){fresh.add(v.toLowerCase(Locale.ROOT));fresh.add(v.toUpperCase(Locale.ROOT));fresh.add(v.substring(0,1).toUpperCase(Locale.ROOT)+v.substring(1).toLowerCase(Locale.ROOT));}
                    return;
                }
                // rename (a b) (c d), and rename x_* y_*
                if(group>0&&group<s.length()-1)words(s.substring(group),0);else if(group<0&&w.length>2)words(w[2],0);else all=true;
                return;
            }
            // The variables in i() stay as they are.
            case "reshape":{
                int comma=s.indexOf(',');String[] w=Rx.split((comma<0?s:s.substring(0,comma)),"\\s+");boolean rows=w.length>1&&w[1].startsWith("l");
                for(int i=2;i<w.length;i++){fresh.add(w[i].replace('@','*'));if(!rows)fresh.add(w[i]+"*");}
                Matcher j=JAY.matcher(s);if(j.find())fresh.add(j.group(1));return;
            }
            case "split":{
                Matcher x=NAME.matcher(s).region(5,s.length());String to=note.made();if(to.isEmpty()&&x.find())to=x.group();if(!to.isEmpty())fresh.add(to+"*");return;
            }
            case "merge":{Matcher k=KEEPS.matcher(s);if(k.find())for(String w:Rx.split(k.group(1).strip(),"\\s+"))if(NAME.matcher(w).matches())arrive.add(w);break;}
            case "if":case "else":{
                int at=Guards.inner(s);if(at<0||at==s.length()||deep>4)return;
                Matcher head=Guards.HEAD.matcher(s).region(at,s.length());if(!head.find())return;
                String body=s.substring(head.start(1)),name=Library.lower(head.group(1));read(body,Library.command(name),note.as(body),false,deep+1);return;
            }
            default:
        }
        if(READS.contains(cmd)&&!foreign){
            int comma=s.indexOf(',');if(comma<0||s.indexOf('(',comma)<0)return;
            for(Matcher m=OPTION.matcher(s).region(comma,s.length());m.find();)for(String w:Rx.split(m.group(1).strip(),"\\s+"))if(!w.isEmpty()){fresh.add(w);if(cmd.equals("tabulate"))fresh.add(w+"*");}
        }else words(s,1);
    }
    /** Every name counts, because nothing tells which of them change. */
    private void words(String s,int from){
        int i=0;for(String w:SPLIT.split(s)){
            if(i++<from||w.isEmpty()||w.equals("if")||w.equals("in"))continue;
            char c=w.charAt(0);if(w.equals("*")||w.equals("_all")||w.indexOf('-')>0)all=true;else if(Character.isLetter(c)||"_`$*?".indexOf(c)>=0)fresh.add(w);
        }
    }
}
