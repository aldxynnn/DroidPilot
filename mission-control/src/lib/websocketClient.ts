import type {
  MissionControlCommand,
  MissionControlEvent,
} from '../types/inspector';

export interface WebSocketClientHandlers {
  onOpen: (port: string) => void;
  onEvent: (event: MissionControlEvent) => void;
  onError: (message: string) => void;
  onClose: (clean: boolean, code: number) => void;
}

/**
 * Read-only loopback WebSocket client for DroidPilot Debug Bridge.
 * Always targets 127.0.0.1 and accepts only read-only commands (PING, GET_UI_SNAPSHOT).
 */
export class LoopbackWebSocketClient {
  private socket: WebSocket | null = null;
  private closedManually = false;

  connect(portInput: string, tokenInput: string, handlers: WebSocketClientHandlers): string | null {
    this.disconnect();

    const cleanPort = portInput.trim() || '8765';
    const numericPort = Number.parseInt(cleanPort, 10);
    if (!Number.isInteger(numericPort) || numericPort < 1 || numericPort > 65535) {
      return 'Port must be an integer between 1 and 65535.';
    }

    const cleanToken = tokenInput.trim();
    if (!cleanToken) {
      return 'Session token is required. Copy it from Android Settings -> Debug Bridge.';
    }

    const url = `ws://127.0.0.1:${numericPort}?token=${encodeURIComponent(cleanToken)}`;
    this.closedManually = false;

    try {
      const ws = new WebSocket(url);
      this.socket = ws;

      ws.onopen = () => {
        if (this.socket === ws) {
          handlers.onOpen(String(numericPort));
        }
      };

      ws.onmessage = (evt) => {
        try {
          const parsed = JSON.parse(String(evt.data)) as MissionControlEvent;
          if (parsed && typeof parsed.type === 'string') {
            handlers.onEvent(parsed);
          }
        } catch {
          // Ignore malformed frames without crashing the inspector.
        }
      };

      ws.onerror = () => {
        if (this.socket === ws) {
          handlers.onError(
            `Could not reach ws://127.0.0.1:${numericPort}. Confirm "adb forward tcp:${numericPort} tcp:${numericPort}" is running and the 192-bit token matches Android Settings.`,
          );
        }
      };

      ws.onclose = (evt) => {
        if (this.socket === ws) {
          this.socket = null;
          handlers.onClose(this.closedManually || evt.code === 1000, evt.code);
        }
      };

      return null;
    } catch (err) {
      return err instanceof Error ? err.message : 'Failed to initialize WebSocket connection.';
    }
  }

  sendCommand(command: MissionControlCommand): boolean {
    if (!this.socket || this.socket.readyState !== WebSocket.OPEN) {
      return false;
    }
    this.socket.send(
      JSON.stringify({
        ...command,
        requestId: command.requestId ?? `req-${Date.now()}`,
      }),
    );
    return true;
  }

  disconnect(): void {
    const active = this.socket;
    if (!active) return;
    this.closedManually = true;
    this.socket = null;
    try {
      active.close(1000, 'Inspector disconnected');
    } catch {
      // Ignore close errors on already-closing sockets.
    }
  }

  isOpen(): boolean {
    return this.socket !== null && this.socket.readyState === WebSocket.OPEN;
  }
}
