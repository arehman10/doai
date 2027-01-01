package doai;

import doai.Expression.Kind;
import doai.Table.Made;
import doai.Table.Val;
import java.util.*;

/** Direct column comparisons and one threshold beside an independent equality. */
final class Threshold {
    final Expression test,high,low,other;
    private Threshold(Expression test,Expression high,Expression low,Expression other){
        this.test=test;this.high=high;this.low=low;this.other=other;
    }
    /** Only simple selectors can surround an alternative. A second threshold
     * or another disjunction needs its own decision about the affected rows. */
    private static boolean selector(Expression e){
        if(e.kind==Kind.NOT){
            Expression p=e.parts.get(0);
            if(p.kind!=Kind.CALL||!p.text.equals("mi")&&!p.text.equals("missing")||p.parts.isEmpty())return false;
            for(Expression x:p.parts)if(x.kind!=Kind.NAME)return false;
            return true;
        }
        if(e.kind!=Kind.COMPARE||!e.text.equals("==")&&!e.text.equals("!="))return false;
        int i=e.parts.get(0).kind==Kind.NAME?0:1;
        return e.parts.get(i).kind==Kind.NAME&&e.parts.get(1-i).fixed();
    }
    static Threshold read(Expression e){
        if(e==null)return null;
        if(e.kind==Kind.AND){
            Expression choice=null;
            for(Expression p:e.parts){
                if(p.kind==Kind.OR&&choice==null)choice=p;
                else if(!selector(p))return null;
            }
            if(choice==null)return null;
            e=choice;
        }
        Expression alt=null;
        if(e.kind==Kind.OR&&e.parts.size()==2){
            int at=e.parts.get(0).text.equals("==")?0:1;
            alt=e.parts.get(at);e=e.parts.get(1-at);
            if(!alt.text.equals("==")||!selector(alt))return null;
        }
        if(e.kind!=Kind.COMPARE||!(e.text.startsWith(">")||e.text.startsWith("<")))return null;
        int k=e.text.startsWith(">")?0:1;
        Expression high=e.parts.get(k),low=e.parts.get(1-k);
        if(high.kind!=Kind.NAME||high.text.startsWith("_"))return null;
        if(alt==null){
            if(low.kind!=Kind.NAME||low.text.startsWith("_")||low.text.equals(high.text))return null;
        }else if(!low.fixed()||alt.mentions(high.text))return null;
        return new Threshold(e,high,low,alt);
    }
    /** A single comparison may decide an inline flag only if its siblings
     * allow it. Use the parsed grouping, keeping independent OR arms intact. */
    static final class Inline {
        private final Set<String> guards=new HashSet<>();
        private Threshold pair;
        private int row,nodes;
        final Selector selected=new Selector();

        private boolean supported(Expression e,int depth){
            if(depth>4||++nodes>16)return false;
            if(e.kind==Kind.AND||e.kind==Kind.OR){
                for(Expression p:e.parts)if(!supported(p,depth+1))return false;
                return true;
            }
            if(e.kind==Kind.NOT){
                Expression call=e.parts.get(0);
                if(call.kind!=Kind.CALL||call.parts.size()!=1)return false;
                String name=call.parts.get(0).text;
                guards.add(name);
                return SelectionChecks.singleGuard(e,name);
            }
            if(e.kind!=Kind.COMPARE)return false;
            if(e.text.equals("==")||e.text.equals("!=")){
                int i=e.parts.get(0).kind==Kind.NAME?0:1;
                Expression key=e.parts.get(i);
                int k=Selector.position(e.parts.get(1-i));
                if(key.kind!=Kind.NAME||!key.text.equals("_n")||k==0||row!=0&&row!=k)return false;
                row=k;return true;
            }
            if(pair!=null)return false;
            pair=Threshold.read(e);
            return pair!=null;
        }
        // At a missing high value its guard is false. The low guard and
        // a single row equality are the only other independent conditions.
        private boolean value(Expression e,boolean test,boolean measured,boolean here){
            if(e==pair.test)return test;
            if(e.kind==Kind.NOT)return measured&&SelectionChecks.singleGuard(e,pair.low.text);
            if(e.kind==Kind.COMPARE)return here==e.text.equals("==");
            boolean and=e.kind==Kind.AND;
            for(Expression p:e.parts)if(value(p,test,measured,here)!=and)return !and;
            return and;
        }
        private boolean decides(Expression e,boolean measured,boolean here){
            return value(e,true,measured,here)&&!value(e,false,measured,here);
        }
        private void positions(Selector s,boolean here,boolean away){
            // An empty interval excludes every row for this type of cutoff.
            if(!here&&!away)s.last=0;
            else if(!here)s.omit=row;
            else if(!away)s.first=s.last=row;
        }
        Threshold read(Expression e,Guards.Note note){
            if(!e.smallGuard()||!supported(e,0)||pair==null)return null;
            for(String name:guards)if(!name.equals(pair.high.text)&&!name.equals(pair.low.text))return null;
            Guards.Assignment a=note.assign();
            if(a==null||!a.sign.equals("=")||a.some()||a.result()==null)return null;
            boolean here=decides(e,true,true),away=decides(e,true,false);
            boolean gapHere=decides(e,false,true),gapAway=decides(e,false,false);
            if(!here&&!away&&!gapHere&&!gapAway)return null;
            positions(selected,here,away);
            selected.measured=!gapHere&&!gapAway;
            // A measured-low guard in an OR arm can decide the flag on
            // different rows depending on whether the cutoff is missing.
            if(!selected.measured&&(here!=gapHere||away!=gapAway)){
                selected.missingLow=new Selector();
                positions(selected.missingLow,gapHere,gapAway);
            }
            return pair;
        }
    }
    /** The ordinary missing-value query also records this dependency for live edits. */
    String key(){return other==null?"compared "+high.text+" "+low.text:"alternative "+high.text;}
    /** A single literal row restriction on a generated flag. The same selector
     * is checked at the source of the evidence and when reporting the flag. */
    static final class Selector {
        int first=1,last=Integer.MAX_VALUE,omit;
        boolean measured;
        String mergeKey;
        int keyValue;
        boolean equalKey,ordinal,highAlternative;
        int otherKey=Integer.MIN_VALUE;
        Selector missingLow;
        private String positions(){return first+" "+last+" "+omit;}
        String excluded="";
        private static final java.util.regex.Pattern IN=java.util.regex.Pattern.compile("in\\s+([1-9]\\d{0,8})(?:/([1-9]\\d{0,8}))?");
        private static int position(Expression e){
            if(e.kind!=Kind.NUMBER||!Rx.matches(e.text,"[1-9]\\d{0,8}"))return 0;
            return Integer.parseInt(e.text);
        }
        private boolean rows(Expression e,Threshold pair){
            if(e.kind==Kind.CALL&&e.text.equals("inrange")&&e.parts.size()==3&&e.parts.get(0).text.equals("_n")){
                first=position(e.parts.get(1));last=position(e.parts.get(2));
                return first>0&&last>=first;
            }
            if(e.kind!=Kind.COMPARE)return false;
            int k=e.parts.get(0).kind==Kind.NAME?0:1;
            Expression field=e.parts.get(k),value=e.parts.get(1-k);
            if(field.kind!=Kind.NAME)return false;
            if(field.text.equals(pair.high.text)&&e.text.equals("!=")&&value.kind==Kind.MISSING){
                excluded=value.text.equals(".")?".":value.text.substring(1);
                return excluded.length()==1;
            }
            if(!field.text.startsWith("_")&&!field.text.equals(pair.high.text)&&!field.text.equals(pair.low.text)
                    &&(e.text.equals("==")||e.text.equals("!="))&&value.kind==Kind.NUMBER){
                double literal=Table.number(value);
                if(literal!=(int)literal||Math.abs(literal)>16777216)return false;
                mergeKey=field.text;keyValue=(int)literal;equalKey=e.text.equals("==");
                return true;
            }
            int n=position(value);
            if(!field.text.equals("_n")||n==0)return false;
            ordinal=e.text.equals("==")||e.text.equals("!=");
            if(e.text.equals("=="))first=last=n;
            else if(e.text.equals("!="))omit=n;
            else if(e.text.equals(k==0?">":"<"))first=n+1;
            else if(e.text.equals(k==0?">=":"<="))first=n;
            else if(e.text.equals(k==0?"<":">"))last=n-1;
            else if(e.text.equals(k==0?"<=":">="))last=n;
            else return false;
            return first<=last;
        }
    }
    Selector selected(Guards.Assignment a){
        if(other!=null||a==null||!a.some()||!a.sign.equals("=")||a.value.length()>512||a.result()==null)return null;
        Selector s=new Selector();
        Expression e=a.where();
        if(a.ranged()){
            if(e!=null)return null;
            var m=Selector.IN.matcher(a.value.substring(a.result().shut).strip());
            if(!m.matches())return null;
            s.first=Integer.parseInt(m.group(1));s.last=m.group(2)==null?s.first:Integer.parseInt(m.group(2));
            return s.first<=s.last?s:null;
        }
        if(e==null||!a.value.substring(a.at()+e.shut).isBlank())return null;
        if(e.kind==Kind.AND&&e.parts.size()==2){
            int j=e.parts.get(0).kind==Kind.NOT?0:1;
            Expression guard=e.parts.get(j);
            if(guard.kind!=Kind.NOT||!SelectionChecks.singleGuard(guard,low.text))return null;
            s.measured=true;e=e.parts.get(1-j);
        }
        // On a proven missing high value its measured guard is false.
        // Two equalities are allowed only for the same key.
        if(e.kind==Kind.OR&&e.parts.size()==2){
            int i=e.parts.get(0).kind==Kind.NOT?0:1;
            Expression arm=e.parts.get(i);
            if(!s.rows(e.parts.get(1-i),this)||s.mergeKey==null||!s.equalKey)return null;
            if(arm.kind==Kind.NOT&&SelectionChecks.singleGuard(arm,high.text))s.highAlternative=true;
            else{
                Selector second=new Selector();
                if(!second.rows(arm,this)||!s.mergeKey.equals(second.mergeKey)||!second.equalKey)return null;
                s.otherKey=second.keyValue;
            }
            return s;
        }
        return s.rows(e,this)?s:null;
    }
    String key(Selector s){
        return s==null?key():"selected "+key()+" "+test.text+" "+s.positions()+" "+s.measured+" "+s.excluded
            +(s.mergeKey==null?"":" on "+s.mergeKey+" "+s.equalKey+" "+s.keyValue+" "+s.otherKey+" "+s.highAlternative)
            +(s.missingLow==null?"":" missing "+s.missingLow.positions());
    }

    /** A comparison between two columns, counted only if an independent
     * equality has not already selected the row. Both OR orders are valid. */
    static Threshold grouped(Expression e){
        if(e==null||e.kind!=Kind.OR||e.parts.size()!=2)return null;
        for(int i=0;i<2;i++){
            Expression other=e.parts.get(i),test=e.parts.get(1-i);
            if(other.kind!=Kind.COMPARE||!other.text.equals("==")||test.kind!=Kind.COMPARE)continue;
            int k=other.parts.get(0).kind==Kind.NAME?0:1;
            Expression flag=other.parts.get(k);
            if(flag.kind!=Kind.NAME||flag.text.startsWith("_")||!other.parts.get(1-k).fixed())continue;
            Threshold pair=read(test);
            if(pair==null||pair.other!=null||other.mentions(pair.high.text)||other.mentions(pair.low.text))continue;
            return new Threshold(pair.test,pair.high,pair.low,other);
        }
        return null;
    }
    String groupedKey(){return "total pair "+high.text+" "+low.text;}

    /** A qualifier can disappear when the checker simplifies division by zero.
     * Keep its original meaning only as long as this exact calculation survives. */
    static final class Sources {
        private final Map<Made,Expression> partial=new IdentityHashMap<>();
        /** Only the latest two affected values retain path labels. An edit may
         * carry an old code through its negative branch only when that exact
         * missing path survives with just this condition appended. */
        private static final class Literal {
            final Val owner;
            final Map<Table.Way,String> labels=new IdentityHashMap<>();
            Literal(Val owner){this.owner=owner;}
        }
        private Literal latest,previous;
        private Literal literal(Val x){
            return latest!=null&&latest.owner==x?latest:previous!=null&&previous.owner==x?previous:null;
        }
        void literal(Val before,Val x,Expression where,String value){
            Literal old=literal(before);
            if(value==null&&old==null||where==null||x.ways.isEmpty()||x.ways.size()>10)return;
            String gaps=x.gaps();
            if(gaps==null||gaps.length()<2)return;
            String code=value==null?null:value.substring(value.length()-1);
            if(code!=null&&!gaps.contains(code))return;
            Literal next=new Literal(x);
            for(Table.Way path:x.ways)if(path.value.empty()&&!path.all.isEmpty()){
                int n=path.all.size()-1;
                Table.Atom write=path.all.get(n);
                if(write.e!=where||!write.names.contains("_n"))continue;
                if(write.truth){
                    if(n==0&&code!=null)next.labels.put(path,code);
                    continue;
                }
                for(Table.Way prior:before.ways)if(prior.value.empty()&&prior.all.size()==n&&n>0
                        &&prior.all.equals(path.all.subList(0,n))&&write.row.equals(prior.all.get(0).row)){
                    String known=codes(before,prior);
                    if(known!=null&&known.length()==1&&gaps.contains(known))next.labels.put(path,known);
                }
            }
            if(next.labels.isEmpty())return;
            if(old!=latest||old==null)previous=latest;
            latest=next;
        }
        private String codes(Val x,Table.Way path){
            Literal write=literal(x);
            return write==null?x.gaps():write.labels.getOrDefault(path,x.gaps());
        }
        /** A generated quotient can be missing even on a row with measured
         * inputs. Require the original, unrestricted division to still hold. */
        private static boolean ratio(Val value){
            Made made=value==null?null:value.made;
            if(made==null||made.given!=null||made.value==null||made.value.kind!=Kind.QUOTIENT)return false;
            Expression divisor=made.value.parts.get(1);
            return divisor.kind==Kind.NAME&&!divisor.text.startsWith("_");
        }
        void made(Guards.Assignment a,Made made,Table d){
            if(a==null||a.ranged()||made==null||made.value==null||made.value.kind!=Kind.QUOTIENT)return;
            Expression denominator=made.value.parts.get(1),q=a.where();
            if(denominator.kind!=Kind.NAME||q==null||q.kind!=Kind.COMPARE)return;
            int i=q.parts.get(0).kind==Kind.NAME?0:1;
            if(q.parts.get(i).kind!=Kind.NAME||!q.parts.get(i).text.equals(denominator.text)||q.parts.get(1-i).value()!=0)return;
            Val x=d.val(denominator.text);
            boolean total=x!=null&&x.mark!=null&&(x.mark.kind.equals("total")||x.mark.kind.equals("sum"));
            if(!total&&!d.filed(denominator.text))return;
            if(q.text.equals("!=")||q.text.equals(i==0?">":"<"))partial.put(made,q);
        }
        /** A direct cond() can create the same recorded gap as a replacement. */
        private static boolean assigned(Val x,String name,Set<String> emptied,Table d){
            if(emptied.contains(name))return true;
            Expression e=x.made==null||x.made.given!=null?null:x.made.value;
            if(e!=null&&e.kind==Kind.NAME&&!x.ways.isEmpty()&&emptied.contains(e.text)&&!d.vars.containsKey(e.text)){
                // A simple rename keeps the original row paths under a hidden source.
                // A reused name or another value with similar conditions does not qualify.
                Val old=d.ghosts.get(e.text);
                if(old!=null&&old.ways==x.ways&&old.only==x.only&&old.range==x.range
                        &&x.gaps()!=null&&x.gaps().equals(old.gaps()))return true;
            }
            return e!=null&&e.kind==Kind.CALL&&e.text.equals("cond")&&e.parts.size()==3
                &&(e.parts.get(1).kind==Kind.MISSING||e.parts.get(2).kind==Kind.MISSING);
        }
        /** The conditions attached to a code are necessary alternatives.
         * Discard a code only when all alternatives exclude this precise row. */
        private static boolean excluded(Val x,char code,double row,String order){
            boolean any=false;
            for(Table.Fact f:x.only)if(f.level==code){
                any=true;
                boolean contradicted=false;
                for(Table.Atom a:f.all){
                    if(!order.equals(a.row))continue;
                    Expression e=a.e,lo,hi;
                    boolean inside=a.truth;
                    if(e.kind==Kind.CALL&&e.text.equals("inrange")&&e.parts.size()==3&&e.parts.get(0).text.equals("_n")){
                        lo=e.parts.get(1);hi=e.parts.get(2);
                    }else if(e.kind==Kind.COMPARE&&(e.text.equals("==")||e.text.equals("!="))){
                        if(e.text.equals("!="))inside=!inside;
                        int k=e.parts.get(0).text.equals("_n")?0:1;
                        if(!e.parts.get(k).text.equals("_n"))continue;
                        lo=hi=e.parts.get(1-k);
                    }else continue;
                    if(lo.kind!=Kind.NUMBER||hi.kind!=Kind.NUMBER)continue;
                    double first=Table.number(lo),last=Table.number(hi);
                    if(!(first>=1&&first<=last&&first==Math.rint(first)&&Double.isFinite(last)))continue;
                    if(inside!=(first<=row&&row<=last)){contradicted=true;break;}
                }
                if(!contradicted)return false;
            }
            return any;
        }
        /** A filter excluding one missing code still admits other codes.
         * Rule it out on this same surviving row before counting a witness. */
        private boolean admitted(Selector selected,Val high,Table.Way way,double row,String order){
            if(row<=0)return false;
            if(selected==null||selected.excluded.isEmpty())return true;
            String possible=codes(high,way);
            if(possible==null||possible.isEmpty())return false;
            return !possible.contains(selected.excluded)||possible.length()>1
                &&excluded(high,selected.excluded.charAt(0),row,order);
        }
        private boolean beats(Val high,Table.Way way,Val low,Table.Way cutoff,boolean inclusive,double row,String order){
            String a=codes(high,way),b=codes(low,cutoff);
            if(a==null||b==null||a.isEmpty()||b.isEmpty())return false;
            int first=Integer.MAX_VALUE,last=-1;
            for(int i=0;i<a.length();i++){
                char code=a.charAt(i);
                if(a.length()==1||!excluded(high,code,row,order))first=Math.min(first,code);
            }
            for(int i=0;i<b.length();i++){
                char code=b.charAt(i);
                if(b.length()==1||!excluded(low,code,row,order))last=Math.max(last,code);
            }
            return first!=Integer.MAX_VALUE&&last>=0&&(first>last||inclusive&&first==last);
        }
        /** Comparing whole columns survives a pure permutation. Every contributing
         * path must refer to one ungrouped ordering of exactly these observations. */
        private static boolean sameOrder(Val x,String order){
            for(Table.Way way:x.ways)for(Table.Atom a:way.all)if(!order.equals(a.row))return false;
            for(Table.Fact fact:x.only)for(Table.Atom a:fact.all)if(!order.equals(a.row))return false;
            return true;
        }
        private static boolean unrestricted(Checks.Parsed syntax,String limit){
            if(syntax.macro||syntax.braces||syntax.repeat!=null)return false;
            Guards.Assignment a=syntax.note.assign();
            return a!=null&&!a.ranged()&&(!a.some()||SelectionChecks.singleGuard(a.where(),limit));
        }
        /** One observed change in row positions, valid only between these
         * precise orderings of the data. No general history of row edits. */
        private static final class Move {
            final String before,after,order,rows;
            final int size;
            Selector kept;
            String measured,sorted;
            Val original,cutoff;
            Move(String before,Table d,Range n){
                this.before=before;after=d.row("");order=d.order;rows=d.rows;
                size=n.point()&&n.lo>0&&n.lo<=Integer.MAX_VALUE?(int)n.lo:0;
            }
            boolean joins(String old,String now,Table d){
                return size>0&&before.equals(old)&&after.equals(now)&&order.equals(d.order)&&rows.equals(d.rows)&&!old.equals(now);
            }
        }
        private Move move;
        private static boolean interval(Expression e,Selector bounds){
            if(e.kind==Kind.CALL&&e.text.equals("inrange")&&e.parts.size()==3&&e.parts.get(0).text.equals("_n")){
                bounds.first=Selector.position(e.parts.get(1));
                bounds.last=Selector.position(e.parts.get(2));
            }else if(e.kind==Kind.COMPARE&&e.text.equals("==")){
                int k=e.parts.get(0).text.equals("_n")?0:1;
                if(!e.parts.get(k).text.equals("_n"))return false;
                bounds.first=bounds.last=Selector.position(e.parts.get(1-k));
            }else return false;
            return bounds.first>0&&bounds.last>=bounds.first;
        }
        /** Restrict the original witness to rows retained by one selection. */
        void retained(String old,Table d,Range n,Expression where,boolean keep){
            move=null;
            if(!old.startsWith("|")||d.hosts!=null)return;
            Move m=new Move(old,d,n);
            if(m.size==0)return;
            Selector kept=new Selector();
            if(!keep&&where.kind==Kind.CALL&&Set.of("mi","missing").contains(where.text)
                    &&where.parts.size()==1&&where.parts.get(0).kind==Kind.NAME){
                m.measured=where.parts.get(0).text;
                m.cutoff=d.vars.get(m.measured);
                kept.measured=true;
            }else{
                if(!interval(where,kept)||kept.last>m.size)return;
                if(!keep){
                    if(kept.first==kept.last){kept.omit=kept.first;kept.first=1;kept.last=m.size;}
                    else if(kept.first==1&&kept.last<m.size){kept.first=kept.last+1;kept.last=m.size;}
                    else if(kept.last==m.size&&kept.first>1){kept.last=kept.first-1;kept.first=1;}
                    else return;
                }
            }
            m.kept=kept;
            move=m;
        }
        void sorted(String old,Table d,List<String> keys){
            move=null;
            if(!old.startsWith("|")||keys.size()!=1||d.hosts!=null)return;
            Move m=new Move(old,d,d.n);
            m.sorted=keys.get(0);
            m.original=d.vars.get(m.sorted);
            if(m.size>0&&m.original!=null&&!m.original.ways.isEmpty())move=m;
        }
        /** Under a single ascending sort, distinct missing codes occupy the
         * final positions. Require each missing path to identify one row. */
        private Table.Way sortedGap(Move m,Table.Way now){
            Val x=m.original;
            if(now.all.size()<2||x.ways.size()>10||!sameOrder(x,m.before))return null;
            Table.Atom write=now.all.get(now.all.size()-1);
            Selector edit=new Selector();
            if(write.truth||!write.row.equals(m.after)||!interval(write.e,edit)||edit.last>m.size)return null;
            SortedMap<Character,Table.Way> gaps=new TreeMap<>();
            for(Table.Way path:x.ways){
                if(!path.value.empty()){
                    if(path.value.miss!=Range.NEVER)return null;
                    continue;
                }
                Selector at=new Selector();
                if(path.all.isEmpty()||!interval(path.all.get(0).e,at)||at.first!=at.last)return null;
                double row=stillMissing(path,null,m.size,m.before,null);
                if(row<=0)return null;
                String codes=codes(x,path);
                if(codes==null)return null;
                char only=0;
                for(int i=0;i<codes.length();i++)if(!excluded(x,codes.charAt(i),row,m.before)){
                    if(only!=0)return null;
                    only=codes.charAt(i);
                }
                if(only==0||gaps.put(only,path)!=null)return null;
            }
            int rank=m.size-gaps.size();
            for(Table.Way path:gaps.values()){
                rank++;
                if((rank<edit.first||rank>edit.last)&&path.all.size()+1==now.all.size()
                    &&path.all.equals(now.all.subList(0,path.all.size())))return path;
            }
            return null;
        }
        /** A direct rename preserves the value stamp. Retain exact missing
         * positions in ascending unique-key order after keep(master). The
         * one allowed later fill keeps ranks only for known key positions. */
        private static final class Survivors {
            final String rows;
            final long keyStamp;
            final int[] keys;
            final Set<Long> stamps=new HashSet<>();
            final Map<Long,BitSet> missing=new HashMap<>();
            Val repaired;
            BitSet remaining;
            int measured=-1;
            Survivors(Table d,String key,double[] master,BitSet kept){
                rows=d.rows;keyStamp=d.vars.get(key).born;
                keys=new int[kept.cardinality()];
                int at=0;
                for(int i=kept.nextSetBit(1);i>0;i=kept.nextSetBit(i+1))keys[at++]=(int)master[i-1];
                Arrays.sort(keys);
            }
            boolean key(Table d,String name){
                Val k=d.vars.get(name);
                return rows.equals(d.rows)&&k!=null&&k.born==keyStamp&&!d.vague(name);
            }
            // A positional key edit changes one value, not the order. A
            // generated observation number is bound to its own new field.
            Val changedKey,index,dotted;
            int forced=-1;
            int edited=-1,replacement,order;
            boolean collision;
            final Map<Long,Character> codes=new HashMap<>();
            private boolean admits(Table d,Selector selected,int rank){
                if(selected==null)return true;
                if(selected.ordinal){
                    if(order==0||collision)return false;
                    int row=order>0?rank+1:keys.length-rank;
                    return selected.first<=row&&row<=selected.last&&row!=selected.omit;
                }
                Val field=d.vars.get(selected.mergeKey);
                if(field==null||d.vague(selected.mergeKey))return false;
                int value;
                if(field==index)value=rank+1;
                else if(field==changedKey)value=rank==edited?replacement:keys[rank];
                else if(changedKey==null&&field.born==keyStamp)value=keys[rank];
                else return false;
                return (value==selected.keyValue||value==selected.otherKey)==selected.equalKey;
            }
            boolean proves(Table d,Threshold pair,Selector selected,boolean needsMeasured){
                Val a=d.vars.get(pair.high.text),b=d.vars.get(pair.low.text);
                if(!rows.equals(d.rows)||a==null||b==null)return false;
                if(a==dotted)return stamps.contains(b.born)&&b.range.miss==Range.NEVER
                    &&admits(d,selected,forced);
                BitSet gaps=a==repaired?remaining:missing.get(a.born);
                if(gaps==null||gaps.isEmpty())return false;
                boolean finite=stamps.contains(b.born)&&b.range.miss==Range.NEVER&&b!=repaired;
                if(a==repaired&&measured<0)return finite&&selected==null;
                // Only a single known code on each unchanged column can
                // decide an ordered comparison of two missing values.
                BitSet other=missing.get(b.born);
                Character high=codes.get(a.born),low=codes.get(b.born);
                boolean ordered=!needsMeasured&&other!=null&&a!=repaired&&b!=repaired
                    &&high!=null&&low!=null&&(high>low||high.equals(low)&&pair.test.text.endsWith("="));
                for(int r=gaps.nextSetBit(0);r>=0;r=gaps.nextSetBit(r+1)){
                    if(!admits(d,selected,r))continue;
                    if(finite||b==repaired&&measured==r||ordered&&other.get(r))return true;
                    if(b==dotted&&forced==r&&!needsMeasured&&high!=null
                            &&(high>'.'||high=='.'&&pair.test.text.endsWith("=")))return true;
                }
                return false;
            }
        }
        private Survivors survivors;
        void currentOrder(int order){if(survivors!=null)survivors.order=order;}
        // A forced integer overflow stores ordinary missing at this key.
        // It supplies no evidence about the other observations.
        boolean mergedDot(Table d,Val before,Val after,int key){
            Survivors s=survivors;
            if(s==null||!s.rows.equals(d.rows)||!s.stamps.contains(before.born)||before.born==s.keyStamp)return false;
            int at=Arrays.binarySearch(s.keys,key);
            if(at<0)return false;
            s.dotted=after;s.forced=at;
            return true;
        }
        boolean mergedKeyEdit(Table d,Val before,Val after,int position,int value){
            Survivors s=survivors;
            if(s==null||!s.rows.equals(d.rows)||before.born!=s.keyStamp||s.changedKey!=null
                    ||position<1||position>s.keys.length||value< -16777216||value>16777216)return false;
            int previous=Arrays.binarySearch(s.keys,value);
            s.edited=position-1;s.replacement=value;s.changedKey=after;
            s.collision=previous>=0&&previous!=s.edited;
            return true;
        }
        void mergedIndex(Table d,String name,String priorKey){
            Survivors s=survivors;
            Val x=d.vars.get(name);
            if(s!=null&&s.rows.equals(d.rows)&&x!=null&&!s.stamps.contains(x.born)
                    &&x.range.miss==Range.NEVER&&(priorKey==null||s.key(d,priorKey)))s.index=x;
        }
        boolean mergedSpare(Table d,Val before,int position){
            Survivors s=survivors;
            return s!=null&&s.rows.equals(d.rows)&&position>0&&position<=s.keys.length
                &&!s.stamps.contains(before.born)&&before!=s.index;
        }
        boolean isMergeKey(Table d,String name){return survivors!=null&&survivors.key(d,name);}
        boolean mergedKeyFill(Table d,Val before,Val after,int key){
            if(survivors==null)return false;
            int rank=Arrays.binarySearch(survivors.keys,key);
            return rank>=0&&mergedFill(d,before,after,rank+1,1);
        }
        boolean mergedFill(Table d,Val before,Val after,int position,int order){
            Survivors s=survivors;
            if(s==null||s.repaired!=null||!s.rows.equals(d.rows)||position<1||position>s.keys.length)return false;
            BitSet gaps=s.missing.get(before.born);
            if(gaps==null)return false;
            // In ascending numeric order the final observation is missing
            // if any is. No particular key can be assigned within a tie.
            int rank=order<0?s.keys.length-position:position-1;
            if(order==0){
                if(gaps.cardinality()==1&&position==s.keys.length)return false;
                s.remaining=gaps;
            }else{
                s.measured=rank;
                s.remaining=(BitSet)gaps.clone();
                s.remaining.clear(rank);
            }
            s.repaired=after;
            return true;
        }
        /** Small, exact, unique integer keys on both sides. This is an
         * absence test against a complete saved column, never a sample. */
        private static Set<Integer> keySet(Table d,String key){
            if(!d.closed||d.adrift||d.hosts!=null||!d.vars.containsKey(key)||d.vague(key))return null;
            double[] values=d.cells(key);
            if(values==null||values.length>256||d.vars.get(key).range.miss!=Range.NEVER)return null;
            Set<Integer> seen=new HashSet<>();
            for(double k:values)if(k!=(int)k||Math.abs(k)>16777216||!seen.add((int)k))return null;
            return seen;
        }
        /** Intersect the missing interval with the surviving master rows.
         * Each retry starts beyond the last matched candidate. */
        private static void collect(Table.Way way,String order,BitSet kept,int[] rank,BitSet gaps){
            Selector bounds=new Selector();
            bounds.first=kept.nextSetBit(1);
            while(bounds.first>0){
                int row=(int)stillMissing(way,null,rank.length-1,order,bounds);
                if(row<bounds.first)break;
                if(kept.get(row))gaps.set(rank[row]);
                bounds.first=kept.nextSetBit(row+1);
            }
        }
        boolean unmatched(Table d,Table file,String key,Set<String> emptied){
            survivors=null;
            if(d.vars.containsKey("_merge")||file.vars.containsKey("_merge"))return false;
            if(d.vars.size()>128||keySet(d,key)==null)return false;
            Set<Integer> lookup=keySet(file,key);
            if(lookup==null)return false;
            double[] keys=d.cells(key);
            BitSet kept=new BitSet(keys.length+1);
            for(int i=0;i<keys.length;i++)if(!lookup.contains((int)keys[i]))kept.set(i+1);
            if(kept.isEmpty())return false;
            Survivors result=new Survivors(d,key,keys,kept);
            int[] rank=new int[keys.length+1];
            for(int i=kept.nextSetBit(1);i>0;i=kept.nextSetBit(i+1))
                rank[i]=Arrays.binarySearch(result.keys,(int)keys[i-1]);
            String order="|"+d.order;
            for(Map.Entry<String,Val> entry:d.vars.entrySet()){
                Val x=entry.getValue();
                if(!result.stamps.add(x.born))return false;
                BitSet gaps=new BitSet();
                // Filling a whole column with a missing code leaves no
                // positional paths. At least one original key is still here.
                if(x.range.empty()&&!x.range.text()&&x.range.miss==Range.OPEN
                        &&x.gaps()!=null&&!x.gaps().isEmpty()){
                    gaps.set(0,result.keys.length);
                }else{
                    QuotientGap gap=quotients==null?null:quotients.get(x.born);
                    if(gap!=null&&gap.current(d)&&gap.order.equals(d.order)&&kept.get(gap.at))
                        gaps.set(rank[gap.at]);
                    else if(!x.ways.isEmpty()&&assigned(x,entry.getKey(),emptied,d)&&sameOrder(x,order))
                        for(Table.Way way:x.ways)if(way.value.empty())collect(way,order,kept,rank,gaps);
                }
                if(!gaps.isEmpty()){
                    result.missing.put(x.born,gaps);
                    String codes=x.gaps();
                    if(codes!=null&&codes.length()==1)result.codes.put(x.born,codes.charAt(0));
                }
            }
            // Keep the exact keys even when the first gap can only arise
            // in an adjacent forced replacement. No row is marked yet.
            survivors=result;
            return true;
        }
        /** A zero in the stored divisor leaves a missing result, including a
         * row skipped by the generate qualifier. Retain only the result stamp
         * and position. Later writes to the divisor cannot change this fact. */
        private static final class QuotientGap {
            final String rows,order;
            final int count,at;
            QuotientGap(Table d,int at){
                rows=d.rows;order=d.order;count=(int)d.n.lo;this.at=at;
            }
            boolean current(Table d){
                return d.hosts==null&&rows.equals(d.rows)&&d.n.point()&&count==d.n.lo;
            }
        }
        private Map<Long,QuotientGap> quotients;
        /** The zero of an ungrouped _n - k in its original order. A later
         * sort can move this observation without eliminating the zero. */
        private static int zero(Table d,Val column){
            Table.Index line=column.index;
            Made source=column.made;
            if(line==null||line.b!=1||source==null||source.given!=null
                    ||!line.row.equals(source.row)||!line.row.startsWith("|")||!d.current(line.row)
                    ||!d.n.point()||d.n.lo>Integer.MAX_VALUE)return 0;
            Expression e=source.value;
            if(e==null||e.kind!=Kind.SUM||!e.text.equals("-")
                    ||e.parts.get(0).kind!=Kind.NAME||!e.parts.get(0).text.equals("_n")
                    ||e.parts.get(1).kind!=Kind.NUMBER)return 0;
            double k=Table.number(e.parts.get(1));
            return k>=1&&k<=d.n.lo&&k==Math.rint(k)&&k==-line.a?(int)k:0;
        }
        private Val editedDivisor;
        private QuotientGap editedZero;
        void divided(Table d,Val x){
            Made m=x.made;
            if(m==null||m.value==null||m.value.kind!=Kind.QUOTIENT||d.hosts!=null||d.unmet!=null
                    ||quotients!=null&&quotients.size()>=128)return;
            Expression divisor=m.value.parts.get(1);
            if(divisor.kind!=Kind.NAME||divisor.text.startsWith("_"))return;
            Val column=d.vars.get(divisor.text);
            if(column==null||column.range.miss!=Range.NEVER)return;
            boolean plain=m.row.equals("|"+d.order);
            int at=0;
            double[] data=d.cells(divisor.text);
            Table.Index line=column.index;
            // Only address a stored cell by rank in the order it was counted.
            // A permutation can preserve the zero but move it to another cell.
            if(data!=null&&line!=null&&m.row.equals(line.row)){
                if(!plain||line.b==0)return;
                double row=-line.a/line.b;
                if(row<1||row>d.n.lo||row!=Math.rint(row)||row>data.length||data[(int)row-1]!=0)return;
                at=(int)row;
            }else if(column==editedDivisor){
                if(!plain||!editedZero.current(d)||!editedZero.order.equals(d.order)
                        ||data!=null&&data[editedZero.at-1]!=0)return;
            }else{
                int k=zero(d,column);
                if(k==0||data!=null&&column.range.nonzero())return;
                if(plain&&m.row.equals(column.index.row))at=k;
                else{
                    // A direct division under bysort still uses the stored
                    // divisor. Preserve existence only, never the old rank.
                    String keys=Table.keys(m.row);
                    boolean sorted=!d.sort.isEmpty()&&d.asSorted.equals(d.sort);
                    if(!m.row.equals(d.row(keys))||(!sorted&&d.descendingKey("")==null)
                            ||!keys.isEmpty()&&(!sorted||!keys.equals(String.join(" ",d.sort))))return;
                }
            }
            if(quotients==null)quotients=new HashMap<>();
            quotients.put(x.born,new QuotientGap(d,at));
        }
        /** A single positional fill outside the known gap cannot repair it.
         * After an ascending sort on this result at least the last row is missing. */
        void filled(Table d,String name,Val before,Val after,Expression where,String row){
            if(!row.equals("|"+d.order))return;
            if(before.index!=null&&row.equals(before.index.row)&&before.range.miss==Range.NEVER
                    &&d.hosts==null&&d.unmet==null){
                int k=zero(d,before);
                Selector slot=new Selector();
                if(k>0&&interval(where,slot)&&slot.first==slot.last&&slot.first<=d.n.lo&&slot.first!=k){
                    editedDivisor=after;
                    editedZero=new QuotientGap(d,k);
                }
            }
            if(quotients==null||quotients.size()>=128)return;
            QuotientGap q=quotients.get(before.born);
            if(q==null||q.at==0||!q.current(d))return;
            Selector edit=new Selector();
            if(!interval(where,edit)||edit.last>q.count)return;
            int at=q.at;
            if(!q.order.equals(d.order)){
                if(d.sort.size()!=1||!d.sort.get(0).equals(name)||!d.sort.equals(d.asSorted))return;
                at=q.count;
            }
            if(at<edit.first||at>edit.last)quotients.put(after.born,new QuotientGap(d,0));
        }
        /** A different column may now supply the comparison limit. If the
         * earlier drop removed exactly one original position, exclude that
         * position independently of the two current comparison paths. */
        private static Selector rebound(Move move,Val high,Val low){
            Val tested=move.cutoff;
            if(tested==null||tested.born==high.born||tested.born==low.born||high.born==low.born
                    ||tested.ways.size()!=2||!sameOrder(tested,move.before))return null;
            int i=tested.ways.get(0).value.empty()?0:1;
            Table.Way missing=tested.ways.get(i),finite=tested.ways.get(1-i);
            if(!missing.value.empty()||finite.value.empty()||finite.value.miss!=Range.NEVER
                    ||missing.all.size()!=1||finite.all.size()!=1)return null;
            Table.Atom gap=missing.all.get(0),base=finite.all.get(0);
            Selector point=new Selector(),other=new Selector();
            if(!gap.truth||base.truth||!interval(gap.e,point)||!interval(base.e,other)
                    ||point.first!=point.last||point.last>move.size
                    ||other.first!=point.first||other.last!=point.last)return null;
            Selector held=new Selector();
            held.measured=true;
            held.omit=point.first;
            return held;
        }
        /** Resolve one row against paths saved either side of the deletion.
         * Two possible paths, or a condition in a third order, are not proof. */
        private static Table.Way pathAt(Val value,Move m,int original,int current){
            Table.Way found=null;
            Selector position=new Selector();
            paths:for(Table.Way path:value.ways){
                if(path.all.isEmpty()||path.all.size()>8)return null;
                for(Table.Atom a:path.all){
                    int row=a.row.equals(m.before)?original:a.row.equals(m.after)?current:0;
                    if(row==0||!interval(a.e,position))return null;
                    if((position.first<=row&&row<=position.last)!=a.truth)continue paths;
                }
                if(found!=null)return null;
                found=path;
            }
            return found;
        }
        /** A retained point has a known position even after the cutoff name
         * is reused. Only a row following the removed position moves up. */
        private boolean retainedPoint(Table d,Table.View v,Threshold pair,Val high,Val low,
                                      Selector selected,Checks.Parsed syntax){
            Move m=move;
            if(m==null||m.measured==null||d.hosts!=null||!m.joins(m.before,v.row,d)||d.current(m.before)
                    ||high.ways.size()>10||low.ways.size()>10||syntax.macro||syntax.braces||syntax.repeat!=null)return false;
            Guards.Assignment a=syntax.note.assign();
            if(a==null||!a.sign.equals("=")||a.result()==null||a.result().kind!=Kind.COMPARE
                    ||selected==null&&!unrestricted(syntax,pair.low.text))return false;
            Selector held=rebound(m,high,low);
            if(held==null)return false;
            for(Table.Way gap:high.ways){
                if(!gap.value.empty()||gap.all.isEmpty())continue;
                Table.Atom first=gap.all.get(0);
                Selector point=new Selector();
                if(!first.truth||!first.row.equals(m.before)||!interval(first.e,point)
                        ||point.first!=point.last||point.first>m.size||point.first==held.omit)continue;
                int original=point.first,current=original>held.omit?original-1:original;
                if(selected!=null&&(current<selected.first||current>selected.last||current==selected.omit))continue;
                String code=codes(high,gap);
                if(code==null||code.length()!=1||pathAt(high,m,original,current)!=gap
                        ||!admitted(selected,high,gap,original,m.before))continue;
                if(low.range.miss==Range.NEVER&&low.range.point()&&low.ways.isEmpty())return true;
                Table.Way cutoff=pathAt(low,m,original,current);
                if(cutoff==null)continue;
                if(!cutoff.value.empty()&&cutoff.value.miss==Range.NEVER)return true;
                if(!cutoff.value.empty()||a.some()||v.miss(pair.low.text)!=Range.OPEN)continue;
                String other=codes(low,cutoff);
                if(other!=null&&other.length()==1&&beats(high,gap,low,cutoff,pair.test.text.endsWith("="),original,m.before))return true;
            }
            return false;
        }
        /** The measured or returned cutoff needs only a surviving high-side
         * gap. With two assigned gaps, establish both values on the same row. */
        private boolean writtenGap(Table d,Table.View v,Threshold pair,Set<String> emptied,Selector selected,Checks.Parsed syntax){
            String name=pair.high.text,limit=pair.low.text;
            // Sorting on an old observation index can appear to restore the
            // original positions even when a merge discarded matched rows.
            if(d.unmet!=null)return false;
            Val high=d.vars.get(name),low=d.vars.get(limit);
            if(high==null||low==null||!Table.keys(v.row).isEmpty())return false;
            if(quotients!=null&&selected==null&&low.range.miss==Range.NEVER){
                QuotientGap gap=quotients.get(high.born);
                if(gap!=null&&gap.current(d)&&unrestricted(syntax,limit))return true;
            }
            if(!high.ways.isEmpty()&&retainedPoint(d,v,pair,high,low,selected,syntax))return true;
            if(high.ways.isEmpty()||!assigned(high,name,emptied,d))return false;
            boolean direct=low.range.miss==Range.NEVER||selected==null&&low.made!=null&&low.made.given==null
                &&Results.percentile(low.made.value)!=null;
            boolean written=!direct&&assigned(low,limit,emptied,d);
            // A repair may clear the original cond() expression. Accept only
            // a measured cutoff path on that row when the expression is gone.
            if(!direct&&!written&&(low.made!=null||low.gaps()==null))return false;
            boolean ordered=written&&(selected==null||!selected.measured)&&v.miss(limit)==Range.OPEN;
            for(Table.Way way:high.ways){
                if(!way.value.empty())continue;
                String order=v.row;
                double count=d.n.lo;
                Selector retained=selected;
                boolean useDirect=direct,allowCodes=ordered;
                Val source=high;
                if(!way.all.isEmpty()&&!order.equals(way.all.get(0).row)){
                    String old=way.all.get(0).row;
                    // A merge can change membership while retaining the old row count
                    // and order family. Never borrow a pre-merge position.
                    if(d.hosts!=null||selected!=null||!unrestricted(syntax,limit)||direct&&low.range.miss!=Range.NEVER
                            ||!old.startsWith("|")||!sameOrder(low,old))continue;
                    if(!d.current(old)){
                        if(move==null||!move.joins(old,order,d)||move.kept==null||!sameOrder(high,old))continue;
                        retained=move.kept;
                        count=move.size;
                        if(move.measured!=null){
                            if(move.cutoff!=low){
                                retained=rebound(move,high,low);
                                if(retained==null)continue;
                            }else if(!move.measured.equals(limit))continue;
                            useDirect=allowCodes=false;
                        }
                    }else if(!sameOrder(high,old)){
                        if(move==null||!move.joins(old,order,d)||!name.equals(move.sorted))continue;
                        way=sortedGap(move,way);
                        if(way==null)continue;
                        source=move.original;
                    }
                    order=old;
                }
                if(useDirect){
                    double row=stillMissing(way,null,count,order,retained);
                    if(admitted(retained,source,way,row,order))return true;
                }else for(Table.Way cutoff:low.ways){
                    if(cutoff.value.empty()?!allowCodes:cutoff.value.miss!=Range.NEVER)continue;
                    Selector rows=cutoff.value.empty()&&retained!=null&&retained.missingLow!=null?retained.missingLow:retained;
                    double row=stillMissing(way,cutoff,count,order,rows);
                    if(admitted(rows,source,way,row,order)&&(!cutoff.value.empty()||beats(source,way,low,cutoff,pair.test.text.endsWith("="),row,order)))return true;
                }
            }
            return false;
        }
        /** The first term gives the missing interval. When a later write
         * covers our candidate, jump past that write and retry the exclusions.
         * Each exclusion advances the candidate at most once. */
        private static double stillMissing(Table.Way way,Table.Way cutoff,double count,String order,Selector selected){
            int split=way.all.size(),terms=split+(cutoff==null?0:cutoff.all.size());
            if(split==0||cutoff!=null&&terms==split)return 0;
            double row=0,end=count;
            for(int i=0;i<terms;i++){
                Table.Atom a=i<split?way.all.get(i):cutoff.all.get(i-split);
                if(!order.equals(a.row))return 0;
                Expression e=a.e,lo,hi;
                boolean inside=a.truth;
                if(e.kind==Kind.CALL&&e.text.equals("inrange")&&e.parts.size()==3&&e.parts.get(0).text.equals("_n")){
                    lo=e.parts.get(1);hi=e.parts.get(2);
                }else if(e.kind==Kind.COMPARE&&(e.text.equals("==")||e.text.equals("!="))){
                    // On the false arm of cond(_n!=k, value, .), the row is k.
                    if(e.text.equals("!="))inside=!inside;
                    int k=e.parts.get(0).text.equals("_n")?0:1;
                    if(!e.parts.get(k).text.equals("_n"))return 0;
                    lo=hi=e.parts.get(1-k);
                }else return 0;
                if(lo.kind!=Kind.NUMBER||hi.kind!=Kind.NUMBER)return 0;
                double first=Table.number(lo),last=Table.number(hi);
                if(!(first>=1&&first<=last&&first==Math.rint(first)&&Double.isFinite(last)))return 0;
                if(i==0){
                    if(!inside||first>count)return 0;
                    row=first;end=Math.min(count,last);
                    if(selected!=null){
                        row=Math.max(row,selected.first);
                        end=Math.min(end,selected.last);
                        if(row>end)return 0;
                    }
                }else if(inside){
                    if(i!=split||first>end||last<row)return 0;
                    end=Math.min(end,last);
                    if(first>row){row=first;i=0;}
                }else if(first<=row&&row<=last){
                    double next=Math.floor(last)+1;
                    if(next<=row||next>end)return 0;
                    row=next;
                    i=0;
                }
                // A new candidate after a later fill can be the omitted row.
                if(selected!=null&&row==selected.omit){
                    if(++row>end)return 0;
                    i=0;
                }
            }
            return row;
        }
        void record(Expression e,Checks.Parsed syntax,Table d,Table.View v,Set<String> emptied,Map<String,Integer> out,boolean joined){
            String cmd=syntax.command;
            // Values.group has already applied the if qualifier. On the remaining
            // branch use the same availability proof as a direct comparison.
            Threshold group=cmd.equals("egen")?grouped(e):null;
            if(group!=null){
                if(Boolean.TRUE.equals(v.is(group.other)))return;
                v=v.with(group.other,false);
                // The qualifier may allow a missing reading only on override
                // rows. Revisit those alternatives after ruling out the override.
                Expression first=group.other.parts.get(0);
                String flag=(first.kind==Kind.NAME?first:group.other.parts.get(1)).text;
                for(Table.Atom a:v.exclusions(group.high.text)){
                    if(!a.names.contains(group.high.text)||!a.names.contains(flag)
                        ||a.e.kind!=(a.truth?Kind.OR:Kind.AND)||Table.chance(a.e))continue;
                    v.assume(a);
                }
                e=group.test;
            }
            Threshold t=read(e);
            Selector selected=null;
            if(t==null&&e!=null&&(e.kind==Kind.AND||e.kind==Kind.OR)&&cmd.equals("generate")
                    &&!syntax.macro&&!syntax.braces&&syntax.repeat==null){
                Inline inline=new Inline();
                t=inline.read(e,syntax.note);
                selected=inline.selected;
            }
            if(t==null)return;
            String n=t.high.text;
            if(d.vague(n)||d.quit(n)||v.value(n).text())return;
            if(t.other==null){
                // A finite value on the high side cannot beat a missing limit.
                String limit=t.low.text;
                if(d.vague(limit)||v.value(limit).text())return;
                boolean retained=false;
                if(!d.filed(limit)){
                    if(!cmd.equals("generate"))return;
                    Guards.Assignment a=syntax.note.assign();
                    if(selected==null&&!syntax.macro&&!syntax.braces&&syntax.repeat==null)selected=t.selected(a);
                    boolean byKey=selected!=null&&selected.mergeKey!=null;
                    // A retained key or current rank is stronger than the
                    // ordinary range analysis in the pre-merge order.
                    if(joined&&survivors!=null&&Table.keys(v.row).isEmpty()
                            &&(selected==null?unrestricted(syntax,limit):byKey||selected.ordinal))
                        retained=survivors.proves(d,t,selected,selected==null?a.some():selected.measured);
                    if(!retained&&(byKey||v.miss(n)!=Range.OPEN||v.value(limit).empty()
                            ||!writtenGap(d,v,t,emptied,selected,syntax)))return;
                }else if(v.miss(n)!=Range.OPEN||v.value(limit).empty()||selected!=null
                        ||!d.filed(n)&&!emptied.contains(n)&&!(cmd.equals("generate")&&ratio(d.val(n))))return;
                if(!retained&&Boolean.FALSE.equals(v.is(e)))return;
            }else{
                // In (override == 1 | rate > limit) & active == 1 the rate
                // matters only on active rows where the override is false.
                if(e.kind==Kind.AND){
                    if(!cmd.equals("generate"))return;
                    for(Expression p:e.parts)if(p.kind!=Kind.OR){
                        if(p.covers(n,false,true)||Boolean.FALSE.equals(v.is(p)))return;
                        v=v.with(p,true);
                    }
                }
                if(Boolean.TRUE.equals(v.is(t.other)))return;
                Table.View w=v.with(t.other,false);
                if(e.kind==Kind.AND&&w.requiredHere(n))return;
                if(cmd.equals("collapse")){
                    if(!d.filed(n)||w.miss(n)!=Range.OPEN)return;
                }else{
                    Val z=d.val(n);
                    Expression q=z==null?null:partial.get(z.made);
                    if(q==null||w.miss(n)==Range.NEVER||Boolean.TRUE.equals(w.is(q)))return;
                    Range divisor=w.of(z.made.value.parts.get(1));
                    // An ungrouped total may only be assumed nonzero (nil == VOID).
                    // The explicit qualifier still leaves out an exact cancellation.
                    if(divisor.sure()&&(q.text.equals("!=")||divisor.positive()))return;
                }
            }
            out.put(group==null?t.key(selected):group.groupedKey(),Range.NEVER);
        }
    }
}
