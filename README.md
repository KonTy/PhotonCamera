# PhotonCamera

Android Camera that uses Enhanced Image Processing

Current qualification scope is rear cameras only; front-camera work is excluded.

**Current OPPO route result (2026-11-23):** release27355 forward-updates27354
in place at SHA256
`552196c3341feea6931aa842855f7c83c7bef948ad36cc43473f19ed9a1bca02`, retaining
UID10194, the original signer/first-install/data identity and LocalTransport
restore set1. The retained27354 ANR trace proved a real lock cycle: main held the
controller lock while waiting for `MainRenderer`, while GLThread held
`MainRenderer` while waiting for that controller lock. The source now delivers
the first-frame event outside the renderer monitor, guards listener
generation/identity, and retires an ordinary Camera2 handler with `quitSafely()`
without a join waiter.

Live guarded3/5 acceptance now passes: saved RAW Video cold-launched and resumed
camera5 in the same PID without recording; Photo5 cold entry rendered nonzero
producer output; the exact5→3 return completed; a symmetric3→5→3 cycle also
completed; and Photo5 Home→foreground returned HOT in the same PID with camera5
reopened. On camera5, the scene-only OFF crop was mean4.1734/255 and Torch ON
was mean146.7155, so the earlier all-dark result represented an unlit route, not
a proven GL or torch failure. Camera3 ON returned mean51.1366 and OFF
mean4.9476. No new ANR occurred; the last retained ANR stayed at the old27354
preinstall failure. The lit9.8x frames remain only a textured field, not an
identifiable target; physical target positioning is unavailable remotely, so
scene-detail acceptance stays blocked rather than being inferred. A timed
installed27355 Photo5 Home→resume check kept the16:9 preview at563×316 after
0.503s,2.402s and10.786s, versus1,334×750 before Home. Current source now fixes
the reproduced cause: a transient portrait binding overwrote a retained
landscape layout owner. Focused plus full debug/release matrices pass1,427
cases with16configured skips. The narrow
`-PcameraUnsignedVerification=true` opt-in also packages one unsigned
debug-verification APK with unchanged counter/release metadata; it is host-only,
contains both ABIs and is not an install candidate. Installed27355 lacks this
fix and therefore remains viewport-failed. Current saved-mode recall now also
rejects the known guarded OPPO0/2/4 routes in both the UI and controller before
it can reserve a journal ticket, mutate preferences or request a rebind. The
focused provider-route/refusal/recall gate passes10/10 in debug and release;
the explicitly admitted normal release build then produced one combined
same-signer27356 candidate containing both follow-ups. Its SHA256 is
`bb0f0a1492f518177f75e2f5dd97312c07966f14f86deb820c58bfda6bc06fe2`, its
certificate SHA256 matches the installed
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, and its
packaged `classes.dex` exactly matches the current R8 output whose mapping
covers the viewport owner check and both saved-route guard entry points. The
candidate is not installed. All camera2/4/logical0 routes, firmware and
recording remained untouched. Photon was force-stopped with0
clients, all cameras closed, thermal0 and OLED OFF. This closes bounded3/5
switching/torch/Photo lifecycle, not installed viewport preservation,
identifiable9.8x detail, camera2/4, moving Super Steady/HFR or8K qualification.
Evidence:
`docs/evidence/camera-return-lock-27355.json`.

Post-build source hardening makes27356 stale for the broader P0 candidate:
screen-off duplicate `START` delivery is now idempotent after foreground
promotion (15/15 focused host cases), and Super Steady caller labels, PTS-only
fixtures and locally derived hashes can no longer become genuine physical
producer proof (10/10 focused capability/planner/pipeline cases). The latter
now requires opaque Camera2/recorder-aligned evidence constructed only after
the owned source and timing alignment pass. No signed replacement APK had been
built.
Real moving walk/run/hike quality and8K physical production remain unverified.
The retained-landscape mode-toggle regression then passed1/1 through the
actual `CameraUIViewImpl` constructor and inflated layout path. The maintained
unsigned-verification edge produced host-only27357 at
`app/build/outputs/apk/debug/PhotonCamera-0.9727357-debug-unsigned-verification.apk`,
81,481,975bytes, SHA256
`091f1523e988987ebc63b3fbc5a98e713ba132cbbf493c2fe4ac147a2e7e541e`. It has no
signature entries, apksigner rejects it, ZIP alignment and both ABI sets pass
with9 arm64 and8 armv7 native members, and `version.properties` stayed27357.
It is verification output only: no signed replacement, install or device receipt
was produced.

**Camera image-integration rule (2026-11-23):** a camera source change is not
complete merely because it passes host tests, exists in an unsigned APK, or
was installed/validated as a data app. Completion requires one canonical
signed release for the same package to be bound into the final bootable image,
then verified in that image's product/system partition after boot with the
exact version, digest, signer and source/build identity. No parallel Photon app,
alternate package, or data-app overlay may stand in for that receipt. Release
27355 (`com.particlesdevs.photoncamera`, version27355, SHA256
`552196c3341feea6931aa842855f7c83c7bef948ad36cc43473f19ed9a1bca02`, signer
SHA256`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`) is a
verified data-app update, not an image-integration receipt. The viewport
and saved-mode route-guard follow-ups had a signed27356 release candidate,
but later screen-off and Super Steady source hardening made that candidate
source-stale. Current-source27357 exists only as the unsigned debug-verification
edge above. No signed replacement, install, boot-image or post-boot receipt
exists.

**0.6x to1x containment forward candidate2026-11-22:** release27331 fixes the
OPPO crash sequence observed in installed27330. The1x route maps to physical
camera2, whose vendor `libOplusPDCore.so/camPDInit` path SIGSEGVed four times;
Photon then hit a separate `ConcurrentModificationException` while Panorama read
mutable Gyro history. The source now rejects that exact camera2 route before
CameraManager open, redirects a persisted unsafe cold start to camera3/0.6x,
publishes immutable Gyro orientation snapshots and rejects lens changes/stale
callbacks during Panorama ownership. The full debug/release matrices each pass
1,401 cases (16configured skips), and the focused selector passes71/71 in both
variants. Release
`app/build/outputs/apk/release/PhotonCamera-0.9727331-release.apk` has SHA256
`87d2a856dcde3e04257bef618b09f4397b8f6487f00d5fb0d71d2547c33cf9f8`, the original
v2 signer, both ABIs and17 unchanged native members. It was installed in place
after a verified276-entry/492,954,538-byte backup of both Photon data roots
(`88fa1ced70bda9f3da286524eea541ea55ce24df9a4f38e3032205eb927539ba`), retaining
UID10194, first-install time and data identity. A real cold launch used camera3
and0.6x; all three1x taps were refused before provider open, with PID/camera3
retained and zero camera2 connect, vendor crash or Photon fatal/CME. Bounded
Panorama start/guide/stop also completed on camera3 without media publication or
crash. Photon was retired with0 clients and OLED asleep. This is containment,
not a camera2 vendor/PDAF repair or moving-scene Super Steady qualification.
Evidence: `docs/evidence/camera-lens-switch-27331.json`.

Follow-up release27332 completes the route inventory: logical camera0's rear
physical IDs are3/2/4/5 and its advertised main lens matches physical camera2
exactly. The other rear optical routes are camera3/0.593x, camera4/2.963x and
camera5/9.810x; camera1 is front and camera6 is depth-only. There is therefore no
genuine safe rear1x route outside camera2. Plain logical0 and all camera2 aliases
are blocked, while3/4/5 aliases remain independent. Live27332 held stable camera3
and camera5 previews, rejected1x pre-open, and restored camera3 with zero camera0/
2 connects or provider/app crashes. A1x camera now requires vendor/PDAF repair;
no digital crop is mislabeled as1x. Evidence:
`docs/evidence/alternative-1x-route-27332.json`.

**First-frame black-preview watchdog2026-11-22:** production27335 adds a4s
owned-preview deadline after session configure, disarmed by the first
`TotalCaptureResult` or actually rendered SurfaceTexture timestamp. A timeout,
provider disconnect or configure failure on the exact camera2/logical0 route
latches that route and enqueues one camera3 reopen—never a2/0 retry—while showing
an explicit fallback toast. Diagnostic build mode is false in the production
APK. Full debug/release matrices pass1,411 cases with16configured skips;
107 focused recovery cases pass in both variants. A safe live test used camera3
as the source and simulated the failed camera2 timeout: the same PID reopened
camera3 in0.426s, selected0.6x, restored a visible preview, and generated no
camera2 connect/provider crash. Release27335 SHA256 is
`59e1615c7973f736562e664b9033e6c06d7441592bfb7f61b893ea3b7f56bfc9`; it is
installed and has been normally relaunched to a visible camera3 preview with no
diagnostic extra. Photon was then force-stopped with no clients and OLED asleep.
Evidence: `docs/evidence/preview-watchdog-27335.json`.

**Shared-media output integrated candidate2026-11-22:** `:app:assembleRelease`
produced original-signer dual-ABI release27328 at
`app/build/outputs/apk/release/PhotonCamera-0.9727328-release.apk`, SHA256
`e2d783f46e75ffd05db808c4ead71fc24861ea937cc6b4c5e22ac6950aae8dae`. The maintained
Panorama JPEG+JSON path and the Timelapse/Hyperlapse movie encoder now use one
cache-backed temporary ownership path, then reserve and copy the final file via
SimpleStorage's exclusive DCIM descriptor instead of raw NIO beside the final
path. This removes the known Android/FUSE output hazard without changing mode,
capture, save, scan or publication ownership. The focused debug and release
selectors each pass19 cases with zero failures/errors, and the full debug/release
matrices each pass1,394 cases (16configured skips). The
in-place update retained package `com.particlesdevs.photoncamera`, original
signer, UID10194 and first-install/data identity. A real camera3/0.6x
two-frame Timelapse published `TIMELAPSE_20261122_010110.mp4` plus JSON:
1920×1080 HEVC,2 frames at30fps,0.066667s,35,963bytes, SHA256
`0caf3a4324f08c5f66bd87596a986b0bc62982ee3a73134a03983578c2e4160a`; manifest
SHA256
`6044df3b5e1f358d9646eca7dd774c6851b1ba35429398c9213a1b67aa577298`.
The decoder consumed both frames without error. Photon was then force-stopped
and the OLED is OFF. The next normal build counter is27329.

**Super Steady aligned live candidate2026-11-22:** `:app:assembleRelease`
produced original-signer dual-ABI release27330 at
`app/build/outputs/apk/release/PhotonCamera-0.9727330-release.apk`, SHA256
`3a308a0e130e784780ce4d19c0c4ba3d3e11043d6278a0f4007a4702d473fbb5`, size
72,918,137bytes. The stable `camera-super-steady` Video identity now compares
MediaRecorder presentation times with the owned Camera2 sensor sequence and
admits only a bounded exact contiguous suffix: at most4 startup frames per
stream,5 trailing frames,20% of the nominal period in relative skew and at least
2 aligned frames. Unaligned prefixes/edges are discarded without fabrication;
the exact source timing, sequence, rolling-shutter evidence and gyro/flow
ownership remain intact. The zero-length MediaCodec EOS marker is no longer
treated as an encoded frame. The full debug and release JVM matrices each
pass1,396 cases with16configured skips. The APK has one valid v2 original
signer,17 native members, both ABIs and valid ZIP/zipalign, and was installed
in place retaining UID10194, the original signer, data directory and
first-install time.

A real3-second camera5/9.8x4K30 capture produced80 source pictures and76 active
plus5 draining Camera2 callbacks with the same bounded67ms startup gap. The
pipeline selected video index2 and camera timing index1, processed75 consecutive
source frames and published
`SUPER_STEADY_20261122_014843_b7277cd6-3727-4ed5-acec-4d91eaabedc0.mp4`
plus its per-frame JSON. The1920×1080 HEVC/AAC output contains75 pictures and
117 AAC frames over2.504122/2.496s, SHA256
`c55799375ac19765c31ff5a8c91c7b3dee24ef17143390a5d784588a522ac96e`; the
manifest has75 admitted and74 stabilized frames, SHA256
`f308b0b9e45f3d6efbdbdd5566676d7039435dc41cf35b13f8f5a00a417fa4c9`. Both source
and stabilized output decode without error, while the original4K source remains
retained. 8K is not claimed. This closes the bounded producer/admission/output
path on camera5 only; real moving walk/run/hike quality remains unqualified, and
camera3 has not been rerun after removing its historical exact-route denial.
The next normal build counter is27331. See
`docs/evidence/super-steady-aligned-camera5-27330.json`.

**Panorama integrated candidate2026-11-21:** `:app:assembleRelease` produced
original-signer dual-ABI release27321 at
`app/build/outputs/apk/release/PhotonCamera-0.9727321-release.apk`, SHA256
`3091cadfa637255b16e56b48fee6aa5a976a5453749dac21f74bd54df54c5416`.
The certificate SHA256 is
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`; ZIP,
APK v2 signing, alignment and both-ABI packaging pass. The APK contains17
native members, including the arm64 OpenCV `libphotonPanorama.so` implementation
and the armv7 explicit unsupported stub, plus the exact OpenCV4.14.0 Apache2
license. Panorama owns a2-16-frame,25-35% guided sweep with cached single JPEG
stills, locked AE/AWB/focus/lens, circular yaw guidance, EXIF+GPano output and a
JSON manifest; RAW/HEIC preferences are forced per shot without being mutated.
The complete debug and release JVM matrices each pass1,332 cases (16configured
skips), and the package is Library/off-device evidence only. No device read,
APK install or camera/media mutation occurred; installed27303 remains
unchanged. The next normal build counter is27322. Physical stitch quality,
full-resolution peak memory/thermal behavior and GPano viewer compatibility
remain runtime gates.

**Vendor-provider containment result 2026-11-19:** original-signer dual-ABI
release27303 is installed in place (SHA256
`5c74737aab3fd8e5a14617b9f13253ed4c7d97f4de4e3db4d8d1a0c93a10d028`,
certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`).
The app now bounds a provider failure to one RAW-less recovery, configures only
the TextureView for recovered preview, and targets the JPEG/YUV ImageReader for
one recovery still instead of reopening a RAW/PDAF surface. Recovery session
parameters and preview/still requests now force `CONTROL_AF_MODE_OFF`, clear AF
regions/triggers and disable face/tap/subject focus policy. The focused
lifecycle, session-parameter and request-target regressions pass. The current
post-containment debug and release JVM matrices each pass1,186 cases
(16configured skips, zero failures/errors), including the later tap/subject
RAW-less and external-capture regressions.

Current source ahead of installed27303 keeps an exhausted RAW-less provider
failure process-local to the exact camera route: lifecycle resume cannot reopen
that route, while another rear lens remains selectable and starts with its
normal RAW policy. This is not a persisted camera exclusion; a process/ROM
restart clears it. The guard therefore prevents repeated same-process provider
crashes without changing the user's saved camera selection.

**Off-device integrated candidate2026-11-20:** `:app:assembleRelease` produced
original-signer dual-ABI release27305 at
`app/build/outputs/apk/release/PhotonCamera-0.9727305-release.apk`, SHA256
`0543621f133c83029a840b71504afb296070fb9b02f6e892533646a66a4cfa23`.
Certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`,
ZIP validation, package identity and all15 arm64/armv7 native members pass.
This packages the process-local route latch and maintained external-capture
contract plus exact ncnn, glslang and Halide license assets without changing
the handset; installed27303 remains unchanged. The normal build counter now
reads27306 for the next package.

**Capture-mode integrated candidate2026-11-20:** `:app:assembleRelease`
produced original-signer dual-ABI release27314 at
`app/build/outputs/apk/release/PhotonCamera-0.9727314-release.apk`, SHA256
`c81ac3f081354eb341560252f2b91abc80223a639fbb59f8b22c8a0553cda1e2`.
Certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`,
APK v2 signing, ZIP validation and all15 arm64/armv7 native members pass.
This packages the current timelapse/Night provenance, hyperlapse source-to-render,
screen-off lease, stable-ID saved-mode/mode-manager UI, CHS target provenance and
Night grouped-stack source boundary with the maintained containment source.
The timelapse encoder now requires every expected output PTS exactly once,
forwards a zero-length MediaMuxer EOS sample at the exclusive
`frameCount/outputFps` end, and promotes success only after `MediaMuxer.stop()`
succeeds. It also requires a key frame first, writes only to a uniquely owned
temporary output and publishes without replacement. The scoped release
capture/mode matrix passes331 cases
with zero failures/errors/skips, and the complete debug and release JVM matrices
each pass1,312 cases with16 configured skips and zero failures/errors. It is
host/source evidence only: no APK was installed and installed27303 remains
unchanged. The next normal build counter is27315.

Device proof is **failed at the external provider boundary, not passed**. At
23:58:29 the initial session crashed `vendor.camera-provider` in
`libOplusPDCore.so`/`camPDInit`; the one-surface RAW-less retry
also applied AF_OFF in its session parameters/request path but crashed the same
PDAF finalization path at23:58:33. No fallback photo could be submitted. Exact
local evidence is under `files/camera2-af-off-27303/` in this session state; the
app was returned Home with27303 installed and all prior app data/grants
retained. This closes the app containment work but not the vendor/ROM camera
qualification.

**Normal-reboot discriminator 2026-11-20:** after proving no camera/audio
client or writer, the OPPO was rebooted exactly once and reached
`boot_completed=1`. Photon27303 retained UID10194, the original
`firstInstallTime`/data directory and identical installed SHA256. The stock
`org.lineageos.aperture/.CameraLauncher` then connected camera0 and crashed the
vendor provider in the same `libOplusPDCore.so`/`camPDInit` PDAF path. No
Photon launch was made in that branch. This rules out an app-only stream/AF
trigger and moves repair to the OS/vendor Camera Provider, OCE/PD tuning and
`libPDParamParser.so` installation state.

**Safe alternate-lens qualification2026-11-20:** Photon27303 started directly on
persisted rear ultra-wide camera3/0.593x, bypassing the broken main-camera2
route. Camera3 remained the sole active client for the30-second Video preview
and after switching to Photo; one8-frame RAW/HDRX burst completed and saved
`IMG_20261120_100244.jpg` to DCIM/Camera. The file is5,305,940bytes,4096×3072
RGB JPEG, and hash
`af5dbd9f0f3ec68902f176759ca4e46ca626b848a202f63fa546a6071b2dfe1e`.
Camera-server/provider stayed alive, with one connect/disconnect and no PDAF
SIGSEGV on this route. Pre-test preferences were restored byte-for-byte, the
Photon client retired to Home and the OLED was put to sleep. This qualifies
only camera3's bounded preview/capture path, not main-camera2 or the vendor
provider globally.

**External image-capture contract source fix2026-11-20:** source now owns the
result of `ACTION_IMAGE_CAPTURE` / secure image capture through the real
Splash→CameraActivity→CameraFragment save callback. A completed still is copied
to `EXTRA_OUTPUT` and returned with `RESULT_OK`; without an output URI the
activity returns a bounded thumbnail in `data`; a failed still returns
`RESULT_CANCELED` once. RAW+still ordering waits for JPEG/HEIC rather than
finishing on DNG. Capture-for-result now prepares a private cache workspace
before the saver runs, suppresses DNG companions, skips gallery/media-scan
publication and deletes that workspace after delivery, write failure or
Activity destruction. Seventeen saver, controller and real-entry host cases pass
under debug and release with synthetic local fixtures. This is source-only;
the admitted27300 and installed27303 bytes were not changed or redeployed.

**Coordinated execution update 2026-11-19:** dirty canonical `dev` source was
built as both-ABI27291, installed in place with the original signer and UID10194,
and exercised through the real app. The APK
`e5c9738df8ba0e91addb7939065d22afc77d75b5e3414c056b5ea7d7e6536b57` has all15
historical native-library hashes, 1,132 JVM cases and the maintained host/native
controls pass. Fresh admission covered cold Photo/Video persistence, main and
all three rear still lenses, Small/Wide AF policy plus preview mapping, a real
manual-focus/Auto reset, 15/50Mbit/s HEVC/AAC controls and a1.04GB
MediaCinemaRAW recording. The RAW file decoded all187 frames/6.214s,51 PCM
chunks/2,581 gyro samples with every index/footer intact. Exact current
test-video cleanup removed3 preserved outputs/1,152,996,712bytes; independent
post-cleanup readback retains487 records unchanged except those removals and
leaves132 unproven videos untouched. See `docs/CAMERA_BACKLOG.md` and
`docs/CAMERA_HANDOFF.md` for remaining physical, HFR, actuator, provenance,
APV/native-input and charging gates.

**Host continuation 2026-11-19:** item18 no longer substitutes a stale
recording-start `CaptureResult` when MCRAW per-frame metadata is unavailable;
the writer now records an empty timestamp and an explicit
`recording_parameters` source. Item21 now pins the selected NDK, all13
project archives and both OpenMP runtimes in CMake. The integrated27292 APK is
Library-only and not installed: SHA256
`4fa55d65932c225ae4bd9236d516d328c212bd5f77b6b3568712eae65e2652cb`, original
signer, both ABIs, all15 native hashes equal to deployed27291,1,132 JVM cases
passing. OPPO retained exclusive ADB; no handset action occurred for27292.

**Face/Astro continuation 2026-11-19:** local-only Camera2 `AUTO_FACE` and
`AUTO_EYE` subject controls are integrated, with sole-face admission,
transient500ms tracking and no biometric identity/enrollment/persistence.
An OFF-by-default Night Astro tripod policy uses a sensor/focal-length-bounded
500-rule exposure ceiling, retaining normal Night behavior when disabled.
Installed27293 proves normal MCRAW metadata187/187 exact; Home retirement is
186 exact plus one explicitly parameter-sourced final frame, not a universal
pass. Two MCRAW outputs were preserved then receipt-cleaned, leaving487
records. The new27294 intermediate passes1,143 JVM cases, but live face and
star-field qualification remains pending because the handset is keyguard-locked.

**APV/HDR/HFR provenance continuation 2026-11-19:** APV startup images now
queue behind bounded encoder initialization instead of receiving the sole
`notReady` drop, and exact metadata waits no longer loop on Robolectric's
paused monotonic clock. FLAC polls an AudioRecord boot-time anchor before its
first PCM read; failed/unretired audio explicitly disqualifies sample-zero
mapping. Normal HDR now uses only the opened camera's characteristics and
requires the exact requested HLG/PQ profile, while constrained HFR refuses a
repeating burst without owned recorder-target/request provenance. Original-signer
dual-ABI27295 was installed in place on the OPPO and retained in the Library:
SHA256
`ca1e6b8a7b888a62ca9934274131cfabe31532de9fa3206d53e6de916ff27a2a`,
all15 native members match installed27293,1,153 JVM cases pass (16skips)
and87 video-host cases pass. UID10194, the original certificate and grants
remain unchanged, with no active camera client after delivery. The handset
remains keyguard-locked, so these
source fixes do not close physical APV sync, face/sky, actuator or genuine-HFR
acceptance.

**APV retirement continuation 2026-11-19:** sample-zero mapping now additionally
requires at least one PCM frame in the completed file, and APV Home/end
retirement keeps exact `CaptureResult` admission open only for already-admitted
frame timestamps through each bounded deadline; unmatched admitted tails are
canceled rather than encoded from fallback metadata or promoted to a failure
after valid frames. Fresh dual-ABI27296 is original-signer and Library-only:
SHA256
`13fe31233529f2f1f9681b4602ddf53e11ae9052421614fe89160330c9f241d7`,
1,155 JVM cases and87 video-host cases pass. No ADB or handset action followed
the user-away handoff; installed27295 remains current.

**RAW retry recovery 2026-11-19:** a fully retired RAW recording no longer
leaves its terminal failure state attached to the reusable processor; a
subsequent clean DNG/MCRAW/APV start resets only the per-recording failure
after proving the prior executors/retirement state are gone. Fresh dual-ABI27297
is original-signer and Library-only, SHA256
`a6261e15b40825434f9d8b82efef8092df540352b4072943a5f9d20b37c67bd0`.
All1,156 JVM cases and87 video-host cases pass. No ADB/device action followed;
installed27295 remains current.

**Release regression continuation 2026-11-19:** the release R8 harness now
preserves circularbar manual-model and knob-item API names plus the tested
touch-state member at the library/test boundary; the optional-tuning test no
longer assumes that every
variant is debug. Full debug and release suites both pass1,156 JVM cases
(16skips) and87 video-host cases pass. Corrected original-signer release27299
is Library-only, SHA256
`4fe661e5f3ab0a60550b73ae846fde431017638b017e17de8c1c7e66b7dc8f99`.
It remains minified/non-debuggable/`jniDebuggable=false`; all15 JNI entry
symbol sets match debug27297 and no ADB/install/device access occurred.
Release27298 remains retained evidence, not the current corrected build.

**APV clock-poll resilience 2026-11-19:** a post-write `AudioTimestamp`
`IllegalStateException`/`IllegalArgumentException` now records an unavailable
hardware clock poll without failing or truncating the FLAC PCM already written.
Integrated original-signer release27300 is Library-only, SHA256
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`.
Debug and release each pass1,157 JVM cases (16skips),87 video-host cases pass,
and all15 JNI/JNI_OnLoad symbol sets plus camera intent/package/ABI identity
remain unchanged. Releases27298/27299 are retained evidence; no ADB/install or
media access occurred.

**OPPO OS admission 2026-11-19:**27300 is reconciled as the single canonical
`OppoPhotonCamera` presigned unprivileged product APK. The OS output matches
SHA256
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`
and certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`;
`OppoPhotonCameraDefaults` selects it in lighthouse source. Four preferred
launch/capture intents and the complete default-app checks pass. 27298 remains
only supersession evidence; there is no duplicate APK. This is source/admission
acceptance, not booted runtime, install, role/default-camera execution or
personal-media qualification.

**Bitrate and HDR-range provenance hardening 2026-11-19:** item28's local analyzer rejects
nonpositive, out-of-recorder-range, non-finite, boolean or string
requested-bitrate metadata at both report creation and retained-report
inspection. Valid numeric requests are bounded to the recorder's1-2147Mbit/s
integer domain; unknown bitrate remains explicitly unknown. A
measured/requested ratio is emitted only for a valid request and is always
marked `UNQUALIFIED_BY_PAYLOAD_DIAGNOSTIC`.
Item30 analysis can now require exact `limited`/`full` color-range metadata
(`tv`/`pc` from ffprobe) independently of HLG/PQ and BT.2020 checks. All90
video-host cases pass. PhotonCamera27300 and its admitted OS source are
untouched because this is host evidence tooling only; no Gradle/APK rebuild or
device/media access occurred.

**Astro exposure-bound continuation 2026-11-19:** item11 now clamps the
normal tripod ramp start to the same sensor-bounded trail limit as the end
exposure, including sub-millisecond sensor maxima. Focused debug/release and
the complete Gradle matrices pass1,158 JVM cases (16skips); the90 host cases
also pass. No APK was assembled:27300 remains the unchanged admitted OS
handoff. Physical sky/tripod/trail/thermal qualification is still pending.

**HFR terminal-sequence continuation 2026-11-19:** item27 constrained
high-speed callbacks now bind terminal completion/abort to the exact sequence
ID returned by `setRepeatingBurst`, not merely the internal session. A terminal
callback racing ahead of the return is queued and dispatched only after the
matching ID is known; foreign IDs are rejected. Full debug and release suites
each pass1,160 JVM cases (16skips), and90 host cases pass. No APK was assembled;
27300 remains byte-identical and OS-admitted.

**Tap-focus stale-region continuation 2026-11-19:** item4's tag-less
fallback now accepts an AF/AE result only when a returned metering rectangle
overlaps the owned tap, rather than treating any present region as current.
Exact tags remain primary; no-region taps retain their previous behavior.
Full debug and release matrices each pass1,162 JVM cases (16skips), and all90
host cases pass.27300 remains unchanged; moving near/far tracking and
authenticated PDAF use remain pending.

**Preview-session ownership continuation 2026-11-19:** partial and terminal
results from a superseded ordinary preview session can no longer overwrite
global preview metadata or notify the UI. An exact owned recording session can
still finish its cadence drain after preview ownership moves, preserving
retirement evidence without publishing stale preview state. Full debug and
release matrices each pass1,164 JVM cases (16skips), and90 host cases pass.
No APK was assembled;27300 remains byte-identical.

**Resource and APV-evidence continuation 2026-11-19:** item15 now treats30%
battery as the ordinary recording reserve exactly like endurance mode. Item17's
APV transfer gate requires a coherent CLOCK_BOOTTIME sidecar: exact video/audio
identity, typed boot-time/shared-clock fields, positive PCM/clock metadata,
monotonic first/last hardware anchors within retained PCM, and consistent
sample-zero or unqualified false values. Incomplete sidecars fail before
transfer. All50 recorder-host tests and all91 video-host tests pass.
27300, Android/JNI/manifest and OS admission bytes remain untouched.

**MCRAW metadata-inspector continuation 2026-11-19:** item18's host inspector
now validates classification consistency on every frame: `capture_result`
requires matched metadata and identical metadata/frame timestamp;
`recording_parameters` requires unmatched metadata and an empty metadata
timestamp; absent classification is counted separately. The synthetic host
roundtrip is now inspected in exact mode. An optimized no-device run passes
192 format roundtrips,264 Java-geometry cases,9/9 packing modes and2/2 exact
metadata frames with indexes/footer/audio/gyro intact. Real Home final-frame
metadata remains partial.

**Native provenance verifier continuation 2026-11-19:** item21 now checks the
exact multiset of13 repository-archive and2 ABI-OpenMP hashes declared through
`require_native_file`, not merely text appearing anywhere in CMake. All10
native-input provenance tests pass, including ncnn/Halide header snapshots and
source/APK notice hashes.

**Upstream native identity continuation2026-11-20:** all25 retained
non-generated ncnn public headers in each ABI are byte-identical to upstream
`ed9466b4281b97fd36bbfbfd0801b0c3368f2a35`; that ncnn revision pins glslang
`780b6a209132dc74e99458f62ebe5fa7e57c41cf`. Four installed ncnn export/enum/
platform headers are generated. The retained Halide runtime and buffer headers
are byte-identical to v21.0.0 target
`b629c80de18f1534ec71fddd8b567aa7027a0876`. Exact ncnn/glslang/Halide license
files are hash-bound in
`docs/evidence/camera-20261119-native-provenance.json` and packaged as exact
APK assets. Complete producer CMake caches, the AOT alignment-generator recipe
and per-object notice attribution remain partial. The ncnn/glslang match binds
the public source header snapshot, not the origin of every compiled object or
a reproducible producer recipe.

**User-directed finish/stop2026-11-16:** prioritize closing the extreme-mode
tests, including current endurance analysis, restoration, preservation and safe
receipt-proven phone-video cleanup, then stop. The wider backlog and HDD cleanup
are paused. The user plans to add HDD capacity separately; do not bypass storage
reserves or claim a handset limit from a host-space stop.
The later08:46 instruction authorizes continued low-disk host-side progress for
the next4-6hours while the user is away; no new captures, deployment, HDD cleanup
or safety-limit changes. A practical30-60minute clean-output qualification is
sufficient for the tested conditions; running until the phone fails is not
required. The existing run has not demonstrated a thermal plateau: battery
37.9->39.0C over its final15minutes, with no thermal warnings.

**Later22:56 overnight instruction:** continue useful validation for another6-8
hours, including the next short, low-disk host tests after current-test closure.
Builds/compilation wait for the user's additional HDD; no new captures, HDD
cleanup or reserve changes. Host557-560 adds real analyzer-to-bitrate CLI and
failure-receipt regressions. A reproduced host-only evidence bug accepted
fractional/bool packet fields and truncated fractional decoded PTS; the bitrate
diagnostic now rejects these rather than silently converting them.
All86 video-host tests pass;43829 packet/frame joins from fifteen hash-bound
retained reports reproduce every preceding bitrate/window result exactly.
No app, active analyzer/recorder/operator or handset state changed.

**Final overnight closure2026-11-17:** guarded568 removes exactly one preserved
endurance test video/70403107036bytes from the phone. Independent569 verifies
all482 retained record hashes unchanged,132 unproven videos untouched and
Home/camera/audio idle. The current preservation baseline is
`camera-endurance569-post-cleanup-preservation.json`; host media/evidence remain.
Follow-on570 completes fifteen retained HDR8K30 controls through the canonical
bitrate CLI with fresh media hashes and every packet/frame PTS checked.
Seven50M controls yield49.775474-50.156813Mbit/s; eight200M controls yield
179.412826-180.471533Mbit/s. All three original timing failures remain failures.
These are retained-evidence checks, not new recordings or an encoder-policy fix.
The bounded52-minute endurance goal and available short host checks are closed;
remaining capture/build/physical/provenance gates stay open. No useful further
admitted test was identified; do not pad the overnight window with repeat work.

**Current8K status:** installed27290 retains all four sustained normal-Fn
ultra-wide/9.8x HLG/PQ8K50 recordings427:13576 decoded frames, zero estimated
missing intervals and zero reliable owned recorder-buffer losses. Normal
settings/Home idle were restored. Preservation428 independently checked
all1093 records, all1089 preceding paths/media and the four fresh captures.
Installed27283 also conservatively excludes all rear recorder-only8K60 HDR
at50Mbit/s because every retained clip exceeds the encoded timing budget.
This is a negative safety decision, not recovered startup graph proof or exact
sensor-drop counting. Full431 passes120 classes/1126 cases, zero failures/errors
and16 skips;67 maintained operator cases pass. Guarded delivery432 completed
with original signer/UID/grants,15 native equalities and all1093 records
independently verified before/after. Baseline432 confirms Home/camera/audio idle;
the exact consumed APK was removed after hash/no-reader checks. Actual433
completed the seven remaining sustained8K30 HDR Fn cells:14311 decoded frames,
zero estimated missing intervals and zero reliable owned-buffer losses over
68-69seconds each, with continuous audio. Independent435 verified exact startup
graphs/hashes and whole-row failed-rate exclusions. Together with main HLG405,
all eight rear8K30 HDR cells have bounded sustained delivery passes.
Normal settings/Home idle were restored; preservation434 independently verified
all1100 records, all1093 preceding paths/media and seven fresh capture hashes.
Serial436-439 completed seven sustained8K60 SDR recordings and preserved1107
records. Independent441 verified27507 frames and exact shared-preview startup
graphs. Six routes meet the sustained timing screen: main/ultra/9.8x SDR8 and
SDR10. Main SDR8 has one estimated missing interval in66seconds; the other
five have zero.3x SDR10 has32 estimated missing intervals in66seconds despite
an average-rate pass and zero reported owned-buffer losses. Installed27284
therefore hides that exact direct HEVC50M8K60 SDR10 choice, retaining3x50 and
other routes. Full442 passes120 classes/1127 cases, zero failures/errors and
16 skips; corrected443 operator tests pass68 cases. Guarded delivery443 completed
with original signer/UID/grants,15 native equalities and all1107 records
independently verified before/after. Baseline443 confirms Home/camera/audio idle;
the consumed APK was removed after exact hash/no-reader checks. Actual444
completed four sustained rear8K50 SDR10 Fn recordings and restoration.
Independent447 verifies13188 frames: ultra/9.8x meet the timing screen (two/zero
estimated intervals in66seconds); main/3x fail with16/26 estimated intervals
despite average-rate success and zero reported owned-buffer losses.
The complete3x row confirms60 absent. Installed27285 hides the exact main/3x
SDR10 HEVC50M8K50 choices. Full449 passes1128 cases;69 operator cases pass.
Guarded delivery450 completed with original signer/UID/grants,15 native
equalities and1111 independently verified records before/after. Baseline450
confirms Home/camera/audio idle and exact consumed-APK removal.
Preservation445 retained its original equality failure: one old diagnostic-log
path disappeared, consistent with existing ten-day log retention. Independent446
verified its exact surviving content, every preceding photo/video and all four
new hashes; no media was lost or restored/deleted by the operator.
Serial452-455 completed/restored eight sustained Fn recordings; independent458
verifies21079 frames and exact shared-preview startup/media hashes.
All four SDR10 rear8K30 cells pass with zero estimated intervals or reliable
owned-buffer losses, and main/3x failed-rate rows are verified.
SDR8 rear8K50 ultra/9.8x pass (one/zero estimated intervals/66seconds);
main/3x fail with19/24 estimated intervals despite average-rate success and
zero reported owned-buffer losses. Preservation455 checked1119 records,
every preceding path/media and four fresh hashes.
Installed27286 extends the exact main/3x50 exclusion to SDR8. Full457 passes
1129 cases;71 operator cases pass. Guarded delivery459 completed with original
signer/UID/grants,15 native equalities and1119 records verified before/after.
Baseline459 confirms Home/camera/audio idle and exact consumed-APK removal.
Serial460-461 completed four sustained SDR8 rear8K30 Fn checks and restoration.
Independent462 verifies7889 frames, zero estimated missing intervals or reliable
owned-buffer losses, exact shared-preview startup hashes and whole main/3x
failed-rate rows. Preservation461 verified1123 records, all1119 preceding
paths/media and four new hashes. Serial465-466 completed the three normal-Fn
SDR8 rear8K60 routes at the200Mbit/s endpoint and restoration.
Independent467 verifies11802 decoded frames: main one estimated interval/66sec,
ultra/9.8x zero, all zero reliable owned losses. Independent packet bitrate is
179.570-180.233Mbit/s, not exact200M or proof of a forced fallback.
Hash-proven recording-time samples show thermal status0, battery26.0-28.8C
and process PSS603586-644762KiB; not hours-long endurance or leak acceptance.
Preservation466 verified1126 records, all1123 preceding paths/media and three
new hashes. Serial468-469 completed/restored three SDR10 rear8K60 normal-Fn
200M endpoint captures; independent470 verifies11797 frames, main one estimated
interval/66sec, ultra/9.8x zero and all zero reliable owned losses.
Preservation469 verified1129 records/all1126 preceding paths/media/three fresh
hashes. The3x cell did not record: the operator selected60fps before switching
away from the old50M bitrate, where that choice is correctly hidden. The
corrected operator selects the candidate bitrate before its dependent Fn rate;
75 operator cases pass475. The later3x-only retry484 recorded3913 frames over
66.061seconds,59.218fps, but fails the sustained timing screen with20 estimated
missing intervals. Its one reliable owned-buffer loss is a different measure.
Independent486 verifies the exact shared-preview/request graph, media hash and
180.186Mbit/s packet output. Preservation485 checks483 records, all482 prior
paths/media and the new capture hash; normal settings/Home idle were restored.
Installed27287 excludes that exact3x SDR10/8K60/200M choice. Targeted487 passes
63 Fn cases; full488 passes120 classes/1130 cases, zero failures/errors,16 skips.
Guarded490 verifies original signer/UID/grants,15 native equalities and all483
records before/after; baseline491 confirms Home/camera/audio idle and exact
consumed-APK removal. Actual492 confirms the complete FPS row excludes60fps,
but its3x SDR10/8K30/200M control also fails:1948 decoded frames/66.052seconds,
27 estimated missing intervals and13 reliable owned-buffer losses. Independent494
verifies exact shared-preview/startup/request/media hashes and180.055Mbit/s
output; callback gaps are not exact sensor-loss counts. Preservation493 checks
all484 records, all483 preceding paths/media and the new capture hash, with
normal settings/Home camera/audio idle. Installed27288 additionally excludes
that exact30fps failure, leaving other lenses/bitrates unchanged.
Full496 passes1130 Java cases, zero failures/errors,16 skips; corrected497b
passes80 host operator cases, including dependency-safe Fn entry through1080p.
Guarded498 checks original signer/UID/grants,15 native equalities and all484
records before/after. Actual502 verifies installed30/60 absence, retained50,
100M30/60 choices and200M absence while30 is selected, without recording.
Original499 stopped before recording because1080p30 correctly disables200M;
its normal restoration/preservation500 succeeded. The corrected operator enters
measured1080p50 before200M, with80 host cases passing501b/504.
Independent503 verifies all484 records unchanged, normal settings/Home idle;
baseline504 confirms installed hash and consumed-APK removal. This is UI policy
qualification, not a50fps recording pass. Serial505-507 completed all four rear
SDR10/8K60/15M minimum-bitrate sustained checks:15742 decoded frames,
66.022-66.105second spans and zero reliable owned-buffer losses. Main/ultra/9.8x
have zero estimated missing intervals;3x has two in66seconds and meets the stated
timing budget. Exact shared-preview graphs, requests and media hashes are checked.
Independent packet output is15.373/14.983/20.246/15.036Mbit/s respectively:
3x does not demonstrate exact15M conformance despite its timing pass.
Recording samples show thermal status0,battery22.6-28.7C and PSS588960-644433KiB.
Independent508 checks all16 hashed current-HAL sections: CPU34.7-45.7C,
GPU32.1-43.4C and skin24.26-29.75C; stale cached temperatures are excluded.
Normal settings/Home camera/audio idle were restored; preservation506 verifies
488 records, all484 preceding paths/media and four fresh capture hashes.
Host508 passes80 operator cases and rechecks the four real SDR reports after
adding explicit recorder-only HDR/transfer checks to the maintained reconciler.
Historical HDR50M failed-rate observations are now scoped to that actual bitrate,
not extrapolated to200M. Actual509-511 passes main HLG8K30/200M through normal
Fn:2043 decoded frames/68.135644seconds/29.969629fps, zero estimated intervals
and reliable owned losses, exact recorder-only graph/HLG tags/request/media hashes.
Independent packet output180.065441Mbit/s is not exact200M conformance.
Thermal0,battery24.2-24.5C and PSS571291-582026KiB are retained; normal settings/
Home camera/audio idle restored. Preservation510 verifies489 records, all488
prior paths/media and the new capture hash. Actual512-514 completes the other
seven rear HLG/PQ8K30/200M cells:14313 fully decoded frames and exact
recorder-only/transfer/startup/request/media proofs. Four pass timing with zero
estimated intervals/owned losses: ultra HLG,9.8x HLG,main PQ,9.8x PQ.
Three fail the stated loss budget:3x HLG13 estimated intervals/12 owned losses
in68.060seconds,ultra PQ3/0 in69.140seconds,3x PQ12/11 in69.097seconds.
Together with main HLG511, five of eight HDR200M routes pass; decode/average
rate alone does not accept the other three. Packet output179.413-180.472Mbit/s
is not exact200M conformance. Thermal0,battery23.1-25.7C and
PSS558184-599208KiB are retained; normal settings/Home camera/audio idle restored.
Preservation513 verifies496 records/all489 preceding paths/media/seven new hashes.
Installed27289 hides exactly those three direct recorder-only HDR30/200M choices;
other bitrates/lenses/colors/graphs are unchanged. Corrected516b passes64 Fn
cases; full517 passes120 classes/1131 cases, zero failures/errors,16 skips.
Guarded518 checks original signer/UID/grants,15 native equalities and all496
records before/after. Original519 verifies3x HLG200M absence but stops on the
next case because HDR Lab must be reset before selecting SDR8. Normal restoration/
independent496-record preservation succeeded, with no recording or lost media.
Corrected522 verifies all three actual Fn bitrate exclusions and retained ultra
HLG/main PQ controls at8K30 without recording. Independent523 verifies all496
preceding paths/media unchanged and no new capture; normal settings/Home
camera/audio idle restored. Baseline524 confirms installed hash/original signer,
natural process retirement and exact consumed-APK removal.
User-authorized phone cleanup476-472 completed647 receipt-proven test-video
removals/98534076040bytes after whole-data/host-copy verification. Independent472
reconciles all482 remaining records, precisely1129 minus those647 removals,
every retained hash unchanged;132 unproven videos remain untouched.
Original471's empty Android CLI-response failure and inspected476 recovery
are retained. Fresh525 removed fourteen later receipt-proven test videos/
15856303047bytes after full baseline, off-device copy/hash and natural process
retirement checks. Independent526 verifies exactly496 minus those14 removals,
all482 remaining record hashes unchanged and all132 unproven videos untouched.
Failure evidence remains preserved off-device. That cleanup's baseline is
`camera-hdr542-preservation.json`, superseded by569 below. Serial527-529 completes the three normal-Fn
rear SDR8/8K60/15M checks:11808 decoded frames over66.038-66.110seconds,
main one estimated missing interval, ultra/9.8x zero, all zero reliable owned
losses. Exact shared-preview graphs, requests and media hashes are checked;
packet output14.998-15.016Mbit/s. Thermal status0, battery23.3-27.3C and
PSS584717-647508KiB are retained. Independent current-HAL529 checks all12
hashed thermal samples: CPU35.1-44.6C, GPU32.5-41.8C, skin24.70-28.83C;
all statuses0, cached temperatures excluded. Normal settings/Home camera/audio
idle restored;528 verifies485 records, all482 preceding paths/media and three
new hashes. Those three videos were later removed in541. Actual530-532
completes all eight rear HLG/PQ8K30/15M endpoints:
16290 decoded frames and exact recorder-only/signalling/startup/request/media
proofs. Seven pass timing with zero estimated intervals/owned losses;3x PQ
fails with three estimated intervals/68.130844seconds despite zero owned losses.
3x HLG/PQ packet output27.616/24.620Mbit/s does not conform to15M; other cells
yield14.950-15.029M. All32 samples retain thermal0,battery24.1-26.0C,
PSS551694-591300KiB; current-HAL CPU33.3-38.4C,GPU31.4-36.0C,all statuses0.
Normal settings/Home idle restored;531 verifies494 records/all485 prior paths/
media/eight new hashes plus the new-day diagnostic log. Installed27290 hides
only the exact
direct3x PQ8K30/15M recorder-only failure; red533 reproduces its missing gate,
targeted534 passes64 Fn cases, full535 passes1131 Java cases and assembles27290.
Guarded536 verifies original signer/UID/grants,15 native equalities and494
records before/after installation. Actual537 verifies the new15M exclusion,
previous200M exclusions and retained controls through real Fn rows, no capture.
Original538 retains its path-equality failure: one old diagnostic log expired,
consistent with existing ten-day retention. Independent539 verifies its surviving
off-device content and all previous non-log shared objects unchanged; no user
media was lost. Baseline540 confirms installed hash, Home idle, natural process
retirement and exact consumed-APK removal. Fresh541 removes only the eleven
receipt-proven videos/1599640584bytes;542 verifies all482 remaining record
hashes unchanged and132 unproven videos untouched. Failure media stays off-device.
Serial544 recorded one continuous main SDR10/8K60/200M cell with a3600second
cap,20second resource sampling and original safety/double-copy reserve stops.
Host543 passes79 recorder/analysis and80 operator cases. This USB-powered run
stopped at the host transfer/preservation reserve after the3120second observation,
about52minutes, with65% battery,39.0C and Android thermal status0; phone storage
still had376.8GB free. This is not a measured handset limit or unplugged battery
life. The70.4GB recording is transferred. Independent552 verifies all186742
decoded-frame PTS against packets:3126.4215seconds first-to-last,59.72995fps,
nine estimated missing intervals (0.17272/minute) and zero reported reliable
owned-buffer losses.555 verifies continuous48kHz stereo AAC across3126.464seconds,
with zero timestamp gaps/overlaps.556 finds no late-run PTS-cadence deterioration:
all52 full-minute windows measure59.699-59.733fps. These are partial checks;
native verification567 now checks every frame hash/PTS with zero exact adjacent
repeats and no decoder errors; independent continuous565 reconciles the complete
media/resources/startup/audio evidence. The nearly static scene makes thumbnail
near-repeat counts unsuitable for proving moving-scene freeze immunity.
Original544 exited1 only at strict preservation-path equality: the older
Nov6 diagnostic log disappeared, consistent with existing ten-day retention.
Independent563 verifies its surviving873335byte content/hash, all previous media
unchanged and all other preceding paths retained; it does not claim full path
equality. Preservation/readback covers483 records before cleanup. Exact568
removes only the preserved endurance test video/70403107036bytes; independent569
verifies all482 retained record hashes unchanged and132 unproven videos
untouched, with Home/camera/audio idle. No host evidence was deleted.
Do not confuse the recorder's
3673.977second operation, including transfer/hash work, with video duration or
claim a thermal plateau. This is a bounded52-minute pass, not unlimited endurance.
Charging investigation477 found a live kernel overtime notification (`0x200`)
and disabled charging despite24% battery and the75% controller allowing charge.
Local OEM source maps this to its independent charging-timeout vote. After the
user physically reconnected USB, charging status2 and a rising charge counter
verified recovery; this is not a permanent OS fix. A separate source-only
charging-driver investigation confirmed the limit/timer interaction but has not
established a safe permanent repair; no settings, timer or firmware changed.
Battery reached31%,CHARGING,21.7C, clearing the original30% recording gate.
The bounded481 wait expired before additional32% headroom and never started
the app. Actual484-486 completed the missing3x SDR10/8K60/200M trial and
preservation; recording/decode success does not override its timing failure.
The whole backlog is not complete.
The [feature register](docs/CAMERA_BACKLOG.md) now tracks33 features/gates and
keeps implementation, integration, actual testing and deployment separate.
Opt-in continuous-endurance observation is integrated into the maintained host
recorder/operator and now has the bounded52-minute phone pass above. It stops normally
at safety/storage reserves or an explicit duration cap; neither a cap nor
mocked retirement proves maximum handset recording time.
Bitrate and physical gates are not complete.
Physical quality and remaining bitrate/reliability gates are unfinished;
whole8K qualification is not complete.

**User-requested UI changes:** preview-paused8K modes get a dialog with
"Don't show again"; modes with excessive frame loss must be hidden from normal
choices, allowing at most two dropped frames per minute. This supersedes prior
advisory-only policy. The warning and initial exclusions are installed in27280.
The warning also covers an actually started recorder-only8K recording entered
through settings or an already selected mode, using the owned recording input
rather than mutable preferences. It does not appear for rejected or stopped
recordings, and an already open warning is not stacked. Actual405/415 qualified
the recording-start warning, persistent suppression and settings reset on27281.
Initial normal-Fn exclusions now hide exact firmware/direct HEVC50M failures:
3x8K60 SDR8 and main recorder-only8K50/60 HLG/PQ. Both advertised and measured
admission paths respect the exclusions. Other combinations remain unqualified
for sustained loss; they are not new no-drop guarantees. Current
mode availability is not a new no-drop guarantee.

**Testing priority update (2026-11-14): extremes first.** The user accepts
provisional lower-mode compatibility assumptions to move forward, with untested
combinations recorded for manual or later checks rather than counted as passes.
Finish active recording/restoration/preservation safely; preserve actual failures,
and prioritize extreme routes over additional exhaustive lower-mode sweeps.
The user subsequently prioritized4K30/60 and removed the remaining4K50
normal-Fn sweep from active testing. Keep those twelve cells deferred/untested,
not removed from mode availability or counted as passes. All twelve4K25 Fn
recordings passed383; independent preservation384 is running. No further
cinematic25/50 sweep is planned; mixed4K60 HDR cadence failures remain explicit.
Preservation384 is now complete:1066 records, all1054 prior paths/media and
twelve new4K25 hashes verified. The revised60-cell normal-Fn scope is complete;
twelve4K50 Fn checks remain explicitly deferred, not passed. Extreme8K50 HLG/PQ
recorder-only testing385 finished on all four rear lenses: main HLG/PQ failed
the exact50fps requirement (47.38/47.82fps); six other cells passed short
rate/output checks.3x HLG/PQ have one/four estimated missing intervals; none
of these short clips establishes the two-losses/minute sustained requirement.
Whole-data preservation389 completed:1074 records and all previous media
verified. Eight sustained8K60 HDR trials393 used60second recording requests
and finished; preservation395 retained them
(1082 records); startup log eviction prevented graph-proof checks before
decode, so their original host results remain incomplete, not eight camera
failures. Local-only reanalysis398 completed all eight clips (30126 frames):
all exceed the sustained encoded timing screen and five fail requested60fps.
Original missing startup graph proof remains unavailable; no new HDR60
normal-UI admission follows.
Guarded installation402 completed with original signer, UID/grants and15 native
equalities; all1082 user-data records were independently checked before/after.
The consumed host APK was removed after confirming no reader. Home foreground
was confirmed from actual Android resumed-activity fields; a missing
`topResumedActivity=` field was not an app failure. Baseline404 references the
completed installation and preservation395. Actual405 checks main8K30 HLG
through Fn, the warning and the complete failed-rate option row, then requests
a sustained recording. It completed:2039 decoded frames at29.932fps, zero
estimated missing intervals and zero owned recorder-buffer losses over68seconds.
Preservation411 checked1083 records and all preceding media. No new HDR50/60
normal-UI admission has been made.
Actual405 has already confirmed the main HDR50/60 choices are absent across
the complete Fn rate row, and recording/decode/restoration completed.
The first retained8K60 main HLG clip fully decoded398 at
58.693fps, failing the60fps requirement. It also exceeds the sustained timing
budget (67 estimated missing intervals); the separate reliable owned-buffer
count is11, not67 exact sensor losses. Its existing UI exclusion remains.
Source408 passes120 classes/1123 cases and assembles27281 with a Video
settings switch to re-enable the warning without clearing app data. This
guarded delivery412 completed against preservation411, with original signer,
UID/grants,15 native equalities and1083 records checked before/after.
The maintained UI-only trial now checks suppression across a confirmed cold
background-process restart and the settings reset without recording; it never
force-stops an unretired process. It also scans main PQ and3x SDR exclusions.
Actual415 passed: suppression survived a confirmed new process, the Video
settings reset restored an unchecked warning, main HLG/PQ50/60 choices were
absent, and3x SDR860 was absent while50 remained. Original suppression and
normal settings/Home idle were restored; no recording was made. The first414
operator attempt tried switching SDR while HDR-only input was still selected;
that legitimate admission rejection is retained, not a camera failure.
All64 operator regressions pass415. Preservation416 independently checked1083
records, all preceding paths/media and Home camera/audio idle, with no new captures.
Actual418 completed six sustained non-main8K50 HLG/PQ trials against that baseline;
known main50 failures were not replayed. Future probes target only the validated idle
app PID for restart. The consumed27281 APK is removed.
All six418 cells pass rate/decode (20314 frames), but3x HLG loses10 reliable owned
recorder buffers over68seconds and3x PQ exceeds the encoded timing screen at
2.647 estimated intervals/minute. Ultra/9.8x HLG/PQ pass the sustained timing
screen with zero owned-buffer losses. Preservation421 independently checked1089
records, all1083 prior paths/media and six fresh hashes. Source423 admits only
those four exact direct HEVC50M recorder-only HDR50 routes and hides both3x
HDR50 choices. Candidate bitrate is checked before mutation, not the old saved
bitrate; the new regression caught and corrected that coupled admission bug.
Full424 passes120 classes/1125 cases, zero failures/errors,16 skips and
assembles27282. Guarded delivery426 completed with original signer, UID/grants,
15 native equalities and1089 independently verified records before/after.
The consumed27282 APK was removed after hash/no-reader checks. Actual427 now
owns four sustained ultra/9.8x HLG/PQ8K50 normal-Fn trials. Their result and
independent preservation are pending; no blanket physical/no-drop claim follows.
These are new qualification trials, not already verified normal UI modes.

**Earlier slow-motion investigation (superseded by the current8K priority).**
Try720p240 AVC constrained-high-speed capture with explicitly silent30fps
playback first, then1080p240 only if that works, then exact480/520 at both
sizes only if both240fps gates work. These are not the completed, failed
regular-session HEVC240/560 probes. Installed27272 integrates default-off
real-app slow-motion presets and passes1104 Java cases. Its four initial
720p240 trials do not qualify: main/3x fail with camera errors; ultra-wide/
9.8x decode160 frames each but deliver only1.875/1.891fps slowed playback,
not the requested30fps. Actual CHS configuration and recorder start are not
physical240fps proof. Four EIS/OIS-off controls also fail; both original
settings were restored and all947 data records independently verified.
Installed27273 additionally carries those choices in CHS configuration
parameters and passes1106 Java cases. Delivery305 verified all947 data
records before/after installation. Controls307 all failed, but actual logs
show EIS off only on main; per-lens settings re-enabled it on the other three.
All951 records are independently preserved309. Corrected controls310 now
journal, disable and restore EIS on each selected lens and require actual
configuration-time EIS/OIS-off proof. Main and ultra-wide310 still fail;
the batch stopped at a host restoration error before the remaining two.
That Home-to-camera restoration error is corrected; exact-state recovery and
independent preservation313 verified953 records, with prior media/preferences
unchanged. Remaining3x/9.8x controls314 also fail with actual EIS/OIS0/0:
3x reports camera error4;9.8x decodes160 frames at1.890955fps slowed playback.
Preservation316 independently verifies955 records, every preceding path/media,
fresh output hashes and unchanged prior preferences. All four genuine
unstabilized controls therefore fail the current Camera2 route, not a proof of
hardware incapability. Higher-rate gates remain unsatisfied.
The requested alternative-path investigation is active. Previous4K60/8K forcing
bypassed advertised admission checks but still used Camera2. Standalone Camera1
probe317 failed because Android had no Application context, before camera access.
Canonical-app instrumentation318 successfully opened/released rear Camera1
ID0 using UID10194: it exposes up to60fps and no720p/1080p/2160p high-speed
CamcorderProfiles or returned vendor HFR controls. It captured no frames and
changed no saved settings; metadata is not high-speed capture qualification.
Actual322 then accepted/read back ordinary720p30 public parameters but rejected
all three240fps requests (FPS range, scalar frame rate and both), restoring the
original parameters after each. This is an actual Camera1 configuration failure
before recording, not a measured240fps recording or proof of hardware limits.
Verification323 independently rechecked all955 records. Cleanup324 retired the
empty temporary instrumentation package and exact consumed binaries, reclaiming
78,665,163 bytes without removing user data. The next canonical alternative is
an explicit encoder-only AVC240 CHS session, without a live-preview stream.
Full335 passes1110 Java cases, zero failures/errors and16 skips;44 maintained
operator and65 recording/decoder integration cases pass. The coupled correction
moves the SDR recorder-only preview-pause notice out of the former HDR-only guard.
Corrected27276 is installed with original signer/UID/grants,15 native equalities
and955 records independently verified before/after. Actual rear720p240
encoder-only trials341 completed: main/3x report camera error4; ultra-wide
and9.8x decode160 frames at1.875180/1.890955fps slowed playback, with156 gaps
each. All four prove one owned encoder output and EIS/OIS0/0, but none qualifies
genuine240fps. Independent342 verifies959 records, every preceding path/media,
four fresh hashes and restored settings/Home camera/audio idle.
The next default-off alternative uses regular-session encoder-only AVC240
in the same backend. Source/full345 passes1114 Java cases and47 operator
regressions; both-ABI347 assembles27277. Guarded delivery348 installed27277
with original signer/UID/grants,15 native equalities and959 records independently
verified before/after. Rear720p240 regular-session trials352 completed: every
lens reports camera error4 and about16.66ms sensor frame durations, not240fps.
Each retained partial fully decodes11 frames at6.819-6.832fps slowed playback.
Normal settings/Home idle are restored; independent whole-data preservation354
verifies963 records, every prior path/media and all four new hashes. Original
child receipts retain a stale CHS scope label; actual
REGULAR graph markers establish the tested route. The corrected scope regression
passes48 operator cases. No240fps gate passed. Cleanup353 retired the exact consumed APK
after confirming no reader, freeing71,036,928 observed host bytes without touching
source or user data. Camera2 is not a Camera1/NDK provider bypass.
The lower25/50 color grid resumes after reconciliation of the failed slow-motion
alternatives:30/72 previous strict decode/rate passes remain retained (24 at720p
and six at1080p25). The exact six remaining1080p25 HLG/PQ cells now pass360,
with normal settings/Home idle restored:36/72 total actual passes.
Independent preservation361 verifies970 records and every preceding path/media.
Reconciliation361 checks all36 unique cells and10774 decoded frames against
preserved hashes. All twelve rear1080p50 SDR10/HLG/PQ cells pass362:5341 decoded frames at
49.088-49.962fps with continuous audio. The19 encoded gaps are retained; this
is not drop-free acceptance. Normal settings/Home idle are restored.
Total color coverage is48/72. Independent preservation363 verifies982 records,
every preceding path/media and all twelve new hashes. Reconciliation363 checks
48 unique cells/16115 decoded frames against preserved hashes.
All twelve rear4K25 SDR10/HLG/PQ cells pass364:2714 fully decoded frames at
24.720-24.986fps, with audio and no encoded timing gaps in these short clips.
Independent preservation365 verifies994 records, every982 preceding path/media
and twelve fresh hashes. Reconciliation365 verifies60 unique cells/18829
decoded frames against preserved hashes. All twelve4K50 cells pass366:5335
decoded frames at49.088-49.962fps, with audio and18 encoded timing gaps.
Independent preservation367 verifies1006 records and every994 preceding
path/media plus twelve fresh hashes. Reconciliation367 verifies all72 Lab
cells/24164 decoded frames against preserved hashes;41 encoded gaps remain.
The maintained normal-Fn color operator now has an explicit25/50fps rear roster;
all50 operator regressions pass. Candidate27278 now integrates those exact
firmware-scoped color routes into existing Fn and clears inactive slow-motion
flags when selecting a normal measured mode. Full371 passes1116 cases across
120 classes, zero failures/errors and16 skips; both-ABI assembly passes.
Guarded delivery373 installed27278 in place with original signer/UID/grants,
15 native equalities and all1006 records independently verified before/after.
Fresh374 confirms installed/source equality and Home camera/audio idle.
Cleanup374 retired only the consumed host APK with no reader, freeing71,036,928
observed host bytes. All twelve normal-Fn720p25 color cases pass375:2740 fully
decoded frames at24.720-24.986fps, with audio and no encoded timing gaps in
these short clips. Independent preservation376 verifies1018 records, all1006
preceding paths/media and twelve new hashes. All twelve720p50 normal-Fn cases
pass377:5393 decoded frames at49.200-49.962fps with audio and19 encoded gaps.
Independent preservation378 verifies1030 records, all1018 preceding paths/media
and twelve new hashes. Reconciliation378 verifies24 normal-Fn cells/8133 frames.
All twelve1080p25 normal-Fn cases pass379:2716 decoded frames at24.720-24.986fps,
audio and zero encoded timing gaps in these short clips. Normal settings/Home
idle are restored; independent preservation380 verifies1042 records.
All twelve1080p50 Fn cells also pass381:5351 fully decoded frames at
49.089-49.959fps with audio and16 encoded gaps. Preservation382 verifies1054
records, all1042 preceding paths/media and twelve fresh hashes. Reconciliation382
verifies48 normal-Fn cells/16200 frames against preserved hashes;35 encoded gaps
remain. The twelve4K25 Fn cases are running383;4K50 remains pending.
Cleanup379 retired two exact consumed build-cache directories with no readers,
reclaiming481,689,600 observed host bytes while retaining source, user data,
installed app, reports and receipts.
Normal-Fn recording acceptance is not inferred from Lab or source/build success.
The in-flight recording finished normally and normal settings/Home idle were
restored before deferral; no recording was killed.
Verified duplicate cleanup reclaimed26.892GiB of actual host free space.
All231 historical media receipt paths still resolve to their unchanged,
independently preserved originals; no phone original or unique data was deleted.

**Current camera-basics status (2026-11-14):** integrated build27278 is installed
in place with its original signer, UID, permissions and verified user data.
All947 preinstall records were independently verified before/after delivery305;
post-trial preservation309/313/316 separately verified951/953/955 records and all
preceding paths/media. Installed mode acceptance is not inferred from either.
Build27256 added100fps without changing the existing saved FPS indices, plus
explicit experimental4K60/100/120 SDR8 presets. Build31 covers467 selected Java cases
with0 failures/errors and16 skips; all33 maintained video host-tool cases pass.
The current complete Java suite passes1114 cases across120 classes with
0 failures/errors and16 skips;65 video host-tool and48 session operator cases pass.
Canonical native RAW checks pass192 pixel-format
roundtrips and264 geometry cases, including all packing modes; these are host
checks, not a new sustained RAW device result.
All four rear lenses now pass short4K60 regular-session Lab decode/rate checks
in SDR8 and Main10 SDR. Ultra-wide,3x and9.8x also pass4K60 HLG and PQ;
main HLG/PQ initially delivered about44fps in the100Mbit/s trials.
New sustained main HLG/PQ recordings pass at59.768/59.571fps with genuine
10-bit BT2020 HLG/PQ signalling and continuous audio, but11/24 encoded gaps.
The earlier failures remain unchanged; conditions differ and no cadence repair
is claimed. All12 rear4K60/100/120 SDR8 targets were actually attempted:
100/120 requests deliver about60fps, or30fps on9.8x, not their requested rates.
All outputs fully decode with continuous audio and remain retained.
Main SDR8 bitrate endpoints request50/200Mbit/s and deliver50.462/184.521Mbit/s
at59.777fps; main HLG50/100/200 requests instead produce about232–237Mbit/s
in the27256 trials. A subsequent67.115-second main4K60 SDR8 recording fully
decodes3999 frames at59.584fps and100.003Mbit/s with continuous audio;
ten encoded timing gaps remain, so it is not drop-free. All four rear SDR8
routes now pass at least60-second encoded/sensor-span checks, at58.967–59.905fps
with0–10 encoded gaps. Remaining lens/color endurance and bitrate conformance
stay open.
Build27258 fixes ordinary bitrate selection silently raising15Mbit/s to30Mbit/s
and capping requests above130Mbit/s. Positive, overflow-safe requests now pass
unchanged or fail explicitly if outside the encoder range; Lab policy is unchanged.
Actual main1080p30 HEVC15/30M requests now produce15.198/30.965Mbit/s;
AVC15M produces17.735Mbit/s and HLG15M produces19.326Mbit/s. All four clips
fully decode at30.010fps with continuous audio and no encoded gaps.
Exact request logs are verified; remaining encoder overshoot is not hidden.
A fresh4K60 Lab control also passes. These are bounded controls, not all-mode
bitrate conformance or new all-lens endurance on27258.
Small frame losses do not disable modes. A reliable ordinary-camera result
cadence deficit of10% or more now gives an advisory warning after successful
finalization;27257 also covers at least10% owned recorder-buffer loss even when
capture results keep arriving. Duplicate/invalid loss-frame evidence cannot
invent that warning, and recordings are retained. Reconstructed high-speed callbacks
cannot establish this warning. Recovery budgets now reset only after a positive
timestamp from the current owned preview, not merely an opened/configured HAL.
Neither correction is a front-camera or HFR sensor-mode repair.
The user-directed Fn correction now admits measured unadvertised output/rate
combinations on the tested firmware: all rear HEVC4K60 SDR8/SDR10/HLG/PQ,
and main/3x HEVC SDR8 at8K30/50. Selecting these enters the exact tested
regular-session Lab route while preserving the requested bitrate/color and
ordinary saved FPS index. Fresh27258 tests fully decode all four8K30/50
lens/rate cells at29.898–50.034fps with stereo audio. This is7680x4320,
not9K; it does not qualify8K HDR, other lenses, native input or100/120fps.
**Build27261's actual normal-Fn4K60 SDR and main/3x8K50 recordings pass
complete decode and strict rate checks** at59.733/50.034/50.028fps, without
encoded gaps. The same normal controls successfully select and record genuine
4K10-bit BT.2020 PQ, but its latest60fps trial delivers44.067fps with88 encoded
gaps and243.498Mbit/s against100Mbit/s requested. That failure remains open;
the earlier sustained HDR passes do not erase it or establish a throughput fix.
Rear photos on all four lenses have real save/decode evidence. The expanded
video matrices passed decoded format/average-rate checks for32 ordinary
720p/1080p24/30/60 and4K24/30 cases plus the complete96-cell advertised
rear Main10 SDR/HLG/PQ set at those size/rate combinations. The96 color cells
span builds27250/27251/27253, not96 reruns on27253; all30670 frames and
audio fully decoded, with16 encoded timing gaps across eight clips.
The final39 cells on27253 added9174 decoded frames with no encoded gaps.
This is bounded format/rate coverage, not sustained or optical qualification.
Real pinch, all four rear-lens zoom transitions and
zoom during recording passed after correcting zoom-coordinate handling,
advertised limits and slow Photo pinch accumulation.
The capture-rate-removal hypothesis did not fix frame gaps; the original equal
capture/playback-rate policy is restored, preserving high-rate profile handling.
Sustained3x720p60 still has8–14 encoded timing gaps across AVC/HEVC and EIS
controls. Sustained3x1080p60 HLG has20 gaps with live preview; the experimental
recorder-only route is worse, delivering57.477fps/135 gaps and failing the
unchanged60fps check. The temporary recorder-only switch is restored off.
Camera-device failures now visibly report a failed recording while retaining
partial output; real UI observation and a subsequent ordinary full-decode
recording verified that behavior. This is not a sensor-mode fix.
The delivered27254 also fixes an optional `FLASH_STATE` null-unboxing crash
in the actual preview callback;425 selected Java cases have0 failures/errors
and16 skips. Its sustained ordinary3x1080p60 recording fully decodes3931
frames at59.415221fps but still has7 encoded timing gaps and8 sensor-ledger
gaps; continuous audio and passing average-rate checks are not no-drop acceptance.
Three further one-minute rear checks fully decode: main4K30 has1982 frames/no
encoded gaps, ultra-wide1080p60 has3897 frames/no encoded gaps, and9.8x1080p60
has3958 frames/two encoded gaps. Ultra-wide averages58.971fps, within the
unchanged2% rate tolerance but not exact60fps.
This is **not all-mode completion**: historical front-camera observations are
excluded from the current scope; advertised120/240fps routes fail or deliver
about15fps. Sustained3x720p60 has encoded timestamp gaps even with EIS off,
so no drop-free claim is made. Normal8K and4K60 are not advertised by this
camera stack; the explicit regular-session4K60 routes above nevertheless
work. Direct main4K120 reaches the correct public high-speed operation
mode, but retained live HAL logs show the vendor choosing a200MP/10fps sensor
mode and failing IFE resource acquisition.
The suspected front CSID initialization error also occurs in a new successful
rear recording, so it is not front-specific or a proven repair target.
Available kernel source is not authenticated against the installed camera
modules, and existing request/result watchers do not expose configure-time
session FPS. No speculative firmware, driver-guard or vendor-tag change was made.
The maintained RAW test operator now observes owned writer progress instead
of waiting for idle accessibility during capture. A fresh normal Stop records
98 fully decoded4080x2292 RAW16 frames over3.241seconds at29.932fps, with
98/98 exact metadata matches, PCM audio, gyro and valid indexes/footer.
This fixes the bounded test-control overrun, not the retained final-frame
fallback after Home retirement. A subsequent one-minute main RAW recording
fully pixel-decodes1804 frames over60.236seconds at29.932fps, with1804/1804
exact metadata matches, uniform33408750ns frame deltas,484 PCM chunks and
24324 gyro samples; every index/footer passes. Its matching main4K30 HEVC
SDR8 control fully decodes1977 frames over66.015seconds at29.932fps and
100.564Mbit/s against100Mbit/s requested, with continuous stereo audio and
no encoded timestamp gaps. One sensor-ledger gap remains distinct.
The respective container throughputs are164.475/12.587MB/s at different
geometries/durations, not equal-quality, precision or universal no-drop evidence.
All701 data/media records at that checkpoint were preserved and device-readback verified.
After the normal-Fn controls, settings-only restoration returned all four rear
lenses to1080p30 HEVC/SDR8 and native main1x without creating another recording.
At that checkpoint the phone was Home with no camera/audio writers; restored settings
are included in the verified27261 sustained-comparison snapshot. All699 preceding
paths remain; the two new sustained captures match their receipts, and all
previous media bytes are unchanged. Only the expected preferences, profile
marker and application log changed. Fresh installed/local APK equality was
verified before removing the consumed host APK; the installed app remains.
The user resolved the former charging/USB-consent blocks; charging and the
unchanged30% battery/40-degree thermal/storage guards were verified before
new captures. Rear HFR, remaining bitrate/color/RAW endurance and physical
autofocus/face/PDAF qualification remain open.
The complete36-cell unadvertised rear720p/1080p/4K25/50/90 sweep now fully
decodes13898 video frames and all audio. All24 rear25/50 SDR8 combinations
pass strict average-rate/output checks; all12 exact90fps requests fail,
delivering30.062–60.040fps. The50fps passes retain19 encoded timing gaps and
substantial bitrate variability; these are not drop-free/bitrate-conformance
passes. Build27264 admits those exact24 HEVC SDR8 routes in normal Fn,
without promoting25/50 HDR,8K25 or failed90fps. Its signer, all15 native
equalities, UID/grants and all738 preserved data/media records are verified.
All24 normal-Fn combinations now pass actual recording and complete
video/audio decode:8169 frames total,25.010–25.052/49.478–50.106fps.
The50fps trials retain19 encoded gaps;50Mbit/s requests produce16.718–62.783Mbit/s
across the complete set, not bitrate-conformance or drop-free acceptance.
All762 records are preserved and independently device-readback verified;
all738 previous paths/media remain unchanged except the expected log/profile
marker. Normal1080p30 HEVC/SDR8/main1x settings and Home camera/audio idle
are verified. The immediate Home observation initially preceded asynchronous
camera release; its failure remains retained alongside the fresh idle proof.
The first operator attempt stopped before capture because25fps was horizontally
offscreen; bounded option-row scrolling is covered by five host cases.
The original operator failure and both resource-exhausted build attempts
remain retained; the final complete regression/package succeeds.
Eight additional exact8K HEVC SDR8 Lab cells now fully decode2343 frames and
audio: main/3x25fps and ultra-wide/9.8x25/30/50fps. Two encoded gaps remain.
Together with the earlier main/3x30/50 results, these cover all four direct
rear lenses at8K25/30/50. Build27265 admits those exact combinations through
normal Fn; all eight ordinary-control recordings now fully decode2349 frames
and audio, with no encoded timing gaps and unchanged strict rate checks.
Full preservation/readback verifies778 records and unchanged previous media.
Installation independently verified all770 preceding preserved records,
original signer/UID/grants and all15 native equalities. This does not promote
8K HDR/SDR10,60fps or higher,9K, native8K input or optical-detail claims.
The maintained recorder now also handles explicitly selected internal APV
RGB10/P210 writer progress and its four-file output group, with failure-safe
sidecar/clock and asynchronous gyro-completion validation. Its63 host cases
are not APV acceptance. The first fresh RGB10 control retired67 frames but
exposed SAF renaming`GYROFLOW.gcsv` to`GYROFLOW.gcsv.csv`; the operator correctly
retained failure. Build27266 fixes the MIME mapping; fresh actual RGB10/P210
controls now produce the exact four-file group, with full independent decode
of70/102 video frames, continuous FLAC, gyro and matching clock counts.
RGB10 still fails30fps at21.741fps; P210 passes29.932fps. A subsequent P210
recording fully decodes1800 frames over60.303seconds at29.833fps, with six
encoded gaps,484 continuous FLAC blocks and24349 gyro samples. This is bounded
one-minute format/average-rate acceptance, not drop-free, effective precision,
physical AV sync/sample-zero or combined128MiB acceptance. Exact container
packet/decoded timestamps agree; source-to-container one-tick precision does
not pass, and the sustained final log retains only757/1800 source records.
All APV-only settings are restored. Final preservation and independent device
readback verify794 records, retaining all782 previous paths/media and exact
hashes for the12 new APV files. The consumed host APK is removed; the installed
canonical app and all data remain.
The host recorder now separately archives hashed RAW/APV progress snapshots
during capture, without using old logs to satisfy fresh retirement checks.
Its fresh sustained P210 check now fully decodes1805 frames over60.303seconds
at29.916fps, with one encoded gap and all1805 source timestamps retained.
Continuous FLAC/gyro and clock counts pass. The source-to-container precision
gate still fails at333.556microseconds; retaining the evidence does not fix it.
Subsequent ordinary-Fn4K60 Main10 SDR/HLG/PQ bitrate endpoints now cover all
four rear lenses at50/200Mbit/s: all24 clips/12285 frames and audio fully
decode, with18 strict format/rate passes and six rate failures. Main HLG/PQ
still delivers42.105–47.898fps and237.320–244.875Mbit/s; two other clips just
miss the unchanged2% rate tolerance.564 encoded gaps remain across the batch.
Exact requests reached the recorder; these are not bitrate-conformance or
no-drop passes. All818 records are independently preserved/readback verified,
including unchanged preceding data and all24 new clip hashes.
The subsequent P210 telemetry checkpoint independently preserves822 records.
All recordings now reserve transfer/preservation headroom before copying;
insufficient space retains the device original and an incomplete receipt.
The next nine-case non-main4K60 color-endurance run was interrupted by host
`ENOSPC` after three recordings. All three Main10 SDR recordings now pass
complete video/audio decode and at least60-second encoded/sensor spans:
11786 frames at58.967–59.920fps, with seven encoded gaps on3x.
The original failed reports remain; the9.8x clip was re-decoded without
re-recording. All825 data/media records are independently preserved/readback
verified, including unchanged prior media and the three exact new clip hashes.
Normal settings and Home camera/audio idle were restored. JSON receipts now
publish atomically, retaining earlier evidence if writing, flushing or
replacement runs out of space. The six remaining HLG/PQ endurance cases now
also pass full video/audio decode, strict format/average-rate checks and
at least60-second encoded/owned-sensor spans. Combined nine-case coverage
contains35333 video frames at58.967–59.920fps, with21 encoded gaps on3x.
Actual50Mbit/s requests yield49.984–62.743Mbit/s; this is not bitrate-conformance,
native precision or drop-free acceptance. Full independent preservation/readback
now verifies831 records, all825 preceding paths/media and six exact new clip
hashes. Normal settings and Home camera/audio idle are restored.
Four subsequent8K60 SDR8 Lab trials fully decode2141 frames/audio.
Main/ultra-wide/9.8x pass59.779/58.968/59.904fps with no encoded gaps;
3x58.632fps/eight gaps fails unchanged strict rate acceptance. Build27267
admits only those three passing lens/color routes in Fn and is installed
in place with835 data records independently reverified. Actual ordinary-Fn
recording/decode qualification now passes all three newly admitted routes:
1610 fully decoded frames/audio,58.968–59.904fps and no encoded gaps.
Full independent preservation/readback verifies838 records, every835 preceding
path/media and three exact new clip hashes. Normal settings/Home idle and
fresh installed/local equality pass before removing the exact consumed APK.
All four rear8K30 Main10 SDR Lab clips now pass complete decode/rate checks.
The eight shared-preview8K30 HLG/PQ attempts fail HAL configuration; a separate
recorder-only alternative passes on all four rear lenses in both colors:
2157 fully decoded frames/audio,29.564–30.000fps and one encoded gap.
This explicitly freezes preview during recording, without SDR substitution.
Full preservation/readback verifies858 records and retains every previous
path/media. Build27268 admits these exact8K30 SDR10/recorder-only HDR routes
in Fn, preserving the explicit opt-in and displaying its preview-freeze warning.
Its in-place delivery retains the original signer/UID/grants and independently
reverifies all858 records. Actual ordinary-Fn qualification now passes all eight
8K30 HLG/PQ routes:2156 fully decoded frames/audio,29.564–29.944fps and zero
encoded gaps. Full preservation/readback verifies866 records and all eight new
hashes; normal settings/Home idle and fresh installed equality precede consumed
APK removal. All four8K30 Main10 SDR normal-Fn routes now also pass:
1077 fully decoded frames/audio,29.564–29.952fps and zero encoded gaps.
The subsequent8K50 Main10 SDR Lab checks pass on all four rear lenses:
1839 fully decoded frames/audio,49.200–49.962fps and zero encoded gaps.
Two initial50fps reports and all four60fps reports hit the host's150-second
decode deadline, not a demonstrated camera failure. The original reports and
recordings are retained; fresh bounded host-only reanalysis recovered the
50fps passes without changing the2% rate tolerance. All four60fps originals
also pass:2140 frames at58.854–59.904fps, seven encoded gaps and continuous
audio.27269 enables these exact50/60 SDR10 routes. All eight actual ordinary-Fn
routes now pass complete video/audio decode and strict rate checks:3932 frames
and three encoded gaps. This is measured application acceptance, not inferred
from Lab results or installation, and not drop-free/endurance qualification.
Independent preservation/readback verified878 records before installation.
Its post-install check found one previously trashed JPEG absent; the removal
actor is unknown, and its original content remains hash-verified in preservation.
Fresh reconciliation254 verifies all877 current records, with every other
previous path/byte unchanged and original signer/UID/grants retained. No gallery
restoration or deletion was performed.
27271 fixes the HDR guide being clipped below generic Fn detail: the concise
enablement guide and active preview-freeze warning now appear first. Both
were visually verified in the real application, not merely found through
accessibility. Full packaging passes1097 Java cases across120 classes;65
maintained host cases and21 session UI/roster cases pass. In-place delivery
preserved all885 current records before and after installation, with original
signer/UID/grants and15 native equalities. Final264 preservation independently
verifies all885 preceding paths/media and restores normal settings/Home idle;
the earlier missing-trash exception254 remains explicit. Fresh installed
equality preceded removal of the exact consumed APK. All24 rear240/exact560fps
probes at720p/1080p/4K have now been attempted; none qualifies. Transient owned
sensor callbacks are far below the requested rates before failure, and4K560
has no owned active results. All909 current records are independently preserved
and readback verified, with normal settings/Home idle restored. The72-cell
rear25/50fps Main10 SDR/HLG/PQ grid is now underway; no new mode is promoted
before actual qualification.
Broader matrix, sustained and optical/native-input acceptance remain open.
See the [current coverage and limitations](docs/CAMERA_HANDOFF.md#camera-basics-device-coverage-2026-11-11).
Earlier milestone notes below retain historical evidence, not the current
installed version or permission to replay their operators.

**Format background (2026-11-11): RAW and genuine HLG recording.** The user has
deferred O-Log2/log shooting until later. Existing RAW video uses losslessly
compressed Bayer samples in MediaCinemaRAW (`.mcraw`), with embedded PCM audio,
gyro and per-frame metadata. The separate RAW-derived APV option writes
10-bit4:2:2 **SDR** to MP4; it is demosaiced video, not Bayer RAW or HLG.
Hardware HEVC Main10 now has bounded real1080p/4K HLG and PQ capture/full-decode
evidence, as detailed in the current coverage table. This establishes encoded
10-bit output/transfer signalling, not optical HDR dynamic range, native input
precision or drop-free delivery. Earlier8K HLG/PQ configuration attempts were
rejected. MKV is a container, not a faster codec; DNxHR is a
possible post-production format, with no encoder advertised in the retained
phone inventory. Do not promise drop-free capture or extra dynamic range from
a file extension, profile selection or metadata retagging. See
[the format comparison and qualification plan](docs/CAMERA_BACKLOG.md#rawhlg-format-selection-user-priority-2026-11-11).

**Latest canonical Java and packaging validation:** compile70/artifact250 genuinely compiled
the app and unit-test classes. Separately allocated boundary75/artifact255 then
passed all171 tests across14 canonical RAW/ownership/Lab/cadence classes.
Actual caller/driver/owner/strict verifier and post-return audit exited0;
strict verification returnedTRUE. Independent review accepted the complete
handback in57.880707seconds of its original240second budget, with all36
compiled classes, source/Git bookends and150 native files unchanged. This
qualifies Java component-boundary regressions, not HLG/no-drop, GPU, performance
or physical-device behavior.
Separately allocated package77/artifact257 then built the integrated candidate
through all76 exact tasks (`BUILD SUCCESSFUL in 35s`). Actual caller/full driver/
owner/strict verifier/post audit exited0 with strictTRUE; the complete handback
was independently accepted at67.502988seconds of the original240second budget.
Canonical27235/0.97 APK:
`03d962d58297ba870c7e6ea72530082dc14ea1627438fa7ee712a9ff0d23b654`,
71395393bytes. All36 compiled classes remained unchanged. Only the four
reviewed native configuration/timing metadata files advanced; the final native
baseline is150files/119844012bytes, with the other146 unchanged.
This is packaging acceptance only, not signer/ZIP inspection or deployment.
Installed p21003 remains the earlier candidate, unqueried by these host stages.
Inspection, current census and delivery need separate reviewed scopes.

**Direct P210 implementation, not yet qualified:** the canonical APV encoder
now has a default-off internal `pref_rawvideo_apv_p210_input_key` gate. It packs
10-bit BT709-limited luma and full-height interleaved chroma on the GPU directly
into the codec ByteBuffer, without calling the failing Java image wrapper.
The existing RGB10 surface path remains the default. Real recording now works
through both paths, and independent P210/RGB10 control decoding passed.
Physical/performance qualification remains outstanding.
Compile51/artifact225 completed the actual59-task Java/resource command, but
its original strict and independent handbacks remain false after the caller
selected the wrong finalization-line prefix. The unchanged original emitted
line passed the existing frozen verifier separately within the original bound;
this is not retroactive overall qualification. No30fps claim is made.
A subsequent explicit factual policy
accepted the actual compile tuple as future compile-input evidence only.
Package52/artifact226 passed caller/client/strict/independent checks and complete
host handback in38.889seconds, producing candidate APK
`f7b9034845a926582f66fea6b17443ffcc05a5450ed2f35fb2abacda98bf08b0`.
Inspector227 passed signer/manifest/ABI forms only; that incomplete milestone
remains separate. Distinct inspector228 then passed the complete signer,
manifest, ZIPCRC, all15 native correspondences and notices comparison, with
full independent handback in13.052seconds.

**Latest p21001 handset result:** that exact candidate is installed in place
with original signer, UID10194, six grants and all418 pre/post-install data
hashes unchanged. Real repeated rejected starts passed. RGB10 control normal
Stop encoded50frames at22.529fps; explicit P210 normal Stop encoded51frames
at18.447fps and Home encoded11frames at17.579fps. Every valid frame reported
its expected input mode; both readers retained3slots. Actual live descriptor
listings AFTER retirement and BEFORE force-stop had no recording descriptors.
All seven original preferences were restored, leaving P210 off/RGB10 default.
All430 current records are preserved and device-readback verified: no418
originals removed,416 unchanged, exact162882byte log append, changed24byte
profile marker and12new media/gyro/clock records; old/new versions retained.
Full phone/reader handback took732.131seconds, with fresh identity/install/
idle/Dozing/thermal0/foreign-server/no-reader checks. This is a separate phone
interval, not a host240second allocation. Distinct decoder58/artifact229 then
independently decoded all62 P210 normal/Home frames as unrotated
1280x720/yuv422p10le with exact1/90000 timestamps, plus29nonzero contiguous
FLAC blocks/169920samples per channel. All eight input bookends matched and
full independent host handback completed in13.394seconds. Separately allocated
decoder59/artifact230 then decoded only the50RGB10 control frames and19nonzero
contiguous FLAC blocks/112320samples per channel, with four input bookends and
full independent handback in12.540seconds. All112 new frames now have actual
independent decode evidence. P210 was slower, not a30fps solution. Optical precision, physical
AVsync/file-sample-zero mapping and combined128MiB allocation remain unqualified.

**New P210 readback, delivered with bounded capture evidence:** the maintained default-off path now
stages both packed planes into one fixed3686400byte pixel-pack buffer, maps
once and copies into the admitted codec input. It no longer reads GPU planes
directly into codec-owned memory. Bounds/mapping/unmapping failures are explicit,
the buffer is released with the existing GL owner, and no extra frame queue or
changed timestamps are introduced. This adds3686400bytes of GL storage and
still needs complete content/performance qualification. RGB10 remains the
default; no speedup is assumed.
Its first compile-only attempt, native53/artifact231, failed before Java
compilation: the frozen-process guard rejected the exact Gradle wrapper's
pre-exec Java fork because its existing fork role admitted only daemon copies.
The failed attempt is spent, its original failure records are retained, and
full independent host retirement completed in19.143seconds. The separately
reviewed native54/artifact232 then genuinely compiled the changed encoder and
passed strict/complete-output checks, with full independent handback in33.305seconds.
All467 frozen observations completed; the transient new wrapper-fork role was
not sampled, so this is not exhaustive process-tracing evidence. No package,
phone deployment or performance acceptance follows from compilation.
The separately allocated native55/artifact234 then packaged the candidate
successfully, with full independent handback in28.906seconds: APK
`323ff5c4f18537df980978baad3a15386e8e26562804c4ed6ce7d334539dd40d`,
71176449bytes. All nine qualified class hashes are unchanged; only the four
reviewed native configuration-metadata files advanced, with the other146
unchanged. This is package-only evidence, not complete inspection or delivery.
Separately allocated inspector60/artifact236 subsequently passed the complete
signer/manifest/ABI/ZIPCRC/all15native/notices inspection, with full independent
handback in12.539seconds. Current provenance is p21002/package55/compile54;
earlier source-only235 was corrected before allocation, not executed.
At inspection, installed p21001 and all430 data/caches remained unchanged;
no phone permission or runtime acceptance followed from that host allocation.
The separately user-authorized p21002 phone interval subsequently installed
that exact APK in place, retaining the signer, UID10194, six grants and all430
records. Repeated invalid starts were rejected; actual RGB10 Stop captured52
frames at22.414fps, P210 Stop52 at20.322fps, and P210 Home9 at21.735fps.
Every encoded frame has the requested actual input mode. All four cases proved
writer retirement and live descriptor closure before force-stop, then restored
the exact seven original preferences. All442 current records and old/new
versions are preserved/readback verified; the only changed original files are
the append-only log and24byte profile marker. Full phone/process/reader handback
took746.710seconds, with thermal0/Dozing, unchanged foreign ADB and the complete
native baseline unchanged. Distinct decoder61/artifact237 subsequently decoded
all61 new P210 Stop/Home frames as unrotated1280x720/yuv422p10le with exact
1/90000 timestamps, plus26nonzero contiguous FLAC blocks/145920samples per
channel. Eight input bookends matched; full independent handback took14.251seconds.
Distinct decoder62/artifact238 independently decoded the52 new RGB10 control
frames with exact timestamps,20nonzero FLAC blocks/115200samples per channel,
four matching input bookends and full independent handback in13.580941seconds.
All113 new frames now decode; both distinct windows are spent and retired.
P210 remains default off, below30fps and slower than the same-interval
RGB10 control; these bounded runs do not establish causal speedup, optical
precision, physical AVsync/file-zero or combined128MiB acceptance.

**P210 overlap candidate, now installed with bounded runtime evidence:** one pending completion lets the previous
software-codec frame drain while the next fixed-PBO readback runs. It adds no RAW
image queue, thread or pixel buffer; final retirement flushes the pending frame,
and the camera/gyro origin stays fixed even before the first output. RGB10 stays
synchronous/default. This change and its existing-boundary regression additions
were compiled and boundary-tested before the separate delivery below. No throughput,
GPU or memory acceptance is inferred.
The retained59-task command compiles app **and unit-test** Java/resources, without
executing tests. Unexecuted source-only240 was stopped before its anchor because
its scope misstated that fact and still froze the changed test class as immutable.
The corrected source preparation declares exactly three mutable class inputs,
keeps the other six original class pins fixed, and updates the existing fixtures
for clock-enabled audio start, deferred callback bytes/captures and final clock JSON.
Distinct compile56/artifact241 passed the exact59 tasks, caller/strict verifier0,
strict true and all12 class outputs in44.313810seconds, with independently
verified source/native bookends and full process/reader retirement. The three
changed classes and fixtures genuinely compiled; no tests executed. A separate
current-classpath candidate prepares seven boundary-test classes, including
inherited capture tests, for82 expected JUnit tests. It needs its own reviewed
release; compilation is not GPU/runtime/performance acceptance.
Distinct boundary63/artifact242 then passed all82 tests against those current
classes/resources. Caller/strict verifier0, strict true, the exact terminal JUnit
summary, unchanged12 class outputs and full source/native/process handback were
independently accepted in47.624951seconds. These are Java boundary regressions,
not GPU/codec/audio or performance acceptance. A separate package candidate is
being prepared; installed p21002 is still unchanged.
Distinct package57/artifact243 then passed in39.691553seconds, producing
APK`4ac23c8d90dcaa5b9b2d148e3a0f2c3faed536ed4d616e3249d1208a7617da4c`,
71177147bytes. All12 classes stayed unchanged; exactly four native metadata
files advanced187bytes and the other146 stayed identical. Independent acceptance
released its bookends. At that stage complete signer/ZIPCRC/15-native/notices
inspection and delivery still needed separate gates.
Distinct inspection64/artifact244 subsequently passed original signer/v2,
canonical27235/two ABIs, bounded ZIP CRC, all15 native source/AAR-to-merged
and stripped-to-packaged comparisons, and notices equality. Full handback
took14.290823seconds; independent verification accepted the exact
p21003/package57/compile56/boundary63 provenance and released bookends.
The separately user-authorized p21003 phone interval subsequently installed
that exact APK in place, retaining the original signer, UID10194, six grants
and all442 hashes before and after installation. Repeated invalid starts passed.
RGB10 Stop recorded52frames at22.748fps, P210 Stop50 at29.885fps and P210 Home9
at29.885fps, with actual input modes and3/3 readers. All four cases proved writer
retirement and live descriptor closure before force-stop, then restored the
exact seven preferences, leaving P210 off/RGB10 default. All454 current records
and previous430/442 versions are preserved and readback verified: no removals,
440 unchanged originals, only an exact log append, changed24byte profile marker
and12 new media/gyro/clock records. Full phone/source/native/process/reader/
foreign-server handback took998.133792seconds and was independently accepted.
Two read-only admission failures and one host-only count-collector failure
remain failures; no reinstall or case retry occurred. Separately allocated
decoder65/artifact245 independently decoded all59 new P210 Stop/Home frames,
unrotated1280x720/yuv422p10le with exact1/90000 timestamps, plus18nonzero
contiguous FLAC blocks/98880samples per channel. Eight input bookends matched;
full frozen-driver handback took15.147776seconds and additional current
retirement/source/native verification finished112.341979seconds from the same
original240second anchor. Independent verification accepted the complete result
and released bookends; the raw PENDING_FINALIZATION receipt is not promoted on
its own. Separately allocated decoder66/artifact246 then independently decoded
the52 new RGB10 control frames, with exact timestamps and20nonzero contiguous
FLAC blocks/114240samples per channel, equal to the preserved clock count.
Four input bookends matched; full frozen-driver handback took15.324585seconds
and additional current retirement/source/native verification finished57.707744
seconds within its own original240second window. Independent verification
accepted the complete result and released bookends. All111 new p21003 frames
now have actual decode evidence across the two distinct attempts. The optional
metrics-reader failure and corrected saved-evidence inspection remain separate,
without rewriting any original failure or runtime receipt.
The near30fps source-timeline observations do not establish fixed30fps, causal
speedup, real GPU overlap, content, optical, AVsync/file-zero, combined128MiB
or overall source acceptance. No follow-on runtime allocation is implied.

**Next performance check is source-only:** saved p21003 P210 Stop/Home clips
span only1.640/0.268seconds, with every observed source gap33.461666-33.461667ms
and no queue-full/failed drops. The2.242second RGB10 control has16 doubled
cadence gaps and17 queue-full drops. The maintained observer now prepares an
explicit60second encoded-span check with bounded observation, current454-record
preservation baseline and existing retirement/preference guards. Sustained log
reads incrementally retain at most8MiB of combined raw stdout/stderr, with one
overflow-probe byte; overflow, timeout or nonzero exit fails explicitly and
retires only the owned log client. Legacy modes are unchanged. No longer
recording or new device query has run; fixed30fps, sustained throughput and
GPU/causal/memory acceptance remain open.

**P210 diagnostic result:** the existing codec probe now has
`--describe-p210-buffer`, which requests a real software-encoder input buffer
and checks its full-height10-bit4:2:2 image planes without submitting frames
or creating media. Diagnostic compile55/artifact224 passed actual Javac/D8
compilation and full independent host handback in12.286seconds. The one actual
handset attempt allocated a3686400byte P210 buffer with2560byte stride and720
rows, but Android's `MediaCodec.getInputImage` rejected its2x1 chroma subsampling
with `UnsupportedOperationException`; actual exit137, no plane-layout pass.
The probe and its resource-manager client retired, its scratch DEX was removed,
and full handset/reader handback completed in271.661seconds with all418 records,
installed fd01 identity, grants and camera caches unchanged. The working RGB10
ingress is unchanged; raw-buffer allocation is not proof of usable image planes,
correct encoded content or30fps.

**Latest fd01 handset result:** the SAF audio-descriptor ownership correction
is installed and genuinely verified in canonical27235, exact APK
`0123232789d9af7ae036f3a86d197c8a36559e543b2b62eb480acf63afb91e0a`.
Inspector53/artifact222 passed the original signer, manifest, two ABIs,
ZIP CRC, all15 native-library comparisons and notices; complete independent
handback took12.375seconds. All410 data hashes matched before/after in-place
installation, with signer, UID10194 and six grants unchanged. Repeated rejected
starts, normal Stop51frames and Home7frames passed. Actual live app descriptor
directories were inspected after proven worker retirement and BEFORE
force-stop: no recording descriptors remained. This closes the observed SAF
audio-fd leak, not merely a process-death check. Seven original preferences
were restored and all418 records preserved/device-readback verified: no410
originals removed,408 unchanged, exact99550byte log append, changed24byte profile
marker and eight new media/gyro/clock records. Latest manifest is
`device-data-27235-fd01-handback/manifest.json`, SHA256
`a146170b01926f43b9b2d582fa1c53425de152debb19ebd7e336c5773d98d0e8`.
Fresh exact identity/install/idle/Dozing/thermal0/server/reader checks established
complete handback. Decoder54/artifact223 subsequently independently decoded all58
new1280x720/yuv422p10le frames without autorotation and with exact1/90000
container/packet/decoded timestamps, plus23 nonzero contiguous FLAC blocks/
126720 samples per channel. All eight media/gyro/clock bookends and source/native
inputs matched; full independent host handback took12.096seconds. The consumed
generated APK was removed only after exact installed readback and real combined-
app/live-fd verification; no binary backup, data or camera-cache removal occurred.
Actual22.302/22.414fps and39.447/39.527ms mean codec drain still do not qualify
30fps; sample-zero mapping, physical AV sync, optical precision and combined
128MiB allocation remain unqualified.

**Earlier clock02 handset result:** the SAF metadata-write correction is now
installed and genuinely exercised, not merely compiled. Inspector51/artifact218
passed signature, manifest, ABI, ZIP CRC, all15 native-library comparisons and
notices, with complete independent handback in11.493seconds. Exact APK
`6460e088d1a4afd4954d941eb7fe9d931944f4c49b5df4c97ae27cdf6032b7c8`
was installed in place; all402 data hashes matched before/after, with original
signer, UID10194 and six grants unchanged. Repeated rejected starts, normal
Stop50frames and Home10frames passed. Both recordings successfully persisted
`RAW_AV_SYNC.json` through SAF, with real CLOCK_BOOTTIME audio anchors and
REALTIME camera origins; Home exercised one unencoded retirement cancellation.
All seven original preferences were restored and camera/audio/writers released.
All410 current records are preserved and device-readback verified: no original
was removed,400 of402 are unchanged, the log has an exact103832byte append,
the24byte profile marker changed, and eight media/gyro/clock files were added.
Latest manifest is `device-data-27235-clock02-handback/manifest.json` under
`/mnt/code/copilot-preserved/PhotonCamera`, SHA256
`bd11c924002b5c31aabe837854820d249f3fa89af743293313c5335826c2198e`.
Actual fresh identity/idle/Dozing/thermal0/server checks established complete
handset/reader handback. Normal21.856fps/Home22.414fps and39.468/40.880ms codec
drain remain below30fps. Hardware-clock availability is not file-sample-zero
mapping, physical AV sync, optical precision or combined128MiB qualification.
Decoder52/artifact219 independently decoded all60 new1280x720/yuv422p10le
frames without autorotation and with exact1/90000 timestamps, plus23 nonzero
FLAC blocks/133440 samples per channel. All eight media/gyro/clock bookends
matched; full independent host handback completed in12.345seconds.
The previously observed retained FLAC descriptor is a separate ownership bug:
SAF detaches the Java descriptor while native duplicates it. Source now retains
the original in an auto-closing stream so existing post-native retirement
closure reaches it. Compile49/artifact220 qualified that correction and complete
independent handback in46.622seconds, with unchanged native outputs. The actual
recorder bytecode now contains the owned-descriptor operations. It is not yet
delivered; package50/artifact221 qualified actual artifact generation and full
independent handback in35.669seconds. APK SHA256
`0123232789d9af7ae036f3a86d197c8a36559e543b2b62eb480acf63afb91e0a`,
71011982bytes, was subsequently inspected and installed as fd01 above. Final native
150files/119843237bytes matches the strict final baseline; only four normal
metadata files changed (+223bytes), all other146 unchanged. Live pre-force-stop
descriptor closure is qualified by the actual live fd01 observations above.

**Historical clock01 handset failure, superseded above:** inspected APK
`b387b55bd39a455776b6a48708740512f26a83bd298e3de9e94eb426c38cb135`
was installed in place with all399 hashes verified before/after, original
signer, UID10194 and six grants unchanged. Repeated rejected starts passed.
Normal Stop encoded50 frames, but Android denied the new direct DCIM JSON
write, so finalization **failed**; Home was not attempted. Fresh live ownership
inspection established stopped audio/encoder/writer resources; the failed
owner was not promoted. All seven original preferences were restored only
after preserving the failed run and confirming the process absent. All402
current records are preserved and device-readback verified; no original was
removed. Source now uses the existing exclusive SAF file-creation path for
clock metadata. Compile47/artifact216 qualified the correction and complete
independent source/native/runtime handback within42.231seconds; it is not yet
delivered. Package48/artifact217 then qualified artifact generation and full
independent handback within31.164seconds. New APK SHA256
`6460e088d1a4afd4954d941eb7fe9d931944f4c49b5df4c97ae27cdf6032b7c8`,
71056205bytes, is not yet inspected or installed. Its150file/119843014byte final
native baseline matches the strict receipt; only four normal metadata files
changed, all other146/native objects/libraries unchanged.

**2026-11-10 follow-up:** compile43/artifact200 genuinely qualified after the
bounded terminal-observer correction, with full owned retirement and handback
in25.956seconds. Failed41 remains failed. The proposed117-class/990-case
suite202 was withdrawn before execution because it includes Robolectric and
Mockito substitutions; its count cannot qualify real Android/camera boundaries.
Candidate44/artifact207 genuinely packaged, with full independent retirement
in34.256seconds; APK SHA256
`b3ad62616ce801cdf4723117d822a02b954950a3624bf773ac157f2f50959a5b`.
Independent inspector46/artifact208 passed actual signature, manifest, ZIP CRC,
all15 native-entry and limited-scope notice checks, fully retiring in9.773seconds.
**That earlier installation was canonical27235, internal revision `candidate01`**,
with that exact APK, original signer, UID10194 and all six grants unchanged.
Packaging/inspection remain candidate-only evidence, not whole-feature acceptance.

Real canonical-phone checks passed two rejected starts in the same process,
normal Stop with54 encoded frames and Home exit with8. Home actually exercised
one unencoded retirement-tail cancellation. Both ImageReaders reported3 slots;
all seven original preference files were restored and camera/audio released.
Final handback verified the same boot/install identity, no canonical process,
idle calls, thermal0 and Dozing; the existing foreign ADB server was untouched.
Normal capture measured22.955fps, not30fps, with16 queue-full drops and mean
codec-drain wall time38.139ms. Independent unrotated coded-domain decoding of
these62 frames now passes. Optical/color precision, common-origin AV sync and
additional128MiB allocation remain unqualified. The internal APV route remains
unadvertised.

All390 records matched before and immediately after installation. After real
app execution, the396-record preservation snapshot was fully readback-verified:
388 original records remain byte-identical, the old daily log is an exact
prefix of its104055-byte append, a24-byte generated profile marker changed,
and six new recording/gyro files were added. No original file was removed;
both old/current versions and all11 inactive imported files are retained.
Initial candidate manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-postcandidate01/manifest.json`,
SHA256 `ca6cbe70f282b32334310b8e9e5d8c9dd6462272b7c6d53368693f7e0778a010`.
The consumed71226680-byte APK was deleted after exact installed readback;
the required150file/119842640byte native baseline and all user data remain.
Each further host workload needs a distinct compatible allocation; withdrawn202
and stale decoder201 must not run. The24-item backlog remains11 bounded complete,
12 blocked and one active APV item.

A further genuine50-frame capture measured22.187fps with17 queue-full drops
and39.129ms mean codec drain. Actual OS counters measured4.55 aggregate codec
CPU-seconds and a sampled peak2.019 core-equivalents; these are not isolated
encode/GPU timings or proof of a30fps solution. App PSS sample delta37.865MiB
does not qualify the combined additional128MiB allocation bound.
All399 current records were preserved and fully device-readback verified:
395 of the preceding396 were unchanged, the daily log appended52490bytes with
its exact old prefix retained, and three new media/gyro files were added.
Seven original preference files and the profile marker were unchanged.
Latest manifest is `device-data-27235-postprofile01/manifest.json` under the
same preserved root, SHA256
`4bcbbba2e46ab52a7b68ed804794b23eba822165773d8ee3584457f1ff37d469`.
Fresh handset handback verified identity, idle camera/audio/calls, no app writer,
Dozing and thermal0; no handset operation remains queued.

Decoder47/artifact210 was invoked once and denied the unchanged admission
freshness guard:50.984seconds had elapsed from its original anchor, exceeding
the30second entry limit. No decoder or runtime receipt was created. Independent
denial handback confirmed the exact unit/cgroup/helpers absent within144.256
seconds of the original240second window. It remains spent and unqualified;
no retry or reset anchor is authorized. A fresh decoder48 must be separately
allocated, with its complete outer invocation prepared before the original
anchor and verification/launch performed in one call. Its scope remains only
the original54+8 frames; the further50 frames require separate qualification.
At that point all112 frames remained independently undecoded.

The separately released48/artifact211 met entry timing but failed its retained
alias-identity guard before starting a unit or decoder. Independent failed-
admission handback completed in66.417seconds with exact unit/cgroup/helpers
absent, no observed PIDs and unchanged source/native baseline. It is also
spent/unqualified. Source preparation now verifies every alias and retained
shell/Python/helper stat binding before publishing an artifact. Fresh49 pins
the installed, package-mtree-verified Python3.14.10-1 and coreutils9.12-3
identities consistently. Its separately released execution subsequently passed:
actual caller/client and both independent verifiers returned0, with complete
unit/cgroup/PID/monitor/reader retirement and source/native bookends within
11.142seconds of the original240second anchor. Real FFmpeg decoded all54+8
frames at1280x720/yuv422p10le without autorotation, preserving exact1/90000
container/packet/decoded timestamps. FLAC decoded23 nonzero PCM blocks and
132480 samples per channel. The newer50-frame profile remains undecoded.

Subsequent canonical source now records first/last hardware audio frame/time
anchors in CLOCK_BOOTTIME, the actual first encoded camera origin and explicit
camera timestamp-source metadata in `RAW_AV_SYNC.json`. Only the APV FLAC route
enables these polls; existing DNG/MediaCinemaRAW audio behavior is retained.
Unavailable clocks are explicit, not replaced with read-arrival estimates.
Hardware positions are not assumed equal to FLAC file sample indexes.
Compile45/artifact213 qualified this source with all59 expected tasks, matching
source/native bookends and full independent retirement within41.455seconds.
Package46/artifact214 subsequently reached its strict-controller artifact
generation milestone: caller/client/strict verifier0 and full retirement within
31.992seconds. APK SHA256
`b387b55bd39a455776b6a48708740512f26a83bd298e3de9e94eb426c38cb135`,
71011982bytes. A supplemental final-equals-initial metadata check failed; its
false report remains unchanged, not promoted. Four normal-generated fingerprint/
timing files advanced the native baseline to150files/119842827bytes, accepted
only as the input baseline for future work after independent reconciliation;
all other146 files/native objects/libraries are unchanged.
Distinct inspector50/artifact215 then passed real signature/manifest/ABI
verification, bounded ZIP CRC, all15 native source/AAR-to-merged and
stripped-to-packaged comparisons, and packaged notices comparison. Full
independent retirement and unchanged source/native bookends completed within
11.648seconds of the original240second anchor. The package supplemental and
reconciliation reports remain false and unchanged.
**The new APK is inspected but not installed or runtime-qualified**; sample-zero
mapping, AV synchronization and the remaining acceptance gates are still open.

### Historical lifecycle01 and failed41 snapshot

Current autonomous work is reconciled in the
[24-item camera backlog](docs/CAMERA_BACKLOG.md). **The preceding installation was
canonical27235, internal revision `lifecycle01`**, APK SHA256
`52e337a3d73dd833164edb0ceef0a21d1d0d26edad5256a08f6ff9c1d58854e6`.
It was updated in place with the original signer, UID10194, six permission
grants and all373 preinstall user-data/media hashes unchanged. The earlier
27235 candidate was also installed and exercised, not merely compiled.
Both native ABIs and15 packaged native entries/notices were independently
verified; full117-class app regressions report `OK (988 tests)`.

On2026-11-10 the user explicitly authorized the required test-phone work.
All five redundant test packages were then removed for user0 after fresh
identity/idle/writer checks and verified data preservation. The379 original
canonical records remained unchanged;11 unique legacy files (43472bytes),
including old preference XML, were imported into inactive `files/PreservedImports`
storage without overwriting current settings. All390 resulting records were
verified against the phone after removal, with the canonical APK, signer,
UID10194 and six grants unchanged. Only the canonical camera and separate gallery
launch entries remain. Latest preservation:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261110-retire01-postimport/manifest.json`.
This closes test-package retirement, not the pending camera-source delivery.

The actual RAW-derived APV camera path now passes normal Stop and Home-exit
mechanical acceptance on this installed revision, producing52 and7 encoded
frames respectively, with camera/audio released, all seven original preference
files restored and thermal status0. The earlier Home failure exposed an
unmatched tail after metadata admission closed; retirement now explicitly
counts/discards only such unencoded tail frames, while live missing metadata
and empty output still fail. Retained normal/Home output now independently
decodes as59 actual APV10-bit4:2:2 frames and23 FLAC blocks (129600 samples
per channel), with exact container-packet/decoded-frame timestamps. The
decoder's display hashes include the container's90-degree rotation; they are
not untransformed coded-pixel hashes. Optical/color precision, fixed30fps
throughput, common-origin audio/video synchronization and app-managed/GPU
memory qualification remain open.
The internal `apv720` output remains unadvertised.

A separate actual invalid-start check found a stale "Stop recording" shutter
after a rejected APV configuration. An already-retired RAW owner can bypass
controller flag reset. A source correction and deterministic controller
regression are now added and raw Gradle compilation succeeded, but **the guarded
compile did not qualify; the correction is not exercised or delivered**.
The backlog now has11 bounded complete items,12 physical/vendor/provenance
gates and one active APV integration item. The authoritative generated
baseline is150files/119842453bytes after qualified package36 and inspector41.
New recordings are retained;373 files were preserved before this delivery,
and all379 current files are now preserved after the acceptance recordings.
Earlier compile admissions were denied by a competing Gradle build and the
unchanged24GiB RAM floor. A later explicitly allocated compile41/artifact194
ran once: Gradle compiled the app/regression classes successfully in44seconds,
but the outer controller failed its terminal unit-binding observation and
returned1. It remains failed/unqualified. Independent verification confirmed
full unit/cgroup/PID retirement and unchanged inputs/native baseline within
75.090seconds, and the host interval was handed back. A reproduced terminal
transition now has a bounded source correction; the retained actual failure
does not identify which binding operand changed. No retry is authorized by the
spent interval, and no new suite, package or camera-source delivery occurred.
Retained normal03 output measures22.09fps, not30fps. Source-only timing and
admission-drop diagnostics now distinguish writer queuing/metadata wait,
upload/setup, color/submission and codec drain; CPU wall times do not claim
GPU execution durations. These additions share that raw compilation evidence,
not guarded qualification or delivery.
The internal APV route now also selects three ImageReader acquisition slots
(two writer-held images plus one callback slot) instead of inheriting the
16-slot RAW pool. Other RAW containers retain their existing capacity. This
source change and its regression also have only raw compilation evidence; this
does not establish a
total driver/GPU allocation bound or the additional128MiB acceptance gate.
The one released decoder-only host interval qualified and fully retired
within9.526seconds; it did not authorize compilation or installation. Its
90kHz framehash clock avoids the earlier default frame-rate quantization.
Subsequent checks must explicitly disable decoder autorotation for coded-domain
pixel hashes. Gyro sidecars have finite monotonic samples but begin20.75/27.52ms
after the first video frame; first-frame coverage is not qualified. The13
prebuilt archives now have all562 ELF members/architectures/compiler comments
inspected, but compiler identity does not establish source/options/license closure.
The later authorized test-package retirement above retained all inventoried
user files; it did not deploy the pending camera source changes. Its documentation
refresh makes the previously prepared unspent compile190/decoder191 source freezes
stale. Do not execute those artifacts; qualify fresh exact bindings without
relaxing any resource, ownership or retirement guard. Compile194 is now spent
and unqualified; decoder195 is source-stale after the monitor correction.
Neither may be executed again or promoted. The next actual990-test suite,
packaging and preserve-data update remain separately gated.

The sections below retain historical27234/candidate execution evidence, not
the current installation or acceptance state.

### Historical27234 and initial27235 evidence

Canonical27234 was built,
independently verified and installed in place. Both native ABIs, canonical
Java/resources and APK packaging qualified under the retained resource,
identity, source and retirement guards. Exact-owned frozen observation resolved
the previous build-observation obstacle without accepting unreadable identities.
Canonical27233 added bounded normal RAW Stop draining: image admission
closes first, while exact owned sequence completion retains the final results
before writer retirement. Canonical compilation/resources and63 RAW regressions
passed. Canonical27234 packaging and independent signature/manifest inspection
also qualified. It is installed in place with unchanged signer, UID,
permissions and360 preinstall data hashes. Real normal-shutter Stops have
83/83 exact metadata matches on27233 and71/71 on27234, including the final
frames; their containers, audio/gyro indexes and footers match. Independent
canonical decoding now verifies1157 retained RAW frames, including a further
27234 lifecycle-ended capture with65/65 exact metadata matches. Its original
observer failed on non-UTF8 system-log bytes; independent preserved-data,
decoder and ownership-release checks are separate evidence, not a repaired
observer receipt or universal race proof.
The user's single-camera-launcher request and startup configuration-error report
are separate tracked items. The obsolete27212 `videotest` entry reproduced
camera6 stream-configuration failure; it is now reversibly user-disabled,
with all54 data files unchanged. Only the canonical camera and separate gallery
launchers remain; repeated ordinary starts reuse one camera task without that
failure. No package or user data was removed. A stale RAW REC badge observed
after Stop is corrected in installed27234, with85 passing combined RAW/UI
regressions and actual badge absence immediately after Stop and after late
stats. Three fresh ordinary launches reused one task without configuration
failure. The fresh default app selection reports JUnit `OK (973 tests)`, zero
failures, with the existing descriptor-variant assumption gates retained.
A current one-minute8K capture independently decoded2941 HEVC video frames
and2797 AAC frames. Exact source/decoded timestamp lists match without gaps or
duplicates; observed cadence is49.339fps, not proof of exact native50fps.
Six further launch/Fn/Home/sleep cycles released camera/microphone each time;
sampled memory was stable and thermal status remained0 during recording.
All364 current data/media files are preserved; all seven original preference
hashes match. The phone is Dozing with camera/microphone ownership released.
Ten of24 items are complete for their bounded demonstrated behavior; thirteen
remain behind explicit physical, vendor, provenance or removal gates, and
RAW-derived APV camera integration is active unfinished software work.
The backlog was not complete. The deployed27234 APK and eight consumed host
decoder binaries were removed after use; source/evidence, native generated
baseline and every user recording remain.
The maintained [codec diagnostic](tools/diagnostics/CodecCapabilitiesProbe.java)
now has an exact RGB10_A2 EGL alternative. Two bounded handset probes produced
60 independently decoded APV 10-bit4:2:2 frames with vertical chroma
alternation. This proves a synthetic encoder-input route, not a camera
backend or lossless precision. No APV camera backend is in installed27234.
The source candidate now connects exact-result RAW calibration and a direct
RAW16/RGB10_A2 APV writer to the canonical RAW saver. It is not exposed as a
qualified recording option. Fresh guarded execution passed98 combined RAW/APV
regressions and all117 canonical app test classes, reporting JUnit
`OK (986 tests)` with existing assumption gates retained. This is host
integration evidence, not camera/GPU acceptance. Candidate27235 is now
packaged and independently inspected but not installed; actual
camera-output/color/precision checks remain unfinished. Both native graphs now
select27235, and CMake tracks `version.properties` as a reconfiguration
dependency. Exact readable Java-FORK/native-query
roles now pass the complete controller regressions, without identity fallback.
Configure28 exposed a generation-phase guard that required Ninja files before
CMake wrote them. The corrected shared source binding passes153 full controller
cases, including both ABI/language/working-directory rereads and denial of
premature compilation. Configure29 progressed to the standard C++ ABI linker,
then denied its exact static-library selection flags. Both failed windows fully
retired with matching inputs. The retained normal-generated baseline is
150files/119842171bytes after qualified package32. Configure30 completed
both ABIs normally with every mandatory guard, matching emitted finalization,
caller/client/service0 and independent full retirement. Native31 built
all41 declared original both-ABI objects/shared outputs
with matching guards/completion/caller0 and full retirement. Java/resources
and package32 completed all76 Java/resources/package tasks with normal0 and
matching guards/completion/full retirement. Independent inspector37 returned
command0 but failed its retirement-freeze guard; that result remains
unqualified. The maintained terminal-only correction permits a failed freeze
command only after the existing bound-pidfd, absent-cgroup, absent-known-PIDs
and twice-inactive-unit retirement proof; unreadable live identity still denies.
All57 complete-entrypoint cases passed. Fresh inspector38 qualified with
actual caller/client/service0, matching emitted completion, unchanged inputs
and full retirement within8.277seconds. The APK has the original signer, both
ABIs,15 exact native entries/source proofs, valid ZIP CRC and exact notice
bytes. Packaging and inspection alone are not APV camera acceptance.
Installed27234 and every user recording remain unchanged.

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

## Preceding canonical test build: 27232

The canonical debug27232 APK was built from the maintained app with both
original native ABIs. The guarded native, Java/resources and packaging stages
returned actual service/client/caller0 with all mandatory guards and full
owned retirement. The initial packaging attempt rejected the exact installed
`llvm-strip`/`llvm-objcopy` alias; it remains failed. A distinct stage bound that
alias's full argv, input hashes, environment and canonical app working directory,
then packaged successfully. No generic process allowance was broadened.

Independent signature/manifest inspection and complete ZIP CRC/native-library
comparison passed. `adb install -r` retained the original signer, UID10194,
permission grants and all354 preinstall data hashes before first launch.
The candidate SHA256 is
`5f15940832b6948c3cc5ac5a25aeea8cb8a5ea2729569edf84cb57cc3ddc060d`.
No installed-binary backup, data reset or package removal was used.

Actual RAW recordings produced870 lifecycle-stop frames and68 normal-shutter
Stop frames. All item boundaries, frame/audio/gyro indexes and final footers
match; exact sensor-result timestamps match869/870 and67/68 frames respectively,
versus0/856 in the previous release. Both recordings are about29.9fps, with
embedded stereo PCM and gyro. The last frame in each retains a clearly flagged
startup fallback during retirement; complete final-frame metadata remains
unfinished. These inspections are not pixel decoding of the new938 frames.
The first recording's accessibility-idle observer failed; Home retired it.
The second used live frame logs, normal shutter Stop and unconditional
Home/sleep cleanup. Encoded Video8K50 was restored, camera clients are empty
and sampled thermal status is0.

All356 current data/media files, including both new captures, have verified
preserved copies. The authoritative normal-generated native baseline is
150files/119875140bytes; earlier partial baselines are historical.
Fresh combined-release regressions, final-frame metadata and the physical,
vendor, camera422 and provenance gates remain separate unfinished work.

### Preceding canonical test build: 27231

Canonical debug 27231 (0.97) was installed in the existing package and retained
the combined preview, AF-zone, Auto/manual and mode-restoration work below.
Continuous-video taps now release a previous AF lock and move the focus region
without sending the START that would lock continuous AF again. Still-photo
tap acquisition retains its acknowledged sequence. A small shared
`AutoFocusStateLabel` module keeps both focus displays consistent: passive
continuous focus says FOCUS, not LOCK. This changes neither lens motor speed
nor hardware tracking capability.

All 215 focused combined AF/manual/subject/interval/RAW-owner/renderer
regressions passed before installation. The subsequent full default app and
library suites now pass: 964 cases, zero failures/errors, with 16 intentionally
variant-gated descriptor cases skipped. The app suite also passed a forced
repeat. The diagnostic host-test variant separately passed 19 cases, with its
ordinary-build rejection case intentionally skipped. Another 144 regressions
passed with startup batching and timing enabled.

The earlier broad-suite failures were repaired in the fixtures, not bypassed
in production: accepted main callbacks now drain, worker-thread static mocks
and resource keys are explicit, and UI expectations retain the existing
interval guards and two-family picker. RAW writer mocks are configured before
their worker starts. The app test heap is 1 GiB after the original 512 MiB heap
was measured thrashing in full GC. These follow-up changes affect host tests
only; the installed runtime remains 27231.

Bounded real-handset checks produced decodable JPEGs on all four rear lens
choices, one Night-path JPEG and an automatically completed two-image Photo
interval. Moving the actual focus dial entered MF; A restored Auto. Small
and wide AF zones applied through Fn and the original area/interval settings
were restored. Both Photo and Video restored across in-place updates/launches.
A final short recording on 27231 produced 7680x4320 HEVC 8-bit 4:2:0,
245 frames over 4.910 seconds (about 49.9 fps), with AAC audio; every video/audio
frame decoded without errors. A tap during recording did not leave the UI in
a recording state after normal Stop. These are bounded output checks, not
proof of native sensor cadence, optical focus accuracy or sustained 8K support.

The original signer, UID10194, permission grants and all 349 preinstall
settings/data/media hashes were retained. No binary backup was made. New
test captures remain on the handset and in verified data preservation.
The phone is left asleep with no active camera client. Screen use was bounded
to actual UI/capture checks; no device timeout setting was changed.

The follow-up campaign also independently decoded 856 actual MCRAW frames from
normal-shutter and lifecycle-stop recordings, with matching PCM/gyro indexes and
final footers. Live inspection confirmed retired owners with no retained writer,
images, executors or microphone resources. An actual eight-frame Night burst
merged and saved a decodable JPEG. A one-minute 8K trial produced 2,986 decoded
video frames plus audio, with strictly increasing source timestamps and thermal
status zero; six launch/Fn/Home/sleep cycles released the camera each time.
These are bounded runtime results, not optical-quality or hours-long acceptance.

Subsequent header/JSON inspection found unmatched recording-start metadata in
all 856 RAW frames. Container/frame decoding does not establish per-frame
exposure, ISO or white-balance accuracy. A bounded asynchronous metadata handoff
correction and saver-to-writer regressions are now in source. All 48 selected
RAW start/drain/controller regressions passed, including three new metadata
cases. At that stage it had not been packaged or qualified through a real
recording. The27232 deployment and actual match ratios above supersede that
installation status, not the historical results.

Face/eye controls were exercised on an eligible 1x route after explicitly
selecting EIS/OIS off. The actual scene is an occluded, featureless close surface:
there is no visible face, detail target or distant reference, and remote input
cannot physically reposition the phone. Optical uprightness, moving-subject/eye
accuracy, per-lens infinity, Night detail/ghosting and stabilization effectiveness
therefore remain physically blocked. All original preference values/types were
restored, all 354 current settings/data/media files were verified preserved, and
the phone remains asleep.

Physical AF-speed control and genuine O-Log2 still lack a verified vendor
contract. Native 4:2:2 input is absent from all seven HAL stream maps. Android's
software APV encoder does advertise P210/4:2:2, but is limited to 1920-wide output
on this phone and cannot recover chroma from the existing 4:2:0 camera path.
These features are not implemented or claimed complete. The
[17-item backlog reconciliation](docs/CAMERA_HANDOFF.md#autonomous-backlog-reconciliation-after-27231)
separates delivered behavior from physical and backend blockers.

### Preceding combined test build: 27229

Canonical debug 27229 (0.97) was installed on the PMA110 as
`com.particlesdevs.photoncamera`. It includes the landscape preview correction,
small/wide AF zones and an A/Auto action beside Fn. The main picker remains
Photo/Video, with advanced pipelines in Fn rather than separate Pro modes.
Moving a dial uses the existing manual state; A resets all five dials and the
backend Auto sentinels without changing the capture mode or saved configuration.
Busy/recording/retiring ownership rejects the reset before mutation.

The existing saved-mode/startup path already restores the last committed mode.
New preference-recreation and real-UI recreation regressions cover Photo, Video,
Night and RAW Video; the installed normal launch restored Video. A and Fn were
observed in the actual UI, with A reporting "Auto controls active".
All 222 focused AF/manual/mode/interval/renderer/subject regressions passed.
The normal canonical build compiled both existing native ABIs.

Installed bytes match the candidate, the signer and UID10194 are unchanged, and
all340 checked settings/data/media files retained hashes before launch. Verified
data objects were reused, with only93586 new bytes copied; no binary backup was
made. Fresh stopped-test-app ownership checks preceded the preserve-data update;
no test package was stopped, modified or removed. Ordinary launch reached
CameraActivity; no capture or recording was started. Generated build outputs
were discarded after evidence collection.

Continuous photo/video AF and tapped face/eye tracking retain their existing
capability and geometry gates. Tracking response changes software region cadence,
not lens motor speed. Upright optical preview, per-lens focus/tracking quality
and saved-output/long-run acceptance remain user handset qualification.

### Preceding landscape hotfix: 27227

Canonical debug 27227 (0.97) is now installed on the same PMA110 package and
UID. It corrects the landscape GL preview rotation sign and the corresponding
ordinary tap-focus display conversion; saved-output rotation is unchanged.
A real-renderer regression reproduced screen-top sampling sensor-bottom before
the fix. After the correction, 66 focused renderer/layout/lifecycle/touch/subject
regressions passed. Installed bytes match the candidate and all 340 checked
settings/private-data/shared-media files retained their hashes before launch,
with the same signer and no binary backups. The launcher reached CameraActivity.
User-visible uprightness and optical focus on the handset still need confirmation.

The next AF source revision adds small and wide center zones beside the existing
center/three-region policies, with saved preferences and lens-capability checks.
Continuous photo/video AF and tapped face/eye tracking already use the existing
focus stack. Tracking response controls software region cadence, not lens motor
speed. The additions passed 102 focused canonical AF/UI/manual/subject/preview
regressions with no failures, errors or skips. They were not in installed27227.
Interim27228 assembled with the same signer but was not installed while a
separate video-test package was reconnecting camera6. The combined installed
27229 revision supersedes that candidate; optical qualification remains pending.

### Preceding canonical build: 27226

Canonical debug 27226 (0.97), built from local `dev` at `b9e753f5`, is installed
on the OPPO PMA110 as `com.particlesdevs.photoncamera`. The normal Gradle build
compiled both original native ABIs. Before the version-only packaging rebuild,
99 focused interval/controller/saver, manual-focus, subject-AF, Night and RAW-owner
regressions passed with zero failures, errors or skips.

The installed APK matches the candidate byte-for-byte and retains the original
signer and app UID. All 339 checked settings/private-data/shared-media files
retained their hashes after installation, before launch. Existing verified data
copies were reused; no build or installed-binary backup was made. Live ownership
inspection before stopping the old process found no recording, RAW writer,
pending writes or still processing, rather than inferring idle from Home alone.

A bounded ordinary launcher smoke reached CameraActivity and opened rear camera
2. No still or recording was started. This is installation/launch evidence, not
saved-output, optical, interval, Night, sustained-performance or whole-camera
acceptance. User handset testing of the combined implementation remains pending.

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

## Foreground interval still sequences (host-tested candidate)

This later source work is separate from accepted 27225; its new controls and
tests are now built and included in installed 27226. Focused host checks passed;
actual interval capture/output and handset behavior remain unqualified.
Sequence defaults to Off (one ordinary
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
sequence through the real controller entry point. That regression passed in the
99-case focused run for the combined source packaged as canonical 27226.
The user explicitly lifted the camera build/test hold and authorized the
preserve-data update; this does not authorize unrelated cleanup or qualification.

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
  --expect-chroma 4:2:0 --expect-transfer hlg --expect-color-range limited --require-audio \
  --expect-audio-channels 2 --expect-audio-sample-rate 48000
```

Use the actual requested FPS, transfer (`sdr`, `hlg`, or `pq`) and color
range (`limited` or `full`) when they are part of the capture contract.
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

For an already completed decode, inspect five-second video-payload bitrate
windows without another capture or full decode:

```sh
python3 tools/video-lab/bitrate.py --analysis new-report-dir/report.json \
  --output new-bitrate-report-dir
```

This verifies the recording hash and packet timestamps against every decoded
frame. Packet fields and decoded PTS must be exact integers; fractional/bool
evidence is rejected with a failure receipt rather than truncated.
Whole packet bytes are assigned by presentation timestamp, including
partial final windows and empty windows; this is not network throughput.
Reports distinguish startup bursts from sustained variation but do not infer
effective encoder rate-control mode, clamping or fallback. Retained548 checks
fifteen real endpoint clips:3x15M HLG/PQ exceed the request in every interior
five-second window, not only startup; requested200M SDR10 remains around180M.
Exact requests and recorder metrics are not exact-output conformance.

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
