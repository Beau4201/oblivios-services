#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
# Build environment of vault-core for x86_64-linux-android (the emulator image), SOURCED on the build server. The same
# idea as env.sh (which stays as it is: it builds the arm64 library whose hash is pinned) with one difference: no AOSP
# out directory holds an x86_64 build, so the link stubs and the bionic start files come from the checked-in runtime SDK
# prebuilts (prebuilts/runtime/mainline/runtime/sdk/android/x86_64/lib; the liblog stub from the VNDK prebuilts). Nothing here
# is deleted: links are replaced in place.
# shortcut: a copy of env.sh with the architecture changed, merge the two when a third architecture is needed.
#   AOSP_TREE  required      VAULT_WORK  required      (source copy, cargo home, target directories)
T="${AOSP_TREE:?set AOSP_TREE}"
WORK="${VAULT_WORK:?set VAULT_WORK}"
S="$T/prebuilts/runtime/mainline/runtime/sdk/android/x86_64/lib"
CL="$T/prebuilts/clang/host/linux-x86/clang-r596125"
G="$T/prebuilts/gcc/linux-x86/host/x86_64-linux-glibc2.17-4.8"
API=35
SYS="$WORK/toolchain/sysroot-x86_64"
L="$SYS/usr/lib/x86_64-linux-android/$API"

mkdir -p "$L" "$WORK/toolchain"
ln -sfn "$T/bionic/libc/include" "$SYS/usr/include"
for f in libc.so libm.so libdl.so crtbegin_dynamic.o crtend_android.o crtbegin_so.o crtend_so.o; do
  [ -e "$S/$f" ] || { echo "env-x86_64.sh: missing $S/$f" >&2; return 1 2>/dev/null || exit 1; }
  ln -sfn "$S/$f" "$L/$f"
done
# The standard library of the Android target links -llog, so a stub of it must exist at link time; the runtime SDK has none, the
# VNDK prebuilts hold an LLNDK stub of it. The core imports nothing from it, and --as-needed leaves it out of NEEDED.
LOGSTUB="$T/prebuilts/vndk/v34/x86_64/arch-x86_64/shared/llndk-stub/liblog.so"
[ -e "$LOGSTUB" ] || { echo "env-x86_64.sh: missing $LOGSTUB" >&2; return 1 2>/dev/null || exit 1; }
ln -sfn "$LOGSTUB" "$L/liblog.so"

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
export CARGO_HOME="$WORK/cargo-home" CARGO_INCREMENTAL=0
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$WORK/toolchain/android-clang-x86_64"
# rustc links with -nodefaultlibs, so the compiler runtime is named, as in env.sh.
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=$CL/lib/clang/22/lib/linux/libclang_rt.builtins-x86_64-android.a"
# Reproducible output: no build-machine path may end up in the binary (same three roots as env.sh).
REMAP="$WORK/src=vault-core $CARGO_HOME=cargo-home $T=aosp"
for pair in $REMAP; do
  CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="$CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS --remap-path-prefix=$pair"
  CFLAGS_x86_64_linux_android="${CFLAGS_x86_64_linux_android:-} -ffile-prefix-map=$pair"
done
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS CFLAGS_x86_64_linux_android
export CC_x86_64_linux_android="$WORK/toolchain/android-clang-x86_64" AR_x86_64_linux_android="$CL/bin/llvm-ar"
export CARGO_TARGET_X86_64_UNKNOWN_LINUX_GNU_LINKER="$WORK/toolchain/host-clang"
export CC_x86_64_unknown_linux_gnu="$WORK/toolchain/host-clang" AR_x86_64_unknown_linux_gnu="$CL/bin/llvm-ar"
export VAULT_LLVM_BIN="$CL/bin"
