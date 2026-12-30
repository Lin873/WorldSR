package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.V;

/**
 * A single, bounded world-coordinate surfel pool, owned by the depth worker.
 * Project the pool before changing it: a new measurement cannot match itself.
 * A texture chart is only a UV address book. A live ID has exactly one owner
 * and can contribute to exactly one draw patch, regardless of its age.
 */
final class SurfelMap {
    static final int LIMIT=49152, CHARTS=12;
    private static final int GRID=113*113, CAPACITY=LIMIT+GRID+1;
    private static final int HOLD=-1;
    private static final int SINGLE_AGE=18, STABLE_AGE=150, MIN_CHART_POINTS=32;

    // Stable indices instead of per-frame Java objects. Slot zero means empty.
    private final float[] x=new float[CAPACITY],y=new float[CAPACITY],z=new float[CAPACITY];
    private final float[] nx=new float[CAPACITY],ny=new float[CAPACITY],nz=new float[CAPACITY];
    private final float[] radius=new float[CAPACITY],weight=new float[CAPACITY];
    private final int[] color=new int[CAPACITY],seen=new int[CAPACITY],last=new int[CAPACITY];
    private final int[] slot=new int[CAPACITY],free=new int[CAPACITY];
    private final Chart[] owner=new Chart[CAPACITY];
    private int used,freeCount,serial;

    // Pending contradictions are not geometry. Positions are stored in world space.
    private final float[] px=new float[CAPACITY],py=new float[CAPACITY],pz=new float[CAPACITY];
    private final int[] pending=new int[CAPACITY],candidateColor=new int[CAPACITY];

    // Per-exposure visibility lists and scratch buffers.
    private final int[] head=new int[GRID],link=new int[CAPACITY],choice=new int[GRID],behind=new int[GRID];
    private final float[] projected=new float[CAPACITY],normal=new float[GRID*3];
    private final boolean[] trusted=new boolean[GRID];
    private final ArrayDeque<Chart> charts=new ArrayDeque<>();
    private final float[] uvz=new float[3];
    int matched,conflicts,confirmed,added,stable;
    // Lifetime totals for this local map. Rebinding a matched point to
    // a newer texture is not a deletion. A new origin starts fresh counters.
    long expiredPoints,capacityPoints,fragmentPoints,replacedPoints,archivedPoints;
    int integrations(){return serial;}
    int size(){return used-freeCount;}

    private static final class Chart {
        final int[] ids;
        final BitSet verified=new BitSet();
        DepthCamera view;
        byte[] rgba;
        int live;
        boolean dirty=true;
        DepthMap.Surface draw;
        Chart(DepthCamera view,byte[] rgba,int n){
            this.view=view;this.rgba=rgba;ids=new int[n];
        }
    }

    void clear(){
        Arrays.fill(owner,null);
        Arrays.fill(pending,0);
        charts.clear();
        used=freeCount=serial=stable=0;
        expiredPoints=capacityPoints=fragmentPoints=replacedPoints=archivedPoints=0;
    }

    // Rebase only the rolling detail. Published geometry and fixed room
    // references must not move. New texture identities invalidate GL slots.
    void rebase(RoomLoop.Transform t){
        for(Chart c:charts){
            c.view=c.view.mapped(t);c.draw=null;c.rgba=c.rgba.clone();c.dirty=true;
        }
        for(int i=1;i<=used;i++)if(owner[i]!=null){
            float a=x[i],b=z[i],u=nx[i],v=nz[i];
            x[i]=(float)t.x(a,b);z[i]=(float)t.z(a,b);
            nx[i]=t.c*u+t.s*v;nz[i]=t.c*v-t.s*u;
            pending[i]=0;
        }
    }

    private void unbind(int id){
        Chart chart=owner[id];
        chart.ids[slot[id]]=0;
        chart.live--;chart.dirty=true;
        owner[id]=null;
    }
    private void remove(int id){
        unbind(id);
        free[freeCount++]=id;
    }

    private void project(DepthCamera view,int w,int h){
        Arrays.fill(head,0,w*h,0);
        Arrays.fill(behind,0,w*h,0);
        for(int id=1;id<=used;id++){
            if(owner[id]==null)continue;
            // Age in successful integrations only. Tracking pauses never age the map.
            if(serial-last[id]>(seen[id]<2?SINGLE_AGE:STABLE_AGE)){
                expiredPoints++;remove(id);continue;
            }
            if(!view.project(x[id],y[id],z[id],uvz))continue;
            int i=Math.min(h-1,(int)(uvz[1]*h))*w+Math.min(w-1,(int)(uvz[0]*w));
            projected[id]=uvz[2];link[id]=head[i];head[i]=id;
        }
    }

    private static int sample(byte[] rgba,float[] rays,int i){
        int u=(int)(rays[i*5+3]*256),v=(int)(rays[i*5+4]*256),o=(v*256+u)*4;
        return (rgba[o]&255)<<16|(rgba[o+1]&255)<<8|rgba[o+2]&255;
    }
    private static int difference(int a,int b){
        return Math.abs((a>>16)-(b>>16))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
    }
    private static int mix(int a,int b){
        return ((((a&0xff00ff)*3+(b&0xff00ff))>>2)&0xff00ff)|
                ((((a&0xff00)*3+(b&0xff00))>>2)&0xff00);
    }

    private static int adjacent(float[] d,int i,int minus,int plus){
        float a=minus<0||d[minus]<=0?Float.MAX_VALUE:Math.abs(d[i]-d[minus]);
        float b=plus>=d.length||d[plus]<=0?Float.MAX_VALUE:Math.abs(d[i]-d[plus]);
        return Math.min(a,b)>.025f+.05f*d[i]?i:a<b?minus:plus;
    }
    // One-sided derivatives avoid measuring the normal across a silhouette.
    private void normals(float[] d,float[] rays,int w){
        for(int i=0;i<d.length;i++){
            if(d[i]<=0)continue;
            int u=adjacent(d,i,i%w==0?-1:i-1,i%w==w-1?d.length:i+1);
            int v=adjacent(d,i,i-w,i+w);
            int o=i*5,a=u*5,b=v*5;
            float ax=d[u]*rays[a]-d[i]*rays[o],ay=d[u]*rays[a+1]-d[i]*rays[o+1],az=d[u]*rays[a+2]-d[i]*rays[o+2];
            float bx=d[v]*rays[b]-d[i]*rays[o],by=d[v]*rays[b+1]-d[i]*rays[o+1],bz=d[v]*rays[b+2]-d[i]*rays[o+2];
            float l=ay*bz-az*by,m=az*bx-ax*bz,n=ax*by-ay*bx;
            float norm=(float)Math.sqrt(l*l+m*m+n*n);
            if(norm<1e-9f){
                l=-rays[o];m=-rays[o+1];n=-rays[o+2];
                norm=(float)Math.sqrt(l*l+m*m+n*n);
            }
            if(l*rays[o]+m*rays[o+1]+n*rays[o+2]>0)norm=-norm;
            normal[3*i]=l/norm;normal[3*i+1]=m/norm;normal[3*i+2]=n/norm;
        }
    }

    // Intersect the new ray with the old tangent plane, only inside the
    // surfel footprint. Reusing the old camera's optical depth would drift.
    private float predict(int id,V eye,float[] rays,int i){
        int o=i*5;
        float dot=nx[id]*rays[o]+ny[id]*rays[o+1]+nz[id]*rays[o+2];
        if(Math.abs(dot)<.3f)return projected[id];
        double plane=nx[id]*(x[id]-eye.x)+ny[id]*(y[id]-eye.y)+nz[id]*(z[id]-eye.z);
        float d=(float)(plane/dot);
        return d>.27f&&d<8&&Math.abs(d-projected[id])<radius[id]*1.8f?d:projected[id];
    }

    private boolean repeats(int id,V eye,float[] rays,int i,float d,int rgb){
        int o=i*5;
        float a=(float)(eye.x+d*rays[o]),b=(float)(eye.y+d*rays[o+1]),c=(float)(eye.z+d*rays[o+2]);
        float dx=px[id]-a,dy=py[id]-b,dz=pz[id]-c;
        float tolerance=.025f+.045f*d+radius[id];
        boolean repeated=pending[id]==serial-1&&pending[id]>0&&difference(candidateColor[id],rgb)<85&&
                dx*dx+dy*dy+dz*dz<tolerance*tolerance;
        px[id]=a;py[id]=b;pz[id]=c;candidateColor[id]=rgb;pending[id]=serial;
        return repeated;
    }

    // At most one additional, independently confirmed occluded surface may
    // survive along the ray. Other projected duplicates surrender their UVs.
    private int background(int i,int visible,float d,int rgb){
        int result=0;
        for(int id=head[i];id!=0;id=link[id]){
            if(id==visible||projected[id]<d+.055f+.07f*d||difference(rgb,color[id])<90)continue;
            if(result==0||projected[id]<projected[result])result=id;
        }
        return result;
    }

    private void associate(V eye,int i,float[] d,float[] rays,int rgb,boolean corroborated){
        trusted[i]=true;
        int front=head[i],best=0;
        float cost=Float.POSITIVE_INFINITY;
        for(int id=head[i];id!=0;id=link[id]){
            if(projected[id]<projected[front])front=id;
            float err=Math.abs(projected[id]-d[i]);
            float tolerance=.032f+.042f*d[i]+Math.min(.06f,radius[id]);
            if(err>tolerance)continue;
            float alignment=nx[id]*normal[3*i]+ny[id]*normal[3*i+1]+nz[id]*normal[3*i+2];
            if(alignment<.42f&&err>.025f)continue;
            float score=err/tolerance+.002f*difference(rgb,color[id])+.3f*(1-alignment);
            if(score<cost){cost=score;best=id;}
        }
        if(best!=0){
            float old=predict(best,eye,rays,i);
            float gain=1f/(1f+weight[best]);
            d[i]=old+(d[i]-old)*gain;
            pending[best]=0;
            behind[i]=background(i,best,d[i],rgb);
            choice[i]=best;
            return;
        }

        conflicts++;
        float prev=predict(front,eye,rays,i);
        boolean repeated=repeats(front,eye,rays,i,d[i],rgb);
        if(difference(color[front],rgb)<90){
            // Appearance agrees, depth doesn't. Keep one identity even on
            // large jumps; only persistent evidence may move its geometry.
            float limit=.008f+.018f*prev;
            // A separate key view agreeing twice can correct a bad initial
            // association much faster than two monocular guesses alone.
            if(repeated&&corroborated)prev+=.65f*(d[i]-prev);
            else if(repeated)prev+=Math.max(-limit,Math.min(limit,d[i]-prev));
            d[i]=prev;
            choice[i]=front;trusted[i]=false;
            behind[i]=background(i,front,prev,rgb);
        }else if(!repeated){
            choice[i]=HOLD;
        }else{
            // Confirmed nearer object hides, but does not erase, its background.
            // A confirmed farther observation clears stale foreground.
            confirmed++;pending[front]=0;
            if(d[i]<prev)behind[i]=front;
            choice[i]=0;
        }
    }

    // Rotating or moving the camera leaves subpixel gaps in forward projection.
    // Keep new samples in these gaps on the adjacent, colour-compatible surface.
    private float fill(V eye,int i,int w,int h,float[] rays,float d,int rgb){
        int u=i%w,v=i/w;
        if(u==0||u==w-1||v==0||v==h-1)return d;
        float sum=0;
        int n=0;
        for(int j=0;j<4;j++){
            int cell=i+(j==0?-1:j==1?1:j==2?-w:w);
            int id=head[cell];
            if(id==0||link[id]!=0||difference(color[id],rgb)>55)continue;
            float old=predict(id,eye,rays,i);
            if(n>0&&Math.abs(old-sum/n)>.04f+.045f*old)continue;
            sum+=old;n++;
        }
        if(n<2)return d;
        float mean=sum/n;
        return Math.abs(mean-d)>.055f+.055f*d?mean:(d+mean)*.5f;
    }

    // After disocclusion, projection rounding can leave a one-cell gap
    // between two matches to the same background. Use only measured depths
    // flanked by independent matches. Neither masks nor holes can propagate.
    private boolean flanked(int i,int step,float[] d,float[] rays,byte[] rgba){
        int a=i-step,b=i+step;
        if(choice[a]<=0||choice[b]<=0||!trusted[a]||!trusted[b])return false;
        float tolerance=.018f+.03f*d[i];
        if(Math.abs(d[a]-d[i])>tolerance||Math.abs(d[b]-d[i])>tolerance)return false;
        int rgb=sample(rgba,rays,i);
        return difference(rgb,sample(rgba,rays,a))<65&&difference(rgb,sample(rgba,rays,b))<65;
    }

    private void bind(Chart current,int i,float d,float[] rays,int rgb,float footprint){
        int id=choice[i],o=i*5;
        V eye=current.view.lens.eye;
        if(id==0){
            id=freeCount==0?++used:free[--freeCount];
            nx[id]=normal[3*i];ny[id]=normal[3*i+1];nz[id]=normal[3*i+2];
            weight[id]=1;seen[id]=1;pending[id]=0;color[id]=rgb;added++;
        }else{
            unbind(id);
            if(trusted[i]){
                float gain=1/(weight[id]+1);
                float a=nx[id]+gain*(normal[3*i]-nx[id]);
                float b=ny[id]+gain*(normal[3*i+1]-ny[id]);
                float c=nz[id]+gain*(normal[3*i+2]-nz[id]);
                float len=(float)Math.sqrt(a*a+b*b+c*c);
                if(len>.1f){nx[id]=a/len;ny[id]=b/len;nz[id]=c/len;}
                color[id]=mix(color[id],rgb);
                weight[id]=Math.min(9,weight[id]+1);seen[id]++;matched++;
            }else weight[id]=Math.max(1,weight[id]-.3f);
        }
        x[id]=(float)(eye.x+d*rays[o]);y[id]=(float)(eye.y+d*rays[o+1]);z[id]=(float)(eye.z+d*rays[o+2]);
        radius[id]=Math.max(.004f,d*footprint);
        last[id]=serial;slot[id]=i;owner[id]=current;
        current.ids[i]=id;current.live++;
        if(seen[id]>=2&&trusted[i])current.verified.set(i);
    }

    private DepthMap.Surface extract(Chart chart){
        if(!chart.dirty)return chart.draw;
        int n=chart.ids.length;
        boolean[] keep=new boolean[n];
        BitSet stable=new BitSet(n);
        // If IDs only left this chart, its remaining geometry didn't move.
        // Share the frozen vertex buffer and replace only the visible indices.
        float[] vertices=chart.draw==null?new float[n*5]:chart.draw.vertices;
        float[] d=chart.draw==null?new float[n]:chart.draw.depth;
        V eye=chart.view.lens.eye,f=chart.view.lens.forward;
        int w=DepthMap.columns(chart.view.spanU),h=n/w;
        for(int i=0;i<n;i++){
            int id=chart.ids[i];
            if(id==0)continue;
            keep[i]=true;
            if(chart.verified.get(i))stable.set(i);
            if(chart.draw!=null)continue;
            d[i]=(float)((x[id]-eye.x)*f.x+(y[id]-eye.y)*f.y+(z[id]-eye.z)*f.z);
            vertices[i*5]=x[id];vertices[i*5+1]=Math.abs(y[id])<.07f?.008f:y[id];
            vertices[i*5+2]=z[id];
            vertices[i*5+3]=(i%w+.5f)/w;vertices[i*5+4]=(i/w+.5f)/h;
        }
        chart.draw=new DepthMap.Surface(chart.view,d,chart.rgba,vertices,keep,w,h,stable);
        chart.dirty=false;
        return chart.draw;
    }

    private double priority(Chart c,V eye){
        int stable=0;
        for(int id:c.ids)if(id!=0&&seen[id]>=2)stable++;
        return (c.live+stable*1.5)/(1+c.view.lens.eye.distance(eye));
    }
    private void prune(){
        for(Iterator<Chart> it=charts.iterator();it.hasNext();){
            Chart chart=it.next();
            if(chart.live<MIN_CHART_POINTS){
                fragmentPoints+=chart.live;
                for(int id:chart.ids)if(id!=0)remove(id);
                it.remove();
            }
        }
        while(size()>LIMIT||charts.size()>CHARTS){
            Chart recent=charts.getFirst(),victim=charts.getLast();
            double score=priority(victim,recent.view.lens.eye);
            for(Chart other:charts){
                if(other==recent||other==victim)continue;
                double s=priority(other,recent.view.lens.eye);
                if(s<score){victim=other;score=s;}
            }
            charts.remove(victim);capacityPoints+=victim.live;
            for(int id:victim.ids)if(id!=0)remove(id);
        }
    }

    List<DepthMap.Surface> integrate(DepthCamera view,float[] d,float[] rays,byte[] rgba,int w,int h,boolean[] supported){
        return integrate(view,d,rays,rgba,w,h,supported,null);
    }
    List<DepthMap.Surface> integrate(DepthCamera view,float[] d,float[] rays,byte[] rgba,int w,int h,boolean[] supported,RoomMap room){
        serial++;added=matched=conflicts=confirmed=0;
        project(view,w,h);
        normals(d,rays,w);
        for(int i=0;i<d.length;i++){
            if(d[i]<=0){choice[i]=HOLD;continue;}
            int rgb=sample(rgba,rays,i);
            if(head[i]==0){
                choice[i]=0;
                d[i]=fill(view.lens.eye,i,w,h,rays,d[i],rgb);
            }else associate(view.lens.eye,i,d,rays,rgb,supported[i]);
        }
        for(int i=w;i<d.length-w;i++){
            if(choice[i]!=HOLD||d[i]<=0||i%w==0||i%w==w-1)continue;
            if(projected[head[i]]>=d[i])continue;
            if(flanked(i,1,d,rays,rgba)||flanked(i,w,d,rays,rgba)){
                choice[i]=0;confirmed++;
            }
        }
        Chart current=new Chart(view,rgba,d.length);
        float footprint=(float)(.85*Math.max(view.width/view.lens.k[0],view.height/view.lens.k[1])/112);
        for(int i=0;i<d.length;i++){
            if(choice[i]==HOLD)continue;
            for(int id=head[i];id!=0;id=link[id]){
                if(id!=choice[i]&&id!=behind[i]){replacedPoints++;remove(id);}
            }
            bind(current,i,d[i],rays,sample(rgba,rays,i),footprint);
        }
        // Hand off measured out-of-view detail to its intact keyframe.
        // Retaining sparse strips of stale UVs here would punch holes in it.
        if(room!=null&&room.size()>0){
            for(int id=1;id<=used;id++){
                if(owner[id]==null||owner[id]==current)continue;
                if(room.owned(x[id],y[id],z[id],color[id],null)){
                    remove(id);archivedPoints++;
                }
            }
        }
        charts.addFirst(current);
        prune();
        stable=0;
        for(int id=1;id<=used;id++)if(owner[id]!=null&&seen[id]>=2)stable++;
        List<DepthMap.Surface> result=new ArrayList<>(charts.size());
        for(Chart chart:charts)result.add(extract(chart));
        return result;
    }
}
