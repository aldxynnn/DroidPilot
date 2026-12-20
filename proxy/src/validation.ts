import {
  ALLOWED_ACTIONS,
  ALLOWED_VISION_MIME_TYPES,
  MAX_GOAL_LENGTH,
  MAX_NODES_PER_SCREEN,
  MAX_VISION_IMAGE_BASE64_LENGTH,
  MAX_VISION_MARKS,
  type AgentActionPayload,
  type AgentActionType,
  type PayloadValidationError,
} from "./types";

export function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function validatePlanPayload(raw: unknown): PayloadValidationError | null {
  if (!isPlainObject(raw)) {
    return { status: 400, error: "invalid_payload", message: "Payload harus berupa objek JSON." };
  }

  const goal = raw.goal;
  if (typeof goal !== "string" || goal.trim().length === 0) {
    return { status: 400, error: "invalid_payload", message: "Field 'goal' wajib berupa string tidak kosong." };
  }
  if (goal.length > MAX_GOAL_LENGTH) {
    return { status: 400, error: "invalid_payload", message: `Field 'goal' melebihi batas ${MAX_GOAL_LENGTH} karakter.` };
  }

  const screen = raw.screen;
  if (!isPlainObject(screen)) {
    return { status: 400, error: "invalid_payload", message: "Field 'screen' wajib berupa objek CompressedScreen." };
  }
  if (typeof screen.packageName !== "string" || screen.packageName.trim().length === 0) {
    return { status: 400, error: "invalid_payload", message: "Field 'screen.packageName' wajib berupa string." };
  }
  if (typeof screen.screenHash !== "string") {
    return { status: 400, error: "invalid_payload", message: "Field 'screen.screenHash' wajib berupa string." };
  }
  if (!Array.isArray(screen.nodes)) {
    return { status: 400, error: "invalid_payload", message: "Field 'screen.nodes' wajib berupa array." };
  }
  if (screen.nodes.length > MAX_NODES_PER_SCREEN) {
    return {
      status: 400,
      error: "invalid_payload",
      message: `Jumlah node layar (${screen.nodes.length}) melebihi batas ${MAX_NODES_PER_SCREEN}.`,
    };
  }

  if (raw.history !== undefined && !Array.isArray(raw.history)) {
    return { status: 400, error: "invalid_payload", message: "Field 'history' harus berupa array jika disertakan." };
  }

  const visionError = validateVisionFields(raw);
  if (visionError) return visionError;

  return null;
}

function validateVisionFields(raw: Record<string, unknown>): PayloadValidationError | null {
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
      return { status: 400, error: "invalid_payload", message: "Field 'visionMimeType' harus berupa string jika disertakan." };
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
      return { status: 400, error: "invalid_payload", message: "Field 'visionMarks' harus berupa array jika disertakan." };
    }
    if (raw.visionMarks.length > MAX_VISION_MARKS) {
      return {
        status: 400,
        error: "invalid_payload",
        message: `Jumlah 'visionMarks' (${raw.visionMarks.length}) melebihi batas maksimal ${MAX_VISION_MARKS}.`,
      };
    }
    for (let i = 0; i < raw.visionMarks.length; i++) {
      const err = validateVisionMarkItem(raw.visionMarks[i], i);
      if (err) return err;
    }
  }

  return null;
}

function validateVisionMarkItem(item: unknown, index: number): PayloadValidationError | null {
  if (!isPlainObject(item)) {
    return { status: 400, error: "invalid_payload", message: `Item 'visionMarks[${index}]' harus berupa objek.` };
  }
  if (typeof item.markId !== "number" || !Number.isInteger(item.markId) || item.markId < 0) {
    return { status: 400, error: "invalid_payload", message: `Item 'visionMarks[${index}].markId' wajib berupa integer >= 0.` };
  }
  if (item.label !== undefined && item.label !== null && typeof item.label !== "string") {
    return { status: 400, error: "invalid_payload", message: `Item 'visionMarks[${index}].label' harus berupa string jika disertakan.` };
  }
  if (item.bounds !== undefined && item.bounds !== null) {
    const validBounds =
      Array.isArray(item.bounds) &&
      (item.bounds.length === 0 ||
        (item.bounds.length === 4 && item.bounds.every((coord) => typeof coord === "number" && Number.isFinite(coord))));
    if (!validBounds) {
      return {
        status: 400,
        error: "invalid_payload",
        message: `Item 'visionMarks[${index}].bounds' harus berupa array 4 angka [l,t,r,b] jika disertakan.`,
      };
    }
  }
  if (item.centerX !== undefined && item.centerX !== null && (typeof item.centerX !== "number" || !Number.isFinite(item.centerX))) {
    return { status: 400, error: "invalid_payload", message: `Item 'visionMarks[${index}].centerX' harus berupa angka jika disertakan.` };
  }
  if (item.centerY !== undefined && item.centerY !== null && (typeof item.centerY !== "number" || !Number.isFinite(item.centerY))) {
    return { status: 400, error: "invalid_payload", message: `Item 'visionMarks[${index}].centerY' harus berupa angka jika disertakan.` };
  }
  return null;
}

export function parseAndValidateAgentAction(rawText: string): AgentActionPayload {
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
  const rawAction = typeof candidate.action === "string" ? candidate.action.trim().toUpperCase() : "";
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
  } else if (typeof candidate.targetNodeId === "string" && /^-?\d+$/.test(candidate.targetNodeId.trim())) {
    targetNodeId = Number.parseInt(candidate.targetNodeId.trim(), 10);
  }

  return {
    thought,
    action: rawAction as AgentActionType,
    targetNodeId,
    text: typeof candidate.text === "string" ? candidate.text : null,
    requiresConfirmation: Boolean(candidate.requiresConfirmation),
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
      if (escaped) escaped = false;
      else if (ch === "\\") escaped = true;
      else if (ch === '"') inString = false;
      continue;
    }
    if (ch === '"') {
      inString = true;
    } else if (ch === "{") {
      if (depth === 0) startIdx = i;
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
