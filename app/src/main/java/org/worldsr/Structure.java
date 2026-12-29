package org.worldsr;

/** Raw camera pixel coordinates. Only lines and landmarks from the same
 * exposure may vote together. Reapply the lens model for uncorrected YUV. */
final class Structure {
    static final Structure NONE=new Structure(new float[0],0);
    final float[] xy;
    final float tolerance;
    Structure(float[] xy,float tolerance){this.xy=xy;this.tolerance=tolerance;}
    int count(){return xy.length/4;}
    float[] portrait(int w,int h,int angle){
        float side=Math.max(w,h);
        float[] out=new float[xy.length];
        for(int i=0;i<out.length;i+=2){
            float x=(xy[i]+(side-w)/2)/side,y=(xy[i+1]+(side-h)/2)/side;
            out[i]=angle==90?1-y:angle==270?y:angle==180?1-x:x;
            out[i+1]=angle==90?x:angle==270?1-x:angle==180?1-y:y;
        }
        return out;
    }
    int support(double[] a,int i,double[] k){
        if(xy.length==0)return 0;
        double x=a[i]-a[1],y=a[i+1]-a[2],z=a[i+2]-a[3];
        double d=x*a[4]+y*a[5]+z*a[6];
        if(d<.20)return 0;
        double u=(x*a[7]+y*a[8]+z*a[9])/d;
        double v=(x*(a[5]*a[9]-a[6]*a[8])+y*(a[6]*a[7]-a[4]*a[9])+z*(a[4]*a[8]-a[5]*a[7]))/d;
        double rr=u*u+v*v,scale=1+rr*(k[4]+rr*(k[5]+rr*k[8]));
        double px=k[0]*(u*scale+2*k[6]*u*v+k[7]*(rr+2*u*u))+k[2];
        double py=k[1]*(v*scale+2*k[7]*u*v+k[6]*(rr+2*v*v))+k[3];
        int mask=0;
        for(int j=0;j<xy.length;j+=4){
            double dx=xy[j+2]-xy[j],dy=xy[j+3]-xy[j+1];
            double t=((px-xy[j])*dx+(py-xy[j+1])*dy)/(dx*dx+dy*dy);
            t=Math.max(0,Math.min(1,t));
            double ex=px-xy[j]-dx*t,ey=py-xy[j+1]-dy*t;
            if(ex*ex+ey*ey<tolerance*tolerance)mask|=1<<(j/4);
        }
        return mask;
    }
}
