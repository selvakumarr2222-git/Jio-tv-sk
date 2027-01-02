import './index.css';
import { buildDemoChannels, buildDemoEpg } from './api/demo';
import {
  ensureFreshTokens,
  fetchChannelEpg,
  fetchChannels,
  logoutJio,
  resolveStreamUrl,
  sendOtp,
  verifyOtp,
} from './api/jiotv';
import { LANGUAGE_NAMES, inferAudioLanguages, normalizeLanguageName } from './api/constants';
import {
  StreamUrlCache,
  extractHdneaToken,
  extractTokenExpiryEpochSec,
  reopenWaitMs,
  zapNeighbourIndices,
} from './api/streamCache';
import {
  DEFAULT_TAMIL_IPTV_SOURCE,
  fetchIptvSource,
  isValidHttpUrl,
  probeIptvChannels,
  resolveExternalStream,
} from './api/iptv';
import type { Channel, EpgProgram, IptvSource, IptvSourceKind } from './api/types';
import {
  DualStreamPlayer,
  type AudioTrackOption,
  type PlayerStatus,
  type QualityOption,
} from './player/engine';
import { clearFocusHighlight, focusElement, getActiveFocusable, moveFocus } from './platform/focus';
import {
  clearDiagLogs,
  downloadDiagLogFile,
  flushDiagLogsNow,
  formatDiagReport,
  getDiagLogs,
  installGlobalErrorCapture,
  loadCachedIptvChannels,
  loadCachedIptvChannelsFromIdb,
  loadCredentials,
  loadDeadIptvUrls,
  loadDefaultIptvSeeded,
  loadFavorites,
  loadHiddenChannels,
  loadIptvSources,
  loadLastChannelId,
  loadLearnedAudioLanguages,
  loadPreferredAudioLang,
  loadRecents,
  loadSettings,
  logDiag,
  logDiagDebug,
  pushRecent,
  saveCachedIptvChannels,
  saveDeadIptvUrls,
  saveDefaultIptvSeeded,
  saveFavorites,
  saveHiddenChannels,
  saveIptvSources,
  saveLearnedAudioLanguages,
  savePreferredAudioLang,
  saveSettings,
  setDiagCaptureDebug,
  type AppSettings,
  type AppTheme,
  type AspectMode,
  type ChannelViewMode,
  type StreamQuality,
  type TextScale,
} from './platform/storage';
import {
  applyBackupPayload,
  buildBackupPayload,
  downloadBackupFile,
  parseBackupText,
  serializeBackupJson,
} from './platform/backup';
import { buildQrSvg, toRawTextUrl, uploadRedactedReport } from './platform/shareQr';
import {
  exitTizenApp,
  getTizenDiagnostics,
  isEditableElement,
  loadWebApisIfTizen,
  mapKeyEvent,
  registerTizenRemoteKeys,
  type TizenInfo,
} from './platform/tizen';
import { ICONS, escapeHtml, initialsFor } from './ui/icons';

type TabId = 'live' | 'guide' | 'search' | 'favorites' | 'settings';
type LoginStep = 'phone' | 'otp';

const appRoot = document.getElementById('app')!;

const state = {
  ready: false,
  signedIn: false,
  demoMode: false,
  loginStep: 'phone' as LoginStep,
  loginMobile: '',
  loginOtp: '',
  loginBusy: false,
  loginError: '',

  tab: 'live' as TabId,
  selectedCategory: 'All',
  searchQuery: '',
  manageQuery: '',
  manageShowHiddenOnly: false,
  manageRespectLangFilter: true,
  manageExpanded: false,
  backupText: '',
  backupError: '',
  diagFilter: 'all' as 'all' | 'errors' | 'player' | 'network',
  diagShowReport: false,
  diagReportText: '',
  qrModalOpen: false,
  qrModalUrl: '',
  qrModalMode: 'page' as 'page' | 'raw',
  qrModalBusy: false,
  qrModalError: '',
  logModalOpen: false,
  logModalPage: 0,
  logModalErrorsOnly: true,
  epgWindowStartMs: getDefaultEpgWindowStart(),
  guideChannelLimit: 40,
  liveListLimit: 150,
  selectedEpgProg: null as EpgProgram | null,

  baseChannels: [] as Channel[],
  channels: [] as Channel[],
  iptvSources: loadIptvSources<IptvSource>(),
  iptvChannelsBySource: loadCachedIptvChannels<Channel>(),
  deadIptvUrls: loadDeadIptvUrls(),
  iptvFormName: '',
  iptvFormUrl: '',
  iptvFormKind: 'm3u' as IptvSourceKind,
  iptvFormTamilOnly: true,
  iptvBusy: false,
  iptvCheckingId: '' as string,
  iptvFormError: '',
  channelsLoading: false,
  channelsError: '',
  epgCache: new Map<number, EpgProgram[]>(),
  favorites: loadFavorites(),
  hiddenIds: loadHiddenChannels(),
  learnedAudioLangs: loadLearnedAudioLanguages(),
  preferredAudioLang: loadPreferredAudioLang(),
  recents: loadRecents(),
  lastChannelId: loadLastChannelId(),
  settings: loadSettings(),
  tizenInfo: null as TizenInfo | null,

  // Player state
  playerOpen: false,
  playerChannel: null as Channel | null,
  playerCatchup: null as EpgProgram | null,
  playerPlaylist: [] as Channel[],
  playerStatus: 'idle' as PlayerStatus,
  playerMessage: '',
  playerEngineLabel: 'Idle',
  playerQualities: [] as QualityOption[],
  playerAudioTracks: [] as AudioTrackOption[],
  playerOsdVisible: false,
  playerCenterFocused: false,
  playerLeftDrawerOpen: false,
  playerDrawerCategory: 'All',
  playerRightDrawerOpen: false,
  digitBuffer: '',
  sleepEndTs: 0,
};

let playerInstance: DualStreamPlayer | null = null;
let osdTimer: number | null = null;
let osdRefreshInterval: number | null = null;
let digitTimer: number | null = null;
let sleepTimer: number | null = null;
let toastTimer: number | null = null;
let okHoldTimer: number | null = null;
let okHeldSuppressChannelId: number | null = null;
let okHeldSuppressUntil = 0;
let tuneSeq = 0;
let preloadTimer: number | null = null;
let startupPreloadTimer: number | null = null;
let tokenRefreshTimer: number | null = null;
let reopenTimer: number | null = null;
let reopenTries = 0;
let reopenTroubleStartTs = 0;
let playerReachedPlaying = false;
let steadyResetTimer: number | null = null;
let preloadSeq = 0;
const streamCache = new StreamUrlCache(10, 20);
const autoRecoverAt = new Map<number, number>();
let clockInterval: number | null = null;
let lastFocusedChannelId: number | null = null;
const epgInFlight = new Set<number>();

function getDefaultEpgWindowStart(): number {
  const now = new Date();
  now.setMinutes(Math.floor(now.getMinutes() / 30) * 30, 0, 0);
  return now.getTime() - 30 * 60 * 1000;
}

function showToast(message: string, durationMs = 2400): void {
  const el = document.getElementById('tv-toast');
  if (!el) return;
  el.textContent = message;
  el.classList.remove('is-hidden');
  if (toastTimer !== null) window.clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => {
    el.classList.add('is-hidden');
  }, durationMs);
}

function hideToast(): void {
  if (toastTimer !== null) {
    window.clearTimeout(toastTimer);
    toastTimer = null;
  }
  document.getElementById('tv-toast')?.classList.add('is-hidden');
}

function formatTime(ms: number): string {
  const d = new Date(ms);
  return d.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: true });
}

function formatRemaining(endMs: number): string {
  const mins = Math.max(0, Math.round((endMs - Date.now()) / 60000));
  if (mins <= 0) return 'Ending now';
  if (mins >= 60) {
    const h = Math.floor(mins / 60);
    const r = mins % 60;
    return r > 0 ? `${h}h ${r}m left` : `${h}h left`;
  }
  return `${mins}m left`;
}

// Merge primary language + inferred pan-India multi-audio + API metadata + learned playback tracks.
function getChannelLanguages(ch: Channel): string[] {
  const out = new Set<string>();
  if (ch.language && ch.language !== 'Other') out.add(ch.language);
  if (ch.audioLanguages) {
    for (const l of ch.audioLanguages) {
      const norm = normalizeLanguageName(l) || l;
      if (norm && norm !== 'Other') out.add(norm);
    }
  }
  for (const inferred of inferAudioLanguages(ch.name, ch.language)) {
    out.add(inferred);
  }
  const learned = state.learnedAudioLangs[ch.id];
  if (learned) {
    for (const l of learned) {
      const norm = normalizeLanguageName(l) || l;
      if (norm && norm !== 'Other') out.add(norm);
    }
  }
  return out.size > 0 ? Array.from(out) : [ch.language || 'Other'];
}

function isMultiAudioChannel(ch: Channel): boolean {
  return getChannelLanguages(ch).length > 1;
}

function recordDiscoveredAudioTracks(channelId: number, tracks: AudioTrackOption[]): void {
  if (tracks.length <= 1) return;
  const discovered = new Set<string>(state.learnedAudioLangs[channelId] || []);
  const beforeSize = discovered.size;
  for (const t of tracks) {
    const norm = normalizeLanguageName(t.language) || normalizeLanguageName(t.label);
    if (norm) discovered.add(norm);
  }
  if (discovered.size > beforeSize) {
    const nextList = Array.from(discovered);
    state.learnedAudioLangs = { ...state.learnedAudioLangs, [channelId]: nextList };
    saveLearnedAudioLanguages(state.learnedAudioLangs);
    const ch = state.channels.find((c) => c.id === channelId);
    logDiag('info', 'AUDIO', `Merged audio languages for ${ch?.name || channelId}: ${nextList.join(', ')}`);
  }
}

function isChannelHidden(id: number): boolean {
  return state.hiddenIds.includes(id);
}

function toggleHideChannel(channelId: number, inSettings = false): boolean {
  const hidden = isChannelHidden(channelId);
  const next = hidden
    ? state.hiddenIds.filter((id) => id !== channelId)
    : [...state.hiddenIds, channelId];
  state.hiddenIds = next;
  saveHiddenChannels(next);
  const ch = state.channels.find((c) => c.id === channelId);
  showToast(
    hidden
      ? `Restored ${ch?.name || 'channel'}`
      : inSettings
        ? `Removed ${ch?.name || 'channel'}`
        : `Removed ${ch?.name || 'channel'} (restore in Settings)`,
  );
  return !hidden;
}

function getVisibleChannels(): Channel[] {
  if (state.hiddenIds.length === 0) return state.channels;
  const hiddenSet = new Set(state.hiddenIds);
  return state.channels.filter((c) => !hiddenSet.has(c.id));
}

function getFilteredChannels(): Channel[] {
  const visible = getVisibleChannels();
  const langs = state.settings.languages;
  if (langs.length === 0) return visible;
  return visible.filter((c) => {
    if (state.favorites.includes(c.id)) return true;
    const chLangs = getChannelLanguages(c);
    return chLangs.some((l) => langs.includes(l));
  });
}

function getCategories(list: Channel[]): Array<{ name: string; count: number }> {
  const counts = new Map<string, number>();
  for (const ch of list) {
    counts.set(ch.category, (counts.get(ch.category) || 0) + 1);
  }
  const cats = Array.from(counts.entries())
    .sort((a, b) => a[0].localeCompare(b[0]))
    .map(([name, count]) => ({ name, count }));

  return [
    { name: 'All', count: list.length },
    { name: '★ Favourites', count: list.filter((c) => state.favorites.includes(c.id)).length },
    { name: 'Recent', count: list.filter((c) => state.recents.includes(c.id)).length },
    { name: 'HD Channels', count: list.filter((c) => c.isHd).length },
    ...cats,
  ];
}

function filterByCategory(list: Channel[], category: string): Channel[] {
  if (category === 'All' || category === 'Multi-Audio') return list;
  if (category === '★ Favourites') {
    const order = new Map(state.favorites.map((id, i) => [id, i]));
    return list
      .filter((c) => order.has(c.id))
      .sort((a, b) => (order.get(a.id) ?? 0) - (order.get(b.id) ?? 0));
  }
  if (category === 'Recent') {
    const order = new Map(state.recents.map((id, i) => [id, i]));
    return list
      .filter((c) => order.has(c.id))
      .sort((a, b) => (order.get(a.id) ?? 0) - (order.get(b.id) ?? 0));
  }
  if (category === 'HD Channels') return list.filter((c) => c.isHd);
  return list.filter((c) => c.category === category);
}

function getNowAndNext(channel: Channel): { now?: EpgProgram; next?: EpgProgram; progress: number } {
  const progs = state.epgCache.get(channel.id);
  if (!progs || progs.length === 0) return { progress: 0 };
  const nowMs = Date.now();
  const idx = progs.findIndex((p) => p.startEpochMs <= nowMs && p.endEpochMs > nowMs);
  if (idx === -1) return { next: progs[0], progress: 0 };
  const cur = progs[idx];
  const pct = Math.max(0, Math.min(100, ((nowMs - cur.startEpochMs) / Math.max(1, cur.endEpochMs - cur.startEpochMs)) * 100));
  return { now: cur, next: progs[idx + 1], progress: pct };
}

function logoMarkup(ch: Channel, sizeClass = ''): string {
  if (ch.logoUrl) {
    const safeInitials = escapeHtml(initialsFor(ch.name)).replace(/'/g, '&#39;');
    return `<div class="ch-logo ${sizeClass}"><img src="${escapeHtml(ch.logoUrl)}" alt="" loading="lazy" onerror="var p=this.parentElement;if(p){this.remove();p.textContent='${safeInitials}';}" /></div>`;
  }
  return `<div class="ch-logo ${sizeClass}">${escapeHtml(initialsFor(ch.name))}</div>`;
}

function toggleFavorite(channelId: number): void {
  const exists = state.favorites.includes(channelId);
  const next = exists
    ? state.favorites.filter((id) => id !== channelId)
    : [...state.favorites, channelId];
  state.favorites = next;
  saveFavorites(next);
  const ch = state.channels.find((c) => c.id === channelId);
  showToast(exists ? `Removed ${ch?.name || 'channel'} from Favourites` : `Added ${ch?.name || 'channel'} to Favourites`);
}

function applyTextScale(scale: TextScale = state.settings.textScale): void {
  document.documentElement.dataset.textScale = scale;
}

const systemThemeQuery =
  typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    ? window.matchMedia('(prefers-color-scheme: light)')
    : null;

function applyTheme(theme: AppTheme = state.settings.theme): void {
  const resolved =
    theme === 'system' ? (systemThemeQuery?.matches ? 'light' : 'dark') : theme;
  document.documentElement.dataset.theme = resolved;
}

systemThemeQuery?.addEventListener?.('change', () => {
  if (state.settings.theme === 'system') applyTheme('system');
});

function updateSetting<K extends keyof AppSettings>(key: K, value: AppSettings[K]): void {
  state.settings = { ...state.settings, [key]: value };
  saveSettings(state.settings);
  if (key === 'quality') {
    playerInstance?.setPreferredQuality(value as StreamQuality);
  }
  if (key === 'sleepMinutes') {
    scheduleSleepTimer(value as number);
  }
  if (key === 'textScale') {
    applyTextScale(value as TextScale);
  }
  if (key === 'theme') {
    applyTheme(value as AppTheme);
  }
  if (key === 'debugLogs') {
    setDiagCaptureDebug(Boolean(value));
  }
}

function buildDiagnosticReportText(): string {
  const info = state.tizenInfo;
  const videoEl = document.getElementById('player-video') as HTMLVideoElement | null;
  const srcSummary = state.iptvSources
    .map((s) => {
      let host = 'invalid';
      try {
        host = new URL(s.url).hostname;
      } catch {
        // Ignore parse failure.
      }
      return `${s.kind}:${host}(${s.channelCount}${s.enabled ? '' : ',off'}${s.lastError ? `,err` : ''})`;
    })
    .join('; ');
  const meta: Record<string, string | number | boolean> = {
    AppVersion: 'v0.13.0',
    Environment: info?.isTizen ? 'Samsung Tizen TV' : 'Web Preview',
    Model: info?.model || 'Unknown',
    Firmware: info?.firmware || 'Unknown',
    TizenVersion: info?.platformVersion || 'Unknown',
    Network: `${info?.networkType || 'Unknown'} (onLine=${navigator.onLine})`,
    Visibility: document.visibilityState,
    WebApis_AVPlay: `${info?.hasWebApis ? 'yes' : 'no'} / ${info?.hasAvPlay ? 'yes' : 'no'}`,
    WidevineEME: info?.hasWidevineSupport ? 'yes' : 'no',
    Viewport: `${window.innerWidth}x${window.innerHeight} (dpr=${window.devicePixelRatio || 1})`,
    Mode: state.demoMode ? 'Demo' : state.signedIn ? 'SignedIn' : 'SignedOut',
    ActiveTab: state.tab,
    Theme_TextScale: `${state.settings.theme} / ${state.settings.textScale}`,
    Languages: state.settings.languages.join(', ') || 'All',
    Quality_Aspect: `${state.settings.quality} / ${state.settings.aspectMode}`,
    ApiVersionCode: state.settings.customApiVersion,
    ChannelsTotal: `${state.channels.length} (base=${state.baseChannels.length}, iptvSources=${state.iptvSources.length}, hidden=${state.hiddenIds.length}, favs=${state.favorites.length}, deadIptv=${state.deadIptvUrls.length})`,
    IptvSources: srcSummary || 'none',
    PlayerOpen: state.playerOpen,
    PlayerChannel: state.playerChannel
      ? `#${state.playerChannel.number} ${state.playerChannel.name} [${state.playerChannel.sourceType || 'jiotv'}]`
      : 'none',
    PlayerStatus: `${state.playerStatus} (${state.playerEngineLabel})`,
    PlayerMessage: state.playerMessage || 'none',
    VideoState: videoEl
      ? `ready=${videoEl.readyState} network=${videoEl.networkState} paused=${videoEl.paused} time=${videoEl.currentTime.toFixed(1)}s res=${videoEl.videoWidth}x${videoEl.videoHeight} err=${videoEl.error?.code ?? 'none'}`
      : 'none',
    UserAgent: info?.userAgent || navigator.userAgent,
  };
  return formatDiagReport(meta);
}

function captureBugSnapshot(note: string): void {
  const ch = state.playerChannel
    ? `#${state.playerChannel.number} ${state.playerChannel.name} (${state.playerStatus} / ${state.playerEngineLabel})`
    : `tab=${state.tab}`;
  logDiag('warn', 'BUG_MARK', `${note} | ${ch}${state.playerMessage ? ` | msg=${state.playerMessage}` : ''}`);
  flushDiagLogsNow();
  showToast('Bug snapshot saved to Diagnostics logs', 2200);
}

const LOG_MODAL_PAGE_SIZE = 14;
let qrUploadSeq = 0;

function closeQrShareModal(): void {
  state.qrModalOpen = false;
  state.qrModalBusy = false;
  const el = document.getElementById('qr-share-modal');
  if (el) {
    el.classList.add('is-hidden');
    el.innerHTML = '';
  }
  if (state.logModalOpen) {
    renderLogViewerModal();
  } else {
    focusElement(document.getElementById('btn-share-logs-qr'));
  }
}

function renderQrShareModal(focusId = 'btn-qr-close'): void {
  const el = document.getElementById('qr-share-modal');
  if (!el) return;
  if (!state.qrModalOpen) {
    el.classList.add('is-hidden');
    el.innerHTML = '';
    return;
  }
  el.classList.remove('is-hidden');
  let bodyHtml = '';
  if (state.qrModalBusy) {
    bodyHtml = `
      <div class="qr-code-box" style="display:flex;align-items:center;justify-content:center;color:#111827;font-weight:700;font-size:1rem">
        Uploading redacted logs…
      </div>
      <div style="font-size:0.9rem;color:#a1a1ad">Sending masked diagnostic report to dpaste.com (auto-deletes in 24h).</div>
    `;
  } else if (state.qrModalError) {
    bodyHtml = `
      <div style="color:#fca5a5;font-size:0.98rem;line-height:1.45;max-width:28rem">
        ${escapeHtml(state.qrModalError)}
      </div>
      <div class="pill-group" style="justify-content:center">
        <button id="btn-qr-retry" class="btn-primary" data-focusable="true">Retry Upload</button>
        <button id="btn-qr-fallback-logs" class="btn-secondary" data-focusable="true">Full-Screen View</button>
      </div>
    `;
  } else if (state.qrModalUrl) {
    const rawUrl = toRawTextUrl(state.qrModalUrl);
    const activeUrl = state.qrModalMode === 'raw' ? rawUrl : state.qrModalUrl;
    bodyHtml = `
      <div class="pill-group" style="justify-content:center">
        <button id="btn-qr-mode-page" class="opt-pill ${state.qrModalMode === 'page' ? 'is-selected' : ''}" data-focusable="true">Open &amp; Copy</button>
        <button id="btn-qr-mode-raw" class="opt-pill ${state.qrModalMode === 'raw' ? 'is-selected' : ''}" data-focusable="true">Save .TXT to Phone</button>
      </div>
      <div class="qr-code-box">${buildQrSvg(activeUrl)}</div>
      <div class="qr-url-row">
        <div class="qr-url-pill">${escapeHtml(activeUrl)}</div>
      </div>
      <div style="font-size:0.88rem;color:#cbd5e1;line-height:1.45">
        ${
          state.qrModalMode === 'raw'
            ? 'Scan to open the plain <strong>.txt</strong> file on your phone → tap browser menu <strong>Share / Download / Save to Files</strong>.'
            : 'Scan with your phone camera, tap <strong>Copy to Clipboard</strong>, and paste here.'
        }<br/>
        <span style="color:#94a3b8">Auto-deletes in 24h · Tokens &amp; phone numbers masked</span>
      </div>
    `;
  }

  el.innerHTML = `
    <div class="qr-modal-card" role="dialog" aria-modal="true" aria-label="Share Diagnostic Logs via QR Code">
      <h3 style="margin:0;font-size:1.35rem">Share Logs to Phone</h3>
      ${bodyHtml}
      <div class="pill-group" style="justify-content:center;margin-top:0.25rem">
        <button id="btn-qr-close" class="opt-pill" data-focusable="true">Close (Back)</button>
      </div>
    </div>
  `;

  document.getElementById('btn-qr-mode-page')?.addEventListener('click', () => {
    state.qrModalMode = 'page';
    renderQrShareModal('btn-qr-mode-page');
  });
  document.getElementById('btn-qr-mode-raw')?.addEventListener('click', () => {
    state.qrModalMode = 'raw';
    renderQrShareModal('btn-qr-mode-raw');
  });
  document.getElementById('btn-qr-close')?.addEventListener('click', () => closeQrShareModal());
  document.getElementById('btn-qr-retry')?.addEventListener('click', () => void openQrShareModal());
  document.getElementById('btn-qr-fallback-logs')?.addEventListener('click', () => {
    closeQrShareModal();
    openLogViewerModal();
  });

  const preferred =
    document.getElementById(focusId) ||
    document.getElementById('btn-qr-close') ||
    document.getElementById('btn-qr-retry') ||
    el.querySelector<HTMLElement>('[data-focusable="true"]');
  if (preferred) focusElement(preferred);
}

async function openQrShareModal(): Promise<void> {
  flushDiagLogsNow();
  const report = buildDiagnosticReportText();
  state.diagReportText = report;
  state.qrModalOpen = true;
  state.qrModalBusy = true;
  state.qrModalError = '';
  state.qrModalUrl = '';
  state.qrModalMode = 'raw';
  renderQrShareModal();
  const seq = ++qrUploadSeq;
  try {
    const url = await uploadRedactedReport(report, 'JTV Live Diagnostic Log');
    if (seq !== qrUploadSeq || !state.qrModalOpen) return;
    state.qrModalUrl = url;
    state.qrModalBusy = false;
    logDiag('info', 'DIAG', `Uploaded redacted log report to ${url}`);
    renderQrShareModal('btn-qr-mode-raw');
  } catch (err) {
    if (seq !== qrUploadSeq || !state.qrModalOpen) return;
    state.qrModalBusy = false;
    state.qrModalError =
      err instanceof Error ? err.message : 'Unable to upload logs right now. Try Full-Screen View.';
    logDiag('warn', 'DIAG', `QR share upload failed: ${state.qrModalError}`);
    renderQrShareModal('btn-qr-retry');
  }
}

function getLogModalEntries() {
  const all = getDiagLogs();
  return state.logModalErrorsOnly ? all.filter((l) => l.level !== 'info') : all;
}

function closeLogViewerModal(): void {
  state.logModalOpen = false;
  const el = document.getElementById('diag-fullscreen-modal');
  if (el) {
    el.classList.add('is-hidden');
    el.innerHTML = '';
  }
  focusElement(document.getElementById('btn-fullscreen-logs'));
}

function renderLogViewerModal(preferredFocusId = 'btn-logmodal-close'): void {
  const el = document.getElementById('diag-fullscreen-modal');
  if (!el) return;
  if (!state.logModalOpen) {
    el.classList.add('is-hidden');
    el.innerHTML = '';
    return;
  }
  const allLogs = getDiagLogs();
  const entries = getLogModalEntries();
  const totalPages = Math.max(1, Math.ceil(entries.length / LOG_MODAL_PAGE_SIZE));
  if (state.logModalPage >= totalPages) state.logModalPage = totalPages - 1;
  if (state.logModalPage < 0) state.logModalPage = 0;

  // Show newest entries on Page 1 so taking a single photo captures the latest bug.
  const newestFirst = [...entries].reverse();
  const start = state.logModalPage * LOG_MODAL_PAGE_SIZE;
  const slice = newestFirst.slice(start, start + LOG_MODAL_PAGE_SIZE);

  el.classList.remove('is-hidden');
  el.innerHTML = `
    <div class="log-modal-card" role="dialog" aria-modal="true" aria-label="Full-Screen Diagnostic Log Viewer">
      <div class="log-modal-header">
        <div>
          <h3 style="margin:0;font-size:1.3rem">Diagnostic Log Viewer <span class="row-count">(${entries.length} shown · ${allLogs.length} total)</span></h3>
          <div style="font-size:0.84rem;color:#94a3b8;margin-top:0.18rem">Newest first · Large view for clear TV photos</div>
        </div>
        <div class="pill-group">
          <button id="btn-logmodal-filter" class="opt-pill ${state.logModalErrorsOnly ? 'is-selected' : ''}" data-focusable="true">
            ${state.logModalErrorsOnly ? 'Showing: Errors & Warns' : 'Showing: All Logs'}
          </button>
          <button id="btn-logmodal-qr" class="btn-primary" data-focusable="true">Share QR</button>
          <button id="btn-logmodal-close" class="opt-pill" data-focusable="true">Close</button>
        </div>
      </div>
      <div class="log-modal-lines" id="log-modal-lines">
        ${
          slice.length === 0
            ? `<div class="log-info" style="padding:1rem 0">${
                state.logModalErrorsOnly
                  ? 'No errors or warnings recorded yet. Press "Showing: Errors & Warns" to view all logs.'
                  : 'No diagnostic events recorded yet.'
              }</div>`
            : slice
                .map(
                  (l) =>
                    `<div class="log-${l.level}">[${new Date(l.ts).toLocaleTimeString('en-IN', {
                      hour12: false,
                    })}] [${l.level.toUpperCase()}] [${escapeHtml(l.tag)}] ${escapeHtml(l.message)}</div>`,
                )
                .join('')
        }
      </div>
      <div class="log-modal-footer">
        <div class="pill-group">
          <button id="btn-logmodal-prev" class="opt-pill" data-focusable="true" ${state.logModalPage <= 0 ? 'disabled' : ''}>← Prev</button>
          <span style="font-weight:700;color:#f5f5f7;padding:0 0.5rem">Page ${state.logModalPage + 1} / ${totalPages}</span>
          <button id="btn-logmodal-next" class="opt-pill" data-focusable="true" ${state.logModalPage >= totalPages - 1 ? 'disabled' : ''}>Next →</button>
        </div>
        <span>Arrows to navigate · CH↑/CH↓ or Prev/Next to flip pages · Back to close</span>
      </div>
    </div>
  `;

  document.getElementById('btn-logmodal-filter')?.addEventListener('click', () => {
    state.logModalErrorsOnly = !state.logModalErrorsOnly;
    state.logModalPage = 0;
    renderLogViewerModal('btn-logmodal-filter');
  });
  document.getElementById('btn-logmodal-prev')?.addEventListener('click', () => {
    if (state.logModalPage > 0) {
      state.logModalPage -= 1;
      renderLogViewerModal('btn-logmodal-prev');
    }
  });
  document.getElementById('btn-logmodal-next')?.addEventListener('click', () => {
    if (state.logModalPage < totalPages - 1) {
      state.logModalPage += 1;
      renderLogViewerModal('btn-logmodal-next');
    }
  });
  document.getElementById('btn-logmodal-qr')?.addEventListener('click', () => {
    void openQrShareModal();
  });
  document.getElementById('btn-logmodal-close')?.addEventListener('click', () => closeLogViewerModal());

  const target =
    document.getElementById(preferredFocusId) ||
    el.querySelector<HTMLElement>('[data-focusable="true"]:not([disabled])');
  if (target && !target.hasAttribute('disabled')) {
    focusElement(target);
  } else {
    focusElement(document.getElementById('btn-logmodal-close'));
  }
}

function openLogViewerModal(): void {
  const all = getDiagLogs();
  const hasErrorsOrWarns = all.some((l) => l.level !== 'info');
  state.logModalErrorsOnly = hasErrorsOrWarns;
  state.logModalPage = 0;
  state.logModalOpen = true;
  renderLogViewerModal('btn-logmodal-close');
}

function scheduleSleepTimer(minutes: number): void {
  if (sleepTimer !== null) {
    window.clearTimeout(sleepTimer);
    sleepTimer = null;
  }
  if (minutes <= 0) {
    state.sleepEndTs = 0;
    return;
  }
  state.sleepEndTs = Date.now() + minutes * 60 * 1000;
  sleepTimer = window.setTimeout(() => {
    void closePlayer();
    state.sleepEndTs = 0;
    state.settings = { ...state.settings, sleepMinutes: 0 };
    saveSettings(state.settings);
    showToast('Sleep timer stopped playback');
  }, minutes * 60 * 1000);
}

async function ensureEpgForChannels(list: Channel[], limit = 18): Promise<void> {
  const slice = list.slice(0, limit);
  const tasks: Promise<void>[] = [];

  for (const ch of slice) {
    if (state.epgCache.has(ch.id)) continue;
    if (state.demoMode) {
      state.epgCache.set(ch.id, buildDemoEpg(ch, 0));
      continue;
    }
    tasks.push(
      fetchChannelEpg(ch.id, 0)
        .then((epg) => {
          state.epgCache.set(ch.id, epg);
        })
        .catch(() => {
          // Ignore individual channel EPG failures quietly.
        }),
    );
  }

  if (tasks.length > 0) {
    await Promise.allSettled(tasks);
    if (!state.playerOpen && (state.tab === 'guide' || state.tab === 'live')) {
      renderApp(false);
    }
  }
}

function rebuildChannelsList(): void {
  const merged: Channel[] = [...state.baseChannels];
  const seenIds = new Set<number>(merged.map((c) => c.id));
  for (const src of state.iptvSources) {
    if (!src.enabled) continue;
    const list = state.iptvChannelsBySource[src.id] || [];
    for (const ch of list) {
      if (seenIds.has(ch.id)) continue;
      seenIds.add(ch.id);
      merged.push(ch);
    }
  }
  state.channels = merged;
}

function cancelStartupPreload(): void {
  if (startupPreloadTimer !== null) {
    window.clearTimeout(startupPreloadTimer);
    startupPreloadTimer = null;
  }
}

// Pre-warm the last watched (or first favourite/live) Jio channel right after catalog loads.
function scheduleStartupPreload(): void {
  cancelStartupPreload();
  if (state.demoMode || state.playerOpen || !state.signedIn) return;
  const creds = loadCredentials();
  if (!creds?.accessToken) return;
  const filtered = getFilteredChannels().filter(
    (c) => c.sourceType !== 'iptv' && c.sourceType !== 'addon',
  );
  const candidates = [
    filtered.find((c) => c.id === state.lastChannelId),
    filtered.find((c) => state.favorites.includes(c.id)),
    filtered[0],
  ].filter((c, i, arr): c is Channel => Boolean(c) && arr.findIndex((x) => x?.id === c!.id) === i);
  if (candidates.length === 0) return;

  const tokenAtStart = creds.accessToken;
  startupPreloadTimer = window.setTimeout(() => {
    startupPreloadTimer = null;
    void (async () => {
      for (const target of candidates.slice(0, 2)) {
        if (state.playerOpen || state.demoMode || !state.signedIn) return;
        if (streamCache.hasValid(target.id, tokenAtStart)) continue;
        try {
          const src = await resolveStreamUrl(target, undefined, false);
          if (state.playerOpen) return;
          const latestToken = loadCredentials()?.accessToken || tokenAtStart;
          if (streamCache.put(target.id, src, latestToken)) {
            logDiag('info', 'PRELOAD', `Pre-warmed startup channel #${target.number} ${target.name}.`);
          }
        } catch {
          // Ignore quiet background warm failure.
        }
      }
    })();
  }, 600);
}

function getDeadUrlSet(): Set<string> {
  return new Set(state.deadIptvUrls);
}

function markIptvUrlOffline(channel: Channel, reason: string): boolean {
  if (!state.settings.autoRemoveOfflineIptv || !channel.directStreamUrl) return false;
  if (channel.sourceType !== 'iptv' && channel.sourceType !== 'addon') return false;
  const deadUrl = channel.directStreamUrl;
  if (!state.deadIptvUrls.includes(deadUrl)) {
    state.deadIptvUrls = [deadUrl, ...state.deadIptvUrls].slice(0, 500);
    saveDeadIptvUrls(state.deadIptvUrls);
  }
  if (channel.playlistId && state.iptvChannelsBySource[channel.playlistId]) {
    const filtered = state.iptvChannelsBySource[channel.playlistId].filter(
      (c) => c.directStreamUrl !== deadUrl,
    );
    state.iptvChannelsBySource = {
      ...state.iptvChannelsBySource,
      [channel.playlistId]: filtered,
    };
    saveCachedIptvChannels(state.iptvChannelsBySource);
    state.iptvSources = state.iptvSources.map((s) =>
      s.id === channel.playlistId ? { ...s, channelCount: filtered.length } : s,
    );
    saveIptvSources(state.iptvSources);
  }
  rebuildChannelsList();
  logDiag('warn', 'IPTV', `Removed offline channel "${channel.name}" (${reason})`);
  showToast(`Removed offline channel: ${channel.name}`, 3000);
  return true;
}

async function checkAndCleanIptvSource(sourceId: string): Promise<void> {
  const src = state.iptvSources.find((s) => s.id === sourceId);
  const existing = state.iptvChannelsBySource[sourceId] || [];
  if (!src || existing.length === 0) {
    showToast('No channels loaded to check');
    return;
  }
  state.iptvCheckingId = sourceId;
  renderApp(false);
  showToast(`Checking ${existing.length} channels in ${src.name}…`, 2200);
  try {
    const res = await probeIptvChannels(existing, 6);
    if (res.deadUrls.length > 0) {
      const deadSet = new Set([...state.deadIptvUrls, ...res.deadUrls]);
      state.deadIptvUrls = Array.from(deadSet).slice(0, 500);
      saveDeadIptvUrls(state.deadIptvUrls);
    }
    state.iptvChannelsBySource = { ...state.iptvChannelsBySource, [sourceId]: res.alive };
    saveCachedIptvChannels(state.iptvChannelsBySource);
    state.iptvSources = state.iptvSources.map((s) =>
      s.id === sourceId ? { ...s, channelCount: res.alive.length, lastSyncTs: Date.now() } : s,
    );
    saveIptvSources(state.iptvSources);
    rebuildChannelsList();
    showToast(
      res.deadUrls.length > 0
        ? `Removed ${res.deadUrls.length} offline channel${res.deadUrls.length === 1 ? '' : 's'} (${res.alive.length} active)`
        : `All ${res.checked} channels reachable or protected`,
      3200,
    );
  } finally {
    state.iptvCheckingId = '';
    renderApp(false);
  }
}

function seedDefaultTamilIptvIfNeeded(): void {
  if (loadDefaultIptvSeeded()) return;
  saveDefaultIptvSeeded(true);
  if (!state.iptvSources.some((s) => s.id === DEFAULT_TAMIL_IPTV_SOURCE.id)) {
    state.iptvSources = [{ ...DEFAULT_TAMIL_IPTV_SOURCE }, ...state.iptvSources];
    saveIptvSources(state.iptvSources);
  }
}

async function syncIptvSource(sourceId: string, silent = false): Promise<void> {
  const idx = state.iptvSources.findIndex((s) => s.id === sourceId);
  if (idx === -1) return;
  const src = state.iptvSources[idx];
  const baseNumber = src.kind === 'addon' ? 9501 + idx * 100 : 9001 + idx * 100;
  try {
    const channels = await fetchIptvSource(src, baseNumber, getDeadUrlSet());
    state.iptvChannelsBySource = { ...state.iptvChannelsBySource, [src.id]: channels };
    saveCachedIptvChannels(state.iptvChannelsBySource);
    const updated: IptvSource = {
      ...src,
      lastSyncTs: Date.now(),
      channelCount: channels.length,
      lastError: undefined,
    };
    state.iptvSources = state.iptvSources.map((s) => (s.id === src.id ? updated : s));
    saveIptvSources(state.iptvSources);
    rebuildChannelsList();
    if (!silent) {
      showToast(
        channels.length === 0
          ? `Synced ${src.name}: 0 ${src.tamilOnly ? 'Tamil ' : ''}channels matched`
          : `Synced ${src.name}: ${channels.length} channel${channels.length === 1 ? '' : 's'}`,
      );
    }
    logDiag('info', 'IPTV', `Synced "${src.name}" (${src.kind}): ${channels.length} channels`);
  } catch (err) {
    const msg = (err as Error).message || 'Failed to load source';
    const updated: IptvSource = { ...src, lastError: msg };
    state.iptvSources = state.iptvSources.map((s) => (s.id === src.id ? updated : s));
    saveIptvSources(state.iptvSources);
    if (!silent) showToast(`IPTV error: ${msg}`, 3400);
    logDiag('warn', 'IPTV', `"${src.name}" sync failed: ${msg}`);
  }
}

async function loadCatalog(force = false, preserveFocus = false): Promise<void> {
  state.channelsLoading = true;
  state.channelsError = '';
  renderApp(false);

  try {
    seedDefaultTamilIptvIfNeeded();
    if (state.demoMode) {
      const demo = buildDemoChannels();
      state.baseChannels = demo;
      for (const ch of demo) {
        state.epgCache.set(ch.id, buildDemoEpg(ch, 0));
      }
      if (state.favorites.length === 0) {
        state.favorites = [144, 177, 198, 173];
        saveFavorites(state.favorites);
      }
    } else {
      const result = await fetchChannels(force);
      state.baseChannels = result.channels;
      void ensureEpgForChannels(result.channels.slice(0, 14), 14);
    }
    rebuildChannelsList();
    scheduleStartupPreload();
    // Quietly refresh any enabled IPTV playlist that hasn't been synced yet.
    const pendingSync = state.iptvSources.filter(
      (s) => s.enabled && (s.lastSyncTs === 0 || (state.iptvChannelsBySource[s.id]?.length || 0) === 0),
    );
    if (pendingSync.length > 0 && !state.demoMode) {
      void (async () => {
        for (const s of pendingSync) {
          await syncIptvSource(s.id, true);
        }
        if (!state.playerOpen && (state.tab === 'live' || state.tab === 'settings')) {
          renderApp(false);
        }
      })();
    }
  } catch (err) {
    state.channelsError = (err as Error).message;
  } finally {
    state.channelsLoading = false;
    renderApp(!preserveFocus);
  }
}

function captureFocusSelector(el: Element | null): string | null {
  if (!(el instanceof HTMLElement)) return null;
  if (el.id) return `#${CSS.escape(el.id)}`;
  const attrs = [
    'data-setting-quality',
    'data-setting-aspect',
    'data-setting-view',
    'data-setting-textscale',
    'data-setting-theme',
    'data-setting-sleep',
    'data-toggle-lang',
    'data-pref-audio',
    'data-iptv-kind',
    'data-iptv-toggle',
    'data-iptv-tamil',
    'data-iptv-check',
    'data-iptv-refresh',
    'data-iptv-delete',
    'data-manage-toggle',
    'data-category',
    'data-nav',
    'data-play-id',
    'data-fav-id',
    'data-channel-id',
  ];
  for (const attr of attrs) {
    const val = el.getAttribute(attr);
    if (val !== null) return `[${attr}="${CSS.escape(val)}"]`;
  }
  return null;
}

function cancelTokenRefresh(): void {
  if (tokenRefreshTimer !== null) {
    window.clearTimeout(tokenRefreshTimer);
    tokenRefreshTimer = null;
  }
}

function cancelReopenTimers(): void {
  if (reopenTimer !== null) {
    window.clearTimeout(reopenTimer);
    reopenTimer = null;
  }
  if (steadyResetTimer !== null) {
    window.clearTimeout(steadyResetTimer);
    steadyResetTimer = null;
  }
}

/** Proactively fetches a fresh __hdnea__ token ~35s BEFORE expiry and swaps it in-flight (zero drop!). */
function scheduleLiveTokenRefresh(channel: Channel, streamUrl: string, myTuneSeq: number): void {
  cancelTokenRefresh();
  if (
    state.demoMode ||
    state.playerCatchup ||
    channel.sourceType === 'iptv' ||
    channel.sourceType === 'addon'
  ) {
    return;
  }
  const expSec = extractTokenExpiryEpochSec(extractHdneaToken(streamUrl));
  if (!expSec) return;
  const nowSec = Math.floor(Date.now() / 1000);
  // Refresh 35s before expiry (minimum 20s wait so we never spin in a tight loop).
  const delaySec = Math.max(20, expSec - nowSec - 35);
  tokenRefreshTimer = window.setTimeout(() => {
    tokenRefreshTimer = null;
    if (myTuneSeq !== tuneSeq || !state.playerOpen || state.playerChannel?.id !== channel.id) {
      return;
    }
    void (async () => {
      try {
        const fresh = await resolveStreamUrl(channel, undefined, false);
        if (myTuneSeq !== tuneSeq || !state.playerOpen || state.playerChannel?.id !== channel.id) {
          return;
        }
        playerInstance?.updateStreamToken(fresh.url);
        scheduleLiveTokenRefresh(channel, fresh.url, myTuneSeq);
      } catch {
        // Retry once more in 12s before the token actually expires.
        if (myTuneSeq === tuneSeq && state.playerOpen) {
          tokenRefreshTimer = window.setTimeout(() => {
            tokenRefreshTimer = null;
            if (myTuneSeq === tuneSeq && state.playerOpen) {
              scheduleLiveTokenRefresh(channel, streamUrl, myTuneSeq);
            }
          }, 12_000);
        }
      }
    })();
  }, delaySec * 1000);
}

function scheduleReopen(channel: Channel, reason: string, isGone: boolean): boolean {
  if (!state.playerOpen || state.playerChannel?.id !== channel.id) return false;
  if (reopenTimer !== null) return true;
  if (reopenTroubleStartTs === 0) reopenTroubleStartTs = Date.now();
  const troubleMs = Date.now() - reopenTroubleStartTs;
  const waitMs = reopenWaitMs(reopenTries, troubleMs, playerReachedPlaying, isGone);
  if (waitMs === null) {
    reopenTroubleStartTs = 0;
    return false;
  }
  reopenTries += 1;
  logDiag('warn', 'RECOVER', `Reconnecting ${channel.name} in ${waitMs}ms (try #${reopenTries}, ${reason})`);
  if (playerReachedPlaying) {
    showToast('Reconnecting stream…', 1800);
  }
  const mySeq = tuneSeq;
  reopenTimer = window.setTimeout(() => {
    reopenTimer = null;
    if (mySeq !== tuneSeq || !state.playerOpen || state.playerChannel?.id !== channel.id) return;
    void openPlayer(channel, state.playerPlaylist, state.playerCatchup || undefined, true, true);
  }, waitMs);
  return true;
}

function buildShellIfNeeded(): void {
  if (document.getElementById('shell-root')) return;
  appRoot.innerHTML = `
    <div id="shell-root"></div>
    <div id="player-layer" class="player-layer is-hidden">
      <video id="player-video" class="player-video aspect-contain" playsinline autoplay></video>
      <div id="player-status" class="player-status-card" style="display:none"></div>
      <div id="player-center-osd" class="player-center-osd is-hidden"></div>
      <div id="player-card-osd" class="player-card-osd is-hidden"></div>
      <div id="player-drawer-left" class="player-drawer-left is-hidden"></div>
      <div id="player-drawer-right" class="player-drawer-right is-hidden"></div>
    </div>
    <div id="digit-osd" class="digit-osd is-hidden"></div>
    <div id="diag-fullscreen-modal" class="tv-modal-backdrop is-hidden"></div>
    <div id="qr-share-modal" class="tv-modal-backdrop is-hidden"></div>
    <div id="tv-toast" class="toast is-hidden"></div>
  `;

  window.addEventListener('online', () => {
    if (state.playerOpen && state.playerChannel && state.playerStatus === 'error') {
      showToast('Back online — resuming channel…', 2000);
      void openPlayer(state.playerChannel, state.playerPlaylist, state.playerCatchup || undefined, true);
    }
  });

  const videoEl = document.getElementById('player-video') as HTMLVideoElement;
  videoEl.addEventListener('click', () => {
    if (!state.playerOpen || state.playerLeftDrawerOpen || state.playerRightDrawerOpen) return;
    if (state.playerOsdVisible) {
      hidePlayerCardOsd();
    } else {
      showPlayerCardOsd(true, true);
    }
  });
  playerInstance = new DualStreamPlayer(videoEl, {
    onStatus: (status, detail) => {
      const prev = state.playerStatus;
      state.playerStatus = status;
      state.playerMessage = detail || '';
      if (prev !== status) {
        logDiagDebug('PLAYER', `status ${prev} -> ${status}${detail ? ` (${detail})` : ''}`);
      }
      updatePlayerStatusCard();
      if (!state.playerOpen) return;
      if (status === 'playing') {
        playerReachedPlaying = true;
        if (steadyResetTimer === null) {
          const isExternal =
            state.playerChannel?.sourceType === 'iptv' ||
            state.playerChannel?.sourceType === 'addon';
          steadyResetTimer = window.setTimeout(() => {
            steadyResetTimer = null;
            if (state.playerOpen && state.playerStatus === 'playing') {
              reopenTries = 0;
              reopenTroubleStartTs = 0;
            }
          }, isExternal ? 15_000 : 60_000);
        }
      }
      if (status === 'paused') {
        showPlayerCardOsd(false, state.playerCenterFocused);
      } else if (status === 'playing' && state.playerOsdVisible) {
        if (prev === 'paused' || prev === 'loading') {
          showPlayerCardOsd(true, state.playerCenterFocused);
        } else {
          resetOsdAutoHide(true);
        }
      }
    },
    onTracks: (qualities, audioTracks) => {
      state.playerQualities = qualities;
      state.playerAudioTracks = audioTracks;
      if (state.playerChannel && audioTracks.length > 1) {
        recordDiscoveredAudioTracks(state.playerChannel.id, audioTracks);
      }
      if (state.playerRightDrawerOpen) renderPlayerRightDrawer(false);
    },
    onEngineInfo: (info) => {
      state.playerEngineLabel = info;
      if (state.playerRightDrawerOpen) renderPlayerRightDrawer(false);
    },
    onTokenExpired: (channelId, reason) => {
      const ch = state.playerChannel;
      if (
        !state.playerOpen ||
        !ch ||
        ch.id !== channelId ||
        state.demoMode ||
        ch.sourceType === 'iptv' ||
        ch.sourceType === 'addon'
      ) {
        return false;
      }
      const last = autoRecoverAt.get(channelId) || 0;
      if (Date.now() - last < 15_000) return false;
      autoRecoverAt.set(channelId, Date.now());
      streamCache.remove(channelId);
      logDiag('warn', 'PLAYBACK', `Refreshing token for ${ch.name} after ${reason}…`);
      const mySeq = tuneSeq;
      void (async () => {
        try {
          const fresh = await resolveStreamUrl(ch, state.playerCatchup || undefined, false);
          if (mySeq !== tuneSeq || !state.playerOpen) return;
          if (!playerInstance?.updateStreamToken(fresh.url)) {
            void openPlayer(ch, state.playerPlaylist, state.playerCatchup || undefined, true, true);
          } else {
            scheduleLiveTokenRefresh(ch, fresh.url, mySeq);
          }
        } catch {
          void openPlayer(ch, state.playerPlaylist, state.playerCatchup || undefined, true, true);
        }
      })();
      return true;
    },
    onStreamStall: (channelId, reason) => {
      const ch = state.playerChannel;
      if (!state.playerOpen || !ch || ch.id !== channelId) return false;
      return scheduleReopen(ch, reason, false);
    },
    onFatalPlaybackError: (channelId, reason, isGone) => {
      const ch = state.playerChannel;
      if (!state.playerOpen || !ch || ch.id !== channelId) return false;
      // For offline external IPTV channels that never played or returned 404/410, auto-clean them!
      const isExternal = ch.sourceType === 'iptv' || ch.sourceType === 'addon';
      if (isExternal && !playerReachedPlaying && (isGone || reopenTries >= 1)) {
        if (markIptvUrlOffline(ch, reason)) {
          state.playerStatus = 'error';
          state.playerMessage = `Offline channel removed (${reason}). Press ↑/↓ to watch another channel.`;
          updatePlayerStatusCard();
          return true;
        }
      }
      if (scheduleReopen(ch, reason, isGone)) {
        return true;
      }
      if (isExternal && markIptvUrlOffline(ch, reason)) {
        state.playerStatus = 'error';
        state.playerMessage = `Offline channel removed (${reason}). Press ↑/↓ to watch another channel.`;
        updatePlayerStatusCard();
        return true;
      }
      return false;
    },
  });
  playerInstance.setPreferredQuality(state.settings.quality);
}

function renderApp(autoFocus = false): void {
  buildShellIfNeeded();
  const shell = document.getElementById('shell-root')!;

  if (!state.signedIn && !state.demoMode) {
    shell.innerHTML = renderLoginHtml();
    wireLoginEvents();
    if (autoFocus) {
      const first = shell.querySelector<HTMLElement>('[data-focusable="true"]');
      focusElement(first, false);
    }
    return;
  }

  const prevFocusSel = captureFocusSelector(document.activeElement);
  const filtered = getFilteredChannels();

  shell.innerHTML = `
    <div class="app-shell">
      ${renderNavRailHtml()}
      <main class="stage">
        ${renderTabHtml(filtered)}
      </main>
    </div>
  `;

  wireShellEvents();
  updateClock();

  if (state.playerOpen) return;

  if (autoFocus) {
    let target: HTMLElement | null = null;
    if (lastFocusedChannelId !== null) {
      target = shell.querySelector<HTMLElement>(`[data-channel-id="${lastFocusedChannelId}"]`);
    }
    if (!target) {
      target =
        shell.querySelector<HTMLElement>('.stage [data-focusable="true"]') ||
        shell.querySelector<HTMLElement>(`[data-nav="${state.tab}"]`);
    }
    focusElement(target);
  } else if (prevFocusSel) {
    const restore =
      shell.querySelector<HTMLElement>(prevFocusSel) ||
      shell.querySelector<HTMLElement>('.stage [data-focusable="true"]') ||
      shell.querySelector<HTMLElement>(`[data-nav="${state.tab}"]`);
    if (restore) focusElement(restore, false);
  }
}

function renderLoginHtml(): string {
  const isOtp = state.loginStep === 'otp';
  return `
    <div class="login-shell">
      <div class="login-card">
        <div style="display:flex;align-items:center;gap:0.85rem">
          <div class="brand-glyph" style="width:2.7rem;height:2.7rem">${ICONS.brand}</div>
          <div>
            <h1 class="login-title">JTV Live</h1>
            <p class="login-sub">Samsung Tizen 10 · Everyday TV UI</p>
          </div>
        </div>

        ${state.loginError ? `<div class="login-error">${escapeHtml(state.loginError)}</div>` : ''}

        ${
          !isOtp
            ? `
              <div>
                <label class="field-label" for="input-mobile">Jio Mobile Number (+91)</label>
                <input id="input-mobile" class="tv-input" style="width:100%" type="tel" maxlength="10"
                       inputmode="numeric" placeholder="9876543210" readonly data-tv-input="true"
                       value="${escapeHtml(state.loginMobile)}" data-focusable="true" data-focus-group="login" />
              </div>
              <div class="login-actions">
                <button id="btn-send-otp" class="btn-primary" style="flex:1" data-focusable="true" data-focus-group="login" ${state.loginBusy ? 'disabled' : ''}>
                  ${state.loginBusy ? 'Sending…' : 'Send OTP'}
                </button>
              </div>
            `
            : `
              <div>
                <label class="field-label" for="input-otp">Enter OTP sent to +91 ${escapeHtml(state.loginMobile)}</label>
                <input id="input-otp" class="tv-input" style="width:100%;letter-spacing:0.25em;font-size:1.25rem;text-align:center"
                       type="tel" maxlength="6" inputmode="numeric" placeholder="••••••" readonly data-tv-input="true"
                       value="${escapeHtml(state.loginOtp)}" data-focusable="true" data-focus-group="login" />
              </div>
              <div class="login-actions">
                <button id="btn-verify-otp" class="btn-primary" style="flex:1" data-focusable="true" data-focus-group="login" ${state.loginBusy ? 'disabled' : ''}>
                  ${state.loginBusy ? 'Signing in…' : 'Verify & Sign In'}
                </button>
                <button id="btn-back-phone" class="btn-secondary" data-focusable="true" data-focus-group="login">
                  Change Number
                </button>
              </div>
            `
        }

        <div class="login-divider">or test first</div>
        <button id="btn-demo-mode" class="btn-secondary" style="width:100%" data-focusable="true" data-focus-group="login">
          Preview TV UI (Demo Mode)
        </button>

        <p class="login-note">
          Independent unofficial client. Sign in only with your own Jio account.
          Demo mode lets you test the layout, D-pad remote, EPG grid, and HLS player immediately using a public test stream.
        </p>
      </div>
    </div>
  `;
}

function renderNavRailHtml(): string {
  const items: Array<{ id: TabId; label: string; icon: string }> = [
    { id: 'live', label: 'Live TV', icon: ICONS.tv },
    { id: 'guide', label: 'Guide', icon: ICONS.guide },
    { id: 'search', label: 'Search', icon: ICONS.search },
    { id: 'favorites', label: 'Favourites', icon: ICONS.star },
    { id: 'settings', label: 'Settings', icon: ICONS.settings },
  ];

  const statusText = state.demoMode ? 'Demo Preview' : state.signedIn ? 'Jio Connected' : 'Signed out';
  const dotClass = state.demoMode ? 'is-demo' : state.signedIn ? '' : 'is-off';

  return `
    <aside class="nav-rail">
      <div class="brand-mark">
        <div class="brand-glyph">${ICONS.brand}</div>
        <div>
          <div class="brand-name">JTV Live</div>
          <div class="brand-sub">Tizen 10</div>
        </div>
      </div>
      <nav class="nav-items">
        ${items
          .map(
            (item) => `
          <button id="nav-${item.id}" class="nav-btn ${state.tab === item.id ? 'is-active' : ''}"
                  data-nav="${item.id}" data-focusable="true" data-focus-group="nav">
            ${item.icon}
            <span>${item.label}</span>
          </button>`,
          )
          .join('')}
      </nav>
      <div class="nav-footer">
        <div class="clock-readout" id="live-clock">--:--</div>
        <div class="status-line">
          <span class="status-dot ${dotClass}"></span>
          <span>${statusText}</span>
        </div>
      </div>
    </aside>
  `;
}

function sourceBadgeHtml(ch: Channel): string {
  if (ch.sourceType === 'iptv') return '<span class="badge-subtle badge-iptv">IPTV</span>';
  if (ch.sourceType === 'addon') return '<span class="badge-subtle badge-addon">Addon</span>';
  return '';
}

function renderTabHtml(filtered: Channel[]): string {
  if (state.channelsLoading && state.channels.length === 0) {
    return `
      <div class="empty-state" style="margin-top:4rem">
        <div class="spinner"></div>
        <h3>Loading channels…</h3>
        <p>${state.demoMode ? 'Preparing preview catalog.' : 'Fetching channel list from JioTV.'}</p>
      </div>
    `;
  }

  if (state.channelsError && state.channels.length === 0) {
    return `
      <div class="empty-state" style="margin-top:4rem">
        <h3>Couldn’t load channels</h3>
        <p>${escapeHtml(state.channelsError)}</p>
        <div style="margin-top:1rem">
          <button id="btn-retry-channels" class="btn-primary" data-focusable="true">Retry</button>
        </div>
      </div>
    `;
  }

  switch (state.tab) {
    case 'live':
      return renderLiveTab(filtered);
    case 'guide':
      return renderGuideTab(filtered);
    case 'search':
      return renderSearchTab(filtered);
    case 'favorites':
      return renderFavoritesTab(filtered);
    case 'settings':
      return renderSettingsTab();
  }
}

function renderChannelCard(ch: Channel, group: string, prefix: string): string {
  const { now, progress } = getNowAndNext(ch);
  const isFav = state.favorites.includes(ch.id);
  const isMulti = isMultiAudioChannel(ch);
  const langs = getChannelLanguages(ch);
  return `
    <button id="${prefix}-${ch.id}" class="channel-card" data-channel-id="${ch.id}"
            data-focusable="true" data-focus-group="${group}">
      <div class="channel-card-top">
        ${logoMarkup(ch)}
        <div class="ch-info">
          <div class="ch-num">
            <span>CH ${ch.number}</span>
            ${sourceBadgeHtml(ch)}
            ${ch.isHd ? '<span class="badge-subtle badge-hd">HD</span>' : ''}
            ${ch.isDrmHint ? '<span class="badge-subtle badge-drm">DRM</span>' : ''}
            ${isMulti ? `<span class="badge-subtle badge-multi" title="${escapeHtml(langs.join(', '))}">${langs.length}A</span>` : ''}
            ${isFav ? '<span class="fav-star" title="Favourite">★</span>' : ''}
          </div>
          <div class="ch-name">${escapeHtml(ch.name)}</div>
        </div>
      </div>
      <div class="ch-show">${escapeHtml(now?.title || `${ch.category} · ${isMulti ? langs.slice(0, 3).join(', ') : ch.language}`)}</div>
      <div class="ch-progress"><span style="width:${Math.round(progress)}%"></span></div>
    </button>
  `;
}

function renderLiveTab(filtered: Channel[]): string {
  const categories = getCategories(filtered);
  if (!categories.some((c) => c.name === state.selectedCategory)) {
    state.selectedCategory = 'All';
  }
  const visible = filterByCategory(filtered, state.selectedCategory);
  const shown = visible.slice(0, state.liveListLimit);
  const remainingCount = Math.max(0, visible.length - shown.length);

  return `
    <header class="stage-header">
      <h1 class="stage-title">Live TV</h1>
      <div class="stage-meta">
        ${state.demoMode ? '<span class="badge-amber">Demo Mode</span>' : ''}
        <span>${visible.length} in ${escapeHtml(state.selectedCategory)}</span>
      </div>
    </header>
    <div class="two-pane">
      <div class="pane-cats">
        ${categories
          .map(
            (cat, i) => `
          <button id="cat-${i}" class="cat-pill ${state.selectedCategory === cat.name ? 'is-selected' : ''}"
                  data-category="${escapeHtml(cat.name)}" data-focusable="true" data-focus-group="cats">
            <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${escapeHtml(cat.name)}</span>
            <span class="cat-count">${cat.count}</span>
          </button>`,
          )
          .join('')}
      </div>
      <div class="pane-list">
        ${
          visible.length === 0
            ? `<div class="empty-state"><h3>No channels here</h3><p>Hold OK on any channel to add it to Favourites, or adjust your language filter in Settings.</p></div>`
            : state.settings.viewMode === 'grid'
              ? `<div class="channel-row">${shown.map((c) => renderChannelCard(c, 'live-list', 'lg')).join('')}</div>`
              : `<div class="channel-list">
                  ${shown
                    .map((ch) => {
                      const { now } = getNowAndNext(ch);
                      const isFav = state.favorites.includes(ch.id);
                      const langs = getChannelLanguages(ch);
                      const isMulti = langs.length > 1;
                      return `
                    <button id="lv-${ch.id}" class="channel-row-item" data-channel-id="${ch.id}"
                            data-focusable="true" data-focus-group="live-list">
                      <span class="ch-index">${ch.number}</span>
                      ${logoMarkup(ch, 'sm')}
                      <span class="ch-name">${escapeHtml(ch.name)}</span>
                      <span class="ch-show">${escapeHtml(now?.title || `${isMulti ? langs.slice(0, 3).join(', ') : ch.language} · ${ch.category}`)}</span>
                      <span class="ch-row-badges">
                        ${isFav ? '<span class="fav-star">★</span>' : ''}
                        ${sourceBadgeHtml(ch)}
                        ${isMulti ? `<span class="badge-subtle badge-multi">${langs.length} Audio</span>` : ''}
                        ${ch.isHd ? '<span class="badge-subtle badge-hd">HD</span>' : ''}
                        ${ch.isDrmHint ? '<span class="badge-subtle badge-drm">DRM</span>' : ''}
                      </span>
                    </button>`;
                    })
                    .join('')}
                </div>`
        }
        ${
          remainingCount > 0
            ? `<div style="display:flex;justify-content:center;padding:1rem 0 1.4rem">
                <button id="btn-live-more" class="btn-secondary" data-focusable="true" data-focus-group="live-list">
                  Show More (${remainingCount} remaining)
                </button>
              </div>`
            : ''
        }
      </div>
    </div>
  `;
}

function renderGuideTab(filtered: Channel[]): string {
  const windowMs = 3 * 60 * 60 * 1000;
  const startMs = state.epgWindowStartMs;
  const endMs = startMs + windowMs;
  const nowMs = Date.now();
  const atNow = Math.abs(startMs - getDefaultEpgWindowStart()) < 5 * 60 * 1000;
  const guideChannels = filtered.slice(0, state.guideChannelLimit);

  const ticks: string[] = [];
  for (let i = 0; i < 6; i += 1) {
    ticks.push(`<div class="epg-tick">${formatTime(startMs + i * 30 * 60 * 1000)}</div>`);
  }

  const nowPct = ((nowMs - startMs) / windowMs) * 100;
  const showNowLine = nowPct >= 0 && nowPct <= 100;

  return `
    <header class="stage-header">
      <h1 class="stage-title">TV Guide</h1>
      <div class="stage-meta">
        <span>${guideChannels.length} of ${filtered.length} channels · 3-hour window</span>
      </div>
    </header>
    <div class="epg-toolbar">
      <button id="epg-earlier" class="opt-pill" data-focusable="true" data-focus-group="epg-nav">← Earlier</button>
      <button id="epg-now" class="opt-pill ${atNow ? 'is-selected' : ''}" data-focusable="true" data-focus-group="epg-nav">Now</button>
      <button id="epg-later" class="opt-pill" data-focusable="true" data-focus-group="epg-nav">Later →</button>
    </div>
    <div class="epg-wrapper">
      <div class="epg-header-row">
        <div class="epg-corner">Channel</div>
        <div class="epg-ticks">${ticks.join('')}</div>
      </div>
      <div class="epg-body">
        ${showNowLine ? `<div class="epg-now-overlay"><div class="epg-now-line" style="left:${nowPct.toFixed(2)}%"></div></div>` : ''}
        ${guideChannels
          .map((ch) => {
            const progs = (state.epgCache.get(ch.id) || []).filter(
              (p) => p.endEpochMs > startMs && p.startEpochMs < endMs,
            );
            const rowFocused =
              state.selectedEpgProg?.channelId === ch.id &&
              progs.some((p) => p.id === state.selectedEpgProg?.id);
            return `
            <div class="epg-row ${rowFocused ? 'is-focused-row' : ''}" data-epg-row-ch="${ch.id}">
              <div class="epg-channel-cell">
                ${logoMarkup(ch, 'sm')}
                <div style="min-width:0">
                  <div class="ch-num">CH ${ch.number}</div>
                  <div class="ch-name" style="font-size:0.82rem">${escapeHtml(ch.name)}</div>
                </div>
              </div>
              <div class="epg-track">
                ${
                  progs.length === 0
                    ? `<button class="epg-prog" style="left:1%;right:1%" data-channel-id="${ch.id}" data-focusable="true" data-focus-group="epg-grid">
                        <span class="epg-prog-title">No guide data loaded</span>
                        <span class="epg-prog-time">Press OK to watch live</span>
                       </button>`
                    : progs
                        .map((p) => {
                          const leftPct = Math.max(0, ((p.startEpochMs - startMs) / windowMs) * 100);
                          const rightPct = Math.min(100, ((p.endEpochMs - startMs) / windowMs) * 100);
                          const widthPct = Math.max(6, rightPct - leftPct - 0.5);
                          const isLive = p.startEpochMs <= nowMs && p.endEpochMs > nowMs;
                          const isPast = p.endEpochMs <= nowMs;
                          return `
                        <button class="epg-prog ${isLive ? 'is-live' : isPast ? 'is-past' : ''}"
                                style="left:${leftPct.toFixed(2)}%;width:${widthPct.toFixed(2)}%"
                                data-channel-id="${ch.id}"
                                data-epg-id="${escapeHtml(p.id)}"
                                data-focusable="true" data-focus-group="epg-grid">
                          <span class="epg-prog-title">${escapeHtml(p.title)}</span>
                          <span class="epg-prog-time">
                            <span>${formatTime(p.startEpochMs)}</span>
                            ${isLive ? '<span style="color:var(--accent-bright)">• Live</span>' : isPast && p.isCatchupAvailable && widthPct >= 12 ? '<span>Replay</span>' : ''}
                          </span>
                        </button>`;
                        })
                        .join('')
                }
              </div>
            </div>`;
          })
          .join('')}
        ${
          filtered.length > guideChannels.length
            ? `<div style="padding:0.9rem;text-align:center">
                <button id="btn-guide-more" class="btn-secondary" data-focusable="true" data-focus-group="epg-grid">
                  Load More Channels (${filtered.length - guideChannels.length} more)
                </button>
              </div>`
            : ''
        }
      </div>
    </div>
    <div class="epg-detail-bar" id="epg-detail-bar">
      <div style="min-width:0">
        <div style="font-size:0.88rem;font-weight:600">${escapeHtml(state.selectedEpgProg?.title || 'Select a programme')}</div>
        <div style="font-size:0.76rem;color:var(--text-secondary)">${escapeHtml(
          state.selectedEpgProg?.description || 'Press OK on a live show to watch, or on a past show with Replay to start catch-up.',
        )}</div>
      </div>
      ${
        state.selectedEpgProg
          ? `<span class="badge-subtle">${formatTime(state.selectedEpgProg.startEpochMs)} – ${formatTime(state.selectedEpgProg.endEpochMs)}</span>`
          : ''
      }
    </div>
  `;
}

function getSearchMatches(): Channel[] {
  const q = state.searchQuery.trim().toLowerCase();
  const pool = getVisibleChannels();
  if (!q) return getFilteredChannels().slice(0, 30);
  return pool
    .filter(
      (c) =>
        c.name.toLowerCase().includes(q) ||
        c.category.toLowerCase().includes(q) ||
        getChannelLanguages(c).some((l) => l.toLowerCase().includes(q)) ||
        String(c.number).includes(q),
    )
    .slice(0, 60);
}

function buildSearchResultsHtml(matches: Channel[]): string {
  return matches.length === 0
    ? `<div class="empty-state"><h3>No matching channels</h3><p>Try another name, language, or channel number.</p></div>`
    : `<div class="channel-row">${matches.map((c) => renderChannelCard(c, 'search-grid', 'sr')).join('')}</div>`;
}

function renderSearchTab(_filtered: Channel[]): string {
  const matches = getSearchMatches();

  return `
    <header class="stage-header">
      <h1 class="stage-title">Search</h1>
      <div class="stage-meta"><span id="search-result-count">${matches.length} ${matches.length === 1 ? 'result' : 'results'}</span></div>
    </header>
    <div class="search-bar-row">
      <input id="input-search" class="tv-input" type="text" readonly data-tv-input="true"
             placeholder="Press OK to type channel name, number, language, or genre…"
             value="${escapeHtml(state.searchQuery)}" data-focusable="true" data-focus-group="search-bar" />
      <button id="btn-clear-search" class="btn-secondary" data-focusable="true" data-focus-group="search-bar">Clear</button>
    </div>
    <div id="search-results-container" class="stage-scroll">
      ${buildSearchResultsHtml(matches)}
    </div>
  `;
}

function renderFavoritesTab(filtered: Channel[]): string {
  const favs = state.favorites
    .map((id) => filtered.find((c) => c.id === id))
    .filter((c): c is Channel => Boolean(c));

  return `
    <header class="stage-header">
      <h1 class="stage-title">Favourites</h1>
      <div class="stage-meta"><span>${favs.length} saved · Hold OK on any channel to toggle</span></div>
    </header>
    <div class="stage-scroll">
      ${
        favs.length === 0
          ? `<div class="empty-state"><h3>No favourites yet</h3><p>Go to Live TV and hold OK on any channel (or press Favourite in the player options panel).</p></div>`
          : `<div class="channel-row">${favs.map((c) => renderChannelCard(c, 'fav-grid', 'fv')).join('')}</div>`
      }
    </div>
  `;
}

function renderSettingsTab(): string {
  const langSet = new Set<string>();
  for (const ch of state.channels) {
    for (const l of getChannelLanguages(ch)) {
      if (l && l !== 'Other') langSet.add(l);
    }
  }
  const availLangs = Array.from(langSet).sort();
  const langList = availLangs.length > 0 ? availLangs : Object.values(LANGUAGE_NAMES).slice(0, 10);
  const allLogs = getDiagLogs();
  const errorCount = allLogs.filter((l) => l.level === 'error').length;
  const filteredLogs = allLogs.filter((l) => {
    if (state.diagFilter === 'errors') return l.level === 'error' || l.level === 'warn';
    if (state.diagFilter === 'player') {
      return ['PLAYER', 'HLS', 'HLS_WARN', 'SHAKA', 'VIDEO', 'WATCHDOG', 'RECOVER', 'TOKEN', 'AUDIO', 'PLAYBACK'].includes(l.tag);
    }
    if (state.diagFilter === 'network') {
      return ['XHR', 'IPTV', 'PRELOAD', 'API', 'AUTH', 'BACKUP'].includes(l.tag);
    }
    return true;
  });
  const logs = filteredLogs.slice(0, 60);
  const info = state.tizenInfo;

  const mq = state.manageQuery.trim().toLowerCase();
  const hasLangFilter = state.settings.languages.length > 0;
  const langFilteredBase =
    hasLangFilter && state.manageRespectLangFilter && !state.manageShowHiddenOnly
      ? state.channels.filter((c) => {
          const chLangs = getChannelLanguages(c);
          return chLangs.some((l) => state.settings.languages.includes(l));
        })
      : state.channels;
  const manageBase = state.manageShowHiddenOnly
    ? state.channels.filter((c) => isChannelHidden(c.id))
    : langFilteredBase;
  const manageAllMatches = mq
    ? manageBase.filter(
        (c) =>
          c.name.toLowerCase().includes(mq) ||
          String(c.number).includes(mq) ||
          getChannelLanguages(c).some((l) => l.toLowerCase().includes(mq)) ||
          c.category.toLowerCase().includes(mq),
      )
    : manageBase;
  const manageMatches = manageAllMatches.slice(0, 80);

  return `
    <header class="stage-header">
      <h1 class="stage-title">Settings & Diagnostics</h1>
      <div class="stage-meta" style="display:flex;align-items:center;gap:0.75rem">
        <button id="btn-jump-logs-top" class="btn-primary" style="padding:0.42rem 0.9rem;font-size:0.84rem" data-focusable="true">Logs &amp; QR (${errorCount} err)</button>
        <span>v0.13.0 · Samsung Tizen 10</span>
      </div>
    </header>
    <div class="stage-scroll">
      <nav class="settings-jump-bar" aria-label="Settings quick jump">
        <button class="opt-pill" data-settings-jump="sec-display" data-focusable="true">Display</button>
        <button class="opt-pill" data-settings-jump="sec-iptv" data-focusable="true">IPTV &amp; Addons</button>
        <button class="opt-pill is-selected" data-settings-jump="sec-diagnostics" data-focusable="true">Logs &amp; Diagnostics</button>
        <button class="opt-pill" data-settings-jump="sec-backup" data-focusable="true">Backup &amp; Restore</button>
        <button class="opt-pill" data-settings-jump="sec-manage" data-focusable="true">Manage Channels</button>
      </nav>
      <div class="settings-grid">
        <section id="sec-display" class="settings-card">
          <h3>Display & Playback</h3>
          <div class="setting-row">
            <div>
              <div class="setting-label">Text Size</div>
              <div class="setting-hint">Larger fonts for 55"–65"+ TVs</div>
            </div>
            <div class="pill-group">
              ${(
                [
                  { id: 'normal', label: 'Normal' },
                  { id: 'large', label: 'Large' },
                  { id: 'xlarge', label: 'XL' },
                ] as Array<{ id: TextScale; label: string }>
              )
                .map(
                  (s) => `<button class="opt-pill ${state.settings.textScale === s.id ? 'is-selected' : ''}"
                  data-setting-textscale="${s.id}" data-focusable="true">${s.label}</button>`,
                )
                .join('')}
            </div>
          </div>
          <div class="setting-row">
            <div>
              <div class="setting-label">Appearance Theme</div>
              <div class="setting-hint">Follow system or pick manually</div>
            </div>
            <div class="pill-group">
              ${(
                [
                  { id: 'dark', label: 'Dark' },
                  { id: 'light', label: 'Light' },
                  { id: 'system', label: 'System' },
                ] as Array<{ id: AppTheme; label: string }>
              )
                .map(
                  (t) => `<button class="opt-pill ${state.settings.theme === t.id ? 'is-selected' : ''}"
                  data-setting-theme="${t.id}" data-focusable="true">${t.label}</button>`,
                )
                .join('')}
            </div>
          </div>
          <div class="setting-row">
            <div>
              <div class="setting-label">Picture Quality</div>
              <div class="setting-hint">Default stream selection target</div>
            </div>
            <div class="pill-group">
              ${(['auto', 'high', 'medium', 'low'] as StreamQuality[])
                .map(
                  (q) => `<button class="opt-pill ${state.settings.quality === q ? 'is-selected' : ''}"
                  data-setting-quality="${q}" data-focusable="true">${q.toUpperCase()}</button>`,
                )
                .join('')}
            </div>
          </div>
          <div class="setting-row">
            <div>
              <div class="setting-label">Aspect Ratio</div>
              <div class="setting-hint">Fit or fill your TV panel</div>
            </div>
            <div class="pill-group">
              ${(['contain', 'cover', 'fill'] as AspectMode[])
                .map(
                  (a) => `<button class="opt-pill ${state.settings.aspectMode === a ? 'is-selected' : ''}"
                  data-setting-aspect="${a}" data-focusable="true">${a}</button>`,
                )
                .join('')}
            </div>
          </div>
          <div class="setting-row">
            <div>
              <div class="setting-label">Sleep Timer</div>
              <div class="setting-hint">${state.sleepEndTs > 0 ? `Stops at ${formatTime(state.sleepEndTs)}` : 'Off'}</div>
            </div>
            <div class="pill-group">
              ${[0, 30, 60, 120]
                .map(
                  (m) => `<button class="opt-pill ${state.settings.sleepMinutes === m ? 'is-selected' : ''}"
                  data-setting-sleep="${m}" data-focusable="true">${m === 0 ? 'Off' : `${m}m`}</button>`,
                )
                .join('')}
            </div>
          </div>
        </section>

        <section class="settings-card">
          <h3>Account & Catalog</h3>
          <div class="setting-row">
            <div>
              <div class="setting-label">${state.demoMode ? 'Demo Preview Active' : 'JioTV Account'}</div>
              <div class="setting-hint">${
                state.demoMode
                  ? 'Using sample channels & public HLS test stream'
                  : `Signed in (+91 ${loadCredentials()?.mobile || '••••'})`
              }</div>
            </div>
          </div>
          <div class="setting-row" style="gap:0.6rem">
            <label class="setting-label" for="input-api-ver">API versionCode</label>
            <input id="input-api-ver" class="tv-input" style="max-width:6.5rem;padding:0.4rem 0.65rem"
                   inputmode="numeric" readonly data-tv-input="true" title="Press OK to edit"
                   value="${escapeHtml(state.settings.customApiVersion)}" data-focusable="true" />
          </div>
          <div class="setting-hint">Remote tip: text boxes stay locked while browsing — press <strong>OK</strong> only when you want to type.</div>
          <div class="pill-group">
            <button id="btn-refresh-channels" class="btn-secondary" data-focusable="true">Refresh Channels</button>
            <button id="btn-sign-out" class="btn-danger" data-focusable="true">
              ${state.demoMode ? 'Exit Demo & Sign In' : 'Sign Out'}
            </button>
          </div>
        </section>

        <section class="settings-card" style="grid-column: 1 / -1">
          <h3>Language Filter <span class="row-count">(multi-audio merged · favourites always stay visible · empty = all)</span></h3>
          <div class="pill-group">
            ${langList
              .map((lang) => {
                const active = state.settings.languages.includes(lang);
                return `<button class="opt-pill ${active ? 'is-selected' : ''}"
                        data-toggle-lang="${escapeHtml(lang)}" data-focusable="true">${escapeHtml(lang)}</button>`;
              })
              .join('')}
            ${
              state.settings.languages.length > 0
                ? `<button id="btn-clear-langs" class="opt-pill" data-focusable="true">Show All</button>`
                : ''
            }
          </div>
          <div style="margin-top:0.3rem;padding-top:0.65rem;border-top:1px solid var(--border-subtle)">
            <div class="setting-hint" style="margin-bottom:0.45rem">Preferred Audio Track (auto-selected on multi-audio channels)</div>
            <div class="pill-group">
              <button class="opt-pill ${!state.preferredAudioLang ? 'is-selected' : ''}" data-pref-audio="" data-focusable="true">Auto</button>
              ${['Tamil', 'Telugu', 'Hindi', 'English', 'Malayalam', 'Kannada', 'Bengali', 'Marathi']
                .map(
                  (lang) => `<button class="opt-pill ${state.preferredAudioLang === lang ? 'is-selected' : ''}"
                  data-pref-audio="${lang}" data-focusable="true">${lang}</button>`,
                )
                .join('')}
            </div>
          </div>
        </section>

        <section id="sec-iptv" class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">IPTV Playlists & Live TV Addons <span class="row-count">(${state.iptvSources.length} added)</span></h3>
            <div class="pill-group">
              <button id="btn-iptv-auto-clean" class="opt-pill ${state.settings.autoRemoveOfflineIptv ? 'is-selected' : ''}" data-focusable="true">
                ${state.settings.autoRemoveOfflineIptv ? '✓ Auto-Remove Offline' : 'Keep Offline'}
              </button>
              ${
                state.deadIptvUrls.length > 0
                  ? `<button id="btn-iptv-restore-dead" class="opt-pill" data-focusable="true">Restore Offline (${state.deadIptvUrls.length})</button>`
                  : ''
              }
            </div>
          </div>
          <div class="setting-hint">Preloaded with free public Tamil channels (Mei Alai TV, Oli TV, DD Tamil HD, Kalaignar TV, Polimer News & more). Press OK on a text box to edit.</div>
          <div class="iptv-form">
            <div class="pill-group">
              ${(
                [
                  { id: 'm3u', label: 'M3U Playlist' },
                  { id: 'm3u8', label: 'Direct M3U8' },
                  { id: 'addon', label: 'Live TV Addon' },
                ] as Array<{ id: IptvSourceKind; label: string }>
              )
                .map(
                  (k) => `<button class="opt-pill ${state.iptvFormKind === k.id ? 'is-selected' : ''}"
                  data-iptv-kind="${k.id}" data-focusable="true">${k.label}</button>`,
                )
                .join('')}
            </div>
            <div class="iptv-form-grid">
              <input id="input-iptv-name" class="tv-input" style="padding:0.5rem 0.75rem;font-size:0.86rem"
                     type="text" readonly data-tv-input="true" placeholder="${
                       state.iptvFormKind === 'm3u8' ? 'Channel Name (press OK to edit)' : 'List / Addon Name (OK to edit)'
                     }"
                     value="${escapeHtml(state.iptvFormName)}" data-focusable="true" />
              <input id="input-iptv-url" class="tv-input" style="padding:0.5rem 0.75rem;font-size:0.86rem"
                     type="url" readonly data-tv-input="true" placeholder="${
                       state.iptvFormKind === 'm3u'
                         ? 'https://example.com/playlist.m3u (OK to edit)'
                         : state.iptvFormKind === 'm3u8'
                           ? 'https://example.com/live/stream.m3u8 (OK to edit)'
                           : 'https://example.com/manifest.json (OK to edit)'
                     }"
                     value="${escapeHtml(state.iptvFormUrl)}" data-focusable="true" />
            </div>
            ${state.iptvFormError ? `<div class="iptv-source-error">${escapeHtml(state.iptvFormError)}</div>` : ''}
            <div class="iptv-form-actions">
              <button id="btn-iptv-tamil-toggle" class="opt-pill ${state.iptvFormTamilOnly ? 'is-selected' : ''}" data-focusable="true">
                ${state.iptvFormTamilOnly ? '✓ Tamil Channels Only' : 'All Languages'}
              </button>
              <button id="btn-iptv-add" class="btn-primary" data-focusable="true" ${state.iptvBusy ? 'disabled' : ''}>
                ${state.iptvBusy ? 'Loading…' : 'Add & Load'}
              </button>
            </div>
          </div>
          <div class="iptv-source-list">
            ${
              state.iptvSources.length === 0
                ? '<div class="setting-hint" style="padding:0.4rem 0">No external IPTV playlists or addons added yet. Paste a URL above to merge Tamil live channels into Live TV.</div>'
                : state.iptvSources
                    .map(
                      (src) => `
                <div class="iptv-source-row ${src.enabled ? '' : 'is-disabled'}">
                  <div style="min-width:0">
                    <div style="display:flex;align-items:center;gap:0.45rem;flex-wrap:wrap">
                      <strong style="font-size:0.88rem">${escapeHtml(src.name)}</strong>
                      <span class="badge-subtle ${src.kind === 'addon' ? 'badge-addon' : 'badge-iptv'}">${src.kind.toUpperCase()}</span>
                      ${src.tamilOnly ? '<span class="badge-subtle badge-hd">Tamil Only</span>' : '<span class="badge-subtle">All Langs</span>'}
                      <span class="setting-hint">${src.channelCount} ch</span>
                    </div>
                    <div class="setting-hint" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${escapeHtml(src.url)}</div>
                    ${src.lastError ? `<div class="iptv-source-error">${escapeHtml(src.lastError)}</div>` : ''}
                  </div>
                  <div class="pill-group">
                    <button class="opt-pill ${src.enabled ? 'is-selected' : ''}" data-iptv-toggle="${escapeHtml(src.id)}" data-focusable="true">
                      ${src.enabled ? 'On' : 'Off'}
                    </button>
                    <button class="opt-pill" data-iptv-tamil="${escapeHtml(src.id)}" data-focusable="true">
                      ${src.tamilOnly ? 'Tamil' : 'All'}
                    </button>
                    <button class="opt-pill" data-iptv-check="${escapeHtml(src.id)}" data-focusable="true" ${
                      state.iptvCheckingId === src.id ? 'disabled' : ''
                    }>${state.iptvCheckingId === src.id ? 'Checking…' : 'Clean Offline'}</button>
                    <button class="opt-pill" data-iptv-refresh="${escapeHtml(src.id)}" data-focusable="true">Refresh</button>
                    <button class="opt-pill" data-iptv-delete="${escapeHtml(src.id)}" data-focusable="true">Delete</button>
                  </div>
                </div>`,
                    )
                    .join('')
            }
          </div>
        </section>

        <section id="sec-diagnostics" class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">Samsung Tizen TV Diagnostics <span class="row-count">(${allLogs.length} logs · ${errorCount} errors)</span></h3>
            <div class="pill-group">
              <button id="btn-toggle-debug-logs" class="opt-pill ${state.settings.debugLogs ? 'is-selected' : ''}" data-focusable="true">
                ${state.settings.debugLogs ? '✓ Capture Logs: ON' : 'Capture Logs: OFF'}
              </button>
              <button id="btn-share-logs-qr" class="btn-primary" data-focusable="true">Share QR</button>
              <button id="btn-fullscreen-logs" class="btn-secondary" data-focusable="true">Full-Screen View</button>
              <button id="btn-mark-bug" class="btn-secondary" data-focusable="true">Mark Bug</button>
              <button id="btn-copy-logs" class="btn-secondary" data-focusable="true">Copy Logs</button>
              <button id="btn-export-logs" class="btn-secondary" data-focusable="true">Export .TXT</button>
              <button id="btn-toggle-log-report" class="opt-pill ${state.diagShowReport ? 'is-selected' : ''}" data-focusable="true">
                ${state.diagShowReport ? 'Hide Report' : 'Show Report'}
              </button>
              <button id="btn-reprobe-tv" class="opt-pill" data-focusable="true">Re-check TV</button>
              <button id="btn-clear-logs" class="opt-pill" data-focusable="true">Clear Logs</button>
            </div>
          </div>
          <div class="setting-hint">Tokens & phone numbers are automatically masked before saving, viewing, or uploading. Errors/warnings are kept in a separate buffer (never overwritten by zapping info logs). Use <strong>Share QR → Save .TXT to Phone</strong> to download the log file straight onto your phone (24h auto-expiry), or <strong>Full-Screen View</strong> for a crisp TV photo. Press <strong>Blue</strong> on your Samsung remote anytime while watching to mark a bug.</div>
          <dl class="diag-kv">
            <dt>Environment</dt><dd>${info?.isTizen ? 'Samsung Tizen TV Runtime' : 'Desktop / Web Preview'}</dd>
            <dt>Model / Platform</dt><dd>${escapeHtml(info?.model || '—')} · Tizen ${escapeHtml(info?.platformVersion || '—')}${info?.firmware ? ` · FW ${escapeHtml(info.firmware)}` : ''}</dd>
            <dt>Network</dt><dd>${escapeHtml(info?.networkType || (navigator.onLine ? 'Online' : 'Offline'))}</dd>
            <dt>webapis / AVPlay</dt><dd>${info?.hasWebApis ? 'Available' : 'Absent'} / ${info?.hasAvPlay ? 'Available' : 'Absent'}</dd>
            <dt>Widevine EME</dt><dd>${info?.hasWidevineSupport ? 'Supported (com.widevine.alpha)' : 'Not available on this origin'}</dd>
            <dt>User-Agent</dt><dd>${escapeHtml(info?.userAgent || navigator.userAgent)}</dd>
          </dl>
          ${
            state.diagShowReport
              ? `<textarea id="input-diag-report" class="backup-textarea" readonly data-tv-input="true" data-focusable="true"
                  placeholder="Diagnostic report appears here — press OK to select/copy.">${escapeHtml(state.diagReportText || buildDiagnosticReportText())}</textarea>`
              : ''
          }
          <div class="pill-group">
            ${(
              [
                { id: 'all', label: `All (${allLogs.length})` },
                { id: 'errors', label: `Errors & Warns (${allLogs.filter((l) => l.level !== 'info').length})` },
                { id: 'player', label: 'Player' },
                { id: 'network', label: 'Network & IPTV' },
              ] as const
            )
              .map(
                (f) => `<button class="opt-pill ${state.diagFilter === f.id ? 'is-selected' : ''}"
                data-diag-filter="${f.id}" data-focusable="true">${f.label}</button>`,
              )
              .join('')}
          </div>
          <div class="diag-log-box">
            ${
              logs.length === 0
                ? '<span class="log-info">No matching diagnostic events yet. Turn on Capture Logs, reproduce the bug, then Share QR or Export .TXT.</span>'
                : logs
                    .map(
                      (l) =>
                        `<div class="log-${l.level}">[${new Date(l.ts).toLocaleTimeString('en-IN', {
                          hour12: false,
                        })}] [${l.level.toUpperCase()}] [${escapeHtml(l.tag)}] ${escapeHtml(l.message)}</div>`,
                    )
                    .join('')
            }
          </div>
        </section>

        <section id="sec-backup" class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">Backup & Restore</h3>
            <span class="setting-hint">Saves settings, theme, text size, language filter, favourites, removed channels, IPTV/addon URLs & offline list</span>
          </div>
          <div class="pill-group">
            <button id="btn-backup-export-file" class="btn-primary" data-focusable="true">Export JSON File</button>
            <button id="btn-backup-show" class="btn-secondary" data-focusable="true">Generate Backup Text</button>
            <button id="btn-backup-copy" class="btn-secondary" data-focusable="true">Copy Backup</button>
            <button id="btn-backup-import-file" class="btn-secondary" data-focusable="true">Import JSON File</button>
            <button id="btn-backup-restore-text" class="opt-pill is-selected" data-focusable="true">Restore from Text</button>
            <input id="input-backup-file" type="file" accept=".json,application/json" style="display:none" />
          </div>
          <textarea id="input-backup-text" class="backup-textarea" readonly data-tv-input="true"
                    placeholder="Click 'Generate Backup Text' to view your backup, or press OK here to paste a JTV backup JSON / JTV1: code…"
                    data-focusable="true">${escapeHtml(state.backupText)}</textarea>
          ${state.backupError ? `<div class="iptv-source-error">${escapeHtml(state.backupError)}</div>` : ''}
        </section>

        <section id="sec-manage" class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">Manage / Remove Channels <span class="row-count">(${manageAllMatches.length} shown · ${state.hiddenIds.length} removed)</span></h3>
            <div class="pill-group">
              <button id="btn-manage-expand" class="${state.manageExpanded ? 'opt-pill is-selected' : 'btn-secondary'}" data-focusable="true">
                ${state.manageExpanded ? 'Hide Channel List' : `Show Channel List (${manageAllMatches.length})`}
              </button>
              ${
                state.manageExpanded && hasLangFilter
                  ? `<button id="btn-manage-toggle-lang" class="opt-pill ${state.manageRespectLangFilter ? 'is-selected' : ''}" data-focusable="true">
                      ${state.manageRespectLangFilter ? escapeHtml(state.settings.languages.join(', ')) : 'All Languages'}
                    </button>`
                  : ''
              }
              ${
                state.manageExpanded
                  ? `<button id="btn-manage-toggle-hidden" class="opt-pill ${state.manageShowHiddenOnly ? 'is-selected' : ''}" data-focusable="true">
                      ${state.manageShowHiddenOnly ? 'Showing Removed' : `Removed Only (${state.hiddenIds.length})`}
                    </button>`
                  : ''
              }
              ${
                state.hiddenIds.length > 0
                  ? `<button id="btn-restore-all-channels" class="opt-pill" data-focusable="true">Restore All</button>`
                  : ''
              }
            </div>
          </div>
          ${
            !state.manageExpanded
              ? `<div class="setting-hint">Collapsed so you can jump straight to Logs and Backup. Press <strong>Show Channel List</strong> to remove or restore channels.</div>`
              : `
          <div class="manage-toolbar">
            <input id="input-manage-search" class="tv-input" style="padding:0.5rem 0.8rem;font-size:0.86rem"
                   type="text" readonly data-tv-input="true" placeholder="Filter channels (press OK to type)…"
                   value="${escapeHtml(state.manageQuery)}" data-focusable="true" />
          </div>
          ${
            manageAllMatches.length > manageMatches.length
              ? `<div class="setting-hint">Showing first ${manageMatches.length} of ${manageAllMatches.length} channels — use search above to find more.</div>`
              : ''
          }
          <div class="manage-list">
            ${
              manageMatches.length === 0
                ? `<div class="setting-hint" style="padding:0.75rem 0">${state.manageShowHiddenOnly ? 'No removed channels.' : 'No matching channels.'}</div>`
                : manageMatches
                    .map((ch) => {
                      const hidden = isChannelHidden(ch.id);
                      const langs = getChannelLanguages(ch);
                      return `
                    <div class="manage-row ${hidden ? 'is-hidden-ch' : ''}">
                      <span class="ch-index">${ch.number}</span>
                      <div style="min-width:0">
                        <div class="ch-name" style="font-size:0.86rem">${escapeHtml(ch.name)}</div>
                        <div class="setting-hint">${escapeHtml(ch.category)} · ${escapeHtml(langs.join(', '))}</div>
                      </div>
                      <span class="manage-row-status">${hidden ? '<span class="badge-subtle">Removed</span>' : ''}</span>
                      <button class="opt-pill ${hidden ? 'is-selected' : ''}" data-manage-toggle="${ch.id}" data-focusable="true">
                        ${hidden ? 'Restore' : 'Remove'}
                      </button>
                    </div>`;
                    })
                    .join('')
            }
          </div>`
          }
        </section>
      </div>
    </div>
  `;
}

function wireLoginEvents(): void {
  const mobileInput = document.getElementById('input-mobile') as HTMLInputElement | null;
  const otpInput = document.getElementById('input-otp') as HTMLInputElement | null;

  mobileInput?.addEventListener('input', () => {
    state.loginMobile = mobileInput.value;
  });
  otpInput?.addEventListener('input', () => {
    state.loginOtp = otpInput.value;
  });

  document.getElementById('btn-send-otp')?.addEventListener('click', async () => {
    state.loginError = '';
    state.loginBusy = true;
    renderApp(false);
    try {
      await sendOtp(state.loginMobile);
      state.loginStep = 'otp';
      showToast('OTP sent to your Jio number');
    } catch (err) {
      state.loginError = (err as Error).message;
    } finally {
      state.loginBusy = false;
      renderApp(true);
    }
  });

  document.getElementById('btn-verify-otp')?.addEventListener('click', async () => {
    state.loginError = '';
    state.loginBusy = true;
    renderApp(false);
    try {
      await verifyOtp(state.loginMobile, state.loginOtp);
      state.signedIn = true;
      state.demoMode = false;
      state.settings = { ...state.settings, demoMode: false };
      saveSettings(state.settings);
      await loadCatalog(true);
    } catch (err) {
      state.loginError = (err as Error).message;
      state.loginBusy = false;
      renderApp(true);
      return;
    }
    state.loginBusy = false;
  });

  document.getElementById('btn-back-phone')?.addEventListener('click', () => {
    state.loginStep = 'phone';
    state.loginOtp = '';
    state.loginError = '';
    renderApp(true);
  });

  document.getElementById('btn-demo-mode')?.addEventListener('click', async () => {
    state.demoMode = true;
    state.settings = { ...state.settings, demoMode: true };
    saveSettings(state.settings);
    await loadCatalog(false);
  });
}

function wireShellEvents(): void {
  const shell = document.getElementById('shell-root')!;

  shell.querySelectorAll<HTMLElement>('[data-nav]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.dataset.nav as TabId;
      if (state.tab === next) return;
      state.tab = next;
      if (next === 'guide') void ensureEpgForChannels(getFilteredChannels(), state.guideChannelLimit);
      renderApp(true);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-category]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.selectedCategory = btn.dataset.category || 'All';
      renderApp(false);
      const activeCat = shell.querySelector<HTMLElement>('.cat-pill.is-selected');
      focusElement(activeCat, false);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-channel-id]').forEach((el) => {
    el.addEventListener('click', () => {
      const id = Number(el.dataset.channelId);
      if (okHeldSuppressChannelId === id && Date.now() < okHeldSuppressUntil) {
        okHeldSuppressChannelId = null;
        return;
      }
      const ch = state.channels.find((c) => c.id === id);
      if (!ch) return;

      const epgId = el.dataset.epgId;
      let catchup: EpgProgram | undefined;
      if (epgId) {
        const prog = (state.epgCache.get(ch.id) || []).find((p) => p.id === epgId);
        if (prog) {
          state.selectedEpgProg = prog;
          if (prog.endEpochMs <= Date.now() && prog.isCatchupAvailable) {
            catchup = prog;
          }
        }
      }

      const list =
        state.tab === 'live'
          ? filterByCategory(getFilteredChannels(), state.selectedCategory)
          : state.tab === 'favorites'
            ? filterByCategory(getFilteredChannels(), '★ Favourites')
            : getFilteredChannels();

      void openPlayer(ch, list, catchup);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-play-id]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const ch = state.channels.find((c) => c.id === Number(btn.dataset.playId));
      if (ch) void openPlayer(ch, getFilteredChannels());
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-fav-id]').forEach((btn) => {
    btn.addEventListener('click', () => {
      toggleFavorite(Number(btn.dataset.favId));
      renderApp(false);
    });
  });

  document.getElementById('btn-toggle-view')?.addEventListener('click', () => {
    updateSetting('viewMode', state.settings.viewMode === 'list' ? 'grid' : 'list');
    renderApp(false);
  });

  document.getElementById('btn-retry-channels')?.addEventListener('click', () => {
    void loadCatalog(true);
  });

  // EPG controls
  document.getElementById('epg-earlier')?.addEventListener('click', () => {
    state.epgWindowStartMs -= 2 * 60 * 60 * 1000;
    renderApp(false);
  });
  document.getElementById('epg-now')?.addEventListener('click', () => {
    state.epgWindowStartMs = getDefaultEpgWindowStart();
    renderApp(false);
  });
  document.getElementById('epg-later')?.addEventListener('click', () => {
    state.epgWindowStartMs += 2 * 60 * 60 * 1000;
    renderApp(false);
  });
  document.getElementById('btn-guide-more')?.addEventListener('click', () => {
    state.guideChannelLimit += 40;
    void ensureEpgForChannels(getFilteredChannels(), state.guideChannelLimit);
    renderApp(false);
  });

  shell.querySelectorAll<HTMLElement>('[data-epg-id]').forEach((el) => {
    el.addEventListener('focus', () => {
      const chId = Number(el.dataset.channelId);
      shell.querySelectorAll('.epg-row.is-focused-row').forEach((row) => row.classList.remove('is-focused-row'));
      el.closest('.epg-row')?.classList.add('is-focused-row');
      const prog = (state.epgCache.get(chId) || []).find((p) => p.id === el.dataset.epgId);
      if (prog) {
        state.selectedEpgProg = prog;
        const bar = document.getElementById('epg-detail-bar');
        if (bar) {
          bar.innerHTML = `
            <div style="min-width:0">
              <div style="font-size:0.88rem;font-weight:600">${escapeHtml(prog.title)}</div>
              <div style="font-size:0.76rem;color:var(--text-secondary)">${escapeHtml(prog.description || '')}</div>
            </div>
            <span class="badge-subtle">${formatTime(prog.startEpochMs)} – ${formatTime(prog.endEpochMs)}</span>
          `;
        }
      }
    });
  });

  document.getElementById('btn-live-more')?.addEventListener('click', () => {
    state.liveListLimit += 150;
    renderApp(false);
  });

  // Search — update results in-place so the focused input NEVER gets destroyed or locked back to readonly!
  const searchInput = document.getElementById('input-search') as HTMLInputElement | null;
  const bindSearchCardClicks = (container: Element): void => {
    container.querySelectorAll<HTMLElement>('[data-channel-id]').forEach((card) => {
      card.addEventListener('click', () => {
        const chId = Number(card.dataset.channelId);
        if (chId === okHeldSuppressChannelId && Date.now() < okHeldSuppressUntil) return;
        const ch = state.channels.find((c) => c.id === chId);
        if (ch) void openPlayer(ch, getSearchMatches());
      });
    });
  };
  searchInput?.addEventListener('input', () => {
    state.searchQuery = searchInput.value;
    const matches = getSearchMatches();
    const countEl = document.getElementById('search-result-count');
    if (countEl) countEl.textContent = `${matches.length} ${matches.length === 1 ? 'result' : 'results'}`;
    const box = document.getElementById('search-results-container');
    if (box) {
      box.innerHTML = buildSearchResultsHtml(matches);
      bindSearchCardClicks(box);
    }
  });
  document.getElementById('btn-clear-search')?.addEventListener('click', () => {
    state.searchQuery = '';
    if (searchInput) searchInput.value = '';
    const matches = getSearchMatches();
    const countEl = document.getElementById('search-result-count');
    if (countEl) countEl.textContent = `${matches.length} ${matches.length === 1 ? 'result' : 'results'}`;
    const box = document.getElementById('search-results-container');
    if (box) {
      box.innerHTML = buildSearchResultsHtml(matches);
      bindSearchCardClicks(box);
    }
    if (searchInput) focusElement(searchInput, false);
  });

  // Settings
  shell
    .querySelectorAll<HTMLInputElement | HTMLTextAreaElement>(
      'input[data-tv-input="true"], textarea[data-tv-input="true"]',
    )
    .forEach((inp) => {
      inp.addEventListener('click', () => {
        if (inp.hasAttribute('readonly')) {
          inp.removeAttribute('readonly');
          inp.focus();
        }
      });
      inp.addEventListener('blur', () => {
        inp.setAttribute('readonly', 'true');
      });
    });

  shell.querySelectorAll<HTMLElement>('[data-setting-textscale]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.dataset.settingTextscale as TextScale;
      updateSetting('textScale', next);
      showToast(`Text size: ${next === 'xlarge' ? 'Extra Large' : next}`);
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-setting-theme]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.dataset.settingTheme as AppTheme;
      updateSetting('theme', next);
      showToast(`Theme: ${next === 'system' ? 'System Default' : next}`);
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-setting-quality]').forEach((btn) => {
    btn.addEventListener('click', () => {
      updateSetting('quality', btn.dataset.settingQuality as StreamQuality);
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-setting-aspect]').forEach((btn) => {
    btn.addEventListener('click', () => {
      updateSetting('aspectMode', btn.dataset.settingAspect as AspectMode);
      applyVideoAspect();
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-setting-view]').forEach((btn) => {
    btn.addEventListener('click', () => {
      updateSetting('viewMode', btn.dataset.settingView as ChannelViewMode);
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-setting-sleep]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const m = Number(btn.dataset.settingSleep);
      updateSetting('sleepMinutes', m);
      showToast(m > 0 ? `Sleep timer set to ${m} min` : 'Sleep timer off');
      renderApp(false);
    });
  });
  shell.querySelectorAll<HTMLElement>('[data-toggle-lang]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const lang = btn.dataset.toggleLang || '';
      const has = state.settings.languages.includes(lang);
      const next = has
        ? state.settings.languages.filter((l) => l !== lang)
        : [...state.settings.languages, lang];
      updateSetting('languages', next);
      renderApp(false);
    });
  });
  document.getElementById('btn-clear-langs')?.addEventListener('click', () => {
    updateSetting('languages', []);
    renderApp(false);
  });

  shell.querySelectorAll<HTMLElement>('[data-pref-audio]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const lang = btn.dataset.prefAudio || '';
      state.preferredAudioLang = lang;
      savePreferredAudioLang(lang);
      showToast(lang ? `Preferred audio: ${lang}` : 'Preferred audio: Auto');
      renderApp(false);
    });
  });

  document.getElementById('btn-iptv-auto-clean')?.addEventListener('click', () => {
    const next = !state.settings.autoRemoveOfflineIptv;
    updateSetting('autoRemoveOfflineIptv', next);
    showToast(next ? 'Auto-remove offline IPTV channels ON' : 'Keeping offline IPTV channels');
    renderApp(false);
  });

  document.getElementById('btn-iptv-restore-dead')?.addEventListener('click', async () => {
    state.deadIptvUrls = [];
    saveDeadIptvUrls([]);
    showToast('Restored removed offline links — refreshing playlists…', 2200);
    for (const s of state.iptvSources) {
      if (s.enabled) await syncIptvSource(s.id, true);
    }
    renderApp(false);
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-kind]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.iptvFormKind = (btn.dataset.iptvKind as IptvSourceKind) || 'm3u';
      state.iptvFormError = '';
      renderApp(false);
    });
  });

  const iptvNameInput = document.getElementById('input-iptv-name') as HTMLInputElement | null;
  iptvNameInput?.addEventListener('input', () => {
    state.iptvFormName = iptvNameInput.value;
  });

  const iptvUrlInput = document.getElementById('input-iptv-url') as HTMLInputElement | null;
  iptvUrlInput?.addEventListener('input', () => {
    state.iptvFormUrl = iptvUrlInput.value;
  });

  document.getElementById('btn-iptv-tamil-toggle')?.addEventListener('click', () => {
    state.iptvFormTamilOnly = !state.iptvFormTamilOnly;
    renderApp(false);
  });

  document.getElementById('btn-iptv-add')?.addEventListener('click', async () => {
    const rawUrl = state.iptvFormUrl.trim();
    if (!isValidHttpUrl(rawUrl)) {
      state.iptvFormError = 'Enter a valid http:// or https:// URL.';
      renderApp(false);
      return;
    }
    const fallbackName =
      state.iptvFormKind === 'm3u8'
        ? 'Live M3U8'
        : state.iptvFormKind === 'addon'
          ? 'Live TV Addon'
          : 'IPTV Playlist';
    const newSource: IptvSource = {
      id: `src-${Date.now()}`,
      name: state.iptvFormName.trim() || fallbackName,
      kind: state.iptvFormKind,
      url: rawUrl,
      enabled: true,
      tamilOnly: state.iptvFormTamilOnly,
      categoryFallback: state.iptvFormKind === 'addon' ? 'Live TV Addon' : 'IPTV',
      languageFallback: state.iptvFormTamilOnly ? 'Tamil' : 'Other',
      lastSyncTs: 0,
      channelCount: 0,
    };
    state.iptvFormError = '';
    state.iptvBusy = true;
    state.iptvSources = [...state.iptvSources, newSource];
    saveIptvSources(state.iptvSources);
    renderApp(false);
    await syncIptvSource(newSource.id, false);
    state.iptvBusy = false;
    const saved = state.iptvSources.find((s) => s.id === newSource.id);
    if (!saved?.lastError) {
      state.iptvFormName = '';
      state.iptvFormUrl = '';
    }
    renderApp(false);
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-toggle]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.iptvToggle || '';
      state.iptvSources = state.iptvSources.map((s) =>
        s.id === id ? { ...s, enabled: !s.enabled } : s,
      );
      saveIptvSources(state.iptvSources);
      rebuildChannelsList();
      renderApp(false);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-tamil]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const id = btn.dataset.iptvTamil || '';
      state.iptvSources = state.iptvSources.map((s) =>
        s.id === id ? { ...s, tamilOnly: !s.tamilOnly } : s,
      );
      saveIptvSources(state.iptvSources);
      await syncIptvSource(id, false);
      renderApp(false);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-check]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const id = btn.dataset.iptvCheck || '';
      await checkAndCleanIptvSource(id);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-refresh]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const id = btn.dataset.iptvRefresh || '';
      showToast('Refreshing IPTV source…', 1500);
      await syncIptvSource(id, false);
      renderApp(false);
    });
  });

  shell.querySelectorAll<HTMLElement>('[data-iptv-delete]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.iptvDelete || '';
      const src = state.iptvSources.find((s) => s.id === id);
      state.iptvSources = state.iptvSources.filter((s) => s.id !== id);
      const nextMap = { ...state.iptvChannelsBySource };
      delete nextMap[id];
      state.iptvChannelsBySource = nextMap;
      saveIptvSources(state.iptvSources);
      saveCachedIptvChannels(state.iptvChannelsBySource);
      rebuildChannelsList();
      showToast(`Removed ${src?.name || 'IPTV source'}`);
      renderApp(false);
    });
  });

  const jumpToSettingsSection = (secId: string): void => {
    const sec = document.getElementById(secId);
    if (!sec) return;
    sec.scrollIntoView({ behavior: 'smooth', block: 'start' });
    const firstBtn =
      secId === 'sec-diagnostics'
        ? document.getElementById('btn-share-logs-qr')
        : sec.querySelector<HTMLElement>('[data-focusable="true"]');
    if (firstBtn) focusElement(firstBtn, false);
  };

  document.getElementById('btn-jump-logs-top')?.addEventListener('click', () => {
    jumpToSettingsSection('sec-diagnostics');
  });

  shell.querySelectorAll<HTMLElement>('[data-settings-jump]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const targetId = btn.dataset.settingsJump;
      if (targetId) jumpToSettingsSection(targetId);
    });
  });

  document.getElementById('btn-manage-expand')?.addEventListener('click', () => {
    state.manageExpanded = !state.manageExpanded;
    renderApp(false);
    focusElement(document.getElementById('btn-manage-expand'));
  });

  document.getElementById('btn-manage-toggle-lang')?.addEventListener('click', () => {
    state.manageRespectLangFilter = !state.manageRespectLangFilter;
    renderApp(false);
  });

  document.getElementById('btn-manage-toggle-hidden')?.addEventListener('click', () => {
    state.manageShowHiddenOnly = !state.manageShowHiddenOnly;
    renderApp(false);
  });

  document.getElementById('btn-restore-all-channels')?.addEventListener('click', () => {
    state.hiddenIds = [];
    saveHiddenChannels([]);
    showToast('Restored all removed channels');
    renderApp(false);
  });

  const manageSearch = document.getElementById('input-manage-search') as HTMLInputElement | null;
  manageSearch?.addEventListener('input', () => {
    state.manageQuery = manageSearch.value;
    const pos = manageSearch.selectionStart ?? state.manageQuery.length;
    renderApp(false);
    const next = document.getElementById('input-manage-search') as HTMLInputElement | null;
    if (next) {
      focusElement(next, false);
      try {
        next.setSelectionRange(pos, pos);
      } catch {
        // Ignore
      }
    }
  });

  shell.querySelectorAll<HTMLElement>('[data-manage-toggle]').forEach((btn) => {
    btn.addEventListener('click', () => {
      toggleHideChannel(Number(btn.dataset.manageToggle), true);
      renderApp(false);
    });
  });

  const apiVerInput = document.getElementById('input-api-ver') as HTMLInputElement | null;
  const saveApiVer = (): void => {
    if (!apiVerInput) return;
    const cleaned = apiVerInput.value.replace(/\D/g, '').trim() || '422';
    if (cleaned === state.settings.customApiVersion && apiVerInput.value === cleaned) return;
    apiVerInput.value = cleaned;
    updateSetting('customApiVersion', cleaned);
    showToast(`Saved API versionCode ${cleaned}`);
  };
  apiVerInput?.addEventListener('change', saveApiVer);
  apiVerInput?.addEventListener('blur', saveApiVer);

  document.getElementById('btn-refresh-channels')?.addEventListener('click', () => {
    void loadCatalog(true, true);
    showToast('Refreshing channel catalog…');
  });

  document.getElementById('btn-sign-out')?.addEventListener('click', () => {
    logoutJio();
    cancelZapPreload();
    cancelStartupPreload();
    streamCache.clear();
    autoRecoverAt.clear();
    scheduleSleepTimer(0);
    hideToast();
    state.signedIn = false;
    state.demoMode = false;
    state.settings = { ...state.settings, demoMode: false, sleepMinutes: 0 };
    saveSettings(state.settings);
    state.baseChannels = [];
    state.channels = [];
    state.channelsError = '';
    state.epgCache.clear();
    state.selectedCategory = 'All';
    state.searchQuery = '';
    state.manageQuery = '';
    state.manageShowHiddenOnly = false;
    state.guideChannelLimit = 40;
    state.selectedEpgProg = null;
    state.loginStep = 'phone';
    state.loginOtp = '';
    state.tab = 'live';
    lastFocusedChannelId = null;
    renderApp(true);
  });

  const restoreFromBackupRaw = async (raw: string): Promise<void> => {
    try {
      const payload = parseBackupText(raw);
      const summary = applyBackupPayload(payload);
      state.settings = loadSettings();
      state.favorites = loadFavorites();
      state.hiddenIds = loadHiddenChannels();
      state.iptvSources = loadIptvSources<IptvSource>();
      state.deadIptvUrls = loadDeadIptvUrls();
      state.preferredAudioLang = loadPreferredAudioLang();
      state.learnedAudioLangs = loadLearnedAudioLanguages();
      state.recents = loadRecents();
      state.lastChannelId = loadLastChannelId();
      state.backupError = '';
      applyTextScale(state.settings.textScale);
      applyTheme(state.settings.theme);
      playerInstance?.setPreferredQuality(state.settings.quality);
      rebuildChannelsList();
      renderApp(false);
      showToast(
        `Restored settings, ${summary.iptvCount} IPTV, ${summary.favoritesCount} favs, ${summary.hiddenCount} removed`,
        3600,
      );
      logDiag(
        'info',
        'BACKUP',
        `Restored backup (${summary.iptvCount} IPTV sources, ${summary.favoritesCount} favs, ${summary.hiddenCount} removed, ${summary.deadUrlsCount} offline).`,
      );
      // Quietly re-sync enabled IPTV playlists so restored URLs populate Live TV automatically.
      const toSync = state.iptvSources.filter((s) => s.enabled);
      if (toSync.length > 0 && !state.demoMode) {
        void (async () => {
          for (const s of toSync) {
            await syncIptvSource(s.id, true);
          }
          if (!state.playerOpen && (state.tab === 'live' || state.tab === 'settings')) {
            renderApp(false);
          }
        })();
      }
    } catch (err) {
      state.backupError = (err as Error).message || 'Could not restore backup.';
      renderApp(false);
      showToast(state.backupError, 3200);
    }
  };

  const backupTextarea = document.getElementById('input-backup-text') as HTMLTextAreaElement | null;
  backupTextarea?.addEventListener('input', () => {
    state.backupText = backupTextarea.value;
    state.backupError = '';
  });

  document.getElementById('btn-backup-export-file')?.addEventListener('click', () => {
    const json = serializeBackupJson(buildBackupPayload());
    state.backupText = json;
    state.backupError = '';
    try {
      const filename = downloadBackupFile(json);
      showToast(`Saved ${filename}`);
    } catch {
      showToast('Backup generated below — press Copy Backup');
    }
    renderApp(false);
  });

  document.getElementById('btn-backup-show')?.addEventListener('click', () => {
    state.backupText = serializeBackupJson(buildBackupPayload());
    state.backupError = '';
    showToast('Backup text generated below');
    renderApp(false);
  });

  document.getElementById('btn-backup-copy')?.addEventListener('click', async () => {
    const text = state.backupText.trim() || serializeBackupJson(buildBackupPayload());
    state.backupText = text;
    state.backupError = '';
    let copied = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(text);
        copied = true;
      }
    } catch {
      // Fallback below
    }
    if (!copied) {
      renderApp(false);
      const ta = document.getElementById('input-backup-text') as HTMLTextAreaElement | null;
      if (ta) {
        ta.removeAttribute('readonly');
        ta.select();
        try {
          copied = document.execCommand('copy');
        } catch {
          copied = false;
        }
        ta.setAttribute('readonly', 'true');
      }
    } else {
      renderApp(false);
    }
    showToast(copied ? 'Backup copied to clipboard' : 'Backup ready below — copy manually');
  });

  const backupFileInput = document.getElementById('input-backup-file') as HTMLInputElement | null;
  document.getElementById('btn-backup-import-file')?.addEventListener('click', () => {
    backupFileInput?.click();
  });
  backupFileInput?.addEventListener('change', async () => {
    const file = backupFileInput.files?.[0];
    if (!file) return;
    try {
      const text = await file.text();
      state.backupText = text;
      await restoreFromBackupRaw(text);
    } catch (err) {
      state.backupError = (err as Error).message || 'Could not read backup file.';
      renderApp(false);
    } finally {
      backupFileInput.value = '';
    }
  });

  document.getElementById('btn-backup-restore-text')?.addEventListener('click', async () => {
    const raw = (document.getElementById('input-backup-text') as HTMLTextAreaElement | null)?.value ?? state.backupText;
    state.backupText = raw;
    await restoreFromBackupRaw(raw);
  });

  document.getElementById('btn-toggle-debug-logs')?.addEventListener('click', () => {
    const next = !state.settings.debugLogs;
    updateSetting('debugLogs', next);
    logDiag('info', 'DIAG', `Verbose log capture turned ${next ? 'ON' : 'OFF'}`);
    showToast(next ? 'Capturing detailed logs (errors always logged)' : 'Verbose logs off (errors still logged)');
    renderApp(false);
  });

  document.getElementById('btn-share-logs-qr')?.addEventListener('click', () => {
    void openQrShareModal();
  });

  document.getElementById('btn-fullscreen-logs')?.addEventListener('click', () => {
    openLogViewerModal();
  });

  document.getElementById('btn-mark-bug')?.addEventListener('click', () => {
    captureBugSnapshot('Manual snapshot from Settings');
    if (state.diagShowReport) {
      state.diagReportText = buildDiagnosticReportText();
    }
    renderApp(false);
  });

  document.getElementById('btn-copy-logs')?.addEventListener('click', async () => {
    flushDiagLogsNow();
    const report = buildDiagnosticReportText();
    state.diagReportText = report;
    let copied = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(report);
        copied = true;
      }
    } catch {
      // Fallback below.
    }
    if (!copied) {
      state.diagShowReport = true;
      renderApp(false);
      const ta = document.getElementById('input-diag-report') as HTMLTextAreaElement | null;
      if (ta) {
        ta.removeAttribute('readonly');
        ta.select();
        try {
          copied = document.execCommand('copy');
        } catch {
          copied = false;
        }
        ta.setAttribute('readonly', 'true');
      }
    } else {
      renderApp(false);
    }
    showToast(copied ? 'Diagnostic logs copied to clipboard' : 'Report shown below — copy manually');
  });

  document.getElementById('btn-export-logs')?.addEventListener('click', () => {
    flushDiagLogsNow();
    const report = buildDiagnosticReportText();
    state.diagReportText = report;
    try {
      const filename = downloadDiagLogFile(report);
      showToast(`Saved ${filename}`);
    } catch {
      state.diagShowReport = true;
      showToast('Report shown below — copy manually');
    }
    renderApp(false);
  });

  document.getElementById('btn-toggle-log-report')?.addEventListener('click', () => {
    state.diagShowReport = !state.diagShowReport;
    if (state.diagShowReport) {
      state.diagReportText = buildDiagnosticReportText();
    }
    renderApp(false);
  });

  shell.querySelectorAll<HTMLElement>('[data-diag-filter]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.diagFilter = (btn.dataset.diagFilter as typeof state.diagFilter) || 'all';
      renderApp(false);
    });
  });

  document.getElementById('btn-reprobe-tv')?.addEventListener('click', async () => {
    state.tizenInfo = await getTizenDiagnostics();
    if (state.diagShowReport) state.diagReportText = buildDiagnosticReportText();
    renderApp(false);
    showToast('Updated TV diagnostics');
  });

  document.getElementById('btn-clear-logs')?.addEventListener('click', () => {
    clearDiagLogs();
    state.diagReportText = '';
    showToast('Cleared diagnostic logs');
    renderApp(false);
  });
}

function applyVideoAspect(): void {
  const videoEl = document.getElementById('player-video');
  if (!videoEl) return;
  videoEl.className = `player-video aspect-${state.settings.aspectMode}`;
}

function ensurePlayerChannelEpg(channel: Channel): void {
  if (channel.sourceType === 'iptv' || channel.sourceType === 'addon') return;
  if (state.epgCache.has(channel.id) || epgInFlight.has(channel.id)) return;
  if (state.demoMode) {
    state.epgCache.set(channel.id, buildDemoEpg(channel, 0));
    return;
  }
  epgInFlight.add(channel.id);
  void fetchChannelEpg(channel.id, 0)
    .then((epg) => {
      state.epgCache.set(channel.id, epg);
      if (state.playerOpen && state.playerChannel?.id === channel.id && state.playerOsdVisible) {
        showPlayerCardOsd(state.playerStatus !== 'paused', state.playerCenterFocused);
      }
    })
    .catch(() => {
      // Ignore individual EPG failure quietly.
    })
    .finally(() => {
      epgInFlight.delete(channel.id);
    });
}

function cancelZapPreload(): void {
  preloadSeq += 1;
  if (preloadTimer !== null) {
    window.clearTimeout(preloadTimer);
    preloadTimer = null;
  }
}

// Quietly pre-resolve nearby channel stream URLs (+1, -1, +2, -2) so zaps skip the geturl round-trip.
function scheduleZapPreload(currentChannel: Channel, playlist: Channel[]): void {
  cancelZapPreload();
  if (
    state.demoMode ||
    state.playerCatchup ||
    !state.playerOpen ||
    playlist.length <= 1 ||
    currentChannel.sourceType === 'iptv' ||
    currentChannel.sourceType === 'addon'
  ) {
    return;
  }
  const creds = loadCredentials();
  if (!creds?.accessToken) return;

  const idx = playlist.findIndex((c) => c.id === currentChannel.id);
  const neighbours = zapNeighbourIndices(idx, playlist.length, 2);
  if (neighbours.length === 0) return;

  const myPreloadSeq = preloadSeq;
  const tokenAtStart = creds.accessToken;
  preloadTimer = window.setTimeout(() => {
    preloadTimer = null;
    void (async () => {
      for (const nIdx of neighbours) {
        if (myPreloadSeq !== preloadSeq || !state.playerOpen || state.demoMode) return;
        const target = playlist[nIdx];
        if (
          !target ||
          target.sourceType === 'iptv' ||
          target.sourceType === 'addon' ||
          streamCache.hasValid(target.id, tokenAtStart)
        ) {
          continue;
        }
        try {
          const src = await resolveStreamUrl(target, undefined, false);
          if (myPreloadSeq !== preloadSeq || !state.playerOpen) return;
          const latestToken = loadCredentials()?.accessToken || tokenAtStart;
          if (streamCache.put(target.id, src, latestToken)) {
            logDiag('info', 'PRELOAD', `Pre-resolved #${target.number} ${target.name} for fast zap.`);
            // Warm DNS/TLS/CDN edge for the next/previous channel manifest quietly without blocking playback.
            if (typeof fetch === 'function' && src.url) {
              void fetch(src.url, { method: 'GET', mode: 'no-cors', credentials: 'omit' }).catch(() => {});
            }
          }
        } catch {
          // Ignore silent prefetch errors so active playback is never affected.
        }
      }
    })();
  }, 400);
}

async function openPlayer(
  channel: Channel,
  playlist: Channel[],
  catchup?: EpgProgram,
  forceFresh = false,
  isReopen = false,
): Promise<void> {
  const seq = ++tuneSeq;
  cancelZapPreload();
  cancelStartupPreload();
  cancelTokenRefresh();
  cancelReopenTimers();
  if (!isReopen) {
    reopenTries = 0;
    reopenTroubleStartTs = 0;
    playerReachedPlaying = false;
  }
  buildShellIfNeeded();
  state.playerOpen = true;
  state.playerChannel = channel;
  state.playerCatchup = catchup || null;
  state.playerPlaylist = playlist.length > 0 ? playlist : [channel];
  state.playerLeftDrawerOpen = false;
  state.playerRightDrawerOpen = false;
  state.playerCenterFocused = false;
  state.playerQualities = [];
  state.playerAudioTracks = [];
  state.playerStatus = 'loading';
  state.playerMessage = isReopen
    ? `Reconnecting ${channel.name}…`
    : catchup
      ? `Opening Replay: ${catchup.title}`
      : `Tuning to ${channel.name}…`;
  lastFocusedChannelId = channel.id;
  state.lastChannelId = channel.id;
  state.recents = pushRecent(channel.id);

  // Clear background focus so occluded cards behind the video never retain .tv-focused.
  clearFocusHighlight();
  if (document.activeElement instanceof HTMLElement) {
    document.activeElement.blur();
  }

  document.getElementById('player-layer')?.classList.remove('is-hidden');
  document.getElementById('player-drawer-left')?.classList.add('is-hidden');
  document.getElementById('player-drawer-right')?.classList.add('is-hidden');
  document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
  applyVideoAspect();
  showPlayerCardOsd(true, false);
  ensurePlayerChannelEpg(channel);
  updatePlayerStatusCard();

  try {
    logDiag(
      'info',
      'PLAYER',
      `Tuning to ${channel.name} (#${channel.number})${
        channel.sourceType === 'iptv'
          ? ' [iptv]'
          : channel.sourceType === 'addon'
            ? ' [addon]'
            : state.demoMode
              ? ' [demo]'
              : ''
      }`,
    );

    if (channel.sourceType === 'iptv' || channel.sourceType === 'addon') {
      const extSource = await resolveExternalStream(channel);
      if (seq !== tuneSeq || !state.playerOpen) return;
      await playerInstance?.load(extSource);
      return;
    }

    if (state.demoMode && channel.demoStreamUrl) {
      await playerInstance?.load({
        channelId: channel.id,
        kind: channel.demoStreamType === 'dash' ? 'dash' : 'hls',
        url: channel.demoStreamUrl,
        headers: {},
        isCatchup: Boolean(catchup),
      });
      return;
    }

    const authToken = loadCredentials()?.accessToken || '';
    let source =
      !catchup && !forceFresh && authToken
        ? streamCache.take(channel.id, authToken)
        : null;

    if (source) {
      logDiag('info', 'PRELOAD', `Fast-zap cache hit for #${channel.number} ${channel.name}.`);
    } else {
      if (forceFresh) streamCache.remove(channel.id);
      source = await resolveStreamUrl(channel, catchup);
    }

    if (seq !== tuneSeq || !state.playerOpen) return;
    await playerInstance?.load(source);
    if (seq === tuneSeq && state.playerOpen) {
      scheduleLiveTokenRefresh(channel, source.url, seq);
      scheduleZapPreload(channel, state.playerPlaylist);
    }
  } catch (err) {
    if (seq !== tuneSeq || !state.playerOpen) return;
    const msg = (err as Error).message;
    logDiag('error', 'PLAYER', `${channel.name}: ${msg}`);
    if ((channel.sourceType === 'iptv' || channel.sourceType === 'addon') && markIptvUrlOffline(channel, msg)) {
      state.playerStatus = 'error';
      state.playerMessage = `Offline channel removed (${msg}). Press ↑/↓ to watch another channel.`;
      updatePlayerStatusCard();
      return;
    }
    state.playerStatus = 'error';
    state.playerMessage = msg;
    updatePlayerStatusCard();
  }
}

async function closePlayer(): Promise<void> {
  tuneSeq += 1;
  cancelZapPreload();
  cancelTokenRefresh();
  cancelReopenTimers();
  reopenTries = 0;
  reopenTroubleStartTs = 0;
  playerReachedPlaying = false;
  state.playerOpen = false;
  state.playerLeftDrawerOpen = false;
  state.playerRightDrawerOpen = false;
  state.playerOsdVisible = false;
  state.playerCenterFocused = false;
  if (osdTimer !== null) {
    window.clearTimeout(osdTimer);
    osdTimer = null;
  }
  if (osdRefreshInterval !== null) {
    window.clearInterval(osdRefreshInterval);
    osdRefreshInterval = null;
  }
  document.getElementById('player-center-osd')?.classList.add('is-hidden');
  document.getElementById('player-card-osd')?.classList.add('is-hidden');
  document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
  await playerInstance?.stop();
  document.getElementById('player-layer')?.classList.add('is-hidden');
  renderApp(true);
}

function zapChannel(delta: number): void {
  if (!state.playerChannel || state.playerPlaylist.length === 0) return;
  const idx = state.playerPlaylist.findIndex((c) => c.id === state.playerChannel?.id);
  const nextIdx = (idx + delta + state.playerPlaylist.length) % state.playerPlaylist.length;
  const target = state.playerPlaylist[nextIdx];
  void openPlayer(target, state.playerPlaylist);
}

function resetOsdAutoHide(autoHide = true): void {
  if (osdTimer !== null) {
    window.clearTimeout(osdTimer);
    osdTimer = null;
  }
  const isPaused = state.playerStatus === 'paused';
  if (autoHide && !isPaused) {
    osdTimer = window.setTimeout(() => {
      hidePlayerCardOsd();
    }, 4500);
  }
}

function performSeek(deltaSeconds: number): void {
  if (!playerInstance) return;
  const res = playerInstance.seekRelative(deltaSeconds);
  showToast(res.message);
  if (state.playerOsdVisible) {
    resetOsdAutoHide(true);
    const centerEl = document.getElementById('player-center-osd');
    if (centerEl && state.playerCenterFocused) {
      const targetId = deltaSeconds < 0 ? 'center-btn-rewind' : 'center-btn-forward';
      const targetBtn = document.getElementById(targetId);
      if (targetBtn) focusElement(targetBtn, false);
    }
  } else {
    showPlayerCardOsd(true, false);
  }
}

function renderCenterPlayerOsd(isPaused: boolean, focusCenter: boolean): void {
  const centerEl = document.getElementById('player-center-osd');
  if (!centerEl) return;

  if (state.playerStatus === 'loading' || state.playerStatus === 'error') {
    centerEl.classList.add('is-hidden');
    return;
  }

  const prevFocusId = (document.activeElement as HTMLElement | null)?.id;
  const seekInfo = playerInstance?.getSeekInfo() || { canRewind: false, canForward: false, behindLiveSec: 0 };

  centerEl.innerHTML = `
    <button id="center-btn-rewind" class="center-ctrl-btn ${seekInfo.canRewind ? '' : 'is-muted'}"
      data-focusable="true" data-focus-group="center-osd" aria-label="Rewind 10 seconds" title="Rewind 10s">
      ${ICONS.rewind}
      <span>-10s</span>
    </button>
    <button id="center-btn-playpause" class="center-ctrl-btn is-primary"
      data-focusable="true" data-focus-group="center-osd" aria-label="${isPaused ? 'Play' : 'Pause'}" title="${isPaused ? 'Play' : 'Pause'}">
      ${isPaused ? ICONS.play : ICONS.pause}
      <span>${isPaused ? 'Play' : 'Pause'}</span>
    </button>
    <button id="center-btn-forward" class="center-ctrl-btn ${seekInfo.canForward ? '' : 'is-muted'}"
      data-focusable="true" data-focus-group="center-osd" aria-label="Forward 10 seconds" title="Forward 10s">
      ${ICONS.forward}
      <span>+10s</span>
    </button>
  `;

  document.getElementById('center-btn-rewind')?.addEventListener('click', (ev) => {
    ev.stopPropagation();
    state.playerCenterFocused = true;
    performSeek(-10);
  });

  document.getElementById('center-btn-playpause')?.addEventListener('click', (ev) => {
    ev.stopPropagation();
    state.playerCenterFocused = true;
    playerInstance?.togglePlayPause();
    const pausedAfter = Boolean(playerInstance?.isPaused());
    state.playerStatus = pausedAfter ? 'paused' : 'playing';
    showPlayerCardOsd(!pausedAfter, true);
  });

  document.getElementById('center-btn-forward')?.addEventListener('click', (ev) => {
    ev.stopPropagation();
    state.playerCenterFocused = true;
    performSeek(10);
  });

  centerEl.classList.remove('is-hidden');

  if (focusCenter) {
    state.playerCenterFocused = true;
    const keepId =
      prevFocusId === 'center-btn-rewind' || prevFocusId === 'center-btn-forward'
        ? prevFocusId
        : 'center-btn-playpause';
    focusElement(document.getElementById(keepId), false);
  }
}

function showPlayerCardOsd(autoHide = true, focusCenter = false): void {
  const ch = state.playerChannel;
  if (!ch) return;
  const osd = document.getElementById('player-card-osd');
  if (!osd) return;
  const { now, next, progress } = getNowAndNext(ch);
  const activeShow = state.playerCatchup || now;
  // Never treat initial 'loading' (video.paused === true) as user-paused, or OSD stays stuck forever!
  const isPaused = state.playerStatus === 'paused';
  const showControls = focusCenter || isPaused;
  const isFav = state.favorites.includes(ch.id);
  const langs = getChannelLanguages(ch);

  const timeRange = activeShow
    ? `${formatTime(activeShow.startEpochMs)} – ${formatTime(activeShow.endEpochMs)}${state.playerCatchup ? ' · Replay' : ` · ${formatRemaining(activeShow.endEpochMs)}`}`
    : `${ch.category} · ${langs.join(', ')}`;

  osd.innerHTML = `
    <div class="osd-left">
      ${logoMarkup(ch)}
      <div style="min-width:0;flex:1">
        <div class="osd-title">
          <span style="color:var(--accent-bright);font-size:0.95rem;font-variant-numeric:tabular-nums">CH ${ch.number}</span>
          <span>${escapeHtml(ch.name)}</span>
          ${
            isPaused
              ? '<span class="badge-subtle badge-paused">❚❚ Paused</span>'
              : state.playerCatchup
                ? '<span class="badge-amber">Replay</span>'
                : '<span class="badge-subtle" style="color:#fca5a5;background:rgba(239,68,68,0.16)">● Live</span>'
          }
          ${sourceBadgeHtml(ch)}
          ${ch.isHd ? '<span class="badge-subtle badge-hd">HD</span>' : ''}
          ${ch.isDrmHint ? '<span class="badge-subtle badge-drm">DRM</span>' : ''}
          ${langs.length > 1 ? `<span class="badge-subtle badge-multi">${escapeHtml(langs.slice(0, 3).map((l) => l.slice(0, 2).toUpperCase()).join(' · '))}</span>` : ''}
        </div>
        <div class="osd-show" style="font-weight:600;font-size:1.02rem">${escapeHtml(activeShow?.title || (ch.sourceType === 'iptv' || ch.sourceType === 'addon' ? 'Live external stream' : 'Program info loading…'))}</div>
        <div class="osd-prog-meta">${escapeHtml(timeRange)}</div>
        <div class="ch-progress" style="max-width:28rem;margin-top:0.42rem">
          <span style="width:${Math.round(state.playerCatchup ? 100 : progress)}%"></span>
        </div>
        <div class="osd-next">
          ${next ? `Up next: ${escapeHtml(next.title)} (${formatTime(next.startEpochMs)})` : `Engine: ${escapeHtml(state.playerEngineLabel)}`}
        </div>
      </div>
    </div>
    <div style="display:flex;flex-direction:column;align-items:flex-end;gap:0.65rem;flex-shrink:0">
      ${
        showControls
          ? `<div class="osd-actions">
              <button id="osd-btn-playpause" class="osd-ctrl-btn is-primary" data-focusable="true" data-focus-group="osd">
                ${isPaused ? ICONS.play : ICONS.pause}
                <span>${isPaused ? 'Play' : 'Pause'}</span>
              </button>
              <button id="osd-btn-fav" class="osd-ctrl-btn" data-focusable="true" data-focus-group="osd" title="Favourite">
                <span>${isFav ? '★ Saved' : '☆ Save'}</span>
              </button>
            </div>`
          : ''
      }
      <div class="osd-hints">
        <div><span class="kbd">OK</span> Controls &nbsp; <span class="kbd">↑</span> Next &nbsp; <span class="kbd">↓</span> Prev</div>
        <div><span class="kbd">←</span> Channels &nbsp; <span class="kbd">→</span> Options &nbsp; <span class="kbd">Back</span> Exit</div>
      </div>
    </div>
  `;

  document.getElementById('osd-btn-playpause')?.addEventListener('click', (ev) => {
    ev.stopPropagation();
    playerInstance?.togglePlayPause();
    const pausedAfter = Boolean(playerInstance?.isPaused());
    state.playerStatus = pausedAfter ? 'paused' : 'playing';
    showPlayerCardOsd(!pausedAfter, state.playerCenterFocused);
    if (!state.playerCenterFocused) {
      focusElement(document.getElementById('osd-btn-playpause'), false);
    }
  });

  document.getElementById('osd-btn-fav')?.addEventListener('click', (ev) => {
    ev.stopPropagation();
    toggleFavorite(ch.id);
    showPlayerCardOsd(!isPaused, state.playerCenterFocused);
    if (!state.playerCenterFocused) {
      focusElement(document.getElementById('osd-btn-fav'), false);
    }
  });

  osd.classList.toggle('with-right-drawer', state.playerRightDrawerOpen);
  osd.classList.remove('is-hidden');
  state.playerOsdVisible = true;
  if (showControls && !state.playerLeftDrawerOpen && !state.playerRightDrawerOpen) {
    renderCenterPlayerOsd(isPaused, focusCenter);
  } else {
    document.getElementById('player-center-osd')?.classList.add('is-hidden');
  }
  resetOsdAutoHide(autoHide);
  if (osdRefreshInterval === null) {
    osdRefreshInterval = window.setInterval(() => {
      if (state.playerOpen && state.playerOsdVisible && !state.playerLeftDrawerOpen && !state.playerRightDrawerOpen) {
        const pausedNow = state.playerStatus === 'paused';
        showPlayerCardOsd(!pausedNow, state.playerCenterFocused);
      }
    }, 30000);
  }
}

function hidePlayerCardOsd(): void {
  document.getElementById('player-card-osd')?.classList.add('is-hidden');
  document.getElementById('player-center-osd')?.classList.add('is-hidden');
  state.playerOsdVisible = false;
  state.playerCenterFocused = false;
  if (osdTimer !== null) {
    window.clearTimeout(osdTimer);
    osdTimer = null;
  }
  if (osdRefreshInterval !== null) {
    window.clearInterval(osdRefreshInterval);
    osdRefreshInterval = null;
  }
}

function updatePlayerStatusCard(): void {
  const el = document.getElementById('player-status');
  if (!el) return;
  const centerEl = document.getElementById('player-center-osd');

  if (state.playerStatus === 'loading') {
    el.style.display = 'block';
    centerEl?.classList.add('is-hidden');
    el.innerHTML = `<div class="spinner"></div><h3>${escapeHtml(state.playerChannel?.name || 'Loading')}</h3><p>${escapeHtml(state.playerMessage || 'Buffering…')}</p>`;
  } else if (state.playerStatus === 'error') {
    el.style.display = 'block';
    centerEl?.classList.add('is-hidden');
    el.innerHTML = `
      <h3>Couldn’t play ${escapeHtml(state.playerChannel?.name || 'channel')}</h3>
      <p>${escapeHtml(state.playerMessage)}</p>
      <div style="margin-top:0.9rem;display:flex;justify-content:center;gap:0.65rem">
        <button id="btn-player-retry" class="btn-primary" data-focusable="true" data-focus-group="player-err">Retry</button>
      </div>
      <p style="margin-top:0.6rem;font-size:0.74rem;color:var(--text-muted)">Press ↑/↓ to switch channels, or Back to exit.</p>
    `;
    const retryBtn = document.getElementById('btn-player-retry');
    retryBtn?.addEventListener('click', () => {
      if (state.playerChannel) {
        void openPlayer(state.playerChannel, state.playerPlaylist, state.playerCatchup || undefined, true);
      }
    });
    if (!state.playerLeftDrawerOpen && !state.playerRightDrawerOpen) {
      focusElement(retryBtn, false);
    }
  } else {
    el.style.display = 'none';
  }
}

function openPlayerLeftDrawer(): void {
  state.playerLeftDrawerOpen = true;
  state.playerRightDrawerOpen = false;
  state.playerCenterFocused = false;
  document.getElementById('player-drawer-right')?.classList.add('is-hidden');
  document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
  document.getElementById('player-center-osd')?.classList.add('is-hidden');
  state.playerDrawerCategory = state.selectedCategory || 'All';
  renderPlayerLeftDrawer('list');
}

function renderPlayerLeftDrawer(focusTarget: 'list' | 'cat' = 'list'): void {
  const el = document.getElementById('player-drawer-left');
  if (!el) return;
  const filtered = getFilteredChannels();
  const cats = getCategories(filtered);
  if (!cats.some((c) => c.name === state.playerDrawerCategory)) {
    state.playerDrawerCategory = 'All';
  }
  const channels = filterByCategory(filtered, state.playerDrawerCategory);

  el.innerHTML = `
    <div class="drawer-left-body">
      <div class="pane-cats" style="width:11rem">
        ${cats
          .map(
            (cat) => `<button class="cat-pill ${state.playerDrawerCategory === cat.name ? 'is-selected' : ''}"
            data-drawer-cat="${escapeHtml(cat.name)}" data-focusable="true" data-focus-group="drawer-cats">
            <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${escapeHtml(cat.name)}</span>
            <span class="cat-count">${cat.count}</span>
          </button>`,
          )
          .join('')}
      </div>
      <div class="pane-list">
        <div class="channel-list">
          ${channels
            .map(
              (ch) => `<button class="channel-row-item" style="grid-template-columns:2.4rem 2.2rem minmax(0,1fr) auto"
              data-drawer-ch="${ch.id}" data-focusable="true" data-focus-group="drawer-list">
              <span class="ch-index">${ch.number}</span>
              ${logoMarkup(ch, 'sm')}
              <span class="ch-name" style="font-size:0.86rem">${escapeHtml(ch.name)}</span>
              <span class="ch-row-badges">
                ${sourceBadgeHtml(ch)}
                ${ch.id === state.playerChannel?.id ? '<span class="badge-amber">Live</span>' : ''}
              </span>
            </button>`,
            )
            .join('')}
        </div>
      </div>
    </div>
    <div class="drawer-left-hint">
      <span><span class="kbd">↑</span> <span class="kbd">↓</span> Browse · <span class="kbd">OK</span> Watch</span>
      <span><span class="kbd">←</span> Categories · <span class="kbd">Back</span> Close</span>
    </div>
  `;
  el.classList.remove('is-hidden');

  el.querySelectorAll<HTMLElement>('[data-drawer-cat]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.playerDrawerCategory = btn.dataset.drawerCat || 'All';
      renderPlayerLeftDrawer('cat');
    });
  });

  el.querySelectorAll<HTMLElement>('[data-drawer-ch]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const ch = state.channels.find((c) => c.id === Number(btn.dataset.drawerCh));
      if (ch) void openPlayer(ch, channels);
    });
  });

  if (focusTarget === 'cat') {
    const activeCat =
      el.querySelector<HTMLElement>('.cat-pill.is-selected') ||
      el.querySelector<HTMLElement>('[data-drawer-cat]');
    focusElement(activeCat, false);
  } else {
    const activeCh =
      el.querySelector<HTMLElement>(`[data-drawer-ch="${state.playerChannel?.id}"]`) ||
      el.querySelector<HTMLElement>('[data-drawer-ch]') ||
      el.querySelector<HTMLElement>('.cat-pill.is-selected');
    focusElement(activeCh);
  }
}

function openPlayerRightDrawer(): void {
  state.playerRightDrawerOpen = true;
  state.playerLeftDrawerOpen = false;
  state.playerCenterFocused = false;
  document.getElementById('player-drawer-left')?.classList.add('is-hidden');
  document.getElementById('player-center-osd')?.classList.add('is-hidden');
  document.getElementById('player-card-osd')?.classList.add('with-right-drawer');
  renderPlayerRightDrawer(true);
}

function getDrawerFocusSelector(el: HTMLElement | null): string | null {
  if (!el) return null;
  if (el.id) return `#${el.id}`;
  if (el.dataset.optQuality !== undefined) return `[data-opt-quality="${CSS.escape(el.dataset.optQuality)}"]`;
  if (el.dataset.optAudio !== undefined) return `[data-opt-audio="${CSS.escape(el.dataset.optAudio)}"]`;
  if (el.dataset.optAspect !== undefined) return `[data-opt-aspect="${CSS.escape(el.dataset.optAspect)}"]`;
  if (el.dataset.optSleep !== undefined) return `[data-opt-sleep="${CSS.escape(el.dataset.optSleep)}"]`;
  return null;
}

function renderPlayerRightDrawer(focusFirst = true): void {
  const el = document.getElementById('player-drawer-right');
  const ch = state.playerChannel;
  if (!el || !ch) return;

  const activeInDrawer = el.contains(document.activeElement) ? (document.activeElement as HTMLElement) : null;
  const savedSelector = !focusFirst ? getDrawerFocusSelector(activeInDrawer) : null;

  const isFav = state.favorites.includes(ch.id);
  const isPaused = state.playerStatus === 'paused';
  const activeQualityId = playerInstance?.getActiveQualityId() || 'auto';
  const activeAudioId = playerInstance?.getActiveAudioId() || '';
  const qualities: QualityOption[] =
    state.playerQualities.length > 0
      ? state.playerQualities
      : [
          { id: 'auto', label: 'Auto', height: 0, bandwidth: 0 },
          { id: 'high', label: 'High', height: 1080, bandwidth: 0 },
          { id: 'medium', label: 'Medium', height: 720, bandwidth: 0 },
          { id: 'low', label: 'Low', height: 360, bandwidth: 0 },
        ];

  el.innerHTML = `
    <h3 class="drawer-title">Options</h3>
    <button id="opt-toggle-playpause" class="btn-primary" style="display:flex;align-items:center;justify-content:center;gap:0.45rem" data-focusable="true" data-focus-group="drawer-opt">
      ${isPaused ? ICONS.play : ICONS.pause}
      <span>${isPaused ? 'Resume Playback' : 'Pause Playback'}</span>
    </button>
    <div>
      <div class="field-label">Quality</div>
      <div class="pill-group">
        ${qualities
          .map(
            (q) => `<button class="opt-pill ${activeQualityId === q.id ? 'is-selected' : ''}" data-opt-quality="${escapeHtml(q.id)}" data-focusable="true" data-focus-group="drawer-opt">${escapeHtml(q.label)}</button>`,
          )
          .join('')}
      </div>
    </div>
    <div>
      <div class="field-label">Audio / Language</div>
      ${
        state.playerAudioTracks.length > 1
          ? `<div class="pill-group">
              ${state.playerAudioTracks
                .map(
                  (t) => `<button class="opt-pill ${activeAudioId === t.id ? 'is-selected' : ''}" data-opt-audio="${escapeHtml(t.id)}" data-focusable="true" data-focus-group="drawer-opt">${escapeHtml(t.label)}</button>`,
                )
                .join('')}
            </div>`
          : `<div style="font-size:0.78rem;color:var(--text-muted);margin-bottom:0.4rem">
              Current stream: ${escapeHtml(state.playerAudioTracks[0]?.label || ch.language || 'Default')} (single audio track)
            </div>
            <div class="pill-group">
              ${['', 'Tamil', 'English', 'Hindi', 'Telugu', 'Malayalam', 'Kannada']
                .map(
                  (lang) => `<button class="opt-pill ${state.preferredAudioLang === lang ? 'is-selected' : ''}"
                    data-opt-pref-audio="${escapeHtml(lang)}" data-focusable="true" data-focus-group="drawer-opt">${lang || 'Auto'}</button>`,
                )
                .join('')}
            </div>`
      }
    </div>
    <div>
      <div class="field-label">Aspect Ratio</div>
      <div class="pill-group">
        ${(['contain', 'cover', 'fill'] as AspectMode[])
          .map(
            (a) => `<button class="opt-pill ${state.settings.aspectMode === a ? 'is-selected' : ''}"
            data-opt-aspect="${a}" data-focusable="true" data-focus-group="drawer-opt">${a}</button>`,
          )
          .join('')}
      </div>
    </div>
    <div>
      <div class="field-label">Sleep Timer</div>
      <div class="pill-group">
        ${[0, 30, 60, 120]
          .map(
            (m) => `<button class="opt-pill ${state.settings.sleepMinutes === m ? 'is-selected' : ''}"
            data-opt-sleep="${m}" data-focusable="true" data-focus-group="drawer-opt">${m === 0 ? 'Off' : `${m}m`}</button>`,
          )
          .join('')}
      </div>
    </div>
    <button id="opt-toggle-fav" class="btn-secondary" data-focusable="true" data-focus-group="drawer-opt">
      ${isFav ? '★ Remove from Favourites' : '☆ Add to Favourites'}
    </button>
    <button id="opt-hide-channel" class="btn-secondary" style="display:flex;align-items:center;justify-content:center;gap:0.4rem;color:#fca5a5;border-color:rgba(248,113,113,0.28)" data-focusable="true" data-focus-group="drawer-opt">
      ${ICONS.eyeOff}
      <span>Remove Channel</span>
    </button>
    <div style="margin-top:auto;padding-top:1rem;border-top:1px solid var(--border-subtle);font-size:0.74rem;color:var(--text-muted)">
      Engine: ${escapeHtml(state.playerEngineLabel)}
    </div>
  `;
  el.classList.remove('is-hidden');

  document.getElementById('opt-toggle-playpause')?.addEventListener('click', () => {
    playerInstance?.togglePlayPause();
    const pausedNow = Boolean(playerInstance?.isPaused());
    renderPlayerRightDrawer(false);
    showPlayerCardOsd(!pausedNow, false);
  });

  el.querySelectorAll<HTMLElement>('[data-opt-quality]').forEach((btn) => {
    btn.addEventListener('click', () => {
      playerInstance?.applyQuality(btn.dataset.optQuality || 'auto');
      showToast(`Quality: ${btn.textContent}`);
      renderPlayerRightDrawer(false);
    });
  });
  el.querySelectorAll<HTMLElement>('[data-opt-audio]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const id = btn.dataset.optAudio || '';
      playerInstance?.selectAudioTrack(id);
      const track = state.playerAudioTracks.find((t) => t.id === id);
      const norm = track ? normalizeLanguageName(track.language) || normalizeLanguageName(track.label) : '';
      if (norm) {
        state.preferredAudioLang = norm;
        savePreferredAudioLang(norm);
      }
      showToast(`Audio: ${btn.textContent}`);
      renderPlayerRightDrawer(false);
    });
  });
  el.querySelectorAll<HTMLElement>('[data-opt-pref-audio]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const lang = btn.dataset.optPrefAudio || '';
      state.preferredAudioLang = lang;
      savePreferredAudioLang(lang);
      showToast(lang ? `Preferred audio: ${lang}` : 'Preferred audio: Auto');
      renderPlayerRightDrawer(false);
    });
  });
  el.querySelectorAll<HTMLElement>('[data-opt-aspect]').forEach((btn) => {
    btn.addEventListener('click', () => {
      updateSetting('aspectMode', btn.dataset.optAspect as AspectMode);
      applyVideoAspect();
      renderPlayerRightDrawer(false);
    });
  });
  el.querySelectorAll<HTMLElement>('[data-opt-sleep]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const m = Number(btn.dataset.optSleep);
      updateSetting('sleepMinutes', m);
      showToast(m > 0 ? `Sleep timer: ${m} min` : 'Sleep timer off');
      renderPlayerRightDrawer(false);
    });
  });
  document.getElementById('opt-toggle-fav')?.addEventListener('click', () => {
    toggleFavorite(ch.id);
    renderPlayerRightDrawer(false);
  });
  document.getElementById('opt-hide-channel')?.addEventListener('click', () => {
    const oldIdx = state.playerPlaylist.findIndex((c) => c.id === ch.id);
    toggleHideChannel(ch.id);
    state.playerRightDrawerOpen = false;
    el.classList.add('is-hidden');
    document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
    const remaining = state.playerPlaylist.filter((c) => !isChannelHidden(c.id));
    state.playerPlaylist = remaining;
    if (remaining.length > 0) {
      const next = remaining[Math.max(0, Math.min(oldIdx, remaining.length - 1))];
      void openPlayer(next, remaining);
    } else {
      void closePlayer();
    }
  });

  if (focusFirst) {
    focusElement(el.querySelector<HTMLElement>('[data-focusable="true"]'));
  } else if (savedSelector) {
    focusElement(el.querySelector<HTMLElement>(savedSelector) || el.querySelector<HTMLElement>('[data-focusable="true"]'), false);
  }
}

function commitDigitJump(): void {
  if (digitTimer !== null) {
    window.clearTimeout(digitTimer);
    digitTimer = null;
  }
  const el = document.getElementById('digit-osd');
  const raw = state.digitBuffer;
  state.digitBuffer = '';
  el?.classList.add('is-hidden');
  if (!raw) return;
  const num = Number(raw);
  const allPlayable = getVisibleChannels();
  const match = allPlayable.find((c) => c.number === num) || state.channels.find((c) => c.number === num);
  if (match) {
    const playlist =
      state.playerOpen && state.playerPlaylist.length > 0
        ? state.playerPlaylist
        : getFilteredChannels();
    void openPlayer(match, playlist.length > 0 ? playlist : [match]);
  } else {
    showToast(`No channel #${num}`);
  }
}

function handleDigitJump(digit: string): void {
  if (state.digitBuffer.length >= 5) state.digitBuffer = '';
  state.digitBuffer += digit;
  const el = document.getElementById('digit-osd');
  if (el) {
    el.textContent = `CH ${state.digitBuffer}`;
    el.classList.remove('is-hidden');
  }
  if (digitTimer !== null) window.clearTimeout(digitTimer);
  digitTimer = window.setTimeout(() => {
    commitDigitJump();
  }, 1400);
}

function moveVerticalInDrawer(direction: 'up' | 'down', scope: HTMLElement): void {
  const all = Array.from(scope.querySelectorAll<HTMLElement>('[data-focusable="true"]')).filter(
    (el) => el.offsetParent !== null && !el.hasAttribute('disabled'),
  );
  if (all.length === 0) return;
  const cur = getActiveFocusable(scope);
  if (!cur) {
    focusElement(all[0]);
    return;
  }
  const rows: Array<{ top: number; items: HTMLElement[] }> = [];
  for (const item of all) {
    const top = item.getBoundingClientRect().top;
    const row = rows.find((r) => Math.abs(r.top - top) < 12);
    if (row) {
      row.items.push(item);
    } else {
      rows.push({ top, items: [item] });
    }
  }
  rows.sort((a, b) => a.top - b.top);
  const curRowIdx = rows.findIndex((r) => r.items.includes(cur));
  if (curRowIdx === -1) {
    moveFocus(direction, scope);
    return;
  }
  const targetRow = rows[curRowIdx + (direction === 'down' ? 1 : -1)];
  if (!targetRow) return;
  const curRect = cur.getBoundingClientRect();
  const cx = curRect.left + curRect.width / 2;
  let best = targetRow.items[0];
  let bestDist = Infinity;
  for (const cand of targetRow.items) {
    const r = cand.getBoundingClientRect();
    const d = Math.abs(r.left + r.width / 2 - cx);
    if (d < bestDist) {
      bestDist = d;
      best = cand;
    }
  }
  focusElement(best);
}

function updateClock(): void {
  const el = document.getElementById('live-clock');
  if (!el) return;
  el.textContent = new Date().toLocaleTimeString('en-IN', {
    hour: '2-digit',
    minute: '2-digit',
    hour12: true,
  });
}

function bindGlobalKeys(): void {
  document.addEventListener('keydown', (e) => {
    const { action, digit } = mapKeyEvent(e);
    const active = document.activeElement;
    const isTvInput =
      (active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement) &&
      active.dataset.tvInput === 'true';
    const isLockedInput = isTvInput && active.hasAttribute('readonly');
    const editing = isEditableElement(active) && !isLockedInput;

    // While actively typing in an unlocked input: let keys type freely; Back/Escape/Up/Down exits editing cleanly.
    if (editing) {
      if (action === 'back') {
        e.preventDefault();
        if (isTvInput) active.setAttribute('readonly', 'true');
        return;
      }
      if (action === 'up' || action === 'down') {
        if (isTvInput) active.setAttribute('readonly', 'true');
        // Fall through to D-pad navigation below.
      } else if (action === 'ok') {
        if (isTvInput) active.setAttribute('readonly', 'true');
        return;
      } else {
        return;
      }
    }

    if (action === 'unknown') return;

    // Quick bug-report snapshot via Samsung remote Blue key (never interrupts watching).
    if (action === 'blue') {
      e.preventDefault();
      captureBugSnapshot('Remote Blue key snapshot');
      return;
    }

    // Modal trap: QR Share stacks above Full-Screen Log Viewer.
    if (state.qrModalOpen) {
      const scope = document.getElementById('qr-share-modal');
      if (action === 'back') {
        e.preventDefault();
        closeQrShareModal();
        return;
      }
      if (scope && (action === 'left' || action === 'right' || action === 'up' || action === 'down')) {
        e.preventDefault();
        moveFocus(action, scope);
        return;
      }
      if (action === 'ok') return;
      e.preventDefault();
      return;
    }

    if (state.logModalOpen) {
      const scope = document.getElementById('diag-fullscreen-modal');
      if (action === 'back') {
        e.preventDefault();
        closeLogViewerModal();
        return;
      }
      if (action === 'ch_up' || action === 'ch_down') {
        e.preventDefault();
        const btn = document.getElementById(
          action === 'ch_up' ? 'btn-logmodal-prev' : 'btn-logmodal-next',
        ) as HTMLButtonElement | null;
        if (btn && !btn.disabled) btn.click();
        return;
      }
      if (scope && (action === 'left' || action === 'right' || action === 'up' || action === 'down')) {
        e.preventDefault();
        const before = getActiveFocusable(scope);
        const moved = moveFocus(action, scope);
        if (!moved && (action === 'up' || action === 'down')) {
          const linesEl = document.getElementById('log-modal-lines');
          if (linesEl) {
            linesEl.scrollBy({ top: action === 'down' ? 140 : -140, behavior: 'smooth' });
          }
        } else if (before && !scope.contains(document.activeElement)) {
          focusElement(before);
        }
        return;
      }
      if (action === 'ok') return;
      e.preventDefault();
      return;
    }

    // Player controls when fullscreen video is open.
    if (state.playerOpen) {
      if (state.playerLeftDrawerOpen) {
        const scope = document.getElementById('player-drawer-left')!;
        if (action === 'back') {
          e.preventDefault();
          state.playerLeftDrawerOpen = false;
          scope.classList.add('is-hidden');
          return;
        }
        if (action === 'right') {
          e.preventDefault();
          const cur = getActiveFocusable(scope);
          if (cur?.dataset.focusGroup === 'drawer-cats') {
            const target =
              scope.querySelector<HTMLElement>(`[data-drawer-ch="${state.playerChannel?.id}"]`) ||
              scope.querySelector<HTMLElement>('[data-drawer-ch]');
            if (target) {
              focusElement(target);
              return;
            }
          }
          state.playerLeftDrawerOpen = false;
          scope.classList.add('is-hidden');
          return;
        }
        if (action === 'left') {
          e.preventDefault();
          const cur = getActiveFocusable(scope);
          if (cur?.dataset.focusGroup === 'drawer-list') {
            const target =
              scope.querySelector<HTMLElement>('.cat-pill.is-selected') ||
              scope.querySelector<HTMLElement>('[data-drawer-cat]');
            if (target) {
              focusElement(target);
              return;
            }
          }
          return;
        }
        if (action === 'up' || action === 'down' || action === 'ch_up' || action === 'ch_down') {
          e.preventDefault();
          const dir = action === 'ch_up' ? 'up' : action === 'ch_down' ? 'down' : action;
          moveFocus(dir, scope);
          return;
        }
        return;
      }

      if (state.playerRightDrawerOpen) {
        const scope = document.getElementById('player-drawer-right')!;
        if (action === 'back') {
          e.preventDefault();
          state.playerRightDrawerOpen = false;
          scope.classList.add('is-hidden');
          document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
          return;
        }
        if (action === 'left' || action === 'right') {
          e.preventDefault();
          const cur = getActiveFocusable(scope);
          const group = cur?.closest('.pill-group');
          if (cur && group) {
            const curRect = cur.getBoundingClientRect();
            const sibling = (
              action === 'left' ? cur.previousElementSibling : cur.nextElementSibling
            ) as HTMLElement | null;
            if (
              sibling &&
              sibling.dataset.focusable === 'true' &&
              Math.abs(sibling.getBoundingClientRect().top - curRect.top) < 12
            ) {
              focusElement(sibling);
              return;
            }
          }
          if (action === 'left') {
            state.playerRightDrawerOpen = false;
            scope.classList.add('is-hidden');
            document.getElementById('player-card-osd')?.classList.remove('with-right-drawer');
          }
          return;
        }
        if (action === 'up' || action === 'down') {
          e.preventDefault();
          moveVerticalInDrawer(action, scope);
          return;
        }
        return;
      }

      if (action === 'back') {
        e.preventDefault();
        if (state.playerOsdVisible) {
          hidePlayerCardOsd();
        } else {
          void closePlayer();
        }
        return;
      }
      if (action === 'rewind') {
        e.preventDefault();
        performSeek(-10);
        return;
      }
      if (action === 'fast_forward') {
        e.preventDefault();
        performSeek(10);
        return;
      }
      // Traditional TV zapping: Up / CH+ goes to NEXT channel, Down / CH- goes to PREVIOUS channel.
      if (action === 'up' || action === 'ch_up') {
        e.preventDefault();
        zapChannel(1);
        return;
      }
      if (action === 'down' || action === 'ch_down') {
        e.preventDefault();
        zapChannel(-1);
        return;
      }
      if (action === 'left' || action === 'right') {
        e.preventDefault();
        if (state.playerOsdVisible && state.playerCenterFocused) {
          const centerEl = document.getElementById('player-center-osd');
          if (centerEl) {
            moveFocus(action, centerEl);
            resetOsdAutoHide(true);
            return;
          }
        }
        if (action === 'left') {
          openPlayerLeftDrawer();
        } else {
          openPlayerRightDrawer();
        }
        return;
      }
      if (action === 'ok' || action === 'info') {
        if (action === 'ok' && state.digitBuffer) {
          e.preventDefault();
          commitDigitJump();
          return;
        }
        const osdEl = document.getElementById('player-card-osd');
        const centerEl = document.getElementById('player-center-osd');
        const errEl = document.getElementById('player-status');
        const onOsdBtn =
          action === 'ok' &&
          active instanceof HTMLElement &&
          ((state.playerOsdVisible &&
            ((osdEl?.contains(active) && active.dataset.focusGroup === 'osd') ||
              (centerEl?.contains(active) && active.dataset.focusGroup === 'center-osd'))) ||
            (errEl?.contains(active) && active.dataset.focusGroup === 'player-err'));
        if (onOsdBtn) {
          return;
        }
        e.preventDefault();
        if (state.playerOsdVisible) {
          if (action === 'ok' && !state.playerCenterFocused) {
            showPlayerCardOsd(true, true);
          } else {
            hidePlayerCardOsd();
          }
        } else {
          showPlayerCardOsd(true, action === 'ok');
        }
        return;
      }
      if (action === 'play_pause') {
        e.preventDefault();
        playerInstance?.togglePlayPause();
        const pausedNow = Boolean(playerInstance?.isPaused());
        state.playerStatus = pausedNow ? 'paused' : 'playing';
        showPlayerCardOsd(!pausedNow, state.playerCenterFocused);
        return;
      }
      if (action === 'digit' && digit) {
        e.preventDefault();
        handleDigitJump(digit);
        return;
      }
      return;
    }

    // Direct channel number entry works everywhere (Live TV, Guide, Search, Favourites)!
    if (action === 'digit' && digit && (state.signedIn || state.demoMode)) {
      e.preventDefault();
      handleDigitJump(digit);
      return;
    }

    if (action === 'ok' && state.digitBuffer) {
      e.preventDefault();
      commitDigitJump();
      return;
    }

    // Unlock a readonly TV text input/textarea ONLY when the user explicitly presses OK.
    if (
      action === 'ok' &&
      isLockedInput &&
      (active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement)
    ) {
      e.preventDefault();
      active.removeAttribute('readonly');
      active.focus();
      try {
        const len = active.value.length;
        active.setSelectionRange(len, len);
      } catch {
        // Ignore non-text input selection error.
      }
      showToast('Editing — press Back or OK when done', 1600);
      return;
    }

    // Browse mode deterministic jumps for Live TV & Settings.
    const cur = getActiveFocusable();
    if (state.tab === 'live') {
      if (
        action === 'right' &&
        (cur?.id === 'nav-live' || cur?.dataset.focusGroup === 'cats')
      ) {
        const listPane = document.querySelector<HTMLElement>('.pane-list');
        const target =
          (lastFocusedChannelId !== null
            ? listPane?.querySelector<HTMLElement>(`[data-channel-id="${lastFocusedChannelId}"]`)
            : null) ||
          listPane?.querySelector<HTMLElement>('[data-focusable="true"]') ||
          document.querySelector<HTMLElement>('.cat-pill.is-selected');
        if (target) {
          e.preventDefault();
          focusElement(target);
          return;
        }
      }
    }

    if (state.tab === 'settings') {
      if (action === 'right' && cur?.id === 'nav-settings') {
        const firstSetting = document.querySelector<HTMLElement>('.settings-grid [data-focusable="true"]');
        if (firstSetting) {
          e.preventDefault();
          focusElement(firstSetting);
          return;
        }
      }
      if ((action === 'left' || action === 'right') && cur && cur.closest('.settings-grid')) {
        const scope = document.querySelector<HTMLElement>('.settings-grid')!;
        const curRect = cur.getBoundingClientRect();
        const curCy = curRect.top + curRect.height / 2;
        const candidates = Array.from(
          scope.querySelectorAll<HTMLElement>('[data-focusable="true"]'),
        ).filter((el) => {
          if (el === cur || el.offsetParent === null || el.hasAttribute('disabled')) return false;
          const r = el.getBoundingClientRect();
          const cy = r.top + r.height / 2;
          if (Math.abs(cy - curCy) > 20) return false;
          return action === 'left' ? r.right <= curRect.left + 8 : r.left >= curRect.right - 8;
        });

        e.preventDefault();
        if (candidates.length > 0) {
          candidates.sort((a, b) => {
            const ra = a.getBoundingClientRect();
            const rb = b.getBoundingClientRect();
            const da = action === 'left' ? curRect.left - ra.right : ra.left - curRect.right;
            const db = action === 'left' ? curRect.left - rb.right : rb.left - curRect.right;
            return Math.abs(da) - Math.abs(db);
          });
          focusElement(candidates[0]);
          return;
        }

        if (action === 'left') {
          const navBtn = document.getElementById('nav-settings');
          if (navBtn) focusElement(navBtn);
        }
        return;
      }
    }

    // Browse mode D-pad navigation.
    if (action === 'up' || action === 'down' || action === 'left' || action === 'right') {
      e.preventDefault();
      moveFocus(action);
      return;
    }

    if (action === 'ok') {
      const focused = getActiveFocusable();
      if (focused?.dataset.channelId && okHoldTimer === null) {
        const chId = Number(focused.dataset.channelId);
        okHoldTimer = window.setTimeout(() => {
          okHeldSuppressChannelId = chId;
          okHeldSuppressUntil = Date.now() + 900;
          okHoldTimer = null;
          toggleFavorite(chId);
          renderApp(false);
        }, 650);
      }
      return;
    }

    if (action === 'back') {
      e.preventDefault();
      if (state.digitBuffer) {
        state.digitBuffer = '';
        if (digitTimer !== null) {
          window.clearTimeout(digitTimer);
          digitTimer = null;
        }
        document.getElementById('digit-osd')?.classList.add('is-hidden');
        return;
      }
      if (state.tab !== 'live' && (state.signedIn || state.demoMode)) {
        state.tab = 'live';
        renderApp(true);
      } else {
        exitTizenApp();
      }
    }
  });

  document.addEventListener('keyup', (e) => {
    if (mapKeyEvent(e).action === 'ok' && okHoldTimer !== null) {
      window.clearTimeout(okHoldTimer);
      okHoldTimer = null;
    }
  });
}

async function init(): Promise<void> {
  installGlobalErrorCapture();
  setDiagCaptureDebug(state.settings.debugLogs);
  applyTextScale(state.settings.textScale);
  applyTheme(state.settings.theme);
  loadWebApisIfTizen();
  registerTizenRemoteKeys();
  bindGlobalKeys();

  // Never display a stale sleep timer from a previous session when no timer is active.
  if (state.settings.sleepMinutes > 0 && state.sleepEndTs === 0) {
    state.settings = { ...state.settings, sleepMinutes: 0 };
    saveSettings(state.settings);
  }

  if (clockInterval === null) {
    clockInterval = window.setInterval(updateClock, 15000);
  }

  state.tizenInfo = await getTizenDiagnostics();
  const idbIptv = await loadCachedIptvChannelsFromIdb<Channel>();
  if (idbIptv) {
    state.iptvChannelsBySource = idbIptv;
  }
  const creds = loadCredentials();
  state.signedIn = Boolean(creds?.accessToken);
  state.demoMode = !state.signedIn && state.settings.demoMode;

  if (state.signedIn) {
    void ensureFreshTokens(false);
  }

  if (state.signedIn || state.demoMode) {
    await loadCatalog(false);
  } else {
    renderApp(true);
  }
}

void init();
