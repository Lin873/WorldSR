package org.worldsr;

/** A smaller focal length relative to the sensor width gives a wider view. */
final class LensChoice {
    static float normalized(float mm,float width,float height,int streamWidth,int streamHeight){
        if(!(mm>0 && width>0 && height>0 && streamWidth>0 && streamHeight>0))return Float.NaN;
        float scale=Math.max(streamWidth/width,streamHeight/height);
        float f=mm*scale/Math.max(streamWidth,streamHeight);
        return Float.isFinite(f)&&f>=.16f&&f<10?f:Float.NaN;
    }
    static boolean knownWide(String logical,String id,float mm){
        // X100 pairing observed in dual preview; don't assume ID 4 on other phones.
        return "0".equals(logical)&&"4".equals(id)&&Math.abs(mm-2.32f)<.05f;
    }
    static boolean wider(float candidate,float current){
        return candidate<.56f && candidate<current;
    }
}
