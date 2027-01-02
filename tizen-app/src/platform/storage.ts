import { idbGet, idbSet } from './idb';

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

export async function loadCachedIptvChannelsFromIdb<T>(): Promise<Record<string, T[]> | null> {
  const fromIdb = await idbGet<Record<string, T[]>>(KEYS.iptvChannels);
  if (fromIdb && Object.keys(fromIdb).length > 0) {
    // Drop legacy bloated localStorage copy once IndexedDB has it.
    if (localStorage.getItem(KEYS.iptvChannels) !== null) {
      localStorage.removeItem(KEYS.iptvChannels);
    }
    return fromIdb;
  }
  const legacy = readJson<Record<string, T[]>>(KEYS.iptvChannels, {});
  if (Object.keys(legacy).length > 0) {
    const saved = await idbSet(KEYS.iptvChannels, legacy);
    if (saved) localStorage.removeItem(KEYS.iptvChannels);
    return legacy;
  }
  return null;
}

export function saveCachedIptvChannels<T>(map: Record<string, T[]>): void {
  void idbSet(KEYS.iptvChannels, map).then((saved) => {
    if (saved) {
      localStorage.removeItem(KEYS.iptvChannels);
    } else {
      writeJson(KEYS.iptvChannels, map);
    }
  });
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
const criticalLogs: DiagnosticLogEntry[] = memLogs.filter((l) => l.level !== 'info').slice(0, 200);
let logsFlushTimer: number | null = null;
let globalCaptureInstalled = false;
let diagCaptureDebug = false;
const MAX_DIAG_LOGS = 500;
const MAX_CRITICAL_LOGS = 200;

export function setDiagCaptureDebug(enabled: boolean): void {
  diagCaptureDebug = enabled;
}

export function isDiagCaptureDebug(): boolean {
  return diagCaptureDebug;
}

/** Mask auth tokens, Akamai signatures, cookies, and mobile numbers so logs are safe to share. */
export function redactSecrets(input: string): string {
  return String(input || '')
    .replace(/([?&;]__hdnea__=)[^&;\s"')]+/gi, '$1[REDACTED]')
    .replace(/([?&;/]hdnea=)[^&;\s/"')]+/gi, '$1[REDACTED]')
    .replace(/([?&;]hdnts=)[^&;\s/"')]+/gi, '$1[REDACTED]')
    .replace(/([?&;](?:token|sig|signature|auth|key)=)[^&;\s/"')]+/gi, '$1[REDACTED]')
    .replace(/("?(?:accessToken|refreshToken|ssoToken|ssotoken|authtoken|authToken|cookie|authorization|jct|pxe)"?\s*[:=]\s*"?)[^"&,\s}]+/gi, '$1[REDACTED]')
    .replace(/\b(?:\+?91[-\s]?)?[6-9]\d{9}\b/g, '[PHONE]');
}

function scheduleLogsFlush(): void {
  if (logsFlushTimer !== null) return;
  logsFlushTimer = window.setTimeout(() => {
    logsFlushTimer = null;
    writeJson(KEYS.logs, memLogs);
  }, 1000);
}

export function flushDiagLogsNow(): void {
  if (logsFlushTimer !== null) {
    window.clearTimeout(logsFlushTimer);
    logsFlushTimer = null;
  }
  writeJson(KEYS.logs, memLogs);
}

export function logDiag(level: DiagnosticLogEntry['level'], tag: string, message: string): void {
  const safeMsg = redactSecrets(message).slice(0, 900);
  const entry: DiagnosticLogEntry = { ts: Date.now(), level, tag, message: safeMsg };
  memLogs.unshift(entry);
  if (memLogs.length > MAX_DIAG_LOGS) memLogs.length = MAX_DIAG_LOGS;
  if (level !== 'info') {
    criticalLogs.unshift(entry);
    if (criticalLogs.length > MAX_CRITICAL_LOGS) criticalLogs.length = MAX_CRITICAL_LOGS;
  }
  scheduleLogsFlush();
  if (level === 'error') {
    origConsoleError(`[${tag}] ${safeMsg}`);
  } else if (level === 'warn') {
    origConsoleWarn(`[${tag}] ${safeMsg}`);
  }
}

export function logDiagDebug(tag: string, message: string): void {
  if (!diagCaptureDebug) return;
  logDiag('info', tag, message);
}

const origConsoleError = console.error.bind(console);
const origConsoleWarn = console.warn.bind(console);

function stringifyConsoleArgs(args: unknown[]): string {
  return args
    .map((a) => {
      if (a instanceof Error) return `${a.name}: ${a.message}`;
      if (typeof a === 'object' && a !== null) {
        try {
          return JSON.stringify(a);
        } catch {
          return String(a);
        }
      }
      return String(a);
    })
    .join(' ')
    .slice(0, 700);
}

/** Captures uncaught JS errors, rejected Promises, network/visibility changes, and third-party warnings/errors. */
export function installGlobalErrorCapture(): void {
  if (globalCaptureInstalled || typeof window === 'undefined') return;
  globalCaptureInstalled = true;

  window.addEventListener('error', (ev) => {
    // Capture broken media/image/script resource loads separately when target isn't window.
    const target = ev.target as HTMLElement | null;
    if (target && target !== (window as unknown as HTMLElement) && 'tagName' in target) {
      const src =
        (target as HTMLImageElement).currentSrc ||
        (target as HTMLImageElement).src ||
        '';
      if (target.tagName !== 'IMG') {
        logDiag('warn', 'RESOURCE', `${target.tagName} load error: ${src.slice(0, 180)}`);
      }
      return;
    }
    const loc = ev.filename ? ` (${ev.filename.split('/').pop()}:${ev.lineno}:${ev.colno})` : '';
    const msg = ev.message || (ev.error instanceof Error ? ev.error.message : 'Uncaught error');
    logDiag('error', 'RUNTIME', `${msg}${loc}`);
  }, true);

  window.addEventListener('unhandledrejection', (ev) => {
    const reason = ev.reason;
    const msg =
      reason instanceof Error
        ? `${reason.name}: ${reason.message}`
        : typeof reason === 'string'
          ? reason
          : stringifyConsoleArgs([reason]);
    logDiag('error', 'PROMISE', msg);
  });

  window.addEventListener('online', () => logDiag('info', 'SYSTEM', 'Network status: ONLINE'));
  window.addEventListener('offline', () => logDiag('warn', 'SYSTEM', 'Network status: OFFLINE'));
  window.addEventListener('pagehide', flushDiagLogsNow);
  document.addEventListener('visibilitychange', () => {
    logDiag('info', 'SYSTEM', `App visibility: ${document.visibilityState}`);
    if (document.visibilityState === 'hidden') flushDiagLogsNow();
  });

  console.error = (...args: unknown[]) => {
    origConsoleError(...args);
    const text = stringifyConsoleArgs(args);
    if (!/^\[[A-Z0-9_]+\]\s/.test(text)) {
      logDiag('error', 'CONSOLE', text);
    }
  };

  console.warn = (...args: unknown[]) => {
    origConsoleWarn(...args);
    const text = stringifyConsoleArgs(args);
    if (!/^\[[A-Z0-9_]+\]\s/.test(text)) {
      logDiag('warn', 'CONSOLE', text);
    }
  };
}

export function getDiagLogs(): DiagnosticLogEntry[] {
  return memLogs;
}

export function getCriticalDiagLogs(): DiagnosticLogEntry[] {
  return criticalLogs;
}

export function clearDiagLogs(): void {
  memLogs.length = 0;
  criticalLogs.length = 0;
  if (logsFlushTimer !== null) {
    window.clearTimeout(logsFlushTimer);
    logsFlushTimer = null;
  }
  localStorage.removeItem(KEYS.logs);
}

export function getStorageUsageKb(): number {
  try {
    let bytes = 0;
    for (let i = 0; i < localStorage.length; i += 1) {
      const k = localStorage.key(i) || '';
      const v = localStorage.getItem(k) || '';
      bytes += (k.length + v.length) * 2;
    }
    return Math.round(bytes / 1024);
  } catch {
    return 0;
  }
}

export function formatDiagReport(meta: Record<string, string | number | boolean>): string {
  const lines: string[] = [
    '=== JTV Live (Samsung Tizen) Diagnostic Log Report ===',
    `Generated: ${new Date().toISOString()}`,
    `Verbose Capture: ${diagCaptureDebug ? 'ON' : 'OFF (errors/warnings/system events still recorded)'}`,
    `LocalStorageUsed: ~${getStorageUsageKb()} KB`,
    '',
    '--- Device & App Snapshot ---',
  ];
  for (const [k, v] of Object.entries(meta)) {
    lines.push(`${k}: ${redactSecrets(String(v))}`);
  }
  lines.push('');
  lines.push(`--- Errors & Warnings Summary (${criticalLogs.length}, newest -> oldest) ---`);
  if (criticalLogs.length === 0) {
    lines.push('(no errors or warnings recorded)');
  } else {
    for (const entry of criticalLogs.slice(0, 80)) {
      const ts = new Date(entry.ts).toISOString().slice(11, 23);
      lines.push(`[${ts}] [${entry.level.toUpperCase()}] [${entry.tag}] ${entry.message}`);
    }
  }
  lines.push('');
  lines.push(`--- Recent Timeline (${memLogs.length}, oldest -> newest) ---`);
  const chrono = [...memLogs].reverse();
  if (chrono.length === 0) {
    lines.push('(no entries recorded yet)');
  } else {
    for (const entry of chrono) {
      const ts = new Date(entry.ts).toISOString().slice(11, 23);
      lines.push(`[${ts}] [${entry.level.toUpperCase()}] [${entry.tag}] ${entry.message}`);
    }
  }
  return lines.join('\n');
}

export function downloadDiagLogFile(reportText: string): string {
  const stamp = new Date().toISOString().replace(/[:T]/g, '-').slice(0, 16);
  const filename = `jtv-logs-${stamp}.txt`;
  const blob = new Blob([reportText], { type: 'text/plain;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  return filename;
}
