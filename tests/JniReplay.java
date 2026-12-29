package org.worldsr;

import java.awt.image.DataBufferByte;
import javax.imageio.ImageIO;
import java.nio.*;
import java.io.*;
import java.util.*;

// Run the actual JNI interface and Android-side IMU synchronizer on desktop.
// Express EuRoC IMU vectors in virtual Android device axes (sensorOrientation 90).
public class JniReplay {
    private static void add(ImuBuffer imu,long t,String[] fields,int start){
        double x=Double.parseDouble(fields[start]),y=Double.parseDouble(fields[start+1]),z=Double.parseDouble(fields[start+2]);
        double right=.014865543*x+.999557249*y-.025774437*z;
        double down=-.999880930*x+.014967213*y+.003756188*z;
        double forward=.004140297*x+.02571553*y+.999660727*z;
        imu.add(start==1,t,(float)-down,(float)-right,(float)-forward);
    }
    public static void main(String[] args)throws Exception{
        System.loadLibrary("worldvio");
        String base=args[0];
        int frames=0,tracked=0,peakWalls=0,afterBlank=0;
        ImuBuffer imu=new ImuBuffer();
        double[] result=new double[610];
        Navigation nav=new Navigation();
        Boundaries room=new Boundaries();
        ByteBuffer gray=ByteBuffer.allocateDirect(768*480+16);
        long handle=NativeVio.open(752,480,90,new double[]{458.654,457.296,367.215,248.375,
                -.28340811,.07395907,.00019359,.0000176187114,0});
        if(handle==0)throw new AssertionError("init");
        try(BufferedReader images=new BufferedReader(new FileReader(base+"/cam0/data.csv"));
            BufferedReader samples=new BufferedReader(new FileReader(base+"/imu0/data.csv"))){
            images.readLine();samples.readLine();
            long latest=0;
            for(String line;(line=images.readLine())!=null&&frames<430;){
                long stamp=Long.parseLong(line.split(",")[0]);
                while(latest<stamp+55_000_000){
                    String[] fields=samples.readLine().split(",");
                    latest=Long.parseLong(fields[0]);
                    add(imu,latest,fields,1);add(imu,latest,fields,4);
                }
                int n=imu.read(stamp);
                assert n>0:n;
                byte[] pixels=((DataBufferByte)ImageIO.read(new File(base+"/cam0/data/"+stamp+".png"))
                        .getRaster().getDataBuffer()).getData();
                if(frames>=420)Arrays.fill(pixels,(byte)0);
                for(int y=0;y<480;y++)gray.position(16+768*y).put(pixels,752*y,752);
                int size=NativeVio.estimate(handle,(stamp-imu.origin)*1e-9,gray,16,768,752,480,imu.rows,n,result);
                assert size>=0;
                if(size>0){
                    if(frames>=420)afterBlank++;
                    float yaw=(float)Math.atan2(result[4],result[5]);
                    Pose attitude=new Pose(0,0,yaw,0,0,true);
                    if(nav.accept(result,stamp/1000000,attitude)){
                        tracked++;
                        room.observe(result,size,nav,1.3f,stamp/1000000);
                        peakWalls=Math.max(peakWalls,room.visible.size());
                    }
                }
                frames++;
            }
        }finally{NativeVio.destroy(handle);}
        // Fixed view plus accelerometer impulses used to create 65 cm steps.
        handle=NativeVio.open(752,480,90,new double[]{458.654,457.296,367.215,248.375,0,0,0,0,0});
        try{
            byte[] still=((DataBufferByte)ImageIO.read(new File(base+"/cam0/data/1403715273262142976.png"))
                    .getRaster().getDataBuffer()).getData();
            for(int y=0;y<480;y++)gray.position(16+768*y).put(still,752*y,752);
            double[] rows=new double[70];
            for(int i=0;i<95;i++){
                for(int j=0;j<10;j++){
                    int index=i*10+j;
                    rows[j*7]=1+index*.005;
                    rows[j*7+5]=9.81+2.1*Math.sin(index*Math.PI/50);
                }
                assert NativeVio.estimate(handle,1+i*.05+.042,gray,16,768,752,480,rows,10,result)==0;
            }
        }finally{NativeVio.destroy(handle);}
        System.out.println("Fixed image and oscillating specific force: no position fix");
        System.out.println("JNI frames="+frames+" accepted="+tracked+" valid on black="+afterBlank+" max surfaces="+peakWalls);
        assert tracked>=200&&afterBlank==0;
    }
}
