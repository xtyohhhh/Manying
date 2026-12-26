package cn.manying.player;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

import androidx.annotation.NonNull;
import androidx.media3.common.*;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.exoplayer.ExoPlayer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

/** A single player instance survives layout changes and drives both the script list and the overlay. */
final class PlayerScreen extends FrameLayout implements Player.Listener {
    final MainActivity a;
    final Ui u;
    final Library.Work work;
    final FrameLayout stage;
    final VideoFrame film;
    final BubbleView bubbles;
    final SurfaceView surface;
    final SharedPreferences settings;
    final ExoPlayer engine;
    private final DecoderPolicy decoder=new DecoderPolicy();
    final Handler main=new Handler(Looper.getMainLooper());
    Script script;
    EditorPane editor;
    private float ratio=16f/9f;
    private boolean full,dead,drag,ready,showChrome=true;
    private int highlight=-1;
    private long lastScroll,lastClock=-1,landscapeChange;
    private FrameLayout fullUi,playSlot;
    private ProgressBar spinner;
    private LinearLayout column,modeBar;
    private TextView now,total,listTitle;
    private SeekBar seek;
    private ListView list;
    private LinesAdapter adapter;
    private final ArrayList<Script.Line> visible=new ArrayList<>(),active=new ArrayList<>();
    private final Runnable hide=()->{if(full&&enginePlaying())setChrome(false);};
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(dead)return;
            update();
            main.postDelayed(this,enginePlaying()?42:160);
        }
    };

    PlayerScreen(MainActivity act,Library.Work w,Script s){
        super(act);
        a=act;u=a.u;work=w;script=s;
        settings=a.getSharedPreferences("display",Context.MODE_PRIVATE);
        engine=decoder.player(a);
        engine.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        engine.setHandleAudioBecomingNoisy(true);
        engine.addListener(this);
        stage=new FrameLayout(a);stage.setBackgroundColor(0xff14121d);
        film=new VideoFrame(a);
        surface=new SurfaceView(a);film.addView(surface,new LayoutParams(-1,-1));
        bubbles=new BubbleView(a);bubbles.setScript(s);
        bubbles.mode=settings.getInt("mode",0);bubbles.language=settings.getInt("lang",0);
        bubbles.scale=settings.getFloat("size",1f);
        bubbles.allowEstimates=settings.getBoolean("guesses",true);
        bubbles.all=settings.getBoolean("all",false)||s.dialogueCount()==0;
        film.addView(bubbles,new LayoutParams(-1,-1));
        stage.addView(film,new LayoutParams(-1,-1,Gravity.CENTER));
        spinner=new ProgressBar(a);
        stage.addView(spinner,new LayoutParams(u.dp(36),u.dp(36),Gravity.CENTER));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitVideo());
        stage.setContentDescription("点按画面播放或暂停");
        stage.setOnClickListener(v->{if(editor==null){if(full)setChrome(!showChrome);else toggle();}});
        engine.setVideoSurfaceView(surface);
    }
    void open(long at,boolean autoplay){
        full=landscape();
        rebuild();
        work.last=System.currentTimeMillis();
        applySubtitlePolicy();
        engine.setMediaItem(MediaItem.fromUri(Uri.parse(work.video)),Math.max(0,at));
        engine.prepare();engine.setPlayWhenReady(autoplay);
        main.post(tick);
        if(script.skipped>0)u.toast("已跳过 "+script.skipped+" 条无效字幕");
    }
    private void applySubtitlePolicy(){
        engine.setTrackSelectionParameters(engine.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,script.size()>0)
                .setPreferredTextLanguage("zh").setSelectUndeterminedTextLanguage(true).build());
    }
    long position(){return dead?work.position:Math.max(0,engine.getCurrentPosition());}
    long duration(){long d=engine.getDuration();return d>0?d:Math.max(0,work.duration);}
    void seek(long value){
        long d=duration();long to=Math.max(0,d>0?Math.min(value,d):value);
        engine.seekTo(to);bubbles.reset();lastClock=-1;lastScroll=0;update();scheduleHide();
    }
    void pause(){if(!dead)engine.pause();}
    private boolean enginePlaying(){return !dead&&engine.isPlaying();}
    private void toggle(){
        if(dead||editor!=null)return;
        if(engine.getPlayWhenReady()&&engine.getPlaybackState()!=Player.STATE_ENDED)engine.pause();
        else {
            if(engine.getPlaybackState()==Player.STATE_ENDED)seek(0);
            if(engine.getPlaybackState()==Player.STATE_IDLE)engine.prepare();
            engine.play();
        }
        scheduleHide();
    }
    void persistProgress(){
        if(dead||!ready)return;
        work.duration=duration();
        work.position=engine.getPlaybackState()==Player.STATE_ENDED?0:position();
        work.last=System.currentTimeMillis();a.library.remember(work);
    }
    void release(){
        if(dead)return;
        persistProgress();dead=true;
        main.removeCallbacksAndMessages(null);
        engine.removeListener(this);
        engine.release();
        stage.setKeepScreenOn(false);a.filmBars(false);
    }
    @Override public void onVideoSizeChanged(@NonNull VideoSize size) {
        if(size.height>0&&size.width>0){
            ratio=size.width*size.pixelWidthHeightRatio/(float)size.height;
            fitVideo();
        }
    }
    @Override public void onIsPlayingChanged(boolean playing){
        stage.setKeepScreenOn(playing);
        if(!playing && full)setChrome(true);
        refreshPlay();scheduleHide();
    }
    @Override public void onPlayWhenReadyChanged(boolean play,int reason){refreshPlay();}
    @Override public void onPlaybackStateChanged(int state){
        spinner.setVisibility(state==Player.STATE_BUFFERING?VISIBLE:GONE);
        if(state==Player.STATE_READY){
            ready=true;work.duration=duration();persistProgress();lastClock=-1;
            checkDuration();
        }
        if(state==Player.STATE_ENDED){persistProgress();setChrome(true);}
        refreshPlay();
    }
    private void checkDuration(){
        if(work.duration<=0)return;
        if(script.referenceDuration==0)script.referenceDuration=work.duration;
        boolean mismatch=Math.abs(script.referenceDuration-work.duration)>1700;
        if(mismatch && !bubbles.wrongCut)u.toast("视频时长与工程不一致，已隐藏指向以避免错位");
        if(bubbles.wrongCut!=mismatch){
            bubbles.wrongCut=mismatch;
            bubbles.reset();
            if(adapter!=null)adapter.notifyDataSetChanged();
        }
    }
    @Override public void onCues(@NonNull CueGroup group) {
        if(script.size()>0)return;
        StringBuilder text=new StringBuilder();
        for(Cue cue:group.cues)if(cue.text!=null){
            if(text.length()>0)text.append('\n');
            text.append(cue.text);
            if(text.length()>1600)break;
        }
        bubbles.embedded=text.toString();bubbles.reset();
    }
    @Override public void onPlayerError(@NonNull PlaybackException e){
        if(dead || a.isFinishing())return;
        if(decoder.canRetry(e.errorCode)){
            long at=position();
            main.post(()->{
                if(dead)return;
                engine.stop();
                engine.seekTo(at);
                engine.prepare();
                u.toast("已重试兼容解码");
            });
            return;
        }
        spinner.setVisibility(GONE);pause();setChrome(true);
        new AlertDialog.Builder(a).setTitle("视频暂时无法播放")
            .setMessage("请确认文件仍在本机、读取权限有效且设备支持此编码。可在最近播放里重新关联视频，或改用 H.264 与 AAC 的 MP4。\n\n"+e.getErrorCodeName())
            .setPositiveButton("重试",(d,i)->{engine.prepare();engine.play();})
            .setNegativeButton("回到首页",(d,i)->{if(full)leaveFull();a.back();}).show();
    }

    private boolean landscape(){return getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;}
    private void fitVideo(){
        float w=stage.getWidth(),h=stage.getHeight();if(w<=0||h<=0)return;
        int fw=Math.max(1,Math.round(Math.min(w,h*ratio))),fh=Math.max(1,Math.round(Math.min(h,w/ratio)));
        LayoutParams p=(LayoutParams)film.getLayoutParams();
        if(p.width!=fw||p.height!=fh){p.width=fw;p.height=fh;film.setLayoutParams(p);}
    }
    private void enterFull(){
        if(editor!=null)return;
        full=true;landscapeChange=SystemClock.uptimeMillis();
        rebuild();a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }
    private void leaveFull(){
        full=false;landscapeChange=SystemClock.uptimeMillis();
        a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER);rebuild();
    }
    void rotate(){
        if(dead)return;
        if(editor==null && SystemClock.uptimeMillis()-landscapeChange>750)full=landscape();
        rebuild();
    }
    boolean handleBack(){
        if(editor!=null){editor.cancel();return true;}
        if(full){leaveFull();return true;}
        return false;
    }
    private void setChrome(boolean on){
        if(fullUi==null)return;
        showChrome=on;fullUi.setVisibility(on?VISIBLE:GONE);
        scheduleHide();
    }
    private void scheduleHide(){
        main.removeCallbacks(hide);
        if(full&&showChrome&&enginePlaying()&&!drag)main.postDelayed(hide,2600);
    }
    private void rebuild(){
        if(dead)return;
        // Never detach the video Surface while opening the editor, changing settings or rotating.
        // Replacing it while paused can leave audio and the caption visible over a black frame.
        if(column!=null)removeView(column);
        if(fullUi!=null)removeView(fullUi);
        a.filmBars(full);
        setBackgroundColor(full?Color.BLACK:Ui.PAPER);
        column=u.col();addView(column,0,new LayoutParams(-1,-1));
        if(stage.getParent()==null)addView(stage,new LayoutParams(-1,-1));
        list=null;adapter=null;modeBar=null;playSlot=null;now=null;total=null;seek=null;
        fullUi=null;lastClock=-1;highlight=-1;showChrome=true;
        refreshLines();
        if(full){
            stage.setLayoutParams(new LayoutParams(-1,-1));
            fullUi=new FrameLayout(a);addView(fullUi,new LayoutParams(-1,-1));
            LinearLayout top=header();top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x940e0a1a,0x000e0a1a}));
            fullUi.addView(top,new LayoutParams(-1,u.dp(54),Gravity.TOP));
            LinearLayout bottom=u.col();
            bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xb20e0a1a,0x380e0a1a}));
            u.pad(bottom,12,2,12,4);
            u.add(bottom,progress(),-1,32);u.add(bottom,transport(),-1,50);
            fullUi.addView(bottom,new LayoutParams(-1,-2,Gravity.BOTTOM));
            scheduleHide();
        }else{
            int w=getResources().getConfiguration().screenWidthDp;
            int h=getResources().getConfiguration().screenHeightDp;
            if(editor==null)u.add(column,header(),-1,51);
            else u.add(column,editor.header(),-1,49);
            int stageH=Math.min((int)(w*.5625f),Math.max(110,(int)(h*(editor==null?.414f:.32f))));
            u.add(column,new Space(a),-1,stageH);
            LayoutParams bounds=new LayoutParams(-1,u.dp(stageH));
            bounds.topMargin=u.dp(editor==null?51:49);
            stage.setLayoutParams(bounds);
            if(editor!=null){
                u.add(column,editor.content(),-1,0,1);
            }else{
                u.add(column,progress(),-1,37);u.add(column,transport(),-1,55);
                u.space(column,6);u.rule(column);
                buildList();
            }
        }
        fitVideo();bubbles.reset();refreshPlay();update();
    }

    private LinearLayout header(){
        int ink=full?Ui.WHITE:Ui.INK;
        LinearLayout row=u.row();u.pad(row,5,0);
        u.add(row,u.action("back",full?"退出全屏":"返回首页",ink,a::back),44,46);
        u.flex(row,u.single(work.name,16,ink,true),-2);
        if(!full)u.add(row,u.action("settings","字幕设置",ink,()->new Panels(this).settings()),44,46);
        else u.add(row,u.action("settings","字幕设置",ink,()->{setChrome(true);new Panels(this).settings();}),46,46);
        u.add(row,u.action("dots","影片选项",ink,()->new Panels(this).actions()),44,46);
        return row;
    }
    private LinearLayout progress(){
        int fg=full?Ui.WHITE:Ui.SUB;
        LinearLayout row=u.row();u.pad(row,15,1,15,0);
        now=u.add(row,u.single("00:00",11.5f,fg,true),-2,-2);
        seek=new SeekBar(a);seek.setMax(10000);
        seek.setContentDescription("播放进度");u.flex(row,seek,-1);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(full?0xffe3d8ff:Ui.PLUM));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(full?Ui.WHITE:Ui.PLUM));
        total=u.add(row,u.single(Ui.clock(work.duration),11.5f,fg,true),-2,-2);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            boolean resume;
            @Override public void onStartTrackingTouch(SeekBar s){drag=true;resume=enginePlaying();pause();scheduleHide();}
            @Override public void onProgressChanged(SeekBar s,int value,boolean user){
                if(!user)return;
                long target=duration()*value/10000;
                now.setText(Ui.clock(target));
                if(!drag)seek(target);
            }
            @Override public void onStopTrackingTouch(SeekBar s){
                drag=false;seek(duration()*s.getProgress()/10000);if(resume)engine.play();
            }
        });
        return row;
    }

    private LinearLayout transport(){
        int ink=full?Ui.WHITE:Ui.INK;
        LinearLayout row=u.row();u.pad(row,10,0,7,0);
        u.add(row,u.action("prevCue","上一句",ink,()->step(-1)),42,46);
        playSlot=u.add(row,new FrameLayout(a),46,46);
        u.add(row,u.action("nextCue","下一句",ink,()->step(1)),42,46);
        u.gap(row);
        modeBar=u.add(row,u.row(),-2,38);modeBar.setBackground(u.round(full?0x83272436:0xffeeeaf0,12));
        u.pad(modeBar,3,3);refreshModes();
        u.add(row,u.action(full?"contract":"expand",full?"退出全屏":"全屏播放",ink,
                ()->{if(full)leaveFull();else enterFull();}),40,46);
        return row;
    }
    private void refreshModes(){
        if(modeBar==null)return;
        modeBar.removeAllViews();
        int w=(getResources().getConfiguration().screenWidthDp<368&&!full)?34:42;
        for(int i=0;i<3;i++){
            final int index=i;boolean on=bubbles.mode==i;
            TextView tab=u.single(Ui.MODES[i],12,on?Ui.PLUM:full?Ui.WHITE:Ui.SUB,on);
            tab.setGravity(Gravity.CENTER);tab.setSelected(on);
            u.press(tab,on?Ui.WHITE:Color.TRANSPARENT,9,()->{
                bubbles.mode=index;bubbles.reset();refreshModes();scheduleHide();saveSettings();
            });
            u.add(modeBar,tab,w,-1);
        }
    }
    private void refreshPlay(){
        if(playSlot==null)return;
        playSlot.removeAllViews();
        boolean playing=engine.getPlayWhenReady()&&engine.getPlaybackState()!=Player.STATE_ENDED;
        View btn=u.icon(playing?"pause":"play",full?Ui.INK:Ui.WHITE,22);
        u.press(btn,full?Ui.WHITE:Ui.PLUM,24,this::toggle);
        btn.setContentDescription(playing?"暂停":"播放");
        playSlot.addView(btn,new LayoutParams(-1,-1));
    }

    private void refreshLines(){
        visible.clear();
        for(Script.Line l:script.lines)if(bubbles.all||l.kind==Script.DIALOGUE)visible.add(l);
    }
    private void buildList(){
        LinearLayout head=u.row();u.pad(head,17,0,8,0);u.add(column,head,-1,48);
        listTitle=u.flex(head,u.single("对白台本",16,Ui.INK,true),-2);
        if(!visible.isEmpty()){
            for(Script.Line line:visible)if(line.hasAnchor()&&(bubbles.allowEstimates||!line.autoPoint)){
                TextView jump=u.single("下个定位",12,Ui.PLUM,true);u.pad(jump,7,0);jump.setGravity(Gravity.CENTER);
                u.press(jump,Color.TRANSPARENT,12,this::nextAnchor);
                u.add(head,jump,-2,42);
                break;
            }
            TextView follow=u.single("当前句",12,Ui.PLUM,true);u.pad(follow,10,0);follow.setGravity(Gravity.CENTER);
            u.press(follow,Color.TRANSPARENT,12,()->{lastScroll=0;center();});
            u.add(head,follow,-2,42);
        }
        u.add(head,u.action("file","导入字幕或工程",Ui.PLUM,()->a.pick(MainActivity.SUBTITLE)),42,42);
        if(visible.isEmpty()){
            LinearLayout emp=u.col();u.pad(emp,22,6);
            u.fill(emp,u.text("可添加 ASS、SRT、VTT 或漫映 JSON。若视频带可读文字轨，播放时也会显示。",14,Ui.SUB,false));
            u.space(emp,14);
            u.add(emp,u.pill("subtitle","添加字幕",Ui.TINT,Ui.PLUM,()->a.pick(MainActivity.SUBTITLE)),-1,46);
            ScrollView sc=new ScrollView(a);sc.addView(emp);
            u.add(column,sc,-1,0,1);
        }else{
            list=new ListView(a);list.setDivider(null);list.setClipToPadding(false);
            u.pad(list,10,0,10,16);
            list.setVerticalScrollBarEnabled(false);
            list.setSelector(new ColorDrawable(Color.TRANSPARENT));
            adapter=new LinesAdapter();list.setAdapter(adapter);
            list.setOnItemClickListener((parent,v,pos,id)->seek(Math.max(0,visible.get(pos).start+script.delay+25)));
            list.setOnScrollListener(new AbsListView.OnScrollListener(){
                public void onScrollStateChanged(AbsListView v,int state){
                    if(state!=SCROLL_STATE_IDLE)lastScroll=SystemClock.elapsedRealtime();
                }
                public void onScroll(AbsListView v,int start,int count,int totalCount){ }
            });
            u.add(column,list,-1,0,1);
        }
        listTitle.setText(visible.isEmpty()?"字幕来源":a.getString(R.string.line_count,bubbles.all?"全部字幕":"对白台本",visible.size()));
    }

    private int indexAt(long ms) {
        int lo=0,hi=visible.size();
        while(lo<hi) {
            int m=(lo+hi)>>>1;
            if(visible.get(m).start<=ms)lo=m+1;else hi=m;
        }
        return lo-1;
    }
    private void nextAnchor(){
        if(bubbles.wrongCut){u.toast("请先选择与工程时长一致的视频");return;}
        long t=position()-script.delay,first=-1;
        for(Script.Line line:visible){
            if(line.autoPoint&&!bubbles.allowEstimates)continue;
            for(Script.Point key:line.keys)if(key.visible()){
                long start=line.start+key.at;
                if(first<0)first=start;
                if(start>t+140){seek(start+script.delay+25);return;}
                break;
            }
        }
        if(first>=0)seek(first+script.delay+25);
    }
    private void step(int direction){
        if(visible.isEmpty()){seek(position()+direction*10000);return;}
        long t=position()-script.delay;
        int i=indexAt(t);
        if(direction>0)i++;
        else if(i>=0 && t-visible.get(i).start<700)i--;
        i=Math.max(0,Math.min(i,visible.size()-1));
        seek(visible.get(i).start+script.delay+25);
    }

    private void center(){
        if(list==null||visible.isEmpty())return;
        int i=highlight>=0?highlight:Math.max(0,Math.min(visible.size()-1,indexAt(position()-script.delay)+1));
        list.setSelectionFromTop(i,Math.max(0,list.getHeight()/3-u.dp(28)));
    }

    private void update(){
        if(dead)return;
        long pos=position(),at=pos-script.delay;
        if(lastClock!=pos||editor!=null){
            bubbles.time(editor==null?at:editor.at());
            if(editor==null && seek!=null && !drag){
                long limit=duration();
                if(pos/1000!=lastClock/1000||lastClock<0)now.setText(Ui.clock(pos));
                String whole=Ui.clock(limit);
                if(!whole.contentEquals(total.getText()))total.setText(whole);
                if(limit>0&&(lastClock<0||pos/150!=lastClock/150))seek.setProgress((int)(pos*10000/limit));
            }
            if(adapter!=null){
                int i=indexAt(at);
                int activeNow=i>=0 && visible.get(i).end>at?i:-1;
                if(activeNow<0){
                    script.active(at,bubbles.all,active);
                    if(!active.isEmpty())activeNow=visible.indexOf(active.get(active.size()-1));
                }
                if(activeNow!=highlight||lastClock<0){
                    highlight=activeNow;
                    adapter.notifyDataSetChanged();
                    if(SystemClock.elapsedRealtime()-lastScroll>4800 && (highlight>=0||lastClock<0))center();
                }
            }
            lastClock=pos;
        }
    }

    private final class LineRow extends LinearLayout {
        final TextView stamp,badge,body;
        final View edit;
        Script.Line item;
        LineRow(){
            super(a);
            setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);
            setPadding(u.dp(10),u.dp(6),u.dp(1),u.dp(6));
            setMinimumHeight(u.dp(62));
            LinearLayout meta=u.add(this,u.col(),59,-2);
            stamp=u.fill(meta,u.single("",11.5f,Ui.SUB,true));
            u.space(meta,3);
            badge=u.fill(meta,u.single("",11,Ui.PLUM,true));
            u.space(this,5);
            body=u.flex(this,u.text("",14.5f,Ui.INK,false),-2);
            body.setEllipsize(TextUtils.TruncateAt.END);body.setMaxLines(3);
            edit=u.add(this,u.action("edit","编辑台词",Ui.SUB,()->edit(item)),43,44);
            edit.setFocusable(false);
        }
        void bind(int pos){
            item=visible.get(pos);
            Script.Person person=script.people.get(item.role);
            boolean selected=pos==highlight;
            setBackground(selected?u.round(Ui.TINT,14):null);
            stamp.setText(Ui.clock(item.start));stamp.setTextColor(selected?Ui.PLUM:Ui.SUB);
            boolean show=person!=null&&(!item.estimated||bubbles.allowEstimates);
            badge.setVisibility(show?VISIBLE:GONE);
            if(show){
                badge.setText((item.estimated||item.autoPoint)?a.getString(R.string.estimated,person.name):person.name);
                badge.setTextColor(Ui.TONES[person.color]);
            }
            body.setText(item.display(bubbles.language));
            body.getPaint().setFakeBoldText(selected);
            body.setTextColor(selected?0xff4c3578:Ui.INK);
            edit.setContentDescription("编辑第"+(pos+1)+"句");
        }
    }
    private final class LinesAdapter extends BaseAdapter{
        @Override public int getCount(){return visible.size();}
        @Override public Object getItem(int pos){return visible.get(pos);}
        @Override public long getItemId(int pos){return pos;}
        @Override public View getView(int pos,View view,ViewGroup parent){
            LineRow v=view==null?new LineRow():(LineRow)view;
            v.bind(pos);return v;
        }
    }
    void saveSettings(){
        settings.edit().putInt("mode",bubbles.mode).putInt("lang",bubbles.language)
                .putBoolean("all",bubbles.all).putFloat("size",bubbles.scale)
                .putBoolean("guesses",bubbles.allowEstimates).apply();
    }
    void displayChanged(){
        saveSettings();
        rebuild();
    }
    void replaceScript(Script next,String source){
        Runnable apply=()->{
            pause();
            String before=work.subtitle;
            work.subtitle=source;
            a.work(()->{
                try{a.library.save(work,next);}
                catch(IOException error){work.subtitle=before;throw error;}
                return ()->{
                    script=next;bubbles.setScript(next);
                    bubbles.all=next.dialogueCount()==0||settings.getBoolean("all",false);
                    if(bubbles.mode==2)bubbles.mode=0;
                    checkDuration();applySubtitlePolicy();rebuild();
                    u.toast("已导入 "+next.size()+" 条字幕 · "+next.dialogueCount()+" 条对白");
                };
            });
        };
        if(script.size()==0){apply.run();return;}
        new AlertDialog.Builder(a).setTitle("更换当前字幕？")
                .setMessage("会替换本条播放记录中的编辑。需要保留时，请先在影片选项中导出字幕。")
                .setNegativeButton("取消",null).setPositiveButton("更换",(d,i)->apply.run()).show();
    }
    void edit(Script.Line line) {
        if(editor!=null || line==null)return;
        pause();
        editor=new EditorPane(this,line);
        bubbles.preview=editor.draft;bubbles.marking=true;
        editor.attach();
        rebuild();editor.jump();
    }
    void closeEditor(){
        film.marker(null);
        stage.setClickable(true);
        bubbles.preview=null;bubbles.override=null;bubbles.marking=false;
        editor=null;
        lastScroll=0;
        if(bubbles.mode==2)bubbles.mode=0;
        rebuild();
    }
    void saveEdited(Script next,Runnable success){
        a.work(()->{
            a.library.save(work,next);
            return ()->{
                script=next;bubbles.setScript(next);
                success.run();
            };
        });
    }
}
