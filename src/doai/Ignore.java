package doai;

import java.util.*;
import java.util.regex.*;

/**
 * A comment beside a command accepts findings on that command. A comment
 * on its own accepts them on the next command. Only Checks identifies
 * comments and command boundaries, including continuations and #delimit.
 */
final class Ignore {
    private static final Pattern MARK=Pattern.compile("(?i)\\bdoai:[ \\t]*ignore(-file)?\\b[ \\t]*:?[ \\t]*");
    // Read the whole word, including internal hyphens. Only ASCII names can match a rule.
    private static final Pattern CODE=Pattern.compile("\\G[\\s,]*(\\p{L}(?U:[\\w-]*\\w)?)");
    private static final Pattern RULE=Pattern.compile("[A-Za-z][A-Za-z0-9]*");
    private static final Set<String> EVERY=Set.of();
    private final Set<String> option;
    final boolean enabled;
    private Set<String> file,pending;
    private List<Finding> unknown;
    private List<Scope> scopes;
    private int previous=-1,until;
    private Scope current;

    Ignore(Document doc,Set<String> option){
        this.option=option;
        enabled=mentions(doc.text);
    }
    /** Most files have no such comment. Avoid any pattern searches for them. */
    private static boolean mentions(String text){
        for(int i=text.indexOf(':');i>=0;i=text.indexOf(':',i+1))if(i>3&&text.regionMatches(true,i-4,"doai",0,4))return true;
        return false;
    }

    /** Only the scanner calls this, on an actual line comment or star comment.
     * A // after a completed command on this line can refer back to it. */
    void comment(Document doc,int from,int to,boolean after){
        if(!enabled||from>=to)return;
        Matcher m=MARK.matcher(doc.text).region(from,to);
        if(!m.find())return;
        Set<String> codes=new HashSet<>();
        Matcher word=CODE.matcher(doc.text).region(m.end(),to);
        while(word.find()){
            String token=word.group(1),code=RULE.matcher(token).matches()?token.toUpperCase(Locale.ROOT):"";
            if(Rules.ALL.containsKey(code)){codes.add(code);continue;}
            // A reason can follow a known code. An unknown first word cannot authorize every rule.
            if(codes.isEmpty()){
                invalid(doc,word.start(1),word.end(1),"No rule is called "+token);
                return;
            }
            break;
        }
        if(codes.isEmpty()&&!allRules(doc.text,m.end(),to)){
            int a=m.end();
            invalid(doc,a,a+Character.charCount(doc.text.codePointAt(a)),"Check this ignore comment");
            return;
        }
        codes=codes.isEmpty()?EVERY:Set.copyOf(codes);
        if(m.group(1)!=null)file=merge(file,codes);
        else if(after&&previous>=0&&doc.line(until)==doc.line(from))accept(doc,codes);
        else pending=merge(pending,codes);
    }

    private void invalid(Document doc,int a,int b,String title){
        if(unknown==null)unknown=new ArrayList<>();
        unknown.add(new Finding(doc.line(a),a,b,Finding.Level.NOTE,"IGNORE",title,
            "This comment has no effect. Use a rule code from help doai##rules, such as MISS. To ignore ordinary findings, omit the code and put any reason in parentheses.",""));
    }

    /** Require a bare directive or one complete parenthesized reason for broad suppression. */
    private static boolean allRules(String text,int from,int to){
        while(to>from&&Character.isWhitespace(text.charAt(to-1)))to--;
        if(from==to)return true;
        if(text.charAt(from)!='(')return false;
        int depth=1;
        for(int i=from+1;i<to;i++){
            char c=text.charAt(i);
            if(c=='(')depth++;
            else if(c==')'&&--depth==0)return i+1==to;
        }
        return false;
    }

    /** A nonempty command, with its original leading and trailing space.
     * The comment may have arrived before this command was complete. */
    void statement(Document doc,int start,int end){
        if(!enabled)return;
        previous=start;until=end;current=null;
        if(pending!=null){accept(doc,pending);pending=null;}
    }
    private void accept(Document doc,Set<String> codes){
        if(current!=null){current.codes=merge(current.codes,codes);return;}
        if(scopes==null)scopes=new ArrayList<>();
        current=new Scope(doc,previous,until,codes);
        scopes.add(current);
    }
    private static Set<String> merge(Set<String> a,Set<String> b){
        if(a==null)return b;
        if(a.isEmpty()||b.isEmpty())return EVERY;
        Set<String> c=new HashSet<>(a);c.addAll(b);return c;
    }
    private static boolean in(Set<String> codes,String code){return codes!=null&&(codes.isEmpty()||codes.contains(code));}

    /** One interval per accepted command. A folder scan can keep these
     * coordinates after it releases the source document and parse tree. */
    private static final class Scope {
        final int first,last,left,right;
        Set<String> codes;
        Scope(Document doc,int start,int end,Set<String> codes){
            first=doc.line(start);last=doc.line(end);
            left=start-doc.lineStart(first)+1;right=end-doc.lineStart(last)+1;
            this.codes=codes;
        }
        boolean before(int line,int column){return last<line||last==line&&column>0&&right<=column;}
        boolean after(int line,int column){return first>line||first==line&&column>0&&left>column;}
    }

    /** Project findings for which the caller only supplies a line. */
    boolean covers(int line,String code){return covers(line,0,code);}
    /** Lines and columns start at one. Zero means that the column is unknown. */
    boolean covers(int line,int column,String code){
        if(code.equals("IGNORE"))return option.contains(code);
        if(option.contains(code)||in(file,code))return true;
        if(scopes==null)return false;
        int lo=0,hi=scopes.size();
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(scopes.get(mid).before(line,column))lo=mid+1;else hi=mid;
        }
        for(int i=lo;i<scopes.size();i++){
            Scope s=scopes.get(i);
            if(s.after(line,column))break;
            if(in(s.codes,code))return true;
        }
        return false;
    }

    int apply(Document doc,List<Finding> rows){
        int before=rows.size();
        if(!option.isEmpty()||file!=null||scopes!=null)
            rows.removeIf(f->covers(f.line,scopes==null?0:f.start-doc.lineStart(f.line)+1,f.code));
        int removed=before-rows.size();
        if(unknown!=null&&!option.contains("IGNORE")){rows.addAll(unknown);rows.sort(Finding.ORDER);}
        pending=null;current=null;unknown=null;
        return removed;
    }
}
