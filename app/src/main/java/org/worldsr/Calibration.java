package org.worldsr;

import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import static android.hardware.camera2.CameraCharacteristics.*;
import android.util.Size;

final class Calibration {
    static double[] read(float[] src,int n){
        if(src==null||src.length<n)throw new IllegalArgumentException("标定字段缺失");
        double[] dst=new double[n];
        for(int i=0;i<n;i++){
            if(!Float.isFinite(src[i]))throw new IllegalArgumentException("标定字段无效");
            dst[i]=src[i];
        }
        return dst;
    }
    private static Stereo.Lens lens(CameraCharacteristics c,Size size,boolean raw){
        Rect area=c.get(SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        if(area==null)throw new IllegalArgumentException("无传感器区域");
        double[] k=read(c.get(LENS_INTRINSIC_CALIBRATION),5);
        // Assume a centred stream crop at 1x. HAL scaling can vary by device.
        double scale=Math.max(size.getWidth()/(double)area.width(),size.getHeight()/(double)area.height());
        k[0]*=scale;k[1]*=scale;k[4]*=scale;
        k[2]=(k[2]-area.width()*.5)*scale+size.getWidth()*.5;
        k[3]=(k[3]-area.height()*.5)*scale+size.getHeight()*.5;
        float[] d=c.get(LENS_DISTORTION);
        return new Stereo.Lens(k,raw&&d!=null?read(d,5):new double[5],
                read(c.get(LENS_POSE_TRANSLATION),3),read(c.get(LENS_POSE_ROTATION),4));
    }
    static Stereo create(CameraCharacteristics[] c,Size size,boolean raw){
        Integer ref=c[0].get(LENS_POSE_REFERENCE);
        if(ref==null||ref==LENS_POSE_REFERENCE_UNDEFINED||!ref.equals(c[1].get(LENS_POSE_REFERENCE)))
            throw new IllegalArgumentException("无共同标定参考系");
        return new Stereo(lens(c[0],size,raw),lens(c[1],size,raw),size.getWidth(),size.getHeight());
    }
}
