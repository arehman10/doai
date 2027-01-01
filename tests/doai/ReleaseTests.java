package doai;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import static doai.Tests.*;

/** Fixes and features of 1.0.0. Most of the clean cases come from code that Stata itself ships. */
final class ReleaseTests {
    private static String join(String... lines){return String.join("\n",lines);}
    private static void clean(String... lines){check(join(lines));}

    /** A test on a value needs a guard only if nothing earlier rules out missing values. */
    private static void guards(){
        String test="keep if income > 5000",safe="assert !missing(income)";
        check(test,"MISS");
        clean(safe,test);
        check(join(safe,"replace income = . if income < 0",test),"MISS");
        for(String guard:List.of("drop if income == .","assert income != .","keep if income != .")){
            String text=join(guard,test);
            check(text,"MISS");
            Finding f=result(text).get(0);
            equal(f.line,2);equal(f.level,Finding.Level.NOTE);
            expect(f.detail.contains("extended")&&f.detail.contains("!missing(income)"),f.detail);
            expect(!f.fix.isEmpty(),text);
            check(text.substring(0,f.start)+f.fix+text.substring(f.end));
        }
        for(String guard:List.of("drop if missing(income)","keep if !missing(income)","assert income < .",
            "keep if income < .","assert !mi(income, age)","drop if mi(income) | age == 18","isid income","replace income = 0 if missing(income)",
            "keep if inrange(income, 0, 100)","keep if !(missing(income) | missing(age))"))clean(guard,test);
        for(String guard:List.of("assert !missing(income) if age > 18 & age < .","capture assert !missing(income)","drop if missing(income) & age < 5",
            "assert !missing(income) | age == 5","count if !missing(income)","assert missing(income)","isid income, missok",
            "keep if income < . | age < 5","drop if missing(age)"))check(join(guard,test),"MISS");
        // Anything that can change the values ends the guarantee.
        for(String change:List.of("use other, clear","merge 1:1 id using other, nogen","append using more","recode income (9 = .)",
            "reshape wide income, i(id) j(t)","mvdecode income, mv(-9)","collapse (sd) income, by(id)","tsfill","quietly replace income = income / other",
            "destring income, replace force"))
            expect(result(join(safe,change,test)).stream().anyMatch(f->f.code.equals("MISS")),"Guard ends at "+change);
        for(String keep:List.of("replace other = . if income < 5","sort income","summarize income","generate double y = income","replace income = 5 in 1",
            "label variable income \"Income\"","drop other","egen g = group(income other)","by id: egen m = mean(income)"))clean(safe,keep,test);
        // Weak guards are not enough in a file that uses extended missing values.
        check(join("replace income = .a if income == 5","drop if income == .",test),"MISS");
        // reshape wide stops when income is not the same in all rows of an id, so it does not change it.
        clean(safe,"reshape wide x, i(id) j(t)",test);
        // Loops, branches and programs.
        clean("foreach v in income age {","    assert !missing(`v')","}",test);
        check(join(safe,"foreach v in income age {","    replace `v' = . if `v' < 0","}",test),"MISS");
        check(join(safe,"foreach v in x income {","    count if income > 5","    replace income = .","}"),"MISS");
        check(join("if 1 == 2 {","    assert !missing(income)","}",test),"MISS");
        check(join("capture {","    assert !missing(income)","}",test),"MISS");
        check(join(safe,"program define change","    replace income = .","end","change",test),"MISS");
        clean(safe,"preserve","replace income = .","restore",test);
        clean("preserve",safe,"restore",test);check(join("preserve","keep if female == 1",safe,"restore",test),"MISS");
        // Values that are never missing.
        clean("generate byte late = delay > 5 if !missing(delay)","generate byte one = 1","keep if one > 0");
        clean("bysort id: generate n = _n","keep if n > 1");
        clean("bysort id: egen n = count(x)","keep if n > 1");
        clean("egen byte first = tag(id)","count if first > 0");
        check(join("bysort id: egen n = mean(x)","keep if n > 1"),"MISS");
        check(join("bysort id: egen n = count(x) if x < 5","keep if n > 1"),"MISS");
        // A missing argument gives a missing result, so nothing is hidden.
        clean("generate lw = ln(wage) if wage > 0");
        check("generate lw = ln(wage) + 1 if other > 0","MISS");
        String detail=result(join(safe,"replace income = . if income < 0",test)).get(0).detail;
        expect(detail.contains("Line 1")&&detail.contains("line 2"),"Explain why the earlier guard does not count  "+detail);
        for(String[] row:new String[][]{{"!missing(x)","1"},{"x<.","1"},{"x>5&x<.","1"},{"x>5","0"},{"x<.|y<.","0"},{"!(missing(x)|y>5)","1"},
            {"!(missing(x)&y>5)","0"},{"!missing(x,y)","1"},{"inlist(x,1,2)","1"},{"inrange(x,0,5)","1"},{"inrange(x,0,.)","1"},{"!inrange(x,0,.)","0"}})
            equal(Guards.holds(row[0],true,0).contains("x"),row[1].equals("1"));
    }

    /** Valid forms that 1.0.0 beta 7 reported as errors. */
    private static void falseErrors(){
        for(String line:List.of("no di 1","n di 1","noi di 1","di as re \"x\" as text 5","local n : word count `x'","if x == 1 local w {bf:x}",
            "if \"`a'\" == \"\" local a = b","if x == 1 di \"{bf:x}\"","capture noisily nobreak {\ndi 1\n}","`by' {\ndi 1\n}",
            "if `:list a === b' di 1","di `=1 == 1'","args if in","syntax [if] [in]","mata: st_view(a, ., ///\n    \"x\")\ngen y = 1",
            "#delimit ;\ngen y = 1; #delimit cr\ngen z = 2"))clean(line);
        clean("version 6","program define old","    if x == 1 { di 1 }","end");
        clean("version 6.0, missing","if 1 { di 1 }");
        check("if 1 { di 1 }","INLINE");
        check("else { di 1 }","INLINE");
        check("quietly { di 1 }","INLINE");
        check("if 1 {\ndi 1\n} di 2","AFTER");
        check("count if foreign === 1","OPERATOR");
        check("if `:list a === b' & x === 1 di 1","OPERATOR");
        check("count if foreign = 1 & x == 2","EQ");
        check("forvalues i = 1/3\n","LOOP");
    }

    private static void exits(){
        String after=join("sysuse auto","exit","count if price = 1");
        check(after,"EXIT");
        equal(result(after).get(0).level,Finding.Level.NOTE);equal(result(after).get(0).line,2);
        clean("sysuse auto","exit","","");
        check(join("if 1 == 2 {","    exit","}","count if price = 1"),"EQ");
        check(join("program define go","    exit","end","count if price = 1"),"EQ");
        check(join("if 1 == 2 exit","count if price = 1"),"EQ");
        // Programs in an ado-file are read after a top-level exit too.
        Document ado=new Document("x.ado","x.ado","exit\ncount if price = 1\n",0,0,0,0,0,0,false,true);
        expect(new Checks.Engine().check(db,ado).stream().noneMatch(f->f.code.equals("EXIT")),"ado-file");
    }

    private static List<String> with(String code,String... ignore){
        return new Checks.Engine().check(db,draft(code),Set.of(ignore)).stream().map(f->f.line+" "+f.code).collect(Collectors.toList());
    }
    private static void ignoring(Path tmp)throws Exception{
        String miss="count if age > 3";
        for(String mark:List.of("// doai: ignore MISS","// doai:ignore miss","// checked. doai: ignore MISS",
            "// doai: ignore","// doai: ignore UNKNOWN, MISS because ages are complete","// DOAI: IGNORE MISS (see clean.do)","// doai: ignore MISS EQ"))
            clean(miss+" "+mark);
        check(miss+" // doai: ignore UNKNOWN","MISS");
        check(miss+" // doai is good, ignore MISS","MISS");
        equal(with(miss+" // doai: ignore MIS"),List.of("1 MISS","1 IGNORE"));
        // On its own line, the comment covers the next statement only.
        equal(with(join("* doai: ignore MISS",miss,miss)),List.of("3 MISS"));
        equal(with(join("// doai: ignore MISS","","* another note",miss,miss)),List.of("5 MISS"));
        equal(with(join("* doai: ignore MISS","count if ///","    age > 3",miss)),List.of("4 MISS"));
        equal(with(join("count if age > 3 & /// doai: ignore MISS","    income > 4",miss)),List.of("3 MISS"));
        equal(with(join("* doai: ignore-file MISS",miss,"count if x = 1",miss)),List.of("3 EQ"));
        equal(with(join(miss,"* doai: ignore-file")),List.of());
        // Text in a string is not a comment to Stata, and it hides at most its own line.
        equal(with(join("count if x = 1","di 1"),"EQ"),List.of());
        equal(with(join(miss,"count if x = 1"),"MISS"),List.of("2 EQ"));
        equal(Rules.parse("miss, Unknown  EQ"),Set.of("MISS","UNKNOWN","EQ"));equal(Rules.parse("  "),Set.of());
        try{Rules.parse("MISS NOPE");throw new AssertionError("Unknown code");}catch(IllegalArgumentException e){expect(e.getMessage().contains("NOPE"),"Name the code");}
        Checks.Engine engine=new Checks.Engine();
        engine.check(db,draft(miss+" // doai: ignore MISS"));equal(engine.ignored,1);
        engine.check(db,draft(miss));equal(engine.ignored,0);

        // The same rules hold in a folder, for findings that need several files.
        Path folder=Files.createDirectory(tmp.resolve("accepted"));
        Files.writeString(folder.resolve("a.do"),join("bysort shop: egen double base = total(weight)","gen double share = weight / base",miss));
        Path last=folder.resolve("b.do");String median="collapse (p50) price [pw=share], by(shop)";
        Files.writeString(last,median);
        Path csv=tmp.resolve("accepted.csv");
        Scan all=new Scan(folder,null,null,db);all.run();
        equal(all.findings,2L);equal(all.extended,1);equal(all.ignored,0L);
        Files.writeString(last,median+" // doai: ignore MEDWEIGHT");
        Scan some=new Scan(folder,csv,null,db);some.run();
        equal(some.findings,1L);equal(some.extended,0);equal(some.ignored,1L);
        Scan none=new Scan(folder,null,null,db,null,null,null,false,false,Set.of("MISS","MEDWEIGHT"));
        expect(none.run().contains("2 ignored on request"),"Report what was left out");equal(none.findings,0L);
        // Overwrite only when asked, and only a file.
        String before=Files.readString(csv);
        try{new Scan(folder,csv,null,db).run();throw new AssertionError("Overwrite");}catch(java.io.IOException e){expect(e.getMessage().contains("replace"),"Mention replace");}
        equal(Files.readString(csv),before);
        new Scan(folder,csv,null,db,null,null,null,false,true,Set.of("MISS")).run();
        equal(Files.readAllLines(csv).size(),1);
        Path taken=Files.createDirectory(tmp.resolve("folder.csv"));
        try{new Scan(folder,taken,null,db,null,null,null,false,true,Set.of()).run();throw new AssertionError("Folder");}catch(java.io.IOException e){n++;}
        expect(Files.isDirectory(taken),"A folder is never replaced");
    }

    /** An editor keeps results between edits. They must match a fresh check after every edit. */
    private static void edits(){
        String[] lines={"assert !missing(income)","keep if income > 5000","replace income = . if income < 0","keep if income > 5000 & age > 3","",
            "drop if missing(age)","gen x = income / 2","count if x > 3 | income > 2","replace age = age + 1 if x == 1","isid income","merge 1:1 id using a","// doai: ignore MISS",
            "foreach v in income age {","assert !missing(`v')","}","count if `v' > 5","preserve","restore","drop if x == .","replace x = .a if y == 1"};
        Random r=new Random(11);Checks.Engine live=new Checks.Engine();List<String> text=new ArrayList<>(List.of(lines));
        for(int i=0;i<1500;i++){
            int at=r.nextInt(text.size());
            if(r.nextBoolean()&&text.size()<45)text.add(at,lines[r.nextInt(lines.length)]);else if(text.size()>8)text.remove(at);
            Document d=draft(String.join("\n",text));
            String kept=live.check(db,d).stream().map(f->f+" "+f.start+" "+f.detail).collect(Collectors.joining("\n"));
            String fresh=new Checks.Engine().check(db,d).stream().map(f->f+" "+f.start+" "+f.detail).collect(Collectors.joining("\n"));
            expect(kept.equals(fresh),"Kept results differ for\n"+d.text+"\n--- kept\n"+kept+"\n--- fresh\n"+fresh);
        }
    }
    /** A parallel scan must give the same report as one file at a time. */
    private static void parallel(Path tmp)throws Exception{
        Path many=Files.createDirectory(tmp.resolve("many"));
        for(int i=0;i<60;i++)Files.writeString(many.resolve(String.format("f%02d.do",i)),"count if x = "+i+"\n".repeat(i%7)+"\ncount if age > "+i);
        Files.write(many.resolve("f30.do"),new byte[]{-1});
        Path a=tmp.resolve("quick.csv"),b=tmp.resolve("full.csv");
        Scan quick=new Scan(many,a,null,db,null,null,null,true,false,Set.of()),full=new Scan(many,b,null,db);
        String one=quick.run(),two=full.run();
        equal(quick.files,59L);equal(quick.skipped,1L);equal(quick.findings,118L);equal(full.findings,quick.findings);
        equal(Files.readString(a),Files.readString(b));
        equal(one.lines().filter(s->s.contains(".do")).collect(Collectors.toList()),two.lines().filter(s->s.contains(".do")).collect(Collectors.toList()));
    }

    private static String smcl(String s){return s.replace("{","\u0001").replace("}","{c )-}").replace("\u0001","{c -(}");}
    /** Every code that can appear in a report must be in the table and in the help file. */
    private static void table()throws Exception{
        String help=Files.readString(Path.of("files","doai.sthlp"));
        int from=help.indexOf("{marker rules}"),to=help.indexOf("{marker",from+5);
        expect(from>0&&to>from,"Rule table in the help file");
        String rules=help.substring(from,to);
        for(var e:Rules.ALL.entrySet())expect(rules.contains("{synopt:{cmd:"+e.getKey()+"}}"+smcl(e.getValue())+"{p_end}"),"Help table row "+e.getKey());
        equal(rules.split("\\{synopt:\\{cmd:",-1).length-1,Rules.ALL.size());
        Set<String> used=new TreeSet<>();
        var code=java.util.regex.Pattern.compile("Finding\\.Level\\.\\w+,\"([A-Z][A-Z0-9]+)\"|\\b(?:err|warn|note)\\([^;]{0,260}?\"([A-Z][A-Z0-9]{1,11})\",\"");
        try(var files=Files.list(Path.of("src","doai"))){
            for(Path p:files.filter(p->p.toString().endsWith(".java")).collect(Collectors.toList())){
                var m=code.matcher(Files.readString(p));
                while(m.find())used.add(m.group(1)!=null?m.group(1):m.group(2));
            }
        }
        used.remove("AI");
        expect(used.size()>40,"Codes found in the source "+used);
        for(String x:used)expect(Rules.ALL.containsKey(x),"Rule table lacks "+x);
    }

    /** The command, the package and the help must name one version. */
    private static void release()throws Exception{
        String ado=Files.readString(Path.of("files","doai.ado")),pkg=Files.readString(Path.of("doai.pkg")),help=Files.readString(Path.of("files","doai.sthlp"));
        expect(ado.startsWith("*! version "+Main.VERSION+" "),"Version in doai.ado");
        // A slow check once ended with "did not respond in time", and the next call then showed its report.
        expect(ado.contains("cond(inlist(\"`action'\", \"check\", \"scan\"), 6000, 80)"),"doai check waits for a long do-file");
        String bridge=Files.readString(Path.of("bridge","DoaiBridge.java"));
        expect(bridge.contains("reply=Path.of(Macro.getLocal(\"report\")+\"-\"+ ++calls);")&&bridge.contains("key.equals(\"report\")?reply.toString()"),"Each call has its own reply file");
        expect(pkg.contains("Java edition "+Main.VERSION+"\n")||pkg.contains("Java edition "+Main.VERSION+"\r\n"),"Version in doai.pkg");
        expect(help.contains("version "+Main.VERSION),"Version in doai.sthlp");
        for(String part:ado.split("(?m)^program define ",-1))
            if(!part.startsWith("*!"))expect(part.lines().skip(1).limit(4).anyMatch(s->s.strip().equals("version 17")),"Version statement in "+part.lines().findFirst().get());
        expect(ado.lines().allMatch(s->s.length()<245)&&ado.chars().allMatch(c->c<128),"Plain ado-file");
        // Stata expands the command after a one-line if a second time. A macro in the user's text would then lose its name or run.
        expect(ado.lines().map(String::strip).noneMatch(s->s.startsWith("if ")&&s.contains("macval(")&&!s.endsWith("{")),"Text of the user after a one-line if");
        // An apostrophe in quotes, as in s == "'", ends the string that Stata is reading.
        expect(ado.lines().noneMatch(s->s.contains("display")&&s.contains("macval(row)")),"The report as a string");
        expect(help.chars().allMatch(c->c<128),"Plain help file");
    }
    static void run(Path tmp)throws Exception{
        guards();falseErrors();exits();ignoring(tmp);edits();parallel(tmp);
        table();release();
    }
}
