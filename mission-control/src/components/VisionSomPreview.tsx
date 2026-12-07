import React, { useState } from 'react';
import { Eye, Scan } from 'lucide-react';
import type { VisionSomSnapshot } from '../types/missionControl';

interface VisionSomPreviewProps {
  snapshot: VisionSomSnapshot | null;
}

export const VisionSomPreview: React.FC<VisionSomPreviewProps> = ({ snapshot }) => {
  const [hoveredMark, setHoveredMark] = useState<number | null>(null);

  if (!snapshot) {
    return (
      <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
            <Eye className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-slate-100">Vision Fallback (Set-of-Mark)</h3>
            <p className="text-xs text-slate-400">
              Dormant — activates automatically on opaque WebView/Canvas or 2x text failure
            </p>
          </div>
        </div>
        <div className="mt-3 rounded-xl border border-dashed border-[#242D3E] bg-[#0B0E14] px-3.5 py-4 text-center font-mono text-xs text-slate-500">
          Run Live Simulation to inspect annotated [1]..[6] Set-of-Mark targeting
        </div>
      </div>
    );
  }

  const activeMarkId = hoveredMark ?? snapshot.selectedMarkId;
  const activeMarker = snapshot.markers.find((m) => m.markId === activeMarkId);

  return (
    <div className="rounded-2xl border border-[#38BDF8]/40 bg-[#111318] p-4 shadow-[0_0_28px_rgba(56,189,248,0.08)]">
      <div className="mb-3 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/40 bg-[#38BDF8]/15 text-[#38BDF8]">
            <Scan className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-slate-100">
              Vision Fallback • Set-of-Mark Active
            </h3>
            <p className="font-mono text-[11px] text-slate-400">{snapshot.packageName}</p>
          </div>
        </div>
        <span className="rounded-full border border-[#38BDF8]/40 bg-[#38BDF8]/15 px-2.5 py-0.5 font-mono text-[11px] font-bold text-[#7DD3FC]">
          {snapshot.markers.length} Marks
        </span>
      </div>

      <p className="mb-3 rounded-lg border border-[#1F2633] bg-[#0B0E14] px-2.5 py-1.5 text-[11px] text-slate-300">
        {snapshot.reason}
      </p>

      {/* Simulated Android WebView Viewport with Set-of-Mark [1]..[6] overlay */}
      <div className="relative aspect-[16/10] w-full overflow-hidden rounded-xl border border-[#232D3F] bg-gradient-to-b from-[#0F141F] to-[#090C12]">
        {/* Decorative WebView skeleton behind markers */}
        <div className="pointer-events-none absolute inset-3 flex flex-col gap-2 opacity-40">
          <div className="h-4 w-1/3 rounded bg-slate-700/60" />
          <div className="grid grid-cols-2 gap-2">
            <div className="h-6 rounded bg-slate-800/80" />
            <div className="h-6 rounded bg-slate-800/80" />
          </div>
          <div className="mt-2 h-14 rounded-lg border border-slate-700/50 bg-slate-800/40" />
          <div className="grid grid-cols-2 gap-2">
            <div className="h-10 rounded bg-slate-800/60" />
            <div className="h-10 rounded bg-slate-800/60" />
          </div>
        </div>

        {snapshot.markers.map((marker) => {
          const isSelected = marker.markId === snapshot.selectedMarkId;
          const isHovered = marker.markId === hoveredMark;
          return (
            <button
              key={marker.markId}
              type="button"
              onMouseEnter={() => setHoveredMark(marker.markId)}
              onMouseLeave={() => setHoveredMark(null)}
              style={{
                left: `${marker.xPct}%`,
                top: `${marker.yPct}%`,
                width: `${marker.wPct}%`,
                height: `${marker.hPct}%`,
              }}
              className={`absolute rounded-lg border text-left transition-all ${
                isSelected
                  ? 'border-[#38BDF8] bg-[#38BDF8]/18 shadow-[0_0_16px_rgba(56,189,248,0.35)]'
                  : isHovered
                    ? 'border-[#7DD3FC] bg-[#38BDF8]/10'
                    : 'border-[#38BDF8]/45 bg-[#111318]/40'
              }`}
            >
              <span
                className={`absolute -left-1 -top-2 inline-flex items-center rounded border px-1.5 py-0.5 font-mono text-[10px] font-bold leading-none ${
                  isSelected
                    ? 'border-[#38BDF8] bg-[#38BDF8] text-[#042F49]'
                    : 'border-[#38BDF8]/60 bg-[#111318] text-[#F8FAFC]'
                }`}
              >
                [{marker.markId}]
              </span>
              <span className="block truncate px-2 pt-2 text-[10px] font-medium text-slate-200">
                {marker.label}
              </span>
            </button>
          );
        })}
      </div>

      {activeMarker && (
        <div className="mt-2.5 flex items-center justify-between rounded-lg border border-[#1E2634] bg-[#0B0E14] px-3 py-1.5 font-mono text-[11px]">
          <span className="text-slate-400">
            Selected Marker:{' '}
            <strong className="text-[#38BDF8]">[{activeMarker.markId}]</strong>{' '}
            <span className="text-slate-200">{activeMarker.label}</span>
          </span>
          <span className="text-emerald-400">Gesture Tap Ready</span>
        </div>
      )}
    </div>
  );
};
