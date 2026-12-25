#!/bin/bash
set -eu
cd "$(dirname "$0")"
B=$ANDROID_HOME/build-tools/35.0.0
J=$ANDROID_HOME/platforms/android-35/android.jar
export PATH="$JAVA_HOME/bin:$PATH"
D=$(mktemp -d)
mkdir "$D/classes"
rustc --test queue.rs -o "$D/test"
"$D/test"
L=$(rustc --print sysroot)/lib/rustlib/$(rustc -vV | sed -n 's/^host: //p')/bin/rust-lld
native(){
 mkdir -p "$D/lib/$2"
 rustc --target "$1" --crate-type lib --emit=obj -C panic=abort -O queue.rs -o "$D/q.o"
 "$L" -flavor gnu -shared --no-undefined -z max-page-size=16384 -soname libqueue.so "$D/q.o" -o "$D/lib/$2/libqueue.so"
}
native aarch64-linux-android arm64-v8a
native x86_64-linux-android x86_64
mkdir -p src/main/jniLibs; cp -R "$D/lib/"* src/main/jniLibs/
