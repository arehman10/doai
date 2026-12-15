package doai;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.ref.Reference;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thin adapter for documented Windows APIs. Runs only in DoAI's own Java
 * process. Late binding keeps the Stata plug-in and portable editor usable
 * with Java 11, which predates java.lang.foreign. All handles are 64-bit.
 */
final class WinApi {
    private final Class<?> layouts, descriptor, linker, lookup, segment, options;
    private final Object nativeLinker, emptyOptions, i32, i64;
    private final Method getAddress, bufferSegment, find, of, downcall, load;
    private final Object arena;
    private final ConcurrentHashMap<String,Object> dlls = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,MethodHandle> symbols = new ConcurrentHashMap<>();
    private final Path sys;
    private static Class<?> ffm(String cls) throws ClassNotFoundException {
        return Class.forName("java.lang.foreign."+cls);
    }
    WinApi() throws ReflectiveOperationException {
        if (!System.getProperty("os.name","").startsWith("Windows") ||
            !"64".equals(System.getProperty("sun.arch.data.model")) || Runtime.version().feature()<21)
            throw new UnsupportedOperationException("Native editing requires 64-bit Windows and Java 21 or newer.");
        sys=Path.of(System.getenv("SystemRoot"),"System32").toAbsolutePath();
        layouts=ffm("MemoryLayout"); descriptor=ffm("FunctionDescriptor");
        lookup=ffm("SymbolLookup"); linker=ffm("Linker"); segment=ffm("MemorySegment");
        options=ffm("Linker$Option"); emptyOptions=Array.newInstance(options,0);
        arena=ffm("Arena").getMethod("global").invoke(null);
        nativeLinker=linker.getMethod("nativeLinker").invoke(null);
        i32=ffm("ValueLayout").getField("JAVA_INT").get(null);
        i64=ffm("ValueLayout").getField("JAVA_LONG").get(null);
        getAddress=segment.getMethod("address");
        bufferSegment=segment.getMethod("ofBuffer",Buffer.class);
        find=lookup.getMethod("find",String.class);
        load=lookup.getMethod("libraryLookup",Path.class,ffm("Arena"));
        of=descriptor.getMethod("of",layouts,Array.newInstance(layouts,0).getClass());
        downcall=linker.getMethod("downcallHandle",segment,descriptor,emptyOptions.getClass());
    }
    private Object library(String dll) {
        if (!dll.matches("user32|kernel32|crypt32|gdi32")) throw new IllegalArgumentException("Unknown Windows library");
        try { return load.invoke(null,sys.resolve(dll+".dll"),arena); }
        catch (ReflectiveOperationException e) {throw new IllegalStateException(dll,e);}
    }
    // l = 64-bit word (including HWND). i = 32-bit word. First letter is the result.
    private MethodHandle resolve(String dll,String name,String sig) {
        try {
            Object lib=dlls.computeIfAbsent(dll,this::library);
            Object fn=((Optional<?>)find.invoke(lib,name)).orElseThrow(()->new IllegalStateException(name));
            Object args=Array.newInstance(layouts,sig.length()-1);
            for(int n=1;n<sig.length();n++) Array.set(args,n-1,sig.charAt(n)=='l'?i64:i32);
            Object desc=of.invoke(null,sig.charAt(0)=='l'?i64:i32,args);
            return (MethodHandle)downcall.invoke(nativeLinker,fn,desc,emptyOptions);
        } catch(ReflectiveOperationException e){throw new IllegalStateException(name,e);}
    }
    long call(String dll,String name,String sig,Object... params) {
        if (sig.length()!=params.length+1) throw new IllegalArgumentException(name+" signature");
        MethodHandle f=symbols.computeIfAbsent(dll+"."+name+" "+sig,k->resolve(dll,name,sig));
        Object[] args=new Object[params.length];
        for(int k=0;k<params.length;k++){
            Object a=params[k];
            if(a instanceof ByteBuffer) args[k]=Long.valueOf(address((ByteBuffer)a));
            else if(sig.charAt(k+1)=='l') args[k]=Long.valueOf(((Number)a).longValue());
            else args[k]=Integer.valueOf(((Number)a).intValue());
        }
        try { return ((Number)f.invokeWithArguments(args)).longValue(); }
        catch (Throwable t){throw new IllegalStateException(name,t);}
        finally { Reference.reachabilityFence(params); }
    }
    long u(String name,String sig,Object... p){return call("user32",name,sig,p);}
    long k(String name,String sig,Object... p){return call("kernel32",name,sig,p);}
    long address(ByteBuffer b) {
        if(!b.isDirect() || b.position()!=0) throw new IllegalArgumentException("A direct buffer at position zero is required");
        try {return (long)getAddress.invoke(bufferSegment.invoke(null,b));}
        catch (ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    /** Copy only the output allocated by Windows for this app's own DATA_BLOB. */
    byte[] crypt(byte[] data,boolean decrypt) throws java.io.IOException{
        ByteBuffer in=mem(data.length).put(data).rewind(),src=mem(16).putInt(0,data.length).putLong(8,address(in)),dst=mem(16);
        try{
            if(call("crypt32",decrypt?"CryptUnprotectData":"CryptProtectData","illlllil",src,0,0,0,0,1,dst)==0)
                throw new java.io.IOException("Windows could not open the encrypted DoAI log for this account.");
            long ptr=dst.getLong(8);int size=dst.getInt(0);
            if(ptr==0)throw new java.io.IOException("No encrypted record.");
            try{
                if(size<1||size>12_000_000)throw new java.io.IOException("Invalid review size.");
                Object address=segment.getMethod("ofAddress",long.class).invoke(null,ptr);
                Object block=segment.getMethod("reinterpret",long.class).invoke(address,(long)size);
                ByteBuffer output=(ByteBuffer)segment.getMethod("asByteBuffer").invoke(block);
                byte[] result=new byte[size];output.get(result);return result;
            }finally{k("LocalFree","ll",ptr);}
        }catch(ReflectiveOperationException e){throw new java.io.IOException("Windows data protection unavailable.",e);}
        finally{Reference.reachabilityFence(in);}
    }
    static ByteBuffer mem(int n){return ByteBuffer.allocateDirect(n).order(ByteOrder.LITTLE_ENDIAN);}
    static ByteBuffer wide(String text){
        byte[] data=text.getBytes(StandardCharsets.UTF_16LE);
        return mem(data.length+2).put(data).rewind();
    }
}
