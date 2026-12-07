import React, { useState } from 'react';
import { Award, Layers, Star } from 'lucide-react';
import type { ResearchComparisonReport } from '../types/missionControl';

interface ResearchComparisonCardProps {
  report: ResearchComparisonReport | null;
}

export const ResearchComparisonCard: React.FC<ResearchComparisonCardProps> = ({ report }) => {
  const [selectedIdx, setSelectedIdx] = useState(0);

  if (!report) {
    return (
      <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
            <Layers className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-slate-100">Cross-App Research Card</h3>
            <p className="text-xs text-slate-400">
              Waiting for Research Compare findings & Top Pick synthesis
            </p>
          </div>
        </div>
        <div className="mt-3 rounded-xl border border-dashed border-[#242D3E] bg-[#0B0E14] px-3.5 py-4 text-center font-mono text-xs text-slate-500">
          Structured multi-app comparisons appear here in real time
        </div>
      </div>
    );
  }

  return (
    <div className="rounded-2xl border border-[#38BDF8]/35 bg-[#111318] p-4 shadow-[0_10px_30px_rgba(0,0,0,0.35)]">
      <div className="mb-2 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Award className="h-4 w-4 text-[#38BDF8]" />
          <span className="font-mono text-[10.5px] font-bold tracking-wider text-[#7DD3FC]">
            CROSS-APP RESEARCH • COMPARISON
          </span>
        </div>
        <span className="rounded-full border border-[#1F2633] bg-[#0B0E14] px-2 py-0.5 font-mono text-[10.5px] text-slate-300">
          {report.findings.length} options
        </span>
      </div>

      <h3 className="mb-3 text-sm font-semibold text-slate-100">{report.query}</h3>

      <div className="space-y-2">
        {report.findings.map((finding, idx) => {
          const isSelected = idx === selectedIdx;
          return (
            <button
              key={`${finding.title}-${idx}`}
              type="button"
              onClick={() => setSelectedIdx(idx)}
              className={`w-full rounded-xl border p-3 text-left transition-colors ${
                isSelected
                  ? 'border-[#38BDF8] bg-[#142333]'
                  : finding.isTopPick
                    ? 'border-[#38BDF8]/40 bg-[#0D1118]'
                    : 'border-[#1F2633] bg-[#0B0E14] hover:border-[#2C374B]'
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <span className="truncate text-xs font-bold text-slate-100">{finding.title}</span>
                {finding.isTopPick && (
                  <span className="shrink-0 rounded-full border border-[#38BDF8]/50 bg-[#38BDF8]/15 px-2 py-0.5 font-mono text-[10px] font-bold text-[#7DD3FC]">
                    ★ TOP PICK
                  </span>
                )}
              </div>

              <div className="mt-1 flex items-center justify-between gap-2 text-[11px]">
                <span className="flex items-center gap-1.5 text-slate-400">
                  <span>{finding.sourceApp}</span>
                  {finding.rating && (
                    <span className="inline-flex items-center gap-0.5 text-amber-300">
                      <Star className="h-3 w-3 fill-amber-300" />
                      {finding.rating}
                    </span>
                  )}
                </span>
                <span className="font-mono font-bold text-[#38BDF8]">{finding.primaryMetric}</span>
              </div>

              {finding.highlights.length > 0 && (
                <p className="mt-1.5 text-[11px] text-slate-400">
                  {finding.highlights.join(' • ')}
                </p>
              )}
            </button>
          );
        })}
      </div>

      <p className="mt-3 rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5 text-xs leading-relaxed text-slate-300">
        {report.recommendationSummary}
      </p>
    </div>
  );
};
