package org.worldsr;

import java.util.*;

/** Local topology and render-only support. Never create a landmark or fuse
 * an interpolated value into the next observation. */
final class SurfaceRepair {
    static final int STRIDE=11; // centre XYZ, UV and two world space radius vectors
    private static final float[] EMPTY=new float[0];
    private final int[] parent;
    private final byte[] degree;
    private final BitSet confirmed;
    private final int cols;
    private final float[] depth,vertices;
    private final boolean[] mask;
    int count,removed;
    float[] splats=EMPTY;

    // Suppress sub-threshold ripples and isolated spikes. Require two-sided
    // support, and leave real steps, thin edges and masked samples alone.
    static void smooth(float[] d,int w,byte[] rgba,int[] colors,float[] tmp){
        int h=d.length/w;
        for(int i=0;i<d.length;i++){
            int j=4*((int)((i/w+.5f)*256/h)*256+(int)((i%w+.5f)*256/w));
            colors[i]=(rgba[j]&255)<<16|(rgba[j+1]&255)<<8|(rgba[j+2]&255);
        }
        System.arraycopy(d,0,tmp,0,d.length);
        for(int i=w+1;i<d.length-w-1;i++){
            float mid=tmp[i];
            if(mid<=0||i%w==0||i%w==w-1)continue;
            float threshold=.011f+.017f*mid;
            float sum=0,weight=0;
            int pairs=0;
            for(int j=0;j<4;j++){
                int step=j==0?1:j==1?w:j==2?w-1:w+1;
                float a=tmp[i-step],b=tmp[i+step];
                if(a<=0||b<=0||Math.abs(a-b)>threshold)continue;
                int diff=Math.max(delta(colors[i],colors[i-step]),delta(colors[i],colors[i+step]));
                if(diff>=99)continue;
                float mean=.5f*(a+b),dist=Math.abs(mid-mean);
                if(dist>threshold*3)continue;
                float k=(1-diff/100f)*(j<2?1:.65f);
                sum+=mean*k;weight+=k;pairs++;
            }
            if(pairs>=2&&weight>=1){
                float step=sum/weight-mid;
                if(Math.abs(step)<=threshold||pairs==4&&weight>=2.5f)d[i]=mid+step*.63f;
            }
        }
    }
    private static int delta(int a,int b){
        return Math.abs((a>>16)-(b>>16))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
    }
    private int root(int i){
        while(parent[i]>=0){
            if(parent[parent[i]]>=0)parent[i]=parent[parent[i]];
            i=parent[i];
        }
        return i;
    }
    private void join(int a,int b){
        int r=root(a),s=root(b);
        if(r==s)return;
        if(parent[r]>parent[s]){int t=r;r=s;s=t;}
        parent[r]+=parent[s];parent[s]=r;
    }
    // Components are defined by actual depth-gated triangle edges, not UV
    // adjacency. Repeatedly observed small details need less spatial support.
    SurfaceRepair(int w,float[] z,float[] v,boolean[] keep,BitSet stable,short[] faces,int end){
        cols=w;depth=z;vertices=v;mask=keep;confirmed=stable;
        parent=new int[z.length];degree=new byte[z.length];
        Arrays.fill(parent,-1);
        for(int i=0;i<end;i+=3){
            int a=faces[i],b=faces[i+1],c=faces[i+2];
            join(a,b);join(a,c);
        }
        BitSet reliable=new BitSet();
        if(stable!=null)for(int i=stable.nextSetBit(0);i>=0;i=stable.nextSetBit(i+1))reliable.set(root(i));
        for(int i=0;i<end;i+=3){
            int a=faces[i],b=faces[i+1],c=faces[i+2],r=root(a);
            if(-parent[r]<(reliable.get(r)?4:24)){removed++;continue;}
            faces[count++]=(short)a;faces[count++]=(short)b;faces[count++]=(short)c;
            degree[a]++;degree[b]++;degree[c]++;
        }
        if(count==0)return;
        int used=0;
        for(int i=cols;i<z.length-cols;i++){
            if(degree[i]==0||degree[i]>=8||i%cols==0||i%cols==cols-1)continue;
            // Only compensate for short sampling gaps with support on both
            // sides. A visible depth edge must never grow into its neighbour.
            int left=axis(i,-1),right=axis(i,1),up=axis(i,-cols),down=axis(i,cols);
            if(left+right==0||up+down==0)continue;
            if(left==1&&right==1&&up==1&&down==1)continue;
            if(used+STRIDE>splats.length)splats=Arrays.copyOf(splats,Math.max(STRIDE*32,splats.length*2));
            System.arraycopy(v,i*5,splats,used,5);
            if(!vector(i,left,right,1,used+5)||!vector(i,up,down,cols,used+8))continue;
            used+=STRIDE;
        }
        if(used!=splats.length)splats=Arrays.copyOf(splats,used);
    }
    private int axis(int i,int step){
        int limit=confirmed!=null&&confirmed.get(i)?3:2;
        for(int k=1;k<=limit;k++){
            int j=i+k*step;
            if(j<0||j>=depth.length||Math.abs(step)==1&&i/cols!=j/cols)return 0;
            if(!mask[j])continue;
            if(degree[j]==0||Math.abs(depth[j]-depth[i])>.016f+.025f*depth[i])return 0;
            return k;
        }
        return 0;
    }
    private boolean vector(int i,int minus,int plus,int step,int out){
        int a=5*(i-minus*step),b=5*(i+plus*step);
        // At a true discontinuity, extend only as far as the sample's own
        // half-cell. Only a measured opposite side permits a wider footprint.
        float radius=minus==0||plus==0?.5f:Math.max(minus,plus)*.5f+.32f;
        float len=0;
        for(int j=0;j<3;j++){
            float t=(vertices[b+j]-vertices[a+j])/(minus+plus);
            len+=t*t;
            splats[out+j]=radius*t;
        }
        float cap=.005f+.042f*depth[i];
        return len>1e-8f&&len<=cap*cap;
    }
}
