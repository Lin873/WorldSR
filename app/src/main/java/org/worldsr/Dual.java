package org.worldsr;

import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.Size;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;

final class Dual {
    private final Main.CameraRun owner;
    private final ImageReader[] readers=new ImageReader[2];
    private final int[] angles=new int[2],pixels=new int[320*320];
    private final Bitmap[] preview=new Bitmap[2];
    private final long[] drawn=new long[2];
    private final FrameStats stats=new FrameStats();
    private final String[] ids={"2","4"};
    private final List<OutputConfiguration> outputs=new ArrayList<>();
    private Size size;
    Dual(Main.CameraRun run){owner=run;}
    void open(CameraManager manager) throws CameraAccessException {
        String key="0";
        CameraCharacteristics logical=manager.getCameraCharacteristics(key);
        if(!Integer.valueOf(LENS_FACING_BACK).equals(logical.get(LENS_FACING))
                ||!logical.getPhysicalCameraIds().containsAll(Arrays.asList(ids))){
            owner.fail("后摄 0 未开放镜头 2 和 4");return;
        }
        Set<Size> common=new HashSet<>(yuv(logical));
        for(int i=0;i<2;i++){
            CameraCharacteristics c=manager.getCameraCharacteristics(ids[i]);
            common.retainAll(yuv(c));
            angles[i]=c.get(SENSOR_ORIENTATION);
        }
        common.removeIf(s->s.getWidth()>1920||s.getHeight()>1080);
        if(common.isEmpty()){owner.fail("无共同的低分辨率 YUV 输出");return;}
        size=Collections.min(common,Comparator.comparingInt(
                s->Math.abs(s.getWidth()-640)+Math.abs(s.getHeight()-480)));
        for(int i=0;i<2;i++){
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
    void configure(CameraDevice device) throws CameraAccessException {
        CaptureRequest.Builder b=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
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
    private void receive(int index,ImageReader source){
        if(owner.closed)return;
        try(Image image=source.acquireLatestImage()){
            if(image==null)return;
            long now=SystemClock.elapsedRealtime();
            stats.record(index,image.getTimestamp(),now);
            if(now-drawn[index]<100)return;
            drawn[index]=now;
            Detector.convert(image,angles[index],null,pixels);
            preview[index]=Bitmap.createBitmap(pixels,320,320,Bitmap.Config.ARGB_8888);
            if(preview[0]==null||preview[1]==null)return;
            String gap=stats.paired==0||now-stats.paired>1200?"未配对":
                    String.format(Locale.US,"%.2f ms",stats.gap);
            owner.display(preview[0],preview[1],String.format(Locale.US,
                    "ID 2  ·  %.1f FPS|ID 4  ·  %.1f FPS|%s  ·  帧时间差 %s",stats.fps[0],stats.fps[1],size,gap));
        }catch(Exception e){owner.fail("双路预览异常 "+e.getClass().getSimpleName());}
    }
    void close(){for(ImageReader r:readers)if(r!=null)r.close();}
}
