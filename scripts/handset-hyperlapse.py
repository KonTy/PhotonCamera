#!/usr/bin/env python3
"""Hyperlapse: every speed and size records, assembles and plays at the right length, and a hike
recording survives what happens in a pocket.

Usage: handset-hyperlapse.py [--dark] [CASE_SUBSTRING ...]   (phone unlocked, landscape, leave it alone)
Only files a case made are removed, and only once it passed.
"""
import importlib.util,json,pathlib,subprocess as sp,sys,time
spec=importlib.util.spec_from_file_location('m',pathlib.Path(__file__).with_name('handset-matrix.py'))
m=importlib.util.module_from_spec(spec); args=sys.argv[1:]; sys.argv=['x']; spec.loader.exec_module(m)
from handset_checks import hyperlapse_problems
sh,CAM,PKG=m.sh,m.CAM,m.PKG
DATA=f'/sdcard/Android/data/{PKG}/files'
QUEUE=f'{DATA}/lapse-queue'
SIZES={'1080p':(1920,1080),'4K':(3840,2160)}
SEGMENT_GATE=f'{DATA}/lapse_segment_seconds'
COVER_ITEM='1658 363'

def queued():
    return sh(f'find {QUEUE} -name "*.lapse" -o -name "part_*" 2>/dev/null').split()

def finished(before):
    return sorted(f for f in m.files()-before if f.startswith('HYPERLAPSE_') and 'SOURCE' not in f)

def wait_render(before,limit):
    """The movie is done when it exists, nothing is queued and it has stopped growing."""
    size=None; end=time.time()+limit
    while time.time()<end:
        time.sleep(5)
        made=finished(before)
        if not made or queued(): continue
        now=sh(f'cd {CAM}; stat -c %s '+' '.join(made))
        if now==size: return made
        size=now
    return finished(before)

def probe(name):
    local=f'{m.D}/{name}'; m.UI['adb']('pull',f'{CAM}/{name}',local)
    out=sp.run(['ffprobe','-v','error','-select_streams','v:0','-count_packets','-show_entries',
                'stream=width,height,nb_read_packets,duration,bit_rate','-of','json',local],capture_output=True,text=True)
    if out.returncode: return None,local
    s=json.loads(out.stdout)['streams'][0]
    return dict(width=int(s['width']),height=int(s['height']),frames=int(s['nb_read_packets']),
                duration=float(s['duration']),mbps=round(int(s.get('bit_rate',0))/1e6,1)),local

def prepare(speed,size):
    m.launch(); m.mode('Hyperlapse'); time.sleep(2)
    m.pick('SPEED',f'{speed}x'); m.pick('RES',f'{size}30')
    u=m.ui(); assert 'Record hyperlapse' in u, ('not ready',list(u)[-10:])
    return u['Record hyperlapse'],u

def case(speed,size,seconds,during=None,segment=None):
    def run():
        # The screen cannot be read while it records, so positions are taken beforehand.
        button,u=prepare(speed,size)
        if segment: sh(f'echo {segment} > {SEGMENT_GATE}')
        try:
            before=m.files(); sh('logcat -c'); start=time.time(); m.tap(button)
            time.sleep(3)
            if during: during(u)
            time.sleep(max(0,seconds-(time.time()-start)))
            m.tap(button); recorded=time.time()-start
            made=wait_render(before,max(420,seconds*6))
        finally:
            if segment: sh(f'rm -f {SEGMENT_GATE}')
        info=dict(recorded=round(recorded,1),files=made)
        if len(made)!=1: return info,[f'expected one finished movie, got {made}; queued {queued()}']
        got,local=probe(made[0])
        if got is None: return info,[f'{made[0]} does not open']
        info.update(got)
        problems=hyperlapse_problems(got,recorded,speed,SIZES[size])
        luma,code,err=m.luma(local,1800)
        if code or err.strip(): problems.append('decode error '+err.strip()[:120])
        if luma and sum(x<22 for x in luma)>len(luma)//20: problems+=m.black(f'{made[0]}: black frames',m.NOTES)
        pathlib.Path(local).unlink()
        return info,problems
    return run

def power(u):
    sh('input keyevent SLEEP'); time.sleep(20); sh('input keyevent WAKEUP; sleep 1; wm dismiss-keyguard'); time.sleep(5)
def home(u):
    sh('input keyevent HOME'); time.sleep(10); sh(f'am start -n {PKG}/.ui.camera.CameraActivity'); time.sleep(4)
def volume(u):
    sh('input keyevent VOLUME_DOWN'); time.sleep(2); sh('input keyevent VOLUME_UP'); time.sleep(2)
def cover(u):
    chip=[x for x in u if x and x.startswith('SOR ')]
    assert chip,'no Screen off chip'
    m.hit(u,chip[0],1.5)
    # The only item of its menu, "Black screen + red dot", centred under the chip.
    sh(f'input tap {COVER_ITEM}'); time.sleep(3)
    power(u)
    # The cover ignores Back so a pocket cannot dismiss it; a double tap does.
    sh('input tap 1500 700 & sleep .12; input tap 1500 700; wait'); time.sleep(2)
def lenses(u):
    for lens in ('3x','9.8x','0.6x','1x'):
        m.hit(u,lens,4)

def killed():
    """A crash or flat battery costs at most the part being written; the rest is still assembled."""
    button,_=prepare(30,'1080p'); sh(f'echo 10 > {SEGMENT_GATE}')
    try:
        before=m.files(); m.tap(button); time.sleep(75); sh(f'am force-stop {PKG}')
    finally:
        sh(f'rm -f {SEGMENT_GATE}')
    time.sleep(3); m.launch(); made=wait_render(before,240)
    info=dict(files=made)
    if len(made)!=1: return info,[f'nothing recovered after the app was killed: {made}; queued {queued()}']
    got,local=probe(made[0]); pathlib.Path(local).unlink()
    info.update(got or {})
    return info,([] if got and got['frames']>=15 else ['recovered movie is empty or broken'])

def cases():
    out=[]
    for size in SIZES:
        out.append((f'2x {size}',case(2,size,12)))
        out.append((f'8x {size}',case(8,size,32)))
        for speed in (30,60,120): out.append((f'{speed}x {size}',case(speed,size,speed)))
    out+=[('30x 4K in parts',case(30,'4K',90,segment=10)),
          ('30x power button',case(30,'1080p',90,during=power)),
          ('30x screen off cover then power',case(30,'1080p',100,during=cover)),
          ('30x home and back',case(30,'1080p',60,during=home)),
          ('30x volume keys',case(30,'1080p',45,during=volume)),
          ('30x lens changes',case(30,'4K',60,during=lenses)),
          ('30x app killed',killed)]
    return out

if __name__=='__main__':
    wanted=[a for a in args if a!='--dark']
    picked=[c for c in cases() if not wanted or any(w in c[0] for w in wanted)]
    with m.device_lock():
        m.require_scene('--dark' in args)
        failed=m.run(picked,f'{m.D}/hyperlapse.json')
    print('results in',m.D); sys.exit(m.exit_code(failed))
