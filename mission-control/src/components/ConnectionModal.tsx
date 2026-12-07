import React, { useState } from 'react';
import { Check, Copy, Lock, Plug, Terminal, X } from 'lucide-react';
import type { ConnectionMode } from '../hooks/useMissionControl';

interface ConnectionModalProps {
  open: boolean;
  connectionMode: ConnectionMode;
  initialPort: string;
  initialToken: string;
  onClose: () => void;
  onConnect: (port: string, token: string) => void;
  onDisconnect: () => void;
}

export const ConnectionModal: React.FC<ConnectionModalProps> = ({
  open,
  connectionMode,
  initialPort,
  initialToken,
  onClose,
  onConnect,
  onDisconnect,
}) => {
  const [port, setPort] = useState(initialPort || '8765');
  const [token, setToken] = useState(initialToken);
  const [copiedAdb, setCopiedAdb] = useState(false);

  if (!open) return null;

  const adbCommand = `adb forward tcp:${port || '8765'} tcp:${port || '8765'}`;

  const handleCopyAdb = async () => {
    try {
      await navigator.clipboard.writeText(adbCommand);
      setCopiedAdb(true);
      window.setTimeout(() => setCopiedAdb(false), 1600);
    } catch {
      // ignore
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
      <div className="w-full max-w-lg rounded-2xl border border-[#263144] bg-[#111318] p-5 shadow-2xl">
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl border border-[#38BDF8]/35 bg-[#38BDF8]/15 text-[#38BDF8]">
              <Plug className="h-4 w-4" />
            </div>
            <div>
              <h2 className="text-sm font-bold text-slate-100">
                Connect Android Loopback Bridge
              </h2>
              <p className="text-xs text-slate-400">
                Encrypted ADB USB tunnel to <code className="text-[#7DD3FC]">127.0.0.1</code> only
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-slate-400 hover:bg-[#1B2230] hover:text-slate-100"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="mt-4 space-y-3.5">
          {/* Step 1: ADB Forward */}
          <div className="rounded-xl border border-[#1E2634] bg-[#0B0E14] p-3">
            <div className="mb-1.5 flex items-center justify-between">
              <span className="inline-flex items-center gap-1.5 font-mono text-[11px] font-semibold text-slate-300">
                <Terminal className="h-3.5 w-3.5 text-[#38BDF8]" />
                1. Run ADB Loopback Forward
              </span>
              <button
                type="button"
                onClick={handleCopyAdb}
                className="inline-flex items-center gap-1 font-mono text-[11px] text-[#38BDF8] hover:underline"
              >
                {copiedAdb ? <Check className="h-3 w-3 text-emerald-400" /> : <Copy className="h-3 w-3" />}
                <span>{copiedAdb ? 'Copied' : 'Copy'}</span>
              </button>
            </div>
            <code className="block rounded-lg bg-[#07090D] px-2.5 py-2 font-mono text-xs text-emerald-300">
              {adbCommand}
            </code>
          </div>

          {/* Step 2: Port & Token */}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">
                Loopback Port
              </label>
              <input
                type="text"
                value={port}
                onChange={(e) => setPort(e.target.value.replace(/\D/g, '').slice(0, 5))}
                className="w-full rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3 py-2 font-mono text-xs text-slate-100 focus:border-[#38BDF8] focus:outline-none"
                placeholder="8765"
              />
            </div>
            <div className="sm:col-span-2">
              <label className="mb-1 block text-xs font-medium text-slate-300">
                Session Token (Android Settings → Mission Control)
              </label>
              <input
                type="password"
                value={token}
                onChange={(e) => setToken(e.target.value)}
                className="w-full rounded-xl border border-[#232C3D] bg-[#0A0D13] px-3 py-2 font-mono text-xs text-slate-100 focus:border-[#38BDF8] focus:outline-none"
                placeholder="Paste random 32-char session token..."
              />
            </div>
          </div>

          {/* Security Notice */}
          <div className="flex items-start gap-2 rounded-xl border border-emerald-400/25 bg-emerald-950/20 p-3 text-[11.5px] text-emerald-200">
            <Lock className="mt-0.5 h-3.5 w-3.5 shrink-0 text-emerald-400" />
            <span>
              <strong>Security Hardening:</strong> Android binds strictly to{' '}
              <code>127.0.0.1</code> (never LAN/Wi-Fi). Connections without a valid session token
              receive HTTP 401, and remote commands cannot bypass SafetyGuard.
            </span>
          </div>

          <div className="flex items-center justify-end gap-2 pt-1">
            {connectionMode === 'connected' && (
              <button
                type="button"
                onClick={() => {
                  onDisconnect();
                  onClose();
                }}
                className="rounded-xl border border-rose-500/40 bg-rose-500/15 px-3.5 py-2 text-xs font-semibold text-rose-300 hover:bg-rose-500/25"
              >
                Disconnect
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-[#273245] bg-[#171B24] px-3.5 py-2 text-xs font-semibold text-slate-300 hover:border-[#38BDF8]/40"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={() => {
                onConnect(port, token);
                onClose();
              }}
              className="rounded-xl bg-[#38BDF8] px-4 py-2 text-xs font-bold text-[#042F49] hover:bg-[#7DD3FC]"
            >
              Connect ws://127.0.0.1:{port || '8765'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
