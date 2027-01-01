package doai;

import java.util.*;

/**
 * A map from names that costs nothing to copy. A copy shares all that has not changed since, so two ways through an
 * if-block can be compared by looking at what one of them has changed. The names keep the order in which they came.
 */
class Flat<V> extends AbstractMap<String,V> {
    /** Each name has a number. All copies use the same ones. */
    private static final class Names {
        final Map<String,Integer> ids=new HashMap<>();final List<String> all=new ArrayList<>();TreeSet<String> sorted;
        int add(String k){
            Integer i=ids.get(k);if(i!=null)return i;
            int n=all.size();ids.put(k,n);all.add(k);if(sorted!=null)sorted.add(k);return n;
        }
    }
    private static final int BITS=5,SIZE=1<<BITS,LAST=SIZE-1;
    private static final class Chunk {
        /** Only the map with this key may change the chunk. */
        final Object owner;final Object[] value;final long[] place;
        Chunk(Object owner){this(owner,new Object[SIZE],new long[SIZE]);}
        private Chunk(Object owner,Object[] value,long[] place){this.owner=owner;this.value=value;this.place=place;}
    }
    private Names names=new Names();
    private Chunk[] all=new Chunk[0];
    private Object key=new Object();
    /** The list of chunks belongs to this map alone. */
    private boolean own=true;
    private int size;private long last;
    /** The numbers of the names in their order. A copy takes it over. */
    private int[] order;

    /** Another map with the same contents. */
    Flat<V> copy(){Flat<V> x=new Flat<>();x.share(this);return x;}
    void share(Flat<V> x){
        names=x.names;all=x.all;size=x.size;last=x.last;order=x.order;own=false;
        x.own=false;x.key=new Object();
    }
    @SuppressWarnings("unchecked") private V at(int id){int c=id>>BITS;if(c>=all.length||all[c]==null)return null;return (V)all[c].value[id&LAST];}
    private long place(int id){return all[id>>BITS].place[id&LAST];}
    private Chunk open(int id){
        int c=id>>BITS;
        if(c>=all.length){all=Arrays.copyOf(all,Math.max(c+1,all.length+(all.length>>1)+1));own=true;}
        else if(!own){all=all.clone();own=true;}
        Chunk x=all[c];if(x==null)return all[c]=new Chunk(key);
        return x.owner==key?x:(all[c]=new Chunk(key,x.value.clone(),x.place.clone()));
    }
    @Override public V get(Object k){Integer i=names.ids.get(k);return i==null?null:at(i);}
    @Override public boolean containsKey(Object k){return get(k)!=null;}
    @Override public int size(){return size;}
    @Override public boolean isEmpty(){return size==0;}
    @Override public V put(String k,V v){
        if(v==null)throw new NullPointerException(k);
        int id=names.add(k);V old=at(id);if(old==v)return old;
        Chunk c=open(id);c.value[id&LAST]=v;
        if(old==null){size++;c.place[id&LAST]=++last;order=null;}
        return old;
    }
    @Override public V remove(Object k){
        Integer i=names.ids.get(k);V old=i==null?null:at(i);if(old==null)return null;
        open(i).value[i&LAST]=null;size--;order=null;return old;
    }
    @Override public void clear(){all=new Chunk[0];own=true;size=0;order=null;}
    /** The new name takes the place of the old one. */
    void rename(String from,String to,V v){
        long p=place(names.ids.get(from));remove(from);put(to,v);int id=names.ids.get(to);open(id).place[id&LAST]=p;order=null;
    }
    private int[] order(){
        if(order!=null)return order;
        int[] a=new int[size];int n=0;long before=0;boolean tidy=true;
        for(int c=0;c<all.length&&n<size;c++){
            Chunk x=all[c];if(x==null)continue;
            for(int k=0;k<SIZE;k++)if(x.value[k]!=null){tidy&=x.place[k]>before;before=x.place[k];a[n++]=c<<BITS|k;}
        }
        return order=tidy?a:sorted(a);
    }
    private int[] sorted(int[] a){
        Integer[] b=new Integer[a.length];for(int i=0;i<b.length;i++)b[i]=a[i];
        Arrays.sort(b,Comparator.comparingLong(this::place));for(int i=0;i<b.length;i++)a[i]=b[i];return a;
    }
    /** Names that are in the map, in the order of the map. */
    List<String> arranged(List<String> k){if(k.size()>1)k.sort(Comparator.comparingLong(x->place(names.ids.get(x))));return k;}
    /** The names that begin like this. */
    List<String> starting(String with){
        if(names.sorted==null)names.sorted=new TreeSet<>(names.all);
        List<String> out=new ArrayList<>();
        for(String k:names.sorted.tailSet(with)){if(!k.startsWith(with))break;if(containsKey(k))out.add(k);}
        return arranged(out);
    }
    /** The two hold the same names in the same order. */
    boolean alike(Flat<V> x){
        if(size!=x.size)return false;int[] a=order(),b=x.order();if(a==b)return true;
        if(names==x.names)return Arrays.equals(a,b);
        for(int i=0;i<a.length;i++)if(!names.all.get(a[i]).equals(x.names.all.get(b[i])))return false;
        return true;
    }
    /** The names for which the two do not hold the same object: first those that are here, then those that only the other one has. */
    List<String> changed(Flat<V> x){
        List<String> here=new ArrayList<>(),there=new ArrayList<>();
        if(names!=x.names){
            for(Entry<String,V> e:entrySet())if(x.get(e.getKey())!=e.getValue())here.add(e.getKey());
            for(String k:x.keySet())if(!containsKey(k))there.add(k);
            here.addAll(there);return here;
        }
        if(all!=x.all)for(int c=0;c<Math.max(all.length,x.all.length);c++){
            Chunk a=c<all.length?all[c]:null,b=c<x.all.length?x.all[c]:null;if(a==b)continue;
            for(int k=0;k<SIZE;k++){Object p=a==null?null:a.value[k],q=b==null?null:b.value[k];if(p!=q)(p!=null?here:there).add(names.all.get(c<<BITS|k));}
        }
        arranged(here);here.addAll(x.arranged(there));return here;
    }

    private final class Walk implements Iterator<Entry<String,V>> {
        private final int[] ids=order();private int next;private String now;private V value;
        Walk(){skip();}
        private void skip(){while(next<ids.length&&at(ids[next])==null)next++;}
        @Override public boolean hasNext(){return next<ids.length;}
        @Override public Entry<String,V> next(){
            if(next>=ids.length)throw new NoSuchElementException();
            String k=now=names.all.get(ids[next]);value=at(ids[next++]);skip();
            return new SimpleEntry<String,V>(k,value){
                private static final long serialVersionUID=1;
                @Override public V setValue(V v){Flat.this.put(k,v);return super.setValue(v);}
            };
        }
        @Override public void remove(){if(now==null)throw new IllegalStateException();Flat.this.remove(now);now=null;}
    }
    @Override public Set<Entry<String,V>> entrySet(){
        return new AbstractSet<>(){
            @Override public Iterator<Entry<String,V>> iterator(){return new Walk();}
            @Override public int size(){return size;}
            @Override public void clear(){Flat.this.clear();}
        };
    }
}
