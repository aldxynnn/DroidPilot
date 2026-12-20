import {
  DEFAULT_DAILY_LIMIT,
  MAX_MEMORY_COUNTER_ENTRIES,
  type Env,
} from "./types";

const memoryCounters = new Map<string, number>();
let lastPrunedDateKey = "";

export function resolveDailyLimit(rawLimit?: string): number {
  const parsed = Number.parseInt((rawLimit ?? "").trim(), 10);
  return Number.isFinite(parsed) && parsed >= 1 ? parsed : DEFAULT_DAILY_LIMIT;
}

export function getUtcWindowInfo(now = new Date()): {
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

export function buildRateLimitKey(request: Request, dateKey: string): string {
  // Tie daily quota directly to client IP (CF-Connecting-IP) so rotating X-Device-Id cannot bypass limits.
  const cfIp = request.headers.get("CF-Connecting-IP")?.trim();
  const forwarded = request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim();
  const rawIp = (cfIp || forwarded || "unknown")
    .toLowerCase()
    .replace(/[^a-z0-9.:_-]/g, "")
    .slice(0, 64);
  return `rl:${dateKey}:ip:${rawIp || "unknown"}`;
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

export async function readQuotaCount(
  env: Env,
  key: string,
  activeDateKey: string,
): Promise<number> {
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
      // Fallback to Cache API / in-memory counter if KV is temporarily unavailable.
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
    // Cache API may be unavailable in some local dev environments.
  }

  return memCount;
}

export async function writeQuotaCount(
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
      // Ignore KV write failures so Cache/memory fallback remains active.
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
    // Cache API is optional when unavailable.
  }
}

function buildSyntheticCacheUrl(key: string): string {
  return `https://rate-limit.droidpilot.internal/${encodeURIComponent(key)}`;
}

export function buildRateLimitHeaders(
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
