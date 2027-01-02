package doai;

import java.util.List;
import static doai.Tests.*;
import static doai.Finding.Level.WARNING;

/** A line comment can hide a command boundary even when Stata accepts the result. */
final class DelimiterTests {
    private static String block(String body){return "#delimit ;\n"+body+"\n#delimit cr";}
    private static void joined(String code,String marker,String explanation){
        var rows=result(code);
        expect(rows.size()==1,"One finding in "+code+"  got "+rows);
        Finding f=rows.get(0);
        equal(f.code,"DELIM");equal(f.level,WARNING);equal(f.fix,"");
        int at=code.indexOf(marker)+marker.length()-1;
        equal(f.line,draft(code).line(at));equal(f.start,at);equal(f.end,at+1);
        equal(code.substring(f.start,f.end),";");
        expect(f.detail.contains(explanation)&&f.detail.contains("before //"),f.detail);
    }
    static void run(){
        // In a single list the second "drop" is a column. Recreating the
        // column is legal only in the joined case. Preserve that distinction.
        String setup="clear\nset obs 4\ngen byte drop = mod(_n,2)\ngen ribbon = 3\ngen spool = 8\n";
        String again="\ngen drop = _n";
        String joined=setup+block("drop ribbon // ;\n    drop spool;");
        joined(joined+again,"// ;","can drop it too");
        String separate=setup+block("drop ribbon; // ;\n    drop spool;");
        String continued=setup+block("drop ribbon // two columns\n    spool;");
        check(separate);check(continued);
        check(separate+again,"DUPVAR");check(continued+again,"DUPVAR");

        joined(block("display \"draft\" // ;\ndisplay \"proof\";"),"// ;","display expression");
        joined("#d ;\r\ncount; qui di `\"café ;\"' //;\r\n/* gap */\r\n  di as text \"雪\"; count;\r\n#d cr",
            "//;","reads line 4");
        joined(block("drop batch_* // ;\n  drop *_temp;"),"// ;","valid variable list");
        joined(block("drop *_old // ;\n  drop *_backup;"),"// ;","can drop it too");
        joined(block("keep parcel // check fields ;\n   keep district;"),"fields ;","valid variable list");
        joined(block("sort route // ; split here\nquietly sort sequence;"),"// ;","valid variable list");
        joined(block("list drawer // ;\n  summarize quantity;"),"// ;","valid variable list");
        check(block("count; di 1 // ;\ndi 2; display 3 // ;\n display 4; count;"),"DELIM","DELIM");
        check(block("drop reel // ; doai: ignore DELIM\ndrop tube;"));

        for(String body:List.of(
            "display \"draft\"; // ;\ndisplay \"proof\";",
            "display \"left\"\n  \"right\";",
            "display \"left\" // ;\n  \"right\";",
            "display \"left\" // ;\n  as text \"right\";",
            "display \"total\" // ;\n  sum(amount);",
            "display \"stock\" // ;\n  count;",
            "display \"stock\" // ;\n  display + 2;",
            "display 4 + // ;\n  display * 2;",
            "display 4 * // ;\n  count;",
            "gen products = units * // ;\n  count;",
            "drop if units * // ;\n  count == 0;",
            "display \"https://example.invalid/p;a// ;\"\n  \"more\";",
            "display `\"literal // ;\"'\n  `\"tail\"';",
            "drop coil // ;\n  strand wire;",
            "drop batch_* // ;\n  *_temp;",
            "drop coil // ;\n  drop;",
            "keep parcel // ;\n  count quantity;",
            "list parcel // ;\n  if active == 1;",
            "drop if // ;\n  count == 0;",
            "drop coil // ;\n  ; drop wire;",
            "drop coil; drop wire; // ;\n drop tape;",
            "drop coil /* // ; */\n  drop wire;",
            "drop coil // see https://example.invalid/a;b\n  drop wire;",
            "drop coil // see https://example.invalid/a;\n  drop wire;",
            "drop coil // punctuation \" ; \"\n  drop wire;",
            "drop coil // joined; include both\n  drop wire;",
            "drop coil /// ;\n  drop wire;",
            "local names coil // ;\n  drop wire;"))check(block(body));
        // A real missing boundary still permits checks on subsequent statements.
        check(block("gen amount = 4 // ;\n  gen price = 2; count if amount = 1;"),"DELIM","EQ");
        check("#d ;\ndisplay 1 // ;","DELIM");
        check("#d ;\ndisplay 1 // ;\n#d cr\ncount if count = 1","DELIM","EQ");
        // An edit inside a masked comment changes the warning, even with the
        // same command text and the same source offsets in the editor cache.
        Checks.Engine live=new Checks.Engine();live.live=true;
        equal(live.check(db,draft(joined)).size(),1);
        equal(live.check(db,draft(joined.replace("// ;","// ."))).size(),0);
        equal(live.check(db,draft(joined)).size(),1);
    }
}
