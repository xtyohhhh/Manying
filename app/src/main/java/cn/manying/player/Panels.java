package cn.manying.player;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Locale;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Tracks;

/** Secondary operations share a small dialog presentation so the film is never replaced by a settings page. */
final class Panels {
    final PlayerScreen p;
    final MainActivity a;
    final Ui u;
    Panels(PlayerScreen owner){p=owner; a=p.a;u=p.u;}
    void actions(){
        p.pause();
        String[] options=p.work.demo()?new String[]{"导入字幕或漫映工程","导出漫映字幕","查看字幕信息","恢复原创示例","使用说明"}:
                new String[]{"导入字幕或漫映工程","导出漫映字幕","查看字幕信息","使用说明"};
        new AlertDialog.Builder(a).setTitle("影片选项").setItems(options,(d,i)->{
            if(i==0)a.pick(MainActivity.SUBTITLE);
            else if(i==1){
                if(p.script.size()==0)u.toast("先添加可编辑字幕");
                else a.pick(MainActivity.EXPORT);
            }else if(i==2)info();
            else if(p.work.demo()&&i==3)resetDemo();
            else a.help();
        }).show();
    }
    private void resetDemo(){
        new AlertDialog.Builder(a).setTitle("恢复《末班车》？").setMessage("仅清除这部示例的本地编辑。")
            .setNegativeButton("保留",null).setPositiveButton("恢复",(d,j)->{
                a.work(()->{
                    Script clean;
                    try(InputStream in=a.getAssets().open("studio/demo.manying.json")){clean=ScriptIO.load(in);}
                    a.library.save(p.work,clean);
                    return ()->{
                        p.work.subtitle="原创示例";p.script=clean;
                        p.bubbles.setScript(clean);p.bubbles.mode=0;p.bubbles.language=0;p.bubbles.wrongCut=false;
                        p.displayChanged();p.seek(0);u.toast("已恢复示例");
                    };
                });
            }).show();
    }
    private void info(){
        int marked=0,estimated=0,dual=0;
        for(Script.Line l:p.script.lines) {
            if(!l.alt.isEmpty())dual++;
            if(l.estimated||l.autoPoint)estimated++;
            for(Script.Point pt:l.keys)if(pt.visible()){marked++;break;}
        }
        String source=p.work.subtitle.isEmpty()?"尚未导入外部字幕":p.work.subtitle;
        StringBuilder media=new StringBuilder();
        for(Tracks.Group group:p.engine.getCurrentTracks().getGroups()){
            for(int i=0;i<group.length;i++)if(group.isTrackSelected(i)){
                Format f=group.getTrackFormat(i);
                if(group.getType()==C.TRACK_TYPE_VIDEO){
                    media.append(f.width).append(" × ").append(f.height).append("  ").append(f.sampleMimeType).append("\n");
                }else if(group.getType()==C.TRACK_TYPE_AUDIO){
                    media.append(f.sampleRate).append(" Hz  ").append(f.sampleMimeType).append("\n");
                }
            }
        }
        String text=media+Ui.clock(p.duration())+"   ·   "+source+"\n\n"+(p.bubbles.wrongCut?"视频时长与工程不一致。播放时不显示尾巴。\n":"")+p.script.size()+" 条字幕，其中对白 "+p.script.dialogueCount()+" 条，双语 "+dual+
                " 条。\n角色 "+p.script.people.size()+" 个，带位置 "+marked+" 条，含估计信息 "+estimated+" 条。\n\n"+
                "时间偏移 "+p.script.delay+" ms。正值让字幕晚出现。\n\n"+
                "字幕中的空心圆表示估计分组，颜色和位置可在台本里重新指定。导出不会包含视频。";
        new AlertDialog.Builder(a).setTitle("字幕信息").setMessage(text).setPositiveButton("关闭",null).show();
    }

    private TextView title(LinearLayout box,String name) {
        u.space(box,12);TextView t=u.fill(box,u.text(name,14,Ui.INK,true));u.space(box,7);return t;
    }
    private void choices(LinearLayout box,String[] names,int[] selected,int idx) {
        LinearLayout row=u.row();u.fill(box,row);
        for(int j=0;j<names.length;j++){
            if(j>0)u.space(row,6);
            int k=j;
            TextView btn=u.button(names[j],Ui.TINT,Ui.PLUM,()->{
                selected[idx]=k;
                for(int n=0;n<row.getChildCount();n++) {
                    if(row.getChildAt(n) instanceof TextView) {
                        TextView t=(TextView)row.getChildAt(n);boolean active=(Integer)t.getTag()==k;
                        t.setBackground(u.round(active?Ui.PLUM:Ui.TINT,10));t.setTextColor(active?Ui.WHITE:Ui.PLUM);
                        t.setSelected(active);
                    }
                }
            });
            btn.setTextSize(13);u.pad(btn,0,0);btn.setTag(j);
            if(selected[idx]==j){btn.setTextColor(Ui.WHITE);btn.setBackground(u.round(Ui.PLUM,10));btn.setSelected(true);}
            u.flex(row,btn,41);
        }
    }
    void settings(){
        p.pause();
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=u.col();u.pad(box,21,0,21,10);scroll.addView(box);
        int sizeIdx=p.bubbles.scale<.98?0:p.bubbles.scale>1.02?2:1;
        int[] values={p.bubbles.language,sizeIdx,p.script.delay};
        title(box,"显示语言");choices(box,Ui.LANGS,values,0);
        title(box,"文字大小");choices(box,new String[]{"小","标准","大"},values,1);
        title(box,"字幕同步");
        LinearLayout sync=u.fill(box,u.row());
        TextView time=u.single("",14,Ui.INK,true);time.setGravity(Gravity.CENTER);
        Runnable update=()->time.setText(String.format(Locale.ROOT,"%+.1f 秒",values[2]/1000f));
        update.run();
        u.add(sync,u.button("− 0.1",Ui.TINT,Ui.PLUM,()->{
            values[2]=Math.max(-300000,values[2]-100);update.run();
        }),62,41);
        u.flex(sync,time,41);
        u.add(sync,u.button("+ 0.1",Ui.TINT,Ui.PLUM,()->{
            values[2]=Math.min(300000,values[2]+100);update.run();
        }),62,41);
        u.space(sync,6);
        u.add(sync,u.action("restore","偏移归零",Ui.PLUM,()->{values[2]=0;update.run();}),37,41);
        u.space(box,5);u.fill(box,u.text("正值会推迟字幕。第二行缺失时保留主字幕。",12,Ui.SUB,false));
        u.space(box,13);u.rule(box);
        Switch all=new Switch(a);all.setChecked(p.bubbles.all);all.setText("包括片头、片尾和注记");
        all.setTextSize(14);all.setTextColor(Ui.INK);u.add(box,all,-1,48);
        if(p.script.size()>0 && p.script.dialogueCount()==0){all.setChecked(true);all.setEnabled(false);}
        Switch auto=new Switch(a);auto.setChecked(p.bubbles.allowEstimates);auto.setText("采用估计的角色与位置");
        auto.setTextSize(14);auto.setTextColor(Ui.INK);u.add(box,auto,-1,48);
        u.fill(box,u.text("只影响带估计标记的工程。关掉后，未确认的台词不显示角色和尾巴。",12,Ui.SUB,false));
        new AlertDialog.Builder(a).setTitle("字幕设置").setView(scroll).setNegativeButton("取消",null)
                .setPositiveButton("应用",(dialog,i)->{
                    p.bubbles.language=values[0];
                    p.bubbles.scale=new float[]{.85f,1f,1.16f}[values[1]];
                    p.bubbles.all=all.isChecked();p.bubbles.allowEstimates=auto.isChecked();
                    if(p.script.delay!=values[2]&&p.script.size()>0){
                        Script next=p.script.fork();next.delay=values[2];p.saveEdited(next,p::displayChanged);
                    }else p.displayChanged();
                }).show();
    }
}
