import React from 'react';
import { BarChart3, CheckCircle2 } from 'lucide-react';
import {
  REGRESSION_SUITE_BREAKDOWN,
  REGRESSION_SUITE_TOTAL_SCENARIOS,
  REGRESSION_SUITE_TOTAL_TESTS,
} from '../data/benchmarkData';

export const BenchmarkView: React.FC = () => {
  return (
    <div className="space-y-4">
      <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
              <BarChart3 className="h-4 w-4" />
            </div>
            <div>
              <h2 className="text-sm font-semibold text-slate-100">
                Deterministic Regression Suite
              </h2>
              <p className="text-xs text-slate-400">
                Mirrors JUnit <code className="text-[#7DD3FC]">DroidPilotBenchmarkSuiteTest</code> ({REGRESSION_SUITE_TOTAL_TESTS} tests covering {REGRESSION_SUITE_TOTAL_SCENARIOS} deterministic scenarios)
              </p>
            </div>
          </div>

          <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-400/35 bg-emerald-500/15 px-3 py-1 font-mono text-[11px] font-bold text-emerald-300">
            <CheckCircle2 className="h-3.5 w-3.5" />
            {REGRESSION_SUITE_TOTAL_TESTS} Tests / {REGRESSION_SUITE_TOTAL_SCENARIOS} Scenarios
          </span>
        </div>

        <p className="mt-3 rounded-xl border border-[#1E2634] bg-[#0B0E14] px-3.5 py-2.5 text-xs text-slate-300">
          This suite verifies deterministic correctness of the core Android subsystems without synthetic baseline comparisons or artificial latency claims. Run <code className="text-[#7DD3FC]">./gradlew :core:agent:testDebugUnitTest</code> to execute it locally.
        </p>
      </div>

      <div className="overflow-hidden rounded-2xl border border-[#1F2633] bg-[#111318]">
        <div className="border-b border-[#1E2634] px-4 py-3">
          <h3 className="text-xs font-bold uppercase tracking-wider text-slate-300">
            Core Subsystem Coverage
          </h3>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full min-w-[680px] text-left text-xs">
            <thead className="border-b border-[#1E2634] bg-[#0B0E14] font-mono text-[11px] text-slate-400">
              <tr>
                <th className="px-4 py-2.5">Subsystem Suite</th>
                <th className="px-4 py-2.5 text-center">Scenarios</th>
                <th className="px-4 py-2.5">Execution Mode</th>
                <th className="px-4 py-2.5">Assertion</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#1A2130]">
              {REGRESSION_SUITE_BREAKDOWN.map((row) => (
                <tr key={row.suite} className="hover:bg-[#151923]">
                  <td className="px-4 py-3 font-semibold text-slate-100">{row.suite}</td>
                  <td className="px-4 py-3 text-center font-mono text-[#7DD3FC]">{row.scenarios}</td>
                  <td className="px-4 py-3 font-mono text-slate-300">{row.executionMode}</td>
                  <td className="px-4 py-3 text-slate-300">{row.verification}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
