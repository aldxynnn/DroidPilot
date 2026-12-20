# DroidPilot — Android Cross-App UI Automation Agent

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)

DroidPilot executes multi-step tasks across Android apps using `AccessibilityService`, LLM planning, Set-of-Mark (SoM) vision fallback, and deterministic safety guardrails enforced outside the model. It pairs a compressed UI tree loop and Room-backed self-healing skills with a read-only loopback WebSocket debug bridge for inspecting execution traces.

## Try it in 1 minute

| Surface | Link | Notes |
| --- | --- | --- |
| **Android APK (`v1.0.0`)** | [Download from GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases/tag/v1.0.0) | Android 10+ (API 29+). Debug-signed evaluation APK (includes offline Debug Mock AI mode). On Android 13+, sideloaded APKs require manually enabling **Allow restricted settings** in App Info before turning on AccessibilityService. |
| **Web Debug Inspector** | [droidpilot-mission-control.vercel.app](https://droidpilot-mission-control.vercel.app) | Read-only trace inspector and **Recorded Sample Trace (Demo Mode)** viewer. Connects strictly to `ws://127.0.0.1:8765` via `adb forward` with a 192-bit session token; cannot execute actions or approve SafetyGuard prompts remotely. |

## Screenshots

### Android App (Real Emulator Captures, API 37)

| Command Hub | Semantic Skills | Settings & Security | Floating HUD (Active Run) |
| :---: | :---: | :---: | :---: |
| ![Command Hub](docs/screenshots/android-command-hub.png) | ![Semantic Skills](docs/screenshots/android-skills.png) | ![Settings](docs/screenshots/android-settings.png) | ![Floating HUD over Settings](docs/screenshots/android-floating-hud.png) |

### Web Debug Inspector (Read-Only Telemetry & Recorded Sample Trace)

| SafetyGuard Keyword Gate Pause & Compressed UI Tree | Vision Set-of-Mark Fallback (0-Node WebView) |
| :---: | :---: |
| ![Web Debug Inspector](docs/screenshots/web-debug-inspector.png) | ![Web Debug Inspector Vision Fallback](docs/screenshots/web-debug-inspector-vision.png) |

## How It Works

```mermaid
flowchart LR
    A["Observe (UiTreeCompressor <= 60 nodes)"] --> B["Pre-Step Helpers (Start Normalizer & Popup Guard)"]
    B --> C["SafetyGuard (Blocklist, Keyword Gate, Budget)"]
    C --> D{"Skill Replay or Planner"}
    D -->|"Saved Skill / Drift"| E["SkillReplayEngine & AI Self-Heal"]
    D -->|"LLM / Opaque Screen"| F["LlmClient & Vision SoM (API 30+)"]
    E --> G["ActionExecutor & ScreenHash Verify"]
    F --> G
    G --> A
```

## Key Engineering Decisions & Trade-offs

- **Compressed UI tree (`<= 60` nodes):** `UiTreeCompressor` bounds traversal (max depth 40, max 1,500 visited nodes) and hashes screens with a 16-hex SHA-256 `screenHash`. This keeps LLM token budgets predictable and enables deterministic stuck detection, at the cost of pruning low-signal decorative nodes on dense screens.
- **Set-of-Mark (SoM) vision fallback (API 30+):** When an app exposes an opaque `WebView`/`SurfaceView` or text self-healing fails twice in a row, `VisionFallbackPolicy` escalates to a screenshot annotated with numbered markers `[1]..[N]`. Vision fallback handles non-accessible regions but carries higher latency, larger payload size, and lower precision than native accessibility nodes.
- **Read-only loopback debug bridge (`127.0.0.1` + 192-bit token):** `MissionControlBridge` binds strictly to `127.0.0.1` (accessed over `adb forward tcp:8765 tcp:8765`) and validates a 192-bit Base64URL session token in constant time (`MessageDigest.isEqual`). It accepts only `PING` and `GET_UI_SNAPSHOT`; mutating commands and remote SafetyGuard approvals are rejected so control stays on the physical device.
- **Deterministic `SafetyGuard` outside the LLM:** App blocklist checks (banking, e-wallets, password managers, authenticators), sensitive keyword confirmation pauses (`WAITING_CONFIRMATION`), step budgets (default 15), and 3-repeat `screenHash` stuck halts execute in Kotlin code before any accessibility action runs, so prompt injection cannot bypass them.
- **Android Keystore AES-256-GCM for BYOK keys:** User-supplied Gemini or OpenAI-compatible API keys are encrypted at rest via `AndroidKeystoreCipher` instead of plaintext DataStore values. The optional Cloudflare Worker proxy (`proxy/`) keeps demo provider keys off the APK and enforces a daily IP-keyed quota (`DAILY_LIMIT = "50"` in `wrangler.toml`).

## Known Limitations

- **Android 13+ Restricted Settings on sideloaded APKs:** Users installing `DroidPilot-v1.0.0.apk` directly must open **Settings → Apps → DroidPilot → ⋮ → Allow restricted settings** before Android allows enabling `AgentAccessibilityService`.
- **Opaque WebViews, Canvas apps, and games:** Screens without `AccessibilityNodeInfo` metadata fall back to API 30+ Set-of-Mark screenshot capture, which is slower and less accurate than native node targeting. Apps with `FLAG_SECURE` block screenshot capture altogether.
- **External LLM latency and quotas:** Multi-step runs depend on network round-trips to Gemini, Groq, or a BYOK endpoint (or local Ollama at `10.0.2.2:11434` on the emulator). The managed proxy demo quota resets daily at `00:00 UTC`.
- **App-local UI language:** The Android app UI uses Indonesian/English technical strings; the Web Debug Inspector is 100% English.

## Quick Start

### Android App

```bash
# Run unit tests, Android Lint, and build debug APK
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug
```

On Windows PowerShell, use `.\gradlew.bat` instead of `./gradlew`.

To point the debug APK at your own Cloudflare Worker proxy instead of configuring BYOK inside the app, copy `local.properties.example` to `local.properties` and set `DEFAULT_PROXY_URL`.

### Web Debug Inspector (`mission-control/`)

```bash
cd mission-control
npm ci
npm run typecheck && npm run build
npm run dev
```

To tether a real device running DroidPilot:

```bash
adb forward tcp:8765 tcp:8765
```

Enable **Debug Bridge** in Android **Settings**, switch the inspector to **Live ADB Bridge**, and paste the 192-bit session token.

### Cloudflare Worker Proxy (`proxy/`)

```bash
cd proxy
npm ci
npm run typecheck
# Optional deployment:
npx wrangler secret put GEMINI_API_KEY
npx wrangler secret put GROQ_API_KEY
npx wrangler deploy
```

## Verification Summary

Latest local run of `./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug` passed with **118 unit tests passing (0 failures, 0 errors, 0 skipped)** and 0 lint errors:

| Module | Unit Tests | Notes |
| --- | :---: | --- |
| `:core:model` | 4 | Pure Kotlin contracts & skill parameter utilities |
| `:core:accessibility` | 25 | UI tree compression, semantic matching, gesture/click resolution, SoM annotator |
| `:core:safety` | 15 | Blocklist, sensitive keyword gate, step budget, stuck detector |
| `:core:agent` | 61 | Orchestrator, LLM client/parser, recovery helpers, skill replay, vision policy, `AgentRegressionSuiteTest` (6 tests / 18 deterministic scenarios) |
| `:core:data` | 4 | Skill JSON codec (Schema v1) & persistence helpers |
| `:app` | 9 | Read-only Debug Bridge protocol & voice dictation helpers |
| **Total** | **118** | **0 failures, 0 errors, 0 skipped** |

`mission-control` passes `npm run typecheck && npm run build` and `proxy` passes `npm run typecheck`.

## License

MIT
