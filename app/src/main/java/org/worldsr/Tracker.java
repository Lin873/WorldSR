package org.worldsr;

import java.util.*;

final class Tracker {
    static final float ENTER=.42f, KEEP=.30f;
    static final long HOLD=650;
    private final List<Track> tracks=new ArrayList<>();
    private int next=1;
    private static class Track {
        Target last;
        long seen;
        boolean confirmed,used;
        float direction,depth;
        Track(Target a,long now,int number){
            a.trackId=number;
            last=a; seen=now;
            direction=a.bearing; depth=a.z;
            confirmed=a.score>=.72f;
        }
        double cost(Target a){
            if(used||a.id!=last.id)return Double.POSITIVE_INFINITY;
            double lateral=Math.abs(a.bearing-last.bearing);
            double vertical=Math.abs(a.elevation-last.elevation);
            double size=Math.abs(Math.log(Math.max(.01,a.b-a.t)/Math.max(.01,last.b-last.t)));
            return Math.hypot(lateral,vertical*.75)+.05*size;
        }
        void accept(Target a,long now){
            float dt=Math.min(180,Math.max(1,now-seen));
            float delta=a.bearing-direction;
            float relative=(a.z-depth)/depth;
            // Slow below the noise floor, catch up on intentional movement.
            if(Math.abs(delta)>.005f)
                direction+=delta*(1-Math.exp(-dt/(Math.abs(delta)>.035?82:260)));
            boolean clipped=a.t<.015f||a.b>.985f;
            if(Math.abs(relative)>.025 && !(clipped && relative>0)){
                float limited=Math.max(-.28f,Math.min(.28f,relative));
                depth+=depth*limited*(1-Math.exp(-dt/(Math.abs(relative)>.14?205:480)));
            }
            a.trackId=last.trackId;
            a.z=depth; a.x=direction*depth;
            last=a; seen=now; used=true; confirmed=true;
        }
    }
    List<Target> update(List<Target> detections,long now){
        tracks.removeIf(q->now-q.seen>(q.confirmed?HOLD:300));
        for(Track q:tracks)q.used=false;
        List<Target> pending=new ArrayList<>(detections);
        pending.removeIf(a->a.score<KEEP);
        // Globally nearest available pair first. One observation per track.
        while(!pending.isEmpty()){
            double best=.235;
            Track match=null;
            Target candidate=null;
            for(Target a:pending)for(Track q:tracks){
                double d=q.cost(a);
                if(d<best){best=d;match=q;candidate=a;}
            }
            if(match==null)break;
            match.accept(candidate,now);
            pending.remove(candidate);
        }
        for(Target a:pending)if(a.score>=ENTER)tracks.add(new Track(a,now,next++));
        List<Target> result=new ArrayList<>();
        for(Track q:tracks)if(q.confirmed){
            long age=now-q.seen;
            float alpha=age==0?1:Math.min(.76f,(HOLD-age)/480f);
            if(alpha>0)result.add(q.last.snapshot(alpha));
        }
        return result;
    }
}
