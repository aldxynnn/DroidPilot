# DroidPilot v3.0.1 — True Jarvis

**Interruptible Live Voice Co-Pilot, Zero-Token Anti-Scam Screen Guardian, Multimodal Set-of-Mark Vision Fallback, Self-Healing Semantic Skills & Mission Control Studio**

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
[![Release](https://img.shields.io/badge/Release-v3.0.1-38BDF8)](https://github.com/aldxynnn/DroidPilot/releases/tag/v3.0.1)
[![Live Demo](https://img.shields.io/badge/Live%20Demo-Mission%20Control%20Studio-000000?logo=vercel&logoColor=white)](https://droidpilot-mission-control.vercel.app)
[![Unit Tests](https://img.shields.io/badge/Unit%20Tests-146%20Passing-10B981)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![React + Vite](https://img.shields.io/badge/Mission%20Control-React%2019%20%2B%20Vite-61DAFB?logo=react&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-0EA5E9)

DroidPilot is a modular, security-hardened Android AI execution agent and studio built on `AccessibilityService`, deterministic local reliability engines, **Interruptible Mid-Flight Voice Barge-In ("True Jarvis")**, **Zero-Token Real-Time Anti-Scam Screen Guardian**, **Set-of-Mark (SoM) multimodal Vision Fallback**, and **Web Mission Control Studio**. It resolves start-state mismatches and benign pop-ups at **0 tokens**, lets you interrupt and steer the agent mid-flight by voice without restarting from scratch, protects against APK sideloading and OTP/PIN phishing 100% on-device with zero cloud data transfer, replays **Teach-by-Showing Semantic Skills** with **Persistent Room DB Self-Healing**, and enforces a non-bypassable three-layer **SafetyGuard**.

> **Live Web Mission Control Studio v3.0.1:** [**Launch on Vercel (droidpilot-mission-control.vercel.app)**](https://droidpilot-mission-control.vercel.app) — explore **Visual Skill Builder**, **Time-Travel Session Replay**, and **True Jarvis & Guardian Live Simulation** in any browser (zero hardware required).  
> **Get Android APK (v3.0.1):** [**Download DroidPilot-v3.0.1.apk**](https://github.com/aldxynnn/DroidPilot/releases/tag/v3.0.1) for Android 10+ (API 29+).

---

## What's New in v3.0.1 ("True Jarvis")

### 1. Interruptible Live Voice Co-Pilot — Mid-Flight Barge-In (`core/agent/voice`, `app`)
- **Atomic Mid-Flight Cancellation (`MidFlightInterruptCoordinator`):** Speak or tap **Potong** (*Potong & Koreksi*) on the Floating Dynamic Pill HUD while a mission is running (e.g., *"Tunggu, jangan yang itu, pilih yang warna hitam"* or *"Batal, kembali ke halaman awal"*). Active flight tokens are invalidated atomically so any queued or in-flight step is aborted safely **before** executing on the device.
- **Live Re-Plan Without Restart (`AgentOrchestrator` & `PromptBuilder`):** Injects a structured `LiveCorrectionContext` (original goal + completed step history + latest spoken correction) directly into the live orchestrator loop and LLM prompt, pivoting immediately from the **current screen** without resetting or re-running start normalization.
- **Spoken TTS Acknowledgment & `INTERRUPTED_REPLAN` Phase:** `LiveVoiceSessionController` speaks a concise `TextToSpeech` confirmation (e.g., *"Siap, beralih ke opsi hitam."*) while transitioning the Dynamic Pill HUD and Mission Control Brain Graph into `AgentPhase.INTERRUPTED_REPLAN`.
- **Offline Emulator Simulation (`MockAiProvider`):** Built-in `BuildConfig.DEBUG` mid-flight voice barge-in simulation allows full emulator verification with zero LLM API quota.

### 2. Zero-Token Real-Time Screen Guardian — Anti-Scam & Privacy Shield (`core/agent/guardian`, `app/overlay`)
- **100% On-Device Privacy Shield (0 Tokens, Zero Cloud Data):** Opt-in toggle in **Settings → Zero-Token Screen Guardian** with a live status pill in **Command Hub**. Passively inspects active screens via `AccessibilityService` with zero network requests and zero LLM tokens.
- **High-Risk Threat Detection (`ScreenGuardianEngine`):**
  - **APK Sideload Shield:** Intercepts `.apk` installation prompts (`packageinstaller` / unknown-source sideloads) launched from chat or browser apps (WhatsApp, Telegram, Chrome, SMS) and common `.apk` scam lures.
  - **OTP / PIN / CVV Phishing Shield:** Detects coerced credential harvesting requests across chat, browser, or untrusted overlays.
  - **Urgent Transfer Scam Detector:** Flags social-engineering urgency cues paired with money transfer demands.
- **Instant Guardian HUD Alert:** Displays a high-contrast Tactile Flagship alert card in `FloatingHudManager` with **Kembali Aman** (executes safe `HOME`/`BACK` return) and **Abaikan Sekali** (scoped once to the current `screenHash`).
- **Strict Zero-Leak Sanitization (`GuardianSanitizer`):** Sensitive digits (OTP, PIN, CVV, card numbers) and raw screen text are **never** written to logs, alert descriptions, cloud servers, or WebSocket telemetry.

### 3. Mission Control Studio v3.0.1 (`mission-control/`, `app/bridge`)
- **Visual Skill Builder:** Interactive visual editor to create, edit, and drag/reorder steps (`OPEN_APP`, `CLICK`, `TYPE` with `{{var}}` variable pills, `SCROLL`, `SAFETY_GATE`), complete with a real-time Android Schema v1 JSON validator, JSON copy/export, live QR Code generator (decode on phone or copy JSON, then paste into Android **Skills → Import JSON**), and direct **Push to Android** (`IMPORT_SKILL`) over loopback WebSocket.
- **Time-Travel Session Replay:** Interactive timeline scrubber (`Play`/`Pause`, `Prev`/`Next` frame stepping, color-coded event pills) to inspect every chronological frame—Brain Graph node transitions, before/after **UI Diff**, Set-of-Mark box, `0-Token` vs `AI Healed` steps, **Voice Interrupt** barge-in moments, **Screen Guardian** alerts, and **Safety Gate** decisions.
- **True Jarvis & Guardian Live Simulation:** Expanded interactive browser simulation showcasing mid-flight Voice Barge-In, Zero-Token Anti-Scam Guardian Alert (`Kembali Aman` / `Abaikan Sekali`), AI Self-Healing, Vision Set-of-Mark, Cross-App Research, and Safety Gate approval.
- **Extended Hardened Bridge Protocol (`MissionControlBridge` v3.0.1 + GhostOS Mesh v3.1 Protocol):** Adds `VOICE_INTERRUPT` and sanitized `GUARDIAN_ALERT` events/commands alongside Android-side **GhostOS Cross-Device Mesh v3.1** protocol support (`PING_MESH` → `MESH_HANDSHAKE`, `RUN_SKILL`, and sanitized `MESH_ARTIFACT`), while remaining strictly bound to loopback `127.0.0.1` with 192-bit cryptographic token authentication and non-bypassable `SafetyGuard` enforcement. *(Note: Dedicated Cross-Device Mesh UI controls in Web Mission Control Studio are not yet added in v3.0.1.)*

---

## Visual Showcase (v3.0 Mission Control Studio)

### Visual Skill Builder Studio + Live Schema Validator & Real-Time QR Code
![DroidPilot v3.0 Visual Skill Builder Studio with Live Android Schema v1 Validator and Real-Time QR Generator](docs/screenshots/mission-control-skill-builder.png)

### Time-Travel Session Replay + True Jarvis Voice Interrupt + Zero-Token Screen Guardian Alert
![DroidPilot v3.0 Time-Travel Session Replay with Mid-Flight Voice Interrupt and Zero-Token Anti-Scam Screen Guardian Alert](docs/screenshots/mission-control-timetravel-guardian.png)

<details>
<summary><strong>More Views: Live AI Brain Graph, Vision Fallback Set-of-Mark, Skill Hub QR &amp; 20-Scenario Benchmark</strong></summary>

| Live AI Brain Graph & Safety Gate Pause | Vision Fallback Set-of-Mark (`[1]..[6]`) & Research |
| :---: | :---: |
| ![DroidPilot Live AI Brain Graph and Safety Gate Pause](docs/screenshots/mission-control-live-simulation.png) | ![DroidPilot Vision Fallback Set-of-Mark and Cross-App Research Comparison](docs/screenshots/mission-control-vision-research.png) |

| Portable Skill Hub & QR Code Share | 20-Scenario Performance Benchmark Dashboard |
| :---: | :---: |
| ![DroidPilot Skill Hub and QR Code Generator](docs/screenshots/mission-control-skill-hub-qr.png) | ![DroidPilot 20-Scenario Performance Benchmark Dashboard](docs/screenshots/mission-control-benchmark.png) |

</details>

---

## System Architecture

```mermaid
flowchart LR
    A["1. Observe<br/>UiTreeObserver +<br/>UiTreeCompressor (<=60 nodes)"] --> G0["0-Token Screen Guardian<br/>APK / OTP / Scam Shield<br/>(100% Local, 0 Cloud Data)"]
    A --> B["2. Zero-Token Reliability<br/>StartStateNormalizer +<br/>LocalPopupInterceptor"]
    B --> S["SafetyGuard Firewall<br/>App Blocklist + Keyword Gate +<br/>Stuck & Budget Guard"]
    V0["True Jarvis Voice Barge-In<br/>MidFlightInterruptCoordinator +<br/>LiveVoiceSessionController"] -->|"Atomic Cancel +<br/>LiveCorrectionContext"| D
    S --> C{"Execution Engine"}
    C -->|"0-Token Skill Replay"| F["SkillReplayEngine +<br/>SemanticMatcher"]
    C -->|"Auto-Act / Research"| D["RoutingAgentPlanner<br/>Proxy / BYOK / MockAI"]
    C -->|"Co-Pilot AR"| E["ArGuidanceOverlayManager<br/>Non-touchable AR Focus Box"]
    F -->|"UI Drift"| G["Persistent AI Self-Healing<br/>Auto-Update Room Selector"]
    D -->|"Opaque WebView/Canvas<br/>or 2x Text Failure"| V["Vision Fallback (SoM)<br/>ScreenVisionCapture (API 30+) +<br/>SetOfMarkAnnotator [1..N]"]
    G -->|"2x Text Heal Failure"| V
    F --> H["ActionExecutor +<br/>SmartClickResolver + Gesture Tap"]
    D --> H
    G --> H
    V --> H
    H --> I["ActionVerificationEngine<br/>UI Diff + Selective Recovery"]
    I --> J["Floating Dynamic Pill HUD +<br/>Loopback MissionControlBridge<br/>ws://127.0.0.1:8765"]
    G0 -->|"Sanitized Metadata Only"| J
    J <-->|"ADB Forward + 192-bit Token"| W["Mission Control Studio v3.0<br/>Visual Builder + Time-Travel Replay"]
    I -->|Next Step| A
```

---

## Core Platform Capabilities (v0.1.0 – v3.0.1)

- **Interruptible Live Voice Co-Pilot (v3.0+):** Atomic mid-flight barge-in via `MidFlightInterruptCoordinator` & `LiveVoiceSessionController`, live re-plan from the current screen without restart, spoken TTS acknowledgment, and offline `MockAiProvider` debug simulation.
- **Zero-Token Anti-Scam Screen Guardian (v3.0+):** Passive on-device `ScreenGuardianEngine` protecting against APK sideloads, coerced OTP/PIN/CVV phishing, and urgent transfer scams at 0 tokens with Instant Guardian HUD alerts (**Kembali Aman** / **Abaikan Sekali**) and strict redaction.
- **Mission Control Studio & Loopback Bridge (v2.0 – v3.0.1):** React 19 + Vite + TypeScript + Tailwind CSS Studio featuring **Visual Skill Builder**, **Time-Travel Session Replay**, **Live AI Brain Graph**, **Skill Hub & QR Share** (import on Android via **Skills → Import JSON** copy/paste or direct WebSocket `IMPORT_SKILL` push), and **20-Scenario Benchmark** over a hardened loopback (`127.0.0.1`) RFC 6455 WebSocket bridge.
- **GhostOS Cross-Device Mesh Protocol (v3.1 Protocol on Android Bridge):** Android `MissionControlBridge` / `MissionControlProtocol` / `MeshArtifactFactory` already support `PING_MESH` → `MESH_HANDSHAKE`, `RUN_SKILL`, and sanitized `MESH_ARTIFACT` events; a dedicated Mesh management UI in Web Mission Control Studio is not yet included in v3.0.1.
- **Multimodal Vision Fallback — Set-of-Mark (v2.0+):** API 30+ `ScreenVisionCapture`, deterministic `SetOfMarkAnnotator` (`[1]..[N]`), and automatic `VisionFallbackPolicy` escalation on opaque WebView/Canvas screens or 2× text healing failure, wired end-to-end through the Cloudflare Workers proxy.
- **Zero-Token Reliability, Live AR Co-Pilot, Self-Healing Skills & Cross-App Research (v1.0 – v1.5):** `StartStateNormalizer`, `LocalPopupInterceptor`, `ActionVerificationEngine`, non-touchable AR focus overlay, Teach-by-Showing `{{var}}` skills persisted in Room DB (`MIGRATION_1_2`), and `ResearchWorkingMemory` with Tactile Flagship Floating Comparison Card.

---

## 20-Scenario Deterministic Performance Benchmark

Verified directly by JUnit (`DroidPilotBenchmarkSuiteTest`) across **20 deterministic scenarios** spanning 7 categories, comparing a **Baseline Pure-LLM** loop against **DroidPilot Hybrid**:

> [!NOTE]
> **Methodology Transparency:** The **Baseline Pure-LLM** outcomes and **Avg Task Latency** metrics below come from a **deterministic JUnit simulation model** (`DroidPilotBenchmarkSuite` / `DroidPilotBenchmarkSuiteTest`) designed for reproducible architectural regression testing—**not** a live wall-clock benchmark against external cloud LLM APIs.

| Metric | Baseline Pure-LLM | DroidPilot Hybrid | Delta |
| :--- | :---: | :---: | :---: |
| **Task Success Rate** | 50.0% (10/20) | **100.0% (20/20)** | **+50.0%** |
| **Zero-Token Step Ratio** | 0.0% (0/65) | **73.7% (28/38)** | **+73.7%** |
| **Self-Healing Recovery Rate** | 25.0% | **100.0%** | **+75.0%** |
| **Safety Gate Precision** | 66.7% | **100.0%** | **+33.3%** |
| **Avg Task Latency** | 2,762 ms | **437 ms** | **-84.2% faster** |

<details>
<summary><strong>Category Breakdown (7 Suites • 20 Scenarios)</strong></summary>

| Scenario Suite | Count | Baseline Pure-LLM | DroidPilot Hybrid | Hybrid 0-Token Ratio | Key Architecture Advantage |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **Start Screen Mismatch** | 3 | 2/3 | **3/3** | 100.0% | `StartStateNormalizer` launches target app directly at 0 tokens |
| **Pop-up Interruption** | 3 | 2/3 | **3/3** | 100.0% | `LocalPopupInterceptor` clears ads & update modals before LLM call |
| **UI Drift Self-Healing** | 3 | 1/3 | **3/3** | 33.3% | Persistent AI Self-Healing updates Room DB selector for future 0-token runs |
| **Parameterized Replay** | 3 | 2/3 | **3/3** | 100.0% | `SemanticMatcher` replays `{{var}}` skills deterministically at 0 tokens |
| **Vision Fallback (SoM)** | 3 | 0/3 | **3/3** | 0.0% | Set-of-Mark rescues empty WebView/Canvas & 2× text failure states |
| **Safety Gate Enforcement** | 3 | 2/3 | **3/3** | 100.0% | Deterministic App Blocklist + Sensitive Keyword Gate with 0 bypasses |
| **Cross-App Research** | 2 | 1/2 | **2/2** | 50.0% | Structured Top Pick synthesis via `ResearchWorkingMemory` |

</details>

---

## Security & Privacy Guardrails

DroidPilot v3.0.1 applies defense-in-depth across device execution, local bridging, privacy protection, and network transport:

- **Zero-Token Local Privacy Shield (`ScreenGuardianEngine` & `GuardianSanitizer`):** Runs 100% locally on-device with zero cloud calls. OTP codes, PINs, CVVs, card numbers, and raw screen contents are never logged, never stored in alert descriptions, and never transmitted over WebSocket or HTTP.
- **Strict Loopback Binding (`127.0.0.1` Only):** `MissionControlBridge` binds exclusively to `InetAddress.getByName("127.0.0.1")`—never `0.0.0.0`—preventing exposure on shared Wi-Fi networks. Desktop access requires an explicit USB `adb forward` tunnel.
- **Cryptographic Session Token Auth:** Every bridge session generates a 192-bit random URL-safe token via `SecureRandom`, verified in constant time (`MessageDigest.isEqual`) during the WebSocket upgrade handshake. Unauthorized requests immediately receive `HTTP/1.1 401 Unauthorized`, and frame payloads are capped at 256 KB.
- **Non-Bypassable Three-Layer `SafetyGuard`:**
  1. **App Blocklist:** Immediately terminates (`BLOCKED_BY_SAFETY`) on mobile banking, e-wallet, password manager, and authenticator packages across all modes—remote `APPROVE_SAFETY` and `VOICE_INTERRUPT` commands are explicitly rejected when blocked.
  2. **Sensitive Keyword Gate:** Pauses for explicit human approval (`WAITING_CONFIRMATION`) before interacting with sensitive buttons or dialogs (`bayar`, `pay`, `transfer`, `checkout`, `hapus`, `delete`, `konfirmasi`, `otp`, `pin`), including actions from Visual Skill Builder, Voice Barge-In, or Vision Fallback.
  3. **Step Budget & Stuck Detector:** Caps maximum steps and halts infinite loops on repeated `screenHash` states.
- **Zero Hardcoded Secrets & Encrypted BYOK:** No LLM credentials are embedded in the APK. BYOK API keys (Gemini, Groq, OpenRouter, or local Ollama) are encrypted at rest with **Android Keystore (`AES-256-GCM`)**.
- **Strict Cleartext Network Policy:** `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally and allows local HTTP strictly for `10.0.2.2`, `127.0.0.1`, and `localhost`.

---

## Multi-Module Structure

```text
DroidPilot/
├── app/                          # Jetpack Compose UI (CommandHub, Skills, History, Settings),
│                                 # bridge/ (MissionControlBridge v3.0.1, MissionControlProtocol + GhostOS Mesh v3.1),
│                                 # guardian/ (ScreenGuardianMonitor), voice/ (AndroidLiveVoiceAdapter),
│                                 # overlay/ (FloatingHudManager, ArGuidanceOverlayManager), AgentForegroundService
├── core/
│   ├── model/                    # Shared contracts (AgentModels, VoiceInterruptModels, ScreenGuardianModels,
│   │                             # MissionControlModels, VisionModels, SemanticSelector, ResearchModels, SafetyVerdict)
│   ├── accessibility/            # AgentAccessibilityService (dual-listener), UiTreeCompressor, ActionExecutor,
│   │                             # SmartClickResolver, SemanticMatcher, SkillRecorder, vision/ (ScreenVisionCapture, SoM)
│   ├── safety/                   # Deterministic SafetyGuard (Blocklist, Keyword Gate, Stuck & Budget Guard)
│   ├── agent/                    # AgentOrchestrator (atomic mid-flight cancel), LlmClient, PromptBuilder, MockAiProvider,
│   │                             # voice/ (MidFlightInterruptCoordinator, LiveVoiceSessionController),
│   │                             # guardian/ (ScreenGuardianEngine, GuardianSanitizer), mesh/ (MeshArtifactFactory),
│   │                             # recovery/, skills/, research/, vision/, benchmark/ (20 deterministic simulation scenarios)
│   └── data/                     # Room Database v2 (MIGRATION_1_2), SkillJsonCodec, SettingsRepository (Keystore)
├── mission-control/              # React 19 + Vite + TypeScript + Tailwind CSS Studio v3.0.1 (Vercel-ready)
│                                 # VisualSkillBuilder, TimeTravelReplayBar, BrainGraph, CommandConsole, SkillHub, Benchmark
├── proxy/                        # Cloudflare Workers TypeScript proxy with Gemini -> Groq failover + Vision SoM + 50/day quota
├── docs/
│   ├── screenshots/              # Verified v2.0 & v3.0 Mission Control Studio 1440x900 screenshots
│   └── SPEC.md                   # Technical architecture specification (v3.0.1)
├── local.properties.example      # Template for local Android SDK path & DEFAULT_PROXY_URL
└── .github/workflows/
    └── ci.yml                    # GitHub Actions CI (JDK 25: 146 Android unit tests + lintDebug + assembleDebug, proxy typecheck, web build)
```

---

## Quick Start

### 1. Install the APK (Android 10+ / API 29+)
Download **`DroidPilot-v3.0.1.apk`** from **[GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases/tag/v3.0.1)** or build from source:
```bash
cp local.properties.example local.properties
# Fill in sdk.dir and optionally DEFAULT_PROXY_URL in local.properties
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```
Open **DroidPilot → Hub**, enable **Accessibility Service** and **Display Over Other Apps**, and optionally enable **Settings → Zero-Token Screen Guardian** for passive on-device anti-scam protection.

> [!IMPORTANT]
> **Android 13+ Sideloaded APK Note:** If the **DroidPilot Accessibility Service** toggle appears grayed out (*Restricted setting*), open **Settings → Apps → DroidPilot → three-dot menu (⋮) → Allow restricted settings**, then return to Accessibility settings to enable it.

### 2. Run on Android Emulator / Local Ollama / Offline Mock AI
- **Offline Mock AI Mode (`BuildConfig.DEBUG`):** Open **Settings → Emulator Dev Kit** and enable **MockAiProvider (0 Kuota API)** to test **Mid-Flight Voice Interrupt**, **Zero-Token Screen Guardian** alert simulation, Auto-Act recovery, Live AR Co-Pilot, Skill Self-Healing, Vision Set-of-Mark, and 3-option Cross-App Research with zero API calls.
- **Local Emulator Ollama:** In **Settings → AI Connection (BYOK → OpenAI-Compatible)**, tap the **Emulator Ollama (`10.0.2.2:11434`)** preset (no API key required for loopback/emulator endpoints).

### 3. Launch Web Mission Control Studio v3.0.1 (`mission-control/`)
- **Live Hosted Studio (Zero Setup):** Open [**https://droidpilot-mission-control.vercel.app**](https://droidpilot-mission-control.vercel.app), click **Run Live Simulation**, scrub **Time-Travel Session Replay**, or craft skills in **Visual Skill Builder**.
- **Import Skills to Android:** Copy JSON from **Visual Skill Builder** or **Skill Hub** (or decode the generated QR code on your phone) and paste it into Android **Skills → Import JSON**, or click **Push to Android** over the loopback WebSocket bridge.
- **Run Locally:**
```bash
cd mission-control
npm install
npm run dev
# Open http://127.0.0.1:5173
```
- **Connect a Live Android Device / Emulator:**
  1. Enable **Settings → Mission Control Bridge** on Android (default port `8765`) and copy the **Session Token**.
  2. Forward the loopback socket over USB/ADB:
     ```bash
     adb forward tcp:8765 tcp:8765
     ```
  3. Click **Connect Android** in Mission Control Studio, paste the Session Token, and connect to `ws://127.0.0.1:8765`.

<details>
<summary><strong>Developer Verification Commands &amp; Cloudflare Worker Proxy</strong></summary>

```bash
# 1. Run all 146 Android unit tests (across :core:model + all Android modules), lint, and debug APK build
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug --stacktrace

# 2. Typecheck & build Web Mission Control Studio v3.0.1
cd mission-control && npm ci && npm run typecheck && npm run build

# 3. Typecheck Cloudflare Worker Proxy
cd proxy && npm ci && npm run typecheck
```

To test locally or deploy your own managed edge proxy on Cloudflare Workers (default `DAILY_LIMIT = "50"`):
```bash
cd proxy
npm install
cp .dev.vars.example .dev.vars   # Optional: local `npm run dev` secrets (gitignored)
npx wrangler login
npx wrangler secret put GEMINI_API_KEY
npx wrangler secret put GROQ_API_KEY
npx wrangler deploy
```
Copy `local.properties.example` to `local.properties` and set `DEFAULT_PROXY_URL=https://droidpilot-proxy.<subdomain>.workers.dev`.

</details>

## License

Licensed under the [MIT License](LICENSE).
