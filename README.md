# DroidPilot

An experimental Android agent that operates apps using `AccessibilityService` and an LLM.

> **Experimental project.** An exploration of AI agents that operate apps through the Android `AccessibilityService` and an LLM. Built to learn; not a production app.

[![CI](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/aldxynnn/DroidPilot/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9)](LICENSE)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)

**Links:** [Web Studio Demo](https://droidpilot-mission-control.vercel.app) · [Android APK Releases](https://github.com/aldxynnn/DroidPilot/releases) · [Changelog](CHANGELOG.md)

---

**What:** An Android app that reads the active UI tree through `AccessibilityService`, plans the next UI action with an LLM (or replays a recorded step), and executes clicks, typing, and scrolling on-device.

**Why I built it:** To learn how LLM agents can see a mobile screen, plan multi-step actions on real apps, and where they break in practice (pop-ups, changing UI layouts, and safety risks).

**Core idea**
- **Observe → Plan → Act:** Compresses the Android accessibility tree into a compact node list, asks an LLM for the next action, executes it, and checks the UI diff.
- **Reuse recorded steps to save LLM calls:** Saves recurring flows as parameterized skills (`{{var}}`) in Room and handles common pop-ups locally without calling an LLM.
- **Safety confirmation before risky actions:** Blocks banking, e-wallet, password manager, and authenticator apps, and pauses for manual approval before sensitive buttons (`pay`, `transfer`, `delete`, `OTP`, `PIN`).

**What I learned**
- Reading accessibility trees reliably is messy — WebViews and custom canvases often lack useful text nodes, which led to trying screenshot-based fallback.
- Guardrails (app blocklists, step budgets, and explicit confirmation gates) have to live in deterministic code, never in the LLM prompt alone.

**How I built this:** AI-assisted development; I designed the agent loop, safety boundaries, and tested on Android devices and emulators.

---

## Architecture

```mermaid
flowchart LR
    A["1. Observe\nAccessibility Tree Compressor"] --> B["2. Local Recovery\nStart-App & Pop-Up Handling"]
    B --> S["3. SafetyGuard\nApp Blocklist · Keyword Gate · Step Budget"]
    S --> C{"4. Planner"}
    C -->|"Recorded Skill"| F["Skill Replay (Room DB)"]
    C -->|"LLM Step"| D["LLM Planner (Proxy / BYOK / Mock)"]
    D -->|"Opaque UI Fallback"| V["Vision Fallback (Set-of-Mark)"]
    F --> H["5. ActionExecutor"]
    D --> H
    V --> H
    H --> I["6. Verify UI Diff"] --> A
```

Technical details are in [docs/SPEC.md](docs/SPEC.md).

---

## Tech Stack

- **Android:** Kotlin, Jetpack Compose (Material 3), `AccessibilityService`, Room, Android Keystore (`AES-256-GCM`)
- **Web Companion (`mission-control/`):** React 19, Vite, TypeScript, Tailwind CSS
- **Optional Proxy (`proxy/`):** Cloudflare Workers (TypeScript)
- **CI:** GitHub Actions (JUnit, Android Lint, Debug APK, TypeScript checks)

---

## Getting Started

1. Download the APK from [GitHub Releases](https://github.com/aldxynnn/DroidPilot/releases) or build locally:
   ```bash
   cp local.properties.example local.properties
   ./gradlew :app:assembleDebug
   ```
2. On Android 10+, enable **Accessibility Service** and **Display Over Other Apps** for DroidPilot. *(On Android 13+ sideloaded APKs, enable "Allow restricted settings" in App Info first.)*
3. For offline testing without an API key, enable **MockAiProvider** in **Settings → Emulator Dev Kit**, or point BYOK settings to local Ollama (`10.0.2.2:11434` on emulator).

---

## Testing

```bash
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug
cd mission-control && npm ci && npm run typecheck && npm run build
cd proxy && npm ci && npm run typecheck
```

---

## Extras / Experimental Features

Over time I added several side experiments into this repo (all kept in the codebase, not core to the basic agent loop):

- **Voice interrupt & live replan:** Mid-flight voice cancellation and spoken correction without restarting the run.
- **On-device Screen Guardian:** Passive local rules alerting on APK sideload prompts, OTP/PIN phishing, and urgent transfer scams.
- **Web Mission Control Studio (`mission-control/`):** Browser UI for editing skill JSON, viewing session replay timelines, and connecting over loopback (`127.0.0.1:8765`) via `adb forward` with a 192-bit session token.
- **Vision fallback (Set-of-Mark):** Screenshot annotation (`[1]..[N]`) for opaque WebViews/canvases.
- **Cross-device bridge protocol:** Loopback WebSocket protocol for pairing with the companion Windows experiment ([GhostOS](https://github.com/aldxynnn/ghost-os)).
- **20-scenario JUnit simulation benchmark:** Deterministic regression suite (`DroidPilotBenchmarkSuiteTest`) comparing local recovery + replay against a simulated pure-LLM loop.

<details>
<summary>Screenshots from the Web Studio experiment</summary>

![Visual Skill Builder](docs/screenshots/mission-control-skill-builder.png)
![Session Replay](docs/screenshots/mission-control-timetravel-guardian.png)

</details>

---

## License

MIT — see [LICENSE](LICENSE).
