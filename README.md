# Teleprompter

An Android teleprompter that floats your script **right under the front camera**, on top of any camera app (Samsung Camera, Instagram, TikTok, Zoom…). You read next to the lens, so in the video you look like you're talking to the camera, not reading.

The text is drawn on your screen only. It never appears in the recording.

<p>
  <img src="docs/strip.png" width="300" alt="The prompter strip sitting under the camera notch">
  &nbsp;
  <img src="docs/strip-playing.png" width="400" alt="Close-up of the strip while scrolling">
</p>

## Features
- **Finds the camera hole automatically.** The strip sits just below the punch-hole or notch, centred on it, and you can drag it to fine-tune.
- **Reading line at the top.** The line nearest the lens is bright and marked ▶. The lines below are dimmed, so your eyes stay up.
- **Speed in words per minute.** The app shows how long your script takes at that speed.
- **Touch controls:** tap to play or pause, and drag the text to go back or skip ahead. Buttons: back 2 lines, − / + speed, move, close.
- **Bluetooth clicker support.** Works with cheap camera-shutter remotes:
  - click to play or pause, double-click to go back 2 lines
  - or a mode where one click starts the camera recording **and** the scrolling together
- **Script markers:** `**word**` highlights a word, and `[PAUSE]` stops the scrolling until you continue.
- 3-2-1 countdown, a progress bar, and settings for text size, lines shown (1–5), strip width and background opacity.
- **No internet permission.** Your scripts never leave the phone.

## Install
Download the APK from [Releases](../../releases), or build it yourself (see below).

1. Open the APK on your phone and allow **Install unknown apps**.
2. Open Teleprompter and allow **Appear on top** (on some phones this is called "Display over other apps").

> **"App blocked to protect your device"?** In some countries, Google Play Protect blocks any app that has an Accessibility service when it's installed from a browser or chat app. The clicker feature uses one. To install, turn off **Play Store → profile → Play Protect → ⚙ → Scan apps with Play Protect**, install the APK, then turn it back on. You can also install with `adb install` from a computer, which this block doesn't apply to.

## Using a Bluetooth clicker
Camera-shutter clickers usually send a **Volume Up** key press. Teleprompter catches it with an Accessibility service called **Teleprompter clicker**. The service only reacts to Bluetooth devices, and only while the strip is on screen. It can't read your screen, and your phone's own volume buttons work as normal.

1. Pair the clicker in Bluetooth settings.
2. In the app, tap **Turn on clicker control** → Installed apps → **Teleprompter clicker** → on.
3. If the switch is greyed out with "Restricted setting" (this happens on Android 13+ for apps installed from a file): tap **App info** in the app → **⋮** → **Allow restricted settings**, then repeat step 2.
4. Press the clicker on the main screen. The **Last button** line shows which key it sends.

## Build
You need the Android SDK (API 36) and JDK 17–21. Android Studio's bundled JDK works.

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. If Gradle can't find the SDK, create `local.properties` with `sdk.dir=/path/to/Android/sdk`.

Tech: Kotlin with plain Android Views. There are no third-party dependencies.

| File | Purpose |
|---|---|
| `OverlayService.kt` | Floating window, cutout positioning, notification |
| `PrompterView.kt` | Scrolling, dimming, countdown, touch scrubbing |
| `ClickerService.kt` | Accessibility key filter for Bluetooth clickers |
| `ScriptFormatter.kt` | `**bold**` and `[PAUSE]` markup |
| `MainActivity.kt` | Script editor and settings |

## Ideas / not done yet
- Multiple saved scripts, sections with jump-to-section, rehearsal mode
- Landscape mode (the strip is designed for portrait)
- Scrolling that follows your voice (needs its own recorder, because the camera app holds the microphone)

Pull requests welcome.

## License
[MIT](LICENSE)
