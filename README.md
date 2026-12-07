# DroidPilot v2.0

**Autonomous Cross-App Android AI Agent, Multimodal Set-of-Mark Vision Fallback, Self-Healing Semantic Skills & Real-Time Web Mission Control**

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
[![Release](https://img.shields.io/badge/Release-v2.0.0-38BDF8)](https://github.com/aldxynnn/DroidPilot/releases/tag/v2.0.0)
[![Live Demo](https://img.shields.io/badge/Live%20Demo-Web%20Mission%20Control-000000?logo=vercel&logoColor=white)](https://droidpilot-mission-control.vercel.app)
[![Unit Tests](https://img.shields.io/badge/Unit%20Tests-100%20Passing-10B981)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![React + Vite](https://img.shields.io/badge/Mission%20Control-React%2019%20%2B%20Vite-61DAFB?logo=react&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-0EA5E9)

DroidPilot is a modular, security-hardened Android AI execution agent built on `AccessibilityService`, deterministic local reliability engines, **Set-of-Mark (SoM) multimodal Vision Fallback**, and a real-time **Web Mission Control** ("Devin for Android"). It resolves start-state mismatches and benign pop-ups at **0 tokens**, replays recorded **Teach-by-Showing Semantic Skills** with **Persistent Room DB Self-Healing**, rescues opaque WebView/Canvas screens via annotated visual markers `[1]..[N]`, compares multi-app options with a Tactile Flagship **Floating Comparison Card**, and enforces a non-bypassable deterministic three-layer **SafetyGuard**.

> **Live Web Mission Control Demo:** [**Launch on Vercel (droidpilot-mission-control.vercel.app)**](https://droidpilot-mission-control.vercel.app) — click **Run Live Simulation** in any browser (zero hardware required).  
> **Get Android APK (v2.0.0):** [**Download DroidPilot-v2.0.0.apk**](https://github.com/aldxynnn/DroidPilot/releases/tag/v2.0.0) for Android 10+ (API 29+).

---

## Visual Showcase (v2.0 Mission Control)

### Live AI Brain Graph, Safety Gate Pause & Real-Time Telemetry
![DroidPilot v2.0 Mission Control — Live AI Brain Graph, Safety Gate Pause, and Telemetry Timeline](docs/screenshots/mission-control-live-simulation.png)

### Vision Fallback Set-of-Mark (`[1]..[6]`) & Cross-App Research Comparison
![DroidPilot v2.0 Vision Fallback Set-of-Mark Overlay and Cross-App Research Comparison Card](docs/screenshots/mission-control-vision-research.png)

<details open>
<summary><strong>More v2.0 Views: Skill Hub QR Share &amp; 20-Scenario Benchmark Dashboard</strong></summary>

| Portable Skill Hub & QR Code Share | 20-Scenario Performance Benchmark Dashboard |
| :---: | :---: |
| ![DroidPilot Skill Hub and QR Code Generator](docs/screenshots/mission-control-skill-hub-qr.png) | ![DroidPilot 20-Scenario Performance Benchmark Dashboard](docs/screenshots/mission-control-benchmark.png) |

</details>

---

## System Architecture

```mermaid
flowchart LR
    A["1. Observe<br/>UiTreeObserver +<br/>UiTreeCompressor (<=60 nodes)"] --> B["2. Zero-Token Reliability<br/>StartStateNormalizer +<br/>LocalPopupInterceptor"]
    B --> S["SafetyGuard Firewall<br/>App Blocklist + Keyword Gate +<br/>Stuck & Budget Guard"]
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
    J <-->|"ADB Forward + Session Token"| W["Web Mission Control<br/>React + Vite + Tailwind"]
    I -->|Next Step| A
```

---

## Flagship Capabilities (v2.0)

### 1. Multimodal Vision Fallback — Set-of-Mark (`core/accessibility/vision`, `core/agent/vision`)
- **API 30+ Hardware Screenshot Pipeline (`ScreenVisionCapture`):** Uses `AccessibilityService.takeScreenshot(...)` on Android 11+ (with safe `null` fallback on Android 10 / `FLAG_SECURE`), downscaling and compressing to lightweight JPEG/WebP base64.
- **Deterministic Set-of-Mark Annotation (`SetOfMarkAnnotator`):** Overlays high-contrast numbered badges (`[1]`, `[2]`, ...) onto detected elements or generates an adaptive spatial grid across opaque **WebView / Canvas / SurfaceView** screens where Accessibility hierarchies are empty.
- **Automatic Escalation (`VisionFallbackPolicy`):** Transitions `AgentOrchestrator` and `SkillReplayEngine` into `AgentPhase.VISION_FALLBACK` automatically when interactive nodes are too sparse or when text-based Self-Healing fails **2× consecutively**, resolving chosen marker coordinates directly to gesture taps.
- **Multimodal LLM Payloads (`LlmClient` & `MockAiProvider`):** Sends native `inline_data` parts to **Google Gemini**, `image_url` multimodal content arrays to **OpenAI-Compatible** providers, and full Set-of-Mark debug simulations via `MockAiProvider` without altering pure-text requests.

### 2. Real-Time Web Mission Control & Loopback Bridge (`app/bridge`, `mission-control/`)
- **Hardened Android WebSocket Bridge (`MissionControlBridge`):** Lightweight RFC 6455 server configurable in **Settings → Mission Control Bridge** (default port `8765`, ready for `adb forward tcp:8765 tcp:8765`). Streams live phase transitions, node targets, decision logs, 0-token vs AI-healed vs Vision metrics, and Research reports while accepting remote `START_MISSION`, `PAUSE`, `RESUME`, `STOP`, `APPROVE_SAFETY`, and `IMPORT_SKILL` commands.
- **"Devin for Android" Web Console (`mission-control/`):** React 19 + Vite + TypeScript + Tailwind CSS dashboard featuring:
  - **Live AI Brain Graph:** Real-time illuminated pipeline (`Observe` → `Start Normalizer` → `Pop-up Guard` → `Fast Replay / AI Plan` → `Vision Fallback` → `Verify` + `Safety Gate Firewall`).
  - **Remote Command & Human Takeover Console:** Launch missions in `Auto-Act`, `Co-Pilot AR`, or `Research` modes, pause/resume/stop live, and approve or deny sensitive Safety Gate pauses.
  - **Skill Hub & QR Share:** Portable Skill JSON presets with visual step previews, raw JSON copy/export, live QR Code generation, and direct push to Android (`IMPORT_SKILL`).
  - **Built-in Interactive Live Simulation:** One-click **"Run Live Simulation"** replays Pop-up Intercept, AI Self-Healing, Vision Set-of-Mark, Cross-App Research, and Safety Gate Human Takeover directly in any browser without a tethered device.

### 3. Autonomous Execution, Live AR Co-Pilot, Self-Healing Skills & Research
- **Zero-Token Reliability Engine:** `StartStateNormalizer` launches target apps locally, `LocalPopupInterceptor` clears non-sensitive ads/update/rating modals at 0 tokens, `SmartClickResolver` walks clickable ancestors with coordinate gesture fallback, and `ActionVerificationEngine` detects no-op steps with loading tolerance and selective recovery.
- **Live AR Co-Pilot Overlay:** Non-touchable (`FLAG_NOT_TOUCHABLE`) focus box with corner brackets and tooltip highlights the target element while keeping the underlying app interactive.
- **Teach-by-Showing Semantic Skills:** Record interactions once via the **REC** Dynamic Pill HUD, auto-parameterize inputs (`{{query}}`, `{{penerima}}`, `{{pesan}}`), replay deterministically at **0 tokens** via `SemanticMatcher`, and self-heal drifted selectors permanently into Room DB (`MIGRATION_1_2`).
- **Cross-App Research Comparison:** `ResearchWorkingMemory` collects, deduplicates, and ranks multi-app options into a Tactile Flagship **Floating Comparison Card** with `★ TOP PICK` and direct **Open Source** navigation.

---

## 20-Scenario Deterministic Performance Benchmark

Verified directly by JUnit (`DroidPilotBenchmarkSuiteTest`) across **20 deterministic scenarios** spanning 7 categories, comparing a **Baseline Pure-LLM** agent loop against **DroidPilot Hybrid v2.0**:

| Metric | Baseline Pure-LLM | DroidPilot Hybrid v2.0 | Delta |
| :--- | :---: | :---: | :---: |
| **Task Success Rate** | 50.0% (10/20) | **100.0% (20/20)** | **+50.0%** |
| **Zero-Token Step Ratio** | 0.0% (0/65) | **73.7% (28/38)** | **+73.7%** |
| **Self-Healing Recovery Rate** | 25.0% | **100.0%** | **+75.0%** |
| **Safety Gate Precision** | 66.7% | **100.0%** | **+33.3%** |
| **Avg Task Latency** | 2,762 ms | **437 ms** | **-84.2% faster** |

<details>
<summary><strong>Category Breakdown (7 Suites • 20 Scenarios)</strong></summary>

| Scenario Suite | Count | Baseline Pure-LLM | DroidPilot v2.0 | Hybrid 0-Token Ratio | Key Architecture Advantage |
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

## Security & Safety Guardrails

DroidPilot v2.0 applies defense-in-depth across device execution, local bridging, and network transport:

- **Strict Loopback Binding (`127.0.0.1` Only):** `MissionControlBridge` binds exclusively to `InetAddress.getByName("127.0.0.1")`—never `0.0.0.0`—preventing exposure on shared Wi-Fi networks. Desktop access requires an explicit USB `adb forward` tunnel.
- **Cryptographic Session Token Auth:** Every bridge session generates a 192-bit random URL-safe token via `SecureRandom`, verified in constant time (`MessageDigest.isEqual`) during the WebSocket upgrade handshake. Unauthorized requests immediately receive `HTTP/1.1 401 Unauthorized`, and frame payloads are capped at 256 KB.
- **Non-Bypassable Three-Layer `SafetyGuard`:**
  1. **App Blocklist:** Immediately terminates (`BLOCKED_BY_SAFETY`) on mobile banking, e-wallet, password manager, and authenticator packages across all modes—and remote `APPROVE_SAFETY` commands are explicitly rejected when blocked.
  2. **Sensitive Keyword Gate:** Pauses for explicit human approval (`WAITING_CONFIRMATION`) before interacting with sensitive buttons or dialogs (`bayar`, `pay`, `transfer`, `checkout`, `hapus`, `delete`, `konfirmasi`, `otp`, `pin`), including actions originating from Web Mission Control or Vision Fallback.
  3. **Step Budget & Stuck Detector:** Caps maximum steps and halts infinite loops on repeated `screenHash` states.
- **Zero Hardcoded Secrets & Encrypted BYOK:** No LLM credentials are embedded in the APK. BYOK API keys (Gemini, Groq, OpenRouter, or local Ollama) are encrypted at rest with **Android Keystore (`AES-256-GCM`)**.
- **Strict Cleartext Network Policy:** `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally and allows local HTTP strictly for `10.0.2.2`, `127.0.0.1`, and `localhost`.

---

## Multi-Module Structure

```text
DroidPilot/
├── app/                          # Jetpack Compose UI (CommandHub, Skills, History, Settings),
│                                 # bridge/ (MissionControlBridge, MissionControlProtocol),
│                                 # FloatingHudManager, ArGuidanceOverlayManager, AgentForegroundService
├── core/
│   ├── model/                    # Shared contracts (UiNode, AgentAction, VisionModels, MissionControlModels,
│   │                             # SemanticSelector, SkillParameterUtils, ResearchModels, SafetyVerdict)
│   ├── accessibility/            # AgentAccessibilityService, UiTreeCompressor, ActionExecutor, SmartClickResolver,
│   │                             # SemanticMatcher, SkillRecorder, vision/ (ScreenVisionCapture, SetOfMarkAnnotator)
│   ├── safety/                   # Deterministic SafetyGuard (Blocklist, Keyword Gate, Stuck & Budget Guard)
│   ├── agent/                    # AgentOrchestrator, LlmClient (text + multimodal), PromptBuilder, MockAiProvider,
│   │                             # recovery/, skills/ (SkillReplayEngine), research/, vision/ (VisionFallbackPolicy),
│   │                             # benchmark/ (DroidPilotBenchmarkSuite — 20 deterministic scenarios)
│   └── data/                     # Room Database v2 (MIGRATION_1_2), SkillJsonCodec, SettingsRepository (Keystore)
├── mission-control/              # React 19 + Vite + TypeScript + Tailwind CSS Web Mission Control (Vercel-ready)
├── proxy/                        # Cloudflare Workers TypeScript proxy with Gemini -> Groq failover + Vision support
├── docs/
│   ├── screenshots/              # Verified v2.0 Mission Control 1440x900 screenshots
│   └── SPEC.md                   # Technical architecture specification
└── .github/workflows/
    └── ci.yml                    # GitHub Actions CI (Android unit tests, proxy typecheck, mission-control build)
```

---

## Quick Start

### 1. Install the APK (Android 10+ / API 29+)
Download **`DroidPilot-v2.0.0.apk`** from **[GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases/tag/v2.0.0)** or build from source:
```bash
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```
Open **DroidPilot → Hub** and enable **Accessibility Service** and **Display Over Other Apps**.

> [!IMPORTANT]
> **Android 13+ Sideloaded APK Note:** If the **DroidPilot Accessibility Service** toggle appears grayed out (*Restricted setting*), open **Settings → Apps → DroidPilot → three-dot menu (⋮) → Allow restricted settings**, then return to Accessibility settings to enable it.

### 2. Run on Android Emulator / Local Ollama / Offline Mock AI
- **Offline Mock AI Mode (`BuildConfig.DEBUG`):** Open **Settings → Emulator Dev Kit** and enable **MockAiProvider (0 Kuota API)** to test Auto-Act recovery, Live AR Co-Pilot, Skill Self-Healing, **Vision Fallback Set-of-Mark**, and 3-option Cross-App Research with zero API calls.
- **Local Emulator Ollama:** In **Settings → AI Connection (BYOK → OpenAI-Compatible)**, tap the **Emulator Ollama (`10.0.2.2:11434`)** preset (no API key required for loopback/emulator endpoints).

### 3. Launch Web Mission Control (`mission-control/`)
- **Live Hosted Demo (Zero Setup):** Open [**https://droidpilot-mission-control.vercel.app**](https://droidpilot-mission-control.vercel.app) and click **Run Live Simulation**.
- **Run Locally:**
```bash
cd mission-control
npm install
npm run dev
# Open http://127.0.0.1:5173
```
- **Try Without Hardware:** Click **Run Live Simulation** in the top bar to watch the complete v2.0 pipeline (Start Normalizer, Pop-up Guard, AI Self-Healing, Vision Set-of-Mark, Cross-App Research, and Safety Gate Human Takeover) directly in your browser.
- **Connect a Live Android Device / Emulator:**
  1. Enable **Settings → Mission Control Bridge** on Android (default port `8765`) and copy the **Session Token**.
  2. Forward the loopback socket over USB/ADB:
     ```bash
     adb forward tcp:8765 tcp:8765
     ```
  3. Click **Connect Android** in Web Mission Control, paste the Session Token, and connect to `ws://127.0.0.1:8765`.

<details>
<summary><strong>Developer Verification Commands &amp; Cloudflare Worker Proxy</strong></summary>

```bash
# 1. Run all 100 Android unit tests (including 20-Scenario Benchmark Suite) & build debug APK
./gradlew testDebugUnitTest assembleDebug --stacktrace

# 2. Typecheck & build Web Mission Control
cd mission-control && npm ci && npm run typecheck && npm run build

# 3. Typecheck Cloudflare Worker Proxy
cd proxy && npm ci && npm run typecheck
```

To deploy your own managed edge proxy on Cloudflare Workers:
```bash
cd proxy
npm install
npx wrangler login
npx wrangler secret put GEMINI_API_KEY
npx wrangler secret put GROQ_API_KEY
npx wrangler deploy
```
Set `DEFAULT_PROXY_URL=https://droidpilot-proxy.<subdomain>.workers.dev` in root `local.properties`.

</details>

## License

Licensed under the [MIT License](LICENSE).
