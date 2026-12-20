import { useCallback, useEffect, useRef, useState } from 'react';
import {
  INITIAL_NODE_HIT_COUNTS,
  LIVE_SIMULATION_STEPS,
  SIMULATION_GOAL,
  SIMULATION_UI_TREE_SNAPSHOT,
  buildShowcaseReplayFrames,
} from '../data/simulationScript';
import type {
  BrainGraphNode,
  CompressedScreenPayload,
  MissionControlCommand,
  MissionControlEvent,
  MissionControlMetrics,
  PendingSafetyPayload,
  SessionReplayFrame,
  TelemetryLogEntry,
  UiDiffSummary,
  VisionSomSnapshot,
} from '../types/missionControl';

export type ConnectionMode = 'disconnected' | 'connecting' | 'connected' | 'simulation';

export interface MissionControlState {
  connectionMode: ConnectionMode;
  deviceModel: string;
  wsPort: string;
  sessionToken: string;
  goal: string;
  status: string;
  phase: string;
  activeNode: BrainGraphNode;
  visitedNodes: BrainGraphNode[];
  nodeHitCounts: Record<BrainGraphNode, number>;
  lastThought: string;
  lastActionSummary: string;
  metrics: MissionControlMetrics;
  pendingSafety: PendingSafetyPayload | null;
  uiTreeSnapshot: CompressedScreenPayload | null;
  visionSnapshot: VisionSomSnapshot | null;
  timeline: TelemetryLogEntry[];
  replayFrames: SessionReplayFrame[];
  replayIndex: number | null;
  isReplayPlaying: boolean;
  finalSummary: string | null;
  errorMessage: string | null;
  toastMessage: string | null;
  simulationSpeed: 1 | 2;
}

const INITIAL_METRICS: MissionControlMetrics = {
  currentStep: 0,
  maxSteps: LIVE_SIMULATION_STEPS.length,
  zeroTokenSteps: 0,
  healedSteps: 0,
  visionSteps: 0,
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
  };
}

export function useMissionControl() {
  const [state, setState] = useState<MissionControlState>({
    connectionMode: 'disconnected',
    deviceModel: 'Android Device (Loopback ADB)',
    wsPort: '8765',
    sessionToken: '',
    goal: SIMULATION_GOAL,
    status: 'IDLE',
    phase: 'IDLE',
    activeNode: 'OBSERVE',
    visitedNodes: [],
    nodeHitCounts: { ...INITIAL_NODE_HIT_COUNTS },
    lastThought:
      'Connect via adb forward tcp:8765 for read-only telemetry streaming, or run the local browser simulation.',
    lastActionSummary: 'Idle • Awaiting bridge connection',
    metrics: { ...INITIAL_METRICS },
    pendingSafety: null,
    uiTreeSnapshot: null,
    visionSnapshot: null,
    timeline: [],
    replayFrames: [],
    replayIndex: null,
    isReplayPlaying: false,
    finalSummary: null,
    errorMessage: null,
    toastMessage: null,
    simulationSpeed: 1,
  });

  const wsRef = useRef<WebSocket | null>(null);
  const simTimerRef = useRef<number | null>(null);
  const replayTimerRef = useRef<number | null>(null);
  const simIndexRef = useRef<number>(0);
  const simAwaitingSafetyRef = useRef<boolean>(false);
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
      if (event.type === 'PONG') {
        showToast(`PONG from ${event.deviceModel || 'Android'} (v${event.appVersion || '1.0.0'})`);
        return;
      }

      if (event.type === 'COMMAND_ACK') {
        if (event.message) {
          showToast(`${event.accepted ? 'OK' : 'Rejected'}: ${event.message}`);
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

        if (event.type === 'UI_TREE_SNAPSHOT') {
          if (!event.uiTreeSnapshot) {
            return {
              ...prev,
              lastThought: event.message || 'UI snapshot unavailable.',
            };
          }
          return {
            ...prev,
            uiTreeSnapshot: event.uiTreeSnapshot,
            lastThought:
              event.message ||
              `Captured ${event.uiTreeSnapshot.nodes.length} nodes from ${event.uiTreeSnapshot.packageName}.`,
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
          const uiDiff: UiDiffSummary = {
            packageName: prev.uiTreeSnapshot?.packageName || prev.deviceModel,
            beforeHash: `s${Math.max(0, entry.stepNumber - 1)}`,
            afterHash: `s${entry.stepNumber}`,
            changed: entry.succeeded,
            addedLabels: [entry.targetLabel],
            removedLabels: [],
            summary: `${entry.actionType} on ${entry.targetLabel} (${entry.durationMs}ms)`,
          };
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
            uiDiff,
            visionSnapshot: prev.visionSnapshot,
            pendingSafety: prev.pendingSafety,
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

        if (event.type === 'STATE_UPDATE') {
          const nextNode = event.activeNode ?? prev.activeNode;
          const nextVisited = prev.visitedNodes.includes(nextNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, nextNode];
          return {
            ...prev,
            deviceModel: event.deviceModel || prev.deviceModel,
            goal: event.goal ?? prev.goal,
            status: event.status ?? prev.status,
            phase: event.phase ?? prev.phase,
            activeNode: nextNode,
            visitedNodes: nextVisited,
            lastThought: event.thought ?? prev.lastThought,
            lastActionSummary: event.actionSummary ?? prev.lastActionSummary,
            metrics: mergeMetrics(event.metrics, prev.metrics),
            pendingSafety: event.pendingSafety ?? null,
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
      disconnectWs();

      const cleanPort = port.trim() || '8765';
      const cleanToken = token.trim();
      if (!cleanToken) {
        showToast('Session token required (copy from Android Settings → Debug Bridge).');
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
          showToast(`Connected to Android loopback 127.0.0.1:${cleanPort}`);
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
              'Connection failed. Verify adb forward tcp:8765 tcp:8765 is active and the session token matches Android Settings.',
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

  const sendCommand = useCallback(
    (cmd: MissionControlCommand): boolean => {
      const ws = wsRef.current;
      if (!ws || ws.readyState !== WebSocket.OPEN) {
        showToast('Not connected to Android loopback bridge.');
        return false;
      }
      ws.send(JSON.stringify({ ...cmd, requestId: `req-${Date.now()}` }));
      return true;
    },
    [showToast],
  );

  const sendPing = useCallback(() => {
    sendCommand({ type: 'PING' });
  }, [sendCommand]);

  const requestUiSnapshot = useCallback(() => {
    sendCommand({ type: 'GET_UI_SNAPSHOT' });
  }, [sendCommand]);

  const scheduleNextSimStep = useCallback(() => {
    clearSimTimer();
    if (simAwaitingSafetyRef.current) return;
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
        };
        const isSafetyPause = Boolean(step.pauseForSafety);
        const isDone = step.phase === 'COMPLETED';
        const nextStatus = isSafetyPause
          ? 'WAITING_CONFIRMATION'
          : isDone
            ? 'COMPLETED'
            : 'RUNNING';
        const nextTimeline = [entry, ...prev.timeline];
        const nextVision = step.visionSnapshot ?? prev.visionSnapshot;
        const nextFinalSummary = isDone
          ? 'Simulation complete: 4 local steps, 1 AI self-healed selector, 1 Vision SoM fallback, and 1 Safety Gate confirmation pause.'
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
          pendingSafety: step.pauseForSafety ?? null,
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
          visionSnapshot: nextVision,
          timeline: nextTimeline,
          replayFrames: [...prev.replayFrames, frame],
          finalSummary: nextFinalSummary,
        };
      });

      if (step.pauseForSafety) {
        simAwaitingSafetyRef.current = true;
      } else if (simIndexRef.current < LIVE_SIMULATION_STEPS.length) {
        scheduleNextSimStep();
      }
    }, scaledDelay);
  }, [clearSimTimer]);

  const runLiveSimulation = useCallback(() => {
    disconnectWs();
    clearSimTimer();
    clearReplayTimer();
    simIndexRef.current = 0;
    simAwaitingSafetyRef.current = false;

    setState((prev) => ({
      ...prev,
      connectionMode: 'simulation',
      deviceModel: 'Pixel Emulator (Browser Simulation)',
      goal: SIMULATION_GOAL,
      status: 'RUNNING',
      phase: 'OBSERVING',
      activeNode: 'OBSERVE',
      visitedNodes: ['OBSERVE'],
      nodeHitCounts: { ...INITIAL_NODE_HIT_COUNTS, OBSERVE: 1 },
      lastThought: 'Observing compressed Android accessibility tree (<= 60 nodes)...',
      lastActionSummary: 'Observing • Initial snapshot captured',
      metrics: { ...INITIAL_METRICS },
      pendingSafety: null,
      uiTreeSnapshot: { ...SIMULATION_UI_TREE_SNAPSHOT, timestamp: Date.now() },
      visionSnapshot: null,
      timeline: [],
      replayFrames: [],
      replayIndex: null,
      isReplayPlaying: false,
      finalSummary: null,
      errorMessage: null,
    }));
    showToast('Local browser simulation started (Observe → Local Replay → Self-Heal → Vision SoM → Safety Gate).');
    scheduleNextSimStep();
  }, [clearReplayTimer, clearSimTimer, disconnectWs, scheduleNextSimStep, showToast]);

  const resolveSimulatedSafety = useCallback(
    (approved: boolean) => {
      if (state.connectionMode !== 'simulation' || !simAwaitingSafetyRef.current) return;
      simAwaitingSafetyRef.current = false;
      if (approved) {
        setState((prev) => ({ ...prev, pendingSafety: null, status: 'RUNNING' }));
        scheduleNextSimStep();
      } else {
        clearSimTimer();
        setState((prev) => ({
          ...prev,
          pendingSafety: null,
          status: 'CANCELLED',
          phase: 'SAFETY_PAUSE',
          lastActionSummary: 'Cancelled • Simulated Safety Gate denied',
        }));
      }
    },
    [clearSimTimer, scheduleNextSimStep, state.connectionMode],
  );

  const toggleSimulationSpeed = useCallback(() => {
    const next: 1 | 2 = simSpeedRef.current === 1 ? 2 : 1;
    simSpeedRef.current = next;
    setState((prev) => ({ ...prev, simulationSpeed: next }));
    showToast(`Simulation speed set to ${next}x`);
  }, [showToast]);

  const applyFrameSnapshot = useCallback((frame: SessionReplayFrame, idx: number) => {
    setState((prev) => ({
      ...prev,
      replayIndex: idx,
      status: frame.status,
      phase: frame.phase,
      activeNode: frame.activeNode,
      visitedNodes: frame.visitedNodes,
      nodeHitCounts: frame.nodeHitCounts,
      lastThought: frame.lastThought,
      lastActionSummary: frame.lastActionSummary,
      metrics: frame.metrics,
      visionSnapshot: frame.visionSnapshot,
      pendingSafety: frame.pendingSafety,
      finalSummary: frame.finalSummary,
      timeline: frame.timelineSnapshot,
    }));
  }, []);

  const scrubToFrame = useCallback(
    (index: number) => {
      clearReplayTimer();
      setState((prev) => {
        if (prev.replayFrames.length === 0) return prev;
        const clamped = Math.max(0, Math.min(prev.replayFrames.length - 1, index));
        const frame = prev.replayFrames[clamped];
        return {
          ...prev,
          replayIndex: clamped,
          isReplayPlaying: false,
          status: frame.status,
          phase: frame.phase,
          activeNode: frame.activeNode,
          visitedNodes: frame.visitedNodes,
          nodeHitCounts: frame.nodeHitCounts,
          lastThought: frame.lastThought,
          lastActionSummary: frame.lastActionSummary,
          metrics: frame.metrics,
          visionSnapshot: frame.visionSnapshot,
          pendingSafety: frame.pendingSafety,
          finalSummary: frame.finalSummary,
          timeline: frame.timelineSnapshot,
        };
      });
    },
    [clearReplayTimer],
  );

  const stepReplay = useCallback(
    (delta: -1 | 1) => {
      const current = state.replayIndex ?? Math.max(0, state.replayFrames.length - 1);
      scrubToFrame(current + delta);
    },
    [scrubToFrame, state.replayFrames.length, state.replayIndex],
  );

  const toggleReplayPlayback = useCallback(() => {
    if (state.replayFrames.length === 0) return;
    if (state.isReplayPlaying) {
      clearReplayTimer();
      setState((prev) => ({ ...prev, isReplayPlaying: false }));
      return;
    }
    const startIdx =
      state.replayIndex !== null && state.replayIndex < state.replayFrames.length - 1
        ? state.replayIndex
        : 0;
    applyFrameSnapshot(state.replayFrames[startIdx], startIdx);
    setState((prev) => ({ ...prev, isReplayPlaying: true }));
    let cursor = startIdx;
    replayTimerRef.current = window.setInterval(() => {
      cursor += 1;
      if (cursor >= state.replayFrames.length) {
        clearReplayTimer();
        setState((prev) => ({ ...prev, isReplayPlaying: false }));
        return;
      }
      applyFrameSnapshot(state.replayFrames[cursor], cursor);
    }, 1000);
  }, [applyFrameSnapshot, clearReplayTimer, state.isReplayPlaying, state.replayFrames, state.replayIndex]);

  const exitReplayToLive = useCallback(() => {
    clearReplayTimer();
    setState((prev) => {
      const latest = prev.replayFrames[prev.replayFrames.length - 1];
      if (!latest) return { ...prev, replayIndex: null, isReplayPlaying: false };
      return {
        ...prev,
        replayIndex: null,
        isReplayPlaying: false,
        status: latest.status,
        phase: latest.phase,
        activeNode: latest.activeNode,
        visitedNodes: latest.visitedNodes,
        nodeHitCounts: latest.nodeHitCounts,
        lastThought: latest.lastThought,
        lastActionSummary: latest.lastActionSummary,
        metrics: latest.metrics,
        visionSnapshot: latest.visionSnapshot,
        pendingSafety: latest.pendingSafety,
        finalSummary: latest.finalSummary,
        timeline: latest.timelineSnapshot,
      };
    });
  }, [clearReplayTimer]);

  const loadShowcaseReplay = useCallback(
    (targetFrame?: number) => {
      clearSimTimer();
      clearReplayTimer();
      const frames = buildShowcaseReplayFrames();
      const idx = Math.max(0, Math.min(frames.length - 1, targetFrame ?? frames.length - 1));
      const frame = frames[idx];
      setState((prev) => ({
        ...prev,
        connectionMode: 'simulation',
        deviceModel: 'Pixel Emulator (Sample Session)',
        goal: SIMULATION_GOAL,
        uiTreeSnapshot: { ...SIMULATION_UI_TREE_SNAPSHOT, timestamp: Date.now() },
        replayFrames: frames,
        replayIndex: idx,
        isReplayPlaying: false,
        status: frame.status,
        phase: frame.phase,
        activeNode: frame.activeNode,
        visitedNodes: frame.visitedNodes,
        nodeHitCounts: frame.nodeHitCounts,
        lastThought: frame.lastThought,
        lastActionSummary: frame.lastActionSummary,
        metrics: frame.metrics,
        visionSnapshot: frame.visionSnapshot,
        pendingSafety: frame.pendingSafety,
        finalSummary: frame.finalSummary,
        timeline: frame.timelineSnapshot,
      }));
    },
    [clearReplayTimer, clearSimTimer],
  );

  useEffect(() => {
    return () => {
      clearSimTimer();
      clearReplayTimer();
      if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
      if (wsRef.current) wsRef.current.close();
    };
  }, [clearReplayTimer, clearSimTimer]);

  return {
    state,
    connectToAndroid,
    disconnectWs,
    sendPing,
    requestUiSnapshot,
    runLiveSimulation,
    resolveSimulatedSafety,
    toggleSimulationSpeed,
    scrubToFrame,
    stepReplay,
    toggleReplayPlayback,
    exitReplayToLive,
    loadShowcaseReplay,
    showToast,
  };
}
