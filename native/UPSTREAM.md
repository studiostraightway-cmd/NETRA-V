# Concord Native Runtime — Upstream Source

NETRA-V uses the Android Concord runtime and JNI bridge from:

- Repository: https://github.com/FossilizedProgrammer/yalda-vpn
- Pinned commit: `52a6af7b30aa26ce9ed704dfe78a070c01fec9a5`
- Directories: `core/concord/` and `native-jni/`
- License: GPL-3.0-or-later (see the upstream `core/concord/LICENSE`)

The build workflow checks out this exact commit and compiles:
- `libconcord.so` — Android Concord engine.
- `libcore_jni.so` — the JNI bridge linked to that Concord build.

Both libraries are generated independently for `arm64-v8a` and `armeabi-v7a`.
The app includes the matching Java JNI surface under `app/src/main/java/com/yalda/vpn/`.
Do not replace either library with a binary from another Concord revision or unrelated project.

The corresponding upstream source remains available at the repository and immutable commit URL above. The APK build embeds the upstream GPL license and source provenance under `app/src/main/assets/licenses/`.
