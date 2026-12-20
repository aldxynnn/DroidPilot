import {
  buildUserPrompt,
  planWithMultiProviderFailover,
  resolveGeminiModel,
  resolveGroqModel,
  SYSTEM_PROMPT,
  VISION_SYSTEM_PROMPT,
} from "./providers";
import {
  buildRateLimitHeaders,
  buildRateLimitKey,
  getUtcWindowInfo,
  readQuotaCount,
  resolveDailyLimit,
  writeQuotaCount,
} from "./rateLimit";
import {
  MAX_REQUEST_BODY_BYTES,
  UpstreamHttpError,
  type Env,
  type PlanRequestPayload,
} from "./types";
import { validatePlanPayload } from "./validation";

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Device-Id",
  "Access-Control-Expose-Headers":
    "X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset, Retry-After, X-LLM-Provider, X-Fallback-Reason",
};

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
      { error: "not_found", message: "Endpoint tidak ditemukan. Gunakan GET /health atau POST /v1/plan." },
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
    return jsonResponse({ error: "invalid_json", message: "Body request harus berupa JSON yang valid." }, 400);
  }

  const validationError = validatePlanPayload(rawBody);
  if (validationError) {
    return jsonResponse({ error: validationError.error, message: validationError.message }, validationError.status);
  }

  const payload = rawBody as PlanRequestPayload;
  const dailyLimit = resolveDailyLimit(env.DAILY_LIMIT);
  const windowInfo = getUtcWindowInfo();
  const rateKey = buildRateLimitKey(request, windowInfo.dateKey);
  const currentUsed = await readQuotaCount(env, rateKey, windowInfo.dateKey);

  if (currentUsed >= dailyLimit) {
    return jsonResponse(
      {
        error: "daily_quota_exceeded",
        message: `Kuota gratis harian (${dailyLimit} request/hari) sudah habis. Silakan tunggu besok (reset 00:00 UTC) atau beralih ke mode BYOK di Settings.`,
        dailyLimit,
        remaining: 0,
        resetAt: windowInfo.resetIso,
      },
      429,
      {
        ...buildRateLimitHeaders(dailyLimit, 0, windowInfo.resetIso),
        "Retry-After": String(windowInfo.secondsUntilReset),
      },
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

  try {
    const { action, provider, fallbackReason } = await planWithMultiProviderFailover({
      geminiApiKey,
      geminiModel,
      groqApiKey,
      groqModel,
      visionSystemPrompt: hasVisionImage || hasVisionMarks ? VISION_SYSTEM_PROMPT : SYSTEM_PROMPT,
      visionUserPrompt: buildUserPrompt(payload, { includeVisionContext: hasVisionImage || hasVisionMarks, visionDegradedToTextOnly: false }),
      textOnlyUserPrompt: buildUserPrompt(payload, { includeVisionContext: false, visionDegradedToTextOnly: hasVisionImage }),
      visionImageBase64,
      visionMimeType,
    });

    // Decrement daily quota only after an upstream provider returns a valid action.
    const latestUsed = await readQuotaCount(env, rateKey, windowInfo.dateKey);
    const nextUsed = Math.max(currentUsed, latestUsed) + 1;
    await writeQuotaCount(env, rateKey, nextUsed, windowInfo.secondsUntilReset, windowInfo.dateKey);
    const remaining = Math.max(0, dailyLimit - nextUsed);

    const extraHeaders: Record<string, string> = {
      ...buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso),
      "X-LLM-Provider": provider,
    };
    if (fallbackReason) {
      extraHeaders["X-Fallback-Reason"] = fallbackReason.replace(/[^\x20-\x7E]/g, " ");
    }
    return jsonResponse(action, 200, extraHeaders);
  } catch (error) {
    const upstreamStatus =
      error instanceof UpstreamHttpError && (error.status === 429 || error.status === 503) ? error.status : 502;
    const message = error instanceof Error ? error.message : "Terjadi kesalahan saat memanggil provider LLM.";
    const remaining = Math.max(0, dailyLimit - currentUsed);
    const errorHeaders: Record<string, string> = {
      ...buildRateLimitHeaders(dailyLimit, remaining, windowInfo.resetIso),
    };
    if (error instanceof UpstreamHttpError && error.retryAfterMs) {
      errorHeaders["Retry-After"] = String(Math.max(1, Math.ceil(error.retryAfterMs / 1000)));
    }
    return jsonResponse({ error: "upstream_llm_error", message }, upstreamStatus, errorHeaders);
  }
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
