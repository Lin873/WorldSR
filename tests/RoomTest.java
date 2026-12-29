package org.worldsr;

import java.util.*;

/** Deterministic scene and interruption cases, without an Android device. */
public class RoomTest {
    static final Pose EYE=new Pose(0,0,0,.2f,0,true);
    static final double[] K={400,400,320,240,0,0,0,0,0};
    static double[] sparse(){
        double[] raw=new double[40];
        raw[0]=14;raw[5]=raw[7]=1;
        for(int i=0;i<10;i++){
            raw[10+3*i]=(i%5-2)*.4;
            raw[11+3*i]=2.5;
            raw[12+3*i]=i<5?-.8:.7;
        }
        return raw;
    }
    static int walls(Structure lines,double[] raw){
        Navigation nav=new Navigation();
        assert nav.accept(raw,100,EYE);
        Boundaries room=new Boundaries();
        for(int i=1;i<=3;i++){
            nav.x=i*.09f;
            room.observe(raw,raw.length,nav,1.3f,i*300,lines,K);
            if(i<3)assert room.visible.isEmpty();
        }
        return room.visible.size();
    }
    private static void planes(){
        Structure lines=new Structure(new float[]{192,128,448,128,192,368,448,368},5);
        assert walls(Structure.NONE,sparse())==0;
        assert walls(lines,sparse())==1;
        assert walls(new Structure(new float[]{192,128,448,128},5),sparse())==0;
        assert walls(new Structure(new float[]{12,100,440,100,12,350,440,350},5),sparse())==0;
        double[] low=sparse();
        for(int i=0;i<10;i++)low[12+3*i]=i<5?-1.2:-.12;
        assert walls(new Structure(new float[]{192,259,448,259,192,432,448,432},5),low)==0;
        float[] p=lines.portrait(640,480,90);
        assert Math.abs(p[0]-.675)<1e-5&&Math.abs(p[1]-.30)<1e-5;
    }
    private static void loss(){
        Tracking filter=new Tracking();
        double[] r=sparse();
        for(int i=0;i<=10;i++)assert filter.accept(r,i*50,EYE,true);
        assert filter.stationary&&filter.active();
        r[1]=.028;
        assert filter.accept(r,550,EYE,true)&&filter.published().x==0;
        r[1]=.028+.055; // Real motion starts at the corrected origin.
        assert filter.accept(r,600,EYE,false)&&filter.published().x>.05;
        for(int t=650;t<950;t+=25)assert !filter.weak(t,"遮挡");
        assert !filter.active()&&filter.holding();
        assert filter.accept(r,950,EYE,false)&&filter.recovered==1&&filter.generation==0;
        assert !filter.weak(1000,"遮挡")&&filter.weak(1650,"遮挡");
        filter.restart(1650,"超时");
        filter.restart(1700,"同步");
        assert filter.holding()&&filter.published().x>.05;
        r[1]=20;r[2]=-20;
        for(int i=0;i<3;i++){
            assert filter.accept(r,2000+i*50,EYE,false);
            assert filter.holding()&&filter.published().x>.05;
        }
        assert filter.accept(r,2150,EYE,false);
        assert filter.active()&&filter.generation==1&&filter.published().x==0;
        assert filter.log().contains("新原点");
    }
    private static void support(){
        Pose pose=new Pose(.65f,1.3f,1.1f,.2f,0,true);
        Target table=new Target(66,.2f,.41f,.84f,.82f,.95f,.5f);
        Target laptop=new Target(72,.4f,.3f,.6f,.53f,.92f,.5f);
        table.trackId=1;table.yaw=1.6f;table.x=pose.worldX(0,2);table.z=pose.worldZ(0,2);
        laptop.trackId=2;laptop.x=table.x;laptop.z=table.z;
        Supports support=new Supports();
        List<Target> pair=Arrays.asList(laptop,table);
        support.place(pair,pose,1.3f,100);
        assert pose.local(laptop).baseY==.78f&&laptop.supportId==1&&table.baseY==0;
        assert Math.hypot(laptop.x-table.x,laptop.z-table.z)<.25;
        table.opacity=.4f;laptop.baseY=0;
        support.place(pair,pose,1.3f,300);
        assert laptop.baseY==.78f;
        laptop.baseY=0;support.place(pair,pose,1.3f,900);
        assert laptop.baseY==0;
        table.opacity=1;
        for(Target other:Arrays.asList(new Target(72,.4f,.65f,.6f,.86f,.95f,.5f),
                new Target(76,.85f,.38f,.98f,.51f,.95f,.5f),
                new Target(61,.41f,.3f,.58f,.50f,.95f,.5f))){
            other.x=table.x;other.z=table.z;
            support.place(Arrays.asList(table,other),pose,1.3f,950);
            assert other.baseY==0;
        }
        laptop.z=pose.worldZ(0,5);laptop.x=pose.worldX(0,5);
        support.place(pair,pose,1.3f,1050);
        assert laptop.baseY==0;
        Tracker tracker=new Tracker();
        table.x=laptop.x=0;table.z=laptop.z=2;
        List<Target> mapped=tracker.map(pair,2000,EYE,true,1.3f);
        assert mapped.get(0).baseY==.78f&&laptop.baseY==0;
        tracker.clear();
        assert tracker.map(Collections.emptyList(),2040,EYE,true).isEmpty();
    }
    public static void main(String[] args){
        planes();loss();support();
        System.out.println("Line-assisted planes, quiet hold, gap recovery, new origin and tabletop contacts OK");
    }
}
