import React from 'react';
import { Moon, Sun } from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
import type { ConnectionStatus, InspectorMode } from '../types/inspector';

export type InspectorTheme = 'dark' | 'light';

interface InspectorHeaderProps {
  mode: InspectorMode;
  connectionStatus: ConnectionStatus;
  wsPort: string;
  theme: InspectorTheme;
  strings: InspectorStrings;
  onModeChange: (mode: InspectorMode) => void;
  onToggleTheme: () => void;
  onToggleLanguage: () => void;
}

export const InspectorHeader: React.FC<InspectorHeaderProps> = ({
  mode,
  connectionStatus,
  wsPort,
  theme,
  strings,
  onModeChange,
  onToggleTheme,
  onToggleLanguage,
}) => {
  const status = (() => {
    if (mode === 'sample') {
      return {
        label: strings.statusSample,
        dotClass: 'bg-accent',
        textClass: 'text-ink-secondary',
      };
    }
    switch (connectionStatus) {
      case 'connected':
        return {
          label: strings.statusConnected(wsPort),
          dotClass: 'bg-ok',
          textClass: 'text-ok',
        };
      case 'connecting':
        return {
          label: strings.statusConnecting,
          dotClass: 'bg-warn',
          textClass: 'text-warn',
        };
      case 'error':
        return {
          label: strings.statusError,
          dotClass: 'bg-danger',
          textClass: 'text-danger',
        };
      default:
        return {
          label: strings.statusDisconnected,
          dotClass: 'bg-ink-muted',
          textClass: 'text-ink-secondary',
        };
    }
  })();

  return (
    <header className="spatial-header sticky top-0 z-20">
      <div className="mx-auto flex max-w-[1440px] flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
        {/* Pure typographic wordmark — matches Android app headers with zero icon badge */}
        <div className="flex min-w-0 items-baseline gap-2.5">
          <h1 className="truncate text-base font-semibold tracking-tight text-ink">
            DroidPilot
          </h1>
          <span className="shrink-0 text-xs font-medium text-ink-muted">
            {strings.appSubtitle}
          </span>
        </div>

        <nav
          aria-label="Inspector mode"
          className="flex max-w-full items-center gap-1 rounded-full border border-line bg-deep p-1"
        >
          <button
            type="button"
            aria-pressed={mode === 'live'}
            onClick={() => onModeChange('live')}
            className={`whitespace-nowrap rounded-full px-3.5 py-1 text-xs font-medium transition-colors ${
              mode === 'live'
                ? 'bg-elevated text-ink ring-1 ring-line-strong'
                : 'text-ink-secondary hover:text-ink'
            }`}
          >
            {strings.modeLive}
          </button>
          <button
            type="button"
            aria-pressed={mode === 'sample'}
            onClick={() => onModeChange('sample')}
            className={`whitespace-nowrap rounded-full px-3.5 py-1 text-xs font-medium transition-colors ${
              mode === 'sample'
                ? 'bg-elevated text-ink ring-1 ring-line-strong'
                : 'text-ink-secondary hover:text-ink'
            }`}
          >
            {strings.modeSample}
          </button>
        </nav>

        <div className="flex items-center gap-2.5">
          {/* Calm inline status dot + text (zero bordered pill clutter, matches Android InlineStatusText) */}
          <span className={`inline-flex items-center gap-1.5 text-xs font-medium ${status.textClass}`}>
            <span className={`h-[7px] w-[7px] shrink-0 rounded-full ${status.dotClass}`} />
            <span className="whitespace-nowrap font-mono">{status.label}</span>
          </span>

          <button
            type="button"
            onClick={onToggleLanguage}
            title={strings.langToggleTitle}
            aria-label={strings.langToggleTitle}
            className="inline-flex h-8 items-center rounded-full border border-line-strong bg-elevated px-2.5 font-mono text-xs font-semibold text-ink transition-colors hover:border-accent/50"
          >
            {strings.language.toUpperCase()}
          </button>

          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={theme === 'dark' ? strings.themeToLight : strings.themeToDark}
            title={theme === 'dark' ? strings.themeToLight : strings.themeToDark}
            className="inline-flex h-8 items-center gap-1.5 rounded-full border border-line-strong bg-elevated px-3 text-xs font-medium text-ink transition-colors hover:border-accent/50"
          >
            {theme === 'dark' ? (
              <Sun className="h-3.5 w-3.5 text-accent" strokeWidth={1.7} />
            ) : (
              <Moon className="h-3.5 w-3.5 text-accent" strokeWidth={1.7} />
            )}
            <span className="hidden sm:inline">
              {theme === 'dark' ? strings.themeLightLabel : strings.themeDarkLabel}
            </span>
          </button>
        </div>
      </div>
    </header>
  );
};
