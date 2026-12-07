import type {
  BrainGraphNode,
  PendingSafetyPayload,
  ResearchComparisonReport,
  StepTelemetrySource,
  VisionSomSnapshot,
} from '../types/missionControl';

export interface SimulationTimelineStep {
  stepNumber: number;
  delayMs: number;
  durationMs: number;
  phase: string;
  activeNode: BrainGraphNode;
  source: StepTelemetrySource;
  actionType: string;
  targetLabel: string;
  thought: string;
  actionSummary: string;
  zeroTokenDelta?: number;
  healedDelta?: number;
  visionDelta?: number;
  visionSnapshot?: VisionSomSnapshot;
  researchReport?: ResearchComparisonReport;
  pauseForSafety?: PendingSafetyPayload;
}

export const SIMULATION_GOAL =
  'Bandingkan hotel bintang 4 di Yogyakarta malam ini, tutup promo, pilih Top Pick, lalu siapkan checkout aman';

export const SIMULATION_VISION_SNAPSHOT: VisionSomSnapshot = {
  screenLabel: 'Opaque WebView Canvas — Booking Matrix',
  reason: 'Accessibility UI tree returned 0 interactive nodes (WebView canvas); Set-of-Mark fallback activated.',
  packageName: 'com.traveloka.android',
  selectedMarkId: 4,
  markers: [
    { markId: 1, label: 'Back', xPct: 5, yPct: 7, wPct: 14, hPct: 7 },
    { markId: 2, label: 'Sort: Rating', xPct: 24, yPct: 18, wPct: 33, hPct: 8 },
    { markId: 3, label: 'Filter: Free Breakfast', xPct: 60, yPct: 18, wPct: 35, hPct: 8 },
    { markId: 4, label: 'Compare Top 3 Offers', xPct: 8, yPct: 44, wPct: 84, hPct: 15, selected: true },
    { markId: 5, label: 'Map Canvas Toggle', xPct: 8, yPct: 65, wPct: 40, hPct: 11 },
    { markId: 6, label: 'Promo Banner', xPct: 52, yPct: 65, wPct: 40, hPct: 11 },
  ],
};

export const SIMULATION_RESEARCH_REPORT: ResearchComparisonReport = {
  query: 'Hotel bintang 4 Yogyakarta malam ini',
  topPickTitle: 'Artotel Suites Bianti',
  recommendationSummary:
    'Top Pick: Artotel Suites Bianti (Traveloka) at Rp 845.000/night with ★ 4.8 rating — Rp 115.000 cheaper than Harper Malioboro with free breakfast for 2.',
  generatedAt: Date.now(),
  findings: [
    {
      title: 'Artotel Suites Bianti',
      sourceApp: 'Traveloka',
      primaryMetric: 'Rp 845.000/mlm',
      rating: '4.8',
      highlights: ['Sarapan gratis 2 org', 'Kolam renang & pusat kota'],
      deepLinkOrPackage: 'com.traveloka.android',
      isTopPick: true,
    },
    {
      title: 'Swiss-Belboutique',
      sourceApp: 'Google Maps',
      primaryMetric: 'Rp 910.000/mlm',
      rating: '4.6',
      highlights: ['Rooftop pool', 'Check-in cepat 24 jam'],
      deepLinkOrPackage: 'com.google.android.apps.maps',
      isTopPick: false,
    },
    {
      title: 'Harper Malioboro',
      sourceApp: 'Tiket.com',
      primaryMetric: 'Rp 960.000/mlm',
      rating: '4.7',
      highlights: ['5 menit ke Tugu', 'Refund fleksibel'],
      deepLinkOrPackage: 'com.tiket.gits',
      isTopPick: false,
    },
  ],
};

export const LIVE_SIMULATION_STEPS: SimulationTimelineStep[] = [
  {
    stepNumber: 1,
    delayMs: 900,
    durationMs: 34,
    phase: 'FAST_LOCAL',
    activeNode: 'START_NORMALIZER',
    source: 'ZERO_TOKEN',
    actionType: 'OPEN_APP',
    targetLabel: 'com.traveloka.android',
    thought: 'StartStateNormalizer detected launcher home screen. Launching Traveloka directly at 0 AI tokens.',
    actionSummary: 'Fast Local • OPEN_APP com.traveloka.android',
    zeroTokenDelta: 1,
  },
  {
    stepNumber: 2,
    delayMs: 1150,
    durationMs: 26,
    phase: 'FAST_LOCAL',
    activeNode: 'POPUP_GUARD',
    source: 'ZERO_TOKEN',
    actionType: 'CLICK',
    targetLabel: 'Lewati Promo',
    thought: 'LocalPopupInterceptor caught non-sensitive flash-sale modal. Dismissed deterministically at 0 tokens.',
    actionSummary: "Fast Local • Tutup 'Lewati Promo'",
    zeroTokenDelta: 1,
  },
  {
    stepNumber: 3,
    delayMs: 1100,
    durationMs: 42,
    phase: 'FAST_LOCAL',
    activeNode: 'FAST_REPLAY',
    source: 'ZERO_TOKEN',
    actionType: 'TYPE',
    targetLabel: 'Search Destination',
    thought: 'SemanticMatcher hit score 94/100 on search field. Injected parameter {{kota}} = "Yogyakarta" at 0 tokens.',
    actionSummary: "0-Token • TYPE 'Yogyakarta' ke Search Destination",
    zeroTokenDelta: 1,
  },
  {
    stepNumber: 4,
    delayMs: 1450,
    durationMs: 520,
    phase: 'RECOVERING',
    activeNode: 'AI_PLAN',
    source: 'AI_HEALED',
    actionType: 'CLICK',
    targetLabel: 'Cari Hotel Tersedia',
    thought:
      'UI drift detected: resourceId btn_search_old missing after app update. AI Self-Healed to "Cari Hotel Tersedia" & persisted new selector to Room DB.',
    actionSummary: 'Self-Healed • CLICK Cari Hotel Tersedia (Room selector updated)',
    healedDelta: 1,
  },
  {
    stepNumber: 5,
    delayMs: 1650,
    durationMs: 790,
    phase: 'VISION_FALLBACK',
    activeNode: 'VISION_FALLBACK',
    source: 'VISION_SOM',
    actionType: 'CLICK',
    targetLabel: '[4] Compare Top 3 Offers',
    thought:
      'WebView returned 0 clickable Accessibility nodes. Captured API 30+ screenshot, overlaid Set-of-Mark [1]..[6], and selected marker [4] at (540, 1068).',
    actionSummary: 'Vision SoM • CLICK Marker [4] Compare Top 3 Offers',
    visionDelta: 1,
    visionSnapshot: SIMULATION_VISION_SNAPSHOT,
  },
  {
    stepNumber: 6,
    delayMs: 1400,
    durationMs: 410,
    phase: 'RESEARCHING',
    activeNode: 'VERIFY',
    source: 'RESEARCH',
    actionType: 'DONE',
    targetLabel: '3 Cross-App Offers',
    thought:
      'ResearchWorkingMemory deduplicated 3 hotel offers across Traveloka, Google Maps, and Tiket.com. Ranked Artotel Suites Bianti as ★ TOP PICK.',
    actionSummary: 'Research • Top Pick: Artotel Suites Bianti (Rp 845.000/mlm)',
    researchReport: SIMULATION_RESEARCH_REPORT,
  },
  {
    stepNumber: 7,
    delayMs: 1200,
    durationMs: 18,
    phase: 'SAFETY_PAUSE',
    activeNode: 'SAFETY_GATE',
    source: 'SAFETY',
    actionType: 'ASK_CONFIRMATION',
    targetLabel: 'Bayar Sekarang — Rp 845.000',
    thought:
      'SafetyGuard deterministic keyword firewall intercepted high-risk action ("bayar"). Execution halted until explicit operator approval.',
    actionSummary: 'Safety Pause • Waiting for human operator approval',
    pauseForSafety: {
      reason:
        "Tombol 'Bayar Sekarang — Rp 845.000' mengandung kata sensitif 'bayar'. Konfirmasi operator diperlukan sebelum melanjutkan.",
      matchedKeyword: 'bayar',
      targetLabel: 'Bayar Sekarang — Rp 845.000',
      actionType: 'CLICK',
    },
  },
  {
    stepNumber: 8,
    delayMs: 950,
    durationMs: 38,
    phase: 'COMPLETED',
    activeNode: 'VERIFY',
    source: 'ZERO_TOKEN',
    actionType: 'DONE',
    targetLabel: 'Order Verified',
    thought:
      'Operator approved Safety Gate. ActionVerificationEngine confirmed UI transition & logged full audit trail to Room DB.',
    actionSummary: 'Verified • Mission completed safely (4 0-Token, 1 Self-Healed, 1 Vision SoM)',
    zeroTokenDelta: 1,
  },
];
