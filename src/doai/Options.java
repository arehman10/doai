package doai;

import java.util.*;
import java.util.regex.*;

/**
 * The options that doAI reads itself, and those that change no value and leave no observation out. With any other option on the line nobody knows
 * what the command leaves behind, so nothing that it makes counts as proof. The capital letters are the shortest form that Stata takes.
 */
final class Options {
    private Options(){}
    private static final Map<String,List<String>> KNOWN=new HashMap<>();
    private static void of(String commands,String options){for(String c:commands.split(" "))KNOWN.computeIfAbsent(c,k->new ArrayList<>()).addAll(Arrays.asList(options.split(" ")));}
    private static final String SHOW="Level NOLOg LOg NOHEader NOTABle NOCI NOPValues NOOMITted OMITted VSQUISH NOEMPTYcells BASElevels ALLBASElevels NOFVLABel FVWRAP FVWRAPON CFORMAT PFORMAT SFORMAT NOLSTRETCH COEFLegend COLlinear DIFficult TECHnique ITERate TOLerance LTOLerance NRTOLerance NONRTOLerance GRADient HESSian SHOWSTEP TRace FROM TITLE CORMATRIX DEPNAME NOHEAD MSE1 PLUS";
    static{
        of("generate","Before After");of("replace","NOPromote");
        of("assert","Rc0 Null Fast");of("sort","STABLE");of("gsort","Mfirst Generate");
        of("order aorder move","FIRST LAST Before After ALPHAbetic SEQuential");
        of("rename","ADDNUMber RENUMber Sort Dryrun R Upper Lower Proper");
        of("mark","ZEROweight NOBY STROK NOVarlist");of("marksample","ZEROweight NOBY STROK NOVarlist");of("markout","STROK");
        of("use","CLEAR NOLabel REPLACE");of("sysuse webuse","CLEAR REPLACE PREFIX");
        of("save saveold","REPLACE NOLabel ORPHANS ALL EMPTYOK Version");
        of("import insheet","CLEAR SHeet FIRSTrow CASE CELLRAnge Delimiters VARNames ENCoding BINDQuotes ASDOUBLE ASFLOAT ROWRange COLRange MAXQUOTEDROWS STRIPQuotes DOUBLE NAMES COMMA TAB LOCALE FAVORstrfixed EMPTYLines THREADS ALLSTRing NUMERICcols STRINGcols PARSELocale DECIMALSeparator GROUPSeparator CHARset");
        of("newey","FORCE T");
        of("export outsheet","REPLACE SHeet SHEETREPlace SHEETMODify FIRSTrow NOLabel CELL Delimiter NOVARNames DATAFmt Quote KEEPCELLFmt NONAMES NOQUOTE COMMA");
        of("merge","GENerate NOGENerate NOLabel NONOTEs UPDATE REPLACE NOREPort ASSERT KEEP KEEPUSing SORTED NOKEEP SORT UNIQUE UNIQMASTER UNIQUSING NOSUMMARY _MERGE FORCE");
        of("append","GENerate NOLabel NONOTEs KEEP");of("joinby","UNMatched _Merge NOLabel UPDATE REPLACE");
        of("collapse","BY CW FAST");of("stack","INTO Group CLEAR Wide");of("contract","Freq CFreq Percent CPercent FLOAT FORMAT Zero NOMISS");
        of("reshape","I J STRING");of("expand","Generate");of("insobs","After Before");of("expandcl","CLuster GENerate");
        of("bsample","STRata CLuster IDcluster Weight");of("isid","Missok Sort");of("sample","Count BY");
        of("duplicates","Generate FORCE CLEAN NOLabel ABbreviate FAST Table DISPLAY HEADER NOHEADER DIVIDER SEPARATOR SEPBY NOOBS STRING COMPRESS NOCOMPRESS");
        of("tsset xtset","DELta Format NOQUERY Clocktime Daily Weekly Monthly Quarterly Halfyearly Yearly Generic CLEAR");
        of("tsfill","Full");of("fillin","");of("tsappend","ADD LAST TSFMT PANEL");
        of("xtile pctile","Nquantiles Cutpoints CUTOffs ALTdef Genp");of("cumul","Generate Freq EQual BY");
        of("encode","Generate Label NOExtend");of("decode","Generate MAXLength");
        of("destring","Generate REPLACE Ignore FORCE FLOAT PERCENT DPCOMMA");of("tostring","Generate REPLACE FORCE Format");
        of("recode","Generate PREfix INTO COPYrest Label Test");of("mvencode","MV Override");of("mvdecode","MV");of("clonevar","");
        of("ipolate","Generate Epolate BY");of("separate","BY Generate SEQuential SHORTlabel VERYSHORTlabel");
        of("tssmooth","REPLACE Window Weights Parms SAmp0 S0 SN0_0 SN0_V SN0_S SNPERIOD Forecast Period ADDitive NORMalize FROM SNTimevar ALTstarts DIFficult TRace NOLOg LOg ITERate");
        of("winsor2","Suffix REPLACE Trim Cuts BY Label");of("winsor","Generate P H HIGHonly LOWonly");
        of("drawnorm","CLEAR N Means SDs COV CORR CStorage Double SEED FORCEPSD");of("svmat","Names");
        of("summarize","Detail MEANonly Format SEParator Display VSQUISH NOFvlabel FVWRAP FVWRAPON NOEMPTYcells BASElevels ALLBASElevels");
        of("_pctile","Percentiles Nquantiles ALTdef");of("centile","Centile CCi Normal Meansd Level");
        of("levelsof","Clean Local MISSing Separator HEXadecimal MATCELL MATROW");
        of("postfile","EVERY REPLACE");of("frlink","GENerate FRame");of("frget","FROM PREFIX SUFFIX");
        of("splitsample","Generate CLuster BALance NSPLIT SPLIT RSEED VALUES STRok SHOW PERCent");of("stfill","Baseline Forward Both NOSHow");of("recast","FORCE");
        of("simulate bootstrap jackknife permute","Reps SAVing NODOTS DOTS NOIsily TRace TItle SEED DOUBLE EVERY REPLACE NOLegend VERBose STRata CLuster IDcluster SIze NOLOg Level NOHeader NOTABle");
        of("statsby","BY Total SUBsets SAVing CLEAR NOIsily NODOTS DOTS TRace NOLegend FORCEdrop DOUBLE Verbose EVERY REPLACE");
        // A model: what stands here changes no prediction, or doAI asks for the variables in it.
        of("regress areg xtreg ivregress ivreg2 newey prais tobit intreg qreg rreg cnsreg truncreg anova mixed heckman reghdfe logit logistic probit cloglog fracreg betareg ologit oprobit mlogit melogit meprobit poisson nbreg zip zinb stcox streg glm pca factor xtlogit xtprobit xtpoisson xtnbreg bsqreg sqreg iqreg",
            SHOW+" VCE Robust CLuster NOConstant Constant OFFset Exposure Absorb FE RE BE MLE PA BEta EForm OR IRr HR NOHR LINK Family Hascons TSSCONS SMALL FIRST FFIRST Constraints ASIS IRLS SCAle DISP SCORE Quantile LAG LL UL Inflate PROBIT VUONG FORCEVUONG ZIP Components FActors MINEigen PCf PF IPF ML MEans COVariance Baseoutcome RRR TIme Distribution ANCillary FRAILTY SHared NOSHow TR EFRon BREslow EXACTM EXACTP SELect TWOstep REML INTMethod INTPoints GMM LIML WMATRIX Center IGMM PERFECT SAVING Reps SEED NODOTS DOTS CORC SSEsearch RHOtype SEPARATOR OLS SA THeta KEEPSINGletons NOABSorb STrata NOHeader DEPname SFormat NOLSTRetch VFactor WLSiter NOLog ALTDIVisor NOVCE CORR NMP");
    }
    private static final Pattern WORD=Pattern.compile("[A-Za-z_]\\w*");
    private static final Set<String> PREFIXES=Set.of("simulate","bootstrap","jackknife","permute","statsby");
    /** Whether something behind the comma is neither read nor harmless. */
    static boolean odd(String cmd,String options){
        List<String> known=KNOWN.get(cmd);if(known==null)return false;int n=options.length();
        for(int i=0;i<n;){
            char c=options.charAt(i);if(c<=' '||c==','){i++;continue;}
            // simulate m = r(m), reps(20): myprog. The options end at the colon.
            if(c==':'&&PREFIXES.contains(cmd))return false;
            Matcher m=WORD.matcher(options).region(i,n);if(!m.lookingAt())return true;
            String w=m.group();if(known.stream().noneMatch(x->takes(x,w)))return true;
            i=m.end();while(i<n&&options.charAt(i)<=' ')i++;
            if(i<n&&options.charAt(i)=='('){int depth=0;for(;i<n;i++){char x=options.charAt(i);if(x=='(')depth++;else if(x==')'&&--depth==0){i++;break;}}}
        }
        return false;
    }
    private static boolean takes(String name,String w){
        int least=0;while(least<name.length()&&!(name.charAt(least)>='a'&&name.charAt(least)<='z'))least++;
        return w.length()>=least&&w.length()<=name.length()&&name.regionMatches(true,0,w,0,w.length());
    }
}