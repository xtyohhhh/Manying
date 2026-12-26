package cn.manying.player;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;
import org.junit.Test;

public class ScriptTest {
    private static final String header="[Events]\r\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n";
    private static final String ass=header+
            "Dialogue: 0,0:00:02.30,0:00:03.00,Default - up,岚,0,0,0,,{\\i1}雨停了,走吧。\\N{\\fnExample\\fs33}雨が止んだ\n"+
            "Dialogue: 0,0:00:00.00,0:00:04.00,op-CN,,0,0,0,,试音\n"+
            "Dialogue: 0,0:00:01.52,0:00:02.30,Default,橘,0,0,0,,走吗\\N还是等一等？\n"+
            "Dialogue: 0,0:00:03.00,0:00:04.00,Default,岚,0,0,0,,{\\p1}m 0 0 l 1 1{\\p0}好了\n"+
            "Dialogue: 0,0:00:04.00,0:00:03.00,Default,,0,0,0,,bad\n"+
            "Comment: 0,0:00:03.00,0:00:04.00,Default,,0,0,0,,note";
    @Test public void dualAndOrdering() throws Exception {
        Script s=Subtitles.parse(ass);
        assertEquals(4,s.size());assertEquals(3,s.dialogueCount());assertEquals(1,s.skipped);
        assertEquals(2,s.people.size());
        assertEquals("雨停了,走吧。",s.lines.get(2).text);
        assertEquals("雨が止んだ",s.lines.get(2).display(2));
        assertTrue(s.lines.get(2).top);
        assertEquals("走吗\n还是等一等？",s.lines.get(1).text);
        assertEquals("好了",s.lines.get(3).text);
    }
    @Test public void timingSeekAndOverlap() throws Exception {
        Script s=Subtitles.parse(ass);
        List<Script.Line> l=new ArrayList<>();
        s.active(2300,true,l);
        assertEquals(2,l.size());assertEquals(2300,l.get(1).start);
        s.active(2300,false,l);assertEquals(1,l.size());
        s.active(4000,true,l);assertTrue(l.isEmpty());
        s.active(1355,true,l);assertEquals(Script.SONG,l.get(0).kind);
        s.active(1355,false,l);assertTrue(l.isEmpty());
        s.active(-100,true,l);assertTrue(l.isEmpty());
        s.active(3900,true,l);assertEquals(2,l.size());
    }
    @Test public void optionalFieldsAndEncodings() throws Exception {
        String raw="[Events]\nFormat: Start, End, Actor, Text\nDialogue: 0:00:01.25,0:00:04.0,小鱼,海边";
        for(String charset:new String[]{"GB18030","UTF-16","UTF-8"}) {
            Script s=ScriptIO.load(new ByteArrayInputStream(raw.getBytes(Charset.forName(charset))));
            assertEquals("海边",s.lines.get(0).text);
            assertEquals("小鱼",s.people.get(s.lines.get(0).role).name);
        }
    }
    @Test public void srtAndVtt() throws Exception {
        Script s=Subtitles.parse("\uFEFF1\r\n00:00:03,166 --> 00:00:04,000\r\n<b>一次</b>\r\n换行\r\n\r\n2\r\n00:00:04,050 --> 00:00:05,040\r\n二");
        assertEquals(2,s.size());assertEquals(3166,s.lines.get(0).start);
        assertEquals("一次\n换行",s.lines.get(0).text);
        s=Subtitles.parse("WEBVTT\n\n00:02.050 --> 00:04.100 align:start\n<v 洋>测试</v>");
        assertEquals(4100,s.end());assertEquals("洋",s.people.get(s.lines.get(0).role).name);
    }
    @Test public void crossCutsAndOffscreen() {
        Script.Line l=new Script.Line(300,1300,"镜头","","",0,false);
        l.put(new Script.Point(400,.6f,.5f,.1f,false));
        l.put(new Script.Point(0,.2f,.2f,.1f,true));
        assertEquals(.4f,l.locate(500).x,.001f);
        l.put(new Script.Point(500,.9f,.8f,.1f,true));
        assertEquals(.6f,l.locate(799).x,.001f);
        assertEquals(.9f,l.locate(800).x,.001f);
        l.put(Script.Point.off(700));
        l.put(new Script.Point(950,.1f,.4f,.1f,false));
        assertNull(l.locate(1100));
        assertNull(l.locate(1300));
        assertNotNull(l.locate(1250));
        l.put(Script.Point.off(950));assertNull(l.locate(1250));
    }
    @Test public void localCorrectionKeepsLaterCutAndOffscreenState() {
        Script.Line line=new Script.Line(2500,6000,"镜头","","",0,false);
        line.mark(300,.2f,.45f,false);
        line.mark(1600,.8f,.50f,true);
        line.put(Script.Point.off(2500));
        line.mark(1610,.84f,.50f,false);
        assertEquals(.2f,line.locate(4099).x,.001f);
        assertEquals(.84f,line.locate(4100).x,.001f);
        assertNull(line.locate(5000));
        assertEquals(3,line.keys.size());
    }
    @Test public void exportRoundTrip() throws Exception {
        Script s=Subtitles.parse(ass);s.delay=-200;
        s.lines.get(2).put(new Script.Point(0,.23f,.66f,.12f,true));
        s.lines.get(2).put(Script.Point.off(300));
        s.lines.get(2).estimated=true;
        Script t=ScriptIO.decode(ScriptIO.encode(s));
        assertEquals(s.size(),t.size());assertEquals(s.delay,t.delay);
        assertEquals(s.people.keySet(),t.people.keySet());
        assertTrue(t.lines.get(2).estimated);
        assertEquals(.23f,t.lines.get(2).locate(2300).x,.0001f);
        assertNull(t.lines.get(2).locate(2600));
    }
    @Test public void invalidInput() {
        assertThrows(IOException.class,()->Subtitles.parse("not a subtitle"));
        assertThrows(IOException.class,()->ScriptIO.decode("{\"manying\":1,\"lines\":[{\"text\":\"a\",\"start\":0,\"end\":200,\"keys\":[[0,5,0.4]]}]}"));
        assertThrows(IOException.class,()->ScriptIO.decode("{\"manying\":2}"));
        assertEquals(-1,Subtitles.ms("22:59:60.1"));
    }
    @Test public void randomSeekMatchesSimpleReference() {
        Script s=new Script();
        Random r=new Random(100);List<Script.Line> found=new ArrayList<>();
        for(int i=0;i<1000;i++) {
            int start=r.nextInt(100000);
            s.lines.add(new Script.Line(start,start+1+r.nextInt(15000),"x","","",i%3,false));
        }
        s.index();
        for(int i=0;i<500;i++) {
            long t=r.nextInt(120000);boolean all=r.nextBoolean();
            List<Script.Line> expected=new ArrayList<>();
            for(Script.Line l:s.lines) if((all||l.kind==0)&&l.start<=t&&l.end>t) expected.add(l);
            s.active(t,all,found);
            assertEquals(expected,found);
        }
    }
    @Test public void draftDoesNotOverwriteLiveModel() throws Exception {
        Script original=Subtitles.parse(ass);
        Script draft=original.fork();
        Script.Line line=draft.lines.get(2).copy();
        line.text="改稿";line.estimated=true;
        line.put(new Script.Point(0,.34f,.47f,.1f,false));
        draft.lines.set(2,line);draft.referenceDuration=5040;
        Script reopen=ScriptIO.decode(ScriptIO.encode(draft));
        assertTrue(original.lines.get(2).keys.isEmpty());
        assertNotEquals("改稿",original.lines.get(2).text);
        assertEquals("改稿",reopen.lines.get(2).text);
        assertTrue(reopen.lines.get(2).estimated);
        assertFalse(reopen.lines.get(2).autoPoint);
        assertEquals(5040,reopen.referenceDuration);
    }
    @Test public void importedProjectTimeline() throws Exception {
        String file=System.getenv("MANYING_TEST_PROJECT");
        Script s;
        try(InputStream in=new FileInputStream(file==null?"src/main/assets/studio/demo.manying.json":file)){
            s=ScriptIO.load(in);
        }
        Script saved=ScriptIO.decode(ScriptIO.encode(s));
        int anchors=0,roles=0;
        for(int i=0;i<s.size();i++){
            Script.Line original=s.lines.get(i),reloaded=saved.lines.get(i);
            assertEquals(original.text,reloaded.text);
            assertEquals(original.alt,reloaded.alt);
            assertEquals(original.role,reloaded.role);
            assertEquals(original.keys.size(),reloaded.keys.size());
            assertEquals(original.avoid.size(),reloaded.avoid.size());
            assertEquals(original.estimated,reloaded.estimated);
            assertEquals(original.autoPoint,reloaded.autoPoint);
            if(original.hasAnchor())anchors++;
            if(!original.role.isEmpty())roles++;
            for(long t=original.start;t<original.end;t+=33){
                Script.Point a=original.locate(t),b=reloaded.locate(t);
                if(a==null)assertNull(b);
                else{
                    assertNotNull(b);
                    assertEquals(a.x,b.x,.0001f);
                    assertEquals(a.y,b.y,.0001f);
                    assertTrue(b.x>=0 && b.x<=1 && b.y>=0 && b.y<=1);
                }
            }
            assertNull(reloaded.locate(original.end));
        }
        System.out.println("Project: events="+s.size()+", speakers="+s.people.size()+", roleLines="+roles+", anchored="+anchors);
    }
    /** Optional media check: no private subtitle or video is checked into the repository. */
    @Test public void localScriptIntegrity() throws Exception {
        String path=System.getenv("MANYING_TEST_SUBTITLES");
        org.junit.Assume.assumeTrue(path!=null && !path.isEmpty());
        Script s;
        try(InputStream in=new FileInputStream(path)){s=ScriptIO.load(in);}
        Script out=ScriptIO.decode(ScriptIO.encode(s));
        assertEquals(s.size(),out.size());assertEquals(0,s.skipped);
        ArrayList<Script.Line> found=new ArrayList<>();
        for(Script.Line l:out.lines) {
            out.active(l.start,true,found);
            assertTrue(found.contains(l));
            out.active(l.end,true,found);
            assertFalse(found.contains(l));
        }
        int bilingual=0;
        for(Script.Line l:s.lines) if(!l.alt.isEmpty()) bilingual++;
        System.out.println("File: events="+s.size()+", dialogue="+s.dialogueCount()+", bilingual="+bilingual+", cast="+s.people.size());
    }
}
