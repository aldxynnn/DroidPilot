export interface Env {
  GEMINI_API_KEY?: string;
  GEMINI_MODEL?: string;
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

interface PlanRequestPayload {
  goal: string;
  screen: CompressedScreenPayload;
  history?: StepHistoryPayload[];
  currentStep?: number;
  maxSteps?: number;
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

const DEFAULT_DAILY_LIMIT = 20;
const DEFAULT_GEMINI_MODEL = "gemini-2.5-flash";
const MAX_GOAL_LENGTH = 2000;
const MAX_NODES_PER_SCREEN = 150;
const MAX_HISTORY_STEPS = 5;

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
    "X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset, Retry-After",
};

// Mirror in-memory rate limit per isolate sebagai fallback tambahan selain KV/Cache API.
const memoryCounters = new Map<string, number>();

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
  const windowInfo = getUtcWindowInfo();
  const rateKey = buildRateLimitKey(request, windowInfo.dateKey);
  const used = await readQuotaCount(env, rateKey);
  const remaining = Math.max(0, dailyLimit - used);

  return jsonResponse(
    {
      ok: true,
      service: "droidpilot-proxy",
      model,
      configured: Boolean(env.GEMINI_API_KEY?.trim()),
      dailyLimit,
      remaining,
      resetAt: windowInfo.resetIso,
    },
    200,
    buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso),
  );
}

async function handlePlan(request: Request, env: Env): Promise<Response> {
  const apiKey = env.GEMINI_API_KEY?.trim();
  if (!apiKey) {
    return jsonResponse(
      {
        error: "proxy_not_configured",
        message:
          "GEMINI_API_KEY belum disetel pada Cloudflare Worker Secret. Jalankan `npx wrangler secret put GEMINI_API_KEY` lalu coba lagi.",
      },
      503,
    );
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
        error: "invalid_payload",
        message: validationError,
      },
      400,
    );
  }

  const payload = rawBody as PlanRequestPayload;
  const dailyLimit = resolveDailyLimit(env.DAILY_LIMIT);
  const windowInfo = getUtcWindowInfo();
  const rateKey = buildRateLimitKey(request, windowInfo.dateKey);
  const currentUsed = await readQuotaCount(env, rateKey);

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

  const nextUsed = currentUsed + 1;
  await writeQuotaCount(env, rateKey, nextUsed, windowInfo.secondsUntilReset);
  const remaining = Math.max(0, dailyLimit - nextUsed);
  const rateHeaders = buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso);

  const model = resolveGeminiModel(env.GEMINI_MODEL);
  const userPrompt = buildUserPrompt(payload);

  try {
    const action = await callGeminiPlanner(apiKey, model, userPrompt);
    return jsonResponse(action, 200, rateHeaders);
  } catch (error) {
    const message =
      error instanceof Error ? error.message : "Terjadi kesalahan saat memanggil Gemini API.";
    return jsonResponse(
      {
        error: "upstream_llm_error",
        message,
      },
      502,
      rateHeaders,
    );
  }
}

function validatePlanPayload(raw: unknown): string | null {
  if (!isPlainObject(raw)) {
    return "Payload harus berupa objek JSON.";
  }

  const goal = raw.goal;
  if (typeof goal !== "string" || goal.trim().length === 0) {
    return "Field 'goal' wajib berupa string tidak kosong.";
  }
  if (goal.length > MAX_GOAL_LENGTH) {
    return `Field 'goal' melebihi batas ${MAX_GOAL_LENGTH} karakter.`;
  }

  const screen = raw.screen;
  if (!isPlainObject(screen)) {
    return "Field 'screen' wajib berupa objek CompressedScreen.";
  }
  if (typeof screen.packageName !== "string" || screen.packageName.trim().length === 0) {
    return "Field 'screen.packageName' wajib berupa string.";
  }
  if (typeof screen.screenHash !== "string") {
    return "Field 'screen.screenHash' wajib berupa string.";
  }
  if (!Array.isArray(screen.nodes)) {
    return "Field 'screen.nodes' wajib berupa array.";
  }
  if (screen.nodes.length > MAX_NODES_PER_SCREEN) {
    return `Jumlah node layar (${screen.nodes.length}) melebihi batas ${MAX_NODES_PER_SCREEN}.`;
  }

  if (raw.history !== undefined && !Array.isArray(raw.history)) {
    return "Field 'history' harus berupa array jika disertakan.";
  }

  return null;
}

function buildUserPrompt(payload: PlanRequestPayload): string {
  const recentHistory = Array.isArray(payload.history)
    ? payload.history.slice(-MAX_HISTORY_STEPS)
    : [];

  const stepLine =
    typeof payload.currentStep === "number" && typeof payload.maxSteps === "number"
      ? `CURRENT PROGRESS: Step ${payload.currentStep} of ${payload.maxSteps}`
      : "CURRENT PROGRESS: Active task";

  const historyLines =
    recentHistory.length === 0
      ? "RECENT HISTORY (last 5 steps): None yet."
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

  const compactScreen: CompressedScreenPayload = {
    packageName: payload.screen.packageName,
    timestamp: payload.screen.timestamp,
    screenHash: payload.screen.screenHash,
    nodes: payload.screen.nodes,
  };

  return [
    `USER GOAL: ${payload.goal.trim()}`,
    stepLine,
    historyLines + stuckNotice,
    `CURRENT SCREEN JSON:\n${JSON.stringify(compactScreen)}`,
    "Return EXACTLY ONE valid JSON AgentAction object.",
  ].join("\n\n");
}

async function callGeminiPlanner(
  apiKey: string,
  model: string,
  userPrompt: string,
): Promise<AgentActionPayload> {
  const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(
    model,
  )}:generateContent`;

  const response = await fetch(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": apiKey,
    },
    body: JSON.stringify({
      system_instruction: {
        parts: [{ text: SYSTEM_PROMPT }],
      },
      contents: [
        {
          role: "user",
          parts: [{ text: userPrompt }],
        },
      ],
      generationConfig: {
        temperature: 0.1,
        responseMimeType: "application/json",
        responseSchema: AGENT_ACTION_RESPONSE_SCHEMA,
      },
    }),
  });

  const data = (await response.json().catch(() => null)) as GeminiResponsePayload | null;
  if (!response.ok) {
    const upstreamMsg = data?.error?.message ?? `Gemini API HTTP ${response.status}`;
    throw new Error(upstreamMsg);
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

function parseAndValidateAgentAction(rawText: string): AgentActionPayload {
  const jsonSlice = extractJsonObjectText(rawText);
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

function extractJsonObjectText(raw: string): string {
  const trimmed = raw
    .trim()
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/i, "")
    .trim();

  const firstBrace = trimmed.indexOf("{");
  if (firstBrace < 0) return trimmed;

  let depth = 0;
  let inString = false;
  let escaped = false;

  for (let i = firstBrace; i < trimmed.length; i++) {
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
      depth++;
    } else if (ch === "}") {
      depth--;
      if (depth === 0) {
        return trimmed.slice(firstBrace, i + 1);
      }
    }
  }

  return trimmed.slice(firstBrace);
}

function resolveDailyLimit(rawLimit?: string): number {
  const parsed = Number.parseInt((rawLimit ?? "").trim(), 10);
  return Number.isFinite(parsed) && parsed >= 1 ? parsed : DEFAULT_DAILY_LIMIT;
}

function resolveGeminiModel(rawModel?: string): string {
  const trimmed = (rawModel ?? "").trim();
  return trimmed.length > 0 ? trimmed : DEFAULT_GEMINI_MODEL;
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
  const rawDeviceId = (request.headers.get("X-Device-Id") ?? "anonymous")
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_-]/g, "")
    .slice(0, 64);
  const deviceId = rawDeviceId || "anonymous";

  const cfIp = request.headers.get("CF-Connecting-IP")?.trim();
  const forwarded = request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim();
  const rawIp = (cfIp || forwarded || "unknown")
    .toLowerCase()
    .replace(/[^a-z0-9.:_-]/g, "")
    .slice(0, 64);
  const clientIp = rawIp || "unknown";

  return `rl:${dateKey}:${deviceId}:${clientIp}`;
}

async function readQuotaCount(env: Env, key: string): Promise<number> {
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
): Promise<void> {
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
