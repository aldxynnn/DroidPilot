import { useCallback, useEffect, useRef, useState } from 'react';
import {
  LIVE_SIMULATION_STEPS,
  SIMULATION_GOAL,
} from '../data/simulationScript';
import type {
  AgentRunMode,
  BrainGraphNode,
  MissionControlCommand,
  MissionControlEvent,
  MissionControlMetrics,
  PendingSafetyPayload,
  ResearchComparisonReport,
  TelemetryLogEntry,
  VisionSomSnapshot,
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
  researchReport: ResearchComparisonReport | null;
  visionSnapshot: VisionSomSnapshot | null;
  timeline: TelemetryLogEntry[];
  finalSummary: string | null;
  errorMessage: string | null;
  toastMessage: string | null;
  simulationSpeed: 1 | 2;
  isSimPaused: boolean;
}

const INITIAL_HIT_COUNTS: Record<BrainGraphNode, number> = {
  OBSERVE: 0,
  START_NORMALIZER: 0,
  POPUP_GUARD: 0,
  FAST_REPLAY: 0,
  AI_PLAN: 0,
  VISION_FALLBACK: 0,
  SAFETY_GATE: 0,
  VERIFY: 0,
};

const INITIAL_METRICS: MissionControlMetrics = {
  currentStep: 0,
  maxSteps: 8,
  zeroTokenSteps: 0,
  healedSteps: 0,
  visionSteps: 0,
};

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
    nodeHitCounts: { ...INITIAL_HIT_COUNTS },
    lastThought: 'Ready to connect via adb forward tcp:8765 or launch Built-in Live Simulation.',
    lastActionSummary: 'Idle • Awaiting mission dispatch',
    metrics: { ...INITIAL_METRICS },
    pendingSafety: null,
    researchReport: null,
    visionSnapshot: null,
    timeline: [],
    finalSummary: null,
    errorMessage: null,
    toastMessage: null,
    simulationSpeed: 1,
    isSimPaused: false,
  });

  const wsRef = useRef<WebSocket | null>(null);
  const simTimerRef = useRef<number | null>(null);
  const simIndexRef = useRef<number>(0);
  const simPausedRef = useRef<boolean>(false);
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
      setState((prev) => {
        if (event.type === 'HELLO') {
          return {
            ...prev,
            deviceModel: event.deviceModel || prev.deviceModel,
            lastThought: event.message || prev.lastThought,
          };
        }

        if (event.type === 'COMMAND_ACK') {
          if (event.message) {
            showToast(`${event.accepted ? '✓' : '✕'} ${event.message}`);
          }
          return prev;
        }

        if (event.type === 'STEP_LOG') {
          const activeNode = event.activeNode || prev.activeNode;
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
          };
          const nextVisited = prev.visitedNodes.includes(activeNode)
            ? prev.visitedNodes
            : [...prev.visitedNodes, activeNode];
          return {
            ...prev,
            activeNode,
            visitedNodes: nextVisited,
            nodeHitCounts: {
              ...prev.nodeHitCounts,
              [activeNode]: (prev.nodeHitCounts[activeNode] ?? 0) + 1,
            },
            metrics: event.metrics ?? prev.metrics,
            timeline: [entry, ...prev.timeline].slice(0, 60),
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
            metrics: event.metrics ?? prev.metrics,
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
      simAwaitingSafetyRef.current = false;
      disconnectWs();

      const cleanPort = port.trim() || '8765';
      const cleanToken = token.trim();
      if (!cleanToken) {
        showToast('Session Token is required (copy from Android Settings → Mission Control Bridge).');
        return;
      }

      setState((prev) => ({
        ...prev,
        wsPort: cleanPort,
        sessionToken: cleanToken,
        connectionMode: 'connecting',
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
          errorMessage: err instanceof Error ? err.message : 'Unable to initialize WebSocket connection.',
        }));
      }
    },
    [clearSimTimer, disconnectWs, handleIncomingEvent, showToast],
  );

  const sendCommand = useCallback(
    (cmd: MissionControlCommand): boolean => {
      const ws = wsRef.current;
      if (!ws || ws.readyState !== WebSocket.OPEN) return false;
      ws.send(JSON.stringify({ ...cmd, requestId: `req-${Date.now()}` }));
      return true;
    },
    [],
  );

  // Built-in interactive browser simulation scheduler
  const scheduleNextSimStep = useCallback(() => {
    clearSimTimer();
    if (simPausedRef.current || simAwaitingSafetyRef.current) return;
    const stepIndex = simIndexRef.current;
    if (stepIndex >= LIVE_SIMULATION_STEPS.length) return;

    const step = LIVE_SIMULATION_STEPS[stepIndex];
    const scaledDelay = Math.max(280, Math.round(step.delayMs / simSpeedRef.current));

    simTimerRef.current = window.setTimeout(() => {
      simIndexRef.current = stepIndex + 1;
      const now = Date.now();

      setState((prev) => {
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
        };

        const visited = prev.visitedNodes.includes(step.activeNode)
          ? prev.visitedNodes
          : [...prev.visitedNodes, step.activeNode];

        const nextMetrics: MissionControlMetrics = {
          currentStep: step.stepNumber,
          maxSteps: LIVE_SIMULATION_STEPS.length,
          zeroTokenSteps: prev.metrics.zeroTokenSteps + (step.zeroTokenDelta ?? 0),
          healedSteps: prev.metrics.healedSteps + (step.healedDelta ?? 0),
          visionSteps: prev.metrics.visionSteps + (step.visionDelta ?? 0),
        };

        const isSafetyPause = Boolean(step.pauseForSafety);
        const isDone = step.phase === 'COMPLETED';

        return {
          ...prev,
          status: isSafetyPause ? 'WAITING_CONFIRMATION' : isDone ? 'COMPLETED' : 'RUNNING',
          phase: step.phase,
          activeNode: step.activeNode,
          visitedNodes: visited,
          nodeHitCounts: {
            ...prev.nodeHitCounts,
            [step.activeNode]: (prev.nodeHitCounts[step.activeNode] ?? 0) + 1,
          },
          lastThought: step.thought,
          lastActionSummary: step.actionSummary,
          metrics: nextMetrics,
          pendingSafety: step.pauseForSafety ?? null,
          visionSnapshot: step.visionSnapshot ?? prev.visionSnapshot,
          researchReport: step.researchReport ?? prev.researchReport,
          timeline: [entry, ...prev.timeline],
          finalSummary: isDone
            ? 'Live Simulation Complete: 4 0-Token steps, 1 AI Self-Heal (Room DB persisted), 1 Vision SoM WebView rescue, 3-item Cross-App Comparison, and 1 Safety Gate approval.'
            : prev.finalSummary,
        };
      });

      if (step.pauseForSafety) {
        simAwaitingSafetyRef.current = true;
      } else if (simIndexRef.current < LIVE_SIMULATION_STEPS.length) {
        scheduleNextSimStep();
      }
    }, scaledDelay);
  }, [clearSimTimer]);

  const runLiveSimulation = useCallback(
    (customGoal?: string, customMode?: AgentRunMode) => {
      disconnectWs();
      clearSimTimer();
      simIndexRef.current = 0;
      simPausedRef.current = false;
      simAwaitingSafetyRef.current = false;

      const activeGoal = customGoal?.trim() || SIMULATION_GOAL;
      const activeMode = customMode ?? 'RESEARCH_COMPARE';

      setState((prev) => ({
        ...prev,
        connectionMode: 'simulation',
        deviceModel: 'Pixel 9 Pro (Interactive Browser Simulation)',
        goal: activeGoal,
        runMode: activeMode,
        status: 'RUNNING',
        phase: 'OBSERVING',
        activeNode: 'OBSERVE',
        visitedNodes: ['OBSERVE'],
        nodeHitCounts: { ...INITIAL_HIT_COUNTS, OBSERVE: 1 },
        lastThought: 'Observing live Android accessibility tree (≤60 compressed nodes)...',
        lastActionSummary: 'Observing • Initial screen snapshot captured',
        metrics: {
          currentStep: 0,
          maxSteps: LIVE_SIMULATION_STEPS.length,
          zeroTokenSteps: 0,
          healedSteps: 0,
          visionSteps: 0,
        },
        pendingSafety: null,
        researchReport: null,
        visionSnapshot: null,
        timeline: [],
        finalSummary: null,
        errorMessage: null,
        isSimPaused: false,
      }));

      showToast('Live Simulation started — watch Pop-up Guard, Self-Healing, Vision SoM & Safety Gate');
      scheduleNextSimStep();
    },
    [clearSimTimer, disconnectWs, scheduleNextSimStep, showToast],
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
        setState((prev) => ({ ...prev, goal: trimmed, runMode: mode }));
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
    setState((prev) => ({
      ...prev,
      status: 'CANCELLED',
      phase: 'IDLE',
      pendingSafety: null,
      isSimPaused: false,
      lastActionSummary: 'Emergency Stop • Execution halted by operator',
    }));
    showToast('Mission halted by operator.');
  }, [clearSimTimer, sendCommand, showToast, state.connectionMode]);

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
            finalSummary: 'Operator denied sensitive payment action at Safety Gate. Zero funds moved.',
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
        showToast(`Connect Android via ADB loopback to push '${skillName}' directly, or scan QR / Copy JSON.`);
      }
    },
    [sendCommand, showToast, state.connectionMode],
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

  useEffect(() => {
    return () => {
      clearSimTimer();
      if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
      if (wsRef.current) wsRef.current.close();
    };
  }, [clearSimTimer]);

  return {
    state,
    connectToAndroid,
    disconnectWs,
    runLiveSimulation,
    startMission,
    pauseMission,
    resumeMission,
    stopMission,
    approveSafetyGate,
    importSkillToDevice,
    toggleSimulationSpeed,
    setGoal,
    setRunMode,
    showToast,
  };
}
