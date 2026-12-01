#!/usr/bin/env python3
"""JellsTrip Drop: AirDrop for people who aren't on your server.

Two doors, two ports:
  127.0.0.1:8097  public (only Tailscale Funnel reaches it): the "Send to Devang" page, offers, uploads, share links
  0.0.0.0:8096    private (Caddy, owner devices only, at yt.adi.arpa/drop/): accept / decline, make links, receive on/off
Nothing anyone sends is opened or served publicly. Offers wait for you to accept on your Mac or phone; accepted files go
to that device through the hub (same as any JellsTrip share). Declined or unanswered offers are deleted.
"""
import json, os, re, shutil, threading, time, urllib.request, secrets, io
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

DATA = '/data'; OFF = DATA + '/offers'; LNK = DATA + '/links'; HUBDROP = '/hubdrop'
HUB = 'http://jellstrip-hub:8098'; OWNER = os.environ.get('OWNER', 'Devang')
PUBLIC = os.environ.get('PUBLIC', '').rstrip('/')
MAXOFFER = 4 << 30; MAXPEND = 6 << 30; PEND_TTL = 15 * 60
L = threading.Lock(); OFFERS = {}; LINKS = {}; HITS = {}; CFG = {'receive': True, 'until': 0}
TOK = re.compile(r'^[A-Za-z0-9_-]{8,64}$')
for d in (OFF, LNK): os.makedirs(d, exist_ok=True)

def now(): return time.time()
def jsave(p, v):
    with open(p + '.tmp', 'w') as f: json.dump(v, f)
    os.replace(p + '.tmp', p)
def clean_name(n):
    n = os.path.basename(str(n or 'file')).replace('\x00', '').strip().lstrip('.')
    n = re.sub(r'[\\/:*?"<>|\r\n\t]+', '_', n)[:140]
    return n or 'file'
def log(*a): print(time.strftime('%H:%M:%S'), *a, flush=True)

# state survives restarts
try: CFG.update(json.load(open(DATA + '/cfg.json')))
except Exception: pass
for d, M in ((OFF, OFFERS), (LNK, LINKS)):
    for k in os.listdir(d):
        try: M[k] = json.load(open(f'{d}/{k}/meta.json'))
        except Exception: shutil.rmtree(f'{d}/{k}', ignore_errors=True)

def hub(path, body=None):
    r = urllib.request.Request(HUB + path, data=None if body is None else json.dumps(body).encode(),
                               headers={'Content-Type': 'application/json'}, method='GET' if body is None else 'POST')
    with urllib.request.urlopen(r, timeout=8) as f: return json.load(f)
def mine():
    try: return [d for d in hub('/devices')['devices'] if d.get('kind') in ('phone', 'mac') or d.get('id') == 'mac-ashell']
    except Exception as e: log('hub', e); return []
def tell_all(msg):
    for d in mine():
        try: hub('/send', dict(msg, to=d['id'], **{'from': 'jt-drop'}))
        except Exception as e: log('send', e)

def receiving(): return CFG['receive'] and (not CFG['until'] or now() < CFG['until'])
def public_offer(o):
    return {'id': o['id'], 'from': o['from'], 'files': [{'name': f['name'], 'size': f['size'], 'type': f['type']} for f in o['files']],
            'size': sum(f['size'] for f in o['files']), 'state': o['state'], 'at': int(o['at'] * 1000), 'got': sum(f['got'] for f in o['files'])}
def summary(o):
    fs = o['files']; kinds = {('photo' if f['type'].startswith('image/') else 'video' if f['type'].startswith('video/') else 'file') for f in fs}
    k = kinds.pop() if len(kinds) == 1 else 'file'
    return f"{len(fs)} {k}{'s' if len(fs) > 1 else ''}" if len(fs) > 1 else fs[0]['name']

def deliver(o):
    """all uploaded + accepted: hand every file to the device that accepted, through the hub"""
    if o['state'] != 'accepted' or any(f['got'] < f['size'] for f in o['files']): return
    o['state'] = 'delivering'
    def run():
        ok = True
        for i, f in enumerate(o['files']):
            fid = secrets.token_hex(12); src = f"{OFF}/{o['id']}/{i}"
            try:
                shutil.move(src, f'{HUBDROP}/{fid}'); jsave(f'{HUBDROP}/{fid}.json', {'name': f['name'], 'type': f['type'], 'size': f['size']})
                hub('/send', {'to': o['to'], 'from': 'jt-drop', 'fromName': o['from'], 'type': 'share', 'what': 'file', 'drop': o['id'],
                              'file': {'name': f['name'], 'type': f['type'], 'size': f['size'], 'id': fid, 'url': '/hub/file/' + fid}})
            except Exception as e: ok = False; log('deliver', e)
        with L:
            o['state'] = 'delivered' if ok else 'failed'; o['done'] = now(); jsave(f"{OFF}/{o['id']}/meta.json", o)
        log('delivered', o['id'], o['state'])
    threading.Thread(target=run, daemon=True).start()

def drop_offer(o, state):
    o['state'] = state; o['done'] = now()
    shutil.rmtree(f"{OFF}/{o['id']}", ignore_errors=True); os.makedirs(f"{OFF}/{o['id']}", exist_ok=True); jsave(f"{OFF}/{o['id']}/meta.json", o)

def sweeper():
    while True:
        time.sleep(30)
        with L:
            for k, o in list(OFFERS.items()):
                if o['state'] == 'pending' and now() - o['at'] > PEND_TTL:
                    drop_offer(o, 'expired'); threading.Thread(target=tell_all, args=({'type': 'drop-done', 'id': k, 'state': 'expired'},), daemon=True).start()
                if o['state'] in ('expired', 'declined', 'delivered', 'failed', 'cancelled') and now() - o.get('done', o['at']) > 3600:
                    shutil.rmtree(f'{OFF}/{k}', ignore_errors=True); OFFERS.pop(k, None)
            for k, l in list(LINKS.items()):
                if now() > l['exp']: shutil.rmtree(f'{LNK}/{k}', ignore_errors=True); LINKS.pop(k, None)
            for k in [k for k, v in HITS.items() if all(now() - t > 3600 for t in v)]: HITS.pop(k)
threading.Thread(target=sweeper, daemon=True).start()

def qr_svg(text):
    import qrcode, qrcode.image.svg
    img = qrcode.make(text, image_factory=qrcode.image.svg.SvgPathImage, border=1)
    b = io.BytesIO(); img.save(b); return b.getvalue()

PAGE = open(os.path.join(os.path.dirname(__file__), 'drop.html')).read()
LINKPAGE = open(os.path.join(os.path.dirname(__file__), 'link.html')).read()

class Base(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'; server_version = 'jellstrip-drop'
    def log_message(self, *a): pass
    def parts(self): return [p for p in self.path.split('?')[0].split('/') if p]
    def qs(self):
        import urllib.parse
        return dict(urllib.parse.parse_qsl(self.path.split('?', 1)[1])) if '?' in self.path else {}
    def out(self, code, body, ctype='application/json', extra=None):
        if not isinstance(body, (bytes, bytearray)): body = (json.dumps(body) if ctype == 'application/json' else body).encode()
        self.send_response(code)
        h = {'Content-Type': ctype, 'Content-Length': str(len(body)), 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff',
             'X-Frame-Options': 'DENY', 'Referrer-Policy': 'no-referrer',
             'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"}
        h.update(extra or {})
        for k, v in h.items(): self.send_header(k, v)
        self.end_headers(); self.wfile.write(body)
    def jbody(self, limit=256 << 10):
        n = int(self.headers.get('Content-Length') or 0)
        if n <= 0 or n > limit: return None
        try: return json.loads(self.rfile.read(n))
        except Exception: return None
    def sink(self, path, n):
        left = n
        with open(path, 'wb') as f:
            while left > 0:
                c = self.rfile.read(min(1 << 20, left))
                if not c: break
                f.write(c); left -= len(c)
        return n - left
    def send_file(self, path, name, ctype, size):
        a, b = 0, size - 1; m = re.match(r'bytes=(\d*)-(\d*)', self.headers.get('Range') or '')
        if m and m.group(1): a = int(m.group(1)); b = min(int(m.group(2)) if m.group(2) else size - 1, size - 1)
        import urllib.parse
        self.send_response(206 if m and m.group(1) else 200)
        for k, v in {'Content-Type': ctype if not ctype.startswith(('text/html', 'image/svg', 'application/xhtml')) else 'application/octet-stream',
                     'Content-Length': str(b - a + 1), 'Accept-Ranges': 'bytes', 'X-Content-Type-Options': 'nosniff',
                     'Content-Disposition': "attachment; filename*=UTF-8''" + urllib.parse.quote(name),
                     'Content-Security-Policy': "default-src 'none'; sandbox", 'Cache-Control': 'no-store'}.items(): self.send_header(k, v)
        if m and m.group(1): self.send_header('Content-Range', f'bytes {a}-{b}/{size}')
        self.end_headers()
        with open(path, 'rb') as f:
            f.seek(a); left = b - a + 1
            while left > 0:
                c = f.read(min(1 << 20, left))
                if not c: break
                self.wfile.write(c); left -= len(c)

class Public(Base):
    """reachable from the internet: keep it tiny"""
    def who(self): return (self.headers.get('X-Forwarded-For') or '').split(',')[0].strip() or 'anon'
    def limited(self):
        ip = self.who(); h = HITS.setdefault(ip, []); h[:] = [t for t in h if now() - t < 3600]
        g = HITS.setdefault('*', []); g[:] = [t for t in g if now() - t < 3600]
        return len(h) >= 8 or len(g) >= 40
    def do_GET(self):
        p = self.parts()
        if p == []: return self.out(200, PAGE.replace('{{OWNER}}', OWNER).replace('{{OPEN}}', 'true' if receiving() else 'false'), 'text/html; charset=utf-8')
        if p == ['robots.txt']: return self.out(200, 'User-agent: *\nDisallow: /\n', 'text/plain')
        if len(p) == 2 and p[0] == 'status' and TOK.match(p[1]):
            o = OFFERS.get(p[1])
            if not o or not secrets.compare_digest(o['key'], self.qs().get('k', '')): return self.out(404, {'error': 'gone'})
            return self.out(200, {'state': o['state'], 'got': sum(f['got'] for f in o['files']), 'device': o.get('toName', '')})
        if len(p) >= 2 and p[0] == 's' and TOK.match(p[1]):
            l = LINKS.get(p[1])
            if not l or now() > l['exp']: return self.out(404, '<!doctype html><meta name=viewport content="width=device-width"><body style="background:#000;color:#999;font:16px -apple-system,system-ui,sans-serif;display:grid;place-items:center;height:90vh">This link has expired.', 'text/html; charset=utf-8')
            if len(p) == 2:
                return self.out(200, LINKPAGE.replace('{{OWNER}}', OWNER).replace('{{DATA}}', json.dumps({'files': [{'name': f['name'], 'size': f['size'], 'type': f['type']} for f in l['files']], 'exp': int(l['exp'] * 1000)}).replace('<', '\\u003c')), 'text/html; charset=utf-8')
            if len(p) == 3 and p[2].isdigit() and int(p[2]) < len(l['files']):
                f = l['files'][int(p[2])]; fp = f"{LNK}/{p[1]}/{p[2]}"
                with L: l['dl'] = l.get('dl', 0) + 1; jsave(f"{LNK}/{p[1]}/meta.json", l)
                return self.send_file(fp, f['name'], f['type'], os.path.getsize(fp))
        return self.out(404, {'error': 'not found'})
    def do_POST(self):
        p = self.parts()
        if p == ['offer']:
            if not receiving(): return self.out(403, {'error': f'{OWNER} isn’t receiving files right now'})
            if self.limited(): return self.out(429, {'error': 'Too many tries — wait a bit'})
            j = self.jbody()
            if not j or not isinstance(j.get('files'), list) or not 0 < len(j['files']) <= 200: return self.out(400, {'error': 'pick 1–200 files'})
            fs = []
            for f in j['files']:
                try: size = int(f.get('size'))
                except Exception: return self.out(400, {'error': 'bad file'})
                if size < 0: return self.out(400, {'error': 'bad file'})
                fs.append({'name': clean_name(f.get('name')), 'size': size, 'type': str(f.get('type') or 'application/octet-stream')[:100], 'got': 0})
            total = sum(f['size'] for f in fs)
            with L:
                pend = [o for o in OFFERS.values() if o['state'] in ('pending', 'accepted')]
                if total > MAXOFFER: return self.out(413, {'error': 'Up to 4 GB at a time'})
                if len(pend) >= 6 or sum(f['size'] for o in pend for f in o['files']) + total > MAXPEND: return self.out(503, {'error': 'Busy — try again in a few minutes'})
                HITS[self.who()].append(now()); HITS['*'].append(now())
                oid = secrets.token_urlsafe(12); o = {'id': oid, 'key': secrets.token_urlsafe(18), 'from': re.sub(r'[\x00-\x1f<>]', '', str(j.get('name') or 'Someone'))[:40].strip() or 'Someone',
                     'files': fs, 'state': 'pending', 'at': now(), 'ip': self.who()}
                os.makedirs(f'{OFF}/{oid}', exist_ok=True); jsave(f'{OFF}/{oid}/meta.json', o); OFFERS[oid] = o
            log('offer', oid, o['from'], len(fs), total, o['ip'])
            threading.Thread(target=tell_all, args=({'type': 'drop-offer', 'fromName': o['from'], 'offer': dict(public_offer(o), what=summary(o))},), daemon=True).start()
            return self.out(200, {'id': oid, 'key': o['key']})
        if len(p) == 2 and p[0] == 'cancel' and TOK.match(p[1]):
            o = OFFERS.get(p[1])
            if o and secrets.compare_digest(o['key'], self.qs().get('k', '')) and o['state'] in ('pending', 'accepted'):
                with L: drop_offer(o, 'cancelled')
                threading.Thread(target=tell_all, args=({'type': 'drop-done', 'id': o['id'], 'state': 'cancelled'},), daemon=True).start()
            return self.out(200, {'ok': True})
        return self.out(404, {'error': 'not found'})
    def do_PUT(self):
        p = self.parts()
        if len(p) == 3 and p[0] == 'up' and TOK.match(p[1]) and p[2].isdigit():
            o = OFFERS.get(p[1]); i = int(p[2]); n = int(self.headers.get('Content-Length') or -1)
            if not o or not secrets.compare_digest(o['key'], self.qs().get('k', '')) or i >= len(o['files']): return self.out(404, {'error': 'gone'})
            f = o['files'][i]
            if o['state'] not in ('pending', 'accepted'): return self.out(410, {'error': o['state']})
            if n != f['size'] or f['got']: return self.out(400, {'error': 'size mismatch'})
            got = self.sink(f"{OFF}/{o['id']}/{i}", n)
            if o['state'] not in ('pending', 'accepted'):
                try: os.remove(f"{OFF}/{o['id']}/{i}")
                except Exception: pass
                return self.out(410, {'error': o['state']})
            if got != n: return self.out(400, {'error': 'cut off'})
            with L: f['got'] = n; jsave(f"{OFF}/{o['id']}/meta.json", o); deliver(o)
            return self.out(200, {'ok': True})
        return self.out(404, {'error': 'not found'})

class Private(Base):
    """only Caddy reaches this (owner devices), see yt.adi.arpa/drop/"""
    def do_GET(self):
        if not self.client_address[0].startswith('172.'): return self.out(403, {'error': 'no'})
        p = self.parts()
        if p == ['api', 'info']: return self.out(200, {'public': PUBLIC, 'receive': receiving(), 'until': int(CFG['until'] * 1000), 'owner': OWNER})
        if p == ['api', 'offers']: return self.out(200, {'offers': [public_offer(o) for o in OFFERS.values() if o['state'] == 'pending']})
        if p == ['api', 'links']: return self.out(200, {'links': [{'url': f'{PUBLIC}/s/{k}', 'files': [f['name'] for f in l['files']], 'exp': int(l['exp'] * 1000), 'dl': l.get('dl', 0)} for k, l in LINKS.items()]})
        if p == ['api', 'qr.svg']:
            try: return self.out(200, qr_svg(self.qs().get('u') or PUBLIC), 'image/svg+xml')
            except Exception as e: return self.out(500, {'error': str(e)})
        return self.out(404, {'error': 'not found'})
    def do_POST(self):
        if not self.client_address[0].startswith('172.'): return self.out(403, {'error': 'no'})
        p = self.parts()
        if len(p) == 4 and p[:2] == ['api', 'offer'] and p[3] in ('accept', 'decline'):
            j = self.jbody() or {}; o = OFFERS.get(p[2])
            if not o or o['state'] != 'pending': return self.out(409, {'error': 'already ' + (o['state'] if o else 'gone')})
            with L:
                if p[3] == 'decline': drop_offer(o, 'declined')
                else:
                    o['state'] = 'accepted'; o['to'] = str(j.get('device', '')); o['toName'] = str(j.get('name', ''))[:60]
                    jsave(f"{OFF}/{o['id']}/meta.json", o); deliver(o)
            log(p[3], o['id'], o.get('toName', ''))
            threading.Thread(target=tell_all, args=({'type': 'drop-done', 'id': o['id'], 'state': o['state'], 'by': o.get('toName', '')},), daemon=True).start()
            return self.out(200, {'ok': True, 'state': o['state']})
        if p == ['api', 'receive']:
            j = self.jbody() or {}
            CFG['receive'] = bool(j.get('on', True)); CFG['until'] = now() + int(j['minutes']) * 60 if j.get('minutes') else 0
            jsave(DATA + '/cfg.json', CFG); return self.out(200, {'receive': receiving(), 'until': int(CFG['until'] * 1000)})
        if p == ['api', 'link']:      # new empty link; add files with PUT
            j = self.jbody() or {}; days = max(1, min(7, int(j.get('days') or 1))); k = secrets.token_urlsafe(16)
            with L:
                LINKS[k] = {'files': [], 'exp': now() + days * 86400, 'at': now()}; os.makedirs(f'{LNK}/{k}', exist_ok=True); jsave(f'{LNK}/{k}/meta.json', LINKS[k])
            return self.out(200, {'id': k, 'url': f'{PUBLIC}/s/{k}', 'exp': int(LINKS[k]['exp'] * 1000)})
        return self.out(404, {'error': 'not found'})
    def do_PUT(self):
        if not self.client_address[0].startswith('172.'): return self.out(403, {'error': 'no'})
        p = self.parts()
        if len(p) == 3 and p[:2] == ['api', 'link'] and p[2] in LINKS:
            l = LINKS[p[2]]; n = int(self.headers.get('Content-Length') or 0); q = self.qs()
            if n <= 0 or n > MAXOFFER: return self.out(413, {'error': 'up to 4 GB'})
            i = len(l['files']); got = self.sink(f'{LNK}/{p[2]}/{i}', n)
            if got != n: return self.out(400, {'error': 'cut off'})
            with L: l['files'].append({'name': clean_name(q.get('name')), 'size': n, 'type': (q.get('type') or 'application/octet-stream')[:100]}); jsave(f'{LNK}/{p[2]}/meta.json', l)
            return self.out(200, {'ok': True, 'url': f'{PUBLIC}/s/{p[2]}'})
        return self.out(404, {'error': 'not found'})
    def do_DELETE(self):
        if not self.client_address[0].startswith('172.'): return self.out(403, {'error': 'no'})
        p = self.parts()
        if len(p) == 3 and p[:2] == ['api', 'link'] and p[2] in LINKS:
            with L: shutil.rmtree(f'{LNK}/{p[2]}', ignore_errors=True); LINKS.pop(p[2], None)
            return self.out(200, {'ok': True})
        return self.out(404, {'error': 'not found'})

class TS(ThreadingHTTPServer): daemon_threads = True; request_queue_size = 32
threading.Thread(target=TS(('0.0.0.0', 8096), Private).serve_forever, daemon=True).start()
log('drop up', PUBLIC)
TS(('127.0.0.1', 8097), Public).serve_forever()
