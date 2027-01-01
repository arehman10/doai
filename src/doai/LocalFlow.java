package doai;

import java.util.*;
import java.util.regex.*;

/** Small in-editor checks for the order of transformations within one data context. */
final class LocalFlow {
    static final String V="[\\p{L}_][\\p{L}\\p{N}_]{0,127}+";
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    private static final Pattern CONCAT=rx("^(?:g\\w*|replace)\\s+(?:str\\w+\\s+)?("+V+")\\s*=\\s*("+V+")\\s*\\+\\s*~\\s*$");
    private static final Pattern STRING_TEST=Pattern.compile("(?<![\\w.$`])("+V+")\\s*+==\\s*+(~)");
    static final Pattern RENAME=rx("^ren(?:a(?:m(?:e)?)?)?\\s+("+V+")\\s+("+V+")\\s*$");
    static final Pattern SET=rx("^(?:g(?:e(?:n(?:e(?:r(?:a(?:t(?:e)?)?)?)?)?)?)?|replace|egen)\\s+(?:(byte|float|double|long|int|str\\d+|strL)\\s+)?("+V+")\\s*=(?!=)\\s*(.+)$");
    static final Pattern IF=rx("(?<!\\s)\\s++if\\s++");
    private static final Pattern RECODE=rx("^replace\\s++("+V+")\\s*+=\\s*+([.][a-z]?|[+-]?\\d{1,9}(?:\\.\\d{1,9})?)\\s++if\\s++(.+)$");
    private static final Pattern EACH=rx("^for\\s++(?:var\\w*|any)\\s++([^:]++):\\s*+(replace\\s.+)$");
    private static final Pattern DISCOVER=rx(",\\s*any\\s*\\(\\s*("+V+")\\s*<\\s*0\\s*\\)\\s*$");
    private static final Pattern CLEAN=rx("^("+V+")\\s*<\\s*0\\s*((?:&\\s*"+V+"\\s*[!~]=\\s*-\\d{1,9}\\s*){0,12})$");
    private static final Pattern PROTECT=rx("&\\s*("+V+")\\s*[!~]=\\s*(-\\d{1,9})");
    private static final Pattern INTEGER=Pattern.compile("-?\\d{1,9}");
    private static final Set<String> READ_ONLY=Set.of("sort","gsort","order","label","format","count","list","summarize","display","assert","tabulate","describe","save","codebook");
    private static final Set<String> BREAKS=Set.of("use","sysuse","webuse","clear","restore","preserve","import","frame","frames","append","merge","program","end","load","do","run","include","infile","infix","insheet","reshape","collapse","contract");
    private final Checks checks;
    private final OpeningBalance balances=new OpeningBalance();
    private final Document doc;
    private final Map<String,Key> suffix=new HashMap<>();
    private final NavigableMap<String,List<Wipe>> wipes=new TreeMap<>();
    private final Set<String> stale=new HashSet<>();
    private boolean selected;
    private Wipe dynamic;
    private static final class Key {
        final String base,composite,tail;
        final int line;
        int match=-1,end;
        String example="";
        Key(String base,String result,String tail,int line){this.base=base;composite=result;this.tail=tail;this.line=line;}
    }
    private static final class Wipe {
        final Expression condition;
        final String field,missing;
        final int line;
        Wipe(Expression test,String name,String value,int n){condition=test;field=name;missing=value;line=n;}
        boolean covers(double code){return Boolean.TRUE.equals(condition.at(field,(char)0,code));}
    }
    LocalFlow(Checks check,Document d){checks=check;doc=d;}
    static String literal(Document doc,int pos){
        if(pos<0||pos>=doc.text.length()||doc.text.charAt(pos)!='"')return "";
        int stop=doc.lineEnd(doc.line(pos)),end=doc.text.indexOf('"',pos+1);
        return end<0||end>stop||end-pos>3500?"":doc.text.substring(pos+1,end);
    }
    void clear(){suffix.clear();wipes.clear();stale.clear();dynamic=null;selected=false;balances.clear();}
    void openingAdvice(Checks.Item item,List<Finding> out,int first){balances.visit(checks,item,out,first);}
    int lostOpening(int at,String name){
        return at>=0&&at<checks.items().size()?balances.prior(checks.items().get(at).line,name):0;
    }
    private void register(String s,int pos){
        Matcher m=CONCAT.matcher(s);
        if(!m.matches()||m.group(1).equals(m.group(2)))return;
        String tail=literal(doc,pos+s.indexOf('~'));
        if(tail.isEmpty()||tail.indexOf('$')>=0||tail.indexOf('`')>=0||suffix.size()>=24)return;
        suffix.put(m.group(1),new Key(m.group(2),m.group(1),tail,doc.line(pos)));
    }
    private void compare(String s,int pos){
        Matcher m=STRING_TEST.matcher(s);
        while(m.find())for(Key k:suffix.values())if(k.match<0&&k.base.equals(m.group(1))){
            String a=literal(doc,pos+m.start(2));
            if(a.length()>k.tail.length()&&a.endsWith(k.tail)){
                k.match=pos+m.start(1);k.end=k.match+k.base.length();k.example=a;
            }
        }
    }
    private void renamed(String s,int pos){
        Matcher m=RENAME.matcher(s);
        if(!m.matches()){clear();return;}
        String from=m.group(1),to=m.group(2);
        Key k=suffix.remove(from);
        if(k!=null&&k.base.equals(to)&&k.match>=0)
            checks.warn(k.match,k.end,"KEYORDER","The comparison uses the key before its suffix is added",
                "Line "+k.line+" appends “"+k.tail+"” to "+k.base+" in "+k.composite+". This test compares "+k.base+
                " with “"+k.example+"” before the rename on line "+doc.line(pos)+". Check the constructed key and spelling.","");
        suffix.values().removeIf(x->x.base.equals(from)||x.base.equals(to)||x.composite.equals(to));
        wipes.remove(from);wipes.remove(to);if(dynamic!=null)stale.add(to);
    }
    private static Expression code(Expression test,String target){
        if(test.kind!=Expression.Kind.COMPARE||!test.text.equals("=="))return null;
        Expression x=test.parts.get(0),n=test.parts.get(1);
        if(n.kind==Expression.Kind.NAME){Expression swap=n;n=x;x=swap;}
        return x.kind==Expression.Kind.NAME&&x.text.equals(target)&&n.kind==Expression.Kind.NUMBER
            &&INTEGER.matcher(n.text).matches()?n:null;
    }
    /** Changing another code to missing cannot put an erased finite code back. */
    private void remember(String target,Wipe wipe){
        if(wipes.size()>=2000&&!wipes.containsKey(target))return;
        List<Wipe> history=wipes.computeIfAbsent(target,k->new ArrayList<>(2));
        if(history.size()==8)history.remove(0);
        history.add(wipe);
    }
    private Wipe wipe(String target,double code){
        List<Wipe> history=wipes.get(target);
        if(history!=null)for(Wipe prior:history)if(prior.covers(code))return prior;
        return dynamic!=null&&!stale.contains(target)&&dynamic.covers(code)?dynamic:null;
    }
    /** A replace may abbreviate a column. Forget possible matches after an untracked write. */
    private void forget(String target,boolean replace){
        if(wipes.remove(target)==null&&replace&&!wipes.isEmpty()){
            for(Iterator<String> it=wipes.tailMap(target,true).keySet().iterator();it.hasNext();){
                if(!it.next().startsWith(target))break;
                it.remove();
            }
        }
        if(dynamic!=null)stale.add(target);
    }
    /** Compare the later literal with the earlier predicate. Unknown subgroup coverage cannot prove erasure. */
    private boolean recode(int pos,String s,boolean selection,Project.Reader reader){
        String list="";int offset=0;
        if(s.regionMatches(true,0,"for ",0,4)){
            Matcher each=EACH.matcher(s);if(!each.matches())return false;
            list=each.group(1).strip();offset=each.start(2);s=each.group(2);
        }
        Matcher replace=RECODE.matcher(s);if(!replace.matches())return false;
        String var=replace.group(1),value=replace.group(2),cond=replace.group(3);
        if(cond.length()>512)return false;
        boolean computed=list.equals("`r(varlist)'");
        if(computed&&!selection)return false;
        if(!list.isEmpty()&&!computed&&!Rx.matches(list,"[\\w\\s]++"))return false;
        Expression test=Expression.all(cond);
        if(test==null)return false;
        String[] names=list.isEmpty()?new String[]{var}:Rx.split(list,"\\s+");
        Expression special=code(test,var);
        boolean missing=value.startsWith(".");
        if(missing&&computed){
            if(Checks.captured(checks.items().get(checks.at()).syntax().head))return false;
            Wipe wipe=new Wipe(test,var,value,doc.line(pos));
            Matcher clean=CLEAN.matcher(cond);
            if(!clean.matches()||!clean.group(1).equals(var))return false;
            Set<String> keep=new HashSet<>();Matcher exc=PROTECT.matcher(clean.group(2));
            while(exc.find()){if(!exc.group(1).equals(var))return false;keep.add(exc.group(2));}
            dynamic=wipe;stale.clear();wipes.clear();
            if(reader!=null&&value.equals("."))reader.cleanup(pos,keep);
            return true;
        }
        if(computed)return false;
        boolean erased=special!=null&&!value.equals(".")&&mapping(pos,reader,offset,replace,special,names,value,missing);
        if(!missing)return erased;
        if(Checks.captured(checks.items().get(checks.at()).syntax().head))return false;
        Wipe wipe=new Wipe(test,var,value,doc.line(pos));
        for(String name:names)remember(name,wipe);
        return true;
    }
    private boolean mapping(int pos,Project.Reader reader,int offset,Matcher replace,Expression special,String[] names,String value,boolean missing){
        String code=special.text;
        if(reader!=null&&missing&&code.startsWith("-"))reader.special(pos,names,code,value);
        for(String target:names){
            Wipe prior=wipe(target,special.value());
            if(prior==null)continue;
            int start=pos+offset+replace.start(3)+special.from;
            String scope=prior==dynamic?"If the computed list includes "+target+", line ":"Line ";
            checks.warn(start,start+special.to-special.from,"CODEORDER","An earlier cleanup can erase "+code+" before this test",
                scope+prior.line+" changes "+code+" in "+target+" to missing ("+prior.missing+"). The later test cannot then map it to "+value+
                ". Check what the code means. If this mapping is intended, exempt "+code+" from the cleanup and verify the counts. "+
                "Only map it first if the cleanup leaves "+value+" intact.","");
            return prior!=dynamic;
        }
        return false;
    }
    void visit(int pos,String s,String cmd,Project.Reader reader){
        if(BREAKS.contains(cmd)){clear();return;}
        boolean selection=selected;selected=false;
        if(s.length()>6000){clear();return;}
        boolean writing=cmd.equals("generate")||cmd.equals("replace");
        if((!wipes.isEmpty()||dynamic!=null)&&!writing&&!cmd.equals("for")&&!cmd.equals("rename")
            &&!READ_ONLY.contains(cmd)){
            wipes.clear();stale.clear();dynamic=null;
        }
        if(s.indexOf('<')>=0&&s.indexOf('(')>=0&&s.indexOf(',')>=0&&DISCOVER.matcher(s).find())selected=true;
        boolean kept=false;
        if(cmd.equals("for")||cmd.equals("replace")&&(s.indexOf('.')>=0||s.contains("==")&&(dynamic!=null||!wipes.isEmpty())))
            kept=recode(pos,s,selection,reader);
        if(writing&&!suffix.isEmpty()&&s.indexOf('~')>=0&&s.contains("=="))compare(s,pos);
        if(writing&&(!suffix.isEmpty()||!wipes.isEmpty()||dynamic!=null)){
            Matcher m=SET.matcher(s);
            if(m.matches()){
                String target=m.group(2);
                if(!suffix.isEmpty())suffix.values().removeIf(k->k.composite.equals(target)||k.base.equals(target));
                if(!kept)forget(target,cmd.equals("replace"));
            }else if(!kept){wipes.clear();stale.clear();dynamic=null;}
        }
        if(writing&&s.indexOf('~')>=0&&s.indexOf('+')>=0)register(s,pos);
        if((cmd.equals("rename")||cmd.equals("ren"))&&(!suffix.isEmpty()||!wipes.isEmpty()||dynamic!=null))renamed(s,pos);
    }
}
