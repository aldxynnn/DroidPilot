import React, { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import {
  AlertCircle,
  Check,
  Code2,
  Copy,
  Download,
  Pencil,
  QrCode,
  ShieldAlert,
  UploadCloud,
  Zap,
} from 'lucide-react';
import { PRESET_SKILLS } from '../data/presetSkills';
import type { PresetSkillEntry, SkillJsonDocument } from '../types/missionControl';

interface SkillHubProps {
  isConnected: boolean;
  onImportToAndroid: (skillJson: string, skillName: string) => void;
  onEditInBuilder?: (doc: SkillJsonDocument) => void;
  onNotify: (msg: string) => void;
}

export const SkillHub: React.FC<SkillHubProps> = ({
  isConnected,
  onImportToAndroid,
  onEditInBuilder,
  onNotify,
}) => {
  const [selectedId, setSelectedId] = useState<string>(PRESET_SKILLS[0].id);
  const [copied, setCopied] = useState(false);
  const [qrState, setQrState] = useState<
    | { status: 'loading' }
    | { status: 'ready'; dataUrl: string }
    | { status: 'error'; message: string }
  >({ status: 'loading' });
  const [showRawJson, setShowRawJson] = useState(false);

  const selected: PresetSkillEntry = useMemo(
    () => PRESET_SKILLS.find((s) => s.id === selectedId) ?? PRESET_SKILLS[0],
    [selectedId],
  );

  const formattedJson = useMemo(
    () => JSON.stringify(selected.document, null, 2),
    [selected],
  );

  const compactJson = useMemo(
    () => JSON.stringify(selected.document),
    [selected],
  );

  useEffect(() => {
    let active = true;
    setQrState({ status: 'loading' });
    QRCode.toDataURL(compactJson, {
      errorCorrectionLevel: 'L',
      margin: 2,
      width: 240,
      color: {
        dark: '#E2E8F0',
        light: '#0B0E14',
      },
    })
      .then((url) => {
        if (active) setQrState({ status: 'ready', dataUrl: url });
      })
      .catch((err) => {
        if (!active) return;
        const message =
          err instanceof Error && err.message.toLowerCase().includes('big')
            ? 'JSON exceeds QR capacity. Use Copy JSON, Export, or Push to Android.'
            : 'Unable to generate QR code. Use Copy JSON, Export, or Push to Android.';
        setQrState({ status: 'error', message });
      });

    return () => {
      active = false;
    };
  }, [compactJson]);

  const handleCopyJson = async () => {
    try {
      await navigator.clipboard.writeText(formattedJson);
      setCopied(true);
      onNotify(`Copied '${selected.document.name}' JSON to clipboard.`);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      onNotify('Clipboard access blocked by browser.');
    }
  };

  const handleDownloadJson = () => {
    const blob = new Blob([formattedJson], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `${selected.id}.droidpilot.json`;
    link.click();
    URL.revokeObjectURL(url);
    onNotify(`Downloaded ${selected.id}.droidpilot.json`);
  };

  return (
    <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
      {/* Left Catalog */}
      <div className="space-y-2.5 lg:col-span-5">
        <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
          <div className="mb-3 flex items-center justify-between">
            <div>
              <h2 className="text-sm font-semibold text-slate-100">
                Portable Semantic Skill Catalog
              </h2>
              <p className="text-xs text-slate-400">
                Schema v1 JSON compatible with DroidPilot Android Skills tab
              </p>
            </div>
            <span className="rounded-full border border-[#1F2633] bg-[#0B0E14] px-2.5 py-0.5 font-mono text-[11px] text-[#38BDF8]">
              {PRESET_SKILLS.length} Presets
            </span>
          </div>

          <div className="space-y-2">
            {PRESET_SKILLS.map((skill) => {
              const isSelected = skill.id === selected.id;
              return (
                <button
                  key={skill.id}
                  type="button"
                  onClick={() => setSelectedId(skill.id)}
                  className={`w-full rounded-xl border p-3.5 text-left transition-all ${
                    isSelected
                      ? 'border-[#38BDF8] bg-[#142333]/80 shadow-[0_0_20px_rgba(56,189,248,0.1)]'
                      : 'border-[#1E2634] bg-[#0B0E14] hover:border-[#2E3B52]'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <h3 className="text-xs font-bold text-slate-100">{skill.document.name}</h3>
                    <span className="shrink-0 rounded-full border border-emerald-400/35 bg-emerald-500/15 px-2 py-0.5 font-mono text-[10px] font-semibold text-emerald-300">
                      {skill.badge}
                    </span>
                  </div>
                  <p className="mt-1 line-clamp-2 text-[11.5px] leading-relaxed text-slate-400">
                    {skill.document.description}
                  </p>
                  <div className="mt-2.5 flex flex-wrap items-center gap-1.5 font-mono text-[10.5px]">
                    <span className="rounded bg-[#161B26] px-2 py-0.5 text-slate-300">
                      {skill.document.steps.length} steps
                    </span>
                    <span className="rounded bg-[#161B26] px-2 py-0.5 text-[#7DD3FC]">
                      {skill.estimatedTokens}
                    </span>
                    {skill.parameters.map((param) => (
                      <span
                        key={param}
                        className="rounded border border-[#38BDF8]/35 bg-[#38BDF8]/10 px-2 py-0.5 text-[#38BDF8]"
                      >
                        {`{{${param}}}`}
                      </span>
                    ))}
                  </div>
                </button>
              );
            })}
          </div>
        </div>
      </div>

      {/* Right Preview + QR Share */}
      <div className="space-y-4 lg:col-span-7">
        <div className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4">
          <div className="flex flex-wrap items-start justify-between gap-3 border-b border-[#1E2634] pb-3.5">
            <div>
              <div className="flex items-center gap-2">
                <Zap className="h-4 w-4 text-[#38BDF8]" />
                <h2 className="text-base font-bold text-slate-100">{selected.document.name}</h2>
              </div>
              <p className="mt-1 font-mono text-xs text-slate-400">
                targetPackage: {selected.document.targetPackage}
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {onEditInBuilder && (
                <button
                  type="button"
                  onClick={() => onEditInBuilder(selected.document)}
                  className="inline-flex items-center gap-1.5 rounded-xl border border-[#38BDF8]/40 bg-[#142333] px-3 py-1.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#193046]"
                >
                  <Pencil className="h-3.5 w-3.5" />
                  <span>Edit in Builder</span>
                </button>
              )}

              <button
                type="button"
                onClick={handleCopyJson}
                className="inline-flex items-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-1.5 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/50"
              >
                {copied ? (
                  <Check className="h-3.5 w-3.5 text-emerald-400" />
                ) : (
                  <Copy className="h-3.5 w-3.5" />
                )}
                <span>{copied ? 'Copied' : 'Copy JSON'}</span>
              </button>

              <button
                type="button"
                onClick={handleDownloadJson}
                className="inline-flex items-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-1.5 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/50"
              >
                <Download className="h-3.5 w-3.5" />
                <span>Export</span>
              </button>

              <button
                type="button"
                onClick={() => onImportToAndroid(compactJson, selected.document.name)}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[#38BDF8] px-3 py-1.5 text-xs font-bold text-[#042F49] transition-colors hover:bg-[#7DD3FC]"
              >
                <UploadCloud className="h-3.5 w-3.5" />
                <span>{isConnected ? 'Push to Android' : 'Send via Bridge'}</span>
              </button>
            </div>
          </div>

          <div className="mt-4 grid grid-cols-1 gap-4 md:grid-cols-12">
            {/* Step Breakdown */}
            <div className="space-y-2 md:col-span-7">
              <div className="flex items-center justify-between">
                <span className="font-mono text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                  Recorded Semantic Steps ({selected.document.steps.length})
                </span>
                <button
                  type="button"
                  onClick={() => setShowRawJson((v) => !v)}
                  className="inline-flex items-center gap-1 font-mono text-[11px] font-semibold text-[#38BDF8] hover:underline"
                >
                  <Code2 className="h-3.5 w-3.5" />
                  <span>{showRawJson ? 'Step Cards' : 'Raw JSON'}</span>
                </button>
              </div>

              {showRawJson ? (
                <pre className="max-h-[290px] overflow-auto rounded-xl border border-[#1E2634] bg-[#080A0F] p-3 font-mono text-[11px] leading-relaxed text-slate-300">
                  {formattedJson}
                </pre>
              ) : (
                <div className="space-y-2">
                  {selected.document.steps.map((step) => (
                    <div
                      key={step.orderIndex}
                      className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-2.5"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <span className="flex h-5 w-5 items-center justify-center rounded-md bg-[#161D2A] font-mono text-[10.5px] font-bold text-[#38BDF8]">
                            {step.orderIndex + 1}
                          </span>
                          <span className="font-mono text-xs font-bold text-slate-100">
                            {step.actionType}
                          </span>
                        </div>
                        {step.isSensitive && (
                          <span className="inline-flex items-center gap-1 rounded border border-amber-400/45 bg-amber-500/15 px-1.5 py-0.5 font-mono text-[10px] font-bold text-amber-300">
                            <ShieldAlert className="h-3 w-3" />
                            SAFETY GATE
                          </span>
                        )}
                      </div>

                      <div className="mt-1.5 space-y-0.5 font-mono text-[11px] text-slate-400">
                        {step.selector.text && (
                          <div>
                            text: <span className="text-slate-200">&quot;{step.selector.text}&quot;</span>
                          </div>
                        )}
                        {step.selector.resourceId && (
                          <div className="truncate">
                            id: <span className="text-slate-300">{step.selector.resourceId}</span>
                          </div>
                        )}
                        {step.inputText && (
                          <div>
                            input: <span className="text-[#7DD3FC]">{step.inputText}</span>
                          </div>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* Live QR Generator */}
            <div className="flex flex-col items-center justify-between rounded-xl border border-[#1E2634] bg-[#0A0D13] p-4 md:col-span-5">
              <div className="flex w-full items-center justify-between">
                <span className="inline-flex items-center gap-1.5 font-mono text-[11px] font-bold text-slate-200">
                  <QrCode className="h-3.5 w-3.5 text-[#38BDF8]" />
                  QR Skill Share
                </span>
                <span className="font-mono text-[10px] text-slate-500">
                  {compactJson.length} B
                </span>
              </div>

              <div className="my-3 flex items-center justify-center rounded-xl border border-[#38BDF8]/30 bg-[#0B0E14] p-2.5 shadow-[0_0_24px_rgba(56,189,248,0.1)]">
                {qrState.status === 'ready' ? (
                  <img
                    src={qrState.dataUrl}
                    alt={`QR code for ${selected.document.name}`}
                    className="h-44 w-44 rounded-lg"
                  />
                ) : qrState.status === 'error' ? (
                  <div className="flex h-44 w-44 flex-col items-center justify-center gap-2 px-3 text-center">
                    <AlertCircle className="h-5 w-5 text-amber-400" />
                    <span className="font-mono text-[11px] font-bold text-amber-300">
                      QR Unavailable
                    </span>
                    <span className="text-[10.5px] leading-snug text-slate-400">
                      {qrState.message}
                    </span>
                  </div>
                ) : (
                  <div className="flex h-44 w-44 items-center justify-center font-mono text-xs text-slate-500">
                    Generating QR...
                  </div>
                )}
              </div>

              <p className="text-center text-[11px] leading-relaxed text-slate-400">
                Click <strong className="text-slate-200">Copy JSON</strong> (or decode this QR on your phone) then paste into Android <strong className="text-slate-200">Skills → Import JSON</strong>, or push directly over the ADB bridge. Every step remains protected by SafetyGuard.
              </p>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
