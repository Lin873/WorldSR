package org.worldsr;

import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import java.nio.ByteBuffer;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;

/** Single-stream Camera2 adapter. The camera thread is the sole owner of the native engine. */
final class Vio {
    final ImuBuffer imu=new ImuBuffer();
    private final double[] k=new double[9],result=new double[610];
    private int w,h,angle,frames,fps,misses,ignored,features;
    private long handle,start,lastFrame;
    private boolean calibrated,rawLens,enabled;
    private Navigation nav=new Navigation();
    final Boundaries room=new Boundaries();
    String state="等待传感器";
    boolean lost;
    private long lastReport;
    private int received,timed;
    private boolean realtimeClock;
    String details="正在等待相机与惯性读数";
    void report(long now,long stamp,boolean centered){
        received++;
        if(centered)timed++;
        if(now-lastReport<500_000_000L)return;
        lastReport=now;
        String age=realtimeClock?Math.round((now-stamp)/1e6)+" ms":"时钟不可比";
        details=status()+"\n"+imu.rates()+"\n"+
                w+"×"+h+"  ·  传感器方向 "+angle+"°\n"+
                "至定位输出 "+age+"  ·  曝光校时 "+Math.round(100f*timed/received)+"%\n"+
                (calibrated?"系统内参":"估算内参")+"  ·  "+(rawLens?"应用去畸变":"系统镜头处理")+
                String.format(Locale.US,"\nfx %.1f   fy %.1f   cx %.1f   cy %.1f",k[0],k[1],k[2],k[3])+
                "\n相机与 IMU 外参按安装方向近似";
    }
    void configure(SingleCamera lens,CameraCharacteristics info,CameraCharacteristics logical,
                   boolean realtime,boolean sensors){
        realtimeClock=realtime;
        w=lens.size.getWidth();h=lens.size.getHeight();angle=lens.angle;
        double f=Math.max(w,h)*lens.focal;
        k[0]=k[1]=f;k[2]=w*.5;k[3]=h*.5;
        Rect area=info.get(SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        float[] intrinsics=info.get(LENS_INTRINSIC_CALIBRATION);
        if(area!=null&&area.width()>0&&area.height()>0&&intrinsics!=null&&intrinsics.length>=4){
            double scale=Math.max(w/(double)area.width(),h/(double)area.height());
            double fx=intrinsics[0]*scale,fy=intrinsics[1]*scale;
            double cx=(intrinsics[2]-area.width()*.5)*scale+w*.5;
            double cy=(intrinsics[3]-area.height()*.5)*scale+h*.5;
            if(fx>.55*f&&fx<1.6*f&&fy>.9*fx&&fy<1.1*fx&&Math.abs(cx-w*.5)<.13*w&&Math.abs(cy-h*.5)<.13*h){
                calibrated=true;
                k[0]=fx;k[1]=fy;k[2]=cx;k[3]=cy;
            }
        }
        if(!realtime){state="时钟未同步 · 仅转向";return;}
        if(!sensors){state="缺少惯性数据 · 仅转向";return;}
        float[] dist=info.get(LENS_DISTORTION);
        int[] modes=logical.get(DISTORTION_CORRECTION_AVAILABLE_MODES);
        if(calibrated&&dist!=null&&dist.length==5&&modes!=null){
            boolean finite=true;
            for(float d:dist)finite&=Float.isFinite(d);
            for(int mode:modes)if(finite&&mode==DISTORTION_CORRECTION_MODE_OFF){
                rawLens=true;
                // Android [k1,k2,k3,p1,p2] -> OpenCV [k1,k2,p1,p2,k3].
                k[4]=dist[0];k[5]=dist[1];k[6]=dist[3];k[7]=dist[4];k[8]=dist[2];
            }
        }
        try{
            System.loadLibrary("opencv_java4");
            System.loadLibrary("worldvio");
            enabled=true;
        }catch(LinkageError e){state="定位库加载失败";}
    }
    void request(CaptureRequest.Builder request,CameraCharacteristics info){
        if(!enabled)return;
        if(rawLens)request.set(CaptureRequest.DISTORTION_CORRECTION_MODE,DISTORTION_CORRECTION_MODE_OFF);
        int[] vs=info.get(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        if(vs!=null)for(int v:vs)if(v==CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,v);
        int[] os=info.get(LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        if(os!=null)for(int v:os)if(v==LENS_OPTICAL_STABILIZATION_MODE_OFF)
            request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,v);
    }
    private void interrupt(String reason){
        close();
        imu.restart();lastFrame=0;misses=0;
        if(nav.tracking){
            lost=true;enabled=false;
            state=reason+" · 已冻结，请重置";
        }else{
            nav=new Navigation();
            state=reason+" · 重新初始化";
        }
    }
    Pose process(Image image,long stamp,Pose attitude,int cm){
        if(!enabled)return nav.apply(attitude);
        if(lastFrame!=0&&stamp-lastFrame>240_000_000L)interrupt("图像中断");
        if(!enabled)return nav.apply(attitude);
        int n=imu.read(stamp);
        if(n<0){interrupt("惯性断流");return nav.apply(attitude);}
        if(n==0){
            if(nav.tracking)state="等待同步 · 暂停";
            if(++ignored>5)interrupt("等待同步");
            return nav.apply(attitude);
        }
        ignored=0;
        try{
            if(handle==0)handle=NativeVio.open(w,h,angle,k);
            Image.Plane plane=image.getPlanes()[0];
            ByteBuffer data=plane.getBuffer();
            int used=NativeVio.estimate(handle,(stamp-imu.origin)*1e-9,data,data.position(),
                    plane.getRowStride(),w,h,imu.rows,n,result);
            lastFrame=stamp;
            if(start==0)start=stamp;
            frames++;
            if(stamp-start>=1_000_000_000L){
                fps=(int)Math.round(frames*1e9/(stamp-start));frames=0;start=stamp;
            }
            features=(int)result[0];
            if(used<0)interrupt("求解异常");
            else if(used>0&&nav.accept(result,stamp/1000000,attitude)){
                misses=0;
                state=nav.tracking?"跟踪":"稳定中";
                if(nav.tracking)room.observe(result,used,nav,cm*.01f,stamp/1000000);
            }else if(nav.tracking||features>0){
                state="观测不足 · 暂停";
                if(++misses>=4)interrupt("跟踪丢失");
            }else state="缓慢横移初始化";
        }catch(RuntimeException|LinkageError failure){interrupt("定位异常");enabled=false;}
        return nav.apply(attitude);
    }
    String status(){
        return !enabled?state:state+"  ·  "+fps+" Hz  ·  "+features+" 点"+(calibrated?"":"  ·  估焦");
    }
    float height(){return nav.tracking?nav.height:0;}
    boolean tracking(){return nav.tracking&&!lost&&misses==0&&ignored==0;}
    void close(){if(handle!=0){NativeVio.destroy(handle);handle=0;}}
}
