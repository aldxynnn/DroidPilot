import React from 'react';
import {
  ChevronLeft,
  ChevronRight,
  GitCompare,
  History,
  Pause,
  Play,
  Radio,
  Sparkles,
} from 'lucide-react';
import type { SessionReplayFrame, StepTelemetrySource } from '../types/missionControl';

interface TimeTravelReplayBarProps {
  frames: SessionReplayFrame[];
  replayIndex: number | null;
  isReplayPlaying: boolean;
  onScrub: (index: number) => void;
  onStep: (delta: -1 | 1) => void;
  onTogglePlay: () => void;
  onExitToLive: () => void;
  onLoadShowcaseReplay: (targetFrame?: number) => void;
}

function getMarkerDotColor(source: StepTelemetrySource): string {
  switch (source) {
    case 'ZERO_TOKEN':
      return 'bg-emerald-400';
    case 'AI_HEALED':
      return 'bg-amber-400';
    case 'VISION_SOM':
      return 'bg-[#38BDF8]';
    case 'SAFETY':
      return 'bg-amber-300';
    default:
      return 'bg-sky-400';
  }
}

function getSourcePillLabel(source: StepTelemetrySource): string {
  switch (source) {
    case 'ZERO_TOKEN':
      return 'Local';
    case 'AI_PLAN':
      return 'AI Plan';
    case 'AI_HEALED':
      return 'Healed';
    case 'VISION_SOM':
      return 'SoM';
    case 'SAFETY':
      return 'Safety';
  }
}

export const TimeTravelReplayBar: React.FC<TimeTravelReplayBarProps> = ({
  frames,
  replayIndex,
  isReplayPlaying,
  onScrub,
  onStep,
  onTogglePlay,
  onExitToLive,
  onLoadShowcaseReplay,
}) => {
  const total = frames.length;
  const effectiveIndex = replayIndex ?? Math.max(0, total - 1);
  const currentFrame = total > 0 ? frames[effectiveIndex] : null;
  const isScrubbing = replayIndex !== null;

  return (
    <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.38)]">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/35 bg-[#38BDF8]/10 text-[#38BDF8]">
            <History className="h-4 w-4" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-sm font-semibold text-slate-100">
                Session Frame Inspector
              </h2>
              {isScrubbing ? (
                <span className="rounded-full border border-[#38BDF8]/45 bg-[#38BDF8]/15 px-2 py-0.5 font-mono text-[10px] font-bold text-[#7DD3FC]">
                  FRAME {effectiveIndex + 1}/{total}
                </span>
              ) : total > 0 ? (
                <span className="rounded-full border border-emerald-400/35 bg-emerald-500/15 px-2 py-0.5 font-mono text-[10px] font-bold text-emerald-300">
                  LIVE ({total} FRAMES)
                </span>
              ) : null}
            </div>
            <p className="text-xs text-slate-400">
              Step through execution graph state, UI diff, Set-of-Mark annotations, and SafetyGate pauses
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          {total === 0 ? (
            <button
              type="button"
              onClick={() => onLoadShowcaseReplay(4)}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[#38BDF8]/45 bg-[#142333] px-3 py-1.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#192F45]"
            >
              <Sparkles className="h-3.5 w-3.5" />
              <span>Load Sample Frames</span>
            </button>
          ) : (
            <>
              <button
                type="button"
                disabled={effectiveIndex <= 0}
                onClick={() => onStep(-1)}
                className="inline-flex items-center gap-1 rounded-lg border border-[#243044] bg-[#0B0E14] px-2.5 py-1.5 font-mono text-xs font-semibold text-slate-200 hover:border-[#38BDF8]/45 disabled:opacity-35"
              >
                <ChevronLeft className="h-3.5 w-3.5" />
                <span>Prev</span>
              </button>

              <button
                type="button"
                onClick={onTogglePlay}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#38BDF8] px-3 py-1.5 font-mono text-xs font-bold text-[#042F49] hover:bg-[#7DD3FC]"
              >
                {isReplayPlaying ? <Pause className="h-3.5 w-3.5" /> : <Play className="h-3.5 w-3.5 fill-current" />}
                <span>{isReplayPlaying ? 'Pause' : 'Play'}</span>
              </button>

              <button
                type="button"
                disabled={effectiveIndex >= total - 1}
                onClick={() => onStep(1)}
                className="inline-flex items-center gap-1 rounded-lg border border-[#243044] bg-[#0B0E14] px-2.5 py-1.5 font-mono text-xs font-semibold text-slate-200 hover:border-[#38BDF8]/45 disabled:opacity-35"
              >
                <span>Next</span>
                <ChevronRight className="h-3.5 w-3.5" />
              </button>

              {isScrubbing && (
                <button
                  type="button"
                  onClick={onExitToLive}
                  className="inline-flex items-center gap-1 rounded-lg border border-emerald-400/40 bg-emerald-500/15 px-2.5 py-1.5 font-mono text-xs font-semibold text-emerald-300 hover:bg-emerald-500/25"
                >
                  <Radio className="h-3.5 w-3.5" />
                  <span>Live</span>
                </button>
              )}
            </>
          )}
        </div>
      </div>

      {total > 0 && currentFrame && (
        <div className="mt-3.5 space-y-3">
          <div className="rounded-xl border border-[#1E2634] bg-[#0A0D13] px-3.5 py-3">
            <div className="flex items-center gap-3">
              <span className="font-mono text-[11px] font-bold text-slate-400">F1</span>
              <input
                type="range"
                min={0}
                max={Math.max(0, total - 1)}
                value={effectiveIndex}
                onChange={(e) => onScrub(Number(e.target.value))}
                aria-label="Session Frame Inspector scrubber"
                className="h-1.5 flex-1 cursor-pointer appearance-none rounded-lg bg-[#1F2736] accent-[#38BDF8]"
              />
              <span className="font-mono text-[11px] font-bold text-slate-400">F{total}</span>
            </div>

            <div className="mt-2.5 flex flex-wrap gap-1.5">
              {frames.map((frame, idx) => {
                const selected = idx === effectiveIndex;
                return (
                  <button
                    key={`${frame.frameIndex}-${frame.timestamp}`}
                    type="button"
                    onClick={() => onScrub(idx)}
                    className={`inline-flex items-center gap-1.5 rounded-lg border px-2 py-1 font-mono text-[10px] font-semibold transition-all ${
                      selected
                        ? 'border-[#38BDF8] bg-[#142333] text-[#BAE6FD]'
                        : 'border-[#1E2634] bg-[#111318] text-slate-400 hover:border-[#2E3B52] hover:text-slate-200'
                    }`}
                  >
                    <span className={`h-2 w-2 rounded-full ${getMarkerDotColor(frame.entry.source)}`} />
                    <span>#{idx + 1}</span>
                    <span className="hidden sm:inline">{getSourcePillLabel(frame.entry.source)}</span>
                  </button>
                );
              })}
            </div>
          </div>

          <div className="grid grid-cols-1 gap-2.5 md:grid-cols-12">
            <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-3 md:col-span-7">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 font-mono text-[10.5px] font-bold uppercase tracking-wider text-[#7DD3FC]">
                  <GitCompare className="h-3.5 w-3.5" />
                  UI Diff • {currentFrame.uiDiff.packageName}
                </span>
                <span className="font-mono text-[10.5px] text-slate-400">
                  {currentFrame.uiDiff.beforeHash} → <strong className="text-slate-200">{currentFrame.uiDiff.afterHash}</strong>
                </span>
              </div>
              <p className="mt-1.5 text-xs text-slate-200">{currentFrame.uiDiff.summary}</p>
              <div className="mt-2 flex flex-wrap gap-1.5 font-mono text-[10px]">
                {currentFrame.uiDiff.addedLabels.map((lbl) => (
                  <span key={`add-${lbl}`} className="rounded border border-emerald-400/30 bg-emerald-500/10 px-1.5 py-0.5 text-emerald-300">
                    + {lbl}
                  </span>
                ))}
                {currentFrame.uiDiff.removedLabels.map((lbl) => (
                  <span key={`rem-${lbl}`} className="rounded border border-rose-400/30 bg-rose-500/10 px-1.5 py-0.5 text-rose-300">
                    - {lbl}
                  </span>
                ))}
              </div>
            </div>

            <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-3 md:col-span-5">
              <div className="flex items-center justify-between gap-2">
                <span className="font-mono text-[10.5px] font-bold uppercase tracking-wider text-slate-400">
                  Frame Decision Note
                </span>
                <span className="font-mono text-[10px] text-slate-400">{currentFrame.entry.durationMs}ms</span>
              </div>
              <p className="mt-1.5 line-clamp-3 text-xs leading-relaxed text-slate-300">
                {currentFrame.lastThought}
              </p>
            </div>
          </div>
        </div>
      )}
    </section>
  );
};
