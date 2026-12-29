package org.worldsr;

import android.content.Context;
import android.opengl.GLSurfaceView;
import static android.opengl.GLES20.*;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Metric scene. Camera looks along +Z, from 3.6 m high and 3.4 m behind. */
final class SpaceView extends GLSurfaceView implements GLSurfaceView.Renderer {
    static final float C=.87462f,S=.48481f,F=.77f;
    static float depth(float y,float z){return (3.4f+z)*C+(3.6f-y)*S;}
    volatile float zoom=F;
    private float frameZoom;
    float screenY(float y,float z){
        return .5f+zoom*((3.6f-y)*C-(3.4f+z)*S)/depth(y,z);
    }
    static float modelHeight(int id){
        switch(id){
            case 0:return 1.74f;
            case 61:case 62:return .95f;
            case 66:return .78f;
            case 71:case 72:return .49f;
            case 46:case 43:return .25f;
            case 2:case 5:case 7:return 1.34f;
            default:return .55f;
        }
    }
    private volatile List<Target> objects=Collections.emptyList();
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
    void show(List<Target> list){
        objects=new ArrayList<>(list);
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
    public void onSurfaceCreated(GL10 unused,EGLConfig config){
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
        float d=depth(y,z+oz);
        data.put(2*frameZoom*aspect*(x+ox)).put(2*frameZoom*((3.4f+z+oz)*S-(3.6f-y)*C)).put(d);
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
    private void box(float x,float base,float z,float w,float h,float length,int color){
        if(data.remaining()<216)flush(GL_TRIANGLES);
        for(int i=0;i<faces.length;i++){
            int v=faces[i];
            vertex(x+((v&1)-.5f)*w,base+((v>>1)&1)*h,z+((v>>2)-.5f)*length,color,light[i/6]+(i<24?.055f*(i<12?cosine:sine)*(i/6%2==0?1:-1):0));
        }
    }
    private void model(Target t){
        // Models face local -Z. Convert from forward-relative heading.
        cosine=-(float)Math.cos(t.yaw);
        sine=-(float)Math.sin(t.yaw);
        ox=t.x;oz=t.z;fade=t.opacity;
        int white=0xf9fcff,steel=0xb6c5d6,dark=0x53687c,blue=0x3795ff;
        float w=t.id==62?1.85f:t.id==66?1.45f:.54f;
        boolean car=t.id==2||t.id==5||t.id==7;
        float width=car?1.7f:w,length=car?2.82f:t.id==62||t.id==66?.88f:.54f;
        box(.04f,0,.06f,width+.16f,.004f,length+.16f,0xeaf0f6);
        box(.02f,.004f,.03f,width+.05f,.005f,length+.05f,0xd5dee8);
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
                float h=t.id==61?.42f:.70f;
                float d=t.id==61?.5f:.86f;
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
            case 71:case 72:
                box(0,.01f,0,.64f,.04f,.4f,steel);
                box(0,.05f,.16f,.64f,.42f,.05f,dark);break;
            case 43:case 46:box(0,.01f,0,.14f,.23f,.14f,white);break;
            default:box(0,.01f,0,.45f,.54f,.45f,steel);
        }
    }
    public void onDrawFrame(GL10 unused){
        frameZoom=zoom;
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glUseProgram(program);
        glEnableVertexAttribArray(pos);
        glEnableVertexAttribArray(tint);
        data.clear();
        cosine=1;sine=0;
        ox=oz=0;fade=1;
        for(int i=-12;i<=12;i++){
            vertex(i,0,-2,0xd6dfe8,1);vertex(i,0,14,0xf5f8fb,1);
        }
        for(int i=-2;i<=14;i++){
            vertex(-12,0,i,0xdde5ec,1);vertex(12,0,i,0xdde5ec,1);
        }
        flush(GL_LINES);
        for(Target t:objects)if(t.z>.05f)model(t);
        flush(GL_TRIANGLES);
    }
}
