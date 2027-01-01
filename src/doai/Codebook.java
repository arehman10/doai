package doai;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

/** Optional codebooks. A zero is evidence only when a category actually reports zero cases. */
final class Codebook {
    static final Pattern PERCENT=Pattern.compile("(?i)%|\\b(?:percent(?:age)?|per cent|pct)\\b");
    static final Pattern NAME=Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]{0,127}");
    static String source(String name){
        name=name.replace('\\','/');
        return name.substring(name.lastIndexOf('/')+1).toLowerCase(Locale.ROOT)
                   .replaceFirst("\\.(?:dta|csv|sav|xlsx?)$","").replaceAll("[^\\p{L}\\p{N}]","");
    }
    static String category(String value){
        String s=value.strip();
        if(s.matches("[-+]?\\d{1,18}\\.0+"))s=s.substring(0,s.indexOf('.'));
        return s;
    }
    static String label(String x){
        String s=x.strip().replaceAll("\\s+"," ");
        return s.length()>120?s.substring(0,117)+"...":s;
    }
    static final class Category {
        final String label;
        final long count; // -1 means not reported
        Category(String label,long count){this.label=label;this.count=count;}
        String meaning(){return label.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]","");}
    }
    static final class Variable {
        final String name,source,origin;
        String label="",unit="";
        final Map<String,Category> choices=new LinkedHashMap<>();
        Variable(String name,String source,String origin){this.name=name;this.source=source;this.origin=origin;}
        boolean percentage(){return PERCENT.matcher(unit.isEmpty()?label:unit).find();}
        Category categoryOf(String v){return choices.get(category(v));}
        long count(String v){Category c=categoryOf(v);return c==null?-1:c.count;}
        String choice(String v){Category c=categoryOf(v);return c==null?"":c.label;}
        String cite(){return name+" ("+(label.isBlank()?origin:label+", "+origin)+")";}
    }
    final Map<String,List<Variable>> fields=new HashMap<>();
    private int total,categories;
    int files;
    private static String value(Object x){return x instanceof Number?x.toString():Json.str(x).strip();}
    private static long frequency(String x)throws IOException{
        x=category(x);
        if(x.isBlank())return -1;
        if(!x.matches("\\d{1,18}"))throw new IOException("Category frequencies must be nonnegative whole numbers or empty.");
        return Long.parseLong(x);
    }
    private void choice(Variable v,String key,String lab,long number)throws IOException{
        if(key.isEmpty())return;
        if(key.length()>180||++categories>160000)throw new IOException("Too many categories or a category value is too long.");
        String k=category(key);
        Category prior=v.choices.putIfAbsent(k,new Category(label(lab),number));
        if(prior!=null&&(!prior.label.equals(label(lab))||prior.count!=number))
            throw new IOException("Conflicting category values for "+v.name+" in "+v.origin+".");
    }
    private Variable add(String name,String source,String origin)throws IOException{
        if(!NAME.matcher(name).matches())throw new IOException("Invalid dictionary variable in "+origin+".");
        if(++total>60000)throw new IOException("More than 60,000 variables in dictionary().");
        Variable v=new Variable(name,source(source),origin);
        fields.computeIfAbsent(name,k->new ArrayList<>()).add(v);
        return v;
    }
    private void csv(Path file)throws IOException{
        Map<String,Variable> rows=new HashMap<>();
        String id=file.getFileName().toString();
        LocalTable.csv(file,r->{
            if(!r.has("variable","varname","name")||!r.has("unit","label","category","frequency","count"))
                throw new IOException("Dictionary CSV needs a variable column and a unit, label or category column.");
            String name=r.get("variable","varname","name"), from=r.get("source","dataset","datafile");
            String key=source(from)+"/"+name;
            Variable var=rows.get(key);
            if(var==null){var=add(name,from,id);rows.put(key,var);}
            String unit=r.get("unit"),lab=label(r.get("label","variablelabel"));
            if(!unit.isEmpty()&&!var.unit.isEmpty()&&!unit.equalsIgnoreCase(var.unit)
                ||!lab.isEmpty()&&!var.label.isEmpty()&&!lab.equalsIgnoreCase(var.label))
                throw new IOException("Inconsistent units or labels at dictionary row "+r.line+".");
            if(!unit.isEmpty())var.unit=label(unit);
            if(!lab.isEmpty())var.label=lab;
            String code=r.get("value","code"),freq=r.get("frequency","count","freq"),cat=r.get("category","valuelabel");
            if(code.isEmpty()&&(!freq.isEmpty()||!cat.isEmpty()))throw new IOException("A category needs a value at row "+r.line+".");
            choice(var,code,cat,frequency(freq));
        });
    }
    private void json(Path file)throws IOException{
        String origin=file.getFileName().toString();
        Map<String,String> sources=new HashMap<>();
        try{
            Map<String,Object> root=Json.object(LocalTable.text(file,12_000_000));
            for(Object row:Json.list(root.get("data_files"))){
                Map<String,Object> f=Json.map(row);sources.put(value(f.get("file_id")),value(f.get("file_name")));
            }
            List<?> vars=Json.list(root.get("variables"));
            if(vars.isEmpty())throw new IOException("Select a metadata JSON with a variables array.");
            for(Object entry:vars){
                Map<String,Object> r=Json.map(entry);
                String from=sources.getOrDefault(value(r.get("file_id")),value(r.get("source")));
                Variable v=add(value(r.get("name")),from,origin);
                v.label=label(value(r.getOrDefault("labl",r.get("label"))));
                v.unit=label(value(r.get("unit")));
                if(v.unit.isEmpty()&&PERCENT.matcher(value(r.get("var_qstn_qstnlit"))).find())v.unit="percent";
                // Free-text categories can contain verbatim answers. Numeric checks do not need them.
                Object format=r.get("var_format");
                if(format instanceof Map&&"character".equalsIgnoreCase(value(Json.map(format).get("type"))))continue;
                for(Object cat:Json.list(r.get("var_catgry"))){
                    Map<String,Object> c=Json.map(cat);long count=-1;
                    for(Object f:Json.list(c.get("stats"))){
                        Map<String,Object> stat=Json.map(f);
                        String weighted=value(stat.get("wgtd"));
                        if("freq".equalsIgnoreCase(value(stat.get("type")))&&(weighted.isEmpty()||weighted.equals("0")||weighted.equalsIgnoreCase("false"))){
                            String n=category(value(stat.get("value")));
                            if(n.matches("\\d{1,18}"))count=frequency(n);
                        }
                    }
                    choice(v,value(c.get("value")),value(c.get("labl")),count);
                }
            }
        }catch(IllegalArgumentException e){throw new IOException("Invalid dictionary JSON in "+origin+".");}
    }
    private static boolean allowed(Path p){
        String s=p.getFileName().toString().toLowerCase(Locale.ROOT);
        return s.endsWith(".json")||s.endsWith(".csv");
    }
    static Codebook load(Path selected)throws IOException{
        return load(selected,null);
    }
    static Codebook load(Path selected,Scan owner)throws IOException{
        Codebook db=new Codebook();
        if(selected==null)return db;
        List<Path> list;
        if(LocalTable.attrs(selected).isDirectory()){
            try(Stream<Path> paths=Files.list(selected)){
                list=paths.filter(Codebook::allowed).limit(33).sorted().collect(Collectors.toList());
            }
        }else list=List.of(selected);
        if(list.isEmpty()||list.size()>32)throw new IOException("Use a dedicated folder of 1 to 32 dictionary CSV or JSON files.");
        long size=0;
        for(Path f:list){
            if(!allowed(f))throw new IOException("dictionary() requires CSV, metadata JSON or a folder of these files.");
            var attrs=LocalTable.attrs(f);
            if(owner!=null)owner.protect(f,attrs);
            if((size+=attrs.size())>48000000L)throw new IOException("Dictionary files exceed 48 MB in total.");
            if(f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))db.csv(f);else db.json(f);
            db.files++;
        }
        return db;
    }
    /** For counts, prefer the named input. Do not pool counts from different files. */
    Variable get(String name,String dataset){
        List<Variable> list=fields.get(name);
        if(list==null)return null;
        Variable result=null;
        for(Variable v:list){
            if(!v.source.isEmpty()&&!v.source.equals(dataset))continue;
            if(result!=null&&result.source.equals(v.source))return null;
            if(result==null||!v.source.isEmpty())result=v;
        }
        if(result==null&&dataset.isEmpty()&&list.size()==1)result=list.get(0);
        return result;
    }
    /** Shared derived sources can use a unit only when every supplied definition agrees. */
    Variable percent(String name,String dataset){
        Variable v=get(name,dataset);
        if(v!=null)return v.percentage()?v:null;
        if(!dataset.isEmpty())return null;
        List<Variable> list=fields.get(name);
        if(list==null||list.stream().anyMatch(x->!x.percentage()))return null;
        return list.get(0);
    }
    Variable domain(String name){
        List<Variable> list=fields.get(name);
        if(list==null)return null;
        Variable v=list.get(0);
        for(int i=1;i<list.size();i++){
            Variable other=list.get(i);
            if(!v.choices.keySet().equals(other.choices.keySet()))return null;
            for(String key:v.choices.keySet())if(!v.categoryOf(key).meaning().equals(other.categoryOf(key).meaning()))return null;
        }
        return v;
    }
}
