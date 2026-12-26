import type { Channel, EpgProgram } from './types';

// Realistic sample catalog used when the user selects "Preview UI (Demo)" before signing in with Jio OTP.
// Includes public HLS test stream URLs so playback OSD/controls can be tested immediately.
const PUBLIC_HLS_SAMPLE = 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8';

export function buildDemoChannels(): Channel[] {
  const entries: Array<{
    id: number;
    name: string;
    categoryId: number;
    category: string;
    languageId: number;
    language: string;
    audioLanguages?: string[];
    isHd: boolean;
    isPremium?: boolean;
    isDrmHint?: boolean;
  }> = [
    { id: 144, name: 'Colors HD', categoryId: 5, category: 'Entertainment', languageId: 1, language: 'Hindi', isHd: true, isPremium: true },
    { id: 155, name: 'Sony Entertainment HD', categoryId: 5, category: 'Entertainment', languageId: 1, language: 'Hindi', isHd: true, isPremium: true },
    { id: 177, name: 'Star Plus HD', categoryId: 5, category: 'Entertainment', languageId: 1, language: 'Hindi', isHd: true, isPremium: true, isDrmHint: true },
    { id: 291, name: 'SAB TV HD', categoryId: 5, category: 'Entertainment', languageId: 1, language: 'Hindi', isHd: true },
    { id: 471, name: 'Sony MAX HD', categoryId: 6, category: 'Movies', languageId: 1, language: 'Hindi', isHd: true },
    { id: 474, name: 'Star Gold HD', categoryId: 6, category: 'Movies', languageId: 1, language: 'Hindi', isHd: true, isDrmHint: true },
    { id: 482, name: 'Movies Now HD', categoryId: 6, category: 'Movies', languageId: 6, language: 'English', isHd: true, isDrmHint: true },
    { id: 198, name: 'Star Sports 1 HD', categoryId: 8, category: 'Sports', languageId: 6, language: 'English', audioLanguages: ['English', 'Hindi', 'Tamil', 'Telugu', 'Kannada'], isHd: true, isPremium: true, isDrmHint: true },
    { id: 204, name: 'Sony Sports Ten 1 HD', categoryId: 8, category: 'Sports', languageId: 6, language: 'English', audioLanguages: ['English', 'Hindi', 'Tamil', 'Telugu'], isHd: true, isPremium: true },
    { id: 173, name: 'Aaj Tak HD', categoryId: 12, category: 'News', languageId: 1, language: 'Hindi', isHd: true },
    { id: 502, name: 'NDTV 24x7', categoryId: 12, category: 'News', languageId: 6, language: 'English', isHd: false },
    { id: 514, name: 'India Today', categoryId: 12, category: 'News', languageId: 6, language: 'English', isHd: true },
    { id: 611, name: 'Discovery HD World', categoryId: 10, category: 'Infotainment', languageId: 6, language: 'English', audioLanguages: ['English', 'Hindi', 'Tamil', 'Telugu', 'Malayalam', 'Kannada'], isHd: true },
    { id: 618, name: 'National Geographic HD', categoryId: 10, category: 'Infotainment', languageId: 1, language: 'Hindi', audioLanguages: ['Hindi', 'English', 'Tamil', 'Telugu', 'Bengali'], isHd: true, isDrmHint: true },
    { id: 702, name: 'MTV Beats HD', categoryId: 13, category: 'Music', languageId: 1, language: 'Hindi', isHd: true },
    { id: 810, name: 'Nick HD+', categoryId: 7, category: 'Kids', languageId: 1, language: 'Hindi', audioLanguages: ['Hindi', 'English', 'Tamil', 'Telugu', 'Kannada', 'Malayalam'], isHd: true },
    { id: 812, name: 'Disney Channel', categoryId: 7, category: 'Kids', languageId: 1, language: 'Hindi', isHd: false, isDrmHint: true },
    { id: 814, name: 'Hungama TV', categoryId: 7, category: 'Kids', languageId: 1, language: 'Hindi', isHd: false },
    { id: 912, name: 'Sun TV HD', categoryId: 5, category: 'Entertainment', languageId: 8, language: 'Tamil', isHd: true, isPremium: true },
    { id: 924, name: 'Star Maa HD', categoryId: 5, category: 'Entertainment', languageId: 11, language: 'Telugu', isHd: true, isDrmHint: true },
  ];

  return entries.map((e, i) => ({
    ...e,
    number: 101 + i,
    logoUrl: '',
    isCatchupAvailable: true,
    isPremium: Boolean(e.isPremium),
    isDrmHint: Boolean(e.isDrmHint),
    demoStreamUrl: PUBLIC_HLS_SAMPLE,
    demoStreamType: 'hls',
  }));
}

const SHOW_BANK: Record<string, string[]> = {
  Entertainment: ['Evening Prime Drama', 'Family Comedy Hour', 'Weekend Reality Special', 'Late Night Classics', 'Morning Chai Show'],
  Movies: ['Monsoon Blockbuster', 'Midnight Action Replay', 'Director’s Cut Cinema', 'Golden Era Matinee'],
  Sports: ['Live Match Build-Up', 'Live Cricket Coverage', 'Post-Match Analysis', 'Top 10 Moments'],
  News: ['Prime Time Debate', 'National Bulletin', 'Markets & Tech Wrap', 'World Tonight'],
  Infotainment: ['Wild India 4K', 'Mega Engineering', 'Deep Ocean Frontiers', 'Cosmic Atlas'],
  Music: ['Retro Acoustic Hits', 'Indie Evening Drive', 'Top 20 Countdown', 'Night Chillout'],
  Kids: ['Adventure Patrol', 'Curious Science Club', 'Cartoon Fiesta', 'Bedtime Tales'],
};

export function buildDemoEpg(channel: Channel, dayOffset = 0): EpgProgram[] {
  const names = SHOW_BANK[channel.category] || SHOW_BANK.Entertainment;
  const now = new Date();
  now.setHours(0, 0, 0, 0);
  now.setDate(now.getDate() + dayOffset);

  const programs: EpgProgram[] = [];
  let cursor = now.getTime();
  const endOfDay = cursor + 24 * 60 * 60 * 1000;
  let slot = channel.id % names.length;

  while (cursor < endOfDay) {
    const durationMin = (slot % 2 === 0 ? 60 : 45) + (channel.category === 'Movies' ? 60 : 0);
    const startMs = cursor;
    const endMs = Math.min(endOfDay, cursor + durationMin * 60 * 1000);
    const d = new Date(startMs);
    const showDate = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`;
    const showTime = `${String(d.getHours()).padStart(2, '0')}${String(d.getMinutes()).padStart(2, '0')}00`;

    programs.push({
      id: `demo-${channel.id}-${startMs}`,
      channelId: channel.id,
      title: names[slot % names.length],
      description: `Preview schedule entry for ${channel.name} (${channel.language}, ${channel.isHd ? 'HD' : 'SD'}). Sign in with Jio OTP for live JioTV EPG.`,
      category: channel.category,
      startEpochMs: startMs,
      endEpochMs: endMs,
      showDate,
      showTime,
      srno: `${showDate.slice(2)}${showTime}`,
      isCatchupAvailable: endMs <= Date.now(),
    });

    cursor = endMs;
    slot += 1;
  }

  return programs;
}
