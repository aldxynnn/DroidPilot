import {
  SAMPLE_TRACE_DEVICE,
  SAMPLE_TRACE_GOAL,
  SAMPLE_TRACE_STEPS,
} from './sampleTrace';
import type {
  InspectorMode,
  InspectorNotice,
  InspectorState,
  MissionControlEvent,
  MissionControlMetrics,
  TraceStep,
} from '../types/inspector';

export type InspectorAction =
  | { type: 'SET_MODE'; mode: InspectorMode }
  | { type: 'SELECT_STEP'; index: number }
  | { type: 'STEP_BY'; delta: -1 | 1 }
  | { type: 'SET_PORT'; port: string }
  | { type: 'SET_TOKEN'; token: string }
  | { type: 'CONNECT_START'; port: string; token: string }
  | { type: 'CONNECT_OPEN'; port: string }
  | { type: 'CONNECT_ERROR'; message: string }
  | { type: 'CONNECT_CLOSE'; clean: boolean; code: number }
  | { type: 'DISCONNECT' }
  | { type: 'BRIDGE_EVENT'; event: MissionControlEvent }
  | { type: 'RESET_LIVE_TRACE' }
  | { type: 'SET_NOTICE'; notice: InspectorNotice | null };

const EMPTY_METRICS: MissionControlMetrics = {
  currentStep: 0,
  maxSteps: 15,
  zeroTokenSteps: 0,
  healedSteps: 0,
  visionSteps: 0,
};

function toSafeInt(value: unknown, fallback: number): number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0
    ? Math.trunc(value)
    : fallback;
}

function mergeMetrics(
  incoming: Partial<MissionControlMetrics> | undefined | null,
  fallback: MissionControlMetrics,
): MissionControlMetrics {
  const maxSteps = toSafeInt(incoming?.maxSteps, fallback.maxSteps);
  return {
    currentStep: toSafeInt(incoming?.currentStep, fallback.currentStep),
    maxSteps: maxSteps > 0 ? maxSteps : 15,
    zeroTokenSteps: toSafeInt(incoming?.zeroTokenSteps, fallback.zeroTokenSteps),
    healedSteps: toSafeInt(incoming?.healedSteps, fallback.healedSteps),
    visionSteps: toSafeInt(incoming?.visionSteps, fallback.visionSteps),
  };
}

export function createSampleState(preferredStepIndex = 5): InspectorState {
  const clampedIdx = Math.max(0, Math.min(SAMPLE_TRACE_STEPS.length - 1, preferredStepIndex));
  const selected = SAMPLE_TRACE_STEPS[clampedIdx];
  return {
    mode: 'sample',
    connectionStatus: 'disconnected',
    connectionError: null,
    wsPort: '8765',
    sessionToken: '',
    deviceModel: SAMPLE_TRACE_DEVICE,
    goal: SAMPLE_TRACE_GOAL,
    runStatus: 'WAITING_CONFIRMATION',
    phase: selected.phase,
    metrics: {
      currentStep: SAMPLE_TRACE_STEPS.length,
      maxSteps: SAMPLE_TRACE_STEPS.length,
      zeroTokenSteps: 4,
      healedSteps: 1,
      visionSteps: 1,
    },
    steps: SAMPLE_TRACE_STEPS,
    selectedStepIndex: clampedIdx,
    latestUiSnapshot: selected.uiSnapshot,
    livePendingSafety: null,
    lastThought: selected.thought,
    finalSummary: SAMPLE_TRACE_STEPS[SAMPLE_TRACE_STEPS.length - 1].summary,
    notice: null,
  };
}

export function createEmptyLiveState(port = '8765', token = ''): InspectorState {
  return {
    mode: 'live',
    connectionStatus: 'disconnected',
    connectionError: null,
    wsPort: port,
    sessionToken: token,
    deviceModel: 'Android Device (not connected)',
    goal: '',
    runStatus: 'IDLE',
    phase: 'IDLE',
    metrics: { ...EMPTY_METRICS },
    steps: [],
    selectedStepIndex: null,
    latestUiSnapshot: null,
    livePendingSafety: null,
    lastThought: 'Waiting for read-only telemetry from 127.0.0.1 loopback bridge.',
    finalSummary: null,
    notice: null,
  };
}

function reduceBridgeEvent(state: InspectorState, event: MissionControlEvent): InspectorState {
  if (event.type === 'PONG') {
    return {
      ...state,
      notice: {
        tone: 'ok',
        message: `PONG received from ${event.deviceModel || 'Android'} (v${event.appVersion || '1.0.0'}).`,
      },
    };
  }

  if (event.type === 'COMMAND_ACK') {
    return {
      ...state,
      notice: {
        tone: event.accepted ? 'ok' : 'error',
        message: event.message || (event.accepted ? 'Command accepted.' : 'Command rejected by read-only bridge.'),
      },
    };
  }

  if (event.type === 'HELLO') {
    return {
      ...state,
      deviceModel: event.deviceModel || state.deviceModel,
      lastThought: event.message || state.lastThought,
    };
  }

  if (event.type === 'UI_TREE_SNAPSHOT') {
    if (!event.uiTreeSnapshot) {
      return {
        ...state,
        notice: {
          tone: 'error',
          message: event.message || 'AccessibilityService did not return a UI tree snapshot.',
        },
      };
    }
    const snapshot = event.uiTreeSnapshot;
    const updatedSteps = state.steps.length > 0 && state.selectedStepIndex !== null
      ? state.steps.map((step, idx) =>
          idx === state.steps.length - 1 && step.uiSnapshot === null
            ? { ...step, uiSnapshot: snapshot }
            : step,
        )
      : state.steps;
    return {
      ...state,
      latestUiSnapshot: snapshot,
      steps: updatedSteps,
      notice: {
        tone: 'info',
        message: `Captured ${snapshot.nodes.length} nodes from ${snapshot.packageName} (${snapshot.screenHash}).`,
      },
    };
  }

  if (event.type === 'STEP_LOG') {
    const stepNumber = toSafeInt(event.stepNumber, state.steps.length + 1);
    const prevHash = state.steps[state.steps.length - 1]?.screenHashAfter ?? 'initial';
    const nextHash = state.latestUiSnapshot?.screenHash ?? `step_${stepNumber}`;
    const newStep: TraceStep = {
      id: `live-${event.timestamp}-${stepNumber}`,
      stepNumber,
      timestamp: event.timestamp,
      phase: event.phase || state.phase,
      activeNode: event.activeNode || 'AI_PLAN',
      source: event.stepSource || 'AI_PLAN',
      actionType: event.actionType || 'ACTION',
      targetLabel: event.targetLabel || event.actionSummary || 'UI target',
      thought: event.thought || 'No thought provided by agent.',
      durationMs: toSafeInt(event.durationMs, 0),
      succeeded: event.succeeded ?? true,
      screenHashBefore: prevHash,
      screenHashAfter: nextHash,
      summary: event.actionSummary || `${event.actionType || 'ACTION'} ${event.targetLabel || ''}`.trim(),
      uiSnapshot: state.latestUiSnapshot,
      visionSnapshot: null,
      pendingSafety: state.livePendingSafety,
    };
    const nextSteps = [...state.steps, newStep].slice(-120);
    return {
      ...state,
      goal: event.goal || state.goal,
      phase: event.phase || state.phase,
      metrics: mergeMetrics(event.metrics, state.metrics),
      steps: nextSteps,
      selectedStepIndex: nextSteps.length - 1,
      lastThought: newStep.thought,
    };
  }

  if (event.type === 'STATE_UPDATE') {
    return {
      ...state,
      deviceModel: event.deviceModel || state.deviceModel,
      goal: event.goal ?? state.goal,
      runStatus: event.status ?? state.runStatus,
      phase: event.phase ?? state.phase,
      metrics: mergeMetrics(event.metrics, state.metrics),
      livePendingSafety: event.pendingSafety ?? null,
      lastThought: event.thought ?? state.lastThought,
      finalSummary: event.finalSummary ?? state.finalSummary,
      connectionError: event.errorMessage ?? state.connectionError,
    };
  }

  return state;
}

export function traceReducer(state: InspectorState, action: InspectorAction): InspectorState {
  switch (action.type) {
    case 'SET_MODE': {
      if (action.mode === state.mode) return state;
      return action.mode === 'sample'
        ? createSampleState(5)
        : createEmptyLiveState(state.wsPort, state.sessionToken);
    }
    case 'SELECT_STEP': {
      if (state.steps.length === 0) return state;
      const clamped = Math.max(0, Math.min(state.steps.length - 1, action.index));
      return { ...state, selectedStepIndex: clamped };
    }
    case 'STEP_BY': {
      if (state.steps.length === 0) return state;
      const current = state.selectedStepIndex ?? 0;
      const clamped = Math.max(0, Math.min(state.steps.length - 1, current + action.delta));
      return { ...state, selectedStepIndex: clamped };
    }
    case 'SET_PORT':
      return { ...state, wsPort: action.port.replace(/\D/g, '').slice(0, 5) };
    case 'SET_TOKEN':
      return { ...state, sessionToken: action.token };
    case 'CONNECT_START':
      return {
        ...state,
        mode: 'live',
        wsPort: action.port,
        sessionToken: action.token,
        connectionStatus: 'connecting',
        connectionError: null,
        notice: null,
      };
    case 'CONNECT_OPEN':
      return {
        ...state,
        connectionStatus: 'connected',
        connectionError: null,
        notice: {
          tone: 'ok',
          message: `Connected read-only to ws://127.0.0.1:${action.port}.`,
        },
      };
    case 'CONNECT_ERROR':
      return {
        ...state,
        connectionStatus: 'error',
        connectionError: action.message,
      };
    case 'CONNECT_CLOSE':
      if (state.connectionStatus === 'error') return state;
      return {
        ...state,
        connectionStatus: 'disconnected',
        notice: action.clean
          ? { tone: 'info', message: 'Disconnected from Android Debug Bridge.' }
          : { tone: 'error', message: `Bridge closed unexpectedly (code ${action.code}).` },
      };
    case 'DISCONNECT':
      return {
        ...state,
        connectionStatus: 'disconnected',
        connectionError: null,
        notice: { tone: 'info', message: 'Disconnected from Android Debug Bridge.' },
      };
    case 'BRIDGE_EVENT':
      return state.mode === 'live' ? reduceBridgeEvent(state, action.event) : state;
    case 'RESET_LIVE_TRACE':
      return {
        ...createEmptyLiveState(state.wsPort, state.sessionToken),
        connectionStatus: state.connectionStatus,
        deviceModel: state.deviceModel,
        latestUiSnapshot: state.latestUiSnapshot,
      };
    case 'SET_NOTICE':
      return { ...state, notice: action.notice };
  }
}
