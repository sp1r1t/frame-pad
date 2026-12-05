# Frame Pad

A fork of [velo/frame-remote](https://github.com/velo/frame-remote) (MIT) with a
touchpad instead of the D-pad wheel and your own TV's apps instead of fixed
Plex/YouTube buttons.

A native Android remote for Samsung Frame TVs (Tizen) that talks to the TV
**directly over your LAN**. No Samsung account, no SmartThings, no cloud
round-trip, no telemetry — just HTTP, UPnP, WebSocket and Wake-on-LAN
straight to the TV. Commands land in ~20 ms, which is the whole point.

Built for and verified against a 2024 65" The Frame (`QN65LS03DAGXZD`,
Wi-Fi/BT API 2.0.25), but it should work on most recent Tizen TVs.

## Features

- **Absolute volume slider** (0–100, maps 1:1 to the TV's on-screen number)
  plus mute — via UPnP `RenderingControl`, the API SmartThings hides
- **Art Mode toggle** — what the power button on a Frame actually does
  (see "The Frame's power model" below); the button shows the current state
- **Wake TV** — a separate, explicit Wake-on-LAN action for a TV that is
  genuinely powered off (unverified — see below)
- **Touchpad navigation** — swipe for one arrow step, swipe and keep the
  finger down to repeat, tap for OK, touch and hold for long-press OK
- **Mouse pointer** — for the TV's browser and other pointer screens: drag to
  move, tap to click, drag two fingers to scroll (sent as arrow keys). The app
  switches to it by itself when the TV reports a pointer screen
- **Back, Home, Play/Pause** below the pad
- **Phone volume keys** change the TV's volume while the app is open
- **Number pad** — digits, dash and OK in place of the touchpad
- **Keyboard** — type on the phone into the text field focused on the TV; the
  keyboard button lights amber when the TV reports an open field
- **Your apps** — the app list is read from the TV; star any app to pin it to
  the remote. A pinned button lights amber while that app is on screen
- **SSDP discovery** — finds the TV on first run and auto-fills its IP and
  MAC; manual entry as fallback
- Dark, one-handed, thumb-reachable layout

## First run

1. Make sure the phone is on the same LAN as the TV.
2. Open the app — it searches for the TV via SSDP. Tap your TV when it shows
   up (or enter its IP manually; the MAC is auto-filled from the TV).
3. Press any navigation key. The TV pops an **"Allow"** prompt for
   *FrameRemoteAndroid* — accept it once. The pairing token is stored on the
   phone and the prompt never comes back. ("Forget pairing" in settings
   clears it.)

## The Frame's power model (read this — it will surprise you)

A Frame TV does not power off from software. Verified on a 2024 LS03D
(API 2.0.25):

- `KEY_POWER` **toggles Art Mode**, in both directions. The TV's
  `PowerState` stays `"on"` the whole time — with Art Mode enabled the
  Frame is never in deep standby; it stays fully network-alive.
- `KEY_POWEROFF` is a **silent no-op** on this firmware. The TV ignores it.
- True deep standby is reachable only physically: a long-press on the
  actual remote, or disabling Art Mode in the TV's settings.

So the app's round button is labelled what it is — an **Art Mode toggle** —
and shows the TV's current art state, read live over the TV's art-app
channel.

### Wake TV (Wake-on-LAN) — honest status: unverified

For a TV that is genuinely powered off, the app has a separate, explicit
**Wake TV** button (shown when the TV stops answering). It sends a standard
Wake-on-LAN magic-packet burst (UDP 9 and 7; global broadcast, directed
broadcast and unicast) to the TV's MAC, which the app auto-fills from the
device info. This is implemented to spec but has **never been observed
waking this TV** — precisely because no software command can put a Frame
into the standby state WoL recovers from, so it could not be tested
end-to-end. For it to have a chance, enable the TV setting usually called
**Power On with Mobile** / **Network Standby**
(`Settings → General → Network → Expert Settings`). Wired connections are
the most reliable.

## How it talks to the TV

| Function | Transport |
|---|---|
| Reachability / power state / device info | `GET http://tv:8001/api/v2/` |
| Absolute volume + mute | UPnP SOAP, `http://tv:9197/upnp/control/RenderingControl1` |
| Keys (nav, art-mode toggle, back, home) | `wss://tv:8002/api/v2/channels/samsung.remote.control` |
| Art Mode state | `wss://tv:8002/api/v2/channels/com.samsung.art-app` (`get_artmode_status`) |
| App discovery | WS `ed.installedApp.get`, plus `GET http://tv:8001/api/v2/applications/<appId>` for every id in `res/raw/tizen_app_ids.txt` |
| App launch | `POST http://tv:8001/api/v2/applications/<appId>` (WS `ed.apps.launch` fallback) |
| Wake TV | Wake-on-LAN magic packet (UDP 9/7) — unverified, see above |

The TV's WebSocket uses a self-signed certificate; the app relaxes TLS
verification **only** for the configured TV host, never globally.

The `applications` list endpoint returns 404 on API 2.0.25 and not every
firmware answers `ed.installedApp.get`, so apps are also found by asking for
each known id. An app with an unknown id can be added by hand in the Apps
screen.

## Building

```
./gradlew assembleDebug
```

CI builds a signed release APK on every `v*` tag and attaches it to a GitHub
Release. Signing uses the `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
`KEY_ALIAS` and `KEY_PASSWORD` repository secrets.

## Troubleshooting

- The app pins all its traffic to **Wi-Fi** while open. With mobile data on
  and a LAN without internet access, Android would otherwise route
  everything over cellular and the TV would never answer — the classic
  "app does nothing" failure. If you are not on Wi-Fi, the app says so
  instead of failing silently.
- **Settings → Diagnostics** shows the resolved IP/MAC/pairing state and a
  **Test connection** button that exercises each transport (REST :8001,
  UPnP :9197, WebSocket :8002, SSDP) and reports per-transport results.
- **"TV refused the pairing"**: once a Samsung TV denies a device it
  refuses that client identity *silently, forever* — it will not prompt
  again for the same name. **Re-pair** in settings therefore mints a new
  client identity (e.g. `FrameRemoteAndroid-7f3a2`), drops the stored token
  and reconnects, so the TV treats it as a new device and shows the Allow
  prompt again. Normal reconnects always reuse the same identity — only
  Re-pair rotates it, so the TV's device list is not littered. If the TV
  still refuses, on the TV go to *Settings → General → External Device
  Manager → Device Connect Manager → Device List*, remove stale entries,
  and make sure *Access Notification* is not set to Off. The TV holds the
  veto here, not the app.
- **Volume slider replaced by Vol −/+ buttons**: the TV's UPnP volume
  service refused the request (observed as HTTP 401 while the TV distrusts
  the device). The app degrades to KEY_VOLUP/KEY_VOLDOWN stepping over the
  WebSocket and says so, instead of showing a dead slider. It returns to
  the absolute slider automatically once UPnP answers again — usually
  after pairing succeeds.
- Discovery needs the TV awake; manual IP entry is always available in
  settings regardless of what discovery finds.

## Privacy

The app makes no network connections except to the TV's LAN address you
configure (and LAN broadcasts for discovery/wake). Nothing is collected,
nothing phones home.

## License

MIT
