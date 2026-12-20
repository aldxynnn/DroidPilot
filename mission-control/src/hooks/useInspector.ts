import { useCallback, useEffect, useReducer, useRef } from 'react';
import { createEmptyLiveState, createSampleState, traceReducer } from '../lib/traceReducer';
import { LoopbackWebSocketClient } from '../lib/websocketClient';
import type { InspectorMode, InspectorState } from '../types/inspector';

function getInitialInspectorState(): InspectorState {
  if (typeof window === 'undefined') {
    return createSampleState(5);
  }
  const params = new URLSearchParams(window.location.search);
  const modeParam = params.get('mode')?.toLowerCase();
  if (modeParam === 'live') {
    return createEmptyLiveState();
  }
  const rawStep = params.get('step');
  const parsedStep = rawStep ? Number.parseInt(rawStep, 10) : NaN;
  const stepIndex = Number.isInteger(parsedStep) && parsedStep >= 1 ? parsedStep - 1 : 5;
  return createSampleState(stepIndex);
}

export function useInspector() {
  const [state, dispatch] = useReducer(traceReducer, undefined, getInitialInspectorState);
  const clientRef = useRef<LoopbackWebSocketClient | null>(null);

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
        notice: { tone: 'error', message: 'Not connected to the Android loopback bridge.' },
      });
    }
  }, []);

  const requestUiSnapshot = useCallback(() => {
    const ok = clientRef.current?.sendCommand({ type: 'GET_UI_SNAPSHOT' });
    if (!ok) {
      dispatch({
        type: 'SET_NOTICE',
        notice: { tone: 'error', message: 'Not connected to the Android loopback bridge.' },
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
  };
}
