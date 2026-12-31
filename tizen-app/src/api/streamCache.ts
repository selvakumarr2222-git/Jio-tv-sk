// In-memory LRU stream URL cache & partner-CDN helpers.
// Inspired by StreamUrlCache.kt & LiveOffset.kt from F-e-n-y-x/JioTV-AndroidTV- (Apache License 2.0).

import type { StreamSource } from './types';

export function isPartnerStream(url: string): boolean {
  const path = url.split('?')[0].toLowerCase();
  return path.includes('/hlspartner/');
}

export function extractHdneaToken(url: string): string | null {
  const match = url.match(/[?&;]__hdnea__=([^&;\s]+)/i) || url.match(/[?&;/]hdnea=([^&;\s/]+)/i);
  if (!match) return null;
  // Preserve Akamai EdgeAuth tokens verbatim (NEVER force-encode ~, =, /, *!).
  // Only decode if a caller previously percent-encoded the whole token.
  const raw = match[1];
  return /%3d|%7e/i.test(raw) ? decodeURIComponent(raw) : raw;
}

export function extractTokenExpiryEpochSec(token: string | null): number | null {
  if (!token) return null;
  const match = token.match(/(?:^|~)exp=(\d{9,12})(?:~|$)/i);
  if (!match) return null;
  const exp = Number(match[1]);
  return Number.isFinite(exp) && exp > 0 ? exp : null;
}

export function isCacheableStreamUrl(url: string): boolean {
  if (!/^https?:\/\//i.test(url)) return false;
  const lower = url.toLowerCase();
  // Recorded-schedule / VOD feeds are per-programme and must never be cached.
  if (lower.includes('slivcdn') || lower.includes('partner=jiotvvod')) return false;
  return true;
}

export function isStreamTokenExpired(url: string, marginSec = 5, nowSec = Math.floor(Date.now() / 1000)): boolean {
  const exp = extractTokenExpiryEpochSec(extractHdneaToken(url));
  if (exp === null) return false;
  return nowSec >= exp - marginSec;
}

export function isJioStreamHost(url: string): boolean {
  try {
    const h = new URL(url).hostname.toLowerCase();
    return h === 'jio.com' || h.endsWith('.jio.com') || h.endsWith('.jio.in') || h.includes('jiotv');
  } catch {
    return false;
  }
}

/**
 * Rewrite an outgoing stream/segment URL with a newer __hdnea__ token without reloading the player.
 * Keeps Akamai EdgeAuth delimiters (=, ~, /, *) RAW — percent-encoding them triggers HTTP 403 / Shaka 1001!
 */
export function replaceHdneaToken(url: string, newToken: string): string {
  if (!newToken) return url;
  const cleanToken = /%3d|%7e/i.test(newToken) ? decodeURIComponent(newToken) : newToken;
  const current = extractHdneaToken(url);
  if (current === cleanToken) return url;
  if (/[?&;]__hdnea__=/i.test(url)) {
    return url.replace(/([?&;]__hdnea__=)[^&;\s]+/i, `$1${cleanToken}`);
  }
  if (/[?&;/]hdnea=/i.test(url)) {
    return url.replace(/([?&;/]hdnea=)[^&;\s/]+/i, `$1${cleanToken}`);
  }
  return url;
}

export const REOPEN_FOR_MS = 90_000;
const REOPEN_WAITS_S = [0, 1, 2, 3, 5, 8, 10];

/**
 * Progressive reconnect schedule inspired by ZapRecovery.kt (Apache 2.0).
 * Returns wait ms before reopening the stream, or null to stop and surface an error.
 */
export function reopenWaitMs(
  tries: number,
  troubleMs: number,
  played: boolean,
  gone = false,
): number | null {
  if (!played && gone && tries >= 1) return null;
  if (!played) return tries < 4 ? 800 * (tries + 1) : null;
  if (troubleMs >= REOPEN_FOR_MS) return null;
  const idx = Math.max(0, Math.min(REOPEN_WAITS_S.length - 1, tries));
  return REOPEN_WAITS_S[idx] * 1000;
}

export function zapNeighbourIndices(index: number, size: number, radius = 2): number[] {
  if (size <= 1 || index < 0 || index >= size || radius <= 0) return [];
  const seen = new Set<number>([index]);
  const out: number[] = [];
  for (let step = 1; step <= radius; step += 1) {
    // Prioritize forward (+step) first because Up arrow goes to the next channel.
    const next = (index + step) % size;
    if (!seen.has(next)) {
      seen.add(next);
      out.push(next);
    }
    const prev = ((index - step) % size + size) % size;
    if (!seen.has(prev)) {
      seen.add(prev);
      out.push(prev);
    }
  }
  return out;
}

interface CacheEntry {
  source: StreamSource;
  authToken: string;
  expiresAtSec: number;
}

export class StreamUrlCache {
  private readonly maxEntries: number;
  private readonly marginSec: number;
  private readonly nowSec: () => number;
  private readonly map = new Map<number, CacheEntry>();

  constructor(
    maxEntries = 10,
    marginSec = 20,
    nowSec: () => number = () => Math.floor(Date.now() / 1000),
  ) {
    this.maxEntries = maxEntries;
    this.marginSec = marginSec;
    this.nowSec = nowSec;
  }

  public put(channelId: number, source: StreamSource, authToken: string): boolean {
    if (source.isCatchup || !authToken || !isCacheableStreamUrl(source.url)) return false;
    const exp = extractTokenExpiryEpochSec(extractHdneaToken(source.url));
    // Never cache a URL without a readable expiry (we wouldn't know when it turns stale).
    if (exp === null || exp - this.marginSec <= this.nowSec()) return false;

    this.map.delete(channelId);
    this.map.set(channelId, { source, authToken, expiresAtSec: exp - this.marginSec });

    while (this.map.size > this.maxEntries) {
      const oldestKey = this.map.keys().next().value;
      if (oldestKey === undefined) break;
      this.map.delete(oldestKey);
    }
    return true;
  }

  /** Consumes and returns a valid cached source for one load (so a 403 retry fetches fresh). */
  public take(channelId: number, authToken: string): StreamSource | null {
    const entry = this.map.get(channelId);
    if (!entry) return null;
    this.map.delete(channelId);
    if (entry.authToken !== authToken || this.nowSec() >= entry.expiresAtSec) return null;
    return entry.source;
  }

  public hasValid(channelId: number, authToken: string): boolean {
    const entry = this.map.get(channelId);
    if (!entry) return false;
    if (this.nowSec() >= entry.expiresAtSec) {
      this.map.delete(channelId);
      return false;
    }
    if (entry.authToken !== authToken) return false;
    // Touch LRU order.
    this.map.delete(channelId);
    this.map.set(channelId, entry);
    return true;
  }

  public remove(channelId: number): void {
    this.map.delete(channelId);
  }

  public clear(): void {
    this.map.clear();
  }

  public size(): number {
    return this.map.size;
  }
}
