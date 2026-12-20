# DroidPilot Design Contract — Calm Precision Instrument

## 1. Design Brief
- **Product:** DroidPilot (`1.0.0`), an Android cross-app UI automation agent built on `AccessibilityService`, LLM planning, Set-of-Mark (SoM) vision fallback, Room-backed semantic skills, and a read-only loopback debug inspector.
- **Users:** Android developers, QA engineers, and technical power users automating phone workflows and inspecting agent execution traces.
- **Primary job:** Type or speak a task cleanly on Android, verify permissions on demand without clutter, monitor live progress safely via the Floating HUD, manage semantic skills, and inspect execution traces on the web.
- **Adjectives:** Calm, precise, tactile.
- **Anti-adjectives:** Flashy, AI-gimmicky, cluttered.
- **Reference anchors:** Braun/Dieter Rams desk instruments, Leica rangefinder viewfinders, and modern Play Store productivity tools (Things, Linear, Gemini's spacious composer simplicity).

## 2. Aesthetic Direction
- **Chosen direction:** **Calm Precision Instrument** — generous whitespace, flat warm surfaces separated by `1dp`/`1px` hairlines (no purple/indigo/blue neon gradients, no sparkle icons, no glassmorphism cards, no nested card-in-card soup), and a single purposeful **Signal Terracotta** accent shared across Android (Dark & Light) and the Web Debug Inspector (Dark & Light).
- **Signature elements:**
  1. **Geometric Crosshair Mark (`DroidPilotMark`):** A simple rounded-square precision frame with an off-axis directional chevron, replacing generic AI sparkle iconography everywhere.
  2. **Unified Status Pill & Live Elapsed Counter:** Calm semantic status pill (`Ready` / `Setup required` on the Hub; phase badge + `Step N/M · Xs` elapsed timer in the Floating HUD and live feed) so users always know what the agent is doing without 60fps pulsing animations.

## 3. Shared Color Tokens (Android & Web)

| Role | Dark (Warm Charcoal) | Light (Warm Paper) | Meaning |
| --- | --- | --- | --- |
| Canvas | `#0E0F11` | `#F7F6F2` | Screen / page background |
| Surface | `#16181C` | `#FFFFFF` | Primary sheet, grouped list, bottom bar, header |
| Elevated / Subtle Fill | `#1F2228` | `#EFEDE8` | Chips, pills, secondary controls, code/tree surface |
| Hairline Border | `#2A2E36` | `#E2DFD7` | `1dp` / `1px` structural divider |
| Primary Ink | `#F5F4F0` | `#18191B` | Titles, primary copy, active labels |
| Secondary Ink | `#9CA0AA` (Web `#B2B5BD`) | `#5C5E63` | Subtitles, metadata, captions (≥ 4.5:1 contrast) |
| Primary Accent (**Signal Terracotta**) | `#F07346` | `#E05A2B` | Primary CTA, active nav/tab, focus indicator, AI phase |
| Success / Ready | `#34D399` | `#16A34A` | Permissions ready, completed run, local deterministic step |
| Warning / Safety | `#F59E0B` | `#D97706` | Setup required, SafetyGuard pause, self-healed/recovery |
| Danger / Stop | `#F87171` (`#DC2626` solid Stop) | `#DC2626` | Emergency Stop, error, blocked app, recording dot |

## 4. Typography & Shape Scale
- **Android (`ui/theme/Type.kt`):** System sans-serif with tight headline tracking (`-0.4sp` to `-0.2sp`), sentence case labels, `fontFeatureSettings = "tnum"` on numeric counters/timestamps, and monospace for package names, tokens, `screenHash`, and commands.
- **Web (`mission-control/src/index.css`):** `IBM Plex Sans` for UI copy and `JetBrains Mono` (`tabular-nums`) for step counters, hashes, package names, and node tables. Minimum text size `12px` (`text-xs`).
- **Radius scale:** Compact controls & chips (`10–12dp` / `rounded-md`), grouped surfaces & sheets (`16–20dp` / `rounded-lg`), floating composer & pills (`28dp` / `CircleShape` / `rounded-full`).
- **Targets & Insets:** Interactive controls ≥ `44–48dp` touch target, edge-to-edge system bar insets, `imePadding()` + `navigationBarsPadding()` on bottom composers and modal sheets.

## 5. UX States & Copywriting Contract
- **100% English:** Every screen, dialog, notification, Quick Settings tile, Floating HUD label, and Web Inspector view uses concise, human English. No mixed Indonesian/English strings, no hype words, and zero emoji icons.
- **Empty:** Explains value clearly with one primary action (e.g., Hub starter chips, Skills record CTA, History run guidance, Disconnected Bridge guidance).
- **Loading & Waiting:** Live elapsed seconds counter (`Step 2/15 · 4s`) and explicit status copy (`Waiting for AI response...`, `Rate limited — retrying in 4s (1/2)...`) so network latency never looks frozen.
- **Permissions & Errors:** Hub stays uncluttered; tapping the top status pill opens a clean Permissions bottom sheet with direct `Enable` / `Manage` shortcuts. Errors state what failed and how to recover in plain language.
- **Long Content:** `maxLines` + `TextOverflow.Ellipsis` on list titles, goals, and HUD status line; scrollable containers for JSON payloads and UI trees.
- **Safety / Destructive:** Explicit SafetyGuard confirmation card (`Approve` / `Deny`) on device; emergency `Stop` always one tap away in the Hub composer and Floating HUD.

## 6. Decision Log
- **Static HUD status dot + 1s elapsed timer:** Replaced the 60fps `ObjectAnimator.INFINITE` halo pulse in `HudPillViewHolder` with a static semantic dot and a 1-second elapsed timer, and limited `WindowManager.updateViewLayout` strictly to drag events and confirmation-card visibility transitions to prevent UI jank and touch-blocking hangs.
- **Warm Charcoal + Warm Paper dual themes on Web:** `mission-control` defaults to Warm Charcoal dark (matching Android dark mode & developer terminals) and provides an instant Dark / Light toggle using `color-mix()` derived soft tokens so both themes stay synchronized with `DESIGN.md` without color sprawl.
- **Uncluttered Hub:** Moved Default Digital Assistant setup into `Settings → System & Assistant` and moved permission details into an on-demand bottom sheet triggered by the single top-bar status pill.
