package org.worldsr;

/** Single pending value, at most one scheduled drain. Replaced values are
 * returned to the producer so camera buffers can be released immediately. */
final class Latest<T> {
    private T pending;
    private boolean posted;
    synchronized T replace(T value){
        T old=pending;
        pending=value;
        return old;
    }
    synchronized boolean schedule(){
        if(posted||pending==null)return false;
        posted=true;
        return true;
    }
    synchronized T take(){
        T result=pending;
        pending=null;
        posted=false;
        return result;
    }
}
