// Usage: replay <EuRoC V1_01_easy/mav0> [max frames] > trajectory.csv
#include "vio.h"
#include <fstream>
using namespace world;
int main(int argc,char** argv){
    if(argc<2)return 2;
    cv::setNumThreads(1);
    const std::string dir=argv[1];
    auto profile=std::make_shared<Profile>(752,480,458.654,457.296,367.215,248.375,0);
    profile->q=Q(.7123014606689537,-.00770717975553743,.01049932337058727,.7017528002918887).normalized();
    profile->translation=V(-.0216401455,-.0646769868,.0098107306);
    profile->distortion=(cv::Mat_<double>(1,4)<<-.28340811,.07395907,.00019359,.0000176187114);
    Engine vio(profile);
    std::ifstream camera(dir+"/cam0/data.csv"),imu(dir+"/imu0/data.csv");
    std::string line;
    if(!getline(camera,line)||!getline(imu,line))return 3;
    int count=0,good=0;
    long long start=0;
    while(getline(camera,line)&&count++<(argc>2?atoi(argv[2]):20000)){
        long long stamp=std::stoll(line);
        if(!start)start=stamp-1000000000;
        double t=(stamp-start)*1e-9;
        std::vector<double> rows;
        while(getline(imu,line)){
            std::replace(line.begin(),line.end(),',',' ');
            std::istringstream in(line);
            long long s;
            if(!(in>>s))return 4;
            if(s<stamp-250000000)continue;
            rows.push_back((s-start)*1e-9);
            for(int j=0;j<6;j++){
                double d;
                if(!(in>>d))return 5;
                rows.push_back(d);
            }
            if(s>stamp)break;
        }
        if(rows.size()<14)continue;
        cv::Mat img=cv::imread(dir+"/cam0/data/"+std::to_string(stamp)+".png",0);
        if(img.empty())return 6;
        auto est=vio.push(t,img,rows.data(),rows.size()/7);
        std::cout<<stamp<<","<<est.valid<<","<<est.features<<","<<est.p.x()<<","<<est.p.y()<<","<<est.p.z()<<std::endl;
        good+=est.valid;
    }
    std::cerr<<"Tracked "<<good<<" frames\n";
    return good>10?0:7;
}
