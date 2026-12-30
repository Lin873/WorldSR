package org.worldsr;

import java.util.*;

public class RoomLoopTest {
    private static byte[] pattern(int kind){
        byte[] photo=new byte[256*256*4];
        Random rng=new Random(9193);
        for(int i=0;i<65536;i++){
            int v=kind==0?rng.nextInt(256):kind==1?120:(((i/4)^(i/1024))&1)*200;
            Arrays.fill(photo,4*i,4*i+3,(byte)v);
            photo[4*i+3]=-1;
        }
        return photo;
    }
    private static DepthMap.State visit(DepthMap map,byte[] photo,double x,double z,double yaw){
        return RoomTurnTest.observe(map,0,yaw,x,z,photo);
    }
    static void test(int kind){
        DepthMap map=new DepthMap();
        byte[] photo=pattern(kind);
        for(int i=0;i<4;i++)visit(map,photo,0,0,0);
        for(int i=0;i<10;i++)RoomTurnTest.observe(map,180);
        double dx=.06,dz=.035,yaw=.028;
        RoomLoop loop=map.room.loop;
        DepthMap.State before=visit(map,photo,dx,dz,yaw);
        assert loop.closures==0;
        float[] vertices=before.patches.get(0).vertices.clone();
        DepthMap.State state=visit(map,photo,dx,dz,yaw);
        assert Arrays.equals(vertices,before.patches.get(0).vertices);
        Pose corrected=state.correction.pose(new Pose((float)dx,(float)dz,(float)yaw,0,0,true));
        System.out.printf("texture %d closures=%d inliers=%d residual %.4f m %.3f deg%n",kind,
                loop.closures,loop.inliers,Math.hypot(corrected.x,corrected.z),Math.toDegrees(corrected.yaw));
        if(kind==0){
            assert loop.closures==1&&loop.inliers>=12;
            assert Math.hypot(corrected.x,corrected.z)<.01&&Math.abs(corrected.yaw)<.009;
            for(int i=0;i<4;i++)state=visit(map,photo,dx,dz,yaw);
            assert loop.closures==1;
            assert RoomTurnTest.coverage(state.patches)>97;
            int front=0;
            for(int z:SurfelTest.centre(state))if(z>0)front++;
            assert front==1:SurfelTest.centre(state);
            map.room.clear();
            assert loop.closures==0&&map.room.size()==0&&loop.correction==RoomLoop.Transform.ID;
        }else assert loop.closures==0&&state.correction==RoomLoop.Transform.ID;
    }
    public static void main(String[] args){
        for(int i=0;i<3;i++)test(i);
    }
}
