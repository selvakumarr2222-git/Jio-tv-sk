import { logDiag } from '../platform/storage';

interface SamsungAvPlay {
  open: (url: string) => void;
  close: () => void;
  stop: () => void;
  pause: () => void;
  play: () => void;
  prepareAsync: (onSuccess: () => void, onError?: (err: unknown) => void) => void;
  setDisplayRect: (x: number, y: number, w: number, h: number) => void;
  setDisplayMethod?: (mode: string) => void;
  setStreamingProperty?: (property: string, value: string) => void;
  setBufferingParam?: (option: string, unit: string, value: number) => void;
  getTotalTrackInfo?: () => Array<{ type?: string; index?: number; extra_info?: string | Record<string, unknown> }>;
  setSelectTrack?: (type: string, index: number) => void;
  setListener: (listener: {
    onbufferingstart?: () => void;
    onbufferingprogress?: (percent: number) => void;
    onbufferingcomplete?: () => void;
    oncurrentplaytime?: (ms: number) => void;
    onstreamcompleted?: () => void;
    onevent?: (type: string, data: unknown) => void;
    onerror?: (errType: string) => void;
  }) => void;
  getState?: () => string;
  jumpForward?: (ms: number) => void;
  jumpBackward?: (ms: number) => void;
}

function getAvPlay(): SamsungAvPlay | null {
  const api = (window as unknown as { webapis?: { avplay?: SamsungAvPlay } }).webapis?.avplay;
  if (!api || typeof api.open !== 'function' || typeof api.prepareAsync !== 'function') {
    return null;
  }
  return api;
}

export function isAvPlayAvailable(): boolean {
  return getAvPlay() !== null;
}

export function hasForbiddenBrowserHeaders(headers: Record<string, string>): boolean {
  for (const k of Object.keys(headers)) {
    const lk = k.toLowerCase();
    if (lk === 'user-agent' || lk === 'referer' || lk === 'origin' || lk === 'cookie') {
      return true;
    }
  }
  return false;
}

export class AvPlayAdapter {
  private active = false;
  private paused = false;
  private buffering = false;
  private objEl: HTMLObjectElement | null = null;
  private prepareTimer: number | null = null;
  private onStatus: (status: 'loading' | 'playing' | 'paused' | 'error', detail?: string) => void;
  private onError: (detail: string) => void;

  constructor(
    onStatus: (status: 'loading' | 'playing' | 'paused' | 'error', detail?: string) => void,
    onError: (detail: string) => void,
  ) {
    this.onStatus = onStatus;
    this.onError = onError;
  }

  public isActive(): boolean {
    return this.active;
  }

  public isPaused(): boolean {
    return this.paused;
  }

  private clearPrepareTimer(): void {
    if (this.prepareTimer !== null) {
      window.clearTimeout(this.prepareTimer);
      this.prepareTimer = null;
    }
  }

  private ensureObjectElement(): void {
    if (this.objEl && this.objEl.parentElement) return;
    const layer = document.getElementById('player-layer');
    if (!layer) return;
    const existing = document.getElementById('av-player-obj') as HTMLObjectElement | null;
    if (existing) {
      this.objEl = existing;
      return;
    }
    const obj = document.createElement('object');
    obj.id = 'av-player-obj';
    obj.type = 'application/avplayer';
    layer.insertBefore(obj, layer.firstChild);
    this.objEl = obj;
  }

  private removeObjectElement(): void {
    if (this.objEl) {
      try {
        this.objEl.remove();
      } catch {
        // Ignore removal error.
      }
      this.objEl = null;
    }
    document.getElementById('av-player-obj')?.remove();
  }

  public openAndPlay(url: string, headers: Record<string, string> = {}): boolean {
    const av = getAvPlay();
    if (!av) return false;

    this.stopAndClose();
    try {
      this.ensureObjectElement();
      const layer = document.getElementById('player-layer');
      layer?.classList.add('avplay-active');
      document.documentElement.classList.add('avplay-active');
      document.body.classList.add('avplay-active');

      const headerKeys = Object.keys(headers);
      let host = '';
      try {
        host = new URL(url).hostname;
      } catch {
        host = '';
      }
      logDiag(
        'info',
        'AVPLAY',
        `Opening ${host || 'stream'} via Samsung AVPlay${headerKeys.length ? ` headers=[${headerKeys.join(',')}]` : ''}`,
      );

      av.open(url);
      av.setDisplayRect(0, 0, 1920, 1080);
      try {
        av.setDisplayMethod?.('PLAYER_DISPLAY_MODE_FULL_SCREEN');
      } catch {
        // Optional on some firmware.
      }
      try {
        av.setStreamingProperty?.('ADAPTIVE_INFO', 'FIXED_MAX_RESOLUTION=1920X1080');
      } catch {
        // Optional on some firmware.
      }
      try {
        av.setBufferingParam?.('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', 4);
        av.setBufferingParam?.('PLAYER_BUFFER_FOR_RESUME', 'PLAYER_BUFFER_SIZE_IN_SECOND', 6);
      } catch {
        // Ignore if unsupported.
      }

      const customHeaderLines: string[] = [];
      for (const [k, v] of Object.entries(headers)) {
        if (!v) continue;
        const lk = k.toLowerCase();
        try {
          if (lk === 'user-agent') {
            av.setStreamingProperty?.('USER_AGENT', v);
          } else if (lk === 'cookie') {
            av.setStreamingProperty?.('COOKIE', v);
          } else if (lk === 'referer' || lk === 'origin') {
            customHeaderLines.push(`${k}: ${v}`);
          }
        } catch {
          // Ignore unsupported streaming property.
        }
      }
      if (customHeaderLines.length > 0) {
        try {
          av.setStreamingProperty?.('CUSTOM_MESSAGE', customHeaderLines.join('\r\n'));
        } catch {
          // Ignore if firmware rejects CUSTOM_MESSAGE.
        }
      }

      this.active = true;
      this.paused = false;
      this.buffering = true;

      av.setListener({
        onbufferingstart: () => {
          if (!this.active) return;
          this.buffering = true;
          this.onStatus('loading', 'Buffering (AVPlay)…');
        },
        onbufferingprogress: (percent: number) => {
          if (!this.active || !this.buffering) return;
          if (percent >= 100) {
            this.buffering = false;
            if (!this.paused) this.onStatus('playing');
          }
        },
        onbufferingcomplete: () => {
          if (!this.active) return;
          this.buffering = false;
          if (!this.paused) this.onStatus('playing');
        },
        oncurrentplaytime: (ms: number) => {
          if (!this.active || this.paused) return;
          // Some live HLS streams tick currentTime without firing onbufferingcomplete — clear spinner reliably!
          if (this.buffering && ms > 0) {
            this.buffering = false;
            this.onStatus('playing');
          }
        },
        onstreamcompleted: () => {
          if (this.active) {
            logDiag('warn', 'AVPLAY', 'Stream completed');
            this.onError('AVPlay stream ended');
          }
        },
        onerror: (errType: string) => {
          if (!this.active) return;
          logDiag('error', 'AVPLAY', `Playback error: ${errType}`);
          this.stopAndClose();
          this.onError(`AVPlay error: ${errType}`);
        },
      });

      this.clearPrepareTimer();
      this.prepareTimer = window.setTimeout(() => {
        if (!this.active) return;
        logDiag('error', 'AVPLAY', 'prepareAsync timed out after 15s');
        this.stopAndClose();
        this.onError('AVPlay timed out opening stream');
      }, 15_000);

      this.onStatus('loading', 'Opening via Samsung AVPlay…');
      av.prepareAsync(
        () => {
          this.clearPrepareTimer();
          if (!this.active) return;
          try {
            av.setDisplayRect(0, 0, 1920, 1080);
            try {
              av.setDisplayMethod?.('PLAYER_DISPLAY_MODE_FULL_SCREEN');
            } catch {
              // Optional on some firmware.
            }
            av.play();
            this.paused = false;
            this.buffering = false;
            logDiag('info', 'AVPLAY', 'Playback started');
            this.onStatus('playing');
          } catch (err) {
            const msg = (err as Error).message || String(err);
            logDiag('error', 'AVPLAY', `play() failed: ${msg}`);
            this.stopAndClose();
            this.onError(`AVPlay play failed: ${msg}`);
          }
        },
        (err) => {
          this.clearPrepareTimer();
          if (!this.active) return;
          const msg = err instanceof Error ? err.message : String(err);
          logDiag('error', 'AVPLAY', `prepareAsync failed: ${msg}`);
          this.stopAndClose();
          this.onError(`AVPlay prepare failed: ${msg}`);
        },
      );
      return true;
    } catch (err) {
      this.clearPrepareTimer();
      const msg = (err as Error).message || String(err);
      logDiag('error', 'AVPLAY', `open failed: ${msg}`);
      this.stopAndClose();
      return false;
    }
  }

  public togglePlayPause(): boolean {
    const av = getAvPlay();
    if (!av || !this.active) return false;
    try {
      if (this.paused) {
        av.play();
        this.paused = false;
        this.onStatus('playing');
      } else {
        av.pause();
        this.paused = true;
        this.onStatus('paused');
      }
      return true;
    } catch {
      return false;
    }
  }

  public getAudioTracks(): Array<{ id: string; label: string; language: string }> {
    const av = getAvPlay();
    if (!av || !this.active || typeof av.getTotalTrackInfo !== 'function') return [];
    try {
      const raw = av.getTotalTrackInfo() || [];
      return raw
        .filter((t) => t.type === 'AUDIO' && typeof t.index === 'number')
        .map((t, pos) => {
          let lang = '';
          if (typeof t.extra_info === 'string') {
            try {
              const parsed = JSON.parse(t.extra_info) as { language?: string };
              lang = parsed.language || '';
            } catch {
              lang = '';
            }
          } else if (t.extra_info && typeof t.extra_info === 'object') {
            lang = String((t.extra_info as { language?: unknown }).language || '');
          }
          return {
            id: String(t.index),
            label: lang ? lang.toUpperCase() : `Audio ${pos + 1}`,
            language: lang,
          };
        });
    } catch {
      return [];
    }
  }

  public selectAudioTrack(indexId: string): boolean {
    const av = getAvPlay();
    const idx = Number(indexId);
    if (!av || !this.active || !Number.isFinite(idx) || typeof av.setSelectTrack !== 'function') return false;
    try {
      av.setSelectTrack('AUDIO', idx);
      logDiag('info', 'AVPLAY', `Switched audio track to index ${idx}`);
      return true;
    } catch {
      return false;
    }
  }

  public seekRelative(deltaSeconds: number): boolean {
    const av = getAvPlay();
    if (!av || !this.active) return false;
    try {
      const ms = Math.abs(Math.round(deltaSeconds * 1000));
      if (deltaSeconds < 0) av.jumpBackward?.(ms);
      else av.jumpForward?.(ms);
      return true;
    } catch {
      return false;
    }
  }

  public stopAndClose(): void {
    this.clearPrepareTimer();
    const av = getAvPlay();
    this.active = false;
    this.paused = false;
    this.buffering = false;
    this.removeObjectElement();
    document.getElementById('player-layer')?.classList.remove('avplay-active');
    document.documentElement.classList.remove('avplay-active');
    document.body.classList.remove('avplay-active');
    if (!av) return;
    try {
      const state = av.getState?.();
      if (state && state !== 'NONE') {
        if (state === 'PLAYING' || state === 'PAUSED' || state === 'READY') {
          av.stop();
        }
        av.close();
      }
    } catch {
      // Ignore cleanup error when state already reset.
    }
  }
}
