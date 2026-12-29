package org.worldsr;

import java.util.*;

/** One map per camera session. Track coordinates and facing are always in world space. */
final class Tracker {
    static final float ENTER=.42f, KEEP=.30f;
    static final long HOLD=650;
    private final List<Track> tracks=new ArrayList<>();
    private int next=1;
    private final Supports supports=new Supports();
    synchronized void clear(){tracks.clear();supports.clear();}
    synchronized void rotate(int number){
        for(Track q:tracks)if(q.number==number){
            q.facing=wrap(q.facing+Math.PI/4);
            q.confidence=0;
        }
    }
    static float wrap(double angle){
        return (float)Math.atan2(Math.sin(angle),Math.cos(angle));
    }
    static boolean furniture(int id){
        return id==14||id==32||id==61||id==62||id==63||id==64||id==66||id==69||id==71||id==81;
    }
    private static float overlap(Target a,Target b){
        float width=Math.max(0,Math.min(a.r,b.r)-Math.max(a.l,b.l));
        float height=Math.max(0,Math.min(a.b,b.b)-Math.max(a.t,b.t));
        float area=width*height,union=(a.r-a.l)*(a.b-a.t)+(b.r-b.l)*(b.b-b.t)-area;
        return union>0?area/union:0;
    }
    private static class Track {
        final int number;
        Target last;
        long seen,lastOutside;
        boolean confirmed,used,turnedAway;
        float x,z,heading;
        int hits=1;
        float facing,anchorX,anchorZ,confidence;
        long anchorTime;
        void motion(long now){
            int id=last.id;
            if(id!=0&&id!=1&&id!=2&&id!=3&&id!=5&&id!=7)return;
            long elapsed=now-anchorTime;
            if(hits>1 && elapsed<240)return;
            if(hits>1 && elapsed<=650 && now-seen<400){
                float dx=x-anchorX,dz=z-anchorZ;
                double travel=Math.hypot(dx,dz);
                if(travel>Math.max(.115,.045*last.z) && travel<elapsed*.018){
                    float error=wrap(Math.atan2(dx,dz)-facing);
                    facing=wrap(facing+error*(1-Math.exp(-elapsed/245.0)));
                    confidence=Math.min(1,confidence+.34f);
                }else confidence*=.55f;
            }else confidence=0;
            anchorX=x;anchorZ=z;anchorTime=now;
        }
        Track(Target a,long now,int number,Pose pose){
            this.number=number;
            heading=pose.yaw;facing=wrap(heading+Math.PI);
            x=pose.worldX(a.x,a.z);z=pose.worldZ(a.x,a.z);
            last=a;seen=lastOutside=now;motion(now);
            confirmed=a.score>=.72f;
        }
        double cost(Target a,Pose pose,long now,boolean locked){
            if(used||a.id!=last.id)return Double.POSITIVE_INFINITY;
            if(locked&&now-seen<600&&Math.abs(wrap(heading-pose.yaw))<.045){
                float iou=overlap(last,a);
                if(iou>.55)return -.5*iou;
                if(iou<.08&&furniture(a.id))return Double.POSITIVE_INFINITY;
            }
            float right=pose.right(x,z),forward=pose.forward(x,z);
            double lateral=Math.abs(wrap(Math.atan2(right,forward)-Math.atan(a.bearing)));
            double range=Math.max(.45,Math.hypot(right,forward));
            double distance=Math.hypot(a.x-right,a.z-forward);
            if(now-seen>HOLD && (lateral>.26 || distance>Math.max(.85,.5*range)))
                return Double.POSITIVE_INFINITY;
            // A step is discrete. Permit a small angular mismatch at short range,
            // but use metric separation to disambiguate nearby chairs.
            double vertical=Math.abs(a.elevation-last.elevation);
            double size=Math.abs(Math.log(Math.max(.01,a.b-a.t)/Math.max(.01,last.b-last.t)));
            return lateral*Math.min(1,.52*range)+.2*vertical+.03*size+.09*distance/range;
        }
        void accept(Target a,long now,Pose pose,boolean locked){
            float dx=pose.worldX(a.x,a.z)-x,dz=pose.worldZ(a.x,a.z)-z;
            float dt=Math.min(180,Math.max(1,now-seen));
            double distance=Math.hypot(dx,dz);
            boolean clipped=a.t<.015f||a.b>.985f;
            boolean fixed=furniture(a.id)&&pose.oriented&&(hits>=3||locked&&overlap(last,a)>.55f);
            if(fixed){
                // Keep a stable footprint. Corrections are deliberately slow and
                // bounded, especially when the user walks or dips the phone.
                if(!(locked&&overlap(last,a)>.55)&&!clipped&&distance>Math.max(.16,.06*a.z)){
                    double gain=Math.min(1-Math.exp(-dt/(a.stereo?1300.:2800.)),.034/distance);
                    x+=gain*dx;z+=gain*dz;
                }
            }else{
                float side=dx*pose.cos-dz*pose.sin,depth=dx*pose.sin+dz*pose.cos;
                float scale=Math.max(.4f,a.z);
                side=Math.abs(side)<.005f*scale?0:side*(float)(1-Math.exp(-dt/90.));
                depth=clipped&&depth>0?0:depth*(float)(1-Math.exp(-dt/235.));
                x+=side*pose.cos+depth*pose.sin;
                z+=depth*pose.cos-side*pose.sin;
            }
            heading=pose.yaw;turnedAway=false;
            hits++;last=a;motion(now);seen=lastOutside=now;used=true;confirmed=true;
        }
        long lifetime(Pose pose,long now,boolean mapping){
            if(!confirmed)return 300;
            if(!furniture(last.id)||hits<3)return HOLD;
            float forward=pose.forward(x,z),right=pose.right(x,z);
            double offset=Math.abs(Math.atan2(right,forward));
            if(mapping){
                // Only count misses while the target should be observable. Limit
                // memory even for off-screen objects to contain dead-reckoning drift.
                double vertical=last.elevation-pose.pitch;
                if(forward<.35 || Math.abs(right)*last.focal>.32*forward ||
                        Math.abs(vertical)>Math.atan(.43/last.focal))lastOutside=now;
                return Math.min(30000,Math.max(2000,lastOutside-seen+1600));
            }
            if(now-seen<HOLD && offset>.32&&Math.abs(wrap(heading-pose.yaw))>.09)turnedAway=true;
            return pose.oriented&&turnedAway?6000:HOLD;
        }
    }
    List<Target> update(List<Target> detections,long now){
        return update(detections,now,Float.NaN);
    }
    List<Target> update(List<Target> detections,long now,float rotation){
        boolean valid=Float.isFinite(rotation);
        Pose pose=new Pose(0,0,valid?rotation:0,0,0,valid);
        List<Target> result=new ArrayList<>();
        for(Target t:map(detections,now,pose,false))result.add(pose.local(t));
        return result;
    }
    synchronized List<Target> map(List<Target> detections,long now,Pose pose,boolean mapping){
        return map(detections,now,pose,mapping,1.30f);
    }
    synchronized List<Target> map(List<Target> detections,long now,Pose pose,boolean mapping,float height){
        return map(detections,now,pose,mapping,height,false);
    }
    synchronized List<Target> map(List<Target> detections,long now,Pose pose,boolean mapping,float height,boolean locked){
        for(Track q:tracks)q.used=false;
        tracks.removeIf(q->now-q.seen>=q.lifetime(pose,now,mapping));
        List<Target> pending=new ArrayList<>(detections);
        pending.removeIf(a->a.score<KEEP);
        // Suppress only near-identical same-class boxes. Keep adjacent objects.
        for(int i=0;i<pending.size();i++)for(int j=pending.size()-1;j>i;j--){
            Target a=pending.get(i),b=pending.get(j);
            if(a.id==b.id&&overlap(a,b)>.83f){
                if(b.score>a.score)pending.set(i,b);
                pending.remove(j);
            }
        }
        while(!pending.isEmpty()){
            double best=.235;
            Track match=null;
            Target candidate=null;
            for(Target a:pending)for(Track q:tracks){
                double d=q.cost(a,pose,now,locked);
                if(d<best){best=d;match=q;candidate=a;}
            }
            if(match==null)break;
            match.accept(candidate,now,pose,locked);
            pending.remove(candidate);
        }
        for(Target a:pending)if(a.score>=ENTER)tracks.add(new Track(a,now,next++,pose));
        if(tracks.size()>80){
            tracks.sort((a,b)->Long.compare(b.seen,a.seen));
            tracks.subList(80,tracks.size()).clear();
        }
        List<Target> result=new ArrayList<>();
        for(Track q:tracks)if(q.confirmed){
            long age=now-q.seen;
            long ttl=q.lifetime(pose,now,mapping);
            float alpha=age==0?1:Math.min(.62f,(ttl-age)/(float)Math.min(ttl,800));
            Target out=q.last.snapshot(alpha);
            out.trackId=q.number;out.x=q.x;out.z=q.z;
            out.yaw=q.facing;out.confidence=q.confidence*alpha;
            result.add(out);
        }
        supports.place(result,pose,height,now);
        return result;
    }
}
