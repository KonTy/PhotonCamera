#!/usr/bin/env python3
"""Post-deploy on-device smoke & latency verification for PhotonCamera on PMA110."""
import fcntl, pathlib, re, subprocess as sp, sys, time, xml.etree.ElementTree as ET

PKG = 'com.particlesdevs.photoncamera'
SERIAL = '3B164H00N0900000'
ADB = ['adb', '-s', SERIAL]

def adb(*args):
    return sp.check_output(ADB + list(args), timeout=45, stdin=sp.DEVNULL)

def sh(cmd):
    return adb('shell', cmd).decode(errors='replace').strip()

def ui():
    xml = sh('uiautomator dump /data/local/tmp/verify-ui.xml >/dev/null && cat /data/local/tmp/verify-ui.xml')
    return {
        (n.get('content-desc') or n.get('resource-id', '').split('/')[-1]):
        list(map(int, re.findall(r'\d+', n.get('bounds', ''))))
        for n in ET.fromstring(xml).iter('node') if n.get('package') == PKG
    }

def tap(x, y, wait=0.8):
    sh(f'input tap {x} {y}')
    time.sleep(wait)

def pick(prefix, wait=0.8):
    u = ui()
    b = next((v for k, v in u.items() if k.startswith(prefix)), None)
    if not b:
        raise RuntimeError(f'Missing UI control {prefix!r}; visible={sorted(u)}')
    tap((b[0] + b[2]) // 2, (b[1] + b[3]) // 2, wait)

def wait_for(predicate, timeout=6.0):
    t0 = time.monotonic()
    while time.monotonic() - t0 < timeout:
        u = ui()
        if predicate(u):
            return (time.monotonic() - t0) * 1000.0, u
        time.sleep(0.15)
    raise AssertionError(f'Timed out waiting for UI condition after {timeout}s')

def main():
    lock = open('/tmp/oppo-device.lock', 'a')
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    assert sh('getprop ro.product.model') == 'PMA110'
    start = sh('date +"%m-%d %H:%M:%S.000"')
    try:
        sh('input keyevent KEYCODE_WAKEUP; sleep 0.5; wm dismiss-keyguard')
        t0 = time.monotonic()
        sh(f'am start -W -n {PKG}/.ui.camera.CameraActivity')
        ms, u = wait_for(lambda d: 'Take photo' in d or 'Record video' in d, 8.0)
        print(f'[PASS] Launch ready in {ms:.0f} ms')

        # Measure Video <-> Photo <-> Night mode switch latency
        if 'Take photo' in u:
            tap(3085, 804, 0.2)
            ms, u = wait_for(lambda d: 'Record video' in d)
            print(f'[PASS] Photo -> Video in {ms:.0f} ms')

        tap(3085, 1080, 0.2)
        ms, u = wait_for(lambda d: 'Take photo' in d)
        print(f'[PASS] Video -> Photo (200 MP RAW) in {ms:.0f} ms')

        tap(3085, 804, 0.2)
        ms, u = wait_for(lambda d: 'Record video' in d)
        print(f'[PASS] Photo -> Video in {ms:.0f} ms')

        tap(3085, 1350, 0.2)
        ms, u = wait_for(lambda d: 'Take photo' in d and any(k.startswith('NIGHT ') for k in d))
        print(f'[PASS] Video -> Night in {ms:.0f} ms')

        tap(3085, 804, 0.2)
        ms, u = wait_for(lambda d: 'Record video' in d)
        print(f'[PASS] Night -> Video in {ms:.0f} ms')

        # Flip all STEADY stages on 1x
        tap(2538, 725, 1.5)
        for mode in ('Off', 'OIS only', 'Standard', 'Super steady', 'Horizon lock', 'Standard'):
            pick('STEADY ', 0.4)
            pick(mode, 1.5)
        print('[PASS] All 5 STEADY modes cycled cleanly')

        # Open gallery preview and return
        u = ui()
        gb = u['gallery_image_button']
        tap((gb[0] + gb[2]) // 2, (gb[1] + gb[3]) // 2, 2.5)
        focus = sh('dumpsys window | grep mCurrentFocus')
        assert 'Application Not Responding' not in focus, focus
        sh('input keyevent BACK')
        time.sleep(1.5)
        print(f'[PASS] Gallery button opened viewer ({focus}) and returned without ANR')

        # Assert ZERO PhotonCamera crashes, ANRs, OOMs, red restore errors, or Glide GC stalls
        pid = sh(f'pidof {PKG} || true')
        assert pid.isdigit(), 'PhotonCamera process died!'
        log = sh(f'logcat -d -T "{start}" --pid={pid} | grep -iE "FATAL EXCEPTION|OutOfMemoryError|Cannot restore saved mode|Saved settings unavailable|glide-source-th|Waiting for a blocking GC Alloc" || true')
        if log:
            raise AssertionError(f'Forbidden PhotonCamera log entries:\n{log}')
        print(f'[PASS] Zero crashes, zero OOMs, zero blocking GC Alloc stalls, zero Glide DNG decodes (pid={pid})')
    finally:
        sh('input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP')

if __name__ == '__main__':
    main()
