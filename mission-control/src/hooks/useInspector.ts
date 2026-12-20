import { useCallback, useEffect, useReducer, useRef } from 'react';
import type { InspectorStrings } from '../lib/i18n';
import {
  createEmptyLiveState,
  createSampleState,
  traceReducer,
  type ImportedTracePayload,
} from '../lib/traceReducer';
import { LoopbackWebSocketClient } from '../lib/websocketClient';
import type { InspectorMode, InspectorState, TraceStep } from '../types/inspector';

function getInitialInspectorState(): InspectorState {
  if (typeof window === 'undefined') {
    return createSampleState(5);
  }
  const params = new URLSearchParams(window.location.search);
  const modeParam = params.get('mode')?.toLowerCase();
  const portParam = params.get('port')?.replace(/\D/g, '').slice(0, 5) || '8765';
  const tokenParam = params.get('token')?.trim() || '';
  if (modeParam === 'live') {
    return createEmptyLiveState(portParam, tokenParam);
  }
  const rawStep = params.get('step');
  const parsedStep = rawStep ? Number.parseInt(rawStep, 10) : NaN;
  const stepIndex = Number.isInteger(parsedStep) && parsedStep >= 1 ? parsedStep - 1 : 5;
  return createSampleState(stepIndex);
}

export function useInspector(strings: InspectorStrings) {
  const [state, dispatch] = useReducer(traceReducer, undefined, getInitialInspectorState);
  const clientRef = useRef<LoopbackWebSocketClient | null>(null);
  const stringsRef = useRef(strings);
  stringsRef.current = strings;

  if (clientRef.current === null) {
    clientRef.current = new LoopbackWebSocketClient();
  }

  const disconnect = useCallback(() => {
    clientRef.current?.disconnect();
    dispatch({ type: 'DISCONNECT' });
  }, []);

  const setMode = useCallback((mode: InspectorMode) => {
    if (mode === 'sample') {
      clientRef.current?.disconnect();
    }
    dispatch({ type: 'SET_MODE', mode });
  }, []);

  const connect = useCallback(
    (portOverride?: string, tokenOverride?: string) => {
      const targetPort = (portOverride ?? state.wsPort).trim() || '8765';
      const targetToken = (tokenOverride ?? state.sessionToken).trim();

      dispatch({ type: 'CONNECT_START', port: targetPort, token: targetToken });
      const validationError = clientRef.current?.connect(targetPort, targetToken, {
        onOpen: (connectedPort) => {
          dispatch({ type: 'CONNECT_OPEN', port: connectedPort });
        },
        onEvent: (event) => {
          dispatch({ type: 'BRIDGE_EVENT', event });
        },
        onError: (message) => {
          dispatch({ type: 'CONNECT_ERROR', message });
        },
        onClose: (clean, code) => {
          dispatch({ type: 'CONNECT_CLOSE', clean, code });
        },
      });
      if (validationError) {
        dispatch({ type: 'CONNECT_ERROR', message: validationError });
      }
    },
    [state.sessionToken, state.wsPort],
  );

  const sendPing = useCallback(() => {
    const ok = clientRef.current?.sendCommand({ type: 'PING' });
    if (!ok) {
      dispatch({
        type: 'SET_NOTICE',
        notice: { tone: 'error', message: stringsRef.current.errNotConnected },
      });
    }
  }, []);

  const requestUiSnapshot = useCallback(() => {
    const ok = clientRef.current?.sendCommand({ type: 'GET_UI_SNAPSHOT' });
    if (!ok) {
      dispatch({
        type: 'SET_NOTICE',
        notice: { tone: 'error', message: stringsRef.current.errNotConnected },
      });
    }
  }, []);

  const selectStep = useCallback((index: number) => {
    dispatch({ type: 'SELECT_STEP', index });
  }, []);

  const stepBy = useCallback((delta: -1 | 1) => {
    dispatch({ type: 'STEP_BY', delta });
  }, []);

  const setPort = useCallback((port: string) => {
    dispatch({ type: 'SET_PORT', port });
  }, []);

  const setToken = useCallback((token: string) => {
    dispatch({ type: 'SET_TOKEN', token });
  }, []);

  const resetLiveTrace = useCallback(() => {
    dispatch({ type: 'RESET_LIVE_TRACE' });
  }, []);

  const clearNotice = useCallback(() => {
    dispatch({ type: 'SET_NOTICE', notice: null });
  }, []);

  const notify = useCallback((tone: 'info' | 'ok' | 'error', message: string) => {
    dispatch({ type: 'SET_NOTICE', notice: { tone, message } });
  }, []);

  const exportTrace = useCallback(() => {
    if (state.steps.length === 0) return;
    const payload = {
      exportedAt: new Date().toISOString(),
      deviceModel: state.deviceModel,
      goal: state.goal,
      runStatus: state.runStatus,
      steps: state.steps,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `droidpilot-trace-${Date.now()}.json`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
    dispatch({
      type: 'SET_NOTICE',
      notice: { tone: 'ok', message: stringsRef.current.noticeExported(state.steps.length) },
    });
  }, [state.deviceModel, state.goal, state.runStatus, state.steps]);

  const importTraceFromText = useCallback((rawText: string) => {
    try {
      const parsed = JSON.parse(rawText) as Partial<ImportedTracePayload>;
      if (!parsed || !Array.isArray(parsed.steps)) {
        dispatch({
          type: 'SET_NOTICE',
          notice: { tone: 'error', message: stringsRef.current.errImportInvalid },
        });
        return;
      }
      const validSteps = parsed.steps.filter(
        (s): s is TraceStep =>
          typeof s === 'object' && s !== null && typeof s.stepNumber === 'number' && typeof s.actionType === 'string',
      );
      if (validSteps.length === 0) {
        dispatch({
          type: 'SET_NOTICE',
          notice: { tone: 'error', message: stringsRef.current.errImportInvalid },
        });
        return;
      }
      dispatch({
        type: 'IMPORT_TRACE',
        payload: {
          deviceModel: typeof parsed.deviceModel === 'string' ? parsed.deviceModel : undefined,
          goal: typeof parsed.goal === 'string' ? parsed.goal : undefined,
          runStatus: typeof parsed.runStatus === 'string' ? parsed.runStatus : undefined,
          steps: validSteps,
        },
        noticeMessage: stringsRef.current.noticeImported(validSteps.length),
      });
    } catch {
      dispatch({
        type: 'SET_NOTICE',
        notice: { tone: 'error', message: stringsRef.current.errImportInvalid },
      });
    }
  }, []);

  useEffect(() => {
    const onKeyDown = (evt: KeyboardEvent) => {
      const target = evt.target as HTMLElement | null;
      const tag = target?.tagName?.toLowerCase();
      if (tag === 'input' || tag === 'textarea' || target?.isContentEditable) {
        return;
      }
      if (evt.key === 'ArrowDown' || evt.key === 'j') {
        evt.preventDefault();
        dispatch({ type: 'STEP_BY', delta: 1 });
      } else if (evt.key === 'ArrowUp' || evt.key === 'k') {
        evt.preventDefault();
        dispatch({ type: 'STEP_BY', delta: -1 });
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
    };
  }, []);

  useEffect(() => {
    return () => {
      clientRef.current?.disconnect();
    };
  }, []);

  return {
    state,
    setMode,
    setPort,
    setToken,
    connect,
    disconnect,
    sendPing,
    requestUiSnapshot,
    selectStep,
    stepBy,
    resetLiveTrace,
    clearNotice,
    notify,
    exportTrace,
    importTraceFromText,
  };
}
