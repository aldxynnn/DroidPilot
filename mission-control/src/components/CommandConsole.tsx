import React from 'react';
import {
  Activity,
  CheckCircle2,
  Play,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
import type { ConnectionMode } from '../hooks/useMissionControl';
import type { PendingSafetyPayload } from '../types/missionControl';

interface CommandConsoleProps {
  goal: string;
  status: string;
  lastThought: string;
  pendingSafety: PendingSafetyPayload | null;
  connectionMode: ConnectionMode;
  onPing: () => void;
  onRefreshSnapshot: () => void;
  onRunSimulation: () => void;
  onResolveSimulatedSafety: (approved: boolean) => void;
}

export const CommandConsole: React.FC<CommandConsoleProps> = ({
  goal,
  status,
  lastThought,
  pendingSafety,
  connectionMode,
  onPing,
  onRefreshSnapshot,
  onRunSimulation,
  onResolveSimulatedSafety,
}) => {
  const isConnected = connectionMode === 'connected';
  const isSimulation = connectionMode === 'simulation';

  return (
    <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
      <div className="mb-3 flex items-center justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold text-slate-100">
            Debug Bridge Inspector
          </h2>
          <p className="text-xs text-slate-400">
            {isConnected
              ? 'Read-only WebSocket stream (127.0.0.1) — commands restricted to PING & GET_UI_SNAPSHOT'
              : 'Read-only telemetry monitor — approvals & execution stay strictly on Android'}
          </p>
        </div>
        <span className="rounded-lg border border-[#1F2633] bg-[#0B0E14] px-2.5 py-1 font-mono text-[10.5px] font-bold text-slate-300">
          {status}
        </span>
      </div>

      {pendingSafety && (
        <div className="mb-3 rounded-xl border border-amber-400/50 bg-amber-950/35 p-3">
          <div className="flex items-start gap-2.5">
            <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-amber-400/40 bg-amber-400/15 text-amber-300">
              <ShieldAlert className="h-4 w-4" />
            </div>
            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-mono text-[10.5px] font-bold uppercase tracking-wider text-amber-300">
                  Safety Gate State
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

              {isSimulation ? (
                <div className="mt-2.5 flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() => onResolveSimulatedSafety(true)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-400/50 bg-emerald-500/20 px-3 py-1.5 text-xs font-bold text-emerald-200 hover:bg-emerald-500/30"
                  >
                    <CheckCircle2 className="h-3.5 w-3.5" />
                    <span>Continue Sim</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => onResolveSimulatedSafety(false)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-rose-400/40 bg-rose-500/15 px-3 py-1.5 text-xs font-semibold text-rose-200 hover:bg-rose-500/25"
                  >
                    <XCircle className="h-3.5 w-3.5" />
                    <span>Cancel Sim</span>
                  </button>
                </div>
              ) : (
                <p className="mt-2 rounded-md border border-amber-400/30 bg-[#0B0E14]/80 px-2 py-1 font-mono text-[10.5px] text-amber-200">
                  Confirm or deny on the Android device overlay (remote approval disabled).
                </p>
              )}
            </div>
          </div>
        </div>
      )}

      <div className="space-y-2.5 rounded-xl border border-[#1E2634] bg-[#0A0D13] p-3">
        <div>
          <span className="font-mono text-[10px] font-semibold uppercase tracking-wider text-slate-500">
            Active Goal
          </span>
          <p className="mt-1 text-xs leading-relaxed text-slate-100">{goal}</p>
        </div>
        <div className="border-t border-[#1A2130] pt-2">
          <span className="font-mono text-[10px] font-semibold uppercase tracking-wider text-slate-500">
            Latest Agent Note
          </span>
          <p className="mt-1 font-mono text-[11px] leading-relaxed text-slate-300">
            {lastThought}
          </p>
        </div>
      </div>

      <div className="mt-3 flex flex-wrap gap-2">
        <button
          type="button"
          disabled={!isConnected}
          onClick={onPing}
          className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-2 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/45 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <Activity className="h-3.5 w-3.5 text-[#38BDF8]" />
          <span>Send PING</span>
        </button>

        <button
          type="button"
          disabled={!isConnected}
          onClick={onRefreshSnapshot}
          className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-2 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/45 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <RefreshCw className="h-3.5 w-3.5 text-[#38BDF8]" />
          <span>Get UI Snapshot</span>
        </button>

        <button
          type="button"
          onClick={onRunSimulation}
          className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-[#38BDF8] px-4 py-2 text-xs font-bold text-[#042F49] transition-colors hover:bg-[#7DD3FC]"
        >
          <Play className="h-3.5 w-3.5 fill-current" />
          <span>Run Local Simulation</span>
        </button>
      </div>
    </section>
  );
};
