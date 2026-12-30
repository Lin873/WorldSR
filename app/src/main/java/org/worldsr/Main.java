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
    volatile int lensCm;
    GlassUi ui;
    SceneStorage storage;
    CameraRun run;
    boolean resumed,asked;
    boolean limited=true;
    boolean preferWide,skipWide;
    boolean high;
    int layer;
    void layer(int index){
        layer=scene.layer=index;
        if(run!=null)run.viewMode=index;
        scene.message("正在切换…");
        ui.refresh();
    }
    void showView(boolean raw){
        if(scene.demo&&raw)demo();
        if(raw==scene.raw)return;
        scene.select(raw);
        ui.refresh();
    }
    void replay(Snapshot saved){
        switchSeq++;scene.demo=false;scene.raw=false;
        stop();
        scene.demo=true;scene.review(saved);ui.refresh();
    }
    private void leaveReview(){
        if(scene.reviewing()){
            scene.message("");
            scene.style(getPreferences(MODE_PRIVATE).getInt("spaceStyle",2));
        }
    }
    void demo(){
        boolean enter=!scene.demo;
        if(!enter)leaveReview();
        scene.demo=false;
        scene.raw=false;
        if(enter){
            stop();
            scene.demo=true;
            scene.sample();
        }else start();
        ui.refresh();
    }
    boolean dualMode,fusionMode;
    int switchSeq;
    void switchMode(boolean enable){ switchMode(enable,false); }
    void switchMode(boolean enable,boolean fuse){
        leaveReview();
        fusionMode=fuse;
        if(fuse){high=false;limited=true;}
        int seq=++switchSeq;
        dualMode=scene.dual=enable;
        scene.raw=false;
        scene.demo=false;
        layer=scene.layer=0;
        ui.refresh();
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
        lensCm=getPreferences(MODE_PRIVATE).getInt("lensCm",130);
        space=new SpaceView(this);
        scene=new Scene(this,space);
        FrameLayout stack=new FrameLayout(this){
            @Override protected void onMeasure(int w,int h){
                if(ui!=null)ui.fit(MeasureSpec.getSize(w));
                super.onMeasure(w,h);
            }
        };
        stack.addView(space);
        stack.addView(scene);
        root.addView(stack,new LinearLayout.LayoutParams(-1,0,1));
        scene.arrows=getPreferences(MODE_PRIVATE).getBoolean("arrows",false);
        scene.showLines=getPreferences(MODE_PRIVATE).getBoolean("showLines",true);
        scene.showMesh=getPreferences(MODE_PRIVATE).getBoolean("showMesh",true);
        storage=new SceneStorage(this);
        ui=new GlassUi(this,stack);
        setContentView(root);
    }
    @Override protected void onResume(){super.onResume();space.onResume();resumed=true;ui.monitor();start();}
    @Override protected void onPause(){resumed=false;ui.monitor();stop();space.onPause();super.onPause();}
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

            screen.replace(()->{
                if(run!=this||scene.raw!=raw)return;
                scene.lens="双目融合 · ID 4";
                space.zoom=.56f;
                scene.update(objects,frame,(SystemClock.elapsedRealtimeNanos()-arrival)/1000000,
                        pose,cm,motion);
                int used=0;
                for(Target t:objects)if(t.stereo)used++;
                scene.fusionInfo=used>0?"双目修正 "+used+" 个  ·  绿色标记":"单目估距 · "+reason;
            });
            if(screen.schedule())scene.postOnAnimation(()->{
                Runnable latest=screen.take();
                if(latest!=null)latest.run();
            });
        }
        DepthWorker depth;
        void onDepth(DepthCamera camera,DepthMap.State state,String label,String details){
            runOnUiThread(()->{
                if(run==this&&camera.generation==scene.generation&&camera.cm==lensCm)
                    scene.reconstructed(state,label,details);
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
        private int mappedGeneration;
        final SensorManager sensors=getSystemService(SensorManager.class);
        final Motion motion=new Motion();
        final Vio vio=new Vio();
        final HandlerThread sensorsThread=new HandlerThread("Inertial");
        final HandlerThread detectorThread=new HandlerThread("Recognition");
        Handler inference;
        volatile boolean detecting;
        long lastDetect;
        CameraCharacteristics logicalInfo;
        final Map<Long,Long> midpoints=new LinkedHashMap<>();
        final CameraCaptureSession.CaptureCallback timing=new CameraCaptureSession.CaptureCallback(){
            @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest request,TotalCaptureResult result){
                Long stamp=result.get(CaptureResult.SENSOR_TIMESTAMP);
                Long duration=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                Long skew=result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                if(stamp==null||duration==null)return;
                midpoints.put(stamp,stamp+(duration+(skew==null?0:skew))/2);
                if(midpoints.size()>12)midpoints.remove(midpoints.keySet().iterator().next());
            }
        };
        boolean realtime;
        long exposure(long stamp,long received){
            // Only REALTIME cameras share the Android sensor time base.
            return (realtime&&stamp>0&&stamp<=received&&received-stamp<1800000000L?
                    stamp:received)/1000000;
        }
        final float[] rotation=new float[9];
        final SensorEventListener gravity=new SensorEventListener(){
            public void onAccuracyChanged(Sensor s,int accuracy){}
            public void onSensorChanged(SensorEvent e){
                if(closed)return;
                long ms=e.timestamp/1000000;
                int type=e.sensor.getType();
                if(type==Sensor.TYPE_ACCELEROMETER||type==Sensor.TYPE_GYROSCOPE){
                    vio.imu.add(type==Sensor.TYPE_GYROSCOPE,e.timestamp,e.values[0],e.values[1],e.values[2]);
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
                sensorsThread.start();
                Handler events=new Handler(sensorsThread.getLooper());
                Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                Sensor gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
                boolean ready=!fusing&&sensor!=null&&gyro!=null&&
                        sensors.registerListener(gravity,sensor,5000,events)&&
                        sensors.registerListener(gravity,gyro,5000,events);
                Sensor heading=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
                if(heading==null)heading=sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                ready=heading!=null&&sensors.registerListener(gravity,heading,10000,events)&&ready;
                CameraManager manager=getSystemService(CameraManager.class);
                if(fusing){dual.open(manager);return;}
                lens=SingleCamera.select(manager,tryWide);
                if(lens==null){fail("未找到后置相机");return;}
                logicalInfo=manager.getCameraCharacteristics(lens.logical);
                realtime=Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                        .equals(logicalInfo.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE));
                vio.configure(lens,lens.physical==null?logicalInfo:manager.getCameraCharacteristics(lens.physical),
                        logicalInfo,realtime,ready);
                detectorThread.start();
                inference=new Handler(detectorThread.getLooper());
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
                if(image==null||now-last<24)return;
                last=now;
                long stamp=midpoints.getOrDefault(image.getTimestamp(),image.getTimestamp());
                long ms=exposure(stamp,SystemClock.elapsedRealtimeNanos());
                Pose attitude=motion.at(ms);
                int cm=lensCm;
                Pose pose=vio.process(image,stamp,attitude,cm);
                motion.correction=Tracker.wrap(pose.yaw-attitude.yaw);
                vio.report(SystemClock.elapsedRealtimeNanos(),stamp,midpoints.containsKey(image.getTimestamp()));
                String report=vio.status(),details=vio.details;
                float rise=vio.height();
                boolean active=vio.track.active();
                boolean frozen=vio.track.holding();
                boolean locked=active&&vio.track.stationary;
                int generation=vio.track.generation;
                List<Boundaries.Wall> walls=vio.room.visible;
                WireMap.Mesh geometry=vio.wire.mesh;
                runOnUiThread(()->{
                    if(run!=this)return;
                    scene.lens=lens.physical==null?"默认后摄":"超广角 ID "+lens.physical;
                    space.zoom=lens.physical==null?SpaceView.F:.56f;
                    scene.details=details;
                    scene.located(pose,motion,report,rise,active,walls,geometry,generation);
                });
                if(detecting||now-lastDetect<85)return;
                lastDetect=now;
                Detector.convert(image,angle,detector.rgb,detector.pixels);
                detecting=true;
                boolean raw=scene.raw;
                float[] segments=raw&&scene.showLines?vio.overlay(image,stamp):null;
                boolean dense=!raw&&!frozen&&scene.style!=0;
                if(dense&&depth==null)depth=new DepthWorker(Main.this,this::onDepth);
                DepthCamera shot=dense&&depth.ready(now)?vio.snapshot(pose,cm):null;
                inference.post(()->{
                    try{
                        if(closed)return;
                        if(mappedGeneration!=generation){
                            tracker.clear();
                            mappedGeneration=generation;
                        }
                        if(frozen&&!raw)return;
                        List<Target> boxes=detector.infer(focal);
                        if(shot!=null&&!closed)depth.offer(shot,detector.pixels,boxes,now);
                        float h=Math.max(.25f,cm*.01f+rise);
                        for(Target a:boxes)a.project(pose.pitch,h);
                        List<Target> targets=frozen?Collections.emptyList():tracker.map(boxes,ms,pose,active,h,locked);
                        if(raw)boxes.removeIf(a->a.score<Tracker.ENTER);
                        Bitmap bitmap=raw?Bitmap.createBitmap(detector.pixels,320,320,Bitmap.Config.ARGB_8888):null;
                        long cost=SystemClock.elapsedRealtime()-now;
                        runOnUiThread(()->{
                            if(run==this&&raw==scene.raw&&generation==scene.generation){
                                scene.segments=segments;
                                scene.update(raw?boxes:targets,bitmap,cost,pose,cm,motion);
                            }
                        });
                    }catch(Exception e){fail("识别异常 "+e.getClass().getSimpleName());}
                    finally{detecting=false;}
                });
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
                vio.request(builder,logicalInfo);
                CameraCaptureSession.StateCallback callback=new CameraCaptureSession.StateCallback(){
                    public void onConfigured(CameraCaptureSession session){
                        if(closed){session.close();return;}
                        try{session.setRepeatingRequest(builder.build(),timing,handler);}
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
                }else{stop();scene.message(text+" · 设置中可重试");}
            });
        }
        void release(){
            if(depth!=null)depth.close();
            sensors.unregisterListener(gravity);
            if(sensorsThread.isAlive())sensorsThread.quitSafely();
            if(camera!=null)camera.close();
            if(dual!=null)dual.close();
            if(reader!=null)reader.close();
            if(dual==null&&detector!=null){
                vio.close();
                if(inference!=null){
                    inference.post(()->detector.engine.close());
                    detectorThread.quitSafely();
                }else detector.engine.close();
            }
            if(afterClose!=null)scene.postDelayed(afterClose,300);
            thread.quitSafely();
        }
    }
}
