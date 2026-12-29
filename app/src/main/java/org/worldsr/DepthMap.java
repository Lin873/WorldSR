package org.worldsr;

import java.util.*;
import java.nio.FloatBuffer;
import org.worldsr.WireMap.V;

/** One writer, immutable snapshots. Each grid retains its own texture and
 * projection. Reprojection never relies on a detector assigning a class. */
final class DepthMap {
    static final int N=256,LIMIT=7;
    static final class Surface {
        final DepthCamera camera;
        final int cols,rows;
        final float[] vertices,depth;
        final byte[] rgba;
        final short[] points,triangles;
        Surface(DepthCamera view,float[] z,byte[] color,float[] xyzuv,boolean[] mask){
            this(view,z,color,xyzuv,mask,columns(view.spanU),columns(view.spanV));
        }
        Surface(DepthCamera view,float[] z,byte[] color,float[] xyzuv,boolean[] mask,int w,int h){
            camera=view;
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
            points=Arrays.copyOf(pts,count);triangles=Arrays.copyOf(faces,end);
        }
        private int face(short[] out,int i,boolean[] keep,int a,int b,int c){
            if(!keep[a]||!keep[b]||!keep[c])return i;
            float lo=Math.min(depth[a],Math.min(depth[b],depth[c]));
            float hi=Math.max(depth[a],Math.max(depth[b],depth[c]));
            // Cut occlusion boundaries instead of stretching the foreground into the wall.
            if(hi-lo>.024f+.045f*lo)return i;
            out[i++]=(short)a;out[i++]=(short)b;out[i++]=(short)c;
            return i;
        }
    }
    static final class State {
        static final State EMPTY=new State(Collections.emptyList(),null,0);
        final List<Surface> layers;
        final DepthScale scale;
        final int anchors,points,faces;
        State(List<Surface> surfaces,DepthScale fit,int anchors){
            layers=surfaces;scale=fit;this.anchors=anchors;
            int p=0,t=0;
            for(Surface s:layers){p+=s.points.length;t+=s.triangles.length/3;}
            points=p;faces=t;
        }
        int renderStyle(int selected){
            // A relative prediction may be rescaled on every frame. Do not
            // paint it as a measured textured surface while waiting for VIO.
            return selected==2&&scale!=null&&scale.hits==0?1:selected;
        }
        String status(){
            if(scale==null)return layers.isEmpty()?"等待深度":"标定不足 · 保留地图";
            return scale.hits==0?"相对点云 · 等待距离校准":"融合 "+layers.size()+" 帧";
        }
    }
    private final DepthReferences references=new DepthReferences();
    int planePoints,alignedPoints;
    private List<Surface> history=Collections.emptyList();
    private static int columns(float span){return Math.round(112*span)+1;}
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
        if(!history.isEmpty()){
            DepthCamera old=history.get(0).camera;
            if(old.generation!=view.generation||old.cm!=view.cm){
                history=Collections.emptyList();references.clear();
            }
        }
        DepthScale scale=calibrate(view,prediction,boxes);
        if(scale==null&&history.isEmpty())scale=DepthScale.relative(prediction);
        if(scale==null)return new State(history,null,view.landmarks.length);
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
        if(count<z.length/12)return new State(history,null,view.landmarks.length);

        if(metric){
            refine(view,prediction,boxes,scale,z,w,h);
            planePoints=DepthPlanes.correct(view,z,vertices,w,h);
            alignedPoints=references.apply(view,scale,z,vertices,color,w,h);
        }
        List<Surface> next=new ArrayList<>();
        float[] sum=new float[z.length],uvz=new float[3];
        int[] hits=new int[z.length];
        for(Surface old:history){
            boolean sameView=old.camera.lens.eye.distance(view.lens.eye)<.045&&
                    old.camera.lens.forward.dot(view.lens.forward)>.999&&
                    old.camera.lens.right.dot(view.lens.right)>.999;
            boolean[] keep=new boolean[old.depth.length];
            int remaining=0;
            for(short point:old.points){
                int a=point*5;
                if(view.project(old.vertices[a],old.vertices[a+1],old.vertices[a+2],uvz)){
                    int j=Math.min(h-1,(int)(uvz[1]*h))*w+Math.min(w-1,(int)(uvz[0]*w));
                    if(valid[j]){
                        float delta=uvz[2]-z[j],tolerance=.055f+.06f*z[j];
                        if(Math.abs(delta)<tolerance){sum[j]+=uvz[2];hits[j]++;}
                        // Remove superseded samples and those now in free space.
                        // A point occluded by a closer surface remains in memory.
                        if(delta<=tolerance)continue;
                    }
                }
                keep[point]=true;remaining++;
            }
            if(!sameView&&remaining>=old.depth.length/12&&next.size()<LIMIT-1){
                next.add(remaining==old.points.length?old:
                        new Surface(old.camera,old.depth,old.rgba,old.vertices,keep));
            }
        }
        V eye=view.lens.eye;
        for(int i=0;i<z.length;i++)if(valid[i]){
            if(hits[i]>0)z[i]+=(sum[i]/hits[i]-z[i])*.55f;
            int o=i*5;
            vertices[o]=(float)(eye.x+vertices[o]*z[i]);
            vertices[o+1]=(float)(eye.y+vertices[o+1]*z[i]);
            vertices[o+2]=(float)(eye.z+vertices[o+2]*z[i]);
            if(metric&&Math.abs(vertices[o+1])<.07)vertices[o+1]=.008f;
        }
        next.add(0,new Surface(view,z,color,vertices,valid));
        if(metric)history=next;
        return new State(next,scale,view.landmarks.length);
    }
}
