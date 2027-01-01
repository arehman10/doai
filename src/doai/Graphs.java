package doai;

import java.util.*;
import java.util.regex.*;

/** What an EPS file cannot show: see-through colors, and letters outside Latin-1. */
final class Graphs {
    private static final class Drawn {int opaque=-1,letters=-1;String letter="";}
    /** 100 percent is a solid color. */
    private static final Pattern OPACITY=Pattern.compile("(?:colou?r|[mlfb]c|fill)\\w*\\s*\\([^()]*%(?!100\\b)\\d{1,3}\\b"),NAME=Pattern.compile("\\bname\\s*\\(\\s*\"?([\\w`'${}]+)"),AS=Pattern.compile(",.*\\bas\\s*\\(\\s*([\\w`']+)\\s*\\)",Pattern.DOTALL);
    private static final Pattern FILE=Pattern.compile("^\\S+\\s+\\S+\\s+(`\".*?\"'|\"[^\"]*\"|[^\\s,]+)"),EACH=Pattern.compile("^foreach\\s+(\\w+)\\s+in\\s+(.*?)\\s*\\{$",Pattern.DOTALL);
    private static final Map<String,String> SHORT=Map.of("tw","twoway","two","twoway","hist","histogram","kdens","kdensity","gr","graph","gra","graph","grap","graph");
    private static final Set<String> DRAWS=Set.of("twoway","scatter","line","histogram","kdensity","lowess","lpoly","qnorm","pnorm","qqplot","quantile","symplot","spikeplot","dotplot","rvfplot","rvpplot","avplot","avplots","cprplot","lvr2plot",
        "marginsplot","tsline","xtline","ac","pac","stcurve","coefplot","binscatter","binscatter2","binsreg","cdfplot","rdplot","catplot","vioplot","heatplot","geoplot","spmap","grmap");
    /** Community versions of graph combine. */
    private static final Set<String> COMBINES=Set.of("grc1leg","grc1leg2");
    /** These work on graphs that exist. The others after graph draw one. */
    private static final Set<String> TOOLS=Set.of("save","drop","close","dir","describe","print","replay","set","query","play");
    private static final Set<String> SILENT=Set.of("generate","replace","egen","foreach","forvalues","while","tempvar","tempname","tempfile","tokenize","args","syntax","marksample","markout","gettoken","unab","macro","matrix",
        "gr_edit","merge","append","collapse","contract","reshape","preserve","restore","use","import","clear","margins","estimates","expand","program","end","mata","");
    private final Checks check;private final Document doc;
    private final Map<String,Drawn> drawn=new HashMap<>();private String current="Graph";
    /** Graphs with a plain name and nothing to report. */
    private final Set<String> plain=new HashSet<>();
    Graphs(Checks check,Document doc){this.check=check;this.doc=doc;}

    // Drawing options are often documented on a separate help page. Only
    // offer a unique near match with an argument, never expand a short form.
    private static final List<String> TITLES=List.of("title","subtitle","xtitle","ytitle","caption","legend");
    private static final List<String> PLOT_TYPES=List.of("scatter","scatteri","connected","contour","function","histogram","lowess","kdensity");
    private static final Pattern PLOT_HEAD=Pattern.compile("^(graph|twoway)\\s++(?:(twoway)\\s++)?([a-z_]\\w*+)(?=\\s++[a-zA-Z_])");
    private static final Pattern DRAW=Pattern.compile("^graph\\s++(?:twoway|bar|hbar|box|hbox|dot|matrix|pie)\\b");
    static boolean titles(String s,String cmd){
        return cmd.equals("scatter")||cmd.equals("twoway")||cmd.equals("line")||cmd.equals("histogram")
            ||cmd.equals("graph")&&DRAW.matcher(s).find();
    }
    private static String nearby(String word,List<String> choices){
        if(word.length()<5||word.length()>12)return null;
        String found=null;
        for(String x:choices){
            if(x.startsWith(word))return null;
            if(!word.regionMatches(0,x,0,2)||!Library.oneEdit(word,x))continue;
            if(found!=null)return null;
            found=x;
        }
        return found;
    }
    static String title(String s,String word,int after){
        while(after<s.length()&&Character.isWhitespace(s.charAt(after)))after++;
        return after<s.length()&&s.charAt(after)=='('?nearby(word,TITLES):null;
    }
    private void plotType(String s,int pos){
        Matcher m=PLOT_HEAD.matcher(s);if(!m.find())return;
        String plot=nearby(m.group(3),PLOT_TYPES);if(plot==null)return;
        String fix=m.group(1).equals("graph")&&m.group(2)==null?"twoway "+plot:plot;
        check.warn(pos+m.start(3),pos+m.end(3),"TYPO","Did you mean "+fix+"?",
            "Check the plot type. Stata draws a "+plot+" plot with graph twoway "+plot+".",fix);
    }

    void visit(int pos,String s,String cmd,Deque<Silent.Block> blocks){
        String name=SHORT.getOrDefault(cmd,cmd),sub="";
        if((cmd.equals("graph")||cmd.equals("twoway"))&&s.indexOf('`')<0&&s.indexOf('$')<0)plotType(s,pos);
        boolean graph=name.equals("graph"),draws=DRAWS.contains(name)||name.equals("sts")&&Rx.matches(s,"(?s)sts(?:\\s+g.*|\\s*(?:,.*)?)");
        if(drawn.isEmpty()&&!draws&&!graph&&s.indexOf("olor")<0)return;
        if((name.equals("if")||name.equals("else"))&&!s.endsWith("{")){drawn.clear();return;}
        String raw=null;
        if(graph){
            String[] words=Rx.split(s,"[\\s,]+",3);sub=words.length<2?"":words[1];if(TOOLS.contains(sub)||sub.isEmpty())return;
            raw=Silent.code(doc,pos,s);String[] real=Rx.split(raw,"[\\s,]+");
            if(sub.startsWith("exp")){export(pos,raw,blocks);return;}
            if(sub.startsWith("di")){if(real.length>2&&!Rx.matches(raw,"(?s)\\S+\\s+\\S+\\s*,.*"))current=real[2];return;}
            if(sub.equals("use")){current="";return;}
            if(sub.startsWith("ren")||sub.equals("copy")){
                if(real.length<4)return;
                Drawn d=sub.equals("copy")?drawn.get(real[2]):drawn.remove(real[2]);
                if(d!=null){drawn.put(real[3],d);plain.remove(real[3]);}
                else if(sub.equals("copy")&&plain.contains(real[2])){drawn.remove(real[3]);plain.add(real[3]);}
                if(!sub.equals("copy")&&current.equals(real[2]))current=real[3];
                return;
            }
            draws=true;
        }else if(COMBINES.contains(name)){draws=true;sub="combine";}
        else if(!draws){
            if(SILENT.contains(name)||Conditions.QUIET.contains(name)||Conditions.NAMING.contains(name)||name.equals("if")||name.equals("else"))return;
            // Any other command can draw. A community command such as palette or mapplot says so with a color.
            drawn.clear();if(s.indexOf("olor")<0)return;
        }
        if(raw==null)raw=Silent.code(doc,pos,s);
        Drawn d=new Drawn();
        // A color can be quoted. Its option name must be outside the quotes.
        if(raw.indexOf('%')>=0)for(Matcher m=OPACITY.matcher(raw);m.find();){
            if(m.start()>=s.length()||!Character.isLetter(s.charAt(m.start())))continue;
            d.opaque=doc.line(pos);break;
        }
        BitSet unseen=raw.chars().anyMatch(c->c>255)?unseen(s):null;
        for(int i=0;i<raw.length();i++)if(raw.charAt(i)>255&&!unseen.get(i)){d.letters=doc.line(pos+i);d.letter=new String(Character.toChars(raw.codePointAt(i)));break;}
        if(sub.startsWith("com")){
            // The new graph shows whatever the parts show.
            int comma=raw.indexOf(',');
            for(String part:Rx.split((comma<0?raw:raw.substring(0,comma)).replace("\"",""),"\\s+")){
                Drawn p=drawn.get(part);
                // A loop drew the parts and gave their names through a macro.
                if(p==null&&Rx.matches(part,"\\w+")&&!plain.contains(part)&&!part.equals(cmd)&&!part.startsWith("com"))
                    for(var e:drawn.entrySet())if(e.getKey().indexOf('`')>=0||e.getKey().indexOf('$')>=0){p=e.getValue();break;}
                if(p==null)continue;
                if(d.opaque<0)d.opaque=p.opaque;
                if(d.letters<0){d.letters=p.letters;d.letter=p.letter;}
            }
        }
        String as="Graph";for(Matcher m=NAME.matcher(raw);m.find();)as=m.group(1);
        if(d.opaque<0&&d.letters<0){drawn.remove(as);plain.add(as);}else{drawn.put(as,d);plain.remove(as);}
        if(!raw.contains("nodraw"))current=as;
    }
    private static final Pattern WHERE=Pattern.compile("\\bif\\b"),FILES=Pattern.compile("\\b(?:saving|name|using)\\s*\\(");
    /** The conditions and the file names. Nothing of them is drawn. */
    private static BitSet unseen(String s){
        BitSet out=new BitSet();
        for(Matcher m=WHERE.matcher(s);m.find();){
            Expression e=Expression.read(s,m.end(),s.length());if(e==null)continue;
            // A masked string is blank after its first character.
            int to=e.shut;while(to<s.length()&&s.charAt(to)==' ')to++;
            out.set(m.start(),to);
        }
        for(Matcher m=FILES.matcher(s);m.find();){int to=s.indexOf(')',m.end());out.set(m.start(),to<0?s.length():to);}
        return out;
    }
    private void export(int pos,String raw,Deque<Silent.Block> blocks){
        Matcher f=FILE.matcher(raw);if(!f.find())return;
        String file=Rx.replaceAll(f.group(1),"^`?\"|\"'?$","");Matcher as=Guards.option(AS,raw);
        String type=as.lookingAt()?as.group(1):file.substring(file.lastIndexOf('.')+1);
        if(!type.equalsIgnoreCase("eps")&&!looped(type,blocks))return;
        String name=current;int options=raw.indexOf(',',f.end());
        if(options>=0){Matcher n=NAME.matcher(raw);if(n.find(options))name=n.group(1);}
        Drawn d=drawn.get(name);if(d==null)return;
        int dot=raw.toLowerCase(Locale.ROOT).lastIndexOf(".eps",f.end()),from=pos+(dot>=f.start(1)?dot:f.start(1)),to=dot>=f.start(1)?from+4:pos+f.end(1);
        if(d.opaque>=0)check.note(from,to,"EPS","An EPS file does not show see-through colors","The graph on line "+d.opaque+" sets the opacity of a color with %. An EPS file shows that color as solid. Use PDF, SVG or PNG to keep it.","");
        else check.note(from,to,"EPS","An EPS file replaces some letters by ?","The graph on line "+d.letters+" has text with "+d.letter+". Stata writes a question mark for it in an EPS file. Use PDF, SVG or PNG to keep it.","");
    }
    /** foreach f in pdf eps { graph export "a.`f'" } */
    private static boolean looped(String type,Deque<Silent.Block> blocks){
        for(Silent.Block b:blocks){
            Matcher e=EACH.matcher(b.header);
            if(e.find()&&type.equals("`"+e.group(1)+"'"))for(String w:Rx.split(e.group(2),"\\s+"))if(w.replace("\"","").equalsIgnoreCase("eps"))return true;
        }
        return false;
    }
}
