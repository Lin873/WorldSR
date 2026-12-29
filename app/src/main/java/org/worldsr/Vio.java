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
    private int w,h,angle,frames,fps,features;
    private long handle,start,lastFrame;
    private boolean calibrated,rawLens,enabled;
    private final Stillness still=new Stillness();
    final Tracking track=new Tracking();
    Boundaries room=new Boundaries();
    WireMap wire=new WireMap();
    private int lastCm;
    private int measured;
    DepthCamera snapshot(Pose pose,int cm){
        return new DepthCamera(w,h,angle,cm,track.generation,k,pose,track.current,result,measured,room.visible);
    }
    private LineDetector detector;
    private Structure lines=Structure.NONE;
    private boolean lineError;
    private long lineStamp;
    String state="等待传感器";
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
                "\n相机与 IMU 外参按安装方向近似"+
                "\n"+(lineError?"直线检测不可用":"长线 "+lines.count()+" 条   关联地标 "+room.assisted+" 个")+
                "\n三维边 "+wire.mesh.edges.size()+" 条   局部面 "+wire.mesh.faces.size()+" 片"+
                "\n\n"+track.log();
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
    private void interrupt(long ms,String reason){
        if(handle!=0){NativeVio.destroy(handle);handle=0;}
        imu.restart();still.reset();lastFrame=0;
        track.restart(ms,reason);
        state="自动重建 · 缓慢横移";
    }
    private void weak(long ms,String reason){
        state=track.rebuilding()?"自动重建 · 缓慢横移":reason+" · 等待恢复";
        if(track.weak(ms,reason))interrupt(ms,reason);
    }
    private void detect(Image.Plane y,long stamp){
        if(lineError||lineStamp==stamp)return;
        try{
            if(detector==null)detector=new LineDetector();
            lines=detector.detect(y.getBuffer(),y.getRowStride(),w,h);
            lineStamp=stamp;
        }catch(RuntimeException|LinkageError error){
            lineError=true;lines=Structure.NONE;
        }
    }
    float[] overlay(Image image,long stamp){
        if(enabled)detect(image.getPlanes()[0],stamp);
        return lines.portrait(w,h,angle);
    }
    Pose process(Image image,long stamp,Pose attitude,int cm){
        measured=0;
        if(!enabled)return track.published().apply(attitude);
        long ms=stamp/1000000;
        if(lastFrame!=0&&stamp-lastFrame>285_000_000L)interrupt(ms,"图像中断");
        int n=imu.read(stamp);
        if(n<0){interrupt(ms,"惯性断流");return track.published().apply(attitude);}
        if(n==0){
            weak(ms,"等待同步");
            return track.published().apply(attitude);
        }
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
            int generation=track.generation;
            if(used<0)interrupt(ms,"求解异常");
            else if(used>0&&track.accept(result,ms,attitude,
                    still.matches(data,plane.getRowStride(),w,h,ms,imu.quiet(n)))){
                if(generation!=track.generation||cm!=lastCm){
                    room=new Boundaries();wire=new WireMap();lastCm=cm;
                }
                state=track.active()?(track.stationary?"静止锁定":"跟踪"):track.rebuilding()?"自动重建":"稳定中";
                if(track.active())measured=used;
                if(track.active()&&room.due(ms)){
                    detect(plane,stamp);
                    room.observe(result,used,track.current,cm*.01f,ms,lines,k);
                    wire.observe(result,used,track.current,cm*.01f,ms,lines,k,track.stationary);
                }
            }else if(track.current.tracking||used>0){
                weak(ms,used==0?"特征不足":"位姿异常");
            }else state=track.rebuilding()?"自动重建 · 缓慢横移":"缓慢横移初始化";
        }catch(RuntimeException failure){interrupt(ms,"定位异常");}
        catch(LinkageError failure){enabled=false;state="定位库不可用";}
        return track.published().apply(attitude);
    }
    String status(){
        return !enabled?state:state+"  ·  "+fps+" Hz  ·  "+features+" 点"+(calibrated?"":"  ·  估焦");
    }
    float height(){return track.published().tracking?track.published().height:0;}
    void close(){
        if(handle!=0){NativeVio.destroy(handle);handle=0;}
        if(detector!=null)detector.close();
    }
}
