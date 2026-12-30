package org.worldsr;

import java.util.*;

/** Ray intersections with the four walls of a 2.5 m square room. Start
 * downstream of depth calibration to isolate retention from model error. */
public class RoomTurnTest {
    private static final int W=113,H=85;
    private static final double HALF=1.25;
    static DepthMap.State observe(DepthMap map,int degrees){
        return observe(map,degrees,0,0,0,null);
    }
    static DepthMap.State observe(DepthMap map,int degrees,double yawError,double dx,double dz,byte[] texture){
        double yaw=Math.toRadians(degrees);
        DepthCamera truth=DepthTest.shot(0,130,yaw);
        DepthCamera cam=new DepthCamera(640,480,0,130,0,truth.lens.k,
                new Pose((float)dx,(float)dz,(float)(yaw+yawError),0,0,true),null,null,0);
        float[] depth=new float[W*H],rays=new float[W*H*5];
        byte[] color=texture==null?new byte[256*256*4]:texture.clone();
        if(texture==null)Arrays.fill(color,(byte)110);
        for(int row=0;row<H;row++)for(int x=0;x<W;x++){
            int k=x+W*row;
            float u=(x+.5f)/W,v=(row+.5f)/H;
            WireMap.V ray=truth.ray(u,v);
            depth[k]=(float)(HALF/Math.max(Math.abs(ray.x),Math.abs(ray.z)));
            ray=cam.ray(u,v);
            rays[5*k]=(float)ray.x;
            rays[5*k+1]=(float)ray.y;
            rays[5*k+2]=(float)ray.z;
            rays[5*k+3]=u;
            rays[5*k+4]=v;
        }
        return map.integrate(cam,depth,rays,color,W,H,new DepthScale(1,0,80,0));
    }

    // Rasterize actual triangles on the original wall, rather than counting
    // samples that may be isolated or drawn on top of each other.
    static double coverage(List<DepthMap.Surface> layers){
        final int w=92,h=64;
        BitSet covered=new BitSet(w*h);
        for(DepthMap.Surface layer:layers){
            float[] v=layer.vertices;
            short[] t=layer.triangles;
            for(int a=0;a<t.length;a+=3){
                int p=5*t[a],q=5*t[a+1],r=5*t[a+2];
                if(Math.abs(v[p+2]-HALF)>.035||Math.abs(v[q+2]-HALF)>.035||Math.abs(v[r+2]-HALF)>.035)continue;
                double x=v[p],y=v[p+1],ax=v[q]-x,ay=v[q+1]-y,bx=v[r]-x,by=v[r+1]-y;
                double det=ax*by-ay*bx;
                if(Math.abs(det)<1e-9)continue;
                int x0=(int)Math.floor((x+Math.min(0,Math.min(ax,bx))+.87)*w/1.74);
                int x1=(int)Math.ceil((x+Math.max(0,Math.max(ax,bx))+.87)*w/1.74);
                int y0=(int)Math.floor((y+Math.min(0,Math.min(ay,by))-.69)*h/1.22);
                int y1=(int)Math.ceil((y+Math.max(0,Math.max(ay,by))-.69)*h/1.22);
                for(int j=Math.max(0,y0);j<Math.min(y1,h);j++)for(int i=Math.max(0,x0);i<Math.min(x1,w);i++){
                    double u=(i+.5)*1.74/w-.87-x,vv=(j+.5)*1.22/h+.69-y;
                    double s=(u*by-vv*bx)/det,b=(ax*vv-ay*u)/det;
                    if(s>=0&&b>=0&&s+b<=1)covered.set(j*w+i);
                }
            }
        }
        return 100.*covered.cardinality()/(w*h);
    }
    static void check(DepthMap map,DepthMap.State state){
        assert state.localCount<=SurfelMap.CHARTS&&state.patches.size()<=DepthMap.LIMIT;
        assert map.room.size()<=RoomMap.KEYS&&map.room.points<=RoomMap.LIMIT;
        assert state.localPoints==map.surfels.size()&&state.localPoints<=SurfelMap.LIMIT;
        assert state.points==state.localPoints+map.room.visible;
        assert map.room.visible<=map.room.points;
    }
    static void turn(int step)throws Exception{
        DepthMap map=new DepthMap();
        DepthMap.State state=null;
        for(int i=-2;i<=(step==3?360:90)/step;i++){
            int degrees=Math.max(0,i*step);
            state=observe(map,degrees);
            check(map,state);
            if(i<0||degrees%45!=0)continue;
            double pct=coverage(state.patches);
            System.out.printf("step %d turn %d local %.1f%% combined %.1f%% keys %d retained %d visible %d planes %d%n",
                    step,degrees,coverage(state.patches.subList(0,state.localCount)),pct,
                    map.room.size(),map.room.points,map.room.visible,map.room.planes());
            assert pct>=90:pct;
            if(i==0||degrees==360)assert state.points-state.localPoints<map.room.points;
            if(step==3&&degrees==270)DepthTest.stored(state);
        }
        if(step==90){
            for(int i=0;i<155;i++)state=observe(map,180);
            check(map,state);
            assert coverage(state.patches.subList(0,state.localCount))==0;
            assert coverage(state.patches)>99&&map.surfels.archivedPoints>0;
            assert coverage(map.room.merge(Collections.emptyList(),DepthTest.shot(0,130,0)))>99;
        }
    }
    private static DepthMap.Surface wall(float x,float d,int rows,int tint){
        DepthCamera camera=new DepthCamera(640,480,0,130,0,DepthTest.shot(0,130,0).lens.k,
                Pose.HOME.at(x,0),null,null,0);
        float[] xyz=new float[W*H*5],depth=new float[W*H];
        byte[] rgba=new byte[256*256*4];
        Arrays.fill(rgba,(byte)tint);
        boolean[] keep=new boolean[W*H];
        BitSet stable=new BitSet();
        for(int i=0;i<W*rows;i++){
            float u=(i%W+.5f)/W,v=(i/W+.5f)/H;
            WireMap.V p=camera.lens.eye.add(camera.ray(u,v).mul(d));
            xyz[i*5]=(float)p.x;xyz[i*5+1]=(float)p.y;xyz[i*5+2]=(float)p.z;
            xyz[i*5+3]=u;xyz[i*5+4]=v;
            depth[i]=d;keep[i]=true;stable.set(i);
        }
        return new DepthMap.Surface(camera,depth,rgba,xyz,keep,W,H,stable);
    }
    private static void admission(){
        RoomMap room=new RoomMap();
        for(int rows:new int[]{30,H}){
            room.clear();
            for(int i=0;i<30;i++){
                DepthMap.Surface s=wall(i*4,1.25f,rows,64);
                room.merge(Collections.singletonList(s),s.camera);
                assert room.points<=RoomMap.LIMIT&&room.size()<=RoomMap.KEYS;
                assert room.points==room.size()*W*rows;
            }
            assert room.size()==Math.min(RoomMap.KEYS,RoomMap.LIMIT/(W*rows));
            assert room.evictions==30-room.size();
        }
        room.clear();
        DepthMap.Surface original=wall(0,1.25f,H,128),near=wall(0,.65f,H,12),far=wall(0,2,H,225);
        room.merge(Collections.singletonList(original),original.camera);
        for(int i=0;i<6;i++)room.merge(Collections.singletonList(near),near.camera);
        assert room.visible==W*H&&room.changes==0;
        for(int i=0;i<2;i++)room.merge(Collections.singletonList(far),far.camera);
        assert room.points==W*H;
        room.merge(Collections.singletonList(near),near.camera);
        for(int i=0;i<3;i++)room.merge(Collections.singletonList(far),far.camera);
        assert room.points==0&&room.changes==W*H;
        System.out.println("Room key and point limits, foreground protection and repeated free space OK");
    }
    public static void main(String[] args)throws Exception{
        admission();
        for(int step:new int[]{90,15,6,3})turn(step);
    }
}
