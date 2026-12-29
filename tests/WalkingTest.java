package org.worldsr;

import java.util.*;

public class WalkingTest {
    private static void sample(Motion m,long ms,double yaw,double pitch){
        float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
        float up=(float)Math.cos(pitch),down=(float)Math.sin(pitch);
        m.rotation(ms,new float[]{c,s*down,-s*up,-s,c*down,-c*up,0,up,down});
    }
    private static void close(double a,double b){
        assert Math.abs(a-b)<.001:a+" vs "+b;
    }
    private static List<Target> observation(Pose p,float x,float z){
        Target chair=new Target(61,.4f,.3f,.6f,.65f,.98f,.45f);
        chair.x=p.right(x,z);chair.z=p.forward(x,z);
        chair.bearing=chair.x/chair.z;
        return Collections.singletonList(chair);
    }
    public static void main(String[] args){
        Motion m=new Motion();
        for(int i=0;i<=3000;i+=20){
            sample(m,i,Math.PI*i/3000.,.7*Math.sin(.002*i));
            close(m.at(i).x,0);close(m.at(i).z,0);
        }
        close(m.at(2890).yaw,Math.PI*2890/3000.);
        sample(m,3020,Math.PI+.03,.4);
        close(Math.abs(m.at(3010).yaw),Math.PI-.015);
        sample(m,3040,1,1.56);
        close(m.at(3040).yaw,m.at(3020).yaw);
        assert !m.at(4000).oriented;
        testImu();
        testMap();
        Tracker tracker=new Tracker();
        Pose start=new Pose(0,0,0,.23f,0,true);
        for(int i=0;i<4;i++)tracker.map(observation(start,1,4),100*i,start,true);
        Pose walked=start.at(.65f,1.3f);
        Target t=tracker.map(observation(walked,1.05f,4.08f),500,walked,true).get(0);
        close(t.x,1);close(t.z,4);close(walked.local(t).z,2.7);
        Pose away=new Pose(1,2,(float)Math.PI,.3f,0,true);
        t=tracker.map(Collections.emptyList(),700,away,true).get(0);
        assert t.opacity<1&&away.local(t).z<0;
        t=tracker.map(Collections.emptyList(),12500,away,true).get(0);
        assert t.trackId==1;
        List<Target> back=tracker.map(observation(walked,1,4),12600,walked,true);
        assert back.size()==1&&back.get(0).trackId==1;
        assert tracker.map(Collections.emptyList(),16000,walked,true).isEmpty();
        Viewpoint.Follow follow=new Viewpoint.Follow();
        Viewpoint initial=follow.tick(100,start,start,.56f);
        Viewpoint moving=follow.tick(180,walked,walked,.56f);
        assert moving.actor.z>moving.camera.z&&moving.camera.z>0;
        Pose down=new Pose(0,0,0,.85f,0,true);
        Viewpoint tilted=follow.tick(280,walked,down,.56f);
        assert tilted.screenY(0,4)<initial.screenY(0,4);
        close(tilted.screenY(0,0),Viewpoint.PIVOT);
        System.out.println("Stationary pan/tilt, exposure interpolation, IMU timing, VIO loss, vertical planes, map and chase camera OK");
    }

    static void testImu(){
        ImuBuffer b=new ImuBuffer();
        for(int i=10;i<=90;i+=5){
            b.add(false,i*1000000L,i,0,9.81f);
            b.add(true,(i+2)*1000000L,0,0,.1f);
        }
        int n=b.read(30000000);
        assert n==5;
        close(b.rows[4],12);
        close(b.rows[(n-1)*7+4],32);
        assert b.read(30000000)==0;
        assert b.read(50000000)==4;
        assert b.read(90000000)==0;
        for(int i=170;i<=200;i+=5){
            b.add(false,i*1000000L,0,0,10);
            b.add(true,i*1000000L,0,0,0);
        }
        assert b.read(180000000)==-1;
    }
    static void testMap(){
        Navigation nav=new Navigation();
        Pose start=new Pose(0,0,0,0,0,true);
        double[] data=new double[10+3*36];
        data[0]=50;data[5]=1;
        for(int i=0;i<10;i++){
            data[1]=i*.05;
            assert nav.accept(data,50*i,start);
        }
        close(nav.apply(start).x,.45);
        data[0]=0;data[1]=.9;
        assert !nav.accept(data,500,start);
        data[0]=90;data[1]=1.1;
        assert !nav.accept(data,500,start);
        close(nav.apply(start).x,.45);
        data[1]=Double.NaN;
        assert !nav.accept(data,550,start);
        Boundaries room=new Boundaries();
        for(int i=0;i<36;i++){
            data[10+i*3]=(i%9)*.24;
            data[11+i*3]=2;
            data[12+i*3]=-1.1+(i/9)*.56;
        }
        for(int i=1;i<=3;i++){
            nav.x=i*.11f;
            room.observe(data,data.length,nav,1.3f,300*i);
            if(i<3)assert room.visible.isEmpty();
        }
        assert room.visible.size()==1;
        close(room.visible.get(0).z,2);
        for(int i=0;i<36;i++)data[12+3*i]=-.4;
        for(int i=0;i<5;i++)room.observe(data,data.length,nav,1.3f,23000+i*300);
        assert room.visible.isEmpty();
    }
}
