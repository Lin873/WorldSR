package org.worldsr;

import java.util.*;

final class Target {
    static final String[] names = ("人 自行车 汽车 摩托 飞机 公交 火车 卡车 船 信号灯 消火栓 ? 停车牌 停车表 长椅 鸟 猫 狗 马 羊 牛 象 熊 斑马 长颈鹿 ? 背包 伞 ? ? 手袋 领带 行李箱 飞盘 滑雪板 单板 球 风筝 棒球棒 手套 滑板 冲浪板 球拍 瓶子 ? 酒杯 杯子 叉子 刀 勺 碗 香蕉 苹果 三明治 橙子 西兰花 胡萝卜 热狗 披萨 甜甜圈 蛋糕 椅子 沙发 盆栽 床 ? 餐桌 ? ? 马桶 ? 电视 笔记本 鼠标 遥控器 键盘 手机 微波炉 烤箱 烤面包机 水槽 冰箱 ? 书 时钟 花瓶 剪刀 玩具熊 吹风机 牙刷").split(" ");
    final int id;
    final float l,t,r,b,score;
    float x,z;
    Target(int id,float l,float t,float r,float b,float score,float focal) {
        this.id=id; this.l=l; this.t=t; this.r=r; this.b=b; this.score=score;
        // Nominal visible heights in metres. All image units normalized by long edge.
        float h=id==0?1.7f:id==46?.11f:id==43?.24f:id==72?.25f:id==76?.15f:
                id==2?1.5f:id==66?.75f:id==61||id==62?.9f:.55f;
        z=Math.max(.35f,Math.min(9,h*focal/Math.max(.01f,b-t)));
        x=((l+r)*.5f-.5f)*z/focal;
    }
    static void smooth(List<Target> current,List<Target> previous) {
        ArrayList<Target> pool=new ArrayList<>(previous);
        for(Target a:current) {
            Target best=null;
            double min=.13;
            for(Target p:pool) {
                double d=Math.hypot(a.l+a.r-p.l-p.r,a.b+a.t-p.b-p.t)*.5;
                if(p.id==a.id && d<min) {best=p; min=d;}
            }
            if(best!=null){
                pool.remove(best);
                a.x=.55f*best.x+.45f*a.x;
                a.z=.55f*best.z+.45f*a.z;
            }
        }
    }
}
