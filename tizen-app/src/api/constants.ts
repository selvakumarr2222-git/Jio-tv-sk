// JioTV API endpoints & constants (derived from open-source JioTV-Go & JTV v7.1.8 clients).
// Isolated here so versionCode or endpoint paths can be updated in one place.

export const JIO_URLS = {
  sendOtp: 'https://jiotvapi.media.jio.com/userservice/apis/v1/loginotp/send',
  verifyOtp: 'https://jiotvapi.media.jio.com/userservice/apis/v1/loginotp/verify',
  refreshToken: 'https://auth.media.jio.com/tokenservice/apis/v1/refreshtoken?langId=6',
  refreshSso: 'https://tv.media.jio.com/apis/v2.0/loginotp/refresh?langId=6',
  channels:
    'https://jiotv.data.cdn.jio.com/apis/v3.1/getMobileChannelList/get/?os=android&devicetype=phone&usertype=tvYR7NSNn7rymo3F',
  getUrl: 'https://jiotvapi.media.jio.com/playback/apis/v1.1/geturl?langId=6',
  getUrlFallback: 'https://jiotvapi.media.jio.com/playback/apis/v1/geturl?langId=6',
  epgBase: 'https://jiotv.data.cdn.jio.com/apis/v1.3/getepg/get',
  logoBase: 'https://jiotv.catchup.cdn.jio.com/dare_images/images/',
  showPosterBase: 'https://jiotv.catchup.cdn.jio.com/dare_images/shows/',
} as const;

export const JIO_APP = {
  appName: 'RJIL_JioTV',
  appKey: 'NzNiMDhlYzQyNjJm',
  userGroup: 'tvYR7NSNn7rymo3F',
  deviceModel: 'RMX1945',
  os: 'android',
  osVersion: '13',
  deviceType: 'phone',
  defaultVersionCode: '422',
} as const;

export const CATEGORY_NAMES: Record<number, string> = {
  5: 'Entertainment',
  6: 'Movies',
  7: 'Kids',
  8: 'Sports',
  9: 'Lifestyle',
  10: 'Infotainment',
  12: 'News',
  13: 'Music',
  15: 'Devotional',
  16: 'Business',
  17: 'Educational',
  18: 'Shopping',
  19: 'JioDarshan',
};

export const LANGUAGE_NAMES: Record<number, string> = {
  1: 'Hindi',
  2: 'Marathi',
  3: 'Punjabi',
  4: 'Urdu',
  5: 'Bengali',
  6: 'English',
  7: 'Malayalam',
  8: 'Tamil',
  9: 'Gujarati',
  10: 'Odia',
  11: 'Telugu',
  12: 'Bhojpuri',
  13: 'Kannada',
  14: 'Assamese',
  15: 'Nepali',
  16: 'French',
};

export const ACCESS_TOKEN_TTL_MS = 100 * 60 * 1000; // Refresh proactively before 2h expiry
export const SSO_TOKEN_TTL_MS = 20 * 60 * 60 * 1000; // Refresh proactively before 24h expiry
export const CHANNELS_CACHE_TTL_MS = 6 * 60 * 60 * 1000;

const LANG_ALIAS_MAP: Record<string, string> = {
  hi: 'Hindi', hin: 'Hindi', hindi: 'Hindi',
  ta: 'Tamil', tam: 'Tamil', tamil: 'Tamil',
  te: 'Telugu', tel: 'Telugu', telugu: 'Telugu',
  en: 'English', eng: 'English', english: 'English',
  ml: 'Malayalam', mal: 'Malayalam', malayalam: 'Malayalam',
  kn: 'Kannada', kan: 'Kannada', kannada: 'Kannada',
  bn: 'Bengali', ben: 'Bengali', bengali: 'Bengali', bangla: 'Bengali',
  mr: 'Marathi', mar: 'Marathi', marathi: 'Marathi',
  gu: 'Gujarati', guj: 'Gujarati', gujarati: 'Gujarati',
  pa: 'Punjabi', pan: 'Punjabi', punjabi: 'Punjabi',
  or: 'Odia', ori: 'Odia', odia: 'Odia', oriya: 'Odia',
  as: 'Assamese', asm: 'Assamese', assamese: 'Assamese',
  ur: 'Urdu', urd: 'Urdu', urdu: 'Urdu',
  bho: 'Bhojpuri', bhojpuri: 'Bhojpuri',
  ne: 'Nepali', nep: 'Nepali', nepali: 'Nepali',
  fr: 'French', fre: 'French', fra: 'French', french: 'French',
};

export function normalizeLanguageName(raw: string | number | undefined | null): string | null {
  if (raw === undefined || raw === null) return null;
  if (typeof raw === 'number') return LANGUAGE_NAMES[raw] || null;
  const cleaned = raw.trim().toLowerCase();
  if (!cleaned || cleaned === 'und' || cleaned === 'unknown') return null;
  const asNum = Number(cleaned);
  if (Number.isFinite(asNum) && LANGUAGE_NAMES[asNum]) return LANGUAGE_NAMES[asNum];
  const primary = cleaned.split(/[-_]/)[0];
  return LANG_ALIAS_MAP[cleaned] || LANG_ALIAS_MAP[primary] || null;
}

