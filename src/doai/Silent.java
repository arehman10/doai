package doai;

import java.util.*;
import java.util.regex.*;

/** Statements that run without an error and still may not do what they seem to. Each one needs the lines before it. */
final class Silent {
    private static final Pattern SEEDS=Pattern.compile("^set?\\s+(?:seed|rngstate)\\s++\\S"),SEEDED=Pattern.compile("\\br?seed\\s*\\("),REPEATS=Pattern.compile("\\bvce\\s*\\(\\s*boot");
    private static final Set<String> DRAWS=Set.of("sample","bsample","splitsample","bootstrap","bs","permute","simulate","drawnorm","bsqreg","sqreg","iqreg");
    private static final Pattern OPTION_BY=Pattern.compile(",.*\\bby\\s*\\(([^)]*)\\)");
    private static final Pattern SOME=Pattern.compile("\\b(?:if|in)\\b"),ACTIVE=Pattern.compile("`(?!\")|\\$[\\w{]"),
        REPEATED=Pattern.compile("(?:^|:)\\s*+(?:(?:cap\\w*+|qui\\w*+|n(?:oi\\w*+)?+)\\s++)*+(?:bootstrap|bs|simulate|permute)\\b");
    private static final Pattern LABEL=Pattern.compile("^la(?:b|be|bel)?\\s+de(?:f|fi|fin|fine)?\\s+([\\w`'$]+)"),LABEL_DROP=Pattern.compile("^la(?:b|be|bel)?\\s+drop\\s+(.+)"),
        CODES=Pattern.compile(",.*\\bl(?:a|ab|abe|abel)?\\s*\\(\\s*([\\w`'$]+)\\s*(?:,[^()]*)?\\)"),MADE=Pattern.compile(",.*\\bg(?:e|en|ene|ener|enera|enerat|enerate)?\\s*\\(\\s*([\\w`'$]+)\\s*\\)"),FIXED=Pattern.compile(",.*\\bnoe(?:x|xt|xte|xten|xtend)?\\b");
    private static final Set<String> LOADS=Set.of("use","us","u","sysuse","webuse","import","insheet","infile","infix","clear");
    private final Checks check;private final Document doc;private final Conditions conditions;
    private final Sorting sorting;private final Collected collected;private final Graphs graphs;
    private final Map<Integer,Integer> adjacentDates=new HashMap<>();
    Silent(Checks check,Document doc,Conditions conditions){this.check=check;this.doc=doc;this.conditions=conditions;sorting=new Sorting(check,doc);collected=new Collected(check,doc);graphs=new Graphs(check,doc);}

    void clear(){
        holds.clear();only=unique=null;sorting.unknown();
        int i=check.at();Checks.Item item=check.items().get(i);
        if(!seeded&&!told&&skippedDepth==0&&item.foreign&&MATA_BLOCK.matcher(item.key).find()){
            int end=i+1<check.items().size()?check.items().get(i+1).pos:doc.text.length();
            seeded=MATA_SEED.matcher(doc.text).region(item.pos,end).find();
        }
    }

    /** The statement as it is written, without its comments. Every character keeps its place. */
    static String code(Document doc,int pos,String s){
        if(s.indexOf('~')<0&&s.indexOf('$')<0)return s;
        StringBuilder out=new StringBuilder(s.length()+40);String t=doc.text;
        for(int i=0;i<s.length();i++){
            char read=s.charAt(i),real=t.charAt(pos+i);
            if(read=='~'&&(real=='"'||real=='`')){int end=Conditions.close(doc,pos+i);if(end>0){out.append(t,pos+i,end);i=end-pos-1;continue;}}
            out.append(Character.isWhitespace(read)?' ':real);
        }
        return out.toString();
    }

    void context(int pos,String s,String cmd,String name,Guards.Note note,String prefix,boolean body){
        boolean opens=s.endsWith("{"),closes=s.startsWith("}"),loop=opens&&(cmd.equals("foreach")||cmd.equals("forvalues")||s.startsWith("wh"));
        boolean captured=Checks.captured(prefix.toLowerCase(Locale.ROOT));
        if(cmd.equals("program")||cmd.equals("end")){holds.clear();only=unique=null;collected.clear();}
        if(loop){only=unique=null;holds.clear();}
        seed(pos,cmd,name,s,note,prefix,body);
        if(cmd.equals("scalar")||cmd.equals("local")||cmd.equals("global")||cmd.equals("replace"))
            Results.displaced(check);
        if(cmd.equals("generate")||cmd.equals("replace"))Moments.calendar(check,pos,note,adjacentDates);
        if(!body)values(pos,s,cmd,note,captured,opens||closes);
        if(closes)leave();
        sorting.visit(pos,s,cmd,note,prefix,body,loop);
        keeps(s,cmd,note,captured);
        collected.visit(pos,s,cmd,depths);
        codes(pos,s,cmd,note);
        graphs.visit(pos,s,cmd,depths);
        blocks(pos,s,cmd,opens,loop);
    }

    /** "replace x = x" leaves every value as it is. */
    void independent(int pos,String s,String cmd,Guards.Note note){
        if(!cmd.equals("replace"))return;
        var a=note.written();if(a==null||!a.value.startsWith(a.target))return;
        String rest=a.value.substring(a.target.length());
        if(!rest.isBlank()&&!(Character.isWhitespace(rest.charAt(0))&&Rx.matches(rest.strip(),"(?s)(?:if|in)\\b.*")))return;
        check.warn(pos+a.from,pos+a.from+a.target.length(),"NOCHANGE","This replace changes nothing",a.target+" is set to its own value"+(rest.isBlank()?"":", also where the condition is true")+
            ". If the other observations should become missing or get another value, write that value and the condition for them.","");
    }

    private static final String ONE_VARIANCE="Specify one variance estimator. For clustered errors, replace the placeholder groupvar in vce(cluster groupvar) with the name of your cluster ID variable.";
    private static final Pattern VCE_KIND=Pattern.compile("\\s*+([a-zA-Z]++)(?=[\\s,)])");
    private static final Pattern CLUSTER_NAME=Pattern.compile("\\s*+([a-zA-Z_]\\w{0,31}+)\\s*+\\)");
    private static String groupName(String options,int from){
        Matcher name=CLUSTER_NAME.matcher(options).region(from,options.length());
        return name.lookingAt()?name.group(1):null;
    }
    /** Options here already have quoted text and comments masked. Only
     * top-level variance options compete. For example, a cluster variable
     * named robust inside vce() is not a second estimator. */
    static String varianceIssue(String options,String cmd){
        boolean regress=cmd.equals("regress"),tobit=cmd.equals("tobit");
        if(!tobit&&options.indexOf('v')<0&&options.indexOf('V')<0)return null;
        int depth=0;
        boolean robust=false,cluster=false;
        String kind=null,group=null,legacyGroup=null;
        for(int i=0;i<options.length();){
            char c=options.charAt(i++);
            if(c=='('){depth++;continue;}
            if(c==')'){if(depth==0)return null;depth--;continue;}
            if(depth!=0||!word(c))continue;
            int begin=i-1;
            while(i<options.length()&&word(options.charAt(i)))i++;
            if(begin>0&&!Character.isWhitespace(options.charAt(begin-1))&&options.charAt(begin-1)!=')')continue;
            int next=i;while(next<options.length()&&Character.isWhitespace(options.charAt(next)))next++;
            boolean argument=next<options.length()&&options.charAt(next)=='(';
            String option=options.substring(begin,i).toLowerCase(Locale.ROOT);
            if(argument&&option.equals("vce")){
                if(kind!=null)return ONE_VARIANCE;
                Matcher type=VCE_KIND.matcher(options).region(next+1,options.length());
                kind=type.lookingAt()?type.group(1).toLowerCase(Locale.ROOT):"";
                if(kind.equals("cluster"))group=groupName(options,type.end());
            }else if(argument&&(option.equals("cluster")||regress&&option.length()>=2&&"cluster".startsWith(option))){
                legacyGroup=!cluster&&option.equals("cluster")?groupName(options,next+1):null;
                cluster=true;
            }else if(!argument&&(option.equals("robust")||regress&&"robust".startsWith(option))
                &&(i==options.length()||Character.isWhitespace(options.charAt(i))))robust=true;
        }
        if(tobit&&(robust||cluster))return "tobit does not accept robust or cluster() as separate options. Use vce(robust) for robust errors. "
            +"For clustered errors, replace the placeholder groupvar in vce(cluster groupvar) with your cluster ID variable.";
        if(kind==null||kind.isEmpty())return null;
        // glm permits robust with either of these explicit estimators.
        if(robust&&!cmd.equals("glm")&&(regress||kind.equals("robust")||kind.equals("cluster")))return ONE_VARIANCE;
        boolean clustered=kind.length()>=2&&"cluster".startsWith(kind);
        if(cluster&&(kind.equals("robust")||regress&&!clustered))return ONE_VARIANCE;
        // Equal names are allowed. A shorter name may abbreviate the longer one.
        if(group!=null&&legacyGroup!=null&&!group.startsWith(legacyGroup)&&!legacyGroup.startsWith(group))
            return "The cluster() and vce() options name different variables. Check which variable identifies your clusters and specify it once.";
        return null;
    }
    // Random numbers
    private boolean seeded,told,ownData;
    private ProjectCommands.LocalSeeds localSeeds;
    private int skippedDepth,conditionalDepth,uncertainLoop,loopCount;
    private boolean loopSeed;
    private static final Pattern INITIAL=Pattern.compile("(?i)clear(?:\\s+all)?|set?\\s+obs\\s+\\S+"),
        MATA_BLOCK=Pattern.compile("(?i)^(?:"+Checks.SIMPLE_PREFIX+"\\h++)*+mata\\b"),
        MATA_SEED=Pattern.compile("(?m)^\\h*+(?:mata\\h*+:\\h*+)?rseed\\h*+\\(");
    /** The do-files that this one has run so far. One of them can set the seed. */
    private final Set<String> ran=new LinkedHashSet<>();
    /** A note, a label or a title can also mention runiform(). */
    private static final Set<String> DRAWN=Set.of("generate","replace","egen","scalar","matrix","drop","keep","count","local","global","if","else");
    private void seed(int pos,String cmd,String name,String s,Guards.Note note,String prefix,boolean body){
        if(seeded||told||skippedDepth!=0)return;
        boolean one=(cmd.equals("if")||cmd.equals("else"))&&!s.endsWith("{");
        if(one&&(ProjectCommands.disabled(s)||cmd.equals("else")&&trueBranch(chain)))return;
        if(localSeeds==null&&cmd.equals("program"))localSeeds=new ProjectCommands.LocalSeeds();
        if(body&&localSeeds==null)return;
        Effect effect=one&&ProjectCommands.setsSeed(s)?Effect.SEED:effect(cmd,name,s,note,prefix);
        // A setter in an unresolved loop protects direct draws there without
        // assuming the loop ran before a later, unconditional call.
        if(uncertainLoop!=0){
            if(!body&&effect==Effect.SEED)loopSeed=true;
            if(body||loopSeed||effect!=Effect.DRAW)return;
        }
        boolean certain=conditionalDepth==0&&(!one||ProjectCommands.enabled(s)||cmd.equals("else")&&falseBranch(chain));
        if(loopCount>0&&certain&&(cmd.equals("continue")||cmd.equals("exit")||one&&ProjectCommands.transfers(s))){
            int depth=depths.size();
            for(Block b:depths){
                if(b.loop){skippedDepth=depth;break;}
                depth--;
            }
        }
        if(localSeeds!=null){
            if(loopCount>0&&!certain&&effect==Effect.NONE)return;
            localSeeds.statement(s,cmd,name,body,certain,effect==Effect.SEED,one,body&&effect==Effect.DRAW?doc.line(pos):0);
        }
        if(body)return;
        if((cmd.equals("clear")||cmd.equals("set"))&&INITIAL.matcher(s).matches()&&!Checks.captured(prefix))ownData=true;
        if(effect==Effect.SEED){seeded=true;return;}
        if(one||cmd.equals("do")||cmd.equals("run")||cmd.equals("include"))ran.addAll(ProjectCommands.runs(code(doc,pos,s)));
        if(localSeeds!=null){
            int line=localSeeds.firstDraw(check);
            if(line>0){drawNote(pos+localSeeds.offset,localSeeds.length,line);return;}
        }
        if(effect==Effect.DRAW)drawNote(pos,name.length(),0);
    }
    private enum Effect { NONE, SEED, DRAW }
    private Effect effect(String cmd,String name,String s,Guards.Note note,String prefix){
        if((cmd.equals("set")||name.equals("se"))&&SEEDS.matcher(s).find()||cmd.equals("mata")&&MATA_SEED.matcher(s).find())return Effect.SEED;
        // The survey bootstrap uses weights that are in the data already.
        boolean survey=prefix.contains("svy")||name.startsWith("svy"),repeats=!survey&&(prefix.contains("bootstrap")||prefix.contains("bs")||prefix.contains("simulate")||prefix.contains("permute"))&&REPEATED.matcher(prefix).find();
        boolean draws=DRAWS.contains(name)||name.equals("mi")&&Rx.matches(s,"(?s)mi\\s+imp.*")||!survey&&s.contains("vce")&&REPEATS.matcher(s).find();
        if(!repeats&&!draws&&!(DRAWN.contains(cmd)&&note.random()))return Effect.NONE;
        // The option fixes what comes later as well.
        if(repeats&&SEEDED.matcher(prefix).find()||draws&&SEEDED.matcher(s).find())return Effect.SEED;
        // A macro among the options can hold seed().
        if(repeats&&open(prefix)||draws&&(open(s)||INNER.matcher(s).find()))return Effect.SEED;
        return cmd.equals("generate")&&thrown(s)?Effect.NONE:Effect.DRAW;
    }
    private void drawNote(int pos,int length,int line){
        told=true;
        if(line==0&&localSeeds!=null&&localSeeds.invoked(check))return;
        if(check.ado()||ran.stream().anyMatch(check::seedsIn))return;
        // An executed local draw has a known call site, even when the program
        // itself prepares the data. Only a seed on its caller's path counts.
        if((ownData||line>0)?check.driverSeeded():check.seededBefore())return;
        check.note(pos,pos+Math.max(1,length),"SEED","These draws inherit the random state",
            (line>0?"This call can reach a random draw on line "+line+". ":"")+"Keep the driver's seed if it owns this sequence. For a reproducible stand-alone run, set the seed once before the first draw. "+
            "Record the starting state and draw order. Earlier draws can change the result. Avoid reseeding each helper.","");
    }
    private static final Pattern INTO=Pattern.compile("(?i)^g\\w*\\s+(?:(?:byte|int|long|float|double)\\s+)?([\\w`']+)\\s*=");
    private static final Set<String> QUIET=Set.of("generate","replace","egen","local","global","scalar","tempvar","tempname","label","rename","drop");
    /** The variable is dropped again before any line reads it, so no result depends on these numbers. */
    private boolean thrown(String s){
        Matcher m=INTO.matcher(s);if(!m.find())return false;
        String v=m.group(1);List<Checks.Item> all=check.items();
        for(int i=check.at()+1;i<all.size()&&i<check.at()+40;i++){
            Checks.Item x=all.get(i);if(x.foreign)return false;
            String c=x.syntax().command;if(!QUIET.contains(c)||x.syntax().skip>0)return false;
            for(int k=x.key.indexOf(v);k>=0;k=x.key.indexOf(v,k+1))
                if((k==0||!word(x.key.charAt(k-1)))&&(k+v.length()==x.key.length()||!word(x.key.charAt(k+v.length()))))return c.equals("drop")&&x.key.indexOf(" if ")<0&&x.key.indexOf(" in ")<0;
            if(c.equals("drop")&&x.key.indexOf('*')>=0)return false;
        }
        return false;
    }
    private static boolean word(char c){return Character.isLetterOrDigit(c)||c=='_';}
    /** vce(bootstrap, `opts') */
    private static final Pattern INNER=Pattern.compile("\\bvce\\s*\\([^(),]*+,(?:[^()`$]|\\([^()]*+\\))*+[`$]");
    private static boolean open(String s){
        // The first comma outside brackets starts the options.
        int depth=0;boolean options=false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);if(c=='(')depth++;else if(c==')')depth--;else if(depth==0)if(c==',')options=true;else if(options&&(c=='`'||c=='$'))return true;
        }
        return false;
    }

    // The values that a variable can have
    private static final class Held {final int line;final boolean exact;final Set<String> values=new LinkedHashSet<>();Held(int line,boolean exact){this.line=line;this.exact=exact;}}
    private final Map<String,Held> holds=new HashMap<>();
    private String constant(int pos,Expression e){
        if(e==null)return null;
        String c=conditions.constant(pos,e);if(c!=null)return c;
        double v=number(e);return Double.isNaN(v)||Double.isInfinite(v)?null:"#"+(v+0.0);
    }
    private static double number(Expression e){
        switch(e.kind){
            case NUMBER:try{return Double.parseDouble(e.text);}catch(NumberFormatException x){return Double.NaN;}
            case NEGATE:return -number(e.parts.get(0));
            case PRODUCT:return e.parts.size()==2?number(e.parts.get(0))*number(e.parts.get(1)):Double.NaN;
            case QUOTIENT:return e.parts.size()==2?number(e.parts.get(0))/number(e.parts.get(1)):Double.NaN;
            default:return Double.NaN;
        }
    }
    private static final Pattern RANGE=Pattern.compile("\\w\\s*-\\s*[a-zA-Z_]");
    private void values(int pos,String s,String cmd,Guards.Note note,boolean captured,boolean brace){
        boolean gen=cmd.equals("generate"),replace=cmd.equals("replace");
        if(holds.isEmpty()&&!gen||brace&&!replace&&!gen)return;
        if(!holds.isEmpty()&&(gen||replace)){var a=note.assign();if(a!=null&&a.where()!=null)never(pos,pos+a.from+a.at(),a.where());}
        else if(cmd.equals("drop")||cmd.equals("keep"))for(Expression e:note.tests())never(pos,pos,e);
        if(gen){
            var a=note.assign();if(a==null)return;
            holds.remove(a.target);
            String c=captured||!depths.isEmpty()?null:constant(pos+a.from,a.result());
            boolean exact=!a.type.isEmpty()&&!a.type.equals("float");
            if(c==null||holds.size()>400||!fits(a.type,c)||!exact&&rounded(c))return;
            Held h=new Held(doc.line(pos),exact);h.values.add(c);if(a.some())h.values.add(c.startsWith("\"")?"\"":"#.");
            holds.put(a.target,h);return;
        }
        if(replace){
            var a=note.assign();if(a==null){holds.clear();return;}
            Held h=holds.get(a.target);
            if(h==null){
                // Stata takes a short form of a name when no variable has it in full.
                if(!conditions.made(a.target))holds.keySet().removeIf(v->v.startsWith(a.target));
                return;
            }
            String c=constant(pos+a.from,a.result());
            if(c==null||h.values.size()>60||!h.exact&&rounded(c))holds.remove(a.target);else h.values.add(c);
            return;
        }
        if(cmd.equals("egen")){var a=note.assign();if(a!=null)holds.remove(a.target);return;}
        boolean rows=(cmd.equals("drop")||cmd.equals("keep"))&&Rx.matches(s,"(?s)(?:drop|keep)\\s+(?:if\\b|in\\b).*");
        if(rows||Conditions.QUIET.contains(cmd)&&!cmd.equals("keep"))return;
        int end=s.length();for(char c:new char[]{'(',','}){int i=s.indexOf(c);if(i>=0&&i<end)end=i;}
        String list=s.substring(0,end);
        if(cmd.equals("tabulate")&&note.made().isEmpty())return;
        if(!Conditions.NAMING.contains(cmd)&&!cmd.equals("keep")||s.indexOf('`')>=0||s.indexOf('$')>=0||Sorting.MARK.matcher(s).find()||RANGE.matcher(list).find()){holds.clear();return;}
        List<String> words=Conditions.words(s);
        if(cmd.equals("keep")){holds.keySet().removeIf(v->words.stream().skip(1).noneMatch(v::startsWith));return;}
        if(words.contains("_all")){holds.clear();return;}
        for(String w:cmd.equals("tabulate")?List.of(note.made()):words)holds.keySet().removeIf(v->v.startsWith(w));
    }
    /** A float keeps about seven digits, so 20230501 becomes 20230500. */
    private static boolean rounded(String c){
        if(c.charAt(0)!='#'||c.startsWith("#."))return false;
        double v=Double.parseDouble(c.substring(1));return v==Math.rint(v)&&(float)v!=v;
    }
    /** A whole-number type cuts 0.5 to 0, and str1 cuts "ab" to "a". A byte holds whole numbers up to 100. */
    private static boolean fits(String type,String c){
        if(type.isEmpty()||type.equals("double")||type.equals("float"))return true;
        double most=type.equals("byte")?100:type.equals("int")?32740:type.equals("long")?2147483620:-1;
        if(most<0||c.charAt(0)!='#')return false;
        try{double v=Double.parseDouble(c.substring(1));return v==Math.rint(v)&&Math.abs(v)<=most;}
        catch(NumberFormatException x){return true;}
    }
    private void never(int pos,int base,Expression where){
        List<Expression> all=new ArrayList<>();Conditions.flat(where,Expression.Kind.AND,all);
        for(Expression e:all){
            Expression x=null;List<Expression> wanted=null;
            if(e.kind==Expression.Kind.COMPARE&&e.text.equals("==")){
                boolean first=e.parts.get(0).kind==Expression.Kind.NAME;
                x=e.parts.get(first?0:1);wanted=List.of(e.parts.get(first?1:0));
            }else if(e.kind==Expression.Kind.CALL&&e.text.equals("inlist")&&e.parts.size()>1){x=e.parts.get(0);wanted=e.parts.subList(1,e.parts.size());}
            Held h=x==null||x.kind!=Expression.Kind.NAME?null:holds.get(x.text);if(h==null)continue;
            Set<String> values=new LinkedHashSet<>();boolean open=false;
            for(Expression w:wanted){String c=constant(base,w);if(c==null||c.equals("\"")||c.startsWith("#.")||h.values.contains(c)||c.charAt(0)!=h.values.iterator().next().charAt(0)){open=true;break;}values.add(c);}
            if(open)continue;
            check.warn(base+e.from,conditions.end(base,e),"NEVER","This is never true",x.text+" is never "+Conditions.show(values,"or")+" here. Line "+h.line+" creates it, and the lines up to this one only give it "+Conditions.show(h.values,"or")+". Check which variable was meant.","");
            return;
        }
    }

    // What duplicates drop can still remove
    /** The data hold no other variables than these. */
    private Set<String> only;
    /** No two observations agree on these. */
    private Set<String> unique;
    /** Records that agree on the variables named here are the same in all others, or there are none. */
    boolean same(String s){
        if(only==null&&unique==null)return false;
        int comma=s.indexOf(',');String[] words=Rx.split((comma<0?s:s.substring(0,comma)),"\\s+");if(words.length<3)return false;
        Set<String> named=new HashSet<>(Arrays.asList(words).subList(2,words.length));
        return only!=null&&named.containsAll(only)||unique!=null&&named.containsAll(unique);
    }
    private static Set<String> set(String names){List<String> out=Sorting.names(names);return out==null?null:new HashSet<>(out);}
    private void keeps(String s,String cmd,Guards.Note note,boolean captured){
        if(cmd.equals("collapse")){Matcher m=Guards.option(OPTION_BY,s);only=null;unique=!captured&&m.lookingAt()?set(m.group(1)):null;return;}
        if(cmd.equals("use")){int u=s.indexOf(" using ");unique=null;only=u>4&&!captured&&Rx.matches(s.substring(0,u),"use(?:\\s++[A-Za-z_]\\w*+)++")&&!Rx.matches(s,"(?s)use\\s+(?:if|in)\\b.*")?set(Rx.replaceAll(s.substring(4,u),"\\s(?:if|in)\\s.*","")):null;return;}
        if(only==null&&unique==null&&!cmd.equals("keep")||cmd.equals("duplicates")||cmd.isEmpty()||(cmd.equals("if")||cmd.equals("else"))&&s.endsWith("{"))return;
        boolean plain=s.indexOf('`')<0&&s.indexOf('$')<0&&!Sorting.MARK.matcher(s).find();
        String[] words=Rx.split(s,"\\s+");boolean rows=words.length>1&&(words[1].startsWith("if")||words[1].equals("in"));
        if(cmd.equals("keep")||cmd.equals("drop")){
            if(rows)return;
            Set<String> named=new HashSet<>(Arrays.asList(words).subList(Math.min(1,words.length),words.length));boolean sure=plain&&!captured&&!named.isEmpty();
            if(cmd.equals("keep")){only=sure?named:null;if(unique!=null&&(!sure||!named.containsAll(unique)))unique=null;}
            else{if(only!=null)if(sure)only.removeAll(named);else only=null;if(unique!=null&&(!sure||named.stream().anyMatch(unique::contains)))unique=null;}
            return;
        }
        if(cmd.equals("generate")||cmd.equals("egen")){var a=note.assign();if(a==null)only=null;else if(only!=null)only.add(a.target);return;}
        if(cmd.equals("replace")){var a=note.assign();if(unique!=null&&(a==null||unique.contains(a.target)))unique=null;return;}
        if(cmd.equals("rename")&&plain&&!captured&&words.length==3){
            for(Set<String> x:Arrays.asList(only,unique))if(x!=null&&x.remove(words[1]))x.add(words[2]);
            return;
        }
        if(!Conditions.QUIET.contains(cmd))only=unique=null;
    }

    // encode with a label that has its codes already
    private final Set<String> labels=new HashSet<>();private Set<String> stored;
    /** Every word in the lines above. */
    private final Set<String> words=new HashSet<>();private int heard;
    /** Some line above names this variable. It can have checked the texts, or it can have written them. */
    private boolean named(String v){
        for(;heard<check.at();heard++){
            Checks.Item x=check.items().get(heard);
            for(Matcher w=WORDS.matcher(doc.text).region(x.pos,Math.min(doc.text.length(),x.pos+x.key.length()));w.find();)words.add(w.group());
        }
        return words.contains(v);
    }
    private void codes(int pos,String s,String cmd,Guards.Note note){
        if(s.startsWith("la")){
            Matcher m=LABEL.matcher(s);
            if(m.find()){
                String label=m.group(1);defined.add(label);
                // label define lb `i' "`m'" lists what the file finds in the data.
                if(ACTIVE.matcher(code(doc,pos,s).substring(m.end())).find())labels.remove(label);else labels.add(label);
                return;
            }
            m=DESCRIBES.matcher(s);if(m.find()){described.add(new Described(pos,pos+m.end(2),m.group(1),m.group(2)));return;}
            m=LABEL_DROP.matcher(s);if(m.find())if(m.group(1).contains("_all"))labels.clear();else labels.removeAll(Arrays.asList(Rx.split(m.group(1),"\\s+")));
            return;
        }
        if(LOADS.contains(cmd))labels.clear();
        else if(cmd.equals("preserve"))stored=new HashSet<>(labels);
        else if(cmd.equals("restore")&&stored!=null){labels.clear();labels.addAll(stored);}
        if(!cmd.equals("encode")||labels.isEmpty()||SOME.matcher(s).find())return;
        Matcher g=Guards.option(MADE,s),l=Guards.option(CODES,s);String[] w=Rx.split(s,"[\\s,]+",3);String text=w.length>1?w[1]:"";
        // Without the option, the label has the name of the new variable.
        boolean own=!l.lookingAt();if(own&&!g.lookingAt())return;
        Matcher at=own?g:l;String label=at.group(1);
        if(!labels.contains(label)||Conditions.macro(text)||Guards.option(FIXED,s).lookingAt()||!check.origin.raw(text)||named(text))return;
        check.note(pos+at.start(1),pos+at.end(1),"NOEXTEND","A new spelling gets a new code",
            "If the text variable has a value that "+label+" does not list, encode adds a code for it without a message. With the option noextend, Stata stops and tells you.","");
    }

    // label variable with the name of a value label
    private static final Pattern DESCRIBES=Pattern.compile("^la(?:b|be|bel)?\\s+var(?:i|ia|iab|iabl|iable)?\\s+([\\w`'$]+)\\s+([A-Za-z_]\\w*)\\s*$"),ATTACHES=Pattern.compile("^la(?:b|be|bel)?\\s+val(?:u|ue|ues)?\\s+([^,]+)");
    private static final class Described {
        final int at,end;final String variable,text;
        Described(int at,int end,String variable,String text){this.at=at;this.end=end;this.variable=variable;this.text=text;}
    }
    private final List<Described> described=new ArrayList<>();private final Set<String> defined=new HashSet<>();
    /** At the end of the file: "label var x NAME" was typed for "label values x NAME" when nothing else uses the label. */
    void finish(List<Finding> findings){
        Moments.combine(adjacentDates,findings);
        Map<String,List<Described>> open=new LinkedHashMap<>();
        for(Described d:described)if(defined.contains(d.text))open.computeIfAbsent(d.text,k->new ArrayList<>()).add(d);
        boolean[] first=new boolean[128];for(String name:open.keySet())first[name.charAt(0)]=true;
        for(Checks.Item item:check.items()){if(open.isEmpty())return;use(item,open,first);}
        for(List<Described> list:open.values())for(Described d:list){
            // A whole command can replace only the corresponding command body.
            // Preserve a prefix and trailing comment. Never swallow a continuation.
            String raw=doc.text.substring(d.at,d.end);
            String attach="label values "+d.variable+" "+d.text;
            boolean plain=raw.indexOf('\n')<0&&raw.indexOf('\r')<0&&DESCRIBES.matcher(raw).matches();
            check.warn(plain?d.at:d.end-d.text.length(),d.end,"LABELVAR","The description is the name of a value label",
                "label variable stores "+d.text+" as the description of "+d.variable+". If you meant to attach the value label, use "+attach+
                ". Keep the original command too if you need both.",plain?attach:"");
        }
    }
    private static final Pattern WORDS=Pattern.compile("\\w+"),JOINED=Pattern.compile("^\\w+\\s+(?:\\w+\\s+)?\\w+:(\\w+)\\s*="),NAMED=Pattern.compile(",.*\\b(?:lname\\s*\\(\\s*(\\w+)|l(?:a|ab|abe|abel)?\\b(?!\\s*\\())");
    private static boolean letter(char c){return c>='a'&&c<='z'||c>='A'&&c<='Z'||c>='0'&&c<='9'||c=='_';}
    /** One of the first words can stand for this variable. */
    private static boolean names(String[] w,String[][] ends,String variable){
        boolean macro=Conditions.macro(variable);
        for(int k=0;k<ends.length;k++)if(w[k].equals(variable)||(macro?Conditions.may(w[k],variable):ends[k]!=null&&Conditions.fits(ends[k],variable)))return true;
        return false;
    }
    /** Take the labels out that this statement attaches or may pass on. first holds the letters they start with. */
    private void use(Checks.Item item,Map<String,List<Described>> open,boolean[] first){
        if(item.foreign){for(Matcher w=WORDS.matcher(item.key);w.find();)open.remove(w.group());return;}
        Checks.Parsed p=item.syntax();String s=p.body;
        boolean label=s.startsWith("la");Matcher m=label?ATTACHES.matcher(s):null;
        if(label&&m.find()){
            String[] w=Rx.split(m.group(1).strip(),"\\s+");String last=w[w.length-1];open.remove(last);
            if(w.length>1&&Conditions.macro(last)){
                String[] ends=Conditions.ends(last);String[][] of=new String[w.length-1][];boolean any=false;
                for(int k=0;k<of.length;k++){any|=Rx.matches(w[k],".*[*?~-].*|_all");of[k]=Conditions.macro(w[k])?Conditions.ends(w[k]):null;}
                boolean all=any;
                for(var i=open.entrySet().iterator();i.hasNext();){
                    var e=i.next();if(!Conditions.fits(ends,e.getKey()))continue;
                    e.getValue().removeIf(d->all||names(w,of,d.variable));
                    if(e.getValue().isEmpty())i.remove();
                }
            }
            return;
        }
        if(label&&(LABEL.matcher(s).find()||LABEL_DROP.matcher(s).find()||DESCRIBES.matcher(s).find()))return;
        // gen x:lb = 1, encode s, gen(x) and egen x = group(y), label attach a label without the option label().
        if(s.indexOf(':')>0){m=JOINED.matcher(s);if(m.find())open.remove(m.group(1));}
        if(p.command.equals("egen")){m=Guards.option(NAMED,s);var a=p.note.assign();if(m.lookingAt())open.remove(m.group(1)!=null?m.group(1):a==null?"":a.target);}
        boolean options=s.indexOf(',')>=0;m=options?Guards.option(CODES,s):null;
        if(p.command.equals("encode")&&!(options&&m.lookingAt()))open.remove(p.note.made());
        if(options&&m.lookingAt()){String codes=m.group(1);open.remove(codes);if(p.command.equals("encode")||p.command.equals("recode")){String[] ends=Conditions.ends(codes);open.keySet().removeIf(t->t.equals(codes)||Conditions.macro(codes)&&Conditions.fits(ends,t));}}
        // A label often has the name of its variable. Then only a command that nothing here describes could attach it.
        boolean foreign=check.foreign(p.command);
        String t=code(doc,item.pos,item.key);
        for(int i=0;i<t.length();){
            if(!letter(t.charAt(i))){i++;continue;}
            int from=i;while(i<t.length()&&letter(t.charAt(i)))i++;
            if(!first[t.charAt(from)])continue;
            String name=t.substring(from,i);List<Described> list=open.get(name);if(list==null)continue;
            list.removeIf(d->foreign||!d.text.equals(d.variable));if(list.isEmpty())open.remove(name);
        }
    }

    // if and else
    static final class Block {
        final int at,head;final boolean loop;final List<int[]> chain;final Sorting.State sorted;
        /** The line that opens it. For an else without a condition, chain holds the branches before it. */
        final String header;final boolean last;final int item;
        Block(int at,int head,boolean loop,List<int[]> chain,Sorting.State sorted,String header,boolean last,int item){this.at=at;this.head=head;this.loop=loop;this.chain=chain;this.sorted=sorted;this.header=header;this.last=last;this.item=item;}
    }
    private final Deque<Block> depths=new ArrayDeque<>();private List<int[]> chain;
    private void leave(){
        chain=null;if(depths.isEmpty())return;
        if(skippedDepth==depths.size())skippedDepth=0;
        if(conditionalDepth==depths.size())conditionalDepth=0;
        if(uncertainLoop==depths.size()){uncertainLoop=0;loopSeed=false;}
        Block b=depths.pop();
        if(b.loop){loopCount--;only=unique=null;}
        if(b.chain==null)return;
        // These lines run only in some cases, and the lines after else only in the others.
        only=unique=null;sorting.leave(b.sorted);collected.leave(b.at);
        chain=new ArrayList<>(b.chain);chain.add(new int[]{b.item+1,check.at()});
        if(!b.last)return;
        boolean equal=chain.size()>1;String first=text(chain.get(0));
        for(int i=1;i<chain.size()&&equal;i++)equal=!first.isEmpty()&&first.equals(text(chain.get(i)));
        if(equal)check.warn(b.head,b.head+4,"SAMECODE","if and else run the same code","The lines after if on line "+check.items().get(chain.get(0)[0]-1).line+" and after else are the same, so the condition changes nothing. Check what should differ, or keep the code once without the condition.","");
        chain=null;
    }
    private boolean trueBranch(List<int[]> branches){
        if(branches==null||branches.isEmpty())return false;
        String header=check.items().get(branches.get(0)[0]-1).syntax().body;
        return ProjectCommands.enabled(header);
    }
    private boolean falseBranch(List<int[]> branches){
        return branches!=null&&branches.size()==1&&ProjectCommands.disabled(check.items().get(branches.get(0)[0]-1).syntax().body);
    }
    private void blocks(int pos,String s,String cmd,boolean opens,boolean loop){
        List<int[]> branches=chain;if(!s.startsWith("}"))chain=null;
        if(!opens)return;
        int at=pos+s.length();boolean first=cmd.equals("if"),next=cmd.equals("else")&&branches!=null;
        depths.push(new Block(at,pos,loop,first?List.of():next?branches:null,sorting.mark(),loop?Rx.replaceAll(code(doc,pos,s),"\\s+"," "):"",next&&Rx.matches(s,"(?s)else\\s*\\{"),check.at()));
        // Neither a setter nor a draw in an explicitly disabled block runs.
        ProjectCommands.Trip trip=loop?ProjectCommands.trip(depths.peek().header):ProjectCommands.Trip.UNKNOWN;
        if(loop)loopCount++;
        if(skippedDepth==0&&(trip==ProjectCommands.Trip.EMPTY||(first||loop)&&ProjectCommands.disabled(s)||next&&trueBranch(branches)))skippedDepth=depths.size();
        if(conditionalDepth==0&&!(trip==ProjectCommands.Trip.ENTERS||first&&ProjectCommands.enabled(s)||next&&falseBranch(branches)&&depths.peek().last))conditionalDepth=depths.size();
        if(uncertainLoop==0&&loop&&trip==ProjectCommands.Trip.UNKNOWN)uncertainLoop=depths.size();
    }
    /** The statements of a block, with single spaces. Empty when nothing in it runs, or when it holds code in another language. */
    private String text(int[] range){
        StringBuilder out=new StringBuilder();
        for(int i=range[0];i<range[1];i++){
            Checks.Item x=check.items().get(i);if(x.foreign)return "";
            String t=x.key;
            for(int k=0;k<t.length();k++){
                char read=t.charAt(k),real=doc.text.charAt(x.pos+k);
                if(read=='~'&&(real=='"'||real=='`')){
                    // A string that goes on over several lines cannot be compared.
                    int end=Conditions.close(doc,x.pos+k);if(end<0)return "";
                    out.append(doc.text,x.pos+k,end);k=end-x.pos-1;continue;
                }
                if(!Character.isWhitespace(read))out.append(real);else if(out.length()>0&&out.charAt(out.length()-1)!=' ')out.append(' ');
            }
            out.append('\n');
        }
        return out.toString();
    }
}
