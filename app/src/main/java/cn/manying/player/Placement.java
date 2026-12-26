package cn.manying.player;

import java.util.List;

/** Pixel geometry only. This is independent of Android so layouts can be regression tested. */
final class Placement {
    static final class Box {
        final float l,t,r,b;
        Box(float l,float t,float r,float b){this.l=l;this.t=t;this.r=r;this.b=b;}
        float cx(){return (l+r)*.5f;}
        float cy(){return (t+b)*.5f;}
        float w(){return r-l;}
        float h(){return b-t;}
        Box pad(float x){return new Box(l-x,t-x,r+x,b+x);}
        boolean includes(float x,float y){return x>=l && x<=r && y>=t && y<=b;}
        float overlap(Box o){
            return Math.max(0,Math.min(r,o.r)-Math.max(l,o.l)) * Math.max(0,Math.min(b,o.b)-Math.max(t,o.t));
        }
    }
    private static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}

    /** Choose a stable position near the speaker, considering all visible faces and occupied bubbles. */
    static Box choose(float w,float h,float bw,float bh,float margin,Script.Point pt,boolean top,
                      List<Box> guards,List<Box> used,Box previous) {
        float maxX=w-bw-margin, maxY=h-bh-margin;
        float ax=pt==null?w*.5f:w*pt.x, ay=pt==null?(top?0:h):pt.y*h;
        float radius=pt==null?0:pt.radius*h;
        float desiredX=clamp(ax-bw*.5f,margin,maxX);
        float desiredY=pt==null?(top?margin:maxY):ay-radius-bh-margin*1.7f;
        Box best=null;
        double bestScore=Double.POSITIVE_INFINITY;
        // Evaluate the intended spot, the previous spot, each face edge and an evenly spaced grid.
        int count=Math.min(guards.size(),12)+used.size();
        for(int i=-2-count*4;i<9*8;i++) {
            float x,y;
            if(i==-2) {x=desiredX;y=desiredY;}
            else if(i==-1) {
                if(previous==null || Math.abs(previous.w()-bw)>.5f || Math.abs(previous.h()-bh)>.5f) continue;
                x=previous.l;y=previous.t;
            } else if(i<0) {
                int k=-3-i, pos=k/4;
                Box f=pos<used.size()?used.get(pos):guards.get(pos-used.size());
                float gap=margin*1.1f;
                x=desiredX;y=clamp(ay-bh*.5f,margin,maxY);
                switch(k%4) {
                    case 0: y=f.t-gap-bh;break;
                    case 1: y=f.b+gap;break;
                    case 2: x=f.l-gap-bw;break;
                    default:x=f.r+gap;
                }
            } else {
                x=margin+(maxX-margin)*(i%9)/8f;
                y=margin+(maxY-margin)*(i/9)/7f;
            }
            x=clamp(x,margin,maxX);
            y=clamp(y,margin,maxY);
            Box c=new Box(x,y,x+bw,y+bh);
            float dx=(x-desiredX)/h,dy=(y-desiredY)/h;
            double score=dx*dx+dy*dy*.64;
            if(pt!=null) {
                float nearX=clamp(ax,c.l,c.r), nearY=clamp(ay,c.t,c.b);
                double distance=Math.hypot(ax-nearX,ay-nearY)/h;
                score+=.9*Math.abs(distance-radius/h-.08);
                if(distance < Math.max(.068,radius/h*.65)) score+=40;
                if(c.cy()>ay) score+=.08;
            }
            if(previous!=null) score+=Math.min(.23,Math.hypot(x-previous.l,y-previous.t)/h*.62);
            Box safe=c.pad(margin*.38f);
            for (Box f:guards) {
                float overlap=safe.overlap(f);
                if(overlap>0) score+=6+65*overlap/Math.max(1,bw*bh);
            }
            for (Box o:used) {
                float overlap=safe.overlap(o);
                if(overlap>0) score+=400+400*overlap/Math.max(1,bw*bh);
            }
            if(score<bestScore){bestScore=score;best=c;}
        }
        return best;
    }

    // Omit tails that would have to cross other speakers or span an implausible distance.
    static boolean safeTail(Box b,float x,float y,float height,List<Box> guards,List<Box> used) {
        float nearX=clamp(x,b.l,b.r),nearY=clamp(y,b.t,b.b);
        double length=Math.hypot(x-nearX,y-nearY);
        if(length<height*.048 || length>height*.64) return false;
        for(int step=1;step<=16;step++){
            float u=step/16f;
            float px=nearX+u*(x-nearX),py=nearY+u*(y-nearY);
            for(Box f:guards)if(!f.includes(x,y)&&f.includes(px,py))return false;
            for(Box o:used)if(o!=b&&o.includes(px,py))return false;
        }
        return true;
    }
}
