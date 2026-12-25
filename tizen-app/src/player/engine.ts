import Hls from 'hls.js';
import type { StreamSource } from '../api/types';
import { logDiag, type StreamQuality } from '../platform/storage';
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
}

const FORBIDDEN_XHR_HEADERS = new Set([
  'user-agent',
  'origin',
  'referer',
  'cookie',
  'host',
  'content-length',
]);

// Minimal type facade for shaka-player dynamic import so strict TS builds stay clean across versions.
interface ShakaPlayerInstance {
  attach: (video: HTMLVideoElement) => Promise<void>;
  destroy: () => Promise<void>;
  configure: (config: Record<string, unknown>) => void;
  getNetworkingEngine: () => {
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
  selectAudioLanguage: (lang: string) => void;
  addEventListener: (name: string, fn: (ev: { detail?: { code?: number; message?: string } }) => void) => void;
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

export class DualStreamPlayer {
  private video: HTMLVideoElement;
  private cb: PlayerCallbacks;
  private hls: Hls | null = null;
  private shaka: ShakaPlayerInstance | null = null;
  private activeKind: 'hls' | 'dash' | 'native' | 'none' = 'none';
  private preferredQuality: StreamQuality = 'auto';
  private currentSource: StreamSource | null = null;

  constructor(video: HTMLVideoElement, callbacks: PlayerCallbacks) {
    this.video = video;
    this.cb = callbacks;

    this.video.addEventListener('playing', () => {
      setScreenSaverEnabled(false);
      this.cb.onStatus('playing');
    });
    this.video.addEventListener('pause', () => {
      if (this.currentSource && !this.video.ended) {
        this.cb.onStatus('paused');
      }
    });
    this.video.addEventListener('waiting', () => {
      if (this.currentSource) {
        this.cb.onStatus('loading', 'Buffering…');
      }
    });
  }

  public setPreferredQuality(q: StreamQuality): void {
    this.preferredQuality = q;
    this.applyQuality(q);
  }

  public async load(source: StreamSource): Promise<void> {
    await this.stop();
    this.currentSource = source;
    this.cb.onStatus('loading', source.kind === 'dash' ? 'Opening DASH stream…' : 'Opening HLS stream…');

    if (source.kind === 'dash') {
      await this.loadDashShaka(source);
    } else {
      await this.loadHls(source);
    }
  }

  private async loadHls(source: StreamSource): Promise<void> {
    this.activeKind = 'hls';
    this.cb.onEngineInfo?.('hls.js (AES-128 XHR)');

    if (!Hls.isSupported()) {
      this.activeKind = 'native';
      this.cb.onEngineInfo?.('Native <video> HLS');
      this.video.src = source.url;
      await this.safePlay();
      return;
    }

    const hls = new Hls({
      enableWorker: true,
      lowLatencyMode: false,
      backBufferLength: 30,
      maxBufferLength: 20,
      maxMaxBufferLength: 45,
      xhrSetup: (xhr, url) => {
        // Attach safe Jio auth headers directly on XHR (works around fetch() quirks on Tizen).
        if (/jio\.com|jiotv/i.test(url)) {
          for (const [k, v] of Object.entries(source.headers)) {
            if (!v || FORBIDDEN_XHR_HEADERS.has(k.toLowerCase())) continue;
            try {
              xhr.setRequestHeader(k, v);
            } catch {
              // Ignore restricted header.
            }
          }
        }
      },
    });

    this.hls = hls;

    hls.on(Hls.Events.MANIFEST_PARSED, () => {
      this.emitHlsTracks();
      if (this.preferredQuality !== 'auto') {
        this.applyQuality(this.preferredQuality);
      }
      void this.safePlay();
    });

    hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => {
      this.emitHlsTracks();
    });

    hls.on(Hls.Events.ERROR, (_ev, data) => {
      if (!data.fatal) return;
      const status = data.response?.code;
      const detail = data.details || 'HLS error';
      logDiag('error', 'HLS', `${detail} (HTTP ${status ?? 'N/A'}) — ${data.url || ''}`);

      if (data.type === Hls.ErrorTypes.NETWORK_ERROR && status === 403) {
        this.cb.onStatus(
          'error',
          `Stream/key rejected (HTTP 403). On Tizen, Jio's key server often blocks the browser Origin header — a local .NET 8 proxy (.tpk) solves this.`,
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

  private async loadDashShaka(source: StreamSource): Promise<void> {
    this.activeKind = 'dash';
    this.cb.onEngineInfo?.(source.licenseUrl ? 'Shaka Player (DASH + Widevine)' : 'Shaka Player (DASH)');

    try {
      const mod = (await import('shaka-player')) as unknown as { default?: ShakaModule } & ShakaModule;
      const shaka = mod.default?.Player ? mod.default : mod;
      shaka.polyfill?.installAll?.();

      if (!shaka.Player?.isBrowserSupported?.()) {
        this.cb.onStatus('error', 'DASH/EME playback is not supported in this browser runtime.');
        return;
      }

      const player = new shaka.Player();
      this.shaka = player;
      await player.attach(this.video);

      player.addEventListener('error', (ev) => {
        const code = ev.detail?.code;
        const msg = ev.detail?.message || 'Shaka playback error';
        logDiag('error', 'SHAKA', `Code ${code}: ${msg}`);
        if (code === 6001) {
          this.cb.onStatus(
            'error',
            'Widevine CDM unavailable on this origin (Shaka 6001). Test inside the signed Tizen .wgt on TV or relay via a local HTTPS proxy.',
          );
          return;
        }
        if (code === 6007 || code === 6008) {
          this.cb.onStatus(
            'error',
            `Widevine license request rejected (Shaka ${code}). Jio may require stripped Origin/User-Agent headers via a local .NET 8 relay.`,
          );
          return;
        }
        this.cb.onStatus('error', `DASH error (code ${code ?? '?'}): ${msg}`);
      });

      const drmConfig: Record<string, unknown> = {};
      if (source.licenseUrl) {
        drmConfig.servers = { 'com.widevine.alpha': source.licenseUrl };
        drmConfig.advanced = {
          'com.widevine.alpha': {
            videoRobustness: 'SW_SECURE_CRYPTO',
            audioRobustness: 'SW_SECURE_CRYPTO',
          },
        };
      }

      player.configure({
        drm: drmConfig,
        streaming: {
          bufferingGoal: 12,
          rebufferingGoal: 2,
          retryParameters: { maxAttempts: 3, baseDelay: 500, backoffFactor: 2 },
        },
      });

      const netEngine = player.getNetworkingEngine();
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
      this.emitShakaTracks();
      await this.safePlay();
    } catch (err) {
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
      const lang = v.language || 'und';
      if (!seenLangs.has(lang)) {
        seenLangs.set(lang, {
          id: lang,
          label: v.label || lang.toUpperCase(),
          language: lang,
        });
      }
    }

    const qualities = [
      { id: 'auto', label: 'Auto', height: 0, bandwidth: 0 },
      ...Array.from(seenHeights.values()).sort((a, b) => b.height - a.height),
    ];
    this.cb.onTracks(qualities, Array.from(seenLangs.values()));
  }

  public applyQuality(id: string): void {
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
      const target = variants.find((v) => String(v.id) === id);
      if (target) {
        this.shaka.configure({ abr: { enabled: false } });
        this.shaka.selectVariantTrack(target, true);
      }
    }
  }

  public selectAudioTrack(id: string): void {
    if (this.activeKind === 'hls' && this.hls) {
      const idx = Number(id);
      if (Number.isFinite(idx)) this.hls.audioTrack = idx;
    } else if (this.activeKind === 'dash' && this.shaka) {
      this.shaka.selectAudioLanguage(id);
    }
  }

  public togglePlayPause(): void {
    if (this.video.paused) {
      void this.safePlay();
    } else {
      this.video.pause();
    }
  }

  public async stop(): Promise<void> {
    this.currentSource = null;
    setScreenSaverEnabled(true);

    if (this.hls) {
      try {
        this.hls.destroy();
      } catch {
        // Ignore teardown error.
      }
      this.hls = null;
    }

    if (this.shaka) {
      try {
        await this.shaka.destroy();
      } catch {
        // Ignore teardown error.
      }
      this.shaka = null;
    }

    this.video.removeAttribute('src');
    this.video.load();
    this.activeKind = 'none';
    this.cb.onStatus('idle');
  }
}
