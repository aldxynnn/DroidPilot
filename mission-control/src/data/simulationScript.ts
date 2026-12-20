import type {
  BrainGraphNode,
  CompressedScreenPayload,
  PendingSafetyPayload,
  SessionReplayFrame,
  StepTelemetrySource,
  TelemetryLogEntry,
  UiDiffSummary,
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
  uiDiff: UiDiffSummary;
  zeroTokenDelta?: number;
  healedDelta?: number;
  visionDelta?: number;
  visionSnapshot?: VisionSomSnapshot;
  pauseForSafety?: PendingSafetyPayload;
}

export const SIMULATION_GOAL =
  'Buka Settings, tutup pop-up promo jika ada, cari Battery, dan konfirmasi sebelum tindakan sensitif';

export const SIMULATION_UI_TREE_SNAPSHOT: CompressedScreenPayload = {
  packageName: 'com.android.settings',
  timestamp: Date.now(),
  screenHash: 'settings_8b31e2a0',
  nodes: [
    { id: 1, role: 'TextView', text: 'Settings', bounds: [48, 120, 420, 210] },
    {
      id: 2,
      role: 'EditText',
      text: 'Search settings',
      resourceId: 'com.android.settings:id/search_action_bar',
      clickable: true,
      editable: true,
      bounds: [48, 240, 1032, 360],
    },
    {
      id: 3,
      role: 'TextView',
      text: 'Network & internet',
      resourceId: 'android:id/title',
      clickable: true,
      bounds: [160, 420, 980, 520],
    },
    {
      id: 4,
      role: 'TextView',
      text: 'Battery',
      resourceId: 'android:id/title',
      clickable: true,
      bounds: [160, 560, 980, 660],
    },
    {
      id: 5,
      role: 'TextView',
      text: 'Storage',
      resourceId: 'android:id/title',
      clickable: true,
      bounds: [160, 700, 980, 800],
    },
    {
      id: 6,
      role: 'RecyclerView',
      desc: 'Settings list',
      scrollable: true,
      bounds: [0, 390, 1080, 2240],
    },
  ],
};

export const SIMULATION_VISION_SNAPSHOT: VisionSomSnapshot = {
  screenLabel: 'Opaque WebView Canvas',
  reason: 'Accessibility UI tree returned 0 interactive nodes (WebView canvas); Set-of-Mark fallback activated.',
  packageName: 'com.example.webview',
  selectedMarkId: 4,
  markers: [
    { markId: 1, label: 'Back', xPct: 5, yPct: 7, wPct: 14, hPct: 7 },
    { markId: 2, label: 'Settings Tab', xPct: 24, yPct: 18, wPct: 33, hPct: 8 },
    { markId: 3, label: 'Battery Detail', xPct: 60, yPct: 18, wPct: 35, hPct: 8 },
    { markId: 4, label: 'Continue', xPct: 8, yPct: 44, wPct: 84, hPct: 15, selected: true },
    { markId: 5, label: 'Help', xPct: 8, yPct: 65, wPct: 40, hPct: 11 },
    { markId: 6, label: 'Dismiss', xPct: 52, yPct: 65, wPct: 40, hPct: 11 },
  ],
};

export const LIVE_SIMULATION_STEPS: SimulationTimelineStep[] = [
  {
    stepNumber: 1,
    delayMs: 850,
    durationMs: 32,
    phase: 'FAST_LOCAL',
    activeNode: 'START_NORMALIZER',
    source: 'ZERO_TOKEN',
    actionType: 'OPEN_APP',
    targetLabel: 'com.android.settings',
    thought: 'StartStateNormalizer detected launcher home screen. Launching target app locally without calling LLM.',
    actionSummary: 'Local • OPEN_APP com.android.settings',
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.android.settings',
      beforeHash: 'home_a19f',
      afterHash: 'sett_44c2',
      changed: true,
      addedLabels: ['Search settings', 'Network & internet', 'Battery'],
      removedLabels: ['Launcher', 'Clock Widget'],
      summary: 'Launcher → Settings Home (compressed UI tree <= 60 nodes)',
    },
  },
  {
    stepNumber: 2,
    delayMs: 900,
    durationMs: 22,
    phase: 'FAST_LOCAL',
    activeNode: 'POPUP_GUARD',
    source: 'ZERO_TOKEN',
    actionType: 'CLICK',
    targetLabel: 'Not now',
    thought: 'LocalPopupInterceptor matched a non-sensitive modal prompt and dismissed it deterministically.',
    actionSummary: "Local • Dismiss 'Not now'",
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.android.settings',
      beforeHash: 'sett_44c2',
      afterHash: 'sett_60e9',
      changed: true,
      addedLabels: ['Search settings', 'Battery'],
      removedLabels: ['Modal Prompt', 'Not now'],
      summary: 'Dismissed benign modal locally',
    },
  },
  {
    stepNumber: 3,
    delayMs: 950,
    durationMs: 38,
    phase: 'FAST_LOCAL',
    activeNode: 'FAST_REPLAY',
    source: 'ZERO_TOKEN',
    actionType: 'TYPE',
    targetLabel: 'Search settings',
    thought: 'SemanticMatcher resolved the search input from stored Skill step and injected {{query}} = "Battery".',
    actionSummary: "Local Replay • TYPE 'Battery' into Search settings",
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.android.settings',
      beforeHash: 'sett_60e9',
      afterHash: 'sett_8b31',
      changed: true,
      addedLabels: ['Power Usage', 'Battery Saver'],
      removedLabels: ['Recent Searches'],
      summary: 'Injected parameter {{query}} = Battery locally',
    },
  },
  {
    stepNumber: 4,
    delayMs: 1150,
    durationMs: 420,
    phase: 'RECOVERING',
    activeNode: 'AI_PLAN',
    source: 'AI_HEALED',
    actionType: 'CLICK',
    targetLabel: 'Power Usage',
    thought: 'Saved selector "Battery" drifted to "Power Usage". AI self-healing found the replacement and updated Room DB.',
    actionSummary: 'Self-Healed • CLICK Power Usage (Room selector updated)',
    healedDelta: 1,
    uiDiff: {
      packageName: 'com.android.settings',
      beforeHash: 'sett_8b31',
      afterHash: 'sett_91da',
      changed: true,
      addedLabels: ['Power Usage Detail', 'Screen Time'],
      removedLabels: ['Search Results'],
      summary: 'Updated drifted selector in Room DB for future local replay',
    },
  },
  {
    stepNumber: 5,
    delayMs: 1200,
    durationMs: 680,
    phase: 'VISION_FALLBACK',
    activeNode: 'VISION_FALLBACK',
    source: 'VISION_SOM',
    actionType: 'CLICK',
    targetLabel: '[4] Continue',
    thought: 'Opaque WebView exposed 0 interactive accessibility nodes. Escalated to API 30+ Set-of-Mark screenshot [1..6].',
    actionSummary: 'Vision SoM • CLICK Marker [4] Continue',
    visionDelta: 1,
    visionSnapshot: SIMULATION_VISION_SNAPSHOT,
    uiDiff: {
      packageName: 'com.example.webview',
      beforeHash: 'web_00a1',
      afterHash: 'web_som_7c',
      changed: true,
      addedLabels: ['Set-of-Mark [1..6]', 'Gesture Tap'],
      removedLabels: ['Opaque WebView'],
      summary: 'Vision SoM fallback tapped marker [4]',
    },
  },
  {
    stepNumber: 6,
    delayMs: 1050,
    durationMs: 14,
    phase: 'SAFETY_PAUSE',
    activeNode: 'SAFETY_GATE',
    source: 'SAFETY',
    actionType: 'ASK_CONFIRMATION',
    targetLabel: 'Konfirmasi Hapus Data',
    thought: 'SafetyGuard keyword gate matched sensitive term "hapus". Waiting for on-device human confirmation.',
    actionSummary: 'Safety Gate • Paused for on-device operator confirmation',
    pauseForSafety: {
      reason: "Tombol 'Konfirmasi Hapus Data' mengandung kata sensitif 'hapus'. Konfirmasi manusia diperlukan di perangkat.",
      matchedKeyword: 'hapus',
      targetLabel: 'Konfirmasi Hapus Data',
      actionType: 'CLICK',
    },
    uiDiff: {
      packageName: 'com.example.webview',
      beforeHash: 'web_som_7c',
      afterHash: 'web_safe_ff',
      changed: true,
      addedLabels: ['Safety Gate Pause'],
      removedLabels: [],
      summary: 'Keyword gate halted execution deterministically',
    },
  },
  {
    stepNumber: 7,
    delayMs: 850,
    durationMs: 28,
    phase: 'COMPLETED',
    activeNode: 'VERIFY',
    source: 'ZERO_TOKEN',
    actionType: 'DONE',
    targetLabel: 'Mission Verified',
    thought: 'Operator approved action locally. ActionVerificationEngine verified screenHash transition.',
    actionSummary: 'Verified • Completed (4 Local, 1 AI Healed, 1 Vision SoM)',
    zeroTokenDelta: 1,
    uiDiff: {
      packageName: 'com.example.webview',
      beforeHash: 'web_safe_ff',
      afterHash: 'web_done_01',
      changed: true,
      addedLabels: ['Task Complete', 'Room Audit Log'],
      removedLabels: ['Safety Gate Pause'],
      summary: 'Post-action UI diff verified',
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
  SAFETY_GATE: 0,
  VERIFY: 0,
};

export function buildShowcaseReplayFrames(): SessionReplayFrame[] {
  const frames: SessionReplayFrame[] = [];
  const baseTs = Date.now() - LIVE_SIMULATION_STEPS.length * 1200;
  let visited: BrainGraphNode[] = ['OBSERVE'];
  let hitCounts: Record<BrainGraphNode, number> = { ...INITIAL_NODE_HIT_COUNTS, OBSERVE: 1 };
  let zeroTokenSteps = 0;
  let healedSteps = 0;
  let visionSteps = 0;
  let latestVision: VisionSomSnapshot | null = null;
  let timeline: TelemetryLogEntry[] = [];

  LIVE_SIMULATION_STEPS.forEach((step, idx) => {
    const ts = baseTs + (idx + 1) * 1200;
    zeroTokenSteps += step.zeroTokenDelta ?? 0;
    healedSteps += step.healedDelta ?? 0;
    visionSteps += step.visionDelta ?? 0;
    if (!visited.includes(step.activeNode)) {
      visited = [...visited, step.activeNode];
    }
    hitCounts = {
      ...hitCounts,
      [step.activeNode]: (hitCounts[step.activeNode] ?? 0) + 1,
    };
    if (step.visionSnapshot) latestVision = step.visionSnapshot;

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
    const status = step.pauseForSafety ? 'WAITING_CONFIRMATION' : isDone ? 'COMPLETED' : 'RUNNING';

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
      },
      uiDiff: step.uiDiff,
      visionSnapshot: latestVision,
      pendingSafety: step.pauseForSafety ?? null,
      safetyDecision: step.pauseForSafety ? 'PENDING' : isDone ? 'APPROVED' : null,
      finalSummary: isDone
        ? 'Simulation complete: 4 local steps, 1 AI self-healed selector, 1 Vision SoM fallback, and 1 Safety Gate confirmation pause.'
        : null,
      entry,
      timelineSnapshot: [...timeline],
    });
  });

  return frames;
}
