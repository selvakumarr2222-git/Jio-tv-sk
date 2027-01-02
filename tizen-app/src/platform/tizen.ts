export type TVKeyAction =
  | 'up'
  | 'down'
  | 'left'
  | 'right'
  | 'ok'
  | 'back'
  | 'ch_up'
  | 'ch_down'
  | 'play_pause'
  | 'rewind'
  | 'fast_forward'
  | 'info'
  | 'red'
  | 'green'
  | 'yellow'
  | 'blue'
  | 'digit'
  | 'unknown';

export interface TizenInfo {
  isTizen: boolean;
  platformVersion: string;
  model: string;
  firmware?: string;
  networkType?: string;
  userAgent: string;
  hasWebApis: boolean;
  hasAvPlay: boolean;
  hasWidevineSupport: boolean;
}

interface TizenGlobal {
  application?: {
    getCurrentApplication: () => { exit: () => void };
  };
  tvinputdevice?: {
    registerKey: (name: string) => void;
    registerKeyBatch?: (keys: string[]) => void;
    getSupportedKeys?: () => Array<{ name: string; code: number }>;
  };
  systeminfo?: {
    getCapability?: (key: string) => string;
  };
}

interface WebApisGlobal {
  appcommon?: {
    setScreenSaver?: (state: number, onSuccess?: () => void, onError?: (err: unknown) => void) => void;
    AppCommonScreenSaverState?: {
      SCREEN_SAVER_OFF: number;
      SCREEN_SAVER_ON: number;
    };
  };
  productinfo?: {
    getRealModel?: () => string;
    getFirmware?: () => string;
  };
  network?: {
    getActiveConnectionType?: () => number;
  };
  avplay?: unknown;
}

function getTizen(): TizenGlobal | undefined {
  return (window as unknown as { tizen?: TizenGlobal }).tizen;
}

function getWebApis(): WebApisGlobal | undefined {
  return (window as unknown as { webapis?: WebApisGlobal }).webapis;
}

export function isTizenRuntime(): boolean {
  return Boolean(getTizen()) || /Tizen/i.test(navigator.userAgent);
}

const REMOTE_KEYS = [
  'MediaPlayPause',
  'MediaPlay',
  'MediaPause',
  'MediaStop',
  'MediaRewind',
  'MediaFastForward',
  'ChannelUp',
  'ChannelDown',
  'Info',
  'ColorF0Red',
  'ColorF1Green',
  'ColorF2Yellow',
  'ColorF3Blue',
  '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
];

export function registerTizenRemoteKeys(): void {
  const tvinput = getTizen()?.tvinputdevice;
  if (!tvinput) return;

  try {
    if (typeof tvinput.registerKeyBatch === 'function') {
      tvinput.registerKeyBatch(REMOTE_KEYS);
      return;
    }
  } catch {
    // Fall back to individual registration when one key name isn't supported.
  }

  for (const key of REMOTE_KEYS) {
    try {
      tvinput.registerKey(key);
    } catch {
      // Ignore unsupported key names on specific remotes (e.g. SolarCell remote).
    }
  }
}

export function exitTizenApp(): void {
  const app = getTizen()?.application;
  if (app) {
    try {
      app.getCurrentApplication().exit();
      return;
    } catch {
      // Ignore
    }
  }
  window.close();
}

export function setScreenSaverEnabled(enabled: boolean): void {
  const appcommon = getWebApis()?.appcommon;
  const states = appcommon?.AppCommonScreenSaverState;
  if (!appcommon?.setScreenSaver || !states) return;
  try {
    appcommon.setScreenSaver(
      enabled ? states.SCREEN_SAVER_ON : states.SCREEN_SAVER_OFF,
    );
  } catch {
    // Ignore when privilege or API is unavailable.
  }
}

export async function getTizenDiagnostics(): Promise<TizenInfo> {
  const tizen = getTizen();
  const webapis = getWebApis();
  let model = 'Browser Preview';
  let platformVersion = 'N/A';
  let firmware = '';
  let networkType = navigator.onLine ? 'Online' : 'Offline';

  if (tizen?.systeminfo?.getCapability) {
    try {
      platformVersion =
        tizen.systeminfo.getCapability('http://tizen.org/feature/platform.version') || 'Unknown';
    } catch {
      platformVersion = 'Unknown';
    }
  }

  if (webapis?.productinfo?.getRealModel) {
    try {
      model = webapis.productinfo.getRealModel();
    } catch {
      model = isTizenRuntime() ? 'Samsung Tizen TV' : 'Browser Preview';
    }
  } else if (isTizenRuntime()) {
    model = 'Samsung Tizen TV';
  }

  if (webapis?.productinfo?.getFirmware) {
    try {
      firmware = webapis.productinfo.getFirmware() || '';
    } catch {
      firmware = '';
    }
  }

  if (webapis?.network?.getActiveConnectionType) {
    try {
      const code = webapis.network.getActiveConnectionType();
      networkType = code === 1 ? 'Wi-Fi' : code === 2 ? 'Cellular' : code === 3 ? 'Ethernet' : `Code ${code}`;
    } catch {
      // Keep navigator.onLine fallback.
    }
  }

  let hasWidevineSupport = false;
  if (typeof navigator.requestMediaKeySystemAccess === 'function') {
    try {
      await navigator.requestMediaKeySystemAccess('com.widevine.alpha', [
        {
          initDataTypes: ['cenc'],
          videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }],
        },
      ]);
      hasWidevineSupport = true;
    } catch {
      hasWidevineSupport = false;
    }
  }

  return {
    isTizen: isTizenRuntime(),
    platformVersion,
    model,
    firmware: firmware || undefined,
    networkType,
    userAgent: navigator.userAgent,
    hasWebApis: Boolean(webapis),
    hasAvPlay: Boolean(webapis?.avplay),
    hasWidevineSupport,
  };
}

export function mapKeyEvent(e: KeyboardEvent): { action: TVKeyAction; digit?: string } {
  // Ignore raw typing when an input field is actively focused for letters/digits/backspace.
  const code = e.keyCode || e.which;

  switch (code) {
    case 38:
      return { action: 'up' };
    case 40:
      return { action: 'down' };
    case 37:
      return { action: 'left' };
    case 39:
      return { action: 'right' };
    case 13:
      return { action: 'ok' };
    case 10009: // Samsung Tizen Return / Back key
    case 27: // Escape (desktop preview)
      return { action: 'back' };
    case 427: // ChannelUp
    case 33: // PageUp fallback
      return { action: 'ch_up' };
    case 428: // ChannelDown
    case 34: // PageDown fallback
      return { action: 'ch_down' };
    case 10252: // MediaPlayPause
    case 415: // MediaPlay
    case 19: // MediaPause
    case 32: // Space (keyboard fallback when not typing)
      return { action: 'play_pause' };
    case 412: // MediaRewind
      return { action: 'rewind' };
    case 417: // MediaFastForward
      return { action: 'fast_forward' };
    case 457: // Info
      return { action: 'info' };
    case 403:
      return { action: 'red' };
    case 404:
      return { action: 'green' };
    case 405:
      return { action: 'yellow' };
    case 406:
      return { action: 'blue' };
    default:
      if (code >= 48 && code <= 57) {
        return { action: 'digit', digit: String(code - 48) };
      }
      if (e.key === 'Backspace') {
        return { action: 'back' };
      }
      return { action: 'unknown' };
  }
}

export function isEditableElement(el: Element | null): boolean {
  if (!el) return false;
  const tag = el.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA';
}

export function loadWebApisIfTizen(): void {
  if (!/Tizen/i.test(navigator.userAgent)) return;
  if (getWebApis()) return;
  const script = document.createElement('script');
  script.src = '$WEBAPIS/webapis/webapis.js';
  script.async = true;
  document.head.appendChild(script);
}
