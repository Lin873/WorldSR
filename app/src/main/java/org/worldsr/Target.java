package org.worldsr;


final class Target {
    // Applies only to detector targets. The camera, avatar and ground never
    // belong to this list. AUTO preserves the SR and point-cloud policies.
    enum Models {
        AUTO, PEOPLE_ONLY, ALL;
        static Models select(boolean photo,boolean objects){
            return !photo?AUTO:objects?ALL:PEOPLE_ONLY;
        }
        boolean draws(int category,boolean mapped){
            return category==0||this==ALL||(this==AUTO&&!mapped);
        }
    }

    static final String[] names = ("人 自行车 汽车 摩托 飞机 公交 火车 卡车 船 信号灯 消火栓 ? 停车牌 停车表 长椅 鸟 猫 狗 马 羊 牛 象 熊 斑马 长颈鹿 ? 背包 伞 ? ? 手袋 领带 行李箱 飞盘 滑雪板 单板 球 风筝 棒球棒 手套 滑板 冲浪板 球拍 瓶子 ? 酒杯 杯子 叉子 刀 勺 碗 香蕉 苹果 三明治 橙子 西兰花 胡萝卜 热狗 披萨 甜甜圈 蛋糕 椅子 沙发 盆栽 床 ? 餐桌 ? ? 马桶 ? 电视 笔记本 鼠标 遥控器 键盘 手机 微波炉 烤箱 烤面包机 水槽 冰箱 ? 书 时钟 花瓶 剪刀 玩具熊 吹风机 牙刷").split(" ");
    final int id;
    final float l,t,r,b,score;
    float x,z,bearing,elevation;
    int trackId,supportId;
    float baseY;
    boolean stereo;
    float monoRange;
    float yaw,confidence; // yaw from camera forward, positive to the right
    float opacity=1;
    final float focal,nominal;
    Target(int id,float l,float t,float r,float b,float score,float focal) {
        this.id=id; this.l=l; this.t=t; this.r=r; this.b=b; this.score=score;
        // Nominal visible heights in metres. All image units normalized by long edge.
        float h=id==0?1.7f:id==46?.11f:id==43?.24f:id==72?.25f:id==76?.15f:
                id==73?.065f:id==74?.14f:id==75?.14f:id==83?.20f:id==45?.18f:id==50?.12f:
                id==81?1.75f:id==2?1.5f:id==66?.75f:id==61||id==62?.9f:.55f;
        this.focal=focal;
        nominal=h;
        project(Float.NaN,1.35f);
    }

    // Positive pitch points the back camera down. Rotate the top and bottom
    // rays into a level frame before estimating forward (ground) distance.
    void project(float pitch,float cameraHeight){
        boolean gravity=Float.isFinite(pitch);
        double down=gravity?Math.max(-1.05,Math.min(1.05,pitch)):0;
        double top=down+Math.atan((t-.5)/focal);
        double bottom=down+Math.atan((b-.5)/focal);
        elevation=(float)((top+bottom)*.5);
        double c=Math.cos(down),s=Math.sin(down);
        double factorTop=Math.max(.2,c-s*(t-.5)/focal);
        double factorBottom=Math.max(.2,c-s*(b-.5)/focal);
        double depth=nominal*focal*factorTop*factorBottom/Math.max(.01,b-t);
        boolean onFloor=id==0||id==2||id==61||id==62||id==64||id==66||id==81;
        if(gravity && onFloor && b<.985 && bottom>.12 && bottom<1.42){
            double floor=cameraHeight/Math.tan(bottom);
            // Avoid trusting a distant horizon, a desk-top detection or bad feet.
            double agreement=Math.min(floor/depth,depth/floor);
            double weight=.78*Math.min(1,(bottom-.12)/.22)
                    *Math.min(1,Math.max(0,(agreement-.26)/.32));
            if(t<.02 && floor<depth)weight=.9;
            depth+=(floor-depth)*weight;
        }
        z=(float)Math.max(.35,Math.min(9,depth));
        bearing=(float)(((l+r)*.5-.5)/focal/((factorTop+factorBottom)*.5));
        x=bearing*z;
    }
    private Target(Target t){
        id=t.id;l=t.l;this.t=t.t;r=t.r;b=t.b;score=t.score;
        focal=t.focal;nominal=t.nominal;
        bearing=t.bearing;elevation=t.elevation;
        yaw=t.yaw;confidence=t.confidence;monoRange=t.monoRange;
    }
    Target snapshot(float alpha){
        Target copy=new Target(this);
        copy.stereo=stereo && alpha==1;
        copy.baseY=baseY;copy.supportId=supportId;
        copy.trackId=trackId; copy.opacity=alpha;
        copy.x=x; copy.z=z;
        return copy;
    }
}
