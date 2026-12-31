export interface JioCredentials {
  accessToken: string;
  refreshToken: string;
  ssoToken: string;
  crm: string;
  subscriberId: string;
  uniqueId: string;
  deviceId: string;
  mobile: string;
  lastAccessRefresh: number;
  lastSsoRefresh: number;
}

export type StreamQuality = 'auto' | 'high' | 'medium' | 'low';
export type AspectMode = 'contain' | 'cover' | 'fill';
export type ChannelViewMode = 'list' | 'grid';
export type TextScale = 'normal' | 'large' | 'xlarge';
export type AppTheme = 'dark' | 'light' | 'system';

export interface AppSettings {
  quality: StreamQuality;
  aspectMode: AspectMode;
  viewMode: ChannelViewMode;
  textScale: TextScale;
  theme: AppTheme;
  autoRemoveOfflineIptv: boolean;
  languages: string[];
  sleepMinutes: number;
  customApiVersion: string;
  debugLogs: boolean;
  demoMode: boolean;
}

export interface DiagnosticLogEntry {
  ts: number;
  level: 'info' | 'warn' | 'error';
  tag: string;
  message: string;
}

const KEYS = {
  creds: 'jtv.creds.v1',
  deviceId: 'jtv.deviceId.v1',
  settings: 'jtv.settings.v1',
  favorites: 'jtv.favorites.v1',
  recents: 'jtv.recents.v1',
  hiddenChannels: 'jtv.hidden.v1',
  learnedAudioLangs: 'jtv.audioLangs.v1',
  preferredAudioLang: 'jtv.prefAudioLang.v1',
  channelsCache: 'jtv.channelsCache.v1',
  iptvSources: 'jtv.iptv.v1',
  iptvChannels: 'jtv.iptvChannels.v1',
  iptvSeeded: 'jtv.iptvSeeded.v1',
  iptvDead: 'jtv.iptvDead.v1',
  lastChannelId: 'jtv.lastChannelId.v1',
  logs: 'jtv.logs.v1',
} as const;

const DEFAULT_SETTINGS: AppSettings = {
  quality: 'auto',
  aspectMode: 'contain',
  viewMode: 'list',
  textScale: 'normal',
  theme: 'dark',
  autoRemoveOfflineIptv: true,
  languages: [],
  sleepMinutes: 0,
  customApiVersion: '422',
  debugLogs: false,
  demoMode: false,
};

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function writeJson(key: string, value: unknown): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Storage quota exceeded — ignore gracefully on TV WebView.
  }
}

export function getOrCreateDeviceId(): string {
  const existing = localStorage.getItem(KEYS.deviceId);
  if (existing && existing.length >= 12) return existing;
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  const id = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  localStorage.setItem(KEYS.deviceId, id);
  return id;
}

export function loadCredentials(): JioCredentials | null {
  return readJson<JioCredentials | null>(KEYS.creds, null);
}

export function saveCredentials(creds: JioCredentials | null): void {
  if (!creds) {
    localStorage.removeItem(KEYS.creds);
    return;
  }
  writeJson(KEYS.creds, creds);
}

export function loadSettings(): AppSettings {
  return { ...DEFAULT_SETTINGS, ...readJson<Partial<AppSettings>>(KEYS.settings, {}) };
}

export function saveSettings(settings: AppSettings): void {
  writeJson(KEYS.settings, settings);
}

export function loadFavorites(): number[] {
  return readJson<number[]>(KEYS.favorites, []);
}

export function saveFavorites(ids: number[]): void {
  writeJson(KEYS.favorites, ids);
}

export function loadHiddenChannels(): number[] {
  return readJson<number[]>(KEYS.hiddenChannels, []);
}

export function saveHiddenChannels(ids: number[]): void {
  writeJson(KEYS.hiddenChannels, ids);
}

export function loadLearnedAudioLanguages(): Record<number, string[]> {
  return readJson<Record<number, string[]>>(KEYS.learnedAudioLangs, {});
}

export function saveLearnedAudioLanguages(map: Record<number, string[]>): void {
  writeJson(KEYS.learnedAudioLangs, map);
}

export function loadPreferredAudioLang(): string {
  return localStorage.getItem(KEYS.preferredAudioLang) || '';
}

export function savePreferredAudioLang(lang: string): void {
  if (!lang) {
    localStorage.removeItem(KEYS.preferredAudioLang);
    return;
  }
  localStorage.setItem(KEYS.preferredAudioLang, lang);
}

export function loadRecents(): number[] {
  return readJson<number[]>(KEYS.recents, []);
}

export function pushRecent(channelId: number): number[] {
  const next = [channelId, ...loadRecents().filter((id) => id !== channelId)].slice(0, 20);
  writeJson(KEYS.recents, next);
  localStorage.setItem(KEYS.lastChannelId, String(channelId));
  return next;
}

export function loadLastChannelId(): number | null {
  const raw = localStorage.getItem(KEYS.lastChannelId);
  const num = raw ? Number(raw) : NaN;
  return Number.isFinite(num) ? num : null;
}

export function loadCachedJson<T>(suffix: string): { ts: number; data: T } | null {
  return readJson<{ ts: number; data: T } | null>(`${KEYS.channelsCache}.${suffix}`, null);
}

export function saveCachedJson<T>(suffix: string, data: T): void {
  writeJson(`${KEYS.channelsCache}.${suffix}`, { ts: Date.now(), data });
}

export function loadIptvSources<T>(): T[] {
  return readJson<T[]>(KEYS.iptvSources, []);
}

export function saveIptvSources<T>(sources: T[]): void {
  writeJson(KEYS.iptvSources, sources);
}

export function loadCachedIptvChannels<T>(): Record<string, T[]> {
  return readJson<Record<string, T[]>>(KEYS.iptvChannels, {});
}

export function saveCachedIptvChannels<T>(map: Record<string, T[]>): void {
  writeJson(KEYS.iptvChannels, map);
}

export function loadDefaultIptvSeeded(): boolean {
  return localStorage.getItem(KEYS.iptvSeeded) === '1';
}

export function saveDefaultIptvSeeded(seeded: boolean): void {
  localStorage.setItem(KEYS.iptvSeeded, seeded ? '1' : '0');
}

export function loadDeadIptvUrls(): string[] {
  return readJson<string[]>(KEYS.iptvDead, []);
}

export function saveDeadIptvUrls(urls: string[]): void {
  writeJson(KEYS.iptvDead, urls.slice(0, 500));
}

const memLogs: DiagnosticLogEntry[] = readJson<DiagnosticLogEntry[]>(KEYS.logs, []);
let logsFlushTimer: number | null = null;

function scheduleLogsFlush(): void {
  if (logsFlushTimer !== null) return;
  logsFlushTimer = window.setTimeout(() => {
    logsFlushTimer = null;
    writeJson(KEYS.logs, memLogs);
  }, 1500);
}

export function logDiag(level: DiagnosticLogEntry['level'], tag: string, message: string): void {
  const entry: DiagnosticLogEntry = { ts: Date.now(), level, tag, message };
  memLogs.unshift(entry);
  if (memLogs.length > 80) memLogs.length = 80;
  scheduleLogsFlush();
  if (level === 'error') {
    console.error(`[${tag}] ${message}`);
  } else if (level === 'warn') {
    console.warn(`[${tag}] ${message}`);
  }
}

export function getDiagLogs(): DiagnosticLogEntry[] {
  return memLogs;
}

export function clearDiagLogs(): void {
  memLogs.length = 0;
  if (logsFlushTimer !== null) {
    window.clearTimeout(logsFlushTimer);
    logsFlushTimer = null;
  }
  localStorage.removeItem(KEYS.logs);
}
