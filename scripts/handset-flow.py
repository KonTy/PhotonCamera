#!/usr/bin/env python3
"""The everyday path: Video, over to Photo, change the resolution, back to Video, record.

Video must come back exactly as it was left and every take must play with a picture.
Test files are checked and deleted right away, on the phone and here.

Usage: handset-flow.py [ROUNDS]   (phone unlocked, landscape, lit scene)
"""
import importlib.util,json,os,pathlib,shutil,subprocess as sp,sys,tempfile,time
spec=importlib.util.spec_from_file_location('m',pathlib.Path(__file__).with_name('handset-matrix.py'))
m=importlib.util.module_from_spec(spec); args=sys.argv[1:]; sys.argv=['x']; spec.loader.exec_module(m)
ROUNDS=int(args[0]) if args else 4
work=pathlib.Path(tempfile.mkdtemp(prefix='flow-',dir=os.environ.get('MATRIX_DIR')))

def centre(box): return (box[0]+box[2])//2,(box[1]+box[3])//2
def tap(box,wait=0.0):
    x,y=centre(box); m.sh(f'input tap {x} {y}'); time.sleep(wait)

def check(name):
    """Problems in one new file; it is removed from the phone only when it is good."""
    local=work/name; m.UI['adb']('pull',f'{m.CAM}/{name}',str(local))
    problems=[]
    if name.endswith('.json'):
        local.unlink(); m.sh(f'rm "{m.CAM}/{name}"'); return []
    if name.endswith('.mp4'):
        probe=sp.run(['ffprobe','-v','error','-of','json','-show_streams',str(local)],capture_output=True,text=True)
        if probe.returncode: return [f'{name} does not open']
        streams=json.loads(probe.stdout)['streams']
        if name.startswith('VID_') and not any(s['codec_type']=='audio' for s in streams): problems.append(f'{name} has no sound')
    decode=sp.run(['ffmpeg','-nostdin','-v','error','-i',str(local),'-map','0:v:0','-vf','scale=64:36,format=gray',
                   '-f','rawvideo','-'],capture_output=True)
    if decode.returncode or decode.stderr: problems.append(f'{name} does not decode cleanly')
    frames=[decode.stdout[i:i+2304] for i in range(0,len(decode.stdout),2304)]
    dark=sum(1 for f in frames if max(f)<40)
    if not frames or dark: problems.append(f'{name}: {dark} of {len(frames)} frames black')
    if not problems:
        local.unlink(); m.sh(f'rm "{m.CAM}/{name}"')
    return problems

def new_files(before):
    return sorted(f for f in m.files()-before if f.startswith(('VID_','IMG_','HYPERLAPSE_','SUPER_STEADY_')))

def free(): return int(m.sh('df /sdcard | tail -1').split()[3])//1024

def run():
    m.sh('input keyevent WAKEUP; wm dismiss-keyguard'); m.launch()
    start_free=free(); failures=0
    lenses=('1x','0.6x','3x','9.8x')
    for i in range(ROUNDS):
        lens=lenses[i%len(lenses)]; problems=[]
        try:
            u=m.mode('Video'); m.hit(u,lens,3); want=m.chips(m.ui())
            u=m.mode('Photo'); m.hit(u,lens,3); m.pick('RES','200 MP' if lens=='1x' else '50 MP'); time.sleep(2)
            before=m.files(); tap(m.ui()['Take photo'],12)
            made=new_files(before)
            if not made: problems.append('no photo')
            for name in made: problems+=check(name)
            # Leave the phone as its owner had it: 200 MP saves RAW only.
            if lens=='1x': m.pick('RES','50 MP'); time.sleep(2)
            u=m.mode('Video'); time.sleep(2); got=m.chips(m.ui())
            if got!=want: problems.append(f'video changed: {want} -> {got}')
            u=m.ui(); before=m.files(); tap(u['Record video'],5)
            x,y=centre(u['Record video']); m.sh(f'input tap {x} {y}'); time.sleep(8)
            made=new_files(before)
            if len(made)!=1: problems.append(f'{len(made)} video files')
            for name in made: problems+=check(name)
        except Exception as e:
            problems.append(f'{type(e).__name__}: {str(e)[:250]}')
        failures+=bool(problems)
        print(f'{"FAIL" if problems else "PASS"} round {i+1} {lens} | {problems}',flush=True)
    kept=list(work.iterdir())
    if not kept: shutil.rmtree(work)
    print(f'{ROUNDS-failures}/{ROUNDS} rounds passed; free space {start_free} -> {free()} MB; kept for a look: {[k.name for k in kept]}')

if __name__=='__main__':
    import fcntl
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); run()
