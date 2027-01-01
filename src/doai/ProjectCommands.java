package doai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import static doai.Library.lower;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * Commands that a project brings with it: programs that its do-files define, and its ado-files.
 * Only the names are read. A second program inside an ado-file is private to that file, so it
 * does not count here. A name that no file supplies stays unknown.
 */
final class ProjectCommands {
    private static final String PREFIXES="(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++)|vers\\w*+\\s++[\\d.]++\\s*+:\\s*+)*+";
    private static final Pattern DEFINE=Pattern.compile("(?:^|;)\\s*+"+PREFIXES+"pr(?:o(?:g(?:r(?:am?)?)?)?)?\\s++(?:de(?:f(?:i(?:n(?:e)?)?)?)?\\s++)?([a-z_]\\w*)\\s*+(?:$|[,;]|/[/*])",Pattern.CASE_INSENSITIVE);
    /** The name stands on the next line, after /// or under #delimit ;. */
    private static final Pattern BROKEN=Pattern.compile("(?:^|;)\\s*+"+PREFIXES+"pr(?:o(?:g(?:r(?:am?)?)?)?)?(?:\\s++de(?:f(?:i(?:n(?:e)?)?)?)?)?\\s*+(?:///.*)?$",Pattern.CASE_INSENSITIVE);
    /** The start of a line, up to the command that runs. A one-line if or else can stand in front of it. */
    private static final String LEAD="^\\s*+"+PREFIXES+"(?:(?:if\\b[^{}]+?|else)\\s++"+PREFIXES+")?";
    /** No line that defines or runs something is longer. The rest of such a line is data. */
    private static final int WIDTH=2000;
    private static String start(String row){return row.length()<=WIDTH?row:row.substring(0,WIDTH);}
    /** What the pattern matched does not lie behind a comment sign. */
    private static boolean found(Matcher m,int until){return m.find()&&m.group().substring(0,until<0?m.end()-m.start():m.start(until)-m.start()).indexOf("//")<0;}
    private static final Pattern RUNS=Pattern.compile(LEAD+"(?:do|run|include)\\s+(.+)$",Pattern.CASE_INSENSITIVE),SEED=Pattern.compile(LEAD+"set?\\s+(?:seed|rngstate)\\b",Pattern.CASE_INSENSITIVE);
    /** Stands in the list of steps where a line sets the seed. */
    private static final String SEEDS="#seed";
    /** Folder names that hold ado-files next to the do-files. */
    private static final Pattern ADO_FOLDER=Pattern.compile("(?i)ados?|ado[_ -]?files|programs?|commands?|functions?|plus|personal|stata_ado");
    private static final Pattern MENTION=Pattern.compile("\\bpr(?:o|og|ogr|ogra|ogram)?\\s",Pattern.CASE_INSENSITIVE),ROWS=Pattern.compile("\\r\\n|\\r|\\n");
    private static final Set<String> NOT_NAMES=Set.of("dir","drop","dro","list","de","def","defi","defin","define","properties","classutil");
    private static final Set<String> SHARED=Set.of("desktop","documents","downloads","onedrive","dropbox","users","home","tmp","temp"),SKIP=Set.of(".git",".hg",".svn");
    private static final int FOLDERS=600,SOURCES=2500,DEPTH=8;
    private static final long KEEP=TimeUnit.SECONDS.toNanos(5);
    static final ProjectCommands NONE=new ProjectCommands(false);
    /** The folder of an open do-file is still being read. Until then nobody can say that a name is unknown. */
    private static final ProjectCommands READING=new ProjectCommands(true);
    private final boolean open;
    /** Made for the editor, where nobody should wait for a slow folder. */
    private boolean live;
    private ProjectCommands(boolean open){this.open=open;}
    /** Goes up when a folder has been read for the first time, so that the open do-file is checked again. */
    static final java.util.concurrent.atomic.AtomicInteger arrivals=new java.util.concurrent.atomic.AtomicInteger();
    private final Map<String,List<Path>> programs=new HashMap<>();
    /** For each do-file, the do-files that it runs, in order. A name that is known only at run time is "*". */
    private final Map<Path,List<String>> steps=new HashMap<>();
    /** The names of all do-files. */
    private final Set<String> files=new HashSet<>();
    private final Set<String> ambiguousFiles=new HashSet<>();
    /** Where each do-file and ado-file is. Of two with the same name, the one nearer to the top. */
    private final Map<String,Path> places=new HashMap<>();
    /** The file with this name. Where Windows hides file endings, the title of an open file does too. */
    private Path find(String title){
        String name=lower(title);if(name.endsWith(".do")||name.endsWith(".ado"))return places.get(name);
        Path p=places.get(name+".do");return p!=null?p:places.get(name+".ado");
    }
    private final Set<String> ados=new HashSet<>();
    /** Every command as the project writes it, by its name in small letters. Stata tells Scorezone from scorezone. */
    private final Map<String,Set<String>> spellings=new HashMap<>();
    Set<String> spellings(String name){return spellings.getOrDefault(name,Set.of());}
    private final long made=System.nanoTime();

    /** An ado-file with this name is part of the project. */
    boolean ado(String name){return ados.contains(lower(name));}
    /** Some file other than this one supplies the command. */
    boolean has(String name,Path own){
        if(open||ado(name))return true;
        for(Path p:programs.getOrDefault(name,List.of()))if(!p.equals(own))return true;
        return false;
    }
    private static String file(Path p){return lower(p.getFileName().toString());}
    /** The do-files that run others or set a seed, by their names. Of two with the same name, the one nearer to the top comes first. */
    private final Map<String,List<Path>> named=new HashMap<>();
    private void index(){
        for(Path p:steps.keySet())named.computeIfAbsent(file(p),k->new ArrayList<>(1)).add(p);
        for(List<Path> all:named.values())if(all.size()>1)all.sort(Comparator.comparingInt(Path::getNameCount).thenComparing(Comparator.naturalOrder()));
    }
    private final Map<Path,List<String>> flat=new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger stored=new java.util.concurrent.atomic.AtomicInteger();
    /** The do-files that this one runs, in the order in which they run, with those that they run themselves. */
    private List<String> order(Path p){
        List<String> out=flat.get(p);if(out!=null)return out;
        out=new ArrayList<>();flatten(p,out,new HashSet<>());
        if(stored.addAndGet(out.size())<2_000_000)flat.put(p,out);
        return out;
    }
    /** What the do-files that run others say about the order: one look at each of them answers the question for every file. */
    private volatile Map<String,List<Path>> callers;
    /** For each name, the do-files that run it. */
    private synchronized Map<String,List<Path>> callers(){
        if(callers!=null)return callers;
        Map<String,List<Path>> o=new HashMap<>();
        for(Path main:steps.keySet())for(String s:new HashSet<>(order(main)))if(!s.equals("*")&&!s.equals(SEEDS))o.computeIfAbsent(s,k->new ArrayList<>(1)).add(main);
        return callers=o;
    }
    private Set<String> definers(String name,Path own){
        Set<String> out=new LinkedHashSet<>();
        for(Path p:programs.getOrDefault(name,List.of()))if(!p.equals(own))out.add(file(p));
        return out;
    }
    /** Another file that defines the program runs before this one, or this one runs it. An old copy of this file does not count. */
    boolean before(String name,Path own){
        if(open||own==null||ado(name))return true;
        Set<String> definers=definers(name,own);String me=file(own);
        List<String> self=order(own);
        if(self.contains("*")||self.stream().anyMatch(definers::contains))return true;
        for(Path main:callers().getOrDefault(me,List.of())){
            if(main.equals(own))continue;
            List<String> all=order(main);int at=all.indexOf(me);
            if(definers.contains(file(main))||all.subList(0,at).stream().anyMatch(s->s.equals("*")||definers.contains(s)))return true;
        }
        return false;
    }
    private final Map<String,String> judged=new ConcurrentHashMap<>();
    /** Why a program that another do-file defines may not exist yet when this file runs. Empty when nothing shows that. */
    String late(String name,Path own){
        if(own==null||open||ado(name))return "";
        return judged.computeIfAbsent(name+"\n"+own,k->{
            Set<String> definers=definers(name,own);
            boolean caller=false,after=false,ran=false;String me=file(own);
            // The file can run the definition itself.
            for(String s:order(own))if(s.equals("*")||definers.contains(s))return "";
            for(Path main:callers().getOrDefault(me,List.of())){
                if(main.equals(own))continue;
                List<String> all=order(main);int at=all.indexOf(me);
                caller=true;if(definers.contains(file(main)))return "";
                for(int i=0;i<all.size();i++){
                    String s=all.get(i);if(s.equals("*"))return "";
                    if(definers.contains(s)){ran=true;if(i<at)return "";after=true;}
                }
            }
            if(!caller)return "";
            String where=String.join(", ",definers);
            if(after)return "It is defined in "+where+", which runs after this file. Run that file first.";
            for(List<String> list:steps.values())if(list.contains("*")||list.stream().anyMatch(definers::contains))ran=true;
            return ran?"":"It is defined in "+where+", but no do-file of this project runs that file.";
        });
    }
    /** Only seed evidence needs execution order. Keep project and package references unchanged. */
    private final Map<Path,List<String>> seedSteps=new HashMap<>();
    private final Map<Path,List<String>> seedFlat=new ConcurrentHashMap<>();
    private static final String BEGIN="\0+",END="\0.",DROP="\0-",CALL="\0:",STOP="\0!";
    private static final Pattern SINGLE=Pattern.compile("[a-zA-Z_]\\w{0,31}+");
    private static final Pattern DELIMIT=Pattern.compile("(?i)#\\s*+d(?:e(?:l(?:i(?:m(?:i(?:t)?)?)?)?)?)?\\s*+(;|cr)");
    private static final Pattern FALSE=Pattern.compile("(?i)^"+PREFIXES+"(?:if|while)\\s*+(?:0(?:\\.0++)?|\\(\\s*+0\\s*+\\))(?=\\s*+\\{|\\s++[a-z_])");
    private static final String IF_TRUE="if\\s*+(?:1(?:\\.0++)?|\\(\\s*+1\\s*+\\))";
    private static final Pattern TRUE=Pattern.compile("(?i)^"+PREFIXES+IF_TRUE+"(?=\\s*+\\{|\\s++[a-z_])");
    private static final Pattern PROGRAM_DROP=Pattern.compile("(?i)^"+PREFIXES+"pr(?:o(?:g(?:r(?:am?)?)?)?)?\\s++dro(?:p)?\\s++([a-z_]\\w*)$");
    private static final Pattern FOREIGN=Pattern.compile("(?i)^"+PREFIXES+"(?:(?:python|(mata))\\s*+:?|inp(?:ut?)?\\b.*)$");
    private static final Pattern MATA_SEED=Pattern.compile(LEAD+"mata\\s*+:\\s*+rseed\\s*+\\("),RSEED=Pattern.compile("^rseed\\s*+\\(");
    private static final Pattern ELSE=Pattern.compile("(?i)^"+PREFIXES+"else\\b");
    enum Trip { EMPTY, ENTERS, UNKNOWN }
    // Restrict arithmetic to integers represented exactly by a double. The
    // second number in "1 3 to 5" is the next value, not the step.
    private static final String INTEGER="([+-]?\\d{1,15}+)";
    private static final Pattern RANGE=Pattern.compile("^"+PREFIXES+"forv(?:a(?:l(?:u(?:es?)?)?)?)?\\s++[a-zA-Z_]\\w{0,30}+\\s*+=\\s*+"+
        INTEGER+"(?:\\s*+/|\\s*+\\(\\s*+"+INTEGER+"\\s*+\\)|\\s++"+INTEGER+"\\s*+(?:to|:))\\s*+"+INTEGER+"\\s*+\\{");
    private static final Pattern EACH=Pattern.compile("^"+PREFIXES+"foreach\\s++[a-zA-Z_]\\w{0,30}+\\s++(in|of\\s++num(?:l(?:i(?:st?)?)?)?)\\b\\s*+([^{}]*+)\\{");
    private static final Pattern NUMBERS=Pattern.compile("[+-]?\\d++(?:\\s++[+-]?\\d++)*+");
    private static final Pattern TRANSFER=Pattern.compile("^"+PREFIXES+"(?:"+IF_TRUE+"\\s++"+PREFIXES+")?(continue|exit)\\b");
    static boolean transfers(String s){return TRANSFER.matcher(start(s)).find();}
    /** Only the first iteration matters. No list or range is expanded. */
    static Trip trip(String s){
        Matcher m=RANGE.matcher(s);
        if(m.matches()){
            long a=Long.parseLong(m.group(1)),z=Long.parseLong(m.group(4));
            long step=m.group(2)!=null?Long.parseLong(m.group(2)):m.group(3)!=null?Long.parseLong(m.group(3))-a:1;
            if(step==0)return Trip.UNKNOWN;
            return (step>0?a<=z:a>=z)?Trip.ENTERS:Trip.EMPTY;
        }
        m=EACH.matcher(s);
        if(!m.matches())return Trip.UNKNOWN;
        String list=m.group(2).strip();
        if(!m.group(1).equals("in"))return NUMBERS.matcher(list).matches()?Trip.ENTERS:Trip.UNKNOWN;
        if(list.isEmpty())return Trip.EMPTY;
        if(list.indexOf('$')>=0||list.indexOf('`')>=0||list.indexOf('~')>=0)return Trip.UNKNOWN;
        return Trip.ENTERS;
    }
    private static final Pattern COMMAND=Pattern.compile("(?i)"+LEAD+"([a-z_]\\w*+)(?=\\s|,|$)");
    private static List<String> seedSteps(String text,List<String> original,Set<String> names){
        if(original.isEmpty()){
            // A small helper can consist solely of a call to a program in the driver.
            if(text.length()<=128){
                String name=text.strip();
                if(SINGLE.matcher(name).matches()&&!Library.COMMON.contains(name))return List.of(CALL+name);
            }
            if(!text.contains("seed")&&!text.contains("rngstate"))return original;
        }
        if(text.length()>262144)return original;
        if(names.isEmpty()&&text.indexOf('{')<0&&!text.contains("if")&&!text.contains("while")&&!text.contains("input")
            &&!text.contains("python")&&!text.contains("mata")&&original.size()==1&&original.get(0).equals(SEEDS))return original;
        List<String> result=new ArrayList<>();
        int comment=0,dead=0,braces=0;boolean foreign=false,body=false,called=false,semi=false;
        BitSet taken=new BitSet(),loops=new BitSet();
        boolean afterTrue=false,mata=false;
        String joined="";
        for(String row:ROWS.split(text)){
            if(result.size()>4096)return original;
            int prior=comment;comment=comments(row,comment);
            if(prior!=0||row.isBlank()||row.stripLeading().startsWith("*"))continue;
            row=joined+row;joined="";
            String s=Values.mask(start(row));
            int cut=s.indexOf("//");
            if(cut>=0){
                if(s.startsWith("///",cut)){joined=row.substring(0,cut)+" ";continue;}
                s=s.substring(0,cut);
            }
            cut=s.indexOf("/*");
            if(cut>=0){
                int end=s.indexOf("*/",cut+2);
                s=s.substring(0,cut)+(end<0?"":" "+s.substring(end+2));
            }
            s=s.strip();
            if(s.isEmpty())continue;
            if(s.startsWith("#")){
                Matcher delimiter=DELIMIT.matcher(s);
                if(delimiter.matches()){semi=delimiter.group(1).equals(";");continue;}
            }
            if(semi){
                if(s.indexOf(';')!=s.length()-1)return original;
                s=s.substring(0,s.length()-1).stripTrailing();
            }
            if(foreign){
                if(s.equals("end"))foreign=false;
                else if(mata&&dead==0&&RSEED.matcher(s).find())result.add(SEEDS);
                continue;
            }
            Matcher block=FOREIGN.matcher(s);
            if(block.matches()){foreign=true;mata=block.group(1)!=null;continue;}
            if(dead>0){if(s.endsWith("{"))dead++;else if(s.equals("}"))dead--;continue;}
            // A literal true branch excludes its following else, even with nested blocks.
            afterTrue=afterTrue&&ELSE.matcher(s).find();
            if(afterTrue||disabled(s)){if(s.endsWith("{"))dead=1;continue;}
            if(s.endsWith("{")){
                Trip trip=trip(s);
                if(trip==Trip.EMPTY){dead=1;continue;}
                loops.set(braces,trip==Trip.ENTERS);
                taken.set(braces++,enabled(s));continue;
            }
            if(s.equals("}")){if(braces==0)return original;afterTrue=taken.get(--braces);continue;}
            if(braces>0&&loops.get(braces-1)&&(s.contains("continue")||s.contains("exit"))){
                Matcher jump=TRANSFER.matcher(s);
                if(jump.find()){
                    if(braces==1&&jump.group(1).equals("exit"))result.add(STOP);
                    dead=1;braces--;continue;
                }
            }
            if(braces==0&&(s.equals("exit")||s.startsWith("exit "))){result.add(STOP);continue;}
            if(body&&s.equals("end")){body=false;result.add(END);continue;}
            if(defines(s)){
                Matcher m=DEFINE.matcher(s);
                if(m.lookingAt()&&!NOT_NAMES.contains(m.group(1))){
                    if(body)return original;
                    result.add(BEGIN+m.group(1));body=true;continue;
                }
                m=PROGRAM_DROP.matcher(s);if(m.matches()){result.add(DROP+m.group(1));continue;}
            }
            if(s.equals("clear all")||s.equals("clear programs")){result.add(DROP+"_all");continue;}
            if(setsSeed(s)){
                result.add(SEEDS);continue;
            }
            if(s.contains("do")||s.contains("run")||s.contains("include")){
                List<String> step=runs(row);
                if(!step.isEmpty()){
                    result.addAll(step);if(!step.get(0).equals(SEEDS))called=true;
                    continue;
                }
            }
            if(called||!names.isEmpty()){
                Matcher m=COMMAND.matcher(s);
                if(m.find()&&(names.contains(m.group(1))||called&&!Library.COMMON.contains(m.group(1))))
                    result.add(CALL+m.group(1));
            }
        }
        return body||dead!=0||foreign||braces!=0||!joined.isEmpty()||result.equals(original)?original:result;
    }
    static boolean disabled(String s){return FALSE.matcher(s).find();}
    static boolean enabled(String s){return TRUE.matcher(s).find();}
    static boolean setsSeed(String s){
        String head=start(s);
        return (head.contains("seed")||head.contains("rngstate"))&&(SEED.matcher(head).find()||MATA_SEED.matcher(head).find());
    }
    /** The checker already has complete statements. Advance the local program
     * history at calls that could draw, and before a draw in the file itself. */
    static final class LocalSeeds {
        private static final String DRAW="\0?",UNCERTAIN="\0~";
        private final List<String> actions=new ArrayList<>();
        private final Set<String> names=new HashSet<>();
        private boolean storing,hasSetter,hasDraw,limited;
        private SeedOrder order;
        private int read;
        int offset,length;
        void statement(String s,String cmd,String name,boolean inside,boolean certain,boolean sets,boolean one,int draw){
            length=0;
            if(actions.size()>=4096)return;
            if(cmd.equals("program")){
                Matcher m=DEFINE.matcher(start(s));
                if(!inside&&m.lookingAt()&&!NOT_NAMES.contains(m.group(1))){
                    storing=true;names.add(m.group(1));actions.add(BEGIN+m.group(1));
                }else if((m=PROGRAM_DROP.matcher(start(s))).matches())actions.add(DROP+m.group(1));
                return;
            }
            if(cmd.equals("end")){
                if(storing)actions.add(END);
                storing=false;return;
            }
            if(inside!=storing)return;
            if(s.equals("clear all")||s.equals("clear programs")){actions.add(DROP+"_all");return;}
            if(inside&&cmd.equals("exit")){actions.add(certain?STOP:UNCERTAIN);return;}
            if(inside&&sets){actions.add(SEEDS);hasSetter=true;return;}
            if(inside&&draw>0){
                if(certain){actions.add(DRAW+draw);hasDraw=true;}
                else actions.add(UNCERTAIN);
                return;
            }
            if(inside&&(cmd.equals("do")||cmd.equals("run")||cmd.equals("include"))){actions.add(UNCERTAIN);return;}
            if(name.isEmpty()||name.length()>32||names.isEmpty())return;
            String call;
            offset=0;
            if(one){
                Matcher m=COMMAND.matcher(start(s));
                if(!m.find())return;
                call=m.group(1);offset=m.start(1);
                if(inside&&call.equals("exit")){actions.add(certain?STOP:UNCERTAIN);return;}
            }else call=s.startsWith(name)?name:s.substring(0,Math.min(name.length(),s.length()));
            // A stored wrapper can call a helper defined later in the same file.
            if(!inside&&!names.contains(call))return;
            if(!certain){
                actions.add(UNCERTAIN);
                if(actions.size()>=4096)return;
            }
            actions.add(CALL+call);
            if(!inside)length=call.length();
        }
        private void advance(Checks check){
            if(limited||read==actions.size())return;
            if(order==null){order=NONE.new SeedOrder();order.check=check;}
            limited=!order.run(null,actions.subList(read,actions.size()),0);
            read=actions.size();
        }
        int firstDraw(Checks check){
            if(length==0||!hasDraw||order!=null&&!order.out.isEmpty())return 0;
            advance(check);
            if(order.out.isEmpty())return 0;
            String first=order.out.get(0);
            return first.startsWith(DRAW)?Integer.parseInt(first.substring(DRAW.length())):0;
        }
        boolean invoked(Checks check){
            if(!hasSetter)return false;
            advance(check);
            return order.out.contains(SEEDS);
        }
    }
    /** A program stores its steps. Running it later uses the definitions present at that point. */
    private final class SeedOrder{
        final List<String> out=new ArrayList<>();
        final Map<String,List<String>> active=new HashMap<>();
        int left=8192;
        Checks check;
        boolean run(Path path,List<String> events,int depth){
            if(depth>32)return false;
            List<String> body=null;
            for(String item:events){
                if(check!=null&&(left&127)==0)check.checkpoint();
                if(--left<0)return false;
                if(item.startsWith(BEGIN)){body=new ArrayList<>();active.put(item.substring(2),body);continue;}
                if(item.equals(END)){body=null;continue;}
                if(body!=null){body.add(item);continue;}
                if(item.equals(STOP))return true;
                if(item.startsWith(DROP)){
                    String name=item.substring(2);if(name.equals("_all"))active.clear();else active.remove(name);
                }else if(item.startsWith(CALL)){
                    List<String> routine=active.get(item.substring(2));
                    if(routine!=null&&!run(path,routine,depth+1))return false;
                }else{
                    out.add(item);
                    List<Path> next=named.get(item);
                    if(next==null){
                        Path leaf=places.get(item);
                        if(leaf!=null&&seedSteps.containsKey(leaf)&&!run(leaf,seedSteps.get(leaf),depth+1))return false;
                        continue;
                    }
                    Path to=next.get(0);
                    for(Path x:next)if(Objects.equals(x.getParent(),path.getParent())){to=x;break;}
                    if(!run(to,seedSteps.getOrDefault(to,steps.get(to)),depth+1))return false;
                }
            }
            return true;
        }
    }
    private List<String> seedOrder(Path p){
        if(seedSteps.isEmpty())return order(p);
        List<String> out=seedFlat.get(p);if(out!=null)return out;
        SeedOrder seed=new SeedOrder();
        if(!seed.run(p,seedSteps.getOrDefault(p,steps.get(p)),0))return order(p);
        if(stored.addAndGet(seed.out.size())<2_000_000)seedFlat.put(p,seed.out);
        return seed.out;
    }
    /** An identifiable caller sets a seed before it reaches this do-file.
     * A setter in a nearby but unrelated file does not establish that order. */
    boolean driverSeeded(Path own){
        if(open)return true;
        if(own==null)return false;
        String me=file(own);
        if(ambiguousFiles.contains(me))return false;
        for(Path main:callers().getOrDefault(me,List.of())){
            if(main.equals(own))continue;
            boolean prior=false;
            for(String step:seedOrder(main)){
                if(step.equals(me)){if(prior)return true;break;}
                if(!prior&&ambiguousFiles.contains(step))break;
                if(step.equals(SEEDS))prior=true;
            }
        }
        return false;
    }
    /** Some other do-file of the project, or one in a folder close by, sets a seed or runs a file that is not here.
     * Then this file alone does not show whether the numbers can be repeated. */
    boolean seeded(Path own){
        if(own==null)return false;
        if(open)return true;
        Set<Path> all=setters;
        if(all==null){all=new HashSet<>();for(var e:steps.entrySet())if(all.size()<ENOUGH)for(String s:e.getValue())if(s.equals(SEEDS)||!s.equals("*")&&!files.contains(s)){all.add(e.getKey());break;}setters=all;}
        Set<Path> near=own.getParent()==null?Set.of():nearby(own.getParent());
        if(all.isEmpty()&&near.isEmpty())return false;
        Set<String> later=all.size()<ENOUGH&&near.size()<ENOUGH?later(own):Set.of();
        return others(all,own,later)||others(near,own,later);
    }
    private static final int ENOUGH=12;
    private volatile Set<Path> setters;
    private static boolean others(Set<Path> all,Path own,Set<String> later){for(Path p:all)if(!p.equals(own)&&!later.contains(file(p)))return true;return false;}
    /** A seed that is set after this file has run comes too late. These run later in every do-file that runs this one.
     * Empty when one of those can have set a seed before, and when a name can stand for two files. */
    private Set<String> later(Path own){
        String me=file(own);Set<String> out=new HashSet<>();
        for(Path main:callers().getOrDefault(me,List.of())){
            if(main.equals(own))continue;
            List<String> all=order(main);int at=all.indexOf(me);
            for(String s:all.subList(0,at))if(seeds(s)||named.getOrDefault(s,List.of()).size()>1)return Set.of();
            out.addAll(all.subList(at+1,all.size()));
        }
        // What this file runs itself can come before its random numbers.
        out.removeAll(order(own));out.remove(me);out.removeIf(s->named.getOrDefault(s,List.of()).size()>1);return out;
    }
    /** The same question for one do-file that a line runs. seeded() has asked about those of the project. */
    boolean seeds(String step){return open||step.equals(SEEDS)||step.equals("*")||!files.contains(step);}
    /** Follow a preceding do, run or include. The flattened order already contains nested steps. */
    boolean seedsIn(String step){
        if(seeds(step)||ambiguousFiles.contains(step))return true;
        List<Path> paths=named.get(step);
        if(paths==null){
            Path leaf=places.get(step);
            if(leaf==null||!seedSteps.containsKey(leaf))return false;
            paths=List.of(leaf);
        }
        for(Path path:paths)
            for(String nested:seedOrder(path))if(seeds(nested)||ambiguousFiles.contains(nested))return true;
        return false;
    }
    private final Map<Path,Set<Path>> close=new ConcurrentHashMap<>();
    private static final class Near {final Set<Path> found;final long made=System.nanoTime();Near(Set<Path> found){this.found=found;}}
    private static final Map<Path,Near> neighbours=new ConcurrentHashMap<>();private static final Set<Path> looking=ConcurrentHashMap.newKeySet();
    private Set<Path> nearby(Path folder){
        if(!live)return close.computeIfAbsent(folder,ProjectCommands::search);
        // While someone types, the search runs beside the check. Until it is done, nobody can say that no seed is set.
        Near n=neighbours.get(folder);
        if((n==null||System.nanoTime()-n.made>6*KEEP)&&looking.add(folder))Background.IO.execute(()->{
            try{if(neighbours.size()>200)neighbours.clear();neighbours.put(folder,new Near(search(folder)));}finally{looking.remove(folder);if(n==null)arrivals.incrementAndGet();}
        });
        return n==null?UNSURE:n.found;
    }
    private static final Set<Path> UNSURE=Set.of(Path.of("a"),Path.of("b"));
    /** Do-files that set a seed in this folder, in up to three folders above it, and in the folders beside these. */
    private static Set<Path> search(Path folder){
        Set<Path> out=new HashSet<>();int[] left={400};Path at=folder.toAbsolutePath().normalize();
        for(int i=0;i<4&&at!=null&&!shared(at)&&out.size()<ENOUGH;i++,at=at.getParent()){
            List<Path> below=new ArrayList<>();look(at,below,out,left);
            for(Path p:below)if(out.size()<ENOUGH&&left[0]>0)look(p,null,out,left);
        }
        return out;
    }
    private static void look(Path folder,List<Path> below,Set<Path> out,int[] left){
        try(DirectoryStream<Path> s=Files.newDirectoryStream(folder)){
            for(Path p:s){
                if(left[0]<=0||out.size()>=ENOUGH)return;
                BasicFileAttributes a=Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS);
                if(a.isDirectory()){if(below!=null&&below.size()<60&&!SKIP.contains(file(p)))below.add(p);}
                else if(a.isRegularFile()&&file(p).endsWith(".do")){left[0]--;Source x=source(p,a);if(x!=null&&x.runs.contains(SEEDS))out.add(p);}
            }
        }catch(IOException|DirectoryIteratorException|SecurityException ignored){}
    }
    private void flatten(Path p,List<String> out,Set<Path> open){
        if(out.size()>4000||!open.add(p))return;
        for(String s:steps.getOrDefault(p,List.of())){
            out.add(s);
            List<Path> next=named.get(s);if(next==null)continue;
            // Two parts of a project can each have a setup.do.
            Path to=next.get(0);for(Path x:next)if(Objects.equals(x.getParent(),p.getParent())){to=x;break;}
            flatten(to,out,open);
        }
        open.remove(p);
    }
    private static final Pattern BRACES=Pattern.compile("\\$\\{(\\w+)\\}");
    /** What the text runs with do, run or include, and where it sets the seed, outside comments. */
    static List<String> runs(String text){
        return runs(text,false);
    }
    /** Seed and driver comparisons use leaf names. Reading a referenced script needs its relative path. */
    private static List<String> runs(String text,boolean paths){
        if(!text.contains("do")&&!text.contains("run")&&!text.contains("include")&&!text.contains("set "))return List.of();
        List<String> out=new ArrayList<>();int depth=0;
        for(String row:ROWS.split(text)){
            if(depth==0&&!row.stripLeading().startsWith("*")){
                // if ${clean} == 1 do "clean.do"
                String head=start(row);if(head.contains("${"))head=BRACES.matcher(head).replaceAll("\\$$1");
                boolean calls=head.contains("do")||head.contains("run")||head.contains("include");Matcher m=calls?RUNS.matcher(head):null;
                if(head.contains("set ")&&found(SEED.matcher(head),-1))out.add(SEEDS);
                else if(calls&&found(m,1)){
                    String path=m.group(1).strip();
                    if(path.startsWith("`\"")){int e=path.indexOf("\"'");path=path.substring(2,e<2?path.length():e);}
                    else if(path.startsWith("\"")){int e=path.indexOf('"',1);path=path.substring(1,e<1?path.length():e);}
                    else path=path.split("[\\s,;]",2)[0];
                    String last=path.substring(Math.max(path.lastIndexOf('/'),path.lastIndexOf('\\'))+1);
                    String target=paths?path.replace('\\','/'):lower(last);
                    boolean outside=paths&&(target.startsWith("/")||target.indexOf(':')>=0||("/"+target+"/").contains("/../"));
                    if(last.isEmpty()||outside||target.indexOf('`')>=0||target.indexOf('$')>=0||target.indexOf('\'')>=0)out.add("*");
                    else out.add(last.indexOf('.')<0?target+".do":target);
                }
            }
            depth=comments(row,depth);
        }
        return out;
    }
    private static final class Source {
        final FileTime time;final long size;final Set<String> names;final List<String> runs,seed;
        Source(FileTime t,long size,String text){time=t;this.size=size;names=MENTION.matcher(text).find()?spelled(text):Set.of();runs=runs(text);seed=seedSteps(text,runs,names);}
    }
    private static final Map<Path,Source> read=new ConcurrentHashMap<>();
    private static final Map<Path,ProjectCommands> known=new ConcurrentHashMap<>();
    private static final Set<Path> loading=ConcurrentHashMap.newKeySet();

    /** Programs that the text defines, outside comments. */
    static Set<String> defined(String text){
        if(!MENTION.matcher(text).find())return Set.of();
        Set<String> out=new HashSet<>();for(String x:spelled(text))out.add(lower(x));return out;
    }
    /** The same names as they are written. Stata tells Display from display. */
    static Set<String> spelled(String text){
        Set<String> out=new HashSet<>();int depth=0;String start="";
        for(int at=0,end;at<=text.length();at=end+1){
            end=text.indexOf('\n',at);if(end<0)end=text.length();
            String row=text.substring(at,end>at&&text.charAt(end-1)=='\r'?end-1:end);
            if(depth==0){
                String line=start(start.isEmpty()?row:start+row);start="";
                if(defines(line)&&!(row.stripLeading().startsWith("*")&&row.indexOf(';')<0)){
                    for(Matcher m=DEFINE.matcher(line);m.find();)if(!NOT_NAMES.contains(m.group(1)))out.add(m.group(1));
                    if(line.length()<400&&BROKEN.matcher(line).find())start=line.replaceFirst("///.*","")+" ";
                }
            }
            depth=comments(row,depth);
        }
        return out;
    }
    /** The line has program, or a short form of it, as a word. The full pattern is slow, and this runs for every line. */
    private static boolean defines(String s){
        for(int i=s.indexOf("pr");i>=0;i=s.indexOf("pr",i+1)){
            if(i>0&&(Character.isLetterOrDigit(s.charAt(i-1))||s.charAt(i-1)=='_'))continue;
            int k=i;while(k<s.length()&&Character.isLetter(s.charAt(k)))k++;
            if(k-i<=7&&"program".startsWith(s.substring(i,k)))return true;
        }
        return false;
    }
    private static int comments(String row,int depth){
        if(depth==0&&row.indexOf("/*")<0||depth>0&&row.indexOf("*/")<0&&row.indexOf("/*")<0)return depth;
        boolean quote=false;
        for(int i=0;i<row.length();i++){
            char c=row.charAt(i),next=i+1<row.length()?row.charAt(i+1):0;
            if(depth==0&&c=='"')quote=!quote;
            else if(quote)continue;
            else if(c=='/'&&next=='*'){depth++;i++;}
            else if(depth>0&&c=='*'&&next=='/'){depth--;i++;}
            else if(depth==0&&c=='/'&&next=='/'&&(i==0||Character.isWhitespace(row.charAt(i-1))))break;
        }
        return depth;
    }
    private static final Pattern INSTALL=Pattern.compile("(?i)^(?!\\s*\\*)((?:.*[\\s:])?)(?:ssc|net)\\s+inst(?:a(?:ll?)?)?\\s+\"?([a-z_]\\w*)"),CAPTURED=Pattern.compile("(?i)\\bcap(?:t(?:u(?:re?)?)?)?\\b"),
        LOOSE=Pattern.compile("(?im)^[ \\t]*(?:(?:cap\\w*|qui\\w*|noi\\w*)\\s+)*pr(?:o(?:g(?:r(?:am?)?)?)?)?[ \\t]+(?:de(?:f(?:i(?:ne?)?)?)?[ \\t]+)?\\w*[`$]");
    /** Adds the programs that this file defines and, with + in front, the packages that it installs. Says what it runs. */
    static List<String> source(Path p,Set<String> names)throws IOException{
        Source s=source(p,Files.readAttributes(p,BasicFileAttributes.class));if(s==null)throw new IOException("too large");
        names.addAll(s.names);String text=new String(Files.readAllBytes(p),StandardCharsets.UTF_8);
        List<String> out=new ArrayList<>(runs(text,true));
        // The name of a program comes from a macro.
        if(LOOSE.matcher(text).find())out.add("*");
        if(text.contains("inst")){
            int depth=0;
            for(String row:ROWS.split(text)){
                if(depth==0&&row.contains("inst")){Matcher m=INSTALL.matcher(start(row));if(m.find()&&!CAPTURED.matcher(m.group(1)).find()&&m.group(1).indexOf("//")<0)names.add("+"+lower(m.group(2)));}
                depth=comments(row,depth);
            }
        }
        return out;
    }
    private static Source source(Path p,BasicFileAttributes a)throws IOException{
        if(!a.isRegularFile()||a.size()>Document.LIMIT)return null;
        Source s=read.get(p);
        if(s==null||s.size!=a.size()||!s.time.equals(a.lastModifiedTime())){
            s=new Source(a.lastModifiedTime(),a.size(),new String(Files.readAllBytes(p),StandardCharsets.UTF_8));
            if(read.size()>20000)read.clear();
            read.put(p,s);
        }
        return s;
    }
    /** Reads one file. The date and size are known when the file comes from a folder list, and asking again for each of 2,000 files takes a moment. */
    private void add(Path p,BasicFileAttributes a){
        String file=lower(p.getFileName().toString());
        places.merge(file,p,(one,two)->two.getNameCount()<one.getNameCount()?two:one);
        if(file.endsWith(".ado")){
            String name=file.substring(0,file.length()-4),real=p.getFileName().toString();ados.add(name);
            // Windows finds Scorezone.ado for scorezone as well.
            spellings.computeIfAbsent(name,k->new TreeSet<>()).addAll(Arrays.asList(name,real.substring(0,real.length()-4)));return;
        }
        try{
            if(a==null)a=Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS);
            Source s=source(p,a);if(s==null)return;
            for(String real:s.names){
                String name=lower(real);spellings.computeIfAbsent(name,k->new TreeSet<>()).add(real);
                List<Path> at=programs.computeIfAbsent(name,k->new ArrayList<>(1));if(!at.contains(p))at.add(p);
            }
            if(!files.add(file))ambiguousFiles.add(file);
            if(!s.runs.isEmpty())steps.put(p,s.runs);
            if(s.seed!=s.runs)seedSteps.put(p,s.seed);
        }catch(IOException|SecurityException ignored){}
    }
    /** The files of a folder scan, and the rest of the project that the folder belongs to. */
    static ProjectCommands of(Collection<Path> sources,Path folder){
        ProjectCommands out=new ProjectCommands(false);
        Map<Path,BasicFileAttributes> files=new LinkedHashMap<>();
        for(Path p:sources)files.put(p.toAbsolutePath().normalize(),null);
        if(folder!=null)files.putAll(walk(root(folder)));
        files.forEach(out::add);
        out.index();return out;
    }
    /** The project around one saved file or editor tab. While someone types, an old answer is better than a wait. */
    static ProjectCommands around(Path folder,boolean live){
        if(folder==null)return NONE;
        Path root=live?recent(folder):root(folder);ProjectCommands old=known.get(root);
        if(live){
            if((old==null||System.nanoTime()-old.made>KEEP)&&loading.add(root))Background.IO.execute(()->{
                try{ProjectCommands all=of(List.of(),root);all.live=true;known.put(root,all);}finally{loading.remove(root);if(old==null)arrivals.incrementAndGet();}
            });
            return old==null?READING:old;
        }
        if(known.size()>200)known.clear();
        ProjectCommands fresh=of(List.of(),root);known.put(root,fresh);return fresh;
    }

    private static final class Root {final Path folder,at;final long made=System.nanoTime();Root(Path folder,Path at){this.folder=folder;this.at=at;}}
    private static volatile Root recent;
    /** The search for the top folder reads up to four folders. Once in a few seconds is enough while someone types. */
    private static Path recent(Path folder){
        Root r=recent;
        if(r==null||!r.folder.equals(folder)||System.nanoTime()-r.made>KEEP)recent=r=new Root(folder,root(folder));
        return r.at;
    }
    /** The project that a document belongs to, and its own file there. */
    static final class Place {
        static final Place NOWHERE=new Place(null,NONE);
        final Path own;final ProjectCommands project;
        Place(Path own,ProjectCommands project){this.own=own;this.project=project;}
    }
    static Place place(Document d,Path home,boolean live){
        Path own=file(d,home);
        if(own!=null)return new Place(own,around(own.getParent(),live));
        if(home==null||d.editor==0||d.name.indexOf('/')>=0||d.name.indexOf('\\')>=0)return Place.NOWHERE;
        // Stata often works in the project folder while the do-file is in a folder below it.
        ProjectCommands all=around(home,live);own=all.find(d.name);
        return own!=null||all.open?new Place(own,all):Place.NOWHERE;
    }
    /** An ado-file. When the title leaves out .ado, its first command shows it: it defines a program with that name. */
    static boolean ado(Document d){
        String name=lower(d.name);if(name.endsWith(".ado"))return true;
        if(d.editor==0||name.endsWith(".do"))return false;
        int depth=0;
        for(int at=0,end;at<d.text.length();at=end+1){
            end=d.text.indexOf('\n',at);if(end<0)end=d.text.length();
            String row=start(d.text.substring(at,end).strip());
            if(depth==0&&!row.isEmpty()&&!row.startsWith("*")&&!row.startsWith("//")&&!row.startsWith("/*")){
                Matcher m=DEFINE.matcher(row);return m.lookingAt()&&lower(m.group(1)).equals(name);
            }
            depth=comments(row,depth);
        }
        return false;
    }
    /** Where a document is saved, or null. The editor title can be a bare file name, so try the folder Stata works in. */
    static Path file(Document d,Path home){
        try{
            if(!d.editable&&d.editor==0){Path p=Path.of(d.id);return p.getParent()==null?null:p.toAbsolutePath().normalize();}
            if(d.editor==0)return null;
            Path p=Path.of(d.name);
            if(!p.isAbsolute()){if(home==null||p.getNameCount()!=1)return null;p=home.resolve(p);}
            String name=lower(d.name);
            if(p.getFileName()!=null&&!name.endsWith(".do")&&!name.endsWith(".ado"))for(String end:List.of(".do",".ado")){
                Path full=p.resolveSibling(p.getFileName()+end);if(Files.isRegularFile(full,NOFOLLOW_LINKS))return full.toAbsolutePath().normalize();
            }
            return Files.isRegularFile(p,NOFOLLOW_LINKS)?p.toAbsolutePath().normalize():null;
        }catch(InvalidPathException|SecurityException e){return null;}
    }
    /** Go up while the folder above also holds Stata code, but never into a folder that many projects share. */
    static Path root(Path folder){
        Path at=folder.toAbsolutePath().normalize();
        for(int i=0;i<3;i++){
            Path up=at.getParent();
            if(up==null||shared(at)||shared(up)||!code(up))break;
            at=up;
        }
        return at;
    }
    /** OneDrive - Office, Dropbox (Team) */
    private static final Pattern SYNCED=Pattern.compile("(?i)(?:onedrive|dropbox|google ?drive|icloud ?drive|box sync)(?:[^a-z].*)?");
    static boolean shared(Path p){
        return p.getParent()==null||p.getFileName()==null||SHARED.contains(lower(p.getFileName().toString()))||SYNCED.matcher(p.getFileName().toString()).matches()||
            p.equals(Path.of(System.getProperty("user.home")).toAbsolutePath().normalize());
    }
    private static boolean code(Path dir){
        try(DirectoryStream<Path> s=Files.newDirectoryStream(dir)){
            int n=0;
            for(Path p:s){
                String name=lower(p.getFileName().toString());
                if(name.endsWith(".do")||ADO_FOLDER.matcher(name).matches()&&Files.isDirectory(p,NOFOLLOW_LINKS))return true;
                if(++n>4000)return false;
            }
        }catch(IOException|DirectoryIteratorException|SecurityException ignored){}
        return false;
    }
    private static Map<Path,BasicFileAttributes> walk(Path root){
        Map<Path,BasicFileAttributes> out=new LinkedHashMap<>();int[] folders={0};
        // In a shared folder take only the files beside this one and an ado folder.
        boolean wide=!shared(root);
        try{
            Files.walkFileTree(root,EnumSet.noneOf(FileVisitOption.class),DEPTH,new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a){
                    if(p.equals(root))return FileVisitResult.CONTINUE;
                    if(a.isSymbolicLink()||a.isOther()||SKIP.contains(lower(p.getFileName().toString())))return FileVisitResult.SKIP_SUBTREE;
                    if(!wide&&!lower(root.relativize(p).getName(0).toString()).equals("ado"))return FileVisitResult.SKIP_SUBTREE;
                    return ++folders[0]>FOLDERS?FileVisitResult.TERMINATE:FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a){
                    String name=lower(p.getFileName().toString());
                    if(a.isRegularFile()&&(name.endsWith(".do")||name.endsWith(".ado")))out.put(p,a);
                    return out.size()>=SOURCES?FileVisitResult.TERMINATE:FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path p,IOException e){return FileVisitResult.CONTINUE;}
            });
        }catch(IOException|SecurityException ignored){}
        return out;
    }
}
