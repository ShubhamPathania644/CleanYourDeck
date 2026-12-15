# CleanYourDeck

A calm, music-first home screen for **Android car head units** (aftermarket Android screens such as
TS10/FYT, Joying, Teyes and MTCD/MTCE units), plus a script that strips the bloat off them. The idea
comes from [cleanyourtv-app](https://github.com/udhaykumarbala/cleanyourtv-app), applied to a car.

The design follows the Lovable design study *"Warmth, without the noise"*: warm charcoal surfaces like
the dashboard, sand-beige accents like the seats, used only on the controls that matter. Other apps
keep their own icons and colours.

## Download

Get **`CleanYourDeck-0.3.0.apk`** (about 180 KB) from the
[latest release](https://github.com/TheShubhamPathania/CleanYourDeck/releases/latest). To install it:
- **From a laptop:** use `./carclean.sh install --apk CleanYourDeck-0.3.0.apk`. You don't need to build anything.
- **From a pendrive:** open the APK with the car screen's file manager.

You only need to build the app yourself if you change the code (see [Build the APK](#build-the-apk-mac)).

## Screens

| | |
|---|---|
| **Home** | The song that is playing, large: art, title, artist, album, source (Bluetooth / USB / YouTube), seek bar, shuffle, previous, play, next, repeat. When nothing plays, the last USB song is ready to resume. On the right: clock, the **Map**, **Bluetooth music**, **USB / Local music** and **All apps** tiles, and **Home** / **Work** buttons that start navigation in one tap. |
| **Map** | Opens the **Google Maps app** itself: its search, voice, traffic, offline maps and turn-by-turn. No API key. **Home** / **Work** on the home screen start Google Maps navigation straight away. |
| **USB / Local music** | Numbered song list with album and length, Shuffle, Pick USB folder, Rescan, mini player. |
| **All apps** | Every other app, in its own colours. |
| **Settings** | Open Google Maps when the car starts (on by default), Avoid tolls on Home / Work routes, Resume USB music when the car starts, Edit Home / Work. Tap the gear or long-press the clock. |

Every screen is laid out on a fixed **1280 × 720** canvas and scaled to the head unit, so it looks the
same on 1024×600, 1280×720 and wider screens.

## Light by design

- **No API key and no Google Cloud account.** The map is the Google Maps app the car screen already has.
- **No libraries at all**: plain Android views, no AndroidX, no Compose. The release APK is shrunk
  and minified. The only large file is the Inter font, cut down to the letters and weights the app uses (190 KB).
- Asks for no location and no internet permission. Google Maps handles both.

## What you need

| Device | Role |
|---|---|
| **Laptop** (Mac) | Builds the app and runs `scripts/carclean.sh` |
| **Phone** | Turns on its hotspot so the laptop and the car screen are on the same Wi-Fi |
| **Car screen** | Android 8 or newer head unit, with the **Google Maps** app installed |

## Build the APK (Mac)

Tested on an Apple Silicon Mac with Homebrew. It takes a few minutes the first time.

**1. Install the tools** (about 1.5 GB):

```sh
brew install openjdk@17 gradle
brew install --cask android-commandlinetools
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
```

**2. Install the Android SDK parts.** This accepts Google's Android SDK licences:

```sh
SDK=/opt/homebrew/share/android-commandlinetools
yes | sdkmanager --sdk_root=$SDK --licenses
sdkmanager --sdk_root=$SDK "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```

**3. Tell Gradle where the SDK is.** `local.properties` is ignored by git:

```sh
echo "sdk.dir=/opt/homebrew/share/android-commandlinetools" > local.properties
```

**4. Build:**

```sh
./gradlew assembleRelease
```

The APK is `app/build/outputs/apk/release/app-release.apk`, about **180 KB**.
- It runs on Android 8.0 (API 26) and newer.
- It is signed with the build machine's debug key. That's fine for installing it yourself, but not for the Play Store.

Or open this folder in **Android Studio** and press Run.

**If `./gradlew` stops at "Downloading gradle-8.13-bin.zip ... timeout".** On some networks Java
can't reach GitHub's download servers even though the browser and curl can. Fetch the file with curl
into the folder Gradle just created, then run the build again:

```sh
D=$(ls -d ~/.gradle/wrapper/dists/gradle-8.13-bin/*/)
curl -L -o "$D/gradle-8.13-bin.zip" https://services.gradle.org/distributions/gradle-8.13-bin.zip
./gradlew assembleRelease
```

`carclean.sh` finds `adb` and Java 17 itself when they aren't on your `PATH`. It checks the Homebrew
locations, `ANDROID_HOME` and Android Studio's SDK folder.

## Install on the car screen (one command)

You need three things: the **laptop**, your **phone's hotspot**, and the **car screen**.

**One-time, on the car screen.** Android requires these two steps; no command can skip them:
1. **Settings > About**: tap **Build number** 7 times to unlock Developer options.
2. **Developer options**: turn on **USB debugging**. Some units call it ADB debugging, and some hide it behind a factory code such as `8888` or `1234`. On Android 11+ units, also turn on **Wireless debugging**.

**Then, from the laptop:**
1. Connect the laptop and the car screen to the phone's hotspot.
2. Run:

```sh
cd scripts
./carclean.sh install
```

It does everything:
- finds the car screen on the hotspot
- installs the app and grants its permissions
- makes it the home screen
- shows the clutter it will remove and asks once (Y/n)
- speeds up app start-up
- starts CleanYourDeck

The first time, the car screen asks **"Allow debugging from this computer?"** Tick **Always allow**
and tap **Allow**. On Android 11+ units with Wireless debugging, the script asks you to type the
6-digit pairing code shown on the car screen instead.

Options: `--ip 192.168.43.20` if it can't find the car screen, `--yes` to skip the question,
`--no-clean` to keep all apps, `--quick` to skip the 5–15 minute speed-up step.

No laptop? Copy the APK to a pendrive, install it with the car screen's file manager, then press Home
and choose **CleanYourDeck > Always**. That route skips the clean-up and speed-up.

The Map tile needs the Google Maps app on the car screen. `install` warns you if it is missing.

## Clean up the head unit (optional)

```sh
./carclean.sh measure    # how fast things open now
./carclean.sh analyse    # writes plan.txt; nothing changes yet
./carclean.sh clean      # disables what plan.txt lists, writes restore-<date>.sh
./carclean.sh restore restore-20261214-1830.sh   # undo
```

Apps are **disabled, never uninstalled**. The default list removes Spotify, YouTube Music, Facebook,
Netflix, browsers, galleries and similar clutter. It never touches Google Play services, YouTube,
Bluetooth, radio, the reverse camera, steering-wheel or CAN-bus controls, USB, the keyboard or settings.

## How it works

- **Home screen app.** CleanYourDeck registers as an Android launcher. `install` makes it the default home
  screen, so it appears when the car starts and when you press Home.
- **Map = Google Maps.** The Map tile opens the Google Maps app. Home / Work send Google Maps a
  `google.navigation:` request, so turn-by-turn starts immediately. If Avoid tolls is on, the request adds `avoid=t`.
  Google Maps itself needs no API key. It also works offline in areas you download in Maps.
- **Now playing.** A notification listener lets the home screen read and control whatever is playing:
  your phone over Bluetooth, YouTube, or the built-in USB player. `install` turns that access on for you.
- **USB / local music.** The app has its own small player built on Android's MediaPlayer, with audio
  focus. Its volume drops while Maps speaks a turn. It reads songs from USB drives and the unit's storage
  through Android's media library, or from a folder you pick.
- **Speed-up.** `carclean.sh speedup` compiles Maps, the keyboard and this app ahead of time. It also shortens
  animations and stops Android from putting Maps to sleep. That is where most of the "Maps is slow to open" time goes.
- **Clean-up.** `carclean.sh clean` disables apps but never uninstalls them. It writes a restore script first.

## Troubleshooting

| Problem | Fix |
|---|---|
| `install` can't find the car screen | Check both are on the phone's hotspot. Look up the car screen's IP under **Settings > About > Status** or **Wi-Fi**, then run `./carclean.sh install --ip <that IP>`. |
| "unauthorized" | On the car screen, tick **Always allow** and tap **Allow**. Then run the command again. |
| Map tile says Google Maps is not installed | Install or enable **Google Maps** from the Play Store on the car screen. |
| No song shows from Bluetooth | Run `./carclean.sh setup`. It turns on the "now playing" access, which some head units hide from the Settings app. |
| Bluetooth tile opens the wrong app | Long-press the tile and pick your head unit's Bluetooth music app. |
| Want the old launcher back | `./carclean.sh restore restore-<date>.sh`. Or press Home on the car screen and choose the other launcher. |

## Files

```
app/src/main/java/com/cleanyourdeck/
  MainActivity.kt    home screen
  MusicActivity.kt   USB / local song list
  MusicService.kt    background player: MediaSession, audio focus, shuffle, repeat, cover art
  MusicLibrary.kt    finds songs (MediaStore volumes + picked pendrive folder)
  NowPlaying.kt      follows whatever is playing (Bluetooth / YouTube / USB)
  AppsActivity.kt    all apps
  Overlays.kt        settings and Home / Work panels
  Ui.kt              1280 × 720 design canvas, toggle, mini player
  Prefs.kt           settings
app/src/main/res/                     layouts, theme colours, icons, Inter font (subset)
scripts/carclean.sh                   one-command install, ADB clean-up, speed-up and setup
gradlew, gradle/wrapper/              Gradle 8.13 wrapper
licenses/Inter-OFL.txt                licence for the bundled Inter font
```

## Limits

- This app is for **Android head units**. It can't run inside Android Auto or CarPlay.
- The map uses Google Maps' own look (it can't be recoloured from outside), and you return to the home screen with the Home button.
- Shuffle and repeat on the home screen work with the built-in USB player. Bluetooth and YouTube don't share those controls with other apps.
- The connected phone's name in the top bar depends on the head unit's Bluetooth stack. Where Android doesn't report it, the bar just says "Bluetooth".
