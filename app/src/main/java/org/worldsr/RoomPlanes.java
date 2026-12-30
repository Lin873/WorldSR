package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.V;

/** Fit gravity-aligned planes to confirmed keyframe samples only. Preserve
 * masks, unsupported geometry and UVs; never extrapolate a room rectangle. */
final class RoomPlanes {
    private static final class Plane {
        double x,y,z,d;
        int votes;
        Plane(double x,double y,double z,float[] v,int p){
            this.x=x;this.y=y;this.z=z;d=dot(v,p);
        }
        double dot(float[] v,int p){return x*v[p]+y*v[p+1]+z*v[p+2];}
        boolean accepts(float[] v,int p,float depth){
            return Math.abs(dot(v,p)-d)<.014+.009*depth;
        }
    }
    static int fit(DepthCamera view,BitSet valid,float[] xyz,float[] depth){
        int[] list=new int[valid.cardinality()];
        int n=0;
        for(int i=valid.nextSetBit(0);i>=0;i=valid.nextSetBit(i+1))list[n++]=i;
        Random rng=new Random(491L+n);
        V eye=view.lens.eye;
        int count=0;
        while(n>=128&&count<4){
            Plane best=null;
            for(int trial=0;trial<60;trial++){
                int a=5*list[rng.nextInt(n)],b=5*list[rng.nextInt(n)];
                double dx=xyz[a]-xyz[b],dz=xyz[a+2]-xyz[b+2],len=Math.hypot(dx,dz);
                Plane p;
                if(trial%3==0)p=new Plane(0,1,0,xyz,a);
                else if(len>.34)p=new Plane(dz/len,0,-dx/len,xyz,a);
                else continue;
                if(Math.abs(p.d-p.x*eye.x-p.y*eye.y-p.z*eye.z)<.23)continue;
                double lo=1e9,hi=-1e9,low=1e9,high=-1e9;
                for(int j=0;j<n;j+=3){
                    int i=list[j],o=i*5;
                    if(!p.accepts(xyz,o,depth[i]))continue;
                    double u=p.y!=0?xyz[o]:xyz[o]*p.z-xyz[o+2]*p.x;
                    double v=p.y!=0?xyz[o+2]:xyz[o+1];
                    lo=Math.min(lo,u);hi=Math.max(hi,u);
                    low=Math.min(low,v);high=Math.max(high,v);
                    p.votes++;
                }
                if(hi-lo>.45&&high-low>.28&&(best==null||p.votes>best.votes))best=p;
            }
            if(best==null||best.votes<Math.max(42,n/28))break;
            double sum=0;int hits=0;
            for(int j=0;j<n;j++){
                int i=list[j];
                if(best.accepts(xyz,5*i,depth[i])){sum+=best.dot(xyz,5*i);hits++;}
            }
            best.d=sum/hits;
            // Intersect the original camera ray with the plane. Oblique
            // rays and depth discontinuities keep their measured values.
            double distance=best.d-best.x*eye.x-best.y*eye.y-best.z*eye.z;
            int kept=0,flat=0;
            for(int j=0;j<n;j++){
                int i=list[j],p=5*i;
                if(!best.accepts(xyz,p,depth[i])){list[kept++]=i;continue;}
                double divisor=best.dot(xyz,p)-best.d+distance;
                if(Math.abs(divisor)<.32*depth[i])continue;
                double factor=distance/divisor;
                if(Math.abs(factor-1)>.035)continue;
                xyz[p]=(float)(eye.x+(xyz[p]-eye.x)*factor);
                xyz[p+1]=(float)(eye.y+(xyz[p+1]-eye.y)*factor);
                xyz[p+2]=(float)(eye.z+(xyz[p+2]-eye.z)*factor);
                depth[i]*=factor;
                flat++;
            }
            if(flat<80)break;
            n=kept;count++;
        }
        return count;
    }
}
