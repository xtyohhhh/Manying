package cn.manying.player;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** Both video and overlay share these bounds. Only the editor intercepts spatial input. */
final class VideoFrame extends FrameLayout {
    interface Marker { void place(float x,float y); }
    private Marker marker;
    private float x=.5f, y=.5f;
    VideoFrame(Context c){super(c);}
    void marker(Marker m){
        marker=m;setClickable(m!=null);setFocusable(m!=null);
        setContentDescription(m==null?null:"在画面中标记说话人，辅助点击默认居中");
        x=y=.5f;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(marker==null)return super.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP && getWidth()>0 && getHeight()>0){
            x=e.getX()/getWidth();y=e.getY()/getHeight();
            performClick();
        }
        return true;
    }
    @Override public boolean performClick(){
        boolean handled=super.performClick();
        if(marker==null)return handled;
        marker.place(x,y);x=y=.5f;
        return true;
    }
}
