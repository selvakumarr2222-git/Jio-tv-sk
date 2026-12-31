// In-memory LRU stream URL cache & partner-CDN helpers.
// Inspired by StreamUrlCache.kt & LiveOffset.kt from F-e-n-y-x/JioTV-AndroidTV- (Apache License 2.0).

import type { StreamSource } from './types';

export function isPartnerStream(url: string): boolean {
  const path = url.split('?')[0].toLowerCase();
  return path.includes('/hlspartner/');
}

export function extractHdneaToken(url: string): string | null {
  const match = url.match(/[?&;]__hdnea__=([^&;\s]+)/i) || url.match(/[?&;/]hdnea=([^&;\s/]+)/i);
  return match ? decodeURIComponent(match[1]) : null;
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

export function zapNeighbourIndices(index: number, size: number): number[] {
  if (size <= 1 || index < 0 || index >= size) return [];
  const prev = ((index - 1) % size + size) % size;
  const next = (index + 1) % size;
  return prev === next ? [prev] : [prev, next];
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
    maxEntries = 6,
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
