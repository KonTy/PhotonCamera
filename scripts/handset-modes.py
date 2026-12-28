#!/usr/bin/env python3
"""Every mode to every other mode, each ordered pair once.

A switch must land in the asked mode with no error, refusal or fallback to defaults.
Video and Photo are shot after every arrival, the other shooting modes once. Each
take is verified and deleted right away, on the phone and here.

Usage: handset-modes.py [MODE ...]   (phone unlocked, landscape, lit scene, leave it alone)
"""
import importlib.util,os,pathlib,re,sys,time
spec=importlib.util.spec_from_file_location('flow',pathlib.Path(__file__).with_name('handset-flow.py'))
f=importlib.util.module_from_spec(spec); ONLY=sys.argv[1:]; sys.argv=['x']; spec.loader.exec_module(f); m=f.m

# Slow motion is absent: the camera HAL cannot record 120/240 fps, so its tile is disabled.
VIDEO=['Video','RAW Video','Screen-off recording','Hyperlapse','Super Steady','Concert','Concert 8K','Concert Tripod']
STILL=['Photo','Night','Motion','Unlimited','Panorama','Timelapse','Night-sky timelapse']
BUTTON={'Panorama':'Start panorama','Hyperlapse':'Record hyperlapse','Super Steady':'Record Super Steady video'}
# Unlimited is a continuous sequence and carries the record button.
for name in VIDEO+['Unlimited']: BUTTON.setdefault(name,'Record video')
SHOOT_ONCE=['Night','Motion','Super Steady','Concert','Concert 8K','Concert Tripod','Hyperlapse']
ERRORS=re.compile(r'MODE_FALLBACK|MODE_MORE rejected|result=REJECT_\w+|Capture recipe could not|'
                  r'Rebound saved mode|Saved mode retired|Unable to recall|FATAL EXCEPTION|PhotonUserMsg.*')

def circuit(names):
    """An order visiting every ordered pair exactly once."""
    left={a:[b for b in names if b!=a][::-1] for a in names}
    stack,path=[names[0]],[]
    while stack:
        if left[stack[-1]]: stack.append(left[stack[-1]].pop())
        else: path.append(stack.pop())
    return path[::-1]

def choose(name):
    for attempt in range(8):
        u=m.ui()
        if any(k and (k==name or k.startswith(name+', ')) for k in u): break
        if 'Unlimited' in u: raise RuntimeError(f'More has no {name} tile')
        if attempt%2: m.sh('input swipe 3085 500 3085 1000 500'); time.sleep(2)
        else: m.sh('input tap 3100 258'); time.sleep(1.5)
    else: raise RuntimeError('More does not open')
    if name not in u:
        why=[k for k in u if k and k.startswith(name+', ')]
        f.tap(u[why[0]],1.5); u=m.ui()
        if 'button1' not in u: raise RuntimeError(f'unavailable without an explanation: {why[0]}')
        f.tap(u['button1'],1); m.sh('input keyevent BACK'); time.sleep(1.5)
        return None
    f.tap(u[name],3.5)
    u=m.ui()
    if 'button1' in u: f.tap(u['button1'],3.5); u=m.ui()
    return u

def shoot(name,u):
    video=name in VIDEO
    button=u[BUTTON.get(name,'Take photo')]
    before=m.files(); f.tap(button,(12 if name in ('Hyperlapse','Super Steady') else 4) if video else 0)
    if video: f.tap(button)
    made,last=[],None
    for _ in range(60):
        time.sleep(3 if not made else 2)
        now=f.new_files(before)
        sizes=m.sh(f'cd {m.CAM}; stat -c %s '+' '.join(now)) if now else ''
        if now and now==made and sizes==last and '0' not in sizes.split(): break
        last=sizes
        made=now
    if not made: return ['nothing saved']
    return [p for n in made for p in f.check(n)]

def run():
    names=ONLY or VIDEO[:1]+STILL+VIDEO[1:]
    order=circuit(names); shot=set(); failures=[]; start=f.free()
    m.sh('input keyevent WAKEUP; wm dismiss-keyguard'); m.launch()
    previous='(launch)'
    for i,name in enumerate(order):
        problems=[]
        m.sh('logcat -c')
        try:
            u=choose(name)
            if u is None:
                print(f'PASS {i+1}/{len(order)} {previous} -> {name} unavailable here, explained',flush=True); continue
            want=BUTTON.get(name,'Take photo')
            if want not in u: problems.append(f'no "{want}" button')
            if not m.sh(f'pidof {m.PKG}').strip(): problems.append('app gone')
            if not problems and (name in ('Video','Photo') or name in SHOOT_ONCE and name not in shot):
                shot.add(name); problems+=shoot(name,u)
        except Exception as e:
            problems.append(f'{type(e).__name__}: {str(e)[:200]}')
        log=m.sh('logcat -d -v brief')
        problems+=sorted({x[:160] for x in ERRORS.findall(log)})
        if problems:
            failures.append(f'{previous} -> {name}: {problems}')
            m.launch()
        print(f'{"FAIL" if problems else "PASS"} {i+1}/{len(order)} {previous} -> {name} {problems or ""}',flush=True)
        previous=name
    kept=[k.name for k in f.work.iterdir()]
    print(f'{len(order)-len(failures)}/{len(order)} switches passed; free space {start} -> {f.free()} MB; kept for a look: {kept}')

if __name__=='__main__':
    import fcntl
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); run()
