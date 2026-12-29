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
    int assisted;
    boolean due(long now){return now-last>=240;}
    private static final class Point {
        int lines;
        float x,y,z;
        Point(float x,float y,float z){this.x=x;this.y=y;this.z=z;}
    }
    void observe(double[] data,int size,Navigation nav,float cameraHeight,long now){
        observe(data,size,nav,cameraHeight,now,Structure.NONE,null);
    }
    void observe(double[] data,int size,Navigation nav,float cameraHeight,long now,Structure lines,double[] intrinsics){
        if(!due(now))return;
        assisted=0;
        last=now;
        tracks.removeIf(q->now-q.seen>(q.confirmed?20000:1600));
        ArrayList<Point> points=new ArrayList<>();
        for(int i=10;i+2<size;i+=3){
            float y=cameraHeight+nav.relativeHeight(data[i+2]);
            if(y<.09||y>3.6)continue;
            float x=nav.right(data[i],data[i+1]),z=nav.forward(data[i],data[i+1]);
            if(Math.hypot(x-nav.x,z-nav.z)>=6.5)continue;
            Point p=new Point(x,y,z);
            p.lines=lines.support(data,i,intrinsics);
            if(p.lines!=0)assisted++;
            points.add(p);
        }
        for(int pass=0;pass<3&&points.size()>=9;pass++){
            Wall best=null;
            int max=0;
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
                int in=0,near=0,mask=0,repeated=0;
                for(Point p:points){
                    if(Math.abs(p.x*dz-p.z*dx-r)>.075)continue;
                    if(p.lines!=0){near++;repeated|=mask&p.lines;mask|=p.lines;}
                    float t=p.x*dx+p.z*dz;
                    low=Math.min(low,t);high=Math.max(high,t);
                    top=Math.max(top,p.y);bottom=Math.min(bottom,p.y);in++;
                }
                boolean supported=near>=4&&Integer.bitCount(repeated)>=2;
                int score=in+(supported?Math.min(near,6):0);
                if(score<=max||top<1.45||top-bottom<.94||high-low<.96||in<9)continue;
                boolean dense=in>=14&&high-low>=1.2&&top-bottom>=1.05;
                if(!dense&&!supported)continue;
                // Reject tables, lines, corners and disconnected patches.
                int occupied=0,upper=0,lower=0,across=0;
                for(Point p:points){
                    if(Math.abs(p.x*dz-p.z*dx-r)>.075)continue;
                    int bit=1<<Math.min(4,(int)(5*(p.x*dx+p.z*dz-low)/(high-low)));
                    occupied|=bit;
                    if((p.lines&repeated)!=0)across|=bit;
                    if(p.y>(top+bottom)*.5)upper|=bit;else lower|=bit;
                }
                // Two distinct edges must span separate parts of this surface.
                if(Integer.bitCount(upper&lower)<2)continue;
                if(!(dense&&occupied==31)&&!(supported&&Integer.bitCount(occupied)>=4&&
                        (across&3)!=0&&(across&24)!=0))continue;
                float t=(low+high)*.5f;
                best=new Wall(dx*t+dz*r,dz*t-dx*r,(float)Math.atan2(-dz,dx),high-low);
                max=score;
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
            // Extend overlapping observations along the plane without bridging unseen gaps.
            float c=(float)Math.cos(a.angle),s=(float)Math.sin(a.angle);
            float along=dx*c-dz*s,perp=dx*s+dz*c;
            float half=w.length*.5f*(float)Math.abs(Math.cos(d));
            float lo=Math.min(-a.length*.5f,along-half),hi=Math.max(a.length*.5f,along+half);
            float shift=(lo+hi)*.5f;
            q.wall=new Wall(a.x+c*shift+s*k*perp,a.z-s*shift+c*k*perp,
                    a.angle+k*(float)Math.atan(Math.tan(d)),hi-lo);
            q.hits++;q.seen=now;
            if(q.hits>=3&&Math.hypot(nav.x-q.fromX,nav.z-q.fromZ)>.12)q.confirmed=true;
            return;
        }
        Hypothesis q=new Hypothesis();
        q.wall=w;q.hits=1;q.seen=now;q.fromX=nav.x;q.fromZ=nav.z;
        tracks.add(q);
    }
}
