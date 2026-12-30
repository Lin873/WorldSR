package org.worldsr;

import android.content.Context;
import android.opengl.GLSurfaceView;
import static android.opengl.GLES20.*;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** CPU projection with a single, immutable camera snapshot per GL frame. */
final class SpaceView extends GLSurfaceView implements GLSurfaceView.Renderer {
    static final float F=.77f;
    volatile float zoom=F;
    private Viewpoint view;
    private static final class Frame {
        final List<Target> objects;
        final List<Pose> path;
        final Viewpoint view;
        final List<Boundaries.Wall> walls;
        final WireMap.Mesh mesh;
        final DepthMap.State map;
        final int style;
        final Target.Models models;
        Frame(List<Target> objects,List<Pose> path,Viewpoint view,List<Boundaries.Wall> walls,WireMap.Mesh mesh,DepthMap.State map,int style,Target.Models models){
            this.walls=walls;this.mesh=mesh;this.style=style;this.map=map;
            this.objects=objects;this.path=path;this.view=view;this.models=models;
        }
    }
    private volatile Frame frame=new Frame(Collections.emptyList(),Collections.emptyList(),
            new Viewpoint(Pose.HOME,Pose.HOME,F,0),Collections.emptyList(),WireMap.Mesh.EMPTY,DepthMap.State.EMPTY,0,Target.Models.AUTO);
    static float modelHeight(int id){
        switch(id){
            case 81:return 1.75f;
            case 0:return 1.74f;
            case 61:case 62:return .95f;
            case 66:return Supports.TABLE;
            case 71:return .49f;
            case 72:return .28f;
            case 73:case 74:case 75:case 76:case 83:return .06f;
            case 46:case 43:return .25f;
            case 2:case 5:case 7:return 1.34f;
            default:return .55f;
        }
    }
    private final FloatBuffer data=ByteBuffer.allocateDirect(1024*1024)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int program,pos,tint;
    private float cosine=1,sine;
    private float aspect,ox,oz,fade;
    SpaceView(Context ctx){
        super(ctx);
        setEGLContextClientVersion(2);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }
    void show(List<Target> list,List<Pose> path,Viewpoint camera,List<Boundaries.Wall> walls,WireMap.Mesh mesh,DepthMap.State map,int style,Target.Models models){
        frame=new Frame(new ArrayList<>(list),path,camera,walls,mesh,map,style,models);
        requestRender();
    }
    private int compile(int type,String code){
        int shader=glCreateShader(type);
        glShaderSource(shader,code);
        glCompileShader(shader);
        int[] ok=new int[1];
        glGetShaderiv(shader,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }
    private TwinRenderer twin;
    private PhotoResolve photo;
    volatile boolean unavailable;
    volatile int renderRate;
    private int frames;
    private long since;
    public void onSurfaceCreated(GL10 unused,EGLConfig config){
        twin=null;photo=new PhotoResolve();unavailable=false;since=0;frames=0;
        program=glCreateProgram();
        glAttachShader(program,compile(GL_VERTEX_SHADER,
            "attribute vec3 a; attribute vec3 rgb; varying lowp vec3 v;"+
            "void main(){gl_Position=vec4(a.xy,a.z-1.0,a.z);v=rgb;}"));
        glAttachShader(program,compile(GL_FRAGMENT_SHADER,
            "precision mediump float; varying lowp vec3 v; void main(){gl_FragColor=vec4(v,1.0);}"));
        glLinkProgram(program);
        int[] ok=new int[1];
        glGetProgramiv(program,GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
        pos=glGetAttribLocation(program,"a");
        tint=glGetAttribLocation(program,"rgb");
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glClearColor(.963f,.973f,.985f,1);
    }
    public void onSurfaceChanged(GL10 unused,int w,int h){
        glViewport(0,0,w,h);
        aspect=h/(float)w;
    }
    private void vertex(float x,float y,float z,int color,float shade){
        float rx=x*cosine+z*sine;
        z=z*cosine-x*sine;
        x=rx;
        float d=view.depth(y,z+oz);
        data.put(2*view.zoom*aspect*(x+ox))
            .put((1-2*view.pivot)*d+2*view.zoom*view.up(y,z+oz)).put(d);
        data.put(.963f+(shade*(color>>16)/255-.963f)*fade);
        data.put(.973f+(shade*((color>>8)&255)/255-.973f)*fade);
        data.put(.985f+(shade*(color&255)/255-.985f)*fade);
    }
    private void flush(int mode){
        int n=data.position()/6;
        if(n==0)return;
        data.position(0);
        glVertexAttribPointer(pos,3,GL_FLOAT,false,24,data);
        data.position(3);
        glVertexAttribPointer(tint,3,GL_FLOAT,false,24,data);
        glDrawArrays(mode,0,n);
        data.clear();
    }
    static final int[] faces={0,1,3,0,3,2,4,5,7,4,7,6,0,2,6,0,6,4,1,3,7,1,7,5,2,3,7,2,7,6,0,1,5,0,5,4};
    static final float[] light={.88f,.81f,.79f,.73f,1,.67f};
    private float lift;
    private void box(float x,float base,float z,float w,float h,float length,int color){
        if(data.remaining()<216)flush(GL_TRIANGLES);
        for(int i=0;i<faces.length;i++){
            int v=faces[i];
            vertex(x+((v&1)-.5f)*w,base+lift+((v>>1)&1)*h,z+((v>>2)-.5f)*length,color,light[i/6]+(i<24?.055f*(i<12?cosine:sine)*(i/6%2==0?1:-1):0));
        }
    }
    private void model(Target t){
        // Models face local -Z. Convert from forward-relative heading.
        cosine=-(float)Math.cos(t.yaw);
        sine=-(float)Math.sin(t.yaw);
        ox=t.x;oz=t.z;fade=t.opacity;lift=t.baseY;
        int white=0xf9fcff,steel=0xb6c5d6,dark=0x53687c,blue=0x3795ff;
        float w=t.id==62?1.85f:t.id==66?Supports.WIDTH:.54f;
        boolean car=t.id==2||t.id==5||t.id==7;
        float width=car?1.7f:w,length=car?2.82f:t.id==62||t.id==66?.88f:.54f;
        if(Supports.small(t.id)){
            boolean wide=t.id==72||t.id==75;
            box(0,0,0,wide?.39f:.19f,.006f,wide?.246f:.19f,0xc6d4e1);
        }else{
        box(.04f,0,.06f,width+.16f,.004f,length+.16f,0xeaf0f6);
        box(.02f,.004f,.03f,width+.05f,.005f,length+.05f,0xd5dee8);
        }
        switch(t.id){
            case 0:
                box(0,1.47f,0,.23f,.26f,.23f,blue);
                box(0,1.51f,-.118f,.185f,.135f,.033f,0xc9e8ff);
                box(0,1.54f,-.14f,.15f,.039f,.02f,0x24508b);
                box(0,1.04f,.145f,.31f,.32f,.11f,0x275ea5);
                for(int i=-1;i<=1;i+=2)box(i*.105f,.012f,-.047f,.16f,.105f,.29f,0x235286);
                box(0,.79f,0,.37f,.64f,.24f,blue);
                for(int i=-1;i<=1;i+=2){
                    box(i*.105f,.01f,0,.15f,.8f,.18f,0x337bd1);
                    box(i*.245f,.76f,0,.095f,.6f,.15f,blue);
                }
                break;
            case 61:case 66:
                float h=t.id==61?.42f:Supports.TABLE-.08f;
                float d=t.id==61?.5f:Supports.DEPTH;
                for(int i=-1;i<=1;i+=2)for(int j=-1;j<=1;j+=2)
                    box(i*(w/2-.055f),.01f,j*(d/2-.05f),.055f,h,.055f,steel);
                box(0,h,0,w,.08f,d,white);
                if(t.id==61){
                    box(0,.5f,-.025f,.49f,.045f,.42f,0xc9dfef);
                    for(int i=-1;i<=1;i+=2)box(i*.21f,.5f,.215f,.045f,.42f,.05f,dark);
                    box(0,.68f,.205f,w,.26f,.075f,white);
                    box(0,.7f,.16f,.46f,.2f,.035f,0xc9dfef);
                }
                break;
            case 62:case 64:
                box(0,.05f,0,1.86f,.32f,.87f,steel);
                box(0,.36f,.36f,1.86f,.57f,.18f,white);
                for(int i=-1;i<=1;i+=2){
                    box(i*.39f,.36f,-.07f,.76f,.14f,.66f,white);
                    box(i*.86f,.36f,0,.15f,.33f,.86f,white);
                }
                break;
            case 2:case 5:case 7:
                box(0,.17f,0,1.62f,.64f,2.8f,white);
                box(0,.35f,-1.41f,.8f,.18f,.05f,dark);
                for(int i=-1;i<=1;i+=2){
                    box(i*.57f,.55f,-1.41f,.35f,.11f,.06f,0xffebaf);
                    box(i*.55f,.53f,1.41f,.39f,.13f,.06f,0xf25158);
                    box(i*.7f,.85f,.08f,.05f,.44f,.08f,steel);
                }
                box(0,.81f,.12f,1.4f,.48f,1.65f,dark);
                box(0,1.29f,.12f,1.42f,.05f,1.7f,white);
                for(int i=-1;i<=1;i+=2)for(int j=-1;j<=1;j+=2)
                    box(.78f*i,0,j*.91f,.15f,.43f,.46f,dark);
                break;
            case 72:
                box(0,.006f,0,.37f,.021f,.235f,steel);
                box(0,.027f,.024f,.318f,.004f,.099f,dark);
                box(0,.027f,-.065f,.115f,.002f,.058f,0x8398ae);
                box(0,.023f,.108f,.37f,.244f,.017f,0x344859);
                box(0,.04f,.097f,.343f,.209f,.006f,0x4799e4);
                break;
            case 73:case 74:case 76:box(0,.006f,0,.086f,.03f,.151f,dark);break;
            case 75:box(0,.006f,0,.38f,.035f,.14f,steel);break;
            case 83:box(0,.006f,0,.17f,.043f,.22f,blue);break;
            case 45:case 50:box(0,.006f,0,.16f,.135f,.16f,white);break;
            case 81:
                box(0,0,0,.72f,1.74f,.66f,steel);
                box(0,.61f,-.335f,.715f,1.12f,.035f,white);
                box(0,.035f,-.335f,.715f,.555f,.035f,white);
                box(-.25f,.71f,-.375f,.03f,.42f,.045f,dark);break;
            case 71:
                box(0,.01f,0,.64f,.04f,.4f,steel);
                box(0,.05f,.16f,.64f,.42f,.05f,dark);break;
            case 43:case 46:box(0,.01f,0,.14f,.23f,.14f,white);break;
            default:box(0,.01f,0,.45f,.54f,.45f,steel);
        }
    }
    private void skyVertex(float x,float y,float shade){
        // Far background, beyond the ground grid.
        data.put(64*x).put(64*y).put(64);
        data.put(.96f-.095f*shade).put(.975f-.05f*shade).put(.995f);
    }
    private void sky(){
        float horizon=1-2*view.pivot+2*view.zoom*view.sin/view.cos;
        if(horizon>=1.34f)return;
        if(horizon>1){
            float shade=(1.34f-horizon)/.34f;
            skyVertex(-1,1,shade);skyVertex(1,1,shade);skyVertex(-1,horizon-.34f,0);
            skyVertex(1,1,shade);skyVertex(1,horizon-.34f,0);skyVertex(-1,horizon-.34f,0);
            flush(GL_TRIANGLES);return;
        }
        skyVertex(-1,1,0);skyVertex(1,1,0);skyVertex(-1,horizon,1);
        skyVertex(1,1,0);skyVertex(1,horizon,1);skyVertex(-1,horizon,1);
        skyVertex(-1,horizon,1);skyVertex(1,horizon,1);skyVertex(-1,horizon-.34f,0);
        skyVertex(1,horizon,1);skyVertex(1,horizon-.34f,0);skyVertex(-1,horizon-.34f,0);
        flush(GL_TRIANGLES);
    }
    private void floor(){
        // All lines pass through integer WORLD coordinates, including on turns.
        Pose eye=view.camera;
        cosine=eye.cos;sine=-eye.sin;
        ox=eye.right(0,0);oz=eye.forward(0,0);
        int cx=(int)Math.floor(eye.x),cz=(int)Math.floor(eye.z);
        for(int i=-18;i<=18;i++){
            int x=cx+i,z=cz+i;
            int a=x==0?0x93b7d6:x%5==0?0xb1c3d6:0xc2d1df;
            int b=z==0?0x93b7d6:z%5==0?0xb1c3d6:0xc2d1df;
            for(int j=-18;j<18;j++){
                fade=Math.max(0,Math.min(1,(17-(float)Math.hypot(i,j))/10));
                vertex(x,0,cz+j,a,1);vertex(x,0,cz+j+1,a,1);
                vertex(cx+j,0,z,b,1);vertex(cx+j+1,0,z,b,1);
            }
        }
        flush(GL_LINES);
        // Darker crosses at two-metre intervals make motion visible on fine screens.
        fade=1;
        for(int x=cx-9;x<=cx+9;x++)for(int z=cz-9;z<=cz+9;z++){
            if(x%2!=0||z%2!=0)continue;
            fade=Math.max(0,1-(float)Math.hypot(x-eye.x,z-eye.z)/10);
            box(x,0,z,.16f,.003f,.025f,0x7698b6);
            box(x,0,z,.025f,.003f,.16f,0x7698b6);
        }
    }
    private void ring(float radius,float width,int color){
        for(int i=0;i<48;i++){
            double angle=i*Math.PI/24;
            float a=(float)Math.cos(angle),b=(float)Math.sin(angle);
            float c=(float)Math.cos(angle+Math.PI/24),d=(float)Math.sin(angle+Math.PI/24);
            float inner=radius-width;
            vertex(a*radius,.018f,b*radius,color,1);vertex(c*radius,.018f,d*radius,color,1);
            vertex(a*inner,.018f,b*inner,color,1);vertex(a*inner,.018f,b*inner,color,1);
            vertex(c*radius,.018f,d*radius,color,1);vertex(c*inner,.018f,d*inner,color,1);
        }
    }
    private void body(float x,float y,float z,float w,float h,float l,int color){
        float k=.84f;
        box(k*x,k*y,k*z,k*w,k*h,k*l,color);
    }
    private void walker(List<Pose> path,RoomLoop.Transform correction){
        Pose eye=view.camera,actor=view.actor;
        cosine=1;sine=0;
        ox=eye.right(0,0);oz=eye.forward(0,0);fade=1;
        ring(.27f,.048f,0x678eae);
        for(int i=0;i<path.size();i++){
            Pose step=correction.pose(path.get(i));
            ox=eye.right(step.x,step.z);oz=eye.forward(step.x,step.z);
            fade=.27f+.62f*(i+1)/path.size();
            box(0,.005f,0,.105f,.008f,.105f,0x2383d2);
        }
        flush(GL_TRIANGLES);
        float turn=actor.yaw-eye.yaw;
        cosine=(float)Math.cos(turn);sine=(float)Math.sin(turn);
        ox=eye.right(actor.x,actor.z);oz=eye.forward(actor.x,actor.z);
        fade=1;
        ring(.46f,.46f,0xd4e9ff);ring(.46f,.026f,0x4899ec);
        for(int i=-1;i<=1;i+=2){
            vertex(i*.27f,.02f,.56f,0x1672da,1);
            vertex(i*.53f,.02f,.22f,0x1672da,1);
            vertex(i*.34f,.02f,.35f,0x1672da,1);
        }
        // Compact third-person figure, visor forward and backpack toward the camera.
        float s=view.stridePhase;
        for(int i=-1;i<=1;i+=2){
            body(.092f*i,.03f,.09f*s*i,.14f,.44f,.16f,0x204f85);
            body(.092f*i,.024f,.05f+.145f*s*i,.15f,.095f,.24f,0x143c6a);
            body(.23f*i,.48f,-.11f*s*i,.105f,.38f,.15f,0x368ff2);
        }
        body(0,.44f,0,.37f,.46f,.24f,0x1677df);
        body(0,.51f,-.145f,.29f,.31f,.105f,0x144d92);
        body(0,.7f,-.202f,.21f,.035f,.02f,0x86dbff);
        body(0,.91f,0,.29f,.26f,.26f,0x2386ed);
        body(0,.985f,.135f,.235f,.10f,.033f,0x123c66);
        body(0,1.17f,0,.25f,.02f,.21f,0x71bfff);
    }
    private void boundaries(List<Boundaries.Wall> walls){
        for(Boundaries.Wall wall:walls){
            Pose eye=view.camera;
            ox=eye.right(wall.x,wall.z);oz=eye.forward(wall.x,wall.z);
            cosine=(float)Math.cos(wall.angle-eye.yaw);
            sine=(float)Math.sin(wall.angle-eye.yaw);
            // Low cutaway, not a claim about measured wall height.
            float h=oz<0?.06f:.39f;
            fade=.66f;
            box(0,.008f,0,wall.length,h,.055f,0x98bbc7);
            fade=1;
            box(0,h+.008f,0,wall.length,.026f,.061f,0x29828e);
            for(int i=-1;i<=1;i+=2)
                box(i*(wall.length-.04f)/2,0,0,.04f,h+.04f,.072f,0x367686);
        }
    }
    private void worldVertex(WireMap.V point,int color){
        vertex((float)point.x,(float)point.y,(float)point.z,color,1);
    }
    private void contours(WireMap.Mesh mesh){
        if(mesh.edges.isEmpty()&&mesh.faces.isEmpty())return;
        Pose eye=view.camera;
        cosine=eye.cos;sine=-eye.sin;
        ox=eye.right(0,0);oz=eye.forward(0,0);fade=1;
        // Translucent patches depth-test against solid models without
        // blocking the actor or the far edges of an open structure.
        glDepthMask(false);
        glEnable(GL_BLEND);
        glBlendColor(0,0,0,.24f);
        glBlendFunc(GL_CONSTANT_ALPHA,GL_ONE_MINUS_CONSTANT_ALPHA);
        for(WireMap.V[] q:mesh.faces){
            if(eye.forward((float)(q[0].x+q[2].x)*.5f,(float)(q[0].z+q[2].z)*.5f)<-.3)continue;
            int color=Math.abs(q[0].y-q[2].y)<.10?0x33bab2:0x5496cd;
            worldVertex(q[0],color);worldVertex(q[1],color);worldVertex(q[2],color);
            worldVertex(q[2],color);worldVertex(q[3],color);worldVertex(q[0],color);
        }
        flush(GL_TRIANGLES);
        glBlendColor(0,0,0,.86f);
        glLineWidth(Math.max(1.6f,getWidth()/370f));
        for(WireMap.Edge line:mesh.edges){
            if(eye.forward((float)(line.a.x+line.b.x)*.5f,(float)(line.a.z+line.b.z)*.5f)<-.3)continue;
            worldVertex(line.a,0x087d93);worldVertex(line.b,0x087d93);
        }
        flush(GL_LINES);
        glLineWidth(1);glDisable(GL_BLEND);glDepthMask(true);
    }
    public void onDrawFrame(GL10 unused){
        Frame current=frame;
        view=current.view;
        RoomLoop.Transform correction=current.style==0?RoomLoop.Transform.ID:current.map.correction;
        if(correction!=RoomLoop.Transform.ID){
            view=new Viewpoint(correction.pose(view.camera),correction.pose(view.actor),view.zoom,view.stridePhase,view.overview);
        }
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        long now=android.os.SystemClock.elapsedRealtime();
        if(since==0)since=now;
        if(now-since>=1000){
            renderRate=Math.round(1000f*frames/(now-since));frames=0;since=now;
        }
        frames++;
        boolean show=current.style!=0&&current.map.points>0&&!unavailable;
        if(show&&twin==null)try{twin=new TwinRenderer();}
        catch(RuntimeException e){unavailable=true;show=false;android.util.Log.e("WorldSR","Texture shader",e);}
        boolean process=show&&current.style==2&&current.map.faces>0;
        int w=getWidth(),h=getHeight();
        if(!process)photo.release();
        int target=process?photo.begin(w,h):0;
        if(twin!=null)twin.draw(current.map,view,current.style,aspect,target>0?target:h,target>0);
        if(target>0)photo.repair();
        glUseProgram(program);
        glEnableVertexAttribArray(pos);
        glEnableVertexAttribArray(tint);
        data.clear();
        if(target==0)sky();
        // Both settings share the same projection, measured depth and floor.
        // The photo switch covers all detections, never the local walker.
        floor();
        flush(GL_TRIANGLES);
        if(!show)boundaries(current.walls);
        flush(GL_TRIANGLES);
        walker(current.path,correction);
        for(Target t:current.objects)if((view.overview||t.z>-.85f)&&current.models.draws(t.id,show))model(t);
        lift=0;
        flush(GL_TRIANGLES);
        if(!show)contours(current.mesh);
        if(target>0){
            glBindFramebuffer(GL_FRAMEBUFFER,0);
            glViewport(0,0,w,h);
            sky();
            glDisableVertexAttribArray(pos);
            glDisableVertexAttribArray(tint);
            photo.present();
        }
    }
}
