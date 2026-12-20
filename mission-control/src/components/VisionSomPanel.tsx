import React, { useEffect, useState } from 'react';
import { ScanEye } from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
import type { VisionSomSnapshot } from '../types/inspector';

interface VisionSomPanelProps {
  snapshot: VisionSomSnapshot;
  strings: InspectorStrings;
}

export const VisionSomPanel: React.FC<VisionSomPanelProps> = ({ snapshot, strings }) => {
  const [selectedId, setSelectedId] = useState<number>(snapshot.selectedMarkId);

  useEffect(() => {
    setSelectedId(snapshot.selectedMarkId);
  }, [snapshot]);

  const activeMarker =
    snapshot.markers.find((m) => m.markId === selectedId) ??
    snapshot.markers.find((m) => m.markId === snapshot.selectedMarkId) ??
    snapshot.markers[0];

  return (
    <section aria-label={strings.visionTitle} className="px-6 py-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <ScanEye className="h-4 w-4 shrink-0 text-optical" strokeWidth={1.6} />
          <div>
            <h3 className="text-sm font-semibold text-ink">{strings.visionTitle}</h3>
            <p className="font-mono text-xs text-ink-muted tabular-nums">
              {strings.visionMeta(snapshot.packageName, snapshot.width, snapshot.height, snapshot.markers.length)}
            </p>
          </div>
        </div>
        <span className="font-mono text-xs font-medium text-optical">
          {strings.visionBadge}
        </span>
      </div>

      <p className="mt-2.5 text-xs leading-relaxed text-ink-secondary">{snapshot.reason}</p>

      <div className="mt-3.5 grid grid-cols-1 gap-4 sm:grid-cols-12 sm:items-start">
        <div className="flex justify-center sm:col-span-5">
          <div className="relative aspect-[9/16] w-full max-w-[205px] overflow-hidden rounded-2xl border border-line-strong bg-deep p-2">
            <div aria-hidden="true" className="mx-auto mb-1.5 h-1 w-10 rounded-full bg-line-strong" />

            <div className="relative h-[calc(100%-10px)] w-full overflow-hidden rounded-xl border border-line bg-surface-solid">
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
                    className={`absolute flex items-center justify-center rounded-md border px-1 transition-colors ${
                      isSelected
                        ? 'z-10 border-accent bg-accent-soft text-accent ring-1 ring-accent/50'
                        : 'border-line-strong bg-elevated text-ink-secondary hover:border-optical hover:text-ink'
                    }`}
                    title={`[${marker.markId}] ${marker.label}`}
                  >
                    <span className="truncate font-mono text-xs font-semibold tabular-nums">
                      [{marker.markId}]
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>

        <div className="min-w-0 space-y-2 sm:col-span-7">
          <div className="font-mono text-xs font-medium text-ink-muted">
            {strings.visionMarkersHeading}
          </div>
          <div className="divide-y divide-line overflow-hidden rounded-xl border border-line bg-deep">
            {snapshot.markers.map((marker) => {
              const isSelected = activeMarker?.markId === marker.markId;
              return (
                <button
                  key={marker.markId}
                  type="button"
                  aria-pressed={isSelected}
                  onClick={() => setSelectedId(marker.markId)}
                  className={`flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-xs transition-colors ${
                    isSelected ? 'bg-accent-soft text-ink' : 'text-ink-secondary hover:bg-elevated'
                  }`}
                >
                  <div className="flex min-w-0 items-center gap-2">
                    <span
                      className={`shrink-0 rounded-md px-1.5 py-0.5 font-mono text-xs font-semibold tabular-nums ${
                        isSelected
                          ? 'bg-accent text-accent-ink'
                          : 'bg-elevated text-ink-muted'
                      }`}
                    >
                      [{marker.markId}]
                    </span>
                    <span className={`truncate font-medium ${isSelected ? 'text-ink' : 'text-ink-secondary'}`}>
                      {marker.label}
                    </span>
                  </div>
                  <span className="shrink-0 font-mono text-xs text-ink-muted tabular-nums">
                    [{marker.bounds.join(',')}]
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      </div>
    </section>
  );
};
