package org.worldsr;

import org.opencv.core.*;
import java.util.*;

public class StereoTest {
    static Stereo.Lens lens(double x,double y){
        return new Stereo.Lens(new double[]{240,240,159.5,159.5,0},new double[5],
                new double[]{x,y,0},new double[]{0,0,0,1});
    }
    static byte pattern(double x,double y){
        return (byte)(125+42*Math.sin(x*.31+y*.17)+38*Math.cos(x*.147-y*.21)+35*Math.cos(y*.5+x*.13));
    }
    public static void main(String[] args){
        System.load(args[0]);
        Core.setNumThreads(2);
        byte[] a=new byte[320*320],b=new byte[a.length];
        new Random(11).nextBytes(a);
        Mat left=new Mat(320,320,CvType.CV_8UC1),right=new Mat(320,320,CvType.CV_8UC1);
        left.put(0,0,a);
        for(boolean vertical:new boolean[]{false,true}){
            Stereo stereo=new Stereo(lens(0,0),vertical?lens(0,.025):lens(.025,0),320,320);
            for(int shift:new int[]{3,6,12}){
                int offset=vertical?320*shift:shift;
                System.arraycopy(a,offset,b,0,b.length-offset);
                right.put(0,0,b);
                Stereo.Result result=stereo.compute(left,right,90);
                System.out.printf("vertical=%s expected=%.2f depth=%.3f valid=%d%n",vertical,6.0/shift,result.median,result.accepted);
                assert Math.abs(result.median-6.0/shift)<.04;
            }
            right.setTo(Scalar.all(90));
            assert Float.isNaN(stereo.compute(right,right,0).median);
            stereo.close();
        }
        // Half focal length in the second camera, textured plane at 1 m.
        // Generate both source images independently in the common plane.
        Stereo.Lens wide=new Stereo.Lens(new double[]{120,120,159.5,159.5,0},
                new double[5],new double[]{.025,0,0},new double[]{0,0,0,1});
        Stereo mixed=new Stereo(lens(0,0),wide,320,320);
        for(int i=0;i<a.length;i++){
            double x=i%320-159.5,y=i/320-159.5;
            a[i]=pattern(x,y);
            b[i]=pattern(2*x+6,2*y);
        }
        left.put(0,0,a);right.put(0,0,b);
        Stereo.Result m=mixed.compute(left,right,270);
        System.out.println("Mixed focal length 2:1, expected 1m, median="+m.median);
        assert Math.abs(m.median-1)<.08;
        mixed.close();
        // Fusion swaps both images and calibration; the ultra-wide frame is
        // the detection coordinate system. Peripheral boxes lack overlap.
        Stereo reversed=new Stereo(wide,lens(0,0),320,320);
        for(int angle:new int[]{0,90,180,270}){
            float[] depth=reversed.compute(right,left,angle,true).depth;
            Target center=new Target(61,.36f,.36f,.64f,.64f,1,.375f);
            Target edge=new Target(61,.01f,.36f,.16f,.64f,1,.375f);
            RangeFusion fusion=new RangeFusion();
            assert fusion.apply(center,depth,0) && center.z<1.2f;
            assert !fusion.apply(edge,depth,0);
        }
        reversed.close();
        System.out.println("Ultra-wide reprojection and peripheral rejection OK");
        try{new Stereo(lens(0,0),lens(0,0),320,320);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        left.release();right.release();
    }
}
