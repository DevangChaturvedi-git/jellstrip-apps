#!/usr/bin/env python3
"""Universal clipboard, phone -> everything: a helper running on the phone as the shell user prints each copy;
this passes it to the JellsTrip hub as if the phone had sent it. Runs on the server (it has adb to the phone)."""
import base64, json, os, subprocess, time, urllib.request
HUB = 'http://192.168.1.90/hub'
DEX = '/opt/homestack/apps/clipd/jt-clip.dex'; TETHER = '/opt/homestack/apps/clipd/jt-tether.dex'
def hub(path, body=None):
    r = urllib.request.Request(HUB + path, data=json.dumps(body).encode() if body is not None else None,
                               headers={'Content-Type': 'application/json'})
    return json.loads(urllib.request.urlopen(r, timeout=10).read() or b'{}')
def adb(*a, timeout=15):
    return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL).stdout
while True:
    try:
        devs = hub('/devices').get('devices', [])
        ph = next((d for d in devs if d['kind'] == 'phone' and d.get('lan')), None)
        if not ph: time.sleep(20); continue
        # home Wi-Fi first, then Tailscale (phone on cellular or away)
        cands = ([open('/root/.phone-adb').read().strip()] if os.path.exists('/root/.phone-adb') else []) + [x + ':5555' for x in (ph.get('lan'), ph.get('ts')) if x]
        serial = None
        for c in cands:
            adb('connect', c)
            if 'device' in adb('-s', c, 'get-state'): serial = c; break
        if not serial: time.sleep(10); continue
        if 'device' not in adb('-s', serial, 'get-state'): time.sleep(20); continue
        adb('-s', serial, 'push', DEX, '/data/local/tmp/jt-clip.dex', timeout=30)
        if os.path.exists(TETHER): adb('-s', serial, 'push', TETHER, '/data/local/tmp/jt-tether.dex', timeout=30)
        adb('-s', serial, 'shell', 'pkill -f ClipWatch; pkill -f jt-clip.dex')
        # the hotspot helper: detached, so it keeps running when the phone leaves home (Instant Hotspot over Bluetooth)
        if os.path.exists(TETHER) and 'Tether serve' not in adb('-s', serial, 'shell', 'ps -A -o ARGS | grep "Tether serve" | grep -v grep'):
            adb('-s', serial, 'shell', 'setsid nohup sh -c "CLASSPATH=/data/local/tmp/jt-tether.dex exec app_process / Tether serve" >/dev/null 2>&1 < /dev/null &')
        p = subprocess.Popen(['adb', '-s', serial, 'shell', 'CLASSPATH=/data/local/tmp/jt-clip.dex app_process / ClipWatch'],
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, stdin=subprocess.DEVNULL)
        print('watching', serial, flush=True)
        for line in p.stdout:
            line = line.strip()
            if not line or line.startswith(('READY', 'ERR')): print(line, flush=True); continue
            try: text = base64.b64decode(line).decode('utf-8')
            except Exception: continue
            for d in hub('/devices').get('devices', []):
                if d['id'] != ph['id'] and d['online'] and 'clip' in (d.get('caps') or []):
                    r = hub('/send', {'from': ph['id'], 'to': d['id'], 'type': 'share', 'what': 'clip', 'text': text})
                    print('clip', len(text), '->', d['name'], (r or {}).get('skipped', 'sent'), flush=True)
        p.wait()
    except Exception as e:
        print('error', e, flush=True)
    time.sleep(10)
