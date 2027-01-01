package doai;

import java.util.*;
import java.util.regex.*;

/** What each variable was made from, as the do-file writes it. It is asked only in lines with |, where a flag such as
 * pair = ok & ok[_n-1] shows that the do-file has thought about the missing values behind it. */
final class Origins {
    /** A mark for a formula that looks at other rows, such as x[_n-1] or L.x, and one for a list with * or ?. */
    static final String ROWS="_n",LIST="*";
    /** "<x" is x in another row. L.x < 5 says that last year's x is there, and nothing about x of this year. */
    static final String OTHER="<";
    private final TreeMap<String,Set<String>> from=new TreeMap<>();
    private Set<String> model=Set.of();
    /** egen n = count(x): 0. egen n = rownonmiss(a b c): the number of names in the list. */
    private final Map<String,Integer> counts=new HashMap<>();
    /** rowmiss(a b c): nothing is missing only where it is 0. */
    private final Set<String> lacking=new HashSet<>();
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE|Pattern.DOTALL);}
    private static final Pattern MADE=rx("^\\w+\\s+(?:(?:byte|int|long|float|double|str\\w*)\\s+)?([a-z_]\\w*)\\s*(?::\\s*\\w+\\s*)?=(?!=)(.*)$"),
        PREDICT=rx("^\\w+\\s+(?:(?:byte|int|long|float|double)\\s+)?([a-z_]\\w*)\\b(.*)$"),WORD=rx("(?<![\\w.`'$])([a-z_]\\w*)(?!\\w|\\s*\\()"),
        LAGS=rx("(?<![\\w.])[lds][lds\\d]*\\.(?=\\s*[a-z_(])"),LEADS=rx("(?<![\\w.])f\\d*\\.(?=\\s*[a-z_(])"),RESULTS=rx("(?<!\\w)[rec]\\([^()]*\\)"),ROW=Pattern.compile("(?<!\\w)_n(?!\\w)"),LAG=Pattern.compile("\\[\\s*_n\\s*-"),
        CALL=rx("^\\s*(\\w+)\\s*\\("),THERE=rx("(?<!\\w)(?:mi|missing)\\(([^()]*)\\)"),PART=rx("(?<![\\w*?-])([a-z_][\\w*?]*)(?:-([a-z_]\\w*))?"),
        INTO=rx("(?<!\\w)(?:g(?:en(?:erate)?)?|into)\\(([^()]*)\\)"),RESIDUAL=rx("(?<!\\w)res(?:id(?:uals)?)?\\(\\s*([a-z_]\\w*)\\s*\\)"),ENDING=rx("(?<!\\w)s(?:uffix)?\\(\\s*(\\w+)\\s*\\)"),
        DOTTED=rx("(?<!\\w)[a-z]\\w*\\.");
    private static final Set<String> ONE=Set.of("cut","std"),LISTS=Set.of("rownonmiss","rowmiss","rowtotal","anycount","anymatch","anyvalue","group","tag");
    private static final Set<String> SKIP=Set.of("if","in","_N","_pi","_merge");

    static boolean looksBack(String t){return ROW.matcher(t).find()||LAGS.matcher(t).find();}
    /** The names in a formula. */
    static void names(String t,Set<String> out){
        t=RESULTS.matcher(t.replaceAll("\"[^\"]*\""," ")).replaceAll(" ");
        if(LAG.matcher(t).find())out.add(ROWS);if(ROW.matcher(t).find())out.add(ROWS+":");Matcher l=LAGS.matcher(t);if(l.find()){out.add(ROWS);out.add(ROWS+":");t=l.replaceAll(r->Character.toLowerCase(r.group().charAt(0))=='l'?"\1":"\2");}t=LEADS.matcher(t).replaceAll("\1");
        for(Matcher m=WORD.matcher(t);m.find();){
            String x=m.group(1);if(SKIP.contains(x)||x.equals(ROWS))continue;int k=m.start()-1,j=m.end();while(k>=0&&t.charAt(k)==' ')k--;while(j<t.length()&&t.charAt(j)==' ')j++;
            char c=k<0?' ':t.charAt(k);boolean far=c=='\1'||j<t.length()&&t.charAt(j)=='[';if(!far)out.add(x);if(far||c=='\2')out.add(OTHER+x);
        }
    }
    /** The names in a list such as q1-q6 or earn20*. */
    private void list(String t,Set<String> out,Collection<String> known){
        for(Matcher m=PART.matcher(t);m.find();){
            String a=m.group(1),b=m.group(2);
            if(a.indexOf('*')>=0||a.indexOf('?')>=0){
                out.add(LIST);Pattern p=Pattern.compile(a.replace("*","\\w*").replace("?","\\w"));for(String x:known)if(p.matcher(x).matches())out.add(x);for(String x:from.keySet())if(p.matcher(x).matches())out.add(x);
            }else if(b!=null){
                out.add(a);out.add(b);String s=stub(a);if(s.equals(stub(b))&&a.length()-s.length()<7&&b.length()-s.length()<7&&a.length()>s.length()&&b.length()>s.length()){
                    int i=Integer.parseInt(a.substring(s.length())),k=Integer.parseInt(b.substring(s.length()));if(k-i<200)for(;i<=k;i++)out.add(s+i);
                }else out.add(LIST);
            }else out.add(a);
        }
    }
    private static String stub(String x){int n=x.length();while(n>0&&x.charAt(n-1)>='0'&&x.charAt(n-1)<='9')n--;return n==0?x:x.substring(0,n);}
    private static String front(String t){int k=t.indexOf(',');return k<0?t:t.substring(0,k);}
    /** The by-list of the line, or the panel variable where it says D.x. */
    private String group="";
    void groupsOf(String x,Set<String> out){for(String y:from.getOrDefault(x,Set.of()))if(y.startsWith(ROWS+":"))out.add(y);}
    /** One of these looks at other rows. */
    boolean ofRows(Set<String> all){for(String x:all){Set<String> of=from.get(x);if(of!=null)for(String y:of)if(y.startsWith(ROWS+":"))return true;}return false;}
    /** The first row that a condition leaves out is the first row of the group in which this variable looks back, as far as the do-file says. */
    boolean sameRows(String x,Set<String> of){
        Set<String> own=from.get(x);if(own==null)return true;boolean any=false,none=true;
        for(String y:own)if(y.startsWith(ROWS+":")){none=false;if(y.equals(ROWS+":?")||of.contains(y)||of.contains(ROWS+":"))return true;}
        for(String y:of)if(y.startsWith(ROWS+":")){any=true;if(y.equals(ROWS+":?"))return true;}return none||!any;
    }
    private void put(String name,Set<String> of,boolean add){of.remove(name);of.remove(OTHER+name);if(of.remove(ROWS+":"))of.add(ROWS+":"+(group.isEmpty()?"?":group));if(!add){counts.remove(name);lacking.remove(name);}if(from.size()>5000)return;if(add&&from.containsKey(name)){of.addAll(from.get(name));}from.put(name,of);}

    void line(String cmd,String code,boolean fits,Collection<String> known,String by,String unit){
        Set<String> of=new LinkedHashSet<>();Matcher m;group=LAGS.matcher(code).find()?unit:by;
        switch(cmd){
            case "generate":case "replace":
                m=MADE.matcher(code);if(!m.matches())return;
                // replace age = age_n if missing(age): that age is there says nothing about age_n.
                if(cmd.equals("replace")&&Pattern.compile("(?i)\\bif\\b.*(?:\\b(?:mi|missing)\\(\\s*"+m.group(1)+"\\s*\\)|\\b"+m.group(1)+"\\s*(?:==|>=)\\s*\\.(?!\\d))",Pattern.DOTALL).matcher(m.group(2)).find())return;
                names(m.group(2),of);if(m.group(2).contains("e(sample)"))of.addAll(model);put(m.group(1),of,cmd.equals("replace"));return;
            case "clonevar":case "xtile":m=MADE.matcher(code);if(m.matches()){names(front(m.group(2)),of);put(m.group(1),of,false);}return;
            case "egen":{
                m=MADE.matcher(code);if(!m.matches())return;String t=m.group(2);Matcher f=CALL.matcher(t);if(!f.find())return;String fn=f.group(1).toLowerCase(Locale.ROOT);
                int k=f.end(),deep=1;while(k<t.length()&&deep>0){char c=t.charAt(k++);if(c=='(')deep++;else if(c==')')deep--;}
                String arg=t.substring(f.end(),Math.max(f.end(),k-1)),rest=front(t.substring(k));
                boolean there=THERE.matcher(arg).find()||arg.matches("(?s).*<\\s*\\.(?!\\d).*"),count=false;int many=0;
                if(LISTS.contains(fn)||fn.startsWith("row")){
                    list(arg,of,known);boolean listed=of.remove(LIST);
                    // A sum of flags counts them. A mean, a highest value or a sum of amounts is there as soon as one of its variables is.
                    if(fn.equals("rowtotal"))count=!of.isEmpty()&&from.keySet().containsAll(of);else count=!fn.startsWith("any")&&LISTS.contains(fn)&&!fn.equals("group")&&!fn.equals("tag");
                    if(!count&&!fn.equals("group"))of.clear();many=of.size();if(listed)of.add(LIST);
                }
                else if(fn.equals("count")){names(arg,of);count=true;}
                else if(ONE.contains(fn))names(arg,of);
                else if((fn.equals("total")||fn.equals("sum"))&&(there||arg.matches("(?s).*[<=~].*")&&arg.indexOf('>')<0||from.containsKey(arg.strip()))){names(arg,of);count=true;}
                else for(Matcher h=THERE.matcher(arg);h.find();)names(h.group(1),of);
                // The table records the versions of these inputs. A later count of zero
                // says nothing about a new column with an old name.
                if(fn.equals("rowmiss")&&rest.isBlank()&&!of.contains(LIST)&&!of.contains("_all"))of.clear();
                names(rest,of);put(m.group(1),of,false);if(count){counts.put(m.group(1),many);if(fn.equals("rowmiss"))lacking.add(m.group(1));}return;
            }
            case "predict":m=PREDICT.matcher(code);if(m.matches()){names(front(m.group(2)),of);of.addAll(model);put(m.group(1),of,false);}return;
            case "recode":case "destring":case "encode":case "tostring":case "decode":{
                m=INTO.matcher(code);if(!m.find())return;String l=front(code).replaceFirst("^\\w+\\s+","");int k=l.indexOf('(');String[] a=(k<0?l:l.substring(0,k)).strip().split("\\s+"),b=m.group(1).strip().split("\\s+");
                if(a.length==b.length)for(int i=0;i<a.length;i++)put(b[i],new LinkedHashSet<>(List.of(a[i])),false);return;
            }
            case "winsor2":case "winsor":{m=ENDING.matcher(code);String s=m.find()?m.group(1):"_w";for(String x:front(code).replaceFirst("^\\w+\\s+","").strip().split("\\s+"))put(x+s,new LinkedHashSet<>(List.of(x)),false);return;}
            case "rename":{
                // rename old new, or rename (old1 old2) (new1 new2)
                String t=front(code).replaceFirst("^\\w+\\s+","").strip();int k=t.indexOf(')');if(k<0&&t.indexOf('(')>=0)return;
                String[] a,b;if(k<0){a=t.split("\\s+");if(a.length!=2)return;b=new String[]{a[1]};a=new String[]{a[0]};}else{a=t.substring(0,k).replace('(',' ').strip().split("\\s+");b=t.substring(k+1).replace('(',' ').replace(')',' ').strip().split("\\s+");}
                for(String x:a)if(x.indexOf('*')>=0||x.indexOf('?')>=0)return;
                if(a.length==b.length)for(int i=0;i<a.length;i++){Set<String> s=from.remove(a[i]);if(s!=null)from.put(b[i],s);}return;
            }
            default:if(!fits)return;names(DOTTED.matcher(front(code).replaceFirst("^\\w+\\s+","")).replaceAll(" "),of);model=of;m=RESIDUAL.matcher(code);if(m.find())put(m.group(1),new LinkedHashSet<>(of),false);
        }
    }
    /** The variables of the last model. */
    Set<String> model(){return model;}
    boolean counted(String x){return counts.containsKey(x);}
    /** Does n op k say that all behind the count n are there? 2: yes. 1: at least one is. */
    int all(String n,String op,double k){
        if(lacking.contains(n))return op.equals("==")&&k==0||op.equals("<")&&k<=1||op.equals("<=")&&k<1?2:0;
        double least=op.equals("==")||op.equals(">=")?k:op.equals(">")?Math.floor(k)+1:op.equals("!=")&&k==0?1:0;return least>=Math.max(2,counts.getOrDefault(n,0))?2:least>=1?1:0;
    }
    /** tsfill adds rows in which all of these are empty, so where one of them is there, the others are, too. */
    void tie(Set<String> all){if(all.size()<200)for(String x:all){Set<String> of=new LinkedHashSet<>(all);of.addAll(from.getOrDefault(x,Set.of()));of.remove(x);from.put(x,of);}}
    /** These variables and all that stand behind them. A name with ! in front stands for itself alone. */
    Set<String> behind(Set<String> all,String shape){
        Set<String> out=new LinkedHashSet<>(),of=new LinkedHashSet<>();for(String x:all)if(x.charAt(0)=='!')out.add(x.substring(1));else of.add(x);out.addAll(of);Deque<String> next=new ArrayDeque<>(of);
        while(!next.isEmpty()&&out.size()<300){
            String x=next.poll();boolean far=x.startsWith(OTHER);Set<String> more=from.get(far?x.substring(1):x);
            if(more!=null)for(String y:more){if(far&&(Character.isLetter(y.charAt(0))||y.charAt(0)=='_'&&!y.startsWith(ROWS)))y=OTHER+y;if(out.add(y))next.add(y);}
            // ok is ok2018, ok2019 and so on after reshape long ok.
            if(!x.startsWith(ROWS)&&!x.equals(LIST)&&reshaped(x,shape)){int n=0;for(String y:from.tailMap(x,false).keySet()){if(!y.startsWith(x)||++n>300)break;if(stub(y).equals(x)&&out.add(y))next.add(y);}}
        }
        return out;
    }
    /** A matching number at the end of a name only matters after reshape on that stub. */
    private static boolean reshaped(String x,String shape){
        if(shape==null)return false;
        String base=x.startsWith(OTHER)?x.substring(1):x;
        for(String name:front(shape).strip().split("\\s+"))if(name.equals(base)||name.equals(base+"@"))return true;
        return false;
    }
    /** Is this variable one of these, or is it the long form of one of them, or the other way round? */
    static boolean among(String x,Set<String> of,String shape){
        if(of.contains(x))return true;String s=stub(x);if(!reshaped(s,shape))return false;if(!s.equals(x))return of.contains(s);
        for(String y:of)if(y.length()>x.length()&&y.startsWith(x)&&stub(y).equals(x))return true;return false;
    }
    /** This was made from a list with * or ?. */
    boolean listed(String x){Set<String> s=from.get(x);return s!=null&&s.contains(LIST);}
}
