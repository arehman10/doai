package doai;

import java.util.*;
import java.util.regex.*;
import doai.Expression.Kind;

/** Facts that depend on the current import, compatibility directive or unmasked literals. */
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

    /** Runs once per statement, outside the cache of findings for identical masked text. */
    void visit(Checks.Item it,int first,int depth,boolean program){
        Checks.Parsed p=it.syntax();
        String cmd=p.command,s=p.body;
        int pos=it.pos+p.skip;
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
        if(imports.active()){
            if(a!=null&&a.sign.equals("=")){
                compare(a.result(),pos+a.from,first);
                imports.assigned(cmd,a);
            }
            for(Expression e:p.note.tests())compare(e,pos,first);
        }
        if(!regex||p.macro)return;
        int release=version;
        if(p.head.contains("vers")){
            Matcher v=LOCAL_VERSION.matcher(p.head);
            release=v.find()?Integer.parseInt(v.group(1)):0;
        }
        if(a!=null&&a.sign.equals("=")){
            Expression x=a.result();
            if(x!=null){
                if(!savedCapture)extraction(x,a.where(),pos+a.from);
                calls(x,pos+a.from,release);
            }
        }
        if(cmd.equals("keep")||cmd.equals("drop")||cmd.equals("count")||assignment)
            for(Expression e:p.note.tests())calls(e,pos,release);
    }

    /** Remove only an overlapping numeric diagnosis emitted on this statement. */
    private void discard(int first,int a,int b){
        for(int i=out.size()-1;i>=first;i--){
            Finding f=out.get(i);
            if((f.code.equals("MISS")||f.code.equals("OVERWRITE"))&&f.start>=a&&f.end<=b)out.remove(i);
        }
    }
    private static boolean number(Expression x){
        return x.kind==Kind.NUMBER||x.kind==Kind.MISSING||x.kind==Kind.NEGATE&&x.parts.get(0).kind==Kind.NUMBER;
    }
    private void compare(Expression e,int pos,int first){
        if(e==null)return;
        if(e.kind==Kind.AND||e.kind==Kind.OR||e.kind==Kind.NOT){
            for(Expression x:e.parts)compare(x,pos,first);
        }else if(e.kind==Kind.COMPARE){
            Expression left=e.parts.get(0),right=e.parts.get(1);
            Expression field=number(left)?right:number(right)?left:null;
            if(field==null||field.kind!=Kind.NAME||BUILTIN.contains(field.text)||scalars.contains(field.text)&&!imports.source(field.text))return;
            String advice=imports.advice(field.text);
            if(advice==null)return;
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
        }else if(release>0&&release<18&&call(e,"regexm")&&e.parts.size()==2){
            Expression arg=e.parts.get(1);
            String p=literal(arg,pos);
            if(p==null)return;
            PatternInfo info=pattern(p);
            if(!info.backreference&&!info.nonCapturing&&info.digits==null)return;
            String detail="Version "+release+" selects the older byte regular expression engine. ";
            if(info.nonCapturing)detail+="It cannot use a noncapturing group (?:...). The match can return zero even for an intended match. "+
                "Check the matched rows and the numbering of any captures before changing the pattern. ";
            if(info.backreference)detail+="A backreference to a captured group can match different rows under version 18 or later. ";
            if(info.digits!=null){
                String count=info.digits;
                detail+="[0-9]"+count+" matches a digit followed by the literal text "+count+". Version 18 or later reads the braces as a repetition count. ";
                if(count.length()==3)detail+="For that many ASCII digits across versions, write "+"[0-9]".repeat(count.charAt(1)-'0')+". ";
                else detail+="If you intend repetition, spell out the allowed lengths using [0-9]. ";
                detail+="Compare matched IDs on the original data. A later missing-value check cannot recover rows removed by a filter.";
            }else detail+="Verify the intended rows under the declared version.";
            int at=pos+arg.from;
            check.warn(at,Conditions.close(doc,at),"REGEXVER","Check the regexm() compatibility version",detail,"");
        }
    }
    /** An explicit count after the ASCII digit class. Ignore malformed and reversed intervals. */
    private static final Pattern DIGIT_COUNT=Pattern.compile("\\[0-9\\](\\{([1-9][0-9]{0,2})(?:,([1-9][0-9]{0,2})?)?\\})");
    /** Escaped parentheses and brackets do not introduce ordinary capture groups. */
    private static final class PatternInfo {
        int groups;
        boolean backreference,nonCapturing;
        String digits;
    }
    private static PatternInfo pattern(String s){
        PatternInfo info=new PatternInfo();
        boolean bracket=false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='\\'&&i+1<s.length()){
                if(!bracket&&reference(s,i+1,info.groups)>0)info.backreference=true;
                i++;
            }else if(c=='['){
                if(!bracket&&info.digits==null&&s.startsWith("[0-9]{",i)&&!s.contains("\\Q")){
                    Matcher m=DIGIT_COUNT.matcher(s).region(i,s.length());
                    if(m.lookingAt()&&(m.group(3)==null||Integer.parseInt(m.group(2))<=Integer.parseInt(m.group(3))))info.digits=m.group(1);
                }
                bracket=true;
            }
            else if(c==']')bracket=false;
            else if(c=='('&&!bracket){
                if(!s.startsWith("(?",i))info.groups++;
                else if(s.startsWith("(?:",i)&&!s.contains("\\Q"))info.nonCapturing=true;
            }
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
