package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.V;

/** View references outlive individual surfel observations. They contain
 * no GL resources. Corrections read from a fixed observation, not the last
 * blended mesh, so revisiting the same spot does not compound scale errors. */
final class DepthReferences {
    private static final int CAPACITY=24;
    private static final class Reference {
        final DepthCamera view;
        final float[] depth;
        final int[] rgb;
        final int w,h;
        Reference(DepthCamera view,float[] depth,byte[] rgba,int w,int h){
            this.view=view;this.depth=depth.clone();this.w=w;this.h=h;
            rgb=new int[depth.length];
            for(int i=0;i<rgb.length;i++)rgb[i]=color(rgba,i,w,h);
        }
    }
    private final ArrayDeque<Reference> saved=new ArrayDeque<>();
    final boolean[] supported=new boolean[113*113];
    void clear(){saved.clear();}

    private static int color(byte[] rgba,int i,int w,int h){
        int x=(int)((i%w+.5)*256/w),y=(int)((i/w+.5)*256/h);
        int j=(y*256+x)*4;
        return (rgba[j]&255)<<16|(rgba[j+1]&255)<<8|(rgba[j+2]&255);
    }
    private static int difference(int a,int b){
        return Math.abs((a>>16)-(b>>16))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
    }

    int apply(DepthCamera view,DepthScale scale,float[] z,float[] rays,byte[] rgba,int w,int h){
        Arrays.fill(supported,false);
        Reference best=null;
        double cost=Double.POSITIVE_INFINITY;
        for(Reference r:saved){
            double distance=r.view.lens.eye.distance(view.lens.eye);
            double forward=r.view.lens.forward.dot(view.lens.forward);
            double right=r.view.lens.right.dot(view.lens.right);
            if(distance>.45||forward<.88||right<.82)continue;
            double penalty=distance*distance+2-forward-right;
            if(penalty<cost){best=r;cost=penalty;}
        }
        int matches=best==null?0:align(best,view,z,rays,rgba,w,h);
        // Allow a genuinely different scene to replace a stale reference.
        if(scale.hits>=12&&scale.residual<=.085&&(cost>.055||matches==0)){
            if(best!=null&&cost<=.055)saved.remove(best);
            if(saved.size()==CAPACITY)saved.removeFirst();
            saved.addLast(new Reference(view,z,rgba,w,h));
        }
        return matches;
    }

    private int align(Reference ref,DepthCamera view,float[] z,float[] rays,byte[] rgba,int w,int h){
        V eye=view.lens.eye,oldForward=ref.view.lens.forward;
        double offset=eye.sub(ref.view.lens.eye).dot(oldForward);
        float[] uvz=new float[3],expected=new float[z.length];
        // Sixteen image tiles vote independently. A local depth change must
        // agree with its neighbours, even when the rest of the room is static.
        int[] count=new int[16],possible=new int[16];
        double[] sum=new double[16],squared=new double[16];
        int valid=0,total=0;
        double brightness=0,power=0;
        for(int i=0;i<z.length;i++){
            if(z[i]<=0)continue;
            int a=5*i;
            double x=rays[a],y=rays[a+1],f=rays[a+2];
            if(!ref.view.project(eye.x+x*z[i],eye.y+y*z[i],eye.z+f*z[i],uvz))continue;
            int j=Math.min(ref.h-1,(int)(ref.h*uvz[1]))*ref.w+Math.min(ref.w-1,(int)(ref.w*uvz[0]));
            if(ref.depth[j]<=0)continue;
            int tile=4*((i/w)*4/h)+(i%w)*4/w;
            possible[tile]++;valid++;
            int rgb=color(rgba,i,w,h);
            if(difference(rgb,ref.rgb[j])>78)continue;
            // Solve along the *current* ray. Copying old camera depth here
            // would make the world follow a user walking toward a surface.
            double dot=x*oldForward.x+y*oldForward.y+f*oldForward.z;
            if(dot<.35)continue;
            double d=(ref.depth[j]-offset)/dot;
            if(!(d>=.27&&d<=8))continue;
            double ratio=d/z[i];
            if(ratio<.72||ratio>1.38)continue;
            expected[i]=(float)d;
            count[tile]++;sum[tile]+=ratio;squared[tile]+=ratio*ratio;
            double level=((rgb>>16)+2*(rgb>>8&255)+(rgb&255))*.25;
            brightness+=level;power+=level*level;total++;
        }
        if(total<z.length*.28||total<valid*.57)return 0;
        boolean contrast=power/total-Math.pow(brightness/total,2)>65;
        boolean[] trusted=new boolean[16];
        int covered=0;
        for(int t=0;t<16;t++){
            if(count[t]<35||count[t]<possible[t]*.5)continue;
            sum[t]/=count[t];
            if(squared[t]/count[t]-sum[t]*sum[t]>.075*.075)continue;
            if(!contrast&&Math.abs(sum[t]-1)>.09)continue;
            trusted[t]=true;covered++;
        }
        if(covered<5)return 0;
        int corrected=0;
        for(int i=0;i<z.length;i++){
            if(expected[i]==0)continue;
            int t=4*((i/w)*4/h)+(i%w)*4/w;
            if(!trusted[t]||Math.abs(expected[i]/z[i]-sum[t])>.09)continue;
            z[i]+=.90f*(expected[i]-z[i]);
            supported[i]=true;corrected++;
        }
        return corrected;
    }
}
