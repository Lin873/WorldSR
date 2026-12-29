package org.worldsr;

import java.util.*;

/** Sparse, class-independent reconstruction. All geometry is in the same
 * metre frame as the actor, with Y up. No unscaled screen-space extrusion. */
final class WireMap {
    static final class V {
        final double x,y,z;
        V(double x,double y,double z){this.x=x;this.y=y;this.z=z;}
        V add(V v){return new V(x+v.x,y+v.y,z+v.z);}
        V sub(V v){return new V(x-v.x,y-v.y,z-v.z);}
        V mul(double t){return new V(x*t,y*t,z*t);}
        double dot(V v){return x*v.x+y*v.y+z*v.z;}
        V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
        double norm(){return Math.sqrt(dot(this));}
        V unit(){return mul(1/Math.max(1e-10,norm()));}
        double distance(V v){return sub(v).norm();}
    }
    static final class Edge {
        final V a,b,axis;
        final double length;
        Edge(V a,V b){this.a=a;this.b=b;axis=b.sub(a).unit();length=a.distance(b);}
        double along(V p){return p.sub(a).dot(axis);}
        double distance(V p){
            return a.add(axis.mul(Math.max(0,Math.min(length,along(p))))).distance(p);
        }
        boolean valid(){
            return length>=.16&&length<=5.5&&Math.min(a.y,b.y)>-.12&&Math.max(a.y,b.y)<3.8;
        }
        boolean same(Edge other){
            if(Math.abs(axis.dot(other.axis))<.977)return false;
            V mid=other.a.add(other.b).mul(.5);
            if(mid.sub(a).cross(axis).norm()>.083)return false;
            double x=along(other.a),y=along(other.b);
            double common=Math.min(length,Math.max(x,y))-Math.max(0,Math.min(x,y));
            return common>.50*Math.min(length,other.length);
        }
    }
    static final class Mesh {
        static final Mesh EMPTY=new Mesh(Collections.emptyList(),Collections.emptyList());
        final List<Edge> edges;
        final List<V[]> faces;
        Mesh(List<Edge> edges,List<V[]> faces){this.edges=edges;this.faces=faces;}
    }
    static final class Camera {
        final V eye,right,down,forward;
        final double[] k;
        Camera(V eye,V right,V forward,double[] k){
            this.eye=eye;this.right=right;this.forward=forward;this.k=k;
            down=right.cross(forward).unit();
        }
        Camera(double[] a,Navigation nav,float height,double[] k){
            this.k=k;
            eye=point(a,1,nav,height);
            forward=axis(a,4,nav);
            right=axis(a,7,nav);
            // Swapping the raw world Z and Y axes reverses handedness.
            down=right.cross(forward).unit();
        }
        static V point(double[] a,int i,Navigation nav,float h){
            return new V(nav.right(a[i],a[i+1]),h+nav.relativeHeight(a[i+2]),nav.forward(a[i],a[i+1]));
        }
        static V axis(double[] a,int i,Navigation nav){
            return new V(nav.right(a[i],a[i+1])-nav.right(0,0),a[i+2],
                    nav.forward(a[i],a[i+1])-nav.forward(0,0)).unit();
        }
        V ray(double px,double py){
            double u=(px-k[2])/k[0],v=(py-k[3])/k[1],x=u,y=v;
            // Invert the same Brown-Conrady model used in Structure.support.
            for(int i=0;i<6;i++){
                double r=x*x+y*y,s=1+r*(k[4]+r*(k[5]+r*k[8]));
                if(s<.15||!Double.isFinite(s))return null;
                double dx=2*k[6]*x*y+k[7]*(r+2*x*x);
                double dy=k[6]*(r+2*y*y)+2*k[7]*x*y;
                x=(u-dx)/s;y=(v-dy)/s;
            }
            if(!(Math.abs(x)+Math.abs(y)<4))return null;
            return forward.add(right.mul(x)).add(down.mul(y)).unit();
        }
    }
    /** A pixel segment defines a plane through the optical centre. */
    private static final class Observation {
        final V eye,a,b,normal;
        final List<V> anchors=new ArrayList<>();
        boolean used;
        final long stamp;
        Observation(V eye,V a,V b,long stamp){this.stamp=stamp;this.eye=eye;this.a=a;this.b=b;normal=a.cross(b).unit();}
        V intersect(V ray,Observation other){
            double denominator=other.normal.dot(ray);
            if(Math.abs(denominator)<.021)return null;
            double t=other.normal.dot(other.eye.sub(eye))/denominator;
            return t>.30&&t<7.5?eye.add(ray.mul(t)):null;
        }
        // Angular line residual plus finite segment overlap in a local tangent chart.
        double fit(Edge edge){
            V p=edge.a.sub(eye).unit(),q=edge.b.sub(eye).unit();
            double off=Math.max(Math.abs(normal.dot(p)),Math.abs(normal.dot(q)));
            if(off>.026||p.dot(a)<.38||q.dot(a)<.38)return Double.POSITIVE_INFINITY;
            V span=b.sub(a);
            double len2=span.dot(span);
            double i=p.sub(a).dot(span)/len2,j=q.sub(a).dot(span)/len2;
            double overlap=Math.min(1,Math.max(i,j))-Math.max(0,Math.min(i,j));
            if(overlap<.48||overlap<.50*Math.abs(i-j))return Double.POSITIVE_INFINITY;
            return off+.008*(1-overlap);
        }
        // When the baseline runs along a line, the two planes coincide.
        // Widely separated VIO landmarks can still span that segment.
        Edge anchored(){
            Edge best=null;int count=1;
            for(int i=0;i<anchors.size();i++)for(int j=0;j<i;j++){
                Edge e=new Edge(anchors.get(i),anchors.get(j));
                if(!e.valid()||!Double.isFinite(fit(e)))continue;
                int in=0;
                for(V p:anchors)if(e.distance(p)<.063)in++;
                if(in>count||in==count&&best!=null&&e.length>best.length){count=in;best=e;}
            }
            return best;
        }
        Edge triangulate(Observation other){
            double cosine=Math.abs(normal.dot(other.normal));
            if(cosine>.99935||cosine<.70)return null;
            V p=intersect(a,other),q=intersect(b,other);
            if(p==null||q==null)return null;
            Edge e=new Edge(p,q);
            if(!e.valid()||!Double.isFinite(other.fit(e)))return null;
            V r=other.intersect(other.a,this),s=other.intersect(other.b,this);
            if(r==null||s==null)return null;
            double i=e.along(r),j=e.along(s);
            double lo=Math.max(0,Math.min(i,j)),hi=Math.min(e.length,Math.max(i,j));
            if(hi-lo<Math.max(.16,.63*Math.max(e.length,Math.abs(i-j))))return null;
            // Keep the shared part only, never bridge a missing line end.
            return new Edge(p.add(e.axis.mul(lo)),p.add(e.axis.mul(hi)));
        }
        int support(Edge e){
            int count=0;
            for(V p:anchors)if(e.distance(p)<.11)count++;
            return count;
        }
    }
    private static final class Track {
        Edge edge;
        V first,latest;
        long seen;
        int views;
        boolean confirmed;
        final boolean paired;
        Track(Edge e,V eye,V prior,long now){
            edge=e;first=prior==null?eye:prior;latest=eye;
            paired=prior!=null;views=prior==null?1:2;seen=now;
        }
        void observe(Observation line,long now){
            seen=now;
            if(latest.distance(line.eye)<.055||first.distance(line.eye)<.055)return;
            latest=line.eye;views++;
            int required=paired&&line.support(edge)==0?4:3;
            if(views>=required&&first.distance(latest)>.115)confirmed=true;
            Edge measured=line.anchored();
            if(measured==null||!edge.same(measured)||Math.abs(measured.length-edge.length)>.23)return;
            boolean flip=edge.axis.dot(measured.axis)<0;
            edge=new Edge(edge.a.mul(.82).add((flip?measured.b:measured.a).mul(.18)),
                    edge.b.mul(.82).add((flip?measured.a:measured.b).mul(.18)));
        }
    }
    private final List<Track> tracks=new ArrayList<>();
    private final Deque<List<Observation>> keys=new ArrayDeque<>();
    private final Panels panels=new Panels();
    Mesh mesh=Mesh.EMPTY;

    private Track propose(Observation o,long now){
        Edge lifted=o.anchored();
        if(lifted!=null)return new Track(lifted,o.eye,null,now);
        Edge best=null;
        V prior=null;
        double minimum=Double.POSITIVE_INFINITY;
        for(List<Observation> key:keys){
            double baseline=o.eye.distance(key.get(0).eye);
            if(baseline<.105||baseline>1.15)continue;
            for(Observation old:key){
                Edge candidate=o.triangulate(old);
                if(candidate==null)continue;
                int points=old.support(candidate)+o.support(candidate);
                if(points==0&&(o.anchors.size()>=2||old.anchors.size()>=2))continue;
                // Ambiguous repeated edges need depth support or consistent
                // endpoints and gravity alignment followed by a third view.
                double vertical=Math.abs(candidate.axis.y);
                if(points==0&&vertical>.12&&vertical<.99)continue;
                double angleA=o.a.sub(o.b).norm(),angleB=old.a.sub(old.b).norm();
                double score=old.fit(candidate)+o.fit(candidate)
                        +.01*Math.abs(Math.log(angleA/angleB))-.012*Math.min(3,points);
                if(score<minimum){minimum=score;prior=old.eye;best=candidate;}
            }
        }
        return best==null?null:new Track(best,o.eye,prior,now);
    }
    void observe(double[] a,int size,Navigation nav,float h,long now,Structure lines,double[] k,boolean locked){
        Camera camera=new Camera(a,nav,h,k);
        List<Observation> frame=new ArrayList<>();
        Observation[] indexed=new Observation[lines.count()];
        for(int i=0;i<indexed.length;i++){
            int j=4*i;
            V p=camera.ray(lines.xy[j],lines.xy[j+1]),q=camera.ray(lines.xy[j+2],lines.xy[j+3]);
            if(p==null||q==null||p.distance(q)<.065)continue;
            indexed[i]=new Observation(camera.eye,p,q,now);frame.add(indexed[i]);
        }
        List<V> points=new ArrayList<>();
        for(int i=10;i+2<size;i+=3){
            V p=Camera.point(a,i,nav,h);
            if(p.y<-.12||p.y>3.8||camera.eye.distance(p)>7.5)continue;
            points.add(p);
            int mask=lines.support(a,i,k);
            while(mask!=0){
                Observation o=indexed[Integer.numberOfTrailingZeros(mask)];
                if(o!=null&&o.anchors.size()<16)o.anchors.add(p);
                mask&=mask-1;
            }
        }
        while(!keys.isEmpty()&&now-keys.getFirst().get(0).stamp>3500)keys.removeFirst();
        tracks.removeIf(t->now-t.seen>(t.confirmed?12000:2200));
        // Match confirmed tracks first. A single image edge can vote only once.
        for(int pass=0;pass<2;pass++)for(Track t:tracks){
            if(t.confirmed!=(pass==0)||t.seen==now)continue;
            Observation best=null;double cost=t.paired&&!t.confirmed?.016:.024;
            for(Observation o:frame)if(!o.used){
                double score=o.fit(t.edge);
                if(score<cost){
                    if(o.anchors.size()>=3&&o.support(t.edge)==0)continue;
                    cost=score;best=o;
                }
            }
            if(best==null)continue;
            best.used=true;
            if(locked)t.seen=now;
            else t.observe(best,now);
        }
        if(!locked&&!frame.isEmpty()){
            for(Observation o:frame)if(!o.used&&tracks.size()<108){
                Track candidate=propose(o,now);
                if(candidate==null)continue;
                boolean duplicate=false;
                for(Track t:tracks)if(t.edge.same(candidate.edge)){duplicate=true;break;}
                if(!duplicate)tracks.add(candidate);
            }
            if(keys.isEmpty()||camera.eye.distance(keys.getLast().get(0).eye)>.075){
                keys.addLast(frame);
                if(keys.size()>5)keys.removeFirst();
            }
        }
        // Keep new structures discoverable during longer scans.
        tracks.sort((x,y)->Long.compare(y.seen,x.seen));
        int confirmed=0;
        for(Iterator<Track> it=tracks.iterator();it.hasNext();){
            if(it.next().confirmed&&++confirmed>64)it.remove();
        }
        List<Edge> visible=new ArrayList<>();
        for(Track t:tracks)if(t.confirmed)visible.add(t.edge);
        mesh=new Mesh(visible,panels.build(visible,points,now));
    }
}
