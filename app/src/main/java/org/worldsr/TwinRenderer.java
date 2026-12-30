package org.worldsr;

import static android.opengl.GLES20.*;
import java.nio.*;
import java.util.*;

/** GL-thread only. Indexed triangles and point sprites share the same
 * calibrated vertices, perspective-correct UVs and depth buffer as SR. */
final class TwinRenderer {
    private final int program,pos,uv,eye,projection,lens;
    private final Map<byte[],Slot> uploaded=new IdentityHashMap<>();
    private final ByteBuffer scratch=ByteBuffer.allocateDirect(256*256*4).order(ByteOrder.nativeOrder());
    private static final class Slot {
        final int[] texture=new int[1],buffers=new int[2];
        DepthMap.Surface surface;
        Slot(){glGenTextures(1,texture,0);glGenBuffers(2,buffers,0);}
        void delete(){glDeleteTextures(1,texture,0);glDeleteBuffers(2,buffers,0);}
    }
    private static int compile(int type,String source){
        int id=glCreateShader(type);
        glShaderSource(id,source);glCompileShader(id);
        int[] ok=new int[1];glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }
    TwinRenderer(){
        program=glCreateProgram();
        glAttachShader(program,compile(GL_VERTEX_SHADER,
                "attribute vec3 a; attribute vec2 tex; varying mediump vec2 v;"+
                "uniform vec4 eye,projection,lens; varying mediump vec2 section;"+
                "void main(){vec2 p=a.xz-eye.xy;float x=dot(p,vec2(eye.z,-eye.w));"+
                "float z=dot(p,eye.wz);float d=lens.x+projection.x*z-projection.y*a.y;"+
                "float up=projection.x*a.y+projection.y*z;"+
                "gl_Position=vec4(projection.z*x,lens.y*d+projection.w*up,d-1.,d);"+
                "gl_PointSize=clamp(lens.z/max(1.,d),1.5,8.);v=tex;section=vec2(z,a.y);}"));
        glAttachShader(program,compile(GL_FRAGMENT_SHADER,
                "precision mediump float; varying mediump vec2 v,section;uniform sampler2D image;"+
                "void main(){if(section.x<-.55 && section.y>.18)discard;gl_FragColor=texture2D(image,v);}"));
        glLinkProgram(program);
        int[] ok=new int[1];glGetProgramiv(program,GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
        pos=glGetAttribLocation(program,"a");uv=glGetAttribLocation(program,"tex");
        eye=glGetUniformLocation(program,"eye");projection=glGetUniformLocation(program,"projection");
        lens=glGetUniformLocation(program,"lens");
    }
    private void bind(Slot slot,DepthMap.Surface s){
        glBindTexture(GL_TEXTURE_2D,slot.texture[0]);
        glBindBuffer(GL_ARRAY_BUFFER,slot.buffers[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,slot.buffers[1]);
        if(slot.surface==null){
            scratch.clear();scratch.put(s.rgba).flip();
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,256,256,0,GL_RGBA,GL_UNSIGNED_BYTE,scratch);
            scratch.clear();
            FloatBuffer vertices=scratch.asFloatBuffer();
            vertices.put(s.vertices).flip();
            glBufferData(GL_ARRAY_BUFFER,s.vertices.length*4,vertices,GL_STATIC_DRAW);
        }
        if(slot.surface!=s){
            scratch.clear();
            ShortBuffer indices=scratch.asShortBuffer();
            indices.put(s.points).put(s.triangles).flip();
            glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices.remaining()*2,indices,GL_DYNAMIC_DRAW);
            slot.surface=s;
        }
    }
    void draw(DepthMap.State state,Viewpoint view,int style,float aspect,int height){
        for(Iterator<Slot> it=uploaded.values().iterator();it.hasNext();){
            Slot slot=it.next();
            boolean live=false;
            for(DepthMap.Surface s:state.patches)if(slot.surface.rgba==s.rgba){live=true;break;}
            if(!live){slot.delete();it.remove();}
        }
        if(state.patches.isEmpty()||style==0)return;
        Pose camera=view.camera;
        glUseProgram(program);
        glUniform4f(eye,camera.x,camera.z,camera.cos,camera.sin);
        glUniform4f(projection,view.cos,view.sin,2*view.zoom*aspect,2*view.zoom);
        glUniform4f(lens,Viewpoint.DISTANCE,1-2*Viewpoint.PIVOT,.019f*height*view.zoom,0);
        glEnableVertexAttribArray(pos);glEnableVertexAttribArray(uv);
        glActiveTexture(GL_TEXTURE0);
        for(int i=state.patches.size()-1;i>=0;i--){
            DepthMap.Surface s=state.patches.get(i);
            Slot slot=uploaded.get(s.rgba);
            if(slot==null)uploaded.put(s.rgba,slot=new Slot());
            bind(slot,s);
            glVertexAttribPointer(pos,3,GL_FLOAT,false,20,0);
            glVertexAttribPointer(uv,2,GL_FLOAT,false,20,12);
            if(style==1)glDrawElements(GL_POINTS,s.points.length,GL_UNSIGNED_SHORT,0);
            else glDrawElements(GL_TRIANGLES,s.triangles.length,GL_UNSIGNED_SHORT,2*s.points.length);
        }
        glDisableVertexAttribArray(pos);glDisableVertexAttribArray(uv);
        glBindBuffer(GL_ARRAY_BUFFER,0);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,0);
        glBindTexture(GL_TEXTURE_2D,0);
    }
}
