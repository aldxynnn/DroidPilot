import React from 'react';
import { Lock, Moon, Sun } from 'lucide-react';
import type { ConnectionStatus, InspectorMode } from '../types/inspector';

export type InspectorTheme = 'dark' | 'light';

interface InspectorHeaderProps {
  mode: InspectorMode;
  connectionStatus: ConnectionStatus;
  wsPort: string;
  theme: InspectorTheme;
  onModeChange: (mode: InspectorMode) => void;
  onToggleTheme: () => void;
}

export const InspectorHeader: React.FC<InspectorHeaderProps> = ({
  mode,
  connectionStatus,
  wsPort,
  theme,
  onModeChange,
  onToggleTheme,
}) => {
  const statusIndicator = (() => {
    if (mode === 'sample') {
      return {
        label: 'Demo Trace',
        dotClass: 'bg-accent',
        pillClass: 'border-accent/40 bg-accent-soft text-accent',
      };
    }
    switch (connectionStatus) {
      case 'connected':
        return {
          label: `127.0.0.1:${wsPort}`,
          dotClass: 'bg-ok',
          pillClass: 'border-ok/40 bg-ok-soft text-ok',
        };
      case 'connecting':
        return {
          label: 'Connecting...',
          dotClass: 'bg-warn',
          pillClass: 'border-warn/40 bg-warn-soft text-warn',
        };
      case 'error':
        return {
          label: 'Bridge Error',
          dotClass: 'bg-danger',
          pillClass: 'border-danger/40 bg-danger-soft text-danger',
        };
      default:
        return {
          label: 'Disconnected',
          dotClass: 'bg-ink-muted',
          pillClass: 'border-line-strong bg-elevated text-ink-secondary',
        };
    }
  })();

  return (
    <header className="border-b border-line bg-surface">
      <div className="mx-auto flex max-w-[1440px] flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
        <div className="flex items-center gap-2.5">
          <div
            aria-hidden="true"
            className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-accent/45 bg-accent-soft text-accent"
          >
            <svg viewBox="0 0 24 24" className="h-4 w-4" fill="none">
              <path
                d="M8.5 6.5L16.5 12L8.5 17.5"
                stroke="currentColor"
                strokeWidth="2.2"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            </svg>
          </div>
          <div className="flex min-w-0 items-center gap-2">
            <h1 className="truncate text-sm font-semibold tracking-tight text-ink">
              DroidPilot Debug Inspector
            </h1>
            <span className="shrink-0 rounded-md border border-line-strong bg-elevated px-1.5 py-0.5 font-mono text-xs text-ink-secondary tabular-nums">
              v1.0.0
            </span>
          </div>
        </div>

        <nav
          aria-label="Inspector mode"
          className="flex max-w-full flex-wrap items-center gap-1 rounded-md border border-line bg-deep p-1"
        >
          <button
            type="button"
            aria-pressed={mode === 'sample'}
            onClick={() => onModeChange('sample')}
            className={`whitespace-nowrap rounded-md px-2.5 py-1.5 text-xs font-medium transition-colors sm:px-3 ${
              mode === 'sample'
                ? 'bg-surface text-accent ring-1 ring-accent/40'
                : 'text-ink-secondary hover:text-ink'
            }`}
          >
            Sample Trace (Demo)
          </button>
          <button
            type="button"
            aria-pressed={mode === 'live'}
            onClick={() => onModeChange('live')}
            className={`whitespace-nowrap rounded-md px-2.5 py-1.5 text-xs font-medium transition-colors sm:px-3 ${
              mode === 'live'
                ? 'bg-surface text-accent ring-1 ring-accent/40'
                : 'text-ink-secondary hover:text-ink'
            }`}
          >
            Live ADB Bridge
          </button>
        </nav>

        <div className="flex items-center gap-2">
          <span
            className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 font-mono text-xs font-medium ${statusIndicator.pillClass}`}
          >
            <span className={`h-2 w-2 rounded-full ${statusIndicator.dotClass}`} />
            <span>{statusIndicator.label}</span>
          </span>
          <span className="hidden items-center gap-1 rounded-md border border-line bg-deep px-2 py-1 font-mono text-xs text-ink-muted md:inline-flex">
            <Lock className="h-3.5 w-3.5" strokeWidth={1.5} />
            <span>Read-Only</span>
          </span>
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
            title={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
            className="inline-flex items-center gap-1.5 rounded-md border border-line-strong bg-elevated px-2.5 py-1.5 text-xs font-medium text-ink transition-colors hover:border-accent/50"
          >
            {theme === 'dark' ? (
              <Sun className="h-3.5 w-3.5 text-accent" strokeWidth={1.6} />
            ) : (
              <Moon className="h-3.5 w-3.5 text-accent" strokeWidth={1.6} />
            )}
            <span className="hidden sm:inline">{theme === 'dark' ? 'Light' : 'Dark'}</span>
          </button>
        </div>
      </div>
    </header>
  );
};
