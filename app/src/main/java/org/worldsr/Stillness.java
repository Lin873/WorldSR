package org.worldsr;

import java.nio.ByteBuffer;

/** Check fixed image gradients, not just frame-to-frame differences. A slow
 * pan must eventually leave the reference. Never lock on blank frames. */
final class Stillness {
    private static final int COLS=40,ROWS=30;
    private final short[] anchor=new short[COLS*ROWS*2],sample=new short[anchor.length];
    private boolean anchored;
    private long last;
    void reset(){anchored=false;}
    private static int mean(ByteBuffer y,int index,int stride){
        return ((y.get(index)&255)+(y.get(index+1)&255)+
                (y.get(index+stride)&255)+(y.get(index+stride+1)&255)+2)/4;
    }
    boolean matches(ByteBuffer data,int stride,int w,int h,long ms,boolean quiet){
        if(!quiet||w<64||h<64){reset();return false;}
        if(ms-last>180||ms<=last)reset();
        last=ms;
        int textured=0,stable=0,regions=0,active=0,n=0;
        for(int j=0;j<ROWS;j++)for(int i=0;i<COLS;i++){
            int x=4+(w-12)*i/(COLS-1),y=4+(h-12)*j/(ROWS-1);
            int p=data.position()+y*stride+x;
            int dx=mean(data,p+3,stride)-mean(data,p-3,stride);
            int dy=mean(data,p+3*stride,stride)-mean(data,p-3*stride,stride);
            int ax=anchor[n],ay=anchor[n+1];
            sample[n++]=(short)dx;sample[n++]=(short)dy;
            int contrast=Math.abs(ax)+Math.abs(ay),now=Math.abs(dx)+Math.abs(dy);
            if(now>=24)active++;
            if(Math.max(contrast,now)<24)continue;
            textured++;
            if(Math.abs(dx-ax)+Math.abs(dy-ay)<10+contrast*.24){
                stable++;regions|=1<<(j/10*4+i/10);
            }
        }
        if(anchored&&stable>=32&&Integer.bitCount(regions)>=4&&stable*100>=textured*68)return true;
        anchored=active>=32;
        if(anchored)System.arraycopy(sample,0,anchor,0,n);
        return false;
    }
}
