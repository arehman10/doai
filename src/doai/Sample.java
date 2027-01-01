package doai;

import java.time.LocalDate;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import doai.Expression.Kind;

/**
 * A few random copies of the data that a do-file makes up itself, with runiform(), rnormal() and the like.
 * Range says what is certain. Some questions are about chance: does each of 40 schools have a pupil without treatment, can a year be without rain?
 * These are answered here: the data are drawn several times, and the answer leaves a wide margin below what was seen.
 * Data that come from a file are never drawn, so nothing is said about them. Nothing is worked out before somebody asks.
 */
final class Sample {
    /** These numbers cannot be drawn. */
    private static final class Unknown extends RuntimeException{private static final long serialVersionUID=1;Unknown(){super(null,null,false,false);}}
    final int reps;private final int top=20000;private int left;private long held;
    /** What holds numbers now. The list alone does not keep a column: once the do-file leaves the data, everything that was drawn for them can go. */
    private final List<java.lang.ref.WeakReference<Column>> full=new ArrayList<>();private final List<java.lang.ref.WeakReference<Rows>> used=new ArrayList<>();
    private final Map<String,Integer> made=new HashMap<>();
    /** The number of copies and of columns depends on the text of the do-file alone, so that the same text always gets the same answers. */
    Sample(double most,int lines){
        most=Math.max(500,Math.min(most,top));reps=(int)Math.max(6,Math.min(16,8e6/(most*Math.max(lines,40))));left=(int)Math.min(6000,24e6/(reps*most));
    }

    // ---- rows and columns ----
    interface Layout {int[][] make();}
    /** The rows of all copies, one copy after the other. from says where each row stood before, or -1 for a new one. */
    final class Rows {
        final Rows above;final long id;final boolean chance;private Layout how;private int[] start,from,low;private boolean listed;
        /** Only the rows where this holds were kept. */
        private Column keep;
        private final Map<Column,double[]> moved=new IdentityHashMap<>();private final Map<Long,int[][]> groups=new HashMap<>();private final Map<Long,double[]> steps=new HashMap<>();
        /** The values of a column with few of them, such as the years. */
        double[] steps(Column c){
            if(forced(c))throw new Unknown();double[] all=steps.get(c.id);if(all!=null)return all;double[] a=get(c);
            TreeSet<Double> q=new TreeSet<>();double last=Double.NaN;for(double x:a){if(x==last||Double.isNaN(x))continue;last=x;if(q.add(x)&&q.size()>40)throw new Unknown();}
            all=new double[q.size()];int i=0;for(double x:q)all[i++]=x;steps.put(c.id,all);return all;
        }
        /** Which rows there are depends on chance, and not only their order: bys region puts the rows of a region in any order. */
        private boolean bylot;
        Rows(Rows above,long id,boolean chance,Layout how){this.above=above;this.id=id;this.chance=chance;this.how=how;bylot=chance;}
        private Rows bylot(boolean own){bylot=own||above!=null&&above.bylot;return this;}
        private void make(){
            if(start!=null)return;
            Layout h=how;how=null;if(h==null)throw new Unknown();
            Force f=force;force=null;int[][] x;try{x=h.make();}finally{force=f;}for(int r=0;r<reps;r++)if(x[0][r+1]-x[0][r]>top)throw new Unknown();
            from=x[1];low=x.length>2?x[2]:null;start=x[0];
        }
        int[] start(){make();return start;}
        int size(){make();return start[reps];}
        /** A column as it stands in these rows. */
        double[] get(Column c){
            if(c==null)throw new Unknown();
            if(c.rows==this)return c.data();
            if(forced(c))return pick(c.data(),along(null,this,c.rows));
            double[] m=moved.get(c);if(m!=null)return m;
            if(above==null)throw new Unknown();
            make();int[] at=from;Rows r=above;
            for(;r!=null&&r!=c.rows;r=r.above){
                r.make();if(r.from==null||at==null)throw new Unknown();
                int[] z=new int[at.length];for(int i=0;i<z.length;i++)z[i]=at[i]<0?-1:r.from[at[i]];at=z;
            }
            if(r==null)throw new Unknown();
            m=pick(c.data(),at);moved.put(c,m);held+=m.length;if(!listed){listed=true;used.add(new java.lang.ref.WeakReference<>(this));}return m;
        }
        Sample sample(){return Sample.this;}
    }
    private static double[] pick(double[] a,int[] from){
        if(from==null)throw new Unknown();
        double[] m=new double[from.length];for(int i=0;i<m.length;i++)m[i]=from[i]<0?Double.NaN:a[from[i]];return m;
    }
    final class Column {
        final Rows rows;final long id;final boolean chance;private final Supplier<double[]> how;private double[] data;private boolean busy;
        /** The columns behind it, and whether this one can be missing in all rows at once. */
        private List<Column> behind=List.of();private BooleanSupplier sure;private boolean folded;private Boolean stated;private BooleanSupplier risk;private Boolean shaky;private List<Expression> said=List.of();
        /** All columns that this one is made of, the random numbers among them, whether this one is a random number itself, and for merge the other file with its column. */
        private List<Column> roots;private Set<Column> leaves;private boolean single;private Rows file;private Column part;
        /** gen d = _n <= _N/2 after a random sort counts the rows, and egen r = rank(u) compares them. Then the rows have no chances of their own. */
        private boolean placed,tied;
        Column(Rows rows,long id,boolean chance,Supplier<double[]> how){this.rows=rows;this.id=id;this.chance=chance;this.how=how;}
        /** Where this column is missing depends only on where parts are, and on the values of asks. Null: it can depend on every value. In its own condition nothing is drawn. */
        private List<Column> parts,asks;private boolean calm=true;
        private Column plain(List<Column> parts,List<Column> asks,Column... more){this.parts=parts;this.asks=new ArrayList<>(asks);for(Column x:more)if(x!=null)this.asks.add(x);return this;}
        private Column behind(List<Column> c){behind=c;return this;}
        private Column on(List<Column> a,Column... b){roots=new ArrayList<>(a);for(Column x:b)if(x!=null)roots.add(x);return this;}
        private Column said(Expression e,Expression where){said=where==null?List.of(e):List.of(e,where);return this;}
        double[] data(){
            if(forced(this)){
                double[] x=force.known.get(this);if(x!=null)return x;x=how.get();
                if(force.leaf==this&&force.only!=null)for(int i=0;i<x.length;i++)if(!force.only[i])x[i]=force.own[i];
                force.known.put(this,x);return x;
            }
            if(data!=null)return data;
            if(busy)throw new Unknown();
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            busy=true;double[] x=how.get();busy=false;data=x;full.add(new java.lang.ref.WeakReference<>(this));held+=x.length;return x;
        }
    }
    // ---- what no draw shows ----
    /** One of the random numbers comes out at the same place in all rows, or in some of them. Everything that is made of it is worked out again. */
    private static final class Force {
        final Column leaf;final double at;final boolean[] only;final double[] own;final Map<Column,double[]> known=new IdentityHashMap<>();
        Force(Column leaf,double at,boolean[] only,double[] own){this.leaf=leaf;this.at=at;this.only=only;this.own=own;}
    }
    private Force force;
    private boolean forced(Column c){return force!=null&&leaves(c).contains(force.leaf);}
    /** The random numbers that a column is made of. */
    private static Set<Column> leaves(Column c){
        if(c==null||!c.chance)return Set.of();if(c.leaves!=null)return c.leaves;c.leaves=Set.of();
        Set<Column> out=Collections.newSetFromMap(new IdentityHashMap<>());if(c.single)out.add(c);
        for(Column x:c.roots==null?c.behind:c.roots)if(out.size()<40)out.addAll(leaves(x));
        return c.leaves=out;
    }
    /** y = 2*u + e has a number in the same rows, whatever u is. So no place of u can take a group away, and nothing has to be tried. */
    private static boolean firm(Column c,Column l,int depth){
        if(c==null||!leaves(c).contains(l))return true;if(c.asks==null||depth>40)return false;
        for(Column a:c.asks)if(leaves(a).contains(l))return false;
        if(c==l)return c.calm;for(Column p:c.parts)if(!firm(p,l,depth+1))return false;return true;
    }
    private static final Set<String> NEVER_NONE=Set.of("runiform","uniform","runiformint","rnormal","rlogistic","rexponential","rpoisson","rbinomial","rchi2","rt","rgamma","rbeta"),SAME_ROWS=Set.of("abs","int","trunc","floor","ceil","round","sign","invlogit","normal","normalden","sin","cos","double","min","max","missing","mi","inlist","inrange");
    /** Is this a number as soon as all its variables are? */
    private static boolean plainly(Expression e){return plainly(e,false);}
    /** shown: the draws are there to be looked at, so they show a row that v1[_n-1] doesn't have, and that exp() of these numbers fits. */
    private static boolean plainly(Expression e,boolean shown){
        List<Expression> p=e.parts;
        switch(e.kind){
            case NUMBER:case NAME:case MISSING:return true;
            case SUM:case PRODUCT:case NEGATE:case NOT:case COMPARE:case AND:case OR:break;
            case UNKNOWN:return shown&&Rx.matches(e.text,"\\w+\\[(?:_n|_N|\\d+|_n *[-+] *\\d+)\\]");
            case QUOTIENT:return plainly(p.get(0),shown)&&p.get(1).kind==Kind.NUMBER&&Table.number(p.get(1))!=0;
            case POWER:return plainly(p.get(0),shown)&&p.get(1).kind==Kind.NUMBER&&Table.number(p.get(1))>=1&&Table.number(p.get(1))<=4&&Table.number(p.get(1))%1==0;
            case CALL:{
                if(e.text.equals("r"))return true;
                if(NEVER_NONE.contains(e.text)){for(int i=0;i<p.size();i++){Expression x=p.get(i);if(x.kind!=Kind.NUMBER&&!(e.text.equals("rnormal")&&i==0&&p.size()==2&&plainly(x,shown)))return false;}return true;}
                if(e.text.equals("mod"))return p.size()==2&&plainly(p.get(0),shown)&&p.get(1).kind==Kind.NUMBER&&Table.number(p.get(1))>0;
                if(!SAME_ROWS.contains(e.text)&&!(shown&&(e.text.equals("exp")||e.text.equals("float"))))return false;break;
            }
            default:return false;
        }
        for(Expression x:p)if(!plainly(x,shown))return false;return true;
    }
    private static boolean truth(Column x){if(x.said.isEmpty())return false;Expression e=x.said.get(0);return e.kind==Kind.COMPARE||e.kind==Kind.AND||e.kind==Kind.OR||e.kind==Kind.NOT||e.kind==Kind.CALL&&Set.of("missing","mi","inlist","inrange").contains(e.text);}
    /** For each of these rows, the row of the data above from which it comes. */
    private int[] along(int[] at,Rows d,Rows to){
        if(d==to)return at==null?count(d.size()):at;
        if(to==one){int[] s=d.start(),m=new int[d.size()];for(int r=0;r<reps;r++)Arrays.fill(m,s[r],s[r+1],r);return at==null?m:onto(m,at);}
        for(Rows r=d;r!=to;r=r.above){if(r==null||r==one)throw new Unknown();r.make();if(r.from==null)throw new Unknown();at=at==null?r.from:onto(r.from,at);if(r.above==null)throw new Unknown();}
        return at;
    }
    private static int[] count(int n){int[] m=new int[n];for(int i=0;i<n;i++)m[i]=i;return m;}
    private static int[] onto(int[] a,int[] at){int[] m=new int[at.length];for(int i=0;i<m.length;i++)m[i]=at[i]<0?-1:a[at[i]];return m;}
    /** For each of these rows, the row in which the random number l was drawn that c uses there. Null: nobody can say. */
    private int[] path(int[] at,Rows d,Column c,Column l,int depth){
        if(c==null||depth>40||!leaves(c).contains(l))return null;int[] m;try{m=along(at,d,c.rows);}catch(Unknown e){return null;}
        if(c==l)return m;if(c.file!=null&&leaves(c.part).contains(l)&&c.rows.low!=null)return path(onto(c.rows.low,m),c.file,c.part,l,depth+1);
        for(Column x:c.roots==null?c.behind:c.roots){int[] r=path(m,c.rows,x,l,depth+1);if(r!=null)return r;}
        return null;
    }
    private static final double[] PLACES={0,.001,.003,.006,.01,.02,.04,.07,.1,.15,.2,.3,.4,.5,.6,.7,.8,.85,.9,.93,.96,.98,.99,.994,.997,.999,1};
    /**
     * A school closes with a chance of 1 in 100, and then all its scores are missing. Most of the time, sixteen draws don't show that.
     * So a random number is set to the same place between 0 and 1 in all rows. When a group loses everything at such a place, this happens
     * with a chance of the length of all these places, to the power of the number of random numbers in the group. what as in clustered.
     */
    private boolean closed(Rows d,Column x,List<Column> by,Column where,int what){
        if(d==null||x==null||force!=null)return false;
        return ask(mix(mix(mix(74+what,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            Set<Column> all=Collections.newSetFromMap(new IdentityHashMap<>());all.addAll(leaves(x));all.addAll(leaves(where));List<Rows> cut=new ArrayList<>();
            for(Rows r=d;r!=null;r=r.above)if(r.keep!=null&&r.keep.chance){cut.add(r);all.addAll(leaves(r.keep));}
            // bys treat: egen t = total(w): the draws say who is treated, and only the other random numbers are moved.
            for(Column b:by)all.removeAll(leaves(b));
            double none=0;if(!all.isEmpty()&&all.size()<=20)for(Column l:all){
                boolean moves=what==2||!firm(x,l,0)||leaves(where).contains(l);for(Rows r:cut)moves|=leaves(r.keep).contains(l);if(!moves)continue;
                try{none+=closed(d,x,by,where,what,l,cut);}catch(Unknown e){continue;}finally{force=null;}
            }
            return new double[]{none*Math.max(1,rounds)>=.003?0:1};
        })==0;
    }
    private double closed(Rows d,Column x,List<Column> by,Column where,int what,Column l,List<Rows> cut){
        int[][] g=groups(d,by);int n=d.size(),k=g[3].length;double[] own=l.data();if(n==0||k==0)return 0;
        int[] at=path(null,d,x,l,0);if(at==null)at=path(null,d,where,l,0);List<int[]> back=new ArrayList<>();
        for(Rows r:cut){int[] b=along(null,d,r);b=onto(r.from,b);back.add(b);if(at==null)at=path(b,r.above,r.keep,l,0);}
        if(at==null)return 0;
        // With more than sixty numbers in each group, no chance is left. Most data end here.
        int[] seen=new int[own.length],units=new int[k];int least=n;
        for(int j=0;j<k;j++){for(int i=g[1][j];i<g[1][j+1];i++){int q=at[g[0][i]];if(q>=0&&seen[q]!=j+1&&!Double.isNaN(own[q])){seen[q]=j+1;units[j]++;}}if(units[j]>0)least=Math.min(least,units[j]);}
        if(least>60)return 0;
        TreeSet<Double> odds=new TreeSet<>();Set<Column> met=new HashSet<>();odds(x,odds,met,0);odds(where,odds,met,0);for(Rows r:cut)odds(r.keep,odds,met,0);odds(l,odds,new HashSet<>(),0);
        if(odds.size()>20)return 0;Set<Double> marks=new HashSet<>(odds);for(double p:PLACES)odds.add(p);double[] cuts=new double[odds.size()];int c=0;for(double p:odds)cuts[c++]=p;
        double[][] now=new double[c-1][];boolean[][] lost=new boolean[c-1][];boolean[] can=new boolean[n];double[] share=new double[k];boolean some=false;
        // First the two ends, the places beside a number in the code, and every second one of the others. Most random numbers take nothing away, and then this is all.
        for(int turn=0;turn<2&&(turn==0||some);turn++)for(int p=0;p+1<c;p++){if(lost[p]!=null||cuts[p+1]-cuts[p]<1e-6)continue;if(turn==0&&p>0&&p+2<c&&p%2==1&&!marks.contains(cuts[p])&&!marks.contains(cuts[p+1]))continue;
            // treat = runiform() < .5 is 0 or 1. The same numbers take the same rows away.
            Force f=new Force(l,(cuts[p]+cuts[p+1])/2,null,own);force=f;try{now[p]=l.data();}finally{force=null;}
            for(int q=0;q<now.length&&lost[p]==null;q++)if(lost[q]!=null&&Arrays.equals(now[q],now[p]))lost[p]=lost[q];
            if(lost[p]==null)lost[p]=lost(d,x,where,what,by.isEmpty(),g,cut,back,f,can);
            for(int j=0;j<k;j++)if(lost[p][j]){share[j]+=cuts[p+1]-cuts[p];some=true;}}
        if(!some)return 0;
        // Only the rows that can hold a number count.
        Arrays.fill(seen,0);Arrays.fill(units,0);for(int j=0;j<k;j++)for(int i=g[1][j];i<g[1][j+1];i++){int r=g[0][i],q=at[r];if(can[r]&&q>=0&&seen[q]!=j+1&&!Double.isNaN(own[q])){seen[q]=j+1;units[j]++;}}
        // One group in each copy is tried on its own. If it needs numbers from elsewhere to lose everything, then the chance is another one.
        int[] one=new int[reps];double[] most=new double[reps];Arrays.fill(one,-1);
        for(int j=0;j<k;j++)if(units[j]>0&&share[j]<.9999){double z=Math.pow(share[j],units[j]);int r=g[3][j];if(z>most[r]){most[r]=z;one[r]=j;}}
        double sum=0;for(int j=0;j<k;j++)if(units[j]>0&&share[j]<.9999)sum+=Math.pow(share[j],units[j])/reps;
        if(sum*Math.max(1,rounds)>=.0003&&alone(d,x,where,what,by.isEmpty(),g,cut,back,l,own,at,one,lost,cuts,0))return sum;
        // by vill: replace treat = treat[1]: one number decides for all rows.
        for(int end=1;end<3;end++)if(alone(d,x,where,what,by.isEmpty(),g,cut,back,l,own,at,one,lost,cuts,end)){sum=0;for(int j=0;j<k;j++)if(units[j]>0&&share[j]<.9999)sum+=share[j]/reps;return sum;}
        return 0;
    }
    /** Does one group of each copy lose everything, when only its own numbers are bad, or only that of its first or its last row? */
    private boolean alone(Rows d,Column x,Column where,int what,boolean whole,int[][] g,List<Rows> cut,List<int[]> back,Column l,double[] own,int[] at,int[] one,boolean[][] lost,double[] cuts,int end){
        boolean[] only=new boolean[own.length];int tried=0;for(int j:one)if(j>=0){tried++;int a=g[1][j],b=g[1][j+1];if(end==1)b=Math.min(b,a+1);if(end==2)a=Math.max(a,b-1);for(int i=a;i<b;i++)if(at[g[0][i]]>=0)only[at[g[0][i]]]=true;}
        if(tried==0)return false;int best=-1;double wide=0;
        for(int p=0;p<lost.length;p++)if(lost[p]!=null){boolean all=true;for(int j:one)if(j>=0)all&=lost[p][j];if(all&&cuts[p+1]-cuts[p]>wide){wide=cuts[p+1]-cuts[p];best=p;}}
        if(best<0)return false;boolean[] now=lost(d,x,where,what,whole,g,cut,back,new Force(l,(cuts[best]+cuts[best+1])/2,only,own),null);
        for(int j:one)if(j>=0&&!now[j])return false;return true;
    }
    private boolean[] lost(Rows d,Column x,Column where,int what,boolean whole,int[][] g,List<Rows> cut,List<int[]> back,Force f,boolean[] can){
        BitSet v=holds(d,x,what==2?2:0,f),w=where==null?null:holds(d,where,1,f);List<BitSet> keep=new ArrayList<>();for(Rows r:cut)keep.add(holds(r.above,r.keep,1,f));
        boolean[] out=new boolean[g[3].length];
        for(int j=0;j<out.length;j++){
            boolean rows=whole,full=false;
            for(int i=g[1][j];i<g[1][j+1];i++){
                int q=g[0][i];boolean in=true;for(int z=0;z<keep.size()&&in;z++){int b=back.get(z)[q];in=b>=0&&keep.get(z).get(b);}if(!in)continue;
                rows=true;if(v.get(q)&&(w==null||w.get(q))){full=true;if(can!=null)can[q]=true;else break;}
            }
            out[j]=rows&&!full;
        }
        return out;
    }
    private final Map<Long,BitSet> held0=new HashMap<>();private long bits;
    /** Which rows have a number (0), a condition that holds (1), or a number other than 0 (2) under this force. The next question about the same column finds it here. */
    private BitSet holds(Rows d,Column c,int kind,Force f){
        boolean moves=leaves(c).contains(f.leaf);long key=mix(mix(mix(91+kind,d.id),c.id),moves?mix(f.leaf.id,Double.doubleToLongBits(f.at)):0);boolean keeps=!moves||f.only==null;
        BitSet b=keeps?held0.get(key):null;if(b!=null)return b;
        double[] v;force=f;try{v=d.get(c);}finally{force=null;}
        b=new BitSet(v.length);for(int i=0;i<v.length;i++)if(kind==1?v[i]!=0:!Double.isNaN(v[i])&&(kind==0||v[i]!=0))b.set(i);
        if(keeps){if(bits>250000000){held0.clear();bits=0;}held0.put(key,b);bits+=v.length;}return b;
    }
    private static final double[] TAILS={0,1e-7,1e-6,1e-5,1e-4,1e-3,.01,.05,.2,.5,.8,.95,.99,.999,.9999,.99999,.999999,.9999999,1};
    /**
     * rgamma(a, 1) needs a shape of at least .0001. runiform() gives less than that once in 10,000 rows, and rgamma(2, 1) never does.
     * 1: a row can be missing, 0: the chance is below 3 in 1,000, -1: nobody can say.
     */
    double thin(Rows d,Column c){
        if(d==null||c==null||force!=null)return -1;
        return ask(mix(mix(77,d.id),c.id),false,()->{
            double[] yes={1},no={0},open={-1},v=d.get(c);int n=v.length;for(double x:v)if(Double.isNaN(x))return yes;
            Set<Column> all=Collections.newSetFromMap(new IdentityHashMap<>());for(Column x:c.roots==null?c.behind:c.roots)all.addAll(leaves(x));
            if(n==0||all.isEmpty()||all.size()>6||(double)n*all.size()>5e5)return open;double most=0;
            for(Column l:all){
                double[] own=l.data();double sum=0;
                for(int p=0;p+1<TAILS.length;p++){force=new Force(l,(TAILS[p]+TAILS[p+1])/2,null,own);double[] x;try{x=d.get(c);}finally{force=null;}int lost=0;for(double y:x)if(Double.isNaN(y))lost++;sum+=(TAILS[p+1]-TAILS[p])*lost/reps;}
                most=Math.max(most,sum);
            }
            return most*Math.max(1,rounds)>=.003?yes:no;
        });
    }
    /** One row in each copy: for scalars and results. */
    final Rows one=new Rows(null,1,false,()->{int[] s=new int[1];return new int[][]{steps(1),s};});
    private int[] steps(int n){int[] s=new int[reps+1];for(int r=0;r<=reps;r++)s[r]=r*n;return s;}
    private boolean spent(){return --left<0;}
    /**
     * v / r(max) holds a number in the same six rows of every draw, or in none when r(max) is missing. So six rows sixteen times are no proof.
     * What counts is whether r(max) itself can be missing.
     */
    /** egen m = mean(y) if treat: one number, and the draws say whether anybody was treated. So it is known where its value comes from, and whether that can be missing. */
    private static boolean stated(Column c,int depth){
        if(c==null||!c.chance)return true;if(depth>40)return false;if(c.stated!=null)return c.stated;c.stated=false;
        boolean b=c.folded?c.sure.getAsBoolean():c.single;
        if(!c.folded&&!c.single){List<Column> l=c.roots==null?c.behind:c.roots;b=!l.isEmpty();for(Column x:l)b=b&&stated(x,depth+1);}
        // egen z = std(x) has no number at all where x is the same in every row, and x/y has none where y is 0. The rows of x don't show that.
        if(b&&!c.folded&&(c.sure!=null&&!c.sure.getAsBoolean()||!c.said.isEmpty()&&!plainly(c.said.get(0),true)))b=false;
        c.stated=b;return b;
    }
    private static boolean shaky(Column c,int depth){
        if(c==null||!c.chance||depth>40)return false;if(c.shaky!=null)return c.shaky;
        c.shaky=false;boolean b=c.risk!=null&&c.risk.getAsBoolean();for(Column x:c.behind)b=b||shaky(x,depth+1);
        c.shaky=b;return b;
    }
    /** The holes of the old column are filled with its own numbers. It takes one number to start with. */
    Column patched(Rows d,Column c,Column old){if(c!=null&&c!=old&&old!=null&&c.risk==null&&c.shaky==null)c.risk=()->scarce(d,old,null,1);return c;}
    /** Can fewer than so many rows hold a number? */
    private boolean scarce(Rows d,Column x,Column where,int least){
        double n=ask(mix(mix(68,d.id),mix(x.id,where==null?0:where.id)),d.chance||x.chance||where!=null&&where.chance,()->{
            double[] v=d.get(x),w=where==null?null:d.get(where),m=new double[reps];int[] s=d.start();boolean full=where==null;
            for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++)if((w==null||w[i]!=0)&&!Double.isNaN(v[i]))m[r]++;else full=false;
            if(full)Arrays.fill(m,1000);return m;
        });
        return n>=0&&n<least||n>=least&&n<=2&&seldom(d,x,List.of(),where)<least||closed(d,x,List.of(),where,0);
    }
    /** What was drawn can be drawn again in the same way, so it does not have to stay in memory. */
    private void tidy(){
        if(held<8000000)return;
        for(var w:full){Column c=w.get();if(c!=null)c.data=null;}full.clear();
        for(var w:used){Rows r=w.get();if(r!=null){r.moved.clear();r.groups.clear();r.listed=false;}}used.clear();held=0;
    }

    static long mix(long a,long b){long z=(a^(a>>>32))*0x9E3779B97F4A7C15L+b;z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;z=(z^(z>>>27))*0x94D049BB133111EBL;return z^(z>>>31);}
    static long mix(String s){long h=7;for(int i=0;i<s.length();i++)h=mix(h,s.charAt(i));return h;}
    private static long mix(long h,List<Column> c){for(Column x:c)h=mix(h,x==null?3:x.id);return h;}
    private static boolean chance(List<Column> c){for(Column x:c)if(x!=null&&x.chance)return true;return false;}
    private static boolean gone(List<Column> c){if(c==null)return true;for(Column x:c)if(x==null)return true;return false;}

    // ---- what a command does to the rows ----
    Rows root(double n){return n<1||n>top||spent()?null:new Rows(null,mix(11,(long)n),false,()->new int[][]{steps((int)n),null});}
    /** set obs with a larger number than before */
    Rows grown(Rows a,double n){
        if(a==null||n>top||spent())return null;Rows k1=new Rows(a,mix(mix(12,a.id),(long)n),a.chance,()->{
            int[] s=a.start(),t=steps((int)n),f=new int[t[reps]];
            for(int r=0;r<reps;r++)for(int i=t[r],k=s[r];i<t[r+1];i++,k++)f[i]=k<s[r+1]?k:-1;
            return new int[][]{t,f};
        });
        return k1.bylot(false);
    }
    /** Stata puts rows that are alike in any order. single says that no two of them are alike. */
    Rows sorted(Rows a,List<Column> by,boolean single){
        if(a==null||gone(by)||spent())return null;
        long id=mix(mix(13,a.id),by);
        return new Rows(a,id,a.chance||chance(by)||!single,()->new int[][]{a.start(),order(a,by,single?null:new Dice(id))}).bylot(false);
    }
    Rows kept(Rows a,Column c){
        if(a==null||c==null||spent())return null;
        Rows k=new Rows(a,mix(mix(14,a.id),c.id),a.chance||c.chance,()->{
            double[] x=a.get(c);int[] s=a.start(),t=new int[reps+1],f=new int[x.length];int n=0;
            for(int r=0;r<reps;r++){for(int i=s[r];i<s[r+1];i++)if(x[i]!=0)f[n++]=i;t[r+1]=n;}
            return new int[][]{t,Arrays.copyOf(f,n)};
        });
        k.keep=c;return k.bylot(c.chance);
    }
    /** The copies stand below the old rows. */
    Rows expanded(Rows a,Column times){
        if(a==null||times==null||spent())return null;
        Rows more=new Rows(a,mix(mix(15,a.id),times.id),a.chance||times.chance,()->{
            double[] x=a.get(times);int[] s=a.start(),t=new int[reps+1];int n=0;
            for(int r=0;r<reps;r++){int m=0;for(int i=s[r];i<s[r+1];i++){m+=x[i]>=2?(int)Math.min(x[i],top+1.):1;if(m>top)throw new Unknown();}n+=m;t[r+1]=n;}
            int[] f=new int[n];for(int r=0,k=0;r<reps;r++){for(int i=s[r];i<s[r+1];i++)f[k++]=i;for(int i=s[r];i<s[r+1];i++)for(int z=1;z<Math.floor(x[i]);z++)f[k++]=i;}
            return new int[][]{t,f};
        });
        return more.bylot(times.chance);
    }
    /** expand 2, gen(d): 1 in the rows that were added. */
    Column copies(Rows d){
        if(d==null||d.above==null||spent())return null;
        return new Column(d,mix(24,d.id),d.chance,()->{int[] s=d.above.start(),t=d.start();double[] m=new double[d.size()];for(int r=0;r<reps;r++)for(int i=t[r]+s[r+1]-s[r];i<t[r+1];i++)m[i]=1;return m;}).on(List.of());
    }
    /** The rows of one file below those of the other. */
    Rows below(Rows a,Rows b){
        if(a==null||b==null||spent())return null;
        return new Rows(a,mix(mix(16,a.id),b.id),a.chance||b.chance,()->{
            int[] s=a.start(),u=b.start(),t=new int[reps+1];for(int r=0;r<reps;r++)t[r+1]=t[r]+s[r+1]-s[r]+u[r+1]-u[r];
            int[] f=new int[t[reps]],l=new int[t[reps]];int k=0;
            for(int r=0;r<reps;r++){for(int i=s[r];i<s[r+1];i++){f[k]=i;l[k++]=-1;}for(int i=u[r];i<u[r+1];i++){f[k]=-1;l[k++]=i;}}
            return new int[][]{t,f,l};
        });
    }
    /** A column of the file that came in. Where that file has no row, the old column counts. */
    Column joined(Rows d,Column old,Column b,Rows file){
        if(d==null||b==null&&old==null||spent())return null;
        Column c=new Column(d,mix(mix(17,d.id),Arrays.asList(old,b)),d.chance||old!=null&&old.chance||b!=null&&b.chance,()->{
            int n=d.size();double[] x=old==null?null:d.get(old),y=b==null?null:file.get(b),m=new double[n];if(d.low==null)throw new Unknown();
            for(int i=0;i<n;i++)m[i]=d.low[i]>=0&&(x==null||d.from[i]<0)?y==null?Double.NaN:y[d.low[i]]:x==null?Double.NaN:x[i];
            return m;
        }).on(List.of(),old,b);
        c.file=file;c.part=b;return c;
    }
    /** merge: codes says which of 1, 2 and 3 are kept. pairs is for joinby and cross, where every row meets every partner. */
    Rows merged(Rows a,List<Column> ka,Rows b,List<Column> kb,boolean pairs,Set<Integer> codes){
        if(a==null||b==null||gone(ka)||gone(kb)||spent())return null;
        return new Rows(a,mix(mix(mix(mix(18,a.id),ka),kb),mix(b.id,codes.hashCode()+(pairs?1000:0))),a.chance||b.chance||chance(ka)||chance(kb),()->{
            int[] s=a.start(),u=b.start(),t=new int[reps+1];double[][] x=data(a,ka),y=data(b,kb);int[] f=new int[64],l=new int[64];int n=0;
            for(int r=0;r<reps;r++){
                Map<Long,List<Integer>> have=new HashMap<>();for(int i=u[r];i<u[r+1];i++)have.computeIfAbsent(key(y,i),k->new ArrayList<>(1)).add(i);
                Set<Long> met=new HashSet<>();int begin=n;
                for(int i=s[r];i<s[r+1];i++){
                    List<Integer> p=have.get(key(x,i));if(p!=null)met.add(key(x,i));
                    if(p==null?!codes.contains(1):!codes.contains(3))continue;
                    for(int j=0;j<(p==null?1:p.size());j++){
                        if(n-begin>top)throw new Unknown();if(n==f.length){f=Arrays.copyOf(f,2*n);l=Arrays.copyOf(l,2*n);}
                        f[n]=i;l[n++]=p==null?-1:p.get(j);
                    }
                }
                if(codes.contains(2))for(int i=u[r];i<u[r+1];i++)if(!met.contains(key(y,i))){if(n-begin>top)throw new Unknown();if(n==f.length){f=Arrays.copyOf(f,2*n);l=Arrays.copyOf(l,2*n);}f[n]=-1;l[n++]=i;}
                t[r+1]=n;
            }
            return new int[][]{t,Arrays.copyOf(f,n),Arrays.copyOf(l,n)};
        });
    }
    /** _merge */
    Column mark(Rows d){return d==null||spent()?null:new Column(d,mix(19,d.id),d.chance,()->{int n=d.size();double[] m=new double[n];for(int i=0;i<n;i++)m[i]=d.from[i]<0?2:d.low[i]<0?1:3;return m;});}
    private static long key(double[][] k,int i){long h=5;for(double[] x:k)h=mix(h,Double.doubleToLongBits(x[i]+0.));return h;}
    private double[][] data(Rows r,List<Column> c){double[][] x=new double[c.size()][];for(int i=0;i<x.length;i++)x[i]=r.get(c.get(i));return x;}
    /** One row for each group, in the order of the groups. where leaves rows out before. */
    Rows grouped(Rows a,List<Column> by,Column where){
        if(a==null||gone(by)||spent())return null;
        return new Rows(a,mix(mix(mix(20,a.id),by),where==null?0:where.id),a.chance||chance(by)||where!=null&&where.chance,()->{
            int[][] g=groups(a,by);double[] w=where==null?null:a.get(where);int[] f=new int[g[1].length],t=new int[reps+1],s=a.start();int n=0;
            for(int r=0;r<reps;r++){
                int last=-1;for(int i=s[r];i<s[r+1];i++){int p=g[0][i];if(w!=null&&w[p]==0)continue;if(g[2][p]!=last){last=g[2][p];f[n++]=p;}}
                t[r+1]=n;
            }
            return new int[][]{t,Arrays.copyOf(f,n)};
        });
    }
    /** reshape long: each row k times. */
    Rows times(Rows a,int k){
        if(a==null||k<1||spent())return null;
        return new Rows(a,mix(mix(21,a.id),k),a.chance,()->{int[] s=a.start(),t=new int[reps+1];for(int r=0;r<=reps;r++)t[r]=s[r]*k;if(t[reps]>(long)top*reps)throw new Unknown();int[] f=new int[t[reps]];for(int i=0;i<f.length;i++)f[i]=i/k;return new int[][]{t,f};}).bylot(false);
    }
    /** The values of k columns below each other, or the number of the column where x is null. */
    Column stacked(Rows d,List<Column> x,double[] names){
        int k=names.length;if(d==null||spent())return null;
        return new Column(d,mix(mix(mix(22,d.id),x==null?List.of():x),Arrays.hashCode(names)),d.chance||x!=null&&chance(x),()->{
            double[] m=new double[d.size()];double[][] c=new double[k][];if(x!=null)for(int j=0;j<k;j++)c[j]=x.get(j)==null?null:d.above.get(x.get(j));
            for(int i=0;i<m.length;i++)m[i]=x==null?names[i%k]:c[i%k]==null?Double.NaN:c[i%k][i/k];
            return m;
        }).on(x==null?List.of():x);
    }
    /** reshape wide: the value of x in the row of the group where j is this number. */
    Column wide(Rows d,Rows a,List<Column> by,Column j,double value,Column x){
        if(d==null||a==null||gone(by)||j==null||x==null||spent())return null;
        return new Column(d,mix(mix(mix(23,d.id),x.id),mix(j.id,Double.doubleToLongBits(value))),true,()->{
            int[][] g=groups(a,by);double[] v=a.get(x),k=a.get(j),m=new double[d.size()];double[] found=new double[g[3].length];Arrays.fill(found,Double.NaN);
            for(int i=0;i<v.length;i++)if(k[i]==value)found[g[2][i]]=v[i];
            for(int i=0;i<m.length;i++)m[i]=found[g[2][d.from[i]]];
            return m;
        }).on(by,j,x);
    }

    // ---- order and groups ----
    private static int compare(double[][] k,int i,int j){
        for(double[] x:k){double a=x[i],b=x[j];if(a==b)continue;if(a<b)return -1;if(a>b)return 1;boolean p=Double.isNaN(a),q=Double.isNaN(b);if(p!=q)return p?1:-1;}
        return 0;
    }
    /** The rows of each copy in the order of these columns. Rows that are alike keep their places. */
    private int[] order(Rows a,List<Column> by,Dice dice){
        double[][] k=data(a,by);int[] s=a.start(),p=new int[a.size()],q=new int[p.length];for(int i=0;i<p.length;i++)p[i]=i;
        for(int r=0;r<reps;r++){
            if(dice!=null)for(int i=s[r+1]-1;i>s[r];i--){int j=s[r]+(int)(dice.u()*(i-s[r]+1)),x=p[i];p[i]=p[j];p[j]=x;}
            sort(k,p,q,s[r],s[r+1]);
        }
        return p;
    }
    private static void sort(double[][] k,int[] p,int[] q,int from,int to){
        if(to-from<2)return;
        if(to-from<12){for(int i=from+1;i<to;i++){int x=p[i],j=i-1;while(j>=from&&compare(k,p[j],x)>0){p[j+1]=p[j];j--;}p[j+1]=x;}return;}
        int m=(from+to)>>>1;sort(k,p,q,from,m);sort(k,p,q,m,to);if(compare(k,p[m-1],p[m])<=0)return;
        System.arraycopy(p,from,q,from,to-from);for(int i=from,a=from,b=m;i<to;i++)p[i]=a<m&&(b>=to||compare(k,q[a],q[b])<=0)?q[a++]:q[b++];
    }
    /** The rows in order, where each group begins, the group of each row, and the copy that each group belongs to. */
    private int[][] groups(Rows a,List<Column> by){
        if(force!=null)for(Column c:by)if(forced(c))throw new Unknown();
        long id=mix(9,by);int[][] g=a.groups.get(id);if(g!=null)return g;
        if(!a.listed){a.listed=true;used.add(new java.lang.ref.WeakReference<>(a));}
        int[] s=a.start(),p=order(a,by,null),of=new int[p.length],begin=new int[p.length+1],copy=new int[p.length];double[][] k=data(a,by);int n=0;
        for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++){if(i==s[r]||compare(k,p[i-1],p[i])!=0){begin[n]=i;copy[n++]=r;}of[p[i]]=n-1;}
        begin[n]=p.length;g=new int[][]{p,Arrays.copyOf(begin,n+1),of,Arrays.copyOf(copy,n)};a.groups.put(id,g);held+=p.length;return g;
    }

    // ---- the numbers in a column ----
    /** The variables and scalars that an expression can name. <unit> and <time> stand for the panel. */
    interface Names {Column get(String name);}
    /** The columns as they are now. A column is worked out later, when another one can have the same name. Once known has asked for each name, only these columns are kept, and not everything else that was known at that line. */
    private static final class Still implements Names {
        private final Map<String,Column> m=new HashMap<>(4);private Names names;
        Still(Names names){this.names=names;}
        @Override public Column get(String v){if(names!=null&&!m.containsKey(v))m.put(v,names.get(v));return m.get(v);}
        void seal(){names=null;}
    }
    /** The expression in every row, and a missing value where the condition does not hold. */
    Column of(Rows d,Expression e,Expression where,Names all,List<Column> by,String name){
        if(d==null||e==null||gone(by)||spent())return null;
        Still names=new Still(all);
        List<Column> need=new ArrayList<>();if(!known(e,names,need))return null;int own=need.size();if(where!=null&&!known(where,names,need))return null;
        names.seal();
        // x==1 and x!=1 are written down in the same way, and only the answer of write tells them apart.
        StringBuilder b=new StringBuilder();b.append(Table.write(e,true,b));if(where!=null)b.append(" if ").append(Table.write(where,true,b));
        boolean draws=Table.chance(e)||where!=null&&Table.chance(where);
        long id=mix(mix(mix(mix(31,d.id),mix(b.toString())),need),by);if(draws)id=mix(id,mix(name+"#"+made.merge(name,1,Integer::sum)));
        long seed=id;
        Column c=new Column(d,id,draws||d.chance||chance(need)||chance(by),()->{
            Reader r=new Reader(d,names,by,force!=null&&force.leaf.id==seed?new Fixed(force.at):new Dice(seed));int n=d.size();double[] w=where==null?null:r.full(r.of(where));r.in=w;double[] x=r.full(r.of(e));
            if(w!=null){x=x.clone();for(int i=0;i<n;i++)if(w[i]==0)x[i]=Double.NaN;}
            return x;
        }).behind(need).said(e,where).on(need,by.toArray(new Column[0]));
        c.single=draws&&draws(e)+(where==null?0:draws(where))==1;c.placed=by.isEmpty()&&d.chance&&(counts(e)||where!=null&&counts(where));
        if(plainly(e)){c.plain(List.copyOf(need.subList(0,own)),need.subList(own,need.size()),by.toArray(new Column[0]));c.calm=where==null||draws(where)==0;}return c;
    }
    private static final Set<String> RANDOM=Set.of("runiform","uniform","runiformint","rnormal","rlogistic","rexponential","rpoisson","rbinomial","rchi2","rt","rgamma","rbeta");
    private static int draws(Expression e){int n=e.kind==Kind.CALL&&RANDOM.contains(e.text)?1:0;for(Expression x:e.parts)n+=draws(x);return n;}
    /** replace */
    Column changed(Rows d,Column old,Expression e,Expression where,Names names,List<Column> by,String name){
        if(where==null)return of(d,e,null,names,by,name);
        if(old==null)return null;
        Column x=of(d,e,sums(e)?where:null,names,by,name),w=of(d,where,null,names,by,name+" if");if(x==null||w==null)return null;
        return new Column(d,mix(mix(32,old.id),mix(x.id,w.id)),old.chance||x.chance||w.chance,()->{double[] a=d.get(old),b=d.get(x),c=d.get(w),m=new double[a.length];for(int i=0;i<m.length;i++)m[i]=c[i]!=0?b[i]:a[i];return m;}).behind(List.of(old,x,w)).plain(List.of(old,x),List.of(w));
    }
    /** replace y = .6*y[_n-1] + e: each row reads the new value of a row above. */
    Column run(Rows d,Column old,Expression e,Expression where,Names names,List<Column> by,String name){
        if(d==null||old==null||gone(by)||spent())return null;
        List<Column> need=new ArrayList<>();Still n=new Still(v->v.equals(name)?old:names.get(v));if(!known(e,n,need)||where!=null&&!known(where,n,need))return null;n.seal();
        StringBuilder b=new StringBuilder();b.append(Table.write(e,true,b));if(where!=null)b.append(" if ").append(Table.write(where,true,b));
        long id=mix(mix(mix(mix(35,d.id),mix(b.toString())),need),by);if(Table.chance(e)||where!=null&&Table.chance(where))id=mix(id,mix(name+"#"+made.merge(name,1,Integer::sum)));
        long seed=id;
        return new Column(d,id,true,()->{
            Reader r=new Reader(d,n,by,new Dice(seed));double[] w=where==null?null:r.full(r.of(where)),m=d.get(old).clone();r.in=w;Row f=r.row(e,name,m);
            for(int i=0;i<m.length;i++)if(w==null||w[i]!=0){double x=f.at(i);m[i]=Double.isInfinite(x)?Double.NaN:x;}
            return m;
        }).behind(need).on(need,by.toArray(new Column[0]));
    }
    private static boolean sums(Expression e){if(e.kind==Kind.CALL&&e.text.equals("sum"))return true;for(Expression x:e.parts)if(sums(x))return true;return false;}
    private interface Row {double at(int i);}
    private static boolean mentions(Expression e,String name){Set<String> n=new HashSet<>();Table.read(e,n);return n.contains(name);}
    private static boolean counts(Expression e){return mentions(e,"_n")||mentions(e,"_N");}
    /** The number as a variable of this type holds it. */
    Column stored(Column x,String kind){
        if(x==null||kind.equals("double"))return x;boolean whole=!kind.equals("float");
        // A byte ends at 100. What is above becomes missing.
        double top=kind.equals("byte")?100:kind.equals("int")?32740:kind.equals("long")?2147483620:Range.FLOAT_INPUT_MAX,low=kind.equals("byte")?-127:kind.equals("int")?-32767:kind.equals("long")?-2147483647:Range.FLOAT_INPUT_MIN;
        Column c=new Column(x.rows,mix(33,x.id)+(whole?Math.round(top):0),x.chance,()->map(x.data(),v->v>top||v<low?Double.NaN:whole?v<0?Math.ceil(v):Math.floor(v):(double)(float)v)).behind(List.of(x));
        return whole&&!truth(x)?c:c.plain(List.of(x),List.of());
    }
    Column negated(Column x){return x==null?null:new Column(x.rows,mix(36,x.id),x.chance,()->map(x.data(),v->-v)).behind(List.of(x)).plain(List.of(x),List.of());}
    /** egen g = group(a b) */
    Column numbered(Rows d,List<Column> by){
        if(d==null||gone(by)||by.isEmpty()||spent())return null;
        return new Column(d,mix(mix(37,d.id),by),d.chance||chance(by),()->{
            int[][] g=groups(d,by);double[] m=new double[d.size()];int[] first=new int[reps];Arrays.fill(first,-1);
            boolean[] out=new boolean[g[3].length];int[] number=new int[out.length],count=new int[reps];double[][] k=data(d,by);
            for(int i=0;i<out.length;i++){for(double[] x:k)out[i]|=Double.isNaN(x[g[0][g[1][i]]]);if(!out[i])number[i]=++count[g[3][i]];}
            for(int i=0;i<m.length;i++)m[i]=out[g[2][i]]?Double.NaN:number[g[2][i]];
            return m;
        }).on(by);
    }
    /** The same numbers in every copy. */
    Column fixed(Rows d,double[] c){
        if(d==null||spent())return null;double[] v=c.clone();
        return new Column(d,mix(mix(34,d.id),Arrays.hashCode(v)),false,()->{int n=d.size();if(n!=v.length*reps)throw new Unknown();double[] m=new double[n];for(int i=0;i<n;i++)m[i]=v[i%v.length];return m;});
    }
    /** Every name and every function in it can be drawn. */
    private static boolean known(Expression e,Names names,List<Column> need){
        switch(e.kind){
            case TEXT:return false;
            case NAME:{if(e.text.equals("_n")||e.text.equals("_N")||e.text.equals("_pi"))return true;Column c=names.get(e.text);need.add(c);return c!=null;}
            case UNKNOWN:{
                Matcher m=Table.SUB.matcher(e.text);
                if(m.matches()&&!m.group(1).startsWith("_")){Expression i=Expression.all(m.group(2));Column c=names.get(m.group(1));need.add(c);return c!=null&&i!=null&&known(i,names,need);}
                m=Table.LAG.matcher(e.text);
                if(m.matches()&&"LDFldf".indexOf(m.group(1).charAt(0))>=0){Column c=names.get(m.group(3)),t=names.get("<time>"),u=names.get("<unit>");need.add(c);need.add(t);need.add(u);return c!=null&&t!=null;}
                return false;
            }
            case CALL:
                if(e.text.equals("r")){Column c=e.parts.size()==1?names.get("r("+e.parts.get(0).text+")"):null;need.add(c);return c!=null;}
                if(!FUNCTIONS.contains(e.text))return false;
            default:for(Expression x:e.parts)if(!known(x,names,need))return false;return true;
        }
    }
    private static final Set<String> FUNCTIONS=new HashSet<>(Arrays.asList(("abs int trunc floor ceil round sign mod exp ln log log10 sqrt invlogit logit normal normalden invnormal sin cos max min cond missing mi inlist inrange float double sum "
            +"year month day dow doy quarter halfyear mofd qofd yofd dofm dofq ym yq mdy runiform uniform runiformint rnormal rlogistic rexponential rpoisson rbinomial rchi2 rt rgamma rbeta").split(" ")));
    private static double[] map(double[] a,DoubleUnaryOperator f){
        double[] m=new double[a.length];for(int i=0;i<m.length;i++){double x=a[i];if(!Double.isNaN(x))x=f.applyAsDouble(x);m[i]=Double.isInfinite(x)?Double.NaN:x;}return m;
    }
    private static double large(double x){return Double.isNaN(x)?9e307:x;}
    private final class Reader {
        final Rows d;final int n;final Names names;final List<Column> by;final Dice dice;private int[] first,many;
        /** A running sum leaves out the rows in which this is 0. */
        double[] in;
        Reader(Rows d,Names names,List<Column> by,Dice dice){this.d=d;this.names=names;this.by=by;this.dice=dice;n=d.size();}
        /** A plain number is kept as an array of length 1. */
        double[] full(double[] a){if(a.length==n&&n!=1||n==1)return a;double[] m=new double[n];Arrays.fill(m,a[0]);return m;}
        private double[] two(double[] a,double[] b,DoubleBinaryOperator f){
            int p=a.length==1?0:1,q=b.length==1?0:1;double[] m=new double[Math.max(a.length,b.length)];
            for(int i=0;i<m.length;i++){double x=f.applyAsDouble(a[i*p],b[i*q]);m[i]=Double.isInfinite(x)?Double.NaN:x;}
            return m;
        }
        private void runs(){
            if(first!=null)return;
            double[][] k=data(d,by);int[] s=d.start();first=new int[n];many=new int[n];
            for(int r=0;r<reps;r++)for(int i=s[r],j;i<s[r+1];i=j){j=i+1;while(j<s[r+1]&&compare(k,i,j)==0)j++;for(int z=i;z<j;z++){first[z]=i;many[z]=j-i;}}
        }
        private double[] column(Column c){
            if(c==null)throw new Unknown();
            if(c.rows!=one)return d.get(c);
            double[] x=c.data(),m=new double[n];int[] s=d.start();for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++)m[i]=x[r];return m;
        }
        double[] of(Expression e){
            // No row is left, for example after drop if g != 8 where g is 1 to 5.
            if(n==0)return new double[0];
            List<Expression> p=e.parts;
            switch(e.kind){
                case NUMBER:return new double[]{Table.number(e)};
                case MISSING:return new double[]{Double.NaN};
                case NAME:{
                    if(e.text.equals("_pi"))return new double[]{Math.PI};
                    if(!e.text.equals("_n")&&!e.text.equals("_N"))return column(names.get(e.text));
                    runs();double[] m=new double[n];for(int i=0;i<n;i++)m[i]=e.text.equals("_N")?many[i]:i-first[i]+1;return m;
                }
                case NEGATE:return map(of(p.get(0)),x->-x);
                case NOT:return map(two(of(p.get(0)),new double[]{0},(x,y)->x==0?1:0),x->x);
                case SUM:return e.text.equals("-")?two(of(p.get(0)),of(p.get(1)),(x,y)->x-y):two(of(p.get(0)),of(p.get(1)),(x,y)->x+y);
                case PRODUCT:return two(of(p.get(0)),of(p.get(1)),(x,y)->x*y);
                case QUOTIENT:return two(of(p.get(0)),of(p.get(1)),(x,y)->y==0?Double.NaN:x/y);
                case POWER:return two(of(p.get(0)),of(p.get(1)),(x,y)->x==0&&y<0?Double.NaN:Math.pow(x,y));
                case COMPARE:{
                    double[] a=of(p.get(0)),b=of(p.get(1));
                    switch(e.text){
                        case "<":return two(a,b,(x,y)->large(x)<large(y)?1:0);case "<=":return two(a,b,(x,y)->large(x)<=large(y)?1:0);
                        case ">":return two(a,b,(x,y)->large(x)>large(y)?1:0);case ">=":return two(a,b,(x,y)->large(x)>=large(y)?1:0);
                        case "==":return two(a,b,(x,y)->large(x)==large(y)?1:0);default:return two(a,b,(x,y)->large(x)!=large(y)?1:0);
                    }
                }
                // A missing value counts as true.
                case AND:case OR:{boolean and=e.kind==Kind.AND;double[] m=of(p.get(0));for(int i=1;i<p.size();i++)m=and?two(m,of(p.get(i)),(x,y)->x!=0&&y!=0?1:0):two(m,of(p.get(i)),(x,y)->x!=0||y!=0?1:0);return m;}
                case UNKNOWN:return other(e.text);
                case CALL:return call(e);
                default:throw new Unknown();
            }
        }
        /** x[_n-1], x[1] and L.x */
        private double[] other(String t){
            Matcher m=Table.SUB.matcher(t);double[] out=new double[n];
            if(m.matches()){
                double[] x=column(names.get(m.group(1))),k=full(of(Expression.all(m.group(2))));runs();
                for(int i=0;i<n;i++)out[i]=k[i]>=1&&k[i]<many[i]+1?x[first[i]+(int)k[i]-1]:Double.NaN;
                return out;
            }
            m=Table.LAG.matcher(t);if(!m.matches())throw new Unknown();
            char c=Character.toUpperCase(m.group(1).charAt(0));int k=m.group(2).isEmpty()?1:Integer.parseInt(m.group(2));if(c=='D'&&k!=1)throw new Unknown();
            double[] x=column(names.get(m.group(3))),time=column(names.get("<time>"));Column u=names.get("<unit>");double[] unit=u==null?new double[n]:column(u);int[] s=d.start();
            for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++){
                if(i>s[r]&&unit[i]==unit[i-1]&&!(time[i]>time[i-1]))throw new Unknown();
                int step=c=='F'?1:-1,j=i;double want=time[i]-step*-k;while(j+step>=s[r]&&j+step<s[r+1]&&unit[j+step]==unit[i]&&(time[j+step]-want)*step<=0)j+=step;
                double y=j!=i&&time[j]==want?x[j]:Double.NaN;out[i]=c=='D'?x[i]-y:y;
            }
            return out;
        }
        /** The expression row by row, where it reads the variable that is being filled. */
        private Row row(Expression e,String name,double[] m){
            if(!mentions(e,name)){double[] x=full(of(e));return i->x[i];}
            switch(e.kind){
                case NAME:return i->m[i];
                case NEGATE:{Row a=row(e.parts.get(0),name,m);return i->-a.at(i);}
                case SUM:case PRODUCT:case QUOTIENT:{
                    Row a=row(e.parts.get(0),name,m),b=row(e.parts.get(1),name,m);
                    if(e.kind==Kind.PRODUCT)return i->a.at(i)*b.at(i);if(e.kind==Kind.QUOTIENT)return i->{double y=b.at(i);return y==0?Double.NaN:a.at(i)/y;};
                    return e.text.equals("-")?i->a.at(i)-b.at(i):i->a.at(i)+b.at(i);
                }
                case CALL:{
                    if(e.text.equals("max")||e.text.equals("min")){
                        List<Row> p=new ArrayList<>();for(Expression x:e.parts)p.add(row(x,name,m));boolean up=e.text.equals("max");
                        return i->{double z=Double.NaN;for(Row x:p){double y=x.at(i);z=Double.isNaN(z)?y:Double.isNaN(y)?z:up?Math.max(z,y):Math.min(z,y);}return z;};
                    }
                    if(e.text.equals("exp")||e.text.equals("ln")||e.text.equals("log")||e.text.equals("sqrt")||e.text.equals("abs")){Row a=row(e.parts.get(0),name,m);DoubleUnaryOperator f=simple(e.text);return i->{double x=a.at(i);return Double.isNaN(x)?x:f.applyAsDouble(x);};}
                    throw new Unknown();
                }
                case UNKNOWN:{
                    Matcher k=Table.SUB.matcher(e.text);
                    if(k.matches()&&k.group(1).equals(name)){
                        Expression at=Expression.all(k.group(2));if(at==null||mentions(at,name))throw new Unknown();
                        double[] x=full(of(at));runs();return i->x[i]>=1&&x[i]<many[i]+1?m[first[i]+(int)x[i]-1]:Double.NaN;
                    }
                    k=Table.LAG.matcher(e.text);
                    if(k.matches()&&k.group(3).equals(name)&&Character.toUpperCase(k.group(1).charAt(0))=='L'){
                        int back=k.group(2).isEmpty()?1:Integer.parseInt(k.group(2));double[] time=column(names.get("<time>"));Column u=names.get("<unit>");double[] unit=u==null?new double[n]:column(u);int[] s=d.start(),begin=new int[n];
                        for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++)begin[i]=s[r];
                        return i->{int j=i-1;while(j>=begin[i]&&unit[j]==unit[i]&&time[j]>time[i]-back)j--;return j>=begin[i]&&unit[j]==unit[i]&&time[j]==time[i]-back?m[j]:Double.NaN;};
                    }
                    throw new Unknown();
                }
                default:throw new Unknown();
            }
        }
        private double[] draw(DoubleSupplier f){double[] m=new double[n];for(int i=0;i<n;i++)m[i]=f.getAsDouble();return m;}
        private double[] draw(double[] a,DoubleUnaryOperator f){double[] m=new double[n];int p=a.length==1?0:1;for(int i=0;i<n;i++){double x=a[i*p];m[i]=Double.isNaN(x)?x:f.applyAsDouble(x);}return m;}
        private double[] draw(double[] a,double[] b,DoubleBinaryOperator f){double[] m=new double[n];int p=a.length==1?0:1,q=b.length==1?0:1;for(int i=0;i<n;i++){double x=a[i*p],y=b[i*q];m[i]=Double.isNaN(x+y)?Double.NaN:f.applyAsDouble(x,y);}return m;}
        private double[] call(Expression e){
            List<Expression> p=e.parts;int k=p.size();
            if(e.text.equals("r"))return column(names.get("r("+p.get(0).text+")"));
            double[][] x=new double[k][];for(int i=0;i<k;i++)x[i]=of(p.get(i));
            double[] a=k>0?x[0]:null,b=k>1?x[1]:null;
            switch(e.text){
                case "runiform":case "uniform":return k==0?draw(dice::u):k==2?draw(a,b,(u,v)->u>v?Double.NaN:u+(v-u)*dice.u()):fail();
                case "runiformint":return k==2?draw(a,b,(u,v)->u>v?Double.NaN:Math.floor(u)+Math.floor((Math.floor(v)-Math.floor(u)+1)*dice.u())):fail();
                case "rnormal":return k==0?draw(dice::z):k==1?draw(a,u->u+dice.z()):draw(a,b,(u,v)->v<0?Double.NaN:u+v*dice.z());
                case "rlogistic":{DoubleSupplier l=()->{double u=dice.u();return Math.log(u/(1-u));};return k==0?draw(l):k==1?draw(a,s->s*l.getAsDouble()):draw(a,b,(u,s)->u+s*l.getAsDouble());}
                case "rexponential":return draw(a,u->u<=0?Double.NaN:-u*Math.log(dice.u()));
                case "rpoisson":return draw(a,u->u<1e-6?Double.NaN:dice.poisson(u));
                case "rbinomial":return draw(a,b,(u,v)->u<1||v<=0||v>=1?Double.NaN:dice.binomial(Math.floor(u),v));
                case "rchi2":return draw(a,u->u<2e-4?Double.NaN:2*dice.gamma(u/2));
                // Stata: 1 is the smallest number of degrees of freedom here, and beta needs at least .05 and .15.
                case "rt":return draw(a,u->u<1?Double.NaN:dice.z()/Math.sqrt(2*dice.gamma(u/2)/u));
                case "rgamma":return draw(a,b,(u,v)->u<1e-4||v<=0?Double.NaN:v*dice.gamma(u));
                case "rbeta":return draw(a,b,(u,v)->{if(u<.05||v<.15||u>1e5||v>1e5)return Double.NaN;double g=dice.gamma(u);return g/(g+dice.gamma(v));});
                case "sum":{double[] v=full(a),m=new double[n];runs();for(int i=0;i<n;i++)m[i]=(i==first[i]?0:m[i-1])+(Double.isNaN(v[i])||in!=null&&in[i]==0?0:v[i]);return m;}
                case "missing":case "mi":{double[] m=new double[1];for(double[] v:x)m=two(m,v,(u,w)->u!=0||Double.isNaN(w)?1:0);return m;}
                case "max":case "min":{boolean up=e.text.equals("max");double[] m=a;for(int i=1;i<k;i++)m=two(m,x[i],(u,v)->Double.isNaN(u)?v:Double.isNaN(v)?u:up?Math.max(u,v):Math.min(u,v));return m;}
                case "cond":{if(k!=3)return fail();double[] c=full(a),u=full(b),v=full(x[2]),m=new double[n];for(int i=0;i<n;i++)m[i]=c[i]!=0?u[i]:v[i];return m;}
                case "inlist":{double[] m=new double[1];for(int i=1;i<k;i++){double[] hit=two(a,x[i],(u,v)->large(u)==large(v)?1:0);m=two(m,hit,(u,v)->u+v>0?1:0);}return m;}
                case "inrange":{if(k!=3)return fail();double[] lo=two(a,b,(u,v)->!Double.isNaN(u)&&(Double.isNaN(v)||u>=v)?1:0),hi=two(a,x[2],(u,v)->!Double.isNaN(u)&&(Double.isNaN(v)||u<=v)?1:0);return two(lo,hi,(u,v)->u*v);}
                case "round":return k==1?map(a,v->Math.floor(v+.5)):two(a,b,(u,v)->v==0?u:Math.rint(u/v)*v);
                case "mod":return two(a,b,(u,v)->v<=0?Double.NaN:u-v*Math.floor(u/v));
                case "normalden":return k==1?map(a,v->Math.exp(-v*v/2)/Math.sqrt(2*Math.PI)):fail();
                case "ym":return two(a,b,(u,v)->v>=1&&v<13?(u-1960)*12+v-1:Double.NaN);case "yq":return two(a,b,(u,v)->v>=1&&v<5?(u-1960)*4+v-1:Double.NaN);
                case "mdy":{if(k!=3)return fail();double[] u=full(a),v=full(b),w=full(x[2]),m=new double[n];for(int i=0;i<n;i++){try{m[i]=LocalDate.of((int)w[i],(int)u[i],(int)v[i]).toEpochDay()+3653;}catch(RuntimeException z){m[i]=Double.NaN;}}return m;}
                default:return k==1?map(a,simple(e.text)):fail();
            }
        }
        private double[] fail(){throw new Unknown();}
    }
    private static LocalDate day(double x){if(Math.abs(x)>1e6||Moments.outsideDay(x))throw new Unknown();return LocalDate.ofEpochDay((long)Math.floor(x)-3653);}
    private static DoubleUnaryOperator simple(String f){
        switch(f){
            case "abs":return Math::abs;case "int":case "trunc":return v->v<0?Math.ceil(v):Math.floor(v);case "floor":return Math::floor;case "ceil":return Math::ceil;case "sign":return Math::signum;case "float":return Range::floatValue;case "double":return v->v;
            case "exp":return Math::exp;case "ln":case "log":return v->v<=0?Double.NaN:Math.log(v);case "log10":return v->v<=0?Double.NaN:Math.log10(v);case "sqrt":return v->v<0?Double.NaN:Math.sqrt(v);
            case "invlogit":return v->1/(1+Math.exp(-v));case "logit":return v->v<=0||v>=1?Double.NaN:Math.log(v/(1-v));case "normal":return Table::cdf;case "invnormal":return v->v<=0||v>=1?Double.NaN:Table.quantile(v);case "sin":return Math::sin;case "cos":return Math::cos;
            case "year":case "yofd":return v->day(v).getYear();case "month":return v->day(v).getMonthValue();case "day":return v->day(v).getDayOfMonth();case "dow":return v->day(v).getDayOfWeek().getValue()%7;case "doy":return v->day(v).getDayOfYear();
            case "quarter":return v->(day(v).getMonthValue()+2)/3;case "halfyear":return v->day(v).getMonthValue()<7?1:2;case "mofd":return v->(day(v).getYear()-1960)*12+day(v).getMonthValue()-1;case "qofd":return v->(day(v).getYear()-1960)*4+(day(v).getMonthValue()-1)/3;
            case "dofm":return v->Table.start(v);case "dofq":return v->Table.start(3*Math.floor(v));
            default:throw new Unknown();
        }
    }
    /** Random numbers that depend on the text of the line alone. */
    private static class Dice {
        private long s;private double spare=Double.NaN;
        Dice(long s){this.s=s;}
        double u(){s+=0x9E3779B97F4A7C15L;long z=s;z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;z=(z^(z>>>27))*0x94D049BB133111EBL;z^=z>>>31;return ((z>>>11)+.5)*0x1.0p-53;}
        double z(){
            if(!Double.isNaN(spare)){double x=spare;spare=Double.NaN;return x;}
            double a,b,c;do{a=2*u()-1;b=2*u()-1;c=a*a+b*b;}while(c>=1||c==0);
            c=Math.sqrt(-2*Math.log(c)/c);spare=b*c;return a*c;
        }
        double gamma(double k){
            if(k<1)return gamma(k+1)*Math.pow(u(),1/k);
            double d=k-1/3.,c=1/Math.sqrt(9*d);
            while(true){double x=z(),v=1+c*x;if(v<=0)continue;v=v*v*v;if(Math.log(u())<.5*x*x+d-d*v+d*Math.log(v))return d*v;}
        }
        double poisson(double m){if(m>30)return Math.max(0,Math.rint(m+Math.sqrt(m)*z()));double l=Math.exp(-m),p=u();int k=0;while(p>l){k++;p*=u();}return k;}
        double binomial(double n,double p){if(n>60)return Math.max(0,Math.min(n,Math.rint(n*p+Math.sqrt(n*p*(1-p))*z())));int k=0;for(int i=0;i<n;i++)if(u()<p)k++;return k;}
    }

    /** Every number stands at the same place between the lowest and the highest one. */
    private static final class Fixed extends Dice {
        private final double q;Fixed(double q){super(0);this.q=q;}
        @Override double u(){return q;}
        // The probability is fixed throughout this reader. Inverting it
        // for each observation repeats exactly the same 60 bisections.
        private double normal=Double.NaN;
        @Override double z(){
            if(Double.isNaN(normal))normal=Table.quantile(q);
            return normal;
        }
        /** Wilson and Hilferty, and near 0 the first term of the series. */
        @Override double gamma(double k){double near=Math.exp((Math.log(q)+lngamma(k+1))/k),x=1-1/(9*k)+z()/Math.sqrt(9*k);return q<.05||k<.5&&near<.3*k?near:k*Math.pow(Math.max(.05,x),3);}
        private static double lngamma(double x){double y=0;while(x<8){y-=Math.log(x);x++;}return y+(x-.5)*Math.log(x)-x+.5*Math.log(2*Math.PI)+1/(12*x)-1/(360*x*x*x);}
        @Override double poisson(double m){double p=Math.exp(-m),all=p;int k=0;while(all<q&&k<3000){k++;p*=m/k;all+=p;}return k;}
        @Override double binomial(double n,double p){if(n>1000)throw new Unknown();double a=Math.pow(1-p,n),all=a;int k=0;while(all<q&&k<n){k++;a*=(n-k+1)/k*p/(1-p);all+=a;}return k;}
    }

    // ---- statistics ----
    static double quantile(double[] v,int n,double p){
        if(n==0)return Double.NaN;double[] x=Arrays.copyOf(v,n);Arrays.sort(x);
        double i=n*p/100;int k=(int)Math.floor(i+1e-9);return Math.abs(i-k)<1e-9?k<1?x[0]:k>=n?x[n-1]:(x[k-1]+x[k])/2:x[Math.min(n-1,k)];
    }
    private static double stat(String f,double[] v,int n,double p){
        double s=0;for(int i=0;i<n;i++)s+=v[i];
        switch(f){
            case "total":case "sum":case "rawsum":return s;case "count":return n;
            case "mean":return n==0?Double.NaN:s/n;
            case "min":case "max":{double m=n==0?Double.NaN:v[0];for(int i=1;i<n;i++)m=f.equals("min")?Math.min(m,v[i]):Math.max(m,v[i]);return m;}
            case "sd":case "Var":case "semean":case "sem":{if(n<2)return Double.NaN;double m=s/n,q=0;for(int i=0;i<n;i++)q+=(v[i]-m)*(v[i]-m);if(f.equals("Var"))return q/(n-1);q=Math.sqrt(q/(n-1));return f.equals("sd")?q:q/Math.sqrt(n);}
            case "median":return quantile(v,n,50);case "pctile":return quantile(v,n,p);case "iqr":return quantile(v,n,75)-quantile(v,n,25);
            case "mad":{double m=quantile(v,n,50);double[] q=new double[n];for(int i=0;i<n;i++)q[i]=Math.abs(v[i]-m);return quantile(q,n,50);}
            case "mdev":{double m=s/n,q=0;for(int i=0;i<n;i++)q+=Math.abs(v[i]-m);return n==0?Double.NaN:q/n;}
            case "first":case "firstnm":return n==0?Double.NaN:v[0];case "last":case "lastnm":return n==0?Double.NaN:v[n-1];
            default:if(Rx.matches(f,"p\\d{1,2}"))return quantile(v,n,Double.parseDouble(f.substring(1)));throw new Unknown();
        }
    }
    static final Set<String> STATS=new HashSet<>(Arrays.asList("total sum rawsum count mean min max sd semean sem median pctile iqr mad mdev first firstnm last lastnm".split(" ")));
    /** egen m = mean(x), by(g). to holds the groups as rows for collapse, or is null. */
    Column group(Rows a,String f,Column x,List<Column> by,Column where,double p,Rows to){
        boolean own=Set.of("rank","std","tag","group","cut","xtile").contains(f);
        if(a==null||x==null||gone(by)||!own&&!STATS.contains(f)&&!f.matches("p\\d{1,2}")||spent())return null;
        Rows d=to==null?a:to;boolean adds=Set.of("count","total","sum","rawsum").contains(f),two=Set.of("sd","Var","sem","semean").contains(f);
        Column made=new Column(d,mix(mix(mix(mix(41,d.id),mix(f+" "+p)),by),mix(x.id,where==null?0:where.id)),true,()->{
            int[][] g=groups(a,by);double[] v=a.get(x),w=where==null?null:a.get(where),b=new double[v.length],r=new double[v.length],each=new double[g[3].length];Arrays.fill(r,Double.NaN);
            int[] at=new int[v.length];
            for(int k=0;k<each.length;k++){
                int n=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])){at[n]=q;b[n++]=v[q];}}
                if(!own){each[k]=stat(f,b,n,p);continue;}
                if(f.equals("tag")){for(int i=g[1][k];i<g[1][k+1];i++)r[g[0][i]]=0;if(n>0)r[at[0]]=1;continue;}
                if(f.equals("std")){double m=stat("mean",b,n,0),s=stat("sd",b,n,0);for(int i=0;i<n;i++)r[at[i]]=s==0?Double.NaN:(b[i]-m)/s;continue;}
                double[] o=Arrays.copyOf(b,n);Arrays.sort(o);
                if(f.equals("rank")||f.equals("group")||f.equals("cut")){
                    Map<Double,double[]> place=new HashMap<>();int c=0;for(int i=0,j;i<n;i=j){j=i+1;while(j<n&&o[j]==o[i])j++;c++;place.put(o[i],new double[]{(i+1+j)/2.,c,Math.floor(i*p/n)});}
                    for(int i=0;i<n;i++)r[at[i]]=place.get(b[i])[f.equals("rank")?0:f.equals("group")?1:2];
                }else{
                    double[] cut=new double[(int)p-1];for(int j=0;j<cut.length;j++)cut[j]=quantile(o,n,100.*(j+1)/p);
                    for(int i=0;i<n;i++){int c=1;while(c<=cut.length&&b[i]>cut[c-1])c++;r[at[i]]=c;}
                }
            }
            if(own)return r;
            if(to!=null){r=new double[to.size()];for(int i=0;i<r.length;i++)r[i]=each[g[2][to.from[i]]];return r;}
            for(int i=0;i<r.length;i++)if(w==null||w[i]!=0)r[i]=each[g[2][i]];
            return r;
        }).behind(adds?List.of():where==null?List.of(x):List.of(x,where)).on(by,x,where);
        if(!f.equals("std"))made.plain(adds||f.equals("tag")?List.of():List.of(x),by,where);
        made.tied=own?!f.equals("tag")&&!f.equals("group"):by.isEmpty();if(!own){made.folded=true;made.sure=()->adds||(two?varied(a,x,by,where):there(a,x,by,where))>=1;}else if(f.equals("std"))made.sure=()->varied(a,x,by,where)>=1;
        return made;
    }
    /** egen t = rowtotal(a b c) */
    Column row(Rows d,String f,List<Column> x){
        if(d==null||gone(x)||x.isEmpty()||spent())return null;
        String s=f.equals("rowtotal")?"total":f.equals("rowmean")?"mean":f.equals("rowmin")?"min":f.equals("rowmax")?"max":f.equals("rowmedian")?"median":f.equals("rowsd")?"sd":f.equals("rownonmiss")?"count":f.equals("rowmiss")?"miss":null;if(s==null)return null;
        return new Column(d,mix(mix(mix(42,d.id),mix(f)),x),chance(x),()->{
            double[][] c=data(d,x);double[] m=new double[d.size()],b=new double[c.length];
            for(int i=0;i<m.length;i++){int n=0;for(double[] v:c)if(!Double.isNaN(v[i]))b[n++]=v[i];m[i]=s.equals("miss")?c.length-n:stat(s,b,n,0);}
            return m;
        }).on(x).plain(Set.of("miss","count","total").contains(s)?List.of():x,List.of());
    }
    /** r(mean), r(sd) and the other results of summarize. */
    Column result(Rows d,String f,Column x,Column where){
        if(d==null||x==null||spent())return null;
        Column c=new Column(one,mix(mix(mix(43,d.id),mix(f)),mix(x.id,where==null?0:where.id)),true,()->{
            double[] v=d.get(x),w=where==null?null:d.get(where),m=new double[reps],b=new double[v.length];int[] s=d.start();
            for(int r=0;r<reps;r++){int n=0;for(int i=s[r];i<s[r+1];i++)if((w==null||w[i]!=0)&&!Double.isNaN(v[i]))b[n++]=v[i];m[r]=stat(f,b,n,0);}
            return m;
        });
        c.on(List.of(),x,where).plain(Set.of("count","sum","total","rawsum").contains(f)?List.of():List.of(x),List.of(),where);c.folded=true;c.tied=true;c.sure=()->c.risk==null||!c.risk.getAsBoolean();if(Set.of("count","sum","total","rawsum").contains(f))return c;
        c.risk=()->scarce(d,x,where,Set.of("sd","Var","sem","semean").contains(f)?2:1);return c.behind(where==null?List.of(x):List.of(x,where));
    }
    /** The part of y that a line through x leaves over, or the line itself. */
    Column fit(Rows d,Column y,List<Column> x,Set<Column> levels,Column where,boolean rest){
        if(d==null||y==null||gone(x)||x.size()>12||spent())return null;
        return new Column(d,mix(mix(mix(44,d.id),x),mix(y.id,where==null?0:where.id)+(rest?1:0)+2*levels.size()),true,()->{
            List<double[]> all=new ArrayList<>();
            for(Column z:x){
                double[] a=d.get(z);if(!levels.contains(z)){all.add(a);continue;}
                boolean first=true;for(double q:d.steps(z)){if(!first)all.add(map(a,p->p==q?1:0));first=false;}
            }
            if(all.size()>60)throw new Unknown();
            double[][] c=all.toArray(new double[0][]);double[] v=d.get(y),w=where==null?null:d.get(where),m=new double[v.length];int[] s=d.start();int k=c.length+1;int[] at=new int[k];
            for(int r=0;r<reps;r++){
                double[][] a=new double[k][k+1];double[] z=new double[k];z[0]=1;int n=0;
                for(int i=s[r];i<s[r+1];i++){
                    boolean fine=(w==null||w[i]!=0)&&!Double.isNaN(v[i]);for(int j=1;j<k;j++){z[j]=c[j-1][i];fine&=!Double.isNaN(z[j]);}if(!fine)continue;
                    // Most dummies are 0 in a row, and those add nothing.
                    n++;int f=0;for(int p=0;p<k;p++)if(z[p]!=0)at[f++]=p;for(int p=0;p<f;p++){double[] l=a[at[p]];double o=z[at[p]];for(int q=0;q<f;q++)l[at[q]]+=o*z[at[q]];l[k]+=o*v[i];}
                }
                double[] b=new double[k];if(n<=k)throw new Unknown();
                for(int p=0;p<k;p++){double pivot=a[p][p];if(Math.abs(pivot)<1e-9*n){for(int q=0;q<=k;q++)a[p][q]=0;continue;}for(int o=0;o<k;o++)if(o!=p){double t=a[o][p]/pivot;if(t!=0)for(int q=p;q<=k;q++)a[o][q]-=t*a[p][q];}}
                for(int p=0;p<k;p++)b[p]=a[p][p]==0?0:a[p][k]/a[p][p];
                for(int i=s[r];i<s[r+1];i++){double f=b[0];for(int j=1;j<k;j++)f+=b[j]*c[j-1][i];m[i]=rest?v[i]-f:f;}
            }
            return m;
        }).on(x,y,where);
    }

    /** 1 in the rows where all of these hold, or do not hold. */
    Column every(Rows d,List<Column> c,List<Boolean> truth){
        if(d==null||gone(c)||spent())return null;
        long id=mix(mix(63,d.id),c);for(boolean t:truth)id=mix(id,t?1:2);
        return new Column(d,id,true,()->{double[] m=new double[d.size()];Arrays.fill(m,1);for(int k=0;k<c.size();k++){double[] v=d.get(c.get(k));boolean t=truth.get(k);for(int i=0;i<m.length;i++)if((v[i]!=0)!=t)m[i]=0;}return m;}).on(c).plain(List.of(),List.of());
    }

    // ---- questions ----
    /** Every drawn number is there, and there are many of them. */
    boolean whole(Rows d,Column c){
        if(d==null||c==null)return false;
        return ask(mix(mix(64,d.id),c.id),false,()->{double[] v=d.get(c);double fine=v.length<2000?0:1;for(double x:v)if(Double.isNaN(x))fine=0;return new double[]{fine};})>=1;
    }
    /**
     * A model of y that leaves no term out and does not fit perfectly, in every copy, so that no standard error is 0.
     * Each term is a product of columns. levels says which of them stand for one dummy per value, and absorb takes out the mean of each group.
     */
    boolean solid(Rows d,Column y,List<List<Column>> terms,Set<Column> levels,Column where,Column absorb){
        if(d==null||y==null||terms.size()>16)return false;long id=mix(mix(62,d.id),mix(y.id,mix(where==null?0:where.id,absorb==null?0:absorb.id)));
        for(List<Column> t:terms){if(gone(t))return false;id=mix(mix(id,t),t.size());for(Column c:t){id=mix(id,levels.contains(c)?1:2);if(village(9,d,c,List.of(),where,1)==0)return false;}}
        return ask(id,false,()->{
            int[] s=d.start();double many=1;
            for(List<Column> t:terms){double now=1;for(Column c:t)if(levels.contains(c))now*=d.steps(c).length-1;many+=now;if(many>61)throw new Unknown();}
            // With forty dummies for the years, a few copies have to do. The number depends on this question alone, so the answer is the same after every key.
            int some=(int)Math.max(3,Math.min(reps,reps*6e6/(many*many*s[reps]+1)));some=Math.min(some,reps);
            int n=s[some];double[] v=Arrays.copyOf(d.get(y),n),w=where==null?null:d.get(where);boolean[] in=new boolean[n];for(int i=0;i<n;i++)in[i]=(w==null||w[i]!=0)&&!Double.isNaN(v[i]);
            List<double[]> all=new ArrayList<>();List<Boolean> dense=new ArrayList<>();
            for(List<Column> t:terms){
                List<double[]> now=new ArrayList<>();double[] ones=new double[n];Arrays.fill(ones,1);now.add(ones);boolean flat=true;
                for(Column c:t){
                    double[] a=d.get(c);for(int i=0;i<n;i++)if(Double.isNaN(a[i]))in[i]=false;List<double[]> next=new ArrayList<>();
                    if(!levels.contains(c)){for(double[] z:now){double[] m=new double[n];for(int i=0;i<n;i++)m[i]=z[i]*a[i];next.add(m);}}
                    else{
                        flat=false;boolean first=true;
                        for(double x:d.steps(c)){if(!first)for(double[] z:now){double[] m=new double[n];for(int i=0;i<n;i++)if(a[i]==x)m[i]=z[i];next.add(m);}first=false;}
                    }
                    now=next;if(now.size()+all.size()>60)throw new Unknown();
                }
                all.addAll(now);for(int i=0;i<now.size();i++)dense.add(flat);
            }
            int k=all.size();all.add(v);dense.add(true);double[] out=new double[reps];
            if(absorb!=null){
                int[][] g=groups(d,List.of(absorb));double[] a=d.get(absorb);for(int i=0;i<n;i++)if(Double.isNaN(a[i]))in[i]=false;
                for(int c=0;c<=k;c++){double[] x=all.get(c),m=x.clone();for(int j=0;j<g[3].length;j++){if(g[1][j]==g[1][j+1]||g[0][g[1][j]]>=n)continue;double sum=0;int z=0;for(int i=g[1][j];i<g[1][j+1];i++)if(in[g[0][i]]){sum+=x[g[0][i]];z++;}for(int i=g[1][j];i<g[1][j+1];i++)m[g[0][i]]-=z==0?0:sum/z;}all.set(c,m);}
            }
            double[][] x=all.toArray(new double[0][]);int[] at=new int[k+1];
            for(int r=0;r<reps;r++){
                if(r>=some){out[r]=1;continue;}
                double[] mean=new double[k+1],shift=new double[k+1];int rows=0;for(int i=s[r];i<s[r+1];i++)if(in[i])rows++;
                for(int p=0;p<=k;p++){double[] o=x[p];double sum=0;for(int i=s[r];i<s[r+1];i++)if(in[i])sum+=o[i];mean[p]=sum;}
                int free=rows-k-1;if(absorb!=null){Set<Double> z=new HashSet<>();double[] a=d.get(absorb);for(int i=s[r];i<s[r+1];i++)if(in[i])z.add(a[i]);free-=z.size()-1;}
                if(free<2)return new double[]{0};for(int p=0;p<=k;p++){mean[p]/=rows;if(dense.get(p))shift[p]=mean[p];}
                // Most dummies are 0 in a row, and those add nothing.
                double[][] a=new double[k+1][k+1];double[] z=new double[k+1];
                for(int i=s[r];i<s[r+1];i++)if(in[i]){int f=0;for(int p=0;p<=k;p++){double o=x[p][i]-shift[p];if(o!=0){z[f]=o;at[f++]=p;}}for(int p=0;p<f;p++){double[] l=a[at[p]];double o=z[p];for(int q=0;q<=p;q++)l[at[q]]+=o*z[q];}}
                for(int p=0;p<=k;p++)for(int q=0;q<=p;q++){a[p][q]-=rows*(mean[p]-shift[p])*(mean[q]-shift[q]);a[q][p]=a[p][q];}
                double[] whole=new double[k+1];for(int p=0;p<=k;p++)whole[p]=a[p][p];
                for(int p=0;p<=k;p++){
                    if(!(a[p][p]>1e-8*whole[p])||whole[p]<=1e-12*(1+mean[p]*mean[p])*rows)return new double[]{0};
                    for(int o=p+1;o<=k;o++){double f=a[o][p]/a[p][p];if(f!=0)for(int q=p;q<=k;q++)a[o][q]-=f*a[p][q];}
                }
                out[r]=1;
            }
            return out;
        })>=1;
    }
    private interface Question {double[] ask();}
    /** The same question about the same text has the same answer, so it is kept from one key to the next. */
    private static final Map<Long,Double> ANSWERS=Collections.synchronizedMap(new LinkedHashMap<>(256,.75f,true){private static final long serialVersionUID=1;@Override protected boolean removeEldestEntry(Map.Entry<Long,Double> e){return size()>4000;}});
    private double ask(long id,boolean chance,Question q){return ask(id,chance,true,q);}
    /** How often the lines at hand make new data: 500 in a loop with 500 rounds. What rarely happens in one round happens in one of them. */
    double rounds=1;
    private double ask(long id,boolean chance,boolean counts,Question q){
        id=mix(id,reps);if(chance&&rounds>1)id=mix(id,Double.doubleToLongBits(rounds));Double old=ANSWERS.get(id);if(old!=null)return old;
        tidy();double x;try{double[] m=q.ask();x=least(m,chance);if(chance&&counts&&x<2)x=Math.max(x,few(m));}catch(Unknown|StackOverflowError e){x=-1;}
        ANSWERS.put(id,x);return x;
    }
    /**
     * Small groups. A group that had x rows is empty in another draw with a chance of about exp(-x), and has a single row with x*exp(-x).
     * The sum over all groups is the chance that a new draw has such a group somewhere. It has to stay below 3 in 1,000.
     */
    private double few(double[] m){
        if(m.length<reps)return 0;
        double low=Range.INF,mean=0,var=0;for(double x:m){low=Math.min(low,x);mean+=x/m.length;}
        if(low<1)return 0;
        double wide=1;if(m.length==reps){for(double x:m)var+=(x-mean)*(x-mean)/(reps-1);wide=Math.max(1,var/mean);}
        double none=0,one=0;for(double x:m){double y=x/wide,z=Math.exp(-y);none+=Math.pow(z,1.7)/reps;one+=Math.pow(z*(1+y),1.7)/reps;}
        // One number per draw: sixteen of them can all be far from 0 by luck, so the average has to agree. The less they differ, the less can 0 come up.
        if(m.length==reps&&var>0){double q=Math.min(1,1.6*var/mean+.05),y=q>=1?mean/wide:-mean*Math.log(q)/(1-q),z=Math.exp(-y);none=Math.max(none,z);one=Math.max(one,z*(1+mean/q));}
        if(rounds>1){if(m.length==reps){double y=mean/wide;none=Math.exp(-y);one=none*(1+y);}none*=rounds;one*=rounds;}
        return none>=.003?0:low<2||one>=.003?1:2;
    }
    /** The number that a new draw of the data does not fall below. A count of 40 has a spread of about 6, so 40 is far from 0 and 8 is not. */
    static double least(double[] m,boolean chance){
        if(m.length==0)return 0;
        double low=Range.INF,high=-Range.INF,mean=0,var=0;for(double x:m){low=Math.min(low,x);high=Math.max(high,x);mean+=x/m.length;}
        if(!chance)return low;
        if(low<1)return 0;if(low==high)return Math.max(0,low-2);
        for(double x:m)var+=(x-mean)*(x-mean)/Math.max(1,m.length-1);
        double far=6.5*(1+1.2/Math.sqrt(m.length))*Math.sqrt(var/mean)/2,a=Math.sqrt(mean)-far,b=Math.sqrt(low)-1.4;
        return a<=0||b<=0?0:Math.floor(Math.min(a*a,b*b)+1e-9);
    }
    /** The number of rows where this holds. */
    double count(Rows d,Column c){
        if(d==null||c==null)return 0;
        return village(ask(mix(mix(51,d.id),c.id),d.chance||c.chance,()->{double[] x=d.get(c),m=new double[reps];int[] s=d.start();for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++)if(x[i]!=0)m[r]++;return m;}),d,c,List.of(),c,0);
    }
    /** The same, but 0 where the condition holds in every row of every draw and is about a few numbers only: it can fail in all rows at once, and these draws don't show how often. */
    double shown(Rows d,Column c,Column fact,List<Column> about){
        if(d==null||c==null||fact==null)return 0;if(village(9,d,c,List.of(),c,0)==0)return 0;
        return ask(mix(mix(mix(66,d.id),mix(c.id,fact.id)),about),d.chance||c.chance,()->{
            double[] x=d.get(c),y=d.get(fact),m=new double[reps];int[] s=d.start();boolean full=fact.chance;for(int r=0;r<reps;r++)for(int i=s[r];i<s[r+1];i++){if(x[i]!=0)m[r]++;full&=y[i]!=0;}
            if(full)for(Column q:about)if(q.chance&&alike(d,d.get(q)))return new double[]{0};
            return m;
        });
    }
    /** In one of the draws, this column has fewer than 12 different numbers. */
    private boolean alike(Rows d,double[] v){
        int[] s=d.start();for(int r=0;r<reps;r++){Set<Double> z=new HashSet<>();for(int i=s[r];i<s[r+1]&&z.size()<12;i++)if(!Double.isNaN(v[i]))z.add(v[i]);if(z.size()<12)return true;}
        return false;
    }
    /** The number of rows of each group in which x is known. -1 where nobody can say. */
    double there(Rows d,Column x,List<Column> by,Column where){
        if(d==null||x==null||gone(by))return -1;
        double n=there(d,x,by,where,58);if(n==0&&x.chance&&stated(x,0))n=there(d,x,by,where,59);if(n>=1&&n<=2&&x.chance)n=Math.min(n,seldom(d,x,by,where));n=village(n,d,x,by,where,0);if(n>=1&&(shaky(x,0)||shaky(where,0)))return 0;return n>=1?n:Math.max(n,scattered(d,x,by,where));
    }
    /**
     * 20 rows that each have a value with a chance of 1 in 5: all are empty with a chance of .8^20, and that is 1 in 87.
     * Sixteen draws can miss this by luck, so it is calculated from the share of filled rows as well. A row that is filled in every draw is no matter of chance.
     */
    private double seldom(Rows d,Column x,List<Column> by,Column where){
        return ask(mix(mix(mix(67,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            int[][] g=groups(d,by);if(g[3].length!=reps)return new double[]{2};
            double[] v=d.get(x),w=where==null?null:d.get(where);int most=0;for(int k=0;k<reps;k++)most=Math.max(most,g[1][k+1]-g[1][k]);
            int[] times=new int[most];double all=0;for(int k=0;k<reps;k++)for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])){times[i-g[1][k]]++;all++;}}
            double rows=0;for(int z:times){if(z==reps)return new double[]{2};if(z>0)rows++;}
            double p=all/reps/rows,none=Math.pow(1-p,rows),one=none+rows*p*Math.pow(1-p,rows-1);
            return new double[]{none>=.003?0:one>=.003?1:2};
        });
    }
    /**
     * Six villages, and each is treated with a chance of 1 in 2: none is with a chance of 1 in 64, however many people live there.
     * Rows that are filled in the same draws and empty in the same draws belong together. 0 where all can be empty at once.
     */
    private double clustered(Rows d,Column x,List<Column> by,Column where,int what){
        return ask(mix(mix(mix(71+what,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            double[] free={9};int[][] g=groups(d,by);int all=g[3].length,many=all/reps;if(reps>60||reps<4||many<1||many*reps!=all)return free;for(int k=many;k<all;k++)if(g[1][k+1]-g[1][k]!=g[1][k%many+1]-g[1][k%many])return free;
            Set<Double> odds=new TreeSet<>();Set<Column> seen=new HashSet<>();odds(x,odds,seen,0);odds(where,odds,seen,0);
            double[] v=d.get(x),w=where==null?null:d.get(where);double now=together(g[0],g[1],many,v,w,what,odds);
            // sort puts rows of the same village in another order in each draw. The place that they had before can say which rows belong together.
            int[] home=now==0?null:home(d);if(home==null)return new double[]{now};
            long[] key=new long[home.length];int[] rows=new int[home.length];for(int k=0;k<all;k++){for(int i=g[1][k];i<g[1][k+1];i++)key[i]=(long)home[g[0][i]]<<32|g[0][i];Arrays.sort(key,g[1][k],g[1][k+1]);}for(int i=0;i<rows.length;i++)rows[i]=(int)key[i];
            return new double[]{Math.min(now,together(rows,g[1],many,v,w,what,odds))};
        });
    }
    /** The shares that the do-file names: treat = runiform() < .5 treats one half, also where these few draws treated less. */
    private static void odds(Column c,Set<Double> out,Set<Column> seen,int depth){
        if(c==null||!c.chance||depth>12||seen.size()>60||!seen.add(c))return;
        for(Expression e:c.said){List<Double> cuts=new ArrayList<>();odds(e,out,cuts);for(double a:cuts)for(double b:cuts)if(a<b)odds(b-a,out);}
        for(Column x:c.behind)odds(x,out,seen,depth+1);
    }
    private static void odds(double p,Set<Double> out){if(p>0&&p<1){out.add(p);out.add(1-p);}}
    private static void odds(Expression e,Set<Double> out,List<Double> cuts){
        List<Expression> p=e.parts;
        if(e.kind==Kind.COMPARE&&p.size()==2)for(Expression x:p){double c=plain(x);if(c>0&&c<1){cuts.add(c);odds(c,out);}}
        else if(e.kind==Kind.CALL&&e.text.equals("rbinomial")&&p.size()==2&&plain(p.get(0))==1)odds(plain(p.get(1)),out);
        else if(e.kind==Kind.CALL&&e.text.equals("runiformint")&&p.size()==2)odds(1/(plain(p.get(1))-plain(p.get(0))+1),out);
        else if(e.kind==Kind.CALL&&(e.text.equals("irecode")||e.text.equals("inrange")))for(int i=1;i<p.size();i++){double c=plain(p.get(i));if(c>0&&c<1){cuts.add(c);odds(c,out);}}
        else if(e.kind==Kind.PRODUCT&&p.size()==2&&(p.get(0).kind==Kind.CALL||p.get(1).kind==Kind.CALL))for(Expression x:p)odds(1/plain(x),out);
        for(Expression x:p)odds(x,out,cuts);
    }
    /** .5 or 1/3 */
    private static double plain(Expression e){return e.kind==Kind.NUMBER?Table.number(e):e.kind==Kind.QUOTIENT&&e.parts.size()==2?plain(e.parts.get(0))/plain(e.parts.get(1)):Double.NaN;}
    /** 0: all rows of a group can be empty at once, or have the same value. 9: the rows don't belong together. Otherwise they do, and the chance is too small to matter. */
    private double together(int[] row,int[] begin,int many,double[] v,double[] w,int what,Set<Double> odds){
        Map<Double,List<double[]>> pools=new TreeMap<>();boolean one=false,varied=false,named=true;int bare=0;
        for(int j=0;j<many;j++){
            int size=begin[j+1]-begin[j];long[] in=new long[size];Set<Double> values=what==1?new TreeSet<>():null;boolean whole=true;
            for(int k=0;k<reps;k++){
                boolean some=false;for(int i=0;i<size;i++){int q=row[begin[k*many+j]+i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])&&(what!=2||v[q]!=0)){in[i]|=1L<<k;some=true;if(values!=null&&values.size()<7)values.add(v[q]);}}
                // Bad luck of 1 in 4096 also happens in sixteen draws. Once, and only where the do-file names the share, it is no proof.
                if(!some&&++bare>1)return 0;
            }
            double[] y=bunched(in,size);if(y!=null){pools.computeIfAbsent(Double.NaN,z->new ArrayList<>()).add(y);one|=y[2]<2;}else for(int i=0;i<size&&whole;i++)whole=in[i]==0||in[i]==(1L<<reps)-1;
            if(y==null&&!whole&&size>1)return bare>0?0:9;if(values==null)continue;if(values.size()>6){varied=true;continue;}if(values.size()<2)return bare>0?0:9;
            // All villages can get the same treatment.
            for(double z:values){
                Arrays.fill(in,0);for(int k=0;k<reps;k++){boolean some=false;for(int i=0;i<size;i++){int q=row[begin[k*many+j]+i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])&&v[q]!=z){in[i]|=1L<<k;some=true;}}if(!some&&++bare>1)return 0;}
                y=bunched(in,size);if(y!=null)pools.computeIfAbsent(z,o->new ArrayList<>()).add(y);
            }
        }
        // Sixteen draws of 6 villages can have more treated ones than the next draws, so the share is taken a bit lower. Strata with about the same share are looked at together.
        double none=0;for(List<double[]> p:pools.values()){
            double sum=0,units=0;for(double[] y:p){sum+=y[0]*y[1];units+=y[1];}double share=sum/units;boolean same=true;for(double[] y:p)same&=Math.abs(y[0]-share)<=2.5*Math.sqrt(share*(1-share)/(y[1]*reps));
            for(double[] y:p){
                double q=same?share:y[0],n=same?units:y[1],off=Math.sqrt(q*(1-q)/(n*reps)),less=Math.max(q*.5,q-off),near=3.5*off,far=near;for(double z:odds)if(Math.abs(z-q)<near){near=Math.abs(z-q);less=z;}named&=near<far;
                none+=Math.pow(1-less,y[1]);
            }
        }
        return none>=.003||bare>0&&(!named||pools.isEmpty()||varied)?0:pools.isEmpty()||varied?9:one?1:2;
    }
    /** Where each row stood before the data were sorted, as long as sorting did nothing else. Null: where it stands now. */
    private int[] home(Rows d){
        int[] at=null;Rows r=d;
        for(int step=0;r.above!=null&&step<60;step++){
            r.make();int[] f=r.from;if(f==null||r.above.size()!=f.length)break;boolean[] got=new boolean[f.length];boolean moved=true;for(int x:f){if(x<0||got[x]){moved=false;break;}got[x]=true;}if(!moved)break;
            int[] z=new int[f.length];for(int i=0;i<z.length;i++)z[i]=f[at==null?i:at[i]];at=z;r=r.above;
        }
        return at;
    }
    /** The share of the villages that are filled, how many villages there are, and how many rows each of them has. Null where the rows don't belong together. */
    private double[] bunched(long[] in,int size){
        long full=(1L<<reps)-1;Set<Long> kinds=new HashSet<>();double rows=0,all=0;for(int i=0;i<size;i++){long z=in[i];if(z==full)return null;if(z!=0){rows++;all+=Long.bitCount(z);kinds.add(z);}}
        if(size<4||rows==0||kinds.size()>=rows*.5)return null;
        // Two villages can have the same pattern by chance, the more so the rarer the treatment is. So the number of patterns says how many villages there are.
        double share=all/reps/rows,p=share;for(int k=0;k<30;k++)p=share*(1-Math.pow(1-p,reps));p=Math.min(.999999,Math.max(1e-6,p));
        double low=kinds.size(),high=size;for(int k=0;k<40;k++){double u=(low+high)/2,seen=0,ways=1;for(int j=1;j<=reps;j++){ways=ways*(reps-j+1)/j;double one=Math.pow(p,j)*Math.pow(1-p,reps-j)/(1-Math.pow(1-p,reps));seen+=ways*-Math.expm1(u*Math.log1p(-Math.min(one,.999999)));}if(seen<kinds.size())low=u;else high=u;}
        double many=(low+high)/2;return new double[]{share,many,rows/many};
    }
    /**
     * Villages in regions that were drawn, or villages of which chance has dropped some people. Here the rows of one draw don't stand where those of the next one stand,
     * but each row can be traced to the village from which expand made it. 0 where a group can lose all of its villages, and 9 where nobody can say.
     */
    private double traced(Rows d,Column x,List<Column> by,Column where,int what){
        return ask(mix(mix(mix(80+what,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            double[] free={9};if(force!=null||reps<4)return free;Set<Column> own=leaves(x),also=leaves(where);for(Column b:by)for(Column l:leaves(b))if(own.contains(l)||also.contains(l))return free;
            int[][] g=groups(d,by);double[] v=d.get(x),w=where==null?null:d.get(where);boolean[] full=new boolean[v.length];for(int i=0;i<full.length;i++)full[i]=(w==null||w[i]!=0)&&!Double.isNaN(v[i])&&(what!=2||v[i]!=0);
            Set<Double> odds=new TreeSet<>();Set<Column> met=new HashSet<>();odds(x,odds,met,0);odds(where,odds,met,0);double none=0;int[] at=null;
            Set<Rows> end=new HashSet<>();met.clear();if(!apart(x,what==2,end,met,0)||!apart(where,true,end,met,0))return free;
            for(Rows r=d;r.above!=null&&!end.contains(r);r=r.above){r.make();if(r.from==null)break;at=at==null?r.from:onto(r.from,at);if(r.above.above==null||r.above.size()<r.size())none=Math.max(none,emptied(g,at,r.above,full,odds));}
            return new double[]{none*Math.max(1,rounds)>=.003?0:9};
        });
    }
    /** sort u, and gen treat = _n <= _N/2: who is treated is drawn, but how many are is not. The same number of full villages, or the same values, in each group of each draw. */
    private boolean steady(Rows d,Column x,List<Column> by,Column where,int what){
        Set<Rows> end=new HashSet<>();Set<Column> met=new HashSet<>();if(apart(x,what!=0,end,met,0)&apart(where,true,end,met,0)&&end.isEmpty())return false;
        return ask(mix(mix(mix(83+what,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            int[][] g=groups(d,by);int all=g[3].length,many=all/reps;double[] no={0},yes={1};if(force!=null||many<1||many*reps!=all)return no;for(int k=0;k<all;k++)if(g[3][k]!=k/many)return no;
            double[] v=d.get(x),w=where==null?null:d.get(where);
            if(what==1){
                double[][] first=new double[many][];
                for(int k=0;k<all;k++){
                    double[] b=new double[g[1][k+1]-g[1][k]];int n=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q]))b[n++]=v[q];}
                    b=Arrays.copyOf(b,n);Arrays.sort(b);if(n<2||b[0]==b[n-1])return no;if(k<many)first[k]=b;else if(!Arrays.equals(b,first[k%many]))return no;
                }
                return yes;
            }
            int[] at=null;
            for(Rows r=d;;r=r.above){
                int[] full=new int[all],last=new int[r.size()];
                for(int k=0;k<all;k++)for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i],u=at==null?q:at[q];if(u<0)return no;if((w==null||w[q]!=0)&&!Double.isNaN(v[q])&&(what!=2||v[q]!=0)&&last[u]!=k+1){last[u]=k+1;full[k]++;}}
                boolean same=true;for(int k=0;k<all;k++)same&=full[k]>0&&full[k]==full[k%many];if(same)return yes;
                if(r.above==null)return no;r.make();if(r.from==null)return no;at=at==null?r.from:onto(r.from,at);
            }
        })==1;
    }
    /** Each row has a chance of its own. end receives the data above which that is no longer so. */
    private static boolean apart(Column c,boolean asked,Set<Rows> end,Set<Column> seen,int depth){
        if(c==null||!c.chance||!seen.add(c))return true;if(depth>40||asked&&c.tied)return false;if(c.placed)end.add(c.rows);
        for(Column x:c.roots==null?c.behind:c.roots)if(!apart(x,asked,end,seen,depth+1))return false;return true;
    }
    /** The chance that a group has no full row in a new draw, when all rows that come from one row of the data above count as one. 0 where nobody can say. */
    private double emptied(int[][] g,int[] at,Rows above,boolean[] full,Set<Double> odds){
        int[] s=above.start();int size=s[1];for(int r=0;r<reps;r++)if(s[r+1]-s[r]!=size)return 0;
        int groups=g[3].length,many=0;int[] last=new int[s[reps]],place=new int[at.length],begin=new int[groups+1],hits=new int[size];boolean[] some=new boolean[at.length];int[] slot=new int[s[reps]];
        for(int k=0;k<groups;k++){
            for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i],u=at[q];if(u<0)return 0;if(last[u]!=k+1){last[u]=k+1;slot[u]=many;place[many++]=u-s[g[3][k]];}some[slot[u]]|=full[q];}
            begin[k+1]=many;
        }
        // A village that no draw has filled is left out, and the share is corrected for those that only had bad luck.
        for(int i=0;i<many;i++)if(some[i])hits[place[i]]++;
        double all=0,filled=0;int[] lost=new int[reps];for(int k=0;k<groups;k++)for(int i=begin[k];i<begin[k+1];i++)if(hits[place[i]]>0){all++;if(some[i])filled++;else lost[g[3][k]]++;}
        if(all==0||filled==all)return 0;double share=filled/all,p=share;for(int k=0;k<40;k++)p=share*(1-Math.pow(1-p,reps));p=Math.min(.999999,Math.max(1e-6,p));
        // Where each draw loses the same number of villages, they were not lost one by one.
        boolean same=true;for(int z:lost)same&=z==lost[0];if(same&&all/reps*p*(1-p)>.4)return 0;
        double near=3.5*Math.sqrt(p*(1-p)/all),less=p;for(double z:odds)if(Math.abs(z-p)<near){near=Math.abs(z-p);less=z;}
        double more=1/(1-Math.pow(1-less,reps)),none=0;
        for(int k=0;k<groups;k++){int n=0;for(int i=begin[k];i<begin[k+1];i++)if(hits[place[i]]>0)n++;if(n>0)none+=Math.pow(1-less,n*more)/reps;}
        return none;
    }
    /** _n <= _N/2 leaves a region without a treated village where it has fewer than two. That chance follows from how many villages there are and how many a region gets. -1 where the numbers say something else. */
    private double ranked(int[][] g,int[] n,double[] m,double villages){
        int all=n.length,many=all/reps;if(many<1||many*reps!=all)return -1;for(int k=0;k<all;k++)if(g[3][k]!=k/many)return -1;
        for(double[] s:new double[][]{{1,2},{1,3},{2,3},{1,4},{3,4},{1,5},{2,5},{3,5},{4,5}}){
            boolean fits=true;for(int k=0;k<all&&fits;k++)fits=m[k]==Math.floor(n[k]*s[0]/s[1]+1e-9);if(!fits)continue;
            int need=(int)Math.ceil(s[1]/s[0]-1e-9);double none=0;
            for(int j=0;j<many;j++){double p=0;for(int k=j;k<all;k+=many)p+=n[k]/villages/reps;p=Math.min(.999999,p);double one=Math.pow(1-p,villages);for(int i=0;i<need;i++){none+=one;one*=(villages-i)/(i+1)*p/(1-p);}}
            return none;
        }
        return -1;
    }
    /** Half of the villages of each region get the treatment, and which region a village is in was drawn: a region with one village gets none. So the villages count, and not their rows. */
    private boolean crowded(Rows d,Column x,List<Column> by,Column where,int what){
        return ask(mix(mix(mix(94+what,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            int[][] g=groups(d,by);int all=g[3].length;double[] v=d.get(x),w=where==null?null:d.get(where),yes={1};int[] at=null;
            for(Rows r=d;r.above!=null;r=r.above){
                r.make();if(r.from==null)break;at=at==null?r.from:onto(r.from,at);if(r.above.size()>=r.size())continue;
                double[] m=new double[all];int[] n=new int[all],last=new int[r.above.size()],full=new int[last.length];double units=0,some=0;boolean same=true,half=true;int odd=0;
                for(int k=0;k<all;k++){
                    for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i],u=at[q];if(u<0)return yes;if(last[u]!=k+1){last[u]=k+1;n[k]++;}if(full[u]!=k+1&&(w==null||w[q]!=0)&&!Double.isNaN(v[q])&&(what!=2||v[q]!=0)){full[u]=k+1;m[k]++;}}
                    units+=n[k];some+=m[k];same&=m[k]==m[0];half&=2*m[k]>=n[k];if(n[k]%2==1)odd++;
                }
                // With _n <= ceil(_N/2), the only village of a region is treated.
                if(some>=.95*units||same||half&&odd>=3)continue;
                double risk=ranked(g,n,m,units/reps);if(risk>=0)return new double[]{risk*Math.max(1,rounds)>=.003?0:1};
                // Each village is full or not on its own. The share is taken a bit lower, because these are few draws.
                double q=some/units,less=Math.max(q*.5,q-Math.sqrt(q*(1-q)/units)),none=0;for(int k=0;k<all;k++)none+=Math.pow(1-less,n[k])/reps;
                if(none*Math.max(1,rounds)>=.003)return new double[]{0};
            }
            return yes;
        })==0;
    }
    /** What the draws say about n, once the rows of a village count as one. */
    private double village(double n,Rows d,Column x,List<Column> by,Column where,int what){
        if(what!=1&&(d.chance||x.chance||where!=null&&where.chance)&&closed(d,x,by,where,what))return 0;
        if(!x.chance&&(where==null||!where.chance))return n;double k=chance(by)?9:clustered(d,x,by,where,what);if(k==0&&steady(d,x,by,where,what))k=9;if(what!=1&&(k<0||k==9)&&(traced(d,x,by,where,what)==0||chance(by)&&crowded(d,x,by,where,what)))return 0;return k==0?0:k<0||k==9?n:Math.max(n,what==0?k:1);
    }
    /**
     * Where chance takes each value away on its own, a group loses all of them with the chance of one loss to the power of its size.
     * This only counts where the losses are spread over the groups as chance spreads them.
     */
    private double scattered(Rows d,Column x,List<Column> by,Column where){
        return ask(mix(mix(mix(65,d.id),by),mix(x.id,where==null?0:where.id)),false,()->{
            int[][] g=groups(d,by);double[] v=d.get(x),w=where==null?null:d.get(where),size=new double[g[3].length],lost=new double[size.length],no={0};double all=0,gone=0;
            for(int k=0;k<size.length;k++){
                for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if(w==null||w[q]!=0){size[k]++;if(Double.isNaN(v[q]))lost[k]++;}}
                if(size[k]==lost[k])return no;all+=size[k];gone+=lost[k];
            }
            if(size.length<30*reps||gone<30)return no;
            double q=gone/all,more=Math.min(1,q+4*Math.sqrt(q*(1-q)/all)),wide=0,none=0;for(int k=0;k<size.length;k++){double e=size[k]*q;wide+=(lost[k]-e)*(lost[k]-e)/(e*(1-q))/size.length;none+=Math.pow(more,size[k])/reps;}
            return new double[]{wide<=1.3&&none<.003?1:0};
        });
    }
    private double there(Rows d,Column x,List<Column> by,Column where,int what){
        return ask(mix(mix(mix(what,d.id),by),mix(x.id,where==null?0:where.id)),d.chance||x.chance||chance(by)||where!=null&&where.chance,()->{
            int[][] g=groups(d,by);double[] v=d.get(x),w=where==null?null:d.get(where),m=new double[g[3].length];
            // One number for the whole group, such as its standard deviation, is there or missing in all of its rows at once. Ten rows of it say no more than one.
            // The same holds for a column that r(min) has filled. Where no draw misses a value, the draws don't show how values get lost.
            boolean full=true,flat=true,same=true;double any=Double.NaN;
            for(int k=0;k<m.length;k++){
                double one=Double.NaN;
                for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if(w!=null&&w[q]==0)continue;if(Double.isNaN(v[q])){full=false;continue;}m[k]++;if(Double.isNaN(one))one=v[q];else flat&=one==v[q];}
                if(Double.isNaN(any))any=one;else same&=Double.isNaN(one)||one==any;
            }
            return what!=59&&x.chance&&(flat&&(full||!same)||full&&alike(d,v))?new double[]{0}:m;
        });
    }
    /** The number of rows in a group. */
    double size(Rows d,List<Column> by){
        if(d==null||gone(by))return 0;
        return ask(mix(mix(52,d.id),by),d.chance||chance(by),()->{int[][] g=groups(d,by);double[] m=new double[g[3].length];for(int k=0;k<m.length;k++)m[k]=g[1][k+1]-g[1][k];return m;});
    }
    /** How many rows of each group do not have the value that is most frequent there. With one of them, the standard deviation is above 0. */
    double varied(Rows d,Column x,List<Column> by,Column where){
        if(d==null||x==null||gone(by))return -1;double told=village(-1,d,x,by,where,1);if(told==0)return 0;
        double seen=ask(mix(mix(mix(53,d.id),by),mix(x.id,where==null?0:where.id)),d.chance||x.chance||chance(by)||where!=null&&where.chance,()->{
            int[][] g=groups(d,by);double[] v=d.get(x),w=where==null?null:d.get(where),m=new double[g[3].length],b=new double[v.length];
            for(int k=0;k<m.length;k++){
                int n=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q]))b[n++]=v[q];}
                m[k]=n-most(b,n);
            }
            // expand 20 makes twenty rows of a village, and one village says no more than one number.
            if(x.chance){int[] apart=units(d,x,g,v,w);if(apart!=null)for(int k=0;k<m.length;k++)m[k]=Math.min(m[k],apart[k]);}
            // The mean of a village stands in all of its rows, and it is still one number.
            if(x.chance){
                if(blocks(d,v))for(int k=0;k<m.length;k++){Set<Double> own=new HashSet<>();for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])&&own.add(v[q])&&own.size()>m[k]+1)break;}m[k]=Math.min(m[k],Math.max(0,own.size()-1));}
            }
            // Regions of six and seven villages, the same in every draw: nothing here depends on chance.
            if(!d.bylot&&!chance(by)&&(where==null||!where.chance)&&same(m,g[3])){double low=Range.INF;for(double z:m)low=Math.min(low,z);if(low>=2||low==1&&x.chance&&untied(g,v,w))return new double[]{low+2};}
            // Two different rows are needed, and with 4 rows on average, a draw with one row or none is more frequent than one with none among 3.
            if(d.chance||x.chance||chance(by)||where!=null&&where.chance){double low=Range.INF,high=0;for(double z:m){low=Math.min(low,z);high=Math.max(high,z);}if(low!=high)for(int k=0;k<m.length;k++)m[k]=m[k]<1?0:m[k]+1-Math.log(m[k]+2);}
            return m;
        });
        return told>0?Math.max(1,seen):seen;
    }
    /** In each copy, the same number of rows share a value: six rows for each of nine villages. A yes or no is spread in another way each time. */
    private boolean blocks(Rows d,double[] v){
        int[] s=d.start();int[] first=null;Set<Double> all=new HashSet<>();
        for(int r=0;r<reps;r++){
            Map<Double,Integer> n=new HashMap<>();for(int i=s[r];i<s[r+1];i++)if(!Double.isNaN(v[i]))n.merge(v[i],1,Integer::sum);
            int[] z=new int[n.size()];int k=0;for(int x:n.values())z[k++]=x;Arrays.sort(z);if(z.length<2||first!=null&&!Arrays.equals(z,first))return false;first=z;if(all.size()<=20)all.addAll(n.keySet());
        }
        return all.size()>20;
    }
    /** No number of one group ever comes back in another: these are measured, so two of them are never the same. */
    private static boolean untied(int[][] g,double[] v,double[] w){
        Set<Double> all=new HashSet<>();int sum=0;
        for(int k=0;k<g[3].length;k++){Set<Double> own=new HashSet<>();for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q]))own.add(v[q]);}sum+=own.size();all.addAll(own);if(all.size()<sum)return false;}
        return sum>20;
    }
    /** Each copy of the data has the same groups with the same numbers. */
    private boolean same(double[] m,int[] copy){
        if(m.length%reps!=0||m.length==0)return false;int n=m.length/reps;for(int k=0;k<m.length;k++)if(copy[k]!=k/n||m[k]!=m[k%n])return false;return true;
    }
    /** For each group the number of random numbers behind this column: ten rows of a village have one. Null: nobody can say. */
    private int[] spread(Rows d,Column x,int[][] g,double[] w){
        Set<Column> all=leaves(x);int n=d.size();if(force!=null||all.isEmpty()||all.size()>6||(double)n*all.size()>5e6)return null;int[] out=new int[g[3].length];
        for(Column l:all){
            int[] at;try{at=path(null,d,x,l,0);}catch(Unknown e){return null;}if(at==null)return null;
            for(int k=0;k<out.length;k++){Set<Integer> own=new HashSet<>();for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if(w!=null&&w[q]==0)continue;if(at[q]<0)return null;own.add(at[q]);}out[k]=Math.max(out[k],own.size());}
        }
        return out;
    }
    /** For each group the number of random numbers behind those rows that do not have the most frequent value. Null: nobody can say. */
    private int[] units(Rows d,Column x,int[][] g,double[] v,double[] w){
        Set<Column> all=leaves(x);int n=v.length;if(force!=null||all.isEmpty()||all.size()>6||(double)n*all.size()>5e6)return null;int[] out=new int[g[3].length];double[] b=new double[n];
        for(Column l:all){
            int[] at;try{at=path(null,d,x,l,0);}catch(Unknown e){return null;}if(at==null)return null;Map<Integer,Integer> seen=new HashMap<>();
            for(int k=0;k<out.length;k++){
                int c=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q]))b[c++]=v[q];}
                double mode=mode(b,c);int many=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])&&v[q]!=mode){if(at[q]<0)return null;Integer old=seen.put(at[q],k);if(old==null||old!=k)many++;}}
                out[k]=Math.max(out[k],many);
            }
        }
        return out;
    }
    private static double mode(double[] b,int n){Arrays.sort(b,0,n);int most=0;double r=Double.NaN;for(int i=0,j;i<n;i=j){j=i+1;while(j<n&&b[j]==b[i])j++;if(j-i>most){most=j-i;r=b[i];}}return r;}
    private static int most(double[] b,int n){Arrays.sort(b,0,n);int most=0;for(int i=0,j;i<n;i=j){j=i+1;while(j<n&&b[j]==b[i])j++;most=Math.max(most,j-i);}return most;}
    /** How many rows of each group hold a number other than 0, beyond this share of them. */
    double filled(Rows d,Column x,List<Column> by,Column where,double share){
        if(d==null||x==null||gone(by)||share==0&&village(9,d,x,by,where,2)==0)return 0;
        return ask(mix(mix(mix(54,d.id),by),mix(mix(x.id,where==null?0:where.id),Double.doubleToLongBits(share))),d.chance||x.chance||chance(by)||where!=null&&where.chance,share==0,()->{
            int[][] g=groups(d,by);double[] v=d.get(x),w=where==null?null:d.get(where),m=new double[g[3].length];
            boolean flat=x.chance&&m.length==reps;double sum=0,two=0;
            for(int k=0;k<m.length;k++){int n=0,full=0;double one=Double.NaN;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if((w==null||w[q]!=0)&&!Double.isNaN(v[q])){n++;if(v[q]!=0)full++;if(n==1)one=v[q];else flat&=one==v[q];}}m[k]=full-share*n;sum+=one;two+=one*one;}
            // The same number in all rows, such as iqr(x): a thousand rows of it say no more than one. It has to stay far from 0.
            if(flat&&sum==sum){double mean=sum/reps,var=Math.max(0,two/reps-mean*mean);if(Math.abs(mean)<3.5*Math.sqrt(var))return new double[]{0};}
            return m;
        });
    }
    /** The same as varied, for every stretch of so many rows from this row on. */
    double windows(Rows d,Column x,int width,int from){
        if(d==null||x==null||width<2||width>400)return 0;
        return ask(mix(mix(55,d.id),mix(x.id,width*100000L+from)),d.chance||x.chance,()->{
            double[] v=d.get(x),b=new double[width];int[] s=d.start();double[] m=new double[Math.max(1,d.size())];int k=0;
            for(int r=0;r<reps;r++)for(int i=s[r]+from-1;i+width<=s[r+1];i++){int n=0;for(int j=i;j<i+width;j++)if(!Double.isNaN(v[j]))b[n++]=v[j];m[k++]=n-most(b,n);}
            return Arrays.copyOf(m,k);
        });
    }
    /** For each value of these variables, the number of rows with y and without y, whichever is smaller. A variable with three or more numbers cannot be left out of a logit. */
    double apart(Rows d,Column y,List<Column> x,boolean level,Column where){
        if(d==null||y==null||gone(x))return 0;
        return ask(mix(mix(mix(56,d.id),x),mix(mix(y.id,where==null?0:where.id),level?1:2)),true,()->{
            int[][] g=groups(d,x);double[] v=d.get(y),w=where==null?null:d.get(where),c=d.get(x.get(0)),all=new double[g[3].length];double[] rows=new double[all.length];
            for(int k=0;k<all.length;k++){int a=0,b=0;for(int i=g[1][k];i<g[1][k+1];i++){int q=g[0][i];if(w!=null&&w[q]==0||Double.isNaN(v[q])||Double.isNaN(c[q]))continue;if(v[q]!=0)a++;else b++;}all[k]=Math.min(a,b);rows[k]=a+b;}
            double[] m=new double[all.length];int n=0;
            for(int k=0,j;k<all.length;k=j){
                j=k;double least=Range.INF,sum=0,one=0,two=0;while(j<all.length&&g[3][j]==g[3][k]){if(rows[j]>0){least=Math.min(least,all[j]);sum+=rows[j];if(rows[j]>one){two=one;one=rows[j];}else two=Math.max(two,rows[j]);}j++;}
                if(level)for(int q=k;q<j;q++){if(rows[q]>0)m[n++]=all[q];}else m[n++]=Math.max(least==Range.INF?0:least,sum-one-two);
            }
            return Arrays.copyOf(m,n);
        });
    }
    /** drop if closed, where one school in 300 closes: sixteen draws can all be without one, and yet one draw in twenty loses a school. */
    private boolean rarely(Rows d,List<Column> by){
        if(!d.chance)return false;
        return ask(mix(mix(93,d.id),by),false,()->{
            double none=0;
            for(Rows r=d;r.above!=null;r=r.above){
                Column c=r.keep;if(c==null||!c.chance)continue;Set<Double> odds=new TreeSet<>();odds(c,odds,new HashSet<>(),0);Set<Column> l=leaves(c);if(odds.isEmpty()||l.size()!=1)continue;
                // The villages for which one number was drawn.
                Rows a=r.above,own=l.iterator().next().rows;int[] at=null;Rows z=a;for(;z!=own&&z.above!=null;z=z.above){z.make();if(z.from==null)break;at=at==null?z.from:onto(z.from,at);}if(z!=own)continue;
                int[][] g=groups(a,by);double[] x=a.get(c);double all=own.size(),lost=0;for(double y:x)if(y==0)lost++;
                double q=lost/Math.max(1,x.length),p=0,near=Range.INF;for(double o:odds){double e=Math.abs(o-q);if(o<=.1&&e<near&&e<=3.5*Math.sqrt(o*(1-o)/all)){near=e;p=o;}}
                if(p==0)continue;for(int k=0;k<g[3].length;k++){Set<Integer> units=new HashSet<>();for(int i=g[1][k];i<g[1][k+1];i++)units.add(at==null?g[0][i]:at[g[0][i]]);none+=Math.pow(p,units.size())/reps;}
            }
            return new double[]{none*Math.max(1,rounds)>=.003?0:1};
        })==0;
    }
    /** The number of rows for each pair of values of these variables, also for pairs that do not occur. */
    double grid(Rows d,List<Column> by,Column where){
        if(d==null||gone(by)||by.size()<2||rarely(d,by))return 0;
        return ask(mix(mix(mix(57,d.id),by),where==null?0:where.id),d.chance||chance(by)||where!=null&&where.chance,()->{
            Column use=where;int[][] g=groups(d,by);double[] w=use==null?null:d.get(use);double[] each=new double[g[3].length];for(int k=0;k<each.length;k++)for(int i=g[1][k];i<g[1][k+1];i++)if(w==null||w[g[0][i]]!=0)each[k]++;
            for(Column c:by)if(c.chance){int[] apart=spread(d,c,g,w);if(apart!=null)for(int k=0;k<each.length;k++)each[k]=Math.min(each[k],apart[k]);}
            double[] cells=new double[reps],found=new double[reps];Arrays.fill(cells,1);for(int k=0;k<each.length;k++)if(each[k]>0)found[g[3][k]]++;
            for(Column c:by){double[] v=d.get(c);int[] s=d.start();for(int r=0;r<reps;r++){Set<Double> have=new HashSet<>();for(int i=s[r];i<s[r+1];i++)if(w==null||w[i]!=0)have.add(v[i]);cells[r]*=have.size();}}
            for(int r=0;r<reps;r++)if(found[r]!=cells[r])return new double[]{0};
            int n=0;double[] m=new double[each.length];for(double x:each)if(x>0)m[n++]=x;return Arrays.copyOf(m,n);
        });
    }
    /** Distinct finite values on deterministic rows with at least one missing
     * measurement. Never use simulated draws to certify a recode gap. */
    double[] measuredWithHoles(Rows d,Column c){
        if(d==null||c==null||d.chance||d.bylot||c.chance||force!=null)return null;
        try{return holes(d,c)?d.steps(c):null;}
        catch(Unknown|StackOverflowError e){return null;}
    }
    /** The different numbers in a column, when they are the same in every copy. */
    double[] values(Rows d,Column c){
        if(d==null||c==null)return null;
        try{
            double[] v=d.get(c);int[] s=d.start();TreeSet<Double> all=null;
            for(int r=0;r<reps;r++){TreeSet<Double> t=new TreeSet<>();for(int i=s[r];i<s[r+1];i++){if(Double.isNaN(v[i]))return null;t.add(v[i]);if(t.size()>200)return null;}if(all==null)all=t;else if(!all.equals(t))return null;}
            double[] m=new double[all.size()];int k=0;for(double x:all)m[k++]=x;return m;
        }catch(Unknown e){return null;}
    }
    /** Some of the drawn copies have no number: x^x was too large to store. */
    boolean holes(Rows d,Column c){
        if(d==null||c==null)return false;tidy();
        try{for(double x:d.get(c))if(Double.isNaN(x))return true;}catch(Unknown|StackOverflowError e){return false;}return false;
    }
    /** The draws come so near to this number that another one is rounded to it, with a chance of 3 in 1,000 or more. The fifty nearest ones show how fast they thin out. */
    boolean near(Rows d,Column c,double end,double step){
        if(d==null||c==null||!c.chance)return false;
        return ask(mix(mix(mix(91,d.id),c.id),Double.doubleToLongBits(end+step)),false,()->{
            double[] v=d.get(c),g=new double[v.length];int n=0;for(double x:v)if(!Double.isNaN(x))g[n++]=Math.abs(x-end);
            Arrays.sort(g,0,n);if(n==0)return new double[]{1};if(g[0]<step)return new double[]{0};int k=Math.min(50,n/20);if(k<5||g[0]==g[k])return new double[]{1};
            double sum=0;for(int i=0;i<k;i++)sum+=Math.log(g[k]/g[i]);
            return new double[]{(double)k/reps*Math.pow(step/g[k],k/sum)*Math.max(1,rounds)>=.003?0:1};
        })==0;
    }
    /** The lowest and the highest number that was drawn, or null. */
    double[] ends(Rows d,Column c){
        if(d==null||c==null)return null;
        long id=mix(mix(mix(61,d.id),c.id),reps);Double a=ANSWERS.get(id),b=ANSWERS.get(id+1);
        if(a==null||b==null){
            double lo=Range.INF,hi=-Range.INF;tidy();
            try{for(double x:d.get(c))if(!Double.isNaN(x)){lo=Math.min(lo,x);hi=Math.max(hi,x);}}catch(Unknown|StackOverflowError e){lo=Range.INF;hi=-Range.INF;}
            ANSWERS.put(id,a=lo);ANSWERS.put(id+1,b=hi);
        }
        return a>b?null:new double[]{a,b};
    }
}
