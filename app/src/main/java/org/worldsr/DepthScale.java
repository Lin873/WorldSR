package org.worldsr;

import java.util.Arrays;

/** Fit inverse metres = a * MiDaS + b independently for each exposure.
 * RANSAC on relative error, refit on the consensus, then check coverage.
 * A fronto-parallel wall alone does not constrain both unknowns. */
final class DepthScale {
    final double slope,bias;
    final int hits;
    final float residual;
    DepthScale(double a,double b,int n,float error){
        slope=a;bias=b;hits=n;residual=error;
    }
    float metres(float value){
        double z=1/(slope*value+bias);
        return z>=.27&&z<=8?(float)z:0;
    }
    static DepthScale relative(float[] depth){
        float[] sample=new float[1024];
        int n=0;
        for(int i=0;i<depth.length;i+=64){
            float v=depth[i];
            if(Float.isFinite(v))sample[n++]=v;
        }
        if(n<900)return null;
        Arrays.sort(sample,0,n);
        float lo=sample[n/50],hi=sample[n-1-n/50];
        if(!(hi-lo>1e-5))return null;
        double a=1.15/(hi-lo);
        return new DepthScale(a,.24-a*lo,0,0);
    }
    static DepthScale fit(float[] prediction,float[] z,int[] sectors,int n){
        if(n<10)return null;
        double a=0,b=0,best=0;
        for(int trial=0;trial<128;trial++){
            int i=(trial*37+trial/7)%n,j=(trial*71+trial/3+1)%n;
            if(Math.abs(z[i]-z[j])<.15*Math.max(z[i],z[j]))continue;
            double m=(1./z[i]-1./z[j])/(prediction[i]-prediction[j]);
            if(!(m>0&&Double.isFinite(m)))continue;
            double c=1./z[i]-m*prediction[i],score=0;
            for(int k=0;k<n;k++){
                double e=Math.abs((m*prediction[k]+c)*z[k]-1);
                if(e<.18)score+=1-e*e/(.18*.18);
            }
            if(score>best){best=score;a=m;b=c;}
        }
        if(!(a>0))return null;
        for(int pass=0;pass<3;pass++){
            double xx=0,x=0,y=0,xy=0,w=0,err=0;
            int votes=0,mask=0;
            for(int i=0;i<n;i++){
                double p=prediction[i],q=1./z[i],e=Math.abs((a*p+b)*z[i]-1);
                if(!(e<.18))continue;
                double weight=z[i]*z[i]*Math.min(1,.08/Math.max(e,.001));
                x+=weight*p;y+=weight*q;xx+=weight*p*p;xy+=weight*p*q;w+=weight;
                votes++;mask|=sectors[i];err+=e;
            }
            if(votes<9||votes<.52*n||Integer.bitCount(mask)<3)return null;
            if(pass==2){
                double spread=a*Math.sqrt(Math.max(0,xx/w-x*x/(w*w)));
                if(!(spread>.085*y/w&&err/votes<.10))return null;
                return new DepthScale(a,b,votes,(float)(err/votes));
            }
            a=(w*xy-x*y)/(w*xx-x*x);
            b=(y-a*x)/w;
            if(!(a>0&&Double.isFinite(b)))return null;
        }
        return null;
    }
}
