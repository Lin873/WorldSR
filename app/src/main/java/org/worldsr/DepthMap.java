package org.worldsr;

import java.util.*;
import java.nio.FloatBuffer;
import org.worldsr.WireMap.V;

/** Scale and deproject one exposure. Separate live detail and room coverage.
 * Immutable UV patches are read by GL and manual snapshot export. */
final class DepthMap {
    static final int N=256,LIMIT=SurfelMap.CHARTS+RoomMap.KEYS;
    static final class Surface {
        final DepthCamera camera;
        final int cols,rows;
        final float[] vertices,depth;
        final byte[] rgba;
        final short[] points,triangles;
        final float[] splats;
        final int removed;
        final BitSet confirmed;
        Surface(DepthCamera view,float[] z,byte[] color,float[] xyzuv,boolean[] mask){
            this(view,z,color,xyzuv,mask,columns(view.spanU),columns(view.spanV));
        }
        Surface(DepthCamera view,float[] z,byte[] color,float[] xyzuv,boolean[] mask,int w,int h){
            this(view,z,color,xyzuv,mask,w,h,new BitSet());
        }
        Surface(DepthCamera view,float[] z,byte[] color,float[] xyzuv,boolean[] mask,int w,int h,BitSet stable){
            camera=view;confirmed=stable;
            cols=w;rows=h;
            vertices=xyzuv;depth=z;rgba=color;
            short[] pts=new short[z.length],faces=new short[z.length*6];
            int count=0,end=0;
            for(int i=0;i<z.length;i++){
                if(mask[i])pts[count++]=(short)i;
                if(i<cols||i%cols==0)continue;
                int a=i-cols-1,b=a+1,c=i-1;
                // Prefer a complete triangle if only one corner is missing.
                if(mask[a]&&mask[i]&&(!mask[b]||!mask[c]||
                        Math.abs(z[a]-z[i])<Math.abs(z[b]-z[c]))){
                    end=face(faces,end,mask,a,b,i);
                    end=face(faces,end,mask,i,c,a);
                }else{
                    end=face(faces,end,mask,a,b,c);
                    end=face(faces,end,mask,b,i,c);
                }
            }
            SurfaceRepair result=new SurfaceRepair(w,z,xyzuv,mask,stable,faces,end);
            points=Arrays.copyOf(pts,count);triangles=Arrays.copyOf(faces,result.count);
            splats=result.splats;removed=result.removed;
        }
        private int face(short[] out,int i,boolean[] keep,int a,int b,int c){
            if(!keep[a]||!keep[b]||!keep[c])return i;
            float lo=Math.min(depth[a],Math.min(depth[b],depth[c]));
            float hi=Math.max(depth[a],Math.max(depth[b],depth[c]));
            // Cut occlusion boundaries instead of stretching the foreground into the wall.
            float gate=.024f+.045f*lo;
            if(hi-lo>gate&&(hi-lo>gate*1.8f||!ramp(keep,a,b,c,gate)))return i;
            out[i++]=(short)a;out[i++]=(short)b;out[i++]=(short)c;
            return i;
        }
        // A tilted plane can span more than the silhouette threshold on
        // the diagonal. Require matching slopes outside both ends of its
        // steep sides. An isolated step, even one with equal RGB, still cuts.
        private boolean ramp(boolean[] keep,int a,int b,int c,float gate){
            return slope(keep,a,b,gate)&&slope(keep,b,c,gate)&&slope(keep,c,a,gate);
        }
        private boolean slope(boolean[] keep,int a,int b,float gate){
            int step=b-a;
            if(Math.abs(step)!=1&&Math.abs(step)!=cols)return true;
            float d=depth[b]-depth[a];
            if(Math.abs(d)<.52f*gate)return true;
            int left=a-step,right=b+step;
            if(left<0||right<0||left>=depth.length||right>=depth.length||
                    Math.abs(step)==1&&left/cols!=right/cols||!keep[left]||!keep[right])return false;
            return Math.abs(depth[a]-depth[left]-d)<.40f*gate&&Math.abs(depth[right]-depth[b]-d)<.40f*gate;
        }
    }
    static final class State {
        static final State EMPTY=new State(Collections.emptyList(),null,0);
        final List<Surface> patches;
        final DepthScale scale;
        final int anchors,points,faces,localCount,localPoints;
        final RoomLoop.Transform correction;
        State(List<Surface> surfaces,DepthScale fit,int anchors){
            this(surfaces,fit,anchors,surfaces.size(),RoomLoop.Transform.ID);
        }
        State(List<Surface> surfaces,DepthScale fit,int anchors,int local,RoomLoop.Transform correction){
            patches=surfaces;scale=fit;this.anchors=anchors;this.correction=correction;localCount=local;
            int p=0,t=0,detail=0;
            for(int i=0;i<patches.size();i++){
                Surface s=patches.get(i);
                p+=s.points.length;t+=s.triangles.length/3;
                if(i<local)detail+=s.points.length;
            }
            points=p;faces=t;localPoints=detail;
        }
        int renderStyle(int selected){
            // A relative prediction may be rescaled on every frame. Do not
            // paint it as a measured textured surface while waiting for VIO.
            return selected==2&&scale!=null&&scale.hits==0?1:selected;
        }
        String status(){
            if(scale==null)return patches.isEmpty()?"等待深度":"标定不足 · 保留地图";
            return scale.hits==0?"相对点云 · 等待距离校准":"房间地图 · "+points+" 点";
        }
    }
    private final int[] colors=new int[113*113];
    private final float[] filtered=new float[113*113];
    private final DepthReferences references=new DepthReferences();
    int planePoints,alignedPoints;
    final SurfelMap surfels=new SurfelMap();
    private List<Surface> display=Collections.emptyList();
    private DepthCamera previous;
    final RoomMap room=new RoomMap();
    private int localCount;
    private State held(int n){
        return new State(display,null,n,localCount,room.loop.correction);
    }
    // Inputs here have already passed the metric and moving-object gates.
    State integrate(DepthCamera view,float[] z,float[] rays,byte[] color,int w,int h,DepthScale scale){
        RoomLoop.Transform t=room.align(view,z,rays,color,w,h);
        if(room.loop.delta!=RoomLoop.Transform.ID)surfels.rebase(room.loop.delta);
        DepthCamera mapped=view.mapped(t);
        if(t!=RoomLoop.Transform.ID)for(int i=0;i<rays.length;i+=5){
            float x=rays[i],b=rays[i+2];
            rays[i]=t.c*x+t.s*b;rays[i+2]=t.c*b-t.s*x;
        }
        List<Surface> local=surfels.integrate(mapped,z,rays,color,w,h,references.supported,room);
        localCount=local.size();
        display=room.merge(local,mapped);
        return new State(display,scale,view.landmarks.length,localCount,t);
    }
    static int columns(float span){return Math.round(112*span)+1;}
    private static int index(float u,float v){
        return Math.min(N-1,(int)(v*N))*N+Math.min(N-1,(int)(u*N));
    }
    static byte[] prepare(int[] pixels,DepthCamera view,FloatBuffer input){
        byte[] color=new byte[N*N*4];
        input.clear();
        for(int y=0,i=0;y<N;y++){
            int row=(int)(view.squareV((y+.5f)/N)*320)*320;
            for(int x=0;x<N;x++){
                int rgb=pixels[row+(int)(view.squareU((x+.5f)/N)*320)];
                for(int shift=16;shift>=0;shift-=8){
                    int channel=(rgb>>shift)&255;
                    color[i++]=(byte)channel;
                    input.put((channel-115f)/58f);
                }
                color[i++]=-1;
            }
        }
        input.flip();
        return color;
    }
    private static boolean moving(DepthCamera view,List<Target> boxes,float u,float v){
        float x=view.squareU(u),y=view.squareV(v);
        for(Target t:boxes)if((t.id<=8||t.id>=15&&t.id<=24)&&
                x>t.l-.009&&x<t.r+.009&&y>t.t-.009&&y<t.b+.009)return true;
        return false;
    }
    private static DepthScale calibrate(DepthCamera view,float[] prediction,List<Target> boxes){
        int size=view.landmarks.length,n=0;
        float[] uvz=new float[3],p=new float[size],z=new float[size];
        int[] sectors=new int[size];
        for(V point:view.landmarks){
            if(!view.project(point.x,point.y,point.z,uvz))continue;
            float u=uvz[0],v=uvz[1];
            if(u<.03||v<.03||u>.97||v>.97||moving(view,boxes,u,v))continue;
            float value=prediction[index(u,v)];
            if(!Float.isFinite(value))continue;
            p[n]=value;z[n]=uvz[2];sectors[n++]=1<<((int)(u*4)+4*(int)(v*4));
        }
        return DepthScale.fit(p,z,sectors,n);
    }
    // Interpolate modest scale corrections near consistent landmarks only.
    // Bind to both distance and pixel neighbourhood to avoid bleeding through
    // occlusion boundaries. Cap the influence of any isolated anchor.
    private static void refine(DepthCamera view,float[] prediction,List<Target> boxes,
                               DepthScale fit,float[] z,int w,int h){
        float[] sum=new float[z.length],weights=new float[z.length],uvz=new float[3];
        int rx=(int)(w*.20f),ry=(int)(h*.20f);
        for(V point:view.landmarks){
            if(!view.project(point.x,point.y,point.z,uvz))continue;
            float u=uvz[0],v=uvz[1];
            if(moving(view,boxes,u,v))continue;
            float d=fit.metres(prediction[index(u,v)]);
            if(d==0)continue;
            float residual=uvz[2]/d-1;
            if(Math.abs(residual)>.23)continue;
            int x=(int)(u*w),y=(int)(v*h);
            for(int j=Math.max(0,y-ry);j<=Math.min(h-1,y+ry);j++){
                float dy=(j-y)/(float)ry;
                for(int k=Math.max(0,x-rx);k<=Math.min(w-1,x+rx);k++){
                    int i=j*w+k;
                    float dx=(k-x)/(float)rx,dz=(z[i]/d-1)*3;
                    float kernel=1-dx*dx-dy*dy-dz*dz;
                    if(kernel<=0)continue;
                    float weight=kernel*kernel;
                    sum[i]+=weight*residual;
                    weights[i]+=weight;
                }
            }
        }
        for(int i=0;i<z.length;i++)z[i]*=1+sum[i]/(1+weights[i]);
    }
    // Intrinsics stay fixed during a session. Invert lens distortion once,
    // cache camera-local slopes and rotate them for each new exposure.
    private double[] intrinsics;
    private int width,height,angle;
    private float[] slopes;
    private void rays(DepthCamera view,int w,int h){
        if(width==view.width&&height==view.height&&angle==view.angle&&
                Arrays.equals(intrinsics,view.lens.k))return;
        width=view.width;height=view.height;angle=view.angle;
        intrinsics=view.lens.k.clone();
        slopes=new float[w*h*2];
        for(int i=0;i<w*h;i++){
            V ray=view.ray((i%w+.5)/w,(i/w+.5)/h);
            slopes[i*2]=ray==null?Float.NaN:(float)ray.dot(view.lens.right);
            slopes[i*2+1]=ray==null?Float.NaN:(float)ray.dot(view.lens.down);
        }
    }
    State update(DepthCamera view,float[] prediction,byte[] color,List<Target> boxes){
        planePoints=alignedPoints=0;
        if(previous!=null&&(previous.generation!=view.generation||previous.cm!=view.cm||
                previous.width!=view.width||previous.height!=view.height||previous.angle!=view.angle||
                !Arrays.equals(previous.lens.k,view.lens.k))){
            display=Collections.emptyList();references.clear();surfels.clear();room.clear();localCount=0;
        }
        previous=view;
        DepthScale scale=calibrate(view,prediction,boxes);
        if(scale==null&&display.isEmpty())scale=DepthScale.relative(prediction);
        if(scale==null)return held(view.landmarks.length);
        int w=columns(view.spanU),h=columns(view.spanV);
        float[] z=new float[w*h],vertices=new float[z.length*5];
        boolean[] valid=new boolean[z.length];
        boolean metric=scale.hits>0;
        int count=0;
        rays(view,w,h);
        V f=view.lens.forward,r=view.lens.right,b=view.lens.down;
        for(int i=0;i<z.length;i++){
            float u=(i%w+.5f)/w,v=(i/w+.5f)/h;
            if(moving(view,boxes,u,v))continue;
            float d=scale.metres(prediction[index(u,v)]);
            if(d==0)continue;
            float sx=slopes[i*2],sy=slopes[i*2+1];
            if(!Float.isFinite(sx))continue;
            double dy=f.y+sx*r.y+sy*b.y;
            double y=view.lens.eye.y+d*dy;
            if(metric&&(y<-.38||y>4.5))continue;
            z[i]=d;valid[i]=true;count++;
            int o=i*5;
            vertices[o]=(float)(f.x+sx*r.x+sy*b.x);
            vertices[o+1]=(float)dy;
            vertices[o+2]=(float)(f.z+sx*r.z+sy*b.z);
            vertices[o+3]=u;vertices[o+4]=v;
        }
        if(count<z.length/12)return held(view.landmarks.length);

        if(metric){
            refine(view,prediction,boxes,scale,z,w,h);
            SurfaceRepair.smooth(z,w,color,colors,filtered);
            planePoints=DepthPlanes.correct(view,z,vertices,w,h);
            alignedPoints=references.apply(view,scale,z,vertices,color,w,h);
            return integrate(view,z,vertices,color,w,h,scale);
        }
        // A scale-free preview never enters world memory.
        V eye=view.lens.eye;
        for(int i=0;i<z.length;i++)if(valid[i]){
            int o=i*5;
            vertices[o]=(float)(eye.x+vertices[o]*z[i]);
            vertices[o+1]=(float)(eye.y+vertices[o+1]*z[i]);
            vertices[o+2]=(float)(eye.z+vertices[o+2]*z[i]);
        }
        return new State(Collections.singletonList(new Surface(view,z,color,vertices,valid)),scale,view.landmarks.length);
    }
}
