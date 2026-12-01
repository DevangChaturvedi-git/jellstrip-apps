// a@ shell — Omarchy-style panels for macOS: menu, keys, theme/background grid, sound, bluetooth,
// network, phone, power, calendar. Keyboard first (arrows, enter, esc, type to search), animated, instant.
import SwiftUI
import AppKit
import ImageIO
import CoreWLAN
import IOBluetooth
import CoreBluetooth
import CoreAudio
import AudioToolbox
import ApplicationServices
import Accelerate
import CoreLocation
import CoreImage

let HOME = FileManager.default.homeDirectoryForCurrentUser.path
let J = HOME + "/.config/jellstrip"
let OMA = HOME + "/.local/share/omarchy/themes"
let PATHENV = "/Users/devangchaturvedi/.local/bin:/opt/homebrew/bin:/opt/homebrew/sbin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"

@discardableResult func sh(_ cmd: String) -> String {
    let p = Process(); p.executableURL = URL(fileURLWithPath: "/bin/bash"); p.arguments = ["-c", cmd]
    var env = ProcessInfo.processInfo.environment; env["PATH"] = PATHENV; p.environment = env
    let pipe = Pipe(); p.standardOutput = pipe; p.standardError = FileHandle.nullDevice
    do { try p.run() } catch { return "" }
    let d = pipe.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
    return String(data: d, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
}
func bg(_ cmd: String) { DispatchQueue.global().async { sh(cmd) } }
func readFile(_ p: String) -> String { (try? String(contentsOfFile: p, encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" }
func ls(_ d: String) -> [String] { ((try? FileManager.default.contentsOfDirectory(atPath: d)) ?? []).filter { !$0.hasPrefix(".") }.sorted() }
func q(_ s: String) -> String { "'" + s.replacingOccurrences(of: "'", with: "'\\''") + "'" }
func json(_ s: String) -> Any? { s.data(using: .utf8).flatMap { try? JSONSerialization.jsonObject(with: $0) } }

func palette() -> [String: Color] {
    var out: [String: Color] = [:]
    for part in readFile(J + "/colors.sh").components(separatedBy: CharacterSet(charactersIn: ";\n")) {
        let kv = part.split(separator: "=", maxSplits: 1).map { $0.trimmingCharacters(in: .whitespaces) }
        guard kv.count == 2, kv[1].hasPrefix("0x"), let v = UInt64(kv[1].dropFirst(2), radix: 16) else { continue }
        out[kv[0]] = Color(.sRGB, red: Double((v >> 16) & 255) / 255, green: Double((v >> 8) & 255) / 255, blue: Double(v & 255) / 255, opacity: 1)
    }
    return out
}

// ───────── rows ─────────
struct Row: Identifiable {
    var id = UUID()
    var font: String? = nil
    var body: String? = nil
    var app: String? = nil          // path → real app icon
    var alt: (() -> Void)? = nil    // ⌘↵
    var altName = ""
    var icon: String; var title: String; var sub: String = ""
    var hint: String = ""           // right side (shortcut, state)
    var tint: String? = nil         // palette key
    var on: Bool? = nil             // toggle dot
    var keep = false                // stay open after enter
    var go: String? = nil           // push submenu/mode
    var run: (() -> Void)? = nil
    var disabled = false
}
struct Sec: Identifiable { var id = UUID(); var title: String; var rows: [Row] }
struct Item: Identifiable { let id: String; let name: String; let image: String; let value: String }

final class Thumbs: ObservableObject {
    @Published var img: [String: NSImage] = [:]
    private var asked = Set<String>()
    func want(_ path: String) {
        guard !path.isEmpty, !asked.contains(path) else { return }; asked.insert(path)
        DispatchQueue.global(qos: .userInitiated).async {
            guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
                  let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: 560, kCGImageSourceCreateThumbnailWithTransform: true] as CFDictionary) else { return }
            let im = NSImage(cgImage: cg, size: .zero)
            DispatchQueue.main.async { self.img[path] = im }
        }
    }
}

// ───────── model ─────────
struct NP { var title = ""; var artist = ""; var album = ""; var dur: Double = 0; var pos: Double = 0; var playing = false; var art: NSImage? = nil; var app = ""; var at = Date() }
struct Elsewhere: Identifiable { var id = UUID(); var device: String; var title: String; var by: String; var playing: Bool }

final class Shell: ObservableObject {
    @Published var np = NP()
    @Published var bands: [Float] = []
    @Published var elsewhere: [Elsewhere] = []
    var contentH: CGFloat = 0
    func loadNP() {
        DispatchQueue.global(qos: .userInitiated).async {
            var n = NP()
            if let j = json(sh("media-control get")) as? [String: Any] {
                n.title = j["title"] as? String ?? ""; n.artist = j["artist"] as? String ?? ""; n.album = j["album"] as? String ?? ""
                n.dur = (j["duration"] as? Double) ?? 0; n.pos = (j["elapsedTime"] as? Double) ?? 0; n.playing = (j["playing"] as? Bool) ?? false
                n.app = (j["bundleIdentifier"] as? String ?? "").components(separatedBy: ".").last ?? ""
                if let t = j["timestamp"] as? String, let d = ISO8601DateFormatter().date(from: t) { n.at = d } else { n.at = Date() }
                if let b = j["artworkData"] as? String, let d = Data(base64Encoded: b) { n.art = NSImage(data: d) }
            }
            var others: [Elsewhere] = []
            if let h = json(sh("curl -s -m 3 https://yt.adi.arpa/hub/devices")) as? [String: Any], let devs = h["devices"] as? [[String: Any]] {
                for d in devs { if let st = d["state"] as? [String: Any], let t = st["title"] as? String, !t.isEmpty, (d["online"] as? Bool) ?? false,
                    (d["kind"] as? String) != "mac", !(d["name"] as? String ?? "").lowercased().contains("macbook"), t != n.title, !others.contains(where: { $0.title == t }) {
                    others.append(Elsewhere(device: d["name"] as? String ?? "", title: t, by: st["author"] as? String ?? "", playing: st["playing"] as? Bool ?? false)) } }
            }
            DispatchQueue.main.async { self.np = n; self.elsewhere = others; self.onLoad?() }
        }
    }
    func media(_ c: String) { bg("media-control \(c)"); DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { self.loadNP() } }

    @Published var mode = "menu"
    @Published var path: [String] = []          // menu navigation
    @Published var secs: [Sec] = []
    @Published var sel = 0
    @Published var query = ""
    @Published var pal = palette()
    @Published var volume: Double = 50
    @Published var items: [Item] = []
    @Published var current = ""
    @Published var busy = false
    @Published var shown = false
    @Published var month = Date()
    @Published var flash = ""
    let thumbs = Thumbs()
    let cols = 4
    var close: (() -> Void)?
    var onLoad: (() -> Void)?

    var isGrid: Bool { mode == "theme" || mode == "background" }
    var title: String { (path.last ?? mode) }
    @Published var scope = ""
    var closedAt = Date.distantPast
    static let SCOPES: [(String, String, String)] = [("apps", "square.grid.2x2", "Apps"), ("files", "doc", "Files"), ("actions", "bolt", "Actions"), ("clipboard", "doc.on.clipboard", "Clipboard"), ("emoji", "face.smiling", "Emoji")]
    var searching: Bool { mode == "menu" && path.isEmpty && (!query.isEmpty || !scope.isEmpty) }
    var typing: Bool { let l = path.last ?? ""; return l.hasPrefix("n:") || l.hasPrefix("w:") }
    var flat: [Row] {
        if searching { return Providers.search(query, scope).flatMap { $0.rows }.filter { !$0.disabled } }
        let all = secs.flatMap { $0.rows }.filter { !$0.disabled }
        if query.isEmpty || typing { return all }
        return all.filter { ($0.title + " " + $0.sub + " " + $0.hint).localizedCaseInsensitiveContains(query) }
    }
    var shownSecs: [Sec] {
        if searching { return Providers.search(query, scope) }
        if query.isEmpty || typing { return secs }
        let ids = Set(flat.map { $0.id })
        return secs.map { Sec(id: $0.id, title: $0.title, rows: $0.rows.filter { ids.contains($0.id) }) }.filter { !$0.rows.isEmpty }
    }
    var gridItems: [Item] { query.isEmpty ? items : items.filter { $0.name.localizedCaseInsensitiveContains(query) } }

    func open(_ m: String) {
        let keep = m == "menu" && mode == "menu" && Date().timeIntervalSince(closedAt) < 120
        if !keep { query = ""; scope = "" }; sel = 0; mode = m; path = []; Providers.searchMemo = ("", [])
        if m.hasPrefix("menu/") { mode = "menu"; path = [String(m.dropFirst(5))] }
        pal = palette(); load(first: true)
    }
    func load(first: Bool = false) {
        switch mode {
        case "music": loadNP()
        case "theme", "background":
            items = mode == "theme" ? themeItems() : bgItems()
            current = mode == "theme" ? readFile(J + "/theme") : readFile(J + "/bg")
            if first { sel = max(0, gridItems.firstIndex { $0.value == current } ?? 0) }
        default:
            let m = mode, p = path.last ?? ""
            if first { secs = Providers.quick(m, p, self) }
            DispatchQueue.global(qos: .userInitiated).async {
                let s = Providers.full(m, p, self)
                DispatchQueue.main.async { if m != "menu" && m != "keys" { Providers.cache[m == "srv" ? "srv" + p : m] = s }; if self.mode == m && (self.path.last ?? "") == p { self.secs = s; self.onLoad?(); self.sel = min(self.sel, max(0, self.flat.count - 1)) } }
            }
        }
    }
    func activate() {
        if isGrid { applyGrid(); return }
        let rows = flat; guard sel < rows.count else { return }
        let r = rows[sel]
        if let g = r.go {
            if g.hasPrefix("mode:") { withAnimation(.easeOut(duration: 0.18)) { open(String(g.dropFirst(5))) } }
            else { withAnimation(.easeOut(duration: 0.18)) { path.append(g); query = ""; sel = 0; secs = Providers.quick(mode, g, self) }; onLoad?(); load() }
            return
        }
        r.run?()
        if typing { query = ""; back(); load(); return }
        if r.keep { DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { self.load() } } else { close?() }
    }
    func back() {
        if !query.isEmpty { query = ""; sel = 0; return }
        if !path.isEmpty { withAnimation(.easeOut(duration: 0.18)) { path.removeLast(); sel = 0; secs = Providers.quick(mode, path.last ?? "", self) }; onLoad?(); load(); return }
        close?()
    }
    func applyGrid() {
        let g = gridItems; guard sel < g.count, !busy else { return }
        let it = g[sel]; busy = true; let m = mode
        DispatchQueue.global().async {
            sh(m == "theme" ? "jt-theme \(q(it.value))" : "jt-bg \(q(it.value))")
            DispatchQueue.main.async { self.busy = false; self.current = it.value; withAnimation(.easeInOut(duration: 0.3)) { self.pal = palette() } }
        }
    }
    func setVolume(_ v: Double) { volume = max(0, min(100, v)); bg("osascript -e 'set volume output volume \(Int(volume))'; sketchybar --trigger volume_change INFO=\(Int(volume))") }
    func key(_ e: NSEvent) -> Bool {
        let n = isGrid ? gridItems.count : flat.count
        let step = isGrid ? cols : 1
        if mode == "music" {
            switch e.keyCode { case 53: close?(); case 49, 36: media("toggle-play-pause"); case 123: media("previous-track"); case 124: media("next-track"); default: return false }
            return true
        }
        switch e.keyCode {
        case 53: back()
        case 126: sel = max(0, sel - step)
        case 125: sel = min(max(0, n - 1), sel + step)
        case 123: if isGrid { sel = max(0, sel - 1) } else if mode == "sound" && sel == 0 { setVolume(volume - 6) } else if mode == "calendar" { month = Calendar.current.date(byAdding: .month, value: -1, to: month)! } else { back() }
        case 124: if isGrid { sel = min(max(0, n - 1), sel + 1) } else if mode == "sound" && sel == 0 { setVolume(volume + 6) } else if mode == "calendar" { month = Calendar.current.date(byAdding: .month, value: 1, to: month)! } else { activate() }
        case 36, 76:
            if e.modifierFlags.contains(.command) { let r = flat; if sel < r.count, let a = r[sel].alt { a(); close?(); return true } }
            activate()
        case 48: if isGrid { open(mode == "theme" ? "background" : "theme") }
            else if mode == "menu" && path.isEmpty { let ids = [""] + Shell.SCOPES.map { $0.0 }; let i = ids.firstIndex(of: scope) ?? 0
                scope = ids[(i + (e.modifierFlags.contains(.shift) ? ids.count - 1 : 1)) % ids.count]; sel = 0 }
        case _ where e.modifierFlags.contains(.command) && mode == "menu" && [18, 19, 20, 21, 23].contains(Int(e.keyCode)):   // ⌘1–5 pick a chip; plain digits type
            let n = [18: 0, 19: 1, 20: 2, 21: 3, 23: 4][Int(e.keyCode)]!; let id = Shell.SCOPES[n].0; scope = scope == id ? "" : id; sel = 0; path = []
        case 9 where e.modifierFlags.contains(.command):   // ⌘V pastes into the search
            if let t = NSPasteboard.general.string(forType: .string) { query += t.replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces); sel = 0 }
        case 51 where e.modifierFlags.contains(.command): query = ""; sel = 0   // ⌘⌫ clears
        case 51: if !query.isEmpty { query.removeLast(); sel = 0 }
        default:
            if !e.modifierFlags.intersection([.command, .control]).isEmpty { return false }
            guard let c = e.characters, !c.isEmpty, c.unicodeScalars.allSatisfy({ $0.value >= 32 && $0.value != 127 && !(0xF700...0xF8FF).contains($0.value) }) else { return false }
            query += c; sel = 0
        }
        return true
    }
}

func themeDir(_ n: String) -> String { FileManager.default.fileExists(atPath: J + "/themes/" + n) ? J + "/themes/" + n : OMA + "/" + n }
func themeItems() -> [Item] {
    Array(Set(ls(J + "/themes") + ls(OMA))).sorted().map { n in
        let d = themeDir(n); var img = d + "/preview.png"
        if !FileManager.default.fileExists(atPath: img) { img = ls(d + "/backgrounds").first.map { d + "/backgrounds/" + $0 } ?? "" }
        return Item(id: "t:" + n, name: n.replacingOccurrences(of: "-", with: " "), image: img, value: n)
    }
}
func bgItems() -> [Item] {
    let d = themeDir(readFile(J + "/theme")) + "/backgrounds", own = HOME + "/Pictures/Wallpapers"
    return (ls(d).map { d + "/" + $0 } + ls(own).map { own + "/" + $0 })
        .filter { ["jpg", "jpeg", "png", "webp", "heic"].contains(($0 as NSString).pathExtension.lowercased()) }
        .map { f in
            let n = ((f as NSString).lastPathComponent as NSString).deletingPathExtension
            return Item(id: "b:" + f, name: n.replacingOccurrences(of: #"^\d+-"#, with: "", options: .regularExpression).replacingOccurrences(of: "-", with: " "), image: f, value: f)
        }
}

final class Loc: NSObject, CLLocationManagerDelegate {
    let m = CLLocationManager()
    override init() { super.init(); m.delegate = self }
    func ask() { if m.authorizationStatus == .notDetermined { m.requestWhenInUseAuthorization() } }
}
var LOC: Loc?
var APPS: [(String, String)] = []
func shq(_ s: String) -> String { q(s) }
// files from Spotlight's index (async; results land in the open search as they arrive)
enum Files {
    static var hits: [String: [String]] = [:]; static var pending = Set<String>()
    static var recent: [String] = []; static var recentAt = Date.distantPast
    static func find(_ q: String) -> [String]? {
        if let h = hits[q] { return h }
        guard q.count >= 2, !pending.contains(q) else { return nil }; pending.insert(q)
        DispatchQueue.global(qos: .userInitiated).async {
            let safe = q.replacingOccurrences(of: "'", with: "").replacingOccurrences(of: "\"", with: "")
            let out = sh("mdfind -onlyin ~ \"kMDItemDisplayName == '*\(safe)*'cd\" | grep -vE '/Library/|/\\.|\\.app/|/node_modules/|/octo-src/claude-relay/(apk|iconcheck)' | head -60").split(separator: "\n").map(String.init)
            let ranked = out.sorted { a, b in
                let sa = score(((a as NSString).lastPathComponent as NSString).deletingPathExtension, q) * 10 - a.split(separator: "/").count + (["/Documents/", "/Desktop/", "/Downloads/"].contains { a.contains($0) } ? 60 : 0) - (["/src/", "/test/", "/build/", "/.git/", "/vendor/"].contains { a.contains($0) } ? 80 : 0)
                let sb = score(((b as NSString).lastPathComponent as NSString).deletingPathExtension, q) * 10 - b.split(separator: "/").count + (["/Documents/", "/Desktop/", "/Downloads/"].contains { b.contains($0) } ? 60 : 0) - (["/src/", "/test/", "/build/", "/.git/", "/vendor/"].contains { b.contains($0) } ? 80 : 0)
                return sa > sb }
            DispatchQueue.main.async { hits[q] = Array(ranked.prefix(6)); pending.remove(q)
                if let s = SHELL, s.query == q { Providers.searchMemo = ("", []); s.objectWillChange.send() } }
        }
        return nil
    }
    static func recents() -> [String] {
        if Date().timeIntervalSince(recentAt) > 60 { recentAt = Date()
            DispatchQueue.global().async { let r = sh("mdfind -onlyin ~ 'kMDItemLastUsedDate >= $time.today(-4) && kMDItemContentTypeTree != com.apple.application-bundle && kMDItemContentTypeTree != public.folder' | grep -vE '/Library/|/\\.|\\.app/|/node_modules/|/octo-src/' | head -40").split(separator: "\n").map(String.init)
                DispatchQueue.main.async { recent = Array(r.prefix(5)) } } }
        return recent
    }
    static func row(_ p: String) -> Row {
        let home = FileManager.default.homeDirectoryForCurrentUser.path
        var r = Row(icon: "󰈔", title: (p as NSString).lastPathComponent, sub: ((p as NSString).deletingLastPathComponent).replacingOccurrences(of: home, with: "~"), hint: "File",
                    run: { NSWorkspace.shared.open(URL(fileURLWithPath: p)) })
        r.app = p; r.alt = { NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: p)]) }; r.altName = "Reveal"; return r
    }
}
// ---- emoji (names come straight from Unicode) ----
enum Emoji {
    static let all: [(String, String)] = {
        var out: [(String, String)] = []
        for r in [0x1F600...0x1F64F, 0x1F300...0x1F5FF, 0x1F680...0x1F6FF, 0x1F900...0x1F9FF, 0x1FA70...0x1FAFF, 0x2600...0x26FF, 0x2700...0x27BF] {
            for v in r { if let u = Unicode.Scalar(v), u.properties.isEmojiPresentation, let n = u.properties.name { out.append((String(u), n.lowercased())) } } }
        return out }()
    static func find(_ q: String, _ n: Int) -> [Row] {
        let w = q.lowercased().split(separator: " ").map(String.init)
        let ql = w.joined(separator: " ")
        func rank(_ name: String) -> Int { name == ql ? 0 : name.split(separator: " ").contains(where: { $0 == ql }) ? 1 : name.hasPrefix(ql) ? 2 : 3 }
        return all.filter { e in w.allSatisfy { e.1.contains($0) } }.sorted { rank($0.1) < rank($1.1) }.prefix(n).map { e in
            Row(icon: e.0, title: e.1.capitalized, hint: "Paste", run: { pasteFront(e.0) }) }
    }
}
// ---- the current app's menu items (Raycast's "search menu items"), read with Accessibility ----
enum MenuItems {
    static var items: [(title: String, path: String, el: AXUIElement)] = []; static var app: NSRunningApplication?
    static func load(_ a: NSRunningApplication?) {
        guard let a = a else { return }; app = a; let pid = a.processIdentifier
        DispatchQueue.global(qos: .userInitiated).async {
            var out: [(String, String, AXUIElement)] = []
            func attr(_ e: AXUIElement, _ k: String) -> CFTypeRef? { var v: CFTypeRef?; return AXUIElementCopyAttributeValue(e, k as CFString, &v) == .success ? v : nil }
            func kids(_ e: AXUIElement) -> [AXUIElement] { (attr(e, kAXChildrenAttribute) as? [AXUIElement]) ?? [] }
            func walk(_ e: AXUIElement, _ path: String, _ d: Int) {
                guard d < 5, out.count < 500 else { return }
                for k in kids(e) {
                    let t = (attr(k, kAXTitleAttribute) as? String) ?? ""; let sub = kids(k)
                    if sub.isEmpty { if !t.isEmpty, (attr(k, kAXEnabledAttribute) as? Bool) ?? true { out.append((t, path, k)) } }
                    else { walk(k, t.isEmpty ? path : (path.isEmpty ? t : path + " › " + t), d + 1) }
                }
            }
            if let mb = attr(AXUIElementCreateApplication(pid), kAXMenuBarAttribute) { walk(mb as! AXUIElement, "", 0) }
            DispatchQueue.main.async { items = out.filter { !$0.1.hasPrefix("Apple") } }
        }
    }
    static func find(_ q: String, _ n: Int) -> [Row] {
        guard let a = app else { return [] }
        return items.map { ($0, score($0.title, q)) }.filter { $0.1 >= 50 }.sorted { $0.1 > $1.1 }.prefix(n).map { m, _ in
            var r = Row(icon: "sf:filemenu.and.selection", title: m.title, sub: (a.localizedName ?? "") + (m.path.isEmpty ? "" : " › " + m.path), hint: "Menu", run: {
                a.activate(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { AXUIElementPerformAction(m.el, kAXPressAction as CFString) } })
            if let ic = a.bundleURL?.path { r.app = ic }
            return r }
    }
}
// ---- quick commands (window + system), like Raycast's built-ins ----
func later(_ c: String) -> () -> Void { { DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { bg(c) } } }
let COMMANDS: [(String, String, String, () -> Void)] = [
    ("Toggle dark mode", "sf:circle.lefthalf.filled", "appearance light theme", later("osascript -e 'tell application \"System Events\" to tell appearance preferences to set dark mode to not dark mode'")),
    ("Pick a colour from the screen", "sf:eyedropper", "color picker hex", { DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { NSColorSampler().show { c in
        guard let c = c?.usingColorSpace(.sRGB) else { return }; let h = String(format: "#%02X%02X%02X", Int(c.redComponent * 255), Int(c.greenComponent * 255), Int(c.blueComponent * 255))
        NSPasteboard.general.clearContents(); NSPasteboard.general.setString(h, forType: .string); (NSApp.delegate as? App)?.toast("󰏘", "Copied " + h, "") } } }),
    ("Fullscreen window", "sf:arrow.up.left.and.arrow.down.right", "maximize zoom window", later("aerospace fullscreen")),
    ("Float or tile window", "sf:macwindow.on.rectangle", "floating tiling layout window", later("aerospace layout floating tiling")),
    ("Balance windows", "sf:rectangle.split.3x1", "equal sizes window layout", later("aerospace balance-sizes")),
    ("Move window to workspace 1", "sf:1.square", "send window", later("aerospace move-node-to-workspace 1")),
    ("Move window to workspace 2", "sf:2.square", "send window", later("aerospace move-node-to-workspace 2")),
    ("Move window to workspace 3", "sf:3.square", "send window", later("aerospace move-node-to-workspace 3")),
    ("Move window to workspace 4", "sf:4.square", "send window", later("aerospace move-node-to-workspace 4")),
    ("Move window to workspace 5", "sf:5.square", "send window", later("aerospace move-node-to-workspace 5")),
    ("Toggle Wi-Fi", "sf:wifi", "wireless network", later("[ \"$(networksetup -getairportpower en0 | awk '{print $NF}')\" = On ] && networksetup -setairportpower en0 off || networksetup -setairportpower en0 on")),
    ("Toggle Bluetooth", "sf:dot.radiowaves.left.and.right", "bt", later("[ \"$(blueutil -p)\" = 1 ] && blueutil -p 0 || blueutil -p 1")),
    ("Eject all disks", "sf:eject", "unmount drive usb", later("osascript -e 'tell application \"Finder\" to eject (every disk whose ejectable is true)'")),
    ("Turn display off", "sf:display", "sleep screen", later("pmset displaysleepnow")),
    ("Open Downloads", "sf:arrow.down.circle", "folder", later("open ~/Downloads")),
    ("Open Desktop", "sf:menubar.dock.rectangle", "folder", later("open ~/Desktop")),
    ("Receive files with Drop", "sf:qrcode", "airdrop drop share receive anyone qr", { Drop.qr() }),
    ("Share link for selected files", "sf:link.badge.plus", "airdrop drop public link upload finder send anyone", { Drop.link(Drop.finderSelection()) }),
    ("Drop: receive from anyone", "sf:person.2.wave.2", "airdrop on everyone", { Drop.receive(true) }),
    ("Drop: stop receiving", "sf:hand.raised", "airdrop off nobody", { Drop.receive(false) }),
    ("AirPods to phone", "sf:airpods.pro", "headphones move switch phone", { Pods.toPhone() }),
    ("AirPods to this Mac", "sf:airpods.pro", "headphones move switch mac", { Pods.take() }),
    ("Edit snippets", "sf:text.quote", "snippet text expand", later("touch ~/.config/jellstrip/snippets.tsv; open -t ~/.config/jellstrip/snippets.tsv")),
    ("Edit quicklinks", "sf:link", "quicklink bookmark search shortcut", later("touch ~/.config/jellstrip/quicklinks.tsv; open -t ~/.config/jellstrip/quicklinks.tsv")),
]
func commandRows(_ q: String, _ n: Int) -> [Row] {
    COMMANDS.map { ($0, max(score($0.0, q), score($0.2, q) >= 50 ? 55 : 0)) }.filter { q.isEmpty || $0.1 >= 50 }.sorted { $0.1 > $1.1 }.prefix(n).map { c, _ in
        Row(icon: c.1, title: c.0, hint: "Command", run: c.3) }
}
// ---- time zones: "time in tokyo", "london time" ----
func timeRows(_ q: String) -> [Row] {
    let l = q.lowercased(); guard l.contains("time") else { return [] }
    let t = l.replacingOccurrences(of: "time in ", with: "").replacingOccurrences(of: " time", with: "").replacingOccurrences(of: "time", with: "").trimmingCharacters(in: .whitespaces)
    guard t.count >= 3 else { return [] }
    return TimeZone.knownTimeZoneIdentifiers.filter { $0.lowercased().replacingOccurrences(of: "_", with: " ").contains(t) }.prefix(3).compactMap { id in
        guard let z = TimeZone(identifier: id) else { return nil }
        let f = DateFormatter(); f.timeZone = z; f.dateFormat = "HH:mm · EEE d MMM"; let s = f.string(from: Date())
        let d = Double(z.secondsFromGMT() - TimeZone.current.secondsFromGMT()) / 3600
        let city = String(id.split(separator: "/").last ?? "").replacingOccurrences(of: "_", with: " ")
        return Row(icon: "sf:clock", title: city + "  " + s, sub: d == 0 ? "same time as here" : String(format: "%@%g h from here", d > 0 ? "+" : "", d), hint: "Copy", tint: "ACCENT",
                   run: { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(city + " " + s, forType: .string) })
    }
}
// ---- currency: "100 usd to inr" (European Central Bank rates via frankfurter, refreshed every 6 h) ----
enum FX {
    static var rates: [String: Double] = [:]; static var at = Date.distantPast; static var pending = false
    static func row(_ q: String) -> Row? {
        let t = q.lowercased().trimmingCharacters(in: .whitespaces)
        let p = t.replacingOccurrences(of: #"^([0-9.]+)\s*([a-z]{3})\s+(?:to|in)\s+([a-z]{3})$"#, with: "$1|$2|$3", options: .regularExpression).split(separator: "|").map(String.init)
        guard p.count == 3, let v = Double(p[0]) else { return nil }
        if Date().timeIntervalSince(at) > 21600 && !pending { pending = true
            DispatchQueue.global().async {
                let j = json(sh("curl -s -m 5 'https://api.frankfurter.dev/v1/latest?base=EUR' || curl -s -m 5 'https://api.frankfurter.app/latest?from=EUR'")) as? [String: Any]
                DispatchQueue.main.async { pending = false
                    if let r = j?["rates"] as? [String: Double] { rates = r; rates["EUR"] = 1; at = Date(); Providers.searchMemo = ("", []); SHELL?.objectWillChange.send() } }
            } }
        let a = p[1].uppercased(), b = p[2].uppercased()
        guard let ra = rates[a], let rb = rates[b] else { return rates.isEmpty ? Row(icon: "sf:arrow.left.arrow.right", title: "Getting exchange rates…", tint: "DIM", disabled: true) : nil }
        let r = v / ra * rb; let s = String(format: r >= 100 ? "%.2f" : "%.4g", r)
        return Row(icon: "sf:arrow.left.arrow.right", title: "= " + s + " " + b, sub: "\(p[0]) \(a) · ECB rate", hint: "Copy", tint: "ACCENT", run: { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(s, forType: .string) })
    }
}
// paste into the app you were in (like Raycast)
func pasteFront(_ t: String) {
    NSPasteboard.general.clearContents(); NSPasteboard.general.setString(t, forType: .string)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
        let src = CGEventSource(stateID: .combinedSessionState)
        for down in [true, false] { let e = CGEvent(keyboardEventSource: src, virtualKey: 9, keyDown: down); e?.flags = .maskCommand; e?.post(tap: .cghidEventTap) }
    }
}
func clipRows(_ q: String, _ n: Int) -> [Row] {
    CLIPS.filter { q.isEmpty || $0.text.localizedCaseInsensitiveContains(q) }.prefix(n).map { c in
        let one = c.text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "\n", with: " ⏎ ")
        var r = Row(icon: c.text.hasPrefix("http") ? "sf:link" : "sf:doc.on.clipboard", title: String(one.prefix(80)), sub: ago(c.at), hint: "Paste", run: { pasteFront(c.text) })
        r.alt = { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(c.text, forType: .string) }; r.altName = "Copy"; return r }
}
// ---- verification codes in phone notifications → copied on the Mac ----
func otpCode(_ s: String) -> String? {
    let l = s.lowercased()
    guard ["otp", "code", "verification", "verify", "one time", "one-time", "passcode", "pin ", "login", "sign in", "sign-in", "2fa", "authenticat", "कोड", "ओटीपी"].contains(where: { l.contains($0) }) else { return nil }
    guard let re = try? NSRegularExpression(pattern: #"(?<![\d₹$.,/-])(\d{4,8})(?![\d,./-])"#) else { return nil }
    for m in re.matches(in: s, range: NSRange(s.startIndex..., in: s)) {
        guard let r = Range(m.range(at: 1), in: s) else { continue }; let c = String(s[r])
        if c.count == 4, let y = Int(c), (1990...2100).contains(y) { continue }   // years
        return c
    }
    return nil
}
// ---- your phone from the palette (talks to the JellsTrip app over the hub) ----
func phoneDev() -> [String: Any]? {
    ((json(readFile(J + "/state/hub.json")) as? [String: Any])?["devices"] as? [[String: Any]])?.first { ($0["kind"] as? String) == "phone" && ($0["online"] as? Bool ?? false) }
        ?? ((json(readFile(J + "/state/hub.json")) as? [String: Any])?["devices"] as? [[String: Any]])?.first { ($0["kind"] as? String) == "phone" }
}
func phoneCmd(_ c: String) -> () -> Void { { if let id = phoneDev()?["id"] as? String { hubSend(["to": id, "type": "ctl", "cmd": c]) } } }
func phoneRows(_ q: String) -> [Row] {
    guard let p = phoneDev() else { return [] }
    let b = p["bat"] as? [String: Any]; let lvl = b?["l"] as? Int; let chg = b?["c"] as? Bool ?? false
    let status = (p["online"] as? Bool ?? false) ? ((lvl.map { "\($0)%" } ?? "") + (chg ? " · charging" : "")) : "away"
    let all: [Row] = [
        Row(icon: "sf:iphone.gen3", title: "Phone", sub: (p["name"] as? String ?? "phone") + " · " + status, hint: "Open", go: "mode:phone"),
        Row(icon: "sf:bell.and.waves.left.and.right", title: "Ring my phone", hint: "Phone", run: phoneCmd("ring")),
        Row(icon: "sf:flashlight.on.fill", title: "Phone torch on", hint: "Phone", run: phoneCmd("torchon")),
        Row(icon: "sf:flashlight.off.fill", title: "Phone torch off", hint: "Phone", run: phoneCmd("torchoff")),
        Row(icon: "sf:lock.iphone", title: "Lock my phone", hint: "Phone", run: phoneCmd("lock")),
        Row(icon: "sf:playpause", title: "Play or pause on phone", hint: "Phone", run: phoneCmd("toggle")),
        Row(icon: "sf:forward.fill", title: "Next track on phone", hint: "Phone", run: phoneCmd("next")),
        Row(icon: "sf:personalhotspot", title: "Phone hotspot on", hint: "Phone", run: phoneCmd("hotspot:on")),
        Row(icon: "sf:airpods.pro", title: "AirPods to this Mac", hint: "AirPods", run: { Pods.take() }),
        Row(icon: "sf:airpods.pro", title: "AirPods to phone", hint: "AirPods", run: { Pods.toPhone() }),
    ]
    if q.isEmpty { return all }
    let ql = q.lowercased()
    return all.filter { r in score(r.title, q) >= 50 || (ql.count >= 3 && ("phone airpods torch flashlight ring lock hotspot").contains(ql) && r.title.lowercased().contains(ql)) }
}
// ---- AirPods follow what's playing: Mac starts playing → AirPods come here; phone starts → they go back ----
enum Pods {
    static var on: Bool { readFile(J + "/state/pods-follow") != "off" }
    // AirPods can show up under more than one Bluetooth entry: always act on the one that's actually connected
    static func all() -> [IOBluetoothDevice] { ((IOBluetoothDevice.pairedDevices() as? [IOBluetoothDevice]) ?? []).filter { ($0.name ?? "").lowercased().contains("airpods") } }
    static func dev() -> IOBluetoothDevice? { let a = all(); return a.first { $0.isConnected() } ?? a.first }
    static var handoffUntil = Date.distantPast
    static func plog(_ t: String) { bg("echo \(shq(ISO8601DateFormatter().string(from: Date()) + " mac: " + t)) >> \(shq(J + "/state/phone.log"))") }
    /// let the AirPods go for the phone, and keep macOS from pulling them straight back while the phone connects
    static func letGo() {
        handoffUntil = Date().addingTimeInterval(20)
        let c = all().filter { $0.isConnected() }; c.forEach { $0.closeConnection() }
        plog("released \(c.count) of \(all().count) AirPods entries")
        DispatchQueue.global().async {
            while Date() < handoffUntil { Thread.sleep(forTimeInterval: 0.7)
                let back = all().filter { $0.isConnected() }; if !back.isEmpty { back.forEach { $0.closeConnection() }; plog("macOS grabbed them back — released again") } }
        }
    }
    static func onPhone() -> Bool {
        ((phoneDev()?["acc"] as? [[String: Any]]) ?? []).contains { ($0["name"] as? String ?? "").lowercased().contains("airpods") }
    }
    static func toPhone() {   // ⌥⌃G: let the Mac go, the phone connects them by itself
        (NSApp.delegate as? App)?.toast("󱡏", "AirPods → phone", "connecting on your phone…")
        DispatchQueue.global().async { letGo(); Thread.sleep(forTimeInterval: 0.8); DispatchQueue.main.async { phoneCmd("pods-take")() } }
    }
    static func take() { handoffUntil = .distantPast; DispatchQueue.global().async { if let d = dev(), !d.isConnected() { d.openConnection() } } }
    static func release() { DispatchQueue.global().async { letGo() } }
    static var wasPlaying: Bool? = nil
    static func playingNow() -> Bool { ((json(sh("media-control get")) as? [String: Any])?["playing"] as? Bool) ?? false }
    /// is sound really coming out of this Mac (not just a paused "now playing" entry)?
    static func audioRunning() -> Bool {
        var id = defaultOut(); var running: UInt32 = 0; var sz = UInt32(MemoryLayout<UInt32>.size)
        var a = AudioObjectPropertyAddress(mSelector: kAudioDevicePropertyDeviceIsRunningSomewhere, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        guard id != 0, AudioObjectGetPropertyData(id, &a, 0, nil, &sz, &running) == noErr else { return true }; _ = id; id = 0; return running != 0
    }
    // like Apple's switching: only when you start playing on the Mac you're using, and it keeps playing
    static func mediaChanged() {
        guard on else { return }
        DispatchQueue.global().async {
            let playing = playingNow()
            let first = wasPlaying == nil; let was = wasPlaying ?? playing; wasPlaying = playing
            guard !first, playing, !was, Date() > handoffUntil else { return }
            Thread.sleep(forTimeInterval: 2)
            let idle = CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: CGEventType(rawValue: ~0)!)
            guard playingNow(), audioRunning(), idle < 20, let d = dev(), !d.isConnected(), onPhone() else { return }
            d.openConnection()
            DispatchQueue.main.async { (NSApp.delegate as? App)?.toast("󱡏", "AirPods moved to this Mac", "they follow what you play · turn off in Connect") }
        }
    }
}
// ---- lock the Mac when your phone walks away (the phone's JellsTrip Bluetooth signal) ----
final class Proximity: NSObject, CBCentralManagerDelegate {
    let svc = CBUUID(string: "7d2a1c40-5e3b-4b8e-9a61-4a5354000001")
    var cm: CBCentralManager?; var lastSeen = Date.distantPast; var rssi: Double = -60; var armed = false; var timer: Timer?
    static var on: Bool { readFile(J + "/state/proximity-lock") != "off" }
    func start() {
        cm = CBCentralManager(delegate: self, queue: .main)
        timer = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in self?.check() }
    }
    func centralManagerDidUpdateState(_ c: CBCentralManager) {
        if c.state == .poweredOn { c.scanForPeripherals(withServices: [svc], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]) }
    }
    func centralManager(_ c: CBCentralManager, didDiscover p: CBPeripheral, advertisementData: [String: Any], rssi r: NSNumber) {
        let v = r.doubleValue; guard v < 0 else { return }
        rssi = rssi * 0.7 + v * 0.3; lastSeen = Date(); armed = true
    }
    func screenLocked() -> Bool { ((CGSessionCopyCurrentDictionary() as? [String: Any])?["CGSSessionScreenIsLocked"] as? Bool) ?? false }
    func check() {
        guard Proximity.on, armed, !screenLocked() else { return }
        let gone = Date().timeIntervalSince(lastSeen) > 90 || (Date().timeIntervalSince(lastSeen) > 45 && rssi < -92)
        let idle = CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: CGEventType(rawValue: ~0)!)
        guard gone, idle > 25 else { return }
        armed = false   // until the phone is seen again
        bg("pmset displaysleepnow")
    }
}
// ---- phone calls on the Mac: AirPods go to the phone, music pauses, keyboard answers; ignore puts the music back ----
enum CallFlow {
    static var key = "", from = "", who = "", state = ""; static var macWas = false, phoneWas = false, resumed = false
    static func app() -> App? { NSApp.delegate as? App }
    static func update(_ m: [String: Any]) {
        guard let k = m["key"] as? String else { return }
        let st = m["state"] as? String ?? "ringing"
        if k != key {   // a new call
            key = k; from = m["from"] as? String ?? ""; who = m["title"] as? String ?? "Call"; resumed = false; state = ""
            DispatchQueue.global().async {
                let j = json(sh("media-control get")) as? [String: Any]; macWas = (j?["playing"] as? Bool) ?? false
                if macWas { sh("media-control pause") }
                let devs = (json(sh("curl -s -m 3 https://yt.adi.arpa/hub/devices")) as? [String: Any])?["devices"] as? [[String: Any]] ?? []
                phoneWas = ((devs.first { ($0["id"] as? String) == from }?["state"] as? [String: Any])?["playing"] as? Bool) ?? false
                if Pods.all().contains(where: { $0.isConnected() }) { Pods.letGo(); Thread.sleep(forTimeInterval: 0.8); phoneCmd("pods-take")() }   // free the AirPods for the phone
            }
        }
        if st != state {
            state = st
            if st == "ringing" { app()?.toast("󰏲", "Incoming call · " + who, "⌥⌃Y answer   ⌥⌃X decline   ⌥⌃esc ignore", src: "phone") }
        }
    }
    static func act(_ a: String) {
        guard !key.isEmpty else { if a == "answer" { _ = Drop.act(true) } else if a == "decline" { _ = Drop.act(false) }; return }
        switch a {
        case "answer": hubSend(["to": from, "type": "notify-act", "key": key, "act": "answer"])
        case "decline": hubSend(["to": from, "type": "notify-act", "key": key, "act": "decline"])
        default: hubSend(["to": from, "type": "notify-act", "key": key, "act": "silence"]); resume()   // let it ring out quietly, music back on
        }
    }
    static func resume() {
        guard !resumed else { return }; resumed = true
        if macWas { bg("media-control play") }
        if phoneWas, !from.isEmpty { hubSend(["to": from, "type": "ctl", "cmd": "play"]) }
    }
    static func ended(_ k: String) { guard k == key else { return }; if state != "active" || true { resume() }; key = ""; state = "" }
}
// ---- Drop: files from people who aren't on your server (accept / decline like AirDrop), and public links for files you send them ----
enum Drop {
    static let API = "https://yt.adi.arpa/drop/api"
    static var pending: [[String: Any]] = []
    static func app() -> App? { NSApp.delegate as? App }
    static func size(_ n: Double) -> String { ByteCountFormatter.string(fromByteCount: Int64(n), countStyle: .file) }
    static func offer(_ m: [String: Any]) {
        guard let o = m["offer"] as? [String: Any], let id = o["id"] as? String else { return }
        pending.removeAll { ($0["id"] as? String) == id }; pending.insert(o, at: 0)
        let from = o["from"] as? String ?? "Someone", what = o["what"] as? String ?? "files"
        NSSound(named: "Glass")?.play()
        app()?.toast("󰇚", "\(from) wants to send you \(what)", size(o["size"] as? Double ?? 0) + "   ⌥⌃Y accept   ⌥⌃X decline", src: "jellstrip", store: true)
    }
    static func done(_ m: [String: Any]) { let id = m["id"] as? String ?? ""; pending.removeAll { ($0["id"] as? String) == id } }
    static func macId() -> String {
        let d = (json(sh("curl -s -m 4 https://yt.adi.arpa/hub/devices")) as? [String: Any])?["devices"] as? [[String: Any]] ?? []
        return d.first { ($0["kind"] as? String) == "mac" }?["id"] as? String ?? HUBID
    }
    @discardableResult static func act(_ accept: Bool, _ id: String? = nil) -> Bool {
        guard let o = (id.flatMap { i in pending.first { ($0["id"] as? String) == i } }) ?? pending.first, let oid = o["id"] as? String else { return false }
        pending.removeAll { ($0["id"] as? String) == oid }
        DispatchQueue.global().async {
            let body = "{\"device\":\"\(macId())\",\"name\":\"MacBook\"}"
            let r = json(sh("curl -s -m 8 -X POST \(API)/offer/\(oid)/\(accept ? "accept" : "decline") -H 'Content-Type: application/json' -d \(shq(body))")) as? [String: Any]
            DispatchQueue.main.async {
                if r?["ok"] as? Bool == true { app()?.toast("󰇚", accept ? "Accepted · it’ll land in Downloads" : "Declined", "") }
                else { app()?.toast("󰇚", "Couldn’t \(accept ? "accept" : "decline")", r?["error"] as? String ?? "server not reachable") }
            }
        }
        return true
    }
    static func rows() -> [Row] {
        pending.map { o in let id = o["id"] as? String ?? ""
            return Row(alt: { act(false, id) }, altName: "Decline", icon: "󰇚", title: "\(o["from"] as? String ?? "Someone") wants to send \(o["what"] as? String ?? "files")",
                       sub: size(o["size"] as? Double ?? 0) + " · via Drop", hint: "Accept", tint: "ACCENT", run: { act(true, id) }) }
    }
    static func finderSelection() -> [String] {
        sh("osascript -e 'tell application \"Finder\" to set s to selection as alias list' -e 'set o to \"\"' -e 'repeat with f in s' -e 'set o to o & POSIX path of f & linefeed' -e 'end repeat' -e 'return o'")
            .split(separator: "\n").map(String.init).filter { !$0.isEmpty && !$0.hasSuffix("/") }
    }
    static func link(_ paths: [String]) {
        guard !paths.isEmpty else { app()?.toast("󰇚", "Select files in Finder first", "then run “Share link” again"); return }
        app()?.toast("󰇚", "Making a link…", paths.count == 1 ? (paths[0] as NSString).lastPathComponent : "\(paths.count) files")
        DispatchQueue.global().async {
            guard let l = json(sh("curl -s -m 8 -X POST \(API)/link -H 'Content-Type: application/json' -d '{\"days\":1}'")) as? [String: Any],
                  let id = l["id"] as? String, let url = l["url"] as? String else { DispatchQueue.main.async { app()?.toast("󰇚", "Couldn’t make a link", "server not reachable") }; return }
            var ok = true
            for p in paths {
                let n = (p as NSString).lastPathComponent.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "file"
                if sh("curl -s -m 3600 -o /dev/null -w '%{http_code}' -T \(shq(p)) '\(API)/link/\(id)?name=\(n)'") != "200" { ok = false }
            }
            DispatchQueue.main.async {
                if ok { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(url, forType: .string)
                    app()?.toast("󰌷", "Link copied · works for 24 h", url.replacingOccurrences(of: "https://", with: "")) }
                else { app()?.toast("󰇚", "Upload failed", "try again") }
            }
        }
    }
    static func qr() {
        DispatchQueue.global().async {
            let info = json(sh("curl -s -m 6 \(API)/info")) as? [String: Any]; let u = info?["public"] as? String ?? ""
            DispatchQueue.main.async {
                guard !u.isEmpty else { app()?.toast("󰇚", "Can’t reach Drop", "is the server up?"); return }
                NSPasteboard.general.clearContents(); NSPasteboard.general.setString(u, forType: .string)
                guard let f = CIFilter(name: "CIQRCodeGenerator") else { return }
                f.setValue(u.data(using: .utf8), forKey: "inputMessage"); f.setValue("M", forKey: "inputCorrectionLevel")
                guard let img = f.outputImage?.transformed(by: CGAffineTransform(scaleX: 14, y: 14)) else { return }
                let p = NSTemporaryDirectory() + "Scan to send me files.png"
                try? NSBitmapImageRep(ciImage: img).representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: p))
                bg("qlmanage -p \(shq(p)) >/dev/null 2>&1")
                app()?.toast("󰇚", "Drop link copied", u.replacingOccurrences(of: "https://", with: "") + ((info?["receive"] as? Bool) == false ? " · receiving is OFF" : " · you accept each file"))
            }
        }
    }
    static func receive(_ on: Bool) {
        bg("curl -s -m 6 -X POST \(API)/receive -H 'Content-Type: application/json' -d '{\"on\":\(on)}'")
        app()?.toast("󰇚", on ? "Drop: anyone can send you files" : "Drop is off", on ? "you still accept each one" : "nobody can send you files")
    }
}
// ---- snippets (";keyword" or by name) and quicklinks ("gh some query") — edit ~/.config/jellstrip/snippets.tsv / quicklinks.tsv ----
func expandSnippet(_ s: String) -> String {
    let d = DateFormatter(); d.dateFormat = "d MMM yyyy"; let t = DateFormatter(); t.dateFormat = "HH:mm"
    return s.replacingOccurrences(of: "\\n", with: "\n").replacingOccurrences(of: "{date}", with: d.string(from: Date())).replacingOccurrences(of: "{time}", with: t.string(from: Date()))
        .replacingOccurrences(of: "{clipboard}", with: NSPasteboard.general.string(forType: .string) ?? "")
}
func snippetRows(_ q: String) -> [Row] {
    let t = (q.hasPrefix(";") ? String(q.dropFirst()) : q).lowercased(); guard !t.isEmpty || q == ";" else { return [] }
    return Array(readFile(J + "/snippets.tsv").split(separator: "\n").compactMap { l -> Row? in
        guard !l.hasPrefix("#") else { return nil }
        let x = l.split(separator: "\t", maxSplits: 1).map(String.init); guard x.count == 2 else { return nil }
        guard q.hasPrefix(";") ? (t.isEmpty || x[0].lowercased().hasPrefix(t)) : (t.count >= 3 && score(x[0], t) >= 50) else { return nil }
        let raw = x[1]
        return Row(icon: "sf:text.quote", title: x[0], sub: String(expandSnippet(raw).replacingOccurrences(of: "\n", with: " ⏎ ").prefix(70)), hint: "Paste", run: { pasteFront(expandSnippet(raw)) })
    }.prefix(5))
}
func quickRows(_ q: String) -> [Row] {
    let parts = q.split(separator: " ", maxSplits: 1).map(String.init); guard let k = parts.first?.lowercased() else { return [] }
    let arg = parts.count > 1 ? parts[1].trimmingCharacters(in: .whitespaces) : ""
    return readFile(J + "/quicklinks.tsv").split(separator: "\n").compactMap { l -> Row? in
        guard !l.hasPrefix("#") else { return nil }
        let x = l.split(separator: "\t").map(String.init); guard x.count == 3 else { return nil }   // keyword, name, url ({q} = what you type)
        let hit = x[0].lowercased() == k, needs = x[2].contains("{q}")
        guard hit || (!needs && score(x[1], q) >= 50) else { return nil }
        if needs && arg.isEmpty { return Row(icon: "sf:link", title: x[1], sub: "type a space and what to search", hint: x[0] + " ␣", disabled: true) }
        let url = x[2].replacingOccurrences(of: "{q}", with: arg.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? arg)
        return Row(icon: "sf:link", title: needs ? x[1] + ": " + arg : x[1], sub: url.replacingOccurrences(of: "https://", with: ""), hint: "Quicklink", tint: "ACCENT", run: { bg("open \(shq(url))") })
    }
}
// "5 km to mi", "70 f in c", "2 gb to mb", "90 min in h"
func convert(_ q: String) -> String? {
    let t = q.lowercased().trimmingCharacters(in: .whitespaces)
    guard let m = t.range(of: #"^(-?[0-9.]+)\s*([a-z°]+)\s+(?:to|in|as)\s+([a-z°]+)$"#, options: .regularExpression) else { return nil }; _ = m
    let parts = t.replacingOccurrences(of: #"^(-?[0-9.]+)\s*([a-z°]+)\s+(?:to|in|as)\s+([a-z°]+)$"#, with: "$1|$2|$3", options: .regularExpression).split(separator: "|").map(String.init)
    guard parts.count == 3, let v = Double(parts[0]) else { return nil }
    let u: [String: (String, Double)] = ["km": ("len", 1000), "m": ("len", 1), "cm": ("len", 0.01), "mm": ("len", 0.001), "mi": ("len", 1609.344), "mile": ("len", 1609.344), "miles": ("len", 1609.344),
        "ft": ("len", 0.3048), "feet": ("len", 0.3048), "in": ("len", 0.0254), "inch": ("len", 0.0254), "kg": ("mass", 1), "g": ("mass", 0.001), "lb": ("mass", 0.453592), "lbs": ("mass", 0.453592), "oz": ("mass", 0.0283495),
        "b": ("data", 1), "kb": ("data", 1e3), "mb": ("data", 1e6), "gb": ("data", 1e9), "tb": ("data", 1e12), "s": ("time", 1), "sec": ("time", 1), "min": ("time", 60), "h": ("time", 3600), "hr": ("time", 3600), "hours": ("time", 3600), "day": ("time", 86400), "days": ("time", 86400),
        "l": ("vol", 1), "ml": ("vol", 0.001), "gal": ("vol", 3.78541), "kmh": ("spd", 1), "mph": ("spd", 1.609344)]
    let a = parts[1], b = parts[2]; var r: Double
    if ["c", "°c", "f", "°f", "k"].contains(a) && ["c", "°c", "f", "°f", "k"].contains(b) {
        let c = a.hasSuffix("f") ? (v - 32) * 5 / 9 : a == "k" ? v - 273.15 : v
        r = b.hasSuffix("f") ? c * 9 / 5 + 32 : b == "k" ? c + 273.15 : c
    } else { guard let x = u[a], let y = u[b], x.0 == y.0 else { return nil }; r = v * x.1 / y.1 }
    let f = abs(r) >= 1000 || r == r.rounded() ? String(format: "%.0f", r) : String(format: "%.4g", r)
    return "\(f) \(b)"
}
func indexApps() {
    var out: [(String, String)] = []
    for d in ["/Applications", "/Applications/Utilities", "/System/Applications", "/System/Applications/Utilities", HOME + "/Applications"] {
        for f in ls(d) where f.hasSuffix(".app") { out.append(((f as NSString).deletingPathExtension, d + "/" + f)) } }
    APPS = out.sorted { $0.0.lowercased() < $1.0.lowercased() }
}
func freq() -> [String: Int] { (json(readFile(J + "/state/freq.json")) as? [String: Int]) ?? [:] }
func bump(_ k: String) { var f = freq(); f[k, default: 0] += 1
    if let d = try? JSONSerialization.data(withJSONObject: f) { try? d.write(to: URL(fileURLWithPath: J + "/state/freq.json")) } }
func score(_ name: String, _ q: String) -> Int {
    let n = name.lowercased(), q = q.lowercased()
    if n == q { return 100 }; if n.hasPrefix(q) { return 80 }
    if n.split(separator: " ").contains(where: { $0.hasPrefix(q) }) { return 70 }; if n.contains(q) { return 50 }
    var i = n.startIndex; for c in q { guard let r = n[i...].firstIndex(of: c) else { return 0 }; i = n.index(after: r) }; return 20
}
// tiny safe calculator: + - * / ^ % ( )
func calc(_ s: String) -> Double? {
    var t = Array(s.replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "x", with: "*")); var i = 0
    guard !t.isEmpty, t.contains(where: { "+-*/^%".contains($0) }) || t.first == "=" else { return nil }
    if t.first == "=" { t.removeFirst() }
    func num() -> Double? { var j = i; while j < t.count, t[j].isNumber || t[j] == "." { j += 1 }; guard j > i, let v = Double(String(t[i..<j])) else { return nil }; i = j; return v }
    func atom() -> Double? { if i < t.count, t[i] == "(" { i += 1; let v = expr(); if i < t.count, t[i] == ")" { i += 1 }; return v }
        if i < t.count, t[i] == "-" { i += 1; return atom().map { -$0 } }; return num() }
    func pw() -> Double? { guard var a = atom() else { return nil }; while i < t.count, t[i] == "^" { i += 1; guard let b = atom() else { return nil }; a = pow(a, b) }; return a }
    func term() -> Double? { guard var a = pw() else { return nil }
        while i < t.count, "*/%".contains(t[i]) { let o = t[i]; i += 1; guard let b = pw() else { return nil }; a = o == "*" ? a * b : o == "/" ? a / b : a.truncatingRemainder(dividingBy: b) }; return a }
    func expr() -> Double? { guard var a = term() else { return nil }
        while i < t.count, "+-".contains(t[i]) { let o = t[i]; i += 1; guard let b = term() else { return nil }; a = o == "+" ? a + b : a - b }; return a }
    let v = expr(); return i == t.count ? v : nil
}
let SETTINGS: [(String, String, String)] = [("Wi-Fi", "󰖩", "com.apple.wifi-settings-extension"), ("Bluetooth", "󰂯", "com.apple.BluetoothSettings"), ("Sound", "󰕾", "com.apple.Sound-Settings.extension"),
    ("Displays", "󰍹", "com.apple.Displays-Settings.extension"), ("Battery", "󰁹", "com.apple.Battery-Settings.extension"), ("Privacy & Security", "󰒃", "com.apple.settings.PrivacySecurity.extension"),
    ("Notifications", "󰂚", "com.apple.Notifications-Settings.extension"), ("Keyboard", "󰌌", "com.apple.Keyboard-Settings.extension"), ("Trackpad", "󰟸", "com.apple.Trackpad-Settings.extension"),
    ("Appearance", "󰏘", "com.apple.Appearance-Settings.extension"), ("Wallpaper", "󰸉", "com.apple.Wallpaper-Settings.extension"), ("General", "󰒓", "com.apple.systempreferences.GeneralSettings"),
    ("Software Update", "󰚰", "com.apple.Software-Update-Settings.extension"), ("Storage", "󰋊", "com.apple.settings.Storage"), ("Lock Screen", "󰌾", "com.apple.Lock-Screen-Settings.extension"),
    ("Users & Groups", "󰀉", "com.apple.Users-Groups-Settings.extension"), ("Network", "󰛳", "com.apple.Network-Settings.extension"), ("Desktop & Dock", "󰍺", "com.apple.Desktop-Settings.extension")]
struct Note { var icon: String; var title: String; var body: String; var at: Date; var src: String }
var NOTES: [Note] = []
struct PNote { var key: String; var app: String; var title: String; var text: String; var actions: [String]; var reply: Int; var from: String; var at: Date }
var PHONE: [PNote] = []
let PROX = Proximity()
let HUBID = "mac-ashell"
func hubSend(_ m: [String: Any]) {
    var body = m; body["from"] = HUBID
    guard let d = try? JSONSerialization.data(withJSONObject: body), let js = String(data: d, encoding: .utf8) else { return }
    bg("curl -s -m 6 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d \(q(js))")
}
func appIcon(_ app: String) -> String {
    let a = app.lowercased()
    if a.contains("whatsapp") { return "󰖣" }; if a.contains("telegram") { return "" }; if a.contains("gmail") || a.contains("mail") { return "󰇮" }
    if a.contains("message") || a.contains("sms") { return "󰍡" }; if a.contains("instagram") { return "󰋾" }; if a.contains("discord") { return "󰙯" }
    if a.contains("phone") || a.contains("dialer") { return "󰏲" }; if a.contains("bank") || a.contains("upi") || a.contains("bhim") || a.contains("pay") { return "󰁰" }
    if a.contains("element") || a.contains("matrix") { return "󰘨" }; if a.contains("calendar") { return "󰃭" }
    return "󰄜"
}
var UNREAD = 0
var DND = false

final class Spectrum {
    var tapID = AudioObjectID(kAudioObjectUnknown), aggID = AudioObjectID(kAudioObjectUnknown), procID: AudioDeviceIOProcID?
    var running = false
    let n = 2048
    lazy var fft = vDSP.FFT(log2n: 11, radix: .radix2, ofType: DSPSplitComplex.self)!
    lazy var win: [Float] = vDSP.window(ofType: Float.self, usingSequence: .hanningDenormalized, count: 2048, isHalfWindow: false)
    var ring = [Float](repeating: 0, count: 2048); var pos = 0
    var bands = [Float](repeating: 0, count: 48)
    var last = Date.distantPast
    var rate: Float = 48000
    let q = DispatchQueue(label: "a@.spectrum")
    var onBands: (([Float]) -> Void)?
    func start() {
        guard !running else { return }
        let desc = CATapDescription(stereoGlobalTapButExcludeProcesses: [])
        desc.uuid = UUID(); desc.muteBehavior = .unmuted; desc.isPrivate = true; desc.name = "a@ visualiser"
        guard AudioHardwareCreateProcessTap(desc, &tapID) == noErr else { return }
        let out = defaultOut()
        var a = AudioObjectPropertyAddress(mSelector: kAudioDevicePropertyDeviceUID, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        var uid: Unmanaged<CFString>? = nil; var sz = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
        _ = AudioObjectGetPropertyData(out, &a, 0, nil, &sz, &uid)
        let outUID = (uid?.takeRetainedValue() as String?) ?? ""
        rate = Float(aget(out, kAudioDevicePropertyNominalSampleRate, kAudioObjectPropertyScopeGlobal, Float64(48000)))
        let dict: [String: Any] = [kAudioAggregateDeviceNameKey: "a@ visualiser", kAudioAggregateDeviceUIDKey: UUID().uuidString,
            kAudioAggregateDeviceMainSubDeviceKey: outUID, kAudioAggregateDeviceIsPrivateKey: true, kAudioAggregateDeviceIsStackedKey: false,
            kAudioAggregateDeviceTapAutoStartKey: true, kAudioAggregateDeviceSubDeviceListKey: [[kAudioSubDeviceUIDKey: outUID]],
            kAudioAggregateDeviceTapListKey: [[kAudioSubTapDriftCompensationKey: true, kAudioSubTapUIDKey: desc.uuid.uuidString]]]
        guard AudioHardwareCreateAggregateDevice(dict as CFDictionary, &aggID) == noErr else { AudioHardwareDestroyProcessTap(tapID); return }
        AudioDeviceCreateIOProcIDWithBlock(&procID, aggID, q) { [weak self] _, inData, _, _, _ in self?.feed(inData) }
        AudioDeviceStart(aggID, procID); running = true
    }
    func stop() {
        guard running else { return }; running = false
        AudioDeviceStop(aggID, procID); if let p = procID { AudioDeviceDestroyIOProcID(aggID, p) }
        AudioHardwareDestroyAggregateDevice(aggID); AudioHardwareDestroyProcessTap(tapID)
        bands = [Float](repeating: 0, count: 48); try? FileManager.default.removeItem(atPath: "/tmp/jt-spectrum")
    }
    func feed(_ l: UnsafePointer<AudioBufferList>) {
        let abl = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: l))
        guard let b = abl.first, let d = b.mData else { return }
        let ch = max(1, Int(b.mNumberChannels)); let frames = Int(b.mDataByteSize) / 4 / ch
        let p = d.assumingMemoryBound(to: Float.self)
        for i in 0..<frames { ring[pos] = (p[i * ch] + p[i * ch + (ch > 1 ? 1 : 0)]) * 0.5; pos = (pos + 1) % n }
        if Date().timeIntervalSince(last) < 1.0 / 30 { return }; last = Date()
        var x = [Float](repeating: 0, count: n); for i in 0..<n { x[i] = ring[(pos + i) % n] }
        x = vDSP.multiply(x, win)
        var re = [Float](repeating: 0, count: n / 2), im = [Float](repeating: 0, count: n / 2), mags = [Float](repeating: 0, count: n / 2)
        re.withUnsafeMutableBufferPointer { rp in im.withUnsafeMutableBufferPointer { ip in
            var sc = DSPSplitComplex(realp: rp.baseAddress!, imagp: ip.baseAddress!)
            x.withUnsafeBufferPointer { xp in xp.baseAddress!.withMemoryRebound(to: DSPComplex.self, capacity: n / 2) { vDSP_ctoz($0, 2, &sc, 1, vDSP_Length(n / 2)) } }
            var o = DSPSplitComplex(realp: rp.baseAddress!, imagp: ip.baseAddress!)
            fft.forward(input: sc, output: &o)
            mags.withUnsafeMutableBufferPointer { mp in vDSP_zvabs(&o, 1, mp.baseAddress!, 1, vDSP_Length(n / 2)) }
        } }
        let binHz = rate / Float(n); let lo: Float = 35, hi: Float = 16000; let k = bands.count
        var out = [Float](repeating: 0, count: k)
        for i in 0..<k {
            let f0 = lo * pow(hi / lo, Float(i) / Float(k)), f1 = lo * pow(hi / lo, Float(i + 1) / Float(k))
            let b0 = max(1, Int(f0 / binHz)), b1 = min(n / 2 - 1, max(b0, Int(f1 / binHz)))
            var m: Float = 0; for j in b0...b1 { m = max(m, mags[j]) }
            let db = 20 * log10(m / Float(n) * 4 + 1e-9)
            let v = max(0, min(1, (db + 72) / 60)) * (0.75 + 0.25 * Float(i) / Float(k))
            out[i] = max(v, bands[i] * 0.86)
        }
        bands = out
        let line = out.map { String(format: "%.3f", $0) }.joined(separator: " ")
        try? line.write(toFile: "/tmp/jt-spectrum", atomically: true, encoding: .utf8)
        onBands?(out)
    }
}
let SPECTRUM = Spectrum()
typealias DSGet = @convention(c) (UInt32, UnsafeMutablePointer<Float>) -> Int32
let DSH = dlopen("/System/Library/PrivateFrameworks/DisplayServices.framework/DisplayServices", RTLD_LAZY)
typealias DSSet = @convention(c) (UInt32, Float) -> Int32
func setBrightness(_ v: Float) { if let h = DSH, let sym = dlsym(h, "DisplayServicesSetBrightness") { _ = unsafeBitCast(sym, to: DSSet.self)(CGMainDisplayID(), v) } }
func setVolume(_ id: AudioObjectID, _ v: Float) {
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume, mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)
    var x = Float32(v); if AudioObjectSetPropertyData(id, &a, 0, nil, UInt32(MemoryLayout<Float32>.size), &x) != noErr { bg("osascript -e 'set volume output volume \(Int(v * 100))'") }
}
func setMute(_ id: AudioObjectID, _ m: Bool) {
    var a = AudioObjectPropertyAddress(mSelector: kAudioDevicePropertyMute, mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)
    var x = UInt32(m ? 1 : 0); _ = AudioObjectSetPropertyData(id, &a, 0, nil, UInt32(MemoryLayout<UInt32>.size), &x)
}
func brightness() -> Float? {
    guard let h = DSH, let sym = dlsym(h, "DisplayServicesGetBrightness") else { return nil }
    var b: Float = 0; return unsafeBitCast(sym, to: DSGet.self)(CGMainDisplayID(), &b) == 0 ? b : nil
}
struct Clip { var text: String; var at: Date }
var CLIPS: [Clip] = []

// ───────── top-bar icons: Apple's SF Symbols, drawn here in the theme colours as small PNGs that sketchybar shows ─────────
let BAR_ICONS: [(String, [String])] = [
    ("wifi", ["wifi"]), ("wifi-off", ["wifi.slash"]), ("wifi-warn", ["wifi.exclamationmark", "wifi"]),
    ("vol-0", ["speaker.slash.fill"]), ("vol-1", ["speaker.wave.1.fill"]), ("vol-2", ["speaker.wave.2.fill"]), ("vol-3", ["speaker.wave.3.fill"]),
    ("airpods", ["airpods.pro", "airpodspro", "airpods"]), ("headphones", ["headphones"]), ("speaker", ["hifispeaker.fill"]), ("tv", ["tv"]),
    ("phone", ["iphone.gen3", "iphone"]), ("phone-off", ["iphone.slash", "iphone"]),
    ("server", ["server.rack"]), ("server-off", ["exclamationmark.triangle.fill"]),
    ("bell", ["bell"]), ("bell-new", ["bell.badge.fill", "bell.fill"]), ("bell-off", ["bell.slash"]),
    ("music", ["music.note"]), ("playing", ["waveform"]), ("paused", ["pause.fill"]),
]
func themeColor(_ k: String, _ d: UInt64) -> NSColor {
    let c = readFile(J + "/colors.sh"); var v = d
    if let r = c.range(of: "(?m)(?:^|[;\\s])" + k + "=0x[0-9a-fA-F]{8}", options: .regularExpression) { v = UInt64(String(c[r].suffix(8)), radix: 16) ?? d }
    return NSColor(srgbRed: CGFloat((v >> 16) & 255) / 255, green: CGFloat((v >> 8) & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: CGFloat((v >> 24) & 255) / 255)
}
func renderIcons() {
    let dir = J + "/icons"; try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
    let cols: [(String, NSColor)] = [("fg", themeColor("FG", 0xffffffff)), ("dim", themeColor("DIM", 0xff8a8a8a)), ("accent", themeColor("ACCENT", 0xff30d158)), ("red", themeColor("RED", 0xffff453a))]
    for (key, names) in BAR_ICONS {
        guard let base = names.lazy.compactMap({ NSImage(systemSymbolName: $0, accessibilityDescription: nil) }).first else { continue }
        for (v, color) in cols {
            let cfg = NSImage.SymbolConfiguration(pointSize: 14, weight: .medium).applying(NSImage.SymbolConfiguration(paletteColors: [color]))
            guard let img = base.withSymbolConfiguration(cfg) else { continue }
            let sz = img.size, cw = max(20, ceil(sz.width) + 2), ch: CGFloat = 18, sc: CGFloat = 2   // same canvas for all → same baseline
            guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(cw * sc), pixelsHigh: Int(ch * sc), bitsPerSample: 8, samplesPerPixel: 4,
                                             hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { continue }
            rep.size = NSSize(width: cw, height: ch)
            NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
            img.draw(in: NSRect(x: (cw - sz.width) / 2, y: (ch - sz.height) / 2, width: sz.width, height: sz.height))
            NSGraphicsContext.restoreGraphicsState()
            try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: "\(dir)/\(key)-\(v).png"))
        }
    }
    renderCustomIcons()
}
func drawPNG(_ name: String, _ w: CGFloat, _ h: CGFloat, _ draw: () -> Void) {
    let sc: CGFloat = 2
    guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(w * sc), pixelsHigh: Int(h * sc), bitsPerSample: 8, samplesPerPixel: 4,
                                     hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return }
    rep.size = NSSize(width: w, height: h)
    NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep); draw(); NSGraphicsContext.restoreGraphicsState()
    try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: J + "/icons/" + name + ".png"))
}
func renderCustomIcons() {
    let cols: [(String, NSColor)] = [("fg", themeColor("FG", 0xffffffff)), ("dim", themeColor("DIM", 0xff8a8a8a)), ("accent", themeColor("ACCENT", 0xff30d158)), ("red", themeColor("RED", 0xffff453a))]
    let bgc = themeColor("BG", 0xff111111)
    for (v, c) in cols {
        // bluetooth rune, same stroke weight as the SF Symbols
        drawPNG("bt-\(v)", 20, 18) {
            let p = NSBezierPath(); let x: CGFloat = 6.5, y: CGFloat = 2.5
            p.move(to: NSPoint(x: x, y: y + 9.5)); p.line(to: NSPoint(x: x + 7, y: y + 3.2)); p.line(to: NSPoint(x: x + 3.5, y: y))
            p.line(to: NSPoint(x: x + 3.5, y: y + 13)); p.line(to: NSPoint(x: x + 7, y: y + 9.8)); p.line(to: NSPoint(x: x, y: y + 3.5))
            p.lineWidth = 1.6; p.lineCapStyle = .round; p.lineJoinStyle = .round; c.setStroke(); p.stroke()
        }
        // battery like the system one: soft outline, solid level fill, bolt when charging
        for pct in stride(from: 0, through: 100, by: 10) { for charging in [false, true] {
            drawPNG("bat-\(pct)\(charging ? "-c" : "")-\(v)", 28, 18) {
                let body = NSBezierPath(roundedRect: NSRect(x: 1.5, y: 4, width: 22, height: 10.5), xRadius: 3.2, yRadius: 3.2)
                c.withAlphaComponent(0.45).setStroke(); body.lineWidth = 1.1; body.stroke()
                c.withAlphaComponent(0.45).setFill(); NSBezierPath(roundedRect: NSRect(x: 24.4, y: 7.3, width: 1.8, height: 3.9), xRadius: 0.9, yRadius: 0.9).fill()
                let fw = max(pct > 0 ? 2.2 : 0, 18.6 * CGFloat(pct) / 100)
                c.setFill(); NSBezierPath(roundedRect: NSRect(x: 3.2, y: 5.7, width: fw, height: 7.1), xRadius: 1.8, yRadius: 1.8).fill()
                if charging, let b = NSImage(systemSymbolName: "bolt.fill", accessibilityDescription: nil)?
                    .withSymbolConfiguration(NSImage.SymbolConfiguration(pointSize: 9, weight: .bold).applying(NSImage.SymbolConfiguration(paletteColors: [pct >= 45 ? bgc : c]))) {
                    let z = b.size; b.draw(in: NSRect(x: 12.5 - z.width / 2, y: 9.25 - z.height / 2, width: z.width, height: z.height))
                }
            }
        } }
    }
}
func setBell() {
    let i = J + "/icons/"
    bg(UNREAD > 0 ? "sketchybar --set bell icon='' icon.background.drawing=on icon.background.image='\(i)bell-new-accent.png' label='\(UNREAD)' label.drawing=on"
                  : "sketchybar --set bell icon='' icon.background.drawing=on icon.background.image='\(i)bell-dim.png' label.drawing=off")
}

func accentHex() -> String { let c = readFile(J + "/colors.sh"); if let r = c.range(of: #"ACCENT=0xff([0-9a-fA-F]{6})"#, options: .regularExpression) { return String(c[r].suffix(6)) }; return "30d158" }
func ago(_ d: Date) -> String { let s = Int(Date().timeIntervalSince(d)); return s < 60 ? "now" : s < 3600 ? "\(s / 60)m ago" : s < 86400 ? "\(s / 3600)h ago" : "\(s / 86400)d ago" }

func aget<T>(_ id: AudioObjectID, _ sel: AudioObjectPropertySelector, _ scope: AudioObjectPropertyScope, _ def: T) -> T {
    var a = AudioObjectPropertyAddress(mSelector: sel, mScope: scope, mElement: kAudioObjectPropertyElementMain)
    var v = def; var sz = UInt32(MemoryLayout<T>.size)
    let st = withUnsafeMutablePointer(to: &v) { AudioObjectGetPropertyData(id, &a, 0, nil, &sz, $0) }
    return st == noErr ? v : def
}
func defaultOut() -> AudioObjectID { aget(AudioObjectID(kAudioObjectSystemObject), kAudioHardwarePropertyDefaultOutputDevice, kAudioObjectPropertyScopeGlobal, AudioObjectID(0)) }
func devName(_ id: AudioObjectID) -> String {
    var a = AudioObjectPropertyAddress(mSelector: kAudioObjectPropertyName, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
    var name: Unmanaged<CFString>? = nil; var sz = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
    guard AudioObjectGetPropertyData(id, &a, 0, nil, &sz, &name) == noErr, let n = name else { return "" }
    return n.takeRetainedValue() as String
}
func outVolume(_ id: AudioObjectID) -> Float { aget(id, kAudioHardwareServiceDeviceProperty_VirtualMainVolume, kAudioDevicePropertyScopeOutput, Float32(0.5)) }
func outMuted(_ id: AudioObjectID) -> Bool { aget(id, kAudioDevicePropertyMute, kAudioDevicePropertyScopeOutput, UInt32(0)) != 0 }
func audioIcon(_ id: AudioObjectID) -> String {
    let n = devName(id).lowercased(); let t = aget(id, kAudioDevicePropertyTransportType, kAudioObjectPropertyScopeGlobal, UInt32(0))
    let v = outVolume(id), m = outMuted(id)
    if t == kAudioDeviceTransportTypeBluetooth || t == kAudioDeviceTransportTypeBluetoothLE {
        if n.contains("airpods") { return "󱡏" }
        if ["head", "buds", "cmf", "wh-", "bose", "tune", "earphone"].contains(where: { n.contains($0) }) { return "󰋋" }
        return "󰓃"
    }
    if t == kAudioDeviceTransportTypeHDMI || t == kAudioDeviceTransportTypeDisplayPort { return "󰍹" }
    if t == kAudioDeviceTransportTypeAirPlay { return "󰄘" }
    if t == kAudioDeviceTransportTypeUSB { return "󰓃" }
    if m || v < 0.01 { return "󰝟" }
    return v < 0.34 ? "󰕿" : v < 0.67 ? "󰖀" : "󰕾"
}
weak var SHELL: Shell?
var NEARBY: [(String, String)] = []
var SCANNING = false

func airpodsLocal() -> (String, String, String)? {
    guard let j = json(sh("system_profiler -json -detailLevel basic SPBluetoothDataType")) as? [String: Any],
          let arr = j["SPBluetoothDataType"] as? [[String: Any]], let con = arr.first?["device_connected"] as? [[String: Any]] else { return nil }
    for d in con { for (name, v) in d where name.lowercased().contains("airpods") {
        let x = v as? [String: Any] ?? [:]
        if x["device_batteryLevelLeft"] == nil && x["device_batteryLevelRight"] == nil && x["device_batteryLevelCase"] == nil { continue }
        let f = { (k: String) in ((x[k] as? String) ?? "–").replacingOccurrences(of: "%", with: "") }
        return (f("device_batteryLevelLeft"), f("device_batteryLevelRight"), f("device_batteryLevelCase")) } }
    return nil
}

// ───────── what each panel shows ─────────
enum Providers {
    static func run(_ c: String) -> () -> Void { { bg(c) } }
    static var cache: [String: [Sec]] = [:]
    static func quick(_ m: String, _ p: String, _ s: Shell) -> [Sec] {
        switch m {
        case "menu": return menu(p)
        case "keys": return keys()
        case "calendar", "music": return []
        case "fonts": return fonts()
        case "menu" where p.isEmpty: return home()
        case "srv": return cache["srv" + p] ?? (p.isEmpty ? server(quick: true) : [Sec(title: "", rows: [Row(icon: "󰑓", title: "Loading…", tint: "DIM")])])
        case "clipboard": return clipboard()
        case "notifications": return p.hasPrefix("n:") ? notifDetail(String(p.dropFirst(2))) : (Drop.pending.isEmpty ? [] : [Sec(title: "drop", rows: Drop.rows())]) + notifications()
        case "network" where p.hasPrefix("w:"): return wifiJoin(String(p.dropFirst(2)))
        default: return cache[m] ?? [Sec(title: "", rows: [Row(icon: "󰑓", title: "Loading…", tint: "DIM")])]
        }
    }
    static func full(_ m: String, _ p: String, _ s: Shell) -> [Sec] {
        switch m {
        case "menu": return p.isEmpty ? home() : menu(p, live: true)
        case "keys": return keys()
        case "sound": return sound(s)
        case "bluetooth": return bluetooth()
        case "network": return p.hasPrefix("w:") ? wifiJoin(String(p.dropFirst(2))) : network()
        case "phone": return phone()
        case "power": return power()
        case "clipboard": return clipboard()
        case "notifications": return p.hasPrefix("n:") ? notifDetail(String(p.dropFirst(2))) : (Drop.pending.isEmpty ? [] : [Sec(title: "drop", rows: Drop.rows())]) + notifications()
        case "fonts": return fonts()
        case "srv": return p == "containers" ? containers() : p.hasPrefix("c:") ? container(String(p.dropFirst(2))) : server()
        case "calendar": return []
        default: return []
        }
    }
    static func menu(_ p: String, live: Bool = false) -> [Sec] {
        let st = { (f: String) in FileManager.default.fileExists(atPath: J + "/state/" + f) }
        switch p {
        case "":
            return [Sec(title: "", rows: [
                Row(icon: "󰀻", title: "Apps", hint: "⌥⌘ space", run: run("open -a Raycast")),
                Row(icon: "󰧑", title: "Learn", go: "learn"),
                Row(icon: "󱓞", title: "Trigger", go: "trigger"),
                Row(icon: "󰏘", title: "Style", go: "style"),
                Row(icon: "󰒋", title: "Server", hint: "⌥⌃ S", go: "mode:srv"),
                Row(icon: "󰂯", title: "Connect", go: "connect"),
                Row(icon: "󰂚", title: "Notifications", hint: "⌥ ,", go: "mode:notifications"),
                Row(icon: "󰅍", title: "Clipboard", hint: "⌥⌃ V", go: "mode:clipboard"),
                Row(icon: "󰉉", title: "Install", run: run("jt-tui 'jt-menu install'")),
                Row(icon: "󰭌", title: "Remove", run: run("jt-tui 'jt-menu remove'")),
                Row(icon: "󰚰", title: "Update", run: run("jt-tui 'jt-update; read -n1 -s -p \"done — any key\"'")),
                Row(icon: "󰋽", title: "About", run: run("jt-tui 'fastfetch; read -n1 -s'")),
                Row(icon: "󰐥", title: "System", go: "system")])]
        case "learn": return [Sec(title: "", rows: [
            Row(icon: "󰌌", title: "Keybindings", hint: "⌥ K", go: "mode:keys"),
            Row(icon: "󰈙", title: "Omarchy manual", run: run("open https://learn.omacom.io/2/the-omarchy-manual")),
            Row(icon: "󰖟", title: "AeroSpace guide", run: run("open https://nikitabobko.github.io/AeroSpace/guide"))])]
        case "trigger": return [Sec(title: "capture", rows: [
            Row(icon: "󰹑", title: "Screenshot area", hint: "⌥⌃⌘ C", run: run("sleep 0.3; jt-capture region")),
            Row(icon: "󰍹", title: "Screenshot screen", run: run("sleep 0.3; jt-capture screen")),
            Row(icon: "󰑋", title: "Screen recording", run: run("jt-capture record")),
            Row(icon: "󰏘", title: "Colour picker", run: run("open -a 'Digital Color Meter'"))]),
            Sec(title: "toggle", rows: [
            Row(icon: "󰖔", title: "Night light", on: st("night"), keep: true, run: run("jt-toggle night")),
            Row(icon: "󰅶", title: "Keep awake", on: st("awake"), keep: true, run: run("jt-toggle awake")),
            Row(icon: "󰍜", title: "Hide top bar", hint: "⌥⇧ space", on: st("barhidden"), keep: true, run: run("jt-toggle bar")),
            Row(icon: "󱂬", title: "No window gaps", hint: "⌥⇧ ⌫", on: st("nogaps"), keep: true, run: run("jt-toggle gaps")),
            Row(icon: "󰂵", title: "Terminal transparency", hint: "⌥ ⌫", keep: true, run: run("jt-toggle transparency")),
            Row(icon: "󰕮", title: "Tiling on / off", keep: true, run: run("aerospace enable toggle")),
            Row(icon: "󰚩", title: "Claude access (relay)", sub: "lets Claude run commands on this Mac", hint: "⌥⌃ R", on: !sh("pgrep -f jt-relay").isEmpty, keep: true, run: run("jt-relay-toggle"))])]
        case "style": return [Sec(title: "", rows: [
            Row(icon: "󰏘", title: "Theme", hint: "⌥⌃ T", go: "mode:theme"),
            Row(icon: "󰸉", title: "Background", hint: "⌥⌃ space", go: "mode:background"),
            Row(icon: "󰛖", title: "Font", sub: "one font for everything", go: "mode:fonts"),
            Row(icon: "󰸉", title: "Next background", keep: true, run: run("jt-bg next"))])]
        case "server": return [Sec(title: "", rows: [
            Row(icon: "󰗃", title: "adi@yt", hint: "⌥⇧ Y", run: run("open https://yt.adi.arpa/adi/")),
            Row(icon: "󰎆", title: "Music", hint: "⌥⇧ M", run: run("open 'https://yt.adi.arpa/adi/#/music'")),
            Row(icon: "󰍉", title: "adi@search", hint: "⌥⇧ S", run: run("open https://search.adi.arpa/")),
            Row(icon: "󰿎", title: "Jellyfin", hint: "⌥⇧ J", run: run("open -a 'Jellyfin Media Player'")),
            Row(icon: "󰒋", title: "Proxmox", run: run("open https://192.168.1.200:8006/")),
            Row(icon: "󰄪", title: "Server stats", sub: "btop on the server", hint: "⌥⇧⌘ T", run: run("jt-tui ssh -t root@192.168.1.200 btop")),
            Row(icon: "󰣀", title: "Server shell", hint: "⌥⇧ P", run: run("jt-tui ssh root@192.168.1.200")),
            Row(icon: "󰡨", title: "Docker", hint: "⌥⇧ D", run: run("jt-tui ssh -t root@192.168.1.200 pct exec 101 -- lazydocker"))])]
        case "connect": return [Sec(title: "", rows: [
            Row(icon: "󰄜", title: "Phone", hint: "⌥⌃⇧ P", go: "mode:phone"),
            Row(icon: "󰋋", title: "AirPods connect / disconnect", hint: "⌥⌃⇧ B", run: run("jt-airpods")),
            Row(icon: "󰂯", title: "Bluetooth", hint: "⌥⌃ B", go: "mode:bluetooth"),
            Row(icon: "󰕾", title: "Sound", hint: "⌥⌃ A", go: "mode:sound"),
            Row(icon: "󰖩", title: "Network", hint: "⌥⌃ N", go: "mode:network")]),
            Sec(title: "with your phone", rows: [
            Row(icon: "sf:airpods.pro", title: "AirPods follow what's playing", sub: "start playing on the Mac and they come here", on: Pods.on, keep: true,
                run: { try? (Pods.on ? "off" : "on").write(toFile: J + "/state/pods-follow", atomically: true, encoding: .utf8) }),
            Row(icon: "sf:lock.shield", title: "Lock when my phone leaves", sub: "the Mac locks when your phone is out of range", on: Proximity.on, keep: true,
                run: { try? (Proximity.on ? "off" : "on").write(toFile: J + "/state/proximity-lock", atomically: true, encoding: .utf8) })])]
        case "system": return [Sec(title: "", rows: [
            Row(icon: "󰌾", title: "Lock", hint: "⌥⌃ L", run: run("sleep 0.2; pmset displaysleepnow")),
            Row(icon: "󰒲", title: "Sleep", run: run("sleep 0.2; pmset sleepnow")),
            Row(icon: "󰍃", title: "Log out", run: run("osascript -e 'tell app \"System Events\" to log out'")),
            Row(icon: "󰜉", title: "Restart", run: run("osascript -e 'tell app \"System Events\" to restart'")),
            Row(icon: "󰐥", title: "Shut down", run: run("osascript -e 'tell app \"System Events\" to shut down'"))])]
        default: return []
        }
    }
    static func keys() -> [Sec] {
        var order: [String] = []; var by: [String: [Row]] = [:]
        for l in readFile(J + "/keys.tsv").split(separator: "\n") where !l.hasPrefix("#") {
            let f = l.split(separator: "\t", omittingEmptySubsequences: false).map(String.init); guard f.count >= 5 else { continue }
            if by[f[2]] == nil { order.append(f[2]); by[f[2]] = [] }
            let act = f[4]
            by[f[2]]!.append(Row(icon: "", title: f[3], hint: f[1], run: act.hasPrefix("x:") ? run(String(act.dropFirst(2))) : run("aerospace " + String(act.dropFirst(2)).components(separatedBy: "|")[0])))
        }
        return order.map { Sec(title: $0, rows: by[$0]!) }
    }
    static func sound(_ s: Shell) -> [Sec] {
        let v = Double(sh("osascript -e 'output volume of (get volume settings)'")) ?? 50
        DispatchQueue.main.async { s.volume = v }
        let cur = sh("SwitchAudioSource -c -t output"), curIn = sh("SwitchAudioSource -c -t input")
        let outs = sh("SwitchAudioSource -a -t output").split(separator: "\n").map(String.init)
        let ins = sh("SwitchAudioSource -a -t input").split(separator: "\n").map(String.init)
        func icon(_ n: String) -> String { let l = n.lowercased(); return l.contains("airpods") || l.contains("head") || l.contains("buds") ? "󰋋" : l.contains("tv") || l.contains("display") || l.contains("hdmi") ? "󰍹" : "󰓃" }
        return [Sec(title: "volume", rows: [Row(icon: "slider", title: "Volume", hint: "← →", keep: true, run: {})]),
                Sec(title: "output", rows: outs.map { o in Row(icon: icon(o), title: o, tint: o == cur ? "ACCENT" : nil, on: o == cur, keep: true, run: run("SwitchAudioSource -t output -s \(q(o))")) }),
                Sec(title: "input", rows: ins.map { o in Row(icon: "󰍬", title: o, tint: o == curIn ? "ACCENT" : nil, on: o == curIn, keep: true, run: run("SwitchAudioSource -t input -s \(q(o))")) }),
                Sec(title: "", rows: [Row(icon: "󰒓", title: "Sound settings", run: run("open 'x-apple.systempreferences:com.apple.Sound-Settings.extension'"))])]
    }
    static func airpodsBattery() -> [String: Any]? {
        guard let j = json(sh("curl -s -m 3 https://yt.adi.arpa/hub/devices")) as? [String: Any], let devs = j["devices"] as? [[String: Any]],
              let mac = devs.first(where: { ($0["kind"] as? String) == "mac" }), let acc = mac["acc"] as? [[String: Any]] else { return nil }
        return acc.first { (($0["name"] as? String) ?? "").lowercased().contains("airpods") }
    }
    static func bluetooth() -> [Sec] {
        let on = sh("blueutil -p") == "1"
        var rows: [Row] = []
        if on, let arr = json(sh("blueutil --paired --format json")) as? [[String: Any]] {
            let local = airpodsLocal(); let ap = local == nil ? airpodsBattery() : nil
            for d in arr {
                let n = d["name"] as? String ?? "device", a = d["address"] as? String ?? "", c = d["connected"] as? Bool ?? false, l = n.lowercased()
                let ic = l.contains("airpods") || l.contains("buds") || l.contains("head") ? "󰋋" : l.contains("watch") ? "󰖉" : l.contains("phone") || l.contains("nothing") ? "󰄜" : l.contains("keyboard") ? "󰌌" : l.contains("mouse") || l.contains("trackpad") ? "󰍽" : "󰂯"
                var sub = c ? "connected" : ""
                if l.contains("airpods"), let lp = local { sub = "connected · L \(lp.0)%  R \(lp.1)%  case \(lp.2)%" }
                else if l.contains("airpods"), let ap = ap { let bl = ap["bl"].map { "\($0)" } ?? "–", br = ap["br"].map { "\($0)" } ?? "–", bc = ap["bc"].map { "\($0)" } ?? "–"; sub = (c ? "connected · " : "") + "L \(bl)%  R \(br)%  case \(bc)%" }
                rows.append(Row(icon: ic, title: n, sub: sub, hint: c ? "disconnect" : "connect", tint: c ? "ACCENT" : nil, on: c, keep: true, run: run(c ? "blueutil --disconnect \(a)" : "blueutil --connect \(a); sleep 2; d=$(SwitchAudioSource -a -t output | grep -iF \(q(String(n.prefix(12)))) | head -1); [ -n \"$d\" ] && SwitchAudioSource -t output -s \"$d\"")))
            }
            rows.sort { ($0.on == true ? 0 : 1, $0.title) < ($1.on == true ? 0 : 1, $1.title) }
        }
        let paired = Set(rows.map { $0.title })
        let near = NEARBY.filter { !paired.contains($0.1) }.map { d in Row(icon: "󰂰", title: d.1, sub: d.0, hint: "pair", keep: true, run: run("blueutil --pair \(d.0) && blueutil --connect \(d.0)")) }
        let scan = Row(icon: SCANNING ? "󰑓" : "󰂰", title: SCANNING ? "Scanning…" : "Scan for new devices", keep: true, run: {
            guard !SCANNING else { return }; SCANNING = true
            DispatchQueue.global().async {
                let r = (json(sh("blueutil --inquiry 6 --format json")) as? [[String: Any]]) ?? []
                NEARBY = r.compactMap { d in guard let a = d["address"] as? String else { return nil }; return (a, (d["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? a) }
                SCANNING = false; DispatchQueue.main.async { SHELL?.load() } } })
        return [Sec(title: "", rows: [Row(icon: on ? "󰂯" : "󰂲", title: "Bluetooth", hint: on ? "on" : "off", on: on, keep: true, run: run("blueutil -p toggle"))]),
                Sec(title: "my devices", rows: rows),
                Sec(title: "nearby", rows: on ? [scan] + near : []),
                Sec(title: "", rows: [Row(icon: "󰒓", title: "Bluetooth settings", run: run("open 'x-apple.systempreferences:com.apple.BluetoothSettings'"))])]
    }
    static var wifiScan: [(ssid: String, rssi: Int, secure: Bool)] = []; static var wifiScanAt = Date.distantPast; static var scanning = false
    static func scanWifi() {
        guard !scanning else { return }; scanning = true
        DispatchQueue.global(qos: .userInitiated).async {
            let ifc = CWWiFiClient.shared().interface(); var out: [(ssid: String, rssi: Int, secure: Bool)] = []; var seen = Set<String>()
            for n in ((try? ifc?.scanForNetworks(withName: nil)) ?? []).sorted(by: { $0.rssiValue > $1.rssiValue }) {
                guard let id = n.ssid, !id.isEmpty, !seen.contains(id) else { continue }; seen.insert(id); out.append((id, n.rssiValue, !n.supportsSecurity(.none))) }
            DispatchQueue.main.async { if !out.isEmpty { wifiScan = out; wifiScanAt = Date() }; scanning = false
                if let s = SHELL, s.mode == "network", s.path.isEmpty { s.load() } }
        }
    }
    static func knownWifi() -> Set<String> { Set((CWWiFiClient.shared().interface()?.configuration()?.networkProfiles.array as? [CWNetworkProfile] ?? []).compactMap { $0.ssid }) }
    static func joinWifi(_ ssid: String, _ pw: String?) {
        DispatchQueue.global(qos: .userInitiated).async {
            let ifc = CWWiFiClient.shared().interface(); var err = ""
            if let n = (try? ifc?.scanForNetworks(withName: ssid))?.first {
                do { try ifc?.associate(to: n, password: pw) } catch { err = (error as NSError).localizedDescription }
            } else { err = "can't see that network right now" }
            DispatchQueue.main.async {
                (NSApp.delegate as? App)?.toast(err.isEmpty ? "󰖩" : "󰖪", err.isEmpty ? "Connected to \(ssid)" : "Couldn't join \(ssid)", err.isEmpty ? "" : (pw == nil ? "it needs the password" : err), src: "mac")
                bg("sketchybar --trigger wifi_change"); if let s = SHELL, s.mode == "network" { s.load() }
            }
        }
    }
    static func wifiJoin(_ ssid: String) -> [Sec] {
        let net = wifiScan.first { $0.ssid == ssid }; let known = knownWifi().contains(ssid)
        var rows: [Row] = []
        if net?.secure ?? true {
            rows.append(Row(icon: "󰌾", title: "{{password}}", sub: "type the password, then enter", tint: "ACCENT", run: { let pw = SHELL?.query ?? ""; guard !pw.isEmpty else { return }; joinWifi(ssid, pw) }))
            if known { rows.append(Row(icon: "󰖩", title: "Join with the saved password", run: { joinWifi(ssid, nil) })) }
        } else { rows.append(Row(icon: "󰖩", title: "Join (open network)", tint: "ACCENT", run: { joinWifi(ssid, nil) })) }
        return [Sec(title: ssid, rows: rows)]
    }
    static func network() -> [Sec] {
        let wifi = sh("networksetup -getairportpower en0 | awk '{print $NF}'").lowercased() == "on"
        DispatchQueue.main.async { LOC?.ask() }
        let ifc = CWWiFiClient.shared().interface()
        let ssid = ifc?.ssid() ?? ""; let rssi = ifc?.rssiValue() ?? 0; let ch = ifc?.wlanChannel()?.channelNumber ?? 0; let rate = Int(ifc?.transmitRate() ?? 0)
        let lanip = sh("ipconfig getifaddr en0")
        let bars = rssi == 0 ? "" : rssi > -55 ? "▂▄▆█" : rssi > -67 ? "▂▄▆_" : rssi > -75 ? "▂▄__" : "▂___"
        var cur: [Row] = [Row(icon: wifi ? "󰖩" : "󰖪", title: "Wi-Fi", hint: wifi ? "on" : "off", on: wifi, keep: true, run: run("networksetup -setairportpower en0 \(wifi ? "off" : "on")"))]
        if wifi && !ssid.isEmpty {
            cur.append(Row(icon: "󰤨", title: ssid, sub: "\(rssi) dBm · ch \(ch) · \(rate) Mb/s · \(lanip)", hint: bars, tint: "ACCENT"))
        } else if wifi { cur.append(Row(icon: "󰤫", title: lanip.isEmpty ? "Not connected" : "Connected", sub: lanip.isEmpty ? "" : "allow location for a@ to see the network name · \(lanip)", tint: "DIM")) }
        var avail: [Row] = []
        if wifi {
            if Date().timeIntervalSince(wifiScanAt) > 20 { DispatchQueue.main.async { scanWifi() } }
            let known = knownWifi()
            for n in wifiScan where n.ssid != ssid {
                avail.append(Row(icon: n.secure ? "󰤪" : "󰤨", title: n.ssid, sub: "\(n.rssi) dBm" + (known.contains(n.ssid) ? " · saved" : ""), hint: n.secure ? "󰌾" : "", go: "w:" + n.ssid))
                if avail.count >= 8 { break }
            }
            if avail.isEmpty { avail.append(Row(icon: "󰑓", title: scanning || wifiScan.isEmpty ? "Looking for networks…" : "No other networks", tint: "DIM")) }
        }
        return [Sec(title: "wi-fi", rows: cur),
                Sec(title: "available", rows: avail),
                Sec(title: "", rows: [Row(icon: "󰒓", title: "Wi-Fi settings", run: run("open 'x-apple.systempreferences:com.apple.wifi-settings-extension'"))]),
                jellstrip()]
    }
    static func jellstrip() -> Sec {
        let tj = json(sh("/Applications/Tailscale.app/Contents/MacOS/Tailscale status --json")) as? [String: Any]
        let st = (tj?["BackendState"] as? String ?? "off").lowercased()
        let ex = ((tj?["ExitNodeStatus"] as? [String: Any])?["ID"] as? String).map { !$0.isEmpty } ?? false
        let ip = ((tj?["Self"] as? [String: Any])?["TailscaleIPs"] as? [String])?.first ?? ""
        let dns = sh("scutil --dns | awk '/nameserver\\[0\\]/{print $3; exit}'")
        let srv = sh("curl -sk -o /dev/null -m 1.5 -w '%{http_code} %{time_total}' https://yt.adi.arpa/").split(separator: " ")
        let up = srv.first == "200"; let ms = srv.count > 1 ? Int((Double(srv[1]) ?? 0) * 1000) : 0
        return Sec(title: "jellstrip", rows: [
                    Row(icon: "󰖂", title: "Tailscale", sub: ip, hint: st, tint: st == "running" ? "ACCENT" : "RED", on: st == "running", run: run("open -a Tailscale")),
                    Row(icon: "󰒃", title: "Send all traffic through home", hint: "⌥⌃ H", on: ex, keep: true, run: run("jt-exit toggle")),
                    Row(icon: up ? "󰒋" : "󰒎", title: up ? "Server up" : "Server unreachable", hint: up ? "\(ms) ms" : "", tint: up ? "ACCENT" : "RED", run: run("sleep 0.2; jt-shell menu/server")),
                    Row(icon: "󰍹", title: "DNS", hint: dns, disabled: false)])
    }
    static func phone() -> [Sec] {
        guard let j = json(sh("curl -s -m 4 https://yt.adi.arpa/hub/devices")) as? [String: Any], let devs = j["devices"] as? [[String: Any]] else {
            return [Sec(title: "", rows: [Row(icon: "󰥐", title: "Hub not reachable", tint: "RED")])] }
        let mac = devs.first { ($0["kind"] as? String) == "mac" }; let macId = mac?["id"] as? String ?? ""
        var secs: [Sec] = []
        if let p = devs.first(where: { ($0["kind"] as? String) == "phone" }) {
            let id = p["id"] as? String ?? "", n = p["name"] as? String ?? "Phone", online = p["online"] as? Bool ?? false
            let b = p["bat"] as? [String: Any]; let l = b?["l"].map { "\($0)" } ?? "?"; let c = b?["c"] as? Bool ?? false
            let seen = Int(Date().timeIntervalSince1970) - (p["seen"] as? Int ?? 0)
            let send = { (body: String) in run("curl -s -m 5 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d \(q(body))") }
            var rows = [Row(icon: "󰄜", title: n, sub: (online ? "online" : "away") + " · seen " + (seen < 90 ? "now" : "\(seen / 60) min ago"), hint: "\(l)%" + (c ? " 󰂄" : ""), tint: online ? "ACCENT" : "DIM")]
            for a in (p["acc"] as? [[String: Any]] ?? []) { rows.append(Row(icon: "󰖉", title: a["name"] as? String ?? "", hint: (a["l"] as? Int).map { "\($0)%" } ?? "", tint: "DIM")) }
            secs.append(Sec(title: "phone", rows: rows))
            secs.append(Sec(title: "actions", rows: [
                Row(icon: "󱫐", title: "Ring my phone", run: send("{\"to\":\"\(id)\",\"from\":\"\(macId)\",\"type\":\"ctl\",\"cmd\":\"ring\"}")),
                Row(icon: "󰅇", title: "Send clipboard to phone", run: run("pbpaste | jq -Rs '{to:\"\(id)\",from:\"\(macId)\",type:\"share\",what:\"clip\",text:.}' | curl -s -m 5 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d @- ; osascript -e 'display notification \"sent\" with title \"clipboard → phone\"'")),
                Row(icon: "󰀂", title: "Phone hotspot on", run: send("{\"to\":\"\(id)\",\"from\":\"\(macId)\",\"type\":\"ctl\",\"cmd\":\"hotspot:on\"}"))]))
        }
        if let ap = (mac?["acc"] as? [[String: Any]])?.first(where: { (($0["name"] as? String) ?? "").lowercased().contains("airpods") }) {
            let con = sh("blueutil --connected --format json | jq '[.[]|select(.name|test(\"airpods\";\"i\"))]|length'") != "0"
            var bl = ap["bl"].map { "\($0)" } ?? "–", br = ap["br"].map { "\($0)" } ?? "–", bc = ap["bc"].map { "\($0)" } ?? "–"
            if con, let lp = airpodsLocal() { bl = lp.0; br = lp.1; bc = lp.2 }
            secs.append(Sec(title: "airpods", rows: [Row(icon: "󰋋", title: ap["name"] as? String ?? "AirPods", sub: "L \(bl)%  R \(br)%  case \(bc)%", hint: con ? "disconnect" : "connect", tint: con ? "ACCENT" : nil, on: con, keep: true, run: run("jt-airpods"))]))
        }
        return secs + [jellstrip()]
    }
    static let SSH = "ssh -o ConnectTimeout=5 -o BatchMode=yes root@192.168.1.200"
    static func gb(_ b: Double) -> String { b > 1e12 ? String(format: "%.1fT", b / 1e12) : String(format: "%.0fG", b / 1e9) }
    static func server(quick: Bool = false) -> [Sec] {
        var stat: [Row] = []
        if !quick, let j = json(sh("curl -s -m 4 https://yt.adi.arpa/hub/server")) as? [String: Any] {
            let cpu = j["cpu"] as? Int ?? 0, temp = j["temp"] as? Int ?? 0, up = (j["up"] as? Int ?? 0) / 3600
            let mem = j["mem"] as? [String: Double] ?? [:], tot = mem["total"] ?? 1, av = mem["avail"] ?? 0
            let dk = j["docker"] as? [String: Int] ?? [:], dUp = dk["up"] ?? 0, dAll = dk["all"] ?? 0
            stat.append(Row(icon: "󰍛", title: "CPU \(cpu)%  ·  \(temp)°C", sub: "up \(up / 24)d \(up % 24)h", tint: cpu > 80 || temp > 80 ? "AMBER" : nil))
            stat.append(Row(icon: "󰘚", title: "Memory \(gb(tot - av)) of \(gb(tot))", sub: "\(Int((tot - av) / tot * 100))% used"))
            for d in (j["disks"] as? [[String: Any]] ?? []) { let sz = d["size"] as? Double ?? 1, us = d["used"] as? Double ?? 0
                stat.append(Row(icon: "󰋊", title: "\(d["name"] as? String ?? "") \(gb(us)) of \(gb(sz))", sub: "\(Int(us / sz * 100))% full", tint: us / sz > 0.9 ? "RED" : nil)) }
            stat.append(Row(icon: "󰡨", title: "\(dUp) of \(dAll) apps running", sub: dAll > dUp ? "\(dAll - dUp) stopped · enter to see" : "all good", tint: dAll > dUp ? "AMBER" : "ACCENT", go: "containers"))
        } else { stat.append(Row(icon: "󰑓", title: "Checking the server…", tint: "DIM")) }
        var bk: [Row] = []
        if !quick, let b = json(sh("\(SSH) cat /srv/backup/status.json 2>/dev/null")) as? [String: Any] {
            let ok = b["ok"] as? Bool ?? false, at = Date(timeIntervalSince1970: b["at"] as? Double ?? 0)
            bk.append(Row(icon: ok ? "󰁯" : "󰀦", title: ok ? "Last backup OK" : "Last backup failed", sub: ago(at) + (ok ? "" : " · " + (b["msg"] as? String ?? "")), tint: ok ? "ACCENT" : "RED"))
        }
        bk.append(Row(icon: "󰆓", title: "Back up now", sub: "runs in the background", run: run("\(SSH) systemctl start --no-block jt-backup.service && jt-notify 'Backup started' 'on the server' '󰆓'")))
        var groups: [String: [Row]] = [:]; var order: [String] = []
        for l in readFile(J + "/services.tsv").split(separator: "\n") { let f = l.split(separator: "\t").map(String.init); guard f.count == 4 else { continue }
            if groups[f[0]] == nil { order.append(f[0]); groups[f[0]] = [] }
            groups[f[0]]!.append(Row(icon: f[1], title: f[2], sub: f[3].replacingOccurrences(of: "https://", with: ""), run: run("open \(q(f[3]))"))) }
        let tools = Sec(title: "tools", rows: [
            Row(icon: "󰄪", title: "Server stats (btop)", hint: "⌥⇧⌘ T", run: run("jt-tui ssh -t root@192.168.1.200 btop")),
            Row(icon: "󰡨", title: "Docker (lazydocker)", hint: "⌥⇧ D", run: run("jt-tui ssh -t root@192.168.1.200 pct exec 101 -- lazydocker")),
            Row(icon: "󰣀", title: "Server shell", hint: "⌥⇧ P", run: run("jt-tui ssh root@192.168.1.200")),
            Row(icon: "󰆍", title: "Apps folder shell", sub: "/opt/homestack", run: run("jt-tui ssh -t root@192.168.1.200 pct exec 101 -- bash -c 'cd /opt/homestack; exec bash'"))])
        return [Sec(title: "jellstrip", rows: stat), Sec(title: "backup", rows: bk), tools] + order.map { Sec(title: $0, rows: groups[$0]!) }
    }
    static func containers() -> [Sec] {
        let out = sh("\(SSH) \"pct exec 101 -- docker ps -a --format '{{.Names}}|{{.State}}|{{.Status}}'\"")
        let rows = out.split(separator: "\n").compactMap { l -> (String, String, String)? in let f = l.split(separator: "|").map(String.init); return f.count == 3 ? (f[0], f[1], f[2]) : nil }
            .sorted { ($0.1 == "running" ? 1 : 0, $0.0) < ($1.1 == "running" ? 1 : 0, $1.0) }
            .map { c in Row(icon: c.1 == "running" ? (c.2.contains("unhealthy") ? "󰀦" : "󰐊") : "󰓛", title: c.0, sub: c.2.lowercased(), tint: c.1 != "running" ? "RED" : c.2.contains("unhealthy") ? "AMBER" : nil, go: "c:" + c.0) }
        return [Sec(title: "\(rows.count) apps · enter for actions", rows: rows.isEmpty ? [Row(icon: "󰅖", title: "Couldn't reach the server", tint: "RED")] : rows)]
    }
    static func container(_ n: String) -> [Sec] {
        let st = sh("\(SSH) \"pct exec 101 -- docker inspect -f '{{.State.Status}} {{.State.StartedAt}}' \(n)\"")
        let running = st.hasPrefix("running"); let c = "\(SSH) pct exec 101 -- docker"
        return [Sec(title: n, rows: [
            Row(icon: running ? "󰐊" : "󰓛", title: running ? "Running" : "Stopped", sub: String(st.dropFirst(running ? 8 : 0).prefix(19)), tint: running ? "ACCENT" : "RED", disabled: true),
            Row(icon: "󰜉", title: "Restart", run: run("\(c) restart \(q(n)) >/dev/null && jt-notify 'Restarted' \(q(n)) '󰜉'")),
            Row(icon: running ? "󰓛" : "󰐊", title: running ? "Stop" : "Start", run: run("\(c) \(running ? "stop" : "start") \(q(n)) >/dev/null && jt-notify '\(running ? "Stopped" : "Started")' \(q(n)) '󰡨'")),
            Row(icon: "󰌱", title: "Live logs", run: run("jt-tui ssh -t root@192.168.1.200 pct exec 101 -- docker logs -f --tail 200 \(q(n))")),
            Row(icon: "󰆍", title: "Shell inside", run: run("jt-tui ssh -t root@192.168.1.200 pct exec 101 -- docker exec -it \(q(n)) sh"))])]
    }
    static func launchRow(_ n: String, _ p: String) -> Row { var r = Row(icon: "󰀻", title: n, hint: "Application", run: { bump("app:" + n); bg("open \(q(p))") }); r.app = p; return r }
    static func home() -> [Sec] {
        let f = freq(); let top = APPS.filter { f["app:" + $0.0] != nil }.sorted { f["app:" + $0.0]! > f["app:" + $1.0]! }.prefix(5)
        var s = menu(""); if !top.isEmpty { s.insert(Sec(title: "recent apps", rows: top.map { launchRow($0.0, $0.1) }), at: 0) }
        let rf = Files.recents(); if !rf.isEmpty { s.insert(Sec(title: "recent files", rows: rf.map { Files.row($0) }), at: top.isEmpty ? 0 : 1) }
        s[s.count - 1].title = top.isEmpty ? "" : "a@"
        return s
    }
    static var searchMemo: (String, [Sec]) = ("", [])
    static func search(_ q: String, _ scope: String = "") -> [Sec] {
        let key = q + "\u{1}" + scope
        if searchMemo.0 == key { return searchMemo.1 }
        if !scope.isEmpty { let r = scoped(q, scope); searchMemo = (key, r); return r }
        var secs: [Sec] = []
        let qk = quickRows(q); if !qk.isEmpty { secs.append(Sec(title: "quicklinks", rows: qk)) }
        let sn = snippetRows(q); if !sn.isEmpty { secs.append(Sec(title: "snippets", rows: sn)) }
        if let fx = FX.row(q) { secs.append(Sec(title: "currency", rows: [fx])) }
        let tz = timeRows(q); if !tz.isEmpty { secs.append(Sec(title: "time", rows: tz)) }
        if q.hasPrefix(":") { let e = Emoji.find(String(q.dropFirst()), 8); if !e.isEmpty { secs.append(Sec(title: "emoji", rows: e)) } }
        if let v = calc(q) { let r = v == v.rounded() && abs(v) < 1e15 ? String(Int(v)) : String(format: "%.6g", v)
            secs.append(Sec(title: "calculator", rows: [Row(icon: "󰃬", title: "= " + r, sub: "enter copies", tint: "ACCENT", run: { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(r, forType: .string) })])) }
        if let c = convert(q) { secs.append(Sec(title: "convert", rows: [Row(icon: "󰃬", title: "= " + c, sub: q, hint: "enter copies", tint: "ACCENT", run: { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(c, forType: .string) })])) }
        let f = freq()
        let apps = APPS.map { ($0, score($0.0, q), score($0.0, q) + min(30, f["app:" + $0.0, default: 0] * 3)) }.filter { $0.1 >= 50 || ($0.1 == 20 && q.count <= 3) }.map { ($0.0, $0.2) }.sorted { $0.1 > $1.1 }.prefix(7).map { launchRow($0.0.0, $0.0.1) }
        if !apps.isEmpty { secs.append(Sec(title: "apps", rows: Array(apps).map { r in var r = r
            if let run = NSWorkspace.shared.runningApplications.first(where: { $0.localizedName == r.title }) { r.hint = "Running"; r.altName = "Quit"; r.alt = { run.terminate() } }
            return r })) }
        let ql = q.lowercased()
        if ql.hasPrefix("quit ") || ql.hasPrefix("kill ") {
            let n = String(q.dropFirst(5))
            let rows = NSWorkspace.shared.runningApplications.filter { $0.activationPolicy == .regular && score($0.localizedName ?? "", n) > 20 }.prefix(5).map { a in
                Row(icon: "󰅖", title: "Quit " + (a.localizedName ?? ""), hint: "⌘↵ force", tint: "RED", run: { a.terminate() }) }
            if !rows.isEmpty { secs.insert(Sec(title: "running", rows: Array(rows)), at: 0) }
        }
        var acts: [Row] = []
        for p in ["", "learn", "trigger", "style", "server", "connect", "system"] { for r in menu(p).flatMap({ $0.rows }) where r.go == nil || r.go!.hasPrefix("mode:") {
            if score(r.title, q) > 20 { var x = r; x.sub = p.isEmpty ? x.sub : p; acts.append(x) } } }
        let cmds = commandRows(q, 4)
        if !acts.isEmpty || !cmds.isEmpty { secs.append(Sec(title: "actions", rows: cmds + Array(acts.sorted { score($0.title, q) > score($1.title, q) }.prefix(6 - min(4, cmds.count))))) }
        let pr = phoneRows(q); if !pr.isEmpty { secs.append(Sec(title: "phone", rows: Array(pr.prefix(4)))) }
        let mi = MenuItems.find(q, 4); if !mi.isEmpty { secs.append(Sec(title: "menu · " + (MenuItems.app?.localizedName ?? "app"), rows: mi)) }
        let cl = clipRows(q, 3); if !cl.isEmpty && q.count >= 3 { secs.append(Sec(title: "clipboard", rows: cl)) }
        var srv: [Row] = []
        for l in readFile(J + "/services.tsv").split(separator: "\n") { let x = l.split(separator: "\t").map(String.init); guard x.count == 4, score(x[2], q) > 20 else { continue }
            srv.append(Row(icon: x[1], title: x[2], sub: x[3].replacingOccurrences(of: "https://", with: ""), run: run("open \(shq(x[3]))"))) }
        if !srv.isEmpty { secs.append(Sec(title: "server", rows: Array(srv.prefix(5)))) }
        if let files = Files.find(q) { if !files.isEmpty { secs.append(Sec(title: "files", rows: files.map { Files.row($0) })) } }
        else if q.count >= 2 { secs.append(Sec(title: "files", rows: [Row(icon: "󰑓", title: "Searching your files…", tint: "DIM", disabled: true)])) }
        let set = SETTINGS.filter { score($0.0, q) > 20 }.prefix(4).map { s in Row(icon: s.1, title: s.0, sub: "settings", run: run("open 'x-apple.systempreferences:\(s.2)'")) }
        if !set.isEmpty { secs.append(Sec(title: "settings", rows: Array(set))) }
        let enc = q.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? q
        if !q.hasPrefix(":") { secs.append(Sec(title: "web", rows: [Row(icon: "󰍉", title: "Search \"\(q)\"", sub: "adi@search", run: run("open 'https://search.adi.arpa/?q=\(enc)'")),
                                            Row(icon: "󰎆", title: "Music for \"\(q)\"", sub: "adi@yt music", run: run("open 'https://yt.adi.arpa/adi/#/search?q=\(enc)&m=music'")),
                                            Row(icon: "󰗃", title: "Videos for \"\(q)\"", sub: "adi@yt", run: run("open 'https://yt.adi.arpa/adi/#/search?q=\(enc)&m=video'"))])) }
        searchMemo = (key, secs); return secs
    }
    // one kind of result only (the chips next to the search pill, or Tab)
    static func scoped(_ q: String, _ sc: String) -> [Sec] {
        switch sc {
        case "apps":
            let f = freq()
            let a = q.isEmpty ? APPS.sorted { (f["app:" + $0.0] ?? 0, $1.0) > (f["app:" + $1.0] ?? 0, $0.0) }.prefix(60).map { launchRow($0.0, $0.1) }
                              : APPS.map { ($0, score($0.0, q)) }.filter { $0.1 > 20 }.sorted { $0.1 > $1.1 }.prefix(30).map { launchRow($0.0.0, $0.0.1) }
            return [Sec(title: q.isEmpty ? "all apps" : "apps", rows: Array(a))]
        case "files":
            if q.isEmpty { return [Sec(title: "recent files", rows: Files.recents().map { Files.row($0) })] }
            if let f = Files.find(q) { return [Sec(title: "files", rows: f.isEmpty ? [Row(icon: "sf:doc", title: "No files called \"\(q)\"", tint: "DIM", disabled: true)] : f.map { Files.row($0) })] }
            return [Sec(title: "files", rows: [Row(icon: "󰑓", title: "Searching your files…", tint: "DIM", disabled: true)])]
        case "clipboard": let c = clipRows(q, 60); return [Sec(title: "clipboard · enter pastes", rows: c.isEmpty ? [Row(icon: "sf:doc.on.clipboard", title: "Nothing copied yet", tint: "DIM", disabled: true)] : c)]
        case "emoji": return [Sec(title: "emoji · enter pastes", rows: Emoji.find(q, 60))]
        default:
            var secs = [Sec(title: "commands", rows: commandRows(q, q.isEmpty ? 30 : 8))]
            let pr = phoneRows(q); if !pr.isEmpty { secs.append(Sec(title: "phone", rows: pr)) }
            let mi = MenuItems.find(q, 12); if !mi.isEmpty { secs.append(Sec(title: "menu · " + (MenuItems.app?.localizedName ?? "app"), rows: mi)) }
            return secs
        }
    }
    static func fonts() -> [Sec] {
        let cur = MONO
        let fams = NSFontManager.shared.availableFontFamilies.filter { ($0.hasSuffix("Nerd Font") || $0.hasSuffix(" NF")) && !$0.contains("Propo") }.sorted()
        return [Sec(title: "font · used by the bar, panels, terminal, firefox, vs code", rows: fams.map { f in
            Row(font: f, icon: f == cur ? "󰄬" : "", title: f, sub: "", tint: f == cur ? "ACCENT" : nil, keep: true, run: run("jt-font-set \(q(f))")) })]
    }
    static var hubNotes: [Note] = []
    static func notifDetail(_ key: String) -> [Sec] {
        guard let n = PHONE.first(where: { $0.key == key }) else { return [Sec(title: "", rows: [Row(icon: "󰂜", title: "This notification is gone", tint: "DIM")])] }
        var rows: [Row] = []
        if n.reply >= 0 { rows.append(Row(icon: "󰑊", title: "{{reply}}", sub: "type, then enter to send", tint: "ACCENT", run: {
            let t = SHELL?.query ?? ""; guard !t.isEmpty else { return }
            hubSend(["to": n.from, "type": "notify-act", "key": n.key, "act": "reply", "index": n.reply, "text": t]); PHONE.removeAll { $0.key == n.key } })) }
        for (i, a) in n.actions.enumerated() where i != n.reply {
            rows.append(Row(icon: "󰁔", title: a, run: { hubSend(["to": n.from, "type": "notify-act", "key": n.key, "act": "press", "index": i]) })) }
        rows.append(Row(icon: "󰅖", title: "Dismiss on phone", run: { hubSend(["to": n.from, "type": "notify-act", "key": n.key, "act": "dismiss"]); PHONE.removeAll { $0.key == n.key } }))
        rows.append(Row(icon: "󰆏", title: "Copy text", run: { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(n.text.isEmpty ? n.title : n.text, forType: .string) }))
        var head = Row(icon: appIcon(n.app), title: n.title.isEmpty ? n.app : n.title, sub: n.app.lowercased() + " · " + ago(n.at), tint: "ACCENT", disabled: true)
        head.body = n.text.trimmingCharacters(in: .whitespacesAndNewlines)
        return [Sec(title: "", rows: [head]), Sec(title: "actions", rows: rows)]
    }
    static func notifications() -> [Sec] {
        let all = (NOTES + hubNotes.filter { h in !PHONE.contains { $0.title == h.title && abs($0.at.timeIntervalSince(h.at)) < 5 } }).sorted { $0.at > $1.at }
        var secs = [Sec(title: "", rows: [
            Row(icon: DND ? "󰂛" : "󰂚", title: "Do not disturb", sub: DND ? "toasts are quiet" : "toasts on", on: DND, keep: true, run: { DND.toggle() }),
            Row(icon: "󰆴", title: "Clear all", keep: true, run: { NOTES.removeAll(); hubNotes.removeAll(); PHONE.removeAll(); UNREAD = 0
                bg("curl -s -m 4 -X DELETE https://yt.adi.arpa/hub/notes"); setBell() })])]
        if !PHONE.isEmpty {
            secs.append(Sec(title: "from your phone", rows: PHONE.prefix(40).map { n in
                Row(icon: appIcon(n.app), title: n.title.isEmpty ? n.app : n.title, sub: n.text.isEmpty ? n.app.lowercased() : n.text.replacingOccurrences(of: "\n", with: " "),
                    hint: ago(n.at) + (n.reply >= 0 ? "  ↩" : ""), go: "n:" + n.key) }))
        }
        for src in ["phone", "jellstrip", "mac"] {
            let rows = all.filter { $0.src == src }.prefix(25).map { n in
                Row(icon: n.icon, title: n.title.isEmpty ? "notification" : n.title, sub: n.body.replacingOccurrences(of: "\n", with: " "), hint: ago(n.at), run: {
                    NSPasteboard.general.clearContents(); NSPasteboard.general.setString(n.body.isEmpty ? n.title : n.body, forType: .string) }) }
            if !rows.isEmpty { secs.append(Sec(title: src == "phone" ? "from your phone" : src == "jellstrip" ? "jellstrip" : "this mac", rows: Array(rows))) }
        }
        if secs.count == 1 { secs.append(Sec(title: "", rows: [Row(icon: "󰂜", title: "No notifications", sub: "all caught up", tint: "DIM")])) }
        return secs
    }
    static func pullHub() {
        guard let j = json(sh("curl -s -m 4 'https://yt.adi.arpa/hub/notes?n=60'")) as? [String: Any], let arr = j["notes"] as? [[String: Any]] else { return }
        hubNotes = arr.map { d in
            let kind = d["kind"] as? String ?? ""; let from = d["from"] as? String ?? ""
            let at = Date(timeIntervalSince1970: (d["at"] as? Double ?? 0) / 1000)
            return Note(icon: kind == "notify" ? "󰄜" : kind == "clip" ? "󰅇" : kind == "file" ? "󰈔" : "󰌹", title: (d["title"] as? String ?? "").isEmpty ? from : d["title"] as? String ?? "", body: d["body"] as? String ?? "", at: at, src: "phone")
        }
    }
    static func clipboard() -> [Sec] {
        let rows = CLIPS.prefix(60).map { c -> Row in
            let one = c.text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "\n", with: " ⏎ ")
            let lines = c.text.split(separator: "\n").count
            return Row(icon: c.text.hasPrefix("http") ? "󰌹" : lines > 1 ? "󰦨" : "󰅍", title: String(one.prefix(70)), sub: (lines > 1 ? "\(lines) lines · " : "") + ago(c.at), run: {
                NSPasteboard.general.clearContents(); NSPasteboard.general.setString(c.text, forType: .string) })
        }
        return [Sec(title: "", rows: [
                    Row(icon: "󰄜", title: "Send clipboard to phone", run: run("jt-clip-phone")),
                    Row(icon: "󰆴", title: "Clear history", keep: true, run: { CLIPS.removeAll() })]),
                Sec(title: "history · enter copies", rows: rows.isEmpty ? [Row(icon: "󰅍", title: "Nothing copied yet", tint: "DIM")] : Array(rows))]
    }
    static func power() -> [Sec] {
        let b = sh("pmset -g batt"); let pct = b.range(of: #"\d+%"#, options: .regularExpression).map { String(b[$0]) } ?? "?"
        let t = b.range(of: #"\d+:\d+ remaining"#, options: .regularExpression).map { String(b[$0]) } ?? ""
        let ac = b.contains("AC Power")
        let st = { (f: String) in FileManager.default.fileExists(atPath: J + "/state/" + f) }
        return [Sec(title: "battery", rows: [Row(icon: ac ? "󰂄" : "󰁹", title: pct, sub: ac ? "on power" : (t.isEmpty ? "calculating" : t), tint: ac ? "ACCENT" : nil)]),
                Sec(title: "", rows: [
                    Row(icon: "󰅶", title: "Keep awake", hint: "⌥⌃ I", on: st("awake"), keep: true, run: run("jt-toggle awake")),
                    Row(icon: "󰖔", title: "Night light", on: st("night"), keep: true, run: run("jt-toggle night")),
                    Row(icon: "󰍛", title: "What's using energy", run: run("open -a 'Activity Monitor'")),
                    Row(icon: "󰒓", title: "Battery settings", run: run("open 'x-apple.systempreferences:com.apple.Battery-Settings.extension'"))]),
                Sec(title: "", rows: [Row(icon: "󰌾", title: "Lock", run: run("sleep 0.2; pmset displaysleepnow")), Row(icon: "󰒲", title: "Sleep", run: run("sleep 0.2; pmset sleepnow"))])]
    }
}

// ───────── views ─────────
struct Blur: NSViewRepresentable {
    func makeNSView(context: Context) -> NSVisualEffectView { let v = NSVisualEffectView(); v.material = .hudWindow; v.blendingMode = .behindWindow; v.state = .active; return v }
    func updateNSView(_ v: NSVisualEffectView, context: Context) {}
}
var MONO: String { let f = readFile(J + "/font"); return f.isEmpty ? "JetBrainsMono Nerd Font" : f }
let UIF = NSFont(name: "Geist-Regular", size: 12) != nil ? "Geist" : (NSFont(name: "SF Pro Text", size: 12) != nil ? "SF Pro Text" : "Helvetica Neue")
let ICONF = NSFont(name: "JetBrainsMono Nerd Font Propo", size: 12) != nil ? "JetBrainsMono Nerd Font Propo" : "JetBrainsMono Nerd Font"


// a@ panels use Apple's SF Symbols too (same look as the bar); anything unmapped keeps its old glyph
let SFMAP: [String: String] = [
    "\u{F0002}": "personalhotspot",
    "\u{F0004}": "person.crop.circle",
    "\u{F0009}": "person",
    "\u{F0026}": "exclamationmark.triangle",
    "\u{F003B}": "square.grid.2x2",
    "\u{F0054}": "arrow.up",
    "\u{F006F}": "list.bullet",
    "\u{F0070}": "clock.arrow.circlepath",
    "\u{F0079}": "battery.100",
    "\u{F0084}": "battery.100.bolt",
    "\u{F009A}": "bell",
    "\u{F009B}": "bell.slash",
    "\u{F009C}": "bell.slash",
    "\u{F00AF}": "BT",
    "\u{F00B0}": "BT",
    "\u{F00B1}": "BT",
    "\u{F00B2}": "BT",
    "\u{F00B5}": "circle.lefthalf.filled",
    "\u{F00DE}": "sun.min",
    "\u{F00DF}": "sun.max",
    "\u{F00E0}": "sun.max.fill",
    "\u{F00EC}": "plus.forwardslash.minus",
    "\u{F00ED}": "calendar",
    "\u{F0118}": "iphone",
    "\u{F011C}": "iphone.gen3",
    "\u{F011D}": "iphone",
    "\u{F011E}": "iphone.slash",
    "\u{F012A}": "chart.bar",
    "\u{F012C}": "checkmark",
    "\u{F0141}": "chevron.left",
    "\u{F0142}": "chevron.right",
    "\u{F0147}": "doc.on.clipboard",
    "\u{F014D}": "doc.on.clipboard",
    "\u{F0156}": "xmark.circle",
    "\u{F0176}": "cup.and.saucer",
    "\u{F018D}": "terminal",
    "\u{F018F}": "doc.on.doc",
    "\u{F0193}": "clock.arrow.circlepath",
    "\u{F01B4}": "trash",
    "\u{F01EE}": "envelope",
    "\u{F020D}": "film",
    "\u{F0214}": "doc",
    "\u{F0219}": "doc.text",
    "\u{F0249}": "arrow.down.circle",
    "\u{F02CA}": "internaldrive",
    "\u{F02CB}": "airpods.pro",
    "\u{F02DC}": "house",
    "\u{F02FD}": "info.circle",
    "\u{F02FE}": "info.circle",
    "\u{F030C}": "keyboard",
    "\u{F0331}": "list.bullet.rectangle",
    "\u{F0339}": "link",
    "\u{F033E}": "lock",
    "\u{F0343}": "rectangle.portrait.and.arrow.right",
    "\u{F0349}": "magnifyingglass",
    "\u{F035B}": "cpu",
    "\u{F035C}": "menubar.rectangle",
    "\u{F0361}": "macwindow",
    "\u{F036C}": "mic",
    "\u{F0374}": "minus",
    "\u{F0379}": "display",
    "\u{F037A}": "display.2",
    "\u{F037D}": "cellularbars",
    "\u{F0386}": "music.note",
    "\u{F03D8}": "paintpalette",
    "\u{F03E4}": "pause.fill",
    "\u{F03F2}": "powerplug",
    "\u{F040A}": "play.fill",
    "\u{F040C}": "plus",
    "\u{F0425}": "power",
    "\u{F044A}": "arrowshape.turn.up.left",
    "\u{F044B}": "record.circle",
    "\u{F0453}": "arrow.clockwise",
    "\u{F0483}": "lock.shield",
    "\u{F048B}": "server.rack",
    "\u{F048E}": "exclamationmark.triangle",
    "\u{F0493}": "gearshape",
    "\u{F04AD}": "forward.fill",
    "\u{F04AE}": "backward.fill",
    "\u{F04B2}": "moon.zzz",
    "\u{F04C3}": "speaker",
    "\u{F04DB}": "stop.fill",
    "\u{F050F}": "thermometer",
    "\u{F056E}": "square.grid.2x2",
    "\u{F057D}": "speaker.slash",
    "\u{F057E}": "speaker.wave.3",
    "\u{F057F}": "speaker.wave.1",
    "\u{F0580}": "speaker.wave.2",
    "\u{F0582}": "point.3.connected.trianglepath.dotted",
    "\u{F0589}": "wifi.slash",
    "\u{F0594}": "moon",
    "\u{F059F}": "globe",
    "\u{F05A3}": "rectangle.on.rectangle",
    "\u{F05A9}": "wifi",
    "\u{F05AA}": "wifi",
    "\u{F05C3}": "play.rectangle",
    "\u{F061A}": "memorychip",
    "\u{F0628}": "sparkles",
    "\u{F066F}": "rectangle.and.pencil.and.ellipsis",
    "\u{F06A9}": "cpu",
    "\u{F06B0}": "arrow.triangle.2.circlepath",
    "\u{F06D6}": "textformat",
    "\u{F06F3}": "bolt.horizontal",
    "\u{F0709}": "arrow.counterclockwise",
    "\u{F075F}": "speaker.slash",
    "\u{F07F8}": "mic",
    "\u{F0868}": "shippingbox",
    "\u{F08C0}": "terminal",
    "\u{F0928}": "wifi",
    "\u{F092A}": "wifi",
    "\u{F092B}": "wifi",
    "\u{F0950}": "iphone.slash",
    "\u{F09A8}": "square.and.arrow.up",
    "\u{F09D1}": "book",
    "\u{F0B4C}": "trash",
    "\u{F0B5F}": "rectangle.grid.1x2",
    "\u{F0B79}": "chart.line.uptrend.xyaxis",
    "\u{F0BE4}": "timer",
    "\u{F0BF9}": "lightbulb",
    "\u{F0D61}": "lock.open",
    "\u{F0E09}": "photo",
    "\u{F0E51}": "rectangle.dashed",
    "\u{F0E7A}": "wand.and.stars",
    "\u{F0F87}": "airpods",
    "\u{F0FCE}": "film",
    "\u{F10AC}": "rectangle.split.2x1",
    "\u{F13B7}": "heart.text.square",
    "\u{F14DE}": "bolt",
    "\u{F184F}": "speaker.wave.3",
    "\u{F1AD0}": "bell.and.waves.left.and.right"
]
var BTIMG: NSImage? = { let i = NSImage(contentsOfFile: J + "/icons/bt-fg.png"); i?.isTemplate = true; return i }()
struct Glyph: View {
    let g: String; let c: Color; var size: CGFloat = 14
    var body: some View {
        if g.hasPrefix("sf:") { Image(systemName: String(g.dropFirst(3))).font(.system(size: size, weight: .medium)).foregroundColor(c) }
        else if let n = SFMAP[g] {
            if n == "BT", let b = BTIMG { Image(nsImage: b).resizable().renderingMode(.template).aspectRatio(contentMode: .fit).frame(height: size * 1.3).foregroundColor(c) }
            else if NSImage(systemSymbolName: n, accessibilityDescription: nil) != nil { Image(systemName: n).font(.system(size: size, weight: .medium)).foregroundColor(c) }
            else { Text(g).font(.custom(ICONF, size: size + 1)).foregroundColor(c).fixedSize() }
        } else { Text(g).font(.custom(ICONF, size: size + 1)).foregroundColor(c).fixedSize() }
    }
}

enum AppIcons { static var c: [String: NSImage] = [:]
    static func get(_ p: String) -> NSImage { if let i = c[p] { return i }; let i = NSWorkspace.shared.icon(forFile: p); i.size = NSSize(width: 64, height: 64); c[p] = i; return i } }
struct HKey: PreferenceKey { static var defaultValue: CGFloat = 0; static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) } }
struct ShellView: View {
    @ObservedObject var s: Shell
    @ObservedObject var thumbs: Thumbs
    func c(_ k: String, _ d: Color) -> Color { s.pal[k] ?? d }
    var accent: Color { c("ACCENT", .green) }
    var fg: Color { c("FG", .white) }
    var dim: Color { c("DIM", .gray) }
    var item: Color { c("ITEM", Color(white: 0.12)) }
    var body: some View {
        if s.mode == "menu" && !s.isGrid { palette } else { panel }
    }
    // ───── the palette: a glass search pill (like macOS Spotlight) with a results card under it (Raycast size) ─────
    func glass(_ r: CGFloat) -> some View {
        ZStack {
            Blur(); c("BG", .black).opacity(0.70)
            LinearGradient(colors: [fg.opacity(0.07), .clear], startPoint: .top, endPoint: .init(x: 0.5, y: 0.45))   // light catching the top edge
        }
        .clipShape(RoundedRectangle(cornerRadius: r, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: r, style: .continuous)
            .strokeBorder(LinearGradient(colors: [fg.opacity(0.24), fg.opacity(0.07), fg.opacity(0.10)], startPoint: .top, endPoint: .bottom), lineWidth: 1))
        .shadow(color: .black.opacity(0.42), radius: 26, y: 14)
    }
    var palette: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Image(systemName: s.path.isEmpty ? "magnifyingglass" : "chevron.left").font(.system(size: 18, weight: .medium)).foregroundColor(s.query.isEmpty ? dim : fg).frame(width: 22)
                    .contentShape(Rectangle()).onTapGesture { if !s.path.isEmpty { s.back() } }
                if s.query.isEmpty { Text(placeholder).font(.custom(UIF, size: 19)).foregroundColor(dim.opacity(0.85)).lineLimit(1) }
                else { (Text(s.query).foregroundColor(fg) + Text("▍").foregroundColor(accent)).font(.custom(UIF, size: 19)).lineLimit(1) }
                Spacer(minLength: 8)
                if !s.path.isEmpty {
                    Text(crumb).font(.custom(UIF, size: 11.5).weight(.medium)).foregroundColor(dim).padding(.horizontal, 10).padding(.vertical, 5)
                        .background(Capsule().fill(fg.opacity(0.07))).overlay(Capsule().stroke(fg.opacity(0.09), lineWidth: 1))
                } else {
                    HStack(spacing: 6) {
                        ForEach(Shell.SCOPES, id: \.0) { sc in
                            let on = s.scope == sc.0
                            Image(systemName: sc.1).font(.system(size: 12.5, weight: .semibold)).foregroundColor(on ? c("ONACC", .black) : dim)
                                .frame(width: 30, height: 30).background(Circle().fill(on ? accent : fg.opacity(0.07))).overlay(Circle().stroke(fg.opacity(on ? 0 : 0.08), lineWidth: 1))
                                .help(sc.2).contentShape(Circle()).onTapGesture { withAnimation(.easeOut(duration: 0.15)) { s.scope = on ? "" : sc.0; s.sel = 0 } }
                        }
                    }
                }
            }
            .padding(.leading, 20).padding(.trailing, 13).frame(height: 58)
            .background(glass(29))
            VStack(spacing: 0) {
                if !s.scope.isEmpty {
                    HStack { Text(Shell.SCOPES.first { $0.0 == s.scope }?.2 ?? "").font(.custom(UIF, size: 12).weight(.semibold)).foregroundColor(accent)
                        Spacer(); Text("tab  next   ⌘1–5  pick").font(.custom(MONO, size: 10)).foregroundColor(dim) }.padding(.horizontal, 16).padding(.top, 10)
                }
                list.padding(.horizontal, 6).padding(.top, s.scope.isEmpty ? 6 : 0)
                Rectangle().fill(fg.opacity(0.07)).frame(height: 1)
                footer
            }
            .frame(height: 452).background(glass(22))
        }
        .padding(.horizontal, 20).padding(.top, 14).padding(.bottom, 26)
        .scaleEffect(s.shown ? 1 : 0.97, anchor: .top).opacity(s.shown ? 1 : 0)
        .animation(.spring(response: 0.24, dampingFraction: 0.86), value: s.shown)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }
    var panel: some View {
        VStack(alignment: .leading, spacing: 0) {
            if s.isGrid { header }
            else if !["music", "calendar"].contains(s.mode) { searchBar; Rectangle().fill(fg.opacity(0.07)).frame(height: 1).padding(.horizontal, -12) }
            else { header2 }
            if s.mode == "music" { MusicView(s: s, accent: accent, fg: fg, dim: dim, item: item) } else if s.isGrid { grid } else if s.mode == "calendar" { CalendarView(s: s, accent: accent, fg: fg, dim: dim, item: item) } else { list }
        }
        .padding(.horizontal, s.isGrid ? 24 : 6).padding(.top, s.isGrid ? 24 : 0).padding(.bottom, s.isGrid ? 24 : (["music", "calendar"].contains(s.mode) ? 10 : 0))
        .overlay(alignment: .bottom) { if !s.isGrid && !["music", "calendar"].contains(s.mode) { VStack(spacing: 0) { Rectangle().fill(fg.opacity(0.07)).frame(height: 1); footer }.background(ZStack { Blur(); c("BG", .black).opacity(0.85) }) } }
        .background(GeometryReader { g in Color.clear.preference(key: HKey.self, value: g.size.height) })
        .onPreferenceChange(HKey.self) { h in if s.mode == "music" && abs(h - s.contentH) > 1 { s.contentH = h; s.onLoad?() } }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(ZStack { Blur(); c("BG", .black).opacity(0.78) })
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(fg.opacity(0.10), lineWidth: 1))
        .shadow(color: .black.opacity(0.45), radius: 18, y: 8)
        .scaleEffect(s.shown || s.mode == "notifications" ? 1 : 0.96, anchor: .top).opacity(s.shown ? 1 : 0)
        .offset(x: (s.mode == "notifications" || s.mode == "srv") && !s.shown ? 480 : 0)
        .animation(.spring(response: 0.24, dampingFraction: 0.86), value: s.shown)
    }
    var header: some View {
        HStack(spacing: 10) {
            Text("a@").font(.custom(MONO, size: 14).weight(.heavy)).foregroundColor(accent)
            if s.isGrid {
                ForEach(["theme", "background"], id: \.self) { m in
                    Text(m).font(.custom(MONO, size: 12.5).weight(s.mode == m ? .bold : .regular)).foregroundColor(s.mode == m ? accent : dim)
                        .onTapGesture { s.open(m) }
                }
            }
            if s.isGrid { Spacer(minLength: 12); Text(s.query.isEmpty ? (s.busy ? "applying…" : hint) : "⌕ \(s.query)▍").font(.custom(MONO, size: 10.5)).foregroundColor(s.query.isEmpty ? dim : accent).lineLimit(1) }
        }.padding(.horizontal, 2).padding(.bottom, 16)
    }
    var header2: some View {
        HStack(spacing: 0) { Text("a").foregroundColor(fg); Text("@").foregroundColor(accent); Text("  " + s.mode).foregroundColor(dim) }
            .font(.custom(MONO, size: 12).weight(.bold)).padding(.horizontal, 8).padding(.top, 12).padding(.bottom, 8)
    }
    var crumb: String { ([s.mode == "srv" ? "server" : s.mode] + s.path.map { $0.hasPrefix("n:") ? "notification" : $0.hasPrefix("w:") ? "join" : $0.hasPrefix("c:") ? String($0.dropFirst(2)) : $0 }).joined(separator: " › ") }
    // search field: icon, what you typed (or a hint), and where you are
    var searchBar: some View {
        HStack(spacing: 10) {
            Image(systemName: s.path.isEmpty ? "magnifyingglass" : "chevron.left").font(.system(size: 14, weight: .medium)).foregroundColor(dim).frame(width: 18)
                .onTapGesture { if !s.path.isEmpty { s.back() } }
            if s.query.isEmpty || s.typing {
                Text(s.busy ? "Applying…" : placeholder).font(.custom(UIF, size: 15)).foregroundColor(dim.opacity(0.9)).lineLimit(1)
            } else {
                (Text(s.query).foregroundColor(fg) + Text("▍").foregroundColor(accent)).font(.custom(UIF, size: 15)).lineLimit(1)
            }
            Spacer(minLength: 10)
            Text(crumb).font(.custom(UIF, size: 11).weight(.medium)).foregroundColor(dim)
                .padding(.horizontal, 8).padding(.vertical, 3)
                .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(fg.opacity(0.06)))
                .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(fg.opacity(0.08), lineWidth: 1))
        }.padding(.horizontal, 14).frame(height: 48)
    }
    var placeholder: String {
        if s.mode == "menu" && s.path.isEmpty { return "Search apps, actions, server, settings…" }
        if s.mode == "notifications" { return "Search notifications" }
        if s.mode == "network" { return s.typing ? "Type the Wi-Fi password" : "Search networks" }
        if s.typing { return "Type your reply" }
        return "Search " + s.mode
    }
    // footer: brand on the left, what Enter/Esc do on the right
    var footer: some View {
        HStack(spacing: 8) {
            HStack(spacing: 0) { Text("a").foregroundColor(fg); Text("@").foregroundColor(accent) }.font(.custom(MONO, size: 12).weight(.heavy))
            Spacer()
            let r = s.flat.indices.contains(s.sel) ? s.flat[s.sel] : nil
            if let r = r, r.alt != nil { key(r.altName, "⌘↵") }
            if let r = r { key(r.go != nil ? "Open" : r.on != nil ? "Toggle" : s.typing ? "Send" : r.app != nil ? "Open" : "Run", "↵") }
            key(s.path.isEmpty ? "Close" : "Back", "esc")
        }.padding(.horizontal, 14).frame(height: 36)
    }
    func key(_ label: String, _ k: String) -> some View {
        HStack(spacing: 6) {
            Text(label).font(.custom(UIF, size: 11.5).weight(.medium)).foregroundColor(fg.opacity(0.8))
            Text(k).font(.custom(MONO, size: 10).weight(.semibold)).foregroundColor(dim)
                .padding(.horizontal, 5).frame(minWidth: 20, minHeight: 18)
                .background(RoundedRectangle(cornerRadius: 5, style: .continuous).fill(fg.opacity(0.07)))
                .overlay(RoundedRectangle(cornerRadius: 5, style: .continuous).stroke(fg.opacity(0.10), lineWidth: 1))
        }
    }
    var hint: String { s.mode == "menu" && s.path.isEmpty && s.query.isEmpty ? "type: apps · actions · server · settings · math" : s.mode == "music" ? "space ⏯   ← → track   esc" : s.isGrid ? "type to search   ↵ apply   ⇥ switch   esc" : s.mode == "calendar" ? "← →  month   esc" : "↑↓  ↵   esc" }
    var list: some View {
        ScrollViewReader { proxy in
            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 1) {
                    let rows = s.flat
                    ForEach(s.shownSecs) { sec in
                        if !sec.title.isEmpty {
                            Text(sec.title.contains("@") ? sec.title : sec.title.prefix(1).uppercased() + sec.title.dropFirst()).font(.custom(UIF, size: 11.5).weight(.semibold)).foregroundColor(dim)
                                .padding(.horizontal, 10).padding(.top, 12).padding(.bottom, 4)
                        } else if sec.id != s.shownSecs.first?.id { Rectangle().fill(fg.opacity(0.06)).frame(height: 1).padding(.vertical, 6).padding(.horizontal, 10) }
                        ForEach(sec.rows) { r in
                            let i = rows.firstIndex { $0.id == r.id } ?? -1
                            row(r, i == s.sel).id(r.id).onTapGesture { if i >= 0 { s.sel = i; s.activate() } }
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) { Color.clear.frame(height: s.mode == "menu" ? 4 : 38) }
            .onChange(of: s.sel) { _, v in let rows = s.flat; if v < rows.count { withAnimation(.easeOut(duration: 0.12)) { proxy.scrollTo(rows[v].id, anchor: .center) } } }
        }
    }
    @ViewBuilder func row(_ r: Row, _ on: Bool) -> some View {
        let tint = r.tint.flatMap { s.pal[$0] }
        if r.icon == "slider" {
            HStack(spacing: 12) {
                Glyph(g: s.volume == 0 ? "\u{F075F}" : s.volume < 40 ? "\u{F057F}" : "\u{F057E}", c: on ? accent : fg).frame(width: 24, height: 20)
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(dim.opacity(0.3)).frame(height: 6)
                        Capsule().fill(accent).frame(width: max(6, g.size.width * s.volume / 100), height: 6)
                    }.frame(maxHeight: .infinity).contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 0).onChanged { v in s.setVolume(Double(v.location.x / g.size.width * 100)) })
                }.frame(height: 22)
                Text("\(Int(s.volume))").font(.custom(MONO, size: 11.5).weight(.semibold)).foregroundColor(dim).frame(width: 30, alignment: .trailing)
            }.padding(.horizontal, 10).padding(.vertical, 7)
            .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(on ? item : .clear))
        } else {
            HStack(spacing: 12) {
                if let a = r.app { Image(nsImage: AppIcons.get(a)).resizable().frame(width: 26, height: 26) }
                else if !r.icon.isEmpty { Glyph(g: r.icon, c: tint ?? (on ? accent : fg), size: 13).frame(width: 26, height: 26)
                    .background(RoundedRectangle(cornerRadius: 7, style: .continuous).fill(fg.opacity(on ? 0.10 : 0.06)))
                    .overlay(RoundedRectangle(cornerRadius: 7, style: .continuous).stroke(fg.opacity(0.06), lineWidth: 1)) }
                VStack(alignment: .leading, spacing: 1) {
                    Text(r.title == "{{reply}}" ? (s.query.isEmpty ? "type your reply…" : s.query + "▍") : r.title == "{{password}}" ? (s.query.isEmpty ? "Wi-Fi password…" : String(repeating: "•", count: s.query.count) + "▍") : r.title).font(.custom(r.font ?? UIF, size: r.font == nil ? 13.5 : 14).weight(.medium)).foregroundColor(r.title == "{{reply}}" && s.query.isEmpty ? dim : (tint ?? fg)).lineLimit(1)
                    if !r.sub.isEmpty { Text(r.sub).font(.custom(UIF, size: 11.5)).foregroundColor(dim).lineLimit(1).truncationMode(.tail) }
                    if let b = r.body, !b.isEmpty { Text(b).font(.custom(MONO, size: 12)).foregroundColor(fg.opacity(0.92)).lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true).padding(.top, 6).textSelection(.enabled) }
                }
                Spacer(minLength: 8)
                if !r.hint.isEmpty {
                    if r.hint.count <= 9 && r.hint.contains(where: { "⌥⌘⌃⇧↵".contains($0) }) {
                        HStack(spacing: 3) { ForEach(Array(r.hint.split(separator: " ").flatMap { t in t.allSatisfy { "⌥⌘⌃⇧".contains($0) } ? t.map { String($0) } : [String(t)] }.enumerated()), id: \.offset) { _, k in
                            Text(String(k)).font(.custom(MONO, size: 10).weight(.semibold)).foregroundColor(dim).padding(.horizontal, 4).frame(minWidth: 18, minHeight: 18)
                                .background(RoundedRectangle(cornerRadius: 5, style: .continuous).fill(fg.opacity(0.06)))
                                .overlay(RoundedRectangle(cornerRadius: 5, style: .continuous).stroke(fg.opacity(0.09), lineWidth: 1)) } }
                    } else { Text(r.hint).font(.custom(UIF, size: 11.5)).foregroundColor(dim).lineLimit(1) }
                }
                if let o = r.on { Circle().fill(o ? accent : .clear).overlay(Circle().stroke(o ? accent : dim, lineWidth: 1.2)).frame(width: 8, height: 8) }
                if r.go != nil { Text("›").font(.custom(MONO, size: 13)).foregroundColor(dim) }
            }
            .padding(.horizontal, 8).padding(.vertical, r.sub.isEmpty ? 6 : 5)
            .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(on ? fg.opacity(0.075) : .clear))
            .overlay(RoundedRectangle(cornerRadius: 9, style: .continuous).stroke(on ? fg.opacity(0.07) : .clear, lineWidth: 1))
            .contentShape(Rectangle())
            .animation(.easeOut(duration: 0.12), value: on)
        }
    }
    var grid: some View {
        ScrollViewReader { proxy in
            ScrollView(showsIndicators: false) {
                LazyVGrid(columns: Array(repeating: GridItem(.fixed(246), spacing: 18), count: s.cols), spacing: 20) {
                    ForEach(Array(s.gridItems.enumerated()), id: \.element.id) { i, it in
                        card(i, it).id(i).onTapGesture { s.sel = i; s.applyGrid() }.onAppear { thumbs.want(it.image) }
                    }
                }.padding(6)
            }.onChange(of: s.sel) { _, v in withAnimation(.easeOut(duration: 0.15)) { proxy.scrollTo(v, anchor: .center) } }
        }
    }
    func card(_ i: Int, _ it: Item) -> some View {
        let on = i == s.sel
        return VStack(alignment: .leading, spacing: 9) {
            ZStack {
                Rectangle().fill(dim.opacity(0.18))
                if let im = thumbs.img[it.image] { Image(nsImage: im).resizable().aspectRatio(contentMode: .fill).transition(.opacity) }
            }
            .frame(width: 246, height: 150).clipped()
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(on ? accent : Color.white.opacity(0.06), lineWidth: on ? 3 : 1))
            .shadow(color: on ? accent.opacity(0.35) : .clear, radius: 12)
            HStack(spacing: 6) {
                Text(it.name).font(.custom(MONO, size: 12.5).weight(on ? .bold : .medium)).foregroundColor(on ? fg : dim).lineLimit(1)
                Spacer()
                if it.value == s.current { Circle().fill(accent).frame(width: 7, height: 7) }
            }.padding(.horizontal, 2)
        }
        .scaleEffect(on ? 1.035 : 1).animation(.spring(response: 0.22, dampingFraction: 0.8), value: s.sel)
    }
}

struct CalendarView: View {
    @ObservedObject var s: Shell
    let accent: Color, fg: Color, dim: Color, item: Color
    var body: some View {
        let cal = Calendar.current
        let comps = cal.dateComponents([.year, .month], from: s.month)
        let first = cal.date(from: comps)!
        let days = cal.range(of: .day, in: .month, for: first)!.count
        let lead = (cal.component(.weekday, from: first) + 5) % 7     // monday first
        let today = cal.dateComponents([.year, .month, .day], from: Date())
        let f = DateFormatter(); f.dateFormat = "MMMM yyyy"
        return VStack(spacing: 8) {
            Text(f.string(from: first).lowercased()).font(.custom(MONO, size: 13).weight(.bold)).foregroundColor(fg)
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(38), spacing: 4), count: 7), spacing: 5) {
                ForEach(["mo", "tu", "we", "th", "fr", "sa", "su"], id: \.self) { Text($0).font(.custom(MONO, size: 10).weight(.bold)).foregroundColor(dim) }
                ForEach(0..<(lead + days), id: \.self) { i in
                    if i < lead { Text("") } else {
                        let d = i - lead + 1
                        let isToday = today.year == comps.year && today.month == comps.month && today.day == d
                        Text("\(d)").font(.custom(MONO, size: 12).weight(isToday ? .heavy : .regular)).foregroundColor(isToday ? (s.pal["BG"] ?? .black) : fg)
                            .frame(width: 34, height: 28).background(RoundedRectangle(cornerRadius: 7).fill(isToday ? accent : .clear))
                    }
                }
            }
            Text(Date().formatted(.dateTime.weekday(.wide).day().month(.wide).hour().minute()).lowercased()).font(.custom(MONO, size: 10.5)).foregroundColor(dim).padding(.top, 4)
        }.padding(.horizontal, 8).padding(.bottom, 6)
    }
}

struct MusicView: View {
    @ObservedObject var s: Shell
    let accent: Color, fg: Color, dim: Color, item: Color
    func t(_ x: Double) -> String { let v = max(0, Int(x)); return String(format: "%02d:%02d", v / 60, v % 60) }
    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !s.np.playing && s.shown)) { tl in
            let now = tl.date.timeIntervalSinceReferenceDate
            let pos = min(s.np.dur > 0 ? s.np.dur : 1e9, s.np.pos + (s.np.playing ? tl.date.timeIntervalSince(s.np.at) : 0))
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top, spacing: 14) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 8).fill(Color.black)
                        if let a = s.np.art { Image(nsImage: a).resizable().aspectRatio(contentMode: .fit).frame(maxWidth: .infinity, maxHeight: .infinity) }
                        else { Text("󰎆").font(.custom(ICONF, size: 40)).fixedSize().foregroundColor(accent.opacity(0.7)) }
                        VStack(spacing: 2) { ForEach(0..<40, id: \.self) { _ in Rectangle().fill(Color.black.opacity(0.22)).frame(height: 1); Spacer(minLength: 0) } }   // scanlines
                        accent.opacity(0.08)
                    }
                    .frame(width: 112, height: 112).clipShape(RoundedRectangle(cornerRadius: 8))
                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(accent.opacity(0.5), lineWidth: 1))
                    .rotation3DEffect(.degrees(s.np.playing ? sin(now * 0.8) * 3 : 0), axis: (x: 0, y: 1, z: 0))
                    VStack(alignment: .leading, spacing: 6) {
                        Text(s.np.playing ? "▶ NOW PLAYING" : s.np.title.isEmpty ? "◼ NOTHING PLAYING" : "❚❚ PAUSED")
                            .font(.custom("Doto", size: 12).weight(.black)).foregroundColor(accent).shadow(color: accent.opacity(0.6), radius: 4)
                        // marquee title on a little VFD screen
                        GeometryReader { g in
                            let txt = s.np.title.isEmpty ? "— — —" : s.np.title.uppercased()
                            let w = CGFloat(txt.count) * 13.5
                            let off = w > g.size.width ? CGFloat((now * 38).truncatingRemainder(dividingBy: Double(w + 60))) : 0
                            HStack(spacing: 60) { Text(txt); if w > g.size.width { Text(txt) } }
                                .font(.custom("Doto", size: 22).weight(.black)).foregroundColor(accent).shadow(color: accent.opacity(0.75), radius: 6)
                                .fixedSize().offset(x: -off)
                        }.frame(height: 30).clipped()
                        .padding(.horizontal, 8).padding(.vertical, 4)
                        .background(RoundedRectangle(cornerRadius: 6).fill(Color.black.opacity(0.65)))
                        Text([s.np.artist, s.np.album].filter { !$0.isEmpty }.joined(separator: " · ").lowercased()).font(.custom(MONO, size: 11.5)).foregroundColor(fg.opacity(0.85)).lineLimit(1)
                        // spectrum
                        HStack(alignment: .bottom, spacing: 3) {
                            ForEach(0..<26, id: \.self) { i in
                                let live = s.bands.count >= 48 ? Double(s.bands[min(47, i * 48 / 26)]) : -1
                                let h = live >= 0 ? 3 + 21 * live : s.np.playing ? 3 + 20 * abs(sin(now * (2.1 + Double(i % 5) * 0.37) + Double(i) * 0.9)) * (0.55 + 0.45 * abs(sin(now * 0.7 + Double(i)))) : 3
                                RoundedRectangle(cornerRadius: 1).fill(LinearGradient(colors: [accent, accent.opacity(0.35)], startPoint: .top, endPoint: .bottom)).frame(width: 7, height: h)
                            }
                        }.frame(height: 24, alignment: .bottom)
                    }
                }
                // block progress + time
                HStack(spacing: 8) {
                    Text(t(pos)).font(.custom("Doto", size: 13).weight(.black)).foregroundColor(accent)
                    HStack(spacing: 2) {
                        let n = 34, f = s.np.dur > 0 ? Int(Double(n) * pos / s.np.dur) : 0
                        ForEach(0..<n, id: \.self) { i in RoundedRectangle(cornerRadius: 1).fill(i < f ? accent : dim.opacity(0.3)).frame(width: 7, height: 9) }
                    }
                    Text(t(s.np.dur)).font(.custom("Doto", size: 13).weight(.black)).foregroundColor(dim)
                }
                // controls
                HStack(spacing: 10) {
                    ForEach([("󰒮", "previous-track"), (s.np.playing ? "󰏤" : "󰐊", "toggle-play-pause"), ("󰒭", "next-track")], id: \.1) { ic, c in
                        Glyph(g: ic, c: c == "toggle-play-pause" ? (s.pal["BG"] ?? .black) : fg, size: 16)
                            .frame(width: c == "toggle-play-pause" ? 64 : 48, height: 34)
                            .background(RoundedRectangle(cornerRadius: 8).fill(c == "toggle-play-pause" ? accent : item))
                            .overlay(RoundedRectangle(cornerRadius: 8).stroke(fg.opacity(0.10), lineWidth: 1))
                            .onTapGesture { s.media(c) }
                    }
                    Spacer()
                    if !s.np.app.isEmpty { Text(s.np.app.lowercased()).font(.custom(MONO, size: 10)).foregroundColor(dim) }
                }
                if !s.elsewhere.isEmpty {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("ON YOUR DEVICES").font(.custom(MONO, size: 9.5).weight(.bold)).tracking(1.2).foregroundColor(dim)
                        ForEach(s.elsewhere.prefix(2)) { e in
                            HStack(spacing: 8) { Text(e.playing ? "▶" : "❚❚").font(.custom(MONO, size: 9)).foregroundColor(accent)
                                Text(e.title).font(.custom(MONO, size: 11)).foregroundColor(fg).lineLimit(1)
                                Spacer(); Text(e.device.lowercased()).font(.custom(MONO, size: 10)).foregroundColor(dim).lineLimit(1) }
                        }
                    }
                }
            }.padding(.horizontal, 8).padding(.bottom, 4)
        }
    }
}

struct ToastItem: Identifiable { let id = UUID(); let icon: String; let title: String; let body: String; var key: String? = nil }
final class Toaster: ObservableObject { @Published var items: [ToastItem] = []; @Published var pal = palette(); var tap: ((ToastItem) -> Void)? }
struct ToastView: View {
    @ObservedObject var t: Toaster
    var body: some View {
        let accent = t.pal["ACCENT"] ?? .green, fg = t.pal["FG"] ?? .white, dim = t.pal["DIM"] ?? .gray, bgc = t.pal["BG"] ?? .black
        VStack(alignment: .trailing, spacing: 8) {
            ForEach(t.items) { it in
                HStack(spacing: 12) {
                    Glyph(g: it.icon, c: accent, size: 16).frame(width: 26)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(it.title).font(.custom(MONO, size: 12.5).weight(.bold)).foregroundColor(fg).lineLimit(1)
                        if !it.body.isEmpty { Text(it.body).font(.custom(MONO, size: 11)).foregroundColor(dim).lineLimit(2) }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 14).padding(.vertical, 11).frame(width: 320)
                .background(ZStack { Blur(); bgc.opacity(0.8) })
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(accent.opacity(0.35), lineWidth: 1))
                .transition(.move(edge: .trailing).combined(with: .opacity))
                .contentShape(Rectangle()).onTapGesture { t.tap?(it) }
            }
            Spacer(minLength: 0)
        }.frame(width: 340, height: 420, alignment: .topTrailing)
        .animation(.spring(response: 0.32, dampingFraction: 0.82), value: t.items.map { $0.id })
    }
}
final class OSD: ObservableObject { @Published var icon = "󰕾"; @Published var v: Double = 0.5; @Published var shown = false; @Published var pal = palette() }
struct OSDView: View {
    @ObservedObject var o: OSD
    var body: some View {
        let accent = o.pal["ACCENT"] ?? .green, dim = o.pal["DIM"] ?? .gray, bgc = o.pal["BG"] ?? .black
        HStack(spacing: 12) {
            Text(o.icon).font(.custom(ICONF, size: 16)).foregroundColor(accent).fixedSize().frame(width: 22)
            GeometryReader { g in ZStack(alignment: .leading) {
                Capsule().fill(dim.opacity(0.3))
                Capsule().fill(accent).frame(width: max(6, g.size.width * o.v)) }.frame(height: 6).frame(maxHeight: .infinity) }
            Text("\(Int(o.v * 100))").font(.custom(MONO, size: 11.5).weight(.bold)).foregroundColor(dim).frame(width: 28, alignment: .trailing)
        }
        .padding(.horizontal, 16).frame(width: 260, height: 40)
        .background(ZStack { Blur(); bgc.opacity(0.8) }).clipShape(Capsule()).overlay(Capsule().stroke(accent.opacity(0.3), lineWidth: 1))
        .scaleEffect(o.shown ? 1 : 0.85).opacity(o.shown ? 1 : 0).animation(.spring(response: 0.25, dampingFraction: 0.8), value: o.shown)
        .animation(.easeOut(duration: 0.12), value: o.v)
        .frame(width: 280, height: 56)
    }
}
func makePanel(_ r: NSRect, _ v: NSView) -> NSPanel {
    let p = NSPanel(contentRect: r, styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
    p.isOpaque = false; p.backgroundColor = .clear; p.level = .statusBar; p.hasShadow = false; p.ignoresMouseEvents = true; p.becomesKeyOnlyIfNeeded = true
    p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary]; p.contentView = v; return p
}

// ───────── window + app ─────────
final class KeyWindow: NSWindow {
    var shell: Shell?
    override var canBecomeKey: Bool { true }; override var canBecomeMain: Bool { true }
    override func keyDown(with e: NSEvent) { if !(shell?.key(e) ?? false) { super.keyDown(with: e) } }
}

final class App: NSObject, NSApplicationDelegate {
    let shell = Shell()
    var win: KeyWindow!
    var hosting: NSHostingView<ShellView>!
    var visibleMode = ""
    var prevApp: NSRunningApplication?
    let toaster = Toaster(); var toastWin: NSPanel!
    let osd = OSD(); var osdWin: NSPanel!; var osdHide: DispatchWorkItem?
    let started = Date(); var btNote: IOBluetoothUserNotification?
    var watched = Set<AudioObjectID>(); var lastOut: AudioObjectID = 0
    var pbCount = NSPasteboard.general.changeCount
    var serverUp: Bool? = nil; var downCount = 0; var lastUp = -1; var warned: [String: Date] = [:]; var media: Process?; var mediaDebounce: DispatchWorkItem?
    func toast(_ icon: String, _ title: String, _ body: String = "", src: String = "mac", store: Bool = false, open key: String? = nil) {
        if store { NOTES.insert(Note(icon: icon, title: title, body: body, at: Date(), src: src), at: 0); if NOTES.count > 120 { NOTES.removeLast() } }
        if (store || key != nil) && !(win?.isVisible == true && shell.mode == "notifications") { UNREAD += 1; setBell() }
        if DND { return }
        toaster.pal = palette(); let it = ToastItem(icon: icon, title: title, body: body, key: key)
        toastWin.orderFrontRegardless(); toaster.items.append(it); if toaster.items.count > 4 { toaster.items.removeFirst() }
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.4) { self.toaster.items.removeAll { $0.id == it.id }
            if self.toaster.items.isEmpty { DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { if self.toaster.items.isEmpty { self.toastWin.orderOut(nil) } } } }
    }
    var tap: CFMachPort?
    // volume / mute / brightness keys: handled here and swallowed, so macOS never shows its own sliders
    func installKeyTap() {
        let cb: CGEventTapCallBack = { _, type, event, refcon in
            guard let r = refcon else { return Unmanaged.passUnretained(event) }
            let app = Unmanaged<App>.fromOpaque(r).takeUnretainedValue()
            if type == .tapDisabledByTimeout || type == .tapDisabledByUserInput { if let t = app.tap { CGEvent.tapEnable(tap: t, enable: true) }; return Unmanaged.passUnretained(event) }
            guard type.rawValue == 14, let ns = NSEvent(cgEvent: event), ns.subtype.rawValue == 8 else { return Unmanaged.passUnretained(event) }
            let key = (ns.data1 & 0xFFFF0000) >> 16, down = ((ns.data1 & 0xFF00) >> 8) == 0xA
            if let h = FileHandle(forWritingAtPath: "/tmp/jt-keys.log") { h.seekToEndOfFile(); h.write("key \(key) down \(down)\n".data(using: .utf8)!); try? h.close() }
            guard [0, 1, 2, 3, 7].contains(key) else { return Unmanaged.passUnretained(event) }
            let fine = ns.modifierFlags.contains(.shift) && ns.modifierFlags.contains(.option)
            if down { DispatchQueue.main.async { app.mediaKey(key, fine: fine) } }
            return nil
        }
        tap = CGEvent.tapCreate(tap: .cgSessionEventTap, place: .headInsertEventTap, options: .defaultTap, eventsOfInterest: CGEventMask(1 << 14), callback: cb, userInfo: Unmanaged.passUnretained(self).toOpaque())
        FileManager.default.createFile(atPath: "/tmp/jt-keys.log", contents: "tap \(tap == nil ? "waiting (no accessibility)" : "ok") trusted=\(AXIsProcessTrusted())\n".data(using: .utf8))
        guard let t = tap else { DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self] in self?.installKeyTap() }; return }   // waits for Accessibility
        CFRunLoopAddSource(CFRunLoopGetMain(), CFMachPortCreateRunLoopSource(nil, t, 0), .commonModes); CGEvent.tapEnable(tap: t, enable: true)
    }
    func mediaKey(_ k: Int, fine: Bool) {
        let step: Float = fine ? 1.0 / 64 : 1.0 / 16
        switch k {
        case 0, 1:
            let d = defaultOut(); if outMuted(d) { setMute(d, false) }
            setVolume(d, max(0, min(1, outVolume(d) + (k == 0 ? step : -step)))); showOSD()
        case 7: let d = defaultOut(); setMute(d, !outMuted(d)); showOSD()
        case 2, 3:
            if let b0 = brightness() { let b = max(0, min(1, b0 + (k == 2 ? step : -step))); setBrightness(b)
                showOSD(icon: b < 0.34 ? "󰃞" : b < 0.67 ? "󰃟" : "󰃠", value: Double(b)) }
        default: break
        }
    }
    func showOSD(icon: String? = nil, value: Double? = nil) {
        let d = defaultOut(); osd.pal = palette(); osd.icon = icon ?? audioIcon(d); osd.v = value ?? Double(outMuted(d) ? 0 : outVolume(d))
        osdWin.orderFrontRegardless(); osd.shown = true; osdHide?.cancel()
        let w = DispatchWorkItem { self.osd.shown = false; DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { if !self.osd.shown { self.osdWin.orderOut(nil) } } }
        osdHide = w; DispatchQueue.main.asyncAfter(deadline: .now() + 1.3, execute: w)
    }
    func audioChanged(device: Bool) {
        let d = defaultOut(); let ic = audioIcon(d)
        try? ic.write(toFile: J + "/state/audio_icon", atomically: true, encoding: .utf8)
        bg("sketchybar --set volume icon='\(ic)'")
        if win != nil && win.isVisible && shell.mode == "sound" { shell.volume = Double(outVolume(d) * 100); if device { shell.load() } }
        if device { if Date().timeIntervalSince(started) > 4 && d != lastOut { toast(ic, devName(d), "sound output") }; lastOut = d; watch(d) }
        else if Date().timeIntervalSince(started) > 3 && !(win != nil && win.isVisible && shell.mode == "sound") { showOSD() }
    }
    func listen(_ id: AudioObjectID, _ sel: AudioObjectPropertySelector, _ scope: AudioObjectPropertyScope, _ f: @escaping () -> Void) {
        var a = AudioObjectPropertyAddress(mSelector: sel, mScope: scope, mElement: kAudioObjectPropertyElementMain)
        AudioObjectAddPropertyListenerBlock(id, &a, DispatchQueue.main) { _, _ in f() }
    }
    func watch(_ d: AudioObjectID) {
        guard d != 0, !watched.contains(d) else { return }; watched.insert(d)
        listen(d, kAudioHardwareServiceDeviceProperty_VirtualMainVolume, kAudioDevicePropertyScopeOutput) { [weak self] in if defaultOut() == d { self?.audioChanged(device: false) } }
        listen(d, kAudioDevicePropertyMute, kAudioDevicePropertyScopeOutput) { [weak self] in if defaultOut() == d { self?.audioChanged(device: false) } }
    }
    @objc func btConn(_ n: IOBluetoothUserNotification, device d: IOBluetoothDevice) {
        d.register(forDisconnectNotification: self, selector: #selector(btDisc(_:device:))); btEvent(d.name ?? "device", true, d.deviceClassMajor == 0x04)
    }
    @objc func btDisc(_ n: IOBluetoothUserNotification, device d: IOBluetoothDevice) { n.unregister(); btEvent(d.name ?? "device", false, d.deviceClassMajor == 0x04) }
    var btLast: [String: Date] = [:]
    func btEvent(_ name: String, _ on: Bool, _ audio: Bool) {
        bg("sketchybar --trigger bt_change")
        if win != nil && win.isVisible && ["bluetooth", "phone", "sound"].contains(shell.mode) { shell.load() }
        guard Date().timeIntervalSince(started) > 4 else { return }
        // only headphones/speakers pop up, and a device that keeps reconnecting stays quiet for 10 min
        let ap0 = name.lowercased().contains("airpods")
        guard audio || ap0 else { return }
        if let l = btLast[name], Date().timeIntervalSince(l) < 600 { btLast[name] = Date(); return }
        btLast[name] = Date()
        let ap = name.lowercased().contains("airpods")
        toast(on ? (ap ? "󱡏" : "󰂱") : "󰂲", name, on ? "connected" : "disconnected")
        if on && ap { for (i, t) in [2.5, 7.0].enumerated() { DispatchQueue.main.asyncAfter(deadline: .now() + t) {
            bg("sketchybar --trigger bt_change")
            if self.win.isVisible && ["bluetooth", "phone"].contains(self.shell.mode) { self.shell.load() }
            if i == 0 { DispatchQueue.global().async { if let b = airpodsLocal() { DispatchQueue.main.async { self.toast("󱡏", name, "L \(b.0)%   R \(b.1)%   case \(b.2)%") } } } } } } }
    }
    func startMedia() {
        let p = Process(); p.executableURL = URL(fileURLWithPath: "/opt/homebrew/bin/media-control"); p.arguments = ["stream"]
        let pipe = Pipe(); p.standardOutput = pipe; p.standardError = FileHandle.nullDevice
        pipe.fileHandleForReading.readabilityHandler = { [weak self] h in
            guard !h.availableData.isEmpty, let self = self else { return }
            DispatchQueue.main.async {
                self.mediaDebounce?.cancel()
                let w = DispatchWorkItem { bg("sketchybar --trigger media_change"); Pods.mediaChanged(); if self.win.isVisible && self.shell.mode == "music" { self.shell.loadNP() } }
                self.mediaDebounce = w; DispatchQueue.main.asyncAfter(deadline: .now() + 0.25, execute: w) }
        }
        p.terminationHandler = { [weak self] _ in DispatchQueue.main.asyncAfter(deadline: .now() + 5) { self?.startMedia() } }
        try? p.run(); media = p
    }
    func tick() {   // clipboard + live panels
        let pb = NSPasteboard.general
        if pb.changeCount != pbCount { pbCount = pb.changeCount
            let types = pb.types ?? []
            let secret = types.contains(NSPasteboard.PasteboardType("org.nspasteboard.ConcealedType")) || types.contains(NSPasteboard.PasteboardType("org.nspasteboard.TransientType"))
            if !secret, let s = pb.string(forType: .string), !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, s.count < 20000 {
                CLIPS.removeAll { $0.text == s }; CLIPS.insert(Clip(text: s, at: Date()), at: 0); if CLIPS.count > 80 { CLIPS.removeLast() } } }
    }
    func hubLoop() {
        Thread.detachNewThread { [weak self] in
            let hello = "{\"id\":\"\(HUBID)\",\"name\":\"a@ notifications\",\"kind\":\"panel\",\"caps\":[\"notify\"]}"
            _ = sh("curl -s -m 8 -X POST https://yt.adi.arpa/hub/hello -H 'Content-Type: application/json' -d \(q(hello))")
            while true {
                let r = sh("curl -s -m 35 -w '\\n%{http_code}' 'https://yt.adi.arpa/hub/poll?id=\(HUBID)&wait=25'")
                let code = r.split(separator: "\n").last.map(String.init) ?? ""
                if code == "404" { _ = sh("curl -s -m 8 -X POST https://yt.adi.arpa/hub/hello -H 'Content-Type: application/json' -d \(q(hello))"); continue }
                guard code == "200", let j = json(String(r.dropLast(code.count))) as? [String: Any] else { Thread.sleep(forTimeInterval: 5); continue }
                for m in (j["msgs"] as? [[String: Any]]) ?? [] { DispatchQueue.main.async { self?.hubMsg(m) } }
            }
        }
    }
    func hubMsg(_ m: [String: Any]) {
        let type = m["type"] as? String ?? ""
        if type == "notify", let key = m["key"] as? String {
            let n = PNote(key: key, app: m["app"] as? String ?? "phone", title: m["title"] as? String ?? "", text: m["text"] as? String ?? "",
                          actions: m["actions"] as? [String] ?? [], reply: m["reply"] as? Int ?? -1, from: m["from"] as? String ?? "", at: Date())
            let changed = PHONE.first { $0.key == key }.map { $0.text != n.text || $0.title != n.title } ?? true
            PHONE.removeAll { $0.key == key }; PHONE.insert(n, at: 0); if PHONE.count > 60 { PHONE.removeLast() }
            if changed, let code = otpCode(n.title + " " + n.text) {
                NSPasteboard.general.clearContents(); NSPasteboard.general.setString(code, forType: .string); let cc = NSPasteboard.general.changeCount
                toast("󰌾", "Code \(code) copied", "from " + n.app.lowercased() + " · paste with ⌘V", open: key)
                DispatchQueue.main.asyncAfter(deadline: .now() + 120) { if NSPasteboard.general.changeCount == cc { NSPasteboard.general.clearContents() } }   // don't leave codes lying around
            } else if changed { toast(appIcon(n.app), (n.title.isEmpty ? n.app : n.title), (n.app.lowercased() == n.title.lowercased() ? "" : n.app.lowercased() + "  ·  ") + n.text, open: key) }
            if win.isVisible && shell.mode == "notifications" { shell.load() }
        } else if type == "drop-offer" {
            Drop.offer(m); if win.isVisible && shell.mode == "notifications" { shell.load() }
        } else if type == "drop-done" {
            Drop.done(m); if win.isVisible && shell.mode == "notifications" { shell.load() }
        } else if type == "log", let t = m["text"] as? String {   // the phone reporting what it did (AirPods hand-off), for debugging
            bg("echo \(shq(ISO8601DateFormatter().string(from: Date()) + " " + t)) >> \(shq(J + "/state/phone.log"))")
        } else if type == "call" {
            CallFlow.update(m)
        } else if type == "ctl", let c = m["cmd"] as? String, c == "pods-release" {
            // don't give them away while you're actively listening on the Mac
            DispatchQueue.global().async {
                let idle = CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: CGEventType(rawValue: ~0)!)
                if Pods.on && !(Pods.playingNow() && Pods.audioRunning() && idle < 15) { Pods.release() }
            }
        } else if type == "notify-gone", let key = m["key"] as? String {
            CallFlow.ended(key)
            PHONE.removeAll { $0.key == key }; if win.isVisible && shell.mode == "notifications" { shell.load() }
        } else if type == "notify" {
            toast("󰂚", m["title"] as? String ?? "notification", m["body"] as? String ?? (m["text"] as? String ?? ""), src: "jellstrip", store: true)
        }
    }
    func warnOnce(_ k: String, every: Double, _ icon: String, _ t: String, _ b: String) {
        if let w = warned[k], Date().timeIntervalSince(w) < every { return }; warned[k] = Date(); toast(icon, t, b, src: "jellstrip", store: true)
    }
    func checkHealth() {
        DispatchQueue.global().async {
            guard let j = json(sh("curl -s -m 5 https://yt.adi.arpa/hub/server")) as? [String: Any] else { return }
            let up = (j["docker"] as? [String: Int])?["up"] ?? 0, temp = j["temp"] as? Int ?? 0
            var stopped = ""
            if self.lastUp >= 0 && up < self.lastUp { stopped = sh("\(Providers.SSH) \"pct exec 101 -- docker ps -a --filter status=exited --filter status=dead --format '{{.Names}}'\"").split(separator: "\n").prefix(4).joined(separator: ", ") }
            let full = (j["disks"] as? [[String: Any]] ?? []).filter { ($0["used"] as? Double ?? 0) / max(1, $0["size"] as? Double ?? 1) > 0.9 }.map { $0["name"] as? String ?? "" }
            let bk = json(sh("\(Providers.SSH) cat /srv/backup/status.json 2>/dev/null")) as? [String: Any]
            DispatchQueue.main.async {
                if !stopped.isEmpty { self.toast("󰡨", "App stopped on the server", stopped, src: "jellstrip", store: true) }
                self.lastUp = up
                if !full.isEmpty { self.warnOnce("disk", every: 86400, "󰋊", "Server disk almost full", full.joined(separator: ", ") + " over 90%") }
                if temp >= 85 { self.warnOnce("temp", every: 1800, "󰔏", "Server running hot", "\(temp)°C") }
                if let b = bk, (b["ok"] as? Bool) == false { self.warnOnce("backup\(b["at"] as? Double ?? 0)", every: 1e9, "󰀦", "Backup failed", b["msg"] as? String ?? "") }
            }
        }
    }
    func checkServer() {
        DispatchQueue.global().async {
            let up = sh("curl -sk -o /dev/null -m 6 -w '%{http_code}' https://yt.adi.arpa/") == "200"
            let viaHome = sh("/Applications/Tailscale.app/Contents/MacOS/Tailscale status --json | jq -r '.ExitNodeStatus.Online // false'") == "true" || !sh("/Applications/Tailscale.app/Contents/MacOS/Tailscale status --json | jq -r '.ExitNodeStatus.ID // empty'").isEmpty
            DispatchQueue.main.async {
                self.downCount = up ? 0 : self.downCount + 1
                // home is down while all traffic goes through it → fall back to normal internet so you're never stuck offline
                if self.downCount >= 2 && viaHome { bg("/Applications/Tailscale.app/Contents/MacOS/Tailscale set --exit-node= ; sketchybar --trigger system_woke")
                    self.toast("󰒃", "Home is unreachable", "switched to direct internet; turn 'via home' back on later (⌥⌃H)", src: "jellstrip", store: true) }
                if self.serverUp != nil && self.serverUp != up { self.toast(up ? "󰒋" : "󰒎", up ? "JellsTrip is back" : "JellsTrip unreachable", up ? "server answering again" : "can't reach yt.adi.arpa", src: "jellstrip", store: true) }
                if self.serverUp != up { bg(up ? "sketchybar --set srv drawing=off" : "sketchybar --set srv drawing=on") }
                self.serverUp = up }
        }
    }
    func applicationDidFinishLaunching(_ n: Notification) {
        SHELL = shell; LOC = Loc(); DispatchQueue.global().async { indexApps() }
        DispatchQueue.global().async { renderIcons(); bg("sketchybar --update"); setBell() }
        PROX.start()
        Timer.scheduledTimer(withTimeInterval: 600, repeats: true) { _ in DispatchQueue.global().async { indexApps() } }
        let scr = NSScreen.main!.frame
        toastWin = makePanel(NSRect(x: scr.maxX - 350, y: scr.maxY - 46 - 420, width: 340, height: 420), NSHostingView(rootView: ToastView(t: toaster)))
        osdWin = makePanel(NSRect(x: scr.midX - 140, y: scr.minY + 70, width: 280, height: 56), NSHostingView(rootView: OSDView(o: osd)))
        var da = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        AudioObjectAddPropertyListenerBlock(AudioObjectID(kAudioObjectSystemObject), &da, DispatchQueue.main) { [weak self] _, _ in self?.audioChanged(device: true) }
        lastOut = defaultOut(); watch(lastOut); audioChanged(device: false)
        btNote = IOBluetoothDevice.register(forConnectNotifications: self, selector: #selector(btConn(_:device:)))
        startMedia()
        installKeyTap()
        Timer.scheduledTimer(withTimeInterval: 0.6, repeats: true) { [weak self] _ in self?.tick() }
        Timer.scheduledTimer(withTimeInterval: 2.5, repeats: true) { [weak self] _ in
            guard let self = self, self.win.isVisible, ["sound", "bluetooth", "phone", "power", "clipboard", "notifications"].contains(self.shell.mode) else { return }; self.shell.load() }
        Timer.scheduledTimer(withTimeInterval: 30, repeats: true) { [weak self] _ in self?.checkServer() }; checkServer()
        Timer.scheduledTimer(withTimeInterval: 120, repeats: true) { [weak self] _ in self?.checkHealth() }; checkHealth()
        SPECTRUM.onBands = { [weak self] b in DispatchQueue.main.async { if self?.shell.mode == "music" { self?.shell.bands = b } } }
        Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            let m = (try? FileManager.default.attributesOfItem(atPath: "/tmp/jt-spectrum.want")[.modificationDate] as? Date) ?? .distantPast
            let want = Date().timeIntervalSince(m) < 3 || (self.win.isVisible && self.shell.mode == "music")
            SPECTRUM.q.async { if want { SPECTRUM.start() } else { SPECTRUM.stop() } }
            if !want && !self.shell.bands.isEmpty { self.shell.bands = [] } }
        Timer.scheduledTimer(withTimeInterval: 20, repeats: true) { _ in DispatchQueue.global().async { Providers.pullHub() } }
        DispatchQueue.global().async { Providers.pullHub() }
        hubLoop()
        toaster.tap = { [weak self] it in guard let self = self else { return }
            self.toaster.items.removeAll { $0.id == it.id }
            if let k = it.key { self.show("notifications"); DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { self.shell.path = ["n:" + k]; self.shell.secs = Providers.quick("notifications", "n:" + k, self.shell); self.shell.sel = 0; self.shell.onLoad?() } }
            else { self.show("notifications") } }
        toastWin.ignoresMouseEvents = false
        win = KeyWindow(contentRect: NSRect(x: 0, y: 0, width: 420, height: 400), styleMask: [.borderless], backing: .buffered, defer: false)
        win.isOpaque = false; win.backgroundColor = .clear; win.level = .popUpMenu; win.hasShadow = false; win.shell = shell
        win.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .transient]
        hosting = NSHostingView(rootView: ShellView(s: shell, thumbs: shell.thumbs)); hosting.sizingOptions = []; win.contentView = hosting
        shell.close = { [weak self] in self?.hide() }
        NotificationCenter.default.addObserver(forName: NSWindow.didResignKeyNotification, object: win, queue: .main) { [weak self] _ in self?.hide() }
        NSAppleEventManager.shared().setEventHandler(self, andSelector: #selector(url(_:_:)), forEventClass: AEEventClass(kInternetEventClass), andEventID: AEEventID(kAEGetURL))
        let a = CommandLine.arguments.dropFirst().first { !$0.hasPrefix("-") }
        if let a = a { show(a) }
        // follow theme changes live
        DistributedNotificationCenter.default().addObserver(forName: Notification.Name("jellstrip.theme"), object: nil, queue: .main) { [weak self] _ in self?.shell.pal = palette() }
    }
    @objc func url(_ e: NSAppleEventDescriptor, _ r: NSAppleEventDescriptor) {
        guard let s = e.paramDescriptor(forKeyword: keyDirectObject)?.stringValue, let u = URL(string: s) else { return }
        if u.host == "pods" { if u.path.contains("phone") { Pods.toPhone() } else { Pods.take() }; return }
        if u.host == "drop" { let a = u.path.trimmingCharacters(in: CharacterSet(charactersIn: "/")); if a == "link" { Drop.link(Drop.finderSelection()) } else { Drop.qr() }; return }
        if u.host == "call" { CallFlow.act(u.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))); return }
        if u.host == "snap" {   // jtshell://snap/<mode> → picture of a@'s own window (for checking the design), no screen permission needed
            let m = u.path.trimmingCharacters(in: CharacterSet(charactersIn: "/")); if win.isVisible { win.orderOut(nil); visibleMode = "" }; show(m.isEmpty ? "menu" : m)
            if let qq = URLComponents(url: u, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "q" })?.value { DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { self.shell.query = qq } }
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.8) {
                v0: do { self.win.contentView?.needsDisplay = true; self.win.contentView?.layoutSubtreeIfNeeded(); self.win.displayIfNeeded() }
                guard let v = self.win.contentView, let rep = v.bitmapImageRepForCachingDisplay(in: v.bounds) else { return }
                v.cacheDisplay(in: v.bounds, to: rep)
                try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: HOME + "/Desktop/octo-src/claude-relay/iconcheck/snap-" + (m.isEmpty ? "menu" : m.replacingOccurrences(of: "/", with: "-")) + ".png"))
                self.hide()
            }
            return
        }
        if u.host == "icons" { DispatchQueue.global().async { renderIcons(); BTIMG = { let i = NSImage(contentsOfFile: J + "/icons/bt-fg.png"); i?.isTemplate = true; return i }(); DispatchQueue.main.asyncAfter(deadline: .now() + 3) { setBell() } }; return }
        if u.host == "notify" { let q = URLComponents(url: u, resolvingAgainstBaseURL: false)?.queryItems ?? []
            let v = { (k: String) in q.first { $0.name == k }?.value ?? "" }; toast(v("i").isEmpty ? "󰂚" : v("i"), v("t"), v("b")); return }
        let m = ((u.host ?? "") + u.path).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        show(m.isEmpty ? "menu" : m)
    }
    func frame(for m: String) -> NSRect {
        let scr = NSScreen.main!.frame, top = scr.maxY - 46
        var hh: CGFloat = 96    // search bar + footer
        for (i, sec) in shell.secs.enumerated() { if !sec.title.isEmpty { hh += 31 } else if i > 0 { hh += 13 }; for r in sec.rows { hh += r.icon == "slider" ? 39 : (r.body != nil ? 120 : (r.sub.isEmpty ? 39 : 45)) } }
        if shell.secs.allSatisfy({ $0.rows.isEmpty }) { hh = 120 }
        switch m {
        case "theme", "background": return NSRect(x: scr.midX - 555, y: scr.midY - 330, width: 1110, height: 680)
        case "music": let h: CGFloat = shell.contentH > 100 ? ceil(shell.contentH) : 268 + (shell.elsewhere.isEmpty ? 0 : CGFloat(30 + 22 * min(2, shell.elsewhere.count))); return NSRect(x: scr.midX - 114 - 470, y: top - h, width: 470, height: h)
        case "srv": return NSRect(x: scr.maxX - 470, y: scr.minY + 10, width: 460, height: scr.height - 56)
        case "fonts": return NSRect(x: scr.midX - 260, y: scr.maxY - 120 - 520, width: 520, height: 520)
        case "notifications": return NSRect(x: scr.maxX - 410, y: scr.minY + 10, width: 400, height: scr.height - 56)
        case "calendar": return NSRect(x: scr.maxX - 370, y: top - 314, width: 360, height: 314)
        case "sound", "bluetooth", "network", "phone", "power":
            let h = min(700, hh); return NSRect(x: scr.maxX - 430, y: top - h, width: 420, height: h)
        default:
            if m == "menu" { let w: CGFloat = 760, h: CGFloat = 560; return NSRect(x: scr.midX - w / 2, y: scr.midY - h / 2 + scr.height * 0.04, width: w, height: h) }
            let h: CGFloat = m == "keys" || m == "clipboard" ? 560 : min(600, hh); return NSRect(x: scr.midX - 260, y: scr.midY - h / 2 + scr.height * 0.04, width: 520, height: h)
        }
    }
    func show(_ m: String) {
        if win.isVisible && visibleMode == m { hide(); return }
        if m == "airpods" { bg("jt-airpods"); return }
        if m == "notifications" { UNREAD = 0; setBell(); DispatchQueue.global().async { Providers.pullHub(); DispatchQueue.main.async { if self.shell.mode == "notifications" { self.shell.load() } } } }
        visibleMode = m
        shell.open(m)
        let base = m.hasPrefix("menu/") ? "menu" : m
        win.setFrame(frame(for: base), display: false)
        shell.shown = false
        if let f = NSWorkspace.shared.frontmostApplication, f.processIdentifier != ProcessInfo.processInfo.processIdentifier { prevApp = f }
        if m == "menu" { MenuItems.load(prevApp); _ = Files.recents() }
        NSApp.activate(ignoringOtherApps: true); win.makeKeyAndOrderFront(nil)
        DispatchQueue.main.async { self.shell.shown = true }
        shell.onLoad = { [weak self] in guard let self = self, self.win.isVisible, !self.shell.isGrid, !["keys", "calendar", "notifications", "srv", "fonts", "menu"].contains(self.shell.mode) && !self.shell.searching else { return }
            NSAnimationContext.runAnimationGroup { c in c.duration = 0.16; self.win.animator().setFrame(self.frame(for: self.shell.mode), display: true) } }
    }
    func hide() {
        guard win.isVisible else { return }
        shell.shown = false; visibleMode = ""; shell.closedAt = Date()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
            self.win.orderOut(nil)
            // still in front (Esc, or an action that didn't open another app)? hand focus back to where you were
            if NSApp.isActive, let p = self.prevApp, !p.isTerminated { p.activate() }
        }
    }
}

let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let delegate = App()
app.delegate = delegate
app.run()
