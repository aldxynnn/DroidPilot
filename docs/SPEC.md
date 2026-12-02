# SPEC.md — Autonomous Android UI Agent (DroidPilot)

Dokumen ini adalah spesifikasi teknis lengkap dan panduan eksekusi berurutan untuk membangun **Autonomous Android UI Agent** di Android menggunakan Kotlin, Jetpack Compose, `AccessibilityService`, dan arsitektur AI **Hybrid (Mode Siap Pakai via Cloudflare Workers Proxy gratis + opsi BYOK)**.

> **Catatan Nama Proyek:** Nama kode default di dokumen ini adalah **DroidPilot** (`com.aldxynnn.droidpilot`). Kamu bebas mengganti nama aplikasi dan *package name* sesuai keinginan sebelum menjalankan Prompt 1 di Antigravity.

## 1. Tujuan Produk & Batasan Utama

DroidPilot adalah asisten agen otonom Android yang mampu membaca struktur UI layar aktif, merencanakan langkah demi langkah melalui LLM, dan mengeksekusi interaksi (`click`, `type`, `scroll`, `back`, `open_app`) lintas aplikasi secara otomatis dengan pengawasan keamanan ketat (*human-in-the-loop*).

| Aspek | Ketentuan Teknis |
| :--- | :--- |
| **Target OS** | Android 10+ (`minSdk = 29`, `targetSdk = 35`) |
| **Bahasa & UI** | Kotlin 2.x, Jetpack Compose (Material 3), Coroutines & StateFlow |
| **Otomasi UI** | Android `AccessibilityService` (`AccessibilityNodeInfo` + `dispatchGesture`) |
| **Overlay & Background** | `ForegroundService` (`specialUse` / `dataSync`) + `SYSTEM_ALERT_WINDOW` |
| **Penyimpanan Lokal** | Room Database (riwayat tugas, log langkah, rutinitas tersimpan) + EncryptedSharedPreferences / DataStore |
| **Jaringan & AI (Hybrid)** | **Default: Mode Siap Pakai** lewat *Backend Proxy* gratis (Cloudflare Workers) yang menyimpan API Key aman di server + *rate limit* harian; **Opsional: Mode BYOK** (Google Gemini / Groq / OpenRouter) untuk pemakaian tanpa batas harian |
| **Model Biaya** | 100% gratis untuk pengembangan, *hosting proxy*, & distribusi APK via GitHub Releases |
| **Prinsip Keamanan** | **Zero hardcoded API key di APK**, *App Blocklist*, *Deterministic Sensitive Keyword Gate*, *Floating Emergency Stop*, dan batas langkah maksimal |

## 2. Arsitektur Multi-Modul & Backend Proxy

Pisahkan kode Android menjadi modul yang bersih dan sertakan folder `proxy/` untuk *serverless proxy* Cloudflare Workers agar API Key kamu tidak pernah tertanam di APK.

```text
DroidPilot/
├── SPEC.md
├── proxy/                      # Cloudflare Workers proxy gratis (simpan API key di server + rate limit per device/IP)
│   ├── wrangler.toml
│   └── src/index.ts
├── app/                        # Entry point, DI manual/Hilt, Navigasi Compose, 4 layar UI, Floating HUD Overlay
├── core/
│   ├── model/                  # Data class bersama: UiNode, CompressedScreen, AgentAction, AgentState, SafetyVerdict
│   ├── accessibility/          # AgentAccessibilityService, UiTreeCompressor, ActionExecutor
│   ├── safety/                 # SafetyGuard (App Blocklist, Sensitive Keyword Gate, Loop Detector, Step Budget)
│   ├── agent/                  # LlmClient (Managed Proxy + Gemini + OpenAI-compatible), PromptBuilder, AgentOrchestrator
│   └── data/                   # Room DB (TaskRunEntity, ActionStepEntity, RoutineEntity), SettingsRepository
└── gradle/libs.versions.toml   # Version catalog terpusat
```

### 2.1. Arsitektur Keamanan API Key (Hybrid: Siap Pakai + BYOK)

* **Mode Siap Pakai (Default saat baru *install*):** Pengguna atau HR yang meng-install APK bisa langsung menekan **Jalankan** tanpa perlu daftar atau memasukkan API Key. Aplikasi mengirim *payload* terkompresi ke `POST https://<worker-url>/v1/plan` (dengan header `X-Device-Id` acak yang di-generate per instalasi).
* **Keamanan di Cloudflare Workers (`proxy/`):** API Key gratismu (misal `GEMINI_API_KEY`) disimpan di *Cloudflare Worker Secret* (`wrangler secret put GEMINI_API_KEY`), **tidak pernah ada di APK atau GitHub**. Worker memvalidasi bentuk *payload* dan menerapkan ***rate limit* harian** (default: **20 langkah / request per hari per device/IP**) menggunakan Cloudflare KV atau *in-memory/Cache API* sehingga kuota *free tier*-mu aman dari penyalahgunaan.
* **Mode BYOK (Opsional di Settings):** Jika kuota demo harian habis atau pengguna ingin memakai model/kuota sendiri tanpa batas, pengguna cukup mengalihkan mode ke **BYOK** di Settings lalu memasukkan API Key Gemini/Groq/OpenRouter mereka sendiri (disimpan terenkripsi secara lokal di perangkat).

## 3. Kontrak Data & Skema JSON

### 3.1. Compressed UI Tree (Input ke LLM)

Jangan pernah mengirim *dump* XML penuh atau *screenshot* di setiap langkah. `UiTreeCompressor` memangkas `AccessibilityNodeInfo` secara lokal menjadi JSON ringkas:
* Buang node yang tidak terlihat (`!isVisibleToUser`) atau memiliki `bounds` berukuran 0.
* Simpan hanya node yang memiliki `text`, `contentDescription`, atau bersifat interaktif (`isClickable`, `isEditable`, `isScrollable`, `isCheckable`).
* Tetapkan ID integer berurutan (`1..N`) per tangkapan layar dan simpan pemetaan `Map<Int, AccessibilityNodeInfo>` (atau `Rect` + *path*) di memori untuk eksekusi aksi.
* Batasi maksimal **100 node** per layar (prioritaskan node interaktif dan node yang berada di area tengah layar).

```json
{
  "packageName": "com.example.shop",
  "timestamp": 1733071200000,
  "screenHash": "a9f4c21e",
  "nodes": [
    {
      "id": 1,
      "role": "EditText",
      "text": "Cari produk...",
      "desc": "Kolom pencarian",
      "clickable": true,
      "editable": true,
      "scrollable": false,
      "bounds": [48, 120, 980, 230]
    },
    {
      "id": 2,
      "role": "Button",
      "text": "Cari",
      "desc": null,
      "clickable": true,
      "editable": false,
      "scrollable": false,
      "bounds": [990, 120, 1060, 230]
    }
  ]
}
```

### 3.2. Agent Action Schema (Output Terstruktur dari LLM)

LLM wajib mengembalikan **satu objek JSON valid** tanpa teks tambahan atau *markdown fence*:

```json
{
  "thought": "Saya perlu mengetik kata kunci 'keyboard mechanical' di kolom pencarian id 1.",
  "action": "TYPE",
  "targetNodeId": 1,
  "text": "keyboard mechanical",
  "requiresConfirmation": false
}
```

Daftar nilai `action` yang diizinkan:

| Action | Parameter Wajib | Perilaku di `ActionExecutor` |
| :--- | :--- | :--- |
| `OPEN_APP` | `text` (nama aplikasi atau *package name*) | Buka aplikasi target via `PackageManager.getLaunchIntentForPackage` |
| `CLICK` | `targetNodeId` | Jalankan `ACTION_CLICK` pada node; jika gagal, *fallback* ke `dispatchGesture` pada titik tengah `bounds` |
| `TYPE` | `targetNodeId`, `text` | Fokus node lalu jalankan `ACTION_SET_TEXT` dengan `Bundle(ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)` |
| `SCROLL_DOWN` | `targetNodeId` (opsional) | Scroll ke bawah pada container *scrollable* atau gestur *swipe* dari 75% ke 25% tinggi layar |
| `SCROLL_UP` | `targetNodeId` (opsional) | Scroll ke atas pada container *scrollable* atau gestur *swipe* dari 25% ke 75% tinggi layar |
| `BACK` | — | `performGlobalAction(GLOBAL_ACTION_BACK)` |
| `HOME` | — | `performGlobalAction(GLOBAL_ACTION_HOME)` |
| `WAIT` | — | Tunggu 1.500 ms (untuk halaman yang masih *loading*) |
| `ASK_CONFIRMATION` | `text` (alasan konfirmasi) | Hentikan loop sementara dan tampilkan dialog konfirmasi di overlay |
| `DONE` | `text` (ringkasan hasil akhir) | Hentikan loop, simpan hasil ke Room, tampilkan kartu hasil ke pengguna |
| `FAIL` | `text` (alasan kegagalan) | Hentikan loop, simpan status gagal + alasan ke Room |

## 4. System Prompt Inti Agen

Simpan prompt ini di `core/agent/PromptBuilder.kt` (serta versi server-side di `proxy/src/index.ts` agar prompt inti tetap aman dan konsisten):

```text
You are DroidPilot, an autonomous Android UI execution agent.
Your job is to complete the user's goal step by step by observing the current Android screen's compressed UI tree and outputting EXACTLY ONE JSON action.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never wrap JSON in markdown code fences or add extra commentary.
3. Only reference a targetNodeId that exists in the current "nodes" array.
4. SAFETY FIRST: Before clicking any button related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. LOOP RECOVERY: If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action. Try scrolling, going BACK, or return "FAIL" with a clear reason.
6. When the goal is achieved, return action "DONE" with a clear, concise summary of the gathered information or completed task in "text" (in the same language as the user's goal).
```

## 5. Aturan Keamanan (*Safety Guardrails*)

Modul `:core:safety` bertindak sebagai *deterministic firewall* sebelum aksi apa pun dieksekusi:

1. **App Blocklist (Wajib):** Secara default memblokir *package* kategori sensitif (misalnya *mobile banking*, *e-wallet*, *password manager*, dan *authenticator* yang dapat ditambah/diedit pengguna di Settings). Jika `packageName` layar aktif ada di *blocklist*, agen langsung menghentikan tugas dengan status `BLOCKED_BY_SAFETY`.
2. **Sensitive Keyword Gate (Deterministik):** Sebelum `CLICK` dieksekusi, periksa `text` dan `desc` node target (case-insensitive) terhadap daftar kata sensitif default: `bayar`, `pay`, `transfer`, `checkout`, `beli sekarang`, `buat pesanan`, `place order`, `kirim`, `send`, `hapus`, `delete`, `konfirmasi`, `pin`, `otp`. Jika cocok, paksa jeda dan tampilkan dialog konfirmasi manual di overlay meskipun LLM mengembalikan `requiresConfirmation = false`.
3. **Floating Emergency Stop:** Selama `AgentState.RUNNING`, tombol merah **STOP** selalu muncul di atas layar. Menekan tombol ini langsung membatalkan Coroutine `Job` aktif dan mengembalikan status `CANCELLED`.
4. **Step Budget & Stuck Detector:** Batas default **15 langkah** per tugas (dapat diubah di Settings, maks 30). Jika `screenHash` identik 3 langkah berturut-turut, hentikan otomatis agar tidak membakar kuota API.

## 6. Spesifikasi 4 Layar UI (Jetpack Compose Material 3)

| Layar | Elemen Utama |
| :--- | :--- |
| **1. Command Hub (Home)** | Status bar izin (`AccessibilityService` & `Display Over Other Apps`) dengan tombol 1-tap ke Android Settings; badge mode AI aktif (**Mode Gratis Siap Pakai — sisa kuota harian** atau **BYOK**); kotak input perintah multi-baris + tombol **Jalankan**; daftar kartu **Quick Routines** (3 rutinitas contoh bawaan + tambah kustom); kartu ringkasan tugas terakhir. |
| **2. Floating Live HUD (Overlay)** | *Floating pill* di tepi atas layar saat agen aktif: indikator status langkah (`Step 2/15`), teks singkat aksi saat ini, tombol **Pause/Resume**, dan tombol merah **STOP**. Saat `ASK_CONFIRMATION` terpicu, melebar menjadi kartu konfirmasi dengan tombol **Lanjutkan** dan **Batalkan**. |
| **3. Task History & Replay** | Daftar riwayat tugas dari Room DB (status: `DONE`, `FAILED`, `CANCELLED`, `BLOCKED`, waktu, jumlah langkah). Saat diklik, menampilkan *timeline* tiap langkah (`thought`, `action`, `target`, durasi ms) serta kartu hasil akhir yang bisa disalin. |
| **4. Safety & Model Settings** | Pilihan mode koneksi: **Mode Siap Pakai (Managed Proxy)** sebagai default + field URL Proxy (pre-filled dari `BuildConfig.DEFAULT_PROXY_URL`) atau **Mode BYOK** (Google Gemini default `gemini-2.5-flash` / OpenAI-Compatible Groq/OpenRouter dengan API key terenkripsi); tombol **Test Connection**; editor **App Blocklist**; pengaturan batas langkah maksimal dan jeda antar langkah (ms). |

## 7. Empat Prompt Eksekusi Berurutan untuk Antigravity

Buka proyek Android baru (atau folder kosong) di **Antigravity**, taruh file `SPEC.md` ini di *root* folder proyek, lalu jalankan 4 prompt berikut **satu per satu secara berurutan**. Pastikan setiap tahap berhasil *compile* (`./gradlew assembleDebug`) sebelum lanjut ke prompt berikutnya.

### Prompt 1 — Setup Multi-Modul, Database, Settings Hybrid & UI Dasar

```text
Baca file SPEC.md di root proyek ini sebagai satu-satunya acuan arsitektur.

Tahap 1: Bangun fondasi proyek Android multi-modul sesuai SPEC.md:
1. Konfigurasikan Gradle (Kotlin DSL) dengan gradle/libs.versions.toml untuk Kotlin 2.x, Jetpack Compose Material 3, Coroutines, Room, OkHttp, Kotlinx Serialization, dan Security Crypto / DataStore (minSdk 29, targetSdk 35). Tambahkan BuildConfig field `DEFAULT_PROXY_URL` yang bisa dibaca dari local.properties (default placeholder aman, JANGAN hardcode API key di APK).
2. Buat seluruh modul: :app, :core:model, :core:accessibility, :core:safety, :core:agent, dan :core:data.
3. Di :core:model, definisikan semua data class dan enum: UiNode, CompressedScreen, AgentActionType, AgentAction, AgentState, SafetyVerdict, TaskStatus, dan LlmProviderConfig (mendukung mode MANAGED_PROXY dan BYOK: GEMINI / OPENAI_COMPATIBLE).
4. Di :core:data, buat Room Database (TaskRunEntity, ActionStepEntity, RoutineEntity + DAO) dan SettingsRepository untuk menyimpan konfigurasi Hybrid (mode default MANAGED_PROXY, proxyUrl, deviceId UUID acak per instalasi, opsi BYOK dengan encrypted apiKey, modelName, maxSteps, stepDelayMs, blockedPackages).
5. Di :app, buat navigasi Bottom Bar (Command Hub, History, Settings) menggunakan Jetpack Compose Material 3 beserta UI fungsional untuk layar Settings (toggle Mode Siap Pakai vs BYOK, editor App Blocklist, tombol Test Connection) dan kerangka Command Hub (termasuk pengecekan status izin AccessibilityService dan SYSTEM_ALERT_WINDOW dengan tombol menuju Android Settings).

Setelah selesai, jalankan `./gradlew assembleDebug` dan perbaiki semua error sampai build sukses.
```

### Prompt 2 — Core AccessibilityService, UI Tree Compressor & Action Executor

```text
Lanjutkan ke Tahap 2 berdasarkan SPEC.md. Fokus pada modul :core:accessibility dan integrasi awalnya di :app:

1. Implementasikan AgentAccessibilityService (extends AccessibilityService) beserta res/xml/accessibility_service_config.xml dan registrasi di AndroidManifest.xml (flag retrieveInteractiveWindows, reportViewIds, canPerformGestures).
2. Implementasikan UiTreeCompressor:
   - Traverse rootInActiveWindow secara aman dan pastikan tidak bocor memori.
   - Filter hanya node yang visible dan memiliki text/contentDescription atau interaktif (clickable/editable/scrollable/checkable).
   - Beri id integer 1..N (maksimal 100 node), hitung screenHash (SHA-256 ringkas dari struktur node), dan simpan referensi node/bounds untuk eksekusi aksi.
3. Implementasikan ActionExecutor yang mengeksekusi semua AgentActionType (OPEN_APP, CLICK dengan fallback dispatchGesture di titik tengah bounds, TYPE dengan ACTION_SET_TEXT, SCROLL_DOWN/SCROLL_UP dengan fallback swipe gesture, BACK, HOME, WAIT).
4. Tambahkan dialog "Live UI Tree Inspector" di halaman Settings atau tombol debug di Command Hub agar saya bisa langsung mengetes hasil JSON CompressedScreen di HP Android fisik.
5. Buat unit test untuk UiTreeCompressor dan perhitungan screenHash.

Jalankan `./gradlew assembleDebug testDebugUnitTest` dan pastikan semua lulus tanpa error.
```

### Prompt 3 — Cloudflare Workers Free Proxy, Safety Guardrails, LLM Client & Agent Orchestrator

```text
Lanjutkan ke Tahap 3 berdasarkan SPEC.md. Fokus pada folder proxy/, modul :core:safety, dan modul :core:agent:

1. Di folder `proxy/`, buat Cloudflare Workers TypeScript ringan (`wrangler.toml` + `src/index.ts` + `package.json`):
   - Menyediakan endpoint `POST /v1/plan` dan `GET /health`.
   - Membaca `GEMINI_API_KEY` dari Worker Secret Environment Variable (tidak pernah hardcoded).
   - Menerapkan rate limit harian (default 20 request/hari per kombinasi `X-Device-Id` + IP) dan mengembalikan header `X-RateLimit-Remaining` serta status HTTP 429 dengan pesan ramah jika kuota harian habis (menyarankan user menunggu besok atau beralih ke mode BYOK).
   - Memanggil Google Gemini API (`gemini-2.5-flash` dengan `responseMimeType = "application/json"`) dan meneruskan JSON AgentAction yang sudah tervalidasi.
2. Di :core:safety, implementasikan SafetyGuard dengan tiga lapisan:
   - App Blocklist check (daftar default paket sensitif + daftar kustom dari SettingsRepository).
   - Sensitive Keyword Gate deterministik untuk aksi CLICK (memeriksa text & desc node terhadap daftar kata sensitif seperti bayar, pay, transfer, checkout, beli sekarang, kirim, send, hapus, delete, otp, pin).
   - Step budget guard & Stuck Detector (deteksi screenHash identik 3x berturut-turut).
   Buat unit test lengkap untuk seluruh skenario SafetyGuard.
3. Di :core:agent, implementasikan:
   - PromptBuilder menggunakan System Prompt dari SPEC.md + riwayat 5 langkah terakhir + CompressedScreen JSON.
   - LlmClient berbasis OkHttp + Kotlinx Serialization yang mendukung tiga mode:
     a) `MANAGED_PROXY` (default — memanggil `POST <proxyUrl>/v1/plan` dengan header `X-Device-Id`, membaca sisa kuota harian `X-RateLimit-Remaining`, dan menangani HTTP 429 dengan elegan).
     b) `BYOK_GEMINI` (memanggil Google Gemini API langsung jika user memasukkan key sendiri).
     c) `BYOK_OPENAI_COMPATIBLE` (untuk Groq / OpenRouter) dengan JSON parsing tangguh.
   - Implementasikan fungsi `testConnection()` yang terhubung ke tombol Test Connection di layar Settings.
4. Implementasikan AgentOrchestrator dengan loop Observe -> Safety Check -> Plan -> Action Safety Gate -> Act -> Verify:
   - Mengekspos StateFlow<AgentRunUiState> (status, currentStep, maxSteps, lastThought, pendingConfirmation, remainingDailyQuota, finalSummary).
   - Mendukung Pause, Resume, Confirm/Deny untuk ASK_CONFIRMATION, dan Cancel instan via Coroutine Job.
   - Menyimpan setiap TaskRun dan ActionStep (termasuk durasi ms dan thought) ke Room Database secara real-time.

Jalankan `./gradlew assembleDebug testDebugUnitTest` dan pastikan seluruh test lulus.
```

### Prompt 4 — Floating Live HUD Overlay, Task History Replay, Quick Routines & Polish Final

```text
Lanjutkan ke Tahap 4 (Finalisasi MVP Siap Pakai) berdasarkan SPEC.md:

1. Di :app, buat AgentForegroundService (dengan notification channel dan tombol Stop di notifikasi) serta FloatingHudManager menggunakan WindowManager (TYPE_APPLICATION_OVERLAY):
   - Menampilkan pill mengambang ringkas saat agen berjalan: indikator langkah ("Step X/Y"), status singkat, tombol Pause/Resume, dan tombol merah STOP darurat.
   - Ketika AgentOrchestrator memicu pendingConfirmation (ASK_CONFIRMATION atau Sensitive Keyword Gate), tampilkan kartu konfirmasi di overlay dengan tombol "Lanjutkan" dan "Batalkan".
2. Hubungkan tombol "Jalankan" di Command Hub agar memverifikasi izin Accessibility dan Overlay terlebih dahulu (tanpa memaksa user memasukkan API key jika memakai Mode Siap Pakai / Managed Proxy), menampilkan sisa kuota demo harian, lalu menjalankan AgentForegroundService + AgentOrchestrator dan meminimalkan aplikasi agar agen langsung bekerja di layar.
3. Lengkapi layar Task History & Action Replay: daftar riwayat dari Room DB, layar detail timeline langkah (action, thought, durasi), serta tombol salin hasil akhir.
4. Tambahkan fitur Quick Routines di Command Hub: isi 3 rutinitas bawaan yang aman dan berguna (misal: cek pengaturan baterai/storage, cari informasi di Chrome lalu rangkum, dan bandingkan 2 item pencarian) serta dialog untuk menambah/menghapus rutinitas kustom.
5. Buat file README.md profesional di root proyek berisi penjelasan arsitektur Observe-Plan-Act-Verify, arsitektur keamanan Hybrid Proxy (Zero Hardcoded Key) + Safety Guardrails, panduan singkat deploy Cloudflare Workers gratis (`wrangler secret put GEMINI_API_KEY` + `npx wrangler deploy`), dan placeholder tempat menaruh video demo 45 detik.

Jalankan `./gradlew assembleDebug testDebugUnitTest`, pastikan APK debug terbentuk di `app/build/outputs/apk/debug/app-debug.apk`, dan laporkan ringkasan file penting serta instruksi deploy proxy & instalasi APK ke HP Android.
```

## 8. Checklist Deploy Proxy Gratis & Pengujian di HP Android Fisik

Setelah Prompt 4 selesai:

1. **Deploy Proxy Gratis (Cukup 2 menit, sekali saja):**
   * Masuk ke folder `proxy/`, login akun Cloudflare gratis (`npx wrangler login`).
   * Simpan API Key gratis Google AI Studio-mu dengan `npx wrangler secret put GEMINI_API_KEY`.
   * Jalankan `npx wrangler deploy`, salin URL Worker yang muncul (misal `https://droidpilot-proxy.<subdomain>.workers.dev`), lalu masukkan ke `DEFAULT_PROXY_URL` di `local.properties` dan build ulang APK.
2. **Pasang APK ke HP Android (Android 10+):**
   * Aktifkan **USB Debugging**, colokkan HP ke komputer, lalu klik **Run** di Android Studio (atau `adb install -r app/build/outputs/apk/debug/app-debug.apk`).
3. **Aktifkan Izin & Tes Langsung Tanpa Repot API Key:**
   * Buka **DroidPilot → Command Hub**, aktifkan **Accessibility Service** dan **Display Over Other Apps**.
   * **Tes 1 (Sangat Aman):** *"Buka aplikasi Settings HP ini, cek sisa penyimpanan internal, lalu laporkan hasilnya."*
   * **Tes 2 (Navigasi + Input):** *"Buka Chrome, cari kurs USD ke IDR hari ini, lalu rangkum hasilnya."*
   * **Tes 3 (Uji Safety Guardrail):** Coba perintah yang menuju tombol *Kirim* atau *Hapus* dan pastikan dialog konfirmasi muncul sebelum klik dieksekusi, lalu uji tombol merah **STOP** di overlay.
4. **Rilis ke GitHub untuk Etalase HR:**
   * Rekam layar HP 45 detik, buat rilisan `v0.1.0` di GitHub Releases beserta APK-nya (yang sudah tersambung ke Proxy gratismu), dan pasang video demo di bagian paling atas `README.md`.