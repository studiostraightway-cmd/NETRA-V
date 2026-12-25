# Yalda VPN 2.0 — Architecture & Engineering Status

## Module Structure (Implemented under `app/src/main/java/com/example/`)

| Module | Responsibilities |
|---|---|
| `core/` | `CoreInterface` pluggable adapter contract, `ConcordNativeBridge` (JNI contract for `libconcord.so`), `ConcordAdapter`, mutex-guarded `CoreManager`, real Android `YaldaVpnService` (TUN, IPv4/IPv6 routes, DNS forcing, split tunneling, Kill Switch hold mode) |
| `configuration/` | `ConfigParser` (Clash YAML flow & block, URI lists, Base64 subscriptions, JSON outbounds), `ConfigValidator` (host/port/UUID/loopback/anomaly checks), `ConfigNormalizer` (SHA-256 fingerprint, explicit-only country tags), `ConfigDeduplicator`, `ConfigRepository` (versioned encrypted configs + rollback) |
| `subscriptions/` | `SourceFetcher` (HTTPS-only, SSRF blocker, redirect validation, 5 MB limit, timeouts), `SourceManager` (concurrent fault-isolated batch refresh + clipboard/file import), `UpdateScheduler` |
| `network/` | `HealthChecker` (real multi-sample TCP RTT, jitter, packet loss, DNS timing), `SmartSelector` (configurable normalized weights 30/25/20/15/10, cooldown, anti-flapping hysteresis, rationale), `NetworkMonitor` (`ConnectivityManager.NetworkCallback`), `AutoRecoveryPolicy` (exponential backoff, retry cap), `ConnectionManager` |
| `security/` | `SecureStorage` (Android Keystore AES-256-GCM with honest availability status), `LogRedactor`, `KillSwitchPolicy`, `SecurityCenter` (real local runtime checks without false blanket immunity claims) |
| `diagnostics/` | `DiagnosticEngine` (real DNS/IPv4/IPv6/Internet/TUN/Core checks), `ErrorAnalyzer`, `ExportManager` (redacted CSV, JSON, shareable reports) |
| `storage/` | Room v1 WAL-enabled database with all 7 entities: `sources`, `configurations`, `servers`, `server_health`, `connection_history`, `app_settings`, `diagnostic_reports`; `BackupManager` (transactional JSON export/restore) |
| `ui/` | Material 3 Yalda Night (Dark) & Winter Dawn (Light) theme, Vazirmatn + JetBrains Mono fonts, full Persian (RTL) & English (LTR) support, adaptive `NavigationBar`/`NavigationRail`, `Dashboard`, `Servers`, `Sources`, `Diagnostics/Security/Reports`, `Settings` |

## Honest Build & Native Core Limitation
- This workspace started from an empty Android Kotlin/Compose template without the upstream `FossilizedProgrammer/yalda-vpn` Rust source tree or compiled `libconcord.so` NDK artifacts.
- `ConcordNativeBridge` defines the clean JNI contract and detects `libconcord.so` at runtime without fabricating fake tunnel connections, fake traffic speeds, or fake pings.
- To enable live encrypted tunneling, place compiled ABI binaries in `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libconcord.so`.

## CHANGELOG v2.0
- Added modular architecture with pluggable `CoreInterface` and `ConcordAdapter`.
- Added 7-table Room database with encrypted revision history and rollback.
- Added SSRF-protected HTTPS subscription fetcher and multi-format parser/validator/deduplicator.
- Added real TCP/DNS health probing and configurable weighted Smart Server Selection Engine.
- Added `NetworkMonitor`, exponential-backoff `AutoRecoveryPolicy`, and fail-closed `KillSwitchPolicy`.
- Added `SecurityCenter`, `DiagnosticEngine`, `ErrorAnalyzer`, and redacted CSV/JSON/text exports.
- Added Material 3 Yalda Night UI with Persian RTL & English LTR, Dark/Light/System themes, and custom adaptive icon.
