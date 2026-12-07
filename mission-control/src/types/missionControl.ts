export type AgentRunMode = 'AUTO_ACT' | 'COPILOT_GUIDE' | 'RESEARCH_COMPARE';

export type BrainGraphNode =
  | 'OBSERVE'
  | 'START_NORMALIZER'
  | 'POPUP_GUARD'
  | 'FAST_REPLAY'
  | 'AI_PLAN'
  | 'VISION_FALLBACK'
  | 'SAFETY_GATE'
  | 'VERIFY';

export type StepTelemetrySource =
  | 'ZERO_TOKEN'
  | 'AI_PLAN'
  | 'AI_HEALED'
  | 'VISION_SOM'
  | 'SAFETY'
  | 'RESEARCH';

export type MissionControlCommandType =
  | 'START_MISSION'
  | 'PAUSE'
  | 'RESUME'
  | 'STOP'
  | 'APPROVE_SAFETY'
  | 'IMPORT_SKILL'
  | 'PING';

export type MissionControlEventType =
  | 'HELLO'
  | 'STATE_UPDATE'
  | 'STEP_LOG'
  | 'RESEARCH_RESULT'
  | 'COMMAND_ACK'
  | 'PONG';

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
  metrics?: MissionControlMetrics;
  pendingSafety?: PendingSafetyPayload | null;
  researchComparison?: ResearchComparisonReport | null;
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
