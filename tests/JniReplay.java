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
        boolean extended=args.length>1;
        if(extended)System.load(args[1]);
        LineDetector lines=extended?new LineDetector():null;
        int frames=0,tracked=0,peakWalls=0,afterBlank=0,observations=0,withLines=0,restored=-1;
        ImuBuffer imu=new ImuBuffer();
        double[] result=new double[610];
        Tracking tracking=new Tracking();
        DepthMap dense=new DepthMap();
        long mapNs=0;
        int peakStable=0,peakSurfels=0,peakKeys=0,peakRoom=0;
        int attempts=0,scaled=0,peakPatches=0,peakFaces=0,planes=0,reused=0;
        Stillness frameCheck=new Stillness();
        WireMap wire=new WireMap();
        int maxEdges=0,maxFaces=0;
        long cost=0;
        Boundaries room=new Boundaries();
        ByteBuffer gray=ByteBuffer.allocateDirect(768*480+16);
        double[] k={458.654,457.296,367.215,248.375,-.28340811,.07395907,.00019359,.0000176187114,0};
        long handle=NativeVio.open(752,480,90,k);
        if(handle==0)throw new AssertionError("init");
        try(BufferedReader images=new BufferedReader(new FileReader(base+"/cam0/data.csv"));
            BufferedReader samples=new BufferedReader(new FileReader(base+"/imu0/data.csv"))){
            images.readLine();samples.readLine();
            long latest=0;
            for(String line;(line=images.readLine())!=null&&frames<(extended?820:430);){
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
                boolean black=frames>=420&&frames<440;
                if(black)Arrays.fill(pixels,(byte)0);
                for(int y=0;y<480;y++)gray.position(16+768*y).put(pixels,752*y,752);
                int size=NativeVio.estimate(handle,(stamp-imu.origin)*1e-9,gray,16,768,752,480,imu.rows,n,result);
                assert size>=0;
                if(size>0){
                    if(black)afterBlank++;
                    float yaw=(float)Math.atan2(result[4],result[5]);
                    Pose attitude=new Pose(0,0,yaw,0,0,true);
                    gray.position(16);
                    if(tracking.accept(result,stamp/1000000,attitude,
                            frameCheck.matches(gray,768,752,480,stamp/1000000,imu.quiet(n)))){
                        tracked++;
                        if(args.length>2&&tracking.active()&&frames%5==0&&!black){
                            float[] prediction=new float[256*256];
                            try(DataInputStream file=new DataInputStream(new BufferedInputStream(
                                    new FileInputStream(args[2]+"/"+stamp+".bin")))){
                                for(int i=0;i<prediction.length;i++)prediction[i]=file.readFloat();
                            }
                            // EuRoC images themselves are upright, not portrait phone images.
                            DepthCamera camera=new DepthCamera(752,480,0,130,tracking.generation,k,
                                    attitude,tracking.current,result,size,
                                    restored<0&&tracking.generation>0?Collections.emptyList():room.visible);
                            int[] rgb=new int[320*320];
                            for(int i=0;i<rgb.length;i++){
                                int x=(i%320)*752/320,y=(i/320)*752/320-136;
                                if(y>=0&&y<480)rgb[i]=(pixels[y*752+x]&255)*0x010101;
                            }
                            byte[] texture=DepthMap.prepare(rgb,camera,FloatBuffer.allocate(256*256*3));
                            long beginMap=System.nanoTime();
                            DepthMap.State state=dense.update(camera,prediction,texture,Collections.emptyList());
                            mapNs+=System.nanoTime()-beginMap;
                            if(dense.planePoints>0)planes++;
                            if(dense.alignedPoints>0)reused++;
                            attempts++;
                            if(state.scale!=null&&state.scale.hits>0){
                                assert state.localPoints==dense.surfels.size();
                                assert state.localPoints<=SurfelMap.LIMIT&&state.localCount<=SurfelMap.CHARTS;
                                peakStable=Math.max(peakStable,dense.surfels.stable);
                                assert state.points==state.localPoints+dense.room.visible&&state.patches.size()<=DepthMap.LIMIT;
                                peakSurfels=Math.max(peakSurfels,state.localPoints);
                                peakKeys=Math.max(peakKeys,dense.room.size());
                                peakRoom=Math.max(peakRoom,dense.room.points);
                                scaled++;peakFaces=Math.max(peakFaces,state.faces);
                                peakPatches=Math.max(peakPatches,state.patches.size());
                            }
                            for(DepthMap.Surface surface:state.patches)
                                assert surface.camera.generation==tracking.generation;
                        }
                        if(tracking.generation>0&&restored<0){
                            restored=frames;room=new Boundaries();wire=new WireMap();
                        }
                        if(tracking.active()&&room.due(stamp/1000000)){
                            Structure edges=lines==null?Structure.NONE:lines.detect((ByteBuffer)gray.position(16),768,752,480);
                            room.observe(result,size,tracking.current,1.3f,stamp/1000000,edges,k);
                            long start=System.nanoTime();
                            wire.observe(result,size,tracking.current,1.3f,stamp/1000000,edges,k,tracking.stationary);
                            cost+=System.nanoTime()-start;
                            maxEdges=Math.max(maxEdges,wire.mesh.edges.size());
                            maxFaces=Math.max(maxFaces,wire.mesh.faces.size());
                            observations++;
                            if(room.assisted>=4)withLines++;
                        }
                        peakWalls=Math.max(peakWalls,room.visible.size());
                    }
                }else if(tracking.current.tracking&&tracking.weak(stamp/1000000,"blackout")){
                    NativeVio.destroy(handle);
                    imu.restart();frameCheck.reset();
                    tracking.restart(stamp/1000000,"blackout");
                    handle=NativeVio.open(752,480,90,k);
                    assert tracking.holding()&&handle!=0;
                }
                frames++;
            }
        }finally{NativeVio.destroy(handle);}
        if(args.length>2){
            System.out.println("Depth calibrated="+scaled+"/"+attempts+" peak patches="+peakPatches+" triangles="+peakFaces);
            System.out.println("Frames with plane correction="+planes+" reference matches="+reused);
            System.out.println("Peak surfels="+peakSurfels+" confirmed="+peakStable+" mean map ms="+mapNs/1e6/attempts);
            System.out.println("Room keys peak="+peakKeys+" retained points peak="+peakRoom);
            assert planes>0&&reused>0&&peakStable>1000;
            assert scaled>10&&peakPatches>1&&peakFaces>2000;
        }
        if(extended){
            lines.close();
            System.out.println("Peak 3D edges="+maxEdges+" faces="+maxFaces+
                    " mean geometry ms="+cost/1e6/Math.max(observations,1));
            assert maxEdges>0;
            System.out.println("Reinitialized frame="+restored+" supported observations="+withLines+"/"+observations);
            assert restored>=440&&withLines>0&&tracking.generation==1;
        }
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
