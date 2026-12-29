package org.worldsr;

import java.util.ArrayDeque;

/** Raw values in Android device axes. Interpolate acceleration at gyro timestamps.
 * A camera frame must be bracketed, never extrapolated from stale readings. */
final class ImuBuffer {
    private static final class Reading {
        final long t;
        final float x,y,z;
        Reading(long t,float x,float y,float z){this.t=t;this.x=x;this.y=y;this.z=z;}
    }
    private final ArrayDeque<Reading> gyro=new ArrayDeque<>(),accel=new ArrayDeque<>();
    long last,origin;
    private final long[] start=new long[2];
    private final int[] count=new int[2],hz=new int[2];
    synchronized String rates(){return "加速度 "+hz[0]+" Hz  ·  陀螺仪 "+hz[1]+" Hz";}
    final double[] rows=new double[256*7];
    synchronized void add(boolean gyroscope,long t,float x,float y,float z){
        ArrayDeque<Reading> queue=gyroscope?gyro:accel;
        if(!Float.isFinite(x+y+z)||t<=0||(!queue.isEmpty()&&queue.getLast().t>=t))return;
        int i=gyroscope?1:0;
        if(start[i]==0)start[i]=t;
        else count[i]++;
        if(t-start[i]>=1_000_000_000L){
            hz[i]=(int)Math.round(1e9*count[i]/(t-start[i]));
            count[i]=0;start[i]=t;
        }
        queue.addLast(new Reading(t,x,y,z));
        if(queue.size()>500)queue.removeFirst();
    }
    synchronized int read(long exposure){
        if(gyro.isEmpty()||accel.size()<2||exposure<=last)return 0;
        long end=Math.min(gyro.getLast().t,accel.getLast().t);
        if(end<=exposure)return 0;
        long min=Math.max(exposure-300_000_000L,accel.getFirst().t);
        while(!gyro.isEmpty()&&gyro.getFirst().t<min)gyro.removeFirst();
        if(gyro.isEmpty()||gyro.getFirst().t>exposure)return 0;
        if(origin==0)origin=exposure-1_000_000_000L;
        int count=0;
        for(Reading w:gyro){
            if(w.t>end)return 0;
            if(count++>=256)return -1;
            if(w.t>exposure)break;
        }
        if(gyro.getLast().t<=exposure)return 0;
        for(int i=0;i<count;i++){
            Reading w=gyro.removeFirst();
            Reading a=accel.removeFirst();
            while(accel.getFirst().t<w.t)a=accel.removeFirst();
            Reading b=accel.getFirst();
            accel.addFirst(a);
            if(b.t-a.t>45_000_000L||(last!=0&&(w.t-last>45_000_000L||w.t<=last)))return -1;
            double k=(w.t-a.t)/(double)(b.t-a.t);
            int j=i*7;
            rows[j]=(w.t-origin)*1e-9;
            rows[j+1]=w.x;rows[j+2]=w.y;rows[j+3]=w.z;
            rows[j+4]=a.x+k*(b.x-a.x);
            rows[j+5]=a.y+k*(b.y-a.y);
            rows[j+6]=a.z+k*(b.z-a.z);
            last=w.t;
        }
        return count;
    }
    boolean quiet(int n){
        if(n<2)return false;
        double turns=0,forces=0;
        for(int i=0;i<n*7;i+=7){
            double spin=rows[i+1]*rows[i+1]+rows[i+2]*rows[i+2]+rows[i+3]*rows[i+3];
            double g=Math.sqrt(rows[i+4]*rows[i+4]+rows[i+5]*rows[i+5]+rows[i+6]*rows[i+6]);
            if(spin>.060*.060||Math.abs(g-9.81)>.42)return false;
            turns+=spin;forces+=(g-9.81)*(g-9.81);
        }
        return turns<n*.022*.022&&forces<n*.15*.15;
    }
    void restart(){last=origin=0;}
}
