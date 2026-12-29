# WorldSR 原生定位引擎

默认 Android 构建直接打包 app/src/main/jniLibs/arm64-v8a/libworldvio.so。引擎源码和 JNI 在 app/src/main/cpp。与 XRSLAM 上游相比，构建时生成一个只读访问当前优化窗口的入口，排除联网定位客户端，关闭上游异步工作线程。所有求解在单一相机线程中执行。

## 重建或替换原生库

使用 Linux x86_64、Android NDK r26d、CMake 3.31、Ninja、curl、git、tar、unzip 和 sha256sum。从仓库根目录运行下列命令。脚本首次运行时下载锁定版本并验证归档，完成后覆盖工程中的预编译库。编译并行数默认为 2。

```sh
export ANDROID_NDK_HOME=/path/to/android-ndk-r26d
bash tools/build-vio.sh
./gradlew :app:assembleDebug
```

依赖位于 build/vio。可以修改解压后的依赖并再次运行脚本以重编译、重新链接。XRSLAM 使用 4beb1a9，Ceres 使用 e809cf0，Eigen 使用 3.3.7，spdlog 使用 v1.3.1，OpenCV Android 使用 4.10.0。Eigen 部分稀疏矩阵代码适用 LGPL，允许用户修改、重新链接和调试相关库。[本版 Eigen 完整源码](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/eigen-3.3.7.tar.gz)与构建脚本中锁定的镜像相同。

## 桌面回放

准备 [EuRoC MAV](https://projects.asl.ethz.ch/datasets/euroc-mav/) 的 V1_01_easy 序列，将解压后的 mav0 目录设为 MAV。只读 cam0、imu0 与 state_groundtruth_estimate0。下列示例沿用上面下载的依赖目录。将桌面 OpenCV 4.9 的 libopencv_java490.so 放入 build/vio，使用 JDK 17 或更新版本和 Python NumPy。

```sh
D="$PWD/build/vio"
cmake -GNinja -S app/src/main/cpp -B "$D/linux" -DDEPS="$D" -DCMAKE_BUILD_TYPE=Release -DJNI_HEADERS="$JAVA_HOME/include"
cmake --build "$D/linux" --target replay worldvio -j 2
"$D/linux/replay" "$MAV" > "$D/trajectory.csv"
python3 tests/evaluate.py "$MAV" "$D/trajectory.csv"
J=app/src/main/java/org/worldsr
unzip -p "$D/opencv.aar" classes.jar > "$D/cv.jar"
javac -encoding UTF-8 -cp "$D/cv.jar" -d "$D/classes" "$J"/{Target,Tracker,Supports,Pose,Motion,Viewpoint,ImuBuffer,Navigation,Tracking,Stillness,WireMap,Panels,SampleRoom,Structure,LineDetector,Boundaries,NativeVio}.java tests/{RoomTest,GeometryTest,LineTest,JniReplay}.java
java -ea -cp "$D/classes" org.worldsr.RoomTest
java -ea -cp "$D/classes" org.worldsr.GeometryTest
java -ea -cp "$D/classes:$D/cv.jar" org.worldsr.LineTest "$D/libopencv_java490.so"
LD_LIBRARY_PATH="$D:$D/linux" java -ea -Djava.library.path="$D/linux" -cp "$D/classes:$D/cv.jar" org.worldsr.JniReplay "$MAV" "$D/libopencv_java490.so"
```

replay 使用数据集的完整标定，按时间对齐真值，计算不带尺度调整的 SE(3) 对齐误差。JniReplay 把惯性向量转换为模拟 Android 坐标，测试带行填充的直接缓冲区、时间插值、遮挡和静态图像。提供第二个参数时回放 820 帧，加入 20 帧遮挡和自动重建，并验证亮度图上的长线与同帧三维地标关联。不提供第二个参数时运行 430 帧简短回放。它没有模拟手机驱动、自动曝光或真实手机姿态服务。Android 运行性能、精度和温升须在设备上验证。
