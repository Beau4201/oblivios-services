#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
# Builds `exitd` for x86_64-linux-android on the workstation for the emulator image (AOSP Rust 1.93.1, `--locked --offline`,
# release profile with panic = "abort") and then checks THE BINARY, not the exit code (see build-android.sh for why).
#   AOSP_TREE  the emulator tree   EXIT_WORK  work directory holding src/ (this tree) and cargo-home/   EXIT_TARGET_DIR optional
set -o errexit -o nounset -o pipefail
WORK="${EXIT_WORK:?set EXIT_WORK}"
exec 9> "$WORK/build-x86_64.lock"
flock 9
# shellcheck source=env-x86_64.sh
source "$WORK/src/tools/env-x86_64.sh"
cd "$WORK/src"
TARGET="${EXIT_TARGET_DIR:-$WORK/target-x86_64}"
cargo build --release --locked --offline --target x86_64-linux-android --bin exitd --target-dir "$TARGET"
mkdir -p "$WORK/out-x86_64"
cp -f "$TARGET/x86_64-linux-android/release/exitd" "$WORK/out-x86_64/exitd"
BIN="$WORK/out-x86_64/exitd"

READELF="$EXIT_LLVM_BIN/llvm-readelf"
fail=0
check() { echo "  $1"; }
bad() { echo "FAIL: $1" >&2; fail=1; }
echo "checking the binary:"
header="$("$READELF" -h "$BIN")"
grep -q 'Machine:.*Advanced Micro Devices X86-64' <<<"$header" || bad "not an x86-64 ELF"
grep -q 'Class:.*ELF64' <<<"$header" || bad "not ELF64"
check "x86-64 ELF64"
interp="$("$READELF" -l "$BIN" | sed -n 's/.*Requesting program interpreter: \(.*\)\]/\1/p')"
[[ "$interp" == "/system/bin/linker64" ]] || bad "interpreter is '$interp', not /system/bin/linker64"
check "interpreter $interp"
needed="$("$READELF" -d "$BIN" | sed -n 's/.*(NEEDED).*Shared library: \[\(.*\)\]/\1/p' | sort | tr '\n' ' ')"
[[ "$needed" == "libc.so libdl.so libm.so " ]] || bad "NEEDED is '$needed', not libc.so libdl.so libm.so"
check "NEEDED $needed"
for sym in tor-proto smoltcp aws_lc exitd; do
  n="$(grep -a -c "$sym" "$BIN" || true)"
  [[ "$n" -ge 1 ]] || bad "no '$sym' in the binary (a build without the Tor code exits 0 too)"
  check "'$sym' found on $n lines"
done
for root in "$WORK" "$T"; do
  n="$(grep -a -c -F "$root" "$BIN" || true)"
  [[ "$n" -eq 0 ]] || bad "$n lines of the binary hold the build path $root (reproducible builds: no absolute build-machine path)"
done
check "no build-machine path in the binary"
size="$(stat -c %s "$BIN")"
(( size > 5000000 )) || bad "only $size bytes: far too small to hold the Tor client"
check "$size bytes"
[[ $fail -eq 0 ]] || exit 1
echo "built and verified: $(sha256sum "$BIN")"
