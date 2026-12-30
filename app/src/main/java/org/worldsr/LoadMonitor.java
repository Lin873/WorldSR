package org.worldsr;

import android.app.ActivityManager;
import android.content.*;
import android.os.*;
import android.os.Process;
import java.io.File;
import java.util.concurrent.*;

/** Foreground only. Never sample PSS or sensor files on a render/camera thread. */
final class LoadMonitor {
    interface Listener {void update(LoadStats stats);}
    private final Context app;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private ScheduledExecutorService active;
    LoadMonitor(Context context,Listener listener){
        app=context.getApplicationContext();
        this.listener=listener;
    }
    void running(boolean enabled){
        if(enabled==(active!=null))return;
        if(!enabled){
            active.shutdownNow();
            active=null;
            listener.update(LoadStats.WAITING);
            return;
        }
        ScheduledExecutorService session=Executors.newSingleThreadScheduledExecutor();
        active=session;
        Sampler source=new Sampler();
        session.scheduleWithFixedDelay(()->{
            LoadStats sample=source.read();
            main.post(()->{if(active==session)listener.update(sample);});
        },0,1,TimeUnit.SECONDS);
    }

    private final class Sampler {
        private final File proc=new File("/proc/stat");
        private LoadStats.Zones zones;
        private boolean queryCpu=true,queryTicks=true;
        private long lastTime=-1,lastCpu,pss,available,total;
        private long[] previous;
        private int ticks,cores,thermal;
        private float soc,processor,battery;

        private float chipCpu(){
            if(queryCpu){
                try{
                    HardwarePropertiesManager hw=app.getSystemService(HardwarePropertiesManager.class);
                    float peak=Float.NaN;
                    if(hw!=null){
                        float[] temps=hw.getDeviceTemperatures(HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU,
                                HardwarePropertiesManager.TEMPERATURE_CURRENT);
                        for(float t:temps)if(t>=1&&t<=130&&(Float.isNaN(peak)||t>peak))peak=t;
                    }
                    if(Float.isFinite(peak))return peak;
                }catch(RuntimeException denied){/* Normally restricted to privileged callers. */}
                queryCpu=false;
            }
            return LoadStats.Zones.highest(zones.cpu);
        }
        private float batteryTemperature(){
            try{
                Intent i=app.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if(i!=null&&i.hasExtra(BatteryManager.EXTRA_TEMPERATURE)){
                    int t=i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
                    if(t>=-300&&t<=900)return t/10f;
                }
            }catch(RuntimeException ignored){}
            return Float.NaN;
        }
        private void slow(){
            if(zones==null)zones=new LoadStats.Zones(new File("/sys/class/thermal"));
            soc=LoadStats.Zones.highest(zones.soc);
            processor=chipCpu();
            battery=batteryTemperature();
            try{pss=Debug.getPss();}catch(RuntimeException unavailable){pss=0;}
            try{
                ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
                app.getSystemService(ActivityManager.class).getMemoryInfo(info);
                available=info.availMem;total=info.totalMem;
            }catch(RuntimeException unavailable){available=total=0;}
            try{thermal=app.getSystemService(PowerManager.class).getCurrentThermalStatus();}
            catch(RuntimeException unavailable){thermal=-1;}
        }
        LoadStats read(){
            long now=SystemClock.uptimeMillis(),cpu=Process.getElapsedCpuTime();
            int n=Runtime.getRuntime().availableProcessors();
            int load=lastTime<0||cores!=n?-1:LoadStats.utilization(cpu-lastCpu,now-lastTime,n);
            lastTime=now;lastCpu=cpu;cores=n;
            int system=-1;
            if(queryTicks){
                long[] t=LoadStats.ticks(LoadStats.line(proc));
                if(t==null)queryTicks=false;
                else if(previous!=null)system=LoadStats.utilization(t[0]-previous[0],t[1]-previous[1],1);
                previous=t;
            }
            if(ticks++%3==0)slow();
            return new LoadStats(load,system,n,pss,available,total,thermal,soc,processor,battery);
        }
    }
}
