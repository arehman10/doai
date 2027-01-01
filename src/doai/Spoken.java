package doai;

import java.util.*;
import java.util.regex.*;

/**
 * What date(), monthly() or clock() makes of a text that the do-file puts together itself, as in
 * date(string(year)+"-"+string(month)+"-"+string(day), "YMD"). Each part is held against its letter in the mask,
 * so a month in the place of the day, a part too many or a 13th month counts, and a complete date does not.
 */
final class Spoken {
    private Spoken(){}
    /** A piece of the text: words that stand in the do-file, a number, or a text that nobody can see here. */
    static final class Piece {
        final String words;final Range number;final int width,level;final boolean data,drawn;
        private Piece(String words,Range number,int width,int level,boolean data,boolean drawn){this.words=words;this.number=number;this.width=width;this.level=level;this.data=data;this.drawn=drawn;}
        static Piece words(String w){return new Piece(w,null,0,Range.NEVER,false,false);}
        /** A number with this many digits at least. data: it comes with the data, so its limits say little about what is in there. */
        static Piece number(Range r,int width,boolean data,boolean drawn){return new Piece(null,r,width,r.empty()?Range.OPEN:r.miss,data,drawn);}
        static Piece unseen(int level){return new Piece(null,null,0,level,false,false);}
        /** The largest whole number in it. */
        double top(){return number.below?Math.ceil(number.hi)-1:Math.floor(number.hi);}
        boolean hidden(){return words==null&&number==null;}
    }
    /** Digits or letters without a gap. */
    private static final class Part {
        final boolean digits;final List<Piece> of=new ArrayList<>();
        Part(boolean digits){this.digits=digits;}
        void add(char c){int k=of.size()-1;if(k>=0&&of.get(k).words!=null)of.set(k,Piece.words(of.get(k).words+c));else of.add(Piece.words(""+c));}
        String fixed(){return of.size()==1?of.get(0).words:null;}
        Piece number(){return of.size()==1&&of.get(0).number!=null?of.get(0):null;}
    }
    private static final Pattern LETTER=Pattern.compile("\\d\\dY|[YMDQHWhms#]");
    private static final String[] MONTHS={"january","february","march","april","may","june","july","august","september","october","november","december"};
    private static final int[] DAYS={31,28,31,30,31,30,31,31,30,31,30,31};
    /** How certain it is that this gives a date, in the levels of Range. */
    static int level(String f,List<Piece> pieces,String mask,boolean late){
        int worst=Range.VOID;boolean hidden=false;
        for(Piece x:pieces){worst=Math.max(worst,x.level);hidden|=x.hidden();}
        if(worst==Range.OPEN)return worst;
        List<String> k=mask==null?null:letters(mask);if(k!=null&&!suits(f,k))return Range.OPEN;
        if(hidden||k==null)return Math.max(worst,Range.RARE);
        boolean day=f.equals("date")||f.equals("daily")||f.equalsIgnoreCase("clock");
        List<Part> l=parts(pieces);
        // The m in 2014m3 is no part of its own.
        if(!day)for(int i=l.size()-1;i>0;i--){String w=l.get(i).fixed();if(!l.get(i).digits&&w!=null&&w.length()==1&&Character.toLowerCase(w.charAt(0))==f.charAt(0))l.remove(i);}
        if(l.size()<k.size()&&day&&!(l=split(l,k)).isEmpty()&&l.get(0)==WHOLE)return Math.max(worst,Range.RARE);
        if(l.size()!=k.size())return Range.OPEN;
        Part month=null,date=null;
        for(int i=0;i<k.size();i++){
            String z=k.get(i);if(z.equals("#"))continue;Part x=l.get(i);if(z.equals("M"))month=x;if(z.equals("D"))date=x;
            worst=Math.max(worst,fits(z,x,day,late));if(worst==Range.OPEN)return worst;
        }
        return date==null?worst:Math.max(worst,within(date,month));
    }
    /** monthly() takes a year and a month and nothing else, so monthly(s, "YMD") has no result for any text. */
    private static boolean suits(String f,List<String> k){
        String z=f.equals("monthly")?"M":f.equals("quarterly")?"Q":f.equals("weekly")?"W":f.equals("halfyearly")?"H":f.equals("yearly")?"":null;if(z==null)return true;
        int years=0,other=0;for(String x:k)if(x.endsWith("Y"))years++;else if(x.equals(z))other++;else return false;return years==1&&other==z.length();
    }
    private static List<String> letters(String mask){
        List<String> k=new ArrayList<>();int end=0;Matcher m=LETTER.matcher(mask);
        while(m.find()){if(!mask.substring(end,m.start()).isBlank())return null;end=m.end();k.add(m.group());}
        return k.isEmpty()||!mask.substring(end).isBlank()?null:k;
    }
    private static List<Part> parts(List<Piece> pieces){
        List<Part> l=new ArrayList<>();Part now=null;
        for(Piece x:pieces){
            if(x.number!=null){if(now==null||!now.digits)l.add(now=new Part(true));now.of.add(x);continue;}
            for(int i=0;i<x.words.length();i++){
                char c=x.words.charAt(i);boolean digit=Character.isDigit(c);
                if(!digit&&!Character.isLetter(c)){now=null;continue;}
                if(now==null||now.digits!=digit)l.add(now=new Part(digit));now.add(c);
            }
        }
        return l;
    }
    /** A date in one number of the data, such as 20140305. */
    private static final Part WHOLE=new Part(true);
    /** 20140305 holds three parts: four digits for the year, two for the month and two for the day. */
    private static List<Part> split(List<Part> l,List<String> k){
        for(int i=0;i<l.size()&&l.size()+2==k.size()&&i+3<=k.size();i++){
            List<String> three=k.subList(i,i+3);if(!l.get(i).digits||!three.contains("Y")||!three.contains("M")||!three.contains("D"))continue;
            Piece one=l.get(i).number();if(one!=null)return one.data||month(one.number)?List.of(WHOLE):l;
            List<Part> out=new ArrayList<>(l.subList(0,i));List<Piece> rest=new ArrayList<>(l.get(i).of);
            for(int j=0;j<3;j++){
                if(rest.isEmpty())return l;int size=three.get(j).equals("Y")?4:2;Part x=new Part(true);Piece p=rest.remove(0);
                if(p.words!=null){if(p.words.length()<size&&!(j==2&&rest.isEmpty()))return l;int cut=Math.min(size,p.words.length());for(char c:p.words.substring(0,cut).toCharArray())x.add(c);if(cut<p.words.length())rest.add(0,Piece.words(p.words.substring(cut)));}
                // Without a format the 3rd of March has fewer digits than the 12th. Only at the end of the text does that not matter.
                else{if(p.width!=size&&!(size==4&&p.width<4)&&!(j==2&&rest.isEmpty()&&three.get(0).equals("Y")&&p.width<2))return l;x.of.add(p);}
                out.add(x);
            }
            if(!rest.isEmpty())return l;
            out.addAll(l.subList(i+1,l.size()));return out;
        }
        return l;
    }
    /** From 20200101 to 20200128. */
    private static boolean month(Range r){
        if(!r.bounded()||!r.whole||Math.floor(r.lo/100)!=Math.floor(r.hi/100))return false;int m=(int)(r.lo/100%100),y=(int)(r.lo/10000);
        return y>=1000&&y<=9999&&m>=1&&m<=12&&r.lo%100>=1&&r.hi%100<=DAYS[m-1];
    }
    private static int fits(String z,Part x,boolean day,boolean late){
        boolean year=z.endsWith("Y"),short2=year&&(z.length()>1||late);
        double lo="hms".contains(z)?0:year?100:1,hi=year?9999:z.equals("M")?12:z.equals("D")?31:z.equals("Q")?4:z.equals("H")?2:z.equals("W")?52:z.equals("h")?23:59;
        String w=x.fixed();
        if(!x.digits)return z.equals("M")&&w!=null&&named(w)>0?Range.VOID:Range.OPEN;
        if(w!=null){if(w.length()>4)return Range.OPEN;int v=Integer.parseInt(w);return v>=lo&&v<=hi&&(year||w.length()<=2||!day)||short2&&w.length()==2?Range.VOID:Range.OPEN;}
        Piece p=x.number();
        if(p==null){
            if(x.of.size()!=2||x.of.get(0).words==null||x.of.get(1).number==null)return Range.OPEN;String lead=x.of.get(0).words;p=x.of.get(1);
            // "20"+string(yy) is a year for every yy from 0 to 99.
            if(year)return lead.length()==2&&!lead.startsWith("0")?held(p,0,99):Range.OPEN;
            // date() does not read "2014-012-05", and monthly() reads "2014m012".
            if(!lead.matches("0+"))return Range.OPEN;if(!day)return held(p,lo,hi);
            return lead.length()==1&&p.number.lo>=lo&&p.top()<=9?held(p,lo,9):Range.OPEN;
        }
        if(short2&&p.number.hi<1000)return p.width==2?held(p,0,99):held(p,10,999);
        return held(p,lo,hi);
    }
    private static int held(Piece p,double lo,double hi){
        Range r=p.number;if(r.hi<lo||r.lo>hi)return Range.OPEN;
        // A draw such as 12*runiform() is no whole number. Other numbers most likely are.
        if(r.lo>=lo&&p.top()<=hi)return !r.whole&&p.drawn?Range.OPEN:!r.whole||r.lent()?Range.RARE:Range.VOID;
        return p.data?Range.RARE:Range.OPEN;
    }
    /** Jan, Sept and january are months, and Febuary is none. */
    static int named(String w){
        String x=w.toLowerCase(Locale.ROOT);if(x.length()>=3)for(int i=0;i<12;i++)if(MONTHS[i].startsWith(x))return i+1;return 0;
    }
    /** The 31st of a month that has 30 days. */
    private static int within(Part day,Part month){
        String w=day.fixed();Piece p=w==null?day.of.get(day.of.size()-1):null;double top=w!=null?Integer.parseInt(w):p.top();if(top<=28||month==null)return Range.VOID;
        String m=month.fixed();double lo=1,hi=12;
        if(m!=null)lo=hi=month.digits?Integer.parseInt(m):named(m);else{Range r=month.of.get(month.of.size()-1).number;lo=Math.max(lo,r.lo);hi=Math.min(hi,r.hi);}
        boolean fine=true;for(int k=(int)Math.ceil(lo);k<=hi;k++)fine&=top<=DAYS[k-1];
        return fine?Range.VOID:p!=null&&p.data?Range.RARE:Range.OPEN;
    }
}
