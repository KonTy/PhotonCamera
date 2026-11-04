"""Deliberately synthetic public-metadata backend, never an Android/device implementation."""
from pathlib import Path

STUBS = {
    "android/os/Build.java": """
package android.os;
public final class Build {
 public static final class VERSION { public static final int SDK_INT=Integer.parseInt(System.getProperty("host.android.api","31")); }
 public static final class VERSION_CODES { public static final int P=28; }
}
""",
    "android/os/Handler.java": "package android.os; public class Handler {}\n",
    "android/view/Surface.java": """
package android.view;
public final class Surface {private Surface(){} public static Surface hostFixture(){return new Surface();}}
""",
    "android/graphics/Point.java": """
package android.graphics;
public final class Point { public int x,y; public Point(int x,int y){this.x=x;this.y=y;} }
""",
    "android/graphics/Rect.java": """
package android.graphics;
public final class Rect {
 public int left,top,right,bottom;
 public Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
 public int width(){return right-left;} public int height(){return bottom-top;}
 public boolean contains(Rect r){return left<=r.left&&top<=r.top&&right>=r.right&&bottom>=r.bottom;}
 public boolean equals(Object o){if(!(o instanceof Rect))return false;Rect r=(Rect)o;
 return left==r.left&&top==r.top&&right==r.right&&bottom==r.bottom;}
 public int hashCode(){return java.util.Objects.hash(left,top,right,bottom);}
}
""",
    "android/hardware/camera2/CameraMetadata.java": """
package android.hardware.camera2;
public abstract class CameraMetadata {
 public static final int STATISTICS_FACE_DETECT_MODE_OFF=0,STATISTICS_FACE_DETECT_MODE_SIMPLE=1,
 STATISTICS_FACE_DETECT_MODE_FULL=2,CONTROL_AF_MODE_OFF=0,CONTROL_AF_MODE_AUTO=1,CONTROL_AF_MODE_EDOF=5,
 CONTROL_AF_MODE_CONTINUOUS_VIDEO=3,CONTROL_AF_MODE_CONTINUOUS_PICTURE=4,CONTROL_AF_TRIGGER_IDLE=0,
 CONTROL_AF_TRIGGER_START=1,CONTROL_AF_TRIGGER_CANCEL=2,CONTROL_VIDEO_STABILIZATION_MODE_OFF=0,
 LENS_OPTICAL_STABILIZATION_MODE_OFF=0,SCALER_ROTATE_AND_CROP_NONE=0,SCALER_ROTATE_AND_CROP_AUTO=4,
 DISTORTION_CORRECTION_MODE_OFF=0,DISTORTION_CORRECTION_MODE_FAST=1,DISTORTION_CORRECTION_MODE_HIGH_QUALITY=2,
 CONTROL_AF_STATE_INACTIVE=0,CONTROL_AF_STATE_ACTIVE_SCAN=3,CONTROL_AF_STATE_FOCUSED_LOCKED=4,
 CONTROL_AF_STATE_NOT_FOCUSED_LOCKED=5;
}
""",
    "android/hardware/camera2/params/MeteringRectangle.java": """
package android.hardware.camera2.params;
public final class MeteringRectangle {
 public static final int METERING_WEIGHT_MAX=1000;
 public final int x,y,w,h,weight;
 public MeteringRectangle(int x,int y,int w,int h,int weight){this.x=x;this.y=y;this.w=w;this.h=h;this.weight=weight;}
 public boolean equals(Object o){if(!(o instanceof MeteringRectangle))return false;MeteringRectangle r=(MeteringRectangle)o;
 return x==r.x&&y==r.y&&w==r.w&&h==r.h&&weight==r.weight;}
 public int hashCode(){return java.util.Objects.hash(x,y,w,h,weight);}
}
""",
    "android/hardware/camera2/params/Face.java": """
package android.hardware.camera2.params;
import android.graphics.*;
public final class Face {
 private final Rect rect; private final int id,score; private final Point left,right;
 private Face(Rect r,int id,int score,Point l,Point p){rect=r;this.id=id;this.score=score;left=l;right=p;}
 // Explicit HOST-ONLY scalar factory. There is intentionally NO public Face constructor.
 public static Face hostFixture(Rect r,int id,int score,Point l,Point p){return new Face(r,id,score,l,p);}
 public Rect getBounds(){return rect;} public int getId(){return id;} public int getScore(){return score;}
 public Point getLeftEyePosition(){return left;} public Point getRightEyePosition(){return right;}
}
""",
    "android/os/SystemClock.java": """
package android.os;
public final class SystemClock {
 private static long now=1_000_000_000L;
 public static long elapsedRealtimeNanos(){return now;}
 public static void hostNow(long n){now=n;}
}
""",
    "android/view/ViewParent.java": """
package android.view; public interface ViewParent { ViewParent getParent(); }
""",
    "android/view/View.java": """
package android.view;
public class View implements ViewParent {
 public int width=1000,height=2000,x,y; public float angle,scaleX=1,scaleY=1;
 public boolean attached=true; public ViewParent parent;
 public int getWidth(){return width;}public int getHeight(){return height;}
 public float getRotation(){return angle;}public float getRotationX(){return 0;}public float getRotationY(){return 0;}
 public float getScaleX(){return scaleX;}public float getScaleY(){return scaleY;}
 public boolean isAttachedToWindow(){return attached;}public Object getWindowToken(){return View.class;}
 public ViewParent getParent(){return parent;}
 public void getLocationInWindow(int[] p){p[0]=x;p[1]=y;}
}
""",
    "android/hardware/camera2/CameraDevice.java": """
package android.hardware.camera2;
public class CameraDevice { public String getId(){return "0";} }
""",
    "android/hardware/camera2/CameraCaptureSession.java": """
package android.hardware.camera2;
public class CameraCaptureSession {
 public CameraDevice device; public CameraDevice getDevice(){return device;}
 public boolean hostRejectSubmission;public CaptureRequest hostLastRequest;private int sequence;
 public abstract static class CaptureCallback {}
 private int hostAccept(CaptureRequest request) throws CameraAccessException {
  if(hostRejectSubmission)throw new CameraAccessException(2);
  hostLastRequest=request;return ++sequence;
 }
 public int setRepeatingRequest(CaptureRequest r,CaptureCallback c,android.os.Handler h) throws CameraAccessException {
  return hostAccept(r);
 }
 public int setRepeatingBurst(java.util.List<CaptureRequest> r,CaptureCallback c,android.os.Handler h) throws CameraAccessException {
  return hostAccept(r.get(0));
 }
 public int setSingleRepeatingRequest(CaptureRequest r,java.util.concurrent.Executor e,CaptureCallback c) throws CameraAccessException {
  return hostAccept(r);
 }
}
""",
    "android/hardware/camera2/CameraAccessException.java": """
package android.hardware.camera2;
public class CameraAccessException extends Exception {
 private static final long serialVersionUID=1L;
 public CameraAccessException(int reason){super("HOST submission rejected reason="+reason);}
}
""",
    "android/hardware/camera2/CameraConstrainedHighSpeedCaptureSession.java": """
package android.hardware.camera2;
public class CameraConstrainedHighSpeedCaptureSession extends CameraCaptureSession {
 public java.util.List<CaptureRequest> createHighSpeedRequestList(CaptureRequest request){return java.util.List.of(request);}
}
""",
    "com/particlesdevs/photoncamera/capture/VideoLogQualification.java": """
package com.particlesdevs.photoncamera.capture;
// Synthetic submission shape only: not the actual qualification owner or native ledger.
final class VideoLogQualification {
 static final class Sequence {}
 Sequence beforeSequence(android.hardware.camera2.CameraCaptureSession s,android.hardware.camera2.CameraDevice d){return null;}
 void sequenceReturned(Sequence s,int id){}
 java.util.concurrent.Executor callbackExecutor(java.util.concurrent.Executor e,boolean ignored){return e;}
}
""",
    "com/particlesdevs/photoncamera/capture/DiagnosticDrainOwner.java": """
package com.particlesdevs.photoncamera.capture;
// HOST SCOPE FIXTURE ONLY: no native resource ledger, close, deadline, or drain proof.
final class DiagnosticDrainOwner {
 final DiagnosticWriteScope scope;
 DiagnosticDrainOwner(DiagnosticWriteScope scope){this.scope=scope;}
 boolean active(){return true;}
 Runnable prepareRetiringTask(Runnable r){return ()->scope.runCallback(r);}
 Runnable retainedContinuation(Runnable r){return ()->scope.runCallback(r);}
}
""",
}

CHARACTERISTIC_KEYS = {
    "STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES": "int[]",
    "LENS_INFO_MINIMUM_FOCUS_DISTANCE": "Float", "CONTROL_MAX_REGIONS_AF": "Integer",
    "CONTROL_AF_AVAILABLE_MODES": "int[]", "SCALER_AVAILABLE_ROTATE_AND_CROP_MODES": "int[]",
    "SENSOR_INFO_ACTIVE_ARRAY_SIZE": "android.graphics.Rect",
    "SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE": "android.graphics.Rect",
}
REQUEST_KEYS = {
    "STATISTICS_FACE_DETECT_MODE": "Integer", "CONTROL_AF_MODE": "Integer",
    "CONTROL_AF_REGIONS": "android.hardware.camera2.params.MeteringRectangle[]",
    "CONTROL_AE_REGIONS": "android.hardware.camera2.params.MeteringRectangle[]",
    "CONTROL_AWB_REGIONS": "android.hardware.camera2.params.MeteringRectangle[]",
    "CONTROL_AF_TRIGGER": "Integer", "SCALER_CROP_REGION": "android.graphics.Rect",
    "CONTROL_VIDEO_STABILIZATION_MODE": "Integer", "LENS_OPTICAL_STABILIZATION_MODE": "Integer",
    "SCALER_ROTATE_AND_CROP": "Integer", "CONTROL_ZOOM_RATIO": "Float", "DISTORTION_CORRECTION_MODE": "Integer",
}
RESULT_KEYS = {k: v for k, v in REQUEST_KEYS.items() if k not in
               ("CONTROL_AF_REGIONS", "CONTROL_AE_REGIONS", "CONTROL_AWB_REGIONS", "CONTROL_AF_TRIGGER")}
RESULT_KEYS.update({"SENSOR_TIMESTAMP": "Long", "CONTROL_AF_STATE": "Integer",
                    "STATISTICS_FACES": "android.hardware.camera2.params.Face[]"})


def metadata_class(name, keys, body):
    declarations = "\n".join(f'public static final Key<{kind}> {key}=new Key<>("{key}");'
                             for key, kind in keys.items())
    return f"""package android.hardware.camera2;
import java.util.*;
public class {name} extends CameraMetadata {{
 public static final class Key<T> {{public final String name;private Key(String n){{name=n;}}}}
 {declarations}
 {body}
}}
"""


def emit(directory: Path, product: Path):
    stubs = dict(STUBS)
    stubs["android/hardware/camera2/CameraCharacteristics.java"] = metadata_class(
        "CameraCharacteristics", CHARACTERISTIC_KEYS, """
 private final Map<Key<?>,Object> data=new IdentityHashMap<>();
 public final List<String> hostReads=new ArrayList<>();
 public <T> void hostPut(Key<T> k,T v){data.put(k,v);}
 @SuppressWarnings("unchecked") public <T> T get(Key<T> k){hostReads.add(k.name);return (T)data.get(k);}
""")
    stubs["android/hardware/camera2/CaptureRequest.java"] = metadata_class("CaptureRequest", REQUEST_KEYS, """
 private final Map<Key<?>,Object> data; private final List<android.view.Surface> targets;
 private CaptureRequest(Map<Key<?>,Object> d,List<android.view.Surface> t){data=new IdentityHashMap<>(d);targets=new ArrayList<>(t);}
 @SuppressWarnings("unchecked") public <T> T get(Key<T> k){return (T)data.get(k);}
 public List<android.view.Surface> hostTargets(){return targets;}
 public static final class Builder {
  private final Map<Key<?>,Object> data=new IdentityHashMap<>();
  public final List<String> writes=new ArrayList<>(); private final List<android.view.Surface> targets=new ArrayList<>();
  public boolean hostRejectTargetWrites;
  public void addTarget(android.view.Surface s){if(hostRejectTargetWrites)throw new IllegalArgumentException("HOST target rejected");
    if(!targets.contains(s))targets.add(s);}
  public void removeTarget(android.view.Surface s){if(hostRejectTargetWrites)throw new IllegalArgumentException("HOST target rejected");
    targets.remove(s);}
  public <T> void set(Key<T> k,T v){data.put(k,v);writes.add(k.name);}
  @SuppressWarnings("unchecked") public <T> T get(Key<T> k){return (T)data.get(k);}
  public CaptureRequest build(){return new CaptureRequest(data,targets);}
 }
""")
    stubs["android/hardware/camera2/CaptureResult.java"] = metadata_class("CaptureResult", RESULT_KEYS, """
 private final Map<Key<?>,Object> data=new IdentityHashMap<>();
 private final CaptureRequest request; private final long frame;
 protected CaptureResult(CaptureRequest r,long f){request=r;frame=f;}
 public static CaptureResult hostFixture(CaptureRequest r,long f){return new CaptureResult(r,f);}
 public <T> void hostPut(Key<T> k,T v){data.put(k,v);}
 @SuppressWarnings("unchecked") public <T> T get(Key<T> k){return (T)data.get(k);}
 public CaptureRequest getRequest(){return request;}public long getFrameNumber(){return frame;}
""")
    stubs["android/hardware/camera2/TotalCaptureResult.java"] = """
package android.hardware.camera2;
public final class TotalCaptureResult extends CaptureResult {
 private TotalCaptureResult(CaptureRequest r,long f){super(r,f);}
 public static TotalCaptureResult hostFixture(CaptureRequest r,long f){return new TotalCaptureResult(r,f);}
}
"""
    controller = (product / "capture/CaptureController.java").read_text()
    methods = ["subjectFocusAdmitted", "subjectWrite", "isSubjectFocusActive", "clearSubjectFocusOwnership",
               "trySelectSubjectFocus", "subjectViewMappingQualified", "processSubjectResult", "scheduleSubjectExpiry",
               "subjectTargetsQualified", "addPreviewTarget", "removePreviewTarget", "buildPreviewRequest",
               "submitVideoRepeatingLocked"]
    # Exact balanced method bodies; never synthesize alternate versions of the admission conditions.
    import re
    extracted = []
    for name in methods:
        match = re.search(r"^    (?:private|public) (?:static )?[\w<>.?]+ " + name + r"\(", controller, re.M)
        if not match:
            raise AssertionError(name)
        start = controller.index("{", match.start())
        depth, end = 1, start + 1
        # These bounded methods contain no brace characters in comments/string literals.
        while depth:
            depth += (controller[end] == "{") - (controller[end] == "}")
            end += 1
        extracted.append(controller[match.start():end])
    stubs["com/particlesdevs/photoncamera/capture/ControllerHost.java"] = """
package com.particlesdevs.photoncamera.capture;
import android.hardware.camera2.*;
import android.os.SystemClock;
import android.os.Build;
import android.view.View;
import android.view.Surface;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
// Actual product method bodies below; only the backend/state carriers are synthetic.
final class ControllerHost {
 final SubjectAutoFocus mSubjectFocus=new SubjectAutoFocus();
 final PreviewRequestProvenance mPreviewProvenance=new PreviewRequestProvenance();
 final Object mVideoLock=new Object();
 final Map<CameraCaptureSession,Integer> mRepeatingSequenceIds=new IdentityHashMap<>();
 final AtomicBoolean mCameraOpening=new AtomicBoolean();
 final AtomicInteger openToken=new AtomicInteger(1);
 final HostHandler mMainHandler=new HostHandler();
 boolean isCameraResumed=true,cycleStartScheduled,isProcessing,mHighSpeedRecording,burst,useMaximumResolutionKey,mIsRecordingVideo;
 int mState=0;static final int STATE_PREVIEW=0;
 CameraDevice mCameraDevice=new CameraDevice();
 CameraCaptureSession mCaptureSession=new CameraCaptureSession();
 CameraCaptureSession mSubjectSession;
 CaptureRequest.Builder mSubjectSessionBuilder;
 int mSubjectSessionToken=1;boolean mSubjectClosing;
 CaptureRequest.Builder mPreviewRequestBuilder;
 CaptureRequest mPreviewInputRequest;
 CameraCharacteristics mCameraCharacteristics;
 HostPreview mTextureView=new HostPreview();
 HostSize mBufferSize=new HostSize();
 Surface surface=Surface.hostFixture(),recorderSurface=Surface.hostFixture(),mVideoRecorderSurface;
 final CameraCaptureSession.CaptureCallback mCaptureCallback=new CameraCaptureSession.CaptureCallback(){};
 final android.os.Handler mBackgroundHandler=new android.os.Handler();
 String physicalID="0";
 VideoAttempt mVideoAttempt;
 int repeats,notices;
 boolean logical;
 boolean isVideoMode(){return PhotonCamera.settings.selectedMode==CameraMode.VIDEO;}
 boolean isVideoLogicalActive(){return logical;}
 String getSessionStreamPhysicalId(){return "0";}
 boolean ownsVideoLocked(VideoAttempt a){return a==mVideoAttempt&&a.owner;}
 VideoLogQualification diagnosticForSession(CameraCaptureSession s){return null;}
 java.util.concurrent.Executor handlerExecutor(android.os.Handler h){return Runnable::run;}
 void hostBegin(){mPreviewProvenance.begin(mPreviewRequestBuilder);}
 boolean hostAdmitted(){return subjectFocusAdmitted();}
 void hostAdd(Surface s){addPreviewTarget(s);}
 void hostRemove(Surface s){removePreviewTarget(s);}
 void hostSubmit(){mPreviewInputRequest=buildPreviewRequest();try{submitVideoRepeatingLocked();}
   catch(CameraAccessException e){throw new IllegalStateException("HOST rejected submission",e);}}
 void rebuildPreviewBuilder(){mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,0);hostSubmit();repeats++;}
 void reportSubjectStatus(){notices++;}
 void result(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){processSubjectResult(s,q,r);}
 static final class HostSize {int getWidth(){return 3000;}int getHeight(){return 4000;}}
 static final class HostHandler {
  final ArrayDeque<Runnable> tasks=new ArrayDeque<>();
  boolean postDelayed(Runnable r,long ms){tasks.add(r);return true;}
  void drain(){int count=0;while(!tasks.isEmpty()){if(++count>10)throw new AssertionError("unbounded timer");
    SystemClock.hostNow(SystemClock.elapsedRealtimeNanos()+600_000_000L);tasks.remove().run();}}
 }
 static final class HostPreview extends View {
  com.particlesdevs.photoncamera.control.SubjectFrameMapping mapping;
  com.particlesdevs.photoncamera.control.SubjectFrameMapping getSubjectFrameMapping(){return mapping;}
  void setSubjectMappingEnabled(boolean b){if(!b)mapping=null;}
 }
 static final class Input {boolean qualification,lab;}
 static final class VideoAttempt {boolean started,closing,owner=true;Input input=new Input();CameraCaptureSession session;Surface recorderSurface;}
""" + "\n".join(extracted) + "\n}\n"
    stubs["com/particlesdevs/photoncamera/capture/CameraMode.java"] = """package com.particlesdevs.photoncamera.capture;
enum CameraMode {PHOTO,VIDEO,NIGHT}
"""
    stubs["com/particlesdevs/photoncamera/capture/PhotonCamera.java"] = """package com.particlesdevs.photoncamera.capture;
final class PhotonCamera {
 static final Settings settings=new Settings();static Settings getSettings(){return settings;}
 static final class Settings {CameraMode selectedMode=CameraMode.PHOTO;}
}
"""
    stubs["com/particlesdevs/photoncamera/capture/PreferenceKeys.java"] = """package com.particlesdevs.photoncamera.capture;
final class PreferenceKeys {static boolean enabled=true;static boolean isTappedSubjectFocus(){return enabled;}}
"""
    for relative, content in stubs.items():
        target = directory / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content)
    return [directory / name for name in stubs], methods
