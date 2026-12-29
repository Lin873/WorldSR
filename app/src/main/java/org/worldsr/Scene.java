package org.worldsr;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

final class Scene extends View {
    static final int ink=0xff202b39,muted=0xff647484,blue=0xff1976ec;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    volatile boolean raw;
    boolean demo;
    String status="";
    List<Target> targets=new ArrayList<>();
    Bitmap input;
    float height;
    Scene(Context c){super(c);}
    void message(String s){status=s;targets.clear();input=null;invalidate();}
    void update(List<Target> list,Bitmap image,long ms,float tilt,int cm){
        targets=new ArrayList<>(list);
        targets.sort((a,b)->Float.compare(b.z,a.z));
        input=image;
        String pose=Float.isFinite(tilt)?"俯角 "+Math.round(Math.toDegrees(tilt))+"°  ·  镜头 "+cm+" cm":"仅按物体大小估距";
        status=pose+"  ·  "+ms+" ms";
        invalidate();
    }
    void sample(){
        float[][] items={{62,-.7f,5},{0,1.05f,3.8f},{66,-.65f,2.7f},{61,.58f,1.65f}};
        targets.clear();
        for(float[] row:items){
            Target obj=new Target((int)row[0],0,0,1,1,1,1);
            obj.x=row[1];obj.z=row[2];targets.add(obj);
        }
        status="模拟数据";invalidate();
    }
    void text(Canvas c,String s,float x,float y,float size,int color,boolean center){
        p.setColor(color);p.setTextSize(size);p.setTextAlign(center?Paint.Align.CENTER:Paint.Align.LEFT);
        c.drawText(s,x,y,p);
    }
    void poly(Canvas c,int color,float... points){
        Path path=new Path();path.moveTo(points[0],points[1]);
        for(int i=2;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);
        path.close();p.setColor(color);c.drawPath(path,p);
    }
    float scale(float z){return 490/(z+3.25f);}
    float ground(float z){return height*(.19f+2.08f/(z+3.25f));}
    @Override protected void onDraw(Canvas c){
        float unit=getWidth()/390f;
        height=getHeight()/unit;
        c.scale(unit,unit);
        c.drawColor(0xfff6f8fa);
        if(!raw){
            p.setColor(0xffdfe5eb);p.setStrokeWidth(.8f);
            for(int i=-14;i<=14;i++)
                c.drawLine(195+i*scale(15),ground(15),195+i*scale(-1),ground(-1),p);
            for(int i=-2;i<=30;i++)c.drawLine(0,ground(i*.5f),390,ground(i*.5f),p);
            p.setShader(new LinearGradient(0,height*.275f,0,height*.55f,0xfff6f8fa,0x00f6f8fa,Shader.TileMode.CLAMP));
            p.setAlpha(255);c.drawRect(0,0,390,height*.56f,p);p.setShader(null);
            poly(c,0x101976ec,195,ground(0),32,ground(10),358,ground(10));
            for(Target obj:targets){
                if(obj.opacity<1)c.saveLayerAlpha(0,0,390,height,(int)(255*obj.opacity));
                drawObject(c,obj);
                if(obj.opacity<1)c.restore();
            }
            float y=ground(0);
            p.setColor(0x241976ec);c.drawCircle(195,y,28,p);
            poly(c,Color.WHITE,195,y-24,215,y+18,195,y+11,175,y+18);
            poly(c,blue,195,y-18,210,y+14,195,y+8,180,y+14);
        }else if(input!=null){
            float top=(height-390)/2;
            c.drawBitmap(input,null,new RectF(0,top,390,top+390),p);
            for(Target a:targets){
                float x=Math.max(0,a.l*390),y=top+a.t*390;
                p.setColor(blue);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);
                c.drawRect(x,y,a.r*390,top+a.b*390,p);p.setStyle(Paint.Style.FILL);
                String label=Target.names[a.id]+" "+Math.round(a.score*100)+"%";
                x=Math.min(x,286);p.setTextSize(13);
                c.drawRect(x,y,x+p.measureText(label)+12,y+21,p);
                text(c,label,x+6,y+15,13,Color.WHITE,false);
            }
        }
        p.setFakeBoldText(true);
        text(c,"WorldSR",22,42,26,ink,false);p.setFakeBoldText(false);
        text(c,demo?"演示场景":raw?"相机识别":"第三人称",23,66,13,muted,false);
        p.setColor(demo?0xffff9e30:blue);c.drawCircle(290,36,4,p);
        text(c,targets.size()+" 个目标",303,41,14,ink,false);
        if(targets.isEmpty() && status.endsWith("ms"))text(c,"请将后摄对准人、椅子或沙发",195,126,15,muted,true);
        text(c,status,195,height-43,14,ink,true);
        text(c,demo?"示例布局 · 相机已关闭":raw?"本地识别  /  置信度 ≥ 42%":"淡色为短时记忆  /  前向距离仅供参考",195,height-19,12,muted,true);
    }
    // Local oblique projection of cuboids, scaled by the virtual camera.
    void box(Canvas c,float x,float y,float w,float h,float depth){
        poly(c,0xffaab7c6,x+w,y,x+w+depth,y-depth,x+w+depth,y-depth-h,x+w,y-h);
        poly(c,0xffffffff,x,y-h,x+depth,y-h-depth,x+w+depth,y-h-depth,x+w,y-h);
        p.setColor(0xffcbd4df);c.drawRoundRect(x,y-h,x+w,y,1,1,p);
    }
    void drawObject(Canvas c,Target a){
        float s=scale(a.z),cx=Math.max(37,Math.min(353,195+a.x*s)),cy=ground(a.z);
        float k=Math.min(1.23f,s/85)*Math.min(1,height/610);
        c.save();c.translate(cx,cy);c.scale(k,k);
        p.setColor(0x190e2135);c.drawOval(-35,-9,38,5,p);
        float top=55;
        switch(a.id){
            case 0:
                p.setColor(0xff4488d8);c.drawCircle(0,-102,10,p);
                c.drawRoundRect(-13,-89,13,-42,8,8,p);
                for(int i:new int[]{-1,1}){
                    c.drawRoundRect(i*7-5,-48,i*7+5,0,5,5,p);
                    c.drawRoundRect(i*17-3,-84,i*17+3,-46,3,3,p);
                }
                top=116;break;
            case 61:case 66:
                float w=a.id==61?36:87;
                for(int i=0;i<2;i++)for(int j=0;j<2;j++)
                    box(c,-w/2-6+i*(w-5)+j*13,-j*13,4,31,2);
                box(c,-w/2-7,-30,w,5,15);
                if(a.id==61)box(c,-25,-35,w,30,4);
                top=a.id==61?70:53;break;
            case 62:case 64:
                box(c,-59,0,105,23,18);box(c,-43,-23,105,29,4);
                box(c,-60,-14,11,23,17);box(c,36,-14,11,23,17);top=60;break;
            case 71:case 72:
                box(c,-30,0,50,4,11);box(c,-20,-12,50,32,3);
                p.setColor(0xff485868);c.drawRect(-18,-42,28,-14,p);break;
            case 46:case 43:
                box(c,-11,0,18,23,5);top=32;break;
            case 2:case 5:case 7:
                box(c,-42,-5,70,22,20);box(c,-19,-27,41,15,12);
                p.setColor(ink);c.drawCircle(-28,-6,7,p);c.drawCircle(13,-6,7,p);top=59;break;
            default:box(c,-22,0,34,35,12);
        }
        c.restore();
        String label=Target.names[a.id]+(a.trackId>0?" #"+a.trackId:"")+String.format(Locale.US,"  ≈%.1fm",a.z);
        p.setTextSize(12);float half=p.measureText(label)/2+8;
        cx=Math.max(half+2,Math.min(388-half,cx));
        float y=cy-top*k-16;
        p.setColor(0xeaffffff);c.drawRoundRect(cx-half,y-14,cx+half,y+8,11,11,p);
        text(c,label,cx,y+1,12,ink,true);
    }
}
