package doai;

import java.util.*;
import java.util.regex.*;
import doai.Expression.Kind;

/** Facts that depend on the current data, compatibility directive or unmasked literals. */
final class StringChecks {
    private static final Pattern ZERO=Pattern.compile("if\\s*(?:0|\\(\\s*0\\s*\\))\\s*\\{");
    private static final Pattern VERSION=Pattern.compile("vers(?:i(?:on?)?)?\\s+([0-9]{1,2})(?:\\.\\d+)?(?:\\s*,\\s*user)?");
    private static final Pattern LOCAL_VERSION=Pattern.compile("(?:^|\\s)"+VERSION.pattern()+"\\s*:");
    private static final Pattern GLOBAL=Pattern.compile("\\$[a-zA-Z_{]");
    private static final Set<String> BUILTIN=Set.of("_n","_N","_pi","_rc");
    private final Checks check;
    private final Document doc;
    private final List<Finding> out;
    private final Set<String> scalars=new HashSet<>();
    private final ImportedStrings imports=new ImportedStrings();
    private int version,outer,dead;
    private boolean inside;
    private final SavedMatches saved=new SavedMatches();

    StringChecks(Checks check,Document doc,List<Finding> out){this.check=check;this.doc=doc;this.out=out;}
    void reset(){imports.clear();saved.clear();}
    boolean skipped(){return dead!=0;}

    void block(Checks.Item item,int depth,boolean program){
        saved.clear();
        if(item.afterLimit||depth!=0||program!=inside||skipped()){imports.clear();return;}
        imports.block(item);
    }

    /** Runs once per statement, outside the cache of findings for identical masked text. */
    void visit(Checks.Item it,int first,int depth,boolean program){
        Checks.Parsed p=it.syntax();
        String cmd=p.command,s=p.body;
        int pos=it.pos+p.skip;
        if(it.afterLimit){reset();version=0;}
        if(dead!=0){
            if(depth<dead)dead=0;
            else if(cmd.equals("generate")||cmd.equals("replace"))discard(first,pos,pos+s.length());
            return;
        }
        if(depth>0&&cmd.equals("if")&&ZERO.matcher(s).matches()){dead=depth;return;}
        if(program!=inside){
            reset();
            if(program){outer=version;version=0;}else version=outer;
            inside=program;
        }
        boolean savedCapture=saved.visit(check,doc,p,pos,depth);
        if(cmd.equals("scalar")&&p.note.assign()!=null)scalars.add(p.note.assign().target);
        if(cmd.equals("clear")&&s.equals("clear all")&&depth==0&&p.head.isEmpty())scalars.clear();
        if(cmd.equals("version")){
            Matcher v=VERSION.matcher(s);
            version=depth==0&&!Checks.captured(p.head)&&v.matches()?Integer.parseInt(v.group(1)):0;
            return;
        }
        imports.visit(p,depth,doc,pos);
        if(cmd.equals("import"))return;
        boolean assignment=cmd.equals("generate")||cmd.equals("replace");
        boolean regex=s.indexOf("regex")>=0;
        if(!imports.active()&&!regex)return;
        Guards.Assignment a=assignment?p.note.assign():null;
        Expression displayed=cmd.equals("display")?Expression.read(s,p.name.length(),s.length()):null;
        if(imports.active()){
            if(a!=null&&a.sign.equals("="))compare(a.result(),pos+a.from,first);
            for(Expression e:p.note.tests())compare(e,pos,first);
            if(displayed!=null)compare(displayed,pos,first);
            if(a!=null&&a.sign.equals("="))imports.assigned(cmd,a,doc,pos);
        }
        if(!regex||p.macro)return;
        int release=version;
        if(p.head.contains("vers")){
            Matcher v=LOCAL_VERSION.matcher(p.head);
            release=0;
            while(v.find())release=Integer.parseInt(v.group(1));
        }
        if(a!=null&&a.sign.equals("=")){
            Expression x=a.result();
            if(x!=null){
                if(!savedCapture)extraction(x,a.where(),pos+a.from);
                calls(x,pos+a.from,release);
            }
        }
        if(displayed!=null)calls(displayed,pos,release);
        if(cmd.equals("keep")||cmd.equals("drop")||cmd.equals("count")||cmd.equals("assert")||cmd.equals("if")||cmd.equals("while")||assignment)
            for(Expression e:p.note.tests())calls(e,pos,release);
    }

    /** Remove only an overlapping numeric diagnosis emitted on this statement. */
    private void discard(int first,int a,int b){
        for(int i=out.size()-1;i>=first;i--){
            Finding f=out.get(i);
            if((f.code.equals("MISS")||f.code.equals("OVERWRITE"))&&f.start<b&&a<f.end)out.remove(i);
        }
    }
    private static boolean number(Expression x){
        return x.kind==Kind.NUMBER||x.kind==Kind.MISSING||x.kind==Kind.NEGATE&&x.parts.get(0).kind==Kind.NUMBER;
    }
    private void compare(Expression root,int pos,int first){
        if(root==null||root.parts.isEmpty())return;
        Deque<Expression> pending=new ArrayDeque<>();pending.push(root);
        while(!pending.isEmpty()){
            Expression e=pending.pop();
            for(Expression x:e.parts)if(!x.parts.isEmpty())pending.push(x);
            if(e.kind!=Kind.COMPARE)continue;
            Expression left=e.parts.get(0),right=e.parts.get(1);
            Expression field=number(left)?right:number(right)?left:null;
            boolean pair=left.kind==Kind.NAME&&right.kind==Kind.NAME;
            if(pair){
                if(imports.converted(left.text,right.text))field=left;
                else if(imports.converted(right.text,left.text))field=right;
            }
            if(field==null||field.kind!=Kind.NAME||BUILTIN.contains(field.text)||scalars.contains(field.text)&&!imports.source(field.text))continue;
            String advice=imports.advice(field.text,pair);
            if(advice==null)continue;
            int a=pos+e.from,b=pos+e.to;
            discard(first,a,b);
            check.err(a,b,"IMPORTTYPE","A string column is compared with a number",advice,"");
        }
    }

    private static boolean call(Expression e,String name){return e!=null&&e.kind==Kind.CALL&&e.text.equals(name);}
    private static boolean match(Expression e){return (call(e,"regexm")||call(e,"ustrregexm"))&&e.parts.size()==2;}
    private static boolean getter(Expression e){return (call(e,"regexs")||call(e,"ustrregexs"))&&e.parts.size()==1;}
    /** Direct string extraction. Do not assume that a separate earlier match still applies. */
    private void extraction(Expression value,Expression where,int pos){
        boolean conditional=call(value,"cond")&&value.parts.size()>=3&&match(value.parts.get(0));
        Expression read=conditional?value.parts.get(1):value;
        if(!getter(read))return;
        Expression test=conditional?value.parts.get(0):where;
        boolean alternative=false;
        if(test!=null&&test.kind==Kind.OR&&test.parts.size()==2){
            Expression x=test.parts.get(0),y=test.parts.get(1);
            if(match(y)){Expression swap=x;x=y;y=swap;}
            if(!match(x)||y.kind!=Kind.COMPARE||y.parts.get(0).kind!=Kind.NAME||!number(y.parts.get(1)))return;
            test=x;alternative=true;
        }
        if(!match(test))return;
        boolean unicode=test.text.equals("ustrregexm"),mixed=unicode!=read.text.equals("ustrregexs");
        if(!conditional&&!alternative&&!mixed)return;
        String name=unicode?"ustrregexs":"regexs";
        String detail=conditional?"Inside cond(), "+read.text+"() can read a group saved by an earlier match. ":"";
        if(alternative)detail+="The other side of | can select a row where the pattern failed. ";
        if(mixed)detail+=test.text+"() and "+read.text+"() use separate saved groups. ";
        check.warn(pos+read.from,pos+read.to,"REGEXCAP","Check which match supplies the capture",
            detail+"Read "+name+"() in an assignment qualified by if "+test.text+"(...) so each selected row has a successful match. Set the value for other rows separately if needed.","");
    }

    /** Read literal patterns from the document because the expression contains only a placeholder. */
    private String literal(Expression e,int pos){
        if(e.kind!=Kind.TEXT)return null;
        String s=Conditions.literal(doc,pos+e.from);
        return s==null||s.length()>2000||s.indexOf('`')>=0||GLOBAL.matcher(s).find()?null:s;
    }
    private void calls(Expression root,int pos,int release){
        Deque<Expression> pending=new ArrayDeque<>();pending.push(root);
        while(!pending.isEmpty()){
            Expression e=pending.pop();
            if(e.kind==Kind.CALL)inspect(e,pos,release);
            for(Expression x:e.parts)pending.push(x);
        }
    }
    private void inspect(Expression e,int pos,int release){
        if(e.parts.size()>=3&&(e.text.equals("ustrregexra")||e.text.equals("ustrregexrf"))){
            Expression arg=e.parts.get(2);
            String p=literal(e.parts.get(1),pos),r=literal(arg,pos);
            if(p!=null&&r!=null){
                int group=replacement(r,pattern(p).groups);
                if(group>0){
                    int at=pos+arg.from;
                    check.warn(at,Conditions.close(doc,at),"REGEXREP","Check the Unicode replacement text",
                        "In "+e.text+"(), \\"+group+" writes the digit "+group+". To insert the captured text use $"+group+" in the replacement. Check the output on matching and nonmatching rows.","");
                }
            }
        }else if(release>0&&release<18&&(call(e,"regexm")&&e.parts.size()==2||call(e,"regexr")&&e.parts.size()==3)){
            Expression arg=e.parts.get(1);
            String p=literal(arg,pos);
            if(p==null)return;
            PatternInfo info=pattern(p);
            if(!info.backreference&&!info.nonCapturing&&info.repetitions==0)return;
            String detail="Version "+release+" selects the older byte regular expression engine. ";
            if(info.nonCapturing)detail+="It cannot use a noncapturing group (?:...). The pattern can fail on intended matches. "+
                "Check the matched rows and the numbering of any captures before changing the pattern. ";
            if(info.backreference)detail+="A backreference to a captured group can match different rows under version 18 or later. ";
            if(info.repetitions>0){
                String counts=info.repetitions==1?"the count":info.repetitions==2?"both counts":"all "+info.repetitions+" counts";
                detail+="The older engine reads the braces as literal text. Version 18 or later reads them as repetition counts. "+
                    "If repetition is intended, expand "+counts+" under the declared version. "+info.examples;
                if(info.grouped)detail+="Check capture numbering before expanding a group. ";
                detail+="Compare matched IDs on the original data. A later missing-value check cannot recover rows removed by a filter.";
            }else detail+="Verify the intended rows under the declared version.";
            int at=pos+arg.from;
            check.warn(at,Conditions.close(doc,at),"REGEXVER","Check the "+e.text+"() compatibility version",detail,"");
        }
    }
    private static final Pattern COUNT=Pattern.compile("\\{([0-9]{1,9}+)(?:,([0-9]{0,9}+))?\\}");
    private static final Pattern SIMPLE_ATOM=Pattern.compile("[a-zA-Z0-9_.-]|\\[\\^?[a-zA-Z0-9_-]{1,24}+\\]");
    private static final int NONE=-1,GROUP=-2,OTHER=-3;
    private static final class PatternInfo {
        int groups,repetitions;
        boolean backreference,nonCapturing,grouped;
        final StringBuilder examples=new StringBuilder();
        /** Count every interval but bound the advice. Never duplicate captures,
         * engine-specific escapes or a long atom in the suggested spelling. */
        void count(String s,int atom,Matcher m){
            int lo=Integer.parseInt(m.group(1));
            String hi=m.group(2);
            if(hi!=null&&!hi.isEmpty()&&lo>Integer.parseInt(hi))return;
            repetitions++;
            grouped|=atom==GROUP;
            if(repetitions>8||examples.length()>340)return;
            String unit=atom>=0&&m.start()-atom<=27?s.substring(atom,m.start()):"";
            boolean simple=SIMPLE_ATOM.matcher(unit).matches();
            if(!simple&&unit.length()!=2)unit="";
            String token=unit+m.group();
            if(simple&&hi==null&&lo>=1&&lo<=9&&lo*unit.length()<=60)
                examples.append("For ").append(token).append(" use ").append(unit.repeat(lo)).append(". ");
            else examples.append("Check ").append(token).append(" at pattern position ").append(m.start()+1).append(". ");
        }
    }
    /** Skip an entire character class, including a literal initial ] and
     * embedded POSIX classes such as [[:digit:]]. */
    private static int classEnd(String s,int start){
        int i=start+1;
        if(i<s.length()&&s.charAt(i)=='^')i++;
        if(i<s.length()&&s.charAt(i)==']')i++;
        for(;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='\\')i++;
            else if(c==']')return i;
            else if(c=='['&&i+1<s.length()&&":=.".indexOf(s.charAt(i+1))>=0){
                int end=s.indexOf(s.charAt(i+1)+"]",i+2);
                if(end<0)return -1;
                i=end+1;
            }
        }
        return -1;
    }
    /** Scan the literal once. A brace is a candidate only after a repeatable
     * atom and outside character classes, escapes and quoted literal runs. */
    private static PatternInfo pattern(String s){
        PatternInfo info=new PatternInfo();
        int atom=NONE,depth=0;
        Matcher count=COUNT.matcher(s);
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='\\'&&i+1<s.length()){
                char escape=s.charAt(i+1);
                if(escape=='Q'){
                    int end=s.indexOf("\\E",i+2);
                    if(end<0)break;
                    atom=end>i+2?OTHER:NONE;
                    i=end+1;
                }else if("xNpPgk".indexOf(escape)>=0&&s.startsWith("{",i+2)){
                    int end=s.indexOf('}',i+3);
                    if(end<0)break;
                    atom=OTHER;i=end;
                }else{
                    if(reference(s,i+1,info.groups)>0)info.backreference=true;
                    atom="AbBGZz".indexOf(escape)<0?i:NONE;
                    i++;
                }
            }else if(c=='['){
                atom=i;i=classEnd(s,i);
                if(i<0)break;
            }else if(c=='('){
                atom=NONE;depth++;
                if(!s.startsWith("(?",i))info.groups++;
                else if(s.startsWith("(?:",i))info.nonCapturing=true;
            }else if(c==')'){
                atom=depth>0?GROUP:NONE;
                if(depth>0)depth--;
            }else if(c=='{'){
                if(atom!=NONE&&count.region(i,s.length()).lookingAt()){
                    info.count(s,atom,count);
                    i=count.end()-1;
                }
                atom=NONE;
            }else atom="^$|*+?}".indexOf(c)<0?i:NONE;
        }
        return info;
    }
    private static int replacement(String s,int groups){
        for(int i=0;i+1<s.length();i++)if(s.charAt(i)=='\\'){
            int group=reference(s,++i,groups);
            if(group>0)return group;
        }
        return 0;
    }
    private static int reference(String s,int i,int groups){
        int group=s.charAt(i)-'0';
        if(group<1||group>9||group>groups||i+1<s.length()&&Character.isDigit(s.charAt(i+1)))return 0;
        return group;
    }
}
