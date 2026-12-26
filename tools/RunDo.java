import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;

/**
 * Run many small do-files in a few Stata sessions, instead of starting Stata once for each.
 *
 *   java tools/RunDo.java --out=NEWFOLDER [--sessions=4] [--limit=120] [--alone] [--stata=PATH] FILE.do FOLDER ...
 *
 * Run it with the Java that Stata supplies. Each do-file runs in its own folder and gets its own log in NEWFOLDER.
 * The return codes are printed and saved in NEWFOLDER/results.csv.
 *
 * Before each do-file the session goes back to the state of a new Stata: no data, programs, macros, open files or
 * stored results, and the random numbers of a new start. A session in which a do-file changed a setting is closed.
 * Programs that your profile.do defines are gone too, so a do-file that needs them must define them.
 * This covers the settings listed below. Preferences that Stata saves itself, such as graph set, are not covered.
 * --alone starts Stata for every do-file. Use it to confirm a result that looks odd.
 *
 * A do-file that ends Stata, or passes the time limit in seconds, is run once more in a session of its own. What it
 * did before that point, such as adding a line to a file, then happens twice.
 * Do-files that write to the same file must not run at the same time. Use --sessions=1 for those.
 * Exit code: 0 all do-files ran without an error, 1 at least one returned an error, 2 at least one did not finish,
 * 3 wrong input, or Stata did not start.
 */
public final class RunDo {
    /** Settings that outlive a do-file. If one changes, the next do-file gets a new session. */
    static final String SETTINGS="varabbrev type dp level clevel trace tracedepth tracesep traceindent traceexpand tracenumber tracehilite "+
        "linesize pagesize more rmsg dots use_progress logtype logmsg adopath scheme maxiter emptycells reventries searchdefault iterlog "+
        "matastrict matalnum mataoptimize matafavor matacache matalibs matamofirst matasolvetol reshape_favor "+
        "fvlabel fvwrap fvwrapon showbaselevels showemptycells showomitted cformat pformat sformat lstretch coeftabresults "+
        "collect_label collect_style collect_double table_style etable_style dtable_style tabulate_style "+
        "rng rngstream sortmethod processors niceness maxvar max_memory segmentsize min_memory max_preservemem maxdb adosize dtascomplevel "+
        "graphics copycolor dockable locale_functions locale_ui frame docx_paramode docx_maxtable pdf_maxtable lapack_mkl_cnr "+
        "python_exec python_userpath sysdir_site sysdir_plus sysdir_personal sysdir_oldplace";
    /** Stop a session that has had nothing to do for so many seconds: Stata waits for a person, or did not start. */
    static final int PATIENCE=60;
    static final class Case {
        final int id;final Path file;final String log;
        String rc="",why="",note="";double seconds;
        Case(int id,Path file,String log){this.id=id;this.file=file;this.log=log;}
        boolean done(){return !rc.isEmpty();}
    }
    static final class Session {
        final Process process;final List<Case> cases;final String tag;long busy=System.nanoTime();
        Session(Process p,List<Case> cases,String tag){process=p;this.cases=cases;this.tag=tag;}
        void stop()throws InterruptedException{process.destroyForcibly().waitFor(10,TimeUnit.SECONDS);}
    }
    static final Set<Process> live=ConcurrentHashMap.newKeySet();
    static Path out,work;
    static String stata;
    static int limit=120,started,failed;

    static String quote(Path p){return "`\""+p.toString().replace('\\','/')+"\"'";}
    static List<String> write(String claim,String name,String text){
        return List.of("\t\tfile open rundo using `\""+claim+"/"+name+"\"', write text replace","\t\tfile write rundo \""+text+"\" _n","\t\tfile close rundo");
    }
    static String script(List<Case> cases,String tag,Path claims){
        // Stata lists its Mata libraries late, so list them before the settings are noted.
        List<String> s=new ArrayList<>(List.of("set more off","clear all","quietly mata: mata mlib index"));
        for(Case c:cases){
            s.add("local do"+c.id+" "+quote(c.file));s.add("local in"+c.id+" "+quote(c.file.getParent()));s.add("local log"+c.id+" "+quote(out.resolve(c.log)));
        }
        String claim=claims.toString().replace('\\','/')+"/`i'";
        s.addAll(List.of(
            // Each kind of random numbers has a state of its own. Version 13 and older use kiss32.
            "local kind `c(rng)'",
            "foreach g in mt64 kiss32 mt64s {",
            "\tset rng `g'",
            "\tlocal rng_`g' `c(rngstate)'",
            "}",
            "set rng `kind'",
            "local sort `c(sortrngstate)'",
            "local settings "+SETTINGS,
            "foreach x of local settings {",
            "\tlocal was_`x' `\"`c(`x')'\"'",
            "}",
            "local globals : all globals",
            "local n 0",
            "foreach x of local globals {",
            "\tlocal n=`n'+1",
            "\tlocal value`n' : copy global `x'",
            "}",
            "foreach i in "+cases.stream().map(c->""+c.id).collect(Collectors.joining(" "))+" {",
            // Creating a folder either works or fails, so two sessions never take the same do-file.
            "\tcapture mkdir `\""+claim+"\"'",
            "\tif _rc continue",
            "\tquietly {"));
        s.addAll(write(claim,"session",tag));
        s.addAll(List.of(
            "\t\tcapture log close _all",
            "\t\tcapture cmdlog close",
            "\t\tcapture file close _all",
            "\t\tcapture profiler off",
            "\t\tcapture profiler clear",
            "\t\tcapture snapshot erase _all",
            "\t\tcd `\"`in`i''\"'",
            "\t\tclear all",
            // The folder of a do-file can have Mata libraries of its own.
            "\t\tmata: mata mlib index",
            // macro drop _all would also drop the local macros of this loop.
            "\t\tlocal now : all globals",
            "\t\tlocal now : list now - globals",
            "\t\tforeach x of local now {",
            // Stata keeps some values of its own under names that a do-file cannot use.
            "\t\t\tcapture global `x'",
            "\t\t}",
            "\t\tlocal n 0",
            "\t\tforeach x of local globals {",
            "\t\t\tlocal n=`n'+1",
            "\t\t\tcapture global `x' : copy local value`n'",
            "\t\t}",
            "\t\tforeach g in mt64 kiss32 mt64s {",
            "\t\t\tset rng `g'",
            "\t\t\tset rngstate `rng_`g''",
            "\t\t}",
            // Clear all keeps the place in every mt64s stream. Clear them for the first seed, then go back to the first place.
            "\t\tclear rngstream",
            "\t\tset rngstate `rng_mt64s'",
            "\t\tset rng `kind'",
            "\t\tset sortrngstate `sort'"));
        s.addAll(write(claim,"begin",""));
        s.addAll(List.of(
            "\t\tlog using `\"`log`i''\"', replace text name(rundo)",
            "\t}",
            "\tcapture noisily do `\"`do`i''\"'",
            "\tlocal rc=_rc",
            "\tquietly {",
            "\t\tcapture log close rundo",
            "\t\tcapture file close rundo"));
        s.addAll(write(claim,"done","`rc'"));
        s.addAll(List.of(
            "\t}",
            "\tforeach x of local settings {",
            "\t\tif `\"`c(`x')'\"'!=`\"`was_`x''\"' exit, clear STATA",
            "\t}",
            "}",
            "exit, clear STATA"));
        return String.join("\n",s)+"\n";
    }
    static Session start(List<Case> cases,Path claims)throws IOException{
        String tag="s"+(++started);
        Path home=Files.createDirectories(work.resolve(tag)),temp=Files.createDirectories(home.resolve("temp"));
        Files.writeString(home.resolve("run.do"),script(cases,tag,claims),StandardCharsets.UTF_8);
        boolean windows=System.getProperty("os.name").startsWith("Windows");
        ProcessBuilder b=windows?new ProcessBuilder(stata,"/e","/q","do","run.do"):new ProcessBuilder(stata,"-b","-q","do","run.do");
        b.directory(home.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        for(String name:List.of("STATATMP","TMP","TEMP","TMPDIR"))b.environment().put(name,temp.toString());
        Process p=b.start();live.add(p);
        return new Session(p,cases,tag);
    }
    static String text(Path p){
        // A log can hold bytes that are not UTF-8.
        try{return new String(Files.readAllBytes(p),StandardCharsets.ISO_8859_1);}catch(IOException e){return "";}
    }
    static boolean owns(Session s,Path claim){return text(claim.resolve("session")).strip().equals(s.tag);}
    /** The return code, or nothing while Stata has not written all of it. The end of the line is the sign. */
    static String code(Path claim){
        String s=text(claim.resolve("done"));return s.endsWith("\n")?s.strip():"";
    }
    static void finish(Case c,Path claim,String rc){
        c.rc=rc;c.why="";
        try{c.seconds=(Files.getLastModifiedTime(claim.resolve("done")).toMillis()-Files.getLastModifiedTime(claim.resolve("begin")).toMillis())/1000.0;}catch(IOException e){c.seconds=0;}
        String log=text(out.resolve(c.log));
        if(!log.substring(Math.max(0,log.length()-200)).contains("end of do-file"))c.note="the do-file closed this log, so its end is missing";
    }
    /** Run the do-files, at most so many sessions at once. Alone means one session for each do-file. */
    static void run(List<Case> cases,List<Case> all,int sessions,boolean alone,String round)throws Exception{
        Path claims=Files.createDirectories(work.resolve(round));
        Map<Integer,Long> since=new HashMap<>();Set<Integer> lost=new HashSet<>();
        Deque<Case> next=new ArrayDeque<>(cases);List<Session> open=new ArrayList<>();int bad=0;
        try{
            while(true){
                for(Case c:cases)if(!c.done()&&!lost.contains(c.id)){
                    Path claim=claims.resolve(""+c.id);String rc=code(claim);
                    if(!rc.isEmpty())finish(c,claim,rc);
                    else if(Files.isDirectory(claim))since.putIfAbsent(c.id,System.nanoTime());
                }
                for(Iterator<Session> it=open.iterator();it.hasNext();){
                    Session s=it.next();boolean ended=!s.process.isAlive();String why="it ended Stata";long now=System.nanoTime();
                    if(!ended){
                        Case busy=null;
                        for(Case c:s.cases)if(!c.done()&&!lost.contains(c.id)&&since.containsKey(c.id)&&owns(s,claims.resolve(""+c.id)))busy=c;
                        if(busy!=null){
                            s.busy=now;
                            if(now-since.get(busy.id)>limit*1_000_000_000L){s.stop();ended=true;why="it passed the limit of "+limit+" seconds";}
                        }else if(now-s.busy>PATIENCE*1_000_000_000L){s.stop();ended=true;}
                    }
                    if(!ended)continue;
                    it.remove();live.remove(s.process);
                    // Look again at everything: the session can take or finish a do-file between two looks.
                    boolean worked=false,free=false;
                    for(Case c:s.cases){
                        Path claim=claims.resolve(""+c.id);
                        if(owns(s,claim)){worked=true;if(!c.done()&&code(claim).isEmpty()&&lost.add(c.id))c.why=why;}
                        else if(!Files.exists(claim)&&!lost.contains(c.id))free=true;
                    }
                    if(worked||!free)continue;
                    // Stata did not start. Try a few times, but not for ever.
                    bad++;failed++;
                    if(alone&&lost.add(s.cases.get(0).id))s.cases.get(0).why="Stata did not start";
                    if(bad<Math.min(3,cases.size()))continue;
                    if(all.stream().noneMatch(Case::done)&&open.stream().noneMatch(o->o.cases.stream().anyMatch(c->owns(o,claims.resolve(""+c.id)))))
                        throw new IOException("Stata ended before it ran a do-file. Its log:\n"+text(work.resolve(s.tag).resolve("run.log")));
                    for(Case c:cases)if(!c.done()&&!Files.exists(claims.resolve(""+c.id))&&lost.add(c.id))c.why="Stata did not start";
                }
                List<Case> left=cases.stream().filter(c->!c.done()&&!lost.contains(c.id)).collect(Collectors.toList());
                if(left.isEmpty()&&open.isEmpty())return;
                List<Case> free=left.stream().filter(c->!Files.exists(claims.resolve(""+c.id))).collect(Collectors.toList());
                if(alone)while(open.size()<sessions&&!next.isEmpty()){Case c=next.remove();if(!lost.contains(c.id))open.add(start(List.of(c),claims));}
                else while(open.size()<Math.min(sessions,free.size()))open.add(start(free,claims));
                if(open.isEmpty()&&free.isEmpty())for(Case c:left)if(code(claims.resolve(""+c.id)).isEmpty()&&lost.add(c.id))c.why="it ended Stata";
                Thread.sleep(50);
            }
        }finally{for(Session s:open)s.process.destroyForcibly();}
    }
    static List<Path> found(List<String> names)throws IOException{
        Set<Path> all=new LinkedHashSet<>();
        for(String name:names){
            Path p=Path.of(name).toAbsolutePath().normalize();
            if(Files.isDirectory(p))try(Stream<Path> s=Files.list(p)){
                s.filter(q->q.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".do")&&Files.isRegularFile(q)).sorted().forEach(all::add);
            }else if(Files.isRegularFile(p)){
                // Stata would add .do and run another file.
                if(!p.getFileName().toString().contains("."))throw new IOException("Give this file a suffix such as .do: "+p);
                all.add(p);
            }else throw new IOException("Not found: "+p);
        }
        for(Path p:all)plain(p);
        return new ArrayList<>(all);
    }
    static void plain(Path p)throws IOException{
        if(p.toString().matches("(?s).*[`$\"].*"))throw new IOException("Stata cannot use a path with ` $ or \": "+p);
    }
    /** Stata's own Java sits inside the Stata folder, so look there first. */
    static String program()throws IOException{
        boolean windows=System.getProperty("os.name").startsWith("Windows");
        for(Path p=Path.of(System.getProperty("java.home"));p!=null;p=p.getParent())
            for(String flavor:List.of("MP","SE","BE","IC","")){
                Path q=p.resolve(windows?"Stata"+flavor+"-64.exe":"stata"+(flavor.isEmpty()||flavor.equals("IC")||flavor.equals("BE")?"":"-"+flavor.toLowerCase(Locale.ROOT)));
                if(Files.isRegularFile(q))return q.toString();
            }
        throw new IOException("Run this with Stata's Java or give the program with --stata=PATH.");
    }
    static String cell(Object x){return "\""+x.toString().replace("\"","\"\"")+"\"";}
    static int work(String[] args)throws Exception{
        int sessions=4;boolean alone=false;List<String> names=new ArrayList<>();
        for(String a:args){
            if(a.startsWith("--out="))out=Path.of(a.substring(6)).toAbsolutePath().normalize();
            else if(a.startsWith("--sessions="))sessions=Math.max(1,Integer.parseInt(a.substring(11)));
            else if(a.startsWith("--limit="))limit=Math.max(1,Integer.parseInt(a.substring(8)));
            else if(a.startsWith("--stata="))stata=a.substring(8);
            else if(a.equals("--alone"))alone=true;
            else if(a.startsWith("--"))throw new IOException("Unknown option "+a);
            else names.add(a);
        }
        List<Path> files=found(names);
        if(out==null||files.isEmpty())throw new IOException("Give --out=NEWFOLDER and at least one do-file or folder.");
        plain(out);
        if(Files.exists(out))throw new IOException("Choose a new folder for --out. This one exists: "+out);
        if(stata==null)stata=program();
        Files.createDirectories(out);work=Files.createDirectory(out.resolve("work"));
        List<Case> cases=new ArrayList<>();Set<String> logs=new HashSet<>();
        for(Path p:files){
            String base=p.getFileName().toString().replaceFirst("\\.[^.]*$",""),log=base+".log";
            for(int n=2;!logs.add(log.toLowerCase(Locale.ROOT));n++)log=base+"-"+n+".log";
            cases.add(new Case(cases.size()+1,p,log));
        }
        // Stata must not go on alone when this program is stopped.
        Runtime.getRuntime().addShutdownHook(new Thread(()->live.forEach(Process::destroyForcibly)));
        long start=System.nanoTime();
        run(cases,cases,sessions,alone,"first");
        List<Case> again=alone?List.of():cases.stream().filter(c->!c.done()).collect(Collectors.toList());
        for(Case c:again)c.note="run again in a session of its own, because "+c.why;
        if(!again.isEmpty())run(again,cases,sessions,true,"again");
        int errors=0,lost=0;StringBuilder csv=new StringBuilder("file,return_code,seconds,log,note\n");
        for(Case c:cases){
            if(!c.done()){lost++;c.note="NOT FINISHED: "+c.why;}else if(!c.rc.equals("0"))errors++;
            System.out.printf(Locale.ROOT,"%6s  %7.2f s  %s%s%n",c.done()?c.rc:"none",c.seconds,c.file.getFileName(),c.note.isEmpty()?"":"  ("+c.note+")");
            csv.append(cell(c.file)).append(',').append(c.rc).append(',').append(String.format(Locale.ROOT,"%.2f",c.seconds)).append(',').append(cell(c.log)).append(',').append(cell(c.note)).append('\n');
        }
        Files.writeString(out.resolve("results.csv"),csv);
        // The logs of the sessions tell why Stata did not start. Otherwise nobody needs them.
        if(failed==0)try(Stream<Path> s=Files.walk(work)){for(Path p:s.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))try{Files.deleteIfExists(p);}catch(IOException ignored){}}
        System.out.printf(Locale.ROOT,"%d do-files, %d with an error, %d not finished, %d Stata sessions, %.1f s. Logs in %s%n",
            cases.size(),errors,lost,started,(System.nanoTime()-start)*1e-9,out);
        return lost>0?2:errors>0?1:0;
    }
    public static void main(String[] args)throws Exception{
        int code;
        try{code=work(args);}catch(IOException|IllegalArgumentException e){System.err.println(e.getMessage());code=3;}
        System.exit(code);
    }
}
