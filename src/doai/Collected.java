package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Locals that collect text in a loop, as in local bars `bars' (bar x`i' y). When a copy of the loop follows,
 * the text from before is still there unless some line empties the local.
 */
final class Collected {
    private static final String NAME="((?:\\w++|`[^`']*'|\\$\\w+|\\$\\{\\w+\\})++)";
    private static final Pattern LOCAL=Pattern.compile("^loc(?:a|al)?\\s+"+NAME+"\\s*(.*)$",Pattern.DOTALL),INLINE=Pattern.compile("^(?:if|else)\\b.*?\\sloc(?:a|al)?\\s+"+NAME+"\\s*(.*)$",Pattern.DOTALL);
    /** levelsof x, local(name) and many others store their result in a local. */
    private static final Pattern STORED=Pattern.compile(",.*\\bloc(?:a|al)?\\s*\\(\\s*([^)\\s]+)[^)]*\\)",Pattern.DOTALL);
    private static final Pattern DROPPED=Pattern.compile("^\\w+\\s+drop\\s+(.*)",Pattern.DOTALL),UNION=Pattern.compile("^:\\s*list\\s+([\\w`']+)\\s*\\|"),NOTHING=Pattern.compile("^:\\s*list\\s+(\\w+)\\s*-\\s*(\\w+)\\s*$"),TEXT=Pattern.compile("`\"[^\"]*\"'|\"[^\"]*\"");
    private static final Set<String> SETS=Set.of("gettoken","unab","fvunab","tsunab","args","tempvar","tempname","tempfile","foreach","forvalues");

    private static final class Grown {
        final int loop,line,load;final String key;
        /** Read after its loop, by more than a display, and drawn as the plots of a graph. */
        boolean used,drawn;
        Grown(int loop,int line,int load,String key){this.loop=loop;this.line=line;this.load=load;this.key=key;}
    }
    private final Checks check;private final Document doc;
    private final Map<String,Grown> grown=new HashMap<>();
    /** How often other data have come into memory. */
    private int loads,kept;
    private static final Set<String> LOADS=Set.of("use","sysuse","webuse","import","insheet","infile","infix","clear");
    /** twoway `bars' (scatter y x), title("a") draws what the local holds. */
    private static boolean plots(String raw,String name){
        int at=raw.indexOf("`"+name+"'"),depth=0;if(at<0)return false;
        for(int i=0;i<at;i++){char c=raw.charAt(i);if(c=='(')depth++;else if(c==')')depth--;else if(c==','&&depth==0)return false;}
        return depth==0;
    }
    /** The statement that gave each local its value. */
    private final Map<String,String> given=new HashMap<>();
    Collected(Checks check,Document doc){this.check=check;this.doc=doc;}

    void clear(){grown.clear();}
    /** The lines of one branch run only in some cases. */
    void leave(int at){grown.values().removeIf(g->g.loop>=at);}
    private void empty(String name,int pos,String by){
        if(name.indexOf('`')>=0||name.indexOf('$')>=0)grown.clear();else{grown.remove(name);given.put(name,by);}
    }
    private static boolean uses(String raw,String name){
        return raw.contains("`"+name+"'")||(raw.contains("of loc")||raw.contains(": list")||raw.contains(":list"))&&Logic.includes(raw,name);
    }
    /** The items that a loop adds: its header, the text, and how the locals in them got their values. Two loops with the same key add the same. */
    private String key(String name,String text,String header){
        StringBuilder out=new StringBuilder(header).append('\n').append(text);
        Set<String> seen=new HashSet<>();seen.add(name);Deque<String> open=new ArrayDeque<>(Conditions.words(header+" "+text));
        while(!open.isEmpty()&&seen.size()<60){
            String w=open.poll(),by=given.get(w);if(!seen.add(w)||by==null)continue;
            out.append('\n').append(by);open.addAll(Conditions.words(by));
        }
        return out.toString();
    }
    private static String variable(String header){String[] w=Rx.split(header,"[\\s=]+",3);return w.length<2?"":w[1];}
    /** An "if" about the outer loop, such as if `k' == 1, lets some of its passes add the text and others not. */
    private boolean chosen(String condition,Deque<Silent.Block> blocks,Silent.Block loop){
        StringBuilder all=new StringBuilder(condition);boolean within=true;
        for(Silent.Block b:blocks){
            if(b==loop)within=false;
            else if(within&&!b.loop)all.append(' ').append(Silent.code(doc,check.items().get(b.item).pos,check.items().get(b.item).key));
            else if(b.loop&&all.indexOf("`"+variable(b.header)+"'")>=0)return true;
        }
        return false;
    }

    private static boolean inside(Deque<Silent.Block> blocks,int loop){for(Silent.Block b:blocks)if(b.at==loop)return true;return false;}

    void visit(int pos,String s,String cmd,Deque<Silent.Block> blocks){

        if(LOADS.contains(cmd))loads++;else if(cmd.equals("preserve"))kept=loads;else if(cmd.equals("restore"))loads=kept;
        boolean local=cmd.equals("local"),inline=(cmd.equals("if")||cmd.equals("else"))&&!s.endsWith("{")&&s.contains(" loc");
        if(grown.isEmpty()&&!local&&!inline&&blocks.isEmpty()&&s.indexOf("loc")<0&&!SETS.contains(cmd))return;
        String raw=grown.isEmpty()&&!local&&!inline&&s.indexOf("loc")<0&&!SETS.contains(cmd)?s:Silent.code(doc,pos,s);
        Matcher m=local?LOCAL.matcher(raw):inline?INLINE.matcher(raw):null;boolean sets=m!=null&&m.find();
        String name=sets?m.group(1):"",rest=sets?m.group(2):"";
        for(var e:grown.entrySet()){
            Grown g=e.getValue();
            if(!g.used&&!cmd.equals("display")&&!e.getKey().equals(name)&&uses(raw,e.getKey())&&!inside(blocks,g.loop)){g.used=true;g.drawn=cmd.equals("twoway")&&plots(raw,e.getKey());}
        }
        if(!sets){
            if(local)return;
            if(cmd.equals("macro")||cmd.equals("mac")){
                Matcher d=DROPPED.matcher(s);if(!d.find())return;
                if(Sorting.MARK.matcher(d.group(1)).find()||d.group(1).contains("_all"))grown.clear();
                else for(String w:Rx.split(d.group(1),"\\s+"))empty(w.startsWith("_")?w.substring(1):w,pos,"");
            }else if(cmd.equals("mata")&&s.contains("st_local"))grown.clear();
            else if(SETS.contains(cmd)){
                String[] words=Rx.split(s,"[\\s:=,]+");int last=cmd.startsWith("for")?2:words.length;
                int stop=s.indexOf(':');if(stop>0&&!cmd.startsWith("for"))last=Rx.split(s.substring(0,stop).strip(),"\\s+").length;
                for(int i=1;i<Math.min(last,words.length);i++)empty(words[i],pos,raw);
            }else if(s.contains("loc")){Matcher o=Guards.option(STORED,s);if(o.lookingAt())empty(o.group(1),pos,raw);}
            return;
        }
        // tokenize and macro shift fill `1', `2' and so on.
        if(Character.isDigit(name.charAt(0)))return;
        boolean union=false;
        if(name.indexOf('`')<0&&name.indexOf('$')<0){Matcher u=UNION.matcher(rest);union=u.find()&&Rx.replaceAll(u.group(1),"[`']","").equals(name);}
        if(!union&&!grows(name,rest)){
            Matcher none=NOTHING.matcher(rest);
            if(none.find()&&none.group(1).equals(none.group(2))){empty(name,pos,rest);return;}
            // A line that sorts or shortens the text leaves the question open.
            if(!uses(rest,name)&&!(rest.startsWith(":")&&Logic.includes(rest,name)))empty(name,pos,rest);
            return;
        }
        Silent.Block loop=null;for(Silent.Block b:blocks)if(b.loop){loop=b;break;}
        // Outside a loop, the next lines go on with the same text on purpose.
        if(loop==null){grown.remove(name);return;}
        if(chosen(inline?raw.substring(0,m.start(1)):"",blocks,loop)){grown.remove(name);return;}
        String key=key(name,Rx.replaceAll(rest,"\\s+"," "),loop.header);Grown old=grown.get(name);
        int at=raw.indexOf("`"+name+"'"),from=pos+(at<0?m.start(1):at),to=from+name.length()+(at<0?0:2);
        // A loop that adds the same again is surely a copy. Another list can be meant to go on, unless it held the plots of a graph of other data.
        if(old!=null&&old.loop!=loop.at&&!inside(blocks,old.loop)&&old.used&&!union&&(old.key.equals(key)||old.drawn&&old.load!=loads))
            check.warn(from,to,"LEFTOVER",name+" still holds the text from an earlier loop","The loop at line "+old.line+" filled it, and nothing emptied it since. This loop adds to that text. If it should start again, put local "+name+" on its own line before the loop.","");
        if(old==null||old.loop!=loop.at)grown.put(name,new Grown(loop.at,doc.line(pos),loads,key));
        if(grown.size()>60)grown.clear();
    }
    /** local x `x' more, local x more `x', or the same in quotes. A function or a sum around it is something else. */
    private static boolean grows(String name,String rest){
        String own="`"+name+"'",t=rest.strip();
        if(t.startsWith(":"))return false;
        if(t.startsWith("=")){t=t.substring(1).strip();if(!Rx.replaceAll(TEXT.matcher(t).replaceAll(""),"[\\s+]","").isEmpty())return false;}
        int at=t.indexOf(own);if(at<0)return false;
        String before=t.substring(0,at),after=t.substring(at+own.length());
        return !before.contains("`=")&&!before.contains("`:")&&!Rx.replaceAll((before+after),"[\\s\"`']","").isEmpty();
    }

}
