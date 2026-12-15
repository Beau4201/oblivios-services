#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
# Build environment of exitd for x86_64-linux-android (the emulator image), SOURCED on the workstation. It mirrors env.sh
# (aarch64, build server) and changes nothing in the AOSP tree: the C code of the Rust dependencies is compiled with the AOSP
# clang against a sysroot of symlinks to the artefacts of a finished emulator build (out-emulator), host build scripts link
# against the AOSP glibc 2.17 sysroot. env.sh itself is untouched, so the arm64 binary of the phones stays reproducible.
#   AOSP_TREE  required      AOSP_OUT  default out-emulator (must hold a finished build)
#   EXIT_WORK  required      EXIT_CARGO_HOME  default $EXIT_WORK/cargo-home (needs the crates of Cargo.lock, offline)
T="${AOSP_TREE:?set AOSP_TREE}"
OUTD="$T/${AOSP_OUT:-out-emulator}"
WORK="${EXIT_WORK:?set EXIT_WORK}"
I="$OUTD/soong/.intermediates"
V=android_x86_64_shared
C=android_x86_64
CL="$T/prebuilts/clang/host/linux-x86/clang-r596125"
G="$T/prebuilts/gcc/linux-x86/host/x86_64-linux-glibc2.17-4.8"
API=35
SYS="$WORK/toolchain/sysroot-x86_64"
L="$SYS/usr/lib/x86_64-linux-android/$API"

mkdir -p "$L" "$WORK/toolchain"
ln -sfn "$T/bionic/libc/include" "$SYS/usr/include"
for f in "$I/bionic/libc/libc/$V/libc.so" "$I/bionic/libm/libm/$V/libm.so" \
         "$I/bionic/libdl/libdl/$V/libdl.so" "$I/system/logging/liblog/liblog/$V/liblog.so" \
         "$I/bionic/libc/crtbegin_dynamic/$C/crtbegin_dynamic.o" "$I/bionic/libc/crtend_android/$C/crtend_android.o" \
         "$I/bionic/libc/crtbegin_so/$C/crtbegin_so.o" "$I/bionic/libc/crtend_so/$C/crtend_so.o"; do
  [ -e "$f" ] || { echo "env-x86_64.sh: missing $f (is $OUTD a finished build?)" >&2; return 1 2>/dev/null || exit 1; }
  ln -sfn "$f" "$L/$(basename "$f")"
done

cat > "$WORK/toolchain/android-clang-x86_64" <<EOT
#!/bin/sh
exec $CL/bin/clang --target=x86_64-linux-android$API --sysroot=$SYS -fuse-ld=lld -Qunused-arguments \\
  -isystem $T/bionic/libc/kernel/uapi -isystem $T/bionic/libc/kernel/uapi/asm-x86 \\
  -isystem $T/bionic/libc/kernel/android/uapi -L$CL/lib/clang/22/lib/linux/x86_64 "\$@"
EOT
cat > "$WORK/toolchain/host-clang" <<EOT
#!/bin/sh
exec $CL/bin/clang --target=x86_64-linux-gnu --sysroot=$G/sysroot --gcc-toolchain=$G -fuse-ld=lld -Qunused-arguments \\
  -B$G/lib/gcc/x86_64-linux/4.8.3 -L$G/lib/gcc/x86_64-linux/4.8.3 -L$G/x86_64-linux/lib64 "\$@"
EOT
chmod +x "$WORK/toolchain/android-clang-x86_64" "$WORK/toolchain/host-clang"

export PATH="$T/prebuilts/rust-toolchain/linux-x86/1.93.1/bin:$PATH"
export CARGO_HOME="${EXIT_CARGO_HOME:-$WORK/cargo-home}" CARGO_INCREMENTAL=0
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$WORK/toolchain/android-clang-x86_64"
# rustc links with -nodefaultlibs: the compiler runtime must be named (outline atomics and the like).
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=$CL/lib/clang/22/lib/linux/libclang_rt.builtins-x86_64-android.a"
# Reproducible output: no build-machine path may end up in the binary.
REMAP="$WORK/src=exit-daemon $CARGO_HOME=cargo-home $T=aosp"
for pair in $REMAP; do
  CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="$CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS --remap-path-prefix=$pair"
  CFLAGS_x86_64_linux_android="${CFLAGS_x86_64_linux_android:-} -ffile-prefix-map=$pair"
done
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS CFLAGS_x86_64_linux_android
export CC_x86_64_linux_android="$WORK/toolchain/android-clang-x86_64" AR_x86_64_linux_android="$CL/bin/llvm-ar"
export CARGO_TARGET_X86_64_UNKNOWN_LINUX_GNU_LINKER="$WORK/toolchain/host-clang"
export CC_x86_64_unknown_linux_gnu="$WORK/toolchain/host-clang" AR_x86_64_unknown_linux_gnu="$CL/bin/llvm-ar"
export EXIT_LLVM_BIN="$CL/bin"
