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
import { StreamUrlCache, zapNeighbourIndices } from './api/streamCache';
import {
  fetchIptvSource,
  isValidHttpUrl,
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
  getDiagLogs,
  loadCachedIptvChannels,
  loadCredentials,
  loadFavorites,
  loadHiddenChannels,
  loadIptvSources,
  loadLastChannelId,
  loadLearnedAudioLanguages,
  loadPreferredAudioLang,
  loadRecents,
  loadSettings,
  logDiag,
  pushRecent,
  saveCachedIptvChannels,
  saveFavorites,
  saveHiddenChannels,
  saveIptvSources,
  saveLearnedAudioLanguages,
  savePreferredAudioLang,
  saveSettings,
  type AppSettings,
  type AspectMode,
  type ChannelViewMode,
  type StreamQuality,
} from './platform/storage';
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
  epgWindowStartMs: getDefaultEpgWindowStart(),
  guideChannelLimit: 40,
  selectedEpgProg: null as EpgProgram | null,

  baseChannels: [] as Channel[],
  channels: [] as Channel[],
  iptvSources: loadIptvSources<IptvSource>(),
  iptvChannelsBySource: loadCachedIptvChannels<Channel>(),
  iptvFormName: '',
  iptvFormUrl: '',
  iptvFormKind: 'm3u' as IptvSourceKind,
  iptvFormTamilOnly: true,
  iptvBusy: false,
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
    return `<div class="ch-logo ${sizeClass}"><img src="${escapeHtml(ch.logoUrl)}" alt="" loading="lazy" onerror="this.remove();this.parentElement.textContent='${escapeHtml(initialsFor(ch.name))}'" /></div>`;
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

function updateSetting<K extends keyof AppSettings>(key: K, value: AppSettings[K]): void {
  state.settings = { ...state.settings, [key]: value };
  saveSettings(state.settings);
  if (key === 'quality') {
    playerInstance?.setPreferredQuality(value as StreamQuality);
  }
  if (key === 'sleepMinutes') {
    scheduleSleepTimer(value as number);
  }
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

async function syncIptvSource(sourceId: string, silent = false): Promise<void> {
  const idx = state.iptvSources.findIndex((s) => s.id === sourceId);
  if (idx === -1) return;
  const src = state.iptvSources[idx];
  const baseNumber = src.kind === 'addon' ? 9501 + idx * 100 : 9001 + idx * 100;
  try {
    const channels = await fetchIptvSource(src, baseNumber);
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
    'data-setting-sleep',
    'data-toggle-lang',
    'data-pref-audio',
    'data-iptv-kind',
    'data-iptv-toggle',
    'data-iptv-tamil',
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

function buildShellIfNeeded(): void {
  if (document.getElementById('shell-root')) return;
  appRoot.innerHTML = `
    <div id="shell-root"></div>
    <div id="player-layer" class="player-layer is-hidden">
      <video id="player-video" class="player-video aspect-contain" playsinline autoplay></video>
      <div id="player-status" class="player-status-card" style="display:none"></div>
      <div id="digit-osd" class="digit-osd is-hidden"></div>
      <div id="player-center-osd" class="player-center-osd is-hidden"></div>
      <div id="player-card-osd" class="player-card-osd is-hidden"></div>
      <div id="player-drawer-left" class="player-drawer-left is-hidden"></div>
      <div id="player-drawer-right" class="player-drawer-right is-hidden"></div>
    </div>
    <div id="tv-toast" class="toast is-hidden"></div>
  `;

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
      updatePlayerStatusCard();
      if (!state.playerOpen) return;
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
      if (Date.now() - last < 30_000) return false;
      autoRecoverAt.set(channelId, Date.now());
      streamCache.remove(channelId);
      logDiag('warn', 'PLAYBACK', `Auto-recovering ${ch.name} after ${reason}…`);
      showToast('Refreshing stream…', 1600);
      void openPlayer(ch, state.playerPlaylist, state.playerCatchup || undefined, true);
      return true;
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
                       inputmode="numeric" placeholder="9876543210"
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
                       type="tel" maxlength="6" inputmode="numeric" placeholder="••••••"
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

  return `
    <header class="stage-header">
      <h1 class="stage-title">Live TV</h1>
      <div class="stage-meta">
        ${state.demoMode ? '<span class="badge-amber">Demo Mode</span>' : ''}
        <span>${visible.length} in ${escapeHtml(state.selectedCategory)}</span>
        <button id="btn-toggle-view" class="opt-pill" data-focusable="true">
          ${state.settings.viewMode === 'list' ? 'Grid View' : 'List View'}
        </button>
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
              ? `<div class="channel-row">${visible.map((c) => renderChannelCard(c, 'live-list', 'lg')).join('')}</div>`
              : `<div class="channel-list">
                  ${visible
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

function renderSearchTab(filtered: Channel[]): string {
  const q = state.searchQuery.trim().toLowerCase();
  const matches = q
    ? filtered.filter(
        (c) =>
          c.name.toLowerCase().includes(q) ||
          c.category.toLowerCase().includes(q) ||
          getChannelLanguages(c).some((l) => l.toLowerCase().includes(q)) ||
          String(c.number).includes(q),
      )
    : filtered.slice(0, 24);

  return `
    <header class="stage-header">
      <h1 class="stage-title">Search</h1>
      <div class="stage-meta"><span>${matches.length} ${matches.length === 1 ? 'result' : 'results'}</span></div>
    </header>
    <div class="search-bar-row">
      <input id="input-search" class="tv-input" type="text"
             placeholder="Search channel name, number, language, or genre…"
             value="${escapeHtml(state.searchQuery)}" data-focusable="true" data-focus-group="search-bar" />
      <button id="btn-clear-search" class="btn-secondary" data-focusable="true" data-focus-group="search-bar">Clear</button>
    </div>
    <div class="stage-scroll">
      ${
        matches.length === 0
          ? `<div class="empty-state"><h3>No matching channels</h3><p>Try another name, language, or channel number.</p></div>`
          : `<div class="channel-row">${matches.map((c) => renderChannelCard(c, 'search-grid', 'sr')).join('')}</div>`
      }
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
  const logs = getDiagLogs().slice(0, 20);
  const info = state.tizenInfo;

  const mq = state.manageQuery.trim().toLowerCase();
  const manageBase = state.manageShowHiddenOnly
    ? state.channels.filter((c) => isChannelHidden(c.id))
    : state.channels;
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
      <div class="stage-meta"><span>v0.6.0 · Samsung Tizen 10</span></div>
    </header>
    <div class="stage-scroll">
      <div class="settings-grid">
        <section class="settings-card">
          <h3>Playback Defaults</h3>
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
              <div class="setting-hint">Fit or fill your 55" panel</div>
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
              <div class="setting-label">Channel Browser View</div>
              <div class="setting-hint">List or tile cards in Live TV</div>
            </div>
            <div class="pill-group">
              ${(['list', 'grid'] as ChannelViewMode[])
                .map(
                  (m) => `<button class="opt-pill ${state.settings.viewMode === m ? 'is-selected' : ''}"
                  data-setting-view="${m}" data-focusable="true">${m}</button>`,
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
                   inputmode="numeric" value="${escapeHtml(state.settings.customApiVersion)}" data-focusable="true" />
          </div>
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

        <section class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">IPTV Playlists & Live TV Addons <span class="row-count">(${state.iptvSources.length} added)</span></h3>
            <span class="setting-hint">Supports M3U playlists, direct .m3u8/.mpd streams & Stremio-style Live TV addon manifest.json</span>
          </div>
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
                     type="text" placeholder="${
                       state.iptvFormKind === 'm3u8' ? 'Channel Name (e.g. Sun TV HD)' : 'List / Addon Name'
                     }"
                     value="${escapeHtml(state.iptvFormName)}" data-focusable="true" />
              <input id="input-iptv-url" class="tv-input" style="padding:0.5rem 0.75rem;font-size:0.86rem"
                     type="url" placeholder="${
                       state.iptvFormKind === 'm3u'
                         ? 'https://example.com/playlist.m3u'
                         : state.iptvFormKind === 'm3u8'
                           ? 'https://example.com/live/stream.m3u8'
                           : 'https://example.com/manifest.json'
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
                    <button class="opt-pill" data-iptv-refresh="${escapeHtml(src.id)}" data-focusable="true">Refresh</button>
                    <button class="opt-pill" data-iptv-delete="${escapeHtml(src.id)}" data-focusable="true">Delete</button>
                  </div>
                </div>`,
                    )
                    .join('')
            }
          </div>
        </section>

        <section class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap">
            <h3 style="margin:0">Manage / Remove Channels <span class="row-count">(${state.hiddenIds.length} removed)</span></h3>
            <div class="pill-group">
              <button id="btn-manage-toggle-hidden" class="opt-pill ${state.manageShowHiddenOnly ? 'is-selected' : ''}" data-focusable="true">
                ${state.manageShowHiddenOnly ? 'Showing Removed' : `Removed Only (${state.hiddenIds.length})`}
              </button>
              ${
                state.hiddenIds.length > 0
                  ? `<button id="btn-restore-all-channels" class="opt-pill" data-focusable="true">Restore All</button>`
                  : ''
              }
            </div>
          </div>
          <div class="manage-toolbar">
            <input id="input-manage-search" class="tv-input" style="padding:0.5rem 0.8rem;font-size:0.86rem"
                   type="text" placeholder="Filter channels to remove or restore (name, #, language)…"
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
          </div>
        </section>

        <section class="settings-card" style="grid-column: 1 / -1">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:1rem">
            <h3 style="margin:0">Samsung Tizen TV Diagnostics</h3>
            <div class="pill-group">
              <button id="btn-reprobe-tv" class="opt-pill" data-focusable="true">Re-check TV</button>
              <button id="btn-clear-logs" class="opt-pill" data-focusable="true">Clear Logs</button>
            </div>
          </div>
          <dl class="diag-kv">
            <dt>Environment</dt><dd>${info?.isTizen ? 'Samsung Tizen TV Runtime' : 'Desktop / Web Preview'}</dd>
            <dt>Model / Platform</dt><dd>${escapeHtml(info?.model || '—')} · Tizen ${escapeHtml(info?.platformVersion || '—')}</dd>
            <dt>webapis / AVPlay</dt><dd>${info?.hasWebApis ? 'Available' : 'Absent'} / ${info?.hasAvPlay ? 'Available' : 'Absent'}</dd>
            <dt>Widevine EME</dt><dd>${info?.hasWidevineSupport ? 'Supported (com.widevine.alpha)' : 'Not available on this origin'}</dd>
            <dt>User-Agent</dt><dd>${escapeHtml(info?.userAgent || navigator.userAgent)}</dd>
          </dl>
          <div class="diag-log-box">
            ${
              logs.length === 0
                ? '<span class="log-info">No diagnostic events recorded yet. Play a channel to inspect XHR / HLS / Shaka status.</span>'
                : logs
                    .map(
                      (l) =>
                        `<div class="log-${l.level}">[${new Date(l.ts).toLocaleTimeString('en-IN', {
                          hour12: false,
                        })}] [${escapeHtml(l.tag)}] ${escapeHtml(l.message)}</div>`,
                    )
                    .join('')
            }
          </div>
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

  // Search
  const searchInput = document.getElementById('input-search') as HTMLInputElement | null;
  searchInput?.addEventListener('input', () => {
    state.searchQuery = searchInput.value;
    const pos = searchInput.selectionStart ?? state.searchQuery.length;
    renderApp(false);
    const next = document.getElementById('input-search') as HTMLInputElement | null;
    if (next) {
      focusElement(next, false);
      try {
        next.setSelectionRange(pos, pos);
      } catch {
        // Ignore
      }
    }
  });
  document.getElementById('btn-clear-search')?.addEventListener('click', () => {
    state.searchQuery = '';
    renderApp(false);
    focusElement(document.getElementById('input-search'), false);
  });

  // Settings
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

  document.getElementById('btn-reprobe-tv')?.addEventListener('click', async () => {
    state.tizenInfo = await getTizenDiagnostics();
    renderApp(false);
    showToast('Updated TV diagnostics');
  });

  document.getElementById('btn-clear-logs')?.addEventListener('click', () => {
    clearDiagLogs();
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
): Promise<void> {
  const seq = ++tuneSeq;
  cancelZapPreload();
  cancelStartupPreload();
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
  state.playerMessage = catchup ? `Opening Replay: ${catchup.title}` : `Tuning to ${channel.name}…`;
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
      scheduleZapPreload(channel, state.playerPlaylist);
    }
  } catch (err) {
    if (seq !== tuneSeq || !state.playerOpen) return;
    state.playerStatus = 'error';
    state.playerMessage = (err as Error).message;
    logDiag('error', 'PLAYER', `${channel.name}: ${state.playerMessage}`);
    updatePlayerStatusCard();
  }
}

async function closePlayer(): Promise<void> {
  tuneSeq += 1;
  cancelZapPreload();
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
      <div class="osd-actions">
        <button id="osd-btn-playpause" class="osd-ctrl-btn is-primary" data-focusable="true" data-focus-group="osd">
          ${isPaused ? ICONS.play : ICONS.pause}
          <span>${isPaused ? 'Play' : 'Pause'}</span>
        </button>
        <button id="osd-btn-fav" class="osd-ctrl-btn" data-focusable="true" data-focus-group="osd" title="Favourite">
          <span>${isFav ? '★ Saved' : '☆ Save'}</span>
        </button>
      </div>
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
  if (!state.playerLeftDrawerOpen && !state.playerRightDrawerOpen) {
    renderCenterPlayerOsd(isPaused, focusCenter);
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
    ${
      state.playerAudioTracks.length > 1
        ? `<div>
            <div class="field-label">Audio / Language</div>
            <div class="pill-group">
              ${state.playerAudioTracks
                .map(
                  (t) => `<button class="opt-pill ${activeAudioId === t.id ? 'is-selected' : ''}" data-opt-audio="${escapeHtml(t.id)}" data-focusable="true" data-focus-group="drawer-opt">${escapeHtml(t.label)}</button>`,
                )
                .join('')}
            </div>
          </div>`
        : ''
    }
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

function handleDigitJump(digit: string): void {
  if (state.digitBuffer.length >= 4) state.digitBuffer = '';
  state.digitBuffer += digit;
  const el = document.getElementById('digit-osd');
  if (el) {
    el.textContent = state.digitBuffer;
    el.classList.remove('is-hidden');
  }
  if (digitTimer !== null) window.clearTimeout(digitTimer);
  digitTimer = window.setTimeout(() => {
    const num = Number(state.digitBuffer);
    state.digitBuffer = '';
    el?.classList.add('is-hidden');
    const match = getVisibleChannels().find((c) => c.number === num);
    if (match) {
      void openPlayer(match, state.playerPlaylist);
    } else {
      showToast(`No channel #${num}`);
    }
  }, 1100);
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
    const editing = isEditableElement(active);

    // Let users type freely in inputs (phone, OTP, search, API version) except Arrow Up/Down & Back.
    if (editing && (action === 'left' || action === 'right' || action === 'digit' || action === 'play_pause' || action === 'unknown')) {
      return;
    }
    if (editing && e.key === 'Backspace') {
      return;
    }

    if (action === 'unknown') return;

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
            renderCenterPlayerOsd(state.playerStatus === 'paused', true);
            resetOsdAutoHide(true);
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

    // Browse mode deterministic jumps for Live TV nav rail, categories & view toggle.
    if (state.tab === 'live') {
      const cur = getActiveFocusable();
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
      if (action === 'down' && cur?.id === 'btn-toggle-view') {
        const target =
          document.querySelector<HTMLElement>('.pane-list [data-focusable="true"]') ||
          document.querySelector<HTMLElement>('.cat-pill.is-selected');
        if (target) {
          e.preventDefault();
          focusElement(target);
          return;
        }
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
