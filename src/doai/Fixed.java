package doai;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.regex.*;
import static doai.Library.lower;

/**
 * What a do-file says about itself in plain text: the texts of its macros, the commands that it installs, and the files
 * and folders from which it takes commands. It is read only when a finding depends on it. Nothing is run.
 */
final class Fixed {
    private static final Pattern SETS=Pattern.compile("(?i)(?<![\\w`$])(?:loc(?:al?)?|(gl(?:o(?:b(?:al?)?)?)?))\\s+(\\+\\+|--)?([a-z_0-9]\\w*)(?![\\w(\\[`'$])"),
        EACH=Pattern.compile("(?i)^foreach\\s+(\\w+)\\s+(?:in\\s|of\\s+(any|loc(?:al?)?|glo(?:b(?:al?)?)?)\\s)(.*?)\\{?\\s*$"),LOOP=Pattern.compile("(?i)^for(?:each|v\\w*)\\s+(\\w+)"),
        OPTION=Pattern.compile("(?i)\\bl(?:o(?:c(?:al?)?)?)?\\s*\\(\\s*(\\w+)"),MATA=Pattern.compile("st_(?:local|global)\\s*\\(\\s*\"(\\w+)\"|c_local\\s+(\\w+)"),WORD=Pattern.compile("[A-Za-z_0-9]\\w*"),
        MACRO=Pattern.compile("`([\\w]+)'|\\$\\{(\\w+)\\}|\\$(\\w+)"),
        INSTALL=Pattern.compile("(?i)(?:^|[\\s:])(ssc|net)\\s+inst(?:a(?:ll?)?)?\\s+([^\\s,]+)"),CAPTURE=Pattern.compile("(?i)\\bcap(?:t(?:u(?:re?)?)?)?\\s*:?\\s*(?:(?:qui\\w*|noi?\\w*)\\s*:?\\s*)*$"),
        RUN=Pattern.compile("(?i)(?:^|[\\s:])(?:do|run|include)\\s+(\\S)"),FOLDER=Pattern.compile("(?i)^(?:adopath\\s*(?:\\+{1,2})?\\s*|sysdir\\s+set\\s+\\w+\\s+)(\\S)");
    /** These give macros values that depend on the data or on the caller. */
    private static final Set<String> NAMERS=Set.of("args","gettoken","tempvar","tempname","tempfile","unab","syntax","tokenize","macro","ds","marksample","fvunab","tsunab","mata");
    private static final Object UNKNOWN=new Object();
    private final Document doc;private final List<Checks.Item> items;
    private Map<String,List<Object[]>> sets;
    Fixed(Document doc,List<Checks.Item> items){this.doc=doc;this.items=items;}
    /** Notes every line that gives a macro its text. */
    private void read(){
        sets=new HashMap<>();
        for(Matcher m=MATA.matcher(doc.text);m.find();){String n=m.group(1)!=null?m.group(1):m.group(2);set(n,0,UNKNOWN);set("$"+n,0,UNKNOWN);}
        for(int i=0;i<items.size();i++){
            Checks.Item it=items.get(i);if(it.foreign)continue;
            Checks.Parsed p=it.syntax();String k=it.key,c=p.command;
            Matcher m=LOOP.matcher(p.body);
            if(m.find()){
                Matcher e=EACH.matcher(p.body);
                if(!e.matches()){set(m.group(1),i,UNKNOWN);continue;}
                String kind=e.group(2)==null?"":lower(e.group(2)),raw=doc.text.substring(it.pos+p.skip+e.start(3),it.pos+p.skip+e.end(3)).strip();
                Set<String> all=kind.startsWith("loc")||kind.startsWith("glo")?before((kind.startsWith("g")?"$":"")+raw,i):raw.indexOf('\n')>=0?null:each(raw,i);
                if(all==null)set(m.group(1),i,UNKNOWN);
                else for(String list:all)for(String w:list.replace("\"","").strip().split("\\s+"))set(m.group(1),i,w);
                continue;
            }
            if(NAMERS.contains(c)){for(Matcher w=WORD.matcher(p.body);w.find();)set(w.group(),i,UNKNOWN);continue;}
            if(k.indexOf('(')>=0)for(m=OPTION.matcher(k);m.find();)set(m.group(1),i,UNKNOWN);
            m=SETS.matcher(k);if(!m.find())continue;
            String name=(m.group(1)==null?"":"$")+m.group(3);
            set(name,i,m.group(2)!=null?UNKNOWN:text(it,m.end()));
        }
    }
    private void set(String name,int at,Object text){sets.computeIfAbsent(name,x->new ArrayList<>(2)).add(new Object[]{at,text});}
    /** The plain text that starts here and goes on to the end of the statement. */
    private Object text(Checks.Item it,int from){
        int a=it.pos+from,b=it.pos+it.key.length();
        // The last word can be a string, which the statement shows as ~ only.
        if(it.key.endsWith("~")){
            int q=b-1;boolean wide=doc.text.startsWith("`\"",q);int e=doc.text.indexOf(wide?"\"'":"\"",q+1);if(e<0)return UNKNOWN;b=e+(wide?2:1);
        }
        String t=a>=b?"":doc.text.substring(a,b);if(t.indexOf('\n')>=0||t.indexOf('\r')>=0||t.contains("/*"))return UNKNOWN;
        t=t.strip();if(t.startsWith("=")||t.startsWith(":"))return UNKNOWN;
        t=bare(t);return t.indexOf('`')>=0||t.indexOf('$')>=0?UNKNOWN:t;
    }
    private static String bare(String t){
        if(t.length()>3&&t.startsWith("`\"")&&t.endsWith("\"'"))return t.substring(2,t.length()-2);
        return t.length()>1&&t.charAt(0)=='"'&&t.indexOf('"',1)==t.length()-1?t.substring(1,t.length()-1):t;
    }
    /** The texts that this macro can have on this line, or null when nobody can say. A global begins with $. */
    Set<String> before(String name,int at){
        if(sets==null)read();
        List<Object[]> all=sets.get(name);if(all==null)return null;
        Set<String> out=new LinkedHashSet<>();
        for(Object[] x:all)if((int)x[0]<at){if(x[1]==UNKNOWN)return null;out.add((String)x[1]);}
        return out.isEmpty()?null:out;
    }
    /** The file gives this macro one text and no other. With a line number, the macro must have it on that line: if `skip'==1 loc c "*" can leave it empty. */
    boolean always(String name,String text,int at){
        if(sets==null)read();
        List<Object[]> all=sets.get(name);if(all==null)return false;boolean sure=at<0;
        for(Object[] x:all){if(!text.equals(x[1]))return false;sure=sure||covers((int)x[0],at);}
        return sure;
    }
    /** The line that opens the innermost block around each line, or -1. */
    private int[] block;
    /** Whenever line at runs, line k has run before it, or line k is the head of the loop around it. */
    private boolean covers(int k,int at){
        if(!inScope(k,at))return false;
        String cmd=items.get(k).syntax().command;
        return cmd.equals("local")||cmd.equals("global")||items.get(k).key.strip().endsWith("{");
    }
    /** The caller is in the same block as k or inside one nested under it. */
    private boolean inScope(int k,int at){
        if(k>=at||at>=items.size())return false;
        if(block==null){
            int[] b=new int[items.size()];int now=-1;
            for(int i=0;i<b.length;i++){
                Checks.Item it=items.get(i);if(it.foreign){b[i]=now;continue;}String t=it.key.strip();
                if(t.startsWith("}")&&now>=0)now=b[now];b[i]=now;if(t.endsWith("{"))now=i;
            }
            block=b;
        }
        int b=items.get(k).key.strip().endsWith("{")?k:block[k];
        for(int p=block[at];p!=b;p=block[p])if(p<0)return false;
        return true;
    }
    /** The texts that this macro can still have on this line. A new value replaces the old ones. */
    private Set<String> live(String name,int at){
        if(sets==null)read();List<Object[]> all=sets.get(name);if(all==null)return null;int from=-1;
        for(Object[] x:all)if((int)x[0]>from&&covers((int)x[0],at))from=(int)x[0];
        Set<String> out=new LinkedHashSet<>();
        for(Object[] x:all)if((int)x[0]<at&&(int)x[0]>=from){if(x[1]==UNKNOWN)return null;out.add((String)x[1]);}
        return out.isEmpty()?null:out;
    }
    /** Every text that this can stand for once its macros are filled in, or null. */
    Set<String> each(String raw,int at){
        Set<String> now=new LinkedHashSet<>(Set.of(raw));
        for(int turn=0;turn<6;turn++){
            Set<String> next=new LinkedHashSet<>();boolean any=false;
            for(String t:now){
                Matcher m=MACRO.matcher(t);
                if(!m.find()){if(t.indexOf('`')>=0||t.indexOf('$')>=0)return null;next.add(t);continue;}
                Set<String> v=before(m.group(1)!=null?m.group(1):"$"+(m.group(2)!=null?m.group(2):m.group(3)),at);if(v==null)return null;
                any=true;for(String x:v)next.add(t.substring(0,m.start())+x+t.substring(m.end()));
            }
            now=next;if(!any)return now;if(now.size()>60)return null;
        }
        return null;
    }
    /** A macro on this line holds a bracket without its partner, so the line alone does not show whether the brackets match. */
    boolean uneven(String s,int at){
        for(Matcher m=MACRO.matcher(s);m.find();){
            Set<String> v=live(m.group(1)!=null?m.group(1):"$"+(m.group(2)!=null?m.group(2):m.group(3)),at);
            if(v!=null)for(String t:v){int round=0,square=0;for(int i=0;i<t.length();i++)switch(t.charAt(i)){case '(':round++;break;case ')':round--;break;case '[':square++;break;case ']':square--;break;default:}if(round!=0||square!=0)return true;}
        }
        return false;
    }
    private Map<String,Integer> installed;
    /** An earlier line installs this command, and the file stops if that fails. */
    boolean installs(String name,int at){
        if(installed==null){
            installed=new HashMap<>();
            if(doc.text.contains("inst"))for(int i=0;i<items.size();i++){
                Checks.Item it=items.get(i);if(it.foreign||it.key.indexOf("inst")<0)continue;
                for(Matcher m=INSTALL.matcher(it.key);m.find();){
                    if(CAPTURE.matcher(it.key.substring(0,m.start(1))).find())continue;
                    int a=it.pos+m.start(2),b=it.pos+m.end(2);if(doc.text.charAt(a)=='"'){int e=doc.text.indexOf('"',a+1);if(e<0)continue;b=e+1;}
                    Set<String> all=each(bare(doc.text.substring(a,b)),i);
                    if(all!=null)for(String x:all)installed.putIfAbsent(lower(x),i);
                }
            }
        }
        Integer i=installed.get(name);return i!=null&&i<at;
    }
    /** A do-file that this one runs, or a folder that it adds. */
    private static final class Source {
        final int at;final String label;final boolean open;final List<Loaded> files=new ArrayList<>();Path folder;
        Source(int at,String label,boolean open){this.at=at;this.label=label;this.open=open;}
    }
    /** The programs that a do-file defines, and + with the name of each package that it installs. */
    private static final class Loaded {final Set<String> names=new HashSet<>();boolean whole=true;}
    private static final class Answer {final Object value;final long made=System.nanoTime();Answer(Object value){this.value=value;}}
    private static final Map<String,Answer> answers=new ConcurrentHashMap<>();private static final Set<String> looking=ConcurrentHashMap.newKeySet();
    private static final Object NOTHING=new Object();private static final long KEEP=TimeUnit.SECONDS.toNanos(5);
    /** Someone is typing. */
    private boolean live;
    /** A question about files. While someone types, it is answered beside the check, and null means that nobody knows yet. */
    private Object ask(String key,Supplier<Object> look){
        if(!live)return look.get();
        Answer a=answers.get(key);
        if((a==null||System.nanoTime()-a.made>KEEP)&&looking.add(key))Background.IO.execute(()->{
            try{if(answers.size()>2000)answers.clear();answers.put(key,new Answer(look.get()));}finally{looking.remove(key);if(a==null)ProjectCommands.arrivals.incrementAndGet();}
        });
        return a==null?null:a.value;
    }
    private List<Source> sources;
    /** Files are still being read. */
    private boolean waiting;
    private int first=-1;
    /** Some line before this one runs a do-file or adds a folder. Most do-files have none, and this runs with each key. */
    private boolean brings(int at){
        if(first<0){
            first=items.size();
            for(int i=0;i<first;i++)if(!items.get(i).foreign)switch(items.get(i).syntax().command){
                case "do":case "run":case "include":case "adopath":case "sysdir":case "cd":first=i;break;
                case "if":case "else":if(RUN.matcher(items.get(i).key).find())first=i;break;
                default:
            }
        }
        return first<at;
    }
    /** The word at this place, without its quotes. */
    private String word(int a){
        String t=doc.text;if(t.startsWith("`\"",a)){int e=t.indexOf("\"'",a+2);return e<0?"":t.substring(a+2,e);}
        if(t.charAt(a)=='"'){int e=t.indexOf('"',a+1);return e<0?"":t.substring(a+1,e);}
        int e=a;while(e<t.length()&&!Character.isWhitespace(t.charAt(e))&&",;".indexOf(t.charAt(e))<0)e++;return t.substring(a,e);
    }
    private static Path place(String raw,boolean folder,List<Path> roots){
        try{
            Path p=Path.of(raw.replace('\\','/'));
            for(Path r:p.isAbsolute()?List.of(p):roots){
                Path q=(p.isAbsolute()?p:r.resolve(p)).normalize();if(folder?Files.isDirectory(q):Files.isRegularFile(q))return q;
            }
        }catch(InvalidPathException|SecurityException ignored){}
        return null;
    }
    private static String file(String x){return x.indexOf('.',Math.max(x.lastIndexOf('/'),x.lastIndexOf('\\'))+1)<0?x+".do":x;}
    /** False when a question about files has no answer yet. */
    private boolean find(List<Path> roots){
        List<Source> found=new ArrayList<>();boolean known=true;
        for(int i=0;i<items.size();i++){
            Checks.Item it=items.get(i);if(it.foreign)continue;
            Checks.Parsed p=it.syntax();String c=p.command;
            if(c.equals("do")||c.equals("run")||c.equals("include")||c.equals("if")||c.equals("else")){
                Matcher m=RUN.matcher(it.key);if(!m.find())continue;
                String raw=word(it.pos+m.start(1));Set<String> all=raw.isEmpty()?null:each(raw,i);Source s=new Source(i,shown(raw),all==null);found.add(s);
                if(all!=null)for(String x:all){
                    List<Path> from=List.copyOf(roots);
                    Object o=ask("do\n"+x+"\n"+from,()->{Loaded l=new Loaded();Path f=place(file(x),false,from);l.whole=f!=null&&read(f,l.names,from,0);return l;});
                    if(o==null)known=false;else s.files.add((Loaded)o);
                }
            }else if(c.equals("adopath")||c.equals("sysdir")||c.equals("cd")){
                Matcher m=FOLDER.matcher(p.body);boolean cd=c.equals("cd");int a=cd?p.body.length()>3?3:-1:m.find()?m.start(1):-1;if(a<0)continue;
                while(a<p.body.length()-1&&Character.isWhitespace(p.body.charAt(a)))a++;
                String raw=word(it.pos+p.skip+a);if(raw.isEmpty()||raw.matches("[A-Z]+"))continue;
                Set<String> all=each(raw,i);Path f=null;boolean open=all==null;
                if(all!=null)for(String x:all){
                    List<Path> from=List.copyOf(roots);Object o=ask("dir\n"+x+"\n"+from,()->{Path q=place(x,true,from);return q==null?NOTHING:q;});
                    if(o==null)known=false;else if(o==NOTHING)open=true;else f=(Path)o;
                }
                // Where a folder of cd is not here, the file cannot run here either. That says nothing about a command.
                if(f==null&&cd)continue;
                Source s=new Source(i,shown(raw),open);s.folder=f;found.add(s);if(cd)roots.add(0,f);
            }
        }
        sources=found;return known;
    }
    private static String shown(String raw){String t=raw.strip();return t.length()>60?"..."+t.substring(t.length()-57):t;}
    /** The programs of a do-file, and those of the do-files that it runs. False when one of them cannot be read. */
    private static boolean read(Path f,Set<String> names,List<Path> roots,int depth){
        if(depth>4)return false;
        try{
            List<String> runs=ProjectCommands.source(f,names);boolean whole=true;
            for(String x:runs){
                if(x.startsWith("#"))continue;
                Path g=null;
                if(!x.equals("*")){
                    if(f.getParent()!=null)g=place(x,false,List.of(f.getParent()));
                    if(g==null)g=place(x,false,roots);
                }
                if(g==null||g.equals(f)||!read(g,names,roots,depth+1))whole=false;
            }
            return whole;
        }catch(java.io.IOException|SecurityException e){return false;}
    }
    /** Where a command comes from that an earlier line brings in: "" when it is there or nobody knows yet, the name of a file or folder that cannot be read, or null. */
    String supplier(String name,String spelling,List<String> packages,int at,int reset,Path home,Path own,boolean live){
        if(waiting||!brings(at))return waiting?"":null;
        if(sources==null){
            this.live=live;List<Path> roots=new ArrayList<>();if(home!=null)roots.add(home);
            for(Path p=own==null?null:own.getParent();p!=null&&roots.size()<4;p=p.getParent())roots.add(p);
            if(!find(roots)){waiting=true;return "";}
        }
        String unread=null;
        for(Source s:sources)if(s.at<at){
            Checks.Item it=items.get(s.at);String cmd=it.syntax().command;
            // Clearing programs leaves installed packages and the ado search path intact.
            boolean path=cmd.equals("adopath")||cmd.equals("sysdir")||cmd.equals("cd");
            boolean current=reset<0||path||(s.at>reset&&!it.inProgram&&!cmd.equals("if")&&!cmd.equals("else")&&inScope(s.at,at));
            boolean open=current&&s.open;
            for(Loaded l:s.files){
                if(current&&l.names.contains(spelling))return "";
                for(String p:packages)if(l.names.contains("+"+p))return "";
                open|=current&&!l.whole;
            }
            if(s.folder!=null){
                Path f=s.folder;Object o=ask("ado\n"+name+"\n"+f,()->Files.isRegularFile(f.resolve(name+".ado"))||Files.isRegularFile(f.resolve(name.substring(0,1)).resolve(name+".ado")));
                if(o==null||(Boolean)o)return "";
            }
            // The file writes the ado-file itself.
            if(s.files.isEmpty()&&(s.folder!=null||open)&&writes(name,at))return "";
            if(open)unread=s.label;
        }
        return unread;
    }
    private boolean writes(String name,int at){
        int end=at<items.size()?items.get(at).pos:doc.text.length();
        if(ados==null){ados=new ArrayList<>();for(int k=doc.text.indexOf('.');k>=0;k=doc.text.indexOf('.',k+1))if(doc.text.regionMatches(true,k,".ado",0,4))ados.add(k);}
        for(int k:ados){
            if(k+4>end)break;int from=k-name.length();if(from<0||!doc.text.regionMatches(true,from,name,0,name.length()))continue;
            if(from==0||!Character.isLetterOrDigit(doc.text.charAt(from-1))&&doc.text.charAt(from-1)!='_')return true;
        }
        return false;
    }
    /** Where the do-file names an ado-file. */
    private List<Integer> ados;
}
