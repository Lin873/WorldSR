#!/usr/bin/env bash
# Linux x86_64. NDK r26d, CMake 3.31, Ninja, curl, git, tar and unzip.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the NDK r26d directory}"
D="$PWD/build/vio"
mkdir -p "$D"
fetch(){
    local file="$D/$1"
    if [[ ! -f "$file" ]]; then
        curl --fail --location --retry 2 "$2" -o "$file.part"
        mv "$file.part" "$file"
    fi
    echo "$3  $file" | sha256sum -c -
}
rev=4beb1a942f33da9afbfae2d70e2c641cfc2bb675
if [[ ! -d "$D/xrs/.git" ]]; then
    git init "$D/xrs"
    git -C "$D/xrs" fetch --depth=1 https://github.com/openxrlab/xrslam.git "$rev"
    git -C "$D/xrs" checkout --detach FETCH_HEAD
fi
test "$(git -C "$D/xrs" rev-parse HEAD)" = "$rev"
fetch ceres.tar.gz https://codeload.github.com/ceres-solver/ceres-solver/tar.gz/e809cf0c2879f521078b4c9e6329390b42ecf722 79c1ab26766d53ae5a3fb16c8a42602386ca3ac10cc8d4398ff91458cc42fed0
fetch spdlog.tar.gz https://codeload.github.com/gabime/spdlog/tar.gz/v1.3.1 160845266e94db1d4922ef755637f6901266731c4cb3b30b45bf41efa0e6ab70
fetch eigen.tar.gz https://codeload.github.com/eigenteam/eigen-git-mirror/tar.gz/3.3.7 a8d87c8df67b0404e97bcef37faf3b140ba467bc060e2b883192165b319cea8d
fetch opencv.aar https://repo.maven.apache.org/maven2/org/opencv/opencv/4.10.0/opencv-4.10.0.aar eb2bdae229c761769d459bd42c991bdcecb4da04f7b54dcb2aa9e2cb1dc68ec0
for name in ceres spdlog eigen; do
    if [[ ! -e "$D/$name/CMakeLists.txt" ]]; then
        mkdir -p "$D/$name"
        tar -xzf "$D/$name.tar.gz" -C "$D/$name" --strip-components=1
    fi
done
unzip -qo "$D/opencv.aar" 'prefab/modules/opencv_java4/include/*' 'jni/arm64-v8a/libopencv_java4.so' -d "$D"
mkdir -p "$D/lib/arm64-v8a" app/src/main/jniLibs/arm64-v8a
cp "$D/jni/arm64-v8a/libopencv_java4.so" "$D/lib/arm64-v8a/"
cmake -GNinja -S app/src/main/cpp -B "$D/android" -DDEPS="$D" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release
cmake --build "$D/android" --target worldvio -j "${JOBS:-2}"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
    -o app/src/main/jniLibs/arm64-v8a/libworldvio.so "$D/android/libworldvio.so"
