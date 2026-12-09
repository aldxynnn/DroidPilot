import React from 'react';
import { BarChart3, CheckCircle2, Gauge, ShieldCheck, Sparkles, Zap } from 'lucide-react';
import { BENCHMARK_CATEGORIES, BENCHMARK_SUMMARY } from '../data/benchmarkData';

export const BenchmarkView: React.FC = () => {
  const latencyReductionPct = Math.round(
    ((BENCHMARK_SUMMARY.baselineAvgLatencyMs - BENCHMARK_SUMMARY.hybridAvgLatencyMs) /
      BENCHMARK_SUMMARY.baselineAvgLatencyMs) *
      100,
  );

  const cards = [
    {
      label: 'Task Success Rate',
      hybrid: `${BENCHMARK_SUMMARY.hybridSuccessRatePct.toFixed(1)}%`,
      baseline: `${BENCHMARK_SUMMARY.baselineSuccessRatePct.toFixed(1)}%`,
      delta: `+${(BENCHMARK_SUMMARY.hybridSuccessRatePct - BENCHMARK_SUMMARY.baselineSuccessRatePct).toFixed(1)}%`,
      icon: <CheckCircle2 className="h-4 w-4 text-emerald-400" />,
      accent: 'text-emerald-400',
    },
    {
      label: 'Zero-Token Step Ratio',
      hybrid: `${BENCHMARK_SUMMARY.hybridZeroTokenRatioPct.toFixed(1)}%`,
      baseline: `${BENCHMARK_SUMMARY.baselineZeroTokenRatioPct.toFixed(1)}%`,
      delta: 'Local Fast-Path',
      icon: <Zap className="h-4 w-4 text-[#38BDF8]" />,
      accent: 'text-[#38BDF8]',
    },
    {
      label: 'Self-Healing Recovery',
      hybrid: `${BENCHMARK_SUMMARY.hybridSelfHealRecoveryPct.toFixed(1)}%`,
      baseline: `${BENCHMARK_SUMMARY.baselineSelfHealRecoveryPct.toFixed(1)}%`,
      delta: 'Room DB Persist',
      icon: <Sparkles className="h-4 w-4 text-amber-400" />,
      accent: 'text-amber-300',
    },
    {
      label: 'Safety Gate Precision',
      hybrid: `${BENCHMARK_SUMMARY.hybridSafetyPrecisionPct.toFixed(1)}%`,
      baseline: `${BENCHMARK_SUMMARY.baselineSafetyPrecisionPct.toFixed(1)}%`,
      delta: '0 Bypasses',
      icon: <ShieldCheck className="h-4 w-4 text-emerald-400" />,
      accent: 'text-emerald-400',
    },
    {
      label: 'Avg Task Latency',
      hybrid: `${BENCHMARK_SUMMARY.hybridAvgLatencyMs}ms`,
      baseline: `${BENCHMARK_SUMMARY.baselineAvgLatencyMs}ms`,
      delta: `-${latencyReductionPct}% faster`,
      icon: <Gauge className="h-4 w-4 text-[#38BDF8]" />,
      accent: 'text-[#7DD3FC]',
    },
  ];

  return (
    <div className="space-y-4">
      <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
              <BarChart3 className="h-4 w-4" />
            </div>
            <div>
              <h2 className="text-sm font-semibold text-slate-100">
                20-Scenario Deterministic Benchmark Suite
              </h2>
              <p className="text-xs text-slate-400">
                Verified by JUnit <code className="text-[#7DD3FC]">DroidPilotBenchmarkSuiteTest</code> (deterministic simulation model) — Baseline Pure-LLM vs DroidPilot Hybrid v3.0.1
              </p>
            </div>
          </div>

          <span className="rounded-full border border-emerald-400/35 bg-emerald-500/15 px-3 py-1 font-mono text-[11px] font-bold text-emerald-300">
            20 / 20 Scenarios Deterministic PASS
          </span>
        </div>

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-5">
          {cards.map((card) => (
            <div
              key={card.label}
              className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-3.5"
            >
              <div className="flex items-center justify-between">
                <span className="text-[11px] font-medium text-slate-400">{card.label}</span>
                {card.icon}
              </div>
              <div className={`mt-2 font-mono text-2xl font-bold ${card.accent}`}>
                {card.hybrid}
              </div>
              <div className="mt-1.5 flex items-center justify-between border-t border-[#1A2130] pt-1.5 font-mono text-[10.5px]">
                <span className="text-slate-500">Baseline: {card.baseline}</span>
                <span className="font-semibold text-slate-200">{card.delta}</span>
              </div>
            </div>
          ))}
        </div>
      </div>

      {/* Category Table */}
      <div className="overflow-hidden rounded-2xl border border-[#1F2633] bg-[#111318]">
        <div className="border-b border-[#1E2634] px-4 py-3">
          <h3 className="text-xs font-bold uppercase tracking-wider text-slate-300">
            Scenario Category Breakdown (7 Suites • 20 Scenarios)
          </h3>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full min-w-[680px] text-left text-xs">
            <thead className="border-b border-[#1E2634] bg-[#0B0E14] font-mono text-[11px] text-slate-400">
              <tr>
                <th className="px-4 py-2.5">Scenario Suite</th>
                <th className="px-4 py-2.5 text-center">Count</th>
                <th className="px-4 py-2.5 text-center">Baseline Pure-LLM</th>
                <th className="px-4 py-2.5 text-center">DroidPilot v3.0.1</th>
                <th className="px-4 py-2.5 text-right">0-Token Ratio</th>
                <th className="px-4 py-2.5">Key Architecture Advantage</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#1A2130]">
              {BENCHMARK_CATEGORIES.map((row) => (
                <tr key={row.category} className="hover:bg-[#151923]">
                  <td className="px-4 py-3 font-semibold text-slate-100">{row.category}</td>
                  <td className="px-4 py-3 text-center font-mono text-slate-400">
                    {row.scenarios}
                  </td>
                  <td className="px-4 py-3 text-center font-mono text-rose-300">
                    {row.baselinePassed}/{row.scenarios}
                  </td>
                  <td className="px-4 py-3 text-center font-mono font-bold text-emerald-400">
                    {row.hybridPassed}/{row.scenarios}
                  </td>
                  <td className="px-4 py-3 text-right font-mono text-[#7DD3FC]">
                    {row.hybridZeroTokenPct.toFixed(1)}%
                  </td>
                  <td className="px-4 py-3 text-slate-300">{row.highlight}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
