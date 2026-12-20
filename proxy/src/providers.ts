import {
  ALLOWED_ACTIONS,
  DEFAULT_GEMINI_MODEL,
  DEFAULT_GROQ_MODEL,
  DEFAULT_WORKER_RETRY_DELAY_MS,
  GEMINI_COOLDOWN_MS,
  GEMINI_TIMEOUT_MS,
  GROQ_CHAT_COMPLETIONS_URL,
  MAX_HISTORY_STEPS,
  MAX_UPSTREAM_RETRIES,
  MAX_VISION_MARKS,
  MAX_WORKER_RETRY_DELAY_MS,
  OPENAI_MAX_COMPLETION_TOKENS,
  UpstreamHttpError,
  type AgentActionPayload,
  type CompressedScreenPayload,
  type GeminiResponsePayload,
  type OpenAiChatResponsePayload,
  type PlanRequestPayload,
  type UiNodePayload,
  type VisionMarkPayload,
} from "./types";
import { parseAndValidateAgentAction } from "./validation";

export const SYSTEM_PROMPT = `You are DroidPilot, an Android UI execution agent.
Your job is to complete the user's goal step by step by observing the current Android screen's compressed UI tree and outputting EXACTLY ONE JSON action.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Keep "thought" concise (under 15 words) for low latency. Never wrap JSON in markdown code fences.
3. Only reference a targetNodeId that exists in the current "nodes" array.
4. SAFETY FIRST: Before clicking any button related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. NAVIGATION & LOOP RECOVERY: If you are on a sub-page of an app (e.g., has a Back/Navigate up button like Modes, Connected devices, or Do Not Disturb) and the target menu is not visible, press "BACK" immediately — do NOT alternate SCROLL_DOWN and SCROLL_UP on the same sub-page. Repeat BACK until you reach the main menu. If the previous 2 steps did not change screenHash, do NOT repeat the exact same action.
6. When the goal is achieved, return action "DONE" with a clear, concise summary in "text" (in the same language as the user's goal).`;

export const VISION_SYSTEM_PROMPT = `You are DroidPilot Vision Set-of-Mark (SoM) Fallback Agent for Android.
The Accessibility UI tree on this screen may be sparse, opaque (WebView/Canvas), or text-only recovery failed.
You are given an annotated Android screenshot overlaid with numbered markers [1], [2], [3], ... along with the Set-of-Mark marker legend.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never wrap JSON in markdown code fences or add extra commentary.
3. When Set-of-Mark markers are provided, set "targetNodeId" to the EXACT integer marker number [N] from the Set-of-Mark legend. If no marker applies, reference an ID from "nodes" or use null for non-target actions.
4. SAFETY FIRST: Before clicking any visual element related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, OTP/PIN, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. LOOP RECOVERY: If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action. Try scrolling, going BACK, or return "FAIL" with a clear reason.
6. When the goal is achieved, return action "DONE" with a clear, concise summary in "text" (in the same language as the user's goal).`;

const AGENT_ACTION_RESPONSE_SCHEMA = {
  type: "OBJECT",
  properties: {
    thought: { type: "STRING" },
    action: { type: "STRING", enum: Array.from(ALLOWED_ACTIONS) },
    targetNodeId: { type: "INTEGER", nullable: true },
    text: { type: "STRING", nullable: true },
    requiresConfirmation: { type: "BOOLEAN" },
  },
  required: ["thought", "action", "targetNodeId", "text", "requiresConfirmation"],
};

export function resolveGeminiModel(rawModel?: string): string {
  const trimmed = (rawModel ?? "").trim();
  return trimmed.length > 0 ? trimmed : DEFAULT_GEMINI_MODEL;
}

export function resolveGroqModel(rawModel?: string): string {
  const trimmed = (rawModel ?? "").trim();
  return trimmed.length > 0 ? trimmed : DEFAULT_GROQ_MODEL;
}

export function buildUserPrompt(
  payload: PlanRequestPayload,
  options: { includeVisionContext: boolean; visionDegradedToTextOnly: boolean } = {
    includeVisionContext: false,
    visionDegradedToTextOnly: false,
  },
): string {
  const recentHistory = Array.isArray(payload.history) ? payload.history.slice(-MAX_HISTORY_STEPS) : [];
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
            const targetPart = typeof item.targetNodeId === "number" ? ` targetNodeId=${item.targetNodeId}` : "";
            const textPart = typeof item.text === "string" ? ` text=${JSON.stringify(item.text)}` : "";
            const outcome = item.succeeded === false ? ` [FAILED: ${item.errorMessage ?? "execution error"}]` : "";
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

  const compactNodes: UiNodePayload[] = payload.screen.nodes.map((node) => {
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
    sections.push(`SET-OF-MARK MARKERS ([N] corresponds to targetNodeId=N):\n${formatVisionMarksLegend(payload.visionMarks)}`);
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

function formatVisionMarksLegend(marks: VisionMarkPayload[]): string {
  return marks
    .slice(0, MAX_VISION_MARKS)
    .map((mark) => {
      const kind = mark.isSyntheticGrid ? "grid" : typeof mark.sourceNodeId === "number" ? `node#${mark.sourceNodeId}` : "visual";
      const labelPart = typeof mark.label === "string" && mark.label.trim().length > 0 ? ` '${mark.label.trim().slice(0, 64)}'` : "";
      const bounds = Array.isArray(mark.bounds) && mark.bounds.length === 4 ? mark.bounds : null;
      const cx = typeof mark.centerX === "number" && Number.isFinite(mark.centerX)
        ? Math.round(mark.centerX)
        : bounds ? Math.round((bounds[0] + bounds[2]) / 2) : null;
      const cy = typeof mark.centerY === "number" && Number.isFinite(mark.centerY)
        ? Math.round(mark.centerY)
        : bounds ? Math.round((bounds[1] + bounds[3]) / 2) : null;
      const centerPart = cx !== null && cy !== null ? ` center=(${cx},${cy})` : "";
      const boundsPart = bounds ? ` bounds=[${bounds.join(",")}]` : "";
      return `[${mark.markId}] (${kind}${labelPart})${centerPart}${boundsPart}`;
    })
    .join("\n");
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

let geminiCooldownUntilMs = 0;

export async function planWithMultiProviderFailover(params: {
  geminiApiKey?: string;
  geminiModel: string;
  groqApiKey?: string;
  groqModel: string;
  visionSystemPrompt: string;
  visionUserPrompt: string;
  textOnlyUserPrompt: string;
  visionImageBase64?: string;
  visionMimeType?: string;
}): Promise<{ action: AgentActionPayload; provider: "gemini" | "groq"; fallbackReason?: string }> {
  const { geminiApiKey, geminiModel, groqApiKey, groqModel, visionSystemPrompt, visionUserPrompt, textOnlyUserPrompt, visionImageBase64, visionMimeType } = params;
  const hasVisionImage = Boolean(visionImageBase64);
  const now = Date.now();
  const skipGeminiForCooldown = Boolean(groqApiKey) && !hasVisionImage && now < geminiCooldownUntilMs;

  if (geminiApiKey && !skipGeminiForCooldown) {
    try {
      const action = await callGeminiPlanner(
        geminiApiKey,
        geminiModel,
        hasVisionImage ? visionSystemPrompt : SYSTEM_PROMPT,
        hasVisionImage ? visionUserPrompt : textOnlyUserPrompt,
        visionImageBase64,
        visionMimeType,
      );
      geminiCooldownUntilMs = 0;
      return { action, provider: "gemini" };
    } catch (err) {
      const isTransientOutage =
        (err instanceof UpstreamHttpError && (err.status === 429 || err.status === 503)) ||
        (err instanceof Error && /timeout|abort|high demand/i.test(err.message));
      if (isTransientOutage) {
        geminiCooldownUntilMs = Date.now() + GEMINI_COOLDOWN_MS;
      }
      if (groqApiKey) {
        const fallbackReason = err instanceof Error ? err.message.slice(0, 120) : "gemini_error";
        const canGroqUseVision = hasVisionImage && isGroqVisionCapableModel(groqModel);
        const action = await callGroqPlanner(
          groqApiKey,
          groqModel,
          canGroqUseVision ? visionSystemPrompt : SYSTEM_PROMPT,
          canGroqUseVision ? visionUserPrompt : textOnlyUserPrompt,
          canGroqUseVision ? visionImageBase64 : undefined,
          canGroqUseVision ? visionMimeType : undefined,
        );
        return { action, provider: "groq", fallbackReason };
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
    return {
      action,
      provider: "groq",
      fallbackReason: skipGeminiForCooldown ? "gemini_cooldown_active" : undefined,
    };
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
  const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;
  const userParts: Array<Record<string, unknown>> = [{ text: userPrompt }];
  if (visionImageBase64) {
    userParts.push({ inline_data: { mime_type: visionMimeType ?? "image/jpeg", data: visionImageBase64 } });
  }

  let includeThinkingLow = model.trim().toLowerCase().startsWith("gemini-3");
  while (true) {
    const generationConfig: Record<string, unknown> = {
      temperature: 0.1,
      responseMimeType: "application/json",
      responseSchema: AGENT_ACTION_RESPONSE_SCHEMA,
    };
    if (includeThinkingLow) {
      generationConfig.thinkingConfig = { thinkingLevel: "LOW" };
    }

    const response = await fetch(endpoint, {
      method: "POST",
      signal: AbortSignal.timeout(GEMINI_TIMEOUT_MS),
      headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
      body: JSON.stringify({
        system_instruction: { parts: [{ text: systemPrompt }] },
        contents: [{ role: "user", parts: userParts }],
        generationConfig,
      }),
    });

    const rawBodyText = await response.text().catch(() => "");
    let data: GeminiResponsePayload | null = null;
    try {
      data = rawBodyText ? (JSON.parse(rawBodyText) as GeminiResponsePayload) : null;
    } catch {
      data = null;
    }

    if (
      response.status === 400 &&
      includeThinkingLow &&
      /thinkingconfig|thinkinglevel/i.test(rawBodyText)
    ) {
      includeThinkingLow = false;
      continue;
    }

    if (!response.ok) {
      const upstreamMsg = data?.error?.message ?? `Gemini API HTTP ${response.status}`;
      throw new UpstreamHttpError(upstreamMsg, response.status, resolveRetryDelayMs(response.headers.get("Retry-After"), upstreamMsg || rawBodyText));
    }

    const parts = data?.candidates?.[0]?.content?.parts ?? [];
    const rawText = parts.filter((part) => part.thought !== true && typeof part.text === "string").map((part) => part.text ?? "").join("\n").trim();
    if (!rawText) throw new Error("Gemini API tidak mengembalikan konten teks aksi.");
    return parseAndValidateAgentAction(rawText);
  }
}

function isReasoningOpenAiModel(model: string): boolean {
  const normalized = model.trim().toLowerCase();
  return (
    normalized.includes("gpt-oss") ||
    normalized.includes("deepseek-r1") ||
    normalized.includes("qwen3")
  );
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
  let includeReasoningEffort = isReasoningOpenAiModel(model);
  let retryAttempt = 0;
  let emptyRetries = 0;

  while (true) {
    const result = await executeGroqRequest(
      apiKey,
      model,
      systemPrompt,
      userPrompt,
      includeResponseFormat,
      includeReasoningEffort,
      visionImageBase64,
      visionMimeType,
    );
    if (result.status === 400 && includeReasoningEffort && /reasoning_effort/i.test(result.rawText)) {
      includeReasoningEffort = false;
      continue;
    }
    if (result.status === 400 && includeResponseFormat && shouldRetryWithoutResponseFormat(result.rawText)) {
      includeResponseFormat = false;
      continue;
    }
    if ((result.status === 429 || result.status === 503) && retryAttempt < MAX_UPSTREAM_RETRIES) {
      await sleepMs(resolveRetryDelayMs(result.retryAfterHeader, result.data?.error?.message ?? result.rawText));
      retryAttempt++;
      continue;
    }
    if (!result.ok) {
      throw new UpstreamHttpError(result.data?.error?.message ?? `Groq API HTTP ${result.status}`, result.status, result.retryAfterMs);
    }

    const message = result.data?.choices?.[0]?.message;
    const content = message?.content;
    const primaryText =
      typeof content === "string"
        ? content.trim()
        : Array.isArray(content) ? content.map((part) => (typeof part?.text === "string" ? part.text : "")).join("\n").trim() : "";
    const rawText =
      primaryText ||
      (typeof message?.reasoning_content === "string" && message.reasoning_content.includes("{") ? message.reasoning_content.trim() : "") ||
      (typeof message?.reasoning === "string" && message.reasoning.includes("{") ? message.reasoning.trim() : "");

    if (!rawText) {
      if (emptyRetries < 1) {
        emptyRetries++;
        includeResponseFormat = false;
        continue;
      }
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
  includeReasoningEffort: boolean,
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
        { type: "image_url", image_url: { url: `data:${visionMimeType ?? "image/jpeg"};base64,${visionImageBase64}`, detail: "low" } },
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
  if (includeResponseFormat) bodyPayload.response_format = { type: "json_object" };
  if (includeReasoningEffort) bodyPayload.reasoning_effort = "low";

  const response = await fetch(GROQ_CHAT_COMPLETIONS_URL, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${apiKey}` },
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
  const headerSeconds = retryAfterHeader ? Number.parseFloat(retryAfterHeader.trim()) : NaN;
  if (Number.isFinite(headerSeconds) && headerSeconds > 0) {
    return Math.min(Math.max(Math.round(headerSeconds * 1000), 300), MAX_WORKER_RETRY_DELAY_MS);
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

function sleepMs(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}
