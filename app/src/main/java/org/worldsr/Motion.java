package org.worldsr;

import java.util.ArrayDeque;

/** Sensor callbacks and camera exposure timestamps use elapsed realtime in ms. */
final class Motion {
    private static final class Sample {
        final long ms;
        final Pose pose;
        Sample(long ms,Pose pose){this.ms=ms;this.pose=pose;}
    }
    private static final class Step {
        final long peak;
        final float yaw;
        Step(long peak,float yaw){this.peak=peak;this.yaw=yaw;}
    }
    private final ArrayDeque<Sample> history=new ArrayDeque<>();
    private final ArrayDeque<Step> steps=new ArrayDeque<>();
    private float initial=Float.NaN,yaw,pitch,upX,upY,upZ;
    private long lastOrientation=-1000;

    synchronized void rotation(long ms,float[] r){
        upX=r[6];upY=r[7];upZ=r[8];
        lastOrientation=ms;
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

    private long last=-1,warm,peak=-1,accepted=-1000;
    private float baseline,filtered,peakValue,peakYaw,peakPitch;
    private float gx,gy,gz;
    synchronized void acceleration(long ms,float ax,float ay,float az){
        long dt=ms-last;
        if(last>=0&&dt<=0)return;
        boolean reset=last<0||dt>200;
        last=ms;
        // On phones without a rotation vector, retain a gravity-only tilt estimate.
        if(ms-lastOrientation>500){
            float k=reset?1:(float)(1-Math.exp(-dt/180.));
            gx+=k*(ax-gx);gy+=k*(ay-gy);gz+=k*(az-gz);
            remember(ms,new Pose(0,0,yaw,(float)Math.atan2(gz,Math.hypot(gx,gy)),0,false));
            peak=-1;warm=ms;baseline=9.81f;filtered=0;return;
        }
        // Vertical specific force is independent of the direction the phone points.
        float vertical=ax*upX+ay*upY+az*upZ;
        if(reset||Math.abs(vertical-9.81f)>8){
            peak=-1;warm=ms;baseline=9.81f;filtered=0;return;
        }
        baseline+=(vertical-baseline)*(1-Math.exp(-dt/650.));
        filtered+=(vertical-baseline-filtered)*(1-Math.exp(-dt/48.));
        if(ms-warm<320||ms-accepted<300||!Float.isFinite(initial))return;
        if(peak>=0&&(ms-peak>410||Math.abs(Tracker.wrap(yaw-peakYaw))>.52f||Math.abs(pitch-peakPitch)>.32f))peak=-1;
        if(filtered>.68f&&(peak<0||filtered>peakValue)){
            peak=ms;peakValue=filtered;peakYaw=yaw;peakPitch=pitch;
        }
        if(peak>=0&&filtered<-.36f){
            if(ms-peak>=75 && peakValue-filtered>1.15f){
                if(steps.size()>=8)steps.removeFirst();
                steps.addLast(new Step(peak,peakYaw));accepted=peak;
            }
            peak=-1;
        }
    }

    // Camera-thread displacement. Optical flow can steer a step but cannot create
    // one on its own (panning, shaking and moving subjects must not drive the map).
    private static final class Flow {
        final long ms;
        final float dx,dz;
        Flow(long ms,float[] delta){this.ms=ms;dx=delta[0];dz=delta[1];}
    }
    private final ArrayDeque<Flow> window=new ArrayDeque<>();
    private float x,z;
    private long lastFlow=-1000,previousStep=-1000;
    int count;
    boolean visual;
    synchronized Pose advance(Pose attitude,long ms,float[] delta,float stride){
        if(ms-lastFlow>350)window.clear();
        while(!window.isEmpty()&&ms-window.getFirst().ms>580)window.removeFirst();
        if(delta!=null){
            window.addLast(new Flow(ms,delta));lastFlow=ms;
        }
        while(!steps.isEmpty()&&steps.getFirst().peak<=ms){
            Step step=steps.removeFirst();
            if(ms-step.peak>800||!attitude.oriented)continue;
            float dx=0,dz=0,length=0;
            int recent=0;
            float recentTravel=0;
            for(Flow f:window){
                if(ms-f.ms<300){
                    recent++;
                    recentTravel+=Math.hypot(f.dx,f.dz);
                }
                dx+=f.dx;dz+=f.dz;length+=Math.hypot(f.dx,f.dz);
            }
            int samples=window.size();
            double travel=Math.hypot(dx,dz);
            // A stationary, textured view can veto an isolated handset bump.
            if(recent>=3&&ms-lastFlow<130&&recentTravel<.04){
                window.clear();continue;
            }
            visual=samples>=2&&travel>.13&&travel>.70*length&&ms-lastFlow<230;
            float distance=stride;
            if(visual){
                // Only blend metric flow when a full inter-step interval was observed.
                if(step.peak-previousStep<900 && samples>=3)
                    distance+=.35f*(Math.max(.55f*stride,Math.min(1.4f*stride,(float)travel))-stride);
                x+=distance*dx/travel;z+=distance*dz/travel;
            }else{
                x+=distance*Math.sin(step.yaw);z+=distance*Math.cos(step.yaw);
            }
            count++;previousStep=step.peak;
            window.clear();
        }
        return attitude.at(x,z);
    }
}
