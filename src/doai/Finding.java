package doai;

import java.util.*;

final class Finding {
    enum Level { ERROR, WARNING, NOTE;
        String label(){return this==ERROR?"Error":this==WARNING?"Warning":"Note";}
    }
    final int line,start,end;
    final Level level;
    final String code,title,detail,fix;
    Finding(int line,int start,int end,Level level,String code,String title,String detail,String fix) {
        this.line=line;this.start=start;this.end=end;this.level=level;this.code=code;
        this.title=title;this.detail=detail;this.fix=fix;
    }
    Finding move(int n,int offset){return new Finding(line+n,start+offset,end+offset,level,code,title,detail,fix);}
    static final Comparator<Finding> ORDER=Comparator.comparingInt((Finding f)->f.line).thenComparing(f->f.level).thenComparingInt(f->f.start);
    @Override public String toString(){return line+" "+code+" "+title;}
    static String quantity(long count,String noun){return count+" "+noun+(count==1?"":"s");}
    static String summary(long errors,long warnings,long notes){
        return quantity(errors,"error")+", "+quantity(warnings,"warning")+", "+quantity(notes,"note");
    }
    static int nextLine(List<Finding> all,int line,boolean back){
        if(all.isEmpty())return 0;
        if(back){for(int i=all.size()-1;i>=0;i--)if(all.get(i).line<line)return all.get(i).line;return all.get(all.size()-1).line;}
        for(Finding f:all)if(f.line>line)return f.line;
        return all.get(0).line;
    }
}
