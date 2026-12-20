import React from 'react';
import { ArrowRight, Info, ShieldAlert } from 'lucide-react';
import type {
  CompressedScreenPayload,
  InspectorMode,
  PendingSafetyPayload,
  TraceStep,
} from '../types/inspector';
import { UiTreePanel } from './UiTreePanel';
import { VisionSomPanel } from './VisionSomPanel';

interface StepDetailPaneProps {
  mode: InspectorMode;
  step: TraceStep | null;
  latestUiSnapshot: CompressedScreenPayload | null;
  livePendingSafety: PendingSafetyPayload | null;
  isConnected: boolean;
  onRefreshSnapshot: () => void;
  onSwitchToLive: () => void;
}

export const StepDetailPane: React.FC<StepDetailPaneProps> = ({
  mode,
  step,
  latestUiSnapshot,
  livePendingSafety,
  isConnected,
  onRefreshSnapshot,
  onSwitchToLive,
}) => {
  const activeSafety = step?.pendingSafety ?? livePendingSafety;
  const activeSnapshot = step?.uiSnapshot ?? latestUiSnapshot;

  return (
    <div className="space-y-3">
      {mode === 'sample' && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-accent/35 bg-accent-soft px-4 py-2 text-xs sm:flex-nowrap">
          <div className="flex min-w-0 items-center gap-2 text-ink">
            <Info className="h-4 w-4 shrink-0 text-accent" strokeWidth={1.5} />
            <span className="min-w-0 truncate">
              <strong className="font-semibold text-accent">Recorded Sample Trace — Demo Mode</strong>
              <span className="hidden text-ink-secondary xl:inline">
                {' '}· Static walkthrough (not connected to a live device)
              </span>
            </span>
          </div>
          <button
            type="button"
            onClick={onSwitchToLive}
            className="shrink-0 rounded-md border border-accent/45 bg-surface px-2.5 py-1 font-medium text-accent transition-colors hover:bg-elevated"
          >
            Connect Live Device
          </button>
        </div>
      )}

      {activeSafety && (
        <section
          aria-label="SafetyGuard keyword gate pause"
          className="rounded-lg border border-warn/45 bg-warn-soft p-4"
        >
          <div className="flex items-start gap-3">
            <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" strokeWidth={1.75} />
            <div className="min-w-0 flex-1 space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="text-sm font-semibold text-warn">SafetyGuard Keyword Gate Pause</h2>
                {activeSafety.matchedKeyword && (
                  <span className="rounded-md border border-warn/45 bg-deep px-2 py-0.5 font-mono text-xs font-medium text-warn">
                    matched: {activeSafety.matchedKeyword}
                  </span>
                )}
              </div>
              <p className="text-xs leading-relaxed text-ink">{activeSafety.reason}</p>
              <div className="flex flex-wrap items-center justify-between gap-2 border-t border-warn/25 pt-2 font-mono text-xs">
                <span className="text-ink-secondary">
                  Target: <strong className="text-ink">{activeSafety.targetLabel || 'Sensitive action'}</strong>
                </span>
                <span className="text-warn">Remote approval disabled — confirm on device</span>
              </div>
            </div>
          </div>
        </section>
      )}

      {step ? (
        <section
          aria-label="Selected step details"
          className="rounded-lg border border-line bg-surface p-4"
        >
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line pb-3">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono text-xs font-semibold text-ink-muted tabular-nums">
                STEP #{step.stepNumber}
              </span>
              <span className="rounded-md border border-line-strong bg-elevated px-2 py-0.5 font-mono text-xs font-medium text-ink">
                {step.actionType}
              </span>
              <span className="font-mono text-xs text-ink-secondary">{step.phase}</span>
            </div>
            <span className="font-mono text-xs text-ink-muted tabular-nums">
              {step.durationMs}ms · node {step.activeNode}
            </span>
          </div>

          <div className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div className="rounded-md border border-line bg-deep p-3">
              <div className="text-xs font-medium text-ink-muted">Target</div>
              <div className="mt-1 break-words font-mono text-xs font-medium text-accent">
                {step.targetLabel}
              </div>
            </div>

            <div className="rounded-md border border-line bg-deep p-3">
              <div className="text-xs font-medium text-ink-muted">Screen hash transition</div>
              <div className="mt-1 flex flex-wrap items-center gap-1.5 font-mono text-xs text-ink">
                <span>{step.screenHashBefore}</span>
                <ArrowRight className="h-3.5 w-3.5 text-ink-muted" strokeWidth={1.5} />
                <span className="text-ok">{step.screenHashAfter}</span>
              </div>
            </div>
          </div>

          <div className="mt-3 rounded-md border border-line bg-deep p-3">
            <div className="text-xs font-medium text-ink-muted">Agent reasoning note</div>
            <p className="mt-1 font-mono text-xs leading-relaxed text-ink-secondary">
              {step.thought}
            </p>
          </div>
        </section>
      ) : (
        <section className="rounded-lg border border-line bg-surface p-6">
          <h2 className="text-sm font-semibold text-ink">
            {isConnected ? 'Ready for live inspection' : 'Waiting for bridge connection'}
          </h2>
          <p className="mt-1.5 text-xs leading-relaxed text-ink-secondary">
            {isConnected ? (
              <>
                Select any step on the left once events stream from Android, or use the{' '}
                <strong className="font-medium text-ink">Snapshot</strong> action above to inspect the current UI tree.
              </>
            ) : (
              'Connect to a device above to stream live steps or request a UI tree snapshot.'
            )}
          </p>
        </section>
      )}

      {step?.visionSnapshot && <VisionSomPanel snapshot={step.visionSnapshot} />}

      <UiTreePanel
        snapshot={activeSnapshot}
        canRefresh={mode === 'live' && isConnected}
        onRefresh={onRefreshSnapshot}
      />
    </div>
  );
};
