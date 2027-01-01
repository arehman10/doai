package doai;

import java.util.*;
import java.util.regex.*;

/**
 * What the name of a variable says about the size of its numbers. An income doesn't fit into a byte, and a yearly one often not into an int,
 * but income_group and ln_income do. A name is read word by word: there is no age in mortgage_debt and no end in expenditure.
 */
final class Names {
    private Names(){}
    private static final Pattern PARTS=Pattern.compile("[A-Z]?[a-z]+|[A-Z]+(?![a-z])");
    private static final String AMOUNTS="income|wage|salar|earn|sales|revenue|price|cost|expend|profit|consum|value|asset|loan|debt|amount|gdp|turnover|invest";
    private static final Pattern MONEY=Pattern.compile("(?:"+AMOUNTS+")\\w*|(?:hh|fam|tot|total|pc|pcap|per|net|gross|disp|farm|other|oth)inc|(?:hh|tot|total|food|nonfood|health|educ|fam|med|cons|pc)exp|(?:ingreso|gasto|salari|venta|precio|sueldo|depense|salair|revenu)\\w*|\\w+(?:income|wages?|salary|earnings|sales|revenue|prices?|costs?|expenditures?|profits?|consumption|assets?|loans?|debts?|gdp)"),
        LOGGED=Pattern.compile("(?:ln|log|l)(?:"+AMOUNTS+"|inc\\b)\\w*"),
        SMALLER=Pattern.compile("(?:has|have|got|any|no)(?:"+AMOUNTS+")\\w*|earners?|salaried|\\w+(?:group|grp|cat|class|quintile|quint|decile|tercile|quartile|rank|index|share|ratio|rate|dummy|bracket|band|months|years|code|type|growth|score)|(?:loan|asset|debt)age|[ptz]values?|learn\\w*|investigat\\w*");
    private static final Set<String> MORE=Set.of("inc","exports","export","imports","import","rent","rents","tax","taxes","pop","population","spending","spend","expenses","expense","savings","remittance","remittances","remitt","fees","payments","payroll","capital","equity","pension","pensions"),
        /** exp alone is experience as often as expenditure. */
        SPENT=Set.of("tot","total","food","nonfood","hh","pc","cons","annual","monthly","yearly"),
        SMALL=Set.of("group","groups","grp","cat","category","class","quintile","quintiles","quint","quantile","decile","deciles","tercile","quartile","percentile","pctile","pct","percent","bracket","band","rank","index","idx","share","shr","rate","ratio",
            "growth","dummy","flag","bin","any","has","got","gets","pays","owns","receives","sells","makes","is","code","id","type","source","grade","step","stage","freq","term","tenure","duration","maturity","age","status","test","score","wave","date","time","months","years","weeks","days","num","count",
            "yn","took","taken","applied","approved","rejected","purpose","reason","emp","employed","employee","employees","employment","worker","workers","job","jobs","weight","wt","hour","hourly","hr","ln","log","lg","z","std","zscore","k","thousand","thousands","thous","million","millions","mil","mln","billion","bn","educ"),
        LENT=Set.of("loan","loans","debt","debts","asset","assets","invest","investment","investments"),WHEN=Set.of("year","month","week","day","yr","start","end"),
        /** sales_per_worker is an amount, and workers is none. */
        PER=Set.of("worker","workers","employee","employees","emp","capita","person","hh","firm","acre","hectare","ha","member","adult");
    private static final Pattern BRIEF=Pattern.compile("(?i)\\w*(?:year|yr|date|day|month|week|age|time|dob|yob|born|birth|start|end|score|round|wave|rank|test|grade|hour|educ|height|weight|length|size|bmi|temp)\\w*"),
        SINCE=Pattern.compile("(?i)(?:\\w*_)?(?:born|birth|birthyear|birthyr|yearborn|yrborn|byear|byr|yob|dob|yearofbirth|hired|hire|hireyear|joined|joinyear|enrolled|enroled|enrolment|enrollment|married|graduated)(?:_\\w*)?|\\w*(?:yob|birthyear|byear)|(?:year|yr)_?(?:of_?)?(?:birth|hired?|joined|married|enrol\\w*|graduat\\w*)");
    private static final Pattern OWNED=Pattern.compile("(?i)(?:\\w+_)?(?:assets?|loans?|debts?)_?[1-9]\\d?");
    private static List<String> words(String v){List<String> out=new ArrayList<>();for(Matcher m=PARTS.matcher(v);m.find();)out.add(m.group().toLowerCase(Locale.ROOT));return out;}
    /** How large such a number is, about, if this is an amount of money and nothing makes it small. 0 for everything else. */
    static double amount(String v){
        // asset1 to asset9 ask whether a household has a radio, a bicycle and so on.
        List<String> w=words(v);boolean money=false,lent=false;if(OWNED.matcher(v).matches())return 0;
        for(int i=0;i<w.size();i++){
            String x=w.get(i);if(i>1&&w.get(i-1).equals("per")&&PER.contains(x))continue;if(SMALL.contains(x)||SMALLER.matcher(x).matches()||LOGGED.matcher(x).matches()||x.equals("p")&&w.size()==2&&w.get(1).startsWith("value"))return 0;
            boolean m=MONEY.matcher(x).matches()||MORE.contains(x)||x.equals("exp")&&w.stream().anyMatch(SPENT::contains);money|=m;lent|=m&&LENT.contains(x);
        }
        if(!money||lent&&WHEN.contains(w.get(w.size()-1)))return 0;
        return w.contains("daily")?300:w.contains("weekly")?1000:1e4;
    }
    private static final Pattern BY_LOG=Pattern.compile("(?i)_*(?:ln|log|lg).*|_*l_.*|_*l(?:"+AMOUNTS+"|inc|pay|rent|pop|cons|hour|hr|output|capital|labou?r|land|emp|export|import|exp|pc|hh|prod|quant|size|dist|area)\\w*|_*l(?!oan|and|ast|ate|eft|ost|oad|abs?$|ife|ine|ack|ist|ot|ow|en$|ag|at$|on$|ive|ong|oss)[a-z]{1,3}\\d*");
    /** ln_wage, lwage and lw are logarithms, and labor_cost, loan and land are not. */
    static boolean logarithm(String v){return BY_LOG.matcher(v).matches();}
    /** The difference of two of these fits into an int: gen int age = year - yob. */
    static boolean brief(String v){return amount(v)==0&&BRIEF.matcher(v).matches();}
    /** gen byte age = 2025 - born: somebody would have to be older than 100 years. For a firm that was founded in 1890 it is another matter. */
    static boolean person(String v){return SINCE.matcher(v).matches();}
}
