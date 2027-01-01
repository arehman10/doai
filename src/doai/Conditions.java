package doai;

import java.util.*;
import java.util.regex.*;

/**
 * Conditions that cannot do what they seem to do: always true, never true, already used by an
 * earlier branch, or cancelled by a later recode. Only the text is compared. Nothing is assumed
 * about the data.
 */
final class Conditions {
    private static Pattern rx(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE);}
    /** Stata wants the bracket right after the name, so rt (sd) is a variable. uniform() is the old name of runiform(). */
    static final Pattern RANDOM=rx("\\b(?:r(?:beta|binomial|cauchy|chi2|exponential|gamma|hypergeometric|igaussian|laplace|logistic|nbinomial|normal|poisson|t|uniform|uniformint|weibull\\w*)\\(|uniform\\(\\s*\\))");
    /** `++i' gives another value each time, and `=exp' or `:fn' can. */
    static final Pattern MOVING=Pattern.compile("`(?:\\+\\+|--|=|:|macval\\()|(?:\\+\\+|--)'");
    private static final Pattern BRANCH=rx("^(else\\s+)?if\\b\\s*");
    private static final Pattern LABEL=rx("^la(?:b(?:e(?:l)?)?)?\\s+([a-z_]\\w*)\\s+(drop|def(?:i(?:n(?:e)?)?)?|val(?:u(?:e(?:s)?)?)?|var(?:i(?:a(?:b(?:l(?:e)?)?)?)?)?|list|copy|save)\\b");
    private static final Pattern LABEL_WORD=rx("da(?:t(?:a)?)?|var(?:i(?:a(?:b(?:l(?:e)?)?)?)?)?|val(?:u(?:e(?:s)?)?)?|de(?:f(?:i(?:n(?:e)?)?)?)?|di(?:r)?|l(?:i(?:s(?:t)?)?)?|drop|save|copy|lang(?:u(?:a(?:g(?:e)?)?)?)?");
    private static final Pattern EGEN=rx("^egen\\s+(?:(?:byte|int|long|float|double|str\\w*)\\s+)?("+Logic.V+")\\s*=\\s*"+Logic.V+"\\s*\\(([^()]*)\\)");
    private static final Set<String> LISTS=Set.of("drop","keep","order");
    private final Checks check;
    private final Document doc;
    /** The conditions of an if ... else if ... chain at each depth, with their lines. */
    private final Map<Integer,Map<String,Integer>> chains=new HashMap<>();
    /** Recodes of one variable to a constant, with nothing in between that reads it. */
    private final Map<String,Recodes> recodes=new HashMap<>();
    /** Those of them whose name holds a macro. Going through all of them for every line would be slow. */
    private final Set<String> named=new HashSet<>();
    private static final class Recode {
        final String value;final int line,at;final List<Part> parts;boolean done;
        Recode(String value,int line,int at,List<Part> parts){this.value=value;this.line=line;this.at=at;this.parts=parts;}
    }
    /** The recodes of one variable, by the tests in their conditions. Of many hundred, only those about the same value matter. */
    private static final class Recodes {
        final Map<String,List<Recode>> by=new HashMap<>();
        private static List<String> keys(Part p){
            if(p.values==null)return List.of(p.name);
            List<String> out=new ArrayList<>(p.values.size());for(String v:p.values)out.add(p.name+"\n"+v);return out;
        }
        void add(Recode r){for(Part p:r.parts)by.computeIfAbsent(keys(p).get(0),k->new ArrayList<>()).add(r);}
        /** So many earlier recodes with the same test are looked at. */
        private static final int BACK=200;
        /** Whatever satisfies the earlier condition satisfies this one. The last one comes first. */
        List<Recode> under(List<Part> parts){
            Set<Recode> out=new TreeSet<>(Comparator.comparingInt((Recode r)->-r.at));
            for(String k:keys(parts.get(0))){
                List<Recode> all=by.getOrDefault(k,List.of());
                for(Recode r:all.subList(Math.max(0,all.size()-BACK),all.size()))
                    if(!r.done&&parts.stream().allMatch(p->r.parts.stream().anyMatch(p::covers)))out.add(r);
            }
            return new ArrayList<>(out);
        }
    }
    /** When each variable last changed. The same test on it finds other observations after that. */
    private final Map<String,Integer> changed=new HashMap<>(),loose=new HashMap<>();
    private boolean moved(Recode old,List<Part> later,String target){
        for(Part p:later){
            for(String w:p.words())if(changed.getOrDefault(w,-1)>old.at)return true;
            for(var e:(macro(p.name)?changed:loose).entrySet()){
                String other=e.getKey();if(e.getValue()<=old.at||other.equals(target)||!macro(other)&&!macro(p.name))continue;
                for(Matcher m=WRITTEN.matcher(p.name);m.find();)if((macro(other)||macro(m.group()))&&may(m.group(),other))return true;
            }
        }
        return false;
    }
    /** A variable name, in full or with macros in it. */
    private static final Pattern WRITTEN=Pattern.compile("(?:[A-Za-z_]|`[^`']*'|\\$\\w+|\\$\\{\\w+\\})(?:\\w++|`[^`']*'|\\$\\w+|\\$\\{\\w+\\})*+"),MACRO=Pattern.compile("`[^`']*'|\\$\\w+|\\$\\{\\w+\\}");
    /** The two can name the same variable: `v'_a and x_a can, `v'_a and `v'_b cannot. */
    static boolean may(String a,String b){
        if(a.equals(b))return true;
        List<String> x=new ArrayList<>(),y=new ArrayList<>();
        for(Matcher m=MACRO.matcher(a);m.find();)x.add(m.group());
        for(Matcher m=MACRO.matcher(b);m.find();)y.add(m.group());
        if(x.equals(y))return false;
        String[] p=MACRO.split(a,-1),q=MACRO.split(b,-1);
        if(x.isEmpty())return a.length()>=q[0].length()+q[q.length-1].length()&&a.startsWith(q[0])&&a.endsWith(q[q.length-1]);
        if(y.isEmpty())return may(b,a);
        String u=p[p.length-1],v=q[q.length-1];
        return (p[0].startsWith(q[0])||q[0].startsWith(p[0]))&&(u.endsWith(v)||v.endsWith(u));
    }
    /** The text before the first macro and after the last one. */
    static String[] ends(String a){String[] p=MACRO.split(a,-1);return new String[]{p[0],p[p.length-1]};}
    /** The same answer as may() for a name without a macro, for callers that compare many names. */
    static boolean fits(String[] ends,String name){return name.length()>=ends[0].length()+ends[1].length()&&name.startsWith(ends[0])&&name.endsWith(ends[1]);}
    /** This file creates the variable. */
    boolean made(String v){return created.contains(v);}
    /** The names in a text, without a pattern: this runs for every statement. */
    static List<String> words(String s){
        List<String> out=new ArrayList<>();
        for(int i=0;i<s.length();){
            if(!letter(s.charAt(i))){i++;continue;}
            int from=i;while(i<s.length()&&letter(s.charAt(i)))i++;
            if(!Character.isDigit(s.charAt(from)))out.add(s.substring(from,i));
        }
        return out;
    }
    private static boolean letter(char c){return Character.isLetterOrDigit(c)||c=='_';}
    /** One condition out of several that must all hold: a variable with the values it may take, or plain text. */
    private static final class Part {
        final String name;final Set<String> values;
        private List<String> words;
        Part(String name,Set<String> values){this.name=name;this.values=values;}
        List<String> words(){if(words==null)words=Conditions.words(name);return words;}
        /** Whatever satisfies the other one satisfies this one too. */
        boolean covers(Part x){return name.equals(x.name)&&(values==null?x.values==null:x.values!=null&&values.containsAll(x.values));}
    }
    Conditions(Checks check,Document doc){this.check=check;this.doc=doc;}
    void clear(){recodes.clear();changed.clear();loose.clear();made="";newest="";created.clear();declared=null;}

    /** The end of a string that starts here, just past its closing quote, or -1. */
    static int close(Document doc,int at){
        String t=doc.text;int stop=doc.lineEnd(doc.line(at));
        if(t.startsWith("`\"",at)){
            int open=0;
            for(int i=at;i+1<stop;i++){
                if(t.startsWith("`\"",i)){open++;i++;}else if(t.startsWith("\"'",i)){i++;if(--open==0)return i+1;}
            }
            return -1;
        }
        if(at>=t.length()||t.charAt(at)!='"')return -1;
        int end=t.indexOf('"',at+1);return end<0||end>=stop?-1:end+1;
    }
    /** What is between the quotes, or null when the string cannot be read. */
    static String literal(Document doc,int at){
        int end=close(doc,at);if(end<0)return null;
        int edge=doc.text.charAt(at)=='`'?2:1;return doc.text.substring(at+edge,end-edge);
    }
    static boolean macro(String s){return s.indexOf('`')>=0||s.indexOf('$')>=0;}
    /** The statement without comments and strings, and where it starts. What a condition says is read from here. */
    private String code="";private int codeAt;
    private void reading(int pos,String s){code=s;codeAt=pos;}
    int end(int pos,Expression e){
        int last=pos+e.to;
        if(last>pos&&last<=doc.text.length()&&(e.kind==Expression.Kind.TEXT||"\"`".indexOf(doc.text.charAt(last-1))>=0)){
            int until=close(doc,last-1);if(until>0)return until;
        }
        return last;
    }
    /** The source without the spaces that do not matter. */
    private String source(int from,int to){
        StringBuilder out=new StringBuilder();
        for(int i=from;i<to;i++){
            char c=doc.text.charAt(i),read=i-codeAt>=0&&i-codeAt<code.length()?code.charAt(i-codeAt):c;
            if(c=='"'||c=='`'&&i+1<to&&doc.text.charAt(i+1)=='"'){
                int until=read=='~'?close(doc,i):-1;
                if(until>0&&until<=to){out.append(doc.text,i,until);i=until-1;continue;}
            }
            // ${x`=`i'+1'} is one character in the code, and so is ${x`=`i'+2'}.
            if(c=='$'&&read=='~'){int until=doc.text.indexOf('}',i)+1;if(until>0){out.append(doc.text,i,until);i=until-1;continue;}}
            // A comment is blank in the code.
            if(!Character.isWhitespace(read))out.append(c);
        }
        return out.toString();
    }
    /** A number, a missing value or a string without macros. Null for anything else. */
    String constant(int pos,Expression e){
        switch(e.kind){
            case NUMBER:try{return "#"+(Double.parseDouble(e.text)+0.0);}catch(NumberFormatException x){return null;}
            case MISSING:return "#"+e.text;
            case TEXT:String t=literal(doc,pos+e.from);return t==null||macro(t)?null:"\""+t;
            default:return null;
        }
    }
    /** What a comparison is about. Null when its value can differ between two readings. */
    private String subject(int pos,Expression e){
        if(e.kind==Expression.Kind.NAME)return e.text;
        if(e.kind!=Expression.Kind.UNKNOWN&&e.kind!=Expression.Kind.TEXT&&e.kind!=Expression.Kind.CALL)return null;
        String t=source(pos+e.from,end(pos,e));
        return RANDOM.matcher(t).find()||MOVING.matcher(t).find()?null:t;
    }
    private static double number(String constant){
        if(constant.charAt(0)!='#')return Double.NaN;
        return constant.equals("#.")?Double.POSITIVE_INFINITY:constant.startsWith("#.")&&constant.length()==3?Double.NaN:Double.parseDouble(constant.substring(1));
    }
    static void flat(Expression e,Expression.Kind kind,List<Expression> out){
        if(e.kind==kind)for(Expression x:e.parts)flat(x,kind,out);else out.add(e);
    }
    /** The tests of one subject that are combined by "and", or by "or". */
    private static final class Tests {
        final Set<String> equal=new LinkedHashSet<>(),differ=new LinkedHashSet<>();
        double below=Double.NaN,above=Double.NaN;boolean belowToo,aboveToo;
        Set<String> list;
        boolean outside(double v){return v>below||v==below&&!belowToo||v<above||v==above&&!aboveToo;}
        /** Literal strings need an exact exclusion. Numeric bounds here are finite or plain missing. */
        boolean excluded(String c){
            if(differ.contains(c))return true;
            // An extended missing value is higher than every upper bound we record.
            if(c.startsWith("#.")&&c.length()==3)return !Double.isNaN(below);
            return outside(number(c));
        }
    }
    /** The variable in "variable == number", or null. */
    private String tested(int pos,Expression e){return e.kind==Expression.Kind.COMPARE&&e.text.equals("==")&&e.parts.get(1).kind==Expression.Kind.NUMBER?subject(pos,e.parts.get(0)):null;}
    /** With drop, the observations that a condition selects are the ones that go. This holds only for the whole condition. */
    private void outcome(int pos,Expression e,boolean drop){
        for(Expression x:e.parts)outcome(pos,x,false);
        if(e.kind!=Expression.Kind.AND&&e.kind!=Expression.Kind.OR)return;
        boolean or=e.kind==Expression.Kind.OR;
        List<Expression> parts=new ArrayList<>();flat(e,e.kind,parts);
        Map<String,Tests> all=new LinkedHashMap<>();
        // region == 1 | 2 is true everywhere, because 2 counts as true.
        if(or)for(int i=1;i<parts.size();i++){
            Expression x=parts.get(i),before=parts.get(i-1);
            if(x.kind!=Expression.Kind.NUMBER||before.kind!=Expression.Kind.COMPARE||!before.text.equals("==")||before.parts.get(1).kind!=Expression.Kind.NUMBER||number("#"+zeroed(x.text))==0)continue;
            String name=subject(pos,before.parts.get(0));if(name==null)continue;
            // Every value that belongs to this list, also those before and after.
            int from=i-1,to=i+1;while(from>0&&name.equals(tested(pos,parts.get(from-1))))from--;
            while(to<parts.size()&&(parts.get(to).kind==Expression.Kind.NUMBER||name.equals(tested(pos,parts.get(to)))))to++;
            List<String> values=new ArrayList<>();for(Expression p:parts.subList(from,to))values.add(p.kind==Expression.Kind.NUMBER?p.text:p.parts.get(1).text);
            report(pos,parts,"ALWAYS","This condition is always true",x.text+" on its own counts as true. Write "+name+" == "+String.join(" | "+name+" == ",values)+", or inlist("+name+", "+String.join(", ",values)+").");return;
        }
        for(Expression x:parts){
            if(!or&&x.kind==Expression.Kind.CALL&&x.text.equals("inrange")&&x.parts.size()==3){
                String name=subject(pos,x.parts.get(0)),low=constant(pos,x.parts.get(1)),high=constant(pos,x.parts.get(2));
                if(name==null||low==null||high==null)continue;
                double a=number(low),z=number(high);if(Double.isNaN(a)||Double.isNaN(z)||Double.isInfinite(a)||Double.isInfinite(z))continue;
                Tests t=all.computeIfAbsent(name,k->new Tests());
                if(Double.isNaN(t.above)||a>t.above){t.above=a;t.aboveToo=true;}
                if(Double.isNaN(t.below)||z<t.below){t.below=z;t.belowToo=true;}
                continue;
            }
            if(!or&&(x.kind==Expression.Kind.CALL&&x.text.equals("inlist")&&x.parts.size()>1||x.kind==Expression.Kind.OR)){
                // (x == 1 | x == 2) is a list as well.
                Part p=part(pos,x);if(p.values==null)continue;
                Tests t=all.computeIfAbsent(p.name,k->new Tests());
                if(t.list==null)t.list=new LinkedHashSet<>(p.values);else t.list.retainAll(p.values);
                continue;
            }
            if(x.kind!=Expression.Kind.COMPARE)continue;
            Expression a=x.parts.get(0),b=x.parts.get(1);String op=x.text,c=constant(pos,b);
            if(c==null){c=constant(pos,a);a=b;op=op.charAt(0)=='<'?'>'+op.substring(1):op.charAt(0)=='>'?'<'+op.substring(1):op;}
            String name=c==null?null:subject(pos,a);if(name==null)continue;
            Tests t=all.computeIfAbsent(name,k->new Tests());double v=number(c);
            if(op.equals("=="))t.equal.add(c);else if(op.equals("!="))t.differ.add(c);
            else if(!Double.isNaN(v)){
                boolean too=op.length()>1;
                // At the same endpoint, OR includes it if either test does, AND only if both do.
                if(op.charAt(0)=='<'){
                    if(Double.isNaN(t.below)||(or?v>t.below:v<t.below)){t.below=v;t.belowToo=too;}
                    else if(v==t.below)t.belowToo=or?t.belowToo||too:t.belowToo&&too;
                }else if(Double.isNaN(t.above)||(or?v<t.above:v>t.above)){t.above=v;t.aboveToo=too;}
                else if(v==t.above)t.aboveToo=or?t.aboveToo||too:t.aboveToo&&too;
            }
        }
        for(var entry:all.entrySet()){
            Tests t=entry.getValue();String name=entry.getKey(),why="";
            Set<String> both=new LinkedHashSet<>(t.equal);both.retainAll(t.differ);
            if(or){
                if(t.differ.size()>1)why="Any value of "+name+" differs from at least one of "+show(t.differ)+". With & instead of |, the tests select every value except "+show(t.differ)+"."+
                    (drop&&parts.size()==t.differ.size()?" The line then keeps "+show(t.differ)+" and drops all others. To drop "+show(t.differ)+", use == with |.":"");
                else if(!both.isEmpty())why=name+" either equals "+show(both)+" or differs from it.";
                else if(t.above<t.below||t.above==t.below&&(t.aboveToo||t.belowToo))why="The ranges for "+name+" cover every value.";
                if(!why.isEmpty()){report(pos,parts,"ALWAYS","This condition is always true",why);return;}
            }else{
                if(t.equal.size()>1)why=name+" cannot equal "+show(t.equal)+" at the same time. To select any of them, use | or inlist().";
                else if(!both.isEmpty())why=name+" cannot equal "+show(both)+" and differ from it at the same time.";
                else if(t.below<t.above||t.below==t.above&&!(t.belowToo&&t.aboveToo))why="No value of "+name+" is in both ranges.";
                else if(t.list!=null&&(t.list.isEmpty()||!t.equal.isEmpty()&&!t.list.containsAll(t.equal)))why="No value of "+name+" is in both lists.";
                else if(t.equal.size()==1&&t.outside(number(t.equal.iterator().next())))why=name+" cannot equal "+show(t.equal)+" and be in the range as well.";
                else if(t.list!=null&&Logic.ARG.matcher(name).matches()&&t.list.stream().allMatch(t::excluded))
                    why="The other tests exclude every listed value of "+name+".";
                if(!why.isEmpty()){report(pos,parts,"NEVER","This condition is never true",why);return;}
            }
        }
    }
    private static String value(String constant){return show(Set.of(constant));}
    private static String zeroed(String number){try{return ""+Double.parseDouble(number);}catch(NumberFormatException e){return "0";}}
    /** The reader accepts a single = as well. That spelling has its own error. */
    private static boolean doubleEqual(String s,Expression e){
        if(!e.text.equals("=="))return false;
        int i=e.parts.get(0).shut,end=e.parts.get(1).open;
        while(i<end&&Character.isWhitespace(s.charAt(i)))i++;
        return i+2<=end&&s.startsWith("==",i);
    }
    private static boolean endpoint(Expression x){
        return x.text.length()<=32&&(x.kind==Expression.Kind.NAME&&Logic.ARG.matcher(x.text).matches()
            ||x.kind==Expression.Kind.NUMBER&&x.text.indexOf('(')<0);
    }
    /** The reader collects comparisons in source order. That order alone
     * does not determine which Boolean result participates in the next test. */
    private void chains(int pos,String s,Expression e){
        for(Expression x:e.parts)chains(pos,s,x);
        if(e.kind!=Expression.Kind.COMPARE)return;
        Expression a=e.parts.get(0);if(a.kind!=Expression.Kind.COMPARE)return;
        // Grouping the first comparison is deliberate. Grouping the whole chain still leaves it a chain.
        if(a.open<a.from||a.shut>a.to)return;
        if(doubleEqual(s,e)&&doubleEqual(s,a)){
            Expression x=a.parts.get(0),middle=a.parts.get(1),y=e.parts.get(1);
            if(x.kind==Expression.Kind.COMPARE)return;
            String how="write two separate tests joined by &";
            if(x.kind==Expression.Kind.NAME&&y.kind==Expression.Kind.NAME&&
                    (middle.kind==Expression.Kind.NAME||middle.kind==Expression.Kind.NUMBER&&middle.text.indexOf('(')<0)&&
                    x.text.length()<=32&&middle.text.length()<=32&&y.text.length()<=32)
                how="write "+x.text+"=="+middle.text+" & "+y.text+"=="+middle.text;
            check.warn(pos+a.from,pos+e.to,"CHAIN","Two equality tests in a row",
                "Stata compares the first result (0 or 1) with the next value. If both tests must hold, "+how+". If you want to compare the result, put the first test in parentheses.","");
            return;
        }
        if("<>".indexOf(e.text.charAt(0))<0||"<>".indexOf(a.text.charAt(0))<0)return;
        Expression x=a.parts.get(0),middle=a.parts.get(1),y=e.parts.get(1);
        String grouping="",how="join two explicit comparisons with & and keep each strict or inclusive endpoint.";
        if(endpoint(x)&&middle.kind==Expression.Kind.NAME&&endpoint(middle)&&endpoint(y)){
            String reverse=(a.text.startsWith("<")?">":"<")+a.text.substring(1);
            how="use "+middle.text+" "+reverse+" "+x.text+" & "+middle.text+" "+e.text+" "+y.text+".";
            if(a.text.equals("<=")&&e.text.equals("<"))
                grouping=" Here Stata evaluates "+x.text+" <= ("+middle.text+" < "+y.text+").";
            else if(a.text.equals("<")&&e.text.equals("<="))
                grouping=" Here Stata evaluates ("+x.text+" < "+middle.text+") <= "+y.text+".";
        }
        check.warn(pos+a.from,pos+e.to,"CHAIN","Join the two comparisons with &",
            "Operator precedence determines which comparison gives 0 or 1 for the other comparison."+grouping+
            " If both tests must hold, "+how,"");
    }
    private void report(int pos,List<Expression> parts,String code,String title,String why){
        Expression last=parts.get(parts.size()-1);int from=pos+parts.get(0).open,to=last.shut>last.to?pos+last.shut:end(pos,last);
        if(code.equals("ALWAYS"))check.warn(from,to,"ALWAYS",title,why,"");else check.warn(from,to,"NEVER",title,why,"");
    }
    /** A lone point would look like the end of the sentence. */
    static String show(Set<String> constants){return show(constants,"and");}
    static String show(Set<String> constants,String join){
        List<String> out=new ArrayList<>();
        for(String c:constants){
            if(out.size()==4){out.add("…");break;}
            String t=c.substring(1);
            if(c.charAt(0)=='"')out.add("\""+(t.length()>40?t.substring(0,39)+"…":t)+"\"");
            else if(t.startsWith(".")&&t.length()<3)out.add("missing ("+t+")");
            else{double v=Double.parseDouble(t);out.add(v==Math.rint(v)&&Math.abs(v)<1e15?""+(long)v:t);}
        }
        return out.size()==1?out.get(0):String.join(", ",out.subList(0,out.size()-1))+" "+join+" "+out.get(out.size()-1);
    }
    private Set<String> values(int pos,List<Expression> list){
        Set<String> out=new LinkedHashSet<>();
        for(Expression x:list){String c=constant(pos,x);if(c==null)return null;out.add(c);}
        return out;
    }

    /** Statements that do not depend on strings. The result can be kept with the statement. */
    void independent(int pos,String s,String cmd,Guards.Note note){
        if(s.indexOf('~')<0&&(s.indexOf('&')>=0||s.indexOf('|')>=0)){reading(pos,s);outcomes(pos,note,cmd.equals("drop"));}
        int one=s.indexOf('<'),greater=s.indexOf('>');
        if(one<0||greater>=0&&greater<one)one=greater;
        int eq=s.indexOf("==");
        if(one>=0&&(s.indexOf('<',one+1)>=0||s.indexOf('>',one+1)>=0)||eq>=0&&s.indexOf("==",eq+2)>=0){
            for(Expression e:note.tests())chains(pos,s,e);
            var a=note.written();if(a!=null&&a.result()!=null)chains(pos+a.from,a.value,a.result());
        }
        if(LISTS.contains(cmd))twice(pos,s,cmd);
        if(cmd.equals("label")||cmd.equals("lab")){
            Matcher m=LABEL.matcher(s);
            if(m.find()&&Rx.matches(m.group(1),"(?i)la(?:b(?:el?)?)?"))
                check.err(pos+m.start(1),pos+m.end(2),"LABELWORD","Write label only once","Stata reads the second "+m.group(1)+" as the subcommand and stops with an error. Under capture the error is hidden and nothing happens.",m.group(2));
            else if(m.reset().find()&&!LABEL_WORD.matcher(m.group(1)).matches())
                check.err(pos+m.start(1),pos+m.end(2),"LABELWORD","Put "+m.group(2)+" before the label name",
                    "Stata reads "+m.group(1)+" as the subcommand and stops with an error. Under capture the error is hidden and nothing happens.",
                    m.group(2)+" "+m.group(1));
        }
    }
    private void outcomes(int pos,Guards.Note note,boolean drop){
        var a=note.assign();Expression value=a==null?null:a.result();
        if(note.apart==null)note.apart=note.tests().stream().allMatch(Conditions::apart)&&(value==null||apart(value));
        if(note.apart)return;
        for(Expression e:note.tests())outcome(pos,e,drop);
        if(value!=null)outcome(pos+a.from,value,false);
    }
    /** Every "and" and every "or" tests a variable once at most. Then no two tests can contradict each other, whatever the strings are. */
    private static boolean apart(Expression e){
        for(Expression x:e.parts)if(!apart(x))return false;
        if(e.kind!=Expression.Kind.AND&&e.kind!=Expression.Kind.OR)return true;
        List<Expression> parts=new ArrayList<>();flat(e,e.kind,parts);Set<String> seen=new HashSet<>();
        for(Expression x:parts){
            if(x.kind==Expression.Kind.NAME)continue;
            if(x.kind!=Expression.Kind.COMPARE)return false;
            Expression a=x.parts.get(0),b=x.parts.get(1);boolean left=a.kind==Expression.Kind.NAME,right=b.kind==Expression.Kind.NAME;
            if(!left&&!right||left!=right&&!seen.add(left?a.text:b.text))return false;
        }
        return true;
    }
    /** "a == . & b == . & c" was probably meant to test c for missing values as well. */
    private void bare(int pos,Guards.Note note){
        for(Expression e:note.tests()){
            if(e.kind!=Expression.Kind.AND&&e.kind!=Expression.Kind.OR)continue;
            List<Expression> parts=new ArrayList<>();flat(e,e.kind,parts);
            Set<String> tested=new HashSet<>();
            for(Expression x:parts)if(x.kind==Expression.Kind.COMPARE&&x.text.equals("==")&&x.parts.get(0).kind==Expression.Kind.NAME&&x.parts.get(1).kind==Expression.Kind.MISSING)tested.add(x.parts.get(0).text);
            if(tested.size()<2)continue;
            // A variable that this file made can hold 0 and 1 only, and then it is a test of its own.
            for(Expression x:parts)if(x.kind==Expression.Kind.NAME&&!tested.contains(x.text)&&check.origin.raw(x.text)&&alike(x.text,tested))
                check.warn(pos+x.from,pos+x.to,"BARE","This variable is not compared with anything",
                    "A variable on its own counts as true for every value except 0, and missing counts as true. The tests next to it look for missing values.",x.text+" == .");
        }
    }
    private static boolean alike(String v,Set<String> others){
        for(String o:others){
            int n=Math.min(v.length(),o.length()),a=0,z=0;
            while(a<n&&v.charAt(a)==o.charAt(a))a++;
            while(z<n&&v.charAt(v.length()-1-z)==o.charAt(o.length()-1-z))z++;
            if(a>=4||z>=4)return true;
            // q1 and q2, or q1_a and q1_b
            if(v.length()>1&&stem(v).equals(stem(o)))return true;
        }
        return false;
    }
    private static String stem(String v){
        int n=v.length();while(n>1&&Character.isDigit(v.charAt(n-1)))n--;
        return n<v.length()?v.substring(0,n):v.length()>2&&v.charAt(v.length()-2)=='_'?v.substring(0,v.length()-1):v;
    }
    /** Every name that this file has created. */
    private final Set<String> created=new HashSet<>();
    private boolean scalar(String v){return check.guards.named(v);}
    private void remember(String cmd,Guards.Note note,String s){
        if(cmd.equals("generate")||cmd.equals("egen")||cmd.equals("clonevar")){var a=note.assign();if(a!=null)created.add(a.target);}
        else if(cmd.equals("rename")||cmd.equals("ren")){Matcher m=MOVE.matcher(s);if(m.matches())created.add(m.group(2));}
    }
    private void itself(int pos,String s,String cmd,Guards.Note note){
        var a=note.assign();if(a==null||!a.sign.equals("="))return;
        String v=a.target;if(a.value.indexOf(v)<0||!Logic.includes(a.value,v))return;
        Set<String> names=new HashSet<>();
        if(a.result()!=null)a.result().names(names);
        if(a.where()!=null)a.where().names(names);
        if(cmd.equals("egen")){
            Matcher m=EGEN.matcher(s);
            // x* stands for other names that start with x.
            if(m.find())for(String w:Rx.split(m.group(2),"[\\s,]+"))if(Logic.ARG.matcher(w).matches())names.add(w);
        }
        // When a line above has made it, DUPVAR says so.
        if(!names.contains(v)||check.repeated(v)||scalar(v))return;
        Matcher at=Pattern.compile("(?<![\\w.`$])"+v+"(?!\\w)").matcher(s).region(a.from,s.length()).useTransparentBounds(true);
        if(at.find())check.warn(pos+at.start(),pos+at.end(),"SELFREF","A new variable cannot be computed from itself",
            check.origin.raw(v)?v+" does not exist yet when Stata computes this line. Stata stops, or it silently uses another variable whose name starts with "+v+". Write the name you mean in full.":
            "If "+v+" exists already, Stata stops here, and replace may be meant. If not, Stata stops, or it silently uses another variable whose name starts with "+v+".","");
    }
    private void twice(int pos,String s,String cmd){
        Set<String> seen=new HashSet<>();int i=cmd.length();
        while(i<s.length()&&!Character.isWhitespace(s.charAt(i)))i++;
        while(i<s.length()){
            while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;
            int from=i;while(i<s.length()&&!Character.isWhitespace(s.charAt(i))&&s.charAt(i)!=',')i++;
            String w=s.substring(from,i);
            if(w.isEmpty()||w.equals("if")||w.equals("in")||w.equals("-"))return;
            if(Logic.ARG.matcher(w).matches()&&!seen.add(w)){
                check.note(pos+from,pos+i,"TWICE",w+" is listed twice","The second "+w+" changes nothing. Check whether another variable was meant.","");return;
            }
        }
    }

    /** Statements whose meaning depends on their strings or on the lines before them. */
    void context(int pos,String s,String cmd,Guards.Note note,int depth,boolean captured,boolean plain){
        reading(pos,s);
        if(s.indexOf('~')>=0&&(s.indexOf('&')>=0||s.indexOf('|')>=0)&&s.indexOf('=')>=0)outcomes(pos,note,cmd.equals("drop"));
        if((s.indexOf('&')>=0||s.indexOf('|')>=0)&&s.contains("=="))bare(pos,note);
        remember(cmd,note,s);
        if(!captured&&(cmd.equals("generate")||cmd.equals("egen")))itself(pos,s,cmd,note);
        branch(pos,s,cmd,depth);
        created(pos,s,cmd,note);
        // With by, _n and _N count within groups that can differ from line to line.
        if(plain&&!s.startsWith("}"))recode(pos,s,cmd,note);else recodes.clear();
    }
    /** Variables that a rename or drop has removed, with the line that did it. */
    private final NavigableMap<String,Integer> gone=new TreeMap<>();
    /** What the last assignment read, to compare with the next one for the same variable. */
    private String made="";private Set<String> read=Set.of();private int madeLine;
    private static final Pattern MOVE=rx("^\\w+\\s+("+Logic.V+")\\s+("+Logic.V+")\\s*$");
    /** These neither create a variable nor change which data are in memory. */
    static final Set<String> QUIET=Set.of("label","lab","format","order","display","summarize","count","list","sort","gsort","compress","notes","note",
        "assert","isid","describe","codebook","browse","set","local","global","scalar","keep","more","version","cd","capture",
        "regress","logit","probit","logistic","poisson","ologit","oprobit","areg","xtreg","ivregress","qreg","tabstat","correlate","pwcorr","ttest","histogram","scatter","twoway","graph","test","lincom","testparm",
        "save","saveold","export","outsheet","levelsof","return","tab1","esttab","estout","outreg2","putexcel","log","pause","sleep","timer","erase","mkdir","confirm","xtset","tsset","svyset");
    /** These create variables that the line names, in full or by the first letters. After any other command nothing is known. */
    static final Set<String> NAMING=Set.of("predict","encode","decode","destring","tostring","recode","tabulate","split","xtile","pctile","separate","duplicates","mvdecode","mvencode","ipolate","rename","recast","egen","clonevar","drop");
    /** The words after these are variables. */
    private static final Set<String> VARIABLES=Set.of("summarize","regress","tabulate","list","codebook","tabstat","sort","isid","logit","probit","correlate","histogram","levelsof","order","poisson","areg","xtreg");
    private static final Set<String> STORES=Set.of("local","global","notes","note","label","lab");
    void unsure(){if(!gone.isEmpty())gone.clear();declared=null;}
    /** After clear, only keep a complete list while each command's outputs are explicit. */
    private Map<String,Integer> declared;
    private void declarations(int pos,String s,String cmd,Guards.Note note){
        switch(cmd){
            case "label":case "set":case "sort":case "format":case "replace":
            case "display":case "summarize":case "count":case "list":case "assert":return;
            case "generate":case "clonevar":{
                var a=note.assign();
                if(a==null||!a.sign.equals("="))declared=null;
                else declared.put(a.target,doc.line(pos));
                return;
            }
            case "encode":case "decode":{
                String name=note.made();
                if(name.isEmpty())declared=null;else declared.put(name,doc.line(pos));
                return;
            }
            case "drop":{
                if(ROWS.matcher(s).find())return;
                String[] parts=Rx.split(s,"\\s+");
                for(int i=1;i<parts.length;i++)if(declared.remove(parts[i])==null){declared=null;return;}
                return;
            }
            case "rename":{
                Matcher m=MOVE.matcher(s);
                if(!m.matches()){declared=null;return;}
                String from=m.group(1),to=m.group(2);
                if(declared.remove(from)!=null){declared.put(to,doc.line(pos));return;}
                // A unique abbreviation may succeed. Its effect on the next line is uncertain.
                Map<String,Integer> before=declared;declared=null;
                if(from.length()<4||before.containsKey(to)||gone.containsKey(from))return;
                String candidate=null;
                for(String x:before.keySet()){
                    if(x.startsWith(from))return;
                    if(!Library.oneEdit(x,from))continue;
                    if(candidate!=null)return;
                    candidate=x;
                }
                if(candidate!=null)check.warn(pos+m.start(1),pos+m.end(1),"NEARNAME","Check whether "+candidate+" was meant",
                    "No variable starts with "+from+". Line "+before.get(candidate)+" created "+candidate+". Check the source name before renaming it.",candidate);
                return;
            }
            default:declared=null;
        }
    }
    private static final Pattern DROP_PREFIX=Pattern.compile("^drop\\s++("+Logic.V+")\\*$"),PLAIN_WORD=Pattern.compile("[^\\s,]++");
    /** A prefix wildcard removes the name and every possible expansion of it.
     * Even a single intervening command could reintroduce one of those names. */
    private void afterWildcard(int pos,String s){
        int i=check.at();if(i==0)return;
        Checks.Item previous=check.items().get(i-1);
        if(previous.foreign||!previous.key.startsWith("drop")||!previous.key.endsWith("*"))return;
        Matcher drop=DROP_PREFIX.matcher(previous.key);if(!drop.matches())return;
        String prefix=drop.group(1);
        Matcher word=PLAIN_WORD.matcher(s);int comma=s.indexOf(',');
        if(comma>=0)word.region(0,comma);
        if(!word.find())return;
        while(word.find()){
            String v=word.group();
            if(v.equals("if")||v.equals("in")||v.startsWith("["))return;
            if(!v.startsWith(prefix)||!Logic.ARG.matcher(v).matches()||gone.containsKey(v))continue;
            check.warn(pos+word.start(),pos+word.end(),"GONE",v+" is unavailable here",
                "Line "+doc.line(previous.pos)+" dropped every variable starting with "+prefix+". Check which variables to keep before using "+v+".","");
            return;
        }
    }
    /** Follow names through straight code only. Anything else may bring a variable back. */
    void names(int pos,String s,String cmd,Guards.Note note,boolean captured,boolean unknown){
        if(captured||unknown||s.indexOf('`')>=0||s.indexOf('$')>=0||s.indexOf('{')>=0||s.indexOf('}')>=0)declared=null;
        else{
            if(cmd.equals("clear")&&(s.equals("clear")||s.equals("clear all"))){unsure();declared=new HashMap<>();return;}
            if(declared!=null)declarations(pos,s,cmd,note);
            if(VARIABLES.contains(cmd))afterWildcard(pos,s);
        }
        if(gone.isEmpty()&&!cmd.equals("rename")&&!cmd.equals("ren")&&!cmd.equals("drop"))return;
        boolean assigns=cmd.equals("generate")||cmd.equals("egen")||cmd.equals("replace");
        var a=assigns||cmd.equals("clonevar")?note.assign():null;
        Set<String> used=new LinkedHashSet<>();
        if(a!=null){
            if(a.result()!=null)a.result().names(used);
            if(a.where()!=null)a.where().names(used);
        }
        if(unknown||s.indexOf('`')>=0||s.indexOf('$')>=0||s.indexOf('{')>=0||s.indexOf('}')>=0||cmd.isEmpty()){unsure();return;}
        if(a==null&&!captured&&QUIET.contains(cmd)){
            // A local, a note or a label only stores the text of a condition.
            if(!STORES.contains(cmd))for(Expression e:note.tests())e.names(used);
            if(VARIABLES.contains(cmd)){
                String[] words=Rx.split(s,"[\\s,]+");int comma=s.indexOf(','),at=0;
                for(String w:words){
                    at=s.indexOf(w,at);if(comma>=0&&at>comma||w.equals("if")||w.equals("in")||w.startsWith("["))break;
                    if(at>0&&Logic.ARG.matcher(w).matches())used.add(w);
                }
            }
            for(String v:used)if(gone.containsKey(v)){lost(pos,s,v);break;}
        }
        if(assigns&&a!=null&&!cmd.equals("egen")){
            if(cmd.equals("replace"))used.add(a.target);
            if(!captured)for(String v:used)if(gone.containsKey(v)&&!(v.equals(a.target)&&!cmd.equals("replace"))){lost(pos,s,v);break;}
            gone.remove(a.target);return;
        }
        if(cmd.equals("rename")||cmd.equals("ren")){
            Matcher m=MOVE.matcher(s);
            if(!m.matches()){unsure();return;}
            if(!captured&&gone.containsKey(m.group(1)))lost(pos,s,m.group(1));
            if(!captured)gone.put(m.group(1),doc.line(pos));else gone.remove(m.group(1));
            gone.remove(m.group(2));return;
        }
        if(cmd.equals("drop")){
            String[] words=Rx.split(s,"\\s+");
            if(words.length<2||words[1].equals("if")||words[1].equals("in"))return;
            if(Arrays.asList(words).contains("_all")){unsure();return;}
            for(int i=1;i<words.length;i++)if(!Logic.ARG.matcher(words[i]).matches())return;
            Set<String> seen=new HashSet<>();boolean told=false;
            for(int i=1;i<words.length;i++){
                String v=words[i];
                // Stata stops at the first name that does not exist.
                if(seen.add(v)&&!told&&gone.containsKey(v)&&!captured&&v.length()>1&&!scalar(v)){lost(pos,s,v);told=true;}
                // When capture hides an error, none of several variables may have been dropped.
                if(!captured||words.length==2)gone.put(v,doc.line(pos));else gone.remove(v);
            }
            return;
        }
        if(QUIET.contains(cmd)){
            // describe, replace puts a list of the variables in memory.
            if(cmd.equals("describe")&&note.replaces()){unsure();return;}
            // gsort -age, gen(rank)
            Matcher made=Guards.option(Guards.MADE,s);if(made.lookingAt())gone.keySet().removeAll(words(made.group(1)));
            return;
        }
        // svmat, stset, xi, mata and many others create variables that the line does not name.
        if(!NAMING.contains(cmd)||note.clears()){unsure();return;}
        // Any name here can be new, or the first part of several new names.
        for(String w:words(s))for(String v=gone.ceilingKey(w);v!=null&&v.startsWith(w);v=gone.ceilingKey(w))gone.remove(v);
    }
    private void lost(int pos,String s,String v){
        Integer line=gone.remove(v);if(line==null||scalar(v))return;
        Matcher at=Pattern.compile("(?<![\\w.`$])"+v+"(?!\\w)").matcher(s);
        if(at.find())check.warn(pos+at.start(),pos+at.end(),"GONE",v+" no longer exists here","Line "+line+" renamed or dropped it. Stata stops, or it silently uses another variable whose name starts with "+v+". Write the name you mean in full.","");
    }
    /** decode a1, gen(tmp2), then rename tmp a1. The short name works only while abbreviations are on. */
    private void created(int pos,String s,String cmd,Guards.Note note){
        // merge and append keep the variables that are in memory. A do-file can bring any.
        if(LOADED.contains(cmd)||cmd.equals("frame")||cmd.equals("restore")){Matcher own=cmd.equals("sysuse")?SHIPS.matcher(s):null;Table z=own!=null&&own.find()?Shipped.table(own.group(1)):null;shipped=z==null?Set.of():new HashSet<>(z.vars.keySet());spoken.clear();spokenTo=pos;newest="";vague=!LOADED.contains(cmd);}
        else if(ELSEWHERE.contains(cmd)){vague=true;newest="";}
        else if(!newest.isEmpty()&&(cmd.equals("drop")||cmd.equals("keep"))&&!ROWS.matcher(s).find()&&(Logic.includes(s,newest)?cmd.equals("drop"):cmd.equals("keep")||PATTERN.matcher(s).find()))newest="";
        if(cmd.equals("rename")||cmd.equals("ren")){
            Matcher m=MOVE.matcher(s);
            if(!newest.isEmpty()&&statements-newestAt<4&&m.matches()){
                String v=m.group(1);
                if(newest.startsWith(v)&&!newest.equals(v)&&v.length()>2&&!vague&&!shipped.contains(v)&&!spoken(v,pos))
                    check.warn(pos+m.start(1),pos+m.end(1),"NEARNAME","Check whether "+newest+" was meant","Line "+newestLine+" created "+newest+". Nothing since the data were loaded names "+v+". If it does not exist, Stata can take it as a short form of a longer name.",newest);
            }
            if(m.matches()&&m.group(1).equals(newest))newest="";
        }
        statements++;
        if(!note.made().isEmpty()){newest=note.made();newestAt=statements;newestLine=doc.line(pos);}
        // The same names in one line and the next, except for one.
        if(cmd.equals("generate")||cmd.equals("replace")){
            var a=note.assign();near(pos,a,cmd,a==null?Set.of():a.names());
        }else made="";
    }
    private static final Set<String> LOADED=Set.of("use","us","u","sysuse","webuse","clear","import","insheet","infile","infix","input","collapse","contract","odbc","jdbc","xpose","stack","simulate"),
        ELSEWHERE=Set.of("do","run","include","python","java","mi","snapshot","frames","cwf","getmata","mata","bootstrap","statsby");
    private static final Pattern ROWS=rx("^\\w+\\s+(?:if|in)\\b"),PATTERN=Pattern.compile("[`$*?~-]");
    private static final Pattern SHIPS=rx("^sysuse\\s+~?\\s*(\\w+)");
    /** The variables of the example data in memory. */
    private Set<String> shipped=Set.of();
    /** The data can have variables that no line has named. */
    private boolean vague;
    private String newest="";private int newestAt,newestLine,statements,spokenTo;
    /** Every word since the data were loaded. The text is read once, however often this is asked. */
    private final Set<String> spoken=new HashSet<>();
    private boolean spoken(String v,int pos){
        if(spokenTo<pos){spoken.addAll(words(doc.text.substring(spokenTo,pos)));spokenTo=pos;}
        return spoken.contains(v);
    }
    /** gen t = a + b + cd if a >= 0 ..., then replace t = -9 if a == -9 | b == -9 | c == -9. */
    private void near(int pos,Guards.Assignment a,String cmd,Set<String> used){
        if(a==null){made="";return;}
        // Two formulas can use different variables on purpose, for example for two years. A line that only
        // puts in a code should test the variables that the formula used.
        if(cmd.equals("replace")&&a.target.equals(made)&&used.size()>2&&used.size()==read.size()&&a.result()!=null&&a.result().kind==Expression.Kind.NUMBER){
            Set<String> here=new LinkedHashSet<>(used),there=new LinkedHashSet<>(read);here.removeAll(read);there.removeAll(used);
            if(here.size()==1&&there.size()==1){
                String x=here.iterator().next(),y=there.iterator().next();
                if(!x.equals(a.target)&&!y.equals(a.target)&&!created.contains(x)&&!shipped.contains(x)&&!spoken(x,pos)&&Math.min(x.length(),y.length())>2&&(x.startsWith(y)||y.startsWith(x))){
                    Matcher at=Pattern.compile("(?<![\\w.`$])"+x+"(?!\\w)").matcher(doc.text).region(pos+a.from,Math.min(doc.text.length(),pos+a.from+a.value.length())).useTransparentBounds(true);
                    if(at.find())check.warn(at.start(),at.end(),"NEARNAME","Check whether "+y+" was meant","Line "+madeLine+" uses "+y+" with the same other variables. This line uses "+x+". If "+x+" does not exist, Stata can take it as a short form of a longer name.","");
                }
            }
        }
        made=a.target;read=used;madeLine=doc.line(pos);
    }
    private void branch(int pos,String s,String cmd,int depth){
        if(s.startsWith("}"))return;
        boolean first=cmd.equals("if"),next=cmd.equals("else");
        if(!first&&!next){if(!chains.isEmpty())chains.remove(depth);return;}
        Matcher m=BRANCH.matcher(s);
        if(!m.find()||next!=(m.group(1)!=null)){chains.remove(depth);return;}
        Map<String,Integer> chain=first?null:chains.get(depth);
        if(first)chains.put(depth,chain=new HashMap<>());
        if(chain==null)return;
        // Two conditions can start in the same way and differ in a part that cannot be read.
        Expression e=Expression.read(s,m.end(),s.length());if(e==null||!Logic.left(s,e,s.length()).isEmpty())return;
        String text=source(pos+e.from,end(pos,e));
        if(MOVING.matcher(text).find()||RANDOM.matcher(text).find())return;
        Integer line=chain.putIfAbsent(text,doc.line(pos));
        if(line!=null)check.warn(pos+e.from,end(pos,e),"NEVER","This branch never runs","Line "+line+" already tests the same condition. When it is true, Stata runs that branch and skips this one. Move the code there, or correct the condition.","");
    }
    private void recode(int pos,String s,String cmd,Guards.Note note){
        // A line that starts with a macro can do anything. A brace on its own does nothing.
        if(!cmd.equals("replace")){if(!recodes.isEmpty()&&(cmd.isEmpty()?s.startsWith("`")||s.startsWith("$"):!cmd.equals("display")))recodes.clear();return;}
        var a=note.written();
        if(a==null||(a.target.indexOf('`')>=0||a.target.indexOf('\'')>=0)&&MOVING.matcher(a.target).find()){recodes.clear();return;}
        String written=doc.text.substring(pos+a.start,pos+a.start+a.target.length());
        // Whatever reads a variable gives its earlier recodes a purpose.
        if(!recodes.isEmpty()){
            for(String w:a.words())recodes.remove(w);
            if(!named.isEmpty()&&macro(a.value))for(String v:List.copyOf(named))if(a.value.contains(v)){recodes.remove(v);named.remove(v);}
        }
        changed.put(written,++moment);if(macro(written))loose.put(written,moment);
        if(a.result()==null||a.where()==null||a.ranged()){recodes.remove(a.target);return;}
        int base=pos+a.from+a.at();String value;List<Part> parts;
        // The strings are not part of the text that the note belongs to. One sign stands for each, so the last string can end after s.
        String real=s.indexOf('~')<0?s:doc.text.substring(pos,Math.max(pos+s.length(),end(base,a.where())));
        if(note.kept instanceof Filling&&((Filling)note.kept).real.equals(real)){value=((Filling)note.kept).value;parts=((Filling)note.kept).parts;}
        else{
            value=constant(pos+a.from,a.result());parts=new ArrayList<>();
            if(value!=null){List<Expression> all=new ArrayList<>();flat(a.where(),Expression.Kind.AND,all);for(Expression e:all)parts.add(part(base,e));}
            // runiform() differs from line to line.
            if(!RANDOM.matcher(real).find()&&!MOVING.matcher(real).find())note.kept=new Filling(real,value,parts);
        }
        if(value==null){recodes.remove(a.target);return;}
        if(recodes.isEmpty())named.clear();
        if(macro(a.target))named.add(a.target);
        Recodes earlier=recodes.computeIfAbsent(a.target,k->new Recodes());
        for(Recode old:earlier.under(parts)){
            if(old.value.equals(value)||moved(old,parts,written))continue;
            int from=base+a.where().from,to=end(base,a.where());
            overlap=pos;
            check.warn(from,Math.min(to,doc.lineEnd(doc.line(from))),"OVERLAP","This line cancels an earlier recode",
                "Line "+old.line+" sets "+written+" to "+value(old.value)+". This line then changes all of those observations to "+value(value)+". Check which one is intended.","");
            old.done=true;break;
        }
        earlier.add(new Recode(value,doc.line(pos),moment,parts));
    }
    /** One "replace x = value if ..." as read from its text. */
    private static final class Filling {
        final String real,value;final List<Part> parts;
        Filling(String real,String value,List<Part> parts){this.real=real;this.value=value;this.parts=parts;}
    }
    private int moment;
    /** Where the last cancelled recode was reported, so that it is not reported as a partial overlap too. */
    int overlap=-1;
    private Part part(int base,Expression e){
        Expression x=e;
        if(x.kind==Expression.Kind.COMPARE&&x.text.equals("==")&&x.parts.get(0).kind==Expression.Kind.CALL&&x.parts.get(0).text.equals("inlist")&&x.parts.get(1).text.equals("1"))x=x.parts.get(0);
        List<Expression> any=new ArrayList<>();flat(x,Expression.Kind.OR,any);
        String name=null;Set<String> values=new HashSet<>();
        for(Expression one:any){
            String n=null;Set<String> v=null;
            if(one.kind==Expression.Kind.COMPARE&&one.text.equals("==")){n=subject(base,one.parts.get(0));v=values(base,one.parts.subList(1,2));}
            else if(one.kind==Expression.Kind.CALL&&one.text.equals("inlist")&&one.parts.size()>1){n=subject(base,one.parts.get(0));v=values(base,one.parts.subList(1,one.parts.size()));}
            if(n==null||v==null||name!=null&&!name.equals(n)){
                // runiform() and `++i' differ from one line to the next, so nothing equals them.
                String t=source(base+e.from,end(base,e));boolean moves=RANDOM.matcher(t).find()||MOVING.matcher(t).find();
                return new Part(moves?t+" "+base:t,null);
            }
            name=n;values.addAll(v);
        }
        return new Part(name,values);
    }
}
