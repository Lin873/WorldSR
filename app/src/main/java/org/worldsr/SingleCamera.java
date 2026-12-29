package org.worldsr;

import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.util.Size;
import android.util.SizeF;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;

final class SingleCamera {
    final String logical,physical;
    final Size size;
    final int angle;
    final float focal;
    private SingleCamera(String key,String id,Size output,CameraCharacteristics info,float f){
        logical=key;physical=id;size=output;
        angle=info.get(SENSOR_ORIENTATION);
        focal=Float.isFinite(f)?f:.72f;
    }
    private static List<Size> sizes(CameraCharacteristics c){
        Size[] sizes=c.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888);
        return sizes==null?Collections.emptyList():Arrays.asList(sizes);
    }
    private static Size nearest(Collection<Size> sizes){
        return Collections.min(sizes,Comparator.comparingInt(
                s->Math.abs(s.getWidth()-640)+Math.abs(s.getHeight()-480)));
    }
    private static float mm(CameraCharacteristics c){
        float[] f=c.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        return f!=null&&f.length>0?f[0]:Float.NaN;
    }
    private static float focal(CameraCharacteristics c,Size size){
        SizeF sensor=c.get(SENSOR_INFO_PHYSICAL_SIZE);
        if(sensor==null)return Float.NaN;
        return LensChoice.normalized(mm(c),sensor.getWidth(),sensor.getHeight(),size.getWidth(),size.getHeight());
    }
    static SingleCamera select(CameraManager manager,boolean wide) throws CameraAccessException {
        SingleCamera normal=null,best=null;
        for(String key:manager.getCameraIdList()){
            CameraCharacteristics logical=manager.getCameraCharacteristics(key);
            if(!Integer.valueOf(LENS_FACING_BACK).equals(logical.get(LENS_FACING)))continue;
            List<Size> yuv=sizes(logical);
            if(yuv.isEmpty())continue;
            if(normal==null){
                Size s=nearest(yuv);
                normal=new SingleCamera(key,null,s,logical,focal(logical,s));
                if(!wide)return normal;
            }
            for(String id:logical.getPhysicalCameraIds()){
                try{
                    CameraCharacteristics lens=manager.getCameraCharacteristics(id);
                    List<Size> common=new ArrayList<>(sizes(lens));
                    common.retainAll(yuv);
                    if(common.isEmpty())continue;
                    Size s=nearest(common);
                    float f=focal(lens,s);
                    if(LensChoice.knownWide(key,id,mm(lens)))
                        return new SingleCamera(key,id,s,lens,Float.isFinite(f)?f:.4f);
                    if(LensChoice.wider(f,best==null?Float.POSITIVE_INFINITY:best.focal))
                        best=new SingleCamera(key,id,s,lens,f);
                }catch(CameraAccessException|RuntimeException unavailable){
                    // Some vendors list physical IDs but restrict their metadata.
                }
            }
        }
        return best!=null?best:normal;
    }
}
