# WorldSR 0.5.2

面向 Android 手机的第三人称场景感知实验。Apache-2.0 开源。灰白网格上的蓝色箭头代表持机者，前方显示后摄当前视野中的物体。仅申请相机权限，不保存或上传画面。

**[下载 WorldSR-v0.5.2.apk](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.5.2.apk)** · [SHA-256](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.5.2.apk.sha256)

与 v0.5.1 同签名，支持覆盖安装。单摄 SR 与识别框默认优先超广角，双摄实验保持原有镜头组合和低延迟模式。

- X100 优先请求逻辑后摄 0 下的物理 ID 4（2.32 mm），仅配置一路图像输出。其他设备按相对传感器尺寸估计视野。没有可用超广角或单路请求失败时尝试默认后摄。
- 顶部显示镜头配置。点「识别框」检查实际取景范围。点「多摄」→「单摄用默认」切回系统默认镜头，选择「单摄用超广角」恢复。偏好保存在本机。自动回退后可点「重试」重新尝试。
- 根据相机焦距、传感器尺寸及输出裁切调整估距，拓宽超广角下的三维投影视野。边缘畸变仍可能影响估距，远处小物体可能更难识别。

已完成镜头选择、投影和原有算法的模拟回归测试。单独使用 ID 4 的兼容性和视野须由真机确认。

### 双摄采集策略

- 默认「低延迟」最多同时提交两条未完成的双摄请求。收到完整结果后补发，可能牺牲帧率。配置完成后若请求失败或断流，尝试自动回到连续采集。
- 两路采集与预览转换分线程运行，每路只保留最新待处理帧。复制像素后立即归还图像缓冲区，界面刷新时也只取最新画面。
- 「取帧前」从主摄图像时间戳算到应用拿到图像，包含相机处理、排队和回调调度。「应用」从拿到图像算到开始绘制。两者都不包含屏幕刷新。时钟不可比时取帧前显示 —。数字针对上方主摄预览，不能代表下方异步深度结果的延迟。

### X100 复测

点击「多摄」→「试双摄 2 + 4」，保持默认流畅分辨率。先在「双路」停留 10 秒，挥手观察跟随性并截图。点右下角「切连续」，等待相机重启，重复一次。看顶部当前模式、总时间、取帧前、应用和帧率。切换会回到双路页。两种模式都保留深度和点云入口。

### 测试双摄

1. 点「多摄」→「试双摄 2 + 4」。默认流畅档优先 640×480，「切高清」优先 1280×720。以底部显示的实际共同输出尺寸为准。高清失败尝试流畅档，再失败则尝试恢复单摄。
2. 在相同光线下分别观察 10 秒。ID 2、4 是应用接收帧率，主画面 FPS 是绘制的新主摄帧数。若系统时钟可比，右上角 ms 表示主摄时间戳到应用绘制的间隔，未计入屏幕刷新。底部帧差为近邻帧时间戳差，0 ms 无法证明曝光同步。
3. 点「深度」，让平整、有纹理的纸盒或书封面覆盖白框，保持静止。暖色近、冷色远，深色背景是无有效匹配。底部显示中心区域估计距离、通过筛选的匹配点数和系统标定基线。点「点云」查看当前帧的斜俯视投影。
4. 标定缺失、基线不可用、纹理不足或匹配不稳定时可能没有读数。双摄实验暂停识别，点「退出双摄」恢复单摄 SR。实验深度尚未用于主画面，请勿用于测量或避障。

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
2. 打开 WorldSR-v0.5.2.apk，按系统提示安装。仅对可信的安装来源授权。测试包使用临时签名，后续如签名变化需卸载旧版后安装。
3. 竖持手机并允许相机权限。对准光线充足的椅子或站立的人，尽量让目标完整入镜。画面底部的 ms 包括图像转换、推理和目标平滑。
4. 点击「识别框」核对后摄方向、类别、置信度。点击「三维视图」查看对应位置。目标从画面左侧移动到右侧时，图标也应向右移动。靠近目标时估算距离通常减小。
5. 点击「演示」会关闭后摄并显示固定示例。点击「返回实拍」恢复相机。若权限被永久拒绝，在系统应用设置中允许相机，再点击「重试」。
6. 切到后台后返回，检查后摄能否恢复。连续使用约 3 分钟，记录 Android 版本、首帧等待时间、底部耗时范围、发热与异常提示。反馈时请遮挡人脸和私人信息。

## 技术取舍

- Java + Camera2，单摄优先超广角，输出接近 640×480 的 YUV 画面。按传感器朝向旋转，等比填充到 320×320。单线程调度，最多约 12.5 次检测/秒，取最新帧。
- TensorFlow Lite 2.14.0 CPU，EfficientDet Lite0 量化模型，COCO 80 个有效类别。原始识别框阈值 0.42。模型有 90 个类别槽位，跳过空标签。
- Tracker 按同类目标的方向、俯仰修正后的垂直角和框高配对。新目标置信度至少 42%，低于 72% 需再匹配一次，已有目标可用 30% 以上的检测续跟。按时间平滑方向与深度，普通漏检淡出最多 650 ms。家具等静态候选匹配至少三帧，且手机明显转开时，最长保留 6 秒。编号只在当前相机会话内有效。快速转向或同类目标交叉时仍可能串号或残影。
- Target 用重力传感器（缺失时用加速度计）修正竖屏后摄俯仰角。对人、椅子等常见落地目标，融合假定物高与平地交点估距。显示的是相对镜头的前向水平距离，范围 0.35–9 米。坡面、急动、裁切、镜头高度不准或物体未落地都会影响结果。
- SpaceView 使用 OpenGL ES 2.0 绘制三维几何，Scene 绘制标签和雷达。布局使用单目估距，模型尺寸固定，所有物体均放在地面。没有真实网格重建、平移定位或持久地图。禁止用于避障、驾驶或精确测量。
- 优先读取游戏旋转矢量，缺失时使用旋转矢量。将后摄光轴投影到水平面，按航向变化更新目标方位。视角接近垂直或传感器失效时退回短时跟踪。关闭相机后清空记忆。
- 多摄路线建议先验证指定物理镜头组合能否同步获取两路 YUV，再评估时间差、标定、重叠视野、帧率与温升。在已知距离下对比单目和双目误差后再决定是否启用融合。参考 [Android Camera2 多摄指南](https://developer.android.com/media/camera/camera2/multi-camera)。
- 目前优先验证普通相机链路。后续可对支持的设备接入 ARCore Depth 和位姿，并将 Scene 替换为 Filament。当前推理库按 4 KB 内存页构建，16 KB 页设备兼容性待验证。

## 开发

Android Studio 打开根目录，安装 JDK 17、Android SDK 35 和 Build Tools 35。配置 ANDROID_HOME 或 local.properties。首次同步需要访问 Gradle、Google Maven 和 Maven Central。模型已随源码提供。

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
javac -encoding UTF-8 -d build/check app/src/main/java/org/worldsr/Target.java app/src/main/java/org/worldsr/Tracker.java app/src/main/java/org/worldsr/FrameStats.java app/src/main/java/org/worldsr/Latest.java app/src/main/java/org/worldsr/LensChoice.java tests/LensChoiceTest.java tests/ProjectionTest.java tests/LatestTest.java
java -ea -cp build/check org.worldsr.ProjectionTest
java -ea -cp build/check org.worldsr.LatestTest
java -ea -cp build/check org.worldsr.LensChoiceTest
```

Windows 使用 gradlew.bat。调试签名与随附 APK 不同。此处交付的 APK 使用 ECJ 3.38、Android SDK 35 的 aapt2、D8、zipalign 和 apksigner 从相同源码直接构建。Gradle 工程未端到端构建验证。

## 第三方来源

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
