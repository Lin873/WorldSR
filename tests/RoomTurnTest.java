package org.worldsr;

import java.util.List;

/** Diagnostic replay, not a phone benchmark. Use exact poses and the
 * intersection of each camera ray with a 2.5 m square room's walls.
 * No detector, monocular prediction, pose drift or tracking resets. */
public class RoomTurnTest {
    private static final int W=113,H=85;
    private static final double HALF=1.25;

    static List<DepthMap.Surface> observe(SurfelMap pool,int degrees){
        DepthCamera cam=DepthTest.shot(0,130,Math.toRadians(degrees));
        float[] depth=new float[W*H],rays=new float[W*H*5];
        byte[] color=new byte[256*256*4];
        for(int row=0;row<H;row++)for(int x=0;x<W;x++){
            int k=x+W*row;
            float u=(x+.5f)/W,v=(row+.5f)/H;
            WireMap.V ray=cam.ray(u,v);
            depth[k]=(float)(HALF/Math.max(Math.abs(ray.x),Math.abs(ray.z)));
            rays[5*k]=(float)ray.x;
            rays[5*k+1]=(float)ray.y;
            rays[5*k+2]=(float)ray.z;
            rays[5*k+3]=u;
            rays[5*k+4]=v;
            int o=4*((int)(v*256)*256+(int)(u*256));
            for(int ch=0;ch<3;ch++)color[o+ch]=(byte)(Math.abs(ray.x)>Math.abs(ray.z)?200:48);
            color[o+3]=-1;
        }
        return pool.integrate(cam,depth,rays,color,W,H,new boolean[W*H]);
    }

    static void turn(int step){
        SurfelMap pool=new SurfelMap();
        // Three frontal observations establish stable points before turning.
        for(int i=-2;i<=90/step;i++){
            int degrees=Math.max(0,i*step);
            List<DepthMap.Surface> layers=observe(pool,degrees);
            if(i<0)continue;
            int centre=0,stable=0;
            for(DepthMap.Surface layer:layers)for(short id:layer.points){
                float[] v=layer.vertices;
                if(Math.abs(v[id*5+2]-HALF)<.015&&Math.abs(v[id*5])<.90){
                    centre++;
                    if(layer.confirmed.get(id))stable++;
                }
            }
            assert pool.size()<=SurfelMap.LIMIT&&layers.size()<=SurfelMap.CHARTS;
            assert i!=0||centre>9000&&stable==centre;
            if(degrees%15==0)System.out.printf(
                    "step %d turn %d centre=%d stable=%d pool=%d charts=%d expired=%d budget=%d small=%d replaced=%d%n",
                    step,degrees,centre,stable,pool.size(),layers.size(),pool.expiredPoints,
                    pool.capacityPoints,pool.fragmentPoints,pool.replacedPoints);
        }
    }
    public static void main(String[] args){
        for(int step:new int[]{90,15,6,3})turn(step);
    }
}
