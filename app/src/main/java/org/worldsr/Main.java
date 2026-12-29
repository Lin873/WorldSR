package org.worldsr;

import android.app.Activity;
import android.os.*;
import android.media.*;
import android.hardware.camera2.*;
import android.graphics.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import android.content.*;
import java.util.*;

public class Main extends Activity {
    Scene scene;
    CameraRun run;
    boolean resumed,asked;
    Button mode,demo;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setStatusBarColor(0xfff6f8fa);
        getWindow().setNavigationBarColor(Color.WHITE);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());
            return insets;
        });
        scene=new Scene(this);
        root.addView(scene,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(this);
        int dp=(int)getResources().getDisplayMetrics().density;
        controls.setPadding(10*dp,6*dp,10*dp,8*dp);
        mode=button(controls,"识别框",v->{
            scene.raw=!scene.raw;
            mode.setText(scene.raw?"三维视图":"识别框");
            scene.invalidate();
        });
        demo=button(controls,"演示",v->{
            stop();
            scene.demo=!scene.demo;
            demo.setText(scene.demo?"返回实拍":"演示");
            mode.setEnabled(!scene.demo);
            scene.raw=false; mode.setText("识别框");
            if(scene.demo) scene.sample(); else start();
        });
        button(controls,"重试",v->{
            if(scene.demo){demo.performClick();return;}
            stop(); asked=false; start();
        });
        root.addView(controls);
        setContentView(root);
    }
    Button button(LinearLayout bar,String label,View.OnClickListener listener){
        Button btn=new Button(this,null,android.R.attr.borderlessButtonStyle);
        btn.setText(label);btn.setTextColor(0xff1469ce);btn.setOnClickListener(listener);
        bar.addView(btn,new LinearLayout.LayoutParams(0,-2,1));
        return btn;
    }
    @Override protected void onResume(){super.onResume();resumed=true;start();}
    @Override protected void onPause(){resumed=false;stop();super.onPause();}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(resumed)start();
    }
    void start(){
        if(scene.demo||run!=null||!resumed)return;
        if(checkSelfPermission(android.Manifest.permission.CAMERA)!=0){
            scene.message("请在系统设置中允许相机权限，或查看演示");
            if(!asked){asked=true; requestPermissions(new String[]{android.Manifest.permission.CAMERA},1);}
            return;
        }
        scene.message("正在启动后置相机…");
        run=new CameraRun();
        run.thread.start();
        run.handler=new Handler(run.thread.getLooper());
        run.handler.post(run::open);
    }
    void stop(){
        CameraRun old=run;
        run=null;
        if(old!=null){old.closed=true;old.handler.post(old::release);}
        scene.message("");
    }
    final class CameraRun extends CameraDevice.StateCallback {
        final HandlerThread thread=new HandlerThread("WorldSR");
        Handler handler;
        volatile boolean closed;
        Detector detector;
        ImageReader reader;
        CameraDevice camera;
        int angle;
        float focal=.72f;
        List<Target> previous=Collections.emptyList();
        long last;
        void open(){
            try{
                detector=new Detector(Main.this);
                CameraManager manager=getSystemService(CameraManager.class);
                for(String key:manager.getCameraIdList()){
                    CameraCharacteristics info=manager.getCameraCharacteristics(key);
                    if(info.get(CameraCharacteristics.LENS_FACING)!=CameraCharacteristics.LENS_FACING_BACK)continue;
                    angle=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    float[] lenses=info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                    SizeF sensor=info.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                    if(sensor!=null && lenses!=null && lenses.length>0 && sensor.getWidth()>0)
                        focal=Math.max(.35f,Math.min(1.6f,lenses[0]/sensor.getWidth()));
                    Size[] sizes=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888);
                    if(sizes==null||sizes.length==0)continue;
                    Size size=Collections.min(Arrays.asList(sizes),Comparator.comparingInt(
                            s->Math.abs(s.getWidth()-640)+Math.abs(s.getHeight()-480)));
                    reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,3);
                    reader.setOnImageAvailableListener(this::frame,handler);
                    if(!closed)manager.openCamera(key,this,handler);
                    return;
                }
                fail("未找到后置相机");
            }catch(Exception|LinkageError e){fail("启动失败 "+e.getClass().getSimpleName());}
        }
        void frame(ImageReader source){
            if(closed)return;
            try(Image image=source.acquireLatestImage()){
                long now=SystemClock.elapsedRealtime();
                if(image==null||now-last<80)return;
                last=now;
                List<Target> targets=detector.detect(image,angle,focal);
                Target.smooth(targets,previous);
                previous=targets;
                long cost=SystemClock.elapsedRealtime()-now;
                Bitmap bitmap=scene.raw?Bitmap.createBitmap(detector.pixels,320,320,Bitmap.Config.ARGB_8888):null;
                runOnUiThread(()->{if(run==this)scene.update(targets,bitmap,cost);});
            }catch(Exception e){Log.e("WorldSR","Inference",e);fail("推理失败 "+e.getClass().getSimpleName());}
        }
        @Override public void onOpened(CameraDevice device){
            if(closed){device.close();return;}
            camera=device;
            try{
                Surface surface=reader.getSurface();
                CaptureRequest.Builder builder=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                builder.addTarget(surface);
                device.createCaptureSession(Collections.singletonList(surface),new CameraCaptureSession.StateCallback(){
                    public void onConfigured(CameraCaptureSession session){
                        if(closed){session.close();return;}
                        try{session.setRepeatingRequest(builder.build(),null,handler);}
                        catch(Exception e){fail("无法获取相机画面");}
                    }
                    public void onConfigureFailed(CameraCaptureSession session){fail("相机配置失败");}
                },handler);
            }catch(Exception e){fail("相机会话失败");}
        }
        public void onDisconnected(CameraDevice d){d.close();fail("相机已断开");}
        public void onError(CameraDevice d,int error){d.close();fail("相机错误 "+error);}
        void fail(String text){
            runOnUiThread(()->{if(run==this){stop();scene.message(text+" · 请重试");}});
        }
        void release(){
            if(camera!=null)camera.close();
            if(reader!=null)reader.close();
            if(detector!=null)detector.engine.close();
            thread.quitSafely();
        }
    }
}
