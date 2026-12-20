import React from 'react';
import { AlertCircle, ArrowRight, ShieldAlert } from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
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
  agentError: string | null;
  isConnected: boolean;
  strings: InspectorStrings;
  onRefreshSnapshot: () => void;
  onNotify: (tone: 'info' | 'ok' | 'error', message: string) => void;
}

export const StepDetailPane: React.FC<StepDetailPaneProps> = ({
  mode,
  step,
  latestUiSnapshot,
  livePendingSafety,
  agentError,
  isConnected,
  strings,
  onRefreshSnapshot,
  onNotify,
}) => {
  const activeSafety = step?.pendingSafety ?? livePendingSafety;
  const activeSnapshot = step?.uiSnapshot ?? latestUiSnapshot;

  return (
    <div className="flex h-full flex-col divide-y divide-line">
      {agentError && (
        <section
          role="alert"
          className="bg-danger-soft px-6 py-4"
        >
          <div className="flex items-start gap-2.5">
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-danger" strokeWidth={1.7} />
            <div className="min-w-0">
              <h2 className="text-xs font-semibold text-danger">{strings.agentErrorTitle}</h2>
              <p className="mt-0.5 text-xs leading-relaxed text-ink">{agentError}</p>
            </div>
          </div>
        </section>
      )}

      {activeSafety && (
        <section
          aria-label={strings.safetyTitle}
          className="bg-warn-soft px-6 py-4"
        >
          <div className="flex items-start gap-3">
            <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" strokeWidth={1.75} />
            <div className="min-w-0 flex-1 space-y-1.5">
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="text-sm font-semibold text-warn">{strings.safetyTitle}</h2>
                {activeSafety.matchedKeyword && (
                  <span className="rounded-md border border-warn/35 bg-deep px-2 py-0.5 font-mono text-xs font-medium text-warn">
                    {strings.safetyMatchedPrefix}: {activeSafety.matchedKeyword}
                  </span>
                )}
              </div>
              <p className="text-xs leading-relaxed text-ink">{activeSafety.reason}</p>
              <div className="space-y-0.5 pt-1 text-xs">
                <p className="text-ink-secondary">
                  {strings.safetyTargetPrefix}:{' '}
                  <strong className="font-semibold text-ink">{activeSafety.targetLabel || '—'}</strong>
                </p>
                <p className="font-medium text-warn">{strings.safetyNote}</p>
              </div>
            </div>
          </div>
        </section>
      )}

      {step ? (
        <section aria-label={strings.stepLabel(step.stepNumber)} className="px-6 py-5">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div className="min-w-0 space-y-1">
              <div className="flex flex-wrap items-center gap-2 font-mono text-xs">
                <span className="font-semibold text-ink-muted tabular-nums">
                  {strings.stepLabel(step.stepNumber)}
                </span>
                <span className="rounded-md border border-line-strong bg-elevated px-2 py-0.5 font-medium text-ink">
                  {step.actionType}
                </span>
                <span className="text-ink-secondary">{step.phase}</span>
              </div>
              <h2 className="break-words text-base font-semibold tracking-tight text-ink">
                {step.targetLabel}
              </h2>
            </div>
            <span className="shrink-0 font-mono text-xs text-ink-muted tabular-nums">
              {step.durationMs}ms · {strings.detailNodePrefix} {step.activeNode}
            </span>
          </div>

          <dl className="mt-4 space-y-3 border-t border-line pt-4">
            <div>
              <dt className="text-xs font-medium text-ink-muted">{strings.detailThought}</dt>
              <dd className="mt-1 text-xs leading-relaxed text-ink-secondary">
                {step.thought}
              </dd>
            </div>
            <div>
              <dt className="text-xs font-medium text-ink-muted">{strings.detailHashTransition}</dt>
              <dd className="mt-1 flex flex-wrap items-center gap-1.5 font-mono text-xs text-ink">
                <span>{step.screenHashBefore}</span>
                <ArrowRight className="h-3.5 w-3.5 text-ink-muted" strokeWidth={1.6} />
                <span className="text-ok">{step.screenHashAfter}</span>
              </dd>
            </div>
          </dl>
        </section>
      ) : (
        <section className="px-6 py-5">
          <h2 className="text-sm font-semibold text-ink">
            {strings.idleDetailConnectedTitle}
          </h2>
          <p className="mt-1 text-xs leading-relaxed text-ink-secondary">
            {strings.idleDetailConnectedBody}
          </p>
        </section>
      )}

      {step?.visionSnapshot && <VisionSomPanel snapshot={step.visionSnapshot} strings={strings} />}

      <UiTreePanel
        snapshot={activeSnapshot}
        canRefresh={mode === 'live' && isConnected}
        strings={strings}
        onRefresh={onRefreshSnapshot}
        onNotify={onNotify}
      />
    </div>
  );
};
