package org.worldsr;

import java.nio.ByteBuffer;

final class NativeVio {
    static native long open(int w,int h,int angle,double[] k);
    static native int estimate(long handle,double t,ByteBuffer y,int offset,int stride,
            int w,int h,double[] imu,int n,double[] result);
    static native void destroy(long handle);

}
