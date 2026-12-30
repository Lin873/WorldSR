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
        // The same switch must work during warmup, after a surface is
        // available, and when a new map is pending. The local walker is separate from detections.
        for(boolean mapped:new boolean[]{false,true}){
            for(int i=0;i<Target.names.length;i++){
                assert !Target.Models.select(true,false).draws(i,mapped);
                assert Target.Models.select(true,true).draws(i,mapped);
                for(boolean preference:new boolean[]{false,true})
                    assert Target.Models.select(false,preference).draws(i,mapped)==(!mapped||i==0);
            }
        }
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
        Tracker turns=new Tracker();
        Target base=turns.update(Collections.singletonList(chair(.5f,1)),0,0).get(0);
        turns.rotate(base.trackId);
        Target manual=turns.update(Collections.emptyList(),100,.2f).get(0);
        assert Math.abs(Tracker.wrap(manual.yaw-base.yaw+.2-Math.PI/4))<.0001;
        assert manual.confidence==0;
        Tracker moving=new Tracker();
        Target pedestrian=null;
        for(int i=0;i<=12;i++){
            float x=.27f+i*.04f;
            pedestrian=frame(moving,i*100,new Target(0,x-.05f,.15f,x+.05f,.7f,1,.7f)).get(0);
        }
        assert Math.abs(pedestrian.yaw-Math.PI/2)<.15 && pedestrian.confidence>.55;
        Tracker still=new Tracker();
        for(int i=0;i<12;i++){
            float yaw=i*.025f;
            Target person=new Target(0,.43f,.1f,.57f,.55f,1,.7f);
            person.bearing=(float)-Math.tan(yaw);
            person.z=2*(float)Math.cos(yaw);person.x=person.bearing*person.z;
            Target view=still.update(Collections.singletonList(person),i*100,yaw).get(0);
            assert view.confidence==0;
            assert Math.abs(Tracker.wrap(view.yaw+yaw-Math.PI))<.001;
        }
        FrameStats stats=new FrameStats();
        for(int i=1;i<=25;i++){
            stats.record(0,i*50000000L,i*50);
            stats.record(1,i*50000000L+3200000,i*50+7);
        }
        assert Math.abs(stats.gap-3.2)<1e-5;
        assert stats.fps[0]==20 && stats.fps[1]==20;
        FrameStats delayed=new FrameStats();
        delayed.record(0,100000000L,1);
        delayed.record(0,133000000L,2);
        delayed.record(1,134000000L,3);
        delayed.record(0,166000000L,4);
        assert delayed.gap==1;
        System.out.println("Manual yaw, moving target, stationary turn, timestamp pairing and FPS OK");
        System.out.println("Yaw, reacquisition, wraparound and memory expiry OK");
        System.out.println("Pitch, range fusion, jitter, dropout, expiry and association OK");
    }
}
