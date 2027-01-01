package doai;

import java.util.*;
import java.util.function.Predicate;

/**
 * One Stata expression as a tree, read from text whose strings are already masked.
 * Nothing is computed. The tree answers questions about missing values that a pattern
 * cannot, such as whether each side of an "or" is protected on its own.
 * A macro can hold anything, so it is an unknown value.
 */
final class Expression {
    /** What is known about the variables at one point. */
    interface Facts extends Predicate<String> {
        /** Variables that are not missing where this one is true, or where it is 1. */
        default Set<String> implied(String v,boolean one){return Set.of();}
        /** Variables that are not missing where this one is 0. */
        default Set<String> cleared(String v){return Set.of();}
        /** The same where it is not 1, if it holds nothing but 0 and 1. */
        default Set<String> other(String v){return Set.of();}
        /** A macro, a scalar or a stored result that holds a number. */
        default boolean number(Expression e){return false;}
        /** A macro that holds a number which is not missing. */
        default boolean full(Expression macro){return false;}
        /** A date in quotes counts as a day. Whether it is one, only its text can tell. */
        default boolean quoted(){return true;}
        /** Milliseconds passed as days can give a wrong calendar date or a missing result. */
        default boolean moment(Expression e){return false;}
        /** Variables that are not missing where this one is below 1, because it holds no fraction and nothing below 0. */
        default Set<String> below(String v){return Set.of();}
        /** The codes such as .a that this variable holds, by their letters. Ruling out the plain missing value is not enough then. */
        default Set<Character> codes(String v){return Set.of();}
        /** Variables that are missing only in the first observation of the by group, or only in the last one. */
        default Set<String> inner(boolean last){return Set.of();}
        /** The same where another variable counts the observations of the group: visit > 1. */
        default Set<String> past(String counter,String op,Expression b){return Set.of();}
    }
    enum Kind {NUMBER,MISSING,NAME,TEXT,UNKNOWN,CALL,NOT,NEGATE,SUM,PRODUCT,QUOTIENT,POWER,COMPARE,AND,OR}
    final Kind kind;
    /** The number, the name, the function or the comparison. */
    final String text;
    final int from,to;
    /** The same with the brackets around it, as in x > (5). */
    final int open,shut;
    final List<Expression> parts;
    /** What Table reads from this expression again and again: its text, the names in it, and whether chance decides. */
    String form,yes,no;List<String> named,cites;Boolean random;Set<String> every;Double worth;
    private Expression(Kind kind,String text,int from,int to,List<Expression> parts){this(kind,text,from,to,from,to,parts);}
    private Expression(Kind kind,String text,int from,int to,int open,int shut,List<Expression> parts){
        this.kind=kind;this.text=text;this.from=from;this.to=to;this.open=open;this.shut=shut;this.parts=parts;
    }
    /** These always give a number, whatever they are given. */
    private static final Set<String> COUNTS=Set.of("missing","mi","inlist","inrange","strlen","ustrlen","udstrlen","length","strpos","ustrpos","strrpos","ustrrpos",
        "wordcount","ustrwordcount","strmatch","regexm","ustrregexm","regexmatch","sum");
    /** With numbers in the right order these give a number. runiform(5,1) is missing. */
    private static final Set<String> DRAWS=Set.of("runiform","runiformint","rnormal");
    /** The result is 0 or 1. */
    private static final Set<String> TESTS=Set.of("missing","mi","inlist","inrange","strmatch","regexm","ustrregexm","regexmatch");
    /** A number stays a number. */
    private static final Set<String> KEEPS=Set.of("abs","int","floor","ceil","trunc","sign","round");
    /** A part of a date that is not missing. */
    private static final Set<String> TIMES=Set.of("year","month","day","dow","doy","quarter","week","halfyear","mofd","qofd","wofd","hofd","yofd","dofm","dofq","dofw","dofh","dofy","dofc","cofd","hh","mm","ss");
    /** Missing in, missing out, for every argument. */
    private static final Set<String> PASSES=Set.of("abs","int","floor","ceil","trunc","sign","round","ln","log","log10","ln1p","log1p","exp","sqrt","logit","invlogit",
        "mod","normal","normalden","invnormal","sin","cos","tan","asin","atan","comb","lnfactorial","lngamma",
        "year","month","day","dow","doy","quarter","week","halfyear","ym","yq","yw","yh","mdy","hms","dhms","mdyhms","hh","mm","ss","hours","minutes","seconds",
        "dofm","dofq","dofw","dofh","dofy","dofc","mofd","qofd","wofd","hofd","yofd","cofd");
    /** A missing value makes these missing as well, and so can a number: nobody has an age on a day before the birthday. */
    private static final Set<String> ASKS=Set.of("age","age_frac","datediff","datediff_frac","clockdiff","clockdiff_frac","daysinmonth","isleapyear","firstdayofmonth","lastdayofmonth",
        "msofhours","msofminutes","msofseconds","dofC","cofC","Cofc","Cofd");
    /** These give a number when they get plain numbers. */
    private static final Set<String> DATES=Set.of("mdy","ym","yq","yw","yh");
    /** These read a date from a text. */
    private static final Set<String> SPOKEN=Set.of("date","daily","weekly","monthly","quarterly","halfyearly","yearly","clock","Clock","real");
    /** Numbers in, a number out, such as a critical value or a part of a matrix. */
    private static final Set<String> TABLES=Set.of("invt","invttail","invnormal","invchi2","invchi2tail","invF","invFtail","t","ttail","chi2","chi2tail","F","Ftail","binomial","invbinomial","poisson","invpoisson","el","rowsof","colsof","rownumb","colnumb","trace","det");
    /** These read a stored result, a scalar or a matrix, so the name inside is not a variable. */
    private static final Set<String> STORED=Set.of("r","e","c","s","scalar","matrix","return"),
        MATRICES=Set.of("el","rowsof","colsof","rownumb","colnumb","trace","det","diag0cnt","mreldif","issymmetric","matmissing");

    private static final class Unreadable extends RuntimeException {
        private static final long serialVersionUID=1;
        Unreadable(){super(null,null,false,false);}
    }
    private static final class Reader {
        final String s;final int end;int i,depth,powers;
        Reader(String s,int from,int end){this.s=s;i=from;this.end=end;}
        char at(int k){return k<end?s.charAt(k):0;}
        void space(){while(i<end&&Character.isWhitespace(s.charAt(i)))i++;}
        static boolean word(char c){return Character.isLetterOrDigit(c)||c=='_';}
        Expression chain(boolean or){
            if(++depth>120)throw new Unreadable();
            List<Expression> all=null;Expression first=or?chain(false):compare();
            while(true){
                space();if(at(i)!=(or?'|':'&'))break;
                i++;
                // "x if a | in 1/5" is not complete.
                if(all==null){all=new ArrayList<>();all.add(first);}
                all.add(or?chain(false):compare());
            }
            depth--;
            return all==null?first:new Expression(or?Kind.OR:Kind.AND,"",first.open,all.get(all.size()-1).shut,all);
        }
        private String comparison(){
            space();char a=at(i),b=at(i+1);
            if(a=='='||a=='<'||a=='>'||(a=='!'||a=='~')&&b=='='){
                String op=b=='='?""+a+b:""+a;i+=op.length();
                return op.equals("~=")?"!=":op.equals("=")?"==":op;
            }
            return null;
        }
        Expression compare(){
            Expression left=sum();
            for(String op=comparison();op!=null;op=comparison()){
                Expression right=sum();left=new Expression(Kind.COMPARE,op,left.open,right.shut,List.of(left,right));
            }
            return left;
        }
        Expression sum(){
            Expression left=product();
            while(true){
                space();char c=at(i);if(c!='+'&&c!='-')return left;
                i++;Expression right=product();left=new Expression(Kind.SUM,""+c,left.open,right.shut,List.of(left,right));
            }
        }
        Expression product(){
            Expression left=power();
            while(true){
                space();char c=at(i);if(c!='*'&&c!='/')return left;
                i++;Expression right=power();left=new Expression(c=='*'?Kind.PRODUCT:Kind.QUOTIENT,"",left.open,right.shut,List.of(left,right));
            }
        }
        Expression power(){
            // Powers group from the left. A leading sign applies to the
            // chain, but a sign following ^ applies to that exponent only.
            Expression left=unary(false);space();
            while(at(i)=='^'){
                if(++powers>120)throw new Unreadable();
                i++;Expression right=unary(true);
                left=new Expression(Kind.POWER,"",left.open,right.shut,List.of(left,right));
                space();
            }
            return left;
        }
        Expression unary(boolean exponent){
            space();char c=at(i);int from=i;
            if(++depth>120)throw new Unreadable();
            try{
                if(c=='-'||c=='+'){
                    i++;Expression x=exponent?unary(true):power();
                    if(c=='-'&&x.kind==Kind.NUMBER){
                        // Toggle an already folded sign while retaining the full source span.
                        String number=x.text.startsWith("-")?x.text.substring(1):"-"+x.text;
                        return new Expression(Kind.NUMBER,number,from,x.shut,List.of());
                    }
                    return c=='+'?x:new Expression(Kind.NEGATE,"",from,x.shut,List.of(x));
                }
                if(c=='!'||c=='~'&&operand(i+1)){i++;Expression x=unary(exponent);return new Expression(Kind.NOT,"",from,x.shut,List.of(x));}
                return primary();
            }finally{depth--;}
        }
        /** A masked string also starts with ~, but nothing that belongs to it follows. */
        private boolean operand(int k){
            while(k<end&&Character.isWhitespace(s.charAt(k)))k++;
            char c=at(k);
            if(Character.isLetter(c)||c=='_'){
                int from=k;while(k<end&&word(s.charAt(k)))k++;
                String w=s.substring(from,k);if(w.equals("if")||w.equals("in"))return false;
                // In "if `v' == ~  di 1" a new command follows the string.
                int next=k;while(next<end&&Character.isWhitespace(s.charAt(next)))next++;
                if(next==end)return !COMMANDS.contains(w);
                if(next==k)return true;
                char n=s.charAt(next);
                if(!word(n)&&n!='`'&&n!='"'&&n!='~'&&n!='$')return true;
                return s.startsWith("if ",next)||s.startsWith("in ",next);
            }
            // In "`v'" != "a", the sign after the string compares it.
            if(c=='!'||c=='~')return at(k+1)!='=';
            return c=='('||c=='`'||c=='$'||c=='.'||Character.isDigit(c);
        }
        private Expression leaf(Kind k,int from){return new Expression(k,s.substring(from,i),from,i,List.of());}
        /** Letters, digits and macros that touch each other form one name that is known only at run time. */
        private Expression rest(int from){
            while(i<end){
                char c=s.charAt(i);
                if(c=='`'){
                    int open=0;
                    do{char x=at(i);if(x==0)throw new Unreadable();if(x=='`')open++;else if(x=='\'')open--;i++;}while(open>0);
                }else if(word(c)||c=='$'||c=='.'&&(word(at(i+1))||at(i+1)=='`'))i++;
                else break;
            }
            if(at(i)=='(')arguments();
            while(at(i)=='[')brackets();
            return leaf(Kind.UNKNOWN,from);
        }
        private void brackets(){
            int open=0;
            do{char x=at(i);if(x==0)throw new Unreadable();if(x=='[')open++;else if(x==']')open--;i++;}while(open>0);
        }
        private List<Expression> arguments(){
            List<Expression> out=new ArrayList<>();i++;space();
            if(at(i)==')'){i++;return out;}
            while(true){
                out.add(chain(true));space();char c=at(i++);
                if(c==')')return out;
                if(c!=',')throw new Unreadable();
            }
        }
        Expression primary(){
            space();int from=i;char c=at(i);
            if(c=='('){
                i++;Expression x=chain(true);space();
                // A space before [ can introduce a weight at command level.
                // Inside (sales [_n-1]) the lag belongs to this grouped term.
                if(at(i)=='['&&x.kind==Kind.NAME&&x.open==x.from&&i>x.to){
                    int bracket=i;brackets();
                    String sub=s.substring(bracket,i);
                    if(!Rx.matches(sub,"\\[\\s*_n\\s*-\\s*\\d+\\s*\\]"))throw new Unreadable();
                    x=new Expression(Kind.UNKNOWN,x.text+sub,x.from,i,List.of());
                    space();
                }
                if(at(i)!=')')throw new Unreadable();
                i++;return new Expression(x.kind,x.text,x.from,x.to,from,i,x.parts);
            }
            if(c=='~'){
                // Values writes an empty string as ~ with a form feed.
                i++;Expression text=at(i)=='\f'?new Expression(Kind.TEXT,"",from,i,List.of()):null;
                // and two signs for what the text says.
                if(text==null){while(i<from+3&&at(i)>=0xE000&&at(i)<0xF900)i++;text=leaf(Kind.TEXT,from);}
                // "Male":sexlbl is the number that has this label.
                int k=i;while(k<end&&Character.isWhitespace(s.charAt(k)))k++;
                if(at(k)==':'&&(Character.isLetter(at(k+1))||at(k+1)=='_')){i=k+1;while(word(at(i)))i++;return leaf(Kind.UNKNOWN,from);}
                return text;
            }
            if(c=='`'||c=='$')return rest(from);
            if(c=='.'&&!Character.isDigit(at(i+1))){
                i++;if(Character.isLetter(at(i))&&!word(at(i+1)))i++;
                if(word(at(i))||at(i)=='`')return rest(from);
                return leaf(Kind.MISSING,from);
            }
            if(Character.isDigit(c)||c=='.'){
                while(Character.isDigit(at(i)))i++;
                if(at(i)=='.'){i++;while(Character.isDigit(at(i)))i++;}
                if((at(i)=='e'||at(i)=='E')&&(Character.isDigit(at(i+1))||(at(i+1)=='-'||at(i+1)=='+')&&Character.isDigit(at(i+2)))){
                    i+=2;while(Character.isDigit(at(i)))i++;
                }
                // 1.region and 2020m1 are not plain numbers.
                if(word(at(i))||at(i)=='`')return rest(from);
                return leaf(Kind.NUMBER,from);
            }
            if(!Character.isLetter(c)&&c!='_')throw new Unreadable();
            while(word(at(i)))i++;
            String name=s.substring(from,i);
            if(at(i)=='`'||at(i)=='$'||at(i)=='.'&&(word(at(i+1))||at(i+1)=='`'))return rest(from);
            if(at(i)=='['){brackets();while(at(i)=='[')brackets();return leaf(Kind.UNKNOWN,from);}
            int before=i;space();
            if(at(i)!='('){i=before;return leaf(Kind.NAME,from);}
            if(name.length()<3&&Rx.matches(name,"(?i)t[cdhmqwy]|[dwmqhy]")){
                int close=s.indexOf(')',i);if(close<0||close>=end)throw new Unreadable();
                i=close+1;return leaf(Kind.NUMBER,from);
            }
            List<Expression> args=arguments();
            // r(table)[4,1] is one number of a stored matrix.
            if(at(i)=='['&&STORED.contains(name)&&!(args.size()==1&&args.get(0).text.equals("sample"))){while(at(i)=='[')brackets();return leaf(Kind.UNKNOWN,from);}
            // inlist(., x, y) is inlist(x, .) | inlist(y, .).
            if(name.equals("inlist")&&args.size()>1&&args.get(0).kind==Kind.MISSING&&args.subList(1,args.size()).stream().allMatch(x->x.kind==Kind.NAME)){
                List<Expression> each=new ArrayList<>();for(Expression x:args.subList(1,args.size()))each.add(new Expression(Kind.CALL,name,from,i,List.of(x,args.get(0))));return each.size()==1?each.get(0):either(each);
            }
            return new Expression(Kind.CALL,name,from,i,args);
        }
    }
    /** The longest expression that starts here, or null. Its end tells the caller what is left. */
    static Expression read(String s,int from,int end){
        if(end-from>4000)return null;
        return parse(s,from,end);
    }
    private static Expression parse(String s,int from,int end){
        Reader r=new Reader(s,from,end);
        try{return r.chain(true);}catch(Unreadable e){return null;}
    }
    /** A one-line "if x == ~ exit" ends in one of these. */
    private static final Set<String> COMMANDS=Set.of("continue","exit","break","restore","preserve","clear","end","stop","browse","describe","compress","cls","list");
    /** The whole text, or null when something is left over. */
    static Expression comparing(Expression a,String op,Expression b){return new Expression(Kind.COMPARE,op,a.open,b.shut,List.of(a,b));}
    static Expression either(List<Expression> parts){return new Expression(Kind.OR,"",parts.get(0).open,parts.get(parts.size()-1).shut,parts);}
    /** The same with another expression in the place of this name. */
    Expression swap(String name,Expression by){
        if(kind==Kind.NAME)return text.equals(name)?by:this;if(parts.isEmpty()||kind==Kind.CALL&&STORED.contains(text))return this;
        List<Expression> l=new ArrayList<>();boolean other=false;for(Expression x:parts){Expression y=x.swap(name,by);other|=y!=x;l.add(y);}
        return other?new Expression(kind,text,from,to,open,shut,l):this;
    }
    /** The same with a missing value for v, or null where the text holds v in a way that nobody can read. */
    Expression without(String v){
        if(kind==Kind.NAME)return text.equals(v)?new Expression(Kind.MISSING,".",from,to,open,shut,List.of()):this;
        if(kind==Kind.UNKNOWN){Set<String> n=new HashSet<>();Table.read(this,n);return n.contains(v)?null:this;}
        if(parts.isEmpty())return this;List<Expression> l=new ArrayList<>();
        for(Expression x:parts){Expression y=x.without(v);if(y==null)return null;l.add(y);}
        return new Expression(kind,text,from,to,open,shut,l);
    }
    /** The same with another part in this place. */
    Expression instead(Expression old,Expression now){
        if(this==old)return now;List<Expression> l=null;
        for(int i=0;i<parts.size();i++){Expression x=parts.get(i),y=x.instead(old,now);if(x!=y){if(l==null)l=new ArrayList<>(parts);l.set(i,y);}}
        return l==null?this:new Expression(kind,text,from,to,open,shut,l);
    }
    static Expression of(Kind kind,String text,List<Expression> parts){return new Expression(kind,text,0,0,parts);}
    static Expression all(String s){
        if(s.length()>300)return whole(s);
        Optional<Expression> x=READ.get(s);
        if(x==null){x=Optional.ofNullable(whole(s));if(READ.size()>=20000)READ.clear();READ.put(s,x);}
        return x.orElse(null);
    }
    /** Nobody changes an expression, so the same text can share one. */
    private static final Map<String,Optional<Expression>> READ=new java.util.concurrent.ConcurrentHashMap<>();
    /** For simple numeric statements, count a run of spaces once. Never
     * rewrite the input. The reader still sees every token and separator. */
    static boolean fits(String s,int from,int end,int budget){
        if(end-from<=budget)return true;
        if(end-from>80000)return false;
        boolean gap=false;
        for(int i=from;i<end;i++){
            char c=s.charAt(i);
            if(c==' '||c=='\t'||c=='\n'||c=='\r'){
                if(gap)continue;
                gap=true;
            }else{
                if(!Reader.word(c)&&".,+-*/^()=!<>&|".indexOf(c)<0)return false;
                gap=false;
            }
            if(--budget<0)return false;
        }
        return true;
    }
    /** Preserve source offsets even with long separators. */
    static Expression padded(String s,int from,int end){
        if(end-from>80000)return null;
        if(end-from>4000){
            while(from<end&&Character.isWhitespace(s.charAt(from)))from++;
            while(end>from&&Character.isWhitespace(s.charAt(end-1)))end--;
        }
        if(!fits(s,from,end,4000))return null;
        Expression e=parse(s,from,end);
        if(e!=null&&e.to-e.from>512)e.shortPadded=fits(s,e.from,e.to,512);
        return e;
    }
    /** A long numeric token can consume the expression budget on its own.
     * Read only a bounded arithmetic dependency tree, never a replacement
     * expression for value inference. Offsets still refer to the source. */
    static Expression longArithmetic(String s,int end){
        if(end<=4000||end>80000||fits(s,0,end,4000))return null;
        // At most 512 runs of word/decimal characters or single operators and parentheses.
        int units=0;
        boolean word=false;
        for(int i=0;i<end;i++){
            char c=s.charAt(i);
            boolean part=Reader.word(c)||c=='.';
            if(!part&&"+-*/()".indexOf(c)<0&&!Character.isWhitespace(c))return null;
            if((!part||!word)&&!Character.isWhitespace(c)&&++units>512)return null;
            word=part;
        }
        Expression e=parse(s,0,end);
        if(e==null||!SelectionChecks.arithmetic(e,0))return null;
        for(int i=e.shut;i<end;i++)if(!Character.isWhitespace(s.charAt(i)))return null;
        return e;
    }
    private boolean shortPadded;
    boolean smallGuard(){return to-from<=512||shortPadded;}
    private static Expression whole(String s){
        Expression x=padded(s,0,s.length());
        if(x==null)return null;
        int i=x.to;while(i<s.length()&&(Character.isWhitespace(s.charAt(i))||s.charAt(i)==')'))i++;
        return i==s.length()?x:null;
    }
    boolean logical(){return kind==Kind.COMPARE||kind==Kind.AND||kind==Kind.OR||kind==Kind.NOT||kind==Kind.CALL&&TESTS.contains(text);}
    /** The value cannot be missing in any observation. */
    boolean never(Facts safe){
        switch(kind){
            case NUMBER:return true;
            case NAME:return text.equals("_n")||text.equals("_N")||text.equals("_pi")||safe.test(text);
            case COMPARE:case AND:case OR:case NOT:return true;
            case NEGATE:return parts.get(0).never(safe);
            case SUM:case PRODUCT:return parts.get(0).never(safe)&&parts.get(1).never(safe);
            case QUOTIENT:return parts.get(0).never(safe)&&parts.get(1).kind==Kind.NUMBER&&!zero(parts.get(1).text);
            case POWER:return parts.get(0).never(safe)&&parts.get(1).kind==Kind.NUMBER&&Rx.matches(parts.get(1).text,"\\d{1,2}");
            case CALL:
                if(COUNTS.contains(text)||text.equals("e")&&parts.size()==1&&parts.get(0).text.equals("sample"))return true;
                if(DRAWS.contains(text))return draws();
                if(DATES.contains(text))return fixed();
                if(TIMES.contains(text))return parts.size()==1&&parts.get(0).never(safe)&&!(Moments.DAILY.contains(text)&&safe.moment(parts.get(0)));
                if(KEEPS.contains(text))return !parts.isEmpty()&&parts.get(0).never(safe)&&(parts.size()==1||parts.get(1).kind==Kind.NUMBER);
                if((text.equals("max")||text.equals("min"))&&parts.size()>1){for(Expression x:parts)if(x.never(safe))return true;return false;}
                // cond(missing(x), 0, x) reads x only where it is not missing.
                if(text.equals("cond")&&parts.size()==3)return parts.get(1).never(given(parts.get(0),true,safe))&&parts.get(2).never(given(parts.get(0),false,safe));
                return false;
            case UNKNOWN:return safe.full(this);
            default:return false;
        }
    }
    private static Facts given(Expression test,boolean truth,Facts safe){
        Set<String> known=test.holds(truth,safe);if(known.isEmpty())return safe;
        return new Facts(){
            @Override public boolean test(String v){return known.contains(v)||known.contains("."+v)&&safe.codes(v).isEmpty()||safe.test(v);}
            @Override public Set<String> implied(String v,boolean one){return safe.implied(v,one);}
            @Override public Set<String> cleared(String v){return safe.cleared(v);}
            @Override public Set<String> other(String v){return safe.other(v);}
            @Override public boolean number(Expression e){return safe.number(e);}
            @Override public boolean full(Expression e){return safe.full(e);}
            @Override public Set<Character> codes(String v){return safe.codes(v);}
            @Override public Set<String> inner(boolean last){return safe.inner(last);}
            @Override public Set<String> past(String counter,String op,Expression b){return safe.past(counter,op,b);}
            @Override public boolean quoted(){return safe.quoted();}
            @Override public boolean moment(Expression e){return safe.moment(e);}
            @Override public Set<String> below(String v){return safe.below(v);}
        };
    }
    /** Made of plain numbers only, such as 18 + 2 or mdy(3, 1, 2020). mdy(12, 31, 04) is missing: the year 4 is out of range. */
    boolean fixed(){return !Double.isNaN(value());}
    /** The result where only plain numbers are used. NaN for everything else, and for what Stata cannot compute. */
    double value(){
        switch(kind){
            // td(1jan2020) is a number too. Which one does not matter.
            case NUMBER:try{return Double.parseDouble(text);}catch(NumberFormatException e){return 20000;}
            case NEGATE:return -parts.get(0).value();
            case SUM:{double a=parts.get(0).value();return Double.isNaN(a)?a:text.equals("-")?a-parts.get(1).value():a+parts.get(1).value();}
            case PRODUCT:{double a=parts.get(0).value();return Double.isNaN(a)?a:finite(a*parts.get(1).value());}
            case QUOTIENT:{double a=parts.get(0).value();return Double.isNaN(a)?a:finite(a/parts.get(1).value());}
            case POWER:{double a=parts.get(0).value();return Double.isNaN(a)?a:finite(Math.pow(a,parts.get(1).value()));}
            case CALL:{
                if(!DATES.contains(text))return Double.NaN;
                double[] in=new double[parts.size()];for(int i=0;i<in.length;i++)if(Double.isNaN(in[i]=parts.get(i).value()))return in[i];
                return day(in)?20000:Double.NaN;
            }
            default:return Double.NaN;
        }
    }
    private static double finite(double x){return Double.isInfinite(x)?Double.NaN:x;}
    private static final int[] DAYS={31,29,31,30,31,30,31,31,30,31,30,31};
    /** The arguments of mdy() or ym() lie in the calendar. NaN stands for a part that is known only when the line runs. */
    private boolean day(double[] in){
        boolean full=text.equals("mdy");if(in.length!=(full?3:2))return false;
        double year=in[full?2:0],part=in[full?0:1],last=full||text.equals("ym")?12:text.equals("yq")?4:text.equals("yh")?2:52;
        if(year<100||year>=10000||part<1||part>=last+1)return false;
        if(!full||Double.isNaN(in[1]))return true;
        if(in[1]<1||in[1]>=(Double.isNaN(part)?31:DAYS[(int)part-1])+1)return false;
        int y=Double.isNaN(year)?2000:(int)year;return part<2||part>=3||in[1]<29||y%4==0&&(y%100!=0||y%400==0);
    }
    /** This gives a number and not a missing value, as far as the text can tell: 72, 3*`sd', r(mean) + 2*r(sd), 4/_N, mdy(12, 31, `y'). */
    boolean number(Facts safe){
        switch(kind){
            case NEGATE:case SUM:case PRODUCT:return numbers(safe);
            case QUOTIENT:return numbers(safe)&&parts.get(1).value()!=0;
            case POWER:return numbers(safe)&&(fixed()||Double.isNaN(parts.get(0).value())||Double.isNaN(parts.get(1).value()));
            case UNKNOWN:
                if(text.startsWith("_b[")||text.startsWith("_se[")||text.startsWith("_coef["))return true;
                return safe.full(this)||safe.number(this);
            case CALL:
                if(DATES.contains(text)){
                    double[] in=new double[parts.size()];
                    for(int i=0;i<in.length;i++){if(!parts.get(i).number(safe))return false;in[i]=parts.get(i).value();}
                    return day(in);
                }
                if(SPOKEN.contains(text)){for(Expression x:parts)if(x.kind!=Kind.TEXT&&!x.number(safe))return false;return safe.quoted()&&!parts.isEmpty();}
                if(text.equals("max")||text.equals("min")){for(Expression x:parts)if(x.number(safe))return true;return false;}
                if(MATRICES.contains(text))return true;
                if((PASSES.contains(text)||TABLES.contains(text))&&!parts.isEmpty()&&numbers(safe)){
                    double a=parts.get(0).value();return Double.isNaN(a)||!(text.equals("sqrt")&&a<0||(text.equals("ln")||text.startsWith("log"))&&a<=0);
                }
                if(text.equals("cond")&&parts.size()==3&&parts.get(1).number(safe)&&parts.get(2).number(safe))return true;
                return never(safe)||safe.number(this);
            default:return never(safe)||safe.number(this);
        }
    }
    private boolean numbers(Facts safe){for(Expression x:parts)if(!x.number(safe))return false;return true;}
    /** This is missing where v is missing and nowhere else: x, abs(x), 2*x + 1, x/1000. ln(x) is missing where x is 0 as well,
     * and x - x[_n-1] in the first row. */
    boolean only(String v,Facts safe){
        switch(kind){
            case NAME:return text.equals(v);
            case NEGATE:return parts.get(0).only(v,safe);
            case SUM:case PRODUCT:
                boolean some=false;for(Expression x:parts){if(x.only(v,safe))some=true;else if(!x.number(safe))return false;}
                return some;
            case QUOTIENT:
                Expression by=parts.get(1);
                return parts.get(0).only(v,safe)&&(by.fixed()?by.value()!=0:by.kind==Kind.UNKNOWN&&by.number(safe));
            case CALL:return (KEEPS.contains(text)||TIMES.contains(text)&&!(Moments.DAILY.contains(text)&&!parts.isEmpty()&&safe.moment(parts.get(0))))&&!parts.isEmpty()&&parts.get(0).only(v,safe)&&(parts.size()==1||parts.get(1).fixed());
            default:return false;
        }
    }
    /** The text starts with a plain number, as in 1.1*r(mean) or 5 + y. */
    private boolean leads(){
        Expression x=this;while(x.kind==Kind.SUM||x.kind==Kind.PRODUCT||x.kind==Kind.QUOTIENT||x.kind==Kind.POWER)x=x.parts.get(0);
        return x.kind==Kind.NUMBER&&x.from==open;
    }
    /** The name stands right before the end, as x does in y - x. */
    private boolean trails(){
        Expression x=this;while(x.kind==Kind.SUM||x.kind==Kind.PRODUCT||x.kind==Kind.QUOTIENT||x.kind==Kind.POWER)x=x.parts.get(1);
        return x.kind==Kind.NAME&&x.to==shut;
    }
    static boolean zero(String number){
        int i=number.startsWith("-")?1:0,from=i;
        while(i<number.length()&&(number.charAt(i)=='0'||number.charAt(i)=='.'))i++;
        return i>from&&(i==number.length()||number.charAt(i)=='e'||number.charAt(i)=='E');
    }
    private boolean draws(){
        for(Expression x:parts)if(x.kind!=Kind.NUMBER)return false;
        if(text.equals("rnormal"))return parts.size()<2||!parts.get(1).text.startsWith("-");
        try{return parts.isEmpty()||parts.size()==2&&Double.parseDouble(parts.get(0).text)<=Double.parseDouble(parts.get(1).text);}
        catch(NumberFormatException e){return false;}
    }
    /** Variables whose missing value always makes the result missing. */
    Set<String> strict(){
        Set<String> names=strict;if(names==null)strict=names=Collections.unmodifiableSet(names());
        return names;
    }
    private Set<String> strict;
    /** The two sides of a sum go into one set. A set for each step would take n*n time for a sum of n variables. */
    private void gather(Set<String> out){
        if(spreads())for(Expression x:parts)x.gather(out);else out.addAll(names());
    }
    /** A missing value in any part makes the whole missing. */
    boolean spreads(){
        switch(kind){case NEGATE:case SUM:case PRODUCT:case QUOTIENT:case POWER:return true;case CALL:return PASSES.contains(text)||ASKS.contains(text);default:return false;}
    }
    private Set<String> names(){
        if(spreads()){Set<String> out=new LinkedHashSet<>();gather(out);return out;}
        switch(kind){
            case NAME:return text.startsWith("_")&&(text.equals("_n")||text.equals("_N")||text.equals("_pi"))?Set.of():Set.of(text);
            case CALL:
                if((text.equals("max")||text.equals("min"))&&parts.size()>1)return common(parts);
                if(text.equals("cond")&&parts.size()==3)return common(parts.subList(1,3));
                return Set.of();
            default:return Set.of();
        }
    }
    /** Missing whichever of them is used. A plain . is always missing. */
    private static Set<String> common(List<Expression> all){
        Set<String> out=null;
        for(Expression x:all)if(x.kind!=Kind.MISSING){if(out==null)out=new LinkedHashSet<>(x.strict());else out.retainAll(x.strict());}
        return out==null?Set.of():out;
    }
    private static Set<String> union(Set<String> a,Set<String> b){
        if(a.isEmpty())return b;if(b.isEmpty())return a;
        Set<String> out=new LinkedHashSet<>(a);out.addAll(b);return out;
    }
    private static String mirror(String op){return op.charAt(0)=='<'?'>'+op.substring(1):op.charAt(0)=='>'?'<'+op.substring(1):op;}
    private static String opposite(String op){
        switch(op){case "<":return ">=";case "<=":return ">";case ">":return "<=";case ">=":return "<";case "==":return "!=";default:return "==";}
    }
    /**
     * Variables that cannot be missing where this is true, or where it is false.
     * De Morgan does the work: "not (a | b)" is "not a and not b". A leading dot marks a
     * variable for which only the plain missing value is ruled out, not .a to .z.
     */
    Set<String> holds(boolean truth,Facts safe){
        switch(kind){
            case NOT:return parts.get(0).holds(!truth,safe);
            case AND:case OR:{
                // All parts must hold, or only one of them is known to.
                boolean all=(kind==Kind.AND)==truth;Set<String> out=null;
                for(Expression x:parts){
                    Set<String> h=x.holds(truth,safe);
                    if(out==null)out=new LinkedHashSet<>(h);else if(all)out.addAll(h);else out=either(out,h);
                }
                return out;
            }
            case CALL:
                if(text.equalsIgnoreCase("missing")||text.equalsIgnoreCase("mi")){
                    if(truth)return Set.of();
                    Set<String> out=new LinkedHashSet<>();for(Expression x:parts)out.addAll(x.strict());return out;
                }
                // inrange(x, 2, .) is 0 where x is missing, whatever the limits are.
                if(truth&&parts.size()==3&&text.equals("inrange"))return parts.get(0).strict();
                if(truth&&parts.size()>1&&text.equals("inlist")){
                    for(Expression x:parts.subList(1,parts.size()))if(!x.number(safe))return Set.of();
                    return parts.get(0).strict();
                }
                // drop if inlist(x, ., .a) leaves the observations where x is not one of these.
                if(!truth&&text.equals("inlist")&&parts.size()>1&&parts.get(0).kind==Kind.NAME){
                    Set<String> named=new HashSet<>();for(Expression x:parts.subList(1,parts.size()))if(x.kind==Kind.MISSING)named.add(x.text);
                    // A list with .a in it says that x holds codes, so the ones that it does not name count too.
                    if(named.size()>26)return parts.get(0).strict();
                    if(named.contains("."))return named.size()>1&&Table.CODES>1?Set.of():dotted(parts.get(0).strict());
                }
                if(text.equals("e")&&parts.size()==1&&parts.get(0).text.equals("sample"))return truth?safe.implied(SAMPLE,true):Set.of();
                return truth?Set.of():strict();
            case COMPARE:return comparison(truth,safe);
            // Zero counts as false, and a missing value counts as true.
            case NAME:return truth?safe.implied(text,false):union(strict(),safe.cleared(text));
            default:return truth?Set.of():strict();
        }
    }
    /** The observations of the last estimation. */
    static final String SAMPLE="e(sample)";
    /** x in one part and .x in the other leaves .x. */
    private static Set<String> either(Set<String> a,Set<String> b){
        Set<String> out=new LinkedHashSet<>();
        for(String x:a){
            String name=x.startsWith(".")?x.substring(1):x;boolean plain=b.contains(name),dot=b.contains("."+name);
            if(plain&&x.equals(name))out.add(name);else if(plain||dot)out.add("."+name);
        }
        return out;
    }
    private Set<String> comparison(boolean truth,Facts safe){
        String op=truth?text:opposite(text);Expression a=parts.get(0),b=parts.get(1);
        if(a.kind==Kind.NAME&&a.text.equals("_n")){Boolean last=inner(op,b);if(last!=null)return safe.inner(last);}
        if((a.logical()||a.kind==Kind.CALL&&a.text.equals("e")&&a.parts.size()==1&&a.parts.get(0).text.equals("sample"))&&b.kind==Kind.NUMBER&&(op.equals("==")||op.equals("!="))&&(b.text.equals("0")||b.text.equals("1")))
            return a.holds(b.text.equals("1")==op.equals("=="),safe);
        if(a.kind==Kind.NAME&&b.kind==Kind.NUMBER){
            Set<String> past=safe.past(a.text,op,b);if(!past.isEmpty())return union(past,op.equals("==")?Set.of(a.text):Set.of());
            boolean zero=zero(b.text);
            if(op.equals("==")&&!zero)return union(Set.of(a.text),safe.implied(a.text,true));
            if(op.equals("!=")&&zero)return safe.implied(a.text,false);
            if(op.equals("!=")&&b.text.equals("1"))return safe.other(a.text);
            if(zero&&op.equals("=="))return union(Set.of(a.text),safe.cleared(a.text));
            // A count of missing values is never below 0. A flag that holds .5 somewhere is below 1 without being 0.
            if(zero&&op.equals("<=")||op.equals("<")&&b.text.equals("1"))return union(Set.of(a.text),safe.below(a.text));
        }
        return union(side(a,op,b,safe),side(b,mirror(op),a,safe));
    }
    /** _n > 1 leaves out the first observation (false), and _n < _N the last one (true). */
    private static Boolean inner(String op,Expression b){
        if(b.kind==Kind.NUMBER&&(b.text.equals("1")&&(op.equals(">")||op.equals("!="))||b.text.equals("2")&&op.equals(">=")))return false;
        return b.kind==Kind.NAME&&b.text.equals("_N")&&(op.equals("<")||op.equals("!="))?true:null;
    }
    /** The same for a whole condition. Null for any other one. */
    Boolean inner(){return kind==Kind.COMPARE&&parts.get(0).kind==Kind.NAME&&parts.get(0).text.equals("_n")?inner(text,parts.get(1)):null;}
    private static Set<String> side(Expression a,String op,Expression b,Facts safe){
        Set<String> names=a.strict();if(names.isEmpty())return names;
        if(b.kind==Kind.MISSING){
            if(!b.text.equals("."))return Set.of();
            // A sum with .a in it is a plain missing value, so only a bare variable can hold .a here.
            return op.equals("<")||op.equals("!=")&&a.kind!=Kind.NAME?names:op.equals("!=")?dotted(names):Set.of();
        }
        if(b.kind==Kind.TEXT)return Set.of();
        if((op.startsWith("<")||op.equals("=="))&&b.number(safe))return names;
        // Below something that may itself be missing: only .a to .z are larger than the plain missing value.
        return op.equals("<")?dotted(names):Set.of();
    }
    /** The codes that this value can give, as in cond(x < 0, .a, x). */
    Set<Character> codes(){
        if(kind==Kind.MISSING&&text.length()==2)return Set.of(text.charAt(1));
        if(kind!=Kind.CALL||!text.equals("cond"))return Set.of();
        Set<Character> out=new TreeSet<>();for(int i=1;i<parts.size();i++)out.addAll(parts.get(i).codes());return out;
    }
    /** The codes that this condition rules out by name: x != .c */
    void without(String v,boolean truth,Set<Character> out){
        if(kind==Kind.NOT)parts.get(0).without(v,!truth,out);
        else if(kind==(truth?Kind.AND:Kind.OR))for(Expression x:parts)x.without(v,truth,out);
        else if(!truth&&kind==Kind.CALL&&text.equals("inlist")&&parts.size()>1&&named(parts.get(0),v)){
            for(Expression code:parts.subList(1,parts.size()))if(code.kind==Kind.MISSING)
                out.add(code.text.length()==1?'.':code.text.charAt(1));
        }
        else if(kind==Kind.COMPARE&&text.equals(truth?"!=":"==")){
            Expression a=parts.get(0),b=parts.get(1);
            if(a.kind==Kind.MISSING){Expression swap=a;a=b;b=swap;}
            if(named(a,v)&&b.kind==Kind.MISSING)out.add(b.text.length()==1?'.':b.text.charAt(1));
        }
    }
    private static Set<String> dotted(Set<String> names){Set<String> out=new LinkedHashSet<>();for(String x:names)out.add("."+x);return out;}

    /** A comparison such as x > 5 that a missing x passes, with the conditions that must hold at the same time. */
    static final class Risk {
        final String name;final int from,to;
        /** The variable is part of a calculation, as in abs(z) > 2. */
        final boolean inside;
        /** The side of the comparison that holds the variable. Null when the text could not be read as an expression. */
        final Expression side;
        private final List<Expression> with;private final BitSet truth;
        Risk(String name,int from,int to){this.name=name;this.from=from;this.to=to;inside=negated=false;side=null;with=List.of();truth=new BitSet();}
        private Risk(String name,Expression test,Expression side,boolean inside,List<Expression> with,BitSet truth){
            this.name=name;from=test.from;to=test.to;this.side=side;this.inside=inside;negated=false;this.with=new ArrayList<>();this.truth=new BitSet();
            // x > 5 | x > 9: a missing x passes both, so one of them being false proves nothing about the other.
            for(int i=0;i<with.size();i++)if(!truth.get(2*i+1)||!with.get(i).mentions(name)){this.truth.set(this.with.size(),truth.get(2*i));this.with.add(with.get(i));}
        }
        /** The test stands inside !( ), so a missing value makes the whole false. */
        final boolean negated;
        /** `v'_x is known only at run time. */
        boolean late(){return name.indexOf('`')>=0||name.indexOf('$')>=0;}
        private Risk(Expression test,List<Expression> with,BitSet truth){
            name=test.parts.get(0).text;from=test.from;to=test.to;side=test.parts.get(0);inside=false;negated=true;
            this.with=new ArrayList<>(with);this.truth=new BitSet();for(int i=0;i<with.size();i++)this.truth.set(i,truth.get(2*i));
        }
        /** Another part of the condition only rules out the plain missing value, and this variable has codes such as .a. */
        boolean dotted;
        /** The plain missing value and any extended codes excluded by name, unless all were excluded. */
        int excludedCodes;
        /** A negated list with both . and a letter is intentionally not
         * treated as a guard. It still needs a conditional explanation. */
        int excluded(){
            Set<Character> removed=new HashSet<>();
            for(int i=0;i<with.size();i++)with.get(i).without(name,truth.get(i),removed);
            return removed.contains('.')&&removed.size()<27?removed.size():0;
        }
        /** The test chooses between the two values of cond(). Ruling out a missing value there only moves it to the second value. */
        boolean chooses;
        /** The test from one place to the other has to be true as well. */
        boolean beside(int from,int to){for(int i=0;i<with.size();i++)if(truth.get(i)&&with.get(i).from==from&&with.get(i).to==to)return true;return false;}
        /** A true product of a predicate and a finite scale needs the predicate.
         * A missing scale is different: even zero times a missing value is missing. */
        private static boolean scale(Expression e,Facts safe){
            return e.logical()||e.kind==Kind.NUMBER&&e.text.indexOf('(')<0&&Math.abs(Table.number(e))<=8.9e307
                ||e.kind==Kind.UNKNOWN&&e.text.startsWith("`")&&safe.full(e);
        }
        /** Only facts that must hold together count. A bare false name is exactly zero.
         * A bare true name can also be missing, so it implies only that it is not zero. */
        private final class Required {
            private int left=64;
            private Map<String,Boolean> zeros;
            boolean blocks(Expression e,boolean yes,Facts safe,int depth){
                if(depth>8||--left<0)return false;
                if(e.kind==Kind.NOT)return blocks(e.parts.get(0),!yes,safe,depth+1);
                if(e.kind==(yes?Kind.AND:Kind.OR)){
                    for(Expression x:e.parts){if(left<=0)break;if(blocks(x,yes,safe,depth+1))return true;}
                    return false;
                }
                if(yes&&e.kind==Kind.PRODUCT){
                    for(int i=0;i<2;i++)if(scale(e.parts.get(1-i),safe)){
                        Expression x=e.parts.get(i);
                        if(x.logical()&&x.holds(true,safe).contains(name))return true;
                        if((x.logical()||x.kind==Kind.PRODUCT)&&blocks(x,true,safe,depth+1))return true;
                    }
                    return false;
                }
                String key;boolean zero;
                if(e.kind==Kind.NAME){key=e.text;zero=!yes;}
                else if(e.kind==Kind.COMPARE){
                    String op=yes?e.text:opposite(e.text);Expression a=e.parts.get(0),b=e.parts.get(1);
                    if(b.kind==Kind.NAME){Expression x=a;a=b;b=x;op=mirror(op);}
                    if(a.kind!=Kind.NAME||b.kind!=Kind.NUMBER||!scale(b,safe))return false;
                    double k=Table.number(b);
                    if(k!=0&&Math.abs(k)<Double.MIN_NORMAL)return false;
                    if(op.equals("=="))zero=k==0;
                    else if(op.equals("!=")&&k==0||op.equals(">")&&k>=0||op.equals(">=")&&k>0
                            ||op.equals("<")&&k<=0||op.equals("<=")&&k<0)zero=false;
                    else return false;
                    key=a.text;
                }else return false;
                if(zeros==null)zeros=new HashMap<>();
                Boolean old=zeros.putIfAbsent(key,zero);return old!=null&&old!=zero;
            }
        }
        /** Another part of the condition already rules missing values out. */
        boolean guarded(Facts safe,java.util.function.BiPredicate<Expression,Expression> same){
            excludedCodes=0;
            boolean dot=false,open=false;int n=with.size();
            for(int i=0;i<n;i++){
                Set<String> h=with.get(i).holds(truth.get(i),safe);
                if(h.contains(name))return true;
                dot|=h.contains("."+name);open|=with.get(i).open(truth.get(i));
            }
            // a == 1 & x > 5 if !(a == 1 & missing(x)): the test counts only where a is 1, so x is known there.
            if(open&&n>1&&n<=40){
                Known known=new Known(this,same);
                for(int i=0;i<n;i++)if(with.get(i).open(truth.get(i))){
                    Set<String> h=with.get(i).holds(truth.get(i),safe,known);
                    if(h.contains(name))return true;
                    dot|=h.contains("."+name);
                }
            }
            if(n>0&&n<=40&&(n>1||with.get(0).kind==Kind.PRODUCT||with.get(0).kind==Kind.AND||with.get(0).kind==Kind.NOT)){
                Required required=new Required();
                for(int i=0;i<n;i++)if(required.blocks(with.get(i),truth.get(i),safe,0))return true;
            }
            if(!dot)return false;
            // x != . & x != .c is enough where .c is the only code in use.
            Set<Character> left=new TreeSet<>(safe.codes(name)),out=new TreeSet<>();
            for(int i=0;i<with.size();i++)with.get(i).without(name,truth.get(i),out);
            if(out.contains('.')&&out.size()<27)excludedCodes=out.size();
            left.removeAll(out);dotted=!left.isEmpty();return !dotted;
        }
        /** All variables that the other conditions show to be not missing. */
        Set<String> beside(Facts safe){
            Set<String> out=new LinkedHashSet<>();for(int i=0;i<with.size();i++)out.addAll(with.get(i).holds(truth.get(i),safe));
            return out;
        }
        /** a & x > 5 | a: where the test counts, a would have to be true and false. */
        boolean idle(java.util.function.BiPredicate<Expression,Expression> same){
            List<Expression> yes=new ArrayList<>();for(int i=0;i<with.size();i++)if(truth.get(i))yes.add(with.get(i));
            if(!yes.isEmpty())for(int i=0;i<with.size();i++)if(!truth.get(i)&&with.get(i).follows(yes,same))return true;
            return false;
        }
        /** The conditions beside the test name this variable. */
        boolean asks(String v){for(Expression x:with)if(x.mentions(v))return true;return false;}
        /** Wherever the test counts, this condition holds as well. */
        boolean implies(Expression e){Known k=new Known(this,ALIKE);return Boolean.TRUE.equals(k.is(e))||k.forces(e);}
        /** The condition also asks for observations where this variable is missing. */
        boolean empty(String v){
            for(int i=0;i<with.size();i++)if(truth.get(i)&&SelectionChecks.needsMissing(with.get(i),v))return true;
            return false;
        }
    }
    /** One of its parts is enough, and it does not say which one. */
    private boolean open(boolean truth){
        if(kind==Kind.NOT)return parts.get(0).open(!truth);
        if(kind!=Kind.AND&&kind!=Kind.OR)return false;
        if((kind==Kind.AND)!=truth)return true;
        for(Expression x:parts)if(x.open(truth))return true;
        return false;
    }
    /** The same as holds(), but a part that is known not to be the one is left out. */
    private Set<String> holds(boolean truth,Facts safe,Known known){
        if(kind==Kind.NOT)return parts.get(0).holds(!truth,safe,known);
        if(kind!=Kind.AND&&kind!=Kind.OR)return holds(truth,safe);
        boolean all=(kind==Kind.AND)==truth;Set<String> out=null;
        for(Expression x:parts){
            if(!all){Boolean is=known.is(x);if(is!=null&&is!=truth)continue;}
            Set<String> h=x.holds(truth,safe,known);
            if(out==null)out=new LinkedHashSet<>(h);else if(all)out.addAll(h);else out=either(out,h);
        }
        return out==null?Set.of():out;
    }
    /** The conditions beside a test, split into parts that are each known to be true or false where the test counts. */
    private static final class Known {
        private final List<Expression> facts=new ArrayList<>();private final BitSet signs=new BitSet();
        private final java.util.function.BiPredicate<Expression,Expression> same;
        Known(Risk r,java.util.function.BiPredicate<Expression,Expression> same){this.same=same;for(int i=0;i<r.with.size();i++)add(r.with.get(i),r.truth.get(i));}
        Known(java.util.function.BiPredicate<Expression,Expression> same){this.same=same;}
        /** hours >= 40 says that hours >= 35. Tried with the numbers in both conditions and those next to them. */
        boolean forces(Expression e){
            if(e.kind==Kind.AND){for(Expression x:e.parts)if(!Boolean.TRUE.equals(is(x))&&!forces(x))return false;return true;}
            String v=e.about();if(v==null)return false;
            Set<Double> points=new TreeSet<>();e.points(points);List<Integer> own=new ArrayList<>();
            for(int i=0;i<facts.size();i++)if(v.equals(facts.get(i).about())){own.add(i);facts.get(i).points(points);}
            if(own.isEmpty()||points.isEmpty()||points.size()>200)return false;
            boolean some=false;
            for(double p:points){
                boolean holds=true;for(int i:own){Boolean b=facts.get(i).at(v,(char)0,p);if(b==null)return false;holds&=b==signs.get(i);}
                if(!holds)continue;
                some=true;if(!Boolean.TRUE.equals(e.at(v,(char)0,p)))return false;
            }
            return some;
        }
        /** a, a != 0 and !(a == 0) say the same. */
        private static Expression core(Expression e,boolean[] not){
            while(true){
                if(e.kind==Kind.NOT)not[0]=!not[0];
                else if(e.kind==Kind.COMPARE&&(e.text.equals("==")||e.text.equals("!="))&&e.parts.get(1).kind==Kind.NUMBER&&e.parts.get(1).text.equals("0"))not[0]^=e.text.equals("==");
                else break;
                e=e.parts.get(0);
            }
            if(e.kind==Kind.COMPARE&&(e.text.equals("!=")||e.text.startsWith("<")))not[0]=!not[0];
            return e;
        }
        private static String sign(Expression e){return e.text.equals("!=")||e.text.startsWith("<")?opposite(e.text):e.text;}
        private void add(Expression e,boolean truth){
            boolean[] not={false};e=core(e,not);truth^=not[0];
            if(e.kind==Kind.AND&&truth||e.kind==Kind.OR&&!truth){for(Expression x:e.parts)add(x,truth);return;}
            signs.set(facts.size(),truth);facts.add(e);
        }
        /** Null when it is not known. */
        Boolean is(Expression e){
            boolean[] not={false};e=core(e,not);
            if(e.kind==Kind.AND||e.kind==Kind.OR){
                boolean one=e.kind==Kind.OR,every=true;
                for(Expression x:e.parts){Boolean b=is(x);if(b==null)every=false;else if(b==one)return one^not[0];}
                if(every)return !one^not[0];
            }
            for(int i=0;i<facts.size();i++)if(alike(facts.get(i),e,true))return signs.get(i)^not[0];
            return null;
        }
        private boolean alike(Expression a,Expression b,boolean top){
            if(a.kind!=b.kind||a.parts.size()!=b.parts.size()||!(top&&a.kind==Kind.COMPARE?sign(a).equals(sign(b)):a.text.equals(b.text)))return false;
            if(a.kind==Kind.CALL&&(Conditions.RANDOM.matcher(a.text+"()").find()||a.text.equals("sum")))return false;
            if((a.kind==Kind.TEXT||a.kind==Kind.UNKNOWN)&&!same.test(a,b))return false;
            for(int i=0;i<a.parts.size();i++)if(!alike(a.parts.get(i),b.parts.get(i),false))return false;
            return true;
        }
    }
    /** Texts of two statements. Their positions say nothing about each other. */
    private static final java.util.function.BiPredicate<Expression,Expression> ALIKE=(a,b)->a.text.equals(b.text);
    /** Does a selector repeat this qualifier on the branch being checked?
     * Masked strings and dynamic references from different lines cannot
     * establish that the values match. */
    boolean requiredBy(List<Expression> branch){
        if(branch.isEmpty())return false;
        Known known=new Known((a,b)->false);
        for(Expression term:branch)known.add(term,true);
        return Boolean.TRUE.equals(known.is(this));
    }
    /** The only variable in a condition that compares it with plain numbers, or null. */
    String about(){
        Set<String> names=new HashSet<>();names(names);if(names.size()!=1)return null;
        String v=names.iterator().next();return at(v,(char)0,0)==null?null:v;
    }
    /** The plain numbers in a condition and the ones next to them. */
    private void points(Set<Double> out){
        if(kind==Kind.NUMBER||kind==Kind.NEGATE){double x=value();if(!Double.isNaN(x)){boolean whole=x==Math.rint(x);out.add(x);out.add(x-(whole?1:1e-3));out.add(x+(whole?1:1e-3));}return;}
        for(Expression x:parts)x.points(out);
    }
    /** One of these conditions holds in every row, as with race == 1 and race != 1. "known" says that the variables have no missing values. */
    static boolean covers(List<Expression> all,boolean known){
        if(all.size()>1)for(Expression x:all){
            Known k=new Known(ALIKE);for(Expression y:all)if(y!=x)k.add(y,false);
            if(Boolean.TRUE.equals(k.is(x)))return true;
        }
        String v=null;Set<Double> points=new TreeSet<>(List.of(-1e12,1e12));
        for(Expression x:all){String own=x.about();if(own==null||v!=null&&!v.equals(own))return false;v=own;x.points(points);}
        if(v==null||points.size()<3||points.size()>200)return false;
        for(double p:points){boolean one=false;for(Expression x:all)one|=Boolean.TRUE.equals(x.at(v,(char)0,p));if(!one)return false;}
        if(!known){boolean one=false;for(Expression x:all)one|=Boolean.TRUE.equals(x.at(v,'.',0));return one;}
        return true;
    }
    /** The other expressions hold as well. */
    void risks(List<Expression> given,List<Risk> out){
        List<Expression> with=new ArrayList<>();BitSet signs=new BitSet();for(Expression x:given)push(x,true,false,with,signs);
        risks(true,with,signs,out);
    }
    /** It is true wherever these are true, because it is made of the same tests. */
    private boolean follows(List<Expression> yes,java.util.function.BiPredicate<Expression,Expression> same){
        for(Expression x:yes)if(same.test(this,x)&&!Table.chance(this))return true;
        if(kind!=Kind.AND&&kind!=Kind.OR)return false;
        for(Expression x:parts)if(x.follows(yes,same)==(kind==Kind.OR))return kind==Kind.OR;
        return kind==Kind.AND;
    }
    /** x < 10 | x > 60: the test that starts here is one of the two ends of a range. */
    boolean outside(String v,int from){
        if(kind!=Kind.OR)return false;boolean low=false,high=false;
        for(Expression x:parts){
            if(x.kind!=Kind.COMPARE)continue;Expression a=x.parts.get(0),b=x.parts.get(1);
            if(x.from==from&&(named(a,v)||named(b,v)))high=true;
            else if(x.text.startsWith("<")&&named(a,v)&&b.fixed()||x.text.startsWith(">")&&named(b,v)&&a.fixed())low=true;
        }
        return low&&high;
    }
    /** The variable stands somewhere in it. */
    boolean mentions(String v){
        if(kind==Kind.NAME)return text.equals(v);
        if(kind==Kind.UNKNOWN)return text.startsWith(v+"[")||text.endsWith("."+v);
        for(Expression x:parts)if(x.mentions(v))return true;
        return false;
    }
    private static final java.util.regex.Pattern LATE=java.util.regex.Pattern.compile("['}][A-Za-z_]\\w*$|\\$_\\w+$");
    /** The name of `v'_x > 5, right before the sign. A macro can hold anything, but with letters behind it, it is part of a name. */
    private String late(){
        if(kind==Kind.UNKNOWN)return LATE.matcher(text).find()?text:null;
        return kind==Kind.SUM||kind==Kind.PRODUCT||kind==Kind.QUOTIENT||kind==Kind.NEGATE?parts.get(parts.size()-1).late():null;
    }
    private void risks(boolean truth,List<Expression> with,BitSet signs,List<Risk> out){
        if(out.size()>=256)return;
        int n=with.size();
        switch(kind){
            case NOT:parts.get(0).risks(!truth,with,signs,out);return;
            // (x > 5) * (x < .) is an "and" too, and price * (x > 5) is 0 where price is 0.
            case PRODUCT:case AND:case OR:
                // In a | x > 5 the test counts only where a is false.
                boolean both=kind==Kind.PRODUCT||truth,all=kind!=Kind.OR==both;
                for(int i=0;i<parts.size();i++){
                    for(int j=0;j<parts.size();j++)if(j!=i)push(parts.get(j),kind!=Kind.OR,!all,with,signs);
                    parts.get(i).risks(both,with,signs,out);pop(n,with,signs);
                }
                return;
            case COMPARE:
                Expression a=parts.get(0),b=parts.get(1);
                // (x > 3) > 0 and (x > 3) >= 1 are x > 3, and (x > 3) < 1 is the opposite. Without brackets it has its own warning.
                if("<>".indexOf(text.charAt(0))>=0&&a.logical()&&a.open<a.from&&b.kind==Kind.NUMBER){
                    double c=Table.number(b);boolean strict=text.length()==1,up=text.charAt(0)=='>',one=up?strict?1>c:1>=c:strict?1<c:1<=c,zero=up?strict?0>c:0>=c:strict?0<c:0<=c;
                    if(one!=zero){a.risks(one==truth,with,signs,out);return;}
                }
                if(truth&&text.startsWith(">")&&(b.fixed()||a.kind==Kind.NAME&&b.leads())){for(String v:a.strict())if(!b.strict().contains(v))out.add(new Risk(v,this,a,!a.trails(),with,signs));}
                else if(!truth&&text.startsWith(">")&&b.fixed()&&a.kind==Kind.NAME)out.add(new Risk(this,with,signs));
                else if(truth&&text.startsWith("<")&&a.fixed())for(String v:b.strict())out.add(new Risk(v,this,b,b.kind!=Kind.NAME,with,signs));
                if(text.startsWith(">")&&(b.fixed()||b.leads())){
                    String late=a.late();
                    if(late!=null&&truth)out.add(new Risk(late,this,a,false,with,signs));else if(late!=null&&a.kind==Kind.UNKNOWN)out.add(new Risk(this,with,signs));
                }
                // (x > 10) == 0 and (x > 10) != 1 are !(x > 10). In (x > 10) == south, nobody knows which way round the test counts.
                if(text.equals("==")||text.equals("!=")){
                    Expression t=a.logical()?a:b.logical()?b:null,o=t==a?b:a;
                    if(t!=null){
                        boolean zero=o.kind==Kind.NUMBER&&o.text.equals("0"),one=o.kind==Kind.NUMBER&&o.text.equals("1");int first=out.size();
                        if(zero||one){t.risks(zero==text.equals("!=")==truth,with,signs,out);return;}
                        a.risks(true,with,signs,out);b.risks(true,with,signs,out);for(int i=first;i<out.size();i++)out.get(i).chooses=true;return;
                    }
                }
                // 1 < x < 5 has its own warning. The usual advice for x < 5 would not help there.
                if(a.kind!=Kind.COMPARE||"<>".indexOf(text.charAt(0))<0||"<>".indexOf(a.text.charAt(0))<0)a.risks(true,with,signs,out);
                b.risks(true,with,signs,out);return;
            case CALL:
                if(text.equals("cond")&&parts.size()==3){
                    int first=out.size();parts.get(0).risks(true,with,signs,out);
                    for(int i=first;i<out.size();i++)out.get(i).chooses=true;
                    for(int i=1;i<3;i++){push(parts.get(0),i==1,false,with,signs);parts.get(i).risks(true,with,signs,out);pop(n,with,signs);}
                    return;
                }
                for(Expression x:parts)x.risks(true,with,signs,out);return;
            case QUOTIENT:
                // (x >= 4)/(x < .) is missing where the second part is 0.
                if(parts.get(1).logical())push(parts.get(1),true,false,with,signs);
                parts.get(0).risks(true,with,signs,out);pop(n,with,signs);parts.get(1).risks(true,with,signs,out);return;
            default:for(Expression x:parts)x.risks(true,with,signs,out);
        }
    }
    /** Two marks for each condition: it is true, and it is only one side of an "or". */
    private static void push(Expression x,boolean truth,boolean or,List<Expression> with,BitSet signs){int at=2*with.size();signs.set(at,truth);signs.set(at+1,or);with.add(x);}
    private static void pop(int n,List<Expression> with,BitSet signs){while(with.size()>n)with.remove(with.size()-1);signs.clear(2*n,Math.max(2*n,signs.length()));}
    /** "x > 5 | missing(x)" asks for missing values. The author has decided what to do with them.
     * So does "gap > 3 | _n == 1" when gap is missing in the first observation only. */
    boolean asks(String v,boolean truth,Facts safe){
        switch(kind){
            case NOT:return parts.get(0).asks(v,!truth,safe);
            case COMPARE:
                String op=truth?text:opposite(text);
                if(parts.get(1).kind==Kind.MISSING)return named(parts.get(0),v)&&(op.equals("==")||op.startsWith(">"));
                if(parts.get(0).kind==Kind.MISSING)return named(parts.get(1),v)&&(op.equals("==")||op.startsWith("<"));
                if(parts.get(0).kind==Kind.NAME&&parts.get(0).text.equals("_n")){Boolean last=inner(opposite(op),parts.get(1));if(last!=null&&safe.inner(last).contains(v))return true;}
                break;
            case CALL:
                if(text.equals("missing")||text.equals("mi")){
                    if(truth)for(Expression x:parts)if(x.strict().contains(v))return true;
                    return false;
                }
                truth=true;break;
            case AND:case OR:break;
            default:truth=true;
        }
        for(Expression x:parts)if(x.asks(v,truth,safe))return true;
        return false;
    }
    private static boolean named(Expression x,String v){return x.kind==Kind.NAME&&x.text.equals(v);}
    /** Every observation where v is missing makes this true, or makes it false, because the author asks for
     * missing values. "v > 5" is true there as well, but only by accident, so it does not count.
     * With codes such as .a in use, "v == ." does not reach all of them. */
    boolean covers(String v,boolean truth,boolean extended){
        switch(kind){
            case NOT:return parts.get(0).covers(v,!truth,extended);
            case AND:case OR:{
                boolean one=(kind==Kind.OR)==truth;
                for(Expression x:parts)if(x.covers(v,truth,extended)==one)return one;
                return !one;
            }
            case CALL:
                if(text.equals("missing")||text.equals("mi")){if(truth)for(Expression x:parts)if(x.strict().contains(v))return true;}
                return false;
            case COMPARE:{
                String op=truth?text:opposite(text);Expression a=parts.get(0),b=parts.get(1);
                if(named(b,v)){Expression x=a;a=b;b=x;op=mirror(op);}
                if(!named(a,v))return false;
                return b.kind==Kind.MISSING&&b.text.equals(".")&&(op.equals("==")&&!extended||op.equals(">="));
            }
            default:return false;
        }
    }
    /** A missing value of v always makes this true, or always makes it false, whether the author thought of it or not. */
    boolean decides(String v,boolean truth,Facts safe){
        switch(kind){
            case NOT:return parts.get(0).decides(v,!truth,safe);
            case AND:case OR:{
                boolean one=(kind==Kind.OR)==truth;
                for(Expression x:parts)if(x.decides(v,truth,safe)==one)return one;
                return !one;
            }
            case CALL:
                // Missing lies outside every range, and no list of numbers holds it.
                if(!truth&&(text.equals("inrange")&&parts.size()==3||text.equals("inlist")&&parts.size()>1)&&parts.get(0).strict().contains(v)){
                    if(text.equals("inlist"))for(Expression x:parts.subList(1,parts.size()))if(!x.limit(safe))return false;
                    return true;
                }
                return covers(v,truth,true);
            case COMPARE:{
                String op=truth?text:opposite(text);Expression a=parts.get(0),b=parts.get(1);
                if(!a.strict().contains(v)){Expression x=a;a=b;b=x;op=mirror(op);}
                return (op.startsWith(">")||op.equals("!="))&&a.strict().contains(v)&&b.limit(safe)||covers(v,truth,true);
            }
            default:return false;
        }
    }
    /** Is this true where v has this value? The value is a number x, or a code: '.' for the plain missing value and 'a' for .a.
     * Null when that depends on anything else. */
    Boolean at(String v,char code,double x){
        switch(kind){
            // Anything but 0 counts as true, also a missing value.
            case NAME:return named(this,v)?code!=0||x!=0:null;
            case NOT:{Boolean b=parts.get(0).at(v,code,x);return b==null?null:!b;}
            case AND:case OR:{
                boolean one=kind==Kind.OR,open=false;
                for(Expression p:parts){Boolean b=p.at(v,code,x);if(b==null)open=true;else if(b==one)return one;}
                return open?null:!one;
            }
            case COMPARE:{
                Expression a=parts.get(0),b=parts.get(1);String op=text;
                if(named(b,v)){Expression c=a;a=b;b=c;op=mirror(op);}
                if(!named(a,v))return null;
                // All observed numbers precede every missing code. No finite
                // placeholder preserves that order across the whole double range.
                int c;
                if(b.kind==Kind.MISSING){
                    char limit=b.text.length()==1?'.':b.text.charAt(1);
                    c=code==0?-1:Character.compare(code,limit);
                }else{
                    double limit=b.value();
                    if(!Double.isFinite(limit))return null;
                    c=code==0?Double.compare(x,limit):1;
                }
                switch(op){case "<":return c<0;case "<=":return c<=0;case ">":return c>0;case ">=":return c>=0;case "==":return c==0;default:return c!=0;}
            }
            case CALL:
                if(text.equals("missing")||text.equals("mi")){for(Expression p:parts)if(named(p,v)&&code!=0)return true;return parts.size()==1&&named(parts.get(0),v)?false:null;}
                if(text.equals("inlist")&&parts.size()>1&&named(parts.get(0),v)){
                    boolean open=false;
                    for(Expression p:parts.subList(1,parts.size()))if(p.kind==Kind.MISSING){if(code!=0&&p.text.equals(code=='.'?".":"."+code))return true;}else if(!p.fixed())open=true;else if(code==0&&p.value()==x)return true;
                    return open?null:false;
                }
                if(text.equals("inrange")&&parts.size()==3&&named(parts.get(0),v)&&parts.get(1).fixed()&&parts.get(2).fixed())return code==0&&x>=parts.get(1).value()&&x<=parts.get(2).value();
                return null;
            default:return null;
        }
    }
    /** gen any = x > 5 | b == 1, then replace any = . if missing(x) & b != 1. The second line reaches exactly the rows where the first one does not know. */
    static boolean mends(Expression value,Expression given,String v,Expression where,boolean extended){
        List<Risk> all=new ArrayList<>();value.risks(given==null?List.of():List.of(given),all);boolean some=false;
        for(Risk r:all){
            if(!r.name.equals(v))continue;
            some=true;Known known=new Known(r,(a,b)->false);boolean covers=false;
            for(Expression x:where.kind==Kind.AND?where.parts:List.of(where)){
                if(x.covers(v,true,extended)){covers=true;continue;}
                Boolean is=known.is(x);if(is==null||!is)return false;
            }
            if(!covers)return false;
        }
        return some;
    }
    /** A value that is not missing: 72, 24*3, mdy(1, 2, 2020), a scalar, a macro. */
    private boolean limit(Facts safe){return literal()||number(safe);}
    /** A number, or a macro or a stored result that holds one. */
    private boolean literal(){return kind==Kind.NUMBER||kind==Kind.NEGATE&&parts.get(0).kind==Kind.NUMBER||kind==Kind.UNKNOWN&&(text.startsWith("`")||text.startsWith("$"))||kind==Kind.CALL&&text.equals("r");}
    /** Variables and scalars that are read here. frval() names a variable of another frame. */
    void names(Set<String> out){
        if(kind==Kind.NAME){out.add(text);return;}
        if(kind==Kind.UNKNOWN){
            // x[_n-1] reads x. A[1,2] is a matrix, and _b[x] is a coefficient.
            int at=text.indexOf('[');
            if(at>0&&text.charAt(0)!='_'&&text.indexOf(',')<0){String v=text.substring(0,at).strip();if(v.chars().allMatch(c->Reader.word((char)c)))out.add(v);}
            return;
        }
        boolean call=kind==Kind.CALL;
        if(call&&STORED.contains(text))return;
        int skip=!call?0:text.equals("frval")?1:text.equals("_frval")?2:0;
        for(int i=call&&MATRICES.contains(text)?1:0;i<parts.size();i++)if(skip==0||i>1||skip==1&&i==0)parts.get(i).names(out);
    }
}
