import React from 'react';
import {
  CheckCircle2,
  Compass,
  Pause,
  Play,
  Send,
  ShieldAlert,
  Square,
  XCircle,
  Zap,
  Search,
} from 'lucide-react';
import type { AgentRunMode, PendingSafetyPayload } from '../types/missionControl';

interface CommandConsoleProps {
  goal: string;
  runMode: AgentRunMode;
  status: string;
  pendingSafety: PendingSafetyPayload | null;
  isConnected: boolean;
  onGoalChange: (value: string) => void;
  onModeChange: (mode: AgentRunMode) => void;
  onStartMission: () => void;
  onPause: () => void;
  onResume: () => void;
  onStop: () => void;
  onApproveSafety: (approved: boolean) => void;
}

const MODES: Array<{ id: AgentRunMode; label: string; icon: React.ReactNode }> = [
  { id: 'AUTO_ACT', label: 'Auto-Act', icon: <Zap className="h-3.5 w-3.5" /> },
  { id: 'COPILOT_GUIDE', label: 'Co-Pilot AR', icon: <Compass className="h-3.5 w-3.5" /> },
  { id: 'RESEARCH_COMPARE', label: 'Research', icon: <Search className="h-3.5 w-3.5" /> },
];

const QUICK_MISSIONS = [
  'Bandingkan hotel bintang 4 Yogyakarta malam ini',
  'Buka Settings, cek Battery & Storage, laporkan ringkasannya',
  'Cari TWS ANC terbaik dibawah Rp 1.5jt lintas Tokopedia & Shopee',
];

export const CommandConsole: React.FC<CommandConsoleProps> = ({
  goal,
  runMode,
  status,
  pendingSafety,
  isConnected,
  onGoalChange,
  onModeChange,
  onStartMission,
  onPause,
  onResume,
  onStop,
  onApproveSafety,
}) => {
  const isActive =
    status === 'RUNNING' || status === 'PAUSED' || status === 'WAITING_CONFIRMATION';
  const isPaused = status === 'PAUSED';

  return (
    <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
      <div className="mb-3 flex items-center justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold text-slate-100">
            Remote Command &amp; Human Takeover
          </h2>
          <p className="text-xs text-slate-400">
            {isConnected
              ? 'Dispatching live to Android over loopback WebSocket (SafetyGuard enforced)'
              : 'Interactive local console — launches full Live Simulation when no device is tethered'}
          </p>
        </div>
      </div>

      {/* Mode Selector */}
      <div className="mb-3 grid grid-cols-3 gap-1.5 rounded-xl border border-[#1E2634] bg-[#0A0D13] p-1">
        {MODES.map((m) => {
          const selected = runMode === m.id;
          return (
            <button
              key={m.id}
              type="button"
              onClick={() => onModeChange(m.id)}
              className={`flex items-center justify-center gap-1.5 rounded-lg px-2.5 py-2 text-xs font-semibold transition-all ${
                selected
                  ? 'border border-[#38BDF8]/40 bg-[#142333] text-[#7DD3FC]'
                  : 'border border-transparent text-slate-400 hover:text-slate-200'
              }`}
            >
              {m.icon}
              <span>{m.label}</span>
            </button>
          );
        })}
      </div>

      {/* Goal Input */}
      <textarea
        value={goal}
        onChange={(e) => onGoalChange(e.target.value)}
        rows={3}
        placeholder="Describe an autonomous Android mission..."
        className="w-full resize-none rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3.5 py-2.5 text-sm text-slate-100 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
      />

      {/* Quick Presets */}
      <div className="mt-2 flex flex-wrap gap-1.5">
        {QUICK_MISSIONS.map((preset) => (
          <button
            key={preset}
            type="button"
            onClick={() => onGoalChange(preset)}
            className="max-w-full truncate rounded-full border border-[#1E2634] bg-[#0D1017] px-2.5 py-1 text-[11px] text-slate-400 transition-colors hover:border-[#38BDF8]/40 hover:text-slate-200"
          >
            {preset}
          </button>
        ))}
      </div>

      {/* Action Controls */}
      <div className="mt-3.5 flex flex-wrap items-center gap-2">
        <button
          type="button"
          onClick={onStartMission}
          className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl bg-[#38BDF8] px-4 py-2.5 text-xs font-bold text-[#042F49] transition-colors hover:bg-[#7DD3FC]"
        >
          <Send className="h-3.5 w-3.5" />
          <span>{isConnected ? 'Dispatch to Android' : 'Launch Mission'}</span>
        </button>

        <button
          type="button"
          disabled={!isActive || status === 'WAITING_CONFIRMATION'}
          onClick={isPaused ? onResume : onPause}
          className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3.5 py-2.5 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/40 disabled:cursor-not-allowed disabled:opacity-40"
        >
          {isPaused ? <Play className="h-3.5 w-3.5" /> : <Pause className="h-3.5 w-3.5" />}
          <span>{isPaused ? 'Resume' : 'Pause'}</span>
        </button>

        <button
          type="button"
          disabled={!isActive}
          onClick={onStop}
          className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-rose-500/40 bg-rose-500/15 px-3.5 py-2.5 text-xs font-bold text-rose-300 transition-colors hover:bg-rose-500/25 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <Square className="h-3.5 w-3.5 fill-current" />
          <span>Stop</span>
        </button>
      </div>

      {/* Interactive Safety Gate Confirmation Card */}
      {pendingSafety && (
        <div className="mt-4 rounded-xl border border-amber-400/50 bg-amber-950/35 p-3.5 shadow-[0_0_24px_rgba(251,191,36,0.12)]">
          <div className="flex items-start gap-2.5">
            <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-amber-400/40 bg-amber-400/15 text-amber-300">
              <ShieldAlert className="h-4 w-4" />
            </div>
            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-mono text-[10.5px] font-bold uppercase tracking-wider text-amber-300">
                  Safety Gate Pause
                </span>
                {pendingSafety.matchedKeyword && (
                  <span className="rounded border border-amber-400/40 bg-amber-400/15 px-1.5 py-0.5 font-mono text-[10px] font-bold text-amber-200">
                    keyword: {pendingSafety.matchedKeyword}
                  </span>
                )}
              </div>
              <p className="mt-1 text-xs font-medium leading-relaxed text-amber-50">
                {pendingSafety.reason}
              </p>
              {pendingSafety.targetLabel && (
                <p className="mt-1 font-mono text-[11px] text-amber-200/80">
                  Target: {pendingSafety.targetLabel}
                </p>
              )}

              <div className="mt-3 flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => onApproveSafety(true)}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-400/50 bg-emerald-500/20 px-3 py-1.5 text-xs font-bold text-emerald-200 transition-colors hover:bg-emerald-500/30"
                >
                  <CheckCircle2 className="h-3.5 w-3.5" />
                  <span>Approve Safety Gate</span>
                </button>
                <button
                  type="button"
                  onClick={() => onApproveSafety(false)}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-rose-400/40 bg-rose-500/15 px-3 py-1.5 text-xs font-semibold text-rose-200 transition-colors hover:bg-rose-500/25"
                >
                  <XCircle className="h-3.5 w-3.5" />
                  <span>Deny &amp; Cancel</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </section>
  );
};
