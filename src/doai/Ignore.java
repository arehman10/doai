package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Findings the author has looked at and accepted, written beside the code:
 *     keep if income > 5000        // doai: ignore MISS (checked in clean.do)
 * On a line of its own the comment covers the next statement, and
 * "doai: ignore-file CODE" covers the whole file. Without a code it covers every rule.
 */
final class Ignore {
    private static final Pattern MARK=Pattern.compile("(?i)(//|\\*)[^\\r\\n]*?\\bdoai:[ \\t]*ignore(-file)?\\b[ \\t:]*([^\\r\\n]*)");
    private static final Pattern CODE=Pattern.compile("\\G[\\s,]*([A-Za-z][A-Za-z0-9]*)");
    private static final Set<String> EVERY=Set.of();
    private final Map<Integer,Set<String>> lines=new HashMap<>();
    private final List<Finding> unknown=new ArrayList<>();
    private Set<String> file;
    private final Set<String> option;
    private Ignore(Set<String> option){this.option=option;}

    static Ignore read(Document doc,Set<String> option){
        Ignore out=new Ignore(option);
        if(mentions(doc.text)){
            Matcher m=MARK.matcher(doc.text);
            while(m.find())out.add(doc,m);
        }
        return out;
    }
    /** Most files have no such comment. Avoid the pattern search for them. */
    private static boolean mentions(String text){
        for(int i=text.indexOf(':');i>=0;i=text.indexOf(':',i+1))if(i>3&&text.regionMatches(true,i-4,"doai",0,4))return true;
        return false;
    }
    private void add(Document doc,Matcher m){
        int line=doc.line(m.start());
        Set<String> codes=new HashSet<>();
        Matcher word=CODE.matcher(m.group(3));
        while(word.find()){
            String token=word.group(1),code=token.toUpperCase(Locale.ROOT);
            if(Rules.ALL.containsKey(code)){codes.add(code);continue;}
            // After the codes, or in place of them, comes a reason in ordinary words.
            if(codes.isEmpty()&&token.length()>1&&token.equals(code)){
                int a=m.start(3)+word.start(1);
                unknown.add(new Finding(line,a,a+token.length(),Finding.Level.NOTE,"IGNORE","No rule is called "+token,
                    "This comment has no effect. Use a code from help doai##rules, such as MISS or UNKNOWN.",""));
                return;
            }
            break;
        }
        if(codes.isEmpty())codes=EVERY;
        if(m.group(2)!=null){file=merge(file,codes);return;}
        int last=doc.count();
        if(doc.text.substring(doc.lineStart(line),m.start()).isBlank()){
            line++;
            while(line<=last&&comment(doc.row(line)))line++;
        }
        for(;line<=last;line++){
            lines.put(line,merge(lines.get(line),codes));
            if(!doc.row(line).contains("///"))break;
        }
    }
    private static boolean comment(String row){
        String s=row.strip();return s.isEmpty()||s.startsWith("*")||s.startsWith("//");
    }
    private static Set<String> merge(Set<String> a,Set<String> b){
        if(a==null)return b;
        if(a.isEmpty()||b.isEmpty())return EVERY;
        Set<String> c=new HashSet<>(a);c.addAll(b);return c;
    }
    private static boolean in(Set<String> codes,String code){return codes!=null&&(codes.isEmpty()||codes.contains(code));}
    boolean covers(int line,String code){
        if(code.equals("IGNORE"))return option.contains(code);
        return option.contains(code)||in(file,code)||!lines.isEmpty()&&in(lines.get(line),code);
    }
    /** Keep the order. Return how many findings were left out. */
    int apply(List<Finding> rows){
        int before=rows.size();
        if(!option.isEmpty()||file!=null||!lines.isEmpty())rows.removeIf(f->covers(f.line,f.code));
        int removed=before-rows.size();
        if(!unknown.isEmpty()&&!option.contains("IGNORE")){rows.addAll(unknown);rows.sort(Finding.ORDER);}
        return removed;
    }
}
