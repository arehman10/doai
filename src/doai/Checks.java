package doai;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.regex.*;
import static doai.Finding.Level.*;
import static doai.Library.lower;

/** Whole-document lexical pass with exact source ranges. Never expand macros or execute code. */
final class Checks {
    private static Pattern rx(String r){return Pattern.compile(r,Pattern.CASE_INSENSITIVE);}
    private static final String NAME="[a-z_]\\w*",TYPE="(?:(?:str(?:\\d+|L)|double|long|float|int|byte)\\s+)?";
    static final String SIMPLE_PREFIX="(?:cap(?:t(?:u(?:r(?:e)?)?)?)?|qui(?:e(?:t(?:l(?:y)?)?)?)?|n(?:o(?:i(?:s(?:i(?:l(?:y)?)?)?)?)?)?)";
    private static final Pattern PREFIX=rx("(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++)|(?:by(?:s(?:o(?:r(?:t)?)?)?)?|svy|frame|version|bootstrap|statsby|xi)\\b[^:]*+:\\s*)");
    private static final Pattern DELIMIT=rx("#\\s*del(?:i(?:m(?:i(?:t)?)?)?)?\\s*(;|cr)\\s*(?://.*)?");
    private static final Pattern VERSION=rx("^version\\s+([0-9]{1,2})(?:\\.\\d+)?(?:\\s*,[^,]*)?$");
    private static final Pattern FOREIGN=rx("^(?:"+SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+(?:(?:mata|python|java)\\s*:?\\s*;?\\s*(?://(?!/).*)?$|inp(?:u(?:t)?)?\\b)");
    private static final Pattern END=rx("\\s*end\\s*;?\\s*(?://.*)?");
    private static final Pattern WORD=rx("^("+NAME+")(?=\\s|$|[:;,])");
    static final Pattern ASSIGN=rx("^(\\w+)\\s+"+TYPE+"("+NAME+")(?::"+NAME+")?\\s*(==|=)\\s*(.*)");
    private static final Pattern MISSING_EQ=rx("^\\w+\\s+"+TYPE+NAME+"(?:\\s+[^=]+)?$");
    private static final Pattern COMPARE=rx("(?:\\b(?:if|while|assert)\\s++|[&|]\\s*+)\\(*+\\s*+((?:[a-z_]\\w*+(?:\\s*\\[[^]]*+])?|\\([^)]*+\\)|[a-z_]\\w*+\\([^)]*+\\)))\\s*+(=)(?!=)");
    private static final Pattern RIGHT=rx("\\s*+(?:[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)\\b|[a-z_]\\w*)");
    private static final Pattern RISK=Pattern.compile("(?<![\\w.$`])([a-zA-Z_]\\w*+)\\s*+(>=?)\\s*+(-?(?:\\d++(?:\\.\\d*+)?|\\.\\d++)(?:[Ee][+-]?\\d++)?)(?![\\w.])");
    private static final Pattern NO_CHECK=rx("^(?:(?:local|loc|global|gl|macro|file\\s+write|shell|winexec|notes?|label\\s+(?:var|variable))\\b|!|#|(?:mata|python|java)\\s*:)");
    private static final Pattern CONTROL=rx("^(?:frame|foreach|forv(?:a(?:l(?:u(?:e(?:s)?)?)?)?)?|while|if|else|cap(?:ture)?|qui(?:etly)?|n(?:o(?:isily|i)?)?|nobreak|break)\\b");
    private static final Pattern CONDITION=rx("\\b(?:if|while|assert)\\s+");
    private static final Pattern RENAME=rx("rename\\s+("+NAME+")\\s+("+NAME+")");
    private static final Pattern PROGRAM=rx("^\\w+\\s+(?:def(?:i(?:n(?:e)?)?)?\\s+)?("+NAME+")");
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
    private static final Pattern LITERAL=Pattern.compile(NUM);
    private static final Pattern RANGE=Pattern.compile(NUM+"(?:\\s*/\\s*|\\s*\\(\\s*"+NUM+"\\s*\\)\\s*|\\s+"+NUM+"(?:\\s*:\\s*|\\s+to\\s+))"+NUM);
    private static final Pattern NUM_CHARS=Pattern.compile("[0-9eE.,():/+= \\tothrug\\-]++");
    private static final Pattern MERGE=rx("^merge\\s+([m1]:[m1])\\b"),USING=rx("\\busing\\b"),NOGEN=rx("\\bnog(?:en(?:erate)?)?\\b");
    static final Pattern IND=rx("\\bgen(?:erate)?\\s*\\(\\s*("+NAME+")\\s*\\)");
    private static final Pattern DUP=rx("^dup(?:licates)?\\s+drop\\s+[^,]+,\\s*force\\b");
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
    private static final Set<String> SPECIAL=Set.of("_n","_N","_rc","_pi","_b","_se","_cons","_merge","_mi_m","_st","_d");
    private static final Set<String> STYLES=new HashSet<>(List.of("text","txt"));
    private static final Set<String> EACH_TYPES=new HashSet<>();
    static {
        for(String w:List.of("result","error","input","green","yellow","red","white","blue","smcl")){
            for(int i=w.equals("result")?2:Set.of("error","input").contains(w)?3:1;i<=w.length();i++)STYLES.add(w.substring(0,i));
        }
        for(String w:List.of("local","global","varlist","newlist","numlist"))
            for(int i=3;i<=w.length();i++)EACH_TYPES.add(w.substring(0,i));
    }
    final Library db;
    private final Document doc;
    private final Logic logic;
    private final LocalFlow order;
    final Guards guards;
    private Project.Reader project;
    private Set<String> option=Set.of();
    private Ignore ignore;
    private int ignored;
    private final Set<String> packageNotes=new HashSet<>();
    private final CommandChecks commands=new CommandChecks();
    private final Map<Finding,String> forward=new IdentityHashMap<>();
    private final List<Finding> out=new ArrayList<>();
    private final ArrayDeque<Integer> blocks=new ArrayDeque<>(),comments=new ArrayDeque<>();
    private final Set<String> programs=new HashSet<>();
    private final Set<Integer> frameBlocks=new HashSet<>();
    private final Map<String,Integer> defined=new HashMap<>();
    private int program=-1,preserve=-1,continuation=-1,statementStart=-1;
    private boolean semi,foreign,multilineQuote,starComment,legacy,outerLegacy,versioned,oldVersion,ended;
    private final Set<Finding> inherited=Collections.newSetFromMap(new IdentityHashMap<>());
    private int nestedQuote,openingQuote=-1;
    private final StringBuilder stmt=new StringBuilder();
    private static final Set<String> FLOW=Set.of("if","foreach","while","forvalues","do","run","include");
    /** Reuse syntax for identical masked statements. Source ranges, variable definitions,
     * compatibility version, project paths and the relationships between statements are live. */
    private static final class Parsed {
        final String command,name,body,variable;
        final int skip,varOffset;
        final boolean macro,shallow,cacheable,linear,flow;
        final CommandChecks.Repeat prefix,repeat;
        final Guards.Note note;
        List<Finding> relative;
        String state;
        Parsed(String key){
            Matcher pre=PREFIX.matcher(key);int off=0;
            CommandChecks.Repeat duplicate=null;
            while(off<key.length()&&pre.region(off,key.length()).lookingAt()){
                if(duplicate==null)duplicate=CommandChecks.prefix(key,off);
                off=pre.end();
            }
            skip=off;prefix=duplicate;
            body=off==0?key:key.substring(off);note=new Guards.Note(body);
            Matcher word=WORD.matcher(body);name=word.find()?lower(word.group(1)):"";
            command=Library.command(name);
            repeat=CommandChecks.repeat(body,name,command);
            macro=body.indexOf('`')>=0||body.indexOf('$')>=0;
            shallow=NO_CHECK.matcher(body).find();
            linear=LINEAR.contains(command);flow=FLOW.contains(command);
            cacheable=body.indexOf('{')<0&&body.indexOf('}')<0&&!command.equals("merge")&&!command.equals("reshape");
            if((command.equals("generate")||command.equals("egen"))&&!macro&&skip==0){
                Matcher m=ASSIGN.matcher(body);
                if(m.find()&&m.group(3).equals("=")&&!m.group(4).isBlank()){
                    variable=m.group(2);varOffset=m.start(2);return;
                }
            }
            variable=null;varOffset=0;
        }
    }
    private final Map<String,Parsed> cache;
    private Checks(Library db,Document d,Map<String,Parsed> cache){this.db=db;doc=d;this.cache=cache;logic=new Logic(this,d);order=new LocalFlow(this,d);guards=new Guards(d);}
    /** Each live editor owns its own cache on a single checker thread. */
    static final class Engine {
        private Library generation;
        private final Map<String,Parsed> memo=new HashMap<>();
        private String source;
        /** Findings left out of the last result by a comment or by ignore(). */
        int ignored;
        List<Finding> check(Library db,Document doc){return check(db,doc,Set.of());}
        List<Finding> check(Library db,Document doc,Set<String> ignore){
            if(generation!=db||!doc.id.equals(source)){generation=db;source=doc.id;memo.clear();}
            Checks c=new Checks(db,doc,memo);c.option=ignore;
            List<Finding> rows=c.run();ignored=c.ignored;return rows;
        }
    }
    /** Calling this loads the class and its patterns. */
    static void ready(){Logic.ready();}
    /** One saved file in a folder scan. */
    static final class Result {
        final List<Finding> rows;final Ignore ignore;final int ignored;
        Result(Checks c){rows=c.run();ignore=c.ignore;ignored=c.ignored;}
    }
    static Result inspect(Library db,Document d,Project.Reader reader,Set<String> ignore){
        Checks c=new Checks(db,d,new HashMap<>());c.project=reader;c.option=ignore;
        return new Result(c);
    }
    static List<Finding> analyze(Library db,Document d){return new Engine().check(db,d);}
    static List<Finding> analyze(Library db,String s){return analyze(db,Document.draft("test","Draft",s,0,0));}
    private void add(int a,int b,Finding.Level level,String code,String title,String detail,String fix){
        a=Math.min(doc.text.length(),Math.max(a,0));
        int n=doc.line(a),max=doc.lineEnd(n);
        a=Math.min(max,a);b=Math.max(a,Math.min(max,b));
        if(a==b&&a>doc.lineStart(n))a--;
        out.add(new Finding(n,a,b,level,code,title,detail,fix));
    }
    void err(int a,int b,String code,String title,String detail,String fix){add(a,b,ERROR,code,title,detail,fix);}
    void warn(int a,int b,String code,String title,String detail,String fix){add(a,b,WARNING,code,title,detail,fix);}
    void note(int a,int b,String code,String title,String detail,String fix){add(a,b,NOTE,code,title,detail,fix);}
    private List<Finding> run(){
        if(doc.bytes>Document.LIMIT)throw new IllegalArgumentException(Document.TOO_LARGE);
        int count=doc.count();
        for(int n=1;n<=count;n++){
            if((n&127)==0 && Thread.currentThread().isInterrupted())throw new CancellationException();
            if(out.size()>=50000){note(doc.lineStart(n),doc.lineEnd(n),"LIMIT","Many findings","Fix the first 50,000 findings and check again.","");break;}
            scanLine(n);
            if(ended){unread(n);return finish();}
        }
        if(openingQuote>=0)warn(openingQuote,openingQuote+1,"QUOTE","Check the closing quote","A quoted string reaches the end of the file.","");
        if(continuation>=0)warn(continuation,continuation+3,"CONT","Dangling continuation","The continuation needs another line.","");
        for(int a:comments)err(a,a+2,"COMMENT","Unclosed block comment","The rest of the file might be hidden by this comment.","*/");
        if(statementStart>=0){
            if(semi&&comments.isEmpty()&&!stmt.toString().isBlank())warn(statementStart,statementStart+8,"DELIM","Missing semicolon","The active delimiter requires a semicolon.",";");
            flush();
        }
        for(int a:blocks)err(a,a+1,"OPEN","Missing closing brace","Close this block on its own line.","}");
        if(program>=0)warn(program,program+7,"END","Check the program definition","No matching end statement was found.","end");
        return finish();
    }
    /** Stata stops reading a file at a top-level exit. Say so once, because an exit is
     * often left behind while testing. In an ado-file the text below is documentation. */
    private void unread(int n){
        if(doc.name.toLowerCase(Locale.ROOT).endsWith(".ado"))return;
        int first=0,count=doc.count();
        for(int k=n+1;k<=count&&first==0;k++)if(!doc.row(k).isBlank())first=k;
        if(first>0)note(doc.lineStart(n),doc.lineEnd(n),"EXIT","Stata stops reading here","The lines from "+first+" on do not run and were not checked. Remove exit if they should run.","");
    }
    private List<Finding> finish(){
        // An ado program can call a helper defined after its own end.
        // Only remove provisional findings within such program bodies.
        if(!forward.isEmpty())out.removeIf(f->forward.containsKey(f)&&programs.contains(forward.get(f)));
        // A program with no version statement runs under the version of its caller.
        if(oldVersion&&!inherited.isEmpty())out.removeIf(inherited::contains);
        out.sort(Finding.ORDER);
        ignore=Ignore.read(doc,option);ignored=ignore.apply(out);
        return List.copyOf(out);
    }
    private void push(int pos,String s){
        if(statementStart<0){if(s.isBlank())return;statementStart=pos;}
        while(statementStart+stmt.length()<pos)stmt.append(' ');
        stmt.append(s);
    }
    private void flush(){
        if(statementStart>=0){
            int start=statementStart;statementStart=-1;
            String s=stmt.toString();stmt.setLength(0);parse(start,s);
        }
    }
    private void scanLine(int n){
        int pos=doc.lineStart(n);String raw=doc.row(n);String trimmed=raw.strip();
        if(foreign){if(END.matcher(raw).matches())foreign=false;return;}
        if(comments.isEmpty()&&!starComment&&statementStart<0){
            if(trimmed.isEmpty()||(!semi&&trimmed.startsWith("*")))return;
            if(trimmed.charAt(0)=='#'){
                Matcher d=DELIMIT.matcher(trimmed);if(d.matches()){semi=d.group(1).equals(";");return;}
            }
            if(FOREIGN.matcher(trimmed).find()){
                commands.input(trimmed);guards.forget();
                foreign=true;note(pos,pos+trimmed.length(),"LANG","Embedded block skipped","Input data and code in other languages are outside the Stata checks.","");return;
            }
        }
        if(comments.isEmpty() && !semi && raw.indexOf('"')<0 && raw.indexOf('/')<0&&raw.indexOf('$')<0){
            if(statementStart<0)parse(pos,raw);else {push(pos,raw);flush();}
            if(!trimmed.isEmpty())continuation=-1;return;
        }
        boolean quote=multilineQuote,more=false;int nested=nestedQuote,from=0,qpos=0;
        char[] safe=raw.toCharArray();
        boolean started=statementStart>=0;
        for(int i=0;i<safe.length;i++){
            char c=raw.charAt(i),next=i+1<raw.length()?raw.charAt(i+1):0;
            if(starComment){
                safe[i]=' ';
                if(c==';'){starComment=false;from=i+1;started=false;}
                continue;
            }
            if(!comments.isEmpty()){
                safe[i]=' ';
                if(c=='/'&&next=='*'){comments.push(pos+i);safe[++i]=' ';}
                else if(c=='*'&&next=='/'){comments.pop();safe[++i]=' ';}
                continue;
            }
            if(nested>0){
                safe[i]=' ';
                if(c=='`'&&next=='"'){nested++;safe[++i]=' ';}
                else if(c=='"'&&next=='\''){nested--;safe[++i]=' ';}
            }else if(quote){
                safe[i]=' ';if(c=='"')quote=false;
            }else if(c=='/'&&next=='*'){
                comments.push(pos+i);safe[i]=' ';safe[++i]=' ';
            }else if(c=='`'&&next=='"'){
                nested=1;started=true;qpos=i;safe[i]='~';safe[++i]=' ';
            }else if(c=='"'){quote=true;started=true;qpos=i;safe[i]='~';}
            else if(c=='/'&&next=='/'&&(i==0||Character.isWhitespace(raw.charAt(i-1)))){
                more=!semi&&raw.startsWith("///",i);if(more)continuation=pos+i;
                Arrays.fill(safe,i,safe.length,' ');break;
            }else if(c=='*'&&!started){
                int until=semi?raw.indexOf(';',i):-1;
                if(until<0){starComment=semi;Arrays.fill(safe,i,safe.length,' ');break;}
                Arrays.fill(safe,i,until,' ');i=until-1;
            }else if(c=='$'&&next=='{'){
                int end=raw.indexOf('}',i+2);
                if(end>=0){safe[i]='~';Arrays.fill(safe,i+1,end+1,' ');i=end;}started=true;
            }else if(c==';'&&semi){
                push(pos+from,new String(safe,from,i-from));flush();from=i+1;started=false;
                Matcher d=raw.indexOf('#',from)<0?null:DELIMIT.matcher(raw.substring(from).strip());
                if(d!=null&&d.matches()){semi=d.group(1).equals(";");multilineQuote=false;nestedQuote=0;openingQuote=-1;return;}
            }else if(!Character.isWhitespace(c))started=true;
        }
        if(semi){
            multilineQuote=quote;nestedQuote=nested;
            if(!quote&&nested==0)openingQuote=-1;else if(openingQuote<0)openingQuote=pos+qpos;
        }
        if((quote||nested>0)&&!semi)warn(pos+qpos,pos+raw.length(),"QUOTE","Check the closing quote","A string reaches the end of this line. Verify the closing quote.","");
        push(pos+from,new String(safe,from,safe.length-from));
        if(!more&&!trimmed.isEmpty())continuation=-1;
        if(!semi&&!more&&comments.isEmpty())flush();
    }
    private void parse(int pos,String raw){
        if(ended)return;
        int lead=0,stop=raw.length();
        while(lead<stop&&Character.isWhitespace(raw.charAt(lead)))lead++;
        while(stop>lead&&Character.isWhitespace(raw.charAt(stop-1)))stop--;
        if(stop<=lead)return;
        pos+=lead;
        if(stop-lead>80000){note(pos,pos+10,"LIMIT","Long command","The statement exceeds 80,000 characters. Check smaller sections.","");return;}
        String key=raw.substring(lead,stop);
        boolean memo=key.length()<=400&&doc.line(pos)==doc.line(pos+key.length()-1);
        Parsed syntax=memo?cache.get(key):null;
        if(syntax==null){
            syntax=new Parsed(key);
            if(memo&&cache.size()<24000)cache.put(key,syntax);
        }
        int start=pos;
        commands.report(this,doc,syntax.prefix,pos,start,key);
        pos+=syntax.skip;
        String s=syntax.body;if(s.isEmpty())return;
        boolean prefixed=syntax.skip!=0,macro=syntax.macro;
        String name=syntax.name,cmd=syntax.command;
        if(cmd.equals("version")){
            Matcher v=VERSION.matcher(s);if(v.matches()){
                // A newer version inside a block may never run, so it cannot end the older one.
                boolean old=Integer.parseInt(v.group(1))<8;oldVersion|=old;versioned=true;
                if(old||blocks.isEmpty())legacy=old;
            }
        }
        boolean otherFrame=prefixed&&lower(key.substring(0,syntax.skip)).contains("frame ");
        if(otherFrame||cmd.equals("frame"))resetFrame();
        commands.report(this,doc,syntax.repeat,pos,start,key);
        if(!otherFrame)commands.observe(cmd,s,syntax.variable,syntax.note);
        boolean unknown=!name.isEmpty()&&(!db.all.contains(name)||programs.contains(name));
        if(!otherFrame)guards.next(doc.line(pos),syntax.note,cmd,prefixed?lower(key.substring(0,syntax.skip)):"",unknown,program>=0);
        logic.context(pos,s,cmd,macro,syntax.note);
        if(!otherFrame){
            order.visit(pos,s,cmd,project);
            if(project!=null)project.visit(pos,s,cmd);
        }else logic.resetFrame();
        boolean guarded=prefixed||macro||!blocks.isEmpty()||program>=0;
        if(guarded||!syntax.linear)defined.clear();
        if(guarded||syntax.flow)preserve=-1;
        else if(cmd.equals("preserve")){
            if(preserve>=0)warn(pos,pos+8,"PRESERVE","Data may already be preserved","Line "+preserve+" has a preserve without an intervening restore.","");
            preserve=doc.line(pos);
        }else if(cmd.equals("restore")&&!s.matches("(?i).*,\\s*preserve\\b.*"))preserve=-1;
        if(cmd.equals("program")){
            Matcher drop=PROGRAM_DROP.matcher(s),m=PROGRAM.matcher(s);
            if(drop.matches()){
                String removed=lower(drop.group(1));
                if(removed.equals("_all"))programs.clear();else programs.remove(removed);
            }else if(m.find()&&!Set.of("dir","drop","dro","list","define","def","properties","classutil").contains(lower(m.group(1)))){
                programs.add(lower(m.group(1)));outerLegacy=legacy;versioned=false;program=pos;
            }
        }
        if(cmd.equals("end")){if(program>=0)legacy=outerLegacy;program=-1;}
        if(cmd.equals("exit")&&program<0&&blocks.isEmpty()&&!otherFrame){ended=true;return;}
        if(!name.isEmpty()&&!db.all.contains(name)&&!programs.contains(name)&&!logic.supplied(name)){
            int before=out.size();
            String spelling=s.substring(0,name.length());
            if(db.community.containsKey(name)){
                if(packageNotes.add(name))note(pos,pos+name.length(),"SSC","Check the package for "+spelling,
                    "The community index lists "+db.community.get(name)+". The local folders have no matching command. Check for a custom path.","which "+spelling);
            }else{
                String suggestion=db.typo(name);
                if(!suggestion.isEmpty())warn(pos,pos+name.length(),"TYPO","Did you mean "+suggestion+"?","No match for "+spelling+" in the local or community index. Check its spelling.",suggestion);
                else warn(pos,pos+name.length(),"UNKNOWN","Unrecognized command "+spelling,
                    "DoAI could not find this name. Run which "+spelling+" in Stata to check for a custom command, or check the spelling and line continuations.","which "+spelling);
            }
            if(program>=0&&out.size()>before)forward.put(out.get(before),name);
        }
        if(macro){
            int at=s.indexOf('`');
            if(at>=0&&s.chars().filter(c->c=='`').count()>s.chars().filter(c->c=='\'').count())
                warn(pos+at,pos+at+8,"MACRO","Unclosed local reference","Open a local reference with a backtick and close it with a straight apostrophe.","");
        }
        if(syntax.shallow)return;
        if(!guarded&&cmd.equals("drop")&&!s.matches("(?i)^drop\\s+(if|in)\\b.*")){
            String[] words=s.split("\\s+");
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
        // Context above always runs. Only the independent findings below can be replayed.
        memo&=syntax.cacheable;
        String state=guards.state(s);
        if(memo&&syntax.relative!=null&&syntax.state.equals(state)){
            if(!syntax.relative.isEmpty()){
                int n=doc.line(pos);for(Finding f:syntax.relative)out.add(f.move(n,pos));
            }
            return;
        }
        int prior=out.size();
        logic.independent(pos,s,cmd);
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
                Matcher end=RIGHT.matcher(test).region(m.end(),test.length());
                err(pos+m.start(1),pos+(end.lookingAt()?end.end():m.end()),"EQ","Use == for comparison",
                    "A single = cannot test equality in a condition. Use two equal signs.","==");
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
                if(!using&&!macro)err(pos,pos+5,"USING","Missing using file","A merge needs a using data file after the key variables.","");
                if(!guarded&&using&&!NOGEN.matcher(s).find()){
                    Matcher ind=IND.matcher(s);String indicator=ind.find()?ind.group(1):"_merge";
                    Integer orig=defined.put(indicator,doc.line(pos));
                    if(orig!=null)warn(pos,pos+5,"MERGEVAR","Check the merge indicator","Line "+orig+" may have created "+indicator+". Consider a distinct generate() name.","");
                }
            }
        }
        if(cmd.equals("duplicates")&&DUP.matcher(s).find())warn(pos,pos+name.length(),"DUP","Different records may be dropped",
            "Inspect differences outside the key before keeping one record per group.","");
        if(comma>=0){
            String tail=lower(s.substring(comma+1));
            if(cmd.equals("summarize")&&tail.contains("meanonly")){
                List<String> opts=Arrays.asList(tail.strip().split("\\s+"));
                if(opts.contains("meanonly")&&opts.stream().anyMatch(x->!x.isEmpty()&&"detail".startsWith(x)))
                    err(pos+comma+1,pos+s.length(),"SUMOPT","Incompatible summary options","Choose either detail or meanonly.","");
            }else if(cmd.equals("regress")&&tail.matches(".*\\bvce\\s*\\(.*")&&tail.matches(".*\\b(?:robust\\b|cluster\\s*\\().*")&&tail.replaceAll("\\bvce\\s*\\([^)]*\\)","").matches(".*\\b(?:robust\\b|cluster\\s*\\().*"))
                warn(pos+comma+1,pos+s.length(),"VCE","Check the variance options","Specify one variance estimator. For clustered errors use vce(cluster groupvar).","");
            else if(cmd.equals("reshape")&&!guarded&&s.matches("(?i)^reshape\\s+(wide|long)\\s+\\S+.*")&&!tail.matches(".*\\bi\\s*\\(.*"))
                warn(pos+comma+1,pos+s.length(),"RESHAPE","Check the reshape identifier","Supply i() for a new reshape specification.","");
        }
        if((condition||assignment)&&s.indexOf('>')>=0&&s.indexOf('|')<0)logic.risks(pos,s,cmd,RISK,SPECIAL);
        if(EQ_INCOMPLETE.matcher(s).find()&&!IF_NAME.contains(cmd))err(pos+s.length()-2,pos+s.length(),"IF","Incomplete if qualifier","A condition must follow if.","");
        if(condition&&END_OP.matcher(test).find())err(pos+test.length()-1,pos+test.length(),"OP","Incomplete condition","The comparison or logical operator needs a right-hand expression.","");
        Matcher bad=OPERATOR.matcher(s);
        boolean suspect=bad.find();
        // `:list a === b' is the documented test that two lists match in order.
        while(suspect&&bad.group().equals("===")&&LIST_TEST.matcher(s.substring(0,bad.start())).find())suspect=bad.find();
        if(suspect)warn(pos+bad.start(),pos+bad.end(),"OPERATOR","Check this operator","Check whether ==, >= or <= is appropriate.","");
        delimiters(s,pos,prefixed);
        if(memo){
            syntax.state=state;
            if(out.size()==prior)syntax.relative=List.of();
            else{
                int n=doc.line(pos);List<Finding> relative=new ArrayList<>();
                for(int j=prior;j<out.size();j++)relative.add(out.get(j).move(-n,-pos));
                syntax.relative=relative;
            }
        }
    }
    private void resetFrame(){
        logic.resetFrame();order.clear();commands.reset();guards.forget();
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
    private void delimiters(String s,int pos,boolean prefixed){
        boolean control=CONTROL.matcher(s).find()||prefixed&&s.startsWith("{")||s.startsWith("`")&&s.endsWith("{");
        Deque<Integer> stack=null;
        // In "if x local note {bf:text}" the braces belong to the text of the macro.
        int code=control&&s.indexOf('{')>0&&(s.regionMatches(true,0,"if",0,2)||s.regionMatches(true,0,"else",0,4))?inlineText(s):s.length();
        if(s.lastIndexOf('{',code)>=0&&code<s.length())code=s.length();
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if((c=='{'||c=='}')&&i>=code)continue;
            if(c=='{'&&control){
                blocks.push(pos+i);guards.open(s,doc.line(pos));
                if(s.regionMatches(true,0,"frame",0,5))frameBlocks.add(pos+i);
                if(i+1<s.length()&&!(legacy&&s.endsWith("}"))){
                    err(pos+i,pos+i+1,"INLINE","Move the body to the next line","Stata skips code that follows { on the same line, or stops with an error. End the line at the brace.","");
                    if(program>=0&&!versioned&&s.endsWith("}"))inherited.add(out.get(out.size()-1));
                }
            }else if(c=='}'&&(i==0||control)){
                if(blocks.isEmpty())err(pos+i,pos+i+1,"CLOSE","Unmatched closing brace","Check the preceding loop, condition or frame block.","");
                else{
                    guards.close();
                    if(frameBlocks.remove(blocks.pop()))resetFrame();
                }
                if(i==0&&s.length()>1)err(pos,pos+1,"AFTER","Keep } on its own line","Start the next command on a separate line.","");
            }else if(c=='('||c=='['){
                if(stack==null)stack=new ArrayDeque<>();stack.push(i);
            }else if(c==')'||c==']'){
                if(stack==null||stack.isEmpty()||s.charAt(stack.pop())!=(c==')'?'(':'['))
                    err(pos+i,pos+i+1,"PAIR","Unmatched "+c,"Check the order of parentheses and brackets.","");
            }
        }
        if(stack!=null)for(int i:stack){
            String closer=s.charAt(i)=='('?")":"]";
            err(pos+i,pos+s.length(),"PAIR","Missing "+closer,"The opening "+s.charAt(i)+" has no match. Continue a split command with ///.",closer);
        }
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
                    err(pos,pos+s.indexOf(' '),"FORHEADER","Use a name and = before the range","Write forvalues i = 1/3 { and start the loop body on the next line.","");return;
                }
            }else{
                int at=m.end();String v=at<finish?s.substring(at,finish).stripTrailing():"";
                if(v.isEmpty()){
                    err(pos+Math.max(0,at-1),pos+at,"FORRANGE","Missing range","Supply a numeric range after =, for example 1/3.","");return;
                }
                if(!v.startsWith("=")&&!macro&&!RANGE.matcher(v).matches()){
                    if(v.matches("[A-Za-z_]\\w*+(?:\\s++\\w++)++")){
                        err(pos+at,pos+at+v.length(),"FORLIST","Use foreach for this list","forvalues expects a numeric range. Use foreach with in for a list.",
                            v.length()<180?"foreach "+m.group(1)+" in "+v+" {":"");return;
                    }
                    if(NUM_CHARS.matcher(v).matches()){
                        String[] parts=v.replace(',',' ').strip().split("\\s+");
                        if(parts.length>1&&Arrays.stream(parts).allMatch(x->LITERAL.matcher(x).matches())){
                            String title="Use foreach for this list",replacement="foreach "+m.group(1)+" in "+String.join(" ",parts)+" {";
                            boolean consecutive=true;int first=0;
                            for(int i=0;i<parts.length;i++){
                                if(!parts[i].matches("0|-?[1-9][0-9]{0,8}")){consecutive=false;break;}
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
                String[] parts=body.split("\\s+");String type=parts[0];
                int a=pos+e.end();
                if(!EACH_TYPES.contains(type)&&!type.equals("~"))
                    err(a,a+type.length(),"EACHTYPE","Check the list type after of","Use local, global, varlist, newlist or numlist after of. For literal items use in.","");
                else if(parts.length==1&&(type.startsWith("loc")||type.startsWith("glo")))
                    err(a,a+type.length(),"EACHNAME","Supply the macro name","After of local or of global specify the name holding the list.","");
            }
        }
        if(brace<0&&!macro)err(pos,pos+s.split("\\s+",2)[0].length(),"LOOP","Missing opening brace","End the header with { and put the body on the next line.","{");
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
        cmd=optionCommand(s,cmd);
        Map<String,Library.Option> specs=db.options(cmd);if(specs.isEmpty())return;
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
