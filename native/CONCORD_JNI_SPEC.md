# Concord Native Core (Rust / JNI) Integration Specification

`ConcordNativeBridge.kt` (`app/src/main/java/com/example/core/ConcordNativeBridge.kt`) defines the exact JNI boundary expected from `libconcord.so` for Yalda VPN 2.0.

## Exported C-ABI / JNI Symbols

Package class: `com.example.core.ConcordNativeBridge`

| JNI Symbol | Kotlin Signature | Contract |
|---|---|---|
| `Java_com_example_core_ConcordNativeBridge_nativeInit` | `nativeInit(workDir: String): Int` | Initialize runtime & geo-data directory. Return `0` on success. |
| `Java_com_example_core_ConcordNativeBridge_nativeStart` | `nativeStart(configYaml: String, tunFd: Int): Int` | Start tunneling using Android `VpnService` TUN descriptor. Return `0` on success. |
| `Java_com_example_core_ConcordNativeBridge_nativeStop` | `nativeStop(): Int` | Gracefully close active sessions and release TUN references. Return `0` on success. |
| `Java_com_example_core_ConcordNativeBridge_nativeValidate` | `nativeValidate(configYaml: String): String?` | Return `null`/empty if valid, or a sanitized error string on failure. |
| `Java_com_example_core_ConcordNativeBridge_nativeGetVersion` | `nativeGetVersion(): String?` | Return Concord core semantic version string. |
| `Java_com_example_core_ConcordNativeBridge_nativeGetStatsJson` | `nativeGetStatsJson(): String?` | JSON object: `{"downRate":0,"upRate":0,"downTotal":0,"upTotal":0}`. |
| `Java_com_example_core_ConcordNativeBridge_nativeGetLogs` | `nativeGetLogs(maxLines: Int): String?` | Return recent redacted core log lines separated by `\n`. |

## Target ABI Layout

Place compiled libraries built via `cargo-ndk` into:

```text
app/src/main/jniLibs/
├── arm64-v8a/libconcord.so
├── armeabi-v7a/libconcord.so
└── x86_64/libconcord.so
```

## Example `cargo-ndk` Build Command

```bash
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o app/src/main/jniLibs build --release
```

## Security Requirements for Native Layer
- Never log passwords, UUIDs, private keys, PSKs, or authorization headers.
- Respect `KillSwitchPolicy` and avoid creating direct bypass sockets outside the protected FD.
- All native memory allocations must be freed deterministically in `nativeStop()`.
