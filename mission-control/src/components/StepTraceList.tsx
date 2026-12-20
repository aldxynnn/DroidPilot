import React from 'react';
import { ChevronLeft, ChevronRight, CircleAlert, CircleCheck, Download } from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
import type {
  MissionControlMetrics,
  StepTelemetrySource,
  TraceStep,
} from '../types/inspector';

interface StepTraceListProps {
  deviceModel: string;
  goal: string;
  runStatus: string;
  metrics: MissionControlMetrics;
  steps: TraceStep[];
  selectedStepIndex: number | null;
  strings: InspectorStrings;
  onSelectStep: (index: number) => void;
  onStepBy: (delta: -1 | 1) => void;
  onExportTrace: () => void;
}

export const StepTraceList: React.FC<StepTraceListProps> = ({
  deviceModel,
  goal,
  runStatus,
  metrics,
  steps,
  selectedStepIndex,
  strings,
  onSelectStep,
  onStepBy,
  onExportTrace,
}) => {
  const canPrev = selectedStepIndex !== null && selectedStepIndex > 0;
  const canNext = selectedStepIndex !== null && selectedStepIndex < steps.length - 1;
  const statusLabel = strings.statusMap[runStatus] ?? runStatus;

  const sourceMeta = (source: StepTelemetrySource): { label: string; dotClass: string; textClass: string } => {
    switch (source) {
      case 'ZERO_TOKEN':
        return { label: strings.sourceLocal, dotClass: 'bg-ok', textClass: 'text-ok' };
      case 'AI_PLAN':
        return { label: strings.sourceAiPlan, dotClass: 'bg-accent', textClass: 'text-accent' };
      case 'AI_HEALED':
        return { label: strings.sourceHealed, dotClass: 'bg-warn', textClass: 'text-warn' };
      case 'VISION_SOM':
        return { label: strings.sourceVision, dotClass: 'bg-optical', textClass: 'text-optical' };
      case 'SAFETY':
        return { label: strings.sourceSafety, dotClass: 'bg-warn', textClass: 'text-warn' };
    }
  };

  return (
    <section
      aria-label={strings.stepTraceTitle}
      className="flex h-full flex-col"
    >
      <div className="border-b border-line px-5 py-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-baseline gap-2">
            <h2 className="text-sm font-semibold text-ink">{strings.stepTraceTitle}</h2>
            <span className="font-mono text-xs text-ink-muted tabular-nums">
              {strings.stepsCount(steps.length)}
            </span>
          </div>
          {steps.length > 0 && (
            <button
              type="button"
              onClick={onExportTrace}
              className="inline-flex items-center gap-1 rounded-full border border-line bg-deep px-2.5 py-1 text-xs font-medium text-ink-secondary transition-colors hover:border-line-strong hover:text-ink"
            >
              <Download className="h-3 w-3" strokeWidth={1.7} />
              <span>{strings.exportJson}</span>
            </button>
          )}
        </div>

        <p className="mt-1 truncate font-mono text-xs text-ink-muted">{deviceModel}</p>

        {goal ? (
          <p className="mt-2 text-xs leading-relaxed text-ink-secondary">{goal}</p>
        ) : (
          <p className="mt-2 text-xs text-ink-muted">{strings.noGoalYet}</p>
        )}

        <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-2.5 font-mono text-xs tabular-nums">
          <span className="text-ink-muted">
            {strings.metricState} <strong className="font-semibold text-ink">{statusLabel}</strong>
          </span>
          <span className="text-ink-muted">
            {strings.metricLocal} <strong className="font-semibold text-ok">{metrics.zeroTokenSteps}</strong>
          </span>
          <span className="text-ink-muted">
            {strings.metricHealed} <strong className="font-semibold text-warn">{metrics.healedSteps}</strong>
          </span>
          <span className="text-ink-muted">
            {strings.metricVision} <strong className="font-semibold text-optical">{metrics.visionSteps}</strong>
          </span>
        </div>
      </div>

      {steps.length === 0 ? (
        <div className="flex flex-1 items-center justify-center p-6 text-center text-xs leading-relaxed text-ink-muted">
          {strings.emptyStepsShort}
        </div>
      ) : (
        <>
          <div className="max-h-[580px] flex-1 divide-y divide-line overflow-y-auto">
            {steps.map((step, index) => {
              const selected = index === selectedStepIndex;
              const meta = sourceMeta(step.source);
              return (
                <button
                  key={step.id}
                  type="button"
                  aria-current={selected ? 'step' : undefined}
                  onClick={() => onSelectStep(index)}
                  className={`flex w-full flex-col gap-1 px-5 py-3.5 text-left transition-colors focus-visible:outline-offset-[-2px] ${
                    selected
                      ? 'border-l-2 border-l-accent bg-accent-soft'
                      : 'border-l-2 border-l-transparent hover:bg-elevated'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex min-w-0 items-center gap-2">
                      <span className="font-mono text-xs font-medium text-ink-muted tabular-nums">
                        #{step.stepNumber}
                      </span>
                      <span className={`inline-flex shrink-0 items-center gap-1 font-mono text-xs font-medium ${meta.textClass}`}>
                        <span className={`h-1.5 w-1.5 rounded-full ${meta.dotClass}`} />
                        {meta.label}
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
                  <div className={`truncate text-sm font-semibold ${selected ? 'text-accent' : 'text-ink'}`}>
                    {step.targetLabel}
                  </div>
                  <div className="truncate text-xs text-ink-secondary">{step.summary}</div>
                </button>
              );
            })}
          </div>

          <div className="flex items-center justify-between gap-2 border-t border-line px-5 py-2.5">
            <span className="hidden font-mono text-xs text-ink-muted sm:inline">
              {strings.navHint}
            </span>
            <div className="ml-auto flex items-center gap-1.5">
              <button
                type="button"
                disabled={!canPrev}
                onClick={() => onStepBy(-1)}
                aria-label={strings.prevStep}
                className="inline-flex items-center gap-1 rounded-full border border-line-strong bg-elevated px-3 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <ChevronLeft className="h-3.5 w-3.5" strokeWidth={1.6} />
                <span>{strings.prevStep}</span>
              </button>
              <button
                type="button"
                disabled={!canNext}
                onClick={() => onStepBy(1)}
                aria-label={strings.nextStep}
                className="inline-flex items-center gap-1 rounded-full border border-line-strong bg-elevated px-3 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <span>{strings.nextStep}</span>
                <ChevronRight className="h-3.5 w-3.5" strokeWidth={1.6} />
              </button>
            </div>
          </div>
        </>
      )}
    </section>
  );
};
