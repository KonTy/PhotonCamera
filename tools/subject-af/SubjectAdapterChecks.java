package com.particlesdevs.photoncamera.capture;

import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.camera2.*;
import android.hardware.camera2.params.Face;
import android.hardware.camera2.params.MeteringRectangle;
import android.os.SystemClock;
import com.particlesdevs.photoncamera.control.SubjectFrameMapping;
import com.particlesdevs.photoncamera.control.SubjectGeometryChecks;

import java.util.ArrayList;
import java.util.List;
import static android.hardware.camera2.CaptureRequest.*;

/** Synthetic backend, actual product adapter and exact controller admission method bodies. */
public final class SubjectAdapterChecks {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static CameraCharacteristics characteristics(int detection) {
        CameraCharacteristics c = new CameraCharacteristics();
        c.hostPut(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES, new int[]{detection});
        c.hostPut(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, 10f);
        c.hostPut(CameraCharacteristics.CONTROL_MAX_REGIONS_AF, 1);
        c.hostPut(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, new int[]{0,1,3,4});
        c.hostPut(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, new Rect(0,0,4000,3000));
        c.hostPut(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, new Rect(0,0,4000,3000));
        c.hostPut(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES, new int[]{0,4});
        return c;
    }
    private static CaptureRequest.Builder builder() {
        CaptureRequest.Builder b = new CaptureRequest.Builder();
        b.set(CONTROL_AF_MODE, CONTROL_AF_MODE_AUTO);
        b.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_IDLE);
        b.set(STATISTICS_FACE_DETECT_MODE, STATISTICS_FACE_DETECT_MODE_OFF);
        b.set(CONTROL_VIDEO_STABILIZATION_MODE, 0); b.set(LENS_OPTICAL_STABILIZATION_MODE, 0);
        b.set(SCALER_ROTATE_AND_CROP, 0); b.set(CONTROL_ZOOM_RATIO, 1f);
        b.set(DISTORTION_CORRECTION_MODE, 1); b.set(SCALER_CROP_REGION, new Rect(0,0,4000,3000));
        b.set(CONTROL_AF_REGIONS, new MeteringRectangle[]{new MeteringRectangle(0,0,0,0,0)});
        b.writes.clear();
        return b;
    }
    private static Face face(int id, int shift, boolean eye) {
        return Face.hostFixture(new Rect(1600+shift,1000,2400+shift,2200), id, 90,
                eye ? new Point(1800+shift,1300) : null, new Point(2200+shift,1300));
    }
    private static TotalCaptureResult result(CaptureRequest q, long frame, Face... faces) {
        TotalCaptureResult r = TotalCaptureResult.hostFixture(q, frame);
        r.hostPut(CaptureResult.SENSOR_TIMESTAMP, 1_000_000_000L + frame * 33_000_000L);
        r.hostPut(CaptureResult.STATISTICS_FACE_DETECT_MODE, q.get(STATISTICS_FACE_DETECT_MODE));
        r.hostPut(CaptureResult.STATISTICS_FACES, faces);
        r.hostPut(CaptureResult.CONTROL_AF_STATE, 0);
        r.hostPut(CaptureResult.CONTROL_AF_MODE, q.get(CONTROL_AF_MODE));
        r.hostPut(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE, q.get(CONTROL_VIDEO_STABILIZATION_MODE));
        r.hostPut(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE, q.get(LENS_OPTICAL_STABILIZATION_MODE));
        r.hostPut(CaptureResult.SCALER_ROTATE_AND_CROP, q.get(SCALER_ROTATE_AND_CROP));
        r.hostPut(CaptureResult.CONTROL_ZOOM_RATIO, q.get(CONTROL_ZOOM_RATIO));
        r.hostPut(CaptureResult.DISTORTION_CORRECTION_MODE, q.get(DISTORTION_CORRECTION_MODE));
        r.hostPut(CaptureResult.SCALER_CROP_REGION, q.get(SCALER_CROP_REGION));
        return r;
    }
    private static SubjectFrameMapping mapping(long frame, long now) {
        return new SubjectFrameMapping(1_000_000_000L+frame*33_000_000L, now,
                1000,2000,0,0,1000,2000,180,false,SubjectGeometryChecks.texture(true));
    }
    private static final class Fixture {
        final SubjectAutoFocus focus = new SubjectAutoFocus();
        final CameraCharacteristics c = characteristics(2);
        final CaptureRequest.Builder b = builder();
        final Object session = new Object();
        long now = 2_000_000_000L;
        Fixture() { check(focus.configure(session,b,c,true,false), "enable advertised FULL"); }
        void observe(long frame, Face... faces) {
            CaptureRequest q = b.build();
            focus.observe(q,result(q,frame,faces),now,true,4000,3000,mapping(frame,now));
        }
        void select() {
            observe(1,face(7,0,true));
            check(focus.select(mapping(1,now),500,1000,now,4000,3000,false), "timestamp-matched explicit tap");
        }
    }
    private static void adapter() {
        check(SubjectAutoFocus.detectionMode(null)==0, "missing detection modes unsupported");
        check(SubjectAutoFocus.detectionMode(new int[]{0})==0, "OFF-only unsupported");
        check(SubjectAutoFocus.detectionMode(new int[]{0,1})==1, "SIMPLE fallback");
        check(SubjectAutoFocus.detectionMode(new int[]{0,1,2})==2, "FULL preferred");
        Fixture f = new Fixture(); f.select();
        check(f.focus.status()==SubjectAutoFocus.Status.EYE && f.b.get(CONTROL_AF_MODE)==4, "continuous eye AF");
        f.b.writes.clear();
        f.now += 33_000_000L; f.observe(2,face(7,10,true));
        check(f.b.writes.isEmpty(), "region writes throttled to 5Hz");
        f.now += 220_000_000L; f.observe(8,face(7,20,true));
        check(f.b.writes.equals(List.of("CONTROL_AF_REGIONS")), "only AF region updated");
        check(f.b.get(CONTROL_AF_TRIGGER)==0, "continuous trigger remains IDLE");
        f.b.writes.clear();
        f.now += 220_000_000L; f.observe(15,face(7,20,false));
        check(f.focus.status()==SubjectAutoFocus.Status.FACE, "eye-to-face fallback");
        check(f.b.writes.equals(List.of("CONTROL_AF_REGIONS")), "fallback no trigger/AE/AWB");
        f.now += 33_000_000L; f.observe(16,face(8,20,true));
        check(!f.focus.active() && f.focus.status()==SubjectAutoFocus.Status.LOST, "ID swap cannot retarget");
        check(f.b.get(CONTROL_AF_MODE)==1, "temporary mode restored, not persisted");
        check(f.b.get(CONTROL_AF_REGIONS)[0].weight==0, "baseline regions restored");
        f.now += 33_000_000L; f.observe(17,face(8,20,true));
        check(!f.focus.active(), "no automatic selection after loss");

        f = new Fixture(); f.select();
        long oldEpoch = f.focus.epoch();
        check(f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false), "explicit re-tap");
        check(!f.focus.expire(oldEpoch,f.now+600_000_000L) && f.focus.active(), "old expiry cannot cancel new tap");
        check(f.focus.cancel(SubjectAutoFocus.Status.OFF,true), "cancel restores current ownership");
        check(f.b.get(CONTROL_AF_MODE)==1, "re-tap preserves original AUTO baseline");
        check(f.focus.configure(f.session,f.b,f.c,false,false), "setting OFF retires detection");
        check(f.b.get(STATISTICS_FACE_DETECT_MODE)==0, "original face mode restored");
        f = new Fixture(); f.select();
        f.b.set(CONTROL_AF_MODE,0); f.b.writes.clear();
        f.now += 33_000_000L; f.observe(2,face(7,0,true));
        check(f.b.writes.isEmpty() && f.b.get(CONTROL_AF_MODE)==0, "never restores over manual AF_OFF");
        check(f.focus.status()==SubjectAutoFocus.Status.OWNER_CHANGED, "manual owner notice");
        f = new Fixture(); f.select();
        check(f.focus.expire(f.focus.epoch(),f.now+600_000_000L) && !f.focus.active(), "no-frame expiry restores");
        f = new Fixture(); f.select(); f.focus.invalidate(); f.b.writes.clear();
        check(!f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false), "old lifecycle snapshot refused");
        check(f.b.writes.isEmpty(), "no stale lifecycle write");

        for (boolean video : new boolean[]{false,true}) {
            f = new Fixture();
            f.focus.invalidate(); f.b.set(CONTROL_AF_MODE,video?3:1);
            f.focus.configure(new Object(),f.b,f.c,true,video);
            f.observe(1,face(7,0,true));
            check(f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false), "PHOTO/VIDEO tap");
            check(f.b.get(CONTROL_AF_MODE)==(video?3:4), "VIDEO retains its compatible continuous owner");
            check(f.focus.cancel(SubjectAutoFocus.Status.OFF,true), "PHOTO/VIDEO cancellation");
            check(f.b.get(CONTROL_AF_MODE)==(video?3:1), "PHOTO/VIDEO original mode restored");
        }
        f = new Fixture(); f.b.set(CONTROL_AF_MODE,0); f.observe(1,face(7,0,true)); f.b.writes.clear();
        check(!f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false)
                && f.b.writes.isEmpty(), "manual AF_OFF selection writes nothing");
        f = new Fixture(); f.c.hostPut(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE,0f);
        f.focus.invalidate(); f.b.writes.clear();
        check(!f.focus.configure(new Object(),f.b,f.c,true,false) && f.b.writes.isEmpty(), "fixed lens unsupported");
        f = new Fixture(); f.observe(1,face(7,0,true)); f.b.writes.clear();
        check(!f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,true)
                && f.b.writes.isEmpty(), "ordinary tagged tap owner not stolen");
        check(!f.focus.select(mapping(1,f.now),500,1000,f.now+250_000_001L,4000,3000,false),
                "stale rendered frame refused");
        check(!f.focus.select(mapping(999,f.now),500,1000,f.now,4000,3000,false),
                "unknown rendered timestamp refused");
        f = new Fixture(); f.select(); f.b.writes.clear();
        CaptureRequest q=f.b.build();
        f.focus.observe(q,result(q,1,face(8,0,true)),f.now,true,4000,3000,mapping(1,f.now));
        check(f.focus.active()&&f.b.writes.isEmpty(), "duplicate completed result cannot change identity");
        f.focus.observe(f.b.build(),result(q,2,face(8,0,true)),f.now,true,4000,3000,mapping(2,f.now));
        check(f.focus.active()&&f.b.writes.isEmpty(), "wrong request object discarded");
        f.now+=33_000_000L;
        SubjectFrameMapping changed=new SubjectFrameMapping(1,f.now,1000,2000,0,0,1000,2000,
                0,false,SubjectGeometryChecks.texture(true));
        f.focus.observe(q,result(q,2,face(7,0,true)),f.now,true,4000,3000,changed);
        check(!f.focus.active()&&f.focus.status()==SubjectAutoFocus.Status.MAPPING_UNKNOWN,
                "render rotation change cancels with restoration");

        f = new Fixture(); f.select();
        f.b.writes.clear();
        f.focus.suspend(SubjectAutoFocus.Status.UNSUPPORTED);
        check(!f.focus.active() && f.b.writes.isEmpty(), "unsafe admission suspends without writes");
        long suspendedEpoch = f.focus.epoch();
        f.focus.suspend(SubjectAutoFocus.Status.UNSUPPORTED);
        check(f.focus.epoch()==suspendedEpoch, "repeated unsupported callbacks cannot churn epochs/notices");
        check(f.focus.configure(f.session,f.b,f.c,true,false), "later admitted work restores pending AF");
        check(f.b.get(CONTROL_AF_MODE)==1 && f.b.get(CONTROL_AF_REGIONS)[0].weight==0,
                "suspension retains original restore snapshot, never reselects");
        check(!f.focus.active(), "restoration cannot revive target");

        f = new Fixture();
        f.focus.configure(f.session,f.b,f.c,false,false);
        f.b.set(SCALER_ROTATE_AND_CROP,4);
        check(f.focus.configure(f.session,f.b,f.c,true,false), "AUTO template can request explicit NONE");
        check(f.b.get(SCALER_ROTATE_AND_CROP)==0, "opt-in owns NONE, not automatic coordinate conversion");
        f.focus.suspend(SubjectAutoFocus.Status.OFF);
        check(f.focus.configure(f.session,f.b,f.c,false,false), "OFF after unsafe suspension restores request");
        check(f.b.get(SCALER_ROTATE_AND_CROP)==4, "prior AUTO restored on OFF");
        f.focus.configure(f.session,f.b,f.c,true,false);
        f.b.set(SCALER_ROTATE_AND_CROP,1);
        f.focus.configure(f.session,f.b,f.c,false,false);
        check(f.b.get(SCALER_ROTATE_AND_CROP)==1, "external rotation owner not overwritten");

        f = new Fixture();
        check(f.focus.configure(f.session,f.b,f.c,true,true), "same-builder mode change retires PHOTO config");
        f.b.set(CONTROL_AF_MODE,3);
        check(f.focus.configure(f.session,f.b,f.c,true,true), "VIDEO mode reconfigures its own continuous capability");
        f.observe(2,face(7,0,true));
        check(f.focus.select(mapping(2,f.now),500,1000,f.now,4000,3000,false)
                && f.b.get(CONTROL_AF_MODE)==3, "no stale CONTINUOUS_PICTURE in VIDEO");

        f = new Fixture();
        f.focus.invalidate(); f.c.hostPut(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES,new int[]{1});
        f.focus.configure(f.session,f.b,f.c,true,false); f.observe(1,face(-1,0,true));
        check(f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false)
                && f.focus.status()==SubjectAutoFocus.Status.FACE, "SIMPLE adapter never uses eye landmarks");

        f = new Fixture(); f.select(); q=f.b.build();
        TotalCaptureResult mismatch=result(q,2,face(7,0,true));
        mismatch.hostPut(CaptureResult.CONTROL_AF_MODE,1);
        f.focus.observe(q,mismatch,f.now,true,4000,3000,mapping(2,f.now));
        check(!f.focus.active(), "request/result AF mismatch stops target");
        f = new Fixture(); f.select();
        Rect crop=new Rect(100,100,3900,2900);f.b.set(SCALER_CROP_REGION,crop);
        f.now+=33_000_000L;f.observe(2,face(7,0,true));
        check(!f.focus.active() && f.b.get(SCALER_CROP_REGION)==crop, "crop change stops without undoing zoom");
        for(int state:new int[]{4,5}) {
            f=new Fixture();q=f.b.build();
            TotalCaptureResult locked=result(q,1,face(7,0,true));
            locked.hostPut(CaptureResult.CONTROL_AF_STATE,state);
            f.focus.observe(q,locked,f.now,true,4000,3000,mapping(1,f.now));f.b.writes.clear();
            check(!f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,false)
                    && f.focus.status()==SubjectAutoFocus.Status.CONTINUOUS_REQUIRED,
                    "ordinary AUTO idle lock explicitly requires existing Continuous Picture control");
            check(f.b.writes.isEmpty() && f.b.get(CONTROL_AF_MODE)==1 && f.b.get(CONTROL_AF_TRIGGER)==0,
                    "AUTO lock is not cancelled or silently changed");
            check(!f.focus.select(mapping(1,f.now),500,1000,f.now,4000,3000,true) && f.b.writes.isEmpty(),
                    "owned tap lock retains priority");
            f.b.set(CONTROL_AF_MODE,4);f.now+=33_000_000L;f.observe(2,face(7,0,true));
            check(f.focus.select(mapping(2,f.now),500,1000,f.now,4000,3000,false),
                    "explicit Continuous Picture control permits later tap selection");
        }
    }
    private static void mappingContracts() {
        CameraCharacteristics c=characteristics(2);
        CaptureRequest.Builder b=builder();
        CaptureRequest q=b.build();TotalCaptureResult r=result(q,1,face(7,0,true));
        check(SubjectAutoFocus.qualifiedCrop(c,q,r,true)!=null,"known OFF stabilization/NONE rotation qualifies");
        r.hostPut(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE,1);
        check(SubjectAutoFocus.qualifiedCrop(c,q,r,true)==null,"lagging actual EIS ON refused");
        r.hostPut(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE,0); b.set(CONTROL_VIDEO_STABILIZATION_MODE,1);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"pending requested EIS ON refused");
        b.set(CONTROL_VIDEO_STABILIZATION_MODE,0);b.set(SCALER_ROTATE_AND_CROP,4);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"AUTO to NONE framework conversion refused");
        b.set(SCALER_ROTATE_AND_CROP,1);r.hostPut(CaptureResult.SCALER_ROTATE_AND_CROP,1);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"explicit 90 without AUTO conversion refused");
        b.set(SCALER_ROTATE_AND_CROP,0);r.hostPut(CaptureResult.SCALER_ROTATE_AND_CROP,0);
        r.hostPut(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE,null);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"unknown OIS refused");
        r.hostPut(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE,0);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,false)==null,"unqualified logical/physical route refused");
        b.set(CONTROL_ZOOM_RATIO,2f);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"logical zoom-ratio mapping refused");
        b.set(CONTROL_ZOOM_RATIO,1f);
        Rect active=new Rect(50,50,4050,3050),pre=new Rect(0,0,4100,3100);
        c.hostPut(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE,active);
        c.hostPut(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE,pre);
        b.set(DISTORTION_CORRECTION_MODE,0);b.set(SCALER_CROP_REGION,pre);
        r.hostPut(CaptureResult.DISTORTION_CORRECTION_MODE,0);r.hostPut(CaptureResult.SCALER_CROP_REGION,pre);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)!=null,"distortion OFF uses PRE_CORRECTION");
        b.set(DISTORTION_CORRECTION_MODE,1);r.hostPut(CaptureResult.DISTORTION_CORRECTION_MODE,1);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"distortion FAST cannot use outside-active crop");
        b.set(SCALER_CROP_REGION,active);r.hostPut(CaptureResult.SCALER_CROP_REGION,active);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)!=null,"distortion FAST uses ACTIVE");
        r.hostPut(CaptureResult.DISTORTION_CORRECTION_MODE,0);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"distortion mode transition refused");
        r.hostPut(CaptureResult.DISTORTION_CORRECTION_MODE,null);b.set(DISTORTION_CORRECTION_MODE,null);
        check(SubjectAutoFocus.qualifiedCrop(c,b.build(),r,true)==null,"unknown coordinate space refused");
    }
    private static ControllerHost controller(boolean video) {
        PreferenceKeys.enabled=true;
        ControllerHost h=new ControllerHost();
        h.mCaptureSession.device=h.mCameraDevice;
        h.mCameraCharacteristics=characteristics(2);
        h.mPreviewRequestBuilder=builder();
        h.mSubjectSession=h.mCaptureSession;h.mSubjectSessionBuilder=h.mPreviewRequestBuilder;
        h.hostBegin();h.hostAdd(h.surface);
        if(video)h.hostAdd(h.recorderSurface);
        if(video)h.mPreviewRequestBuilder.set(CONTROL_AF_MODE,3);
        PhotonCamera.settings.selectedMode=video?CameraMode.VIDEO:CameraMode.PHOTO;
        if(video){h.mVideoAttempt=new ControllerHost.VideoAttempt();h.mVideoAttempt.started=true;
            h.mVideoAttempt.session=h.mCaptureSession;h.mVideoAttempt.recorderSurface=h.recorderSurface;
            h.mVideoRecorderSurface=h.recorderSurface;h.mIsRecordingVideo=true;}
        h.hostSubmit();
        h.mTextureView.mapping=mapping(2,2_000_000_000L);
        SystemClock.hostNow(2_000_000_000L);
        return h;
    }
    private static void controllerFlow() {
        for(boolean video:new boolean[]{false,true}) {
            ControllerHost h=controller(video);
            CaptureRequest q=h.mPreviewInputRequest;
            h.result(new CameraCaptureSession(),q,result(q,1,face(7,0,true)));
            check(h.repeats==0,"wrong session rejected before configuration writes");
            h.result(h.mCaptureSession,h.mPreviewRequestBuilder.build(),result(q,1,face(7,0,true)));
            check(h.repeats==0,"non-submitted request rejected before configuration writes");
            h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
            check(h.repeats==1,"FD enabled only on admitted actual session");
            q=h.mPreviewInputRequest;
            h.result(h.mCaptureSession,q,result(q,2,face(7,0,true)));
            check(h.repeats==1,"metadata without tap cannot select a subject");
            check(h.trySelectSubjectFocus(500,1000,h.mTextureView,false),"actual tap admission body selects");
            check(h.repeats==2&&h.mSubjectFocus.active(),"selection routes through repeating rebuild");
            check(h.mPreviewInputRequest.hostTargets().equals(video?List.of(h.surface,h.recorderSurface):List.of(h.surface)),
                    "existing preview and recording targets retained by synthetic repeating backend");
            h.clearSubjectFocusOwnership();
            check(!h.mSubjectFocus.active()&&h.mPreviewRequestBuilder.get(CONTROL_AF_MODE)==(video?3:1),
                    "manual/reset clear restores before replacement owner");
            int repeats=h.repeats;
            h.mMainHandler.drain();
            check(h.repeats==repeats,"retired expiry cannot revive cancelled selection");
        }
        ControllerHost h=controller(true);
        h.mVideoAttempt.closing=true;h.mPreviewRequestBuilder.writes.clear();
        CaptureRequest q=h.mPreviewInputRequest;
        h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"closing recording owner excludes all new builder writes");
        h=controller(true);h.mHighSpeedRecording=true;h.mPreviewRequestBuilder.writes.clear();
        q=h.mPreviewInputRequest;h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"high-speed recording excludes tracking writes");
        h=controller(true);h.mVideoAttempt.input.qualification=true;h.mPreviewRequestBuilder.writes.clear();
        q=h.mPreviewInputRequest;h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"diagnostic recording owner excluded");
        h=controller(false);h.isCameraResumed=false;h.mPreviewRequestBuilder.writes.clear();
        q=h.mPreviewInputRequest;h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"paused lifecycle cannot configure detection");
        for(int variant=0;variant<10;variant++) {
            h=controller(true);
            switch(variant) {
                case 0:h.openToken.incrementAndGet();break;
                case 1:h.mSubjectSessionBuilder=builder();break;
                case 2:h.mSubjectClosing=true;break;
                case 3:h.mVideoAttempt.started=false;break;
                case 4:h.mVideoAttempt.owner=false;break;
                case 5:h.mVideoAttempt.input.lab=true;break;
                case 6:h.mVideoAttempt.session=new CameraCaptureSession();break;
                case 7:h.logical=true;break;
                case 8:h.physicalID="2";break;
                case 9:h.useMaximumResolutionKey=true;break;
                default:throw new AssertionError();
            }
            h.mPreviewRequestBuilder.writes.clear();q=h.mPreviewInputRequest;
            h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
            check(h.mPreviewRequestBuilder.writes.isEmpty(),"session/token/closing/VIDEO owner gate "+variant);
        }
        h=controller(false);
        android.view.View scaledParent=new android.view.View();scaledParent.scaleX=1.1f;
        h.mTextureView.parent=scaledParent;
        h.result(h.mCaptureSession,h.mPreviewInputRequest,result(h.mPreviewInputRequest,1,face(7,0,true)));
        h.result(h.mCaptureSession,h.mPreviewInputRequest,result(h.mPreviewInputRequest,2,face(7,0,true)));
        h.mPreviewRequestBuilder.writes.clear();
        check(!h.trySelectSubjectFocus(500,1000,h.mTextureView,false)&&h.mPreviewRequestBuilder.writes.isEmpty(),
                "ancestor scale cannot silently map a tap");
    }
    private static void diagnosticScope() {
        ControllerHost h=controller(false);
        CaptureRequest q=h.mPreviewInputRequest;
        h.mPreviewRequestBuilder.writes.clear();
        List<String> receipts=new ArrayList<>();
        DiagnosticWriteScope scope=DiagnosticWriteScope.create(new Object(),receipts::add);
        scope.bindLedger(new DiagnosticDrainOwner(scope));scope.activate();
        h.result(h.mCaptureSession,q,result(q,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"active diagnostic admission rejects BEFORE builder mutation");
        Runnable retained=()->scope.runCallback(()->h.result(h.mCaptureSession,q,result(q,2,face(7,0,true))));
        scope.releaseAfterDrain(); // No pending fixture work/resources; NOT a real native drain proof.
        retained.run();
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"retired diagnostic continuation remains read-only");
        List<Runnable> pending=new ArrayList<>();
        DiagnosticWriteScope.submit(pending::add,()->{});
        DiagnosticWriteScope second=DiagnosticWriteScope.create(new Object(),receipts::add);
        second.bindLedger(new DiagnosticDrainOwner(second));
        boolean rejected=false;try{second.activate();}catch(IllegalStateException expected){rejected=true;}
        check(rejected,"ordinary work admission prevents concurrent diagnostic activation");
        pending.get(0).run();
        check(DiagnosticWriteScope.isOrdinaryIdle(),"all bounded fixture continuations drained");
    }
    private static void provenance() {
        ControllerHost h=controller(false);
        check(h.hostAdmitted(),"actual accepted submission records source-owned preview provenance");
        h.hostAdd(android.view.Surface.hostFixture());
        check(!h.hostAdmitted(),"target addition retires old submission before new AF mutation");
        h.hostSubmit();
        check(h.hostAdmitted(),"PHOTO preview+RAW-like target requires actual rebuild/accepted submission");
        h.mCaptureSession.hostRejectSubmission=true;
        boolean rejected=false;try{h.hostSubmit();}catch(IllegalStateException expected){rejected=true;}
        check(rejected&&!h.hostAdmitted(),"failed backend submission never retains prior target proof");
        h.mCaptureSession.hostRejectSubmission=false;h.hostSubmit();
        check(h.hostAdmitted(),"only a later accepted submission restores proof");
        h.mPreviewInputRequest=h.mPreviewRequestBuilder.build();
        check(!h.hostAdmitted(),"unrecorded request build cannot borrow prior accepted proof");
        h.hostSubmit();
        h.mRepeatingSequenceIds.put(h.mCaptureSession,999);
        check(!h.hostAdmitted(),"different repeating sequence cannot borrow target membership");

        h=controller(true);
        CaptureRequest old=h.mPreviewInputRequest;
        android.view.Surface oldRecorder=h.recorderSurface;
        h.hostRemove(oldRecorder);
        check(!h.hostAdmitted(),"recorder removal retires old recording target witness");
        h.recorderSurface=android.view.Surface.hostFixture();
        h.mVideoRecorderSurface=h.recorderSurface;h.mVideoAttempt.recorderSurface=h.recorderSurface;
        h.hostAdd(h.recorderSurface);h.hostSubmit();
        check(h.hostAdmitted()&&h.mPreviewInputRequest.hostTargets().equals(List.of(h.surface,h.recorderSurface)),
                "recorder replacement preserves real source-owned preview+new-recorder membership");
        check(old.hostTargets().contains(oldRecorder)&&!old.hostTargets().contains(h.recorderSurface),
                "submitted snapshots do not mutate old recording requests");
        h.mPreviewRequestBuilder.writes.clear();
        h.result(h.mCaptureSession,old,result(old,1,face(7,0,true)));
        check(h.mPreviewRequestBuilder.writes.isEmpty(),"stale recording request cannot trigger configuration writes");
        h.hostAdd(android.view.Surface.hostFixture());h.hostSubmit();
        check(!h.hostAdmitted(),"unexpected extra regular VIDEO target is unqualified");
        h=controller(true);h.hostRemove(h.surface);h.hostSubmit();
        check(!h.hostAdmitted(),"record-only target set cannot qualify preview AF");
        h=controller(true);h.mVideoRecorderSurface=android.view.Surface.hostFixture();
        check(!h.hostAdmitted(),"foreign recorder surface cannot qualify the current owner");
        h=controller(true);h.mVideoAttempt.recorderSurface=null;
        check(!h.hostAdmitted(),"missing actual owner recorder witness is not guessed");
        h=controller(true);h.mPreviewProvenance.invalidate();h.hostSubmit();
        check(!h.hostAdmitted(),"untracked/Lab/lifecycle-invalidated builder cannot regain proof by submission alone");
        h=controller(false);
        h.mPreviewProvenance.submitted(h.mCaptureSession,h.mPreviewRequestBuilder,h.mPreviewInputRequest,
                h.openToken.get(),-1);
        check(!h.hostAdmitted(),"nonaccepted negative sequence cannot establish target provenance");
        h=controller(false);
        h.mPreviewRequestBuilder=builder();h.mSubjectSessionBuilder=h.mPreviewRequestBuilder;
        h.mPreviewRequestBuilder.addTarget(h.surface);h.hostSubmit();
        check(!h.hostAdmitted(),"unrecorded builder construction cannot guess target proof from current surface field");
        for(boolean remove:new boolean[]{false,true}) {
            h=controller(false);h.mPreviewRequestBuilder.hostRejectTargetWrites=true;
            boolean failed=false;
            try{if(remove)h.hostRemove(h.surface);else h.hostAdd(android.view.Surface.hostFixture());}
            catch(IllegalArgumentException expected){failed=true;}
            check(failed&&!h.hostAdmitted(),"target API error propagates and invalidates proof");
            h.mPreviewRequestBuilder.hostRejectTargetWrites=false;h.hostSubmit();
            check(!h.hostAdmitted(),"failed target mutation needs fresh tracked builder, not guessed recovery");
        }
    }
    public static void main(String[] args) {
        if(android.os.Build.VERSION.SDK_INT<31) {
            SubjectAutoFocus f=new SubjectAutoFocus();
            CaptureRequest.Builder b=builder();b.writes.clear();
            CameraCharacteristics c=characteristics(2);
            check(!f.configure(new Object(),b,c,true,false)
                    && f.status()==SubjectAutoFocus.Status.UNSUPPORTED && b.writes.isEmpty() && c.hostReads.isEmpty(),
                    "API26 opt-in is explicitly unsupported before newer metadata reads/writes");
            check(SubjectAutoFocus.qualifiedCrop(null,null,null,true)==null,"API26 mapping rejects before key access");
            System.out.println("PASS API26 source gate checks="+checks+" backend=synthetic-JVM not-old-Android-runtime");
            return;
        }
        adapter();mappingContracts();controllerFlow();provenance();diagnosticScope();
        System.out.println("PASS adapter/controller/scope checks="+checks
                +" backend=synthetic-JVM Android/ownership-ledger/HAL=UNQUALIFIED");
    }
}
