# QuestImmich

A lightweight **Vector / LSPosed** module for rooted Meta Quest 3 headsets that hijacks `com.oculus.metacam`'s native cloud-sync worker to upload screenshots and video recordings directly to your self-hosted [Immich](https://immich.app/) server—no background Immich Android app required!

## Features
- Hooks MetaCam's own `SimpleMediaSyncUtils` and `SimpleUploadMediaWorker` (uses Horizon OS's built-in WorkManager queue, Wi-Fi constraints, and deduplication)
- **Fail-closed safety:** only enables sync flags if the `doWork` hook succeeds, and aborts cleanly via `setThrowable` if internal lookups break on future OS updates—never failing open to Meta's cloud
- Marks uploaded captures as synced inside Horizon OS's own Gallery cache
- Built-in dark **Settings UI** (accessible from the App Library or Vector Manager) — no hardcoded URLs or API keys
- Enforces `https://` for External URLs to protect your API key, with an optional **Local LAN IP** override using real TLS + SNI verification for split-DNS / hairpin-NAT homelabs
- Automatic **Album sorting** (finds or creates your target album, default: `Quest`)
- **Test Connection** button to verify URL, API key, and album access

## Compatibility & Requirements
- Rooted **Meta Quest 3** (tested on **Horizon OS v203**)
- **Singularity / Magisk** with **Zygisk + Vector (LSPosed)**
- *Disclaimer:* This module hooks internal `com.oculus.metacam` classes (including obfuscated names such as `X.1p4` and `X.1G5`). Future Horizon OS updates that change MetaCam may require updating those references.

## Installation
1. Download `QuestImmich-v2.1.apk` from **Releases** and install it:
   ```bash
   adb install -r QuestImmich-v2.1.apk
   ```
2. Open **Vector Manager → Modules → Quest Immich** and toggle it **ON**.
3. On the scope screen, tap **`⋮` (top right) → Hide → uncheck `System apps`**, then check **`VR Metacam Quest` (`com.oculus.metacam`)**.
4. Force-restart MetaCam once:
   ```bash
   adb shell am force-stop com.oculus.metacam
   ```
5. Create an Immich API key with these permissions:
   - `asset.upload`
   - `album.read`
   - `album.create`
   - `albumAsset.create`
6. Open **Quest Immich** on your headset, enter your **External URL** (`https://...`), optional **Local LAN IP**, **API Key**, and **Album Name**, then tap **Save Settings** → **Test Connection**.

## Building from Source
Requires JDK 11+ and the Android SDK (`ANDROID_HOME` set, or located at `~/Android/Sdk`):
```bash
./build.sh
```
Output: `QuestImmich.apk`

## License
MIT
