import React, { useState } from 'react';
import {
  Activity,
  AlertCircle,
  Check,
  Copy,
  Loader2,
  Plug,
  RefreshCw,
  Trash2,
  Unplug,
} from 'lucide-react';
import type { ConnectionStatus } from '../types/inspector';

interface LiveBridgeBarProps {
  connectionStatus: ConnectionStatus;
  connectionError: string | null;
  wsPort: string;
  sessionToken: string;
  hasSteps: boolean;
  onPortChange: (port: string) => void;
  onTokenChange: (token: string) => void;
  onConnect: () => void;
  onDisconnect: () => void;
  onPing: () => void;
  onRequestSnapshot: () => void;
  onResetTrace: () => void;
}

export const LiveBridgeBar: React.FC<LiveBridgeBarProps> = ({
  connectionStatus,
  connectionError,
  wsPort,
  sessionToken,
  hasSteps,
  onPortChange,
  onTokenChange,
  onConnect,
  onDisconnect,
  onPing,
  onRequestSnapshot,
  onResetTrace,
}) => {
  const [copied, setCopied] = useState(false);
  const effectivePort = wsPort.trim() || '8765';
  const adbCommand = `adb forward tcp:${effectivePort} tcp:${effectivePort}`;
  const isConnected = connectionStatus === 'connected';
  const isConnecting = connectionStatus === 'connecting';

  const handleCopyCommand = async () => {
    try {
      await navigator.clipboard.writeText(adbCommand);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1600);
    } catch {
      // Clipboard API may be unavailable in non-HTTPS contexts.
    }
  };

  const handleSubmit = (evt: React.FormEvent) => {
    evt.preventDefault();
    if (isConnected) {
      onDisconnect();
    } else {
      onConnect();
    }
  };

  return (
    <section
      aria-label="Live ADB bridge connection"
      className="rounded-lg border border-line bg-surface p-4"
    >
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2 border-b border-line pb-3">
        <div className="min-w-0">
          <h2 className="text-sm font-semibold text-ink">
            Loopback WebSocket Bridge
          </h2>
          <p className="text-xs text-ink-secondary">
            Binds to <code className="text-accent">127.0.0.1</code> only. Remote commands are restricted to{' '}
            <code className="text-ink">PING</code> and <code className="text-ink">GET_UI_SNAPSHOT</code>.
          </p>
        </div>

        <div className="flex max-w-full items-center gap-2 rounded-md border border-line bg-deep px-2.5 py-1.5">
          <code className="truncate font-mono text-xs text-ok">{adbCommand}</code>
          <button
            type="button"
            onClick={handleCopyCommand}
            className="inline-flex shrink-0 items-center gap-1 rounded-md border border-line-strong bg-elevated px-2 py-0.5 text-xs font-medium text-ink-secondary transition-colors hover:text-ink"
          >
            {copied ? (
              <Check className="h-3.5 w-3.5 text-ok" strokeWidth={1.75} />
            ) : (
              <Copy className="h-3.5 w-3.5" strokeWidth={1.5} />
            )}
            <span>{copied ? 'Copied' : 'Copy'}</span>
          </button>
        </div>
      </div>

      <form onSubmit={handleSubmit} className="grid grid-cols-1 gap-3 md:grid-cols-12 md:items-end">
        <div className="md:col-span-2">
          <label htmlFor="bridge-port" className="mb-1 block text-xs font-medium text-ink-secondary">
            Local port
          </label>
          <input
            id="bridge-port"
            type="text"
            inputMode="numeric"
            value={wsPort}
            disabled={isConnected || isConnecting}
            onChange={(e) => onPortChange(e.target.value)}
            placeholder="8765"
            className="w-full rounded-md border border-line-strong bg-deep px-3 py-2 font-mono text-xs text-ink placeholder:text-ink-muted disabled:opacity-60 tabular-nums"
          />
        </div>

        <div className="md:col-span-6">
          <label htmlFor="bridge-token" className="mb-1 block text-xs font-medium text-ink-secondary">
            192-bit session token (Android Settings -&gt; Debug Bridge)
          </label>
          <input
            id="bridge-token"
            type="password"
            value={sessionToken}
            disabled={isConnected || isConnecting}
            onChange={(e) => onTokenChange(e.target.value)}
            placeholder="Paste 32-character token from device"
            autoComplete="off"
            className="w-full rounded-md border border-line-strong bg-deep px-3 py-2 font-mono text-xs text-ink placeholder:text-ink-muted disabled:opacity-60"
          />
        </div>

        <div className="flex flex-wrap items-center gap-2 md:col-span-4 md:justify-end">
          {isConnected ? (
            <>
              <button
                type="button"
                onClick={onPing}
                className="inline-flex items-center gap-1.5 rounded-md border border-line-strong bg-elevated px-3 py-2 text-xs font-medium text-ink transition-colors hover:border-accent/50"
              >
                <Activity className="h-3.5 w-3.5 text-accent" strokeWidth={1.5} />
                <span>Ping</span>
              </button>
              <button
                type="button"
                onClick={onRequestSnapshot}
                className="inline-flex items-center gap-1.5 rounded-md border border-line-strong bg-elevated px-3 py-2 text-xs font-medium text-ink transition-colors hover:border-accent/50"
              >
                <RefreshCw className="h-3.5 w-3.5 text-accent" strokeWidth={1.5} />
                <span>Snapshot</span>
              </button>
              <button
                type="submit"
                className="inline-flex items-center gap-1.5 rounded-md border border-danger/45 bg-danger-soft px-3 py-2 text-xs font-semibold text-danger transition-colors hover:bg-elevated"
              >
                <Unplug className="h-3.5 w-3.5" strokeWidth={1.5} />
                <span>Disconnect</span>
              </button>
            </>
          ) : (
            <button
              type="submit"
              disabled={isConnecting}
              className="inline-flex items-center gap-1.5 rounded-md bg-accent px-4 py-2 text-xs font-semibold text-accent-ink transition-colors hover:bg-accent-hover disabled:opacity-70"
            >
              {isConnecting ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" strokeWidth={1.75} />
              ) : (
                <Plug className="h-3.5 w-3.5" strokeWidth={1.75} />
              )}
              <span>{isConnecting ? 'Connecting...' : 'Connect Bridge'}</span>
            </button>
          )}

          {hasSteps && (
            <button
              type="button"
              onClick={onResetTrace}
              title="Clear recorded live steps"
              className="inline-flex items-center gap-1 rounded-md border border-line-strong bg-deep px-2.5 py-2 text-xs text-ink-secondary transition-colors hover:text-ink"
            >
              <Trash2 className="h-3.5 w-3.5" strokeWidth={1.5} />
              <span>Clear</span>
            </button>
          )}
        </div>
      </form>

      {connectionStatus === 'error' && connectionError && (
        <div
          role="alert"
          className="mt-3 flex flex-wrap items-start justify-between gap-3 rounded-md border border-danger/40 bg-danger-soft p-3 text-xs text-ink"
        >
          <div className="flex min-w-0 items-start gap-2">
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-danger" strokeWidth={1.5} />
            <p className="leading-relaxed text-ink">{connectionError}</p>
          </div>
          <button
            type="button"
            onClick={onConnect}
            className="shrink-0 rounded-md border border-danger/45 bg-surface px-2.5 py-1 font-medium text-danger transition-colors hover:bg-elevated"
          >
            Retry
          </button>
        </div>
      )}
    </section>
  );
};
