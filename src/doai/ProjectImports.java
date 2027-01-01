package doai;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import doai.Project.At;
import doai.Expression.Kind;

/** Follow all-text imports and exact generated values across literal do-files.
 * Require complete, acyclic calls. No facts flow between independent entries. */
final class ProjectImports {
    // Allow these read-only commands only in a separate reporting script.
    private static final Set<String> REPORTS=Set.of("display","list","describe","codebook");
    private static boolean singleRow(String tail){
        return Rx.matches(tail,"(?:in\\s+|if\\s+_n\\s*==\\s*)[1-9][0-9]{0,8}");
    }
    private static final class Step {
        final String text,cmd;
        final int pos;
        Unit child;
        Step(int pos,String text,String cmd){this.pos=pos;this.text=text;this.cmd=cmd;}
    }
    private static final class Unit {
        final String file;
        final Document doc;
        final List<Step> steps=new ArrayList<>();
        boolean called,caller,report;
        String definition;
        boolean ended;
        Unit(Project.Reader reader){file=reader.file;doc=reader.doc;}
        /** Keep a complete, literal program in its own file. The reader marks
         * the header direct and the body and end inside the program. Its
         * statements never establish values in the calling scripts. */
        boolean store(int pos,String s,String cmd,boolean direct){
            if(!doc.row(doc.line(pos)).strip().equals(s))return false;
            if(direct){
                String[] words=Rx.split(s,"\\s+");
                if(!steps.isEmpty()||words.length!=3||!words[0].equals("program")||!words[1].equals("define")
                    ||!Rx.matches(words[2],"[A-Za-z][A-Za-z0-9_]{0,31}"))return false;
                String name=Library.lower(words[2]);
                if(Library.COMMON.contains(name)||Library.ABBR.containsKey(name)||"replace".startsWith(name)
                    ||"define".startsWith(name)||Set.of("dro","properties","classutil").contains(name))return false;
                definition=name;
            }else if(definition==null||ended)return false;
            else if(cmd.equals("end")){
                if(!s.equals("end")||steps.size()<2)return false;
                ended=true;
            }else{
                Expression value;
                if(cmd.equals("display")&&s.startsWith("display"))value=Expression.all(s.substring(7).strip());
                else if(cmd.equals("replace")&&s.startsWith("replace")){
                    Guards.Assignment a=new Guards.Note(s).assign();
                    if(a==null||!a.type.isEmpty()||!a.sign.equals("=")||s.indexOf(':')>=0||a.target.startsWith("_")
                        ||a.target.length()>32||a.result()==null||!singleRow(a.value.substring(a.result().shut).strip()))return false;
                    value=a.result();
                }else return false;
                if(value==null||!Update.plain(value))return false;
            }
            steps.add(new Step(pos,s,cmd));
            return true;
        }
        boolean reportOnly(){
            for(Step step:steps)if(!REPORTS.contains(step.cmd)&&!step.cmd.equals("count")&&!step.cmd.equals("summarize"))return false;
            return true;
        }
        At ref(int pos){
            int line=doc.line(pos);
            return new At(file,line,pos-doc.lineStart(line)+1,0);
        }
        /** Only blank lines or whole-line comments may be absent from the
         * statement stream. A skipped block or a stripped prefix ends proof. */
        boolean complete(Step localUpdate){
            if(doc.count()>8192)return false;
            int next=1;
            for(Step step:steps){
                int line=doc.line(step.pos);
                if(line<next||!empty(next,line)||step.pos+step.text.length()>doc.lineEnd(line))return false;
                if(!doc.text.substring(doc.lineStart(line),step.pos).isBlank())return false;
                String raw=doc.row(line);
                if(raw.contains("///")||raw.contains("/*")||raw.indexOf('$')>=0
                    ||raw.indexOf('`')>=0&&step!=localUpdate)return false;
                next=line+1;
            }
            return empty(next,doc.count()+1);
        }
        boolean empty(int start,int end){
            for(int i=start;i<end;i++){
                String row=doc.row(i).stripLeading();
                if(!row.isEmpty()&&!row.startsWith("*")&&!row.startsWith("//"))return false;
                if(row.contains("///")||row.contains("/*"))return false;
            }
            return true;
        }
    }
    private final Map<String,Unit> files=new LinkedHashMap<>();
    private int count,size;
    private boolean loads,converts,calls,compares,initialize,update,padded,definitions,locals;
    boolean closed;
    private void stop(){closed=true;files.clear();}

    /** Called on the ordered project reader, including for parallel scans.
     * A single unsupported statement retires this check for the scan. */
    void visit(Project.Reader reader,int pos,String s,String cmd,boolean direct){
        if(++count>1024){stop();return;}
        if(!direct||cmd.equals("program")){
            if(count>64||s.length()>2048||loads||converts){stop();return;}
            Unit unit=direct?document(reader):files.get(reader.file);
            if(unit==null||!unit.store(pos,s,cmd,direct)){stop();return;}
            definitions=true;
            return;
        }
        // Only the update proof accepts aligned numeric assignments. Keep
        // original offsets and count a run of horizontal padding once.
        if(s.length()>2048){
            if(!cmd.equals("generate")&&!cmd.equals("replace")||!Expression.fits(s,0,s.length(),2048)){stop();return;}
            padded=true;
        }
        switch(cmd){
            case "do":case "run":calls=true;break;
            case "local":case "c_local":
                if(!Rx.matches(s,cmd+"\\s+[A-Za-z][A-Za-z0-9_]{0,30}\\s+(?:-?[0-9]{1,7}|\\.[a-z]?)")){stop();return;}
                locals=true;break;
            case "set":
                if(!s.startsWith("set ")||!s.substring(4).stripLeading().startsWith("obs ")){stop();return;}
                initialize=true;break;
            case "replace":
                if(s.indexOf('=')<0){stop();return;}
                update=true;break;
            case "import":loads=true;break;
            case "destring":converts=true;break;
            case "rename":break;
            case "generate":compares=true;break;
            case "clear":case "use":case "sysuse":case "webuse":case "summarize":break;
            case "count":case "assert":case "keep":case "drop":compares=true;break;
            default:if(!REPORTS.contains(cmd)){stop();return;}
        }
        if((initialize||update||padded||definitions)&&(count>64||loads||converts)){stop();return;}
        if(locals&&(count>12||initialize||loads||converts||padded||definitions)){stop();return;}
        Unit unit=document(reader);
        if(unit==null)return;
        if(unit.definition!=null){stop();return;}
        if(REPORTS.contains(cmd))unit.report=true;
        if(cmd.equals("do")||cmd.equals("run"))unit.caller=true;
        unit.steps.add(new Step(pos,s,cmd));
    }
    Unit document(Project.Reader reader){
        String file=reader.file;
        Unit unit=files.get(file);
        if(unit==null){
            if(file.indexOf('/')>=0||!file.endsWith(".do")||files.size()>=256||
                (size+=reader.doc.text.length())>1_000_000){stop();return null;}
            unit=new Unit(reader);files.put(file,unit);
        }
        return unit;
    }

    /** Resolve only exact neighboring scripts with no arguments. A second
     * invocation or alternative caller would leave the entry state ambiguous. */
    private boolean link(Unit unit,Step step){
        int line=unit.doc.line(step.pos);
        String raw=unit.doc.text.substring(step.pos,unit.doc.lineEnd(line)).stripTrailing();
        String name=new Checks.Parsed(step.text).name;
        String file=raw.substring(name.length()).stripLeading();
        if(file.startsWith("\"")){
            String literal=LocalFlow.literal(unit.doc,step.pos+raw.length()-file.length());
            if(literal.isEmpty()||!file.equals("\""+literal+"\""))return false;
            file=literal;
        }else if(file.chars().anyMatch(Character::isWhitespace))return false;
        if(file.indexOf('.')<0)file+=".do";
        else if(!file.endsWith(".do"))return false;
        Unit child=files.get(file);
        if(child==null||child.called)return false;
        child.called=true;step.child=child;return true;
    }
    private static boolean number(Expression e){
        return e.kind==Kind.NUMBER||e.kind==Kind.MISSING||e.kind==Kind.NEGATE&&e.parts.get(0).kind==Kind.NUMBER;
    }
    /** Excluding missing values does not parse the text. Only accept a direct
     * nonmissing test of the exact source compared on the other side. */
    private static boolean nonmissing(Expression e,String source){
        if(e.kind!=Kind.NOT)return false;
        Expression call=e.parts.get(0);
        if(call.kind!=Kind.CALL||!(call.text.equals("missing")||call.text.equals("mi"))||call.parts.size()!=1)return false;
        Expression arg=call.parts.get(0);
        return arg.kind==Kind.NAME&&arg.text.equals(source);
    }
    /** Proceed past a read only for a count or summary on a verified conversion pair.
     * A failed assertion, row filter or unknown field must end the proof. */
    private static final class Flow {
        final ImportedStrings fields=new ImportedStrings();
        final Map<String,String> generated=new HashMap<>();
        String aliasSource,aliasAdvice;
        At source,comparison;
        String advice;
        boolean stopped,quoted;
        int reads;
        boolean numeric(String name){
            return reads<16&&generated.containsKey(name)&&!fields.source(name);
        }
        /** A masked string must be a closed literal in the original line.
         * Limit quoted reads to the text side of an explicit conversion pair. */
        boolean count(Unit unit,Step step,Expression left,Expression right,String name,boolean text){
            String op=step.text.substring(left.shut,right.open).strip();
            // The expression reader normalizes a lone '=' for diagnostic purposes.
            if(op.startsWith("=")&&!op.startsWith("=="))return false;
            if(!text)return numeric(name);
            if(reads>=16||!fields.source(name)||!generated.containsValue(name)||fields.advice(name)==null)return false;
            if(!op.equals("==")&&!op.equals("!=")&&!op.equals("~="))return false;
            int pos=step.pos+(left.kind==Kind.TEXT?left:right).from;
            return unit.doc.text.startsWith("\"\"",pos)||!LocalFlow.literal(unit.doc,pos).isEmpty();
        }
        boolean summary(Checks.Parsed p){
            int comma=Checks.topComma(p.body);
            if(comma>=0&&!p.body.substring(comma+1).strip().equals("meanonly"))return false;
            return numeric(p.body.substring(p.name.length(),comma<0?p.body.length():comma).strip());
        }
        /** ImportedStrings has already checked the destring options. Reuse the
         * named destinations only for matched, explicit source/output pairs. */
        void outputs(Checks.Parsed p){
            var m=Guards.option(Guards.MADE,p.body);
            if(!m.lookingAt()||m.start()<=p.name.length()){generated.clear();return;}
            String[] from=Rx.split(p.body.substring(p.name.length(),m.start()).strip(),"\\s+");
            String[] to=Rx.split(m.group(1).strip(),"\\s+");
            if(from.length!=to.length||generated.size()+to.length>256){generated.clear();return;}
            for(int i=0;i<to.length;i++){
                if(!fields.source(from[i])||fields.source(to[i])||generated.putIfAbsent(to[i],from[i])!=null){
                    generated.clear();return;
                }
            }
        }
        /** Only a single, simultaneous rename of the exact source and its parsed
         * field is unambiguous here. ImportedStrings validates the command. */
        boolean renamed(Checks.Parsed p,Unit unit,Step step){
            if(source==null||aliasAdvice!=null||generated.size()!=1)return false;
            List<String> names=Conditions.words(p.body.substring(p.name.length()));
            if(names.size()!=4)return false;
            int k=generated.containsKey(names.get(0))?0:1;
            String text=names.get(1-k),parsed=names.get(k),raw=names.get(3-k),value=names.get(2+k);
            if(!text.equals(generated.get(parsed))||text.equals(raw)||parsed.equals(value)||raw.equals(value))return false;
            // A swap is valid. An existing field outside this pair would conflict.
            if(!parsed.equals(raw)&&fields.source(raw)||!text.equals(value)&&fields.advice(value)==null)return false;
            fields.visit(p,0,unit.doc,step.pos);
            if(!fields.active()||!fields.source(raw)||fields.source(value)||fields.advice(raw)==null)return false;
            generated.clear();
            generated.put(value,raw);
            aliasSource=raw;
            aliasAdvice="Line "+source.line+" imports every column as a string. If "+text+" is imported, destring with generate() "+
                "creates "+parsed+" and leaves "+text+" as text. "+unit.ref(step.pos).ref()+" renames "+text+" to "+raw+
                " and "+parsed+" to "+value+". Comparing "+raw+" to a number gives a type mismatch (r(109)). "+
                "Verify that "+value+" was parsed correctly. Check missing and unparseable values. Keep identifiers with leading zeros as strings.";
            return true;
        }
        void read(Unit unit,int depth){
            if(depth>32){stopped=true;return;}
            for(Step step:unit.steps){
                if(stopped)return;
                if(step.child!=null){read(step.child,depth+1);continue;}
                Checks.Parsed p=new Checks.Parsed(step.text);
                if(!p.command.equals(step.cmd)){stopped=true;return;}
                if(step.cmd.equals("clear")||step.cmd.equals("use")||step.cmd.equals("webuse")||step.cmd.equals("sysuse")){
                    fields.visit(p,0,unit.doc,step.pos);
                    if(!fields.active()){source=null;generated.clear();aliasAdvice=null;}
                    continue;
                }
                if(step.cmd.equals("rename")){
                    if(!renamed(p,unit,step)){stopped=true;return;}
                    continue;
                }
                if(step.cmd.equals("import")||step.cmd.equals("destring")){
                    if(aliasAdvice!=null&&step.cmd.equals("destring")){stopped=true;return;}
                    fields.visit(p,0,unit.doc,step.pos);
                    if(!fields.active()){stopped=true;return;}
                    if(step.cmd.equals("import")){source=unit.ref(step.pos);generated.clear();aliasAdvice=null;}
                    else outputs(p);
                    continue;
                }
                stopped=true;
                if(source==null)return;
                if(step.cmd.equals("summarize")){
                    if(!summary(p))return;
                    reads++;stopped=false;continue;
                }
                int offset=0;
                Expression e,guard=null;
                if(step.cmd.equals("generate")){
                    // Inspect only the direct right-hand comparison of a new,
                    // numeric column. This assignment always ends the route.
                    Guards.Assignment a=p.note.assign();
                    if(step!=unit.steps.get(unit.steps.size()-1)||aliasAdvice!=null||a==null||!a.sign.equals("=")||
                        a.some()||a.type.startsWith("str")||fields.advice(a.target)==null||
                        fields.source(a.target)||generated.containsKey(a.target)||Checks.topComma(a.value)>=0)return;
                    e=a.result();
                    if(e==null||e.kind!=Kind.COMPARE||e.shut!=a.value.length())return;
                    offset=a.from;
                }else{
                    if(p.note.tests().size()!=1)return;
                    e=p.note.tests().get(0);
                    if(e.shut!=step.text.length())return;
                }
                int start=e.open;
                if(e.kind==Kind.AND){
                    if(e.parts.size()!=2)return;
                    int i=e.parts.get(0).kind==Kind.COMPARE?0:1;
                    guard=e.parts.get(1-i);e=e.parts.get(i);
                }
                if(e.kind!=Kind.COMPARE)return;
                Expression left=e.parts.get(0),right=e.parts.get(1);
                boolean text=left.kind==Kind.TEXT||right.kind==Kind.TEXT;
                Expression field=text?(left.kind==Kind.TEXT?right:left):number(left)?right:number(right)?left:null;
                if(field==null||field.kind!=Kind.NAME||guard!=null&&!nonmissing(guard,field.text))return;
                if(step.cmd.equals("count")&&start>=p.name.length()&&step.text.substring(p.name.length(),start).strip().equals("if")
                        &&count(unit,step,left,right,field.text,text)){
                    quoted|=text;
                    reads++;stopped=false;continue;
                }
                if(text)return;
                if(source.file.equals(unit.file)||!fields.source(field.text))return;
                if(aliasAdvice!=null&&!field.text.equals(aliasSource))return;
                advice=aliasAdvice==null?fields.advice(field.text):aliasAdvice;
                if(advice!=null&&offset!=0)advice+=" The assignment also requires a new target name.";
                if(advice!=null&&guard!=null)advice+=" Excluding missing values does not convert text to numbers.";
                if(advice!=null)comparison=unit.ref(step.pos+offset+e.from);
            }
        }
    }
    /** Check a closed sequence on a newly created dataset. The target,
     * selector and inputs must be known on the same selected row. */
    private static final class Update {
        private static final Pattern SINGLE=Pattern.compile("(?<![!~=<>])=(?!=)");
        final Map<String,Expression> values=new HashMap<>();
        final Map<String,At> assigned=new HashMap<>();
        final Set<Integer> rows=new TreeSet<>(Set.of(1));
        int observations=-1;
        boolean loaded;
        Guards.Assignment change;
        At position;

        // Expression also classifies date literals as numbers. Only ordinary
        // finite spellings have an exact numeric value available here.
        static boolean plain(Expression e){
            return e.kind==Kind.NUMBER&&e.text.length()<=32&&e.to-e.from==e.text.length()
                &&e.text.indexOf('(')<0&&!e.text.startsWith("--")
                &&Double.isFinite(e.value())&&(e.value()!=0||!e.text.startsWith("-"));
        }
        /** A strict comparison with plain dot rules out every missing code.
         * In a disjunction require every arm to be one such input test. */
        static String finiteTest(Expression e){
            if(e.kind!=Kind.COMPARE)return null;
            int i=e.text.equals("<")?0:e.text.equals(">")?1:-1;
            if(i<0)return null;
            Expression field=e.parts.get(i),bound=e.parts.get(1-i);
            return field.kind==Kind.NAME&&bound.kind==Kind.MISSING&&bound.text.equals(".")?field.text:null;
        }
        boolean selected(Expression where,String name,Set<String> inputs,boolean division,int row){
            Expression score=at(name,row);
            if(score.kind!=Kind.NUMBER)return false;
            boolean selected=false;
            for(Expression part:where.kind==Kind.AND?where.parts:List.of(where)){
                if(part.kind==Kind.NOT){
                    Expression call=part.parts.get(0);
                    if(call.kind!=Kind.CALL||!(call.text.equals("missing")||call.text.equals("mi"))
                        ||call.parts.isEmpty())return false;
                    for(Expression arg:call.parts)if(arg.kind!=Kind.NAME||!assigned.containsKey(arg.text)
                        ||at(arg.text,row).kind!=Kind.NUMBER)return false;
                    continue;
                }
                if(part.kind==Kind.OR){
                    boolean passes=false;
                    for(Expression arm:part.parts){
                        String input=finiteTest(arm);
                        if(input==null||!inputs.contains(input))return false;
                        if(at(input,row).kind==Kind.NUMBER)passes=true;
                    }
                    if(!passes)return false;
                    continue;
                }
                String measured=finiteTest(part);
                if(measured!=null){
                    if(!assigned.containsKey(measured)||at(measured,row).kind!=Kind.NUMBER)return false;
                    continue;
                }
                if(part.kind!=Kind.COMPARE)return false;
                int k=part.parts.get(0).kind==Kind.NAME?0:1;
                Expression field=part.parts.get(k),limit=part.parts.get(1-k);
                if(field.kind!=Kind.NAME||!plain(limit))return false;
                // A test such as divisor>=0 still admits zero. Check it
                // on this row without treating it as the independent group.
                if(division&&inputs.contains(field.text)&&limit.value()==0){
                    Expression value=at(field.text,row);
                    if(value.kind!=Kind.NUMBER||!Boolean.TRUE.equals(part.at(field.text,(char)0,value.value())))return false;
                    continue;
                }
                boolean equal=part.text.equals("==");
                if(!equal&&!part.text.startsWith(">")&&!part.text.startsWith("<"))return false;
                if(!field.text.equals(name)||!Boolean.TRUE.equals(part.at(name,(char)0,score.value())))return false;
                if(equal||k==(part.text.startsWith(">")?0:1))selected=true;
            }
            return selected;
        }
        /** Only literals and row-number branches. Row tests can change truth
         * at a cutoff or just after it. Never walk the declared observations. */
        boolean exact(Expression e,boolean wide,int depth){
            if(e.kind==Kind.MISSING)return e.text.equals(".")||Rx.matches(e.text,"[.][a-z]");
            if(plain(e)){
                double x=e.value();
                return x==Math.rint(x)&&(wide?Math.abs(x)<=1_000_000_000:x>=-127&&x<=100);
            }
            if(depth>=5||e.kind!=Kind.CALL||!e.text.equals("cond")||e.parts.size()!=3)return false;
            Expression test=e.parts.get(0);
            if(test.kind!=Kind.COMPARE)return false;
            int k=test.parts.get(0).kind==Kind.NAME?0:1;
            Expression field=test.parts.get(k),n=test.parts.get(1-k);
            if(field.kind!=Kind.NAME||!field.text.equals("_n")||!plain(n))return false;
            double cutoff=n.value();
            if(cutoff!=Math.rint(cutoff))return false;
            if(cutoff>=1&&cutoff<=observations){
                rows.add((int)cutoff);
                if(cutoff<observations)rows.add((int)cutoff+1);
            }
            return rows.size()<=64&&exact(e.parts.get(1),wide,depth+1)&&exact(e.parts.get(2),wide,depth+1);
        }
        Expression at(String name,int row){
            Expression value=values.get(name);
            while(value.kind==Kind.CALL)
                value=value.parts.get(Boolean.TRUE.equals(value.parts.get(0).at("_n",(char)0,row))?1:2);
            return value;
        }
        boolean read(Unit unit,int depth,boolean separate){
            if(depth>16)return false;
            // A do or run can load the program. Its validated body runs only
            // if invoked, which the closed command list does not permit.
            if(unit.definition!=null){
                if(separate||!unit.called||!unit.ended)return false;
                loaded=true;
                return true;
            }
            for(Step step:unit.steps){
                if(change!=null)return false;
                if(step.child!=null){
                    if(separate||!read(step.child,depth+1,false))return false;
                    continue;
                }
                // A new dataset discards every value and row boundary. The
                // next command must again set a literal observation count.
                if(step.text.equals("clear")&&observations!=0){
                    values.clear();assigned.clear();rows.clear();rows.add(1);
                    observations=0;continue;
                }
                // Only the active chain needs a known observation count.
                // Separate files may write only their own columns below.
                if(observations<0&&!separate)return false;
                if(observations==0){
                    if(!step.cmd.equals("set"))return false;
                    String[] set=Rx.split(step.text,"\\s+");
                    if(set.length!=3||!set[1].equals("obs")||!Rx.matches(set[2],"[1-9][0-9]{0,8}"))return false;
                    observations=Integer.parseInt(set[2]);continue;
                }
                if(!step.cmd.equals("generate")&&!step.cmd.equals("replace"))return false;
                Checks.Parsed p=new Checks.Parsed(step.text);
                Guards.Assignment a=p.note.assign();
                if(!p.command.equals(step.cmd)||a==null||a.ranged()&&!separate||a.type.startsWith("str")||a.target.startsWith("_")
                    ||!a.sign.equals("=")||a.result()==null||Checks.topComma(a.value)>=0
                    ||SINGLE.matcher(a.value).find())return false;
                if(step.cmd.equals("generate")){
                    if(a.some()||values.size()>=16||values.putIfAbsent(a.target,a.result())!=null
                        ||!exact(a.result(),a.type.equals("double"),0))return false;
                    assigned.put(a.target,unit.ref(step.pos));
                }else if(separate){
                    // This uncalled file supplies no values to the driver.
                    // Only admit literal writes to its own numeric columns.
                    if(!assigned.containsKey(a.target)||!exact(a.result(),true,0))return false;
                    String tail=a.value.substring(a.result().shut).strip();
                    if(!tail.isEmpty()&&!singleRow(tail))return false;
                }else{
                    if(a.where()==null||a.at()+a.where().shut!=a.value.length())return false;
                    change=a;position=unit.ref(step.pos+a.from+a.result().open);
                }
            }
            return true;
        }
        void report(Project project,Unit entry){
            if(change==null)return;
            Expression where=change.where();
            String target=change.target;
            if(!assigned.containsKey(target)||position.file.equals(assigned.get(target).file))return;
            Set<String> inputs=SelectionChecks.groupInputs(target,change.result(),where);
            Set<String> divisors=SelectionChecks.zeroDivisors(change.result(),where);
            // A test on the only input can make a missing-value warning
            // redundant without excluding zero from the selected rows.
            if(inputs.isEmpty())inputs=divisors;
            if(inputs.isEmpty()||inputs.contains(target))return;
            Set<String> fields=new HashSet<>();where.names(fields);
            boolean guarded=fields.removeAll(inputs);
            if(fields.size()!=1)return;
            String grade=fields.iterator().next();
            if(grade.equals(target)||!assigned.containsKey(grade))return;
            // Reject partial knowledge, including a selector or target on
            // the right side and any unverified operand or abbreviation.
            fields.clear();change.result().names(fields);
            if(!fields.equals(inputs))return;
            for(String name:inputs)if(!assigned.containsKey(name)||position.file.equals(assigned.get(name).file))return;
            // At most 64 boundaries and 12 operands. A guard on one operand
            // can still leave a different selected row exposed.
            boolean division=SelectionChecks.division(change.result());
            Map<String,Integer> losses=new LinkedHashMap<>(),zeros=new LinkedHashMap<>();
            for(int row:rows){
                Expression prior=at(target,row);
                if(prior.text.equals(".")||!selected(where,grade,inputs,division,row))continue;
                for(String name:inputs){
                    Expression value=at(name,row);
                    if(prior.kind==Kind.NUMBER&&value.kind==Kind.MISSING)losses.putIfAbsent(name,row);
                    if(value.kind==Kind.NUMBER&&divisors.contains(name)&&value.value()==0)zeros.putIfAbsent(name,row);
                }
            }
            if(losses.isEmpty()&&zeros.isEmpty())return;
            StringBuilder why=new StringBuilder("If ").append(entry.file).append(" runs these scripts in order");
            if(loaded)why.append(" and the program definitions succeed");
            why.append(", ");
            losses.forEach((input,row)->why.append(assigned.get(input).ref()).append(" leaves ").append(input)
                .append(" missing on row ").append(row).append(". On that row, ").append(target).append(" holds ")
                .append(at(target,row).text).append(" and the test on ").append(grade).append(" passes. "));
            if(!zeros.isEmpty()){
                zeros.forEach((input,row)->why.append(assigned.get(input).ref()).append(" sets ").append(input)
                    .append(" to zero on row ").append(row).append(". On that row, ").append(target).append(" holds ")
                    .append(at(target,row).text).append(" and the test on ").append(grade).append(" passes. "));
                why.append("Division by zero produces plain missing (.) and can erase the previous value or code in ")
                    .append(target).append(". A missing-value check alone still permits zero. ");
                Set<String> measured=where.holds(true,v->false);
                StringJoiner guard=new StringJoiner(" & ");
                if(!losses.isEmpty())guard.add("!missing("+String.join(", ",losses.keySet())+")");
                for(String name:zeros.keySet()){
                    if(!losses.containsKey(name)&&!measured.contains(name))guard.add("!missing("+name+")");
                    guard.add(name+"!=0");
                }
                why.append("To preserve it, keep the current condition and any existing missing-value guards. Also require ").append(guard).append(". ");
                losses.putAll(zeros);
            }else{
                why.append(guarded?"The current condition":"Checking "+grade+" alone").append(" still lets the update erase ")
                    .append(target).append(". If that value should survive, require !missing(")
                    .append(String.join(", ",losses.keySet())).append(") for the update. ");
                if(inputs.size()>losses.size()&&!guarded)why.append("Check the other inputs for missing values too. ");
                if(division)why.append("Also check that each divisor is nonzero. ");
            }
            project.warn(position,"OVERWRITE","Check "+String.join(", ",losses.keySet())+" before replacing "+target,
                why.append("Decide separately which rows should qualify.").toString());
        }
    }
    /** Only arithmetic for which missing in a named leaf propagates to
     * plain missing. A function, subscript, power or logical test may not. */
    private static boolean propagates(Expression value,String operand,Map<String,String> locals,Set<String> gaps){
        if(!value.smallGuard()||!value.spreads())return false;
        Deque<Expression> todo=new ArrayDeque<>();
        todo.add(value);
        boolean field=false;
        int terms=0;
        while(!todo.isEmpty()){
            Expression part=todo.removeLast();
            switch(part.kind){
                case SUM:case PRODUCT:case QUOTIENT:case NEGATE:todo.addAll(part.parts);break;
                case NAME:if(!part.text.equals(operand))return false;field=true;break;
                case NUMBER:if(!Update.plain(part))return false;break;
                case UNKNOWN:
                    String local=locals.get(SelectionChecks.localName(part));
                    if(local==null||++terms>8)return false;
                    if(local.startsWith("."))gaps.add(part.text);
                    break;
                default:return false;
            }
        }
        return field&&terms>0;
    }
    /** One direct call, literal numeric locals in the caller and a single
     * final update. Only a terminal c_local can return a missing code. */
    private void entered(Project project){
        if(files.size()!=2||!update||count>12||definitions)return;
        Iterator<Unit> units=files.values().iterator();
        Unit first=units.next(),second=units.next();
        if(first.caller==second.caller||first.file.equalsIgnoreCase(second.file))return;
        Unit caller=first.caller?first:second,source=first.caller?second:first;
        if(caller.doc.text.length()>2048||caller.steps.size()<3||caller.steps.size()>10)return;
        if(source.steps.size()<2||source.steps.size()>4||source.doc.text.length()>8192||source.doc.count()>72)return;
        Document doc=source.doc;
        Step clear=source.steps.get(0),gen=source.steps.get(1);
        int start=doc.line(clear.pos),end=doc.line(gen.pos),tail=end;
        // At most two literal writes to the same caller local. No hidden
        // commands between them, and only the last value reaches the caller.
        Step transfer=null;
        String returned=null,code=null;
        for(int i=2;i<source.steps.size();i++){
            Step step=source.steps.get(i);
            int line=doc.line(step.pos);
            if(!step.cmd.equals("c_local")||line<=tail||!source.empty(tail+1,line)
                ||!doc.row(line).strip().equals(step.text))return;
            String[] binding=Rx.split(step.text,"\\s+");
            if(returned!=null&&!returned.equals(binding[1]))return;
            transfer=step;returned=binding[1];code=binding[2];tail=line;
        }
        if(transfer!=null&&!code.startsWith("."))return;
        Step last=caller.steps.get(caller.steps.size()-1);
        if(!last.cmd.equals("replace")||last.text.length()>1024||!caller.complete(last)
            ||!caller.doc.row(caller.doc.line(last.pos)).strip().equals(last.text))return;
        Map<String,String> declared=new HashMap<>();
        for(Step step:caller.steps){
            if(step==last)break;
            if(step.cmd.equals("local")){
                String[] binding=Rx.split(step.text,"\\s+");
                if(!caller.doc.row(caller.doc.line(step.pos)).strip().equals(step.text)
                    ||declared.put(binding[1],binding[2])!=null)return;
            }else if(!step.cmd.equals("do")&&!step.cmd.equals("run")||!link(caller,step)||step.child!=source)return;
            else if(transfer!=null){
                // Change only an existing measured binding at the call.
                // The duplicate declaration check also rejects a later rebind.
                String previous=declared.get(returned);
                if(previous==null||previous.startsWith(".")||!step.text.startsWith(step.cmd))return;
                declared.put(returned,code);
            }
        }
        if(!source.called||declared.isEmpty())return;
        Checks.Parsed p=new Checks.Parsed(last.text);
        Guards.Assignment a=p.note.assign();
        if(a==null||p.repeat!=null||!a.type.isEmpty()||!a.sign.equals("=")||a.result()==null||a.ranged()
            ||a.where()==null||a.at()+a.where().shut!=a.value.length()||a.value.indexOf('`',a.at())>=0)return;
        if(!p.macro||p.braces||p.frameAt>=0||last.text.indexOf(':')>=0)return;
        Set<String> gaps=new LinkedHashSet<>(),fields=new HashSet<>();
        a.result().names(fields);
        if(fields.size()!=1||SelectionChecks.groupFields(a.target,fields,a.where()).isEmpty())return;
        String operand=fields.iterator().next();
        if(!propagates(a.result(),operand,declared,gaps))return;
        fields.clear();a.where().names(fields);
        if(transfer!=null){
            // Isolate this one cause. Do not attribute a second local or a
            // potential zero divisor to the value returned by the setup.
            if(gaps.size()!=1||!gaps.contains("`"+returned+"'")||SelectionChecks.division(a.result())
                ||last.text.indexOf('`')!=last.text.lastIndexOf('`')||Update.SINGLE.matcher(a.value).find())return;
            fields.remove(operand);
        }
        if(fields.size()!=1||fields.contains(a.target)||fields.contains(operand))return;
        // Entered rows use NaN for every missing code. Only comparisons
        // against finite numbers and tests of measured status preserve that.
        for(Expression term:a.where().kind==Kind.AND?a.where().parts:List.of(a.where())){
            if(term.kind==Kind.COMPARE){
                int k=term.parts.get(0).kind==Kind.NAME?0:1;
                if(term.parts.get(k).kind!=Kind.NAME)return;
                if((!Update.plain(term.parts.get(1-k))||term.parts.get(k).text.equals(operand))
                    &&Update.finiteTest(term)==null)return;
            }else if(transfer==null){
                if(!nonmissing(term,fields.iterator().next()))return;
            }else if(term.kind!=Kind.NOT)return; // enteredRows validates joint measured tests below.
        }
        // An input block has no project visits. Account for every physical
        // line between clear and the one generated column. Seven-digit
        // integers are exact even in default float storage.
        if(!clear.text.equals("clear")||!doc.row(start).strip().equals("clear")||!source.empty(1,start)
            ||!gen.cmd.equals("generate")||gen.text.length()>256||!doc.row(end).strip().equals(gen.text)
            ||!source.empty(tail+1,doc.count()+1)||end-start<4||end-start>67||!doc.row(end-1).strip().equals("end"))return;
        String[] header=Rx.split(doc.row(start+1).strip(),"\\s+");
        if(header.length<2||header.length>13||!header[0].equals("input"))return;
        int n=end-start-3;
        Map<String,double[]> columns=new HashMap<>();
        for(int i=1;i<header.length;i++)if(!Rx.matches(header[i],"[A-Za-z][A-Za-z0-9_]{0,31}")
            ||Rx.matches(header[i],"(?i)byte|int|long|float|double|str(?:[0-9]+|l)?")
            ||columns.put(header[i],new double[n])!=null)return;
        int target=Arrays.asList(header).indexOf(a.target)-1;
        String[] prior=new String[n];
        if(target<0||columns.containsKey(operand)||!columns.keySet().containsAll(fields))return;
        for(int j=0;j<n;j++){
            String[] row=Rx.split(doc.row(start+2+j).strip(),"\\s+");
            if(row.length!=columns.size())return;
            for(int i=0;i<row.length;i++){
                String token=row[i];
                if(!Rx.matches(token,"-?[0-9]{1,7}|\\.[a-z]?"))return;
                columns.get(header[i+1])[j]=token.startsWith(".")?Double.NaN:Integer.parseInt(token);
            }
            prior[j]=row[target];
        }
        Guards.Assignment made=new Guards.Note(gen.text).assign();
        if(made==null||made.some()||!made.type.equals("double")||!made.sign.equals("=")||!made.target.equals(operand)
            ||gen.text.indexOf(':')>=0||made.result()==null||made.result().shut!=made.value.length())return;
        Expression call=made.result();
        if(call.kind!=Kind.CALL||!call.text.equals("cond")||call.parts.size()!=3)return;
        Expression test=call.parts.get(0),yes=call.parts.get(1),no=call.parts.get(2);
        boolean gap=yes.kind==Kind.MISSING;
        // All numeric missing codes have the same order against a finite
        // literal. Keep a lone assignment sign out of the comparison.
        if(test.kind!=Kind.COMPARE||!Set.of("==","!=","<","<=",">",">=").contains(test.text)
            ||Update.SINGLE.matcher(made.value).find()||!Update.plain(gap?no:yes)
            ||!gap&&no.kind!=Kind.MISSING)return;
        int side=test.parts.get(0).kind==Kind.NAME?0:1;
        if(test.parts.get(side).kind!=Kind.NAME||!Update.plain(test.parts.get(1-side)))return;
        BitSet missing=Values.enteredRows(test,columns,n,0);
        if(missing==null)return;
        if(!gap)missing.flip(0,n);
        if(transfer!=null){
            double finite=(gap?no:yes).value();
            if(Math.abs(finite)>8.9e307)return;
            double[] generated=new double[n];
            for(int i=0;i<n;i++)generated[i]=missing.get(i)?Double.NaN:finite;
            columns.put(operand,generated);
        }
        BitSet selected=Values.enteredRows(a.where(),columns,n,0);
        if(selected==null)return;
        // Keep extended prior codes distinct from the plain missing result.
        for(int i=0;i<n;i++)if(prior[i].equals("."))selected.clear(i);
        missing.and(selected);
        if(transfer!=null&&!missing.isEmpty())return;
        int row=missing.nextSetBit(0);
        if(row<0&&!gaps.isEmpty())row=selected.nextSetBit(0);
        if(row<0)return;
        String previous=prior[row].startsWith(".")?"the code "+prior[row]:prior[row];
        if(transfer!=null){
            project.warn(caller.ref(last.pos+a.from+a.result().open),"OVERWRITE","Check local "+returned+" before replacing "+a.target,
                "If "+caller.file+" runs this setup successfully, "+source.ref(transfer.pos).ref()+" uses c_local to return "+
                code+" to caller local "+returned+". On row "+(row+1)+", "+operand+" is measured and the condition passes. "+
                "This calculation can replace "+previous+" in "+a.target+" with plain missing (.). If the prior value should survive, "+
                "keep the current condition and also require !missing(`"+returned+"') after the call.");
            return;
        }
        String reason=source.ref(gen.pos).ref()+(missing.get(row)?" leaves "+operand+" missing":" defines "+operand);
        if(!gaps.isEmpty())reason+=" and "+caller.file+" supplies missing "+String.join(", ",gaps);
        String guard=operand+(gaps.isEmpty()?"":","+String.join(",",gaps));
        project.warn(caller.ref(last.pos+a.from+a.result().open),"OVERWRITE","Check inputs before replacing "+a.target,
            "If "+caller.file+" runs the setup successfully, "+reason+" on row "+(row+1)+
            ". That row passes the condition. This calculation can replace "+previous+" in "+a.target+
            " with plain missing (.). If the prior value should survive, require !missing("+guard+") for the update.");
    }
    void finish(Project project,Scan scan)throws IOException{
        if(closed||!calls||!compares||scan.files!=files.size()||scan.skipped!=0||scan.errors!=0)return;
        if(locals){scan.active();entered(project);return;}
        // Neither set nor replace can extend the independent import proof.
        boolean generated=initialize||update;
        if(generated?(!initialize||!update):(!loads||!converts))return;
        Set<String> names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(Unit unit:files.values()){
            scan.active();
            if(!names.add(unit.file)||!unit.complete(null)||unit.steps.isEmpty()&&!generated)return;
            for(Step step:unit.steps)if((step.cmd.equals("do")||step.cmd.equals("run"))&&!link(unit,step))return;
        }
        // Only after every edge is known can we exclude an isolated report.
        // Require the same complete source coverage as for the driver.
        for(Unit unit:files.values())if(unit.report&&(unit.called||!unit.reportOnly()))return;
        // Each file has at most one incoming call. Unreachable files form a cycle.
        Deque<Unit> queue=new ArrayDeque<>();
        int seen=0;
        Set<String> loadedNames=new HashSet<>();
        for(Unit unit:files.values()){
            // Validate every body. Only definitions loaded by a literal
            // call can compete for a name along the closed execution path.
            if(unit.definition!=null){
                if(!generated||!unit.ended||unit.called&&!loadedNames.add(unit.definition))return;
                if(!unit.called)seen++;
                continue;
            }
            if(unit.called){
                if(unit.steps.isEmpty())return;
                continue;
            }
            // Count and summarize can be active import checks. Treat them as
            // reports alone only for an unlinked file in the update proof.
            if(generated&&!unit.caller){
                if(!unit.reportOnly()&&!new Update().read(unit,0,true))return;
                seen++;
            }else queue.add(unit);
        }
        if(generated&&queue.size()!=1)return;
        while(!queue.isEmpty()){
            seen++;
            for(Step step:queue.remove().steps)if(step.child!=null)queue.add(step.child);
        }
        if(seen!=files.size())return;
        for(Unit entry:files.values())if(!entry.called&&!entry.report&&(!generated||entry.caller)){
            scan.active();
            if(generated){
                Update proof=new Update();
                if(proof.read(entry,0,false))proof.report(project,entry);
                return;
            }
            Flow flow=new Flow();flow.read(entry,0);
            if(flow.comparison!=null)project.warn(flow.comparison,"IMPORTTYPE","A comparison may still use imported text",
                "If "+entry.file+" runs these scripts in order"+(flow.quoted?" and earlier checks on the imported fields succeed":flow.reads>0?" and earlier checks on parsed fields succeed":"")+
                ", check the data from "+flow.source.file+". "+flow.advice+
                " Confirm the type before applying numeric missing-value advice.");
        }
    }
}
