import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.security.MessageDigest;
import java.util.jar.*;
import java.util.zip.*;
import java.util.stream.*;
import javax.tools.ToolProvider;

/** Run with Stata's bin/java Build.java from the repository root. No build dependencies. */
public final class Build {
    static List<Path> sources(Path p,String suffix) throws IOException {
        try(Stream<Path> s=Files.walk(p)){
            return s.filter(Files::isRegularFile).filter(q->q.toString().endsWith(suffix)).sorted().collect(Collectors.toList());
        }
    }
    static void put(ZipOutputStream z,String name,byte[] data) throws IOException {
        ZipEntry e=new ZipEntry(name);
        e.setTimeLocal(java.time.LocalDateTime.of(2026,1,1,0,0));
        z.putNextEntry(e); z.write(data); z.closeEntry();
    }
    static void compile(Path src,Path out,String classpath) throws IOException {
        var compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null)throw new IOException("Use the JDK supplied with Stata.");
        var args=new ArrayList<>(List.of("--release","11","-encoding","UTF-8","-proc:none","-g:source,lines","-Xlint:all","-classpath",classpath,"-d",out.toString()));
        for(Path p:sources(src,".java"))args.add(p.toString());
        if(compiler.run(null,null,null,args.toArray(new String[0]))!=0)throw new IOException("Compilation failed.");
    }
    public static void main(String[] args)throws Exception {
        if(!Files.isRegularFile(Path.of("src/doai/Main.java")))throw new IOException("Run this from the DoAI source folder.");
        Path build=Files.createTempDirectory("doai-build-");
        try {
            compile(Path.of("src"),build,build.toString());
            Path here=Path.of(System.getProperty("java.home"));
            Path sfi=here.resolve("../../../jar/sfi-api.jar").normalize();
            while(here!=null && !Files.isRegularFile(sfi)){
                sfi=here.resolve("utilities/jar/sfi-api.jar");here=here.getParent();
            }
            for(String arg:args)if(arg.startsWith("--sfi="))sfi=Path.of(arg.substring(6));
            if(!Files.isRegularFile(sfi))throw new IOException("Run with Stata's Java or specify --sfi=/path/to/sfi-api.jar.");
            compile(Path.of("bridge"),build,sfi.toString());
            Path jar=build.resolve("doai.jar");
            try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(jar))) {
                zip.setLevel(9);
                put(zip,"META-INF/MANIFEST.MF","Manifest-Version: 1.0\r\nMain-Class: doai.Main\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                for(Path p:sources(build,".class"))put(zip,build.relativize(p).toString().replace('\\','/'),Files.readAllBytes(p));
                for(String res:List.of("doai_community.json","doai_practice.do"))put(zip,res,Files.readAllBytes(Path.of("files",res)));
            }
            StringBuilder sha=new StringBuilder();
            for(byte b:MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)))sha.append(String.format("%02x",b));
            if(Arrays.asList(args).contains("test")) {
                compile(Path.of("tests"),build,build.toString());
                try(var loader=new java.net.URLClassLoader(new java.net.URL[]{build.toUri().toURL(),jar.toUri().toURL()},ClassLoader.getPlatformClassLoader())) {
                    loader.setDefaultAssertionStatus(true);
                    loader.loadClass("doai.Tests").getMethod("main",String[].class).invoke(null,(Object)args);
                }
            }
            publish(jar,Path.of("files/doai.jar"),args);
            System.out.println("DoAI JAR  "+sha+"  "+Files.size(jar)+" bytes");
        }finally{
            try(var s=Files.walk(build)) {
                for(Path p:s.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.deleteIfExists(p);
            }
        }
    }
    static void publish(Path jar,Path target,String[] args)throws IOException {
            if(Arrays.asList(args).contains("verify")) {
                if(!Arrays.equals(Files.readAllBytes(jar),Files.readAllBytes(target)))throw new IOException("Rebuild differs for "+target+". Check JDK versions and sources.");
            }else{
                Path staged=Files.createTempFile(target.getParent(),"doai-",".new");
                try { Files.copy(jar,staged,StandardCopyOption.REPLACE_EXISTING);
                    Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }finally{Files.deleteIfExists(staged);}
            }
    }
}
