package org.worldsr;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.os.*;
import android.media.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.graphics.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import android.content.*;
import java.util.*;

public class Main extends Activity {
    Scene scene;
    SpaceView space;
    volatile int lensCm,strideCm;
    void stride(){
        String[] choices=new String[13];
        for(int i=0;i<choices.length;i++)choices[i]=(35+5*i)+" cm";
        new android.app.AlertDialog.Builder(this).setTitle("每步距离  ·  可用 10 步总长除以 10")
            .setSingleChoiceItems(choices,(strideCm-35)/5,(d,i)->{
                strideCm=35+5*i;
                getPreferences(MODE_PRIVATE).edit().putInt("strideCm",strideCm).apply();
                d.dismiss();
            }).setNegativeButton("取消",null).show();
    }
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
        dialog.setNeutralButton("设置步长",(d,i)->stride()).setNegativeButton("取消",null).show();
    }
    CameraRun run;
    boolean resumed,asked;
    Button mode,demo,multi,arrows,height,policy;
    boolean limited=true;
    boolean preferWide,skipWide;
    boolean high;
    int layer;
    void layer(int index){
        layer=scene.layer=index;
        if(run!=null)run.viewMode=index;
        scene.message("正在切换…");
        mode.setTextColor(index==0?0xff18232f:0xff1469ce);
        demo.setTextColor(index==1?0xff18232f:0xff1469ce);
        height.setTextColor(index==2?0xff18232f:0xff1469ce);
    }
    boolean dualMode,fusionMode;
    int switchSeq;
    void switchMode(boolean enable){ switchMode(enable,false); }
    void switchMode(boolean enable,boolean fuse){
        fusionMode=fuse;
        if(fuse){high=false;limited=true;}
        int seq=++switchSeq;
        dualMode=scene.dual=enable;
        scene.raw=false;
        mode.setText(enable?"双路":"识别框");
        demo.setText(enable?"深度":"演示");
        height.setText(enable?"点云":"高度");
        arrows.setText(enable?(high?"切流畅":"切高清"):scene.arrows?"收起":"方向");
        mode.setEnabled(true);
        layer=scene.layer=0;
        for(Button b:new Button[]{mode,demo,height})b.setTextColor(0xff1469ce);
        if(enable)mode.setTextColor(0xff18232f);
        policy.setText(enable?(limited?"切连续":"切低延迟"):"重置");
        multi.setText(enable?"退出双摄":fuse?"退出融合":"多摄");
        CameraRun old=run;
        Runnable resume=()->{if(seq==switchSeq)start();};
        if(old!=null)old.afterClose=resume;
        stop();
        scene.message(enable?"准备双路预览…":fuse?"启动双目融合…":"恢复单摄…");
        scene.postDelayed(resume,old==null?1:1800);
    }
    void correct(int id){
        CameraRun current=run;
        if(current!=null)current.handler.post(()->current.tracker.rotate(id));
    }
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
        preferWide=getPreferences(MODE_PRIVATE).getBoolean("wideSingle",true);
        strideCm=getPreferences(MODE_PRIVATE).getInt("strideCm",65);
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
            if(dualMode){layer(0);return;}
            scene.raw=!scene.raw;
            mode.setText(scene.raw?"三维视图":"识别框");
            scene.message("切换视图…",true);
        });
        demo=button(controls,"演示",v->{
            if(dualMode){layer(1);return;}
            stop();
            scene.demo=!scene.demo;
            demo.setText(scene.demo?"返回实拍":"演示");
            mode.setEnabled(!scene.demo);
            scene.raw=false; mode.setText("识别框");
            if(scene.demo) scene.sample(); else start();
        });
        height=button(controls,"高度",v->{if(dualMode)layer(2);else calibrate();});
        arrows=button(controls,"方向",v->{
            if(dualMode){high=!high;switchMode(true);return;}
            scene.arrows=!scene.arrows;
            arrows.setText(scene.arrows?"收起":"方向");
            scene.invalidate();
        });
        multi=button(controls,"多摄",v->{
            if(dualMode||fusionMode){switchMode(false);return;}
            String[] items={"双目融合 SR  ·  超广角识别 + 主摄测距","双摄实验  ·  预览、深度与点云",
                    preferWide?"单摄用默认":"单摄用超广角","查看镜头标定"};
            new android.app.AlertDialog.Builder(this).setTitle("选择相机模式")
                .setItems(items,(d,i)->{
                    if(i==3){
                        new android.app.AlertDialog.Builder(this).setTitle("后摄标定")
                            .setMessage(CameraInfo.describe(getSystemService(CameraManager.class)))
                            .setPositiveButton("关闭",null).show();
                        return;
                    }
                    if(scene.demo){scene.demo=false;demo.setText("演示");}
                    if(i==2){
                        preferWide=!preferWide;
                        skipWide=false;
                        getPreferences(MODE_PRIVATE).edit().putBoolean("wideSingle",preferWide).apply();
                    }
                    high=false;
                    switchMode(i==1,i==0);
                }).setNegativeButton("取消",null).show();
        });
        policy=button(controls,"重置",v->{
            if(dualMode){limited=!limited;switchMode(true);return;}
            if(scene.demo){demo.performClick();return;}
            skipWide=false;asked=false;switchMode(false,fusionMode);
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
        scene.message(dualMode?"等待双路画面…":"正在启动后置相机…");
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
        Runnable afterClose;
        final boolean fusing=fusionMode;
        final Dual dual=dualMode||fusing?new Dual(this):null;
        final boolean hd=high;
        volatile int viewMode=layer;
        final boolean bounded=limited;
        final Latest<Runnable> screen=new Latest<>();
        void display(Bitmap a,Bitmap b,String stats,int index,long timestamp,long received){
            screen.replace(()->{
                if(run==this && layer==index)scene.preview(a,b,stats,timestamp,received,bounded);
            });
            if(screen.schedule())scene.postOnAnimation(()->{
                Runnable latest=screen.take();
                if(latest!=null)latest.run();
            });
        }
        int heightCm(){return lensCm;}
        boolean rawView(){return scene.raw;}
        void showFusion(List<Target> objects,Bitmap frame,boolean raw,long arrival,
                        Pose pose,int cm,String reason){
            int steps=motion.count;
            boolean visual=motion.visual;
            screen.replace(()->{
                if(run!=this||scene.raw!=raw)return;
                scene.lens="双目融合 · ID 4";
                space.zoom=.56f;
                scene.update(objects,frame,(SystemClock.elapsedRealtimeNanos()-arrival)/1000000,
                        pose,cm,motion,steps,visual);
                int used=0;
                for(Target t:objects)if(t.stereo)used++;
                scene.fusionInfo=used>0?"双目修正 "+used+" 个  ·  绿色标记":"单目估距 · "+reason;
            });
            if(screen.schedule())scene.postOnAnimation(()->{
                Runnable latest=screen.take();
                if(latest!=null)latest.run();
            });
        }
        Detector detector;
        ImageReader reader;
        CameraDevice camera;
        int angle;
        float focal=.72f;
        final boolean tryWide=preferWide&&!skipWide;
        SingleCamera lens;
        void checkStream(){
            if(closed)return;
            if(last==0 || SystemClock.elapsedRealtime()-last>3000)fail("超广角未持续出帧");
            else handler.postDelayed(this::checkStream,1500);
        }
        final Tracker tracker=new Tracker();
        final SensorManager sensors=getSystemService(SensorManager.class);
        final Motion motion=new Motion();
        final FloorFlow flow=new FloorFlow();
        boolean realtime;
        long exposure(long stamp,long received){
            // Only REALTIME cameras share the Android sensor time base.
            return (realtime&&stamp>0&&stamp<=received&&received-stamp<1800000000L?
                    stamp:received)/1000000;
        }
        Pose locate(Pose attitude,long ms,List<Target> boxes,float f,int cm){
            float[] delta=flow.measure(detector.pixels,boxes,attitude,cm*.01f,f,ms);
            return motion.advance(attitude,ms,delta,strideCm*.01f);
        }
        final float[] rotation=new float[9];
        final SensorEventListener gravity=new SensorEventListener(){
            public void onAccuracyChanged(Sensor s,int accuracy){}
            public void onSensorChanged(SensorEvent e){
                if(closed)return;
                long ms=e.timestamp/1000000;
                if(e.sensor.getType()==Sensor.TYPE_ACCELEROMETER){
                    motion.acceleration(ms,e.values[0],e.values[1],e.values[2]);
                }else{
                    SensorManager.getRotationMatrixFromVector(rotation,e.values);
                    motion.rotation(ms,rotation);
                }
            }
        };
        long last;
        void open(){
            try{
                if(dual!=null&&!fusing){dual.open(getSystemService(CameraManager.class));return;}
                detector=new Detector(Main.this);
                Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if(sensor!=null)sensors.registerListener(gravity,sensor,SensorManager.SENSOR_DELAY_GAME);
                Sensor heading=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
                if(heading==null)heading=sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                if(heading!=null)sensors.registerListener(gravity,heading,SensorManager.SENSOR_DELAY_GAME);
                CameraManager manager=getSystemService(CameraManager.class);
                if(fusing){dual.open(manager);return;}
                lens=SingleCamera.select(manager,tryWide);
                if(lens==null){fail("未找到后置相机");return;}
                realtime=Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                        .equals(manager.getCameraCharacteristics(lens.logical).get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE));
                angle=lens.angle;
                focal=lens.focal;
                reader=ImageReader.newInstance(lens.size.getWidth(),lens.size.getHeight(),ImageFormat.YUV_420_888,3);
                reader.setOnImageAvailableListener(this::frame,handler);
                if(!closed){
                    manager.openCamera(lens.logical,this,handler);
                    if(lens.physical!=null)handler.postDelayed(this::checkStream,5000);
                }
            }catch(Exception|LinkageError e){fail("启动失败 "+e.getClass().getSimpleName());}
        }
        void frame(ImageReader source){
            if(closed)return;
            try(Image image=source.acquireLatestImage()){
                long now=SystemClock.elapsedRealtime();
                if(image==null||now-last<80)return;
                last=now;
                long ms=exposure(image.getTimestamp(),SystemClock.elapsedRealtimeNanos());
                Pose attitude=motion.at(ms);
                int cm=lensCm;
                List<Target> boxes=detector.detect(image,angle,focal);
                Pose pose=locate(attitude,ms,boxes,focal,cm);
                int steps=motion.count;
                boolean visual=motion.visual;
                for(Target a:boxes)a.project(pose.pitch,cm*.01f);
                List<Target> targets=tracker.map(boxes,ms,pose,pose.oriented);
                boolean raw=scene.raw;
                if(raw){
                    boxes.removeIf(a->a.score<Tracker.ENTER);
                }
                long cost=SystemClock.elapsedRealtime()-now;
                Bitmap bitmap=raw?Bitmap.createBitmap(detector.pixels,320,320,Bitmap.Config.ARGB_8888):null;
                runOnUiThread(()->{if(run==this && raw==scene.raw){
                    scene.lens=lens.physical==null?"默认后摄":"超广角 ID "+lens.physical;
                    space.zoom=lens.physical==null?SpaceView.F:.56f;
                    scene.update(raw?boxes:targets,bitmap,cost,pose,cm,motion,steps,visual);
                }});
            }catch(Exception e){Log.e("WorldSR","Inference",e);fail("推理失败 "+e.getClass().getSimpleName());}
        }
        @Override public void onOpened(CameraDevice device){
            if(closed){device.close();return;}
            camera=device;
            try{
                if(dual!=null){dual.configure(device);return;}
                Surface surface=reader.getSurface();
                CaptureRequest.Builder builder=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                builder.addTarget(surface);
                CameraCaptureSession.StateCallback callback=new CameraCaptureSession.StateCallback(){
                    public void onConfigured(CameraCaptureSession session){
                        if(closed){session.close();return;}
                        try{session.setRepeatingRequest(builder.build(),null,handler);}
                        catch(Exception e){fail("无法获取相机画面");}
                    }
                    public void onConfigureFailed(CameraCaptureSession session){fail("相机配置失败");}
                };
                if(lens.physical==null){
                    device.createCaptureSession(Collections.singletonList(surface),callback,handler);
                }else{
                    OutputConfiguration output=new OutputConfiguration(surface);
                    output.setPhysicalCameraId(lens.physical);
                    device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                            Collections.singletonList(output),task->handler.post(task),callback));
                }
            }catch(Exception e){fail("相机会话失败");}
        }
        public void onDisconnected(CameraDevice d){d.close();fail("相机已断开");}
        public void onError(CameraDevice d,int error){d.close();fail("相机错误 "+error);}
        void fail(String text){
            runOnUiThread(()->{
                if(run!=this)return;
                if(fusing){
                    switchMode(false);
                    Toast.makeText(Main.this,text+"，恢复单摄",Toast.LENGTH_LONG).show();
                }else if(dual!=null && bounded && dual.configured){
                    limited=false;
                    switchMode(true);
                    Toast.makeText(Main.this,text+"，切回连续采集",Toast.LENGTH_LONG).show();
                }else if(dual!=null){
                    high=false;
                    switchMode(hd);
                    Toast.makeText(Main.this,text+(hd?"，退回流畅档":"，正在恢复单摄"),Toast.LENGTH_LONG).show();
                }else if(tryWide && (lens==null||lens.physical!=null)){
                    skipWide=true;
                    switchMode(false);
                    Toast.makeText(Main.this,text+"，尝试默认后摄",Toast.LENGTH_LONG).show();
                }else{stop();scene.message(text+" · 请点重置");}
            });
        }
        void release(){
            sensors.unregisterListener(gravity);
            if(camera!=null)camera.close();
            if(dual!=null)dual.close();
            if(reader!=null)reader.close();
            if(dual==null&&detector!=null){flow.close();detector.engine.close();}
            if(afterClose!=null)scene.postDelayed(afterClose,300);
            thread.quitSafely();
        }
    }
}
