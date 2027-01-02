# Omni JTV

Universal Live TV Android application (Phones, Tablets, and Android TV / Set-Top Boxes from a single APK) built with **Kotlin, Jetpack Compose, Material 3 Adaptive Layouts, Media3 (ExoPlayer), Room, and DataStore**.

## Key Features
- **First-Launch Onboarding Wizard:** High-contrast, large-text 3-step setup for App & Content Language, Default Picture Quality (up to 4K 2160p UHD), and Multi-Audio Language Priority.
- **Dual UI Modes:** Switchable between **Omni Grid** (oversized logos & bold TV focus borders) and **Classic List** (Fenyx JTV-inspired list with channel numbers, Current/Next EPG, and favorites).
- **Exact JioTV+ Channel Numbering:** Locked to `app/src/main/assets/channel_number_map.json` so playlist refreshes never shift channel numbers.
- **Global Cross-Language Channel Number Search:** Separates `allChannels` (`Map<Int, Channel>` O(1) lookup) from `displayedChannels`. Typing `0–9` on a TV remote (top-right OSD with 1.5s auto-tune) or tapping **Dial #** on Phone/Tablet searches ALL languages regardless of the active browsing filter.
- **Configurable TV Remote Mapping:** Supports Mode A (D-Pad Only), Mode B (Channel Buttons Only + D-Pad Quick Drawer), Mode C (Both), plus Up/Down direction inversion.
- **Media3 4K Playback & Fenyx JTV Settings Parity:** HLS/DASH up to 4K UHD (2160p), hardware decoding toggle, smart `Auto` aspect ratio (16:9 widescreen fill vs. 4:3 PAL SD fit), multi-audio & subtitle switcher, buffer profiles, auto-reconnect retries, and `Standard / Large / Extra Large` accessibility scaling.

## Building & Testing

### Option 1: Build APK in the Cloud (GitHub Actions — No PC Required)
1. Create a new repository on GitHub and push/upload the contents of `OmniJTV/` (including the hidden `.github/workflows/build-apk.yml` folder).
2. Open the repository's **Actions** tab (the workflow runs automatically on push to `main`/`master`, or click **Run workflow** manually).
3. Wait ~3–4 minutes for **Test & Build Universal APK** to finish, then download **OmniJTV-debug-apk** (`app-debug.apk`) from the run's **Artifacts** section.

### Option 2: Android Studio / Local Gradle
Open `OmniJTV/` in Android Studio (AGP 8.7.3, Kotlin 2.1.0, JDK 17) or run:
```bash
gradle testDebugUnitTest assembleDebug
```

---

## Samsung Tizen TV (`.wgt` — 2026 Mini LED / Tizen 10)

The standalone Samsung Smart TV web app lives in [`tizen-app/`](./tizen-app) (the existing Android app in `app/` is untouched).

- **Download ready-to-sideload `.wgt`:** Download [`tizen-app/releases/JTV-Tizen-0.14.0-unsigned.wgt`](./tizen-app/releases/JTV-Tizen-0.14.0-unsigned.wgt) directly, or from the [`tizen-v0.14.0` GitHub Release](https://github.com/selvakumarr2222-git/Jio-tv-sk/releases/tag/tizen-v0.14.0).
- **Install on TV (Tizen 10):** Open **Home → Apps → App Settings**, type **`12345`**, enable **Developer Mode** with your phone/PC IP, restart the TV, and sideload the `.wgt` via **Apps2Samsung** (auto-signs with your TV's DUID).
- **Build locally:**
  ```bash
  cd tizen-app
  npm ci
  npm run package
  ```
  See [`tizen-app/README.md`](./tizen-app/README.md) for architecture details and Phase 2 notes.
