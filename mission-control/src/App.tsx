import { useEffect, useMemo, useState } from 'react';
import { Activity, RefreshCw, X } from 'lucide-react';
import { InspectorHeader, type InspectorTheme } from './components/InspectorHeader';
import { LiveBridgeBar } from './components/LiveBridgeBar';
import { StepDetailPane } from './components/StepDetailPane';
import { StepTraceList } from './components/StepTraceList';
import { useInspector } from './hooks/useInspector';
import { getStrings, type InspectorLanguage } from './lib/i18n';

const THEME_STORAGE_KEY = 'droidpilot-inspector-theme';
const LANG_STORAGE_KEY = 'droidpilot-inspector-lang';

function readInitialTheme(): InspectorTheme {
  try {
    const saved = window.localStorage.getItem(THEME_STORAGE_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch {
    // Ignore storage restrictions.
  }
  return 'dark';
}

function readInitialLanguage(): InspectorLanguage {
  try {
    const saved = window.localStorage.getItem(LANG_STORAGE_KEY);
    if (saved === 'en' || saved === 'id') return saved;
  } catch {
    // Ignore storage restrictions.
  }
  return 'id';
}

export function App() {
  const [theme, setTheme] = useState<InspectorTheme>(readInitialTheme);
  const [language, setLanguage] = useState<InspectorLanguage>(readInitialLanguage);
  const strings = useMemo(() => getStrings(language), [language]);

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
    notify,
    exportTrace,
    importTraceFromText,
  } = useInspector(strings);

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) {
      meta.setAttribute('content', theme === 'light' ? '#ECF1F8' : '#070A10');
    }
    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, theme);
    } catch {
      // Ignore storage restrictions.
    }
  }, [theme]);

  useEffect(() => {
    document.documentElement.setAttribute('lang', language);
    try {
      window.localStorage.setItem(LANG_STORAGE_KEY, language);
    } catch {
      // Ignore storage restrictions.
    }
  }, [language]);

  const selectedStep =
    state.selectedStepIndex !== null ? state.steps[state.selectedStepIndex] ?? null : null;

  const isLiveEmpty =
    state.mode === 'live' && state.steps.length === 0 && state.latestUiSnapshot === null;

  const isConnected = state.connectionStatus === 'connected';
  const effectivePort = state.wsPort.trim() || '8765';

  const noticeClass = (() => {
    if (!state.notice) return '';
    switch (state.notice.tone) {
      case 'ok':
        return 'border-ok/35 bg-ok-soft text-ok';
      case 'error':
        return 'border-danger/35 bg-danger-soft text-danger';
      default:
        return 'border-line-strong bg-elevated text-ink-secondary';
    }
  })();

  return (
    <div className="flex min-h-dvh flex-col text-ink">
      <InspectorHeader
        mode={state.mode}
        connectionStatus={state.connectionStatus}
        wsPort={state.wsPort}
        theme={theme}
        strings={strings}
        onModeChange={setMode}
        onToggleTheme={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
        onToggleLanguage={() => setLanguage((prev) => (prev === 'id' ? 'en' : 'id'))}
      />

      <main className="mx-auto flex w-full max-w-[1440px] flex-1 flex-col gap-3.5 px-4 py-4 sm:px-6">
        {state.mode === 'sample' && (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-line bg-deep px-4 py-2 text-xs">
            <span className="text-ink-secondary">{strings.sampleBannerText}</span>
            <button
              type="button"
              onClick={() => setMode('live')}
              className="shrink-0 font-semibold text-accent transition-colors hover:text-accent-hover"
            >
              {strings.sampleBannerAction}
            </button>
          </div>
        )}

        {state.mode === 'live' && (
          <LiveBridgeBar
            connectionStatus={state.connectionStatus}
            connectionError={state.connectionError}
            wsPort={state.wsPort}
            sessionToken={state.sessionToken}
            hasSteps={state.steps.length > 0}
            strings={strings}
            onPortChange={setPort}
            onTokenChange={setToken}
            onConnect={() => connect()}
            onDisconnect={disconnect}
            onPing={sendPing}
            onRequestSnapshot={requestUiSnapshot}
            onResetTrace={resetLiveTrace}
            onExportTrace={exportTrace}
            onImportTrace={importTraceFromText}
          />
        )}

        {state.notice && (
          <div
            role="status"
            className={`flex items-center justify-between gap-3 rounded-xl border px-3.5 py-2 text-xs ${noticeClass}`}
          >
            <span className="font-mono">{state.notice.message}</span>
            <button
              type="button"
              onClick={clearNotice}
              aria-label={strings.dismissNotice}
              className="shrink-0 rounded-md p-0.5 text-ink-secondary hover:text-ink"
            >
              <X className="h-3.5 w-3.5" strokeWidth={1.6} />
            </button>
          </div>
        )}

        {isLiveEmpty ? (
          <section className="spatial-card flex flex-1 items-center justify-center rounded-2xl px-6 py-12">
            {isConnected ? (
              <div className="mx-auto flex max-w-md flex-col items-center text-center">
                <span className="mb-3 inline-flex items-center gap-2 text-xs font-medium text-ok">
                  <span className="h-2 w-2 rounded-full bg-ok" />
                  <span>{strings.statusConnected(effectivePort)}</span>
                </span>
                <h2 className="text-lg font-semibold tracking-tight text-ink">
                  {strings.liveConnectedTitle(state.deviceModel)}
                </h2>
                <p className="mt-2 text-sm leading-relaxed text-ink-secondary">
                  {strings.liveConnectedDesc}
                </p>
                <div className="mt-6 flex flex-wrap items-center justify-center gap-2.5">
                  <button
                    type="button"
                    onClick={requestUiSnapshot}
                    className="inline-flex items-center gap-1.5 rounded-full bg-accent px-4 py-2 text-xs font-semibold text-accent-ink transition-colors hover:bg-accent-hover"
                  >
                    <RefreshCw className="h-3.5 w-3.5" strokeWidth={1.8} />
                    <span>{strings.takeSnapshotCta}</span>
                  </button>
                  <button
                    type="button"
                    onClick={sendPing}
                    className="inline-flex items-center gap-1.5 rounded-full border border-line-strong bg-elevated px-4 py-2 text-xs font-medium text-ink transition-colors hover:border-accent/50"
                  >
                    <Activity className="h-3.5 w-3.5 text-accent" strokeWidth={1.7} />
                    <span>{strings.testPingCta}</span>
                  </button>
                </div>
              </div>
            ) : (
              <div className="mx-auto w-full max-w-2xl">
                <div className="text-center">
                  <h2 className="text-lg font-semibold tracking-tight text-ink">
                    {strings.liveSetupTitle}
                  </h2>
                  <p className="mt-1.5 text-sm text-ink-secondary">
                    {strings.liveSetupSubtitle}
                  </p>
                </div>

                <ol className="mt-7 grid grid-cols-1 gap-3 sm:grid-cols-3">
                  <li className="rounded-xl border border-line bg-deep p-4">
                    <span className="font-mono text-xs font-semibold text-accent">01</span>
                    <h3 className="mt-2 text-sm font-semibold text-ink">{strings.step1Title}</h3>
                    <p className="mt-1 text-xs leading-relaxed text-ink-secondary">{strings.step1Desc}</p>
                  </li>
                  <li className="rounded-xl border border-line bg-deep p-4">
                    <span className="font-mono text-xs font-semibold text-accent">02</span>
                    <h3 className="mt-2 text-sm font-semibold text-ink">{strings.step2Title}</h3>
                    <p className="mt-1 text-xs leading-relaxed text-ink-secondary">
                      {strings.step2Desc(effectivePort)}
                    </p>
                  </li>
                  <li className="rounded-xl border border-line bg-deep p-4">
                    <span className="font-mono text-xs font-semibold text-accent">03</span>
                    <h3 className="mt-2 text-sm font-semibold text-ink">{strings.step3Title}</h3>
                    <p className="mt-1 text-xs leading-relaxed text-ink-secondary">{strings.step3Desc}</p>
                  </li>
                </ol>

                <div className="mt-6 text-center">
                  <button
                    type="button"
                    onClick={() => setMode('sample')}
                    className="rounded-full border border-line-strong bg-elevated px-4 py-2 text-xs font-medium text-ink transition-colors hover:border-accent/50"
                  >
                    {strings.openSampleButton}
                  </button>
                </div>
              </div>
            )}
          </section>
        ) : (
          <div className="spatial-card grid flex-1 grid-cols-1 overflow-hidden rounded-2xl lg:grid-cols-12">
            <div className="min-w-0 border-b border-line lg:col-span-5 lg:border-b-0 lg:border-r">
              <StepTraceList
                deviceModel={state.deviceModel}
                goal={state.goal}
                runStatus={state.runStatus}
                metrics={state.metrics}
                steps={state.steps}
                selectedStepIndex={state.selectedStepIndex}
                strings={strings}
                onSelectStep={selectStep}
                onStepBy={stepBy}
                onExportTrace={exportTrace}
              />
            </div>

            <div className="min-w-0 lg:col-span-7">
              <StepDetailPane
                mode={state.mode}
                step={selectedStep}
                latestUiSnapshot={state.latestUiSnapshot}
                livePendingSafety={state.livePendingSafety}
                agentError={state.agentError}
                isConnected={isConnected}
                strings={strings}
                onRefreshSnapshot={requestUiSnapshot}
                onNotify={notify}
              />
            </div>
          </div>
        )}
      </main>
    </div>
  );
}

export default App;
