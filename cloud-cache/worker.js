const MAX_BODY_BYTES = 16384;
const MAX_LOOKUP_IDS = 100;
const MAX_REPORT_ENTRIES = 50;
const TTL_MS = 60 * 24 * 60 * 60 * 1000;
const MIN_REFRESH_MS = 24 * 60 * 60 * 1000;
const ID_RE = /^[0-9]{1,19}$/;
const CODE_RE = /^(?:[A-Z]{2}|[0-9]{3})$/;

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

    if (path === "/health" && request.method === "GET") {
      return json({ ok: true });
    }

    if (path === "/v1/lookup" && request.method === "POST") {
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
    }

    if (path === "/v1/report" && request.method === "POST") {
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

      const upsert = env.DB.prepare(
        `INSERT INTO account_locations (author_id, code, updated_at) VALUES (?, ?, ?)
         ON CONFLICT(author_id) DO UPDATE SET
           code = excluded.code,
           updated_at = excluded.updated_at
         WHERE excluded.updated_at - account_locations.updated_at > ?
            OR account_locations.code != excluded.code`
      );
      const batch = entries.map((e) => upsert.bind(e.id, e.code, now, MIN_REFRESH_MS));
      const results = await env.DB.batch(batch);
      let stored = 0;
      for (const r of results) stored += r.meta?.changes || 0;
      console.log(JSON.stringify({ event: "report", received: entries.length, stored }));
      return json({ stored });
    }

    return json({ error: "Not found" }, 404);
  },
};
