package org.worldsr;

import android.graphics.Bitmap;
import android.hardware.camera2.CameraCharacteristics;
import android.media.Image;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Size;
import org.opencv.core.Mat;
import java.util.*;
import java.util.concurrent.*;

/** All operations except stereo matching are serialized on the preview thread. */
final class FusionSession {
    private final Main.CameraRun owner;
    private final Handler converter,worker;
    private final Size size;
    private final int orientation;
    private final CameraCharacteristics[] lenses;
    private final boolean rawLens;
    private final Video[] video;
    private final Mat[] pair={new Mat(),new Mat()};
    private final RangeFusion fusion=new RangeFusion();
    private final float focal;
    private Stereo stereo;
    private volatile boolean busy;
    private volatile String disabled;
    private long wideStamp,mainStamp,arrival;
    private boolean waiting;
    private Pose attitude;
    private long ms;
    private final Runnable deadline=()->finish(false);

    FusionSession(Main.CameraRun owner,Handler converter,Handler worker,Video[] video,
                  CameraCharacteristics[] cameras,Size size,int angle,boolean rawLens){
        this.owner=owner;this.converter=converter;this.worker=worker;this.video=video;
        this.size=size;orientation=angle;this.rawLens=rawLens;
        // Detection is on ID 4, so swap BOTH calibration and the input pair.
        lenses=new CameraCharacteristics[]{cameras[1],cameras[0]};
        float f=SingleCamera.focal(lenses[0],size);
        focal=Float.isFinite(f)?f:.4f;
    }

    void receive(int index,Image source,long received){
        try(Image image=source){
            if(owner.closed)return;
            if(index==1){
                converter.removeCallbacks(deadline);
                waiting=false;
                ms=owner.exposure(image.getTimestamp(),received);
                attitude=owner.motion.at(ms);
                Detector.convert(image,orientation,owner.detector.rgb,owner.detector.pixels);
                wideStamp=image.getTimestamp();
                arrival=received;
                waiting=true;
            }else mainStamp=image.getTimestamp();
            video[index].read(image,false);
        }catch(RuntimeException e){owner.fail("融合取帧失败");return;}
        if(!waiting)return;
        if(disabled!=null||busy)finish(false);
        else if(RangeFusion.paired(wideStamp,mainStamp))finish(true);
        else if(index==1)converter.postDelayed(deadline,25);
    }

    private FutureTask<float[]> launch(){
        video[1].y.copyTo(pair[0]);
        video[0].y.copyTo(pair[1]);
        mainStamp=0;
        busy=true;
        FutureTask<float[]> task=new FutureTask<>(()->{
            try{
                if(stereo==null)stereo=Calibration.create(lenses,size,rawLens);
                return stereo.compute(pair[0],pair[1],orientation,true).depth;
            }catch(RuntimeException|LinkageError e){
                disabled=stereo==null?"标定不可用":"深度不可用";
                return null;
            }finally{busy=false;}
        });
        worker.post(task);
        return task;
    }
    private void finish(boolean paired){
        if(owner.closed||!waiting)return;
        waiting=false;
        converter.removeCallbacks(deadline);
        try{
            long start=SystemClock.elapsedRealtime();
            FutureTask<float[]> task=paired?launch():null;
            List<Target> boxes=owner.detector.infer(focal);
            float[] depth=null;
            if(task!=null&&!boxes.isEmpty()){
                long wait=Math.min(45,Math.max(0,90-(SystemClock.elapsedRealtime()-start)));
                try{depth=task.get(wait,TimeUnit.MILLISECONDS);}
                catch(TimeoutException ignored){ /* do not reuse a late result on another image */ }
            }
            int cm=owner.heightCm();
            Pose pose=owner.locate(attitude,ms,boxes,focal,cm);
            float tilt=pose.pitch;
            for(Target t:boxes){
                t.project(tilt,cm*.01f);
                if(depth!=null)fusion.apply(t,depth,tilt);
            }
            List<Target> tracked=owner.tracker.map(boxes,ms,pose,pose.oriented);
            boolean raw=owner.rawView();
            if(raw)boxes.removeIf(a->a.score<Tracker.ENTER);
            Bitmap frame=raw?Bitmap.createBitmap(owner.detector.pixels,320,320,Bitmap.Config.ARGB_8888):null;
            String reason=disabled!=null?disabled:!paired?"未配对或深度忙":boxes.isEmpty()?"等待目标":
                    depth==null?"深度超时":"匹配不足";
            owner.showFusion(raw?boxes:tracked,frame,raw,arrival,pose,cm,reason);
        }catch(Exception|LinkageError e){owner.fail("融合推理失败");}
    }
    void close(){
        converter.removeCallbacks(deadline);
        owner.flow.close();
        owner.detector.engine.close();
        worker.post(()->{
            if(stereo!=null)stereo.close();
            for(Mat mat:pair)mat.release();
        });
    }
}
