package org.worldsr;

import java.util.Arrays;

/** Robust per-object forward range on the same 320px letterbox as the detector.
 * Zero samples are invalid. No fallback to another frame or image centre. */
final class RangeFusion {
    static final int SIDE=320;
    private final float[] sample=new float[SIDE*SIDE];
    static boolean paired(long wide,long main){
        return wide>0 && main>0 && Math.abs(wide-main)<=8_000_000L;
    }
    boolean apply(Target target,float[] depth,float tilt){
        if(depth==null||depth.length!=SIDE*SIDE||target.score<Tracker.ENTER)return false;
        float w=target.r-target.l,h=target.b-target.t;
        if(w<=0||h<=0)return false;
        // Ignore the outer fifth, where background and partial occlusion dominate.
        int x0=Math.max(0,Math.round((target.l+w*.2f)*SIDE));
        int x1=Math.min(SIDE,Math.round((target.r-w*.2f)*SIDE));
        int y0=Math.max(0,Math.round((target.t+h*.2f)*SIDE));
        int y1=Math.min(SIDE,Math.round((target.b-h*.2f)*SIDE));
        if(x1-x0<6||y1-y0<6)return false;
        double pitch=Float.isFinite(tilt)?tilt:0;
        if(Math.abs(pitch)>1.05)return false;
        double cos=Math.cos(pitch),sin=Math.sin(pitch);
        int[] cells=new int[4];
        int n=0,center=0;
        for(int y=y0;y<y1;y++){
            double forward=cos-sin*((y+.5)/SIDE-.5)/target.focal;
            for(int x=x0;x<x1;x++){
                float z=(float)(depth[y*SIDE+x]*forward);
                if(!(z>=.35f&&z<=5))continue;
                sample[n++]=z;
                cells[(x<(x0+x1)/2?0:1)+(y<(y0+y1)/2?0:2)]++;
                if(Math.abs(2*x-x0-x1)<(x1-x0)/2&&Math.abs(2*y-y0-y1)<(y1-y0)/2)center++;
            }
        }
        int covered=0;
        for(int count:cells)if(count>=4)covered++;
        if(n<28||n<(x1-x0)*(y1-y0)*.035f||covered<3||center<5)return false;
        Arrays.sort(sample,0,n);
        float median=sample[n/2];
        float spread=(sample[n*3/4]-sample[n/4])/median;
        if(spread>.20f||median<.55f*target.z||median>1.75f*target.z)return false;
        // Visible surface is not the object centre; cap the correction.
        float weight=(.65f-1.5f*spread)*Math.min(1,n/80f);
        target.monoRange=target.z;
        target.z+=Math.max(-.24f*target.z,Math.min(.24f*target.z,(median-target.z)*weight));
        target.x=target.bearing*target.z;
        target.stereo=true;
        return true;
    }
}
