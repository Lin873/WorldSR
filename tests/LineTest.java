package org.worldsr;

import java.nio.ByteBuffer;

/** Pass the path of a host OpenCV Java JNI library. */
public class LineTest {
    public static void main(String[] args){
        System.load(args[0]);
        ByteBuffer luma=ByteBuffer.allocateDirect(672*480+16);
        luma.position(16);
        LineDetector detector=new LineDetector();
        try{
            assert detector.detect(luma,672,640,480).count()==0;
            for(int y=128;y<369;y++)for(int x=192;x<449;x++)luma.put(16+672*y+x,(byte)230);
            Structure lines=detector.detect(luma,672,640,480);
            assert luma.position()==16;
            assert lines.count()>=4:lines.count();
            assert RoomTest.walls(lines,RoomTest.sparse())==1;
            System.out.println("OpenCV Y-plane lines="+lines.count()+", same-frame projection and sparse surface OK");
        }finally{detector.close();}
    }
}
