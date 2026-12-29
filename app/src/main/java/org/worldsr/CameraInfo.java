package org.worldsr;

import android.hardware.camera2.*;
import static android.hardware.camera2.CameraCharacteristics.*;
import android.graphics.ImageFormat;
import java.util.*;

final class CameraInfo {
    static String describe(CameraManager manager){
        StringBuilder text=new StringBuilder();
        try{
            for(String key:manager.getCameraIdList()){
                CameraCharacteristics c=manager.getCameraCharacteristics(key);
                if(!Integer.valueOf(LENS_FACING_BACK).equals(c.get(LENS_FACING)))continue;
                Set<String> ids=c.getPhysicalCameraIds();
                text.append("后摄 ").append(key).append("  ·  物理 ID ").append(ids).append("\n");
                if(ids.isEmpty())continue;
                Integer sync=c.get(LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE);
                text.append("同步类型  ").append(sync==null?"未知":sync==LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE_CALIBRATED?"已校准":"近似").append("\n");
                for(String id:ids){
                    text.append("镜头 ").append(id);
                    try{
                        CameraCharacteristics m=manager.getCameraCharacteristics(id);
                        text.append("  ").append(Arrays.toString(m.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS))).append(" mm\n");
                        text.append("内参 ").append(m.get(LENS_INTRINSIC_CALIBRATION)!=null?"有":"无");
                        text.append("  外参 ").append(m.get(LENS_POSE_ROTATION)!=null && m.get(LENS_POSE_TRANSLATION)!=null?"有":"无");
                        text.append("  YUV ").append(m.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888)!=null?"有":"无");
                        text.append("\n内参 ").append(Arrays.toString(m.get(LENS_INTRINSIC_CALIBRATION)));
                        text.append("\n旋转 ").append(Arrays.toString(m.get(LENS_POSE_ROTATION)));
                        text.append("\n平移 m ").append(Arrays.toString(m.get(LENS_POSE_TRANSLATION)));
                        text.append("\n畸变 ").append(Arrays.toString(m.get(LENS_DISTORTION)));
                        text.append("\n参考系 ").append(m.get(LENS_POSE_REFERENCE)).append("\n");
                    }catch(Exception unavailable){text.append("  参数不可读");}
                    text.append("\n");
                }
            }
        }catch(Exception e){text.append("无法枚举镜头，请检查相机权限。");}
        return text+"\n双摄实验暂停识别，尝试后摄 0 的物理镜头 2 和 4。物理 ID 为空时，系统未通过该相机公开多摄。参数可读也不保证能同时出流。";
    }
}
