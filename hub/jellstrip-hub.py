#!/usr/bin/env python3
"""JellsTrip hub: every device (phone, Mac, watch, TV, browser) on one channel.

Devices say hello once, then keep one long-poll open (that is their presence). Any device can send any other
a message: play, ctl (control), share (link / text / file / clip), notify. TVs are reached through adiyt-store's
Connect routes (their home screen + adi@tv). Shared files live a day.
Served by Caddy at https://yt.adi.arpa/hub/* (prefix stripped) and https://hub.adi.arpa/.
"""
import json, os, re, threading, time, urllib.parse, urllib.request
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

DATA = os.environ.get('DATA', '/data')
STORE = os.environ.get('STORE', 'http://adiyt-store:8099')
HUBF = os.path.join(DATA, 'devices.json'); DROP = os.path.join(DATA, 'drop')
OK_ID = re.compile(r'^[A-Za-z0-9_-]{6,64}$'); KINDS = ('phone', 'web', 'mac', 'watch', 'tv', 'car', 'speaker')
MAXFILE = 2 << 30
_cv = threading.Condition(); _lock = threading.Lock()
DEV = {}; INBOX = {}; VER = [0]; _n = [0]
TVS = {'at': 0, 'list': []}; TVST = {}   # tv ip -> {'state', 'at', 'ver'}

def ms(): return int(time.time() * 1000)
def jload(p, d):
    try:
        with open(p) as f: return json.load(f)
    except Exception: return d
def jsave(p, v):
    tmp = p + '.tmp'
    with open(tmp, 'w') as f: json.dump(v, f)
    os.replace(tmp, p)
def bump():
    with _cv: VER[0] += 1; _cv.notify_all()
def store(path, body=None, timeout=6):
    try:
        r = urllib.request.urlopen(urllib.request.Request(STORE + path, data=json.dumps(body).encode() if body is not None else None,
                                   headers={'Content-Type': 'application/json'}), timeout=timeout)
        return r.status, json.loads(r.read() or b'{}')
    except urllib.error.HTTPError as e:
        try: return e.code, json.loads(e.read() or b'{}')
        except Exception: return e.code, {'error': 'TV route failed'}
    except Exception: return 502, {'error': 'the TV service did not answer'}

# ---- TVs: their list and live state come from adiyt-store; one long-poll per TV keeps it fresh ----
def tvs():
    if time.time() - TVS['at'] > 15:
        c, r = store('/tvs')
        if c == 200 and isinstance(r, list): TVS.update(at=time.time(), list=r)
        for t in TVS['list']:
            if t['ip'] not in TVST: TVST[t['ip']] = {'state': None, 'at': 0, 'ver': -1}; threading.Thread(target=tv_watch, args=(t['ip'],), daemon=True).start()
    return TVS['list']
def tv_watch(ip):
    while True:
        s = TVST[ip]
        c, r = store('/tvplay?ip=%s&ver=%d&wait=25' % (urllib.parse.quote(ip), s['ver']), timeout=35)
        if c != 200 or not isinstance(r, dict): time.sleep(5); continue
        old = s['state'] or {}; new = r.get('state') or {}; fresh = (r.get('age') or 999) < 60
        s.update(ver=r.get('ver', s['ver']), state=new if fresh else None, at=time.time() - (r.get('age') or 0))
        if (new.get('id'), new.get('playing'), fresh) != (old.get('id'), old.get('playing'), bool(old)): bump()

ART = {}

# ---- guest TVs (the hall TV): play / control / photo-video only; they never see or reach personal devices ----
GUESTF = os.path.join(DATA, 'guest.json')   # {"tvs": {"192.168.1.63": {"name": "Hall TV", "ips": ["100.x.y.z"]}}}
def guest_tvs(): return jload(GUESTF, {}).get('tvs', {})
def guest_tv_of(ip):
    for tip, g in guest_tvs().items():
        if ip == tip or ip in (g.get('ips') or []): return tip
    return None
def guest_msg_ok(j):
    t = j.get('type')
    if t in ('play', 'ctl', 'remote'): return True
    if t == 'share': return j.get('what') not in ('clip', 'text', 'notify')
    return False

def devices():
    now = time.time(); out = []
    for k, d in list(DEV.items()):
        out.append({'id': k, 'name': d.get('name') or k, 'kind': d.get('kind') or 'web', 'caps': d.get('caps') or [],
                    'online': now - d.get('seen', 0) < 45, 'seen': int(d.get('seen', 0)), 'state': d.get('state') if now - d.get('sat', 0) < 120 else None,
                    'bat': d.get('bat') if now - d.get('bat_at', 0) < 1800 else None, 'acc': d.get('acc') if now - d.get('bat_at', 0) < 1800 else [],
                    'lan': d.get('lan', ''), 'ts': d.get('ts', ''), 'torch': d.get('torch', False), 'tg': d.get('tg'), 'iv': d.get('iv', 0), 'hs': d.get('hs', ''), 'paired': d.get('paired') or [], 'sage': round(now - d.get('sat', 0), 1), 'frozen': bool(d.get('t_still') and now - d['t_still'] > 8)})
    for t in tvs():
        s = TVST.get(t['ip']) or {}
        out.append({'id': 'tv:' + t['ip'], 'name': t['name'], 'kind': 'tv', 'caps': ['play', 'video', 'audio', 'control', 'remote', 'volume', 'share'],
                    'online': bool(t.get('fresh')) and (s.get('state') is not None or now - s.get('at', 0) < 900), 'seen': int(s.get('at', 0)), 'state': s.get('state')})
    return sorted(out, key=lambda d: (not d['online'], d['kind'] != 'tv', d['name'].lower()))

def post(to, m):
    with _cv:
        _n[0] += 1; m['n'] = _n[0]; m['at'] = ms()
        INBOX.setdefault(to, []).append(m); INBOX[to] = INBOX[to][-50:]; _cv.notify_all()
YT = re.compile(r'(?:youtube\.com/(?:watch\?v=|shorts/|live/)|youtu\.be/)([\w-]{11})')
ACCLOC_F = os.path.join(DATA, 'accloc.json')
try: ACCLOC = json.load(open(ACCLOC_F))
except Exception: ACCLOC = {}
NOTES_F = '/proc/jt-notes-off'  # privacy: notifications are passed on, never written to disk
try: NOTES = json.load(open(NOTES_F))
except Exception: NOTES = []
def place(d):
    if d.get('loc'): return d['loc']
    ip = d.get('seen_ip') or ''
    if not ip.startswith(('192.168.', '10.')): return None
    for m in DEV.values():
        if m is not d and m.get('kind') == 'mac' and m.get('loc') and (m.get('seen_ip') or '').rsplit('.', 1)[0] == ip.rsplit('.', 1)[0] and time.time() - m.get('seen', 0) < 120:
            return {**m['loc'], 'acc': max(50, m['loc'].get('acc', 0)), 'approx': 'same Wi-Fi as ' + (m.get('name') or 'Mac'), 'at': ms()}
    return None
def note(j, to):
    typ = j.get('type'); w = j.get('what', '')
    if str(j.get('from', '')) in DEV and 'server' not in str(j.get('fromName', '')).lower(): return
    if typ == 'notify': title, body = j.get('title') or j.get('fromName', ''), j.get('body') or j.get('text', '')
    elif typ == 'share' and w in ('file', 'text', 'url'):
        title = j.get('fromName', '') + (' sent a file' if w == 'file' else ' sent a link' if w == 'url' else ' sent text')
        body = (j.get('file') or {}).get('name') if w == 'file' else j.get('url') or j.get('text', '')
    else: return
    url = (j.get('file') or {}).get('url') if w == 'file' else j.get('url') or j.get('open') or ''
    NOTES.insert(0, {'at': ms(), 'kind': typ if typ == 'notify' else w, 'title': str(title)[:140], 'body': str(body or '')[:4000], 'to': (DEV.get(to) or {}).get('name', to), 'from': j.get('fromName', ''), 'url': str(url or '')[:600]})
    del NOTES[100:]
    try: json.dump(NOTES, open(NOTES_F + '.tmp', 'w')); os.replace(NOTES_F + '.tmp', NOTES_F)
    except Exception: pass
def send(j):
    to = str(j.get('to', '')); typ = j.get('type', '')
    frm = DEV.get(str(j.get('from', '')), {}); j['fromName'] = frm.get('name') or j.get('fromName') or 'a device'; j['fromKind'] = frm.get('kind', '')
    if to.startswith('tv:') and to[3:] in guest_tvs() and not guest_msg_ok(j): return 403, {'error': 'the hall TV only takes play, control and photos or videos'}
    print(time.strftime('%H:%M:%S'), typ, j.get('what') or j.get('cmd') or j.get('app') or '', frm.get('name', '?'), '->', (DEV.get(to) or {}).get('name', to), flush=True)
    if to.startswith('tv:'):
        ip = to[3:]
        if typ == 'play': return store('/tvcmd', {'ip': ip, 'cmd': 'playnow', 'kind': j.get('kind', 'video'), 'id': j.get('id', ''), 't': j.get('t', 0), 'title': j.get('title', '')})
        if typ == 'ctl': return store('/tvcmd', {'ip': ip, 'cmd': j.get('cmd', ''), 't': j.get('t'), 'v': j.get('v')})
        if typ == 'remote': return store('/tvcmd', {'ip': ip, **{k: v for k, v in j.items() if k not in ('to', 'type', 'from', 'fromName', 'fromKind')}})
        if typ == 'share':
            yt = YT.search(str(j.get('url', '')))
            if yt: return store('/tvcmd', {'ip': ip, 'cmd': 'playnow', 'kind': 'video', 'id': yt.group(1), 't': 0})
            return store('/tvcmd', {'ip': ip, 'cmd': 'share', **{k: j.get(k) for k in ('what', 'url', 'text', 'file', 'fromName')}})
        return 400, {'error': 'a TV cannot take that yet'}
    if typ == 'share' and j.get('what') == 'clip':
        txt = str(j.get('text', '')); f = DEV.get(str(j.get('from', '')))
        if f is not None:
            if f.get('clip_in') == txt: return 200, {'ok': True, 'skipped': 'echo'}
            if f.get('clip_out') == (txt, to) and time.time() - f.get('clip_out_at', 0) < 5: return 200, {'ok': True, 'skipped': 'duplicate'}
            f['clip_out'] = (txt, to); f['clip_out_at'] = time.time()
        if to in DEV: DEV[to]['clip_in'] = txt
    note(j, to)
    targets = [k for k in DEV if k != j.get('from')] if to == 'all' else [to]
    if not targets or any(t not in DEV for t in targets): return 404, {'error': 'unknown device'}
    for t in targets: post(t, dict(j))
    return 200, {'ok': True, 'queued': sum(1 for t in targets if time.time() - DEV[t].get('seen', 0) >= 45)}

def drop_clean():
    os.makedirs(DROP, exist_ok=True); cut = time.time() - 86400
    for f in os.listdir(DROP):
        p = os.path.join(DROP, f)
        try:
            if os.path.getmtime(p) < cut: os.remove(p)
        except Exception: pass

class H(BaseHTTPRequestHandler):
    server_version = 'jellstrip-hub/1'; protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def send_json(self, code, obj):
        b = json.dumps(obj).encode(); self.send_response(code)
        self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(b))); self.send_header('Cache-Control', 'no-store')
        self.end_headers(); self.wfile.write(b)
    def qs(self): return dict(urllib.parse.parse_qsl(self.path.split('?', 1)[1])) if '?' in self.path else {}
    def parts(self): return [p for p in self.path.split('?')[0].split('/') if p]
    def jbody(self, limit=2 << 20):
        n = int(self.headers.get('Content-Length') or 0)
        if n > limit: return None
        try: return json.loads(self.rfile.read(n) or b'{}')
        except Exception: return None
    def ip(self): return self.headers.get('X-Tv-Ip') or (self.headers.get('X-Forwarded-For') or '').split(',')[0].strip() or self.client_address[0]

    def guest_gate(self, method):
        g = guest_tv_of(self.ip())
        if not g: return False
        p = self.parts()
        if method == 'GET' and (p in ([], ['health'], ['time']) or (len(p) == 2 and p[0] == 'file')): return False
        if method == 'GET' and p == ['devices']:
            self.send_json(200, {'ver': VER[0], 'now': ms(), 'devices': [d for d in devices() if d['id'] == 'tv:' + g]}); return True
        if method == 'POST' and p == ['send']:
            j = self.jbody() or {}
            if j.get('to') == 'tv:' + g and guest_msg_ok(j): code, r = send(j); self.send_json(code, r); return True
        self.send_json(403, {'error': 'not available on a guest TV'}); return True

    def do_GET(self):
        if self.guest_gate('GET'): return
        p = self.parts()
        if p in ([], ['health']): return self.send_json(200, {'ok': True, 'service': 'jellstrip-hub'})
        if p == ['time']: return self.send_json(200, {'now': ms()})
        if p == ['loc']:
            # where your phone and Mac last were: only for your own phone or Mac asking (by their addresses), never in /devices
            me = self.ip(); own = [d for d in DEV.values() if d.get('kind') in ('phone', 'mac')]
            # your own phone or Mac, or a service on this server (your search page asks for distances); nothing else
            if not me.startswith('172.') and not any(me and me in (d.get('lan'), d.get('ts'), d.get('seen_ip')) for d in own): return self.send_json(403, {'error': 'only your own devices'})
            now = time.time(); live = {a['name']: d.get('name') for d in DEV.values() if now - d.get('bat_at', 0) < 300 for a in (d.get('acc') or [])}
            out = [{'id': k, 'name': d.get('name') or k, 'kind': d.get('kind'), 'online': now - d.get('seen', 0) < 45, **place(d)} for k, d in DEV.items() if d.get('kind') in ('phone', 'mac') and place(d)]
            out += [{'id': 'acc:' + n, 'name': n, 'online': n in live, 'with': live.get(n) or '', **v} for n, v in ACCLOC.items()]
            return self.send_json(200, {'loc': out})
        if p == ['notes']: return self.send_json(200, {'notes': NOTES[:int(self.qs().get('n', '100') or 100)]})
        if p == ['server']:
            try: return self.send_json(200, json.load(open(os.path.join(DATA, 'server.json'))))
            except Exception: return self.send_json(503, {'error': 'no stats yet'})
        if len(p) == 2 and p[0] == 'art':
            a = ART.get(p[1])
            if not a:
                try: a = ART[p[1]] = (open(os.path.join(DATA, 'art-' + re.sub(r'[^\w-]', '', p[1]) + '.jpg'), 'rb').read(), 'image/jpeg')
                except Exception: a = None
            if not a: return self.send_json(404, {'error': 'no art'})
            self.send_response(200); self.send_header('Content-Type', a[1]); self.send_header('Content-Length', str(len(a[0]))); self.send_header('Cache-Control', 'max-age=86400')
            self.end_headers(); self.wfile.write(a[0]); return
        if p == ['icons']:
            d = DEV.get(self.qs().get('id', '')) or {}
            return self.send_json(200, {'iv': d.get('iv', 0), 'icons': d.get('icons') or {}})
        if p == ['devices']:
            q = self.qs(); ver = int(q.get('ver', '-1') or -1); end = time.time() + min(25, float(q.get('wait', '0') or 0))
            with _cv:
                while VER[0] <= ver and time.time() < end: _cv.wait(max(0.1, end - time.time()))
                v = VER[0]
            return self.send_json(200, {'ver': v, 'now': ms(), 'devices': devices()})
        if p == ['poll']:
            q = self.qs(); did = q.get('id', '')
            if did not in DEV: return self.send_json(404, {'error': 'say hello first'})
            back = time.time() - DEV[did].get('seen', 0) >= 45; DEV[did]['seen'] = time.time()
            if back: bump()
            end = time.time() + min(25, float(q.get('wait', '0') or 0))
            with _cv:
                while not INBOX.get(did) and time.time() < end: _cv.wait(max(0.1, end - time.time()))
                msgs = INBOX.pop(did, [])
            DEV[did]['seen'] = time.time()
            return self.send_json(200, {'msgs': msgs, 'now': ms()})
        if len(p) == 2 and p[0] == 'file' and OK_ID.match(p[1]):
            fp = os.path.join(DROP, p[1]); meta = jload(fp + '.json', None)
            if not meta or not os.path.exists(fp): return self.send_json(404, {'error': 'gone (shared files last a day)'})
            size = os.path.getsize(fp); a, b = 0, size - 1
            m = re.match(r'bytes=(\d*)-(\d*)', self.headers.get('Range') or '')
            if m and (m.group(1) or m.group(2)):
                if m.group(1): a = int(m.group(1)); b = int(m.group(2)) if m.group(2) else size - 1
                else: a = max(0, size - int(m.group(2)))
                b = min(b, size - 1)
                if a > b: self.send_response(416); self.send_header('Content-Range', 'bytes */%d' % size); self.send_header('Content-Length', '0'); self.end_headers(); return
                self.send_response(206); self.send_header('Content-Range', 'bytes %d-%d/%d' % (a, b, size))
            else: self.send_response(200)
            self.send_header('Content-Type', meta.get('type') or 'application/octet-stream'); self.send_header('Content-Length', str(b - a + 1))
            self.send_header('Accept-Ranges', 'bytes'); self.send_header('Cache-Control', 'private, max-age=86400')
            self.send_header('Content-Disposition', ('inline' if self.qs().get('view') else 'attachment') + "; filename*=UTF-8''" + urllib.parse.quote(meta.get('name', 'file')))
            self.end_headers()
            with open(fp, 'rb') as f:
                f.seek(a); left = b - a + 1
                while left > 0:
                    chunk = f.read(min(1 << 20, left))
                    if not chunk: break
                    self.wfile.write(chunk); left -= len(chunk)
            return
        return self.send_json(404, {'error': 'not found'})

    def do_POST(self):
        if self.guest_gate('POST'): return
        p = self.parts()
        if p == ['art']:   # cover art of what a device plays (the Mac's Now Playing), kept in memory
            did = self.qs().get('id', ''); n = int(self.headers.get('Content-Length') or 0)
            if did not in DEV or not 0 < n <= 600 << 10: return self.send_json(400, {'error': 'bad art'})
            ART[did] = (self.rfile.read(n), self.headers.get('Content-Type') or 'image/jpeg')
            try: open(os.path.join(DATA, 'art-' + re.sub(r'[^\w-]', '', did) + '.jpg'), 'wb').write(ART[did][0])
            except Exception: pass
            return self.send_json(200, {'ok': True})
        if p == ['hello']:
            j = self.jbody(8192) or {}; did = str(j.get('id', ''))
            if not OK_ID.match(did): return self.send_json(400, {'error': 'bad id'})
            new = did not in DEV; d = DEV.setdefault(did, {'seen': 0, 'state': None, 'sat': 0})
            d.update(name=str(j.get('name') or 'device')[:40], kind=j.get('kind') if j.get('kind') in KINDS else 'web',
                     caps=[str(c)[:16] for c in (j.get('caps') or [])][:16], ip=self.ip(), seen=time.time())
            # the same app re-registered under a new id (reinstall, reset): drop the stale twin
            for k, v in list(DEV.items()):
                if k != did and d['kind'] not in ('web',) and v.get('kind') == d['kind'] and v.get('name') == d['name']: DEV.pop(k, None); INBOX.pop(k, None)
            with _lock: jsave(HUBF, {k: {x: v.get(x) for x in ('name', 'kind', 'caps', 'ip')} for k, v in DEV.items()})
            bump(); return self.send_json(200, {'ok': True, 'new': new, 'now': ms(), 'id': did})
        if p == ['state']:
            j = self.jbody() or {}; d = DEV.get(str(j.get('id', '')))
            if not d: return self.send_json(404, {'error': 'say hello first'})
            st = j.get('state'); st = st if isinstance(st, dict) else None; old = d.get('state') or {}; now = time.time()
            moved = st and old and abs((st.get('t') or 0) - (old.get('t') or 0) - (now - d.get('sat', now)) * (1 if old.get('playing') else 0)) > 4
            # "playing" whose position never moves is really paused (a browser tab left behind, a stale system report)
            if st and old and st.get('id') == old.get('id') and abs((st.get('t') or 0) - (old.get('t') or 0)) < 0.5: d['t_still'] = d.get('t_still') or now
            else: d['t_still'] = None
            d.update(state=st, sat=now, seen=now)
            if (st or {}).get('id') != old.get('id') or (st or {}).get('playing') != old.get('playing') or moved: bump()
            return self.send_json(200, {'ok': True})
        if p == ['status']:
            # battery of the device ({'l': 0-100, 'c': charging}) and of what is connected to it (headphones, watch)
            j = self.jbody() or {}; d = DEV.get(str(j.get('id', '')))
            if not d: return self.send_json(404, {'error': 'say hello first'})
            bat = j.get('bat') if isinstance(j.get('bat'), dict) else None
            def num(v): return v if isinstance(v, (int, float)) and 0 <= v <= 100 else None
            acc = []
            for a in (j.get('acc') or [])[:10]:
                if not isinstance(a, dict): continue
                o = {'name': str(a.get('name', ''))[:40], 'kind': str(a.get('kind', ''))[:16], 'l': num(a.get('l')), 'c': bool(a.get('c'))}
                for k in ('bl', 'br', 'bc'):
                    if num(a.get(k)) is not None: o[k] = num(a.get(k))
                if a.get('pw'): o['pw'] = True
                acc.append(o)
            lc = j.get('loc')
            if isinstance(lc, dict) and isinstance(lc.get('lat'), (int, float)) and isinstance(lc.get('lon'), (int, float)):
                d['loc'] = {'lat': round(lc['lat'], 6), 'lon': round(lc['lon'], 6), 'acc': int(lc.get('acc') or 0), 'at': int(lc.get('at') or ms())}
            old = (d.get('bat') or {}, d.get('acc') or []); now = time.time()
            d['seen_ip'] = self.ip()
            if isinstance(j.get('paired'), list): d['paired'] = [str(x)[:40] for x in j['paired'][:12]]
            # where each headphone, keyboard or speaker last was: where the device it was connected to was at that moment
            pl = place(d) if d.get('kind') in ('phone', 'mac') else None
            if pl:
                for a in acc:
                    ACCLOC[a['name']] = {'kind': a['kind'], 'via': d.get('name') or '', 'lat': pl['lat'], 'lon': pl['lon'], 'acc': pl.get('acc', 0), 'at': ms()}
                try: json.dump(ACCLOC, open(ACCLOC_F + '.tmp', 'w')); os.replace(ACCLOC_F + '.tmp', ACCLOC_F)
                except Exception: pass
            d.update(bat=bat, acc=acc, bat_at=now, seen=now, lan=str(j.get('lan', ''))[:40], ts=str(j.get('ts', ''))[:40], torch=bool(j.get('torch')))
            if 'hs' in j: old_hs = d.get('hs'); d['hs'] = str(j.get('hs') or '')[:80]; (bump() if old_hs != d['hs'] else None)
            if isinstance(j.get('tg'), dict): old_tg = d.get('tg'); d['tg'] = j['tg']; (bump() if old_tg != d['tg'] else None)
            if isinstance(j.get('icons'), dict):
                ic = d.setdefault('icons', {}); ic.update({str(k)[:60]: str(v)[:40000] for k, v in list(j['icons'].items())[:80]}); d['iv'] = d.get('iv', 0) + 1; bump()
            if not bat or not old[0] or abs((bat.get('l') or 0) - (old[0].get('l') or 0)) >= 2 or bat.get('c') != old[0].get('c') or acc != old[1]: bump()
            return self.send_json(200, {'ok': True, 'icons': len(d.get('icons') or {})})
        if p == ['send']:
            j = self.jbody()
            if j is None: return self.send_json(400, {'error': 'bad message'})
            code, r = send(j); return self.send_json(code, r)
        if p == ['file']:
            n = int(self.headers.get('Content-Length') or 0)
            if n <= 0 or n > MAXFILE: return self.send_json(413, {'error': 'files up to 2 GB'})
            drop_clean(); fid = os.urandom(12).hex(); fp = os.path.join(DROP, fid); left = n
            with open(fp, 'wb') as f:
                while left > 0:
                    chunk = self.rfile.read(min(1 << 20, left))
                    if not chunk: break
                    f.write(chunk); left -= len(chunk)
            if left: os.remove(fp); return self.send_json(400, {'error': 'upload cut off'})
            q = self.qs(); meta = {'name': os.path.basename(q.get('name', 'file'))[:120] or 'file', 'type': q.get('type', '')[:80] or 'application/octet-stream', 'size': n}
            jsave(fp + '.json', meta)
            return self.send_json(200, dict(meta, id=fid, url='/hub/file/' + fid))
        return self.send_json(404, {'error': 'not found'})

    def do_DELETE(self):
        if self.parts() == ['notes']:
            me = self.ip(); own = [d for d in DEV.values() if d.get('kind') in ('phone', 'mac')]
            if not any(me and me in (d.get('lan'), d.get('ts'), d.get('seen_ip')) for d in own): return self.send_json(403, {'error': 'only your own devices'})
            NOTES.clear()
            try: json.dump(NOTES, open(NOTES_F, 'w'))
            except Exception: pass
            return self.send_json(200, {'ok': True})
        if self.guest_gate('DELETE'): return
        p = self.parts()
        if len(p) == 2 and p[0] == 'device':   # forget a device: it disappears until it says hello again
            did = urllib.parse.unquote(p[1])
            with _lock:
                DEV.pop(did, None); INBOX.pop(did, None)
                jsave(HUBF, {k: {x: v.get(x) for x in ('name', 'kind', 'caps', 'ip')} for k, v in DEV.items()})
            bump(); return self.send_json(200, {'ok': True})
        if len(p) == 2 and p[0] == 'file' and OK_ID.match(p[1]):
            for f in (p[1], p[1] + '.json'):
                try: os.remove(os.path.join(DROP, f))
                except Exception: pass
            return self.send_json(200, {'ok': True})
        return self.send_json(404, {'error': 'not found'})

# ---- the family remote: its own LAN port that can only reach the guest TV(s); no login ----
REMOTE = os.environ.get('REMOTE', '/app/remote.html'); KEYD = os.environ.get('KEYD', 'http://172.20.0.1:8781/key')
class R(H):
    server_version = 'jellstrip-remote/1'
    def ip(self): return self.client_address[0]
    def tv(self):
        g = guest_tvs(); return next(iter(g), None)
    def do_GET(self):
        p = self.parts(); tip = self.tv()
        if p in ([], ['remote']):
            try: b = open(REMOTE, 'rb').read()
            except Exception: b = b'remote page missing'
            self.send_response(200); self.send_header('Content-Type', 'text/html; charset=utf-8'); self.send_header('Content-Length', str(len(b)))
            self.send_header('Cache-Control', 'no-cache'); self.end_headers(); self.wfile.write(b); return
        if p == ['state']:
            if not tip: return self.send_json(404, {'error': 'no guest TV'})
            tvs(); d = next((x for x in devices() if x['id'] == 'tv:' + tip), None)
            return self.send_json(200, {'tv': d, 'name': (guest_tvs().get(tip) or {}).get('name', 'TV')})
        if len(p) == 2 and p[0] == 'file': return H.do_GET(self)
        return self.send_json(404, {'error': 'not found'})
    def do_POST(self):
        p = self.parts(); tip = self.tv()
        if not tip: return self.send_json(404, {'error': 'no guest TV'})
        if p == ['send']:
            j = self.jbody() or {}; j.update(to='tv:' + tip, fromName='Phone remote'); j.pop('from', None)
            if not guest_msg_ok(j): return self.send_json(403, {'error': 'not allowed'})
            code, r = send(j); return self.send_json(code, r)
        if p == ['key']:   # remote keys go to hall-keyd on the Docker host, which presses them over ADB
            j = self.jbody(4096) or {}
            try:
                r = urllib.request.urlopen(urllib.request.Request(KEYD, data=json.dumps({'key': str(j.get('key', ''))[:16], 'v': str(j.get('v', ''))[:200]}).encode(),
                                           headers={'Content-Type': 'application/json'}), timeout=4)
                return self.send_json(200, json.loads(r.read() or b'{}'))
            except Exception: return self.send_json(502, {'error': 'the TV did not answer'})
        if p == ['file']:
            t = self.qs().get('type', '')
            if not (t.startswith('image/') or t.startswith('video/')): return self.send_json(415, {'error': 'photos and videos only'})
            return H.do_POST(self)
        return self.send_json(404, {'error': 'not found'})
    def do_DELETE(self): return self.send_json(404, {'error': 'not found'})

if __name__ == '__main__':
    os.makedirs(DROP, exist_ok=True)
    for k, v in jload(HUBF, {}).items(): DEV[k] = dict(v, seen=0, state=None, sat=0)
    print('jellstrip-hub on :8098', flush=True)
    threading.Thread(target=ThreadingHTTPServer(('0.0.0.0', 8097), R).serve_forever, daemon=True).start()
    ThreadingHTTPServer(('0.0.0.0', 8098), H).serve_forever()
