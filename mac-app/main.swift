// JellsTrip for Mac — a menu-bar app on the JellsTrip hub: your devices, what they play, control, and sharing.
import AppKit
import SwiftUI
import UserNotifications
import UniformTypeIdentifiers
import IOKit.ps
import ApplicationServices
import MediaPlayer
import CoreBluetooth
import CoreWLAN
import CoreAudio
import AudioToolbox
import CoreLocation

// MARK: - model
struct DevState: Codable, Equatable { var kind: String?; var id: String?; var title: String?; var author: String?; var t: Double?; var dur: Double?; var playing: Bool?; var app: String? }
struct Bat: Codable, Equatable { var l: Int?; var c: Bool? }
struct Acc: Codable, Equatable { var name: String?; var kind: String?; var l: Int?; var c: Bool? }
struct Device: Codable, Identifiable, Equatable {
    let id: String; let name: String; let kind: String; let caps: [String]?; let online: Bool; let state: DevState?; let bat: Bat?; let acc: [Acc]?; let lan: String?; let torch: Bool?; let hs: String?; let ts: String?
    func can(_ c: String) -> Bool { (caps ?? []).contains(c) }
    var symbol: String { ["tv": "tv", "phone": "iphone", "watch": "applewatch", "car": "car", "speaker": "hifispeaker", "mac": "laptopcomputer", "web": "globe"][kind] ?? "dot.radiowaves.left.and.right" }
}
struct DevicesResp: Codable { let ver: Int; let devices: [Device] }

@MainActor final class Hub: NSObject, ObservableObject, UNUserNotificationCenterDelegate {
    static let shared = Hub()
    @Published var devices: [Device] = []
    @Published var online = false
    @Published var busy: String? = nil
    @Published var notifs: [BannerItem] = []
    var syncedAt = Date.distantPast
    /** ask the phone for everything in its shade (at most every 20 s); arrivals refill the list without popping banners */
    var quietUntil = Date.distantPast
    func syncNotifs() {
        guard Date().timeIntervalSince(syncedAt) > 20, let p = devices.first(where: { $0.kind == "phone" && $0.online }) else { return }
        syncedAt = Date(); quietUntil = Date().addingTimeInterval(4)
        Task { await send(p.id, ["type": "ctl", "cmd": "notifsync"]) }
    }
    @Published var showOthers = false
    @Published var allNotifs = false
    var base = "https://yt.adi.arpa/hub"
    let myId: String = {
        if let s = UserDefaults.standard.string(forKey: "hubId") { return s }
        let s = "mac-" + String(UUID().uuidString.lowercased().replacingOccurrences(of: "-", with: "").prefix(10))
        UserDefaults.standard.set(s, forKey: "hubId"); return s
    }()
    var myIdPublic: String { myId }
    let myName = Host.current().localizedName?.replacingOccurrences(of: "’s", with: "'s") ?? "MacBook"
    private var ver = -1
    var clipCount = 0
    var lastAcc: [[String: Any]] = []
    var lastRemoteClip = ""
    var clipSync: Bool { get { if UserDefaults.standard.object(forKey: "clipSync2") == nil { UserDefaults.standard.set(true, forKey: "clipSync2"); UserDefaults.standard.set(true, forKey: "clipSync") }; return UserDefaults.standard.object(forKey: "clipSync") as? Bool ?? true } set { UserDefaults.standard.set(newValue, forKey: "clipSync"); objectWillChange.send() } }
    func clipTick() {
        let pb = NSPasteboard.general; guard pb.changeCount != clipCount else { return }
        clipCount = pb.changeCount
        guard clipSync, let t = pb.string(forType: .string), !t.isEmpty, t != lastRemoteClip, t.count < 100_000 else { return }
        if Date() < PhoneLink.shared.fromPhoneUntil { lastRemoteClip = t; return }
        // skip what password managers mark as secret
        if pb.types?.contains(NSPasteboard.PasteboardType("org.nspasteboard.ConcealedType")) == true { return }
        for d in others where d.online && d.can("clip") { Task { await send(d.id, ["type": "share", "what": "clip", "text": t]) } }
    }
    var lastNP = ""
    var artTitle = "", artPath = ""
    /** what this Mac plays -> the hub (with its cover art, uploaded once per song) */
    func reportNP(force: Bool = false) async -> Bool {
        var st = await Task.detached { MacControl.nowPlaying() }.value
        if var s = st, (s["img"] as? String ?? "").isEmpty, let title = s["title"] as? String {
            if title != artTitle {
                artTitle = title; artPath = ""
                let jpg = await Task.detached { () -> Data? in
                    let f = NSTemporaryDirectory() + "jt-art.bin"; try? FileManager.default.removeItem(atPath: f)
                    guard MacControl.np("jt_art", out: f).hasPrefix("OK"), let img = NSImage(contentsOfFile: f) else { return nil }
                    let side: CGFloat = 400; let out = NSImage(size: NSSize(width: side, height: side)); out.lockFocus(); img.draw(in: NSRect(x: 0, y: 0, width: side, height: side)); out.unlockFocus()
                    guard let t = out.tiffRepresentation, let r = NSBitmapImageRep(data: t) else { return nil }
                    return r.representation(using: .jpeg, properties: [.compressionFactor: 0.8])
                }.value
                if let jpg, let u = URL(string: base + "/art?id=" + myId) {
                    var rq = URLRequest(url: u); rq.httpMethod = "POST"; rq.setValue("image/jpeg", forHTTPHeaderField: "Content-Type"); rq.httpBody = jpg
                    if let (_, resp) = try? await URLSession.shared.data(for: rq), (resp as? HTTPURLResponse)?.statusCode == 200 {
                        let root = base.hasSuffix("/hub") ? "/hub" : ""; artPath = root + "/art/" + myId + "?v=" + String(abs(title.hashValue) % 1_000_000)
                    }
                }
            }
            if !artPath.isEmpty { s["img"] = artPath; st = s }
        }
        let key = (st.map { "\($0["id"] ?? "")\($0["playing"] ?? "")\(Int(($0["t"] as? Double ?? 0) / 5))" } ?? "") + "\(Int(Date().timeIntervalSince1970 / 50))"   // also a heartbeat, so a paused song doesn't expire
        if force || key != lastNP { lastNP = key; _ = await call("/state", method: "POST", json: ["id": myId, "state": st ?? NSNull()], timeout: 10) }
        return st?["playing"] as? Bool ?? false
    }
    func nowPlayingLoop() async {
        while true {
            let playing = await reportNP()
            try? await Task.sleep(nanoseconds: playing ? 2_000_000_000 : 4_000_000_000)
        }
    }
    var soon: Task<Void, Never>?
    /** report again shortly (apps opened or quit, a switch flipped) */
    func reportSoon(_ after: Double = 1.0) { soon?.cancel(); soon = Task { try? await Task.sleep(nanoseconds: UInt64(after * 1e9)); if !Task.isCancelled { await reportBattery() } } }
    var powerSource: CFRunLoopSource?
    var lastQuick: [String: AnyHashable] = [:]
    func batteryLoop() async {
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in MainActor.assumeIsolated {
            let q = MacState.quick(); let h = Hub.shared
            if !h.lastQuick.isEmpty && q != h.lastQuick { h.reportSoon(0.25) }
            h.lastQuick = q
        } }
        try? "\(AXIsProcessTrusted())".write(toFile: NSTemporaryDirectory() + "jt-ax.txt", atomically: true, encoding: .utf8)
        // plugged in or out: tell the other devices now, not at the next minute
        if powerSource == nil, let src = IOPSNotificationCreateRunLoopSource({ _ in MainActor.assumeIsolated { Task { await Hub.shared.reportBattery() } } }, nil)?.takeRetainedValue() {
            powerSource = src; CFRunLoopAddSource(CFRunLoopGetMain(), src, .defaultMode)
        }
        for n in [NSWorkspace.didLaunchApplicationNotification, NSWorkspace.didTerminateApplicationNotification] {
            NSWorkspace.shared.notificationCenter.addObserver(forName: n, object: nil, queue: .main) { _ in MainActor.assumeIsolated { Hub.shared.reportSoon() } }
        }
        while true { await reportBattery(); try? await Task.sleep(nanoseconds: 60_000_000_000) }
    }
    func reportBattery() async {
        var bat: [String: Any]? = nil
        if let info = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(), let raw = IOPSCopyPowerSourcesList(info)?.takeRetainedValue() {
            let list = raw as [CFTypeRef]
            for ps in list {
                if let d = IOPSGetPowerSourceDescription(info, ps)?.takeUnretainedValue() as? [String: Any], let cur = d[kIOPSCurrentCapacityKey] as? Int, let mx = d[kIOPSMaxCapacityKey] as? Int, mx > 0 {
                    bat = ["l": cur * 100 / mx, "c": ((d[kIOPSIsChargingKey] as? NSNumber)?.boolValue) ?? false]
                }
            }
        }
        guard let bat else { return }
        let (tg, icons) = await Task.detached { (MacState.read(), Dock.pending()) }.value
        var body: [String: Any] = ["id": myId, "bat": bat, "acc": lastAcc, "tg": tg]; if !icons.isEmpty { body["icons"] = icons }
        let r = await call("/status", method: "POST", json: body, timeout: 15)
        let rj = r.1.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
        if (rj?["icons"] as? Int) == 0, !Dock.sent.isEmpty { Dock.sent.removeAll(); await reportBattery() }   // the hub restarted
        let acc = await Task.detached { Hub.headphones() }.value
        if (acc as NSArray) != (lastAcc as NSArray) { lastAcc = acc; _ = await call("/status", method: "POST", json: ["id": myId, "bat": bat, "acc": acc], timeout: 15) }
    }
    /** AirPods and other headphones connected to this Mac, with their battery (what the Bluetooth menu shows) */
    nonisolated static func headphones() -> [[String: Any]] {
        let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/sbin/system_profiler"); p.arguments = ["SPBluetoothDataType", "-json"]
        let pipe = Pipe(); p.standardOutput = pipe; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return [] }
        DispatchQueue.global().asyncAfter(deadline: .now() + 20) { if p.isRunning { p.terminate() } }
        let data = pipe.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
        guard let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any], let top = (j["SPBluetoothDataType"] as? [[String: Any]])?.first,
              let con = top["device_connected"] as? [[String: Any]] else { return [] }
        var out: [[String: Any]] = []
        for entry in con { for (name, v) in entry {
            guard let v = v as? [String: Any] else { continue }
            let pct = { (k: String) -> Int? in (v[k] as? String).flatMap { Int($0.replacingOccurrences(of: "%", with: "").trimmingCharacters(in: .whitespaces)) } }
            let levels = [pct("device_batteryLevelLeft"), pct("device_batteryLevelRight"), pct("device_batteryLevelMain"), pct("device_batteryLevel")].compactMap { $0 }
            let minor = ((v["device_minorType"] as? String) ?? "").lowercased(), n = name.lowercased()
            let kind = n.contains("watch") || minor.contains("watch") ? "watch" : minor.contains("keyboard") ? "keyboard" : minor.contains("mouse") || minor.contains("trackpad") ? "mouse"
                : minor.contains("speaker") ? "speaker" : minor.contains("phone") && !minor.contains("head") ? "phone" : minor.contains("head") || n.contains("airpods") || n.contains("buds") ? "headphones" : "other"
            var o: [String: Any] = ["name": name, "kind": kind, "c": false]; if let l = levels.min() { o["l"] = l }
            out.append(o)
        } }
        return out
    }
    private lazy var session: URLSession = {
        let c = URLSessionConfiguration.default; c.timeoutIntervalForRequest = 40; c.timeoutIntervalForResource = 3600
        c.requestCachePolicy = .reloadIgnoringLocalCacheData; return URLSession(configuration: c)
    }()

    var others: [Device] { devices.filter { $0.id != myId } }

    func start() {
        let nc = UNUserNotificationCenter.current(); nc.delegate = self
        nc.requestAuthorization(options: [.alert, .sound]) { ok, err in
            NSLog("JTNOTIF request ok=\(ok) err=\(String(describing: err))")
            nc.getNotificationSettings { st in NSLog("JTNOTIF status=\(st.authorizationStatus.rawValue) alert=\(st.alertSetting.rawValue) style=\(st.alertStyle.rawValue)") }
        }
        let open = UNNotificationAction(identifier: "OPEN", title: "Open", options: [.foreground])
        let copy = UNNotificationAction(identifier: "COPY", title: "Copy", options: [])
        let show = UNNotificationAction(identifier: "SHOW", title: "Show in Finder", options: [.foreground])
        nc.setNotificationCategories([UNNotificationCategory(identifier: "link", actions: [open, copy], intentIdentifiers: []),
                                      UNNotificationCategory(identifier: "text", actions: [copy], intentIdentifiers: []),
                                      UNNotificationCategory(identifier: "file", actions: [open, show], intentIdentifiers: []),
                                      // mirrored from the phone: dismissing here clears it there too
                                      UNNotificationCategory(identifier: "pn", actions: [], intentIdentifiers: [], options: [.customDismissAction]),
                                      UNNotificationCategory(identifier: "pnr", actions: [UNTextInputNotificationAction(identifier: "REPLY", title: "Reply", options: [], textInputButtonTitle: "Send", textInputPlaceholder: "Message")], intentIdentifiers: [], options: [.customDismissAction]),
                                      UNNotificationCategory(identifier: "call", actions: [UNNotificationAction(identifier: "ANSWER", title: "Answer on phone", options: []), UNNotificationAction(identifier: "DECLINE", title: "Decline", options: [.destructive])], intentIdentifiers: [], options: [.customDismissAction])])
        Task { await pickBase(); await hello(); HotspotLink.shared.start(); Task { try? await Task.sleep(nanoseconds: 8_000_000_000); syncNotifs() }; Task { await pollLoop() }; Task { await watchLoop() }; Task { await batteryLoop() }; Task { await nowPlayingLoop() } }
        // universal clipboard: what you copy on the Mac lands on your phone
        clipCount = NSPasteboard.general.changeCount
        Timer.scheduledTimer(withTimeInterval: 0.6, repeats: true) { _ in Task { @MainActor in Hub.shared.clipTick() } }
        // phone -> Mac copies come through the server's clipboard helper (jellstrip-clipd)
    }

    // MARK: networking
    func call(_ path: String, method: String = "GET", json: [String: Any]? = nil, timeout: Double = 40) async -> (Int, Data?) {
        guard let u = URL(string: base + path) else { return (0, nil) }
        var r = URLRequest(url: u, timeoutInterval: timeout); r.httpMethod = method
        if let json { r.httpBody = try? JSONSerialization.data(withJSONObject: json); r.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        do { let (d, resp) = try await session.data(for: r); return ((resp as? HTTPURLResponse)?.statusCode ?? 0, d) } catch { return (0, nil) }
    }
    func pickBase() async {
        // the proper name first; the LAN and Tailscale addresses if this Mac can't use it
        for b in ["https://yt.adi.arpa/hub", "http://192.168.1.90/hub", "http://100.90.206.118/hub"] {
            base = b; let (c, _) = await call("/health", timeout: 5); if c == 200 { return }
        }
        base = "https://yt.adi.arpa/hub"
    }
    func hello() async {
        let (c, _) = await call("/hello", method: "POST", json: ["id": myId, "name": myName, "kind": "mac", "caps": ["share", "clip", "notify", "control", "ring"]], timeout: 10)
        online = c == 200
    }
    func pollLoop() async {
        while true {
            let (c, d) = await call("/poll?id=\(myId)&wait=25")
            if c == 404 { await hello(); continue }
            guard c == 200, let d, let j = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else {
                online = false; try? await Task.sleep(nanoseconds: 4_000_000_000); await pickBase(); await hello(); continue
            }
            online = true
            for m in (j["msgs"] as? [[String: Any]]) ?? [] { await handle(m) }
        }
    }
    func watchLoop() async {
        while true {
            let t0 = Date(); let (c, d) = await call("/devices?ver=\(ver)&wait=25")
            if c == 200, let d, let r = try? JSONDecoder().decode(DevicesResp.self, from: d) {
                ver = r.ver; if r.devices != devices { devices = r.devices; Mirror.update(); if let h = r.devices.first(where: { $0.kind == "phone" && $0.online })?.hs { HotspotLink.shared.sync(h) } }
                if Date().timeIntervalSince(t0) < 0.8 { try? await Task.sleep(nanoseconds: 1_500_000_000) }
            } else { try? await Task.sleep(nanoseconds: 5_000_000_000) }
        }
    }

    // MARK: incoming
    func fileURL(_ path: String) -> URL? {
        if path.hasPrefix("http") { return URL(string: path) }
        let root = base.hasSuffix("/hub") ? String(base.dropLast(4)) : base
        return URL(string: root + path)
    }
    func handle(_ m: [String: Any]) async {
        let who = m["fromName"] as? String ?? "a device", what = m["what"] as? String ?? ""
        switch m["type"] as? String ?? "" {
        case "share":
            if what == "clip", let t = m["text"] as? String {
                lastRemoteClip = t
                NSPasteboard.general.clearContents(); NSPasteboard.general.setString(t, forType: .string); clipCount = NSPasteboard.general.changeCount
                busy = "Copied from \(who)"; clearBusy()
            } else if what == "link", let u = m["url"] as? String {
                Banners.shared.show(BannerItem(kind: "link", icon: "link", title: "Link from \(who)", subtitle: who, body: u, url: u))
            } else if what == "text", let t = m["text"] as? String {
                Banners.shared.show(BannerItem(kind: "text", icon: "text.bubble.fill", title: "Text from \(who)", subtitle: who, body: t, text: t))
            } else if what == "file", let f = m["file"] as? [String: Any], let p = f["url"] as? String, let u = fileURL(p) {
                await download(u, name: f["name"] as? String ?? "file", from: who)
            }
        case "notify" where m["key"] != nil, "call":
            // a notification or call mirrored from the phone
            let call = (m["type"] as? String) == "call", app = m["app"] as? String ?? who
            let title = (m["title"] as? String ?? "").isEmpty ? app : (m["title"] as? String ?? "")
            let active = call && (m["state"] as? String) == "active"
            let b = BannerItem(kind: active ? "oncall" : call ? "call" : "notif", key: m["key"] as? String, from: m["from"] as? String, icon: call ? "phone.fill" : "app.badge",
                title: title, subtitle: active ? "On a call · \(app) on \(who)" : call ? "Incoming call · \(app) on \(who)" : "\(app) · \(who)",
                body: active ? "" : m["text"] as? String ?? "", replyIndex: m["reply"] as? Int ?? -1)
            b.actions = m["actions"] as? [String] ?? []; b.since = (m["since"] as? Double) ?? Double(m["since"] as? Int ?? 0)
            if call || Date() > quietUntil || notifs.contains(where: { $0.key == b.key && $0.body != b.body }) { if !(Date() < quietUntil && notifs.contains { $0.key == b.key }) { Banners.shared.show(b) } }
            if !call { notifs.removeAll { $0.key == b.key }; notifs.insert(b, at: 0); if notifs.count > 40 { notifs.removeLast() } }
        case "call-state":
            if let c = Banners.shared.callItem, c.key == m["key"] as? String {
                c.muted = m["muted"] as? Bool ?? false; c.speaker = m["speaker"] as? Bool ?? false; c.route = m["route"] as? String ?? "phone"
            }
        case "hskey":
            if let k = m["key"] as? String { UserDefaults.standard.set(k, forKey: "hsKey"); if let n = m["ssid"] as? String, !n.isEmpty { HotspotLink.shared.ssid = n }
                if let pw = m["pass"] as? String, !pw.isEmpty { UserDefaults.standard.set(pw, forKey: "hsPass") }; HotspotLink.shared.start() }
        case "notify-gone":
            if let key = m["key"] as? String { Banners.shared.closeKey(key); notifs.removeAll { $0.key == key } }
        case "ctl":
            MacControl.run(m["cmd"] as? String ?? "", value: m["v"] as? Double, from: who)
        case "notify":
            Banners.shared.show(BannerItem(kind: "info", icon: "bell.fill", title: m["title"] as? String ?? who, subtitle: who, body: m["body"] as? String ?? (m["text"] as? String ?? "")))
        default: break
        }
    }
    func download(_ u: URL, name: String, from who: String) async {
        let dir = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0].appendingPathComponent("JellsTrip", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var dest = dir.appendingPathComponent(name); var i = 1
        let stem = (name as NSString).deletingPathExtension, ext = (name as NSString).pathExtension
        while FileManager.default.fileExists(atPath: dest.path) { i += 1; dest = dir.appendingPathComponent("\(stem) \(i)" + (ext.isEmpty ? "" : ".\(ext)")) }
        do {
            let (tmp, _) = try await session.download(from: u)
            try FileManager.default.moveItem(at: tmp, to: dest)
            Banners.shared.show(BannerItem(kind: "file", icon: "doc.fill", title: "\(name) from \(who)", subtitle: who, body: "Saved to Downloads › JellsTrip", path: dest.path))
            // saved here: the server's copy can go
            if let id = u.pathComponents.last { _ = await call("/file/\(id)", method: "DELETE", timeout: 10) }
        } catch { Banners.shared.show(BannerItem(kind: "info", icon: "exclamationmark.triangle.fill", title: "Couldn’t save \(name)", subtitle: who, body: error.localizedDescription)) }
    }
    func notify(_ title: String, _ body: String, cat: String?, info: [String: String]) {
        let c = UNMutableNotificationContent(); c.title = title; c.body = String(body.prefix(400)); c.sound = .default
        if let cat { c.categoryIdentifier = cat }; c.userInfo = info
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: c, trigger: nil))
    }
    nonisolated func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .sound] }
    nonisolated func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse) async {
        let info = r.notification.request.content.userInfo, a = r.actionIdentifier
        let typed = (r as? UNTextInputNotificationResponse)?.userText
        if let key = info["pkey"] as? String, let from = info["from"] as? String {
            // answer back to the phone: reply, answer/decline, or dismiss it there too
            var m: [String: Any] = ["type": "notify-act", "key": key]
            switch a {
            case "REPLY": m["act"] = "reply"; m["text"] = typed ?? ""; m["index"] = info["reply"] as? Int ?? -1
            case "ANSWER": m["act"] = "answer"
            case "DECLINE": m["act"] = "decline"
            case UNNotificationDismissActionIdentifier: m["act"] = "dismiss"
            default: return
            }
            let msg = m
            await MainActor.run { Task { await Hub.shared.send(from, msg) } }
            return
        }
        await MainActor.run {
            if let u = info["url"] as? String {
                if a == "COPY" { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(u, forType: .string) }
                else if let url = URL(string: u) { NSWorkspace.shared.open(url) }
            } else if let t = info["text"] as? String {
                NSPasteboard.general.clearContents(); NSPasteboard.general.setString(t, forType: .string)
            } else if let p = info["path"] as? String {
                let url = URL(fileURLWithPath: p)
                if a == "SHOW" { NSWorkspace.shared.activateFileViewerSelecting([url]) } else { NSWorkspace.shared.open(url) }
            }
        }
    }

    // MARK: outgoing
    @discardableResult func send(_ to: String, _ m: [String: Any]) async -> Bool {
        var j = m; j["from"] = myId; j["to"] = to
        let (c, _) = await call("/send", method: "POST", json: j, timeout: 15); return c == 200
    }
    func control(_ d: Device, _ cmd: String) { Task { await send(d.id, ["type": "ctl", "cmd": cmd]) } }
    func sendClipboard(_ d: Device) {
        guard let t = NSPasteboard.general.string(forType: .string), !t.isEmpty else { busy = "Clipboard is empty"; clearBusy(); return }
        Task { let ok = await send(d.id, ["type": "share", "what": "clip", "text": t]); busy = ok ? "Clipboard sent to \(d.name)" : "Couldn’t reach \(d.name)"; clearBusy() }
    }
    func sendText(_ d: Device, _ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines); guard !t.isEmpty else { return }
        let isURL = t.range(of: #"^https?://\S+$"#, options: .regularExpression) != nil
        Task { let ok = await send(d.id, isURL ? ["type": "share", "what": "link", "url": t] : ["type": "share", "what": "text", "text": t]); busy = ok ? "Sent to \(d.name)" : "Couldn’t reach \(d.name)"; clearBusy() }
    }
    func sendFiles(_ d: Device, _ urls: [URL]) {
        Task {
            for u in urls {
                busy = "Sending \(u.lastPathComponent)…"
                let type = UTType(filenameExtension: u.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
                var comps = URLComponents(string: base + "/file")!; comps.queryItems = [URLQueryItem(name: "name", value: u.lastPathComponent), URLQueryItem(name: "type", value: type)]
                var r = URLRequest(url: comps.url!, timeoutInterval: 3600); r.httpMethod = "POST"
                guard let (d0, resp) = try? await session.upload(for: r, fromFile: u), (resp as? HTTPURLResponse)?.statusCode == 200,
                      let f = try? JSONSerialization.jsonObject(with: d0) as? [String: Any] else { busy = "Upload failed: \(u.lastPathComponent)"; clearBusy(); return }
                let ok = await send(d.id, ["type": "share", "what": "file", "file": f])
                busy = ok ? "Sent \(u.lastPathComponent) to \(d.name)" : "Couldn’t reach \(d.name)"
            }
            clearBusy()
        }
    }
    func clearBusy() { Task { try? await Task.sleep(nanoseconds: 3_000_000_000); busy = nil } }
}

// MARK: - UI
let green = Color(red: 0.19, green: 0.82, blue: 0.35)
let nothingRed = Color(red: 0.84, green: 0.10, blue: 0.13)
/** Nothing-style label: small, monospaced, spaced capitals */
func monoLabel(_ s: String) -> some View { Text(s.uppercased()).font(.system(size: 9.5, weight: .medium, design: .monospaced)).tracking(1.4).foregroundStyle(.secondary) }
/** a card: soft fill, hairline edge, continuous corners (iOS widget feel) */
struct CardBG: ViewModifier {
    func body(content: Content) -> some View {
        content.padding(14).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Color.primary.opacity(0.055)))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(Color.primary.opacity(0.07), lineWidth: 0.5))
    }
}
extension View { func card() -> some View { modifier(CardBG()) } }
final class Live: ObservableObject { @Published var hover = false; @Published var value: Double? = nil }
/** Control Center round button: filled when on, name under it */
struct RoundToggle: View {
    let symbol: String; var label: String? = nil; var on = false; var tint: Color = green; var size: CGFloat = 40; let action: () -> Void
    @StateObject private var st = Live()
    var body: some View {
        let hover = st.hover
        return Button(action: action) {
            VStack(spacing: 5) {
                Image(systemName: symbol).font(.system(size: size * 0.38, weight: .semibold))
                    .foregroundStyle(on ? Color.white : Color.primary)
                    .frame(width: size, height: size)
                    .background(Circle().fill(on ? tint : Color.primary.opacity(hover ? 0.16 : 0.09)))
                if let label { Text(label).font(.system(size: 9.5, weight: .medium)).foregroundStyle(on ? .primary : .secondary).lineLimit(1) }
            }.frame(maxWidth: label == nil ? nil : .infinity).contentShape(Rectangle())
        }.buttonStyle(.plain).onHover { st.hover = $0 }
    }
}
/** iOS Control Center slider: a thick capsule that fills, icon inside; drag or click anywhere */
struct CapsuleSlider: View {
    let symbol: String; let value: Double; let set: (Double) -> Void
    @StateObject private var st = Live()
    var body: some View {
        GeometryReader { g in
            let v = st.value ?? value
            ZStack(alignment: .leading) {
                Capsule().fill(Color.primary.opacity(0.09))
                Capsule().fill(Color.primary.opacity(0.85)).frame(width: max(30, g.size.width * v))
                Image(systemName: symbol).font(.system(size: 12, weight: .semibold)).foregroundStyle(Color(nsColor: .windowBackgroundColor)).padding(.leading, 10)
                    .blendMode(.normal)
            }
            .contentShape(Capsule())
            .gesture(DragGesture(minimumDistance: 0).onChanged { e in let n = min(1, max(0, e.location.x / g.size.width)); st.value = n; set(n) }.onEnded { _ in st.value = nil })
        }.frame(height: 30)
    }
}
final class RowUI: ObservableObject { @Published var typing = false; @Published var text = ""; @Published var dropping = false }
@MainActor var rowUIs: [String: RowUI] = [:]
@MainActor func rowUI(_ id: String) -> RowUI { if let u = rowUIs[id] { return u }; let u = RowUI(); rowUIs[id] = u; return u }
struct DeviceRow: View {
    @ObservedObject var hub = Hub.shared
    let d: Device
    @ObservedObject var ui: RowUI
    var sub: String {
        if !d.online { return "offline" }
        var parts: [String] = []
        if let s = d.state, let t = s.title, !t.isEmpty { parts.append(((s.playing ?? false) ? "Playing " : "Paused ") + t) }
        if let b = d.bat, let l = b.l { parts.append("\(l)%" + ((b.c ?? false) ? " charging" : "")) }
        for a in d.acc ?? [] { parts.append((a.name ?? "") + (a.l.map { " \($0)%" } ?? "")) }
        return parts.isEmpty ? "idle" : parts.joined(separator: "  ·  ")
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 10) {
                Image(systemName: d.symbol).font(.system(size: 18, weight: .medium)).frame(width: 26).foregroundStyle(d.online ? .primary : .secondary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(d.name).font(.system(size: 13, weight: .semibold))
                    Text(sub).font(.system(size: 11)).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 4)
                if d.online, d.state?.title != nil, d.can("control") || d.can("play") {
                    Button { hub.control(d, "toggle") } label: { Image(systemName: (d.state?.playing ?? false) ? "pause.fill" : "play.fill") }.buttonStyle(.borderless)
                    Button { hub.control(d, "next") } label: { Image(systemName: "forward.fill") }.buttonStyle(.borderless)
                }
                if d.online, d.kind == "phone" || d.kind == "mac" {
                    Menu {
                        Button("Volume up") { hub.control(d, "volup") }
                        Button("Volume down") { hub.control(d, "voldown") }
                        if d.can("ring") { Button("Ring it") { hub.control(d, "ring") } }
                    } label: { Image(systemName: "speaker.wave.2.fill") }.menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                }
                if d.can("share") || d.can("clip") {
                    Menu {
                        Button("Send clipboard") { hub.sendClipboard(d) }
                        Button("Send a file…") { pickFiles() }
                        Button("Send a link or text…") { ui.typing = true }
                    } label: { Image(systemName: "paperplane.fill") }.menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                }
            }
            if ui.typing {
                HStack {
                    TextField("A link or some text", text: $ui.text).textFieldStyle(.roundedBorder).onSubmit { hub.sendText(d, ui.text); ui.text = ""; ui.typing = false }
                    Button("Send") { hub.sendText(d, ui.text); ui.text = ""; ui.typing = false }.keyboardShortcut(.defaultAction)
                }
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 8)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(ui.dropping ? green.opacity(0.25) : Color.primary.opacity(0.05)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(ui.dropping ? green : .clear, lineWidth: 1.5))
        .onDrop(of: [.fileURL], isTargeted: $ui.dropping) { items in
            guard d.can("share") else { return false }
            var urls: [URL] = []; let g = DispatchGroup()
            for it in items { g.enter(); _ = it.loadObject(ofClass: URL.self) { u, _ in if let u { urls.append(u) }; g.leave() } }
            g.notify(queue: .main) { hub.sendFiles(d, urls) }
            return true
        }
    }
    func pickFiles() {
        let p = NSOpenPanel(); p.allowsMultipleSelection = true; p.canChooseDirectories = false
        NSApp.activate(ignoringOtherApps: true)
        if p.runModal() == .OK { hub.sendFiles(d, p.urls) }
    }
}
struct Panel: View {
    @ObservedObject var hub = Hub.shared
    var maxH: CGFloat { (NSScreen.main?.visibleFrame.height ?? 800) - 40 }
    var body: some View {
        ViewThatFits(in: .vertical) {
            inner
            ScrollView { inner }.frame(height: maxH)
        }.frame(width: 400).frame(maxHeight: maxH)
    }
    var rest: [Device] { hub.others.filter { !($0.kind == "phone" && $0.online) && $0.kind != "web" } }
    var inner: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Text("JELLSTRIP").font(.system(size: 13, weight: .bold, design: .monospaced)).tracking(2.5)
                Circle().fill(nothingRed).frame(width: 5, height: 5)
                Spacer()
                HStack(spacing: 5) { Circle().fill(hub.online ? green : .orange).frame(width: 6, height: 6); monoLabel(hub.online ? "Online" : "Offline") }
                    .padding(.horizontal, 9).padding(.vertical, 4).background(Capsule().fill(Color.primary.opacity(0.06)))
            }.padding(.horizontal, 4).padding(.bottom, 2)
            section("My devices") { DevicesGrid() }
            HotspotRow()
            if hub.others.contains(where: { $0.kind == "phone" && $0.online }) { section(hub.others.first { $0.kind == "phone" && $0.online }?.name ?? "Phone") { PhoneSection() } }
            if !hub.notifs.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    HStack { monoLabel("Notifications"); Spacer()
                        Button("Clear all") { for n in hub.notifs { Banners.shared.act(n, "dismiss") }; hub.notifs.removeAll() }.buttonStyle(.plain).font(.system(size: 10.5, weight: .medium)).foregroundStyle(.secondary) }
                    ForEach(hub.notifs.prefix(hub.allNotifs ? 30 : 3)) { NotifRow(b: $0) }
                    if hub.notifs.count > 3 { Button(hub.allNotifs ? "Show less" : "Show all \(hub.notifs.count)") { hub.allNotifs.toggle() }.buttonStyle(.plain).font(.system(size: 11, weight: .medium)).foregroundStyle(green) }
                }.card()
            }
            if !rest.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Button { hub.showOthers.toggle() } label: {
                        HStack { monoLabel("Other devices · \(rest.count)"); Spacer()
                            Image(systemName: hub.showOthers ? "chevron.up" : "chevron.down").font(.system(size: 10, weight: .semibold)) }.foregroundStyle(.secondary).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                    if hub.showOthers { VStack(spacing: 6) { ForEach(rest) { DeviceRow(d: $0, ui: rowUI($0.id)) } } }
                }.card()
            }
            HStack(spacing: 10) {
                Text(hub.busy ?? "Drop files on a device to send").font(.system(size: 10.5)).foregroundStyle(.secondary).lineLimit(1)
                Spacer()
                RoundToggle(symbol: "doc.on.clipboard", on: hub.clipSync, size: 28) { hub.clipSync.toggle() }.help(hub.clipSync ? "Universal clipboard: on" : "Universal clipboard: off")
                RoundToggle(symbol: "rectangle.3.group", on: Desk.on, size: 28) { Desk.on.toggle(); Desk.apply(); hub.objectWillChange.send() }.help("Desktop widget")
                RoundToggle(symbol: "power", size: 28) { NSApp.terminate(nil) }.help("Quit JellsTrip")
            }.padding(.horizontal, 4)
        }.padding(14).frame(width: 400).focusEffectDisabled()
    }
    func section<C: View>(_ title: String, @ViewBuilder _ c: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 12) { monoLabel(title); c() }.card()
    }
}

// MARK: - banners (JellsTrip's own notifications: frosted, top-right, with real buttons)
final class BannerItem: ObservableObject, Identifiable {
    let id = UUID(); let kind: String; let key: String?; let from: String?; let icon: String
    let title: String; let subtitle: String; let body: String; let replyIndex: Int; let url: String?; let text: String?; let path: String?
    var actions: [String] = []; var since: Double = 0
    @Published var replying = false; @Published var reply = ""; @Published var hover = false
    @Published var muted = false; @Published var speaker = false; @Published var route = "phone"; @Published var expanded = false
    init(kind: String, key: String? = nil, from: String? = nil, icon: String, title: String, subtitle: String, body: String, replyIndex: Int = -1, url: String? = nil, text: String? = nil, path: String? = nil) {
        self.kind = kind; self.key = key; self.from = from; self.icon = icon; self.title = title; self.subtitle = subtitle; self.body = body
        self.replyIndex = replyIndex; self.url = url; self.text = text; self.path = path
    }
}
final class KeyPanel: NSPanel { override var canBecomeKey: Bool { true } }
struct Blur: NSViewRepresentable {
    func makeNSView(context: Context) -> NSVisualEffectView { let v = NSVisualEffectView(); v.material = .hudWindow; v.blendingMode = .behindWindow; v.state = .active; return v }
    func updateNSView(_ v: NSVisualEffectView, context: Context) {}
}
@MainActor final class Banners {
    static let shared = Banners()
    var items: [(BannerItem, KeyPanel)] = []
    var callItem: BannerItem?            // the call in progress, shown or tucked into the menu bar
    var hiddenCall: (BannerItem, KeyPanel)?
    func minimize(_ b: BannerItem) {
        guard let i = items.firstIndex(where: { $0.0 === b }) else { return }
        hiddenCall = items[i]; items.remove(at: i); hiddenCall?.1.orderOut(nil); layout()
    }
    func restoreCall() {
        guard let h = hiddenCall else { return }
        hiddenCall = nil; items.insert(h, at: 0); layout(); h.1.alphaValue = 1; h.1.orderFrontRegardless()
    }
    var ringTimer: Timer?
    func show(_ b: BannerItem) {
        if let k = b.key { closeKey(k, silent: true) }
        let p = KeyPanel(contentRect: NSRect(x: 0, y: 0, width: 360, height: 100), styleMask: [.nonactivatingPanel, .borderless], backing: .buffered, defer: false)
        p.level = .statusBar; p.isOpaque = false; p.backgroundColor = .clear; p.hasShadow = true
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary]; p.hidesOnDeactivate = false
        let host = NSHostingView(rootView: BannerView(b: b)); host.frame.size = host.fittingSize
        p.contentView = host; p.setContentSize(host.fittingSize)
        items.insert((b, p), at: 0); if items.count > 4 { close(items.last!.0) }
        layout(); p.orderFrontRegardless()
        if b.kind == "oncall" {
            if let old = callItem, old.key == b.key { b.muted = old.muted; b.speaker = old.speaker; b.route = old.route }
            callItem = b; hiddenCall = nil; return
        }
        if b.kind == "call" {
            NSSound(named: "Ping")?.play()
            ringTimer?.invalidate(); ringTimer = Timer.scheduledTimer(withTimeInterval: 2.2, repeats: true) { _ in NSSound(named: "Ping")?.play() }
            DispatchQueue.main.asyncAfter(deadline: .now() + 45) { [weak self] in self?.close(b) }
        } else {
            NSSound(named: b.kind == "notif" ? "Tink" : "Pop")?.play()
            autoClose(b, after: b.kind == "file" ? 10 : 7)
        }
    }
    func autoClose(_ b: BannerItem, after s: Double) {
        DispatchQueue.main.asyncAfter(deadline: .now() + s) { [weak self] in
            guard let self else { return }
            if b.hover || b.replying || b.expanded { self.autoClose(b, after: 3) } else { self.close(b) }
        }
    }
    func resize(_ b: BannerItem) {
        guard let (_, p) = items.first(where: { $0.0 === b }), let host = p.contentView as? NSHostingView<BannerView> else { return }
        DispatchQueue.main.async { p.setContentSize(host.fittingSize); self.layout() }
    }
    func layout() {
        guard let scr = NSScreen.main?.visibleFrame else { return }
        var y = scr.maxY - 12
        for (_, p) in items { let h = p.frame.height; y -= h; p.setFrameOrigin(NSPoint(x: scr.maxX - p.frame.width - 12, y: y)); y -= 10 }
    }
    func close(_ b: BannerItem) {
        guard let i = items.firstIndex(where: { $0.0 === b }) else { return }
        let p = items[i].1; items.remove(at: i)
        if b.kind == "call", !items.contains(where: { $0.0.kind == "call" }) { ringTimer?.invalidate(); ringTimer = nil }
        NSAnimationContext.runAnimationGroup({ $0.duration = 0.18; p.animator().alphaValue = 0 }, completionHandler: { p.orderOut(nil) })
        layout()
    }
    func closeKey(_ k: String, silent: Bool = false) {
        for (b, _) in items where b.key == k { close(b) }
        if let h = hiddenCall, h.0.key == k { h.1.orderOut(nil); hiddenCall = nil }
        if let c = callItem, c.key == k, !silent { callItem = nil }
    }
    func press(_ b: BannerItem, _ i: Int) {
        guard let key = b.key, let from = b.from else { return }
        Task { await Hub.shared.send(from, ["type": "notify-act", "key": key, "act": "press", "index": i]) }
    }
    // back to the phone
    func act(_ b: BannerItem, _ act: String, text: String? = nil) {
        guard let key = b.key, let from = b.from else { return }
        var m: [String: Any] = ["type": "notify-act", "key": key, "act": act]
        if act == "reply" { m["text"] = text ?? ""; m["index"] = b.replyIndex }
        Task { await Hub.shared.send(from, m) }
    }
}
struct BannerView: View {
    @ObservedObject var b: BannerItem
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: b.icon).font(.system(size: 15, weight: .semibold)).foregroundColor(b.kind == "call" ? .white : green)
                    .frame(width: 32, height: 32).background(Circle().fill(b.kind == "call" ? Color.green : Color.white.opacity(0.1)))
                VStack(alignment: .leading, spacing: 2) {
                    Text(b.title).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                    Text(b.subtitle).font(.system(size: 11)).foregroundStyle(.secondary).lineLimit(1)
                    if !b.body.isEmpty { Text(b.body).font(.system(size: 12)).lineLimit(b.expanded ? nil : b.kind == "text" ? 6 : 3).fixedSize(horizontal: false, vertical: b.expanded).padding(.top, 1)
                        .textSelection(.enabled) }
                    if b.kind == "oncall" {
                        TimelineView(.periodic(from: .now, by: 1)) { ctx in
                            let s = max(0, Int(ctx.date.timeIntervalSince1970 - (b.since > 0 ? b.since / 1000 : ctx.date.timeIntervalSince1970)))
                            HStack(spacing: 8) {
                                Text(String(format: "%d:%02d", s / 60, s % 60)).font(.system(size: 12, weight: .medium, design: .monospaced)).foregroundColor(green)
                                if b.muted { Label("Muted", systemImage: "mic.slash.fill").font(.system(size: 11, weight: .semibold)).foregroundColor(.orange) }
                                if b.speaker { Label("Speaker", systemImage: "speaker.wave.2.fill").font(.system(size: 11, weight: .semibold)) }
                                else if b.route != "phone" && b.route != "speaker" { Label(b.route, systemImage: "headphones").font(.system(size: 11, weight: .semibold)).lineLimit(1) }
                            }
                        }
                    }
                }
                Spacer(minLength: 0)
                if b.kind == "oncall" {
                    Button { Banners.shared.minimize(b) } label: { Image(systemName: "chevron.up.circle.fill").foregroundStyle(.secondary) }.buttonStyle(.borderless).help("Tuck into the menu bar")
                } else if b.hover { Button { if b.kind == "notif" { Banners.shared.act(b, "dismiss") }; Banners.shared.close(b) } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }.buttonStyle(.borderless) }
            }
            if b.replying {
                HStack {
                    TextField("Reply…", text: $b.reply).textFieldStyle(.roundedBorder).onSubmit { send() }
                    Button("Send") { send() }.keyboardShortcut(.defaultAction)
                }
            } else {
                HStack(spacing: 8) { actions }
            }
        }
        .padding(12).frame(width: 360, alignment: .leading)
        .background(Blur()).clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(Color.white.opacity(0.12), lineWidth: 0.5))
        .onHover { b.hover = $0 }
        .onTapGesture {
            if b.kind == "notif" || b.kind == "text" { b.expanded.toggle(); Banners.shared.resize(b); return }
            if let u = b.url, let url = URL(string: u) { NSWorkspace.shared.open(url); Banners.shared.close(b) }
            else if let p = b.path { NSWorkspace.shared.open(URL(fileURLWithPath: p)); Banners.shared.close(b) }
        }
    }
    func send() { Banners.shared.act(b, "reply", text: b.reply); Banners.shared.close(b) }
    @ViewBuilder var actions: some View {
        switch b.kind {
        case "oncall":
            ForEach(Array(b.actions.enumerated()), id: \.offset) { i, t in
                let lt = t.lowercased(), isEnd = lt.range(of: "hang|end|decline", options: .regularExpression) != nil
                let on = (lt.contains("mute") && b.muted) || (lt.contains("speaker") && b.speaker)
                pill(t, isEnd ? .red : on ? green : nil) { Banners.shared.press(b, i) }
            }
            if !b.actions.contains(where: { $0.lowercased().range(of: "hang|end", options: .regularExpression) != nil }) {
                pill("Hang up", .red) { Banners.shared.act(b, "hangup"); Banners.shared.close(b) }
            }
        case "call":
            pill("Answer on phone", .green) { Banners.shared.act(b, "answer"); Banners.shared.close(b) }
            pill("Decline", .red) { Banners.shared.act(b, "decline"); Banners.shared.close(b) }
        case "notif":
            if b.replyIndex >= 0 { pill("Reply", nil) { b.replying = true; Banners.shared.resize(b); if let p = Banners.shared.items.first(where: { $0.0 === b })?.1 { NSApp.activate(ignoringOtherApps: true); p.makeKey() } } }
            pill("Dismiss", nil) { Banners.shared.act(b, "dismiss"); Banners.shared.close(b) }
        case "link":
            pill("Open", nil) { if let u = b.url, let url = URL(string: u) { NSWorkspace.shared.open(url) }; Banners.shared.close(b) }
            pill("Copy", nil) { copy(b.url ?? ""); Banners.shared.close(b) }
        case "text": pill("Copy", nil) { copy(b.text ?? ""); Banners.shared.close(b) }
        case "hotspot": pill("Connect", green) { HotspotLink.shared.connect(); Banners.shared.close(b) }
        case "file":
            pill("Open", nil) { if let p = b.path { NSWorkspace.shared.open(URL(fileURLWithPath: p)) }; Banners.shared.close(b) }
            pill("Show in Finder", nil) { if let p = b.path { NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: p)]) }; Banners.shared.close(b) }
        default: EmptyView()
        }
    }
    func pill(_ t: String, _ c: Color?, _ a: @escaping () -> Void) -> some View {
        Button(action: a) { Text(t).font(.system(size: 12, weight: .semibold)).padding(.horizontal, 12).padding(.vertical, 6)
            .background(Capsule().fill(c ?? Color.white.opacity(0.14))).foregroundColor(.white) }.buttonStyle(.plain)
    }
    func copy(_ s: String) { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(s, forType: .string); Hub.shared.lastRemoteClip = s }
}

// MARK: - the Mac as a remote-controllable device
enum MacControl {
    static func osa(_ script: String) -> String? {
        let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/osascript"); p.arguments = ["-e", script]
        let o = Pipe(); p.standardOutput = o; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return nil }
        DispatchQueue.global().asyncAfter(deadline: .now() + 6) { if p.isRunning { p.terminate() } }
        let d = o.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
        return p.terminationStatus == 0 ? String(data: d, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) : nil
    }
    static func running(_ bundle: String) -> Bool { !NSRunningApplication.runningApplications(withBundleIdentifier: bundle).isEmpty }
    /** Spotify or Music, whichever is playing (asks once for permission to talk to them) */
    static func nowPlaying() -> [String: Any]? {
        let r0 = np("jt_get"); let f0 = r0.components(separatedBy: "\u{1f}")
        if f0.count >= 5, !f0[0].isEmpty {
            let n = { (s: String) in max(0, Double(s) ?? 0) }
            return ["kind": "song", "id": "np:" + f0[0], "title": f0[0], "author": f0[1], "app": "", "playing": (Double(f0[2]) ?? 0) > 0, "t": n(f0[3]), "dur": n(f0[4])]
        }
        for (bundle, app) in [("com.spotify.client", "Spotify"), ("com.apple.Music", "Music")] where running(bundle) {
            let dur = app == "Spotify" ? "(duration of current track) / 1000" : "duration of current track"
            guard let r = osa("tell application \"\(app)\" to if player state is not stopped then return (name of current track) & \"\\n\" & (artist of current track) & \"\\n\" & (player state as string) & \"\\n\" & (player position as string) & \"\\n\" & (\(dur) as string)"),
                  !r.isEmpty else { continue }
            let f = r.components(separatedBy: "\n"); guard f.count >= 5 else { continue }
            let num = { (s: String) in Double(s.replacingOccurrences(of: ",", with: ".")) ?? 0 }
            return ["kind": "song", "id": app + ":" + f[0], "title": f[0], "author": f[1], "app": app, "playing": f[2] == "playing", "t": num(f[3]), "dur": num(f[4])]
        }
        // anything else (Feishin, browsers…): the system's Now Playing, read through the helper
        let r = np("jt_get"); let f = r.components(separatedBy: "\u{1f}")
        guard f.count >= 5, !f[0].isEmpty else { return nil }
        let n = { (s: String) in max(0, Double(s) ?? 0) }
        return ["kind": "song", "id": "np:" + f[0], "title": f[0], "author": f[1], "app": "", "playing": (Double(f[2]) ?? 0) > 0, "t": n(f[3]), "dur": n(f[4])]
    }
    /** run the Now Playing helper (MediaRemote answers only Apple-signed programs, so perl loads it) */
    static func np(_ fn: String, cmd: Int? = nil, out: String? = nil) -> String {
        guard let res = Bundle.main.resourcePath, FileManager.default.fileExists(atPath: res + "/libjtnp.dylib") else { return "" }
        let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/perl"); p.arguments = [res + "/np.pl", res + "/libjtnp.dylib", fn]
        var env: [String: String] = [:]; if let cmd { env["JT_CMD"] = String(cmd) }; if let out { env["JT_OUT"] = out }; if !env.isEmpty { p.environment = env }
        let o = Pipe(); p.standardOutput = o; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return "" }
        DispatchQueue.global().asyncAfter(deadline: .now() + 4) { if p.isRunning { p.terminate() } }
        let d = o.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit(); return String(data: d, encoding: .utf8) ?? ""
    }
    nonisolated(unsafe) static var askedAX = false
    /** ask for Accessibility once per launch, not on every button press */
    static func askAX() { if askedAX { return }; askedAX = true; _ = AXIsProcessTrustedWithOptions([kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary) }
    static func mediaKey(_ key: Int32) {
        // like pressing ⏯/⏭ on the keyboard: works for any player, browsers included (needs Accessibility, asked once)
        if !AXIsProcessTrusted() { askAX(); return }
        for down in [true, false] {
            let flags = NSEvent.ModifierFlags(rawValue: down ? 0xa00 : 0xb00)
            let data1 = Int((key << 16) | ((down ? 0xa : 0xb) << 8))
            NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: flags, timestamp: 0, windowNumber: 0, context: nil, subtype: 8, data1: data1, data2: -1)?.cgEvent?.post(tap: .cghidEventTap)
        }
    }
    /** a key press as if typed (needs Accessibility, which the phone window's trackpad gestures use too) */
    static func keyCombo(_ code: CGKeyCode, _ flags: CGEventFlags) {
        if !AXIsProcessTrusted() { askAX(); return }
        let src = CGEventSource(stateID: .hidSystemState)
        for down in [true, false] { let e = CGEvent(keyboardEventSource: src, virtualKey: code, keyDown: down); e?.flags = flags; e?.post(tap: .cghidEventTap) }
    }
    static func player() -> String? { for (b, a) in [("com.spotify.client", "Spotify"), ("com.apple.Music", "Music")] where running(b) { return a }; return nil }
    static func run(_ cmd: String, value: Double?, from who: String) {
        DispatchQueue.global().async {
            let app = player()
            switch cmd {
            case "toggle", "play", "pause", "next", "prev":
                // the system's Now Playing command reaches whichever app is playing (Feishin, a browser, Spotify, Music…)
                if AXIsProcessTrusted() { mediaKey(["toggle": 16, "play": 16, "pause": 16, "next": 17, "prev": 18][cmd]!) }
                else if !np("jt_cmd", cmd: ["toggle": 2, "play": 0, "pause": 1, "next": 4, "prev": 5][cmd]!).isEmpty {}
                else if let app { _ = osa("tell application \"\(app)\" to \(["toggle": "playpause", "play": "play", "pause": "pause", "next": "next track", "prev": "previous track"][cmd]!)") }
                else { mediaKey(["toggle": 16, "play": 16, "pause": 16, "next": 17, "prev": 18][cmd]!) }
                Task { @MainActor in try? await Task.sleep(nanoseconds: 500_000_000); await Hub.shared.reportNP(force: true) }   // tell the phone at once
            case "volup": _ = osa("set volume output volume ((output volume of (get volume settings)) + 8)")
            case "voldown": _ = osa("set volume output volume ((output volume of (get volume settings)) - 8)")
            case "volset": _ = osa("set volume output volume \(Int((value ?? 0.5) * 100))"); Task { @MainActor in Hub.shared.reportSoon() }
            case "mute": _ = osa("set volume output muted (not output muted of (get volume settings))")
            case "phoneaudio", "phoneaudioon", "phoneaudiooff":
                Task { @MainActor in PhoneLink.shared.setAudio(cmd == "phoneaudioon" ? true : cmd == "phoneaudiooff" ? false : !PhoneLink.shared.audioOn) }
            case let c where c.hasPrefix("tg:"):
                let p = c.split(separator: ":"); if p.count == 3 { MacState.set(String(p[1]), p[2] == "1") }
                Task { @MainActor in Hub.shared.reportSoon() }
            case "lock":
                let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/pmset"); p.arguments = ["displaysleepnow"]; try? p.run()
            case "briset": Bright.set(Float(value ?? 0.5)); Task { @MainActor in Hub.shared.reportSoon() }
            case let c where c.hasPrefix("open:"): Dock.open(String(c.dropFirst(5)))
            case let c where c.hasPrefix("quit:"): DispatchQueue.main.async { Dock.quit(String(c.dropFirst(5))) }
            case let c where c.hasPrefix("dock:"):
                Dock.names = c.dropFirst(5).split(separator: "\n").map(String.init).filter { !$0.isEmpty }
                Task { @MainActor in Hub.shared.reportSoon() }
            case "mission": _ = PhoneLink.run("/usr/bin/open", ["-a", "Mission Control"])
            case "launchpad": if PhoneLink.run("/usr/bin/open", ["-a", "Apps"]).contains("Unable") { _ = PhoneLink.run("/usr/bin/open", ["-a", "Launchpad"]) }
            case "spotlight": DispatchQueue.main.async { keyCombo(49, .maskCommand) }
            case "desktop": _ = PhoneLink.run("/System/Applications/Mission Control.app/Contents/MacOS/Mission Control", ["1"])
            case "shot":
                let f = NSHomeDirectory() + "/Desktop/Screenshot " + ISO8601DateFormatter().string(from: Date()).replacingOccurrences(of: ":", with: ".") + ".png"
                _ = PhoneLink.run("/usr/sbin/screencapture", ["-x", f])
            case "ring":
                DispatchQueue.main.async {
                    Banners.shared.show(BannerItem(kind: "info", icon: "bell.and.waves.left.and.right.fill", title: "\(who) is looking for this Mac", subtitle: "JellsTrip", body: ""))
                    for i in 0..<6 { DispatchQueue.main.asyncAfter(deadline: .now() + Double(i) * 1.6) { NSSound(named: "Submarine")?.play() } }
                }
            default: break
            }
        }
    }
}

// MARK: - Instant Hotspot: find the phone over Bluetooth (works with no network at all), ask it to share, join it
@MainActor final class HotspotLink: NSObject, ObservableObject, CBCentralManagerDelegate, CBPeripheralDelegate {
    static let shared = HotspotLink()
    let svc = CBUUID(string: "7d2a1c40-5e3b-4b8e-9a61-4a5354000001"), chr = CBUUID(string: "7d2a1c40-5e3b-4b8e-9a61-4a5354000002")
    var cm: CBCentralManager?; var phone: CBPeripheral?; var pending: String?
    @Published var seenAt = Date.distantPast
    @Published var state = ""
    @Published var on = false
    @Published var busy = false
    var ssid: String { get { UserDefaults.standard.string(forKey: "hsSSID") ?? "" } set { UserDefaults.standard.set(newValue, forKey: "hsSSID") } }
    var key: String { UserDefaults.standard.string(forKey: "hsKey") ?? "" }
    var nearby: Bool { Date().timeIntervalSince(seenAt) < 90 }
    /** what the phone last reported: hotspot on/off and its name */
    func sync(_ hs: String) {
        let p = hs.split(separator: " ", maxSplits: 1).map(String.init)
        guard let f = p.first, f == "on" || f == "off" else { return }
        if p.count > 1, !p[1].isEmpty { ssid = p[1] }
        let now = f == "on"; if now != phoneOn { phoneOn = now; if !busy { state = "" } }
    }
    @Published var phoneOn = false
    var offeredAt = Date.distantPast
    @Published var wifi = true
    var ticker: Timer?
    func start() {
        if ticker == nil {   // Wi-Fi state off the main thread, and a fresh Bluetooth scan each minute (no flood of duplicate reports)
            ticker = Timer.scheduledTimer(withTimeInterval: 8, repeats: true) { _ in
                Task.detached { let up = HotspotLink.wifiUp(); await MainActor.run { if HotspotLink.shared.wifi != up { HotspotLink.shared.wifi = up } } }
                MainActor.assumeIsolated { if let c = HotspotLink.shared.cm, c.state == .poweredOn, Int(Date().timeIntervalSince1970) % 64 < 8 { c.stopScan(); c.scanForPeripherals(withServices: [HotspotLink.shared.svc]) } }
            }
        }
        if cm == nil, !key.isEmpty { cm = CBCentralManager(delegate: self, queue: .main) }
    }
    nonisolated func centralManagerDidUpdateState(_ c: CBCentralManager) {
        MainActor.assumeIsolated { if c.state == .poweredOn { c.scanForPeripherals(withServices: [svc]) } }
    }
    nonisolated func centralManager(_ c: CBCentralManager, didDiscover p: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber) {
        MainActor.assumeIsolated {
            let first = !nearby; phone = p; seenAt = Date()
            // like iPhone: no Wi-Fi on the Mac and the phone is near -> offer it (at most every 20 minutes)
            if first || Date().timeIntervalSince(offeredAt) > 1200, !wifi, !busy {
                offeredAt = Date()
                Banners.shared.show(BannerItem(kind: "hotspot", icon: "personalhotspot", title: "Use your phone’s hotspot?", subtitle: "Instant Hotspot", body: "No Wi-Fi here. Your phone is nearby."))
            }
        }
    }
    /** turn the hotspot on (Bluetooth if the phone is near, else through the hub) and join it */
    func connect() { send("on"); join() }
    func disconnect() { send("off"); on = false; phoneOn = false; DispatchQueue.main.asyncAfter(deadline: .now() + 5) { self.busy = false; self.state = "" } }
    func send(_ cmd: String) {
        busy = true; state = cmd == "on" ? "Turning on the hotspot…" : "Turning off…"
        if let p = phone, nearby, let cm { pending = cmd; p.delegate = self; cm.connect(p) }
        else if let ph = Hub.shared.devices.first(where: { $0.kind == "phone" && $0.online }) { Task { await Hub.shared.send(ph.id, ["type": "ctl", "cmd": "hotspot:" + cmd]) } }
        else { state = "Phone not nearby"; busy = false }
    }
    nonisolated func centralManager(_ c: CBCentralManager, didConnect p: CBPeripheral) { MainActor.assumeIsolated { p.discoverServices([svc]) } }
    nonisolated func centralManager(_ c: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) { MainActor.assumeIsolated { state = "Couldn’t reach the phone"; busy = false } }
    nonisolated func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        MainActor.assumeIsolated { if let s = p.services?.first(where: { $0.uuid == svc }) { p.discoverCharacteristics([chr], for: s) } }
    }
    nonisolated func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        MainActor.assumeIsolated {
            guard let ch = s.characteristics?.first(where: { $0.uuid == chr }), let cmd = pending else { return }
            p.writeValue("\(key) \(cmd)".data(using: .utf8)!, for: ch, type: .withResponse)
        }
    }
    nonisolated func peripheral(_ p: CBPeripheral, didWriteValueFor ch: CBCharacteristic, error: Error?) {
        MainActor.assumeIsolated {
            if error != nil { state = "The phone refused (open JellsTrip on it once)"; busy = false; cm?.cancelPeripheralConnection(p); return }
            nonisolated(unsafe) let pp = p, cc = ch
            DispatchQueue.main.asyncAfter(deadline: .now() + 4) { pp.readValue(for: cc) }
        }
    }
    nonisolated func peripheral(_ p: CBPeripheral, didUpdateValueFor ch: CBCharacteristic, error: Error?) {
        MainActor.assumeIsolated {
            let r = String(data: ch.value ?? Data(), encoding: .utf8) ?? ""
            let parts = r.split(separator: " ", maxSplits: 1).map(String.init)
            if parts.first == "on" || parts.first == "off" { on = parts[0] == "on"; if parts.count > 1, !parts[1].isEmpty { ssid = parts[1] } }
            if r == "nohelper" { state = "The phone’s helper isn’t running (it starts when the phone is home with the server)"; busy = false }
            cm?.cancelPeripheralConnection(p)
        }
    }
    /** the Mac's Wi-Fi has an address (macOS hides the network name from apps) */
    nonisolated static func wifiUp() -> Bool { !PhoneLink.run("/usr/sbin/ipconfig", ["getifaddr", "en0"], timeout: 3).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    /** join the phone's network directly (CoreWLAN), with the password the phone shared over the hub */
    func join() {
        busy = true; state = "Joining…"; Loc.shared.ask()
        Task {
            var last = "Couldn’t join"
            for _ in 0..<10 {
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                let name = ssid, pass = UserDefaults.standard.string(forKey: "hsPass") ?? ""
                if name.isEmpty { last = "Waiting for the phone’s hotspot name"; continue }
                if let err = await Task.detached(operation: { HotspotLink.wlanJoin(name, pass) }).value { last = err; state = err; continue }
                state = "Connected to \(name)"; on = true; busy = false
                Banners.shared.show(BannerItem(kind: "info", icon: "personalhotspot", title: "Connected to \(name)", subtitle: "Instant Hotspot", body: ""))
                return
            }
            state = last; busy = false
        }
    }
    nonisolated static func wlanJoin(_ name: String, _ pass: String) -> String? {
        guard let i = CWWiFiClient.shared().interface() else { return "No Wi-Fi on this Mac" }
        if i.ssid() == name { return nil }
        if !i.powerOn() { try? i.setPower(true) }
        do {
            let nets = try i.scanForNetworks(withName: name)
            guard let n = nets.first(where: { $0.ssid == name }) ?? nets.first else { return "“\(name)” isn’t visible yet (Location must be allowed for JellsTrip)" }
            try i.associate(to: n, password: pass.isEmpty ? nil : pass)
            return nil
        } catch { return pass.isEmpty ? "Needs the hotspot password (open JellsTrip on the phone once)" : error.localizedDescription }
    }
}
/** macOS shows Wi-Fi network names to apps only with Location allowed */
final class Loc: NSObject, CLLocationManagerDelegate {
    static let shared = Loc(); let m = CLLocationManager()
    func ask() { m.delegate = self; if m.authorizationStatus == .notDetermined { m.requestWhenInUseAuthorization() } }
}
struct HotspotRow: View {
    @ObservedObject var hs = HotspotLink.shared
    @ObservedObject var hub = Hub.shared
    var body: some View {
        if (hs.nearby && !hs.key.isEmpty) || hub.others.contains(where: { $0.kind == "phone" && $0.online }) {
            HStack(spacing: 12) {
                RoundToggle(symbol: "personalhotspot", on: hs.phoneOn, size: 36) { hs.phoneOn ? hs.disconnect() : hs.connect() }
                    .help(hs.phoneOn ? "Turn the phone's hotspot off" : "Turn on and join")
                VStack(alignment: .leading, spacing: 2) {
                    Text("Personal Hotspot").font(.system(size: 12.5, weight: .semibold))
                    Text(hs.state.isEmpty ? ((hs.phoneOn ? "On" : "Off") + (hs.ssid.isEmpty ? "" : " · " + hs.ssid)) : hs.state).font(.system(size: 10.5)).foregroundStyle(.secondary).lineLimit(2)
                }
                Spacer()
                if hs.busy { ProgressView().controlSize(.small) }
                else if hs.phoneOn { Button("Join") { hs.join() }.buttonStyle(.plain).font(.system(size: 11, weight: .semibold)).padding(.horizontal, 12).padding(.vertical, 6).background(Capsule().fill(Color.primary.opacity(0.08))) }
            }.card()
        }
    }
}

// MARK: - built-in display brightness (DisplayServices, the same call the brightness keys use)
enum Bright {
    typealias G = @convention(c) (UInt32, UnsafeMutablePointer<Float>) -> Int32
    typealias S = @convention(c) (UInt32, Float) -> Int32
    nonisolated(unsafe) static let h = dlopen("/System/Library/PrivateFrameworks/DisplayServices.framework/DisplayServices", RTLD_NOW)
    static func get() -> Float? { guard let h, let f = dlsym(h, "DisplayServicesGetBrightness") else { return nil }; var v: Float = 0; return unsafeBitCast(f, to: G.self)(CGMainDisplayID(), &v) == 0 ? v : nil }
    static func set(_ v: Float) { guard let h, let f = dlsym(h, "DisplayServicesSetBrightness") else { return }; _ = unsafeBitCast(f, to: S.self)(CGMainDisplayID(), max(0, min(1, v))) }
}
// MARK: - the phone as a dock: favourite apps, open apps and their icons
enum Dock {
    static var names: [String] {
        get { UserDefaults.standard.stringArray(forKey: "phoneDock") ?? ["Safari", "Finder", "Music", "Notes", "Messages", "Mail", "Calendar", "System Settings"] }
        set { UserDefaults.standard.set(newValue, forKey: "phoneDock") }
    }
    static let dirs = ["/Applications", "/System/Applications", "/System/Applications/Utilities", NSHomeDirectory() + "/Applications"]
    static func installed() -> [String] {
        var out = Set<String>()
        for d in dirs { for f in (try? FileManager.default.contentsOfDirectory(atPath: d)) ?? [] where f.hasSuffix(".app") { out.insert(String(f.dropLast(4))) } }
        return out.sorted { $0.localizedCaseInsensitiveCompare($1) == .orderedAscending }
    }
    static func running() -> [String] {
        NSWorkspace.shared.runningApplications.filter { $0.activationPolicy == .regular && $0.bundleIdentifier != Bundle.main.bundleIdentifier }.compactMap { $0.localizedName }
    }
    static func url(_ n: String) -> URL? {
        if let r = NSWorkspace.shared.runningApplications.first(where: { $0.localizedName == n }), let u = r.bundleURL { return u }
        for d in dirs { let p = d + "/" + n + ".app"; if FileManager.default.fileExists(atPath: p) { return URL(fileURLWithPath: p) } }
        return nil
    }
    static func icon(_ n: String) -> String? {
        guard let u = url(n) else { return nil }
        let img = NSWorkspace.shared.icon(forFile: u.path)
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 96, pixelsHigh: 96, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return nil }
        NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        img.draw(in: NSRect(x: 0, y: 0, width: 96, height: 96)); NSGraphicsContext.restoreGraphicsState()
        return rep.representation(using: .png, properties: [:])?.base64EncodedString()
    }
    nonisolated(unsafe) static var sent = Set<String>()
    /** icons the hub has not got yet */
    static func pending() -> [String: String] {
        var o: [String: String] = [:]
        for n in Set(names + running()) where !sent.contains(n) { if let i = icon(n) { o[n] = i }; sent.insert(n) }
        return o
    }
    static func open(_ n: String) {
        if let u = url(n) { NSWorkspace.shared.openApplication(at: u, configuration: NSWorkspace.OpenConfiguration()) { _, _ in } }
        else { _ = PhoneLink.run("/usr/bin/open", ["-a", n]) }
    }
    static func quit(_ n: String) { NSWorkspace.shared.runningApplications.first { $0.localizedName == n }?.terminate() }
}

// MARK: - the Mac's own switches, for the phone to see and flip
enum MacState {
    nonisolated(unsafe) static var awake: Process?
    static let blue = ["/opt/homebrew/bin/blueutil"].first { FileManager.default.isExecutableFile(atPath: $0) }
    static func read() -> [String: Any] {
        var t: [String: Any] = [:]
        for (k, v) in quick() { t[k] = v }
        if let b = blue { t["bt"] = PhoneLink.run(b, ["-p"], timeout: 3).trimmingCharacters(in: .whitespacesAndNewlines) == "1" }
        t["awake"] = awake?.isRunning ?? false
        t["dock"] = Dock.names; t["run"] = Dock.running(); t["apps"] = Dock.installed()
        return t
    }
    /** the cheap ones, read in-process (no scripts): checked every second so changes made on the Mac show at once */
    static func quick() -> [String: AnyHashable] {
        var t: [String: AnyHashable] = [:]
        t["wifi"] = CWWiFiClient.shared().interface()?.powerOn() ?? false
        t["dark"] = UserDefaults(suiteName: ".GlobalPreferences")?.string(forKey: "AppleInterfaceStyle") == "Dark"
        if let (v, m) = volume() { t["vol"] = v; t["mute"] = m }
        if let b = Bright.get() { t["bri"] = Int((b * 100).rounded()) }
        return t
    }
    static func volume() -> (Int, Bool)? {
        var dev = AudioObjectID(0); var size = UInt32(MemoryLayout<AudioObjectID>.size)
        var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &a, 0, nil, &size, &dev) == noErr else { return nil }
        var vol = Float32(0); size = UInt32(MemoryLayout<Float32>.size)
        a = AudioObjectPropertyAddress(mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume, mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)
        guard AudioObjectGetPropertyData(dev, &a, 0, nil, &size, &vol) == noErr else { return nil }
        var mute = UInt32(0); size = UInt32(MemoryLayout<UInt32>.size)
        a = AudioObjectPropertyAddress(mSelector: kAudioDevicePropertyMute, mScope: kAudioDevicePropertyScopeOutput, mElement: kAudioObjectPropertyElementMain)
        _ = AudioObjectGetPropertyData(dev, &a, 0, nil, &size, &mute)
        return (Int((vol * 100).rounded()), mute != 0)
    }
    static func set(_ k: String, _ on: Bool) {
        switch k {
        case "wifi": _ = PhoneLink.run("/usr/sbin/networksetup", ["-setairportpower", "en0", on ? "on" : "off"])
        case "bt": if let b = blue { _ = PhoneLink.run(b, ["-p", on ? "1" : "0"]) }
        case "dark": _ = MacControl.osa("tell application \"System Events\" to tell appearance preferences to set dark mode to \(on)")
        case "awake":
            if on, !(awake?.isRunning ?? false) { let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/caffeinate"); p.arguments = ["-di"]; try? p.run(); awake = p }
            if !on { awake?.terminate(); awake = nil }
        case "mute": _ = MacControl.osa("set volume output muted \(on)")
        default: break
        }
    }
}

// MARK: - desktop widget: your phone's battery, what it plays, and quick controls, on the desktop
/** digits drawn as a 5x7 dot matrix (Nothing's look, no font needed) */
struct DotDigits: View {
    let text: String; var dot: CGFloat = 3.2; var color: Color = .white
    static let glyphs: [Character: [String]] = [
        "0": ["01110","10001","10011","10101","11001","10001","01110"], "1": ["00100","01100","00100","00100","00100","00100","01110"],
        "2": ["01110","10001","00001","00010","00100","01000","11111"], "3": ["11110","00001","00001","01110","00001","00001","11110"],
        "4": ["00010","00110","01010","10010","11111","00010","00010"], "5": ["11111","10000","11110","00001","00001","10001","01110"],
        "6": ["00110","01000","10000","11110","10001","10001","01110"], "7": ["11111","00001","00010","00100","01000","01000","01000"],
        "8": ["01110","10001","10001","01110","10001","10001","01110"], "9": ["01110","10001","10001","01111","00001","00010","01100"],
        "-": ["00000","00000","00000","11111","00000","00000","00000"]]
    var body: some View {
        let chars = Array(text); let step = dot * 1.45
        Canvas { ctx, _ in
            for (ci, ch) in chars.enumerated() {
                guard let g = DotDigits.glyphs[ch] else { continue }
                for (r, row) in g.enumerated() { for (c, v) in row.enumerated() where v == "1" {
                    let x = CGFloat(ci) * step * 6 + CGFloat(c) * step, y = CGFloat(r) * step
                    ctx.fill(Path(ellipseIn: CGRect(x: x, y: y, width: dot, height: dot)), with: .color(color))
                } }
            }
        }.frame(width: CGFloat(chars.count) * dot * 1.45 * 6 - dot * 0.45, height: dot * 1.45 * 7 - dot * 0.45)
    }
}
/** a row of ten dots lit to the level */
struct DotRow: View {
    let level: Int?; var tint: Color = .white
    var body: some View {
        HStack(spacing: 0) { ForEach(0..<10, id: \.self) { k in Circle().fill(k < Int((Double(level ?? 0) / 10).rounded()) ? tint : Color.white.opacity(0.15)).frame(width: 5, height: 5); if k < 9 { Spacer(minLength: 2) } } }
    }
}
/** the phone app's widget, on the Mac's desktop: batteries as dot-matrix numbers, what plays, quick controls */
struct DeskWidget: View {
    @ObservedObject var hub = Hub.shared
    var phone: Device? { hub.others.first { $0.kind == "phone" && $0.online } }
    var playing: Device? { hub.others.first { $0.online && ($0.state?.playing ?? false) && !($0.state?.title ?? "").isEmpty } ?? phone.flatMap { ($0.state?.title ?? "").isEmpty ? nil : $0 } }
    func cell(_ t: Tile) -> some View {
        let low = (t.level ?? 100) <= 20 && !t.charging
        return VStack(alignment: .leading, spacing: 9) {
            HStack(alignment: .top) {
                Text(t.name.uppercased()).font(.system(size: 8.5, weight: .medium, design: .monospaced)).tracking(0.8).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                Spacer(minLength: 4)
                Image(systemName: t.symbol).font(.system(size: 13, weight: .medium)).foregroundStyle(.white)
            }
            HStack(alignment: .bottom, spacing: 4) {
                DotDigits(text: t.level.map { String($0) } ?? "--", dot: 3.3, color: low ? nothingRed : .white)
                if t.level != nil { Text("%").font(.system(size: 10, design: .monospaced)).foregroundStyle(.white.opacity(0.55)) }
                if t.charging { Image(systemName: "bolt.fill").font(.system(size: 11)).foregroundStyle(green) }
            }
            DotRow(level: t.level, tint: low ? nothingRed : t.charging ? green : .white)
        }
        .padding(11).frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.white.opacity(0.08)))
    }
    var body: some View {
        let tiles = Array(allTiles(hub).filter { $0.online }.prefix(4))
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 6) {
                Text("JELLSTRIP").font(.system(size: 11, weight: .semibold, design: .monospaced)).tracking(2.2).foregroundStyle(.white)
                Circle().fill(nothingRed).frame(width: 4.5, height: 4.5).offset(y: 3)
                Spacer()
                Circle().fill(hub.online ? green : .orange).frame(width: 6, height: 6)
            }
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) { ForEach(tiles) { cell($0) } }
            if let d = playing ?? phone {
                let st = d.state; let has = !(st?.title ?? "").isEmpty
                VStack(alignment: .leading, spacing: 3) {
                    Text(has ? ((st?.playing ?? false) ? "NOW PLAYING ON \(d.name.uppercased())" : "PAUSED") : "\(d.name.uppercased()) · IDLE")
                        .font(.system(size: 8.5, weight: .medium, design: .monospaced)).tracking(1).foregroundStyle((st?.playing ?? false) ? nothingRed : .white.opacity(0.55)).lineLimit(1)
                    if has { Text(st?.title ?? "").font(.system(size: 12.5, weight: .semibold)).foregroundStyle(.white).lineLimit(1) }
                }
                HStack(spacing: 6) {
                    Button { hub.control(d, "toggle") } label: { Image(systemName: (st?.playing ?? false) ? "pause.fill" : "play.fill").font(.system(size: 12, weight: .bold)).foregroundStyle(.black).frame(maxWidth: .infinity, minHeight: 30).background(Capsule().fill(.white)) }.buttonStyle(.plain)
                    Button { hub.control(d, "next") } label: { Image(systemName: "forward.fill").font(.system(size: 12)).foregroundStyle(.white).frame(maxWidth: .infinity, minHeight: 30).background(Capsule().fill(Color.white.opacity(0.12))) }.buttonStyle(.plain)
                    if let p = phone {
                        Button { hub.sendClipboard(p) } label: { Image(systemName: "doc.on.clipboard").font(.system(size: 12)).foregroundStyle(.white).frame(maxWidth: .infinity, minHeight: 30).background(Capsule().fill(Color.white.opacity(0.12))) }.buttonStyle(.plain).help("Send the clipboard to the phone")
                        Button { hub.control(p, "ring") } label: { Image(systemName: "bell.fill").font(.system(size: 12)).foregroundStyle(.white).frame(maxWidth: .infinity, minHeight: 30).background(Capsule().fill(Color.white.opacity(0.12))) }.buttonStyle(.plain).help("Ring the phone")
                    }
                }
            }
        }
        .padding(14).frame(width: 300, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Color.black))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Color.white.opacity(0.12), lineWidth: 0.6))
        .environment(\.colorScheme, .dark)
    }
}
@MainActor final class Desk {
    static var panel: NSPanel?
    static var on: Bool { get { UserDefaults.standard.object(forKey: "desk") as? Bool ?? true } set { UserDefaults.standard.set(newValue, forKey: "desk") } }
    static func apply() {
        if !on { panel?.orderOut(nil); return }
        if panel == nil {
            let p = NSPanel(contentRect: NSRect(x: 0, y: 0, width: 250, height: 120), styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
            p.level = NSWindow.Level(rawValue: Int(CGWindowLevelForKey(.desktopIconWindow)) + 1)
            p.collectionBehavior = [.canJoinAllSpaces, .stationary, .ignoresCycle]; p.isOpaque = false; p.backgroundColor = .clear; p.hasShadow = true
            p.isMovableByWindowBackground = true; p.hidesOnDeactivate = false
            let host = NSHostingView(rootView: DeskWidget()); p.contentView = host
            let f = UserDefaults.standard.string(forKey: "deskOrigin").map(NSPointFromString)
            p.setFrameOrigin(f ?? NSPoint(x: (NSScreen.main?.visibleFrame.minX ?? 0) + 24, y: (NSScreen.main?.visibleFrame.maxY ?? 800) - 260))
            NotificationCenter.default.addObserver(forName: NSWindow.didMoveNotification, object: p, queue: .main) { _ in UserDefaults.standard.set(NSStringFromPoint(p.frame.origin), forKey: "deskOrigin") }
            // grow/shrink with its content
            Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in Task { @MainActor in let s = host.fittingSize; if p.frame.size != s { let top = p.frame.maxY; p.setContentSize(s); p.setFrameOrigin(NSPoint(x: p.frame.minX, y: top - s.height)) } } }
            panel = p
        }
        panel?.orderFrontRegardless()
    }
}

// MARK: - what the phone (or TV) plays, in the Mac's own Now Playing (Control Center, media keys, AirPods)
@MainActor enum Mirror {
    static var target = ""; static var wired = false
    static func pick() -> Device? {
        Hub.shared.others.filter { $0.online && $0.kind != "web" && $0.kind != "mac" && !($0.state?.title ?? "").isEmpty }
            .sorted { (($0.state?.playing ?? false) ? 1 : 0, $0.kind == "phone" ? 1 : 0) > (($1.state?.playing ?? false) ? 1 : 0, $1.kind == "phone" ? 1 : 0) }.first
    }
    static func wire() {
        if wired { return }; wired = true
        let cc = MPRemoteCommandCenter.shared()
        func on(_ c: MPRemoteCommand, _ cmd: String) { c.isEnabled = true; c.addTarget { _ in send(cmd); return .success } }
        on(cc.togglePlayPauseCommand, "toggle"); on(cc.playCommand, "play"); on(cc.pauseCommand, "pause")
        on(cc.nextTrackCommand, "next"); on(cc.previousTrackCommand, "prev")
        cc.changePlaybackPositionCommand.isEnabled = true
        cc.changePlaybackPositionCommand.addTarget { e in
            if let e = e as? MPChangePlaybackPositionCommandEvent { Task { @MainActor in _ = await Hub.shared.send(target, ["type": "ctl", "cmd": "seek", "t": e.positionTime]) } }
            return .success
        }
    }
    static func send(_ cmd: String) { let t = target; Task { @MainActor in _ = await Hub.shared.send(t, ["type": "ctl", "cmd": cmd]) } }
    static func update() {
        let c = MPNowPlayingInfoCenter.default()
        guard let d = pick(), let st = d.state else {
            if !target.isEmpty { c.nowPlayingInfo = nil; c.playbackState = .stopped; target = "" }
            return
        }
        wire(); target = d.id
        let by = st.author ?? ""
        c.nowPlayingInfo = [MPMediaItemPropertyTitle: st.title ?? "", MPMediaItemPropertyArtist: (by.isEmpty ? "" : by + " · ") + "on " + d.name,
                            MPMediaItemPropertyPlaybackDuration: st.dur ?? 0, MPNowPlayingInfoPropertyElapsedPlaybackTime: st.t ?? 0,
                            MPNowPlayingInfoPropertyPlaybackRate: (st.playing ?? false) ? 1.0 : 0.0]
        c.playbackState = (st.playing ?? false) ? .playing : .paused
    }
}


// MARK: - the phone, from the Mac: its screen (scrcpy), quick toggles, and its notifications
@MainActor final class PhoneLink: ObservableObject {
    static let shared = PhoneLink()
    @Published var toggles: [String: Bool] = [:]
    @Published var status = ""
    @Published var volume: Double = 0.5
    @Published var dropping = false
    var volMax = 15.0
    let adb = "/opt/homebrew/bin/adb", scrcpy = "/opt/homebrew/bin/scrcpy"
    var known = ""
    var serial: String? {
        if !known.isEmpty { return known }
        return Hub.shared.devices.first { $0.kind == "phone" && ($0.lan ?? "").hasPrefix("192.168.") }.map { ($0.lan ?? "") + ":5555" }
            ?? Hub.shared.devices.first { $0.kind == "phone" && !($0.lan ?? "").isEmpty }.map { ($0.lan ?? "") + ":5555" }
    }
    nonisolated static func run(_ exe: String, _ args: [String], timeout: Double = 8) -> String {
        let p = Process(); p.executableURL = URL(fileURLWithPath: exe); p.arguments = args
        let o = Pipe(); p.standardOutput = o; p.standardError = o
        guard (try? p.run()) != nil else { return "" }
        DispatchQueue.global().asyncAfter(deadline: .now() + timeout) { if p.isRunning { p.terminate() } }
        let d = o.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit(); return String(data: d, encoding: .utf8) ?? ""
    }
    var ready: Bool { FileManager.default.isExecutableFile(atPath: adb) && FileManager.default.isExecutableFile(atPath: scrcpy) }
    /** connect to the phone over Wi-Fi (the first time, the phone asks "Allow debugging?" — tap Always allow) */
    func connect() async -> String? {
        let adb = self.adb, k = known
        var stale = k.isEmpty
        if !stale { stale = !(await Task.detached { PhoneLink.run(adb, ["-s", k, "get-state"], timeout: 3) }.value).contains("device") }
        if ready, stale {
            // a phone adb already has (the phone's hotspot or mobile address in the hub must not win over it)
            let list = await Task.detached { PhoneLink.run(adb, ["devices"], timeout: 4) }.value
            known = list.split(separator: "\n").first { $0.hasSuffix("\tdevice") && $0.contains(":5555") }.map { String($0.split(separator: "\t")[0]) } ?? ""
            // not on the same Wi-Fi (phone on cellular, Mac elsewhere or on the phone's hotspot): reach it over Tailscale
            if known.isEmpty, let ph = Hub.shared.devices.first(where: { $0.kind == "phone" }) {
                for ip in [ph.lan ?? "", ph.ts ?? ""] where !ip.isEmpty {
                    let r = await Task.detached { PhoneLink.run(adb, ["connect", ip + ":5555"], timeout: 6) }.value
                    if r.contains("connected"), (await Task.detached { PhoneLink.run(adb, ["-s", ip + ":5555", "get-state"], timeout: 4) }.value).contains("device") { known = ip + ":5555"; break }
                }
            }
        }
        guard ready, let s = serial else { status = ready ? "Phone not found on Wi-Fi" : "Installing the phone tools…"; return nil }
        let state = await Task.detached { PhoneLink.run(adb, ["-s", s, "get-state"], timeout: 4) }.value
        if !state.contains("device") {
            let r = await Task.detached { PhoneLink.run(adb, ["connect", s], timeout: 8) }.value
            if r.contains("unauthorized") || r.contains("failed") || r.contains("refused") { status = r.contains("unauthorized") ? "Tap “Allow” on your phone" : "Phone isn’t accepting the Mac yet"; return nil }
        }
        known = s
        status = ""; return s
    }
    func shell(_ cmd: String) async -> String {
        guard let s = await connect() else { return "" }
        let adb = self.adb
        return await Task.detached { PhoneLink.run(adb, ["-s", s, "shell", cmd]) }.value
    }
    var refreshing = false
    func refresh() async {
        if refreshing { return }; refreshing = true; defer { refreshing = false }
        let tiles = Tiles.shared.shown.filter { !$0.state.isEmpty }
        // one round trip: each tile's state after a marker, then the media volume
        let cmd = tiles.map { "echo @@\($0.id); \($0.state) 2>/dev/null" }.joined(separator: "; ") + "; echo @@vol; cmd media_session volume --stream 3 --get; echo @@bri; settings get system screen_brightness"
        let out = await shell(cmd)
        var parts: [String: String] = [:]
        for chunk in out.components(separatedBy: "@@").dropFirst() {
            let lines = chunk.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: false)
            if let id = lines.first { parts[String(id).trimmingCharacters(in: .whitespaces)] = lines.count > 1 ? String(lines[1]) : "" }
        }
        if parts.isEmpty { return }
        var t: [String: Bool] = [:]
        for d in tiles { t[d.id] = d.isOn(parts[d.id] ?? "") }
        t["torch"] = Hub.shared.devices.first { $0.kind == "phone" }?.torch ?? false
        if let vo = parts["vol"], let r = vo.range(of: #"volume is (\d+) in range \[0\.\.(\d+)\]"#, options: .regularExpression) {
            let nums = vo[r].split(whereSeparator: { !$0.isNumber }).compactMap { Double($0) }
            if nums.count >= 3, Date().timeIntervalSince(volSetAt) > 3 { volMax = max(1, nums[2]); volume = nums[0] / volMax }
        }
        if let b = Double((parts["bri"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)), Date().timeIntervalSince(briSetAt) > 3 { bright = min(1, b / 255) }
        if t != toggles { toggles = t }
    }
    func flip(_ id: String) {
        guard let d = Tiles.shared.all.first(where: { $0.id == id }) else { return }
        let on = !(toggles[id] ?? false); toggles[id] = on
        Task {
            if id == "torch" { if let p = Hub.shared.devices.first(where: { $0.kind == "phone" }) { await Hub.shared.send(p.id, ["type": "ctl", "cmd": on ? "torchon" : "torchoff"]) } }
            else { _ = await shell(on ? d.on : d.off) }
            try? await Task.sleep(nanoseconds: 900_000_000); await refresh()
            try? await Task.sleep(nanoseconds: 2_000_000_000); await refresh()
        }
    }
    var mirror: Process?
    var keyMon: Any?
    func watchKeys() {
        if keyMon != nil { return }
        keyMon = NSEvent.addGlobalMonitorForEvents(matching: .keyDown) { e in
            guard e.modifierFlags.contains([.command, .shift]) else { return }
            let ch = e.charactersIgnoringModifiers?.lowercased() ?? ""
            Task { @MainActor in
                let pl = PhoneLink.shared
                guard let m = pl.mirror, m.isRunning, NSWorkspace.shared.frontmostApplication?.processIdentifier == m.processIdentifier else { return }
                switch ch {
                case "a": _ = await pl.shell("input keyevent 284")            // app drawer
                case "q": _ = await pl.shell("cmd statusbar expand-settings")  // quick settings
                case "l": _ = await pl.shell("input keyevent 26")             // lock
                case "c": _ = await pl.shell("am start -a android.media.action.STILL_IMAGE_CAMERA")
                case "k": _ = await pl.shell("input keyevent 231")            // assistant
                default: break
                }
            }
        }
    }
    func screen() {
        if let m = mirror, m.isRunning {
            NSRunningApplication(processIdentifier: m.processIdentifier)?.activate(options: [.activateAllWindows])
            return
        }
        Task {
            guard let s = await connect() else { return }
            let name = Hub.shared.devices.first { $0.kind == "phone" }?.name ?? "Phone"
            let p = Process(); p.executableURL = URL(fileURLWithPath: scrcpy)
            // smooth over Wi-Fi: H.265 at up to 1920px, 60 fps, a small buffer to soak up jitter; Metal drawing; the phone's
            // own screen stays on (fingerprint unlock works) — ⌘O turns it off, ⌘⇧O back on
            p.arguments = ["-s", s, "--window-title", name, "--stay-awake", "--video-codec", "h265", "--max-size", "1920", "--video-bit-rate", "10M",
                           "--max-fps", "60", "--video-buffer", "30", "--render-driver", "metal", "--audio-buffer", "200", "--audio-output-buffer", "10",
                           "--mouse", UserDefaults.standard.string(forKey: "pointer") ?? "sdk",
                           "--window-height", "880", "--push-target", "/sdcard/Download/", "--shortcut-mod", "lalt,lsuper"]
            p.environment = ["PATH": "/opt/homebrew/bin:/usr/bin:/bin", "ADB": adb]
            let log = FileManager.default.urls(for: .libraryDirectory, in: .userDomainMask)[0].appendingPathComponent("Logs/JellsTrip-mirror.log")
            FileManager.default.createFile(atPath: log.path, contents: nil); let fh = try? FileHandle(forWritingTo: log)
            let out = Pipe(); p.standardOutput = out; p.standardError = out; mirror = p; watchKeys()
            if (UserDefaults.standard.string(forKey: "pointer") ?? "sdk") == "sdk" { Swipes.start(serial: s, adb: adb) }
            _ = AXIsProcessTrustedWithOptions([kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary)
            let phoneId = Hub.shared.devices.first { $0.kind == "phone" }?.id
            // a file dropped on the phone window: tell the phone so it shows up in its Files/Photos with a notification
            out.fileHandleForReading.readabilityHandler = { h in
                let d = h.availableData; if d.isEmpty { h.readabilityHandler = nil; try? fh?.close(); return }
                fh?.write(d)
                for line in (String(data: d, encoding: .utf8) ?? "").split(separator: "\n") where line.contains(": 1 file pushed") {
                    let path = String(line[..<line.range(of: ": 1 file pushed")!.lowerBound]), name = (path as NSString).lastPathComponent
                    if name == "scrcpy-server" { continue }
                    Task { @MainActor in
                        Hub.shared.busy = "\(name) sent to phone"; Hub.shared.clearBusy()
                        Banners.shared.show(BannerItem(kind: "info", icon: "iphone.and.arrow.forward", title: name, subtitle: "Sent to your phone", body: "In Downloads on the phone"))
                        if let ph = phoneId { await Hub.shared.send(ph, ["type": "share", "what": "pushed", "name": name, "path": "/storage/emulated/0/Download/" + name]) }
                    }
                }
            }
            try? p.run()
        }
    }
    func screenshot() {
        Task {
            guard let s = await connect() else { return }
            let dest = FileManager.default.urls(for: .desktopDirectory, in: .userDomainMask)[0].appendingPathComponent("Phone \(Int(Date().timeIntervalSince1970)).png")
            let adb = self.adb
            _ = await Task.detached { PhoneLink.run("/bin/sh", ["-c", "'\(adb)' -s \(s) exec-out screencap -p > '\(dest.path)'"], timeout: 15) }.value
            NSWorkspace.shared.activateFileViewerSelecting([dest])
        }
    }
    func lock() { Task { _ = await shell("input keyevent 26") } }
    // the phone's sound on the Mac's speakers, over Wi-Fi (the phone goes quiet while it's on)
    @Published var audioOn = false
    var audioProc: Process?
    func setAudio(_ on: Bool) {
        if !on { audioProc?.terminate(); audioProc = nil; audioOn = false; return }
        if let p = audioProc, p.isRunning { audioOn = true; return }
        Task {
            guard let s = await connect() else { return }
            let p = Process(); p.executableURL = URL(fileURLWithPath: scrcpy)
            p.arguments = ["-s", s, "--no-video", "--no-window", "--no-control", "--audio-bit-rate", "160K", "--audio-buffer", "200", "--audio-output-buffer", "10"]
            p.environment = ["PATH": "/opt/homebrew/bin:/usr/bin:/bin", "ADB": adb]
            p.standardOutput = FileHandle.nullDevice; p.standardError = FileHandle.nullDevice
            p.terminationHandler = { _ in Task { @MainActor in PhoneLink.shared.audioOn = false; PhoneLink.shared.audioProc = nil } }
            try? p.run(); audioProc = p; audioOn = true
            Banners.shared.show(BannerItem(kind: "info", icon: "hifispeaker.fill", title: "Phone audio on this Mac", subtitle: "JellsTrip", body: "Your phone’s sound now plays here"))
        }
    }
    var clipProc: Process?
    var fromPhoneUntil = Date.distantPast
    func keepClipBridge() {
        Task {
            if let p = clipProc, p.isRunning { return }
            guard Hub.shared.clipSync, let s = await connect() else { return }
            let p = Process(); p.executableURL = URL(fileURLWithPath: scrcpy)
            p.arguments = ["-s", s, "--no-video", "--no-audio", "--no-window"]
            p.environment = ["PATH": "/opt/homebrew/bin:/usr/bin:/bin", "ADB": adb]
            let out = Pipe(); p.standardOutput = out; p.standardError = out
            out.fileHandleForReading.readabilityHandler = { h in
                let d0 = h.availableData; if d0.isEmpty { h.readabilityHandler = nil; return }
                let t = String(data: d0, encoding: .utf8) ?? ""
                if t.contains("Device clipboard copied") { Task { @MainActor in PhoneLink.shared.fromPhoneUntil = Date().addingTimeInterval(2); Hub.shared.busy = "Copied from your phone"; Hub.shared.clearBusy() } }
            }
            try? p.run(); clipProc = p
        }
    }
    @Published var bright: Double = 0.5
    var briTask: Task<Void, Never>?
    var briSetAt = Date.distantPast
    func setBright(_ v: Double) {
        bright = v; briTask?.cancel(); briSetAt = Date()
        briTask = Task { try? await Task.sleep(nanoseconds: 120_000_000); if Task.isCancelled { return }; _ = await shell("settings put system screen_brightness_mode 0; cmd display set-brightness \(String(format: "%.3f", max(0.01, v)))") }
    }
    var volTask: Task<Void, Never>?
    var volSetAt = Date.distantPast
    func setVolume(_ v: Double) {
        volume = v; volTask?.cancel(); volSetAt = Date()
        let n = Int((v * volMax).rounded())
        volTask = Task { try? await Task.sleep(nanoseconds: 120_000_000); if Task.isCancelled { return }; _ = await shell("cmd media_session volume --stream 3 --set \(n)") }
    }
}
struct PhoneSection: View {
    @ObservedObject var pl = PhoneLink.shared
    @ObservedObject var hub = Hub.shared
    @ObservedObject var tl = Tiles.shared
    var phone: Device? { hub.others.first { $0.kind == "phone" && $0.online } }
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if let d = phone {
                if let st = d.state, let t = st.title, !t.isEmpty {
                    HStack(spacing: 10) {
                        Image(systemName: "music.note").font(.system(size: 14, weight: .semibold)).frame(width: 34, height: 34)
                            .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(Color.primary.opacity(0.08)))
                        VStack(alignment: .leading, spacing: 1) {
                            Text(t).font(.system(size: 12.5, weight: .semibold)).lineLimit(1)
                            Text([st.author ?? "", st.app ?? ""].filter { !$0.isEmpty }.joined(separator: " · ")).font(.system(size: 10.5)).foregroundStyle(.secondary).lineLimit(1)
                        }
                        Spacer()
                        RoundToggle(symbol: "backward.fill", size: 28) { hub.control(d, "prev") }
                        RoundToggle(symbol: (st.playing ?? false) ? "pause.fill" : "play.fill", size: 32) { hub.control(d, "toggle") }
                        RoundToggle(symbol: "forward.fill", size: 28) { hub.control(d, "next") }
                    }
                }
                VStack(spacing: 8) {
                    CapsuleSlider(symbol: "speaker.wave.2.fill", value: pl.volume) { pl.setVolume($0) }
                    CapsuleSlider(symbol: "sun.max.fill", value: pl.bright) { pl.setBright($0) }
                }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 5), spacing: 10) {
                ForEach(tl.shown) { t in
                    RoundToggle(symbol: t.icon, label: t.title, on: pl.toggles[t.id] ?? false) { pl.flip(t.id) }
                }
            }
            HStack(spacing: 8) {
                Button { pl.screen() } label: {
                    Label("Phone screen", systemImage: "iphone.gen3").font(.system(size: 11.5, weight: .semibold)).foregroundStyle(.black)
                        .padding(.horizontal, 12).padding(.vertical, 7).background(Capsule().fill(green))
                }.buttonStyle(.plain)
                RoundToggle(symbol: pl.audioOn ? "hifispeaker.fill" : "hifispeaker", on: pl.audioOn, size: 30) { pl.setAudio(!pl.audioOn) }.help("Play your phone’s sound on this Mac")
                RoundToggle(symbol: "camera.viewfinder", size: 30) { pl.screenshot() }.help("Screenshot of the phone")
                RoundToggle(symbol: "lock.fill", size: 30) { pl.lock() }.help("Lock / wake the phone")
                if let d = phone { RoundToggle(symbol: "bell.fill", size: 30) { hub.control(d, "ring") }.help("Ring my phone") }
                Spacer(minLength: 0)
                Menu {
                    Text("In the phone window")
                    Text("⌘H  Home      ⌘B  Back      ⌘S  Recent apps")
                    Text("⌘⇧A  App drawer      ⌘N  Notifications      ⌘⇧Q  Quick settings")
                    Text("⌘↑ ⌘↓  Volume      ⌘P  Power      ⌘⇧L  Lock")
                    Text("⌘O  Phone screen off      ⌘⇧O  on      ⌘V  Paste")
                    Text("⌘⇧C  Camera      ⌘⇧K  Assistant      ⌘F  Full screen")
                    Divider()
                    Button((UserDefaults.standard.string(forKey: "pointer") ?? "sdk") == "uhid" ? "✓ Trackpad as mouse" : "Trackpad as mouse") { UserDefaults.standard.set("uhid", forKey: "pointer") }
                    Button((UserDefaults.standard.string(forKey: "pointer") ?? "sdk") == "sdk" ? "✓ Trackpad as touch" : "Trackpad as touch") { UserDefaults.standard.set("sdk", forKey: "pointer") }
                    Divider()
                    Button("Edit tiles…") { Tiles.edit() }
                } label: { Image(systemName: "ellipsis").font(.system(size: 12, weight: .bold)).frame(width: 30, height: 30).background(Circle().fill(Color.primary.opacity(0.09))) }
                    .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize().help("Shortcuts, trackpad and tiles")
            }
            if !pl.status.isEmpty { Text(pl.status).font(.system(size: 10)).foregroundColor(.orange).lineLimit(1) }
        }
        .task { await pl.refresh() }
        .onDrop(of: [.fileURL], isTargeted: $pl.dropping) { items in
            guard let d = phone else { return false }
            var urls: [URL] = []; let g = DispatchGroup()
            for it in items { g.enter(); _ = it.loadObject(ofClass: URL.self) { u, _ in if let u { urls.append(u) }; g.leave() } }
            g.notify(queue: .main) { hub.sendFiles(d, urls) }
            return true
        }
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(green, lineWidth: pl.dropping ? 2 : 0).padding(-8))
    }
}
struct NotifRow: View {
    @ObservedObject var b: BannerItem
    @FocusState var typing: Bool
    var app: String { b.subtitle.components(separatedBy: " · ").first ?? "" }
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Text(app.uppercased()).font(.system(size: 9, weight: .semibold)).tracking(0.5).foregroundStyle(.secondary).lineLimit(1)
                if b.since > 0 { Text(Date(timeIntervalSince1970: b.since / 1000), style: .relative).font(.system(size: 9)).foregroundStyle(.tertiary).lineLimit(1) }
                Spacer()
                if b.hover || b.expanded {
                    Button { close() } label: { Image(systemName: "xmark").font(.system(size: 8, weight: .bold)).frame(width: 18, height: 18).background(Circle().fill(Color.primary.opacity(0.12))) }
                        .buttonStyle(.plain).help("Clear")
                }
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(b.title).font(.system(size: 12, weight: .semibold)).lineLimit(b.expanded ? 3 : 1)
                if !b.body.isEmpty { Text(b.body).font(.system(size: 11.5)).lineLimit(b.expanded ? nil : 2).fixedSize(horizontal: false, vertical: true).textSelection(.enabled) }
            }.contentShape(Rectangle()).onTapGesture { withAnimation(.easeOut(duration: 0.15)) { b.expanded.toggle() }; if b.expanded && b.replyIndex >= 0 { b.replying = true; typing = true } }
            if b.expanded {
                if b.replyIndex >= 0 {
                    HStack(spacing: 6) {
                        TextField("Reply…", text: $b.reply).textFieldStyle(.plain).font(.system(size: 12)).focused($typing).onSubmit { send() }
                            .padding(.horizontal, 10).padding(.vertical, 6).background(Capsule().fill(Color.primary.opacity(0.08)))
                        Button { send() } label: { Image(systemName: "arrow.up").font(.system(size: 11, weight: .bold)).foregroundStyle(.white).frame(width: 24, height: 24).background(Circle().fill(b.reply.isEmpty ? Color.gray.opacity(0.5) : green)) }
                            .buttonStyle(.plain).disabled(b.reply.isEmpty)
                    }
                }
                let acts = b.actions.enumerated().filter { !$0.element.lowercased().contains("reply") }
                if !acts.isEmpty {
                    HStack(spacing: 6) {
                        ForEach(acts, id: \.offset) { i, t in
                            Button(t) { Banners.shared.press(b, i); close() }.buttonStyle(.plain).font(.system(size: 11, weight: .medium))
                                .padding(.horizontal, 10).padding(.vertical, 5).background(Capsule().fill(Color.primary.opacity(0.08)))
                        }
                    }
                }
            }
        }
        .padding(11).background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.primary.opacity(b.expanded ? 0.09 : 0.05)))
        .onHover { b.hover = $0 }
    }
    func close() { Banners.shared.act(b, "dismiss"); Hub.shared.notifs.removeAll { $0 === b } }
    func send() { guard !b.reply.isEmpty else { return }; Banners.shared.act(b, "reply", text: b.reply); b.replying = false; b.reply = ""; Hub.shared.notifs.removeAll { $0 === b } }
}


func symbolFor(_ kind: String, _ name: String = "") -> String {
    let n = name.lowercased()
    if n.contains("airpods pro") { return "airpodspro" }; if n.contains("airpods") { return "airpods" }
    if n.contains("buds") || n.contains("cmf") { return "earbuds" }
    return ["phone": "iphone.gen3", "mac": "laptopcomputer", "tv": "tv", "watch": "applewatch", "headphones": "headphones", "speaker": "hifispeaker",
            "car": "car.fill", "keyboard": "keyboard", "mouse": "computermouse", "input": "keyboard", "computer": "desktopcomputer", "web": "globe"][kind] ?? "dot.radiowaves.left.and.right"
}
struct BatteryRing: View {
    let symbol: String; let level: Int?; var charging = false; var size: CGFloat = 58
    var color: Color { guard let l = level else { return .secondary }; return charging ? green : l <= 20 ? .red : l <= 35 ? .orange : green }
    var body: some View {
        ZStack {
            Circle().stroke(Color.primary.opacity(0.12), lineWidth: size * 0.09)
            if let l = level { Circle().trim(from: 0, to: CGFloat(l) / 100).stroke(color, style: StrokeStyle(lineWidth: size * 0.09, lineCap: .round)).rotationEffect(.degrees(-90)) }
            Image(systemName: symbol).font(.system(size: size * 0.36, weight: .medium))
            if charging { Image(systemName: "bolt.fill").font(.system(size: size * 0.2)).foregroundColor(green).offset(x: size * 0.36, y: -size * 0.36) }
        }.frame(width: size, height: size)
    }
}
struct Tile: Identifiable { let id: String; let name: String; let symbol: String; let level: Int?; let charging: Bool; let host: String; let online: Bool }
@MainActor func allTiles(_ hub: Hub) -> [Tile] {
    var t: [Tile] = []
    let devs = hub.devices.filter { $0.kind != "web" && ($0.online || $0.id == hub.myId) }
    for d in devs.sorted(by: { ($0.id == hub.myId ? 0 : $0.kind == "phone" ? 1 : 2) < ($1.id == hub.myId ? 0 : $1.kind == "phone" ? 1 : 2) }) {
        t.append(Tile(id: d.id, name: d.id == hub.myId ? "This Mac" : d.name, symbol: symbolFor(d.kind, d.name), level: d.bat?.l, charging: d.bat?.c ?? false, host: "", online: d.online))
        for (i, a) in (d.acc ?? []).enumerated() {
            t.append(Tile(id: d.id + "#\(i)", name: a.name ?? "", symbol: symbolFor(a.kind ?? "", a.name ?? ""), level: a.l, charging: a.c ?? false, host: d.id == hub.myId ? "Mac" : d.name, online: true))
        }
    }
    return t
}
struct DevicesGrid: View {
    @ObservedObject var hub = Hub.shared
    var columns = 4
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: columns), spacing: 14) {
            ForEach(allTiles(hub)) { t in
                VStack(spacing: 4) {
                    BatteryRing(symbol: t.symbol, level: t.level, charging: t.charging)
                    Text(t.level.map { "\($0)%" } ?? "—").font(.system(size: 14, weight: .semibold, design: .monospaced))
                    Text(t.name).font(.system(size: 10)).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
                }.help(t.host.isEmpty ? t.name : "\(t.name) · connected to \(t.host)").opacity(t.online ? 1 : 0.4)
            }
        }
    }
}

// MARK: - two-finger trackpad scrolls over the phone window -> real finger swipes on the phone (reels, stories, pages)
@MainActor enum Swipes {
    static var tap: CFMachPort?
    nonisolated(unsafe) static var tapRef: CFMachPort?
    static var sh: Process?; static var stdin: FileHandle?
    static var devW = 1260.0, devH = 2800.0
    static var dx = 0.0, dy = 0.0, startAt = Date(), startPt = CGPoint.zero, active = false
    static func start(serial: String, adb: String) {
        if sh == nil || !(sh?.isRunning ?? false) {
            let p = Process(); p.executableURL = URL(fileURLWithPath: adb); p.arguments = ["-s", serial, "shell"]
            let i = Pipe(); p.standardInput = i; p.standardOutput = FileHandle.nullDevice; p.standardError = FileHandle.nullDevice
            try? p.run(); sh = p; stdin = i.fileHandleForWriting
            let size = PhoneLink.run(adb, ["-s", serial, "shell", "wm size"], timeout: 4)
            if let r = size.range(of: #"(\d+)x(\d+)"#, options: .regularExpression) {
                let n = size[r].split(separator: "x").compactMap { Double($0) }; if n.count == 2 { devW = n[0]; devH = n[1] }
            }
        }
        if tap != nil { return }
        if !AXIsProcessTrusted() { MacControl.askAX() }
        let mask = CGEventMask(1 << CGEventType.scrollWheel.rawValue)
        tap = CGEvent.tapCreate(tap: .cgSessionEventTap, place: .headInsertEventTap, options: .defaultTap, eventsOfInterest: mask, callback: { _, type, ev, _ in
            if type == .tapDisabledByTimeout || type == .tapDisabledByUserInput { if let t = Swipes.tapRef { CGEvent.tapEnable(tap: t, enable: true) }; return Unmanaged.passUnretained(ev) }
            let swallow = MainActor.assumeIsolated { Swipes.handle(ev) }
            return swallow ? nil : Unmanaged.passUnretained(ev)
        }, userInfo: nil)
        if let t = tap { tapRef = t; CFRunLoopAddSource(CFRunLoopGetMain(), CFMachPortCreateRunLoopSource(nil, t, 0), .commonModes); CGEvent.tapEnable(tap: t, enable: true) }
    }
    /** the phone window's picture on screen (top-left origin), below its title bar */
    static func windowRect() -> CGRect? {
        guard let m = PhoneLink.shared.mirror, m.isRunning,
              let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] else { return nil }
        for w in list where (w[kCGWindowOwnerPID as String] as? Int32) == m.processIdentifier && (w[kCGWindowLayer as String] as? Int) == 0 {
            if let b = w[kCGWindowBounds as String] as? [String: CGFloat] { return CGRect(x: b["X"] ?? 0, y: (b["Y"] ?? 0) + 28, width: b["Width"] ?? 0, height: (b["Height"] ?? 0) - 28) }
        }
        return nil
    }
    static var cur = CGPoint.zero, origin = CGPoint.zero, dragging = false
    nonisolated(unsafe) static let src = CGEventSource(stateID: .privateState)
    static func post(_ t: CGEventType, _ p: CGPoint) {
        guard let e = CGEvent(mouseEventSource: src, mouseType: t, mouseCursorPosition: p, mouseButton: .left) else { return }
        e.setIntegerValueField(.eventSourceUserData, value: 0x4A53); e.post(tap: .cgSessionEventTap)
    }
    static func lift() { post(.leftMouseUp, cur); dragging = false; CGWarpMouseCursorPosition(origin); CGAssociateMouseAndMouseCursorPosition(1) }
    /** two fingers on the trackpad = one finger on the phone: the scroll becomes a live press-drag-release in the phone window,
        so the phone sees a real touch at every frame and scrolls, flings and pages exactly as under a finger. true = swallow */
    static func handle(_ ev: CGEvent) -> Bool {
        guard ev.getIntegerValueField(.scrollWheelEventIsContinuous) != 0, let r = windowRect() else { return false }
        let phase = ev.getIntegerValueField(.scrollWheelEventScrollPhase), momentum = ev.getIntegerValueField(.scrollWheelEventMomentumPhase)
        if momentum != 0 { return dragging || r.contains(ev.location) }   // the Mac's glide: the phone flings by itself
        if !dragging {
            guard r.contains(ev.location), phase == 1 || phase == 2 else { return false }
            origin = ev.location; cur = origin; dragging = true; post(.leftMouseDown, cur)
        }
        let ns = NSEvent(cgEvent: ev); let k = (ns?.isDirectionInvertedFromDevice ?? true) ? 1.15 : -1.15
        let fx = (ns?.scrollingDeltaX ?? 0) * k, fy = (ns?.scrollingDeltaY ?? 0) * k
        let box = r.insetBy(dx: 3, dy: 3)
        var n = CGPoint(x: cur.x + fx, y: cur.y + fy)
        if !box.contains(n) {                                       // ran off the screen edge: let go and grab again, like a thumb
            post(.leftMouseUp, cur); cur = CGPoint(x: min(max(origin.x, box.minX), box.maxX), y: min(max(origin.y, box.minY), box.maxY)); post(.leftMouseDown, cur)
            n = CGPoint(x: min(max(cur.x + fx, box.minX), box.maxX), y: min(max(cur.y + fy, box.minY), box.maxY))
        }
        cur = n; post(.leftMouseDragged, cur)
        if phase == 4 || phase == 8 { lift() }
        return true
    }
}

// MARK: - quick tiles: a catalog plus your own; each knows how to read its real state on the phone
struct TileDef: Codable, Identifiable, Equatable {
    var id: String; var title: String; var icon: String; var on: String; var off: String; var state: String; var match: String = "nonzero"
    func isOn(_ out: String) -> Bool {
        let o = out.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if match.hasPrefix("eq:") { return o == String(match.dropFirst(3)).lowercased() }
        if match.hasPrefix("contains:") { return o.contains(String(match.dropFirst(9)).lowercased()) }
        if let n = Double(o) { return n != 0 }
        return ["true", "on", "yes", "enabled"].contains(o)
    }
}
let tileCatalog: [TileDef] = [
    TileDef(id: "wifi", title: "Wi-Fi", icon: "wifi", on: "svc wifi enable", off: "svc wifi disable", state: "settings get global wifi_on"),
    TileDef(id: "bt", title: "Bluetooth", icon: "dot.radiowaves.right", on: "svc bluetooth enable || cmd bluetooth_manager enable", off: "svc bluetooth disable || cmd bluetooth_manager disable", state: "settings get global bluetooth_on"),
    TileDef(id: "data", title: "Mobile data", icon: "antenna.radiowaves.left.and.right", on: "svc data enable", off: "svc data disable", state: "settings list global | grep -cE '^mobile_data[0-9]+=1'"),
    TileDef(id: "plane", title: "Airplane", icon: "airplane", on: "cmd connectivity airplane-mode enable", off: "cmd connectivity airplane-mode disable", state: "settings get global airplane_mode_on"),
    TileDef(id: "dnd", title: "Do Not Disturb", icon: "moon.fill", on: "cmd notification set_dnd priority", off: "cmd notification set_dnd off", state: "settings get global zen_mode"),
    TileDef(id: "torch", title: "Torch", icon: "flashlight.on.fill", on: "", off: "", state: ""),
    TileDef(id: "loc", title: "Location", icon: "location.fill", on: "cmd location set-location-enabled true", off: "cmd location set-location-enabled false", state: "settings get secure location_mode"),
    TileDef(id: "saver", title: "Battery saver", icon: "battery.25", on: "cmd power set-mode 1", off: "cmd power set-mode 0", state: "settings get global low_power"),
    TileDef(id: "dark", title: "Dark theme", icon: "circle.lefthalf.filled", on: "cmd uimode night yes", off: "cmd uimode night no", state: "cmd uimode night", match: "contains:yes"),
    TileDef(id: "rotate", title: "Auto-rotate", icon: "rotate.right", on: "settings put system accelerometer_rotation 1", off: "settings put system accelerometer_rotation 0", state: "settings get system accelerometer_rotation"),
    TileDef(id: "silent", title: "Silent", icon: "bell.slash.fill", on: "cmd audio set-ringer-mode SILENT", off: "cmd audio set-ringer-mode NORMAL", state: "settings get global mode_ringer", match: "eq:0"),
    TileDef(id: "vibrate", title: "Vibrate", icon: "iphone.radiowaves.left.and.right", on: "cmd audio set-ringer-mode VIBRATE", off: "cmd audio set-ringer-mode NORMAL", state: "settings get global mode_ringer", match: "eq:1"),
    TileDef(id: "nfc", title: "NFC", icon: "wave.3.right", on: "svc nfc enable", off: "svc nfc disable", state: "dumpsys nfc | grep -m1 'mState='", match: "contains:on"),
    TileDef(id: "awake", title: "Stay awake", icon: "sun.max.fill", on: "settings put global stay_on_while_plugged_in 7", off: "settings put global stay_on_while_plugged_in 0", state: "settings get global stay_on_while_plugged_in"),
    TileDef(id: "hotspot", title: "Hotspot", icon: "personalhotspot", on: "CLASSPATH=/data/local/tmp/jt-tether.dex app_process / Tether on", off: "CLASSPATH=/data/local/tmp/jt-tether.dex app_process / Tether off", state: "dumpsys tethering | grep -c -E '^ +[a-z_0-9]+ - TetheredState'"),
]
@MainActor final class Tiles: ObservableObject {
    static let shared = Tiles()
    @Published var enabled: [String] = UserDefaults.standard.stringArray(forKey: "tiles") ?? ["wifi", "bt", "data", "plane", "dnd", "torch", "loc", "saver"]
    @Published var custom: [TileDef] = (try? JSONDecoder().decode([TileDef].self, from: UserDefaults.standard.data(forKey: "customTiles") ?? Data())) ?? []
    @Published var nTitle = ""; @Published var nIcon = "bolt.fill"; @Published var nOn = ""; @Published var nOff = ""; @Published var nState = ""; @Published var nMatch = "nonzero"
    var all: [TileDef] { tileCatalog + custom }
    var shown: [TileDef] { enabled.compactMap { id in all.first { $0.id == id } } }
    func save() { UserDefaults.standard.set(enabled, forKey: "tiles"); UserDefaults.standard.set(try? JSONEncoder().encode(custom), forKey: "customTiles"); Task { await PhoneLink.shared.refresh() } }
    func toggle(_ id: String) { if let i = enabled.firstIndex(of: id) { enabled.remove(at: i) } else { enabled.append(id) }; save() }
    func move(_ id: String, _ by: Int) { guard let i = enabled.firstIndex(of: id) else { return }; let j = max(0, min(enabled.count - 1, i + by)); enabled.swapAt(i, j); save() }
    func addCustom() {
        guard !nTitle.isEmpty, !nOn.isEmpty else { return }
        let t = TileDef(id: "c" + String(Int(Date().timeIntervalSince1970)), title: nTitle, icon: nIcon.isEmpty ? "bolt.fill" : nIcon, on: nOn, off: nOff.isEmpty ? nOn : nOff, state: nState, match: nMatch.isEmpty ? "nonzero" : nMatch)
        custom.append(t); enabled.append(t.id); nTitle = ""; nOn = ""; nOff = ""; nState = ""; save()
    }
    func remove(_ id: String) { custom.removeAll { $0.id == id }; enabled.removeAll { $0 == id }; save() }
    static var window: NSWindow?
    static func edit() {
        if window == nil {
            let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 460, height: 620), styleMask: [.titled, .closable, .resizable], backing: .buffered, defer: false)
            w.title = "Phone tiles"; w.contentView = NSHostingView(rootView: TilesEditor()); w.isReleasedWhenClosed = false; w.center(); window = w
        }
        NSApp.activate(ignoringOtherApps: true); window?.makeKeyAndOrderFront(nil)
    }
}
struct TilesEditor: View {
    @ObservedObject var t = Tiles.shared
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Tiles shown in the menu, in this order").font(.headline)
                ForEach(t.all) { d in
                    let on = t.enabled.contains(d.id)
                    HStack(spacing: 10) {
                        Image(systemName: d.icon).frame(width: 22)
                        Text(d.title)
                        if d.id.hasPrefix("c") { Text("custom").font(.caption).foregroundStyle(.secondary) }
                        Spacer()
                        if on {
                            Button { t.move(d.id, -1) } label: { Image(systemName: "arrow.up") }.buttonStyle(.borderless)
                            Button { t.move(d.id, 1) } label: { Image(systemName: "arrow.down") }.buttonStyle(.borderless)
                        }
                        if d.id.hasPrefix("c") { Button { t.remove(d.id) } label: { Image(systemName: "trash") }.buttonStyle(.borderless) }
                        Button(on ? "Shown" : "Add") { t.toggle(d.id) }.buttonStyle(.bordered).tint(on ? green : nil)
                    }.padding(.vertical, 2)
                }
                Divider()
                Text("Make your own tile").font(.headline)
                Text("Any phone setting or action you can run as a command. Tapping runs the on or off command; the state command tells whether it’s on.").font(.caption).foregroundStyle(.secondary)
                TextField("Name", text: $t.nTitle)
                TextField("Icon (SF Symbol name, e.g. bolt.fill)", text: $t.nIcon)
                TextField("Command to turn on (e.g. svc wifi enable)", text: $t.nOn)
                TextField("Command to turn off (empty = same as on, for one-shot actions)", text: $t.nOff)
                TextField("Command that prints the state (optional)", text: $t.nState)
                TextField("On when the state is… (nonzero, eq:VALUE or contains:TEXT)", text: $t.nMatch)
                Button("Add tile") { t.addCustom() }.buttonStyle(.borderedProminent).tint(green)
            }.textFieldStyle(.roundedBorder).padding(20)
        }.frame(minWidth: 440, minHeight: 500)
    }
}
// MARK: - menu bar
final class DropView: NSView {
    var onDrop: ([URL]) -> Void = { _ in }
    override init(frame: NSRect) { super.init(frame: frame); registerForDraggedTypes([.fileURL]) }
    required init?(coder: NSCoder) { fatalError() }
    override func hitTest(_ p: NSPoint) -> NSView? { nil }   // clicks go to the button underneath
    override func draggingEntered(_ s: NSDraggingInfo) -> NSDragOperation { .copy }
    override func performDragOperation(_ s: NSDraggingInfo) -> Bool {
        let urls = (s.draggingPasteboard.readObjects(forClasses: [NSURL.self], options: [.urlReadingFileURLsOnly: true]) as? [URL]) ?? []
        if !urls.isEmpty { onDrop(urls) }; return !urls.isEmpty
    }
}
final class AppDelegate: NSObject, NSApplicationDelegate, NSPopoverDelegate {
    var item: NSStatusItem!; let pop = NSPopover(); var pending: [URL] = []; var closedAt = Date.distantPast
    func popoverDidClose(_ n: Notification) { closedAt = Date() }
    func applicationDidFinishLaunching(_ n: Notification) {
        item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        if let b = item.button {
            b.image = NSImage(systemSymbolName: "dot.radiowaves.left.and.right", accessibilityDescription: "JellsTrip")
            b.action = #selector(toggle); b.target = self
            let dv = DropView(frame: b.bounds); dv.autoresizingMask = [.width, .height]; dv.onDrop = { [weak self] in self?.dropped($0) }; b.addSubview(dv)
        }
        pop.behavior = .transient; pop.animates = false; pop.delegate = self
        let hc = NSHostingController(rootView: Panel()); hc.sizingOptions = [.preferredContentSize]; pop.contentViewController = hc
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.callTick() } }
        Task { @MainActor in Hub.shared.start(); Desk.apply() }
    }
    @objc func toggle() {
        guard let b = item.button else { return }
        let restored = MainActor.assumeIsolated { () -> Bool in if Banners.shared.hiddenCall != nil { Banners.shared.restoreCall(); return true }; return false }
        if restored { return }
        // a click on the icon while open: the transient popover closes on mouse-down, so don't reopen it right away
        if pop.isShown { pop.performClose(nil) } else if Date().timeIntervalSince(closedAt) < 0.35 { return } else {
            NSApp.activate(ignoringOtherApps: true); pop.show(relativeTo: b.bounds, of: b, preferredEdge: .minY)
            Task { @MainActor in await PhoneLink.shared.refresh() }
            MainActor.assumeIsolated { Hub.shared.syncNotifs() }
            Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] t in MainActor.assumeIsolated {
                guard let self, self.pop.isShown else { t.invalidate(); return }
                Task { @MainActor in await PhoneLink.shared.refresh() } } }
        }
    }
    @MainActor func callTick() {
        guard let b = item.button else { return }
        if let c = Banners.shared.callItem {
            let s = max(0, Int(Date().timeIntervalSince1970 - (c.since > 0 ? c.since / 1000 : Date().timeIntervalSince1970)))
            b.image = NSImage(systemSymbolName: c.muted ? "phone.down.waves.left.and.right" : "phone.fill", accessibilityDescription: "On a call")
            b.contentTintColor = NSColor.systemGreen; b.imagePosition = .imageLeading
            b.title = String(format: " %d:%02d", s / 60, s % 60); item.length = NSStatusItem.variableLength
        } else if !b.title.isEmpty {
            b.title = ""; b.contentTintColor = nil; b.image = NSImage(systemSymbolName: "dot.radiowaves.left.and.right", accessibilityDescription: "JellsTrip"); item.length = NSStatusItem.squareLength
        }
    }
    // files dropped on the menu-bar icon: pick the device
    func dropped(_ urls: [URL]) {
        pending = urls
        let m = NSMenu(); let hdr = NSMenuItem(title: "Send \(urls.count == 1 ? urls[0].lastPathComponent : "\(urls.count) files") to", action: nil, keyEquivalent: ""); hdr.isEnabled = false; m.addItem(hdr)
        let devs = MainActor.assumeIsolated { Hub.shared.others.filter { $0.online && $0.can("share") } }
        if devs.isEmpty { let x = NSMenuItem(title: "No device online", action: nil, keyEquivalent: ""); x.isEnabled = false; m.addItem(x) }
        for d in devs { let it = NSMenuItem(title: d.name, action: #selector(pick(_:)), keyEquivalent: ""); it.representedObject = d.id; it.target = self; it.image = NSImage(systemSymbolName: d.symbol, accessibilityDescription: nil); m.addItem(it) }
        if let b = item.button { m.popUp(positioning: nil, at: NSPoint(x: 0, y: b.bounds.height + 4), in: b) }
    }
    @objc func pick(_ s: NSMenuItem) {
        guard let id = s.representedObject as? String else { return }
        let urls = pending
        MainActor.assumeIsolated { if let d = Hub.shared.devices.first(where: { $0.id == id }) { Hub.shared.sendFiles(d, urls) } }
    }
}

@main enum JellsTripMain {
    static let delegate = AppDelegate()
    static func main() {
        let app = NSApplication.shared
        app.delegate = delegate
        app.setActivationPolicy(.accessory)
        app.run()
    }
}
