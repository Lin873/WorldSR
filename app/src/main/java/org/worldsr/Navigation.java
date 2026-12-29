package org.worldsr;

/** Align XRSLAM's gravity-aligned XY plane to session right/forward axes.
 * No IMU-only translation, step guesses or jumps across tracking losses. */
final class Navigation {
    float x,z,height;
    private double startX,startY,startH,c,s;
    private long last;
    private float yawOffset;
    private boolean aligned;
    private int good;
    boolean tracking;
    boolean accept(double[] raw,long ms,Pose attitude){
        return accept(raw,ms,attitude,false);
    }
    boolean accept(double[] raw,long ms,Pose attitude,boolean stationary){
        if(!attitude.oriented||raw[0]<10||Math.hypot(raw[4],raw[5])<.28)return false;
        for(int i=0;i<10;i++)if(!Double.isFinite(raw[i]))return false;
        double yaw=Math.atan2(raw[4],raw[5]);
        if(!aligned){
            startX=raw[1];startY=raw[2];startH=raw[3];
            double angle=yaw-attitude.yaw;
            c=Math.cos(angle);s=Math.sin(angle);
            aligned=true;last=ms;
        }
        double nextX=right(raw[1],raw[2]),nextZ=forward(raw[1],raw[2]);
        double dh=raw[3]-startH;
        double dt=(ms-last)*.001;
        double turn=Tracker.wrap(yaw-Math.atan2(s,c)-attitude.yaw);
        if(dt<0||dt>.85||Math.hypot(nextX-x,nextZ-z)>Math.min(.85,.065+3.4*dt)||
                Math.abs(dh-height)>Math.min(.45,.06+2.6*dt)||Math.abs(Tracker.wrap(turn-yawOffset))>.32)return false;
        last=ms;
        if(stationary&&tracking){
            // Remove accumulated solver drift from the transform shared by
            // camera and landmarks. Unlocking must not replay the drift.
            startX=raw[1]-(x*c+z*s);
            startY=raw[2]-(-x*s+z*c);
            startH=raw[3]-height;
            return true;
        }
        yawOffset+=.12f*Tracker.wrap(turn-yawOffset);
        if(Math.hypot(nextX-x,nextZ-z)>.012){
            x=(float)nextX;z=(float)nextZ;
        }
        height=(float)dh;
        tracking=++good>=4;
        return true;
    }
    float right(double a,double b){return (float)((a-startX)*c-(b-startY)*s);}
    float forward(double a,double b){return (float)((a-startX)*s+(b-startY)*c);}
    float relativeHeight(double h){return (float)(h-startH);}
    Pose apply(Pose p){
        return new Pose(tracking?x:0,tracking?z:0,Tracker.wrap(p.yaw+yawOffset),p.pitch,p.roll,p.oriented);
    }
}
