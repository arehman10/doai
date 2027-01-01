package doai;

import java.util.*;

/**
 * Stata allows letters such as é in a variable name, and the patterns of this package read plain
 * letters. So such a name gets a stand-in of the same length before the statements are judged,
 * and the findings get the name back. Strings and comments keep their letters, and every
 * position stays the same.
 */
final class Accents {
    private static final String LETTERS="zqxwjkv";
    private static final Set<String> WORDS=Set.of("if","in","by","of","using","with","_n","_all");
    final Document doc;
    private final Map<String,String> names;
    private Accents(Document doc,Map<String,String> names){this.doc=doc;this.names=names;}

    static boolean wide(char c){
        if(c<128)return false;
        int t=Character.getType(c);return Character.isLetter(c)||t==Character.NON_SPACING_MARK||t==Character.COMBINING_SPACING_MARK;
    }
    private static boolean part(char c){return Character.isLetterOrDigit(c)||c=='_'||wide(c);}
    /** Null when no name in the statements has such a letter. */
    static Accents of(Document d,List<Checks.Item> items,Library db){
        boolean any=false;
        for(int i=0;i<d.text.length()&&!any;i++)any=wide(d.text.charAt(i));
        if(!any)return null;
        // Mostly such letters stand in comments and in quoted text, and then no name has one.
        List<Checks.Item> with=new ArrayList<>();for(Checks.Item item:items)if(!item.foreign&&item.key.chars().anyMatch(c->wide((char)c)))with.add(item);
        Set<String> found=new LinkedHashSet<>(),taken=new HashSet<>(),commands=new HashSet<>();
        for(Checks.Item item:with)words(item.key,(from,to,wide)->{
            // A program can have such a name as well. It is looked up in other files, so it stays.
            if(wide)(from==item.syntax().skip?commands:found).add(item.key.substring(from,to));
        });
        found.removeAll(commands);if(found.isEmpty())return null;
        for(Checks.Item item:items)if(!item.foreign)words(item.key,(from,to,wide)->{if(!wide)taken.add(item.key.substring(from,to));});
        Map<String,String> to=new HashMap<>(),back=new HashMap<>();
        for(String w:found){
            int n=0;for(int i=0;i<w.length();i++)if(wide(w.charAt(i)))n++;
            int ways=(int)Math.pow(LETTERS.length(),Math.min(n,5));
            for(int k=0;k<ways;k++){
                String s=stand(w,k);
                if(back.containsKey(s)||taken.contains(s)||WORDS.contains(s)||db.all.contains(s))continue;
                to.put(w,s);back.put(s,w);break;
            }
        }
        char[] text=d.text.toCharArray();
        for(Checks.Item item:with)words(item.key,(from,until,wide)->{
            String s=wide?to.get(item.key.substring(from,until)):null;
            if(s!=null)for(int i=from;i<until;i++)if(wide(item.key.charAt(i)))text[item.pos+i]=s.charAt(i-from);
        });
        return new Accents(new Document(d.id,d.name,new String(text),d.frame,d.editor,d.start,d.end,d.byteCaret,d.bytes,d.editable,d.simple),back);
    }
    private static String stand(String w,int k){
        StringBuilder out=new StringBuilder(w);
        for(int i=0;i<w.length();i++)if(wide(w.charAt(i))){out.setCharAt(i,LETTERS.charAt(k%LETTERS.length()));k/=LETTERS.length();}
        return out.toString();
    }
    private interface Word {void at(int from,int to,boolean wide);}
    private static void words(String s,Word out){
        for(int i=0;i<s.length();){
            if(!part(s.charAt(i))){i++;continue;}
            int from=i;boolean wide=false;
            while(i<s.length()&&part(s.charAt(i)))wide|=wide(s.charAt(i++));
            out.at(from,i,wide);
        }
    }
    Finding back(Finding f){return new Finding(f.line,f.start,f.end,f.level,f.code,back(f.title),back(f.detail),back(f.fix));}
    private String back(String s){
        StringBuilder out=new StringBuilder();int[] done={0};
        words(s,(from,to,wide)->{
            String real=names.get(s.substring(from,to));if(real==null)return;
            out.append(s,done[0],from).append(real);done[0]=to;
        });
        return done[0]==0?s:out.append(s.substring(done[0])).toString();
    }
}
