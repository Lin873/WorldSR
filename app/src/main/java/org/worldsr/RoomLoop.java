package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.V;

/** Local visual loop closure. Only a revisited key with distinctive texture
 * and a distributed, repeatable 3-D registration can change the mapping
 * from tracker coordinates into room coordinates. Gravity fixes roll/pitch. */
final class RoomLoop {
    static final class Transform {
        static final Transform ID=new Transform(0,0,0);
        final float yaw,c,s,tx,tz;
        Transform(double yaw,double x,double z){
            this.yaw=(float)yaw;c=(float)Math.cos(yaw);s=(float)Math.sin(yaw);
            tx=(float)x;tz=(float)z;
        }
        double x(double x,double z){return c*x+s*z+tx;}
        double z(double x,double z){return c*z-s*x+tz;}
        V point(V p){return new V(x(p.x,p.z),p.y,z(p.x,p.z));}
        V axis(V v){return new V(c*v.x+s*v.z,v.y,c*v.z-s*v.x);}
        Pose pose(Pose a){
            if(this==ID)return a;
            return new Pose((float)x(a.x,a.z),(float)z(a.x,a.z),Tracker.wrap(a.yaw+yaw),a.pitch,a.roll,a.oriented);
        }
        double shift(V p){return Math.hypot(x(p.x,p.z)-p.x,z(p.x,p.z)-p.z);}
    }
    Transform correction=Transform.ID,delta=Transform.ID;
    private RoomMap.Key candidate;
    private Transform estimate;
    private int checked=-20,closed=-20;
    int closures,inliers;
    float shift;
    boolean pending(){return candidate!=null;}
    void clear(){
        correction=delta=Transform.ID;candidate=null;estimate=null;
        closed=checked=-20;closures=inliers=0;shift=0;
    }
    // Sample one high-contrast confirmed patch per region. Reject a match
    // when a second peak is similarly good (e.g. repeated bathroom tiles).
    private static final int BINS=8,MAX=BINS*BINS;
    private final int[] feature=new int[MAX],strength=new int[MAX];
    private final int[] offsets={-1028,-1026,-1024,-1022,-1020,-516,-512,-508,-4,-2,0,2,4,508,512,516,1020,1022,1024,1026,1028};
    private final int[] source=new int[65536],target=new int[65536];
    private final float[] uvz=new float[3];
    private final double[] ax=new double[MAX],az=new double[MAX],bx=new double[MAX],bz=new double[MAX];
    private final int[] region=new int[MAX];
    private int pairs,support;
    private static void gray(byte[] rgb,int[] g){
        for(int i=0,j=0;i<g.length;i++,j+=4)
            g[i]=((rgb[j]&255)+2*(rgb[j+1]&255)+(rgb[j+2]&255))>>2;
    }
    private static int pixel(int i,int w,int h){
        return (int)((i/w+.5)*256/h)*256+(int)((i%w+.5)*256/w);
    }
    private int search(int ref,int cx,int cy){
        int best=100000,second=100000,match=-1;
        for(int y=Math.max(4,cy-18);y<=Math.min(251,cy+18);y++){
            for(int x=Math.max(4,cx-18);x<=Math.min(251,cx+18);x++){
                int p=y*256+x;
                if(Math.abs(source[ref]-target[p])>50)continue;
                int sad=0;
                for(int off:offsets){
                    sad+=Math.abs(source[ref+off]-target[p+off]);
                    if(sad>second)break;
                }
                if(sad<best){second=best;best=sad;match=p;}
                else if(sad<second)second=sad;
            }
        }
        return best<offsets.length*20&&best*5<second*4?match:-1;
    }
    private void collect(RoomMap.Key key,DepthCamera raw,DepthCamera predicted,float[] z,float[] rays,byte[] rgba,int w,int h){
        pairs=0;
        gray(key.rgba,source);gray(rgba,target);
        Arrays.fill(strength,0);
        for(int i=key.features.nextSetBit(0);i>=0;i=key.features.nextSetBit(i+1)){
            int p=pixel(i,key.w,key.h),u=p%256,v=p/256;
            if(u<5||u>250||v<5||v>250)continue;
            int gx=Math.abs(source[p-2]-source[p+2]),gy=Math.abs(source[p-512]-source[p+512]);
            int score=Math.min(gx,gy)*2+(gx+gy)/3;
            int b=(v/32)*BINS+u/32;
            if(score>strength[b]){feature[b]=i;strength[b]=score;}
        }
        V eye=raw.lens.eye;
        for(int b=0;b<MAX;b++){
            if(strength[b]<48)continue;
            int i=feature[b],a=i*5;
            double x=key.xyz[a],y=key.xyz[a+1],f=key.xyz[a+2];
            if(!predicted.project(x,y,f,uvz))continue;
            int p=search(pixel(i,key.w,key.h),(int)(uvz[0]*256),(int)(uvz[1]*256));
            if(p<0)continue;
            int j=((2*(p/256)+1)*h/512)*w+((2*(p%256)+1)*w/512);
            float d=z[j];
            if(d<=0||Math.abs(d-uvz[2])>.38||Math.abs(eye.y+d*rays[5*j+1]-y)>.05+.012*d)continue;
            ax[pairs]=eye.x+d*rays[5*j];
            az[pairs]=eye.z+d*rays[5*j+2];
            bx[pairs]=x;bz[pairs]=f;
            region[pairs++]=1<<((b/16)*4+(b%8)/2);
        }
    }
    private static Transform fit(double angle,double x,double z,double u,double v){
        double c=Math.cos(angle),s=Math.sin(angle);
        return new Transform(angle,u-c*x-s*z,v+s*x-c*z);
    }
    private boolean agrees(Transform t,int i){
        double x=t.x(ax[i],az[i])-bx[i],z=t.z(ax[i],az[i])-bz[i];
        return x*x+z*z<.060*.060;
    }
    private Transform register(){
        support=0;
        if(pairs<13)return null;
        Transform best=null;
        Random rng=new Random(932);
        for(int n=0;n<70;n++){
            int i=rng.nextInt(pairs),j=rng.nextInt(pairs);
            double x=ax[i]-ax[j],z=az[i]-az[j],u=bx[i]-bx[j],v=bz[i]-bz[j];
            if(x*x+z*z<.30||Math.abs(Math.hypot(x,z)-Math.hypot(u,v))>.085)continue;
            Transform t=fit(Math.atan2(z*u-x*v,x*u+z*v),ax[i],az[i],bx[i],bz[i]);
            int hits=0;
            for(int a=0;a<pairs;a++)if(agrees(t,a))hits++;
            if(hits>support){support=hits;best=t;}
        }
        if(support<12||support*5<pairs*3)return null;
        double x=0,z=0,u=0,v=0;
        int sectors=0;
        for(int i=0;i<pairs;i++)if(agrees(best,i)){
            x+=ax[i];z+=az[i];u+=bx[i];v+=bz[i];sectors|=region[i];
        }
        if(Integer.bitCount(sectors)<6)return null;
        x/=support;z/=support;u/=support;v/=support;
        double dot=0,cross=0;
        for(int i=0;i<pairs;i++)if(agrees(best,i)){
            dot+=(ax[i]-x)*(bx[i]-u)+(az[i]-z)*(bz[i]-v);
            cross+=(az[i]-z)*(bx[i]-u)-(ax[i]-x)*(bz[i]-v);
        }
        return dot<support*.055?null:fit(Math.atan2(cross,dot),x,z,u,v);
    }
    Transform align(List<RoomMap.Key> keys,int now,DepthCamera raw,float[] z,float[] rays,byte[] rgba,int w,int h){
        delta=Transform.ID;
        DepthCamera predicted=raw.mapped(correction);
        V eye=predicted.lens.eye;
        RoomMap.Key best=null;
        double rank=Double.MAX_VALUE;
        for(RoomMap.Key k:keys){
            double dist=eye.distance(k.view.lens.eye),cos=predicted.lens.forward.dot(k.view.lens.forward);
            if(cos<.45||dist>1.35)k.left=true;
            if(!k.left||now-k.born<8||dist>.42||cos<.966||predicted.lens.right.dot(k.view.lens.right)<.94)continue;
            double score=dist*dist+3*(1-cos);
            if(score<rank){best=k;rank=score;}
        }
        if(best==null||now-closed<10||candidate==null&&now-checked<2){
            candidate=null;return correction;
        }
        checked=now;
        collect(best,raw,predicted,z,rays,rgba,w,h);
        Transform proposed=register();
        if(proposed==null){candidate=null;return correction;}
        // Convert raw-to-room fit to a small incremental correction of the
        // current tracking frame, evaluated about the eye, not world zero.
        double angle=Tracker.wrap(proposed.yaw-correction.yaw);
        Transform update=fit(angle,correction.tx,correction.tz,proposed.tx,proposed.tz);
        double displacement=update.shift(eye);
        if(displacement>.30||Math.abs(angle)>.12){candidate=null;return correction;}
        if(candidate!=best||Math.abs(estimate.yaw-update.yaw)>.024||
                estimate.point(eye).distance(update.point(eye))>.042){
            candidate=best;estimate=update;return correction;
        }
        best.left=false;candidate=null;closed=now;closures++;inliers=support;
        shift=(float)displacement;
        if(displacement>.015||Math.abs(angle)>.009){
            delta=update;correction=proposed;
        }
        return correction;
    }
}
