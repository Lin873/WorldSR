package org.worldsr;

import java.util.ArrayDeque;

/** Sensor callbacks and camera exposure timestamps use elapsed realtime in ms. */
final class Motion {
    private static final class Sample {
        final long ms;
        final Pose pose;
        Sample(long ms,Pose pose){this.ms=ms;this.pose=pose;}
    }
    private final ArrayDeque<Sample> history=new ArrayDeque<>();
    private float initial=Float.NaN,yaw,pitch,upX,upY,upZ;

    synchronized void rotation(long ms,float[] r){
        upX=r[6];upY=r[7];upZ=r[8];
        // Avoid unstable azimuth near the vertical. Preserve the last valid heading.
        if(Math.hypot(r[2],r[5])>.32){
            float absolute=(float)Math.atan2(-r[2],-r[5]);
            if(!Float.isFinite(initial))initial=absolute;
            yaw=Tracker.wrap(absolute-initial);
        }
        pitch=(float)Math.atan2(upZ,Math.hypot(upX,upY));
        remember(ms,new Pose(0,0,yaw,pitch,
                (float)Math.atan2(upX,upY),Float.isFinite(initial)));
    }
    private void remember(long ms,Pose pose){
        while(!history.isEmpty()&&ms-history.getFirst().ms>2200)history.removeFirst();
        history.addLast(new Sample(ms,pose));
    }
    volatile float correction;
    Pose live(long ms){
        Pose p=at(ms);
        return new Pose(0,0,Tracker.wrap(p.yaw+correction),p.pitch,p.roll,p.oriented);
    }
    synchronized Pose at(long ms){
        Sample prev=null;
        for(Sample sample:history){
            if(sample.ms>ms){
                if(prev==null)return sample.ms-ms<=80?sample.pose:Pose.HOME;
                Pose a=prev.pose,b=sample.pose;
                if(sample.ms-prev.ms>200||a.oriented!=b.oriented)return a;
                float k=(ms-prev.ms)/(float)(sample.ms-prev.ms);
                return new Pose(0,0,Tracker.wrap(a.yaw+k*Tracker.wrap(b.yaw-a.yaw)),
                        a.pitch+k*(b.pitch-a.pitch),a.roll+k*Tracker.wrap(b.roll-a.roll),a.oriented);
            }
            prev=sample;
        }
        if(prev==null)return new Pose(0,0,0,Float.NaN,0,false);
        Pose p=prev.pose;
        return ms-prev.ms<=500?p:new Pose(0,0,p.yaw,Float.NaN,0,false);
    }

}
