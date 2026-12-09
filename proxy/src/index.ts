export interface Env {
  GEMINI_API_KEY?: string;
  GEMINI_MODEL?: string;
  GROQ_API_KEY?: string;
  GROQ_MODEL?: string;
  DAILY_LIMIT?: string;
  RATE_LIMIT_KV?: KVNamespace;
}

type AgentActionType =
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

interface UiNodePayload {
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

interface CompressedScreenPayload {
  packageName: string;
  timestamp?: number;
  screenHash: string;
  nodes: UiNodePayload[];
}

interface StepHistoryPayload {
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

interface VisionMarkPayload {
  markId: number;
  label?: string | null;
  bounds?: number[];
  centerX?: number | null;
  centerY?: number | null;
  sourceNodeId?: number | null;
  isSyntheticGrid?: boolean;
}

interface PlanRequestPayload {
  goal: string;
  screen: CompressedScreenPayload;
  history?: StepHistoryPayload[];
  currentStep?: number;
  maxSteps?: number;
  visionImageBase64?: string | null;
  visionMimeType?: string | null;
  visionMarks?: VisionMarkPayload[] | null;
}

interface PayloadValidationError {
  status: 400 | 413;
  error: "invalid_payload" | "payload_too_large";
  message: string;
}

interface AgentActionPayload {
  thought: string;
  action: AgentActionType;
  targetNodeId: number | null;
  text: string | null;
  requiresConfirmation: boolean;
}

interface GeminiResponsePayload {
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

interface OpenAiChatResponsePayload {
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

class UpstreamHttpError extends Error {
  readonly status: number;
  readonly retryAfterMs?: number;

  constructor(message: string, status: number, retryAfterMs?: number) {
    super(message);
    this.name = "UpstreamHttpError";
    this.status = status;
    this.retryAfterMs = retryAfterMs;
  }
}

const DEFAULT_DAILY_LIMIT = 20;
const DEFAULT_GEMINI_MODEL = "gemini-3.8-flash";
const DEFAULT_GROQ_MODEL = "openai/gpt-oss-20b";
const GROQ_CHAT_COMPLETIONS_URL = "https://api.groq.com/openai/v1/chat/completions";
const GEMINI_TIMEOUT_MS = 8000;
const OPENAI_MAX_COMPLETION_TOKENS = 1024;
const MAX_UPSTREAM_RETRIES = 3;
const DEFAULT_WORKER_RETRY_DELAY_MS = 1500;
const MAX_WORKER_RETRY_DELAY_MS = 5000;
const MAX_GOAL_LENGTH = 2000;
const MAX_NODES_PER_SCREEN = 150;
const MAX_HISTORY_STEPS = 3;
const MAX_VISION_MARKS = 64;
const MAX_VISION_IMAGE_BASE64_LENGTH = 2_000_000; // ~1.5 MB decoded binary
const MAX_REQUEST_BODY_BYTES = 2_600_000;
const MAX_MEMORY_COUNTER_ENTRIES = 10_000;

const ALLOWED_VISION_MIME_TYPES = new Set(["image/jpeg", "image/webp", "image/png"]);

const ALLOWED_ACTIONS = new Set<AgentActionType>([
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

const SYSTEM_PROMPT = `You are DroidPilot, an autonomous Android UI execution agent.
Your job is to complete the user's goal step by step by observing the current Android screen's compressed UI tree and outputting EXACTLY ONE JSON action.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never wrap JSON in markdown code fences or add extra commentary.
3. Only reference a targetNodeId that exists in the current "nodes" array.
4. SAFETY FIRST: Before clicking any button related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. LOOP RECOVERY: If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action. Try scrolling, going BACK, or return "FAIL" with a clear reason.
6. When the goal is achieved, return action "DONE" with a clear, concise summary of the gathered information or completed task in "text" (in the same language as the user's goal).`;

const VISION_SYSTEM_PROMPT = `You are DroidPilot Vision Set-of-Mark (SoM) Fallback Agent for Android.
The Accessibility UI tree on this screen may be sparse, opaque (WebView/Canvas), or text-only recovery failed.
You are given an annotated Android screenshot overlaid with numbered markers [1], [2], [3], ... along with the Set-of-Mark marker legend.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never wrap JSON in markdown code fences or add extra commentary.
3. When Set-of-Mark markers are provided in the prompt/screenshot, you ARE ALLOWED and EXPECTED to set "targetNodeId" to the EXACT integer marker number [N] from the Set-of-Mark legend (e.g., 4 for marker [4]), even if that ID does not appear in the text "nodes" array. If no Set-of-Mark marker applies, you may reference an ID from "nodes" or use null for non-target actions.
4. SAFETY FIRST: Before clicking any visual element related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, OTP/PIN, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. LOOP RECOVERY: If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action. Try scrolling, going BACK, or return "FAIL" with a clear reason.
6. When the goal is achieved, return action "DONE" with a clear, concise summary of the gathered information or completed task in "text" (in the same language as the user's goal).`;

const AGENT_ACTION_RESPONSE_SCHEMA = {
  type: "OBJECT",
  properties: {
    thought: { type: "STRING" },
    action: {
      type: "STRING",
      enum: Array.from(ALLOWED_ACTIONS),
    },
    targetNodeId: { type: "INTEGER", nullable: true },
    text: { type: "STRING", nullable: true },
    requiresConfirmation: { type: "BOOLEAN" },
  },
  required: ["thought", "action", "targetNodeId", "text", "requiresConfirmation"],
};

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Device-Id",
  "Access-Control-Expose-Headers":
    "X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset, Retry-After, X-LLM-Provider",
};

// Mirror in-memory rate limit per isolate sebagai fallback tambahan selain KV/Cache API.
const memoryCounters = new Map<string, number>();
let lastPrunedDateKey = "";

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    if (request.method === "GET" && path === "/health") {
      return handleHealth(request, env);
    }

    if (request.method === "POST" && path === "/v1/plan") {
      return handlePlan(request, env);
    }

    return jsonResponse(
      {
        error: "not_found",
        message: "Endpoint tidak ditemukan. Gunakan GET /health atau POST /v1/plan.",
      },
      404,
    );
  },
};

async function handleHealth(request: Request, env: Env): Promise<Response> {
  const dailyLimit = resolveDailyLimit(env.DAILY_LIMIT);
  const model = resolveGeminiModel(env.GEMINI_MODEL);
  const fallbackModel = resolveGroqModel(env.GROQ_MODEL);
  const hasGemini = Boolean(env.GEMINI_API_KEY?.trim());
  const hasGroq = Boolean(env.GROQ_API_KEY?.trim());
  const windowInfo = getUtcWindowInfo();
  const rateKey = buildRateLimitKey(request, windowInfo.dateKey);
  const used = await readQuotaCount(env, rateKey, windowInfo.dateKey);
  const remaining = Math.max(0, dailyLimit - used);

  return jsonResponse(
    {
      ok: true,
      service: "droidpilot-proxy",
      model,
      fallbackModel,
      configured: hasGemini || hasGroq,
      fallbackConfigured: hasGroq,
      dailyLimit,
      remaining,
      resetAt: windowInfo.resetIso,
    },
    200,
    buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso),
  );
}

async function handlePlan(request: Request, env: Env): Promise<Response> {
  const geminiApiKey = env.GEMINI_API_KEY?.trim();
  const groqApiKey = env.GROQ_API_KEY?.trim();
  if (!geminiApiKey && !groqApiKey) {
    return jsonResponse(
      {
        error: "proxy_not_configured",
        message:
          "GEMINI_API_KEY atau GROQ_API_KEY belum disetel pada Cloudflare Worker Secret. Jalankan `npx wrangler secret put GEMINI_API_KEY` lalu coba lagi.",
      },
      503,
    );
  }

  const contentLengthHeader = request.headers.get("Content-Length");
  if (contentLengthHeader) {
    const declaredBytes = Number.parseInt(contentLengthHeader.trim(), 10);
    if (Number.isFinite(declaredBytes) && declaredBytes > MAX_REQUEST_BODY_BYTES) {
      return jsonResponse(
        {
          error: "payload_too_large",
          message: `Ukuran body request (${declaredBytes} byte) melebihi batas maksimal ${MAX_REQUEST_BODY_BYTES} byte.`,
        },
        413,
      );
    }
  }

  let rawBody: unknown;
  try {
    rawBody = await request.json();
  } catch {
    return jsonResponse(
      {
        error: "invalid_json",
        message: "Body request harus berupa JSON yang valid.",
      },
      400,
    );
  }

  const validationError = validatePlanPayload(rawBody);
  if (validationError) {
    return jsonResponse(
      {
        error: validationError.error,
        message: validationError.message,
      },
      validationError.status,
    );
  }

  const payload = rawBody as PlanRequestPayload;
  const dailyLimit = resolveDailyLimit(env.DAILY_LIMIT);
  const windowInfo = getUtcWindowInfo();
  const rateKey = buildRateLimitKey(request, windowInfo.dateKey);
  const currentUsed = await readQuotaCount(env, rateKey, windowInfo.dateKey);

  if (currentUsed >= dailyLimit) {
    const rateHeaders = {
      ...buildRateLimitHeaders(dailyLimit, 0, windowInfo.resetIso),
      "Retry-After": String(windowInfo.secondsUntilReset),
    };
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `Kuota gratis harian (${dailyLimit} request/hari) sudah habis. Silakan tunggu besok (reset 00:00 UTC) atau beralih ke mode BYOK di Settings untuk penggunaan tanpa batas.`,
        dailyLimit,
        remaining: 0,
        resetAt: windowInfo.resetIso,
      },
      429,
      rateHeaders,
    );
  }

  const geminiModel = resolveGeminiModel(env.GEMINI_MODEL);
  const groqModel = resolveGroqModel(env.GROQ_MODEL);
  const visionImageBase64 =
    typeof payload.visionImageBase64 === "string" && payload.visionImageBase64.trim().length > 0
      ? payload.visionImageBase64.trim()
      : undefined;
  const visionMimeType =
    typeof payload.visionMimeType === "string" && payload.visionMimeType.trim().length > 0
      ? payload.visionMimeType.trim().toLowerCase()
      : "image/jpeg";
  const hasVisionImage = Boolean(visionImageBase64);
  const hasVisionMarks = Array.isArray(payload.visionMarks) && payload.visionMarks.length > 0;

  const visionSystemPrompt = hasVisionImage || hasVisionMarks ? VISION_SYSTEM_PROMPT : SYSTEM_PROMPT;
  const visionUserPrompt = buildUserPrompt(payload, {
    includeVisionContext: hasVisionImage || hasVisionMarks,
    visionDegradedToTextOnly: false,
  });
  const textOnlyUserPrompt = buildUserPrompt(payload, {
    includeVisionContext: false,
    visionDegradedToTextOnly: hasVisionImage,
  });

  try {
    const { action, provider } = await planWithMultiProviderFailover({
      geminiApiKey,
      geminiModel,
      groqApiKey,
      groqModel,
      visionSystemPrompt,
      visionUserPrompt,
      textOnlyUserPrompt,
      visionImageBase64,
      visionMimeType,
    });

    // Kurangi kuota harian HANYA setelah upstream LLM berhasil merespons aksi valid.
    const latestUsed = await readQuotaCount(env, rateKey, windowInfo.dateKey);
    const nextUsed = Math.max(currentUsed, latestUsed) + 1;
    await writeQuotaCount(env, rateKey, nextUsed, windowInfo.secondsUntilReset, windowInfo.dateKey);
    const remaining = Math.max(0, dailyLimit - nextUsed);
    const rateHeaders = buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso);

    return jsonResponse(action, 200, {
      ...rateHeaders,
      "X-LLM-Provider": provider,
    });
  } catch (error) {
    const upstreamStatus =
      error instanceof UpstreamHttpError && (error.status === 429 || error.status === 503)
        ? error.status
        : 502;
    const message =
      error instanceof Error ? error.message : "Terjadi kesalahan saat memanggil provider LLM.";
    // Kuota tidak dikurangi saat upstream gagal (502/503/429).
    const remaining = Math.max(0, dailyLimit - currentUsed);
    const errorHeaders: Record<string, string> = {
      ...buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso),
    };
    if (error instanceof UpstreamHttpError && error.retryAfterMs) {
      errorHeaders["Retry-After"] = String(Math.max(1, Math.ceil(error.retryAfterMs / 1000)));
    }
    return jsonResponse(
      {
        error: "upstream_llm_error",
        message,
      },
      upstreamStatus,
      errorHeaders,
    );
  }
}

function validatePlanPayload(raw: unknown): PayloadValidationError | null {
  if (!isPlainObject(raw)) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Payload harus berupa objek JSON.",
    };
  }

  const goal = raw.goal;
  if (typeof goal !== "string" || goal.trim().length === 0) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'goal' wajib berupa string tidak kosong.",
    };
  }
  if (goal.length > MAX_GOAL_LENGTH) {
    return {
      status: 400,
      error: "invalid_payload",
      message: `Field 'goal' melebihi batas ${MAX_GOAL_LENGTH} karakter.`,
    };
  }

  const screen = raw.screen;
  if (!isPlainObject(screen)) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'screen' wajib berupa objek CompressedScreen.",
    };
  }
  if (typeof screen.packageName !== "string" || screen.packageName.trim().length === 0) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'screen.packageName' wajib berupa string.",
    };
  }
  if (typeof screen.screenHash !== "string") {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'screen.screenHash' wajib berupa string.",
    };
  }
  if (!Array.isArray(screen.nodes)) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'screen.nodes' wajib berupa array.",
    };
  }
  if (screen.nodes.length > MAX_NODES_PER_SCREEN) {
    return {
      status: 400,
      error: "invalid_payload",
      message: `Jumlah node layar (${screen.nodes.length}) melebihi batas ${MAX_NODES_PER_SCREEN}.`,
    };
  }

  if (raw.history !== undefined && !Array.isArray(raw.history)) {
    return {
      status: 400,
      error: "invalid_payload",
      message: "Field 'history' harus berupa array jika disertakan.",
    };
  }

  if (raw.visionImageBase64 !== undefined && raw.visionImageBase64 !== null) {
    if (typeof raw.visionImageBase64 !== "string") {
      return {
        status: 400,
        error: "invalid_payload",
        message: "Field 'visionImageBase64' harus berupa string base64 jika disertakan.",
      };
    }
    if (raw.visionImageBase64.length > MAX_VISION_IMAGE_BASE64_LENGTH) {
      return {
        status: 413,
        error: "payload_too_large",
        message: `Ukuran 'visionImageBase64' (${raw.visionImageBase64.length} karakter) melebihi batas maksimal ${MAX_VISION_IMAGE_BASE64_LENGTH} karakter.`,
      };
    }
  }

  if (raw.visionMimeType !== undefined && raw.visionMimeType !== null) {
    if (typeof raw.visionMimeType !== "string") {
      return {
        status: 400,
        error: "invalid_payload",
        message: "Field 'visionMimeType' harus berupa string jika disertakan.",
      };
    }
    const normalizedMime = raw.visionMimeType.trim().toLowerCase();
    if (normalizedMime.length > 0 && !ALLOWED_VISION_MIME_TYPES.has(normalizedMime)) {
      return {
        status: 400,
        error: "invalid_payload",
        message: `Field 'visionMimeType' ('${normalizedMime}') tidak didukung. Gunakan image/jpeg, image/webp, atau image/png.`,
      };
    }
  }

  if (raw.visionMarks !== undefined && raw.visionMarks !== null) {
    if (!Array.isArray(raw.visionMarks)) {
      return {
        status: 400,
        error: "invalid_payload",
        message: "Field 'visionMarks' harus berupa array jika disertakan.",
      };
    }
    if (raw.visionMarks.length > MAX_VISION_MARKS) {
      return {
        status: 400,
        error: "invalid_payload",
        message: `Jumlah 'visionMarks' (${raw.visionMarks.length}) melebihi batas maksimal ${MAX_VISION_MARKS}.`,
      };
    }
    for (let i = 0; i < raw.visionMarks.length; i++) {
      const item = raw.visionMarks[i];
      if (!isPlainObject(item)) {
        return {
          status: 400,
          error: "invalid_payload",
          message: `Item 'visionMarks[${i}]' harus berupa objek.`,
        };
      }
      if (
        typeof item.markId !== "number" ||
        !Number.isInteger(item.markId) ||
        item.markId < 0
      ) {
        return {
          status: 400,
          error: "invalid_payload",
          message: `Item 'visionMarks[${i}].markId' wajib berupa integer >= 0.`,
        };
      }
      if (item.label !== undefined && item.label !== null && typeof item.label !== "string") {
        return {
          status: 400,
          error: "invalid_payload",
          message: `Item 'visionMarks[${i}].label' harus berupa string jika disertakan.`,
        };
      }
      if (item.bounds !== undefined && item.bounds !== null) {
        if (
          !Array.isArray(item.bounds) ||
          (item.bounds.length !== 0 &&
            (item.bounds.length !== 4 ||
              !item.bounds.every((coord) => typeof coord === "number" && Number.isFinite(coord))))
        ) {
          return {
            status: 400,
            error: "invalid_payload",
            message: `Item 'visionMarks[${i}].bounds' harus berupa array 4 angka [l,t,r,b] jika disertakan.`,
          };
        }
      }
      if (
        item.centerX !== undefined &&
        item.centerX !== null &&
        (typeof item.centerX !== "number" || !Number.isFinite(item.centerX))
      ) {
        return {
          status: 400,
          error: "invalid_payload",
          message: `Item 'visionMarks[${i}].centerX' harus berupa angka jika disertakan.`,
        };
      }
      if (
        item.centerY !== undefined &&
        item.centerY !== null &&
        (typeof item.centerY !== "number" || !Number.isFinite(item.centerY))
      ) {
        return {
          status: 400,
          error: "invalid_payload",
          message: `Item 'visionMarks[${i}].centerY' harus berupa angka jika disertakan.`,
        };
      }
    }
  }

  return null;
}

function formatVisionMarksLegend(marks: VisionMarkPayload[]): string {
  return marks
    .slice(0, MAX_VISION_MARKS)
    .map((mark) => {
      const kind = mark.isSyntheticGrid
        ? "grid"
        : typeof mark.sourceNodeId === "number"
          ? `node#${mark.sourceNodeId}`
          : "visual";
      const labelPart =
        typeof mark.label === "string" && mark.label.trim().length > 0
          ? ` '${mark.label.trim().slice(0, 64)}'`
          : "";
      const bounds = Array.isArray(mark.bounds) && mark.bounds.length === 4 ? mark.bounds : null;
      const cx =
        typeof mark.centerX === "number" && Number.isFinite(mark.centerX)
          ? Math.round(mark.centerX)
          : bounds
            ? Math.round((bounds[0] + bounds[2]) / 2)
            : null;
      const cy =
        typeof mark.centerY === "number" && Number.isFinite(mark.centerY)
          ? Math.round(mark.centerY)
          : bounds
            ? Math.round((bounds[1] + bounds[3]) / 2)
            : null;
      const centerPart = cx !== null && cy !== null ? ` center=(${cx},${cy})` : "";
      const boundsPart = bounds ? ` bounds=[${bounds.join(",")}]` : "";
      return `[${mark.markId}] (${kind}${labelPart})${centerPart}${boundsPart}`;
    })
    .join("\n");
}

function buildUserPrompt(
  payload: PlanRequestPayload,
  options: {
    includeVisionContext: boolean;
    visionDegradedToTextOnly: boolean;
  } = { includeVisionContext: false, visionDegradedToTextOnly: false },
): string {
  const recentHistory = Array.isArray(payload.history)
    ? payload.history.slice(-MAX_HISTORY_STEPS)
    : [];

  const stepLine =
    typeof payload.currentStep === "number" && typeof payload.maxSteps === "number"
      ? `CURRENT PROGRESS: Step ${payload.currentStep} of ${payload.maxSteps}`
      : "CURRENT PROGRESS: Active task";

  const historyLines =
    recentHistory.length === 0
      ? "RECENT HISTORY (last 3 steps): None yet."
      : [
          `RECENT HISTORY (last ${recentHistory.length} steps):`,
          ...recentHistory.map((item, idx) => {
            const stepNo = typeof item.stepNumber === "number" ? item.stepNumber : idx + 1;
            const actionName = typeof item.action === "string" ? item.action : "UNKNOWN";
            const targetPart =
              typeof item.targetNodeId === "number" ? ` targetNodeId=${item.targetNodeId}` : "";
            const textPart = typeof item.text === "string" ? ` text=${JSON.stringify(item.text)}` : "";
            const outcome =
              item.succeeded === false
                ? ` [FAILED: ${item.errorMessage ?? "execution error"}]`
                : "";
            const hashPart = item.screenHash ? ` screenHash=${item.screenHash}` : "";
            const thoughtPart = item.thought ? ` thought=${JSON.stringify(item.thought)}` : "";
            return `- Step ${stepNo}:${hashPart} action=${actionName}${targetPart}${textPart}${outcome}${thoughtPart}`;
          }),
        ].join("\n");

  const stuckNotice =
    recentHistory.length >= 2 &&
    recentHistory
      .slice(-2)
      .every((item) => typeof item.screenHash === "string" && item.screenHash === payload.screen.screenHash)
      ? "\nWARNING: The last 2 steps had the exact same screenHash as the current screen. Do NOT repeat the exact same action; try scrolling, BACK, or FAIL if blocked."
      : "";

  const compactNodes = payload.screen.nodes.map((node) => {
    const compact: UiNodePayload = { id: node.id, role: node.role };
    if (typeof node.text === "string" && node.text.length > 0) compact.text = node.text;
    if (typeof node.desc === "string" && node.desc.length > 0) compact.desc = node.desc;
    if (node.clickable === true) compact.clickable = true;
    if (node.editable === true) compact.editable = true;
    if (node.scrollable === true) compact.scrollable = true;
    if (node.checkable === true) compact.checkable = true;
    if (Array.isArray(node.bounds) && node.bounds.length > 0) compact.bounds = node.bounds;
    return compact;
  });

  const compactScreen: CompressedScreenPayload = {
    packageName: payload.screen.packageName,
    ...(typeof payload.screen.timestamp === "number" ? { timestamp: payload.screen.timestamp } : {}),
    screenHash: payload.screen.screenHash,
    nodes: compactNodes,
  };

  const cleanedGoal = options.visionDegradedToTextOnly
    ? payload.goal.trim().replace(/^\[VISION SET-OF-MARK\]\s*/i, "")
    : payload.goal.trim();

  const sections: string[] = [];

  if (options.includeVisionContext && Array.isArray(payload.visionMarks) && payload.visionMarks.length > 0) {
    sections.push(
      `SET-OF-MARK MARKERS ([N] corresponds to targetNodeId=N):\n${formatVisionMarksLegend(
        payload.visionMarks,
      )}`,
    );
  } else if (options.visionDegradedToTextOnly) {
    sections.push(
      'NOTE: Screenshot vision fallback is unavailable on this text-only failover model. Rely strictly on CURRENT SCREEN JSON "nodes" (or use SCROLL_DOWN, SCROLL_UP, BACK, WAIT, or FAIL if no matching node is present).',
    );
  }

  sections.push(
    `USER GOAL: ${cleanedGoal}`,
    stepLine,
    historyLines + stuckNotice,
    `CURRENT SCREEN JSON:\n${JSON.stringify(compactScreen)}`,
    "Return EXACTLY ONE valid JSON AgentAction object.",
  );

  return sections.join("\n\n");
}

function isGroqVisionCapableModel(model: string): boolean {
  const normalized = model.trim().toLowerCase();
  return (
    normalized.includes("vision") ||
    normalized.includes("llama-4-scout") ||
    normalized.includes("llama-4-maverick") ||
    normalized.includes("llava") ||
    normalized.includes("pixtral") ||
    normalized.includes("-vl")
  );
}

async function planWithMultiProviderFailover(params: {
  geminiApiKey?: string;
  geminiModel: string;
  groqApiKey?: string;
  groqModel: string;
  visionSystemPrompt: string;
  visionUserPrompt: string;
  textOnlyUserPrompt: string;
  visionImageBase64?: string;
  visionMimeType?: string;
}): Promise<{ action: AgentActionPayload; provider: "gemini" | "groq" }> {
  const {
    geminiApiKey,
    geminiModel,
    groqApiKey,
    groqModel,
    visionSystemPrompt,
    visionUserPrompt,
    textOnlyUserPrompt,
    visionImageBase64,
    visionMimeType,
  } = params;

  const hasVisionImage = Boolean(visionImageBase64);

  if (geminiApiKey) {
    try {
      const action = await callGeminiPlanner(
        geminiApiKey,
        geminiModel,
        hasVisionImage ? visionSystemPrompt : SYSTEM_PROMPT,
        hasVisionImage ? visionUserPrompt : textOnlyUserPrompt,
        visionImageBase64,
        visionMimeType,
      );
      return { action, provider: "gemini" };
    } catch (err) {
      if (groqApiKey) {
        const canGroqUseVision = hasVisionImage && isGroqVisionCapableModel(groqModel);
        const action = await callGroqPlanner(
          groqApiKey,
          groqModel,
          canGroqUseVision ? visionSystemPrompt : SYSTEM_PROMPT,
          canGroqUseVision ? visionUserPrompt : textOnlyUserPrompt,
          canGroqUseVision ? visionImageBase64 : undefined,
          canGroqUseVision ? visionMimeType : undefined,
        );
        return { action, provider: "groq" };
      }
      throw err;
    }
  }

  if (groqApiKey) {
    const canGroqUseVision = hasVisionImage && isGroqVisionCapableModel(groqModel);
    const action = await callGroqPlanner(
      groqApiKey,
      groqModel,
      canGroqUseVision ? visionSystemPrompt : SYSTEM_PROMPT,
      canGroqUseVision ? visionUserPrompt : textOnlyUserPrompt,
      canGroqUseVision ? visionImageBase64 : undefined,
      canGroqUseVision ? visionMimeType : undefined,
    );
    return { action, provider: "groq" };
  }

  throw new Error("Tidak ada provider LLM yang terkonfigurasi.");
}

async function callGeminiPlanner(
  apiKey: string,
  model: string,
  systemPrompt: string,
  userPrompt: string,
  visionImageBase64?: string,
  visionMimeType?: string,
): Promise<AgentActionPayload> {
  const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(
    model,
  )}:generateContent`;

  const userParts: Array<Record<string, unknown>> = [{ text: userPrompt }];
  if (visionImageBase64) {
    userParts.push({
      inline_data: {
        mime_type: visionMimeType ?? "image/jpeg",
        data: visionImageBase64,
      },
    });
  }

  const response = await fetch(endpoint, {
    method: "POST",
    signal: AbortSignal.timeout(GEMINI_TIMEOUT_MS),
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": apiKey,
    },
    body: JSON.stringify({
      system_instruction: {
        parts: [{ text: systemPrompt }],
      },
      contents: [
        {
          role: "user",
          parts: userParts,
        },
      ],
      generationConfig: {
        temperature: 0.1,
        responseMimeType: "application/json",
        responseSchema: AGENT_ACTION_RESPONSE_SCHEMA,
      },
    }),
  });

  const rawBodyText = await response.text().catch(() => "");
  let data: GeminiResponsePayload | null = null;
  try {
    data = rawBodyText ? (JSON.parse(rawBodyText) as GeminiResponsePayload) : null;
  } catch {
    data = null;
  }

  if (!response.ok) {
    const upstreamMsg = data?.error?.message ?? `Gemini API HTTP ${response.status}`;
    const retryAfterMs = resolveRetryDelayMs(
      response.headers.get("Retry-After"),
      upstreamMsg || rawBodyText,
    );
    throw new UpstreamHttpError(upstreamMsg, response.status, retryAfterMs);
  }

  const parts = data?.candidates?.[0]?.content?.parts ?? [];
  const rawText = parts
    .filter((part) => part.thought !== true && typeof part.text === "string")
    .map((part) => part.text ?? "")
    .join("\n")
    .trim();

  if (!rawText) {
    throw new Error("Gemini API tidak mengembalikan konten teks aksi.");
  }

  return parseAndValidateAgentAction(rawText);
}

async function callGroqPlanner(
  apiKey: string,
  model: string,
  systemPrompt: string,
  userPrompt: string,
  visionImageBase64?: string,
  visionMimeType?: string,
): Promise<AgentActionPayload> {
  let includeResponseFormat = true;
  let retryAttempt = 0;

  while (true) {
    const result = await executeGroqRequest(
      apiKey,
      model,
      systemPrompt,
      userPrompt,
      includeResponseFormat,
      visionImageBase64,
      visionMimeType,
    );

    if (
      result.status === 400 &&
      includeResponseFormat &&
      shouldRetryWithoutResponseFormat(result.rawText)
    ) {
      includeResponseFormat = false;
      continue;
    }

    if ((result.status === 429 || result.status === 503) && retryAttempt < MAX_UPSTREAM_RETRIES) {
      const delayMs = resolveRetryDelayMs(
        result.retryAfterHeader,
        result.data?.error?.message ?? result.rawText,
      );
      await sleepMs(delayMs);
      retryAttempt++;
      continue;
    }

    if (!result.ok) {
      const msg = result.data?.error?.message ?? `Groq API HTTP ${result.status}`;
      throw new UpstreamHttpError(msg, result.status, result.retryAfterMs);
    }

    const message = result.data?.choices?.[0]?.message;
    const content = message?.content;
    const primaryText =
      typeof content === "string"
        ? content.trim()
        : Array.isArray(content)
          ? content
              .map((part) => (typeof part?.text === "string" ? part.text : ""))
              .join("\n")
              .trim()
          : "";

    const rawText =
      primaryText ||
      (typeof message?.reasoning_content === "string" && message.reasoning_content.includes("{")
        ? message.reasoning_content.trim()
        : "") ||
      (typeof message?.reasoning === "string" && message.reasoning.includes("{")
        ? message.reasoning.trim()
        : "");

    if (!rawText) {
      throw new Error("Groq API tidak mengembalikan konten teks aksi.");
    }

    return parseAndValidateAgentAction(rawText);
  }
}

async function executeGroqRequest(
  apiKey: string,
  model: string,
  systemPrompt: string,
  userPrompt: string,
  includeResponseFormat: boolean,
  visionImageBase64?: string,
  visionMimeType?: string,
): Promise<{
  ok: boolean;
  status: number;
  rawText: string;
  data: OpenAiChatResponsePayload | null;
  retryAfterHeader: string | null;
  retryAfterMs?: number;
}> {
  const userMessageContent: unknown = visionImageBase64
    ? [
        { type: "text", text: userPrompt },
        {
          type: "image_url",
          image_url: {
            url: `data:${visionMimeType ?? "image/jpeg"};base64,${visionImageBase64}`,
            detail: "low",
          },
        },
      ]
    : userPrompt;

  const bodyPayload: Record<string, unknown> = {
    model,
    temperature: 0.1,
    max_completion_tokens: OPENAI_MAX_COMPLETION_TOKENS,
    messages: [
      { role: "system", content: systemPrompt },
      { role: "user", content: userMessageContent },
    ],
  };
  if (includeResponseFormat) {
    bodyPayload.response_format = { type: "json_object" };
  }

  const response = await fetch(GROQ_CHAT_COMPLETIONS_URL, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${apiKey}`,
    },
    body: JSON.stringify(bodyPayload),
  });

  const rawText = await response.text().catch(() => "");
  let data: OpenAiChatResponsePayload | null = null;
  try {
    data = rawText ? (JSON.parse(rawText) as OpenAiChatResponsePayload) : null;
  } catch {
    data = null;
  }

  const retryAfterHeader = response.headers.get("Retry-After");
  return {
    ok: response.ok,
    status: response.status,
    rawText,
    data,
    retryAfterHeader,
    retryAfterMs: resolveRetryDelayMs(retryAfterHeader, data?.error?.message ?? rawText),
  };
}

function shouldRetryWithoutResponseFormat(rawText: string): boolean {
  const lower = rawText.toLowerCase();
  return [
    "failed to validate json",
    "json_validate_failed",
    "failed_generation",
    "response_format",
    "json_object",
    "json mode",
    "json_mode",
    "structured output",
    "could not parse",
  ].some((kw) => lower.includes(kw));
}

function resolveRetryDelayMs(retryAfterHeader: string | null, rawBody: string): number {
  const headerMs = parseRetryAfterHeaderMs(retryAfterHeader);
  if (headerMs !== undefined) {
    return Math.min(Math.max(headerMs, 300), MAX_WORKER_RETRY_DELAY_MS);
  }

  const contextMatch = rawBody.match(
    /(?:try again in|retry(?:\s+after|\s+in)?|wait(?:\s+for)?|retryDelay["']?\s*[:=]\s*["']?)\s*(\d+(?:\.\d+)?)\s*(ms|seconds?|secs?|s\b)/i,
  );
  if (contextMatch) {
    const value = Number.parseFloat(contextMatch[1]);
    const unit = contextMatch[2].toLowerCase();
    if (Number.isFinite(value) && value > 0) {
      const ms = unit === "ms" ? Math.round(value) : Math.round(value * 1000);
      return Math.min(Math.max(ms, 300), MAX_WORKER_RETRY_DELAY_MS);
    }
  }

  const secondsMatch = rawBody.match(/(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s\b)/i);
  if (secondsMatch) {
    const seconds = Number.parseFloat(secondsMatch[1]);
    if (Number.isFinite(seconds) && seconds > 0) {
      return Math.min(Math.max(Math.round(seconds * 1000), 300), MAX_WORKER_RETRY_DELAY_MS);
    }
  }

  return DEFAULT_WORKER_RETRY_DELAY_MS;
}

function parseRetryAfterHeaderMs(headerValue: string | null): number | undefined {
  if (!headerValue) return undefined;
  const seconds = Number.parseFloat(headerValue.trim());
  if (!Number.isFinite(seconds) || seconds <= 0) return undefined;
  return Math.round(seconds * 1000);
}

function sleepMs(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function parseAndValidateAgentAction(rawText: string): AgentActionPayload {
  const candidates = extractJsonObjectCandidates(rawText);
  if (candidates.length === 0) {
    return parseSingleAgentAction(extractJsonObjectText(rawText));
  }

  let lastError: unknown;
  for (let i = candidates.length - 1; i >= 0; i--) {
    try {
      return parseSingleAgentAction(candidates[i]);
    } catch (err) {
      lastError = err;
    }
  }

  throw lastError instanceof Error
    ? lastError
    : new Error("Respons LLM bukan JSON AgentAction yang valid.");
}

function parseSingleAgentAction(jsonSlice: string): AgentActionPayload {
  let parsed: unknown;
  try {
    parsed = JSON.parse(jsonSlice);
  } catch {
    throw new Error("Respons LLM bukan JSON AgentAction yang valid.");
  }

  if (!isPlainObject(parsed)) {
    throw new Error("Respons LLM harus berupa objek JSON.");
  }

  const candidate = isPlainObject(parsed.action) ? parsed.action : parsed;

  const rawAction =
    typeof candidate.action === "string" ? candidate.action.trim().toUpperCase() : "";
  if (!ALLOWED_ACTIONS.has(rawAction as AgentActionType)) {
    throw new Error(`Nilai action '${rawAction || "empty"}' tidak valid.`);
  }

  const thought =
    typeof candidate.thought === "string" && candidate.thought.trim().length > 0
      ? candidate.thought.trim()
      : "Melanjutkan langkah berikutnya sesuai kondisi layar saat ini.";

  let targetNodeId: number | null = null;
  if (typeof candidate.targetNodeId === "number" && Number.isFinite(candidate.targetNodeId)) {
    targetNodeId = Math.trunc(candidate.targetNodeId);
  } else if (
    typeof candidate.targetNodeId === "string" &&
    /^-?\d+$/.test(candidate.targetNodeId.trim())
  ) {
    targetNodeId = Number.parseInt(candidate.targetNodeId.trim(), 10);
  }

  const text = typeof candidate.text === "string" ? candidate.text : null;
  const requiresConfirmation = Boolean(candidate.requiresConfirmation);

  return {
    thought,
    action: rawAction as AgentActionType,
    targetNodeId,
    text,
    requiresConfirmation,
  };
}

function stripReasoningAndFences(raw: string): string {
  return raw
    .replace(/<think>[\s\S]*?<\/think>/gi, "")
    .trim()
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/i, "")
    .trim();
}

function extractJsonObjectCandidates(raw: string): string[] {
  const trimmed = stripReasoningAndFences(raw);
  const candidates: string[] = [];

  let depth = 0;
  let startIdx = -1;
  let inString = false;
  let escaped = false;

  for (let i = 0; i < trimmed.length; i++) {
    const ch = trimmed[i];
    if (inString) {
      if (escaped) {
        escaped = false;
      } else if (ch === "\\") {
        escaped = true;
      } else if (ch === '"') {
        inString = false;
      }
      continue;
    }

    if (ch === '"') {
      inString = true;
    } else if (ch === "{") {
      if (depth === 0) {
        startIdx = i;
      }
      depth++;
    } else if (ch === "}") {
      if (depth > 0) {
        depth--;
        if (depth === 0 && startIdx >= 0) {
          candidates.push(trimmed.slice(startIdx, i + 1));
          startIdx = -1;
        }
      }
    }
  }

  return candidates;
}

function extractJsonObjectText(raw: string): string {
  const candidates = extractJsonObjectCandidates(raw);
  if (candidates.length > 0) {
    return candidates[candidates.length - 1];
  }
  const trimmed = stripReasoningAndFences(raw);
  const firstBrace = trimmed.indexOf("{");
  return firstBrace >= 0 ? trimmed.slice(firstBrace) : trimmed;
}

function resolveDailyLimit(rawLimit?: string): number {
  const parsed = Number.parseInt((rawLimit ?? "").trim(), 10);
  return Number.isFinite(parsed) && parsed >= 1 ? parsed : DEFAULT_DAILY_LIMIT;
}

function resolveGeminiModel(rawModel?: string): string {
  const trimmed = (rawModel ?? "").trim();
  return trimmed.length > 0 ? trimmed : DEFAULT_GEMINI_MODEL;
}

function resolveGroqModel(rawModel?: string): string {
  const trimmed = (rawModel ?? "").trim();
  return trimmed.length > 0 ? trimmed : DEFAULT_GROQ_MODEL;
}

function getUtcWindowInfo(now = new Date()): {
  dateKey: string;
  resetIso: string;
  secondsUntilReset: number;
} {
  const year = now.getUTCFullYear();
  const month = String(now.getUTCMonth() + 1).padStart(2, "0");
  const day = String(now.getUTCDate()).padStart(2, "0");
  const dateKey = `${year}-${month}-${day}`;

  const nextMidnightMs = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1);
  const secondsUntilReset = Math.max(1, Math.ceil((nextMidnightMs - now.getTime()) / 1000));
  const resetIso = new Date(nextMidnightMs).toISOString();

  return { dateKey, resetIso, secondsUntilReset };
}

function buildRateLimitKey(request: Request, dateKey: string): string {
  // Ikat kuota harian utama langsung ke IP klien (CF-Connecting-IP) agar rotasi header X-Device-Id
  // dari sisi klien tidak dapat digunakan untuk mereset batas harian 50/hari.
  const cfIp = request.headers.get("CF-Connecting-IP")?.trim();
  const forwarded = request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim();
  const rawIp = (cfIp || forwarded || "unknown")
    .toLowerCase()
    .replace(/[^a-z0-9.:_-]/g, "")
    .slice(0, 64);
  const clientIp = rawIp || "unknown";

  return `rl:${dateKey}:ip:${clientIp}`;
}

function pruneMemoryCounters(activeDateKey: string): void {
  const activePrefix = `rl:${activeDateKey}:`;
  if (lastPrunedDateKey !== activeDateKey) {
    for (const key of memoryCounters.keys()) {
      if (!key.startsWith(activePrefix)) {
        memoryCounters.delete(key);
      }
    }
    lastPrunedDateKey = activeDateKey;
  }

  if (memoryCounters.size > MAX_MEMORY_COUNTER_ENTRIES) {
    const excess = memoryCounters.size - MAX_MEMORY_COUNTER_ENTRIES;
    let removed = 0;
    for (const key of memoryCounters.keys()) {
      if (removed >= excess) break;
      memoryCounters.delete(key);
      removed++;
    }
  }
}

async function readQuotaCount(env: Env, key: string, activeDateKey: string): Promise<number> {
  pruneMemoryCounters(activeDateKey);
  const memCount = memoryCounters.get(key) ?? 0;

  if (env.RATE_LIMIT_KV) {
    try {
      const raw = await env.RATE_LIMIT_KV.get(key);
      const kvCount = raw ? Number.parseInt(raw, 10) : 0;
      const resolved = Number.isFinite(kvCount) ? Math.max(kvCount, memCount) : memCount;
      memoryCounters.set(key, resolved);
      return resolved;
    } catch {
      // Fallback ke Cache API / in-memory jika KV gagal sementara.
    }
  }

  try {
    const cache = caches.default;
    const cached = await cache.match(buildSyntheticCacheUrl(key));
    if (cached) {
      const data = (await cached.json().catch(() => null)) as { count?: number } | null;
      const cacheCount = typeof data?.count === "number" ? data.count : 0;
      const resolved = Math.max(cacheCount, memCount);
      memoryCounters.set(key, resolved);
      return resolved;
    }
  } catch {
    // Cache API mungkin tidak tersedia di lingkungan dev/test lokal tertentu.
  }

  return memCount;
}

async function writeQuotaCount(
  env: Env,
  key: string,
  count: number,
  ttlSeconds: number,
  activeDateKey: string,
): Promise<void> {
  pruneMemoryCounters(activeDateKey);
  memoryCounters.set(key, count);

  if (env.RATE_LIMIT_KV) {
    try {
      await env.RATE_LIMIT_KV.put(key, String(count), {
        expirationTtl: Math.max(60, ttlSeconds),
      });
    } catch {
      // Abaikan error tulis KV agar fallback tetap bekerja.
    }
  }

  try {
    const cache = caches.default;
    const cacheResponse = new Response(JSON.stringify({ count }), {
      headers: {
        "Content-Type": "application/json",
        "Cache-Control": `public, max-age=${Math.max(1, ttlSeconds)}`,
      },
    });
    await cache.put(buildSyntheticCacheUrl(key), cacheResponse);
  } catch {
    // Cache API opsional jika belum aktif.
  }
}

function buildSyntheticCacheUrl(key: string): string {
  return `https://rate-limit.droidpilot.internal/${encodeURIComponent(key)}`;
}

function buildRateLimitHeaders(
  limit: number,
  remaining: number,
  resetIso: string,
): Record<string, string> {
  return {
    "X-RateLimit-Limit": String(limit),
    "X-RateLimit-Remaining": String(Math.max(0, remaining)),
    "X-RateLimit-Reset": resetIso,
  };
}

function jsonResponse(
  body: unknown,
  status: number,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
