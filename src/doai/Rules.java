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
            "USING","merge without using","LABELWORD","label name before its subcommand, or label typed twice","COMMA","number with a comma, as in 10,000");
        // Worth checking
        add("REPEAT","repeated command or possible variable name or abbreviation",
            "QUOTE","string open at the end of a line","CONT","/// with no next line","DELIM","missing semicolon",
            "END","program without end","MACRO","` without '","OPERATOR","===, => or =<","GEN","generate without =",
            "TYPO","probable misspelling","UNKNOWN","command not found","OPTSPELL","option spelling","OPTARG","option without its argument");
        // Runs, but the result may be wrong
        add("STORAGE","storage can round a value or make it missing","DATEUNIT","daily function given milliseconds");
        add("MISS","missing values can change a result or sample","OVERWRITE","missing inputs erase a value","FALLBACK","missing original blocks a fallback",
            "DUPVAR","variable generated twice","DUP","duplicates drop, force","MERGE","merge m:m","MERGEVAR","merge indicator already exists",
            "RESHAPE","reshape without i()","PRESERVE","a preserved copy is still active","VCE","unsupported or conflicting variance options","OVERLAP","recodes overlap",
            "DUPTEST","same test twice","ALWAYS","condition always true","NEVER","condition or branch never true","CHAIN","two comparisons in a row",
            "BARE","variable tested without a value","SELFREF","new variable computed from itself","STAR","comment hides code below it",
            "NOCHANGE","replace x = x changes nothing","SAMECODE","if and else run the same code","LABELVAR","value label stored as a description","ORDER","order within groups not fixed","LEFTOVER","local keeps text from an earlier loop",
            "GONE","variable renamed or dropped above","NEARNAME","name differs from the line above","ZEROFLAG","missing category becomes 0","UNITS","fallback in another unit","SCALE","ratio beside a percentage",
            "BOUNDARY","rounding above 100 percent","WHOLE","strict cutoff drops whole units","WEIGHT0","zero weight on a missing value",
            "KEYORDER","key compared before its suffix","CODEORDER","response code erased by cleanup",
            "USERPATH","path inside a user profile","ENCODING","garbled characters","LABEL80","label over 80 characters");
        add("REGEXCAP","capture can read a different match","REGEXREP","Unicode replacement uses a backslash before a group number",
            "REGEXVER","byte regex group, backreference or repetition depends on the compatibility version","IMPORTTYPE","numeric comparison on a string field");
        // Notes
        add("SSC","known package, not installed","BUNDLED","also ships with the project","LANG","command checks skip input rows or embedded code",
            "TWICE","variable listed twice","SEED","random draws can depend on the caller's state",
            "NOEXTEND","encode can add codes to a label","EPS","graph loses something in an EPS file","EXIT","lines after exit not checked","LIMIT","part of the code not checked","IGNORE","unknown code in an ignore comment");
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
