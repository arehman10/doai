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
    static final Pattern IF=rx("\\s+if\\s++");
    private static final Pattern RECODE=rx("^replace\\s+("+V+")\\s*=\\s*([.][a-z]?)\\s+if\\s+(.+)$");
    private static final Pattern EACH=rx("^for\\s+(?:var\\w*|any)\\s+(.+?)\\s*:\\s*(replace\\s+.+)$");
    private static final Pattern DISCOVER=rx(",\\s*any\\s*\\(\\s*("+V+")\\s*<\\s*0\\s*\\)\\s*$");
    private static final Pattern CLEAN=rx("^("+V+")\\s*<\\s*0\\s*((?:&\\s*"+V+"\\s*[!~]=\\s*-\\d{1,9}\\s*){0,12})$");
    private static final Pattern PROTECT=rx("&\\s*("+V+")\\s*[!~]=\\s*(-\\d{1,9})");
    private static final Pattern SPECIAL=rx("^("+V+")\\s*==\\s*(-\\d{1,9})\\s*$");
    private static final Set<String> BREAKS=Set.of("use","clear","restore","preserve","import","frame","append","merge","program","end","load","do","run","include");
    private final Checks checks;
    private final Document doc;
    private final Map<String,Key> suffix=new HashMap<>();
    private final Map<String,Wipe> wipes=new HashMap<>();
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
        final Set<String> exclusions;
        final int line;
        Wipe(Set<String> x,int n){exclusions=x;line=n;}
    }
    LocalFlow(Checks check,Document d){checks=check;doc=d;}
    static String literal(Document doc,int pos){
        if(pos<0||pos>=doc.text.length()||doc.text.charAt(pos)!='"')return "";
        int stop=doc.lineEnd(doc.line(pos)),end=doc.text.indexOf('"',pos+1);
        return end<0||end>stop||end-pos>3500?"":doc.text.substring(pos+1,end);
    }
    void clear(){suffix.clear();wipes.clear();stale.clear();dynamic=null;selected=false;}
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
        if(!m.matches())return;
        String from=m.group(1),to=m.group(2);
        Key k=suffix.remove(from);
        if(k!=null&&k.base.equals(to)&&k.match>=0)
            checks.warn(k.match,k.end,"KEYORDER","The comparison uses the key before its suffix is added",
                "Line "+k.line+" appends “"+k.tail+"” to "+k.base+" in "+k.composite+". This test compares "+k.base+
                " with “"+k.example+"” before the rename on line "+doc.line(pos)+". Check the constructed key and spelling.","");
        suffix.values().removeIf(x->x.base.equals(from)||x.base.equals(to)||x.composite.equals(to));
        wipes.remove(from);wipes.remove(to);if(dynamic!=null)stale.add(to);
    }
    private void recode(int pos,String s,boolean selection,Project.Reader reader){
        String list="";int offset=0;
        if(s.regionMatches(true,0,"for ",0,4)){
            Matcher each=EACH.matcher(s);if(!each.matches())return;
            list=each.group(1).strip();offset=each.start(2);s=each.group(2);
        }
        Matcher replace=RECODE.matcher(s);if(!replace.matches())return;
        String var=replace.group(1),value=replace.group(2),cond=replace.group(3);
        Matcher clean=CLEAN.matcher(cond);
        boolean computed=list.equals("`r(varlist)'");
        if(computed&&!selection)return;
        if(!list.isEmpty()&&!computed&&!list.matches("[\\w\\s]++"))return;
        String[] names=list.isEmpty()?new String[]{var}:list.split("\\s+");
        if(value.equals(".")&&clean.matches()&&clean.group(1).equals(var)){
            Set<String> keep=new HashSet<>();Matcher exc=PROTECT.matcher(clean.group(2));
            while(exc.find()){if(!exc.group(1).equals(var))return;keep.add(exc.group(2));}
            Wipe wipe=new Wipe(keep,doc.line(pos));
            if(computed){
                dynamic=wipe;stale.clear();wipes.clear();
                if(reader!=null)reader.cleanup(pos,keep);
            }
            else if(wipes.size()<2000)for(String name:names)wipes.put(name,wipe);
            return;
        }
        Matcher special=SPECIAL.matcher(cond);
        if(computed||!special.matches()||!special.group(1).equals(var)||value.equals("."))return;
        String code=special.group(2);
        if(reader!=null)reader.special(pos,names,code,value);
        for(String target:names){
            Wipe prior=wipes.getOrDefault(target,stale.contains(target)?null:dynamic);
            if(prior==null||prior.exclusions.contains(code))continue;
            int start=pos+offset+replace.start(3)+special.start(2);
            checks.warn(start,start+code.length(),"CODEORDER","An earlier cleanup can erase this response code",
                "Line "+prior.line+" converts negative values to missing"+(prior==dynamic?" for a computed variable list":" for "+target)+
                ". If it covers "+target+", "+code+" is gone before conversion to "+value+". Map special codes first or explicitly exempt them.","");
            break;
        }
    }
    void visit(int pos,String s,String cmd,Project.Reader reader){
        if(BREAKS.contains(cmd)){clear();return;}
        boolean selection=selected;selected=false;
        if(s.length()>6000)return;
        boolean writing=cmd.equals("generate")||cmd.equals("replace");
        if(s.indexOf('(')>=0&&s.indexOf(',')>=0&&DISCOVER.matcher(s).find())selected=true;
        if(s.indexOf('<')>=0||s.indexOf("==")>=0){
            if(cmd.equals("for")||cmd.equals("replace")&&s.indexOf('.')>=0)recode(pos,s,selection,reader);
        }
        if(writing&&!suffix.isEmpty()&&s.indexOf('~')>=0&&s.contains("=="))compare(s,pos);
        if(writing&&(!suffix.isEmpty()||!wipes.isEmpty()||dynamic!=null)){
            Matcher m=SET.matcher(s);
            if(m.matches()){
                String target=m.group(2);
                if(!suffix.isEmpty())suffix.values().removeIf(k->k.composite.equals(target)||k.base.equals(target));
                if(!m.group(3).stripLeading().startsWith(".")){
                    wipes.remove(target);
                    if(dynamic!=null)stale.add(target);
                }
            }
        }
        if(writing&&s.indexOf('~')>=0&&s.indexOf('+')>=0)register(s,pos);
        if((cmd.equals("rename")||cmd.equals("ren"))&&(!suffix.isEmpty()||!wipes.isEmpty()||dynamic!=null))renamed(s,pos);
    }
}
