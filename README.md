# PhotonCamera

Android Camera that uses Enhanced Image Processing

## Local consolidation status

The development tree retains the combined camera controls, manual focus,
handheld Night processing, subject-AF controls and later foreground interval
source work. Consolidation is source preservation, not a new APK, successful
build, device qualification or permission to deploy.

Reviewer and Night dirty source now have local commits integrated through real
merge commits, including the manual/AF release ancestry. Their functional work
was already present in the newer combined implementation; individually reviewed
overlaps retain its later fixes. Superseded alternatives and per-file rationale
are inert text under `tools/experimental/camera-history`, not active source sets.
The app implementation and existing regression sources were not downgraded.

Unqualified host-tooling source remains inert text under
`tools/experimental/host-watchdog`. No tests or build workload were run during
disk consolidation. Existing media, settings and signing keys are not part of
the consolidation commits. See [the coordinator handoff](docs/CAMERA_HANDOFF.md)
for integration references and the remaining runtime/cleanup gates.

## Parallel test apps are temporary

Finished parallel feature work must be integrated into the main development
branch and canonical app (`com.particlesdevs.photoncamera`), validated and deployed
together, not left in separate test installations. Test package suffixes are
temporary qualification tools. Remove redundant copies only after verified
preservation/migration of each package's settings, private state and captured
media, and successful verification of the consolidated main app. Different
packages have different app data/UIDs; installing the main package is not an
in-place update of a test package. Never uninstall, clear data or reset settings
as a migration shortcut.

## Earlier deployment: canonical debug 27214

The canonical debug build 27214 was installed; its installed APK was read back
and verified byte-for-byte against the accepted candidate. Permission-blocked
initialization retained all 105 original typed migrated settings and the separate
string version value `"4"`. After camera initialization, 103 entries remain
type-identical; two OIS capability caches normalized string flags to equivalent
booleans. All 105 configuration values across seven settings scopes remain
semantically preserved, with schema version 4 retained.

Camera and microphone permissions were approved through Android's normal
while-in-use permission flow. The camera UI loaded and a canonical camera client
was observed. Portrait Fn open/close and Photo-to-Video-to-Photo idle controls
completed without capture or recording and changed no settings entries. Returning
to Settings released the camera clients; no microphone access was recorded.

Full image/video/selected-media and notification permissions remain ungranted;
no location, all-files or Storage Access Framework (SAF) access was provisioned.
This warm permission-flow session does not establish general cold-start behavior:
normal non-secure debug cold-start policy requests `READ_MEDIA_IMAGES`,
`READ_MEDIA_VIDEO` and SAF, while secure and temporary manual-photo paths differ.
Grants belonging to another package/UID do not transfer. Normal Android keyguard
dismissal changed no credentials or lock policy.

Physical Photo, Video and RAW capture/output, portrait and both landscape sensor
rotation, RAW container/audio writer drain, optical/display behavior, and eligible
handheld Night processing remain unqualified. Idle UI success is not proof of
hardware continuity or capture quality.
Selecting an Fn capture pipeline in the installed build produced a confirmed
input-dispatch ANR: restart teardown joined the camera callback thread while
holding a monitor needed by that thread. The source fix defers main-thread
dispatch while that monitor is held, preserving the atomic setting selection
before teardown. Handset verification of the fix remains pending.
Original app state and outputs, including helper recordings and logs, are
preserved without reset or uninstall. All five temporary test/helper packages
remain installed intentionally until canonical qualification and fresh
data-preservation checks permit their removal.

## Photo and video preview layout

PHOTO and ordinary VIDEO share the saved PHOTO viewport and control anchors.
VIDEO fits its complete image inside that fixed envelope, using letterbox bands
rather than stretching or cropping. The explicit wide-photo aspect option is
preserved; switching modes does not rewrite it or change capture/recording sizes,
lens field of view or zoom. Grid, horizon, focus/white-balance markers and touch
coordinates follow the inner image, and taps in the bands do not meter the scene.
Timer/FPS share a fixed slot and optional controls reserve their available space.
The visible GL surface keeps its outer bounds when only the inner fit changes.
On compatible API 29+ routes, idle PHOTO/VIDEO use two preconfigured native-size
consumers in one foreground session, retaining the original still outputs.
Only the selected preview is a repeating target: the inactive consumer is
preconfigured, not continuously live. Exact output support is queried using
CameraDeviceSetup when available, otherwise the already-owned CameraDevice,
including the saved VIDEO EIS and idle FPS session parameters. Unsupported,
unknown or incompatible profiles take the explicit ordinary restart fallback.
Descriptor support is not proof of native continuity or stabilization/FOV parity.

An admitted handoff drains the previous request's feed live in its previous fit.
Texture, native fit and mapping change together only after a target buffer
matches a current accepted repeating request's result and does not precede the
last actually submitted camera timestamp. Request replacement, stale results,
consumer replacement and pause invalidate admission. A selection or black-gated
draw does not count as presentation. No image is cached or replayed, no producer
buffer or visible compositor is resized, and no recorder/audio is acquired by
idle mode selection. Incompatible restarts retain the conservative black/fresh
image gate; the admitted path does not use it to conceal its transition.
The grid is an ordinary overlay View, not a separately resized compositor.
Hardware frame gaps, session-key EIS transitions and first-use allocation remain
native validation requirements; a host draw submission is not display scanout.

With `-PcameraStartupTiming=true`, bounded numeric `PhotonSwitch` records describe
at most 16 switches per resume and 12 records per switch. Events are 0 current
initial output ready, 1 semantic switch begin, 2 exact result witness, 3 actual
target sharp submission, 4 distinct qualified follow-up draw, 5 owner retirement,
6 fresh old-feed draw while pending and 7 superseded pending switch. Event 0 is
bound to the current pair/open/session/request/consumer, not an earlier resume's
startup phase 10. Its result witness and readiness marker are bounded to 16
configured baselines per resume. Three early result samples leave a reserved
fourth result witness for the actual committed tuple even if fit is delayed.
The reserved event 2 may be emitted after rendering; `result_ns` is the actual
result observation time, `draw_ns` the sharp GL submission time, and `ns` the
log emission time. Measure `draw_ns - start_ns`, not post-submission proxy time.
`rev` is a scalar built-request serial independent of diagnostic bookkeeping,
`seq` the accepted SDK sequence, and `ts` the exact sensor/consumer timestamp.
The same-device/session/consumer/outer flags and session/resize/teardown/black
deltas describe application ownership, not a guarantee of no internal HAL work.
Production eligibility and presentation do not depend on diagnostic logging.

Continuous RAW capture reports unavailable/busy admission and pre-saver start
failure instead of painting a rejected start as recording. This does not claim
every RAW backend failure is reproduced or fixed. Camera client closure, Home,
or a zero queued-frame count is not a RAW writer/container/audio drain receipt.
Source inspection and a bounded native check found no app-owned display
brightness override; system/user brightness policy, camera AE and image
processing are not changed by this work.

## Camera rotation

The camera window follows the orientation sensor, including either landscape
direction, independently of the system auto-rotate toggle. Orientation and
screen-size changes are handled by the existing Activity: the UI does not
deliberately recreate the camera, replace its preview consumers, or end a video
or RAW recording just to rotate controls. Landscape uses a side shutter/gallery/
camera-switch rail and a readable one-item-wide Photo/Video picker. The fitted
image, focus coordinates, front-camera horizontal mirror, HUD and horizon follow
the display; controls do not receive a second icon-only rotation.

Fn stays below the header and scrolls when the available image height is short.
The lens/zoom cluster temporarily becomes horizontal in landscape and restores
its configured dock in portrait without changing the saved preference. Navigation
and cutout insets are applied once around the landscape controls. Existing still
capture and video-start orientation snapshots are unchanged; rotating the UI
during recording does not rewrite a running recorder's orientation hint.

Host regressions cover real layout/view dispatch, retained Activity configuration
changes, preview handoff/submission barriers, focus/mirror geometry and Java
recording-owner preservation. These do not establish device EGL/surface survival,
visible pixels, sensor accuracy, encoded orientation or Android/JNI/RAW continuity;
those remain handset gates. The rotation source follow-up is not part of the
previously accepted signed 27213 artifact and has no new APK identity allocated.

## Capture quick controls

The visible mode strip contains only **Photo** and **Video**. The **Fn** overlay
inside the fitted image has two rows of current-value tiles; selecting a tile
shows its available values without opening a settings page or resizing the
preview. Photo capture pipelines (Photo, Night, Motion and Unlimited) and normal
or RAW video remain available through the **Capture** tile. Existing mode
ordinals and the saved legacy quick-mode order are not migrated or rewritten.
In particular, saved RAW Video ordinal 1 opens in the Video family; use
**Video → Fn → Capture → RAW Video** to select it again.

For accessible automation, open `capture_fn_button`, select
`quick_pipeline_entry` (description **Capture pipeline**), then select
`quick_capture_encoded_video` (**Capture pipeline: encoded video**) or
`quick_capture_raw_video` (**Capture pipeline: RAW video**). These are resource
IDs in the running application's package. Their direct setting mutation is
the global string-backed `pref_camera_mode_key`: respectively `5` (encoded
VIDEO) or `1` (RAWVIDEO). Neither changes codec, container, Lab, color, FPS or
resolution preferences. Explicit encoded selection updates the remembered Video
pipeline, so a subsequent Photo → Video family switch restores VIDEO5 rather
than RAW1. A selected Video family label alone does not establish that backend.

Controls use the existing capture/recording settings and backend routes. Video
choices check advertised camera/codec descriptors without acquiring a recorder
or microphone; complete session/encoder validation still occurs at the shutter.
Unsupported/unknown choices are unavailable, not successful-recording claims.
The existing SDR8, SDR10, HLG10 and HDR10 profiles are retained; O-Log2 is not
implemented. RAW has sensor data rather than a baked video profile. Ordinary
video remains native 16:9. The compact top header prefixes configuration with
`CFG`: configured FPS is not measured throughput, and a RAW/photo input size
is not a claim about the final cropped or downscaled output. Focus state and
aperture, when present, come from preview results.

Fn changes and failed-application rollback refresh the shared FPS badge and
legacy settings-bar values as well as Fn and its configuration label. Entering
Lab shows its disabled requested-FPS indicator; returning to ordinary video
restores the normal FPS icon and settings-bar row. This presentation refresh
retains mode-specific row visibility and does not reset capture progress,
unlock controls, change lens/mode, or restart the camera by itself. The targeted
81-case host suite passed for the combined canonical debug APK 27216, which passed
independent payload, original-signature, resource, DEX and native/assets
acceptance and was subsequently installed. Device UI testing on 27216 exposed
an Fn/manual-toggle hit-target overlap; that remains an actual historical failure,
not a handset repair pass.

The subsequent source candidate bounds Fn's existing scroll viewport to a free
band below its header inside the fitted image, clear of the transformed visible
manual, lens/zoom and legacy settings controls. Overflow remains scrollable.
When simultaneous panels leave less than a touch-height band, only the Fn
viewport and its descendant accessibility surface are temporarily hidden;
its open state and existing Back priority remain, and it returns when room is
available. Opening a panel does not introduce a new close-other-panel policy.
The preview bounds, settings and capture owners do not change. The later repair
and corrected canonical fixture passed all 98 targeted host cases in seven fresh
JVMs (nine XML reports). Canonical debug APK 27217 (0.97), built from that frozen
reviewed source, passed independent payload, original-signature, resource,
manifest, DEX and native/assets acceptance. Its native payload is inherited,
including both arm64-v8a and armeabi-v7a, the 27213/0.93 native macros and the
armv7 libarchive 4K PT_LOAD exception; this is not a fresh native build or an
all-ELF-16K qualification.

At the 27217 acceptance stage, that APK was not deployed and the device still
had 27216. Handset verification of the overlap repair and capture/output
qualification remained pending. The 49-group device QA matrix remains incomplete.
The requested
all-permutations Fn capture/recording and actual-output/metadata verification
has only a source-derived catalogue and proof requirements so far: the supported
combination count is unknown, no Fn campaign pass is established, and pairwise
coverage has not been approved as a substitute.

Source review after a user-reported launch error identified a separate shared
manual-console lifecycle leak: repeated characteristics initialization replaced
an enabled orientation observer without disabling its sensor listener. Current
evidence from the older test package includes a caught 128-listener-limit error;
its camera6 stream-configuration failure is separate, with no established
causal direction. The listener ownership repair retires the previous listener
before replacement, preserves resumed/paused state, and releases the current
listener and model observers on destroy even if pause was skipped. All six new
host regressions passed, measuring listener registrations through more than 128
transitions. The next 16 related manual-control cases ran with 15 passes and one
failure: an unchanged source-wiring assertion incorrectly required initialization
to be immediately adjacent to gesture installation, ignoring the existing
trace/finally wrapper. That original failure remains preserved. After correcting
the scoped, ordering-sensitive assertion, all 120 cases passed in a fresh host
run (13 XML suites, nine execution groups), including the retained 98-case
matrix that was not run in the stopped attempt. These host results do not prove
the physical Android 128-listener cap, handset launch or capture behavior. The
listener repair is not included in accepted APK 27217 or its earlier 98-case pass.

The same one-build APK 27218 passed packaged qualification and independent
acceptance and was atomically staged without copying or rebuilding. Corrected
collector gates removed false BuildConfig class-count requirements; the five
synthetic callback bridge differences that stopped the earlier qualification
are now accounted for, including their real additional stack frames. This is
bounded lifecycle/callback and inherited-proof acceptance, not whole-application
equivalence or phone success.

The user authorized deployment and testing; the first device check stopped
at ADB unauthorized, before installation, launch, capture or device mutation.
Authorization could not then be completed while the user was unavailable.
Subsequently, an in-place install succeeded: canonical 27218 is now verified
installed with the accepted APK bytes and unchanged UID. All 85 pre-existing
files across 107 members retained their bytes, types, owners and modes; only
the external OBB directory timestamp changed during installation.

Ordinary rear-camera operation saved and finalized one camera5 JPEG
(3072x4096, 6,692,045 bytes) and one 1920x1080 HEVC/AAC video
(11.029333 seconds container duration, 657 video frames, 67,276,480 bytes).
Both outputs were independently fully decoded locally. Normal video stop,
session closure and recorder release were observed, with finite drained-state
evidence; phone originals remain preserved. These two captures do not establish
optical quality, HDR behavior or the full matrix. Subsequent same-process stress
completed 149 reopen cycles with four foreground sensor connections and zero
in sampled backgrounds. The framework then removed the task for containing too
many activities or windows; the original failed command's stderr was not retained.
A source follow-up reuses the camera for a plain launcher resume without clearing
the task's other screens or replacing an external capture intent. Secure and
payload-bearing external launches keep their separate routing. This follow-up
and its focused host regressions are not yet executed or packaged; neither
native-memory allocation ownership nor a leak-free 160-cycle run is established.
Remaining UI qualification and literal exhaustive Fn capture/metadata coverage
remain pending.

The independently accepted current canonical data/settings backup remains a
finite snapshot, not a restore or reset; no new data archive, reset or uninstall
was performed for this update. User-directed disposal of
17 obsolete rebuildable camera APKs completed, removing 1,208,349,189 apparent
bytes and freeing 1,206,894,592 net bytes. Active APKs 27217/27218 and all user
data remain preserved; no redundant binary backups were made. Irreplaceable
data, settings, media, unique source and signing keys remain preserved.

Three keys are new, with read-only absent-value fallbacks and no eager migration:
`pref_video_af_mode_key` defaults to continuous-video AF (3), matching the former
VIDEO request; `pref_af_region_policy_key` defaults to the existing policy
(`legacy`); `pref_photo_resolution_key` defaults to native automatic selection
(`native`). Video AF is global like other video preferences; AF-area policy and
photo resolution follow existing per-lens persistence when enabled. Unsupported
saved lens-specific values are retained and explicitly reported while the
current lens uses its advertised AF mode/automatic area or native output.
Changing an AF-area policy does not itself exit manual focus.

RAW recording has a process-wide start/drain lease independent of the foreground
camera client. Pause, camera failure, aborted submission and partial start use
the assigned saver's graceful end path; the backend mode is pinned to that shot,
not the subsequently selected UI mode. Preparation and queued encoder/writer
draining run off the UI/camera callback thread. Admitted frames retain their
reader until encoding and ordered writing actually finish. Audio shutdown waits
for its reader before closing the native encoder/file. Timeout or interruption
does not cancel queued work, release its buffers, or establish idle. A failed
drain remains explicitly unavailable to new RAW/encoded recording and mode
changes. No frame files are deleted as cleanup. Host lifecycle tests do not
establish native writer/driver retirement on a handset, and older installed
builds do not expose this lease; camera-client absence or Home is not a safe
upgrade-idle signal for them.

Each RAW recording reserves a new destination: an exclusive DNG/ZIP directory
or the actual `.mcraw` filename, with a suffix for same-second collisions.
Existing frames, audio and archives are never reopened as a new recording.
Unknown storage lookups fail closed rather than falling through to truncation.
Java-visible frame/encoder/audio worker failures remain latched through the
remaining queue drain and produce failed retirement, not an idle/success claim.
Native failures that the JNI interfaces do not report are not detected by this
Java ownership contract. Late RAW result callbacks cannot repopulate retired
metadata, and callback-thread teardown stays off the pause caller even if the
writer lease has already retired. Failed RAW AF/AE acquisition submissions roll
back only their pinned lease/session/builder/open owner; an unacknowledged RAW
AE precapture fails explicitly when further accepted results exceed its existing
timeout. This is not an independent no-result watchdog. Metadata already owned
by queued frames survives until the writer terminates; new callbacks cannot add
metadata after retirement begins.
MCRAW finalization retains the stopped gyro buffer and appends it on the existing
writer queue after frame/audio drain and before the footer. For Camera2
`SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME`, sensor-event timestamps share the camera
clock and use the same first-frame-relative nanosecond origin as RAW/audio.
Pre-roll gyro samples are excluded. Missing samples, a missing frame origin or
an unknown/non-realtime camera clock are explicitly reported as gyro unavailable,
not estimated or fabricated. Invalid samples and gyro write failures surface as
recording failures while the container is still closed and ownership drained.
Canonical build 27224 passed a bounded camera2 MCRAW handset check: all 28 RAW
frames decoded independently, with valid frame/footer and stereo 48 kHz audio
indices. One gyro block contained 370 finite, nonzero, strictly increasing
nonnegative samples; its count and first/last relative timestamps matched the
writer log exactly, with 15 pre-roll samples excluded and timestamp source
REALTIME. This qualifies the gyro handoff and container integration, not optical
stabilization, long-recording endurance or whole-camera behavior.
Separately, 27224 completed 24 bounded ordinary Photo/1080p-video cycles across
two phases in the same process, including finalized outputs, recorder retirement,
ultrawide/main swaps and Home release. No fatal crash or ANR was observed.
The three comparable post-warmup phase-B checkpoints showed no monotonic PSS or
native-allocation growth. This short campaign is not leak-free, optical-readiness
or whole-camera proof; measurements are not fitted across the user-interruption
gap. Original Lab/8K settings were restored before the handset returned to idle.
The native MCRAW writer duplicates the Java-owned output descriptor. A failed
initial header write closes that duplicate before propagating the constructor
failure; the borrowed Java descriptor retains its original ownership.

## Camera startup

Ordinary lens offerings exclude cameras positively advertising `DEPTH_OUTPUT`
without `BACKWARD_COMPATIBLE`, even if they list PRIVATE preview sizes. RGB+depth
and other existing auxiliaries are retained; missing capability metadata is not
reclassified as depth-only. Fresh discovery and cached rosters receive the same
runtime check, including logical members and ISZ bases. Saved discovery caches,
selected IDs and per-lens preferences are not deleted or migrated. An already
selected depth-only camera is explicitly unavailable before output/open work;
eligible lens controls remain available for normal user selection, without an
automatic lens substitution or format fallback. The targeted host suite and
combined APK acceptance above cover this repair, not handset qualification.
Advertised sizes alone do not prove HAL stream acceptance.

Ordinary lens zoom labels are recomputed from metadata on cached as well as fresh
rosters, using the same logical-camera focal match as logical member selection.
Cached set order and removal of a depth-only auxiliary do not choose the 1x lens.
If logical main metadata is unavailable, the widest valid lens is the explicitly
logged reference, not a claim that the hardware main was identified. Invalid
equivalent-focal metadata is logged and its cached zoom value retained. This
normalization changes neither camera IDs, selected physical routes nor saved
per-lens settings.

On Android 11 and later, both the post-processing pipeline and tuning-enabled
single scripts treat `PhotonCameraTuning.ini` as an optional read-only input in
canonical builds too. An absent file uses the reported built-in defaults without
trying to create a public-storage file. Readable custom values are still loaded;
present but unreadable or malformed inputs are explicitly logged as errors.
Older Android versions retain their existing tuning-file creation behavior.

Video settings refresh uses the declared text editors for HDR and SDR session
types, preserving empty/provider-default and explicit integer requests instead
of attempting to cast those controls to list preferences.

Canonical debug 27223/0.97 was installed in place with verified APK bytes and the
original signer/UID. Fresh launch and Home/resume showed rear labels
9.8x / 3x / 1x / 0.6x with unchanged cached lens strings. Main-camera RAW+JPEG and
ultrawide 15-frame PHOTO captures finalized their DNG/JPEG outputs and passed full
local decoding. Missing optional tuning reported built-in defaults without the
previous file-creation EPERM in both `GLBasePipeline` and `GLOneScript` (ESD4D)
paths. Lab FPS and bitrate edits from 51 to 50 and Main10 SDR to SDR8 persisted
without the previous settings cast exception in scoped logs. These are bounded
functional checks, not whole-camera, optical-quality or endurance qualification.

The Settings option **Keep camera app ready (best effort)** defaults OFF. Explicit
opt-in from visible Settings starts a `specialUse` foreground service with an
ongoing Low-importance notification and **Stop** action. It raises process
priority to improve the chance existing processing caches remain available; it
does not own camera/microphone hardware, sensors, views, GL resources or models.
Normal camera background closure is unchanged. Android or the user may stop it;
this is not a guarantee of process survival, faster launch or 300 ms readiness.
Extra RAM residency can affect other apps and battery use. No wake lock, timer,
network task, battery exemption, boot receiver or sticky restart is added.
Stop/OFF removes the priority lease, not existing process-wide models or caches.
Notifications must be allowed with an unblocked Low-or-higher readiness channel;
otherwise enabling fails explicitly without requesting or granting permissions.
Reopening the app or restoring settings never starts the service: after a stop
or process death, opt in again. Its string-valued session selection uses a
separate private preference file, outside per-lens settings and camera backups.
The service type describes the explicit user-requested ongoing readiness mode;
private sideload runtime acceptance is not Google Play approval.

Camera output setup/open now overlaps preview shader compilation once the actual
SurfaceTexture exists. All sharp/blur programs still initialize on the GL thread
before its first draw; preview, capture, lens, AF, stabilization and saved settings
are unchanged. Superseded opens cannot reuse a later resume's open slot. Sensors
register/unregister with the foreground lifecycle, and asynchronous sound players
are released if their resumed owner retires before publication. Closed or replaced
sessions are removed from the controller's repeating-ID lookup. No camera
keepalive, background sensor/session, foreground service or wake lock is added.

The experimental shutter-geometry cache is parked, default **false**:
matched handset measurements did not establish a launch-to-ready improvement.
`-PcameraShutterGeometryCache=true` computes circle/cookie geometry once on a
finite, context-free application worker. Drawable creation still obtains the
fully initialized geometry before returning; no required setup moves to the
first tap. Only read-only polygon/morph geometry is shared. Theme colors, density,
paints, paths, matrices, animation progress and springs remain instance-owned.
The default keeps the original synchronous, uncached geometry path.
This does not add a saved setting, camera retention or a background service.
Launch-bound handset measurements, not the removed UI subcall alone, determine
whether the overlap improves startup.
Geometry tests use Robolectric native Android graphics to compare every cubic
coordinate bit-for-bit with the uncached path at seven progress values, including
spring overshoot. They also check concurrent publication, finite worker completion
and per-instance mutable state; these are not handset optical or endurance tests.

`-PcameraStartupTiming=true` enables optional `PhotonStartup` numeric monotonic
milestones in a diagnostic build; the default is **false**. Records contain only
process-local resume IDs, fixed phase numbers and elapsed-realtime nanoseconds.
Phases 1/2/3 are resume/texture availability/all programs ready; 4/5 are output
setup begin/end, 6/7 open issued/accepted, 8 matching repeating result, 9 actual
texture acquisition, 10 sharp draw submission, 11 matching shutter prerequisites,
and 12 pause. Retirement invalidates late markers. For PHOTO, measure 10 and 11, not
activity draw time alone. Submission is not display scanout, and prerequisites
do not prove AF convergence or a successfully saved capture. Host lifecycle/GL
fixtures cannot prove hardware behavior or the absence of all memory leaks.
Diagnostic builds also emit at most eight distinct prerequisite snapshots per
resume (`guard`, `mask`, `state`, `mode`, `ns`). Mask bits 1/2/4/8/16/32 mean
builder present/not processing/not bursting/photo state PREVIEW/no video owner/no
pending Night capture. State 5 is CLOSED; mode 3 is PHOTO and 5 is VIDEO.
Phase 11 retains the conservative photo-state prerequisite and is not a
mode-independent video-recording admission signal. For ordinary VIDEO, phase 13
requires a matching preview and the exact existing `VideoStart` slot gate:
device present, no owned recording, no opening and no active lens-switch cycle.
It does not construct/prepare a recorder or prove its requested settings succeed.
Phases 14/15/16 are camera enumeration begin/session API request begin/accepted
session configured, separating application setup from configuration/result waits.
For VIDEO, measure 10 and 13. Phase 1 is immediately before the preview view's
resume, not the start of application/activity initialization. Launch-bound
measurements need an independent monotonic prelaunch checkpoint; activity launch
time and phase-relative durations overlap and must not be added.

The same default-OFF diagnostic flag enables `boot_phase=N ns=N`, at most once
per phase per process. Boot phases 1/2/3/4/5/6/7/8 mean application entry/storage
ready/eager model threads started/sensor objects ready/settings and migration
ready/gallery visibility application begin/end/application initialization ready.
Boot phases 9/10 bracket FlowNet's static native-library load and 11/12 bracket
KernelNet's. These measure the bracketed calls plus probe overhead, not model
initialization or pre-static class loading. No initialization order, model
readiness gate, native failure handling, or saved setting is changed.
Main-thread diagnostic records (`main_phase=N ns=N`) are independently bounded
to 19 once-per-process landmarks. They bracket activity layout/settings,
storage/device configuration, fragment binding/models, controller construction,
initial settings-bar construction, and the first resume's settings bar/UI/sensor/
worker initialization. In particular, main phases 17/18 bracket synchronous
sensor registration; 19 immediately precedes resume phase 1. These are
instrumentation-only calls, not reordered work or proof of which stage dominates.
View diagnostic records (`view_phase=N ns=N`) further split the measured
pre-controller interval: view creation entry/insets ready/UI constructor entry/
shutter morph ready/record drawable ready/listeners ready/mode picker ready/
mode state ready/UI controllers ready (1 through 9, once per process).
They distinguish framework bookkeeping, drawable geometry and ordinary mode
initialization without logging mode labels, resources, preferences or scene data.

The same default-OFF timing flag enables at most 64 `request` records per resume,
with fixed numeric event/reason, source resume/open generation, request revision,
accepted SDK sequence, current-request witness bits and software state. Actual
initial manual-model reset, unlock admission, build/publication/submission and
completed-result processing are observed without suppressing or merging requests.
Non-initial model resets are not assumed to be user actions. Unknown/evicted
revisions are 0, unavailable generations/sequences are -1; these never prove
ownership. Only eight weak request identities and scalar origins are retained.
Unchanged result snapshots deduplicate independently at entry and before/after
subject processing. No parameter values, scene coordinates, object hashes or
device/lens identifiers are logged. Identity replacement and source attribution
do not alone prove semantic redundancy or justify changing AF/reset behavior.

The same default-OFF timing flag adds a finite initialization-boundary trace:
at most 64 admitted boundaries and 192 extra numeric `PhotonStartup` records per
process. Events 0/1/2/3 are queued/begun/body returned/exception unwind.
IDs and parent IDs correlate application work, and `owner` is only the existing
process-local open generation, never a camera identifier. Records include
monotonic queue/wall durations, current-thread CPU milliseconds, numeric Java/
Linux thread IDs, a main-looper flag and the last globally completed boundary,
phase and thread. Global completion is not causal attribution across threads.
Fixed `PhotonInit.N` Android trace sections bracket execution, including the
original session-configuration monitor wait; they add no tracing service or
collector. Wall time versus CPU time includes scheduling/GC/probe overhead and
does not independently identify a blocking cause.

Boundary phases 101..112 cover application module initialization, the queued
open worker, enumeration callback, output setup, queued preview UI transform,
open callback, configured callback, open API, session-create API, FlowNet library
load, KernelNet library load and the existing NativeEngine library load.
No native initialization/policy call is added. Successful body return includes
handled stale/rejected callbacks: it is not camera readiness or capture success.
After the finite budget, original work continues without extra boundary records.
Existing boot/main/view/request milestones retain their independent limits.

Try-with-resources preserves the original Java throwable and cause chain through
these boundaries; no uncaught handler, replacement exception, upload or crash
reporting service is installed. A diagnostic close failure is suppressed on the
original throwable by Java rather than replacing it. Existing catches/recovery,
UI dispatch, owner guards and camera/native calls retain their behavior.
An unwind marker is not itself proof of a fatal crash; an unfinished boundary
is not proof of the failing native instruction. Android's original fatal trace
and, for native faults, the tombstone/native backtrace are still required.
The retained 27219 safe projection has split sanitized application/platform
frames, not the complete original interleaving/message/cause/thread-name record.
It identifies only that observed warm-reuse `requestLayout` thread violation.
The UI-thread guard repair and instrumentation compiled in a fresh isolated
normal Gradle/AGP+CMake build for both original ABIs. Canonical debug APK 27222
(0.97) has verified packaged timing ON, UI dispatch/owner guards and original-
throwable propagation, with consistent Java/manifest/native build definitions.
The same production/test source passed 29 selected JUnit methods with each of
`cameraStartupTiming=false` and `true` before the version-only 27222 rebuild.
Both gates reported zero failures/errors/XML skips; two diagnostic-only methods
return early with timing OFF and one disabled-gate method returns early with
timing ON. The source default remains OFF; the packaged diagnostic flag is ON.
Canonical 27222 was subsequently installed in one in-place update with verified
APK identity and unchanged UID. Before launch, all 85 checked private files
retained their bytes, types, owners and modes, and two shared outputs were exact.
The bounded handset smoke passed four plain launches, including three warm
reuses in the same process and task, with no observed AndroidRuntime fatal,
readiness/PID failure or release failure. Each Home transition closed all camera
clients and left zero canonical sensor registrations; foreground had four.
Resume-to-sharp-draw-submitted was 676.705 ms cold and 449.793..461.773 ms warm;
resume-to-shutter-prerequisites was 626.014 ms cold and 515.238..616.479 ms warm.
Activity launch timings were separately 566 ms cold and 54..62 ms warm, not
additive to those intervals. Sharp draw submission is an application GL event,
not display scanout, optical sharpness or saved-image quality. These four launches
establish only bounded preview/warm-reuse acceptance, not leak freedom, endurance,
capture/recording qualification or absence of native faults. Native failures
still require their original tombstone/backtrace.

`-PcameraInitialVideoRequestBatch=true` enables an experimental, default-OFF
initial VIDEO UI transaction. Only an already configured, ordinary current-open
preview without active focus/recording ownership is eligible. Zoom/WB/3A writes,
request builds/publications and AF CANCEL one-shots run normally. Intermediate
repeating submissions coalesce; after synchronous initialization and preserved
WB restoration return, a fresh final request is built and submitted normally.
Published but unsubmitted requests cannot borrow the previous request's accepted
provenance. PHOTO, noninitial updates and user controls remain ordinary.
No lock spans UI work or posted task extends the transaction. Exceptions clear
thread-local ownership without flushing; failed builds cannot flush partial
state, and retired device/session/builder/open owners cannot flush into a new
generation. This is a measurement candidate, not an established startup gain.

## Experimental tapped-subject autofocus (source/JVM candidate)

The global **Experimental tapped-subject autofocus** managed switch defaults to
**OFF**. Its new key is `pref_tapped_subject_focus`; following existing settings
conventions it persists string `"0"` / `"1"`, not a SharedPreferences boolean.
No preferences are reset or
migrated, and the saved AF preference is never changed for temporary tracking.
The feature requires Android 12/API31 or newer. Older supported app OS versions
retain ordinary controls and explicitly report unsupported tracking; the gate
runs before newer distortion/zoom/rotate-and-crop metadata key accesses.
App minSdk/targetSdk are unchanged.

The modular Fn overlay also offers **Subject AF** (Off, Face, Eye) and
**AF response** (Slow 400 ms, Normal 200 ms, Fast 100 ms) in ordinary Photo/Video.
Version 27225 carries these controls as a candidate; handset qualification is
still required.
The existing AF-S/AF-C chooser and manual/infinity controls remain the focus-mode
owners; there is no second AF stack. Subject buttons enable a policy only:
explicitly tap one visible face to select it. Eye mode is labelled with its
face fallback, and runtime status reports Face rather than Eye when landmarks
are unavailable. No biometric identification or automatic reacquisition occurs.
Changing target/response policy retires selection and requires another tap.

Response presets change only the minimum software AF-region update interval;
they do not control lens actuator velocity, alter the 500 ms loss deadline or
change shutter/release priority. Defaults remain tracking Off, Eye-with-face-
fallback when enabled, and 200 ms. The two additional global string preferences
are `pref_subject_focus_target` (`FACE`/`EYE`) and `pref_subject_focus_response`
(`SLOW`/`NORMAL`/`FAST`); missing keys preserve those defaults without migration.
Unsupported controls explain their route/capability or geometry restrictions.
The buttons never disable EIS/OIS or change zoom/crop to manufacture support.
The existing strict geometry/admission gates still decide whether a tap can
actually track; enabling a button is not proof of accepted or optically sharp AF.

When opted in on an admitted PHOTO/ordinary VIDEO preview, tap one unambiguous
visible face. Advertised Camera2 FULL metadata permits a plausible reported eye
landmark; missing/implausible landmarks fall back to that face. SIMPLE permits
face-only geometric continuity. Face score is face-detection confidence, not
eye confidence; public Camera2 supplies no per-eye confidence or landmark
accuracy guarantee. At selection, the nearest plausible eye is chosen. If it
later disappears while that face remains continuous, AF uses the face instead
of switching eyes. It can return to that same eye while continuity holds.

FULL continuity requires both the same reported ID and intersect-over-union
of at least 0.5. SIMPLE requires that geometric continuity without an ID claim.
Any overlapping reported face, duplicate FULL ID, loss, empty detection frame,
unqualified mapping or excessive timestamp gap stops the selected track.
There is **no automatic reacquisition**: explicitly tap again. These rules
prevent software retargeting on detectable discontinuity, not an undetectable
HAL ID reuse/person replacement. Neither IDs nor geometry are biometric
identity, and neither proves physical lens focus on a particular person.

The existing reticle marks the tap anchor, not a moving face overlay. Tapping
its visible anchor cancels; ordinary non-face tap focus remains the fallback.
Manual AF-OFF/EDOF, an existing tagged tap sequence and fixed-focus lenses are
not taken over. Manual/reset/zoom/lens/session/lifecycle/mode changes retire
selection. PHOTO temporarily uses advertised CONTINUOUS_PICTURE; ordinary
VIDEO requires and retains CONTINUOUS_VIDEO under its existing recording owner
and repeating-submission path. Automatic movement updates AF regions only,
not AE/AWB or repeated AF START/CANCEL. PHOTO's existing still lock may run;
the admitted return releases that lock and retains the continuous selection.
Prior AF mode/regions are restored only while the same builder still carries
the feature's own mode/region. An unsafe interruption stops software tracking
without writing; restoration waits for ordinary admission or a new builder.
An ordinary AUTO result can already be FOCUSED_LOCKED even without tap ownership.
Rather than breaking a lock or inventing a cancel acknowledgment, a selection
tap then explicitly asks the user to select **Auto Focus Mode: Continuous
Picture** in the existing control and tap again. Both focused and unfocused
AUTO locks remain unchanged; an owned tap sequence retains priority. Opt-in
alone is therefore insufficient for that retained AUTO-locked baseline. No
saved AF change or optical success is inferred.

Detection and request updates are explicitly gated by current session,
builder, open generation, accepted preview request identity, repeating witness
and ordinary/diagnostic admission **before builder mutation**. Delayed expiry
work carries selection/session/builder identities and cannot revive retired
work. Active, retired and pending diagnostic callback scopes cannot perform
these writes. High-speed, Lab, diagnostic, foreign/closing/not-started VIDEO
owners and non-PHOTO/VIDEO modes are unsupported. No descriptor/ARM/security
gate, native access policy, NativeEngine initialization or native source is
changed. The retained native Key.getType denial is not worked around.

Packet02 replaces packet01's unavailable public-SDK `CaptureRequest.getTargets`
call. Target membership is now source-owned: every ordinary preview/RAW/recorder
add/remove is recorded only after the actual builder call succeeds, both
repeating request builds snapshot that membership, and only the existing
submission backend's successful sequence return publishes request/session/
builder/open-generation/sequence provenance. Recording additionally requires
the current owner's exact recorder Surface plus preview, with no extra VIDEO
targets. Replacements, unrecorded builds, pending/failed submissions and retired
sessions cannot borrow an earlier witness. Lab/untracked builders are explicitly
unqualified; diagnostic/high-speed submissions never establish ordinary proof.
The unchanged precapture one-shot is not a repeating target witness. There is
no hidden API, reflection or guessed target inspection.

Mapping joins the actual renderer's SurfaceTexture timestamp to completed
metadata, including sharp viewport, quarter-turn shader rotation, mirror,
producer texture crop/flip and centered stream-aspect crop. It rejects
arbitrary transforms, changed geometry, scaled/rotated view ancestors and
unknown/mismatched metadata. Distortion OFF uses PRE_CORRECTION_ACTIVE_ARRAY;
FAST/HIGH_QUALITY use ACTIVE_ARRAY. While enabled, where NONE is advertised,
the feature temporarily requests rotate-and-crop NONE, leaving orientation to
the existing renderer; OFF restores the prior request only while still owned.
It does not treat AUTO-result NONE as equivalent to explicitly requested NONE
or assume explicit rotated requests get AUTO's framework coordinate conversion.
Both requested and reported EIS/OIS must be OFF, and requested/reported crop
must agree; request-only stabilization is insufficient. **Stabilization is
never silently disabled.** Logical/physical remapping, zoom ratio other than
1, maximum-resolution-array paths and unknown coordinate spaces are rejected.
Currently open ID, selected physical ID and session-stream physical ID must
all match. Actual device support, producer dimensions, GL presentation and
coordinate correctness remain unqualified; these conservative gates can leave
the feature unavailable on a real handset. Explicit status notices direct
the user to ordinary controls rather than inventing support.

All detection/selection is transient and local: no image reader or surface,
model dependency, cloud upload, face/ID logging or identity storage is added.
There are at most 16 faces and eight cached metadata frames. Selection requires
render/metadata receipt age at most 250 ms; region writes are limited to the
selected software cadence (5 Hz by default, at most 10 Hz with Fast).
A gap above 500 ms loses continuity, with a scoped main-looper watchdog for
missing callbacks. This is a best-effort deadline, not a realtime guarantee.

Run bounded host checks with
`PYTHONDONTWRITEBYTECODE=1 python3 tools/subject-af/run-jvm-checks.py`.
They execute the pure tracker/mapping, actual Camera2 adapter/provenance and 13 exact
controller admission/target/build/submission method bodies against explicitly synthetic typed
metadata, session/repeating carriers and a scope-only ledger fixture. That
backend is not Android, a native drain proof, real recording submission or
HAL/optical acceptance. It intentionally has no public Face constructor;
its named host-only scalar factory does not model framework construction.
The original two feature JUnit sources (11 tests) use public-getter Mockito/scalar
fixtures compatible with Android36's hidden Face constructors and mutable
Rect/Point fields. Parent reports packet02's actual Android36 compilation/resource
link and original45/new11 AGP cases passed (56 total). That result does **not**
establish the fixed-lens capability branch: mockable SDK_INT=0 returned at
the API31 gate before its characteristic reads.
Packet01's whole-controller compilation failed on the hidden target getter;
the synthetic fixture had incorrectly exposed it. Packet02 removes that fake
SDK method and uses an explicitly named host-only target snapshot for assertions.
`tools/subject-af/audit-public-sdk.py --sdk-jar PATH --output NEW_DIRECTORY`
performs a read-only `javap -public` member/constructor/key inventory and
source-guard audit. This is not whole-controller Android compilation or proof
of an old Android verifier, real target routing or physical camera behavior.
Packet03 corrects that coverage with a package-private instance read seam,
`SubjectAutoFocus.platformApiLevel()`, whose production body still returns
actual `Build.VERSION.SDK_INT`. Only configure's existing API31 guard uses
the seam; static mapping guards remain unchanged. The fixed-lens spy supplies
31 and asserts all four ordered characteristic reads occurred, with zero
builder interactions. A separate API26 case requires zero characteristic or
builder interactions. No SDK/enum final fields are changed. The read-only SDK
audit now checks the seam's real-platform default and the same guard ordering.
This is the only packet03 product delta; CaptureController, provenance, all
native/diagnostic implementations and the original45 test sources stay exact.

Packet03 adds nine `SubjectFocusControllerTest` cases constructing the actual
whole CaptureController, and four `SubjectPreviewProvenanceTest` cases executing
the actual provenance class against public-SDK Mockito references. They cover
real builder-construction target bookkeeping, accepted/failed repeating
submission, recorder replacement, stale identities/results, pre-write rejection,
manual ownership clearing, VIDEO reset and active/retired diagnostic callbacks.
The detector is an explicitly constructor-mocked collaborator in controller
tests; the manual path uses real ParamController/TouchFocus with arranged
app-owned selection state. No extracted controller bodies substitute for these
JUnit cases. App-private reflection follows existing controller fixtures; no
hidden SDK invocation, SDK constructor bodies or final SDK/enum mutation is
used. Where mockable metadata keys are null, ordered getter answers and setter
value/event traces test the source-owned call order, not distinct key identities.
Mock target/session acceptance and a resource-free real diagnostic ledger do
not prove framework target validation, a native drain or physical recording.
These 13 cases plus the added API26 case are 14 new cases, for an expected
original45/feature25 total of 70; packet03's new JUnit execution remains pending.

The original packet qualification assigned Android compilation/resource linking, the unchanged original
Inspection19 + Ownership20 + Route6 regression rerun, all 25 feature JUnit cases,
and real PHOTO/VIDEO, lifecycle, orientation/mirror/crop, moving-subject/occlusion/
multiple-person and AF-convergence acceptance to the parent. The modular controls
now have 69 focused host cases covering policy, tracker, controller, provenance,
metadata, UI and retained manual/AF behavior. Those tests are not handset or
optical acceptance; the remaining device qualification is still parent-owned.

## Foreground interval still sequences (unbuilt source work)

This later source work is separate from accepted 27225; its new controls and
tests have not been built or qualified. Sequence defaults to Off (one ordinary
capture), with explicit finite counts of 2/10/30/60/120/300 and nominal intervals
of 1/5/10/30/60/300 seconds. It admits idle rear RAW PHOTO/NIGHT at ordinary
resolution (at most 16MP and 32 frames per burst), without Quad/Binning,
ZSL or a dual session. Unsupported configurations explain their restriction;
enabling the sequence does not change exposure, focus, stabilization or route.

The existing shutter countdown precedes the sequence. Shutter then stops future
captures; pause also stops scheduling. An accepted shot retains its owner until
processing returns and every requested output reports success, not merely the
earlier UI processing-finished callback. Capture attempts follow a monotonic
start-to-start slot grid, skip overrun slots and never overlap or catch up in a
burst. Exact sensor timing is not promised. Interval outputs add a per-shot UUID
suffix; ordinary still naming is unchanged. Missing/failed output stops the
sequence explicitly.

The sequence's process lease also blocks a recreated controller from starting
another capture while the old saver retires. Late processing callbacks leave
destroyed UI alone without discarding output scanning or save/failure evidence.
The current controller receives the retirement notification so its controls can
leave the waiting state.
Interval RAW delivery is pinned to its shot saver/reader and matched against
that shot's capture-start timestamps. Out-of-order inputs wait in a bounded pool
below the reader's image limit; abort closes those held images before releasing
ownership, and a running saver's reader is closed only after actual return.
Failed input/output retires the old RAW reader and uses the existing same-route
preview restart; it does not retry the still or substitute a lens/format.
Only that recovery, with the same controller/view, route, mode and open/scheduler
generation, retains the existing manual console rather than reinitializing it.
Any intervening manual-value/control change, normal restart, lens change or
lifecycle retirement invalidates that preservation. Current manual settings are
rebound together before the recovered preview's first repeating request. A RAW
reader-close failure keeps capture blocked and reports an error instead of
claiming retirement.
Public interval admission also waits for any older ordinary RAW saver's actual
synchronous return and final shared-buffer cleanup, including ordinary Night.
An early processing-finished notification is not that barrier. Recovery state
reads, rebinding and retirement are serialized with the controller's existing
capture lock; observed manual/control changes invalidate preservation.

This reuses ordinary PHOTO/NIGHT processing and its existing manual-focus and
tripod/handheld eligibility. It does not force handheld Night on a tripod, add
cross-time star-motion registration, run in the background or encode a timelapse
video. While owned, the root consumes non-shutter touch gestures and hides
non-shutter accessibility subtrees without closing or resetting the manual
panel. The prior accessibility flags are restored on retirement.
Controller/saver lifecycle races, full UI input locking, real output
finalization and handset timing/memory/thermal behavior still require focused
host and device qualification before deployment.

Source inspection found that rejected manual still focus could leave an accepted
interval ticket and its process lease pending before burst submission. The
rejection now retires that unsent shot through the existing failure path, without
changing the saved focus or closing a reader owned by processing. A regression
in `IntervalCaptureCallbackTest` covers PHOTO/NIGHT rejection and a subsequent
sequence through the real controller entry point. This fix and regression are
unbuilt/unexecuted while the disk-cleanup build/test gate remains closed.

## Read-only Log descriptor inspection (source candidate)

The existing framework Activity dump selector accepts one additional explicit
`inspect-descriptor` action behind its unchanged DEBUG/manualPhoto, nonsecure,
current Activity/controller owner gates. It requires the actual ordinary idle
VIDEO2 device and matching session, logical/physical route 2, an actual preview
sequence, no pending producers or app continuations, and no recorder Surface.
Inspection conservatively requires the existing HDR, Lab and regular SDR
session preferences to be present strings `"0"`; absent, malformed or differently
typed values are rejected without healing or defaults. ARM retains its existing
session resolver and lifecycle behavior.

Package-private read seams let host controller tests supply API level and
preference names without mutating final Android or enum fields. Production
defaults still read the actual `Build.VERSION.SDK_INT` and resource-owned enum
names. Inspection also rejects missing, empty or aliased names before querying;
these seams do not change target SDK, hidden-API policy or descriptor validation.

One synchronous characteristics lookup for the actual current device reuses
ARM's unique returned request/session key and declared int[]/vendor/tag/fresh
native TYPE_INT32 verification. Lifecycle/quiet prerequisites are checked again
before reporting PASS. Outputs are fixed PASS/UNKNOWN/rejection records without
exception text; PASS proves descriptor checks only, not request cardinality,
an armed attempt, HAL acceptance or effective O-Log2.

The failure-localization derivative reports a fixed request/session boundary
and attempted verifier step, including lookup versus invocation and subsequent
shape checks. These codes identify where the attempt failed, not why; they do
not establish hidden-API blocking or exemption success. Discovery, getter order
and counts are unchanged. ARM retains its original qualification/error path.
Unexpected failures outside the localized verifier retain the generic UNKNOWN.

Inspection never publishes a qualification owner/scope, sets/builds a request,
creates/configures/submits a session, starts/stops a recorder, changes preferences
or invokes NativeEngine initialization/policy changes. Existing hidden-API
access may still fail explicitly at target35. This is one attempt without retry,
async work or an in-process native-call deadline; parent owns the external bound,
Android compilation/signing/install and any separately admitted read-only
execution. Source and host tests do not authorize DUMP execution or capture.

## Quick modes and More

New installations start with Photo and Video in the quick mode picker, followed
by More. More opens a native navigation/management screen without switching the
camera. Its quick bar and removal drop zone stay visible while the available
mode list scrolls. Hold and drag a mode onto the quick bar to add it, onto a
quick mode to place it before that mode, or into Available modes to remove it.
Photo and Video can be reordered but never removed. Named Add, Remove, Move
earlier and Move later buttons provide keyboard and accessibility alternatives.

Tap any listed capture mode to select it through the existing owned-admission
and controller path; removing a mode from the bar never removes its backend.
Management and selection reject recorder ownership/closing, active unlimited
capture, processing and burst locks. Customization does not stop recording or
change capture settings. Layouts are saved globally as versioned stable mode
names, not displayed indices or backend ordinals; the existing six backend
ordinals are unchanged and More is not a capture mode. Migrating an existing
installation retains its selected optional mode in the initial bar without
changing its saved capture mode. Subsequently removing the selected optional
mode leaves it active, represented by More's current-mode label. Invalid saved
layouts produce an explicit notice and a temporary layout, not a silent rewrite.

Picker motion/posts are invalidated on synchronous rebuild/restoration, and
rejected selections restore the saved mode's displayed position and shutter
description. Targeted JVM checks cover native listener wiring, drag/drop,
non-drag controls, persistence, migration and the retained picker/shutter/
ownership cases. Actual Android layout, TalkBack, gesture timing and camera
acceptance still require the parent-owned runtime trial. Listed modes are
available application requests, not promises of hardware support.

Dynamic picker rebuilds retire the old virtual accessibility delegate, clear
its focus/hover state and allocate non-reused virtual identities. Visible child
enumeration uses the actual clipped cell geometry and never advertises indices
outside the current values. Cached old nodes/events are described as unavailable
with empty bounds and no actions; stale clicks and framework-handled focus
requests cannot select a different mode at a reused display position. The
corrective JVM regression exercises the actual AndroidX helper/provider, not
just a mocked admission listener. The 27193 main-thread accessibility-prefetch
crash still requires a corrected parent-only device repeat before acceptance.

## Manual PHOTO candidate

Manual PHOTO keeps the existing exposure/ISO request generation and applies an
explicit, sensor-range-validated focus distance to still requests when preview AF
is off, including infinity (0 diopters). Auto/tap focus is not overridden.
`./gradlew :app:assembleManualPhoto` builds an in-place test candidate with package
`com.particlesdevs.photoncamera.videotest`, versionCode at least 27194, and the
existing debug signer. It includes the manual shortcuts and panel layout below;
Night and video device qualification remain separate.

On Android 11+, only `manualPhoto` makes gallery-read and SAF folder access
optional at ordinary camera startup; existing basic permission checks remain.
Other build types and legacy storage checks are unchanged. The existing saver
writes its own new JPEG/DNG media through direct file paths and scans successful
outputs, without adding a storage framework or granting access to other media.
Opening the camera does not establish that device writes or finalization work.
On the same modern `manualPhoto` path, an absent optional
`DCIM/PhotonCamera/Tuning/PhotonCameraTuning.ini` is reported explicitly and uses
the established built-in tuning defaults without creating an empty file.
Existing tuning files are still read; access and parse failures remain errors.
Other build types/APIs and GL cleanup behavior are unchanged.

Explicit manual PHOTO shots emit at most two `PhotonManualCapture` ASCII records
(at most 512 bytes each): a process-local capture ID and the first completed
frame's requested/actual AE, exposure nanoseconds, ISO, AF and focus diopters,
then sequence completion, capture error or abort. Missing/invalid values are
`UNKNOWN`; actual values never fall back to requests. No preview, Night or video
frames are logged. Sequence completion does not prove processing/save completion
or optical sharpness; finalized JPEG/DNG and device validation remain required.

## Manual parameter label shortcut

Double-tapping a supported manual parameter label restores only that parameter
through its existing Auto/reset handler. Single taps still select the dial, and
long presses and wheel gestures retain their existing handling. Fixed or
uninitialized controls do not gain Auto; disabled labels or panels cannot reset
parameters. This shortcut does not add aperture control or change PHOTO/VIDEO
availability. Real-device gesture timing and parameter isolation still require
qualification of the final candidate.

## Manual panel layout

The manual panel's arrow is anchored above bottom controls rather than the
aspect-dependent viewfinder, and moves clear of the visible palette and
overlapping lens/zoom controls. Its first click closes quick settings and opens
the manual panel. Palette dome resizing is deferred until the current layout
finishes, then requests fresh child measurement so value text is not clipped
after PHOTO/VIDEO transitions. Visible mode cells share touch/accessibility
hit geometry; empty margins and divider gaps are not mode actions. Accessibility
node bounds use content coordinates so AndroidX applies the picker scroll
exactly once when deriving screen rectangles. Device layout and transition
acceptance is required for the final candidate.

Mode input emits finite `MODE_PICKER` request/guard/result-or-commit records with
a process-local request ID. Centered/noncentered touch, supported keyboard
activation and virtual accessibility clicks enter the same owned-admission
path once. Programmatic restoration stops both scrollers and invalidates queued
selection requests, so an old 800 ms adjustment cannot undo an owned rejection.
Rejected requests retain the saved mode and current recording; there is no retry
or fallback mode. Accessibility clickable state describes an available input
handler, selected state describes the visible highlight, and an accepted action
describes processed input, not mode admission or camera support. A preference
commit does not qualify HAL routing, recording or decoded output. Matching
request/guard/result receipts plus stable UI/preferences after the old adjustment
deadline are required in a separately authorized parent-only runtime trial.
No persistent diagnostic preference or per-frame telemetry is added.

Shutter accessibility wording follows the rendered mode on initialization and
refresh: PHOTO/MOTION/NIGHT say "Take photo", while VIDEO retains its idle
"Record video" and active "Stop recording" descriptions. Queued recording
callbacks cannot overwrite another rendered mode's description while cached
capture settings catch up. Button activation, capture dispatch and recording
ownership are unchanged. These labels describe the intended action, not proof
of camera routing, a successful still capture or saved media.

## 8K output recording candidate

Video Resolution adds **7680x4320 (8K output)** without changing the existing
1080p default or removing 4K/1080p/720p. This is an output-size selection, not a
native sensor-readout claim. The separate diagnostic clip decoded as real 8K
HEVC Main with full range and actual color fields 2/3/1; its sensor input remains
unknown. That singleton recording does not qualify this ordinary preview,
audio, stabilization and recorder combination.

8K requires explicitly selected HEVC, SDR, fixed 30 fps and a regular session.
The ordinary, non-forced choice requires one HEVC Main Surface encoder to advertise the complete requested
size/rate/bitrate and an adequate Main profile level before recorder preparation.
This is encoder-side admission, not proof of the encoder MediaRecorder will
select, camera support or decoded output. A missing advertised camera size does
not cause a smaller recording; actual session creation with the existing
up-to-1080p preview is decisive. Unsupported combinations fail visibly without
changing codec, HDR, FPS, lens, audio, stabilization or preferences. 8K never
retries with MIC or a different format. Existing audio-source/channel/bitrate
fallbacks remain for other resolutions. The single HIGH CamcorderProfile query
for 8K supplies audio defaults only; its video dimensions/rate/bitrate/profile
are not used to qualify or substitute the requested video format.
After preparation and start, public recorder configuration metrics must report the same
video dimensions/rate/bitrate and audio bitrate/channel count/sample rate.
Changed or missing fields reject the attempt; these metrics detect recorder-side
argument clipping, not actual decoded dimensions or audio/sensor provenance.

Each recording snapshots its inputs and owns a fresh recorder, exclusive output
filename and session. Preparation errors propagate, stale callbacks cannot start
another attempt, and stopping closes/drains the owned camera session before
stopping/releasing its recorder. A pending session is not considered closed until
its real callback, or the real owning device-close callback; no close completion
is invented. Failed/partial outputs are retained, never deleted or scanned as
successful videos. These ownership/error-preservation changes apply to all video
resolutions; successful ordinary audio and stabilization controls remain.
Native calls and camera callback delivery are not given an in-process hard
deadline, and a cleanup failure blocks a new recording rather than reusing live
resources.

The ordinary recorder still writes an ordinary MP4 file. It has no diagnostic
5-second/64-MiB limit, proxy descriptor, memfd, native library change or forced SDR
color tags/conversion. The existing explicitly requested HDR full-range
correction remains outside the SDR 8K path. Parent review and separate real-device
4K and 8K preview-plus-record/audio finalization/decode acceptance are required
before calling this ordinary UI feature qualified.

On the current PMA110 setup, the ordinary 4K control recorded and decoded video
plus stereo AAC audio successfully. Ordinary 8K at explicitly selected 50 and
130 Mbit/s was rejected before preparation, with idle UI restored and no output
file. The selected vendor codec descriptor permits only 34,816 16x16 blocks per
frame, while 7680x4320 needs 129,600; 130 Mbit/s also exceeds its 100 Mbit/s
bitrate limit. The non-forced choice keeps that strict rejection.

The separate **7680x4320 (forced 8K50 - experimental)** resolution choice is an
explicit, default-off opt-in for one prototype configuration. Select it AND
select 50 Mbit/s separately; it never changes the saved bitrate, FPS, codec,
HDR, audio, lens or stabilization settings to make a request pass.
It requires the regular hardware `c2.qti.hevc.encoder`, Surface input,
independent dimension bounds/alignment, the advertised bitrate range and
frame-rate range, plus a Main profile level that admits the exact 8K30/50M format.
Only a rejected size combination may be overridden, not a rate-only failure.
When the full format is rejected, a copy retaining every key except width and
height must be admitted by the same codec and level. Other format failures,
missing Main/Surface support, out-of-range dimensions and 130 Mbit/s remain
errors. The finite `EXPERIMENTAL_FORCED_8K` record keeps the advertised result
`UNSUPPORTED` and identifies the resolution override; it never relabels that
descriptor as supporting 8K. No XML, native or OS policy is changed.

This still uses the unchanged ordinary MediaRecorder/session/audio/ownership
path and private output retention, not the diagnostic backend. MediaRecorder
chooses the actual encoder; the named admission candidate is not an encoder
binding. Parent-only bounded preview-plus-audio recording and independent decode,
timing, color and stability checks remain required. The prior diagnostic clip
measured about 29.77 fps over 5.27 seconds, including a 66.64 ms PTS gap; neither
it nor this source override establishes sustained exact 30 fps or native sensor
input. This prototype is not device-qualified.

## Experimental Video Lab (default OFF)

### Encoded-video lens guard follow-up

Lens pills, flip, physical cross-lens zoom, logical member/zoom changes and
queued device reopen paths reject changes while an ordinary video attempt owns
prepare, configure, recording, stop, real session close or failed cleanup.
The UI explicitly says to stop and wait; recordings are not discarded to switch.
Physical same-lens digital crop remains available. Logical zoom is conservatively
held during an owned attempt because its sensor routing cannot be inferred safely
from the ratio alone. Rejected physical zoom preserves lens, ratio, crop and focus
before dispatch, not merely after a saved camera preference has changed. A pending
lens/open cycle also prevents starting a recorder on the previous device.

The aux-button widget commits its highlight only after the controller accepts
the click for dispatch. Rejected owned-video clicks retain both the previous
highlight and saved route; a detached listener cannot advertise a new lens.
Accepted idle clicks retain the existing physical/logical dispatch, including
when the callback rebuilds the buttons. This highlight is not proof of a HAL
route change. The observed 27189 0.6x highlight discrepancy came from the widget
selecting before the controller's rejection, not evidence of an allowed
same-route digital zoom or a physical sensor change.

A bounded, in-memory rejection guard belongs to one controller/backend lifetime.
Only actual session-creation or capture-request rejection is remembered, keyed
by actual open device/output route, selected lens/member and a snapshot of
persisted settings (excluding only the camera-id preference). It contains no
decoded-success records and does not import another lens's or older backend's
qualification. A matching rejected target switch retains the current lens and
asks for changed video settings. Unknown/unadvertised requests remain unknown,
not automatically unsupported: no advertised size/FPS gate is added. Manual
Shutter on the current lens remains one explicit trial, not an automatic retry.
No saved preferences, data or media are reset. The parent owns the empirical
requested-versus-measured per-lens ledger.

HDR input lookup uses the captured actual device/output route, rejecting a
changed route rather than scanning another camera. Foreign/stale configured
callbacks cannot start a recorder; failed owned session configuration closes
and waits for its actual close before release. Cancelled configuration is not
remembered as unsupported. Errors retain partial media and unwind recording UI;
missing callbacks/cleanup failures keep ownership blocked explicitly. These are
Java/application guardrails, not a guarantee against arbitrary native HAL,
provider, kernel or firmware failures. No camera-service restart is added.

### RAW video and OPPO log feasibility (not implemented or qualified here)

The user's main-lens 8K60 RAW example is hypothetical. Confirmed encoded HEVC
8K60 SDR and 8K30 Main10 SDR do not establish RAW output, native sensor geometry,
O-Log or O-Log2. Main10 SDR is not log; HLG/PQ are not OPPO log.

Public Camera2 can request `RAW_SENSOR` ImageReader output only when that actual
route exposes RAW capability/stream sizes. Public `DngCreator.writeImage` can
preserve a RAW_SENSOR image with matched characteristics/capture result.
Those APIs establish a possible raw-frame sequence, not sustained RAW video
or any requested FPS. MediaRecorder's encoded Surface path provides no Bayer
RAW/DNG video encoder. Existing `RawVideoProcessor` is a separate DNG/ZIP/MCRAW
backend, not a Lab color mode. Its DNG path uses sixteen RAW and sixteen DNG
buffers, a native writer, first-frame parameter initialization and a fixed
10-bit DNG setting, even alongside RAW_SENSOR handling. Actual sample
precision, padding/crop, per-frame metadata and ownership need separate
qualification; its requested frame-rate tags are not measured delivery.
This follow-up does not modify, run or claim to guard/qualify that separate backend.

The smallest honest next trial is at most three RAW_SENSOR frames on one
actual advertised route/size, one held Image, with matched SENSOR_TIMESTAMP
results and unmodified calibration/black-white levels/CFA/exposure/ISO metadata.
Before admission, cap each raw plane at 16 MiB, total working memory at 32 MiB,
new retained output at 64 MiB and wall time at five seconds; reject over-budget
geometry instead of cropping/downscaling silently. Use an externally owned
deadline and stop/close the producer before releasing Images/writer resources.
This proves finite raw-frame fidelity/ownership only, not sustained RAW60.
Uncompressed 8K60 at 16-bit storage would require about 3.98 GB/s before DNG
overhead; packed 10-bit would still be about 2.49 GB/s. Actual RAW sizes and
stride, not encoded-video geometry or nominal sample tags, must drive budgets.

No public Camera2/MediaRecorder OPPO O-Log/O-Log2 selector or named integration
was found in the inspected app source. STANDARD/HLG10/HDR10 profile requests
are not such a selector, and a generic tone curve would not honestly be O-Log.
This is a current public/backend exposure blocker, not physical impossibility.
A separately authorized read-only actual-route capability/vendor-key-name/type
inventory plus authoritative semantics would be needed before a single bounded
O-Log configuration trial. No guessed vendor tag, fake RAW/log menu entry,
proprietary app transplant, native backend or OS/HAL change is included.

Video Settings includes an explicit Video Lab switch. With it OFF, all normal
recording, strict 8K and forced 8K50 admission/settings remain unchanged. With
it ON, explicitly enable HEVC, select any existing resolution (8K, 4K, 1080p,
720p), and use the separate Lab bitrate, requested FPS and color fields. Both 8K
entries mean exact 7680x4320 in Lab; the forced-50 restriction belongs only to
the original route with Lab OFF. The normal bitrate/HDR fields are hidden, not
modified, while Lab is ON. Lab FPS values are independent literal integers 1-1000,
with existing 24/30/50/60 values retained and default 30:
persisted normal Auto/24/30/60 indices are not reinterpreted or appended.
While Lab is ON in VIDEO, the ordinary topbar FPS control is a disabled LAB
indicator whose accessibility/tooltip description identifies the requested
Lab FPS and directs changes to Video Settings; the ordinary quick FPS row is
hidden. Both action dispatch paths also reject stale Lab clicks without
changing normal FPS preferences or applying a preview FPS change. Normal
controls return on Lab OFF or in PHOTO through the existing mode/Settings-return
refresh hooks. The badge also shows custom requests such as 500 or 1000.

The non-persistent complete-mode preset menu offers representative 4K/8K SDR8,
Main10-SDR, HLG10, HDR10/PQ and an 8K500 FPS probe. Selecting one atomically
enables Lab and HEVC and sets resolution, requested FPS, bitrate, color,
recorder-only HDR selection, and both regular SDR/HDR session fields to 0.
The menu discloses these changes before selection. It does not change lens,
audio, EIS/OIS, manual controls or normal FPS indices. Independent edits
resynchronize every field and show the actual preset or a custom combination;
there is no automatic preset reapplication. Common FPS requests are
24/30/50/60/90/120/240/500, plus the editable integer field. Common bitrate
requests are 50/100/130/160/200/250/300/400/500/600/800 Mbit/s, plus editable
values. These controls remain independent: presets are convenience requests,
not a support matrix or evidence that other permutations failed.

The editable integer bitrate accepts 100, 130, 160, 200 Mbit/s and beyond without
the advertised 100 Mbit/s clamp (integer conversion domain 1-2147 Mbit/s,
also subject to legal HEVC level 6.2 format limits). Exact requested dimensions,
FPS and bitrate go to MediaRecorder and fixed AE session parameters; no
CamcorderProfile video substitution, constrained-high-speed substitution,
MIC retry, resolution/codec/audio fallback or automatic lowering occurs.
Select regular session 0 in the existing SDR/HDR session field. Audio defaults
come from HIGH only; explicit audio source/channels/bitrate and lens/EIS/OIS
settings are retained. The existing ownership, output retention and
prepare/start configuration-metric checks apply to every Lab resolution.
Lab additionally checks the public recorder profile/level configuration metrics
at both boundaries; those fields are still not actual bitstream proof.

Lab requires a regular hardware HEVC Surface candidate advertising Main or
Main10 as requested, but logs independent width/height/alignment, size, FPS
range, size/rate, bitrate, selected-level and whole-format support without
rejecting advertised size/rate/bitrate/level conflicts. A standards-defined
HEVC level accommodating size, bitrate and profile is required. Full requested
FPS throughput is preferred when legal; if a probe exceeds all legal level
throughput, size/bitrate/profile admission remains mandatory and the finite
diagnostic explicitly reports `level_qualifies_requested_fps=false`. The original
requested FPS is still submitted unchanged, not clamped or replaced. This
Lab-only probe does not relax strict/forced50 or normal recording admission.
An adequate advertised level is preferred, otherwise a legal level is selected.
A successfully recorded delivered-rate difference is informational, not a
failed probe: requesting 500 and obtaining 60 can be a success. Backend
rejection is still rejection. Exact submitted/configured metrics remain checked;
decoded raw PTS measures delivery separately, without claiming every sensor
frame is fresh. A candidate is NOT a MediaRecorder encoder
binding; actual encoder and native sensor input remain UNKNOWN. No native,
codec XML, OS or camera-policy changes are included.

Color modes distinguish Main 8-bit SDR, Main10 SDR encoding with STANDARD
camera input, Main10 with HLG10 input, and Main10 with HDR10/PQ input. Main10
SDR does NOT guarantee a 10-bit camera buffer, sensor precision, or HDR.
HDR requires Android 13+, ten-bit capability and the EXACT chosen dynamic-range
profile on the actually routed camera. The default shared-preview path also
requires compatibility with STANDARD preview.
There is no HLG/PQ interchange, scan of unrelated cameras, SDR fallback or
range metadata rewrite in Lab. Surface input does not provide a public
subsampling selector: HEVC Main/Main10 request 4:2:0-class encoding, not
4:2:2/4:4:4 or a guarantee of actual output. Independently decode to verify
profile, 4:2:0, bit depth, color transfer/range, bitrate, audio and raw PTS timing.
Android exposes AVC High422/High444 profile constants and MediaRecorder can
forward a selected AVC profile, but that is not an opaque-Surface chroma
selector; the retained framework also marks those profiles unsupported in
VideoCapabilities. A separate explicitly authorized AVC profile configuration
trial could investigate an unadvertised profile without proving chroma support
from the profile constant or Surface enum. Missing profile advertisements are
not proof that the physical device cannot do it.
There is no public HEVC RExt 4:2:2/4:4:4 profile selection in this path.
This patch does not expose a fake higher-chroma control or a 4:4:2 selection,
and does not replace the backend to manufacture support.
No new per-frame camera telemetry is included; the local output analyzer is
documented below.
Requested/container FPS and recorder metrics do not prove delivered frames.

**Experimental recorder-only HDR is separately default OFF.** It requires an
explicit HLG10 or HDR10 color request; leaving it ON with SDR is an explicit
invalid-input error, not a hidden downgrade. This variation omits STANDARD
preview from both recording session outputs and request targets, retaining only
the owned recorder Surface with the exact HDR profile. The preview therefore
does not stream during recording (its last image may remain frozen); the menu
and start notice disclose this. Existing real session-close, recorder stop/release
and Surface-release ownership restore ordinary preview afterward. Missing close
callbacks or cleanup failures do not invent completion or start new preview.
No recorder-only flag affects Lab OFF/PHOTO/normal preview. The variation is one
public-API experiment, not a promise to force the HAL to accept HDR. Parent
27188 HLG10/HDR10 8K30 reached `Camera2.endConfigure` and rejected with
`Function not implemented (-38)` after exact capability/profile admission;
ignoring advertisement cannot fix that actual rejection. No automatic retry,
SDR substitute, vendor tag, native/HAL rewrite or fake HDR tagging is added.

The parent reported an accepted ordinary forced8K50 recording on 27186 with
267 decoded frames, 266 uniform ~33.322 ms PTS gaps, ~49.54 Mbit/s and stereo
AAC. That result does not qualify higher Lab rates, HDR, Main10 or native input.
Lab can reject or stall in native prepare/configure/start/stop; use the
parent-owned externally bounded watchdog and one explicit attempt at a time.
No in-process hard deadline or automatic retry is introduced. Each Lab
permutation still needs its own runtime qualification.

Short ordinary 8K SDR30 Lab recordings on 27187 also fully decoded at requested
100 and 130 Mbit/s, measuring approximately 101.66 and 132.82 Mbit/s respectively,
with 30.01 fps and no large decoded-PTS gaps. These are individual short results, not higher
FPS/HDR/chroma, endurance or native-sensor qualifications.

### Local recording analysis

Python 3.11+ and FFmpeg/ffprobe can analyze recordings entirely on the host,
without an upload, AI model or external service:

```sh
python3 tools/video-lab/analyze.py clip.mp4 --output new-report-dir \
  --target-fps 60 --fps-probe --requested-bitrate-mbps 100 \
  --expect-width 7680 --expect-height 4320 --expect-bit-depth 10 \
  --expect-chroma 4:2:0 --expect-transfer hlg --require-audio \
  --expect-audio-channels 2 --expect-audio-sample-rate 48000
```

Use the actual requested FPS and transfer (`sdr`, `hlg`, or `pq`).
With `--fps-probe`, a different delivered rate is informational and timing-gap
estimates use the median decoded cadence: requesting 500 and recording 60 can
be a successful probe. Omitting the flag retains strict requested-FPS checks.
Non-FPS format mismatches and decoder errors remain explicit failures.
The report contains decoded raw-PTS cadence/gaps, estimated missing frame
intervals, exact native decoded-frame hashes, near-repeat candidates, audio
continuity, encoded bit depth/chroma/HDR signalling and average stream bitrate.
Both native-frame hashes and comparison thumbnails retain the source timestamp
time base; close but distinct frames are not rounded to a nominal FPS grid.
It reports mismatched requests and decoder errors rather than substituting
nominal/container FPS. VBR undershooting a bitrate request alone is not evidence
of fallback. Timestamp gaps are not exact sensor-drop counts; repeated imagery
also requires a continuously moving scene to distinguish freezes from a static
view. Encoded 10-bit/HDR does not prove sensor precision or calibrated HDR.

`python3 tools/video-lab/matrix.py --output new-matrix-dir` creates the initial
4K/8K x 24/30/50/60 fps x four color requests x 50/100/130/160/200 Mbit/s
x 4:2:0/4:2:2/4:4:4 grid. Every row starts untested; the unimplemented higher-
chroma backend rows are identified separately, not classified as device failures.
This is a finite starting grid, not a claim that every possible bitrate/FPS or
every combination has already been recorded.

## Autofocus responsiveness candidate

The existing Advanced > Auto Focus Mode setting is unchanged: Continuous Picture
(default) continuously adjusts still-camera focus; Continuous Video favors smooth
video adjustment; Auto performs a triggered single sweep and holds until another
acquisition. Auto acquires on preview entry, return from manual focus, reset, and
after a still capture; tap focus retains its tagged cancel/start protocol.
Preview completions no longer retrigger Auto. AF START/CANCEL are discrete
one-shots, and steady preview requests use IDLE, including after a failed/skipped
one-shot. Manual AF_OFF does not trigger autofocus.

These are Camera2 behavior modes, not a phase-detection/contrast-detection switch.
The device HAL chooses the underlying algorithm; breathing does not identify it.
This correction does not establish optical sharpness, speed, or hunt-free focus;
those require device testing. See the [Android 3A modes reference](https://source.android.com/docs/core/camera/camera3_3Amodes).

## Night registration candidate

Night is a shared main-app capture pipeline, available through
**Photo → Fn → Capture → Night**; it does not require the historical
`com.particlesdevs.photoncamera.nighttest` app. The `manualPhoto` build type uses
the same main source with the temporary `.videotest` package suffix, not a
separate Night implementation.

Eligible rear handheld Night bursts (ordinary RAW_SENSOR, multiple frames,
automatic ISO/shutter, QuadBayer/binning off, no tripod) snapshot one retained-area
budget and associate actual exposure metadata with that shot's RAW timestamps.
Manual focus includes infinity; PHOTO and AF behavior remain unchanged.
Geometric support and residual admission commit together, followed by one
CFA-safe selected-aspect RAW crop shared by DNG and rendered outputs. Rejected
frames do not inflate contributor/noise counts. If all alters reject, the result
is explicitly single-frame with the selected-aspect reference crop.

The persisted **Night minimum retained area (%)** defaults to 75 (domain 1..100);
it is an image-area budget, not confidence or sharpness. The 16MP/32-frame bounds
are not runtime deadlines. Production-shader/native procedural checks and
limitations are documented in [the alignment checks](tools/alignment-bench/README.md).
Handheld detail, motion/ghosting, within-exposure blur, cropped HEIC/UHDR,
latency/memory/thermal behavior and finalized on-device DNG/JPEG require physical
acceptance. This candidate is not yet device-qualified.
The retained 27181 handset observation used the legacy/ineligible path and
produced no NightStack report; it does not qualify handheld Night stacking.

[![GPLv3 license](https://img.shields.io/badge/License-GPLv3-blue.svg)](./LICENSE)
## Links

[![Telegram - ENG](https://img.shields.io/badge/Telegram-ENG-blue)](https://t.me/PhotonCameraEN)
[![Telegram - RU](https://img.shields.io/badge/Telegram-RU-blue)](https://t.me/PhotonCamera)

[<img height="80px" src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png" alt="Get it on Google Play">](https://play.google.com/store/apps/details?id=com.particlesdevs.photoncamera)
[<img height="80" src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png" alt="Get it at IzzyOnDroid">](https://apt.izzysoft.de/packages/com.particlesdevs.photoncamera)

## Screenshots

<p align="center">
<img src="https://i.imgur.com/na2Tvx6.png" alt="PhotonCamera">
</p>

## Release signing

`app/build.gradle` signs release builds with the properties file named by the
`PHOTON_SIGNING_PROPERTIES` environment variable, defaulting to
`/mnt/development/keys/photoncamera/signing.properties` (keys `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). The key store layout is described in
`/mnt/development/keys/README.md`. If the file is absent, the build falls back to
the in-repo `key/PcamLeak.jks`, so upstream and CI builds still work. Both
produce the same signer (cert SHA-256 `255cb09e…3ff3956`).

## Libraries used by Photon Camera

* [Glide](https://github.com/bumptech/glide)
* [SSIV](https://github.com/davemorrissey/subsampling-scale-image-view)
* [GSON](https://github.com/google/gson)
* [MaterialComponents](https://github.com/material-components/material-components-android)
* [CircleImageView](https://github.com/hdodenhof/CircleImageView)
* [HorizontalPicker](https://github.com/blazsolar/HorizontalPicker)

## License

    PhotonCamera
    Copyright (C) 2020-2022  Eszdman

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
