package doai;

import java.util.*;
import java.util.regex.Pattern;

/** The statements in a program are stored first. Resolve local helpers when the caller runs. */
final class ProgramUse {
    private final Map<String,Set<String>> active=new HashMap<>();
    private final Set<String> defined=new HashSet<>();
    private final Map<Finding,String> pending=new IdentityHashMap<>();
    private final Map<String,Call> unavailable=new LinkedHashMap<>();
    private Set<String> body;
    private static final class Call {
        final String caller;
        final int pos;
        final boolean dropped;
        Call(String name,int at,boolean dropped){caller=name;pos=at;this.dropped=dropped;}
    }
    void define(String name){
        defined.add(name);
        body=new LinkedHashSet<>();
        active.put(name,body);
    }
    void drop(String name){active.remove(name);}
    void clearPrograms(){active.clear();body=null;}
    void stopped(){body=null;}
    void deferred(String name,Finding provisional,boolean reachable){
        pending.put(provisional,name);
        if(reachable&&body!=null)body.add(name);
    }
    /** A cycle cannot require an unbounded walk. Limit work on generated programs as well. */
    private int budget=100000;
    void call(String name,int pos,boolean inside){
        if(inside){
            if(body!=null)body.add(name);
            return;
        }
        Set<String> direct=active.get(name);
        if(direct==null||direct.isEmpty()||budget<=0)return;
        Deque<Set<String>> todo=new ArrayDeque<>();
        Set<String> seen=new HashSet<>();
        todo.add(direct);seen.add(name);
        while(!todo.isEmpty()){
            for(String helper:todo.removeFirst()){
                if(--budget<0)return;
                if(!seen.add(helper))continue;
                Set<String> next=active.get(helper);
                if(next==null)unavailable.putIfAbsent(helper,new Call(name,pos,defined.contains(helper)));
                else if(!next.isEmpty())todo.add(next);
            }
        }
    }
    void finish(Checks checks,List<Finding> out){
        // Keep the original unknown-command diagnosis for names never defined here.
        if(!pending.isEmpty())out.removeIf(f->pending.containsKey(f)&&defined.contains(pending.get(f)));
        for(var entry:unavailable.entrySet()){
            String helper=entry.getKey();Call call=entry.getValue();
            if(!defined.contains(helper))continue;
            String when=call.dropped?" after an earlier request to drop it.":" before this file defines it.";
            checks.warn(call.pos,call.pos+call.caller.length(),"UNKNOWN",helper+" may be unavailable when "+call.caller+" runs",
                "This call can reach "+helper+when+" A program stores its body until called. "+
                "Make sure "+helper+" is available before running "+call.caller+"."+Checks.lookup(helper),"");
        }
    }

    private static final Pattern RETAIN=Pattern.compile("(?i),\\s*pres(?:e(?:r(?:ve?)?)?)?\\s*$");
    static boolean retains(String s){return Guards.option(RETAIN,s).matches();}
    private static final Pattern DISPLAY=Pattern.compile("(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+");
    private static final class Copy {
        int preserved,retained;
        void clear(){preserved=retained=0;}
    }
    private final Copy fileCopy=new Copy(),programCopy=new Copy();
    void preserve(Checks checks,Document doc,int pos,Checks.Parsed p,boolean inside,boolean block){
        if(!inside){body=null;programCopy.clear();}
        Copy copy=inside?programCopy:fileCopy;
        String cmd=p.command;
        if(block||p.flow||p.braces||p.frameAt>=0||!p.head.isEmpty()&&!DISPLAY.matcher(p.head).matches()){
            copy.clear();
        }else if(cmd.equals("preserve")){
            int preserved=copy.preserved,retained=copy.retained;
            if(preserved>0){
                String reason=retained>0?
                    "Line "+retained+" restored the data but kept the preserved copy from line "+preserved+
                    ". To release it, use plain restore on line "+retained+" if you no longer need that copy.":
                    "Line "+preserved+" has a preserve without an intervening restore.";
                checks.warn(pos,pos+8,"PRESERVE",retained>0?"The restored data still have a preserved copy (r(621))":"Data may already be preserved",
                    reason+" A second preserve while the copy is active fails with r(621).","");
            }else if(!Checks.captured(p.head)&&!p.macro)copy.preserved=doc.line(pos);
        }else if(cmd.equals("restore")){
            if(copy.preserved>0&&retains(p.body))copy.retained=doc.line(pos);
            else copy.clear();
        }else if(p.macro&&!cmd.equals("program"))copy.clear();
    }
}
