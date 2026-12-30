package org.worldsr;

import static android.opengl.GLES20.*;
import java.nio.*;
import java.util.*;

/** GL-thread only. Indexed triangles and point sprites share the same
 * calibrated vertices, perspective-correct UVs and depth buffer as SR. */
final class TwinRenderer {
    private final int program,pos,uv,eye,projection,lens,tangentU,tangentV,repair,overhead;
    private final Map<byte[],Slot> uploaded=new IdentityHashMap<>();
    private final ByteBuffer scratch=ByteBuffer.allocateDirect(113*113*SurfaceRepair.STRIDE*4).order(ByteOrder.nativeOrder());
    private static final class Slot {
        final int[] texture=new int[1],buffers=new int[3];
        DepthMap.Surface surface;
        Slot(){glGenTextures(1,texture,0);glGenBuffers(3,buffers,0);}
        void delete(){glDeleteTextures(1,texture,0);glDeleteBuffers(3,buffers,0);}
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
                "attribute vec3 a; attribute vec2 tex; varying mediump vec2 v;varying mediump float eyeDepth;"+
                "uniform vec4 eye,projection,lens; varying mediump vec2 section;"+
                "attribute vec3 tu,tv;uniform mediump float repair;varying mediump vec4 ellipse;"+
                "vec2 axis(vec3 t,vec2 slope){float f=dot(t.xz,eye.wz);"+
                "vec2 q=vec2(dot(t.xz,vec2(eye.z,-eye.w)),projection.x*t.y+projection.y*f);"+
                "return q-slope*(projection.x*f-projection.y*t.y);}"+
                "void main(){vec2 p=a.xz-eye.xy;float x=dot(p,vec2(eye.z,-eye.w));"+
                "float z=dot(p,eye.wz);float d=lens.x+projection.x*z-projection.y*a.y;"+
                "float up=projection.x*a.y+projection.y*z;"+
                "gl_Position=vec4(projection.z*x,lens.y*d+projection.w*up,d-1.,d);"+
                "gl_PointSize=clamp(lens.z/max(1.,d),1.5,8.);v=tex;eyeDepth=lens.w>.5?clamp(d/12.,.01,1.):1.;section=vec2(z,a.y);ellipse=vec4(0.);"+
                // Project both world-space tangents using the same perspective
                // as the mesh. The inverse maps sprite pixels to a unit disk.
                "if(repair>.5){vec2 slope=vec2(x,up)/max(.5,d);float scale=repair/max(.5,d);"+
                "vec2 u=axis(tu,slope)*scale,vv=axis(tv,slope)*scale;"+
                "float det=u.x*vv.y-u.y*vv.x;"+
                "float r=clamp(length(vec2(length(u),length(vv))),1.,32.);"+
                "if(abs(det)<.15){gl_Position=vec4(2.,2.,2.,1.);}else{"+
                "ellipse=vec4(vv.y,-vv.x,-u.y,u.x)*(r/det);gl_PointSize=2.*r;"+
                "gl_Position.z+=.035/max(1.,d);}}}"));
        glAttachShader(program,compile(GL_FRAGMENT_SHADER,
                "precision mediump float; varying mediump vec2 v,section;varying mediump float eyeDepth;uniform sampler2D image;"+
                "uniform mediump float repair;varying mediump vec4 ellipse;"+
                "uniform mediump float overhead;"+
                "void main(){if(overhead>.5 ? section.y>2.15 : (section.x<-.55 && section.y>.18))discard;"+
                "if(repair>.5){vec2 q=(gl_PointCoord-.5)*vec2(2.,-2.);"+
                "vec2 local=vec2(dot(q,ellipse.xy),dot(q,ellipse.zw));if(dot(local,local)>1.)discard;}"+
                "gl_FragColor=vec4(texture2D(image,v).rgb,eyeDepth);}"));
        glLinkProgram(program);
        int[] ok=new int[1];glGetProgramiv(program,GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
        pos=glGetAttribLocation(program,"a");uv=glGetAttribLocation(program,"tex");
        tangentU=glGetAttribLocation(program,"tu");tangentV=glGetAttribLocation(program,"tv");
        repair=glGetUniformLocation(program,"repair");
        overhead=glGetUniformLocation(program,"overhead");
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
            if(s.splats.length>0){
                scratch.clear();
                FloatBuffer patch=scratch.asFloatBuffer();
                patch.put(s.splats).flip();
                glBindBuffer(GL_ARRAY_BUFFER,slot.buffers[2]);
                glBufferData(GL_ARRAY_BUFFER,patch.remaining()*4,patch,GL_DYNAMIC_DRAW);
                glBindBuffer(GL_ARRAY_BUFFER,slot.buffers[0]);
            }
            slot.surface=s;
        }
    }
    void draw(DepthMap.State state,Viewpoint view,int style,float aspect,int height,boolean resolve){
        for(Iterator<Slot> it=uploaded.values().iterator();it.hasNext();){
            Slot slot=it.next();
            boolean live=false;
            for(DepthMap.Surface s:state.patches)if(slot.surface.rgba==s.rgba){live=true;break;}
            if(!live){slot.delete();it.remove();}
        }
        if(state.patches.isEmpty()||style==0)return;
        Pose camera=view.camera;
        glUseProgram(program);
        glUniform1f(overhead,view.overview?1:0);
        glUniform4f(eye,camera.x,camera.z,camera.cos,camera.sin);
        glUniform4f(projection,view.cos,view.sin,2*view.zoom*aspect,2*view.zoom);
        glUniform4f(lens,view.distance,1-2*view.pivot,.019f*height*view.zoom,resolve?1:0);
        glUniform1f(repair,0);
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
        // Fill only behind the measured mesh. Sample the supported side's
        // colour instead of interpolating through a missing/occluded texel.
        if(style==2){
            glUniform1f(repair,height*view.zoom);
            glEnableVertexAttribArray(tangentU);glEnableVertexAttribArray(tangentV);
            int stride=4*SurfaceRepair.STRIDE;
            for(DepthMap.Surface s:state.patches){
                if(s.splats.length==0)continue;
                Slot slot=uploaded.get(s.rgba);
                glBindTexture(GL_TEXTURE_2D,slot.texture[0]);
                glBindBuffer(GL_ARRAY_BUFFER,slot.buffers[2]);
                glVertexAttribPointer(pos,3,GL_FLOAT,false,stride,0);
                glVertexAttribPointer(uv,2,GL_FLOAT,false,stride,12);
                glVertexAttribPointer(tangentU,3,GL_FLOAT,false,stride,20);
                glVertexAttribPointer(tangentV,3,GL_FLOAT,false,stride,32);
                glDrawArrays(GL_POINTS,0,s.splats.length/SurfaceRepair.STRIDE);
            }
            glDisableVertexAttribArray(tangentU);glDisableVertexAttribArray(tangentV);
        }
        glDisableVertexAttribArray(pos);glDisableVertexAttribArray(uv);
        glBindBuffer(GL_ARRAY_BUFFER,0);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,0);
        glBindTexture(GL_TEXTURE_2D,0);
    }
}
