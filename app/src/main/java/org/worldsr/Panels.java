package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.Edge;
import org.worldsr.WireMap.V;

/** Local patches only. A pair of parallel lines is not evidence of a solid face. */
final class Panels {
    private static final class Patch {
        final V[] corners;
        final V centre,normal;
        final double area;
        final long seen;
        Patch(V origin,V u,V v,long now){
            corners=new V[]{origin,origin.add(u),origin.add(u).add(v),origin.add(v)};
            centre=origin.add(u.add(v).mul(.5));
            normal=u.cross(v).unit();area=u.norm()*v.norm();seen=now;
        }
        boolean similar(Patch p){
            return Math.abs(normal.dot(p.normal))>.973&&centre.distance(p.centre)<.105&&
                    Math.min(area,p.area)>.68*Math.max(area,p.area);
        }
    }
    private List<Patch> previous=Collections.emptyList(),pending=Collections.emptyList();

    private static Patch infer(Edge a,Edge b,List<Edge> edges,List<V> points,long now){
        if(Math.abs(a.axis.dot(b.axis))<.992)return null;
        double x=a.along(b.a),y=a.along(b.b);
        double lo=Math.max(0,Math.min(x,y)),hi=Math.min(a.length,Math.max(x,y));
        double width=hi-lo;
        if(width<Math.max(.19,.60*Math.max(a.length,b.length)))return null;
        V left=a.a.add(a.axis.mul(lo)),right=a.a.add(a.axis.mul(hi));
        V mid=b.a.add(b.b).mul(.5);
        V across=mid.sub(a.a).sub(a.axis.mul(a.along(mid)));
        double span=across.norm();
        if(span<.12||span>3.3||span*width>10)return null;
        V v=across.unit(),normal=a.axis.cross(v);
        double vertical=Math.abs(normal.y);
        // A staircase must not turn into a ramp. Fit either a level tread or
        // an upright face, retaining diagonals only as unfilled segments.
        if(vertical>.12&&vertical<.989)return null;
        if(vertical>=.989&&(Math.abs(across.y)>.075||Math.abs(right.y-left.y)>.085))return null;
        if(Math.abs(b.a.sub(left).dot(normal))>.067||Math.abs(b.b.sub(left).dot(normal))>.067)return null;
        int links=0;
        for(Edge e:edges){
            if(e==a||e==b)continue;
            if(Math.abs(e.axis.dot(v))>.96){
                if(e.distance(left)<.087&&e.distance(left.add(across))<.087)links|=1;
                if(e.distance(right)<.087&&e.distance(right.add(across))<.087)links|=2;
            }else if(Math.abs(e.axis.dot(a.axis))>.984){
                V delta=e.a.add(e.b).mul(.5).sub(left);
                double along=delta.dot(a.axis),gap=delta.dot(v);
                if(gap>.08&&gap<span-.08&&along>0&&along<width&&
                        e.length>width*.52&&Math.abs(delta.dot(normal))<.06)return null;
            }
        }
        if(links!=3){
            int interior=0,tiles=0;
            for(V p:points){
                V delta=p.sub(left);
                double u=delta.dot(a.axis)/width,w=delta.dot(v)/span;
                if(u<.07||u>.93||w<.1||w>.9||Math.abs(delta.dot(normal))>.052)continue;
                interior++;
                tiles|=1<<((u>.5?1:0)+(w>.5?2:0));
            }
            int needed=links==0?4:2;
            if(interior<needed||Integer.bitCount(tiles)<Math.min(needed,3))return null;
        }
        return new Patch(left,right.sub(left),across,now);
    }
    // An exposed edge plus a distributed patch of co-planar landmarks is
    // enough to recover part of a surface even if its far border is occluded.
    private static Patch supported(Edge e,List<V> points,long now){
        if(e.length<.35||points.size()<6)return null;
        List<V> offsets=new ArrayList<>();
        for(V p:points){
            double u=e.along(p);
            if(u<0||u>e.length)continue;
            V v=p.sub(e.a).sub(e.axis.mul(u));
            if(v.norm()>.07&&v.norm()<Math.min(2.3,e.length*1.65))offsets.add(p.sub(e.a));
        }
        if(offsets.size()<6)return null;
        int best=5;
        Patch chosen=null;
        for(int i=0;i<offsets.size();i+=Math.max(1,offsets.size()/20)){
            V normal=e.axis.cross(offsets.get(i)).unit();
            if(Math.abs(normal.y)>.10&&Math.abs(normal.y)<.995)continue;
            V across=normal.cross(e.axis);
            int count=0;
            double lo=10,hi=0,far=0,near=10;
            for(V d:offsets){
                if(Math.abs(normal.dot(d))>.048)continue;
                double v=across.dot(d);
                if(v<.06)continue;
                double u=e.axis.dot(d);
                lo=Math.min(lo,u);hi=Math.max(hi,u);
                near=Math.min(near,v);far=Math.max(far,v);count++;
            }
            if(count<=best||hi-lo<.28||far<.24||near>.30||near>.55*far)continue;
            int bins=0;
            for(V d:offsets){
                if(Math.abs(normal.dot(d))>.048||across.dot(d)<.06)continue;
                int u=Math.min(2,(int)(3*(e.axis.dot(d)-lo)/(hi-lo)));
                bins|=1<<(u+(across.dot(d)>.55*far?3:0));
            }
            if(Integer.bitCount(bins)<4||Integer.bitCount(bins&7)<2||Integer.bitCount(bins>>3)<2)continue;
            best=count;
            chosen=new Patch(e.a.add(e.axis.mul(lo)),e.axis.mul(hi-lo),across.mul(.85*far),now);
        }
        return chosen;
    }
    private static boolean covered(List<Patch> patches,Patch p){
        for(Patch q:patches){
            if(q.similar(p))return true;
            V d=p.centre.sub(q.centre);
            if(Math.abs(q.normal.dot(p.normal))<.98||Math.abs(d.dot(q.normal))>.07)continue;
            V u=q.corners[1].sub(q.corners[0]),v=q.corners[3].sub(q.corners[0]);
            if(Math.abs(d.dot(u))<.5*u.dot(u)&&Math.abs(d.dot(v))<.5*v.dot(v))return true;
        }
        return false;
    }
    List<V[]> build(List<Edge> edges,List<V> points,long now){
        List<Patch> accepted=new ArrayList<>();
        List<V[]> result=new ArrayList<>();
        for(int i=0;i<edges.size()&&accepted.size()<24;i++)for(int j=0;j<i&&accepted.size()<24;j++){
            Edge a=edges.get(j),b=edges.get(i);
            Patch p=infer(a,b,edges,points,now);
            if(p==null)continue;
            boolean duplicate=false;
            for(Patch other:accepted)if(other.similar(p)){duplicate=true;break;}
            if(!duplicate)accepted.add(p);
        }
        List<Patch> next=new ArrayList<>();
        for(Edge e:edges){
            if(accepted.size()>=24)break;
            Patch p=supported(e,points,now);
            if(p==null||covered(accepted,p)||covered(next,p))continue;
            next.add(p);
            // Require repeated point support. Keep the bounds stable when
            // the detector sees slightly different parts of the same face.
            for(Patch old:pending)if(p.similar(old)&&now-old.seen<=800){
                accepted.add(p);break;
            }
        }
        pending=next;
        for(Patch old:previous){
            if(now-old.seen>2000||accepted.size()>=24)continue;
            boolean keep=true;
            for(Patch p:accepted)if(p.similar(old)){keep=false;break;}
            if(keep&&!covered(accepted,old))accepted.add(old);
        }
        previous=accepted;
        for(Patch p:accepted)result.add(p.corners);
        return result;
    }
}
