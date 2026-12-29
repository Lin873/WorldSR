package org.worldsr;

import java.util.ArrayDeque;

/** Compare camera timestamps, not arrival times on the handler thread. */
final class FrameStats {
    private final ArrayDeque<Long> first=new ArrayDeque<>(),second=new ArrayDeque<>();
    private final long[] start=new long[2];
    private final int[] frames=new int[2];
    final float[] fps=new float[2];
    final long[] last=new long[2];
    double gap=Double.NaN;
    long paired;
    void record(int channel,long timestamp,long now){
        last[channel]=now;
        if(start[channel]==0)start[channel]=now;
        frames[channel]++;
        long elapsed=now-start[channel];
        if(elapsed>=1000){
            fps[channel]=(frames[channel]-1)*1000f/elapsed;
            start[channel]=now;frames[channel]=1;
        }
        if(timestamp<=0)return;
        ArrayDeque<Long> queue=channel==0?first:second;
        queue.add(timestamp);
        if(queue.size()>6)queue.remove();
        while(!first.isEmpty()&&!second.isEmpty()){
            long delta=first.peek()-second.peek();
            if(Math.abs(delta)>50000000L){
                (delta<0?first:second).remove();
                continue;
            }
            // Wait for the next frame of the older stream before deciding
            // whether it is closer. Never pair a frame twice.
            ArrayDeque<Long> older=delta<0?first:second;
            if(delta!=0 && older.size()<2)break;
            if(delta!=0){
                long old=older.remove();
                long other=delta<0?second.peek():first.peek();
                if(Math.abs(older.peek()-other)<Math.abs(old-other))continue;
                older.addFirst(old);
            }
            first.remove();second.remove();
            gap=Math.abs(delta)/1e6;paired=now;
        }
    }
}
