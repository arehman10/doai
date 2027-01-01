package doai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.regex.*;
import java.util.stream.Collectors;
import static doai.Json.*;

/** Immutable library generation with lazy help and option reads. No ado code is executed. */
class Library {
    static final String[] TAGS={"Base","Site","Personal","Plus","Oldplace"};
    static final String BASE="about ado append args assert by bysort capture cd clear cls cmdlog compress confirm constraint continue copy count data datasignature describe di dir discard display do drop edit else encode end erase error estimates exit expand export file for foreach forvalues frame frames generate gettoken global graph help if import include infile infix input inspect isid keep label levelsof list local log macro mark markout marksample mata matrix merge mkdir more noisily order pause post postclose postfile predict preserve program putmata python quietly recast recode regress rename replace reshape restore return run save scalar search set shell sleep sort split sreturn summarize syntax sysdir sysuse tabulate tempname tempfile tempvar timer tokenize trace translate type use version view viewsource webuse which while window winexec browse codebook duplicates egen destring tostring assert correlate contract collapse logit logistic probit margins xtset xtreg tabstat test tabdisp twoway tsset svy mixed keep egen rmdir doedit doai net ssc table collect recast format findfile findit format putexcel factor histogram quietly noi noisily regress scatter egen unab xtdescribe estat help xeq sem gsem anova ivregress ivprobit poisson encode decode ereturn replace quietly drawnorm lowess pca tab1 tab2 tabulate summarize xi stset stcox mi mean proportion preserve restore infix recode recast tostring fillin adopath discard java javacall set trace scalars display ereturn noisily forvalues bysort frame postutil ttest data _on_colon_parse as in end doai";
    /** Built-in commands with no help file. Each name was confirmed with which in Stata 19.5. */
    static final String INTERNAL="__rm_dir _absorb_terms _alias_not_allowed _anovaparse _anovatest _append _asis _at_strip_contrast _b_term_info _bcalendar _byobs _check_eclass _clogit _clogit_lf _cls _cluster _clustermat _cnreg _dialog _dta_verifyfmt _dyntext _exact_msa _fevdstd _fv_term_info _fvonlyparse _fvparse _gedi _huber _kalman1 _ktau _label _makecns _manova _manovatest _manovatest10 _merge _mlmatbysum _ms_dzb_dx _ms_means _ms_omit_unset _ms_setvalues _msparse _nptrend_jt _ologit _oprobit _order _permute _post_fvinfo _put_coef_table _putdocx_textblock_append _putdocx_textblock_begin _qcd _qsort _reg_to_anova _regress _rotate_mat _search _sfevdstd _strip_contrast _svy _test _tobit _unabcmd _varfstd _view _xta2 _xtwhw _xtzv _xtzw _zipfile factor_cmd8 gdi rotate_cmd8 score_cmd8 unopvarlist q subwin lo whic tempfil insh inshe inshee beep bee cp stypop";
    static final Set<String> COMMON=new HashSet<>(List.of(BASE.split(" ")));
    static final Map<String,String> ABBR=new HashMap<>(),HINTS=new HashMap<>();
    static {
        for(String word:List.of("generate","forvalues","regress","summarize","tabulate","display","describe",
                                "browse","capture","quietly","noisily","local","global","label","levelsof","bysort","duplicates","program")){
            int min=word.equals("generate")||word.equals("describe")?1:word.equals("forvalues")?4:
                    Set.of("summarize","tabulate","display","global","browse","program","label").contains(word)?2:3;
            for(int n=min;n<word.length();n++)ABBR.put(word.substring(0,n),word);
        }
        // Short forms that Stata 19 accepts, for commands that change the data.
        for(String word:List.of("append","merge","rename","count","assert","encode","decode"))
            for(int n=Set.of("append","assert","encode").contains(word)?2:3;n<word.length();n++)ABBR.put(word.substring(0,n),word);
        COMMON.addAll(ABBR.keySet());
        // Every command that Stata 19 lets us shorten, with the length of its shortest form, as unabcmd gives them.
        String[] forms=("assert 2 beep 2 browse 2 bysort 3 capture 3 chelp 2 clist 2 cnreg 3 confirm 4 constraint 4 correlate 3 count 3 creturn 4 decode 3 display 2 doedit 3 edit 2 encode 2 ereturn 4 error 3 exit 1 flist 2 format 4 forvalues 4 generate 1 global 2 infile 3 input 3 insheet 4 inspect 3 list 1 local 3 logit 4 lookup 2 macro 2 matrix 3 mlogit 4 more 3 move 3 noisily 1 ologit 3 oneway 2 oprobit 3 outfile 2 outsheet 4 parse 3 plot 2 probit 4 program 2 proportion 4 query 1 quietly 3 regress 3 return 3 run 2 save 2 scalar 3 set 2 shell 2 sort 2 sreturn 4 summarize 2 tabulate 2 tempfile 7 tobit 3 tokenize 5 translate 5 type 2 use 1 version 4 which 4 while 2 window 3 xshell 3").split(" ");
        for(int i=0;i<forms.length;i+=2)for(int n=Integer.parseInt(forms[i+1]);n<forms[i].length();n++)ABBR.putIfAbsent(forms[i].substring(0,n),forms[i]);
        HINTS.put("generate","generate [type] newvar = expression [if] [in] [, options]");
        HINTS.put("replace","replace varname = expression [if] [in] [, nopromote]");
        HINTS.put("summarize","summarize [varlist] [if] [in] [weight] [, detail | meanonly]");
        HINTS.put("regress","regress depvar [indepvars] [if] [in] [weight] [, options]");
        HINTS.put("tabulate","tabulate varname [if] [in] [weight] [, options]\ntabulate var1 var2 [if] [in] [weight] [, options]");
        HINTS.put("count","count [if] [in]");
        HINTS.put("reshape","reshape long stubnames, i(varlist) j(varname) [string]\nreshape wide stubnames, i(varlist) j(varname) [string]");
        HINTS.put("merge","merge 1:1 keyvars using filename [, options]\nmerge 1:m keyvars using filename [, options]\nmerge m:1 keyvars using filename [, options]");
        HINTS.put("foreach","foreach name in list {\n    commands\n}\nforeach name of varlist varlist {\n    commands\n}");
        HINTS.put("forvalues","forvalues i = 1/3 {\n    display as text `i'\n}\nOther ranges: 1(2)9, 1 3 to 9, 1 3 : 9. For a list use foreach.");
        HINTS.put("display","display as text \"Sample size = \" as result _N\nStyles include text (txt), result, error and input.");
        HINTS.put("use","use filename [, clear]\nuse [varlist] [if] [in] using filename [, clear]");
        HINTS.put("append","append using filename [filename ...] [, options]");
        HINTS.put("egen","egen [type] newvar = function(arguments) [if] [in] [, options]");
        HINTS.put("doai","doai [watch | check | review | predict | demo | agent | next | previous | library | refresh | history | status | stop | menu | help | dock | float] [, portable]");
    }
    static final Pattern PARTS=Pattern.compile("\\s+");
    static final Pattern NAME=Pattern.compile("[A-Za-z_][A-Za-z_0-9.]{0,80}");
    static final Pattern KEY=Pattern.compile("(?m)^\\.c\\s+([a-zA-Z_]\\w*)");
    static final Pattern OPTION=Pattern.compile("(?mi)^[ \\t]*\\{(?:synopt|p2col(?:dent)?)[ \\t0-9]*+\\s*:[ \\t*+]*\\{(?:opt|opth|optab|cmdab)[ :]+([a-z_][a-z_0-9]*:?[a-z_0-9]*)([({\\[\\s}])");
    static final Pattern CUTOFF=Pattern.compile("(?i)\\{title:[ \\t]*(?:examples?|remarks|stored results|references)\\b");
    static final Pattern TITLE=Pattern.compile("(?mi)^\\{p2col:\\{bf:.*?\\{hline\\s+\\d+}}(.{1,270}?)\\{p_end}|^\\{title:([^}]+)");
    static final Pattern TERMS=Pattern.compile("(?i)^\\s*(?:(?:qui(?:etly)?|cap(?:ture)?|noi(?:sily)?)\\s*:?\\s+)*([a-z_]\\w*)");
    static final Path HOME=home();
    static Path home(){
        String os=System.getProperty("os.name");
        Path root=Path.of(System.getProperty("user.home"));
        if(os.startsWith("Windows"))root=Path.of(System.getenv().getOrDefault("LOCALAPPDATA",root.toString()));
        else root=root.resolve(os.startsWith("Mac")?"Library/Application Support":".local/share");
        return root.resolve("DoAI");
    }
    static String lower(String x){return x.toLowerCase(Locale.ROOT);}
    private static Set<String> known(){Set<String> s=new HashSet<>(COMMON);s.addAll(ABBR.keySet());return s;}
    static String command(String x){return ABBR.getOrDefault(lower(x),lower(x));}
    static final class Option {
        final int min;
        final boolean argument;
        Option(int min,boolean arg){this.min=min;argument=arg;}
        static Option combine(Option a,Option b){return new Option(Math.min(a.min,b.min),a.argument&&b.argument);}
    }
    static final class Topic {
        final String name,source,title,syntax,options;
        Topic(String n,String s,String t,String y,String o){name=n;source=s;title=t;syntax=y;options=o;}
        String describe(){return name+"   ·   "+source+"\n"+title+(syntax.isEmpty()?"":"\n\n"+syntax)+(options.isEmpty()?"":"\n\nOptions   "+options);}
    }
    final Map<String,Path> help=new HashMap<>();
    final Map<String,String> tag=new HashMap<>(),ado=new HashMap<>(),aliases=new HashMap<>(),community=new HashMap<>();
    final Set<String> all=known(),commands=new HashSet<>(COMMON);
    final NavigableSet<String> topics=new TreeSet<>(),suggested=new TreeSet<>();
    private final ConcurrentHashMap<String,Map<String,Option>> optCache=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,String> typos=new ConcurrentHashMap<>();
    final String version,date;
    final List<Path> roots;
    final long created=System.nanoTime();
    final Map<String,Object> sources;
    Library(List<Path> dirs,String version,Map<String,Object> catalog){this(dirs,version,()->catalog);}
    /** Read the folders and the public index at the same time. The order of the folders decides which copy wins. */
    private Library(List<Path> dirs,String version,Supplier<Map<String,Object>> index){
        this.version=version;roots=List.copyOf(dirs);
        var reading=CompletableFuture.supplyAsync(index,Background.IO);
        List<Path> folders=new ArrayList<>();List<String> labels=new ArrayList<>();
        for(int i=0;i<Math.min(dirs.size(),TAGS.length);i++){
            Path dir=dirs.get(i);
            if(!Files.isDirectory(dir))continue;
            folders.add(dir);labels.add(TAGS[i]);
            try(DirectoryStream<Path> sub=Files.newDirectoryStream(dir,"?")){
                for(Path p:sub)if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)){folders.add(p);labels.add(TAGS[i]);}
            }catch(IOException|DirectoryIteratorException|SecurityException ignored){}
        }
        List<List<Path>> files=folders.parallelStream().map(Library::names).collect(Collectors.toList());
        for(int i=0;i<files.size();i++)scan(files.get(i),labels.get(i));
        Map<String,Object> catalog=reading.join();
        sources=map(catalog.getOrDefault("sources",Map.of()));
        for(var e:map(catalog.getOrDefault("packages",Map.of())).entrySet()){
            String name=lower(e.getKey());
            var names=list(e.getValue());
            String value=names.size()==1?str(names.get(0)):names.stream().map(Json::str).filter(s->!s.isBlank()).collect(Collectors.joining(", "));
            if(!value.isEmpty()) community.merge(name,value,(a,b)->a.equals(b)?a:a+", "+b);
        }
        date=str(catalog.get("date"));
        all.addAll(List.of(INTERNAL.split(" ")));
        for(Object x:list(catalog.get("canonical")))commands.add(lower(str(x)));
        for(Object x:list(catalog.get("forms")))all.add(lower(str(x)));
        commands.addAll(ado.keySet());all.addAll(commands);all.addAll(help.keySet());all.addAll(aliases.keySet());
        for(String x:commands)if(!x.startsWith("_")&&NAME.matcher(x).matches()&&!ABBR.containsKey(x))suggested.add(x);
        topics.addAll(all);topics.addAll(community.keySet());
    }
    Library(List<Path> dirs,String version){this(dirs,version,Catalogue::local);}
    private static List<Path> names(Path dir){
        List<Path> out=new ArrayList<>();
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(dir)){for(Path p:stream)out.add(p);}
        catch(IOException|DirectoryIteratorException|SecurityException ignored){}
        return out;
    }
    private void scan(List<Path> files,String label){
        for(Path p:files){
            String raw=p.getFileName().toString();int dot=raw.lastIndexOf('.');
            // The directory stream already lists names. Stat only files that are actually read.
            if(dot<=0)continue;
            String name=lower(raw.substring(0,dot)),ext=lower(raw.substring(dot));
            switch(ext){
                case ".ado":case ".plugin":ado.putIfAbsent(name,raw.substring(0,dot));break;
                case ".sthlp":case ".hlp":
                    help.putIfAbsent(name,p);tag.putIfAbsent(name,label);break;
                case ".mata":case ".ihlp":all.add(name);break;
                case ".maint":
                    if(name.endsWith("help_alias")){
                        for(String l:head(p,500000).split("\\R")){
                            String[] pair=PARTS.split(lower(l).strip(),3);
                            if(pair.length>=2&&NAME.matcher(pair[0]).matches())aliases.putIfAbsent(pair[0],pair[1].split("#",2)[0]);
                        }
                    }
                    break;
                case ".key":
                    if(label.equals("Base")){
                        Matcher m=KEY.matcher(head(p,200000));while(m.find())all.add(lower(m.group(1)));
                    }
                    break;
                default:break;
            }
        }
    }
    static String head(Path p,int n){
        if(p==null||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))return "";
        try(InputStream f=Files.newInputStream(p)){return new String(f.readNBytes(n),StandardCharsets.UTF_8);}
        catch(IOException | SecurityException ex){return "";}
    }
    String resolve(String raw){
        String k=lower(raw);if(help.containsKey(k))return k;
        return aliases.getOrDefault(k,command(k));
    }
    static Map<String,Option> documented(Path path){
        String text=head(path,180000);
        Matcher cut=CUTOFF.matcher(text);if(cut.find())text=text.substring(0,cut.start());
        Map<String,Option> out=new TreeMap<>();
        Matcher m=OPTION.matcher(text);
        while(m.find()){
            String token=lower(m.group(1)),key=token.replace(":","");
            int min=token.indexOf(':');if(min<0)min=key.length();
            out.merge(key,new Option(min,m.group(2).equals("(")),Option::combine);
        }
        return out;
    }
    Map<String,Option> options(String cmd){
        if(cmd.length()>96 || !all.contains(cmd)&&!help.containsKey(cmd))return Map.of();
        return optCache.computeIfAbsent(cmd,c->{
            Map<String,Option> x=labelOptions(c);
            if(c.equals("tabulate"))for(String sub:List.of("tabulate_oneway","tabulate_twoway"))
                labelOptions(sub).forEach((name,spec)->x.merge(name,spec,Option::combine));
            if(c.equals("regress")){x.put("robust",new Option(1,false));x.put("cluster",new Option(2,true));}
            if(c.equals("predict")){x.put("score",new Option(5,false));x.put("scores",new Option(6,false));}
            return Collections.unmodifiableMap(x);
        });
    }
    private Map<String,Option> labelOptions(String c){return documented(help.get(resolve(c)));}
    static boolean oneEdit(String a,String b){
        if(a.length()>b.length())return oneEdit(b,a);
        if(b.length()-a.length()>1||a.equals(b))return false;
        int i=0;while(i<a.length()&&a.charAt(i)==b.charAt(i))i++;
        if(a.length()!=b.length())return a.regionMatches(i,b,i+1,a.length()-i);
        return a.regionMatches(i+1,b,i+1,a.length()-i-1)||
                i+1<a.length()&&a.charAt(i)==b.charAt(i+1)&&a.charAt(i+1)==b.charAt(i)&&a.regionMatches(i+2,b,i+2,a.length()-i-2);
    }
    String typo(String word){
        if(word.length()<4 || word.length()>32 || all.contains(word)||community.containsKey(word))return "";
        if(typos.size()>1800)typos.clear();
        return typos.computeIfAbsent(word,w->{
            if(w.equals("bros"))return "browse";
            String best="";
            for(String s:COMMON)if(oneEdit(s,w)&&(best.isEmpty()||s.compareTo(best)<0))best=s;
            if(!best.isEmpty())return command(best);
            if(w.length()<6)return "";
            String prefix=w.substring(0,1);
            for(String s:suggested.tailSet(prefix)){
                if(!s.startsWith(prefix))break;
                if(oneEdit(s,w)){if(!best.isEmpty())return "";best=s;}
            }
            return best;
        });
    }
    List<String> search(String input,int limit){
        String key=lower(input).strip().replace(' ','_');
        if(key.isEmpty())return List.of("generate","regress","merge","summarize","reshape","tabulate","egen","foreach","svy","reghdfe");
        return topics.stream().filter(t->t.contains(key))
                .sorted(Comparator.comparing((String t)->!t.equals(key)).thenComparing(t->!t.startsWith(key))
                        .thenComparing(t->!commands.contains(t)).thenComparing(t->!all.contains(t))
                        .thenComparingInt(String::length).thenComparing(t->t)).limit(limit).collect(Collectors.toList());
    }
    static String plain(String s){
        return s.replaceAll("\\{(?:\\*|viewer|mansection|findalias|marker|p2colset|p2colreset|synoptset|help statanow|smcl)[^{}]*}","")
                .replaceAll("\\{(?:cmdab|opt|opth|optab)[: ]([a-zA-Z]+):([^{}]*)}","$1$2")
                .replaceAll("\\{helpb? [^{}:]+:([^{}]*)}","$1")
                .replaceAll("\\{(?:p |phang|pstd|p_end|p_more|p2col|pmore|synoptline|synopthdr|\\.\\.\\.)[^{}]*}"," ")
                .replaceAll("\\{(?:cmd|it|bf|ul|hi|res|txt|inp|err|stata|opt|opth|cmdab|helpb?)[: ]","")
                .replaceAll("\\b\\w+##(\\w+)","$1").replace("{","").replace("}","").replaceAll("\\s+"," ").strip();
    }
    Topic describe(String raw){
        String k=lower(raw), ref=resolve(k),cmd=command(k);
        String hint=HINTS.getOrDefault(cmd,HINTS.getOrDefault(ref,""));
        if(help.containsKey(ref)){
            String text=head(help.get(ref),90000);
            Matcher title=TITLE.matcher(text);String t="";
            while(title.find()){
                t=plain(title.group(1)!=null?title.group(1):title.group(2));
                if(!Set.of("syntax","quick start","overview","title","help","description").contains(lower(t)))break;
                t="";
            }
            if(hint.isEmpty()){
                String[] chunk=text.split("(?i)\\{title:\\s*Syntax\\s*}",2);
                if(chunk.length>1){
                    String section=chunk[1].split("\\{(?:title:|synoptset|marker\\s+|syntab:)",2)[0];
                    for(String p:section.split("\\R\\s*\\R"))if(p.contains("{cmd")&&p.length()<520&&!p.contains("INCLUDE")){
                        hint=plain(p);break;
                    }
                }
            }
            Map<String,Option> opts=options(cmd);
            String list=opts.entrySet().stream().limit(44).map(e->e.getKey()+(e.getValue().argument?"()":"")).collect(Collectors.joining(", "));
            return new Topic(ref,tag.get(ref)+" help",t.substring(0,Math.min(t.length(),180)),hint,list);
        }
        if(ado.containsKey(k))return new Topic(k,"Ado","An ado or plugin file was found.",hint,"");
        if(community.containsKey(k)){
            String source="Community";
            if(sources.get(k) instanceof Map)source+=" · "+String.join(", ",map(sources.get(k)).keySet());
            return new Topic(k,source,community.get(k)+"  ·  Check installation with which.","findit "+k,"");
        }
        return new Topic(ref,"Stata reference","Check help or which in Stata.",hint.isEmpty()?"help "+ref:hint,"");
    }
    String context(String code){
        StringBuilder hints=new StringBuilder();
        Set<String> seen=new HashSet<>();
        for(String l:code.split("\\R")){
            Matcher m=TERMS.matcher(l); if(!m.find())continue;
            String w=lower(m.group(1)),cmd=command(w);if(!seen.add(w)||w.length()>64)continue;
            if(all.contains(w)){
                String hint=HINTS.getOrDefault(cmd,"");
                String opts=options(cmd).keySet().stream().limit(16).collect(Collectors.joining(", "));
                hints.append(w).append(" · ").append(cmd).append(" ").append(hint);
                if(!opts.isEmpty())hints.append(" · options include ").append(opts);
                hints.append('\n');
            }else if(community.containsKey(w))hints.append(w).append(" · possible community package ").append(community.get(w)).append('\n');
            if(seen.size()>=35||hints.length()>5000)break;
        }
        return hints.toString();
    }
}
