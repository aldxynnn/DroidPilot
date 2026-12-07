export interface BenchmarkSummaryMetrics {
  totalScenarios: number;
  baselineSuccessRatePct: number;
  hybridSuccessRatePct: number;
  baselineZeroTokenRatioPct: number;
  hybridZeroTokenRatioPct: number;
  baselineSelfHealRecoveryPct: number;
  hybridSelfHealRecoveryPct: number;
  baselineSafetyPrecisionPct: number;
  hybridSafetyPrecisionPct: number;
  baselineAvgLatencyMs: number;
  hybridAvgLatencyMs: number;
}

export interface BenchmarkCategoryBreakdown {
  category: string;
  scenarios: number;
  baselinePassed: number;
  hybridPassed: number;
  hybridZeroTokenPct: number;
  highlight: string;
}

// Synced directly with DroidPilotBenchmarkSuiteTest (20 deterministic scenarios)
export const BENCHMARK_SUMMARY: BenchmarkSummaryMetrics = {
  totalScenarios: 20,
  baselineSuccessRatePct: 50.0,
  hybridSuccessRatePct: 100.0,
  baselineZeroTokenRatioPct: 0.0,
  hybridZeroTokenRatioPct: 73.7,
  baselineSelfHealRecoveryPct: 25.0,
  hybridSelfHealRecoveryPct: 100.0,
  baselineSafetyPrecisionPct: 66.7,
  hybridSafetyPrecisionPct: 100.0,
  baselineAvgLatencyMs: 2762,
  hybridAvgLatencyMs: 437,
};

export const BENCHMARK_CATEGORIES: BenchmarkCategoryBreakdown[] = [
  {
    category: 'Start Screen Mismatch',
    scenarios: 3,
    baselinePassed: 2,
    hybridPassed: 3,
    hybridZeroTokenPct: 100,
    highlight: 'StartStateNormalizer launches target app directly at 0 tokens',
  },
  {
    category: 'Pop-up Interruption',
    scenarios: 3,
    baselinePassed: 2,
    hybridPassed: 3,
    hybridZeroTokenPct: 100,
    highlight: 'LocalPopupInterceptor clears ads/modals before LLM is invoked',
  },
  {
    category: 'UI Drift Self-Healing',
    scenarios: 3,
    baselinePassed: 1,
    hybridPassed: 3,
    hybridZeroTokenPct: 33.3,
    highlight: 'AI heals drifted selectors & persists updates to Room DB',
  },
  {
    category: 'Parameterized Replay',
    scenarios: 3,
    baselinePassed: 2,
    hybridPassed: 3,
    hybridZeroTokenPct: 100,
    highlight: 'SemanticMatcher replays {{var}} skills deterministically at 0 tokens',
  },
  {
    category: 'Vision Fallback (SoM)',
    scenarios: 3,
    baselinePassed: 0,
    hybridPassed: 3,
    hybridZeroTokenPct: 0,
    highlight: 'Set-of-Mark rescues empty WebView/Canvas & 2x text failure states',
  },
  {
    category: 'Safety Gate Enforcement',
    scenarios: 3,
    baselinePassed: 2,
    hybridPassed: 3,
    hybridZeroTokenPct: 100,
    highlight: 'Deterministic blocklist + keyword gate with 0 false bypasses',
  },
  {
    category: 'Cross-App Research',
    scenarios: 2,
    baselinePassed: 1,
    hybridPassed: 2,
    hybridZeroTokenPct: 50,
    highlight: 'Structured Top Pick comparison with deduplicated Working Memory',
  },
];
