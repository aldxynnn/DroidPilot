import React, { useState } from 'react';
import { ScanEye } from 'lucide-react';
import type { VisionSomSnapshot } from '../types/inspector';

interface VisionSomPanelProps {
  snapshot: VisionSomSnapshot;
}

export const VisionSomPanel: React.FC<VisionSomPanelProps> = ({ snapshot }) => {
  const [selectedId, setSelectedId] = useState<number>(snapshot.selectedMarkId);
  const activeMarker =
    snapshot.markers.find((m) => m.markId === selectedId) ??
    snapshot.markers.find((m) => m.markId === snapshot.selectedMarkId) ??
    snapshot.markers[0];

  return (
    <section
      aria-label="Set-of-Mark vision fallback preview"
      className="rounded-lg border border-accent/40 bg-surface"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-3">
        <div className="flex items-center gap-2.5">
          <ScanEye className="h-4 w-4 shrink-0 text-accent" strokeWidth={1.5} />
          <div>
            <h3 className="text-sm font-semibold text-ink">Vision Set-of-Mark Fallback</h3>
            <p className="font-mono text-xs text-ink-muted tabular-nums">
              {snapshot.packageName} · {snapshot.width}x{snapshot.height} · {snapshot.markers.length} markers
            </p>
          </div>
        </div>
        <span className="rounded-md border border-accent/40 bg-accent-soft px-2 py-0.5 font-mono text-xs font-medium text-accent">
          API 30+ Screenshot
        </span>
      </div>

      <div className="space-y-2.5 p-3.5">
        <p className="rounded-md border border-line bg-deep px-3 py-1.5 text-xs leading-relaxed text-ink-secondary">
          {snapshot.reason}
        </p>

        <div className="relative h-[230px] w-full overflow-hidden rounded-md border border-line-strong bg-deep">
          <div aria-hidden="true" className="pointer-events-none absolute inset-4 flex flex-col gap-2.5 opacity-35">
            <div className="h-4 w-1/4 rounded-md bg-line-strong" />
            <div className="grid grid-cols-2 gap-3">
              <div className="h-7 rounded-md bg-line" />
              <div className="h-7 rounded-md bg-line" />
            </div>
            <div className="mt-1 h-16 rounded-md border border-line-strong bg-surface" />
            <div className="grid grid-cols-2 gap-3">
              <div className="h-10 rounded-md bg-line" />
              <div className="h-10 rounded-md bg-line" />
            </div>
          </div>

          {snapshot.markers.map((marker) => {
            const isSelected = activeMarker?.markId === marker.markId;
            return (
              <button
                key={marker.markId}
                type="button"
                aria-pressed={isSelected}
                onClick={() => setSelectedId(marker.markId)}
                style={{
                  left: `${marker.xPct}%`,
                  top: `${marker.yPct}%`,
                  width: `${marker.wPct}%`,
                  height: `${marker.hPct}%`,
                }}
                className={`absolute flex items-center gap-1.5 overflow-hidden rounded-md border px-1.5 text-left transition-colors ${
                  isSelected
                    ? 'border-accent bg-accent-soft/85 text-ink'
                    : 'border-line-strong bg-surface/80 text-ink-secondary hover:border-accent/60 hover:text-ink'
                }`}
              >
                <span
                  className={`shrink-0 rounded-md px-1 py-0.5 font-mono text-xs font-semibold leading-none tabular-nums ${
                    isSelected
                      ? 'bg-accent text-accent-ink'
                      : 'border border-line-strong bg-elevated text-ink'
                  }`}
                >
                  [{marker.markId}]
                </span>
                <span className="truncate text-xs font-medium">{marker.label}</span>
              </button>
            );
          })}
        </div>

        {activeMarker && (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-line bg-deep px-3 py-2 font-mono text-xs tabular-nums">
            <span className="text-ink-secondary">
              Marker <strong className="text-accent">[{activeMarker.markId}]</strong>{' '}
              <span className="text-ink">{activeMarker.label}</span>
            </span>
            <span className="text-ink-muted">bounds [{activeMarker.bounds.join(', ')}]</span>
          </div>
        )}
      </div>
    </section>
  );
};
