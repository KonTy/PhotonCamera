#!/usr/bin/env python3
"""Handset test matrix: record or shoot every mode, then check the saved files for
black or missing frames, gaps, silent audio and crashes. Uses the top bar like a user.

Usage: handset-matrix.py {video|modes|slowmo|photo|stability|zoom} [...]   (phone unlocked, landscape)
MATRIX_DIR sets where files are pulled for checking; long clips need tens of GB.
"""
import struct,sys,time,fcntl,json,re,os,tempfile,pathlib,contextlib,subprocess as sp
from fractions import Fraction
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/'tools/video-lab'))
from edges import UI,PKG,sh,ui,hit
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent))
from handset_checks import DARK_PREVIEW_LUMA,PROBLEM_LOG,black,exit_code,scene_is_dark,setting_kept,verdict
MEDIA=('VID_','IMG_','HYPERLAPSE_','TIMELAPSE_','SUPER_STEADY_')
LOCK='/tmp/oppo-device.lock'
NOTES=[]  # findings a dark scene made impossible to judge, for the case in progress
D=tempfile.mkdtemp(prefix='photon-matrix-',dir=os.environ.get('MATRIX_DIR')); CAM='/sdcard/DCIM/Camera'
MODES={'Video':808,'Photo':1085,'Night':1362}
def files(): return set(sh(f'ls {CAM}').split())
@contextlib.contextmanager
def device_lock():
    """One owner for the phone; scripts started by an owner share its lock."""
    if os.environ.get('PHOTON_LOCK_HELD'): yield; return
    with open(LOCK,'a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX); os.environ['PHOTON_LOCK_HELD']='1'
        try: yield
        finally: del os.environ['PHOTON_LOCK_HELD']
def new_media(before):
    return sorted(f for f in files()-before if f.startswith(MEDIA))
def clean_case(before,problems,notes):
    """Delete what this case made once it passed; keep and name it otherwise."""
    made=new_media(before)
    if problems or notes:
        if made: print('     kept on the phone for a look:',made,flush=True)
        return made
    for name in made: sh(f'rm "{CAM}/{name}"')
    return []
def crash_lines():
    """Crashes of any buffer and save or recorder errors since the last logcat clear."""
    return sh(f"logcat -d -b main,crash adbd:S '*:V' | grep -E '{PROBLEM_LOG}' | tail -3 | cut -c1-220")
def centre(box): return (box[0]+box[2])//2,(box[1]+box[3])//2
def tap(box,wait=0.0):
    x,y=centre(box); sh(f'input tap {x} {y}'); time.sleep(wait)
def find_tile(name):
    """The mode's entry on screen, opening More until it shows."""
    for attempt in range(8):
        u=ui()
        found=[k for k in u if k and (k==name or k.startswith(name+', '))]
        if found: return u,found[0]
        if 'Unlimited' in u: raise RuntimeError(f'More has no {name} tile')
        if attempt%2: sh('input swipe 3085 500 3085 1000 500'); time.sleep(2)
        else: sh('input tap 3100 258'); time.sleep(1.5)
    raise RuntimeError('More does not open')
def launch():
    sh('input keyevent WAKEUP; sleep .3; wm dismiss-keyguard'); time.sleep(3); UI['adb']('wait-for-device')
    sh('input keyevent WAKEUP; sleep .3; wm dismiss-keyguard'); sh(f'am force-stop {PKG}'); sh(f'am start -W -n {PKG}/.ui.camera.CameraActivity'); time.sleep(3.5)
def mode(name):
    """Choose any mode like a user: on the side bar, else in More."""
    if name in MODES:
        sh(f'input tap 3085 {MODES[name]}'); time.sleep(3.5); u=ui()
        assert ('Record video' if name=='Video' else 'Take photo') in u, ('mode',name,list(u)[-12:])
        return u
    u,found=find_tile(name)
    hit(u,found,3.5); u=ui()
    if 'button1' in u: hit(u,'button1',3.5); u=ui()
    return u
def scene_dark():
    """Judge the light from the live preview, without making a file."""
    launch(); sh('screencap -p /sdcard/photon-scene.png'); shot=f'{D}/scene.png'
    UI['adb']('pull','/sdcard/photon-scene.png',shot); sh('rm /sdcard/photon-scene.png')
    out=sp.run(['ffmpeg','-v','error','-i',shot,'-vf','crop=iw/2:ih/2,scale=1:1,format=gray','-f','rawvideo','-'],capture_output=True,check=True).stdout
    os.remove(shot)
    return out[0]<DARK_PREVIEW_LUMA
def require_scene(allow_dark):
    """Fix the light once for the whole run; child scripts inherit it."""
    if 'PHOTON_DARK' in os.environ: return
    dark=scene_dark()
    if dark and not allow_dark: sys.exit('The preview is dark: light the scene, or pass --dark to skip picture judging')
    os.environ['PHOTON_DARK']='1' if dark else '0'
def chips(u): return [k for k in u if k and re.match(r'(RES|FORMAT|CODEC|FLASH|ASPECT|STEADY|RANGE|FPS|BITRATE|FRAMES|BRACKET) ',k)]
def pick(name,label):
    """Choose through the top bar like a user; returns a note when the app adjusted something."""
    u=ui(); k=[x for x in u if x and x.startswith(name+' ')]
    if not k: raise RuntimeError(f'no {name} chip: {chips(u)}')
    if k[0][len(name)+1:].split(',')[0]==label: return
    hit(u,k[0],1.5); menu=ui()
    if set(chips(menu))==set(chips(u)) and not any(x and x.startswith('\u2713') for x in menu):
        time.sleep(1.5); hit(ui(),k[0],1.5); menu=ui()  # the first tap fell into an animation
    for i in range(5):
        m=[x for x in menu if x and x.lstrip('\u2713 ')==label] or [x for x in menu if x and x.lstrip('\u2713 ').startswith(label)]
        if m: break
        v=[x for x in menu if x and ('fps' in x or 'Mbit' in x)]
        if not v: break
        x,y,r,b=menu[v[0]]; sh(f'input swipe {x+40} {y+300} {x+40} {max(150,y-200)} 300'); time.sleep(1); menu=ui()
    if not m:
        sh('input keyevent BACK'); time.sleep(1); raise RuntimeError(f'{name}: no option {label!r} in {[x for x in menu if x][:14]}')
    hit(menu,m[0],2.5); u=ui()
    if 'button1' in u:
        msg=sh("uiautomator dump /data/local/tmp/m.xml >/dev/null; grep -o 'text=\"[^\"]*\"[^>]*id/message' /data/local/tmp/m.xml | head -1")
        print('    dialog:',msg[:160]); hit(u,'button1',3)
def luma(path,timeout=900):
    out=sp.run(['ffmpeg','-v','error','-xerror','-i',path,'-map','0:v:0','-vf','scale=192:108,format=yuv420p,signalstats,metadata=print:key=lavfi.signalstats.YAVG:file=-','-fps_mode','passthrough','-enc_time_base:v','demux','-f','null','-'],capture_output=True,text=True,timeout=timeout)
    return [float(x) for x in re.findall(r'YAVG=([\d.]+)',out.stdout)], out.returncode, out.stderr[-300:]
def analyze(name,want_fps=None,seconds=None,audio=True):
    p=f'{D}/{name}'; problems=[]
    info=json.loads(sp.check_output(['ffprobe','-v','error','-show_streams','-of','json',p]))['streams']
    v=[s for s in info if s['codec_type']=='video'][0]; a=[s for s in info if s['codec_type']=='audio']
    y,rc,err=luma(p,7200)
    if rc or err.strip(): problems.append('decode error '+err.strip()[:150])
    dark=sum(1 for x in y if x<22)
    if dark: problems+=black(f'{dark}/{len(y)} near-black frames',NOTES)
    pts=sorted(float(x.strip(',')) for x in sp.check_output(['ffprobe','-v','error','-select_streams','v:0','-show_entries','packet=pts_time','-of','csv=p=0',p],text=True).split() if x.strip(','))
    if len(set(pts))!=len(pts): problems.append(f'{len(pts)-len(set(pts))} duplicate timestamps')
    dur=pts[-1]-pts[0] if len(pts)>1 else 0; fps=(len(pts)-1)/dur if dur else 0
    gaps=sum(1 for i in range(1,len(pts)) if pts[i]-pts[i-1]>1.7/(want_fps or fps or 30))
    if want_fps and abs(fps-want_fps)>1.5: problems.append(f'fps {fps:.1f} not {want_fps}')
    if gaps: problems.append(f'{gaps} frame gaps at s=' + str([(round(pts[i]-pts[0],2), round((pts[i]-pts[i-1])*1000)) for i in range(1,len(pts)) if pts[i]-pts[i-1]>1.7/(want_fps or fps or 30)][:6]) + ' (s, ms)')
    if seconds and dur<seconds-2.5: problems.append(f'only {dur:.1f}s of {seconds}s')
    peak=None
    if audio:
        if not a: problems.append('NO AUDIO')
        else:
            lv=sp.run(['ffmpeg','-hide_banner','-nostats','-i',p,'-map','0:a:0','-af','volumedetect','-f','null','-'],capture_output=True,text=True).stderr
            m=re.search(r'max_volume: ([-\d.]+)',lv); peak=float(m[1]) if m else None
            if peak is None or peak<=-80: problems.append(f'silent audio {peak}')
            if abs(float(a[0]['duration'])-float(v['duration']))>0.5: problems.append('audio/video length differ')
    return dict(size=f"{v['width']}x{v['height']}",codec=v['codec_name'],profile=v.get('profile'),transfer=v.get('color_transfer'),fps=round(fps,2),dur=round(dur,1),frames=len(y),luma=round(sum(y)/len(y),1) if y else None,minluma=min(y) if y else None,audio_peak=peak,maxgap_ms=max((round((b-a)*1000) for a,b in zip(pts,pts[1:])),default=None)),problems
def record(case,seconds=8,want_fps=None,audio=True,during=None,inspect=None):
    u=ui(); assert 'Record video' in u, ('not ready',list(u)[-10:])
    shown=chips(u); before=files(); start=sh('date +"%m-%d %H:%M:%S.000"')
    x,y,r,b=u['Record video']; cx,cy=(x+r)//2,(y+b)//2
    sh(f'input tap {cx} {cy}'); time.sleep(seconds)
    stopped=during() if during else None
    if stopped!='stopped': sh(f'input tap {cx} {cy}')
    new=set()
    for i in range(20):
        time.sleep(2); new={f for f in files()-before if f.endswith('.mp4') and not f.startswith('.')}
        if new and 'Record video' in ui(): break
    log=sh(f'logcat -d -T "{start}" adbd:S "*:V" | grep -E "FATAL EXCEPTION|ANR in {PKG}|RecordingHealth|recorder failed|Recording failed|VIDEO_.*FAIL|PhotonUserMsg" | cut -c20-220 | tail -4')
    if not new: return dict(chips=shown),['NO FILE '+log]
    name=sorted(new)[-1]; UI['adb']('pull',f'{CAM}/{name}',f'{D}/{name}')
    info,problems=analyze(name,want_fps,seconds,audio); info['file']=name; info['chips']=shown
    asked=re.search(r'RES (\d+)x(\d+)',' '.join(shown))
    if asked and sorted(map(int,asked.groups()))!=sorted(map(int,info['size'].split('x'))):
        problems.append(f"recorded {info['size']} with {asked[0]} chosen")
    if re.search(PROBLEM_LOG,log): problems.append(log)
    if len(new)>1: problems.append(f'{len(new)} files')
    if problems or log: info['log']=log
    if inspect: problems+=inspect(f'{D}/{name}')
    # a clip with black frames is kept for a look at what was black
    if not any('near-black' in p for p in problems+NOTES): os.remove(f'{D}/{name}')
    return info,problems
def rescales(path):
    """Zoom factor of each frame over the one before, found by trying scaled copies."""
    import numpy as np
    from PIL import Image
    w,h=320,180
    raw=sp.run(['ffmpeg','-v','error','-i',path,'-vf',f'scale={w}:{h},format=gray','-fps_mode','passthrough','-f','rawvideo','-'],capture_output=True,check=True).stdout
    frames=np.frombuffer(raw,np.uint8).reshape(-1,h,w).astype(np.float32)
    core=(slice(20,h-20),slice(36,w-36))
    def norm(a): return (a-a.mean())/(a.std()+1e-3)
    def zoomed(a,f):
        cw,ch=w/f,h/f
        return np.asarray(Image.fromarray(a).resize((w,h),Image.BILINEAR,box=((w-cw)/2,(h-ch)/2,(w+cw)/2,(h+ch)/2)))
    def match(a,b):
        x=norm(a[core])
        return min(float(((x-norm(np.roll(b,(dy,dx),(0,1))[core]))**2).mean()) for dx in (-3,0,3) for dy in (-3,0,3))
    out=[]
    for a,b in zip(frames,frames[1:]):
        best=(match(a,b),1.0)
        for step in (.01,.02,.03,.045,.06,.08,.1,.13,.16,.2):
            best=min(best,(match(zoomed(a,1+step),b),1+step),(match(a,zoomed(b,1+step)),1/(1+step)))
        out.append(best[1])
    return out
def dng_tags(path):
    """Dimensions and strip table of every IFD."""
    out={}
    with open(path,'rb') as f:
        f.seek(4); todo=[struct.unpack('<I',f.read(4))[0]]
        while todo:
            f.seek(todo.pop()); n=struct.unpack('<H',f.read(2))[0]
            for e in [f.read(12) for _ in range(n)]:
                tag,typ,count,value=struct.unpack('<HHII',e)
                if tag not in (256,257,273,279,330,34665): continue
                kind='H' if typ==3 else 'I'
                if count*struct.calcsize(kind)<=4: values=struct.unpack('<%d%s'%(count,kind),e[8:8+count*struct.calcsize(kind)])
                else:
                    back=f.tell(); f.seek(value); values=struct.unpack('<%d%s'%(count,kind),f.read(count*struct.calcsize(kind))); f.seek(back)
                if tag in (330,34665): todo.extend(values)
                else: out[tag]=list(values)
    return out
def photo(case,wait=14):
    u=ui(); assert 'Take photo' in u, ('not ready',list(u)[-10:])
    shown=chips(u); before=files(); start=sh('date +"%m-%d %H:%M:%S.000"')
    hit(u,'Take photo',1)
    new=set()
    for i in range(int(wait*2)):
        time.sleep(2); new={f for f in files()-before if f.lower().endswith(('.jpg','.dng','.heic')) and not f.startswith('.')}
        if new: time.sleep(5); new={f for f in files()-before if f.lower().endswith(('.jpg','.dng','.heic')) and not f.startswith('.')}; break
    log=sh(f'logcat -d -T "{start}" adbd:S "*:V" | grep -E "FATAL EXCEPTION|ANR in {PKG}|ImageSavingError|timed out|PhotonUserMsg" | cut -c20-220 | tail -4')
    if not new: return dict(chips=shown),['NO PHOTO '+log]
    for name in new:
        prev=None
        while (size:=sh(f'stat -c %s {CAM}/{name}'))!=prev: prev=size; time.sleep(4)
    info=dict(chips=shown,files=[]); problems=[]
    form=next((c[7:] for c in shown if c.startswith('FORMAT ')),'')
    for wanted in (('.dng',) if 'RAW' in form else ())+(('.jpg',) if 'JPEG' in form else ()):
        if not any(n.lower().endswith(wanted) for n in new): problems.append(f'no {wanted} for {form}')
    if re.search(PROBLEM_LOG,log): problems.append(log)
    for name in sorted(new):
        UI['adb']('pull',f'{CAM}/{name}',f'{D}/{name}'); p=f'{D}/{name}'; size=os.path.getsize(p)
        if name.lower().endswith('.dng'):
            # One strip per row on maximum-resolution files, so ask a decoder for the layout.
            tags=dng_tags(p)
            offsets,counts=tags.get(273,[]),tags.get(279,[])
            if not offsets or max(o+c for o,c in zip(offsets,counts))>size: problems.append(f'{name}: truncated DNG')
            else:
                raw=open(p,'rb'); samples=b''
                for i in range(0,len(offsets),max(1,len(offsets)//64)):
                    raw.seek(offsets[i]); samples+=raw.read(min(counts[i],4096))
                values=struct.unpack('<%dH'%(len(samples)//2),samples)
                info['files'].append(f'{name} {tags[256][0]}x{tags[257][0]} max {max(values)}')
                if max(values)-min(values)<16: problems+=black(f'{name}: flat/black raw',NOTES)
        else:
            y,rc,err=luma(p)
            dims=sp.run(['ffprobe','-v','error','-show_entries','stream=width,height','-of','csv=p=0',p],capture_output=True,text=True).stdout.split()
            info['files'].append(f'{name} {dims[0] if dims else "?"} luma {y[0] if y else None}')
            if rc or not y: problems.append(f'{name}: unreadable {err[:100]}')
            elif y[0]<22: problems+=black(f'{name}: BLACK photo',NOTES)
        os.remove(p)
    if log: info['log']=log
    return info,problems
def run(cases,out):
    res=[]
    with device_lock():
        launch()
        for case,fn in cases:
            t=time.time(); NOTES.clear(); sh('logcat -c -b main,crash'); before=files()
            try: info,problems=fn()
            except Exception as e:
                info,problems={},[f'HARNESS/UI {type(e).__name__}: {str(e)[:300]}']; launch()
            crash=crash_lines()
            if crash: problems.append('APP CRASH '+crash[-300:])
            clean_case(before,problems,NOTES)
            if problems: launch()
            res.append(dict(case=case,info=info,problems=problems,not_judged=list(NOTES)))
            print(verdict(problems,NOTES),case,'|',{k:v for k,v in info.items() if k not in ('chips','log','file')},'|',problems,flush=True)
            if problems: print('     chips',info.get('chips'),'\n     log',info.get('log'))
            json.dump(res,open(out,'w'),indent=1)
        sh('input keyevent HOME; input keyevent SLEEP')
    return sum(bool(r['problems']) for r in res)

def suite_video():
    def vid(lens,settings,fps,seconds=8,**kw):
        def f():
            u=ui()
            if 'Record video' not in u: mode('Video')
            hit(ui(),lens,3)
            for n,l in settings: pick(n,l)
            return record(f'{lens} {settings}',seconds,fps,**kw)
        return f
    base=[('RES','3840x2160'),('CODEC','H.265 10-bit'),('STEADY','Off')]
    cases=[]
    for lens in ('1x','0.6x','3x','9.8x'):
        for fps in (60,30):
            cases.append((f'{lens} 4K{fps} 10-bit',vid(lens,base+[('FPS',f'{fps} fps')],fps)))
    for fps in (60,30): cases.append((f'1x 8K{fps}',vid('1x',[('RES','7680x4320'),('CODEC','H.265 10-bit'),('FPS',f'{fps} fps')],fps)))
    for fps in (60,30): cases.append((f'1x 1080p{fps}',vid('1x',[('RES','1920x1080'),('FPS',f'{fps} fps')],fps)))
    cases.append(('1x 4K24',vid('1x',base+[('FPS','24 fps')],24)))
    return cases

def suite_modes():
    def vid(lens,settings,fps,seconds=8,label=None,**kw):
        def f():
            u=ui()
            if 'Record video' not in u: mode('Video')
            hit(ui(),lens,3)
            for n,l in settings: pick(n,l)
            return record(label,seconds,fps,**kw)
        return f
    base=[('RES','3840x2160'),('CODEC','H.265 10-bit'),('FPS','30 fps'),('STEADY','Off')]
    def plus(*a):
        d=dict(base); d.update(dict(a)); return list(d.items())
    cases=[]
    for name,s,fps in (
        ('H.264 4K30',[('CODEC','H.264')],30),('H.265 8-bit 4K60',[('CODEC','H.265'),('FPS','60 fps')],60),
        ('HLG 4K30',[('RANGE','HLG')],30),('HDR10 4K30',[('RANGE','HDR10')],30),
        ('SDR 4K60 again',[('RANGE','SDR'),('FPS','60 fps')],60),
        ('APV 4K30',[('CODEC','APV')],30),
        ('Full frame 4:3',[('ASPECT','Full frame')],30),('Scope',[('ASPECT','Scope')],30)):
        cases.append((name,vid('1x',plus(*s),fps,label=name)))
    for st in ('OIS only','Standard','Super steady','Horizon lock'):
        for lens in ('1x','0.6x'):
            cases.append((f'{lens} steady {st}',vid(lens,plus(('STEADY',st)),None,label=st,seconds=10)))
    def zoomrec():
        mode('Video'); hit(ui(),'1x',3)
        for n,l in base: pick(n,l)
        u=ui(); pos={k:u[k] for k in ('0.6x','1x','3x','9.8x')}
        def during():
            for k in ('3x','9.8x','0.6x','1x'):
                x,y,r,b=pos[k]; sh(f'input tap {(x+r)//2} {(y+b)//2}'); time.sleep(3)
        return record('zoom',5,30,during=during)
    cases.append(('lens switching while recording',zoomrec))
    def setup_base():
        mode('Video'); hit(ui(),'1x',3)
        for n,l in base: pick(n,l)
    def shade():
        setup_base()
        def during():
            sh('cmd statusbar expand-notifications'); time.sleep(5); sh('cmd statusbar collapse'); time.sleep(2)
        return record('notification shade',5,30,during=during)
    def leave(key):
        def f():
            setup_base()
            def during():
                sh('input keyevent '+key); time.sleep(8)
                sh('input keyevent WAKEUP; sleep .5; wm dismiss-keyguard'); sh(f'am start -n {PKG}/.ui.camera.CameraActivity'); time.sleep(4)
                return 'stopped'
            return record(key,5,30,during=during)
        return f
    def screen_off():
        setup_base()
        u=ui(); hit(u,[x for x in u if x and x.startswith('SOR ')][0],1.5); m=ui(); hit(m,[x for x in m if x and 'screen' in x.lower()][0],2)
        x,y,r,b=ui()['Record video']
        def during():
            sh('input keyevent SLEEP'); time.sleep(20); sh('input keyevent WAKEUP'); time.sleep(2)
            sh('input keyevent --longpress VOLUME_DOWN'); time.sleep(2); sh('wm dismiss-keyguard'); time.sleep(3)
        info,problems=record('screen off',5,30,during=during)
        if info.get('dur',0)<25: problems.append(f"screen-off take short: {info.get('dur')}s")
        return info,problems
    cases+=[('notification shade',shade),('power button saves the take',leave('SLEEP')),
            ('home saves the take',leave('HOME')),('screen-off recording survives power button',screen_off)]
    return cases

def suite_slowmo():
    base=[('RES','3840x2160'),('CODEC','H.265 10-bit'),('FPS','30 fps'),('STEADY','Off')]
    def setup(lens,settings):
        u=ui()
        if 'Record video' not in u: mode('Video')
        hit(ui(),lens,3)
        for n,l in settings: pick(n,l)
    def vid(name,lens,settings,fps,seconds=8,**kw):
        def f(): setup(lens,settings); return record(name,seconds,fps,**kw)
        return (name,f)
        cases=[]
    cases=[]
    def fpsmenu(label):
        u=ui(); hit(u,[x for x in u if x and x.startswith('FPS ')][0],2); m=ui()
        k=[x for x in m if x and x.startswith(label)]; assert k,('fps options',[x for x in m if x])
        hit(m,k[0],4); u=ui()
        if 'button1' in u: hit(u,'button1',4)
    def slowcase(name,before,rate):
        def f():
            setup('1x',before); fpsmenu(f'{rate} fps slow')
            return record(name,5,30,audio=False)
        return (name,f)
    cases.append(slowcase('slow 120 from H.265',[('CODEC','H.265 10-bit'),('STEADY','Off')],120))
    cases.append(slowcase('slow 240 straight from slow 120',[],240))
    cases.append(slowcase('slow 120 straight from slow 240',[],120))
    def normal(): fpsmenu('30 fps'); return record('after slow',6,30)
    cases.append(('normal video after slow motion',normal))
    cases.append(slowcase('slow 240 from H.264',[('CODEC','H.264')],240))
    cases.append(('normal after slow (2)',normal))
    base60=[('CODEC','H.265 10-bit'),('RES','3840x2160'),('STEADY','Off')]
    cases.append(vid('H.264 then 4K60 asks first','1x',base60+[('FPS','30 fps'),('CODEC','H.264'),('FPS','60 fps')],None))
    cases.append(vid('4K60 then H.264 asks first','1x',base60+[('FPS','60 fps'),('CODEC','H.264')],None))
    for rng in ('HLG','HDR10','SDR'):
        cases.append(vid(f'4K60 {rng}','1x',base60+[('RANGE',rng),('FPS','60 fps')],60,seconds=20))
    return cases

def suite_photo():
    def still(m,lens,settings=(),wait=30):
        def f():
            u=mode(m); hit(u,lens,3)
            for n,l in settings: pick(n,l)
            return photo(m,wait)
        return f
    cases=[]
    for lens in ('1x','0.6x','3x','9.8x'): cases.append((f'Night {lens}',still('Night',lens,wait=60)))
    for lens in ('1x','0.6x','3x','9.8x'): cases.append((f'Photo {lens} 12MP JPEG',still('Photo',lens,(('RES','12'),('FORMAT','JPEG'),('RANGE','SDR'),('BRACKET','Off'),('FRAMES','1')))))
    for lens in ('1x','3x'):
        for res in ('50 MP',)+(('200 MP',) if lens=='1x' else ()): cases.append((f'Photo {lens} {res}',still('Photo',lens,(('RES',res),),wait=60)))
    for fmt in ('RAW + JPEG','RAW','HEIC','JPEG'): cases.append((f'Photo 1x 12MP {fmt}',still('Photo','1x',(('RES','12'),('FORMAT',fmt)))))
    for name,s in (('3 frames',(('FRAMES','3'),)),('9 frames',(('FRAMES','9'),)),('bracket 9',(('BRACKET','Normal'),))):
        cases.append((f'Photo 1x {name}',still('Photo','1x',(('RES','12'),('FORMAT','JPEG'))+s,wait=60)))
    cases.append(('back to one frame',still('Photo','1x',(('BRACKET','Off'),('FRAMES','1')))))
    def burst():
        u=mode('Photo'); hit(u,'1x',3); pick('RES','12')
        u=ui(); x,y,r,b=u['Take photo']; before=files()
        for i in range(10): sh(f'input tap {(x+r)//2} {(y+b)//2}'); time.sleep(.7)
        time.sleep(20); new=[f for f in files()-before if f.endswith('.jpg') and not f.startswith('.')]
        assert 'Take photo' in ui()
        return dict(saved=len(new)),([] if len(new)==10 else [f'{len(new)} of 10 taps saved'])
    cases.append(('10 quick shots',burst))
    cases.append(('restore 200MP',still('Photo','1x',(('RES','200 MP'),),wait=45)))
    def s(lens,res,extra): return still('Photo',lens,(('RES',res),('FORMAT','JPEG'))+extra,wait=60)
    cases+=[('12.5MP single',s('1x','12.5 MP',(('FRAMES','1'),('BRACKET','Off')))),
            ('12.5MP 3 frames',s('1x','12.5 MP',(('FRAMES','3'),))),
            ('12.5MP 9 frames',s('1x','12.5 MP',(('FRAMES','9'),))),
            ('12.5MP bracket 9',s('1x','12.5 MP',(('BRACKET','Normal'),))),
            ('12.5MP back to single',s('1x','12.5 MP',(('BRACKET','Off'),('FRAMES','1')))),
            ('16:9',s('1x','9.4 MP',())),
            ('restore 200MP',still('Photo','1x',(('RES','200 MP'),),wait=90))]
    return cases

def suite_stability():
    def switch(m,wait): sh(f'input tap 3085 {MODES[m]}'); time.sleep(wait)
    def pss():
        m=re.search(r'TOTAL PSS:\s+(\d+)',sh(f'dumpsys meminfo {PKG}')); return int(m[1])//1024 if m else None
    def added(before,ext):
        return sorted(f for f in files()-before if f.lower().endswith(ext) and not f.startswith('.'))
    def cold_starts():
        slow=[]; times=[]
        for i in range(10):
            sh(f'am force-stop {PKG}')
            out=sh(f'am start -W -n {PKG}/.ui.camera.CameraActivity'); m=re.search(r'TotalTime: (\d+)',out)
            times.append(int(m[1]) if m else None); time.sleep(3)
            u=ui()
            if 'Record video' not in u and 'Take photo' not in u: slow.append(i)
        return dict(launch_ms=times),([f'no shutter after launch {slow}'] if slow else [])
    def mode_storm():
        for i in range(10):
            for m in ('Video','Photo','Night'): switch(m,.4)
        time.sleep(4); mode('Video'); info,problems=record('after mode storm',6,None); return info,problems
    def lens_storm(m):
        def f():
            u=mode(m); boxes=[u[k] for k in ('0.6x','1x','3x','9.8x')]
            for i in range(24): tap(boxes[(i*3+1)%4],.25)
            tap(boxes[1],4)
            return record('after lens storm',6,None) if m=='Video' else photo('after lens storm',60)
        return f
    def record_on_switch():
        u=mode('Video'); tap(u['3x'])
        return record('record during lens switch',6,None)
    def shot_on_switch():
        switch('Video',3); before=files(); u=mode('Photo'); box=u['Take photo']
        switch('Video',3); switch('Photo',.5); tap(box,25)
        new=added(before,('.jpg','.dng','.heic'))
        assert 'Take photo' in ui()
        return dict(saved=len(new)),([] if new else ['shot tapped right after a mode switch was lost'])
    def short_takes():
        u=mode('Video'); hit(u,'1x',3); box=ui()['Record video']; before=files()
        for i in range(15): tap(box,2.5); tap(box,3)
        time.sleep(8); new=added(before,'.mp4'); bad=[]
        for name in new:
            UI['adb']('pull',f'{CAM}/{name}',f'{D}/{name}')
            _,problems=analyze(name,None,None); os.remove(f'{D}/{name}')
            if problems: bad.append(f'{name}: {problems}')
        assert 'Record video' in ui()
        return dict(saved=len(new)),([] if len(new)==15 else [f'{len(new)} of 15 takes saved'])+bad[:4]
    def very_short_take():
        u=mode('Video'); box=u['Record video']; before=files()
        for i in range(5): tap(box,.3); tap(box,3)
        time.sleep(8); assert 'Record video' in ui()
        broken=[]
        for name in added(before,'.mp4'):
            UI['adb']('pull',f'{CAM}/{name}',f'{D}/{name}')
            if sp.run(['ffprobe','-v','error',f'{D}/{name}'],capture_output=True).returncode: broken.append(name)
            os.remove(f'{D}/{name}')
        saved=len(added(before,'.mp4'))
        return dict(saved=saved),([] if saved else ['no take saved at all'])+([f'unplayable files {broken}'] if broken else [])
    def away_and_back(name,leave):
        def f():
            mode('Photo'); start=pss()
            for i in range(10):
                sh(leave); time.sleep(1.5)
                sh(f'input keyevent WAKEUP; sleep .3; wm dismiss-keyguard; am start -n {PKG}/.ui.camera.CameraActivity'); time.sleep(2.5)
            info,problems=photo(name,40); info['pss_mb']=(start,pss()); return info,problems
        return f
    def settings_survive():
        u=mode('Video'); before=chips(u)
        sh(f'am force-stop {PKG}'); sh(f'am start -W -n {PKG}/.ui.camera.CameraActivity'); time.sleep(4)
        after=chips(ui())
        return dict(),([] if before==after else [f'settings changed across restart: {before} -> {after}'])
    def memory():
        launch(); u=mode('Photo'); time.sleep(3); start=pss()
        for i in range(3):
            for m in ('Video','Night','Photo'):
                v=mode(m)
                if m=='Video': box=v['Record video']; tap(box,4); tap(box,4)
                elif m=='Photo': tap(v['Take photo'],6)
        time.sleep(20); end=pss()
        return dict(pss_mb=(start,end)),([f'memory grew {end-start} MB'] if start and end and end-start>600 else [])
    return [('10 cold starts',cold_starts),('mode switching storm',mode_storm),
            ('lens switching storm (video)',lens_storm('Video')),('lens switching storm (photo)',lens_storm('Photo')),
            ('record during lens switch',record_on_switch),('shot right after mode switch',shot_on_switch),
            ('15 takes back to back',short_takes),('record stopped after 0.3 s',very_short_take),
            ('home and back 10 times',away_and_back('after home','input keyevent HOME')),
            ('lock and unlock 10 times',away_and_back('after lock','input keyevent SLEEP')),
            ('settings survive restart',settings_survive),('memory over mixed use',memory)]

def suite_zoom():
    """Lens changes must be seamless: the take never stops, refuses or breaks."""
    LENSES=('0.6x','1x','3x','9.8x')
    def ratio():
        found=re.findall(r'android\.control\.zoomRatio \([^\n]*\n\s*\[([\d.]+)',sh('dumpsys media.camera'))
        return float(found[0]) if found else None
    def refusals():
        log=sh('logcat -d -s PhotonUserMsg:*')
        return [l[-120:] for l in log.splitlines()
                if re.search('Stop recording|Outside the current|Digital zoom|Cannot restore|did not deliver',l)]
    def handover(info,problems):
        """Starting another sensor holds one frame briefly; only longer or frequent stalls fail."""
        if (info.get('maxgap_ms') or 9999)>300: return problems
        def brief(p):
            count=re.match(r'(\d+) frame gaps',p)
            return bool(count and int(count[1])<=12) or p.startswith('fps ')
        return [p for p in problems if not brief(p)]
    def highlighted(pos):
        """The lens buttons drawn in the accent colour (the UI cannot be dumped while recording)."""
        shot=f'{D}/lenses.png'; sh('screencap -p /sdcard/photon-lenses.png')
        UI['adb']('pull','/sdcard/photon-lenses.png',shot); sh('rm /sdcard/photon-lenses.png')
        png=pathlib.Path(shot).read_bytes(); os.remove(shot)
        frame=sp.run(['ffmpeg','-v','error','-i','-','-f','rawvideo','-pix_fmt','rgb24','-'],input=png,capture_output=True,check=True).stdout
        width=struct.unpack('>I',png[16:20])[0]; on=[]
        for name,(x,y,r,b) in pos.items():
            yellow=0
            for row in range(y,b,2):
                for col in range(x,r,2):
                    red,green,blue=frame[(row*width+col)*3:(row*width+col)*3+3]
                    yellow+=red>180 and green>140 and blue<130
            if yellow>10: on.append(name)
        return on
    def setup(settings,lens='1x'):
        if 'Record video' not in ui(): mode('Video')
        hit(ui(),lens,3)
        for n,l in settings: pick(n,l)
        u=ui(); sh('logcat -c'); return u,{k:u[k] for k in LENSES}
    def tour(label,settings,fps):
        def f():
            u,pos=setup(settings); wrong=[]
            def during():
                for k in ('3x','9.8x','0.6x','1x'):
                    tap(pos[k],3.5); got=ratio(); want=float(k[:-1])
                    if got is None or abs(got/want-1)>0.05: wrong.append(f'{k} tap gave zoom {got}')
                    lit=highlighted(pos)
                    # A close subject may keep a long lens from taking over; 1x and 0.6x always do.
                    if k in ('1x','0.6x') and lit!=[k]: wrong.append(f'{k} tap highlighted {lit}')
                    elif len(lit)!=1: wrong.append(f'{k} tap highlighted {lit}')
            info,problems=record(label,3,fps,during=during)
            return info,handover(info,problems)+wrong+refusals()
        return f
    def rapid():
        u,pos=setup(base)
        def during():
            for i in range(30): tap(pos[LENSES[(i*3+1)%4]],.1)
            time.sleep(2)
        info,problems=record('rapid lens taps',2,None,during=during)
        return info,handover(info,problems)+refusals()
    def stop_mid_ramp():
        u,pos=setup(base); bad=[]
        box=u['Record video']
        for k in ('9.8x','0.6x','3x'):
            def during(k=k): tap(pos[k],.15)
            info,problems=record('stop mid ramp',3,None,during=during); bad+=handover(info,problems)
        return info,bad+refusals()
    def record_mid_ramp():
        u,pos=setup(base); bad=[]
        for k in ('3x','0.6x','9.8x','1x'):
            tap(pos[k],.1); info,problems=record('record mid ramp',3,None); bad+=handover(info,problems)
        return info,bad+refusals()
    def pull_through_lenses():
        u,pos=setup(base); hit(u,'Zoom pull',2); panel=ui(); hit(panel,'✕',1)
        reached=[]
        def held(name):
            x,y=centre(panel[name]); sh(f'input swipe {x} {y} {x} {y} 9000'); reached.append(ratio())
        def during():
            tap(u['Zoom pull'],1.5); held('+'); held('−'); tap(panel['✕'],1)
        info,problems=record('pull through lenses',3,None,during=during)
        problems=handover(info,problems)+refusals()
        if len(reached)!=2 or None in reached or reached[0]<9 or reached[1]>0.7:
            problems.append(f'pull reached {reached}')
        return info,problems
    def never_backwards():
        """Needs a textured scene: between a tap and its lens, no frame may zoom the other way."""
        u,pos=setup(base); found=[]
        def look(path):
            factors=rescales(path); middle_frame=len(factors)//2
            rising=sum(f>1.015 for f in factors[:middle_frame]); falling=sum(f<0.985 for f in factors[middle_frame:])
            found.extend([rising,falling])
            wrong=[(i,round(f,3)) for i,f in enumerate(factors)
                   if (i<middle_frame and f<0.975) or (i>=middle_frame and f>1.025)]
            if scene_is_dark():
                NOTES.append('zoom direction: scene too dark to measure'); return []
            if rising<5 or falling<5: return [f'zoom not seen in the frames ({rising} in, {falling} out); use a detailed scene']
            return [f'picture zoomed backwards at (frame, factor) {wrong[:6]}'] if wrong else []
        def during():
            time.sleep(1); tap(pos['3x'],3.5); tap(pos['1x'],3.5)
        info,problems=record('never backwards',2,None,during=during,inspect=look)
        return info,handover(info,problems)+refusals()
    def concert():
        launch(); sh('logcat -c'); u=mode('Concert 8K'); time.sleep(4); u=ui()
        shown=chips(u); pos={k:u[k] for k in LENSES if k in u}
        def during():
            for k in ('3x','1x'):
                if k in pos: tap(pos[k],2.5)
        info,problems=record('concert preset',4,None,during=during)
        if 'RES 7680x4320' not in shown: problems.append(f'preset did not apply: {shown}')
        return info,handover(info,problems)+refusals()
    def photo_lenses():
        mode('Photo'); saved=[]; bad=[]
        for k in LENSES:
            hit(ui(),k,3)
            info,problems=photo(f'{k} photo',30); bad+=[f'{k}: {p}' for p in problems]
        hit(ui(),'1x',3)
        return dict(lenses=len(LENSES)),bad
    def mode_round_trip():
        bad=[]
        for k in ('3x','0.6x','1x'):
            mode('Photo'); hit(ui(),k,3); u=mode('Video'); time.sleep(1); got=ratio()
            if got is None or abs(got/float(k[:-1])-1)>0.05: bad.append(f'Photo {k} opened Video at {got}')
            info,problems=record('after mode round trip',3,None); bad+=handover(info,problems)
        return info,bad
    base=[('RES','3840x2160'),('CODEC','H.265 10-bit'),('RANGE','SDR'),('FPS','30 fps'),('STEADY','Off')]
    def plus(*a):
        d=dict(base); d.update(dict(a)); return list(d.items())
    cases=[(f'zoom tour {n}',tour(n,s,f)) for n,s,f in (
        ('4K30',base,30),('4K60',plus(('FPS','60 fps')),60),
        ('4K60 HLG',plus(('RANGE','HLG'),('FPS','60 fps')),60),('4K30 HDR10',plus(('RANGE','HDR10')),30),
        ('1080p60',plus(('RES','1920x1080'),('FPS','60 fps')),60),('H.264 4K30',plus(('CODEC','H.264')),30),
        ('8K30',plus(('RES','7680x4320')),30),('8K30 APV',plus(('CODEC','APV'),('RES','7680x4320')),30))]
    cases+=[('rapid lens taps while recording',rapid),('stop during a zoom ramp',stop_mid_ramp),
            ('record during a zoom ramp',record_mid_ramp),('Photo to Video keeps the lens',mode_round_trip),
            ('a photo on every lens',photo_lenses),('zoom pull through every lens',pull_through_lenses),
            ('zoom never steps backwards',never_backwards),('Concert preset with lens changes',concert)]
    return cases

if __name__=='__main__':
    allow_dark='--dark' in sys.argv; names=[a for a in sys.argv[1:] if a!='--dark'] or ['video','modes','slowmo','photo','stability','zoom']
    suites={n:globals()['suite_'+n] for n in ('video','modes','slowmo','photo','stability','zoom')}
    if any(n not in suites for n in names): sys.exit(__doc__)
    with device_lock():
        require_scene(allow_dark)
        failed=sum(run(suites[n](),f'{D}/{n}.json') for n in names)
    print('results in',D); sys.exit(exit_code(failed))
