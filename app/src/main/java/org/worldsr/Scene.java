package org.worldsr;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

final class Scene extends View {
    static final int ink=0xff202b39,muted=0xff647484,blue=0xff1976ec;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    volatile boolean raw,showLines;
    int generation,dockInset;
    float[] segments;
    long rebasedUntil;
    boolean demo,arrows,dual,showMesh,showLoad;
    private WireMap.Mesh mesh=WireMap.Mesh.EMPTY;
    void toggleMesh(){
        showMesh=!showMesh;
        if(!raw&&!dual)redrawSpace();
    }
    private Snapshot saved;
    boolean reviewing(){return saved!=null;}
    Snapshot capture(){
        if(demo||raw||style==0||map.points==0||map.scale!=null&&map.scale.hits==0)return null;
        return new Snapshot(map,map.correction.pose(view.actor),space.zoom);
    }
    void review(Snapshot room){
        saved=room;
        map=room.map;space.zoom=room.zoom;
        style=2;status="离线回看";render(true);
    }
    volatile int style=2;
    private DepthMap.State map=DepthMap.State.EMPTY;
    private String depthStatus="正在准备深度";
    String depthInfo="";
    private float orbitYaw,orbitPitch,scale=1;
    boolean overview;
    void toggleOverview(){
        overview=!overview;
        orbitYaw=orbitPitch=0;scale=1;orbit();
    }
    void reconstructed(DepthMap.State state,String label,String info){
        if(state!=null)map=state;
        depthStatus=label;depthInfo=info;
        if(!raw&&style!=0)redrawSpace();
        invalidate();
    }
    void forgetDepth(){
        map=DepthMap.State.EMPTY;depthInfo="";depthStatus="正在准备深度";
        if(!raw)redrawSpace();
    }
    void style(int next){
        if(next==0&&overview){overview=false;orbitYaw=orbitPitch=0;scale=1;}
        style=next;
        if(demo||motion!=null)render(true);
        else {redrawSpace();invalidate();}
    }
    boolean photoObjects;
    boolean photoMode(){
        return style==2&&!dual&&!raw&&(!demo||reviewing())&&!((Main)getContext()).fusionMode;
    }
    void showPhotoObjects(boolean enabled){
        photoObjects=enabled;
        labelsHit.clear();
        redrawSpace();invalidate();
    }
    private Target.Models models(){
        return Target.Models.select(photoMode(),photoObjects);
    }
    private void redrawSpace(){
        space.show(targets,path,view,walls,showMesh?mesh:WireMap.Mesh.EMPTY,map,map.renderStyle(style),models());
    }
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
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private boolean multitouch;
    private void orbit(){
        if(demo||motion!=null)render(true);
    }
    private boolean tap(MotionEvent event){
        float unit=getWidth()/390f;
        if(!demo&&!navigation.isEmpty()&&event.getX()<282*unit&&event.getY()>=78*unit&&event.getY()<=145*unit){
            ((Main)getContext()).ui.diagnostics();
            return true;
        }
        if(arrows)for(Map.Entry<RectF,Target> hit:labelsHit.entrySet()){
            if(!hit.getKey().contains(event.getX()/unit,event.getY()/unit))continue;
            Target obj=hit.getValue();
            if(demo){
                for(Target item:world)if(item.trackId==obj.trackId){
                    item.yaw=Tracker.wrap(item.yaw+Math.PI/4);
                }
                orbit();
            }else ((Main)getContext()).correct(obj.trackId);
            break;
        }
        return true;
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        if(dual||raw)return false;
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)multitouch=false;
        if(event.getPointerCount()>1)multitouch=true;
        pinch.onTouchEvent(event);gestures.onTouchEvent(event);
        return true;
    }
    void dualPanel(Canvas c){
        c.drawColor(0xfff6f8fa);
        text(c,layer==0?"双路预览":layer==1?"双目深度":"俯视点云",18,showLoad?38:34,22,ink,false);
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
        if(showLoad)text(c,shown+" FPS"+latency,19,60,12,muted,false);
        else text(c,"主画面 "+shown+" FPS"+latency,288,32,12,muted,true);
        float offset=showLoad?28:0;
        String[] info=status.split("[|]");
        text(c,info[0]+"     /     "+info[1],195,60+offset,13,blue,true);
        text(c,timing,195,80+offset,12,muted,true);
        float side=(height-170-offset)/2;
        for(int i=0;i<2;i++){
            Bitmap frame=i==0?input:second;
            float mid=95+offset+side/2+i*(side+10);
            if(frame==null){text(c,"暂无深度数据",195,mid,14,muted,true);continue;}
            float ratio=Math.min(368f/frame.getWidth(),side/frame.getHeight());
            float w=frame.getWidth()*ratio/2,h=frame.getHeight()*ratio/2;
            RectF bounds=new RectF(195-w,mid-h,195+w,mid+h);
            c.save();
            Path crop=new Path();crop.addRoundRect(bounds,14,14,Path.Direction.CW);c.clipPath(crop);
            c.drawBitmap(frame,null,bounds,p);c.restore();
            if(layer!=0 && (i==0||layer==1)){
                float r=Math.max(w,h)*.15f;
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.4f);p.setColor(Color.WHITE);
                c.drawRect(195-r,mid-r,195+r,mid+r,p);p.setStyle(Paint.Style.FILL);
            }
        }
        panel(c,20,height-62,370,height-5,19);
        text(c,info[3],195,height-39,13,ink,true);
        text(c,info[2]+(layer==0?"":"  ·  暖近冷远"),195,height-17,12,muted,true);
    }
    void arrow(Canvas c,Target a){
        float x=195+height*view.zoom*a.x/view.depth(a.baseY,a.z);
        float y=height*view.screenY(a.baseY,a.z);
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
    Scene(Context c,SpaceView view){
        super(c);space=view;
        pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                scale=Math.max(.52f,Math.min(2.65f,scale*d.getScaleFactor()));
                orbit();return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onScroll(MotionEvent e,MotionEvent end,float dx,float dy){
                if(!multitouch){
                    orbitYaw=Tracker.wrap(orbitYaw+dx*4.6/getWidth());
                    orbitPitch=Math.max(-1,Math.min(1,orbitPitch-dy*2/getWidth()));
                    orbit();
                }
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){
                overview=false;orbitYaw=orbitPitch=0;scale=1;orbit();return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e){return tap(e);}
        });
        gestures.setIsLongpressEnabled(false);
    }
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
    String coordinates(){
        return String.format(Locale.US,"X %+.2f    Z %+.2f    高差 %+.2f m\n距起点 %.2f m    朝向 %+.0f°    立面 %d 段",
                position.x,position.z,rise,Math.hypot(position.x,position.z),Math.toDegrees(position.yaw),walls.size());
    }
    void select(boolean camera){
        raw=camera;
        input=null;segments=null;targets=new ArrayList<>();labelsHit.clear();
        if(!raw&&motion!=null)render(true);
        invalidate();
    }
    void located(Pose pose,Motion sensors,String state,float dy,boolean valid,List<Boundaries.Wall> edges,WireMap.Mesh geometry,int map){
        boolean changed=generation!=map||walls!=edges||mesh!=geometry;
        mesh=geometry;
        if(generation!=map){
            generation=map;
            forgetDepth();
            rebasedUntil=android.os.SystemClock.elapsedRealtime()+4000;
            path=Collections.emptyList();world=Collections.emptyList();labelsHit.clear();
            follow=new Viewpoint.Follow();
        }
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
        if(!raw)render(changed);
        invalidate();
    }
    private final Runnable animate=()->{
        scheduled=false;
        if(!raw&&!dual&&!demo&&motion!=null&&isAttachedToWindow())render(false);
    };
    private void render(boolean fresh){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!demo&&!scheduled){scheduled=true;postOnAnimation(animate);}
        Viewpoint base=saved!=null?new Viewpoint(saved.actor,saved.actor,space.zoom,0):demo?new Viewpoint(Pose.HOME,Pose.HOME,space.zoom,0):
                follow.tick(now,position,motion.live(now),space.zoom);
        Viewpoint next=overview&&style!=0?base.overhead(orbitYaw-map.correction.yaw,orbitPitch,scale):
                base.orbit(orbitYaw,orbitPitch,scale,style!=0&&map.points>0?1.75f:0);
        if(!fresh&&Math.abs(next.camera.yaw-view.camera.yaw)<.0015f&&
                Math.abs(next.camera.pitch-view.camera.pitch)<.0015f&&
                Math.abs(next.actor.yaw-view.actor.yaw)<.002f&&
                Math.hypot(next.camera.x-view.camera.x,next.camera.z-view.camera.z)<.002&&
                Math.hypot(next.actor.x-view.actor.x,next.actor.z-view.actor.z)<.002)return;
        view=next;
        targets=new ArrayList<>(world.size());
        for(Target obj:world)targets.add(view.camera.local(obj));
        targets.sort((a,b)->Float.compare(b.z,a.z));
        redrawSpace();
        invalidate();
    }
    void message(String s){
        saved=null;fusionInfo="";lens="";since=0;frames=shown=0;lastShown=null;status=s;
        targets=new ArrayList<>();world=Collections.emptyList();
        generation=0;mesh=WireMap.Mesh.EMPTY;rebasedUntil=0;segments=null;details="";rise=0;
        path=Collections.emptyList();position=Pose.HOME;navigation="";walls=Collections.emptyList();active=false;
        follow=new Viewpoint.Follow();oriented=false;
        view=new Viewpoint(Pose.HOME,Pose.HOME,SpaceView.F,0);
        overview=false;orbitYaw=orbitPitch=0;scale=1;
        motion=null;forgetDepth();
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
        mesh=SampleRoom.create();
        space.zoom=SpaceView.F;
        float[][] items={{62,-.7f,5},{0,.58f,3.8f},{66,-.42f,2.7f},{72,-.42f,2.7f},{61,.78f,1.68f}};
        targets.clear();
        for(float[] row:items){
            Target obj=new Target((int)row[0],0,0,1,1,1,1);
            if(obj.id==72){obj.baseY=Supports.TABLE;obj.supportId=3;}
            obj.trackId=targets.size()+1;
            obj.yaw=new float[]{2.65f,-1.25f,2.9f,2.9f,-2.35f}[targets.size()];obj.x=row[1];obj.z=row[2];targets.add(obj);
        }
        world=new ArrayList<>(targets);
        status="模拟数据";render(true);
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
        Target.Models visible=models();
        List<RectF> occupied=new ArrayList<>();
        float selfX=view.camera.right(view.actor.x,view.actor.z);
        float selfZ=view.camera.forward(view.actor.x,view.actor.z);
        for(int i=targets.size()-1;i>=0;i--){
            Target t=targets.get(i);
            if(t.z<=.05f||!visible.draws(t.id,false))continue;
            float h=t.baseY+SpaceView.modelHeight(t.id);
            float x=195+height*view.zoom*t.x/view.depth(h,t.z);
            float y=height*view.screenY(h,t.z)-13;
            if(t.id==66){
                // Leave room above the tabletop for the screen and its label.
                for(Target obj:targets)if(obj.supportId!=0&&obj.supportId==t.trackId){
                    float front=t.z-.5f*(Supports.WIDTH*Math.abs((float)Math.sin(t.yaw))+
                            Supports.DEPTH*Math.abs((float)Math.cos(t.yaw)));
                    y=height*view.screenY(Supports.TABLE,front)+17;
                    break;
                }
            }
            if(x<0||x>390||y<90||y>height-dockInset*390f/getWidth()-70)continue;
            String label=(t.baseY>0?"桌上 · ":"")+(t.stereo?"双 · ":"")+Target.names[t.id]+(demo?"":" #"+t.trackId)+String.format(Locale.US,"  ≈%.1fm",Math.hypot(t.x-selfX,t.z-selfZ));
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
                box.offset(0,t.id==66?24:-24);
            }
            if(overlap||box.bottom>height-dockInset*390f/getWidth()-58||box.top<(demo?75:navigation.isEmpty()?111:210))continue;
            labelsHit.put(box,t);
            occupied.add(box);
            p.setColor(0xeaffffff);c.drawRoundRect(box,11,11,p);
            text(c,label,x,box.centerY()+4,12,t.opacity<1?muted:t.stereo?0xff00735d:ink,true);
        }
    }
    private void panel(Canvas c,float x,float y,float r,float b,float radius){
        p.setColor(0x126185af);c.drawRoundRect(x,y+2,r,b+2,radius,radius,p);
        p.setColor(0xdffaffff);c.drawRoundRect(x,y,r,b,radius,radius,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);p.setColor(0xffffffff);
        c.drawRoundRect(x,y,r,b,radius,radius,p);p.setStyle(Paint.Style.FILL);
    }
    @Override protected void onDraw(Canvas c){
        float unit=getWidth()/390f;
        height=getHeight()/unit;
        c.scale(unit,unit);
        float bottom=height-dockInset/unit;
        if(dual){height=bottom;dualPanel(c);return;}
        if(raw)c.drawColor(0xfff6f8fa);
        boolean dense=reviewing()||!raw&&style!=0&&!demo&&fusionInfo.isEmpty()&&!navigation.isEmpty();
        if(!raw){
            if(space.unavailable||!dense||map.points==0)labels(c);else labelsHit.clear();
            if(!showLoad&&dense&&map.points>0)panel(c,13,12,246,72,18);
            if(oriented && !demo)radar(c);
            if(!demo&&!navigation.isEmpty()){
                panel(c,16,76,282,146,19);
                p.setColor(active?0xff0aa882:0xffeb8d2d);
                c.drawCircle(31,93,3.5f,p);
                text(c,navigation,148,97,11.5f,active?0xff00735d:0xffab5808,true);
                text(c,"›",266,99,18,muted,true);
                text(c,String.format(Locale.US,"X %+.2f    Z %+.2f    高差 %+.2f m",
                        position.x,position.z,rise),149,116,12,ink,true);
                text(c,String.format(Locale.US,"原点 %.2f m    朝向 %+.0f°    立面 %d",
                        Math.hypot(position.x,position.z),Math.toDegrees(view.actor.yaw),walls.size()),149,134,12,muted,true);
            }
        }else if(input!=null){
            float side=Math.min(390,Math.max(130,bottom-154)),left=(390-side)/2;
            float top=(bottom-side+30)/2;
            RectF area=new RectF(left,top,left+side,top+side);
            c.save();
            Path frame=new Path();frame.addRoundRect(area,20,20,Path.Direction.CW);c.clipPath(frame);
            c.drawBitmap(input,null,area,p);
            if(showLines&&segments!=null){
                p.setColor(0xe04effed);p.setStrokeWidth(1.7f);
                for(int i=0;i<segments.length;i+=4)
                    c.drawLine(left+side*segments[i],top+side*segments[i+1],left+side*segments[i+2],top+side*segments[i+3],p);
            }
            for(Target a:targets){
                float x=left+Math.max(0,a.l*side),y=top+a.t*side;
                p.setColor(blue);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);
                c.drawRect(x,y,left+a.r*side,top+a.b*side,p);p.setStyle(Paint.Style.FILL);
                String label=(a.stereo?"双 · ":"")+Target.names[a.id]+" "+Math.round(a.score*100)+"%";
                if(a.stereo){
                    label=Target.names[a.id]+String.format(Locale.US,"  %.2f → %.2f m",a.monoRange,a.z);
                    p.setColor(0xff00735d);
                }
                p.setTextSize(13);x=Math.min(x,left+side-12-p.measureText(label));
                c.drawRect(x,y,x+p.measureText(label)+12,y+21,p);
                text(c,label,x+6,y+15,13,Color.WHITE,false);
            }
            c.restore();
        }
        int live=0;
        for(Target t:targets)if(t.opacity==1)live++;
        if(showLoad){
            panel(c,16,12,146,68,18);
            p.setFakeBoldText(true);text(c,"WorldSR",25,37,18,ink,false);p.setFakeBoldText(false);
            if(!reviewing()){
                p.setColor(demo?0xfffef0d8:0xffe2f0ff);
                c.drawRoundRect(98,20,140,40,10,10,p);
                text(c,live+" 目标",119,34,10.5f,demo?0xff8d4c00:0xff075fc5,true);
            }
            String mode=raw?"识别":oriented?"空间":"跟踪";
            String label=reviewing()?"本机实景 · 已保存":demo?"演示 · 相机已关闭":
                    mode+(lens.isEmpty()?"":" · "+lens);
            p.setTextSize(12);
            text(c,label,26,56,Math.min(12,12*112/Math.max(1,p.measureText(label))),muted,false);
        }else{
            p.setFakeBoldText(true);
            text(c,"WorldSR",22,42,26,ink,false);p.setFakeBoldText(false);
            String viewName=raw?"相机识别":oriented?"第三人称 · 空间定位":"第三人称 · 短时跟踪";
            text(c,reviewing()?"本机实景  /  相机已关闭":demo?"演示场景":viewName+(lens.isEmpty()?"":"  /  "+lens),23,66,13,muted,false);
            panel(c,273,19,372,54,18);
            p.setColor(demo?0xffff9e30:blue);c.drawCircle(290,36,4,p);
            text(c,reviewing()?"已保存":live+" 个目标",303,41,14,ink,false);
        }
        if(raw&&targets.isEmpty() && status.endsWith("ms"))text(c,"请将后摄对准人、椅子或沙发",195,165,15,muted,true);
        if(!fusionInfo.isEmpty()){
            p.setColor(0xf0ffffff);
            float top=79;
            c.drawRoundRect(20,top,278,top+26,13,13,p);
            text(c,fusionInfo,149,top+18,13,0xff00735d,true);
        }
        boolean rebased=android.os.SystemClock.elapsedRealtime()<rebasedUntil;
        String readout=rebased?"已自动恢复   ·   新原点 "+(generation+1):status;
        if(dense&&!rebased)readout=space.unavailable?"着色器不可用 · 回退 SR":
                !active&&map.scale!=null&&map.scale.hits>0?"跟踪暂停 · 保留地图":depthStatus;
        if(reviewing())readout="离线回看   ·   "+map.points+" 点   ·   "+map.faces+" 面";
        p.setTextSize(12.5f);
        float half=Math.min(180,p.measureText(readout)/2+17);
        if(!readout.isEmpty())panel(c,195-half,bottom-57,195+half,bottom-28,14);
        text(c,readout,195,bottom-38,12.5f,ink,true);
        if(dense){
            panel(c,66,bottom-27,324,bottom-2,12);
            text(c,overview?"房间总览   ·   双指缩放   ·   双击返回":"拖动环视   ·   双指缩放   ·   双击回正",195,bottom-10,11.5f,muted,true);
            return;
        }
        text(c,raw&&!fusionInfo.isEmpty()?"绿色框  ·  单目 → 融合后的前向距离":arrows&&!raw?"点标签转 45°  ·  蓝色为运动估计，灰色为参考":demo?"结构示例  ·  相机已关闭":raw?(showLines&&segments!=null?"青色长线 "+segments.length/4+" 条   ·   蓝框为识别结果":"本地识别  /  置信度 ≥ 42%"):!fusionInfo.isEmpty()?"双目测距  ·  仅转向，暂停位移":active?(showMesh&&mesh.edges.isEmpty()?"对准边缘缓慢横移，积累不同视角":showMesh?"三维边 "+mesh.edges.size()+" 条   ·   局部面 "+mesh.faces.size()+" 片   ·   每格 1 米":"每格 1 米  ·  青色为候选立面  ·  淡色为记忆"):"对准有纹理的场景，缓慢横移  ·  点左上卡片看诊断",195,bottom-10,11.5f,muted,true);
    }
}
