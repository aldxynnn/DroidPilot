export type AgentRunMode = 'AUTO_ACT' | 'COPILOT_GUIDE' | 'RESEARCH_COMPARE';

export type BrainGraphNode =
  | 'OBSERVE'
  | 'START_NORMALIZER'
  | 'POPUP_GUARD'
  | 'FAST_REPLAY'
  | 'AI_PLAN'
  | 'VISION_FALLBACK'
  | 'VOICE_INTERRUPT'
  | 'SCREEN_GUARDIAN'
  | 'SAFETY_GATE'
  | 'VERIFY';

export type StepTelemetrySource =
  | 'ZERO_TOKEN'
  | 'AI_PLAN'
  | 'AI_HEALED'
  | 'VISION_SOM'
  | 'VOICE_INTERRUPT'
  | 'GUARDIAN_LOCAL'
  | 'SAFETY'
  | 'RESEARCH';

export type MissionControlCommandType =
  | 'START_MISSION'
  | 'PAUSE'
  | 'RESUME'
  | 'STOP'
  | 'APPROVE_SAFETY'
  | 'IMPORT_SKILL'
  | 'VOICE_INTERRUPT'
  | 'GUARDIAN_ACTION'
  | 'PING';

export type MissionControlEventType =
  | 'HELLO'
  | 'STATE_UPDATE'
  | 'STEP_LOG'
  | 'RESEARCH_RESULT'
  | 'VOICE_INTERRUPT'
  | 'GUARDIAN_ALERT'
  | 'COMMAND_ACK'
  | 'PONG';

export type GuardianThreatType =
  | 'APK_SIDELOAD'
  | 'OTP_PIN_PHISHING'
  | 'URGENT_TRANSFER_SCAM';

export type GuardianSeverity = 'HIGH' | 'CRITICAL';

export interface VoiceInterruptPayload {
  originalGoal: string;
  correctionText: string;
  spokenAcknowledgment: string;
  interruptedStep: number;
  cancelledQueuedAction?: string | null;
  isAbortToHome: boolean;
}

export interface GuardianAlertPayload {
  alertId: string;
  threatType: GuardianThreatType;
  severity: GuardianSeverity;
  packageName: string;
  sourcePackage?: string | null;
  title: string;
  reason: string;
  resolvedAction?: 'SAFE_RETURN' | 'DISMISSED_ONCE' | null;
}

export interface UiDiffSummary {
  packageName: string;
  beforeHash: string;
  afterHash: string;
  changed: boolean;
  addedLabels: string[];
  removedLabels: string[];
  summary: string;
}

export interface ResearchFinding {
  title: string;
  sourceApp: string;
  primaryMetric: string;
  rating?: string | null;
  highlights: string[];
  deepLinkOrPackage: string;
  isTopPick: boolean;
}

export interface ResearchComparisonReport {
  query: string;
  topPickTitle: string;
  recommendationSummary: string;
  findings: ResearchFinding[];
  generatedAt: number;
}

export interface PendingSafetyPayload {
  reason: string;
  matchedKeyword?: string | null;
  targetLabel?: string | null;
  actionType?: string | null;
}

export interface MissionControlMetrics {
  currentStep: number;
  maxSteps: number;
  zeroTokenSteps: number;
  healedSteps: number;
  visionSteps: number;
  voiceInterrupts?: number;
  guardianAlerts?: number;
}

export interface MissionControlEvent {
  type: MissionControlEventType;
  timestamp: number;
  appVersion?: string;
  deviceModel?: string;
  taskRunId?: number;
  goal?: string;
  runMode?: AgentRunMode;
  status?: string;
  phase?: string;
  activeNode?: BrainGraphNode;
  targetLabel?: string;
  thought?: string;
  actionSummary?: string;
  actionType?: string;
  stepSource?: StepTelemetrySource;
  stepNumber?: number;
  durationMs?: number;
  succeeded?: boolean;
  metrics?: Partial<MissionControlMetrics>;
  pendingSafety?: PendingSafetyPayload | null;
  researchComparison?: ResearchComparisonReport | null;
  voiceInterrupt?: VoiceInterruptPayload | null;
  guardianAlert?: GuardianAlertPayload | null;
  finalSummary?: string;
  errorMessage?: string;
  command?: MissionControlCommandType;
  accepted?: boolean;
  message?: string;
  requestId?: string;
}

export interface MissionControlCommand {
  type: MissionControlCommandType;
  goal?: string;
  mode?: AgentRunMode;
  approved?: boolean;
  skillJson?: string;
  correctionText?: string;
  guardianAction?: 'SAFE_RETURN' | 'DISMISS_ONCE';
  requestId?: string;
}

export interface TelemetryLogEntry {
  id: string;
  stepNumber: number;
  timestamp: number;
  activeNode: BrainGraphNode;
  source: StepTelemetrySource;
  actionType: string;
  targetLabel: string;
  thought: string;
  durationMs: number;
  succeeded: boolean;
  frameIndex?: number;
}

export interface VisionSomMarker {
  markId: number;
  label: string;
  xPct: number;
  yPct: number;
  wPct: number;
  hPct: number;
  selected?: boolean;
}

export interface VisionSomSnapshot {
  screenLabel: string;
  reason: string;
  packageName: string;
  markers: VisionSomMarker[];
  selectedMarkId: number | null;
}

export interface SessionReplayFrame {
  frameIndex: number;
  stepNumber: number;
  timestamp: number;
  status: string;
  phase: string;
  activeNode: BrainGraphNode;
  visitedNodes: BrainGraphNode[];
  nodeHitCounts: Record<BrainGraphNode, number>;
  lastThought: string;
  lastActionSummary: string;
  metrics: MissionControlMetrics;
  uiDiff: UiDiffSummary;
  visionSnapshot: VisionSomSnapshot | null;
  researchReport: ResearchComparisonReport | null;
  pendingSafety: PendingSafetyPayload | null;
  voiceInterrupt: VoiceInterruptPayload | null;
  guardianAlert: GuardianAlertPayload | null;
  safetyDecision?: 'PENDING' | 'APPROVED' | 'DENIED' | null;
  finalSummary: string | null;
  entry: TelemetryLogEntry;
  timelineSnapshot: TelemetryLogEntry[];
}

export interface SemanticSelector {
  packageName: string;
  resourceId?: string | null;
  text?: string | null;
  contentDescription?: string | null;
  className?: string | null;
  boundsRatio?: number[];
}

export interface SkillStepJsonItem {
  orderIndex: number;
  actionType: string;
  selector: SemanticSelector;
  inputText?: string | null;
  parameterKey?: string | null;
  isSensitive: boolean;
}

export interface SkillJsonDocument {
  schemaVersion: number;
  name: string;
  description: string;
  targetPackage: string;
  steps: SkillStepJsonItem[];
}

export interface PresetSkillEntry {
  id: string;
  badge: string;
  category: 'Zero-Token' | 'Parameterized' | 'Research' | 'Vision SoM';
  estimatedTokens: string;
  parameters: string[];
  document: SkillJsonDocument;
}
