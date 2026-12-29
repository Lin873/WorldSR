package org.worldsr;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class LatestTest {
    public static void main(String[] args) throws Exception {
        Latest<Integer> slot=new Latest<>();
        assert !slot.schedule();
        assert slot.replace(0)==null && slot.schedule();
        for(int i=1;i<=1000;i++){
            assert slot.replace(i)==i-1;
            assert !slot.schedule();
        }
        assert slot.take()==1000;
        assert slot.take()==null;
        // Model a producer outrunning one worker. Each frame must be either
        // replaced or taken exactly once, with no backlog after shutdown.
        ExecutorService worker=Executors.newSingleThreadExecutor();
        AtomicInteger taken=new AtomicInteger(),last=new AtomicInteger(-1);
        AtomicBoolean bad=new AtomicBoolean();
        int replaced=0;
        for(int i=0;i<100000;i++){
            if(slot.replace(i)!=null)replaced++;
            if(slot.schedule())worker.execute(()->{
                Integer item=slot.take();
                if(item==null||last.getAndSet(item)>=item)bad.set(true);
                taken.incrementAndGet();
            });
        }
        worker.shutdown();
        assert worker.awaitTermination(10,TimeUnit.SECONDS);
        assert !bad.get() && last.get()==99999;
        assert replaced+taken.get()==100000;
        assert slot.take()==null;
        System.out.println("Latest-only handoff OK: "+taken.get()+" taken, "+replaced+" superseded");
    }
}
