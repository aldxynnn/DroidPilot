import React, { useRef, useState } from 'react';
import {
  Activity,
  AlertCircle,
  Check,
  Copy,
  Download,
  Eye,
  EyeOff,
  Loader2,
  Plug,
  RefreshCw,
  Trash2,
  Unplug,
  Upload,
} from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
import type { ConnectionStatus } from '../types/inspector';

interface LiveBridgeBarProps {
  connectionStatus: ConnectionStatus;
  connectionError: string | null;
  wsPort: string;
  sessionToken: string;
  hasSteps: boolean;
  strings: InspectorStrings;
  onPortChange: (port: string) => void;
  onTokenChange: (token: string) => void;
  onConnect: () => void;
  onDisconnect: () => void;
  onPing: () => void;
  onRequestSnapshot: () => void;
  onResetTrace: () => void;
  onExportTrace: () => void;
  onImportTrace: (rawText: string) => void;
}

async function safeCopyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fall through to legacy textarea copy.
  }
  try {
    const el = document.createElement('textarea');
    el.value = text;
    el.style.position = 'fixed';
    el.style.opacity = '0';
    document.body.appendChild(el);
    el.select();
    const ok = document.execCommand('copy');
    el.remove();
    return ok;
  } catch {
    return false;
  }
}

export const LiveBridgeBar: React.FC<LiveBridgeBarProps> = ({
  connectionStatus,
  connectionError,
  wsPort,
  sessionToken,
  hasSteps,
  strings,
  onPortChange,
  onTokenChange,
  onConnect,
  onDisconnect,
  onPing,
  onRequestSnapshot,
  onResetTrace,
  onExportTrace,
  onImportTrace,
}) => {
  const [copied, setCopied] = useState(false);
  const [showToken, setShowToken] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const effectivePort = wsPort.trim() || '8765';
  const adbCommand = `adb forward tcp:${effectivePort} tcp:${effectivePort}`;
  const isConnected = connectionStatus === 'connected';
  const isConnecting = connectionStatus === 'connecting';

  const handleCopyCommand = async () => {
    const ok = await safeCopyText(adbCommand);
    if (ok) {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1600);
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

  const handleFileChange = (evt: React.ChangeEvent<HTMLInputElement>) => {
    const file = evt.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      onImportTrace(String(reader.result ?? ''));
    };
    reader.readAsText(file);
    evt.target.value = '';
  };

  return (
    <section
      aria-label={strings.bridgeTitle}
      className="spatial-card rounded-2xl px-4 py-3.5 sm:px-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-2.5 pb-3">
        <div className="flex min-w-0 flex-wrap items-baseline gap-x-2.5 gap-y-0.5">
          <h2 className="text-sm font-semibold text-ink">{strings.bridgeTitle}</h2>
          <p className="text-xs text-ink-muted">{strings.bridgeSubtitle}</p>
        </div>

        <div className="flex max-w-full items-center gap-2 rounded-full border border-line bg-deep py-1 pl-3 pr-1.5">
          <code className="truncate font-mono text-xs text-ok">{adbCommand}</code>
          <button
            type="button"
            onClick={handleCopyCommand}
            className="inline-flex shrink-0 items-center gap-1 rounded-full bg-elevated px-2.5 py-1 text-xs font-medium text-ink transition-colors hover:bg-accent-soft hover:text-accent"
          >
            {copied ? (
              <Check className="h-3 w-3 text-ok" strokeWidth={2} />
            ) : (
              <Copy className="h-3 w-3" strokeWidth={1.7} />
            )}
            <span>{copied ? strings.copied : strings.copyCommand}</span>
          </button>
        </div>
      </div>

      <form onSubmit={handleSubmit} className="flex flex-col gap-2.5 border-t border-line pt-3 md:flex-row md:items-end">
        <div className="w-full md:w-24">
          <label htmlFor="bridge-port" className="mb-1 block text-xs font-medium text-ink-secondary">
            {strings.portLabel}
          </label>
          <input
            id="bridge-port"
            type="text"
            inputMode="numeric"
            value={wsPort}
            disabled={isConnected || isConnecting}
            onChange={(e) => onPortChange(e.target.value)}
            placeholder="8765"
            className="w-full rounded-xl border border-line-strong bg-deep px-3 py-2 font-mono text-xs text-ink placeholder:text-ink-muted disabled:opacity-60 tabular-nums"
          />
        </div>

        <div className="min-w-0 flex-1">
          <label htmlFor="bridge-token" className="mb-1 block text-xs font-medium text-ink-secondary">
            {strings.tokenLabel}
          </label>
          <div className="relative">
            <input
              id="bridge-token"
              type={showToken ? 'text' : 'password'}
              value={sessionToken}
              disabled={isConnected || isConnecting}
              onChange={(e) => onTokenChange(e.target.value)}
              placeholder={strings.tokenPlaceholder}
              autoComplete="off"
              className="w-full rounded-xl border border-line-strong bg-deep py-2 pl-3 pr-9 font-mono text-xs text-ink placeholder:text-ink-muted disabled:opacity-60"
            />
            <button
              type="button"
              onClick={() => setShowToken((v) => !v)}
              aria-label={showToken ? strings.hideToken : strings.showToken}
              className="absolute right-2 top-1/2 -translate-y-1/2 rounded-md p-1 text-ink-muted hover:text-ink"
            >
              {showToken ? (
                <EyeOff className="h-3.5 w-3.5" strokeWidth={1.6} />
              ) : (
                <Eye className="h-3.5 w-3.5" strokeWidth={1.6} />
              )}
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2 md:shrink-0">
          {isConnected ? (
            <>
              <button
                type="button"
                onClick={onPing}
                className="inline-flex h-[34px] items-center gap-1.5 rounded-full border border-line-strong bg-elevated px-3 text-xs font-medium text-ink transition-colors hover:border-accent/50"
              >
                <Activity className="h-3.5 w-3.5 text-accent" strokeWidth={1.6} />
                <span>{strings.ping}</span>
              </button>
              <button
                type="button"
                onClick={onRequestSnapshot}
                className="inline-flex h-[34px] items-center gap-1.5 rounded-full border border-line-strong bg-elevated px-3 text-xs font-medium text-ink transition-colors hover:border-accent/50"
              >
                <RefreshCw className="h-3.5 w-3.5 text-accent" strokeWidth={1.6} />
                <span>{strings.snapshot}</span>
              </button>
              <button
                type="submit"
                className="inline-flex h-[34px] items-center gap-1.5 rounded-full border border-danger/45 bg-danger-soft px-3.5 text-xs font-semibold text-danger transition-colors hover:bg-elevated"
              >
                <Unplug className="h-3.5 w-3.5" strokeWidth={1.6} />
                <span>{strings.disconnect}</span>
              </button>
            </>
          ) : (
            <button
              type="submit"
              disabled={isConnecting}
              className="inline-flex h-[34px] items-center gap-1.5 rounded-full bg-accent px-4 text-xs font-semibold text-accent-ink transition-colors hover:bg-accent-hover disabled:opacity-70"
            >
              {isConnecting ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" strokeWidth={1.75} />
              ) : (
                <Plug className="h-3.5 w-3.5" strokeWidth={1.75} />
              )}
              <span>{isConnecting ? strings.connecting : strings.connectBridge}</span>
            </button>
          )}

          <input
            ref={fileInputRef}
            type="file"
            accept="application/json,.json"
            onChange={handleFileChange}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            title={strings.importJson}
            className="inline-flex h-[34px] items-center gap-1.5 rounded-full border border-line-strong bg-deep px-3 text-xs font-medium text-ink-secondary transition-colors hover:text-ink"
          >
            <Upload className="h-3.5 w-3.5" strokeWidth={1.6} />
            <span>{strings.importJson}</span>
          </button>

          {hasSteps && (
            <>
              <button
                type="button"
                onClick={onExportTrace}
                title={strings.exportJson}
                aria-label={strings.exportJson}
                className="inline-flex h-[34px] w-[34px] items-center justify-center rounded-full border border-line-strong bg-deep text-ink-secondary transition-colors hover:text-ink"
              >
                <Download className="h-3.5 w-3.5" strokeWidth={1.6} />
              </button>
              <button
                type="button"
                onClick={onResetTrace}
                title={strings.clearTrace}
                aria-label={strings.clearTrace}
                className="inline-flex h-[34px] w-[34px] items-center justify-center rounded-full border border-line-strong bg-deep text-ink-secondary transition-colors hover:text-danger"
              >
                <Trash2 className="h-3.5 w-3.5" strokeWidth={1.6} />
              </button>
            </>
          )}
        </div>
      </form>

      {connectionStatus === 'error' && connectionError && (
        <div
          role="alert"
          className="mt-3 flex flex-wrap items-start justify-between gap-3 rounded-xl border border-danger/35 bg-danger-soft p-3 text-xs text-ink"
        >
          <div className="flex min-w-0 items-start gap-2">
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-danger" strokeWidth={1.6} />
            <p className="leading-relaxed text-ink">{connectionError}</p>
          </div>
          <button
            type="button"
            onClick={onConnect}
            className="shrink-0 rounded-full border border-danger/45 bg-surface-solid px-3 py-1 font-medium text-danger transition-colors hover:bg-elevated"
          >
            {strings.retry}
          </button>
        </div>
      )}
    </section>
  );
};
