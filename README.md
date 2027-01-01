<div align="center">

<img src="branding/auxo-icon.svg" width="112" alt="Auxo icon">

# Auxo

**A calm, minimal home screen for Android car head units.**

Map, music and speed on one screen, with your own car in the middle of it.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-0A84FF?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-native-1A1C20?style=flat-square)
![No API keys](https://img.shields.io/badge/API_keys-none-1A1C20?style=flat-square)

<img src="1.png" width="900" alt="Auxo home screen">

</div>

## Features

**Driving**
- Dial or digital speed in km/h or mph, with a speed limit alert
- Speed from GPS, or from an ELM327 OBD adapter over Bluetooth or Wi-Fi, with GPS as the fallback
- Trip distance, time, average and top speed, plus a fuel log
- Driver panel on the left or right

**Map**
- Live map in three styles: Vice, Classic and Frontier
- Flat or 3D, heading up or north up, with zoom that follows your speed
- Home and work shortcuts that open your navigation app

**Music**
- Now playing card with cover art and controls for your music player
- Optional resume when the head unit starts

**Your car**
- 33 cars with paint colours, or use your own picture
- Animated welcome that greets you by name

**Look and lights**
- Day and night themes that switch at local sunrise and sunset
- Eight ambient colours, separate day and night brightness, and large text
- Control of Bluetooth LED strips: colour, brightness, effects and music modes

**Everyday use**
- App drawer and a dock for up to 7 apps
- Quick panel for volume, brightness, Wi-Fi and Bluetooth
- Outside temperature

## Requirements

- An ARM head unit or tablet with Android 8.0 or newer, in landscape
- GPS for speed and position
- Internet for the map and temperature

An OBD adapter and an LED strip are optional.

## Install

You need JDK 17 and the Android SDK (platform 36). Clone this repository, then run:

```sh
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with your local debug key, which is fine for your own device. Use your own key if you distribute it.

## First run

1. Press Home and choose **Auxo**.
2. Allow location, for speed and the map.
3. Tap the music card and allow notification access, which Android requires for track info.
4. Open **Settings** to pick your car and enter your name.

<details>
<summary><b>No notification access screen on your head unit?</b></summary>

On Android 8.1 or newer, grant it over ADB:

```sh
adb shell cmd notification allow_listener com.zero.dashflow/com.zero.dashflow.MediaListenerService
```

</details>

<details>
<summary><b>LED strip not responding?</b></summary>

Auxo supports strips that use the MagicLantern app, such as ELK-BLEDOM, MELK and LEDBLE.

- Close MagicLantern first. The strip accepts one app at a time.
- Connect from **Settings > Lights > Light strip**.
- If it ignores commands or shows the wrong colours, change **Controller type** or **Colour order** on the same page.

</details>

## Privacy

Auxo has no account, ads or analytics. It contacts two services:

- **OpenFreeMap**, to load the map around you
- **Open-Meteo**, for the temperature, using your location rounded to one decimal place (about 11 km)

Home and work addresses stay on the device until you start navigation, when they are passed to your navigation app.

## Development

Auxo is written in Kotlin with plain Android Views. MapLibre is its only runtime library.

```sh
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # debug build
```

Bug reports and pull requests are welcome. For a device problem, please include your head unit model, its Android version and the details from **Settings > Device information**.

## Credits

- [MapLibre](https://maplibre.org), [OpenFreeMap](https://openfreemap.org) and [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors for the map
- [Open-Meteo](https://open-meteo.com) for weather data
- [Figtree](app/src/main/assets/licenses/Figtree-OFL.txt) typeface, SIL Open Font License
- [SVOX Pico](app/src/main/assets/welcome/voice/NOTICE) voice, Apache License 2.0
- [elkbledom](https://github.com/dave-code-ruiz/elkbledom) and [ELK-BLEDOM](https://github.com/FergusInLondon/ELK-BLEDOM) for LED strip protocol notes

Car names and logos belong to their respective owners. Auxo is not affiliated with or endorsed by any car manufacturer.

## Safety

Set things up while parked. Speed readings and alerts are only a guide, so always follow your car's speedometer and the road signs.
 