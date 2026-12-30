package org.worldsr;

import java.util.*;

/**
 * Session-scale memory. The live pool owns all recent detail. Key views
 * retain independent, measured geometry and texture even when those UVs
 * are recycled. Only the complement of live coverage is published to GL.
 */
final class RoomMap {
    static final int KEYS=24, LIMIT=128*1024;
    private static final int MIN_POINTS=180;
    private final List<Key> keys=new ArrayList<>();
    private final float[] uvz=new float[3];
    final RoomLoop loop=new RoomLoop();
    int serial,points,visible,evictions,changes,refreshes;
    int size(){return keys.size();}
    int planes(){
        int n=0;
        for(Key k:keys)n+=k.planes;
        return n;
    }
    void clear(){
        keys.clear();loop.clear();
        serial=points=visible=evictions=changes=refreshes=0;
    }

    // A retained grid owns its arrays. Never mutate an already published
    // Surface: the render and manual snapshot threads may be reading it.
    static final class Key {
        final DepthCamera view;
        final int w,h,born;
        final float[] xyz,depth;
        final byte[] rgba,miss;
        final BitSet valid,features;
        final int planes;
        int lastSeen;
        boolean left;
        BitSet shown=new BitSet();
        DepthMap.Surface draw;
        Key(DepthMap.Surface source,BitSet mask,int now){
            view=source.camera;w=source.cols;h=source.rows;
            born=lastSeen=now;
            valid=mask;features=(BitSet)source.confirmed.clone();
            xyz=source.vertices.clone();depth=source.depth.clone();
            rgba=source.rgba.clone();miss=new byte[depth.length];
            planes=RoomPlanes.fit(view,valid,xyz,depth);
        }
        void append(List<DepthMap.Surface> out,BitSet bits){
            if(!bits.equals(shown)){
                shown=bits;
                draw=null;
                if(bits.cardinality()>=4){
                    boolean[] mask=new boolean[depth.length];
                    for(int i=bits.nextSetBit(0);i>=0;i=bits.nextSetBit(i+1))mask[i]=true;
                    draw=new DepthMap.Surface(view,depth,rgba,xyz,mask,w,h,bits);
                }
            }
            if(draw!=null)out.add(draw);
        }
    }

    private static int rgb(byte[] rgba,int i,int w,int h){
        int p=4*((int)((i/w+.5)*256/h)*256+(int)((i%w+.5)*256/w));
        return (rgba[p]&255)<<16|(rgba[p+1]&255)<<8|(rgba[p+2]&255);
    }
    private static int distance(int a,int b){
        return Math.abs((a>>16)-(b>>16))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
    }
    static int cell(float[] uvz,int w,int h){
        return Math.min(h-1,(int)(uvz[1]*h))*w+Math.min(w-1,(int)(uvz[0]*w));
    }
    // An earlier key already owns this piece of the same wall. Check
    // calibrated rays rather than assuming two adjacent cameras share UVs.
    boolean owned(float x,float y,float z,int color,Key replacing){
        for(Key k:keys){
            if(k==replacing||!k.view.project(x,y,z,uvz))continue;
            int j=cell(uvz,k.w,k.h);
            if(!k.valid.get(j))continue;
            float delta=Math.abs(uvz[2]-k.depth[j]);
            if(delta<.04f+.035f*k.depth[j]||delta<.09f+.10f*k.depth[j]&&
                    distance(color,rgb(k.rgba,j,k.w,k.h))<64)return true;
        }
        return false;
    }
    private static double cost(Key k,DepthCamera view){
        double d=k.view.lens.eye.distance(view.lens.eye);
        return d*d+2-k.view.lens.forward.dot(view.lens.forward)-k.view.lens.right.dot(view.lens.right);
    }
    private void retain(DepthMap.Surface s){
        if(s.confirmed.cardinality()<MIN_POINTS)return;
        Key near=null;
        double best=Double.POSITIVE_INFINITY;
        for(Key k:keys){
            double c=cost(k,s.camera);
            if(c<best){best=c;near=k;}
        }
        // A higher-coverage observation may replace a nearby key only if
        // nearly all its old samples are also present in the replacement.
        boolean refresh=best<.014&&serial-near.born>=4&&
                s.confirmed.cardinality()>near.valid.cardinality()*1.16;
        if(!refresh&&best<.115)return;
        if(refresh){
            int overlap=0;
            for(int i=near.valid.nextSetBit(0);i>=0;i=near.valid.nextSetBit(i+1)){
                int p=5*i;
                if(!s.camera.project(near.xyz[p],near.xyz[p+1],near.xyz[p+2],uvz))continue;
                int j=cell(uvz,s.cols,s.rows);
                if(s.confirmed.get(j)&&Math.abs(s.depth[j]-uvz[2])<.04f+.04f*uvz[2])overlap++;
            }
            if(overlap<.98*near.valid.cardinality())return;
        }
        BitSet mask=new BitSet(s.depth.length);
        // Keep only stable points belonging to a depth-connected triangle.
        for(short i:s.triangles)if(s.confirmed.get(i))mask.set(i);
        for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1)){
            int p=5*i;
            if(owned(s.vertices[p],s.vertices[p+1],s.vertices[p+2],rgb(s.rgba,i,s.cols,s.rows),refresh?near:null))mask.clear(i);
        }
        int n=mask.cardinality();
        if(n<MIN_POINTS||refresh&&n<near.valid.cardinality()*1.1)return;
        Key next=new Key(s,mask,serial);
        // Stage the admission so a rejected key cannot displace existing geometry.
        List<Key> keep=new ArrayList<>(keys);
        int total=points+n;
        if(refresh){total-=near.valid.cardinality();keep.remove(near);}
        while(keep.size()>=KEYS||total>LIMIT){
            // Prefer revisited, large and nearby surfaces. The room budget
            // is independent of the local texture queue and has no TTL.
            Key victim=null;
            double lowest=Double.POSITIVE_INFINITY;
            for(Key k:keep){
                double score=priority(k,s.camera);
                if(score<lowest){lowest=score;victim=k;}
            }
            if(lowest>priority(next,s.camera))return;
            total-=victim.valid.cardinality();keep.remove(victim);
        }
        if(refresh)refreshes++;
        evictions+=keys.size()-keep.size()-(refresh?1:0);
        keys.clear();keys.addAll(keep);keys.add(next);points=total;
    }
    private double priority(Key k,DepthCamera view){
        double dist=k.view.lens.eye.distance(view.lens.eye);
        return Math.min(1,k.valid.cardinality()/4000.)+.35*Math.min(3,k.planes)+
                2./(1+dist)+1./(1+.05*(serial-k.lastSeen));
    }
    // Resolve a contradiction only after three consecutive measured views
    // see past the old patch. A foreground occluder cannot erase a wall.
    private BitSet uncovered(Key k,DepthMap.Surface current){
        BitSet bits=new BitSet(k.depth.length);
        int hits=0;
        for(int i=k.valid.nextSetBit(0);i>=0;i=k.valid.nextSetBit(i+1)){
            int p=i*5;
            boolean covered=false,farther=false;
            if(current!=null&&current.camera.project(k.xyz[p],k.xyz[p+1],k.xyz[p+2],uvz)){
                int j=cell(uvz,current.cols,current.rows);
                float d=current.depth[j],delta=d-uvz[2];
                if(d>0){
                    boolean similar=distance(rgb(current.rgba,j,current.cols,current.rows),rgb(k.rgba,i,k.w,k.h))<78;
                    if(Math.abs(delta)<.045f+(.05f+(similar?.12f:0))*uvz[2]){
                        covered=true;hits++;
                    }else if(delta>0&&!similar&&current.confirmed.get(j)){
                        farther=true;
                        if(++k.miss[i]>=3){k.valid.clear(i);k.features.clear(i);points--;changes++;continue;}
                    }
                }
            }
            if(!farther)k.miss[i]=0;
            if(!covered)bits.set(i);
        }
        if(hits>=Math.max(40,k.valid.cardinality()/4))k.lastSeen=serial;
        return bits;
    }

    List<DepthMap.Surface> merge(List<DepthMap.Surface> local,DepthCamera view){
        serial++;visible=0;
        DepthMap.Surface current=local.isEmpty()||local.get(0).camera!=view?null:local.get(0);
        if(current!=null&&!loop.pending())retain(current);
        if(keys.isEmpty())return local;
        List<DepthMap.Surface> out=new ArrayList<>(local);
        for(Iterator<Key> it=keys.iterator();it.hasNext();){
            Key k=it.next();
            BitSet bits=uncovered(k,current);
            if(k.valid.cardinality()<32){points-=k.valid.cardinality();it.remove();continue;}
            k.append(out,bits);
            if(k.draw!=null)visible+=k.draw.points.length;
        }
        return out;
    }
    RoomLoop.Transform align(DepthCamera view,float[] z,float[] rays,byte[] rgba,int w,int h){
        return loop.align(keys,serial,view,z,rays,rgba,w,h);
    }
}
