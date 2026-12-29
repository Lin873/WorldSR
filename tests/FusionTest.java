package org.worldsr;

import java.util.*;
public class FusionTest {
    static Target chair(){
        return new Target(61,.4f,.35f,.7f,.65f,.9f,2f/3);
    }
    public static void main(String[] args){
        assert RangeFusion.paired(9000000,1000000);
        assert !RangeFusion.paired(9000001,1000000);
        assert !RangeFusion.paired(0,0);
        RangeFusion f=new RangeFusion();
        float[] map=new float[320*320];
        Target t=chair();
        float original=t.z;
        assert !f.apply(t,null,0) && !f.apply(t,map,0);
        Arrays.fill(map,Float.NaN);
        assert !f.apply(t,map,0);
        Arrays.fill(map,4);
        assert !f.apply(t,map,0);
        Arrays.fill(map,0);
        for(int x=150;x<175;x++)for(int y=140;y<155;y++)map[y*320+x]=1.5f;
        assert !f.apply(t,map,0);
        for(int x=140;x<210;x++)for(int y=120;y<200;y++)map[y*320+x]=x<176?1.4f:2.7f;
        assert !f.apply(t,map,0);
        assert t.z==original && !t.stereo;
        Arrays.fill(map,1.5f);
        assert f.apply(t,map,0) && t.stereo && t.monoRange==original;
        assert t.z>1.5f && t.z<original && Math.abs(t.x-t.z*t.bearing)<.0001f;
        assert t.snapshot(1).stereo && !t.snapshot(.5f).stereo;
        Target pitched=chair();
        double angle=.4;
        for(int y=0;y<320;y++){
            double factor=Math.cos(angle)-Math.sin(angle)*((y+.5)/320-.5)/pitched.focal;
            Arrays.fill(map,y*320,(y+1)*320,(float)(1.5/factor));
        }
        assert f.apply(pitched,map,(float)angle);
        assert Math.abs(pitched.z-t.z)<.001;
        System.out.println("Timestamp gates, spatial support, mixed depth rejection, pitch and correction OK");
    }
}
