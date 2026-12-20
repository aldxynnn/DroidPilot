import React from 'react';
import { ChevronLeft, ChevronRight, CircleAlert, CircleCheck } from 'lucide-react';
import type {
  InspectorMode,
  MissionControlMetrics,
  StepTelemetrySource,
  TraceStep,
} from '../types/inspector';

interface StepTraceListProps {
  mode: InspectorMode;
  deviceModel: string;
  goal: string;
  runStatus: string;
  metrics: MissionControlMetrics;
  steps: TraceStep[];
  selectedStepIndex: number | null;
  onSelectStep: (index: number) => void;
  onStepBy: (delta: -1 | 1) => void;
  onOpenSample: () => void;
}

const SOURCE_STYLE: Record<StepTelemetrySource, { label: string; className: string }> = {
  ZERO_TOKEN: {
    label: 'LOCAL',
    className: 'border-ok/35 bg-ok-soft text-ok',
  },
  AI_PLAN: {
    label: 'AI PLAN',
    className: 'border-accent/35 bg-accent-soft text-accent',
  },
  AI_HEALED: {
    label: 'HEALED',
    className: 'border-warn/40 bg-warn-soft text-warn',
  },
  VISION_SOM: {
    label: 'VISION SoM',
    className: 'border-accent/45 bg-accent-soft text-accent',
  },
  SAFETY: {
    label: 'SAFETY GATE',
    className: 'border-warn/45 bg-warn-soft text-warn',
  },
};

export const StepTraceList: React.FC<StepTraceListProps> = ({
  mode,
  deviceModel,
  goal,
  runStatus,
  metrics,
  steps,
  selectedStepIndex,
  onSelectStep,
  onStepBy,
  onOpenSample,
}) => {
  const canPrev = selectedStepIndex !== null && selectedStepIndex > 0;
  const canNext = selectedStepIndex !== null && selectedStepIndex < steps.length - 1;

  return (
    <section
      aria-label="Execution step trace"
      className="flex flex-col rounded-lg border border-line bg-surface"
    >
      <div className="border-b border-line p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-ink">Step Log</h2>
          <span className="rounded-md border border-line-strong bg-deep px-2 py-0.5 font-mono text-xs text-ink-secondary tabular-nums">
            {steps.length} {steps.length === 1 ? 'step' : 'steps'}
          </span>
        </div>

        <p className="mt-1 truncate font-mono text-xs text-ink-muted">{deviceModel}</p>

        {goal ? (
          <p className="mt-2.5 text-xs leading-relaxed text-ink-secondary">{goal}</p>
        ) : (
          <p className="mt-2.5 text-xs leading-relaxed text-ink-muted">
            No active task goal streamed yet. Start a task on Android after connecting.
          </p>
        )}

        <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-2.5 font-mono text-xs tabular-nums">
          <span className="text-ink-muted">
            State <strong className="font-medium text-ink">{runStatus}</strong>
          </span>
          <span className="text-ink-muted">
            Local <strong className="font-medium text-ok">{metrics.zeroTokenSteps}</strong>
          </span>
          <span className="text-ink-muted">
            Healed <strong className="font-medium text-warn">{metrics.healedSteps}</strong>
          </span>
          <span className="text-ink-muted">
            Vision <strong className="font-medium text-accent">{metrics.visionSteps}</strong>
          </span>
        </div>
      </div>

      {steps.length === 0 ? (
        <div className="flex flex-col items-start gap-3 p-6">
          <h3 className="text-sm font-medium text-ink">No telemetry steps received yet</h3>
          <p className="text-xs leading-relaxed text-ink-secondary">
            Connect to a running DroidPilot debug bridge on <code className="text-accent">127.0.0.1</code> and
            start a task or skill replay on the Android device. Steps and UI tree snapshots appear here automatically.
          </p>
          {mode === 'live' && (
            <button
              type="button"
              onClick={onOpenSample}
              className="rounded-md border border-line-strong bg-elevated px-3 py-1.5 text-xs font-medium text-ink transition-colors hover:border-accent/50"
            >
              Inspect Sample Trace
            </button>
          )}
        </div>
      ) : (
        <>
          <div className="max-h-[540px] divide-y divide-line overflow-y-auto">
            {steps.map((step, index) => {
              const selected = index === selectedStepIndex;
              const badge = SOURCE_STYLE[step.source];
              return (
                <button
                  key={step.id}
                  type="button"
                  aria-current={selected ? 'step' : undefined}
                  onClick={() => onSelectStep(index)}
                  className={`flex w-full flex-col gap-1.5 px-4 py-3 text-left transition-colors ${
                    selected
                      ? 'border-l-2 border-l-accent bg-accent-soft/50'
                      : 'border-l-2 border-l-transparent hover:bg-elevated'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex min-w-0 items-center gap-2">
                      <span className="font-mono text-xs font-semibold text-ink-muted tabular-nums">
                        #{step.stepNumber}
                      </span>
                      <span
                        className={`shrink-0 rounded-md border px-1.5 py-0.5 font-mono text-xs font-medium ${badge.className}`}
                      >
                        {badge.label}
                      </span>
                      <span className="truncate font-mono text-xs font-medium text-ink">
                        {step.actionType}
                      </span>
                    </div>
                    <div className="flex shrink-0 items-center gap-1.5 font-mono text-xs text-ink-muted tabular-nums">
                      <span>{step.durationMs}ms</span>
                      {step.succeeded ? (
                        <CircleCheck className="h-3.5 w-3.5 text-ok" strokeWidth={1.75} />
                      ) : (
                        <CircleAlert className="h-3.5 w-3.5 text-danger" strokeWidth={1.75} />
                      )}
                    </div>
                  </div>
                  <div className="truncate font-mono text-xs text-accent">{step.targetLabel}</div>
                  <div className="truncate text-xs text-ink-secondary">{step.summary}</div>
                </button>
              );
            })}
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-line px-4 py-2.5">
            <span className="hidden font-mono text-xs text-ink-muted sm:inline">
              Arrow Up / Down to step
            </span>
            <div className="ml-auto flex items-center gap-1.5">
              <button
                type="button"
                disabled={!canPrev}
                onClick={() => onStepBy(-1)}
                aria-label="Previous step"
                className="inline-flex items-center gap-1 rounded-md border border-line-strong bg-elevated px-2.5 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <ChevronLeft className="h-3.5 w-3.5" strokeWidth={1.5} />
                <span>Prev</span>
              </button>
              <button
                type="button"
                disabled={!canNext}
                onClick={() => onStepBy(1)}
                aria-label="Next step"
                className="inline-flex items-center gap-1 rounded-md border border-line-strong bg-elevated px-2.5 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <span>Next</span>
                <ChevronRight className="h-3.5 w-3.5" strokeWidth={1.5} />
              </button>
            </div>
          </div>
        </>
      )}
    </section>
  );
};
