# NX Remote

A free, open-source Android remote control for the **Samsung NX500**, to replace Samsung's discontinued Camera Manager app. It connects over the camera's own Wi-Fi and shows the live picture on your phone.

**Unofficial.** Not made, approved or supported by Samsung. Use it at your own risk.

<p>
<img src="docs/promo/NX-Remote-promo-15s.gif" width="720" alt="15-second tour of NX Remote, ending with a 9-point focus stack">
</p>

[Download the 15-second video with music (mp4)](https://github.com/fthomas616/nx-remote/raw/main/docs/promo/NX-Remote-promo-15s.mp4). The focus-stack scene is an illustration drawn over an example photo, not a recording from a camera. Example photo: Krzysztof Popławski, CC BY 4.0.

## Screenshots

<p>
<img src="docs/screenshots/main-light.png" width="260" alt="Main screen, Light theme">
<img src="docs/screenshots/main-top-plate.png" width="260" alt="Main screen, Top plate theme">
<img src="docs/screenshots/presets.png" width="260" alt="Technique presets">
</p>
<p>
<img src="docs/screenshots/guides.png" width="260" alt="Composition guide list">
<img src="docs/screenshots/interval.png" width="260" alt="Interval shooting">
<img src="docs/screenshots/settings.png" width="260" alt="Settings">
</p>

Main screen in the Light and Top plate themes, technique presets, composition guides, interval shooting and settings. The pictures were taken in the app's layout test mode, so the live picture is an example photo and the values are stand-ins, not readings from a camera.

## What it does

- **Live view** on the phone, upright or full screen with the phone sideways
- **Exposure control:** mode, shutter speed, aperture, ISO, exposure compensation, white balance, metering
- **Focus:** tap the picture to focus, 1-touch shot, AF area, and focus stacking (up to 9 points, one photo each)
- **Shooting aids:** self-timer, interval shooting, burst, bracketing, volume-key shutter
- **Ladder:** one scene, one setting stepped through a range, a photo at each step
- **20 technique presets** (bird in flight, light trails, star trails, silky water and more), each with an example photo, how-to steps and "if it looks wrong" fixes. Change them or save your own.
- **Equipment list:** starts with the NX500 and its 16-50mm kit lens. Add your own lenses; presets suggest the closest one, and manual lenses get "set it on the aperture ring" wording
- **12 composition guides** over the live picture (thirds, golden ratio, spiral, diagonals and more). Nothing is drawn into the photo.
- **Gallery:** browse the photos on the camera's card and save full-size copies to the phone
- **Histogram**, freeze-frame after a shot, and four themes: Dark, Light, Top plate, Tropical

A picture guide to every screen is in [`docs/NX-Remote-Picture-Guide.pdf`](docs/NX-Remote-Picture-Guide.pdf). It was made just before version 1.0, so the full-screen view and the About page are not pictured. Its Equipment pages show the author's own lens list as an example of a filled-in one; a new install starts with the kit lens only.

## What it was tested on

Tested on an NX500 running the nx-patch mod. NX Remote uses only the camera's standard remote functions, so stock firmware should work too, but I haven't tried it. **If you run it on a stock NX500, please open an issue and say how it went.**

Phones used: Samsung Galaxy S22 Ultra (Android 16) and Galaxy S25 Ultra (Android 17). The app needs Android 8.0 or newer.

The author's kit: an NX500 with the Samsung 16-50mm f/3.5-5.6 PZ kit lens and a Samsung 85mm f/1.4, plus vintage manual lenses on a Nikon F to NX mount adapter: a Nikkor 50mm f/2, a Micro-Nikkor 55mm f/2.8, and a Tamron 75-250mm f/3.8-4.5 through its Adaptall-2 mount. The manual-lens handling in the app comes from using those.

Other NX cameras are untried. The app lets you add one as a label, but whether it answers the same commands is not known.

## Install

1. Download `NX-Remote-1.0.apk` from the [Releases page](https://github.com/fthomas616/nx-remote/releases).
2. Open the file on your phone and allow installing from that source when Android asks.

The app is not on the Play Store.

## Connect

1. On the NX500, start the camera's remote viewfinder Wi-Fi function.
2. On the phone, join the Wi-Fi network the camera shows.
3. Open NX Remote and tap the dot at the top left.

The camera's Wi-Fi has no internet. If the phone asks whether to stay connected anyway, say yes.

## Known gaps

- The "Set by hand" lines in the built-in presets are written around the author's own lenses.
- Full screen with the camera held upright shows the picture on its side.
- A preset's how-to text does not change after you edit its settings.

It is open source: change whatever you like.

## Build it yourself

No Gradle. You need a JDK (17 or newer) and the Android SDK with build-tools 35.0.0 and platform android-34.

```
cd app
ANDROID_SDK=/path/to/Android/Sdk ./build.sh
```

The result is `app/nxr.apk`, signed with a throwaway test key. A build signed with a different key cannot update the released app; uninstall that first.

How the camera is spoken to is outlined in [`docs/PROTOCOL-NOTES.md`](docs/PROTOCOL-NOTES.md).

## Support

The app is free and stays free. If it is useful to you, a tip is welcome: [ko-fi.com/sarhaan1104](https://ko-fi.com/sarhaan1104)

## Licence and credits

Code: [MIT](LICENSE), by SarHaan@1104.
Example photos and font: other people's work under their own licences, listed in [CREDITS.md](CREDITS.md).

Samsung and NX are trademarks of Samsung Electronics. This project has no connection with Samsung.
