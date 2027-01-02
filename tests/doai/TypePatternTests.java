package doai;

import java.util.*;
import java.util.stream.Collectors;
import static doai.Tests.*;

/** Checks requiring facts from earlier statements or the original quoted text. */
final class TypePatternTests {
    static void run(){
        strings();
        repetitions();
    }
    private static List<Finding> findings(String code,String rule){
        var rows=result(code);
        expect(rows.stream().noneMatch(f->f.code.equals("LIMIT")),code+" "+rows);
        return rows.stream().filter(f->f.code.equals(rule)).collect(Collectors.toList());
    }
    private static Finding one(String code,String rule,String selection){
        var rows=findings(code,rule);
        expect(rows.size()==1,code+" expected one "+rule+" got "+rows);
        Finding f=rows.get(0);
        equal(code.substring(f.start,f.end),selection);
        equal(f.fix,"");
        return f;
    }
    private static Finding mismatch(String code,String selection){
        Finding f=one(code,"IMPORTTYPE",selection);
        equal(f.level,Finding.Level.ERROR);
        expect(f.detail.contains("r(109)")&&f.detail.contains("leading zeros"),f.detail);
        expect(result(code).stream().noneMatch(g->(g.code.equals("MISS")||g.code.equals("OVERWRITE"))
            &&g.start<f.end&&f.start<g.end),"No numeric guard for "+selection);
        return f;
    }
    private static void strings(){
        String source="clear\nset obs 3\nquietly gen str4 ticket = word(\"0009 0023 0038\", _n)\n";
        String copied=source+"destring ticket, generate(amount)\n";
        for(String guard:List.of(""," if !missing(ticket)")){
            String code=copied+"gen byte large = ticket > 21"+guard+"\ncount if large == 1";
            Finding f=mismatch(code,"ticket > 21");
            equal(f.line,5);
            expect(f.detail.contains("ticket")&&f.detail.contains("amount")&&f.detail.contains("generate()"),f.detail);
            expect(findings(code,"MISS").isEmpty(),code);
        }
        mismatch(source+"count if -2 <= ticket","-2 <= ticket");
        mismatch(copied+"gen flag = cond(ticket>21,1,0)","ticket>21");
        mismatch(copied+"keep if !missing(ticket) & ticket>21","ticket>21");
        expect(!mismatch(copied+"assert amount != ticket","amount != ticket").detail.contains("Use amount"),
            "Do not suggest comparing the numeric copy with itself");
        mismatch(copied+"display ticket == 0","ticket == 0");
        for(String formatting:List.of("label variable ticket \"Box\"","compress","format amount %9.0f","gsort -ticket"))
            mismatch(copied+formatting+"\ncount if ticket>20","ticket>20");
        mismatch(copied+"replace amount = . if ticket == .a","ticket == .a");
        mismatch("clear\nset obs 1\ngen sample = \"0090\"\ncount if sample == 90","sample == 90");
        for(String code:List.of(copied+"gen byte large = amount > 21 if !missing(amount)",
                copied+"keep if ticket == \"0009\"",source+"gen byte mark = real(ticket) == 9",
                source+"destring ticket, replace\ncount if ticket == 9",
                source+"destring tick, replace\ncount if ticket == 9",
                source+"drop ticket\ngen int ticket = 9\ncount if ticket == 9",
                copied+"keep amount\nrename amount ticket\ncount if ticket == 9",
                copied+"clear\nset obs 1\ngen int ticket = 9\ncount if ticket == 9",
                copied+"use other, clear\ncount if ticket == 9",
                copied+"frame other: count if ticket == 9",
                copied+"count if Ticket == 9",
                source+"destring ticket, replace\ngen sample = ticket\ncount if sample == 9",
                source+"clear\ninput int ticket\n9\nend\ncount if ticket == 9",
                "clear\nset obs 1\ngen sample = (7 == 7)\ncount if sample == 1",
                "capture generate strL key = \"0001\"\ncount if key == 0",
                "destring value, gen(number)\ncount if value == 0")){
            expect(findings(code,"IMPORTTYPE").isEmpty(),code);
        }
        // A separate numeric comparison still deserves its own guard.
        String two=copied+"count if amount > 21\ncount if ticket > 21";
        mismatch(two,"ticket > 21");
        expect(findings(two,"MISS").stream().anyMatch(f->f.line==5),two);
        for(String changed:List.of("drop amount","replace amount = 0","replace ticket = \"0017\"","keep ticket")){
            Finding f=mismatch(copied+changed+"\ncount if ticket == 17","ticket == 17");
            expect(!f.detail.contains("amount"),f.detail);
        }
        String swapped=copied+"rename (ticket amount) (amount ticket)\ncount if ticket == 9\ncount if amount == 9";
        Finding f=mismatch(swapped,"amount == 9");
        expect(f.detail.contains("Use ticket"),f.detail);
        String saved=copied+"preserve\ndestring ticket, replace\ncount if ticket == 9\nrestore\ncount if ticket == 9";
        equal(mismatch(saved,"ticket == 9").line,9);
        String table="clear\ninput byte station str4 bin units str5 rack\n1 \"0025\" 6 \"00072\"\nend\n";
        String parse=table+"destring bin rack, gen(b r) force\n";
        f=mismatch(parse+"count if rack>30","rack>30");
        expect(f.detail.contains("rack")&&f.detail.contains("Use r "),f.detail);
        mismatch(table+"count if bin == 25","bin == 25");
        expect(findings(parse+"count if units == 6 & station == 1 & b == 25 & r == 72","IMPORTTYPE").isEmpty(),parse);
        mismatch("clear\ninput strL label\n\"009\"\nend\nassert label!=0","label!=0");
        String imported="import delimited using example, stringcols(_all)\ndestring x, gen(number)\n";
        mismatch(imported+"count if x == 9","x == 9");
        expect(findings(imported+"count if number == 9","IMPORTTYPE").isEmpty(),imported);
    }
    private static String match(String p){return "gen byte chosen = regexm(zone, \""+p+"\")";}
    private static Finding legacy(String p){
        Finding f=one("version 17\n"+match(p),"REGEXVER","\""+p+"\"");
        equal(f.level,Finding.Level.WARNING);
        equal(f.line,2);
        return f;
    }
    private static void repetitions(){
        String both="^[A-F]{3}-[0-9]{2}$",letters="^[A-F]{3}-[0-9][0-9]$";
        String digits="^[A-F][A-F][A-F]-[0-9]{2}$",expanded="^[A-F][A-F][A-F]-[0-9][0-9]$";
        Finding f=legacy(both);
        for(String text:List.of("[A-F]{3}","[0-9]{2}","[A-F][A-F][A-F]","[0-9][0-9]","matched IDs"))
            expect(f.detail.contains(text),f.detail);
        // The opening bracket is literal. A count outside the brackets
        // can still repeat the closing bracket under version 18.
        Finding closing=legacy("^\\[a-z]{2}$");
        expect(!closing.detail.contains("[a-z][a-z]"),closing.detail);
        expect(findings("version 17\n"+match("^\\[a-z]\\{2\\}$"),"REGEXVER").isEmpty(),"Literal braces");
        expect(legacy(letters).detail.contains("[A-F]{3}"),letters);
        expect(legacy(digits).detail.contains("[0-9]{2}"),digits);
        for(String p:List.of("[a-z]{2,4}","[^AB]{1,}","[[:digit:]]{3}","(xy){3}","Z{2}",".{0,4}","\\d{3}",
                "\\.{3}","[a-z]\\{1\\}[A-C]{2}","\\Qx{3}\\E[0-9]{3}","[Q]{999999999}"))legacy(p);
        for(String p:List.of(expanded,"[A-Z]\\{3\\}","[0-9][{]2[}]","[ab{2}]","\\Q[0-9]{2}\\E","[A-F]{4,2}",
                "[A-F]{2x}","[A-F]{}","[A-F]+","^\\x{41}$","^\\{2\\}$")){
            expect(findings("version 17\n"+match(p),"REGEXVER").isEmpty(),p);
        }
        for(String prefix:List.of("","version 18\n","version 19\n","version 17\nversion 18: "))
            expect(findings(prefix+match(both),"REGEXVER").isEmpty(),prefix);
        one("version 19\nversion 17: "+match(both),"REGEXVER","\""+both+"\"");
        one("version 17\nassert regexm(zone,\"[B-G]{2}\")","REGEXVER","\"[B-G]{2}\"");
        one("version 17\ndisplay regexm(\"DB\", \"[B-G]{2}\")","REGEXVER","\"[B-G]{2}\"");
        String replace="gen normalized = regexr(name,\"[A-Z]{2}\",\"_\")";
        one("version 17\n"+replace,"REGEXVER","\"[A-Z]{2}\"");
        expect(findings("version 18\n"+replace,"REGEXVER").isEmpty(),replace);
        expect(findings("version 17\n"+match(both).replace("regexm","ustrregexm"),"REGEXVER").isEmpty(),both);
        expect(findings("version 17\n"+match(both).replace("regexm","regexmatch"),"REGEXVER").isEmpty(),both);
        expect(findings("version 17\n"+match("[A-F]{2}"+"[d]{2}".repeat(100)),"REGEXVER").get(0).detail.length()<1000,
            "Bound the size of repeated pattern advice");
        expect(legacy("(?:AB)[A-Z]{2}").detail.contains("noncapturing"),"Preserve group advice");
        expect(legacy("([AB])\\1").detail.contains("backreference"),"Preserve backreference advice");
        one("gen corrected = ustrregexra(zone,\"([A-F]{2})\",\"\\1\")","REGEXREP","\"\\1\"");
    }
}
