package doai;

import java.util.List;
import static doai.Tests.*;

/** Integer precision at an explicit float write. */
final class CopyStorageTests {
    private static List<Finding> storage(List<Finding> rows){
        expect(rows.stream().noneMatch(f->f.code.equals("LIMIT")),"Complete check "+rows);
        return rows.stream().filter(f->f.code.equals("STORAGE")).collect(java.util.stream.Collectors.toList());
    }
    private static void loss(String code,String target,boolean collision){
        var found=storage(result(code));
        expect(found.size()==1,"Expected one storage warning for "+code+"  got "+found);
        Finding f=found.get(0);
        equal(f.level,Finding.Level.WARNING);
        equal(code.substring(f.start,f.end),target);
        equal(f.fix,"");
        expect(f.detail.contains("float")&&f.detail.contains("16777216")
            &&f.detail.contains("Generate "+target+" as double")&&f.detail.contains("recast"),f.detail);
        equal(f.detail.contains("same float"),collision);
    }
    private static void quiet(String code){
        var found=storage(result(code));
        expect(found.isEmpty(),"Unexpected storage warning for "+code+"  got "+found);
    }
    static void run(){
        String base="clear\nset obs 3\n",series=base+"gen double serial = _n + 16777214\n";
        String copy="generate float encoded = serial\n";
        loss("preserve\n"+series+"format serial %15.0f\n"+copy+"restore","encoded",true);
        loss(series+"rename serial runid\n"+copy.replace("serial","runid"),"encoded",true);
        loss(series+"isid serial\n"+copy,"encoded",true);
        loss(base+"gen double serial = -(_n + 16777214)\n"+copy,"encoded",true);
        loss(base+"gen float indexvalue = 16777218 - _n","indexvalue",true);
        loss(base+"gen double serial = 16777219\n"+copy,"encoded",false);
        loss(base+"gen long serial = -16777217\n"+copy,"encoded",false);
        loss(base+"gen float large = 33554433","large",false);
        // Rounding an eight-digit date can make its day invalid. Keep the
        // warning about the subsequent comparison as well as the cause.
        String calendar=base+"gen float stamp=20240131\n"
            +"gen yr=year(daily(string(stamp,\"%08.0f\"),\"YMD\"))\ngen recent=yr>2020";
        loss(calendar,"stamp",false);
        check(calendar,"STORAGE","MISS");
        check(calendar.replace("float","double"));
        // Both nonadjacent values round onto 33554436. Neither was exact.
        String inline="clear\ninput double batch byte group\n33554435 1\n33554432 2\n33554437 3\nend\n"
            +"gen float brief = batch\n";
        loss(inline,"brief",true);
        quiet(inline.replace("33554435","33554436").replace("33554437","33554440"));
        quiet(series+copy.replace("float","double"));
        quiet(series.replace("16777214","16777213")+copy);
        quiet(base+"gen double serial = -16777216\n"+copy);
        quiet(base+"gen double serial = 16777216 + 2*_n\n"+copy);
        quiet(base+"gen double serial = 16777216.5\n"+copy);
        quiet(base+"gen double serial = .a\n"+copy);
        quiet("clear\ninput float serial\n16777217\nend\n"+copy);
        quiet("clear\ninput long serial\n2147483647\nend\n"+copy);
        quiet("use external, clear\n"+copy);
        quiet(series+"replace serial = 12\n"+copy);
        quiet(series+"replace serial = 10 if _n==3\n"+copy);
        quiet(series+"drop if _n==3\n"+copy);
        quiet(series+"clear\nset obs 2\ngen double serial = _n\n"+copy);
        quiet(series+"gen float encoded = serial if _n < 3");
        quiet(series+"gen float encoded = serial in 1/2");
        quiet(series+"capture gen float encoded = serial");
        quiet(series+"gen float encoded = 1\n"+copy);
        quiet(series+"frame elsewhere: gen float encoded = serial");
        quiet(series+"gen float encoded = float(serial)");
        // Edits to an input block need not alter the assignment text or its position.
        var engine=new Checks.Engine();
        equal(storage(engine.check(db,draft(inline))).size(),1);
        equal(storage(engine.check(db,draft(inline.replace("33554435","33554436").replace("33554437","33554440")))).size(),0);
        var changed=storage(engine.check(db,draft(inline.replace("33554435","33554440"))));
        equal(changed.size(),1);
        expect(!changed.get(0).detail.contains("same float"),changed.get(0).detail);
    }
}
