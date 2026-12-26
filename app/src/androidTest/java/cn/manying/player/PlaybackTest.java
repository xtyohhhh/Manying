package cn.manying.player;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.media3.common.Player;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

/** Use the bundled short. These tests never need a device's photo, contacts, network or media library. */
@RunWith(AndroidJUnit4.class)
public class PlaybackTest {
    private Instrumentation instrumentation;
    private MainActivity activity;
    private void ui(Runnable r){instrumentation.runOnMainSync(r);}
    private void waitUntil(String message, BooleanSupplier predicate) {
        long until=SystemClock.elapsedRealtime()+30000;
        AtomicBoolean result=new AtomicBoolean();
        while(SystemClock.elapsedRealtime()<until){
            ui(()->result.set(predicate.getAsBoolean()));
            if(result.get())return;
            SystemClock.sleep(100);
        }
        fail(message);
    }
    private View named(View root,String name) {
        if(name.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return root;
        if(root instanceof TextView&&name.contentEquals(((TextView)root).getText()))return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                View answer=named(group.getChildAt(i),name);
                if(answer!=null)return answer;
            }
        }
        return null;
    }
    private void tap(String name){
        ui(()->{
            View view=named(activity.getWindow().getDecorView(),name);
            assertNotNull(name,view);assertTrue(name,view.performClick());
        });
    }
    @Before public void launch(){
        instrumentation=InstrumentationRegistry.getInstrumentation();
        Intent open=new Intent(instrumentation.getTargetContext(),MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity=(MainActivity)instrumentation.startActivitySync(open);
        tap("播放示例 末班车");
        waitUntil("demo failed to start",()->activity.player!=null &&
                activity.player.engine.getPlaybackState()==Player.STATE_READY &&
                activity.player.engine.getVideoSize().width>0 && activity.player.position()>150);
        ui(()->activity.player.pause());
    }
    @After public void finish(){
        if(activity!=null)ui(()->activity.finish());
    }
    @Test public void seekModesAndCancel() {
        PlayerScreen p=activity.player;
        ui(()->{
            assertTrue(p.duration()>=29990 && p.duration()<30100);
            p.seek(2200);
        });
        waitUntil("first seek",()->p.engine.getPlaybackState()==Player.STATE_READY);
        tap("下一句");
        waitUntil("second seek",()->p.engine.getPlaybackState()==Player.STATE_READY && Math.abs(p.position()-3485)<180);
        tap("普通");ui(()->assertEquals(1,p.bubbles.mode));
        tap("关闭");ui(()->assertEquals(2,p.bubbles.mode));
        tap("气泡");ui(()->assertEquals(0,p.bubbles.mode));
        ui(()->p.edit(p.script.lines.get(1)));
        waitUntil("edit",()->p.editor!=null&&p.editor.draft!=null);
        ui(()->{
            assertTrue(p.surface.getHolder().getSurface().isValid());
            assertNotNull(p.bubbles.preview);
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNull(p.editor);assertNull(p.bubbles.preview);
        });
        tap("返回首页");
        waitUntil("return to shelf",()->activity.player==null);
    }
    @Test public void privateStorageReopensWithoutVideoCopy() throws Exception {
        Library library=activity.library;
        Library.Work work=new Library.Work(UUID.randomUUID().toString(),"临时回归测试","asset:///studio/demo.mp4","fixture");
        Script test=Subtitles.parse("1\n00:00:01,000 --> 00:00:02,200\n测试用例");
        Script.Line line=test.lines.get(0);
        line.role=test.ensurePerson("甲");
        line.put(new Script.Point(0,.3f,.5f,.1f,true));
        try{
            library.save(work,test);
            Script loaded=library.load(library.find(work.id));
            assertEquals("甲",loaded.people.get(loaded.lines.get(0).role).name);
            assertEquals(.3f,loaded.lines.get(0).locate(1100).x,.001f);
            assertEquals("测试用例",loaded.lines.get(0).text);
        } finally {
            library.forget(work);
        }
    }
}
