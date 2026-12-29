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
    final SpaceView space;
    boolean oriented;
    Scene(Context c,SpaceView view){super(c);space=view;}
    void message(String s){status=s;targets.clear();space.show(targets);input=null;invalidate();}
    void update(List<Target> list,Bitmap image,long ms,float tilt,int cm,boolean heading){
        oriented=heading;
        targets=new ArrayList<>(list);
        targets.sort((a,b)->Float.compare(b.z,a.z));
        if(!raw)space.show(targets);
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
        space.show(targets);status="模拟数据";invalidate();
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
    void radar(Canvas c){
        p.setColor(0xedffffff);c.drawCircle(331,111,40,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);
        p.setColor(0xffd5dee9);c.drawCircle(331,111,38,p);c.drawCircle(331,111,19,p);
        p.setStyle(Paint.Style.FILL);
        poly(c,0x201976ec,331,111,312,79,350,79);
        poly(c,blue,331,105,335,115,331,113,327,115);
        for(Target t:targets){
            float k=(float)(35/Math.max(6,Math.hypot(t.x,t.z)));
            p.setColor(t.opacity<1?muted:blue);
            c.drawCircle(331+t.x*k,111-t.z*k,3,p);
        }
    }
    void labels(Canvas c){
        List<RectF> occupied=new ArrayList<>();
        for(int i=targets.size()-1;i>=0;i--){
            Target t=targets.get(i);
            if(t.z<=.05f)continue;
            float h=SpaceView.modelHeight(t.id);
            float x=195+height*SpaceView.F*t.x/SpaceView.depth(h,t.z);
            float y=height*SpaceView.screenY(h,t.z)-13;
            if(x<0||x>390||y<90)continue;
            String label=Target.names[t.id]+(demo?"":" #"+t.trackId)+String.format(Locale.US,"  ≈%.1fm",t.z);
            p.setTextSize(12);
            float half=p.measureText(label)/2+8;
            x=Math.max(half+4,Math.min(386-half,x));
            RectF box=new RectF(x-half,y-12,x+half,y+10);
            for(int j=0;j<3;j++){
                boolean overlap=box.right>285 && box.top<155 && !demo && oriented;
                for(RectF other:occupied)overlap|=RectF.intersects(box,other);
                if(!overlap)break;
                box.offset(0,-24);
            }
            if(box.top<75)continue;
            occupied.add(box);
            p.setColor(0xeaffffff);c.drawRoundRect(box,11,11,p);
            text(c,label,x,box.centerY()+4,12,t.opacity<1?muted:ink,true);
        }
    }
    @Override protected void onDraw(Canvas c){
        float unit=getWidth()/390f;
        height=getHeight()/unit;
        c.scale(unit,unit);
        if(raw)c.drawColor(0xfff6f8fa);
        if(!raw){
            labels(c);
            if(oriented && !demo)radar(c);
            float y=height*SpaceView.screenY(0,0);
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
        text(c,demo?"演示场景":raw?"相机识别":oriented?"第三人称 · 转向记忆":"第三人称 · 短时跟踪",23,66,13,muted,false);
        p.setColor(demo?0xffff9e30:blue);c.drawCircle(290,36,4,p);
        int live=0;
        for(Target t:targets)if(t.opacity==1)live++;
        text(c,live+" 个目标",303,41,14,ink,false);
        if(targets.isEmpty() && status.endsWith("ms"))text(c,"请将后摄对准人、椅子或沙发",195,126,15,muted,true);
        text(c,status,195,height-43,14,ink,true);
        text(c,demo?"示例布局 · 相机已关闭":raw?"本地识别  /  置信度 ≥ 42%":"淡色为历史位置  /  原地转动效果最佳",195,height-19,12,muted,true);
    }
}
