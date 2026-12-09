import React, { useState } from 'react';
import {
  Activity,
  BarChart3,
  Bot,
  FastForward,
  Layers,
  Play,
  Plug,
  QrCode,
  ShieldCheck,
  Smartphone,
} from 'lucide-react';
import { BenchmarkView } from './components/BenchmarkView';
import { BrainGraph } from './components/BrainGraph';
import { CommandConsole } from './components/CommandConsole';
import { ConnectionModal } from './components/ConnectionModal';
import { ResearchComparisonCard } from './components/ResearchComparisonCard';
import { SkillHub } from './components/SkillHub';
import { TelemetryTimeline } from './components/TelemetryTimeline';
import { TimeTravelReplayBar } from './components/TimeTravelReplayBar';
import { VisionSomPreview } from './components/VisionSomPreview';
import { VisualSkillBuilder } from './components/VisualSkillBuilder';
import { useMissionControl } from './hooks/useMissionControl';
import type { SkillJsonDocument } from './types/missionControl';

type ActiveTab = 'mission' | 'builder' | 'skills' | 'benchmark';

export function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('mission');
  const [connectModalOpen, setConnectModalOpen] = useState(false);
  const [builderSeedDoc, setBuilderSeedDoc] = useState<SkillJsonDocument | null>(null);

  const {
    state,
    connectToAndroid,
    disconnectWs,
    runLiveSimulation,
    startMission,
    pauseMission,
    resumeMission,
    stopMission,
    injectVoiceInterrupt,
    resolveGuardianAlert,
    triggerTestGuardianAlert,
    approveSafetyGate,
    importSkillToDevice,
    toggleSimulationSpeed,
    scrubToFrame,
    stepReplay,
    toggleReplayPlayback,
    exitReplayToLive,
    loadShowcaseReplay,
    setGoal,
    setRunMode,
    showToast,
  } = useMissionControl();

  const statusPill = (() => {
    switch (state.connectionMode) {
      case 'connected':
        return {
          label: `ADB Loopback • 127.0.0.1:${state.wsPort}`,
          dot: 'bg-emerald-400',
          cls: 'border-emerald-400/35 bg-emerald-500/15 text-emerald-300',
        };
      case 'connecting':
        return {
          label: 'Connecting to 127.0.0.1...',
          dot: 'bg-amber-400 animate-pulse',
          cls: 'border-amber-400/35 bg-amber-500/15 text-amber-300',
        };
      case 'simulation':
        return {
          label: 'True Jarvis v3.0.1 Studio',
          dot: 'bg-[#38BDF8] animate-pulse',
          cls: 'border-[#38BDF8]/40 bg-[#38BDF8]/15 text-[#7DD3FC]',
        };
      default:
        return {
          label: 'Standby • No Device Tethered',
          dot: 'bg-slate-400',
          cls: 'border-[#253044] bg-[#141821] text-slate-300',
        };
    }
  })();

  return (
    <div className="bg-tactile-grid min-h-screen bg-[#0B0E14] text-slate-100">
      {/* Top Bar */}
      <header className="sticky top-0 z-30 border-b border-[#1E2534] bg-[#0B0E14]/90 backdrop-blur-md">
        <div className="mx-auto flex max-w-[1440px] flex-wrap items-center justify-between gap-2.5 px-4 py-2.5 sm:px-6 lg:flex-nowrap">
          {/* Brand */}
          <div className="flex shrink-0 items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-xl border border-[#38BDF8]/40 bg-[#111318] text-[#38BDF8] shadow-[0_0_20px_rgba(56,189,248,0.16)]">
              <Bot className="h-4.5 w-4.5" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-sm font-bold tracking-tight text-slate-50">
                  DroidPilot Studio
                </h1>
                <span className="rounded-md border border-[#38BDF8]/40 bg-[#38BDF8]/15 px-1.5 py-0.5 font-mono text-[10px] font-bold text-[#7DD3FC]">
                  v3.0.1
                </span>
              </div>
              <p className="hidden text-[11px] text-slate-400 xl:block">
                True Jarvis — Voice Barge-In &amp; 0-Token Guardian
              </p>
            </div>
          </div>

          {/* Center Navigation */}
          <nav className="flex shrink-0 items-center gap-1 rounded-xl border border-[#1E2534] bg-[#111318] p-1">
            {(
              [
                { id: 'mission', label: 'Mission Control', icon: <Activity className="h-3.5 w-3.5" /> },
                { id: 'builder', label: 'Visual Skill Builder', icon: <Layers className="h-3.5 w-3.5" /> },
                { id: 'skills', label: 'Skill Hub & QR', icon: <QrCode className="h-3.5 w-3.5" /> },
                { id: 'benchmark', label: 'Benchmark', icon: <BarChart3 className="h-3.5 w-3.5" /> },
              ] as Array<{ id: ActiveTab; label: string; icon: React.ReactNode }>
            ).map((tab) => {
              const active = activeTab === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setActiveTab(tab.id)}
                  className={`inline-flex items-center gap-1.5 whitespace-nowrap rounded-lg px-2.5 py-1.5 text-xs font-semibold transition-colors ${
                    active
                      ? 'bg-[#192334] text-[#7DD3FC] ring-1 ring-[#38BDF8]/35'
                      : 'text-slate-400 hover:text-slate-100'
                  }`}
                >
                  {tab.icon}
                  <span>{tab.label}</span>
                </button>
              );
            })}
          </nav>

          {/* Right Controls */}
          <div className="flex shrink-0 items-center gap-2">
            <span
              className={`hidden items-center gap-1.5 rounded-full border px-2.5 py-1 font-mono text-[11px] font-medium 2xl:inline-flex ${statusPill.cls}`}
            >
              <span className={`h-2 w-2 rounded-full ${statusPill.dot}`} />
              {statusPill.label}
            </span>

            {state.connectionMode === 'simulation' && (
              <button
                type="button"
                onClick={toggleSimulationSpeed}
                title="Toggle simulation speed"
                className="inline-flex items-center gap-1 rounded-xl border border-[#243044] bg-[#111318] px-2.5 py-2 font-mono text-xs font-semibold text-slate-200 hover:border-[#38BDF8]/40"
              >
                <FastForward className="h-3.5 w-3.5 text-[#38BDF8]" />
                <span>{state.simulationSpeed}x</span>
              </button>
            )}

            <button
              type="button"
              onClick={() => {
                setActiveTab('mission');
                runLiveSimulation();
              }}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[#38BDF8] px-3.5 py-2 text-xs font-bold text-[#042F49] shadow-[0_0_20px_rgba(56,189,248,0.22)] transition-colors hover:bg-[#7DD3FC]"
            >
              <Play className="h-3.5 w-3.5 fill-current" />
              <span>Run Live Simulation</span>
            </button>

            <button
              type="button"
              onClick={() => setConnectModalOpen(true)}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[#253044] bg-[#111318] px-3 py-2 text-xs font-semibold text-slate-200 transition-colors hover:border-[#38BDF8]/45"
            >
              <Plug className="h-3.5 w-3.5 text-[#38BDF8]" />
              <span>{state.connectionMode === 'connected' ? 'Bridge Active' : 'Connect Android'}</span>
            </button>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto max-w-[1440px] space-y-4 px-4 py-4 sm:px-6 sm:py-5">
        {/* Device + Security Strip */}
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#1B2230] bg-[#111318]/90 px-3.5 py-2 text-xs">
          <div className="flex flex-wrap items-center gap-2 text-slate-300">
            <Smartphone className="h-3.5 w-3.5 text-[#38BDF8]" />
            <span className="font-medium">{state.deviceModel}</span>
            <span className="text-slate-600">•</span>
            <span className="font-mono text-[11px] text-slate-400">
              Mode: <strong className="text-slate-200">{state.runMode}</strong>
            </span>
          </div>
          <div className="flex items-center gap-2 font-mono text-[11px] text-emerald-300">
            <ShieldCheck className="h-3.5 w-3.5" />
            <span>SafetyGuard + 0-Token Guardian Shield • Loopback 127.0.0.1 • 192-bit Auth</span>
          </div>
        </div>

        {state.errorMessage && (
          <div className="rounded-xl border border-rose-500/40 bg-rose-950/35 px-4 py-2.5 text-xs text-rose-200">
            {state.errorMessage}
          </div>
        )}

        {activeTab === 'mission' && (
          <div className="space-y-4">
            <BrainGraph
              activeNode={state.activeNode}
              visitedNodes={state.visitedNodes}
              hitCounts={state.nodeHitCounts}
              phase={state.phase}
              status={state.status}
              lastActionSummary={state.lastActionSummary}
            />

            <TimeTravelReplayBar
              frames={state.replayFrames}
              replayIndex={state.replayIndex}
              isReplayPlaying={state.isReplayPlaying}
              onScrub={scrubToFrame}
              onStep={stepReplay}
              onTogglePlay={toggleReplayPlayback}
              onExitToLive={exitReplayToLive}
              onLoadShowcaseReplay={loadShowcaseReplay}
            />

            <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
              {/* Left Column: Remote Command, Mid-Flight Voice Barge-In, Guardian Shield & Safety Gate */}
              <div className="lg:col-span-5">
                <CommandConsole
                  goal={state.goal}
                  runMode={state.runMode}
                  status={state.status}
                  pendingSafety={state.pendingSafety}
                  activeVoiceInterrupt={state.activeVoiceInterrupt}
                  activeGuardianAlert={state.activeGuardianAlert}
                  isConnected={state.connectionMode === 'connected'}
                  onGoalChange={setGoal}
                  onModeChange={setRunMode}
                  onStartMission={() => startMission(state.goal, state.runMode)}
                  onPause={pauseMission}
                  onResume={resumeMission}
                  onStop={stopMission}
                  onApproveSafety={approveSafetyGate}
                  onVoiceInterrupt={injectVoiceInterrupt}
                  onResolveGuardian={resolveGuardianAlert}
                  onTriggerGuardianTest={triggerTestGuardianAlert}
                />
              </div>

              {/* Right Column: Live Telemetry & Step Timeline */}
              <div className="lg:col-span-7">
                <TelemetryTimeline
                  metrics={state.metrics}
                  timeline={state.timeline}
                  finalSummary={state.finalSummary}
                  activeFrameIndex={state.replayIndex}
                  onSelectFrame={scrubToFrame}
                />
              </div>
            </div>

            {/* Symmetrical Bottom Showcase: Vision Fallback SoM + Cross-App Research */}
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
              <div className="lg:col-span-6">
                <VisionSomPreview snapshot={state.visionSnapshot} />
              </div>
              <div className="lg:col-span-6">
                <ResearchComparisonCard report={state.researchReport} />
              </div>
            </div>
          </div>
        )}

        {activeTab === 'builder' && (
          <VisualSkillBuilder
            initialDocument={builderSeedDoc}
            isConnected={state.connectionMode === 'connected'}
            onImportToAndroid={importSkillToDevice}
            onNotify={showToast}
          />
        )}

        {activeTab === 'skills' && (
          <SkillHub
            isConnected={state.connectionMode === 'connected'}
            onImportToAndroid={importSkillToDevice}
            onEditInBuilder={(doc) => {
              setBuilderSeedDoc(doc);
              setActiveTab('builder');
              showToast(`Loaded '${doc.name}' into Visual Skill Builder.`);
            }}
            onNotify={showToast}
          />
        )}

        {activeTab === 'benchmark' && <BenchmarkView />}
      </main>

      {/* Floating Toast */}
      {state.toastMessage && (
        <div className="fixed bottom-5 right-5 z-50 max-w-md rounded-xl border border-[#38BDF8]/40 bg-[#111318] px-4 py-2.5 text-xs font-medium text-slate-100 shadow-2xl">
          {state.toastMessage}
        </div>
      )}

      <ConnectionModal
        open={connectModalOpen}
        connectionMode={state.connectionMode}
        initialPort={state.wsPort}
        initialToken={state.sessionToken}
        onClose={() => setConnectModalOpen(false)}
        onConnect={connectToAndroid}
        onDisconnect={disconnectWs}
      />
    </div>
  );
}

export default App;
