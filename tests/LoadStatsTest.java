package org.worldsr;

import java.nio.file.*;
import java.util.*;

public class LoadStatsTest {
    static void zone(Path root,int num,String name,String temperature)throws Exception{
        Path folder=Files.createDirectory(root.resolve("thermal_zone"+num));
        Files.writeString(folder.resolve("type"),name+"\n");
        Files.writeString(folder.resolve("temp"),temperature+"\n");
    }
    public static void main(String[] args)throws Exception{
        assert LoadStats.utilization(2000,1000,8)==25;
        assert LoadStats.utilization(1000,1000,8)==13;
        assert LoadStats.utilization(0,1000,8)==0;
        assert LoadStats.utilization(8100,1000,8)==100;
        assert LoadStats.utilization(1,0,8)==-1;
        assert LoadStats.utilization(-5,1000,8)==-1;
        assert LoadStats.utilization(5,1000,0)==-1;
        assert LoadStats.ticks(null)==null;
        assert LoadStats.ticks("cpu0 100 0 0 500")==null;
        assert LoadStats.ticks("cpu 100 0 0 bad")==null;
        assert Arrays.equals(LoadStats.ticks("cpu   110 10 200 630 30 12 8 0 40 0"),new long[]{340,1000});
        assert LoadStats.percent(-1).equals("—");
        assert LoadStats.percent(0).equals("0%");
        assert LoadStats.memory(384000000L).equals("384 MB");
        assert LoadStats.memory(1250000000L).equals("1.25 GB");

        Path temp=Files.createTempDirectory("worldsr-load-");
        try{
            zone(temp,0,"mtktscpu","53200");
            zone(temp,1,"SoC_max","46200");
            zone(temp,2,"cpu-big-1","56400");
            zone(temp,3,"battery","64000");
            zone(temp,4,"gpu","71000");
            zone(temp,5,"soc-skin","72000");
            zone(temp,6,"soc","2147483647");
            zone(temp,7,"cpu0","bad");
            zone(temp,8,"soc_thermal","-274000");
            LoadStats.Zones map=new LoadStats.Zones(temp.toFile());
            float soc=LoadStats.Zones.highest(map.soc);
            float cpu=LoadStats.Zones.highest(map.cpu);
            assert soc==46.2f&&cpu==56.4f;
            float na=Float.NaN;
            for(int i=0;i<4;i++){
                LoadStats s=new LoadStats(32,-1,8,360000,0,0,2,i==0?soc:na,i<2?cpu:na,i<3?34.1f:na);
                assert s.heatLabel().equals(new String[]{"SoC 温度","CPU 温度","电池温度","系统温控"}[i]);
                assert s.heatValue().equals(new String[]{"46.2 °C","56.4 °C","34.1 °C","中度"}[i]);
            }
            Files.delete(temp.resolve("thermal_zone1/temp"));
            assert Float.isNaN(LoadStats.Zones.highest(map.soc));
            assert LoadStats.WAITING.heatValue().equals("—");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(temp)){
                for(Path file:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.delete(file);
            }
        }
        System.out.println("CPU accounting, memory units, thermal source labels and restricted sensor fallback OK");
    }
}
