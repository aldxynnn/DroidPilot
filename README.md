# DroidPilot 1.0.0

**Focused Android UI Automation Agent with Observe–Plan–Act–Verify Loop, 3-Layer SafetyGuard, Self-Healing Semantic Skills, Set-of-Mark Vision Fallback, and Read-Only Loopback Debug Bridge**

![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)
![React + Vite](https://img.shields.io/badge/Debug%20Console-React%2019%20%2B%20Vite-61DAFB?logo=react&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-0EA5E9)

DroidPilot is a modular Android agent built on `AccessibilityService` with deterministic local reliability helpers, explicit safety enforcement, Room-backed self-healing skills, and an optional multimodal Set-of-Mark (SoM) vision fallback for opaque WebView/Canvas screens.

---

## Core Architecture

```mermaid
flowchart LR
    A["Observe<br/>UiTreeCompressor (<= 60 nodes)"] --> B["Local Reliability<br/>StartStateNormalizer +<br/>LocalPopupInterceptor"]
    B --> S["SafetyGuard<br/>Blocklist • Keyword Gate •<br/>Step Budget & Stuck Detector"]
    S --> C{"Planner / Replay"}
    C -->|"Room DB Skill"| F["SkillReplayEngine +<br/>SemanticMatcher"]
    C -->|"LLM Planning"| D["RoutingAgentPlanner<br/>Proxy / BYOK / MockAI"]
    F -->|"UI Drift"| D
    D -->|"Opaque WebView/Canvas<br/>or 2x text failure"| V["Vision Fallback (SoM)<br/>API 30+ Screenshot + [1..N]"]
    F --> H["ActionExecutor +<br/>SmartClickResolver"]
    D --> H
    V --> H
    H --> I["ActionVerificationEngine<br/>screenHash diff"]
    I --> J["FloatingHudManager +<br/>Read-Only Debug Bridge<br/>127.0.0.1:8765"]
    I -->|Next Step| A
```

---

## Key Features

1. **Observe–Plan–Act–Verify Loop (`:core:accessibility`, `:core:agent`)**
   - `AgentAccessibilityService` captures compressed UI trees via `UiTreeCompressor` (`<= 60` nodes, bounded traversal, SHA-256 `screenHash`).
   - `StartStateNormalizer` launches target apps or returns home deterministically before calling an LLM.
   - `LocalPopupInterceptor` dismisses benign promo/rating/update modals locally while escalating destructive modals to `SafetyGuard`.
   - `ActionExecutor` + `SmartClickResolver` perform accessibility node actions with gesture fallback, verified by `ActionVerificationEngine`.

2. **3-Layer Deterministic `SafetyGuard` (`:core:safety`) & Keystore BYOK (`:core:data`)**
   - **App Blocklist:** Immediately halts execution (`BLOCKED_BY_SAFETY`) on banking, e-wallet, password manager, authenticator, or user-defined packages.
   - **Sensitive Keyword Gate:** Pauses execution (`WAITING_CONFIRMATION`) until explicit on-device user confirmation before tapping sensitive labels (payment, transfer, delete, OTP, PIN, etc.).
   - **Step Budget & Stuck Detector:** Enforces configurable step limits (default 15 steps) and halts when `screenHash` repeats 3 consecutive times.
   - **Android Keystore AES-256-GCM:** Encrypts user-supplied BYOK API keys at rest via `AndroidKeystoreCipher`.

3. **Semantic Skill Recorder & Deterministic Replay (`:core:accessibility`, `:core:agent`, `:core:data`)**
   - Records multi-signal selectors (`packageName`, `resourceId`, `text`, `contentDescription`, `className`, `boundsRatio`) with optional `{{var}}` parameterization.
   - Stores skills and run metrics in Room DB v2 (`MIGRATION_1_2`).
   - Replays deterministically at runtime and falls back to AI self-healing when a selector drifts, updating the stored selector in Room DB for subsequent replays.
   - Supports JSON Schema v1 export/import (`Skills → Import JSON`).

4. **Set-of-Mark (SoM) Vision Fallback (API 30+)**
   - Escalates automatically on opaque WebView/Canvas screens or after repeated text-healing failures.
   - Captures a screenshot via `ScreenVisionCapture`, annotates candidate regions `[1]..[N]` with `SetOfMarkAnnotator`, and routes to multimodal planning.

5. **Simple Voice-to-Text Input (`VoiceInputController`)**
   - Optional speech-to-text dictation in the command composer and `AssistOverlayActivity` (Indonesian `id-ID` / English `en-US`).

6. **Read-Only Loopback WebSocket Debug Bridge (`app/bridge`, `mission-control/`)**
   - Strictly binds to `127.0.0.1` (accessed via `adb forward tcp:8765 tcp:8765`) with 192-bit session token auth (constant-time check; HTTP 401 on invalid token).
   - **Read-only scope:** streams `STATE_UPDATE` (including Safety Gate status), `STEP_LOG`, and `UI_TREE_SNAPSHOT` (`CompressedScreen`), and accepts only `PING` and `GET_UI_SNAPSHOT`. Mutating or approval commands are rejected.
   - Accompanied by a lightweight React 19 + Vite debug console in `mission-control/`.

---

## Module Structure

```text
DroidPilot/
├── app/                   # Jetpack Compose UI, DI (AppContainer), AgentForegroundService,
│                          # AssistOverlayActivity, FloatingHudManager, read-only Debug Bridge
├── core/
│   ├── model/             # Pure Kotlin contracts (UI tree, actions, config, telemetry, skills)
│   ├── accessibility/     # AgentAccessibilityService, UiTreeCompressor, ActionExecutor,
│   │                      # SmartClickResolver, SemanticMatcher, SkillRecorder, Vision SoM
│   ├── safety/            # 3-layer deterministic SafetyGuard
│   ├── agent/             # AgentOrchestrator, LlmClient, PromptBuilder, MockAiProvider,
│   │                      # StartStateNormalizer, LocalPopupInterceptor, ActionVerificationEngine,
│   │                      # SkillReplayEngine, VisionFallbackPolicy
│   └── data/              # Room DB v2 (MIGRATION_1_2), SkillJsonCodec, SettingsRepository,
│                          # AndroidKeystoreCipher (AES-256-GCM)
├── mission-control/       # Read-only Web Debug Console (React 19 + Vite + TypeScript + Tailwind v4)
├── proxy/                 # Optional Cloudflare Workers proxy (GET /health, POST /v1/plan)
└── docs/SPEC.md           # Technical architecture specification
```

---

## Verification Commands

```bash
# Android unit tests, lint, and debug APK
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug

# Web Debug Console typecheck & production build
cd mission-control && npm run typecheck && npm run build

# Cloudflare Workers proxy typecheck
cd proxy && npm run typecheck
```

`DroidPilotBenchmarkSuiteTest` in `:core:agent` is a deterministic JUnit regression suite covering 18 scenarios across 6 core subsystems (start screen normalization, pop-up interception, UI drift self-healing, parameterized skill replay, Set-of-Mark vision fallback, and `SafetyGuard`). It intentionally contains no synthetic baseline comparisons or artificial latency claims.

---

## License

MIT
