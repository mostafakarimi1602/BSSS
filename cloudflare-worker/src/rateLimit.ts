import { sha256Hex } from "./crypto.ts";
import type { D1Database } from "./types.ts";

export interface RateLimitResult {
  allowed: boolean;
  remaining: number;
  retryAfterSeconds: number;
}

/**
 * D1-backed sliding-window rate limiter keyed by hashed client IP + route bucket.
 * Does NOT persist raw IP addresses in the database.
 */
export async function checkRateLimit(params: {
  db: D1Database;
  clientIp: string;
  scope: string;
  windowSeconds: number;
  maxRequests: number;
  nowEpochSeconds?: number;
}): Promise<RateLimitResult> {
  const nowSec = params.nowEpochSeconds ?? Math.floor(Date.now() / 1000);
  const windowSec = Math.max(10, params.windowSeconds);
  const maxReq = Math.max(1, params.maxRequests);
  const windowStart = Math.floor(nowSec / windowSec) * windowSec;
  const retryAfter = Math.max(1, windowStart + windowSec - nowSec);
  const nowIso = new Date(nowSec * 1000).toISOString();

  // Hash IP + scope so raw client IPs are never stored.
  const bucketKey = await sha256Hex(`${params.scope}|${params.clientIp || "unknown"}|${windowStart}`);

  const existing = await params.db
    .prepare("SELECT request_count FROM rate_limit_buckets WHERE bucket_key = ?")
    .bind(bucketKey)
    .first<{ request_count: number }>();

  if (!existing) {
    await params.db
      .prepare(
        `INSERT INTO rate_limit_buckets (bucket_key, window_start_epoch, request_count, updated_at)
         VALUES (?, ?, 1, ?)
         ON CONFLICT(bucket_key) DO UPDATE SET
           request_count = request_count + 1,
           updated_at = excluded.updated_at`
      )
      .bind(bucketKey, windowStart, nowIso)
      .run();
    // Opportunistically prune stale windows older than 2x window
    await params.db
      .prepare("DELETE FROM rate_limit_buckets WHERE window_start_epoch < ?")
      .bind(windowStart - windowSec * 2)
      .run();

    return { allowed: true, remaining: Math.max(0, maxReq - 1), retryAfterSeconds: retryAfter };
  }

  if (existing.request_count >= maxReq) {
    return { allowed: false, remaining: 0, retryAfterSeconds: retryAfter };
  }

  await params.db
    .prepare(
      `UPDATE rate_limit_buckets
       SET request_count = request_count + 1, updated_at = ?
       WHERE bucket_key = ?`
    )
    .bind(nowIso, bucketKey)
    .run();

  return {
    allowed: true,
    remaining: Math.max(0, maxReq - (existing.request_count + 1)),
    retryAfterSeconds: retryAfter,
  };
}
