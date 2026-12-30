package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.Camera;
import org.worldsr.WireMap.V;

/** Frozen at exposure time. Sensor coordinates include distortion. Public UV
 * coordinates are upright, [0,1] over the photo only, without detector bars. */
final class DepthCamera {
    final Camera lens;
    final int width,height,angle,cm,generation;
    final float spanU,spanV;
    final V[] landmarks;
    final List<Boundaries.Wall> walls;

    DepthCamera(int w,int h,int angle,int cm,int generation,double[] k,
                Pose pose,Navigation nav,double[] sample,int count){
        this(w,h,angle,cm,generation,k,pose,nav,sample,count,Collections.emptyList());
    }
    DepthCamera(int w,int h,int angle,int cm,int generation,double[] k,
                Pose pose,Navigation nav,double[] sample,int count,List<Boundaries.Wall> walls){
        this.walls=walls;
        width=w;height=h;this.angle=angle;this.cm=cm;this.generation=generation;
        spanU=(angle%180==0?w:h)/(float)Math.max(w,h);
        spanV=(angle%180==0?h:w)/(float)Math.max(w,h);
        if(count>=10){
            lens=new Camera(sample,nav,.01f*cm,k);
            landmarks=new V[(count-10)/3];
            for(int i=0;i<landmarks.length;i++)landmarks[i]=Camera.point(sample,10+3*i,nav,.01f*cm);
        }else{
            // Rotation-only startup has no metric anchors. It may never contribute to history.
            double pitch=Float.isFinite(pose.pitch)?pose.pitch:0;
            V forward=new V(pose.sin*Math.cos(pitch),-Math.sin(pitch),pose.cos*Math.cos(pitch));
            V right=new V(pose.cos,0,-pose.sin);
            double twist=pose.roll-Math.toRadians(angle);
            V sensorX=right.mul(Math.cos(twist)).sub(right.cross(forward).mul(Math.sin(twist)));
            lens=new Camera(new V(pose.x,.01f*cm,pose.z),sensorX,forward,k);
            landmarks=new V[0];
        }
    }
    // The tracker keeps its own coordinate system. Only downstream
    // surface fusion and rendering consume a loop-corrected camera.
    private DepthCamera(DepthCamera src,RoomLoop.Transform t){
        width=src.width;height=src.height;angle=src.angle;cm=src.cm;generation=src.generation;
        spanU=src.spanU;spanV=src.spanV;
        Camera a=src.lens;
        lens=new Camera(t.point(a.eye),t.axis(a.right),t.axis(a.forward),a.k);
        landmarks=new V[0];walls=Collections.emptyList();
    }
    DepthCamera mapped(RoomLoop.Transform t){return t==RoomLoop.Transform.ID?this:new DepthCamera(this,t);}
    float squareU(float u){return .5f+(u-.5f)*spanU;}
    float squareV(float v){return .5f+(v-.5f)*spanV;}

    V ray(double u,double v){
        double x=angle==90?v:angle==270?1-v:angle==180?1-u:u;
        double y=angle==90?1-u:angle==270?u:angle==180?1-v:v;
        V ray=lens.ray(x*width,y*height);
        if(ray==null)return null;
        double d=ray.dot(lens.forward);
        return d>.24?ray.mul(1/d):null;
    }
    boolean project(double x,double y,double z,float[] uvz){
        x-=lens.eye.x;y-=lens.eye.y;z-=lens.eye.z;
        V f=lens.forward,r=lens.right,b=lens.down;
        double d=x*f.x+y*f.y+z*f.z;
        if(!(d>.22&&d<9))return false;
        double a=(x*r.x+y*r.y+z*r.z)/d,t=(x*b.x+y*b.y+z*b.z)/d;
        double[] k=lens.k;
        double q=a*a+t*t;
        if(q>12)return false;
        double s=1+q*(k[4]+q*(k[5]+q*k[8]));
        double px=(k[0]*(a*s+2*k[6]*a*t+k[7]*(q+2*a*a))+k[2])/width;
        double py=(k[1]*(t*s+2*k[7]*a*t+k[6]*(q+2*t*t))+k[3])/height;
        uvz[0]=(float)(angle==90?1-py:angle==270?py:angle==180?1-px:px);
        uvz[1]=(float)(angle==90?px:angle==270?1-px:angle==180?1-py:py);
        uvz[2]=(float)d;
        return s>.15&&px>=0&&py>=0&&px<1&&py<1;
    }
}
