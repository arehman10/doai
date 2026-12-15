package doai;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import static doai.Json.*;

/** Public metadata only. Source text, search terms and local paths never enter this client. */
final class Catalogue {
    static final String CONCEPT="21926099";
    static final String API="https://zenodo.org/api/records/";
    static final String LATEST=API+"21953785/versions/latest";
    static final String SNAPSHOT=API+"22809256";
    static final Path cache=Library.HOME.resolve("community.json");
    static final Pattern GOOD=Pattern.compile("[A-Za-z0-9_+.\\-]{1,100}");
    static boolean valid(Map<String,Object> data) {
        try{
            LocalDate d=LocalDate.parse(str(data.get("date")));
            var pkg=map(data.get("packages"));
            return !d.isBefore(LocalDate.of(2026,9,17)) && pkg.size()>=5000&&pkg.size()<=50000&&
                list(pkg.get("esttab")).contains("estout")&&data.get("sources") instanceof Map&&
                data.get("canonical") instanceof List&&data.get("forms") instanceof List;
        }catch(RuntimeException ex){return false;}
    }
    static Map<String,Object> local(){
        try{
            if(Files.isRegularFile(cache,LinkOption.NOFOLLOW_LINKS)&&Files.size(cache)<6_000_000){
                var data=object(Files.readString(cache));
                if(valid(data))return data;
            }
        }catch(IOException|RuntimeException ignored){}
        try(InputStream in=Catalogue.class.getResourceAsStream("/doai_community.json")){
            if(in!=null){
                var data=object(new String(in.readNBytes(6_000_001),StandardCharsets.UTF_8));
                if(valid(data))return data;
            }
        }catch(IOException|RuntimeException ignored){}
        return Map.of();
    }
    static boolean stale(){
        try{return Files.getLastModifiedTime(cache).toMillis()<System.currentTimeMillis()-604800000L;}
        catch(IOException ex){return true;}
    }
    interface Fetch {byte[] get(String url,int limit)throws IOException;}
    static byte[] download(String url,int limit)throws IOException{
        URI uri=URI.create(url);
        for(int i=0;i<6;i++){
            if(!"https".equals(uri.getScheme()) || uri.getUserInfo()!=null || uri.getPort()!=-1 ||
              !Set.of("zenodo.org","www.zenodo.org").contains(uri.getHost()))
                throw new IOException("Unexpected catalogue link.");
            HttpURLConnection con=(HttpURLConnection)uri.toURL().openConnection();
            con.setInstanceFollowRedirects(false); con.setUseCaches(false);
            con.setRequestProperty("User-Agent","DoAI-Stata/2.0 public-metadata");
            con.setRequestProperty("Accept",url.equals(LATEST)||url.equals(SNAPSHOT)?"application/json":"*/*");
            con.setConnectTimeout(7000);con.setReadTimeout(16000);
            try{
                int status=con.getResponseCode();
                if(status>=300&&status<400){
                    String next=con.getHeaderField("Location");if(next==null)throw new IOException("Bad catalogue redirect.");
                    uri=uri.resolve(next);continue;
                }
                if(status!=200)throw new IOException("Catalogue service returned "+status+".");
                try(InputStream in=con.getInputStream()){
                    byte[] data=in.readNBytes(limit+1);
                    if(data.length>limit)throw new IOException("Unexpected catalogue size.");
                    return data;
                }
            }finally{con.disconnect();}
        }
        throw new IOException("Too many redirects.");
    }
    static String hex(String alg,byte[] bytes){
        try{
            byte[] digest=MessageDigest.getInstance(alg).digest(bytes);
            StringBuilder b=new StringBuilder();for(byte a:digest)b.append(String.format("%02x",a));return b.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static Map<String,Object> record(Fetch fetch)throws IOException{
        Map<String,Object> data;
        try{data=object(new String(fetch.get(LATEST,1_000_000),StandardCharsets.UTF_8));}
        catch(IOException|IllegalArgumentException e){
            data=object(new String(fetch.get(SNAPSHOT,1_000_000),StandardCharsets.UTF_8));
            var versions=list(map(map(data.get("metadata")).get("relations")).get("version"));
            boolean latest=false;
            for(Object entry:versions){
                var v=map(entry);
                if(Boolean.TRUE.equals(v.get("is_last"))&&CONCEPT.equals(String.valueOf(map(v.get("parent")).get("pid_value"))))latest=true;
            }
            if(!latest)throw new IOException("Could not verify the latest version.");
        }
        if(!String.valueOf(data.get("id")).matches("[0-9]+")||!CONCEPT.equals(String.valueOf(data.get("conceptrecid")))||
          !Library.lower(str(map(data.get("metadata")).get("title"))).contains("stata command"))throw new IOException("Catalogue identity mismatch.");
        return data;
    }
    static byte[] verified(Map<String,Object> data,String name,Fetch fetch)throws IOException{
        String expected="";
        for(Object obj:list(data.get("files"))){
            var row=map(obj);if(name.equals(row.get("key")))expected=str(row.get("checksum"));
        }
        String alg=expected.startsWith("md5:")?"MD5":expected.startsWith("sha256:")?"SHA-256":"";
        if(alg.isEmpty())throw new IOException("Missing publisher checksum.");
        String id=data.get("id").toString();byte[] b;
        try{b=fetch.get("https://zenodo.org/records/"+id+"/files/"+name+"?download=1",5_000_000);}
        catch(IOException e){b=fetch.get(API+id+"/files/"+name+"/content",5_000_000);}
        if(!hex(alg,b).equals(expected.substring(expected.indexOf(':')+1)))throw new IOException("Catalogue checksum mismatch.");
        return b;
    }
    private static Set<String> names(Object vals){
        Set<String> out=new TreeSet<>();for(Object t:list(vals))if(Library.NAME.matcher(str(t)).matches())out.add(str(t));return out;
    }
    static Map<String,Object> compact(String csv,Map<String,Object> builtins,String id)throws IOException{
        Map<String,Set<String>> packages=new TreeMap<>();
        Map<String,Map<String,Set<String>>> sources=new TreeMap<>();
        Map<String,Integer> dates=new TreeMap<>();
        ArrayList<String> row=new ArrayList<>();StringBuilder value=new StringBuilder();
        String[] fields={"command","package","source","is_helper","snapshot_date"};int[] col=new int[fields.length];
        boolean quote=false,first=true;
        for(int pos=0;pos<=csv.length();pos++){
            char c=pos==csv.length()?'\n':csv.charAt(pos);
            if(c=='"'){
                if(quote && pos+1<csv.length()&&csv.charAt(pos+1)=='"'){pos++;value.append('"');}
                else quote=!quote;
            }else if(!quote&&(c==','||c=='\n'||c=='\r')){
                if(c=='\r'&&pos+1<csv.length()&&csv.charAt(pos+1)=='\n')pos++;
                row.add(value.toString().strip()); value.setLength(0);
                if(row.size()>100)throw new IOException("Bad CSV columns.");
                if(c==',')continue;
                if(first){
                    row.set(0,row.get(0).replace("\ufeff",""));
                    for(int t=0;t<fields.length;t++)if((col[t]=row.indexOf(fields[t]))<0)throw new IOException("Unexpected index fields.");
                    first=false;
                }else if(row.size()>1){
                    String name=row.get(col[0]),pkg=row.get(col[1]),channel=row.get(col[2]);
                    if("false".equalsIgnoreCase(row.get(col[3]))&&GOOD.matcher(name).matches()&&GOOD.matcher(pkg).matches()){
                        packages.computeIfAbsent(name,k->new TreeSet<>()).add(pkg);
                        if(Set.of("net","ssc","stb","stata_journal").contains(channel))
                            sources.computeIfAbsent(Library.lower(name),k->new TreeMap<>()).computeIfAbsent(channel,k->new TreeSet<>()).add(pkg);
                        dates.merge(row.get(col[4]),1,Integer::sum);
                    }
                }
                row.clear();
            }else value.append(c);
        }
        if(quote||dates.isEmpty()||!packages.getOrDefault("esttab",Set.of()).contains("estout"))throw new IOException("Unexpected index format.");
        String date=Collections.max(dates.entrySet(),Map.Entry.comparingByValue()).getKey();
        return dict("source","https://zenodo.org/records/"+id,"credit","Gaurav Sood, softverse · CC0","date",date,
            "checked",System.currentTimeMillis()/1000,"sources",sources,"canonical",names(builtins.get("canonical")),"forms",names(builtins.get("forms")),"packages",packages);
    }
    static Map<String,Object> refresh(Fetch fetch,Path target)throws IOException{
        var desc=record(fetch);String rid=String.valueOf(desc.get("id"));
        var fresh=compact(new String(verified(desc,"stata_command_index.csv",fetch),StandardCharsets.UTF_8),
              object(new String(verified(desc,"builtins.json",fetch),StandardCharsets.UTF_8)),rid);
        String blob=encode(fresh);var result=object(blob);
        if(!valid(result)||list(result.get("canonical")).isEmpty())throw new IOException("Unexpected Stata metadata.");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)){
            if(!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)||Files.size(target)>6_000_000)throw new IOException("Check the local cache file.");
            Map<String,Object> was=null;
            try{was=object(Files.readString(target));}catch(IllegalArgumentException ignored){}
            if(was!=null&&str(was.get("date")).compareTo(str(result.get("date")))>0)throw new IOException("The local index is newer.");
        }
        Files.createDirectories(target.getParent());
        Path tmp=Files.createTempFile(target.getParent(),".index-",".part");
        try{
            Files.writeString(tmp,blob);Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
        return result;
    }
}
