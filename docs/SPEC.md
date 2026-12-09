# SPEC.md — DroidPilot v3.0.1 Technical Architecture Specification

Dokumen ini merupakan spesifikasi teknis aktual untuk **DroidPilot v3.0.1 ("True Jarvis")** — agen eksekusi UI Android otonom yang aman, modular, dan siap pakai dengan arsitektur **Hybrid AI (Managed Cloudflare Workers Proxy + BYOK + Offline Mock AI)**, **Interruptible Mid-Flight Voice Barge-In**, **Zero-Token Anti-Scam Screen Guardian**, **Multimodal Set-of-Mark Vision Fallback**, **Teach-by-Showing Self-Healing Semantic Skills**, serta **Web Mission Control Studio**.

> **Identitas Aplikasi Aktual:** Package ID & Namespace Android adalah `com.aldxynnnn.droidpilot` (`versionCode = 301`, `versionName = "3.0.1"`).

---

## 1. Ringkasan Platform & Spesifikasi Teknis

| Aspek | Implementasi Aktual v3.0.1 |
| :--- | :--- |
| **Package ID & Versi** | `com.aldxynnnn.droidpilot` — `v3.0.1` (`versionCode = 301`) |
| **Target OS & SDK** | Android 10+ (`minSdk = 29`, `targetSdk = 35`, `compileSdk = 37`); Vision screenshot capture memanfaatkan API 30+ |
| **Toolchain & Bahasa** | Kotlin `2.2.10`, AGP `9.5.3`, Gradle `9.6.0` (Daemon JVM JDK 25, bytecode target Java 11), KSP `2.3.4` |
| **UI Android** | Jetpack Compose Material 3 (Compose BOM `2026.02.01`), Navigation Compose, Coroutines & `StateFlow` |
| **Otomasi & Overlay** | `AgentAccessibilityService` (`AccessibilityNodeInfo` + `dispatchGesture`) + `AgentForegroundService` + single-overlay `FloatingHudManager` & `ArGuidanceOverlayManager` (`SYSTEM_ALERT_WINDOW`) |
| **Penyimpanan Lokal** | Room Database v2 (`MIGRATION_1_2`: `task_runs`, `action_steps`, `routines`, `skills`, `skill_steps`) + DataStore Preferences + enkripsi API key BYOK dengan **Android Keystore (`AES-256-GCM`)** |
| **Jaringan & AI (Hybrid)** | **Default Managed Proxy:** Cloudflare Workers (`proxy/`) dengan failover Gemini (`gemini-3.8-flash`) → Groq (`openai/gpt-oss-20b`), Vision SoM support, & kuota demo **50 request/hari** per device/IP (`DAILY_LIMIT = "50"`). **Opsional BYOK:** Gemini langsung, OpenAI-Compatible (Groq / OpenRouter), atau lokal Ollama (`10.0.2.2:11434`). **Debug:** Offline `MockAiProvider` (`BuildConfig.DEBUG`) |
| **Web Studio** | `mission-control/` — React 19 + Vite 6 + TypeScript 5.8 + Tailwind CSS v4 (Vercel-ready) |
| **Keamanan Inti** | Zero hardcoded API keys, 3-layer deterministic `SafetyGuard`, 100% lokal `ScreenGuardianEngine` + `GuardianSanitizer`, loopback-only `127.0.0.1` WebSocket Bridge dengan token 192-bit, serta `network_security_config.xml` ketat |

---

## 2. Arsitektur Multi-Modul & Stack Lintas Platform

```text
DroidPilot/
├── app/                          # Jetpack Compose UI (Hub, Skills, History, TaskDetail, Settings, LiveUiTreeInspector,
│                                 # AssistOverlayActivity), DI manual (AppContainer), AgentForegroundService, DroidPilotTileService,
│                                 # overlay/ (FloatingHudManager single-overlay, ArGuidanceOverlayManager),
│                                 # voice/ (AndroidLiveVoiceAdapter, VoiceInputController, VoiceSummarySpeaker),
│                                 # guardian/ (ScreenGuardianMonitor),
│                                 # bridge/ (MissionControlBridge v3.0.1, MissionControlProtocol + GhostOS Mesh v3.1)
├── core/
│   ├── model/                    # Kontrak data Kotlin JVM murni (UiNode, CompressedScreen, AgentAction, AgentState,
│   │                             # LlmProviderConfig, AppSettings, SafetyVerdict, SemanticSelector, VisionModels,
│   │                             # VoiceInterruptModels, ScreenGuardianModels, ResearchModels, MissionControlModels)
│   ├── accessibility/            # AgentAccessibilityService (dual-listener), UiTreeCompressor (<=60 nodes),
│   │                             # ActionExecutor, SmartClickResolver, SemanticMatcher, SkillRecorder,
│   │                             # vision/ (ScreenVisionCapture API 30+, SetOfMarkAnnotator)
│   ├── safety/                   # SafetyGuard 3-lapis deterministik (App Blocklist, Keyword Gate, Stuck & Step Budget)
│   ├── agent/                    # AgentOrchestrator (atomic mid-flight cancel), LlmClient, PromptBuilder, MockAiProvider,
│   │                             # voice/ (MidFlightInterruptCoordinator, LiveVoiceSessionController),
│   │                             # guardian/ (ScreenGuardianEngine, GuardianSanitizer),
│   │                             # recovery/ (StartStateNormalizer, LocalPopupInterceptor, ActionVerificationEngine),
│   │                             # skills/ (SkillReplayEngine), research/ (ResearchWorkingMemory),
│   │                             # vision/ (VisionFallbackPolicy), mesh/ (MeshArtifactFactory),
│   │                             # benchmark/ (DroidPilotBenchmarkSuite — 20 skenario simulasi deterministik)
│   └── data/                     # DroidPilotDatabase (Room v2 + MIGRATION_1_2), DAO, Entities,
│                                 # SkillJsonCodec (Schema v1), SettingsRepository + AndroidKeystoreCipher (AES-256-GCM)
├── mission-control/              # Web Mission Control Studio v3.0.1 (React 19 + Vite + TS + Tailwind v4)
│                                 # BrainGraph, TimeTravelReplayBar, CommandConsole, TelemetryTimeline,
│                                 # VisualSkillBuilder, SkillHub & QR, VisionSomPreview, ResearchComparisonCard, BenchmarkView
├── proxy/                        # Cloudflare Workers TypeScript proxy (GET /health, POST /v1/plan)
│                                 # Gemini -> Groq failover, Vision SoM multimodal, daily quota 50/day
├── docs/
│   ├── screenshots/              # Screenshot terverifikasi Mission Control Studio
│   └── SPEC.md                   # Spesifikasi arsitektur teknis ini
└── .github/workflows/ci.yml      # GitHub Actions CI (JDK 25: unit test + lint + assembleDebug, web build, proxy typecheck)
```

---

## 3. Alur Eksekusi & Subsistem Utama

### 3.1. Observe–Normalize–Guard–Plan–Act–Verify Loop
1. **Observe (`UiTreeCompressor`):** Mengompresi pohon `AccessibilityNodeInfo` secara lokal menjadi `CompressedScreen` ringkas (**maksimal 60 node**, kedalaman maks 40, batas traversal mentah 1.500 node, teks terpotong maks 200 karakter) beserta `screenHash` SHA-256 16 karakter hex tanpa mempertahankan referensi node hidup.
2. **Passive Privacy Shield (`ScreenGuardianEngine`):** Berjalan paralel 100% on-device (**0 token**, **0 data cloud**) untuk memantau ancaman secara pasif saat diaktifkan pengguna.
3. **Zero-Token Reliability (`StartStateNormalizer` & `LocalPopupInterceptor`):** Menyelesaikan mismatch layar awal (langsung meluncurkan aplikasi target) dan menutup pop-up/iklan/modal jinak secara lokal sebelum memanggil LLM.
4. **Deterministic Firewall (`SafetyGuard`):** Memvalidasi setiap layar dan rencana aksi sebelum eksekusi.
5. **Execution Engine:**
   - **Fast-Replay 0-Token (`SkillReplayEngine` + `SemanticMatcher`):** Menjalankan skill tersimpan (`{{var}}`) dengan pencocokan semantik multi-sinyal. Jika UI berubah (*UI drift*), masuk ke **Persistent AI Self-Healing** dan memperbarui selector di Room DB.
   - **Auto-Act / Research (`RoutingAgentPlanner` + `ResearchWorkingMemory`):** Merencanakan langkah via Managed Proxy, BYOK, atau `MockAiProvider`, serta menyusun perbandingan terstruktur (`Top Pick`) untuk mode riset lintas aplikasi.
   - **Co-Pilot AR (`ArGuidanceOverlayManager`):** Menampilkan highlight non-touchable AR di atas elemen target untuk memandu pengguna.
6. **Vision Fallback Set-of-Mark (`ScreenVisionCapture` + `SetOfMarkAnnotator` + `VisionFallbackPolicy`):** Eskalasi otomatis pada layar WebView/Canvas yang buram atau setelah 2× kegagalan pemulihan teks, menghasilkan screenshot beranotasi `[1]..[N]` dan legenda koordinat untuk planner multimodal.
7. **Act & Verify (`ActionExecutor`, `SmartClickResolver`, `ActionVerificationEngine`):** Mengeksekusi `OPEN_APP`, `CLICK` (node + gesture fallback), `TYPE`, `SCROLL_DOWN`/`SCROLL_UP`, `BACK`, `HOME`, `WAIT`, `ASK_CONFIRMATION`, `DONE`, dan `FAIL`, lalu memverifikasi transisi UI melalui diff `screenHash`.

### 3.2. Interruptible Mid-Flight Voice Barge-In ("True Jarvis")
- **`MidFlightInterruptCoordinator`:** Membatalkan token penerbangan (*flight token*) secara atomik saat pengguna memotong lewat suara atau tombol **Potong** di Floating HUD sehingga aksi yang sedang antre dibatalkan **sebelum** menyentuh layar.
- **`LiveVoiceSessionController` & `AndroidLiveVoiceAdapter`:** Menangkap koreksi lisan (mis. *"Tunggu, pilih yang warna hitam"* atau *"Batal, kembali ke awal"*), membacakan konfirmasi singkat via `TextToSpeech`, menyuntikkan `LiveCorrectionContext` ke `AgentOrchestrator` + `PromptBuilder`, dan memicu transisi ke fase `AgentPhase.INTERRUPTED_REPLAN` tanpa memulai ulang misi dari nol.

### 3.3. Zero-Token Real-Time Anti-Scam Screen Guardian
- **Opt-In & 100% Lokal:** Diaktifkan melalui **Settings → Zero-Token Screen Guardian**. Tidak pernah mengirim konten layar atau kredensial ke server mana pun.
- **Deteksi Ancaman Deterministik (`ScreenGuardianEngine`):**
  1. **APK Sideload Shield:** Mendeteksi layar instalasi `.apk` (`packageinstaller` / sumber tak dikenal) yang dipicu dari aplikasi chat atau browser (WhatsApp, Telegram, Chrome, SMS) beserta umpan scam `.apk`.
  2. **OTP / PIN / CVV Phishing Shield:** Mendeteksi permintaan kredensial sensitif di chat, browser, atau overlay tidak tepercaya.
  3. **Urgent Transfer Scam Detector:** Menandai pola rekayasa sosial berbasis urgensi yang digabungkan dengan permintaan transfer dana.
- **Guardian HUD & Redaksi (`FloatingHudManager` + `GuardianSanitizer`):** Menampilkan kartu peringatan instan dengan tombol **Kembali Aman** (`HOME`/`BACK`) atau **Abaikan Sekali** (berlaku satu kali per `screenHash`). `GuardianSanitizer` memastikan angka OTP/PIN/CVV/nomor kartu dan teks mentah layar selalu disensor sebelum masuk log lokal maupun telemetri WebSocket.

### 3.4. Teach-by-Showing Semantic Skills & Alur Import
- **Rekam & Simpan (`SkillRecorder` + Room DB v2):** Merekam aksi pengguna menjadi `SemanticSelector` multi-sinyal (`packageName`, `resourceId`, `text`, `contentDescription`, `className`, `boundsRatio`) dengan dukungan parameter dinamis `{{var}}`.
- **Pertukaran Portabel (`SkillJsonCodec` Schema v1):**
  - **Import Manual (Copy/Paste JSON):** Salin JSON Schema v1 (misalnya dari Web Mission Control Studio atau hasil decode QR di ponsel) lalu tempel di tab **Skills → Import JSON** pada aplikasi Android.
  - **Push Langsung via WebSocket Bridge:** Kirim langsung dari **Visual Skill Builder** atau **Skill Hub** melalui perintah `IMPORT_SKILL` saat Android terhubung ke `ws://127.0.0.1:8765`.
  - Seluruh langkah skill yang diimpor tetap diawasi penuh oleh `SafetyGuard`.

---

## 4. Aturan Keamanan (*Defense-in-Depth SafetyGuard*)

Modul `:core:safety` bertindak sebagai firewall deterministik non-bypassable sebelum setiap aksi dieksekusi:

1. **App Blocklist:** Memblokir aplikasi berisiko tinggi (mobile banking, e-wallet, password manager, authenticator + daftar kustom pengguna) dan langsung menghentikan misi dengan status `BLOCKED_BY_SAFETY`. Perintah remote (`APPROVE_SAFETY`, `VOICE_INTERRUPT`) ditolak secara eksplisit saat blocklist aktif.
2. **Sensitive Keyword Gate:** Memaksa jeda `WAITING_CONFIRMATION` untuk persetujuan manusia sebelum menyentuh tombol/dialog sensitif (`bayar`, `pay`, `transfer`, `checkout`, `beli sekarang`, `buat pesanan`, `place order`, `kirim`, `send`, `hapus`, `delete`, `konfirmasi`, `pin`, `otp`), termasuk aksi yang berasal dari Skill Replay, Voice Barge-In, maupun Vision Fallback.
3. **Step Budget & Stuck Detector:** Batas default **15 langkah** per tugas (rentang konfigurasi 5–30 langkah, jeda antar langkah default 1.200 ms) dan penghentian otomatis jika `screenHash` identik 3 langkah berturut-turut.
4. **Single-Overlay Emergency Stop:** Tombol merah **STOP** selalu tersedia di `FloatingHudManager` untuk membatalkan coroutine aktif seketika (`CANCELLED`).
5. **Enkripsi & Kebijakan Jaringan:** Kunci API BYOK dienkripsi menggunakan **Android Keystore (`AES-256-GCM`)**. `network_security_config.xml` menonaktifkan cleartext HTTP secara global dan hanya mengizinkan HTTP lokal untuk `10.0.2.2`, `127.0.0.1`, dan `localhost`.

---

## 5. Cloudflare Workers Managed Proxy (`proxy/`)

Backend proxy ringan di `proxy/src/index.ts` dan `proxy/wrangler.toml`:

- **Endpoint:**
  - `GET /health` — Status layanan, model primer/fallback, dan sisa kuota harian (`X-RateLimit-*`).
  - `POST /v1/plan` — Menerima `CompressedScreen`, riwayat maksimal 3 langkah terakhir, serta opsional payload Vision SoM (`visionImageBase64` maks 2.000.000 char, `visionMimeType` `image/jpeg|webp|png`, `visionMarks` maks 64). Batas ukuran body request maksimal 2.600.000 byte.
- **Multi-Provider Failover:** Memanggil Google Gemini (`GEMINI_MODEL = "gemini-3.8-flash"`) terlebih dahulu dengan timeout ketat & retry terkontrol; jika gagal dan `GROQ_API_KEY` tersedia, otomatis failover ke Groq (`GROQ_MODEL = "openai/gpt-oss-20b"`), dengan degradasi aman ke teks jika model fallback tidak mendukung vision.
- **Kuota Demo Harian (50 Request/Hari):**
  - Dikonfigurasi via `[vars] DAILY_LIMIT = "50"` di `proxy/wrangler.toml` (reset setiap 00:00 UTC) per kombinasi `X-Device-Id` + IP.
  - Kuota **hanya dikurangi setelah upstream LLM berhasil mengembalikan aksi JSON valid** (error upstream 502/503/429 tidak memotong kuota).
  - Mendukung binding opsional Cloudflare KV (`RATE_LIMIT_KV`) untuk konsistensi lintas edge POP dengan fallback Cache API + in-memory counter.
- **Pengelolaan Secret:** `GEMINI_API_KEY` dan `GROQ_API_KEY` disimpan melalui `npx wrangler secret put` (untuk produksi) atau `proxy/.dev.vars` lokal (template tersedia di `proxy/.dev.vars.example`), tidak pernah ditanam di APK maupun repositori.

---

## 6. Web Mission Control Studio & Loopback Bridge

### 6.1. Mission Control Bridge (`app/bridge/`)
- **Loopback-Only Binding:** Server WebSocket RFC 6455 hanya bind ke `127.0.0.1` (default port `8765`), diakses dari komputer pengembang via `adb forward tcp:8765 tcp:8765`.
- **Autentikasi Kriptografis:** Token sesi acak 192-bit (`SecureRandom`, URL-safe Base64) diverifikasi secara constant-time (`MessageDigest.isEqual`) saat upgrade HTTP; permintaan tanpa token valid ditolak dengan `HTTP/1.1 401 Unauthorized`. Ukuran frame dibatasi 256 KB.
- **Perintah & Event v3.0.1:** Mendukung `START_MISSION`, `PAUSE`, `RESUME`, `STOP`, `APPROVE_SAFETY`, `IMPORT_SKILL`, `VOICE_INTERRUPT`, `GUARDIAN_ACTION`, `PING`, serta siaran real-time `HELLO`, `STATE_UPDATE`, `STEP_LOG`, `RESEARCH_RESULT`, `VOICE_INTERRUPT`, `GUARDIAN_ALERT`, `COMMAND_ACK`, dan `PONG`.

### 6.2. GhostOS Cross-Device Mesh Protocol v3.1 (Status di v3.0.1)
- **Tersedia di Bridge Android:** Protokol Mesh v3.1 sudah diimplementasikan dan teruji di Android `MissionControlBridge` / `MissionControlProtocol` / `MeshArtifactFactory`:
  - `PING_MESH` → `MESH_HANDSHAKE` (melaporkan `device`, `appVersion`, `protocolVersion = "3.1"`, kesiapan Accessibility, status Screen Guardian, dan katalog `availableSkills`).
  - `RUN_SKILL` (by `skillId` atau `skillName` + `parameters` + `correlationId`).
  - `MESH_ARTIFACT` (event terminal tersanitasi `SUCCESS` / `CANCELLED` / `FAILED` dengan `GuardianSanitizer` defense-in-depth).
- **Status Web Studio:** Antarmuka khusus Cross-Device Mesh di Web Mission Control Studio (`mission-control/`) **belum ditambahkan pada rilis v3.0.1** dan direncanakan untuk iterasi berikutnya.

### 6.3. Antarmuka Android & Web Studio
- **Android Bottom Navigation (4 Tab):** **Hub** (`CommandHubScreen`), **Skills** (`SkillsScreen`), **History** (`HistoryScreen` + `TaskDetailScreen`), dan **Settings** (`SettingsScreen` + `LiveUiTreeInspectorDialog`).
- **Web Mission Control Studio (`mission-control/`):** 4 tab utama — **Mission Control** (Live AI Brain Graph, Time-Travel Session Replay, Command Console dengan Voice Interrupt & Guardian Shield controls, Telemetry Timeline, Vision SoM Preview, Research Comparison Card), **Visual Skill Builder**, **Skill Hub & QR**, dan **Benchmark**.

---

## 7. Verifikasi, Benchmark & Konfigurasi Lokal

- **Konfigurasi Lokal:** Salin `local.properties.example` → `local.properties` untuk `sdk.dir` dan `DEFAULT_PROXY_URL`. Untuk pengembangan lokal proxy, salin `proxy/.dev.vars.example` → `proxy/.dev.vars`. Web Mission Control Studio tidak membutuhkan file `.env` khusus di kode sumbernya.
- **Benchmark 20 Skenario (`DroidPilotBenchmarkSuite`):** Merupakan **model simulasi deterministik** yang diverifikasi langsung oleh JUnit (`DroidPilotBenchmarkSuiteTest`) untuk membandingkan engine hybrid DroidPilot dengan baseline pure-LLM secara konsisten dan reprodusibel (bukan pengukuran wall-clock live LLM di jaringan publik).
- **Regression Gate CI/CD (`.github/workflows/ci.yml`):**
  1. Android (JDK 25 Temurin): `./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug --stacktrace`
  2. Web Mission Control: `cd mission-control && npm ci && npm run typecheck && npm run build`
  3. Cloudflare Proxy: `cd proxy && npm ci && npm run typecheck`
