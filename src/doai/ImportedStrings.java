package doai;

import java.util.*;
import java.util.regex.*;

/** Track explicit string declarations and exceptions to an all-string delimited
 * import. The file is never opened. A conversion can leave a type unknown. */
final class ImportedStrings {
    private static final Pattern DELIMITED=Pattern.compile("^import\\s+delim(?:i(?:t(?:e(?:d)?)?)?)?\\b");
    private static final Pattern ALL_TEXT=Pattern.compile("(?i)(?:^|\\s)string(?:c(?:o(?:ls?)?)?)?\\s*\\(\\s*_all\\s*\\)(?=\\s|$)");
    private static final Pattern NUMERIC=Pattern.compile("(?i)(?:^|\\s)numeric\\w*\\s*\\(");
    private static final Pattern SIMPLE=Pattern.compile("(?:"+Checks.SIMPLE_PREFIX+"(?:\\s*+:\\s*+|\\s++))*+");
    private static final Pattern NAME=Pattern.compile("[A-Za-z_]\\w{0,31}+");
    private static final Pattern TEXT_TYPE=Pattern.compile("str(?:[Ll]|[1-9][0-9]{0,3})");
    private static final Set<String> NUMERIC_TYPES=Set.of("byte","int","long","float","double");
    private static final Pattern OPTION=Pattern.compile("\\s*+([A-Za-z]++)(?:\\s*+\\(([^()]*+)\\))?\\s*+");
    private static final Pattern PAIR=Pattern.compile("\\w+\\s++(\\w++)\\s++(\\w++)");
    private static final Pattern GROUP=Pattern.compile("\\w+\\s++\\(([^()]++)\\)\\s*+\\(([^()]++)\\)");
    private static final Pattern ROWS=Pattern.compile("\\w+\\s++(?:if|in)\\b");
    private static final Pattern SET_OBS=Pattern.compile("set\\s++obs\\s++[0-9]++");
    private static final Pattern CLEAR_MATRIX=Pattern.compile("clear\\s++matrix");
    private static final Set<String> MODIFIERS=Set.of("force","float","dpcomma","percent");
    private static final Set<String> UNCHANGED=Set.of("assert","count","list","display","summarize","describe","codebook",
        "sort","gsort","order","save","tabulate","format","isid","browse","label","lab","notes","compress");
    private static final class Fields {
        // Zero means there is no default type. Only explicit declarations count.
        final int line;
        final Map<String,Integer> declared=new HashMap<>();
        // Newly made or converted columns, and names that may abbreviate an in-place conversion.
        final NavigableSet<String> made=new TreeSet<>();
        final Set<String> replaced=new HashSet<>();
        final Set<String> removed=new HashSet<>();
        Set<String> kept;
        // A possible numeric destination for each explicit source. A blank destination
        // means the source remains text but no longer has a trusted conversion.
        final NavigableMap<String,String> parsed=new TreeMap<>();
        Fields(int line){this.line=line;}
        boolean small(){
            return made.size()<=1024&&parsed.size()<=1024&&removed.size()<=1024
                &&replaced.size()<=1024&&(kept==null||kept.size()<=1024);
        }
        Fields copy(Map<String,String> names){
            Fields out=new Fields(line);
            declared.forEach((k,v)->out.declared.put(names.getOrDefault(k,k),v));
            for(String v:made)out.made.add(names.getOrDefault(v,v));
            for(String v:replaced)out.replaced.add(names.getOrDefault(v,v));
            out.removed.addAll(removed);
            out.removed.addAll(names.keySet());
            for(String v:names.values())out.removed.remove(v);
            if(kept!=null){
                out.kept=new HashSet<>();
                for(String v:kept)out.kept.add(names.getOrDefault(v,v));
            }
            parsed.forEach((k,v)->out.parsed.put(names.getOrDefault(k,k),names.getOrDefault(v,v)));
            return out;
        }
        boolean prefix(String name){
            String next=made.ceiling(name);
            return next!=null&&next.startsWith(name);
        }
    }
    private Fields current,preserved;
    boolean active(){return current!=null;}
    boolean source(String name){return current.declared.containsKey(name)||current.parsed.containsKey(name);}
    boolean converted(String source,String target){return target.equals(current.parsed.get(source));}
    void clear(){current=preserved=null;}

    private static boolean textType(String type){
        return TEXT_TYPE.matcher(type).matches()&&(type.equalsIgnoreCase("strL")||Integer.parseInt(type.substring(3))<=2045);
    }
    /** An untyped generate with a quoted literal also creates a string.
     * A masked macro or a value-label lookup is not a literal. */
    private static boolean textAssignment(Guards.Assignment a,Document doc,int pos){
        if(!a.type.isEmpty())return textType(a.type)&&!a.value.isBlank();
        if(a.value.indexOf('~')<0)return false;
        Expression x=a.result();
        return x!=null&&x.kind==Expression.Kind.TEXT&&Conditions.close(doc,pos+a.from+x.from)>0;
    }

    /** Only read a plain input header. A storage type belongs to the next
     * field alone. Positions, labels, macro expansions and groups are uncertain. */
    void block(Checks.Item it){
        current=null;
        if(it.key.length()>8192){clear();return;}
        Checks.Parsed p=it.syntax();
        if(!p.command.equals("input")||!SIMPLE.matcher(p.head).matches()||Checks.captured(p.head)){clear();return;}
        String header=p.body.substring(p.name.length());
        int comment=header.indexOf("//");
        if(comment>=0){
            if(comment==0||!Character.isWhitespace(header.charAt(comment-1))||header.startsWith("///",comment))return;
            header=header.substring(0,comment);
        }
        if(header.isBlank())return;
        Fields fields=new Fields(0);
        boolean typed=false,text=false;
        for(String word:Rx.split(header.strip(),"\\s+")){
            if(textType(word)||NUMERIC_TYPES.contains(word)){
                if(typed)return;
                typed=true;text=word.startsWith("str");
            }else{
                if(!NAME.matcher(word).matches()||!fields.made.add(word)||fields.made.size()>1024)return;
                if(text)fields.declared.put(word,it.line);
                typed=text=false;
            }
        }
        if(!typed&&!fields.declared.isEmpty())current=fields;
    }

    void visit(Checks.Parsed p,int depth,Document doc,int pos){
        String cmd=p.command,s=p.body;
        if(current==null&&preserved==null&&!cmd.equals("import")&&!cmd.equals("generate"))return;
        if(depth!=0||p.macro||p.frameAt>=0||!SIMPLE.matcher(p.head).matches()){clear();return;}
        if((cmd.equals("keep")||cmd.equals("drop"))&&ROWS.matcher(s).find())return;
        if(Checks.captured(p.head)&&!UNCHANGED.contains(cmd)){clear();return;}
        switch(cmd){
            case "import":
                current=null;
                if(!DELIMITED.matcher(s).find())return;
                int comma=Checks.topComma(s);
                if(comma<0)return;
                String options=s.substring(comma+1);
                if(ALL_TEXT.matcher(options).find()&&!NUMERIC.matcher(options).find())current=new Fields(doc.line(pos));
                return;
            case "preserve":
                preserved=current==null||!current.small()?null:current.copy(Map.of());
                return;
            case "restore":
                if(ProgramUse.retains(s)){current=preserved==null?null:preserved.copy(Map.of());return;}
                if(!CommandChecks.releases(s))current=s.equals("restore")?preserved:null;
                preserved=null;
                return;
            case "use":case "webuse":case "sysuse":current=null;return;
            case "clear":
                if(CLEAR_MATRIX.matcher(s).matches())return;
                current=null;if(!s.equals("clear"))preserved=null;return;
            case "set":
                if(!SET_OBS.matcher(s).matches())clear();
                return;
            case "generate":case "replace":
                Guards.Assignment a=p.note.assign();
                if(a==null||!a.sign.equals("="))current=null;
                else if(current==null&&cmd.equals("generate")&&textAssignment(a,doc,pos))current=new Fields(0);
                return;
            case "destring":
                if(current!=null&&(s.length()>8192||!destring(s)||!current.small()))current=null;
                return;
            case "rename":
                if(current!=null&&(s.length()>8192||!current.small()||!rename(s)))current=null;
                return;
            case "drop":case "keep":
                if(current!=null&&(s.length()>8192||!current.small()||!columns(s.substring(p.name.length()),cmd.equals("keep"))))current=null;
                return;
            default:if(!UNCHANGED.contains(cmd))clear();
        }
    }
    void assigned(String cmd,Guards.Assignment a,Document doc,int pos){
        if(cmd.equals("generate")){
            if(current.made.contains(a.target)){current=null;return;}
            Expression x=a.result();
            if(textAssignment(a,doc,pos))current.declared.put(a.target,doc.line(pos));
            if(current.line!=0&&x!=null&&x.kind==Expression.Kind.CALL&&x.text.equals("real")&&x.parts.size()==1){
                Expression v=x.parts.get(0);
                if(v.kind==Expression.Kind.NAME&&!current.prefix(v.text))current.parsed.putIfAbsent(v.text,"");
            }
            current.made.add(a.target);
            if(!current.small())current=null;
        }else if(!current.parsed.isEmpty()){
            // A replacement can use an abbreviation. Keep the type, withdraw stale advice.
            if(current.parsed.size()>256)current.parsed.clear();
            else current.parsed.replaceAll((v,out)->v.startsWith(a.target)||out.startsWith(a.target)?"":out);
        }
    }

    private static String[] names(String list){
        if(list.isBlank())return null;
        String[] words=Rx.split(list.strip(),"\\s+");
        for(String word:words)if(!NAME.matcher(word).matches()||word.equals("_all")||word.equals("if")||word.equals("in"))return null;
        return words;
    }

    /** Filters leave every type intact. A column list can remove the conversion,
     * the source, or both. Discard advice if a short name could refer to either. */
    private boolean columns(String list,boolean keep){
        if(list.strip().equals("_all"))return keep;
        String[] words=names(list);
        if(words==null||words.length>1024)return false;
        Set<String> mentioned=new HashSet<>(Arrays.asList(words));
        for(String name:mentioned){
            if(current.made.contains(name)||source(name))continue;
            String next=current.parsed.ceilingKey(name);
            if(current.prefix(name)||next!=null&&next.startsWith(name))return false;
        }
        if(keep){
            if(current.kept==null)current.kept=mentioned;
            else current.kept.retainAll(mentioned);
        }else current.removed.addAll(mentioned);
        current.made.removeIf(v->mentioned.contains(v)!=keep);
        current.declared.keySet().removeIf(v->mentioned.contains(v)!=keep);
        current.parsed.keySet().removeIf(v->mentioned.contains(v)!=keep);
        current.parsed.replaceAll((v,out)->current.made.contains(out)?out:"");
        return true;
    }

    /** Read top-level options only. A quoted ignore() argument is already masked. */
    private boolean destring(String s){
        int comma=Checks.topComma(s);
        if(comma<0)return false;
        String[] from=names(s.substring("destring".length(),comma)),to=null;
        Matcher option=OPTION.matcher(s);
        for(int i=comma+1;i<s.length();i=option.end()){
            if(!option.region(i,s.length()).lookingAt())return false;
            String word=Library.lower(option.group(1)),arg=option.group(2);
            if("generate".startsWith(word)){
                if(to!=null||arg==null||(to=names(arg))==null)return false;
            }else if(word.equals("replace")){
                if(to!=null||arg!=null||from==null)return false;
                to=from;
            }else if("ignore".startsWith(word)){
                if(arg==null)return false;
            }else if(arg!=null||!MODIFIERS.contains(word))return false;
        }
        if(to==null)return false;
        if(to==from){
            for(String source:from){
                // An abbreviated in-place conversion may have changed a
                // longer field. Do not keep a stale declaration for it.
                if(!current.made.contains(source)&&!source(source)&&current.prefix(source))return false;
                current.replaced.add(source);
                current.declared.remove(source);
                current.parsed.remove(source);
            }
        }else if(from!=null&&from.length==to.length){
            for(int i=0;i<from.length;i++){
                if(current.made.contains(to[i])||source(to[i]))return false;
                if(source(from[i])||current.line!=0&&!current.prefix(from[i]))current.parsed.put(from[i],to[i]);
            }
        }
        for(String target:to)current.made.add(target);
        return true;
    }

    /** A grouped rename is simultaneous. Swaps must retain the original types. */
    private boolean rename(String s){
        Matcher pair=PAIR.matcher(s);
        if(!pair.matches()){
            pair=GROUP.matcher(s);
            if(!pair.matches())return false;
        }
        String[] from=names(pair.group(1)),to=names(pair.group(2));
        if(from==null||to==null||from.length!=to.length)return false;
        Map<String,String> changes=new HashMap<>();
        for(int i=0;i<from.length;i++){
            String v=from[i];
            if(!current.made.contains(v)&&!current.parsed.containsKey(v)&&current.prefix(v))return false;
            changes.put(v,to[i]);
        }
        current=current.copy(changes);
        return true;
    }

    String advice(String name){return advice(name,false);}
    String advice(String name,boolean comparesCopy){
        if(name.length()>32)return null;
        Integer line=current.declared.get(name);
        String target=current.parsed.get(name);
        if(line!=null){
            String how=target==null||target.isEmpty()?"If the values represent numbers, create and verify a separate numeric copy. ":
                "destring with generate() leaves the string unchanged. Verify that "+target+" exists and contains the expected numbers. "+
                "Use "+target+" for the numeric comparison and any numeric missing-value check. ";
            if(comparesCopy)how="destring with generate() leaves the string unchanged. "+
                "To check "+target+", compare it with an independently verified numeric interpretation of "+name+". ";
            return "Line "+line+" creates the string field now named "+name+". "+
                "Comparing it with a number causes a type mismatch (r(109)) even with a missing-value guard. "+
                how+"Check missing and unparseable values. Keep identifiers with leading zeros as strings.";
        }
        if(current.line==0||current.made.contains(name)||current.removed.contains(name)
            ||current.kept!=null&&!current.kept.contains(name))return null;
        // A short reference may denote a generated column. Conversely the
        // argument to destring, replace could itself have been abbreviated.
        if(target==null&&current.prefix(name))return null;
        if(!current.replaced.isEmpty())for(int i=1;i<name.length();i++)
            if(current.replaced.contains(name.substring(0,i)))return null;
        String how=target==null||target.isEmpty()?"Check the field and parse numeric values explicitly. ":
            "destring with generate() leaves the source unchanged. Verify that "+target+" exists and contains the expected numbers before comparing it. ";
        return "Line "+current.line+" imports every column as a string. If "+name+" is imported, this numeric comparison gives a type mismatch (r(109)). "+
            how+"Check missing and unparseable values. Keep identifiers with leading zeros as strings.";
    }
}
