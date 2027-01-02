package doai;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/** Offline tests. Never open an editor, inspect a dataset or contact an AI provider. */
public final class Tests {
    static int n;
    static Library db;
    static void expect(boolean value,String label){n++;if(!value)throw new AssertionError(label);}
    static void equal(Object actual,Object expected){expect(Objects.equals(actual,expected),"Expected "+expected+"  got "+actual);}
    static Document draft(String code){return Document.draft("scratch","Practice",code,code.length(),code.length());}
    static List<Finding> result(String code){
        List<Finding> rows=Checks.analyze(db,code);
        for(Finding f:rows)expect(f.start>=0&&f.end>=f.start&&f.end<=code.length()&&draft(code).line(f.start)==f.line,"Location "+f);
        return rows;
    }
    static void check(String code,String... expected){
        var rows=result(code);
        var actual=rows.stream().map(f->f.code).collect(Collectors.toList());
        expect(actual.equals(Arrays.asList(expected)),code+" expected "+Arrays.asList(expected)+" actual "+rows);
    }
    static void guess(String code,String answer){equal(Predict.get(db,draft(code)),answer);}
    static void placement(){
        java.awt.Dimension size=new java.awt.Dimension(400,640);
        var screen=new java.awt.Rectangle(0,0,1500,900);
        equal(Dock.floatLocation(new java.awt.Rectangle(100,20,700,730),screen,size),new java.awt.Point(807,56));
        equal(Dock.floatLocation(new java.awt.Rectangle(530,0,740,820),screen,size),new java.awt.Point(123,36));
        equal(Dock.floatLocation(new java.awt.Rectangle(20,350,1450,450),screen,size),new java.awt.Point(1100,260));
        var other=new java.awt.Rectangle(-1500,-900,1500,860);
        equal(Dock.floatLocation(new java.awt.Rectangle(-920,-850,820,700),other,size),new java.awt.Point(-1327,-814));
        equal(Dock.floatLocation(new java.awt.Rectangle(-1490,-900,500,820),other,size),new java.awt.Point(-983,-864));
        equal(Dock.floatLocation(new java.awt.Rectangle(-1490,-500,1490,440),other,size),new java.awt.Point(-400,-680));
        equal(ChecksPane.listHeight(238,1),54);
        equal(ChecksPane.listHeight(238,2),92);
        equal(ChecksPane.listHeight(238,30),114);
        equal(ChecksPane.listHeight(108,1),54);
        equal(Dock.typingRoom(true,27),54);
        equal(Dock.typingRoom(false,27),0);
        // The longer label technically fits at 382 px but leaves only 14 px for typing.
        equal(Dock.badgeWidth(true,27,382,368,100),100);
        equal(Dock.badgeWidth(false,27,382,368,100),368);
        equal(Dock.badgeWidth(false,27,367,368,100),100);
        equal(Dock.badgeWidth(true,27,422,368,100),368);
        equal(Dock.badgeWidth(true,27,421,368,100),100);
        equal(Dock.badgeWidth(true,27,154,368,100),100);
        equal(Dock.badgeWidth(true,27,153,368,100),0);
        equal(Dock.badgeWidth(true,27,-5,368,100),0);
        equal(Dock.badgeWidth(false,27,367,368,0),0);
        equal(Dock.badgeWidth(false,27,368,368,0),368);
        for(int h:new int[]{14,18,22,27,32,48,56}){
            boolean fits=true;
            for(int space=0;space<=25*h;space++){
                int width=Dock.badgeWidth(true,h,space,14*h,4*h);
                if(width!=(space>=16*h?14*h:space>=6*h?4*h:0))fits=false;
            }
            expect(fits,"typing space at line height "+h);
        }
        equal(Dock.layout(0,0,1.75,"auto"),null);
        for(String mode:List.of("auto","side","bottom","strip")){
            var l=Dock.layout(1200,1255,1.75,mode);
            expect(l!=null&&!l.bar.intersects(l.code),"reserved editor area "+mode);
            equal(l.bar.union(l.code),new java.awt.Rectangle(0,0,1200,1255));
        }
    }
    static void core()throws Exception{
        String example="doai stop\r\ndoai\r\n\r\nforval x = 1 2 3{\r\n\tdi as tex \"y =  `x'\"\r\n}\r\n";
        check(example,"FORLIST","DSTYLE");
        var rows=result(example);Finding first=rows.get(0),second=rows.get(1);
        equal(first.line,4);equal(second.line,5);equal(example.substring(first.start,first.end),"1 2 3");
        equal(example.substring(second.start,second.end),"tex");equal(first.fix,"forvalues x = 1/3 {");
        equal(Finding.nextLine(rows,4,false),5);equal(Finding.nextLine(rows,4,true),5);
        equal(Finding.nextLine(rows,5,false),4);equal(Finding.nextLine(rows,5,true),4);
        for(String range:List.of("1/3","1(2)9","1 3 to 9","1 3 : 9","1 / 3","-2(.5)3","`first'/`last'"))
            check("forval x = "+range+" {\n    di as text \"y = `x'\"\n}");
        check("foreach x in 1 2 3 {\n    di as txt \"y = `x'\"\n}");
        check("frame `work' {\n  forval d=1/3 {\n    count\n  }\n}");
        check("frame draft {\ncount if id=1\n}","EQ");
        check("frame draft {\ncount","OPEN");
        check("frame draft: count if id=1","EQ");
        check("frame draft {\nreplace code=. if code<0\n}\nreplace code=.b if code==-7");
        check("gen x == 1\nforval x in 1233\nbros","ASSIGN","FORIN","TYPO");
        check("sysuse auto, clearprice >= 10000\ncount if expensive = 1","LOADOPT","EQ");
        check("sysuse auto, clear\ngenerate byte expensive = price >= 10000\ncount if expensive = 1","MISS","EQ");
        check("sysuse auto, clear\ngenerate byte expensive = price >= 10000 if !missing(price)\ncount if expensive == 1");
        check("gen x = 1\ngen x = 2","DUPVAR");
        check("gen x = 1\ndrop x\ngenerate x=2");
        check("quietly bysort i: gen x = _n == 1\nreplace x = 0 if a = 2","EQ");
        check("preserve\npreserve","PRESERVE");
        check("merge m:m id using other","MERGE");
        check("merge 1:1 id","USING");
        check("merge 1:1 id using a\nmerge m:1 id using b","MERGEVAR");
        check("merge 1:1 id using a\ndrop _merge\nmerge 1:1 id using b");
        check("summarize x, detail meanonly","SUMOPT");
        check("regress price mpg, vce(robust) robust","VCE");
        check("regress price mpg, vce(cluster make)");
        check("reshape wide y, j(year)","RESHAPE");
        check("duplicates drop id, force","DUP");
        check("gen z = 1 + (age","PAIR");
        check("local y = 3\ndisplay `y","MACRO");
        check("program define mydemo\n display 1","END");
        check("program define mydemo\n display 1\nend\nmydemo");
        check("if 1 {","OPEN");check("}","CLOSE");check("display \"unclosed","QUOTE");
        check("gen x = 1 ///\n + 3 // if x = 1");
        check("/* nested /* if x = 1 */ ignored */\n* gen x == 3\ndisplay \"quoted if a = 1\" // if x = 1");
        check("display `\"quoted `\"if x = 1\"'\"'");
        check("/* broken","COMMENT");check("display 1 ///","CONT");
        check("#delimit ;\n count if\n x = 1; gen y == 2;\n#delimit cr\n","EQ","ASSIGN");
        check("#delimit;\n global tests \"foreign\n reg4 reg5\n alpha beta; item\" ;\n# delimit cr\ncount if age = 1","EQ");
        check("# delimit ;\nforeach i in 1 2 3 {;\n di as text `i';\n};\n#delimit cr");
        check("#delimit;\n * note about\n gen x == 1;\n count if age == 12;\n#delimit cr");
        check("#delimit;\n global a `\"text\nmore ; text\"';\n#delimit cr");
        check("program define example\nversion 7\nif 1 { local a = 3 }\nend");
        check("version 8\nif 1 { local a = 3 }","INLINE");
        check("program define example\nversion 7\nif 1 { local a = 3 }\nend\nif 1 { local a = 4 }","INLINE");
        check("mata:\n y = ({\nend\ncount if x = 1","LANG","EQ");
        check("input str5 name age\n\"Ada\" 32\nend","LANG");
        check("count if !missing(age) & age >= 18\ncount if age >= 18 & age < .");
        check("count if age > 10","MISS");check("keep if name == \"Björk\"");
        check("foreach v of varlist x y {\n    summarize `v'\n}");
        check("forval x = 1 2 3{\r\ndi as tex \"x\"\r\n}\r\n","FORLIST","DSTYLE");
        check("forvalues i = 1 {\n}\n","FORRANGE");
        check("foreach i of names x y {\n}\n","EACHTYPE");
        check("sum price, detial","OPTSPELL");check("reg price mpg, vce","OPTARG");
        check("sum price, detail");check("sum price, d");check("reg price mpg, robust");
        check("gen a = 3\nreplace a=age \ncount if a == 20");
        String accented="* Café 日本 🖋\r\ncount if x = 1\r\n";
        var unicode=result(accented).get(0);equal(unicode.line,2);equal(accented.substring(unicode.start,unicode.end),"x = 1");
        for(int i=0;i<=accented.length();i++)if(i==0||!Character.isHighSurrogate(accented.charAt(i-1))){
            int bytes=accented.substring(0,i).getBytes(StandardCharsets.UTF_8).length;
            equal(Document.utf8(accented,0,i),bytes);equal(Document.charAtByte(accented,bytes),i);
        }
        equal(Document.charAtByte("é",1),-1);
        guess("sysuse auto, clear\n","describe");guess("gen byte adult = age >= 18\n","tabulate adult, missing");
        guess("generate income = 2\n","summarize income");guess("gen total_t = 1\nsum tot","al_t");
        guess("summ","arize ");guess("sum price, det","ail");guess("reg price mpg, vc","e(");
        guess("merge m:1 id using a, generate(code)\n","tabulate code, missing");
        guess("foreach v of varlist x y {\n    ","summarize `v'");
        guess("describe\n* comment\n","summarize");guess("// summ","");guess("sysuse auto ///\n","");
        equal(Predict.safe(draft(""),"exit"),"");equal(Predict.safe(draft(""),"display 1\nclear"),"");
        equal(Predict.safe(draft("count if")," x == 1")," x == 1");
        equal(Predict.safe(draft("something").at(1,4),"else"),"");
        equal(Predict.safe(draft(""),"sh\u202E"),"");
        equal(Json.parse(Json.encode(Json.dict("key","\\é🙂\n\"","array",List.of(true,"abc")))),
            Json.dict("key","\\é🙂\n\"","array",List.of(true,"abc")));
        expect(db.typo("bros").equals("browse"),"browse alias");
        expect(db.community.size()>=5000,"bundled catalogue");
        expect(db.search("regress",6).get(0).equals("regress"),"exact match first");
        expect(db.describe("forval").syntax.contains("1/3"),"forvalues help");
    }
    static void logic(Path root)throws Exception{
        String eighty="é".repeat(80);
        check("label variable start \""+eighty+" \"");
        check("label variable start \""+eighty+"α\"","LABEL80");
        check("lab var end \""+"日".repeat(79)+"🚋\"");
        check("lab var end \""+"日".repeat(79)+"🚋x\"","LABEL80");
        check("global path \"C:/Users/sample/reports\"","USERPATH");
        check("local path \"data/a.dta\"");
        check("replace name=\"CafÃ©\" if id==3","ENCODING");
        check("keep if name==\"Café\" // CafÃ©");
        check("replace type=3 if region==8 | region==8","DUPTEST");
        check("replace type=3 if region==8 | region==83");
        check("replace group=\"a\" if inlist(zone,1,2,3)\nreplace group=\"b\" if inlist(zone,3,4) == 1","OVERLAP");
        check("replace group=\"a\" if inlist(zone,1,2,3)\nreplace group=\"a\" if inlist(zone,3,4)");
        check("replace group=2 if inlist(zone,1,2,3)\nreplace group=3 if inlist(zone,4,5)");
        check("replace group=2 if inlist(zone,1,2,3)\ndrop if zone==3\nreplace group=3 if inlist(zone,3,4)");
        check("gen duration=hours + minutes/60\nreplace duration=minutes if missing(hours)","UNITS");
        check("gen duration=hours + minutes/60\nreplace duration=minutes/60 if missing(hours)");
        check("replace state=. if state==9\ngen yes=(state==1)&state!=.\ngen no=(state==2)&state!=.","ZEROFLAG","ZEROFLAG");
        check("replace state=. if state==9\ngen yes=state==1 if !missing(state)");
        check("replace total=new if new>=total & new!=.","FALLBACK");
        check("replace total=new if new>=total & !missing(total,new)");
        check("gen days=weeks*7 + hours/24 if hours>0 & hours<.","WHOLE");
        check("gen days=weeks*7 + hours/24 if hours>=0 & hours<.");
        check("gen price=first*m/4 + second*(4-m)/4","WEIGHT0");
        check("gen price=first*m/4 + second*(4-n)/4");
        check("gen pct=report\nreplace pct=. if report==-9\nreplace pct=a/b if pct==.","SCALE");
        check("gen pct=report\nreplace pct=a/b*100 if pct==.");
        check("gen pct=share*100/count\nreplace pct=. if !inrange(pct,0,100)","BOUNDARY");
        check("gen pct=round(share*100/count,0.01)\nreplace pct=. if !inrange(pct,0,100)");
        check("replace cost=x+y if x>=0 & y>=0","OVERWRITE");
        check("replace cost=x+y if x>=0 & y>=0 & !missing(x,y)");
        check("gen total=x+y if x>=0 & y>=0");
        check("replace cost=x+y if cost==. & x>=0 & y>=0");
        check("count if age>=20 & height>=120","MISS");
        check("merge 1:1 id using a\ndrop _m\nmerge 1:1 id using b");
        Path sample=Files.createDirectories(root.resolve("example"));
        Path nested=Files.createDirectories(sample.resolve("ado/z"));
        Files.writeString(nested.resolve("zxexample.ado"),"program define zxexample\nend\n");
        Path source=Files.writeString(sample.resolve("test.do"),"ssc install zxexample\nzxexample\nzxexample\n");
        var items=Checks.analyze(db,Document.file(source));
        equal(items.size(),1);equal(items.get(0).code,"BUNDLED");
        CommandTests.lookupReport(root,Document.file(source),items,"zxexample");
        var engine=new Checks.Engine();
        var before=engine.check(db,draft("replace x=1 if inlist(k,1,2)\nreplace x=2 if inlist(k,2,3)"));
        equal(before.get(0).code,"OVERLAP");
        equal(engine.check(db,draft("replace x=2 if inlist(k,2,3)")).size(),0);
        var added=engine.check(db,draft("\n\nreplace x=1 if inlist(k,1,2)\nreplace x=2 if inlist(k,2,3)"));
        equal(added.get(0).line,4);
    }
    static void tutorial()throws Exception{
        try(var in=Tests.class.getResourceAsStream("/doai_practice.do")){
            expect(in!=null,"Tutorial is included in the JAR");
            String tutorial=new String(in.readAllBytes(),StandardCharsets.UTF_8).replace("\r\n","\n");
            equal(tutorial,Files.readString(Path.of("files","doai_practice.do")).replace("\r\n","\n"));
            expect(tutorial.lines().noneMatch(s->s.stripLeading().matches("(?i)frames?\\b.*")),"Tutorial does not require frames");
            expect(tutorial.contains("\npreserve\nclear\nset obs 12\n"),"Preserve before replacing data");
            expect(tutorial.indexOf("\nrestore\n")>tutorial.indexOf("Checks passed for"),"Restore after the last computed result");
            expect(tutorial.contains("\ntempname price_puzzle\nprogram define `price_puzzle'\n    version 17\n"),"Give the exercise a temporary program name");
            expect(tutorial.contains("    count if expensive = 1\nend\nprogram drop `price_puzzle'\n"),"Drop the exercise before the worked examples");
            equal(tutorial.split("`price_puzzle'",-1).length,3); // Definition and cleanup, never a call.
            var rows=result(tutorial);
            equal(rows.size(),2);equal(rows.get(0).line,8);equal(rows.get(1).line,10);
            equal(rows.get(0).code,"MISS");equal(rows.get(0).level,Finding.Level.WARNING);
            equal(rows.get(1).code,"EQ");equal(rows.get(1).level,Finding.Level.ERROR);
            int cursor=tutorial.indexOf("    \n    count")+4;
            expect(cursor>=4,"Tutorial insertion point");
            equal(Predict.get(db,draft(tutorial).at(cursor,cursor)),"tabulate expensive, missing");
            String fixed=tutorial.replace("price >= 10000\n","price >= 10000 if !missing(price)\n")
                .replace("count if expensive = 1","count if expensive == 1");
            check(fixed);
            String switched=tutorial.replace("replace days = .d if days == -7\nreplace days = .  if days < 0",
                "replace days = .  if days < 0\nreplace days = .d if days == -7");
            expect(result(switched).stream().anyMatch(f->f.code.equals("CODEORDER")),"Order exercise");
        }
    }
    private static long clock=1_700_000_000_000L;
    /** Two texts of the same length, written in the same tick of the clock, look like one file. So each one gets a time of its own. */
    static void rewrite(Path file,String text)throws Exception{
        Files.setLastModifiedTime(Files.writeString(file,text),java.nio.file.attribute.FileTime.fromMillis(clock+=1000));
    }
    static void batch(Path tmp)throws Exception{
        Path project=Files.createDirectory(tmp.resolve("project"));
        Path child=Files.createDirectory(project.resolve("sub folder"));
        Path file=Files.writeString(child.resolve("run, two.do"),"gen x == 1\ncount if x = 1");
        Files.writeString(project.resolve("=1+1.do"),"gen x = 1\ncount if age > 0");
        Files.writeString(project.resolve("unused.dta"),"count if x = 3");
        Files.writeString(project.resolve("notes.md"),"gen x == 3");
        Files.writeString(project.resolve("clean.ADO"),"display 1");
        Files.writeString(Files.createDirectory(project.resolve(".git")).resolve("ignore.do"),"gen x == 3");
        Files.writeString(project.resolve("bad.do"),"abc\0xyz");
        Files.write(project.resolve("invalid.ado"),new byte[]{-1});
        Path output=tmp.resolve("run results.csv");
        Scan scan=new Scan(project,output,null,db);
        scan.run();
        equal(scan.files,3L);equal(scan.lines,5L);equal(scan.skipped,2L);
        equal(scan.findings,3L);equal(scan.errors,2L);equal(scan.warnings,1L);
        String csv=Files.readString(output);
        expect(csv.contains("\"sub folder/run, two.do\"")&&csv.contains("\"'=1+1.do\"")&&!csv.contains("ignored"),"CSV quoting");
        expect(!csv.contains("ignore.do")&&!csv.contains("unused.dta")&&!csv.contains("notes.md"),"filtered extensions");
        equal(Files.readAllLines(output).size(),6);
        expect(Files.readString(file).startsWith("gen x == 1"),"unchanged");
        try{new Scan(project,output,null,db).run();throw new AssertionError("Overwrite");}catch(java.io.IOException expected){n++;}
        equal(Files.readString(output),csv);
        Path report=tmp.resolve("cancelled.csv");
        try{new Scan(project,report,tmp.resolve("absent"),db).run();throw new AssertionError("Stopped check");}catch(java.io.IOException expected){n++;}
        expect(!Files.exists(report),"no partial report");
        try{new Scan(project,tmp.resolve("bad.txt"),null,db).run();throw new AssertionError("Extension");}catch(java.io.IOException expected){n++;}
        Scan one=new Scan(file,null,null,db);String reportOne=one.run();equal(one.errors,2L);equal(one.files,1L);
        expect(reportOne.contains("1 file checked")&&reportOne.contains("2 errors,"),reportOne);
        Path single=tmp.resolve("one-line.do");
        Files.writeString(single,"count if amount = 4");
        String singleReport=new Scan(single,null,null,db).run();
        expect(singleReport.contains("1 file checked  |  1 line  |  0 skipped"),singleReport);
        expect(singleReport.contains("1 error, 0 warnings, 0 notes"),singleReport);
        equal(Finding.summary(0,1,1),"0 errors, 1 warning, 1 note");
    }
    static void bench(Library lib,int size,boolean assignments){
        StringBuilder b=new StringBuilder(32*size);
        for(int i=0;i<size;i++)b.append(assignments?"gen x"+i+" = id + "+i:"count if id == "+i).append('\n');
        String head=b.toString();
        Checks.Engine e=new Checks.Engine();
        double[] ms=new double[27];
        for(int i=0;i<ms.length;i++){
            long start=System.nanoTime();
            Document d=draft(head+"count if foreign = "+i);
            List<Finding> f=e.check(lib,d);
            ms[i]=(System.nanoTime()-start)*1e-6;
            expect(f.size()==1&&f.get(0).line==size+1&&f.get(0).code.equals("EQ"),"benchmark full file "+f.size());
        }
        double[] times=Arrays.copyOfRange(ms,6,ms.length);Arrays.sort(times);
        System.out.printf(Locale.ROOT,"%s %,d lines   first %.2f ms   warm median %.2f ms   p95 %.2f ms%n",
            assignments?"generate":"count",size+1,ms[0],times[10],times[19]);
    }
    interface Group{void run()throws Exception;}
    /** Each group works by itself, so tools/Quick.java can run them at the same time. */
    static Map<String,Group> groups(Path root){
        Map<String,Group> all=new LinkedHashMap<>();
        all.put("placement",Tests::placement);all.put("core",Tests::core);all.put("logic",()->logic(root));
        all.put("commands",()->CommandTests.run(root));all.put("tutorial",Tests::tutorial);all.put("batch",()->batch(root));
        all.put("panel",PanelLayoutTests::run);
        all.put("project",()->ProjectTests.run(root));all.put("agent",()->AgentTests.run(root));
        all.put("reply",ReplyTests::run);all.put("release",()->ReleaseTests.run(root));
        all.put("types",TypePatternTests::run);all.put("delimiters",DelimiterTests::run);
        all.put("copies",CopyStorageTests::run);all.put("cohorts",CohortTests::run);
        return all;
    }
    static Set<String> names(){return groups(Path.of(".")).keySet();}
    /** The arguments may name the groups to run, such as only=core. Without a name all of them run. */
    public static void main(String[] args)throws Exception{
        Set<String> only=new HashSet<>();
        for(String a:args)if(a.startsWith("only="))only.add(a.substring(5));
        if(!names().containsAll(only))throw new IllegalArgumentException("Choose from these test groups: "+String.join(" ",names()));
        Path root=Files.createTempDirectory("doai-offline-");
        try{
            Path demo=root.resolve("summarize.sthlp"),reg=root.resolve("regress.sthlp");
            Files.writeString(demo,"{synopt:{opt d:etail}}more{p_end}\n{synopt:{opt mean:only}}mean{p_end}");
            Files.writeString(reg,"{synopt:{opt vce(vcetype)}}variance{p_end}");
            db=new Library(List.of(root),"17");
            for(var group:groups(root).entrySet())if(only.isEmpty()||only.contains(group.getKey()))group.getValue().run();
            if(List.of(args).contains("history"))AgentTests.history(root);
            if(List.of(args).contains("bench")){
                bench(db,1000,false);bench(db,10000,false);bench(db,10000,true);
            }
            expect(Checks.failed.get()==0,"Internal errors after the selected groups and benchmarks "+Checks.failed.get());
            System.out.println("DoAI tests passed    "+n+" assertions"+(only.isEmpty()?"":"    "+String.join(" ",only)));
        }finally{
            try(var walk=Files.walk(root)){
                for(Path p:walk.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.deleteIfExists(p);
            }
        }
    }
}
