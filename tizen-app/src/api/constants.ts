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

const EXPLICIT_REGIONAL_TOKENS = [
  'tamil', 'telugu', 'kannada', 'malayalam', 'bengali', 'bangla',
  'marathi', 'hindi', 'english', 'odia', 'oriya', 'gujarati',
  'punjabi', 'assamese', 'bhojpuri', 'urdu', 'nepali', 'kashmiri',
  'rajasthani', 'haryanvi', 'konkani', 'maithili', 'marwari', 'sanskrit',
];

const ENGLISH_ONLY_TOKENS = [
  'international', 'science', 'turbo', 'people', 'music', 'select', 'prime',
];

const PAN_INDIA_KIDS_MULTI_AUDIO = [
  'hungama', 'super hungama', 'disney channel', 'disney junior', 'disney hd',
  'disney', 'marvel hq', 'cartoon network', 'pogo', 'nickelodeon', 'nick jr',
  'nick junior', 'nick hd', 'nick', 'sonic', 'sony yay', 'discovery kids',
];

const MULTI_AUDIO_INFOTAINMENT_SPORTS = [
  'sony sports ten 4', 'ten 4', 'discovery channel', 'discovery hd',
  'discovery world', 'discovery', 'animal planet', 'history tv18',
  'national geographic', 'nat geo', 'sony bbc earth',
];

const SOUTH_MULTI_AUDIO = [
  'etv bal bharat', 'gubbare', 'chutti',
];

export function inferAudioLanguages(channelName: string, primaryLang: string): string[] {
  const n = (channelName || '').toLowerCase();
  const out = new Set<string>();
  const normPrimary = normalizeLanguageName(primaryLang);
  if (normPrimary) out.add(normPrimary);

  // If the channel name explicitly names a regional language (e.g. "Cartoon Network HD+ Tamil"),
  // include it and don't speculatively add unrelated languages.
  const matchedExplicit = EXPLICIT_REGIONAL_TOKENS.filter((tok) => n.includes(tok));
  if (matchedExplicit.length > 0) {
    for (const tok of matchedExplicit) {
      const norm = normalizeLanguageName(tok);
      if (norm) out.add(norm);
    }
    return Array.from(out);
  }

  if (ENGLISH_ONLY_TOKENS.some((tok) => n.includes(tok))) {
    return Array.from(out);
  }

  if (PAN_INDIA_KIDS_MULTI_AUDIO.some((tok) => n.includes(tok))) {
    for (const lang of ['English', 'Hindi', 'Tamil', 'Telugu', 'Malayalam', 'Kannada', 'Bengali', 'Marathi']) {
      out.add(lang);
    }
  } else if (MULTI_AUDIO_INFOTAINMENT_SPORTS.some((tok) => n.includes(tok))) {
    for (const lang of ['English', 'Hindi', 'Tamil', 'Telugu', 'Malayalam', 'Kannada']) {
      out.add(lang);
    }
  } else if (SOUTH_MULTI_AUDIO.some((tok) => n.includes(tok))) {
    for (const lang of ['Tamil', 'Telugu', 'Malayalam', 'Kannada', 'Hindi', 'English']) {
      out.add(lang);
    }
  }

  return Array.from(out);
}
