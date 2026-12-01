<div align="center">

# JellsTrip Connect

### My Android phone, MacBook and TVs working together like Apple devices — on my own server

Notifications, calls, clipboard, AirPods, hotspot, files and media move between my devices the way they
do in Apple's ecosystem, but everything runs through a hub on my home server. No Google, no iCloud.

![Android](https://img.shields.io/badge/Android-Java_+_Kotlin-3DDC84?style=flat-square&logo=android&logoColor=white)
![macOS](https://img.shields.io/badge/macOS-Swift_/_SwiftUI-000000?style=flat-square&logo=apple&logoColor=white)
![Python](https://img.shields.io/badge/hub-Python_stdlib-3776AB?style=flat-square&logo=python&logoColor=white)
![Tailscale](https://img.shields.io/badge/Tailscale-Funnel_for_Drop-242424?style=flat-square&logo=tailscale&logoColor=white)
![sketchybar](https://img.shields.io/badge/bar-sketchybar-30D158?style=flat-square)
![AeroSpace](https://img.shields.io/badge/tiling-AeroSpace-7F52FF?style=flat-square)

<img src="docs/screens/palette-home.png" width="49%"> <img src="docs/screens/palette-quicklinks.png" width="49%">

[Continuity](#continuity-between-phone-and-mac) · [Phone app](#jellstrip-for-android) · [a@ for macOS](#a-my-macos-shell) · [Keybindings](#keybindings) · [Drop](#drop--airdrop-for-anyone) · [Architecture](#architecture) · [Layout](#repo-layout)

</div>

---

## Continuity between phone and Mac

| Feature | How it works |
|---|---|
| **Notifications on the Mac** | Every phone notification appears on the Mac with its actions and inline reply; nothing is stored on disk |
| **One-time codes** | Codes in mirrored notifications are copied automatically and wiped from the clipboard after 2 minutes |
| **Calls from the keyboard** | ⌥⌃Y answer · ⌥⌃X decline · ⌥⌃Esc silence — music pauses on whichever device was playing and resumes after |
| **Universal clipboard** | Copy on either device, paste on the other — Accessibility-based copy detection on Android, no wireless debugging needed |
| **AirPods follow you** | They move to the device you start playing on (CoreAudio + IOBluetooth on the Mac; the phone connects them by itself) and to the phone when a call rings |
| **Instant Hotspot** | The Mac finds the phone over Bluetooth LE — even with no Wi-Fi anywhere — and asks it to turn its hotspot on |
| **Audio to Mac** | Play the phone's sound through the Mac's speakers over Wi-Fi (Quick Settings tile) |
| **Proximity lock** | The Mac locks itself when the phone's BLE beacon has been gone for 90 s and the Mac is idle |
| **Find & ring** | A dotted radar shows where the phone and Mac are; ring either from the other |
| **Media remote** | What the Mac or TV is playing shows up in the phone's own media controls, lock screen and headphone buttons |
| **Share to devices** | "Send with JellsTrip" in every share sheet; my devices sit in the share sheet's top row |
| **App updates** | The server builds the APK in Docker and the phone gets a "tap to install" notification |

## JellsTrip for Android

A **Nothing × iPhone** look: dark gradient cards with hairline edges, Nothing's dot-matrix language, and
real icons (no emoji).

| Screen / piece | What it is |
|---|---|
| **Devices** | Who's online, their batteries and what each is playing; control them and send them things |
| **Battery rings** | Apple's Batteries-widget rings drawn in Nothing's dot style — the phone, Mac, TVs and every accessory (AirPods, watch) |
| **Mac card & Mac Dock** | The Mac's now playing (cover, progress, controls, volume), switches, Control-Center-style pill sliders, favourite and open apps, shortcuts — as a card or full-screen |
| **Server** | Live CPU, memory, temperature, disks and containers from the home server, plus notification history |
| **Home lab** | Every service from the server's dashboard with live status, one tap to open |
| **Find** | A dotted radar around you with each device and its distance |
| **Widget** | Home-screen widget: Mac battery and now playing, play/pause, next, send clipboard, lock |
| **Quick Settings tiles** | Send clipboard · Audio to Mac · Drop |
| **App shortcuts** | Long-press the icon: send clipboard to Mac, play/pause it, lock it, ring it |
| **Drop** | Accept / Decline for incoming files, "make a public link" in the share sheet, a QR to receive |

## a@: my macOS shell

A Swift/SwiftUI shell that turns macOS into a keyboard-driven, Omarchy-style tiling desktop.

<img src="docs/screens/palette-timezones.png" width="32%"> <img src="docs/screens/palette-emoji.png" width="32%"> <img src="docs/screens/palette-convert.png" width="32%">

**⌥⌘Space: the launcher** — a Spotlight-style glass pill with a Raycast-size results card
- apps (with Quit / force-quit), files (Spotlight index + recent files), system settings
- calculator, unit conversion, currency (ECB rates), time zones, emoji (`:fire`)
- clipboard history (Enter pastes), menu items of the front app, window and system commands
- **phone controls** (ring, torch, lock, media, hotspot, AirPods), server services, web / music / video search
- **snippets** (`;date`, `{clipboard}`) and **quicklinks** (`gh query`, `yt query`)
- scopes with Tab or ⌘1–5; remembers your query for two minutes

**⌥Space: the a@ menu** — Apps · Learn (all keybindings) · Capture · Toggles · Style (themes,
backgrounds, fonts) · Server · Connect · System

**Panels** (⌥⌃ + letter): sound, Bluetooth, Wi-Fi (scan and join with a password row), power and battery,
calendar, clipboard history, emoji, notifications, now playing (album art and a live spectrum), server
status and backups, phone and connectivity.

<img src="docs/screens/panel-sound.png" width="32%">

**The rest of the desktop**
- **sketchybar** bar: workspaces, now playing, server status, Wi-Fi / Bluetooth / battery icons rendered from SF Symbols in the theme colour, notification bell
- **AeroSpace** tiling with scratchpad and workspaces, **JankyBorders** window borders, Ghostty terminal
- **Themes** switch the bar, borders, terminal and shell together; replaces macOS's volume and brightness pop-ups with its own
- Toggles for traffic via home (Tailscale exit node), keep-awake, night light, terminal transparency, gaps
- `jt-secure`: Touch ID for sudo, firewall + stealth mode, remote login off, Firefox hardened with policies

## Keybindings

`⌥K` shows all of them. The highlights:

| Keys | Does |
|---|---|
| `⌥⌘ Space` | Launcher / search everything |
| `⌥ Space` · `⌥ Esc` | a@ menu · system menu |
| `⌥ ↵` · `⌥⇧ B` · `⌥⇧ F` | Terminal · browser · files |
| `⌥⇧ Y` · `⌥⇧ M` · `⌥⇧ S` · `⌥⇧ J` | adi@yt · music · adi@search · Jellyfin |
| `⌥ 1–9` · `⌥⇧ 1–9` | Go to workspace · move window there |
| `⌥ ← → ↑ ↓` · `⌥⇧ arrows` | Focus · swap windows |
| `⌥ J` · `⌥ T` · `⌥ F` · `⌥ S` | Toggle split · float/tile · fullscreen · scratchpad |
| `⌥⌃ A / B / N / P` | Sound · Bluetooth · network · power panels |
| `⌥⌃ V` · `⌥⌃ E` · `⌥ N` · `⌥⌃ M` | Clipboard · emoji · notifications · now playing |
| `⌥⌃ Y / X / Esc` | Answer · decline · silence a phone call |
| `⌥⌃ G` · `⌥⌃⇧ B` | AirPods to phone · connect AirPods here |
| `⌥⌃ D` | Drop: show my QR to receive files |
| `⌥⌃ H` · `⌥⌃ L` · `⌥⌃ I` | Traffic via home · lock · keep awake |
| `⌥⌃⌘ C` · `⌥⇧⌃⌘ C` | Screenshot area · screen recording |
| `⌥⌃⇧ Space` · `⌥⌃ Space` | Theme · background |

## Drop — AirDrop for anyone

People who aren't on my server open a page (or scan my QR), type their name and pick files. My Mac and
phone show **"Rahul wants to send you 3 photos · 24 MB"** with Accept / Decline. Nothing arrives until I
accept; unanswered offers are deleted after 15 minutes. I can also share files out as expiring links.

- Runs as its own Tailscale node with **Funnel**; the internet reaches only this one small service
- Two ports: a public one (offers, uploads, links) and a private API that only my devices can reach
- Rate limits per sender and overall, storage quotas, random 128-bit link tokens, strict CSP, download-only responses

## Architecture

```mermaid
flowchart LR
  P["Android phone<br/>JellsTrip app"] <-->|long-poll + messages| H["JellsTrip hub<br/>(Python, home server)"]
  M["MacBook<br/>a@ shell · JellsTrip for Mac"] <--> H
  T["Android TVs<br/>adi@tv"] <--> H
  P <-.->|"BLE: proximity, Instant Hotspot"| M
  X(("Anyone")) -->|"Tailscale Funnel"| D["Drop"] --> H
  H --- C["Caddy: owner-only"]
```

- The hub is reachable only from my devices (Tailscale identity checked at the reverse proxy).
- Mirrored notifications live in memory only; shared files expire after a day.

## Repo layout

| Path | Stack | What |
|---|---|---|
| `hub/` | Python stdlib | Presence, device-to-device messages (control, share, notify, calls), 24 h file relay |
| `android/` | Java / Kotlin, Gradle in Docker | The JellsTrip app (`full` flavour) + adi@yt (`share` flavour) |
| `android-shell-helpers/` | Java (dex) | Clipboard watcher and hotspot switch that ran as the shell user — the earlier ADB-based approach, now replaced so wireless debugging can stay off |
| `mac-app/` | Swift | JellsTrip for Mac (menu bar) |
| `mac-shell/` | Swift / SwiftUI | a@: launcher, menus, panels, notifications, calls, AirPods, proximity lock |
| `mac-config/` | sketchybar, AeroSpace, shell | The bar, tiling, keybindings, themes, `jt-*` helper scripts, security setup |
| `drop/` | Python, Docker, Tailscale Funnel | Drop's public page, private API and config |

Part of [JellsTrip](https://github.com/DevangChaturvedi-git/JellsTrip) · music & video apps in
[adi-yt](https://github.com/DevangChaturvedi-git/adi-yt) · device lock-down in
[device-hardening](https://github.com/DevangChaturvedi-git/device-hardening)

<div align="center"><sub>Built by Devang Chaturvedi</sub></div>
