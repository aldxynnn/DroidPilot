import React from 'react';
import { Activity, Clock, Eye, Mic, Shield, Sparkles, Zap } from 'lucide-react';
import type {
  MissionControlMetrics,
  StepTelemetrySource,
  TelemetryLogEntry,
} from '../types/missionControl';

interface TelemetryTimelineProps {
  metrics: MissionControlMetrics;
  timeline: TelemetryLogEntry[];
  finalSummary: string | null;
  activeFrameIndex?: number | null;
  onSelectFrame?: (frameIndex: number) => void;
}

const SOURCE_BADGE: Record<StepTelemetrySource, { label: string; className: string }> = {
  ZERO_TOKEN: {
    label: '0-TOKEN',
    className: 'border-emerald-400/35 bg-emerald-500/15 text-emerald-300',
  },
  AI_HEALED: {
    label: 'AI HEALED',
    className: 'border-amber-400/40 bg-amber-500/15 text-amber-300',
  },
  VISION_SOM: {
    label: 'VISION SoM',
    className: 'border-[#38BDF8]/45 bg-[#38BDF8]/15 text-[#7DD3FC]',
  },
  VOICE_INTERRUPT: {
    label: 'VOICE BARGE-IN',
    className: 'border-cyan-300/50 bg-cyan-400/20 text-cyan-200',
  },
  GUARDIAN_LOCAL: {
    label: 'GUARDIAN 0-TOK',
    className: 'border-rose-400/50 bg-rose-500/20 text-rose-200',
  },
  AI_PLAN: {
    label: 'AI PLAN',
    className: 'border-sky-400/30 bg-sky-500/10 text-sky-300',
  },
  RESEARCH: {
    label: 'RESEARCH',
    className: 'border-[#38BDF8]/40 bg-[#38BDF8]/15 text-[#7DD3FC]',
  },
  SAFETY: {
    label: 'SAFETY GATE',
    className: 'border-amber-400/50 bg-amber-500/20 text-amber-200',
  },
};

export const TelemetryTimeline: React.FC<TelemetryTimelineProps> = ({
  metrics,
  timeline,
  finalSummary,
  activeFrameIndex,
  onSelectFrame,
}) => {
  const safeCurrentStep =
    typeof metrics?.currentStep === 'number' && Number.isFinite(metrics.currentStep)
      ? Math.max(0, Math.trunc(metrics.currentStep))
      : 0;
  const safeMaxSteps =
    typeof metrics?.maxSteps === 'number' && Number.isFinite(metrics.maxSteps) && metrics.maxSteps > 0
      ? Math.trunc(metrics.maxSteps)
      : 15;
  const safeZeroTokenSteps =
    typeof metrics?.zeroTokenSteps === 'number' && Number.isFinite(metrics.zeroTokenSteps)
      ? Math.max(0, Math.trunc(metrics.zeroTokenSteps))
      : 0;
  const safeHealedSteps =
    typeof metrics?.healedSteps === 'number' && Number.isFinite(metrics.healedSteps)
      ? Math.max(0, Math.trunc(metrics.healedSteps))
      : 0;
  const safeVisionSteps =
    typeof metrics?.visionSteps === 'number' && Number.isFinite(metrics.visionSteps)
      ? Math.max(0, Math.trunc(metrics.visionSteps))
      : 0;
  const safeVoiceInterrupts =
    typeof metrics?.voiceInterrupts === 'number' && Number.isFinite(metrics.voiceInterrupts)
      ? Math.max(0, Math.trunc(metrics.voiceInterrupts))
      : 0;
  const safeGuardianAlerts =
    typeof metrics?.guardianAlerts === 'number' && Number.isFinite(metrics.guardianAlerts)
      ? Math.max(0, Math.trunc(metrics.guardianAlerts))
      : 0;

  const totalRecorded = timeline.length;
  const zeroTokenDenominator = Math.max(totalRecorded, safeZeroTokenSteps);
  const zeroTokenRatio =
    zeroTokenDenominator > 0
      ? Math.round((safeZeroTokenSteps / zeroTokenDenominator) * 100)
      : 0;
  const avgDurationMs =
    totalRecorded > 0
      ? Math.round(
          timeline.reduce(
            (acc, item) =>
              acc +
              (typeof item.durationMs === 'number' && Number.isFinite(item.durationMs)
                ? Math.max(0, item.durationMs)
                : 0),
            0,
          ) / totalRecorded,
        )
      : 0;

  return (
    <section className="flex flex-col rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
            <Activity className="h-4 w-4" />
          </div>
          <div>
            <h2 className="text-sm font-semibold text-slate-100">
              Live Telemetry &amp; Step Timeline
            </h2>
            <p className="text-xs text-slate-400">
              Real-time 0-Token, Voice Barge-In, Guardian Shield, AI-Healed &amp; Vision SoM audit stream
            </p>
          </div>
        </div>

        <span className="rounded-lg border border-[#1F2633] bg-[#0B0E14] px-2.5 py-1 font-mono text-[11px] text-slate-300">
          Step {safeCurrentStep}/{safeMaxSteps}
        </span>
      </div>

      {/* KPI Strip */}
      <div className="mb-3.5 grid grid-cols-2 gap-2 sm:grid-cols-5">
        <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5">
          <div className="flex items-center gap-1.5 text-[10.5px] font-medium text-slate-400">
            <Zap className="h-3 w-3 text-emerald-400" />
            <span>0-Token</span>
          </div>
          <div className="mt-1 flex items-baseline gap-1 font-mono">
            <span className="text-base font-bold text-emerald-400">{safeZeroTokenSteps}</span>
            <span className="text-[10.5px] text-slate-500">({zeroTokenRatio}%)</span>
          </div>
        </div>

        <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5">
          <div className="flex items-center gap-1.5 text-[10.5px] font-medium text-slate-400">
            <Mic className="h-3 w-3 text-[#38BDF8]" />
            <span>Voice Cut</span>
          </div>
          <div className="mt-1 font-mono text-base font-bold text-[#7DD3FC]">
            {safeVoiceInterrupts}
          </div>
        </div>

        <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5">
          <div className="flex items-center gap-1.5 text-[10.5px] font-medium text-slate-400">
            <Shield className="h-3 w-3 text-rose-400" />
            <span>Guardian</span>
          </div>
          <div className="mt-1 font-mono text-base font-bold text-rose-300">
            {safeGuardianAlerts}
          </div>
        </div>

        <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5">
          <div className="flex items-center gap-1.5 text-[10.5px] font-medium text-slate-400">
            <Sparkles className="h-3 w-3 text-amber-400" />
            <span>Healed / SoM</span>
          </div>
          <div className="mt-1 flex items-center gap-1 font-mono text-base font-bold">
            <span className="text-amber-300">{safeHealedSteps}</span>
            <span className="text-xs text-slate-600">/</span>
            <Eye className="h-3 w-3 text-[#38BDF8]" />
            <span className="text-[#38BDF8]">{safeVisionSteps}</span>
          </div>
        </div>

        <div className="col-span-2 rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5 sm:col-span-1">
          <div className="flex items-center gap-1.5 text-[10.5px] font-medium text-slate-400">
            <Clock className="h-3 w-3 text-slate-400" />
            <span>Avg Step</span>
          </div>
          <div className="mt-1 font-mono text-base font-bold text-slate-100">
            {avgDurationMs}
            <span className="ml-0.5 text-[11px] font-normal text-slate-400">ms</span>
          </div>
        </div>
      </div>

      {finalSummary && (
        <div className="mb-3 flex items-start gap-2 rounded-xl border border-emerald-400/35 bg-emerald-950/30 p-3 text-xs text-emerald-100">
          <Shield className="mt-0.5 h-4 w-4 shrink-0 text-emerald-400" />
          <p className="leading-relaxed">{finalSummary}</p>
        </div>
      )}

      {/* Timeline List */}
      <div className="max-h-[430px] space-y-2 overflow-y-auto pr-1">
        {timeline.length === 0 ? (
          <div className="rounded-xl border border-dashed border-[#242D3E] bg-[#0B0E14] px-4 py-8 text-center">
            <p className="font-mono text-xs text-slate-400">No execution telemetry yet</p>
            <p className="mt-1 text-xs text-slate-500">
              Click <strong className="text-[#38BDF8]">Run Live Simulation</strong> above, load{' '}
              <strong className="text-slate-200">Time-Travel Replay</strong>, or connect Android via ADB loopback.
            </p>
          </div>
        ) : (
          timeline.map((item) => {
            const badge = SOURCE_BADGE[item.source];
            const isSelectedFrame =
              activeFrameIndex !== null &&
              activeFrameIndex !== undefined &&
              item.frameIndex === activeFrameIndex;
            return (
              <div
                key={item.id}
                onClick={() => {
                  if (onSelectFrame && item.frameIndex !== undefined) {
                    onSelectFrame(item.frameIndex);
                  }
                }}
                className={`rounded-xl border p-3 transition-all ${
                  onSelectFrame && item.frameIndex !== undefined ? 'cursor-pointer' : ''
                } ${
                  isSelectedFrame
                    ? 'border-[#38BDF8] bg-[#142333]/65 shadow-[0_0_16px_rgba(56,189,248,0.12)]'
                    : 'border-[#1E2634] bg-[#0B0E14] hover:border-[#2C374D]'
                }`}
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-[11px] font-bold text-slate-400">
                      #{item.stepNumber}
                    </span>
                    <span
                      className={`rounded-md border px-1.5 py-0.5 font-mono text-[10px] font-bold ${badge.className}`}
                    >
                      {badge.label}
                    </span>
                    <span className="font-mono text-[11px] font-semibold text-slate-200">
                      {item.actionType}
                    </span>
                  </div>

                  <div className="flex items-center gap-2 font-mono text-[11px] text-slate-400">
                    <span>{item.durationMs}ms</span>
                    <span
                      className={`h-2 w-2 rounded-full ${
                        item.succeeded ? 'bg-emerald-400' : 'bg-rose-400'
                      }`}
                    />
                  </div>
                </div>

                <div className="mt-1.5 font-mono text-[11.5px] font-semibold text-[#7DD3FC]">
                  {item.targetLabel}
                </div>
                <p className="mt-1 text-xs leading-relaxed text-slate-300">{item.thought}</p>
              </div>
            );
          })
        )}
      </div>
    </section>
  );
};
