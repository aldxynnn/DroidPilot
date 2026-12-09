import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  INITIAL_NODE_HIT_COUNTS,
  LIVE_SIMULATION_STEPS,
  SIMULATION_GOAL,
  SIMULATION_GUARDIAN_ALERT,
  buildShowcaseReplayFrames,
} from '../data/simulationScript';
import type {
  AgentRunMode,
  BrainGraphNode,
  GuardianAlertPayload,
  MissionControlCommand,
  MissionControlEvent,
  MissionControlMetrics,
  PendingSafetyPayload,
  ResearchComparisonReport,
  SessionReplayFrame,
  TelemetryLogEntry,
  UiDiffSummary,
  VisionSomSnapshot,
  VoiceInterruptPayload,
} from '../types/missionControl';

export type ConnectionMode = 'disconnected' | 'connecting' | 'connected' | 'simulation';

export interface MissionControlState {
  connectionMode: ConnectionMode;
  deviceModel: string;
  wsPort: string;
  sessionToken: string;
  goal: string;
  runMode: AgentRunMode;
  status: string;
  phase: string;
  activeNode: BrainGraphNode;
  visitedNodes: BrainGraphNode[];
  nodeHitCounts: Record<BrainGraphNode, number>;
  lastThought: string;
  lastActionSummary: string;
  metrics: MissionControlMetrics;
  pendingSafety: PendingSafetyPayload | null;
  activeVoiceInterrupt: VoiceInterruptPayload | null;
  activeGuardianAlert: GuardianAlertPayload | null;
  researchReport: ResearchComparisonReport | null;
  visionSnapshot: VisionSomSnapshot | null;
  timeline: TelemetryLogEntry[];
  replayFrames: SessionReplayFrame[];
  replayIndex: number | null;
  isReplayPlaying: boolean;
  finalSummary: string | null;
  errorMessage: string | null;
  toastMessage: string | null;
  simulationSpeed: 1 | 2;
  isSimPaused: boolean;
}

const INITIAL_METRICS: MissionControlMetrics = {
  currentStep: 0,
  maxSteps: LIVE_SIMULATION_STEPS.length,
  zeroTokenSteps: 0,
  healedSteps: 0,
  visionSteps: 0,
  voiceInterrupts: 0,
  guardianAlerts: 0,
};

function toSafeNonNegativeInt(value: unknown, fallback: number): number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0
    ? Math.trunc(value)
    : fallback;
}

function mergeMetrics(
  incoming: Partial<MissionControlMetrics> | undefined | null,
  fallback: MissionControlMetrics,
): MissionControlMetrics {
  const safeFallbackMax = Math.max(
    1,
    toSafeNonNegativeInt(fallback.maxSteps, INITIAL_METRICS.maxSteps),
  );
  const incomingMax = toSafeNonNegativeInt(incoming?.maxSteps, 0);
  return {
    currentStep: toSafeNonNegativeInt(
      incoming?.currentStep,
      toSafeNonNegativeInt(fallback.currentStep, 0),
    ),
    maxSteps: incomingMax > 0 ? incomingMax : safeFallbackMax,
    zeroTokenSteps: toSafeNonNegativeInt(
      incoming?.zeroTokenSteps,
      toSafeNonNegativeInt(fallback.zeroTokenSteps, 0),
    ),
    healedSteps: toSafeNonNegativeInt(
      incoming?.healedSteps,
      toSafeNonNegativeInt(fallback.healedSteps, 0),
    ),
    visionSteps: toSafeNonNegativeInt(
      incoming?.visionSteps,
      toSafeNonNegativeInt(fallback.visionSteps, 0),
    ),
    voiceInterrupts: toSafeNonNegativeInt(
      incoming?.voiceInterrupts,
      toSafeNonNegativeInt(fallback.voiceInterrupts, 0),
    ),
    guardianAlerts: toSafeNonNegativeInt(
      incoming?.guardianAlerts,
      toSafeNonNegativeInt(fallback.guardianAlerts, 0),
    ),
  };
}

function buildLocalVoiceAck(correctionText: string): {
  spokenAcknowledgment: string;
  isAbortToHome: boolean;
} {
  const clean = correctionText.trim();
  const lower = clean.toLowerCase();
  const isAbortToHome =
    (lower.includes('batal') || lower.includes('cancel') || lower.includes('abort')) &&
    (lower.includes('halaman awal') || lower.includes('beranda') || lower.includes('home'));
  if (isAbortToHome) {
    return {
      spokenAcknowledgment: 'Siap, batal dan kembali ke halaman awal.',
      isAbortToHome: true,
    };
  }
  const match = clean.match(
    /(?:pilih(?:\s+yang)?|ganti(?:\s+ke)?(?:\s+yang)?|beralih(?:\s+ke)?|switch\s+to|pick|select)\s+(.+)/i,
  );
  if (match && match[1]) {
    const cleanedTarget = match[1]
      .replace(/^(?:warna|color|varian|variant|opsi|option)\s+/i, '')
      .replace(/[.!?,;:\s]+$/, '')
      .trim()
      .slice(0, 44);
    if (cleanedTarget) {
      return {
        spokenAcknowledgment: `Siap, beralih ke opsi ${cleanedTarget}.`,
        isAbortToHome: false,
      };
    }
  }
  return {
    spokenAcknowledgment: `Siap, menyesuaikan arah ke ${clean.slice(0, 48)}.`,
    isAbortToHome: false,
  };
}

export function useMissionControl() {
  const [state, setState] = useState<MissionControlState>({
    connectionMode: 'disconnected',
    deviceModel: 'Android Device (Loopback ADB)',
    wsPort: '8765',
    sessionToken: '',
    goal: SIMULATION_GOAL,
    runMode: 'RESEARCH_COMPARE',
    status: 'IDLE',
    phase: 'IDLE',
    activeNode: 'OBSERVE',
    visitedNodes: [],
    nodeHitCounts: { ...INITIAL_NODE_HIT_COUNTS },
    lastThought:
      'Ready to connect via adb forward tcp:8765 or launch Built-in True Jarvis v3.0 Live Simulation.',
    lastActionSummary: 'Idle • Awaiting mission dispatch',
    metrics: { ...INITIAL_METRICS },
    pendingSafety: null,
    activeVoiceInterrupt: null,
    activeGuardianAlert: null,
    researchReport: null,
    visionSnapshot: null,
    timeline: [],
    replayFrames: [],
    replayIndex: null,
    isReplayPlaying: false,
    finalSummary: null,
    errorMessage: null,
    toastMessage: null,
    simulationSpeed: 1,
    isSimPaused: false,
  });

  const wsRef = useRef<WebSocket | null>(null);
  const simTimerRef = useRef<number | null>(null);
  const replayTimerRef = useRef<number | null>(null);
  const simIndexRef = useRef<number>(0);
  const simPausedRef = useRef<boolean>(false);
  const simAwaitingSafetyRef = useRef<boolean>(false);
  const simAwaitingGuardianRef = useRef<boolean>(false);
  const simSpeedRef = useRef<1 | 2>(1);
  const toastTimerRef = useRef<number | null>(null);

  const showToast = useCallback((message: string) => {
    setState((prev) => ({ ...prev, toastMessage: message }));
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => {
      setState((prev) => ({ ...prev, toastMessage: null }));
    }, 3600);
  }, []);

  const clearSimTimer = useCallback(() => {
    if (simTimerRef.current !== null) {
      window.clearTimeout(simTimerRef.current);
      simTimerRef.current = null;
    }
  }, []);

  const clearReplayTimer = useCallback(() => {
    if (replayTimerRef.current !== null) {
      window.clearInterval(replayTimerRef.current);
      replayTimerRef.current = null;
    }
  }, []);

  const disconnectWs = useCallback(() => {
    if (wsRef.current) {
      try {
        wsRef.current.close(1000, 'Client disconnected');
      } catch {
        // ignore
      }
      wsRef.current = null;
    }
    setState((prev) => ({
      ...prev,
      connectionMode: prev.connectionMode === 'simulation' ? 'simulation' : 'disconnected',
    }));
  }, []);

  const handleIncomingEvent = useCallback(
    (event: MissionControlEvent) => {
      if (event.type === 'COMMAND_ACK') {
        if (event.message) {
          showToast(`${event.accepted ? '✓' : '✕'} ${event.message}`);
        }
        return;
      }

      setState((prev) => {
        if (event.type === 'HELLO') {
          return {
            ...prev,
            deviceModel: event.deviceModel || prev.deviceModel,
            lastThought: event.message || prev.lastThought,
          };
        }

        if (event.type === 'VOICE_INTERRUPT') {
          const activeNode: BrainGraphNode = 'VOICE_INTERRUPT';
          const nextVisited = prev.visitedNodes.includes(activeNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, activeNode];
          const nextHitCounts = {
            ...prev.nodeHitCounts,
            [activeNode]: (prev.nodeHitCounts[activeNode] ?? 0) + 1,
          };
          const voicePayload = event.voiceInterrupt ?? {
            originalGoal: prev.goal,
            correctionText: event.thought ?? 'Voice correction',
            spokenAcknowledgment: event.actionSummary ?? 'Siap, menyesuaikan arah.',
            interruptedStep: event.stepNumber ?? prev.metrics.currentStep,
            isAbortToHome: false,
          };
          const frameIndex = prev.replayFrames.length;
          const entry: TelemetryLogEntry = {
            id: `voice-${event.timestamp}-${frameIndex}`,
            stepNumber: event.stepNumber ?? prev.metrics.currentStep,
            timestamp: event.timestamp,
            activeNode,
            source: 'VOICE_INTERRUPT',
            actionType: 'VOICE_BARGE_IN',
            targetLabel: event.targetLabel ?? 'Live Voice Re-Plan',
            thought:
              event.thought ??
              `Voice Barge-In: "${voicePayload.correctionText}" → ${voicePayload.spokenAcknowledgment}`,
            durationMs: event.durationMs ?? 15,
            succeeded: true,
            frameIndex,
          };
          const nextTimeline = [entry, ...prev.timeline].slice(0, 60);
          const baseMetrics = mergeMetrics(event.metrics, prev.metrics);
          const nextMetrics: MissionControlMetrics = {
            ...baseMetrics,
            voiceInterrupts: (baseMetrics.voiceInterrupts ?? 0) + 1,
          };
          const uiDiff: UiDiffSummary = {
            packageName: 'live.android.session',
            beforeHash: `step_${prev.metrics.currentStep}`,
            afterHash: `replan_${event.stepNumber ?? prev.metrics.currentStep}`,
            changed: false,
            addedLabels: ['LiveCorrectionContext', voicePayload.spokenAcknowledgment],
            removedLabels: voicePayload.cancelledQueuedAction
              ? [voicePayload.cancelledQueuedAction]
              : [],
            summary: 'Mid-flight voice correction injected without restarting mission',
          };
          const frame: SessionReplayFrame = {
            frameIndex,
            stepNumber: entry.stepNumber,
            timestamp: event.timestamp,
            status: 'RUNNING',
            phase: 'INTERRUPTED_REPLAN',
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            lastThought: entry.thought,
            lastActionSummary: event.actionSummary ?? `Re-Plan • ${voicePayload.spokenAcknowledgment}`,
            metrics: nextMetrics,
            uiDiff,
            visionSnapshot: prev.visionSnapshot,
            researchReport: prev.researchReport,
            pendingSafety: null,
            voiceInterrupt: voicePayload,
            guardianAlert: prev.activeGuardianAlert,
            finalSummary: prev.finalSummary,
            entry,
            timelineSnapshot: nextTimeline,
          };
          return {
            ...prev,
            status: 'RUNNING',
            phase: 'INTERRUPTED_REPLAN',
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            lastThought: entry.thought,
            lastActionSummary: frame.lastActionSummary,
            metrics: nextMetrics,
            pendingSafety: null,
            activeVoiceInterrupt: voicePayload,
            timeline: nextTimeline,
            replayFrames: [...prev.replayFrames, frame],
          };
        }

        if (event.type === 'GUARDIAN_ALERT' && event.guardianAlert) {
          const activeNode: BrainGraphNode = 'SCREEN_GUARDIAN';
          const nextVisited = prev.visitedNodes.includes(activeNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, activeNode];
          const nextHitCounts = {
            ...prev.nodeHitCounts,
            [activeNode]: (prev.nodeHitCounts[activeNode] ?? 0) + 1,
          };
          const isResolved = Boolean(event.guardianAlert.resolvedAction);
          const frameIndex = prev.replayFrames.length;
          const entry: TelemetryLogEntry = {
            id: `guardian-${event.timestamp}-${frameIndex}`,
            stepNumber: event.stepNumber ?? prev.metrics.currentStep,
            timestamp: event.timestamp,
            activeNode,
            source: 'GUARDIAN_LOCAL',
            actionType: isResolved ? `GUARDIAN_${event.guardianAlert.resolvedAction}` : 'GUARDIAN_SHIELD',
            targetLabel: event.guardianAlert.packageName,
            thought: event.guardianAlert.reason,
            durationMs: 9,
            succeeded: true,
            frameIndex,
          };
          const nextTimeline = [entry, ...prev.timeline].slice(0, 60);
          const baseMetrics = mergeMetrics(event.metrics, prev.metrics);
          const nextMetrics: MissionControlMetrics = {
            ...baseMetrics,
            guardianAlerts: (baseMetrics.guardianAlerts ?? 0) + (isResolved ? 0 : 1),
          };
          const frame: SessionReplayFrame = {
            frameIndex,
            stepNumber: entry.stepNumber,
            timestamp: event.timestamp,
            status: isResolved ? 'RUNNING' : 'GUARDIAN_ALERT',
            phase: 'SCREEN_GUARDIAN',
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            lastThought: entry.thought,
            lastActionSummary:
              event.actionSummary ?? `Guardian 0-Token • ${event.guardianAlert.title}`,
            metrics: nextMetrics,
            uiDiff: {
              packageName: event.guardianAlert.packageName,
              beforeHash: 'active_screen',
              afterHash: isResolved ? 'safe_return' : 'guardian_shield',
              changed: true,
              addedLabels: [event.guardianAlert.threatType, '0-Token Privacy Shield'],
              removedLabels: [],
              summary: isResolved
                ? `Guardian resolved via ${event.guardianAlert.resolvedAction}`
                : 'Zero-Token Screen Guardian blocked high-risk threat locally',
            },
            visionSnapshot: prev.visionSnapshot,
            researchReport: prev.researchReport,
            pendingSafety: prev.pendingSafety,
            voiceInterrupt: prev.activeVoiceInterrupt,
            guardianAlert: isResolved ? null : event.guardianAlert,
            finalSummary: prev.finalSummary,
            entry,
            timelineSnapshot: nextTimeline,
          };
          return {
            ...prev,
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            lastThought: entry.thought,
            lastActionSummary: frame.lastActionSummary,
            metrics: nextMetrics,
            activeGuardianAlert: isResolved ? null : event.guardianAlert,
            timeline: nextTimeline,
            replayFrames: [...prev.replayFrames, frame],
          };
        }

        if (event.type === 'STEP_LOG') {
          const activeNode = event.activeNode || prev.activeNode;
          const frameIndex = prev.replayFrames.length;
          const entry: TelemetryLogEntry = {
            id: `live-${event.timestamp}-${event.stepNumber ?? prev.timeline.length}`,
            stepNumber: event.stepNumber ?? prev.timeline.length + 1,
            timestamp: event.timestamp,
            activeNode,
            source: event.stepSource ?? 'AI_PLAN',
            actionType: event.actionType ?? 'ACTION',
            targetLabel: event.targetLabel ?? event.actionSummary ?? 'UI Target',
            thought: event.thought ?? '',
            durationMs: event.durationMs ?? 0,
            succeeded: event.succeeded ?? true,
            frameIndex,
          };
          const nextVisited = prev.visitedNodes.includes(activeNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, activeNode];
          const nextHitCounts = {
            ...prev.nodeHitCounts,
            [activeNode]: (prev.nodeHitCounts[activeNode] ?? 0) + 1,
          };
          const nextMetrics = mergeMetrics(event.metrics, prev.metrics);
          const nextTimeline = [entry, ...prev.timeline].slice(0, 60);
          const frame: SessionReplayFrame = {
            frameIndex,
            stepNumber: entry.stepNumber,
            timestamp: event.timestamp,
            status: prev.status,
            phase: event.phase ?? prev.phase,
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            lastThought: entry.thought,
            lastActionSummary: event.actionSummary ?? `${entry.actionType} ${entry.targetLabel}`,
            metrics: nextMetrics,
            uiDiff: {
              packageName: prev.deviceModel,
              beforeHash: `s${Math.max(0, entry.stepNumber - 1)}`,
              afterHash: `s${entry.stepNumber}`,
              changed: entry.succeeded,
              addedLabels: [entry.targetLabel],
              removedLabels: [],
              summary: `${entry.actionType} on ${entry.targetLabel} (${entry.durationMs}ms)`,
            },
            visionSnapshot: prev.visionSnapshot,
            researchReport: prev.researchReport,
            pendingSafety: prev.pendingSafety,
            voiceInterrupt: prev.activeVoiceInterrupt,
            guardianAlert: prev.activeGuardianAlert,
            finalSummary: prev.finalSummary,
            entry,
            timelineSnapshot: nextTimeline,
          };
          return {
            ...prev,
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: nextHitCounts,
            metrics: nextMetrics,
            timeline: nextTimeline,
            replayFrames: [...prev.replayFrames, frame],
          };
        }

        if (event.type === 'RESEARCH_RESULT' && event.researchComparison) {
          return {
            ...prev,
            researchReport: event.researchComparison,
            finalSummary: event.finalSummary ?? prev.finalSummary,
          };
        }

        if (event.type === 'STATE_UPDATE') {
          const nextNode = event.activeNode ?? prev.activeNode;
          const nextVisited = prev.visitedNodes.includes(nextNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, nextNode];
          return {
            ...prev,
            deviceModel: event.deviceModel || prev.deviceModel,
            goal: event.goal ?? prev.goal,
            runMode: event.runMode ?? prev.runMode,
            status: event.status ?? prev.status,
            phase: event.phase ?? prev.phase,
            activeNode: nextNode,
            visitedNodes: nextVisited,
            lastThought: event.thought ?? prev.lastThought,
            lastActionSummary: event.actionSummary ?? prev.lastActionSummary,
            metrics: mergeMetrics(event.metrics, prev.metrics),
            pendingSafety: event.pendingSafety ?? null,
            researchReport: event.researchComparison ?? prev.researchReport,
            finalSummary: event.finalSummary ?? prev.finalSummary,
            errorMessage: event.errorMessage ?? null,
          };
        }

        return prev;
      });
    },
    [showToast],
  );

  const connectToAndroid = useCallback(
    (port: string, token: string) => {
      clearSimTimer();
      clearReplayTimer();
      simAwaitingSafetyRef.current = false;
      simAwaitingGuardianRef.current = false;
      disconnectWs();

      const cleanPort = port.trim() || '8765';
      const cleanToken = token.trim();
      if (!cleanToken) {
        showToast(
          'Session Token is required (copy from Android Settings → Mission Control Bridge).',
        );
        return;
      }

      setState((prev) => ({
        ...prev,
        wsPort: cleanPort,
        sessionToken: cleanToken,
        connectionMode: 'connecting',
        replayIndex: null,
        isReplayPlaying: false,
        errorMessage: null,
      }));

      const url = `ws://127.0.0.1:${encodeURIComponent(cleanPort)}?token=${encodeURIComponent(cleanToken)}`;
      try {
        const ws = new WebSocket(url);
        wsRef.current = ws;

        ws.onopen = () => {
          setState((prev) => ({
            ...prev,
            connectionMode: 'connected',
            errorMessage: null,
          }));
          showToast(`Connected securely to Android loopback 127.0.0.1:${cleanPort}`);
        };

        ws.onmessage = (evt) => {
          try {
            const parsed = JSON.parse(String(evt.data)) as MissionControlEvent;
            handleIncomingEvent(parsed);
          } catch {
            // ignore malformed frame
          }
        };

        ws.onerror = () => {
          setState((prev) => ({
            ...prev,
            connectionMode: 'disconnected',
            errorMessage:
              'Connection failed. Verify adb forward tcp:8765 tcp:8765 is active and the Session Token matches Android Settings.',
          }));
        };

        ws.onclose = () => {
          wsRef.current = null;
          setState((prev) => ({
            ...prev,
            connectionMode: prev.connectionMode === 'simulation' ? 'simulation' : 'disconnected',
          }));
        };
      } catch (err) {
        setState((prev) => ({
          ...prev,
          connectionMode: 'disconnected',
          errorMessage:
            err instanceof Error ? err.message : 'Unable to initialize WebSocket connection.',
        }));
      }
    },
    [clearReplayTimer, clearSimTimer, disconnectWs, handleIncomingEvent, showToast],
  );

  const sendCommand = useCallback((cmd: MissionControlCommand): boolean => {
    const ws = wsRef.current;
    if (!ws || ws.readyState !== WebSocket.OPEN) return false;
    ws.send(JSON.stringify({ ...cmd, requestId: `req-${Date.now()}` }));
    return true;
  }, []);

  // Built-in interactive browser simulation scheduler (v3.0 True Jarvis + Screen Guardian)
  const scheduleNextSimStep = useCallback(() => {
    clearSimTimer();
    if (simPausedRef.current || simAwaitingSafetyRef.current || simAwaitingGuardianRef.current) {
      return;
    }
    const stepIndex = simIndexRef.current;
    if (stepIndex >= LIVE_SIMULATION_STEPS.length) return;

    const step = LIVE_SIMULATION_STEPS[stepIndex];
    const scaledDelay = Math.max(280, Math.round(step.delayMs / simSpeedRef.current));

    simTimerRef.current = window.setTimeout(() => {
      simIndexRef.current = stepIndex + 1;
      const now = Date.now();

      setState((prev) => {
        const frameIndex = prev.replayFrames.length;
        const entry: TelemetryLogEntry = {
          id: `sim-${step.stepNumber}-${now}`,
          stepNumber: step.stepNumber,
          timestamp: now,
          activeNode: step.activeNode,
          source: step.source,
          actionType: step.actionType,
          targetLabel: step.targetLabel,
          thought: step.thought,
          durationMs: step.durationMs,
          succeeded: true,
          frameIndex,
        };

        const visited = prev.visitedNodes.includes(step.activeNode)
          ? prev.visitedNodes
          : [...prev.visitedNodes, step.activeNode];

        const nextHitCounts = {
          ...prev.nodeHitCounts,
          [step.activeNode]: (prev.nodeHitCounts[step.activeNode] ?? 0) + 1,
        };

        const nextMetrics: MissionControlMetrics = {
          currentStep: step.stepNumber,
          maxSteps: LIVE_SIMULATION_STEPS.length,
          zeroTokenSteps: prev.metrics.zeroTokenSteps + (step.zeroTokenDelta ?? 0),
          healedSteps: prev.metrics.healedSteps + (step.healedDelta ?? 0),
          visionSteps: prev.metrics.visionSteps + (step.visionDelta ?? 0),
          voiceInterrupts: (prev.metrics.voiceInterrupts ?? 0) + (step.voiceInterruptDelta ?? 0),
          guardianAlerts: (prev.metrics.guardianAlerts ?? 0) + (step.guardianAlertDelta ?? 0),
        };

        const isSafetyPause = Boolean(step.pauseForSafety);
        const isGuardianPause = Boolean(step.pauseForGuardian);
        const isDone = step.phase === 'COMPLETED';
        const nextStatus = isSafetyPause
          ? 'WAITING_CONFIRMATION'
          : isGuardianPause
            ? 'GUARDIAN_ALERT'
            : isDone
              ? 'COMPLETED'
              : 'RUNNING';

        const nextTimeline = [entry, ...prev.timeline];
        const nextVision = step.visionSnapshot ?? prev.visionSnapshot;
        const nextResearch = step.researchReport ?? prev.researchReport;
        const nextVoice = step.voiceInterrupt ?? prev.activeVoiceInterrupt;
        const nextGuardian = step.pauseForGuardian ?? null;
        const nextFinalSummary = isDone
          ? 'True Jarvis v3.0 Complete: 4 0-Token steps, 1 Mid-Flight Voice Interrupt, 1 Zero-Token Screen Guardian block, 1 AI Self-Heal, 1 Vision SoM rescue, and 1 Safety Gate approval.'
          : prev.finalSummary;

        const frame: SessionReplayFrame = {
          frameIndex,
          stepNumber: step.stepNumber,
          timestamp: now,
          status: nextStatus,
          phase: step.phase,
          activeNode: step.activeNode,
          visitedNodes: visited,
          nodeHitCounts: nextHitCounts,
          lastThought: step.thought,
          lastActionSummary: step.actionSummary,
          metrics: nextMetrics,
          uiDiff: step.uiDiff,
          visionSnapshot: nextVision,
          researchReport: nextResearch,
          pendingSafety: step.pauseForSafety ?? null,
          voiceInterrupt: nextVoice,
          guardianAlert: nextGuardian,
          safetyDecision: isSafetyPause ? 'PENDING' : isDone ? 'APPROVED' : null,
          finalSummary: nextFinalSummary,
          entry,
          timelineSnapshot: nextTimeline,
        };

        return {
          ...prev,
          status: nextStatus,
          phase: step.phase,
          activeNode: step.activeNode,
          visitedNodes: visited,
          nodeHitCounts: nextHitCounts,
          lastThought: step.thought,
          lastActionSummary: step.actionSummary,
          metrics: nextMetrics,
          pendingSafety: step.pauseForSafety ?? null,
          activeVoiceInterrupt: nextVoice,
          activeGuardianAlert: nextGuardian,
          visionSnapshot: nextVision,
          researchReport: nextResearch,
          timeline: nextTimeline,
          replayFrames: [...prev.replayFrames, frame],
          finalSummary: nextFinalSummary,
        };
      });

      if (step.pauseForSafety) {
        simAwaitingSafetyRef.current = true;
      } else if (step.pauseForGuardian) {
        simAwaitingGuardianRef.current = true;
      } else if (simIndexRef.current < LIVE_SIMULATION_STEPS.length) {
        scheduleNextSimStep();
      }
    }, scaledDelay);
  }, [clearSimTimer]);

  const runLiveSimulation = useCallback(
    (customGoal?: string, customMode?: AgentRunMode) => {
      disconnectWs();
      clearSimTimer();
      clearReplayTimer();
      simIndexRef.current = 0;
      simPausedRef.current = false;
      simAwaitingSafetyRef.current = false;
      simAwaitingGuardianRef.current = false;

      const activeGoal = customGoal?.trim() || SIMULATION_GOAL;
      const activeMode = customMode ?? 'RESEARCH_COMPARE';

      setState((prev) => ({
        ...prev,
        connectionMode: 'simulation',
        deviceModel: 'Pixel 9 Pro (True Jarvis v3.0 Live Simulation)',
        goal: activeGoal,
        runMode: activeMode,
        status: 'RUNNING',
        phase: 'OBSERVING',
        activeNode: 'OBSERVE',
        visitedNodes: ['OBSERVE'],
        nodeHitCounts: { ...INITIAL_NODE_HIT_COUNTS, OBSERVE: 1 },
        lastThought: 'Observing live Android accessibility tree (≤60 compressed nodes)...',
        lastActionSummary: 'Observing • Initial screen snapshot captured',
        metrics: { ...INITIAL_METRICS },
        pendingSafety: null,
        activeVoiceInterrupt: null,
        activeGuardianAlert: null,
        researchReport: null,
        visionSnapshot: null,
        timeline: [],
        replayFrames: [],
        replayIndex: null,
        isReplayPlaying: false,
        finalSummary: null,
        errorMessage: null,
        isSimPaused: false,
      }));

      showToast(
        'True Jarvis v3.0 Live Simulation started — watch Mid-Flight Voice Barge-In, 0-Token Screen Guardian, Vision SoM & Safety Gate',
      );
      scheduleNextSimStep();
    },
    [clearReplayTimer, clearSimTimer, disconnectWs, scheduleNextSimStep, showToast],
  );

  const startMission = useCallback(
    (goal: string, mode: AgentRunMode) => {
      const trimmed = goal.trim();
      if (!trimmed) {
        showToast('Enter a mission goal first.');
        return;
      }
      if (state.connectionMode === 'connected') {
        sendCommand({ type: 'START_MISSION', goal: trimmed, mode });
        setState((prev) => ({ ...prev, goal: trimmed, runMode: mode, replayIndex: null }));
      } else {
        runLiveSimulation(trimmed, mode);
      }
    },
    [runLiveSimulation, sendCommand, showToast, state.connectionMode],
  );

  const pauseMission = useCallback(() => {
    if (state.connectionMode === 'connected') {
      sendCommand({ type: 'PAUSE' });
      return;
    }
    if (state.connectionMode === 'simulation') {
      simPausedRef.current = true;
      clearSimTimer();
      setState((prev) => ({ ...prev, status: 'PAUSED', phase: 'PAUSED', isSimPaused: true }));
    }
  }, [clearSimTimer, sendCommand, state.connectionMode]);

  const resumeMission = useCallback(() => {
    if (state.connectionMode === 'connected') {
      sendCommand({ type: 'RESUME' });
      return;
    }
    if (state.connectionMode === 'simulation') {
      simPausedRef.current = false;
      setState((prev) => ({ ...prev, status: 'RUNNING', phase: 'OBSERVING', isSimPaused: false }));
      scheduleNextSimStep();
    }
  }, [scheduleNextSimStep, sendCommand, state.connectionMode]);

  const stopMission = useCallback(() => {
    if (state.connectionMode === 'connected') {
      sendCommand({ type: 'STOP' });
      return;
    }
    clearSimTimer();
    simPausedRef.current = false;
    simAwaitingSafetyRef.current = false;
    simAwaitingGuardianRef.current = false;
    setState((prev) => ({
      ...prev,
      status: 'CANCELLED',
      phase: 'IDLE',
      pendingSafety: null,
      activeGuardianAlert: null,
      isSimPaused: false,
      lastActionSummary: 'Emergency Stop • Execution halted by operator',
    }));
    showToast('Mission halted by operator.');
  }, [clearSimTimer, sendCommand, showToast, state.connectionMode]);

  const injectVoiceInterrupt = useCallback(
    (rawCorrection: string) => {
      const clean = rawCorrection.trim();
      if (!clean) {
        showToast('Enter or speak a mid-flight voice correction first.');
        return;
      }

      if (state.connectionMode === 'connected') {
        sendCommand({ type: 'VOICE_INTERRUPT', correctionText: clean });
        showToast(`Voice Barge-In sent: "${clean}"`);
        return;
      }

      clearSimTimer();
      simAwaitingSafetyRef.current = false;
      simAwaitingGuardianRef.current = false;
      const now = Date.now();
      const { spokenAcknowledgment, isAbortToHome } = buildLocalVoiceAck(clean);

      setState((prev) => {
        const activeNode: BrainGraphNode = 'VOICE_INTERRUPT';
        const frameIndex = prev.replayFrames.length;
        const stepNum = Math.max(1, prev.metrics.currentStep + 1);
        const voicePayload: VoiceInterruptPayload = {
          originalGoal: prev.goal,
          correctionText: clean,
          spokenAcknowledgment,
          interruptedStep: stepNum,
          cancelledQueuedAction: prev.lastActionSummary || 'Queued UI Step',
          isAbortToHome,
        };
        const visited = prev.visitedNodes.includes(activeNode)
          ? prev.visitedNodes
          : [...prev.visitedNodes, activeNode];
        const nextHitCounts = {
          ...prev.nodeHitCounts,
          [activeNode]: (prev.nodeHitCounts[activeNode] ?? 0) + 1,
        };
        const nextMetrics: MissionControlMetrics = {
          ...prev.metrics,
          currentStep: Math.min(prev.metrics.maxSteps, stepNum),
          voiceInterrupts: (prev.metrics.voiceInterrupts ?? 0) + 1,
        };
        const entry: TelemetryLogEntry = {
          id: `voice-manual-${now}`,
          stepNumber: stepNum,
          timestamp: now,
          activeNode,
          source: 'VOICE_INTERRUPT',
          actionType: isAbortToHome ? 'HOME' : 'VOICE_BARGE_IN',
          targetLabel: isAbortToHome ? 'Home Screen (Safe Abort)' : 'Live Re-Plan Target',
          thought: `Manual Mid-Flight Barge-In: "${clean}". Cancelled queued step atomically. TTS Ack: "${spokenAcknowledgment}"`,
          durationMs: 12,
          succeeded: true,
          frameIndex,
        };
        const nextTimeline = [entry, ...prev.timeline];
        const nextStatus = isAbortToHome ? 'CANCELLED' : 'RUNNING';
        const nextPhase = isAbortToHome ? 'IDLE' : 'INTERRUPTED_REPLAN';
        const frame: SessionReplayFrame = {
          frameIndex,
          stepNumber: stepNum,
          timestamp: now,
          status: nextStatus,
          phase: nextPhase,
          activeNode,
          visitedNodes: visited,
          nodeHitCounts: nextHitCounts,
          lastThought: entry.thought,
          lastActionSummary: `Re-Plan • ${spokenAcknowledgment}`,
          metrics: nextMetrics,
          uiDiff: {
            packageName: 'com.tokopedia.tkpd',
            beforeHash: `step_${prev.metrics.currentStep}`,
            afterHash: isAbortToHome ? 'launcher_home' : `replan_${stepNum}`,
            changed: isAbortToHome,
            addedLabels: ['LiveCorrectionContext', spokenAcknowledgment],
            removedLabels: [voicePayload.cancelledQueuedAction ?? 'Queued Step'],
            summary: isAbortToHome
              ? 'Aborted safely to Home screen via voice barge-in'
              : 'Atomically cancelled queued action & re-planned on live screen',
          },
          visionSnapshot: prev.visionSnapshot,
          researchReport: prev.researchReport,
          pendingSafety: null,
          voiceInterrupt: voicePayload,
          guardianAlert: null,
          finalSummary: isAbortToHome ? spokenAcknowledgment : prev.finalSummary,
          entry,
          timelineSnapshot: nextTimeline,
        };

        return {
          ...prev,
          connectionMode: prev.connectionMode === 'disconnected' ? 'simulation' : prev.connectionMode,
          status: nextStatus,
          phase: nextPhase,
          activeNode,
          visitedNodes: visited,
          nodeHitCounts: nextHitCounts,
          lastThought: entry.thought,
          lastActionSummary: frame.lastActionSummary,
          metrics: nextMetrics,
          pendingSafety: null,
          activeVoiceInterrupt: voicePayload,
          activeGuardianAlert: null,
          timeline: nextTimeline,
          replayFrames: [...prev.replayFrames, frame],
          replayIndex: null,
          finalSummary: isAbortToHome ? spokenAcknowledgment : prev.finalSummary,
        };
      });

      showToast(`Voice Barge-In: ${spokenAcknowledgment}`);
      if (!isAbortToHome && state.connectionMode === 'simulation' && simIndexRef.current < LIVE_SIMULATION_STEPS.length) {
        scheduleNextSimStep();
      }
    },
    [clearSimTimer, scheduleNextSimStep, sendCommand, showToast, state.connectionMode],
  );

  const resolveGuardianAlert = useCallback(
    (action: 'SAFE_RETURN' | 'DISMISS_ONCE') => {
      if (state.connectionMode === 'connected') {
        sendCommand({ type: 'GUARDIAN_ACTION', guardianAction: action });
        return;
      }

      simAwaitingGuardianRef.current = false;
      const now = Date.now();
      setState((prev) => {
        const alert = prev.activeGuardianAlert;
        if (!alert) return prev;
        const frameIndex = prev.replayFrames.length;
        const isSafe = action === 'SAFE_RETURN';
        const resolvedAlert: GuardianAlertPayload = {
          ...alert,
          resolvedAction: isSafe ? 'SAFE_RETURN' : 'DISMISSED_ONCE',
        };
        const entry: TelemetryLogEntry = {
          id: `guardian-res-${now}`,
          stepNumber: prev.metrics.currentStep,
          timestamp: now,
          activeNode: 'SCREEN_GUARDIAN',
          source: 'GUARDIAN_LOCAL',
          actionType: isSafe ? 'HOME' : 'DISMISS_ONCE',
          targetLabel: isSafe ? 'Safe Home Return' : alert.packageName,
          thought: isSafe
            ? 'Screen Guardian executed Kembali Aman (Home) locally at 0 tokens. Suspicious APK sideload blocked with zero cloud transmission.'
            : 'Operator chose Abaikan Sekali for current screenHash. Guardian shield stays armed for any new threats.',
          durationMs: 8,
          succeeded: true,
          frameIndex,
        };
        const nextTimeline = [entry, ...prev.timeline];
        const frame: SessionReplayFrame = {
          frameIndex,
          stepNumber: prev.metrics.currentStep,
          timestamp: now,
          status: 'RUNNING',
          phase: 'OBSERVING',
          activeNode: 'SCREEN_GUARDIAN',
          visitedNodes: prev.visitedNodes,
          nodeHitCounts: prev.nodeHitCounts,
          lastThought: entry.thought,
          lastActionSummary: isSafe
            ? 'Guardian 0-Token • Kembali Aman (APK sideload neutralized)'
            : 'Guardian 0-Token • Diabaikan sekali oleh pengguna',
          metrics: prev.metrics,
          uiDiff: {
            packageName: isSafe ? 'com.tokopedia.tkpd' : alert.packageName,
            beforeHash: 'pkg_scam_09f',
            afterHash: isSafe ? 'tkpd_91da' : 'pkg_scam_09f',
            changed: isSafe,
            addedLabels: [isSafe ? 'Returned to Safe Screen' : 'Dismissed Once (Hash Scoped)'],
            removedLabels: ['Guardian Alert Overlay'],
            summary: isSafe
              ? 'Exited suspicious installer safely at 0 tokens'
              : 'Dismissed once for current screenHash',
          },
          visionSnapshot: prev.visionSnapshot,
          researchReport: prev.researchReport,
          pendingSafety: prev.pendingSafety,
          voiceInterrupt: prev.activeVoiceInterrupt,
          guardianAlert: resolvedAlert,
          finalSummary: prev.finalSummary,
          entry,
          timelineSnapshot: nextTimeline,
        };
        return {
          ...prev,
          status: 'RUNNING',
          phase: 'OBSERVING',
          activeGuardianAlert: null,
          lastThought: entry.thought,
          lastActionSummary: frame.lastActionSummary,
          timeline: nextTimeline,
          replayFrames: [...prev.replayFrames, frame],
        };
      });

      showToast(
        action === 'SAFE_RETURN'
          ? 'Screen Guardian: Kembali Aman executed (0-token local protection).'
          : 'Screen Guardian: Dismissed once for current screenHash.',
      );
      if (state.connectionMode === 'simulation' && simIndexRef.current < LIVE_SIMULATION_STEPS.length) {
        scheduleNextSimStep();
      }
    },
    [scheduleNextSimStep, sendCommand, showToast, state.connectionMode],
  );

  const triggerTestGuardianAlert = useCallback(() => {
    clearSimTimer();
    simAwaitingGuardianRef.current = true;
    const now = Date.now();
    const alert: GuardianAlertPayload = {
      ...SIMULATION_GUARDIAN_ALERT,
      alertId: `grd-test-${now}`,
    };
    setState((prev) => ({
      ...prev,
      connectionMode: prev.connectionMode === 'disconnected' ? 'simulation' : prev.connectionMode,
      status: 'GUARDIAN_ALERT',
      phase: 'SCREEN_GUARDIAN',
      activeNode: 'SCREEN_GUARDIAN',
      visitedNodes: prev.visitedNodes.includes('SCREEN_GUARDIAN')
        ? prev.visitedNodes
        : [...prev.visitedNodes, 'SCREEN_GUARDIAN'],
      nodeHitCounts: {
        ...prev.nodeHitCounts,
        SCREEN_GUARDIAN: (prev.nodeHitCounts.SCREEN_GUARDIAN ?? 0) + 1,
      },
      activeGuardianAlert: alert,
      lastActionSummary: 'Guardian 0-Token • Blocked suspicious APK sideload from WhatsApp',
      metrics: {
        ...prev.metrics,
        guardianAlerts: (prev.metrics.guardianAlerts ?? 0) + 1,
      },
      replayIndex: null,
    }));
    showToast('Zero-Token Screen Guardian Alert triggered (100% local simulation).');
  }, [clearSimTimer, showToast]);

  const approveSafetyGate = useCallback(
    (approved: boolean) => {
      if (state.connectionMode === 'connected') {
        sendCommand({ type: 'APPROVE_SAFETY', approved });
        return;
      }
      if (state.connectionMode === 'simulation' && simAwaitingSafetyRef.current) {
        simAwaitingSafetyRef.current = false;
        if (approved) {
          setState((prev) => ({
            ...prev,
            status: 'RUNNING',
            phase: 'OBSERVING',
            pendingSafety: null,
            lastActionSummary: 'Safety Gate Approved • Proceeding to Verify',
          }));
          showToast('Safety Gate approved — resuming execution.');
          scheduleNextSimStep();
        } else {
          clearSimTimer();
          setState((prev) => ({
            ...prev,
            status: 'CANCELLED',
            phase: 'IDLE',
            pendingSafety: null,
            lastActionSummary: 'Safety Gate Denied • Sensitive action blocked safely',
            finalSummary:
              'Operator denied sensitive payment action at Safety Gate. Zero funds moved.',
          }));
          showToast('Sensitive action denied at Safety Gate.');
        }
      }
    },
    [clearSimTimer, scheduleNextSimStep, sendCommand, showToast, state.connectionMode],
  );

  const importSkillToDevice = useCallback(
    (skillJson: string, skillName: string) => {
      if (state.connectionMode === 'connected') {
        sendCommand({ type: 'IMPORT_SKILL', skillJson });
        showToast(`Pushed '${skillName}' to Android via IMPORT_SKILL.`);
      } else {
        showToast(
          `Connect Android via ADB loopback to push '${skillName}' directly, or Copy JSON and paste into Android Skills → Import JSON.`,
        );
      }
    },
    [sendCommand, showToast, state.connectionMode],
  );

  // Time-Travel Session Replay controls
  const scrubToFrame = useCallback(
    (index: number) => {
      clearReplayTimer();
      setState((prev) => {
        if (prev.replayFrames.length === 0) return prev;
        const clamped = Math.max(0, Math.min(prev.replayFrames.length - 1, index));
        return {
          ...prev,
          replayIndex: clamped,
          isReplayPlaying: false,
        };
      });
    },
    [clearReplayTimer],
  );

  const stepReplay = useCallback(
    (delta: -1 | 1) => {
      clearReplayTimer();
      setState((prev) => {
        if (prev.replayFrames.length === 0) return prev;
        const current = prev.replayIndex ?? prev.replayFrames.length - 1;
        const next = Math.max(0, Math.min(prev.replayFrames.length - 1, current + delta));
        return {
          ...prev,
          replayIndex: next,
          isReplayPlaying: false,
        };
      });
    },
    [clearReplayTimer],
  );

  const exitReplayToLive = useCallback(() => {
    clearReplayTimer();
    setState((prev) => ({
      ...prev,
      replayIndex: null,
      isReplayPlaying: false,
    }));
  }, [clearReplayTimer]);

  const toggleReplayPlayback = useCallback(() => {
    setState((prev) => {
      if (prev.replayFrames.length === 0) return prev;
      if (prev.isReplayPlaying) {
        clearReplayTimer();
        return { ...prev, isReplayPlaying: false };
      }
      const startIdx =
        prev.replayIndex === null || prev.replayIndex >= prev.replayFrames.length - 1
          ? 0
          : prev.replayIndex;
      clearReplayTimer();
      replayTimerRef.current = window.setInterval(() => {
        setState((curr) => {
          if (curr.replayFrames.length === 0) {
            clearReplayTimer();
            return { ...curr, isReplayPlaying: false };
          }
          const idx = curr.replayIndex ?? 0;
          if (idx >= curr.replayFrames.length - 1) {
            clearReplayTimer();
            return { ...curr, isReplayPlaying: false };
          }
          return { ...curr, replayIndex: idx + 1 };
        });
      }, 1150);
      return {
        ...prev,
        replayIndex: startIdx,
        isReplayPlaying: true,
      };
    });
  }, [clearReplayTimer]);

  const loadShowcaseReplay = useCallback(
    (targetFrameIndex?: number) => {
      disconnectWs();
      clearSimTimer();
      clearReplayTimer();
      simAwaitingSafetyRef.current = false;
      simAwaitingGuardianRef.current = false;
      const frames = buildShowcaseReplayFrames();
      const chosenIdx =
        targetFrameIndex !== undefined
          ? Math.max(0, Math.min(frames.length - 1, targetFrameIndex))
          : 5; // Frame 6 (index 5): Screen Guardian Alert right after Voice Interrupt!
      const lastFrame = frames[frames.length - 1];

      setState((prev) => ({
        ...prev,
        connectionMode: 'simulation',
        deviceModel: 'Pixel 9 Pro (Time-Travel Studio Session)',
        goal: SIMULATION_GOAL,
        runMode: 'RESEARCH_COMPARE',
        status: lastFrame.status,
        phase: lastFrame.phase,
        activeNode: lastFrame.activeNode,
        visitedNodes: lastFrame.visitedNodes,
        nodeHitCounts: lastFrame.nodeHitCounts,
        lastThought: lastFrame.lastThought,
        lastActionSummary: lastFrame.lastActionSummary,
        metrics: lastFrame.metrics,
        pendingSafety: null,
        activeVoiceInterrupt: lastFrame.voiceInterrupt,
        activeGuardianAlert: null,
        researchReport: lastFrame.researchReport,
        visionSnapshot: lastFrame.visionSnapshot,
        timeline: lastFrame.timelineSnapshot,
        replayFrames: frames,
        replayIndex: chosenIdx,
        isReplayPlaying: false,
        finalSummary: lastFrame.finalSummary,
        errorMessage: null,
      }));
      showToast(`Loaded 10-frame Time-Travel Replay (inspecting Frame #${chosenIdx + 1}).`);
    },
    [clearReplayTimer, clearSimTimer, disconnectWs, showToast],
  );

  const toggleSimulationSpeed = useCallback(() => {
    const next: 1 | 2 = simSpeedRef.current === 1 ? 2 : 1;
    simSpeedRef.current = next;
    setState((prev) => ({ ...prev, simulationSpeed: next }));
  }, []);

  const setGoal = useCallback((goal: string) => {
    setState((prev) => ({ ...prev, goal }));
  }, []);

  const setRunMode = useCallback((runMode: AgentRunMode) => {
    setState((prev) => ({ ...prev, runMode }));
  }, []);

  // Derived view: reflects scrubbed Time-Travel frame when replayIndex !== null
  const activeReplayFrame = useMemo(() => {
    if (state.replayIndex === null) return null;
    return state.replayFrames[state.replayIndex] ?? null;
  }, [state.replayFrames, state.replayIndex]);

  const displayState = useMemo<MissionControlState>(() => {
    if (!activeReplayFrame) return state;
    return {
      ...state,
      status: activeReplayFrame.status,
      phase: activeReplayFrame.phase,
      activeNode: activeReplayFrame.activeNode,
      visitedNodes: activeReplayFrame.visitedNodes,
      nodeHitCounts: activeReplayFrame.nodeHitCounts,
      lastThought: activeReplayFrame.lastThought,
      lastActionSummary: activeReplayFrame.lastActionSummary,
      metrics: activeReplayFrame.metrics,
      pendingSafety: activeReplayFrame.pendingSafety,
      activeVoiceInterrupt: activeReplayFrame.voiceInterrupt,
      activeGuardianAlert: activeReplayFrame.guardianAlert,
      researchReport: activeReplayFrame.researchReport,
      visionSnapshot: activeReplayFrame.visionSnapshot,
      timeline: activeReplayFrame.timelineSnapshot,
      finalSummary: activeReplayFrame.finalSummary,
    };
  }, [activeReplayFrame, state]);

  useEffect(() => {
    return () => {
      clearSimTimer();
      clearReplayTimer();
      if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
      if (wsRef.current) wsRef.current.close();
    };
  }, [clearReplayTimer, clearSimTimer]);

  return {
    state: displayState,
    rawState: state,
    activeReplayFrame,
    connectToAndroid,
    disconnectWs,
    runLiveSimulation,
    startMission,
    pauseMission,
    resumeMission,
    stopMission,
    injectVoiceInterrupt,
    resolveGuardianAlert,
    triggerTestGuardianAlert,
    approveSafetyGate,
    importSkillToDevice,
    toggleSimulationSpeed,
    scrubToFrame,
    stepReplay,
    toggleReplayPlayback,
    exitReplayToLive,
    loadShowcaseReplay,
    setGoal,
    setRunMode,
    showToast,
  };
}
