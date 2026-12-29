package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.V;

/** A gravity-aligned, locally supported prior. Never synthesize pixels in a
 * hole or extend a visible wall segment over a different depth layer. */
final class DepthPlanes {
    private static final class Plane {
        final double nx,nz,offset;
        final Boundaries.Wall wall;
        double left,right,bottom,top;
        int score;
        Plane(double nx,double nz,double offset,Boundaries.Wall wall){
            this.nx=nx;this.nz=nz;this.offset=offset;this.wall=wall;
        }
        double along(V p){return p.x*nz-p.z*nx;}
        boolean contains(V p){
            return Math.abs(nx*p.x+nz*p.z-offset)<.069&&
                    (wall==null||Math.abs((p.x-wall.x)*nz-(p.z-wall.z)*nx)<wall.length*.5+.07);
        }
        void evaluate(V[] points,int n,V eye){
            if(Math.abs(nx*eye.x+nz*eye.z-offset)<.40)return;
            left=bottom=Double.POSITIVE_INFINITY;right=top=Double.NEGATIVE_INFINITY;
            int hits=0;
            for(int i=0;i<n;i++){
                V p=points[i];
                if(!contains(p))continue;
                double a=along(p);
                left=Math.min(left,a);right=Math.max(right,a);
                bottom=Math.min(bottom,p.y);top=Math.max(top,p.y);hits++;
            }
            if(hits<(wall==null?12:7)||right-left<.58||top-bottom<.62)return;
            int high=0,low=0;
            for(int i=0;i<n;i++){
                V p=points[i];
                if(!contains(p))continue;
                int bin=1<<Math.min(3,(int)(4*(along(p)-left)/(right-left)));
                if(p.y>(bottom+top)*.5)high|=bin;else low|=bin;
            }
            if(Integer.bitCount(low&high)>=2&&Integer.bitCount(low|high)>=3)
                score=hits+(wall==null?0:5);
        }
    }

    static int correct(DepthCamera view,float[] z,float[] rays,int w,int h){
        V[] points=new V[view.landmarks.length];
        int[] slots=new int[points.length];
        int count=0;
        float[] uvz=new float[3];
        for(V p:view.landmarks){
            if(!view.project(p.x,p.y,p.z,uvz)||p.y<.07||p.y>4)continue;
            int i=Math.min(w-1,(int)(w*uvz[0]))+w*Math.min(h-1,(int)(h*uvz[1]));
            if(z[i]<=0||Math.abs(z[i]/uvz[2]-1)>.22)continue;
            points[count]=p;slots[count++]=i;
        }
        if(count<7)return 0;
        V eye=view.lens.eye;
        Random rng=new Random(317);
        int adjusted=0;
        boolean[] done=new boolean[z.length];
        for(int pass=0;pass<2&&count>=7;pass++){
            Plane best=null;
            for(int trial=-view.walls.size();trial<96;trial++){
                Plane candidate;
                if(trial<0){
                    Boundaries.Wall wall=view.walls.get(-trial-1);
                    double x=Math.sin(wall.angle),y=Math.cos(wall.angle);
                    candidate=new Plane(x,y,wall.x*x+wall.z*y,wall);
                }else{
                    V a=points[rng.nextInt(count)],b=points[rng.nextInt(count)];
                    double dx=b.x-a.x,dz=b.z-a.z,length=Math.hypot(dx,dz);
                    if(length<.45)continue;
                    candidate=new Plane(-dz/length,dx/length,(a.z*dx-a.x*dz)/length,null);
                }
                candidate.evaluate(points,count,eye);
                if(candidate.score>0&&(best==null||candidate.score>best.score))best=candidate;
            }
            if(best==null)break;
            // Require local support as well as global extent. The space
            // between two disconnected cabinets is not evidence of a wall.
            int[] neighbours=new int[z.length];
            int remaining=0;
            for(int i=0;i<count;i++){
                if(!best.contains(points[i])){
                    points[remaining]=points[i];slots[remaining++]=slots[i];continue;
                }
                int x=slots[i]%w,y=slots[i]/w;
                int rx=w/7,ry=h/7;
                for(int v=Math.max(0,y-ry);v<=Math.min(h-1,y+ry);v++)
                    for(int u=Math.max(0,x-rx);u<=Math.min(w-1,x+rx);u++)neighbours[v*w+u]++;
            }
            // Contradictory landmarks (including ones the global depth fit
            // rejected) veto nearby plane assignment, e.g. a chair in front
            // of drapes, or a window looking through to a more distant room.
            float[] confidence=new float[z.length];
            for(int i=0;i<confidence.length;i++)confidence[i]=Math.min(1,neighbours[i]/3f);
            for(V p:view.landmarks){
                if(Math.abs(best.nx*p.x+best.nz*p.z-best.offset)<.115||
                        !view.project(p.x,p.y,p.z,uvz))continue;
                int x=(int)(uvz[0]*w),y=(int)(uvz[1]*h);
                int rx=w/6,ry=h/6;
                for(int v=Math.max(0,y-ry);v<=Math.min(h-1,y+ry);v++){
                    float dy=(v-y)/(float)ry;
                    for(int u=Math.max(0,x-rx);u<=Math.min(w-1,x+rx);u++){
                        float dx=(u-x)/(float)rx;
                        int i=v*w+u;
                        confidence[i]=Math.min(confidence[i],Math.max(0,(dx*dx+dy*dy-.38f)*1.62f));
                    }
                }
            }
            count=remaining;
            double distance=best.offset-best.nx*eye.x-best.nz*eye.z;
            for(int i=0;i<z.length;i++){
                if(done[i]||z[i]==0||neighbours[i]<2||confidence[i]<=0)continue;
                double x=rays[i*5],y=rays[i*5+1],f=rays[i*5+2];
                double dot=best.nx*x+best.nz*f;
                if(Math.abs(dot)<.35)continue;
                double d=distance/dot;
                if(!(d>.35&&d<8))continue;
                double along=(eye.x+x*d)*best.nz-(eye.z+f*d)*best.nx;
                double up=eye.y+y*d;
                if(along<best.left-.05||along>best.right+.05||up<best.bottom-.07||up>best.top+.07)continue;
                double residual=Math.abs(z[i]-d);
                double gate=Math.min(.49,.055+.145*d);
                if(residual>=gate||residual<.004)continue;
                // Preserve measured folds and fade out at depth discontinuities.
                double blend=.84*confidence[i]*Math.min(1,(gate-residual)/(.36*gate));
                z[i]+=(d-z[i])*blend;
                adjusted++;done[i]=true;
            }
        }
        return adjusted;
    }
}
