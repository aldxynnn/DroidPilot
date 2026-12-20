export interface Env {
  GEMINI_API_KEY?: string;
  GEMINI_MODEL?: string;
  GROQ_API_KEY?: string;
  GROQ_MODEL?: string;
  DAILY_LIMIT?: string;
  RATE_LIMIT_KV?: KVNamespace;
}

export type AgentActionType =
  | "OPEN_APP"
  | "CLICK"
  | "TYPE"
  | "SCROLL_DOWN"
  | "SCROLL_UP"
  | "BACK"
  | "HOME"
  | "WAIT"
  | "ASK_CONFIRMATION"
  | "DONE"
  | "FAIL";

export interface UiNodePayload {
  id: number;
  role: string;
  text?: string | null;
  desc?: string | null;
  clickable?: boolean;
  editable?: boolean;
  scrollable?: boolean;
  checkable?: boolean;
  bounds?: number[];
}

export interface CompressedScreenPayload {
  packageName: string;
  timestamp?: number;
  screenHash: string;
  nodes: UiNodePayload[];
}

export interface StepHistoryPayload {
  stepNumber?: number;
  screenHash?: string;
  packageName?: string;
  thought?: string;
  action?: string;
  targetNodeId?: number | null;
  text?: string | null;
  succeeded?: boolean;
  errorMessage?: string | null;
}

export interface VisionMarkPayload {
  markId: number;
  label?: string | null;
  bounds?: number[];
  centerX?: number | null;
  centerY?: number | null;
  sourceNodeId?: number | null;
  isSyntheticGrid?: boolean;
}

export interface PlanRequestPayload {
  goal: string;
  screen: CompressedScreenPayload;
  history?: StepHistoryPayload[];
  currentStep?: number;
  maxSteps?: number;
  visionImageBase64?: string | null;
  visionMimeType?: string | null;
  visionMarks?: VisionMarkPayload[] | null;
}

export interface PayloadValidationError {
  status: 400 | 413;
  error: "invalid_payload" | "payload_too_large";
  message: string;
}

export interface AgentActionPayload {
  thought: string;
  action: AgentActionType;
  targetNodeId: number | null;
  text: string | null;
  requiresConfirmation: boolean;
}

export interface GeminiResponsePayload {
  candidates?: Array<{
    content?: {
      parts?: Array<{
        text?: string;
        thought?: boolean;
      }>;
    };
  }>;
  error?: {
    code?: number;
    message?: string;
    status?: string;
  };
}

export interface OpenAiChatResponsePayload {
  choices?: Array<{
    message?: {
      content?: string | Array<{ text?: string }>;
      reasoning?: string;
      reasoning_content?: string;
    };
  }>;
  error?: {
    message?: string;
    type?: string;
    code?: string | number;
  };
}

export class UpstreamHttpError extends Error {
  readonly status: number;
  readonly retryAfterMs?: number;

  constructor(message: string, status: number, retryAfterMs?: number) {
    super(message);
    this.name = "UpstreamHttpError";
    this.status = status;
    this.retryAfterMs = retryAfterMs;
  }
}

export const DEFAULT_DAILY_LIMIT = 20;
export const DEFAULT_GEMINI_MODEL = "gemini-3.8-flash";
export const DEFAULT_GROQ_MODEL = "openai/gpt-oss-20b";
export const GROQ_CHAT_COMPLETIONS_URL = "https://api.groq.com/openai/v1/chat/completions";
export const GEMINI_TIMEOUT_MS = 4500;
export const GEMINI_COOLDOWN_MS = 60_000;
export const OPENAI_MAX_COMPLETION_TOKENS = 2048;
export const MAX_UPSTREAM_RETRIES = 2;
export const DEFAULT_WORKER_RETRY_DELAY_MS = 1500;
export const MAX_WORKER_RETRY_DELAY_MS = 5000;
export const MAX_GOAL_LENGTH = 2000;
export const MAX_NODES_PER_SCREEN = 150;
export const MAX_HISTORY_STEPS = 3;
export const MAX_VISION_MARKS = 64;
export const MAX_VISION_IMAGE_BASE64_LENGTH = 2_000_000; // ~1.5 MB decoded binary
export const MAX_REQUEST_BODY_BYTES = 2_600_000;
export const MAX_MEMORY_COUNTER_ENTRIES = 10_000;

export const ALLOWED_VISION_MIME_TYPES = new Set(["image/jpeg", "image/webp", "image/png"]);

export const ALLOWED_ACTIONS = new Set<AgentActionType>([
  "OPEN_APP",
  "CLICK",
  "TYPE",
  "SCROLL_DOWN",
  "SCROLL_UP",
  "BACK",
  "HOME",
  "WAIT",
  "ASK_CONFIRMATION",
  "DONE",
  "FAIL",
]);
