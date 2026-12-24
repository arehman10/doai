package doai;

import java.util.*;
import java.util.regex.*;

/** Every rule code in one place. The help file repeats this table, and a test compares the two. */
final class Rules {
    static final Map<String,String> ALL=new LinkedHashMap<>();
    private static void add(String... pairs){for(int i=0;i<pairs.length;i+=2)ALL.put(pairs[i],pairs[i+1]);}
    static {
        // Likely to stop with an error
        add("ASSIGN","== where = is needed","EQ","= where == is needed","EXPR","no expression after =",
            "IF","nothing after if","OP","condition ends in an operator","PAIR","unmatched ( ) or [ ]",
            "OPEN","{ with no }","CLOSE","} with no {","INLINE","code after { on the same line","AFTER","code after } on the same line",
            "COMMENT","/* with no */","DSTYLE","display style after as","LOADOPT","code joined to the clear option",
            "LOOP","loop header with no {","EACH","foreach without in or of","EACHNAME","no macro name after of local",
            "EACHTYPE","list type after of","FORHEADER","forvalues without name =","FORIN","forvalues with in or of",
            "FORLIST","forvalues given a list","FORRANGE","forvalues range","SUMOPT","detail with meanonly",
            "USING","merge without using","REPEAT","command typed twice");
        // Worth checking
        add("QUOTE","string open at the end of a line","CONT","/// with no next line","DELIM","missing semicolon",
            "END","program without end","MACRO","` without '","OPERATOR","===, => or =<","GEN","generate without =",
            "TYPO","probable misspelling","UNKNOWN","command not found","OPTSPELL","option spelling","OPTARG","option without its argument");
        // Runs, but the result may be wrong
        add("MISS","missing passes > or >=","OVERWRITE","missing inputs erase a value","FALLBACK","missing original blocks a fallback",
            "DUPVAR","variable generated twice","DUP","duplicates drop, force","MERGE","merge m:m","MERGEVAR","merge indicator already exists",
            "RESHAPE","reshape without i()","PRESERVE","preserve twice","VCE","two variance estimators","OVERLAP","recodes overlap",
            "DUPTEST","same test twice","ZEROFLAG","missing category becomes 0","UNITS","fallback in another unit","SCALE","ratio beside a percentage",
            "BOUNDARY","rounding above 100 percent","WHOLE","strict cutoff drops whole units","WEIGHT0","zero weight on a missing value",
            "KEYORDER","key compared before its suffix","CODEORDER","response code erased by cleanup",
            "USERPATH","path inside a user profile","ENCODING","garbled characters","LABEL80","label over 80 characters");
        // Notes
        add("SSC","known package, not installed","BUNDLED","also ships with the project","LANG","embedded block skipped",
            "EXIT","lines after exit not checked","LIMIT","size limit reached","IGNORE","unknown code in an ignore comment");
        // Across files, with doai scan
        add("CODEGAP","category missing from a mapping","CODEMEAN","categories change meaning","COUNTBASE","count and estimate weights differ",
            "DOUBLEBASE","share applied twice","EMPTYAND","condition no case can meet","MEDWEIGHT","rescaled weights and medians",
            "PAIRGAP","break in paired categories","PCTAMOUNT","units of a percentage product","PCTFALL","fraction mixed with percentages",
            "SPECIALUSE","response code used after cleanup","ZEROCASE","zero has no branch","FLOWLIMIT","project limit reached",
            "HASH","checksum differs","HASHREAD","file not verified","HASHROW","manifest row not valid","ABSENT","listed files absent");
    }
    private static final Pattern WORD=Pattern.compile("[^\\s,]+");
    /** Codes typed in ignore(). A misspelled code must not silently ignore nothing. */
    static Set<String> parse(String option){
        Set<String> out=new HashSet<>();
        Matcher m=WORD.matcher(option);
        while(m.find()){
            String code=m.group().toUpperCase(Locale.ROOT);
            if(!ALL.containsKey(code))throw new IllegalArgumentException("Unknown rule "+m.group()+". See help doai##rules for the codes.");
            out.add(code);
        }
        return out;
    }
    private Rules(){}
}
