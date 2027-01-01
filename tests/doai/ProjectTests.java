package doai;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static doai.Tests.*;

/** Small independent projects. Each signal must also disappear in a corrected example. */
final class ProjectTests {
    private final Path dir,scripts,first,second,driver,book;
    private int sequence,pairs;
    private static final String KEYS="variable,source,unit,label,value,category,frequency\n";
    private ProjectTests(Path root)throws Exception{
        dir=Files.createDirectory(root.resolve("library returns"));
        scripts=Files.createDirectory(dir.resolve("scripts"));
        first=Files.writeString(scripts.resolve("prepare.do"),"");
        second=Files.writeString(scripts.resolve("measure.do"),"");
        driver=Files.writeString(scripts.resolve("run.do"),"do prepare\ndo measure\n");
        book=Files.writeString(dir.resolve("reference.csv"),KEYS+
            "discount,books,percent,\"Discount, per book\",,,\n"+
            "late,books,days,Overdue,0,None,28\n"+
            "answer,books,,Survey response,2,Declined,0\n"+
            "country,books,,Edition,3,Local,18\ncountry,books,,Edition,23,Local,11\n"+
            "oldtype,books,,Binding,1,Paperback,20\noldtype,books,,Binding,2,Hardback,12\n"+
            "newtype,orders,,Paid,1,Yes,32\nnewtype,orders,,Paid,2,No,15\n");
    }
    private String report(String a,String b,Path dict,boolean quick)throws Exception{
        Files.writeString(first,a);Files.writeString(second,b);
        Path out=dir.resolve("result "+(++sequence)+".csv");
        Scan scan=new Scan(scripts,out,null,db,null,null,dict,quick);
        scan.run();
        equal(scan.files,3L);equal(scan.skipped,0L);
        return Files.readString(out);
    }
    private void pair(String rule,String badA,String badB,String goodA,String goodB,boolean external)throws Exception{
        String needle=",\""+rule+"\",";
        Path dict=external?book:null;
        String bad=report(badA,badB,dict,false),good=report(goodA,goodB,dict,false);
        expect(bad.contains(needle),"Should find "+rule+"\n"+badA+"\n"+badB+"\n"+bad);
        expect(!good.contains(needle),"Unexpected "+rule+"\n"+goodA+"\n"+goodB+"\n"+good);
        if(external)expect(!report(badA,badB,null,false).contains(needle),rule+" needs evidence");
        pairs++;
    }
    private void local(String rule,String bad,String good)throws Exception{
        pair(rule,bad,"",good,"",false);
        expect(result(bad).stream().anyMatch(f->rule.equals(f.code)),"Live "+rule);
        expect(result(good).stream().noneMatch(f->rule.equals(f.code)),"Live control "+rule);
    }
    private void transformations()throws Exception{
        String suffix="gen str24 join_id = branch + \"_west\"\nreplace due=0 if branch==\"city_west\"\ndrop branch\nren join_id branch\n";
        local("KEYORDER",suffix,suffix.replace("if branch","if join_id"));
        local("KEYORDER",suffix,suffix.replace("drop branch","use next, clear"));
        local("KEYORDER",suffix,suffix.replace("city_west","city_east"));
        String wipe="replace ticket=. if ticket<0\nreplace ticket=.h if ticket==-17\n";
        local("CODEORDER",wipe,wipe.replace("ticket<0","ticket<0 & ticket != -17"));
        local("CODEORDER",wipe,wipe.replace("\nreplace ticket=.h","\nuse another, clear\nreplace ticket=.h"));
        local("CODEORDER",wipe,"replace ticket=.h if ticket==-17\nreplace ticket=. if ticket<0\n");
        String list="for var status condition: replace X=.f if X==-77\nfindfields, any(X<0)\nfor var `r(varlist)': replace X=. if X<0\n";
        String use="gen accepted=1 if fee==1 | (fee==-77 | fee==.f)\n";
        pair("SPECIALUSE",list,use,list.replace("condition:","condition fee:"),use,false);
        pair("SPECIALUSE",list,use,list.replace("if X<0","if X<0 & X != -77"),use,false);
        pair("SPECIALUSE",list,use,list,use.replace("fee==.f","fee==.a"),false);
        String base="bysort shop: egen double sumwt=total(copies)\ngenerate double share = copies / sumwt\n";
        String median="local mass = \"share\"\ncollapse (p50) days [pw=`mass'], by(shop)\n";
        pair("MEDWEIGHT","set type double\n"+base,median,base,median.replace("p50","mean"),false);
        pair("MEDWEIGHT",base,median,base,median.replace("\"share\"","\"copies\""),false);
        pair("MEDWEIGHT",base,median,base.replace("total(copies)","total(loans)"),median,false);
        String med2="collapse (median) cost [pweight = share]\n";
        pair("MEDWEIGHT",base+med2,"",base+"use unrelated, clear\n"+med2,"",false);
        pair("MEDWEIGHT",base+med2,"",base+"replace share=copies\n"+med2,"",false);
        pair("MEDWEIGHT",base+med2,"",base+"drop share\ngen share=sales\n"+med2,"",false);
        expect(!report(base,median,null,true).contains("MEDWEIGHT"),"quick keeps the file checks only");
        Files.writeString(driver,"do measure\ndo prepare");
        expect(!report(base,median,null,false).contains("MEDWEIGHT"),"respect reversed driver");
        Files.writeString(driver,"do \"$root/prepare.do\"\ndo \"$root/measure.do\"");
        String shares="g online = web / published\ng print = store / published\n";
        String combine="gen rate = (online * ebooks / published) + ///\n    print * hardbacks / published\n";
        String valid="gen online = web / ebooks\ngen print = store / hardbacks\n";
        pair("DOUBLEBASE",shares,combine,valid,combine,false);
        pair("DOUBLEBASE",shares,combine,shares,"gen rate=(web + store) / published",false);
        pair("DOUBLEBASE",shares,combine,shares,"gen rate=online * ebooks / published",false);
        String count="gen eligible=1 if !missing(fee)\n";
        String total="collapse (mean) a (rawsum) eligible [pw=headcount], by(shop)\n"+
            "collapse (mean) b [pw=renewals], by(shop)\nreplace b=. if eligible<10\n";
        pair("COUNTBASE",count+total,"",count+total.replace("pw=renewals","pw=headcount"),"",false);
        pair("COUNTBASE",count+total,"",count.replace("fee)","fee,renewals) & renewals>0")+total,"",false);
        pair("COUNTBASE",count+total,"",count+total.replace("b [pw=renewals], by(shop)","b [pw=renewals], by(place)"),"",false);
        pair("COUNTBASE",count+total,"",count+total.replace("replace b=.","replace a=."),"",false);
        pair("COUNTBASE",count+total,"",count+total.replace("replace b=.","replace b=7"),"",false);
        String prep="gen damaged=bad / borrowed\ngen tag=-5\nreplace tag=1 if damaged>0 & !missing(damaged)\n";
        String status="gen any_damage=100 if tag==1\nreplace any_damage=0 if tag==2\n";
        pair("ZEROCASE",prep,status,prep+"replace tag=2 if damaged==0\n",status,false);
        pair("ZEROCASE",prep,status,prep,status.replace("tag==2","missing(tag)"),false);
        String cash="gen charge = price * rebate\nren rebate discount\n";
        String back="replace discount=100*(charge/price)\n";
        pair("PCTAMOUNT",cash,back,cash.replace("price * rebate","price * rebate / 100"),back,false);
        pair("PCTAMOUNT",cash,back,cash,back.replace("100*",""),false);
        String pairs="gen group=0\nreplace group=1 if inlist(code, 1,51,2,52)\n"+
            "replace group=2 if code==3 | code==53 | code==53 | code==54\n";
        pair("PAIRGAP",pairs,"",pairs.replace("53 | code==54","4 | code==54"),"",false);
        expect(!report("* "+shares.replace("\n","\n* "),combine,null,false).contains("DOUBLEBASE"),"comments");
        expect(!report("display \"gen charge=price*rebate\"","gen rebate=100*charge/price",null,false).contains("PCTAMOUNT"),"strings");
    }
    private void dictionaries()throws Exception{
        String books="use \"clean/Books.dta\", clear\n";
        String rate=books+"gen result=discount\nreplace result=refund / price if missing(result)\n";
        pair("PCTFALL",rate,"",rate.replace("refund / price","refund * 100 / price"),"",true);
        pair("PCTFALL",rate,"",rate.replace("=discount","=discount / 100"),"",true);
        pair("PCTFALL",rate,"",rate.replace("=discount","=days"),"",true);
        pair("PCTFALL",rate,"",rate.replace("Books.dta","Stationery.dta"),"",true);
        pair("PCTFALL",rate,"",rate.replace("\nreplace result","\nreplace result=0\nreplace result"),"",true);
        String joint=books+"gen tag=1 if answer==1 | response==1 | reply==1\nreplace tag=0 if answer==2 & response==2 & reply==2\n";
        pair("EMPTYAND",joint,"",joint.replace("answer==2","answer==3"),"",true);
        pair("EMPTYAND",joint,"",joint.replace("Books.dta","Staff.dta"),"",true);
        pair("EMPTYAND",joint,"",joint.replace("gen tag","replace answer=2 if reply==2\ngen tag"),"",true);
        String code=books+"gen region=0\nreplace region=1 if inlist(country, 1,2,23,26)\n";
        pair("CODEGAP",code,"",code.replace("23,26","23,3,26"),"",true);
        pair("CODEGAP",code,"",code.replace("Books.dta","Staff.dta"),"",true);
        String ren=books+"rename oldtype newtype\n";
        String binary="gen paid=1 if newtype==1\nreplace paid=0 if newtype==2\n";
        pair("CODEMEAN",ren,binary,ren.replace("oldtype","unrelated"),binary,true);
        pair("CODEMEAN",ren,binary,ren,binary.replace("newtype==2","newtype==9"),true);
        String cost=books+"gen offer=discount * price\n";
        pair("PCTAMOUNT",cost,"",cost+"replace offer = offer / 100","",true);
        String zeros=books+"gen label=.\nreplace label=1 if late>0\n";
        String other="gen flag=1 if label==1\nreplace flag=0 if label==2";
        pair("ZEROCASE",zeros,other,zeros.replace("late>0","delay>0"),other,true);
        Codebook fields=Codebook.load(book);
        equal(fields.get("answer","books").count("2"),0L);
        equal(fields.get("answer","books").count("1"),-1L);
        equal(fields.get("discount","books").label,"Discount, per book");
        equal(fields.get("discount","other"),null);
        Path folder=Files.createDirectory(dir.resolve("metadata"));
        Files.writeString(folder.resolve("empty.txt"),"ignored");
        Files.writeString(folder.resolve("list.json"),"{\"data_files\":[{\"file_id\":\"u\",\"file_name\":\"queue.DTA\"}],"+
            "\"variables\":[{\"name\":\"orders\",\"file_id\":\"u\",\"labl\":\"Orders\",\"var_catgry\":["+
            "{\"value\":2.0,\"labl\":\"Reject\",\"stats\":[{\"type\":\"freq\",\"wgtd\":0,\"value\":9}]},"+
            "{\"value\":3,\"labl\":\"None\",\"stats\":[{\"type\":\"freq\",\"wgtd\":\"1\",\"value\":0}]}]},"+
            "{\"name\":\"comments\",\"var_format\":{\"type\":\"character\"},\"var_catgry\":[{\"value\":\"private\"}]}]}");
        Files.writeString(folder.resolve("costs.csv"),"\ufeffname,unit,label\r\nrate,percent,\"Refund \"\"quoted\"\"\r\namount\"\r\n");
        Codebook imported=Codebook.load(folder);
        equal(imported.files,2);equal(imported.fields.size(),3);
        equal(imported.get("orders","queue").count("2"),9L);
        equal(imported.get("orders","queue").count("3"),-1L);
        equal(imported.get("comments","").choices.size(),0);
        equal(imported.get("rate","").label,"Refund \"quoted\" amount");
        expect(imported.get("rate","").percentage(),"Unit declaration");
        for(String content:List.of("no,field\na,b","name,name\na,b","name,label\na,b,c",
                "name,label\nx,\"unclosed","name,unit\nx,pct\nx,ratio","name,label\n#bad,name",
                "variable,value,frequency\nx,3,-2","variable,value,frequency\nx,1,2\nx,1,3",
                "variable,category\nx,wrong","name,label\nx,\0drop","name,label\n")){
            Path bad=Files.writeString(dir.resolve("bad.csv"),content);
            try{Codebook.load(bad);throw new AssertionError("Invalid CSV accepted "+content);}catch(IOException expected){n++;}
        }
        try{Codebook.load(Files.writeString(dir.resolve("bad.json"),"{\"variables\":[]}"));throw new AssertionError("Empty JSON");}
        catch(IOException expected){n++;}
        Files.writeString(folder.resolve("alt.csv"),"source,variable,unit\nfuture,rate,fraction\n");
        equal(Codebook.load(folder).percent("rate","future"),null);
    }
    private void manifests()throws Exception{
        Path home=Files.createDirectory(dir.resolve("inputs"));
        Files.writeString(home.resolve("one, copy.txt"),"abc");
        Files.writeString(home.resolve("two.txt"),"abcd");
        Files.writeString(dir.resolve("never.txt"),"abc");
        String abc="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        Path list=Files.writeString(dir.resolve("checksum.csv"),"path,sha256sum\n\"one, copy.txt\","+abc.toUpperCase(Locale.ROOT)+
            "\ntwo.txt,"+abc+"\ntwo.txt,"+abc+"\nmissing.txt,"+abc+"\n../never.txt,"+abc+
            "\nC:/other.txt,"+abc+"\n//host/file,"+abc+"\ninvalid.txt,123\n");
        Path out=dir.resolve("integrity.csv");
        Scan s=new Scan(first,out,null,db,list,home,null,false);
        String message=s.run();
        equal(s.hashed,2);equal(s.mismatches,1);equal(s.blocked,5);equal(s.absent,1);
        expect(message.contains("unverified 5"),"Separate absent and blocked");
        String csv=Files.readString(out);
        expect(csv.contains("\"3\",\"1\",\"Warning\",\"HASH\""),"Correct checksum source row");
        expect(csv.contains("\"5\",\"1\",\"Note\",\"ABSENT\""),"Missing files differ from failed checks");
        equal(Files.readString(home.resolve("two.txt")),"abcd");
        for(Scan bad:List.of(new Scan(first,null,null,db,null,home,null,false),
            new Scan(first,null,null,db,list,home,null,true),new Scan(first,null,null,db,null,null,book,true),
            new Scan(first,null,null,db,book,home,null,false),new Scan(first,null,null,db,list,book,null,false))){
            try{bad.run();throw new AssertionError("Invalid options");}catch(IOException expected){n++;}
        }
        Path refreshed=Files.writeString(dir.resolve("correct.csv"),"path,sha256\n\"one, copy.txt\","+abc);
        Scan ok=new Scan(first,null,null,db,refreshed,home,null,false);
        ok.run();equal(ok.hashed,1);equal(ok.mismatches,0);equal(ok.absent,0);equal(ok.blocked,0);
        Path link=home.resolve("reference");
        try{Files.createSymbolicLink(link,dir.resolve("never.txt"));}
        catch(UnsupportedOperationException|SecurityException|IOException denied){return;}
        Scan linked=new Scan(first,null,null,db,Files.writeString(dir.resolve("linked.csv"),"file,sha-256\nreference,"+abc),home,null,false);
        linked.run();equal(linked.blocked,1);equal(linked.hashed,0);
    }
    /** Checking several files at once must give the report of a scan that reads them one by one. */
    private void sideBySide()throws Exception{
        String[] parts={"bysort shop: egen double sumwt=total(copies)\ngenerate double share = copies / sumwt\n",
            "local mass = \"share\"\ncollapse (p50) days [pw=`mass'], by(shop)\n","g online = web / published\ng print = store / published\n",
            "gen rate = (online * ebooks / published) + ///\n    print * hardbacks / published\n","drop share\ngen share=sales\n",
            "for var status condition: replace X=.f if X==-77\nfindfields, any(X<0)\nfor var `r(varlist)': replace X=. if X<0\n",
            "gen accepted=1 if fee==1 | (fee==-77 | fee==.f)\n","gen damaged=bad / borrowed\ngen tag=-5\nreplace tag=1 if damaged>0 & !missing(damaged)\n",
            "gen kind=0 if tag==-5\nreplace kind=1 if tag==1\n","ren oldtype newtype\ngen good=1 if newtype==1\nreplace good=0 if newtype==2\n","use next, clear\n","gen x == 1\n"};
        Random random=new Random(5);
        for(int round=0;round<4;round++){
            Path folder=Files.createDirectory(dir.resolve("many "+round));StringBuilder main=new StringBuilder();
            for(int i=0;i<90;i++){
                StringBuilder code=new StringBuilder();for(int k=random.nextInt(9);k>=0;k--)code.append(parts[random.nextInt(parts.length)]);
                String name=String.format("%04d_%d.do",random.nextInt(9000),i);Files.writeString(folder.resolve(name),code);
                if(random.nextInt(3)>0)main.append("do ").append(name).append('\n');
            }
            Files.writeString(folder.resolve("0_main.do"),round%2==0?main:"");Files.write(folder.resolve("5000_unreadable.do"),new byte[]{-1});
            String[] text=new String[2],csv=new String[2];long[] project=new long[2];
            for(int k=0;k<2;k++){
                Path out=dir.resolve("many "+round+" "+k+".csv");Scan scan=new Scan(folder,out,null,db,null,null,round<2?book:null,false);
                if(k==0)scan.together=Integer.MAX_VALUE;
                text[k]=scan.run().replace(out.toString(),"");csv[k]=Files.readString(out);project[k]=scan.extended;
            }
            equal(csv[1],csv[0]);equal(text[1],text[0]);equal(project[1],project[0]);expect(project[0]>=20,"enough findings between files "+project[0]);
        }
    }
    /** An error in one file costs only this file, whether the files are read one by one or several at once. */
    private void oneFails()throws Exception{
        Path folder=Files.createDirectory(dir.resolve("one fails"));
        for(int i=0;i<30;i++)Files.writeString(folder.resolve(String.format("%02d.do",i)),i==7||i==19?"ren oldtype newtype\ngen x == 1\n":"ren oldtype newtype\ngen big=1 if fee>5\n");
        // The set of rules to leave out is asked about each finding. Here it fails for one rule.
        String rule=Checks.inspect(db,Tests.draft("gen x == 1\n"),null,Set.of(),ProjectCommands.NONE).rows.get(0).code;
        Set<String> broken=new AbstractSet<>(){
            public boolean contains(Object x){if(x.equals(rule))throw new IllegalStateException();return false;}
            public Iterator<String> iterator(){return Collections.emptyIterator();}
            public int size(){return 1;}
        };
        String[] text=new String[2],csv=new String[2];
        for(int k=0;k<2;k++){
            Path out=dir.resolve("one fails "+k+".csv");Scan scan=new Scan(folder,out,null,db,null,null,null,false,false,broken);
            if(k==0)scan.together=Integer.MAX_VALUE;
            text[k]=scan.run().replace(out.toString(),"");csv[k]=Files.readString(out);equal(scan.skipped,2L);equal(scan.files,28L);
        }
        equal(csv[1],csv[0]);equal(text[1],text[0]);expect(csv[0].contains("could not finish for this file (IllegalStateException)"),"the reason is in the report");
        // The calls that a reader keeps for later can fail too.
        Project project=new Project(Codebook.load(null));Project.Reader reader=project.new Reader("a.do",Tests.draft("gen x=1\n"),true);
        var kept=Project.Reader.class.getDeclaredField("kept");kept.setAccessible(true);
        @SuppressWarnings("unchecked") List<Runnable> calls=(List<Runnable>)kept.get(reader);calls.add(()->{throw new StackOverflowError();});
        var close=Arrays.stream(Scan.class.getDeclaredMethods()).filter(m->m.getName().equals("close")).findFirst().get();close.setAccessible(true);
        Object left=close.invoke(null,null,reader);var problem=left.getClass().getDeclaredField("problem");problem.setAccessible(true);
        expect(String.valueOf(problem.get(left)).contains("StackOverflowError"),"the kept calls are covered");
    }
    static void run(Path root)throws Exception{
        ProjectTests p=new ProjectTests(root);
        p.transformations();p.dictionaries();p.manifests();p.sideBySide();p.oneFails();
        for(String x:List.of("0*rate","(a+b)/c","amount /","rate*(1/0)","fn(a)/b","`x'/d","(".repeat(15)+"a"+")".repeat(15)))
            expect(Product.parse(x).isEmpty(),"Reject ambiguous "+x);
        for(String x:List.of("100*(x/y)","x/y*100","x/(y/100)")){
            Product t=Product.parse(x).get(0);
            expect(t.scaled(100)&&t.ratio()&&t.top.get(0).equals("x")&&t.bottom.get(0).equals("y"),"Percent "+x);
        }
        System.out.println("Project checks    "+p.pairs+" paired examples");
    }
}
