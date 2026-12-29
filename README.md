# WorldSR 0.3.0

面向 Android 手机的第三人称场景感知实验。Apache-2.0 开源。灰白网格上的蓝色箭头代表持机者，前方显示后摄当前视野中的物体。仅申请相机权限，不保存或上传画面。

**[下载 WorldSR-v0.3.0.apk](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.3.0.apk)** · [SHA-256](https://raw.githubusercontent.com/Lin873/WorldSR/downloads/WorldSR-v0.3.0.apk.sha256)

沿用 v0.2.0 测试签名，支持覆盖安装。Android 10+、ARM64、OpenGL ES 2.0。

- 三维视图加入透视相机、深度遮挡和简化立体模型。先点「演示」检查显示。
- 右上角雷达用蓝点标记当前观测、灰点标记历史方向。原地对准椅子约 1 秒，转开 90° 再于 6 秒内转回，观察是否恢复同一编号。历史位置基于转向估算，走动会产生误差。若无有效方向传感器，自动退回短时跟踪。
- 「多摄」仅读取 Camera2 元数据。当前继续单路采集。请关注物理 ID、同步类型、内外参和 YUV 支持情况。

已完成方向与跟踪模拟测试、云端 OpenGL ES 着色器编译和签名验证。X100 真机效果待复测。估距仅供参考。

## 在 vivo X100 上试用

v0.1.0 首轮真机反馈显示，安装和启动正常，画面方向正确，识别准确度可接受，使用时没有明显卡顿。渲染造型较粗糙，留待后续优化。这是单台设备的体验反馈，尚无帧率、识别准确率或持续运行温度的测量数据。

v0.2.0 针对首版的抖动、漏检闪烁、俯仰不自然和估距偏差进行调整。沿用首版测试签名，可直接覆盖安装。新版本尚待真机复测。

**先点「高度」设置后置镜头到地面的实际高度**，默认 130 cm，支持 60–220 cm，保存在本机。竖持时向下俯拍，底部俯角应增大。没有有效传感器读数时，仅按物体大小估距。

建议在平地上距椅子约 2.5 米处保持镜头高度不变，先静止，再慢慢俯拍并回正。让椅脚完整入镜，观察编号、图标和前向距离。短暂遮挡时图标应变淡，较长遮挡后移除。「识别框」保留原始检测结果，便于和三维视图对照。

1. 在系统的「关于手机」中查看 Android 版本。安装条件是 Android 10（API 29）及以上、ARM64 和后摄。系统品牌版本号与 Android API 级别不同。无需 Google Play 服务或 ARCore。
2. 打开 WorldSR-v0.3.0.apk，按系统提示安装。仅对可信的安装来源授权。测试包使用临时签名，后续如签名变化需卸载旧版后安装。
3. 竖持手机并允许相机权限。对准光线充足的椅子或站立的人，尽量让目标完整入镜。画面底部的 ms 包括图像转换、推理和目标平滑。
4. 点击「识别框」核对后摄方向、类别、置信度。点击「三维视图」查看对应位置。目标从画面左侧移动到右侧时，图标也应向右移动。靠近目标时估算距离通常减小。
5. 点击「演示」会关闭后摄并显示固定示例。点击「返回实拍」恢复相机。若权限被永久拒绝，在系统应用设置中允许相机，再点击「重试」。
6. 切到后台后返回，检查后摄能否恢复。连续使用约 3 分钟，记录 Android 版本、首帧等待时间、底部耗时范围、发热与异常提示。反馈时请遮挡人脸和私人信息。

## 技术取舍

- Java + Camera2，后置首个可用相机输出接近 640×480 的 YUV 画面。按传感器朝向旋转，等比填充到 320×320。单线程调度，最多约 12.5 次检测/秒，取最新帧。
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
javac -encoding UTF-8 -d build/check app/src/main/java/org/worldsr/Target.java app/src/main/java/org/worldsr/Tracker.java tests/ProjectionTest.java
java -ea -cp build/check org.worldsr.ProjectionTest
```

Windows 使用 gradlew.bat。调试签名与随附 APK 不同。此处交付的 APK 使用 ECJ 3.38、Android SDK 35 的 aapt2、D8、zipalign 和 apksigner 从相同源码直接构建。Gradle 工程未端到端构建验证。

## 第三方来源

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
