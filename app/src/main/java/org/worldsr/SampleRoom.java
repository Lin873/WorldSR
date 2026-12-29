package org.worldsr;

import java.util.*;
import org.worldsr.WireMap.Edge;
import org.worldsr.WireMap.V;

/** Synthetic edges only for the offline demo. Panels use the live geometry rules. */
final class SampleRoom {
    private final List<Edge> edges=new ArrayList<>();
    private void side(V a,V b){
        Edge next=new Edge(a,b);
        for(Edge e:edges)if(e.same(next))return;
        edges.add(next);
    }
    private void quad(V a,V b,V c,V d){
        side(a,b);side(b,c);side(c,d);side(d,a);
    }
    static WireMap.Mesh create(){
        SampleRoom r=new SampleRoom();
        for(int i=0;i<5;i++){
            double y=.19*i,z=4.25+.39*i;
            V a=new V(1.00,y+.19,z),b=new V(2.03,y+.19,z);
            r.quad(a,b,new V(2.03,y,z),new V(1.00,y,z));
            r.quad(a,b,new V(2.03,y+.19,z+.39),new V(1.00,y+.19,z+.39));
        }
        double l=-2.10,x=-.91,z=6.32;
        for(int i=0;i<3;i++){
            double y=.73*i;
            r.quad(new V(l,y,z),new V(x,y,z),new V(x,y+.73,z),new V(l,y+.73,z));
            r.quad(new V(x,y,z),new V(x,y,z+.58),new V(x,y+.73,z+.58),new V(x,y+.73,z));
        }
        r.quad(new V(l,2.19,z),new V(x,2.19,z),new V(x,2.19,z+.58),new V(l,2.19,z+.58));
        return new WireMap.Mesh(r.edges,new Panels().build(r.edges,Collections.emptyList(),0));
    }
}
