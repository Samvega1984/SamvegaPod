# Privacy Policy for SamvegaPod

**Effective Date:** December 22, 2026  
**Application:** SamvegaPod (`com.samvegapod.app`)  
**Source Repository:** https://github.com/Samvega1984/SamvegaPod

SamvegaPod is an independent, open-source podcast player for Android based on [AntennaPod](https://github.com/AntennaPod/AntennaPod), licensed under the GNU General Public License v3.0 (GPL-3.0).

## Summary

SamvegaPod does **not** collect, store, sell, or share your personal information with the developer or any advertising or analytics network.

- **No accounts required**
- **No ads**
- **No analytics, telemetry, or tracking SDKs**
- **No developer-operated servers**

## Data Stored on Your Device

All app data is stored locally on your device, including:

- Podcast subscriptions, episode lists, queue, and favorites
- Playback history, listening progress, and playback statistics
- Downloaded episode audio/video files and cached artwork
- App preferences, Android Auto settings, and optional feed credentials (if you add password-protected podcasts)
- Local crash logs generated when an unexpected error occurs

You can delete all locally stored data at any time by clearing the app's storage in Android Settings or uninstalling SamvegaPod.

## Network Requests & Third-Party Services

Because SamvegaPod is a podcast client without its own backend servers, network requests go directly from your device to the services you choose to use. Each third-party service handles data under its own privacy policy.

### Podcast Feeds, Streaming, Downloads, and Artwork
When you subscribe to, refresh, stream, download, or view artwork for a podcast, your device connects directly to the podcast publisher's server (or its CDN/hosting provider). Those servers may receive standard network request data such as your IP address and HTTP user agent.

### Podcast Search & Discovery (Optional)
If you search for podcasts or browse the Discover screen, SamvegaPod sends your search query or country/category request directly to the directory you use:

- Apple iTunes Search / Lookup API
- Podcast Index
- Fyyd
- gpodder.net

### Synchronization (Optional)
Synchronization is disabled by default. If you explicitly configure a synchronization service—such as **gpodder.net** or a self-hosted **Nextcloud GPodder Sync** server—SamvegaPod sends your credentials, subscriptions, and episode playback actions directly to the server you chose.

### Android Auto, Wear OS, and Google Cast (Optional)
If you use Android Auto, Wear OS companion support, or Google Cast, SamvegaPod uses standard Android and Google Play Services APIs to communicate playback state and media controls between your phone and those devices.

### Crash Logs & Bug Reports
Crash logs are saved only on your device. They are **never** uploaded automatically. They are shared only if you manually choose to copy or export them (for example, when opening a bug report).

### Android Backup (Optional)
If you enable Android system backup on your device, your operating system may back up supported app preferences/OPML metadata according to your device's backup settings.

## Permissions

SamvegaPod only requests permissions needed for podcast functionality:

- **Internet & network/Wi-Fi state:** Refresh feeds, stream/download episodes, load artwork, and respect Wi-Fi/mobile-data preferences.
- **Foreground service & wake lock:** Keep podcast audio playing reliably when the screen is off or the app is in the background.
- **Notifications:** Show playback controls and optional episode/download/sync notifications.
- **Bluetooth:** Detect headset/car connections and handle media button controls.
- **Boot completed:** Restore scheduled background tasks (such as feed refresh) after device restart.
- **User-selected folders & files:** Only accessed when you explicitly add a local podcast folder, import/export a database or OPML backup, or choose a custom data folder.

## Children's Privacy

SamvegaPod does not knowingly collect personal information from anyone, including children under 13.

## Changes to This Policy

If this privacy policy is updated, the revised version will be posted in this repository with an updated effective date.

## Contact

If you have questions or concerns about this privacy policy, please open an issue at:  
https://github.com/Samvega1984/SamvegaPod/issues
