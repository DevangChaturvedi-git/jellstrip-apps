#!/bin/sh
# builds the shell-user helpers (clipboard watcher, hotspot switch) into dex files inside the Android build image
cd "$(dirname "$0")"
docker run --rm -v "$PWD":/w -w /w cleanyourtv-android-build sh -c '
  SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}; [ -d "$SDK" ] || SDK=$(dirname $(dirname $(find / -name android.jar -path "*platforms*" 2>/dev/null | head -1)))
  JAR=$(ls -d $SDK/platforms/android-*/android.jar | sort -V | tail -1); D8=$(ls $SDK/build-tools/*/d8 | sort -V | tail -1)
  rm -rf out && mkdir -p out/stub out/t && javac -nowarn --release 8 -cp $JAR -d out/stub stub/android/net/IIntResultListener.java &&
  javac -nowarn --release 8 -cp $JAR:out/stub -d out/t Tether.java && $D8 --min-api 29 --output out out/t/*.class && mv out/classes.dex jt-tether.dex && echo TETHER-DEX-OK &&
  mkdir -p out/c && javac -nowarn --release 8 -cp $JAR -d out/c ClipWatch.java && $D8 --min-api 29 --output out out/c/*.class && mv out/classes.dex jt-clip.dex && rm -rf out && echo CLIP-DEX-OK'
