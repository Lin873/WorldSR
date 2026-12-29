package org.worldsr;

import java.util.*;

public class WalkingTest {
    private static void sample(Motion m,long ms,double yaw,double pitch,double accel){
        float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
        float up=(float)Math.cos(pitch),down=(float)Math.sin(pitch);
        m.rotation(ms,new float[]{c,s*down,-s*up,-s,c*down,-c*up,0,up,down});
        m.acceleration(ms,0,up*(float)accel,down*(float)accel);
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
        Pose p=null;
        for(int i=0;i<=3000;i+=20){
            sample(m,i,Math.PI*i/3000.,.7*Math.sin(.002*i),9.81+.18*Math.sin(.03*i));
            p=m.advance(m.at(i),i,new float[]{.02f,0},.65f);
        }
        close(m.count,0);close(p.x,0);close(p.z,0);
        close(m.at(2890).yaw,Math.PI*2890/3000.);
        sample(m,3020,Math.PI+.03,.4,9.81);
        close(Math.abs(m.at(3010).yaw),Math.PI-.015);
        sample(m,3040,1,1.56,9.81);
        close(m.at(3040).yaw,m.at(3020).yaw);
        assert !m.at(4000).oriented;
        m=new Motion();
        for(int i=0;i<5700;i+=20){
            double yaw=Math.PI*.5*Math.max(0,Math.min(1,(i-2500)/600.));
            double wave=i>=500&&i<2500||i>=3100&&i<5100?1.7*Math.sin(2*Math.PI*i/500.):0;
            sample(m,i,yaw,.35,9.81+wave);
            if(i%100==0)p=m.advance(m.at(i),i,null,.65f);
        }
        assert m.count==8:m.count;
        close(p.x,2.6);close(p.z,2.6);
        m=new Motion();
        for(int i=0;i<=1000;i+=20){
            sample(m,i,0,0,9.81+(i>=500?1.6*Math.sin(2*Math.PI*i/500.):0));
            if(i%100==0)p=m.advance(m.at(i),i,i>500?new float[]{-.11f,0}:null,.65f);
        }
        assert m.count==1&&m.visual;
        for(int i=1020;i<=1600;i+=20){
            sample(m,i,0,0,9.81+1.6*Math.sin(2*Math.PI*i/500.));
            if(i%100==0)m.advance(m.at(i),i,new float[]{0,0},.65f);
        }
        assert m.count==1:"stationary camera bump";
        close(p.x,-.65);close(p.z,0);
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
        System.out.println("Stationary pan/tilt, exposure interpolation, 8-step L route, sidestep, map and chase camera OK");
    }
}
