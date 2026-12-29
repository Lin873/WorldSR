package org.worldsr;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

final class Scene extends View {
    static final int ink=0xff202b39,muted=0xff647484,blue=0xff1976ec;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    volatile boolean raw;
    boolean demo,arrows,dual;
    Bitmap second,lastShown;
    int layer,frames,shown;
    long since,primaryStamp,received;
    boolean bounded;
    final Map<RectF,Target> labelsHit=new LinkedHashMap<>();
    void preview(Bitmap a,Bitmap b,String stats,long timestamp,long arrival,boolean limited){
        received=arrival;bounded=limited;
        primaryStamp=timestamp;
        input=a;second=b;status=stats;invalidate();
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent event){
        if(!arrows||dual||raw)return false;
        if(event.getAction()==android.view.MotionEvent.ACTION_UP){
            float unit=getWidth()/390f;
            for(Map.Entry<RectF,Target> hit:labelsHit.entrySet()){
                if(!hit.getKey().contains(event.getX()/unit,event.getY()/unit))continue;
                Target obj=hit.getValue();
                if(demo){
                    Target rotated=obj.snapshot(1);
                    rotated.yaw=Tracker.wrap(obj.yaw+Math.PI/4);
                    targets.set(targets.indexOf(obj),rotated);
                    space.show(targets);invalidate();
                }else ((Main)getContext()).correct(obj.trackId);
                break;
            }
        }
        return true;
    }
    void dualPanel(Canvas c){
        c.drawColor(0xfff6f8fa);
        text(c,layer==0?"双路预览":layer==1?"双目深度":"俯视点云",18,34,22,ink,false);
        if(input==null){
            text(c,status,195,height/2,14,muted,true);return;
        }
        long now=android.os.SystemClock.elapsedRealtime();
        if(lastShown!=input){frames++;lastShown=input;}
        if(since==0)since=now;
        if(now-since>=1000){
            shown=Math.round(1000f*frames/(now-since));frames=0;since=now;
        }
        long draw=android.os.SystemClock.elapsedRealtimeNanos();
        long ms=(draw-primaryStamp)/1000000;
        long pre=(received-primaryStamp)/1000000;
        String before=primaryStamp>0 && received>=primaryStamp?pre+"":"—";
        String timing=(bounded?"低延迟":"连续")+"  ·  取帧前 "+before+" ms  ·  应用 "+Math.max(0,(draw-received)/1000000)+" ms";
        String latency=primaryStamp>0&&draw>=primaryStamp?" · "+ms+" ms":"";
        text(c,"主画面 "+shown+" FPS"+latency,288,32,12,muted,true);
        String[] info=status.split("[|]");
        text(c,info[0]+"     /     "+info[1],195,60,13,blue,true);
        text(c,timing,195,80,12,muted,true);
        float side=(height-170)/2;
        for(int i=0;i<2;i++){
            Bitmap frame=i==0?input:second;
            float mid=95+side/2+i*(side+10);
            if(frame==null){text(c,"暂无深度数据",195,mid,14,muted,true);continue;}
            float ratio=Math.min(368f/frame.getWidth(),side/frame.getHeight());
            float w=frame.getWidth()*ratio/2,h=frame.getHeight()*ratio/2;
            c.drawBitmap(frame,null,new RectF(195-w,mid-h,195+w,mid+h),p);
            if(layer!=0 && (i==0||layer==1)){
                float r=Math.max(w,h)*.15f;
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.4f);p.setColor(Color.WHITE);
                c.drawRect(195-r,mid-r,195+r,mid+r,p);p.setStyle(Paint.Style.FILL);
            }
        }
        text(c,info[3],195,height-43,14,ink,true);
        text(c,info[2]+(layer==0?"":"  ·  暖近冷远"),195,height-17,12,muted,true);
    }
    void arrow(Canvas c,Target a){
        float x=195+height*space.zoom*a.x/SpaceView.depth(0,a.z);
        float y=height*space.screenY(0,a.z);
        int color=a.confidence>=.55f?blue:muted;
        c.save(); c.translate(x,y);c.rotate((float)Math.toDegrees(a.yaw));
        poly(c,color,0,-31,7,-18,2,-20,2,0,-2,0,-2,-20,-7,-18);
        c.restore();
    }
    String status="",lens="",fusionInfo="";
    List<Target> targets=new ArrayList<>();
    Bitmap input;
    float height;
    final SpaceView space;
    boolean oriented;
    Scene(Context c,SpaceView view){super(c);space=view;}
    void message(String s){fusionInfo="";lens="";since=0;frames=shown=0;lastShown=null;status=s;targets.clear();space.show(targets);input=second=null;labelsHit.clear();invalidate();}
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
        space.zoom=SpaceView.F;
        float[][] items={{62,-.7f,5},{0,1.05f,3.8f},{66,-.65f,2.7f},{61,.58f,1.65f}};
        targets.clear();
        for(float[] row:items){
            Target obj=new Target((int)row[0],0,0,1,1,1,1);
            obj.yaw=new float[]{2.65f,-1.25f,.4f,-2.35f}[targets.size()];obj.x=row[1];obj.z=row[2];targets.add(obj);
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
        labelsHit.clear();
        List<RectF> occupied=new ArrayList<>();
        for(int i=targets.size()-1;i>=0;i--){
            Target t=targets.get(i);
            if(t.z<=.05f)continue;
            float h=SpaceView.modelHeight(t.id);
            float x=195+height*space.zoom*t.x/SpaceView.depth(h,t.z);
            float y=height*space.screenY(h,t.z)-13;
            if(x<0||x>390||y<90)continue;
            String label=(t.stereo?"双 · ":"")+Target.names[t.id]+(demo?"":" #"+t.trackId)+String.format(Locale.US,"  ≈%.1fm",t.z);
            p.setTextSize(12);
            float half=p.measureText(label)/2+8;
            x=Math.max(half+4,Math.min(386-half,x));
            RectF box=new RectF(x-half,y-12,x+half,y+10);
            if(arrows)arrow(c,t);
            boolean overlap=true;
            for(int j=0;j<4;j++){
                overlap=box.right>285 && box.top<155 && !demo && oriented;
                for(RectF other:occupied)overlap|=RectF.intersects(box,other);
                if(!overlap)break;
                box.offset(0,-24);
            }
            if(overlap||box.top<(fusionInfo.isEmpty()?75:110))continue;
            labelsHit.put(box,t);
            occupied.add(box);
            p.setColor(0xeaffffff);c.drawRoundRect(box,11,11,p);
            text(c,label,x,box.centerY()+4,12,t.opacity<1?muted:t.stereo?0xff00735d:ink,true);
        }
    }
    @Override protected void onDraw(Canvas c){
        float unit=getWidth()/390f;
        height=getHeight()/unit;
        c.scale(unit,unit);
        if(dual){dualPanel(c);return;}
        if(raw)c.drawColor(0xfff6f8fa);
        if(!raw){
            labels(c);
            if(oriented && !demo)radar(c);
            float y=height*space.screenY(0,0);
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
                String label=(a.stereo?"双 · ":"")+Target.names[a.id]+" "+Math.round(a.score*100)+"%";
                if(a.stereo){
                    label=Target.names[a.id]+String.format(Locale.US,"  %.2f → %.2f m",a.monoRange,a.z);
                    p.setColor(0xff00735d);
                }
                p.setTextSize(13);x=Math.min(x,378-p.measureText(label));
                c.drawRect(x,y,x+p.measureText(label)+12,y+21,p);
                text(c,label,x+6,y+15,13,Color.WHITE,false);
            }
        }
        p.setFakeBoldText(true);
        text(c,"WorldSR",22,42,26,ink,false);p.setFakeBoldText(false);
        String view=raw?"相机识别":oriented?"第三人称 · 转向记忆":"第三人称 · 短时跟踪";
        text(c,demo?"演示场景":view+(lens.isEmpty()?"":"  /  "+lens),23,66,13,muted,false);
        p.setColor(demo?0xffff9e30:blue);c.drawCircle(290,36,4,p);
        int live=0;
        for(Target t:targets)if(t.opacity==1)live++;
        text(c,live+" 个目标",303,41,14,ink,false);
        if(targets.isEmpty() && status.endsWith("ms"))text(c,"请将后摄对准人、椅子或沙发",195,126,15,muted,true);
        if(!fusionInfo.isEmpty()){
            p.setColor(0xf0ffffff);
            c.drawRoundRect(20,79,284,105,13,13,p);
            text(c,fusionInfo,152,97,13,0xff00735d,true);
        }
        text(c,status,195,height-43,14,ink,true);
        text(c,raw&&!fusionInfo.isEmpty()?"绿色框  ·  单目 → 融合后的前向距离":arrows&&!raw?"点标签转 45°  ·  蓝色为运动估计，灰色为参考":demo?"示例布局 · 相机已关闭":raw?"本地识别  /  置信度 ≥ 42%":"淡色为历史位置  /  原地转动效果最佳",195,height-19,12,muted,true);
    }
}
