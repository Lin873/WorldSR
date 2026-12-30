package org.worldsr;

import java.io.*;
import java.util.*;

/** One immutable sample. Unknown measurements stay distinct from measured zero. */
final class LoadStats {
    static final LoadStats WAITING=new LoadStats(-1,-1,0,0,0,0,-1,Float.NaN,Float.NaN,Float.NaN);
    private static final String[] LEVEL={"正常","轻度","中度","严重","危急","紧急","关机"};
    final int cpu,systemCpu,cores,level;
    final long pssKb,available,total;
    final float soc,processor,battery;
    LoadStats(int cpu,int systemCpu,int cores,long pssKb,long available,long total,int level,
              float soc,float processor,float battery){
        this.cpu=cpu;this.systemCpu=systemCpu;this.cores=cores;this.pssKb=pssKb;
        this.available=available;this.total=total;this.level=level;
        this.soc=soc;this.processor=processor;this.battery=battery;
    }
    String status(){return level>=0&&level<LEVEL.length?LEVEL[level]:"—";}
    static String percent(int value){return value<0?"—":value+"%";}
    static String temperature(float t){return Float.isFinite(t)?String.format(Locale.US,"%.1f °C",t):"—";}
    static String memory(long bytes){
        if(bytes<=0)return "—";
        return bytes>=1000000000L?String.format(Locale.US,"%.2f GB",bytes/1e9):
                Math.round(bytes/1e6)+" MB";
    }
    String heatLabel(){
        return Float.isFinite(soc)?"SoC 温度":Float.isFinite(processor)?"CPU 温度":
                Float.isFinite(battery)?"电池温度":"系统温控";
    }
    String heatValue(){
        return Float.isFinite(soc)?temperature(soc):Float.isFinite(processor)?temperature(processor):
                Float.isFinite(battery)?temperature(battery):status();
    }

    static int utilization(long busy,long elapsed,int cores){
        if(elapsed<=0||busy<0||cores<=0)return -1;
        return (int)Math.round(Math.min(100d,busy*100d/elapsed/cores));
    }

    // Linux proc/stat: guest time is already included in user time.
    static long[] ticks(String line){
        if(line==null)return null;
        String[] fields=line.trim().split("\\s+");
        if(fields.length<5||!fields[0].equals("cpu"))return null;
        long total=0,idle=0;
        try{
            for(int i=1;i<=8&&i<fields.length;i++){
                long n=Long.parseLong(fields[i]);
                if(n<0)return null;
                total+=n;
                if(i==4||i==5)idle+=n;
            }
        }catch(NumberFormatException e){return null;}
        return new long[]{total-idle,total};
    }

    static String line(File file){
        try(BufferedReader in=new BufferedReader(new FileReader(file),256)){
            return in.readLine();
        }catch(IOException|SecurityException unavailable){return null;}
    }

    // Only named SoC/CPU sensors are eligible. Never infer a chip temperature
    // from an anonymous zone, the skin, the GPU, or the battery.
    static final class Zones {
        final List<File> soc=new ArrayList<>(),cpu=new ArrayList<>();
        Zones(File root){
            File[] files;
            try{files=root.listFiles();}catch(SecurityException denied){return;}
            if(files==null)return;
            for(File zone:files){
                if(!zone.getName().matches("thermal_zone[0-9]+"))continue;
                String type=line(new File(zone,"type"));
                if(type==null)continue;
                String name=type.trim().toLowerCase(Locale.ROOT).replace('_','-');
                File temp=new File(zone,"temp");
                if(name.matches("soc(-?(max|temp|thermal|tsens|hotspot|[0-9]++))*"))soc.add(temp);
                else if(name.matches("(mtktscpu|cpu)(-?(big|little|mid|prime|cluster|max|temp|thermal|[0-9]++))*"))cpu.add(temp);
            }
        }
        static float highest(List<File> files){
            float hottest=Float.NaN;
            for(File f:files){
                String value=line(f);
                if(value==null)continue;
                try{
                    // The thermal class ABI expresses temp in millidegrees C.
                    float t=Integer.parseInt(value.trim())/1000f;
                    if(t>=1&&t<=130&&(Float.isNaN(hottest)||t>hottest))hottest=t;
                }catch(NumberFormatException ignored){}
            }
            return hottest;
        }
    }
}
