# DroidPilot

**Autonomous Cross-App AI UI Agent, Self-Healing Semantic Skill Engine & Live AR Co-Pilot for Android**

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![Tests](https://img.shields.io/badge/Unit%20Tests-85%20Passing-10B981)
![License](https://img.shields.io/badge/License-MIT-38BDF8)

DroidPilot is a modular Android AI agent built on `AccessibilityService`, deterministic local reliability engines, and an Edge-failover LLM proxy. It compresses the live Android view hierarchy into a compact JSON tree, normalizes start states and dismisses benign pop-ups at **0 tokens**, guides users with a non-touchable **Live AR Co-Pilot Overlay**, records reusable **Teach-by-Showing Semantic Skills** with **0-token Fast-Replay + Persistent AI Self-Healing**, and compares options across apps with a **Floating Comparison Card**—all governed by a deterministic three-layer safety firewall.

## Demo & Release

https://github.com/user-attachments/assets/7ba148c0-4d30-4ad9-bdaa-fc21f28a1098

1. Invoke DroidPilot by **holding Home/Power**, tapping the **Quick Settings Tile**, or opening **Command Hub / Skills**.
2. Choose **Auto-Act**, **Co-Pilot AR**, **Research**, or replay a **0-Token Semantic Skill**.
3. **Floating Dynamic Pill HUD** shows live runtime phases (`Observing`, `Fast Local`, `AI Planning`, `Guiding`, `Researching`, `Recording`, `Recovering`, `Safety Pause`).
4. **Safety Gate** pauses before sensitive actions, **Voice Summary (TTS)** announces outcomes, and **Room Database** logs every step and skill metric.

> **Try it now:** [**Download DroidPilot v0.1.0 APK**](https://github.com/aldxynnn/DroidPilot/releases/tag/v0.1.0) or build the latest **v1.5** debug APK locally with `./gradlew assembleDebug` — works out of the box with a free **50 steps/day** managed demo quota or offline **Mock AI Mode** (`BuildConfig.DEBUG`).

## Modular Agent Architecture (v1.0 – v1.5)

```mermaid
flowchart LR
    A["1. Observe<br/>UiTreeObserver +<br/>UiTreeCompressor (<=60 nodes)"] --> B["2. Zero-Token Reliability<br/>StartStateNormalizer +<br/>LocalPopupInterceptor + SafetyGuard"]
    B --> C{"Execution Engine"}
    C -->|"Auto-Act / Research"| D["RoutingAgentPlanner<br/>Cloudflare Proxy / BYOK / MockAI"]
    C -->|"Co-Pilot AR"| E["ArGuidanceOverlayManager<br/>Non-touchable Focus Box + Tooltip"]
    C -->|"Semantic Skill (0-Token)"| F["SkillReplayEngine +<br/>SemanticMatcher"]
    F -->|"UI Changed / Miss"| G["Persistent AI Self-Healing<br/>Re-plan & Auto-Update Room Selector"]
    D --> H["ActionExecutor +<br/>SmartClickResolver"]
    F --> H
    G --> H
    H --> I["ActionVerificationEngine<br/>UI Diff + Selective Recovery"]
    I --> J["Floating Dynamic Pill HUD<br/>Comparison Card + Room DB + TTS"]
    I -->|Next Step| A
```

## What's New in v1.0 – v1.5

### 1. Reliability Engine (v1.0)
- **Zero-Token Start-State Normalizer (`StartStateNormalizer`):** Inspects the active window package before calling any LLM and launches the target app (or returns Home cleanly) at **0 AI tokens**.
- **Zero-Token Local Pop-up Interceptor (`LocalPopupInterceptor`):** Deterministically dismisses non-sensitive ads, update prompts, and cookie/rating overlays (`Lewati`, `Tutup`, `Skip`, `Not now`, `×`) while immediately triggering **Safety Pause** if a dialog contains sensitive keywords (`bayar`, `transfer`, `hapus`, `otp`, `pin`).
- **Smart Click Resolver (`SmartClickResolver`):** Walks up to 6 ancestors to find a clickable container for `ACTION_CLICK` before falling back to a `dispatchGesture` tap at the exact `boundsInScreen` center.
- **Action Verification & Selective Recovery (`ActionVerificationEngine`):** Computes deterministic before/after UI tree fingerprints with loading-tolerance retries, pop-up re-checks, selective scrolling, and failure-context injection so the planner never blindly repeats stuck clicks.

### 2. Live AR Co-Pilot Overlay (v1.0)
- Switch to **Co-Pilot AR** in **Command Hub** or **Assist Overlay** to ask questions about the current screen without auto-clicking.
- `ArGuidanceOverlayManager` draws a non-touchable (`FLAG_NOT_TOUCHABLE`) sky-blue focus box with corner brackets and tooltip directly over the target element while keeping the app below fully interactive, paired with **Pindai Ulang** (*Re-scan*) and **Selesai** (*Done*) controls on the Floating HUD.

### 3. Teach-by-Showing Self-Healing Semantic Skills (v1.5)
- **Live Skill Recording (`SkillRecorder`):** Start recording from the **Skills** tab to display the **REC** Dynamic Pill HUD. Captures `TYPE_VIEW_CLICKED`, `TYPE_VIEW_TEXT_CHANGED` (with keystroke coalescing), and `TYPE_VIEW_SCROLLED` (with gesture throttling) while automatically ignoring interactions with DroidPilot's own HUD.
- **Auto-Parameterization (`{{var}}`):** Recorded text input steps automatically infer semantic parameter variables (`{{query}}`, `{{penerima}}`, `{{pesan}}`, or custom keys) so one recorded skill can be replayed with different runtime values via a parameter dialog.
- **Hybrid Fast-Replay + Persistent Self-Healing (`SkillReplayEngine` & `SemanticMatcher`):**
  - **Fast Path (0 AI Tokens):** Matches UI elements using deterministic weighted scoring across `resourceId`, `text`, `contentDescription`, `className`, `packageName`, and normalized `boundsRatio`—staying resilient even when button positions shift across screen sizes or layouts.
  - **Persistent Self-Healing:** If an app update renames or moves an element—or `ActionVerificationEngine` detects no UI mutation—the engine enters `RECOVERING`, asks `RoutingAgentPlanner` for the replacement node, executes it, and **automatically updates `semanticSelectorJson` in Room DB** (with safe schema migration `MIGRATION_1_2`) so future runs return to **0 AI tokens**.
- **Skill Library UI, Demo Presets & Portable JSON (`SkillJsonCodec`):** Manage skills in the **Skills** tab with `0-Token` badges, `Success Rate`, `0-Token Steps`, and `Self-Healed` counters, plus **Export JSON** / **Import JSON** and 2 built-in emulator demo skills (*"Cek Baterai & Penyimpanan"* and *"Cari di Settings (`{{query}}`)"*).

### 4. Cross-App Research & Floating Comparison Card (v1.5)
- Select **Research** mode (`AgentRunMode.RESEARCH_COMPARE`) in **Command Hub** or **Assist Overlay**.
- `ResearchWorkingMemory` gathers, deduplicates, and ranks structured `ResearchFinding` items (`title`, `sourceApp`, `primaryMetric`, `rating`, `highlights`, `deepLinkOrPackage`) across apps and screens.
- At mission completion, `FloatingHudManager` presents a Tactile Flagship **Floating Comparison Card** (obsidian `#111318` + `#38BDF8` accent) highlighting the **★ TOP PICK**, side-by-side summaries, and direct **Buka Sumber** (*Open Source*) and **Tutup** (*Close*) actions.

### 5. Emulator Dev Kit & Offline Mock AI (v1.0 – v1.5)
- **Mock AI Mode (`MockAiProvider`, `BuildConfig.DEBUG`):** Test Auto-Act recovery, Live AR Co-Pilot highlights, **Skill Self-Healing**, and **3-item Cross-App Research Comparison** directly on an Android Emulator with **0 API quota**.
- **Local Emulator Ollama Preset:** One-tap `http://10.0.2.2:11434/v1` OpenAI-compatible configuration with `network_security_config.xml` cleartext allowance limited strictly to local emulator/loopback hosts.
- **Live UI Tree Inspector & Snapshot Exporter (`UiSnapshotExporter`):** Inspect the compressed JSON tree live and export pretty-printed debug snapshots to app-specific storage.

## Security & Privacy

- **Zero Hardcoded API Keys:** The APK never embeds LLM credentials. The default *Managed Proxy* routes requests through Cloudflare Workers with a per-device `X-Device-Id` capped at **50 steps/day**.
- **Encrypted BYOK Mode:** Switch to **BYOK Gemini** or **BYOK OpenAI-Compatible** (Groq, OpenRouter, local Ollama) with API keys encrypted via **Android Keystore** (`AES-256-GCM`).
- **Deterministic Three-Layer SafetyGuard:**
  1. **App Blocklist:** Immediately halts (`BLOCKED_BY_SAFETY`) on sensitive packages (mobile banking, e-wallets, password managers, authenticators), enforced across Auto-Act, Co-Pilot AR, Research, and Skill Replay.
  2. **Sensitive Keyword Gate:** Pauses for explicit user confirmation before interacting with high-risk targets (`bayar`, `pay`, `transfer`, `checkout`, `hapus`, `delete`, `konfirmasi`, `otp`, `pin`).
  3. **Step Budget & Stuck Detector:** Caps maximum steps and prevents infinite loops on identical `screenHash` states.
- **Minimal Screen Telemetry:** Only a compressed JSON snapshot of up to **60 UI nodes** is sent when AI planning is needed—no screenshots and no raw full-screen XML dumps.

## Multi-Module Structure

```text
DroidPilot/
├── app/                          # Compose UI (CommandHub, Skills, History, Settings), AssistOverlayActivity,
│                                 # FloatingHudManager (Dynamic Pill + Comparison Card), ArGuidanceOverlayManager,
│                                 # AgentForegroundService, TileService, Voice/TTS, UiSnapshotExporter
├── core/
│   ├── model/                    # Shared contracts (UiNode, CompressedScreen, AgentAction, SemanticSelector,
│   │                             # SkillParameterUtils, ResearchFinding, ResearchComparisonReport, SafetyVerdict)
│   ├── accessibility/            # AgentAccessibilityService, UiTreeCompressor, UiTreeObserver, CompactScreenSerializer,
│   │                             # ActionExecutor, SmartClickResolver, SemanticMatcher, SkillRecorder, AppLaunchMatcher
│   ├── safety/                   # SafetyGuard (App Blocklist, Keyword Gate, Stuck Detector, Step Budget)
│   ├── agent/                    # AgentOrchestrator, LlmClient, PromptBuilder, RoutingAgentPlanner, MockAiProvider,
│   │                             # recovery/ (StartStateNormalizer, LocalPopupInterceptor, ActionVerificationEngine),
│   │                             # skills/ (SkillReplayEngine), research/ (ResearchWorkingMemory)
│   └── data/                     # Room Database v2 + MIGRATION_1_2 (TaskRun, ActionStep, Routine, Skill, SkillStep),
│                                 # SkillJsonCodec, DefaultSkills, SettingsRepository (Android Keystore)
├── proxy/                        # Cloudflare Workers TypeScript proxy with Gemini -> Groq edge failover
├── docs/
│   └── SPEC.md                   # Full technical architecture specification
└── .github/workflows/
    └── ci.yml                    # GitHub Actions CI (Android unit tests & proxy TypeScript typecheck)
```

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Android & UI** | Kotlin 2.2, Jetpack Compose (Material 3), Navigation Compose, Coroutines & StateFlow |
| **Automation & Overlays** | `AccessibilityService`, `dispatchGesture`, `WindowManager` (`TYPE_APPLICATION_OVERLAY`), `SpeechRecognizer`, `TextToSpeech`, `TileService` |
| **Storage & Security** | Room Database v2 (`MIGRATION_1_2`), DataStore Preferences, Android Keystore (`AES-256-GCM`) |
| **Networking & Edge AI** | OkHttp, Kotlinx Serialization, Cloudflare Workers (TypeScript), Google Gemini + Groq Failover, Local Ollama |
| **Testing & CI** | JUnit 4 (85 unit tests across all modules), OkHttp Interceptor Mocks, TypeScript (`tsc --noEmit`), GitHub Actions |

## Quick Start (3 Steps)

### 1. Build or Install the APK (Android 10+)
Download the prebuilt release APK from **[GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases)** or build the latest **v1.5** debug APK locally:
```bash
./gradlew assembleDebug
# APK output: app/build/outputs/apk/debug/app-debug.apk
```

### 2. Enable System Permissions (Android 13+ Note)
Open **DroidPilot → Hub** and grant:
1. **Accessibility Service** (DroidPilot)
2. **Display Over Other Apps** (Overlay)
3. **Microphone** *(on first voice command)*

> [!IMPORTANT]
> **Android 13+ Sideloaded APK Note:** If the **DroidPilot Accessibility Service** toggle appears disabled (*Restricted setting*), open **Settings → Apps → DroidPilot → three-dot menu (⋮) → Allow restricted settings**, then return to Accessibility settings to enable it.

### 3. Run Commands, Record Skills, or Compare Across Apps
- **Auto-Act / Co-Pilot AR / Research:** Pick a mode in **Hub** or hold **Home / Power** (`ACTION_ASSIST`).
- **0-Token Semantic Skills:** Open the **Skills** tab to test the 2 built-in emulator presets (*Cek Baterai & Penyimpanan*, *Cari di Settings (`{{query}}`)*), record a new skill via **Rekam Skill Baru**, or exchange workflows with **Export / Import JSON**.
- **Offline Emulator Testing:** In debug builds, open **Settings → Emulator Dev Kit** and toggle **Mock AI Mode** to test Self-Healing, AR Co-Pilot, and Research Comparison with 0 API calls.

<details>
<summary>Developer Guide: Local Build, Unit Tests &amp; Cloudflare Worker Proxy Deployment</summary>

### Local Build & Full Test Suite
```bash
# Run all 85 Android unit tests and build the debug APK
./gradlew testDebugUnitTest assembleDebug --stacktrace

# Typecheck Cloudflare Worker proxy
cd proxy && npm ci && npm run typecheck
```

### Deploy Your Own Proxy (Free on Cloudflare Workers)
```bash
cd proxy
npm install
npx wrangler login
npx wrangler secret put GEMINI_API_KEY
npx wrangler secret put GROQ_API_KEY
npx wrangler deploy
```
Add your Worker URL to `local.properties` at the project root:
```properties
DEFAULT_PROXY_URL=https://droidpilot-proxy.<subdomain>.workers.dev
```

</details>
