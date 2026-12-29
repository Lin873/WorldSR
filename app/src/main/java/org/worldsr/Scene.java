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
        if(dual||raw)return false;
        float u=getWidth()/390f;
        if(!demo&&!navigation.isEmpty()&&event.getX()<282*u&&event.getY()>=78*u&&event.getY()<=145*u){
            if(event.getAction()==android.view.MotionEvent.ACTION_UP){
                String summary=lens+"\n"+details+String.format(Locale.US,
                        "\n\nX %+.2f    Z %+.2f    高差 %+.2f m\n候选立面 %d 段",position.x,position.z,rise,walls.size());
                new android.app.AlertDialog.Builder(getContext()).setTitle("空间定位 · 诊断快照")
                        .setMessage(summary).setPositiveButton("关闭",null)
                        .setNeutralButton("复制数据",(d,i)->{
                            android.content.ClipboardManager cb=getContext().getSystemService(android.content.ClipboardManager.class);
                            cb.setPrimaryClip(android.content.ClipData.newPlainText("WorldSR",summary));
                        }).show();
            }
            return true;
        }
        if(!arrows)return false;
        if(event.getAction()==android.view.MotionEvent.ACTION_UP){
            float unit=getWidth()/390f;
            for(Map.Entry<RectF,Target> hit:labelsHit.entrySet()){
                if(!hit.getKey().contains(event.getX()/unit,event.getY()/unit))continue;
                Target obj=hit.getValue();
                if(demo){
                    Target rotated=obj.snapshot(1);
                    rotated.yaw=Tracker.wrap(obj.yaw+Math.PI/4);
                    targets.set(targets.indexOf(obj),rotated);
                    space.show(targets,path,view,walls);invalidate();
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
        float x=195+height*view.zoom*a.x/view.depth(0,a.z);
        float y=height*view.screenY(0,a.z);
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
    private List<Target> world=Collections.emptyList();
    private List<Pose> path=Collections.emptyList();
    private Pose position=Pose.HOME;
    private Viewpoint.Follow follow=new Viewpoint.Follow();
    private Viewpoint view=new Viewpoint(Pose.HOME,Pose.HOME,SpaceView.F,0);
    private Motion motion;
    private List<Boundaries.Wall> walls=Collections.emptyList();
    String details="";
    private String navigation="";
    private boolean active,scheduled;
    private float rise;
    void located(Pose pose,Motion sensors,String state,float dy,boolean valid,List<Boundaries.Wall> edges){
        motion=sensors;oriented=pose.oriented;navigation=state;active=valid;rise=dy;walls=edges;
        if(active){
            Pose tail=path.isEmpty()?Pose.HOME:path.get(path.size()-1);
            if(Math.hypot(pose.x-tail.x,pose.z-tail.z)>.22){
                List<Pose> next=new ArrayList<>(path);
                if(next.size()>=140)next.remove(0);
                next.add(pose);path=next;
            }
        }
        position=pose;
        if(!raw)render(false);
        invalidate();
    }
    private final Runnable animate=()->{
        scheduled=false;
        if(!raw&&!dual&&!demo&&motion!=null&&isAttachedToWindow())render(false);
    };
    private void render(boolean fresh){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!scheduled){scheduled=true;postOnAnimation(animate);}
        Viewpoint next=follow.tick(now,position,motion.live(now),space.zoom);
        if(!fresh&&Math.abs(next.camera.yaw-view.camera.yaw)<.0015f&&
                Math.abs(next.camera.pitch-view.camera.pitch)<.0015f&&
                Math.abs(next.actor.yaw-view.actor.yaw)<.002f&&
                Math.hypot(next.camera.x-view.camera.x,next.camera.z-view.camera.z)<.002&&
                Math.hypot(next.actor.x-view.actor.x,next.actor.z-view.actor.z)<.002)return;
        view=next;
        targets=new ArrayList<>(world.size());
        for(Target obj:world)targets.add(view.camera.local(obj));
        targets.sort((a,b)->Float.compare(b.z,a.z));
        space.show(targets,path,view,walls);
        invalidate();
    }
    void message(String s){message(s,false);}
    void message(String s,boolean keepPosition){
        fusionInfo="";lens="";since=0;frames=shown=0;lastShown=null;status=s;
        targets=new ArrayList<>();world=Collections.emptyList();
        if(!keepPosition){
            path=Collections.emptyList();position=Pose.HOME;navigation="";walls=Collections.emptyList();active=false;
            follow=new Viewpoint.Follow();oriented=false;
            view=new Viewpoint(Pose.HOME,Pose.HOME,SpaceView.F,0);
        }
        motion=null;space.show(targets,path,view,walls);
        input=second=null;labelsHit.clear();invalidate();
    }
    void update(List<Target> list,Bitmap image,long ms,Pose pose,int cm,Motion sensors){
        oriented=pose.oriented;motion=sensors;
        if(raw)targets=new ArrayList<>(list);
        else {world=list;render(true);}
        input=image;
        String angle=Float.isFinite(pose.pitch)?"俯角 "+Math.round(Math.toDegrees(pose.pitch))+"°":"按物体大小估距";
        status=angle+"  ·  镜头 "+cm+" cm  ·  "+ms+" ms";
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
        space.show(targets,path,view,walls);status="模拟数据";invalidate();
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
    private void dot(Canvas c,float wx,float wz,int color,float radius){
        float x=wx-view.actor.x,z=wz-view.actor.z;
        float k=(float)(36/Math.max(6,Math.hypot(x,z)));
        p.setColor(color);
        c.drawCircle(331+x*k,114-z*k,radius,p);
    }
    void radar(Canvas c){
        // Session-up radar. Unlike the chase camera this does not rotate the map.
        p.setColor(0xedffffff);c.drawCircle(331,114,42,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);
        p.setColor(0xffd5dee9);c.drawCircle(331,114,40,p);c.drawCircle(331,114,20,p);
        p.setStyle(Paint.Style.FILL);
        c.save();
        Path clip=new Path();clip.addCircle(331,114,39,Path.Direction.CW);c.clipPath(clip);
        p.setColor(0xff29828e);p.setStrokeWidth(1.6f);
        for(Boundaries.Wall wall:walls){
            float x=331+6*(wall.x-view.actor.x),y=114-6*(wall.z-view.actor.z);
            float dx=(float)Math.cos(wall.angle)*3*wall.length,dy=(float)Math.sin(wall.angle)*3*wall.length;
            c.drawLine(x-dx,y-dy,x+dx,y+dy,p);
        }
        c.restore();
        for(Pose step:path)dot(c,step.x,step.z,0xff82b5eb,1.6f);
        for(Target t:world)dot(c,t.x,t.z,t.opacity<1?muted:ink,3);
        c.save();c.rotate((float)Math.toDegrees(view.actor.yaw),331,114);
        poly(c,0x291976ec,331,114,309,82,353,82);
        poly(c,blue,331,106,336,120,331,118,326,120);
        c.restore();
    }
    void labels(Canvas c){
        labelsHit.clear();
        List<RectF> occupied=new ArrayList<>();
        float selfX=view.camera.right(view.actor.x,view.actor.z);
        float selfZ=view.camera.forward(view.actor.x,view.actor.z);
        for(int i=targets.size()-1;i>=0;i--){
            Target t=targets.get(i);
            if(t.z<=.05f)continue;
            float h=SpaceView.modelHeight(t.id);
            float x=195+height*view.zoom*t.x/view.depth(h,t.z);
            float y=height*view.screenY(h,t.z)-13;
            if(x<0||x>390||y<90)continue;
            String label=(t.stereo?"双 · ":"")+Target.names[t.id]+(demo?"":" #"+t.trackId)+String.format(Locale.US,"  ≈%.1fm",Math.hypot(t.x-selfX,t.z-selfZ));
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
            if(overlap||box.top<(demo?75:navigation.isEmpty()?111:149))continue;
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
            if(!demo&&!navigation.isEmpty()){
                p.setColor(0xf2ffffff);
                c.drawRoundRect(18,78,280,143,13,13,p);
                text(c,navigation,141,97,12,active?0xff00735d:0xffab5808,true);
                text(c,"›",266,99,18,muted,true);
                text(c,String.format(Locale.US,"X %+.2f    Z %+.2f    高差 %+.2f m",
                        position.x,position.z,rise),149,116,12,ink,true);
                text(c,String.format(Locale.US,"距起点 %.2f m    朝向 %+.0f°    边界 %d",
                        Math.hypot(position.x,position.z),Math.toDegrees(view.actor.yaw),walls.size()),149,134,12,muted,true);
            }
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
        String viewName=raw?"相机识别":oriented?"第三人称 · 空间定位":"第三人称 · 短时跟踪";
        text(c,demo?"演示场景":viewName+(lens.isEmpty()?"":"  /  "+lens),23,66,13,muted,false);
        p.setColor(demo?0xffff9e30:blue);c.drawCircle(290,36,4,p);
        int live=0;
        for(Target t:targets)if(t.opacity==1)live++;
        text(c,live+" 个目标",303,41,14,ink,false);
        if(targets.isEmpty() && status.endsWith("ms") && (active||raw))text(c,"请将后摄对准人、椅子或沙发",195,165,15,muted,true);
        if(!fusionInfo.isEmpty()){
            p.setColor(0xf0ffffff);
            float top=79;
            c.drawRoundRect(20,top,278,top+26,13,13,p);
            text(c,fusionInfo,149,top+18,13,0xff00735d,true);
        }
        text(c,status,195,height-43,14,ink,true);
        text(c,raw&&!fusionInfo.isEmpty()?"绿色框  ·  单目 → 融合后的前向距离":arrows&&!raw?"点标签转 45°  ·  蓝色为运动估计，灰色为参考":demo?"示例布局 · 相机已关闭":raw?"本地识别  /  置信度 ≥ 42%":!fusionInfo.isEmpty()?"双目测距  ·  仅转向，暂停位移":active?"每格 1 米  ·  青色为候选立面  ·  淡色为记忆":"对准有纹理的场景，缓慢横移  ·  点左上卡片看诊断",195,height-19,12,muted,true);
    }
}
