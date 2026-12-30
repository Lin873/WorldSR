package org.worldsr;

import java.nio.FloatBuffer;
import java.util.*;
import java.io.*;
import org.worldsr.WireMap.V;

public class DepthTest {
    private static final double[] K={440,440,320,240,0,0,0,0,0};
    private static final float[] depth=new float[65536];
    private static final byte[] color=new byte[65536*4];
    private static final List<Target> empty=Collections.emptyList();
    private static final Pose pose=new Pose(0,0,0,0,0,true);
    static DepthCamera shot(int generation,int height,double yaw){
        double c=Math.cos(yaw),s=Math.sin(yaw);
        double[] a=new double[10+3*80];
        a[0]=80;a[4]=s;a[5]=c;a[7]=c;a[8]=-s;
        Navigation nav=new Navigation();
        // Session frame is fixed, even as the next shot turns.
        nav.accept(new double[]{80,0,0,0,0,1,0,1,0,0},0,pose);
        for(int i=0;i<80;i++){
            double u=(i%10+.5)/10,v=(i/10+.5)/8;
            double d=u<.5?1:2;
            double x=(u-.5)*640/440*d;
            int j=10+3*i;
            a[j]=s*d+c*x;a[j+1]=c*d-s*x;a[j+2]=-(v-.5)*480/440*d;
        }
        return new DepthCamera(640,480,0,height,generation,K,pose,nav,a,a.length);
    }
    static void projection(){
        for(int angle:new int[]{0,90,180,270}){
            double[] distortion={400,400,318,241,-.17,.04,.001,.002,-.003};
            DepthCamera cam=new DepthCamera(640,480,angle,130,0,distortion,pose,null,null,0);
            V ray=cam.ray(.28,.62);
            V p=cam.lens.eye.add(ray.mul(2));
            float[] uvz=new float[3];
            assert p.x<0&&p.y<cam.lens.eye.y;
            assert cam.project(p.x,p.y,p.z,uvz);
            assert Math.abs(uvz[0]-.28)<1e-4&&Math.abs(uvz[1]-.62)<1e-4&&Math.abs(uvz[2]-2)<1e-4;
            int[] pixels=new int[320*320];
            for(int i=0;i<pixels.length;i++){
                if(Math.abs(i%320-159.5)<160*cam.spanU&&Math.abs(i/320-159.5)<160*cam.spanV)pixels[i]=0xff739a42;
            }
            FloatBuffer input=FloatBuffer.allocate(3*65536);
            byte[] texture=DepthMap.prepare(pixels,cam,input);
            assert input.remaining()==3*65536&&input.get()==0;
            for(int i=0;i<texture.length;i+=4)assert texture[i]==115&&texture[i+3]==-1;
        }
        Viewpoint v=new Viewpoint(pose,pose,.56f,0);
        Viewpoint moved=v.orbit(1,.3f,1.5f);
        assert moved.actor==v.actor&&moved.camera.yaw==1&&moved.zoom>v.zoom&&moved.sin>v.sin;
    }
    static void robustness(){
        float[] p=new float[60],z=new float[60];
        int[] groups=new int[60];
        for(int i=0;i<p.length;i++){
            groups[i]=1<<(i%8);
            p[i]=i+10;z[i]=i%4==0?6:1/(.02f*p[i]+.09f);
        }
        DepthScale fit=DepthScale.fit(p,z,groups,60);
        assert fit!=null&&fit.hits>=44&&Math.abs(fit.metres(20)-1/.49)<.05;
        assert DepthScale.fit(p,z,groups,7)==null;
        Arrays.fill(groups,1);assert DepthScale.fit(p,z,groups,60)==null;
        Arrays.fill(z,1);assert DepthScale.fit(p,z,groups,60)==null;
        assert fit.metres(Float.NaN)==0&&fit.metres(-30)==0;
    }
    static void stored(DepthMap.State state)throws IOException{
        Snapshot snapshot=new Snapshot(state,pose,.56f);
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        snapshot.write(output);
        byte[] content=output.toByteArray();
        Snapshot loaded=Snapshot.read(new ByteArrayInputStream(content));
        assert loaded.map.points==state.points&&loaded.map.faces==state.faces;
        assert loaded.map.patches.size()==state.patches.size()&&loaded.zoom==.56f;
        for(int i=0;i<state.patches.size();i++){
            DepthMap.Surface a=state.patches.get(i),b=loaded.map.patches.get(i);
            assert a.confirmed.equals(b.confirmed);
            assert Arrays.equals(a.splats,b.splats);
            assert Arrays.equals(a.triangles,b.triangles);
            for(short j:a.points){
                for(int k=0;k<5;k++)assert a.vertices[j*5+k]==b.vertices[j*5+k];
                int x=(int)(a.vertices[5*j+3]*256),y=(int)(a.vertices[5*j+4]*256);
                assert a.rgba[4*(256*y+x)]==b.rgba[4*(256*y+x)];
            }
        }
        for(int end:new int[]{4,content.length/2,content.length-1}){
            try{
                Snapshot.read(new ByteArrayInputStream(content,0,end));
                throw new AssertionError("Truncated scene accepted");
            }catch(IOException expected){}
        }
    }
    public static void main(String[] args)throws Exception{
        projection();robustness();
        new Random(22).nextBytes(color);
        DepthMap map=new DepthMap();
        DepthCamera start=new DepthCamera(640,480,0,130,0,K,pose,null,null,0);
        assert map.update(start,depth,color,empty).points==0;
        for(int i=0;i<depth.length;i++)depth[i]=i%256<128?90:40;
        DepthMap.State preview=map.update(start,depth,color,empty);
        assert preview.renderStyle(2)==1&&preview.renderStyle(0)==0;
        assert preview.scale.hits==0&&preview.patches.size()==1;
        DepthMap.State one=map.update(shot(0,130,0),depth,color,empty);
        assert one.renderStyle(2)==2;
        assert one.scale.hits==80&&one.patches.size()==1&&one.faces>10000;
        DepthMap.Surface surface=one.patches.get(0);
        for(int i=0;i<surface.triangles.length;i+=3){
            float d=surface.depth[surface.triangles[i]];
            assert d==surface.depth[surface.triangles[i+1]]&&d==surface.depth[surface.triangles[i+2]];
        }
        for(int i=0;i<10;i++){
            DepthMap.State repeat=map.update(shot(0,130,0),depth,color,empty);
            assert repeat.patches.size()==1&&repeat.points==one.points;
        }
        assert map.room.size()==1;
        int saved=map.room.points;
        DepthMap.State lost=map.update(start,depth,color,empty);
        assert map.room.points==saved&&map.room.serial==11;
        assert lost.scale==null&&lost.points==one.points;
        assert map.surfels.integrations()==11; // uncalibrated preview and hold do not age the map
        DepthMap.State turned=map.update(shot(0,130,Math.PI/2),depth,color,empty);
        stored(turned);
        assert turned.patches.size()==2&&turned.points>one.points;
        assert map.update(shot(1,130,Math.PI/2),depth,color,empty).patches.size()==1;
        assert map.surfels.integrations()==1&&map.room.size()==0;
        assert map.update(shot(1,160,0),depth,color,empty).patches.size()==1;
        Target person=new Target(0,.3f,.3f,.6f,.6f,.9f,.7f);
        DepthMap.State masked=new DepthMap().update(shot(0,130,0),depth,color,Collections.singletonList(person));
        assert masked.points<one.points&&masked.scale.hits>0;
        assert surface.points.length==one.points;
        System.out.println("Depth, masks, reprojection, occlusion cuts, reset, gestures OK");
    }
}
