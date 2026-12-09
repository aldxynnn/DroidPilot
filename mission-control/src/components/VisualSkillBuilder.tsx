import React, { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import {
  AlertCircle,
  ArrowDown,
  ArrowUp,
  Check,
  CheckCircle2,
  Copy,
  Download,
  GripVertical,
  MousePointerClick,
  Plus,
  QrCode,
  ShieldAlert,
  Smartphone,
  Sparkles,
  Trash2,
  Type,
  UploadCloud,
  ChevronsUpDown,
} from 'lucide-react';
import type { SkillJsonDocument, SkillStepJsonItem } from '../types/missionControl';

interface VisualSkillBuilderProps {
  initialDocument?: SkillJsonDocument | null;
  isConnected: boolean;
  onImportToAndroid: (skillJson: string, skillName: string) => void;
  onNotify: (message: string) => void;
}

type BuilderStepPaletteKind = 'OPEN_APP' | 'CLICK' | 'TYPE' | 'SCROLL' | 'SAFETY_GATE';

interface BuilderStep extends SkillStepJsonItem {
  localId: string;
  uiKind: BuilderStepPaletteKind;
}

interface ValidationResult {
  valid: boolean;
  errors: string[];
  variables: string[];
}

const VARIABLE_PLACEHOLDER_REGEX = /\{\{\s*([a-zA-Z0-9_]+)\s*\}\}/g;
const UNCLOSED_BRACE_REGEX = /(\{\{(?![^}]*\}\}))|((?<!\{\{[^{]*)\}\})/;

const QUICK_VARIABLES = ['produk', 'warna', 'query', 'kota', 'penerima', 'voucher'];

const DEFAULT_STUDIO_DOCUMENT: SkillJsonDocument = {
  schemaVersion: 1,
  name: 'Cari & Bandingkan {{produk}} ({{warna}})',
  description:
    'Visual Studio v3.0 Skill: launches Tokopedia, searches {{produk}}, filters {{warna}}, scrolls comparison list, and enforces a mandatory Safety Gate before payment.',
  targetPackage: 'com.tokopedia.tkpd',
  steps: [
    {
      orderIndex: 0,
      actionType: 'OPEN_APP',
      selector: { packageName: 'com.tokopedia.tkpd' },
      inputText: 'com.tokopedia.tkpd',
      parameterKey: null,
      isSensitive: false,
    },
    {
      orderIndex: 1,
      actionType: 'CLICK',
      selector: {
        packageName: 'com.tokopedia.tkpd',
        resourceId: 'com.tokopedia.tkpd:id/et_search',
        text: 'Cari di Tokopedia',
        contentDescription: 'Search bar',
        className: 'android.widget.EditText',
        boundsRatio: [0.06, 0.06, 0.84, 0.12],
      },
      inputText: null,
      parameterKey: null,
      isSensitive: false,
    },
    {
      orderIndex: 2,
      actionType: 'TYPE',
      selector: {
        packageName: 'com.tokopedia.tkpd',
        resourceId: 'com.tokopedia.tkpd:id/searchTextView',
        text: 'Cari di Tokopedia',
        contentDescription: 'Search query input',
        className: 'android.widget.EditText',
        boundsRatio: [0.08, 0.06, 0.88, 0.12],
      },
      inputText: '{{produk}} {{warna}}',
      parameterKey: 'produk',
      isSensitive: false,
    },
    {
      orderIndex: 3,
      actionType: 'SCROLL_DOWN',
      selector: { packageName: 'com.tokopedia.tkpd' },
      inputText: null,
      parameterKey: null,
      isSensitive: false,
    },
    {
      orderIndex: 4,
      actionType: 'ASK_CONFIRMATION',
      selector: {
        packageName: 'com.tokopedia.tkpd',
        text: 'Bayar Sekarang',
        contentDescription: 'Checkout payment button',
        className: 'android.widget.Button',
        boundsRatio: [0.08, 0.85, 0.92, 0.93],
      },
      inputText: 'Konfirmasi checkout produk {{produk}} ({{warna}}) sebelum pembayaran.',
      parameterKey: null,
      isSensitive: true,
    },
  ],
};

const VALID_ANDROID_ACTIONS = new Set([
  'OPEN_APP',
  'CLICK',
  'TYPE',
  'SCROLL_DOWN',
  'SCROLL_UP',
  'BACK',
  'HOME',
  'WAIT',
  'ASK_CONFIRMATION',
]);

function inferUiKind(step: SkillStepJsonItem): BuilderStepPaletteKind {
  if (step.actionType === 'ASK_CONFIRMATION' || step.isSensitive) return 'SAFETY_GATE';
  if (step.actionType === 'OPEN_APP') return 'OPEN_APP';
  if (step.actionType === 'TYPE') return 'TYPE';
  if (step.actionType === 'SCROLL_DOWN' || step.actionType === 'SCROLL_UP') return 'SCROLL';
  return 'CLICK';
}

function hydrateSteps(doc: SkillJsonDocument): BuilderStep[] {
  return doc.steps.map((step, idx) => ({
    ...step,
    orderIndex: idx,
    selector: { ...step.selector },
    localId: `step-${idx}-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    uiKind: inferUiKind(step),
  }));
}

function extractVariables(text?: string | null): string[] {
  if (!text) return [];
  const found: string[] = [];
  let match: RegExpExecArray | null;
  VARIABLE_PLACEHOLDER_REGEX.lastIndex = 0;
  while ((match = VARIABLE_PLACEHOLDER_REGEX.exec(text)) !== null) {
    const key = match[1].trim();
    if (key && !found.includes(key)) {
      found.push(key);
    }
  }
  return found;
}

function validateSkillDocument(doc: SkillJsonDocument): ValidationResult {
  const errors: string[] = [];
  const varSet = new Set<string>();

  if (doc.schemaVersion !== 1) {
    errors.push('schemaVersion must equal 1 for Android SkillJsonCodec compatibility.');
  }
  if (!doc.name.trim()) {
    errors.push('Skill name is required.');
  }
  if (!doc.targetPackage.trim() || !doc.targetPackage.includes('.')) {
    errors.push('targetPackage must be a valid Android package (e.g. com.android.settings).');
  }
  if (doc.steps.length === 0) {
    errors.push('At least 1 step is required.');
  }

  extractVariables(doc.name).forEach((v) => varSet.add(v));

  doc.steps.forEach((step, idx) => {
    const num = idx + 1;
    if (!VALID_ANDROID_ACTIONS.has(step.actionType)) {
      errors.push(`Step #${num}: unsupported Android actionType "${step.actionType}".`);
    }
    if (step.actionType === 'OPEN_APP' && !step.inputText?.trim()) {
      errors.push(`Step #${num} (OPEN_APP): target package inputText is required.`);
    }
    if (step.actionType === 'TYPE') {
      const txt = step.inputText ?? '';
      if (!txt.trim()) {
        errors.push(`Step #${num} (TYPE): inputText or {{variable}} is required.`);
      }
      if (UNCLOSED_BRACE_REGEX.test(txt)) {
        errors.push(`Step #${num} (TYPE): malformed {{var}} placeholder syntax.`);
      }
      extractVariables(txt).forEach((v) => varSet.add(v));
    }
    if (step.actionType === 'CLICK') {
      const sel = step.selector;
      if (!sel.text?.trim() && !sel.resourceId?.trim() && !sel.contentDescription?.trim()) {
        errors.push(`Step #${num} (CLICK): set at least one selector (text, resourceId, or description).`);
      }
    }
    if (step.actionType === 'ASK_CONFIRMATION' && !step.isSensitive) {
      errors.push(`Step #${num} (SAFETY_GATE): isSensitive must be true.`);
    }
    if (step.inputText) {
      extractVariables(step.inputText).forEach((v) => varSet.add(v));
    }
  });

  return {
    valid: errors.length === 0,
    errors,
    variables: Array.from(varSet),
  };
}

export const VisualSkillBuilder: React.FC<VisualSkillBuilderProps> = ({
  initialDocument,
  isConnected,
  onImportToAndroid,
  onNotify,
}) => {
  const [name, setName] = useState(
    initialDocument?.name ?? DEFAULT_STUDIO_DOCUMENT.name,
  );
  const [description, setDescription] = useState(
    initialDocument?.description ?? DEFAULT_STUDIO_DOCUMENT.description,
  );
  const [targetPackage, setTargetPackage] = useState(
    initialDocument?.targetPackage ?? DEFAULT_STUDIO_DOCUMENT.targetPackage,
  );
  const [steps, setSteps] = useState<BuilderStep[]>(() =>
    hydrateSteps(initialDocument ?? DEFAULT_STUDIO_DOCUMENT),
  );
  const [dragIndex, setDragIndex] = useState<number | null>(null);
  const [qrState, setQrState] = useState<
    | { status: 'loading' }
    | { status: 'ready'; dataUrl: string }
    | { status: 'error'; message: string }
  >({ status: 'loading' });
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (!initialDocument) return;
    setName(initialDocument.name);
    setDescription(initialDocument.description);
    setTargetPackage(initialDocument.targetPackage);
    setSteps(hydrateSteps(initialDocument));
  }, [initialDocument]);

  const compiledDocument = useMemo<SkillJsonDocument>(() => {
    return {
      schemaVersion: 1,
      name: name.trim(),
      description: description.trim(),
      targetPackage: targetPackage.trim(),
      steps: steps.map((step, idx) => {
        const detectedVars = extractVariables(step.inputText);
        return {
          orderIndex: idx,
          actionType: step.actionType,
          selector: {
            packageName: step.selector.packageName?.trim() || targetPackage.trim(),
            ...(step.selector.resourceId?.trim()
              ? { resourceId: step.selector.resourceId.trim() }
              : {}),
            ...(step.selector.text?.trim() ? { text: step.selector.text.trim() } : {}),
            ...(step.selector.contentDescription?.trim()
              ? { contentDescription: step.selector.contentDescription.trim() }
              : {}),
            ...(step.selector.className?.trim()
              ? { className: step.selector.className.trim() }
              : {}),
            ...(step.selector.boundsRatio && step.selector.boundsRatio.length === 4
              ? { boundsRatio: step.selector.boundsRatio }
              : {}),
          },
          inputText: step.inputText?.trim() ? step.inputText : null,
          parameterKey:
            step.actionType === 'TYPE'
              ? detectedVars[0] ?? step.parameterKey ?? null
              : null,
          isSensitive: step.isSensitive || step.actionType === 'ASK_CONFIRMATION',
        };
      }),
    };
  }, [description, name, steps, targetPackage]);

  const validation = useMemo(
    () => validateSkillDocument(compiledDocument),
    [compiledDocument],
  );

  const formattedJson = useMemo(
    () => JSON.stringify(compiledDocument, null, 2),
    [compiledDocument],
  );
  const compactJson = useMemo(
    () => JSON.stringify(compiledDocument),
    [compiledDocument],
  );

  useEffect(() => {
    let active = true;
    setQrState({ status: 'loading' });
    QRCode.toDataURL(compactJson, {
      errorCorrectionLevel: 'L',
      margin: 2,
      width: 224,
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
            ? 'JSON payload exceeds QR capacity. Use Copy, Export, or Push to Android Bridge.'
            : 'Unable to render QR code for this payload. Use Copy, Export, or Push to Android Bridge.';
        setQrState({ status: 'error', message });
      });
    return () => {
      active = false;
    };
  }, [compactJson]);

  const addStep = (kind: BuilderStepPaletteKind) => {
    const pkg = targetPackage.trim() || 'com.android.settings';
    const localId = `step-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
    let nextStep: BuilderStep;
    switch (kind) {
      case 'OPEN_APP':
        nextStep = {
          localId,
          uiKind: 'OPEN_APP',
          orderIndex: steps.length,
          actionType: 'OPEN_APP',
          selector: { packageName: pkg },
          inputText: pkg,
          parameterKey: null,
          isSensitive: false,
        };
        break;
      case 'CLICK':
        nextStep = {
          localId,
          uiKind: 'CLICK',
          orderIndex: steps.length,
          actionType: 'CLICK',
          selector: {
            packageName: pkg,
            text: 'Target Button',
            resourceId: '',
            contentDescription: '',
          },
          inputText: null,
          parameterKey: null,
          isSensitive: false,
        };
        break;
      case 'TYPE':
        nextStep = {
          localId,
          uiKind: 'TYPE',
          orderIndex: steps.length,
          actionType: 'TYPE',
          selector: {
            packageName: pkg,
            text: 'Search Input',
            className: 'android.widget.EditText',
          },
          inputText: '{{query}}',
          parameterKey: 'query',
          isSensitive: false,
        };
        break;
      case 'SCROLL':
        nextStep = {
          localId,
          uiKind: 'SCROLL',
          orderIndex: steps.length,
          actionType: 'SCROLL_DOWN',
          selector: { packageName: pkg },
          inputText: null,
          parameterKey: null,
          isSensitive: false,
        };
        break;
      case 'SAFETY_GATE':
        nextStep = {
          localId,
          uiKind: 'SAFETY_GATE',
          orderIndex: steps.length,
          actionType: 'ASK_CONFIRMATION',
          selector: {
            packageName: pkg,
            text: 'Bayar / Konfirmasi',
            contentDescription: 'Sensitive safety checkpoint',
          },
          inputText: 'Minta persetujuan pengguna sebelum mengeksekusi langkah sensitif.',
          parameterKey: null,
          isSensitive: true,
        };
        break;
    }
    setSteps((prev) => [...prev, nextStep]);
  };

  const updateStep = (localId: string, updater: (step: BuilderStep) => BuilderStep) => {
    setSteps((prev) => prev.map((s) => (s.localId === localId ? updater(s) : s)));
  };

  const removeStep = (localId: string) => {
    setSteps((prev) => prev.filter((s) => s.localId !== localId));
  };

  const moveStep = (index: number, delta: -1 | 1) => {
    setSteps((prev) => {
      const target = index + delta;
      if (target < 0 || target >= prev.length) return prev;
      const copy = [...prev];
      const [moved] = copy.splice(index, 1);
      copy.splice(target, 0, moved);
      return copy;
    });
  };

  const handleDropStep = (targetIndex: number) => {
    if (dragIndex === null || dragIndex === targetIndex) {
      setDragIndex(null);
      return;
    }
    setSteps((prev) => {
      const copy = [...prev];
      const [moved] = copy.splice(dragIndex, 1);
      copy.splice(targetIndex, 0, moved);
      return copy;
    });
    setDragIndex(null);
  };

  const handleCopyJson = async () => {
    try {
      await navigator.clipboard.writeText(formattedJson);
      setCopied(true);
      onNotify(`Copied '${compiledDocument.name || 'Skill'}' JSON to clipboard.`);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      onNotify('Clipboard access blocked by browser.');
    }
  };

  const handleExportJson = () => {
    const slug = (compiledDocument.name || 'custom-skill')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-|-$/g, '');
    const blob = new Blob([formattedJson], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `${slug || 'droidpilot-skill'}.droidpilot.json`;
    link.click();
    URL.revokeObjectURL(url);
    onNotify(`Exported ${slug || 'droidpilot-skill'}.droidpilot.json`);
  };

  const handleResetDefault = () => {
    setName(DEFAULT_STUDIO_DOCUMENT.name);
    setDescription(DEFAULT_STUDIO_DOCUMENT.description);
    setTargetPackage(DEFAULT_STUDIO_DOCUMENT.targetPackage);
    setSteps(hydrateSteps(DEFAULT_STUDIO_DOCUMENT));
    onNotify('Loaded True Jarvis E-Commerce Skill template.');
  };

  const paletteButtons: Array<{
    kind: BuilderStepPaletteKind;
    label: string;
    icon: React.ReactNode;
    accent: string;
  }> = [
    {
      kind: 'OPEN_APP',
      label: 'OPEN_APP',
      icon: <Smartphone className="h-3.5 w-3.5" />,
      accent: 'hover:border-emerald-400/50 hover:text-emerald-300',
    },
    {
      kind: 'CLICK',
      label: 'CLICK',
      icon: <MousePointerClick className="h-3.5 w-3.5" />,
      accent: 'hover:border-[#38BDF8]/50 hover:text-[#7DD3FC]',
    },
    {
      kind: 'TYPE',
      label: 'TYPE {{var}}',
      icon: <Type className="h-3.5 w-3.5" />,
      accent: 'hover:border-[#38BDF8]/50 hover:text-[#7DD3FC]',
    },
    {
      kind: 'SCROLL',
      label: 'SCROLL',
      icon: <ChevronsUpDown className="h-3.5 w-3.5" />,
      accent: 'hover:border-slate-400/50 hover:text-slate-100',
    },
    {
      kind: 'SAFETY_GATE',
      label: 'SAFETY_GATE',
      icon: <ShieldAlert className="h-3.5 w-3.5" />,
      accent: 'hover:border-amber-400/60 hover:text-amber-300',
    },
  ];

  return (
    <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
      {/* Left Editor Canvas */}
      <div className="space-y-4 lg:col-span-7">
        {/* Skill Metadata */}
        <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2.5">
              <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-[#38BDF8]/35 bg-[#38BDF8]/10 text-[#38BDF8]">
                <Sparkles className="h-4 w-4" />
              </div>
              <div>
                <h2 className="text-sm font-semibold text-slate-100">
                  Visual Skill Builder Studio
                </h2>
                <p className="text-xs text-slate-400">
                  Build, reorder, validate &amp; push 0-Token Semantic Skills with {'{{var}}'} parameters
                </p>
              </div>
            </div>

            <button
              type="button"
              onClick={handleResetDefault}
              className="rounded-lg border border-[#243044] bg-[#0B0E14] px-2.5 py-1.5 font-mono text-[11px] font-semibold text-slate-300 transition-colors hover:border-[#38BDF8]/45 hover:text-[#7DD3FC]"
            >
              Load Studio Preset
            </button>
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div>
              <label className="mb-1 block font-mono text-[10.5px] font-semibold uppercase tracking-wider text-slate-400">
                Skill Name
              </label>
              <input
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="e.g. Cari {{produk}} di Tokopedia"
                className="w-full rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3 py-2 text-xs font-medium text-slate-100 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
              />
            </div>

            <div>
              <label className="mb-1 block font-mono text-[10.5px] font-semibold uppercase tracking-wider text-slate-400">
                Target Android Package
              </label>
              <input
                type="text"
                value={targetPackage}
                onChange={(e) => setTargetPackage(e.target.value)}
                placeholder="com.tokopedia.tkpd"
                className="w-full rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3 py-2 font-mono text-xs text-slate-100 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
              />
            </div>

            <div className="sm:col-span-2">
              <label className="mb-1 block font-mono text-[10.5px] font-semibold uppercase tracking-wider text-slate-400">
                Description
              </label>
              <input
                type="text"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Describe what this deterministic skill automates..."
                className="w-full rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3 py-2 text-xs text-slate-200 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
              />
            </div>
          </div>

          {/* Step Palette */}
          <div className="mt-4 border-t border-[#1E2634] pt-3.5">
            <div className="mb-2 flex items-center justify-between">
              <span className="font-mono text-[10.5px] font-semibold uppercase tracking-wider text-slate-400">
                Add Step Block
              </span>
              <span className="font-mono text-[10.5px] text-slate-500">
                Drag handles or arrows to reorder
              </span>
            </div>
            <div className="flex flex-wrap gap-2">
              {paletteButtons.map((btn) => (
                <button
                  key={btn.kind}
                  type="button"
                  onClick={() => addStep(btn.kind)}
                  className={`inline-flex items-center gap-1.5 rounded-xl border border-[#232D3F] bg-[#0B0E14] px-3 py-1.5 font-mono text-[11px] font-semibold text-slate-200 transition-colors ${btn.accent}`}
                >
                  <Plus className="h-3 w-3 text-[#38BDF8]" />
                  {btn.icon}
                  <span>{btn.label}</span>
                </button>
              ))}
            </div>
          </div>
        </section>

        {/* Interactive Step Stack */}
        <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
          <div className="mb-3 flex items-center justify-between">
            <span className="font-mono text-[11px] font-bold uppercase tracking-wider text-slate-300">
              Visual Workflow Steps ({steps.length})
            </span>
            {validation.variables.length > 0 && (
              <div className="flex flex-wrap items-center gap-1.5">
                {validation.variables.map((v) => (
                  <span
                    key={v}
                    className="rounded-md border border-[#38BDF8]/40 bg-[#38BDF8]/12 px-2 py-0.5 font-mono text-[10px] font-bold text-[#7DD3FC]"
                  >
                    {`{{${v}}}`}
                  </span>
                ))}
              </div>
            )}
          </div>

          {steps.length === 0 ? (
            <div className="rounded-xl border border-dashed border-[#242D3E] bg-[#0B0E14] px-4 py-8 text-center font-mono text-xs text-slate-500">
              No steps yet — click a block above to build your Skill pipeline.
            </div>
          ) : (
            <div className="space-y-2.5">
              {steps.map((step, index) => {
                const isSafety = step.isSensitive || step.actionType === 'ASK_CONFIRMATION';
                return (
                  <div
                    key={step.localId}
                    draggable
                    onDragStart={() => setDragIndex(index)}
                    onDragOver={(e) => e.preventDefault()}
                    onDrop={() => handleDropStep(index)}
                    onDragEnd={() => setDragIndex(null)}
                    className={`rounded-xl border p-3 transition-all ${
                      dragIndex === index
                        ? 'border-[#38BDF8] bg-[#142333]/60 opacity-75'
                        : isSafety
                          ? 'border-amber-400/45 bg-amber-950/15'
                          : 'border-[#1E2634] bg-[#0B0E14] hover:border-[#2C374D]'
                    }`}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <span
                          className="cursor-grab text-slate-500 hover:text-slate-300"
                          title="Drag to reorder"
                        >
                          <GripVertical className="h-4 w-4" />
                        </span>
                        <span className="flex h-5 w-5 items-center justify-center rounded-md bg-[#161D2A] font-mono text-[10.5px] font-bold text-[#38BDF8]">
                          {index + 1}
                        </span>
                        <span
                          className={`rounded-md border px-2 py-0.5 font-mono text-[10.5px] font-bold ${
                            isSafety
                              ? 'border-amber-400/50 bg-amber-500/15 text-amber-300'
                              : step.actionType === 'OPEN_APP'
                                ? 'border-emerald-400/40 bg-emerald-500/15 text-emerald-300'
                                : 'border-[#38BDF8]/40 bg-[#38BDF8]/12 text-[#7DD3FC]'
                          }`}
                        >
                          {step.actionType === 'ASK_CONFIRMATION' ? 'SAFETY_GATE' : step.actionType}
                        </span>
                        {step.actionType === 'TYPE' &&
                          extractVariables(step.inputText).map((v) => (
                            <span
                              key={v}
                              className="rounded border border-emerald-400/35 bg-emerald-500/10 px-1.5 py-0.5 font-mono text-[9.5px] font-semibold text-emerald-300"
                            >
                              {`{{${v}}}`}
                            </span>
                          ))}
                      </div>

                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          disabled={index === 0}
                          onClick={() => moveStep(index, -1)}
                          aria-label="Move step up"
                          className="rounded-lg border border-[#232D3F] bg-[#141821] p-1 text-slate-300 hover:border-[#38BDF8]/45 disabled:opacity-35"
                        >
                          <ArrowUp className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          disabled={index === steps.length - 1}
                          onClick={() => moveStep(index, 1)}
                          aria-label="Move step down"
                          className="rounded-lg border border-[#232D3F] bg-[#141821] p-1 text-slate-300 hover:border-[#38BDF8]/45 disabled:opacity-35"
                        >
                          <ArrowDown className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={() => removeStep(step.localId)}
                          aria-label="Delete step"
                          className="rounded-lg border border-rose-500/30 bg-rose-500/10 p-1 text-rose-300 hover:bg-rose-500/20"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>

                    {/* Step Fields */}
                    <div className="mt-2.5 grid grid-cols-1 gap-2 sm:grid-cols-2">
                      {step.actionType === 'OPEN_APP' && (
                        <div className="sm:col-span-2">
                          <input
                            type="text"
                            value={step.inputText ?? ''}
                            onChange={(e) =>
                              updateStep(step.localId, (s) => ({
                                ...s,
                                inputText: e.target.value,
                                selector: { ...s.selector, packageName: e.target.value },
                              }))
                            }
                            placeholder="Package name (e.g. com.tokopedia.tkpd)"
                            className="w-full rounded-lg border border-[#222B3B] bg-[#080A0F] px-2.5 py-1.5 font-mono text-xs text-slate-100 focus:border-[#38BDF8] focus:outline-none"
                          />
                        </div>
                      )}

                      {(step.actionType === 'CLICK' ||
                        step.actionType === 'TYPE' ||
                        step.actionType === 'ASK_CONFIRMATION') && (
                        <>
                          <input
                            type="text"
                            value={step.selector.text ?? ''}
                            onChange={(e) =>
                              updateStep(step.localId, (s) => ({
                                ...s,
                                selector: { ...s.selector, text: e.target.value },
                              }))
                            }
                            placeholder="Target UI text (e.g. Bayar Sekarang)"
                            className="w-full rounded-lg border border-[#222B3B] bg-[#080A0F] px-2.5 py-1.5 text-xs text-slate-100 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
                          />
                          <input
                            type="text"
                            value={step.selector.resourceId ?? ''}
                            onChange={(e) =>
                              updateStep(step.localId, (s) => ({
                                ...s,
                                selector: { ...s.selector, resourceId: e.target.value },
                              }))
                            }
                            placeholder="resourceId (optional, e.g. id/btn_buy)"
                            className="w-full rounded-lg border border-[#222B3B] bg-[#080A0F] px-2.5 py-1.5 font-mono text-xs text-slate-200 placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
                          />
                        </>
                      )}

                      {(step.actionType === 'TYPE' || step.actionType === 'ASK_CONFIRMATION') && (
                        <div className="sm:col-span-2 space-y-1.5">
                          <input
                            type="text"
                            value={step.inputText ?? ''}
                            onChange={(e) =>
                              updateStep(step.localId, (s) => ({
                                ...s,
                                inputText: e.target.value,
                              }))
                            }
                            placeholder={
                              step.actionType === 'TYPE'
                                ? 'Text or {{var}} template (e.g. {{produk}} {{warna}})'
                                : 'Safety confirmation prompt for user approval...'
                            }
                            className="w-full rounded-lg border border-[#222B3B] bg-[#080A0F] px-2.5 py-1.5 font-mono text-xs text-[#7DD3FC] placeholder:text-slate-500 focus:border-[#38BDF8] focus:outline-none"
                          />
                          {step.actionType === 'TYPE' && (
                            <div className="flex flex-wrap items-center gap-1">
                              <span className="font-mono text-[10px] text-slate-500">Insert var:</span>
                              {QUICK_VARIABLES.map((v) => (
                                <button
                                  key={v}
                                  type="button"
                                  onClick={() =>
                                    updateStep(step.localId, (s) => ({
                                      ...s,
                                      inputText: `${(s.inputText ?? '').trim()} {{${v}}}`.trim(),
                                    }))
                                  }
                                  className="rounded border border-[#243044] bg-[#141821] px-1.5 py-0.5 font-mono text-[10px] text-slate-300 hover:border-[#38BDF8]/50 hover:text-[#7DD3FC]"
                                >
                                  {`+{{${v}}}`}
                                </button>
                              ))}
                            </div>
                          )}
                        </div>
                      )}

                      {(step.actionType === 'SCROLL_DOWN' || step.actionType === 'SCROLL_UP') && (
                        <div className="flex items-center gap-2 sm:col-span-2">
                          {(['SCROLL_DOWN', 'SCROLL_UP'] as const).map((dir) => (
                            <button
                              key={dir}
                              type="button"
                              onClick={() =>
                                updateStep(step.localId, (s) => ({ ...s, actionType: dir }))
                              }
                              className={`rounded-lg border px-2.5 py-1 font-mono text-[11px] font-semibold ${
                                step.actionType === dir
                                  ? 'border-[#38BDF8]/50 bg-[#142333] text-[#7DD3FC]'
                                  : 'border-[#232D3F] bg-[#080A0F] text-slate-400'
                              }`}
                            >
                              {dir}
                            </button>
                          ))}
                        </div>
                      )}

                      {step.actionType === 'CLICK' && (
                        <label className="flex cursor-pointer items-center gap-2 text-[11px] text-slate-300 sm:col-span-2">
                          <input
                            type="checkbox"
                            checked={step.isSensitive}
                            onChange={(e) =>
                              updateStep(step.localId, (s) => ({
                                ...s,
                                isSensitive: e.target.checked,
                              }))
                            }
                            className="h-3.5 w-3.5 accent-amber-400"
                          />
                          <span>Mark as Sensitive Safety Gate checkpoint (requires user confirmation)</span>
                        </label>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      </div>

      {/* Right Live Validator, QR Share, JSON & Push */}
      <div className="space-y-4 lg:col-span-5">
        <section className="rounded-2xl border border-[#1F2633] bg-[#111318] p-4 shadow-[0_12px_36px_rgba(0,0,0,0.35)]">
          {/* Validation Status Banner */}
          <div
            className={`rounded-xl border p-3 ${
              validation.valid
                ? 'border-emerald-400/35 bg-emerald-950/25'
                : 'border-rose-500/45 bg-rose-950/30'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                {validation.valid ? (
                  <CheckCircle2 className="h-4 w-4 text-emerald-400" />
                ) : (
                  <AlertCircle className="h-4 w-4 text-rose-400" />
                )}
                <span
                  className={`font-mono text-xs font-bold ${
                    validation.valid ? 'text-emerald-300' : 'text-rose-200'
                  }`}
                >
                  {validation.valid
                    ? 'Valid Android Schema v1 JSON'
                    : `${validation.errors.length} Schema Validation Issue(s)`}
                </span>
              </div>
              <span className="font-mono text-[10.5px] text-slate-400">
                {compactJson.length} B
              </span>
            </div>
            {!validation.valid && (
              <ul className="mt-2 list-disc space-y-1 pl-5 text-[11px] text-rose-200">
                {validation.errors.map((err, i) => (
                  <li key={i}>{err}</li>
                ))}
              </ul>
            )}
          </div>

          {/* Primary Actions */}
          <div className="mt-3 flex flex-wrap gap-2">
            <button
              type="button"
              disabled={!validation.valid}
              onClick={() =>
                onImportToAndroid(compactJson, compiledDocument.name || 'Custom Studio Skill')
              }
              className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl bg-[#38BDF8] px-3.5 py-2.5 text-xs font-bold text-[#042F49] transition-colors hover:bg-[#7DD3FC] disabled:cursor-not-allowed disabled:opacity-40"
            >
              <UploadCloud className="h-4 w-4" />
              <span>{isConnected ? 'Push to Android (WS)' : 'Push to Android Bridge'}</span>
            </button>

            <button
              type="button"
              onClick={handleCopyJson}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-2 text-xs font-semibold text-slate-200 hover:border-[#38BDF8]/50"
            >
              {copied ? (
                <Check className="h-3.5 w-3.5 text-emerald-400" />
              ) : (
                <Copy className="h-3.5 w-3.5" />
              )}
              <span>{copied ? 'Copied' : 'Copy'}</span>
            </button>

            <button
              type="button"
              disabled={!validation.valid}
              onClick={handleExportJson}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[#273245] bg-[#171B24] px-3 py-2 text-xs font-semibold text-slate-200 hover:border-[#38BDF8]/50 disabled:opacity-40"
            >
              <Download className="h-3.5 w-3.5" />
              <span>Export</span>
            </button>
          </div>

          {/* Live QR Code */}
          <div className="mt-4 flex flex-col items-center rounded-xl border border-[#1E2634] bg-[#0A0D13] p-4">
            <div className="flex w-full items-center justify-between">
              <span className="inline-flex items-center gap-1.5 font-mono text-[11px] font-bold text-slate-200">
                <QrCode className="h-3.5 w-3.5 text-[#38BDF8]" />
                Live Skill QR Code
              </span>
              <span className="rounded bg-[#141821] px-2 py-0.5 font-mono text-[10px] text-[#7DD3FC]">
                {steps.length} steps • {validation.variables.length} vars
              </span>
            </div>

            <div className="my-3 rounded-xl border border-[#38BDF8]/35 bg-[#0B0E14] p-2.5 shadow-[0_0_24px_rgba(56,189,248,0.12)]">
              {qrState.status === 'ready' ? (
                <img
                  src={qrState.dataUrl}
                  alt="Live generated DroidPilot Skill QR Code"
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
              Updates live as you edit steps. Click <strong className="text-slate-200">Copy</strong> (or decode this QR on your phone) and paste into Android <strong className="text-slate-200">Skills → Import JSON</strong>, or push directly over loopback WebSocket (<code className="text-slate-200">127.0.0.1:8765</code>). All imported skills remain enforced by <strong className="text-slate-200">SafetyGuard</strong>.
            </p>
          </div>

          {/* Live JSON Preview */}
          <div className="mt-4">
            <div className="mb-1.5 flex items-center justify-between">
              <span className="font-mono text-[10.5px] font-semibold uppercase tracking-wider text-slate-400">
                Live Validated JSON Payload
              </span>
              <span className="font-mono text-[10px] text-emerald-400">SkillJsonCodec v1</span>
            </div>
            <pre className="max-h-[250px] overflow-auto rounded-xl border border-[#1E2634] bg-[#080A0F] p-3 font-mono text-[11px] leading-relaxed text-slate-300">
              {formattedJson}
            </pre>
          </div>
        </section>
      </div>
    </div>
  );
};
