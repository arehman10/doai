package doai;

import doai.Expression.Kind;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntBiFunction;
import java.util.regex.*;

/** A problem visible at the write, even without an unguarded downstream test. */
final class StorageCreation {
    private static final Pattern NARROW=Pattern.compile("(?i)^\\w+\\s+(?:byte|int|long|float)\\s+");
    private static final Pattern RECAST=Pattern.compile("(?i)^recast\\s+(byte|int|long)\\s+([a-z_]\\w*)\\s*,\\s*force\\s*$");
    private final int pos,end;
    private final String title,detail;
    private StorageCreation(int pos,int end,String detail){this(pos,end,"Check the storage type",detail);}
    private StorageCreation(int pos,int end,String title,String detail){
        this.pos=pos;this.end=end;this.title=title;this.detail=detail;
    }
    void report(Checks c){c.warn(pos,end,"STORAGE",title,detail,"");}

    /** Only an unambiguous duplicate followed by a named numeric assignment.
     * The second verb may be an abbreviation of the first. */
    static Guards.Assignment repeatedAssignment(Checks.Parsed p){
        if(p.repeat==null||!p.repeat.certain||p.repeat.variable
            ||p.prefix!=null||p.frameAt>=0||p.braces||p.body.length()>1024)return null;
        boolean replace=p.command.equals("replace")&&fixed(p.body);
        if(!replace&&!p.command.equals("generate"))return null;
        Checks.Parsed one=new Checks.Parsed(p.body.substring(p.repeat.offset));
        if(one.repeat!=null||!one.command.equals(p.command))return null;
        Guards.Assignment a=one.note.assign();
        return a!=null&&(replace||INTEGER.contains(a.type)||a.type.isEmpty()||a.type.equals("float"))&&a.sign.equals("=")&&a.result()!=null?a:null;
    }

    static final int REPEATED_RATIO=Range.OPEN+4,ARGUMENT_RISK=Range.OPEN+5;
    static String repeated(Checks c){
        Checks.Parsed p=c.items().get(c.at()).syntax();
        Guards.Assignment a=repeatedAssignment(p);
        if(a!=null&&p.command.equals("generate")&&!p.macro&&(a.type.isEmpty()||a.type.equals("float"))){
            String change=cutoff(c,a);
            return change==null?"":change;
        }
        int loss=a==null?Range.OPEN:c.unknown("repeat storage loss");
        if(loss<=Range.OPEN)return "";
        if(loss==ARGUMENT_RISK)return StorageLoss.argument(a.target,p.command.equals("replace")).detail;
        String type=loss==REPEATED_RATIO?"byte":integerType(loss);
        String action=p.command.equals("replace")?"Allow promotion or widen "+a.target+" to double":"Generate "+a.target+" as double";
        return action+" and recompute from the original inputs before guarding missing values. "
            +bounds(type)+" Fractions truncate toward zero. Out-of-range integers become missing. A later recast cannot recover them.";
    }

    private static long top(String type){return type.equals("byte")?100:type.equals("int")?32740:2147483620L;}
    static String bounds(String type){return "The "+type+" type holds integers from "+(-top(type)-27)+" to "+top(type)+".";}
    private static boolean outside(double x,String type){return x>top(type)||x< -top(type)-27;}
    private static double number(Expression e){
        if(e==null||e.kind!=Kind.NUMBER)return Double.NaN;
        try{return Double.parseDouble(e.text);}catch(NumberFormatException ex){return Double.NaN;}
    }

    // Expression.value() also gives placeholders to calendar literals. Require
    // actual numeric leaves, and a valid bounded result at every operation.
    // Only Values.say may resolve a quoted numeric real() before this check.
    private static boolean arithmetic(Expression e,int depth,boolean written){
        if(e==null||depth>6||e.to-e.from>256)return false;
        switch(e.kind){
            case NUMBER:return Math.abs(number(e))<=0x1p53;
            case CALL:return written&&e.text.equals("real")&&e.parts.size()==1&&e.parts.get(0).kind==Kind.TEXT;
            case NEGATE:case SUM:case PRODUCT:case QUOTIENT:case POWER:
                for(Expression part:e.parts)if(!arithmetic(part,depth+1,written))return false;
                return written||Math.abs(e.value())<=0x1p53;
            default:return false;
        }
    }
    static boolean numeric(Expression e){return arithmetic(e,0,false);}

    /** Exact aligned values keep a wide type's potential range from
     * masquerading as an observed loss. Only simple arithmetic qualifies. */
    private static boolean cellArithmetic(Expression e,int depth){
        if(e==null||depth>6||e.to-e.from>256)return false;
        switch(e.kind){
            case NAME:return true;
            case NUMBER:return Math.abs(number(e))<=0x1p53;
            case CALL:return e.text.equals("abs")&&e.parts.size()==1&&cellArithmetic(e.parts.get(0),depth+1);
            case POWER:return e.parts.get(1).kind==Kind.NUMBER&&e.parts.get(1).value()==2&&cellArithmetic(e.parts.get(0),depth+1);
            case NEGATE:case SUM:case PRODUCT:case QUOTIENT:
                for(Expression part:e.parts)if(!cellArithmetic(part,depth+1))return false;
                return true;
            default:return false;
        }
    }
    /** Warn only when the following literal cutoff actually changes sides.
     * A float setting can come from outside the visible do-file. */
    private static String cutoff(Checks c,Guards.Assignment a){
        if(a==null||a.some()||!a.sign.equals("=")||!a.type.isEmpty()&&!a.type.equals("float")
            ||c.at()+1>=c.items().size())return null;
        Expression e=a.result();
        if(!numeric(e))return null;
        double x=e.value(),packed=(float)x;
        if(x==packed||!Double.isFinite(packed))return null;
        Checks.Item item=c.items().get(c.at()+1);
        if(item.foreign||item.inProgram||item.key.length()>512)return null;
        Checks.Parsed next=item.syntax();
        if(!next.command.equals("count")||next.macro||next.repeat!=null||next.braces
            ||!next.head.isEmpty()||next.frameAt>=0||next.note.tests().size()!=1)return null;
        Expression where=next.note.tests().get(0),test=null;
        if(!next.body.substring(where.shut).isBlank())return null;
        for(Expression part:where.kind==Kind.AND?where.parts:List.of(where)){
            if(a.target.equals(GuardAdvice.measuredName(part)))continue;
            if(test!=null||part.kind!=Kind.COMPARE)return null;
            test=part;
        }
        if(test==null)return null;
        int side=test.parts.get(0).kind==Kind.NAME?0:1;
        Expression field=test.parts.get(side),limit=test.parts.get(1-side);
        if(field.kind!=Kind.NAME||!field.text.equals(a.target)||!Double.isFinite(number(limit)))return null;
        double full=Table.exact(test,0,java.util.Map.of(a.target,new double[]{x}));
        double stored=Table.exact(test,0,java.util.Map.of(a.target,new double[]{packed}));
        if(!Double.isFinite(full+stored)||full==stored)return null;
        if(a.type.isEmpty()&&c.unknown("default float")!=Range.NEVER)return null;
        String cause=a.type.isEmpty()?"If the default storage type is float, ":"With float storage, ";
        return cause+"rounding "+a.target+" can change which rows the next count includes at the cutoff "+limit.text+". "
            +"To test the original calculation, generate "+a.target+" as double and recompute from the inputs.";
    }

    static int numericLocalCount(Checks.Parsed p){
        if(p.body.length()>1024||p.body.indexOf('$')>=0)return 0;
        int locals=0;
        for(int j=0;j<p.body.length();j++)if(p.body.charAt(j)=='`'&&++locals>4)return 0;
        return locals;
    }
    // Match written locals against the actual expanded calculation.
    // A text local can also supply a leading or trailing constant term.
    static boolean localNumber(Checks.Parsed p,Expression e,Expression where,Guards.Assignment preview){
        int locals=numericLocalCount(p);
        if(locals==0)return false;
        Guards.Assignment a=preview!=null?preview:p.repeat!=null?repeatedAssignment(p):p.note.assign();
        return a!=null&&a.sign.equals("=")&&locals==literalOperands(a.result(),e,0)+literalOperands(a.where(),where,0);
    }
    private static int literalOperands(Expression raw,Expression value,int depth){
        if(raw==null||value==null||depth>6||raw.to-raw.from>256)return 0;
        if(raw.kind==Kind.UNKNOWN)return (StorageLoss.localTarget(raw.text)||LOCAL_INDEX.matcher(raw.text).matches())&&numeric(value)?1:0;
        // The parser folds a leading minus into a number after expansion.
        if(raw.kind==Kind.NEGATE&&value.kind==Kind.NUMBER)return literalOperands(raw.parts.get(0),value,depth+1);
        if(raw.kind!=value.kind&&(raw.kind==Kind.PRODUCT||raw.kind==Kind.QUOTIENT)
            &&value.kind==Kind.SUM&&value.to-value.from<=256){
            // Both sides can be numeric after a local expands. The
            // original product or quotient may be on either side.
            for(int side=0;side<=1;side++)if(numeric(value.parts.get(side))){
                int matches=literalOperands(raw,value.parts.get(1-side),depth+1);
                if(matches>0)return matches;
            }
        }
        if(raw.kind!=value.kind||raw.parts.size()!=value.parts.size())return 0;
        switch(raw.kind){
            case SUM:case PRODUCT:case QUOTIENT:case NEGATE:case POWER:
            case COMPARE:case AND:case OR:case NOT:case CALL:
                if(raw.kind==Kind.CALL&&(!raw.text.equals(value.text)||
                    !(raw.text.equals("missing")||raw.text.equals("mi")||raw.text.equals("inrange")||raw.text.equals("inlist"))))return 0;
                int n=0;
                for(int i=0;i<raw.parts.size();i++)n+=literalOperands(raw.parts.get(i),value.parts.get(i),depth+1);
                return n;
            default:return 0;
        }
    }
    private static final Pattern LOCAL_INDEX=Pattern.compile("[A-Za-z_]\\w*\\s*\\[\\s*`[A-Za-z_]\\w*'\\s*\\]");
    /** A zero denominator makes its own row undefined. It cannot push
     * a different, finite quotient out of byte range. Require complete
     * observations for both operands before clearing the range caution. */
    static boolean fitsWithZeros(Expression e,Table.View v){
        if(e==null||e.kind!=Kind.QUOTIENT||e.parts.get(1).kind!=Kind.NAME||!cellArithmetic(e,0))return false;
        Range n=v.table().n;
        if(!n.point()||n.lo<1||n.lo>10000)return false;
        Expression divisor=e.parts.get(1);
        if(n.lo>256&&(!Table.keys(v.row).isEmpty()||v.table().cells(divisor.text)==null
            ||v.value(divisor.text).nonzero()))return false;
        double[] base=v.cells(divisor);
        if(base==null||base.length!=n.lo)return false;
        boolean zero=false;
        for(double x:base)if(x==0)zero=true;
        if(!zero)return false;
        double[] top=v.cells(e.parts.get(0));
        if(top==null||top.length!=base.length)return false;
        for(int j=0;j<base.length;j++){
            if(!Double.isFinite(top[j])||!Double.isFinite(base[j]))return false;
            if(base[j]==0)continue;
            double result=top[j]/base[j];
            if(!(result> -128&&result<101))return false;
        }
        return true;
    }
    static boolean measuredFormula(Expression e){
        if(!cellArithmetic(e,0))return false;
        Set<String> names=new java.util.HashSet<>();
        e.names(names);
        return !names.isEmpty();
    }
    // The two endpoints suggest where an affine comparison changes sign.
    // These are only candidate rows, never proof of membership. Evaluate
    // both the complete qualifier and the assignment on each actual row.
    private static int candidates(Expression test,java.util.Map<String,double[]> cells,double[] rows,int size,int depth){
        if(test==null||depth>6||size==rows.length)return size;
        if(test.kind==Kind.AND||test.kind==Kind.OR||test.kind==Kind.NOT){
            for(Expression part:test.parts)size=candidates(part,cells,rows,size,depth+1);
            return size;
        }
        if(test.kind!=Kind.COMPARE&&!(test.kind==Kind.CALL&&(test.text.equals("inrange")||test.text.equals("inlist"))))return size;
        if(test.parts.size()<2)return size;
        Expression left=test.parts.get(0);
        if(!cellArithmetic(left,0))return size;
        double first=Table.exact(left,0,cells),last=Table.exact(left,1,cells);
        for(int k=1;k<test.parts.size()&&size<rows.length;k++){
            Expression right=test.parts.get(k);
            if(!cellArithmetic(right,0))continue;
            double a=first-Table.exact(right,0,cells),b=last-Table.exact(right,1,cells);
            if(!Double.isFinite(a-b)||a==b)continue;
            double near=Math.rint(1+(rows[1]-1)*(a/(a-b)));
            for(int delta= -1;delta<=1&&size<rows.length;delta++){
                double row=near+delta;
                if(!Double.isFinite(row)||row<=1||row>=rows[1])continue;
                int j=2;
                while(j<size&&rows[j]!=row)j++;
                if(j==size)rows[size++]=row;
            }
        }
        return size;
    }
    private static boolean selected(Expression where,int row,java.util.Map<String,double[]> cells){
        if(where.kind==Kind.AND||where.kind==Kind.OR){
            boolean any=where.kind==Kind.OR;
            for(Expression part:where.parts)if(selected(part,row,cells)==any)return any;
            return !any;
        }
        if(where.kind==Kind.COMPARE){
            Expression a=where.parts.get(0),b=where.parts.get(1);
            Expression name=a.kind==Kind.MISSING?b:b.kind==Kind.MISSING?a:null;
            if(name!=null&&name.kind==Kind.NAME){
                double[] values=cells.get(name.text);
                return values!=null&&Double.isFinite(values[row])&&Boolean.TRUE.equals(where.at(name.text,(char)0,values[row]));
            }
        }
        double test=Table.exact(where,row,cells);
        return Double.isFinite(test)&&test!=0;
    }
    private static boolean sampleLoss(String type,Expression e,Expression where,Table.View view,double count,int zero){
        if(!Table.keys(view.row).isEmpty()||where!=null&&!where.smallGuard()||count>0x1p53||count!=Math.rint(count))return false;
        Set<String> fields=new java.util.HashSet<>();
        e.names(fields);
        if(where!=null)where.names(fields);
        if(fields.size()>16)return false;
        double[] rows=new double[(where==null?2:26)+(zero>0?2:0)];
        rows[0]=1;rows[1]=count;
        java.util.Map<String,double[]> cells=new java.util.HashMap<>();
        for(String name:fields){
            if(name.equals("_n")){cells.put(name,rows);continue;}
            double[] values=new double[rows.length];
            cells.put(name,values);
            if(name.equals("_N")){java.util.Arrays.fill(values,count);continue;}
            double[] data=view.table().cells(name);
            if(data!=null){
                if(data.length!=count)return false;
                values[0]=data[0];
                values[1]=data[data.length-1];
            }else{
                Range r=view.value(name);
                if(!r.point()||r.text()||r.miss!=Range.NEVER)return false;
                java.util.Arrays.fill(values,r.lo);
            }
        }
        int size=2;
        // A missing quotient at a stored zero can hide a finite spill
        // in a neighboring row. The actual assignment and full qualifier
        // below decide whether either row reaches narrow storage.
        if(zero>0){
            if(zero>2)rows[size++]=zero-1;
            if(zero<count-1)rows[size++]=zero+1;
        }
        size=candidates(where,cells,rows,size,0);
        if(size>2)for(String name:fields){
            if(name.equals("_n")||name.equals("_N"))continue;
            double[] data=view.table().cells(name);
            if(data==null)continue;
            if(data.length!=count)return false;
            double[] values=cells.get(name);
            for(int j=2;j<size;j++)values[j]=data[(int)rows[j]-1];
        }
        for(int row=0;row<size;row++){
            if(where!=null&&!selected(where,row,cells))continue;
            if(spills(type,Table.exact(e,row,cells)))return true;
        }
        return false;
    }
    private static boolean quotient(Expression e){
        if(e.kind==Kind.QUOTIENT)return true;
        for(Expression part:e.parts)if(quotient(part))return true;
        return false;
    }
    private static boolean spills(String type,double x){
        return Math.abs(x)<=0x1p53&&(x<= -top(type)-28||x>=top(type)+1);
    }
    // Use the same edited values everywhere the column appears,
    // including the numerator and any qualifying condition. Other
    // operands must be available in the same ungrouped row order.
    private static boolean editedLoss(String type,Expression e,Expression where,Table.View v,double[] edited){
        if(e.kind!=Kind.QUOTIENT||e.parts.get(1).kind!=Kind.NAME||edited.length>10000
            ||!Table.keys(v.row).isEmpty()||!v.table().current(v.row)
            ||where!=null&&!where.smallGuard())return false;
        Set<String> names=new java.util.HashSet<>();
        e.names(names);
        if(where!=null)where.names(names);
        if(names.size()>16)return false;
        String field=e.parts.get(1).text;
        java.util.Map<String,double[]> data=new java.util.HashMap<>();
        for(String name:names){
            double[] rows=name.equals(field)?edited:v.cells(Expression.all(name));
            if(rows==null||rows.length!=edited.length)return false;
            data.put(name,rows);
        }
        for(int j=0;j<edited.length;j++)
            if(spills(type,Table.exact(e,j,data))&&(where==null||selected(where,j,data)))return true;
        return false;
    }
    static int measuredLoss(String type,Expression e,Expression where,Table.View view,Checks.Item item,int zero,double[] edited){
        if(!INTEGER.contains(type)||!measuredFormula(e))return 0;
        Checks.Parsed p=item.syntax();
        if(p.frameAt>=0||p.braces||Checks.captured(p.head)||p.macro&&!localNumber(p,e,where,null))return 0;
        Range count=view.table().n;
        if(!count.point()||count.lo<1)return 0;
        int lost=Range.OPEN+(type.equals("byte")?1:type.equals("int")?2:3);
        if(edited!=null&&edited.length==count.lo&&editedLoss(type,e,where,view,edited))return lost;
        if(count.lo>256){
            if(sampleLoss(type,e,where,view,count.lo,zero))return lost;
            // A quotient can peak strictly between the sampled rows, even
            // when every denominator is positive. Use complete current
            // data only under the existing cell and analysis budgets.
            if(count.lo>10000||!quotient(e)||!Table.keys(view.row).isEmpty()||!view.table().current(view.row)
                ||where!=null&&!where.smallGuard())return 0;
            Range r=view.of(e);
            if(r.lo> -top(type)-28&&r.hi<top(type)+1)return 0;
        }
        // A zero in one observation makes cells(quotient) unavailable.
        // For a direct quotient, keep both aligned operands so the
        // unrelated finite observations still receive a range check.
        double[] base=null;
        if(e.kind==Kind.QUOTIENT&&Table.keys(view.row).isEmpty()&&view.table().current(view.row)){
            Expression divisor=e.parts.get(1);
            if(divisor.kind!=Kind.NUMBER)base=view.cells(divisor);
            if(base!=null&&base.length!=count.lo)return 0;
        }
        double[] values=view.cells(base==null?e:e.parts.get(0));
        if(values==null||values.length!=count.lo)
            return count.lo<=256&&zero>0&&sampleLoss(type,e,where,view,count.lo,zero)?lost:0;
        double[] selected=null;
        if(where!=null&&count.lo<=256&&!Boolean.TRUE.equals(view.every(where))){
            selected=view.cells(where);
            if(selected==null)return 0;
        }
        for(int j=0;j<values.length;j++){
            if(base!=null&&base[j]==0)continue;
            if(!spills(type,base==null?values[j]:values[j]/base[j]))continue;
            if(where!=null&&count.lo>256&&selected==null){
                selected=view.cells(where);
                if(selected==null||selected.length!=values.length)return 0;
            }
            if(selected==null||selected[j]!=0)return lost;
        }
        return 0;
    }

    static boolean literalLoss(Expression e,String type){
        if(type.isEmpty())return false;
        double x=number(e);
        return Double.isFinite(x)&&x==Math.rint(x)&&Math.abs(x)<=0x1p53&&outside(x,type);
    }

    /** Only the value analysis can see both a successfully converted
     * real("number") and the destination type before storing it. */
    static int integerLoss(String type,Expression e,Expression where,Checks.Item item){
        return integerLoss(type,e,where,item,null);
    }
    static int integerLoss(String type,Expression e,Expression where,Checks.Item item,Guards.Assignment preview){
        if(!INTEGER.contains(type)||!numeric(e))return 0;
        double x=e.value();
        // Integer storage drops the fractional part toward zero first.
        if(!Double.isFinite(x)||Math.abs(x)>0x1p53||x> -top(type)-28&&x<top(type)+1)return 0;
        Checks.Parsed p=item.syntax();
        if(p.frameAt>=0||preview==null&&Checks.captured(p.head)||p.macro&&!localNumber(p,e,where,preview))return 0;
        Guards.Assignment a=preview!=null?preview:p.note.assign();
        if(a==null||!a.sign.equals("=")||a.result()==null)return 0;
        Expression raw=a.result();
        if(!p.macro&&!arithmetic(raw,0,true))return 0;
        // Whole byte and int literals have dedicated advice naming the value.
        if(!p.macro&&preview==null&&raw.kind==Kind.NUMBER&&!type.equals("long")&&x==Math.rint(x)
            &&(!p.command.equals("generate")||!a.some()&&p.head.isEmpty()))return 0;
        return Range.OPEN+(type.equals("byte")?1:type.equals("int")?2:3);
    }
    static String integerType(int status){
        switch(status-Range.OPEN){
            case 1:return "byte";
            case 2:return "int";
            case 3:return "long";
            default:return "";
        }
    }
    private static boolean integer(Checks c,Checks.Item item,Checks.Parsed p,Guards.Assignment a){
        Expression raw=a.result();
        if(!p.macro&&!arithmetic(raw,0,true)&&!measuredFormula(raw))return false;
        String type=integerType(c.unknown("integer loss"));
        if(type.isEmpty())return false;
        int pos=item.pos+p.skip+a.start;
        StorageLoss loss=StorageLoss.integer(type,a,p.command.equals("replace"),
            c.unknown("possible integer loss")>Range.OPEN);
        c.storageCandidates.put(c.at(),new StorageCreation(pos,pos+a.target.length(),loss.title,loss.detail));
        return true;
    }

    private static final int FLOAT_ROUNDS=Range.OPEN+1,FLOAT_COLLIDES=Range.OPEN+2;
    private static boolean wideInteger(double x){
        return Math.abs(x)>=0x1p24&&Math.abs(x)<=0x1p53&&x==Math.rint(x);
    }
    /** Values has computed the current rows, before rounded() overwrites them.
     * Require complete columns in this order. Retain only the kind of loss. */
    static int floatWrite(List<Checks.Item> items,int at,Table d,double[] rows,ToIntBiFunction<Integer,String> evidence){
        if(rows.length==0||rows.length>10000)return Range.OPEN;
        boolean changed=false;
        for(double x:rows)if(wideInteger(x)&&x!=(float)x){changed=true;break;}
        if(!changed)return Range.OPEN;
        Guards.Assignment a=items.get(at).syntax().note.assign();
        if(a==null||a.some()||!a.sign.equals("=")||!a.type.equals("float")
            ||!cellArithmetic(a.result(),0)||a.names().size()>16)return Range.OPEN;
        for(String field:a.names()){
            if(field.equals("_n")||field.equals("_N"))continue;
            double[] data=d.cells(field);
            if(data==null)return Range.OPEN;
            String kind=destination(items,at,field,false,evidence,true);
            if(kind.equals("double"))continue;
            if(!kind.equals("long"))return Range.OPEN;
            for(double x:data)if(outside(x,kind))return Range.OPEN;
        }
        // Include the exact boundary too. An adjacent integer may round
        // onto it. Repetition of the same original value is not a collision.
        HashMap<Float,Double> first=new HashMap<>();
        for(double x:rows)if(wideInteger(x)){
            Double prior=first.putIfAbsent((float)x,x);
            if(prior!=null&&prior!=x)return FLOAT_COLLIDES;
        }
        return FLOAT_ROUNDS;
    }
    private static String floatAdvice(Checks c,Checks.Item item,Guards.Assignment a){
        if(item.inProgram||item.key.length()>512||c.hasSkippedCommand()||!cellArithmetic(a.result(),0))return null;
        if(numeric(a.result())){
            double x=a.result().value();
            if(!wideInteger(x)||x==(float)x)return null;
        }
        int loss=c.unknown("float integer loss");
        if(loss!=FLOAT_ROUNDS&&loss!=FLOAT_COLLIDES)return null;
        String source=a.result().kind==Kind.NAME?a.result().text:"the original calculation";
        String problem=loss==FLOAT_COLLIDES
            ?"Two distinct integers from "+source+" become the same float in "+a.target+"."
            :"Storing "+a.target+" as float rounds an integer from "+source+".";
        return problem+" A float represents every integer from -16777216 through 16777216 exactly. Beyond that range it skips some integers."
            +" Generate "+a.target+" as double from "+source+". A later recast cannot recover the lost digits."
            +" Before merging on this field, compare values row by row and check that distinct keys stay distinct.";
    }

    static void inspect(Checks c,Checks.Item item,Checks.Parsed p,Document doc){
        if(p.frameAt>=0||Checks.captured(p.head)&&!p.command.equals("generate"))return;
        if(p.macro){
            // Only use expansions that reached the storage analysis.
            if(!p.command.equals("generate")&&!p.command.equals("replace"))return;
            Guards.Assignment a=p.note.written();
            if(a!=null&&c.unknown("argument risk")==Range.NEVER){
                int pos=item.pos+p.skip+a.start;
                StorageLoss risk=StorageLoss.argument(a.target,p.command.equals("replace"));
                c.warn(pos,pos+a.target.length(),"STORAGE",risk.title,risk.detail,"");
                return;
            }
            if(a!=null&&integer(c,item,p,a))return;
            if(StorageLoss.fixedTarget(c,c.at(),p,a)&&c.unknown("ratio fits")>Range.OPEN)ratio(c,item,p,a);
            return;
        }
        if(p.command.equals("recast")){recast(c,item,p);return;}
        if(p.command.equals("replace")){replace(c,item,p);return;}
        if(p.body.indexOf('/')>=0&&p.body.contains("cond(")&&!Checks.captured(p.head))branches(c,item,p);
        if(!p.command.equals("generate"))return;
        boolean narrow=NARROW.matcher(p.body).find();
        if(!narrow&&(c.at()+1>=c.items().size()||c.items().get(c.at()+1).foreign
            ||!c.items().get(c.at()+1).syntax().command.equals("count")))return;
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("="))return;
        String changed=p.head.isEmpty()?cutoff(c,a):null;
        if(changed!=null){
            int pos=item.pos+p.skip+a.start;
            c.warn(pos,pos+a.target.length(),"STORAGE","Check the cutoff before rounding "+a.target,changed,"");
            return;
        }
        if(!narrow||!Set.of("byte","int","long","float").contains(a.type))return;
        if(!a.type.equals("float")&&integer(c,item,p,a))return;
        if(a.type.equals("byte")&&StorageLoss.candidate(c,a)){
            ratio(c,item,p,a);
            return;
        }
        if(a.some()||!p.head.isEmpty())return;
        double x=number(a.result());
        String detail;
        if(a.type.equals("float")){
            detail=Double.isFinite(x)?precision(c,a.target,x,doc):null;
            if(detail==null)detail=floatAdvice(c,item,a);
            if(detail==null)return;
        }else{
            if(!Double.isFinite(x)||x!=Math.rint(x)||Math.abs(x)>0x1p53||!outside(x,a.type))return;
            detail=bounds(a.type)+" Assigning "+a.result().text+" to "+a.target+" stores a missing value. Generate "+a.target+" as double to keep the number.";
        }
        int pos=item.pos+p.skip+a.start;
        c.storageCandidates.put(c.at(),new StorageCreation(pos,pos+a.target.length(),detail));
    }

    private static void ratio(Checks c,Checks.Item item,Checks.Parsed p,Guards.Assignment a){
        if(recomputed(c,a))return;
        int pos=item.pos+p.skip+a.start;
        StorageLoss risk=StorageLoss.byteRatio(a.target,a.target,Checks.captured(p.head));
        c.storageCandidates.put(c.at(),new StorageCreation(pos,pos+a.target.length(),risk.title,risk.detail));
    }

    private static boolean sameTarget(Checks c,String first,String next){
        return next.equals(first)||StorageLoss.localTarget(first)&&c.unknown("ratio target "+next)>Range.OPEN;
    }
    /** An immediate full rerun uses the intact operands. A late recast alone,
     * a conditional rewrite or a reference to the stored ratio cannot do this. */
    private static boolean recomputed(Checks c,Guards.Assignment first){
        // A literal local can hide a reference to the value just narrowed.
        // Check the expanded operands before accepting an identical rerun.
        if(c.unknown("ratio self")>Range.OPEN)return false;
        for(int i=c.at()+1;i<c.items().size()&&i<=c.at()+2;i++){
            Checks.Item item=c.items().get(i);
            if(item.foreign)return false;
            Checks.Parsed p=item.syntax();
            if(p.frameAt>=0||p.braces||!p.head.isEmpty())return false;
            if(i==c.at()+1&&p.command.equals("recast")){
                if(StorageLoss.localTarget(first.target)&&p.body.length()<=256){
                    String[] fields=Rx.split(p.body.strip(),"\\s+");
                    if(fields.length==3&&fields[1].equalsIgnoreCase("double")&&fields[2].equals(first.target))continue;
                }
                Matcher m=TYPE.matcher(p.body);
                if(!m.matches()||!m.group(1).equalsIgnoreCase("double")||!sameTarget(c,first.target,m.group(2)))return false;
                continue;
            }
            if(!p.command.equals("replace")||fixed(p.body))return false;
            Guards.Assignment a=p.note.written();
            return a!=null&&sameTarget(c,first.target,a.target)&&a.sign.equals("=")&&!a.some()&&a.result()!=null
                &&first.result()!=null&&!a.result().mentions(a.target)&&StorageLoss.sameRerun(a.result(),first.result());
        }
        return false;
    }

    private static final Pattern FIXED=Pattern.compile("(?i)\\s*nopromote\\s*");
    private static final Pattern TYPE=Pattern.compile("(?i)^recast\\s+(byte|int|long|float|double)\\s+([a-z_]\\w*)\\s*(?:,\\s*force\\s*)?$");
    private static final Pattern RENAME=Pattern.compile("(?i)^\\w+\\s+([a-z_]\\w*)\\s+([a-z_]\\w*)\\s*$");
    private static final Pattern INPUT=Pattern.compile("(?i)^inp(?:u(?:t)?)?\\s+([\\w\\s]+)$");
    private static final Pattern FIELD=Pattern.compile("(?i)(?:(byte|int|long|float|double|str\\d+|strL)\\s+)?([a-z_]\\w*)");
    private static final Set<String> INTEGER=Set.of("byte","int","long");
    private static final Pattern BYTE_CAST=Pattern.compile("(?i)^recast\\s+(byte)\\s+([^,]+),\\s*force\\s*$");
    static String forcedByte(Checks c,int at,String body,String preferred){
        if(body.length()>1024)return null;
        Matcher m=BYTE_CAST.matcher(body);
        if(!m.matches())return null;
        if(!preferred.isEmpty()&&c.evidenceAt(at,"recast ratio "+preferred)>Range.OPEN)return preferred;
        String first=null;
        for(String field:m.group(2).strip().split("\\s+")){
            if(c.evidenceAt(at,"recast ratio "+field)<=Range.OPEN)continue;
            if(first==null)first=field;
        }
        // Values expands wildcards only against a closed set of columns.
        // A downstream alias need not match the original spelling.
        if(first==null&&c.evidenceAt(at,"ratio fits")>Range.OPEN)first=m.group(2).strip();
        return first;
    }
    static String recastField(String body){
        Matcher m=TYPE.matcher(body);
        return m.matches()?m.group(2):null;
    }
    private static final Set<String> PASS=Set.of("label","format","order","sort","gsort","summarize","list",
        "count","describe","codebook","display","assert","tabulate","notes","version","save");
    // The parsed command uses ~ for a quoted value. Only Values resolves it.
    private static final Pattern LOCAL_VALUE=Pattern.compile("(?i)^\\w+\\s+[a-z_]\\w*(?:\\s*=\\s*|\\s+)[a-z_0-9.+()*/~\\s-]+$");
    private static final Pattern LOCAL_ALIAS=Pattern.compile("(?i)^\\w+\\s+[a-z_]\\w*\\s+`[a-z_]\\w*'\\s*$");

    static boolean unchangedRows(Checks.Parsed p){
        return PASS.contains(p.command)&&!p.command.equals("sort")&&!p.command.equals("gsort")
            &&!p.macro&&!p.braces&&!p.flow&&p.prefix==null&&p.repeat==null&&p.frameAt<0
            &&p.head.isEmpty()&&Checks.topComma(p.body)<0;
    }
    static boolean fixed(String body){
        int end=body.length();
        while(end>0&&Character.isWhitespace(body.charAt(end-1)))end--;
        if(end<10||!body.regionMatches(true,end-9,"nopromote",0,9))return false;
        int comma=Checks.topComma(body);
        return comma>=0&&FIXED.matcher(body).region(comma+1,body.length()).matches();
    }
    private static String inputType(String header,String target){
        Matcher m=INPUT.matcher(header);
        if(!m.matches())return "";
        Matcher f=FIELD.matcher(m.group(1));
        while(f.find())if(target.equals(f.group(2))&&f.group(1)!=null)
            return f.group(1).toLowerCase(java.util.Locale.ROOT);
        return "";
    }
    /** Ordinary integer replacements can promote the destination. A conditional
     * write can also touch no rows, leaving the original storage in effect. */
    // For ordinary replacement, only the minimum required width matters.
    // Fractional values require floating-point storage even within the bounds.
    static int promotionWidth(Expression e){
        if(!numeric(e))return Range.OPEN;
        double x=e.value();
        return Range.OPEN+(x!=Math.rint(x)?4:!outside(x,"byte")?1:!outside(x,"int")?2:!outside(x,"long")?3:4);
    }
    static String destination(List<Checks.Item> items,int at,String name,boolean possible,
        ToIntBiFunction<Integer,String> evidence){
        return destination(items,at,name,possible,evidence,false);
    }
    /** Only an explicit float/double declaration can extend this proof
     * beyond integer destinations. An unknown type remains unknown. */
    static String destination(List<Checks.Item> items,int at,String name,boolean possible,
        ToIntBiFunction<Integer,String> evidence,boolean includeReal){
        int required=Range.OPEN,possibleWidth=Range.OPEN;
        int budget=16384;
        for(int i=at-1;i>=0&&i>=at-96;i--){
            Checks.Item item=items.get(i);
            if((budget-=item.key.length())<0)return "";
            String type;
            if(item.foreign)type=inputType(item.key,name);
            else{
                Checks.Parsed p=item.syntax();
                if(p.frameAt>=0||p.braces||Checks.captured(p.head))return "";
                // A literal local assignment cannot change a column's type.
                if(p.command.equals("local")&&p.body.length()<=256
                    &&(p.macro?LOCAL_ALIAS:LOCAL_VALUE).matcher(p.body).matches())continue;
                boolean localByte=p.macro&&p.command.equals("generate")
                    &&evidence.applyAsInt(i,"ratio target "+name)>Range.OPEN;
                if(p.macro&&!localByte)return "";
                if(PASS.contains(p.command)||includeReal&&p.command.equals("isid"))continue;
                if(p.command.equals("rename")){
                    Matcher m=RENAME.matcher(p.body);
                    if(!m.matches()||name.equals(m.group(1)))return "";
                    if(name.equals(m.group(2)))name=m.group(1);
                    continue;
                }
                if(p.command.equals("recast")){
                    Matcher m=TYPE.matcher(p.body);
                    if(!m.matches())return "";
                    String field=m.group(2);
                    if(!field.equals(name)){
                        if(!name.startsWith(field)||evidence.applyAsInt(i,"recast field "+field)==Range.NEVER)continue;
                        if(evidence.applyAsInt(i,"recast field "+name)!=Range.NEVER)return "";
                    }
                    type=m.group(1).toLowerCase(java.util.Locale.ROOT);
                }else{
                    if(!p.command.equals("generate")&&!p.command.equals("replace")&&!p.command.equals("clonevar"))return "";
                    Guards.Assignment a=localByte?p.note.written():p.note.assign();
                    if(a==null||!a.sign.equals("="))return "";
                    if(!localByte&&!a.target.equals(name)){
                        if(p.command.equals("replace")&&name.startsWith(a.target))return "";
                        continue;
                    }
                    if(p.command.equals("clonevar")){
                        if(a.result()==null||a.result().kind!=Kind.NAME)return "";
                        name=a.result().text;
                        continue;
                    }
                    if(p.command.equals("replace")){
                        if(fixed(p.body)||a.result()!=null&&a.result().kind==Kind.MISSING)continue;
                        // Only a write that selects at least one observation
                        // can widen the earlier integer column.
                        int selected=a.where()==null?Range.VOID:evidence.applyAsInt(i,"promotion rows");
                        if(selected==Range.NEVER)continue;
                        int width=promotionWidth(a.result());
                        if(width<=Range.OPEN&&arithmetic(a.result(),0,true))
                            width=evidence.applyAsInt(i,"promotion width");
                        if(width<=Range.OPEN)return "";
                        if(selected==Range.OPEN)possibleWidth=Math.max(possibleWidth,width);
                        else required=Math.max(required,width);
                        continue;
                    }
                    type=a.type;
                }
            }
            if(includeReal&&("float".equals(type)||"double".equals(type)))return type;
            if(!INTEGER.contains(type))return "";
            int width=Math.max(required,Range.OPEN+(type.equals("byte")?1:type.equals("int")?2:3));
            return !possible&&possibleWidth>width?"":integerType(width);
        }
        return "";
    }

    private static void replace(Checks c,Checks.Item item,Checks.Parsed p){
        boolean division=p.body.indexOf('/')>=0;
        if(!division&&p.body.indexOf(',')<0)return;
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("="))return;
        if(division){
            if(p.body.contains("cond("))branches(c,item,p);
            if(a.where()!=null&&SelectionChecks.needsMissing(a.where(),a.target))fallback(c,item,p,a,a.result());
        }
        if(!fixed(p.body))return;
        if(integer(c,item,p,a))return;
        double x=number(a.result());
        boolean scaled=(division||p.body.indexOf('*')>=0)&&StorageLoss.candidate(c,a);
        if(!scaled&&(!Double.isFinite(x)||x!=Math.rint(x)||Math.abs(x)>0x1p53))return;
        String type=destination(c.items(),c.at(),a.target,false,c::evidenceAt);
        boolean uncertain=type.isEmpty();
        if(uncertain&&!scaled)type=destination(c.items(),c.at(),a.target,true,c::evidenceAt);
        if(type.isEmpty())return;
        if(scaled){
            if(type.equals("byte"))ratio(c,item,p,a);
            return;
        }
        if(!outside(x,type))return;
        int pos=item.pos+p.skip+a.start;
        StorageLoss loss=StorageLoss.forced(type,a,uncertain);
        c.warn(pos,pos+a.target.length(),"STORAGE",loss.title,loss.detail,"");
    }

    private static void fallback(Checks c,Checks.Item item,Checks.Parsed p,Guards.Assignment a,Expression formula){
        StorageLoss.Ratio next=StorageLoss.Ratio.read(formula);
        if(next==null||next.factor!=1&&next.factor!=100)return;
        int budget=16384;
        for(int i=c.at()-1;i>=0&&i>=c.at()-24;i--){
            Checks.Item before=c.items().get(i);
            if(before.foreign||(budget-=before.key.length())<0)return;
            Checks.Parsed q=before.syntax();
            if(q.macro||q.frameAt>=0||q.braces||Checks.captured(q.head))return;
            if(PASS.contains(q.command))continue;
            if(!q.command.equals("generate")&&!q.command.equals("replace"))return;
            Guards.Assignment previous=q.note.assign();
            if(previous==null||!previous.sign.equals("="))return;
            if(previous.target.equals(next.base)||q.command.equals("replace")
                &&(next.base.startsWith(previous.target)||!previous.target.equals(a.target)&&a.target.startsWith(previous.target)))return;
            if(!previous.target.equals(a.target))continue;
            if(next.comparable(StorageLoss.Ratio.read(previous.result())))scale(c,item,p,a);
            return;
        }
    }
    private static void branches(Checks c,Checks.Item item,Checks.Parsed p){
        Guards.Assignment a=p.note.assign();
        if(a==null||!a.sign.equals("="))return;
        Expression e=a.result();
        if(e==null||e.kind!=Kind.CALL||!e.text.equals("cond")||e.parts.size()!=3)return;
        StorageLoss.Ratio first=StorageLoss.Ratio.read(e.parts.get(1));
        if(first!=null&&first.comparable(StorageLoss.Ratio.read(e.parts.get(2))))scale(c,item,p,a);
        else if(p.command.equals("replace")&&(a.where()==null||!a.where().covers(a.target,false,true))){
            Expression gate=e.parts.get(0);
            int changed=gate.kind==Kind.NOT?2:1;
            Expression kept=e.parts.get(3-changed);
            if(kept.kind==Kind.NAME&&kept.text.equals(a.target)
                &&SelectionChecks.needsMissing(changed==1?gate:gate.parts.get(0),a.target))
                fallback(c,item,p,a,e.parts.get(changed));
        }
    }
    private static void scale(Checks c,Checks.Item item,Checks.Parsed p,Guards.Assignment a){
        int pos=item.pos+p.skip+a.start;
        c.warn(pos,pos+a.target.length(),"SCALE","Check percentage and fraction units for "+a.target,
            "One ratio uses a factor of 100 and the other uses 1. If the inputs have comparable units, use a consistent percentage or fraction for both paths and the cutoff."
            +" Check zero and missing denominators separately. A denominator guard alone cannot align the scales.","");
    }

    /** Compare the same integer operation on the literal and its stored float.
     * Limit this proof to the next statement, with no intervening write. */
    private static String precision(Checks c,String name,double value,Document doc){
        if(value<Range.FLOAT_INPUT_MIN||value>Range.FLOAT_INPUT_MAX||value==(float)value||c.at()+1>=c.items().size())return null;
        Checks.Item next=c.items().get(c.at()+1);if(next.foreign)return null;
        Checks.Parsed p=next.syntax();
        if(!p.command.equals("generate")||!p.head.isEmpty()||p.macro||p.frameAt>=0)return null;
        // The reusable statement key masks strings. A date format and
        // its mask are semantic inputs, including live edits of equal size.
        Guards.Note note=p.note;
        if(p.body.indexOf('~')>=0&&(p.body.contains("daily")||p.body.contains("date")))
            note=new Guards.Note(Values.mask(Values.strings(next,doc).substring(p.skip)));
        Guards.Assignment a=note.assign();
        if(a==null||a.some()||!a.sign.equals("=")||!Set.of("","float","double").contains(a.type))return null;
        Expression e=a.result();
        String changed=calendar(e,name,value);
        if(changed!=null)return changed;
        if(e==null||e.kind!=Kind.CALL||e.parts.size()!=1||!Set.of("floor","ceil","int","trunc").contains(e.text))return null;
        Expression arg=e.parts.get(0);
        if(arg.kind!=Kind.PRODUCT&&arg.kind!=Kind.QUOTIENT)return null;
        Expression x=arg.parts.get(0),k=arg.parts.get(1);
        if(arg.kind==Kind.PRODUCT&&x.kind==Kind.NUMBER){Expression t=x;x=k;k=t;}
        if(x.kind!=Kind.NAME||!x.text.equals(name))return null;
        double scale=number(k);
        if(!Double.isFinite(scale)||scale==0)return null;
        double packed=(float)value;
        double wide=integer(e.text,arg.kind==Kind.PRODUCT?value*scale:value/scale);
        double narrow=integer(e.text,arg.kind==Kind.PRODUCT?packed*scale:packed/scale);
        if(!(Math.abs(wide)<=0x1p24&&Math.abs(narrow)<=0x1p24)||wide==narrow)return null;
        return "Storing "+name+" as float rounds it before the next calculation. "+e.text+"() then gives "+(long)narrow+" instead of "+(long)wide+". Generate "+name+" as double before calculating "+a.target+".";
    }
    /** A rounded YYYYMMDD may still parse but yield another day.
     * Warn only if this changes the extracted component or stored date. */
    private static String calendar(Expression e,String name,double value){
        if(e==null||e.kind!=Kind.CALL)return null;
        String part=e.parts.size()==1?e.text:"";
        if(!part.isEmpty()){
            if(!part.equals("year")&&!part.equals("month")&&!part.equals("day"))return null;
            e=e.parts.get(0);
        }
        if(e.kind!=Kind.CALL||e.parts.size()!=2||!e.text.equals("daily")&&!e.text.equals("date")
            ||e.parts.get(1).kind!=Kind.TEXT||!"YMD".equals(Values.literal(e.parts.get(1).text)))return null;
        Expression x=Moments.digitSource(e.parts.get(0));
        if(x==null||x.kind!=Kind.NAME||!x.text.equals(name))return null;
        var wide=Moments.calendarDay(value);
        var packed=Moments.calendarDay((float)value);
        if(wide==null||packed==null||wide.equals(packed)
            ||part.equals("day")&&wide.getDayOfMonth()==packed.getDayOfMonth()
            ||part.equals("month")&&wide.getMonthValue()==packed.getMonthValue()
            ||part.equals("year")&&wide.getYear()==packed.getYear())return null;
        return "Storing "+name+" as float rounds "+(long)value+" to "+(long)(float)value+
            ". Both values parse as dates, but the next calculation uses "+packed+" instead of "+wide+
            ". Generate "+name+" as double from the original value. Widening it afterwards cannot restore the lost digits.";
    }
    private static double integer(String fn,double x){
        return fn.equals("floor")?Math.floor(x):fn.equals("ceil")?Math.ceil(x):x<0?Math.ceil(x):Math.floor(x);
    }

    /** An offset larger than the destination can hold is evidence of risk,
     * not proof that every input overflows. A known compensating range wins. */
    private static void recast(Checks c,Checks.Item item,Checks.Parsed p){
        if(c.at()==0)return;
        if(p.body.length()<=1024&&p.body.indexOf(',')>=0&&c.unknown("ratio fits")>Range.OPEN){
            String name=forcedByte(c,c.at(),p.body,"");
            if(name!=null){
                StorageLoss risk=StorageLoss.byteRatio(name,name);
                int pos=item.pos+p.skip;
                c.storageCandidates.put(c.at(),new StorageCreation(pos,pos+6,risk.title,risk.detail));
                return;
            }
        }
        Matcher m=RECAST.matcher(p.body);
        if(!p.head.isEmpty()||!m.matches())return;
        Checks.Item before=c.items().get(c.at()-1);if(before.foreign)return;
        Checks.Parsed q=before.syntax();
        if(!q.command.equals("replace")||!q.head.isEmpty()||q.macro||q.frameAt>=0)return;
        String name=m.group(2),type=m.group(1).toLowerCase(java.util.Locale.ROOT);
        Guards.Assignment a=q.note.assign();
        if(a==null||a.some()||!a.sign.equals("=")||!a.target.equals(name))return;
        Expression e=a.result();
        if(e==null||e.kind!=Kind.SUM)return;
        Expression x=e.parts.get(0),k=e.parts.get(1);
        if(e.text.equals("+")&&x.kind==Kind.NUMBER){Expression t=x;x=k;k=t;}
        if(x.kind!=Kind.NAME||!x.text.equals(name))return;
        double offset=number(k)*(e.text.equals("-")?-1:1);
        if(!Double.isFinite(offset)||offset!=Math.rint(offset)||!outside(offset,type)||c.unknown("shift "+name)!=Range.NEVER)return;
        String detail=bounds(type)+" The preceding shift can put "+name+" outside that range. A forced recast turns those values into missing values. Keep the wider type or check the range before recasting without force.";
        int pos=item.pos+p.skip;
        c.storageCandidates.put(c.at(),new StorageCreation(pos+m.start(1),pos+m.end(1),detail));
    }
}
