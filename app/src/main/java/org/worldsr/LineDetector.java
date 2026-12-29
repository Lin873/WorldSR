package org.worldsr;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Bounded work on the Y plane, at most once per boundary observation. */
final class LineDetector {
    private final Mat small=new Mat(),edges=new Mat(),segments=new Mat();
    Structure detect(ByteBuffer source,int stride,int width,int height){
        Mat image=new Mat(height,width,CvType.CV_8UC1,source.slice(),stride);
        double scale=Math.min(1.,400./Math.max(width,height));
        try{
            Imgproc.resize(image,small,new Size(),scale,scale,Imgproc.INTER_AREA);
            Imgproc.Canny(small,edges,45,115);
            Imgproc.HoughLinesP(edges,segments,1,Math.PI/180,32,
                    .135*Math.max(small.cols(),small.rows()),9);
            float[] xy=new float[4*Math.min(28,segments.rows())];
            int n=0;
            for(int i=0;i<Math.min(100,segments.rows())&&n<xy.length;i++){
                double[] line=segments.get(i,0);
                double dx=line[2]-line[0],dy=line[3]-line[1];
                double length=Math.hypot(dx,dy);
                if(length==0)continue;
                // Suppress parallel duplicates from the two edges of a trim.
                boolean duplicate=false;
                for(int j=0;j<n;j+=4){
                    double a=xy[j]*scale-line[0],b=xy[j+1]*scale-line[1];
                    double c=xy[j+2]*scale-line[0],d=xy[j+3]*scale-line[1];
                    if(Math.abs(a*dy-b*dx)<6*length&&Math.abs(c*dy-d*dx)<6*length){
                        duplicate=true;break;
                    }
                }
                if(!duplicate)for(double v:line)xy[n++]=(float)(v/scale);
            }
            return new Structure(Arrays.copyOf(xy,n),(float)(5/scale));
        }finally{image.release();}
    }
    void close(){small.release();edges.release();segments.release();}
}
