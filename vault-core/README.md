# vault-core

The Rust core of the ObliviOS Passwords app (ADR-185): the sealed vault file, the key wrappers, the domain index, the
checkup and the export file. The Kotlin app in `oblivios-platform/passwords/` reaches it through one JNI module.

Contents of `src/`: the sealed container and envelope (`container.rs`, `envelope.rs`), key derivation and wrappers
(`kdf.rs`, `keys.rs`), the vault and its store (`vault.rs`, `store.rs`), the domain index (`index.rs`, `punycode.rs`), the checkup
(`checkup.rs`), the export and import files (`exchange.rs`, `csvimport.rs`), the password generator (`generator.rs`) and the JNI surface
(`jni.rs`). The prebuilt `libvault_core.so` in `oblivios-platform` is built from this crate; its record is
`passwords/core/SOURCE.md` there. What was tested on a device is stated in the records of the Passwords app, not here.

## Build and test

Nothing is built on the workstation. Both scripts copy the tree to the build server and run there with the AOSP Rust.

| Command | What it does |
| --- | --- |
| `VAULT_BUILD_SSH=user@host AOSP_TREE=<aosp-tree> tools/check-on-server.sh [filter]` | `cargo test --locked --offline`; fails when no test ran |
| `VAULT_BUILD_SSH=user@host AOSP_TREE=<aosp-tree> tools/build-android.sh` | builds `libvault_core.so` for `aarch64-linux-android` and checks the library itself (architecture, needed libraries, exported symbol, no network import, no build path, size) |
| `VAULT_BUILD_SSH=user@host tools/update-lock.sh` | after a `Cargo.toml` change: resolves and fetches (network), copies `Cargo.lock` back |

`tools/env.sh` is sourced on the server and needs a finished `out-lynx` build for the Bionic sysroot. Dependencies and
their checksums: [`SOURCE.md`](SOURCE.md).

## Rules of the crate

- `#![deny(unsafe_code)]` everywhere except `src/jni.rs`, the only module that allows `unsafe` (the `#[no_mangle]` exports).
- `panic = "abort"`: every panic ends the process, so code reachable from the JNI surface validates its input first.
- No network crate in `Cargo.lock`, no network import in the library.
