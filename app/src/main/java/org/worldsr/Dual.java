package org.worldsr;

import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.Size;
import android.util.Range;
import org.opencv.core.Mat;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;

final class Dual {
    private final Main.CameraRun owner;
    private final ImageReader[] readers=new ImageReader[2];
    private final int[] angles=new int[2];
    private final Bitmap[] preview=new Bitmap[2];
    private final long[] drawn=new long[2];
    private final FrameStats stats=new FrameStats();
    private final String[] ids={"2","4"};
    private final List<OutputConfiguration> outputs=new ArrayList<>();
    private Size size;
    Dual(Main.CameraRun run){owner=run;}
    void open(CameraManager manager) throws CameraAccessException {
        System.loadLibrary("opencv_java4");
        org.opencv.core.Core.setNumThreads(2);
        thread.start();worker=new Handler(thread.getLooper());
        gray[0]=new Mat();gray[1]=new Mat();
        String key="0";
        CameraCharacteristics logical=manager.getCameraCharacteristics(key);
        realtime=Integer.valueOf(SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME).equals(logical.get(SENSOR_INFO_TIMESTAMP_SOURCE));
        if(!Integer.valueOf(LENS_FACING_BACK).equals(logical.get(LENS_FACING))
                ||!logical.getPhysicalCameraIds().containsAll(Arrays.asList(ids))){
            owner.fail("后摄 0 未开放镜头 2 和 4");return;
        }
        Set<Size> common=new HashSet<>(yuv(logical));
        for(int i=0;i<2;i++){
            CameraCharacteristics c=manager.getCameraCharacteristics(ids[i]);
            cameras[i]=c;
            common.retainAll(yuv(c));
            angles[i]=c.get(SENSOR_ORIENTATION);
        }
        common.removeIf(s->s.getWidth()>1920||s.getHeight()>1080);
        if(common.isEmpty()){owner.fail("无共同的低分辨率 YUV 输出");return;}
        int width=owner.hd?1280:640,height=owner.hd?720:480;
        Range<Integer>[] rates=logical.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(rates!=null)for(Range<Integer> r:rates){
            if(r.getUpper()==30 && (rate==null||r.getLower()>rate.getLower()))rate=r;
        }
        int[] corrections=logical.get(DISTORTION_CORRECTION_AVAILABLE_MODES);
        if(corrections!=null)for(int v:corrections)if(v==DISTORTION_CORRECTION_MODE_OFF)distortionOff=true;
        size=Collections.min(common,Comparator.comparingInt(
                s->Math.abs(s.getWidth()-width)+Math.abs(s.getHeight()-height)));
        for(int i=0;i<2;i++){
            streams[i]=new Video(size.getWidth(),size.getHeight());
            final int index=i;
            ImageReader r=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,3);
            readers[i]=r;
            r.setOnImageAvailableListener(src->receive(index,src),owner.handler);
            OutputConfiguration config=new OutputConfiguration(r.getSurface());
            config.setPhysicalCameraId(ids[i]);
            outputs.add(config);
        }
        if(!owner.closed){
            manager.openCamera(key,owner,owner.handler);
            owner.handler.postDelayed(this::watch,5000);
        }
    }
    private List<Size> yuv(CameraCharacteristics c){
        Size[] options=c.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888);
        return options==null?Collections.emptyList():Arrays.asList(options);
    }
    private Range<Integer> rate;
    void configure(CameraDevice device) throws CameraAccessException {
        CaptureRequest.Builder b=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        if(rate!=null)b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,rate);
        if(distortionOff)b.set(CaptureRequest.DISTORTION_CORRECTION_MODE,DISTORTION_CORRECTION_MODE_OFF);
        for(ImageReader r:readers)b.addTarget(r.getSurface());
        device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                outputs,task->owner.handler.post(task),new CameraCaptureSession.StateCallback(){
            public void onConfigured(CameraCaptureSession session){
                if(owner.closed){session.close();return;}
                try{session.setRepeatingRequest(b.build(),null,owner.handler);}
                catch(Exception e){owner.fail("双路请求被拒绝");}
            }
            public void onConfigureFailed(CameraCaptureSession session){owner.fail("系统拒绝此双路组合");}
        }));
    }
    private void watch(){
        if(owner.closed)return;
        for(int i=0;i<2;i++){
            if(stats.last[i]==0||SystemClock.elapsedRealtime()-stats.last[i]>2400){
                owner.fail("镜头 "+ids[i]+" 未持续出帧");return;
            }
        }
        owner.handler.postDelayed(this::watch,1000);
    }
    private final CameraCharacteristics[] cameras=new CameraCharacteristics[2];
    private final Video[] streams=new Video[2];
    private final long[] stamp=new long[2];
    private final Mat[] gray={null,null};
    private final HandlerThread thread=new HandlerThread("Depth",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private Handler worker;
    private Stereo stereo;
    private volatile boolean busy;
    private volatile String report="等待已配对帧";
    private volatile Bitmap map;
    private volatile long completed;
    private long sent,lastTask,primaryStamp;
    private boolean realtime;
    private boolean distortionOff;
    private void submit(long now,int mode){
        if(mode==0||busy||now-lastTask<130||stamp[0]<=0||stamp[1]<=0||
                Math.abs(stamp[0]-stamp[1])>8000000L)return;
        for(int i=0;i<2;i++){
            streams[i].y.copyTo(gray[i]);
            stamp[i]=0;
        }
        busy=true;lastTask=now;
        worker.post(()->{
            try{
                if(stereo==null)stereo=Calibration.create(cameras,size,distortionOff);
                Stereo.Result result=stereo.compute(gray[0],gray[1],angles[0]);
                String range=Float.isFinite(result.median)?String.format(Locale.US,"约 %.2f m",result.median):"中心不可靠";
                Bitmap output=Bitmap.createBitmap(mode==1?result.heat:result.cloud,
                        Stereo.N,Stereo.N,Bitmap.Config.ARGB_8888);
                if(owner.viewMode==mode){
                    map=output;
                    report=String.format(Locale.US,"%s  ·  %d 点  ·  基线 %.1f mm",range,result.accepted,stereo.baseline*1000);
                    completed=SystemClock.elapsedRealtime();
                }
            }catch(RuntimeException|LinkageError e){
                report=e instanceof IllegalArgumentException?e.getMessage():"校正失败，切回双路查看";
                map=null;completed=SystemClock.elapsedRealtime();
            }finally{busy=false;}
        });
    }
    private int previousMode=-1;
    private void receive(int index,ImageReader source){
        if(owner.closed)return;
        try(Image image=source.acquireLatestImage()){
            if(image==null)return;
            long now=SystemClock.elapsedRealtime();
            stats.record(index,image.getTimestamp(),now);
            int mode=owner.viewMode;
            if(mode!=previousMode){
                completed=0;map=null;stamp[0]=stamp[1]=0;
                preview[0]=preview[1]=null;previousMode=mode;
            }
            boolean color=mode==0||index==0;
            boolean draw=color && now-drawn[index]>=30;
            if(!draw && (mode==0||busy||now-lastTask<120))return;
            streams[index].read(image,draw);
            stamp[index]=image.getTimestamp();
            submit(now,mode);
            if(draw){
                if(index==0)primaryStamp=realtime?image.getTimestamp():0;
                preview[index]=streams[index].bitmap(angles[index]);
                drawn[index]=now;
            }
            if(preview[0]==null||mode==0&&preview[1]==null||now-sent<20)return;
            sent=now;
            String gap=stats.paired==0||now-stats.paired>1200?"未配对":
                    String.format(Locale.US,"%.2f ms",stats.gap);
            boolean recent=completed!=0&&now-completed<900;
            String layer=mode==0?"两路彩色预览":recent?report:"等待帧差 ≤ 8 ms 的图像";
            owner.display(preview[0],mode==0?preview[1]:recent?map:null,String.format(Locale.US,
                    "ID 2  ·  %.1f FPS|ID 4  ·  %.1f FPS|%s  ·  帧差 %s|%s",stats.fps[0],stats.fps[1],size,gap,layer),mode,primaryStamp);
        }catch(Exception|LinkageError e){owner.fail("双路预览异常 "+e.getClass().getSimpleName());}
    }
    void close(){
        for(ImageReader r:readers)if(r!=null)r.close();
        for(Video v:streams)if(v!=null)v.close();
        if(worker!=null)worker.post(()->{
            if(stereo!=null)stereo.close();
            for(Mat m:gray)if(m!=null)m.release();
            thread.quitSafely();
        });
    }
}
