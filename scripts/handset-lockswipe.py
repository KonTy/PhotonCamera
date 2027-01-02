#!/usr/bin/env python3
"""Screen off, screen on, camera over the lock screen, phone held upright: a swipe up leaves.

Runs both upright poses. A downward swipe must not leave, and no swipe may leave while
recording; that take is verified and deleted.

Usage: handset-lockswipe.py   (test phone without a PIN, lit scene, leave it alone)
"""
import importlib.util,pathlib,sys,time
spec=importlib.util.spec_from_file_location('flow',pathlib.Path(__file__).with_name('handset-flow.py'))
f=importlib.util.module_from_spec(spec); sys.argv=['x']; spec.loader.exec_module(f); m=f.m
POSE=f'am broadcast -a {m.PKG}.UI_ORIENTATION_TEST --ei degrees'

def locked(): return 'isKeyguardShowing=true' in m.sh('dumpsys window | grep isKeyguardShowing || true')
def camera(): return m.PKG in m.sh('dumpsys window | grep mCurrentFocus')

def lock_and_open(degrees):
    m.sh(f'am force-stop {m.PKG}; input keyevent 223; sleep 2; input keyevent 224; sleep 1')
    m.sh(f'am start -n {m.PKG}/.ui.camera.CameraActivity'); time.sleep(4)
    m.sh(f'{POSE} {degrees}'); time.sleep(2)
    assert locked() and camera(), 'camera is not over the lock screen'

def swipe(degrees,up=True):
    """Along the long side of the window; which end is the bottom depends on the pose."""
    w,h=3168,1440
    ends=[w-20,w-1200]                       # degrees 0: the right edge is at the bottom
    if degrees==180: ends=[20,1200]
    if not up: ends.reverse()
    m.sh(f'input swipe {ends[0]} {h//2} {ends[1]} {h//2+10} 200'); time.sleep(2.5)

def run():
    if m.sh('locksettings get-disabled').strip()!='false': sys.exit('this test needs a swipe lock screen')
    results=[]
    def case(name,body):
        try: problems=body() or []
        except Exception as e: problems=[f'{type(e).__name__}: {str(e)[:200]}']
        results.append(not problems)
        print(f'{"FAIL" if problems else "PASS"} {name} {problems or ""}',flush=True)
    try: cases(case)
    finally: m.sh(f'{POSE} -1')
    print(f'{sum(results)}/{len(results)} passed; kept for a look: {[k.name for k in f.work.iterdir()]}')
    return len(results)-sum(results)

def cases(case):
    for degrees in (0,180):
        def leaves():
            lock_and_open(degrees); swipe(degrees,up=False)
            if not (locked() and camera()): return ['a downward swipe left the camera']
            swipe(degrees)
            return ['still locked'] if locked() else ['still in the camera'] if camera() else []
        case(f'upright swipe, pose {degrees}',leaves)
    def recording():
        lock_and_open(0); m.hit(m.ui(),'1x',2)
        m.sh('input tap 3085 808'); time.sleep(4)
        u=m.ui(); before=m.files(); f.tap(u['Record video'],4)
        try: swipe(0); stayed=locked() and camera()
        finally: f.tap(u['Record video'],8)
        made=f.new_files(before)
        problems=[p for n in made for p in f.check(n)]
        if not stayed: problems.append('left while recording')
        if len(made)!=1: problems.append(f'{len(made)} video files')
        return problems
    case('a take is not ended by the swipe',recording)

if __name__=='__main__':
    with m.device_lock():
        m.require_scene(False); sys.exit(m.exit_code(run()))
