#include <jni.h>
#include "vio.h"
using namespace world;

extern "C" JNIEXPORT jlong JNICALL Java_org_worldsr_NativeVio_open(
        JNIEnv* env,jclass,jint w,jint h,jint angle,jdoubleArray parameters){
    try {
        double a[9];
        if(env->GetArrayLength(parameters)!=9)return 0;
        env->GetDoubleArrayRegion(parameters,0,9,a);
        auto cfg=std::make_shared<Profile>(w,h,a[0],a[1],a[2],a[3],angle);
        if(a[4]!=0||a[5]!=0||a[6]!=0||a[7]!=0||a[8]!=0)
            cfg->distortion=cv::Mat(1,5,CV_64F,a+4).clone();
        cv::setNumThreads(2);
        return reinterpret_cast<jlong>(new Engine(cfg));
    } catch(...){return 0;}
}
extern "C" JNIEXPORT void JNICALL Java_org_worldsr_NativeVio_destroy(JNIEnv*,jclass,jlong ptr){
    delete reinterpret_cast<Engine*>(ptr);
}
extern "C" JNIEXPORT jint JNICALL Java_org_worldsr_NativeVio_estimate(
        JNIEnv* env,jclass,jlong ptr,jdouble t,jobject y,jint offset,jint stride,jint w,jint h,
        jdoubleArray imu,jint rows,jdoubleArray out){
    try {
        auto* pixels=static_cast<uint8_t*>(env->GetDirectBufferAddress(y));
        if(!ptr||!pixels||offset<0||stride<w||w<1||h<1||
           env->GetDirectBufferCapacity(y)<offset+(h-1L)*stride+w||
           rows<1||rows>256||env->GetArrayLength(imu)<rows*7||env->GetArrayLength(out)<610)return -1;
        std::vector<double> data(rows*7);
        env->GetDoubleArrayRegion(imu,0,rows*7,data.data());
        cv::Mat frame(h,w,CV_8U,pixels+offset,stride);
        auto pose=reinterpret_cast<Engine*>(ptr)->push(t,frame,data.data(),rows);
        std::vector<double> result{double(pose.features)};
        for(const auto& v:{pose.p,pose.forward,pose.right})
            result.insert(result.end(),v.data(),v.data()+3);
        for(const auto& v:pose.points){
            if(result.size()>=610)break;
            result.insert(result.end(),v.data(),v.data()+3);
        }
        env->SetDoubleArrayRegion(out,0,result.size(),result.data());
        return pose.valid?int(result.size()):0;
    } catch(...){return -1;}
}
