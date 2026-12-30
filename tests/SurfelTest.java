package org.worldsr;

import java.util.*;

// Simulate pure yaw with a fixed, front-facing small screen. Anchor points are all
// off screen. Only predictions inside its outline are perturbed, not pose or RGB.
public class SurfelTest {
    static final double[] K={440,440,320,240,0,0,0,0,0};
    static final Pose home=new Pose(0,0,0,0,0,true);
    static boolean screen(double x,double y){return Math.abs(x)<.325&&Math.abs(y)<.18;}
    static double wall(double y){return y>.26?1.3:2.2;}
    static DepthMap.State sample(DepthMap map,double degrees,double measured,double tint){
        double yaw=Math.toRadians(degrees),s=Math.sin(yaw),c=Math.cos(yaw);
        double[] raw=new double[610];
        raw[4]=s;raw[5]=c;raw[7]=c;raw[8]=-s;
        int n=10;
        for(int i=0;i<14;i++)for(int j=0;j<12;j++){
            double x=(i-6.5)*.097,y=(j-5.5)*.078;
            if(Math.abs(x)<.36&&Math.abs(y)<.22||Math.abs(y-.26)<.02)continue;
            double d=wall(y);
            raw[n++]=x*d;raw[n++]=d;raw[n++]=-y*d;
        }
        raw[0]=(n-10)/3;
        Navigation nav=new Navigation();
        nav.accept(new double[]{110,0,0,0,0,1,0,1,0,0},0,home);
        DepthCamera cam=new DepthCamera(640,480,0,130,0,K,home,nav,raw,n);
        float[] pred=new float[256*256];byte[] rgba=new byte[4*pred.length];
        for(int i=0;i<pred.length;i++){
            double a=((i%256+.5)/256-.5)*640/440,b=((i/256+.5)/256-.5)*480/440;
            double f=c-s*a,x=(c*a+s)/f,y=b/f;
            boolean inside=screen(x,y);
            double d=inside?measured:wall(y);
            pred[i]=(float)(100*f/d-10);
            int gray=(int)(inside?tint:78+34*Math.sin(x*14)*Math.cos(y*20));
            for(int ch=0;ch<3;ch++)rgba[i*4+ch]=(byte)gray;
            rgba[i*4+3]=-1;
        }
        return map.update(cam,pred,rgba,Collections.emptyList());
    }
    // Intersect the actual triangle buffers with a ray just off the centre of the display.
    static Set<Integer> intersections(DepthMap.State state,double sx,double sy){
        Set<Integer> depths=new TreeSet<>();
        for(DepthMap.Surface layer:state.patches){
            float[] p=layer.vertices;
            for(int i=0;i<layer.triangles.length;i+=3){
                int a=5*layer.triangles[i],b=5*layer.triangles[i+1],c=5*layer.triangles[i+2];
                double bx=p[b]-p[a],by=p[b+1]-p[a+1],cx=p[c]-p[a],cy=p[c+1]-p[a+1];
                double dx=sx-p[a],dy=sy-p[a+1],det=bx*cy-by*cx;
                if(Math.abs(det)<1e-10)continue;
                double u=(dx*cy-dy*cx)/det,v=(dy*bx-dx*by)/det;
                if(u>=0&&v>=0&&u+v<=1)depths.add((int)Math.round(1000*(p[a+2]+u*(p[b+2]-p[a+2])+v*(p[c+2]-p[a+2]))));
            }
        }
        return depths;
    }
    static Set<Integer> centre(DepthMap.State state){
        return intersections(state,.012,1.308);
    }
    private static void verifyScreen(DepthMap.State state,int reference){
        int multi=0,miss=0,max=0;
        for(int a=-4;a<=4;a++)for(int b=-3;b<=3;b++){
            Set<Integer> depths=intersections(state,.0017+a*.047,1.3023+b*.034);
            if(depths.size()>1)multi++;
            if(depths.isEmpty())miss++;
            for(int z:depths)max=Math.max(max,Math.abs(z-reference));
        }
        System.out.printf("Screen %d mm, 63 rays: multi=%d missing=%d max delta=%d mm%n",reference,multi,miss,max);
        assert multi==0&&miss<=3&&max<50;
    }
    // Observe parallel, non-overlapping surfaces. Repeating exactly the
    // same view should rebind points without counting them as discarded.
    private static void observe(SurfelMap pool,int wall,int samples){
        DepthCamera view=new DepthCamera(640,480,0,130,0,K,home.at(4*wall,0),null,null,0);
        int w=DepthMap.columns(view.spanU),h=DepthMap.columns(view.spanV);
        float[] depth=new float[w*h],rays=new float[w*h*5];
        for(int i=0;i<samples;i++){
            double u=(i%w+.5)/w,v=(i/w+.5)/h;
            WireMap.V ray=view.ray(u,v);
            rays[5*i]=(float)ray.x;rays[5*i+1]=(float)ray.y;rays[5*i+2]=(float)ray.z;
            rays[5*i+3]=(float)u;rays[5*i+4]=(float)v;
            depth[i]=1;
        }
        pool.integrate(view,depth,rays,new byte[256*256*4],w,h,new boolean[w*h]);
    }
    private static long removals(SurfelMap pool){
        return pool.expiredPoints+pool.capacityPoints+pool.fragmentPoints+pool.replacedPoints+pool.archivedPoints;
    }
    private static void retention(){
        SurfelMap pool=new SurfelMap();
        for(int hits=1;hits<=2;hits++){
            pool.clear();
            for(int i=0;i<hits;i++)observe(pool,0,113);
            for(int i=0;i<(hits==1?18:150);i++)observe(pool,1,113);
            assert pool.size()==226&&pool.expiredPoints==0&&pool.replacedPoints==0;
            observe(pool,1,113);
            assert pool.size()==113&&pool.expiredPoints==113;
            assert pool.capacityPoints==0&&pool.fragmentPoints==0;
        }
        pool.clear();
        observe(pool,0,31);
        assert pool.size()==0&&pool.fragmentPoints==31;
        for(int i=0;i<13;i++)observe(pool,i,32);
        assert pool.size()==12*32&&pool.capacityPoints==32;
        pool.clear();
        assert pool.integrations()==0&&pool.fragmentPoints==0&&pool.capacityPoints==0;
        for(int i=0;i<6;i++)observe(pool,i,113*85);
        assert pool.size()==5*113*85&&pool.capacityPoints==113*85;
        assert pool.expiredPoints==0;
        System.out.println("Retention: expiry at 19/151, small chart, 13th chart and point budget OK");
    }
    public static void main(String[] args){
        retention();
        for(double[] measurements:new double[][]{{1,.84,.68},{.68,.84,1},{1,1,1}}){
            DepthMap map=new DepthMap();
            DepthMap.State state=null;
            for(int i=0;i<3;i++){
                state=sample(map,(i-1)*4,measurements[i],215);
                assert state.scale!=null&&state.scale.hits>60;
                assert state.localPoints==map.surfels.size();
                assert centre(state).size()==1;
            }
            verifyScreen(state,(int)(1000*measurements[0]));
        }
        DepthMap map=new DepthMap();
        DepthMap.State first=sample(map,-4,1,215);
        DepthMap.State flicker=sample(map,0,.62,32);
        assert centre(flicker).equals(Collections.singleton(1000));
        assert map.surfels.conflicts>100;
        DepthMap.State restored=sample(map,4,1,215);
        verifyScreen(restored,1000);

        // A genuinely new foreground must become visible on corroboration;
        // behind it the older surface can still be seen from another angle.
        sample(map,0,.62,32);
        DepthMap.State near=sample(map,0,.62,32);
        System.out.println("Confirmed foreground and background: "+centre(near)+" mm");
        assert map.surfels.confirmed>100;
        assert centre(near).equals(new TreeSet<>(Arrays.asList(620,1000)));
        DepthMap.State far=sample(map,0,1,215);
        assert centre(far).equals(Collections.singleton(1000));
        verifyScreen(far,1000);
        assert centre(first).equals(Collections.singleton(1000));
        assert centre(near).size()==2; // previously published immutable snapshot

        long totalAdded=map.surfels.size(),removed=removals(map.surfels);
        // Continuous turning exercises chart eviction and recycled identifiers.
        for(int i=0;i<65;i++){
            int frames=map.surfels.integrations();
            DepthMap.State next=sample(map,i*13,1,215);
            if(frames!=map.surfels.integrations())totalAdded+=map.surfels.added;
            assert next.localPoints==totalAdded-(removals(map.surfels)-removed);
            assert next.localPoints==map.surfels.size();
            assert next.points>5000&&next.localPoints<=SurfelMap.LIMIT;
            assert next.localCount<=SurfelMap.CHARTS;
            assert next.points==next.localPoints+map.room.visible&&next.patches.size()<=DepthMap.LIMIT;
        }
        System.out.println("Occlusion, map bounds and snapshot isolation OK");
    }
}
