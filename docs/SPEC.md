# SPEC.md — DroidPilot v1.0.0 Technical Architecture Specification

This document specifies the actual **DroidPilot `v1.0.0`** architecture: a modular Android UI automation agent built on `AccessibilityService`, with deterministic safety guardrails, Room-backed semantic skills with AI self-healing, Set-of-Mark (SoM) vision fallback on API 30+, a read-only loopback WebSocket debug bridge, a single-page Web Debug Inspector, and a modular Cloudflare Worker proxy.

> **Application Identity:** `com.aldxynnnn.droidpilot` (`versionCode = 1`, `versionName = "1.0.0"`).

---

## 1. Platform Overview

| Layer | Implementation |
| --- | --- |
| **Package & Version** | `com.aldxynnnn.droidpilot` — `1.0.0` (`versionCode = 1`) |
| **Android SDK** | `minSdk = 29` (Android 10+), `targetSdk = 35`, `compileSdk = 37`; screenshot capture uses API 30+ `AccessibilityService.takeScreenshot` |
| **Toolchain** | Kotlin `2.2.10`, AGP `9.5.3`, Gradle `9.6.0` (Daemon JVM JDK 25, bytecode target Java 11), KSP `2.3.4` |
| **Android UI** | Jetpack Compose Material 3, Navigation Compose, Coroutines & `StateFlow` (design contract in `DESIGN.md`) |
| **Automation & Overlay** | `AgentAccessibilityService` (`AccessibilityNodeInfo` + `dispatchGesture`), `AgentForegroundService`, `FloatingHudManager` (`SYSTEM_ALERT_WINDOW`), `AssistOverlayActivity` (simple speech-to-text dictation) |
| **Local Storage** | Room Database v2 (`MIGRATION_1_2`: `task_runs`, `action_steps`, `routines`, `skills`, `skill_steps`), DataStore Preferences, Android Keystore (`AES-256-GCM`) for BYOK API keys |
| **LLM Providers** | Managed Cloudflare Worker Proxy (`proxy/`, Gemini `gemini-3.8-flash` primary with Groq `openai/gpt-oss-20b` failover, `DAILY_LIMIT = "50"`), BYOK Gemini, BYOK OpenAI-compatible (including emulator Ollama `10.0.2.2:11434`), and `MockAiProvider` (`BuildConfig.DEBUG` only) |
| **Web Debug Inspector** | `mission-control/` — single-page React 19 + Vite 6 + TypeScript 5.8 + Tailwind CSS v4 (read-only loopback consumer + Recorded Sample Trace demo mode) |
| **Security** | Zero hardcoded API keys in APK, 3-layer deterministic `SafetyGuard` outside the LLM, loopback-only `127.0.0.1` WebSocket bridge with constant-time 192-bit token verification, strict `network_security_config.xml` |

---

## 2. Multi-Module Architecture

```text
DroidPilot/
├── app/
│   ├── assist/            # AssistOverlayActivity, AssistOverlaySheet, AssistOverlayComponents
│   ├── bridge/            # MissionControlBridge, MissionControlProtocol (read-only 127.0.0.1 WS)
│   ├── di/                # AppContainer (manual dependency graph)
│   ├── overlay/           # FloatingHudManager, HudPillViewHolder, HudConfirmationCardViewHolder, HudStyleTokens
│   ├── service/           # AgentForegroundService, DroidPilotTileService
│   ├── ui/                # commandhub/, skills/, history/, settings/, components/, theme/, navigation/
│   ├── util/              # PermissionChecker, UiSnapshotExporter, ContextExtensions
│   └── voice/             # VoiceInputController (simple STT input)
├── core/
│   ├── model/             # Pure Kotlin contracts (UiNode, CompressedScreen, AgentAction, AppSettings,
│   │                      # SafetyVerdict, SemanticSelector, VisionModels, MissionControlModels)
│   ├── accessibility/     # AgentAccessibilityService, UiTreeCompressor (<= 60 nodes), ActionExecutor,
│   │                      # SmartClickResolver, SemanticMatcher, SkillRecorder,
│   │                      # vision/ (ScreenVisionCapture, SetOfMarkAnnotator)
│   ├── safety/            # 3-layer deterministic SafetyGuard
│   ├── agent/
│   │   ├── AgentOrchestrator.kt          # Slim coordinator & public StateFlow/SharedFlow API
│   │   ├── AgentContracts.kt             # AgentPersistence, AgentSettingsProvider & Room/Repo impls
│   │   ├── AgentStepFormatter.kt         # Target label & action summary formatting helpers
│   │   ├── StepExecutionCoordinator.kt   # Observe -> Safety -> PreStep -> Plan -> Act -> Recover loop
│   │   ├── LocalPreStepHandler.kt        # Start-state normalization & benign popup dismissal
│   │   ├── PostActionRecoveryHandler.kt  # Post-action screenHash diff & selective recovery
│   │   ├── SafetyGateHandler.kt          # Safety evaluation, on-device confirmation deferral, block/deny handlers
│   │   ├── VisionEscalationHandler.kt    # VisionFallbackPolicy + Set-of-Mark capture & mark resolution
│   │   ├── LlmClient.kt                  # Managed Proxy, Gemini, and OpenAI-compatible facade
│   │   ├── LlmContracts.kt               # LlmPlanResponse, LlmClientException, AgentPlanner
│   │   ├── LlmRequestBuilder.kt          # Proxy/Gemini/OpenAI JSON payload builders & goal sanitization
│   │   ├── LlmHttpTransport.kt           # OkHttp async transport, retry/Retry-After, URL validation
│   │   ├── LlmResponseParser.kt          # Candidate/message extraction, error & quota parsing
│   │   ├── AgentActionParser.kt          # Strict JSON AgentAction decoder
│   │   ├── PromptBuilder.kt              # Text & Vision SoM prompt templates
│   │   ├── planner/                      # RoutingAgentPlanner, MockAiProvider
│   │   ├── recovery/                     # StartStateNormalizer, LocalPopupInterceptor, ActionVerificationEngine
│   │   ├── skills/
│   │   │   ├── SkillReplayEngine.kt      # Hybrid deterministic replay & self-healing orchestrator
│   │   │   ├── SkillStore.kt             # SkillStore interface & RoomSkillStore
│   │   │   ├── SkillPreStepHelper.kt     # Start-state normalizer, popup loop, telemetry builder
│   │   │   ├── SkillFastPathExecutor.kt  # 0-token SemanticMatcher execution & safety gate
│   │   │   └── SkillSelfHealer.kt        # AI/Vision SoM drift recovery & Room selector persistence
│   │   └── vision/                       # VisionFallbackPolicy
│   └── data/              # DroidPilotDatabase (Room v2 + MIGRATION_1_2), DAOs, Entities,
│                          # SkillJsonCodec (Schema v1), SettingsRepository, AndroidKeystoreCipher (AES-256-GCM)
├── mission-control/       # Single-page Read-Only Debug Inspector (React 19 + Vite + TypeScript + Tailwind v4)
│   └── src/
│       ├── types/inspector.ts            # Event/frame/state types mirroring MissionControlProtocol
│       ├── lib/sampleTrace.ts            # Recorded Sample Trace (Demo Mode) — 7 English steps
│       ├── lib/websocketClient.ts        # Loopback-only ws://127.0.0.1 client (PING, GET_UI_SNAPSHOT)
│       ├── lib/traceReducer.ts           # Pure state reducer for Sample & Live modes
│       ├── hooks/useInspector.ts         # React hook + keyboard stepping (ArrowUp/ArrowDown, j/k)
│       └── components/                   # InspectorHeader, LiveBridgeBar, StepTraceList, StepDetailPane,
│                                         # UiTreePanel, VisionSomPanel
├── proxy/                 # Optional Cloudflare Workers proxy (GET /health, POST /v1/plan)
│   └── src/
│       ├── index.ts                      # HTTP router, CORS, /health & /v1/plan handlers
│       ├── types.ts                      # Request/response interfaces, UpstreamHttpError, constants
│       ├── validation.ts                 # Payload limits, Vision mark checks, strict AgentAction parser
│       ├── rateLimit.ts                  # IP-keyed daily quota (KV -> Cache API -> isolate memory fallback)
│       └── providers.ts                  # Prompt builders, Gemini primary, Groq failover, retry backoff
└── docs/
    ├── SPEC.md                           # This document
    └── screenshots/                      # Real Android emulator & Web Debug Inspector screenshots
```

---

## 3. Core Execution Loop

1. **Observe (`UiTreeCompressor`):** Compresses `AccessibilityNodeInfo` into a `CompressedScreen` capped at **60 nodes** (max depth 40, max 1,500 visited nodes) with a 16-hex SHA-256 `screenHash`.
2. **Screen Safety Evaluation (`SafetyGuard`):** Blocks forbidden packages (`BLOCKED_BY_SAFETY`), enforces step budget (default 15), and halts on 3 consecutive identical `screenHash` values.
3. **Local Pre-Step Helpers (`LocalPreStepHandler`):** Runs `StartStateNormalizer` once before the first LLM call and dismisses benign promo/update/rating modals via `LocalPopupInterceptor`. Destructive modals escalate to on-device confirmation.
4. **Plan or Skill Replay:**
   - **Skill Replay (`SkillReplayEngine`):** Substitutes `{{var}}` placeholders and matches elements locally via `SemanticMatcher`. On UI drift, `SkillSelfHealer` calls the planner (with Vision SoM escalation if needed) and persists the healed selector back to Room DB.
   - **Task Planning (`VisionEscalationHandler` + `RoutingAgentPlanner`):** Routes to Managed Proxy, BYOK Gemini, BYOK OpenAI-compatible, or debug `MockAiProvider`. Escalates to `ScreenVisionCapture` + `SetOfMarkAnnotator` (API 30+) on opaque WebView/Canvas screens or after 2 consecutive text-level failures.
5. **Action Safety Gate (`SafetyGateHandler`):** Checks `SafetyGuard.evaluateAction(...)` including sensitive keywords on target nodes and Vision SoM marker labels. Sensitive actions pause (`WAITING_CONFIRMATION`) until explicit on-device user approval or denial.
6. **Act & Verify (`ActionExecutor`, `SmartClickResolver`, `PostActionRecoveryHandler`):** Executes the accessibility or gesture action, checks `screenHash` transition via `ActionVerificationEngine` with loading tolerance, and handles selective recovery (blocking popup dismissal, sensitive popup pause, single scroll retry, or replan with failure context).
7. **Observability:** Updates `FloatingHudManager` and streams read-only telemetry events over `MissionControlBridge` when enabled.

---

## 4. Read-Only Loopback Debug Bridge Contract

- **Bind Host:** `127.0.0.1` only (accessed via `adb forward tcp:8765 tcp:8765`).
- **Authentication:** 192-bit random session token (32-char URL-safe Base64 without padding) supplied via `?token=...` or `X-DroidPilot-Token` and checked with `MessageDigest.isEqual`. Invalid/missing tokens receive `HTTP/1.1 401 Unauthorized`.
- **Frame Size Limit:** `262_144` bytes (256 KB).
- **Allowed Client Commands:** `PING` (→ `PONG`) and `GET_UI_SNAPSHOT` (→ `UI_TREE_SNAPSHOT`). Any other command is rejected (`COMMAND_ACK`, `accepted = false`). Remote action execution and remote SafetyGuard approvals are disabled.
- **Server Events:** `HELLO`, `STATE_UPDATE` (including `pendingSafety`), `STEP_LOG`, `UI_TREE_SNAPSHOT`, `COMMAND_ACK`, `PONG`.

---

## 5. Verification & Regression Suite

All 118 unit tests pass locally (`0` failures, `0` errors, `0` skipped) via:

```bash
./gradlew :core:model:test testDebugUnitTest :app:lintDebug :app:assembleDebug
```

- `:core:model`: 4 tests
- `:core:accessibility`: 25 tests
- `:core:safety`: 15 tests
- `:core:agent`: 61 tests — including `core/agent/src/test/java/com/aldxynnnn/droidpilot/core/agent/regression/AgentRegressionSuiteTest.kt` (6 deterministic JUnit tests covering 18 scenarios across start-screen normalization, benign popup interception, UI drift self-healing + selector persistence, parameterized skill replay, opaque WebView/Canvas/2x failure Vision SoM escalation, and `SafetyGuard` enforcement)
- `:core:data`: 4 tests
- `:app`: 9 tests

Web Debug Inspector verification: `cd mission-control && npm run typecheck && npm run build`.
Proxy verification: `cd proxy && npm run typecheck`.
