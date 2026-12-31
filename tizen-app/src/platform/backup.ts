import type { IptvSource } from '../api/types';
import {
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
  saveDeadIptvUrls,
  saveDefaultIptvSeeded,
  saveFavorites,
  saveHiddenChannels,
  saveIptvSources,
  saveLearnedAudioLanguages,
  savePreferredAudioLang,
  saveSettings,
  type AppSettings,
} from './storage';

export interface JtvBackupPayload {
  format: 'jtv-tizen-backup';
  version: 1;
  exportedAt: string;
  settings: AppSettings;
  favorites: number[];
  hiddenChannels: number[];
  iptvSources: IptvSource[];
  deadIptvUrls: string[];
  preferredAudioLang: string;
  learnedAudioLangs: Record<number, string[]>;
  recents: number[];
  lastChannelId: number | null;
  defaultIptvSeeded: boolean;
}

export interface RestoreSummary {
  settingsRestored: boolean;
  favoritesCount: number;
  hiddenCount: number;
  iptvCount: number;
  deadUrlsCount: number;
}

export function buildBackupPayload(): JtvBackupPayload {
  return {
    format: 'jtv-tizen-backup',
    version: 1,
    exportedAt: new Date().toISOString(),
    settings: loadSettings(),
    favorites: loadFavorites(),
    hiddenChannels: loadHiddenChannels(),
    iptvSources: loadIptvSources<IptvSource>(),
    deadIptvUrls: loadDeadIptvUrls(),
    preferredAudioLang: loadPreferredAudioLang(),
    learnedAudioLangs: loadLearnedAudioLanguages(),
    recents: loadRecents(),
    lastChannelId: loadLastChannelId(),
    defaultIptvSeeded: loadDefaultIptvSeeded(),
  };
}

export function serializeBackupJson(payload: JtvBackupPayload = buildBackupPayload()): string {
  return JSON.stringify(payload, null, 2);
}

export function parseBackupText(rawInput: string): JtvBackupPayload {
  const trimmed = rawInput.trim();
  if (!trimmed) {
    throw new Error('Backup text is empty. Paste a JTV backup JSON first.');
  }

  let jsonText = trimmed;
  if (trimmed.startsWith('JTV1:')) {
    try {
      const b64 = trimmed.slice(5).trim();
      const bin = atob(b64);
      const bytes = Uint8Array.from(bin, (c) => c.charCodeAt(0));
      jsonText = new TextDecoder().decode(bytes);
    } catch {
      throw new Error('Invalid compact JTV1 backup code.');
    }
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(jsonText);
  } catch {
    throw new Error('Backup is not valid JSON.');
  }

  if (!parsed || typeof parsed !== 'object') {
    throw new Error('Invalid backup structure.');
  }

  const obj = parsed as Partial<JtvBackupPayload>;
  if (obj.format !== 'jtv-tizen-backup' && !obj.settings && !Array.isArray(obj.iptvSources)) {
    throw new Error('This file does not look like a JTV Live backup.');
  }

  const defaults = buildBackupPayload();
  return {
    format: 'jtv-tizen-backup',
    version: 1,
    exportedAt: typeof obj.exportedAt === 'string' ? obj.exportedAt : new Date().toISOString(),
    settings:
      obj.settings && typeof obj.settings === 'object'
        ? { ...defaults.settings, ...obj.settings, sleepMinutes: 0 }
        : defaults.settings,
    favorites: Array.isArray(obj.favorites)
      ? obj.favorites.map(Number).filter((n) => Number.isFinite(n))
      : [],
    hiddenChannels: Array.isArray(obj.hiddenChannels)
      ? obj.hiddenChannels.map(Number).filter((n) => Number.isFinite(n))
      : [],
    iptvSources: Array.isArray(obj.iptvSources)
      ? obj.iptvSources.filter(
          (s): s is IptvSource =>
            Boolean(s) &&
            typeof s === 'object' &&
            typeof s.id === 'string' &&
            typeof s.url === 'string' &&
            /^https?:\/\//i.test(s.url),
        )
      : [],
    deadIptvUrls: Array.isArray(obj.deadIptvUrls)
      ? obj.deadIptvUrls.filter((u): u is string => typeof u === 'string')
      : [],
    preferredAudioLang: typeof obj.preferredAudioLang === 'string' ? obj.preferredAudioLang : '',
    learnedAudioLangs:
      obj.learnedAudioLangs && typeof obj.learnedAudioLangs === 'object'
        ? obj.learnedAudioLangs
        : {},
    recents: Array.isArray(obj.recents)
      ? obj.recents.map(Number).filter((n) => Number.isFinite(n)).slice(0, 20)
      : [],
    lastChannelId:
      typeof obj.lastChannelId === 'number' && Number.isFinite(obj.lastChannelId)
        ? obj.lastChannelId
        : null,
    defaultIptvSeeded: typeof obj.defaultIptvSeeded === 'boolean' ? obj.defaultIptvSeeded : true,
  };
}

export function applyBackupPayload(payload: JtvBackupPayload): RestoreSummary {
  saveSettings(payload.settings);
  saveFavorites(payload.favorites);
  saveHiddenChannels(payload.hiddenChannels);
  saveIptvSources(payload.iptvSources);
  saveDeadIptvUrls(payload.deadIptvUrls);
  savePreferredAudioLang(payload.preferredAudioLang);
  saveLearnedAudioLanguages(payload.learnedAudioLangs);
  saveDefaultIptvSeeded(payload.defaultIptvSeeded);

  try {
    localStorage.setItem('jtv.recents.v1', JSON.stringify(payload.recents));
    if (payload.lastChannelId !== null) {
      localStorage.setItem('jtv.lastChannelId.v1', String(payload.lastChannelId));
    }
  } catch {
    // Ignore storage quota error on TV WebView.
  }

  return {
    settingsRestored: true,
    favoritesCount: payload.favorites.length,
    hiddenCount: payload.hiddenChannels.length,
    iptvCount: payload.iptvSources.length,
    deadUrlsCount: payload.deadIptvUrls.length,
  };
}

export function downloadBackupFile(jsonText: string): string {
  const dateStr = new Date().toISOString().slice(0, 10);
  const filename = `jtv-backup-${dateStr}.json`;
  const blob = new Blob([jsonText], { type: 'application/json' });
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
