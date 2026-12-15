package doai;

import java.util.concurrent.*;

/** Bound each client call separately. No editor or provider I/O runs on the Swing event thread. */
final class Background {
    static final ExecutorService IO=Executors.newCachedThreadPool(task->{
        Thread t=new Thread(task,"DoAI background");t.setDaemon(true);return t;
    });
    static boolean nativePlatform(){
        return System.getProperty("os.name").startsWith("Windows")&&Runtime.version().feature()>=21&&"64".equals(System.getProperty("sun.arch.data.model"));
    }
}
