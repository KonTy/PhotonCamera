#!/usr/bin/env python3
"""Timelapse and night-sky (stacked) timelapse: a movie of every frame taken, each night frame stacked.

Usage: handset-timelapse.py [--dark] [CASE_SUBSTRING ...]   (phone unlocked and lying still)
Only files a case made are removed, and only once it passed.
"""
import importlib.util,json,pathlib,sys,time
spec=importlib.util.spec_from_file_location('h',pathlib.Path(__file__).with_name('handset-hyperlapse.py'))
h=importlib.util.module_from_spec(spec); args=sys.argv[1:]; sys.argv=['x']; spec.loader.exec_module(h)
m=h.m; sh=m.sh
GATE=h.SEGMENT_GATE
BROADCAST=f'am broadcast -a {m.PKG}.DEBUG_LAPSE -p {m.PKG}'
FRAMES=3

def hook(extras): sh(f'{BROADCAST} {extras}'); time.sleep(5)
def hook_log(): return sh("logcat -d | grep PhotonLapseDebug | grep -v adbd | tail -4; true")

def select(mode,extras):
    """The app may ask before switching lens or format; answer like a user and ask again."""
    sh('logcat -c'); hook(f'--es mode {mode} {extras} --es cmd status')
    if 'selected=false' in hook_log():
        u=m.ui(); assert 'button1' in u,('mode refused',mode)
        m.hit(u,'button1',5); sh('logcat -c'); hook(f'--es mode {mode} {extras} --es cmd status')
    assert 'selected=false' not in hook_log(),('mode refused',mode)

def case(mode,limit):
    def run():
        m.launch(); sh(f'echo 20 > {GATE}')
        try:
            before=m.files(); select(mode,f'--ei tlCount {FRAMES} --ei tlPeriod 2'); hook('--es cmd start')
            end=time.time()+limit; movies=[]
            while time.time()<end and not movies:
                time.sleep(10); movies=sorted(f for f in m.files()-before if f.startswith('TIMELAPSE_') and f.endswith('.mp4'))
            time.sleep(5)
            info=dict(files=movies)
            if len(movies)!=1: return info,[f'expected one movie, got {movies}; {hook_log()[-300:]}']
            got,local=h.probe(movies[0]); problems=[]
            if got is None: return info,[f'{movies[0]} does not open']
            info.update(got)
            if got['frames']!=FRAMES: problems.append(f"{got['frames']} frames, took {FRAMES}")
            pathlib.Path(local).unlink()
            if mode=='nightsky':
                manifest=json.loads(sh(f'cat {m.CAM}/{movies[0]}.json'))
                info['contributors']=[f['contributors'] for f in manifest['frames']]
                if not all(f['aligned'] and f['contributors']>=2 for f in manifest['frames']):
                    problems.append(f"not every frame was stacked: {info['contributors']}")
            return info,problems
        finally:
            # Hands the app's own settings back even when the case failed.
            hook('--es mode hyperlapse --es cmd status'); sh(f'rm -f {GATE}')
    return run

CASES=[('timelapse',case('timelapse',120)),('night-sky stacked timelapse',case('nightsky',600))]

if __name__=='__main__':
    wanted=[a for a in args if a!='--dark']
    picked=[c for c in CASES if not wanted or any(w in c[0] for w in wanted)]
    with m.device_lock():
        m.require_scene('--dark' in args)
        failed=m.run(picked,f'{m.D}/timelapse.json')
    print('results in',m.D); sys.exit(m.exit_code(failed))
