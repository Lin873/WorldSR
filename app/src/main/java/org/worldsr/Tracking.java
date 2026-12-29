package org.worldsr;

import java.util.ArrayDeque;

/** Hold the published pose through short gaps. A fresh native session must
 * establish its own origin before replacing the frozen scene atomically. */
final class Tracking {
    Navigation current=new Navigation();
    private Navigation held;
    private long weakSince=-1,quietSince=-1,lastGood=-1,lastEvent;
    private final ArrayDeque<String> events=new ArrayDeque<>();
    int generation,rebuilds,recovered;
    boolean stationary;
    Navigation published(){return held==null?current:held;}
    boolean holding(){return held!=null||current.tracking&&weakSince>=0;}
    boolean active(){return current.tracking&&!holding();}
    boolean rebuilding(){return held!=null;}
    private void record(long now,String reason){
        if(events.size()==5)events.removeFirst();
        events.addLast((lastEvent==0?"":"+ "+(now-lastEvent)+" ms   ")+reason);
        lastEvent=now;
    }
    String log(){
        return "地图 "+(generation+1)+"   短时恢复 "+recovered+"   重建 "+rebuilds+
                (events.isEmpty()?"":"\n"+String.join("\n",events));
    }
    void restart(long now,String reason){
        if(current.tracking)held=current;
        if(held!=null)rebuilds++;
        record(now,reason+" · 自动初始化");
        current=new Navigation();
        weakSince=quietSince=lastGood=-1;
        stationary=false;
    }
    boolean weak(long now,String reason){
        quietSince=-1;stationary=false;
        if(weakSince<0){
            weakSince=now;
            if(current.tracking)record(now,reason);
        }
        return now-weakSince>=650;
    }
    boolean accept(double[] raw,long now,Pose attitude,boolean quiet){
        if(!quiet||lastGood<0||now-lastGood>180)quietSince=-1;
        else if(quietSince<0)quietSince=now;
        stationary=quietSince>=0&&now-quietSince>=340&&current.tracking;
        if(!current.accept(raw,now,attitude,stationary))return false;
        if(weakSince>=0&&current.tracking){
            recovered++;record(now,"恢复原图");
        }
        weakSince=-1;lastGood=now;
        if(current.tracking&&held!=null){
            held=null;generation++;record(now,"新原点");
        }
        return true;
    }
}
