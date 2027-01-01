package doai;

import java.util.*;
import java.util.function.Predicate;

/**
 * The variables of the data, with a list for each name of the variables whose records mention it. A line that gives a
 * variable new values looks only at those, and not at thousands of others. A list can name too many, but never too few.
 */
final class Vals extends Flat<Table.Val> {
    /** These stand for a property in the same lists. No variable has such a name. */
    static final String PLACED="#placed",SHARED="#shared",OWN="#own",FRESH="#fresh",CELLS="#cells",INDEX="#index",STEADY="#steady",COUNTED="#counted",PART="#part ";
    /** A flag that is the same in all rows of a group, such as balanced. */
    static boolean steady(Table.Val x){return !x.same.isEmpty()&&x.range.whole&&x.range.lo>=0&&x.range.hi<=1&&!(x.ways.isEmpty()&&x.made==null);}
    private static final class Link {final String who;final Link next;Link(String who,Link next){this.who=who;this.next=next;}}
    private Flat<Link> users=new Flat<>();
    private long changes;
    /** Another number after each change. */
    long changes(){return changes;}

    /** r(p99) and other results that a record mentions. */
    java.util.Set<String> calls=java.util.Set.of();
    @Override Vals copy(){Vals x=new Vals();x.share(this);x.users=users.copy();x.calls=calls;return x;}
    @Override public Table.Val put(String k,Table.Val x){Table.Val old=super.put(k,x);if(old!=x){changes++;cite(k,x,old);}return old;}
    @Override public Table.Val remove(Object k){changes++;return super.remove(k);}
    @Override public void clear(){changes++;super.clear();users.clear();}
    private void cite(String who,String name){
        if(name.indexOf('(')>0&&!name.equals("e(sample)")&&!calls.contains(name)){calls=new java.util.TreeSet<>(calls);calls.add(name);}
        Link h=users.get(name);if(h==null||!h.who.equals(who))users.put(name,new Link(who,h));}
    private void cite(String k,Table.Val x,Table.Val old){
        if(old==null||old.facts!=x.facts)for(Table.Fact f:x.facts)for(Table.Atom a:f.all)for(String n:a.names)cite(k,n);
        if(x.made!=null&&(old==null||old.made!=x.made))for(String n:x.made.names)cite(k,n);
        if(x.every!=null&&(old==null||old.every!=x.every))for(String n:x.every.names)cite(k,n);
        if(old==null||old.only!=x.only)for(Table.Fact f:x.only)for(Table.Atom a:f.all)for(String n:a.names)cite(k,n);
        if(old==null||old.ways!=x.ways)for(Table.Way w:x.ways)for(Table.Atom a:w.all)for(String n:a.names)cite(k,n);
        if(x.index!=null&&(old==null||old.index!=x.index)){words(k,Table.keys(x.index.row));cite(k,INDEX);}
        if(x.size!=null&&(old==null||old.size!=x.size)){words(k,Table.keys(x.size));cite(k,INDEX);}
        if(!x.same.isEmpty()&&(old==null||old.same!=x.same))for(String s:x.same)words(k,s);
        if((x.index!=null||x.size!=null||x.mark!=null||!x.same.isEmpty())&&(old==null||old.index==null&&old.size==null&&old.mark==null&&old.same.isEmpty()))cite(k,PLACED);
        if((x.range.share>0||x.cells!=null)&&(old==null||!(old.range.share>0||old.cells!=null)))cite(k,SHARED);
        if(x.mark!=null&&(old==null||old.mark!=x.mark)){cite(k,pool(x.mark));for(String w:x.mark.also)cite(k,"#mark "+x.mark.rows+"|"+w);for(String w:x.mark.gives)cite(k,"#mark "+x.mark.rows+"|"+w);}
        if(x.range.own&&(old==null||!old.range.own))cite(k,OWN);
        if(x.root==null&&(old==null||old.root!=null))cite(k,FRESH);
        if(!x.same.isEmpty()&&steady(x)&&(old==null||!steady(old)))cite(k,STEADY);
        if(x.count!=null&&(old==null||old.count==null))cite(k,COUNTED);
        if(x.cells!=null&&(old==null||old.cells==null))cite(k,CELLS);
        if(x.across!=null&&(old==null||!x.across.equals(old.across)))cite(k,PART+x.across);
    }
    /** Statistics of the same values share this name. */
    static String pool(Table.Mark m){return "#mark "+m.rows+"|"+m.what;}
    private void words(String k,String keys){if(!keys.isEmpty())for(String n:keys.split(" "))cite(k,n);}
    /** The variables whose record mentions this name, as far as they pass the test. The others leave the list. */
    List<String> mention(String name,Predicate<Table.Val> test){
        Link h=users.get(name);if(h==null)return List.of();
        Set<String> seen=new HashSet<>();List<String> out=new ArrayList<>();int n=0;
        for(;h!=null;h=h.next){n++;if(seen.add(h.who)){Table.Val x=get(h.who);if(x!=null&&test.test(x))out.add(h.who);}}
        if(out.size()<n)keep(name,out);
        return arranged(out);
    }
    /** Longer names that a record mentions and that the data may have, when this name itself is new. */
    List<String> longer(String name){
        if(users.containsKey(name))return List.of();
        List<String> out=new ArrayList<>();for(String x:users.starting(name))if(!containsKey(x))out.add(x);return out;
    }
    /** The names that a record mentions, and maybe some that none does any longer. */
    void cited(Collection<String> out){for(String k:users.keySet())if(k.charAt(0)!='#')out.add(k);}
    /** The names that mention this one, and maybe some that no longer do. */
    void mention(String name,Collection<String> out){for(Link h=users.get(name);h!=null;h=h.next)out.add(h.who);}
    /** From now on only these mention the name. */
    void keep(String name,List<String> who){Link h=null;for(String w:who)h=new Link(w,h);if(h==null)users.remove(name);else users.put(name,h);}
}
