import { useEffect, useState } from 'react';
import { X } from 'lucide-react';
import { InspectorHeader, type InspectorTheme } from './components/InspectorHeader';
import { LiveBridgeBar } from './components/LiveBridgeBar';
import { StepDetailPane } from './components/StepDetailPane';
import { StepTraceList } from './components/StepTraceList';
import { useInspector } from './hooks/useInspector';

const THEME_STORAGE_KEY = 'droidpilot-inspector-theme';

function readInitialTheme(): InspectorTheme {
  try {
    const saved = window.localStorage.getItem(THEME_STORAGE_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch {
    // Ignore storage restrictions.
  }
  return 'dark';
}

export function App() {
  const {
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
  } = useInspector();

  const [theme, setTheme] = useState<InspectorTheme>(readInitialTheme);

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) {
      meta.setAttribute('content', theme === 'light' ? '#F7F6F2' : '#0E0F11');
    }
    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, theme);
    } catch {
      // Ignore storage restrictions.
    }
  }, [theme]);

  const selectedStep =
    state.selectedStepIndex !== null ? state.steps[state.selectedStepIndex] ?? null : null;

  const noticeClass = (() => {
    if (!state.notice) return '';
    switch (state.notice.tone) {
      case 'ok':
        return 'border-ok/40 bg-ok-soft text-ok';
      case 'error':
        return 'border-danger/40 bg-danger-soft text-danger';
      default:
        return 'border-line-strong bg-elevated text-ink-secondary';
    }
  })();

  return (
    <div className="min-h-dvh bg-canvas text-ink">
      <InspectorHeader
        mode={state.mode}
        connectionStatus={state.connectionStatus}
        wsPort={state.wsPort}
        theme={theme}
        onModeChange={setMode}
        onToggleTheme={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
      />

      <main className="mx-auto max-w-[1440px] space-y-4 px-4 py-4 sm:px-6 sm:py-5">
        {state.mode === 'live' && (
          <LiveBridgeBar
            connectionStatus={state.connectionStatus}
            connectionError={state.connectionError}
            wsPort={state.wsPort}
            sessionToken={state.sessionToken}
            hasSteps={state.steps.length > 0}
            onPortChange={setPort}
            onTokenChange={setToken}
            onConnect={() => connect()}
            onDisconnect={disconnect}
            onPing={sendPing}
            onRequestSnapshot={requestUiSnapshot}
            onResetTrace={resetLiveTrace}
          />
        )}

        {state.notice && (
          <div
            role="status"
            className={`flex items-center justify-between gap-3 rounded-md border px-3.5 py-2 text-xs ${noticeClass}`}
          >
            <span className="font-mono">{state.notice.message}</span>
            <button
              type="button"
              onClick={clearNotice}
              aria-label="Dismiss status notice"
              className="shrink-0 rounded-md p-0.5 text-ink-secondary hover:text-ink"
            >
              <X className="h-3.5 w-3.5" strokeWidth={1.5} />
            </button>
          </div>
        )}

        <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
          <div className="min-w-0 lg:col-span-5">
            <StepTraceList
              mode={state.mode}
              deviceModel={state.deviceModel}
              goal={state.goal}
              runStatus={state.runStatus}
              metrics={state.metrics}
              steps={state.steps}
              selectedStepIndex={state.selectedStepIndex}
              onSelectStep={selectStep}
              onStepBy={stepBy}
              onOpenSample={() => setMode('sample')}
            />
          </div>

          <div className="min-w-0 lg:col-span-7">
            <StepDetailPane
              mode={state.mode}
              step={selectedStep}
              latestUiSnapshot={state.latestUiSnapshot}
              livePendingSafety={state.livePendingSafety}
              isConnected={state.connectionStatus === 'connected'}
              onRefreshSnapshot={requestUiSnapshot}
              onSwitchToLive={() => setMode('live')}
            />
          </div>
        </div>
      </main>
    </div>
  );
}

export default App;
