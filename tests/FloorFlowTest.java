package org.worldsr;

import java.util.*;

public class FloorFlowTest {
    public static void main(String[] args){
        FloorFlow flow=new FloorFlow();
        Pose pose=new Pose(0,0,0,.28f,0,true);
        int[] a=new int[320*320],b=new int[a.length];
        Random rand=new Random(193);
        // Approximate a projected, textured floor. Camera moves 12 cm right.
        for(int y=155;y<320;y++){
            double scale=(128*Math.sin(.28)+(y-160)*Math.cos(.28))/1.3;
            int shift=(int)Math.round(.12*scale);
            for(int x=40;x<280;x++){
                int v=x%4!=0?a[y*320+x-1]:y%4!=0&&y>155?a[(y-1)*320+x]:rand.nextInt(220)<<8;
                a[y*320+x]=v;b[y*320+x-shift]=v;
            }
        }
        List<Target> empty=Collections.emptyList();
        assert flow.measure(a,empty,pose,1.3f,.4f,0)==null;
        float[] shift=flow.measure(b,empty,pose,1.3f,.4f,100);
        assert shift!=null;
        assert Math.abs(shift[0]-.12)<.02&&Math.abs(shift[1])<.01:Arrays.toString(shift);
        assert flow.measure(b,empty,pose,1.3f,.4f,500)==null;
        Arrays.fill(b,0);
        assert flow.measure(b,empty,pose,1.3f,.4f,600)==null;
        assert flow.measure(b,empty,pose,1.3f,.4f,700)==null;
        flow.close();
        System.out.println("Ground flow, long gap and texture rejection OK "+Arrays.toString(shift));
    }
}
