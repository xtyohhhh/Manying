package cn.manying.player;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Manying projects contain subtitle data only. Media locations and permissions remain private. */
final class ScriptIO {
    private static void check(boolean ok,String message) throws IOException {
        if(!ok) throw new IOException(message);
    }

    static Script load(InputStream stream) throws IOException {
        String s=Subtitles.read(stream);
        if(!s.trim().startsWith("{")) return Subtitles.parse(s);
        return decode(s);
    }
    static Script decode(String text) throws IOException {
        try {
            JSONObject root=new JSONObject(text);
            check(root.getInt("manying")==1,"无法打开此版本的漫映工程");
            Script script=new Script();
            script.delay=root.optInt("delay",0);
            script.referenceDuration=root.optLong("duration",0);
            check(script.referenceDuration>=0 && script.referenceDuration<=Script.MAX_MS,"视频时长无效");
            check(Math.abs((long)script.delay)<=300000,"字幕偏移超出范围");
            JSONArray persons=root.optJSONArray("people");
            if(persons!=null) {
                check(persons.length()<=Script.MAX_PERSONS,"角色过多");
                for(int i=0;i<persons.length();i++) {
                    JSONObject obj=persons.getJSONObject(i);
                    String id=obj.getString("id"),name=obj.getString("name").trim();
                    int color=obj.optInt("color",i%8),shape=obj.optInt("shape",0);
                    check(!id.isEmpty() && id.length()<=64 && !name.isEmpty() && name.length()<=48 &&
                            color>=0 && color<8 && shape>=0 && shape<=3 && !script.people.containsKey(id),"工程中的角色无效或重复");
                    script.people.put(id,new Script.Person(id,name,color,shape));
                }
            }
            JSONArray lines=root.getJSONArray("lines");
            check(lines.length()>0 && lines.length()<=Script.MAX_LINES,"没有台词或台词数量过多");
            for(int i=0;i<lines.length();i++) {
                JSONObject item=lines.getJSONObject(i);
                long start=item.getLong("start"),end=item.getLong("end");
                int kind=item.optInt("kind",0);
                String say=item.getString("text").trim(),alt=item.optString("alt","").trim(),role=item.optString("role","");
                check(start>=0 && start<end && end<=Script.MAX_MS && kind>=0 && kind<=2 && !say.isEmpty() &&
                        say.length()<=Script.MAX_TEXT && alt.length()<=Script.MAX_TEXT &&
                        (role.isEmpty()||script.people.containsKey(role)),"第 "+(i+1)+" 句时间、台词或角色有误");
                Script.Line l=new Script.Line(start,end,say,alt,role,kind,item.optBoolean("top",false));
                l.estimated=item.optBoolean("estimated",false);
                l.autoPoint=item.optBoolean("autoPoint",l.estimated&&item.has("keys"));
                JSONArray keys=item.optJSONArray("keys");
                if(keys!=null) {
                    check(keys.length()<=Script.MAX_KEYS,"单句定位点过多");
                    for(int j=0;j<keys.length();j++) {
                        JSONArray k=keys.getJSONArray(j);
                        long at=k.getLong(0);
                        check(at>=0 && at<=end-start,"定位点时间无效");
                        if(k.length()==1) l.put(Script.Point.off(at));
                        else {
                            float x=(float)k.getDouble(1),y=(float)k.getDouble(2),r=(float)k.optDouble(3,0.095);
                            check(x>=0 && x<=1 && y>=0 && y<=1 && r>=0 && r<=1,"定位坐标超出画面");
                            l.put(new Script.Point(at,x,y,r,k.optBoolean(4,false)));
                        }
                    }
                }
                JSONArray zones=item.optJSONArray("avoid");
                if(zones!=null) {
                    check(zones.length()<=512,"画面避让区域过多");
                    for(int j=0;j<zones.length();j++) {
                        JSONArray z=zones.getJSONArray(j);
                        long a=z.getLong(0),b=z.getLong(1);
                        float x=(float)z.getDouble(2),y=(float)z.getDouble(3);
                        float r=(float)z.getDouble(4),d=(float)z.getDouble(5);
                        check(a>=0 && b<=end-start && a<b && x>=0 && y>=0 && x<r && y<d && r<=1 && d<=1,"避让区域无效");
                        l.avoid.add(new Script.Guard(a,b,x,y,r,d));
                    }
                }
                script.lines.add(l);
            }
            script.index();
            return script;
        } catch(JSONException | IllegalArgumentException bad) {
            throw new IOException("工程结构损坏，请重新选择漫映 JSON 或字幕",bad);
        }
    }

    static String encode(Script script) throws IOException {
        try {
            JSONArray people=new JSONArray(),lines=new JSONArray();
            for(Script.Person person:script.people.values()) {
                people.put(new JSONObject().put("id",person.id).put("name",person.name)
                        .put("color",person.color).put("shape",person.shape));
            }
            for(Script.Line l:script.lines) {
                JSONObject obj=new JSONObject().put("start",l.start).put("end",l.end).put("text",l.text);
                if(!l.alt.isEmpty()) obj.put("alt",l.alt);
                if(!l.role.isEmpty()) obj.put("role",l.role);
                if(l.top) obj.put("top",true);
                if(l.kind!=0) obj.put("kind",l.kind);
                if(l.estimated) obj.put("estimated",true);
                if(l.autoPoint||l.estimated) obj.put("autoPoint",l.autoPoint);
                if(!l.keys.isEmpty()) {
                    JSONArray keys=new JSONArray();
                    for(Script.Point pt:l.keys) {
                        JSONArray k=new JSONArray().put(pt.at);
                        if(pt.visible()) k.put((double)pt.x).put((double)pt.y).put((double)pt.radius).put(pt.cut);
                        keys.put(k);
                    }
                    obj.put("keys",keys);
                }
                if(!l.avoid.isEmpty()) {
                    JSONArray zones=new JSONArray();
                    for(Script.Guard r:l.avoid) zones.put(new JSONArray().put(r.from).put(r.until)
                            .put((double)r.left).put((double)r.top).put((double)r.right).put((double)r.bottom));
                    obj.put("avoid",zones);
                }
                lines.put(obj);
            }
            String out=new JSONObject().put("manying",1).put("duration",script.referenceDuration)
                    .put("delay",script.delay).put("people",people).put("lines",lines).toString();
            if(out==null || out.getBytes(StandardCharsets.UTF_8).length>Subtitles.MAX_BYTES)
                throw new IOException("工程超过 8 MB，请分集编辑");
            return out;
        } catch(JSONException bad) {throw new IOException("无法保存字幕数据",bad);}
    }
}
