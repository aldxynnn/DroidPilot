# DroidPilot Design Contract

## 1. Design Brief
- **Product:** DroidPilot (`1.0.0`), an Android UI execution agent built on `AccessibilityService` with deterministic safety checks, skill recording/replay, Set-of-Mark vision fallback, and a read-only loopback debug bridge.
- **Users:** Android engineers and power users running or debugging automated tasks on real devices or emulators.
- **Primary job:** Compose or dictate a task, verify required permissions and safety limits, monitor step progress safely via the floating HUD, and inspect recorded skills, task history, and UI tree snapshots.
- **Adjectives:** Clear, technical, calm.
- **Anti-adjectives:** Flashy, hype-driven, cluttered.
- **Reference anchors:** Hardware testbench instrument panel and Android system diagnostics sheets.

## 2. Aesthetic Direction
- **Chosen direction:** Technical Dark-First Instrument Panel — deep blue-slate neutrals, crisp `1dp` borders, flat fills (no purple/indigo gradients, no glassmorphic glows, no emoji icons), single sky-blue primary accent (`#38BDF8` dark / `#0284C7` light), and restrained semantic status colors strictly for state meaning.
- **Signature element:** Live status orb + phase pill shared consistently between the in-app Hub status panel and the floating overlay HUD.

## 3. Color Tokens
Defined in `app/src/main/java/com/aldxynnnn/droidpilot/ui/theme/Color.kt` and `Theme.kt`, and mirrored for overlay views in `app/src/main/java/com/aldxynnnn/droidpilot/overlay/HudStyleTokens.kt`.

| Role | Dark | Light | Meaning |
| --- | --- | --- | --- |
| Background | `#0B0E14` | `#F4F7FB` | Screen canvas |
| Card surface | `#111318` | `#FFFFFF` | Primary grouped container |
| Elevated surface | `#171B24` | `#F0F4FA` | Controls, chips, secondary buttons |
| Deep surface | `#080A0F` | `#E8EEF7` | Input fields, code/monospace blocks |
| Border | `#1F2633` | `#DCE4F0` | 1dp structural divider |
| Primary accent | `#38BDF8` | `#0284C7` | Primary CTA, active selection, AI phase |
| Secondary accent | `#0EA5E9` | `#0369A1` | Supporting technical accents |
| Success | `#34D399` | `#059669` | Ready permissions, completed run, local step |
| Warning | `#FBBF24` | `#D97706` | Missing permission, recovery, Safety Gate pause |
| Danger | `#FB7185` / `#E11D48` | `#E11D48` | Error, blocked app, emergency STOP |

## 4. Typography & Shape Scale
- **Type:** Platform sans-serif mapped to Material 3 roles in `Type.kt`; monospace reserved for package names, `screenHash`, port/token strings, JSON payloads, and step counters.
- **Radii:** `12dp` (`small` inputs/chips), `16dp` (`medium` secondary cards), `20dp` (`large` primary cards), `24dp` (`extraLarge` dialogs/sheets), pill (`CircleShape`) strictly for badges and status chips.
- **Targets & Insets:** Interactive controls >= `48dp` height for primary CTAs, edge-to-edge system bar insets, `imePadding()` + `navigationBarsPadding()` on bottom sheets.

## 5. UX States & Verification Rules
- **Empty:** Explains value + clear primary action (`SkillsScreen`, `HistoryScreen`, `CommandHubScreen` latest task card).
- **Loading:** Inline progress indicator for network connection test and task detail fetch.
- **Error / Permission Denied:** Plain-language message explaining what failed and direct action button to fix (`Aktifkan` settings shortcut).
- **Long Content:** `maxLines` + `TextOverflow.Ellipsis` on card titles, summaries, and HUD status text; horizontal/vertical scroll containers for JSON output.
- **Safety / Destructive:** Explicit Safety Gate confirmation card (`WAITING_CONFIRMATION`) before sensitive actions; emergency STOP always reachable on the floating HUD and Hub active status panel.
- **Copywriting:** Concrete technical Indonesian/English copy; zero bombastic labels, zero emoji icons, zero fabricated benchmark claims.

## 6. Web Debug Inspector (`mission-control/`)
- **Surface:** Single-page read-only developer trace inspector (`Sample Trace (Demo)` and `Live ADB Bridge` modes; 100% English copy).
- **Typography:** `IBM Plex Sans` for UI labels/body, `JetBrains Mono` with `tabular-nums` for package names, `screenHash` transitions, node tables, timestamps, and step counters. Minimum font size `12px` (`text-xs`).
- **Tokens:** Semantic Tailwind v4 `@theme` palette in `mission-control/src/index.css` matching the Android dark instrument palette (`bg-canvas`, `bg-surface`, `bg-elevated`, `bg-deep`, `border-line`, `border-line-strong`, `text-ink`, `text-ink-secondary`, `text-ink-muted`, `text-accent`, `text-ok`, `text-warn`, `text-danger`).
- **Shape & Focus:** 3-token radius scale (`rounded-md`, `rounded-lg`, `rounded-full`), hairline `1px` borders, flat fills (no glow shadows, no backdrop blur on cards, no grid-dot background), global `2px` `:focus-visible` accent outline.
- **Decision Log:** Retained dark-first single theme for the developer trace inspector because it mirrors Android's technical diagnostics panel and is used side-by-side with terminals/emulators.
