# JellsTrip Connect — an Apple-style device ecosystem on my own server

My phone (Android), MacBook, TVs and AirPods working together the way Apple devices do — but built
on my own home server, with nothing going through Google or Apple clouds.

```text
   Android phone ─┐                          ┌─ MacBook (menu-bar app + a@ shell)
                  ├── JellsTrip hub ─────────┼─ Android TVs
                  │   (Python, on my server, │
   anyone online ─┘   behind Caddy + Tailscale)
          │
          └── Drop: public "send me files" page via Tailscale Funnel (isolated node)
```

## What it does

- **Notifications mirrored** from the phone to the Mac, with reply and actions; one-time codes are
  copied automatically and cleared after two minutes.
- **Calls:** answer, decline or silence the phone from the Mac keyboard; media pauses and resumes on the
  right device.
- **Universal clipboard** in both directions.
- **AirPods handoff:** they follow whichever device you start playing on (CoreAudio + IOBluetooth on the
  Mac; an Accessibility-driven connect on Android, since Android apps can't connect audio devices
  directly).
- **Proximity lock:** the Mac locks when the phone's BLE beacon disappears.
- **Find, ring, torch, hotspot, battery** of every device; media remote between devices.
- **Drop:** AirDrop-style sharing with people *not* on my server — they open a page, I accept or decline
  on my Mac or phone; plus expiring share links. Public traffic only reaches one tiny container on its
  own Tailscale node, never the hub or other services.
- **App updates pushed through the hub** — the server builds the APK (Docker) and the phone gets a
  "tap to install" notification. No Play Store, no USB.

## Repo layout

| Path | Stack | What |
|---|---|---|
| `hub/` | Python stdlib | Presence via long-poll, device-to-device messages (control, share, notify, calls), 24 h file relay |
| `android/` | Java/Kotlin, Gradle in Docker | JellsTrip phone app (+ adi@yt flavour): notification listener, Accessibility service, QS tiles, share targets, BLE advertiser |
| `mac-app/` | Swift | JellsTrip for Mac — menu-bar app: devices, now playing, control, sharing |
| `mac-shell/` | Swift / SwiftUI | **a@**: ⌘K palette (apps, files, calculator, units, currency, emoji, clipboard, menu items, snippets, quicklinks), notification centre, Wi-Fi/Bluetooth/sound panels, call controls |
| `mac-config/` | sketchybar, AeroSpace | The bar, tiling window manager and keyboard map the shell plugs into |
| `drop/` | Python stdlib, Docker, Tailscale Funnel | Public offer/upload page, accept/decline API, expiring links, rate limits and quotas |

## Design rules

- **Owner-only by default:** the hub and Drop's private API are reachable only from my own devices
  (Tailscale identity checked at the Caddy reverse proxy).
- **Nothing sensitive on disk:** mirrored notifications live in memory only; shared files expire after a day.
- **Two doors for anything public:** Drop listens on a public port (127.0.0.1, reachable only through
  Funnel) and a separate private port; the private API returns 404 from the internet.

Runs on [JellsTrip](https://github.com/DevangChaturvedi-git/JellsTrip), my self-hosted infrastructure.
