# DroidPilot

**Asisten AI Otonom Lintas Aplikasi Android**

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-38BDF8)

DroidPilot adalah agen UI otonom Android berbasis `AccessibilityService` dan LLM *Edge Failover* yang mampu membaca hierarki layar secara ringkas, merencanakan aksi, melewati gerbang keamanan deterministik, dan mengendalikan aplikasi lain secara *hands-free* dengan pengawasan *human-in-the-loop*.

> ### 🎬 Video Demo 45 Detik & Rilis v0.1.0
>
> | 🎥 **Video Demo 45 Detik** | 📦 **Download APK v0.1.0** |
> | :--- | :--- |
> | `[PLACEHOLDER: Sematkan GIF / MP4 / Link YouTube Demo 45 Detik di sini]`<br>1. Panggil DroidPilot dengan **tahan tombol Home/Power** & ucapkan perintah.<br>2. **Floating Live HUD** menjalankan aksi lintas aplikasi secara otonom.<br>3. **Safety Gate** meminta konfirmasi sebelum aksi sensitif.<br>4. **Voice Summary (TTS)** membacakan hasil akhir & tersimpan di **History**. | **[Download DroidPilot v0.1.0 APK](https://github.com/aldxynnn/DroidPilot/releases/tag/v0.1.0)**<br>Siap pakai langsung dengan kuota demo gratis **20 langkah/hari** (tanpa perlu setup API Key). |

---

## Arsitektur Loop Agen (`Observe → Plan → Act → Verify`)

```mermaid
flowchart LR
    A["1. Observe<br/>AccessibilityService +<br/>UiTreeCompressor (max 60 node)"] --> B["2. Safety Check<br/>App Blocklist, Step Budget,<br/>Stuck Detector"]
    B --> C["3. Plan<br/>Cloudflare Edge Proxy<br/>(Gemini → Groq Failover) / BYOK"]
    C --> D["4. Safety Gate<br/>Sensitive Keyword Gate &<br/>ASK_CONFIRMATION"]
    D --> E["5. Act<br/>ActionExecutor /<br/>dispatchGesture"]
    E --> F["6. Verify & Persist<br/>Room DB + Floating HUD<br/>+ Voice Summary TTS"]
    F -->|Langkah Berikutnya| A
```

---

## Fitur Unggulan

- **Hold Home / Power Assistant (`ACTION_ASSIST`):** Atur DroidPilot sebagai *Default Digital Assistant* agar bisa dipanggil kapan saja dari layar mana pun melalui *glassmorphic voice sheet*.
- **Voice Command & Voice Summary (`SpeechRecognizer` + `TTS`):** Mendukung perintah suara **Bahasa Indonesia (`id-ID`)** dan **Inggris (`en-US`)**, serta membacakan ringkasan hasil akhir secara otomatis saat tugas selesai (`DONE`).
- **Floating Live HUD (`TYPE_APPLICATION_OVERLAY`):** Pantau status langkah (*Langkah X/Y*), jeda/lanjutkan eksekusi, konfirmasi aksi sensitif, atau tekan tombol merah **STOP** kapan saja.
- **Quick Settings Tile (`DroidPilotTileService`):** Akses 1-tap langsung dari panel notifikasi Android.
- **Safety Guardrails & Action Replay:** Setiap langkah beserta alasan AI (`thought`), target node, dan durasi tersimpan di **Room Database** untuk audit di **Task History**.

---

## Keamanan & Privasi

- **Zero Hardcoded API Key:** APK tidak pernah menyimpan API key LLM. Mode default (*Managed Proxy*) berkomunikasi ke Cloudflare Workers menggunakan `X-Device-Id` acak per perangkat dengan batas demo **20 langkah/hari**.
- **Mode BYOK Terenkripsi:** Pengguna dapat beralih ke **BYOK Gemini** atau **BYOK OpenAI-Compatible** (Groq, OpenRouter, dll.); API key disimpan terenkripsi via **Android Keystore (`AES-256-GCM`)**.
- **App Blocklist:** Otomatis menghentikan agen (`BLOCKED_BY_SAFETY`) saat layar aktif berasal dari aplikasi sensitif (mobile banking, e-wallet, password manager, authenticator).
- **Sensitive Keyword Gate:** Menjeda eksekusi dan memunculkan dialog konfirmasi manual di Floating HUD sebelum mengetuk elemen berisiko (`bayar`, `pay`, `transfer`, `checkout`, `hapus`, `delete`, `konfirmasi`, `otp`, `pin`).
- **Privasi Data Layar:** Hanya JSON terkompresi maksimal **60 node** yang dikirim ke model AI—tanpa *screenshot* dan tanpa dump XML penuh.

---

## Struktur Multi-Modul

```text
DroidPilot/
├── app/                   # Jetpack Compose UI, AssistOverlayActivity, FloatingHudManager, TileService, Voice/TTS
├── core/
│   ├── model/             # Kontrak data bersama (UiNode, CompressedScreen, AgentAction, SafetyVerdict)
│   ├── accessibility/     # AgentAccessibilityService, UiTreeCompressor, ActionExecutor, AppLaunchMatcher
│   ├── safety/            # SafetyGuard (App Blocklist, Keyword Gate, Stuck Detector, Step Budget)
│   ├── agent/             # AgentOrchestrator, LlmClient (Proxy + BYOK + 400/429/503 recovery), PromptBuilder
│   └── data/              # Room Database (TaskRun, ActionStep, Routine) & SettingsRepository (Keystore)
├── proxy/                 # Cloudflare Workers TypeScript proxy dengan Gemini → Groq edge failover
├── docs/
│   └── SPEC.md            # Spesifikasi arsitektur teknis lengkap
└── .github/workflows/
    └── ci.yml             # GitHub Actions CI (Android unit tests & proxy TypeScript typecheck)
```

---

## Tech Stack

| Lapisan | Teknologi |
| :--- | :--- |
| **Android & UI** | Kotlin 2.2, Jetpack Compose (Material 3), Navigation Compose, Coroutines & StateFlow |
| **Otomasi & Suara** | `AccessibilityService`, `dispatchGesture`, `SpeechRecognizer`, `TextToSpeech`, `TileService` |
| **Data & Keamanan** | Room Database, DataStore Preferences, Android Keystore (`AES-256-GCM`) |
| **Jaringan & Edge AI** | OkHttp, Kotlinx Serialization, Cloudflare Workers (TypeScript), Google Gemini + Groq Failover |
| **Testing & CI** | JUnit 4, OkHttp Interceptor Mocks, TypeScript (`tsc --noEmit`), GitHub Actions |

---

## Cara Instalasi & Uji Coba (3 Langkah)

### 1. Pasang APK ke Perangkat Android (Android 10+)
Unduh APK dari halaman **[GitHub Releases v0.1.0](https://github.com/aldxynnn/DroidPilot/releases/tag/v0.1.0)** (atau build sendiri dengan `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`) lalu pasang di perangkat Android.

### 2. Aktifkan Izin Sistem (Penting untuk Android 13+)
Buka **DroidPilot → Command Hub** dan aktifkan:
1. **Accessibility Service** (DroidPilot)
2. **Display Over Other Apps** (Overlay)
3. **Mikrofon** *(saat pertama kali memakai perintah suara)*

> [!IMPORTANT]
> **Catatan Android 13+ untuk APK Sideload:** Jika tombol **Accessibility Service DroidPilot** berwarna abu-abu / terkunci (*Restricted setting*), buka **Settings → Apps → DroidPilot → ikon titik tiga (⋮) di pojok kanan atas → Allow restricted settings** (*Izinkan pengaturan yang dibatasi*), lalu kembali ke menu Accessibility untuk mengaktifkannya.

### 3. Jalankan Perintah Pertama
Pilih salah satu **Quick Routines**, ketik perintah Anda di **Command Hub**, atau atur DroidPilot sebagai **Default Digital Assistant** lalu tahan tombol **Home / Power** dan ucapkan:
> *"Buka Settings, cek sisa penyimpanan internal, lalu laporkan hasilnya."*

---

<details>
<summary>Panduan Developer: Build Lokal & Deploy Cloudflare Worker Proxy</summary>

### Build & Unit Test Lokal
```bash
# Android debug APK & seluruh unit test
./gradlew assembleDebug testDebugUnitTest

# Typecheck Cloudflare Worker proxy
cd proxy && npm ci && npm run typecheck
```

### Deploy Proxy Sendiri (Gratis di Cloudflare Workers)
```bash
cd proxy
npm install
npx wrangler login
npx wrangler secret put GEMINI_API_KEY
npx wrangler secret put GROQ_API_KEY
npx wrangler deploy
```
Tambahkan URL Worker Anda ke `local.properties` di root proyek:
```properties
DEFAULT_PROXY_URL=https://droidpilot-proxy.<subdomain>.workers.dev
```

</details>
