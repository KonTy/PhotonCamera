#!/usr/bin/env python3
"""Handset performance check: start time, shot and take latency, long-take frame drops,
memory and heat. Timings are taken on the phone so adb round trips do not count.

Usage: handset-perf.py [MINUTES_PER_LONG_TAKE]   (phone unlocked, landscape, lit scene)
0 minutes skips the long takes. Test media is deleted once it checks out.
"""
import importlib.util,pathlib,re,statistics,sys,time
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent))
from handset_checks import over_budget
spec=importlib.util.spec_from_file_location('flow',pathlib.Path(__file__).with_name('handset-flow.py'))
f=importlib.util.module_from_spec(spec); args=sys.argv[1:]; sys.argv=['x']; spec.loader.exec_module(f); m=f.m
sh,CAM,PKG=m.sh,m.CAM,m.PKG
MINUTES=next((float(a) for a in args if a!='--dark'),3)
FAILURES=[]

def fail(problem):
    FAILURES.append(problem); print(f'FAIL {problem}',flush=True)

def heat():
    return int(re.search(r'temperature: (\d+)',sh('dumpsys battery'))[1])/10
def memory():
    found=re.search(r'TOTAL PSS:\s+(\d+)',sh(f'dumpsys meminfo {PKG}'))
    return int(found[1])//1024 if found else None
centre=m.centre

def timed_save(button,pattern,hold=0):
    """Seconds from the tap (or the stop tap) until a new file exists, and until it stops growing."""
    x,y=centre(button)
    start=f'input tap {x} {y}; sleep {hold}; ' if hold else ''
    out=sh(f'cd {CAM}; old=$(ls | grep -cE "{pattern}"); {start}t0=$(date +%s%3N); input tap {x} {y}; i=0; '
           f'while [ $(ls | grep -cE "{pattern}") -le $old ] && [ $i -lt 200 ]; do sleep .1; i=$((i+1)); done; '
           f't1=$(date +%s%3N); f=$(ls -t | grep -E "{pattern}" | head -1); a=x; b=$(stat -c %s "$f"); t2=$t1; '
           'while [ "$a" != "$b" ]; do a=$b; t2=$(date +%s%3N); sleep 1; b=$(stat -c %s "$f"); done; '
           'echo $i $((t1-t0)) $((t2-t0))')
    polls,shown,settled=map(int,out.split()[-3:])
    # the loop below only counts a file that did not exist before this tap
    return None if polls>=200 else (shown/1000,settled/1000)

def report(name,values):
    good=[v for v in values if v is not None]
    if good:
        print(f'PERF {name}: median {statistics.median(good):.2f}s, worst {max(good):.2f}s, '
              f'{len(good)}/{len(values)} runs',flush=True)
    for problem in over_budget(name,values): fail(problem)

def app_start():
    times=[]
    for _ in range(5):
        out=sh(f'am force-stop {PKG}; sleep 1; am start -W -n {PKG}/.ui.camera.CameraActivity')
        found=re.search(r'TotalTime: (\d+)',out); times.append(int(found[1])/1000 if found else None)
        time.sleep(3)
    report('app start to first screen',times)

def photos():
    m.launch(); m.mode('Photo'); m.hit(m.ui(),'1x',3)
    u=m.ui(); shown=m.chips(u)
    before=m.files()
    saved=[timed_save(u['Take photo'],r'\.(jpg|heic|dng)$') or (None,None) for _ in range(5) if not time.sleep(6)]
    shots={n.rsplit('.',1)[0] for n in m.new_media(before)}
    if len(shots)<5: fail(f'only {len(shots)} of 5 photos saved')
    print('photo settings',shown)
    report('shutter to photo file',[s[0] for s in saved]); report('shutter to photo finished',[s[1] for s in saved])

def takes():
    m.mode('Video'); m.hit(m.ui(),'1x',3)
    u=m.ui(); shown=m.chips(u)
    done=[]
    for _ in range(5):
        before=m.files(); x,y=centre(u['Record video']); sh(f'input tap {x} {y}; sleep 6')
        if not m.new_media(before):
            fail('record tap made no file'); done.append(None); continue
        done.append(timed_stop(x,y)); time.sleep(3)
    print('video settings',shown)
    report('stop tap to finished video',done)

def timed_stop(x,y):
    out=sh(f'cd {CAM}; f=$(ls -t | grep "mp4$" | head -1); t0=$(date +%s%3N); input tap {x} {y}; a=x; '
           'b=$(stat -c %s "$f"); t1=$t0; while [ "$a" != "$b" ]; do a=$b; t1=$(date +%s%3N); sleep .5; '
           'f=$(ls -t | grep "mp4$" | head -1); b=$(stat -c %s "$f"); done; echo $((t1-t0))')
    return int(out.split()[-1])/1000

def long_take(label,settings,fps):
    m.launch(); m.mode('Video'); m.hit(m.ui(),'1x',3)
    for name,value in settings: m.pick(name,value)
    before_heat,before_memory=heat(),memory()
    seconds=int(MINUTES*60); readings=[]
    def during():
        for _ in range(int(seconds//30)):
            time.sleep(30); readings.append((heat(),memory()))
    info,problems=m.record(label,2,fps,during=during)
    if info.get('dur',0)<seconds: problems.append(f'only {info.get("dur")}s of {seconds}s')
    FAILURES.extend(problems)
    print(f'{"FAIL" if problems else "PASS"} long take {label} | {info.get("size")} {info.get("fps")} fps, '
          f'{info.get("dur")} s, longest frame {info.get("maxgap_ms")} ms | {problems}',flush=True)
    print(f'PERF {label}: battery {before_heat}->{heat()} C, app memory {before_memory}->{memory()} MB, '
          f'during {readings}',flush=True)

def main():
    steps=[app_start,photos,takes]
    base=[('CODEC','H.265 10-bit'),('RANGE','SDR'),('STEADY','Off')]
    for label,res,fps in (('4K60','3840x2160',60),('8K30','7680x4320',30)) if MINUTES else ():
        steps.append(lambda label=label,res=res,fps=fps:
                     long_take(label,base+[('RES',res),('FPS',f'{fps} fps')],fps))
    for step in steps:
        before=m.files()
        try:
            step()
            for name in f.new_files(before):
                for problem in f.check(name): fail(problem)
        except Exception as e:
            fail(f'perf step: {type(e).__name__}: {str(e)[:300]}')

if __name__=='__main__':
    with m.device_lock():
        m.require_scene('--dark' in args); main(); sys.exit(m.exit_code(len(FAILURES)))
