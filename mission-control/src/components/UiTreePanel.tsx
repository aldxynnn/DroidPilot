import React from 'react';
import { RefreshCw, Trees } from 'lucide-react';
import type { CompressedScreenPayload } from '../types/inspector';

interface UiTreePanelProps {
  snapshot: CompressedScreenPayload | null;
  canRefresh: boolean;
  onRefresh: () => void;
}

export const UiTreePanel: React.FC<UiTreePanelProps> = ({
  snapshot,
  canRefresh,
  onRefresh,
}) => {
  return (
    <section
      aria-label="Compressed UI tree snapshot"
      className="rounded-lg border border-line bg-surface"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-3">
        <div className="flex min-w-0 items-center gap-2.5">
          <Trees className="h-4 w-4 shrink-0 text-accent" strokeWidth={1.5} />
          <div className="min-w-0">
            <h3 className="text-sm font-semibold text-ink">Compressed UI Tree</h3>
            {snapshot ? (
              <p className="truncate font-mono text-xs text-ink-muted tabular-nums">
                {snapshot.packageName} · hash {snapshot.screenHash} · {snapshot.nodes.length}/60 nodes
              </p>
            ) : (
              <p className="text-xs text-ink-muted">
                AccessibilityNodeInfo snapshot (capped at 60 nodes)
              </p>
            )}
          </div>
        </div>

        {canRefresh && (
          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 rounded-md border border-line-strong bg-elevated px-2.5 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50"
          >
            <RefreshCw className="h-3.5 w-3.5 text-accent" strokeWidth={1.5} />
            <span>GET_UI_SNAPSHOT</span>
          </button>
        )}
      </div>

      {!snapshot ? (
        <div className="p-4 text-xs leading-relaxed text-ink-secondary">
          No UI tree snapshot attached to this step yet. When connected to Android, click{' '}
          <code className="text-ink">GET_UI_SNAPSHOT</code> to pull the active screen tree.
        </div>
      ) : snapshot.nodes.length === 0 ? (
        <div className="p-4 text-xs leading-relaxed text-warn">
          0 accessibility nodes returned for <code className="text-ink">{snapshot.packageName}</code>.
          Opaque WebView or Canvas surfaces trigger API 30+ Set-of-Mark vision fallback automatically.
        </div>
      ) : (
        <div className="max-h-[280px] overflow-auto">
          <table className="w-full min-w-[520px] border-collapse text-left font-mono text-xs">
            <thead className="sticky top-0 border-b border-line bg-deep text-ink-muted">
              <tr>
                <th className="px-4 py-2 font-medium">ID</th>
                <th className="px-3 py-2 font-medium">Role</th>
                <th className="px-3 py-2 font-medium">Text / Desc / Resource</th>
                <th className="px-3 py-2 font-medium">Flags</th>
                <th className="px-4 py-2 font-medium">Bounds</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {snapshot.nodes.map((node) => {
                const flags = [
                  node.clickable ? 'click' : null,
                  node.editable ? 'edit' : null,
                  node.scrollable ? 'scroll' : null,
                ]
                  .filter(Boolean)
                  .join(', ');
                const label = node.text || node.desc || node.resourceId || '—';
                const bounds =
                  Array.isArray(node.bounds) && node.bounds.length === 4
                    ? `[${node.bounds.join(',')}]`
                    : '—';
                return (
                  <tr key={node.id} className="hover:bg-elevated">
                    <td className="px-4 py-2 text-accent tabular-nums">[{node.id}]</td>
                    <td className="px-3 py-2 text-ink-secondary">{node.role}</td>
                    <td className="max-w-[240px] truncate px-3 py-2 text-ink" title={label}>
                      {label}
                    </td>
                    <td className="px-3 py-2 text-ink-secondary">{flags || '—'}</td>
                    <td className="whitespace-nowrap px-4 py-2 text-ink-muted tabular-nums">{bounds}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
};
