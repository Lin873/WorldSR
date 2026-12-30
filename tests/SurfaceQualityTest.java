package org.worldsr;

import java.util.*;
import java.io.*;

/** Rasterise a known flat patch at eight samples per cell in each axis.
 * The camera is normal to this patch. Sample offsets avoid coincident edges. */
public class SurfaceQualityTest {
    static final int W=96,H=72,R=8;
    static final float STEP=.02f;
    static DepthMap.Surface plane(int seed,double missing,int variant){
        Random random=new Random(seed);
        float[] z=new float[W*H],v=new float[z.length*5];
        boolean[] mask=new boolean[z.length];
        BitSet stable=new BitSet();
        byte[] texture=new byte[4*256*256];
        for(int i=0;i<texture.length;i+=4){
            texture[i]=20;texture[i+1]=104;texture[i+2]=(byte)186;texture[i+3]=-1;
        }
        for(int i=0;i<z.length;i++){
            int x=i%W,y=i/W,o=i*5;
            mask[i]=random.nextDouble()>=missing;
            float d=2f;
            int size=2+(x/12+y/12)%2;
            // 48 detached 2x2 / 3x3 patches, 30 cm in front of the surface.
            if(variant==1&&x%12<size+4&&x%12>=4&&y%12<size+4&&y%12>=4)d=1.7f;
            if(variant==2&&x>=W/2)d=2.35f;
            if(variant==3&&x>=42&&x<54&&y>=31&&y<41)mask[i]=false;
            if(variant==4&&x>=27&&x<30&&y>=29&&y<32){d=1.7f;stable.set(i);}
            if(!mask[i])continue;
            v[o]=(x-W/2)*STEP;v[o+1]=1.3f-(y-H/2)*STEP;v[o+2]=z[i]=d;
            v[o+3]=(x+.5f)/W;v[o+4]=(y+.5f)/H;
        }
        return new DepthMap.Surface(null,z,texture,v,mask,W,H,stable);
    }
    static int holes(DepthMap.Surface s){
        boolean[] pixels=new boolean[R*R*W*H];
        for(int k=0;k<s.triangles.length;k+=3){
            int a=s.triangles[k],b=s.triangles[k+1],c=s.triangles[k+2];
            int x=Math.min(a%W,Math.min(b%W,c%W)),y=Math.min(a/W,Math.min(b/W,c/W));
            for(int j=0;j<R;j++)for(int i=0;i<R;i++){
                double u=x+(i+.4)/R,v=y+(j+.55)/R;
                if(side(a,b,u,v)>=0&&side(b,c,u,v)>=0&&side(c,a,u,v)>=0)
                    pixels[(y*R+j)*W*R+x*R+i]=true;
            }
        }
        float[] splats=s.splats;
        for(int i=0;i<splats.length;i+=11){
            double x=W/2+splats[i]/STEP,y=H/2-(splats[i+1]-1.3f)/STEP;
            double rx=splats[i+5]/STEP,ry=-splats[i+9]/STEP;
            assert rx<=2&&ry<=2&&rx>0&&ry>0;
            for(int py=(int)((y-ry)*R);py<=(y+ry)*R;py++)for(int px=(int)((x-rx)*R);px<=(x+rx)*R;px++){
                double a=((px+.4)/R-x)/rx,b=((py+.55)/R-y)/ry;
                if(px>=0&&py>=0&&px<R*W&&py<R*H&&a*a+b*b<=1)pixels[py*W*R+px]=true;
            }
        }
        int holes=0;
        for(int y=4*R;y<(H-5)*R;y++)for(int x=4*R;x<(W-5)*R;x++)if(!pixels[y*W*R+x])holes++;
        return holes;
    }
    static double side(int a,int b,double u,double v){
        return (b%W-a%W)*(v-a/W)-(b/W-a/W)*(u-a%W);
    }
    static int fragments(DepthMap.Surface s){
        Set<Integer> groups=new HashSet<>();
        for(int i:s.triangles)if(s.depth[i]<1.9f)groups.add(i/W/12*8+(i%W)/12);
        return groups.size();
    }
    static void export(DepthMap.Surface s,String file)throws IOException{
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))){
            out.writeInt(s.vertices.length);out.writeInt(s.points.length);out.writeInt(s.triangles.length);
            out.write(s.rgba);
            for(float f:s.vertices)out.writeFloat(f);
            for(short i:s.points)out.writeShort(i);
            for(short i:s.triangles)out.writeShort(i);
            for(float f:s.splats)out.writeFloat(f);
        }
    }
    public static void main(String[] args)throws Exception{
        int sum=0;
        for(int rate:new int[]{3,6,10,15}){
            int holes=0;
            for(int seed=0;seed<5;seed++)holes+=holes(plane(347+seed,.01*rate,0));
            sum+=holes;
            System.out.printf("Drop %d%% missing %d%n",rate,holes);
        }
        DepthMap.Surface islands=plane(7,0,1);
        System.out.printf("Total missing %d / %d; stray patches %d%n",sum,20*(W-9)*(H-9)*R*R,fragments(islands));
        // Same seeds on v1.1.1: 1,188,672 uncovered probes and 48 islands.
        assert sum<=1188672*.30;
        assert fragments(islands)<=48*.20;
        if(args.length>0)export(plane(347,.10,0),args[0]);
        assert fragments(plane(7,0,4))==1;
        // Even with one-sided tangent support, splats must not bridge
        // the depth step or enter a large unsampled rectangle.
        for(int kind=2;kind<=3;kind++){
            float[] fill=plane(7,0,kind).splats;
            for(int i=0;i<fill.length;i+=11){
                double x=W/2+fill[i]/STEP,y=H/2-(fill[i+1]-1.3f)/STEP;
                double rx=fill[i+5]/STEP,ry=-fill[i+9]/STEP;
                if(kind==2)assert Math.abs(x-(W/2-.5))+.001>=rx;
                else assert x+rx<41.501||x-rx>53.499||y+ry<30.501||y-ry>40.499;
            }
        }
        assert holes(plane(0,0,0))==0;
        DepthMap.Surface tilt=plane(3,0,0);
        float[] slope=new float[W*H];
        boolean[] visible=new boolean[slope.length];Arrays.fill(visible,true);
        for(int i=0;i<slope.length;i++)slope[i]=1+Math.min(6,i%W)*.10f;
        DepthMap.Surface ramp=new DepthMap.Surface(null,slope,tilt.rgba,tilt.vertices,visible,W,H);
        // A ramp has neighbours of similar slope. A 10 cm step does not.
        boolean connected=false;
        for(int i=0;i<ramp.triangles.length;i+=3){
            int a=ramp.triangles[i],b=ramp.triangles[i+1];
            if(a%W==2&&b%W==3)connected=true;
        }
        assert connected;
        for(int i=0;i<slope.length;i++)slope[i]=i%W<W/2?1:1.1f;
        DepthMap.Surface step=new DepthMap.Surface(null,slope,tilt.rgba,tilt.vertices,visible,W,H);
        for(int i=0;i<step.triangles.length;i+=3){
            int a=step.triangles[i],b=step.triangles[i+1],c=step.triangles[i+2];
            assert slope[a]==slope[b]&&slope[b]==slope[c];
        }
        float[] noisy=slope.clone();
        noisy[8*W+4]+=.021f;
        SurfaceRepair.smooth(noisy,W,tilt.rgba,new int[W*H],new float[W*H]);
        assert noisy[8*W+4]<1.012f&&noisy[W/2+W]==1.1f;
    }
}
