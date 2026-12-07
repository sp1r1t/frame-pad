# Frame Pad

A native Android remote for Samsung Frame TVs (Tizen) that talks to the TV
directly over your home network. No Samsung account, no SmartThings, no
tracking.

Frame Pad is a fork of [velo/frame-remote](https://github.com/velo/frame-remote)
by Marvin Froeder (MIT). It adds a SmartThings-style touchpad, the apps found on
your own TV, a mouse pointer, a phone keyboard, casting and Art Mode management.

<p>
  <img src="docs/screenshots/remote.jpg" width="24%" alt="Remote with pinned apps and the swipe pad showing the current artwork">
  <img src="docs/screenshots/tv-controls.jpg" width="24%" alt="TV controls: inputs, playback and more keys">
  <img src="docs/screenshots/art.jpg" width="24%" alt="Art screen with the pictures stored on the Frame">
  <img src="docs/screenshots/apps.jpg" width="24%" alt="Apps found on the TV">
</p>

The mouse pad controls the TV or, over Bluetooth, another device. Tap the chip
in its corner to switch, hold it to pick a paired device:

<p>
  <img src="docs/screenshots/tv-mouse.jpg" width="24%" alt="Mouse pad controlling the TV">
  <img src="docs/screenshots/bluetooth-mouse.jpg" width="24%" alt="Mouse pad controlling a Bluetooth device">
  <img src="docs/screenshots/bluetooth-devices.jpg" width="24%" alt="Bluetooth device list with keyboard switch">
</p>

## Features

### Remote
- **Swipe pad** — drag for one arrow press per step of finger travel, tap for
  OK, or touch and hold for a long OK. The Frame's current artwork
  fills the pad by default. You can also show the whole picture or turn it off
- **Mouse pointer** — drag to move, tap to click, two-finger tap for a right
  click. Over Wi-Fi it controls the TV, with arrow keys for two-finger scrolling.
  On Android 9 or newer the phone can also act as a **Bluetooth mouse** (and
  optionally keyboard) for another device, such as a Raspberry Pi, with wheel
  scrolling. The chip in the pad's corner shows what you are controlling: tap it
  to switch between the Bluetooth device and the TV, hold it to connect to a
  paired device or pair a new one. Keep Frame Pad open while using Bluetooth
- **Number pad** — digits, dash and OK
- **Keyboard** — type on the phone into the text field selected on the TV; the
  keyboard button lights up when the TV reports an open field
- **TV controls** — two HDMI inputs under your own names, next input, source
  menu, playback keys, subtitles, sleep timer, info, guide, menu, tools,
  channels and colour keys
- **Phone volume buttons** — while the app is open, the phone's own volume
  buttons change the TV's volume; hold one to keep going
- **Volume slider** (0–100, as the TV shows it) with mute
- **Back, Home, Play/Pause**
- **Power** — tap toggles Art Mode, hold turns the TV off

### Apps
- The apps installed on the TV, with icons. Star the ones you want on the
  remote, three to a row
- Tap to open, hold to close. The app on screen is highlighted
- An app that is not found can be added by its Tizen ID

### Cast and share
- Play photos, videos and music from the phone, with pause, stop and seek
- Play a **YouTube** link in the TV's YouTube app, or a direct link to a video,
  song or picture
- All of it also from the **Share** menu of other apps; a shared picture can be
  uploaded to the Frame

### Art
- Browse the pictures on the Frame, show one, mark favourites
- Upload photos from the phone (filling the screen or with a mat) and delete
  your own
- Mats, photo filters, brightness, colour tone, slideshow, motion timer and
  sensitivity, and the room brightness sensor

## Tested with

A 2021 65" The Frame (`QE65LS03AAUXXN`, API 2.0.25, art API 2.03). The original
project was built against a 2024 model. Other recent Tizen TVs may work, but
firmwares differ a lot.

Known limits on the tested TV:

- Direct "HDMI 1", "HDMI 2" keys do nothing. The input buttons go Home and press
  the generic HDMI key once or twice; check that they land on the right port
- The TV browser opens, but cannot be given a link
- The sleep timer key opens the TV's own timer menu
- Wake-on-LAN after a full power-off is untested. Enable **Power On with
  Mobile** / **Network Standby** on the TV

## Install

Download the APK from the
[latest release](https://github.com/sp1r1t/frame-pad/releases/latest) on your
phone and open it (Android 8.0 or newer). For automatic updates, add
`https://github.com/sp1r1t/frame-pad` to
[Obtainium](https://github.com/ImranR98/Obtainium).

Releases are signed with the certificate whose SHA-256 is
`00fd3f94bf5f087b979b8772100ff5d5cfc87c1ead9be21a81e97e81ea77699a`.

## First run

1. Connect the phone to the same network as the TV and turn the TV on.
2. Open the app and pick your TV when it is found, or enter its IP address.
3. Accept the **Allow** prompt on the TV. The pairing token is stored on the
   phone.
4. Open the apps list (grid button) and star your apps.

If the TV asks again and again, set *Settings → General → External Device
Manager → Device Connect Manager → Access Notification* to *First Time Only*.

## Building

Needs JDK 17 and the Android SDK.

```
./gradlew testDebugUnitTest assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/`. The application ID is
`at.jinn.frameremote`, so it installs next to the original Frame Remote. A
build of your own is signed differently from the releases, so uninstall one
before installing the other.

The GitHub workflow is inherited from upstream: a `v*` tag builds a release APK,
signed if the `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
`KEY_PASSWORD` secrets are set.

## How it talks to the TV

| Function | Transport |
|---|---|
| Discovery | SSDP |
| Device info, power state | `GET http://tv:8001/api/v2/` |
| App status, launch, close | `http://tv:8001/api/v2/applications/<appId>` |
| App discovery | WS `ed.installedApp.get`, plus a status request for every ID in `res/raw/tizen_app_ids.txt` |
| Keys, mouse, text input | `wss://tv:8002/api/v2/channels/samsung.remote.control` |
| Bluetooth mouse, wheel and keyboard | Bluetooth Classic HID after pairing |
| Art Mode and pictures | `wss://tv:8002/api/v2/channels/com.samsung.art-app`; pictures travel over a short-lived TCP socket |
| Volume, mute | UPnP `RenderingControl`, port 9197 |
| Casting | UPnP `AVTransport`, port 9197; phone files are served by a one-file web server on the phone |
| YouTube | DIAL on port 8080 opens the app, then the video is sent through youtube.com |
| Wake TV | Wake-on-LAN, UDP 9 and 7 |

The tested TV answers neither the REST app list nor `ed.installedApp.get`, which
is why apps are found by asking for known IDs. To add IDs for everyone, extend
`res/raw/tizen_app_ids.txt`.

## App icons

The TV hands out no icons. Icons for common apps are bundled in
`app/src/main/assets/appicons/`, fetched by `scripts/fetch-app-icons.py`. Other
apps borrow the icon of the app with the same name on the phone, or show a
symbol or their initial. The logos belong to their owners, are used only to
identify their apps, and are not covered by this repository's license.

## Privacy and security

- The app talks to your TV and sends discovery and wake broadcasts on your
  network. The one exception: playing a YouTube link contacts youtube.com with
  the TV's YouTube screen ID and the video ID, as the cast button does
- The list of apps on the phone is read only to borrow icons and never leaves
  the phone
- While casting a file, the phone serves that one file, under a random address,
  to the TV only
- The TV itself lets **anyone on your network** control volume, play media,
  open and close apps and use YouTube without asking. Keys, typing and Art Mode
  need a paired token
- The app accepts the TV's self-signed certificate (for the TV's address only).
  The tested TV also shows paired devices each other's tokens, so pair only
  devices you trust
- The pairing token is included in Android backups of the app

## Troubleshooting

- All traffic is pinned to **Wi-Fi** while the app is open, so mobile data does
  not get in the way
- **Settings → Diagnostics** tests each connection to the TV
- **"TV refused the pairing"**: use **Re-pair** in settings, which makes a new
  identity so the TV asks again. If it still refuses, remove old entries in the
  TV's device list
- **Volume slider replaced by buttons**: the TV refused the volume service,
  usually until pairing succeeds
- Discovery needs the TV to be on; the IP address can always be entered by hand

## License

[MIT](LICENSE), © 2026 Marvin Froeder (original Frame Remote) and Julian Konrath
(Frame Pad). App logos are excluded.
