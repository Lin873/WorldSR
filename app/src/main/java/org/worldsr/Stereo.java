package org.worldsr;

import java.util.Arrays;
import org.opencv.core.*;
import org.opencv.calib3d.StereoSGBM;
import org.opencv.imgproc.Imgproc;

/** Build a common virtual camera with its x axis on the physical baseline.
 * All input intrinsics are in output stream pixels, translations in metres.
 * No Android dependencies: synthetic pairs use the same native matcher. */
final class Stereo {
    static final int N=320, D=32;
    static class Lens {
        final double[] k,dist,center,r;
        Lens(double[] k,double[] distortion,double[] center,double[] q){
            this.k=k;dist=distortion;this.center=center;
            double x=q[0],y=q[1],z=q[2],w=q[3];
            double norm=x*x+y*y+z*z+w*w;
            if(!(norm>.98 && norm<1.02 && k[0]>0 && k[1]>0))
                throw new IllegalArgumentException("标定无效");
            r=new double[]{1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w),
                    2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w),
                    2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)};
        }
        double[] rotate(double[] v){
            double[] result=new double[3];
            for(int i=0;i<3;i++)for(int j=0;j<3;j++)result[i]+=r[3*i+j]*v[j];
            return result;
        }
    }
    static double[] cross(double[] a,double[] b){
        return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};
    }
    static double norm(double[] a){return Math.sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]);}
    static double[] unit(double[] a){
        double n=norm(a);
        if(!(n>1e-6))throw new IllegalArgumentException("无有效基线");
        return new double[]{a[0]/n,a[1]/n,a[2]/n};
    }
    final double baseline,f;
    private final int width,height;
    private final Mat[] maps=new Mat[2],rect=new Mat[2];
    private final Mat forward=new Mat(),reverse=new Mat();
    private final StereoSGBM left=matcher(0),right=matcher(-D);
    private final short[] dl=new short[N*N],dr=new short[N*N];
    private final byte[] brightness=new byte[N*N];
    private final float[] uv=new float[N*N*2],rays=new float[N*N*3];
    private final boolean[][] valid=new boolean[2][N*N];
    private final float[] samples=new float[N*N];
    static StereoSGBM matcher(int min){
        return StereoSGBM.create(min,D,5,200,800,1,31,12,35,2,StereoSGBM.MODE_SGBM);
    }
    Stereo(Lens a,Lens b,int width,int height){
        this.width=width;this.height=height;
        double[] base=new double[3],axis=new double[3];
        for(int i=0;i<3;i++){
            base[i]=b.center[i]-a.center[i];
            axis[i]=a.r[6+i]+b.r[6+i];
        }
        baseline=norm(base);
        if(!(baseline>.001 && baseline<.2))throw new IllegalArgumentException("基线不可用");
        double[] ex=unit(base),ey=unit(cross(axis,ex)),ez=cross(ex,ey);
        f=N*Math.max(a.k[0],b.k[0])/Math.max(width,height);
        if(!(f>60&&f<900))throw new IllegalArgumentException("焦距不可用");
        makeMap(a,0,ex,ey,ez);makeMap(b,1,ex,ey,ez);
    }
    private void makeMap(Lens lens,int index,double[] ex,double[] ey,double[] ez){
        double[] u=lens.rotate(ex),v=lens.rotate(ey),w=lens.rotate(ez),k=lens.k,d=lens.dist;
        float[] map=index==0?uv:new float[2*N*N];
        for(int i=0;i<N*N;i++){
            double p=(i%N-(N-1)*.5)/f,q=(i/N-(N-1)*.5)/f;
            double x=p*u[0]+q*v[0]+w[0],y=p*u[1]+q*v[1]+w[1],z=p*u[2]+q*v[2]+w[2];
            if(index==0){rays[3*i]=(float)x;rays[3*i+1]=(float)y;rays[3*i+2]=(float)z;}
            x/=z;y/=z;
            double r=x*x+y*y,g=1+r*(d[0]+r*(d[1]+r*d[2]));
            double dx=x*g+2*d[3]*x*y+d[4]*(r+2*x*x);
            double dy=y*g+d[3]*(r+2*y*y)+2*d[4]*x*y;
            double px=k[0]*dx+k[4]*dy+k[2],py=k[1]*dy+k[3];
            boolean ok=z>.1 && px>=3&&px<width-3&&py>=3&&py<height-3;
            valid[index][i]=ok;
            map[2*i]=ok?(float)px:-1;map[2*i+1]=ok?(float)py:-1;
        }
        maps[index]=new Mat(N,N,CvType.CV_32FC2);
        maps[index].put(0,0,map);
        rect[index]=new Mat();
    }
    private final Mat empty=new Mat();
    static final class Result {
        final int[] heat,cloud;
        final float[] depth;
        int accepted;
        float median=Float.NaN;
        Result(boolean ranges){
            heat=ranges?null:new int[N*N];
            cloud=ranges?null:new int[N*N];
            depth=ranges?new float[N*N]:null;
            if(!ranges){Arrays.fill(heat,0xff101c30);Arrays.fill(cloud,0xff101c30);}
        }
    }
    Result compute(Mat a,Mat b,int orientation){
        return compute(a,b,orientation,false);
    }
    Result compute(Mat a,Mat b,int orientation,boolean ranges){
        Imgproc.remap(a,rect[0],maps[0],empty,Imgproc.INTER_LINEAR);
        Imgproc.remap(b,rect[1],maps[1],empty,Imgproc.INTER_LINEAR);
        left.compute(rect[0],rect[1],forward);
        right.compute(rect[1],rect[0],reverse);
        forward.get(0,0,dl);reverse.get(0,0,dr);rect[0].get(0,0,brightness);
        Result result=new Result(ranges);
        int count=0;
        double cos=Math.cos(Math.toRadians(orientation)),sin=Math.sin(Math.toRadians(orientation));
        for(int i=3*N;i<N*(N-3);i++){
            int x=i%N;
            if(x<D+3||x>=N-3||!valid[0][i]||dl[i]<16)continue;
            int j=i-((dl[i]+8)>>4);
            if(!valid[1][j]||dr[j]>=0||dr[j]<-D*16||Math.abs(dl[i]+dr[j])>14)continue;
            int texture=Math.abs((brightness[i+2]&255)-(brightness[i-2]&255))
                    +Math.abs((brightness[i+2*N]&255)-(brightness[i-2*N]&255));
            if(texture<9)continue;
            double depth=f*baseline*16/dl[i],z=rays[i*3+2]*depth;
            if(z<.22||z>7)continue;
            double sx=(uv[2*i]-width*.5)/Math.max(width,height);
            double sy=(uv[2*i+1]-height*.5)/Math.max(width,height);
            int px=(int)(N*(.5+sx*cos-sy*sin)),py=(int)(N*(.5+sy*cos+sx*sin));
            if(px<1||py<1||px>=N-1||py>=N-1)continue;
            if(ranges){
                // Wide lens maps several rectified rays to one pixel. Keep one
                // observation per location; never count heatmap dilation as evidence.
                if(dl[i]>=32){
                    int location=py*N+px;
                    if(result.depth[location]==0)result.depth[location]=(float)z;
                }
                continue;
            }
            int value=(int)(255*Math.min(1,.52/z));
            int color=0xff000000|(value<<16)|((220-Math.abs(value-125)/2)<<8)|(255-value);
            int at=py*N+px;
            result.heat[at]=result.heat[at+1]=result.heat[at+N]=color;
            result.accepted++;
            if(Math.abs(px-N/2)<24&&Math.abs(py-N/2)<24)samples[count++]=(float)z;
            // Oblique orthographic view of reconstructed camera-space XYZ.
            double horizontal=depth*(rays[3*i]*cos-rays[3*i+1]*sin);
            double vertical=depth*(rays[3*i]*sin+rays[3*i+1]*cos);
            int cx=(int)(N*.5+horizontal*64),cy=(int)(N*.92-z*43+vertical*20);
            if(cx>=0&&cx<N&&cy>=0&&cy<N)result.cloud[cy*N+cx]=color;
        }
        if(count>=35){
            Arrays.sort(samples,0,count);
            float m=samples[count/2];
            if(samples[count*3/4]-samples[count/4]<m*.35f)result.median=m;
        }
        return result;
    }
    void close(){
        for(Mat m:maps)m.release();
        for(Mat m:rect)m.release();
        forward.release();reverse.release();empty.release();left.clear();right.clear();
    }
}
