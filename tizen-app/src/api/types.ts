export interface Channel {
  id: number;
  name: string;
  number: number;
  categoryId: number;
  category: string;
  languageId: number;
  language: string;
  audioLanguages?: string[];
  logoUrl: string;
  isHd: boolean;
  isCatchupAvailable: boolean;
  isPremium: boolean;
  isDrmHint: boolean;
  demoStreamUrl?: string;
  demoStreamType?: 'hls' | 'dash';
}

export interface EpgProgram {
  id: string;
  channelId: number;
  title: string;
  description: string;
  category: string;
  startEpochMs: number;
  endEpochMs: number;
  showDate: string; // YYYYMMDD
  showTime: string; // HHMMSS
  srno: string;
  posterUrl?: string;
  isCatchupAvailable: boolean;
}

export interface StreamSource {
  channelId: number;
  kind: 'hls' | 'dash' | 'demo';
  url: string;
  licenseUrl?: string;
  headers: Record<string, string>;
  cookieHeader?: string;
  isCatchup: boolean;
  rawCode?: number;
  rawMessage?: string;
}

export interface ChannelListResult {
  channels: Channel[];
  fromCache: boolean;
}

export interface ApiErrorInfo {
  status: number;
  code?: string;
  message: string;
}
