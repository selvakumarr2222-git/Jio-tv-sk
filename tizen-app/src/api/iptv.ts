import { xhrRequest } from './http';
import { inferAudioLanguages } from './constants';
import { logDiag } from '../platform/storage';
import type { Channel, IptvSource, StreamSource } from './types';

// Explicit Tamil channel & broadcaster markers (kept narrow to avoid false positives).
const TAMIL_CHANNEL_PATTERN =
  /\b(tamil|tamizh|tam|sun\s*tv|sun\s*music|sun\s*news|sun\s*life|ktv|adithya|chutti|vijay\s*(tv|super|takkar|music)|star\s*vijay|zee\s*tamil|zee\s*thirai|colors\s*tamil|kalaignar|isai\s*aruvi|sirippoli|seithigal|murasu|chithiram|jaya\s*(tv|max|plus|movies)|polimer|thanthi|puthiya\s*thalaimurai|puthuyugam|raj\s*(tv|news|musix|digital)|makkal\s*tv|vasanth\s*tv|captain\s*(tv|news)|sathiyam|news\s*7\s*tamil|news\s*18\s*tamil|news\s*j|vendhar|mega\s*tv|peppers?\s*tv|dd\s*podhigai|dd\s*tamil|podhigai|malai\s*murasu|moon\s*tv|velicham|win\s*tv|imayam|angel\s*tv\s*tamil|sony\s*yay\s*tamil|star\s*sports\s*1\s*tamil|sony\s*sports\s*ten\s*4|discovery\s*tamil|nat\s*geo\s*tamil|nick\s*tamil|pogo\s*tamil|cn\s*tamil|hungama\s*tamil|disney\s*tamil|kalignar|thalaivar|kollywood|mei\s*alai|mei\s*oli|oli\s*tv|ibc\s*(tamil|bakthi)|thalaa\s*tv|marutam|madha\s*tv|nambikkai|sankara\s*tv|suriya\s*tv|subin\s*tv|vaanavil|thendral|mk\s*six|tunes\s*6|m\s*nadu|me24)\b/i;

const TAMIL_LANG_TOKEN = /(?:^|[\s,;|/()_-])(tamil|tamizh|tam|ta|ta-in)(?:$|[\s,;|/()_-])/i;
// Guard against false positives like "KTV Bangla", "Sun Marathi", "Sun Telugu", "Vijay Kannada".
const OTHER_REGIONAL_LANG_PATTERN =
  /\b(bangla|bengali|telugu|malayalam|kannada|hindi|marathi|gujarati|punjabi|odia|oriya|assamese|bhojpuri|urdu|nepali|sinhala)\b/i;

export function isValidHttpUrl(raw: string): boolean {
  const trimmed = raw.trim();
  if (!/^https?:\/\/\S+$/i.test(trimmed)) return false;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

export function isTamilChannel(
  name: string,
  group = '',
  language = '',
  extraAudioHint = '',
): boolean {
  if (language && TAMIL_LANG_TOKEN.test(language)) return true;
  if (extraAudioHint && /\btamil\b|\btamizh\b/i.test(extraAudioHint)) return true;
  if (group && /\btamil\b|\btamizh\b/i.test(group)) return true;
  if (name && /\btamil\b|\btamizh\b/i.test(name)) return true;
  // Reject names explicitly branded for another regional language (e.g. "KTV Bangla", "Sun Telugu").
  if (name && OTHER_REGIONAL_LANG_PATTERN.test(name)) return false;
  if (name && TAMIL_CHANNEL_PATTERN.test(name)) return true;
  // Include pan-India multi-audio channels that carry Tamil audio (Disney, Hungama, Nick, Pogo, etc.).
  if (name && inferAudioLanguages(name, language).includes('Tamil')) return true;
  return false;
}

function parseExtinfAttributes(headerLine: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  const attrRegex = /([a-zA-Z0-9_-]+)="([^"]*)"/g;
  let m: RegExpExecArray | null = attrRegex.exec(headerLine);
  while (m !== null) {
    attrs[m[1].toLowerCase()] = m[2].trim();
    m = attrRegex.exec(headerLine);
  }
  return attrs;
}

function extractDisplayName(headerLine: string): string {
  const commaIdx = headerLine.lastIndexOf(',');
  if (commaIdx === -1) return 'Unnamed Channel';
  return headerLine.slice(commaIdx + 1).trim() || 'Unnamed Channel';
}

function inferStreamType(url: string): 'hls' | 'dash' {
  const path = url.split('?')[0].toLowerCase();
  if (path.endsWith('.mpd')) return 'dash';
  return 'hls';
}

/** Deterministic non-colliding ID block (900000+) for user-added IPTV/addon channels. */
export function stableIptvChannelId(sourceId: string, key: string, fallbackIndex: number): number {
  let hash = 2166136261;
  const input = `${sourceId}:${key}:${fallbackIndex}`;
  for (let i = 0; i < input.length; i += 1) {
    hash ^= input.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const positive = Math.abs(hash >>> 0);
  return 900000 + (positive % 99000);
}

export function buildDirectM3u8Channel(source: IptvSource, startNumber = 9001): Channel {
  const cleanName = source.name.trim() || 'Live Stream';
  const isTamil = source.tamilOnly || isTamilChannel(cleanName, source.categoryFallback, source.languageFallback);
  const lang = source.languageFallback?.trim() || (isTamil ? 'Tamil' : 'Other');
  const category = source.categoryFallback?.trim() || 'IPTV';
  return {
    id: stableIptvChannelId(source.id, source.url, 0),
    name: cleanName,
    number: startNumber,
    categoryId: 900,
    category,
    languageId: isTamil ? 8 : 99,
    language: lang,
    audioLanguages: [lang],
    logoUrl: '',
    isHd: /\b(hd|fhd|1080|4k|uhd)\b/i.test(cleanName),
    isCatchupAvailable: false,
    isPremium: false,
    isDrmHint: false,
    sourceType: 'iptv',
    directStreamUrl: source.url.trim(),
    directStreamType: inferStreamType(source.url),
    playlistId: source.id,
  };
}

export const DEFAULT_TAMIL_IPTV_SOURCE: IptvSource = {
  id: 'default-tam-iptv',
  name: 'Free Tamil IPTV (iptv-org)',
  kind: 'm3u',
  url: 'https://iptv-org.github.io/iptv/languages/tam.m3u',
  enabled: true,
  tamilOnly: true,
  categoryFallback: 'IPTV',
  languageFallback: 'Tamil',
  lastSyncTs: 0,
  channelCount: 0,
};

export function parseM3uPlaylist(
  text: string,
  source: IptvSource,
  startNumber = 9001,
  deadUrls?: Set<string>,
): Channel[] {
  const lines = text.replace(/^\uFEFF/, '').split(/\r?\n/);
  const channels: Channel[] = [];
  const usedIds = new Set<number>();

  let currentAttrs: Record<string, string> | null = null;
  let currentName = '';
  let currentHeaders: Record<string, string> = {};
  let hasDrmHint = false;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) continue;

    if (line.startsWith('#EXTINF')) {
      currentAttrs = parseExtinfAttributes(line);
      currentName = extractDisplayName(line);
      currentHeaders = {};
      hasDrmHint = false;
      continue;
    }

    if (line.startsWith('#EXTVLCOPT:')) {
      const opt = line.slice('#EXTVLCOPT:'.length).trim();
      const eq = opt.indexOf('=');
      if (eq > 0) {
        const k = opt.slice(0, eq).trim().toLowerCase();
        const v = opt.slice(eq + 1).trim();
        if (k === 'http-user-agent' && v) currentHeaders['User-Agent'] = v;
        if (k === 'http-referrer' && v) currentHeaders.Referer = v;
      }
      continue;
    }

    if (line.startsWith('#KODIPROP:')) {
      const prop = line.slice('#KODIPROP:'.length).toLowerCase();
      if (prop.includes('license_key') || prop.includes('license_type')) {
        hasDrmHint = true;
      }
      continue;
    }

    if (line.startsWith('#')) continue;

    if (!/^https?:\/\//i.test(line)) {
      currentAttrs = null;
      currentName = '';
      currentHeaders = {};
      hasDrmHint = false;
      continue;
    }

    const attrs = currentAttrs || {};
    const rawDisplay = attrs['tvg-name'] || currentName || `Channel ${channels.length + 1}`;
    // Skip channels explicitly tagged geo-blocked or previously marked offline.
    if (/\[geo-blocked\]/i.test(rawDisplay) || (deadUrls && deadUrls.has(line))) {
      currentAttrs = null;
      currentName = '';
      currentHeaders = {};
      hasDrmHint = false;
      continue;
    }
    const displayName = rawDisplay.replace(/\s*\[(?:not\s*24\/7|geo-blocked)\]\s*/gi, ' ').trim();
    const groupRaw = attrs['group-title'] || '';
    const langRaw = attrs['tvg-language'] || attrs.language || '';
    const isDedicatedTamilFeed =
      source.id === DEFAULT_TAMIL_IPTV_SOURCE.id ||
      /\/languages\/tam\.m3u(?:$|\?)/i.test(source.url);
    const isTamil = isDedicatedTamilFeed || isTamilChannel(displayName, groupRaw, langRaw);

    if (source.tamilOnly && !isTamil) {
      currentAttrs = null;
      currentName = '';
      currentHeaders = {};
      hasDrmHint = false;
      continue;
    }

    const groupClean = groupRaw.split(';')[0].trim();
    const category = groupClean || source.categoryFallback || 'IPTV';
    const language = isTamil
      ? 'Tamil'
      : langRaw.split(/[;,/]/)[0].trim() || source.languageFallback || 'Other';

    const chno = Number(attrs['tvg-chno']);
    const chNum = Number.isFinite(chno) && chno > 0 ? chno : startNumber + channels.length;

    let id = stableIptvChannelId(source.id, attrs['tvg-id'] || line, channels.length);
    while (usedIds.has(id)) {
      id += 1;
    }
    usedIds.add(id);

    channels.push({
      id,
      name: displayName,
      number: chNum,
      categoryId: 900,
      category,
      languageId: isTamil ? 8 : 99,
      language,
      audioLanguages: [language],
      logoUrl: attrs['tvg-logo'] || '',
      isHd: /\b(hd|fhd|1080|4k|uhd)\b/i.test(displayName),
      isCatchupAvailable: false,
      isPremium: false,
      isDrmHint: hasDrmHint,
      sourceType: 'iptv',
      directStreamUrl: line,
      directStreamType: inferStreamType(line),
      directHeaders: Object.keys(currentHeaders).length > 0 ? currentHeaders : undefined,
      playlistId: source.id,
    });

    currentAttrs = null;
    currentName = '';
    currentHeaders = {};
    hasDrmHint = false;
  }

  return channels;
}

interface AddonManifest {
  name?: string;
  catalogs?: Array<{
    type?: string;
    id?: string;
    name?: string;
  }>;
}

interface AddonMeta {
  id?: string;
  name?: string;
  poster?: string;
  logo?: string;
  genres?: string[];
  language?: string;
  audioLanguages?: string[];
  description?: string;
  streams?: Array<{ url?: string; title?: string; name?: string; description?: string }>;
}

interface AddonCatalogResponse {
  metas?: AddonMeta[];
}

function extractAddonAudioHint(meta: AddonMeta): string {
  const parts: string[] = [];
  if (meta.language) parts.push(meta.language);
  if (Array.isArray(meta.audioLanguages)) parts.push(meta.audioLanguages.join(' '));
  if (meta.description) parts.push(meta.description);
  if (Array.isArray(meta.streams)) {
    for (const s of meta.streams) {
      if (s.title) parts.push(s.title);
      if (s.name) parts.push(s.name);
      if (s.description) parts.push(s.description);
    }
  }
  return parts.join(' ');
}

function getAddonBaseUrl(url: string): string {
  const clean = url.trim().replace(/\?.*$/, '');
  if (clean.endsWith('/manifest.json')) {
    return clean.slice(0, -'/manifest.json'.length);
  }
  return clean.replace(/\/+$/, '');
}

async function fetchAddonChannels(source: IptvSource, startNumber = 9501): Promise<Channel[]> {
  const trimmed = source.url.trim();
  const baseUrl = getAddonBaseUrl(trimmed);
  let catalogUrls: string[] = [];

  // Support both Stremio-style manifest.json URLs and direct catalog JSON URLs.
  if (/\/catalog\//i.test(trimmed) && trimmed.endsWith('.json')) {
    catalogUrls = [trimmed];
  } else {
    const manifestUrl = trimmed.endsWith('/manifest.json') ? trimmed : `${baseUrl}/manifest.json`;
    const res = await xhrRequest({ url: manifestUrl, timeoutMs: 15000 });
    if (res.status < 200 || res.status >= 300) {
      throw new Error(`Addon manifest returned HTTP ${res.status}`);
    }
    const manifest = JSON.parse(res.responseText) as AddonManifest;
    const tvCatalogs = (manifest.catalogs || []).filter(
      (c) => c.id && (!c.type || c.type.toLowerCase() === 'tv' || c.type.toLowerCase() === 'channel'),
    );
    if (tvCatalogs.length === 0) {
      throw new Error('Addon manifest has no Live TV ("tv") catalogs');
    }
    catalogUrls = tvCatalogs.slice(0, 4).map((c) => `${baseUrl}/catalog/${c.type || 'tv'}/${c.id}.json`);
  }

  const out: Channel[] = [];
  const usedIds = new Set<number>();

  for (const catUrl of catalogUrls) {
    const res = await xhrRequest({ url: catUrl, timeoutMs: 15000 });
    if (res.status < 200 || res.status >= 300) {
      throw new Error(`Addon catalog returned HTTP ${res.status}`);
    }
    const data = JSON.parse(res.responseText) as AddonCatalogResponse;
    const metas = Array.isArray(data.metas) ? data.metas : [];

    for (const meta of metas) {
      const name = (meta.name || meta.id || '').trim();
      if (!name) continue;
      const genreStr = (meta.genres || []).join(', ');
      const langStr = meta.language || '';
      const audioHint = extractAddonAudioHint(meta);
      const inferred = inferAudioLanguages(name, langStr);
      const hasTamilAudio =
        /\btamil\b|\btamizh\b/i.test(audioHint) ||
        inferred.includes('Tamil');
      const isTamil = hasTamilAudio || isTamilChannel(name, genreStr, langStr, audioHint);
      if (source.tamilOnly && !isTamil) continue;

      const directUrl = meta.streams?.find((s) => s.url && /^https?:\/\//i.test(s.url))?.url;
      let id = stableIptvChannelId(source.id, meta.id || name, out.length);
      while (usedIds.has(id)) id += 1;
      usedIds.add(id);

      const category = (meta.genres && meta.genres[0]) || source.categoryFallback || 'Live TV Addon';
      const language = isTamil ? 'Tamil' : langStr || source.languageFallback || 'Other';
      const audioLangs = Array.from(new Set([...(meta.audioLanguages || []), ...inferred, language].filter(Boolean)));

      out.push({
        id,
        name,
        number: startNumber + out.length,
        categoryId: 950,
        category,
        languageId: isTamil ? 8 : 99,
        language,
        audioLanguages: audioLangs,
        logoUrl: meta.logo || meta.poster || '',
        isHd: /\b(hd|fhd|1080|4k|uhd)\b/i.test(name),
        isCatchupAvailable: false,
        isPremium: false,
        isDrmHint: false,
        sourceType: 'addon',
        directStreamUrl: directUrl,
        directStreamType: directUrl ? inferStreamType(directUrl) : 'hls',
        playlistId: source.id,
        addonBaseUrl: baseUrl,
        addonMetaId: meta.id,
      });
    }
  }

  return out;
}

export async function fetchIptvSource(
  source: IptvSource,
  startNumber = 9001,
  deadUrls?: Set<string>,
): Promise<Channel[]> {
  if (!isValidHttpUrl(source.url)) {
    throw new Error('Please enter a valid http:// or https:// URL');
  }

  if (source.kind === 'm3u8') {
    const single = buildDirectM3u8Channel(source, startNumber);
    if (deadUrls && single.directStreamUrl && deadUrls.has(single.directStreamUrl)) return [];
    return [single];
  }

  if (source.kind === 'addon') {
    const list = await fetchAddonChannels(source, startNumber);
    return deadUrls
      ? list.filter((c) => !c.directStreamUrl || !deadUrls.has(c.directStreamUrl))
      : list;
  }

  const res = await xhrRequest({ url: source.url.trim(), timeoutMs: 20000 });
  if (res.status < 200 || res.status >= 300) {
    throw new Error(`Playlist server returned HTTP ${res.status}`);
  }
  const text = res.responseText;
  if (!text || !text.trim()) {
    throw new Error('Playlist response was empty');
  }
  // If user pasted a direct HLS media playlist (.m3u8) under "M3U Playlist", treat it as a single live stream.
  if (text.includes('#EXT-X-STREAM-INF') || text.includes('#EXT-X-TARGETDURATION')) {
    return [buildDirectM3u8Channel(source, startNumber)];
  }
  return parseM3uPlaylist(text, source, startNumber, deadUrls);
}

/**
 * Checks whether an IPTV stream URL is definitively offline.
 * Returns 'dead' on HTTP 4xx/5xx or timeout; returns 'alive' on HTTP 2xx/3xx;
 * returns 'unknown' on opaque CORS rejection (status === 0 without timeout) so working streams aren't falsely removed.
 */
function probeSingleStreamUrl(url: string, timeoutMs = 4000): Promise<'alive' | 'dead' | 'unknown'> {
  return new Promise((resolve) => {
    let settled = false;
    const done = (result: 'alive' | 'dead' | 'unknown'): void => {
      if (settled) return;
      settled = true;
      resolve(result);
    };
    try {
      const xhr = new XMLHttpRequest();
      xhr.open('GET', url, true);
      xhr.timeout = timeoutMs;
      xhr.onreadystatechange = () => {
        if (xhr.readyState >= 2) {
          const status = xhr.status;
          try {
            xhr.abort();
          } catch {
            // Ignore abort error.
          }
          if (status >= 200 && status < 400) done('alive');
          else if (status >= 400) done('dead');
          else done('unknown');
        }
      };
      xhr.ontimeout = () => done('dead');
      xhr.onerror = () => done('unknown');
      xhr.send();
    } catch {
      done('unknown');
    }
  });
}

export async function probeIptvChannels(
  channels: Channel[],
  concurrency = 6,
): Promise<{ alive: Channel[]; deadUrls: string[]; checked: number }> {
  const deadUrls: string[] = [];
  const deadSet = new Set<number>();
  let cursor = 0;

  const workers = Array.from({ length: Math.min(concurrency, channels.length) }, async () => {
    while (cursor < channels.length) {
      const idx = cursor;
      cursor += 1;
      const ch = channels[idx];
      if (!ch?.directStreamUrl) continue;
      const status = await probeSingleStreamUrl(ch.directStreamUrl, 3800);
      if (status === 'dead') {
        deadSet.add(ch.id);
        deadUrls.push(ch.directStreamUrl);
      }
    }
  });

  await Promise.all(workers);
  return {
    alive: channels.filter((c) => !deadSet.has(c.id)),
    deadUrls,
    checked: channels.length,
  };
}

interface AddonStreamEntry {
  url?: string;
  title?: string;
  name?: string;
  headers?: Record<string, string>;
  behaviorHints?: {
    proxyHeaders?: {
      request?: Record<string, string>;
    };
  };
}

function collectAddonStreamHeaders(
  stream: AddonStreamEntry,
  fallback?: Record<string, string>,
): Record<string, string> {
  const out: Record<string, string> = { ...(fallback || {}) };
  if (stream.headers && typeof stream.headers === 'object') {
    for (const [k, v] of Object.entries(stream.headers)) {
      if (typeof v === 'string' && v.trim()) out[k] = v.trim();
    }
  }
  const proxyReq = stream.behaviorHints?.proxyHeaders?.request;
  if (proxyReq && typeof proxyReq === 'object') {
    for (const [k, v] of Object.entries(proxyReq)) {
      if (typeof v === 'string' && v.trim()) out[k] = v.trim();
    }
  }
  return out;
}

const addonStreamCache = new Map<number, { source: StreamSource; expiresAt: number }>();
const hostCooldownUntil = new Map<string, number>();

export async function resolveExternalStream(channel: Channel): Promise<StreamSource> {
  if (channel.directStreamUrl) {
    return {
      channelId: channel.id,
      kind: channel.directStreamType === 'dash' ? 'dash' : 'hls',
      url: channel.directStreamUrl,
      headers: channel.directHeaders || {},
      isCatchup: false,
      sourceType: channel.sourceType === 'addon' ? 'addon' : 'iptv',
    };
  }

  if (channel.sourceType === 'addon' && channel.addonBaseUrl && channel.addonMetaId) {
    const cached = addonStreamCache.get(channel.id);
    if (cached && Date.now() < cached.expiresAt) {
      logDiag('info', 'ADDON', `Cache hit for ${channel.name}`);
      return cached.source;
    }

    let addonHost = channel.addonBaseUrl;
    try {
      addonHost = new URL(channel.addonBaseUrl).hostname;
    } catch {
      // Keep raw string.
    }
    const cooldownEnd = hostCooldownUntil.get(addonHost) || 0;
    if (Date.now() < cooldownEnd) {
      const waitSec = Math.max(1, Math.ceil((cooldownEnd - Date.now()) / 1000));
      throw new Error(`Addon server rate-limited (HTTP 429). Please wait ${waitSec}s and try again.`);
    }

    const streamEndpoint = `${channel.addonBaseUrl}/stream/tv/${encodeURIComponent(channel.addonMetaId)}.json`;
    const res = await xhrRequest({ url: streamEndpoint, timeoutMs: 12000 });
    if (res.status === 429) {
      hostCooldownUntil.set(addonHost, Date.now() + 6000);
      throw new Error('Addon server rate-limited (HTTP 429). Wait a few seconds before switching channels.');
    }
    if (res.status < 200 || res.status >= 300) {
      throw new Error(`Addon stream lookup returned HTTP ${res.status}`);
    }
    const data = JSON.parse(res.responseText) as {
      streams?: AddonStreamEntry[];
    };
    const candidates = (Array.isArray(data.streams) ? data.streams : []).filter(
      (s) => Boolean(s?.url && /^https?:\/\//i.test(s.url)),
    );
    if (candidates.length === 0) {
      throw new Error('Addon returned no playable stream URL for this channel');
    }
    const primary = candidates[0];
    const primaryUrl = primary.url!;
    const primaryHeaders = collectAddonStreamHeaders(primary, channel.directHeaders);
    const alternates = candidates.slice(1, 5).map((s) => ({
      kind: inferStreamType(s.url!),
      url: s.url!,
      headers: collectAddonStreamHeaders(s, channel.directHeaders),
      title: s.title || s.name,
    }));
    const hdrKeys = Object.keys(primaryHeaders);
    try {
      const host = new URL(primaryUrl).hostname;
      logDiag(
        'info',
        'ADDON',
        `${channel.name}: resolved ${candidates.length} stream(s) -> ${host} (${inferStreamType(primaryUrl).toUpperCase()})${
          hdrKeys.length > 0 ? ` headers=[${hdrKeys.join(',')}]` : ''
        }`,
      );
    } catch {
      // Ignore invalid URL parse during logging.
    }
    const resolved: StreamSource = {
      channelId: channel.id,
      kind: inferStreamType(primaryUrl),
      url: primaryUrl,
      headers: primaryHeaders,
      isCatchup: false,
      sourceType: 'addon',
      alternateStreams: alternates.length > 0 ? alternates : undefined,
    };
    addonStreamCache.set(channel.id, { source: resolved, expiresAt: Date.now() + 5 * 60 * 1000 });
    return resolved;
  }

  throw new Error('No playable stream URL configured for this channel');
}
