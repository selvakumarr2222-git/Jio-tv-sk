import Hls from 'hls.js';
import { normalizeLanguageName } from '../api/constants';
import {
  extractHdneaToken,
  isJioStreamHost,
  isPartnerStream,
  replaceHdneaToken,
} from '../api/streamCache';
import type { StreamSource } from '../api/types';
import { loadPreferredAudioLang, logDiag, logDiagDebug, type StreamQuality } from '../platform/storage';
import { setScreenSaverEnabled } from '../platform/tizen';
import { AvPlayAdapter, hasForbiddenBrowserHeaders, isAvPlayAvailable } from './avplay';

export interface QualityOption {
  id: string;
  label: string;
  height: number;
  bandwidth: number;
}

export interface AudioTrackOption {
  id: string;
  label: string;
  language: string;
}

export type PlayerStatus = 'idle' | 'loading' | 'playing' | 'paused' | 'error';

export interface PlayerCallbacks {
  onStatus: (status: PlayerStatus, detail?: string) => void;
  onTracks?: (qualities: QualityOption[], audioTracks: AudioTrackOption[]) => void;
  onEngineInfo?: (info: string) => void;
  onTokenExpired?: (channelId: number, reason: string) => boolean;
  onStreamStall?: (channelId: number, reason: string) => boolean;
  onFatalPlaybackError?: (channelId: number, reason: string, isGone: boolean) => boolean;
}

const FORBIDDEN_XHR_HEADERS = new Set([
  'user-agent',
  'origin',
  'referer',
  'cookie',
  'host',
  'content-length',
]);

// Only attach Jio auth headers on manifests & AES-128 keys — NEVER on .ts/.m4s media segments,
// because extra custom headers trigger slow CORS OPTIONS preflights on every segment request.
function needsAuthHeaders(url: string, isExternal: boolean): boolean {
  if (/\.(ts|m4s|mp4|aac|cmfv|cmfa)(\?|$)/i.test(url)) return false;
  if (isExternal) return true;
  if (!/jio\.com|jiotv/i.test(url)) return false;
  return true;
}

function getHlsErrorUrl(data: {
  url?: string;
  frag?: { url?: string };
  context?: { url?: string };
}): string {
  return data.frag?.url || data.context?.url || data.url || '';
}

function safeShortUrl(raw: string): string {
  if (!raw) return '';
  try {
    const u = new URL(raw);
    return `${u.protocol}//${u.host}${u.pathname}`;
  } catch {
    return raw.split('?')[0].slice(0, 180);
  }
}

interface ShakaPreloadManager {
  destroy: () => Promise<unknown>;
  waitForFinish?: () => Promise<unknown>;
}

// Minimal type facade for shaka-player dynamic import so strict TS builds stay clean across versions.
interface ShakaPlayerInstance {
  attach: (video: HTMLVideoElement) => Promise<void>;
  unload?: (initializeMediaSource?: boolean, keepAdManager?: boolean, isSwitchingContent?: boolean) => Promise<void>;
  destroy: () => Promise<void>;
  configure: (config: Record<string, unknown>) => void;
  getNetworkingEngine: () => {
    clearAllRequestFilters?: () => void;
    registerRequestFilter: (
      fn: (type: number, request: { uris: string[]; headers: Record<string, string> }) => void,
    ) => void;
  } | null;
  preload?: (
    assetUri: string,
    startTime?: number | null,
    mimeType?: string | null,
    config?: Record<string, unknown> | null,
  ) => Promise<ShakaPreloadManager | null>;
  load: (
    assetUriOrPreloader: string | ShakaPreloadManager,
    startTime?: number | null,
    mimeType?: string,
  ) => Promise<void>;
  getVariantTracks: () => Array<{
    id: number;
    height?: number;
    bandwidth?: number;
    language?: string;
    label?: string;
    active?: boolean;
  }>;
  selectVariantTrack: (track: unknown, clearBuffer?: boolean) => void;
  getAudioTracks?: () => Array<{
    id?: number;
    language?: string;
    label?: string | null;
    active?: boolean;
    primary?: boolean;
  }>;
  selectAudioTrack?: (audioTrack: unknown, safeMargin?: number) => void;
  selectAudioLanguage?: (lang: string) => void;
  addEventListener: (name: string, fn: (ev: { detail?: { code?: number; category?: number; message?: string; data?: unknown[] } }) => void) => void;
}

interface ShakaModule {
  polyfill?: { installAll?: () => void };
  Player?: {
    new (): ShakaPlayerInstance;
    isBrowserSupported?: () => boolean;
  };
  net?: {
    NetworkingEngine?: {
      RequestType?: {
        LICENSE?: number;
        MANIFEST?: number;
        SEGMENT?: number;
      };
    };
  };
}

let cachedHardwareRobustness: { video: string; audio: string } | null = null;

async function detectWidevineRobustness(): Promise<{ video: string; audio: string }> {
  if (cachedHardwareRobustness) return cachedHardwareRobustness;
  if (typeof navigator.requestMediaKeySystemAccess === 'function') {
    for (const level of ['HW_SECURE_DECODE', 'HW_SECURE_CRYPTO']) {
      try {
        await navigator.requestMediaKeySystemAccess('com.widevine.alpha', [
          {
            initDataTypes: ['cenc'],
            videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"', robustness: level }],
            audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"', robustness: 'SW_SECURE_CRYPTO' }],
          },
        ]);
        cachedHardwareRobustness = { video: level, audio: 'SW_SECURE_CRYPTO' };
        return cachedHardwareRobustness;
      } catch {
        // Fall through to lower robustness level.
      }
    }
  }
  cachedHardwareRobustness = { video: 'SW_SECURE_CRYPTO', audio: 'SW_SECURE_CRYPTO' };
  return cachedHardwareRobustness;
}

export class DualStreamPlayer {
  private video: HTMLVideoElement;
  private cb: PlayerCallbacks;
  private hls: Hls | null = null;
  private shaka: ShakaPlayerInstance | null = null;
  private shakaMod: ShakaModule | null = null;
  private avplay: AvPlayAdapter;
  private activeKind: 'hls' | 'dash' | 'native' | 'avplay' | 'none' = 'none';
  private preferredQuality: StreamQuality = 'auto';
  private activeQualityId = 'auto';
  private activeAudioId = '';
  private currentSource: StreamSource | null = null;
  private latestHdneaToken = '';
  private waitingTimer: number | null = null;
  private watchdogInterval: number | null = null;
  private lastProgressTime = -1;
  private lastProgressAt = 0;
  private hasPlayedOnce = false;
  private hlsNetworkRecoveries = 0;
  private lastMediaErrorAt = 0;
  private autoAudioApplied = false;
  private triedAvPlay = false;
  private alternateIdx = 0;
  private loadStartedAt = 0;
  private loadSeq = 0;
  // In-memory fast-zap caches: Shaka PreloadManagers for live DASH & raw .m3u8 text for HLS.
  private readonly shakaPreloads = new Map<number, { mgr: ShakaPreloadManager; url: string; ts: number }>();
  private readonly hlsManifestCache = new Map<string, { data: string; ts: number }>();
  private readonly licenseHeadersByUrl = new Map<string, Record<string, string>>();

  constructor(video: HTMLVideoElement, callbacks: PlayerCallbacks) {
    this.video = video;
    this.cb = callbacks;
    this.avplay = new AvPlayAdapter(
      (status, detail) => {
        if (this.activeKind !== 'avplay') return;
        if (status === 'playing') {
          setScreenSaverEnabled(false);
          const avTracks = this.avplay.getAudioTracks();
          if (avTracks.length > 0) {
            this.maybeApplyPreferredAudio(avTracks);
            if (!this.activeAudioId) this.activeAudioId = avTracks[0].id;
            this.cb.onTracks?.([{ id: 'auto', label: 'Auto', height: 0, bandwidth: 0 }], avTracks);
          }
        }
        this.cb.onStatus(status, detail);
      },
      (detail) => {
        if (this.activeKind !== 'avplay' || !this.currentSource) return;
        this.activeKind = 'none';
        if (this.tryNextAlternate(this.loadSeq)) return;
        this.cb.onStatus('error', detail);
      },
    );

    this.video.addEventListener('playing', () => {
      this.clearWaitingTimer();
      if (!this.hasPlayedOnce && this.loadStartedAt > 0 && this.currentSource) {
        const ms = Date.now() - this.loadStartedAt;
        logDiag('info', 'ZAP_TIME', `First frame in ${ms}ms (${this.activeKind.toUpperCase()})`);
      }
      this.hasPlayedOnce = true;
      this.hlsNetworkRecoveries = 0;
      this.lastProgressTime = this.video.currentTime;
      this.lastProgressAt = Date.now();
      setScreenSaverEnabled(false);
      this.cb.onStatus('playing');
    });
    this.video.addEventListener('canplay', () => {
      if (!this.video.paused) this.clearWaitingTimer();
    });
    this.video.addEventListener('pause', () => {
      this.clearWaitingTimer();
      if (this.currentSource && !this.video.ended) {
        this.cb.onStatus('paused');
      }
    });
    this.video.addEventListener('error', () => {
      const err = this.video.error;
      if (!err) return;
      logDiag(
        'error',
        'VIDEO',
        `MediaError code=${err.code}${err.message ? ` (${err.message})` : ''} readyState=${this.video.readyState} networkState=${this.video.networkState}`,
      );
    });

    // Debounce waiting spinner so tiny 100-400ms live frame jitters don't flash "Buffering…".
    this.video.addEventListener('waiting', () => {
      if (!this.currentSource || this.video.paused) return;
      logDiagDebug('VIDEO', `waiting (readyState=${this.video.readyState})`);
      this.clearWaitingTimer();
      this.waitingTimer = window.setTimeout(() => {
        if (this.currentSource && !this.video.paused && this.video.readyState < 3) {
          this.cb.onStatus('loading', 'Buffering…');
        }
      }, 550);
    });
  }

  /** Seamlessly swaps the __hdnea__ token for all subsequent manifest/segment/key requests (zero reload!). */
  public updateStreamToken(urlOrToken: string): boolean {
    const token = urlOrToken.includes('__hdnea__=') || urlOrToken.includes('hdnea=')
      ? extractHdneaToken(urlOrToken)
      : urlOrToken;
    if (!token || token === this.latestHdneaToken) return false;
    this.latestHdneaToken = token;
    if (this.currentSource) {
      this.currentSource = {
        ...this.currentSource,
        url: replaceHdneaToken(this.currentSource.url, token),
      };
    }
    logDiag('info', 'TOKEN', 'Updated live stream token in-flight (no reload).');
    return true;
  }

  private startWatchdog(channelId: number, seq: number): void {
    this.stopWatchdog();
    this.lastProgressTime = this.video.currentTime;
    this.lastProgressAt = Date.now();
    this.watchdogInterval = window.setInterval(() => {
      if (seq !== this.loadSeq || !this.currentSource || this.video.paused) {
        this.lastProgressAt = Date.now();
        return;
      }
      const cur = this.video.currentTime;
      if (Math.abs(cur - this.lastProgressTime) > 0.05) {
        this.lastProgressTime = cur;
        this.lastProgressAt = Date.now();
        return;
      }
      const stalledFor = Date.now() - this.lastProgressAt;
      const limit = this.hasPlayedOnce ? 7500 : 14000;
      if (stalledFor >= limit) {
        this.lastProgressAt = Date.now();
        logDiag('warn', 'WATCHDOG', `Stream stalled for ${Math.round(stalledFor / 1000)}s — recovering.`);
        if (this.hls) {
          try {
            this.hls.startLoad();
          } catch {
            // Fall through to full reopen callback.
          }
        }
        this.cb.onStreamStall?.(channelId, 'Stream stalled');
      }
    }, 2000);
  }

  private stopWatchdog(): void {
    if (this.watchdogInterval !== null) {
      window.clearInterval(this.watchdogInterval);
      this.watchdogInterval = null;
    }
  }

  private clearWaitingTimer(): void {
    if (this.waitingTimer !== null) {
      window.clearTimeout(this.waitingTimer);
      this.waitingTimer = null;
    }
  }

  public isPaused(): boolean {
    if (this.activeKind === 'avplay') return this.avplay.isPaused();
    return this.video.paused;
  }

  public getActiveQualityId(): string {
    return this.activeQualityId;
  }

  public getActiveAudioId(): string {
    return this.activeAudioId;
  }

  public setPreferredQuality(q: StreamQuality): void {
    this.preferredQuality = q;
    this.applyQuality(q);
  }

  private tryAvPlayFallback(source: StreamSource, reason: string): boolean {
    if (this.triedAvPlay || source.kind !== 'hls' || !isAvPlayAvailable()) return false;
    this.triedAvPlay = true;
    logDiag('warn', 'AVPLAY', `Trying Samsung AVPlay fallback (${reason})`);
    if (this.hls) {
      try {
        this.hls.destroy();
      } catch {
        // Ignore teardown error.
      }
      this.hls = null;
    }
    this.clearWaitingTimer();
    this.stopWatchdog();
    this.video.pause();
    this.video.removeAttribute('src');
    this.activeKind = 'avplay';
    this.cb.onEngineInfo?.('Samsung AVPlay (native)');
    const started = this.avplay.openAndPlay(source.url, source.headers);
    if (!started) {
      this.activeKind = 'none';
      return false;
    }
    return true;
  }

  private tryNextAlternate(seq: number): boolean {
    const src = this.currentSource;
    const alts = src?.alternateStreams;
    if (!src || !alts || this.alternateIdx >= alts.length) return false;
    const next = alts[this.alternateIdx];
    this.alternateIdx += 1;
    logDiag('warn', 'ADDON', `Trying alternate stream #${this.alternateIdx}/${alts.length} (${safeShortUrl(next.url)})`);
    const nextSource: StreamSource = {
      ...src,
      kind: next.kind,
      url: next.url,
      headers: next.headers,
    };
    this.triedAvPlay = false;
    this.currentSource = nextSource;
    if (nextSource.kind === 'dash') {
      void this.loadDashShaka(nextSource, seq);
    } else {
      void this.loadHls(nextSource, seq);
    }
    return true;
  }

  /**
   * Background fast-zap preloader:
   * - For live DASH when Shaka is active: uses Shaka v5 native PreloadManager (pre-fetches MPD + init segment).
   * - For HLS: fetches the .m3u8 playlist text into RAM so TokenAwareHlsLoader serves it in 0 ms.
   */
  public preloadStream(source: StreamSource): void {
    if (source.isCatchup || !source.url) return;
    if (source.kind === 'dash' && this.shaka && typeof this.shaka.preload === 'function') {
      const existing = this.shakaPreloads.get(source.channelId);
      if (existing && existing.url === source.url && Date.now() - existing.ts < 45_000) {
        return;
      }
      if (existing) {
        void existing.mgr.destroy().catch(() => {});
        this.shakaPreloads.delete(source.channelId);
      }
      // Keep at most 2 preloaded DASH managers in RAM (+1 / -1) so TV memory stays light.
      while (this.shakaPreloads.size >= 2) {
        const oldestKey = this.shakaPreloads.keys().next().value;
        if (oldestKey === undefined) break;
        const old = this.shakaPreloads.get(oldestKey);
        this.shakaPreloads.delete(oldestKey);
        if (old) void old.mgr.destroy().catch(() => {});
      }
      if (source.licenseUrl) {
        this.licenseHeadersByUrl.set(source.licenseUrl, source.headers);
      }
      const shakaPlayer = this.shaka;
      void (async () => {
        try {
          const robustness = await detectWidevineRobustness();
          if (this.shaka !== shakaPlayer) return;
          const drmCfg: Record<string, unknown> = source.licenseUrl
            ? {
                servers: { 'com.widevine.alpha': source.licenseUrl },
                advanced: {
                  'com.widevine.alpha': {
                    videoRobustness: [robustness.video],
                    audioRobustness: [robustness.audio],
                  },
                },
              }
            : {};
          const mimeHint = /\.mpd(\?|$)/i.test(source.url) ? 'application/dash+xml' : null;
          const mgr = await shakaPlayer.preload?.(source.url, null, mimeHint, { drm: drmCfg });
          if (mgr) {
            this.shakaPreloads.set(source.channelId, { mgr, url: source.url, ts: Date.now() });
            logDiagDebug('PRELOAD', `Shaka preloaded ch#${source.channelId} (MPD + init ready)`);
          }
        } catch {
          // Ignore silent preload error so active playback is never affected.
        }
      })();
      return;
    }

    if (source.kind === 'hls' && typeof fetch === 'function') {
      const hit = this.hlsManifestCache.get(source.url);
      if (hit && Date.now() - hit.ts < 20_000) return;
      void fetch(source.url, { method: 'GET', credentials: 'omit' })
        .then(async (res) => {
          if (!res.ok) return;
          const text = await res.text();
          if (text.includes('#EXTM3U')) {
            this.hlsManifestCache.set(source.url, { data: text, ts: Date.now() });
            while (this.hlsManifestCache.size > 6) {
              const firstKey = this.hlsManifestCache.keys().next().value;
              if (firstKey === undefined) break;
              this.hlsManifestCache.delete(firstKey);
            }
            logDiagDebug('PRELOAD', `HLS manifest cached (${text.length}B) for ch#${source.channelId}`);
          }
        })
        .catch(() => {
          // Ignore CORS/network errors on silent prefetch.
        });
    }
  }

  public async load(source: StreamSource): Promise<void> {
    const seq = ++this.loadSeq;
    const reuseWarmShaka = source.kind === 'dash' && this.shaka !== null && this.activeKind === 'dash';
    await this.stop(reuseWarmShaka);
    if (seq !== this.loadSeq) return;

    this.currentSource = source;
    this.loadStartedAt = Date.now();
    this.latestHdneaToken = extractHdneaToken(source.url) || '';
    this.hasPlayedOnce = false;
    this.hlsNetworkRecoveries = 0;
    this.lastMediaErrorAt = 0;
    this.autoAudioApplied = false;
    this.triedAvPlay = false;
    this.alternateIdx = 0;
    this.activeQualityId = this.preferredQuality !== 'auto' ? this.preferredQuality : 'auto';
    this.activeAudioId = '';
    this.cb.onStatus('loading', source.kind === 'dash' ? 'Opening DASH stream…' : 'Opening HLS stream…');

    const isExternal = source.sourceType === 'iptv' || source.sourceType === 'addon';
    // When an external/addon HLS stream requires User-Agent/Referer/Cookie headers (blocked by Chromium XHR),
    // go straight to Samsung's native AVPlay when running on TV.
    if (isExternal && source.kind === 'hls' && hasForbiddenBrowserHeaders(source.headers) && isAvPlayAvailable()) {
      if (this.tryAvPlayFallback(source, 'forbidden browser headers present')) return;
    }

    this.startWatchdog(source.channelId, seq);

    if (source.kind === 'dash') {
      await this.loadDashShaka(source, seq);
    } else {
      await this.loadHls(source, seq);
    }
  }

  private async loadHls(source: StreamSource, seq: number): Promise<void> {
    this.activeKind = 'hls';
    const isPartner = isPartnerStream(source.url);
    const isExternal = source.sourceType === 'iptv' || source.sourceType === 'addon';
    this.cb.onEngineInfo?.(isPartner ? 'hls.js (partner live buffer)' : 'hls.js (resilient live)');

    if (!Hls.isSupported()) {
      if (this.tryAvPlayFallback(source, 'hls.js unsupported')) return;
      this.activeKind = 'native';
      this.cb.onEngineInfo?.('Native <video> HLS');
      this.video.src = source.url;
      await this.safePlay();
      return;
    }

    const BaseLoader = Hls.DefaultConfig.loader;
    const getToken = (): string => this.latestHdneaToken;
    const manifestCache = this.hlsManifestCache;
    // Rewrite outgoing Jio manifest/segment/key URLs with the newest refreshed __hdnea__ token,
    // and serve pre-fetched live .m3u8 manifests straight from RAM in 0 ms!
    class TokenAwareHlsLoader extends BaseLoader {
      override load(
        context: Parameters<InstanceType<typeof BaseLoader>['load']>[0],
        config: Parameters<InstanceType<typeof BaseLoader>['load']>[1],
        callbacks: Parameters<InstanceType<typeof BaseLoader>['load']>[2],
      ): void {
        const tok = getToken();
        if (tok && isJioStreamHost(context.url)) {
          context.url = replaceHdneaToken(context.url, tok);
        }
        const cached = manifestCache.get(context.url);
        if (cached && Date.now() - cached.ts < 20_000) {
          manifestCache.delete(context.url);
          const now = performance.now();
          logDiagDebug('PRELOAD', 'HLS RAM manifest cache HIT (0ms)');
          window.setTimeout(() => {
            callbacks.onSuccess(
              { url: context.url, data: cached.data },
              {
                aborted: false,
                loaded: cached.data.length,
                retry: 0,
                total: cached.data.length,
                chunkCount: 1,
                bwEstimate: 4_000_000,
                loading: { start: now, first: now, end: now },
                parsing: { start: 0, end: 0 },
                buffering: { start: 0, first: 0, end: 0 },
              },
              context,
              null,
            );
          }, 0);
          return;
        }
        super.load(context, config, callbacks);
      }
    }

    const hls = new Hls({
      enableWorker: true,
      enableSoftwareAES: true,
      lowLatencyMode: false,
      startFragPrefetch: true,
      liveDurationInfinity: true,
      liveSyncDurationCount: isExternal ? 3 : isPartner ? 3 : 2,
      liveMaxLatencyDurationCount: isExternal ? 18 : 14,
      maxBufferLength: isExternal ? 45 : 36,
      maxMaxBufferLength: 90,
      backBufferLength: 20,
      highBufferWatchdogPeriod: 2,
      maxBufferHole: 0.8,
      nudgeOffset: 0.25,
      nudgeMaxRetry: 12,
      fragLoadingMaxRetry: isExternal ? 5 : 6,
      fragLoadingRetryDelay: 250,
      fragLoadingTimeOut: isPartner ? 8000 : 12000,
      levelLoadingMaxRetry: isExternal ? 3 : 6,
      levelLoadingRetryDelay: 250,
      manifestLoadingMaxRetry: isExternal ? 3 : 6,
      manifestLoadingRetryDelay: 250,
      manifestLoadingTimeOut: isPartner ? 8000 : 11000,
      loader: TokenAwareHlsLoader,
      // Moderate initial estimate so the first video chunk downloads fast, then ramps to full HD cleanly.
      abrEwmaDefaultEstimate: 1_500_000,
      abrBandWidthUpFactor: 0.85,
      abrBandWidthFactor: 0.85,
      abrEwmaFastLive: 3.0,
      abrEwmaSlowLive: 12.0,
      xhrSetup: (xhr, url) => {
        if (!needsAuthHeaders(url, isExternal)) return;
        for (const [k, v] of Object.entries(source.headers)) {
          if (!v || FORBIDDEN_XHR_HEADERS.has(k.toLowerCase())) continue;
          try {
            xhr.setRequestHeader(k, v);
          } catch {
            // Ignore restricted header.
          }
        }
      },
    });

    this.hls = hls;

    hls.on(Hls.Events.MANIFEST_PARSED, () => {
      if (seq !== this.loadSeq || this.hls !== hls) return;
      if (this.preferredQuality !== 'auto' && hls.levels.length > 0) {
        const sorted = hls.levels
          .map((l, idx) => ({ idx, h: l.height || 0 }))
          .sort((a, b) => b.h - a.h);
        const pick =
          this.preferredQuality === 'high'
            ? sorted[0]
            : this.preferredQuality === 'low'
              ? sorted[sorted.length - 1]
              : sorted[Math.floor(sorted.length / 2)];
        hls.startLevel = pick.idx;
        hls.currentLevel = pick.idx;
        this.activeQualityId = String(pick.idx);
      }
      this.emitHlsTracks();
      void this.safePlay();
    });

    hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => {
      if (seq !== this.loadSeq || this.hls !== hls) return;
      this.emitHlsTracks();
    });

    hls.on(Hls.Events.ERROR, (_ev, data) => {
      if (seq !== this.loadSeq || this.hls !== hls) return;
      const errUrl = safeShortUrl(getHlsErrorUrl(data));
      if (!data.fatal) {
        logDiagDebug(
          'HLS_WARN',
          `${data.details || 'non-fatal'} (HTTP ${data.response?.code ?? 'N/A'}) — ${errUrl}`,
        );
        return;
      }
      const status = data.response?.code;
      const detail = data.details || 'HLS error';
      const bodySnippet =
        typeof data.response?.text === 'string' && data.response.text.trim()
          ? ` | body=${data.response.text.trim().slice(0, 140).replace(/\s+/g, ' ')}`
          : '';
      logDiag('error', 'HLS', `${detail} (HTTP ${status ?? 'N/A'}) — ${errUrl}${bodySnippet}`);

      if (data.type === Hls.ErrorTypes.NETWORK_ERROR && (status === 403 || status === 410)) {
        if (!isExternal && this.cb.onTokenExpired?.(source.channelId, `HTTP ${status}`)) {
          return;
        }
        // On Tizen TV, Samsung AVPlay avoids Chromium Origin/CORS blocks on external/addon HLS streams!
        if (isExternal && status === 403 && this.tryAvPlayFallback(source, `${detail} HTTP 403`)) {
          return;
        }
        if (isExternal && this.tryNextAlternate(seq)) {
          return;
        }
        if (isExternal) {
          this.cb.onStatus(
            'error',
            status === 403
              ? 'Server rejected this addon/IPTV stream (HTTP 403). It may require a specific Referer/User-Agent, be geo-blocked, or have an expired token.'
              : 'Addon/IPTV stream is no longer available (HTTP 410).',
          );
          return;
        }
        if (this.cb.onFatalPlaybackError?.(source.channelId, `HTTP ${status}`, status === 410)) {
          return;
        }
        this.cb.onStatus(
          'error',
          `Stream/key rejected (HTTP ${status}). On Tizen, Jio's key server often blocks the browser Origin header — a local .NET 8 proxy (.tpk) solves this.`,
        );
        return;
      }

      if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
        const now = Date.now();
        if (now - this.lastMediaErrorAt < 15000) {
          logDiag('warn', 'HLS', 'Repeated media error — swapping audio codec & recovering.');
          hls.swapAudioCodec();
        }
        this.lastMediaErrorAt = now;
        hls.recoverMediaError();
        return;
      }

      // Soft network recovery before tearing down playback.
      const isGone = status === 404 || status === 410;
      if (isExternal && data.type === Hls.ErrorTypes.NETWORK_ERROR && !isGone && (!status || status === 0)) {
        if (this.tryAvPlayFallback(source, `${detail} CORS/network`)) {
          return;
        }
      }
      if (data.type === Hls.ErrorTypes.NETWORK_ERROR && !isGone && this.hlsNetworkRecoveries < 2) {
        this.hlsNetworkRecoveries += 1;
        logDiag('warn', 'HLS', `Soft network recovery #${this.hlsNetworkRecoveries} via startLoad()`);
        hls.startLoad();
        return;
      }

      if (isExternal && this.tryNextAlternate(seq)) {
        return;
      }
      if (this.cb.onFatalPlaybackError?.(source.channelId, `${detail}${status ? ` (HTTP ${status})` : ''}`, isGone)) {
        return;
      }
      this.cb.onStatus('error', `Playback error: ${detail}${status ? ` (HTTP ${status})` : ''}`);
    });

    hls.loadSource(source.url);
    hls.attachMedia(this.video);
  }

  private async loadDashShaka(source: StreamSource, seq: number): Promise<void> {
    this.activeKind = 'dash';
    const isPartner = isPartnerStream(source.url);
    this.cb.onEngineInfo?.(source.licenseUrl ? 'Shaka Player (DASH + Widevine)' : 'Shaka Player (DASH)');

    try {
      if (!this.shakaMod) {
        const mod = (await import('shaka-player')) as unknown as { default?: ShakaModule } & ShakaModule;
        const shaka = mod.default?.Player ? mod.default : mod;
        shaka.polyfill?.installAll?.();
        this.shakaMod = shaka;
      }
      if (seq !== this.loadSeq) return;
      const shaka = this.shakaMod;

      if (!shaka.Player?.isBrowserSupported?.()) {
        this.cb.onStatus('error', 'DASH/EME playback is not supported in this browser runtime.');
        return;
      }

      let player = this.shaka;
      let isWarmReuse = false;
      if (!player) {
        player = new shaka.Player();
        this.shaka = player;
        await player.attach(this.video);
        if (seq !== this.loadSeq) return;

        player.addEventListener('error', (ev) => {
          if (this.shaka !== player || !this.currentSource) return;
          const code = ev.detail?.code;
          const cat = ev.detail?.category;
          const msg = ev.detail?.message || 'Shaka playback error';
          const failUri = Array.isArray(ev.detail?.data) && typeof ev.detail.data[0] === 'string'
            ? safeShortUrl(ev.detail.data[0])
            : '';
          const httpStatus = Array.isArray(ev.detail?.data) ? Number(ev.detail?.data[1]) : 0;
          logDiag(
            'error',
            'SHAKA',
            `Code ${code}${cat !== undefined ? ` cat=${cat}` : ''}${httpStatus >= 100 ? ` HTTP=${httpStatus}` : ''}: ${msg}${failUri ? ` — ${failUri}` : ''}`,
          );
          if (code === 1001 && (httpStatus === 403 || httpStatus === 410)) {
            if (this.cb.onTokenExpired?.(this.currentSource.channelId, `Shaka 1001 / HTTP ${httpStatus}`)) {
              return;
            }
          }
          if (code === 6001) {
            this.cb.onStatus(
              'error',
              'Widevine CDM unavailable on this origin (Shaka 6001). Test inside the signed Tizen .wgt on TV or relay via a local HTTPS proxy.',
            );
            return;
          }
          if (code === 6007 || code === 6008) {
            if (this.cb.onTokenExpired?.(this.currentSource.channelId, `Shaka ${code}`)) {
              return;
            }
            this.cb.onStatus(
              'error',
              `Widevine license request rejected (Shaka ${code}). Jio may require stripped Origin/User-Agent headers via a local .NET 8 relay.`,
            );
            return;
          }
          if (
            (code === 1001 || code === 1002 || code === 1003 || code === 3016) &&
            this.hasPlayedOnce &&
            this.cb.onStreamStall?.(this.currentSource.channelId, `Shaka ${code}`)
          ) {
            return;
          }
          const isGone = httpStatus === 404 || httpStatus === 410;
          const fullMsg = `DASH error (code ${code ?? '?'}${httpStatus >= 100 ? ` · HTTP ${httpStatus}` : ''}): ${msg}`;
          if (this.cb.onFatalPlaybackError?.(this.currentSource.channelId, fullMsg, isGone)) {
            return;
          }
          this.cb.onStatus('error', fullMsg);
        });
      } else {
        isWarmReuse = true;
      }

      const drmConfig: Record<string, unknown> = {};
      if (source.licenseUrl) {
        const robustness = await detectWidevineRobustness();
        if (seq !== this.loadSeq) return;
        this.cb.onEngineInfo?.(
          `Shaka DASH (${robustness.video.startsWith('HW') ? 'HW DRM' : 'SW DRM'}${isWarmReuse ? ' · warm' : ''})`,
        );
        drmConfig.servers = { 'com.widevine.alpha': source.licenseUrl };
        drmConfig.advanced = {
          'com.widevine.alpha': {
            videoRobustness: [robustness.video],
            audioRobustness: [robustness.audio],
          },
        };
      } else if (isWarmReuse) {
        this.cb.onEngineInfo?.('Shaka Player (DASH · warm)');
      }

      if (source.licenseUrl) {
        this.licenseHeadersByUrl.set(source.licenseUrl, source.headers);
      }

      player.configure({
        drm: drmConfig,
        manifest: {
          dash: {
            enableFastSwitching: true,
            autoCorrectDrift: true,
            ignoreMinBufferTime: true,
            ignoreSuggestedPresentationDelay: true,
          },
        },
        abr: {
          enabled: true,
          defaultBandwidthEstimate: 1_200_000,
          bandwidthUpgradeTarget: 0.82,
          bandwidthDowngradeTarget: 0.95,
          switchInterval: 4,
          minBufferAheadToUpgrade: 3,
          clearBufferSwitch: false,
        },
        streaming: {
          bufferingGoal: isPartner ? 36 : 32,
          rebufferingGoal: 0.5,
          bufferBehind: 20,
          ignoreTextStreamFailures: true,
          disableTextPrefetch: true,
          segmentPrefetchLimit: 3,
          stallEnabled: true,
          stallThreshold: 1.5,
          stallSkip: 0.5,
          safeSeekEndOffset: 0.5,
          liveSync: {
            enabled: true,
            targetLatency: isPartner ? 18 : 10,
            targetLatencyTolerance: 1.5,
            maxPlaybackRate: 1.005,
            minPlaybackRate: 0.995,
          },
          retryParameters: {
            maxAttempts: isPartner ? 4 : 6,
            baseDelay: 200,
            backoffFactor: 1.5,
            timeout: isPartner ? 8000 : 12000,
          },
        },
      });

      const netEngine = player.getNetworkingEngine();
      netEngine?.clearAllRequestFilters?.();
      const licenseType = shaka.net?.NetworkingEngine?.RequestType?.LICENSE ?? 2;
      netEngine?.registerRequestFilter((type, request) => {
        const tok = this.latestHdneaToken;
        if (tok && type !== licenseType && Array.isArray(request.uris)) {
          request.uris = request.uris.map((u) => (isJioStreamHost(u) ? replaceHdneaToken(u, tok) : u));
        }
        if (type === licenseType) {
          const uri = Array.isArray(request.uris) ? request.uris[0] : '';
          const hdrs = (uri && this.licenseHeadersByUrl.get(uri)) || source.headers;
          for (const [k, v] of Object.entries(hdrs)) {
            if (!v || FORBIDDEN_XHR_HEADERS.has(k.toLowerCase())) continue;
            request.headers[k] = v;
          }
        }
      });

      const mimeHint = /\.mpd(\?|$)/i.test(source.url) ? 'application/dash+xml' : undefined;
      const pre = this.shakaPreloads.get(source.channelId);
      if (pre) {
        this.shakaPreloads.delete(source.channelId);
      }
      if (pre && pre.url === source.url && Date.now() - pre.ts < 45_000) {
        logDiag('info', 'PRELOAD', `Shaka PreloadManager HIT for ch#${source.channelId}!`);
        try {
          await player.load(pre.mgr);
        } catch {
          void pre.mgr.destroy().catch(() => {});
          await player.load(source.url, undefined, mimeHint);
        }
      } else {
        if (pre) void pre.mgr.destroy().catch(() => {});
        await player.load(source.url, undefined, mimeHint);
      }
      if (seq !== this.loadSeq) return;
      if (this.preferredQuality !== 'auto') {
        this.applyQuality(this.preferredQuality);
      }
      this.emitShakaTracks();
      await this.safePlay();
    } catch (err) {
      if (seq !== this.loadSeq) return;
      const shakaErr = err as { code?: number; data?: unknown[]; message?: string };
      const code = shakaErr?.code;
      const httpStatus = Array.isArray(shakaErr?.data) ? Number(shakaErr.data[1]) : 0;
      const baseMsg = shakaErr?.message || (err as Error).message || 'Failed to start DASH stream';
      const msg =
        httpStatus >= 100 && !baseMsg.includes(`HTTP ${httpStatus}`)
          ? `${baseMsg} (HTTP ${httpStatus})`
          : baseMsg;
      logDiag('error', 'SHAKA', msg);
      if (code === 1001 && (httpStatus === 403 || httpStatus === 410)) {
        if (this.cb.onTokenExpired?.(source.channelId, `Shaka 1001 / HTTP ${httpStatus}`)) {
          return;
        }
      }
      if (this.cb.onFatalPlaybackError?.(source.channelId, msg, httpStatus === 404 || httpStatus === 410 || /404|410/.test(msg))) {
        return;
      }
      this.cb.onStatus('error', msg);
    }
  }

  private async safePlay(): Promise<void> {
    try {
      await this.video.play();
    } catch (err) {
      const name = (err as { name?: string }).name || '';
      // Benign interruption when zapping channels quickly.
      if (name === 'AbortError') return;
      logDiag('warn', 'PLAYER', `play() rejected: ${name}`);
      if (name === 'NotAllowedError') {
        this.cb.onStatus('paused', 'Press OK to start playback');
      }
    }
  }

  private maybeApplyPreferredAudio(tracks: AudioTrackOption[]): void {
    if (this.autoAudioApplied || tracks.length <= 1) return;
    const pref = loadPreferredAudioLang();
    if (!pref) return;
    const target = tracks.find(
      (t) =>
        normalizeLanguageName(t.language) === pref ||
        normalizeLanguageName(t.label) === pref,
    );
    if (target) {
      this.autoAudioApplied = true;
      this.selectAudioTrack(target.id);
    }
  }

  private emitHlsTracks(): void {
    if (!this.hls || !this.cb.onTracks) return;
    const qualities: QualityOption[] = [
      { id: 'auto', label: 'Auto', height: 0, bandwidth: 0 },
      ...this.hls.levels
        .map((lvl, idx) => ({
          id: String(idx),
          label: lvl.height ? `${lvl.height}p` : `${Math.round((lvl.bitrate || 0) / 1000)} kbps`,
          height: lvl.height || 0,
          bandwidth: lvl.bitrate || 0,
        }))
        .sort((a, b) => b.height - a.height),
    ];

    const audioTracks: AudioTrackOption[] = (this.hls.audioTracks || []).map((t, idx) => ({
      id: String(idx),
      label: t.name || t.lang || `Audio ${idx + 1}`,
      language: t.lang || '',
    }));

    this.maybeApplyPreferredAudio(audioTracks);
    if (!this.activeAudioId && audioTracks.length > 0) {
      const idx = this.hls.audioTrack >= 0 ? this.hls.audioTrack : 0;
      this.activeAudioId = audioTracks[idx]?.id || audioTracks[0].id;
    }
    this.cb.onTracks(qualities, audioTracks);
  }

  private emitShakaTracks(): void {
    if (!this.shaka || !this.cb.onTracks) return;
    const variants = this.shaka.getVariantTracks();
    const seenHeights = new Map<number, QualityOption>();
    const seenLangs = new Map<string, AudioTrackOption>();

    for (const v of variants) {
      const h = v.height || 0;
      if (h > 0 && !seenHeights.has(h)) {
        seenHeights.set(h, {
          id: String(v.id),
          label: `${h}p`,
          height: h,
          bandwidth: v.bandwidth || 0,
        });
      }
    }

    const shakaAudio = this.shaka.getAudioTracks?.() || [];
    if (shakaAudio.length > 0) {
      for (const a of shakaAudio) {
        const lang = a.language || 'und';
        const norm = normalizeLanguageName(lang) || normalizeLanguageName(a.label || '');
        const trackId = lang !== 'und' ? lang : norm || a.label || String(a.id ?? lang);
        const key = (norm || trackId).toLowerCase();
        if (!seenLangs.has(key)) {
          seenLangs.set(key, {
            id: trackId,
            label: norm || a.label || lang.toUpperCase(),
            language: lang,
          });
        }
      }
    } else {
      for (const v of variants) {
        const lang = v.language || 'und';
        const norm = normalizeLanguageName(lang) || normalizeLanguageName(v.label || '');
        const trackId = lang !== 'und' ? lang : norm || v.label || String(v.id ?? lang);
        const key = (norm || trackId).toLowerCase();
        if (!seenLangs.has(key)) {
          seenLangs.set(key, {
            id: trackId,
            label: norm || v.label || lang.toUpperCase(),
            language: lang,
          });
        }
      }
    }

    const qualities = [
      { id: 'auto', label: 'Auto', height: 0, bandwidth: 0 },
      ...Array.from(seenHeights.values()).sort((a, b) => b.height - a.height),
    ];
    const audioTracks = Array.from(seenLangs.values());
    this.maybeApplyPreferredAudio(audioTracks);
    if (!this.activeAudioId && audioTracks.length > 0) {
      const activeShaka = shakaAudio.find((a) => a.active);
      this.activeAudioId = activeShaka
        ? (activeShaka.language && activeShaka.language !== 'und'
            ? activeShaka.language
            : normalizeLanguageName(activeShaka.label || '') || activeShaka.label || String(activeShaka.id ?? ''))
        : audioTracks[0].id;
    }
    this.cb.onTracks(qualities, audioTracks);
  }

  public applyQuality(id: string): void {
    this.activeQualityId = id;
    if (this.activeKind === 'hls' && this.hls) {
      if (id === 'auto') {
        this.hls.currentLevel = -1;
        return;
      }
      if (id === 'high' || id === 'medium' || id === 'low') {
        const sorted = this.hls.levels
          .map((l, idx) => ({ idx, h: l.height || 0 }))
          .sort((a, b) => b.h - a.h);
        if (sorted.length === 0) return;
        const pick =
          id === 'high'
            ? sorted[0]
            : id === 'low'
              ? sorted[sorted.length - 1]
              : sorted[Math.floor(sorted.length / 2)];
        this.hls.currentLevel = pick.idx;
        this.activeQualityId = String(pick.idx);
        return;
      }
      const levelIdx = Number(id);
      if (Number.isFinite(levelIdx)) this.hls.currentLevel = levelIdx;
    } else if (this.activeKind === 'dash' && this.shaka) {
      if (id === 'auto') {
        this.shaka.configure({ abr: { enabled: true } });
        return;
      }
      const variants = this.shaka.getVariantTracks();
      let target = variants.find((v) => String(v.id) === id);
      if (!target && (id === 'high' || id === 'medium' || id === 'low')) {
        const sorted = [...variants].filter((v) => (v.height || 0) > 0).sort((a, b) => (b.height || 0) - (a.height || 0));
        if (sorted.length > 0) {
          target = id === 'high' ? sorted[0] : id === 'low' ? sorted[sorted.length - 1] : sorted[Math.floor(sorted.length / 2)];
        }
      }
      if (target) {
        this.shaka.configure({ abr: { enabled: false } });
        this.shaka.selectVariantTrack(target, true);
        this.activeQualityId = String(target.id);
      }
    }
  }

  public selectAudioTrack(id: string): void {
    try {
      if (this.activeKind === 'avplay') {
        if (this.avplay.selectAudioTrack(id)) {
          this.activeAudioId = id;
        }
        return;
      }
      if (this.activeKind === 'hls' && this.hls) {
        const idx = Number(id);
        if (Number.isFinite(idx)) {
          this.hls.audioTrack = idx;
          this.activeAudioId = String(idx);
        }
      } else if (this.activeKind === 'dash' && this.shaka) {
        const targetNorm = normalizeLanguageName(id);
        const matchesLang = (lang?: string | null, label?: string | null): boolean => {
          if (lang && lang.toLowerCase() === id.toLowerCase()) return true;
          if (!targetNorm) return false;
          return (
            normalizeLanguageName(lang || '') === targetNorm ||
            normalizeLanguageName(label || '') === targetNorm
          );
        };

        if (
          typeof this.shaka.getAudioTracks === 'function' &&
          typeof this.shaka.selectAudioTrack === 'function'
        ) {
          const tracks = this.shaka.getAudioTracks();
          const match = tracks.find((t) => String(t.id ?? '') === id || matchesLang(t.language, t.label));
          if (match) {
            this.shaka.selectAudioTrack(match);
            this.activeAudioId = id;
            return;
          }
        }

        if (typeof this.shaka.selectAudioLanguage === 'function') {
          this.shaka.selectAudioLanguage(id);
          this.activeAudioId = id;
          return;
        }

        const variants = this.shaka.getVariantTracks();
        const variantMatch = variants.find((v) => matchesLang(v.language, v.label));
        if (variantMatch) {
          this.shaka.selectVariantTrack(variantMatch, true);
          this.activeAudioId = id;
        }
      }
    } catch (err) {
      logDiag('warn', 'AUDIO', `Audio switch failed (${id}): ${(err as Error).message}`);
    }
  }

  public togglePlayPause(): void {
    if (this.activeKind === 'avplay') {
      this.avplay.togglePlayPause();
      return;
    }
    if (this.video.paused) {
      void this.safePlay();
    } else {
      this.video.pause();
    }
  }

  public getSeekInfo(): { canRewind: boolean; canForward: boolean; behindLiveSec: number } {
    if (this.activeKind === 'avplay') {
      return { canRewind: true, canForward: true, behindLiveSec: 0 };
    }
    const seekable = this.video.seekable;
    if (!seekable || seekable.length === 0) {
      return { canRewind: false, canForward: false, behindLiveSec: 0 };
    }
    const start = seekable.start(0);
    const end = seekable.end(seekable.length - 1);
    const now = this.video.currentTime;
    const behindLiveSec = Math.max(0, Math.round(end - now));
    return {
      canRewind: now - start > 1.5,
      canForward: end - now > 1.5,
      behindLiveSec,
    };
  }

  public seekRelative(deltaSeconds: number): { sought: boolean; atLiveEdge: boolean; message: string } {
    if (this.activeKind === 'avplay') {
      const ok = this.avplay.seekRelative(deltaSeconds);
      return {
        sought: ok,
        atLiveEdge: !ok && deltaSeconds > 0,
        message: ok
          ? deltaSeconds < 0
            ? `Rewind ${Math.abs(deltaSeconds)}s`
            : `Forward ${deltaSeconds}s`
          : 'Seek unavailable on this stream',
      };
    }
    const seekable = this.video.seekable;
    if (!seekable || seekable.length === 0) {
      return {
        sought: false,
        atLiveEdge: deltaSeconds > 0,
        message: deltaSeconds < 0 ? 'Rewind unavailable on this live stream' : 'At live edge',
      };
    }
    const start = seekable.start(0);
    const end = seekable.end(seekable.length - 1);
    const now = this.video.currentTime;
    const safeEnd = Math.max(start, end - 0.5);

    if (deltaSeconds < 0) {
      if (now - start <= 1.2) {
        return { sought: false, atLiveEdge: false, message: 'Start of buffered window' };
      }
      const target = Math.max(start, now + deltaSeconds);
      this.video.currentTime = target;
      const moved = Math.max(1, Math.round(now - target));
      return { sought: true, atLiveEdge: false, message: `Rewind ${moved}s` };
    }

    if (safeEnd - now <= 1.2) {
      return { sought: false, atLiveEdge: true, message: 'At live edge' };
    }
    const target = Math.min(safeEnd, now + deltaSeconds);
    this.video.currentTime = target;
    const moved = Math.max(1, Math.round(target - now));
    const atEdge = safeEnd - target <= 1.2;
    return {
      sought: true,
      atLiveEdge: atEdge,
      message: atEdge ? 'Jumped to live edge' : `Forward ${moved}s`,
    };
  }

  public async stop(keepWarmShaka = false): Promise<void> {
    this.clearWaitingTimer();
    this.stopWatchdog();
    this.currentSource = null;
    this.latestHdneaToken = '';
    this.hasPlayedOnce = false;
    if (this.avplay.isActive()) {
      this.avplay.stopAndClose();
    }
    if (!keepWarmShaka) {
      setScreenSaverEnabled(true);
    }

    if (this.hls) {
      try {
        this.hls.destroy();
      } catch {
        // Ignore teardown error.
      }
      this.hls = null;
    }

    if (this.shaka) {
      if (keepWarmShaka && typeof this.shaka.unload === 'function') {
        try {
          await this.shaka.unload(true, false, true);
          return;
        } catch {
          // Fall through to full destroy if warm unload fails.
        }
      }
      for (const pre of this.shakaPreloads.values()) {
        void pre.mgr.destroy().catch(() => {});
      }
      this.shakaPreloads.clear();
      try {
        await this.shaka.destroy();
      } catch {
        // Ignore teardown error.
      }
      this.shaka = null;
    }

    this.video.pause();
    this.video.removeAttribute('src');
    this.activeKind = 'none';
    this.cb.onStatus('idle');
  }
}
