import Hls from 'hls.js';
import { normalizeLanguageName } from '../api/constants';
import { isPartnerStream } from '../api/streamCache';
import type { StreamSource } from '../api/types';
import { loadPreferredAudioLang, logDiag, type StreamQuality } from '../platform/storage';
import { setScreenSaverEnabled } from '../platform/tizen';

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
function needsAuthHeaders(url: string): boolean {
  if (!/jio\.com|jiotv/i.test(url)) return false;
  if (/\.(ts|m4s|mp4|aac|cmfv|cmfa)(\?|$)/i.test(url)) return false;
  return true;
}

// Minimal type facade for shaka-player dynamic import so strict TS builds stay clean across versions.
interface ShakaPlayerInstance {
  attach: (video: HTMLVideoElement) => Promise<void>;
  unload?: (initializeMediaSource?: boolean, keepAdManager?: boolean, isSwitchingContent?: boolean) => Promise<void>;
  destroy: () => Promise<void>;
  configure: (config: Record<string, unknown>) => void;
  getNetworkingEngine: () => {
    clearAllRequestFilters?: () => void;
    registerRequestFilter: (fn: (type: number, request: { headers: Record<string, string> }) => void) => void;
  } | null;
  load: (url: string) => Promise<void>;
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
  addEventListener: (name: string, fn: (ev: { detail?: { code?: number; message?: string; data?: unknown[] } }) => void) => void;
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
  private activeKind: 'hls' | 'dash' | 'native' | 'none' = 'none';
  private preferredQuality: StreamQuality = 'auto';
  private activeQualityId = 'auto';
  private activeAudioId = '';
  private currentSource: StreamSource | null = null;
  private waitingTimer: number | null = null;
  private autoAudioApplied = false;
  private loadSeq = 0;

  constructor(video: HTMLVideoElement, callbacks: PlayerCallbacks) {
    this.video = video;
    this.cb = callbacks;

    this.video.addEventListener('playing', () => {
      this.clearWaitingTimer();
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
    // Debounce waiting spinner so tiny 100-400ms live frame jitters don't flash "Buffering…".
    this.video.addEventListener('waiting', () => {
      if (!this.currentSource || this.video.paused) return;
      this.clearWaitingTimer();
      this.waitingTimer = window.setTimeout(() => {
        if (this.currentSource && !this.video.paused && this.video.readyState < 3) {
          this.cb.onStatus('loading', 'Buffering…');
        }
      }, 450);
    });
  }

  private clearWaitingTimer(): void {
    if (this.waitingTimer !== null) {
      window.clearTimeout(this.waitingTimer);
      this.waitingTimer = null;
    }
  }

  public isPaused(): boolean {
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

  public async load(source: StreamSource): Promise<void> {
    const seq = ++this.loadSeq;
    const reuseWarmShaka = source.kind === 'dash' && this.shaka !== null && this.activeKind === 'dash';
    await this.stop(reuseWarmShaka);
    if (seq !== this.loadSeq) return;

    this.currentSource = source;
    this.autoAudioApplied = false;
    this.activeQualityId = this.preferredQuality !== 'auto' ? this.preferredQuality : 'auto';
    this.activeAudioId = '';
    this.cb.onStatus('loading', source.kind === 'dash' ? 'Opening DASH stream…' : 'Opening HLS stream…');

    if (source.kind === 'dash') {
      await this.loadDashShaka(source, seq);
    } else {
      await this.loadHls(source, seq);
    }
  }

  private async loadHls(source: StreamSource, seq: number): Promise<void> {
    this.activeKind = 'hls';
    const isPartner = isPartnerStream(source.url);
    this.cb.onEngineInfo?.(isPartner ? 'hls.js (partner live buffer)' : 'hls.js (fast live buffer)');

    if (!Hls.isSupported()) {
      this.activeKind = 'native';
      this.cb.onEngineInfo?.('Native <video> HLS');
      this.video.src = source.url;
      await this.safePlay();
      return;
    }

    const hls = new Hls({
      enableWorker: true,
      enableSoftwareAES: true,
      lowLatencyMode: false,
      startFragPrefetch: true,
      liveDurationInfinity: true,
      liveSyncDurationCount: isPartner ? 6 : 4,
      liveMaxLatencyDurationCount: isPartner ? 12 : 10,
      maxBufferLength: isPartner ? 20 : 18,
      maxMaxBufferLength: 36,
      backBufferLength: 24,
      highBufferWatchdogPeriod: 2,
      maxBufferHole: 0.5,
      nudgeMaxRetry: 5,
      fragLoadingMaxRetry: isPartner ? 2 : 4,
      fragLoadingTimeOut: isPartner ? 7000 : 12000,
      manifestLoadingMaxRetry: isPartner ? 2 : 3,
      manifestLoadingTimeOut: isPartner ? 7000 : 10000,
      // Optimistic initial estimate so HD channels start crisp instead of ramping from ~320p.
      abrEwmaDefaultEstimate: 3_500_000,
      abrBandWidthUpFactor: 0.85,
      abrBandWidthFactor: 0.9,
      abrEwmaFastLive: 3.0,
      abrEwmaSlowLive: 9.0,
      xhrSetup: (xhr, url) => {
        if (!needsAuthHeaders(url)) return;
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
      if (!data.fatal || seq !== this.loadSeq || this.hls !== hls) return;
      const status = data.response?.code;
      const detail = data.details || 'HLS error';
      logDiag('error', 'HLS', `${detail} (HTTP ${status ?? 'N/A'}) — ${data.url || ''}`);

      if (data.type === Hls.ErrorTypes.NETWORK_ERROR && (status === 403 || status === 410)) {
        if (this.cb.onTokenExpired?.(source.channelId, `HTTP ${status}`)) {
          return;
        }
        this.cb.onStatus(
          'error',
          `Stream/key rejected (HTTP ${status}). On Tizen, Jio's key server often blocks the browser Origin header — a local .NET 8 proxy (.tpk) solves this.`,
        );
        return;
      }

      if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
        hls.recoverMediaError();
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
          const msg = ev.detail?.message || 'Shaka playback error';
          logDiag('error', 'SHAKA', `Code ${code}: ${msg}`);
          const httpStatus = Array.isArray(ev.detail?.data) ? Number(ev.detail?.data[1]) : 0;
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
          this.cb.onStatus('error', `DASH error (code ${code ?? '?'}): ${msg}`);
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
            videoRobustness: robustness.video,
            audioRobustness: robustness.audio,
          },
        };
      } else if (isWarmReuse) {
        this.cb.onEngineInfo?.('Shaka Player (DASH · warm)');
      }

      player.configure({
        drm: drmConfig,
        manifest: {
          dash: {
            enableFastSwitching: true,
            autoCorrectDrift: true,
          },
        },
        abr: {
          enabled: true,
          defaultBandwidthEstimate: 3_500_000,
          bandwidthUpgradeTarget: 0.85,
          bandwidthDowngradeTarget: 0.95,
          switchInterval: 10,
          minBufferAheadToUpgrade: 4,
          clearBufferSwitch: false,
        },
        streaming: {
          bufferingGoal: isPartner ? 20 : 16,
          rebufferingGoal: 2.0,
          bufferBehind: 24,
          smallGapLimit: 1.5,
          ignoreTextStreamFailures: true,
          disableTextPrefetch: true,
          segmentPrefetchLimit: 2,
          stallEnabled: true,
          stallThreshold: 1.5,
          stallSkip: 0.5,
          safeSeekEndOffset: 0.5,
          liveSync: {
            enabled: true,
            targetLatency: isPartner ? 36 : 18,
            targetLatencyTolerance: 1.5,
            maxPlaybackRate: 1.005,
            minPlaybackRate: 0.995,
          },
          retryParameters: {
            maxAttempts: isPartner ? 2 : 4,
            baseDelay: 350,
            backoffFactor: 1.7,
            timeout: isPartner ? 7000 : 12000,
          },
        },
      });

      const netEngine = player.getNetworkingEngine();
      netEngine?.clearAllRequestFilters?.();
      const licenseType = shaka.net?.NetworkingEngine?.RequestType?.LICENSE ?? 2;
      netEngine?.registerRequestFilter((type, request) => {
        if (type === licenseType) {
          for (const [k, v] of Object.entries(source.headers)) {
            if (!v || FORBIDDEN_XHR_HEADERS.has(k.toLowerCase())) continue;
            request.headers[k] = v;
          }
        }
      });

      await player.load(source.url);
      if (seq !== this.loadSeq) return;
      if (this.preferredQuality !== 'auto') {
        this.applyQuality(this.preferredQuality);
      }
      this.emitShakaTracks();
      await this.safePlay();
    } catch (err) {
      if (seq !== this.loadSeq) return;
      const msg = (err as Error).message || 'Failed to start DASH stream';
      logDiag('error', 'SHAKA', msg);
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
    if (this.video.paused) {
      void this.safePlay();
    } else {
      this.video.pause();
    }
  }

  public getSeekInfo(): { canRewind: boolean; canForward: boolean; behindLiveSec: number } {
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
    this.currentSource = null;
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
