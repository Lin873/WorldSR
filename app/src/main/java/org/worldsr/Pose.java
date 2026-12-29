package org.worldsr;

/** Metres in a session-local floor plane. +Z is the initial view, yaw turns right. */
final class Pose {
    static final Pose HOME=new Pose(0,0,0,0,0,false);
    final float x,z,yaw,pitch,roll,cos,sin;
    final boolean oriented;
    Pose(float x,float z,float yaw,float pitch,float roll,boolean oriented){
        this.x=x;this.z=z;this.yaw=yaw;this.pitch=pitch;this.roll=roll;this.oriented=oriented;
        cos=(float)Math.cos(yaw);sin=(float)Math.sin(yaw);
    }
    Pose at(float x,float z){return new Pose(x,z,yaw,pitch,roll,oriented);}
    float worldX(float right,float forward){return x+right*cos+forward*sin;}
    float worldZ(float right,float forward){return z+forward*cos-right*sin;}
    float right(float wx,float wz){return (wx-x)*cos-(wz-z)*sin;}
    float forward(float wx,float wz){return (wz-z)*cos+(wx-x)*sin;}
    Target local(Target t){
        Target out=t.snapshot(t.opacity);
        out.x=right(t.x,t.z);out.z=forward(t.x,t.z);
        out.yaw=Tracker.wrap(t.yaw-yaw);out.confidence=t.confidence;
        return out;
    }
}
