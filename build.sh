#!/usr/bin/env bash
# Builds the APK. Needs JDK 17, Android SDK, git, curl, dpkg-deb, internet.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
W=$(mktemp -d)
ASSETS=app/src/main/assets/alpine
mkdir -p $ASSETS app/libs

# 1) proot + libtalloc (Termux packages, aarch64)
REPO=https://packages.termux.dev/apt/termux-main
curl -fsSL $REPO/dists/stable/main/binary-aarch64/Packages -o $W/Packages
for p in proot libtalloc; do
  f=$(awk -v p=$p '$1=="Package:"{ok=($2==p)} ok && $1=="Filename:"{print $2}' $W/Packages)
  curl -fsSL "$REPO/$f" -o $W/$p.deb
  dpkg-deb -x $W/$p.deb $W/x
done
U=$W/x/data/data/com.termux/files/usr
cp $U/bin/proot $ASSETS/proot
cp $U/libexec/proot/loader $ASSETS/loader
cp -L $U/lib/libtalloc.so.2 $ASSETS/libtalloc.so.2

# 2) X11 library (with submodules)
git clone --depth 1 --recurse-submodules --shallow-submodules https://github.com/termux/termux-x11 $W/x11
sed -i 's/applicationId "com.termux.x11"/applicationId "com.termux"/' $W/x11/lorie-app/build.gradle
(cd $W/x11 && bash ./gradlew :lorie:assembleDebug)
cp $W/x11/lorie/build/outputs/aar/*debug*.aar app/libs/lorie.aar

# 3) app
TERMUX_SPLIT_APKS_FOR_DEBUG_BUILDS=0 bash ./gradlew assembleDebug
