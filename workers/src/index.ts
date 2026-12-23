/**
 * 약신호등 (PillLight) — Cloudflare Workers Free-Tier Edge Proxy
 *
 * Keeps GEMINI_API_KEY and MFDS_SERVICE_KEY out of mobile binaries,
 * enforces per-device daily scan quotas, and serves cached MFDS D1 queries.
 */

export interface Env {
  PILL_LIGHT_DB: D1Database;
  GEMINI_API_KEY: string;
  MFDS_SERVICE_KEY: string;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/health") {
      return Response.json({ ok: true, service: "pill-light-edge" });
    }

    if (url.pathname === "/v1/drugs/search" && request.method === "GET") {
      const q = (url.searchParams.get("q") ?? "").trim();
      if (!q) return Response.json({ items: [] });
      const { results } = await env.PILL_LIGHT_DB.prepare(
        "SELECT item_seq, item_name, ingr_code, ingr_name, efficacy_group, one_line_efficacy, caution_tag FROM drugs WHERE item_name LIKE ?1 OR choseong LIKE ?1 LIMIT 20"
      )
        .bind(`%${q}%`)
        .all();
      return Response.json({ items: results });
    }

    if (url.pathname === "/v1/bag/parse" && request.method === "POST") {
      // TODO: enforce per-device daily quota and invoke Gemini Flash using env.GEMINI_API_KEY
      return Response.json({ status: "not_implemented_yet" }, { status: 501 });
    }

    return Response.json({ error: "not_found" }, { status: 404 });
  },

  async scheduled(_controller: ScheduledController, _env: Env): Promise<void> {
    // Nightly MFDS DUR / e약은요 / 낱알식별 / 회수폐기 delta sync into PILL_LIGHT_DB
  },
};
