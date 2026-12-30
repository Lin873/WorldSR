package org.worldsr;

import static android.opengl.GLES20.*;
import java.nio.*;

/** Repair the measured photo before drawing any SR geometry. Alpha stores
 * eye depth during repair only. The original depth attachment remains intact
 * for the floor, walker and optional models drawn over the repaired colour. */
final class PhotoResolve {
    private final int[] framebuffer=new int[2],depth=new int[1],texture=new int[2];
    private int width,height,program,position,pixel;
    private boolean disabled;
    private final FloatBuffer quad=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();

    private void compile(int type,String source){
        int shader=glCreateShader(type);
        glShaderSource(shader,source);glCompileShader(shader);
        glAttachShader(program,shader);glDeleteShader(shader);
    }
    private boolean init(){
        program=glCreateProgram();
        compile(GL_VERTEX_SHADER,
                "attribute vec2 a;varying highp vec2 v;"+
                "void main(){v=a*.5+.5;gl_Position=vec4(a,0.,1.);}");
        compile(GL_FRAGMENT_SHADER,
                "precision highp float;varying highp vec2 v;uniform mediump sampler2D image;uniform vec2 pixel;"+
                "void main(){vec4 c=texture2D(image,v);"+
                "if(pixel.x==0.&&pixel.y==0.){gl_FragColor=c;return;}"+
                "if(c.a>0.){gl_FragColor=vec4(c.rgb,pixel.y>0.?1.:c.a);return;}"+
                // Stop at the first observation on each side. Never jump
                // over an occluder. The two distances sum to gap length + 1.
                "vec4 a=vec4(0.),b=vec4(0.);int width=0;"+
                "for(int i=1;i<=12;i++){vec2 stepUV=pixel*float(i);"+
                "if(a.a==0.){a=texture2D(image,v-stepUV);width++;}"+
                "if(b.a==0.){b=texture2D(image,v+stepUV);width++;}"+
                "if(width>13)discard;if(min(a.a,b.a)>0.)break;}"+
                "if(min(a.a,b.a)==0.||max(a.a,b.a)>.995||abs(a.a-b.a)>.014)discard;"+
                "gl_FragColor=vec4((a.rgb+b.rgb)*.5,pixel.y>0.?1.:(a.a+b.a)*.5);}");
        glLinkProgram(program);
        int[] ok=new int[1];glGetProgramiv(program,GL_LINK_STATUS,ok,0);
        if(ok[0]==0){glDeleteProgram(program);program=0;return false;}
        position=glGetAttribLocation(program,"a");pixel=glGetUniformLocation(program,"pixel");
        quad.put(new float[]{-1,-1,1,-1,-1,1,1,1}).flip();
        return true;
    }
    void release(){
        if(width==0&&framebuffer[0]==0&&texture[0]==0&&depth[0]==0)return;
        glDeleteFramebuffers(2,framebuffer,0);
        glDeleteRenderbuffers(1,depth,0);
        glDeleteTextures(2,texture,0);
        framebuffer[0]=framebuffer[1]=texture[0]=texture[1]=depth[0]=width=height=0;
    }
    private void filter(int mode){
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,mode);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,mode);
    }
    private boolean allocate(int w,int h){
        glGenFramebuffers(2,framebuffer,0);
        glGenTextures(2,texture,0);
        glGenRenderbuffers(1,depth,0);
        if(framebuffer[0]==0||framebuffer[1]==0||texture[0]==0||texture[1]==0||depth[0]==0)return false;
        for(int i=0;i<2;i++){
            glBindFramebuffer(GL_FRAMEBUFFER,framebuffer[i]);
            glBindTexture(GL_TEXTURE_2D,texture[i]);
            filter(GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,null);
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture[i],0);
            if(i==0){
                glBindRenderbuffer(GL_RENDERBUFFER,depth[0]);
                glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT16,w,h);
                glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth[0]);
                glBindRenderbuffer(GL_RENDERBUFFER,0);
            }
            if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)return false;
        }
        width=w;height=h;
        glBindTexture(GL_TEXTURE_2D,0);
        return true;
    }
    // Upper bound on both extra storage and per-frame texture lookups.
    // Only the photo layer is scaled. Android controls keep native resolution.
    int begin(int screenW,int screenH){
        if(disabled||screenW<=0||screenH<=0)return 0;
        if(program==0&&!init()){disabled=true;return 0;}
        float scale=Math.min(1f,Math.min(840f/screenW,1680f/screenH));
        int w=Math.max(1,Math.round(scale*screenW)),h=Math.max(1,Math.round(scale*screenH));
        if(width!=w||height!=h){
            release();
            if(!allocate(w,h)){
                glBindFramebuffer(GL_FRAMEBUFFER,0);release();disabled=true;return 0;
            }
        }
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer[0]);
        glViewport(0,0,w,h);
        glClearColor(0,0,0,0);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        return h;
    }
    private void pass(int from,float dx,float dy){
        glBindTexture(GL_TEXTURE_2D,texture[from]);
        glUniform2f(pixel,dx,dy);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    }
    private void bindQuad(){
        glDisable(GL_DEPTH_TEST);
        glUseProgram(program);
        glActiveTexture(GL_TEXTURE0);
        glEnableVertexAttribArray(position);
        glVertexAttribPointer(position,2,GL_FLOAT,false,0,quad);
    }
    void repair(){
        bindQuad();
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer[1]);
        glClear(GL_COLOR_BUFFER_BIT);
        pass(0,1f/width,0);
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer[0]);
        glClear(GL_COLOR_BUFFER_BIT);
        pass(1,0,1f/height);
        // Leave framebuffer 0 of the pair bound. Clear colour only above,
        // so the next geometry pass depth-tests against the measured surface.
        glDisableVertexAttribArray(position);
        glBindTexture(GL_TEXTURE_2D,0);
        glEnable(GL_DEPTH_TEST);
        glClearColor(.963f,.973f,.985f,1);
    }
    void present(){
        bindQuad();
        // The vertical pass writes opaque covered samples and transparent
        // black elsewhere. Linear upsampling therefore uses premultiplied RGB.
        glEnable(GL_BLEND);
        glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glBindTexture(GL_TEXTURE_2D,texture[0]);
        filter(GL_LINEAR);
        pass(0,0,0);
        filter(GL_NEAREST);
        glDisable(GL_BLEND);
        glDisableVertexAttribArray(position);
        glBindTexture(GL_TEXTURE_2D,0);
        glEnable(GL_DEPTH_TEST);
    }
}
