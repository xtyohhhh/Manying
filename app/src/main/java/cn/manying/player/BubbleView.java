package cn.manying.player;

import android.content.Context;
import android.graphics.*;
import android.text.*;
import android.view.View;
import java.util.*;

/** A transparent layer matching only the visible film, excluding letterbox and controls. */
final class BubbleView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Script.Line> active=new ArrayList<>();
    private final ArrayList<Placement.Box> guards=new ArrayList<>(),used=new ArrayList<>();
    private final ArrayList<Caption> cache=new ArrayList<>();
    private final float dp;
    private long ms,previousTime=-1000,validUntil=Long.MIN_VALUE;
    private final StringBuilder plain=new StringBuilder();
    private final Caption[] spare={new Caption(),new Caption()};
    private Script script;
    int mode,language;
    boolean all,allowEstimates=true,wrongCut;
    float scale=1f;
    String embedded="";
    Script.Line preview;
    Script.Person override;
    boolean marking;

    BubbleView(Context context) {
        super(context);dp=getResources().getDisplayMetrics().density;
        paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void setScript(Script s){script=s;embedded="";preview=null;marking=false;reset();}
    void reset(){
        cache.clear();previousTime=-1000;validUntil=Long.MIN_VALUE;
        for(Caption b:spare)b.line=null;
        invalidate();
    }
    void time(long value) {
        long old=ms;ms=value;
        if(value<old || value>=validUntil)invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){reset();}

    private static class Caption {
        Script.Line line;
        String value,label;
        StaticLayout glyphs;
        float bw,bh,px,py,title,fs;
        int color,shape,quantity;
        Placement.Box rect;
        Placement.Box manualGuard;
        Placement.Box[] faces;
        Script.Point point,placed;
        int zone;
    }

    private StaticLayout typeset(String text,float size,int width,int maxLines,int color,boolean bold) {
        TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setFakeBoldText(bold);
        p.setTextSize(size);p.setColor(color);p.setTextAlign(Paint.Align.LEFT);
        return StaticLayout.Builder.obtain(text,0,text.length(),p,Math.max(1,width))
                .setIncludePad(false).setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(size*.11f,1f).setMaxLines(Math.max(1,maxLines))
                .setEllipsize(TextUtils.TruncateAt.END).setEllipsizedWidth(Math.max(1,width))
                .build();
    }
    private void measureCaption(Caption b,int count) {
        String content=b.line.display(language);
        b.faces=new Placement.Box[b.line.avoid.size()];
        b.manualGuard=null;
        for(int i=0;i<b.faces.length;i++){
            Script.Guard f=b.line.avoid.get(i);
            b.faces[i]=new Placement.Box(f.left*getWidth(),f.top*getHeight(),f.right*getWidth(),f.bottom*getHeight());
        }
        Script.Person role=preview==null?script.people.get(b.line.role):override;
        b.label=role==null?"":role.name;
        if(preview==null && b.line.estimated && !allowEstimates)b.label="";
        b.shape=role==null?Script.ROUND:role.shape;
        b.color=role==null?5:role.color;
        if(preview==null&&b.line.estimated&&!allowEstimates){b.color=5;b.shape=Script.ROUND;}
        b.quantity=count;b.value=content;
        float w=getWidth(),h=getHeight(),unit=Math.min(w,h*1.78f);
        float sz=Math.min(26*dp,Math.max(dp*12.8f,unit*.039f))*scale;
        if(count>1)sz*=.91f;
        sz=Math.min(sz,h*.122f);
        float maxW=w*(count>1?.43f:.708f);
        float maxH=h*(count>1?.39f:.52f);
        for(int i=0;i<6;i++) {
            b.fs=sz;
            b.px=sz*(b.shape==Script.BURST?1.14f:.9f);
            b.py=sz*(b.shape==Script.CLOUD?.7f:.58f);
            b.title=b.label.isEmpty()?0:sz*.96f;
            int tw=Math.max(1,(int)(maxW-b.px*2));
            int maxLines=Math.max(1,(int)((maxH-b.title-2*b.py)/(sz*1.22f)));
            StaticLayout l=typeset(content,sz,tw,maxLines,Ui.INK,true);
            if(l.getEllipsisCount(l.getLineCount()-1)>0 && i<5 && sz>dp*10.8f){
                sz*=.907f;continue;
            }
            float longest=Math.min(tw,sz*(b.label.isEmpty()?2.5f:3.2f));
            for(int r=0;r<l.getLineCount();r++)longest=Math.max(longest,l.getLineWidth(r)+1);
            if(!b.label.isEmpty()){
                paint.setTextSize(sz*.72f);
                longest=Math.max(longest,Math.min(tw,paint.measureText(b.label)+sz));
            }
            int actual=Math.max(1,Math.min(tw,(int)Math.ceil(longest)+1));
            StaticLayout compact=typeset(content,sz,actual,maxLines,Ui.INK,true);
            b.glyphs=compact.getLineCount()==l.getLineCount()&&
                    compact.getEllipsisCount(compact.getLineCount()-1)==0 ? compact : l;
            b.bw=b.glyphs.getWidth()+2*b.px;
            b.bh=b.glyphs.getHeight()+2*b.py+b.title;
            break;
        }
    }
    // Reuse the display list until the next time boundary. Only a moving pointer
    // (or a seek) needs continuous invalidation while a sentence is on screen.
    private void boundaries(){
        validUntil=Long.MAX_VALUE;
        if(preview==null) {
            int next=script.before(ms)+1;
            if(next<script.size())validUntil=script.lines.get(next).start;
        }
        for(Script.Line l:active) {
            if(l.end>ms)validUntil=Math.min(validUntil,l.end);
            if(mode!=0&&preview==null)continue;
            long t=ms-l.start;
            for(Script.Guard f:l.avoid) {
                if(f.from>t)validUntil=Math.min(validUntil,f.from+l.start);
                if(f.until>t)validUntil=Math.min(validUntil,f.until+l.start);
            }
            Script.Point prev=null;
            for(Script.Point pt:l.keys) {
                if(pt.at>t) {
                    validUntil=Math.min(validUntil,pt.at+l.start);
                    if(!pt.cut && pt.visible() && prev!=null && prev.visible())validUntil=ms+1;
                    break;
                }
                prev=pt;
            }
        }
    }
    private void prepareEmbedded() {
        if(cache.isEmpty()||!embedded.equals(cache.get(0).line.text)){
            cache.clear();active.add(new Script.Line(0,Long.MAX_VALUE,embedded,"","",0,false));
        }else active.add(cache.get(0).line);
    }
    private Placement.Box pointGuard(Caption b,Script.Point pos) {
        float x=pos.x*getWidth(),y=pos.y*getHeight(),r=pos.radius*getHeight();
        if(b.manualGuard==null || Math.abs(b.manualGuard.cx()-x)>r*.12f ||
                Math.abs(b.manualGuard.t-(y-r*1.2f))>r*.12f)
            b.manualGuard=new Placement.Box(x-r,y-r*1.2f,x+r,y+r*.74f);
        return b.manualGuard;
    }
    @Override protected void onDraw(Canvas c) {
        if(script==null||getWidth()<30||getHeight()<25)return;
        if(mode==2 && preview==null)return;
        active.clear();
        if(preview!=null)active.add(preview);else script.active(ms,all,active);
        boundaries();
        if(active.isEmpty()) {
            if(!embedded.isEmpty() && script.size()==0) {
                if(mode==1){drawPlain(c,embedded);return;}
                prepareEmbedded();
            } else {
                if(!cache.isEmpty())cache.clear();
                previousTime=-1000;return;
            }
        }
        if(preview==null && (mode==1 || active.size()>2 ||
                (active.size()==1&&active.get(0).kind!=Script.DIALOGUE))){
            StringBuilder s=plain;plain.setLength(0);
            for(Script.Line l:active){
                if(s.length()>0)s.append('\n');
                s.append(l.display(language));
                if (s.length()>2048)break;
            }
            drawPlain(c,s.toString());return;
        }
        int w=getWidth(),h=getHeight(),count=active.size();
        float margin=Math.min(Math.min(w,h)*.048f,dp*19);
        boolean discontinuity=(previousTime>ms || ms-previousTime>380);
        previousTime=ms;
        guards.clear();used.clear();
        while(cache.size()>count)cache.remove(cache.size()-1);
        for(int i=0;i<count;i++){
            Script.Line l=active.get(i);
            if(i==cache.size())cache.add(spare[i]);
            Caption b=cache.get(i);
            if(b.line!=l||b.quantity!=count){
                b.line=l;b.rect=null;b.point=null;measureCaption(b,count);
            }
            int zone=0;
            for(int j=0;j<l.avoid.size()&&!wrongCut;j++){
                Script.Guard f=l.avoid.get(j);
                if(f.from>ms-l.start||ms-l.start>=f.until)continue;
                zone=31*zone+System.identityHashCode(f);
                if(guards.size()<18)guards.add(b.faces[j]);
            }
            Script.Point pos=preview==null&&(wrongCut||(!allowEstimates&&l.autoPoint))?null:l.locate(ms);
            if(pos!=null && zone==0){
                guards.add(pointGuard(b,pos));
            }
            if(discontinuity || (b.point==null)!=(pos==null) || zone!=b.zone ||
                    (pos!=null && b.point!=null && (Math.abs(pos.x-b.point.x)>.16f || Math.abs(pos.y-b.point.y)>.21f))){
                b.rect=null;
            }
            b.point=pos;b.zone=zone;
        }
        for(Caption b:cache) {
            boolean move=b.rect==null||count>1;
            if(!move && b.point!=null && b.placed!=null) {
                move=Math.abs(b.point.x-b.placed.x)>.045f || Math.abs(b.point.y-b.placed.y)>.055f;
                for(Placement.Box f:guards) if(b.rect.overlap(f)>0){move=true;break;}
            }
            if(move){
                b.rect=Placement.choose(w,h,b.bw,b.bh,margin,b.point,b.line.top,guards,used,b.rect);
                b.placed=b.point;
            }
            used.add(b.rect);
        }
        if(used.size()>1&&used.get(0).overlap(used.get(1))>0) {
            drawPlain(c,active.get(0).display(language)+"\n"+active.get(1).display(language));return;
        }
        for(Caption b:cache)drawBubble(c,b);
        if(marking&&preview!=null){
            Script.Point tip=preview.locate(ms);
            if(tip!=null){
                float x=tip.x*w,y=tip.y*h;
                paint.setStyle(Paint.Style.STROKE);paint.setColor(0x88000000);paint.setStrokeWidth(dp*4);
                c.drawCircle(x,y,dp*10,paint);paint.setColor(Color.WHITE);paint.setStrokeWidth(dp*2);
                c.drawCircle(x,y,dp*10,paint);paint.setStyle(Paint.Style.FILL);c.drawCircle(x,y,3*dp,paint);
            }
        }
    }
    private void drawPlain(Canvas c,String text) {
        int w=getWidth(),h=getHeight();
        float fs=Math.min(h*.11f,Math.max(13*dp,Math.min(26*dp,w*.04f)))*scale;
        StaticLayout l=null;
        for(int i=0;i<5;i++){
            int cap=Math.max(1,(int)(h*.74f/(fs*1.25f)));
            l=typeset(text,fs,(int)(w*.91f),cap,Color.WHITE,true);
            if(l.getEllipsisCount(l.getLineCount()-1)==0 || fs<dp*11 || i==4)break;
            fs*=.9f;
        }
        int sh=l.getHeight();float x=(w-l.getWidth())*.5f,y=h-sh-h*.084f;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xb3181424);
        c.save();c.translate(x,y);
        float pad=fs*.19f;
        for(int i=0;i<l.getLineCount();i++)
            c.drawRoundRect(l.getLineLeft(i)-2*pad,l.getLineTop(i)-pad,
                    l.getLineRight(i)+2*pad,l.getLineBottom(i)+pad,pad,pad,paint);
        l.draw(c);c.restore();
    }

    private void drawBubble(Canvas c,Caption b){
        Placement.Box box=b.rect;
        float unit=b.fs,border=Math.max(1,unit*.106f);
        int ink=Ui.TONES[b.color],paper=Ui.PAPER_TONES[b.color];
        Path body=new Path();
        float rad=b.shape==Script.PANEL?unit*.26f:Math.min(box.h()*.42f,unit*1.22f);
        body.addRoundRect(box.l,box.t,box.r,box.b,rad,rad,Path.Direction.CW);
        if(b.shape==Script.CLOUD) {
            // Rounded scallops along a thought cloud.
            for(int j=0;j<18;j++){
                double angle=j*Math.PI/9;
                float x=box.cx()+(box.w()*.5f-unit*.63f)*(float)Math.cos(angle);
                float y=box.cy()+(box.h()*.5f-unit*.53f)*(float)Math.sin(angle);
                Path q=new Path();q.addCircle(x,y,unit*.73f,Path.Direction.CW);body.op(q,Path.Op.UNION);
            }
        }else if(b.shape==Script.BURST) {
            for(int i=0;i<14;i++) {
                double a=i*Math.PI/7;
                float ux=(float)Math.cos(a),uy=(float)Math.sin(a);
                float d=Math.min(box.w()*.45f/(Math.abs(ux)+.001f),box.h()*.46f/(Math.abs(uy)+.001f));
                float x=box.cx()+d*ux,y=box.cy()+d*uy;
                Path spike=new Path();spike.moveTo(x-uy*unit*.49f-ux*unit*.6f,y+ux*unit*.49f-uy*unit*.6f);
                spike.lineTo(x+ux*unit*.65f,y+uy*unit*.65f);
                spike.lineTo(x+uy*unit*.49f-ux*unit*.6f,y-ux*unit*.49f-uy*unit*.6f);
                spike.close();body.op(spike,Path.Op.UNION);
            }
        }
        if(b.point!=null && b.shape!=Script.PANEL){
            float x=b.point.x*getWidth(),y=b.point.y*getHeight();
            if(Placement.safeTail(box,x,y,getHeight(),guards,used)){
                float dx=x-box.cx(),dy=y-box.cy(),mag=(float)Math.hypot(dx,dy);
                if(mag>0) {
                    float ux=dx/mag,uy=dy/mag;
                    float edge=Math.min(box.w()*.5f/(Math.abs(ux)+.001f),box.h()*.5f/(Math.abs(uy)+.001f));
                    float len=mag-edge;
                    float dist=mag-Math.min(len*.58f,Math.max(unit*.55f,b.point.radius*getHeight()*.86f));
                    if (b.shape==Script.CLOUD) {
                        for(int i=1;i<=3;i++) {
                            float m=edge+(dist-edge)*i/3;
                            body.addCircle(box.cx()+m*ux,box.cy()+m*uy,(.32f-i*.065f)*unit,Path.Direction.CW);
                        }
                    }else{
                        Path tail=new Path();
                        float start=Math.max(0,edge-unit*.87f),tw=Math.min(unit*.91f,len*.72f);
                        float fromX=box.cx()+ux*start, fromY=box.cy()+uy*start;
                        tail.moveTo(fromX-uy*tw,fromY+ux*tw);
                        tail.lineTo(box.cx()+dist*ux,box.cy()+dist*uy);
                        tail.lineTo(fromX+uy*tw,fromY-ux*tw);tail.close();
                        body.op(tail,Path.Op.UNION);
                    }
                }
            }
        }
        paint.setStyle(Paint.Style.FILL);paint.setColor(0x42302741);
        c.save();c.translate(0,unit*.16f);c.drawPath(body,paint);c.restore();
        paint.setColor(paper);c.drawPath(body,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setColor(ink);paint.setStrokeWidth(border);
        c.drawPath(body,paint);
        if(!b.label.isEmpty()) {
            float x=box.l+b.px,y=box.t+b.py;
            paint.setColor(ink);paint.setStyle(b.line.estimated||b.line.autoPoint?Paint.Style.STROKE:Paint.Style.FILL);
            paint.setStrokeWidth(border*.9f);
            c.drawCircle(x+unit*.19f,y+unit*.36f,unit*.155f,paint);
            paint.setStyle(Paint.Style.FILL);paint.setTextSize(unit*.70f);
            paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
            String label=TextUtils.ellipsize(b.label,new TextPaint(paint),b.glyphs.getWidth()-unit*.65f,
                    TextUtils.TruncateAt.END).toString();
            c.drawText(label,x+unit*.58f,y+unit*.63f,paint);
        }
        c.save();c.translate(box.l+b.px,box.t+b.py+b.title);b.glyphs.draw(c);c.restore();
    }
}
