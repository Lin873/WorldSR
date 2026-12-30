package org.worldsr;

import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.CameraManager;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

/** Four persistent destinations. Secondary controls live in a single sheet. */
final class GlassUi {
    private static final int INK=0xff172d44,SECONDARY=0xff4e667d,BLUE=0xff0762d0;
    private final Main m;
    private final Scene scene;
    private final LinearLayout[] tabs=new LinearLayout[4];
    private final View highlight;
    private final GlassPanel styles,gaugePanel,modelButton;
    private final LinearLayout modeRow,modelFace;
    private final TextView modelLabel;
    private final Glyph modelIcon;
    private final LoadGauge gauge;
    private final LoadMonitor monitor;
    private final int[] history=new int[60];
    private LoadStats stats=LoadStats.WAITING;
    private LoadGauge.Trend trend;
    private TextView appCpu,appRam,deviceCpu,deviceRam,thermal,soc,processor,battery;
    private final TextView[] modes=new TextView[3];
    private final TextView[] names=new TextView[4];
    private final Glyph[] icons=new Glyph[4];
    private final SharedPreferences preferences;
    private Dialog dialog;
    private LinearLayout body,group;
    private int dp(float n){return Math.round(n*m.getResources().getDisplayMetrics().density);}
    private GradientDrawable pill(int color,float r){
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(r));shape.setColor(color);return shape;
    }
    private LinearLayout layout(boolean vertical){
        LinearLayout v=new LinearLayout(m);
        v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(vertical?Gravity.CENTER_HORIZONTAL:Gravity.CENTER_VERTICAL);
        return v;
    }
    private TextView text(String value,float size,int color,boolean medium){
        TextView v=new TextView(m);
        v.setText(value);v.setTextSize(size);v.setTextColor(color);
        v.setIncludeFontPadding(false);
        if(medium)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    private void action(View v,Runnable run){
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x280578fa),
                null,pill(Color.WHITE,22)));
        v.setOnClickListener(b->run.run());
        v.setFocusable(true);
    }
    GlassUi(Main activity,FrameLayout stack){
        m=activity;scene=m.scene;
        preferences=m.getPreferences(Context.MODE_PRIVATE);
        scene.style=Math.max(0,Math.min(2,preferences.getInt("spaceStyle",2)));
        scene.showLoad=preferences.getBoolean("showLoad",true);
        gaugePanel=new GlassPanel(m,dp(18),true,1000);
        gauge=new LoadGauge(m);
        gaugePanel.addView(gauge,MATCH_PARENT,MATCH_PARENT);
        action(gaugePanel,this::loadDetails);
        FrameLayout.LayoutParams meter=new FrameLayout.LayoutParams(dp(222),dp(56),Gravity.TOP|Gravity.RIGHT);
        meter.rightMargin=dp(16);meter.topMargin=dp(12);
        stack.addView(gaugePanel,meter);
        monitor=new LoadMonitor(m,this::readings);
        readings(LoadStats.WAITING);
        monitor();
        scene.photoObjects=preferences.getBoolean("photoOverlay",false);
        modeRow=layout(false);
        modeRow.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(MATCH_PARENT,dp(48),Gravity.TOP);
        layout.setMargins(dp(14),dp(160),dp(14),0);
        stack.addView(modeRow,layout);
        styles=new GlassPanel(m,dp(24),true);
        modeRow.addView(styles,dp(249),MATCH_PARENT);
        LinearLayout options=layout(false);
        options.setPadding(dp(4),dp(4),dp(4),dp(4));
        String[] labels={"SR","点云","实景"};
        for(int i=0;i<3;i++){
            int index=i;
            TextView option=modes[i]=text(labels[i],14,INK,true);
            option.setGravity(Gravity.CENTER);
            options.addView(option,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
            action(option,()->{
                if(scene.reviewing()&&index==0){m.demo();return;}
                scene.style(index);
                if(!scene.reviewing())preferences.edit().putInt("spaceStyle",index).apply();
                refresh();
            });
        }
        styles.addView(options,MATCH_PARENT,MATCH_PARENT);
        // Separate toggle, never a fourth mutually exclusive view mode.
        modelButton=new GlassPanel(m,dp(24),true,500);
        LinearLayout.LayoutParams overlay=new LinearLayout.LayoutParams(dp(96),MATCH_PARENT);
        overlay.leftMargin=dp(8);
        modeRow.addView(modelButton,overlay);
        modelFace=layout(false);
        modelFace.setGravity(Gravity.CENTER);
        modelIcon=new Glyph();modelIcon.symbol=7;
        modelFace.addView(modelIcon,dp(19),dp(19));
        modelLabel=text("模型叠加",12,INK,true);
        modelLabel.setPadding(dp(4),0,0,0);modelLabel.setMaxLines(1);
        modelLabel.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        modelFace.addView(modelLabel,WRAP_CONTENT,WRAP_CONTENT);
        FrameLayout.LayoutParams face=new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT);
        face.setMargins(dp(4),dp(4),dp(4),dp(4));modelButton.addView(modelFace,face);
        modelButton.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(v,info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);info.setChecked(scene.photoObjects);
            }
        });
        action(modelButton,()->{
            scene.showPhotoObjects(!scene.photoObjects);
            preferences.edit().putBoolean("photoOverlay",scene.photoObjects).apply();
            updateOverlay();
        });
        GlassPanel dock=new GlassPanel(m,dp(37),true);
        FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(MATCH_PARENT,dp(74),Gravity.BOTTOM);
        pos.setMargins(dp(16),0,dp(16),dp(12));
        stack.addView(dock,pos);scene.dockInset=dp(91);
        highlight=new View(m);
        GradientDrawable selected=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xc9e1f3ff,0xcaafd5fe,0xcca9dcff});
        selected.setCornerRadius(dp(32));selected.setStroke(dp(1),0xacffffff);
        highlight.setBackground(selected);
        FrameLayout.LayoutParams indicator=new FrameLayout.LayoutParams(1,dp(62));
        indicator.topMargin=dp(6);dock.addView(highlight,indicator);
        LinearLayout bar=layout(false);
        bar.setPadding(dp(7),dp(6),dp(7),dp(6));
        dock.addView(bar,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        for(int i=0;i<4;i++){
            final int index=i;
            tabs[i]=layout(true);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].addView(icons[i]=new Glyph(),dp(26),dp(26));
            names[i]=text("",12,INK,true);names[i].setGravity(Gravity.CENTER);
            names[i].setPadding(0,dp(2),0,0);
            names[i].setMaxLines(1);
            tabs[i].addView(names[i]);
            bar.addView(tabs[i],new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
            action(tabs[i],()->choose(index));
        }
        bar.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->move(false));
        refresh();
    }
    // Scene draws against a 390-unit canvas. Align both overlays before
    // the first measure, including a resize or a change in display density.
    void fit(int width){
        float unit=width/390f;
        FrameLayout.LayoutParams meter=(FrameLayout.LayoutParams)gaugePanel.getLayoutParams();
        meter.width=Math.round(222*unit);
        meter.height=Math.max(dp(48),Math.round(56*unit));
        meter.rightMargin=Math.round(16*unit);
        meter.topMargin=Math.max(0,Math.round(68*unit)-meter.height);
        ((FrameLayout.LayoutParams)modeRow.getLayoutParams()).topMargin=Math.round(width*.4f);
        int reserve=modelButton.getVisibility()==View.VISIBLE?dp(104):0;
        styles.getLayoutParams().width=Math.max(1,Math.min(dp(249),width-dp(28)-reserve));
    }
    void monitor(){
        gaugePanel.setVisibility(scene.showLoad?View.VISIBLE:View.GONE);
        monitor.running(m.resumed&&scene.showLoad);
    }
    private void readings(LoadStats sample){
        stats=sample;
        if(sample==LoadStats.WAITING)java.util.Arrays.fill(history,-1);
        else{
            System.arraycopy(history,1,history,0,history.length-1);
            history[history.length-1]=stats.cpu;
        }
        gaugePanel.setContentDescription(gauge.update(stats));
        updateDetails();
    }
    private TextView metric(String label){
        LinearLayout r=cell();
        r.setMinimumHeight(dp(46));
        r.addView(text(label,15,INK,false),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView value=text("",15,BLUE,true);
        value.setGravity(Gravity.END);value.setMaxWidth(dp(162));
        r.addView(value,WRAP_CONTENT,WRAP_CONTENT);
        return value;
    }
    private void loadDetails(){
        sheet("运行负载");
        section("WorldSR  ·  最近约 60 秒");
        appCpu=metric("应用 CPU");
        trend=new LoadGauge.Trend(m,history);
        LinearLayout.LayoutParams chart=new LinearLayout.LayoutParams(MATCH_PARENT,dp(84));
        chart.setMargins(dp(16),0,dp(14),dp(10));
        group.addView(trend,chart);
        appRam=metric("应用内存  ·  PSS");
        section("整机");
        deviceCpu=metric("CPU 总负载");
        deviceRam=metric("可用 / 总内存");
        section("温度与温控");
        thermal=metric("系统温控");
        soc=metric("SoC 温度");
        processor=metric("CPU 最高温");
        battery=metric("电池温度");
        section("读数说明");
        paragraph("应用 CPU 按进程可用的全部核心折算，每秒更新。PSS 包含本进程的独占内存和按比例分摊的共享内存。内存和温度约每 3 秒更新。");
        paragraph("顶部优先显示 SoC 温度，其次是 CPU 最高温、电池温度或系统温控。温控等级由 Android 提供，仅供查看。WorldSR 不再按温度减慢或暂停深度计算。无法读取的传感器不参与估算。");
        updateDetails();
        dialog.setOnDismissListener(d->{
            if(d==dialog){
                trend=null;
                appCpu=appRam=deviceCpu=deviceRam=thermal=soc=processor=battery=null;
            }
        });
    }
    private String sensor(float t){
        return Float.isFinite(t)?LoadStats.temperature(t):stats==LoadStats.WAITING?"—":"不可读";
    }
    private void updateDetails(){
        if(trend==null)return;
        trend.invalidate();
        appCpu.setText(stats.cores>0?stats.cores+" 核  ·  "+LoadStats.percent(stats.cpu):"—");
        appRam.setText(LoadStats.memory(stats.pssKb*1024));
        deviceCpu.setText(stats.systemCpu<0&&stats.cpu>=0?"不可读":LoadStats.percent(stats.systemCpu));
        deviceRam.setText(stats.total>0?LoadStats.memory(stats.available)+" / "+LoadStats.memory(stats.total):"—");
        thermal.setText(stats.status());
        thermal.setTextColor(stats.level>=3?0xffbf352d:stats.level>=1?0xffa15300:BLUE);
        soc.setText(sensor(stats.soc));
        processor.setText(sensor(stats.processor));
        battery.setText(sensor(stats.battery));
    }
    private void move(boolean animate){
        View selected=tabs[m.dualMode?m.layer:scene.raw?1:0];
        if(selected.getWidth()==0)return;
        highlight.animate().cancel();
        if(highlight.getLayoutParams().width!=selected.getWidth()){
            ViewGroup.LayoutParams lp=highlight.getLayoutParams();
            lp.width=selected.getWidth();highlight.setLayoutParams(lp);
        }
        if(animate)highlight.animate().translationX(selected.getLeft()).setDuration(235)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.65f)).start();
        else highlight.setTranslationX(selected.getLeft());
    }
    private void choose(int i){
        if(m.dualMode){
            if(i==3)camera();else if(i!=m.layer)m.layer(i);
        }else if(i<2)m.showView(i==1);
        else if(i==2)camera();else settings();
    }
    private void updateOverlay(){
        boolean on=scene.photoObjects;
        modelButton.setSelected(on);
        modelButton.setContentDescription("叠加识别到的行人和物体模型，始终保留自己的小人和地板");
        modelFace.setBackground(on?pill(0xe2d3eaff,20):null);
        modelIcon.symbol=on?7:8;
        modelIcon.color=on?BLUE:SECONDARY;modelIcon.invalidate();
        modelLabel.setTextColor(modelIcon.color);
    }
    void refresh(){
        modelButton.setVisibility(scene.photoMode()&&!scene.reviewing()?View.VISIBLE:View.GONE);
        updateOverlay();
        modeRow.setVisibility(m.dualMode||m.fusionMode||scene.raw||scene.demo&&!scene.reviewing()?View.GONE:View.VISIBLE);
        modes[0].setText(scene.reviewing()?"返回实拍":"SR");
        for(int i=0;i<3;i++){
            boolean selected=i==scene.style;
            modes[i].setSelected(selected);
            modes[i].setBackground(selected?pill(0xe0ffffff,20):null);
            modes[i].setTextColor(selected?BLUE:SECONDARY);
        }
        String[] labels=m.dualMode?new String[]{"双路","深度","点云","相机"}:
                new String[]{"空间","识别","相机","设置"};
        int current=m.dualMode?m.layer:scene.raw?1:0;
        move(true);
        for(int i=0;i<4;i++){
            boolean active=i==current;
            tabs[i].setSelected(active);
            names[i].setText(labels[i]);names[i].setTextColor(active?BLUE:INK);
            icons[i].symbol=m.dualMode?(i==3?2:4+i):i;
            icons[i].color=active?BLUE:INK;icons[i].invalidate();
        }
    }
    private final class Glyph extends View {
        int symbol,color;
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(){super(m);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.8f);
            pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);}
        @Override protected void onDraw(Canvas c){
            c.scale(getWidth()/26f,getHeight()/26f);
            pen.setColor(color);
            Path path=new Path();
            switch(symbol){
                case 0:
                    path.moveTo(13,2);path.lineTo(23,7.5f);path.lineTo(23,18.5f);path.lineTo(13,24);
                    path.lineTo(3,18.5f);path.lineTo(3,7.5f);path.close();
                    path.moveTo(3,7.5f);path.lineTo(13,13);path.lineTo(23,7.5f);
                    path.moveTo(13,13);path.lineTo(13,24);break;
                case 1:
                    for(int i=0;i<4;i++){
                        c.drawLine(3,8,3,5,pen);c.drawArc(3,3,7,7,180,90,false,pen);
                        c.drawLine(5,3,8,3,pen);c.rotate(90,13,13);
                    }
                    c.drawLine(6,13,20,13,pen);break;
                case 2:
                    path.moveTo(5,7);path.lineTo(8,7);path.lineTo(10,4);path.lineTo(16,4);
                    path.lineTo(18,7);path.lineTo(21,7);path.quadTo(24,7,24,10);
                    path.lineTo(24,19);path.quadTo(24,22,21,22);path.lineTo(5,22);
                    path.quadTo(2,22,2,19);path.lineTo(2,10);path.quadTo(2,7,5,7);
                    c.drawCircle(13,14,4.6f,pen);break;
                case 3:
                    for(int i=0;i<3;i++){
                        int x=i==1?17:9,y=5+i*8;
                        c.drawLine(3,y,x-2.7f,y,pen);c.drawLine(x+2.7f,y,23,y,pen);
                        c.drawCircle(x,y,2.7f,pen);
                    }break;
                case 4:
                    for(int i=0;i<2;i++)c.drawRoundRect(2+i*12,4,12+i*12,22,3,3,pen);break;
                case 5:
                    for(int i=0;i<3;i++){
                        path.moveTo(3,7+5*i);path.lineTo(13,12+5*i);path.lineTo(23,7+5*i);
                    }
                    path.moveTo(3,7);path.lineTo(13,2);path.lineTo(23,7);break;
                case 7:case 8:
                    path.moveTo(2,13);path.cubicTo(8,3,18,3,24,13);
                    path.cubicTo(18,23,8,23,2,13);
                    c.drawCircle(13,13,3.1f,pen);
                    if(symbol==8){path.moveTo(4,3);path.lineTo(22,23);}
                    break;
                case 6:
                    for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)
                        c.drawCircle(13+i*8,13+j*8,i==0&&j==0?2:1,pen);
            }
            c.drawPath(path,pen);
        }
    }
    private void sheet(String title){
        if(dialog!=null)dialog.dismiss();
        dialog=new Dialog(m,android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        dialog.setCanceledOnTouchOutside(true);
        Window win=dialog.getWindow();
        win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        win.setGravity(Gravity.BOTTOM);
        win.setDimAmount(.20f);
        GlassPanel panel=new GlassPanel(m,dp(32),false);
        panel.limitHeight((int)(.86f*scene.getHeight()));
        LinearLayout content=layout(true);
        content.setPadding(dp(16),dp(10),dp(16),dp(14));

        LinearLayout header=layout(false);
        header.setPadding(dp(7),dp(6),0,dp(6));
        header.addView(text(title,23,INK,true),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView close=text("完成",15,BLUE,true);close.setGravity(Gravity.CENTER);
        close.setBackground(pill(0xaaffffff,24));
        action(close,()->dialog.dismiss());
        header.addView(close,dp(66),dp(48));
        content.addView(header,MATCH_PARENT,WRAP_CONTENT);
        ScrollView scroll=new ScrollView(m);
        body=layout(true);scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        content.addView(scroll,MATCH_PARENT,WRAP_CONTENT);
        panel.addView(content,MATCH_PARENT,WRAP_CONTENT);
        dialog.setContentView(panel);dialog.show();
        win.setLayout(Math.min(dp(510),scene.getWidth()-dp(20)),WRAP_CONTENT);
        WindowManager.LayoutParams attrs=win.getAttributes();attrs.y=dp(12);
        win.setAttributes(attrs);
    }
    private void section(String label){
        TextView title=text(label,13,SECONDARY,true);
        title.setPadding(dp(10),dp(14),0,dp(7));
        body.addView(title,MATCH_PARENT,WRAP_CONTENT);
        group=layout(true);
        group.setBackground(pill(0xc2ffffff,22));
        body.addView(group,MATCH_PARENT,WRAP_CONTENT);
    }
    private LinearLayout cell(){
        if(group.getChildCount()>0){
            View divider=new View(m);divider.setBackgroundColor(0x18536b82);
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(MATCH_PARENT,1);
            params.setMargins(dp(16),0,dp(16),0);group.addView(divider,params);
        }
        LinearLayout row=layout(false);
        row.setPadding(dp(16),dp(11),dp(14),dp(11));row.setMinimumHeight(dp(54));
        group.addView(row,MATCH_PARENT,WRAP_CONTENT);
        return row;
    }
    private void row(String label,String sub,String value,Runnable go){
        LinearLayout row=cell(),left=layout(true);
        left.addView(text(label,16,INK,true),MATCH_PARENT,WRAP_CONTENT);
        if(sub!=null){
            TextView detail=text(sub,12,SECONDARY,false);
            detail.setPadding(0,dp(4),0,0);
            left.addView(detail,MATCH_PARENT,WRAP_CONTENT);
        }
        row.addView(left,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView right=text(value==null?"›":value,value==null?23:14,BLUE,true);
        right.setPadding(dp(9),0,0,0);row.addView(right);
        if(go!=null)action(row,()->{dialog.dismiss();go.run();});
    }
    private void toggle(String title,String description,boolean value,String key,Runnable flip){
        LinearLayout row=cell(),left=layout(true);
        left.addView(text(title,16,INK,true),MATCH_PARENT,WRAP_CONTENT);
        TextView hint=text(description,12,SECONDARY,false);hint.setPadding(0,dp(4),dp(8),0);
        left.addView(hint,MATCH_PARENT,WRAP_CONTENT);
        row.addView(left,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        Switch control=new Switch(m);control.setChecked(value);
        control.setContentDescription(title);
        GradientDrawable track=pill(0xffd2dae5,16);
        track.setSize(dp(50),dp(30));control.setTrackDrawable(track);
        GradientDrawable thumb=pill(Color.WHITE,14);
        thumb.setSize(dp(26),dp(26));
        thumb.setStroke(dp(.65f),0x220c3759);
        control.setThumbDrawable(new InsetDrawable(thumb,dp(2)));
        control.setShowText(false);
        control.setTrackTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked},new int[0]},
                new int[]{0xff197df0,0xffb9c7d6}));
        control.setSwitchMinWidth(dp(50));
        control.setOnCheckedChangeListener((v,checked)->{
            flip.run();preferences.edit().putBoolean(key,checked).apply();scene.invalidate();
        });
        row.addView(control);action(row,control::toggle);
    }
    private void camera(){
        sheet("相机");
        if(m.dualMode){
            section("双摄实验");
            loadSwitch();
            row("输出分辨率","点按切换画质",m.high?"高清  ›":"流畅  ›",()->{m.high=!m.high;m.switchMode(true);});
            row("采集策略","低延迟优先获取最新画面",m.limited?"低延迟  ›":"连续  ›",()->{m.limited=!m.limited;m.switchMode(true);});
            row("退出双摄","恢复单摄空间定位",null,()->m.switchMode(false));
        }else if(m.fusionMode){
            section("双目测距");
            row("退出融合","恢复单摄空间定位",null,()->m.switchMode(false));
        }
        section("单摄  ·  视觉惯性定位");
        for(boolean wide:new boolean[]{true,false}){
            boolean current=!m.dualMode&&!m.fusionMode&&!scene.demo&&m.preferWide==wide;
            row(wide?"超广角优先":"默认后摄",wide?"不支持时回退到默认镜头":null,
                    current?"已选":null,current?null:()->{
                        m.preferWide=wide;m.skipWide=false;
                        preferences.edit().putBoolean("wideSingle",wide).apply();
                        m.switchMode(false);
                    });
        }
        section("多摄  ·  暂停位置跟踪");
        if(!m.fusionMode)row("双目融合 SR","超广角识别，主摄辅助测距",null,()->m.switchMode(false,true));
        if(!m.dualMode)row("双摄实验","双路预览、深度和俯视点云",null,()->{m.high=false;m.switchMode(true);});
        section("设备信息");
        row("镜头标定","查看后置相机公开的参数",null,this::calibration);
    }
    private void loadSwitch(){
        toggle("负载仪表","在顶部显示温度、应用 CPU 和内存",scene.showLoad,"showLoad",()->{
            scene.showLoad=!scene.showLoad;
            monitor();
        });
    }
    private void settings(){
        sheet("设置");
        boolean canSave=!scene.demo&&!scene.raw&&scene.style!=0;
        boolean canReview=m.storage.exists()&&(!scene.demo||scene.reviewing());
        if(!m.fusionMode&&!m.dualMode&&(canSave||canReview)){
            section("实景  ·  仅本机");
            if(canSave||scene.reviewing())row(scene.overview?"返回跟随视角":"房间总览",
                    scene.overview?"恢复默认的第三人称视角":"从上方查看四周，双击返回",null,scene::toggleOverview);
            if(canSave)row("保存当前实景","仅保存已校准的地图，保留一份",null,m.storage::save);
            if(canReview){
                if(!scene.reviewing())row("离线回看","关闭相机，查看已保存的三维表面",null,m.storage::open);
                row("删除实景","从本机移除已保存的数据",null,m.storage::remove);
            }
            if(scene.reviewing()){
                row("返回实拍","重新启动后置相机",null,m::demo);
                section("显示");loadSwitch();
                return;
            }
        }
        section("测距");
        LinearLayout height=cell();
        height.addView(text("镜头离地高度",16,INK,true),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView value=text(m.lensCm+" cm",16,BLUE,true);
        height.addView(value);
        SeekBar slider=new SeekBar(m);slider.setMax(16);slider.setProgress((m.lensCm-60)/10);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(BLUE));
        slider.setContentDescription("镜头离地高度，60 至 220 厘米，每格 10 厘米");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
            public void onProgressChanged(SeekBar bar,int n,boolean user){
                if(!user)return;
                m.lensCm=60+n*10;scene.forgetDepth();value.setText(m.lensCm+" cm");
                preferences.edit().putInt("lensCm",m.lensCm).apply();
            }
        });
        group.addView(slider,MATCH_PARENT,dp(48));
        section("显示");
        toggle("物体方向","点 SR 的物体标签旋转 45°",scene.arrows,"arrows",()->scene.arrows=!scene.arrows);
        toggle("结构线","在单摄识别页标出检测到的长线",scene.showLines,"showLines",()->scene.showLines=!scene.showLines);
        toggle("三维轮廓","在 SR 中显示估算的边线和局部面",scene.showMesh,"showMesh",scene::toggleMesh);
        loadSwitch();
        section("定位与测试");
        if(!scene.demo&&!m.fusionMode)row("定位诊断","坐标、传感器、直线和恢复记录",null,this::diagnostics);
        row(scene.demo?"返回实拍":"演示场景",scene.demo?"重新打开相机":"关闭相机，预览柜体、台阶与桌面",null,m::demo);
        if(!scene.demo)row("手动重置","清除本次地图并重新启动相机",null,()->{
            m.skipWide=false;m.asked=false;m.switchMode(false,m.fusionMode);
        });
    }
    private void paragraph(String value){
        TextView v=text(value,14,INK,false);
        v.setTextIsSelectable(true);v.setLineSpacing(dp(4),1f);
        cell().addView(v,MATCH_PARENT,WRAP_CONTENT);
    }
    private void copy(String snapshot){
        section("本机快照");
        row("复制参数","仅包含文字和数值",null,()->{
            m.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("WorldSR",snapshot));
            Toast.makeText(m,"已复制参数",Toast.LENGTH_SHORT).show();
        });
    }
    void diagnostics(){
        sheet("定位诊断");
        String position=scene.coordinates(),snapshot=scene.details;
        section(scene.lens.isEmpty()?"位置":scene.lens);
        paragraph(position);
        String[] parts=snapshot.split("\n\n",2);
        section("跟踪与传感器");
        String[] metrics=parts[0].split("\n");
        if(metrics.length<8)paragraph(parts[0].isEmpty()?"等待相机读数":parts[0]);
        else{
            paragraph(metrics[0]+"\n"+metrics[1]+"\n"+metrics[7]+(metrics.length>8?"\n"+metrics[8]:""));
            section("图像与标定");
            paragraph(String.join("\n",java.util.Arrays.copyOfRange(metrics,2,7)));
        }
        if(parts.length>1){section("最近的恢复记录");paragraph(parts[1]);}
        section("实景与点云");
        String info=(scene.style==0?"SR · 暂停深度推理":scene.depthInfo.isEmpty()?"等待深度结果":scene.depthInfo)+
                "\nGL 按需绘制 "+scene.space.renderRate+" 帧/秒";
        paragraph(info);
        copy(scene.lens+"\n"+position+"\n"+snapshot+"\n"+info);
    }
    private void calibration(){
        String data=CameraInfo.describe(m.getSystemService(CameraManager.class));
        sheet("镜头标定");
        section("Camera2  ·  后置镜头");
        paragraph(data);copy(data);
    }
}
