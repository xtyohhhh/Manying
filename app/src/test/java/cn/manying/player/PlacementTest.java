package cn.manying.player;

import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlacementTest {
    @Test public void sameShotTwoPeople() {
        for(float width:new float[]{336,412,854,1280,1920}){
            float h=width*9/16;
            List<Placement.Box> heads=Arrays.asList(new Placement.Box(.13f*width,.45f*h,.4f*width,.78f*h),
                    new Placement.Box(.57f*width,.45f*h,.86f*width,.78f*h));
            List<Placement.Box> used=new ArrayList<>();
            for(float x:new float[]{.28f,.74f}) {
                Script.Point p=new Script.Point(0,x,.67f,.16f,true);
                Placement.Box b=Placement.choose(width,h,.411f*width,.246f*h,h*.04f,p,false,heads,used,null);
                for(Placement.Box head:heads) assertEquals(0,b.overlap(head),.001f);
                for(Placement.Box old:used) assertEquals(0,b.overlap(old),.001f);
                assertTrue(Placement.safeTail(b,width*x,h*.67f,h,heads,used));
                used.add(b);
            }
        }
    }
    @Test public void noTailThroughAnotherFace() {
        Placement.Box other=new Placement.Box(45,19,66,39);
        Placement.Box bubble=new Placement.Box(5,20,30,40);
        assertFalse(Placement.safeTail(bubble,80,32,100,List.of(other),List.of()));
        assertTrue(Placement.safeTail(bubble,80,32,100,List.of(),List.of()));
    }
    @Test public void guardsWithinScreenForEdgeAnchors() {
        for(float w:new float[]{240,320,680}) for(float h:new float[]{170,400,800}){
            for(float x:new float[]{0,.35f,.5f,.99f,1})for(float y:new float[]{0,.6f,1}){
                Placement.Box b=Placement.choose(w,h,150,56,7,new Script.Point(0,x,y,.11f,false),
                        false,List.of(),List.of(),null);
                assertTrue(b.l>=7 && b.r<=w-6.99f && b.t>=7 && b.b<=h-6.99f);
            }
        }
    }
    @Test public void originalShort() throws Exception {
        Script s;
        try(InputStream input=new FileInputStream("src/main/assets/studio/demo.manying.json")){
            s=ScriptIO.load(input);
        }
        assertEquals(10,s.size());
        assertEquals(3,s.people.size());
        Script.Line cross=s.lines.get(7);
        assertTrue(cross.locate(22599).x<.5f);
        assertTrue(cross.locate(22600).x>.5f);
        assertNull(s.lines.get(6).locate(19100));
        assertFalse(ScriptIO.decode(ScriptIO.encode(s)).lines.get(0).avoid.isEmpty());
        // Simulate the complete 30 s video at its native 18 fps.
        List<Script.Line> active=new ArrayList<>();
        int doubleCount=0;
        for(int i=0;i<540;i++){
            long t=Math.round(i*1000./18);
            s.active(t,true,active);
            if(active.size()>1) doubleCount++;
            List<Placement.Box> placed=new ArrayList<>();
            for(Script.Line l:active){
                List<Placement.Box> guards=new ArrayList<>();
                for(Script.Guard r:l.avoid){
                    if(t-l.start>=r.from && t-l.start<r.until)
                        guards.add(new Placement.Box(r.left*960,r.top*540,r.right*960,r.bottom*540));
                }
                Script.Point anchor=l.locate(t);
                Placement.Box b=Placement.choose(960,540,365,120,20,anchor,l.top,guards,placed,null);
                for(Placement.Box f:guards)assertEquals(0,b.overlap(f),.001f);
                for(Placement.Box old:placed)assertEquals(0,b.overlap(old),.001f);
                if(anchor!=null)assertTrue(Placement.safeTail(b,anchor.x*960,anchor.y*540,540,guards,placed));
                placed.add(b);
            }
        }
        assertTrue(doubleCount>0);
    }
}
