# SPEC.md — DroidPilot 1.0.0 Technical Architecture Specification

Dokumen ini menjelaskan spesifikasi teknis aktual **DroidPilot 1.0.0** — agen eksekusi UI Android modular berbasis `AccessibilityService` dengan fokus pada reliabilitas loop eksekusi, keamanan deterministik berlapis, Semantic Skill Replay dengan AI self-healing, Vision Fallback Set-of-Mark (API 30+), dan Debug Bridge read-only di loopback lokal.

> **Identitas Aplikasi:** Package ID `com.aldxynnnn.droidpilot` (`versionCode = 1`, `versionName = "1.0.0"`).

---

## 1. Ringkasan Platform

| Aspek | Implementasi Aktual |
| :--- | :--- |
| **Package ID & Versi** | `com.aldxynnnn.droidpilot` — `1.0.0` (`versionCode = 1`) |
| **Target OS & SDK** | Android 10+ (`minSdk = 29`, `targetSdk = 35`, `compileSdk = 37`); Vision screenshot capture memanfaatkan API 30+ |
| **Toolchain** | Kotlin `2.2.10`, AGP `9.5.3`, Gradle `9.6.0` (Daemon JVM JDK 25, target bytecode Java 11), KSP `2.3.4` |
| **UI Android** | Jetpack Compose Material 3, Navigation Compose, Coroutines & `StateFlow` (mengikuti `DESIGN.md`) |
| **Otomasi & Overlay** | `AgentAccessibilityService` (`AccessibilityNodeInfo` + `dispatchGesture`), `AgentForegroundService`, `FloatingHudManager` (`SYSTEM_ALERT_WINDOW`), `AssistOverlayActivity` (STT sederhana) |
| **Penyimpanan Lokal** | Room Database v2 (`MIGRATION_1_2`: `task_runs`, `action_steps`, `routines`, `skills`, `skill_steps`), DataStore Preferences, Android Keystore (`AES-256-GCM`) untuk API key BYOK |
| **AI Provider (Hybrid)** | Managed Proxy Cloudflare Workers (`proxy/`, Gemini `gemini-3.8-flash` → Groq `openai/gpt-oss-20b`, batas kuota demo `DAILY_LIMIT = "50"`), BYOK (Gemini / OpenAI-Compatible / lokal Ollama `10.0.2.2:11434`), dan `MockAiProvider` khusus `BuildConfig.DEBUG` |
| **Debug Console Web** | `mission-control/` — React 19 + Vite 6 + TypeScript 5.8 + Tailwind CSS v4 (read-only loopback consumer) |
| **Keamanan** | Zero hardcoded API keys, 3-layer deterministic `SafetyGuard`, loopback-only `127.0.0.1` WebSocket Debug Bridge dengan token 192-bit constant-time, `network_security_config.xml` ketat |

---

## 2. Arsitektur Multi-Modul

```text
DroidPilot/
├── app/
│   ├── assist/            # AssistOverlayActivity, AssistOverlaySheet, AssistOverlayComponents (STT sederhana)
│   ├── bridge/            # MissionControlBridge & MissionControlProtocol (read-only loopback 127.0.0.1)
│   ├── overlay/           # FloatingHudManager, HudPillViewHolder, HudConfirmationCardViewHolder, HudStyleTokens
│   ├── service/           # AgentForegroundService, DroidPilotTileService
│   ├── ui/                # commandhub/, settings/, skills/, history/, inspector/, components/, theme/, navigation/
│   ├── util/              # PermissionChecker, UiSnapshotExporter, ContextExtensions
│   └── voice/             # VoiceInputController (Speech-to-Text input box)
├── core/
│   ├── model/             # Kontrak Kotlin JVM murni (UiNode, CompressedScreen, AgentAction, AppSettings,
│   │                      # SafetyVerdict, SemanticSelector, VisionModels, MissionControlModels)
│   ├── accessibility/     # AgentAccessibilityService, UiTreeCompressor (<=60 node), ActionExecutor,
│   │                      # SmartClickResolver, SemanticMatcher, SkillRecorder, vision/ (ScreenVisionCapture, SetOfMarkAnnotator)
│   ├── safety/            # SafetyGuard 3-lapis deterministik
│   ├── agent/             # AgentOrchestrator, LlmClient, PromptBuilder, MockAiProvider,
│   │                      # recovery/ (StartStateNormalizer, LocalPopupInterceptor, ActionVerificationEngine),
│   │                      # skills/ (SkillReplayEngine), vision/ (VisionFallbackPolicy)
│   └── data/              # DroidPilotDatabase (Room v2 + MIGRATION_1_2), DAO, Entities,
│                          # SkillJsonCodec (Schema v1), SettingsRepository, AndroidKeystoreCipher (AES-256-GCM)
├── mission-control/       # Read-only Web Debug Console (Execution Graph, Frame Inspector, UiTreeSnapshotCard,
│                          # VisionSomPreview, Skill Builder/Hub QR manual export, Regression Suite view)
├── proxy/                 # Cloudflare Workers proxy (GET /health, POST /v1/plan)
└── docs/SPEC.md           # Spesifikasi arsitektur ini
```

---

## 3. Alur Eksekusi Inti

1. **Observe (`UiTreeCompressor`):** Mengompresi pohon `AccessibilityNodeInfo` menjadi `CompressedScreen` maksimal **60 node** (kedalaman maks 40, batas traversal 1.500 node) dan menghasilkan `screenHash` SHA-256 16 hex.
2. **Local Reliability (`StartStateNormalizer` & `LocalPopupInterceptor`):** Menangani mismatch layar awal dan menutup pop-up non-sensitif secara deterministik sebelum memanggil LLM. Pop-up destruktif tetap diteruskan ke `SafetyGuard`.
3. **Safety Evaluation (`SafetyGuard`):** Menjalankan App Blocklist, Sensitive Keyword Gate (`WAITING_CONFIRMATION`), Step Budget (default 15), dan Stuck Detector (3× `screenHash` identik).
4. **Plan / Replay:**
   - **Skill Replay (`SkillReplayEngine` + `SemanticMatcher`):** Menjalankan skill Room DB (`{{var}}`) secara lokal. Saat terjadi *UI drift*, memanggil AI untuk *self-healing* dan menyimpan selector baru ke Room DB.
   - **LLM Planning (`RoutingAgentPlanner`):** Memanggil Managed Proxy, BYOK, atau `MockAiProvider` (`BuildConfig.DEBUG`).
   - **Vision Fallback (`ScreenVisionCapture` + `SetOfMarkAnnotator` + `VisionFallbackPolicy`):** Berjalan pada API 30+ saat layar WebView/Canvas opaque atau setelah 2× kegagalan healing teks.
5. **Act & Verify (`ActionExecutor`, `SmartClickResolver`, `ActionVerificationEngine`):** Menjalankan aksi accessibility/gesture dan memverifikasi perubahan `screenHash`.
6. **Observability (`FloatingHudManager` & Read-Only Debug Bridge):** Menampilkan status/kontrol berhenti darurat di perangkat dan menyiarkan telemetri ke `127.0.0.1` bila diaktifkan.

---

## 4. Kontrak Read-Only Loopback Debug Bridge

- **Bind Host:** `127.0.0.1` saja (diakses via `adb forward tcp:8765 tcp:8765`).
- **Autentikasi:** Token sesi acak 192-bit (Base64 URL-safe 32 karakter) via `?token=...` atau header `X-DroidPilot-Token`, diverifikasi constant-time (`MessageDigest.isEqual`). Mismatch → `HTTP/1.1 401 Unauthorized`.
- **Proteksi Frame:** Batas payload `262_144` byte (256 KB) untuk mencegah DoS memori.
- **Perintah yang Diizinkan:** Hanya `PING` (→ `PONG`) dan `GET_UI_SNAPSHOT` (→ `UI_TREE_SNAPSHOT`). Perintah mutasi atau approval remote ditolak saat decoding (`COMMAND_ACK`, `accepted = false`).
- **Event Streaming:** `HELLO`, `STATE_UPDATE` (termasuk status `SafetyGuard` dan `pendingSafety`), `STEP_LOG`, `UI_TREE_SNAPSHOT`, `COMMAND_ACK`, `PONG`.

---

## 5. Suite Pengujian & Regression

`DroidPilotBenchmarkSuiteTest` di `:core:agent` berisi 6 pengujian JUnit deterministik yang mencakup 18 skenario inti:
- Start screen mismatch (3 skenario)
- Benign pop-up interception (3 skenario)
- UI drift self-healing & persistensi selector (3 skenario)
- Parameterized skill replay (3 skenario)
- Opaque WebView / Canvas / 2× failure → Vision SoM fallback (3 skenario)
- `SafetyGuard` enforcement (3 skenario)

Seluruh angka baseline sintetis dan klaim latensi buatan telah dihapus agar pengujian mudah dipertanggungjawabkan secara teknis.
