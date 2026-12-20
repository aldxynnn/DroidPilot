import React from 'react';
import { RefreshCw, Trees } from 'lucide-react';
import type { CompressedScreenPayload } from '../types/missionControl';

interface UiTreeSnapshotCardProps {
  snapshot: CompressedScreenPayload | null;
  isConnected: boolean;
  onRequestSnapshot: () => void;
}

export const UiTreeSnapshotCard: React.FC<UiTreeSnapshotCardProps> = ({
  snapshot,
  isConnected,
  onRequestSnapshot,
}) => {
  return (
    <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
            <Trees className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-slate-100">UI Tree Snapshot</h3>
            <p className="text-xs text-slate-400">
              {snapshot
                ? `${snapshot.packageName} • hash ${snapshot.screenHash} • ${snapshot.nodes.length} nodes`
                : 'Compressed accessibility tree (<= 60 nodes) streamed via read-only bridge'}
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onRequestSnapshot}
          disabled={!isConnected}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-1.5 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/45 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <RefreshCw className="h-3.5 w-3.5 text-[#38BDF8]" />
          <span>GET_UI_SNAPSHOT</span>
        </button>
      </div>

      {!snapshot ? (
        <div className="rounded-xl border border-dashed border-[#242D3E] bg-[#0B0E14] px-3.5 py-6 text-center font-mono text-xs text-slate-500">
          No UI snapshot received yet. Connect Android or run simulation to inspect compressed nodes.
        </div>
      ) : (
        <div className="max-h-[260px] overflow-auto rounded-xl border border-[#1E2634] bg-[#0B0E14]">
          <table className="w-full min-w-[440px] text-left font-mono text-[11px]">
            <thead className="sticky top-0 border-b border-[#1E2634] bg-[#0F141E] text-slate-400">
              <tr>
                <th className="px-3 py-2">ID</th>
                <th className="px-3 py-2">Role</th>
                <th className="px-3 py-2">Text / Desc</th>
                <th className="px-3 py-2">Flags</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#1A2130]">
              {snapshot.nodes.map((node) => {
                const flags = [
                  node.clickable ? 'click' : null,
                  node.editable ? 'edit' : null,
                  node.scrollable ? 'scroll' : null,
                ]
                  .filter(Boolean)
                  .join(', ');
                return (
                  <tr key={node.id} className="hover:bg-[#141A26]">
                    <td className="px-3 py-1.5 text-[#7DD3FC]">[{node.id}]</td>
                    <td className="px-3 py-1.5 text-slate-300">{node.role}</td>
                    <td className="max-w-[220px] truncate px-3 py-1.5 text-slate-200">
                      {node.text || node.desc || node.resourceId || '—'}
                    </td>
                    <td className="px-3 py-1.5 text-slate-400">{flags || '—'}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
};
