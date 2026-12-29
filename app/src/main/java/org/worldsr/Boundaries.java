package org.worldsr;

import java.util.*;

/** Conservative vertical surface candidates, not semantic walls. All points
 * come from the current VIO window. Never complete a room across unseen space. */
final class Boundaries {
    static final class Wall {
        final float x,z,angle,length;
        Wall(float x,float z,float angle,float length){
            this.x=x;this.z=z;this.angle=angle;this.length=length;
        }
    }
    private static final class Hypothesis {
        Wall wall;
        long seen;
        int hits;
        float fromX,fromZ;
        boolean confirmed;
    }
    private final ArrayList<Hypothesis> tracks=new ArrayList<>();
    private final Random random=new Random(504);
    private long last;
    List<Wall> visible=Collections.emptyList();
    private static final class Point {
        float x,y,z;
        Point(float x,float y,float z){this.x=x;this.y=y;this.z=z;}
    }
    void observe(double[] data,int size,Navigation nav,float cameraHeight,long now){
        if(now-last<240)return;
        last=now;
        tracks.removeIf(q->now-q.seen>(q.confirmed?20000:1600));
        ArrayList<Point> points=new ArrayList<>();
        for(int i=10;i+2<size;i+=3){
            float y=cameraHeight+nav.relativeHeight(data[i+2]);
            if(y<.09||y>3.6)continue;
            float x=nav.right(data[i],data[i+1]),z=nav.forward(data[i],data[i+1]);
            if(Math.hypot(x-nav.x,z-nav.z)<6.5)points.add(new Point(x,y,z));
        }
        for(int pass=0;pass<3&&points.size()>=14;pass++){
            Wall best=null;
            int max=13;
            for(int trial=0;trial<90;trial++){
                Point a=points.get(random.nextInt(points.size())),b=points.get(random.nextInt(points.size()));
                float dx=b.x-a.x,dz=b.z-a.z;
                double norm=Math.hypot(dx,dz);
                if(norm<.65)continue;
                dx/=norm;dz/=norm;
                if(dx<0){dx=-dx;dz=-dz;}
                float r=a.x*dz-a.z*dx;
                if(Math.abs(nav.x*dz-nav.z*dx-r)<.35)continue;
                float low=99,high=-99,top=-99,bottom=99;
                int in=0;
                for(Point p:points){
                    if(Math.abs(p.x*dz-p.z*dx-r)>.075)continue;
                    float t=p.x*dx+p.z*dz;
                    low=Math.min(low,t);high=Math.max(high,t);
                    top=Math.max(top,p.y);bottom=Math.min(bottom,p.y);in++;
                }
                if(in<=max||high-low<1.2||top-bottom<1.05||top<1.45)continue;
                // Reject tables, lines, corners and disconnected patches.
                int occupied=0,upper=0,lower=0;
                for(Point p:points){
                    if(Math.abs(p.x*dz-p.z*dx-r)>.075)continue;
                    int bit=1<<Math.min(4,(int)(5*(p.x*dx+p.z*dz-low)/(high-low)));
                    occupied|=bit;
                    if(p.y>(top+bottom)*.5)upper|=bit;else lower|=bit;
                }
                if(occupied!=31||Integer.bitCount(upper&lower)<2)continue;
                float t=(low+high)*.5f;
                best=new Wall(dx*t+dz*r,dz*t-dx*r,(float)Math.atan2(-dz,dx),high-low);
                max=in;
            }
            if(best==null)break;
            merge(best,nav,now);
            Wall w=best;
            float c=(float)Math.cos(w.angle),s=(float)Math.sin(w.angle);
            points.removeIf(p->Math.abs((p.x-w.x)*s+(p.z-w.z)*c)<.11);
        }
        List<Wall> out=new ArrayList<>();
        for(Hypothesis q:tracks)if(q.confirmed)out.add(q.wall);
        visible=out;
    }
    private void merge(Wall w,Navigation nav,long now){
        for(Hypothesis q:tracks){
            Wall a=q.wall;
            float dx=w.x-a.x,dz=w.z-a.z;
            double d=w.angle-a.angle;
            if(q.seen==now||Math.abs(Math.sin(d))>.12||
                    Math.abs(dx*Math.sin(a.angle)+dz*Math.cos(a.angle))>.16||
                    Math.hypot(dx,dz)>.45*(a.length+w.length))continue;
            float k=.22f;
            q.wall=new Wall(a.x+k*dx,a.z+k*dz,a.angle+k*(float)Math.atan(Math.tan(d)),
                    a.length+k*(w.length-a.length));
            q.hits++;q.seen=now;
            if(q.hits>=3&&Math.hypot(nav.x-q.fromX,nav.z-q.fromZ)>.12)q.confirmed=true;
            return;
        }
        Hypothesis q=new Hypothesis();
        q.wall=w;q.hits=1;q.seen=now;q.fromX=nav.x;q.fromZ=nav.z;
        tracks.add(q);
    }
}
