import React from 'react';
import { ShieldAlert, Cpu } from 'lucide-react';
import type { BrainGraphNode } from '../types/missionControl';

interface BrainGraphProps {
  activeNode: BrainGraphNode;
  visitedNodes: BrainGraphNode[];
  hitCounts: Record<BrainGraphNode, number>;
  phase: string;
  status: string;
  lastActionSummary: string;
}

interface NodeDef {
  id: BrainGraphNode;
  title: string;
  subtitle: string;
  tag: string;
  x: number;
  y: number;
  w: number;
  h: number;
  accent: string;
}

const NODES: NodeDef[] = [
  {
    id: 'OBSERVE',
    title: 'Observe',
    subtitle: 'UI Tree ≤60',
    tag: 'OBS',
    x: 24,
    y: 44,
    w: 124,
    h: 72,
    accent: '#94A3B8',
  },
  {
    id: 'START_NORMALIZER',
    title: 'Start Normalizer',
    subtitle: 'App Launch',
    tag: '0-TOK',
    x: 184,
    y: 44,
    w: 146,
    h: 72,
    accent: '#34D399',
  },
  {
    id: 'POPUP_GUARD',
    title: 'Pop-up Guard',
    subtitle: 'Local Dismiss',
    tag: '0-TOK',
    x: 366,
    y: 44,
    w: 138,
    h: 72,
    accent: '#34D399',
  },
  {
    id: 'FAST_REPLAY',
    title: 'Fast Replay',
    subtitle: 'Semantic Match',
    tag: '0-TOK',
    x: 540,
    y: 16,
    w: 144,
    h: 60,
    accent: '#34D399',
  },
  {
    id: 'AI_PLAN',
    title: 'AI Plan / Heal',
    subtitle: 'LLM + Room DB',
    tag: 'HEAL',
    x: 540,
    y: 88,
    w: 144,
    h: 60,
    accent: '#FBBF24',
  },
  {
    id: 'VISION_FALLBACK',
    title: 'Vision Fallback',
    subtitle: 'Set-of-Mark [N]',
    tag: 'SoM',
    x: 720,
    y: 44,
    w: 148,
    h: 72,
    accent: '#38BDF8',
  },
  {
    id: 'VERIFY',
    title: 'Verify',
    subtitle: 'UI Diff + Audit',
    tag: 'DIFF',
    x: 904,
    y: 44,
    w: 122,
    h: 72,
    accent: '#38BDF8',
  },
];

const SAFETY_NODE: NodeDef = {
  id: 'SAFETY_GATE',
  title: 'Safety Gate Firewall',
  subtitle: 'Blocklist • Keyword Gate • Human Approval',
  tag: 'GUARD',
  x: 366,
  y: 186,
  w: 318,
  h: 58,
  accent: '#FBBF24',
};

interface EdgeDef {
  from: BrainGraphNode;
  to: BrainGraphNode;
  d: string;
}

const EDGES: EdgeDef[] = [
  { from: 'OBSERVE', to: 'START_NORMALIZER', d: 'M 148 80 L 184 80' },
  { from: 'START_NORMALIZER', to: 'POPUP_GUARD', d: 'M 330 80 L 366 80' },
  { from: 'POPUP_GUARD', to: 'FAST_REPLAY', d: 'M 504 68 C 522 68, 522 46, 540 46' },
  { from: 'POPUP_GUARD', to: 'AI_PLAN', d: 'M 504 92 C 522 92, 522 118, 540 118' },
  { from: 'FAST_REPLAY', to: 'VISION_FALLBACK', d: 'M 684 46 C 702 46, 702 68, 720 68' },
  { from: 'AI_PLAN', to: 'VISION_FALLBACK', d: 'M 684 118 C 702 118, 702 92, 720 92' },
  { from: 'VISION_FALLBACK', to: 'VERIFY', d: 'M 868 80 L 904 80' },
  { from: 'POPUP_GUARD', to: 'SAFETY_GATE', d: 'M 435 116 L 435 186' },
  { from: 'AI_PLAN', to: 'SAFETY_GATE', d: 'M 612 148 L 612 186' },
  { from: 'SAFETY_GATE', to: 'VERIFY', d: 'M 684 215 L 965 215 L 965 116' },
];

export const BrainGraph: React.FC<BrainGraphProps> = ({
  activeNode,
  visitedNodes,
  hitCounts,
  phase,
  status,
  lastActionSummary,
}) => {
  const isRunning = status === 'RUNNING' || status === 'WAITING_CONFIRMATION';

  const renderNode = (node: NodeDef) => {
    const isActive = activeNode === node.id;
    const isVisited = visitedNodes.includes(node.id);
    const hits = hitCounts[node.id] ?? 0;

    const strokeColor = isActive
      ? node.accent
      : isVisited
        ? 'rgba(56, 189, 248, 0.36)'
        : '#1F2633';
    const fillColor = isActive
      ? '#161D2A'
      : isVisited
        ? '#121620'
        : '#0E1117';

    return (
      <g key={node.id}>
        {isActive && (
          <rect
            x={node.x - 4}
            y={node.y - 4}
            width={node.w + 8}
            height={node.h + 8}
            rx={14}
            fill="none"
            stroke={node.accent}
            strokeWidth={1.5}
            opacity={0.45}
            className="animate-node-ring"
          />
        )}
        <rect
          x={node.x}
          y={node.y}
          width={node.w}
          height={node.h}
          rx={11}
          fill={fillColor}
          stroke={strokeColor}
          strokeWidth={isActive ? 1.75 : 1}
        />

        {/* Top Accent Dot & Tag */}
        <circle
          cx={node.x + 14}
          cy={node.y + 17}
          r={3.5}
          fill={isActive || isVisited ? node.accent : '#334155'}
        />
        <text
          x={node.x + 24}
          y={node.y + 20.5}
          fill={isActive ? node.accent : '#64748B'}
          fontSize="9.5"
          fontWeight="700"
          fontFamily="JetBrains Mono, monospace"
        >
          {node.tag}
        </text>

        {hits > 0 && (
          <g>
            <rect
              x={node.x + node.w - 34}
              y={node.y + 8}
              width={26}
              height={16}
              rx={8}
              fill={isActive ? 'rgba(56, 189, 248, 0.18)' : '#171C26'}
              stroke={isActive ? node.accent : '#283244'}
              strokeWidth={0.8}
            />
            <text
              x={node.x + node.w - 21}
              y={node.y + 19}
              textAnchor="middle"
              fill={isActive ? '#F8FAFC' : '#94A3B8'}
              fontSize="9.5"
              fontWeight="600"
              fontFamily="JetBrains Mono, monospace"
            >
              {hits}x
            </text>
          </g>
        )}

        <text
          x={node.x + 12}
          y={node.y + (node.h > 64 ? 42 : 38)}
          fill={isActive ? '#F8FAFC' : isVisited ? '#E2E8F0' : '#94A3B8'}
          fontSize="12"
          fontWeight="700"
          fontFamily="Inter, sans-serif"
        >
          {node.title}
        </text>
        <text
          x={node.x + 12}
          y={node.y + (node.h > 64 ? 58 : 51)}
          fill="#64748B"
          fontSize="10"
          fontFamily="Inter, sans-serif"
        >
          {node.subtitle}
        </text>
      </g>
    );
  };

  return (
    <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.4)]">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#38BDF8]">
            <Cpu className="h-4 w-4" />
          </div>
          <div>
            <h2 className="text-sm font-semibold tracking-tight text-slate-100">
              Live AI Brain Graph
            </h2>
            <p className="text-xs text-slate-400">
              Hybrid 0-Token Reliability → Self-Healing → Multimodal Vision SoM Pipeline
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <span className="inline-flex items-center gap-1.5 rounded-full border border-[#243044] bg-[#0B0E14] px-2.5 py-1 font-mono text-[11px] font-semibold text-[#38BDF8]">
            <span
              className={`h-2 w-2 rounded-full ${
                status === 'WAITING_CONFIRMATION'
                  ? 'bg-amber-400 animate-pulse'
                  : isRunning
                    ? 'bg-[#38BDF8] animate-pulse'
                    : status === 'COMPLETED'
                      ? 'bg-emerald-400'
                      : 'bg-slate-500'
              }`}
            />
            {phase}
          </span>
        </div>
      </div>

      <div className="overflow-x-auto rounded-xl border border-[#1B2230] bg-[#0A0D13] p-2">
        <svg
          viewBox="0 0 1050 274"
          className="h-auto w-full min-w-[760px]"
          role="img"
          aria-label="DroidPilot Live AI Brain Graph"
        >
          <defs>
            <marker
              id="dp-arrow-idle"
              viewBox="0 0 8 8"
              refX="7"
              refY="4"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 7 4 L 0 7 z" fill="#2A3548" />
            </marker>
            <marker
              id="dp-arrow-active"
              viewBox="0 0 8 8"
              refX="7"
              refY="4"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 7 4 L 0 7 z" fill="#38BDF8" />
            </marker>
          </defs>

          {/* Subtle lane dividers */}
          <text
            x="24"
            y="22"
            fill="#475569"
            fontSize="9.5"
            fontWeight="600"
            fontFamily="JetBrains Mono, monospace"
          >
            EXECUTION PIPELINE
          </text>
          <text
            x="525"
            y="262"
            textAnchor="middle"
            fill="#D97706"
            fontSize="9.5"
            fontWeight="700"
            fontFamily="JetBrains Mono, monospace"
          >
            NON-BYPASSABLE DETERMINISTIC SAFETY FIREWALL
          </text>

          {EDGES.map((edge, idx) => {
            const isActiveEdge =
              edge.to === activeNode ||
              (edge.from === activeNode && isRunning);
            const isTraversed =
              visitedNodes.includes(edge.from) && visitedNodes.includes(edge.to);
            return (
              <g key={idx}>
                <path
                  d={edge.d}
                  fill="none"
                  stroke={
                    isActiveEdge
                      ? '#38BDF8'
                      : isTraversed
                        ? 'rgba(56, 189, 248, 0.32)'
                        : '#232C3D'
                  }
                  strokeWidth={isActiveEdge ? 2 : 1.3}
                  markerEnd={isActiveEdge ? 'url(#dp-arrow-active)' : 'url(#dp-arrow-idle)'}
                />
                {isActiveEdge && (
                  <path
                    d={edge.d}
                    fill="none"
                    stroke="#BAE6FD"
                    strokeWidth={2}
                    strokeDasharray="6 10"
                    className="animate-signal-flow"
                  />
                )}
              </g>
            );
          })}

          {NODES.map(renderNode)}
          {renderNode(SAFETY_NODE)}
        </svg>
      </div>

      <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#1B2230] bg-[#0B0E14] px-3 py-2">
        <div className="flex min-w-0 items-center gap-2 text-xs">
          <ShieldAlert className="h-3.5 w-3.5 shrink-0 text-[#38BDF8]" />
          <span className="truncate font-mono text-slate-200">{lastActionSummary}</span>
        </div>
        <div className="flex items-center gap-3 font-mono text-[10.5px] text-slate-400">
          <span className="flex items-center gap-1">
            <span className="h-2 w-2 rounded-full bg-emerald-400" /> 0-Token
          </span>
          <span className="flex items-center gap-1">
            <span className="h-2 w-2 rounded-full bg-amber-400" /> AI Healed / Safety
          </span>
          <span className="flex items-center gap-1">
            <span className="h-2 w-2 rounded-full bg-[#38BDF8]" /> Vision SoM
          </span>
        </div>
      </div>
    </section>
  );
};
