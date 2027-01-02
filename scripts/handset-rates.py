#!/usr/bin/env python3
"""Rates already proven on this phone must stay selectable on every rear lens.

At 8K, 30 and 60 fps are picked from the top bar: no dialog, no change of resolution,
and the take really has that rate. Takes are deleted once verified.

Usage: handset-rates.py   (phone unlocked, landscape, lit scene, Video already at 8K)
"""
import importlib.util,pathlib,sys,time
spec=importlib.util.spec_from_file_location('flow',pathlib.Path(__file__).with_name('handset-flow.py'))
f=importlib.util.module_from_spec(spec); sys.argv=['x']; spec.loader.exec_module(f); m=f.m

def rate(name):
    out=f.sp.run(['ffprobe','-v','error','-select_streams','v','-count_packets','-show_entries',
                  'stream=nb_read_packets,duration,width','-of','csv=p=0',str(f.work/name)],capture_output=True,text=True).stdout
    width,duration,packets=out.split(',')[:3]
    return int(width),int(packets)/float(duration)

def run():
    m.sh('input keyevent WAKEUP; wm dismiss-keyguard'); m.launch()
    u=m.mode('Video'); failures=0
    for lens in ('1x','0.6x','3x','9.8x'):
        for fps in (60,30):
            problems=[]
            try:
                m.hit(m.ui(),lens,3)
                u=m.ui(); m.hit(u,[c for c in m.chips(u) if c.startswith('FPS ')][0],1.5)
                menu=m.ui(); m.hit(menu,[k for k in menu if k and k.lstrip('\u2713 ')==f'{fps} fps'][0],2.5)
                u=m.ui()
                if 'button1' in u: m.sh('input keyevent BACK'); time.sleep(1); problems.append('asks to change other settings')
                else:
                    before=m.files(); f.tap(u['Record video'],5); f.tap(u['Record video'],8)
                    made=f.new_files(before)
                    if len(made)!=1 or not made[0].endswith('.mp4'): problems.append(f'expected one video, got {made}')
                    for name in made:
                        m.UI['adb']('pull',f'{m.CAM}/{name}',str(f.work/name))
                        width,got=rate(name)
                        if width!=7680 or abs(got-fps)>2: problems.append(f'recorded {width} wide at {got:.1f} fps')
                        problems+=f.check(name)
            except Exception as e:
                problems.append(f'{type(e).__name__}: {str(e)[:200]}')
            failures+=bool(problems)
            print(f'{"FAIL" if problems else "PASS"} 8K{fps} {lens} {problems or ""}',flush=True)
    print(f'{8-failures}/8 passed; kept for a look: {[k.name for k in f.work.iterdir()]}')
    return failures

if __name__=='__main__':
    with m.device_lock():
        m.require_scene(False); sys.exit(m.exit_code(run()))
