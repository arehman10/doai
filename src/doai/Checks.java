package doai;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.regex.*;
import static doai.Finding.Level.*;
import static doai.Library.lower;

/** Whole-document lexical pass with exact source ranges. Never expand macros or execute code. */
final class Checks {
    private static Pattern rx(String r){return Pattern.compile(r,Pattern.CASE_INSENSITIVE);}
    private static final String NAME="[a-z_]\\w*",TYPE="(?:(?:str(?:\\d+|L)|double|long|float|int|byte)\\s+)?";
    static final String SIMPLE_PREFIX="(?:cap(?:t(?:u(?:r(?:e)?)?)?)?|qui(?:e(?:t(?:l(?:y)?)?)?)?|n(?:o(?:i(?:s(?:i(?:l(?:y)?)?)?)?)?)?)";
    private static final Pattern PREFIX=rx("(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++)|(?:by(?:s(?:o(?:r(?:t)?)?)?)?|svy|frame|vers(?:i(?:on?)?)?|bootstrap|statsby|xi)\\b[^:]*+:\\s*)");
    private static final Pattern DELIMIT=rx("#\\s*d(?:e(?:l(?:i(?:m(?:i(?:t)?)?)?)?)?)?\\s*(;|cr)\\s*(//.*)?");
    private static final Pattern VERSION=rx("^vers(?:i(?:on?)?)?\\s+([0-9]{1,2})(?:\\.\\d+)?(?:\\s*,[^,]*)?$");
    private static final Pattern FOREIGN=rx("^(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+(?:(?:mata\\s*:?\\s*(?:/\\*(?:(?!\\*/).)*\\*/\\s*)*|(?:python|java)\\s*:?\\s*);?\\s*(//(?!/).*)?$|inp(?:u(?:t)?)?\\b(?:[\\p{L}\\p{M}\\p{N}_\\s]*+(?<=\\s)(//.*))?)");
    /** mata { on a line of its own goes on to the matching brace. mata: { is an error in Stata. */
    private static final Pattern MATA=rx("^(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+mata\\s*\\{\\s*(//(?!/).*)?$");
    /** Free text after note:, and after the name of a macro up to a number, as in 5" pipe. A quote after a list, as in loc x price mpg", is a mistake. */
    private static final Pattern FREE=rx("^\\s*+(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+(?:notes?(?:\\s++[\\w*]++)*+\\s*+:\\s*+\\S(?:.*\\S)?|(?:loc(?:al?)?|gl(?:o(?:b(?:al?)?)?)?)\\s++\\w++\\s++(?![=:])(?:.*\\s)?\\d[\\d.,/']*+)$");
    /** loc years 2010 2011": nothing but numbers. */
    private static final Pattern FIGURES=rx("^.*?\\b(?:loc|gl)\\w*+\\s++\\w++\\s++[\\d.,\\s]++$");
    private static final Pattern END=rx("\\s*end\\s*;?\\s*(?://.*)?");
    private static final Pattern WORD=rx("^("+NAME+"(?=\\s|$|[:;,])|(?:if|while|assert)(?=\\()|else(?=\\{))");
    static final Pattern ASSIGN=rx("^(\\w+)\\s+"+TYPE+"("+NAME+")(?::"+NAME+")?\\s*(==|=)\\s*(.*)");
    private static final Pattern MISSING_EQ=rx("^\\w+\\s+"+TYPE+NAME+"(?:\\s+[^=]+)?$");
    private static final Pattern COMPARE=rx("(?:\\b(?:if|while|assert)(?:\\s++|(?=\\())|[&|]\\s*+)\\(*+\\s*+((?:[a-z_]\\w*+(?:\\s*\\[[^]]*+])?|\\([^)]*+\\)|[a-z_]\\w*+\\([^)]*+\\)))\\s*+(=)(?!=)");
    private static final Pattern RIGHT=rx("\\s*+(?:[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)\\b|[a-z_]\\w*)");
    private static final Pattern RISK=Pattern.compile("(?<![\\w.$`])([a-zA-Z_]\\w*+)\\s*+(>=?)\\s*+(-?(?:\\d++(?:\\.\\d*+)?|\\.\\d++)(?:[Ee][+-]?\\d++)?)(?![\\w.])");
    static final Pattern NO_CHECK=rx("^(?:gl(?:o(?:ba?)?)?\\s++[\\w`'$]++\\s*+(?!=|if\\b|.*[A-Za-z_]\\w*\\()|char(?:a\\w*)?\\s|(?:local|loc|global|gl|macro|file\\s+write|shell|winexec|notes?|label\\s+(?:var|variable))\\b|!|#|(?:mata|python|java)\\s*:)");
    private static final Pattern CONTROL=rx("^(?:frame|dyngen|_byobs|foreach|forv(?:a(?:l(?:u(?:e(?:s)?)?)?)?)?|wh(?:i(?:le?)?)?|if|else|cap(?:ture)?|qui(?:etly)?|n(?:o(?:isily|i)?)?|nobreak|break|(?:no)?varabbrev)\\b");
    static final Pattern CONDITION=rx("(?:\\b(?:if|while|assert)|^(?:as(?:s(?:er?)?)?|wh(?:il?)?))(?:\\s+|(?=\\()|(?<=\\sif)(?=[!~]))");
    private static final Pattern RENAME=rx("rename\\s+("+NAME+")\\s+("+NAME+")");
    private static final Pattern PROGRAM=rx("^\\w+\\s+(?:de(?:f(?:i(?:n(?:e)?)?)?)?\\s+)?("+NAME+")"),PROGRAM_MACRO=rx("^\\w+\\s+(?:de(?:f(?:i(?:n(?:e)?)?)?)?\\s+)?(\\w*[`$][\\w`'$]*)\\s*(?:,|$)");
    private static final Pattern PROGRAM_DROP=rx("^\\w+\\s+dro(?:p)?\\s+("+NAME+")\\s*$");
    private static final Pattern CLEAR=rx("(?<!\\S)(clear[a-z_]\\w*)\\b");
    private static final Pattern OPERATOR=Pattern.compile("(?<![=!~<>])===(?!=)|=>|=<");
    private static final Pattern LIST_TEST=rx(":\\s*list\\s[^']*$");
    private static final Pattern END_OP=rx("(?:==|!=|>=|<=|~=|>|<|&|\\|)\\s*$");
    private static final Pattern EQ_INCOMPLETE=rx("\\sif\\s*$");
    private static final Pattern STYLE=Pattern.compile("(?:^|\\s)as\\s+([A-Za-z_]\\w*)(?=\\s|$|[,~])");
    private static final Pattern FOR_IN=rx("^forv\\w*\\s+("+NAME+")\\s+(in|of)\\b");
    private static final Pattern FOR_NAME=rx("^forv\\w*\\s+("+NAME+")\\s*=\\s*");
    private static final Pattern FOREACH=rx("^foreach\\s+\\S+\\s+(of|in)(?:\\s+|$)");
    private static final String NUM="[+-]?(?:[0-9]++(?:[.][0-9]*+)?|[.][0-9]++)(?:[Ee][+-]?[0-9]++)?";
    private static final Pattern SELECTOR=rx("(?:^(?:while|assert|if)|(?<=\\s)if)(?=\\s|\\()");
    private static final Pattern NUMBER_TEST=rx("(?:^|[&|])\\s*+\\(*+\\s*+("+NUM+")\\s*+(=)\\s*+[a-z_]\\w{0,31}+(?=\\s*+(?:$|[)&|{]|in\\b))");
    private static final Set<String> FILTERS=Set.of("if","else","while","assert","count","generate","replace","egen","drop","keep","summarize","list");
    private static final Pattern LITERAL=Pattern.compile(NUM);
    private static final Pattern RANGE=Pattern.compile(NUM+"(?:\\s*/\\s*|\\s*\\(\\s*"+NUM+"\\s*\\)\\s*|\\s+"+NUM+"(?:\\s*:\\s*|\\s+to\\s+))"+NUM);
    private static final Pattern NUM_CHARS=Pattern.compile("[0-9eE.,():/+= \\tothrug\\-]++");
    private static final Pattern MERGE=rx("^mer(?:ge?)?\\s+([m1]:[m1])\\b"),USING=rx("\\busing\\b"),NOGEN=rx("\\bnog(?:en(?:erate)?)?\\b");
    static final Pattern IND=rx("\\bgen(?:erate)?\\s*\\(\\s*("+NAME+")\\s*\\)");
    private static final Pattern DUP=rx("^dup(?:licates)?\\s++drop\\s++[^,]++,\\s*+force\\b");
    private static final Pattern OPT=rx("[\\[\\](),]|[a-z_]\\w*");
    private static final Pattern SUBCOMMAND=rx("^\\w+\\s+([a-z_]\\w*)");
    private static final Set<String> EXPRESSION=Set.of("generate","replace","egen","scalar","assert","display","count","keep","drop","if","else","while");
    private static final Set<String> MODIFIERS=Set.of("export","import","estat","mi","graph","putdocx","collect");
    private static final Set<String> LINEAR=Set.of("generate","replace","egen","drop","rename","merge","count","tabulate","summarize","list","regress","assert","display","sort","format","label","order","isid","codebook","describe","confirm","local","global","xtset","svyset");
    private static final Set<String> SKIP_OPTS=Set.of("display","foreach","forvalues","if","while","program","syntax","args");
    /** These accept the word if as an ordinary name, so a trailing if is complete. */
    private static final Set<String> IF_NAME=Set.of("syntax","args","gettoken","tempvar","tempname","tempfile","confirm","unab","token","tokenize");
    /** The text of a macro definition after a one-line if is not part of its condition. */
    private static final Pattern INLINE_TEXT=rx("\\s(?:local|loc|global|gl|display|di|macro)\\s");
    /** Stata accepts these short forms of exit. */
    private static final Set<String> EXIT=Set.of("e","ex","exi","exit");
    private static final Set<String> SPECIAL=Set.of("_n","_N","_rc","_pi","_b","_se","_cons","_merge","_mi_m","_st","_d");
    private static final Set<String> STYLES=new HashSet<>(List.of("text","txt"));
    private static final Set<String> EACH_TYPES=new HashSet<>();
    static {
        for(String w:List.of("result","error","input","green","yellow","red","white","blue","smcl")){
            for(int i=w.equals("result")?2:Set.of("error","input").contains(w)?3:1;i<=w.length();i++)STYLES.add(w.substring(0,i));
        }
        EACH_TYPES.add("any");
        for(String w:List.of("local","global","varlist","newlist","numlist"))
            for(int i=3;i<=w.length();i++)EACH_TYPES.add(w.substring(0,i));
    }
    final Library db;
    private final Document doc;
    private final Logic logic;
    private final LocalFlow order;
    final Guards guards;
    /** Which variables the file has made itself. */
    final Origin origin;
    final Conditions conditions;private final Silent silent;
    private final Repairs repairs;
    private Project.Reader project;
    private Set<String> option=Set.of();
    private Ignore ignore;
    private int ignored;
    /** What the rest of the project defines. It is read only when a name is not known otherwise. */
    private ProjectCommands near;
    private Boolean ado;
    boolean ado(){if(ado==null)ado=ProjectCommands.ado(doc);return ado;}
    private java.nio.file.Path home,own;
    private boolean live;
    private final Set<String> packageNotes=new HashSet<>();
    private final CommandChecks commands=new CommandChecks();
    private final ProgramUse use=new ProgramUse();
    private final List<Finding> out=new ArrayList<>();
    final Map<Integer,StorageCreation> storageCandidates=new HashMap<>();
    private int conditionWrite=-1;
    private Map<Finding,Integer> coveredWrites;
    /** Logic emits the conditional warning immediately after resolving this same byte write.
     * Keep its identity so a later repair or either suppression can still leave separate advice. */
    void storageInCondition(){conditionWrite=at;}
    boolean suppressedHere(String code){
        int pos=items.get(at).pos,line=doc.line(pos);
        return ignore.covers(line,pos-doc.lineStart(line)+1,code);
    }
    private final ArrayDeque<Integer> blocks=new ArrayDeque<>(),comments=new ArrayDeque<>();
    private final Set<String> programs=new HashSet<>();
    private final Set<Integer> frameBlocks=new HashSet<>();
    private final Map<String,Integer> defined=new HashMap<>();
    private int program=-1,continuation=-1,statementStart=-1,scanned,at;
    private final List<Item> items=new ArrayList<>();
    /** Set when names with letters such as é have stand-ins, with the statements as they were written. */
    private Accents plain;private List<Item> written;
    private boolean semi,foreign,multilineQuote,starComment,legacy,outerLegacy,versioned,oldVersion,ended;
    private final Set<Finding> inherited=Collections.newSetFromMap(new IdentityHashMap<>());
    private int nestedQuote,openingQuote=-1,starAt=-1;
    /** A line that starts with * goes on after ///, and a slash-star in it opens a comment as anywhere else. */
    private boolean starMore;
    private int opened=-1;
    /** Programs of this file as they are written. Stata tells Gen from gen. */
    private final Set<String> spelled=new HashSet<>();
    private Set<String> below;
    /** A line inside a comment that starts a command of its own. Plain sentences and options do not look like this. */
    private static final Pattern HIDDEN=rx("^\\s*+(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+(?:(?:g(?:en?)?(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?|egen|replace)\\s+"+TYPE+NAME+"\\s*=[^=]"
        +"|merge\\s+[1m]:[1m]\\s|(?:append|import\\s+\\w+)\\s+using\\s|collapse\\s*\\(|(?:use|save)\\s+[\"`$]|(?:drop|keep)\\s+if\\b.*(?:[=<>]|missing|inlist|inrange)|label\\s+(?:var\\w*|def\\w*|val\\w*)\\s+"+NAME+"\\s+[\"`\\w]"
        +"|(?:rename\\s+"+NAME+"\\s+"+NAME+"|(?:drop|sort|isid)\\s+\\w*[_\\d]\\w*+(?:\\s++"+NAME+"+)*+|reg(?:ress)?\\s+"+NAME+"\\s++[\\w. ]++(?:,.*+)?)\\s*+;?\\s*+$)");
    private final StringBuilder stmt=new StringBuilder();
    /** These run as they are written. graph.ado holds a program Graph, and Stata finds the file on a computer whose file names ignore capital letters. The names that start with _ are built in. */
    private static final Set<String> CAPITALS=Set.of("Graph","Spearman","Contrast","LV","BRR","SDR","_GetQuad","_GetAdap","_XTLLCalc","_XTRENORM","_KDE","_KDE2","_GEEBT","_GEERC","_GEEUC","_ROBUST","_LOWESS");
    private Fixed fixed;
    /** What the file says about its own macros, files and folders. */
    private Fixed fixed(){if(fixed==null)fixed=new Fixed(doc,items);return fixed;}
    /** A program whose name comes from a macro that nobody can read. From there on any name can be that program. */
    private int unnamed=-1;
    private Boolean stars;
    /** `x' if 1 { is a comment where the file sets x to * and to nothing else. */
    private boolean starred(Item item){
        char c=item.key.charAt(0);if(c!='`'&&c!='$'||doc.text.charAt(item.pos)!=c)return false;
        if(stars==null)stars=STAR_TEXT.matcher(doc.text).find();if(!stars)return false;
        Matcher m=STAR_USE.matcher(item.key);return m.lookingAt()&&fixed().always(m.group(1)!=null?m.group(1):"$"+m.group(2),"*",item.key.indexOf('{')>=0||item.key.indexOf('}')>=0?-1:at);
    }
    private static final Pattern STAR_TEXT=rx("\\b(?:loc|gl)\\w*\\s+\\w+\\s+\"?\\*"),STAR_USE=Pattern.compile("`(\\w+)'|\\$(\\w+)");
    /** After Stata drops a program, only a later definition can put it back in memory.
     * A program body runs when called, so its position in the file is not its call time. */
    private static final Pattern CLEAR_PROGRAMS=rx("^clear\\s+(?:all|programs)\\s*$");
    private int cleared=-1;
    private final Map<String,Integer> dropped=new HashMap<>();
    private int lastReset(String spelling){return program>=0?-1:dropped.getOrDefault(spelling,cleared);}
    private void clearPrograms(){
        use.clearPrograms();cleared=at;dropped.clear();programs.clear();spelled.clear();unnamed=-1;
    }
    private String namedDrop(String spelling){
        return "An earlier line requests program drop "+spelling+". Define "+spelling+" again if it was removed.";
    }
    static String lookup(String spelling){
        return " Run program list "+spelling+" separately to check memory. Use which "+spelling+" to look for an ado-file.";
    }
    /** An earlier line of this file brings the command in. */
    private boolean supplied(int pos,String name,String spelling){
        List<String> packages=new ArrayList<>();
        if(spelling.equals(name)){
            // ssc install estout brings esttab as well.
            packages.add(name);for(String x:db.community.getOrDefault(name,"").split(", "))if(!x.isEmpty())packages.add(lower(x));
            for(String x:packages)if(fixed().installs(x,at))return true;
        }
        near();int reset=lastReset(spelling);
        String from=fixed().supplier(name,spelling,packages,at,reset,home,own,live);if(from!=null&&from.isEmpty())return true;
        if((from==null&&unnamed<=reset)||(!db.community.containsKey(name)&&!db.typo(name).isEmpty()))return false;
        if(packageNotes.add("from "+name))note(pos,pos+name.length(),"UNKNOWN","Check where "+spelling+" comes from",
            (from!=null?"DoAI could not read "+from+", which an earlier line brings in. "+spelling+" may be defined there.":"An earlier line defines a program whose name comes from a macro. That can be "+spelling+".")+lookup(spelling),"");
        return true;
    }
    private boolean wrong(String spelling,String name){
        if(programs.contains(name))return true;
        if(CAPITALS.contains(spelling))return false;
        if(!db.all.contains(name))return false;
        String file=db.ado.get(name);return (file==null||file.equals(name))&&!near().has(name,null);
    }
    /** Summarize is a program in a do-file that an earlier line runs, or in one that cannot be read. */
    private boolean elsewhere(int pos,String name,String spelling){return !spelling.equals(name)&&!programs.contains(name)&&supplied(pos,name,spelling);}
    private static final Set<String> MODELS=Set.of("regress","logit","logistic","probit","poisson","nbreg","glm","tobit","qreg","ologit","oprobit","mlogit","cloglog","newey","areg","correlate");
    private static final Set<String> VCE_MODELS=Set.of("regress","logit","logistic","probit","poisson","glm","nbreg",
        "ologit","oprobit","mlogit","cloglog","tobit","areg");
    private static final Set<String> QUIET=Set.of("label","format","order","sort","gsort","note","notes","describe","display","global","log","set","estimates","predict","test","testparm","lincom","char","drop","margins","marginsplot","estat","esttab","estout","outreg2");
    private static final Pattern MADE=rx("^(?:g\\w*|replace)\\s+(?:(?:byte|int|long|float|double)\\s+)?([a-z_]\\w*)\\s*=([^=].*)$"),PLAIN=rx("^[\\w\\s.()+*/^-]*$"),CALLS=rx("\\b([a-z_]\\w*)\\s*\\(");
    /** After drop if x < 5, every later line that looks at the rows leaves out those without x by itself. False where that is not plain to see. */
    boolean unused(String v){
        Set<String> names=new HashSet<>(Set.of(v));boolean used=false;if(!blocks.isEmpty()||program>=0)return false;
        for(int k=at+1;k<items.size();k++){
            Item it=items.get(k);Parsed p=it.syntax();String b=p.body.strip(),c=p.command;if(b.isEmpty())continue;
            if(it.foreign||p.macro||p.braces)return false;
            if(c.equals("generate")||c.equals("replace")){
                Matcher m=MADE.matcher(b);if(!m.matches())return false;String n=m.group(1),e=m.group(2);if(c.equals("generate"))e=itself(e);
                int q=e.toLowerCase(Locale.ROOT).indexOf(" if");boolean some=q>=0||QUALIFIED.matcher(e).find(),on=names(e,names);
                if(c.equals("replace")&&names.contains(n))return false;if(!on)continue;
                if(some||!PLAIN.matcher(e).matches())return false;for(Matcher f=CALLS.matcher(e);f.find();)if(!Set.of("ln","log","log10","exp","sqrt","abs","int","round","floor","ceil").contains(f.group(1)))return false;
                if(c.equals("generate"))names.add(n);continue;
            }
            if(MODELS.contains(c)){
                int o=topComma(b);if(o>=0)b=b.substring(0,o);Matcher m=QUALIFIED.matcher(b);if(m.find())b=b.substring(0,m.start());
                if(!names(b.replaceFirst("^\\w+",""),names))return false;used=true;continue;
            }
            if(!QUIET.contains(c)||c.equals("drop")&&!Rx.matches(b,"(?i)drop\\s+\\w+(?:\\s+\\w+)*")||c.equals("drop")&&(QUALIFIED.matcher(b).find()||names(b,names)))return false;
        }
        return used;
    }
    private static final Pattern QUALIFIED=rx("\\s(?:if(?=[\\s(!~])|in\\s)"),OWN_IF=rx("^(.*?)\\sif\\s([\\w\\s.<>=!~&|()]*)$"),A_WORD=rx("(?<![\\w.])[a-z_]\\w*");
    /** gen lt = ln(tenure) if tenure > 0: where tenure is missing there is no lt, whatever the condition says. The value without such a condition. */
    private static String itself(String e){
        Matcher m=OWN_IF.matcher(e);if(!m.matches()||QUALIFIED.matcher(m.group(1)).find()||QUALIFIED.matcher(m.group(2)).find())return e;Set<String> own=new HashSet<>();
        for(Matcher w=A_WORD.matcher(m.group(1));w.find();)own.add(w.group());
        for(Matcher w=A_WORD.matcher(m.group(2));w.find();)if(!own.contains(w.group())&&!w.group().equals("missing")&&!w.group().equals("mi"))return e;
        return m.group(1);
    }
    /** One of these variables stands in the list, not as a lag and not as a part of another name. */
    private static boolean names(String list,Set<String> names){
        for(Matcher m=LISTED.matcher(list);m.find();)if(names.contains(m.group(1)))return true;
        return false;
    }
    private static final Pattern LISTED=rx("(?<![\\w.*?~-])(?:[ci]b?\\d*\\.)?([a-z_]\\w*)(?![\\w.*?~(\\[-])");
    /** Every program that this file defines anywhere, as it is written. */
    private Set<String> below(){if(below==null)below=ProjectCommands.spelled(doc.text);return below;}
    /** Another file of the project supplies the command, and nothing shows that it comes too late. */
    private boolean known(int pos,String name,String spelling){
        ProjectCommands near=near();if(!near.has(name,own)||below().contains(spelling)&&!near.before(name,own))return false;
        Set<String> right=near.spellings(name);
        if(!right.contains(spelling)&&!right.isEmpty()&&!below().contains(spelling)){
            String as=right.iterator().next();
            warn(pos,pos+name.length(),"TYPO","Did you mean "+as+"?","Stata tells capital letters from small ones, so "+spelling+" is not "+as+", which another file of the project defines. Stata stops with an unrecognized command error.",as);return true;
        }
        // A do-file definition needs a load after the last reset. An ado-file can load by name.
        // The live index has no spellings yet while the folder is still being read.
        int after=lastReset(spelling);
        if(after>=0&&right.contains(spelling)&&!near.ado(name)){
            if(!supplied(pos,name,spelling))
                warn(pos,pos+name.length(),"UNKNOWN","Check that "+spelling+" is loaded",
                    "A do-file in this project defines "+spelling+". "+
                    (dropped.containsKey(spelling)?namedDrop(spelling):
                     "Check that its definition runs after the reset on line "+doc.line(items.get(after).pos)+" and before this call.")+lookup(spelling),"");
            return true;
        }
        // A definition in an unrelated, unexecuted sibling does not resolve
        // an unreadable earlier loader. Keep the same uncertainty as a lone file.
        if(after<0&&right.contains(spelling)&&!near.ado(name)&&!near.before(name,own)
            &&supplied(pos,name,spelling))return true;
        String late=near.late(name,own);
        if(!late.isEmpty()&&packageNotes.add("late "+name))note(pos,pos+name.length(),"UNKNOWN","Check that "+spelling+" is defined in time",late,"");
        return true;
    }
    private static final Set<String> FLOW=Set.of("if","foreach","while","forvalues","do","run","include");
    /** Reuse syntax for identical masked statements. Source ranges, variable definitions,
     * compatibility version, project paths and the relationships between statements are live. */
    static final class Parsed {
        final String command,name,body,variable;
        /** The prefixes in small letters, such as "capture " or "bysort id: ". */
        final String head;
        final int skip,varOffset;
        /** Position of the frame prefix, or -1. A by-variable can itself be named frame. */
        final int frameAt;
        /** alone: nothing but else, or a prefix. */
        final boolean macro,shallow,cacheable,braces,linear,flow,alone;
        final CommandChecks.Repeat prefix,repeat;
        final Guards.Note note;
        List<Finding> relative;
        String state;
        Map<String,Object> asked;
        /** The names in its tests and its parts, as Values reads them. */
        List<String> tokens;Object part;
        /** The names in this statement, once somebody has asked for them. */
        Scalars.Use use;
        Parsed(String key){
            Matcher pre=PREFIX.matcher(key);int off=0,frame=-1;
            CommandChecks.Repeat duplicate=null;
            while(off<key.length()&&pre.region(off,key.length()).lookingAt()){
                if(key.regionMatches(true,off,"frame",0,5))frame=off;
                if(duplicate==null)duplicate=CommandChecks.prefix(key,off);
                off=pre.end();
            }
            frameAt=frame;
            skip=off;prefix=duplicate;head=off==0?"":lower(key.substring(0,off));alone=ALONE.matcher(key).matches();
            body=off==0?key:key.substring(off);note=new Guards.Note(body);
            Matcher word=WORD.matcher(body);name=word.find()?lower(word.group(1)):"";
            command=Library.command(name);
            repeat=CommandChecks.repeat(body,name,command);
            macro=body.indexOf('`')>=0||body.indexOf('$')>=0;
            shallow=NO_CHECK.matcher(body).find();
            linear=LINEAR.contains(command);flow=FLOW.contains(command);
            cacheable=!command.equals("merge")&&!command.equals("reshape");braces=body.indexOf('{')>=0||body.indexOf('}')>=0;
            if((command.equals("generate")||command.equals("egen"))&&!macro&&skip==0){
                Matcher m=ASSIGN.matcher(body);
                if(m.find()&&m.group(3).equals("=")&&!m.group(4).isBlank()){
                    variable=m.group(2);varOffset=m.start(2);return;
                }
            }
            variable=null;varOffset=0;
        }
    }
    /** One statement without its comments, or a block in another language. */
    private static final int SYNTAX_CAPACITY=24000;
    // Negative history links stop a lookup. Only a command omitted for length gets its own marker.
    static final int SKIPPED_COMMAND=-2;
    private int historyGap=-1;
    /** A document-wide shortcut only. A preceding gap still needs a matching history link. */
    boolean hasSkippedCommand(){return historyGap>=0;}
    final class Item {
        final int pos,line;final String key;final boolean foreign,memo,keep;
        final boolean semicolon=semi;
        final boolean afterLimit=items.size()==historyGap;
        int previousWrite=-1;
        int fixedRows; // Nonzero only after all preallocated input rows have been read.
        int fixedEnd;  // End of the last complete row, before any delimiter directive.
        int blockEnd(int next){return fixedEnd>0?fixedEnd:next;}
        boolean inProgram;
        private Parsed syntax;
        private boolean shared;
        Item(int pos,String key,int line,boolean foreign){
            this.pos=pos;this.key=key;this.line=line;this.foreign=foreign;
            // A finding can move with its line only if the statement stands on one line. The syntax can always be kept.
            keep=!foreign&&key.length()<=6000;memo=key.length()<=400&&doc.line(pos)==doc.line(pos+key.length()-1)&&!calculated();
        }
        /** ${x`=`i'+1'} is one character in the key, and so is any other name of this kind. */
        private boolean calculated(){
            for(int i=key.indexOf('~');i>=0;i=key.indexOf('~',i+1))if(doc.text.charAt(pos+i)=='$')return true;
            return false;
        }
        Parsed syntax(){
            if(syntax!=null)return syntax;
            syntax=keep?cache.get(key):null;
            shared=syntax!=null;
            if(syntax==null){
                syntax=new Parsed(key);
                if(keep&&cache.size()<SYNTAX_CAPACITY){cache.put(key,syntax);shared=true;}
            }
            return syntax;
        }
        // Reconstruct an older private parse from its immutable key if a later pass needs it.
        void release(){if(keep&&!shared)syntax=null;}
    }
    private final Map<String,Parsed> cache;
    private Values values;
    /** What the lines above compute, asked for only where a warning is about to be given. The answers are kept with the finding. */
    private Map<String,Object> asked;
    private Values values(){if(values==null)values=new Values(this,doc,items,cache);return values;}
    /** Evidence at the original assignment for a contextual check that runs on every visit. */
    int evidenceAt(int at,String key){return values().missing(at,key);}
    /** The data have a variable with this name here, and not only a scalar or a matrix. */
    boolean column(String v){return unknown("="+v)==1;}
    /** A calculation with this variable can be missing where the variable itself is not. */
    boolean breaks(String v){return unknown("/"+v)==1;}
    /** The variable itself is there, and only a calculation with it can have no result. */
        boolean only(String v){return unknown("*"+v)==1;}
        /** A command that nobody can read stands between this line and what was known of the variable. */
        boolean vague(String v){return unknown("?"+v)==1;}
        /** The same, or a loop or a list that nobody can read stands between them. */
        boolean dim(String v){return unknown("+"+v)==1;}
        /** The do-file shows where missing values of v come from. */
        boolean evident(String v){return unknown("&"+v)==1;}
        /** What was missing before min() or a code gave v a number that passes this test, or null. Empty when no condition can ask for it here. */
    String stands(String v){
        String x=values().stands(at,v);if(asked==null)asked=new HashMap<>();asked.put("!"+v,x);return x;
    }
    /** The cached suggestion must change if the earlier assignment changes scope. */
    Table.InputGuard inputGuard(String v){
        Table.InputGuard x=values().inputGuard(at,v);if(asked==null)asked=new HashMap<>();asked.put(":"+v,x);return x;
    }
    /** v is tested above the limit of its type, as in mhours > 180 with a byte. */
        boolean beyond(String v){return unknown("|"+v)==1;}
        /** The same do-file, read as if every loaded variable could hold a code such as .a. Then drop if x == . is no proof, and drop if missing(x) is one. */
        private Values strict,lists;
        private Boolean lone;
        private static final Pattern LONE_DOT=Pattern.compile("(?:[=(,|&]|\\bif|\\brecode\\s[^\\n(]{0,200}\\s)\\s*\\.(?![\\w.])");
        /** What clears v here rests on a test for . alone. */
        boolean dots(String v,int most){
            return unknown(".")==1&&unknown("#"+v)>most;
        }
        private boolean dotted(){if(lone==null)lone=LONE_DOT.matcher(doc.text).find();return lone;}
        private int strictly(String v){return strictly(at,v);}
        private int strictly(int at,String v){
            if(v.startsWith("listed ")){
                // Require the same partial list to leave an extended code possible
                // on the selected rows, including the current command's own tests.
                if(values().missing(at,v)!=1)return Range.NEVER;
                if(lists==null)lists=new Values(this,doc,items,cache,true,true);
                int l=lists.missing(at,v);
                return lists.stuck(at)?Range.NEVER:l;
            }
            if(strict==null)strict=new Values(this,doc,items,cache,true);
            int l=strict.missing(at,v);return strict.stuck(at)?Range.NEVER:l;
        }
        private static final String UNRESOLVED="unresolved comparison ";
        /** Values.previewAlias only considers a strict prefix of the preceding generated quotient.
         * Leave duplicate commands to Values, which reads their corrected target. */
        private boolean possibleAlias(String query){
            if(at==0||items.get(at).afterLimit)return false;
            Item before=items.get(at-1);
            if(before.foreign||before.key.indexOf('/')<0)return false;
            Parsed p=before.syntax();
            if(!p.command.equals("generate")||p.macro||p.braces||!p.head.isEmpty())return false;
            if(p.repeat!=null)return true;
            Guards.Assignment a=p.note.assign();
            int length=query.length()-UNRESOLVED.length();
            return a!=null&&length<a.target.length()&&query.regionMatches(UNRESOLVED.length(),a.target,0,length);
        }
        int unknown(String v){
            // Every answer that a finding rests on is kept with it. A question that is not kept leaves an old finding standing after a line above changes.
            char first=v.charAt(0);
            // Recheck negative answers on replay. The preceding statement may have changed.
            if(first=='u'&&v.startsWith(UNRESOLVED)&&!possibleAlias(v)){
                if(asked==null)asked=new HashMap<>();asked.put(v,Range.OPEN);return Range.OPEN;
            }
            if("#^<.~".indexOf(first)>=0){
                String x=v.substring(1);
                int l=first=='#'?strictly(x):first=='^'?guards.direct(x)||guards.partly(x)&&values().aware(at,x)||values().dotless(at,x)&&values().aware(at,x)?1:0:first=='<'?logic.prefixed(spot+Integer.parseInt(x.substring(0,x.indexOf(' '))),x.substring(x.indexOf(' ')+1))?1:0:first=='.'?dotted()?1:0:values().missing(at,x)>=0&&values().stuck(at)?1:0;
                if(asked==null)asked=new HashMap<>();asked.put(v,l);return l;
            }
        String name=v.charAt(0)=='='||v.charAt(0)=='/'||v.charAt(0)=='*'||v.charAt(0)=='?'||v.charAt(0)=='+'||v.charAt(0)=='&'||v.charAt(0)=='|'?v.substring(1):null;
            int l=name==null?values().missing(at,v):v.charAt(0)=='?'?values().vague(at,name)?1:0:v.charAt(0)=='&'?values().evident(at,name)?1:0:v.charAt(0)=='|'?values().past(at,name)?1:0:v.charAt(0)=='+'?values().dim(at,name)?1:0:v.charAt(0)=='*'?values().only(at,name)?1:0:v.charAt(0)=='/'?values().breaks(at,name)?1:0:guards.column(name,blocks.isEmpty())||values().holds(at,name)?1:0;if(asked==null)asked=new HashMap<>();asked.put(v,l);return l;
    }
    /** The do-file could be followed as far as this line. */
    boolean reads(String v){unknown(v);return unknown("~"+v)==0;}
    /** 1.1.0 clears v here as well, from a test for . that names it. */
    boolean direct(String v){return unknown("^"+v)==1;}
    /** The writer asks for missing values of v in this very line, in front of the command. */
    boolean prefixed(int pos,String v){return unknown("<"+(pos-spot)+" "+v)==1;}
    /** Where the statement stands that is judged now. The command itself can stand further on, behind if ... */
    private int spot;
    /** 1: this line meets observations where the flag is missing after the repair. 0: it does not. -1: nobody knows. */
    int still(String flag,Set<String> tested,char how){return values().still(at,flag,tested,how);}
    /** After this line the variable holds nothing but 0, 1 and missing values, so x==1 and x!=1 are what if x and if !x mean. */
    boolean binary(String x){return values().missing(at,"{"+x)==Range.NEVER;}
    /** Before this line the variable holds a few whole numbers that the do-file gave it. */
    boolean few(String x){return unknown("}"+x)==Range.NEVER;}
    /** replace hi = . if x == . leaves the rows with a code such as .a in x as they are. */
    boolean past(String flag,String v){return Table.CODES>1&&dotted()&&strictly(at,">"+flag+" "+v)>Range.VOID;}
    /** v is the time variable of tsset or xtset. With an empty name: nobody knows which one it is. */
        boolean clock(String v){return unknown("@"+v)==Range.NEVER;}
        /** This drop or keep meets no code such as .a in v, so a test for . finds every missing value. */
        boolean uncoded(String v){return Table.CODES<2||strictly(at,"%"+v)==Range.NEVER;}
        /** After this line the flag still has a value in rows where v is there, but the calculation with v has no result. */
    boolean zero(String flag,String v){return values().breaks(at,">"+flag+" "+v);}
    /** After this line, or after the loop that starts here, v is there wherever the flag has a value. */
    boolean mended(String flag,String v){return mended(flag,v,true);}
    /** Without codes, only a plain missing value (.) counts. */
    boolean mended(String flag,String v,boolean codes){
        int k=at;String b=items.get(at).key.strip();
        if(b.endsWith("{")){
            Matcher m=OVER.matcher(b);if(!m.matches())return false;boolean of=Arrays.asList(Rx.split(m.group(2).strip(),"\\s+")).contains(v);
            // foreach v in sbp dbp { and then replace high = . if missing(`v'): here the loop goes over what was tested.
            for(k=at+1;k<items.size()&&!items.get(k).key.strip().equals("}");k++)if(items.get(k).foreign||!Rx.matches(items.get(k).key,"(?i)\\s*(?:qui\\w*\\s+)?replace\\s+(?:"+(of?"":"`"+m.group(1)+"'|")+Pattern.quote(flag)+")\\s*=.*"))return false;
            if(k>=items.size()||k==at+1||k-at>=8)return false;
        }
        return values().missing(k,">"+flag+" "+v)<=Range.VOID&&(!codes||Table.CODES<2||!dotted()||strictly(k,">"+flag+" "+v)<=Range.VOID);
    }
    private static final Pattern OVER=rx("^foreach\\s+(\\w+)\\s+(?:in|of\\s+var\\w*)\\s+((?:[a-z_]\\w*\\s*)+)\\{$");
    private boolean answered(Map<String,Object> before){
        if(before==null)return true;
        // The new answers go into a map of their own. In the old one they would replace what they are compared with.
        asked=null;
        // A source name or a guard can change while its hash stays the same.
        for(Map.Entry<String,Object> e:before.entrySet()){
            String key=e.getKey();
            Object answer=key.startsWith("!")?stands(key.substring(1))
                :key.startsWith(":")?inputGuard(key.substring(1)):unknown(key);
            if(!Objects.equals(answer,e.getValue()))return false;
        }
        return true;
    }
    private Checks(Library db,Document d,Map<String,Parsed> cache){
        this.db=db;doc=d;this.cache=cache;conditions=new Conditions(this,d);silent=new Silent(this,d,conditions);repairs=new Repairs(this,d,out);logic=new Logic(this,d);order=new LocalFlow(this,d);guards=new Guards(d,this::foreign,items);origin=new Origin(guards);
    }
    /** A program of the user, or a command that nothing here describes. It can change anything. */
    boolean foreign(String name){return !name.isEmpty()&&(!db.all.contains(name)||programs.contains(name));}
    private BooleanSupplier obsolete;
    private boolean replayable=true;
    private static void checkpoint(BooleanSupplier obsolete){
        if(Thread.currentThread().isInterrupted()||obsolete!=null&&obsolete.getAsBoolean())throw new CancellationException();
    }
    void checkpoint(){checkpoint(obsolete);}
    /** Each live editor owns its own cache on a single checker thread. */
    static final class Engine {
        private Library generation;
        private final Map<String,Parsed> memo=new HashMap<>();
        private String source;
        private java.nio.file.Path lastHome;
        private int arrivals;
        /** Two completed versions of this tab, including the exact text behind the suggestions.
         * Keep only the immutable results, never a checker, a document's line index or an editor callback. */
        private Saved latest,prior;
        private static final class Saved {
            final String text,name;
            final long frame,editor;
            final int bytes,ignored;
            final List<Finding> rows;
            Saved(Document d,List<Finding> rows,int ignored){
                text=d.text;name=d.name;frame=d.frame;editor=d.editor;bytes=d.bytes;this.rows=rows;this.ignored=ignored;
            }
            boolean matches(Document d){
                return bytes==d.bytes&&editor==d.editor&&frame==d.frame&&name.equals(d.name)&&text.equals(d.text);
            }
            /** Charge UTF-16 even for ASCII. Allow for each finding, list slot, strings and arrays. */
            static boolean fits(Document d,List<Finding> rows){
                long cost=256+2L*d.text.length()+2L*d.name.length()+320L*rows.size();
                for(Finding f:rows)cost+=2L*(f.code.length()+f.title.length()+f.detail.length()+f.fix.length());
                return cost<=8L*1024*1024;
            }
        }
        /** Findings left out of the last result by a comment or by ignore(). */
        int ignored;
        /** The folder Stata works in, for an editor title that is only a file name. */
        java.nio.file.Path home;
        /** Someone is typing: use what is known about the project now and refresh it afterwards. */
        boolean live;
        List<Finding> check(Library db,Document doc){return check(db,doc,Set.of());}
        List<Finding> check(Library db,Document doc,BooleanSupplier obsolete){return check(db,doc,Set.of(),obsolete);}
        List<Finding> check(Library db,Document doc,Set<String> ignore){
            return check(db,doc,ignore,null);
        }
        private List<Finding> check(Library db,Document doc,Set<String> ignore,BooleanSupplier obsolete){
            boolean remember=live&&doc.editable&&ignore.isEmpty();
            if(remember||obsolete!=null)checkpoint(obsolete);
            int reads=remember?ProjectCommands.arrivals.get():-1;
            if(generation!=db||!doc.id.equals(source)||!Objects.equals(home,lastHome)||arrivals!=reads){
                generation=db;source=doc.id;lastHome=home;arrivals=reads;memo.clear();latest=prior=null;
            }
            if(!remember)latest=prior=null;
            else{
                if(prior!=null&&prior.matches(doc)){Saved swap=latest;latest=prior;prior=swap;}
                if(latest!=null&&latest.matches(doc)){ignored=latest.ignored;return latest.rows;}
            }
            Checks c=new Checks(db,doc,memo);c.option=ignore;c.home=home;c.live=live;c.obsolete=obsolete;
            int before=failed.get();
            try{
                List<Finding> rows=c.run();
                if(remember||obsolete!=null)c.checkpoint();
                if(remember&&c.replayable&&failed.get()==before&&ProjectCommands.arrivals.get()==reads&&Saved.fits(doc,rows)){
                    prior=latest;latest=new Saved(doc,rows,c.ignored);
                }
                ignored=c.ignored;return rows;
            }catch(CancellationException e){
                // A partially examined version must never seed the next incremental check.
                memo.clear();throw e;
            }
        }
    }
    /** Calling this loads the class and its patterns. */
    static void ready(){Logic.ready();}
    /** One saved file in a folder scan. */
    static final class Result {
        final List<Finding> rows;final Ignore ignore;final int ignored;
        Result(Checks c){rows=c.run();ignore=c.ignore;ignored=c.ignored;}
    }
    static Result inspect(Library db,Document d,Project.Reader reader,Set<String> ignore,ProjectCommands near){
        Checks c=new Checks(db,d,new HashMap<>());c.project=reader;c.option=ignore;
        c.near=near;c.own=ProjectCommands.file(d,null);
        return new Result(c);
    }
    private ProjectCommands near(){
        // A project lookup must still initiate its normal refresh even if the text is unchanged.
        replayable=false;
        if(near==null){
            ProjectCommands.Place place=ProjectCommands.place(doc,home,live);own=place.own;near=place.project;
        }
        return near;
    }
    /** A do-file of the project that runs before this one sets a seed. */
    boolean seededBefore(){return near().seeded(own);}
    boolean driverSeeded(){return near().driverSeeded(own);}
    /** A do-file that this one runs sets a seed, or nobody can tell. */
    boolean seeds(String step){return near().seeds(step);}
    boolean seedsIn(String step){return near().seedsIn(step);}
    /** All statements of the file in order, and the one that is judged now. */
    List<Item> items(){return items;}
    int lostOpening(int at,String name){return order.lostOpening(at,name);}
    int at(){return at;}
    // Scan the body as one character class. A repeated group can exhaust
    // Java's stack on an ordinary wide input header.
    private static final Pattern INPUT_NAMES=Pattern.compile("(?i)^inp(?:u(?:t)?)?\\s++\\w[\\w\\s]*+$");
    private static final Pattern INPUT_TYPE=Pattern.compile("(?i)byte|int|long|float|double|str(?:L|\\d+)");
    private int inputBlock=-1;
    private String[] inputWords;
    /** A plain count leaves the variables read by input in place. Other
     * commands can add fields or invoke code that changes the data. */
    private void openInput(Item item){
        inputWords=null;
        inputBlock=at>0&&INPUT_NAMES.matcher(item.key).matches()
            &&Rx.matches(items.get(at-1).key,"(?i)clear(?:\\s+all)?")?at:-1;
    }
    private boolean afterStatsby(){
        return at>0&&!items.get(at-1).foreign&&items.get(at-1).key.regionMatches(true,0,"statsby ",0,8);
    }
    /** Stata accepts a unique abbreviation, such as start for started.
     * If an exact name is present, it wins over a longer name. */
    boolean absentFromData(String name){
        if(name.startsWith("_"))return false;
        if(inputBlock<0)return afterStatsby()&&items.get(at).syntax().head.isEmpty()
            &&!guards.named(name)&&Values.omittedResult(items.get(at-1),name);
        String head=items.get(at).syntax().head;
        if(!head.isEmpty()&&!STARTS.matcher(head).matches())return false;
        // clear removes the data. A preceding scalar survives until clear all.
        if(items.get(inputBlock-1).key.equalsIgnoreCase("clear")&&guards.named(name))return false;
        if(inputWords==null)inputWords=Rx.split(items.get(inputBlock).key,"\\s+");
        int matches=0;boolean possibleType=false;
        for(int k=1;k<inputWords.length;k++)if(inputWords[k].startsWith(name)){
            if(inputWords[k].equals(name))return false;
            if(INPUT_TYPE.matcher(inputWords[k]).matches())possibleType=true;
            else matches++;
        }
        return matches>1||matches==0&&!possibleType;
    }
    /** The project ships an ado-file with this name, which Stata may not know yet. */
    boolean shipped(String name){return near().ado(name);}
    static List<Finding> analyze(Library db,Document d){return new Engine().check(db,d);}
    static List<Finding> analyze(Library db,String s){return analyze(db,Document.draft("test","Draft",s,0,0));}
    private static final Pattern BRACED=Pattern.compile("\\$\\{([\\p{L}\\p{N}_`']+)\\}");
    private Set<String> braced;
    /** ${rate} is read as $_rate_, so that each character keeps its place. A message names it as the do-file does. */
    private String shown(String t){
        if(t.indexOf("$_")<0)return t;
        if(braced==null){braced=new HashSet<>();Matcher m=BRACED.matcher(doc.text);while(m.find())braced.add(m.group(1));}
        if(braced.isEmpty())return t;
        StringBuilder out=new StringBuilder(t.length()+8);
        for(int i=0;i<t.length();i++){
            if(t.startsWith("$_",i)){
                int end=i+2;while(end<t.length()&&(Character.isLetterOrDigit(t.charAt(end))||"_`'".indexOf(t.charAt(end))>=0))end++;
                // The longest name in the file: $_y_max_ is ${y_max}, not ${y}max_.
                while(--end>i+2&&!(t.charAt(end)=='_'&&braced.contains(t.substring(i+2,end)))){}
                if(end>i+2){out.append("${").append(t,i+2,end).append('}');i=end;continue;}
            }
            out.append(t.charAt(i));
        }
        return out.toString();
    }
    private void add(int a,int b,Finding.Level level,String code,String title,String detail,String fix){
        if(code.equals("LIMIT"))replayable=false;
        a=Math.min(doc.text.length(),Math.max(a,0));
        int n=doc.line(a),max=doc.lineEnd(n);
        // The marked text ends with its line. A suggestion for both lines would leave the second one behind.
        if(b>max&&a<max&&!doc.text.substring(max,Math.min(b,doc.text.length())).isBlank())fix="";
        a=Math.min(max,a);b=Math.max(a,Math.min(max,b));
        if(a==b&&a>doc.lineStart(n))a--;
        out.add(new Finding(n,a,b,level,code,title,shown(detail),fix));
    }
    void err(int a,int b,String code,String title,String detail,String fix){add(a,b,ERROR,code,title,detail,fix);}
    void warn(int a,int b,String code,String title,String detail,String fix){
        add(a,b,WARNING,code,title,detail,fix);
        if(conditionWrite==at){
            conditionWrite=-1;
            if(code.equals("MISS")&&!suppressedHere("MISS")&&!suppressedHere("STORAGE")){
                if(coveredWrites==null)coveredWrites=new IdentityHashMap<>();
                coveredWrites.put(out.get(out.size()-1),at);
            }
        }
    }
    void note(int a,int b,String code,String title,String detail,String fix){add(a,b,NOTE,code,title,detail,fix);}
    private List<Finding> run(){
        if(doc.bytes>Document.LIMIT)throw new IllegalArgumentException(Document.TOO_LARGE);
        ignore=new Ignore(doc,option);
        int count=doc.count();
        for(int n=1;n<=count;n++){
            if((n&127)==0)checkpoint();
            if(out.size()>=50000){note(doc.lineStart(n),doc.lineEnd(n),"LIMIT","Many findings","Fix the first 50,000 findings and check again.","");break;}
            scanned=n;scanLine(n);
        }
        if(dataHeader!=null)closeData(false);
        // Judge a copy in which the names have plain letters only.
        if(plain==null&&statementStart<0){
            Accents a=Accents.of(doc,items,db);
            if(a!=null){
                Checks c=new Checks(db,a.doc,cache);c.plain=a;c.written=items;c.option=option;c.home=home;c.live=live;c.project=project;c.near=near;c.own=own;c.ado=ado();
                c.obsolete=obsolete;
                List<Finding> rows=new ArrayList<>();for(Finding f:c.run())rows.add(a.back(f));
                replayable&=c.replayable;
                ignore=c.ignore;ignored=c.ignored;return List.copyOf(rows);
            }
        }
        if(statementStart>=0){
            boolean open=semi&&comments.isEmpty()&&!stmt.toString().isBlank();int from=statementStart,hidden=commentSemi;
            flush();
            if(!judge())return finish();
            if(open)missingSemicolon(from,hidden);
        }else if(!judge())return finish();
        if(openingQuote>=0)warn(openingQuote,openingQuote+1,"QUOTE","Check the closing quote","A quoted string reaches the end of the file.","");
        if(continuation>=0)warn(continuation,continuation+3,"CONT","Dangling continuation","The continuation needs another line.","");
        for(int a:comments)if(a!=directoryComment)err(a,a+2,"COMMENT","Unclosed block comment","The rest of the file might be hidden by this comment.","*/");
        for(int a:blocks)err(a,a+1,"OPEN","Missing closing brace","Close this block on its own line.","}");
        if(program>=0)warn(program,program+7,"END","Check the program definition","No matching end statement was found.","end");
        return finish();
    }
    /** Commands on which a check failed. The tests expect none. */
    static final java.util.concurrent.atomic.AtomicInteger failed=new java.util.concurrent.atomic.AtomicInteger();
    /** Read the statements in order. False when Stata would stop before the end of the file. */
    private boolean judge(){
        StringChecks strings=new StringChecks(this,doc,out);
        final int recentSyntax=512;
        // Eviction pays for its map lookups only on documents too large for the shared cache.
        final boolean large=items.size()>SYNTAX_CAPACITY;
        int previous=-1;
        for(at=0;at<items.size();at++){
            if((at&127)==0)checkpoint();
            if(large&&at>recentSyntax&&values!=null)items.get(at-recentSyntax-1).release();
            Item item=items.get(at);
            // A data or row-order proof can skip a run of pure reads in one hop.
            // Links belong to this scan, never to the shared syntax cache.
            item.previousWrite=item.afterLimit?SKIPPED_COMMAND:previous;
            previous=at;
            if(out.size()>=50000){note(item.pos,item.pos+1,"LIMIT","Many findings","The lines from here on were not checked. Fix the first 50,000 findings and check again.","");break;}
            if(item.foreign)strings.block(item,blocks.size(),program>=0);
            if(item.foreign){openInput(item);commands.input(item.key);origin.block(item.key);guards.block(doc.text.substring(item.pos,item.blockEnd(at+1<items.size()?items.get(at+1).pos:doc.text.length())),doc.line(item.pos));conditions.clear();conditions.unsure();silent.clear();order.clear();continue;}
            if(starred(item)){previous=-1;continue;}
            int first=out.size();
            try{
                if(large){
                    if(values!=null)values.discardBefore(at);
                    if(strict!=null)strict.discardBefore(at);
                    if(lists!=null)lists.discardBefore(at);
                }
                Parsed p=item.syntax();
                boolean skipped=strings.skipped();
                parse(item,skipped);below(item);
                if(p.command.equals("generate")||p.command.equals("recast")||p.command.equals("replace"))StorageCreation.inspect(this,item,p,doc);
                order.openingAdvice(item,out,first);
                strings.visit(item,first,blocks.size(),program>=0);
                // Adjacent statements can change while this line's warning is cached.
                // The repair tracker must see the edit the user will actually receive.
                if(first<out.size()&&(p.command.equals("generate")||p.command.equals("replace")))
                    for(int j=first;j<out.size();j++)if(out.get(j).code.equals("MISS"))
                        out.set(j,GuardAdvice.refine(this,doc,item,out.get(j)));
                if(!skipped&&p.command.equals("generate")&&p.body.indexOf('|')>=0)
                    GuardAdvice.indicator(this,doc,item,out,first);
                if(inputBlock>=0&&(!p.command.equals("count")||p.macro||p.braces
                    ||!p.head.isEmpty()&&!STARTS.matcher(p.head).matches()))inputBlock=-1;
                // A line for another frame repairs nothing here.
                if(!p.body.isEmpty()&&p.frameAt<0)repairs.visit(item.pos+p.skip,item.key,p.body,p.command,p.note,guards,first);
                // The source of the statistic depends on both statements, even after cache replay.
                if(p.command.equals("generate"))DecisionAdvice.reportPercentile(this,doc,first,out);
                if(p.command.equals("generate")&&first==out.size()&&p.body.indexOf('|')>=0)
                    GuardAdvice.afterFill(this,item);
                if(p.repeat!=null&&out.size()>first+1)checkRepeatCopy(item,first);
                if(skipped)previous=-1;
                else if(!item.inProgram&&CommandChecks.readOnly(p)&&(p.skip==0||item.key.startsWith(p.head)))
                    previous=item.previousWrite;
            }catch(CancellationException e){throw e;}
            catch(RuntimeException|StackOverflowError|OutOfMemoryError e){
                previous=-1;
                inputBlock=-1;
                // A fault in doAI on one command must not cost the report on all the others. It is shown, not hidden.
                // Without room for the long way through the do-file, the simple rules judge the other lines.
                if(e instanceof OutOfMemoryError){values=strict=lists=null;values=strict=lists=Values.none(this,doc,items,cache);}
                failed.incrementAndGet();
                note(item.pos,item.pos+item.key.length(),"LIMIT","This command was not checked","A check in DoAI failed here ("+e.getClass().getSimpleName()+"). The command itself can be right. The other lines were checked.","");
            }
            if(ended){
                // What follows on later lines is not read, so it cannot be wrong.
                out.removeIf(f->f.line>item.line);unread(item.line);return false;
            }
        }
        return true;
    }
    /** The REPEAT highlight covers a word, but the proposed edit replaces the entire command.
     * Check the current findings after cache replay, before applying any user suppressions. */
    private void checkRepeatCopy(Item item,int first){
        int copy=-1,end=item.pos+item.key.length();
        boolean invalid=false;
        for(int i=first;i<out.size();i++){
            Finding f=out.get(i);
            if(f.start<item.pos||f.start>=end)continue;
            if(f.code.equals("REPEAT")){
                if(!f.fix.isEmpty())copy=i;
            }else if(f.level==ERROR||f.code.equals("OPERATOR"))invalid=true;
        }
        if(invalid&&copy>=0)out.set(copy,CommandChecks.withoutCopy(out.get(copy)));
    }
    /** Stata stops reading a file at a top-level exit. Say so once, because an exit is
     * often left behind while testing. In an ado-file the text below is documentation. */
    private void unread(int n){
        if(ado())return;
        int first=0,count=doc.count();
        for(int k=n+1;k<=count&&first==0;k++)if(!doc.row(k).isBlank())first=k;
        // Nothing but comments: nothing is lost.
        if(first>0&&!code(first))first=0;
        if(first>0)note(doc.lineStart(n),doc.lineEnd(n),"EXIT","Stata stops reading here","The lines from "+first+" on do not run and were not checked. Remove exit if they should run.","");
    }
    /** From this line on there is something other than comments. */
    private boolean code(int from){
        int depth=0;boolean star=false;
        for(int n=from,count=doc.count();n<=count;n++){
            String t=doc.row(n);
            for(int i=0;i<t.length();i++){
                char c=t.charAt(i),next=i+1<t.length()?t.charAt(i+1):0;
                if(depth>0||star){
                    if(c=='/'&&next=='*'){depth++;i++;}else if(depth>0&&c=='*'&&next=='/'){depth--;i++;}else if(star&&depth==0&&semi&&c==';')star=false;
                }else if(Character.isWhitespace(c)||semi&&c==';')continue;
                else if(c=='/'&&next=='*'){depth++;i++;}
                else if(c=='/'&&next=='/')break;
                else if(c=='*')star=true;
                else return true;
            }
            if(!semi)star=false;
        }
        return false;
    }
    private List<Finding> finish(){
        use.finish(this,out);
        // A later line put it right.
        repairs.finish();
        silent.finish(out);
        if(coveredWrites!=null)for(Finding f:out){
            Integer write=coveredWrites.get(f);
            if(write!=null)storageCandidates.remove(write);
        }
        for(StorageCreation loss:storageCandidates.values())loss.report(this);
        // A program with no version statement runs under the version of its caller.
        if(oldVersion&&!inherited.isEmpty())out.removeIf(inherited::contains);
        out.sort(Finding.ORDER);
        ignored=ignore.apply(doc,out);
        recheckUpdates();
        return List.copyOf(out);
    }
    static final String UPDATE_CAUTION="Recheck before running. Missing inputs can overwrite stored values.";
    /** An update can span multiple lines or share a line with another command.
     * Use the parser's original ranges without reloading any evicted syntax. */
    private Item containing(int pos){
        int lo=0,hi=items.size();
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            Item item=items.get(mid);
            if(pos<item.pos)hi=mid;
            else if(pos>=item.pos+item.key.length())lo=mid+1;
            else return item;
        }
        return null;
    }
    /** Read a masked literal from this document only. The marker is on the opening
     * double quote or the leading backtick of a single pair of compound quotes.
     * The caller checks the enclosing expression. Never cache text by masked key. */
    String quotedLiteral(int pos){return quotedLiteral(pos,false);}
    /** Accept an empty binding only on request and only as the final token.
     * In the masked key, trailing comments and whitespace have already gone. */
    String quotedLiteral(int pos,boolean allowEmpty){
        Item item=containing(pos);
        if(item==null||item.foreign||item.key.charAt(pos-item.pos)!='~')return null;
        String text=doc.text;
        if(pos>0&&"\"'`$".indexOf(text.charAt(pos-1))>=0)return null;
        boolean compound=text.startsWith("`\"",pos);
        if(!compound&&text.charAt(pos)!='"')return null;
        int first=pos+(compound?2:1),stop=Math.min(text.length(),first+65);
        for(int i=first;i<stop;i++){
            char c=text.charAt(i);
            if(c<32||c>126||c=='`'||c=='$')return null;
            if(c!='"')continue;
            if(i==first&&(!allowEmpty||pos+1!=item.pos+item.key.length()))return null;
            if(compound&&!text.startsWith("\"'",i))return null;
            int end=i+(compound?2:1);
            if(end<text.length()&&!Character.isWhitespace(text.charAt(end))
                &&"),;".indexOf(text.charAt(end))<0&&!text.startsWith("/*",end))return null;
            return text.substring(first,i);
        }
        return null;
    }
    /** Only an OVERWRITE still visible after repairs and suppressions changes the EQ advice.
     * Keep the token edit and leave the cached syntax finding untouched. */
    private void recheckUpdates(){
        Set<Item> writes=null;
        for(Finding f:out)if(f.code.equals("OVERWRITE")){
            Item item=containing(f.start);
            if(item==null)continue;
            if(writes==null)writes=new HashSet<>();
            writes.add(item);
        }
        if(writes==null)return;
        for(int i=0;i<out.size();i++){
            Finding f=out.get(i);
            if(f.code.equals("EQ")&&writes.contains(containing(f.start)))
                out.set(i,new Finding(f.line,f.start,f.end,f.level,f.code,f.title,UPDATE_CAUTION+" "+f.detail,f.fix));
        }
    }
    /** A semicolon masked by // is suspicious only at the end of the file or before another command.
     * An operator, a qualifier, a continued variable list or a semicolon on its own can be intentional. */
    private int commentSemi=-1;
    private static final String SIMPLE_START="^\\s*+(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+";
    private static final Pattern WRITE_TAIL=rx("\\s++"+TYPE+NAME+"\\s*+=(?!=)"),ROW_FILTER=rx("\\s(?:if|in)\\b");
    private static final Pattern QUALIFIED_COUNT=rx("if(?:\\s++\\S|(?=[(!~]))|in\\s++[-+0-9lf]");
    private static final Pattern PLAIN_LIST=Pattern.compile("[\\p{L}\\p{M}\\p{N}_?*\\s-]++");
    private static final Set<String> ASSIGNMENTS=Set.of("generate","replace","scalar","egen");
    private static final Set<String> CLOSED_COMMAND=Set.of("count","assert","clear","set","preserve","restore");
    private static final Set<String> OPEN_TEXT=Set.of("local","global","file","note","notes","char","label");
    private static final Set<String> NEXT_COMMAND=Set.of("count","assert","drop","keep","sort","gsort","display",
        "clear","set","list","summarize","regress","save","use","preserve","restore","rename","recode","label","tabulate");
    private static final Set<String> LIST_COMMANDS=Set.of("drop","keep","sort","gsort","order","isid","list",
        "summarize","tabulate","regress","describe","browse","codebook");
    private static final class Start {
        final String command,word;
        final int argument;
        Start(String command,String word,int argument){
            this.command=command;this.word=word;this.argument=argument;
        }
    }
    private static Start commandStart(CharSequence text){
        // A long or unresolved prefix is insufficient evidence of a new command.
        int end=Math.min(text.length(),1024),off=0;
        while(off<end&&Character.isWhitespace(text.charAt(off)))off++;
        Matcher pre=PREFIX.matcher(text);
        while(off<end&&pre.region(off,end).lookingAt())off=pre.end();
        Matcher word=WORD.matcher(text).region(off,end);
        if(!word.find()||word.end()==end&&end<text.length())return null;
        String command=Library.command(word.group(1));
        if(ASSIGNMENTS.contains(command)&&!WRITE_TAIL.matcher(text).region(word.end(),end).lookingAt()){
            // A duplicated command can obscure an otherwise clear assignment.
            CommandChecks.Repeat r=CommandChecks.repeat(text.subSequence(off,end).toString(),word.group(1),command);
            if(r==null||!r.certain||!WRITE_TAIL.matcher(text).region(off+r.offset+r.token.length(),end).lookingAt())return null;
        }
        int arg=word.end();
        while(arg<end&&Character.isWhitespace(text.charAt(arg)))arg++;
        return new Start(command,word.group(1),arg<end?arg:-1);
    }
    /** A name by itself, an option or an operator after a name is weak evidence. */
    private static boolean hasOperand(Start head,CharSequence text,boolean list){
        if(head.argument<0)return false;
        char first=text.charAt(head.argument);
        if(head.command.equals("display"))
            return Character.isLetterOrDigit(first)||"_~%(.`$".indexOf(first)>=0;
        return Character.isLetter(first)||"_`$".indexOf(first)>=0||list&&(first=='*'||first=='?');
    }
    /** A trailing * can finish a variable pattern. Never infer that from
     * multiplication in a filter, an option or an assignment. */
    private boolean wildcardList(){
        if(stmt.length()>1024)return false;
        Start head=commandStart(stmt);
        return head!=null&&head.argument>=0&&LIST_COMMANDS.contains(head.command)
            &&!ROW_FILTER.matcher(stmt).find()&&PLAIN_LIST.matcher(stmt).region(head.argument,stmt.length()).matches();
    }
    /** Only an apparent terminator is evidence of a break in a legal list.
     * Ignore explicit continuations, quoted examples and punctuation in a URL. */
    private static int commentMarker(String line,int slash){
        if(line.startsWith("///",slash))return -1;
        int start=slash+2,end=line.length();
        while(end>start&&Character.isWhitespace(line.charAt(end-1)))end--;
        boolean quote=false,url=false;
        for(int i=start;i<end;i++){
            char c=line.charAt(i);
            if(c=='"')quote=!quote;
            if(quote)continue;
            if(Character.isWhitespace(c))url=false;
            else if(c==':'&&line.startsWith("://",i))url=true;
            else if(c==';'&&!url&&(i==start||i+1==end||Character.isWhitespace(line.charAt(i-1))))return i;
        }
        return -1;
    }
    /** Recover definite command boundaries for later checks. When the text
     * can be one legal list or display, warn but keep Stata's actual parse. */
    private boolean separateCommand(String text){
        Start next=commandStart(text);
        if(next==null)return false;
        String cmd=next.command;
        boolean assignment=ASSIGNMENTS.contains(cmd);
        if(!assignment&&!NEXT_COMMAND.contains(cmd)&&!LIST_COMMANDS.contains(cmd))return false;
        Start prior=commandStart(stmt);
        if(prior==null)return false;
        String before=prior.command;
        if(assignment)return !OPEN_TEXT.contains(before);
        if(ASSIGNMENTS.contains(before)||CLOSED_COMMAND.contains(before)
            ||(before.equals("drop")||before.equals("keep"))&&ROW_FILTER.matcher(stmt).region(0,Math.min(1024,stmt.length())).find())
            return true;
        boolean display=before.equals("display");
        if(!display&&!LIST_COMMANDS.contains(before))return false;
        boolean count=cmd.equals("count")&&next.argument>=0
            &&QUALIFIED_COUNT.matcher(text).region(next.argument,Math.min(text.length(),1024)).lookingAt();
        if(display&&count)return true;
        boolean call=(LIST_COMMANDS.contains(cmd)||cmd.equals("display"))&&next.word.length()>=2&&hasOperand(next,text,!display);
        if(!(count||call)||!hasOperand(prior,stmt,!display))return false;
        String why=display?"The word "+next.word+" can become part of the display expression.":
            "This can be a valid variable list. "+(before.equals("drop")?
                "If "+next.word+" names a variable, this command can drop it too.":
                "Check whether "+next.word+" is meant to be a variable name.");
        warn(commentSemi,commentSemi+1,"DELIM","Check where this command ends",
            "Stata ignores this semicolon after // and reads line "+scanned+" as part of the same command. "+why+
            " If you intended two commands, move the semicolon before //.","");
        return false;
    }
    private void commentDelimiter(int pos){
        warn(pos,pos+1,"DELIM","Semicolon inside a // comment","Stata ignores this semicolon. To end the command here, put the semicolon before //.","");
    }
    private void missingSemicolon(int from,int hidden){
        if(hidden>=0){commentDelimiter(hidden);return;}
        Item last=items.isEmpty()?null:items.get(items.size()-1);
        if(last!=null&&last.pos>=from)from=last.pos;
        warn(from,Math.min(doc.lineEnd(doc.line(from)),from+8),"DELIM","Missing semicolon","The active delimiter requires a semicolon. Put it at the end of the command, before any // comment.","");
    }
    private void push(int pos,String s){
        if(commentSemi>=0&&!s.isBlank()){
            if(separateCommand(s)){
                commentDelimiter(commentSemi);
                flush(doc.line(commentSemi));
            }
            commentSemi=-1;
        }
        if(statementStart<0){if(s.isBlank())return;statementStart=pos;}
        while(statementStart+stmt.length()<pos)stmt.append(' ');
        stmt.append(s);
    }
    private void flush(){flush(scanned);}
    private void flush(int line){
        commentSemi=-1;
        if(statementStart>=0){
            int start=statementStart;statementStart=-1;
            String s=stmt.toString();stmt.setLength(0);statement(start,s,line);
        }
    }
    private void statement(int pos,String raw,int line){
        int lead=0,stop=raw.length();
        while(lead<stop&&Character.isWhitespace(raw.charAt(lead)))lead++;
        while(stop>lead&&Character.isWhitespace(raw.charAt(stop-1)))stop--;
        if(stop<=lead)return;
        ignore.statement(doc,pos,pos+raw.length());
        pos+=lead;
        // The masked span keeps source offsets. A final string leaves only its opening marker after trimming.
        if(stop-lead>80000){
            historyGap=items.size();
            allocationBoundary=items.size();allocated=0;
            note(pos,pos+10,"LIMIT","Long command skipped","This statement was not checked. It exceeds 80,000 UTF-16 units after masking strings and comments and trimming leading and trailing whitespace. Check smaller sections.","");return;
        }
        items.add(new Item(pos,raw.substring(lead,stop),line,false));
    }
    private String starText="";
    private static final Pattern QUOTED=Pattern.compile("`\".*?\"'|\"[^\"]*\""),CUT=Pattern.compile("(?:^|\\s)//.*|;.*"),STARTS=rx("^(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))++"),CHOICE=rx("^(?:drop|keep)\\s+if\\b(.*)$"),
        OPEN=rx("^\\W*(?:by(?:s(?:o(?:rt?)?)?)?\\s+[\\w\\s()]+(?:,\\s*s\\w*\\s*)?:|"+"(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++|$))++|else|(?:xi|svy)\\b[^:]*:|(?:foreach|forv\\w*|wh(?:i(?:le?)?)?)\\b.*\\{)\\s*$"),IF=rx("^\\W*(?:else\\s+)?if\\b(.*)$");
    /** The line in the comment is code that somebody expects to run. A sentence is not, and neither is the second line of a command that was commented out. */
    private static boolean hidden(String before,String line){
        String first=CUT.matcher(QUOTED.matcher(Rx.replaceAll(before,"\\s+"," ")).replaceAll("~")).replaceAll("").strip();
        // * eststo m1: ///
        if(first.endsWith(":")||OPEN.matcher(first).find())return false;
        Matcher m=IF.matcher(first);
        if(m.find()){Expression e=Guards.condition(m.group(1));if(e!=null&&e.kind!=Expression.Kind.NAME)return false;}
        String code=STARTS.matcher(CUT.matcher(QUOTED.matcher(line).replaceAll("~")).replaceAll("").strip()).replaceFirst("");
        var a=new Guards.Note(code).assign();
        if(a!=null)return code.startsWith("egen")||a.result()!=null&&(!a.some()||a.where()!=null||a.ranged());
        m=CHOICE.matcher(code);return !m.find()||Guards.condition(m.group(1))!=null;
    }
    /** A comment line outside #delimit ;. Stata still looks for a slash-star in it, for example in * c:/data/*.dta. */
    private void star(int n,int pos,String raw){
        int notice=ignore.enabled&&!starMore?raw.indexOf('*'):-1;
        if(!starMore)starText=raw;
        if(starMore&&HIDDEN.matcher(raw).find()&&hidden(starText,raw))
            warn(pos,doc.lineEnd(n),"STAR","The comment above hides this line","The line above starts with * and ends with ///, so this line is part of the comment and does not run. Remove the /// if the line should run.","");
        starMore=false;
        if(raw.indexOf('/')<0){
            if(notice>=0)ignore.comment(doc,pos+notice,pos+raw.length(),false);
            return;
        }
        boolean quote=false;int first=-1;
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i),next=i+1<raw.length()?raw.charAt(i+1):0;
            if(!comments.isEmpty()){
                if(c=='/'&&next=='*'){comments.push(pos+i);i++;}
                else if(c=='*'&&next=='/'){
                    comments.pop();i++;
                    if(notice>=0&&comments.isEmpty())notice=i+1;
                }
            }else if(c=='"')quote=!quote;
            else if(quote)continue;
            else if(c=='/'&&next=='*'){
                if(notice>=0)ignore.comment(doc,pos+notice,pos+i,false);
                comments.push(pos+i);first=pos+i++;
            }
            else if(c=='/'&&next=='/'&&(i==0||Character.isWhitespace(raw.charAt(i-1)))){starMore=raw.startsWith("///",i);break;}
        }
        if(!comments.isEmpty())opened=first;
        else if(notice>=0)ignore.comment(doc,pos+notice,pos+raw.length(),false);
    }
    private int braces;
    /** How many more braces this line of Mata opens than it closes. */
    private static int braces(String s){
        int n=0;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(s.startsWith("`\"",i)){int e=s.indexOf("\"'",i+2);if(e<0)break;i=e+1;}
            else if(c=='"'){int e=s.indexOf('"',i+1);if(e<0)break;i=e;}
            else if(s.startsWith("//",i))break;
            else if(s.startsWith("/*",i)){int e=s.indexOf("*/",i+2);if(e<0)break;i=e+1;}
            else if(c=='{')n++;else if(c=='}')n--;
        }
        return n;
    }
    /** `"`: dir . files "*.do"'"' holds a macro function with quotes of its own. Where it ends, or -1. */
    private static int function(String s,int from){
        boolean quote=false;int depth=0,round=0;
        for(int i=from;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='"')quote=!quote;else if(quote)continue;
            else if(c=='(')round++;else if(c==')')round--;
            // `=string(r(mean),"%9.2f"' lacks a bracket.
            else if(c=='`')depth++;else if(c=='\''&&--depth==0)return round!=0&&s.startsWith("`=",from)?-1:i;
        }
        return -1;
    }
    /** Consume a pending directive on the header, before skipping a non-Stata block. */
    private void header(int pos,String raw,int from,Matcher m,int firstGroup){
        if(!ignore.enabled)return;
        int end=pos+raw.length();
        for(int g=firstGroup;g<=m.groupCount();g++)if(m.start(g)>=0){
            int base=raw.indexOf(m.group().charAt(0),from);
            ignore.comment(doc,pos+base+m.start(g),end,false);
            break;
        }
        ignore.statement(doc,pos+from,end);
    }
    /** A literal set obs stays useful through assignments. An unknown command, branch, frame,
     * skipped statement or embedded block breaks that proof. Each intervening item is visited at most once. */
    private static final Pattern INPUT_START=rx(SIMPLE_START+"inp(?:u(?:t)?)?\\b");
    private static final Pattern ROW_COUNT=rx("set?\\s++obs\\s++([0-9]{1,9})");
    private static final Pattern ROW_SETTING=rx("set?\\s++(?:seed|sortseed|more|varabbrev)\\s++\\w++");
    private static final Pattern ROW_COMMAND=rx(SIMPLE_START+"([a-z_]\\w*+)\\b");
    private static final Pattern INPUT_NAME=Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_]{0,127}+");
    private static final Set<String> SAME_ROWS=Set.of("generate","replace","sort","gsort","count","display","summarize",
        "assert","list","describe","label","format","order","rename","recast","compress","recode");
    private Item dataHeader;
    private int allocationBoundary,allocated,remaining,columns;
    private BitSet stringColumns;
    private int preallocated(){
        for(int i=items.size()-1;i>=allocationBoundary;i--){
            if((i&127)==0)checkpoint();
            Item item=items.get(i);
            if(item.foreign||item.key.length()>6000)return 0;
            // Stay in the lexical pass. Do not populate the editor's syntax cache by looking backwards.
            String key=item.key;
            if(key.indexOf('`')>=0||key.indexOf('$')>=0||key.indexOf('{')>=0||key.indexOf('}')>=0)return 0;
            Matcher word=ROW_COMMAND.matcher(key);
            if(!word.find())return 0;
            String command=Library.command(lower(word.group(1)));
            if(command.equals("set")){
                if(ROW_SETTING.matcher(key).region(word.start(1),key.length()).matches())continue;
                Matcher m=ROW_COUNT.matcher(key).region(word.start(1),key.length());
                return m.matches()&&!captured(lower(key.substring(0,word.start(1))))?Integer.parseInt(m.group(1)):0;
            }
            if(!SAME_ROWS.contains(command))return 0;
        }
        return allocated;
    }
    private int inputColumns(String text,int from){
        int end=text.indexOf("//",from);
        if(end>=0&&text.startsWith("///",end))return 0;
        String fields=text.substring(from,end<0?text.length():end).strip();
        if(fields.isEmpty()||fields.length()>80000)return 0;
        int count=0;boolean typed=false,string=false;
        for(String name:Rx.split(fields,"\\s+")){
            if(INPUT_TYPE.matcher(name).matches()){
                if(typed)return 0;
                typed=true;string=name.regionMatches(true,0,"str",0,3);continue;
            }
            if(!INPUT_NAME.matcher(name).matches())return 0;
            if(string){
                if(stringColumns==null)stringColumns=new BitSet();
                stringColumns.set(count);
            }
            typed=string=false;
            count++;
        }
        return typed?0:count;
    }
    /** Only count complete, one-line rows. Strings can contain spaces, comment syntax or the word end. */
    private static final Pattern DATA_CELL=Pattern.compile("\\s*+(\"[^\"]*+\"|(?!//|/\\*)[^\\s\"]++)(?=\\s|$)");
    private static final Pattern DATA_NUMBER=Pattern.compile(NUM+"|\\.[a-z]?");
    private boolean completeRow(String row){
        Matcher cell=DATA_CELL.matcher(row),number=DATA_NUMBER.matcher(row);int k=0;
        for(int i=0;i<columns;i++){
            if(!cell.region(k,row.length()).lookingAt())return false;
            if((stringColumns==null||!stringColumns.get(i))&&!number.region(cell.start(1),cell.end(1)).matches())return false;
            k=cell.end();
        }
        return k==row.length();
    }
    private void openBlock(Item item){
        Matcher input=INPUT_START.matcher(item.key);
        if(input.find()){
            dataHeader=item;stringColumns=null;
            remaining=semi?0:preallocated();
            columns=remaining>0?inputColumns(item.key,input.end()):0;
            if(columns==0)remaining=0;
            allocated=remaining;
        }else{
            allocated=0;
            note(item.pos,item.pos+item.key.length(),"LANG","Embedded block skipped","Code in other languages is outside the Stata checks.","");
        }
        items.add(item);allocationBoundary=items.size();foreign=true;
    }
    private void closeData(boolean ended){
        Item h=dataHeader;dataHeader=null;foreign=false;
        if(ended||remaining>0)allocated=0;
        h.fixedRows=allocated;
        if(allocated>0)note(h.pos,h.pos+h.key.length(),"LANG","Command checks skip input rows",
            "Command checks resume after "+allocated+" preallocated input "+(allocated==1?"row":"rows")+". Some checks can still use the row values.","");
        else if(ended)note(h.pos,h.pos+h.key.length(),"LANG","Command checks skip input rows",
            "Command checks resume after the end marker. If input filled preallocated rows earlier, later commands up to that marker were skipped. Some checks can still use the row values.","");
        else note(h.pos,h.pos+h.key.length(),"LANG","Later Stata commands may be unchecked",
            "DoAI could not determine where input stops. The rest of the file was skipped. Verify the row count and check later commands separately.","");
    }
    private void scanLine(int n){
        int pos=doc.lineStart(n);String raw=doc.row(n);String trimmed=raw.strip();
        // A fresh directive cannot end the preceding command. Recover here so the new delimiter takes effect.
        if(semi&&statementStart>=0&&comments.isEmpty()&&!multilineQuote&&nestedQuote==0&&!starComment
            &&trimmed.startsWith("#")&&DELIMIT.matcher(trimmed).matches()){
            int from=statementStart,hidden=commentSemi;
            flush(n-1);missingSemicolon(from,hidden);
        }
        if(foreign){
            if(braces>0){braces+=braces(raw);if(braces<=0){braces=0;foreign=false;}}
            else if(END.matcher(raw).matches()){if(dataHeader!=null)closeData(true);else foreign=false;}
            else if(dataHeader!=null&&remaining>0&&!trimmed.isEmpty()){
                if(!completeRow(trimmed))allocated=remaining=0;
                else if(--remaining==0){dataHeader.fixedEnd=pos+raw.length();closeData(false);}
            }
            return;
        }
        if(comments.isEmpty()&&!starComment&&statementStart<0){
            if(trimmed.isEmpty()){starMore=false;return;}
            if(!semi&&(starMore||trimmed.charAt(0)=='*')){star(n,pos,raw);return;}
            if(trimmed.charAt(0)=='#'){
                Matcher d=DELIMIT.matcher(trimmed);if(d.matches()){header(pos,raw,0,d,2);semi=d.group(1).equals(";");return;}
            }
            // The pattern runs for every line of the file, so a look at the first letter comes first.
            Matcher h=null;
            if("cqnmCQNM".indexOf(trimmed.charAt(0))>=0&&trimmed.indexOf('{')>0&&(h=MATA.matcher(trimmed)).find())braces=1;
            if("cqnmpjiCQNMPJI".indexOf(trimmed.charAt(0))>=0&&(braces>0||(h=FOREIGN.matcher(trimmed)).find())){
                header(pos,raw,0,h,1);
                openBlock(new Item(pos,trimmed,n,true));return;
            }
        }
        if(comments.isEmpty() && !semi && raw.indexOf('"')<0 && raw.indexOf('/')<0&&raw.indexOf('$')<0){
            if(statementStart<0)statement(pos,raw,n);else {push(pos,raw);flush();}
            if(!trimmed.isEmpty())continuation=-1;return;
        }
        boolean quote=multilineQuote,more=false,endsStar=false;int nested=nestedQuote,from=0,qpos=0,maskedSemi=-1;
        char[] safe=raw.toCharArray();
        boolean started=statementStart>=0;
        for(int i=0;i<safe.length;i++){
            char c=raw.charAt(i),next=i+1<raw.length()?raw.charAt(i+1):0;
            if(starComment){
                if(i==0&&starAt>=0&&HIDDEN.matcher(raw).find()&&hidden(doc.text.substring(starAt,pos),raw)){
                    int a=starAt,row=doc.line(a);starAt=-1;
                    // Copying the proposed replacement must keep the analyst's comment.
                    int end=doc.lineEnd(row);
                    warn(a,end,"STAR","This comment hides line "+n,"Under #delimit ; a comment that starts with * goes on until the next semicolon, so line "+n+" does not run. End the comment with a semicolon.",doc.text.substring(a,end)+";");
                }
                safe[i]=' ';
                if(c==';'){starComment=false;from=i+1;started=false;}
                continue;
            }
            if(!comments.isEmpty()){
                safe[i]=' ';
                if(c=='/'&&next=='*'){comments.push(pos+i);safe[++i]=' ';}
                else if(c=='*'&&next=='/'){
                    comments.pop();safe[++i]=' ';
                    if(comments.isEmpty()&&opened>=0){
                        int row=doc.line(opened),code=0;for(int k=row+1;k<n&&code==0;k++)if(!doc.row(k).isBlank()&&!doc.row(k).stripLeading().startsWith("*"))code=k;
                        if(code>0)warn(opened,opened+2,"STAR","This /* hides the lines down to "+n,"Stata looks for /* in a line that starts with * as well. The comment goes on until line "+n+", so line "+code+" does not run. Leave a space between / and *, or put the text in quotes.","");
                        opened=-1;
                    }
                }
                continue;
            }
            if(nested>0){
                safe[i]=' ';
                if(c=='`'&&next=='"'){nested++;safe[++i]=' ';}
                else if(c=='`'&&(next==':'||next=='=')&&function(raw,i)>0){int e=function(raw,i);Arrays.fill(safe,i,e+1,' ');i=e;}
                else if(c=='"'&&next=='\''){nested--;safe[++i]=' ';}
            }else if(quote){
                safe[i]=' ';if(c=='"')quote=false;
            }else if(c=='/'&&next=='*'){
                comments.push(pos+i);safe[i]=' ';safe[++i]=' ';
            }else if(c=='`'&&next=='"'){
                nested=1;started=true;qpos=i;safe[i]='~';safe[++i]=' ';
            }else if(c=='"'){quote=true;started=true;qpos=i;safe[i]='~';}
            else if(c=='/'&&next=='/'&&(i==0||Character.isWhitespace(raw.charAt(i-1)))){
                ignore.comment(doc,pos+i,pos+raw.length(),!started);
                if(semi&&started&&raw.indexOf(';',i+2)>=0){
                    int last=i-1;
                    while(last>=from&&Character.isWhitespace(safe[last]))last--;
                    boolean qualifier=last>from&&(last==from+1||Character.isWhitespace(safe[last-2]))
                        &&(raw.regionMatches(true,last-1,"if",0,2)||raw.regionMatches(true,last-1,"in",0,2));
                    if(last>=from&&!qualifier&&"=+-/^&|!<>,([:".indexOf(safe[last])<0){
                        int mark=commentMarker(raw,i);
                        if(mark>=0){maskedSemi=pos+mark;endsStar=safe[last]=='*';}
                    }
                }
                more=!semi&&raw.startsWith("///",i);if(more&&(statementStart>=0||!raw.substring(0,i).isBlank()))continuation=pos+i;
                Arrays.fill(safe,i,safe.length,' ');break;
            }else if(c=='*'&&!started){
                int until=semi?raw.indexOf(';',i):-1;
                ignore.comment(doc,pos+i,pos+(until<0?raw.length():until),false);
                if(until<0){starComment=semi;if(semi)starAt=pos+i;Arrays.fill(safe,i,safe.length,' ');break;}
                Arrays.fill(safe,i,until,' ');i=until-1;
            }else if(c=='$'&&next=='{'){
                int end=raw.indexOf('}',i+2);
                if(end>=0){
                    boolean name=true;for(int k=i+2;k<end&&name;k++){char x=raw.charAt(k);name=Character.isLetterOrDigit(x)||x=='_'||x=='`'||x=='\'';}
                    // ${rate} and ${year} are two different macros, so keep the name.
                    if(name&&end>i+2){safe[i+1]='_';safe[end]='_';}else{safe[i]='~';Arrays.fill(safe,i+1,end+1,' ');}
                    i=end;
                }
                started=true;
            }else if(c==';'&&semi){
                push(pos+from,new String(safe,from,i-from));flush();from=i+1;started=false;
                Matcher d=raw.indexOf('#',from)<0?null:DELIMIT.matcher(raw.substring(from).strip());
                if(d!=null&&d.matches()){header(pos,raw,from,d,2);semi=d.group(1).equals(";");multilineQuote=false;nestedQuote=0;openingQuote=-1;return;}
            }else if(!Character.isWhitespace(c))started=true;
        }
        if(semi){
            multilineQuote=quote;nestedQuote=nested;
            if(!quote&&nested==0)openingQuote=-1;else if(openingQuote<0)openingQuote=pos+qpos;
        }
        if((quote||nested>0)&&!semi&&!(nested==0&&statementStart<0&&qpos>0&&raw.indexOf("//",qpos)<0&&raw.indexOf("/*",qpos)<0&&FREE.matcher(raw.substring(0,qpos)).matches()&&(!raw.substring(qpos+1).isBlank()||!FIGURES.matcher(raw.substring(0,qpos)).matches())))warn(pos+qpos,pos+raw.length(),"QUOTE","Check the closing quote","A string reaches the end of this line. Verify the closing quote.","");
        push(pos+from,new String(safe,from,safe.length-from));
        if(maskedSemi>=0&&(!endsStar||wildcardList()))commentSemi=maskedSemi;
        if(!more&&!trimmed.isEmpty())continuation=-1;
        if(!semi&&!more&&comments.isEmpty())flush();
    }
    private static final Pattern MAKES=Pattern.compile("\\b(?:xi|statsby|bootstrap)\\b");
    /** Read the same prefix boundaries as Parsed. In bysort capital: cap is part of a name. */
    static boolean captured(String prefix){
        if(!prefix.contains("cap"))return false;
        Matcher pre=PREFIX.matcher(prefix);int off=0;
        while(off<prefix.length()&&pre.region(off,prefix.length()).lookingAt()){
            if(prefix.startsWith("cap",off))return true;
            off=pre.end();
        }
        return false;
    }
    private static final Pattern TICK=rx("\\bparse\\s*\\(\\s*`\\s*\\)"),CONREN=rx("^set?\\s+conren\\b"),ALONE=rx("^(?:else|"+SIMPLE_PREFIX+"(?:\\s++"+SIMPLE_PREFIX+")*+)\\s*+$");
    private boolean straight;
    /** DUPVAR is going to say that a line above has made this variable. */
    boolean repeated(String v){return straight&&defined.containsKey(v);}
    private static int cmdLength(String s){int i=0;while(i<s.length()&&!Character.isWhitespace(s.charAt(i)))i++;return i;}
    /** A slash followed by a wildcard can hide the rest of a do-file.
     * Only quote a complete, literal pattern attached to the directory. */
    private static final Pattern DIRECTORY_PATTERN=rx("dir[ \\t]++([\\p{L}\\p{M}\\p{N}_.:/\\\\+-]+(/\\*(?:[\\p{L}\\p{M}\\p{N}_?*+-]*+\\.[\\p{L}\\p{M}\\p{N}_.?*+-]++)?))(?:[ \\t]++(\\*/))?(?=[ \\t]*+(?:$|//|,|;))");
    private int directoryComment=-1;
    private void directoryPattern(int pos,String s){
        int slash=pos+s.length();
        if(!doc.text.startsWith("/*",slash))return;
        int end=doc.lineEnd(doc.line(pos));
        if(end-pos>4096||slash>=end)return;
        Matcher m=DIRECTORY_PATTERN.matcher(doc.text).region(pos,end);
        if(!m.lookingAt()||m.start(2)!=slash)return;
        String fix=doc.text.substring(pos,m.start(1))+"\""+m.group(1)+"\"";
        if(!comments.isEmpty()&&comments.peekLast()==slash){
            directoryComment=slash;
            err(pos,m.end(1),"COMMENT","A directory pattern opens a block comment",
                "Stata reads /* as a comment, so later lines can be hidden. To list the matching files, quote the whole path. Closing the comment alone leaves out the wildcard.",fix);
        }else if(m.start(3)>=0&&m.end(2)>slash+2){
            warn(pos,m.end(3),"COMMENT","The wildcard is inside a comment",
                "Stata sees only the directory. To list the matching files, remove the comment terminator and quote the whole path.",fix);
        }
    }
    private static final Set<String> PLOTS=Set.of("twoway","graph","scatter","line","tw","two","gr","sc");
    /** Values can reach a stored program before parse visits its header.
     * Accept the same literal names here as in the main pass. */
    static boolean literalProgram(String s){
        return !PROGRAM_DROP.matcher(s).matches()&&literalProgram(PROGRAM.matcher(s),s);
    }
    private static boolean literalProgram(Matcher m,String s){
        return m.find()&&(m.end(1)==s.length()||"`$".indexOf(s.charAt(m.end(1)))<0)&&!Set.of("dir","drop","dro","list","define","def","de","properties","classutil").contains(m.group(1));
    }
    private void parse(Item item,boolean skipped){
        item.inProgram=program>=0;
        String key=item.key;Parsed syntax=item.syntax();boolean memo=item.memo&&item.shared;
        int pos=item.pos,start=pos;
        commands.report(this,doc,syntax.prefix,pos,start,key);
        pos+=syntax.skip;
        String s=syntax.body;
        if(syntax.alone&&opens())
            err(start,start+key.length(),"LOOP","Missing opening brace","End this line with {. Stata does not connect "+key+" with a brace on the next line, so the block always runs"+(key.equalsIgnoreCase("else")?"":", as if "+key+" was not there")+".","{");
        if(s.isEmpty())return;
        boolean prefixed=syntax.skip!=0,macro=syntax.macro;
        String name=syntax.name,cmd=syntax.command;
        if(cmd.equals("version")){
            Matcher v=VERSION.matcher(s);if(v.matches()){
                // A newer version inside a block may never run, so it cannot end the older one.
                boolean old=Integer.parseInt(v.group(1))<8;oldVersion|=old;versioned=true;
                if(old||blocks.isEmpty())legacy=old;
            }
        }
        String prefix=syntax.head;boolean otherFrame=syntax.frameAt>=0,captured=captured(prefix);
        if(aside!=null){guards.frame(aside,this::resetFrame);aside=null;}
        // frame put id if n > 0, into(b): the condition is about the data as they are here. What the line does counts from the next one on.
        if(otherFrame||cmd.equals("frame")){if(!otherFrame&&PUTS.matcher(s).find())aside=s;else guards.frame(otherFrame?"":s,this::resetFrame);}
        commands.report(this,doc,syntax.repeat,pos,start,key);
        if(!otherFrame)commands.observe(cmd,s,syntax.variable,syntax.note,captured||!blocks.isEmpty()||macro);
        boolean outside=foreign(name);
        if(!otherFrame){
            guards.next(doc.line(pos),syntax.note,cmd,prefix,outside,program>=0);origin.visit(s,cmd,syntax.note,outside);
            if(cmd.equals("drop")&&(s.indexOf('<')>=0||s.indexOf('>')>=0))logic.stays(pos,s,syntax.note,SPECIAL);
        }
        boolean guarded=prefixed||macro||!blocks.isEmpty()||program>=0;straight=!guarded&&syntax.linear;
        conditions.context(pos,s,cmd,syntax.note,blocks.size(),captured,!prefix.contains("by")&&!otherFrame);
        // xi: and statsby: create variables that the command after them does not name.
        if(blocks.isEmpty()&&program<0&&!otherFrame&&(prefix.isEmpty()||!MAKES.matcher(prefix).find()))conditions.names(pos,s,cmd,syntax.note,captured,outside);else conditions.unsure();
        logic.context(pos,s,cmd,macro,syntax.note);
        if(cmd.equals("dir"))directoryPattern(pos,s);
        if(!otherFrame){
            silent.context(pos,s,cmd,name,syntax.note,prefixed?key.substring(0,syntax.skip):"",program>=0);
            // The data of the project have the real names.
            String real=written==null?s:written.get(at).key.substring(syntax.skip);
            order.visit(pos,real,cmd,project);
            if(project!=null)project.visit(pos,real,cmd,blocks.isEmpty()&&program<0&&!captured);
        }else logic.resetFrame();
        if(!straight)defined.clear();
        use.preserve(this,doc,pos,syntax,program>=0,!blocks.isEmpty());
        if(cmd.equals("clear")&&program<0&&blocks.isEmpty()&&CLEAR_PROGRAMS.matcher(s).matches())clearPrograms();
        if(cmd.equals("program")){
            Matcher drop=PROGRAM_DROP.matcher(s),m=PROGRAM.matcher(s);
            if(drop.matches()){
                if(program<0&&blocks.isEmpty()){
                    String removed=drop.group(1);
                    if(removed.equals("_all"))clearPrograms();
                    else{
                        use.drop(removed);dropped.put(removed,at);
                        if(spelled.remove(removed)&&spelled.stream().noneMatch(removed::equalsIgnoreCase))programs.remove(lower(removed));
                    }
                }
            }else if(literalProgram(m,s)){
                use.define(m.group(1));programs.add(lower(m.group(1)));spelled.add(m.group(1));outerLegacy=legacy;versioned=false;program=pos;
            }else if(blocks.isEmpty()&&(m=PROGRAM_MACRO.matcher(s)).find()){
                // program `nm'. Inside a loop Stata stops at end, so no program comes from there.
                Set<String> all=fixed().each(doc.text.substring(pos+m.start(1),pos+m.end(1)),at);boolean read=all!=null;
                if(read)for(String x:all)if(Library.NAME.matcher(x).matches()){use.define(x);programs.add(lower(x));spelled.add(x);}else read=false;
                if(!read)unnamed=at;
                outerLegacy=legacy;versioned=false;program=pos;
            }
        }
        if(cmd.equals("end")){if(program>=0)legacy=outerLegacy;program=-1;}
        String spelling=name.isEmpty()?"":s.substring(0,name.length());
        boolean exit=EXIT.contains(spelling)&&!programs.contains(name);
        // A lone e can be the start of a longer word while someone types it.
        if(exit&&name.length()<4)replayable=false;
        if(exit&&program>=0&&blocks.isEmpty()&&!captured&&!otherFrame&&!macro
            &&(prefix.isEmpty()||STARTS.matcher(prefix).matches()))use.stopped();
        if(exit&&program<0&&blocks.isEmpty()&&!otherFrame&&(name.length()==4||!doc.editable||pos+s.length()!=doc.end)){ended=true;return;}
        // The list of programs in the file comes last: it reads the whole text.
        if((!spelling.equals(name)||programs.contains(name)&&!db.all.contains(name))&&!spelled.contains(spelling)&&wrong(spelling,name)&&!below().contains(spelling)&&!elsewhere(pos,name,spelling)){
            String right=name;if(programs.contains(name))for(String x:spelled)if(x.equalsIgnoreCase(name))right=x;
            String effect=captured?" The capture prefix lets later lines run after the error.":" Stata stops with an unrecognized command error.";
            warn(pos,pos+name.length(),"TYPO","Did you mean "+right+"?","Stata tells capital letters from small ones, so "+spelling+" is not "+right+"."+effect,right);
        }
        if(!name.isEmpty()&&!exit&&!db.all.contains(name)&&!programs.contains(name)&&!CAPITALS.contains(spelling)&&!known(pos,name,spelling)&&!supplied(pos,name,spelling)){
            int before=out.size();
            if(db.community.containsKey(name)){
                if(packageNotes.add(name))note(pos,pos+name.length(),"SSC","Check the package for "+spelling,
                    "The community index lists "+db.community.get(name)+". The local folders have no matching command. Check for a custom path."+lookup(spelling),"");
            }else{
                String suggestion=db.typo(name);
                if(!suggestion.isEmpty())warn(pos,pos+name.length(),"TYPO","Did you mean "+suggestion+"?","No match for "+spelling+" in the local or community index. Check its spelling.",suggestion);
                else warn(pos,pos+name.length(),"UNKNOWN","Unrecognized command "+spelling,
                    program<0&&dropped.containsKey(spelling)?namedDrop(spelling)+lookup(spelling):
                    lastReset(spelling)>=0?"Check that "+spelling+" is defined after programs are cleared or dropped."+lookup(spelling):
                    below().contains(spelling)?"This file defines "+spelling+" further down. A program must be defined before the line that uses it.":
                    "DoAI could not find this name"+(own==null?"":" in Stata's folders or in the do-files and ado-files of this project")+
                    ". Check the spelling and line continuations."+lookup(spelling),"");
            }
            if(program>=0&&out.size()>before)use.deferred(spelling,out.get(before),!skipped);
        }
        if(!skipped&&spelled.contains(spelling))use.call(spelling,pos,program>=0);
        if(macro){
            int at=s.indexOf('`');
            // In parse(`) the backtick is a character to split at.
            if(at>=0&&cmd.equals("gettoken")&&TICK.matcher(s).find())at=-1;
            if(at>=0&&s.chars().filter(c->c=='`').count()>s.chars().filter(c->c=='\'').count())
                warn(pos+at,pos+at+8,"MACRO","Unclosed local reference","Open a local reference with a backtick and close it with a straight apostrophe.","");
        }
        if(syntax.shallow){if(s.endsWith("}")&&s.indexOf('{')<0&&!blocks.isEmpty()&&old())close();return;}
        if(!guarded&&cmd.equals("drop")&&!Rx.matches(s,"(?i)^drop\\s+(if|in)\\b.*")){
            String[] words=Rx.split(s,"\\s+");
            for(int i=1;i<words.length;i++){String w=words[i];if(!Library.NAME.matcher(w).matches()){defined.clear();break;}defined.remove(w);
                if(w.length()>=2&&"_merge".startsWith(w))defined.remove("_merge");
            }
        }else if(!guarded&&cmd.equals("rename")){
            Matcher m=RENAME.matcher(s);
            if(m.matches()){defined.remove(m.group(1));defined.put(m.group(2),doc.line(pos));}else defined.clear();
        }
        if(!guarded&&syntax.variable!=null){
            String var=syntax.variable;
            Integer orig=defined.put(var,doc.line(pos));
            if(orig!=null)warn(pos+syntax.varOffset,pos+syntax.varOffset+var.length(),"DUPVAR",var+" may already exist","Line "+orig+" created "+var+". Use replace only if overwriting it is intentional.","");
        }
        if(cmd.equals("duplicates")&&DUP.matcher(s).find()&&!silent.same(s)&&values().missing(at,">alike")!=Range.NEVER)warn(pos,pos+name.length(),"DUP","Different records may be dropped",
            "Inspect differences outside the key before keeping one record per group.","");
        if((cmd.equals("if")||cmd.equals("else")||cmd.equals("while"))&&brace(s))
            err(pos,pos+name.length(),"LOOP","Missing opening brace",astray?"End this line with {. Stata does not look for the brace on the next line. It stops with an error, or it runs the block whatever the condition says.":
                "End this line with {. Stata does not look for the brace on the next line and stops with an error.","{");
        // Without the brace on the next line, the macro could hold one.
        if(macro&&(cmd.equals("foreach")||cmd.equals("forvalues"))&&syntax.repeat==null&&s.indexOf('{')<0&&opens())
            err(pos,pos+name.length(),"LOOP","Missing opening brace","End the header with { and put the body on the next line.","{");
        // Context above always runs. Only the independent findings below can be replayed.
        // Editing the input header or the list of statsby results can change the next test.
        // Masked comments and strings share a parse, but their original spelling can appear in a fix.
        if(memo)memo=doc.text.regionMatches(start,key,0,key.length());
        memo&=syntax.cacheable&&inputBlock<0&&!afterStatsby()&&(at==0||!items.get(at-1).foreign);
        String state=memo?guards.state(key)+origin.state(key):"";spot=pos;
        if(memo&&syntax.relative!=null&&syntax.state.equals(state)&&answered(syntax.asked)){
            if(!syntax.relative.isEmpty()){
                int n=doc.line(pos);for(Finding f:syntax.relative)out.add(f.move(n,pos));
            }
            if(syntax.braces)delimiters(s,pos,prefixed);
            return;
        }
        int prior=out.size();logic.quoted=false;asked=null;boolean grouped=grouped(pos,s,cmd);
        logic.independent(pos,s,cmd);
        if(!grouped)conditions.independent(pos,s,cmd,syntax.note);silent.independent(pos,s,cmd,syntax.note);
        if(cmd.equals("display")){
            Matcher m=STYLE.matcher(s);
            while(m.find()){
                String token=m.group(1);if(STYLES.contains(token))continue;
                String fix="";
                for(String v:List.of("text","result","error","input"))if(v.startsWith(lower(token))){fix=v;break;}
                String title=fix.equals("text")?"Use as text or as txt":fix.isEmpty()?"Check the display style":"Use as "+fix;
                err(pos+m.start(1),pos+m.end(1),"DSTYLE",title,"Follow as with text (or txt), result, error or input. Replace the style word only.",fix);
            }
        }
        int comma=s.indexOf(',');
        if(comma>=0&&!name.isEmpty()&&!macro&&!SKIP_OPTS.contains(cmd))options(s,cmd,pos);
        if(comma>=0&&(cmd.equals("sysuse")||cmd.equals("webuse")||cmd.equals("use"))){
            var m=CLEAR.matcher(s).region(comma+1,s.length());
            if(m.find())err(pos+m.start(),pos+m.end(),"LOADOPT","Separate the code after clear",
              "End the load command with clear. Put the next calculation on its own line.","clear");
        }
        boolean condition=CONDITION.matcher(s).find();
        String test=cmd.equals("if")||cmd.equals("else")?s.substring(0,inlineText(s)):s;
        if((condition||EXPRESSION.contains(cmd)&&(test.indexOf('&')>=0||test.indexOf('|')>=0))&&test.indexOf('=')>=0){
            var m=COMPARE.matcher(test);
            while(m.find()){
                // => has its own message below.
                if(m.end()<test.length()&&(test.charAt(m.end())=='>'||test.charAt(m.end())=='<'))continue;
                Matcher end=RIGHT.matcher(test).region(m.end(),test.length());int to=end.lookingAt()?end.end():m.end();
                equality(pos+m.start(1),pos+m.start(2),pos+to);
            }
            // Literal on the left, name on the right. Exclude assignments, named options and dynamic text.
            if(condition&&!macro&&(FILTERS.contains(cmd)||MODELS.contains(cmd))){
                int cut=comma<0?-1:topComma(test),stop=cut<0?test.length():cut;
                Matcher selector=SELECTOR.matcher(test).region(0,stop);
                if(selector.find()){
                    Matcher reversed=NUMBER_TEST.matcher(test).region(selector.end(),stop);
                    while(reversed.find())equality(pos+reversed.start(1),pos+reversed.start(2),pos+reversed.end());
                }
            }
        }
        boolean assignment=false;
        if(cmd.equals("generate")||cmd.equals("egen")||cmd.equals("replace")||cmd.equals("scalar")){
            Matcher m=ASSIGN.matcher(s);
            if(m.find()){
                assignment=true;
                if(m.group(3).equals("=="))err(pos+m.start(3),pos+m.end(3),"ASSIGN","Use = for assignment","Assign a value using one equal sign.","=");
                if(m.group(4).isBlank())err(pos+m.start(3),pos+s.length(),"EXPR","Expression missing","Supply an expression after = or use /// to continue.","");
            }else if(syntax.repeat==null&&!cmd.equals("scalar")&&!macro&&s.indexOf('=')<0&&MISSING_EQ.matcher(s).matches())
                warn(pos,pos+name.length(),"GEN","Check the assignment","Supply a variable name followed by = and an expression.","");
        }
        if(syntax.repeat==null&&(cmd.equals("foreach")||cmd.equals("forvalues")))loop(s,cmd,pos,macro);

        if(cmd.equals("merge")){
            Matcher m=MERGE.matcher(s);boolean using=USING.matcher(s).find();
            if(m.find()){
                if(m.group(1).equalsIgnoreCase("m:m"))warn(pos+m.start(1),pos+m.end(1),"MERGE","Check a many-to-many merge","Stata pairs observations in order within each key. Check isid and the intended merge type.","");
                if(!using&&!macro)err(pos,pos+name.length(),"USING","Missing using file","A merge needs a using data file after the key variables.","");
                if(!guarded&&using&&!NOGEN.matcher(s).find()){
                    Matcher ind=IND.matcher(s);String indicator=ind.find()?ind.group(1):"_merge";
                    Integer orig=defined.put(indicator,doc.line(pos));
                    if(orig!=null)warn(pos,pos+name.length(),"MERGEVAR","Check the merge indicator","Line "+orig+" may have created "+indicator+". Consider a distinct generate() name.","");
                }
            }
        }
        if(comma>=0&&VCE_MODELS.contains(cmd)){
            // A qualifier such as if inlist(x,1,2) can contain the first comma.
            int cut=topComma(s);
            if(cut>=0){
                String problem=Silent.varianceIssue(s.substring(cut+1),cmd);
                if(problem!=null)warn(pos+cut+1,pos+s.length(),"VCE","Check the variance options",problem,"");
            }
        }else if(comma>=0){
            String tail=lower(s.substring(comma+1));
            if(cmd.equals("summarize")&&tail.contains("meanonly")){
                List<String> opts=Arrays.asList(Rx.split(tail.strip(),"\\s+"));
                if(opts.contains("meanonly")&&opts.stream().anyMatch(x->!x.isEmpty()&&"detail".startsWith(x)))
                    err(pos+comma+1,pos+s.length(),"SUMOPT","Incompatible summary options","Choose either detail or meanonly.","");
            }else if(cmd.equals("reshape")&&!guarded&&Rx.matches(s,"(?i)^reshape\\s+(wide|long)\\s+\\S+.*")&&!Rx.matches(tail,".*\\bi\\s*\\(.*"))
                warn(pos+comma+1,pos+s.length(),"RESHAPE","Check the reshape identifier","Supply i() for a new reshape specification.","");
        }
        if(!grouped&&(condition||assignment||cmd.equals("else")||macro&&Logic.ASSIGNS.contains(cmd)&&!cmd.equals("scalar")&&Logic.equals(s)>0)&&(s.indexOf('>')>=0||s.indexOf('<')>=0||cmd.equals("summarize")&&s.indexOf('/')>=0))logic.risks(pos,s,cmd,syntax.note,RISK,SPECIAL);
        // svy, subpop(if age > 18): the condition stands in the prefix.
        if(prefix.contains("subpop")&&(prefix.indexOf('>')>=0||prefix.indexOf('<')>=0)){String head=key.substring(0,syntax.skip);logic.surveyed=cmd+"\n"+s;logic.risks(start,head,"svy",new Guards.Note(head),RISK,SPECIAL);logic.surveyed="";}
        // The patterns below run on every statement, so a look at the last or a needed character comes first.
        char close=s.isEmpty()?' ':s.charAt(s.length()-1);
        if((close=='f'||close=='F'||close<=' ')&&EQ_INCOMPLETE.matcher(s).find()&&!IF_NAME.contains(cmd))err(pos+s.length()-2,pos+s.length(),"IF","Incomplete if qualifier","A condition must follow if.","");
        // Stata accepts || at the end of a graph command.
        if(condition&&END_OP.matcher(test).find()&&!(PLOTS.contains(cmd)&&test.stripTrailing().endsWith("||")))err(pos+test.length()-1,pos+test.length(),"OP","Incomplete condition","The comparison or logical operator needs a right-hand expression.","");
        Matcher bad=OPERATOR.matcher(s);
        boolean suspect=s.indexOf('=')>=0&&bad.find();
        // `:list a === b' is the documented test that two lists match in order.
        while(suspect&&bad.group().equals("===")&&LIST_TEST.matcher(s.substring(0,bad.start())).find())suspect=bad.find();
        if(suspect){
            String sign=bad.group().equals("=>")?">=":bad.group().equals("=<")?"<=":"";
            if(sign.isEmpty()||!condition)warn(pos+bad.start(),pos+bad.end(),"OPERATOR","Check this operator","Check whether ==, >= or <= is appropriate.",sign);
            else err(pos+bad.start(),pos+bad.end(),"OPERATOR","Use "+sign+" here","In Stata the = comes last. It stops with an error at "+bad.group()+".",sign);
        }
        uneven=false;int kept=out.size();delimiters(s,pos,prefixed);
        // A brace opens or closes a block of this check, so what it says is new each time.
        if(!syntax.braces)kept=out.size();
        // ${rate} and $_rate_ have the same key, and only a text of a finding can tell them apart.
        if(memo&&!logic.quoted&&!uneven&&(kept==prior||key.indexOf("$_")<0)){
            // From here on the answers belong to the finding. The next line can be a kept one, and its questions must not be written into them.
            syntax.state=state;syntax.asked=asked;asked=null;
            if(kept==prior)syntax.relative=List.of();
            else{
                int n=doc.line(pos);List<Finding> relative=new ArrayList<>();
                for(int j=prior;j<kept;j++)relative.add(out.get(j).move(-n,-pos));
                syntax.relative=relative;
            }
        }
    }
    private static final Pattern GROUPED=Pattern.compile("[<>=]\\s*-?(\\d{1,3}(?:,\\d{3})+)(?![\\w.])");
    /** keep if price < 10,000: the comma starts the options, so the test is about 10 and the rest is an option that no command has. */
    private void equality(int left,int op,int right){
        // When a continuation crosses a line, mark just the operator so the paste is reversible.
        if(right>doc.lineEnd(doc.line(left))){left=op;right=op+1;}
        err(left,right,"EQ","Use == for comparison",
            "A single = cannot test equality in a condition. Use two equal signs.",doc.text.substring(left,op)+"="+doc.text.substring(op,right));
    }
    private boolean grouped(int pos,String s,String cmd){
        if(s.indexOf(',')<0||cmd.isEmpty()||cmd.equals("display")||cmd.startsWith("mat")||cmd.equals("putexcel"))return false;
        int c=topComma(s);if(c<1||!Character.isDigit(s.charAt(c-1)))return false;
        for(Matcher m=GROUPED.matcher(s);m.find();)if(m.start(1)<c&&c<m.end(1)){
            String n=m.group(1).replace(",","");
            err(pos+m.start(1),pos+m.end(1),"COMMA","Write "+n+" without the comma","Stata reads the comma as the start of the options, so "+m.group(1)+" is "+s.substring(m.start(1),c)+" with an unknown option behind it, and the command stops with an error.",n);return true;
        }
        return false;
    }
    private void resetFrame(){
        logic.resetFrame();order.clear();commands.reset();guards.forget();conditions.clear();conditions.unsure();silent.clear();
        if(project!=null)project.boundary();
    }
    /** Where a one-line "if exp local name text" starts its text, or the end of the statement.
     * The word local inside `: length local x' belongs to the condition. */
    private static int inlineText(String s){
        Matcher m=INLINE_TEXT.matcher(s);int depth=0,at=0;
        while(m.find()){
            for(;at<m.start();at++){char c=s.charAt(at);if(c=='`')depth++;else if(c=='\''&&depth>0)depth--;}
            if(depth==0)return m.start();
        }
        return s.length();
    }
    /** A bracket has no partner on a line with a macro. The texts of the macros decide, and they are not part of the statement. */
    private boolean uneven;
    private boolean single(String s,int pos){
        if(CONREN.matcher(s).find())return false;
        if(s.indexOf('`')<0&&s.indexOf('$')<0)return true;
        uneven=true;return !fixed().uneven(doc.text.substring(pos,Math.min(doc.text.length(),pos+s.length())),at);
    }
    /** Up to version 7 code can follow { on its line, and } can end a line of code. */
    private boolean old(){return legacy||program>=0&&!versioned&&called().contains(program);}
    private Set<Integer> called;
    /** Where the programs without a version of their own start that a program of version 6 or 7 uses. They run under that version. */
    private Set<Integer> called(){
        if(called!=null)return called;
        called=new HashSet<>();if(!OLD.matcher(doc.text).find())return called;
        Map<String,Set<String>> words=new HashMap<>();Map<String,Integer> open=new HashMap<>();Deque<Set<String>> from=new ArrayDeque<>();
        String name=null;int start=0;boolean old=false,own=false;Set<String> all=null;
        for(Item it:items){
            if(it.foreign)continue;
            Parsed p=it.syntax();
            if(p.command.equals("program")){
                Matcher m=PROGRAM.matcher(p.body);if(!m.find()||PROGRAM_DROP.matcher(p.body).matches())continue;
                name=lower(m.group(1));start=it.pos+p.skip;old=own=false;all=new HashSet<>();
            }else if(name!=null&&p.command.equals("end")){
                if(old)from.add(all);else if(!own){words.put(name,all);open.put(name,start);}
                name=null;
            }else if(name!=null){
                if(p.command.equals("version")){Matcher v=VERSION.matcher(p.body);if(v.matches()){own=true;old|=Integer.parseInt(v.group(1))<8;}}
                for(Matcher w=NAMES.matcher(it.key);w.find();)all.add(lower(w.group()));
            }
        }
        while(!from.isEmpty())for(String w:from.pop()){Integer at=open.remove(w);if(at!=null){called.add(at);from.add(words.get(w));}}
        return called;
    }
    private static final Pattern OLD=rx("\\bvers(?:i(?:on?)?)?\\s+[67]\\b"),NAMES=Pattern.compile("[A-Za-z_]\\w*");
    private void close(){guards.close();if(frameBlocks.remove(blocks.pop()))guards.back(this::resetFrame);}
    private void delimiters(String s,int pos,boolean prefixed){
        // A brace alone on its line opens a block that always runs.
        boolean control=(s.indexOf('{')>=0||s.indexOf('}')>=0)&&(CONTROL.matcher(s).find()||s.equals("{")||prefixed&&s.startsWith("{")||s.startsWith("`")&&s.endsWith("{"));
        Deque<Integer> stack=null;boolean loose=false;
        // In "if x local note {bf:text}" the braces belong to the text of the macro.
        int code=control&&s.indexOf('{')>0&&(s.regionMatches(true,0,"if",0,2)||s.regionMatches(true,0,"else",0,4))?inlineText(s):s.length();
        if(s.lastIndexOf('{',code)>=0&&code<s.length())code=s.length();
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if((c=='{'||c=='}')&&i>=code)continue;
            if(c=='{'&&control){
                // The loop belongs to the first brace.
                blocks.push(pos+i);guards.open(s.indexOf('{')==i?s:"",items,at);
                if(s.regionMatches(true,0,"frame",0,5))frameBlocks.add(pos+i);
                if(i+1<s.length()&&!old()){
                    err(pos+i,pos+i+1,"INLINE","Move the body to the next line","Stata skips code that follows { on the same line, or stops with an error. End the line at the brace.","");
                    if(program>=0&&!versioned&&s.endsWith("}"))inherited.add(out.get(out.size()-1));
                }
            }else if(c=='}'&&(i==0||control||i==s.length()-1&&!blocks.isEmpty()&&s.indexOf('{')<0&&old())){
                int opened=blocks.isEmpty()?pos:blocks.peek();
                if(blocks.isEmpty())err(pos+i,pos+i+1,"CLOSE","Unmatched closing brace","Check the preceding loop, condition or frame block.","");
                else close();
                // Stata stops here. In version 6 and 7 it leaves out the rest of the line without a message.
                // The block command _byobs takes its condition after the brace.
                String after=i>0||s.length()<2?"":s.substring(1).stripLeading();
                if(!after.isEmpty()&&!(legacy&&after.startsWith("*"))&&!(after.startsWith("if")&&doc.row(doc.line(opened)).strip().startsWith("_byobs")))err(pos,pos+1,"AFTER","Keep } on its own line","Start the next command on a separate line.","");
            }else if(c=='('||c=='['){
                if(stack==null)stack=new ArrayDeque<>();stack.push(i);
            }else if(c==')'||c==']'){
                if(stack==null||stack.isEmpty()||s.charAt(stack.pop())!=(c==')'?'(':'[')){
                    loose=loose||!single(s,pos);if(!loose)err(pos+i,pos+i+1,"PAIR","Unmatched "+c,"Check the order of parentheses and brackets.","");
                }
            }
        }
        if(stack!=null&&!stack.isEmpty()&&!loose&&single(s,pos))for(int i:stack){
            String closer=s.charAt(i)=='('?")":"]";
            err(pos+i,pos+s.length(),"PAIR","Missing "+closer,"The opening "+s.charAt(i)+" has no match. Continue a split command with ///.",closer);
        }
    }
    private static final Pattern HEADER=rx("^(?:else\\s+)?(?:if|wh(?:i(?:le?)?)?)\\b\\s*");
    /** The next line starts with a brace. */
    private boolean opens(){return at+1<items.size()&&!items.get(at+1).foreign&&items.get(at+1).syntax().body.startsWith("{");}
    /** The next line is a brace and nothing else. Stata runs such a block always. */
    private boolean lone(){return opens()&&items.get(at+1).key.strip().equals("{");}
    /** brace() could not read the condition to its end. */
    private boolean astray;
    private static final Pattern PUTS=rx("^frames?\\s+put\\b(?!.*\\{$)");
    private String aside;
    private static final Pattern NO_COMMAND=rx("^(?:(?:then|and|or)\\b|[&|=<>]).*$"),GROUPS=rx("^by\\w*\\s[^:]*:$"),FRAMED=rx("^frame\\s+(?!(?:dir|reset|pwf|list|describe|desc?r?i?b?|drop|create|copy|put|post|save|use|change|rename|prefix)\\s*:?$)\\w+\\s*:?$");
    /** A whole condition, with its opening brace on the next line. */
    private boolean brace(String s){
        astray=false;if(s.endsWith("{")||!opens())return false;
        
        Matcher m=HEADER.matcher(s);if(!m.find())return false;
        Expression e=Expression.read(s,m.end(),s.length());
        if(e!=null&&s.substring(e.shut).isBlank())return true;
        return astray=lone()&&(e==null||NO_COMMAND.matcher(s.substring(e.shut).strip()).matches());
    }
    /** by group: or frame name, with the block on the next line. */
    private void below(Item item){
        String k=item.key.strip();if(!k.endsWith(":")&&!FRAMED.matcher(k).matches()||!lone())return;int a=item.pos+item.key.indexOf(k);
        if(GROUPS.matcher(k).matches())err(a,a+k.length(),"LOOP","by does not take a block","Stata stops with an error. Put "+k+" before each command that needs it.","");
        else if(FRAMED.matcher(k).matches())err(a,a+k.length(),"LOOP","Missing opening brace","End this line with {. Stata does not look for the brace on the next line. It stops with an error, or it runs the block in the current frame.","");
    }
    private void loop(String s,String cmd,int pos,boolean macro){
        int brace=s.indexOf('{'),finish=brace<0?s.length():brace;
        if(cmd.equals("forvalues")){
            Matcher bad=FOR_IN.matcher(s);
            if(bad.find()){
                err(pos+bad.start(2),pos+bad.end(2),"FORIN","Use = and a range with forvalues","Write = before a range such as 1/10. For a list use foreach "+bad.group(1)+" in followed by the values.","");return;
            }
            Matcher m=FOR_NAME.matcher(s);
            if(!m.find()){
                String head=s.substring(0,finish);
                if(!macro&&head.indexOf('~')<0&&head.indexOf('=')<0){
                    err(pos,pos+cmdLength(s),"FORHEADER","Use a name and = before the range","Write forvalues i = 1/3 { and start the loop body on the next line.","");return;
                }
            }else{
                int at=m.end();String v=at<finish?s.substring(at,finish).stripTrailing():"";
                if(v.isEmpty()){
                    err(pos+Math.max(0,at-1),pos+at,"FORRANGE","Missing range","Supply a numeric range after =, for example 1/3.","");return;
                }
                if(!v.startsWith("=")&&!macro&&!RANGE.matcher(v).matches()){
                    if(Rx.matches(v,"[A-Za-z_]\\w*+(?:\\s++\\w++)++")){
                        err(pos+at,pos+at+v.length(),"FORLIST","Use foreach for this list","forvalues expects a numeric range. Use foreach with in for a list.",
                            v.length()<180?"foreach "+m.group(1)+" in "+v+" {":"");return;
                    }
                    if(NUM_CHARS.matcher(v).matches()){
                        String[] parts=Rx.split(v.replace(',',' ').strip(),"\\s+");
                        if(parts.length>1&&Arrays.stream(parts).allMatch(x->LITERAL.matcher(x).matches())){
                            String title="Use foreach for this list",replacement="foreach "+m.group(1)+" in "+String.join(" ",parts)+" {";
                            boolean consecutive=true;int first=0;
                            for(int i=0;i<parts.length;i++){
                                if(!Rx.matches(parts[i],"0|-?[1-9][0-9]{0,8}")){consecutive=false;break;}
                                int k=Integer.parseInt(parts[i]);if(i==0)first=k;
                                if(k!=first+i){consecutive=false;break;}
                            }
                            if(consecutive){
                                String range=parts[0]+"/"+parts[parts.length-1];
                                replacement="forvalues "+m.group(1)+" = "+range+" {";
                                title="Use "+range+" or foreach";
                            }
                            err(pos+at,pos+at+v.length(),"FORLIST",title,"forvalues needs a range after =. To visit the listed values in order use foreach "+m.group(1)+" in. Replace the header only.",replacement.length()<241?replacement:"");
                        }else{
                            boolean singleton=LITERAL.matcher(v).matches();
                            err(pos+at,pos+at+v.length(),"FORRANGE",singleton?"Give forvalues a start and end":"Check the numeric range",
                                "Use first/last, first(step)last, first second to last, or first second : last. For a list, use foreach.","");
                        }
                        return;
                    }
                }
            }
        }else if(!macro){
            Matcher e=FOREACH.matcher(s);
            if(!e.find())err(pos,pos+7,"EACH","Malformed foreach header","Specify the local name, then in or of and the list.","");
            else if(e.group(1).equalsIgnoreCase("of")){
                String body=e.end()<finish?s.substring(e.end(),finish).strip():"";
                String[] parts=Rx.split(body,"\\s+");String type=parts[0];
                int a=pos+e.end();
                if(!EACH_TYPES.contains(type)&&!type.equals("~"))
                    err(a,a+type.length(),"EACHTYPE","Check the list type after of","Use local, global, varlist, newlist or numlist after of. For literal items use in.","");
                else if(parts.length==1&&(type.startsWith("loc")||type.startsWith("glo")))
                    err(a,a+type.length(),"EACHNAME","Supply the macro name","After of local or of global specify the name holding the list.","");
            }
        }
        if(brace<0&&!macro)err(pos,pos+Rx.split(s,"\\s+",2)[0].length(),"LOOP","Missing opening brace","End the header with { and put the body on the next line.","{");
    }
    static String optionCommand(String s,String cmd){
        if(MODIFIERS.contains(cmd)){
            Matcher m=SUBCOMMAND.matcher(s);if(m.find())return cmd+"_"+lower(m.group(1));
        }
        return cmd;
    }
    static int topComma(String s){
        int depth=0;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='('||c=='[')depth++;else if(c==')'||c==']')depth--;
            else if(c==','&&depth==0)return i;
        }
        return -1;
    }
    private void options(String s,String cmd,int pos){
        int comma=topComma(s);if(comma<0)return;
        boolean titles=Graphs.titles(s,cmd);
        cmd=optionCommand(s,cmd);
        Map<String,Library.Option> specs=db.options(cmd);if(specs.isEmpty()&&!titles)return;
        int depth=0;
        Matcher m=OPT.matcher(s).region(comma+1,s.length());
        while(m.find()){
            String token=m.group();char ch=token.charAt(0);
            if(ch=='('||ch=='['){depth++;continue;}
            if(ch==')'||ch==']'){if(depth--==0)return;continue;}
            if(depth>0||ch==',')continue;
            if(" \t,".indexOf(s.charAt(m.start()-1))<0||m.end()<s.length()&&" \t(,".indexOf(s.charAt(m.end()))<0)continue;
            String key=lower(token);int a=pos+m.start(),b=pos+m.end();
            if(specs.containsKey(key)){
                if(specs.get(key).argument){
                    int t=m.end();while(t<s.length()&&Character.isWhitespace(s.charAt(t)))t++;
                    boolean empty=t==s.length()||s.charAt(t)!='(';
                    if(!empty){t++;while(t<s.length()&&Character.isWhitespace(s.charAt(t)))t++;empty=t<s.length()&&s.charAt(t)==')';}
                    if(empty)warn(a,b,"OPTARG","Check "+key+"()","The installed help for "+cmd+" shows this option with an argument in parentheses.","");
                }
                continue;
            }
            if(key.length()<5||key.length()>32)continue;
            if(titles){
                String proposal=Graphs.title(s,key,m.end());
                if(proposal!=null&&specs.keySet().stream().noneMatch(opt->opt.startsWith(key))){
                    warn(a,b,"OPTSPELL","Did you mean "+proposal+"?","Check the spelling of the graph option "+key+"(). Keep its argument in parentheses.",proposal);
                    continue;
                }
            }
            String match=null;
            for(String opt:specs.keySet()){
                if(opt.startsWith(key)){match=null;break;}
                if(opt.length()>=5&&key.charAt(0)==opt.charAt(0)&&Library.oneEdit(opt,key)){
                    if(match!=null){match=null;break;}match=opt;
                }
            }
            if(match!=null)warn(a,b,"OPTSPELL","Did you mean "+match+"?","The installed help for "+cmd+" lists "+match+". Other options may also be valid.",match);
        }
    }
}
