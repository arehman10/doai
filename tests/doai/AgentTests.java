package doai;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static doai.Json.*;
import static doai.Tests.*;

/** Offline agent and privacy checks. Synthetic requests only. No sign-in or client process. */
final class AgentTests {
    interface Attempt {void call()throws Exception;}
    private static void blocked(Attempt f)throws Exception{
        try{f.call();}catch(Provider.Failure expected){expect(!expected.getMessage().isBlank(),"explain the refusal");return;}
        throw new AssertionError("Expected the request to be blocked");
    }
    private static Agent.Query prompt(Document d)throws Exception{
        return Agent.prepare(d,db,"codex",Provider.DEFAULT,"",false,false,List.of());
    }
    private static Document tab(String id,String text){
        return new Document(id,"Practice",text,100,200,text.length(),text.length(),text.length(),text.length(),true,true);
    }
    static void run(Path root)throws Exception{
        for(String raw:List.of("{} trailing","[1,]","[".repeat(70)+"]".repeat(70),"[00]")){
            try{parse(raw);throw new AssertionError("Bad JSON accepted");}catch(IllegalArgumentException expected){n++;}
        }
        var c=Provider.arguments("codex",Provider.DEFAULT);
        expect(c.containsAll(List.of("--ephemeral","--ignore-user-config","--sandbox","read-only","approval_policy=never","web_search=disabled")),"codex restrictions");
        equal(c.get(c.size()-1),"-");
        expect(!c.contains("--model"),"client default");
        var a=Provider.arguments("claude","sonnet");
        expect(a.containsAll(List.of("--safe-mode","dontAsk","--strict-mcp-config","--disable-slash-commands","--no-session-persistence","--model","sonnet")),"Claude restrictions");
        equal(a.get(a.indexOf("--tools")+1),"");
        blocked(()->Provider.arguments("other",Provider.DEFAULT));
        blocked(()->Provider.arguments("codex","test model"));
        Map<String,String> env=new TreeMap<>();
        for(String name:List.of("OPENAI_API_KEY","ANTHROPIC_API_KEY","CLAUDE_CONFIG_DIR","CLAUDECODE","CODEX_HOME","CODEX_API_KEY","NODE_OPTIONS","Path","HOME"))env.put(name,"example");
        Provider.clean(env);
        equal(env.keySet(),Set.of("CODEX_HOME","Path","HOME","NO_COLOR"));
        var stop=new Provider.Cancellation();stop.cancel();blocked(stop::check);
        for(String s:List.of("input income\n1\nend","qui:input id\n0\nend","cap noi input x","/* data */ input x",
            "#delimit ;\nclear; input x;","local password \"example\"","global api_key `\"example\"'","token(example)","a".repeat(160001),""))
            blocked(()->prompt(draft(s)));
        Document input=draft("input id\n1234\nend\ncount");
        blocked(()->prompt(input.at(9,13)));
        var safe=prompt(input.at(input.text.indexOf("count"),input.text.length()));
        equal(safe.first,4);equal(safe.last,4);expect(!safe.prompt.contains("1234"),"input outside selection");
        var base=tab("alpha","gen age == 1\ncount if age = 1\nlocal secret \"excluded_marker_123\"");
        blocked(()->prompt(base));
        var selection=base.at(base.lineStart(2),base.lineStart(3));
        var q=prompt(selection);
        expect(!q.whole&&q.first==2&&q.last==2,"selection bounds");
        expect(q.prompt.contains("2 | count if age = 1")&&!q.prompt.contains("excluded_marker_123")&&!q.prompt.contains("gen age"),"preview scope");
        expect(q.stillValid(selection)&&!q.stillValid(base)&&!q.stillValid(null),"stale selection");
        var doc=tab("alpha","count if age = 1");var who=prompt(doc);
        expect(who.stillValid(doc.at(0,0))&&!who.stillValid(tab("alpha","count if age = 2")),"whole tab validity");
        var message=dict("line",2,"severity","error","title","Comparison","detail","Use two equals signs","fix","count if age == 1");
        var reply=dict("summary","Use a comparison","code","count if age == 1","completion","exit","findings",List.of(message));
        var answer=Agent.parse(q,encode(reply),"");
        equal(answer.completion,"");equal(answer.findings.get(0).start,selection.start);equal(answer.findings.get(0).line,2);
        expect(answer.model.contains("unreported"),"model disclosure");
        for(int bad:List.of(0,1,3,9999)){
            message.put("line",bad);blocked(()->Agent.parse(q,encode(reply),""));
        }
        message.put("line",2.5);blocked(()->Agent.parse(q,encode(reply),""));
        message.put("line",2);message.put("severity","unknown");blocked(()->Agent.parse(q,encode(reply),""));
        blocked(()->Agent.parse(q,"not JSON",""));
        message.put("line",1);message.put("severity","error");
        var old=Agent.parse(who,encode(reply),"test-model");
        var follow=Agent.prepare(doc,db,"codex",Provider.DEFAULT,"why?",true,false,List.of(old));
        expect(follow.prompt.contains("Earlier turns")&&follow.prompt.contains(old.summary),"short conversation");
        for(Document fresh:List.of(selection,tab("beta",doc.text))){
            var next=Agent.prepare(fresh,db,"codex",Provider.DEFAULT,"why?",false,false,List.of(old));
            expect(!next.prompt.contains(old.summary),"isolate tabs and excerpts");
        }
        var different=Agent.prepare(doc,db,"claude",Provider.DEFAULT,"why?",true,false,List.of(old));
        expect(!different.prompt.contains(old.summary),"isolate clients");
        for(String p:List.of("codex","claude")){
            var events=new Agent.Events(p,x->{});
            events.accept("noise");
            if(p.equals("codex")){
                events.accept(encode(dict("type","item.completed","item",dict("type","agent_message","text",encode(reply)))));
                events.accept(encode(dict("type","turn.completed")));
            }else{
                events.accept(encode(dict("type","stream_event","event",dict("delta",dict("type","text_delta","text","pending")))));
                events.accept(encode(dict("type","result","is_error",false,"result",encode(reply),"modelUsage",dict("test-2",Map.of()))));
                equal(events.model,"test-2");
            }
            equal(events.response(),encode(reply));expect(!events.error,"final event");
        }
        var auto=new Agent.Auto();
        auto.arm(doc,"codex",0);expect(!auto.ready(doc,"codex",11999,0),"idle grace");
        expect(auto.ready(doc,"codex",12000,0),"idle ready");
        expect(!auto.ready(doc,"claude",12000,0)&&!auto.ready(doc.at(0,3),"codex",12000,0),"wrong client or selection");
        expect(!auto.ready(tab("beta",doc.text),"codex",12000,0)&&!auto.allowed(draft("count"),"codex"),"wrong tab or draft");
        auto.sent(doc,12000);var update=tab("alpha","count");
        expect(!auto.ready(doc,"codex",72000,0)&&!auto.ready(update,"codex",71999,0),"deduplication and rate limit");
        expect(auto.ready(update,"codex",72000,0),"edited tab");
        for(int i=1;i<10;i++)auto.sent(doc,i*60000L+12000);
        expect(!auto.ready(update,"codex",1000000L,0),"request cap");
        auto.stop();expect(!auto.active(),"stop");
    }
    static void history(Path root)throws Exception{
        var journal=new History(root.resolve("Reviews"),root.resolve("Keys"),false);
        Path entry=journal.next("Demo.do");
        expect(!entry.getFileName().toString().contains("Demo"),"opaque names");
        var row=dict("request","synthetic prompt only","response",null,"state","started");
        journal.write(entry,row);
        equal(journal.read(entry),row);
        row.put("state","complete");row.put("response","short synthetic answer");
        journal.write(entry,row);
        equal(journal.read(entry),row);
        equal(journal.list(),List.of(entry));
        byte[] bytes=Files.readAllBytes(entry);
        String raw=new String(bytes,StandardCharsets.ISO_8859_1);
        expect(!raw.contains("synthetic"),"review encrypted");
        bytes[bytes.length-1]^=1;Files.write(entry,bytes);
        try{journal.read(entry);throw new AssertionError("Altered review accepted");}
        catch(java.security.GeneralSecurityException|java.io.IOException expected){n++;}
    }
}
