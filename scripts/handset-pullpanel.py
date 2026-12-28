#!/usr/bin/env python3
"""The zoom pull panel opens clear of the edge, drags, and comes back where it was left.

Usage: handset-pullpanel.py   (phone unlocked, landscape, leave it alone)
The panel's remembered place is put back to where it was found.
"""
import importlib.util,pathlib,sys,time
spec=importlib.util.spec_from_file_location('m',pathlib.Path(__file__).with_name('handset-matrix.py'))
m=importlib.util.module_from_spec(spec); sys.argv=['x']; spec.loader.exec_module(m)
WIDTH=3168

def panel():
    m.hit(m.ui(),'Zoom pull',2)
    u=m.ui(); assert 'Move panel' in u, ('no panel',[k for k in u if k][-8:]); return u
def close(u): m.hit(u,'\u2715',1.5)
def drag(u,dx,dy):
    x,y,r,b=u['Move panel']; x,y=(x+r)//2,(y+b)//2
    m.sh(f'input swipe {x} {y} {x+dx} {y+dy} 600'); time.sleep(1); return m.ui()['Move panel']

def run():
    m.sh('input keyevent WAKEUP; wm dismiss-keyguard'); m.launch()
    u=panel(); start=u['Move panel']; gap=WIDTH-u['\u2715'][2]; problems=[]
    moved=drag(u,-500,120)
    if abs((start[0]-moved[0])-500)>60 or abs((moved[1]-start[1])-120)>60: problems.append(f'drag moved {start} -> {moved}')
    close(m.ui()); m.launch(); u=panel()
    if abs(u['Move panel'][0]-moved[0])>10 or abs(u['Move panel'][1]-moved[1])>10: problems.append(f'not remembered: {moved} -> {u["Move panel"]}')
    pushed=drag(u,2000,0)
    if m.ui()['\u2715'][2]>WIDTH: problems.append(f'panel leaves the screen {pushed}')
    u=m.ui(); back=drag(u,start[0]-pushed[0],start[1]-pushed[1]); close(m.ui())
    print(f'edge gap at first: {gap} px; restored {back} (was {start})')
    print('PASS pull panel' if not problems else f'FAIL pull panel {problems}')

if __name__=='__main__':
    import fcntl
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); run()
