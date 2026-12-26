import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import javax.tools.ToolProvider;

/**
 * Check an edit in a few seconds. Run it with Stata's Java from the repository root.
 *
 *   java -XX:TieredStopAtLevel=1 -XX:+UseSerialGC tools/Quick.java [GROUP ...]
 *
 * It keeps the compiled classes in build/quick, compiles only what changed, and runs the test groups at the same time.
 * Name some groups, such as core logic, to run only those. The two settings make a short Java run start faster.
 *
 * It does not compile the Stata bridge and does not build the JAR.
 * Before a commit, run java Build.java test, which does everything from the start.
 */
public final class Quick {
    static final Path SRC=Path.of("src"),TESTS=Path.of("tests"),KEEP=Path.of("build","quick"),CLASSES=KEEP.resolve("classes"),TEST_CLASSES=KEEP.resolve("tests");
    static final List<Path> RESOURCES=List.of(Path.of("files","doai_community.json"),Path.of("files","doai_practice.do"));
    /** The same compiler settings as Build.java, without its warnings. */
    static final List<String> OPTIONS=List.of("--release","11","-encoding","UTF-8","-proc:none","-g:source,lines","-nowarn");

    static List<Path> files(Path dir,String suffix)throws IOException{
        try(Stream<Path> s=Files.walk(dir)){return s.filter(p->p.toString().endsWith(suffix)&&Files.isRegularFile(p)).sorted().collect(Collectors.toList());}
    }
    static void clear(Path dir)throws IOException{
        if(Files.exists(dir))try(Stream<Path> s=Files.walk(dir)){for(Path p:s.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.delete(p);}
        Files.createDirectories(dir);
    }
    static void compile(List<Path> sources,Path out,Path classpath)throws IOException{
        var compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null)throw new IOException("Use the JDK supplied with Stata.");
        var args=new ArrayList<>(OPTIONS);args.addAll(List.of("-classpath",classpath.toString(),"-d",out.toString()));
        for(Path p:sources)args.add(p.toString());
        if(compiler.run(null,null,null,args.toArray(new String[0]))!=0)throw new IOException("Compilation failed.");
    }
    static String hash(byte[] data)throws Exception{return new java.math.BigInteger(1,MessageDigest.getInstance("SHA-256").digest(data)).toString(16);}
    /** One line for the compiler and one for each file, so that the next run sees what changed. */
    static List<String> stamp(List<Path> files)throws Exception{
        List<String> out=new ArrayList<>(List.of(System.getProperty("java.runtime.version")+" "+String.join(" ",OPTIONS)));
        for(Path p:files)out.add(hash(Files.readAllBytes(p))+" "+p.toString().replace('\\','/'));
        return out;
    }
    static List<String> classes(Path dir)throws IOException{
        return files(dir,".class").stream().map(p->dir.relativize(p).toString().replace('\\','/')).collect(Collectors.toList());
    }
    /** What other files can see of these classes: every member that is not private, with the values of constants. */
    static String visible(Path dir,List<String> names)throws Exception{
        List<String> args=new ArrayList<>(List.of("-package","-constants"));for(String s:names)args.add(dir.resolve(s).toString());
        StringWriter text=new StringWriter();
        var javap=java.util.spi.ToolProvider.findFirst("javap").orElseThrow();
        if(javap.run(new PrintWriter(text),new PrintWriter(text),args.toArray(new String[0]))!=0)throw new IOException("javap failed: "+text);
        // javap does not tell whether a nested class is private. The class itself does.
        try(var loader=new URLClassLoader(new URL[]{dir.toUri().toURL(),CLASSES.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
            for(String s:names)text.write(s+" "+Class.forName(s.substring(0,s.length()-6).replace('/','.'),false,loader).getModifiers()+"\n");
        }
        return text.toString();
    }
    /** Compile only the changed files. False when another file could notice the change. Then all of them must be compiled. */
    static boolean part(List<String> before,List<String> now,Path saved)throws Exception{
        if(before.size()!=now.size()||!Files.isDirectory(CLASSES))return false;
        List<Path> changed=new ArrayList<>();Set<String> own=new HashSet<>();
        for(int i=0;i<now.size();i++)if(!now.get(i).equals(before.get(i))){
            String name=now.get(i).substring(now.get(i).indexOf(' ')+1);
            if(!name.startsWith("src/")||!before.get(i).endsWith(" "+name)||changed.size()==5)return false;
            changed.add(Path.of(name));own.add(name.substring(4,name.length()-5));
        }
        Path part=KEEP.resolve("part");clear(part);compile(changed,part,CLASSES);
        List<String> made=classes(part),old=classes(CLASSES).stream().filter(s->own.contains(s.replaceFirst("(\\$.*)?\\.class$",""))).collect(Collectors.toList());
        if(!made.equals(old)||!visible(part,made).equals(visible(CLASSES,made)))return false;
        Files.delete(saved);
        for(String s:made)Files.copy(part.resolve(s),CLASSES.resolve(s),StandardCopyOption.REPLACE_EXISTING);
        return true;
    }
    static List<String> sourceStamp()throws Exception{
        List<Path> inputs=files(SRC,".java");inputs.addAll(RESOURCES);return stamp(inputs);
    }
    /** The stamp is deleted first and written last, so the classes of a stopped run are never trusted. */
    static String sources()throws Exception{
        Path saved=KEEP.resolve("classes.txt");
        for(String done="";;){
            List<String> now=sourceStamp(),before=Files.exists(saved)?Files.readAllLines(saved):List.of();
            if(now.equals(before))return done;
            done="the changed files";
            if(!part(before,now,saved)){
                done="all sources";Files.deleteIfExists(saved);clear(CLASSES);compile(files(SRC,".java"),CLASSES,CLASSES);
                for(Path p:RESOURCES)Files.copy(p,CLASSES.resolve(p.getFileName()));
                // The tests are compiled against these classes. Compiling only a part leaves what they see unchanged.
                Files.writeString(KEEP.resolve("whole.txt"),hash(String.join("\n",now).getBytes(StandardCharsets.UTF_8)));
            }
            // A file can change while the compiler reads it. Then go round again.
            if(sourceStamp().equals(now))Files.write(saved,now);
        }
    }
    static List<String> testStamp()throws Exception{
        List<String> now=stamp(files(TESTS,".java"));now.add(Files.readString(KEEP.resolve("whole.txt")));return now;
    }
    static String tests()throws Exception{
        Path saved=KEEP.resolve("tests.txt");
        for(String done="";;done="tests"){
            List<String> now=testStamp();
            if(Files.exists(saved)&&Files.readAllLines(saved).equals(now))return done;
            Files.deleteIfExists(saved);clear(TEST_CLASSES);compile(files(TESTS,".java"),TEST_CLASSES,CLASSES);
            if(testStamp().equals(now))Files.write(saved,now);
        }
    }
    /** Every group gets its own class loader, so the groups share no static fields. */
    static URLClassLoader loader()throws IOException{
        var loader=new URLClassLoader(new URL[]{CLASSES.toUri().toURL(),TEST_CLASSES.toUri().toURL()},ClassLoader.getPlatformClassLoader());
        loader.setDefaultAssertionStatus(true);return loader;
    }
    static int group(String name)throws Exception{
        try(var loader=loader()){
            Class<?> type=loader.loadClass("doai.Tests");
            type.getMethod("main",String[].class).invoke(null,(Object)new String[]{"only="+name});
            var n=type.getDeclaredField("n");n.setAccessible(true);return n.getInt(null);
        }
    }
    static int run(List<String> wanted)throws Exception{
        long start=System.nanoTime();
        String built=Stream.of(sources(),tests()).filter(s->!s.isEmpty()).collect(Collectors.joining(" and "));
        double compiled=(System.nanoTime()-start)*1e-9;
        Set<String> names=new LinkedHashSet<>();
        try(var loader=loader()){
            var list=loader.loadClass("doai.Tests").getDeclaredMethod("names");list.setAccessible(true);
            for(Object x:(Set<?>)list.invoke(null))names.add((String)x);
        }
        if(!names.containsAll(wanted))throw new IOException("Choose from these test groups: "+String.join(" ",names));
        if(!wanted.isEmpty())names.retainAll(wanted);
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(names.size(),Runtime.getRuntime().availableProcessors()));
        Map<String,Future<Integer>> running=new LinkedHashMap<>();
        for(String name:names)running.put(name,pool.submit(()->group(name)));
        int total=0,failed=0;
        for(var e:running.entrySet())try{total+=e.getValue().get();}catch(ExecutionException x){
            Throwable t=x.getCause();if(t instanceof InvocationTargetException)t=t.getCause();
            failed++;System.out.println("FAILED  "+e.getKey());t.printStackTrace(System.out);
        }
        pool.shutdown();
        System.out.printf(Locale.ROOT,"%s    %d assertions in %d of %d groups    %s    tests %.1f s%n",failed==0?"Quick tests passed":"QUICK TESTS FAILED",total,names.size()-failed,names.size(),
            built.isEmpty()?"nothing to compile":String.format(Locale.ROOT,"compiled %s in %.1f s",built,compiled),(System.nanoTime()-start)*1e-9-compiled);
        if(failed==0)System.out.println("The JAR was not built. Run java Build.java test before a commit.");
        return failed==0?0:1;
    }
    public static void main(String[] args)throws Exception{
        if(!Files.isRegularFile(SRC.resolve("doai/Main.java")))throw new IOException("Run this from the DoAI source folder.");
        Files.createDirectories(KEEP);int code;
        // Two runs in one folder take turns, because both use the same classes.
        try(var file=new RandomAccessFile(KEEP.resolve("lock").toFile(),"rw");var lock=file.getChannel().lock()){code=run(List.of(args));}
        System.exit(code);
    }
}
