#!/usr/bin/env python3
"""On-screen cues follow what was chosen: the lens highlight, the shutter and the setting chips.

Usage: handset-ui-cues.py   (phone unlocked, landscape, leave it alone; takes no photos or video)
"""
import importlib.util,sys,time,re,fcntl,pathlib
spec=importlib.util.spec_from_file_location('m',pathlib.Path(__file__).resolve().parent/'handset-matrix.py')
m=importlib.util.module_from_spec(spec); sys.argv=['x']; spec.loader.exec_module(m)
LENS=re.compile(r'(0\.6|1|3|9\.8)x')

def nodes():
    x=m.sh('uiautomator dump /data/local/tmp/cues.xml >/dev/null 2>&1; cat /data/local/tmp/cues.xml')
    return [dict(re.findall(r'([\w-]+)="([^"]*)"',n)) for n in re.findall(r'<node [^>]*>',x)]
def lenses(n):
    return {a['text']:a for a in n if LENS.fullmatch(a.get('text',''))}
def tap(a):
    x,y,r,b=map(int,re.findall(r'\d+',a['bounds'])); m.sh(f'input tap {(x+r)//2} {(y+b)//2}')

def check(problems,mode,lens,when):
    n=nodes(); lit=[t for t,a in lenses(n).items() if a['selected']=='true']
    if lit!=[lens]: problems.append(f'{mode} {when}: tapped {lens}, highlighted {lit or "nothing"}')
    shutter='Record video' if mode=='Video' else 'Take photo'
    if not any(a.get('content-desc')==shutter or a.get('text')==shutter for a in n):
        problems.append(f'{mode} {when}: no "{shutter}" button')

def main():
    problems=[]
    for mode in ('Photo','Video','Night','Video','Photo'):
        m.mode(mode)
        for lens in ('1x','3x','1x','9.8x','3x','0.6x','3x','1x'):
            a=lenses(nodes()).get(lens)
            if not a: problems.append(f'{mode}: no {lens} button'); continue
            tap(a); time.sleep(2.5); check(problems,mode,lens,'after tap')
            # the highlight must still be right once the camera has settled
            time.sleep(2.5); check(problems,mode,lens,'settled')
    m.mode('Video'); m.hit(m.ui(),'1x',3)
    for fps in ('30 fps','60 fps','30 fps'):
        m.pick('FPS',fps)
        if f'FPS {fps}' not in m.chips(m.ui()): problems.append(f'Video: FPS chip does not show {fps}')
    for p in problems: print('  ',p)
    print('PASS ui cues' if not problems else f'FAIL ui cues: {len(problems)} wrong')
    return 1 if problems else 0

if __name__=='__main__':
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); m.launch(); sys.exit(main())
