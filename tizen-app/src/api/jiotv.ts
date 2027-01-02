import {
  ACCESS_TOKEN_TTL_MS,
  CATEGORY_NAMES,
  CHANNELS_CACHE_TTL_MS,
  JIO_APP,
  JIO_URLS,
  LANGUAGE_NAMES,
  SSO_TOKEN_TTL_MS,
  inferAudioLanguages,
  normalizeLanguageName,
} from './constants';
import { xhrRequest } from './http';
import type { Channel, ChannelListResult, EpgProgram, StreamSource } from './types';
import {
  getOrCreateDeviceId,
  loadCachedJson,
  loadCredentials,
  loadSettings,
  logDiag,
  saveCachedJson,
  saveCredentials,
  type JioCredentials,
} from '../platform/storage';

let refreshInFlight: Promise<JioCredentials | null> | null = null;

function getVersionCode(): string {
  return loadSettings().customApiVersion || JIO_APP.defaultVersionCode;
}

function buildLoginHeaders(): Record<string, string> {
  return {
    appname: JIO_APP.appName,
    os: JIO_APP.os,
    devicetype: JIO_APP.deviceType,
    'content-type': 'application/json',
  };
}

function buildAuthHeaders(creds: JioCredentials, channelId?: number, srno?: string): Record<string, string> {
  const headers: Record<string, string> = {
    appkey: JIO_APP.appKey,
    accesstoken: creds.accessToken,
    ssotoken: creds.ssoToken,
    crmid: creds.crm,
    subscriberid: creds.subscriberId,
    uniqueid: creds.uniqueId,
    deviceid: creds.deviceId,
    usergroup: JIO_APP.userGroup,
    versionCode: getVersionCode(),
    devicetype: JIO_APP.deviceType,
    os: JIO_APP.os,
    osVersion: JIO_APP.osVersion,
    lbcookie: '1',
    dm: JIO_APP.deviceModel,
    isott: 'false',
    langid: '',
  };
  if (channelId !== undefined) {
    headers.channel_id = String(channelId);
    headers.channelid = String(channelId);
  }
  if (srno) {
    headers.srno = srno;
  }
  return headers;
}

export function formatSrnoToday(): string {
  const d = new Date();
  const yy = String(d.getFullYear()).slice(-2);
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  const dd = String(d.getDate()).padStart(2, '0');
  return `${yy}${mm}${dd}144000`;
}

function toBase64(value: string): string {
  return btoa(value);
}

export async function sendOtp(mobile: string): Promise<void> {
  const clean = mobile.replace(/\D/g, '').slice(-10);
  if (clean.length !== 10) {
    throw new Error('Enter a valid 10-digit Jio mobile number.');
  }

  logDiag('info', 'AUTH', `Sending OTP to +91******${clean.slice(-4)}`);
  const res = await xhrRequest({
    method: 'POST',
    url: JIO_URLS.sendOtp,
    headers: buildLoginHeaders(),
    body: JSON.stringify({ number: toBase64(`+91${clean}`) }),
  });

  if (res.status === 204 || (res.status >= 200 && res.status < 300)) {
    logDiag('info', 'AUTH', 'OTP sent successfully.');
    return;
  }

  let msg = `OTP request failed (HTTP ${res.status})`;
  try {
    const parsed = JSON.parse(res.responseText) as { message?: string; errors?: Array<{ message?: string }> };
    msg = parsed.message || parsed.errors?.[0]?.message || msg;
  } catch {
    // Keep default status message.
  }
  logDiag('error', 'AUTH', msg);
  throw new Error(msg);
}

export async function verifyOtp(mobile: string, otp: string): Promise<JioCredentials> {
  const cleanMobile = mobile.replace(/\D/g, '').slice(-10);
  const cleanOtp = otp.replace(/\D/g, '');
  if (cleanMobile.length !== 10 || cleanOtp.length < 4) {
    throw new Error('Enter both your 10-digit number and OTP.');
  }

  const deviceId = getOrCreateDeviceId();
  logDiag('info', 'AUTH', `Verifying OTP (deviceId=${deviceId.slice(0, 6)}…)`);

  const res = await xhrRequest({
    method: 'POST',
    url: JIO_URLS.verifyOtp,
    headers: buildLoginHeaders(),
    body: JSON.stringify({
      number: toBase64(`+91${cleanMobile}`),
      otp: cleanOtp,
      deviceInfo: {
        consumptionDeviceName: JIO_APP.deviceModel,
        info: {
          type: 'android',
          platform: { name: JIO_APP.deviceModel },
          androidId: deviceId,
        },
      },
    }),
  });

  if (res.status < 200 || res.status >= 300) {
    let msg = `OTP verification failed (HTTP ${res.status})`;
    try {
      const parsed = JSON.parse(res.responseText) as { message?: string; errors?: Array<{ message?: string }> };
      msg = parsed.message || parsed.errors?.[0]?.message || msg;
    } catch {
      // Keep default.
    }
    logDiag('error', 'AUTH', msg);
    throw new Error(msg);
  }

  const data = JSON.parse(res.responseText) as {
    authToken?: string;
    refreshToken?: string;
    ssoToken?: string;
    sessionAttributes?: { user?: { subscriberId?: string; unique?: string } };
  };

  if (!data.authToken || !data.ssoToken) {
    throw new Error('Jio returned an incomplete login response.');
  }

  const subscriberId = data.sessionAttributes?.user?.subscriberId || '';
  const uniqueId = data.sessionAttributes?.user?.unique || '';
  const now = Date.now();

  const creds: JioCredentials = {
    accessToken: data.authToken,
    refreshToken: data.refreshToken || '',
    ssoToken: data.ssoToken,
    crm: subscriberId,
    subscriberId,
    uniqueId,
    deviceId,
    mobile: cleanMobile,
    lastAccessRefresh: now,
    lastSsoRefresh: now,
  };

  saveCredentials(creds);
  logDiag('info', 'AUTH', 'Signed in to JioTV successfully.');
  return creds;
}

// Single-flight token refresh to prevent parallel refreshToken calls from invalidating the session.
export async function ensureFreshTokens(forceAccess = false): Promise<JioCredentials | null> {
  const creds = loadCredentials();
  if (!creds) return null;

  const now = Date.now();
  const needAccess = forceAccess || now - creds.lastAccessRefresh > ACCESS_TOKEN_TTL_MS;
  const needSso = now - creds.lastSsoRefresh > SSO_TOKEN_TTL_MS;

  if (!needAccess && !needSso) return creds;
  if (refreshInFlight) return refreshInFlight;

  refreshInFlight = (async () => {
    const current = loadCredentials();
    if (!current) return null;

    let updated = { ...current };

    if (needAccess && current.refreshToken) {
      try {
        logDiag('info', 'AUTH', 'Refreshing access token…');
        const res = await xhrRequest({
          method: 'POST',
          url: JIO_URLS.refreshToken,
          headers: {
            accesstoken: current.accessToken,
            uniqueid: current.uniqueId,
            devicetype: JIO_APP.deviceType,
            versioncode: getVersionCode(),
            os: JIO_APP.os,
            'content-type': 'application/json',
          },
          body: JSON.stringify({
            appName: JIO_APP.appName,
            deviceId: current.deviceId,
            refreshToken: current.refreshToken,
          }),
        });
        if (res.status >= 200 && res.status < 300) {
          const body = JSON.parse(res.responseText) as { authToken?: string };
          if (body.authToken) {
            updated = { ...updated, accessToken: body.authToken, lastAccessRefresh: Date.now() };
            saveCredentials(updated);
            logDiag('info', 'AUTH', 'Access token refreshed.');
          }
        } else {
          logDiag('warn', 'AUTH', `Access token refresh HTTP ${res.status}`);
        }
      } catch (err) {
        logDiag('warn', 'AUTH', `Access refresh failed: ${(err as Error).message}`);
      }
    }

    if (needSso && updated.ssoToken) {
      try {
        logDiag('info', 'AUTH', 'Refreshing SSO token…');
        const res = await xhrRequest({
          method: 'POST',
          url: JIO_URLS.refreshSso,
          headers: buildAuthHeaders(updated),
          timeoutMs: 4000,
        });
        if (res.status >= 200 && res.status < 300) {
          const body = JSON.parse(res.responseText) as { ssoToken?: string };
          if (body.ssoToken) {
            updated = { ...updated, ssoToken: body.ssoToken, lastSsoRefresh: Date.now() };
            saveCredentials(updated);
            logDiag('info', 'AUTH', 'SSO token refreshed.');
          }
        } else {
          // Avoid stalling every channel zap on deprecated/404 loginotp/refresh endpoint.
          const backoffMs = res.status === 404 || res.status === 405 ? 6 * 60 * 60 * 1000 : 15 * 60 * 1000;
          updated = { ...updated, lastSsoRefresh: Date.now() - SSO_TOKEN_TTL_MS + backoffMs };
          saveCredentials(updated);
          logDiag('warn', 'AUTH', `SSO refresh HTTP ${res.status} — pausing SSO retries temporarily.`);
        }
      } catch (err) {
        updated = { ...updated, lastSsoRefresh: Date.now() - SSO_TOKEN_TTL_MS + 10 * 60 * 1000 };
        saveCredentials(updated);
        logDiag('warn', 'AUTH', `SSO refresh failed: ${(err as Error).message}`);
      }
    }

    return updated;
  })().finally(() => {
    refreshInFlight = null;
  });

  return refreshInFlight;
}

export async function fetchChannels(forceRefresh = false): Promise<ChannelListResult> {
  const cached = loadCachedJson<Channel[]>('channels');
  if (!forceRefresh && cached && Date.now() - cached.ts < CHANNELS_CACHE_TTL_MS && cached.data.length > 0) {
    return { channels: cached.data, fromCache: true };
  }

  const url = `${JIO_URLS.channels}&version=${encodeURIComponent(getVersionCode())}`;
  logDiag('info', 'CHANNELS', 'Fetching JioTV channel catalog…');

  const res = await xhrRequest({ url, timeoutMs: 15000 });
  if (res.status < 200 || res.status >= 300) {
    if (cached && cached.data.length > 0) {
      logDiag('warn', 'CHANNELS', `HTTP ${res.status}; serving cached channels.`);
      return { channels: cached.data, fromCache: true };
    }
    throw new Error(`Channel list failed (HTTP ${res.status}).`);
  }

  const json = JSON.parse(res.responseText) as {
    result?: Array<{
      channel_id: number;
      channel_name: string;
      channel_order?: number;
      channelCategoryId: number;
      channelLanguageId: number;
      channelLanguageIds?: Array<number | string>;
      audioLanguages?: Array<string | number>;
      audio_languages?: Array<string | number> | string;
      languages?: Array<string | number> | string;
      logoUrl?: string;
      isHD?: boolean;
      isCatchupAvailable?: boolean;
      isPremium?: boolean;
      is_premium?: boolean;
    }>;
  };

  const rawList = json.result || [];
  const channels: Channel[] = rawList.map((item, idx) => {
    const name = item.channel_name || `Channel ${item.channel_id}`;
    const isHd = Boolean(item.isHD) || /\bHD\b/i.test(name);
    const isPremium = Boolean(item.isPremium || item.is_premium);
    const primaryLang = LANGUAGE_NAMES[item.channelLanguageId] || 'Other';

    const audioSet = new Set<string>();
    if (primaryLang && primaryLang !== 'Other') audioSet.add(primaryLang);

    const extraSources: Array<Array<string | number> | string | undefined> = [
      item.channelLanguageIds,
      item.audioLanguages,
      item.audio_languages,
      item.languages,
    ];
    for (const src of extraSources) {
      if (!src) continue;
      const list = Array.isArray(src) ? src : String(src).split(/[,;|/]+/);
      for (const entry of list) {
        const norm = normalizeLanguageName(entry);
        if (norm) audioSet.add(norm);
      }
    }
    for (const inferred of inferAudioLanguages(name, primaryLang)) {
      audioSet.add(inferred);
    }

    const audioLanguages = audioSet.size > 1 ? Array.from(audioSet) : undefined;

    return {
      id: Number(item.channel_id),
      name,
      number: item.channel_order || idx + 1,
      categoryId: item.channelCategoryId,
      category: CATEGORY_NAMES[item.channelCategoryId] || 'General',
      languageId: item.channelLanguageId,
      language: primaryLang,
      audioLanguages,
      logoUrl: item.logoUrl
        ? item.logoUrl.startsWith('http')
          ? item.logoUrl
          : `${JIO_URLS.logoBase}${item.logoUrl}`
        : '',
      isHd,
      isCatchupAvailable: Boolean(item.isCatchupAvailable),
      isPremium,
      isDrmHint: /star\s|movies now|mnx|romedy|disney|national geo|nat geo/i.test(name),
    };
  });

  saveCachedJson('channels', channels);
  logDiag('info', 'CHANNELS', `Loaded ${channels.length} channels.`);
  return { channels, fromCache: false };
}

export async function fetchChannelEpg(channelId: number, dayOffset = 0): Promise<EpgProgram[]> {
  const cacheKey = `epg.${channelId}.${dayOffset}`;
  const cached = loadCachedJson<EpgProgram[]>(cacheKey);
  if (cached && Date.now() - cached.ts < 20 * 60 * 1000) {
    return cached.data;
  }

  const url = `${JIO_URLS.epgBase}?offset=${dayOffset}&channel_id=${channelId}`;
  const res = await xhrRequest({ url, timeoutMs: 10000 });
  if (res.status < 200 || res.status >= 300) {
    return cached?.data || [];
  }

  const data = JSON.parse(res.responseText) as {
    epg?: Array<{
      srno?: number | string;
      showId?: string;
      showname?: string;
      description?: string;
      showCategory?: string;
      startEpoch?: number;
      endEpoch?: number;
      showtime?: string;
      episodePoster?: string;
      isCatchupAvailable?: boolean;
    }>;
  };

  const list: EpgProgram[] = (data.epg || []).map((p) => {
    const startMs = Number(p.startEpoch || 0);
    const endMs = Number(p.endEpoch || startMs + 30 * 60 * 1000);
    const d = new Date(startMs);
    const showDate = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(
      d.getDate(),
    ).padStart(2, '0')}`;
    const showTime = (p.showtime || '').replace(/:/g, '');
    return {
      id: `${channelId}-${p.showId || p.srno || startMs}`,
      channelId,
      title: p.showname || 'Scheduled Program',
      description: p.description || '',
      category: p.showCategory || '',
      startEpochMs: startMs,
      endEpochMs: endMs,
      showDate,
      showTime,
      srno: String(p.srno || formatSrnoToday()),
      posterUrl: p.episodePoster ? `${JIO_URLS.showPosterBase}${p.episodePoster}` : undefined,
      isCatchupAvailable: Boolean(p.isCatchupAvailable),
    };
  });

  saveCachedJson(cacheKey, list);
  return list;
}

export async function resolveStreamUrl(
  channel: Channel,
  catchup?: EpgProgram,
  retryAfterRefresh = true,
): Promise<StreamSource> {
  const creds = await ensureFreshTokens(false);
  if (!creds) {
    throw new Error('Not signed in. Sign in with your Jio number first.');
  }

  const srno = catchup?.srno || formatSrnoToday();
  const params = new URLSearchParams();
  params.set('channel_id', String(channel.id));
  params.set('stream_type', catchup ? 'Catchup' : 'Seek');
  if (catchup) {
    params.set('srno', srno);
    params.set('showtime', catchup.showTime);
    params.set('begin', `${catchup.showDate}T${catchup.showTime || '000000'}`);
    const endDate = new Date(catchup.endEpochMs);
    const endStr = `${endDate.getFullYear()}${String(endDate.getMonth() + 1).padStart(2, '0')}${String(
      endDate.getDate(),
    ).padStart(2, '0')}T${String(endDate.getHours()).padStart(2, '0')}${String(
      endDate.getMinutes(),
    ).padStart(2, '0')}${String(endDate.getSeconds()).padStart(2, '0')}`;
    params.set('end', endStr);
  }

  const headers = {
    ...buildAuthHeaders(creds, channel.id, srno),
    'content-type': 'application/x-www-form-urlencoded',
  };

  logDiag('info', 'PLAYBACK', `Requesting URL for ${channel.name} (#${channel.id})`);
  let res = await xhrRequest({
    method: 'POST',
    url: JIO_URLS.getUrl,
    headers,
    body: params.toString(),
  });

  // Only refresh token on HTTP 419 (expired session), never on 403 refused channels.
  if (res.status === 419 && retryAfterRefresh) {
    logDiag('warn', 'PLAYBACK', 'HTTP 419 session expired — refreshing token once.');
    await ensureFreshTokens(true);
    return resolveStreamUrl(channel, catchup, false);
  }

  // Fallback to v1/geturl if v1.1 returns 404.
  if (res.status === 404) {
    res = await xhrRequest({
      method: 'POST',
      url: JIO_URLS.getUrlFallback,
      headers,
      body: params.toString(),
    });
  }

  if (res.status === 403) {
    throw new Error('This channel is unavailable or outside your Jio plan (HTTP 403).');
  }

  if (res.status < 200 || res.status >= 300) {
    throw new Error(`Stream URL request failed (HTTP ${res.status}).`);
  }

  const json = JSON.parse(res.responseText) as {
    code?: number;
    message?: string;
    result?: string;
    mpd?: { result?: string; key?: string };
  };

  const authHeaders = buildAuthHeaders(creds, channel.id, srno);

  if (json.mpd?.result) {
    logDiag('info', 'PLAYBACK', `${channel.name} resolved as DASH/Widevine.`);
    return {
      channelId: channel.id,
      kind: 'dash',
      url: json.mpd.result,
      licenseUrl: json.mpd.key,
      headers: authHeaders,
      isCatchup: Boolean(catchup),
      rawCode: json.code,
      rawMessage: json.message,
    };
  }

  if (json.result) {
    const isDash = /\.mpd(\?|$)/i.test(json.result);
    logDiag('info', 'PLAYBACK', `${channel.name} resolved as ${isDash ? 'DASH' : 'HLS'}.`);
    return {
      channelId: channel.id,
      kind: isDash ? 'dash' : 'hls',
      url: json.result,
      headers: authHeaders,
      isCatchup: Boolean(catchup),
      rawCode: json.code,
      rawMessage: json.message,
    };
  }

  throw new Error(json.message || 'Jio returned an empty stream URL for this channel.');
}

export function logoutJio(): void {
  saveCredentials(null);
  logDiag('info', 'AUTH', 'Signed out and cleared local tokens.');
}
