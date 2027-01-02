package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static doai.Tests.*;
import static doai.Finding.Level.*;

/** The command checker must work without a running Stata or an AI account. */
final class CommandTests {
    private static Finding mark(String code,String rule,Finding.Level level,String exact,int line,String fix){
        List<Finding> rows=result(code);
        expect(rows.size()==1,"Single diagnostic for "+code+"  got "+rows);
        Finding f=rows.get(0);
        equal(f.code,rule);equal(f.level,level);equal(f.line,line);
        equal(code.substring(f.start,f.end),exact);equal(f.fix,fix);
        List<Ink.Mark> plan=Ink.plan(draft(code),rows);
        equal(plan.size(),1);
        Ink.Mark mark=plan.get(0);
        equal(mark.lo,code.substring(0,f.start).getBytes(StandardCharsets.UTF_8).length);
        equal(mark.hi,code.substring(0,f.end).getBytes(StandardCharsets.UTF_8).length);
        return f;
    }
    /** A lookup is a separate command, never a replacement for the program name. */
    private static void lookup(String code,String word){
        Finding f=mark(code,"UNKNOWN",WARNING,word,1,"");
        expect(f.detail.contains("program list "+word+" separately")&&f.detail.contains("which "+word+" "),f.detail);
    }
    private static String report(Path dir,Document document,List<Finding> rows,String name)throws Exception{
        Path reply=dir.resolve("lookup-"+name+".txt");
        ByteArrayOutputStream message=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(message)){
            for(String field:List.of("doai/3","check","","","",reply.toString(),dir.toString(),"19","","","","","",""))
                out.writeUTF(field);
        }
        Main.Request request=new Main.Request(new DataInputStream(new ByteArrayInputStream(message.toByteArray())));
        request.result(document,rows,0,false,1);
        return Files.readString(reply);
    }
    static void lookupReport(Path dir,Document document,List<Finding> rows,String command)throws Exception{
        String answer=report(dir,document,rows,command);
        expect(answer.contains("program list "+command+" separately")&&answer.contains("which "+command+" ")
               &&!answer.contains("Suggestion"),answer);
        equal(rows.get(0).fix,"");
    }
    private static void prefixContext(){
        // An error caught by capture leaves the next line reachable.
        String comparison="count if parcels = 2";
        for(String bad:List.of("Exit","Exi")){
            String code="capture "+bad+"\n"+comparison;
            var rows=result(code);
            equal(rows.size(),2);
            Finding first=rows.get(0),next=rows.get(1);
            equal(first.code,"TYPO");equal(first.line,1);equal(first.level,WARNING);
            equal(code.substring(first.start,first.end),bad);
            equal(first.fix,bad.toLowerCase(Locale.ROOT));
            expect(!first.detail.contains("Stata stops"),"The error is caught");
            equal(next.code,"EQ");equal(next.line,2);equal(next.fix,"parcels == 2");
        }
        check("exi\n"+comparison,"EXIT");
        check("program define qzroute\nexit\nend\n"+comparison,"EQ");
        check("program define Exit\nend\nExit\n"+comparison,"EQ");

        // All three spellings of noisily leave capture in effect.
        String test="assert !missing(parcels)",flag="gen byte large = parcels > 6";
        for(String prefix:List.of("n cap ","no cap ","noi cap ","noisily: capture ")){
            mark(prefix+test+"\n"+flag,"MISS",WARNING,"parcels > 6",2,"parcels > 6 if !missing(parcels)");
        }
        check("no "+test+"\n"+flag);
        check("no cap "+test+"\nif _rc exit\n"+flag);
        check("byso cap batch: "+test+"\n"+flag);

        // The prefix has to start at a command boundary. Keep changes in the right frame.
        for(String group:List.of("timeframe","timeslot","frame")){
            check("bysort "+group+" batch: gen summ = _n\nsumm summ");
        }
        check("byso timeframe batch: "+test+"\n"+flag);
        for(String prefix:List.of("frame aux: ","frame\taux: ","quietly:frame\taux: ")){
            mark(prefix+"gen summ = _n\nsumm summ","REPEAT",WARNING,"summ",2,"");
            check(prefix+test+"\n"+flag,"MISS");
        }
    }
    static void run(Path tmp)throws Exception{
        Library real=db;
        try{
            // Stable catalogue for tests even if a package with a toy name appears later.
            db=new Library(List.of(),"17",Map.of("forms",List.of("est","ren","pr","su","reg","li","clonevar","xtreg","pv"),
                "packages",Map.of("exttoy",List.of("external example"))));
            prefixContext();
            String mask="version 17\ngen byte good = regexm(area,\"^[A-D]{2}[0-9]{3}$\")";
            String detail=report(tmp,draft(mask),result(mask),"legacy-mask");
            expect(detail.contains("[A-D][A-D]")&&detail.contains("[0-9][0-9][0-9]"),detail);
            String solo="count if fee = 3";
            String shortReport=report(tmp,draft(solo),result(solo),"single");
            expect(shortReport.contains("1 line  |  1 error, 0 warnings, 0 notes"),shortReport);
            Finding b=mark("br br","REPEAT",WARNING,"br",1,"");
            equal(b.start,3);expect(b.detail.contains("variable"),"Explain ambiguous varlist");
            // A word in a varlist can name or abbreviate a field. Preserve the outcome and explicit selection.
            mark("sysuse auto, clear\nbr br","REPEAT",WARNING,"br",2,"");
            mark("summ summ price","REPEAT",WARNING,"summ",1,"");
            mark("reg reg price mpg","REPEAT",WARNING,"reg",1,"");
            mark("  quietly: reg   reg   price mpg, robust // error","REPEAT",WARNING,"reg",1,"");
            mark("bysort id: qui summ summ price, detail","REPEAT",WARNING,"summ",1,"");
            String made="clear\nset obs 6\ngen double net = 7*_n\ngen int fee = 4*_n\n";
            Finding absent=mark(made+"quietly summ summ, meanonly","REPEAT",WARNING,"summ",5,"");
            expect(absent.detail.toLowerCase(Locale.ROOT).contains("abbrev"),absent.detail);
            mark(made+"quietly summ summ net, meanonly","REPEAT",WARNING,"summ",5,"quietly summ net, meanonly");
            check(made+"quietly summ net, meanonly");
            mark("qui qui summ price","REPEAT",WARNING,"qui",1,"");
            mark("noisily: noisily: count","REPEAT",WARNING,"noisily",1,"");
            mark("cap cap drop term","REPEAT",WARNING,"cap",1,"");
            mark("list list price","REPEAT",WARNING,"list",1,"");
            mark("drop drop price","REPEAT",WARNING,"drop",1,"");
            mark("tab tab, missing","REPEAT",WARNING,"tab",1,"");
            mark("xtreg xtreg price mpg","REPEAT",WARNING,"xtreg",1,"");
            mark("gen gen","REPEAT",WARNING,"gen",1,"");
            mark("est est store m1","REPEAT",ERROR,"est",1,"");
            mark("merge merge 1:1 id using data","REPEAT",ERROR,"merge",1,"");
            mark("append append using data","REPEAT",ERROR,"append",1,"");
            mark("reshape reshape wide x, i(id) j(year)","REPEAT",ERROR,"reshape",1,"");
            mark("forval forval j=1/3 {\n di `j'\n}","REPEAT",ERROR,"forval",1,"");
            mark("foreach foreach x of varlist a b {\n summ `x'\n}","REPEAT",ERROR,"foreach",1,"");
            mark("gen gen x = 1","REPEAT",ERROR,"gen",1,"gen x = 1");
            mark("gen generate long id = _n","REPEAT",ERROR,"generate",1,"gen long id = _n");
            mark("generate gen double q=price/1000","REPEAT",ERROR,"gen",1,"generate double q=price/1000");
            mark("replace replace price=2","REPEAT",ERROR,"replace",1,"replace price=2");
            mark("egen egen avg=mean(price)","REPEAT",ERROR,"egen",1,"egen avg=mean(price)");
            mark("clonevar clonevar price2 = price","REPEAT",ERROR,"clonevar",1,"clonevar price2 = price");
            mark("count count if age == 1","REPEAT",ERROR,"count",1,"count if age == 1");
            mark("* Café 雪 🖋\r\n\tqui\tbr\tbr","REPEAT",WARNING,"br",2,"");
            mark("br ///\r\n  br","REPEAT",WARNING,"br",2,"");
            mark("br /* skip */ br","REPEAT",WARNING,"br",1,"");
            mark("gen gen str8 note = \"OK\"","REPEAT",ERROR,"gen",1,"");
            mark("br br if city == \"Lima\"","REPEAT",WARNING,"br",1,"");
            mark("#delimit ;\nlist id; br br; summ price;\n#delimit cr","REPEAT",WARNING,"br",2,"");
            mark("capture noisily gen gen byte flag=1","REPEAT",ERROR,"gen",1,"capture noisily gen byte flag=1");
            for(String code:List.of("br","browse price","br\nbr","br brand","br br*","br br_id","br br2",
                    "br br.thing","reg regional mpg","summ summer price","summ price summ","gen gen = 1",
                    "g g=1","gen g=2","gen gen=price+1","gen gen=price==0","gen str10 gen = \"gen\"",
                    "gen gen2 = 1","replace replace=2","egen egen=mean(x)","clonevar clonevar = price",
                    "local local x","loc loc br br","global global x","label variable label \"label\"","rename rename x",
                    "by by: count","bysort bysort: count","foreach foreach in 1 2 {\n di `foreach'\n}",
                    "forval forval=1/3 {\n di `forval'\n}","di \"reg reg\"","di `\"br br\"'","* br br\n// br br\n/* br br */",
                    "gen br=1\nbr br","qui gen byte br=1\nsumm price\nbr br","gen reg=10\nreg reg price mpg",
                    "egen summ = mean(price)\nsumm summ price","rename x br\nbr br","ren x br\nbr br",
                    "clonevar br = price\nbr br","predict br, xb\nbr br","encode x, gen(br)\nbr br",
                    "gen br=1\npreserve\nclear\nrestore\nbr br","gen br=1\ndrop if x==0\nbr br",
                    "gen br=1\nkeep br price\nbr br","gen br=1\nbr br\nbr br",
                    "gen br=1\nbr br if x == 1","pr def zq\n di 1\nend\nzq",
                    "prog def zzq\n zzq\nend\nzzq","program define main\n zzq\nend\nprogram define zzq\nend",
                    "program zzq\n di 1\nend\nzzq","which zzq","cap which zzq","local cmd zzq\n`cmd' x",
                    "global cmd zzq\n$cmd x","di \"zzq\"","* zzq\n// zzq\n/* zzq */","summ ///\n zzq",
                    "mata: zzq()","python: zzq()","gen id=1\nbys id: summ x","qui reg price mpg\nest store m1"))
                check(code);
            check("forval forval = 1/2 {\n di `forval'\n}");
            check("foreach foreach of varlist one two {\n di `foreach'\n}");
            check("input byte br\n1\nend\nbr br","LANG");
            check("input str9 name\n\"br br\"\nend","LANG");
            check("mata:\n zzq\n br br\nend","LANG");
            check("python:\n zzq\n br br\nend","LANG");
            check("gen br=1\ndrop br\nbr br","REPEAT");
            check("gen br=1\nrename br item\nbr br","REPEAT");
            check("gen br=1\nsysuse auto, clear\nbr br","REPEAT");
            check("gen br=1\nclear\nbr br","REPEAT");
            check("gen br=1\nkeep price\nbr br","REPEAT");
            check("gen br=1\nframe other: br br","REPEAT");
            check("br br\nbr br\nbr br","REPEAT","REPEAT","REPEAT");
            check("br br\ncount if x = 1\nsumm summ price","REPEAT","EQ","REPEAT");
            for(String word:List.of("z","zq","zzq","zztunknown","NoSuchThing","doesnotexist","zzq_123","_zzqxyz")){
                lookup(word+" price",word);
                check(word+"\n"+word,"UNKNOWN","UNKNOWN");
            }
            lookup("by region: qui zzq x","zzq");
            lookup("by capital: zzq","zzq");
            lookup("capt noi zzq","zzq");
            lookup("quietly: zzq","zzq");
            lookup("frame test: zzq","zzq");
            lookup("version 17: zzq","zzq");
            lookup("bysor id: zzq","zzq");
            mark("bros","TYPO",WARNING,"bros",1,"browse");
            mark("sumarize price","TYPO",WARNING,"sumarize",1,"summarize");
            mark("regresz price","TYPO",WARNING,"regresz",1,"regress");
            check("sumarize x\nsumarize y","TYPO","TYPO");
            check("exttoy x\nexttoy y","SSC");
            lookupReport(tmp,draft("exttoy x"),result("exttoy x"),"exttoy");
            lookupReport(tmp,draft("qui zzq price"),result("qui zzq price"),"zzq");
            check("zzq\nprogram define zzq\nend\nzzq","UNKNOWN");
            check("cap zzq\nzzq","UNKNOWN","UNKNOWN");
            check("program define outer\n zzq\nend\nzzq","UNKNOWN","UNKNOWN");
            check("program define outer\n zzq\nend\nprogram define zzq\nend\nzzq");
            check("program define zzq\nend\nprogram drop zzq\nzzq","UNKNOWN");
            check("program define zzq\nend\ncapture program drop zzq\nzzq","UNKNOWN");
            check("pr def zzq\nend\nzzq\npr drop _all\nzzq","UNKNOWN");
            check("#delimit ;\nzzq;zzq;\n#delimit cr","UNKNOWN","UNKNOWN");
            check("doai stop\ndoai\nbr br\ngen gen x = 1\nsumm summ price\nreg reg price mpg\nbros\nzzq\nzzq",
                "REPEAT","REPEAT","REPEAT","REPEAT","TYPO","UNKNOWN","UNKNOWN");

            // Memoized lexical work must be independent of earlier definitions.
            Checks.Engine engine=new Checks.Engine();
            for(int i=0;i<3;i++){
                equal(engine.check(db,draft("br br")).size(),1);
                equal(engine.check(db,draft("gen br = 1\nbr br")).size(),0);
                equal(engine.check(db,draft("gen br = 1\nbr br\ndrop br\nbr br")).get(0).line,4);
                equal(engine.check(db,draft("zzq")).get(0).code,"UNKNOWN");
                equal(engine.check(db,draft("program define zzq\nend\nzzq")).size(),0);
                equal(engine.check(db,draft("zzq\nzzq")).size(),2);
                equal(engine.check(db,draft("br")).size(),0);
            }
            for(String code:List.of("zzq","sumarize","br br","exttoy")){
                Document d=draft(code);var rows=Checks.analyze(db,d);
                equal(Panel.whileTyping(d,rows).size(),0);
                equal(Panel.whileTyping(d.at(0,0),rows),rows);
                equal(Panel.whileTyping(d.at(0,d.end),rows),rows);
                equal(Panel.whileTyping(draft(code+" "),rows),rows);
            }
            Document d=draft("zzq\ngen x == 1\nzzq");
            var all=Checks.analyze(db,d);var shown=Panel.whileTyping(d,all);
            equal(shown.size(),2);equal(shown.get(0).line,1);equal(all.size(),3);
            List<Finding> many=Checks.analyze(db,"zzq\n".repeat(3000));
            equal(many.size(),3000);equal(many.get(many.size()-1).line,3000);
            Path dir=Files.createDirectories(tmp.resolve("command-project/ado/z"));
            Files.writeString(dir.resolve("zzq.ado"),"program zzq\nend\n");
            Path path=Files.writeString(dir.getParent().getParent().resolve("draft.do"),"zzq\nzzq\n");
            equal(Checks.analyze(db,Document.file(path)).size(),0);
            Library installed=new Library(List.of(dir),"17",Map.of());
            equal(Checks.analyze(installed,"zzq\nzzq\n").size(),0);
            Path saved=Files.writeString(dir.getParent().getParent().resolve("short.do"),"zq");
            Document file=Document.file(saved);
            equal(Panel.whileTyping(file,Checks.analyze(db,file)).size(),1);
        }finally{db=real;}
        check("br\nsumm price\nqui reg price mpg\nest store m1\nest table m1\nforval i=1/2 {\n di `i'\n}");
    }
}
