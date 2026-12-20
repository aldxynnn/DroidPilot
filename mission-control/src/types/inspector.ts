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

export type InspectorMode = 'sample' | 'live';

export type ConnectionStatus = 'disconnected' | 'connecting' | 'connected' | 'error';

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

export interface VisionSomMarker {
  markId: number;
  label: string;
  xPct: number;
  yPct: number;
  wPct: number;
  hPct: number;
  bounds: [number, number, number, number];
  selected?: boolean;
}

export interface VisionSomSnapshot {
  packageName: string;
  reason: string;
  width: number;
  height: number;
  selectedMarkId: number;
  markers: VisionSomMarker[];
}

export interface TraceStep {
  id: string;
  stepNumber: number;
  timestamp: number;
  phase: string;
  activeNode: BrainGraphNode;
  source: StepTelemetrySource;
  actionType: string;
  targetLabel: string;
  thought: string;
  durationMs: number;
  succeeded: boolean;
  screenHashBefore: string;
  screenHashAfter: string;
  summary: string;
  uiSnapshot: CompressedScreenPayload | null;
  visionSnapshot: VisionSomSnapshot | null;
  pendingSafety: PendingSafetyPayload | null;
}

export interface InspectorNotice {
  tone: 'info' | 'ok' | 'error';
  message: string;
}

export interface InspectorState {
  mode: InspectorMode;
  connectionStatus: ConnectionStatus;
  connectionError: string | null;
  agentError: string | null;
  wsPort: string;
  sessionToken: string;
  deviceModel: string;
  goal: string;
  runStatus: string;
  phase: string;
  metrics: MissionControlMetrics;
  steps: TraceStep[];
  selectedStepIndex: number | null;
  latestUiSnapshot: CompressedScreenPayload | null;
  livePendingSafety: PendingSafetyPayload | null;
  lastThought: string;
  finalSummary: string | null;
  notice: InspectorNotice | null;
}
