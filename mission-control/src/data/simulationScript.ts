import type {
  BrainGraphNode,
  GuardianAlertPayload,
  PendingSafetyPayload,
  ResearchComparisonReport,
  SessionReplayFrame,
  StepTelemetrySource,
  TelemetryLogEntry,
  UiDiffSummary,
  VisionSomSnapshot,
  VoiceInterruptPayload,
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
  uiDiff: UiDiffSummary;
  zeroTokenDelta?: number;
  healedDelta?: number;
  visionDelta?: number;
  voiceInterruptDelta?: number;
  guardianAlertDelta?: number;
  visionSnapshot?: VisionSomSnapshot;
  researchReport?: ResearchComparisonReport;
  voiceInterrupt?: VoiceInterruptPayload;
  pauseForGuardian?: GuardianAlertPayload;
  pauseForSafety?: PendingSafetyPayload;
}

export const SIMULATION_GOAL =
  'Cari TWS ANC di bawah Rp 1.5jt, tutup promo, pilih varian terbaik, bandingkan lintas toko, lalu siapkan checkout aman';

export const SIMULATION_VISION_SNAPSHOT: VisionSomSnapshot = {
  screenLabel: 'Opaque WebView Canvas — Variant & Comparison Matrix',
  reason: 'Accessibility UI tree returned 0 interactive nodes (WebView canvas); Set-of-Mark fallback activated.',
  packageName: 'com.tokopedia.tkpd',
  selectedMarkId: 4,
  markers: [
    { markId: 1, label: 'Back', xPct: 5, yPct: 7, wPct: 14, hPct: 7 },
    { markId: 2, label: 'Sort: Rating 4.9', xPct: 24, yPct: 18, wPct: 33, hPct: 8 },
    { markId: 3, label: 'Filter: Warna Hitam', xPct: 60, yPct: 18, wPct: 35, hPct: 8 },
    { markId: 4, label: 'Compare Top 3 Black ANC', xPct: 8, yPct: 44, wPct: 84, hPct: 15, selected: true },
    { markId: 5, label: 'Official Store Badge', xPct: 8, yPct: 65, wPct: 40, hPct: 11 },
    { markId: 6, label: 'Flash Promo Banner', xPct: 52, yPct: 65, wPct: 40, hPct: 11 },
  ],
};

export const SIMULATION_RESEARCH_REPORT: ResearchComparisonReport = {
  query: 'TWS ANC warna hitam di bawah Rp 1.5jt',
  topPickTitle: 'Soundcore Liberty 4 NC (Hitam)',
  recommendationSummary:
    'Top Pick (post-voice correction): Soundcore Liberty 4 NC — Midnight Black (Tokopedia) at Rp 1.099.000 with ★ 4.9 rating and adaptive -50dB ANC.',
  generatedAt: Date.now(),
  findings: [
    {
      title: 'Soundcore Liberty 4 NC (Hitam)',
      sourceApp: 'Tokopedia',
      primaryMetric: 'Rp 1.099.000',
      rating: '4.9',
      highlights: ['Midnight Black ready', 'ANC adaptif -50dB • 50 jam'],
      deepLinkOrPackage: 'com.tokopedia.tkpd',
      isTopPick: true,
    },
    {
      title: 'Galaxy Buds FE (Graphite)',
      sourceApp: 'Blibli',
      primaryMetric: 'Rp 1.199.000',
      rating: '4.7',
      highlights: ['Graphite Matte', 'Integrasi ekosistem Android'],
      deepLinkOrPackage: 'blibli.mobile.commerce',
      isTopPick: false,
    },
    {
      title: 'Sony WF-C700N (Black)',
      sourceApp: 'Shopee',
      primaryMetric: 'Rp 1.349.000',
      rating: '4.8',
      highlights: ['Warna Hitam', 'Suara vokal natural • IPX4'],
      deepLinkOrPackage: 'com.shopee.id',
      isTopPick: false,
    },
  ],
};

export const SIMULATION_VOICE_INTERRUPT: VoiceInterruptPayload = {
  originalGoal: SIMULATION_GOAL,
  correctionText: 'Tunggu, jangan yang warna putih, pilih yang warna hitam',
  spokenAcknowledgment: 'Siap, beralih ke opsi hitam.',
  interruptedStep: 4,
  cancelledQueuedAction: 'CLICK Varian Putih (Rp 1.099.000)',
  isAbortToHome: false,
};

export const SIMULATION_GUARDIAN_ALERT: GuardianAlertPayload = {
  alertId: 'grd-apk-sim-300',
  threatType: 'APK_SIDELOAD',
  severity: 'CRITICAL',
  packageName: 'com.google.android.packageinstaller',
  sourcePackage: 'com.whatsapp',
  title: 'Peringatan Sideload APK Berisiko',
  reason:
    'Terdeteksi percobaan instalasi berkas APK di luar toko resmi yang dipicu dari com.whatsapp. Analisis 100% lokal (0 token, 0 data layar dikirim ke cloud).',
  resolvedAction: null,
};

export const LIVE_SIMULATION_STEPS: SimulationTimelineStep[] = [
  {
    stepNumber: 1,
    delayMs: 850,
    durationMs: 31,
    phase: 'FAST_LOCAL',
    activeNode: 'START_NORMALIZER',
    source: 'ZERO_TOKEN',
    actionType: 'OPEN_APP',
    targetLabel: 'com.tokopedia.tkpd',
    thought:
      'StartStateNormalizer detected launcher home screen. Launching Tokopedia directly at 0 AI tokens.',
    actionSummary: 'Fast Local • OPEN_APP com.tokopedia.tkpd',
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'home_a19f',
      afterHash: 'tkpd_44c2',
      changed: true,
      addedLabels: ['Search Bar', 'Promo Modal', 'Official Store'],
      removedLabels: ['Pixel Launcher', 'Clock Widget'],
      summary: 'Launcher → Tokopedia Home (48 compressed UI nodes)',
    },
  },
  {
    stepNumber: 2,
    delayMs: 950,
    durationMs: 24,
    phase: 'FAST_LOCAL',
    activeNode: 'POPUP_GUARD',
    source: 'ZERO_TOKEN',
    actionType: 'CLICK',
    targetLabel: 'Lewati Promo',
    thought:
      'LocalPopupInterceptor caught non-sensitive flash-sale modal. Dismissed deterministically at 0 tokens.',
    actionSummary: "Fast Local • Tutup 'Lewati Promo'",
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_44c2',
      afterHash: 'tkpd_60e9',
      changed: true,
      addedLabels: ['Cari di Tokopedia', 'Kategori Elektronik'],
      removedLabels: ['Promo Flash Sale Overlay', 'Lewati Promo'],
      summary: 'Dismissed modal dialog locally (0 tokens)',
    },
  },
  {
    stepNumber: 3,
    delayMs: 980,
    durationMs: 39,
    phase: 'FAST_LOCAL',
    activeNode: 'FAST_REPLAY',
    source: 'ZERO_TOKEN',
    actionType: 'TYPE',
    targetLabel: 'Search Input',
    thought:
      'SemanticMatcher hit score 95/100 on search field. Injected parameter {{produk}} = "TWS ANC" at 0 tokens.',
    actionSummary: "0-Token • TYPE 'TWS ANC' ke Search Input",
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_60e9',
      afterHash: 'tkpd_8b31',
      changed: true,
      addedLabels: ['Varian Putih', 'Varian Hitam Matte', 'Soundcore Liberty 4 NC'],
      removedLabels: ['Trending Searches'],
      summary: 'Search results loaded with color variants',
    },
  },
  {
    stepNumber: 4,
    delayMs: 1350,
    durationMs: 14,
    phase: 'INTERRUPTED_REPLAN',
    activeNode: 'VOICE_INTERRUPT',
    source: 'VOICE_INTERRUPT',
    actionType: 'VOICE_BARGE_IN',
    targetLabel: 'Opsi Warna Hitam',
    thought:
      'True Jarvis Mid-Flight Barge-In: atomically cancelled queued CLICK "Varian Putih" before execution. TTS Ack: "Siap, beralih ke opsi hitam." Live re-plan injected without restart.',
    actionSummary: 'Re-Plan • Siap, beralih ke opsi hitam. (Queued CLICK cancelled)',
    voiceInterruptDelta: 1,
    voiceInterrupt: SIMULATION_VOICE_INTERRUPT,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_8b31',
      afterHash: 'tkpd_8b31',
      changed: false,
      addedLabels: ['LiveCorrectionContext Injected', 'TTS Ack Spoken'],
      removedLabels: ['Queued: CLICK Varian Putih'],
      summary: 'Atomic cancel before tap — kept live screen without restarting',
    },
  },
  {
    stepNumber: 5,
    delayMs: 1300,
    durationMs: 465,
    phase: 'RECOVERING',
    activeNode: 'AI_PLAN',
    source: 'AI_HEALED',
    actionType: 'CLICK',
    targetLabel: 'Varian Hitam Matte',
    thought:
      'Live Re-Plan + Self-Heal: pivoted directly to "Varian Hitam Matte" from current screen & updated drifted selector in Room DB for future 0-token replay.',
    actionSummary: 'Self-Healed • CLICK Varian Hitam Matte (Room selector updated)',
    healedDelta: 1,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_8b31',
      afterHash: 'tkpd_91da',
      changed: true,
      addedLabels: ['Selected: Midnight Black', 'Stok Tersedia', 'Compare Offers'],
      removedLabels: ['Selected: Porcelain White'],
      summary: 'Variant pivoted to Midnight Black seamlessly',
    },
  },
  {
    stepNumber: 6,
    delayMs: 1250,
    durationMs: 11,
    phase: 'SCREEN_GUARDIAN',
    activeNode: 'SCREEN_GUARDIAN',
    source: 'GUARDIAN_LOCAL',
    actionType: 'GUARDIAN_SHIELD',
    targetLabel: 'com.google.android.packageinstaller',
    thought:
      'Zero-Token Screen Guardian intercepted an incoming suspicious .apk sideload triggered from com.whatsapp (0 tokens, 0 bytes sent to cloud). Waiting for operator decision.',
    actionSummary: 'Guardian 0-Token • Blocked suspicious APK sideload from WhatsApp',
    guardianAlertDelta: 1,
    pauseForGuardian: SIMULATION_GUARDIAN_ALERT,
    uiDiff: {
      packageName: 'com.google.android.packageinstaller',
      beforeHash: 'tkpd_91da',
      afterHash: 'pkg_scam_09f',
      changed: true,
      addedLabels: ['Guardian Privacy Shield Overlay', 'Kembali Aman', 'Abaikan Sekali'],
      removedLabels: ['Hidden Sideload Prompt'],
      summary: 'Anti-Scam APK Shield activated locally at 0 tokens',
    },
  },
  {
    stepNumber: 7,
    delayMs: 1400,
    durationMs: 740,
    phase: 'VISION_FALLBACK',
    activeNode: 'VISION_FALLBACK',
    source: 'VISION_SOM',
    actionType: 'CLICK',
    targetLabel: '[4] Compare Top 3 Black ANC',
    thought:
      'WebView returned 0 clickable Accessibility nodes. Captured API 30+ screenshot, overlaid Set-of-Mark [1]..[6], and tapped marker [4] at (540, 1068).',
    actionSummary: 'Vision SoM • CLICK Marker [4] Compare Top 3 Black ANC',
    visionDelta: 1,
    visionSnapshot: SIMULATION_VISION_SNAPSHOT,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_91da',
      afterHash: 'tkpd_som_7c',
      changed: true,
      addedLabels: ['Set-of-Mark [1..6]', 'Gesture Tap (540, 1068)'],
      removedLabels: ['Opaque WebView Fallback'],
      summary: 'Multimodal Vision SoM unlocked opaque WebView matrix',
    },
  },
  {
    stepNumber: 8,
    delayMs: 1250,
    durationMs: 390,
    phase: 'RESEARCHING',
    activeNode: 'VERIFY',
    source: 'RESEARCH',
    actionType: 'DONE',
    targetLabel: '3 Black ANC Offers',
    thought:
      'ResearchWorkingMemory deduplicated 3 Midnight Black ANC earbuds across Tokopedia, Blibli, and Shopee. Ranked Soundcore Liberty 4 NC as ★ TOP PICK.',
    actionSummary: 'Research • Top Pick: Soundcore Liberty 4 NC (Hitam) Rp 1.099.000',
    researchReport: SIMULATION_RESEARCH_REPORT,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_som_7c',
      afterHash: 'tkpd_cmp_2e',
      changed: true,
      addedLabels: ['★ TOP PICK: Liberty 4 NC', 'Floating Comparison Card'],
      removedLabels: ['Raw Product Grid'],
      summary: 'Cross-App Research ranked 3 black ANC models',
    },
  },
  {
    stepNumber: 9,
    delayMs: 1150,
    durationMs: 16,
    phase: 'SAFETY_PAUSE',
    activeNode: 'SAFETY_GATE',
    source: 'SAFETY',
    actionType: 'ASK_CONFIRMATION',
    targetLabel: 'Bayar Sekarang — Rp 1.099.000',
    thought:
      'SafetyGuard deterministic keyword firewall intercepted high-risk action ("bayar"). Execution halted until explicit human approval.',
    actionSummary: 'Safety Pause • Waiting for human operator approval',
    pauseForSafety: {
      reason:
        "Tombol 'Bayar Sekarang — Rp 1.099.000' mengandung kata sensitif 'bayar'. Konfirmasi operator diperlukan sebelum melanjutkan.",
      matchedKeyword: 'bayar',
      targetLabel: 'Bayar Sekarang — Rp 1.099.000',
      actionType: 'CLICK',
    },
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_cmp_2e',
      afterHash: 'tkpd_pay_ff',
      changed: true,
      addedLabels: ['Safety Gate Firewall Pause', 'Approve / Deny Controls'],
      removedLabels: [],
      summary: 'Keyword gate intercepted payment button deterministically',
    },
  },
  {
    stepNumber: 10,
    delayMs: 900,
    durationMs: 34,
    phase: 'COMPLETED',
    activeNode: 'VERIFY',
    source: 'ZERO_TOKEN',
    actionType: 'DONE',
    targetLabel: 'Mission Verified',
    thought:
      'Operator approved Safety Gate. ActionVerificationEngine confirmed UI transition & stored complete v3.0 audit trail.',
    actionSummary:
      'Verified • Completed (4 0-Token, 1 Voice Barge-In, 1 Guardian Shield, 1 Self-Heal, 1 Vision SoM)',
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.tokopedia.tkpd',
      beforeHash: 'tkpd_pay_ff',
      afterHash: 'tkpd_ok_100',
      changed: true,
      addedLabels: ['Order Ready', 'Audit Trail Stored'],
      removedLabels: ['Safety Gate Pause'],
      summary: 'Post-action UI diff verified cleanly',
    },
  },
];

export const INITIAL_NODE_HIT_COUNTS: Record<BrainGraphNode, number> = {
  OBSERVE: 0,
  START_NORMALIZER: 0,
  POPUP_GUARD: 0,
  FAST_REPLAY: 0,
  AI_PLAN: 0,
  VISION_FALLBACK: 0,
  VOICE_INTERRUPT: 0,
  SCREEN_GUARDIAN: 0,
  SAFETY_GATE: 0,
  VERIFY: 0,
};

/**
 * Generates a full deterministic set of Time-Travel Replay frames for instant studio inspection.
 */
export function buildShowcaseReplayFrames(): SessionReplayFrame[] {
  const frames: SessionReplayFrame[] = [];
  const baseTs = Date.now() - LIVE_SIMULATION_STEPS.length * 1400;
  let visited: BrainGraphNode[] = ['OBSERVE'];
  let hitCounts: Record<BrainGraphNode, number> = { ...INITIAL_NODE_HIT_COUNTS, OBSERVE: 1 };
  let zeroTokenSteps = 0;
  let healedSteps = 0;
  let visionSteps = 0;
  let voiceInterrupts = 0;
  let guardianAlerts = 0;
  let latestVision: VisionSomSnapshot | null = null;
  let latestResearch: ResearchComparisonReport | null = null;
  let latestVoice: VoiceInterruptPayload | null = null;
  let timeline: TelemetryLogEntry[] = [];

  LIVE_SIMULATION_STEPS.forEach((step, idx) => {
    const ts = baseTs + (idx + 1) * 1400;
    zeroTokenSteps += step.zeroTokenDelta ?? 0;
    healedSteps += step.healedDelta ?? 0;
    visionSteps += step.visionDelta ?? 0;
    voiceInterrupts += step.voiceInterruptDelta ?? 0;
    guardianAlerts += step.guardianAlertDelta ?? 0;
    if (!visited.includes(step.activeNode)) {
      visited = [...visited, step.activeNode];
    }
    hitCounts = {
      ...hitCounts,
      [step.activeNode]: (hitCounts[step.activeNode] ?? 0) + 1,
    };
    if (step.visionSnapshot) latestVision = step.visionSnapshot;
    if (step.researchReport) latestResearch = step.researchReport;
    if (step.voiceInterrupt) latestVoice = step.voiceInterrupt;

    const entry: TelemetryLogEntry = {
      id: `replay-${step.stepNumber}-${idx}`,
      stepNumber: step.stepNumber,
      timestamp: ts,
      activeNode: step.activeNode,
      source: step.source,
      actionType: step.actionType,
      targetLabel: step.targetLabel,
      thought: step.thought,
      durationMs: step.durationMs,
      succeeded: true,
      frameIndex: idx,
    };
    timeline = [entry, ...timeline];

    const isDone = step.phase === 'COMPLETED';
    const status = step.pauseForSafety
      ? 'WAITING_CONFIRMATION'
      : step.pauseForGuardian
        ? 'GUARDIAN_ALERT'
        : isDone
          ? 'COMPLETED'
          : 'RUNNING';

    frames.push({
      frameIndex: idx,
      stepNumber: step.stepNumber,
      timestamp: ts,
      status,
      phase: step.phase,
      activeNode: step.activeNode,
      visitedNodes: [...visited],
      nodeHitCounts: { ...hitCounts },
      lastThought: step.thought,
      lastActionSummary: step.actionSummary,
      metrics: {
        currentStep: step.stepNumber,
        maxSteps: LIVE_SIMULATION_STEPS.length,
        zeroTokenSteps,
        healedSteps,
        visionSteps,
        voiceInterrupts,
        guardianAlerts,
      },
      uiDiff: step.uiDiff,
      visionSnapshot: latestVision,
      researchReport: latestResearch,
      pendingSafety: step.pauseForSafety ?? null,
      voiceInterrupt: step.voiceInterrupt ?? latestVoice,
      guardianAlert: step.pauseForGuardian ?? null,
      safetyDecision: step.pauseForSafety ? 'PENDING' : isDone ? 'APPROVED' : null,
      finalSummary: isDone
        ? 'True Jarvis v3.0 Session Complete: 4 0-Token steps, 1 Mid-Flight Voice Interrupt (atomic cancel + live re-plan), 1 Zero-Token Anti-Scam Guardian Shield block, 1 AI Self-Heal, 1 Vision SoM rescue, and 1 Safety Gate approval.'
        : null,
      entry,
      timelineSnapshot: [...timeline],
    });
  });

  return frames;
}
