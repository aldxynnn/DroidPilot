# DroidPilot — Autonomous Android UI Agent

Asisten agen UI otonom Android berbasis **Kotlin 2.x**, **Jetpack Compose (Material 3)**, **`AccessibilityService`**, dan arsitektur AI **Hybrid (Mode Gratis Siap Pakai via Cloudflare Workers Proxy + opsi BYOK)**.

DroidPilot membaca struktur hierarki UI layar aktif secara ringkas (*Compressed UI Tree*), merencanakan langkah berikutnya melalui LLM, melakukan validasi keamanan deterministik (*SafetyGuard*), lalu mengeksekusi aksi (`OPEN_APP`, `CLICK`, `TYPE`, `SCROLL_DOWN`, `SCROLL_UP`, `BACK`, `HOME`, `WAIT`) lintas aplikasi dengan pengawasan *human-in-the-loop* melalui **Floating Live HUD**.

---

## Demo Video (45 Detik)

> **[PLACEHOLDER VIDEO DEMO 45 DETIK]**
>
> Rekam layar HP Android selama ±45 detik yang menampilkan:
> 1. Pemilihan *Quick Routine* atau input perintah di **Command Hub** → tekan **Jalankan**.
> 2. **Floating Live HUD** mengendalikan aplikasi lain secara otonom (*Step X/Y*, Pause/Resume, Emergency **STOP**).
> 3. **Safety Guardrail** memicu kartu konfirmasi *Lanjutkan / Batalkan* sebelum aksi sensitif.
> 4. Hasil akhir tersimpan di **Task History & Action Replay**.
>
> Ganti blok ini dengan video GitHub (`https://github.com/<username>/DroidPilot/assets/...`) atau GIF + tautan APK di [GitHub Releases](../../releases).

---

## Arsitektur Observe–Plan–Act–Verify

Setiap tugas dijalankan oleh `AgentOrchestrator` (`:core:agent`) dalam loop terkontrol:

```mermaid
flowchart LR
    A["1. Observe\n(AccessibilityService +\nUiTreeCompressor)"] --> B["2. Safety Check\n(App Blocklist, Step Budget,\nStuck Detector)"]
    B --> C["3. Plan\n(LLM via Managed Proxy\natau BYOK)"]
    C --> D["4. Action Safety Gate\n(Sensitive Keyword Gate &\nASK_CONFIRMATION)"]
    D --> E["5. Act\n(ActionExecutor /\ndispatchGesture)"]
    E --> F["6. Verify & Persist\n(Room DB + Floating HUD\nStateFlow)"]
    F -->|Lanjut| A
```

1. **Observe:** `AgentAccessibilityService` menangkap `rootInActiveWindow`, lalu `UiTreeCompressor` memangkas node tak terlihat/kosong, membatasi maksimal **100 node** terpenting, menetapkan ID integer `1..N`, dan menghitung `screenHash` (SHA-256). Tidak ada XML penuh atau *screenshot* yang dikirim ke LLM.
2. **Safety Check:** `SafetyGuard` memeriksa `packageName` terhadap *App Blocklist*, memastikan langkah belum melampaui batas (`maxSteps`), dan mendeteksi *loop* jika `screenHash` identik 3 kali berturut-turut.
3. **Plan:** `PromptBuilder` mengirim *System Prompt*, riwayat 5 langkah terakhir, dan JSON *CompressedScreen* ke `LlmClient`. LLM mengembalikan tepat satu objek JSON `AgentAction`.
4. **Action Safety Gate:** Sebelum `CLICK` dijalankan, `SafetyGuard` memeriksa teks dan `contentDescription` node target terhadap kata kunci sensitif. Jika cocok (atau jika LLM mengembalikan `ASK_CONFIRMATION` / `requiresConfirmation = true`), loop dijeda dan kartu konfirmasi ditampilkan di **Floating Live HUD**.
5. **Act:** `ActionExecutor` menjalankan aksi pada node target (dengan *fallback* `dispatchGesture` pada titik tengah `bounds` bila diperlukan).
6. **Verify & Persist:** Setiap langkah (`thought`, `action`, target, status keamanan, dan durasi ms) disimpan secara *real-time* ke **Room Database** agar bisa ditinjau ulang di layar **Task History & Action Replay**.

---

## Arsitektur Keamanan Hybrid Proxy (Zero Hardcoded Key) & Safety Guardrails

### 1. Hybrid AI Connection (Zero Hardcoded API Key di APK)
- **Mode Siap Pakai (Default):** APK tidak pernah menyimpan API Key LLM. Aplikasi mengirim *payload* terkompresi ke `POST <proxyUrl>/v1/plan` dengan header `X-Device-Id` (UUID acak per instalasi).
- **Cloudflare Workers Proxy (`proxy/`):** API key (`GEMINI_API_KEY`) disimpan aman sebagai **Cloudflare Worker Secret** di server dan dibatasi oleh *rate limit* harian (default **20 langkah/hari** per kombinasi `X-Device-Id` + IP) dengan header `X-RateLimit-Remaining`.
- **Mode BYOK (Opsional di Settings):** Pengguna dapat beralih ke **BYOK Gemini** atau **BYOK OpenAI-Compatible** (Groq, OpenRouter, dll.) menggunakan API key pribadi yang disimpan terenkripsi di perangkat.

### 2. Empat Lapisan Safety Guardrails (`:core:safety`)
- **App Blocklist:** Memblokir aplikasi sensitif (mobile banking, e-wallet, password manager, authenticator) secara bawaan dan dapat dikustomisasi di Settings.
- **Deterministic Sensitive Keyword Gate:** Memaksa konfirmasi manual di overlay sebelum klik tombol yang mengandung kata seperti `bayar`, `pay`, `transfer`, `checkout`, `beli sekarang`, `buat pesanan`, `place order`, `kirim`, `send`, `hapus`, `delete`, `konfirmasi`, `pin`, `otp`.
- **Floating Emergency Stop:** Tombol merah **STOP** di Floating Live HUD (`TYPE_APPLICATION_OVERLAY`) dan di notifikasi `AgentForegroundService` langsung membatalkan Coroutine `Job` aktif.
- **Step Budget & Stuck Detector:** Batas langkah default **15 langkah** (maks 30) dan penghentian otomatis jika `screenHash` tidak berubah selama 3 langkah berturut-turut.

---

## Struktur Multi-Modul

```text
DroidPilot/
├── app/                   # UI Compose Material 3, Navigasi, AgentForegroundService, FloatingHudManager
├── core/
│   ├── model/             # Data class bersama (UiNode, CompressedScreen, AgentAction, AgentState, SafetyVerdict)
│   ├── accessibility/     # AgentAccessibilityService, UiTreeCompressor, ActionExecutor
│   ├── safety/            # SafetyGuard (App Blocklist, Keyword Gate, Stuck Detector, Step Budget)
│   ├── agent/             # LlmClient (Managed Proxy + BYOK), PromptBuilder, AgentOrchestrator
│   └── data/              # Room DB (TaskRunEntity, ActionStepEntity, RoutineEntity) & SettingsRepository
└── proxy/                 # Cloudflare Workers TypeScript proxy gratis (wrangler.toml + src/index.ts)
```

---

## Panduan Singkat Deploy Cloudflare Workers Gratis

1. Masuk ke folder `proxy/` dan pasang dependensi:
   ```bash
   cd proxy
   npm install
   ```
2. Login ke akun Cloudflare gratis:
   ```bash
   npx wrangler login
   ```
3. Simpan API Key Google AI Studio sebagai secret server-side (tidak pernah masuk ke Git/APK):
   ```bash
   npx wrangler secret put GEMINI_API_KEY
   ```
4. Deploy Worker:
   ```bash
   npx wrangler deploy
   ```
5. Salin URL Worker yang dihasilkan (misalnya `https://droidpilot-proxy.<subdomain>.workers.dev`), lalu tambahkan ke `local.properties` di root proyek:
   ```properties
   DEFAULT_PROXY_URL=https://droidpilot-proxy.<subdomain>.workers.dev
   ```

---

## Build, Unit Test & Instalasi APK ke HP Android

### Build & Jalankan Unit Test
```bash
./gradlew assembleDebug testDebugUnitTest
```
Di Windows PowerShell:
```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```
APK debug akan terbentuk di:
`app/build/outputs/apk/debug/app-debug.apk`

### Instalasi ke HP Android (Android 10+)
1. Aktifkan **USB Debugging** di HP Android dan sambungkan via USB.
2. Pasang APK melalui `adb`:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. Buka aplikasi **DroidPilot → Command Hub**, lalu aktifkan dua izin:
   - **Accessibility Service** (DroidPilot)
   - **Display Over Other Apps** (Overlay)
4. Pilih salah satu **Quick Routines** atau ketik perintah sendiri, lalu tekan **Jalankan**.
