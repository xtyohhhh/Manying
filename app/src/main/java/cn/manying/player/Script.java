package cn.manying.player;

import java.util.*;

/** Time stamps are in milliseconds on the subtitle clock, before the user's delay. */
public final class Script {
    static final int MAX_LINES=30000, MAX_PERSONS=256, MAX_KEYS=512, MAX_TEXT=1200;
    static final long MAX_MS=604800000L;
    static final int DIALOGUE=0, SONG=1, NOTE=2;
    static final int ROUND=0, CLOUD=1, BURST=2, PANEL=3;
    final List<Line> lines=new ArrayList<>();
    final LinkedHashMap<String,Person> people=new LinkedHashMap<>();
    int skipped, delay;
    long referenceDuration;
    private long[] longest=new long[0];

    static class Person {
        final String id;
        String name;
        int color,shape;
        Person(String id,String name,int color,int shape) {
            this.id=id; this.name=name; this.color=color; this.shape=shape;
        }
    }
    /** Normalized coordinates belong to the video rectangle, not the screen. */
    static final class Point {
        final long at;
        final float x,y,radius;
        final boolean cut;
        Point(long at,float x,float y,float radius,boolean cut) {
            this.at=at; this.x=x; this.y=y; this.radius=radius; this.cut=cut;
        }
        static Point off(long at) { return new Point(at,-1,-1,0,true); }
        boolean visible() { return x>=0 && y>=0; }
    }
    static final class Guard {
        final long from,until;
        final float left,top,right,bottom;
        Guard(long from,long until,float left,float top,float right,float bottom) {
            this.from=from; this.until=until;
            this.left=left; this.top=top; this.right=right; this.bottom=bottom;
        }
    }
    static final class Line {
        final long start,end;
        String text,alt,role;
        int kind;
        boolean top,estimated,autoPoint;
        final ArrayList<Point> keys=new ArrayList<>();
        final ArrayList<Guard> avoid=new ArrayList<>();

        Line(long start,long end,String text,String alt,String role,int kind,boolean top) {
            this.start=start; this.end=end; this.text=text; this.alt=alt;
            this.role=role; this.kind=kind; this.top=top;
        }
        String display(int language) {
            if (language==1 && !alt.isEmpty()) return text+"\n"+alt;
            if (language==2 && !alt.isEmpty()) return alt;
            return text;
        }
        Line copy() {
            Line l=new Line(start,end,text,alt,role,kind,top);
            l.estimated=estimated; l.autoPoint=autoPoint; l.keys.addAll(keys); l.avoid.addAll(avoid);
            return l;
        }
        boolean hasAnchor() {
            for(Point p:keys)if(p.visible())return true;
            return false;
        }
        /** Snap near an existing point only in the same visible stretch. Preserve cuts and future keys. */
        void mark(long offset,float x,float y,boolean newShot){
            long t=Math.max(0,Math.min(end-start-1,offset));
            if(keys.isEmpty()&&!newShot)t=0;
            boolean cut=newShot||t==0;
            if(!newShot){
                long nearest=85,at=t;
                for(Point key:keys){
                    if(key.at>t&&key.cut)break;
                    if(!key.visible()&&key.at<=t){nearest=85;at=t;continue;}
                    long gap=Math.abs(t-key.at);
                    if(key.visible()&&gap<nearest){at=key.at;nearest=gap;cut=key.cut;}
                }
                t=at;
            }
            put(new Point(t,x,y,.112f,cut));
        }
        /** Key times are relative to this sentence. Do not glide across edits or disappearances. */
        Point locate(long time) {
            if(time<start || time>=end || keys.isEmpty()) return null;
            long t=time-start;
            int low=0,high=keys.size();
            while(low<high) {
                int m=(low+high)>>>1;
                if(keys.get(m).at<=t) low=m+1; else high=m;
            }
            if (low==0) return null;
            Point a=keys.get(low-1);
            if (!a.visible()) return null;
            if (low==keys.size()) return a;
            Point b=keys.get(low);
            if (b.cut || !b.visible() || t==a.at) return a;
            float f=(float)(t-a.at)/(b.at-a.at);
            return new Point(t,a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f,
                    a.radius+(b.radius-a.radius)*f,false);
        }
        void put(Point point) {
            int i=0;
            while(i<keys.size() && keys.get(i).at<point.at) i++;
            if(i<keys.size() && keys.get(i).at==point.at) keys.set(i,point);
            else if(keys.size()<MAX_KEYS) keys.add(i,point);
            else throw new IllegalStateException("本句定位点已满，请先删减");
        }
    }

    String ensurePerson(String name) {
        name=name.trim();
        if(name.isEmpty() || name.length()>48) return "";
        for(Person p:people.values()) if(p.name.equals(name)) return p.id;
        if(people.size()>=MAX_PERSONS) return "";
        int n=people.size()+1;
        while(people.containsKey("p"+n)) n++;
        String id="p"+n;
        people.put(id,new Person(id,name,people.size()%8,ROUND));
        return id;
    }
    void index() {
        lines.sort(Comparator.comparingLong(l->l.start));
        longest=new long[lines.size()];
        for(int i=0;i<lines.size();i++) longest[i]=Math.max(i==0?0:longest[i-1],lines.get(i).end);
    }
    int size() { return lines.size(); }
    // Editing is copy-on-write. Only replace the live model after AtomicFile succeeded.
    Script fork() {
        Script result=new Script();
        result.lines.addAll(lines);
        result.people.putAll(people);
        result.delay=delay;
        result.skipped=skipped;
        result.referenceDuration=referenceDuration;
        result.longest=longest; // Times don't change when a label, colour or anchor is edited.
        return result;
    }
    long end() { return size()==0 ? 0 : longest[size()-1]; }
    int dialogueCount() {
        int n=0;
        for(Line l:lines) if(l.kind==DIALOGUE) n++;
        return n;
    }
    int before(long ms) {
        int lo=0,hi=lines.size();
        while(lo<hi) {
            int m=(lo+hi)>>>1;
            if(lines.get(m).start<=ms) lo=m+1; else hi=m;
        }
        return lo-1;
    }
    // Prefix maximum end times keep overlapping long cues visible after short ones end.
    void active(long ms,boolean all,List<Line> out) {
        out.clear();
        for(int i=before(ms);i>=0 && longest[i]>ms;i--) {
            Line l=lines.get(i);
            if(l.end>ms && (all||l.kind==DIALOGUE)) out.add(l);
        }
        Collections.reverse(out);
    }
}
