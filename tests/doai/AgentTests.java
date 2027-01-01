package doai;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static doai.Json.*;
import static doai.Provider.Effort.*;
import static doai.Tests.*;

/** Offline agent and privacy checks. Synthetic requests only. No sign-in or client process. */
final class AgentTests {
    interface Attempt {void call()throws Exception;}
    private static void blocked(Attempt f)throws Exception{
        try{f.call();}catch(Provider.Failure expected){expect(!expected.getMessage().isBlank(),"explain the refusal");return;}
        throw new AssertionError("Expected the request to be blocked");
    }
    private static Agent.Query prompt(Document d)throws Exception{
        return prompt(d,null);
    }
    private static Agent.Query prompt(Document d,Path home)throws Exception{
        return Agent.prepare(d,db,"codex",Provider.DEFAULT,LOW,"",false,false,List.of(),ProjectCommands.place(d,home,false));
    }
    private static Document tab(String id,String text){
        return new Document(id,"Practice",text,100,200,text.length(),text.length(),text.length(),text.length(),true,true);
    }
    private static String failed(String client,String err){return Agent.explain(client,new Provider.Output(1,"",err));}
    /** The chosen effort must reach the client, and a deeper review must be given the time and room it needs. */
    private static void effort()throws Exception{
        equal(Provider.Effort.values()[0],LOW);
        int wait=0;
        for(var e:Provider.Effort.values()){
            var codex=Provider.arguments("codex",Provider.DEFAULT,e);
            equal(codex.stream().filter(s->s.contains("effort")).collect(java.util.stream.Collectors.toList()),List.of("model_reasoning_effort="+e.flag));
            equal(codex.get(codex.indexOf("model_reasoning_effort="+e.flag)-1),"-c");
            var claude=Provider.arguments("claude","opus",e);
            equal(claude.get(claude.indexOf("--effort")+1),e.flag);equal(claude.lastIndexOf("--effort"),claude.indexOf("--effort"));
            expect(e.seconds>wait&&e.seconds%60==0,"A deeper review waits longer");wait=e.seconds;
            var q=Agent.prepare(tab("alpha","count if age = 1"),db,"claude","opus",e,"",true,false,List.of(),ProjectCommands.Place.NOWHERE);
            equal(q.effort,e);equal(Agent.parse(q,"{\"summary\":\"\",\"completion\":\"\",\"findings\":[]}","").effort,e.title);
        }
        equal(EXTRA.flag,"xhigh");
        for(String s:List.of("Unsupported value: 'xhigh' (reasoning.effort)","unknown variant `xhigh`, expected one of `low`, `medium`","error: option '--effort <level>' argument 'xhigh' is invalid."))
            expect(failed("codex",s).contains("effort"),"Explain a refused effort");
        // Codex 0.180 prints this on every run. It says nothing about why a run failed.
        String notice="Warning: -c/--config for model_reasoning_effort is deprecated. Use --effort <LEVEL>.\n";
        expect(!failed("codex",notice+"stream disconnected").contains("effort"),"A notice is not the cause");
        expect(failed("codex",notice+"usage limit reached").contains("usage limit"),"Name the real cause");

        // A long review streams many small events. Every line is read, and only the end is kept in memory.
        String line="{\"type\":\"stream_event\",\"pad\":\""+"x".repeat(400)+"\"}\n";
        int rows=15000;long[] seen={0,0};
        String end=Provider.drain(new java.io.ByteArrayInputStream((line.repeat(rows)+"last").getBytes(StandardCharsets.UTF_8)),Provider.REPLY,s->{seen[0]++;seen[1]+=s.length();});
        equal(seen[0],rows+1L);equal(seen[1],rows*(line.length()-1L)+4);
        expect(end.endsWith("last")&&end.length()<=2*Provider.TAIL,"Keep the end of a long reply");
        blocked(()->Provider.drain(new java.io.ByteArrayInputStream(new byte[5000]),4999,s->{}));
        equal(Provider.drain(new java.io.ByteArrayInputStream(line.repeat(rows).getBytes(StandardCharsets.UTF_8)),Provider.REPLY,null).length(),rows*line.length());
        List<Integer> sizes=new ArrayList<>();
        Provider.drain(new java.io.ByteArrayInputStream(("y".repeat(Provider.LINE+50)+"\nok\n").getBytes(StandardCharsets.UTF_8)),Provider.REPLY,s->sizes.add(s.length()));
        equal(sizes,List.of(Provider.LINE+1,2));
    }
    static void run(Path root)throws Exception{
        for(String raw:List.of("{} trailing","[1,]","[".repeat(70)+"]".repeat(70),"[00]")){
            try{parse(raw);throw new AssertionError("Bad JSON accepted");}catch(IllegalArgumentException expected){n++;}
        }
        var c=Provider.arguments("codex",Provider.DEFAULT,LOW);
        expect(c.containsAll(List.of("--ephemeral","--ignore-user-config","--sandbox","read-only","approval_policy=never","web_search=disabled")),"codex restrictions");
        equal(c.get(c.size()-1),"-");
        expect(!c.contains("--model"),"client default");
        var a=Provider.arguments("claude","sonnet",LOW);
        expect(a.containsAll(List.of("--safe-mode","dontAsk","--strict-mcp-config","--disable-slash-commands","--no-session-persistence","--model","sonnet")),"Claude restrictions");
        equal(a.get(a.indexOf("--tools")+1),"");
        blocked(()->Provider.arguments("other",Provider.DEFAULT,LOW));
        blocked(()->Provider.arguments("codex","test model",LOW));
        effort();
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
        // Codex lists its models with a priority. The first visible one answers when none is chosen.
        List<String> offered=new ArrayList<>(List.of(Provider.DEFAULT));
        equal(Provider.catalogue(object("{\"models\":[{\"slug\":\"b-2\",\"visibility\":\"list\",\"priority\":2},{\"slug\":\"hidden\",\"visibility\":\"hide\",\"priority\":0},"
            +"{\"slug\":\"a-1\",\"visibility\":\"list\",\"priority\":1},{\"slug\":\"c-3\",\"visibility\":\"list\"}]}"),offered),"a-1");
        equal(offered,List.of(Provider.DEFAULT,"b-2","a-1","c-3"));
        equal(Provider.catalogue(object("{\"models\":[]}"),new ArrayList<>()),"");
        equal(Provider.unreported("codex","b-2"),"Requested b-2");
        equal(Provider.unreported("claude",Provider.DEFAULT),"Client default · model unreported");
        for(int bad:List.of(0,1,3,9999)){
            message.put("line",bad);blocked(()->Agent.parse(q,encode(reply),""));
        }
        message.put("line",2.5);blocked(()->Agent.parse(q,encode(reply),""));
        message.put("line",2);message.put("severity","unknown");blocked(()->Agent.parse(q,encode(reply),""));
        blocked(()->Agent.parse(q,"not JSON",""));
        // The prompt names the commands that other files define, and only those that the code uses.
        Path near=Files.createDirectories(root.resolve("prompt"));
        Files.writeString(near.resolve("tools.do"),"program scorezone\nend\nprogram private_name\nend\n");Files.writeString(near.resolve("use.do"),"scorezone price\n");
        String sent=prompt(Document.file(near.resolve("use.do"))).prompt;
        expect(sent.contains("define these commands: scorezone.\n")&&!sent.contains("private_name"),"project commands in the prompt");
        // An open tab shows its name only, without .do where Windows hides file endings. The do-file can be in a subfolder.
        Files.writeString(Files.createDirectories(near.resolve("steps")).resolve("later.do"),"scorezone price\n");
        for(String title:List.of("use.do","use","later")){
            Document open=new Document("tab",title,"scorezone price\n",100,200,0,0,0,16,true,true);
            expect(prompt(open,near).prompt.contains("define these commands: scorezone.\n")&&!prompt(open,near).prompt.contains("private_name"),"project commands for the tab "+title);
            expect(!prompt(open,null).prompt.contains("define these commands"),"a tab without a folder");
        }
        expect(!prompt(new Document("tab","Untitled1","scorezone price\n",100,200,0,0,0,16,true,true),near).prompt.contains("define these commands"),"a tab that is not saved");
        expect(!who.prompt.contains("define these commands"),"nothing to name");
        message.put("line",1);message.put("severity","error");
        var old=Agent.parse(who,encode(reply),"test-model");
        var follow=Agent.prepare(doc,db,"codex",Provider.DEFAULT,LOW,"why?",true,false,List.of(old),ProjectCommands.Place.NOWHERE);
        expect(follow.prompt.contains("Earlier turns")&&follow.prompt.contains(old.summary),"short conversation");
        for(Document fresh:List.of(selection,tab("beta",doc.text))){
            var next=Agent.prepare(fresh,db,"codex",Provider.DEFAULT,LOW,"why?",false,false,List.of(old),ProjectCommands.Place.NOWHERE);
            expect(!next.prompt.contains(old.summary),"isolate tabs and excerpts");
        }
        var different=Agent.prepare(doc,db,"claude",Provider.DEFAULT,LOW,"why?",true,false,List.of(old),ProjectCommands.Place.NOWHERE);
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
