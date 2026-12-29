package org.worldsr;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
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
    SpaceView space;
    volatile int lensCm;
    void calibrate(){
        android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this);
        String[] choices=new String[17];
        for(int i=0;i<choices.length;i++)choices[i]=(60+10*i)+" cm";
        dialog.setTitle("后摄镜头离地高度");
        dialog.setSingleChoiceItems(choices,(lensCm-60)/10,(d,i)->{
            lensCm=60+i*10;
            getPreferences(MODE_PRIVATE).edit().putInt("lensCm",lensCm).apply();
            d.dismiss();
        });
        dialog.setNegativeButton("取消",null).show();
    }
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
        lensCm=getPreferences(MODE_PRIVATE).getInt("lensCm",130);
        space=new SpaceView(this);
        scene=new Scene(this,space);
        FrameLayout stack=new FrameLayout(this);
        stack.addView(space);
        stack.addView(scene);
        root.addView(stack,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(this);
        int dp=(int)getResources().getDisplayMetrics().density;
        controls.setPadding(10*dp,6*dp,10*dp,8*dp);
        mode=button(controls,"识别框",v->{
            scene.raw=!scene.raw;
            mode.setText(scene.raw?"三维视图":"识别框");
            scene.message("切换视图…");
        });
        demo=button(controls,"演示",v->{
            stop();
            scene.demo=!scene.demo;
            demo.setText(scene.demo?"返回实拍":"演示");
            mode.setEnabled(!scene.demo);
            scene.raw=false; mode.setText("识别框");
            if(scene.demo) scene.sample(); else start();
        });
        button(controls,"高度",v->calibrate());
        button(controls,"多摄",v->new android.app.AlertDialog.Builder(this)
                .setTitle("后摄能力 · 只读检测")
                .setMessage(CameraInfo.describe(getSystemService(CameraManager.class)))
                .setPositiveButton("关闭",null).show());
        button(controls,"重试",v->{
            if(scene.demo){demo.performClick();return;}
            stop(); asked=false; start();
        });
        root.addView(controls);
        setContentView(root);
    }
    Button button(LinearLayout bar,String label,View.OnClickListener listener){
        Button btn=new Button(this,null,android.R.attr.borderlessButtonStyle);
        btn.setPadding(0,0,0,0);btn.setTextSize(13);btn.setText(label);btn.setTextColor(0xff1469ce);btn.setOnClickListener(listener);
        bar.addView(btn,new LinearLayout.LayoutParams(0,-2,1));
        return btn;
    }
    @Override protected void onResume(){super.onResume();space.onResume();resumed=true;start();}
    @Override protected void onPause(){resumed=false;stop();space.onPause();super.onPause();}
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
        if(!scene.demo)scene.message("");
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
        final Tracker tracker=new Tracker();
        final SensorManager sensors=getSystemService(SensorManager.class);
        volatile float yaw=Float.NaN;
        volatile long headingTime;
        final float[] rotation=new float[9];
        volatile float pitch=Float.NaN;
        volatile long sampleTime;
        final SensorEventListener gravity=new SensorEventListener(){
            public void onAccuracyChanged(Sensor s,int accuracy){}
            public void onSensorChanged(SensorEvent e){
                if(e.sensor.getType()==Sensor.TYPE_GAME_ROTATION_VECTOR ||
                        e.sensor.getType()==Sensor.TYPE_ROTATION_VECTOR){
                    SensorManager.getRotationMatrixFromVector(rotation,e.values);
                    // Rear optical axis is device -Z, projected onto the horizontal plane.
                    if(Math.hypot(rotation[2],rotation[5])>.35){
                        yaw=(float)Math.atan2(-rotation[2],-rotation[5]);
                        headingTime=e.timestamp;
                    }
                    return;
                }
                float gx=e.values[0],gy=e.values[1],gz=e.values[2];
                // Portrait Android +Z points out of the screen, opposite the rear lens.
                float angle=(float)Math.atan2(gz,Math.hypot(gx,gy));
                long dt=e.timestamp-sampleTime;
                pitch=dt<=0||dt>500000000L?angle:
                        pitch+(angle-pitch)*(float)(1-Math.exp(-dt/48000000.0));
                sampleTime=e.timestamp;
            }
        };
        long last;
        void open(){
            try{
                detector=new Detector(Main.this);
                Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if(sensor==null)sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if(sensor!=null)sensors.registerListener(gravity,sensor,SensorManager.SENSOR_DELAY_GAME);
                Sensor heading=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
                if(heading==null)heading=sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                if(heading!=null)sensors.registerListener(gravity,heading,SensorManager.SENSOR_DELAY_GAME);
                CameraManager manager=getSystemService(CameraManager.class);
                for(String key:manager.getCameraIdList()){
                    CameraCharacteristics info=manager.getCameraCharacteristics(key);
                    if(info.get(CameraCharacteristics.LENS_FACING)!=CameraCharacteristics.LENS_FACING_BACK)continue;
                    angle=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    float[] lenses=info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                    SizeF physical=info.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                    if(physical!=null && lenses!=null && lenses.length>0 && physical.getWidth()>0)
                        focal=Math.max(.35f,Math.min(1.6f,lenses[0]/physical.getWidth()));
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
                float tilt=SystemClock.elapsedRealtimeNanos()-sampleTime<500000000L?pitch:Float.NaN;
                float heading=SystemClock.elapsedRealtimeNanos()-headingTime<500000000L?yaw:Float.NaN;
                int cm=lensCm;
                List<Target> boxes=detector.detect(image,angle,focal);
                for(Target a:boxes)a.project(tilt,cm*.01f);
                List<Target> targets=tracker.update(boxes,now,heading);
                boolean raw=scene.raw;
                if(raw){
                    boxes.removeIf(a->a.score<Tracker.ENTER);
                }
                long cost=SystemClock.elapsedRealtime()-now;
                Bitmap bitmap=raw?Bitmap.createBitmap(detector.pixels,320,320,Bitmap.Config.ARGB_8888):null;
                runOnUiThread(()->{if(run==this && raw==scene.raw)
                    scene.update(raw?boxes:targets,bitmap,cost,tilt,cm,Float.isFinite(heading));});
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
            sensors.unregisterListener(gravity);
            if(camera!=null)camera.close();
            if(reader!=null)reader.close();
            if(detector!=null)detector.engine.close();
            thread.quitSafely();
        }
    }
}
