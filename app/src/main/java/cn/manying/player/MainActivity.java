package cn.manying.player;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

public final class MainActivity extends ComponentActivity {
    static final int PICK=10,SUBTITLE=11,EXPORT=12,RELINK=13;
    final ExecutorService serial=Executors.newSingleThreadExecutor();
    private FrameLayout root;
    private boolean busy,home=true;
    private String pendingLink="";
    Ui u;
    Library library;
    PlayerScreen player;
    Bitmap cover;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        u=new Ui(this);library=new Library(this);
        root=new FrameLayout(this);
        root.setBackgroundColor(Ui.PAPER);
        if(Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,win)->{
            int l=0,t=0,r=0,b=0;
            if(Build.VERSION.SDK_INT>=30) {
                Insets i=win.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                l=i.left;t=i.top;r=i.right;b=i.bottom;
            }
            root.setPadding(l,t,r,b);
            return win;
        });
        setContentView(root);
        try(InputStream stream=getAssets().open("studio/cover.webp")){cover=BitmapFactory.decodeStream(stream);}
        catch(IOException ignored) { }
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){back();}
        });
        showHome();
        if(saved!=null) {
            pendingLink=saved.getString("link","");
            Library.Work w=library.find(saved.getString("work"));
            if(w!=null)open(w,false,saved.getLong("position",0));
        }
    }

    void filmBars(boolean enabled) {
        root.setBackgroundColor(enabled?Color.BLACK:Ui.PAPER);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController system=getWindow().getInsetsController();
            if(system==null)return;
            if(enabled){
                system.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                system.hide(WindowInsets.Type.systemBars());
            }else system.show(WindowInsets.Type.systemBars());
        }else{
            getWindow().getDecorView().setSystemUiVisibility(enabled?
                    View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void showHome(){
        home=true;filmBars(false);
        root.removeAllViews();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout page=u.col();scroll.addView(page,new ScrollView.LayoutParams(-1,-2));
        int sw=getResources().getConfiguration().screenWidthDp;
        int inset=Math.max(20,(sw-540)/2);
        u.pad(page,inset,8,inset,32);
        LinearLayout header=u.fill(page,u.row());
        u.add(header,u.icon("brand",Ui.PLUM,30),32,52);
        u.space(header,8);
        u.add(header,u.text("漫映",24,Ui.INK,true),-2,-2);
        u.space(header,9);
        TextView wordmark=u.single("MANYING",11,Ui.PLUM,true);
        wordmark.setLetterSpacing(.14f);
        u.flex(header,wordmark,-2);
        u.add(header,u.action("help","使用说明",Ui.SUB,this::help),44,46);
        u.space(page,14);
        FrameLayout feature=u.add(page,new FrameLayout(this),-1,Math.min(307,Math.max(165,(sw-2*inset)*.57f)));
        feature.setBackground(u.round(Ui.DARK,21));feature.setClipToOutline(true);
        ImageView art=new ImageView(this);art.setImageBitmap(cover);art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        feature.addView(art,new FrameLayout.LayoutParams(-1,-1));
        View fade=new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000,0x002b2344,0x342b2344,0xed241e3c}));
        feature.addView(fade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout hero=u.row();u.pad(hero,17,0,16,14);
        LinearLayout title=u.flex(hero,u.col(),-2);
        u.fill(title,u.text("末班车",23,Ui.WHITE,true));
        u.space(title,5);u.fill(title,u.text("原创短片   /   00:30   /   双语",12,0xfff8f2ed,false));
        View play=u.icon("play",Ui.INK,25);play.setBackground(u.round(0xfffff8ed,25));
        u.add(hero,play,46,46);
        feature.addView(hero,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        feature.setContentDescription("播放示例 末班车");
        feature.setClickable(true);feature.setFocusable(true);
        feature.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x45ffffff),null,u.round(Ui.WHITE,21)));
        feature.setOnClickListener(v->open(library.find(Library.DEMO),true,0));
        u.space(page,22);
        u.add(page,u.pill("plus","打开本地视频",Ui.PLUM,Ui.WHITE,()->pick(PICK)),-1,54);
        u.space(page,9);
        TextView tip=u.text("可同时选择视频与 ASS、SRT 或漫映 JSON 字幕",12,Ui.SUB,false);
        tip.setGravity(Gravity.CENTER);
        u.fill(page,tip);
        u.space(page,30);
        List<Library.Work> history=library.history();
        LinearLayout row=u.fill(page,u.row());
        u.flex(row,u.text("最近播放",18,Ui.INK,true),-2);
        if(!history.isEmpty())u.add(row,u.tag(String.valueOf(history.size()),Ui.PLUM,Ui.TINT),-2,-2);
        u.space(page,9);
        if(history.isEmpty()){
            u.rule(page);u.space(page,14);
            u.fill(page,u.text("还没有本地影片",15,Ui.INK,true));
            u.space(page,7);
            TextView hint=u.text("轻点上方短片试映。打开自己的视频后，播放进度和改过的台词会保存在这台设备上。",14,Ui.SUB,false);
            hint.setLineSpacing(u.dp(4),1);u.fill(page,hint);
        } else for(Library.Work w:history) {
            LinearLayout item=u.fill(page,u.row());u.pad(item,0,13,0,13);
            u.press(item,Color.TRANSPARENT,10,()->open(w,true,w.position));
            View movie=u.icon("film",Ui.PLUM,23);
            movie.setBackground(u.round(Ui.TINT,13));u.add(item,movie,48,48);
            u.space(item,12);
            LinearLayout info=u.flex(item,u.col(),-2);
            u.fill(info,u.single(w.name,15,Ui.INK,true));
            u.space(info,5);
            String n=w.count==0?"视频":w.subtitle.toLowerCase(Locale.ROOT).endsWith(".json")?"气泡工程":
                    w.subtitle.startsWith("MKV ")?"内封轨":"外接字幕";
            u.fill(info,u.single(n+"  ·  "+Ui.clock(w.position)+" / "+Ui.clock(w.duration),12,Ui.SUB,false));
            if(!w.subtitle.isEmpty()){
                u.space(info,3);
                u.fill(info,u.single(w.subtitle,11,Ui.SUB,false));
            }
            u.space(info,6);
            FrameLayout progress=u.add(info,new FrameLayout(this),-1,3);
            progress.setBackground(u.round(Ui.LINE,2));
            View bar=new View(this);bar.setBackground(u.round(Ui.PLUM,2));progress.addView(bar,new FrameLayout.LayoutParams(0,-1));
            progress.post(()->{if(w.duration>0)bar.getLayoutParams().width=(int)(progress.getWidth()*Math.min(1,w.position/(float)w.duration));bar.requestLayout();});
            u.add(item,u.action("dots","管理影片",Ui.SUB,()->historyActions(w)),43,46);
            u.rule(page);
        }
        u.space(page,24);
        LinearLayout note=u.fill(page,u.row());
        View qt=u.icon("bubble",Ui.PLUM,20);u.add(note,qt,22,28);
        u.space(note,8);u.flex(note,u.text("没有人物定位时，气泡不显示指向。",12,Ui.SUB,false),-2);
    }

    private void historyActions(Library.Work w) {
        new AlertDialog.Builder(this).setTitle(w.name).setItems(new String[]{"继续播放","重新关联视频","移除本地记录"},
                (dialog,i)->{
                    if(i==0)open(w,true,w.position);
                    if(i==1){pendingLink=w.id;pick(RELINK);}
                    if(i==2)new AlertDialog.Builder(this).setTitle("移除这条记录？")
                            .setMessage("会一并移除本机保存的字幕编辑。原始视频和字幕文件会保留。")
                            .setNegativeButton("保留",null).setPositiveButton("移除",(d,j)->{
                                library.forget(w);showHome();
                            }).show();
                }).show();
    }
    void help(){
        new AlertDialog.Builder(this).setTitle("漫映使用说明").setMessage(
            "播放自己的视频\n长按文件可同时选中一部视频和一份字幕，也可播放后再添加。支持 ASS、SSA、SRT、WebVTT 与漫映 JSON。请使用本地文件。\n\n"+
            "标记说话人\n点台本里的铅笔，选角色，轻点画面中的说话人。移动进度后加入下一处定位。镜头改变时用切镜点，画外音可取消指向。\n\n"+
            "识别结果\nASS 角色栏可自动建立角色。普通字幕不含人物坐标。带空心圆的标记来自可选电脑端的估计，可在设置里关闭或人工修正。\n\n"+
            "隐私与来源\n数据保存在本机。导出文件含台词与位置，不含视频。示例《末班车》为原创无声短片。\n\n"+
            "播放器使用 AndroidX Media3（Apache 2.0）。完整依赖及说明见项目仓库 github.com/xtyohhhh/Manying。")
            .setNeutralButton("组件与许可",(dialog,which)->notices())
            .setPositiveButton("知道了",null).show();
    }
    private void notices(){
        work(()->{
            String content;
            try(InputStream list=getAssets().open("notices/COMPONENTS.txt");
                InputStream terms=getAssets().open("notices/APACHE-2.0.txt")){
                content=Subtitles.read(list)+"\n"+Subtitles.read(terms);
            }
            return ()->new AlertDialog.Builder(this).setTitle("组件与许可").setMessage(content)
                    .setPositiveButton("关闭",null).show();
        });
    }
    void pick(int request){
        if(busy)return;
        if(player!=null)player.pause();
        Intent in=new Intent(request==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        in.addCategory(Intent.CATEGORY_OPENABLE);
        in.setType(request==EXPORT?"application/json":"*/*");
        if(request==PICK)in.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(request==EXPORT)in.putExtra(Intent.EXTRA_TITLE,"Manying-"+System.currentTimeMillis()+".manying.json");
        else {
            in.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
            in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        }
        try{startActivityForResult(in,request);}
        catch(ActivityNotFoundException e){u.toast("设备没有可用的系统文件选择器");}
    }

    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(code!=RESULT_OK||data==null||busy)return;
        LinkedHashSet<Uri> uris=new LinkedHashSet<>();
        if(data.getData()!=null)uris.add(data.getData());
        ClipData clip=data.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());
        if(uris.isEmpty()||uris.contains(null)||uris.size()>(request==PICK?2:1)){
            u.toast("一次请选择一部视频，最多搭配一份字幕");return;
        }
        for(Uri uri:uris)if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())){
            u.toast("请使用系统文件选择器中的本地文档");return;
        }
        Uri first=uris.iterator().next();PlayerScreen current=player;
        if(request==EXPORT) {
            if(current!=null)work(()->{
                library.export(first,current.script);
                return ()->u.toast("漫映字幕已导出");
            });
            return;
        }
        work(()->{
            Uri film=null,sub=null;
            for(Uri uri:uris){
                if(library.video(uri,library.filename(uri))){
                    if(film!=null)throw new IOException("一次只能打开一部视频");
                    film=uri;
                }else {
                    if(sub!=null)throw new IOException("请选择一份字幕文件");
                    sub=uri;
                }
            }
            if(request==SUBTITLE){
                if(sub==null||current==null)throw new IOException("请选择 ASS、SRT、VTT 或漫映 JSON");
                Script incoming=library.readScript(sub);
                String label=library.filename(sub);
                return ()->current.replaceScript(incoming,label);
            }
            if(film==null)throw new IOException("先选择视频，也可以长按同时选择视频和一份字幕");
            boolean persisted=true;
            try{getContentResolver().takePersistableUriPermission(film,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException noGrant){persisted=false;}
            String file=library.filename(film);
            Library.Work w;
            Script script;
            if(request==RELINK){
                w=library.find(pendingLink);
                if(w==null)throw new IOException("找不到原来的播放记录");
                script=library.load(w);
                w.video=film.toString();w.name=Library.title(file);
            }else{
                if(sub==null){
                    for(Library.Work old:library.history()){
                        if(old.video.equals(film.toString())){
                            Script saved=library.load(old);
                            return ()->startWork(old,saved,true,old.position);
                        }
                    }
                }
                script=sub==null?library.embedded(film,file):library.readScript(sub);
                w=new Library.Work(UUID.randomUUID().toString(),Library.title(file),film.toString(),
                        sub==null?(script.size()==0?"":"MKV 内封文字轨"):library.filename(sub));
            }
            if(w.count==0&&script.size()>0)library.save(w,script);
            else library.remember(w);
            boolean warn=!persisted;
            return ()->{
                startWork(w,script,true,w.position);
                if(warn)u.toast("文件来源不支持长期访问，重启后可能需重新关联");
            };
        });
    }

    interface Job{Runnable run() throws Exception;}
    void work(Job task) {
        if(busy)return;
        busy=true;
        FrameLayout overlay=new FrameLayout(this);overlay.setClickable(true);overlay.setBackgroundColor(0x77f9f7f4);
        overlay.addView(new ProgressBar(this),new FrameLayout.LayoutParams(u.dp(48),u.dp(48),Gravity.CENTER));
        root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        serial.execute(()->{
            try{
                Runnable ui=task.run();
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    busy=false;root.removeView(overlay);
                    ui.run();
                });
            }catch(Exception e){
                String message=e instanceof IOException && !(e instanceof FileNotFoundException) ? e.getMessage():null;
                if(message==null || message.length()>120)message="无法访问文件，请检查存储位置，或从最近播放中重新关联。";
                final String display=message;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    busy=false;root.removeView(overlay);
                    new AlertDialog.Builder(this).setTitle("操作没有完成").setMessage(display)
                            .setPositiveButton("返回",null).show();
                });
            }
        });
    }

    private void open(Library.Work w,boolean play,long start){
        work(()->{
            Script s=library.load(w);
            return ()->startWork(w,s,play,start);
        });
    }
    private void startWork(Library.Work w,Script script,boolean autoplay,long position){
        home=false;
        if(player!=null)player.release();
        root.removeAllViews();
        player=new PlayerScreen(this,w,script);root.addView(player,new FrameLayout.LayoutParams(-1,-1));
        player.open(position,autoplay);
    }
    void back(){
        if(busy)return;
        if(player!=null){
            if(player.handleBack())return;
            player.release();player=null;
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            showHome();
        }else finish();
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        if(player!=null) player.rotate();
        else if(home&&!busy) showHome();
        root.requestApplyInsets();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        if(player!=null){
            player.persistProgress();
            out.putString("work",player.work.id);
            out.putLong("position",player.position());
        }
        out.putString("link",pendingLink);
        super.onSaveInstanceState(out);
    }
    @Override protected void onPause(){
        if(player!=null){player.pause();player.persistProgress();}
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(player!=null)player.release();
        serial.shutdown();super.onDestroy();
    }
}
