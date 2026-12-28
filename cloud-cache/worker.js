const MAX_BODY_BYTES = 16384;
const MAX_LOOKUP_IDS = 90;
const MAX_REPORT_ENTRIES = 50;
const TTL_MS = 60 * 24 * 60 * 60 * 1000;
const MIN_REFRESH_MS = 7 * 24 * 60 * 60 * 1000;
const RATE_WINDOW_MS = 60 * 1000;
const MAX_LOOKUPS_PER_MIN = 120;
const MAX_REPORTS_PER_MIN = 30;
const MAX_RATE_BUCKETS = 5000;
const ID_RE = /^[0-9]{1,19}$/;
const CODE_RE = /^(?:[A-Z]{2}|[0-9]{3})$/;

// Best-effort per-isolate rate limiter (complements Cloudflare WAF rules).
const rateBuckets = new Map();

function checkRateLimit(ip, kind, limit) {
  const now = Date.now();
  const key = `${kind}:${ip}`;
  let bucket = rateBuckets.get(key);
  if (!bucket || now - bucket.start >= RATE_WINDOW_MS) {
    if (bucket) rateBuckets.delete(key);
    if (rateBuckets.size >= MAX_RATE_BUCKETS) {
      const oldestKey = rateBuckets.keys().next().value;
      if (oldestKey !== undefined) rateBuckets.delete(oldestKey);
    }
    bucket = { start: now, count: 0 };
    rateBuckets.set(key, bucket);
  }
  bucket.count += 1;
  return bucket.count <= limit;
}

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Cache-Control": "no-store",
    },
  });
}

async function readJsonBody(request) {
  const len = Number(request.headers.get("content-length") || "0");
  if (len > MAX_BODY_BYTES) return { error: "Payload too large", status: 413 };
  const text = await request.text();
  if (text.length > MAX_BODY_BYTES) return { error: "Payload too large", status: 413 };
  try {
    return { data: JSON.parse(text) };
  } catch {
    return { error: "Invalid JSON", status: 400 };
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;
    const ip = request.headers.get("cf-connecting-ip") || "unknown";

    if (path === "/health" && request.method === "GET") {
      return json({ ok: true });
    }

    if (path === "/v1/lookup" && request.method === "POST") {
      if (!checkRateLimit(ip, "lookup", MAX_LOOKUPS_PER_MIN)) {
        return json({ error: "Rate limit exceeded" }, 429);
      }
      const parsed = await readJsonBody(request);
      if (parsed.error) return json({ error: parsed.error }, parsed.status);
      const rawIds = parsed.data?.ids;
      if (!Array.isArray(rawIds)) return json({ error: "ids must be an array" }, 400);

      const ids = [];
      const seen = new Set();
      for (const item of rawIds) {
        if (typeof item === "string" && ID_RE.test(item) && !seen.has(item)) {
          seen.add(item);
          ids.push(item);
          if (ids.length >= MAX_LOOKUP_IDS) break;
        }
      }
      if (ids.length === 0) return json({ locations: {} });

      try {
        const cutoff = Date.now() - TTL_MS;
        const placeholders = ids.map(() => "?").join(",");
        const stmt = env.DB.prepare(
          `SELECT author_id, code FROM account_locations WHERE author_id IN (${placeholders}) AND updated_at > ?`
        ).bind(...ids, cutoff);
        const res = await stmt.all();

        const locations = {};
        for (const row of res.results || []) {
          locations[row.author_id] = row.code;
        }
        console.log(JSON.stringify({ event: "lookup", requested: ids.length, hits: Object.keys(locations).length }));
        return json({ locations });
      } catch (err) {
        console.error(JSON.stringify({ event: "lookup_error", message: String(err) }));
        return json({ error: "Database unavailable" }, 503);
      }
    }

    if (path === "/v1/report" && request.method === "POST") {
      if (!checkRateLimit(ip, "report", MAX_REPORTS_PER_MIN)) {
        return json({ error: "Rate limit exceeded" }, 429);
      }
      const parsed = await readJsonBody(request);
      if (parsed.error) return json({ error: parsed.error }, parsed.status);
      const rawEntries = parsed.data?.entries;
      if (!Array.isArray(rawEntries)) return json({ error: "entries must be an array" }, 400);

      const now = Date.now();
      const entries = [];
      const seen = new Set();
      for (const item of rawEntries) {
        const id = item?.id;
        const code = item?.code;
        if (typeof id === "string" && ID_RE.test(id) && typeof code === "string" && CODE_RE.test(code) && !seen.has(id)) {
          seen.add(id);
          entries.push({ id, code });
          if (entries.length >= MAX_REPORT_ENTRIES) break;
        }
      }
      if (entries.length === 0) return json({ stored: 0 });

      try {
        // Prevent immediate cache poisoning: only refresh an existing row after MIN_REFRESH_MS.
        const upsert = env.DB.prepare(
          `INSERT INTO account_locations (author_id, code, updated_at) VALUES (?, ?, ?)
           ON CONFLICT(author_id) DO UPDATE SET
             code = excluded.code,
             updated_at = excluded.updated_at
           WHERE excluded.updated_at - account_locations.updated_at > ?`
        );
        const batch = entries.map((e) => upsert.bind(e.id, e.code, now, MIN_REFRESH_MS));
        const results = await env.DB.batch(batch);
        let stored = 0;
        for (const r of results) stored += r.meta?.changes || 0;
        console.log(JSON.stringify({ event: "report", received: entries.length, stored }));
        return json({ stored });
      } catch (err) {
        console.error(JSON.stringify({ event: "report_error", message: String(err) }));
        return json({ error: "Database unavailable" }, 503);
      }
    }

    return json({ error: "Not found" }, 404);
  },
};
