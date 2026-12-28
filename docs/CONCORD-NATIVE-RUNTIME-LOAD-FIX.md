# Concord native runtime load fix

## Root cause

The built `libconcord.so` has an ELF `DT_NEEDED` entry for `libc++_shared.so`. The previous APK contained `libconcord.so` and `libcore_jni.so`, but did not contain the NDK C++ shared runtime. Android therefore could not satisfy the full native dependency chain when loading the JNI bridge, although the Concord core file itself was present.

Android NDK documentation states that when the shared libc++ variant is used, `libc++_shared.so` must be included in the APK and is located under `<NDK>/sysroot/usr/lib/<triple>`.

## Fix

- Copy the ABI-matched `libc++_shared.so` from the installed Android NDK into `app/src/main/jniLibs/<abi>/` for both `armeabi-v7a` and `arm64-v8a`.
- Verify the ELF dependencies before APK assembly.
- Verify that the universal debug APK and each optimized ABI APK contain the corresponding core, JNI bridge and C++ runtime library.
- Show the actual native loader error in the dashboard instead of incorrectly claiming that `libconcord.so` was not bundled.

## Scope

No VPN protocol, server-selection rule, configuration parser, TUN behavior or security policy is removed or bypassed. The fix supplies a runtime dependency that the existing native binaries already require.

CI package checks do not replace installation and live VPN handshake tests on physical Android devices.
