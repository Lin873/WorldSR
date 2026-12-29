package org.worldsr;

import android.media.Image;
import android.content.Context;
import java.util.*;
import java.io.*;
import java.nio.*;
import org.tensorflow.lite.Interpreter;

final class Detector {
    final Interpreter engine;
    final ByteBuffer rgb=ByteBuffer.allocateDirect(320*320*3).order(ByteOrder.nativeOrder());
    final int[] pixels=new int[320*320];
    final float[][][] boxes=new float[1][25][4];
    final float[][] ids=new float[1][25], scores=new float[1][25];
    final float[] count=new float[1];
    final Map<Integer,Object> outputs=new HashMap<>();
    Detector(Context ctx) throws IOException {
        ByteBuffer model;
        try(InputStream stream=ctx.getAssets().open("model.tflite")){
            model=ByteBuffer.allocateDirect(stream.available()).order(ByteOrder.nativeOrder());
            byte[] buf=new byte[65536];
            int n;
            while((n=stream.read(buf))!=-1) model.put(buf,0,n);
            model.rewind();
        }
        engine=new Interpreter(model,new Interpreter.Options().setNumThreads(3));
        outputs.put(0,boxes); outputs.put(1,ids); outputs.put(2,scores); outputs.put(3,count);
    }
    static int clamp(int c){return Math.max(0,Math.min(255,c));}
    static void convert(Image image,int angle,ByteBuffer rgb,int[] pixels){
        Image.Plane[] p=image.getPlanes();
        ByteBuffer y=p[0].getBuffer(),u=p[1].getBuffer(),v=p[2].getBuffer();
        int sy=p[0].getRowStride(),su=p[1].getRowStride(),sv=p[2].getRowStride();
        int du=p[1].getPixelStride(),dv=p[2].getPixelStride();
        int w=image.getWidth(),h=image.getHeight(),side=Math.max(w,h);
        if(rgb!=null)rgb.clear();
        for(int j=0;j<320;j++) for(int i=0;i<320;i++){
            int a=i*side/320,b=j*side/320;
            int col=(angle==90?b:angle==270?side-1-b:angle==180?side-1-a:a)-(side-w)/2;
            int row=(angle==90?side-1-a:angle==270?a:angle==180?side-1-b:b)-(side-h)/2;
            int red=114,green=114,blue=114;
            if(col>=0 && col<w && row>=0 && row<h){
                int lum=298*((y.get(row*sy+col)&255)-16);
                int cb=(u.get(row/2*su+col/2*du)&255)-128;
                int cr=(v.get(row/2*sv+col/2*dv)&255)-128;
                red=clamp((lum+409*cr+128)>>8);
                green=clamp((lum-100*cb-208*cr+128)>>8);
                blue=clamp((lum+516*cb+128)>>8);
            }
            if(rgb!=null)rgb.put((byte)red).put((byte)green).put((byte)blue);
            pixels[j*320+i]=0xff000000|(red<<16)|(green<<8)|blue;
        }
    }
    List<Target> detect(Image image,int angle,float focal){
        convert(image,angle,rgb,pixels);
        return infer(focal);
    }
    List<Target> infer(float focal){
        rgb.rewind();
        engine.runForMultipleInputsOutputs(new Object[]{rgb},outputs);
        ArrayList<Target> results=new ArrayList<>();
        for(int i=0;i<count[0] && i<25;i++){
            float[] box=boxes[0][i];
            int id=(int)ids[0][i];
            if(scores[0][i]>=Tracker.KEEP && id>=0 && id<Target.names.length && !Target.names[id].equals("?"))
                results.add(new Target(id,box[1],box[0],box[3],box[2],scores[0][i],focal));
        }
        return results;
    }
}
