package org.worldsr;

import java.util.*;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Sparse optical flow in the lower image. A ground intersection on each
 * frame removes camera rotation before robustly estimating walking direction. */
final class FloorFlow {
    private final byte[] gray=new byte[320*320];
    private Mat before,after;
    private MatOfPoint corners;
    private MatOfPoint2f from,to;
    private MatOfByte status;
    private MatOfFloat error;
    private long last;
    private Pose previous;
    private float lastHeight;
    private boolean disabled;

    private void init(){
        System.loadLibrary("opencv_java4");
        Core.setNumThreads(2);
        before=new Mat();after=new Mat(320,320,CvType.CV_8UC1);
        corners=new MatOfPoint();
        from=new MatOfPoint2f();to=new MatOfPoint2f();
        status=new MatOfByte();error=new MatOfFloat();
    }
    void close(){
        for(Mat m:new Mat[]{before,after,corners,from,to,status,error})if(m!=null)m.release();
    }
    float[] measure(int[] pixels,List<Target> boxes,Pose p,float height,float focal,long ms){
        if(disabled||!p.oriented||!Float.isFinite(p.pitch))return null;
        try{
            if(before==null)init();
            for(int i=0;i<gray.length;i++)gray[i]=(byte)(pixels[i]>>8);
            after.create(320,320,CvType.CV_8UC1);
            after.put(0,0,gray);
            float[] result=null;
            if(previous!=null&&ms>last&&ms-last<=230&&height==lastHeight&&
                    Math.abs(Tracker.wrap(p.yaw-previous.yaw))<.16&&
                    Math.abs(p.pitch-previous.pitch)<.14&&from.rows()>=10){
                result=estimate(p,height,focal,boxes,(ms-last)*.001f);
            }
            Imgproc.goodFeaturesToTrack(after,corners,220,.012,9);
            List<Point> pts=new ArrayList<>();
            for(Point pt:corners.toArray()){
                if(pt.y<145||!clear(pt,boxes)||ground(pt,p,height,focal)==null)continue;
                pts.add(pt);
                if(pts.size()==90)break;
            }
            // Empty MatOfPoint2f.fromList does not clear a previous frame.
            if(pts.isEmpty())from.release();else from.fromList(pts);
            Mat swap=before;before=after;after=swap;
            previous=p;last=ms;lastHeight=height;
            return result;
        }catch(RuntimeException|LinkageError unavailable){
            disabled=true;close();return null;
        }
    }
    private static boolean clear(Point pt,List<Target> boxes){
        double u=pt.x/320,v=pt.y/320;
        if(u<.16||u>.84||v>.96)return false;
        for(Target t:boxes)if(u>=t.l-.01&&u<=t.r+.01&&v>=t.t-.01&&v<=t.b+.01)return false;
        return true;
    }
    private static Point ground(Point pt,Pose p,float height,float f){
        double u=(pt.x/320-.5)/f,v=(pt.y/320-.5)/f;
        double r=u*Math.cos(p.roll)+v*Math.sin(p.roll);
        double d=v*Math.cos(p.roll)-u*Math.sin(p.roll);
        double down=Math.sin(p.pitch)+d*Math.cos(p.pitch);
        double forward=Math.cos(p.pitch)-d*Math.sin(p.pitch);
        if(down<.26||forward<.06||forward*height>4*down)return null;
        float x=(float)(height*r/down),z=(float)(height*forward/down);
        return new Point(p.worldX(x,z),p.worldZ(x,z));
    }
    private float[] estimate(Pose p,float height,float f,List<Target> boxes,float dt){
        org.opencv.video.Video.calcOpticalFlowPyrLK(before,after,from,to,status,error,new Size(19,19),2);
        Point[] a=from.toArray(),b=to.toArray();
        byte[] valid=status.toArray();
        float[] err=error.toArray();
        int n=0;
        float[] xs=new float[a.length],zs=new float[a.length];
        for(int i=0;i<a.length;i++){
            if(valid[i]==0||err[i]>24||!clear(b[i],boxes))continue;
            Point q=ground(a[i],previous,height,f),r=ground(b[i],p,height,f);
            if(q==null||r==null||Math.hypot(q.x-r.x,q.y-r.y)>dt*3+.04)continue;
            xs[n]=(float)(q.x-r.x);zs[n++]=(float)(q.y-r.y);
        }
        if(n<8)return null;
        float mx=median(xs,n),mz=median(zs,n);
        int inliers=0;
        for(int i=0;i<n;i++)if(Math.hypot(xs[i]-mx,zs[i]-mz)<.04+.25*dt)inliers++;
        return inliers>=7&&inliers>=.58*n?new float[]{mx,mz}:null;
    }
    private static float median(float[] values,int n){
        float[] sorted=Arrays.copyOf(values,n);
        Arrays.sort(sorted);
        return sorted[n/2];
    }
}
