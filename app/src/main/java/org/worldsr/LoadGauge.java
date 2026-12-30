package org.worldsr;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Compact 3-column readout. Only redraw on a new sample, independently of GL. */
final class LoadGauge extends View {
    private static final int BLUE=0xff075fc5,TEAL=0xff007965,INK=0xff172d44,SECONDARY=0xff465f77;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final String[] labels={"系统温控","应用 CPU","应用内存"};
    private final String[] values={"—","—","—"};
    private int heat=TEAL;
    LoadGauge(Context context){
        super(context);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setTextAlign(Paint.Align.CENTER);
    }
    String update(LoadStats s){
        labels[0]=s.heatLabel();
        values[0]=s.heatValue();values[1]=LoadStats.percent(s.cpu);values[2]=LoadStats.memory(s.pssKb*1024);
        heat=s.level>=3?0xffbf352d:s.level>=1?0xffa15300:TEAL;
        invalidate();
        return labels[0]+" "+values[0]+"，应用 CPU "+values[1]+"，应用内存 "+values[2]+"，点按查看运行负载";
    }
    private void icon(Canvas c,int index,float x,float y){
        c.save();c.translate(x,y);
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.35f);
        pen.setColor(index==0?heat:BLUE);
        if(index==0){
            c.drawArc(-1.6f,-5.5f,1.6f,-2.3f,180,180,false,pen);
            c.drawLine(-1.6f,-3.9f,-1.6f,1,pen);c.drawLine(1.6f,-3.9f,1.6f,1,pen);
            c.drawArc(-2.5f,.4f,2.5f,5.4f,-50,280,false,pen);
            c.drawLine(0,0,0,3,pen);
        }else if(index==1){
            pen.setStrokeWidth(1.85f);
            c.drawLine(-4,4,-4,1,pen);c.drawLine(-1.3f,4,-1.3f,-2,pen);
            c.drawLine(1.4f,4,1.4f,0,pen);c.drawLine(4.1f,4,4.1f,-4,pen);
        }else{
            c.drawRoundRect(-5,-3.7f,5,2.8f,1.5f,1.5f,pen);
            for(int n=-3;n<=3;n+=3){
                c.drawLine(n,-1.4f,n,.5f,pen);c.drawLine(n,3,n,4.3f,pen);
            }
        }
        pen.setStyle(Paint.Style.FILL);c.restore();
    }
    @Override protected void onDraw(Canvas c){
        c.scale(getWidth()/222f,getHeight()/56f);
        pen.setStrokeWidth(.65f);pen.setColor(0x385979a2);
        for(int x=73;x<=143;x+=70)c.drawLine(x,13,x,43,pen);
        for(int i=0;i<3;i++){
            int x=38+i*70;
            pen.setTextSize(10.6f);pen.setTypeface(Typeface.DEFAULT);
            icon(c,i,x-pen.measureText(labels[i])/2-2,17);
            pen.setColor(SECONDARY);c.drawText(labels[i],x+7,21,pen);
            pen.setTypeface(medium);pen.setTextSize(15);
            float span=pen.measureText(values[i]);
            if(span>64)pen.setTextSize(15*64/span);
            pen.setColor(i==0?heat:INK);
            c.drawText(values[i],x,41,pen);
        }
        pen.setColor(SECONDARY);pen.setStrokeWidth(1.4f);
        c.drawLine(210,25,213,28,pen);c.drawLine(213,28,210,31,pen);
    }

    /** Fixed one-minute window, newest sample on the right. No placeholder data. */
    static final class Trend extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line=new Path();
        private final int[] samples;
        Trend(Context c,int[] samples){
            super(c);this.samples=samples;
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c){
            float dp=getResources().getDisplayMetrics().density;
            float left=42*dp,top=10*dp,right=getWidth()-6*dp,span=getHeight()-2*top;
            paint.setColor(SECONDARY);paint.setTextSize(10.5f*dp);paint.setStrokeWidth(dp*.7f);
            paint.setStyle(Paint.Style.FILL);
            for(int j=0;j<=2;j++){
                float y=top+j*span/2;
                paint.setColor(SECONDARY);c.drawText((100-j*50)+"%",0,y+4*dp,paint);
                paint.setColor(0x22517ca7);c.drawLine(left,y,right,y,paint);
            }
            paint.setColor(BLUE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*dp);
            line.rewind();
            boolean start=true;
            for(int i=0;i<samples.length;i++){
                if(samples[i]<0){start=true;continue;}
                float x=left+(right-left)*i/(samples.length-1),y=top+span*(100-samples[i])/100;
                if(start)line.moveTo(x,y);else line.lineTo(x,y);
                if(i==samples.length-1||start)c.drawPoint(x,y,paint);
                if(i==samples.length-1)c.drawCircle(x,y,2.5f*dp,paint);
                start=false;
            }
            c.drawPath(line,paint);
        }
    }
}
