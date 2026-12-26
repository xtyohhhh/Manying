package cn.manying.player;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Small shared design vocabulary for hand-drawn controls, text and accessible touch targets. */
final class Ui {
    static final int PAPER=0xfff9f7f4, INK=0xff282336, SUB=0xff70697b, LINE=0xffe4dfea;
    static final int PLUM=0xff675293, TINT=0xffece7f5, DARK=0xff201d2b, WHITE=Color.WHITE;
    static final int[] TONES={0xff685395,0xffae4f32,0xff386191,0xffa33f6d,
            0xff725242,0xff505068,0xff875e09,0xff82529b};
    static final int[] PAPER_TONES={0xfff2ecff,0xffffefe0,0xffe7f2ff,0xffffeaf2,
            0xfffbecdf,0xfff1eff5,0xfffff3cb,0xfff7e7ff};
    static final String[] SHAPES={"圆角","心声","惊叹","旁白"};
    static final String[] COLORS={"藤紫","琥珀","晴蓝","蔷薇","栗棕","石墨","蜂蜜","丁香"};
    static final String[] MODES={"气泡","普通","关闭"};
    static final String[] LANGS={"主字幕","双语","第二行"};
    final Activity a;
    final float density;
    Ui(Activity activity) { a=activity; density=a.getResources().getDisplayMetrics().density; }
    int dp(float n){return Math.round(n*density);}
    static int tint(int rgb,int alpha){return (rgb&0xffffff)|(alpha<<24);}
    static String clock(long ms){
        long sec=Math.max(0,ms/1000),hours=sec/3600;
        if(hours>0)return String.format(Locale.ROOT,"%d:%02d:%02d",hours,sec/60%60,sec%60);
        return String.format(Locale.ROOT,"%02d:%02d",sec/60,sec%60);
    }
    LinearLayout row(){
        LinearLayout v=new LinearLayout(a);v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    LinearLayout col(){
        LinearLayout v=new LinearLayout(a);v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    void pad(View v,float x,float y) { v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    void pad(View v,float l,float t,float r,float b) { v.setPadding(dp(l),dp(t),dp(r),dp(b)); }
    <T extends View> T add(LinearLayout parent,T child,float w,float h,float weight) {
        parent.addView(child,new LinearLayout.LayoutParams(w<0?(int)w:dp(w),h<0?(int)h:dp(h),weight));
        return child;
    }
    <T extends View> T add(LinearLayout parent,T child,float w,float h){return add(parent,child,w,h,0);}
    <T extends View> T fill(LinearLayout parent,T child){return add(parent,child,-1,-2);}
    <T extends View> T flex(LinearLayout parent,T child,float h){return add(parent,child,0,h,1);}
    void space(LinearLayout parent,int dp){add(parent,new Space(a),dp,dp);}
    void gap(LinearLayout parent){flex(parent,new Space(a),1);}
    void rule(LinearLayout parent){
        View v=new View(a);v.setBackgroundColor(LINE);
        parent.addView(v,new LinearLayout.LayoutParams(-1,Math.max(1,dp(.6f))));
    }
    TextView text(String msg,float sp,int color,boolean bold){
        TextView t=new TextView(a);t.setText(msg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
        t.setTextColor(color);t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(2),1);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        if(bold)t.getPaint().setFakeBoldText(true);
        return t;
    }
    TextView single(String msg,float sp,int color,boolean bold) {
        TextView v=text(msg,sp,color,bold);
        v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);return v;
    }
    GradientDrawable round(int color,float r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    void press(View child,int color,float radius,Runnable action){
        child.setClickable(true);child.setFocusable(true);
        child.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x307c74ac),
                round(color,radius),round(WHITE,radius)));
        child.setOnClickListener(v->action.run());
    }
    TextView button(String label,int bg,int fg,Runnable click){
        TextView t=single(label,14,fg,true);t.setGravity(Gravity.CENTER);pad(t,10,0);
        press(t,bg,14,click);
        return t;
    }
    View icon(String key,int color,int size){
        return new Glyph(a,key,color,dp(size));
    }
    View action(String key,String desc,int color,Runnable onClick){
        View v=icon(key,color,22);v.setContentDescription(desc);press(v,Color.TRANSPARENT,24,onClick);return v;
    }
    TextView tag(String s,int fg,int bg) {
        TextView v=single(s,11,fg,true);v.setGravity(Gravity.CENTER);
        v.setBackground(round(bg,7));pad(v,8,4);return v;
    }
    LinearLayout pill(String key,String label,int bg,int fg,Runnable action) {
        LinearLayout v=row();v.setGravity(Gravity.CENTER);
        add(v,icon(key,fg,20),25,28);space(v,6);add(v,single(label,15,fg,true),-2,-2);
        press(v,bg,16,action);v.setContentDescription(label);
        return v;
    }
    void toast(String text){Toast.makeText(a,text,Toast.LENGTH_SHORT).show();}
    static class Glyph extends View {
        private final int pixels;
        private final String key;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int[] HEIGHTS={4,8,6,9,3};
        private final Path neck=new Path();
        Glyph(Context c,String type,int color,int size) {
            super(c); pixels=size;key=type;
            paint.setColor(color);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);
        }
        void stroke(Canvas c,float... points){
            Path p=new Path();p.moveTo(points[0],points[1]);
            for(int i=2;i<points.length;i+=2)p.lineTo(points[i],points[i+1]);
            c.drawPath(p,paint);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float s=Math.min(pixels,Math.min(getWidth(),getHeight()))/24f;
            c.translate((getWidth()-s*24)/2,(getHeight()-s*24)/2);c.scale(s,s);
            Paint p=paint;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);
            switch(key) {
                case "brand":
                    p.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(1,2,23,19,6,6,p);
                    stroke(c,5,16,5,23,13,17);
                    p.setColor(PAPER);stroke(c,9,6,16,10.5f,9,15,9,6);
                    p.setColor(PLUM);break;
                case "back":stroke(c,14.7f,4,6.7f,12,14.7f,20);break;
                case "next":stroke(c,9,5,16,12,9,19);break;
                case "close":stroke(c,5,5,19,19);stroke(c,5,19,19,5);break;
                case "check":stroke(c,4,12,10,18,21,6);break;
                case "plus":stroke(c,12,4,12,20);stroke(c,4,12,20,12);break;
                case "play":
                    p.setStyle(Paint.Style.FILL);stroke(c,6,3,21,12,6,21,6,3);break;
                case "pause":
                    p.setStyle(Paint.Style.FILL);c.drawRoundRect(5,4,10,20,1.3f,1.3f,p);
                    c.drawRoundRect(14,4,19,20,1.3f,1.3f,p);break;
                case "prevCue":case "nextCue":
                    if(key.equals("nextCue")){c.translate(24,0);c.scale(-1,1);}
                    p.setStyle(Paint.Style.FILL);stroke(c,19,4,8,12,19,20,19,4);
                    c.drawRoundRect(4,4,6.5f,20,1,1,p);break;
                case "help":
                    c.drawCircle(12,12,9,p);stroke(c,12,11,12,16);c.drawPoint(12,7.5f,p);break;
                case "dots":
                    p.setStyle(Paint.Style.FILL);for(int x=5;x<22;x+=7)c.drawCircle(x,12,1.8f,p);break;
                case "settings":
                    stroke(c,3,7,7,7);stroke(c,13,7,21,7);stroke(c,3,17,11,17);stroke(c,17,17,21,17);
                    c.drawCircle(10,7,3,p);c.drawCircle(14,17,3,p);break;
                case "expand":case "contract":
                    for(int i=0;i<4;i++){
                        if(key.equals("expand")) stroke(c,3,9,3,3,9,3);else stroke(c,3,9,9,9,9,3);
                        c.rotate(90,12,12);
                    }break;
                case "target":
                    c.drawCircle(12,12,7.6f,p);c.drawCircle(12,12,2.2f,p);
                    for(int i=0;i<4;i++){stroke(c,12,1,12,5);c.rotate(90,12,12);}break;
                case "file":
                    stroke(c,5,3,15,3,20,8,20,21,5,21,5,3);stroke(c,14,3,14,9,19,9);
                    stroke(c,9,13,16,13);stroke(c,9,17,14,17);break;
                case "export":
                    stroke(c,3,14,3,20,21,20,21,14);stroke(c,12,15,12,3);stroke(c,6,9,12,3,18,9);break;
                case "film":
                    c.drawRoundRect(2,4,22,20,3,3,p);p.setStyle(Paint.Style.FILL);stroke(c,10,8,16,12,10,16);break;
                case "edit":
                    stroke(c,4,16,16,4,20,8,8,20,3,21,4,16);stroke(c,14,6,18,10);break;
                case "sound":
                    for(int i=0;i<5;i++){int h=HEIGHTS[i];stroke(c,4+4*i,12-h,4+4*i,12+h);}break;
                case "subtitle":
                    c.drawRoundRect(2,4,22,20,3,3,p);stroke(c,6,11,8,11);stroke(c,12,11,18,11);stroke(c,6,15,14,15);stroke(c,17,15,18,15);break;
                case "person":
                    c.drawCircle(12,7,4,p);
                    neck.rewind();neck.moveTo(4,21);neck.cubicTo(4,11,20,11,20,21);c.drawPath(neck,p);break;
                case "bubble":
                    c.drawRoundRect(2,3,22,18,5,5,p);stroke(c,6,18,6,22,12,18);stroke(c,7,9,17,9);stroke(c,7,13,13,13);break;
                case "restore":
                    c.drawArc(4,4,20,20,202,295,false,p);stroke(c,3,3,3,10,9,10);break;
                default:break;
            }
        }
    }
}
