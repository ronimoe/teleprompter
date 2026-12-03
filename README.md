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
- **Bluetooth clicker support.** Works with cheap camera-shutter remotes: click to play or pause, double-click to go back 2 lines. No setup or special permissions.
- **Script markers:** `**word**` highlights a word, and `[PAUSE]` stops the scrolling until you continue.
- 3-2-1 countdown, a progress bar, and settings for text size, lines shown (1–5), strip width and background opacity.
- **No internet permission.** Your scripts never leave the phone.

## Install
Download the APK from [Releases](../../releases), or build it yourself (see below).

1. Open the APK on your phone and allow **Install unknown apps**.
2. Open Teleprompter and allow **Appear on top** (on some phones this is called "Display over other apps").

## Using a Bluetooth clicker
Camera-shutter clickers usually send a **Volume Up** key press. While the strip is open, it takes the phone's button presses, so the clicker's press goes to the strip instead of the camera app. No Accessibility service or special permission is needed, so banking and payment apps that block Accessibility services aren't affected. Only presses from Bluetooth devices control the strip. Your phone's own volume buttons still change the volume.

1. Pair the clicker in Bluetooth settings.
2. Open the strip. Click to play or pause, and double-click to go back 2 lines.
3. To check which key your clicker sends, press it on the app's main screen. The **Last button** line shows it.

While the strip is open:
- **Start recording with the camera's on-screen button.** The camera's volume-key shutter doesn't work, because the strip has the buttons.
- **The first Back pauses the clicker** and gives the buttons back to the camera. Tap the text to take them again.
- **Typing in other apps works as normal.** While the main Teleprompter screen is in front, the strip leaves the buttons alone so you can edit your script.

## Build
You need the Android SDK (API 36) and JDK 17–21. Android Studio's bundled JDK works.

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. If Gradle can't find the SDK, create `local.properties` with `sdk.dir=/path/to/Android/sdk`.

Tech: Kotlin with plain Android Views. There are no third-party dependencies.

| File | Purpose |
|---|---|
| `OverlayService.kt` | Floating window, cutout positioning, clicker key focus, notification |
| `PrompterView.kt` | Scrolling, dimming, countdown, touch scrubbing |
| `ClickerKeys.kt` | Bluetooth clicker key handling |
| `ScriptFormatter.kt` | `**bold**` and `[PAUSE]` markup |
| `MainActivity.kt` | Script editor and settings |

## Ideas / not done yet
- Multiple saved scripts, sections with jump-to-section, rehearsal mode
- Landscape mode (the strip is designed for portrait)
- Scrolling that follows your voice (needs its own recorder, because the camera app holds the microphone)

Pull requests welcome.

## License
[MIT](LICENSE)
