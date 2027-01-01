package doai;

import java.util.*;

/** Writes a pattern for regexm() in a shorter way. "^([0-9]+)" and "^[0-9]" fit the same texts, because a match may end anywhere. */
final class Fits {
    private Fits(){}
    static String shorter(String p){
        List<String[]> all=parts(p,0);if(all==null)return p;
        if(p.indexOf('|')<0)while(!all.isEmpty()){
            String[] z=all.get(all.size()-1);
            if(z[1].equals("+")){z[1]="";break;}
            if(z[0].equals(".")&&z[1].equals("*")){all.remove(all.size()-1);continue;}
            break;
        }
        StringBuilder b=new StringBuilder();for(String[] z:all)b.append(z[0]).append(z[1]);return b.toString();
    }
    /** The part in the k-th pair of brackets can only be a number. */
    static boolean number(String p,int k,boolean oversized){
        if(parts(p,0)==null)return false;
        for(int i=0;i<p.length();i++){
            char c=p.charAt(i);if(c=='\\'){i++;continue;}if(c=='['){int z=close(p,i);if(z<0)return false;i=z-1;continue;}
            if(c!='(')continue;
            // An optional outer group or a negative lookahead can match
            // while a group of digits inside it has captured nothing.
            int z=shut(p,i);
            if(z<0||z<p.length()&&"*+?{".indexOf(p.charAt(z))>=0||p.startsWith("(?",i))return false;
            if(--k>0)continue;
            String body=p.substring(i+1,z-1);
            return body.matches("(?:-\\?|\\[\\+\\-\\]\\?)?(?:(?:\\[0-9\\]|\\\\d)(?:\\+|\\{[1-9]\\d*(?:,\\d*)?\\})?)+(?:(?:\\[0-9\\]|\\\\d)[*?])?(?:(?:\\\\\\.|\\[\\.\\])\\??(?:\\[0-9\\]|\\\\d)[*+])?")&&(!oversized||boundedDigits(body));
        }
        return false;
    }
    /** Even a very long input can have a short numeric capture. */
    private static boolean boundedDigits(String body){
        List<String[]> atoms=parts(body,0);if(atoms==null)return false;
        int digits=0;
        for(String[] a:atoms){
            if((a[0].equals("[.]")||a[0].equals("\\."))&&a[1].isEmpty())break;
            if(!a[0].equals("[0-9]")&&!a[0].equals("\\d"))continue;
            String q=a[1];
            if(q.equals("+")||q.equals("*"))return false;
            if(q.startsWith("{")){
                String max=q.substring(Math.max(1,q.indexOf(',')+1),q.length()-1);
                if(max.isEmpty()||max.length()>3)return false;
                digits+=Integer.parseInt(max);
            }else digits++;
        }
        return digits<=307;
    }
    /** Each part with what repeats it. Brackets that only mark a part for regexs() are left out. Null: this is not read. */
    private static List<String[]> parts(String p,int depth){
        if(depth>5)return null;List<String[]> out=new ArrayList<>();
        for(int i=0;i<p.length();){
            char c=p.charAt(i);int end;
            if(c=='\\'){if(i+1>=p.length())return null;end=i+2;}
            else if(c=='['){end=close(p,i);if(end<0)return null;}
            else if(c=='('){end=shut(p,i);if(end<0)return null;}
            else if(c==')'||c=='*'||c=='+'||c=='?'||c=='{')return null;
            else end=i+1;
            int more=end;
            if(more<p.length()&&"*+?".indexOf(p.charAt(more))>=0)more++;
            else if(more<p.length()&&p.charAt(more)=='{'){int k=p.indexOf('}',more);if(k<0)return null;more=k+1;}
            // +? takes as little as it can.
            if(more>end&&more<p.length()&&(p.charAt(more)=='?'||p.charAt(more)=='+'))return null;
            String body=p.substring(i,end),times=p.substring(end,more);
            if(c=='('&&times.isEmpty()&&body.indexOf('|')<0&&!body.startsWith("(?")){List<String[]> in=parts(body.substring(1,body.length()-1),depth+1);if(in==null)return null;out.addAll(in);}
            else out.add(new String[]{body,times});
            i=more;
        }
        return out;
    }
    private static int close(String p,int i){
        int k=i+1;if(k<p.length()&&p.charAt(k)=='^')k++;if(k<p.length()&&p.charAt(k)==']')k++;
        for(;k<p.length();k++){if(p.charAt(k)=='['&&k+1<p.length()&&p.charAt(k+1)==':'){int z=p.indexOf(":]",k+2);if(z<0)return -1;k=z+1;}else if(p.charAt(k)=='\\')k++;else if(p.charAt(k)==']')return k+1;}
        return -1;
    }
    private static int shut(String p,int i){
        int open=0;
        for(int k=i;k<p.length();k++){char c=p.charAt(k);if(c=='\\')k++;else if(c=='['){int z=close(p,k);if(z<0)return -1;k=z-1;}else if(c=='(')open++;else if(c==')'&&--open==0)return k+1;}
        return -1;
    }
}
