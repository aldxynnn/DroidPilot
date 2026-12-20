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
  | 'SAFETY';

export type MissionControlCommandType = 'PING' | 'GET_UI_SNAPSHOT';

export type MissionControlEventType =
  | 'HELLO'
  | 'STATE_UPDATE'
  | 'STEP_LOG'
  | 'UI_TREE_SNAPSHOT'
  | 'COMMAND_ACK'
  | 'PONG';

export interface UiNodePayload {
  id: number;
  role: string;
  text?: string | null;
  desc?: string | null;
  resourceId?: string | null;
  clickable?: boolean;
  editable?: boolean;
  scrollable?: boolean;
  bounds?: number[];
}

export interface CompressedScreenPayload {
  packageName: string;
  timestamp: number;
  screenHash: string;
  nodes: UiNodePayload[];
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
  uiTreeSnapshot?: CompressedScreenPayload | null;
  finalSummary?: string;
  errorMessage?: string;
  command?: MissionControlCommandType;
  accepted?: boolean;
  message?: string;
  requestId?: string;
}

export interface MissionControlCommand {
  type: MissionControlCommandType;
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
  pendingSafety: PendingSafetyPayload | null;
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
  category: 'Local' | 'Parameterized' | 'Vision SoM';
  estimatedTokens: string;
  parameters: string[];
  document: SkillJsonDocument;
}
