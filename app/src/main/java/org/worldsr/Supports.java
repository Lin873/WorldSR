package org.worldsr;

import java.util.*;

/** Place small objects on a visible table using the contact ray from the
 * lower edge of the box. Operates on render snapshots, never on detector input. */
final class Supports {
    static final float TABLE=.78f, WIDTH=1.45f, DEPTH=.86f;
    private static class Contact {
        int table;
        long seen;
        float x,z;
    }
    private final Map<Integer,Contact> cache=new HashMap<>();
    void clear(){cache.clear();}
    static boolean small(int id){
        return id==43||id==45||id==46||id==50||id==72||id==73||id==74||id==75||id==76||id==83;
    }
    private static float clamp(float v,float radius){return Math.max(-radius,Math.min(radius,v));}
    void place(List<Target> objects,Pose eye,float height,long now){
        cache.values().removeIf(c->now-c.seen>650);
        for(Target item:objects){
            if(!small(item.id))continue;
            Contact old=cache.get(item.trackId);
            Target best=null,previous=null;
            double cost=Double.POSITIVE_INFINITY;
            float dx=0,dz=0;
            for(Target table:objects){
                if(table.id!=66)continue;
                if(old!=null&&old.table==table.trackId)previous=table;
                if(item.opacity<1||table.opacity<1)continue;
                float cx=(item.l+item.r)*.5f,h=table.b-table.t;
                if(h<.045||cx<table.l||cx>table.r||item.b<table.t-.12*h||
                        item.b>table.t+.57*h||item.r-item.l>table.r-table.l||item.b>=.99f)continue;
                float depth=eye.forward(table.x,table.z);
                if(depth<=.2f)continue;
                float distance=eye.forward(item.x,item.z);
                if(distance<.1f||Math.abs(distance-depth)>(item.stereo?.60f:Math.max(.94f,.62f*depth)))continue;
                // The ray is ill-conditioned near the horizon. Keep measured
                // stereo range when available, otherwise prefer a plane hit.
                float pitch=Float.isFinite(eye.pitch)?eye.pitch:0;
                double down=pitch+Math.atan((item.b-.5f)/item.focal);
                if(!item.stereo&&eye.oriented&&height>TABLE+.05&&down>.09&&down<1.42){
                    float hit=(float)((height-TABLE)/Math.tan(down));
                    if(Math.abs(hit-depth)>Math.max(1.1,.7*depth))continue;
                    distance=hit;
                }
                float x=eye.worldX(item.bearing*distance,distance)-table.x;
                float z=eye.worldZ(item.bearing*distance,distance)-table.z;
                double score=Math.hypot(x,z)-(table==previous?.15:0);
                if(score>=cost)continue;
                float c=(float)Math.cos(table.yaw),s=(float)Math.sin(table.yaw);
                float margin=item.id==72||item.id==75?.238f:.15f;
                dx=clamp(c*x-s*z,WIDTH/2-margin);
                dz=clamp(s*x+c*z,DEPTH/2-margin);
                best=table;cost=score;
            }
            if(best!=null){
                float gain=best==previous?.25f:1;
                if(old==null){old=new Contact();cache.put(item.trackId,old);}
                old.x+=gain*(dx-old.x);old.z+=gain*(dz-old.z);
                old.seen=now;old.table=best.trackId;
            }else if(previous!=null&&(previous.opacity<1||item.opacity<1||now-old.seen<250)){
                best=previous;
            }else continue;
            float c=(float)Math.cos(best.yaw),s=(float)Math.sin(best.yaw);
            item.x=best.x+c*old.x+s*old.z;
            item.z=best.z-s*old.x+c*old.z;
            item.baseY=TABLE;item.supportId=best.trackId;
        }
    }
}
