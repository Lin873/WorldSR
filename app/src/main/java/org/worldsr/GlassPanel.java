package org.worldsr;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

import java.io.*;

/** The scene uses a separate GL surface. Copy only the material's footprint
 * and apply the upstream shader to that background, keeping text sharp. */
final class GlassPanel extends FrameLayout {
    private final Main host;
    private final ImageView backdrop;
    private final int radius;
    private final boolean dock;
    private final int refreshMs;
    private boolean busy;
    private Bitmap spare;
    private int limit=Integer.MAX_VALUE;
    private final Handler main=new Handler(Looper.getMainLooper());

    GlassPanel(Main host,int radius,boolean dock){
        this(host,radius,dock,180);
    }
    GlassPanel(Main host,int radius,boolean dock,int refreshMs){
        super(host);
        this.refreshMs=refreshMs;
        this.host=host;this.radius=radius;this.dock=dock;
        setElevation(radius*.23f);
        setClipToOutline(true);
        setBackground(wash(0xdfe2effc,0xeaf5faff,0));
        backdrop=new ImageView(host);
        backdrop.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(backdrop,new LayoutParams(-1,-1));
        View veil=new View(host);
        veil.setBackground(wash(dock?0x80ffffff:0xa3f8fcff,dock?0x53e4f1ff:0xaff0f6ff,0xffffffff));
        addView(veil,new LayoutParams(-1,-1));
    }
    void limitHeight(int h){limit=h;}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        if(!dock&&getChildCount()>2){
            int max=Math.min(limit,MeasureSpec.getSize(heightSpec));
            View content=getChildAt(2);
            content.measure(widthSpec,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST));
            heightSpec=MeasureSpec.makeMeasureSpec(content.getMeasuredHeight(),MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthSpec,heightSpec);
    }
    private GradientDrawable wash(int top,int bottom,int edge){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{top,bottom});
        g.setCornerRadius(radius);
        if(edge!=0)g.setStroke(Math.max(1,radius/34),edge);
        return g;
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(w<=0||h<=0)return;
        if(!dock&&isAttachedToWindow()){removeCallbacks(copy);post(copy);}
        if(Build.VERSION.SDK_INT<31)return;
        if(Build.VERSION.SDK_INT>=33){
            try{Glass.apply(backdrop,w,h,radius);return;}
            catch(IOException|RuntimeException|LinkageError failure){
                android.util.Log.w("WorldSR","Glass unavailable",failure);
            }
        }
        Blur.apply(backdrop,radius);
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        post(copy);
    }
    @Override protected void onDetachedFromWindow(){
        removeCallbacks(copy);
        super.onDetachedFromWindow();
    }
    private final Runnable copy=new Runnable(){
        @Override public void run(){
            if(!isAttachedToWindow())return;
            if(dock)postDelayed(this,refreshMs);
            if(busy||!host.resumed||!isShown()||Build.VERSION.SDK_INT<31||getWidth()==0)return;
            if(host.scene.raw||host.dualMode){
                backdrop.setImageDrawable(null);return;
            }
            if(!host.space.getHolder().getSurface().isValid())return;
            int[] view=new int[2],surface=new int[2];
            getLocationOnScreen(view);host.space.getLocationOnScreen(surface);
            int x=view[0]-surface[0],y=view[1]-surface[1];
            Rect crop=new Rect(x,y,x+getWidth(),y+getHeight());
            if(!crop.intersect(0,0,host.space.getWidth(),host.space.getHeight()))return;
            int w=Math.max(1,getWidth()/3),h=Math.max(1,getHeight()/3);
            Bitmap previous=spare;
            Bitmap next=previous!=null&&previous.getWidth()==w&&previous.getHeight()==h?
                    previous:Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            busy=true;
            try{
                PixelCopy.request(host.space,crop,next,status->{
                    busy=false;
                    if(status==PixelCopy.SUCCESS&&isAttachedToWindow()&&!host.scene.raw&&!host.dualMode){
                        android.graphics.drawable.Drawable old=backdrop.getDrawable();
                        spare=old instanceof android.graphics.drawable.BitmapDrawable?
                                ((android.graphics.drawable.BitmapDrawable)old).getBitmap():null;
                        backdrop.setImageBitmap(next);
                    }
                },main);
            }catch(IllegalArgumentException e){busy=false;}
        }
    };
    private static class Blur {
        static RenderEffect effect(int r){
            return RenderEffect.createBlurEffect(r*.24f,r*.24f,Shader.TileMode.CLAMP);
        }
        static void apply(View view,int r){view.setRenderEffect(effect(r));}
    }
    // QmDeve/AndroidLiquidGlassView 1.1.0, MIT notice in the bundled AGSL.
    private static class Glass {
        private static String source;
        static void apply(View view,int w,int h,int r)throws IOException{
            if(source==null){
                StringBuilder text=new StringBuilder();
                try(BufferedReader in=new BufferedReader(new InputStreamReader(
                        view.getContext().getAssets().open("liquidglass_effect.agsl"),"UTF-8"))){
                    String row;
                    while((row=in.readLine())!=null)text.append(row).append('\n');
                }
                source=text.toString();
            }
            RuntimeShader s=new RuntimeShader(source);
            s.setFloatUniform("size",w,h);
            s.setFloatUniform("offset",0,0);
            s.setFloatUniform("cornerRadii",r,r,r,r);
            s.setFloatUniform("refractionHeight",r*.68f);
            s.setFloatUniform("refractionAmount",-r*.47f);
            s.setFloatUniform("depthEffect",.32f);
            s.setFloatUniform("chromaticAberration",.11f);
            s.setFloatUniform("contrast",.04f);
            s.setFloatUniform("whitePoint",.07f);
            s.setFloatUniform("chromaMultiplier",1.35f);
            s.setFloatUniform("tintColor",.95f,.98f,1);
            s.setFloatUniform("tintAlpha",.18f);
            view.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(s,"content"),Blur.effect(r)));
        }
    }
}
