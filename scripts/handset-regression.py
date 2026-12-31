#!/usr/bin/env python3
"""Full handset regression: most demanding first, then every other suite.

Usage: handset-regression.py OUTPUT_DIR [group ...]     groups: demanding photo video slowmo
       stability zoom modes scripts (default: all)
Every file on the phone when the run starts is the owner's and is never touched; files made by
the run are removed from the phone. No test photo or video is kept: each is copied to temporary
storage only while it is checked, and OUTPUT_DIR holds just logs and results. Leave the phone
plugged in, unlocked and alone, in a lit room: picture checks are skipped in the dark.
"""
import importlib.util,sys,time,re,json,os,subprocess as sp,fcntl,pathlib,atexit,shutil,tempfile
if len(sys.argv)<2: sys.exit(__doc__)
OUT=os.path.abspath(sys.argv[1]); os.makedirs(OUT+'/failed',exist_ok=True)
SCRATCH=tempfile.mkdtemp(prefix='photon-regression-')
atexit.register(shutil.rmtree,SCRATCH,True)
os.environ['MATRIX_DIR']=SCRATCH
HERE=pathlib.Path(__file__).resolve().parent
args=sys.argv[2:] or ['demanding','photo','video','slowmo','stability','zoom','modes','scripts']
spec=importlib.util.spec_from_file_location('m',HERE/'handset-matrix.py'); m=importlib.util.module_from_spec(spec)
sys.argv=['x']; spec.loader.exec_module(m)
CAM,PKG,sh=m.CAM,m.PKG,m.sh
_adb=m.UI['adb']
def adb(*args):
    # a long take is tens of GB; the default limit for a pull is ten minutes
    if args[0]=='pull': return sp.check_output(['adb','-s','3B164H00N0900000',*args],timeout=7200,stdin=sp.DEVNULL)
    return _adb(*args)
m.UI['adb']=adb
BASE=m.files()
open(f'{OUT}/baseline-{time.strftime("%Y%m%d-%H%M%S")}.txt','w').write('\n'.join(sorted(BASE))+'\n')
src=open(m.__file__).read()
# long takes need longer than the matrix default to decode
exec(src[src.index('def luma(path):'):src.index('def analyze')].replace('timeout=900','timeout=7200'),m.__dict__)
_an=m.analyze
def analyze(name,*a,**k):
    info,problems=_an(name,*a,**k)
    br=sp.run(['ffprobe','-v','error','-select_streams','v:0','-show_entries','stream=bit_rate','-of','csv=p=0',f'{m.D}/{name}'],capture_output=True,text=True).stdout.strip()
    info['mbps']=round(int(br)/1e6,1) if br.isdigit() else None
    return info,problems
m.analyze=analyze
def health():
    return dict(tomb=set(sh('ls /data/tombstones').split()),
        pids={n:sh(f'pidof {n}').strip() for n in ('cameraserver','audioserver')}|{'camprov':sh("ps -A -o PID,NAME | grep -E 'camera.*provider|camera\\.provider' | awk '{print $1}' | tr '\\n' ' '").strip(),'audiohal':sh("ps -A -o PID,NAME | grep -E 'audio.*(service|hal)|audiohalservice' | awk '{print $1}' | tr '\\n' ' '").strip()})
def battery():
    b=sh('dumpsys battery'); return int(re.search(r'level: (\d+)',b)[1]),int(re.search(r'temperature: (\d+)',b)[1])/10
def thermal(): return int(re.search(r'Thermal Status: (\d+)',sh('dumpsys thermalservice'))[1])
def top(): return sh('dumpsys activity activities | grep -m1 topResumedActivity')
def media(): return m.files()-BASE
def drop_copies():
    for f in pathlib.Path(SCRATCH).rglob('*'):
        if f.suffix in ('.mp4','.jpg','.dng','.heic','.png'): f.unlink()
def sweep():
    """Remove only files this run made, and any copy left from checking them."""
    for n in sorted(media()):
        if not re.match(r'(VID|IMG|HYPERLAPSE|SUPER_STEADY)_\d{8}_',n): print('     UNEXPECTED file left alone',n); continue
        assert n not in BASE
        sh(f'rm "{CAM}/{n}"')
    drop_copies()
def chips_now():
    return m.chips(m.ui())
def setup(mode,lens,settings):
    u=m.ui()
    want='Record video' if mode=='Video' else 'Take photo'
    if want not in u or mode=='Night' or mode=='Photo': m.mode(mode)
    m.hit(m.ui(),lens,3)
    if mode=='Video':
        u=m.ui()
        if any(c.startswith('FPS ') and 'slow' in c for c in m.chips(u)):
            m.pick('FPS','30 fps')
    for n,l in settings: m.pick(n,l)
    shown=chips_now(); missing=[f'{n} {l}' for n,l in settings if not any(c.startswith(n+' ') and l.lower().split()[0] in c.lower() for c in shown)]
    return shown,missing
def video(lens,settings,fps,seconds=8,audio=True):
    def f():
        shown,missing=setup('Video',lens,settings)
        info,problems=m.record('x',seconds,fps,audio=audio)
        if missing: problems.append(f'setting not kept: {missing}')
        return info,problems
    return f
def still(mode,lens,settings=(),wait=60):
    def f():
        shown,missing=setup(mode,lens,settings)
        info,problems=m.photo(mode,wait)
        if missing: problems.append(f'setting not kept: {missing}')
        return info,problems
    return f
def v(res,fps,br=None,codec='H.265 10-bit',rng='SDR',steady='Off',aspect=None):
    s=[('RES',res),('CODEC',codec),('RANGE',rng),('STEADY',steady),('FPS',f'{fps} fps')]
    if br: s.append(('BITRATE',br))
    return s
LENSES=('1x','0.6x','3x','9.8x')
def demanding():
    c=[]
    for l in LENSES: c.append((f'{l} 8K60 H.265 10-bit 200M',video(l,v('7680x4320',60,'200 Mbit/s'),60)))
    for r in ('HLG10','HDR10'): c.append((f'1x 8K60 {r} 200M',video('1x',v('7680x4320',60,'200 Mbit/s',rng=r),60)))
    for r in ('HLG10','HDR10'): c.append((f'1x 8K30 {r}',video('1x',v('7680x4320',30,'200 Mbit/s',rng=r),30)))
    for fps in (60,30): c.append((f'1x 8K{fps} APV',video('1x',v('7680x4320',fps,codec='APV'),fps)))
    for l in LENSES:
        for fps in (240,120):
            def f(l=l,fps=fps):
                setup('Video',l,[('RES','3840x2160'),('CODEC','H.265 10-bit'),('STEADY','Off'),('FPS',f'{fps} fps slow-mo')])
                return m.record('slow',5,30,audio=False)
            c.append((f'{l} slow motion {fps} fps',f))
    for l in LENSES:
        c.append((f'{l} open gate 4:3 60',video(l,v('40',60,'200 Mbit/s'),60)))
        c.append((f'{l} 4K60 HDR10 200M',video(l,v('3840x2160',60,'200 Mbit/s',rng='HDR10'),60)))
        c.append((f'{l} 4K60 APV',video(l,v('3840x2160',60,codec='APV'),60)))
    c.append(('long take 1x 8K60 200M 5 min',video('1x',v('7680x4320',60,'200 Mbit/s'),60,seconds=300)))
    c.append(('long take 1x 4K60 HDR10 Standard 10 min',video('1x',v('3840x2160',60,'130 Mbit/s',rng='HDR10',steady='Standard'),60,seconds=600)))
    c.append(('1x Photo 200 MP',still('Photo','1x',[('RES','200 MP')],90)))
    for l in LENSES: c.append((f'{l} Photo 50 MP RAW+JPEG',still('Photo',l,[('RES','50 MP'),('FORMAT','RAW + JPEG')],90)))
    def burst(res,fmt,n):
        def f():
            setup('Photo','1x',[('RES',res),('FORMAT',fmt),('FRAMES','1'),('BRACKET','Off')])
            x,y,r,b=m.ui()['Take photo']; before=m.files()
            for i in range(n): sh(f'input tap {(x+r)//2} {(y+b)//2}'); time.sleep(.7)
            time.sleep(45); new=sorted(f for f in m.files()-before if not f.startswith('.'))
            jp=[f for f in new if f.endswith('.jpg')]; dng=[f for f in new if f.endswith('.dng')]
            bad=[]
            for f_ in new:
                m.UI['adb']('pull',f'{CAM}/{f_}',f'{m.D}/{f_}')
                if f_.endswith('.jpg') and sp.run(['ffmpeg','-v','error','-xerror','-i',f'{m.D}/{f_}','-f','null','-'],capture_output=True).returncode: bad.append(f_)
                if os.path.getsize(f'{m.D}/{f_}')<100000: bad.append('tiny '+f_)
                os.remove(f'{m.D}/{f_}')
            assert 'Take photo' in m.ui()
            p=[] if len(jp)==n else [f'{len(jp)} of {n} taps saved a JPEG']
            if 'RAW' in fmt and len(dng)!=len(jp): p.append(f'{len(dng)} DNG for {len(jp)} JPEG')
            return dict(jpg=len(jp),dng=len(dng)),p+([f'bad {bad}'] if bad else [])
        return f
    c.append(('burst 10 taps 50 MP RAW+JPEG',burst('50 MP','RAW + JPEG',10)))
    c.append(('burst 10 taps 12 MP RAW+JPEG',burst('12','RAW + JPEG',10)))
    for l in LENSES: c.append((f'{l} Night RAW+JPEG',nightshot(l)))
    for l in ('3x','9.8x'): c.append((f'{l} photo is not black',lit(still('Photo',l,[('RES','12'),('FORMAT','JPEG')]))))
    return c
def lit(fn):
    """A picture check that means nothing in a dark room is reported as not tested."""
    def f():
        l=lux()
        if l is not None and l<5: return dict(lux=l),[f'NOT TESTED: room too dark ({l} lux)']
        return fn()
    return f
def run(name,cases):
    res=[]; path=f'{OUT}/{name}.json'
    if os.path.exists(path):
        res=[r for r in json.load(open(path)) if not any(p.startswith('HARNESS') for p in r['problems'])]
        done={r['case'] for r in res}; cases=[c for c in cases if c[0] not in done]
    streak=0
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); sh('logcat -b crash -c'); m.launch()
        for case,fn in cases:
            lvl,temp=battery()
            if lvl<25: print('STOP battery',lvl); break
            while temp>44 or thermal()>=3: print('cooling',temp,thermal(),flush=True); sh('input keyevent SLEEP'); time.sleep(120); lvl,temp=battery(); m.launch()
            if 'photoncamera' not in top(): m.launch()
            h=health(); sh('logcat -c'); t=time.time()
            try: info,problems=fn()
            except Exception as e:
                info,problems={},[f'HARNESS/UI {type(e).__name__}: {str(e)[:300]}']
            away='photoncamera' not in top()
            crash=sh('logcat -d -b crash | grep -E "Exception:|Fatal signal|>>>" | tail -3').strip()
            if crash: problems.append('CRASH '+crash[-300:]); sh('logcat -b crash -c')
            err=sh('logcat -d -s CameraUIView:* CaptureController:* | grep -E "Rebound saved mode|recall cancelled|MODE_FALLBACK|MODE_MORE rejected" | tail -2').strip()
            if err: problems.append('APP ERROR '+err[-200:])
            h2=health()
            if h2['tomb']-h['tomb']: problems.append(f'tombstone {sorted(h2["tomb"]-h["tomb"])}')
            for k,p in h['pids'].items():
                if p!=h2['pids'][k]: problems.append(f'{k} restarted {p}->{h2["pids"][k]}')
            soft=sh("logcat -d | grep -E 'c2[.]android[.](hevc|avc|apv)[.]encoder' | head -2").strip()
            if soft: problems.append('SOFTWARE encoder '+soft[-200:])
            lvl,temp=battery(); info.update(batt=lvl,temp=temp,thermal=thermal(),secs=round(time.time()-t))
            if problems:
                open(f'{OUT}/failed/{re.sub("[^A-Za-z0-9]+","_",case)}.log','w').write(sh('logcat -d -t 4000'))
            if away: problems.append('camera no longer in front: '+top().strip()[-90:])
            sweep()
            if problems: m.launch()
            res.append(dict(case=case,info=info,problems=problems)); json.dump(res,open(path,'w'),indent=1)
            print(('PASS' if not problems else 'FAIL'),case,'|',{k:v for k,v in info.items() if k not in ('chips','log','file')},'|',problems,flush=True)
            streak=streak+1 if any(p.startswith('HARNESS') for p in problems) else 0
            if streak>=3:
                print('STOP three harness failures in a row',flush=True); sys.exit(3)
    print('done',name,sum(not r['problems'] for r in res),'of',len(res))

def lux():
    r=re.findall(r'^\s*\d+ \(ts=[^)]*\) ([\d.]+),',sh("dumpsys sensorservice 2>/dev/null | grep -A50 'Ambient Light Sensor Non-wakeup: last'"),re.M)
    return float(r[-1]) if r else None
def patch(mm):
    def mode(name):
        for attempt in range(8):
            u=mm.ui()
            if any(k and (k==name or k.startswith(name+', ')) for k in u): break
            if 'Unlimited' in u: raise RuntimeError(f'More has no {name} tile')
            if attempt%2: mm.sh('input swipe 3085 500 3085 1000 500'); time.sleep(2)
            else: mm.sh('input tap 3100 258'); time.sleep(1.5)
        else: raise RuntimeError('More does not open')
        mm.hit(u,name,3.5); u=mm.ui()
        if 'button1' in u: mm.hit(u,'button1',3.5); u=mm.ui()
        assert ('Record video' if name=='Video' else 'Take photo') in u,('mode',name)
        return u
    mm.mode=mode
    an=mm.analyze
    def analyze(name,*a,**k):
        info,problems=an(name,*a,**k)
        l=lux()
        if l is not None and l<5:
            dark=[p for p in problems if 'near-black' in p]
            if dark: info['dark']=f'picture not judged ({l} lux)'
            problems=[p for p in problems if p not in dark]
        return info,problems
    mm.analyze=analyze
patch(m)
def nightshot(lens):
    def f():
        shown,missing=setup('Night',lens,[('FRAMES','Auto'),('FORMAT','RAW + JPEG')])
        before=m.files(); x,y,r,b=m.ui()['Take photo']; sh(f'input tap {(x+r)//2} {(y+b)//2}')
        for i in range(60):
            time.sleep(3); new=m.files()-before
            if any(n.endswith('.jpg') for n in new): break
        time.sleep(6); new=sorted(m.files()-before); info={'files':[],'lux':lux()}; p=[]
        for n in new:
            d=f'{m.D}/{n}'; m.UI['adb']('pull',f'{CAM}/{n}',d)
            if n.endswith('.jpg'):
                q=sp.run(['ffprobe','-v','error','-show_entries','stream=width,height','-of','csv=p=0',d],capture_output=True,text=True).stdout.strip()
                if not q: p.append('unreadable '+n)
                info['files'].append(f'{n} {q}')
            else:
                tags=m.dng_tags(d); info['files'].append(f'{n} {tags[256][0]}x{tags[257][0]}')
            os.remove(d)
        if not any(n.endswith('.jpg') for n in new): p.append('no JPEG')
        if not any(n.endswith('.dng') for n in new): p.append('no DNG')
        return info,p
    return f
def scripts():
    """The speed and screen scripts drive the phone themselves and take the device lock."""
    with open('/tmp/oppo-device.lock','a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); m.launch(); setup('Video','1x',[('RES','7680x4320')])
    for name in ('ui-cues','flow','rates','modes','lockswipe','pullpanel','perf'):
        with open(f'{OUT}/handset-{name}.log','w') as log:
            try: code=sp.run([sys.executable,str(HERE/f'handset-{name}.py')],stdout=log,stderr=sp.STDOUT,timeout=7200).returncode
            except sp.TimeoutExpired: code='timeout'
        sweep()
        print('PASS' if code==0 else 'FAIL',f'handset-{name}.py','|',open(f'{OUT}/handset-{name}.log').read().strip()[-300:],flush=True)

if __name__=='__main__':
    for a in args:
        if a=='demanding': run(a,demanding())
        elif a=='scripts': scripts()
        else: run(a,getattr(m,'suite_'+a)())
