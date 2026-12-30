package org.worldsr;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.concurrent.*;
import org.tensorflow.lite.Interpreter;

/** One outstanding inference, zero queued camera frames. Coordinates and
 * masks must come from the same exposure as the pixels. */
final class DepthWorker {
    interface Listener {void result(DepthCamera camera,DepthMap.State state,String label,String info);}
    private final Context app;
    private final PowerManager power;
    private final Listener listener;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private DepthMap map;
    private final int[] rgb=new int[320*320];
    private final float[] prediction=new float[256*256];
    private final ByteBuffer input=buffer(prediction.length*12),output=buffer(prediction.length*4);
    private Interpreter engine;
    private volatile boolean busy,failed;
    private boolean closed;
    private volatile long next;
    private long previous;
    DepthWorker(Context context,Listener listener){
        app=context.getApplicationContext();power=app.getSystemService(PowerManager.class);this.listener=listener;
    }
    private static ByteBuffer buffer(int bytes){return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());}
    private Interpreter open()throws IOException{
        try(AssetFileDescriptor fd=app.getAssets().openFd("midas.tflite");
            FileInputStream stream=new FileInputStream(fd.getFileDescriptor())){
            MappedByteBuffer data=stream.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    fd.getStartOffset(),fd.getDeclaredLength());
            return new Interpreter(data,new Interpreter.Options().setNumThreads(2).setUseXNNPACK(true));
        }
    }
    boolean ready(long now){return !busy&&!failed&&now>=next;}
    synchronized void offer(DepthCamera camera,int[] pixels,List<Target> boxes,long capture){
        if(closed||!ready(capture))return;
        busy=true;
        System.arraycopy(pixels,0,rgb,0,rgb.length);
        List<Target> masks=new ArrayList<>(boxes);
        worker.execute(()->{
            long start=SystemClock.elapsedRealtime();
            int thermal=0;
            try{
                thermal=power.getCurrentThermalStatus();
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                if(thermal>=PowerManager.THERMAL_STATUS_SEVERE){
                    listener.result(camera,null,"温度高 · 暂停深度","温控等级 "+thermal+" · 冷却后自动恢复");
                    return;
                }
                if(engine==null)engine=open();
                if(map==null)map=new DepthMap();
                byte[] rgba=DepthMap.prepare(rgb,camera,input.asFloatBuffer());
                input.rewind();output.clear();
                long begin=SystemClock.elapsedRealtime();
                engine.run(input,output);
                long end=SystemClock.elapsedRealtime();
                output.rewind();output.asFloatBuffer().get(prediction);
                DepthMap.State state=map.update(camera,prediction,rgba,masks);
                long done=SystemClock.elapsedRealtime();
                String rate=previous==0||done-previous>2500?"预热":String.format(Locale.US,"%.1f Hz",1000./Math.max(1,done-previous));
                previous=done;
                String fit=state.scale==null||state.scale.hits==0?"无可靠尺度":
                        String.format(Locale.US,"内点 %d / %d  ·  平均相对残差 %.1f%%",
                                state.scale.hits,state.anchors,state.scale.residual*100);
                String details="MiDaS 256 × 256  ·  CPU 双线程\n推理 "+(end-begin)+" ms  ·  建图 "+(done-end)+
                        " ms\n取帧至建图 "+(done-capture)+" ms  ·  "+rate+"\n"+fit+"\n"+
                        "立面校正 "+map.planePoints+" 点  ·  视角复用 "+map.alignedPoints+" 点\n"+
                        state.points+" 点  ·  "+state.faces+" 面  ·  温控等级 "+thermal;
                if(state.scale!=null&&state.scale.hits>0){
                    int filled=0,rejected=0;
                    for(DepthMap.Surface patch:state.patches){
                        filled+=patch.splats.length/SurfaceRepair.STRIDE;rejected+=patch.removed;
                    }
                    details+="\n补缝面元 "+filled+"  ·  隐藏孤立三角形 "+rejected;
                    SurfelMap pool=map.surfels;
                    details+="\n稳定表面点 "+pool.stable+"  ·  匹配 "+pool.matched+
                            "  ·  新增 "+pool.added+"\n深度冲突 "+pool.conflicts+"  ·  确认变化 "+pool.confirmed;
                }
                listener.result(camera,state,state.status()+"  ·  "+rate,details);
            }catch(Exception|LinkageError|OutOfMemoryError e){
                failed=true;
                Log.e("WorldSR","Depth disabled",e);
                listener.result(camera,DepthMap.State.EMPTY,"深度不可用 · 回退 SR",e.getClass().getSimpleName());
            }finally{
                long now=SystemClock.elapsedRealtime();
                long gap=thermal>=PowerManager.THERMAL_STATUS_SEVERE?2000:
                        thermal>=PowerManager.THERMAL_STATUS_MODERATE?600:180;
                // The camera already samples only on recognition frames.
                // Avoid another 25% wait on long inferences when cool.
                long rest=thermal>=PowerManager.THERMAL_STATUS_LIGHT?Math.min(300,(now-start)/4):0;
                next=Math.max(start+gap,now+rest);
                busy=false;
            }
        });
    }
    synchronized void close(){
        closed=true;
        worker.execute(()->{if(engine!=null)engine.close();});
        worker.shutdown();
    }
}
