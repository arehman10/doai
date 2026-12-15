package doai;

import java.util.*;
import java.util.regex.Pattern;

/** Small, bounded JSON reader for the public command index and line-based model protocols. */
final class Json {
    private final String s;
    private int p,nodes;
    private Json(String s){this.s=Objects.requireNonNull(s);}
    static Object parse(String s){
        if(s.length()>12_000_000)throw new IllegalArgumentException("Excessive JSON size");
        Json j=new Json(s);Object value=j.value(0);j.space();
        if(j.p!=s.length())throw j.bad();
        return value;
    }
    @SuppressWarnings("unchecked")
    static Map<String,Object> map(Object o){
        if(!(o instanceof Map))throw new IllegalArgumentException("Expected a JSON object.");
        return (Map<String,Object>)o;
    }
    static Map<String,Object> object(String s){return map(parse(s));}
    static Map<String,Object> dict(Object...kv){
        Map<String,Object> m=new LinkedHashMap<>();
        for(int i=0;i<kv.length;i+=2)m.put(kv[i].toString(),kv[i+1]);
        return m;
    }
    static List<?> list(Object o){if(o instanceof List)return (List<?>)o;return Collections.emptyList();}
    static String str(Object o){return o instanceof String?(String)o:"";}
    private void space(){while(p<s.length() && " \r\t\n".indexOf(s.charAt(p))>=0)p++;}
    private boolean eat(char c){if(p<s.length()&&s.charAt(p)==c){p++;return true;}return false;}
    private IllegalArgumentException bad(){return new IllegalArgumentException("Invalid JSON at character "+p);}
    private String string(){
        if(!eat('"'))throw bad();
        int start=p;
        StringBuilder out=null;
        while(p<s.length()){
            char c=s.charAt(p++);
            if(c=='"'){
                if(out==null)return s.substring(start,p-1);
                return out.append(s,start,p-1).toString();
            }
            if(c<32) throw bad();
            if(c!='\\') continue;
            if(out==null)out=new StringBuilder();
            out.append(s,start,p-1);
            if(p>=s.length())throw bad();
            char e=s.charAt(p++);
            int i="\"\\/bfnrt".indexOf(e);
            if(i>=0)out.append("\"\\/\b\f\n\r\t".charAt(i));
            else if(e=='u'&&p+4<=s.length()){
                int a=0;
                for(int k=0;k<4;k++){
                    int d=Character.digit(s.charAt(p++),16);if(d<0)throw bad();a=(a<<4)+d;
                }
                out.append((char)a);
            }else throw bad();
            start=p;
        }
        throw bad();
    }
    private static final Pattern NUMBER=Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([Ee][-+]?[0-9]+)?");
    private Object value(int depth){
        if(depth>64 || ++nodes>750000)throw bad();
        space();
        if(eat('{')){
            Map<String,Object> m=new LinkedHashMap<>();space();if(eat('}'))return m;
            do{
                space();String name=string();space();if(!eat(':')||m.containsKey(name))throw bad();
                m.put(name,value(depth+1));space();
            }while(eat(','));
            if(!eat('}'))throw bad();return m;
        }
        if(eat('[')){
            List<Object> a=new ArrayList<>();space();if(eat(']'))return a;
            do{a.add(value(depth+1));space();}while(eat(','));
            if(!eat(']'))throw bad();return a;
        }
        if(p<s.length()&&s.charAt(p)=='"') return string();
        if(s.startsWith("true",p)){p+=4;return Boolean.TRUE;}
        if(s.startsWith("false",p)){p+=5;return Boolean.FALSE;}
        if(s.startsWith("null",p)){p+=4;return null;}
        var match=NUMBER.matcher(s).region(p,s.length());
        if(!match.lookingAt()||match.end()-p>80)throw bad();
        String num=match.group();p=match.end();
        if(num.indexOf('.')<0&&num.indexOf('e')<0&&num.indexOf('E')<0)return Long.valueOf(num);
        double d=Double.parseDouble(num);
        if(!Double.isFinite(d))throw bad();return d;
    }
    static String encode(Object o){StringBuilder b=new StringBuilder();write(o,b);return b.toString();}
    private static void write(Object o,StringBuilder b){
        if(o==null || o instanceof Boolean || o instanceof Number){b.append(o);return;}
        if(o instanceof Map){
            b.append('{');boolean sep=false;
            for(var e:((Map<?,?>)o).entrySet()){
                if(sep)b.append(',');sep=true;write(e.getKey().toString(),b);b.append(':');write(e.getValue(),b);
            }
            b.append('}');return;
        }
        if(o instanceof Iterable){
            b.append('[');boolean sep=false;
            for(Object e:(Iterable<?>)o){if(sep)b.append(',');sep=true;write(e,b);}
            b.append(']');return;
        }
        String t=o.toString();b.append('"');
        for(int i=0;i<t.length();i++){
            char c=t.charAt(i);
            if(c=='"'||c=='\\')b.append('\\').append(c);
            else if(c=='\n')b.append("\\n");
            else if(c=='\r')b.append("\\r");
            else if(c=='\t')b.append("\\t");
            else if(c<32||Character.isSurrogate(c))b.append(String.format("\\u%04x",(int)c));
            else b.append(c);
        }
        b.append('"');
    }
}
