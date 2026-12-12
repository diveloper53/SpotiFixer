# SpotiFixer

A simple Android utility for Spotify that unlocks queue control and, *sometimes*, even removes ads. Unlike unofficial or modified Spotify clients, SpotiFixer does not modify the official app and relies on Spotify's own mechanisms to achieve the desired behavior.

Basically, SpotiFixer runs a desktop-mode Firefox engine (GeckoView) in the background with `open.spotify.com` and **uBlock Origin** enabled, making Spotify think you are listening from a PC. It also includes several small fixes to bring the experience closer to the native Spotify app (remote volume fixes, headset auto-pause fix, auto device selection, etc.).

## Highlights

* **No Spotify Client Modification**: Not a mod or patched APK.
* **Works with the Official App**: Lets you keep using the official Spotify Android client while controlling playback via Spotify Connect.
* **Uses Official Spotify Mechanisms**: Leverages Spotify's built-in desktop web player and Connect session handoff rather than piracy or API spoofing.
* **Desktop Playback Mode**: Makes Spotify treat your device as a PC, unlocking full queue management and reducing ad interruptions.

## Features

* **Background Desktop Session (`open.spotify.com`)**: Runs a persistent background foreground service (`GeckoBackgroundService`) hosting a desktop-configured GeckoView session.
* **Ad Blocking (uBlock Origin)**: Bundles and toggles **uBlock Origin** (`assets/uBlock0/`) to block audio and banner ads at the browser level.
* **Auto Device Selection**: Optional WebExtension (`assets/autoDeviceSelect/`) that automatically switches active playback to the SpotiFixer browser session.
* **Volume Fix (`volumeSync`, EXPERIMENTAL)**: Syncs Spotify's web volume slider with Android's system `STREAM_MUSIC` volume:
  * **Delta (Anchor) Mode**: Keeps the web slider pinned to a configurable anchor point and translates volume changes into relative Android media volume steps.
  * **Sync Mode**: Maps the Spotify web slider directly to Android's media volume level.
* **Headset Auto-Pause (`headsetPause`)**: Automatically pauses playback when wired or Bluetooth headphones are disconnected (`ACTION_AUDIO_BECOMING_NOISY` / `ACTION_HEADSET_PLUG`).
* **Onboarding & Persistent Settings**: Guided setup for Spotify login and required Android permissions (notifications, battery optimization exemption, and overlay permission), with all preferences saved via Jetpack DataStore.

## Requirements & Permissions

* **Android 8.0+** (Kotlin, Jetpack Compose, Mozilla GeckoView)
* **Notifications (`POST_NOTIFICATIONS`)**: Required to keep the foreground playback service running.
* **Ignore Battery Optimizations**: Prevents Android from terminating the background GeckoView session.
* **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)**: Allows attaching the 0×0 background `GeckoView` surface so playback continues reliably in the background (just a crutch).

## Building

Clone the repository and build a debug APK with Gradle:

```bash
./gradlew assembleDebug
```

Or just use Android Studio btw.

## License
Licensed under the GNU General Public License v2.0 (GNU GPL v2).

## Disclaimer
SpotiFixer is an independent free utility and is not affiliated with, endorsed, or supported by Spotify AB.