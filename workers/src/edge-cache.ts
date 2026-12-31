/**
 * Same-origin Cloudflare Edge Cache wrapper (`caches.default`).
 *
 * - Keeps cache keys strictly on the active zone origin under `/__edge_cache/<version>/...`.
 * - Never includes per-device headers or credentials in cache keys.
 * - Always strips `public, max-age` from responses returned to clients (`private, no-store`)
 *   so native mobile HTTP caches (e.g. iOS NSURLSession URLCache) never pin stale payloads.
 */

export const EDGE_CACHE_SCHEMA_VERSION = "v4";
export const SEARCH_CACHE_TTL_SECONDS = 21_600;
export const NEGATIVE_SEARCH_CACHE_TTL_SECONDS = 300;
export const ENRICH_CACHE_TTL_SECONDS = 21_600;

function getDefaultEdgeCache(): Cache | null {
  if (typeof caches === "undefined") return null;
  const defaultCache = (caches as unknown as { default?: Cache }).default;
  return defaultCache ?? null;
}

export function buildEdgeCacheKey(
  requestUrl: string,
  path: string,
  params: Record<string, string>,
): Request {
  const origin = new URL(requestUrl).origin;
  const normalizedPath = path.startsWith("/") ? path : `/${path}`;
  const cacheUrl = new URL(`/__edge_cache/${EDGE_CACHE_SCHEMA_VERSION}${normalizedPath}`, origin);
  for (const key of Object.keys(params).sort()) {
    cacheUrl.searchParams.set(key, params[key]);
  }
  return new Request(cacheUrl.toString(), { method: "GET" });
}

export async function matchEdgeCache(key: Request): Promise<Response | null> {
  const edgeCache = getDefaultEdgeCache();
  if (!edgeCache) return null;
  let cached: Response | undefined;
  try {
    cached = await edgeCache.match(key);
  } catch (err) {
    console.error(
      JSON.stringify({
        event: "edge_cache_match_error",
        path: new URL(key.url).pathname,
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return null;
  }
  if (!cached) return null;
  const bodyText = await cached.text();
  return new Response(bodyText, {
    status: cached.status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "private, no-store",
      "X-Content-Type-Options": "nosniff",
      "X-Edge-Cache": "HIT",
    },
  });
}

export function putEdgeCache(
  ctx: ExecutionContext,
  key: Request,
  body: unknown,
  ttlSeconds: number,
): void {
  const edgeCache = getDefaultEdgeCache();
  if (!edgeCache || ttlSeconds <= 0) return;
  const cacheRes = new Response(JSON.stringify(body), {
    status: 200,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": `public, max-age=${ttlSeconds}`,
      "X-Content-Type-Options": "nosniff",
    },
  });
  ctx.waitUntil(
    edgeCache.put(key, cacheRes).catch((err) => {
      console.error(
        JSON.stringify({
          event: "edge_cache_put_error",
          path: new URL(key.url).pathname,
          error: err instanceof Error ? err.message : String(err),
        }),
      );
    }),
  );
}
