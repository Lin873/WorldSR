package org.worldsr;

import android.graphics.Bitmap;
import android.media.Image;
import java.nio.ByteBuffer;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Reusable native conversion buffers, one per physical stream. */
final class Video {
    final int w,h;
    final byte[] packed,row,chroma;
    final Mat i420,y,rgba=new Mat(),turned=new Mat();
    Video(int width,int height){
        w=width;h=height;chroma=new byte[(h/2-1)*(w/2)];
        packed=new byte[w*h*3/2];row=new byte[w*2];
        i420=new Mat(h*3/2,w,CvType.CV_8UC1);
        y=i420.rowRange(0,h);
    }
    void read(Image image,boolean color){
        Image.Plane[] planes=image.getPlanes();
        int offset=0;
        for(int i=0;i<(color?3:1);i++){
            ByteBuffer buffer=planes[i].getBuffer();
            int base=buffer.position(),stride=planes[i].getRowStride(),step=planes[i].getPixelStride();
            int width=i==0?w:w/2,height=i==0?h:h/2;
            // Fast path for interleaved chroma: extract every other byte
            // natively. Exclude the last row (the buffer can end mid-pair).
            int first=0;
            if(step==2&&i>0&&buffer.isDirect()&&base==0&&stride>=width*2&&height>1){
                Mat src=new Mat(height-1,width,CvType.CV_8UC2,buffer,stride);
                Mat plane=new Mat();
                try{
                    Core.extractChannel(src,plane,0);
                    plane.get(0,0,chroma);
                    System.arraycopy(chroma,0,packed,offset,chroma.length);
                    offset+=chroma.length;
                    first=height-1;
                }finally{src.release();plane.release();}
            }
            if(step==1&&stride==width){
                buffer.get(packed,offset,width*height);
                offset+=width*height;
                continue;
            }
            for(int j=first;j<height;j++){
                buffer.position(base+j*stride);
                if(step==1){buffer.get(packed,offset,width);offset+=width;}
                else{
                    buffer.get(row,0,(width-1)*step+1);
                    for(int col=0;col<width;col++)packed[offset++]=row[col*step];
                }
            }
        }
        if(color)i420.put(0,0,packed);
        else y.put(0,0,packed,0,w*h);
    }
    Bitmap bitmap(int angle){
        Imgproc.cvtColor(i420,rgba,Imgproc.COLOR_YUV2RGBA_I420);
        Mat out=rgba;
        if(angle!=0){
            Core.rotate(rgba,turned,angle==90?Core.ROTATE_90_CLOCKWISE:
                    angle==180?Core.ROTATE_180:Core.ROTATE_90_COUNTERCLOCKWISE);
            out=turned;
        }
        Bitmap bitmap=Bitmap.createBitmap(out.cols(),out.rows(),Bitmap.Config.ARGB_8888);
        Utils.matToBitmap(out,bitmap);
        return bitmap;
    }
    void close(){y.release();i420.release();rgba.release();turned.release();}
}
