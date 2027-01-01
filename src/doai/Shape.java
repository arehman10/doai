package doai;

import java.util.*;

/**
 * Every name that a text such as x_`i' or inc* can stand for. The pieces are read from left to
 * right, and one number holds all places where the text read so far can end, one bit for each.
 * So a name made of many macros takes no longer than any other. A regular expression would try
 * every way to divide the letters among them.
 */
final class Shape {
    private enum Kind {TEXT,ANY,ONE,NUMBER,CHOICE}
    private static final class Piece {
        final Kind kind;final String text;final List<Shape> any;
        Piece(Kind kind,String text,List<Shape> any){this.kind=kind;this.text=text;this.any=any;}
    }
    /** The value of a macro that counts: 1, 2.5. A list of numbers can hold a missing value as well. */
    static final Shape DIGITS=new Shape().add(new Piece(Kind.NUMBER,"#",null));
    /** The same, where no value can be missing. */
    static final Shape FULL=new Shape().add(new Piece(Kind.NUMBER,"#",null));
    private static final Piece ANY=new Piece(Kind.ANY,"*",null),ONE=new Piece(Kind.ONE,"?",null);
    /** A macro that holds the name of a variable. Nobody knows which one, but it is no number. */
    static final Shape WORD=new Shape().add(ANY);
    /** A macro that got a result which is not there: local hi = r(p99) without the detail option. */
    static final Shape LOST=new Shape().add(ANY);
    private final List<Piece> pieces=new ArrayList<>();
    private Shape add(Piece p){pieces.add(p);return this;}
    private Piece last(){return pieces.isEmpty()?null:pieces.get(pieces.size()-1);}
    Shape text(String s){
        Piece p=last();
        if(p!=null&&p.kind==Kind.TEXT)pieces.set(pieces.size()-1,new Piece(Kind.TEXT,p.text+s,null));else if(!s.isEmpty())add(new Piece(Kind.TEXT,s,null));
        return this;
    }
    Shape any(){return last()==ANY?this:add(ANY);}
    Shape one(){return add(ONE);}
    Shape then(Shape next){for(Piece p:next.pieces)if(p.kind==Kind.TEXT)text(p.text);else if(p==ANY)any();else add(p);return this;}
    /** One of these words. A star and a question mark mean what they mean in a list of variables. */
    Shape words(Collection<String> words){
        List<Shape> all=new ArrayList<>(words.size());for(String w:words)all.add(of(w));
        return all.size()==1?then(all.get(0)):add(new Piece(Kind.CHOICE,"",all));
    }
    static Shape of(String word){
        Shape out=new Shape();if(word.equals("_all"))return out.any();
        for(int i=0;i<word.length();i++){
            char c=word.charAt(i);
            if(c=='*'||c=='~')out.any();else if(c=='?')out.one();else out.text(String.valueOf(c));
        }
        return out;
    }
    /** Every value is a number. */
    boolean number(){return this==DIGITS||full();}
    /** Every value is a number, and none of them is missing. */
    boolean full(){
        if(this==FULL)return true;
        if(pieces.size()!=1)return false;
        Piece p=pieces.get(0);
        return p.kind==Kind.TEXT?NUMBER.matcher(p.text).matches():p.kind==Kind.CHOICE&&p.any.stream().allMatch(Shape::full);
    }
    private static final java.util.regex.Pattern NUMBER=java.util.regex.Pattern.compile("\\d+");
    /** It can be any name at all. */
    boolean all(){return pieces.size()==1&&pieces.get(0)==ANY;}
    /** The letters that every such name starts with, and those that it ends with. */
    String head(){return pieces.isEmpty()||pieces.get(0).kind!=Kind.TEXT?"":pieces.get(0).text;}
    String tail(){Piece p=last();return p==null||p.kind!=Kind.TEXT?"":p.text;}
    boolean matches(String s){
        // A variable name has at most 32 letters. When in doubt, it can be the one.
        int n=s.length();return n>62||s.startsWith(head())&&s.endsWith(tail())&&(run(s,1)>>>n&1)!=0;
    }
    private long run(String s,long at){
        int n=s.length();long full=(2L<<n)-1;
        for(Piece p:pieces){
            if(at==0)return 0;
            long next=0;
            switch(p.kind){
                case ANY:next=full&-Long.lowestOneBit(at);break;
                case ONE:next=full&at<<1;break;
                case CHOICE:for(Shape x:p.any)next|=x.run(s,at);break;
                default:
                    for(long left=at;left!=0;left&=left-1){
                        int i=Long.numberOfTrailingZeros(left);
                        if(p.kind==Kind.TEXT){if(s.startsWith(p.text,i))next|=1L<<i+p.text.length();}
                        else while(i<n&&(Character.isDigit(s.charAt(i))||s.charAt(i)=='.'))next|=1L<<++i;
                    }
            }
            at=next;
        }
        return at;
    }
    /** Two shapes with the same text stand for the same names. */
    @Override public String toString(){
        StringBuilder out=new StringBuilder();
        for(Piece p:pieces)out.append(p.kind==Kind.CHOICE?p.any.toString():p.text);
        return out.toString();
    }
}
