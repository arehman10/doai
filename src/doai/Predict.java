package doai;

import java.util.*;
import java.util.regex.*;

/** Local, bounded next-command and in-line completion. No I/O except a cached help lookup. */
final class Predict {
    static final String[] COMMON={"summarize ","generate ","replace ","regress ","tabulate ","describe","codebook ",
        "misstable summarize ","bysort ","foreach ","forvalues ","estimates store ","estimates table ","egen ",
        "duplicates report ","confirm variable ","label variable ","label define ","label values ","merge ",
        "collapse ","keep if ","drop if ","preserve","restore","assert ","isid ","list ","count if ","logit ",
        "margins, dydx(*)","predict ","xtset ","xtreg ","rename ","order ","capture ","quietly ","import delimited ","export excel "};
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    static final Pattern REFUSE=rx("(?:^|[\\s:])(?:!|(?:shell|winexec|xshell|erase|rm|rmdir|exit|clear|discard|doai|save|python|mata|java|run|do|include|net|ssc|copy|file|program|ado|export|global)\\b)");
    static final Pattern LOAD=rx("^(?:use|sysuse|webuse|import\\s+(?:excel|delimited)|odbc\\s+load)\\s+");
    static final Pattern EACH=rx("^foreach\\s+(\\w+)\\s+of\\s+var(?:l(?:i(?:s(?:t)?)?)?)?\\b.*\\{$");
    static final Pattern VAR=rx("^(?:g(?:en(?:erate)?)?|egen|replace|tab(?:ulate)?|su(?:m(?:marize)?)?|reg(?:ress)?|isid|label\\s+variable)\\s+(?:(?:str(?:L|\\d+)|double|long|int|byte|float)\\s+)?([A-Za-z_]\\w*)\\b");
    static final Pattern SHORT=rx("^[a-z_]\\w*$"),TAIL=rx("\\s+([a-z_]\\w*)$"),OPT=rx("(?:^|\\s)([a-z_]\\w*)$");
    static final Pattern BOOL=rx("[<>]|[=!~]=|^(?:inlist|inrange|missing)\\s*\\(|^\"");
    static final Pattern NOGEN=rx("\\bnog(?:en(?:erate)?)?\\b");
    private static boolean safePrefix(String prefix){
        return prefix.length()<=240&&!prefix.startsWith("*")&&!prefix.contains("//")&&!prefix.contains("/*")
            &&prefix.chars().filter(c->c=='"').count()%2==0;
    }
    static String safe(Document d,String suffix){
        if(!d.caret()||!Document.plain(suffix))return "";
        String p=d.prefix().stripLeading();
        if(!safePrefix(p)||p.length()>=3&&suffix.regionMatches(true,0,p,0,p.length()))return "";
        String line=p+suffix;
        return REFUSE.matcher(line).find()||line.contains(";")||line.contains("//")||line.contains("/*")?"":suffix;
    }
    static String following(String old){
        if(old.isEmpty())return "";
        if(LOAD.matcher(old).find())return "describe";
        String lc=Library.lower(old);
        if(lc.startsWith("merge ")&&!NOGEN.matcher(old).find()){
            Matcher m=Checks.IND.matcher(old);return "tabulate "+(m.find()?m.group(1):"_merge")+", missing";
        }
        Matcher m=Checks.ASSIGN.matcher(old);
        if(m.matches()&&m.group(3).equals("=")&&!m.group(4).isEmpty()&&
                Set.of("generate","egen","replace").contains(Library.command(m.group(1)))){
            boolean bool=BOOL.matcher(m.group(4)).find()||lc.matches("^\\w+\\s+str.*");
            return bool?"tabulate "+m.group(2)+", missing":"summarize "+m.group(2);
        }
        m=EACH.matcher(old);if(m.matches())return "summarize `"+m.group(1)+"'";
        if(lc.startsWith("reg ")||lc.startsWith("regress "))return "estat vif";
        if(lc.startsWith("logit ")||lc.startsWith("logistic ")||lc.startsWith("probit "))return "margins, dydx(*)";
        if(lc.startsWith("xtset "))return "xtdescribe";
        if(lc.startsWith("keep if ")||lc.startsWith("drop if "))return "count";
        return lc.equals("describe")?"summarize":"";
    }
    static String get(Library db,Document d){
        if(!d.caret()||d.start==0)return "";
        String part=d.prefix().stripLeading();if(!safePrefix(part))return "";
        int row=d.line(d.start),min=Math.max(1,row-150);
        String last="";
        for(int n=row-1;n>=min&&d.lineStart(n)>d.start-32000;n--){
            String t=d.row(n).strip();
            if(!t.isEmpty()&&!t.startsWith("*")&&!t.startsWith("//")){last=t;break;}
        }
        if(last.endsWith("///")||last.startsWith("#delimit ;")||last.contains("/*")||last.length()>4000)return "";
        String guess=following(last);
        if(guess.length()>part.length()&&guess.regionMatches(true,0,part,0,part.length()))return safe(d,guess.substring(part.length()));
        if(part.length()<2)return "";
        int comma=Checks.topComma(part);
        if(comma>=0){
            Matcher opt=OPT.matcher(part.substring(comma+1)),token=Library.TERMS.matcher(part);
            if(!opt.find()||!token.find())return "";
            String prefix=Library.lower(opt.group(1)),cmd=Checks.optionCommand(part,Library.command(token.group(1)));
            String match=null;
            for(var e:db.options(cmd).entrySet()){
                String k=e.getKey();if(k.equals(prefix))return "";
                if(k.startsWith(prefix)&&(match==null||k.length()<match.length()))match=k+(e.getValue().argument?"(":"");
            }
            if(match!=null)return safe(d,match.substring(prefix.length()));
            return "";
        }
        for(String candidate:COMMON)if(candidate.length()>part.length()&&candidate.regionMatches(true,0,part,0,part.length()))
            return safe(d,candidate.substring(part.length()));
        if(part.length()>=3&&SHORT.matcher(part).matches()){
            String key=Library.lower(part),match=null;
            for(String s:db.suggested.tailSet(key)){
                if(!s.startsWith(key))break;
                if(!s.equals(key)&&(match==null||s.length()<match.length()))match=s;
            }
            if(match!=null)return safe(d,db.ado.getOrDefault(match,match).substring(part.length())+" ");
        }
        Matcher tail=TAIL.matcher(part);
        if(tail.find()){
            String prefix=tail.group(1);
            for(int n=row-1;n>=min&&d.lineStart(n)>d.start-32000;n--){
                Matcher v=VAR.matcher(d.row(n).stripLeading());
                if(v.find()&&v.group(1).startsWith(prefix)&&v.group(1).length()>prefix.length())
                    return safe(d,v.group(1).substring(prefix.length()));
            }
        }
        return "";
    }
}
