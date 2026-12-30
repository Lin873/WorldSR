package org.worldsr;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Private, manual capture for viewing only. Deliberately excludes sensor
 * records and solver state. No map loaded from a file can resume tracking. */
final class Snapshot {
    private static final int LEGACY=0x57535201,V2=0x57535202,MAGIC=0x57535203;
    final DepthMap.State map;
    final Pose actor;
    final float zoom;
    Snapshot(DepthMap.State map,Pose actor,float zoom){
        this.map=map;this.actor=actor;this.zoom=zoom;
    }
    void write(OutputStream destination)throws IOException{
        GZIPOutputStream gzip=new GZIPOutputStream(destination);
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(gzip));
        out.writeInt(MAGIC);out.writeFloat(zoom);
        out.writeFloat(actor.x);out.writeFloat(actor.z);
        out.writeFloat(actor.yaw);out.writeFloat(actor.pitch);
        out.writeInt(map.patches.size());
        for(DepthMap.Surface layer:map.patches){
            out.writeInt(layer.cols);out.writeInt(layer.rows);
            out.writeInt(layer.points.length);
            byte[] texture=new byte[layer.rgba.length];
            for(short i:layer.points){
                out.writeShort(i|(layer.confirmed.get(i)?0x8000:0));out.writeFloat(layer.depth[i]);
                for(int k=0;k<5;k++)out.writeFloat(layer.vertices[i*5+k]);
                // Only persist texture neighbourhoods used by retained geometry.
                int x=(int)(layer.vertices[i*5+3]*256),y=(int)(layer.vertices[i*5+4]*256);
                int left=Math.max(0,x-3),right=Math.min(256,x+4);
                for(int j=Math.max(0,y-3);j<=Math.min(255,y+3);j++){
                    int o=4*(j*256+left);
                    System.arraycopy(layer.rgba,o,texture,o,4*(right-left));
                }
            }
            out.write(texture);
        }
        out.flush();gzip.finish();
    }
    private static int size(DataInputStream in,int max)throws IOException{
        int n=in.readInt();
        if(n<1||n>max)throw new IOException("Invalid grid");
        return n;
    }
    private static float scalar(DataInputStream in,float min,float max)throws IOException{
        float value=in.readFloat();
        if(!(value>=min&&value<=max))throw new IOException("Invalid coordinate");
        return value;
    }
    static Snapshot read(InputStream source)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(source)))){
            int version=in.readInt();
            if(version!=LEGACY&&version!=V2&&version!=MAGIC)throw new IOException("Unsupported scene");
            float zoom=scalar(in,.3f,1.5f);
            Pose actor=new Pose(scalar(in,-10000,10000),scalar(in,-10000,10000),
                    scalar(in,-4,4),scalar(in,-2,2),0,true);
            int count=size(in,version==MAGIC?DepthMap.LIMIT:SurfelMap.CHARTS),total=0;
            List<DepthMap.Surface> surfaces=new ArrayList<>();
            for(int layer=0;layer<count;layer++){
                int w=size(in,113),h=size(in,113),n=size(in,w*h);
                total+=n;
                if(total>SurfelMap.LIMIT+RoomMap.LIMIT)throw new IOException("Invalid point budget");
                float[] z=new float[w*h],vertices=new float[w*h*5];
                byte[] texture=new byte[256*256*4];
                boolean[] mask=new boolean[w*h];
                BitSet stable=new BitSet(w*h);
                for(int j=0;j<n;j++){
                    int i=in.readUnsignedShort();
                    // At most 113*113 samples. Version 2 stores confirmation in bit 15.
                    if(version!=LEGACY&&(i&0x8000)!=0){i&=0x7fff;stable.set(i);}
                    if(i>=z.length||mask[i])throw new IOException("Invalid vertex");
                    mask[i]=true;z[i]=scalar(in,.1f,12);
                    for(int k=0;k<5;k++)vertices[i*5+k]=k<3?scalar(in,-11000,11000):scalar(in,0,1);
                }
                in.readFully(texture);
                surfaces.add(new DepthMap.Surface(null,z,texture,vertices,mask,w,h,stable));
            }
            if(in.read()!=-1)throw new IOException("Trailing data");
            return new Snapshot(new DepthMap.State(surfaces,null,0),actor,zoom);
        }
    }
}
