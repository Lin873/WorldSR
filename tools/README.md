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
javac -encoding UTF-8 -cp "$D/cv.jar" -d "$D/classes" "$J"/{Target,Tracker,Supports,Pose,Motion,Viewpoint,ImuBuffer,Navigation,Tracking,Stillness,DepthCamera,DepthScale,DepthPlanes,DepthReferences,SurfelMap,RoomMap,RoomLoop,RoomPlanes,SurfaceRepair,DepthMap,Snapshot,WireMap,Panels,SampleRoom,Structure,LineDetector,Boundaries,NativeVio}.java tests/{RoomTest,GeometryTest,DepthTest,SurfaceTest,SurfelTest,RoomTurnTest,RoomLoopTest,SurfaceQualityTest,LineTest,JniReplay}.java
java -ea -cp "$D/classes" org.worldsr.RoomTest
java -ea -cp "$D/classes" org.worldsr.GeometryTest
java -ea -cp "$D/classes" org.worldsr.DepthTest
java -ea -cp "$D/classes" org.worldsr.SurfaceTest
java -ea -cp "$D/classes" org.worldsr.SurfelTest
java -ea -cp "$D/classes" org.worldsr.RoomTurnTest
java -ea -cp "$D/classes" org.worldsr.RoomLoopTest
java -ea -cp "$D/classes" org.worldsr.SurfaceQualityTest
java -ea -cp "$D/classes:$D/cv.jar" org.worldsr.LineTest "$D/libopencv_java490.so"
LD_LIBRARY_PATH="$D:$D/linux" java -ea -Djava.library.path="$D/linux" -cp "$D/classes:$D/cv.jar" org.worldsr.JniReplay "$MAV" "$D/libopencv_java490.so"
```

replay 使用数据集的完整标定，按时间对齐真值，计算不带尺度调整的 SE(3) 对齐误差。JniReplay 把惯性向量转换为模拟 Android 坐标，测试带行填充的直接缓冲区、时间插值、遮挡和静态图像。提供第二个参数时回放 820 帧，加入 20 帧遮挡和自动重建，并验证亮度图上的长线与同帧三维地标关联。不提供第二个参数时运行 430 帧简短回放。它没有模拟手机驱动、自动曝光或真实手机姿态服务。Android 运行性能、精度和温升须在设备上验证。

### 端侧深度模型的离线检查

沿用上面的 Linux JNI 环境，在项目根目录执行。准备 Python 3.11 虚拟环境，使用与 APK 同版本的 TensorFlow Lite CPU 运行库。下载 [Open3D 的 SampleRedwoodRGBDImages](https://github.com/isl-org/open3d_downloads/releases/download/20220201-data/SampleRedwoodRGBDImages.zip)，将解压后含有 color 和 depth 两个目录的路径赋给 REDWOOD。数据集和推理结果无需提交。

```bash
python -m pip install tflite-runtime==2.14.0 numpy==1.26.4 Pillow
python tools/replay_depth.py "$MAV" "$D/predictions"
LD_LIBRARY_PATH="$D:$D/linux" java -ea -Djava.library.path="$D/linux" -cp "$D/classes:$D/cv.jar" org.worldsr.JniReplay "$MAV" "$D/libopencv_java490.so" "$D/predictions"
python tools/replay_depth.py --redwood "$REDWOOD" "$D/redwood-predictions"
javac -encoding UTF-8 -cp "$D/classes" -d "$D/classes" tests/RgbdTest.java
java -ea -cp "$D/classes" org.worldsr.RgbdTest "$REDWOOD" "$D/redwood-predictions"
```

EuRoC 的 cam0 图像本身是正向的，回放每五帧推理一次，使用同一时刻的位姿和三维地标。v1.1.0 在 820 帧中取 164 帧推理，排除遮挡和定位无效的帧后，131 帧进入校准，128 帧通过一致性检查。插入的 20 帧黑屏中没有有效定位，第 471 帧恢复。检查每个保留的表面都来自当前地图。本轮回放中 105 帧使用了立面校正，112 帧复用了视角参考。通过率只反映内部一致性。

下表为 v1.1.2 的结果。Redwood 的五帧来自同一场景。每帧随机选择 96 个有效真值点模拟稀疏地标，其余有效网格点按原始深度图计算误差。每帧单独建图，不传递历史深度。这五帧用于比较和选择局部校正方案，样本之间高度相关，结果不代表新场景或手机精度。

| 帧 | 留出点数 | 拟合内点 | 绝对误差中位数（米） | 绝对误差 P90（米） | 平均绝对相对误差 |
| --- | --- | --- | --- | --- | --- |
| 0 | 8360 | 77 | 0.038 | 0.610 | 0.087 |
| 1 | 8391 | 76 | 0.055 | 0.504 | 0.082 |
| 2 | 8408 | 79 | 0.044 | 0.566 | 0.082 |
| 3 | 8423 | 73 | 0.056 | 0.450 | 0.079 |
| 4 | 8433 | 78 | 0.043 | 0.451 | 0.073 |

<a id="surfel-110"></a>
<a id="quality-112"></a>

### v1.1.2 实景补缝与碎片回归

下图是同一个模拟平面在随机丢掉 10% 采样后的 OpenGL ES 渲染。左图为 v1.1.1，右图为 v1.1.2。蓝色表示表面，白色表示背景。此对照只用三维表面修复，未启用后续屏幕补色。

<p>
<img src="../docs/gaps-before-112.png" width="48%" alt="v1.1.1 平面缺口"/>
<img src="../docs/gaps-after-112.png" width="48%" alt="v1.1.2 同样输入下修复的平面"/>
</p>

**有真值的合成测试**　用上文的 Java 命令运行 `SurfaceQualityTest`。在 96 × 72 网格上，按 3%、6%、10%、15% 四档随机丢点，每档使用种子 347 至 351。每格取 8 × 8 个子采样，外圈排除四格。相同种子在 v1.1.1 的未覆盖数为 1,188,672，v1.1.2 为 24,224，共 7,015,680 次采样，下降 97.96%。在独立测试中注入 48 块未确认的 2 × 2 或 3 × 3 前景碎片，绘出的数量从 48 降至 0。回归阈值分别为至少减少 70% 和 80%。另验证多帧确认的细节、斜面、大孔洞及 10 和 35 厘米的深度台阶。合成显示器测试中 63 条射线都只命中一层，0.62 米前景和 1 米背景可共存。

**实际着色器**　在 Linux 安装 Mesa EGL、libGL 和 NumPy 后，从根目录执行 `python tests/photo_gl.py`。程序用离屏 OpenGL ES 编译应用着色器，检查横纵两个方向的 12 像素缺口、13 像素缺口、单边轮廓、前后冲突、过远深度和原始 RGB。纯实景模式先将带纹理的表面绘制到最大 840 × 1680 的缓冲区，再逐行、逐列找缺口两端最近的有效像素。每个方向至多补 12 个内部像素，两端的观察深度需接近。大视角下不同物体可能投影到相似深度，这一步不能证明它们属于同一物体。启用 SR 叠加或驱动不支持离屏处理时，保留三维表面修复，跳过屏幕补色。

**真实序列离线检查**　两版本使用相同的相机位姿、深度预测和图像。EuRoC 回放中按每 50 帧取样，取 12 个有标定的多帧地图。另单独检查上述 5 帧 Redwood。每个样本相对原朝向旋转 0、−0.40、+0.43 弧度，用 Mesa 在 780 × 1680 分辨率下画出无 SR 叠加的覆盖图。对透明背景做四连通分析，排除触碰屏幕边缘的区域。小孔指面积不超过 64 像素的封闭背景，碎片指面积不超过 64 像素的八连通前景。下表汇总各视角的计数，包含真实空隙和遮挡，不代表连续表面的真值误差。样本也用于开发调参。

| 回放 | 指标 | v1.1.1 | v1.1.2 | 降幅 |
| --- | --- | ---: | ---: | ---: |
| EuRoC，36 视角 | 小孔像素 | 67,258 | 34,964 | 48.0% |
| | 全部封闭空隙像素 | 1,651,522 | 1,044,578 | 36.8% |
| | 孤立小块数量 | 1,649 | 63 | 96.2% |
| Redwood，15 视角 | 小孔像素 | 847 | 459 | 45.8% |
| | 全部封闭空隙像素 | 95,373 | 60,544 | 36.5% |
| | 孤立小块数量 | 26 | 3 | 88.5% |

真实回放的小孔降幅仍低于 70%。在 Linux 同次回放中，单次建图平均用时从 36.5 ms 增至 47.7 ms，不含模型推理和绘制。820 帧中定位接受 666 帧，插入的 20 帧黑屏无误接受，第 471 帧恢复。128/131 帧通过尺度校准。离屏路径临时颜色与深度缓冲区最多约 13.5 MiB。以上数据无法推断 vivo X100 的跟踪帧率、温升或耗电量。

### v1.1.0 表面融合回归

- `SurfelTest` 固定相机位置，朝向依次为 −4°、0°、+4°。保持屏幕图像不变，背景地标提供尺度，屏幕局部估距依次为 1.00、0.84、0.68 米。用世界坐标中的直线求交渲染使用的三角形。在屏幕中央附近，v1.0.1 第三帧同时命中 0.68、0.84 和 1.00 米，v1.1.0 只命中 1.00 米。反向输入时，第三帧只命中 0.68 米。两种次序下，屏幕内部的 9 × 7 条采样线均只命中一层。这项测试不验证绝对距离。
- [网格截面图](../docs/monitor-110.svg)取第三帧，固定世界坐标 Y = 1.308 米，沿 X 每 2 毫米采样一次，取交点的 Z 值。只画出 X 在 ±0.35 米内的水平截面。三帧深度为人为注入，未使用手机拍摄图像。
- 模拟 0.62 米处出现与屏幕颜色不同的遮挡物。单次异常没有写成新层，连续两次确认后中心能查到 0.62 和 1.00 米两层。遮挡物移走后首帧恢复，63 条采样线无重复和缺失。另检查连续转动 65 次后的容量与已发布网格的不可变性。
- 采用下方同样的回转扰动，目标宽度从 1.658 米变为 1.672 米，变化约 0.87%。Redwood 固定首图更换六组地标的平均深度变化为 0.27 厘米，独立拟合为 4.92 厘米。这里比较同一张图的重复性，不能代替真机移动拍摄。

### v1.0.1 表面和重复观测回归

- SurfaceTest 构造 2.8 米远的垂直背景，向深度预测注入起伏。3,390 个背景点的平均绝对误差由 v1.0.0 的 9.4 厘米降至 4.9 厘米。前景板和小物体仍应分别位于约 1.35 米和 1.1 米。
- 在中间插入九个方向的图像，回到原视角时给地标距离乘以 0.79。目标宽度的变化由 21% 降至 2.1%。另检查偏转 0.09 弧度、真实前移、重复观测、新原点和场景切换。合成输入只检验特定扰动下的行为。
- RgbdTest 还会固定 Redwood 第一张图像与深度预测，分别换用六组稀疏地标。独立拟合和启用历史融合时，相对首次观测的平均深度变化分别为 4.92 和 0.39 厘米。这里测量重复性，首次观测本身可能有偏差。该检查与上表的单帧绝对误差分开统计。
