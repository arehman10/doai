package doai;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static doai.Expression.Kind.*;

/** A saved Boolean can select rows later. The regular expression groups do not travel with it. */
final class SavedMatches {
    private static final Set<String> READ_ONLY=Set.of("sort","gsort","order","count","list","assert","describe",
        "display","summarize","tabulate","codebook","format","label","save","isid","version");
    // A prefix can affect only the contiguous run of names that start with it.
    private final NavigableMap<String,Integer> flags=new TreeMap<>();
    private static final Pattern GROUP=Pattern.compile("\\w++\\s++\\(([^()]++)\\)\\s*+\\(([^()]++)\\)\\s*+");
    private static final Pattern WORD=Pattern.compile("\\S++");
    private static final Pattern COLUMN=Pattern.compile(LocalFlow.V);
    private static final Set<String> RESERVED=Set.of("_all","_n","_N","_b","_coef","_cons","_pi","_rc","_se",
        "_skip","_weight","if","in","using","with","byte","int","long","float","double","strL");
    void clear(){flags.clear();}
    private static boolean literal(String word){
        return word.codePointCount(0,word.length())<=32&&COLUMN.matcher(word).matches()
            &&!RESERVED.contains(word)&&!Rx.matches(word,"str\\d+");
    }
    /** Resolve all sources against the original names. Renaming a pair in place loses swaps. */
    private boolean rename(Checks check,String s){
        Matcher m=LocalFlow.RENAME.matcher(s);
        if(!m.matches()){
            m=GROUP.matcher(s);
            if(!m.matches())return false;
        }
        Matcher from=WORD.matcher(s).region(m.start(1),m.end(1)),to=WORD.matcher(s).region(m.start(2),m.end(2));
        Set<String> sources=new HashSet<>(),targets=new HashSet<>();
        Map<String,Integer> moved=new HashMap<>();
        int work=0;
        while(from.find()){
            if((++work&127)==0)check.checkpoint();
            // At most two UTF-16 units per code point in a 32-character name.
            if(!to.find()||from.end()-from.start()>64||to.end()-to.start()>64)return false;
            String source=from.group(),dest=to.group();
            if(!literal(source)||!literal(dest)||!sources.add(source)||!targets.add(dest))return false;
            Integer line=flags.get(source);
            if(line!=null)moved.put(dest,line);
            // A shortened name might also remove a flag from its old location.
            else if(!check.conditions.made(source)){
                String next=flags.ceilingKey(source);
                if(next!=null&&next.startsWith(source))return false;
            }
        }
        if(sources.isEmpty()||to.find())return false;
        for(String name:targets){
            if((++work&127)==0)check.checkpoint();
            if(flags.containsKey(name)&&!sources.contains(name))return false;
        }
        // Only touch names in this statement, even with many saved flags.
        if(moved.isEmpty())return true;
        for(String name:sources){
            if((++work&127)==0)check.checkpoint();
            flags.remove(name);
        }
        for(var entry:moved.entrySet()){
            if((++work&127)==0)check.checkpoint();
            flags.put(entry.getKey(),entry.getValue());
        }
        return true;
    }
    boolean visit(Checks check,Document doc,Checks.Parsed p,int pos,int depth){
        String cmd=p.command;
        if(depth!=0||p.frameAt>=0||p.macro||p.braces||Checks.captured(p.head)){
            clear();return false;
        }
        if(!cmd.equals("generate")&&!cmd.equals("replace")){
            if(!flags.isEmpty()&&cmd.equals("rename")&&rename(check,p.body))return false;
            if(!flags.isEmpty()&&!READ_ONLY.contains(cmd))clear();
            return false;
        }
        boolean regex=p.body.contains("regex");
        if(flags.isEmpty()&&!regex)return false;
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("=")){clear();return false;}
        Expression value=regex?a.result():null;
        boolean warned=value!=null&&!flags.isEmpty()&&p.body.contains("regexs")
            &&inspect(check,value,a.where(),pos+a.from);
        if(flags.remove(a.target)==null&&cmd.equals("replace")&&!flags.isEmpty()){
            int work=0;
            var names=flags.tailMap(a.target).keySet().iterator();
            while(names.hasNext()&&names.next().startsWith(a.target)){
                if((++work&127)==0)check.checkpoint();
                names.remove();
            }
        }
        if(saved(value))flags.put(a.target,doc.line(pos));
        return warned;
    }
    private static boolean match(Expression x){
        return x!=null&&x.kind==CALL&&(x.text.equals("regexm")||x.text.equals("ustrregexm"))&&x.parts.size()>=2;
    }
    private static boolean saved(Expression x){
        if(x==null)return false;
        if(x.kind==NOT)return match(x.parts.get(0));
        if(x.kind!=COMPARE)return match(x);
        Expression a=x.parts.get(0),b=x.parts.get(1);
        return match(a)&&b.kind==NUMBER||match(b)&&a.kind==NUMBER;
    }
    /** Does this truth value require a successful match from the same engine? */
    private static boolean current(Expression e,String matcher,boolean truth){
        if(match(e))return truth&&e.text.equals(matcher);
        if(e.kind==NOT)return current(e.parts.get(0),matcher,!truth);
        if(e.kind==AND||e.kind==OR){
            boolean all=(e.kind==OR)==truth;
            for(Expression x:e.parts)if(current(x,matcher,truth)!=all)return !all;
            return all;
        }
        if(e.kind!=COMPARE)return false;
        Expression a=e.parts.get(0),b=e.parts.get(1);
        boolean left=b.kind==NUMBER;
        if(!left&&a.kind!=NUMBER)return false;
        // Evaluate the comparison at both Boolean results, in the original order.
        Expression test=Expression.comparing(left?RESULT:a,e.text,left?b:RESULT);
        Boolean yes=test.at(RESULT.text,(char)0,1),no=test.at(RESULT.text,(char)0,0);
        return yes!=null&&no!=null&&!yes.equals(no)&&current(left?a:b,matcher,yes==truth);
    }
    private static final Expression RESULT=Expression.all("matched");
    private boolean inspect(Checks check,Expression value,Expression where,int pos){
        // A row qualifier and the choice inside cond() can each use a saved flag.
        Expression choice=value.kind==CALL&&value.text.equals("cond")&&value.parts.size()>=3
            ?value.parts.get(0):null;
        if(where==null&&choice==null)return false;
        String flag=null;
        Deque<Expression> todo=new ArrayDeque<>();
        if(where!=null)todo.add(where);
        if(choice!=null)todo.add(choice);
        while(!todo.isEmpty()){
            Expression x=todo.removeFirst();
            if(x.kind==NAME&&flags.containsKey(x.text))flag=x.text;
            todo.addAll(x.parts);
        }
        if(flag==null)return false;
        Expression read=null;
        todo.add(value);
        while(!todo.isEmpty()){
            Expression x=todo.removeFirst();
            if(match(x))return false;
            if(x.kind==CALL&&(x.text.equals("regexs")||x.text.equals("ustrregexs"))&&x.parts.size()==1)read=x;
            todo.addAll(x.parts);
        }
        if(read==null)return false;
        String matcher=read.text.equals("regexs")?"regexm":"ustrregexm";
        if(where!=null&&current(where,matcher,true))return false;
        check.warn(pos+read.from,pos+read.to,"REGEXCAP","A saved match flag does not save each row’s capture",
            "The flag now called "+flag+" comes from a match on line "+flags.get(flag)+". "+read.text+"() may reuse another row’s group. "+
            "For a capture per row, require a successful "+matcher+"() on the same row in this assignment’s if qualifier. "+
            "Keep other selection criteria and verify the extracted values after changing row order.","");
        return true;
    }
}
