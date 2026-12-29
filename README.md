# WorldSR 0.8.0

面向 Android 手机的第三人称场景感知实验。Apache-2.0 开源。蓝色人物代表持机者，网格上显示物体与行走轨迹。仅申请相机权限，不保存或上传画面。

**[下载 WorldSR-v0.8.0.apk](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.8.0.apk)** · [SHA-256](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.8.0.apk.sha256)

与 v0.7.0 同测试签名，可覆盖安装。Android 10 以上 ARM64。无需 ARCore，仅申请相机权限。

### 单摄视觉惯性定位（实验）

- 已移除计步位移和步长设置。单摄使用 XRSLAM 结合灰度图像、加速度计与陀螺仪估计连续位姿。人物跟随手机在水平面的运动，伸手、收手也可能改变位置。
- 左上角显示跟踪状态、定位更新频率、有效特征数、X 和 Z 坐标、高差、离起点的直线距离和朝向。点卡片可查看和复制诊断快照。初始化成功处为局部原点。小雷达保持初始朝向朝上。
- 从多帧三角测量得到的稀疏点尝试拟合竖直平面。青色矮边代表重复观测到的候选立面。显示高度仅用于示意，柜面等也可能入选。白墙或被遮挡的区域可能没有边界，尚不能自动生成完整户型或识别门窗。
- 观测不足会暂停位移。跟踪丢失后位置冻结，请点「重置」重新建图。切换镜头、进入演示、切到后台也会重置地图。保留双目测距和双摄实验，双目模式暂时只跟随转向。

### X100 验证方法

1. 保持单摄，点「高度」设置镜头离地高度。对准光线充足、有纹理且远近层次明显的静态场景，缓慢左右平移约 30–50 cm，略微改变方向与速度，等到显示绿色「跟踪」。原地转动可能无法初始化。
2. 记下起始读数。静止 10 秒，轻晃再回到同一位置。再横移约 1 米并返回，检查 X、Z 和返回误差。原地转身和俯仰时观察家具是否滑动。找有纹理的墙角，换几个位置观察青色边界。
3. 如果长时间无法初始化或频繁冻结，点左上卡片截取诊断数据，再从「多摄 → 单摄用默认」试一次主摄。请留意真实环境，勿用于导航或避障。

### 已完成的验证

Linux 桌面端以 EuRoC V1_01_easy 的相机和 IMU 标定回放 2,912 帧。5.3 秒后首次输出有效位姿，累计 2,806 帧有效，2,786 帧有对应真值。约 58.5 米真值轨迹上仅做刚体对齐，位置 RMSE 约 5.5 cm。额外的 Java/JNI 回放验证了图像行填充、连续黑帧以及静止图像下的加速度扰动。

以上数据不能代表 X100 实测。手机端使用系统内参或估算焦距，相机和 IMU 的相对旋转按安装方向近似，平移外参暂按零处理。未做该机专属的时空标定、闭环或跨会话重定位。

### 双目融合 SR（实验）

- 点「多摄」→「双目融合 SR」。用物理镜头 ID 4 识别，用 ID 2 辅助估距。沿用低延迟采集，优先 640×480。点「退出融合」恢复单摄。
- 三维视图中，绿色「双」标签表示该目标本帧有双目数据参与距离修正。淡色目标是历史位置。「识别框」中，绿色框的两个数字表示同一帧的单目估距 → 融合估距，单位为米，尚未经过跟踪平滑。
- 帧没有配对、深度过期、标定不可用、点太少或深度分散时保留单目估距。双摄启动失败或持续断流时尝试退回单摄。原有预览、深度和点云页移到「多摄」→「双摄实验」。
- 建议先设置镜头高度，将有纹理的椅子置于画面中央，在约 1 米、2 米处对照距离，再缓慢转到视野边缘。重叠视野外没有双目修正是正常现象。

双目结果来自可见表面的匹配，受曝光、裁切、遮挡和短基线影响。合成测试通过，X100 真机误差和延迟仍待验证。请勿用于避障或精确测量。


### 融合规则

为保持超广角取景，融合模式将 ID 4 作为校正参考，同时交换标定和图像顺序。把通过左右一致性及纹理检查的深度点投回识别用的 320×320 等比填充坐标。每个位置只算一个样本，不读取彩色热图。主摄帧迟到时最多额外等待配对约 25 ms，帧时间戳差须 ≤ 8 ms。识别与匹配并行，推理结束后最多再等 45 ms，超时结果不会复用于下一帧。底部 ms 为超广角取帧后到界面更新的耗时，不含相机取帧前等待。

在框内中央 60% 宽高区域采样，要求中心及至少三个象限有支持，至少 28 个有效样本，四分位距不超过中位数的 20%。按俯仰角折算前向水平距离，再与单目结果交叉检查。限制单帧相对修正幅度为 24%。主视图仍使用跟踪平滑。双目辅助只调整位置，不推断真实朝向或重建完整物体。

### 单摄设置

- X100 优先请求逻辑后摄 0 下的物理 ID 4（2.32 mm），仅配置一路图像输出。其他设备按相对传感器尺寸估计视野。没有可用超广角或单路请求失败时尝试默认后摄。
- 顶部显示镜头配置。点「识别框」检查实际取景范围。点「多摄」→「单摄用默认」切回系统默认镜头，选择「单摄用超广角」恢复。偏好保存在本机。自动回退后可点「重置」重新尝试。
- 根据相机焦距、传感器尺寸及输出裁切调整估距，拓宽超广角下的三维投影视野。边缘畸变仍可能影响估距，远处小物体可能更难识别。

已完成镜头选择、投影和原有算法的模拟回归测试。单独使用 ID 4 的兼容性和视野须由真机确认。

### 双摄采集策略

- 默认「低延迟」最多同时提交两条未完成的双摄请求。收到完整结果后补发，可能牺牲帧率。配置完成后若请求失败或断流，尝试自动回到连续采集。
- 两路采集与预览转换分线程运行，每路只保留最新待处理帧。复制像素后立即归还图像缓冲区，界面刷新时也只取最新画面。
- 「取帧前」从主摄图像时间戳算到应用拿到图像，包含相机处理、排队和回调调度。「应用」从拿到图像算到开始绘制。两者都不包含屏幕刷新。时钟不可比时取帧前显示 —。数字针对上方主摄预览，不能代表下方异步深度结果的延迟。

### X100 复测

点击「多摄」→「双摄实验」，保持默认流畅分辨率。先在「双路」停留 10 秒，挥手观察跟随性并截图。点右下角「切连续」，等待相机重启，重复一次。看顶部当前模式、总时间、取帧前、应用和帧率。切换会回到双路页。两种模式都保留深度和点云入口。

### 测试双摄

1. 点「多摄」→「双摄实验」。默认流畅档优先 640×480，「切高清」优先 1280×720。以底部显示的实际共同输出尺寸为准。高清失败尝试流畅档，再失败则尝试恢复单摄。
2. 在相同光线下分别观察 10 秒。ID 2、4 是应用接收帧率，主画面 FPS 是绘制的新主摄帧数。若系统时钟可比，右上角 ms 表示主摄时间戳到应用绘制的间隔，未计入屏幕刷新。底部帧差为近邻帧时间戳差，0 ms 无法证明曝光同步。
3. 点「深度」，让平整、有纹理的纸盒或书封面覆盖白框，保持静止。暖色近、冷色远，深色背景是无有效匹配。底部显示中心区域估计距离、通过筛选的匹配点数和系统标定基线。点「点云」查看当前帧的斜俯视投影。
4. 标定缺失、基线不可用、纹理不足或匹配不稳定时可能没有读数。双摄实验暂停识别，点「退出双摄」恢复单摄 SR。诊断页展示独立的主摄深度结果，请勿用于测量或避障。

合成图像与 YUV 数据布局测试已通过。X100 上的实际帧率、延迟、标定和距离误差仍待验证。

### 朝向与三维显示

- 先点「演示」和「方向」，点物体标签，每次顺时针旋转 45°。实拍时每个跟踪编号独立记录朝向，转动手机时根据传感器补偿。重新识别为新编号后会重置。
- 灰箭头表示参考方向。静止家具初次出现时默认面向观察者，实际正面需手动校正。人和车辆等持续移动时按轨迹平滑转向，蓝箭头代表有连续运动证据。运动方向可能与真实正面不同，持机行走也会造成误判。
- 增加人物面部与背包、椅背支架与坐垫、车灯和格栅，调整光影与标签避让。

### 深度算法与限制

v0.4.0 在 X100 上两路视野不同、接收约 8–9 FPS，帧差显示 0。v0.5.0 取消旧版每路约 10 FPS 的预览上限及 320×320 预览缩放。预览使用 OpenCV 进行色彩转换和旋转，向支持的设备请求上限 30 FPS 的曝光范围。实际帧率受厂商双路限制和光线影响。

仅使用时间戳差 ≤ 8 ms 的图像对。独立线程一次只处理一对，按相机姿态和基线构造虚拟水平双目，用标定内参和可用畸变系数映射到 320×320 校正平面。双向 SGBM 匹配经过纹理、左右一致性和范围过滤，再反投影到主摄坐标。中心区域至少 35 个样本且四分位距小于中位数的 35% 才给出距离。点云是单帧 XYZ 投影，没有地图拼接。

假定两路使用居中裁切。厂商数字变焦、畸变处理、时间同步误差、短基线和小视差均可能造成系统偏差。云端 Linux 使用 OpenCV 4.9 原生库配合 4.10 Java 接口运行 tests/StereoTest.java，覆盖不同基线方向、不同焦距和纯色拒测。Android 包内使用 OpenCV 4.10。测试传入桌面 JNI 库的绝对路径，并用 -ea 打开断言。

## 在 vivo X100 上试用

v0.1.0 首轮真机反馈显示，安装和启动正常，画面方向正确，识别准确度可接受，使用时没有明显卡顿。渲染造型较粗糙，留待后续优化。这是单台设备的体验反馈，尚无帧率、识别准确率或持续运行温度的测量数据。

v0.2.0 针对首版的抖动、漏检闪烁、俯仰不自然和估距偏差进行调整。沿用首版测试签名，可直接覆盖安装。

**先点「高度」设置后置镜头到地面的实际高度**，默认 130 cm，支持 60–220 cm，保存在本机。竖持时向下俯拍，底部俯角应增大。没有有效传感器读数时，仅按物体大小估距。

建议在平地上距椅子约 2.5 米处保持镜头高度不变，先静止，再慢慢俯拍并回正。让椅脚完整入镜，观察编号、图标和前向距离。短暂遮挡时图标应变淡，较长遮挡后移除。「识别框」保留原始检测结果，便于和三维视图对照。

1. 在系统的「关于手机」中查看 Android 版本。安装条件是 Android 10（API 29）及以上、ARM64 和后摄。系统品牌版本号与 Android API 级别不同。无需 Google Play 服务或 ARCore。
2. 打开 WorldSR-v0.8.0.apk，按系统提示安装。仅对可信的安装来源授权。测试包使用临时签名，后续如签名变化需卸载旧版后安装。
3. 竖持手机并允许相机权限。对准光线充足的椅子或站立的人，尽量让目标完整入镜。画面底部的 ms 包括图像转换、推理和目标平滑。
4. 点击「识别框」核对后摄方向、类别、置信度。点击「三维视图」查看对应位置。目标从画面左侧移动到右侧时，图标也应向右移动。靠近目标时估算距离通常减小。
5. 点击「演示」会关闭后摄并显示固定示例。点击「返回实拍」恢复相机。若权限被永久拒绝，在系统应用设置中允许相机，再点击「重置」。
6. 切到后台后返回，检查后摄能否恢复。连续使用约 3 分钟，记录 Android 版本、首帧等待时间、底部耗时范围、发热与异常提示。反馈时请遮挡人脸和私人信息。

## 技术取舍

- Java + Camera2，单摄优先超广角，输出接近 640×480 的 YUV 画面。按传感器朝向旋转，等比填充到 320×320。单摄定位和识别分线程运行，定位处理原始 Y 平面，识别取最新可用帧。
- TensorFlow Lite 2.14.0 CPU，EfficientDet Lite0 量化模型，COCO 80 个有效类别。原始识别框阈值 0.42。模型有 90 个类别槽位，跳过空标签。
- Motion 在旋转矢量历史中插值，跟随手机的实时转向和俯仰。Vio 通过 JNI 调用 XRSLAM 优化后的滑动窗口。ImuBuffer 在陀螺仪时刻插值原始加速度，要求时间覆盖本帧曝光时刻。相机必须声明 REALTIME，能拿到曝光与滚动快门元数据时使用中间行曝光中点，其他帧使用图像时间戳。只有时钟可比才启用位移。
- Navigation 将三维位姿变换到本次会话的地面坐标，拒绝异常跳变。手机估计高差参与落地物体的距离修正。初始镜头高度由用户设定。Boundaries 在有足够横向和高度跨度的静态点中拟合竖直平面，至少三次匹配且观察位置有变化后才显示。该模块未做语义分类，候选立面离开视野后最多保留约 20 秒。
- Tracker 在局部地面坐标中按类别、方位、距离、垂直角与框高匹配。首次置信度至少 42%，低于 72% 需再匹配一次，已有目标可用 30% 的检测续跟。普通漏检淡出最多 650 ms。静态家具设位置死区并限制修正速度，通常在视野内漏检约 2 秒淡出，视野外最多保留 30 秒。最多保留 80 个轨迹，编号仅在当前相机会话中有效。
- Target 结合俯仰角、假定物高与平地交点估算前向距离（0.35–9 米）。三维标签使用跟踪后的平面直线距离。「识别框」保留原始框与双目前向距离对比。模型尺寸固定，默认放在地面上。桌上的物品可能被错误放置。
- SpaceView 使用 OpenGL ES 2.0 绘制世界网格、起点、最多 140 个轨迹点和模型。Scene 与 GL 共用 Viewpoint 投影。渲染通过屏幕刷新回调更新，独立于检测帧率。抬头与低头有上下限，保持人物可见。
- X100 实测可同时获取物理 ID 2 和 4 的 YUV。两路时间戳相同也不能保证曝光同步。参考 [Android Camera2 多摄指南](https://developer.android.com/media/camera/camera2/multi-camera)。
- 当前推理库按 4 KB 内存页构建，16 KB 页设备兼容性待验证。

## 开发

Android Studio 打开根目录，安装 JDK 17、Android SDK 35 和 Build Tools 35。配置 ANDROID_HOME 或 local.properties。首次同步需要访问 Gradle、Google Maven 和 Maven Central。模型已随源码提供。

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
javac -encoding UTF-8 -d build/check app/src/main/java/org/worldsr/Target.java app/src/main/java/org/worldsr/Tracker.java app/src/main/java/org/worldsr/Pose.java app/src/main/java/org/worldsr/Motion.java app/src/main/java/org/worldsr/Viewpoint.java app/src/main/java/org/worldsr/ImuBuffer.java app/src/main/java/org/worldsr/Navigation.java app/src/main/java/org/worldsr/Boundaries.java tests/WalkingTest.java app/src/main/java/org/worldsr/FrameStats.java app/src/main/java/org/worldsr/Latest.java app/src/main/java/org/worldsr/LensChoice.java app/src/main/java/org/worldsr/RangeFusion.java tests/FusionTest.java tests/LensChoiceTest.java tests/ProjectionTest.java tests/LatestTest.java
java -ea -cp build/check org.worldsr.ProjectionTest
java -ea -cp build/check org.worldsr.WalkingTest
java -ea -cp build/check org.worldsr.LatestTest
java -ea -cp build/check org.worldsr.LensChoiceTest
java -ea -cp build/check org.worldsr.FusionTest
```

仓库随附 arm64-v8a 的 libworldvio.so。原生引擎的依赖版本、重建方式和回放验证见 [tools/README.md](tools/README.md)。

Windows 使用 gradlew.bat。调试签名与随附 APK 不同。此处交付的 APK 使用 ECJ 3.38、Android SDK 35 的 aapt2、D8、zipalign 和 apksigner 从相同源码直接构建。Gradle 工程未端到端构建验证。

## 第三方来源

- [OpenXRLab XRSLAM](https://github.com/openxrlab/xrslam/tree/4beb1a942f33da9afbfae2d70e2c641cfc2bb675)，Apache-2.0。只编译本地跟踪核心和 OpenCV 输入适配，未链接在线定位客户端。依赖 Ceres、Eigen、spdlog 与 fmt 的许可及源码信息见 [VIO_NOTICES.txt](app/src/main/assets/VIO_NOTICES.txt)。

- [OpenCV Android 4.10.0](https://github.com/opencv/opencv/tree/4.10.0)，Apache-2.0。

- [EfficientDet Lite0 检测模型](https://storage.googleapis.com/download.tensorflow.org/models/tflite/task_library/object_detection/android/lite-model_efficientdet_lite0_detection_metadata_1.tflite) 来自 TensorFlow Lite Task Library 示例。文件 SHA-256 为 2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b。替换时需保持 uint8 输入及 boxes、classes、scores、count 输出顺序。
- [TensorFlow Lite](https://github.com/tensorflow/tensorflow) 及其依赖声明见 app/src/main/assets/THIRD_PARTY.txt。
- [Gradle Wrapper 8.9](https://github.com/gradle/gradle/tree/v8.9.0) 使用 Apache-2.0 许可。

欢迎通过 issue 提交设备兼容性记录。提交代码时请说明测试设备、复现步骤和验证结果，不要提交签名密钥或私人照片。

## GitHub Releases

首版手动发布。自动发布模板位于 `.github/release.yml.example`。配置签名后，将模板移动到 `.github/workflows/release.yml` 以启用后续版本的自动发布。

发布者首次配置时，在安全的本地目录用 keytool 创建专用签名文件并离线备份，别提交到仓库。将 PKCS12 文件的 Base64 与密码分别存入 GitHub Actions 的仓库 Secrets，名称为 WORLDSR_KEYSTORE_BASE64 和 WORLDSR_SIGN_PASSWORD。密钥别名为 worldsr，密钥密码和容器密码相同。

```sh
keytool -genkeypair -storetype PKCS12 -keystore worldsr.p12 -alias worldsr -keyalg RSA -keysize 3072 -validity 10950 -dname CN=WorldSR
```

限制发布标签的创建权限，只有审查过的提交才能发布。更新 app/build.gradle 的 versionName 并递增 versionCode 后，推送对应的版本标签（例如 v0.2.0）。GitHub Actions 将运行投影测试，构建 APK，核对版本，签名并验证，最后创建带自动更新说明、APK 和 SHA-256 的 Release。GitHub 提供该标签对应的源码归档。普通提交不会触发发布。

首次由临时测试签名换到正式签名，需要先卸载临时版。后续请始终保留同一签名密钥。
