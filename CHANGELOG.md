# Changelog

## v3.0.1
- Added mid-flight voice interruption and live re-planning (`MidFlightInterruptCoordinator`, `LiveVoiceSessionController`).
- Added on-device Screen Guardian (`ScreenGuardianEngine`, `GuardianSanitizer`) for APK sideload, OTP/PIN phishing, and transfer scam alerts.
- Expanded Web Mission Control Studio with Visual Skill Builder, Time-Travel Session Replay, and extended loopback WebSocket bridge protocol (including GhostOS cross-device mesh protocol support).

## v2.0.0
- Added Set-of-Mark multimodal vision fallback (`ScreenVisionCapture`, `SetOfMarkAnnotator`) and Web Mission Control Studio over loopback WebSocket.

## v1.0.0 – v1.5.0
- Initial Android AccessibilityService agent loop, local pop-up/start recovery, Room-persisted recorded skills with selector repair, and three-layer `SafetyGuard`.
