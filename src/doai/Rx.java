package doai;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** The calls of String that take a pattern, with each pattern read only once. The live check runs them thousands of times after every key. */
final class Rx {
    private static final Map<String,Pattern> KEPT=new ConcurrentHashMap<>();
    /** Only for patterns that stand in the source. */
    private static Pattern of(String regex){Pattern p=KEPT.get(regex);if(p==null)KEPT.put(regex,p=Pattern.compile(regex));return p;}
    static boolean matches(String s,String regex){return of(regex).matcher(s).matches();}
    static String[] split(String s,String regex){return of(regex).split(s);}
    static String[] split(String s,String regex,int limit){return of(regex).split(s,limit);}
    static String replaceAll(String s,String regex,String by){return of(regex).matcher(s).replaceAll(by);}
    static String replaceFirst(String s,String regex,String by){return of(regex).matcher(s).replaceFirst(by);}
    /**
     * A name with stars, such as inc_*_20?, as a pattern. Each piece is taken where it stands first, and only the last one has to reach the end.
     * With a plain .* for every star, Java tries every way to spread them, and a name with forty stars takes hours.
     */
    static String glob(String w,String any){
        StringBuilder b=new StringBuilder();int n=w.length(),i=0;boolean open=false;
        while(i<n){
            int j=i;while(j<n&&w.charAt(j)!='*'&&w.charAt(j)!='~')j++;
            if(j>i){
                String piece=w.substring(i,j).replace("?",any);
                if(!open)b.append(piece);else if(j<n)b.append("(?>").append(any).append("*?").append(piece).append(')');else b.append(any).append('*').append(piece);
            }
            if(j==n)return b.toString();
            open=true;i=j+1;
        }
        return open?b.append(any).append('*').toString():b.toString();
    }
    private Rx(){}
}