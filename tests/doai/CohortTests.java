package doai;

import java.util.*;
import java.util.stream.Collectors;
import static doai.Tests.*;

/** Row selection and the difference between an unknown flag and a negative. */
final class CohortTests {
    private static List<Finding> relevant(List<Finding> rows){
        expect(rows.stream().noneMatch(f->f.code.equals("LIMIT")),"Complete check "+rows);
        return rows.stream().filter(f->f.code.equals("MISS")||f.code.equals("BARE")).collect(Collectors.toList());
    }
    private static Finding one(String code){
        List<Finding> rows=relevant(result(code));
        expect(rows.size()==1,code+" expected one warning, got "+rows);
        return rows.get(0);
    }
    private static void quiet(String code){
        var rows=relevant(result(code));
        expect(rows.isEmpty(),code+" unexpected warnings "+rows);
    }
    private static void apply(String code,String fixed){
        Finding f=one(code);
        expect(!f.fix.isEmpty(),code+" needs an edit");
        String after=code.substring(0,f.start)+f.fix+code.substring(f.end);
        equal(after,fixed);
        quiet(after);
    }
    static void run(){
        String ages="clear\ninput int serial double months\n1 7\n2 12\n3 .\n4 .k\nend\n";
        for(String gap:List.of(".",".a",".z")){
            String data=ages.replace("3 .\n4 .k","3 "+gap+"\n4 20");
            for(String test:List.of("months < 12","months<=11","12>months","11 >= months")){
                String code=data+"drop if "+test;
                equal(one(code).code,"MISS");
                apply(code,code+" | missing(months)");
            }
            apply(data+"keep if months>=12",data+"keep if months>=12 & !missing(months)");
        }
        String drop="drop if months < 12";
        String complete=ages.replace("3 .\n4 .k","3 4\n4 12");
        quiet(complete+drop);
        quiet(ages+complete+drop);
        quiet(ages+"drop if missing(months)\n"+drop);
        quiet(ages+"keep if months<.\n"+drop);
        quiet(ages+"replace months=12 if missing(months)\n"+drop);
        quiet(ages+drop+"\ndrop if missing(months)");
        quiet(ages+drop+" | months>=.");
        quiet(ages+"drop if serial < 2");
        quiet(ages+"drop if months < 0");
        quiet(ages+"drop if months < 12 & !missing(months)");
        quiet(ages+"drop months\ngen byte months=8\n"+drop);
        apply(ages+"summarize months\n"+drop,ages+"summarize months\n"+drop+" | missing(months)");
        String input="clear\ninput double rating byte permit\n3 .b\n5 1\n. 1\n.q 0\n. .\nend\n";
        String begin="gen byte admit = ",test="rating>4 | permit",guard=" if permit | !missing(rating)";
        String fixed="rating>4 | permit==1 if permit==1 | !missing(rating)";
        for(String old:List.of(test,test+guard,test+"==1"+guard,test+guard.replace("permit","permit==1"))){
            String before=input+begin+old;
            Finding f=one(before);
            expect(f.detail.contains("0/1")&&f.detail.contains(".a through .z")&&f.detail.contains("denominator"),f.detail);
            equal(before.substring(f.start,f.end),old);
            apply(before,input+begin+fixed);
        }
        equal(one(input+begin+test+guard).code,"BARE");
        apply(input+"quietly "+begin+"permit | 4 < rating",input+"quietly "+begin+"permit==1 | 4 < rating if permit==1 | !missing(rating)");
        quiet(input+begin+fixed);
        quiet(input+begin+"(rating>4 & !missing(rating)) | permit==1");
        quiet(input+begin+test+" if !missing(permit,rating)");
        quiet(input+begin+test+" if permit==1");
        quiet(input+"drop if permit!=1\ndrop if rating < 4");
        Finding restricted=one(input+begin+test+" if inlist(permit,0,1)");
        expect(!restricted.title.contains("missing permit"),restricted.title);
        String generated="clear\nset obs 5\ngen double rating=cond(_n>2,_n,.)\n";
        for(String expr:List.of("cond(_n==1,.a,mod(_n,2))","_n==1 if _n>1")){
            String source=generated+"gen byte permit="+expr+"\n";
            apply(source+begin+test,source+begin+fixed);
        }
        quiet(generated+"generate byte permit = mod(_n,2)\n"+begin+test+guard);
        expect(one(generated+"gen byte permit=.\n"+begin+test).fix.isEmpty(),"Unknown indicator domain");
        quiet(input+begin+"(rating>4 & !missing(rating)) | (!missing(permit) & permit!=0)");
        for(String source:List.of(input.replace("5 1","5 2"),"use records, clear\n")){
            Finding f=one(source+begin+test);
            expect(f.fix.isEmpty()&&f.detail.contains("permit!=0"),"Avoid a binary assumption "+f.detail);
            equal(one(source+begin+test+guard).code,"BARE");
        }
        Finding narrow=one(input+begin+test+" if !missing(rating)");
        expect(narrow.fix.isEmpty()&&narrow.detail.contains("existing row restriction"),narrow.detail);
        String observed=input.replace("3 .b","3 0").replace(". .\n",". 0\n");
        equal(one(observed+begin+test).fix,test+guard);
        quiet(observed+begin+test+guard);
        // Identical syntax after a change to a row must not reuse stale advice.
        var engine=new Checks.Engine();
        for(String before:List.of(input,observed,input)){
            String code=before+begin+test+guard;
            var live=relevant(engine.check(db,draft(code)));
            equal(live.size(),before.equals(input)?1:0);
            if(!live.isEmpty())equal(live.get(0).fix,fixed);
        }
        for(String before:List.of(ages,complete,ages)){
            var live=relevant(engine.check(db,draft(before+drop)));
            equal(live.size(),before.equals(ages)?1:0);
        }
    }
}
