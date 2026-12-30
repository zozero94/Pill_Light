/**
 * Device-bound HMAC-SHA256 correction token helper for `/v1/ocr/corrections`.
 *
 * - Binds issued drug names to a truncated device ID hash so tokens cannot be replayed across devices.
 * - Filters out likely PII/non-drug strings before signing (single source of truth in `verifier.ts`).
 * - Caches imported CryptoKey promises per secret and never throws during issuance.
 */

import { isLikelyPiiOrNonDrugName } from "./verifier";

export const CORRECTION_TOKEN_TTL_MS = 60 * 60 * 1000;
export const MIN_CORRECTION_SECRET_LENGTH = 32;
export const MAX_CORRECTION_TOKEN_LENGTH = 2048;
const DEVICE_BINDING_PREFIX_LEN = 16;
const MAX_HMAC_KEY_CACHE_SIZE = 4;

const TEXT_ENCODER = new TextEncoder();
const TEXT_DECODER = new TextDecoder();
const hmacKeyCache = new Map<string, Promise<CryptoKey>>();

function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function base64UrlDecode(encoded: string): Uint8Array | null {
  if (!/^[A-Za-z0-9_-]+$/.test(encoded)) return null;
  const padded = encoded
    .replace(/-/g, "+")
    .replace(/_/g, "/")
    .padEnd(Math.ceil(encoded.length / 4) * 4, "=");
  try {
    const binary = atob(padded);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i += 1) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  } catch {
    return null;
  }
}

function getHmacKey(secret: string): Promise<CryptoKey> {
  const existing = hmacKeyCache.get(secret);
  if (existing) return existing;
  const keyPromise = crypto.subtle
    .importKey(
      "raw",
      TEXT_ENCODER.encode(secret),
      { name: "HMAC", hash: "SHA-256" },
      false,
      ["sign", "verify"],
    )
    .catch((err) => {
      if (hmacKeyCache.get(secret) === keyPromise) {
        hmacKeyCache.delete(secret);
      }
      throw err;
    });
  if (hmacKeyCache.size >= MAX_HMAC_KEY_CACHE_SIZE) {
    const oldestKey = hmacKeyCache.keys().next().value;
    if (oldestKey !== undefined) hmacKeyCache.delete(oldestKey);
  }
  hmacKeyCache.set(secret, keyPromise);
  return keyPromise;
}

export async function issueCorrectionToken(
  secret: string | undefined,
  deviceIdHash: string,
  names: string[],
  nowMs: number = Date.now(),
): Promise<string | null> {
  if (!secret || secret.length < MIN_CORRECTION_SECRET_LENGTH) {
    if (secret && secret.length > 0) {
      console.warn(
        JSON.stringify({
          event: "correction_token_secret_invalid",
          reason: "too_short",
        }),
      );
    }
    return null;
  }
  const devicePrefix = deviceIdHash.slice(0, DEVICE_BINDING_PREFIX_LEN);
  if (!devicePrefix) return null;

  const seen = new Set<string>();
  const normalizedNames: string[] = [];
  for (const raw of names) {
    const clean = raw.normalize("NFC").trim().slice(0, 80);
    if (!clean || seen.has(clean) || isLikelyPiiOrNonDrugName(clean)) continue;
    seen.add(clean);
    normalizedNames.push(clean);
    if (normalizedNames.length >= 16) break;
  }
  if (normalizedNames.length === 0) return null;

  try {
    const payloadBytes = TEXT_ENCODER.encode(
      JSON.stringify({
        d: devicePrefix,
        n: normalizedNames,
        exp: nowMs + CORRECTION_TOKEN_TTL_MS,
      }),
    );
    const payloadB64 = base64UrlEncode(payloadBytes);
    const key = await getHmacKey(secret);
    const sigBuf = await crypto.subtle.sign("HMAC", key, TEXT_ENCODER.encode(payloadB64));
    const sigB64 = base64UrlEncode(new Uint8Array(sigBuf));
    return `${payloadB64}.${sigB64}`;
  } catch (err) {
    console.warn(
      JSON.stringify({
        event: "correction_token_issue_error",
        error: err instanceof Error ? err.message : String(err),
      }),
    );
    return null;
  }
}

export async function verifyCorrectionToken(
  secret: string | undefined,
  deviceIdHash: string,
  token: string,
  rawName: string,
  nowMs: number = Date.now(),
): Promise<boolean> {
  if (
    !secret ||
    secret.length < MIN_CORRECTION_SECRET_LENGTH ||
    !token ||
    token.length > MAX_CORRECTION_TOKEN_LENGTH
  ) {
    return false;
  }
  const devicePrefix = deviceIdHash.slice(0, DEVICE_BINDING_PREFIX_LEN);
  if (!devicePrefix) return false;

  const dotIdx = token.indexOf(".");
  if (dotIdx <= 0 || token.indexOf(".", dotIdx + 1) !== -1) return false;
  const payloadB64 = token.slice(0, dotIdx);
  const sigB64 = token.slice(dotIdx + 1);
  const sigBytes = base64UrlDecode(sigB64);
  const payloadBytes = base64UrlDecode(payloadB64);
  if (!sigBytes || sigBytes.length !== 32 || !payloadBytes) return false;

  try {
    const key = await getHmacKey(secret);
    const valid = await crypto.subtle.verify(
      "HMAC",
      key,
      sigBytes,
      TEXT_ENCODER.encode(payloadB64),
    );
    if (!valid) return false;
    const parsed = JSON.parse(TEXT_DECODER.decode(payloadBytes)) as {
      d?: unknown;
      n?: unknown;
      exp?: unknown;
    };
    if (typeof parsed.exp !== "number" || !Number.isFinite(parsed.exp) || parsed.exp <= nowMs) {
      return false;
    }
    if (typeof parsed.d !== "string" || parsed.d !== devicePrefix) {
      return false;
    }
    if (!Array.isArray(parsed.n)) return false;
    const target = rawName.normalize("NFC").trim();
    return parsed.n.some((item) => typeof item === "string" && item.normalize("NFC").trim() === target);
  } catch {
    return false;
  }
}
