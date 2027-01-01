package doai;

/**
 * The numbers that a variable can hold: from the lowest to the highest, and whether it can be missing.
 * Every calculation errs on the wide side. A range that is too wide costs a repeated warning, one that is
 * too narrow could hide a real problem.
 */
final class Range {
    static final double INF=Double.POSITIVE_INFINITY;
    // Inclusive double inputs that survive generate float and recast float, force.
    // The upper midpoint rounds to a dot. The last negative input rounds to -2^127.
    static final double FLOAT_INPUT_MIN=Math.nextUp(-0x1p127),FLOAT_INPUT_MAX=Math.nextDown(0x1.ffffffp126);
    /** Never missing. Only missing when the data as a whole hold nothing to work with, such as one observation for a standard deviation. Only missing where a calculation has no result, such as a division by zero, and nothing points to one. Possibly missing. */
    static final int NEVER=0,VOID=1,RARE=2,OPEN=3;
    final double lo,hi;
    /** The lowest or the highest number itself is left out. */
    final boolean above,below;
    /** Whole numbers only. */
    final boolean whole;
    /** Drawn from a continuous distribution, so no single number is ever hit, zero included. */
    final boolean smooth;
    /** Each observation has a draw of its own from a continuous distribution, so no two of them hold the same number. */
    final boolean own;
    private final boolean filled;
    final int miss;
    /** At least this share of the observations holds each whole number of the range. 0 when nobody knows. For a smooth range, 1 says that it is uniform. */
    final double share;
    static final Range ANY=new Range(-INF,INF,false,false,false,false,false,OPEN,0),KNOWN=ANY.miss(NEVER),ROW=of(1,INF).wholes(),BIT=of(0,1).wholes(),PLUS=new Range(0,INF,true,false,false,false,true,NEVER,0);
    /** A missing value and nothing else. */
    static final Range NONE=new Range(1,0,false,false,false,false,false,OPEN,0);

    private Range(double lo,double hi,boolean above,boolean below,boolean whole,boolean smooth,boolean filled,int miss,double share){this(lo,hi,above,below,whole,smooth,filled,miss,share,false);}
    private Range(double lo,double hi,boolean above,boolean below,boolean whole,boolean smooth,boolean filled,int miss,double share,boolean own){
        if(whole&&lo<=hi){
            if(!Double.isInfinite(lo)){double x=Math.ceil(lo);lo=above&&x==lo?x+1:x;above=false;}
            if(!Double.isInfinite(hi)){double x=Math.floor(hi);hi=below&&x==hi?x-1:x;below=false;}
            if(filled){if(lo==0)lo=1;if(hi==0)hi=-1;}
        }
        if(filled&&!whole){if(lo==0)above=true;if(hi==0)below=true;}
        // -0.0 and 0.0 are the same number.
        this.lo=lo+0.;this.hi=hi+0.;this.above=above;this.below=below;this.whole=whole;this.smooth=smooth&&!whole;this.filled=filled;this.miss=miss;this.share=whole||smooth?share:0;this.own=own&&!whole;
    }
    /** The number counts as other than 0, and yet it is 0 when there is nothing to work with, such as the standard error of a variable
     * that Stata leaves out of a model. The level says how rarely that is. A division by it is missing then. */
    private int nil;
    /** The limits are those of a data set that comes with Stata. The do-file itself says nothing about the sign, so ln() of it can be missing. */
    private static final int LENT=8;
    /** Each text has a number of its own here: "low" is one number and "high" another. Nobody calculates with them. */
    private static final int TEXT=16;
    /** gen byte n = kids: the limits are those of the byte. The do-file does not say that any number comes near them, so n+1 is no proof of a number that does not fit. */
    private static final int BOUND=32,MARKS=LENT|TEXT|BOUND;
    boolean boxed(){return (nil&BOUND)!=0;}
    Range boxed(boolean on){return on==boxed()?this:new Range(lo,hi,above,below,whole,smooth,filled,miss,share,own).as(on?nil|BOUND:nil&~BOUND);}
    boolean text(){return (nil&TEXT)!=0;}
    /** Some text that is not empty. */
    static final Range WORDS=new Range(-INF,INF,false,false,false,false,false,NEVER,0,false).as(TEXT);
    static Range text(double code){return at(code).as(TEXT);}
    int nil(){return nil&7;}
    Range nil(int level){return level==(nil&7)?this:new Range(lo,hi,above,below,whole,smooth,filled,miss,share,own).as(level|nil&MARKS);}
    private Range as(int level){nil=level;return this;}
    private static int both(int a,int b){return Math.max(a&7,b&7)|(a|b)&(LENT|BOUND)|a&b&TEXT;}
    boolean lent(){return (nil&LENT)!=0;}
    Range lent(boolean on){return on==lent()?this:new Range(lo,hi,above,below,whole,smooth,filled,miss,share,own).as(on?nil|LENT:nil&~LENT);}
    /** This is not 0 for sure. */
    boolean sure(){return nonzero()&&nil()==NEVER;}
    static Range of(double lo,double hi){return new Range(lo,hi,false,false,false,false,false,NEVER,0);}
    static Range at(double x){return new Range(x,x,false,false,x==Math.rint(x)&&!Double.isInfinite(x),false,x!=0,NEVER,0);}
    static Range between(double lo,double hi){return new Range(lo,hi,true,true,false,true,false,NEVER,0);}
    Range miss(int level){return level==miss?this:new Range(lo,hi,above,below,whole,smooth,filled,level,share,own).as(nil);}
    Range own(boolean on){return on==own?this:new Range(lo,hi,above,below,whole,smooth,filled,miss,share,on).as(nil);}
    Range open(int level){return level>miss?miss(level):this;}
    Range wholes(){return new Range(lo,hi,above,below,true,false,filled,miss,share).as(nil);}
    Range smooth(boolean on){return on==smooth&&!(own&&!on)?this:new Range(lo,hi,above,below,whole,on,filled,miss,share,own&&on).as(nil);}
    Range share(double x){return new Range(lo,hi,above,below,whole,smooth,filled,miss,x,own).as(nil);}
    Range filled(boolean on){return new Range(lo,hi,above,below,whole,smooth,on,miss,share,own).as(nil&MARKS);}
    /** The same numbers without what is known about how they are spread. */
    Range plain(){return new Range(lo,hi,above,below,whole,false,nonzero(),miss,0).as(nil);}
    /** No number at all is left. */
    boolean empty(){return lo>hi||lo==hi&&(above||below);}
    boolean point(){return lo==hi&&!above&&!below;}
    boolean nonzero(){return empty()||filled||smooth||lo>0||hi<0||lo==0&&above||hi==0&&below;}
    boolean positive(){return empty()||lo>0||lo==0&&above;}
    boolean negative(){return empty()||hi<0||hi==0&&below;}
    boolean bounded(){return !Double.isInfinite(lo)&&!Double.isInfinite(hi);}
    /** How many whole numbers there are. */
    double count(){return empty()?0:whole&&bounded()?hi-lo+1:INF;}
    Range hull(Range x){
        int m=Math.max(miss,x.miss);
        if(empty())return x.miss(m);if(x.empty())return miss(m);
        if(text()!=x.text())return ANY.miss(m);
        double a=Math.min(lo,x.lo),b=Math.max(hi,x.hi);
        return new Range(a,b,(lo>a||above)&&(x.lo>a||x.above),(hi<b||below)&&(x.hi<b||x.below),whole&&x.whole,smooth&&x.smooth,nonzero()&&x.nonzero(),m,same(x)?Math.min(share,x.share):0,own&&x.own).as(both(nil,x.nil));
    }
    boolean same(Range x){return lo==x.lo&&hi==x.hi&&above==x.above&&below==x.below&&whole==x.whole;}
    boolean equal(Range x){return same(x)&&miss==x.miss&&smooth==x.smooth&&own==x.own&&nonzero()==x.nonzero()&&share==x.share&&nil==x.nil;}
    /** Every number of this range lies in the other one. */
    boolean within(Range x){
        return empty()||(lo>x.lo||lo==x.lo&&(!x.above||above))&&(hi<x.hi||hi==x.hi&&(!x.below||below))&&(!x.whole||whole)&&(!x.smooth||smooth)&&(!x.nonzero()||nonzero()&&nil()<=x.nil());
    }
    Range from(double x,boolean out){
        boolean no=x>0||x==0&&out;
        if(x<lo||x==lo&&(above||!out))return no?nil(NEVER).lent(false):this;
        return new Range(x,hi,out,below,whole,smooth,filled,miss,0,own).as(no?nil&TEXT:nil);
    }
    Range to(double x,boolean out){
        boolean no=x<0||x==0&&out;
        if(x>hi||x==hi&&(below||!out))return no?nil(NEVER).lent(false):this;
        return new Range(lo,x,above,out,whole,smooth,filled,miss,0,own).as(no?nil&TEXT:nil);
    }
    /** 0 is one of the numbers after all. */
    Range close(){
        // A whole number other than 0 starts at 1.
        boolean low=lo==0&&above||whole&&filled&&lo==1,high=hi==0&&below||whole&&filled&&hi==-1;
        return low||high?new Range(low?0:lo,high?0:hi,above&&lo!=0,below&&hi!=0,whole,false,false,miss,0).as(nil&MARKS):this;
    }
    /** What is left without one number. */
    Range without(double x){
        if(empty())return this;
        Range r=x==0?filled(true):this;
        if(r.lo==x)r=r.from(x,true);if(r.hi==x)r=r.to(x,true);
        return r;
    }
    Range meet(Range x){
        if(x.text()&&!text())return empty()?this:x.meet(this).miss(miss);
        Range r=from(x.lo,x.above).to(x.hi,x.below);if(x.whole&&!r.whole)r=r.wholes();if(x.nonzero()&&!r.nonzero())r=r.filled(true);
        boolean sign=lent()&&x.lent()||lent()&&!x.positive()&&!x.negative()||x.lent()&&!positive()&&!negative();
        return r.nil(sure()||x.sure()||r.lo>0||r.hi<0?NEVER:nonzero()?x.nonzero()?Math.min(nil(),x.nil()):nil():x.nonzero()?x.nil():NEVER).lent(sign);
    }
    /** A result that is too large for a number is missing. */
    private static Range make(double lo,double hi,boolean above,boolean below,boolean whole,boolean smooth,boolean filled,int miss,double share){
        if(Double.isNaN(lo))lo=-INF;if(Double.isNaN(hi))hi=INF;
        if(!Double.isInfinite(hi)&&hi>8.9e307||!Double.isInfinite(lo)&&lo< -8.9e307)miss=OPEN;
        return new Range(lo,hi,above&&!Double.isInfinite(lo),below&&!Double.isInfinite(hi),whole,smooth,filled,miss,share);
    }
    private static int worse(Range a,Range b){return Math.max(a.miss,b.miss);}
    Range negate(){return empty()?this:new Range(-hi,-lo,below,above,whole,smooth,filled,miss,share,own).as(nil);}
    Range plus(Range x){
        if(empty()||x.empty())return NONE;
        boolean shift=x.point()||point();
        // A sum of two such numbers is 0 when both are.
        return make(lo+x.lo,hi+x.hi,above||x.above,below||x.below,whole&&x.whole,smooth||x.smooth,false,worse(this,x),shift?Math.max(share,x.share):0).own(own||x.own).nil(lo+x.lo>0||hi+x.hi<0?NEVER:Math.max(nil(),x.nil())).lent(lent()||x.lent()).boxed(boxed()||x.boxed());
    }
    private static double times(double a,double b){return a==0||b==0?0:a*b;}
    Range times(Range x){
        if(empty()||x.empty())return NONE;
        double a=times(lo,x.lo),b=times(lo,x.hi),c=times(hi,x.lo),d=times(hi,x.hi),low=Math.min(Math.min(a,b),Math.min(c,d)),high=Math.max(Math.max(a,b),Math.max(c,d));
        boolean full=nonzero()&&x.nonzero(),up=positive()&&x.positive()||negative()&&x.negative(),down=positive()&&x.negative()||negative()&&x.positive();
        if(up&&low<0)low=0;if(down&&high>0)high=0;
        // An end is only reached when both numbers reach theirs.
        boolean out=up&&low==0,over=down&&high==0;
        if(x.point()||point()){Range r=x.point()?this:x;double k=x.point()?x.lo:lo;if(k>0){out|=r.above;over|=r.below;}else if(k<0){out|=r.below;over|=r.above;}}
        else if(lo>=0&&x.lo>=0){out|=low>0&&(above||x.above);over|=high>0&&(below||x.below);}
        return make(low,high,out,over,whole&&x.whole,smooth&&x.nonzero()||x.smooth&&nonzero(),full,worse(this,x),x.point()&&x.nonzero()||point()&&nonzero()?Math.max(share,x.share):0).own(own&&x.nonzero()||x.own&&nonzero()).nil(Math.max(nil(),x.nil())).lent(lent()||x.lent()).boxed(boxed()||x.boxed());
    }
    Range over(Range x){
        if(empty()||x.empty())return NONE;
        int m=Math.max(worse(this,x),x.nil());
        // With a zero in reach the result can be missing. Where nothing is known about the size, nothing points to a zero either.
        if(!x.nonzero())m=Math.max(m,x.bounded()||x.whole||x.lo==0||x.hi==0?OPEN:RARE);
        boolean full=nonzero(),up=positive()&&x.positive()||negative()&&x.negative(),down=positive()&&x.negative()||negative()&&x.positive(),smooth=this.smooth||x.smooth&&full;
        if(x.lo>0||x.hi<0){
            Range r=new Range(1/x.hi,1/x.lo,x.below||Double.isInfinite(x.hi),x.above||Double.isInfinite(x.lo),false,x.smooth,true,x.miss,0),y=times(r);
            return make(y.lo,y.hi,y.above,y.below,whole&&x.point()&&Math.abs(x.lo)==1,smooth,full,m,0).own(own||x.own&&full).nil(nil()).lent(lent()||x.lent()).boxed(boxed()||x.boxed());
        }
        // Close to zero the result has no limit.
        boolean low=(lo>=0)&&x.lo>=0||hi<=0&&x.hi<=0,high=lo>=0&&x.hi<=0||hi<=0&&x.lo>=0;
        return make(low?0:-INF,high?0:INF,up,down,false,smooth,full,m,0).own(own||x.own&&full).nil(nil()).lent(lent()||x.lent()).boxed(boxed()||x.boxed());
    }
    interface Step {double at(double x);}
    /** A function that never falls. */
    Range rising(Step f,boolean kept){
        if(empty())return this;
        double a=f.at(lo),b=f.at(hi);
        // normal(-2005) is 0 on a computer, so the end belongs to the range where the function is that flat.
        boolean low=!Double.isInfinite(lo)&&f.at(lo+Math.max(1e-9,Math.abs(lo)*1e-9))>a,high=!Double.isInfinite(hi)&&f.at(hi-Math.max(1e-9,Math.abs(hi)*1e-9))<b;
        boolean up=above&&kept&&(Double.isInfinite(a)||low),down=below&&kept&&(Double.isInfinite(b)||high);
        // Where the function is flat, many observations share one number.
        kept&=(low||Double.isInfinite(lo)||Double.isInfinite(a))&&(high||Double.isInfinite(hi)||Double.isInfinite(b));
        return make(a,b,up,down,false,smooth&&kept,false,miss,0).own(own&&kept).nil(nil()>0&&f.at(0)==0?nil():NEVER).lent(lent()&&f.at(0)==0).boxed(boxed());
    }
    /** int(), floor(), ceil(): each number still has a share when the steps are as wide as each other. */
    Range steps(Step f,boolean spread){
        if(empty())return this;
        double a=f.at(above&&f.at(lo)==lo?Math.nextUp(lo):lo),b=f.at(below&&f.at(hi)==hi?Math.nextDown(hi):hi);
        Range r=make(a,b,false,false,true,false,false,miss,0).lent(lent()).boxed(boxed());
        return spread&&r.count()<=200?r.share(1/r.count()):r;
    }
    Range abs(){
        if(empty()||lo>=0)return this;
        if(hi<=0)return negate();
        double top=Math.max(-lo,hi);
        return make(0,top,nonzero(),(top==-lo?above:true)&&(top==hi?below:true),whole,smooth,nonzero(),miss,0).own(own).as(nil&(7|BOUND));
    }
    // float(x) has the positive midpoint as its cutoff on both sides.
    static double floatValue(double x){return Math.abs(x)>FLOAT_INPUT_MAX?Double.NaN:(double)(float)x;}
    /** Round surviving numbers once. An overflow adds a plain missing value. */
    Range asFloat(double minimum){
        if(text()||empty()||!bounded())return this;
        double a=above&&lo<minimum?Math.nextUp(lo):lo;
        double b=below&&hi>FLOAT_INPUT_MAX?Math.nextDown(hi):hi;
        if(a>FLOAT_INPUT_MAX||b<minimum)return NONE;
        boolean lost=a<minimum||b>FLOAT_INPUT_MAX;
        double low=(float)Math.max(a,minimum),high=(float)Math.min(b,FLOAT_INPUT_MAX);
        if(!lost&&a==lo&&b==hi&&low==lo&&high==hi)return this;
        Range r=new Range(low,high,above&&lo>=minimum,below&&hi<=FLOAT_INPUT_MAX,whole,smooth,
            filled||nonzero(),lost?OPEN:miss,share,own).as(nil);
        // exp(-200) is no 0, but as a float it is.
        return lo>0&&low==0||hi<0&&high==0?r.nil(OPEN):r;
    }
    /** What a variable of this storage type can hold. A value outside becomes missing. */
    Range stored(String type){
        double top;if(text())return this;
        if(type.equals("float"))return asFloat(FLOAT_INPUT_MIN);
        switch(type){
            case "byte":top=100;break;case "int":top=32740;break;case "long":top=2147483620;break;case "double":return this;default:top=FLOAT_INPUT_MAX;
        }
        Range r=top<1e30&&!whole?new Range(lo<0?Math.ceil(lo):Math.floor(lo),hi<0?Math.ceil(hi):Math.floor(hi),false,false,true,false,false,miss,0).as(nil&(LENT|BOUND)):this;
        if(empty())return r;
        double far=Math.max(Math.abs(r.lo),Math.abs(r.hi));
        if(Double.isInfinite(far))return top<1e30?r.open(RARE):r;
        // A byte goes from -127 to 100, an int from -32767 to 32740, and a long from -2147483647 to 2147483620.
        return r.hi>top||r.lo<-(top<1e30?top+27:top)?r.open((nil&BOUND)!=0&&top<1e30?RARE:OPEN):r;
    }
    /** The limit itself is a number of this range after all, once a float has rounded one beside it. */
    Range reaches(boolean low,boolean high){return !low&&!high?this:new Range(lo,hi,above&&!low,below&&!high,whole,false,filled&&!(low&&lo==0||high&&hi==0),miss,0).as(nil);}
    /** gen byte y = year: no number from 2001 to 2020 fits, so nothing is left. */
    boolean outside(String type){
        double top=type==null?0:type.equalsIgnoreCase("byte")?100:type.equalsIgnoreCase("int")?32740:0;
        return top>0&&!empty()&&!text()&&(lo>top||hi<-top-27);
    }
    @Override public String toString(){return (above?"(":"[")+lo+","+hi+(below?")":"]")+(whole?"w":"")+(smooth?"s":"")+(own?"o":"")+(filled?"f":"")+(nil>0?"0?"+nil:"")+" miss"+miss+(share>0?" share"+share:"");}
}
