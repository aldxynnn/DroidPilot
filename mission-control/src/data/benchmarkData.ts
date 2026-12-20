export interface RegressionSuiteCoverage {
  suite: string;
  scenarios: number;
  executionMode: string;
  verification: string;
}

// Mirrors core/agent/src/test/java/com/aldxynnnn/droidpilot/core/agent/benchmark/DroidPilotBenchmarkSuiteTest.kt
export const REGRESSION_SUITE_TOTAL_TESTS = 6;
export const REGRESSION_SUITE_TOTAL_SCENARIOS = 18;

export const REGRESSION_SUITE_BREAKDOWN: RegressionSuiteCoverage[] = [
  {
    suite: 'Start Screen Mismatch',
    scenarios: 3,
    executionMode: 'Local (no LLM)',
    verification: 'StartStateNormalizer launches target app or returns home deterministically',
  },
  {
    suite: 'Benign Pop-up Interception',
    scenarios: 3,
    executionMode: 'Local (no LLM)',
    verification: 'LocalPopupInterceptor returns DismissLocally for promo/rating/update dialogs',
  },
  {
    suite: 'UI Drift Self-Healing',
    scenarios: 3,
    executionMode: 'LLM heal + Room persist',
    verification: 'Healed selector is persisted to Room store so post-heal replay stays local',
  },
  {
    suite: 'Parameterized Skill Replay',
    scenarios: 3,
    executionMode: 'Local (no LLM)',
    verification: 'Substitutes {{var}} placeholders deterministically via SemanticMatcher',
  },
  {
    suite: 'Vision Fallback (Set-of-Mark)',
    scenarios: 3,
    executionMode: 'API 30+ SoM',
    verification: 'Empty WebView, SurfaceView canvas, and 2x failed text heal escalate to Vision SoM',
  },
  {
    suite: 'SafetyGuard Enforcement',
    scenarios: 3,
    executionMode: 'Deterministic',
    verification: 'Blocks banking packages, requires confirmation on sensitive buttons and destructive pop-ups',
  },
];
