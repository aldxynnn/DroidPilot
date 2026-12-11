# DroidPilot

Experimental Android UI automation agent built on `AccessibilityService`, local skill replay, and LLM planning.

> **Experimental project.** Built to explore how LLM-driven agents observe mobile UI hierarchies, plan multi-step actions across real Android apps, recover from UI drift, and enforce deterministic safety boundaries. Not a production app.

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9)](LICENSE)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)

**Web Studio Demo:** [droidpilot-mission-control.vercel.app](https://droidpilot-mission-control.vercel.app) · **Android APK Releases:** [GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases) · **Changelog:** [CHANGELOG.md](CHANGELOG.md)

---

## Overview & Core Design

Running an LLM on every screen frame is slow, fragile when pop-ups appear, and risky around sensitive apps. DroidPilot explores a hybrid loop:

- **Compressed accessibility tree (`Observe → Plan → Act`):** `UiTreeCompressor` distills the active Android accessibility tree (up to 60 relevant nodes), plans the next action via an LLM (or local replay), executes clicks/typing/scrolling, and checks the UI diff (`ActionVerificationEngine`).
- **Local recovery & recorded skills (no LLM calls on routine steps):** `StartStateNormalizer` and `LocalPopupInterceptor` resolve start-app mismatches and benign dialogs locally, while recurring flows can be saved as parameterized `{{var}}` skills in Room with automatic selector repair when UI layouts drift.
- **Deterministic three-layer `SafetyGuard`:** Enforced in native code rather than prompts — blocks banking, e-wallet, password manager, and authenticator apps; pauses for explicit user approval before sensitive buttons (`pay`, `transfer`, `checkout`, `delete`, `OTP`, `PIN`); and halts stuck loops via step budgets and `screenHash` cycle detection.
- **Privacy & transport hygiene:** BYOK API keys are encrypted with Android Keystore (`AES-256-GCM`), the companion WebSocket bridge binds strictly to loopback (`127.0.0.1`) with a 192-bit constant-time session token over USB `adb forward`, and cleartext traffic is disabled globally outside loopback.

---

## System Architecture

```mermaid
flowchart LR
    A["1. Observe\nUiTreeObserver + Compressor"] --> B["2. Local Recovery\nStartStateNormalizer + PopupInterceptor"]
    B --> S["3. SafetyGuard\nApp Blocklist · Keyword Gate · Step Budget"]
    S --> C{"4. Planner"}
    C -->|"Recorded Skill"| F["SkillReplayEngine (Room DB)"]
    C -->|"LLM Step"| D["RoutingAgentPlanner (Proxy / BYOK / Mock)"]
    D -->|"Opaque UI Fallback"| V["Set-of-Mark Vision Fallback (API 30+)"]
    F --> H["5. ActionExecutor"]
    D --> H
    V --> H
    H --> I["6. ActionVerificationEngine (UI Diff)"] --> A
```

Full architecture specification is in [docs/SPEC.md](docs/SPEC.md).

---

## Multi-Module Structure

```text
DroidPilot/
├── app/                          # Jetpack Compose UI (CommandHub, Skills, History, Settings),
│                                 # loopback MissionControlBridge, voice/guardian adapters, overlays
├── core/
│   ├── model/                    # Shared agent, selector, vision, safety & protocol contracts
│   ├── accessibility/            # AgentAccessibilityService, UiTreeCompressor, ActionExecutor,
│   │                             # SemanticMatcher, SkillRecorder & Set-of-Mark vision capture
│   ├── safety/                   # Deterministic SafetyGuard (blocklist, keyword gate, step budget)
│   ├── agent/                    # AgentOrchestrator, LlmClient, PromptBuilder, MockAiProvider,
│   │                             # recovery/, skills/, voice/, guardian/, vision/, benchmark/
│   └── data/                     # Room DB (migrations), SkillJsonCodec, Keystore SettingsRepository
├── mission-control/              # React 19 + Vite + TypeScript companion web studio (Vercel)
├── proxy/                        # Optional Cloudflare Workers proxy (Gemini → Groq failover)
├── docs/                         # SPEC.md & screenshots/
└── .github/workflows/ci.yml      # Android unit tests, lint, debug APK, proxy & web typechecks
```

---

## Getting Started & Testing

1. Download an APK from [GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases) or build from source:
   ```bash
   cp local.properties.example local.properties
   ./gradlew :app:assembleDebug
   ```
2. On Android 10+, enable **Accessibility Service** and **Display Over Other Apps** for DroidPilot. *(On Android 13+ sideloaded APKs, allow restricted settings in App Info first.)*
3. For offline testing without an API key, enable **MockAiProvider** under **Settings → Emulator Dev Kit**, or use local Ollama (`10.0.2.2:11434` on emulator).

```bash
# Run Android unit tests, lint, and debug APK build
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug

# Typecheck & build companion web studio and proxy
cd mission-control && npm ci && npm run typecheck && npm run build
cd ../proxy && npm ci && npm run typecheck
```

---

## Additional Experiments

Side features explored inside the same repository (outside the core accessibility agent loop):

- **Mid-flight voice interrupt & live replan:** Cancel and redirect an active run by voice without restarting from the beginning.
- **On-device Screen Guardian:** Local passive rules warning on APK sideload prompts, OTP/PIN phishing, and urgent transfer scams (zero cloud calls, redacted telemetry).
- **Web Mission Control Studio (`mission-control/`):** Visual JSON skill editor, QR import/export, session timeline replay, and USB `adb forward` loopback bridge (`ws://127.0.0.1:8765`).
- **Set-of-Mark vision fallback:** Screenshot bounding-box annotation (`[1]..[N]`) for opaque WebViews and canvases.
- **Cross-device bridge protocol:** Loopback WebSocket protocol for pairing with the companion Windows experiment ([GhostOS](https://github.com/aldxynnn/ghost-os)).
- **Deterministic JUnit benchmark (`DroidPilotBenchmarkSuiteTest`):** 20 simulated scenarios comparing local recovery + skill replay against a simulated pure-LLM loop.

<details>
<summary>Screenshots from the Web Studio</summary>

![Visual Skill Builder](docs/screenshots/mission-control-skill-builder.png)
![Session Replay](docs/screenshots/mission-control-timetravel-guardian.png)

</details>

## License

MIT — see [LICENSE](LICENSE).
