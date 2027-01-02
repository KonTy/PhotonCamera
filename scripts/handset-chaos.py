#!/usr/bin/env python3
"""Handset abuse test for the camera app and the vendor camera driver.

Usage: handset-chaos.py storm            one kind of rapid action at a time, at set speeds
       handset-chaos.py chaos [MINUTES] [SEED]   random actions, reproducible by seed

Watches for driver and app crashes, and records memory, threads and handle table
size of both processes to show leaks. Photos and videos created by the run are
deleted at the end, after checking that the videos open; do not use the camera
while it runs. Turn vibration off first if the phone is on a table.
"""
import collections, json, os, pathlib, random, runpy, subprocess as sp, sys, tempfile, time

M = runpy.run_path(str(pathlib.Path(__file__).with_name('handset-matrix.py')))
UI, PKG, sh, ui, CAM = M['UI'], M['PKG'], M['sh'], M['ui'], M['CAM']
PROVIDER = 'vendor.qti.camera.provider-service_64'
D = tempfile.mkdtemp(prefix='photon-chaos-', dir=os.environ.get('MATRIX_DIR'))
LENSES, PULL = {}, {}  # screen positions, read at every restart
MODES = {'Video': 808, 'Photo': 1085, 'Night': 1362}
DIALS = {'EV': 455, 'ISO': 637, 'SHUTTER': 819, 'FOCUS': 1001}
trail = collections.deque(maxlen=40)
events = []


def tap(x, y, wait=0.0):
    sh(f'input tap {x} {y}')
    time.sleep(wait)


def state():
    """pid -> [rss MB, threads, handle table size] for the driver and the app."""
    out = sh(f'for n in {PROVIDER} {PKG}; do p=$(pidof $n); echo "$n=$p"; '
             '[ -n "$p" ] && grep -E "VmRSS|Threads|FDSize" /proc/$p/status; done; '
             'dumpsys window | grep -m1 mCurrentFocus')
    result, name = {}, None
    for line in out.splitlines():
        if '=' in line and not line.startswith(' '):
            name, pid = line.split('=', 1)
            name = 'driver' if name == PROVIDER else 'app'
            result[name] = dict(pid=pid.strip())
        elif line.startswith('VmRSS'):
            result[name]['mb'] = int(line.split()[1]) // 1024
        elif line.startswith(('Threads', 'FDSize')):
            result[name][line.split(':')[0]] = int(line.split()[1])
    result['front'] = PKG in out.split('mCurrentFocus')[-1]
    return result


def health(where):
    """Compare with the last look; record crashes and bring the app back."""
    now = state()
    old = health.last
    for name in ('driver', 'app'):
        before, after = old.get(name, {}).get('pid'), now.get(name, {}).get('pid')
        if before and before != after and not (name == 'app' and where == 'restart'):
            detail = sh('logcat -d -b crash | grep -E "Fatal signal|Exception|>>>|#0[0-2] pc" | tail -6 | cut -c1-200')
            events.append(dict(kind=f'{name} died', where=where, trail=list(trail), detail=detail))
            print(f'CRASH {name} during {where}: {detail[-240:]}', flush=True)
            sh('logcat -c -b crash')
            time.sleep(4)
    if not now['front']:
        sh(f'input keyevent WAKEUP; wm dismiss-keyguard; am start -n {PKG}/.ui.camera.CameraActivity')
        time.sleep(3)
        now = state()
    health.last = now
    return now


def usage(label):
    s = health(label)
    line = {n: {k: v for k, v in s.get(n, {}).items() if k != 'pid'} for n in ('driver', 'app')}
    events.append(dict(kind='usage', where=label, **line))
    print(f'usage {label}: {line}', flush=True)


def restart():
    health.last = {}
    sh('input keyevent WAKEUP; sleep .3; wm dismiss-keyguard')
    sh(f'am force-stop {PKG}')
    sh(f'am start -W -n {PKG}/.ui.camera.CameraActivity')
    time.sleep(4)
    place_controls()
    health.last = state()


def place_controls():
    """Lens and zoom-pull positions: the screen cannot be dumped while recording."""
    def centre(box):
        return (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
    seen = ui()
    LENSES.update({k: centre(seen[k]) for k in ('0.6x', '1x', '3x', '9.8x') if k in seen})
    if 'Zoom pull' in seen:
        PULL['open'] = centre(seen['Zoom pull'])
        tap(*PULL['open'], 1.5)
        panel = ui()
        PULL.update({k: centre(panel[k]) for k in ('+', '−', '✕') if k in panel})
        tap(*PULL.get('✕', PULL['open']), 1)


def pull(rng, wait):
    if len(PULL) < 4:
        return
    key, held = rng.choice(('+', '−')), rng.choice((300, 2000, 6000))
    trail.append(f'pull {key} {held}ms')
    tap(*PULL['open'], 1.0)
    x, y = PULL[key]
    sh(f'input swipe {x} {y} {x} {y} {held}')
    tap(*PULL['✕'], wait)


def alive():
    """The app still previews and saves a photo."""
    try:
        ui()
    except AssertionError:  # the screen cannot be dumped while recording: stop the take first
        sh('input tap 2804 811'); time.sleep(5)
    if 'button1' in ui():
        sh('input keyevent BACK')
    tap(3085, MODES['Photo'], 3)
    if 'Take photo' not in ui():
        return 'no shutter button'
    before = M['files']()
    M['hit'](ui(), 'Take photo', 1)
    for _ in range(25):
        time.sleep(2)
        if [f for f in M['files']() - before if not f.startswith('.')]:
            return None
    n = sum(1 for e in events if e['kind'] == 'stuck')
    sh(f'screencap -p /sdcard/chaos-stuck.png; logcat -d -t 1500 > /sdcard/chaos-stuck.log')
    for ext in ('png', 'log'):
        UI['adb']('pull', f'/sdcard/chaos-stuck.{ext}', f'{D}/stuck{n}.{ext}')
        sh(f'rm /sdcard/chaos-stuck.{ext}')
    return 'shutter saved nothing'


def lens(rng, wait):
    if not LENSES:
        return
    name = rng.choice(list(LENSES))
    trail.append(f'lens {name}')
    tap(*LENSES[name], wait)


def mode(rng, wait):
    name = rng.choice(list(MODES))
    trail.append(f'mode {name}')
    tap(3085, MODES[name], wait)


def dial(rng, wait):
    name = rng.choice(list(DIALS))
    trail.append(f'dial {name}')
    tap(2331, DIALS[name], 0.4)
    for _ in range(rng.randint(2, 8)):
        a, b = rng.sample(range(520, 1220, 60), 2)
        sh(f'input swipe 2331 {a} 2331 {b} {rng.choice((40, 120, 300))}')
    time.sleep(wait)
    if rng.random() < 0.6:
        tap(2331, 1348, 0.2)  # back to auto
    tap(900, 700, 0.2)  # close the dial


def focus(rng, wait):
    x, y = rng.randint(150, 1550), rng.randint(330, 1300)
    trail.append(f'focus {x},{y}')
    tap(x, y, wait)


def chip(rng, wait):
    before = ui()
    names = list(M['chips'](before))
    if not names:
        return
    name = rng.choice(names)
    x, y, r, b = before[name]
    tap((x + r) // 2, (y + b) // 2, 0.5)
    menu = ui()
    options = [k for k in menu if k and k not in before]
    if options:
        option = rng.choice(options)
        x, y, r, b = menu[option]
        trail.append(f'chip {name} -> {option}')
        tap((x + r) // 2, (y + b) // 2, 0.5)
        now = ui()
        if 'button1' in now:
            x, y, r, b = now['button1' if rng.random() < 0.7 else 'button2' if 'button2' in now else 'button1']
            tap((x + r) // 2, (y + b) // 2, 0.5)
    else:
        sh('input keyevent BACK')
    time.sleep(wait)


def shutter(rng, wait):
    count = rng.randint(1, 4)
    trail.append(f'shutter x{count}')
    for _ in range(count):
        tap(2804, 811, rng.choice((0.05, 0.3, 1.0)))
    time.sleep(wait)


def away(rng, wait):
    key = rng.choice(('HOME', 'SLEEP', 'APP_SWITCH'))
    trail.append(f'leave {key}')
    sh(f'input keyevent {key}')
    time.sleep(rng.choice((0.1, 0.6, 2.0)))
    sh(f'input keyevent WAKEUP; wm dismiss-keyguard; am start -n {PKG}/.ui.camera.CameraActivity')
    time.sleep(wait)


def storm():
    rng = random.Random(1)
    for start in MODES:
        for gap in (1.5, 0.7, 0.3, 0.05):
            restart()
            tap(3085, MODES[start], 3)
            for _ in range(30):
                lens(rng, gap)
                health(f'lens {start} every {gap}s')
            usage(f'after lens {start} {gap}s')
    for label, action in (('mode', mode), ('dial', dial), ('focus', focus), ('chip', chip),
                          ('shutter', shutter), ('leave', away), ('pull', pull)):
        for gap in (0.7, 0.05):
            restart()
            for _ in range(20):
                action(rng, gap)
                health(f'{label} every {gap}s')
            usage(f'after {label} {gap}s')
            problem = alive()
            if problem:
                events.append(dict(kind='stuck', where=f'{label} {gap}s', detail=problem, trail=list(trail)))
                print(f'STUCK after {label} {gap}s: {problem}', flush=True)


def chaos(minutes, seed):
    rng = random.Random(seed)
    actions = [(lens, 25), (mode, 15), (dial, 15), (focus, 12), (chip, 12), (shutter, 14), (away, 3), (pull, 6)]
    restart()
    usage('start')
    end = time.time() + minutes * 60
    count = 0
    while time.time() < end:
        action = rng.choices([a for a, _ in actions], [w for _, w in actions])[0]
        try:
            action(rng, rng.choice((0.05, 0.05, 0.3, 0.8)))
        except Exception as e:  # a vanished menu or a busy UI dump must not end the run
            trail.append(f'harness {type(e).__name__}')
        health(action.__name__)
        count += 1
        if count % 50 == 0:
            usage(f'{count} actions')
            problem = alive()
            if problem:
                events.append(dict(kind='stuck', where=f'{count} actions', detail=problem, trail=list(trail)))
                print(f'STUCK at {count} actions: {problem}', flush=True)
                restart()
        if int(sh('df /sdcard | tail -1').split()[3]) < 40_000_000:
            print('stopping: less than 40 GB free', flush=True)
            break
    usage(f'end after {count} actions')


def clean(before):
    # a take still running has no index yet: leave the app so it stops, then wait for the file
    sh('input keyevent HOME'); time.sleep(10)
    new = sorted(f for f in M['files']() - before if f.startswith(('IMG_', 'VID_')))
    broken = []
    for name in new:
        UI['adb']('pull', f'{CAM}/{name}', f'{D}/{name}')
        probe = (['ffprobe', '-v', 'error'] if name.endswith('.mp4')
                 else ['ffmpeg', '-v', 'error', '-xerror', '-i'] if not name.endswith('.dng') else None)
        tail = ['-f', 'null', '-'] if probe and probe[0] == 'ffmpeg' else []
        bad = (sp.run(probe + [f'{D}/{name}'] + tail, capture_output=True).returncode if probe
               else os.path.getsize(f'{D}/{name}') < 100_000)
        if bad:
            broken.append(name)  # kept on the phone and here for a look
            continue
        os.remove(f'{D}/{name}')
    for name in new:
        if name not in broken:
            sh(f'rm "{CAM}/{name}"')
    print(f'{len(new)} files made, unreadable files: {broken}', flush=True)
    if broken:
        events.append(dict(kind='unplayable', files=broken))


if __name__ == '__main__':
    args = sys.argv[1:]
    if not args or args[0] not in ('storm', 'chaos'):
        sys.exit(__doc__)
    with M['device_lock']():
        sh('logcat -c -b crash')
        before = M['files']()
        try:
            if args[0] == 'storm':
                storm()
            else:
                chaos(float(args[1]) if len(args) > 1 else 30, int(args[2]) if len(args) > 2 else 1)
        finally:
            json.dump(events, open(f'{D}/{args[0]}.json', 'w'), indent=1)
            clean(before)
            sh('input keyevent HOME; input keyevent SLEEP')
            crashes = collections.Counter(e['kind'] for e in events if e['kind'] != 'usage')
            print('summary', dict(crashes), 'log', f'{D}/{args[0]}.json', flush=True)
    sys.exit(1 if crashes else 0)
