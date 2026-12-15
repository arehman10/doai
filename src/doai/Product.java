package doai;

import java.util.*;

/** A conservative grammar for sums of products. Reject functions, macros, and ambiguous expressions. */
final class Product {
    final List<String> top=new ArrayList<>(),bottom=new ArrayList<>();
    double factor=1;
    void append(Product b,boolean invert){
        top.addAll(invert?b.bottom:b.top);
        bottom.addAll(invert?b.top:b.bottom);
        factor=invert?factor/b.factor:factor*b.factor;
    }
    boolean scaled(double n){return Math.abs(factor-n)<=1e-12;}
    boolean ratio(){return top.size()==1&&bottom.size()==1;}
    boolean pair(){return top.size()==2&&bottom.isEmpty();}
    private static final class Parser {
        final String text;
        int i;
        Parser(String s){text=s;}
        char at(){return i<text.length()?text.charAt(i):'\0';}
        boolean eat(char c){if(at()!=c)return false;i++;return true;}
        void space(){while(Character.isWhitespace(at()))i++;}
        Product term(int depth){
            if(depth>12)return null;
            Product result=new Product();boolean divide=false;
            while(true){
                space();
                if(eat('(')){
                    Product grouped=term(depth+1);
                    if(grouped==null||!eat(')'))return null;
                    result.append(grouped,divide);
                }else{
                    int from=i;char c=at();
                    if(Character.isLetter(c)||c=='_'){
                        while(Character.isLetterOrDigit(at())||at()=='_')i++;
                        if(i-from>128)return null;
                        (divide?result.bottom:result.top).add(text.substring(from,i));
                    }else{
                        if(c!='.'&&!Character.isDigit(c))return null;
                        while(Character.isDigit(at()))i++;
                        if(eat('.'))while(Character.isDigit(at()))i++;
                        double n;
                        try{n=Double.parseDouble(text.substring(from,i));}catch(NumberFormatException e){return null;}
                        if(n<=0||!Double.isFinite(n))return null;
                        result.factor=divide?result.factor/n:result.factor*n;
                    }
                }
                if(result.top.size()+result.bottom.size()>12||!Double.isFinite(result.factor))return null;
                space();
                if(eat('/'))divide=true;else if(eat('*'))divide=false;else break;
            }
            return result;
        }
    }
    static List<Product> parse(String expression){
        if(expression.length()>1536)return List.of();
        Parser parser=new Parser(expression);
        List<Product> sum=new ArrayList<>();
        do{
            Product t=parser.term(0);
            if(t==null||sum.size()>40)return List.of();
            sum.add(t);
        }while(parser.eat('+'));
        return parser.i==expression.length()?sum:List.of();
    }
}
