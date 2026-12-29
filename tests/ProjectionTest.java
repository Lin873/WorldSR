package org.worldsr;

import java.util.*;

public class ProjectionTest {
    static Target chair(float center,float score){
        return new Target(61,center-.1f,.2f,center+.1f,.5f,score,.7f);
    }
    static Target observed(float pitch,float height){
        // Independent forward projection of chair at 2.5 m, camera at 1.3 m.
        float top=(float)(.5+.7*Math.tan(Math.atan((1.3-height)/2.5)-pitch));
        float bottom=(float)(.5+.7*Math.tan(Math.atan(1.3/2.5)-pitch));
        return new Target(61,.4f,top,.6f,bottom,1,.7f);
    }
    static List<Target> frame(Tracker tracker,long ms,Target... boxes){
        return tracker.update(Arrays.asList(boxes),ms);
    }
    public static void main(String[] args){
        assert Target.names.length==90 && Target.names[61].equals("椅子");
        Target center=chair(.5f,1);
        assert center.x==0 && Math.abs(center.z-2.1)<.001;
        Tracker stable=new Tracker();
        for(int degrees=0;degrees<=40;degrees+=5){
            float pitch=(float)Math.toRadians(degrees);
            Target a=observed(pitch,.9f);
            a.project(pitch,1.3f);
            assert Math.abs(a.z-2.5)<.001;
            List<Target> visible=frame(stable,degrees*20,a);
            assert visible.size()==1 && visible.get(0).trackId==1;
        }
        Target shortChair=observed(.3f,.7f);
        float oldError=Math.abs(shortChair.z-2.5f);
        shortChair.project(.3f,1.3f);
        assert Math.abs(shortChair.z-2.5)<oldError;
        Tracker t=new Tracker();
        assert frame(t,0,chair(.5f,.33f)).isEmpty();
        assert frame(t,100,chair(.5f,.5f)).isEmpty();
        Target a=frame(t,200,chair(.5f,.38f)).get(0);
        Target b=frame(t,300,chair(.503f,.34f)).get(0);
        assert b.trackId==a.trackId && Math.abs(b.x)<.001;
        Target faded=frame(t,600).get(0);
        assert faded.opacity<1 && faded.opacity>0;
        assert frame(t,700,chair(.54f,.5f)).get(0).trackId==a.trackId;
        assert frame(t,1400).isEmpty();
        assert frame(t,1500,chair(.54f,1)).get(0).trackId!=a.trackId;
        Tracker pair=new Tracker();
        frame(pair,0,chair(.36f,1),chair(.64f,1));
        List<Target> two=frame(pair,100,chair(.62f,1),chair(.39f,1));
        assert two.size()==2 && two.get(0).x<0 && two.get(1).x>0;
        assert two.get(0).trackId!=two.get(1).trackId;
        Tracker memory=new Tracker();
        for(int i=0;i<3;i++)memory.update(Collections.singletonList(chair(.5f,1)),100*i,0);
        Target left=memory.update(Collections.emptyList(),350,(float)Math.PI/2).get(0);
        assert left.x<-2 && Math.abs(left.z)<.001 && left.opacity<1;
        Target behind=memory.update(Collections.emptyList(),2000,(float)Math.PI).get(0);
        assert behind.z<-2 && behind.trackId==left.trackId;
        List<Target> again=memory.update(Collections.singletonList(chair(.5f,1)),2500,0);
        assert again.size()==1 && again.get(0).trackId==left.trackId && again.get(0).opacity==1;
        memory.update(Collections.emptyList(),2700,-1);
        assert memory.update(Collections.emptyList(),8500,-1).isEmpty();
        assert Math.abs(Tracker.wrap(Math.toRadians(359))-Math.toRadians(-1))<.00001;
        for(int id:new int[]{0,61}){
            Tracker fixed=new Tracker();
            for(int i=0;i<3;i++)fixed.update(Collections.singletonList(
                    new Target(id,.4f,.2f,.6f,.5f,1,.7f)),100*i,0);
            float yaw=id==0?1:0;
            fixed.update(Collections.emptyList(),400,yaw);
            assert fixed.update(Collections.emptyList(),1000,yaw).isEmpty();
        }
        System.out.println("Yaw, reacquisition, wraparound and memory expiry OK");
        System.out.println("Pitch, range fusion, jitter, dropout, expiry and association OK");
    }
}
