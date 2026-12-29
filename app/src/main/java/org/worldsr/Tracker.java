package org.worldsr;

import java.util.*;

final class Tracker {
    static final float ENTER=.42f, KEEP=.30f;
    static final long HOLD=650;
    private final List<Track> tracks=new ArrayList<>();
    private int next=1;
    private boolean oriented;
    synchronized void rotate(int number){
        for(Track q:tracks)if(q.last.trackId==number){
            q.facing=wrap(q.facing+Math.PI/4);
            q.confidence=0;
        }
    }
    static float wrap(double angle){
        return (float)Math.atan2(Math.sin(angle),Math.cos(angle));
    }
    static boolean furniture(int id){
        return id==61||id==62||id==63||id==64||id==66||id==69||id==71||id==81;
    }
    private static class Track {
        Target last;
        long seen;
        boolean confirmed,used,turnedAway;
        float direction,depth,heading;
        int hits=1;
        // Relative horizontal world coordinates. No translation estimate is available.
        float facing,anchorX,anchorZ,confidence;
        long anchorTime;
        void motion(Target a,float yaw,long now){
            float x=(float)(a.x*Math.cos(yaw)+a.z*Math.sin(yaw));
            float z=(float)(a.z*Math.cos(yaw)-a.x*Math.sin(yaw));
            if(hits==1)facing=wrap(yaw+Math.PI); // unknown pose, initially toward observer
            if(a.id!=0 && a.id!=1 && a.id!=2 && a.id!=3 && a.id!=5 && a.id!=7)return;
            long elapsed=now-anchorTime;
            if(hits>1 && elapsed<240)return;
            if(hits>1 && elapsed<=650 && now-seen<400){
                float dx=x-anchorX,dz=z-anchorZ;
                double travel=Math.hypot(dx,dz);
                if(travel>Math.max(.115,.045*depth) && travel<elapsed*.018){
                    float error=wrap(Math.atan2(dx,dz)-facing);
                    facing=wrap(facing+error*(1-Math.exp(-elapsed/245.0)));
                    confidence=Math.min(1,confidence+.34f);
                }else confidence*=.55f;
            }else confidence=0;
            anchorX=x;anchorZ=z;anchorTime=now;
        }
        Track(Target a,long now,int number,float yaw){
            heading=yaw;
            a.trackId=number;
            last=a; seen=now;
            direction=a.bearing; depth=a.z;
            motion(a,yaw,now);
            confirmed=a.score>=.72f;
        }
        double cost(Target a,float yaw,long now){
            if(used||a.id!=last.id)return Double.POSITIVE_INFINITY;
            double lateral=Math.abs(wrap(yaw+Math.atan(a.bearing)-heading-Math.atan(last.bearing)));
            if(now-seen>HOLD && (lateral>.14 || Math.abs(a.z-depth)>.48*depth))return Double.POSITIVE_INFINITY;
            double vertical=Math.abs(a.elevation-last.elevation);
            double size=Math.abs(Math.log(Math.max(.01,a.b-a.t)/Math.max(.01,last.b-last.t)));
            return Math.hypot(lateral,vertical*.75)+.05*size;
        }
        void accept(Target a,long now,float yaw){
            float turned=wrap(heading+Math.atan(direction)-yaw);
            float predicted=(float)Math.tan(turned);
            depth*=Math.max(.7f,Math.min(1.4f,Math.sqrt((1+direction*direction)/(1+predicted*predicted))));
            direction=predicted;
            heading=yaw;
            turnedAway=false;
            hits++;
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
            motion(a,yaw,now);
            last=a; seen=now; used=true; confirmed=true;
        }
    }
    List<Target> update(List<Target> detections,long now){
        return update(detections,now,Float.NaN);
    }
    private long lifetime(Track q){
        if(!q.confirmed)return 300;
        return oriented && furniture(q.last.id) && q.hits>=3 && q.turnedAway?6000:HOLD;
    }
    synchronized List<Target> update(List<Target> detections,long now,float rotation){
        if(oriented!=Float.isFinite(rotation)){
            tracks.clear();
            oriented=Float.isFinite(rotation);
        }
        float yaw=oriented?rotation:0;
        for(Track q:tracks){
            q.used=false;
            // Extend only when the phone actually turns away. A missed detection
            // in the middle of the image must not linger for six seconds.
            float offset=wrap(q.heading+Math.atan(q.last.bearing)-yaw);
            if(now-q.seen<HOLD && Math.abs(offset)>.32 &&
                    Math.abs(wrap(q.heading-yaw))>.09)q.turnedAway=true;
        }
        tracks.removeIf(q->now-q.seen>=lifetime(q));
        List<Target> pending=new ArrayList<>(detections);
        pending.removeIf(a->a.score<KEEP);
        // Globally nearest available pair first. One observation per track.
        while(!pending.isEmpty()){
            double best=.235;
            Track match=null;
            Target candidate=null;
            for(Target a:pending)for(Track q:tracks){
                double d=q.cost(a,yaw,now);
                if(d<best){best=d;match=q;candidate=a;}
            }
            if(match==null)break;
            match.accept(candidate,now,yaw);
            pending.remove(candidate);
        }
        for(Target a:pending)if(a.score>=ENTER)tracks.add(new Track(a,now,next++,yaw));
        List<Target> result=new ArrayList<>();
        for(Track q:tracks)if(q.confirmed){
            long age=now-q.seen;
            long ttl=lifetime(q);
            float alpha=age==0?1:Math.min(.72f,(ttl-age)/(float)ttl);
            Target out=q.last.snapshot(alpha);
            double delta=q.heading-yaw;
            out.x=(float)(q.last.x*Math.cos(delta)+q.last.z*Math.sin(delta));
            out.z=(float)(q.last.z*Math.cos(delta)-q.last.x*Math.sin(delta));
            out.yaw=wrap(q.facing-yaw);
            out.confidence=q.confidence*alpha;
            result.add(out);
        }
        return result;
    }
}
