package org.worldsr;
import java.util.*;
public class ProjectionTest {
    public static void main(String[] args) {
        assert Target.names.length==90;
        assert Target.names[61].equals("椅子") && Target.names[72].equals("笔记本");
        Target center=new Target(61,.4f,.2f,.6f,.5f,1,.7f);
        assert center.x==0 && Math.abs(center.z-2.1)<.001;
        Target right=new Target(61,.45f,.2f,.65f,.55f,1,.7f);
        float x=right.x;
        assert x>0 && right.z<center.z;
        Target.smooth(Collections.singletonList(right),Collections.singletonList(center));
        assert Math.abs(right.x-.45f*x)<.001;
        System.out.println("Projection and association OK");
    }
}
