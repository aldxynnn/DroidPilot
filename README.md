# DroidPilot

**Autonomous Cross-App AI UI Agent for Android**

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-38BDF8)

[](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)





DroidPilot is an autonomous Android UI agent powered by `AccessibilityService` and an Edge-failover LLM proxy. It compresses the active screen hierarchy into a lightweight JSON tree, plans multi-step actions, enforces deterministic safety guardrails, and executes tasks hands-free across apps with human-in-the-loop oversight.

## 52-Second Demo & Release v0.1.0

https://github.com/user-attachments/assets/7ba148c0-4d30-4ad9-bdaa-fc21f28a1098

1. Invoke DroidPilot by **holding Home/Power** and speaking a command.
2. **Floating Live HUD** executes cross-app UI actions autonomously.
3. **Safety Gate** pauses and requests manual confirmation before sensitive actions.
4. **Voice Summary (TTS)** reads the final outcome aloud and logs every step in **Task History**.

> **Try it now:** [**Download DroidPilot v0.1.0 APK**](https://github.com/aldxynnn/DroidPilot/releases/tag/v0.1.0) — works out of the box with a free **50 steps/day** managed demo quota (no API key setup required).

## Agent Loop Architecture (`Observe → Plan → Act → Verify`)

```mermaid
flowchart LR
    A["1. Observe<br/>AccessibilityService +<br/>UiTreeCompressor (max 60 nodes)"] --> B["2. Safety Check<br/>App Blocklist, Step Budget,<br/>Stuck Detector"]
    B --> C["3. Plan<br/>Cloudflare Edge Proxy<br/>(Gemini → Groq Failover) / BYOK"]
    C --> D["4. Safety Gate<br/>Sensitive Keyword Gate &<br/>ASK_CONFIRMATION"]
    D --> E["5. Act<br/>ActionExecutor /<br/>dispatchGesture"]
    E --> F["6. Verify & Persist<br/>Room DB + Floating HUD<br/>+ Voice Summary TTS"]
    F -->|Next Step| A
```

## Key Features

- **Hold Home / Power Assistant (`ACTION_ASSIST`):** Set DroidPilot as the *Default Digital Assistant* to summon a glassmorphic voice sheet from any screen.
- **Voice Command & Voice Summary (`SpeechRecognizer` + `TTS`):** Supports voice commands in **Indonesian (`id-ID`)** and **English (`en-US`)**, with automatic spoken summaries upon task completion (`DONE`).
- **Floating Live HUD (`TYPE_APPLICATION_OVERLAY`):** Track live step progress (*Step X/Y*), pause/resume execution, approve sensitive actions, or hit the red **STOP** button anytime.
- **Quick Settings Tile (`DroidPilotTileService`):** One-tap launch directly from the Android Quick Settings shade.
- **Safety Guardrails & Action Replay:** Every step, model rationale (`thought`), target node, and latency is persisted in **Room Database** for auditability in **Task History**.

## Security & Privacy

- **Zero Hardcoded API Keys:** The APK never embeds LLM credentials. The default *Managed Proxy* mode routes requests through Cloudflare Workers with a random per-device `X-Device-Id` capped at **50 steps/day**.
- **Encrypted BYOK Mode:** Users can switch to **BYOK Gemini** or **BYOK OpenAI-Compatible** (Groq, OpenRouter, etc.) with API keys encrypted via **Android Keystore** (`AES-256-GCM`).
- **App Blocklist:** Immediately halts execution (`BLOCKED_BY_SAFETY`) whenever a sensitive foreground app is detected (mobile banking, e-wallets, password managers, authenticators).
- **Sensitive Keyword Gate:** Pauses and opens a manual confirmation prompt on the Floating HUD before interacting with high-risk targets (`bayar`, `pay`, `transfer`, `checkout`, `hapus`, `delete`, `konfirmasi`, `otp`, `pin`).
- **Minimal Screen Telemetry:** Only a compressed JSON snapshot of up to **60 UI nodes** is sent to the LLM—no screenshots and no raw full-screen XML dumps.

## Multi-Module Structure

```text
DroidPilot/
├── app/                  # Jetpack Compose UI, AssistOverlayActivity, FloatingHudManager, TileService, Voice/TTS
├── core/
│   ├── model/            # Shared data contracts (UiNode, CompressedScreen, AgentAction, SafetyVerdict)
│   ├── accessibility/    # AgentAccessibilityService, UiTreeCompressor, ActionExecutor, AppLaunchMatcher
│   ├── safety/           # SafetyGuard (App Blocklist, Keyword Gate, Stuck Detector, Step Budget)
│   ├── agent/            # AgentOrchestrator, LlmClient (Proxy + BYOK + 400/429/503 recovery), PromptBuilder
│   └── data/             # Room Database (TaskRun, ActionStep, Routine) & SettingsRepository (Keystore)
├── proxy/                # Cloudflare Workers TypeScript proxy with Gemini → Groq edge failover
├── docs/
│   └── SPEC.md           # Full technical architecture specification
└── .github/workflows/
    └── ci.yml            # GitHub Actions CI (Android unit tests & proxy TypeScript typecheck)
```

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Android & UI** | Kotlin 2.2, Jetpack Compose (Material 3), Navigation Compose, Coroutines & StateFlow |
| **Automation & Voice** | `AccessibilityService`, `dispatchGesture`, `SpeechRecognizer`, `TextToSpeech`, `TileService` |
| **Storage & Security** | Room Database, DataStore Preferences, Android Keystore (`AES-256-GCM`) |
| **Networking & Edge AI** | OkHttp, Kotlinx Serialization, Cloudflare Workers (TypeScript), Google Gemini + Groq Failover |
| **Testing & CI** | JUnit 4, OkHttp Interceptor Mocks, TypeScript (`tsc --noEmit`), GitHub Actions |

## Quick Start (3 Steps)

### 1. Install the APK (Android 10+)
Download the prebuilt APK from **[GitHub Releases v0.1.0](https://github.com/aldxynnn/DroidPilot/releases/tag/v0.1.0)** (or build locally with `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`) and install it on your Android device.

### 2. Enable System Permissions (Android 13+ Note)
Open **DroidPilot → Command Hub** and grant:
1. **Accessibility Service** (DroidPilot)
2. **Display Over Other Apps** (Overlay)
3. **Microphone** *(on first voice command)*

> [!IMPORTANT]
> **Android 13+ Sideloaded APK Note:** If the **DroidPilot Accessibility Service** toggle appears disabled (*Restricted setting*), open **Settings → Apps → DroidPilot → three-dot menu (⋮) → Allow restricted settings**, then return to Accessibility settings to enable it.

### 3. Run Your First Command
Pick one of the **Quick Routines**, type a prompt in **Command Hub**, or set DroidPilot as your **Default Digital Assistant**, hold **Home / Power**, and say:
> *"Open Settings, check remaining internal storage, and report back."*

&lt;details&gt;
&lt;summary&gt;Developer Guide: Local Build &amp; Cloudflare Worker Proxy Deployment&lt;/summary&gt;

### Local Build & Unit Tests
```bash
# Android debug APK & full unit test suite
./gradlew assembleDebug testDebugUnitTest

# Cloudflare Worker proxy typecheck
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

&lt;/details&gt;
