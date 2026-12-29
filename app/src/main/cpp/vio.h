#pragma once
#include <xrslam/core/detail.h>
#include <xrslam/core/frontend_worker.h>
#include <xrslam/core/sliding_window_tracker.h>
#include <xrslam/extra/opencv_image.h>
#include <xrslam/map/track.h>

namespace world {
namespace xr = xrslam;
using V = xr::vector3;
using Q = xr::quaternion;
using M = xr::matrix3;

struct Profile final : xr::Config {
    int width,height;
    M K;
    Q q;
    V translation = V::Zero();
    cv::Mat distortion;
    Profile(int w,int h,double fx,double fy,double cx,double cy,int orientation)
        :width(w),height(h) {
        K << fx,0,cx, 0,fy,cy, 0,0,1;
        // Native camera pixels (before portrait rotation) to Android IMU axes.
        q=Eigen::AngleAxisd(-orientation*CV_PI/180,V::UnitZ())*
          Eigen::AngleAxisd(CV_PI,V::UnitX());
    }
    xr::vector2 camera_resolution() const override {return {double(width),double(height)};}
    M camera_intrinsic() const override {return K;}
    xr::vector4 camera_distortion() const override {return xr::vector4::Zero();}
    size_t camera_distortion_flag() const override {return 0;}
    double camera_time_offset() const override {return 0;}
    Q camera_to_body_rotation() const override {return q;}
    V camera_to_body_translation() const override {return translation;}
    Q imu_to_body_rotation() const override {return Q::Identity();}
    V imu_to_body_translation() const override {return V::Zero();}
    xr::matrix2 keypoint_noise_cov() const override {return xr::matrix2::Identity();}
    M gyroscope_noise_cov() const override {return M::Identity()*2.88e-8;}
    M accelerometer_noise_cov() const override {return M::Identity()*4e-6;}
    M gyroscope_bias_noise_cov() const override {return M::Identity()*3.76e-10;}
    M accelerometer_bias_noise_cov() const override {return M::Identity()*9e-6;}
    size_t feature_tracker_max_frames() const override {return 22;}
    size_t feature_tracker_max_keypoint_detection() const override {return 190;}
    size_t initializer_keyframe_gap() const override {return 4;}
    size_t initializer_min_matches() const override {return 35;}
    size_t initializer_min_triangulation() const override {return 24;}
    size_t solver_iteration_limit() const override {return 9;}
};
struct Estimate {
    bool valid=false;
    int features=0;
    V p=V::Zero(),forward=V::Zero(),right=V::Zero();
    std::vector<V> points;
};

// All calls are serialized. XRSLAM's built-in threading and remote service are off.
class Engine {
    std::shared_ptr<Profile> config;
    xr::XRSLAM::Detail tracker;
    cv::Mat mapX,mapY;
    double lastImu=-1;
public:
    explicit Engine(std::shared_ptr<Profile> c):config(c),tracker(c){
        if(!c->distortion.empty()){
            cv::Mat k;
            cv::eigen2cv(c->K,k);
            cv::initUndistortRectifyMap(k,c->distortion,cv::Mat(),k,
                cv::Size(c->width,c->height),CV_16SC2,mapX,mapY);
        }
    }
    // Each row contains t, angular velocity and specific force, interpolated
    // onto one clock. Include exactly one bracketing sample after exposure.
    Estimate push(double t,const cv::Mat& input,const double* row,int n){
        if(n<1||row[7*(n-1)]<=t||lastImu>=t)throw std::invalid_argument("IMU coverage");
        auto image=std::make_shared<xr::extra::OpenCvImage>();
        if(mapX.empty())input.copyTo(image->image);
        else cv::remap(input,image->image,mapX,mapY,cv::INTER_LINEAR);
        image->t=t;
        tracker.track_camera(image);
        for(int i=0;i<n;i++,row+=7){
            if(row[0]<=lastImu||!std::isfinite(row[0]))throw std::invalid_argument("IMU order");
            lastImu=row[0];
            tracker.track_gyroscope(row[0],row[1],row[2],row[3]);
            tracker.track_accelerometer(row[0],row[4],row[5],row[6]);
        }
        Estimate result;
        auto* window=tracker.frontend->window();
        if(!window)return result;
        auto [stamp,pose,motion]=window->get_latest_state();
        if(std::abs(stamp-t)>1e-5||!pose.p.allFinite()||!pose.q.coeffs().allFinite())return result;
        auto* map=window->map.get();
        auto* frame=map->get_frame(map->frame_num()-1);
        if(!frame->subframes.empty())frame=frame->subframes.back().get();
        result.p=pose.p;
        result.forward=pose.q*(config->q*V::UnitZ());
        result.right=pose.q*(config->q*V::UnitX());
        for(size_t i=0;i<frame->keypoint_num();i++){
            auto tr=frame->get_track(i);
            if(!tr||!tr->all_tagged(xr::TT_VALID,xr::TT_TRIANGULATED,xr::TT_STATIC))continue;
            V v=tr->get_landmark_point();
            if(!v.allFinite()||(v-pose.p).norm()>14)continue;
            result.features++;
            if(tr->keypoint_num()>=4)result.points.push_back(v);
        }
        result.valid=result.features>=10;
        return result;
    }
};
}
