import React, { useMemo, useState } from 'react';
import { RefreshCw, Search, Trees } from 'lucide-react';
import type { InspectorStrings } from '../lib/i18n';
import type { CompressedScreenPayload, UiNodePayload } from '../types/inspector';

type NodeFilter = 'all' | 'clickable' | 'editable' | 'scrollable';

interface UiTreePanelProps {
  snapshot: CompressedScreenPayload | null;
  canRefresh: boolean;
  strings: InspectorStrings;
  onRefresh: () => void;
  onNotify: (tone: 'info' | 'ok' | 'error', message: string) => void;
}

export const UiTreePanel: React.FC<UiTreePanelProps> = ({
  snapshot,
  canRefresh,
  strings,
  onRefresh,
  onNotify,
}) => {
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<NodeFilter>('all');

  const filteredNodes = useMemo(() => {
    if (!snapshot) return [];
    const q = query.trim().toLowerCase();
    return snapshot.nodes.filter((node) => {
      if (filter === 'clickable' && !node.clickable) return false;
      if (filter === 'editable' && !node.editable) return false;
      if (filter === 'scrollable' && !node.scrollable) return false;
      if (!q) return true;
      const haystack = [node.role, node.text, node.desc, node.resourceId, String(node.id)]
        .filter(Boolean)
        .join(' ')
        .toLowerCase();
      return haystack.includes(q);
    });
  }, [snapshot, query, filter]);

  const handleCopyNode = async (node: UiNodePayload) => {
    const summary = JSON.stringify({
      id: node.id,
      role: node.role,
      text: node.text ?? undefined,
      desc: node.desc ?? undefined,
      resourceId: node.resourceId ?? undefined,
      bounds: node.bounds,
    });
    try {
      if (navigator.clipboard && window.isSecureContext) {
        await navigator.clipboard.writeText(summary);
      } else {
        const el = document.createElement('textarea');
        el.value = summary;
        el.style.position = 'fixed';
        el.style.opacity = '0';
        document.body.appendChild(el);
        el.select();
        document.execCommand('copy');
        el.remove();
      }
      onNotify('ok', strings.noticeCopiedNode(node.id));
    } catch {
      // Ignore clipboard failures.
    }
  };

  const filterChips: Array<{ key: NodeFilter; label: string }> = [
    { key: 'all', label: strings.filterAll },
    { key: 'clickable', label: strings.filterClickable },
    { key: 'editable', label: strings.filterEditable },
    { key: 'scrollable', label: strings.filterScrollable },
  ];

  return (
    <section aria-label={strings.treeTitle} className="flex flex-1 flex-col">
      <div className="flex flex-wrap items-center justify-between gap-2 px-6 py-3.5">
        <div className="flex min-w-0 items-center gap-2.5">
          <Trees className="h-4 w-4 shrink-0 text-accent" strokeWidth={1.6} />
          <div className="min-w-0">
            <h3 className="text-sm font-semibold text-ink">{strings.treeTitle}</h3>
            {snapshot ? (
              <p className="truncate font-mono text-xs text-ink-muted tabular-nums">
                {strings.treeMeta(snapshot.packageName, snapshot.screenHash, snapshot.nodes.length)}
              </p>
            ) : (
              <p className="text-xs text-ink-muted">{strings.treePlaceholder}</p>
            )}
          </div>
        </div>

        {canRefresh && (
          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 rounded-full border border-line-strong bg-elevated px-3 py-1 text-xs font-medium text-ink transition-colors hover:border-accent/50"
          >
            <RefreshCw className="h-3.5 w-3.5 text-accent" strokeWidth={1.6} />
            <span>{strings.snapshot}</span>
          </button>
        )}
      </div>

      {snapshot && snapshot.nodes.length > 0 && (
        <div className="flex flex-wrap items-center gap-2 border-t border-line px-6 py-2.5">
          <div className="relative min-w-[200px] flex-1">
            <Search
              className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-ink-muted"
              strokeWidth={1.6}
            />
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={strings.treeSearchPlaceholder}
              className="w-full rounded-full border border-line bg-deep py-1.5 pl-8 pr-3 text-xs text-ink placeholder:text-ink-muted"
            />
          </div>
          <div className="flex items-center gap-1">
            {filterChips.map((chip) => (
              <button
                key={chip.key}
                type="button"
                aria-pressed={filter === chip.key}
                onClick={() => setFilter(chip.key)}
                className={`rounded-full px-2.5 py-1 text-xs font-medium transition-colors ${
                  filter === chip.key
                    ? 'bg-accent text-accent-ink'
                    : 'bg-deep text-ink-secondary hover:bg-elevated hover:text-ink'
                }`}
              >
                {chip.label}
              </button>
            ))}
          </div>
        </div>
      )}

      {!snapshot ? (
        <div className="px-5 pb-5 text-xs leading-relaxed text-ink-secondary">
          {strings.treeEmptyStep}
        </div>
      ) : snapshot.nodes.length === 0 ? (
        <div className="px-5 pb-5 text-xs leading-relaxed text-warn">
          {strings.treeZeroNodes(snapshot.packageName)}
        </div>
      ) : filteredNodes.length === 0 ? (
        <div className="border-t border-line px-5 py-6 text-center text-xs text-ink-muted">
          {strings.treeNoMatch}
        </div>
      ) : (
        <div className="max-h-[320px] overflow-auto border-t border-line">
          <table className="w-full min-w-[520px] border-collapse text-left font-mono text-xs">
            <thead className="sticky top-0 border-b border-line bg-surface-solid text-ink-muted">
              <tr>
                <th className="px-6 py-2 font-medium">{strings.colId}</th>
                <th className="px-3 py-2 font-medium">{strings.colRole}</th>
                <th className="px-3 py-2 font-medium">{strings.colLabel}</th>
                <th className="px-3 py-2 font-medium">{strings.colFlags}</th>
                <th className="px-6 py-2 font-medium">{strings.colBounds}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {filteredNodes.map((node) => {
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
                  <tr
                    key={node.id}
                    onClick={() => handleCopyNode(node)}
                    title={strings.rowCopyHint}
                    className="cursor-pointer transition-colors hover:bg-elevated"
                  >
                    <td className="px-6 py-2 text-accent tabular-nums">[{node.id}]</td>
                    <td className="px-3 py-2 text-ink-secondary">{node.role}</td>
                    <td className="max-w-[340px] truncate px-3 py-2 text-ink" title={label}>
                      {label}
                    </td>
                    <td className="px-3 py-2 text-ink-secondary">{flags || '—'}</td>
                    <td className="whitespace-nowrap px-6 py-2 text-ink-muted tabular-nums">{bounds}</td>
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
