# <img src="docs/icon.svg" width="40" height="40" align="absmiddle" alt=""> Joyride

An experimental port of OpenAI's Skydive to Android. **[Install Here](https://github.com/turtlesoupy/skydroid/releases/latest)**

[![Discord](https://img.shields.io/discord/1544483755685585028?label=Discord&logo=discord&logoColor=white&color=5865F2)](https://discord.gg/qYBbGmwBhr)

![The foil pouch, Joy’s greeting, ChatGPT sign-in, app access and Start button](docs/setup.jpg)

[Install the latest APK](https://github.com/turtlesoupy/skydroid/releases/latest) on an ARM64 phone running Android 14 or later. To try changes before release, build this branch with `./gradlew assembleDebug` and install `app/build/outputs/apk/debug/app-debug.apk`.

1. Drag the blue dot across the top of the pouch or tap the package. Meet Joy, the little pointer. Tap through the greeting or let it play.
2. Sign in with ChatGPT in your browser, then return to Joyride.
3. Choose **Enable app access** or **Skip for now**. In Android’s Accessibility settings, [tap **Joyride Controls** and turn on **Use Joyride Controls**](docs/controls.jpg). If you skip, Joyride asks again when you start a session.

Tap **Start** for voice. Tap **•••** in the top right or hold **Start** to type a task, manage app access, replay setup, or sign out.

Tap the session pill to stop sharing immediately. Sessions end automatically after 10 minutes. When you reach that limit, the pill shows **Max session length hit** for five seconds.

To start from your home screen, tap **•••**, choose **[Add Home screen widget](docs/widget.png)** and confirm placement. On supported launchers, Joyride also offers this shortcut once after your first session if you haven’t added the widget. You can also find **Joyride → Start Joyride** (1×1) in the widget picker. The widget uses the same microphone and screen-sharing prompts as **Start**.

Joyride streams your screen and optional microphone audio to ChatGPT over WebRTC. Android Accessibility lets it tap, swipe, type, and draw over apps. Access stays enabled until you turn it off in Settings.

[Watch a typed task in Chrome on v0.1.5](docs/skydroid.gif).

## Develop

Use JDK 21, Android SDK 37, Build Tools 37.0.0, and Node 24+. Set `JAVA_HOME` and `ANDROID_HOME`.

```sh
./gradlew assembleDebug testDebugUnitTest lintRelease
node --test tests/*.test.mjs
./gradlew connectedDebugAndroidTest  # Set ANDROID_SERIAL first
```

The [device benchmark](docs/benchmark.md) runs locally without a ChatGPT account.

## Release

Bump `versionCode` and `versionName` in `app/build.gradle.kts`. Point `SKYDROID_KEY_DIR` (default `~/.local/share/skydroid`) at the original `release.p12` (alias `skydroid`) and its one-line `password` file.

Run `./scripts/release.sh` to test, sign, and verify. Attach `joyride.apk` and `joyride.apk.sha256` from `app/build/outputs/apk/release/` to a private GitHub Release.

---

[MIT License](LICENSE). The [nOS setup artwork and animation](app/src/main/java/dev/skydroid/art) are adapted under [Apache 2.0](app/src/main/assets/licenses/nos-setup.txt). Made by [fun.inc](https://fun.inc). Not affiliated with OpenAI.
