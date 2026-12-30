package org.worldsr;

/** A chase camera orbiting a point on the ground. Shared by GL and Canvas. */
final class Viewpoint {
    static final float PIVOT=.735f, DISTANCE=4.65f;
    final float pivot,distance;
    final boolean overview;
    final Pose camera,actor;
    final float zoom,cos,sin,stridePhase;
    Viewpoint(Pose camera,Pose actor,float zoom,float phase){
        this(camera,actor,zoom,phase,false);
    }
    Viewpoint(Pose camera,Pose actor,float zoom,float phase,boolean overview){
        this.overview=overview;
        pivot=overview?.54f:PIVOT;distance=overview?7.4f:DISTANCE;
        this.camera=camera;this.actor=actor;this.zoom=zoom;stridePhase=phase;
        float angle=overview?Math.max(1.05f,Math.min(1.565f,1.51f+.46f*camera.pitch)):
                Math.max(.38f,Math.min(1.22f,.675f+.64f*camera.pitch));
        cos=(float)Math.cos(angle);sin=(float)Math.sin(angle);
    }
    Viewpoint orbit(float yaw,float pitch,float scale){
        return orbit(yaw,pitch,scale,0);
    }
    Viewpoint orbit(float yaw,float pitch,float scale,float focus){
        Pose eye=new Pose(camera.x,camera.z,Tracker.wrap(camera.yaw+yaw),
                camera.pitch+pitch,0,camera.oriented);
        // Keep the inspected point fixed on screen when rotating around it.
        eye=eye.at(camera.x+(camera.sin-eye.sin)*focus,camera.z+(camera.cos-eye.cos)*focus);
        return new Viewpoint(eye,actor,zoom*scale,stridePhase);
    }
    // Keep the room upright as the phone turns. Only a drag changes heading.
    Viewpoint overhead(float yaw,float pitch,float scale){
        Pose eye=new Pose(actor.x,actor.z,yaw,pitch,0,actor.oriented);
        return new Viewpoint(eye,actor,.51f*scale,stridePhase,true);
    }
    float depth(float y,float z){return distance+cos*z-sin*y;}
    float up(float y,float z){return y*cos+z*sin;}
    float screenY(float y,float z){return pivot-zoom*up(y,z)/depth(y,z);}

    /** UI thread only. The avatar moves first and the camera follows with a short delay. */
    static final class Follow {
        private Pose actor=Pose.HOME,eye=Pose.HOME;
        private long last;
        private float phase;
        Viewpoint tick(long now,Pose location,Pose live,float zoom){
            long dt=last==0?1000:Math.max(0,Math.min(100,now-last));last=now;
            float position=(float)(1-Math.exp(-dt/125.));
            float turn=(float)(1-Math.exp(-dt/54.));
            float chase=(float)(1-Math.exp(-dt/290.));
            float x=actor.x+position*(location.x-actor.x);
            float z=actor.z+position*(location.z-actor.z);
            float pitch=Float.isFinite(live.pitch)?live.pitch:0;
            double move=Math.hypot(x-actor.x,z-actor.z);
            phase+=move*5.1;
            actor=new Pose(x,z,live.yaw,pitch,0,live.oriented);
            eye=new Pose(eye.x+chase*(x-eye.x),eye.z+chase*(z-eye.z),
                    Tracker.wrap(eye.yaw+turn*Tracker.wrap(live.yaw-eye.yaw)),
                    eye.pitch+turn*(pitch-eye.pitch),0,live.oriented);
            float swing=(float)Math.sin(phase)*Math.min(1,(float)move*1000/Math.max(1,dt));
            return new Viewpoint(eye,actor,zoom,swing);
        }
    }
}
