# DroidPilot Design Contract — Pilot Cobalt Spatial Glass

## 1. Design Brief
- **Product:** DroidPilot (`1.0.0`), an Android cross-app UI automation app built on `AccessibilityService`, LLM planning, Set-of-Mark (SoM) vision fallback, Room-backed semantic skills, and a local loopback debug inspector.
- **Users:** Indonesian and international Android power users, QA engineers, and developers automating multi-step phone workflows daily.
- **Primary job:** Tap the living optical ring or type a task, launch saved skills in one tap, monitor execution cleanly through the animated Dynamic Island Floating HUD, and configure language/theme/safety effortlessly.
- **Adjectives:** Sculptural, tactile, alive, native.
- **Anti-adjectives:** AI-slop badge soup (green `• Ready` pills everywhere, rainbow pastel icon squares, fake music-player seekbars), purple/indigo clichés, truncated labels, raw internal templates (`{{query}}`, `OPEN_APP`).
- **Reference anchors:** Optical camera-lens glass rings (Leica coated glass), Dynamic Island micro-physics, Things 3 calm hierarchy, Linear Mobile monochrome settings restraint.

## 2. Aesthetic Direction & Unified Brand Identity
- **Direction:** **Pilot Cobalt Spatial Glass** with Dual-Mode parity (`Sistem` / `Gelap` / `Terang`) and first-class Bilingual support (**Bahasa Indonesia default** + **English**) persisted via DataStore across every screen, Assist Overlay, and Floating HUD.
- **Unified Brand Mark:** **100% Circular Light-Mode Crystal Pearl Orbit** — bright luminous crystal-pearl circle (`#FFFFFF` → `#F3F8FF` → `#E1EEFF`) framed by a subtle hairline rim, a creative **272° Open Orbital Trajectory Arc** (`#38BDF8` → `#2563EB` → `#1D4ED8`) opening symmetrically at the top-right `45°` launch corridor with a delicate bottom-left kinetic echo arc, and a sculptural two-facet Cobalt-to-Sky autopilot wing launching cleanly through the orbital gate. Used consistently for Android adaptive launcher icons, all `mipmap-*` densities, monochrome themed icon, and Quick Settings tile. Inside the app screens and Assist Overlay, no app icon badge is shown in headers — pure typographic `"DroidPilot"` wordmarks keep Light Mode and Dark Mode completely cohesive.
- **Signature Elements:**
  1. **Interactive Sculptural Optical Ring (`LivingGlassCore`):** Frosted volumetric optical torus (Dark) / crystal pearl lens ring (Light) using Pilot Cobalt + Optical Ice (`#0EA5E9` / `#38BDF8`, zero purple). Features continuous 60fps orbital specular light sweep, physical spring press + expanding ripple on tap (starts/stops voice input directly), and harmonic silk wave ribbons reacting to live voice amplitude or agent phase.
  2. **Dynamic Island Floating HUD (`FloatingHudManager`, `HudOrbIndicatorView`, `HudProgressLineView`):** Frosted floating capsule anchored near the top with a 60fps miniature rotating optical ring (tap to toggle compact mini-island mode), animated bottom progress rail with traveling light sheen, spring entrance/exit physics, micro-animated crossfade step text, bounds-clamped drag, and localized ID/EN controls.
  3. **Zero-Slop Native Surfaces:** Crisp `1dp` specular hairlines, monochrome settings iconography, inline status dots without bordered pill clutter, clean untruncated lists, and zero fake progress sliders on static cards.

## 3. Dual-Mode Color Tokens

| Role | Dark Mode | Light Mode | Usage |
| --- | --- | --- | --- |
| Canvas | `#070A10` (`#0E1626` depth) | `#ECF1F8` → `#F7F9FC` | Atmospheric backdrop |
| Glass Surface | `rgba(255,255,255,0.08)` (`#111722` opaque) | `rgba(255,255,255,0.88)` | Cards, grouped rows, sheets, composer |
| Elevated | `rgba(255,255,255,0.12)` (`#192232` opaque) | `rgba(255,255,255,0.95)` | Active segments, circular controls |
| Specular Hairline | `#2BFFFFFF` → `#0AFFFFFF` | `#FFFFFF` → `#1A0F172A` | `1dp` directional hairline border |
| Primary Ink | `#F3F6FA` | `#0F172A` | Titles, primary labels (≥ 12:1 contrast) |
| Secondary Ink | `#9AA6B8` | `#526074` | Subtitles, metadata (≥ 4.5:1 contrast) |
| Brand Accent (**Pilot Cobalt**) | `#4B83FF` | `#1D5BF5` | Primary actions, active tab, optical core, brand mark |
| Optical Highlight (**Ice Cyan**) | `#38BDF8` | `#0EA5E9` | Strictly for Living Core & HUD optical specular refraction |
| Semantics | `#34D399` / `#FBBF24` / `#F87171` | `#15803D` / `#B45309` / `#DC2626` | Success / Warning / Danger only where meaningful |

## 4. Decision Log
- **Retained Sculptural Round Centerpiece (`LivingGlassCore`) Without Slop:** Per explicit user direction, restored the sculptural optical glass ring centerpiece and elevated it with genuine physical specular orbit animation, spring press + ripple tap interaction (directly toggles voice input), and Pilot Cobalt + Optical Ice refraction (zero purple gradients), while keeping zero green `• Ready` badges, zero fake card sliders, and zero rainbow icon squares.
- **Indonesian Default + Live Bilingual Switcher:** Added `AppLanguage` (`INDONESIAN` default, `ENGLISH`) to `AppSettings` and `SettingsRepository` so every Compose screen, Assist Overlay, and the View-based Floating HUD switch cleanly in real time.
- **Dynamic Island Floating HUD + Interactive Preview:** Rebuilt the overlay HUD with custom 60fps `HudOrbIndicatorView` and `HudProgressLineView`, tap-to-compact mini mode, spring animations, and a safe one-tap preview inside `Pengaturan → Izin & asisten → Pratinjau HUD mengambang`.
- **Web Debug Inspector (`mission-control/`) Parity:** Aligned the web companion 1:1 with the Android app's **Pilot Cobalt Spatial Glass** tokens (`--dp-canvas`, `--dp-surface`, `--dp-elevated`, `--dp-accent`, `--dp-optical`), dual-mode Light/Dark parity, bilingual **Bahasa Indonesia default + English** toggle (`ID / EN`), pure typographic `"DroidPilot Inspector"` header (no icon badge), calm inline status dot (no bordered pill soup), 3-step ADB bridge guide, show/hide token, trace JSON export/import, and searchable/filterable compressed UI tree.
