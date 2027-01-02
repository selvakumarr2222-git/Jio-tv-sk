# JTV Live — Samsung Tizen TV (`.wgt`)

A lightweight, remote-first Live TV client built with **Vite + TypeScript + `hls.js` + Shaka Player**, styled with a calm near-black + warm amber "Everyday" 10-foot TV UI inspired by `F-e-n-y-x/JioTV-AndroidTV-`.

Designed specifically as a **Phase 1 pure-web `.wgt`** targeting **2026 Samsung Mini LED TVs (Tizen 10.0 / Chromium M130)** (manifest `required_version="5.5"` so it also loads on older sets).

## Features
- **Standalone JioTV API client** (`src/api/jiotv.ts`): OTP login, single-flight token refresh (proactive + HTTP `419` only), cached channel catalog, 3-hour EPG time grid with Catch-up/Replay URL support, and `geturl` resolution.
- **Demo Preview Mode**: Explore the entire UI, D-pad navigation, EPG grid, and HLS player immediately before signing in with Jio OTP.
- **Dual Stream Engine** (`src/player/engine.ts`):
  - `hls.js` tuned for fast HD startup & rock-steady live playback (worker + software AES, prefetch enabled, `OPTIONS`-free media segment requests, 3.5 Mbps optimistic start, deeper `/HLSPartner/` live buffer & 7s timeout, and automatic one-shot `403`/`410` recovery).
  - `shaka-player` (lazy-loaded) with **warm instance reuse** across consecutive DASH/Widevine zaps (`unload()` instead of `destroy()`), hardware-first DRM robustness (`HW_SECURE_DECODE` → `HW_SECURE_CRYPTO` → `SW_SECURE_CRYPTO`), segment prefetching, and gentle anti-judder `liveSync` (±0.5%).
- **Fast Channel Zapping** (`src/api/streamCache.ts`):
  - In-memory LRU `StreamUrlCache` keyed by access token and `__hdnea__` expiry (20s safety margin, consumed once on load).
  - Quietly pre-resolves the previous and next channels 1.8s after playback begins so `↑`/`↓` (`CH±`) skip the `geturl` round-trip.
- **Multi-Audio Language Merging**: Channels with multiple audio languages (e.g., Disney, Hungama, Cartoon Network, Pogo, Nick, Sony YAY, Discovery, Nat Geo — from API metadata, pan-India inference, or learned playback tracks) appear inside every matching language list **under their real categories** (e.g., Kids channels under Kids — no separate Multi-Audio category), plus a **Preferred Audio Track** setting.
- **Channel Removal & Restore**: Hide unnecessary channels from the player Options drawer or **Settings → Manage / Remove Channels**, and restore individual or all removed channels anytime.
- **Samsung TV Remote & UX** (`src/platform/tizen.ts`, `src/platform/focus.ts`):
  - Registers `ChannelUp`, `ChannelDown`, `MediaPlayPause`, `MediaRewind`, `MediaFastForward`, `Info`, color keys, and digits `0–9` via `tizen.tvinputdevice.registerKeyBatch()` (plus `Space` for Play/Pause).
  - Fast geometric D-pad focus engine without per-keypress style scans.
  - Hold `OK` on any channel to toggle Favourites.
  - Streamlined navigation: opens straight on **Live TV** (no Home tab); press `→` from **Live TV** to jump straight into the channel list.
  - In-player overlays: press `OK` to bring up the **centered Play/Pause + `-10s` Rewind / `+10s` Forward** overlay along with the bottom channel card (auto-hides reliably once playback starts). Traditional TV zapping: `↑`/`CH+` goes to the **next** channel and `↓`/`CH-` goes to the **previous** channel. `←` opens the **floating rounded** channel drawer (browse with `↑`/`↓`, press `OK` to tune), `→` opens the Options panel, digits jump by channel number.
  - **IPTV & Live TV Addons** (`Settings → IPTV Playlists & Live TV Addons`): add custom M3U playlists, direct `.m3u8`/`.mpd` live URLs, or Stremio-style Live TV addon `manifest.json` URLs with a **Tamil Only** filter toggle.
  - **Large TV Reading & Themes** (`Settings → Display & Playback`): `Normal` / `Large` / `XL` text sizes for 55"–65"+ TVs plus `Dark` / `Light` / `System` appearance themes.
  - **Tap-to-Edit Remote Inputs**: text boxes stay `readonly` during D-pad navigation so the Samsung TV keyboard only opens when you press **OK**.
  - **Default Free Tamil IPTV & Offline Cleanup** (`Settings → IPTV Playlists & Live TV Addons`): preloaded with free public Tamil channels via `iptv-org` (Mei Alai TV, Oli TV, DD Tamil HD, Kalaignar TV, Polimer News & more), auto-removes dead/offline channels on playback failure, plus a one-click **Clean Offline** check.
  - **Direct Channel Number Entry**: press `0–9` from either **Live TV** or fullscreen playback to jump directly to a channel number (press `OK` to tune immediately).
  - **Seamless Mid-Stream Playback**: proactive raw in-flight `__hdnea__` token rewriting (`hls.js` custom loader + Shaka request filter) before expiry, stall watchdog, soft `startLoad()`/`swapAudioCodec()` recovery, and progressive reconnect backoff adapted from `F-e-n-y-x/JioTV-AndroidTV-` (Apache 2.0).
  - **Backup & Restore** (`Settings → Backup & Restore`): export/import `.json` backup files or copy/paste backup text (`JSON` or compact `JTV1:` code) covering settings, theme, text size, language filter, favourites, removed channels, custom IPTV/addon URLs, and offline list.
- **Log Capture & Diagnostics** (`Settings → Logs & Diagnostics`, reachable immediately via the top quick-jump bar): auto-captures uncaught JS/Promise/video/Shaka/HLS/AVPlay/XHR/network/visibility errors in a **dedicated error buffer** (never overwritten by zapping info logs, with secrets & phone numbers masked), toggleable verbose **Capture Logs**, **Share QR** (**`Save .TXT to Phone`** raw `.txt` default + **`Open & Copy`** toggle, 24h auto-expiry), **Full-Screen View** (paged large-text log viewer), **Mark Bug** (or press **Blue** on your Samsung remote anytime while watching), **Copy Logs**, and **Export `.TXT`**.

## Build & Package `.wgt`

```bash
npm install
npm run package
```

Output: `out/JTV-Tizen-0.13.0-unsigned.wgt` (plus SHA-256 hash).

For local browser preview:
```bash
npm run dev
```

## Install on a 2026 Samsung TV (Tizen 10)
1. On the TV, press **Home → Apps**, scroll down to **App Settings**, then type **`12345`** on the remote.
2. Turn **Developer Mode ON**, enter the IP address of your phone or PC, then power-cycle the TV (hold Power ~2 seconds).
3. Sideload `out/JTV-Tizen-0.13.0-unsigned.wgt` using **Apps2Samsung** (handles free Samsung account certificate + DUID signing automatically), or with Tizen Studio CLI:
   ```bash
   TIZEN_PROFILE=<your-profile> npm run package
   ```

## Phase 2 Note (if `403` / DRM errors appear on TV)
Because Samsung Tizen 10 no longer exposes `wrt:service` for sideloaded JS background services, test both an AES-HLS channel and a Widevine DASH channel directly on your TV first and check **Settings → Diagnostics**:
- If Jio's key server rejects browser `Origin` headers (`HTTP 403`) or Shaka returns `6007`/`6008`, the clean upgrade path on Tizen 10 is adding a small **`.NET 8.0` background service (`.tpk`)** in a hybrid package listening on `127.0.0.1` to strip `Origin` and inject auth headers.
- All JioTV endpoints and `versionCode` live in `src/api/constants.ts` (and `versionCode` can also be edited right inside **Settings**).

## Credits & Legal Disclaimer
- Caching (`StreamUrlCache`), partner-CDN live-offset tuning (`/HLSPartner/`), optimistic HD start, and gentle anti-judder playback ideas are adapted from the open-source [`F-e-n-y-x/JioTV-AndroidTV-`](https://github.com/F-e-n-y-x/JioTV-AndroidTV-) project (Apache License 2.0).
- Independent, unofficial client for personal use with your own valid Jio account. Not affiliated with or endorsed by Jio, JioTV, or Reliance.
