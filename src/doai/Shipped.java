package doai;

import java.util.*;

/**
 * The lowest and the highest number of each variable in the example data that come with Stata, and whether it holds whole numbers only.
 * This says nothing about missing values: a do-file that uses example data stands for one that will use other data.
 */
final class Shipped {
    private Shipped(){}
    private static final String[] DATA={
        "auto","74,make,price 3291 15906 w,mpg 12 41 w,rep78 1 5 w,headroom 1.5 5,trunk 5 23 w,weight 1760 4840 w,length 142 233 w,turn 31 51 w,displacement 79 425 w,gear_ratio 2.190000057220459 3.890000104904175,foreign 0 1 w",
        "auto2","74,make,price 3291 15906 w,mpg 12 41 w,rep78 1 5 w,headroom 1.5 5,trunk 5 23 w,weight 1760 4840 w,length 142 233 w,turn 31 51 w,displacement 79 425 w,gear_ratio 2.190000057220459 3.890000104904175,foreign 0 1 w",
        "autornd","74,make,weight 2000 5000 w,mpg 10 40 w",
        "bplong","240,patient 1 120 w,sex 0 1 w,agegrp 1 3 w,when 1 2 w,bp 125 185 w",
        "bpwide","120,patient 1 120 w,sex 0 1 w,agegrp 1 3 w,bp_before 138 185 w,bp_after 125 185 w",
        "cancer","48,studytime 1 39 w,died 0 1 w,drug 1 3 w,age 47 67 w,_st 1 1 w,_d 0 1 w,_t 1 39 w,_t0 0 0 w",
        "census","50,state,state2,region 1 4 w,pop 401851 23667902 w,poplt5 35998 1708400 w,pop5_17 91796 4680558 w,pop18p 271106 17278944 w,pop65p 11547 2414250 w,popurban 172735 21607606 w,medage 24.20000076293945 34.70000076293945,death 1604 186428 w,marriage 4437 210864 w,divorce 2142 133541 w",
        "citytemp","956,division 1 9 w,region 1 4 w,heatdd 0 10816 w,cooldd 0 4389 w,tempjan 2.200000047683716 72.5999984741211,tempjuly 58.09999847412109 93.5999984741211",
        "citytemp4","956,division 1 9 w,region 1 4 w,heatdd 0 10816 w,cooldd 0 4389 w,tempjan 2.200000047683716 72.5999984741211,tempjuly 58.09999847412109 93.5999984741211",
        "educ99gdp","10,country,public 0.699999988079071 1.5,private 0.1000000238418579 1.199999928474426",
        "gnp96","142,date 28 169 w,gnp96 3631.60009765625 9678.400390625",
        "lifeexp","68,region 1 3 w,country,popgrowth -0.5 3,lexp 54 79 w,gnppc 370 39980 w,safewater 28 100 w",
        "network1","77,id_c 1 11 w,x_c 3 3 w,y_c 0 10 w,edgecat 1 2 w,x_l 2 4 w,id_l 1 5 w,y_l 1 9",
        "network1a","77,id_c 1 11 w,x_c 3 3 w,y_c 0 10 w,edgecat 1 2 w,x_l 2 2 w,id_l 1 5 w,y_l 1 9 w,x_r 4 4 w,y_r 3.333333253860474 6.666666507720947,lab_r,lab_l",
        "nlsw88","2246,idcode 1 5159 w,age 34 46 w,race 1 3 w,married 0 1 w,never_married 0 1 w,grade 0 18 w,collgrad 0 1 w,south 0 1 w,smsa 0 1 w,c_city 0 1 w,industry 1 12 w,occupation 1 13 w,union 0 1 w,wage 1.00495183467865 40.74658966064453,hours 1 80 w,ttl_exp 0.115384615957737 28.88461494445801,tenure 0 25.91666603088379",
        "nlswide1","9,occ 1 13 w,count68 12 580 w,collgrad68 0 0.578125,age68 19.96491241455078 22.34615325927734,c_city68 0.265625 0.5256410241127014,union68,ttl_exp68 0.5247413516044617 1.354166626930237,tenure68 0.28594771027565 1.013888835906982,hours68 30.10526275634766 40.38095092773438,wage68 1.987857341766357 6.121874332427979,count88 28 733 w,collgrad88 0 0.8101851940155029,age88 38.99372863769531 40.53571319580078,c_city88 0.2142857164144516 0.3365384638309479,union88 0.0500000007450581 0.4873096346855164,ttl_exp88 8.710393905639648 14.11176776885986,tenure88 2.219135761260986 7.666277408599854,hours88 25.60714340209961 42.96268844604492,wage88 3.200493812561035 11.53927516937256",
        "pop2000","17,agestr,agegrp 1 17 w,total 4945367 22706664 w,white 4408597 17265996 w,black 346465 3205512 w,indian 14646 245677 w,asian 88183 986222 w,island 2155 38693 w,maletotal 1834897 11318696 w,malewhite 1643745 8631912 w,maleblack 116030 1627475 w,maleindian 5488 125260 w,maleasian 36339 484136 w,maleisland 907 20243 w,femtotal 3110470 11387968 w,femwhite 2764852 8634083 w,femblack 230435 1578037 w,femindian 9158 120417 w,femasian 51844 502086 w,femisland 1248 18450 w",
        "sandstone","6400,depth 7556 8061 w,northing 60840 89250 w,easting 29240 49610 w,collection 1 3 w",
        "sp500","248,date 14977 15340 w,open 965.7999877929688 1373.72998046875,high 984.5399780273438 1383.369995117188,low 944.75 1364.660034179688,close 965.7999877929688 1373.72998046875,volume 4103 23308.3,change -53.77001953125 64.2900390625",
        "surface","612,latitude 142 150,longitude 30 38.5,temperature 3.200000047683716 19.29999923706055,id 0 1 w,date",
        "tsline1","200,ar 0.1477479212415016 3.962993466632639,ma -0.6551073789596558 0.8368129134178162,lags 0 199 w",
        "tsline2","365,day 15341 15705 w,calories 3434.199951171875 4340.2001953125,ucalories 3534.199951171875 4440.2001953125,lcalories 3334.199951171875 4240.2001953125",
        "uslifeexp","100,year 1900 1999 w,le 39.09999847412109 76.69999694824219,le_male 36.59999847412109 73.9000015258789,le_female 42.20000076293945 79.5,le_w 39.79999923706055 77.30000305175781,le_wmale 37.09999847412109 74.5999984741211,le_wfemale 43.20000076293945 80,le_b 30.79999923706055 71.4000015258789,le_bmale 29.10000038146973 67.80000305175781,le_bfemale 32.5 74.80000305175781",
        "uslifeexp2","41,year 1900 1940 w,le 39.09999847412109 63.70000076293945",
        "voter","15,candidat 2 4 w,inc 1 5 w,frac 16 59 w,pfrac 2.08 12.3,pop 32219 190527 w",
        "xtline1","1095,person 1 3 w,day 15341 15705 w,calories 3617.60009765625 5069.7998046875"
    };
    /** The variables of sysuse auto and so on, or null for a name that is not known. */
    static Table table(String name){
        for(int i=0;i<DATA.length;i+=2)if(DATA[i].equals(name)){
            String[] w=DATA[i+1].split(",");Table t=Table.empty();t.n=Range.at(Double.parseDouble(w[0]));
            for(int k=1;k<w.length;k++){
                String[] x=w[k].split(" ");Range r=x.length<3?Range.ANY:Range.of(Double.parseDouble(x[1]),Double.parseDouble(x[2]));if(x.length>3)r=r.wholes();
                Table.Val v=new Table.Val(r.miss(Range.OPEN).lent(true));v.came=!r.text();v.base=true;t.vars.put(x[0],v);
            }
            return t;
        }
        return null;
    }
}
