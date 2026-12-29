package org.worldsr;

public class LensChoiceTest {
    public static void main(String[] args){
        assert LensChoice.knownWide("0","4",2.32f);
        assert !LensChoice.knownWide("0","4",13.3f);
        assert !LensChoice.knownWide("0","2",2.32f);
        float wide=LensChoice.normalized(2.32f,6,4.5f,640,480);
        float standard=LensChoice.normalized(5.6f,8,6,640,480);
        assert LensChoice.wider(wide,standard);
        assert !LensChoice.wider(standard,wide);
        assert !LensChoice.wider(Float.NaN,Float.POSITIVE_INFINITY);
        assert Float.isNaN(LensChoice.normalized(5,0,3,640,480));
        assert Math.abs(LensChoice.normalized(2.32f,6,4.5f,1280,720)-wide)<1e-5;
        assert Math.abs(LensChoice.normalized(4,8,4,640,480)-.75f)<1e-5;
        Target a=new Target(61,.4f,.1f,.6f,.1f+.9f*wide/2,1,wide);
        Target b=new Target(61,.4f,.1f,.6f,.1f+.9f*standard/2,1,standard);
        assert Math.abs(a.z-2)<.001 && Math.abs(a.z-b.z)<.001;
        System.out.println("Lens profile, field of view, crop and projection OK");
    }
}
