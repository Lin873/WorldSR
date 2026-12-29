package org.worldsr;

import java.awt.image.*;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.*;
import java.util.*;

/** Offline check on Open3D SampleRedwoodRGBDImages. Known depths are only
 * supplied at a sparse random subset. Never pool training and test pixels. */
public class RgbdTest {
    public static void main(String[] args)throws Exception{
        File base=new File(args[0]);
        for(int f=0;f<5;f++){
            Raster truth=ImageIO.read(new File(base,"depth/0000"+f+".png")).getRaster();
            BufferedImage image=ImageIO.read(new File(base,"color/0000"+f+".jpg"));
            int[] pixels=new int[320*320];
            for(int y=0;y<240;y++)for(int x=0;x<320;x++)pixels[(40+y)*320+x]=image.getRGB(2*x,2*y);
            double[] k={525,525,319.5,239.5,0,0,0,0,0};
            double[] data=new double[10+96*3];
            data[0]=96;data[5]=data[7]=1;
            BitSet used=new BitSet(640*480);
            Random random=new Random(9300+f);
            for(int i=10;i<data.length;){
                int x=random.nextInt(640),y=random.nextInt(480);
                double d=truth.getSample(x,y,0)*.001;
                if(d<.27||d>8||used.get(y*640+x))continue;
                used.set(y*640+x);
                data[i++]=(x-k[2])/k[0]*d;data[i++]=d;data[i++]=-(y-k[3])/k[1]*d;
            }
            Pose pose=new Pose(0,0,0,0,0,true);
            Navigation nav=new Navigation();
            nav.accept(data,100,pose);
            DepthCamera cam=new DepthCamera(640,480,0,130,0,k,pose,nav,data,data.length);
            float[] prediction=new float[256*256];
            byte[] color=DepthMap.prepare(pixels,cam,FloatBuffer.allocate(256*256*3));
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(
                    new File(args[1],"depth"+f+".bin"))))){
                for(int i=0;i<prediction.length;i++)prediction[i]=in.readFloat();
            }
            DepthMap.State state=new DepthMap().update(cam,prediction,color,Collections.emptyList());
            assert state.scale!=null&&state.scale.hits>0;
            DepthMap.Surface s=state.layers.get(0);
            double[] errors=new double[s.depth.length];
            double rel=0;
            int count=0;
            for(short point:s.points){
                int x=(int)(s.vertices[point*5+3]*640),y=(int)(s.vertices[point*5+4]*480);
                double d=truth.getSample(x,y,0)*.001;
                if(used.get(y*640+x)||d<.27||d>8)continue;
                double e=Math.abs(d-s.depth[point]);
                errors[count++]=e;rel+=e/d;
            }
            Arrays.sort(errors,0,count);
            System.out.printf(Locale.US,"frame=%d test=%d inliers=%d median=%.3fm P90=%.3fm AbsRel=%.3f%n",
                    f,count,state.scale.hits,errors[count/2],errors[count*9/10],rel/count);
            assert count>4000&&rel/count<.20;
            if(args.length>2&&f==0)try(DataOutputStream out=new DataOutputStream(
                    new BufferedOutputStream(new FileOutputStream(args[2])))){
                out.writeInt(s.vertices.length);out.writeInt(s.points.length);out.writeInt(s.triangles.length);
                out.write(color);
                for(float v:s.vertices)out.writeFloat(v);
                for(short i:s.points)out.writeShort(i);
                for(short i:s.triangles)out.writeShort(i);
            }
        }
    }
}
