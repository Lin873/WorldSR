package org.worldsr;

import java.util.*;
import java.nio.ByteBuffer;
import org.worldsr.WireMap.Edge;
import org.worldsr.WireMap.V;

public class GeometryTest {
    static final Pose EYE=new Pose(0,0,0,0,0,true);
    static final double[] K={420,420,320,240,0,0,0,0,0};
    static void steady(){
        Stillness check=new Stillness();
        ByteBuffer y=ByteBuffer.allocateDirect(672*480+16);
        y.position(16);
        assert !check.matches(y,672,640,480,10,true);
        assert !check.matches(y,672,640,480,60,true);
        Tracking track=new Tracking();
        double[] raw={50,0,0,0,0,1,0,1,0,0};
        Random rng=new Random(4);
        for(int i=16;i<y.capacity();i++)y.put(i,(byte)(20+rng.nextInt(180)));
        for(int i=0;i<220;i++){
            long ms=100+i*50;
            if(i>14){raw[1]+=.005;raw[3]-=.002;}
            if(i==24)for(int p=16;p<y.capacity();p++)y.put(p,(byte)(y.get(p)+12));
            boolean stable=check.matches(y,672,640,480,ms,true);
            assert stable==(i>0);
            assert track.accept(raw,ms,EYE,stable);
        }
        assert track.stationary&&Math.abs(track.current.x)<1e-4&&Math.abs(track.current.height)<1e-4;
        assert Math.abs(track.current.right(raw[1]+2,raw[2])-2)<1e-4;
        for(int p=16;p<y.capacity()-4;p++)y.put(p,y.get(p+4));
        assert !check.matches(y,672,640,480,11100,true);
        raw[1]+=.06;
        assert track.accept(raw,11100,EYE,false);
        assert Math.abs(track.current.x-.06)<1e-4&&!track.stationary;
        assert !check.matches(y,672,640,480,11150,false);
        System.out.println("Fixed frame, brightness shift, 1.025 m artificial drift removed and 6 cm release OK");
    }
    static Target chair(float x,float z,float score){
        Target t=new Target(61,x-.095f,.28f,x+.095f,.69f,score,.5f);
        t.z=z;t.x=t.bearing*z;return t;
    }
    static void duplicates(){
        Tracker tracker=new Tracker();
        for(int i=0;i<90;i++){
            List<Target> boxes=Arrays.asList(chair(.375f,i%2==0?1:5,.93f),
                    chair(.377f,2,.85f),chair(.604f,1.7f,.82f));
            List<Target> scene=tracker.map(boxes,i*100,EYE,true,1.3f,true);
            assert scene.size()==2&&scene.get(0).trackId==1&&scene.get(1).trackId==2;
        }
        System.out.println("Same box with unstable depth and duplicate detections: two neighbours retained, two IDs");
    }
    // Pixel projections of a rectangular front face. No object detector or depth prior.
    static WireMap reconstruct(double dx,double dy,boolean anchors,boolean locked){
        Navigation nav=new Navigation();
        WireMap map=new WireMap();
        for(int t=0;t<5;t++){
            double[] a=new double[anchors?22:10];
            a[0]=25;a[1]=t*dx;a[3]=t*dy;a[5]=1;a[7]=1;
            long ms=300*(t+1);
            assert nav.accept(a,ms,EYE);
            float[] lines=new float[16];
            for(int i=0;i<4;i++){
                double x=i==0||i==3?-.62:.62,h=i<2?.45:-.61;
                float u=(float)(320+420*(x-a[1])/2.8),v=(float)(240-420*(h-a[3])/2.8);
                lines[i*4]=lines[((i+3)%4)*4+2]=u;
                lines[i*4+1]=lines[((i+3)%4)*4+3]=v;
                if(anchors){a[10+i*3]=x;a[11+i*3]=2.8;a[12+i*3]=h;}
            }
            map.observe(a,a.length,nav,1.3f,ms,new Structure(lines,5),K,locked);
            if(t<2)assert map.mesh.edges.isEmpty();
        }
        return map;
    }
    static void partialFace(){
        List<Edge> single=Collections.singletonList(new Edge(new V(-.8,.8,2),new V(.8,.8,2)));
        List<V> table=new ArrayList<>();
        for(double z:new double[]{2.14,2.48})for(double x:new double[]{-.65,-.1,.56})
            table.add(new V(x,.8,z));
        Panels panels=new Panels();
        assert panels.build(single,table,100).isEmpty();
        List<V[]> faces=panels.build(single,table,360);
        assert faces.size()==1;
        for(V p:faces.get(0))assert Math.abs(p.y-.8)<.001&&p.z<=2.48&&p.z>=2;
        assert panels.build(single,Collections.emptyList(),2600).isEmpty();
        List<V> rail=Arrays.asList(new V(-.45,.8,2.35),new V(-.2,.8,2.35),new V(0,.8,2.35),
                new V(.12,.8,2.35),new V(.36,.8,2.35),new V(.44,.8,2.35));
        assert panels.build(single,rail,2900).isEmpty()&&panels.build(single,rail,3200).isEmpty();
        System.out.println("One edge and two frames of distributed points recover partial tabletop, single rail rejected");
    }
    static void contours(){
        for(boolean anchor:new boolean[]{false,true}){
            WireMap map=reconstruct(.14,anchor?0:.12,anchor,false);
            assert map.mesh.edges.size()==4:map.mesh.edges.size();
            assert map.mesh.faces.size()==1:map.mesh.faces.size();
            for(Edge edge:map.mesh.edges){
                assert Math.abs(edge.a.z-2.8)<.002&&Math.abs(edge.b.z-2.8)<.002;
            }
        }
        assert reconstruct(0,0,true,false).mesh.edges.isEmpty();
        assert reconstruct(.14,.12,true,true).mesh.edges.isEmpty();
        assert reconstruct(.14,0,false,false).mesh.faces.isEmpty();
        List<Edge> steps=Arrays.asList(
            new Edge(new V(0,.2,2),new V(1,.2,2)),
            new Edge(new V(0,.4,2.3),new V(1,.4,2.3)),
            new Edge(new V(0,.2,2),new V(0,.4,2.3)),
            new Edge(new V(1,.2,2),new V(1,.4,2.3)));
        assert new Panels().build(steps,Collections.emptyList(),100).isEmpty();
        WireMap.Mesh sample=SampleRoom.create();
        int treads=0;
        for(V[] face:sample.faces)if(face[0].x>0&&Math.abs(face[0].y-face[2].y)<.01)treads++;
        assert treads==5:treads;
        System.out.println("2.8 m triangulation, anchored edges, stationary and degenerate views, 5 treads without ramp OK");
    }
    public static void main(String[] args){steady();duplicates();contours();partialFace();}
}
