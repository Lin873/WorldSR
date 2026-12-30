package org.worldsr;

import java.util.*;

/** Same scene, deliberately inconsistent monocular predictions or VIO scale.
 * The foreground panel and a small box must remain separate from the drape. */
public class SurfaceTest {
    static final double[] K={440,440,320,240,0,0,0,0,0};
    static final Pose HOME=new Pose(0,0,0,0,0,true);
    static final int N=256;
    private static double depth(double u,double v){
        return u<.30?1.35:u>.58&&u<.72&&v>.56&&v<.78?1.1:2.8;
    }
    private static double worldU(double u,double yaw){
        double a=(u-.5)*640/440,c=Math.cos(yaw),s=Math.sin(yaw);
        return .5+(a*c+s)/(c-a*s)*440/640;
    }
    private static double rayZ(double u,double yaw){
        return Math.cos(yaw)-(u-.5)*640/440*Math.sin(yaw);
    }
    static DepthCamera camera(double yaw,double factor,int generation,double advance){
        double c=Math.cos(yaw),s=Math.sin(yaw);
        double turn=Math.abs(yaw)<.2?yaw:0;
        double[] a=new double[10+3*120];
        a[0]=120;a[4]=s;a[5]=c;a[7]=c;a[8]=-s;a[2]=advance;
        Navigation nav=new Navigation();
        nav.accept(new double[]{120,0,0,0,0,1,0,1,0,0},0,HOME);
        for(int i=0;i<120;i++){
            double u=(i%12+.5)/12,v=(i/12+.5)/10;
            double rz=rayZ(u,turn);
            double d=(depth(worldU(u,turn),.5+(v-.5)/rz)-advance)*factor/rz;
            double x=(u-.5)*640/440*d;
            int j=10+i*3;
            a[j]=c*x+s*d;a[j+1]=advance+c*d-s*x;a[j+2]=-(v-.5)*480/440*d;
        }
        return new DepthCamera(640,480,0,130,generation,K,HOME,nav,a,a.length);
    }
    static DepthMap.Surface observe(DepthMap map,double yaw,double factor,int generation,
                                    double advance,double wave,boolean changed){
        float[] prediction=new float[N*N];
        byte[] texture=new byte[N*N*4];
        for(int i=0;i<prediction.length;i++){
            double u=(i%N+.5)/N,v=(i/N+.5)/N;
            double turn=Math.abs(yaw)<.2?yaw:0;
            double rz=rayZ(u,turn);
            u=worldU(u,turn);v=.5+(v-.5)/rz;
            double d=(depth(u,v)-advance)/rz;
            if(d>2)d+=wave*Math.sin(16*u)*Math.cos(5*v);
            prediction[i]=(float)(100/d-10);
            int tone=(int)(100+70*Math.sin(26*u)+25*Math.cos(17*v));
            texture[4*i]=(byte)(changed?0:tone);
            texture[4*i+1]=(byte)(changed?245:30+tone/2);
            texture[4*i+2]=(byte)(changed?12:150);
            texture[4*i+3]=-1;
        }
        DepthMap.State state=map.update(camera(yaw,factor,generation,advance),
                prediction,texture,Collections.emptyList());
        assert state.scale!=null&&state.scale.hits>0;
        return state.patches.get(0);
    }
    static int at(DepthMap.Surface s,double u,double v){
        return (int)(v*s.rows)*s.cols+(int)(u*s.cols);
    }
    static double width(DepthMap.Surface s){
        return s.vertices[at(s,.84,.43)*5]-s.vertices[at(s,.43,.43)*5];
    }
    public static void main(String[] args){
        DepthMap.Surface panel=observe(new DepthMap(),0,1,0,0,.38,false);
        double err=0;int count=0;
        for(short p:panel.points){
            double u=panel.vertices[5*p+3],v=panel.vertices[5*p+4];
            if(u>.38&&u<.91&&v>.12&&v<.84&&depth(u,v)>2){
                err+=Math.abs(panel.depth[p]-2.8);count++;
            }
        }
        double mean=err/count;
        DepthMap scene=new DepthMap();
        double initial=width(observe(scene,0,1,0,0,0,false));
        for(int i=1;i<=9;i++)observe(scene,i*Math.PI/5,1,0,0,0,false);
        double repeat=width(observe(scene,0,.79,0,0,0,false));
        double change=Math.abs(repeat/initial-1);
        System.out.printf(Locale.US,"Drape MAE %.3f m (%d samples), width %.3f -> %.3f m (%.2f%%)%n",
                mean,count,initial,repeat,change*100);
        assert count>2900&&mean<.060;
        assert Math.abs(panel.depth[at(panel,.65,.67)]-1.1)<.10;
        assert Math.abs(panel.depth[at(panel,.20,.50)]-1.35)<.10;
        assert initial>1.55&&change<.04;
        for(int i=0;i<12;i++){
            double w=width(observe(scene,0,i%2==0?1.15:.79,0,0,0,false));
            assert Math.abs(w/initial-1)<.04;
        }
        // Now look at the same two fronto-parallel world planes from a
        // different heading, with changed pixel coordinates and optical Z.
        DepthMap.Surface oblique=observe(scene,.09,.82,0,0,0,false);
        double near=oblique.vertices[at(oblique,.13,.36)*5+2];
        double far=oblique.vertices[at(oblique,.62,.32)*5+2];
        System.out.printf(Locale.US,"5 degree return, world Z %.3f / %.3f m%n",near,far);
        assert Math.abs(near-1.35)<.07&&Math.abs(far-2.8)<.12;
        DepthMap.Surface moved=observe(scene,0,1,0,.27,0,false);
        assert Math.abs(moved.depth[at(moved,.52,.5)]-2.53)<.03;
        assert Math.abs(width(observe(scene,0,.79,1,0,0,false))/initial-.79)<.01;
        DepthMap other=new DepthMap();
        observe(other,0,1,0,0,0,false);
        // A conflicting depth and a fully changed appearance require a
        // second observation before committing the replacement.
        assert Math.abs(width(observe(other,0,.79,0,0,0,true))/initial-1)<.01;
        assert Math.abs(width(observe(other,0,.79,0,0,0,true))/initial-.79)<.01;
    }
}
