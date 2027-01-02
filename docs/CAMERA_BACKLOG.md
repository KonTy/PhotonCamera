# Canonical camera backlog

The front camera is not a goal (user, 2026-12-23): it is off the todo list and
the release tests. Start the tests on a rear lens.

## Release tests (run all before every release; fix every failure)

With the phone unlocked, in a lit room, facing something a few metres away
(the 9.8x lens cannot focus closer than about 1.2 m):

1. `scripts/handset-matrix.py` with `zoom`, `video`, `modes`, `slowmo`, `photo`
   and `stability`, one at a time. `zoom` covers lens taps during recording in
   every main format, rapid taps, stopping and starting mid-glide, the lens
   highlight, zoom pull through every lens, and the Concert preset.
2. `scripts/handset-chaos.py storm`, then `chaos 25 <seed>` (includes zoom pull).
3. `scripts/handset-perf.py`: start time, shot and take latency, long takes, memory and heat.
4. `scripts/handset-flow.py 8`: Video, Photo with another resolution, back to Video; same setup, playable take.
5. `scripts/handset-modes.py`: every mode to every other mode, each ordered pair.
6. `scripts/handset-rates.py`: 8K60 and 8K30 selectable and recorded on every rear lens.
7. `scripts/handset-lockswipe.py`: screen off and on, upright swipe leaves the lock screen camera; never ends a take.
8. `scripts/handset-pullpanel.py`: zoom pull panel opens clear of the edge, drags and is remembered.

Every test take is verified and then deleted, on the phone and on the computer
(AGENTS.md, "Test media").

A lens starting up may hold one frame for up to 0.3 s. Anything longer fails.

## Next after everything is fixed and tested: deep-sky stacking (user, 2026-12-31)

Night-sky photography that stacks hundreds to thousands of frames to remove
noise and gather more light, to show faint stars and the Milky Way. Start this
only once the open fixes and release tests are done. Points to settle then: star
alignment between frames (the sky moves), keeping the foreground sharp,
hot-pixel and dark-frame removal, satellite and aircraft trail rejection, and
heat, storage and battery over a long capture. It needs a tripod and a clear,
dark sky to test. `docs/NIGHT_MERGE.md` describes the current merge.

## Open from the mode permutation run (2026-12-27)

- A Super Steady render killed with the app leaves a 0-byte file in DCIM/Camera.
- One Video take right after Concert Tripod was all black; not reproduced.

## Open from the dark-room photo run (2026-12-22, 0.3 lux)

- One Night 1x shot failed with "HdrX Processing Failed" (first Night shot after
  Photo 200 MP); 8 retries of the same sequence succeeded. Cause unknown.
- 7 of 10 quick taps saved (8 of 10 in daylight).
- Picture quality of today's merge changes is unjudged: rerun
  `scripts/handset-matrix.py photo` in a lit room before merging to master.
- The 3x FORMAT chip can read RAW while 50 MP saves JPEG.

## Camera provider crash on 3x 201 MP (2026-12-22)

`CamX::CAFDIOUtil::GetData` (flicker detection, `camera.qcom.core.so` from global
16.0.9.403) reads freed memory. It fires whenever a session with the 3x
16384x12288 RAW output opens on a provider that has already run a session: 16 of
16 opens. 3x at 12.5 MP or 50 MP, and 200 MP on the main lens, did not crash.
The app now replaces that one mode with 50 MP on the 3x lens.

Tried and rejected: `disableAFDStatsProcessing=TRUE` in camxoverridesettings
(same crash); skipping the input with a one-instruction patch (every lens then
crashed inside `com.qti.stats.afd.so`). Both were temporary bind mounts.

To restore 201 MP on 3x, the driver needs a real fix, or the app must open that
output only on a fresh provider.

## Design rule: never block the shutter (2026-12-22)

Saving, processing and video finalizing happen in the background and silently.
The next photo or recording is accepted at once. A tap is never dropped without
notice; only a failure, or a full queue, is shown. Queued work must survive
leaving the app.

Priority: never losing footage and never crashing come before speed. Where
background saving would risk either, waiting is correct, shown on the shutter.

Measured on the PMA110 main lens, tap to file on disk: 12.5 MP RAW 0.2-0.4 s,
12.5 MP JPEG 0.9-1.1 s, 50 MP JPEG 3.6-3.8 s, 200 MP DNG 3.2-3.4 s. Video stop
to file closed: about 0.65 s at 1080p30, 4K30 and 8K30 (H.265 10-bit).

Known violations:

- Maximum-resolution and Ultra HDR photos refuse the shutter while the previous
  one saves (`captureStillPictureOwned`, "Saving previous photo").
- `recorder.stop()` runs in the stop path with a finalizing banner, holding off
  the next action.
- RAW video stop shows a saving notice.
- 10 quick taps saved 8 photos; the other 2 were dropped silently.
- Not yet checked: Night processing, panorama and slow-motion finalizing.

## Open from concert feedback (2026-12-22)

Handset checks live in `scripts/handset-matrix.py`; rerun them after capture changes.

The goal is a professional camera app whose results match or beat any other.

1. **Night and bracketed stills must not blur or ghost.** A Samsung A26 merges
   moving night scenes better than we do. Needs per-frame alignment, motion
   rejection (keep one frame where something moved), short per-frame exposures
   and a shorter capture interval (hi-res bracket frames are at least 100 ms
   apart today). Compare the same moving scene against the A26.
2. **Faster shutter for moving people in Photo** (at least 1/250, ISO on auto).
   Needs preview motion detection that separates subject from camera motion;
   test with a moving subject. Today the single shot uses the preview exposure
   (often 1/40 to 1/60 indoors).
3. **Investigate video colour: camera RAW vs log vs Rec.709.** Check for a real
   vendor log profile first; a simulated log must be 10-bit and cannot recover
   clipped highlights. Would be a COLOR chip in Video.
   First look (2026-12-22): PMA110 advertises session keys
   `com.oplus log.video.mode`, `movie.log.enable`, `custom.gamma.enable` and
   `customize.lut.file.name`. Values and visible effect are untested.

**Provider-containment blocker 2026-11-19:** release27303 is installed with the
original signer and SHA256
`5c74737aab3fd8e5a14617b9f13253ed4c7d97f4de4e3db4d8d1a0c93a10d028`.
Its bounded RAW-less fallback and AF_OFF session/preview/still policy are
integrated and host-tested, but the live OPPO vendor provider SIGSEGVs in
`libOplusPDCore.so`/`camPDInit` during both the initial configure and the
subsequent one-surface retry despite AF_OFF/no AF regions. No preview frame or
photo completed. The provider-level failure is now a hard external gate;
27303 is installed evidence, not an accepted runtime fix.

**One-reboot stock discriminator:** the normal reboot left Photon27303
installed at the same UID/hash/first-install time. Stock Aperture connected
camera0 and triggered the same vendor `camPDInit` null dereference, so this is
not Photon stream, RAW, AF mode or request policy. Photon was deliberately not
launched in the failed-stock branch. OS/vendor PDAF tuning/provider repair owns
the next step; no additional app-side camera loop is admitted.

**Camera3 alternate-route pass:** the broken camera2 path remains excluded. A
bounded27303 run directly opened persisted rear ultra-wide camera3/0.593x,
kept one live client for30s of Video preview and a Photo reconfiguration, then
completed one8-frame RAW burst/HDRX JPEG. Exact output
`IMG_20261120_100244.jpg` is5,305,940bytes,4096×3072 and SHA256
`af5dbd9f0f3ec68902f176759ca4e46ca626b848a202f63fa546a6071b2dfe1e`; provider/
cameraserver stayed alive and client retirement was clean. Pre-test preferences
were restored exactly and the OLED was slept. Record this as a narrow camera3
pass, not main-camera2 or image-wide provider acceptance.

**Current coordinated run 2026-11-19:** both-ABI27291 is installed on the OPPO
with the original signer/UID and1,132 JVM cases passing. Fresh real-app checks
re-admit Photo/Video process-death persistence, manual focus3.00 to global Auto,
Small/Wide/legacy AF policy, an exact preview-tap Camera2 region, all four rear
still lenses, HEVC/AAC at15M and50M, 187-frame MediaCinemaRAW/PCM/gyro decode and
normal Home/state restoration. The preservation wrapper now has a
copy-on-`EXDEV` fallback with3 focused host regressions;177 host tests and
192 native format plus264 Java-geometry controls pass. The historical endurance
fixture's retained report is still valid, but its raw `capture.json` was not in
the selected migration and therefore its unit reconciler cannot be freshly run.

Current cleanup baseline
`device-data-20261119-27291-generated-video-cleanup-postqa` holds487 records.
Exactly2 MP4 plus1 MCRAW current-run outputs/1,152,996,712bytes were removed
after independent off-device hash and writer-retirement checks. All retained
prior objects, all4 new JPEG stills and132 unproven videos remain. Physical
moving/face/eye/distant/upright/stabilization targets, authenticated PDAF use,
rear genuine HFR, safe actuator control, O-Log2, APV effective
precision/physical sync, native-input producer/license closure and permanent
charging repair remain unfinished rather than silently passed.

**APV item17 update2026-11-19:** installed27291 completed one sixty-second
P210 real-app control through the maintained four-file APV path. Full decode
produced1,802/1,802 APV frames at1280x720,10-bit4:2:2 BT.709,97.709268Mbit/s,
plus2,901,120 stereo48kHz16-bit FLAC PCM samples and24,346 gyro rows. PTS
remained strictly increasing, but measured cadence was29.866048fps with four
estimated missing intervals; the owned summary retained one not-ready drop and
four queue-full drops, zero failed drops. This is a bounded decode/format pass
and a timing/no-drop failure, not sustained30fps or physical drop proof. The
clock sidecar retained `fileSampleZeroMappingVerified=false` and
`audioVideoSynchronizationQualified=false`, so AV sync, source precision,
GPU/effective precision and combined128MiB remain open. The four exact files/
751,236,800bytes were removed only after independent hash preservation.
`device-data-20261119-27291-apv-p210-final-exact-postqa` again holds487
records, with global and per-lens APV keys restored exactly.

**Native provenance follow-up for item21:** current host audit binds13 native
archives,562/562 ELF members, AArch64/ARM only, all4 CMake-pinned source
headers and29 ncnn headers/ABI. The two ncnn header differences are explicit
ABI outputs. Halide Clang21.1.1 and ncnn/glslang Android Clang18.0.2 are
present; zero standalone dependency license files were found and the notice
asset remains intentionally limited to4 source headers. Fourteen NDK/OpenMP
candidates were hashed, but build-selected OpenMP identity, complete producer
recipes/options and transitive licenses remain missing. Evidence:
`27291-native-input-audit.json`, SHA256
`12089e395e43c46eea58a1a12ee1c2e92a08f78ae22c8a06141d28bc43d0a6ad`.

**Integrated item21 closure pass:** `app/build.gradle` now pins NDK
`27.0.12077973`; CMake pins all13 repository archives and both exact static
OpenMP archives before configuration. Fresh both-ABI CMake configure/link
passes13 shared libraries (7AArch64/6ARM), generated Ninja rules bind exact
OpenMP/ncnn/glslang/Halide inputs, and all13 ELF files lack `DT_NEEDED`
`libomp.so`/`libc++_shared.so`, proving static runtime binding for this build.
The source-bound manifest
`docs/evidence/camera-20261119-native-provenance.json` records producer roots,
NDK mismatch (ncnn/glslang27.1 producer versus NDK27.0 consumer), ABI options,
compiler revisions and exact license bytes. The2026-11-20 upstream follow-up
matches all25 non-generated ncnn public headers in each ABI to
`ed9466b4281b97fd36bbfbfd0801b0c3368f2a35`, which pins glslang
`780b6a209132dc74e99458f62ebe5fa7e57c41cf`; four installed headers are
generated/export outputs. Retained Halide runtime/buffer headers are
byte-identical to v21.0.0 target
`b629c80de18f1534ec71fddd8b567aa7027a0876`. Complete producer caches, the
alignment-generator recipe and per-object notice attribution remain partial;
the public-header snapshot matches do not prove every compiled object's origin.
Release27305 additionally packages exact ncnn, glslang and Halide upstream
license files; their three APK-extracted hashes match the retained source
manifest. Component notice completeness is now closed at the asset level,
while producer/AOT object provenance remains open.

**Host-only27292 integration:** the item18 metadata-source source fix and
item21 native pins are included in one original-signer dual-ABI APK captured
in the Library but not installed. SHA256
`4fa55d65932c225ae4bd9236d516d328c212bd5f77b6b3568712eae65e2652cb`;
1,132 JVM cases pass, ZIP/signature/notice checks pass and all15 native
hashes equal the deployed27291 payload. No phone action or new runtime
acceptance follows from this intermediate build.

**Human/face AF and astrophotography source pass2026-11-19:** item7 now has
explicit opt-in `AUTO_FACE`/`AUTO_EYE` policies layered on transient Camera2
face geometry. Auto acquisition/reacquisition requires exactly one valid,
unambiguous face; multiple faces remain unclaimed, selection expires after500ms,
and all existing continuous-AF/owner/geometry/OIS/EIS gates remain. No identity,
enrollment, cloud upload or persistent face template is created. Item11 now has
an OFF-by-default Night+detected-tripod Astro control: a500-rule focal-length
ceiling, clamped to0.1-30s and the sensor-advertised maximum, preserving the
existing two-second-oriented tripod curve when OFF. Both paths are integrated
and covered by real UI policy/processor tests; physical face tracking,
optical AF, stars, sky exposure, thermal, trails and guided tracking remain
unqualified. Installed27293 has the exact normal-Stop MCRAW proof:187/187 exact;
its Home trial has186 exact plus final frame187 explicitly parameter-sourced,
so item18 remains partial rather than claiming universal final-frame metadata.
Fresh27294 is an original-signer intermediate with1,143 JVM cases, not deployed.

**APV/HDR/HFR source-provenance continuation2026-11-19:** item17 now admits
bounded APV startup Images behind encoder initialization, uses one monotonic
bounded exact-result monitor wait, and samples the AudioRecord boot-time clock
before the first PCM read. A timestamp exception, failed worker or incomplete
retirement cannot report verified file sample zero. Item27 constrained-HFR
submission now fails before `setRepeatingBurst` unless the recorder target,
request batch, session and current owned attempt all agree; sequence callbacks
cannot bind an unproven same-device session. Items28/30 now source a normal HDR
profile only from the exact opened camera and accept only the requested HLG/PQ
profile, never another 10-bit transfer or unidentified cached characteristics.
Original-signer dual-ABI27295 was installed in place with SHA256
`ca1e6b8a7b888a62ca9934274131cfabe31532de9fa3206d53e6de916ff27a2a`;
all15 native members match the preceding installed27293,1,153 JVM cases pass
(16skips) and87 video-host cases pass. UID10194, the original signer and grants
remain unchanged; the app has no active process/camera client and retained app
data is present. The OPPO lock screen still blocks any fresh real-app
qualification, so items17/27/28/30 remain physically/effectively partial.

**APV retirement continuation2026-11-19:** the sample-zero claim now requires
actual PCM frames in the completed file. APV stop retirement marks only
already-admitted image timestamps eligible for late exact results, keeps that
bounded admission open through the existing per-frame deadline, removes each
pending token on every success/rejection path, and cancels unmatched retirement
tails without encoding fallback metadata or failing otherwise valid output.
Fresh original-signer dual-ABI27296 is Library-only with SHA256
`13fe31233529f2f1f9681b4602ddf53e11ae9052421614fe89160330c9f241d7`;
1,155 JVM cases pass (16skips),87 video-host cases pass, and all15 native
members are present for both ABIs. No ADB was used; installed27295 is retained.

**RAW retry-recovery continuation2026-11-19:** `finalizationFailure` is now a
recording-local value: a new RAW start is admitted only after the prior writer/
encode executors and retirement state are gone, then clears only the prior
terminal error. A reused processor can therefore complete a fresh DNG/MCRAW/APV
recording instead of inheriting an already-retired failure; a focused start/end
reuse regression passes. Fresh original-signer dual-ABI27297 is Library-only,
SHA256
`a6261e15b40825434f9d8b82efef8092df540352b4072943a5f9d20b37c67bd0`.
All1,156 JVM cases pass (16skips),87 video-host cases pass and no ADB/device
action occurred; installed27295 remains current.

**Release regression compatibility continuation2026-11-19:** item20's four
release-only host failures were two test-variant issues, not camera runtime
failures: one assertion incorrectly required `BUILD_TYPE=debug`, and three
fixtures loaded circularbar manual-model/knob classes after library R8 had
removed their original names. The fix removes only the variant-specific
assertion and preserves the manual-model/`KnobItemInfo` API plus the tested
touch-state member at the library/test boundary. Full debug and release suites now each pass1,156 JVM cases
with16configured skips and zero failures/errors;87 video-host cases pass.
Original-signer minified/non-debuggable release27299 is Library-only, SHA256
`4fe661e5f3ab0a60550b73ae846fde431017638b017e17de8c1c7e66b7dc8f99`;
all15 native JNI entry sets match the debug build. No ADB/device action
occurred;27298 remains preserved superseded admission evidence.

**APV post-write clock continuation2026-11-19:** item17 now degrades only the
clock evidence when `AudioRecord.getTimestamp` throws after PCM has been written.
The poll is counted unavailable, hardware anchors remain absent and completed
FLAC data is not converted into a recording failure. A focused debug/release
regression passes. Integrated release27300 is Library-only, original-signer,
63,026,424bytes and SHA256
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`.
Debug/release full suites each pass1,157 JVM cases (16skips),87 host cases
pass,15JNI entry sets match debug, and the image intents/package/ABIs are
unchanged. Releases27298/27299 remain retained evidence; no ADB/install/media
action occurred.

**OPPO OS source-admission reconciliation:** the OPPO coordinator reports27300
as the sole canonical `OppoPhotonCamera` presigned unprivileged product APK,
with output hash
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`
and signer certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.
`OppoPhotonCameraDefaults` selects it; four launch/capture preferred intents
and all default-app checks pass. 27298 is retained as named hash/evidence
supersession only and no duplicate APK remains. No install, ADB, runtime
role/default test or media/device action occurred.

**Item28 host provenance continuation2026-11-19:** `analyze.py` now emits
only a finite1-2147Mbit/s numeric requested bitrate or explicit unknown;
`bitrate.py` revalidates retained reports before probing, emits
`requested_bitrate_known` and an observed/requested payload ratio, and always
labels the comparison `UNQUALIFIED_BY_PAYLOAD_DIAGNOSTIC`. Bool, string,
zero, negative, out-of-range, NaN and infinity values fail before packet measurement.
Focused analyzer cases and the complete90-case video-host suite pass. The same
host analyzer now accepts exact item30 limited/full color-range admission and
maps it to ffprobe `tv`/`pc`; a substitution becomes a request mismatch. This
does not alter27300/OS source or Android code, so no APK rebuild was needed.

**Item11 source-bound continuation2026-11-19:** Astro's tripod curve start is
now clamped to the same sensor-bounded trail-safe end limit, so `capStart`
cannot exceed `capEnd` even when a HAL advertises a sub-millisecond maximum.
The dedicated normal-start helper rejects invalid limits and focused debug/
release endpoint tests pass. Complete debug and release JVM matrices each
pass1,158cases (16skips), and all90 host cases pass. No APK was assembled;
27300 remains byte-identical and OS-admitted.

**Item27 terminal-sequence provenance continuation2026-11-19:** the
high-speed wrapper now stores the exact sequence ID returned from the owned
`setRepeatingBurst` submission. Completion/abort callbacks from the bound
internal session must match that ID; mismatches cannot enter cadence evidence.
If a terminal event races ahead of the return, it is queued and released only
after exact binding. Focused callback/batch regressions and the full debug/
release matrices pass1,160cases (16skips); all90 host cases pass. No APK was
assembled, so27300 remains byte-identical/OS-admitted.

**Item4 tag-less region-provenance continuation2026-11-19:** when a HAL
result omits the private tap tag, AF/AE metering now acknowledges the current
sequence only if a returned rectangle has positive intersection with the owned
tap region. Exact tags remain primary; unrelated stale or merely present
regions cannot qualify. Pure overlap and the actual private request-admission
path are covered in debug and release. Complete matrices now each
pass1,162cases (16skips), and all90 host cases pass. No APK was assembled;
27300 remains byte-identical.

**Item14 preview-ownership continuation2026-11-19:** partial preview callbacks
now require the exact current `mCaptureSession`. Total callbacks may enter
owned video cadence/qualification first, including a retiring recorder session,
but after that the superseded session cannot update preview exposure/ISO/
white-balance/flash globals, VendorTag session state, UI completion, recovery,
startup gates or subject/image admission. A focused ordinary-old-session plus
owned-video-drain pair passes; complete debug and release matrices each
pass1,164cases (16skips), and all90 host cases pass. No APK was assembled.

**Item15/17 host evidence continuation2026-11-19:** ordinary sampled
recordings now stop at the same30% battery reserve as endurance mode instead
of below30%. APV transfer validation now requires coherent
`photon-raw-av-clock-v1` evidence: exact file identities/frame count, typed
camera/source-clock comparison, first encoded timestamp/PTS, sample and channel
counts, polling/status counters, recording-failure false, explicit hardware/
shared-clock booleans, monotonic first/last hardware observations within retained
PCM and a complete exact anchor whenever sample zero is claimed. Missing,
contradictory or fabricated fields fail before pull.
All50 recorder-host tests and all91 video-host tests pass. No Android/APK/OS
bytes changed.

**Item18 exact-inspector continuation2026-11-19:** the native MCRAW host
inspector now validates each classification rather than counting flags:
matched frames must be `capture_result` with identical metadata/frame
timestamps; unmatched frames must be `recording_parameters` with an empty
metadata timestamp; absent classification is tracked explicitly. The synthetic
roundtrip writes exact metadata and runs `--inspect-exact-metadata` internally.
Fresh optimized host run passes192 format roundtrips,264 Java-geometry cases,
all9 packing modes and2/2 exact frames, with PCM/gyro/index/footer checks.
This tightens host evidence only; real Home final-frame exactness remains open.

**Item21 verifier continuation2026-11-19:** the local provenance test now
compares the exact multiset of13 repository archives plus2 ABI OpenMP hashes
against actual literal `require_native_file` declarations. Hash text in a
comment or unrelated CMake block can no longer satisfy an archive pin. All10
native-input provenance tests pass. The2026-11-20 follow-up bounds the
ncnn/glslang source-header snapshot and Halide v21 runtime headers, without
promoting that to compiled-object provenance. Release27305 packages the exact
three component license files with upstream-matching hashes. Complete
producer recipes and any required per-object notices remain missing.

**Latest closure2026-11-17:** full endurance544 native/audio decode and
independent565 reconciliation pass the bounded52-minute goal:186742 frames,
59.729950fps, nine estimated intervals (0.172721/minute), zero reliable owned
losses, continuous audio and no decoder errors. Native567 verifies every hash/PTS;
the static scene does not qualify moving-scene freezes or physical no-drop.
Original544 preservation equality failed only because the older Nov6 diagnostic
log disappeared.563 proves its873335byte content survives and all previous
photos/videos/other paths remain; it explicitly does not claim full path equality.
Fourteen focused564 cases and strict CLI negative gates pass; standard real
SDR529/HDR532 regressions566 are unchanged.483 records are independently readback
verified before cleanup. Guarded568 removes exactly one preserved test video/
70403107036bytes; independent569 verifies all482 retained record hashes unchanged,
132 unproven videos untouched and Home/camera/audio idle. Current baseline:
`camera-endurance569-post-cleanup-preservation.json`. All host evidence remains.

**Follow-on570:** fifteen retained HDR8K30 controls freshly hashed and checked
through the canonical bitrate CLI, including every packet/frame PTS.
Seven50M whole-video payloads49.775474-50.156813Mbit/s and eight200M payloads
179.412826-180.471533Mbit/s reproduce prior averages under their own denominators.
The three original200M timing failures remain false; no new handset or
encoder-policy acceptance. `camera-bitrate570-retained-hdr-controls/summary.json`
retains all measurements and the absent main HLG50M control explicitly.
Bounded endurance/cleanup and available short host checks are closed.
Remaining physical, capture, source-provenance and build/deployment gates remain
open; no useful further admitted test was identified. Stop rather than repeat
work to fill the overnight window; await HDD capacity/user resumption.

**User-directed finish/stop (2026-11-16):** close out the extreme-mode tests,
including current544 endurance analysis, restoration, independent preservation/
reconciliation and safe receipt-proven phone test-video cleanup, then stop.
Other backlog execution, builds/deployment and HDD cleanup are paused; the user
will add capacity separately. Do not bypass reserves or count a host-space stop
as a phone battery/thermal/storage limit. Unfinished items remain unfinished.

**Later08:46 unattended window:** the user requests continued safe progress for
the next4-6hours, including low-disk host-side work while current544 analysis
runs. No new captures until more storage, no deployment, HDD cleanup or reserve
bypass. Practical30-60minute clean recording may meet the user's bounded
endurance goal without exhausting resources; the actual last15minute battery
rise37.9->39.0C is not a demonstrated plateau.

**Later22:56 overnight window:** another6-8hours of useful validation and the
next short low-disk host tests, ending06:56Pacific2026-11-17. Builds/compilation
await the added HDD; no new captures, HDD cleanup or reserve bypass.
557-560 completes real analyzer/bitrate CLI and failure-receipt tests, reproduces
and fixes host evidence truncation of fractional/bool fields, passes86 video
host cases and exactly reproduces fifteen retained packet-window reports across
43829 hash-verified packet/frame joins. App/device acceptance gates are unchanged.
Follow-on562 freshly hashes and inspects seven retained50M SDR controls:
49.787430-50.243401Mbit/s, not a universal90%-of-request rule. A22tick packet/
container-duration difference in the original3x failure is explicitly
reconciled under both denominators; the wrapper's initial failed comparison
and six completed reports are retained. The3x timing failure is unchanged.

Host-only547 extends the reference muxer coalescing match to all1805 sustained
APV frames; precision/provenance gates remain open.549 freshly verifies all four
source files per control and complete wall records; RGB10 drain median38.398ms
versus sustained P2102.596ms is not GPU/codec causality or a qualified fix.
Canonical host bitrate-window tooling passes83 video-host cases548 and runs
through its real CLI on fifteen retained endpoint videos, reproducing their
preceding packet averages.3x HLG/PQ15M overshoot persists in every interior
five-second window (23.284-25.473/20.416-22.774Mbit/s), not merely startup.
Three200M SDR10 controls remain179.928-180.274Mbit/s overall. Requests/recorder
metrics match exactly; effective encoder policy remains unproved. No app build,
new capture, handset operation or safety change is implied by these host results.

Endurance552 now verifies all186742 decoded-frame PTS:3126.4215seconds
first-to-last,59.729950fps, nine estimated missing intervals (0.172721/minute)
and zero reported reliable owned-buffer losses.555 verifies continuous48kHz
stereo AAC over3126.464seconds with zero timestamp gaps/overlaps.
556 checks all52 full-minute PTS windows:59.699253-59.733259fps, without late-run
cadence deterioration. At that historical stage, native-frame checks, final reconciliation and
preservation545 were pending;563-569 above now close them with explicit
preservation exceptions. No thermal plateau or physical sync implied.

**Whole-backlog renewal (2026-11-15):** the user requests autonomous completion
of every agreed item, not only camera modes. The canonical feature register below
enumerates33 features/gates (the original30 plus verified phone-video cleanup,
continuous extreme endurance and the subsequent charging investigation).
All93 pre-existing technical tasks remain in the session tracker;94/95 track
this reconciliation and charging diagnosis. Implementation,
integration, real-app testing and deployment are separate columns; a completed
build/technical stage does not close an unfinished feature. Explicit O-Log2 and
additional4K50/cinematic-sweep deferrals remain user decisions, not passes or
silent scope expansion. Front work, firmware/security changes and speculative
vendor writes remain excluded.

**Current execution gate:** cleanup476-472 completed647 exact authorized video
removals/98534076040bytes; the independently verified post-cleanup manifest has482
records, precisely1129 minus those647 removals, every retained hash unchanged.
All132 unproven videos remain. Fresh525 removed fourteen later receipt-proven
test videos/15856303047bytes after whole-baseline, surviving host-copy/hash and
natural process-retirement checks. Independent526 verifies exactly496 minus
those14 removals, all482 retained record hashes unchanged and all132 unproven
videos untouched. Original failure evidence remains off-device. Current
post-cleanup baseline was `camera-hdr542-preservation.json`;569 above supersedes it.
Pre-reconnect observations were24%,28.6-31.1C,USB-powered,status4 NOT_CHARGING;
recordings/deployment were paused below the existing30% gate. Reconnect and
subsequent charging cleared that gate as recorded below. Every new operator
still checks current battery/thermal/storage/idle conditions; no charging-policy/
root/sysfs workaround is authorized. Untested software/runtime work remains
unfinished, not automatically blocked.
Read-only477 decoded live kernel0x200 as `NOTIFY_CHGING_OVERTIME`, alongside
`chg_en=0` and a wired disable vote. Local OEM source asserts a separate
timeout vote after its charging interval; the75% Lineage controller is not
currently holding charge. The uninterrupted USB connection is61.83hours;
source formula gives28hours for7050mAh, not exact installed-setting proof.
The user physically reconnected USB; charging status2 and rising charge counter
1514000->1532000uAh verify recovery, not a permanent fix. No safety-override/
root-ADB/firmware change was made. Source-only driver investigation completed in a
separate session, without ADB or source changes. Pre-reconnect480 showed24%,27.3C,
status4/charging state0 and declining charge counter1512000uAh.
Post-reconnect battery reached31%,CHARGING,21.7C, clearing the unchanged30%
recording floor. Bounded481 expired before its extra32% headroom, without
starting the app or recording. Serial484-486 completed the single missing
3x SDR10/8K60/200M retry and restoration/preservation485/reconciliation486.
It decodes3913frames/66.061seconds/59.218fps but fails timing with20 estimated
missing intervals; one reliable owned-buffer loss is not the encoded-loss
count. Exact graph/hash/request and independent180.186Mbit/s output verified.
Installed27287 hides that exact failure;63 targeted Fn cases487 and full488
120 classes/1130 Java cases pass, zero failures/errors,16 skips. Guarded490
checks original signer/UID/grants,15 native equalities and all483 records
before/after; baseline491 confirms Home idle and consumed-APK removal.
Actual492-494 owns the normal-Fn3x SDR10/8K30/200M sustained control and full
FPS row60-absence, restoration/preservation/reconciliation; no runtime
control pass is claimed before that completes.
Actual492-494 subsequently confirms60 absent but also finds the3x30/200M
control fails:1948frames/66.0521333seconds,27 estimated encoded intervals and
13 reliable owned-buffer losses. Exact shared-preview startup/request/media
hashes and180.055047Mbit/s output independently verified; preservation493
checks484 records/all483 preceding paths/media/new hash and normal Home idle.
Installed27288 excludes that exact30fps failure too. Full4961130 Java cases
and corrected497b80 host operator cases pass; original497 AST-fixture error
is retained. Guarded498 verifies original signer/UID/grants,15 native equalities
and all484 records before/after. Original499 stopped without recording at
1080p30/200M admission, then restored/preserved all484 records500. Red501
reproduces the constraint; corrected501b/504 pass80 host cases with measured
1080p50 before200M, then target geometry/FPS. Actual502 verifies installed
30/60 absence, retained50/100M30/60 controls and200M absence while30 is selected,
without recording. Independent503 verifies all484 records/no new capture and
normal settings/Home idle; baseline504 confirms installed hash/consumed-APK
removal. Neither UI availability nor this check qualifies50fps delivery.
Serial505-507 completed all four rearSDR10/8K60/15M sustained normal-Fn checks:
15742 decoded frames,66.022-66.105second spans and zero reliable owned losses.
Main/ultra/9.8x have zero estimated intervals;3x has two/66seconds. All meet the
bounded timing screen with exact graph/request/media hashes independently checked.
Actual packet bitrates15.373/14.983/20.246/15.036Mbit/s do not establish exact15M
conformance, especially3x20.246M. Thermal0,battery22.6-28.7C and
PSS588960-644433KiB are retained;506 verifies488 records/all484 prior paths/media
and four new hashes after normal settings/Home camera/audio idle restoration.
Host508 passes80 operator cases and rechecks the four real SDR reports after
adding HDR graph/signalling checks and scoping historical50M-only observations.
Actual509-511 passes main normal-Fn HLG8K30/200M:2043frames/68.135644seconds,
29.969629fps, zero estimated intervals/owned losses, exact recorder-only graph/
HLG tags/request/media hashes; independent packet180.065441Mbit/s.
Thermal0,battery24.2-24.5C and PSS571291-582026KiB retained; normal restoration/
Home idle and preservation510489records/all488 preceding paths/media/new hash.
Actual512-514 completes the other seven HDR200M endpoint cases:14313 decoded
frames/all exact recorder-only/HLG-PQ/startup/request/media proofs. Ultra HLG,
9.8x HLG,main PQ and9.8x PQ pass timing with zero estimated intervals/owned losses.
Failures:3x HLG13 estimated intervals/12 owned losses/68.060seconds;
ultra PQ3/0/69.140seconds;3x PQ12/11/69.097seconds. Together with511, five of eight
HDR200M cells pass. Actual179.413-180.472Mbit/s is not exact200M conformance.
Thermal0,battery23.1-25.7C and PSS558184-599208KiB retained; normal restoration/
Home idle and preservation513496records/all489 preceding paths/media/seven hashes.
Installed27289 hides exactly those three failed direct recorder-only HDR30/200M
choices. Corrected516b64 Fn/full5171131 Java cases pass,0failures/errors,16skips;
guarded518 verifies original signer/UID/grants,15 native equalities and496 records
before/after. Original519 verifies3x HLG exclusion but stops at a cross-case
HDR-Lab-to-SDR8 transition; normal restoration/full496-record preservation/
readback retain all prior paths/media, no new video. Corrected522 uses the
canonical Lab reset between cases and verifies all three actual no-recording
Fn exclusions plus retained ultra HLG/main PQ controls at8K30. Independent523
verifies all496 preceding paths/media/no new capture and normal restoration/
Home camera/audio idle. Baseline524 confirms installed hash/original signer,
natural process retirement and exact consumed-APK removal.
Serial527-529 completes all three normal-Fn SDR8/8K60/15M endpoints:11808
decoded frames over66.038-66.110seconds, main one estimated interval,
ultra/9.8x zero and all zero reliable owned losses. Exact shared-preview/
startup/request/media hashes checked; packet output14.998-15.016Mbit/s.
Thermal0,battery23.3-27.3C,PSS584717-647508KiB; independent529 verifies all12
current-HAL hashes, CPU35.1-44.6C,GPU32.5-41.8C,skin24.70-28.83C,all statuses0,
excluding stale cache. Normal settings/Home camera/audio idle restored;
current528 verifies485 records/all482 preceding paths/media/three fresh hashes.
Those three generated videos remain preserved for later exact-provenance removal.
Actual530-532 completes all eight normal-Fn HLG/PQ8K30/15M endpoints:16290
decoded frames with exact recorder-only/HLG-PQ/startup/request/media proofs.
Seven pass timing with zero estimated intervals/owned losses;3x PQ fails with
three estimated intervals/68.130844seconds despite zero reliable owned losses.
3x HLG/PQ packet output27.616/24.620Mbit/s does not conform to15M;
others yield14.950-15.029M. All32 samples retain thermal0,battery24.1-26.0C,
PSS551694-591300KiB; hashed current-HAL CPU33.3-38.4C,GPU31.4-36.0C,
skin25.17-27.05C,all statuses0. Normal settings/Home camera/audio idle restored.
Current531 verifies494 records/all485 preceding paths/media/eight fresh hashes
plus the new-day diagnostic log. Eleven recent test videos were preserved
for guarded exact-provenance cleanup. Installed27290 hides only direct3x PQ8K30/15M
recorder-only failure. Red533 reproduces missing admission gate; targeted534
passes64 Fn cases, full535 passes120 classes/1131 cases,0failures/errors,16skips,
both-ABI27290. Guarded536 verifies original signer/UID/grants,15 native equalities
and494 records before/after. Actual537 verifies the new15M exclusion, previous
200M exclusions and retained Fn controls without recording; normal settings/
Home camera/audio idle restored. Original538 path-equality failure is retained:
one diagnostic log expired, consistent with ten-day app retention. Independent539
verifies its surviving off-device hash and all preceding non-log shared objects
unchanged; no other missing/new paths, no lost media, no operator restore/delete.
Baseline540 verifies installed hash/natural retirement/exact consumed-APK removal.
Fresh541 removes exactly eleven proven test videos/1599640584bytes;542 verifies
all482 retained record hashes unchanged and132 unproven videos untouched.
Host543 passes79 recorder/analysis and80 operator cases. Sole544 continuous
main SDR10/8K60/200M run used a3600second cap and original20second safety/
resource/double-copy reserve stops. Recording stopped after the3120second
observation at the host transfer/preservation reserve, with65% battery,
peak/final39.0C, Android thermal status0 and376.8GB phone space free.
At that historical stage the70.4GB recording was transferred but full decode,
restoration, preservation545 and independent cadence reconciliation were pending;
563-569 above now close them with explicit preservation exceptions.
This is not a measured handset limit or unplugged battery life. The capture's
3673.977second elapsed operation includes transfer/hash overhead, not video
duration. The later overnight instruction above permits short host follow-ons,
not new captures, builds or HDD cleanup.
The separate investigation confirms that MMI charge-limit toggles do not manage
the online safety timer. It does not prove a historical75% hold caused this
expiry or establish a safe reconnect-free repair. Installed timeout/module/DT
provenance remains unverified;28h is only a conditional local-source calculation.
No speculative timer reset/pause, protection bypass or firmware patch is allowed
by the camera assignment.

**User-directed follow-up (2026-11-15):** remove generated test videos from the
handset after the active batch retires and independent preservation completes.
Resolve exact generated paths from capture receipts and verify surviving host
copies/hashes before removal; preserve original failure evidence off-device.
Do not delete personal media, app settings or other user data, and never remove
an active or ambiguous writer. Record the expected removals explicitly in the
next preservation baseline rather than reporting unexplained path equality.
After the remaining agreed tests, run one continuous endurance recording in
the most demanding demonstrated working mode. Measure current CPU/GPU/skin/
battery temperatures, thermal status, memory, storage, cadence and battery
throughout, and report which safety boundary ends the run first. Existing
battery30%, battery-temperature40C and host25GiB reserve boundaries remain;
do not intentionally exhaust storage/battery or disable thermal protection.
A safety-limited duration is not a measured battery-to-zero runtime.

**Current checkpoint:** actual427 completed four normal-Fn ultra/9.8x HLG/PQ
8K50 sustained recordings:13576 decoded frames, zero estimated missing intervals
and zero reliable owned-buffer losses, normal settings/Home idle restored.
Independent429 verifies startup graph hashes and measured bounds; preservation428
verified1093 records, all1089 preceding paths/media and four fresh hashes.
Guarded delivery432 completed with original signer/UID/grants,15 native
equalities and all1093 records independently checked before/after. Baseline432
confirms Home/camera/audio idle and exact consumed-APK removal.
Installed27283 removes all rear recorder-only8K60 HDR50M
choices conservatively because all retained398 clips exceed the timing screen.
Original missing startup proof remains unavailable; this is not exact physical
loss counting or new HDR60 acceptance. Full431 passes120 classes/1126 cases,
zero failures/errors,16 skips;67 operator cases pass. Actual433 completed all
seven remaining sustained8K30 HDR Fn cells:14311 frames, zero estimated missing
intervals/reliable owned-buffer losses/capture failures, continuous audio,
68-69second decoded spans and normal settings/Home idle restored. Independent435
checks media/startup hashes, exact recorder-only graphs and whole failed-rate
rows. Preservation434 completed:1100 records, all1093 preceding paths/media and
seven fresh hashes verified. Serial436-439 completed seven sustained SDR8/SDR10
rear8K60 Fn recordings, with normal restoration and preservation439 complete
at1107 records. Independent441 checks27507 frames, hashes and shared-preview
graphs: six pass timing;3x SDR10 has32 estimated missing intervals/66seconds
despite average-rate success and zero owned losses. Installed27284 hides that
exact direct HEVC50M choice. Targeted44060 Fn cases/full4421127 cases and
corrected44368 operator cases pass. Guarded delivery443 completed with original
signer/UID/grants,15 native equalities and all1107 records checked before/after.
Baseline443 confirms Home/camera/audio idle and consumed-APK removal.
Actual444 completed four sustained8K50 SDR10 Fn cells and restoration.
Independent447 checks13188 frames and exact graphs: ultra/9.8x pass timing
(two/zero estimated intervals/66sec); main/3x fail16/26 estimated intervals,
zero reported owned-buffer losses. Complete3x row confirms60 absent.
Installed27285 excludes exact main/3x50; full4491128 cases/69 operator cases
pass. Preservation445 retains a historical path-equality failure for one old
diagnostic log, consistent with existing ten-day retention. Independent446
verified1111 current records, all preceding photos/videos/four fresh hashes and
the exact missing log's surviving preserved content; no media loss or operator
deletion/restoration. Guarded delivery450 completed with original signer,
UID/grants,15 native equalities and1111 records checked before/after.
Baseline450 confirms Home/camera/audio idle and consumed-APK removal.
Serial452-455 completed/restored eight sustained Fn clips; independent458
verifies21079 frames and exact graphs/hashes. All four SDR10 rear8K30 cells
pass with zero intervals/owned losses, whole main/3x failed-rate rows verified.
SDR8 rear8K50 ultra/9.8x pass one/zero intervals/66sec; main/3x fail19/24 despite
average-rate success and zero reported owned losses. Preservation455 verified
1119 records/all1115 preceding paths/media/four fresh hashes.
Installed27286 extends main/3x50 exclusions to SDR8; full4571129 cases/71
operator cases pass. Guarded delivery459 completed with original signer,
UID/grants,15 native equalities and1119 records checked before/after.
Baseline459 confirms Home/camera/audio idle and exact consumed-APK removal.
Serial460-461 completed four sustained SDR8 rear8K30 Fn cells/restoration.
Independent462 verifies7889 frames and exact startup/media hashes/graphs,
zero encoded estimated intervals or reliable owned losses and whole main/3x
failed-rate rows. Preservation461 verified1123 records/all1119 preceding
paths/media/four fresh hashes. Serial465-466 completed three normal-Fn SDR8
rear8K60 routes at200Mbit/s/restoration; independent467 verifies11802 frames,
main one estimated interval/66sec, ultra/9.8x zero, all zero reliable owned
losses. Independent packet bitrate179.570-180.233Mbit/s is not exact200M
conformance or proof of fallback. Twelve hash-proven recording samples show
thermal0/battery26.0-28.8C/PSS603586-644762KiB, not hours-long/no-leak acceptance.
Preservation466 verified1126 records/all1123 preceding paths/media/three fresh
hashes. Serial468-469 completed/restored three normal-Fn SDR10 rear8K60
200M captures. Independent470 verifies11797 frames/main one estimated interval/
66sec/others zero/all zero owned losses/packet bitrate179.928-180.274Mbit/s.
Preservation4691129 records/all1126 prior paths/media/three fresh hashes.
3x did not record because the operator selected60 before switching the old
50M bitrate, where60 is correctly excluded. Corrected host candidate-bitrate
ordering and verified post-cleanup manifest/count checks pass75 cases475.
Serial476-472 completed user-authorized removal of647 receipt/manifest-proven
test videos (98534076040bytes), whole-data/host-copy verification, exact
deletion journal and new independent preservation.
Original471 stopped after the first exact deletion on an empty Android CLI
success response. Inspected476 recovery verifies a fresh snapshot with exactly
that one expected removal and every retained hash before continuing; original
failure retained, in-flight journal and file/row absence verification required.
Independent472 verifies482 current records, precisely the original1129 minus
the647 removals, every retained hash unchanged;132 unproven videos stay
untouched. The new baseline is reconciled. A bounded3x-only200M retry awaits
physical charging recovery and original safety gates, not another cleanup.
Host observation464 passes74 cases;
bounded operator463 passes72 cases. No installed app change is needed for these
observations, and other bitrate/physical gates remain open.
Missing physical targets remain distinct blockers, not substitutes for pending
software reliability work.

**Latest UI policy (user-directed2026-11-14):** qualified8K modes that require
recorder-only capture must show a preview-pause dialog with a persistent
"Don't show again" checkbox. Normal UI mode choices must exclude combinations
with excessive actual frame loss; the user tolerates at most two frames per
minute. This supersedes the earlier advisory-only/small-loss admission policy.
Use sustained at-least60-second evidence and reliable missing-frame/owned-buffer
counts, not timestamp-gap event counts alone or reconstructed CHS callbacks.
Keep untested loss behavior separate from a verified pass; retain failed modes
in diagnostics and every original recording. Exact loss qualification must
identify lens, route, size, rate, color, codec, preview and relevant conditions.

Preview dialog source is implemented in accepted qualified recorder-only8K Fn
selection; suppression is global and saved only on acknowledgement. Targeted387
passes60 cases;386's initial async-dialog test failure remains retained and was
corrected by exercising main-loop delivery. Full388 passes120 classes/1118
cases, zero failures/errors,16 skips. Additional source now covers actual
recorder-only8K start callbacks for settings/preselected modes, using owned
started input and a live-view recheck; open dialogs are not stacked and view
destruction dismisses them. Full392 passes120 classes/1121 cases, zero
failures/errors,16 skips; the superseded undeployed27279 binary was removed.
The warning and initial exclusions were installed in27280; real-device warning
and suppression/reset checks subsequently passed405/415 on27281.
Strict frame-loss visibility filtering
now has initial exact firmware/direct HEVC50M exclusions:3x8K60 SDR8,
main recorder-only8K50 HLG/PQ rate failures, and main recorder-only8K60
with11/10 reliably numbered recorder-buffer losses over about66seconds.
Choices are removed, not dimmed, before advertised or measured admission.
Other routes/bitrates remain unknown, not declared no-drop. Targeted400 passes;
full401 passes120 classes/1122 cases, zero failures/errors,16 skips, and
assembles27280. Guarded delivery402 completed with original signer/UID/grants,
15 native equalities and1082 records independently checked before/after.
Baseline404 confirms Home using actual resumed-activity fields; the consumed
host APK was retired after hash/no-reader checks. Actual405 now checks main
8K30 HLG through Fn, the warning and complete failed-rate option row before
requesting sustained recording. It completed with2039 decoded frames at
29.932fps, zero estimated missing intervals and zero owned buffer losses
over68seconds. Preservation411 checked1083 records and all preceding media.
The source now exposes the existing global warning suppression in Video
settings so users can restore the warning without clearing settings or data.
This reset control is deployed27281 and device-qualified415.
Source/full408 passes120 classes/1123 cases, zero failures/errors,16 skips and
assembles27281. Delivery412 completed against preservation411 with original signer/UID/grants,
15 native equalities and1083 records checked before/after.
Actual405 observed the complete main Fn rate row with50/60 absent and finalized
recording; its sustained decode/restoration completed. The maintained UI-only route
checks checkbox suppression across a confirmed cold background-process restart,
settings reset and the main PQ/3x SDR exclusions without starting a recording,
with journaled original-state restoration and no forced stop;63 regressions pass413.
Actual415 passed device QA: a confirmed new process preserved suppression;
the settings reset restored an unchecked warning; main HLG/PQ50/60 and3x
SDR860 were absent, with3x SDR850 retained. Original false suppression,
normal settings and Home camera/audio idle were restored; no video was made.
Actual414's invalid SDR transition while HDR-only input remained selected is
retained separately; the corrected operator uses the normal preset first.
All64 operator regressions pass415. Preservation416 independently checked1083
records, every preceding path/media, no new captures and Home camera/audio idle.
The warning component is complete. Actual418 now owns six sustained non-main
8K50 HLG/PQ trials on27281; it does not replay known main50 failures.
The wider sustained-loss qualification task remains open; no new HDR50/60
positive admission follows from these UI checks. Retained393 main HLG fully decoded398
at58.693fps, failing60fps:67 estimated missing intervals versus11 reliable
owned-buffer losses. Do not call the estimated67 exact sensor drops or restore
the unavailable original recorder-only startup proof.
Further local398 results: ultra HLG has3894 decoded frames at58.922fps,
three estimated intervals (2.724/minute) and zero reliable owned-buffer losses;
3x HLG has3678 frames at55.621fps,289 estimated intervals and zero reliable
owned-buffer losses. Ultra exceeds the timing screen;3x also fails requested
rate. No exact native decoded repeats were found in these three clips, but
ultra's3893 adjacent near-repeat pairs cannot establish freeze-free content
without a moving reference. Optical detail/precision and physical AV sync are
not qualified by these recordings.
Local398 completed all eight clips,30126 fully decoded frames. All eight exceed
the sustained encoded timing screen; five fail requested60fps. Main HLG/PQ
deliver58.693/59.025fps, ultra58.922/59.815,3x55.621/55.856 and9.8x54.056/53.873.
Main's11/10 owned-buffer losses independently exceed the user's actual-loss
budget. The other six report zero reliable owned-buffer losses, not a clean
delivery guarantee. Missing original startup graph proof remains unavailable;
no new8K60 HDR admission follows and original393 receipts are unchanged.
First four4188K50 cells pass rate/decode;3x HLG nevertheless loses10 reliable
owned buffers over67.988seconds and exceeds the encoded timing budget.
Source419 excludes that exact direct HEVC50M recorder-only mode; its integrated
Fn regression passes, but the exclusion is not yet installed. Other418 cells
and full-batch independent preservation remain pending.
Full420 passes120 classes/1124 cases, zero failures/errors and16 skips for
the new narrow exclusion. It remains source-only until418 restoration and
independent preservation release the handset for guarded delivery.
Actual418 has now completed/restored all six cells,20314 decoded frames.
Ultra/9.8x HLG/PQ pass the sustained timing screen with zero owned-buffer losses;
3x HLG fails both reliable owned-loss and timing budgets, and3x PQ exceeds the
timing screen (three estimated intervals/68.004seconds,2.647/minute) with zero
owned-buffer losses. Independent421 verified1089 records, all1083 preceding
paths/media and six fresh hashes. Source423 admits only the four exact
firmware/direct HEVC50M recorder-only HDR50 candidates and hides both3x HDR50
choices. The new integrated regression caught old-saved-bitrate admission;
candidate bitrate now reaches both choice and commit gates. Corrected423 passes
58 Fn and66 operator cases. Full424 passes120 classes/1125 cases, zero
failures/errors,16 skips and assembles27282. Delivery426 owns the handset;
normal-Fn sustained captures and independent preservation remain required.
Delivery426 has completed with original signer/UID/grants,15 native equalities
and1089 independently checked records before/after. The consumed27282 APK was
removed after hash/no-reader checks. Actual427 now owns four sustained normal-Fn
ultra/9.8x HLG/PQ8K50 trials; their result and preservation remain pending.
The wider loss-evidence qualification task remains unfinished.
The two new UI-policy stages bring the technical register to91.

## Active8K work register (user priority2026-11-14)

Finish remaining8K work through the canonical app; preserve completed lower-mode
work and the user's deferred4K50/cinematic sweep decision. Passing encoded output
is not optical/native-input, endurance or physical synchronization acceptance.
Historical evidence may establish a bounded pass without requiring identical
reruns; do not promote a failure, skipped case or assumption into a pass.

|8K area|Existing evidence|Remaining work|
|---|---|---|
|Rear HEVC SDR8 at25/30/50|All four sustained30 pass460/462; sustained45250 ultra/9.8x pass, main/3x fail19/24 intervals/66sec|Installed27286 excludes main/3x50; whole rows verified460/462; preservation4611123 records; no repeated cinematic25 sweep|
|Rear HEVC SDR8 at60|Main/ultra-wide/9.8x pass sustained436/441 at50M;3x failed strict rate|Main one estimated interval/66sec, others zero; preserve437 complete; retain3x failure and physical limits|
|Rear HEVC SDR10 at30/50/60|All four sustained30 pass454/458;60 main/ultra/9.8x pass,3x fails32 intervals/66sec;50 ultra/9.8x pass, main/3x fail16/26 intervals/66sec|Installed27285 excludes failed3x60/main+3x50; complete main/3x rows verified454/458; preservation455 checked1119 records; physical gates remain|
|Rear8K30 HLG/PQ|All four lenses pass recorder-only Lab/Fn; main HLG sustained405 and remaining seven sustained433 pass; preview freezes|Independent435 verifies timing/owned loss/full failed-rate rows; preservation434 complete1100 records; shared-preview failures and physical quality remain separate|
|Rear8K50/60 HLG/PQ|8K50: ultra/9.8x HDR pass sustained Lab418 and Fn427,3x HLG/PQ fail loss/timing; main fails rate;8K60 clips decoded398, all exceed timing, five fail rate, startup graph proof unavailable|Guarded432 installed conservative all-rear HDR60 recorder-only50M exclusions; whole-row absence verified433/435; no HDR60 admission|
|Other8K rates/codecs/preview graphs|No blanket acceptance|Record supported contracts and exact gaps; no silent rate substitution, guessed vendor controls or extrapolated success; additional cinematic25 sweeps deferred|
|Mode admission and UI|Scoped measured exceptions already installed|Integrate only newly proven exact routes, preserve freeze warning/opt-in, tests, guarded delivery and real Fn recording|
|Bitrate and sustained reliability|Bounded one-minute50M8K coverage reconciled; SDR8/SDR10 8K60 Fn200M main/ultra/9.8x pass467/470 timing atabout180M output with resources; cleanup472 baseline reconciled|After physical charging recovery retry uncaptured3x SDR10/200M; remaining HDR/bitrate extremes and continuous endurance; no hours-long/leak claim|
|Image quality and synchronization|Encoded dimensions/profile/signalling and audio decode evidence|Native8K detail/input precision, optical HDR, repeated content and physical AV sync need their own evidence; unavailable physical targets are concrete blockers, not assumed passes|

This register covers8K scope, not a claim that everything is already supported.
Three additional integration/reliability/quality stages bring the technical
register to89; each retains separate implementation, device and evidence gates.
No front work, firmware modification, vendor reverse engineering or security
bypass is authorized by this execution priority.

**User-directed priority update (2026-11-14): extremes first.** Finish the
active recording batch and its restoration/preservation safely, then prioritize
extreme rear-camera modes instead of additional exhaustive lower-mode sweeps.
The user accepts lower combinations as provisional compatibility assumptions
for progress, with manual or later testing. Keep every untested combination
explicitly deferred and distinguish assumptions from actual passes. Preserve
existing failures and evidence; do not erase them or infer a failed route works
from an8K pass. This changes testing priority, not mode admission, safety gates,
high-speed success conditions or authorization for firmware/vendor modifications.
**Further user update (2026-11-14): prioritize4K30/60, not cinematic25/50.**
Remove the remaining twelve4K50 normal-Fn cases from active testing and retain
them as explicitly deferred/untested ordinary-control checks. Do not remove the
already admitted mode or erase its twelve successful Lab checks. All twelve4K25
normal-Fn recordings already passed383; finish their independent preservation384
safely, but add no further cinematic25/50 sweep.4K30/60 have actual recording/
decode evidence; mixed4K60 HDR cadence outcomes remain failures, not clean
all-color acceptance. Historical execution notes below retain prior plans.
Preservation384 is complete:1066 records, all1054 preceding paths/media and
twelve fresh4K25 hashes, with restored settings/Home idle. Reconciliation384
closes the revised60-cell Fn scope (18910 frames,35 encoded gaps); twelve4K50
Fn cells remain user-deferred/manual, not verified passes.
The new extremes-first task covers eight8K50 and eight8K60 HLG/PQ recorder-only
cells on the four direct rear lenses.8K50 trials385 completed: main HLG/PQ
deliver47.381/47.822fps and fail the exact50fps requirement. Six non-main
cells pass short format/rate checks;3x HLG/PQ have one/four estimated missing
intervals in about9seconds. Zero-gap short ultra/9.8x clips are not a sustained
two-losses/minute guarantee. Preservation389 independently verified1074
records, all1066 preceding paths/media and every eight new hashes, including
failures; normal settings/Home idle restored.
Actual393 requested60second8K60 recorder-only HLG/PQ clips on all four
rear lenses, retaining50Mbit/s and installed27278. All eight finalized, but
the child graph-proof assertion ran after startup lines had been evicted
from the phone log ring. Original matrices remain INCOMPLETE host-proof
failures, not eight proven hardware failures. Preservation395 verified1082
records, all1074 preceding paths/media and all eight fresh capture hashes;
settings/Home idle restored. Local-only398 fully analyzes the existing files,
without restoring missing graph proof or promoting modes.
The maintained operator's
explicit `--sustained-8k` flag does not change the route or declare no-drop
success;52 operator regressions pass391. No competing handset operation.
The canonical decoder now adds `encoded_delivery_budget`: rational
missing-intervals/minute normalized to the actual decoded span, maximum2
and minimum60seconds. Short clips and FPS probes cannot qualify. This
is a conservative timing screen, not exact sensor-drop or repeated-content
proof, and does not change historical average-rate pass/failure receipts.
Host394 passes69 cases, including a real61second encoded fixture whose
three omitted frames fail the budget despite passing average-rate tolerance.
The recorder now saves a hashed startup-log checkpoint before waiting,
separate from fresh terminal retirement logs; matrix graph proof checks both.
It acknowledges only the exact preview warning, without touching suppression.
Host399 passes71 recording/decoder tests and52 operator tests; the maintained
Fn observer additionally preserves warning UI evidence and acknowledges once
before observing controls. Its bounded regression passes53 cases403.
Keep these distinct from passing8K30 recorder-only HDR, higher-rate SDR10 and
failed shared-preview HDR. This adds one technical task, bringing the register
to86 at that milestone; the active8K register above adds three later stages.

## Full agreed work register (2026-11-12)

**User scope update (2026-11-13): rear cameras only.** Do not investigate,
test or repair the front camera. Historical front-camera failures remain
retained evidence, not unfinished work or a completion blocker. Rear-camera
high-frame-rate work remains in scope.
**Rear slow motion is a user priority:** qualify genuine high-frame-rate capture
and intended slowed playback, especially the requested4K100/120 and applicable
120/240fps routes. The user explicitly requests forced experimental240fps
and higher-rate attempts, including an exact560fps probe even if unadvertised.
Use bounded application-side requests; retain safety/data/ownership guards
and do not modify firmware or security policy. Nominal labels,
duplicated/interpolated frames or silently lower capture rates are not
high-frame-rate qualification.

**Current execution order:** genuine720p240 AVC CHS/silent30fps playback,
then1080p240 only after success, then exact480/520 at both sizes only after
both240fps gates pass. Further color/UI testing is deferred. Its current
recording drained normally before restoration/Home idle and scheduler stop.
For a separately admitted future run, the OPPO host checker now accepts
`--reference 480hz-crc16 --frames` with the retained288×32 physical layout and
clock contract in
`research/camera-slow-motion-480hz-reference-20261123.json`. It distinguishes
240 states/s at30fps playback (8×) from120 states/s (4×) even when PTS is
identical. This is only a decoding/checker control: the physical480Hz target,
its clock and actual sensor acquisition must be independently verified first.
The checker receipt is not in the Photon checkout and is not a handset request.
The lower25/50 color sweep has30/72 strict real-app passes, not72:
all24 at720p plus six at1080p25; the remaining42 stay unfinished.
Installed27272 integrates the explicit slow-motion presets and passes the
full1104-case Java suite. Initial four-rear720p240 trials298 fail genuine-rate
qualification: main/3x camera errors, ultra-wide/9.8x160 decoded frames each at
1.875/1.891fps slowed playback instead of30fps. Four EIS/OIS-off controls301 also
fail, with both exact original settings restored and947 records independently
preserved302. Installed27273 carries explicit stabilization choices at configure
time and passes1106 Java cases/31 session operator cases. Delivery305 verified
all947 records before/after, original signer/UID/grants and15 native equalities.
Controls307 all fail; actual logs prove EIS/OIS0/0 on main but1/0 on the other
three after per-lens settings reload. This is not four unstabilized controls.
All951 records are independently verified309. Corrected selected-lens
journal/OFF/restore and actual configuration-log gates pass35 host regressions;
310 proves actual EIS/OIS0/0 on main/ultra-wide, both still failing; the batch
stopped at a Home-to-camera host restoration error before3x/9.8x. That error
is corrected with37 host regressions. Exact-state recovery311/preservation313
verified953 records and unchanged prior media/preferences;312 never started.
Remaining3x/9.8x controls314 completed with actual EIS/OIS0/0 and exact
restoration:3x fails camera error4/IFE allocation,9.8x decodes160 H264 frames
at1.890955fps slowed playback with156 gaps.316 independently verifies955
records, every953 preceding path/media, new hashes and unchanged preferences.
All four genuinely unstabilized controls310+314 fail the current Camera2 route.
HAL selects full-resolution7–15fps modes rather than240fps; this does not
establish physical hardware incapability. Higher-rate gates remain closed.
Alternate entry-point investigation now precedes color/UI work. Earlier forcing
remained Camera2. The standalone Camera1 probe317 failed for missing Application
context before camera access. Canonical-target instrumentation318 opens/releases
rear Camera1 ID0 using actual UID10194; profiles are absent and returned FPS tops
out at60 with no vendor HFR controls. No frames were captured.319/321 independently
verify all955 hashes unchanged. Actual322 accepts ordinary720p30 parameter readback
but rejects range-only, scalar-only and combined public240fps requests; original
parameters restored after each, no preview/recording.323 independently verified
all955 records unchanged.324 retired the independently empty instrumentation
package and exact consumed binaries, reclaiming78,665,163 bytes.
Camera1 parameter failures and the official NDK normal-session
reference are not physical hardware incapability or full-backlog completion.
The six conditional slow-motion implementation/delivery/control/test tasks and one
verified-artifact cleanup task and alternate-entry task, plus three encoder-only
implementation/delivery/device tasks and three regular-session alternative tasks,
extend the original67 technical tasks to81. Four separately tracked color-grid/
Fn integration, delivery and real-application qualification stages bring the
current technical register to85;
none replaces or closes the30 feature groups below.
The cleanup task is complete for231 verified duplicates, reclaiming26.892GiB
actual free space while keeping every original receipt path readable through
its unchanged canonical data object. No unique data or phone media was removed.

This is the current reconciliation of all25 original feature/delivery groups
and five expanded basics groups. The original67 technical tasks and eleven
explicit follow-ups remain separately tracked; compiler/observer tasks do not close a feature's
application acceptance. Historical registers below retain their original
evidence but are not the current installed-version or completion roster.

Encoder-only AVC240 CHS is the next canonical alternative, not a provider bypass.
Full335 passes1110 Java cases, zero failures/errors and
16 skips;44 maintained operator and65 video-tool cases pass. Further tracing identified a
coupled SDR preview-pause notice still nested under the former HDR-only guard.
The corrected Controller session path passes focused334 and full335; both-ABI336
candidate27276 is installed337 with original signer/UID/grants,15 native
equalities and955 records independently verified before/after.
Actual four-rear720p240 encoder-only trials341 completed with one owned output
and configuration-time EIS/OIS0/0 on every lens. Main/3x report camera error4;
ultra-wide/9.8x decode160 frames at1.875180/1.890955fps slowed playback and156
gaps each. Independent342 verifies959 records, every prior path/media and four
new hashes, with settings/Home camera/audio idle restored. No240fps gate passed.
The next default-off alternative is regular-session encoder-only AVC240 in the
same Camera2 backend. Full345 passes1114 cases/120 classes, zero failures/errors
and16 skips;47 maintained operator cases pass346 and65 recording/decoder cases
pass349. Both-ABI347 assembles27277; guarded delivery348 verified all959 records
before/after installation with original signer/UID/grants and15 native equalities.
Actual rear720p240 regular-session trials352 completed with one owned REGULAR
encoder graph and EIS/OIS0/0 on every lens. Each reports camera error4,11 real
owned callbacks and about16.66ms sensor frame duration rather than240fps.
All four partials fully decode11 frames at6.819-6.832fps slowed playback;
original settings/Home idle are restored. Whole-data preservation354 independently
verifies963 records, all959 preceding paths/media and four fresh hashes.
Reconciliation358 retains the original failures and joins actual sensor/decoder
evidence. No720p240 gate passed, so1080p240 and480/520 remain conditional.
Original child scope captions incorrectly say CHS; actual REGULAR markers and
callback-domain evidence establish the route. Future receipt scope generation
is corrected;48 operator regressions pass357. Original failures remain unchanged.
Cleanup353 retired the exact
consumed APK with no reader, observing71,036,928 host bytes freed without touching
source or user data.
The alternate-entry task is blocked on a working vendor HFR mode-selection
interface/authenticated implementation within the authorized boundaries; no
physical-incapability or universal backend-exhaustion claim is made.
The wider backlog continues: all six remaining1080p25 HLG/PQ cells pass360,
with normal settings/Home idle restored. Total actual color coverage is36/72;
all30 previous passes and incomplete283 remain unchanged. Independent
preservation361 verifies970 records, every prior path/media and all six fresh
hashes. Reconciliation361 checks36 unique cells/10774 decoded frames against
preserved hashes. All twelve rear1080p50 SDR10/HLG/PQ cells pass362 with5341
fully decoded frames,49.088-49.962fps and continuous audio. The19 encoded gaps
remain distinct from passing average-rate checks. Normal settings/Home idle
are restored; color coverage is48/72. Independent preservation363 verifies982
records, every preceding path/media and twelve fresh hashes. Reconciliation363
checks48 unique cells/16115 decoded frames against preserved hashes.
All twelve rear4K25 SDR10/HLG/PQ cells pass364:2714 fully decoded frames at
24.720-24.986fps, continuous audio and zero encoded timing gaps in these short
clips. Independent preservation365 verifies994 records, every982 preceding
path/media and twelve fresh hashes; normal settings/Home idle are verified.
Reconciliation365 checks60 unique cells/18829 decoded frames against preserved
hashes. All twelve4K50 cells pass366:5335 decoded frames at49.088-49.962fps,
with audio and18 encoded timing gaps. Independent preservation367 verifies1006
records, all994 preceding paths/media and twelve fresh hashes, with Home idle.
Reconciliation367 verifies72 unique cells/24164 frames against preserved hashes;
41 encoded timing gaps remain. This is not drop-free acceptance.
The maintained normal-Fn color operator now accepts explicit lower25/50 rates
and resolution, with the exact72-cell rear roster,50Mbit/s requests and no
forced Lab preset selection. Its50 regressions pass368. Candidate27278 integrates
the exact measured lower-rate color routes into existing Fn, preserving bitrate/
ordinary FPS indices and clearing inactive slow/regular flags for normal modes.
Targeted370/full371 pass120 classes/1116 cases, zero failures/errors,16 skips;
both-ABI assembly passes and source/APK bookends are372. The first rendering-heavy
fixture369 ran out of heap; bounded production-Fn/model selection covers all72
exact cells without changing test memory limits. These are Robolectric regressions,
not device acceptance. Guarded373 delivery against1006 preserved records is complete:
original signer/
UID10194/grants,15 native equalities and1006 independently verified records
before/after. Fresh374 verifies source/installed equality and Home idle.
Consumed-APK cleanup374 verifies no reader and reclaims71,036,928 host bytes.
All twelve normal-Fn720p25 color cases pass375:2740 fully decoded frames at
24.720-24.986fps, audio and zero encoded timing gaps in these short clips.
Normal settings/Home idle are restored; independent preservation376 verifies1018
records, all1006 preceding paths/media and twelve new hashes. Reconciliation376
checks all twelve Fn hashes against preserved data. All twelve720p50 normal-Fn
cases pass377:5393 decoded frames at49.200-49.962fps with audio and19 encoded
gaps. Normal settings/Home idle are restored; independent preservation378
verifies1030 records, all1018 preceding paths/media and twelve new hashes.
Reconciliation378 verifies24 normal-Fn cells/8133 frames against preserved hashes.
All twelve1080p25 normal-Fn cases pass379:2716 decoded frames at24.720-24.986fps
with audio and zero encoded gaps in these short clips. Normal settings/Home idle
are restored; independent preservation380 verifies1042 records.
All twelve1080p50 normal-Fn cells pass381:5351 decoded frames at49.089-49.959fps,
audio and16 encoded gaps. Independent preservation382 verifies1054 records,
all1042 preceding paths/media and twelve fresh hashes, with settings/Home idle.
Reconciliation382 verifies48 normal-Fn cells/16200 frames against preserved
hashes;35 encoded gaps remain. Twelve4K25 Fn cases are running383;4K50 is pending.
Cleanup379 retires only two consumed build-cache directories with no readers,
reclaiming481,689,600 observed host bytes. Source, installed app, user data,
reports and receipts remain; no binary backup is created.
Complete ordinary-control acceptance remains open;
source/operator tests do not satisfy that device gate.
Lab success does not itself establish
normal Fn acceptance, bitrate conformance or drop-free capture.

Implementation, integration, application testing and deployment are separate.
Build27288 is installed; deployment cells naming earlier builds retain the
qualified milestone, whose integrated source is carried forward, not a claim
of fresh runtime testing for every feature on27288.
`Bounded pass` means only the explicitly demonstrated behavior, not optical
accuracy, every mode or every callback interleaving. `Physical target` means
the required real movement, face, distant/detail reference or device rotation
cannot be supplied remotely while the user is away; it is not a substitute
for an unattempted software test. O-Log2 remains explicitly deferred.

The2026-11-23 reconciliation covers all41 established items:11 are bounded
complete,27 remain partial and3 are blocked or deferred. New item42 is a
separately planned portability capability and is not included in that
historical disposition. Items9/14 map the
viewport owner-state repair to startup/pause/resume; installed27355 still
fails the Home-to-resume viewport check, while current source passes host
regressions. Item38 now also maps the saved-mode OPPO route guard: UI and
controller reject guarded0/2/4 routes before recall reservation or preference
mutation, with supported recall unchanged. Signed release27356 now packages
both viewport/saved-route follow-ups with the installed signer and an exact
source receipt, but later P0 source makes it stale. Current source is represented
only by unsigned host-verification27357, not an install or image candidate.

| # | Feature / gate | Implementation | Integration | Real application testing | Deployment | Remaining state |
|---|---|---|---|---|---|---|
| 1 | Upright preview / touch mapping | Implemented | Canonical | Controls/rendering exercised; optical reference missing | In27261 | Physical upright/detail target |
| 2 | Remember last mode | Implemented | Canonical | Actual modes restored across process death/cold launch | In27261 | Bounded pass |
| 3 | Photo/Video families and Auto/manual dials | Implemented | Canonical | Actual MF wheel and Auto reset | In27261 | Bounded pass |
| 4 | Continuous video AF, taps and PDAF | Controls implemented; tag-less stale-region acknowledgments now require overlap with the owned tap. The expired `WAITING_LOCK` branch is terminal after its existing still-release fallback. Default-off `CAMERA_STARTUP_TIMING` source binds an immutable callback frame/sequence and exact session/request through AE/still submission and matching owned completion/abort; session replacement abandons pending attribution. No focus priority or timeout is introduced. PDAF-use proof is missing | Canonical | Recording taps pass; focused debug/release1,162-case suites pass stale-region and trigger-ownership boundaries. Completion-aware trace is source-integrated and apply-reviewed but uncompiled; an abort is never a pass, and a real callback must pair the returned sequence with matching completion plus one owned output receipt. Incomplete/capped/stale/deferred traces stay inconclusive | Post-unsigned27357 source; prior runtime in27261; no AF-fixed/traced APK | Physical moving tracking target, exact real timeout/direct/AE session/request/sequence/output or abort correlation, plus authenticated PDAF evidence |
| 5 | AF zones | Implemented; supported/unsupported/tiny/zoom crop cases remain host-bounded | Canonical | Actual small/wide Fn selection and current generator regressions pass; no source-visible admission gap found | In27261 | Physical per-lens focus-quality target |
| 6 | Physical actuator transition speed | No safe motor-control contract established | Not integrated | Public API/official alternatives investigated | Not deployed | Documented compatible actuator-control recipe missing |
| 7 | Face/eye tracking AF | Local Camera2 face geometry, tap and explicit AUTO_FACE/AUTO_EYE policy integrated; one-face-only acquisition/reacquisition; no identity/persistence | Canonical | Host policy/metadata/controller/UI tests cover sole-face acquisition, multi-face refusal, AF-state/geometry ownership and restoration; live geometry policy remains keyguard/physical-target blocked | Source in27294;27293 installed | Partial: moving human/face/eye optical tracking and unsupported-route evidence remain; no biometric identity or cloud claim |
| 8 | Manual / infinity focus | Implemented | Canonical | Actual MF/Auto controls pass | In27261 | Per-lens distant optical reference |
| 9 | Fn / layout / rotation / preview continuity | Implemented, including measured modes, preview-pause acknowledgement/persistence/reset, exact loss exclusions and a retained-layout-owner guard before aspect-ratio writes | Canonical | Warning/persistence/reset405/415;3xSDR200M30/60 excluded with502 row proof;537 verifies new3xPQ30/15M absence, prior HDR200M exclusions and retained controls. Installed27355 reproduces a fixed Home/resume viewport shrink; current source fixes the portrait-resource/landscape-owner race and passes the full1,427-case debug/release matrix. `LandscapeCameraLayoutTest.realModeToggleCannotOverwriteRetainedLandscapeGeometryDuringTransientPortrait` now constructs the actual `CameraUIViewImpl`, inflates the real binding, drives `initModeState(PHOTO→VIDEO→PHOTO)` under transient portrait Resources and passes1/1 with immediate live-constraint assertions plus a normal portrait control. Current-source unsigned27357 packages the edge without signing | Signed27356 remains source-stale and not installed; unsigned27357 is host verification only; installed27355 remains viewport-failed | A later signed current-source candidate plus a separately admitted install must pass the real Photo5 Home-to-resume viewport/controls gate; bitrate acceptance at26/28 and physical rotation stay separate |
| 10 | Zoom / stabilization / physical lenses | Implemented | Canonical | Four rear photos, pinch, lens transitions and recording zoom pass | In27261 | Physical motion/FOV/stabilization reference |
| 11 | Night / common crop / Astro tripod | Night stack plus explicit OFF-by-default 500-rule Astro tripod exposure policy integrated; sensor max/30s bounds and start/end ordering retained | Canonical | Real Night merge historical; focused policy tests prove Astro-off behavior, focal/sensor bounds and sub-millisecond start<=end safety; quick-control persistence tested;1,158-case debug/release suites pass | Source ahead of27300; no new APK;27295 installed | Partial: physical stars, sky tracking/trails, long-exposure thermal/noise, tripod detection and optical quality require a device sky run |
| 12 | RAW / PCM audio / gyro / retirement | Implemented; completed per-recording failures no longer poison a later processor reuse | Canonical | Normal Stop98-frame control plus1804-frame/60.236s RAW fully pixel-decoded, PCM/gyro/indexes/footer valid;27297 start/end reuse regression passes | In27295;27297 Library-only | Bounded pass; remaining mode/lens comparison at29 |
| 13 | Foreground intervals | Implemented | Canonical | Actual two-image completion and rejection/recovery | In27261 | Bounded pass |
| 14 | Startup / pause / resume | Implemented; superseded preview callbacks are excluded from globals/UI, exact retiring video cadence can still drain and a retained landscape layout owner now rejects transient portrait aspect writes | Canonical | Repeated launch/Fn/Home/sleep and resource release pass; current/retiring split is covered by1,164 cases. Installed27355 passes3/5 route and Photo lifecycle handback but fails viewport preservation; the source owner-state repair passes the combined1,427-case debug/release matrix. Signed27356 packages that exact R8 DEX, but later P0 source fixes make the package source-stale | Signed same-signer27356 candidate available off-device; not installed or a current checkout package | A replacement candidate plus a separately admitted install must repeat Photo5 Home-to-resume viewport preservation, sharp-preview timing and old-session race stress with a physical detail target |
| 15 | Sustained output / thermal / memory | Implemented; host samples current HAL CPU/GPU, battery, memory and storage during capture; ordinary/endurance30% reserve is identical | Canonical | One-minute8K200M SDR8/SDR10 main/ultra/9.8x467/470 and all-four15M SDR10/8K60507 pass bounded timing; three15M SDR8/8K60529 pass, thermal0,battery23.3-27.3C,PSS584717-647508KiB;50 recorder-host and91 video-host cases pass exact-bound checks | In27289; host observation local | Bounded pass only; continuous limit run at32 and remaining lens/color work at26/28/29/30 |
| 16 | Genuine O-Log2 | Not implemented | Not integrated | Activation/calibration contract unresolved | Not deployed | User-deferred; do not silently reopen |
| 17 | Preserved4:2:2 / APV | RGB10/default-off P210 paths, four-file/async-gyro operator, bounded startup/retirement queues, exact metadata wait, PCM-existing pre-read FLAC anchor, resilient post-write clock probing, strict transfer-side clock-schema validation, exact APV-key restoration, companion cleanup and retained telemetry implemented | Canonical | Installed27291 sixty-second P210:1,802/1,802 APV frames fully decode as1280x72010-bit4:2:2 BT.709 at29.866048fps/97.709268Mbit/s;2,901,120 stereo48kHz16-bit FLAC samples and24,346 gyro rows verified, with four estimated missing intervals, one former not-ready/four queue-full/zero failed owned drops; transfer validator rejects missing/contradictory clock evidence and91 host tests pass | In27295;27300 Library-only | Decode/format bounded pass; sustained timing/no-drop screen failed. Hardware sample-zero/Home-late/physical AV sync, source precision, GPU/effective precision and combined128MiB still need unlocked-app evidence |
| 18 | Per-frame RAW metadata | Implemented; exact metadata misses now use an explicitly labelled recording-parameter source, never a stale recording-start `CaptureResult` timestamp; native inspector enforces exact/parameter/absent classification consistency | Canonical source; host and real27293 evidence | Normal Stop27293 decodes187/187 exact `capture_result`; Home retirement decodes186 exact plus final frame187 explicitly `recording_parameters`; native host run passes192 format/264 geometry cases and2/2 exact frames. The read-only `camera-dng-probe` verifies a DNG primary mosaic and, for an authorized separate RAW_SENSOR dump, accepts width/height/row-stride/pixel-stride/byte-order to compare every full-raster sample while ignoring padding | Source ahead of27300; OPPO records `rear-saved-dng-probe-20261120.json` and `rear-dng-raw-plane-comparison-20261121.json` | `MATCH`/`DIFFER`/`NOT_CONFIRMED` compares numeric samples, not exposure identity; the original image/result/save association remains mandatory. One-argument DNG probing stays separate. Final Home-frame exact metadata is still unavailable; keep partial until callback retirement supplies it |
| 19 | Both-ABI build / intermediate delivery | Implemented; NDK/archive/OpenMP integrity pinned | Canonical | 27295 remains installed with UID10194/grants/certificate;27300 is the single `OppoPhotonCamera` product APK selected by `OppoPhotonCameraDefaults`, with exact hash/signer and four preferred intents/default-app checks passing | 27295 installed;27300 canonical in OS source/Library | Build/package and OS source-admission complete; boot/runtime install, default-role execution and feature/device acceptance remain |
| 20 | Combined release regressions | Implemented; release R8 model/test compatibility corrected | Canonical | Fresh27300: full debug and release suites each pass1,157 Java cases,0failures/errors,16skips;87 video-host cases pass; APV/audio/HDR/HFR/face/Astro/Night/RAW/retry/provenance/cleanup paths included | 27295 installed; release27300 Library-only | Source/host release-regression gate complete; real face/sky/physical evidence follows the open rows |
| 21 | Native inputs / licenses / notices | Four source-header pins,13 CMake-pinned repository archives, exact NDK/OpenMP pin and declaration-sensitive hash verifier implemented; exact ncnn/glslang/Halide component licenses are packaged | Canonical | Fresh both-ABI configure/link passes13 ELFs;50 ncnn source headers match an exact upstream tree snapshot (25/ABI), its glslang submodule and Halide v21 runtime headers are bound, and10 verifier tests cover archives, headers and source/APK notices | Release27305 source/host candidate | Component notices are packaged and hash-verified; complete producer CMake caches, compiled-object source origin and AOT alignment-generator recipe/options remain partial |
| 22 | Redundant temporary test app retirement | Completed | Canonical source retained | Exact five user0 packages retired with verified data import/preservation | Completed | Bounded pass; no further deletion implied |
| 23 | One canonical launch entry | Implemented | Canonical | Actual launcher/task checks pass | In27261 | Bounded pass |
| 24 | Obsolete-entry startup configuration failure | Corrected | Canonical | Repeated canonical starts and rejected-start recovery pass | In27261 | Bounded pass; not front/HFR acceptance |
| 25 | RAW/HLG format selection / feasibility | MCRAW and genuine HEVC HLG/PQ implemented | Canonical | Real format/decode evidence retained; MKV/DNx were researched alternatives, not promised capture backends | In27261 | Finish sustained RAW/HEVC/HDR comparison; no no-drop/optical HDR claim |
| 26 | All-lens resolution/FPS/zoom matrix and measured-mode promotion | Advertised modes plus scoped measured exceptions and exact sustained-loss exclusions | Canonical | Complete96-cell color grid/revised60-cell lower normal-Fn scope;8K30 four-color/50/60 extremes reconciled; all-four15M SDR10/8K60507 and three15M SDR8/8K60529 pass; HDR15M532 seven timing passes/3xPQ failure, exact exclusion installed with537 Fn proof | In27290 | Bounded continuous goal closed565/569; other bitrate/output variability gates unfinished; twelve4K50 Fn cells user-deferred, front excluded; no blanket lower-mode assumption counted as pass |
| 27 | Explicit4K60/100/120 and rear slow motion (`camera-slow-motion`) | Exact requests, AVC CHS/silent30, configure-time EIS/OIS controls, encoder-only CHS and regular alternatives; live capability inventory exposes exact fixed size/ranges and the route/encoder/preset reason, while CHS submission/terminal ownership requires current request/session/target and exact returned sequence ID. Capture cadence and30fps playback are separate; the MP4 owns a timing UUID atom with the ratio/cadence snapshot. Private-cache output publishes only after stop/metadata; storage/thermal/failure/cancel paths leave no shared partial | Canonical | All-rear4K60 bounded passes;100/120 deliver lower rates; twenty AVC CHS and four regular720p240 trials fail genuine rate; Camera1 opens/releases, reports at most60fps/rejects240. Host regressions reject missing/variable/substituted CHS, unsupported regular routes, indirect physical ownership and encoder mismatch; cover1080p→720p capability fallback, pinned unsupported quick-bar hiding without losing the pin, cadence/playback metadata, EOF-sized/invalid MP4 rejection, private publication and cleanup. Maintained source and OPPO traces show dual-target CHS can synthesize a requested-FPS grid from one upstream report. The ready marked-export host tool separates visible source samples/s, repeats/unseen ticks, frame PTS FPS and slowdown while keeping `sensor_acquisition` UNVERIFIED; exit1 is insufficient evidence | Source ahead of27300; `tools/camera-slow-motion-reference/measure.py --frames ...` and OPPO records `camera-slow-motion-batch-timestamps-20261120.json` plus `camera-slow-motion-marked-export-20261120.json` | Genuine rearHFR unresolved. A future authorized test uses the exact known native chart/origin and decode order to report distinct samples over source time independently of playback; a120fps file with240 unique pictures can still represent30 samples/s, so unique pictures, ideal callbacks and perfect PTS do not pass acquisition | **CHS crash (27779, not live-verified fix):** a constrained high-speed session SIGABRTs the vendor provider (CSLAcquireDeviceHW); `HighSpeedGuard` (CPH2841 fingerprint) blocks every CHS route/capability, saved 120/240 fps or slow-mo is clamped to 60 fps at record start, debug-only override via DEBUG_PROBE.
| 28 | Bitrate selection / boundaries / actual conformance | Silent clamps removed; exact request or rejection; host measured1080p50 bridge admits200M before target geometry/FPS; recorder metrics and local reports validate exact finite requested bitrate rather than output inference | Canonical | SDR200M8K60 main/ultra/9.8x and all-four15M SDR10/8K60 timing passes retained; three15M SDR8/8K60529 pass; HDR200M511/514 five passes/three failures, HDR15M532 seven passes/3xPQ failure;537 verifies exact failed choices absent;570 retained packet windows reproduce outcomes;90 host cases now reject malformed requested-rate evidence while leaving ratios explicitly unqualified | In27295;27300 OS source; host workflow local | Output variability unfinished:3x15M SDR10 yields20.246M, HLG/PQ27.616/24.620M and200M about180M; physical moving-scene encoder-policy/effective-rate evidence and no-drop proof remain; exact request/ratio is not conformance |
| 29 | Sustained RAW versus HEVC | Both pipelines implemented; RAW operator no longer waits for idle during capture | Canonical | Main RAW1804frames/60.236s and HEVC1977frames/66.015s fully decode at29.932fps; exact RAW metadata, PCM/gyro and continuous HEVC audio pass | In27261; host operator updated locally | Baseline complete; remaining lens/geometry/rate/color cases unfinished, no equal-quality/precision claim |
| 30 | SDR8/SDR10/HLG/HDR10 color and cadence | Implemented exact color/session requests and owned cadence accounting; normal HDR profile provenance is bound to the opened camera and exact HLG/HDR10 transfer; host analysis can independently require requested limited/full range | Canonical |96-cell color coverage/retained sustained HDR passes; HDR200M511/514 five timing passes/three failures, HDR15M532 seven passes/3xPQ failure, all exact recorder-only/signalling/media proof; exclusions verified537;27295 host profile-provenance regressions pass;90 host analyzer cases now reject color-range substitution | In27295;27300 OS source; host workflow local | Output variability and optical/native-input qualification unfinished; bounded continuous goal closed565/569, no blanket8K/HDR60 acceptance |
| 31 | Generated test-video phone cleanup | Exact receipt/manifest provenance, independent preserved copies, per-file hashes, journaled MediaStore/file deletion and expected-removal reconciliation; maintained operators accept fresh explicit paths | Maintained preservation workflow |647 historical plus fourteen525, eleven541 and one568 exact test-video removals; independent569 checks all482 retained record hashes unchanged and132 unproven videos untouched; failure/endurance evidence off-device; eight515 host safety cases pass | Applied to authorized handset476-472,525-526,541-542,568-569 | Current cleanup complete, Home/camera/audio idle; no host deletion or further cleanup implied |
| 32 | Continuous most-demanding-mode endurance | Opt-in61-3600s run, preflight/twenty-second resources/foreground/output-growth, normal safety retirement and double-copy reservation implemented | Maintained parent/child/canonical recorder; explicit continuous reconciler,14 focused cases564, strict CLI gates and unchanged real529/532 regressions566 |544 full native/audio decode,567 every native hash/PTS,565 independent reconciliation:186742 frames/3126.4215s/59.729950fps/nine estimated intervals, zero reliable owned losses;157 samples/628 raw hashes, peak39C, thermal0;563 independently verifies483 records with exact retained-diagnostic-log exception;568/569 safely retires the test video and independently verifies482 retained records | Host workflow local; installed27290 | Bounded52-minute goal and cleanup pass for this mode/conditions. Host reserve stopped recording, not phone exhaustion; no thermal plateau, unlimited endurance, unplugged battery life, moving-scene freeze or exact200M conformance claim |
| 33 | Charging-path investigation and safe recovery | Source investigation/upstream/host module-feasibility review complete; isolated functional draft only | Existing Lineage/OEM implementation traced, not replaced; source/prebuilt equivalence and build closure unresolved | Kernel overtime0x200/charging disabled while75% controller allows charge; user reconnect restored charging and31% camera headroom; no driver runtime acceptance | N/A; no firmware/settings/security write | Permanent repair unqualified; preserve charge limiting and all protections; draft has no build/deployment authorization |
| 34 | Normal timelapse (`camera-timelapse`) | Existing RAW still interval owner is retained; a persisted Photo/Night Movie output control builds the configured spec and routes shutter start/stop/pause through the exact session. Rendered JPEG/HEIC reaches the Surface encoder with exact PTS; every accepted PTS must appear exactly once, the first codec picture must be key, the encoder sends a zero-length EOS at exclusive `frameCount/outputFps`, and mux success requires one successful stop | Canonical spec/collector/session/encoder + interval owner; saved mode recall retains movie output and legacy snapshots default it Off | The331-case debug/release integration gate and the full1,394-case debug/release matrices cover UI/config admission, explicit single-frame rejection,2-300 frames, exact PTS/count, first-key admission, sidecar/cleanup, EOS/end clock, stop failure, existing-output preservation and test bootstrap/order isolation;16 tests remain configured skips. Release27328 adds cache+exclusive-SAF movie and normal/Night manifest publication. A real camera3/0.6x2-frame movie/JSON pair decoded as HEVC1920×1080,30fps,2/2 exact frames with0 and33,333,333ns PTS and matching hashes | Integrated/deployed27328; the shared-output SAF boundary has one live normal-Timelapse pass; other intervals/Night/physical behavior remain | Next real Photon export must expand selected-track/end/count/FPS proof beyond the passing2-frame case. A VIDEO_ENCODE reader cannot use direct sensor matching; missing/ambiguous links stay unknown, and no new sidecar is requested. Capture timing, storage, night behavior and physical stop remain separate |
| 35 | Night-sky timelapse (`camera-night-sky-timelapse`) | Reuses Night/Astro alignment as the movie-frame source; capability admission requires manual sensor ISO/exposure bounds, a valid fixed focus, bounded Astro plan and slot interval. The interval owner keeps every DNG/JPEG/HEIC frame in one app-cache workspace, requires2+ aligned contributors, applies a bounded decoded-stack deflicker, encodes exact capture-slot/playback PTS, appends owned MP4 timing metadata and exclusively publishes the movie+manifest; storage/battery/thermal failure, Stop and cancellation delete the workspace and any uncommitted output | Existing Night/Astro/HDRX dependency plus the canonical timelapse session/encoder; no duplicated alignment stack | Planner, fixed-focus/ISO/exposure bounds, overlap rejection, luma feedback, deflicker, private-frame cleanup, guarded render, MP4 atom/PTS and persisted Astro/cadence recipe tests cover the live UI and host source boundaries. Thirty-one focused cases plus the16-group fixture prove5-exposure translation, exact capture clocks, JPEG materialization and16/16 advancing tracker hits. The OPPO `camera-night-sky-movie-reference-20261120` generate/compare pair remains; host controls and manifests explicitly mark physical sky acceptance UNVERIFIED | Integrated host/source path; no new device or real-sky qualification | Need actual Photon export from that source fixture, real RAW/HDRX sky stacks, MediaCodec decode, thermal/noise/storage and tracker/cadence acceptance, visible sky/fixed-star trail and flicker evidence; `camera-night-astro` remains the physical dependency |
| 36 | Hyperlapse (`camera-hyperlapse`) | Stable-ID offline mode owns2/4/8/16× silent1080p30 EIS source capture, exact-frame sampling, uncapped streamed output (the 600-frame cap was removed in 27661; hike presets 30/60/120x use low-fps capture), gyro-roll + visual motion correction, atomic cancellation/publication and retained original video; saved mode stores identity and speed | Canonical `HyperlapseCaptureSpec`, `HyperlapseVideoSource`, gyro path, motion/planner/pipeline, Video recorder finalizer and maintained More/Edit UI | Host mode, saved-mode, EIS admission, cancellation-inside-sampling/planning/materialization, publication-race, correction-scale, source-retention and recorder tests pass in the full debug/release matrices. Release27328 publishes the stabilized movie from cache through the same exclusive SAF primitive; focused shared-output selectors pass in both variants | Integrated/deployed27328; no physical Hyperlapse Bitmap/output qualification | Retain actual MMR Bitmap, known marker/PTS, planned slot/transform and same-run export; then qualify crop/borders, intentional motion, full gyro/readout alignment, EIS/rolling shutter, retained FOV, codec/FPS and thermals |
| 37 | Screen-off recording (`camera-screen-off-recording`) | Canonical recorder-only capture-session path is extended with a persisted Video Fn request, controller-startup restore, one-shot visible consent, a camera+microphone foreground-service lease promoted before `MediaRecorder.start()`, notification Stop through close/publication, no preview/RAW target, pause retention and cooperative stop; no `goToSleep` or device-admin/privileged API. Re-delivery of the same authorized `START` after foreground promotion is idempotent and cannot stop or invalidate the active owner | Existing `ScreenOffRecordingService` owns foreground lease; `CaptureController` writes only to an owned private temporary until complete publication and retains the canonical camera/recorder session; quick control owns persisted request | Host regressions cover Fn persistence/controller routing, consent ownership, foreground promotion-before-start, camera/microphone/notification preflight, runtime permission/storage/thermal guards, foreground types/Stop-through-finalization, no-partial-output cleanup, stale-lease rejection, Activity pause/resume without a reopen and duplicate post-promotion `START`; the focused service selector passes15/15. ROM lifecycle host trace shows no ordinary-timeout exception for a correctly typed visible-promoted service; later background restriction remains distinct. Paired power protocol is source-only at `research/camera-screen-off-power-measurement-20261120.json` | Integrated source host candidate newer than signed27356; no device qualification | A separately authorized run must start both visibly, compare equal unplugged steady workload windows ON→OFF then OFF→ON, prove the built-in panel is committed OFF and use valid nWh or µAh both arms. Both clips must finalize and advance chart/audio across off/wake; otherwise report no savings conclusion. Also require notification Stop, Home cleanup, no silent restart, permissions/service/thermal/storage and no active client/display |
| 38 | User-saved camera modes (`camera-saved-modes`) | b08b5274 owns versioned immutable named snapshots, allowlisted route/zoom/manual+auto controls, create/rename/delete/pin and stable-ID move/exact reorder; persisted list order defines pinned shortcut order. Backend exposes a ticketed recall transaction with route/mode-only staging followed by one rebind, owned manual/zoom replay and aggregated incompatibility reporting. UI and controller now run the OPPO provider-route guard before either can reserve recall ownership or mutate recall state/preferences | Delegated b08 UI/store; `CaptureController` owns `begin/canApply/complete/cancelSavedModeRecall`; Fragment forwards stable ready/cancel events and admission checks exact configured input, EIS/OIS, codec, bitrate, applicable interval and movie output | Store UUID preservation, order/type-safety, corruption and commit failure, original-preference recovery, two-ready sequencing, manual/zoom replay, Spot-WB reset, configured session diagnostics, user-visible errors, no-mutation ParamController rejection, lease/cancellation and real Fragment event forwarding pass in the scoped host gate. A focused guarded-route extension passes10/10 in debug/release: OPPO routes0/2/4 fail before journal/ticket/preferences/rebind, while the supported route retains the existing recall path. Signed27356's packaged DEX carries both UI and controller guards, but later P0 source makes that package source-stale | Signed same-signer27356 candidate available off-device; not installed, current, or device-qualified | A replacement candidate plus a separately admitted install must verify every saved sensor/zoom/ISO/exposure/WB/color/focus/stabilization/resolution/codec/fps/interval/movie value, including guarded-route refusal, ordering, rename, pin, migration and physical failure/background recovery |
| 39 | Scrollable pinned mode bar and mode manager (`camera-mode-bar-manager`) | More sheet now owns stable capture IDs, final permanent …, four-column grid, Edit plus/minus pinning, named saved tiles, `v1` enum-order migration to `v2` identities and persisted quick order | Delegated b08 UI/store; existing CameraUIViewImpl/QuickModeOrder/CaptureModeOverrides/MoreModesScreen live-picker surface. Saved tiles delegate through item38 and inherit its fail-closed provider-route guard | The331-case integrated debug/release gate covers legacy migration, four advanced IDs, exact timelapse/slow/screen-off routing, grid/store/dialog, pin/move/unpin, recovery journal, stale-post rejection and real picker admission; landscape/accessibility/physical persistence remain | Signed27356 includes the mode manager/current saved-route integration; not installed or device qualified | Must retain Photo/Video family dispatch, touch targets, scrolling, four-column/landscape layout, pinned-state persistence and camera busy guards; verify saved-tile guarded-route behavior after a separately admitted install |
| 40 | Panorama (`camera-panorama`) | Appended real mode; one guarded gyro sweep owns2-16 private rendered JPEGs, circular25-35% overlap, fixed AE/AWB/focus/lens, finish/cancel/back lifecycle, JPEG-per-shot RAW/HEIC override without preference mutation, arm64 OpenCV spherical detail stitch, EXIF+GPano+manifest publication and armv7 explicit-unavailable path | Canonical `CaptureController`/`PanoramaCaptureSession` state, interval raw saver and JNI `PanoramaStitcher`; no parallel session/pipeline implementation ships |1332 full debug/release JVM cases pass with16configured skips; real callback dispatch, observer retirement, private-cache cleanup, initial-drift/direction/jump, manifest, GPano, ABI/mode, focus/3A and publish/cancel paths are host-covered. Release27328 moves final JPEG/JSON temporaries to cache and publishes each through the exclusive SAF path; the19-case shared-output selector passes in both variants | Integrated/deployed27328; native visual/runtime/device unqualified | Qualify real gyro sweep, lock continuity, at least2 and16-frame runs, registration/seam/output EXIF/GPano viewer compatibility, full-res peak RSS/thermal/cancel latency, gallery scan and all back/Home/mode/pause paths Auto horizontal/vertical sweep detection (host-tested only; see CAMERA_HANDOFF "Panorama auto sweep axis"): handset sweeps in all four directions and the elevation sign remain unqualified. |
| 41 | Super Steady Hike / run (`camera-super-steady`) | Dedicated stable Video mode; exact4K30 HEVC source, elapsed-realtime Camera2/gyro/rotation clock, bounded MediaRecorder/CaptureResult suffix alignment, consecutive frame/readout/sequence admission,512×384 FlowNet pair identity, gyro+flow+rotation/horizon transform, row-aware rolling-shutter crop, aligned audio and1x1080p30 output. One exclusive SAF/cache reservation and one encoder owner validate every frame/PTS and publish the complete video/manifest pair while retaining/scanning the original on cancel/failure. Native zoom, exact route, timestamp source, encoder support, FlowNet readiness and capture/render guardrails are fail-closed; zero-length EOS is not a picture. Caller labels, PTS-only fixtures and locally derived hashes remain unverified; genuine admission requires opaque evidence created only after owned recorder dimensions, source identity and Camera2 timing align | Canonical `SuperSteadyMediaAlignment`, `SuperSteadyCaptureSpec`, `CaptureController`/`Gyro`, latest estimator/clock/capability/reservation contracts and `SuperSteadyMoviePipeline`; no parallel runtime ships. 8K stays unavailable until exact physical producer proof | Full debug/release matrices each pass1,396 cases with16configured skips. Installed27330 accepts one real camera5/9.8x4K30 run by discarding2 video/1 timing startup frames and3 trailing video frames:80 source pictures produce75 verified1080p HEVC/30fps pictures plus117 AAC frames,75 admitted/74 stabilized manifest rows and no decode error. The new producer-proof gate's focused capability/planner/pipeline selector passes10/10. The historical camera3 hard denial is removed, but that route has not been rerun | Integrated source newer than signed27356; installed27330 retains the bounded camera5 source-to-output pass, while current moving quality, axes/intrinsics, jitter/horizon, FOV, battery/thermal and8K remain unqualified | Real moving walk/run/hike paired source/stabilized evidence remains required, including deliberate-motion velocity/path, static-feature jitter/p95/horizon, crop/borders/FOV, exact codec/FPS/bitrate, sensor/readout alignment, thermal/battery and cancellation/no-publication. Crop/EIS, PTS-only and host fixtures cannot pass |
| 42 | Cross-device extended capability qualification (`camera-device-probing`) | Quick suite implemented (Settings > Setup > Device capability test; `probe/`). Live 27764: ~20 s, lenses 0/2/3/4/5, RAW, APV 4K30, HDR/HLG VERIFIED; 8K30/8K60/APV 8K OPENED (encoder drain, no clip written); front lens, HFR 120/240, lens 6, 4K60 fixed offline afterwards (pending live re-run). Live 27772 (~31-35 s): lenses 0/2/3/4/5, RAW, 4K60, 8K30/60, APV 4K30/8K30, HDR/HLG VERIFIED; lens 1, lens 6, HFR 120/240 FAILED. 27775 (offline only, not live-verified): lens probe tolerates a failed capture if a later frame arrives and tries up to 5 YUV/JPEG/PRIVATE/RAW 640x480/1280x720 combinations; HFR probe tries the record surface alone, then adds a drained EGL preview (`DrainedPreview`), deadline 16 s. FAILED/UNSTABLE/disabled results route the matching picker choice through the confirm dialog (`ProbeGate`); Complete/Selected suites still planned. Original plan: use conservative advertised defaults until the user explicitly runs a Quick, Complete or Selected on-demand suite. Sequential bounded probes must prove lenses, RAW,4K/60,8K, slow motion, stabilization, HDR/night and audio codecs through real Camera2 open/configure/capture/encode paths. Results persist by device, ROM, HAL/Camera2 and app fingerprint as advertised/opened/verified; runtime failures own the affected route instead of promoting advertised capability | Canonical app settings, Camera2 capability inventory, measured-mode/failure ownership and mode UI are the intended surfaces; known-phone profiles, including an independently verified OPPO Find X9 Ultra profile, may optimize ordering or default selections but cannot override an exact probe or failure | No runtime device probing or cross-phone qualification is claimed. Suites are designed to finish within one minute where the selected paths permit; each probe is sequential, cancellable, bounded and preceded by thermal/storage/foreground checks. No silent continuous background probing is allowed | Not deployed or current-install qualified | Implement and test the decomposition and acceptance criteria below. Re-probe after relevant OS/app changes; keep any supported-phone list separate from per-device runtime evidence. A failed/unknown capability is not silently exposed as stable, and normal-mode controls must remain recoverable in extended settings | **hfr-120/240 skipped by default** (UNVERIFIED "unsupported on this firmware: high-speed sessions crash the camera provider"); gated DEBUG_PROBE can still run them. Debug `--es idle baseline|noraw|fps30|both` toggles the idle Video session for CPU A/B.

### Item42 portability plan and acceptance

1. **Safe defaults and fingerprints.** Build one conservative startup policy
   from runtime CameraCharacteristics, session/stream combinations and codec
   availability, without treating an advertised tuple as verified. Bind every
   result to the device product/model, ROM/build, HAL and Camera2 identities,
   camera IDs/logical members, codec names and app version/source identity.
   Known-phone presets may shorten or order probes; they do not replace runtime
   admission, and a stale fingerprint requires re-test.
2. **Bounded suite runner.** Provide `Quick`, `Complete` and `Selected` suites.
   Each suite walks selected capabilities sequentially, with one camera/session/
   recorder owner, fixed per-probe deadlines and visible cancellation/progress.
   Quick and suitable Complete/Selected paths should finish in under one minute;
   unsupported, slow or thermal-limited paths must report duration/status rather
   than silently exceed the bound. There is no periodic or background scan.
3. **Real probe evidence.** Qualify lenses and requested tuples by actual
   Camera2 open, stream/session configure, preview or still capture, and where
   applicable MediaCodec/MediaRecorder output and decode/readback. Probe RAW,
   4K/60,8K, slow motion, stabilization, HDR/night and audio codecs only through
   their real owned path. A capabilities-only match, open-only success or
   metadata copy is `advertised`/`opened`, never `verified`.
4. **Durable state and failure ownership.** Store `advertised`, `opened`,
   `verified`, `unverified`, `failed` and `unstable` per exact route/tuple,
   preserving the timestamp, source/output identities and failure phase. A
   failed real probe disables only the exact affected route or mode; unrelated
   capabilities remain usable. Show a failure dialog with **Disable mode**,
   **Retry** and **Keep unstable**. Disabled modes leave the normal picker but
   remain listed in extended settings for review, re-test or explicit recovery.
5. **Runtime and UI integration.** Normal mode/lens controls consume the verified
   conservative profile, not raw capability claims. The extended settings flow
   exposes suite selection, persisted state/reasons, progress, cancellation and
   the recovery controls. Mode promotion, saved-mode recall and known presets
   must all respect failed/unknown routes before reserving capture ownership.
6. **Safety and runtime invalidation.** Admit each probe only after foreground,
   exclusive camera/audio ownership, storage, battery and thermal checks.
   Stop/cancel releases camera, recorder, encoder and temporary output without
   publication. A live configure/capture/encode failure immediately
   de-promotes that exact result. Relevant OS, ROM, HAL, Camera2, camera-provider
   or app fingerprint changes invalidate dependent results and schedule an
   explicit re-test, never an automatic background run.
7. **Regression and portability evidence.** Unit/integration coverage must
   prove bounded ordering, ownership, cancellation, fingerprint migration,
   exact-state transitions, failure-dialog choices, disabled-mode recovery and
   no-background-probe behavior. A real device acceptance is separate for each
   verified tuple and requires owned Camera2/encoder/output evidence. Maintain
   any supported-phone list as documentation for discovery/support expectations,
   distinct from device-generated probe results; it cannot override a fresh
   runtime failure.

Item42 is complete only when the conservative defaults are exercised on at
least one unprofiled phone and one existing known phone, Quick/Complete/Selected
suite persistence and duration are host/device-covered, every advertised
promotion has exact owned-route evidence or remains non-verified, failure and
recovery UI are regression-tested, normal UI excludes disabled modes while
extended settings can restore them, OS/app fingerprint invalidation is proven,
and no device or background path can silently probe or continuously expand
capabilities.

The preceding completed preservation is762 records in
`device-data-20261113-rates-27264-postqa`: all738 previous paths/media remain;
all24 new normal-Fn MP4 hashes match their receipts. Independent device
readback and the exact preserved-root alias pass. All rear normal1080p30
HEVC/SDR8 settings, main1x and Home camera/audio idle are verified.
The Android app at that checkpoint was27264 with the original signer, UID and grants.
The immediate Home observer initially preceded asynchronous camera release;
that failure is retained separately from fresh idle proof and final readback.
The sustained baseline has uniform RAW timestamp spacing and no HEVC encoded
timing gaps; one HEVC sensor-ledger gap remains separate. Different actual
geometries/durations yield164.475/12.587MB/s container throughput, not an
equal-quality or sensor-precision comparison. Original HDR and Home-retirement
failures remain retained.

All36 exact rear720p/1080p/4K25/50/90 Lab trials are complete, with13898
fully decoded video frames and complete audio decode. All24 exact25/50fps
cells pass unchanged average-rate/output checks;50fps retains19 encoded gaps.
All12 exact90fps requests deliver30.062–60.040fps and fail. Rate-control
variability remains explicit: these are not bitrate-conformance/no-drop passes.
The canonical measured-mode table now admits those24 HEVC SDR8 tuples in
installed27264, with unchanged saved FPS indices and rejection of untested
HDR/8K25 or failed90fps. Full regression/package passes1091 Java cases.
Normal-Fn qualification111 now passes all24 real recording/decode cells:
8169 decoded video frames, complete audio decode,25.010–25.052/49.478–50.106fps.
The50fps trials retain19 encoded gaps;50Mbit/s requests span16.718–62.783Mbit/s.
This closes the scoped promotion, not bitrate/no-drop or broader matrix
acceptance. The initial107 operator failure occurred before capture because
25fps was offscreen, not disabled.
Bounded horizontal FPS-row scrolling now has five passing host regressions;
the original failure and both earlier exhausted build attempts remain retained.

The preceding complete preservation/readback verifies770 records in
`device-data-20261113-eightk-27264-preinstall`, with its exact preserved-root
alias ending`eightk-27264-preinstall-root`. All762 earlier paths/media remain;
eight new8K clips match their capture hashes. The measured Lab additions are
main/3x25fps and ultra-wide/9.8x25/30/50fps, with2343 fully decoded video frames,
complete audio decode and two encoded gaps. Current installed27265 admits
those exact HEVC SDR8 combinations through normal Fn, retaining the exact
firmware/regular-session guard and original signer/UID/grants. Its full Java
suite passes1092 cases. Actual eight-cell normal-Fn qualification132 passes
all2349 decoded video frames/audio, unchanged rate/output checks and zero
encoded timing gaps. Final137 preservation/readback verifies778 records in
`device-data-20261113-eightk-27265-postqa`, retaining all770 preceding paths/
media and exact hashes for the eight new clips. Normal settings and Home
camera/audio idle are restored; installed/local equality precedes removal
of the exact consumed host APK. This remains separate from Lab/install proof.
No8K HDR/SDR10,60fps or higher,9K or native8K input claim is promoted.

Current27266 also fixes SAF appending`.csv` to the custom`.gcsv` gyro sidecar.
The red Java storage-boundary regression remains retained; the complete
regression passes1093 Java/63 host cases. In-place delivery independently
verifies782 records, original signer/UID/grants and15 native equalities.
Actual RGB10/P210 short controls now produce all four exact files and fully
decode70/102 video frames, continuous FLAC, gyro and matching clock counts.
RGB10 still fails30fps at21.741fps; P210 passes29.932fps. A subsequent P210
one-minute control fully decodes1800 frames over60.303seconds at29.833fps,
with six encoded gaps,484 continuous FLAC blocks and24349 gyro samples.
This closes bounded sustained P210 format/average-rate/integrity, not effective
GPU precision, physical AV sync/sample-zero or combined128MiB allocation.
Exact packet/decoded timestamps agree, but source-to-container one-tick
precision fails, and only757/1800 source log records survive the sustained
log-ring wrap. APV remains internal/unqualified; P210 stays default-off.
Final preservation/readback verifies794 records in
`device-data-20261113-apv-27266-postqa`, with its exact preserved-root alias.
All782 prior paths/media remain, all12 new APV hashes match, normal settings/
APV-only keys and Home camera/audio idle are restored, and exact installed/
local equality precedes consumed APK removal. Original failures stay retained.
The host capture operator now archives hashed source-progress logs separately
from final retirement evidence;64 host cases pass, including RAW/APV log-wrap
and lost-final-evidence regressions. Real sustained telemetry requalification
185/187 now retains all1805 source records, not inferred from that test.
Offline169 matches all172 short APV
timestamps to the public Android muxer's sub100us duration-coalescing model;
plain90kHz rounding does not explain them. Exact OEM source is unauthenticated,
and the source precision gate is neither repaired nor relaxed.
Subsequent normal-Fn endpoint166 completes24 actual4K60 Main10 SDR/HLG/PQ
clips across four rear lenses at50/200Mbit/s:12285 video frames/all stereo
audio fully decode,18 strict format/rate passes, six rate failures and564
encoded gaps. Main HDR remains42.105–47.898fps/237.320–244.875Mbit/s;
ultra-wide SDR50M58.744917fps and3xPQ200M58.783141fps also fail unchanged
rate checks. Exact request logs pass; output conformance is not claimed.
Full181 preservation/readback verifies818 records, all794 preceding paths/
media and24 exact new clip hashes. Normal settings/Home idle are restored.
Remaining non-main color endurance and performance/rate-control work stays open.
Actual185/187 sustained P210 fully decodes1805 frames/60.303s/29.916fps,
with one encoded gap, continuous FLAC/gyro/counts and complete1805/1805 source
records. The333.556microsecond source-to-container precision failure remains.
Reference model193 matches all1977 short/sustained PTS exactly, without changing
that gate or authenticating the OEM writer. Full186 preservation/readback
verifies822 records and exact four new APV hashes; all818 preceding paths/media,
normal settings/APV test keys and Home idle pass.
The pre-copy transfer/preservation reserve now covers MP4 as well as RAW/APV;
red188 is retained and64 host cases189 pass. The nine-case non-main4K60 color
endurance run190 was interrupted by host `ENOSPC` after three SDR recordings.
Recovered coverage195 and a fresh independent9.8x decode establish three bounded
one-minute SDR passes:11786 frames/continuous audio,58.967–59.920fps, seven
encoded gaps and at least66seconds encoded/owned-sensor spans. Original failures
and truncated reports remain retained. Recovery191 restores normal settings/Home
idle; full192 preservation/readback verifies825 records, every822 prior path/media
and three exact new clip hashes. Shared atomic JSON publication now prevents
truncating earlier receipts on write/fsync/replace failures;65 host cases194 pass.
All six remaining HLG/PQ endurance cases pass196 full audio/video decode,
strict format/average-rate and at least60-second encoded/owned-sensor spans.
Combined coverage199 contains all nine non-main SDR10/HLG/PQ endurance cells,
35333 frames, continuous stereo audio and21 encoded gaps, all on3x.
Measured58.966973–59.920107fps and49.984046–62.743342Mbit/s against50Mbit/s
are bounded endurance results, not bitrate/no-drop/native-precision acceptance.
Full198 preservation/readback verifies831 records, every825 prior path/media
and six exact new clip hashes, with normal settings and Home camera/audio idle.
Four explicit rear8K60 SDR8 Lab trials200 now fully decode2141 frames/audio.
Main/ultra-wide/9.8x pass59.779/58.968/59.904fps with no encoded gaps;
3x58.632fps/eight gaps fails unchanged strict rate acceptance. Only the three
passing lens/SDR8 combinations have Fn admission. Full203 regression/package
passes1094 Java cases;65 host cases206 pass. Full205 preservation/readback
verifies835 records, all831 previous paths/media and four exact new hashes.
In-place delivery207 installs27267 with original signer/UID/grants and15 native
equalities, independently reverifying835 records. Actual ordinary-Fn209/211
passes all three newly admitted routes:1610 fully decoded frames/audio,
58.968–59.904fps and zero encoded gaps. Final210 preservation/readback
verifies838 records, all835 preceding paths/media and three exact new hashes.
Normal settings/Home idle and fresh installed/local equality pass before exact
consumed-APK removal212. Twelve rear8K30 Main10 SDR/HLG/PQ Lab cells213 are
now separately attempted: four Main10 SDR passes fully decode1077 frames/audio
at29.564–29.952fps; eight HLG/PQ attempts fail actual Camera2 configuration
with ENOSYS(-38), zero active frames and retained empty files.
Full214 preservation/readback verifies850 records, every838 previous path/media
and twelve new files;216 independently matches all twelve capture hashes,
including failed empty outputs. Ten UI-operator tests215 pass after retaining
failed child receipts and adding exact checked-switch readback.
The eight-cell recorder-only alternative217 stopped in the host UI operator:
the setting title was clipped at the bottom of the viewport, with its switch
offscreen. No recorder-only capture occurred; these are not eight hardware
failures. The bounded scroll/readback correction and owned-settings recovery now pass
real-device restoration220, with unchanged MP4 inventory and Home idle.
Original217 and its failed restoration remain retained.
Fresh221/232 recorder-only8K30 HLG/PQ passes all eight rear cells:2157 fully
decoded frames/continuous audio,29.564–30.000fps and one encoded gap.
Actual50Mbit/s requests yield49.725–56.967Mbit/s, not blanket conformance.
Full224 preservation/readback verifies858 records, every850 preceding path/
media and all eight new capture hashes. The preview-freeze opt-in is explicit.
Build27268 packages scoped8K30 Main10 SDR and recorder-only HDR Fn admission;
47 Fn cases and the full1096-case Java suite pass. Delivery230 retains original
signer/UID/grants,15 native equalities and all858 independently verified records.
Actual ordinary-Fn HDR233/235 now passes all eight routes:2156 fully decoded
frames/continuous audio,29.564–29.944fps and zero encoded gaps.
Full234 preservation/readback verifies866 records, all858 preceding paths/media
and eight exact new hashes. Normal settings/Home idle are restored; fresh
installed equality precedes exact consumed-APK removal236.
All four SDR10 Fn237/245 routes now pass1077 frames at29.564–29.952fps,
with continuous audio and zero encoded gaps. All four8K50 SDR10 Lab239 routes
pass1839 frames at49.200–49.962fps, also with continuous audio and zero gaps.
Six original50/60fps analyzer failures were host150second FFmpeg deadlines,
not established camera failures. Fresh247-50 reanalysis recovered the two50fps
originals without recapture or relaxed rate/format checks.247-60 also passes all
four originals:2140 frames,58.854–59.904fps, seven gaps and continuous audio.
Preservation238/240/242 independently verifies870/874/878 records and every
preceding path/media. Original failed analyses remain unchanged.
27269 packages higher-rate color promotion and the scoped HDR guide; full250
passes1097 Java cases and host251 passes65 maintained/20 session cases.
Delivery253 verified878 records before in-place installation; its post-install
check found one already-trashed JPEG absent.254 retains/verifies that content
in the original preservation and independently verifies all877 current records,
every other original path/byte, original signer/UID/grants and native equality.
No removal actor is established; no gallery restoration/deletion was performed.
The original failed equality check remains. Actual Fn255–259 qualification
now passes all eight8K50/60 Main10 SDR routes:3932 fully decoded frames/audio,
three encoded gaps and exact preserved hashes. Preservation258 verifies885
records, every preceding path/media, normal settings and Home idle.
27271 repairs guide clipping by placing concise HDR guidance/active warning
first; both are visually verified through actual263 screenshots. Full261
packaging passes1097 Java cases; original260 test-worker OOM remains retained.
In-place delivery verifies all885 records before/after with original signer/
UID/grants and15 native equalities. Final264 independently readback-verifies
all885 current records and preserves the explicit254 exception; fresh installed
equality precedes exact consumed-APK removal.
The next finite Lab roster explicitly retains all72 unadvertised rear25/50fps
Main10 SDR/HLG/PQ cells at720p/1080p/4K and50Mbit/s. A separate bounded4K60
recorder-only HLG/PQ roster permits exact50/200Mbit/s alternatives. All20 host
UI/roster regressions at that checkpoint pass; neither roster is device
acceptance before execution. Current265 extends these to21 passing cases and
verifies the exact24-cell rear240/560 SDR8 roster. The finite266–277 chain
has attempted all24 requests; none qualifies. All six restoration/preservation
stages pass, ending at909 independently verified records. Corrected278
reconciles all original outcomes, including unavailable owned results on4K560;
the original final host-report parsing failure remains retained. The next
279–290 chain is executing the72 lower25/50 color cells. Sensor-time acquisition
and actual slowed playback remain separate gates; a label or retimed lower-rate
capture is not acceptance.
Other matrix/rate/color cells remain unfinished.

## User-requested completion checklist (2026-11-11)

Priority order: finish and test camera basics, then qualify continuous video
autofocus with phase-detection support, then face-tracking autofocus. Existing
implementation and historical tests do not close missing device qualification.
Reuse the canonical implementation and retained evidence rather than adding
parallel implementations or repeating completed matrix cells without a reason.

- **Resolutions and frame rates:** retain the existing rear-camera/all-zoom
  matrix through supported8K/4K and240fps combinations. Distinguish advertised,
  actually working, failed and unadvertised routes; rear HFR remains open,
  while front-camera work is excluded. Experimental8K50 is separate, not verified9K50.
- **Promote measured modes into normal Fn:** advertisement is not a permanent
  veto. Enable independently working output/rate/lens/codec/color combinations
  through their actual tested session route, scoped to the tested firmware.
  Keep untested probes explicit; never promote100/120fps because a clip delivers
  only60fps. Small losses remain advisory and must not remove usable modes.
  Promotion of rear4K60 and main/3x8K30/50 is implemented, host-tested and
  installed on27261 after four fresh8K rate/decode passes. Actual normal-Fn
  recording/decode checks pass main4K60 SDR and main/3x8K50. Main4K60 HDR10/PQ
  still delivers44.067fps/243.498Mbit/s against60fps/100Mbit/s requested;
  that failure is retained, not counted as a pass. Final preservation/readback
  verifies698 records, all694 preinstall paths and unchanged prior media.
  Normal settings are restored and camera/audio are idle. This UI correction
  is complete; general HDR cadence/bitrate qualification remains open.
- **Explicit4K high-rate tests:** include3840x2160 at60,100 and120fps.
  Check existing implementation and capability evidence, implement missing
  exact-mode wiring where feasible, and attempt separately identified
  experimental routes when appropriate. Measure actual encoded dimensions,
  frame cadence, timing gaps, bitrate and complete video/audio decode; retain
  output and report explicit failures without silently lowering size or FPS.
  Normal4K60 remains unadvertised, but all four regular-session Lab SDR8/
  Main10 SDR routes now pass short actual rate/decode checks. All four4K100/
  120 requests record/decode at lower rates, not their requested100/120fps;
  the separate direct4K120 public high-speed startup still fails inside the
  OEM stack. All four SDR8 routes now pass at least60-second4K60 encoded/sensor
  spans, as do distinct main HLG/PQ recordings. Remaining lens/color endurance
  and genuine100/120fps qualification remain open.
- **Bitrates:** implement any missing selection/admission wiring and test
  supported bitrate settings through actual recording. Compare requested versus
  measured output bitrate, full video/audio decode, frame cadence, sustained
  storage/thermal behavior and explicit rejection without silent fallback.
- **RAW versus H.265/HEVC:** reuse the existing RAW metadata and HLG/APV tasks;
  add a real sustained comparison of Bayer RAW/MCRAW and rendered HEVC across
  their supported size/rate/bitrate settings. Verify RAW pixels/metadata, video,
  audio and frame gaps. RAW-derived APV is not Bayer RAW.
- **HDR and color:** extend existing HLG qualification to explicitly track
  HDR10/PQ, HLG and SDR8/SDR10 with relevant bitrate boundaries. Preserve the
  completed96-cell rear color evidence; encoded tags alone do not prove optical
  HDR or native input precision.
- **Continuous video autofocus and phase detection:** retain existing AF
  controls, implement any missing integration and test moving-subject
  acquisition, near/far transitions, tracking and recovery while recording.
  Verify whether the device/HAL exposes or demonstrably uses PDAF; Camera2
  continuous-video AF alone is not proof of phase detection. Report a hardware
  or HAL limitation explicitly rather than claiming software can create PDAF.
- **Face-tracking autofocus:** retain existing capability/geometry-gated
  face/eye controls and finish real face-target tests for acquisition, movement,
  loss/reacquisition and recording/zoom/lens transitions. Verify actual focus,
  not just a detection box; clearly identify unsupported camera routes.

Primary OEM cross-check: OPPO's [Chinese specifications](https://www.oppo.com/cn/smartphones/series-find-x/find-x9-ultra/specs/)
identify Find X9 Ultra as PMA110; its [global specifications](https://www.oppo.com/en/smartphones/series-find-x/find-x9-ultra/specs/)
identify CPH2841. Both advertise autofocus on the four imaging rear cameras
and front camera, plus rear4K120 and front4K60. These are OEM product claims,
not proof that PhotonCamera's current public HAL route works. In particular,
the inspected specifications say AF, not which phase-detection algorithm or
third-party control contract is used. Do not label the retained front/HFR
failures as missing physical camera capability, or claim PDAF engagement from
continuous-video AF alone. Physical focus/tracking and a compatible working
public/OEM route remain required.

Small frame losses must not disable modes. A reliable ordinary-camera cadence
deficit of10% or more may produce an advisory warning, but recording/output
retention stays enabled. Actual startup failures remain explicit errors.

## Current basics priority (2026-11-11)

The user requested supported resolutions through8K/4K, frame rates through240,
color modes, every camera and zoom, with real dropped-frame/output testing,
and explicitly authorized the necessary integrated implementation, bounded
builds, in-place delivery and device tests. Historical numbered allocations
remain spent; their operators are not being replayed.

**Not complete.** The latest integrated27261 is installed with the original
signer/UID/grants and verified preserved data. Shared FPS/camera/session
admission, ordinary cadence and exact CHS callback ownership are implemented.
Complete Java regressions cover1089 cases across120 classes with0
failures/errors and16 skipped; all42 maintained video host-tool cases pass.
The stable100fps selection and explicit4K60/100/120 SDR8 Lab presets are
delivered. All12 rear4K60/100/120 SDR8 targets were actually attempted:
all four60fps routes pass short strict-rate/decode checks, while100/120
deliver about60fps, or30fps on9.8x, retaining their original strict failures.
All four4K60 Main10 SDR cells also pass; non-main HLG/PQ cells pass, while
main HLG/PQ initially deliver about44fps despite complete10-bit/HDR-signalled
decode and continuous audio. A distinct cooler27257 main HLG control improves
to57.582fps but still fails the unchanged2% rate tolerance. This is not a
performance-fix claim. Main SDR8 bitrate requests50/200Mbit/s produce
50.462/184.521Mbit/s at59.777fps; main HLG50/100/200 requests instead produce
about232–237Mbit/s in27256 trials. Independent packet-byte/presentation-span
measurement confirms this is actual output, not merely bitrate metadata.
Exact app-side50/100/200Mbit/s requests across all four4K60 colors and rejection
without fallback are covered by the39-case green recorder/admission follow-up;
no encoder performance fix or new device acceptance is claimed.
All four rear4K60 SDR8 routes now pass at least60-second encoded/sensor spans:
0.6x58.967fps/0 encoded gaps; main59.584fps/10;3x59.370fps/10;
9.8x59.905fps/0. Sustained main HLG/PQ also pass59.768/59.571fps with11/24
encoded gaps, continuous audio and genuine10-bit BT2020 HLG/PQ signalling.
All request100Mbit/s; main HLG/PQ actually produce141.873/142.050Mbit/s.
These are27257 results under differing conditions, not a throughput repair,
no-drop claim or replacement for the original failed trials.
Remaining lens/color endurance, bitrate conformance and optical color/focus
qualification remain open.
Live ordinary Fn bitrate controls exposed a separate app-side15Mbit/s
selection defect: an undisclosed30–130Mbit/s clamp changed the actual request.
Build27258 removes that clamp/profile fallback, validates positive overflow-safe
requests and explicitly rejects unavailable ordinary bitrates without changing
the selection. Actual main1080p30 HEVC15/30M now delivers15.198/30.965Mbit/s;
AVC15M delivers17.735Mbit/s and HLG15M19.326Mbit/s. Exact request logs and all
four strict-rate/full-audio/video controls pass with no encoded gaps.
The retained4K60 Lab control also passes. Remaining encoder overshoot and other
bitrate/mode boundaries are still open; ordinary200M stays explicitly unavailable.
The post-finalization10% warning is advisory only;27257 also covers owned
recorder-buffer losses that result-only cadence can miss, with explicit
duplicate/invalid loss-frame guards and no decoded-drop claim. Small losses
never disable modes. Recovery budgets reset only after an owned positive
preview timestamp, not merely a HAL open/configuration. Neither fix repairs
front or proprietary HFR mode selection. All698 current records are
preserved/readback verified, including the final restored settings. Settings-only
restoration returned all rear lenses to1080p30 HEVC/SDR8 and native main1x;
the phone is Home with no camera/audio writers. The27261 post-QA snapshot adds
exactly four new MP4 paths and removes no694-record preinstall paths; all
previous media are unchanged. The earlier27258 snapshot added five MP4 paths;
its original log, subsequently rotated by the app, remains preserved.
The user resolved charging/USB consent; original battery/thermal/storage guards
remain enforced. The complete Java suite passes
1089 cases/120 classes with16 skips and no failures/errors; canonical native
RAW passes192 format roundtrips/264 geometry cases without a new device claim.
Four rear photos and rear1080p30 captures have actual
save/full-decode evidence. Main720p24,1080p60,4K30 SDR and selected1080p30
SDR10/HLG/PQ plus4K30 HLG and PQ pass decoded format/rate/audio checks.
Real all-rear-lens zoom transitions, zoom while recording and slow Photo
pinching now pass after correcting crop/ratio handling, advertised zoom limits
and per-gesture detent accumulation. These are current-request/result and
saved-video checks, not optical FOV/focus qualification. The66.19-second
ordinary1080p30 clip has1983 frames/no encoded timing gaps, but one sensor
timestamp anomaly remains; no physical no-drop claim is made.
The expanded36-cell ordinary rear matrix has32 actual full video/audio
decode/format/average-rate passes: every rear lens at720p/1080p24/30/60 and
4K24/30. Four4K60 cells were unavailable under the original strict advertised
policy;27261 now admits their separately measured regular-session routes.
Across10235 decoded
frames,3x720p60 has one approximately two-period encoded timestamp gap;
all32 clips have sensor-ledger gaps. A valid average rate is not no-drop
acceptance. All24 all-rear1080p/4K30 Main10/HLG/PQ cases also passed complete
decode/format/average-rate checks:6567 frames and no encoded timestamp gaps.
These remain explicit Lab routes, not optical HDR or input-bit-precision proof.
The sustained3x720p60 investigation reproduced14 encoded gaps/3925 frames;
EIS-off still has9 gaps/3929 frames. Both roughly66-second clips fully decode
with continuous audio, but neither is no-drop. Original EIS was restored.
The capture-rate-removal hypothesis did not fix the issue;27252 restores the
original equal capture/playback-rate policy, preserving unclipped high-rate
configuration. Fresh27251 sustained HEVC
main1080p30 has1983 frames/29.93238fps/no encoded gaps. Sustained3x720p60
still has12 encoded gaps/3926 frames/59.38179fps and13 sensor-ledger gaps.
Both fully decode with continuous audio. AVC3x720p60 still has8 encoded gaps;
neither codec switching nor capture-rate removal is a frame-gap cure.
Another33 Main10/HLG/PQ boundary cases pass full format/average-rate/audio
checks across720p24/60,1080p24/60 and4K24:14929 decoded frames/16 encoded
gaps. This expands coverage, not exhaustive color/FPS qualification. A failed
cooling prerequisite was accidentally followed by the18-case batch; the
per-case40-degree hard guard held, but these are not cooled-control results.
On27252 sustained3x1080p60 HLG with live preview has20 encoded gaps.
The actual recorder-only control is worse:57.477fps/135 gaps, failing the
unchanged60fps check despite complete video/audio decode. Original
recorder-only-off and normal rear settings have been restored; no frozen-preview
default or performance improvement is proposed.

The final39 missing advertised rear color cells are now completed on27253:
main720p30 plus other rear lenses720p24/30,1080p24 and4K24, each Main10
SDR/HLG10/PQ. All9174 frames and audio fully decode with requested-format/
average-rate checks and no encoded gaps; all39 sensor ledgers still have one
gap. The exact combined96-cell set across27250/27251/27253 was audited
against its expected keys, original capture/analysis JSON and current media
SHA256s:30670 decoded frames,16 encoded gaps across eight clips and112
sensor-ledger gaps. This completes bounded advertised rear color coverage,
not96 reruns on the current build, endurance, optical HDR or no-drop.

Device error/disconnect handling now checks the exact video device, open epoch
and generation before failing its owned recording and notifying the user.
Six new real-callback regressions cover current, foreign, stale, idle and
already-closing cases. The delivered27253 visibly showed the recording-failure
toast during one real4K120 error, kept the partial output and released audio.
A subsequent ordinary1080p30 recording fully decoded484 frames at30.01000fps,
with no encoded timing gaps and continuous stereo48kHz audio. All592
pre/post-install data records, signer, UID and permission states were verified.
This closes a silent-failure/ownership bug, not the underlying HFR limitation.

Delivered27254 also fixes a genuine optional `FLASH_STATE` null-unboxing crash
at the actual preview callback boundary. The production NPE reproduced in
red23; red22 instead exposed a test-fixture failure and remains separately
retained. Green24 covers120 absent-metadata callbacks/UI delivery/stale-state
clearing and all five present flash states. Build25 packages the combined425
selected regressions. Installation preserves all633 existing records and the
original signer/UID/grants. Its sustained ordinary3x1080p60 HEVC SDR8 control
fully decodes3931 frames at59.415221fps with continuous stereo48kHz audio,
but7 encoded gaps and8 sensor-ledger gaps remain. This is not a cadence cure,
an injected phone metadata test or front/HFR acceptance.

Three further one-minute27254 controls fully decode9837 frames with continuous
stereo48kHz audio: main4K30 has1982 frames/29.943765fps/no encoded gaps;
ultra-wide1080p60 has3897/58.971024fps/no encoded gaps;9.8x1080p60 has
3958/59.889816fps/two encoded gaps. Five sensor-ledger gaps remain across them.
Ultra-wide is within the unchanged2% average-rate tolerance, not exact60fps.
The first host wrapper timed out after capturing main4K30; its matrix remains
INCOMPLETE. A distinct bounded saved-clip analysis completed the full decode
without recapturing or promoting that original. The maintained runner now
budgets aggregate multi-stage decoding separately from unchanged per-tool
limits and reports aggregate timeouts explicitly.

Concrete remaining blockers are front preview (also black in existing Aperture,
with shared camera-service/provider failure), main240/4K120 capture failure and
ultra-wide120 delivering about15fps. Exact HFR initialization and callbacks are
now present; disabling EIS/OIS did not resolve those modes. Normal8K/4K60 are
not advertised; historical experimental8K50 is separate. Logical1080p240 also
fails after the exact initialization fix, with camera error4/no sensor results.
The new direct-main4K120 retained live trace proves correct public operation
mode0x1 reaches CamX before the vendor selects16320x12256/10fps QUADCFA
sensor mode0 and fails IFE resource acquisition. The read-only OEM table
advertises120/240fps sensor modes, but no working public route follows from
that table alone. No firmware/property/package-identity workaround was applied.
The installed system camera is Aperture; a genuine OPPO OEM-camera comparison
is unavailable, so neither shared front failure nor this HFR trace proves
hardware damage.
ROM-source investigation finds an earlier front CSID DRV INIT-state error, but
a new matched actual rear control has the identical error before269 active
sensor frames/272 decoded frames at30.010003fps, no encoded gaps and continuous
audio. The error is not front-specific and does not establish a safe DRV fix.
The saved actual OEM config matches extracted bytes; its3840/120/opmode0x1
`CamPerflist` row selects performance actions, not sensor modes. The sensor-mode
picker remains proprietary. Read-only kernel provenance identifies the current
kernel string, but camera-module bytes/build-id notes are shell-unreadable;
available kernel source is not authenticated against the loaded module.
The final provenance check found a local kernel prebuilt with the exact running
release/build-time banner and concrete candidate camera-module ELF hashes/build
IDs. It did not establish the loaded module identity or its source recipe:
the vendor dump incremental differs from the installed value, and the GKI and
vendor/DDK commit identifiers are absent from the held source repositories.
See the handoff's candidate identities and three explicit missing inputs;
this is not a qualified driver repair or reason to force the DRV guard.
A final read-only official-upstream lookup found the same16.0.6.103 heads in
the three configured OEM repositories, no resolving exact revision prefixes
there and no concrete403 module recipe in the inspected refs/release metadata.
This does not establish that matching source is unavailable everywhere.
Existing Magisk31.1 denies the read-only Shell root request, leaving loaded
module identities unreadable. No root policy, adbd or SELinux change was made.
An owner-approved root grant would unblock identification, not prove a fix.
All seven retained descriptors advertise the FPS session key, ruling out
missing advertisement, not proving actual configure-time HAL FPS. Existing
watch/dumpsys paths do not provide a verified bounded session-payload
observation. No global watcher, vendor override or speculative firmware change
was applied; these concrete evidence gaps remain open.
Front/HFR/nonadvertised combinations, moving-scene/optical qualification and
sustained HDR remain open. The bounded ordinary24/30/60fps rear matrix and
complete96-cell advertised rear color set are covered. All rear selections have been restored to
ordinary1080p30 HEVC/SDR8, original EIS/auto-lens/logical settings restored,
native main1x selected and Home camera/audio retirement observed.
All638 current data/media records are preserved and device-readback verified;
the latest manifest is
`/home/blin/PhotonCamera-user-data/device-data-20261111-basics-27254-drvcontrol/manifest.json`.
Older data objects/manifests remain intact. Guarded exact root-store aliases
for the27253 and27254 snapshots make both discoverable by the existing
preservation helper without moving or recopying data. The deployed27254 APK
output was removed after installed/local SHA equality; no binary backup remains.

The [current per-route evidence and limits](CAMERA_HANDOFF.md#camera-basics-device-coverage-2026-11-11)
supersede older installed-version and HLG-not-yet-captured notes below, without
changing their historical receipts or claiming their unfinished gates complete.

The user renewed autonomous implementation, integration, testing and
preserve-data delivery on 2026-11-09. This register retains the original
17 feature groups, five explicit delivery gates and two subsequent user-reported
launcher/startup items (24 original groups), plus the user's2026-11-11 RAW/HLG
format exploration at25. A source change, host test
or successful configuration alone does not complete a real camera feature.
Historical evidence is in [CAMERA_HANDOFF.md](CAMERA_HANDOFF.md); it is not a
fresh handset census. No commits, pushes, data resets or package removals are
authorized by autonomous implementation alone.

On2026-11-10 at10:10 the user separately gave explicit consent for all required
test-phone work. Under that consent, gate22 completed the exact-five-package
user0 retirement with fresh verified preservation and inactive legacy-data
imports. The register now has11 bounded complete items,12 blocked items and
one active APV integration item at that historical checkpoint. The current
per-item table and priority update below supersede those aggregate counts.
This is not permission to discard user data,
interrupt a writer or bypass the independent host-build hold.

## User priority and execution consent (2026-11-11)

The user renewed autonomous work through every agreed item, explicitly
including real-phone testing and intermediate deployment, while requiring
preservation of all existing data and established safety boundaries. No wipe,
uninstall, preference reset or deletion is necessary or planned. Each item
continues to track implementation, integration, actual application testing and
deployment separately. Missing tests remain unfinished work; a blocker needs
concrete evidence and alternatives considered. Existing runtime grants remain
spent, and fresh resource admission/review still applies to each new interval.

The user explicitly tabled log shooting/O-Log2 as "maybe later". Preserve its
findings but stop active activation/curve research unless the user reopens it.
Current priorities are true RAW recording and genuine HLG, including which
codec/container can deliver reasonable sustained recording without dropped
frames. APV remains an existing unfinished option, not an automatic priority
over the new RAW/HLG comparison.

## RAW/HLG format selection: user priority (2026-11-11)

These are different layers: Bayer RAW versus rendered video; transfer/color
encoding such as HLG; compression codec such as HEVC/APV/DNxHR; and container
such as MCRAW/MP4/MKV. A container change cannot restore clipped highlights,
recover Bayer samples from rendered video, or remove an encoder bottleneck.
HLG is a legitimate HDR transfer system, not an OPPO log substitute or a way
to increase the sensor's physical dynamic range. Neither a10-bit profile nor
HLG tags prove actual HDR input or effective precision.

| Path | Current implementation / retained phone evidence | Tradeoff / decision |
|---|---|---|
| Lossless Bayer RAW in `.mcraw` | Canonical `McrawWriter` uses compression type7, with PCM16 audio, gyro and per-frame calibration/exposure metadata. Latest27234 normal/lifecycle captures are4096x2304/rowStride8192,71/65 frames at29.885fps with exact metadata; separate qualified24/25 pixel decoding covers those recordings | Best starting point for retaining the delivered sensor samples and choosing HLG during later development. RAW16 is the storage layout, not proof of16-bit sensor precision. Short noisy clips are about519.9/475.8MB; compression and sustained storage demand are scene-dependent. Long no-drop RAW qualification is still open |
| RAW-derived APV in MP4 | Installed p21003:1280x720,10-bit4:2:2,98Mbit/s target, BT.709 limited-range SDR; software encoder. All111 new frames decoded; P210 short clips have no internal cadence gaps, RGB10 has queue-full drops | Demosaiced/quantized video, not retained Bayer RAW and not HLG. Keep accepted evidence; do not relabel existing SDR output or assume sustained30fps |
| Hardware HEVC Main10 HLG in MP4 | Canonical Video Lab has actual complete96-cell advertised rear SDR10/HLG/PQ coverage, plus4K60 trials. All non-main4K60 HLG/PQ routes pass short strict-rate/decode checks; main HDR has cadence and bitrate deficits. Older8K30 HLG/PQ configurations were rejected by `endConfigure` with`-38` | Encoded10-bit/BT.2020 transfer signalling and continuous audio are established for the successful cells, not optical HDR/native input precision, all-mode endurance or bitrate conformance. No automatic SDR/PQ substitution |
| HEVC HLG in MKV | No general-purpose Matroska muxer in the current app. Android `MediaMuxer` exposes MP4/WebM/etc., not arbitrary HEVC-in-MKV output | MKV is a wrapper, not an alternative to HEVC or DNxHR. Keep MP4 for initial qualification; consider lossless desktop remux only after editor/metadata compatibility checks |
| DNxHR / high-quality DNx intermediate | No DNx encoder in the retained regular/hardware codec inventory and no canonical DNx capture backend. Avid specifies HDR-capable color coding, but that is not phone encoder support | Prefer optional desktop transcoding after RAW development or HDR capture. Direct phone capture would need an encoder implementation, provenance/licensing and real thermal/throughput qualification. Do not infer it will outperform software APV or recover lost RAW/chroma data |

Primary references:
[Android HDR camera input/encoding](https://developer.android.com/media/camera/camera2/hdr-video-capture),
[Android muxer formats](https://developer.android.com/reference/android/media/MediaMuxer.OutputFormat),
[Matroska container layout](https://www.matroska.org/technical/diagram.html),
[Avid DNx capabilities/data rates](https://kb.avid.com/pkb/articles/en_US/Knowledge/Avid-DNx-naming-scheme-and-data-rates)
and [legacy DNxHR byte-per-frame table](https://kb.avid.com/pkb/articles/en_US/white_paper/DNxHR-Codec-Bandwidth-Specifications).
Avid's newer table clarifies MiB/s; avoid treating those numbers as decimal
MB/s. For example, the traditional UHD HQX3641344bytes/frame at30fps is about
109.2MB/s, or6.55GB/min before audio/container overhead. This is a format
calculation, not a phone benchmark; newer DNx customizable rates and encoder
implementations differ.100Mbit/s HEVC is12.5MB/s/0.75GB/min before overhead,
also a nominal target rather than guaranteed actual rate or quality.

Qualification order, using the canonical app rather than another test app:

1. Reconcile retained codec/session evidence and current route selection.
   The saved `camera-output-capabilities.json` is empty and is not positive
   capability evidence. A descriptor advertisement is not an accepted session.
2. Prepare fresh non-destructive phone admission/preservation and one exact
  1080p30 HLG trial, initially50Mbit/s within the saved encoder range. Use
   the existing strict Lab path; shared preview and recorder-only HDR are
   distinct cases and cannot inherit each other's results. No retry/fallback
   is implicit, and user data/caches/preferences must be preserved.
3. Independently verify HEVC Main10, actual10-bit pixels, BT.2020/HLG signalling,
   real coded dimensions and complete ordered frame/packet timestamps. Check
   camera capture-result cadence/drop accounting as well as file PTS; smooth
   container timestamps alone do not prove fresh frames. Require audio/gyro
   retirement/restoration and decoded output before promoting a result.
4. If the short case qualifies, prepare a separate sustained interval of at
   least60seconds, and then4K30 at a separately admitted bitrate. Measure
   drops, storage rate, temperature and memory through the real application.
   A featureless/static scene cannot qualify highlight/shadow retention,
   optical precision or fresh-frame content.
5. In parallel preserve true RAW/MCRAW as the maximum-editability route;
   qualify sustained cadence/storage and clipping/calibration against a real
   high-dynamic-range scene. HLG development/export and optional DNxHR/MKV
   delivery remain separate from RAW acquisition. No new export backend is
   claimed implemented by this exploration.

Canonical cadence source is now implemented: `VideoCaptureCadence` and the
actual Lab callback/owned-session/finalization wiring distinguish pre-start,
active and drain phases and report sensor gaps, invalid/non-increasing metadata,
capture failures, recorder buffer loss and repeating aborts. The terminal
summary never claims encoded delivery or physical no-drop. Nine ledger and
fourteen new integrated controller-boundary tests compiled under250, passed
within255's combined171-test scope and were packaged under257. The implementation
is not deployed or physically qualified. Canonical app/resources and actual regression classes
have compiled and the relevant ownership/Lab Java boundaries have executed.
Sensor callbacks remain complementary to independent file decode, not a
replacement for it.

Compile68/artifact248 is FAILED/SPENT at its initial native-admission guard,
not a Java compilation result: four stale nested metadata pins disagreed with
the current accepted standalone native baseline. No unit/Gradle/JVM launch or
class change occurred. Complete failure retirement/preservation handback
`7423ddda` was independently accepted at124.918274seconds of the original240;
all34 old classes/all150 native files remained unchanged and the two new
classes absent. Correct every consumed/embedded native map in source preparation;
no retry or subsequent workload is authorized by that disposition.

Compile69/artifact249 then passed corrected native/source admission but the real
Java compiler rejected the introduced non-public `CaptureRequest.getTargets()`
call. Test compilation/execution was not reached. Independent review accepted
FAILED/SPENT preservation/retirement and actual-owner/post-return handbacks
`4d0084cf`/`523544e7` within143.822666seconds of the original240, releasing exact
bookend holds and the host lane, not granting a retry. All34 existing classes
and150 native files remained unchanged; both new classes remained absent.
The source-only correction records exact request identities built after
canonical Lab recorder-target addition succeeds. A fixed eight-request history
and separately pinned actual repeating request do not consume autofocus's tags.
Exact recorder surface, session/device/epoch and drain ownership remain
mandatory; target removal disables future admission while old drain requests
retain their proof. Unknown/evicted callbacks explicitly report missing target
proof and cannot establish complete cadence. Ordinary callbacks avoid tracking.
Eight additional controller-boundary regressions and one additional ledger
regression subsequently compiled under250 and passed under255.

Distinct compile70/artifact250 subsequently passed actual app/test-Java
compilation and all59 tasks, actual caller/driver/owner0, strict CLI0/TRUE,
the original frozen finalization tuple and genuine36-class output checks.
Independent complete owner/post-return handbacks `50dcf2e1`/`9be2fafc` completed
within59.416469seconds of the original240 and were accepted for compilation
only. Twenty of22 permitted compiler inputs advanced, both new classes were
present and all12 immutable classes/full150 native files were unchanged.
That allocation is spent, not permission for tests or deployment.

Distinct boundary75/artifact255 then genuinely passed14 canonical classes/
171 tests:82 existing RAW/ownership tests plus89 current Lab/HLG/cadence tests.
The sole terminal summary is `OK (171 tests)`, actual JUnit24.436seconds.
Caller/full driver/owner/strict verifier and actual post-return audit exited0
with strictTRUE and the original tuple unchanged. Complete owner `d900cf60`/
post-return `97f8c839` handbacks were independently accepted, including actual
audit exit at57.880707seconds of the original240. All36 genuine250 classes,
source/Git/classpath bookends and full150-file native baseline were unchanged;
owned unit/cgroup/processes/readers retired.255 is SPENT and holds released;
original raw PENDING_FINALIZATION/FALSE receipts remain unchanged.
These are Java component-boundary regressions, not HLG/cadence/no-drop, GPU,
performance or physical-device acceptance. That JVM-only interval did not
package, census or query the handset.

Distinct package77/artifact257 subsequently passed all76 exact packaging tasks
(`BUILD SUCCESSFUL in 35s`; Java compile tasks UP-TO-DATE). Actual caller/full
driver/owner/strict CLI/post audit all exited0 with strictTRUE and the unchanged
original tuple. Complete owner `51d6b309`/post-return `7f6e49fb` handbacks were
independently accepted, including actual owner return63.836296seconds and
audit0 return67.502988seconds of the original240. The canonical27235/0.97 APK is
71395393bytes, SHA256
`03d962d58297ba870c7e6ea72530082dc14ea1627438fa7ee712a9ff0d23b654`.
All36 genuine250 classes and source/Git/classpath bookends remained unchanged;
all150 native paths remain, with only four reviewed configuration/timing
metadata changes and146 stable files. Future preparation must bind the full
**FINAL150/119844012byte** map from preserved raw77/strict/owner/post records,
not the historical119843798byte admission map.257 is ACCEPTED/SPENT; holds
and host lane are released, original raw FALSE/pending fields unchanged.
This is packaging only: full signer/manifest/ZIPCRC/native/notices inspection,
current census and deployment still need separate reviewed scopes and fresh
admission. Installed p21003/all handset data/settings/caches remain untouched,
not freshly queried. No HLG/cadence/no-drop/performance/physical acceptance.

No new phone/SDK/decoder invocation occurred during this comparison.
Runtime attempts still need fresh compatible allocation and source/command
pins; old APV/phone receipts are not grants for HLG or DNxHR.

## Stage register

**Direct P210 source, default-off:** the canonical encoder now has a gated
GPU-to-ByteBuffer path that avoids `getInputImage`, shares the current RAW
calibration/crop/color transform, and explicitly packs genuine10-bit4:2:2.
Only the observed tight layout is admitted, with bounded input/EOS ownership
and explicit failure/retirement. Existing RGB10 remains default. Actual
compile51/artifact225 completed the59-task Java/resource command, caller/client0
and raw final guards. Its original strict/independent handbacks remain false:
the caller passed no finalization line after filtering the wrong prefix.
The existing frozen verifier separately accepted the actual original line
within90.112seconds of the same original anchor; no false record was rewritten
or overall qualification promoted. Full exact unit/CG/PID/reader/source-native
handback took57.729seconds. Future artifact admission needs an explicit policy
disposition or new distinct compile allocation. The explicit factual disposition
subsequently accepted actual225 compile input only, retaining all original false
records unchanged. Distinct package52/artifact226 passed caller/client/strict0,
strict qualified=true and complete independent handback in38.889seconds.
Candidate APKf7b90348.../71012438bytes subsequently completed the stages below.
Inspector227 passed three signer/aapt forms and exact handback10.774seconds,
but its outer driver omitted ZIPCRC/native/notices verification. Original true
receipts remain narrow executed-command/retirement milestones, not full
inspection. A new complete-driver preparation is permitted, not yet allocated.
Distinct inspector228 subsequently passed actual complete signer/manifest/ABI,
ZIPCRC/all15 source-AAR-to-merged/stripped-to-packaged/notices comparisons,
strict qualified=true and completeInspectionQualified=true, with full independent
handback13.052seconds. Its full driver/checker was frozen before its own original
anchor; all187 bindings/58 bookends/native150files119843424bytes matched.
Original227 narrow true receipts/omission and225/214 false records remain
unchanged. Maintained p21001 installer/observer subsequently executed under
separate fresh handset gates, explicit P210 plus RGB10 control and live-fd closure.
Final actual native tree150files119843424bytes equals the strict final baseline;
only four normal metadata files advanced187bytes, other146/objects/libraries
unchanged, with no restoration.

**Actual p21001 delivery/runtime/P210 decoding:** exactf7b90348... is installed
in place; signer/UID10194/six grants and all418 pre/post-install hashes matched.
Repeated invalid starts passed. RGB10 normal Stop encoded50frames at22.529fps;
explicit P210 normal Stop encoded51frames at18.447fps and Home encoded11frames
at17.579fps, with actual expected input mode for every frame and3/3 readers.
Live descriptor closure was observed AFTER retirement BEFORE force-stop for
all four cases, and all seven original preference bytes were restored.
All430 current records are preserved/readback verified: no418 removed,
416unchanged, exact162882byte log append, changed24byte profile marker and12new
media/gyro/clock files. New manifest SHA256
`84f37163221c681f4e3bc0609dd3a3ac329570a749ac56408b87587559a4ef89`.
Fresh identity/install/idle/Dozing/thermal0/foreign-server/no-reader checks
established full732.131second phone handback, not a host-window duration.
Direct ingress works but is slower. Distinct decoder58/artifact229 subsequently
decoded all62 P210 normal/Home frames as unrotated1280x720/yuv422p10le/all-intra,
with exact1/90000 container/packet/decoded timestamps and unique coded hashes,
plus29nonzero contiguous FLAC blocks/169920samples per channel. All eight
media/gyro/clock bookends and210bindings/58bookends/native150files119843424bytes
matched; caller/strictCLI0, strict true and actual complete decode true were
required. Full independent exact retirement/handback took13.393726seconds,
receipt SHA256
`70c0b1f232b7a6f356c216e7633e5de7f764b65d50c25d031db1928d37243a51`.
RGB10 control50frames and earlier recordings were excluded. Distinct
decoder59/artifact230 then decoded ONLY RGB10 control50frames and19nonzero
FLAC blocks/112320samples per channel, with exact unrotated10bit422/timestamps,
four input bookends and full independent handback12.539797seconds. Receipt:
`c4b2de7ec66d34ca4b156f842c115c14e9c312738410cf80511549aafd046128`.
All112 newest frames are independently decoded;229/230 are spent/no follow-on grant.
P210 remains default off/RGB10 default; no30fps, optical, AVsync/file-zero or
combined128MiB gate is promoted.11/12/1 unchanged.

New P210 readback staging uses one fixed3686400byte pixel-pack
buffer for both packed planes, one map/copy into codec input, strict bounds/
mapping/unmapping checks and existing GL ownership/cleanup. It replaces
direct reads into codec memory without changing frame order, shaders or RGB10.
The separately gated p21002 phone result is below; complete performance/content
qualification remains open. No speedup or combined-memory acceptance.
The actual native53/artifact231 attempt failed before compilation when the
frozen observer rejected the exact wrapper Java pre-exec fork; its current
fork role admits only daemon copies. Caller1/no finalization tuple/no strict
or compiled-output pass; original failure records remain unchanged. Full
independent retirement took19.143168seconds;231 is spent. The separately
reviewed native54/artifact232 then passed genuine Javac, strict checks and
changed-class/PBO-symbol output evidence, with full independent handback
in33.305081seconds. All152bindings/58bookends/native150files119843424bytes
matched; all467 frozen cycles completed, without sampling the transient fork
role. Compile-only qualification is not delivery/GPU/speedup/memory/runtime
acceptance.232 is spent; no follow-on allocation.11/12/1 unchanged.
Separately allocated package55/artifact234 then passed actual canonical
76-task packaging and full independent handback in28.905686seconds. New APK
`323ff5c4f18537df980978baad3a15386e8e26562804c4ed6ce7d334539dd40d`
is71176449bytes; all nine compiled class hashes stayed unchanged. Final
native150files119843611bytes equals strict/raw finals, with only the exact
four configuration metadata records advanced+187bytes/other146 unchanged.
234 is package-only/spent, not complete inspection, install or runtime
acceptance. Source-only233 and failed231 evidence remain unchanged.
Distinct complete inspector60/artifact236 then passed all three signer/aapt
forms plus actual ZIPCRC/all15 native correspondences/notices comparison,
with correct p21002/package55/compile54 provenance. All289 merged inputs and
native150files119843611bytes matched; full independent handback12.538832seconds,
receipt
`49176182847a5b11fa97c5fa5607baed12af3e1bd5897c5468302b871a0eb63e`.
236 is inspection-only/spent.235 was source-only, corrected before allocation;
historical reports remain unchanged. That host inspection granted no PBO phone
action or remaining performance/physical/memory acceptance.

Separate actual user-authorized p21002 interval installed exact323ff5c4 in
place, with signer/UID10194/all six grants/all430 data hashes preserved.
Repeated invalid starts passed; RGB10 Stop52frames22.413707fps, P210
Stop52frames20.321761fps and Home9frames21.734504fps passed bounded application
flow, actual per-frame modes, clock/timing/readers and writer retirement.
All four cases proved live post-retirement/pre-force-stop recording FD closure
and exact seven-preference restoration. All442 current records and old/new
versions were preserved/readback verified:428 originals unchanged, append-only
log plus24byte profile marker changed,12new records. Full own independent
phone/process/reader handback746.709998seconds, SHA256
`eac586c9a18d64687e0a9e1dd9addd5080db0de780df74e3c33d0561176c168b`;
manifest`ca4dac385e36d057a4fd1ce0efb2bee13a05d71c465d8e5d8f8e9cad00bb01db`.
Foreign ADB/caches, product source and all150native119843611bytes preserved;
phone ended idle/Dozing/thermal0, all owned clients/readers retired. Initial
pre-SDK observer argv assertion and admission snapshot-count clarification
remain in separate immutable dispositions; no source/receipt rewrite.
Distinct decoder61/artifact237 then independently decoded ONLY the new
P210 Stop52/Home9 frames, all61 unrotated1280x720/yuv422p10le with exact1/90000
timestamps and26nonzero contiguous FLAC blocks/145920samples per channel.
Eight input bookends, all314 combined bindings and complete150native119843611
matched; caller0/strictCLI0/strict true/completeDecode true/full independent
handback14.251271seconds, receipt
`49d64ded98e18d66392aafca2874fffb42b76c8d5679707c1a47822a483af315`.
237 independently accepted/spent. Distinct decoder62/artifact238 independently
decoded RGB10control52: exact timestamps,20nonzero contiguous FLAC blocks/
115200samples per channel, four bookends,312bindings and full native baseline
matched; actual caller/strictCLI0/strict true/completeDecode true/full independent
handback13.580941seconds, receipt
`e1967d3d821faf95627e6acea4fedb2ea572c4c49567ef0b694012945d773046`.
238 independently accepted/spent; all113 new p21002 frames now actually decode.
P210
remains default off and below30fps/slower than same-interval RGB10; no causal
speedup/optical/physicalAVsync/file-zero/combined128MiB acceptance.11/12/1 unchanged.

Canonical P210 overlap (initial compile milestone):
one pending scalar-timing/completion callback, same one fixed PBO and writer,
next GPU readback issued/flushed before previous codec drain, then next
map/copy/queue. No Image/transform retention, new RAW queue/thread/pixel buffer,
shader/layout or RGB10 default change. Submitted-PTS/EOS checks, one-time gyro
origin and final pending-frame flush are wired; existing processor-boundary
regressions were extended for closed-image/deferred-output, two-frame/final-tail,
single-frame retirement and unmatched-tail cancellation. Installed p21002 was
unchanged at this milestone; subsequent separately gated stages are recorded below.
Source-only240 was stopped before its original anchor: the same59-task command
does compile unit-test Java/resources, and its changed test-class pin was still
incorrectly immutable. No preflight/runtime/build occurred and no runtime
PASS/SPENT is claimed. Corrected source preparation keeps the command, declares
exactly three mutable class inputs/other six fixed and honest app+unit-test
compilation without execution. Existing audio/encoder clock fixtures are updated;
callback bytes, captured types and actual post-retirement clock JSON are checked
by the new regression source. Distinct compile56/artifact241 subsequently passed
all59 app+unit-test compilation/resource tasks, caller/strictCLI0, strict true and
all12 class outputs, with full independently verified handback44.313810seconds.
All315 merged/305 unique inputs and native150files119843611bytes matched.
Exactly three classes genuinely changed; no tests executed.241 is spent,
bookends independently released. Separate current-classpath source preparation
selects seven boundary classes/82 expected JUnit tests, including inherited
capture tests; a new reviewed release is required before execution.
Distinct boundary63/artifact242 subsequently executed and independently passed
all82 tests, caller/strictCLI0, strict true and exact terminal JUnit success.
All12 current241 classes stayed unchanged; full exact process/source/native
handback took47.624951seconds.242 is spent and held bookends are released.
Separate package source preparation is next, not package execution or delivery.
Real GPU/codec/audio overlap, throughput and the other acceptance gates remain open.
Distinct package57/artifact243 subsequently passed exact76 tasks and complete
independently accepted handback39.691553seconds. APK4ac23c8d.../71177147bytes,
all12 classes unchanged; native150files119843798bytes, exactly four metadata
changes/+187bytes and all other146 identical.243 is spent and bookends released.
Complete signer/ZIPCRC/15-native/notices inspection is source preparation only,
with current p21003/package57/compile56/boundary63 provenance. At that stage nothing new was installed.
Distinct inspection64/artifact244 then genuinely passed those complete
comparisons and independent full handback in14.290823seconds; all source/
classes/native150files119843798bytes matched. Exact current provenance was
independently accepted and bookends released. Source-only canonical installer/
observer preparation then bound that evidence and all442 preserved records.
The separately authorized p21003 phone interval subsequently installed the exact
candidate once in place, with signer/UID10194/six grants and all442 before/after
hashes unchanged. Four one-shot cases passed: repeated invalid rejection in one
process, RGB10 Stop52frames at22.748240fps, P210 Stop50 at29.884943fps and Home9
at29.884943fps. All cases proved retirement/live-fd closure before force-stop
and restored all seven preferences. Full handback709d336c... completed in
998.133791759seconds within its original1500second bound and was independently
accepted. All454 current records and430/442 historical versions are preserved/
readback verified: no removals,440 unchanged originals, exact log append,
changed24byte profile marker and12 new media/gyro/clock records. Two read-only
admission failures and the FALSE/exit1 count-collector record remain failures;
no reinstall or case retry. Distinct decoder65/artifact245 subsequently
independently passed actual complete decoding of ONLY59 new P210 frames/eight
inputs: unrotated1280x720/yuv422p10le/all-intra/exact1/90000 timestamps,
18nonzero contiguous FLAC blocks/98880samples per channel, actual caller/
strictCLI0/strict true/completeDecode true. Full frozen-driver handback took
15.147775862seconds; additional current source/native/retirement verification
completed112.341978971seconds within the same original240second window.
Independent receipt638f3532.../report09d6b460... were accepted and held bookends
released. Raw qualified=false/PENDING_FINALIZATION remains unpromoted alone.
Separately allocated decoder66/artifact246 subsequently independently passed
actual complete decoding of ONLY52 new RGB10 control frames/four inputs:
unrotated1280x720/yuv422p10le/all-intra/exact1/90000 timestamps,20nonzero
contiguous FLAC blocks/114240samples per channel, equal to the preserved clock
count. Caller/strictCLI0/strict true/completeDecode true, four bookends and
actual report equality passed. Full frozen-driver handback took15.324585071
seconds; current full retirement/source/native verification completed57.707743504
seconds within the same original240second window. Independent receipt1483a403.../
report14a9af56.../PCMcomparisonf6dab1dd... were accepted and bookends released.
All404/394/384 bindings,12 classes and full150native119843798bytes matched;
27/27 freezer cycles completed, peak117182464bytes. Optional metrics-reader
failure remains failed alongside its corrected read-only saved-evidence
inspection; neither it nor the earlier source-only collector failure rewrites
the actual runtime receipts. All111 new p21003 frames now have actual decode
evidence across distinct245/246. Both lanes are unallocated; no new preflight/
execution/phone/build/test/native/decoder/cleanup or follow-on grant.
These observations do not qualify fixed30fps, causal speedup, GPU overlap,
optical precision, physical AVsync/file-zero,128MiB or overall source acceptance.

**Next sustained check, source preparation only (2026-11-11):** the user renewed
permission to continue available work. Read-only analysis of the actual accepted
p21003 logs/receipts found that P210 Stop50 spans only1.639622seconds and Home9
only0.267693seconds. Every adjacent source gap is33461666 or33461667ns
(29.884943fps), with zero queue-full/failed drops. RGB10 Stop52 spans2.241932seconds:
16 gaps are two observed cadence intervals, with17 reported queue-full drops.
These are distinct measures: startup/tail drops are not necessarily internal
encoded-timeline gaps. RGB10 mean codec-drain wall time is38.522203ms versus
P2105.454389ms; phase wall timings overlap and are not GPU execution durations
or a causal speedup proof. Short clips cannot establish sustained throughput.
The maintained observer now has an explicit `sustained` source-only mode for
installed p21003 and either explicit input mode. It requires at least60seconds
of encoded source span, proposes75seconds of capture observation with8MiB log retention,
retains the original180second total observer deadline, and selects the current
454-record preservation manifest rather than the old pre-install442 baseline.
Normal Stop, actual input mode, reader capacities, clock JSON, retirement before
live descriptor inspection before force-stop, exact seven-preference restoration
and final thermal0 remain required. Source-span/gap/drop diagnostics explicitly
do not promote fixed30fps/GPU/causal/memory acceptance.
The first log-bound implementation checked size only after `check_output`
buffered all output; that was not an acquisition cap. The corrected sustained
path reads both pipes incrementally with at most8MiB combined raw-byte retention
and one non-retained overflow-probe byte, before decoding. Overflow, timeout
and nonzero exit fail explicitly; each owned host log client is terminated if
needed, reaped and has both pipes closed. Timeout reserves bounded termination/
kill waits inside its original budget. It does not signal a phone writer or the
foreign server; ambiguous writer retirement still blocks force-stop/restoration.
Legacy modes are unchanged. Bounded host fixtures cover exact8MiB, one-byte-over,
combined stderr, nonzero exit, timeout including SIGTERM refusal and pipe-close/
still-running clients, actual sustained dispatch and the unchanged legacy path.
These are source-only host fixtures, not a phone preflight or device acceptance.
Pure-function source fixtures reproduced all three accepted diagnostic reports
and checked exact60second thresholds, malformed ordering and drop diagnostics;
no observer main/phone/SDKADB/build/JUnit/decoder execution occurred. The app
encoder and installed APK are unchanged. Exact full admission/data preservation,
resource coordination, reviewed phone caller/outer deadline and a distinct
runtime release remain prerequisites before any sustained capture. Existing
245/246 allocations are spent and cannot be reused; decode of new outputs needs
its own separately reviewed scope.

**Separate deadline composition correction, source-only:** independent
review accepted the incremental acquisition correction and literal byte-parity
specification, not complete sustained readiness. The maintained loop checks
`capture_end` only before `logs()`, whose nested read can consume another30seconds
of the180second observer budget. An AST-extracted actual-loop counterexample
entered at74.9seconds and accepted span-ready at104.9seconds. Before freezing a
future sustained caller, the maintained source now constrains the nested reader
to both original deadlines, rejects late read/decode/parse results, clamps sleep
and fails explicitly on exhaustion. Thirteen actual maintained-loop/nested-reader
AST fixtures and all22 retained bounded acquisition/parser/legacy regressions
passed, including the original stalled-reader counterexample and the earlier
observer deadline. No observer main, SDK/phone, unit, build or decoder ran.
The new source correction awaits independent review and refreshed caller pins.
Numeric storage reserves must also include meminfo/Stop/UI/log/retirement,
container/audio/gyro, preservation and readback:75seconds is not a hard recording
or output-size cap. This remains an unexecuted source follow-up; RAW/HLG is the
user-directed priority and no sustained capture is allocated.

**P210 diagnostic, layout not accepted:** the existing codec probe now
supports `--describe-p210-buffer` to inspect an actual
software APV input allocation and full-height10-bit4:2:2 plane layout without
queuing frames or creating media. Distinct compile55/artifact224 passed actual
Javac/D8 compilation and complete independent host handback in12.286seconds,
with unchanged source/native bookends. One real handset attempt allocated
3686400bytes/format60/stride2560/slice-height720, but Android's Java image wrapper
rejected2x1 chroma subsampling; actual exit137, no plane-layout qualification.
No frames/media/app install/settings change. Actual process/resource-client
retirement and full handset/reader handback took271.661seconds, with all418
records/install/grants/caches unchanged. No retry or product ingress change;
installed fd01 remains canonical, and30fps/physical/allocation gates stay open.

**Latest fd01 handset result:** canonical27235 exact APK01232327... is installed
after qualified compile49/package50/inspector53. Inspector222 passed actual
signature/manifest/ABI/ZIP CRC/all15 native comparisons/notices and full independent
handback in12.375seconds. All410 pre/post-install data hashes, signer, UID10194 and
six grants matched. Repeated rejection, normal Stop51 and Home7 passed with3/3
readers and seven preferences restored. Actual live app descriptor directories
AFTER proven worker retirement and BEFORE force-stop contain no recording fds:
the original Java SAF audio descriptor leak is genuinely closed, not inferred
from process death. All418 current records are preserved/readback verified:
no410 originals removed,408 identical, exact99550byte log append, changed24byte
profile marker, eight new records; old/new versions retained. Latest manifest
SHA256 `a146170b01926f43b9b2d582fa1c53425de152debb19ebd7e336c5773d98d0e8`
is in `device-data-27235-fd01-handback`. Fresh identity/install/idle/Dozing/
thermal0/server/prefs/no-reader handback is complete. Distinct decoder54/artifact223
subsequently independently decoded all58 new1280x720/yuv422p10le intra frames,
all coded hashes distinct/no autorotation/exact1/90000 container-packet-decoded
PTS, plus23 nonzero contiguous FLAC blocks/126720 samples per channel. All eight
input bookends/source/native matched; full independent host handback took
12.096seconds. No prior capture scope/grant was reused. Consumed generated APK
was removed after exact installed readback and real combined/live-fd verification;
no binary backup, user-data or camera-cache removal. Actual222 inspection/install/
full phone handback replaced disposed APK input for223 only, not source/tool
identity exemption.22.302/22.414fps and39.447/39.527ms codec drain do not qualify
30fps. File-zero/physical AV sync/optical/combined128MiB remain open;11/12/1 unchanged.

**Latest handset result:** canonical27235 `clock02`, exact APK6460e088...,
is installed and genuinely exercised after qualified compile47/package48/
inspector51. Inspector218 passed all signature/manifest/ABI/native/CRC/notices
checks and full independent handback within11.493seconds. All402 pre/post
installation hashes, original signer, UID10194 and six grants were unchanged.
Real repeated rejection, normal50 Stop and Home10 passed; SAF clock sidecars
persisted with actual CLOCK_BOOTTIME audio anchors/REALTIME camera origins.
Home exercised one unencoded retirement cancellation. Seven preferences were
restored; actual complete identity/idle/writer/Dozing/thermal0/server/reader
handback is established. All410 current records are preserved/readback verified:
no402 removed,400 identical, exact103832byte log append,24byte profile marker
changed, eight new outputs. Manifest SHA256
`bd11c924002b5c31aabe837854820d249f3fa89af743293313c5335826c2198e`
is in `device-data-27235-clock02-handback`. The installed SAF finalization
regression is fixed. Actual21.856-22.414fps/39.468-40.880ms mean codec drain
does not qualify30fps; sample-zero mapping/AV sync/optical/128MiB remain open.
Distinct decoder52/artifact219 then actually decoded all60 new coded-domain
frames and23 nonzero FLAC blocks/133440 samples per channel, with eight pinned
input bookends/exact1/90000 timestamps/full independent handback in12.345seconds.
The earlier retained SAF FLAC descriptor is traced to missing Java ownership;
source now adopts it into an auto-closing stream for existing post-native
closure. That additional fix qualified compile49/artifact220 and complete
independent handback in46.622seconds, with unchanged native outputs; it is not
yet delivered. Package50/artifact221 then qualified actual artifact generation
and full independent handback in35.669seconds: APK01232327.../71011982bytes,
subsequently inspected/installed as fd01 above. Strict final native150files/119843237bytes
has only four normal metadata changes+223bytes, all other146 unchanged.
Live descriptor retirement is subsequently qualified by fd01 before force-stop.
The11/12/1 disposition is unchanged.

**Historical clock01 failure:** clock01b387... was installed with original
signer/UID/grants and all399 pre/post hashes unchanged. Repeated rejected starts
passed, but normal50-frame Stop failed because Android rejected direct DCIM
JSON creation; Home was not attempted. Actual diagnostic ownership inspection
and process absence established safe restoration, not owner/finalization
acceptance. All seven original preferences are restored and all402 current
records preserved/device-readback verified; none removed, old/new versions
retained, camera/audio/calls idle, Dozing/thermal0, foreign ADB unchanged.
Source now uses existing exclusive SAF creation for the clock sidecar.
Compile47/artifact216 qualified the correction with full independent
source/native/runtime handback within42.231seconds; it is not yet repackaged or
delivered. Package48/artifact217 subsequently qualified artifact generation and
full independent handback within31.164seconds; new APK6460e088.../71056205bytes
is not separately inspected or installed. Its150file/119843014byte final native
baseline matches the strict receipt, with only four normal metadata changes
and all other146/native objects/libraries unchanged. The installed clock01
candidate remains runtime-failed.

**Latest:** separately released decoder49/artifact212 passed actual original
54+Home8 APV/FLAC decoding, exact unrotated1280x720/yuv422p10le and1/90000
timestamp checks, and full independent retirement/source/native handback within
11.142seconds. FLAC has23 nonzero PCM blocks/132480 samples per channel.
The newer50-frame profile remains independently undecoded. Failed210/211
remain spent, not promoted. Subsequent canonical source adds first/last hardware
audio CLOCK_BOOTTIME anchors and the actual first camera origin/timestamp source
in `RAW_AV_SYNC.json`, explicitly leaving sample-zero mapping and AV sync
unqualified. Compile45/artifact213 qualified actual compilation and complete
independent retirement/source/native bookends within41.455seconds. That source
reached package46/214's strict-controller artifact-generation milestone, but
its supplemental final-equals-initial metadata check remains a false,
unpromoted report. Four normal-generated metadata files advanced the input
baseline to150files/119842827bytes, prospectively accepted after independent
reconciliation; all other146/native object/library files are unchanged.
New APK SHA256 is
`b387b55bd39a455776b6a48708740512f26a83bd298e3de9e94eb426c38cb135`;
distinct inspector50/artifact215 subsequently passed real signature/manifest/ABI,
bounded ZIP CRC, all15 native source/AAR-to-merged and stripped-to-packaged
comparisons, and packaged/source notices comparison. Full independent retirement
and unchanged source/native bookends completed within11.648seconds. The package
supplemental/reconciliation reports remain false and unchanged. The new APK is
not installed or runtime-qualified. No follow-on allocation is implied.
The11/12/1 feature disposition is unchanged.

Latest follow-up: compile43/artifact200 is genuinely qualified and fully
retired (25.956seconds total); failed41 is not promoted. Suite202 was withdrawn
before execution because its117 selected classes include simulated Android
and mocked camera boundaries. An exact990 JUnit count is not real-boundary
acceptance. A distinct candidate-only package44/inspector46 path is being
prepared for preserve-data `candidate01` delivery and subsequent actual
canonical-phone checks. Candidate44/artifact207 has now genuinely packaged and
fully retired in34.256seconds, APK SHA256
`b3ad62616ce801cdf4723117d822a02b954950a3624bf773ac157f2f50959a5b`;
its normal-generated native baseline is150files/119842640bytes.
Independent inspector46/artifact208 passed actual signer/manifest/native/CRC/
limited-notice inspection and fully retired in9.773seconds. Canonical27235
`candidate01` is now installed in place with that APK, original signer, UID10194
and six grants. All390 records matched immediately before/after installation.
Real two-attempt invalid-start recovery, normal Stop54frames and Home8frames
passed with3/3 readers; Home genuinely exercised one retirement cancellation.
All seven original preference bytes were restored and writers/camera/audio
retired before final fresh Dozing/idle/thermal0 handback. Foreign ADB remained
untouched.

All396 post-capture records are preserved and device-readback verified;388
originals remain byte-identical, the old log is an exact prefix of its104055-byte
append, the generated24-byte profile marker changed, and six new media/gyro
files were added. No original was removed, both old/current versions remain,
and11 inactive imports are unchanged. Latest manifest SHA256
`ca6cbe70f282b32334310b8e9e5d8c9dd6462272b7c6d53368693f7e0778a010`
is in `device-data-27235-postcandidate01`. The consumed APK was deleted after
exact installed readback; required native outputs/user data remain.
Independent new62-frame/FLAC decoding is pending. Actual22.955fps/16 queue-full
drops/38.139ms mean drain do not qualify30fps, optical precision, AV sync or
additional128MiB allocation. The11/12/1 backlog
disposition is unchanged; older41-pending text below is historical.

Later real profiling produced50 more frames at22.187fps,17 queue-full drops
and39.129ms mean drain. Actual OS-counter samples measured4.55 aggregate codec
CPU-seconds/peak2.019 core-equivalents, not isolated encode/GPU timing or proof of
a30fps remedy. App PSS delta37.865MiB does not qualify combined peak allocation.
All399 current records are preserved and device-readback verified, latest
`device-data-27235-postprofile01` manifest SHA256
`4bcbbba2e46ab52a7b68ed804794b23eba822165773d8ee3584457f1ff37d469`.
Of the preceding396,395 are unchanged; the log appended52490bytes with its exact
old prefix, three new files were added and none removed. Preference bytes/profile
marker were unchanged; fresh exact-identity/idle/writer handback completed.

Decoder47/artifact210's actual caller1 was an admission freshness denial:
50.984seconds from its original anchor exceeded the unchanged30second entry
limit. No decoder/runtime receipt/output was created; independent denial
handback proved full exact unit/cgroup/helper absence in144.256seconds, within
the original240. Failed210 remains spent/unqualified, without retry or anchor
reset. Fresh48 preparation keeps the original54+8-frame scope, not the new50;
all112 frames remain independently undecoded. Any attempt needs a distinct
compatible release and a prepared single-call outer invocation whose original
anchor precedes independent artifact verification. No guard is relaxed.

Separately released48/211 also remains failed and spent: retained host
Python/helper alias metadata denied launch before any decoder or observed PID.
Independent failed-admission handback proved exact unit/cgroup/helper absence
and unchanged source/native baseline in66.417seconds. Fresh49 preparation
checks all identity surfaces and pins actual package-mtree-verified
Python3.14.10-1/coreutils9.12-3 bytes/stat proofs, without relaxing runtime guards.
No new attempt is authorized by either spent interval.

The preceding `27235` revision `lifecycle01` had APK SHA256
`52e337a3d73dd833164edb0ceef0a21d1d0d26edad5256a08f6ff9c1d58854e6`.
Historical27231
checks below are not silently promoted to fresh27232 acceptance. Unless noted,
implemented features are integrated in the canonical app, not an alternate app.
An unfinished check is actionable work until a concrete impediment is recorded.

| # | Feature | Implementation / integration | Testing through the application | Deployment / status |
|---|---|---|---|---|
| 1 | Upright preview / touch mapping | Implemented, canonical | Renderer regression and actual preview exercised; fresh preview still lacks any usable upright/detail reference | 27231; optical qualification blocked by scene |
| 2 | Remember last mode | Implemented, canonical | Actual Photo/Video restore plus RAW Video/Night/Motion/Unlimited restoration across verified process death and cold launch | 27231; complete for demonstrated restore behavior |
| 3 | Photo/Video families and Auto/manual dials | Implemented, canonical | Actual MF wheel and A reset; backend/ownership regressions | 27231; complete for demonstrated controls |
| 4 | Continuous AF / video taps | Implemented, canonical | Real recording taps and normal Stop passed; no physical moving subject available | 27231; optical qualification blocked |
| 5 | AF zones | Implemented, canonical | Small/wide actual Fn selection passed; fresh scene has no per-lens detail target | 27231; optical qualification blocked |
| 6 | Physical AF transition speed | Not implemented | HAL, Camera2 and official CameraUnit investigated; no verified actuator-speed contract | Blocked: no safe documented motor-control recipe; software cadence is not equivalent |
| 7 | Face/eye subject AF | Implemented with capability/geometry gates | Eligible 1x controls exercised with explicit EIS/OIS-off selection; no actual face/eye target available | 27231; optical qualification blocked |
| 8 | Manual / infinity focus | Implemented, canonical | Actual MF and Auto passed; no distant reference for per-lens infinity | 27231; optical qualification blocked |
| 9 | Fn / layout / rotation / preview continuity | Implemented, canonical | Actual portrait scrolling; host orientation/renderer/ownership coverage; physical rotation unavailable | 27231; physical qualification blocked |
| 10 | Zoom / stabilization / physical lenses | Implemented, canonical | Four rear JPEGs decoded; EIS/OIS exercised/restored; no physical motion reference | 27231; optical qualification blocked |
| 11 | Night / common crop | Implemented, canonical | Actual eight-frame merge and JPEG save passed; no detail target or handheld movement available | 27231; optical qualification blocked |
| 12 | RAW / audio / gyro / retirement | Implemented, canonical; metadata tracked at18 | Independent canonical decoder1157 retained frames;27234 normal71/71 and lifecycle-ended65/65 exact metadata, matching PCM/gyro indexes/footer and ownership release; REC badge absent after Stop/late stats | 27234; complete for bounded actual RAW/output/retirement behavior, not all callback interleavings |
| 13 | Foreground intervals | Implemented, canonical | Actual two-image automatic completion and controller rejection/recovery | 27231; complete for demonstrated sequence/recovery |
| 14 | Startup / pause / resume | Implemented, canonical | Six fresh27234 launch/Fn/Home/sleep cycles released camera/audio; after-Home PSS418257-420215KiB. Android launch596ms then68-78ms is not sharp-preview readiness; fresh scene still has no usable target | 27234 functional lifecycle accepted; optical sharp-preview timing physically blocked |
| 15 | Sustained recording / thermal / memory | Implemented, canonical | Current one-minute8K recording independently decoded2941 video/2797 audio frames with exact ordered packet timestamps;49.339fps/max gap0.040366s; thermal0, battery27.8-27.9C, bounded recording PSS557776-575888KiB | 27234; complete for bounded one-minute output/memory/thermal and six-cycle recovery, not hours-long endurance or exact native50fps |
| 16 | Genuine O-Log2 | Not implemented; user deferred log shooting on2026-11-11 | Prior official whitepaper/V2 findings and unresolved PMA110 activation/calibration contract retained; no further active curve/vendor research | Deferred: maybe later, only reopen at user direction; no speculative vendor writes or HDR/Main10 relabelling |
| 17 | Preserved4:2:2 / APV backend | Canonical RAW16 GPU calibration/demosaic/color, default RGB10 surface path plus default-off P210 packed readback/one-pending-completion path; SAF clock/audio-fd ownership fixes integrated | Installed p21003 passed repeated rejection, RGB10 Stop52/P210 Stop50/Home9, actual input modes/clock/readers, live-fd closure before force-stop and seven preferences restored. All111 frames independently decoded across245/246, including exact timestamps and contiguous nonzero FLAC | Active unfinished APV qualification;27235 p21003 exact4ac23c8d installed,454 records and430/442 versions preserved. Short P21029.885fps/RGB1022.748fps are not sustained30fps/causal/GPU acceptance. Sustained observer is source-only; optical, physicalgyro/AVsync/file-zero and additional128MiB remain open |
| 18 | Per-frame RAW metadata correction | Implemented in canonical saver/encoder/writer/controller | Real27233 normal83/83,27234 normal71/71 and lifecycle-ended65/65 exact matches including final frames; both new27234 recordings independently pixel-decoded; historical27232 fallback frames remain historical failures | 27234; complete for bounded normal/lifecycle-ended final-frame correction, not universal callback or optical/color accuracy proof |
| 19 | Reproducible both-ABI build / intermediate APK | Implemented through maintained guarded entrypoint and canonical app | Latest app/test-Java compile250 and171-test boundary255 independently accepted. Last delivered package243/complete inspection244 verified signer/v2, both ABIs, ZIP CRC, all15 native correspondences and notices; current cadence changes still need packaging/inspection | 27235 p21003 exact4ac23c8d remains installed, original signer/UID/grants and442 pre/post-install hashes unchanged at delivery; no new APK or phone query follows from250/255 |
| 20 | Combined release regressions | Existing tests, RAW REC badge, APV ownership, deferred completion and Lab cadence boundaries integrated | Historical117-class suite JUnit OK(988 tests) retains its original limits. Latest compile250 and separately allocated25514-class171-test run independently passed, with all36 genuine250 class outputs unchanged and complete host handback; no fresh full-suite claim | 27235 p21003 remains installed; new cadence Java component-boundary regressions accepted, not deployed or universal callback/GPU/optical/vendor/backend acceptance |
| 21 | Native inputs / licensing / packaged notices | Four headers pinned; limited-scope notice asset integrated and packaged | Latest244 confirms all15 native correspondences and packaged notices.13 archives/all562 ELF member architectures/compiler identities and50 non-generated ncnn header copies checked, not exact archive producer/options/license closure | Current p21003; comprehensive prebuilt provenance/license manifest still missing despite bounded public-source investigation |
| 22 | Redundant temporary test app retirement | Completed feature source integrated into main app; five test packages removed for user0 under explicit consent | Fresh six-package preservation, no active writers and18 external roots without files;11 unique legacy files/43472B imported exclusively into inactive canonical storage. All379 original records plus11 additions verified; APK/signer/UID10194/six grants unchanged | Complete for exact-five-package user0 retirement; all390 canonical records preserved, old settings not activated and host backups retained |
| 23 | Only one camera launch entry | One canonical implementation retained; all five obsolete test packages now removed for user0 | Fresh launcher query resolves only canonical camera plus separate gallery; three earlier initial27235 starts reused task455/one CameraActivity | Complete for demonstrated launcher/task behavior; package-retirement gate22 also complete |
| 24 | Configuration error when opening camera | Reproduced old27212 camera6 stream configuration failure; retired obsolete launch path | Repeated27233/27234 and three initial27235 starts succeeded; subsequent27235 APV launches configure camera4 normally. Exact original toast wording unconfirmed, not all-mode failure exclusion | Complete for reproduced obsolete-entry startup fault; candidate01 now also passes actual repeated strict-APV rejection recovery at17 |
| 25 | RAW/HLG format selection and no-drop feasibility | Existing lossless MCRAW, RAW-derived SDR APV and strict HEVC/HLG Lab paths traced; canonical constant-space Lab cadence ledger/callback ownership/finalization integrated; MKV is a container and no DNx encoder/backend is established | Saved real RAW/APV evidence/specifications compared; prior8K HDR rejection preserved. Canonical source genuinely compiled250 and passed255's171 Java boundary tests, including35 ownership and9 ledger tests. No new HLG capture or sustained no-drop result | Active RAW/HLG priority: separately package/inspect/deliver cadence integration, then qualify genuine1080p30 HLG and sustained/4K30 if accepted; RAW development/export and DNxHR/MKV delivery remain separate unimplemented options |

## Current execution baseline

Canonical checkout is `/mnt/code/sources/PhotonCamera`, local `dev`,
HEAD `b9e753f51b99ee8f9546cf53bf114b8dbaaad7c4`, with intentional existing
uncommitted source. Configure-only10 completed normally for both original ABIs,
with actual caller0, matching emitted completion, mandatory final guards and
full owned retirement. Its99files/753055bytes baseline is historical.
Native-build03 subsequently advanced normal-generated output to
116files/84673806bytes. That historical tree was superseded by qualified
native04, Java05 and package07. The authoritative retained normal-generated
baseline is now **150files/119842640bytes** after qualified package44,
unchanged after independently qualified inspector46. All41 declared native
outputs were produced through native31. The25-surviving/16-absent state was
historical configure25, not the current tree. Earlier
150files/119875833bytes followed qualified27234
packaging18 (27233 was150files/119875363bytes;27232 was150files/119875140bytes). Never restore
an earlier partial tree. Both original native ABIs and canonical27234 packaging qualified.
Later documentation/source changes require a fresh exact freeze before
another workload; spent stages are never reused.
The authorized test-package-retirement documentation update specifically makes
unspent compile190/decoder191 source-stale. Do not execute them or edit their
receipts; qualify fresh exact bindings and obtain a distinct compatible host
release before any workload.

### Historical failed41 admission and handback

The previously released compile41/artifact194 completed raw Gradle compilation
in44seconds but failed its outer terminal observation, actual caller1/raw0.
It is FAILED/UNQUALIFIED. Independent handback confirmed complete retirement,
matching inputs and unchanged150file/119842453byte native baseline within
75.090seconds; that host interval is handed back and cannot be reused.
The bounded monitor source correction does not promote the spent receipt.
Unspent decoder195 is now source-stale. A fresh separately allocated compile
must qualify before the actual990-test suite, packaging and preserve-data
delivery; the installed APK and all390 latest-preserved user records are unchanged.

Keep the qualified literal stopped-Bash transport, one pidfd-bound resume,
fail-closed identity/environment checks, offline/no-acquisition policy and
actual kernel resource controls. Do not execute historical inert experiments,
reuse a spent unit, invalidate generated configuration or restore old outputs.
Each newly authorized stage needs its own exact payload, source/output closure,
resource admission, bounded runtime and complete owned retirement.

Fresh read-only census at this renewal found PMA110 serial3B164H00N0900000,
canonical27231/UID10194, no active camera clients, no canonical/test writer
processes and a Dozing screen. This is not a future reservation or permission
to interrupt an active or ambiguous writer. Before update/capture, repeat the
app/camera/microphone/call/writer checks and verify data preservation and signer
compatibility. Never uninstall/clear data or alter signing to fix installation.

The fresh canonical27231 preview again has no identifiable detail, upright
marker, face or distant reference. It does not by itself prove why the scene
is dark. Remote UI/sensor simulation cannot reposition or uncover the phone,
introduce a real moving subject or substitute for physical optical references.

## Renewed execution evidence

### Installed27235 APV integration and follow-up

Original27235 was installed in place after inspector38; all364 preinstall
data/media hashes were verified after installation. Three ordinary launches
reused task455/one CameraActivity without the reproduced startup fault.
Actual normal02 produced53 frames with exact source timestamps and normal
Stop. Home01 failed on a missing retiring-tail result. The source correction
distinguishes closed metadata admission from a live missing exact result and
rejects empty output; it never invents or reuses metadata.

Fresh compile33 qualified. Full-suite39 failed one fixture assertion because
Robolectric's paused clock did not advance with the writer's real timed wait.
The test now advances that clock251ms and wakes the actual result boundary.
Compile35 and full-suite40 qualified: all117 classes, `OK (988 tests)`.
Package36 and inspector41 qualified, with current150files/119842453bytes
normal-generated baseline. The only native-generated changes were configure
fingerprints and timing records. All15 packaged native entries and notices
still match their sources. The internal27235 revision is distinguished by
its exact APK hash above, not a false native version increment.

All373 preinstall files were preserved and verified before/after in-place
`lifecycle01` delivery, with original signer, UID10194 and six grants unchanged.
Home02 and normal03 produced7/52 frames with no APV/runtime exception, full
ownership release, original seven preferences restored and thermal0.
Both observed cancellation counts were0, so no real cancellation-branch
claim is inferred from them. Invalid01 failed: after strict fixed30 rejection
the UI still showed Stop. A source-only correction now resets controller flags
even when the asynchronous RAW owner already retired, with a new controller
regression covering fresh admission and old-owner callback separation.
That newest correction is uncompiled/undelivered. Its failed observer retained
safe retirement/restoration. New recordings still need preservation/decoding.
Subsequent preservation verified all379 current files in
`device-data-27235-postlifecycle01`; independent decoding remains open.
Compile37 was denied before launch by a concurrently running Jelly Gradle
build, with caller1/no resume/no emitted completion and unchanged native/source
bookends. Its failed evidence is not promoted; a separate read-only follow-up
found the exact requested unit absent twice and no observed camera PID/tree.
A fresh compilation must wait for that other host workload's retirement,
without stopping it or relaxing the no-competing-Gradle rule.
After that build retired, fresh39 independently failed initial RAM admission
(25263026176B available against the unchanged24GiB floor). No service/resume
occurred. A later read recovered34931136KiB; fresh41 is separate, not a39
retry or lower memory threshold. Source/native guard defaults after this
early denial do not prove source drift or owned-tree retirement.
Fresh41 passed source-only controller cases and is held, not launched: an
independently authorized radio/Settings platform build is active and includes
Java. Its owner was asked to coordinate after natural retirement. No global
idle/reservation follows from Jelly retirement. Keep the current app and data;
the rejected-start source fix and independent real-output decoding remain
unfinished while that concrete host conflict prevents guarded runtime work.
Source-only follow-up now instruments APV writer queue/metadata wait, RAW
upload/setup, color/submission and codec drain CPU-wall time, plus admission
drop reasons. The existing saver regression checks full-queue accounting.
No frame buffering, timestamp or codec-drain policy changed. Retained normal03
measures22.0889fps with33.46/66.92ms source gaps and43ms median output spacing;
that establishes deficient throughput, not its cause. Both these diagnostics
and rejected-start recovery remain uncompiled/undelivered. Whole-process
graphics counters do not qualify the additional128MiB app/GPU allocation gate.
APV also inherited the16-slot RAW reader capacity although its writer holds
at most two images. Source now selects two held images plus one callback
acquisition slot for APV's RAW/preview readers, retaining16 for other RAW
containers. A shared pending-image constant, policy regression and actual
capacity log bind the intended behavior. This is uncompiled/undelivered;
actual allocation/throughput and the128MiB gate still require device evidence.
Prepared controllers178/180 are source-stale after these edits and must not
execute; only freshly frozen replacements may use a released host interval.

Independent pixel/sidecar/timestamp closure, fixed30 throughput (the earlier
normal02 source timeline was about22.52fps), usable optical/color references
and app-managed/GPU memory qualification remain open. No APV option is exposed
as qualified and no whole-backlog completion is claimed.

Subsequent decoder-only host release qualified fresh189/stage44 with actual
caller/client/service0, unchanged guards, matching emitted completion and full
independent retirement within9.526seconds. All59 retained APV frames now decode
as10-bit422, with exact packet/decoded-frame90kHz timestamps;23 FLAC blocks
decode to129600 samples per channel. All six original objects retain matching
hash bookends. Normal03 still measures22.0889fps, not30fps. The decoder applied
the container's90-degree display rotation, so those hashes do not establish
untransformed coded-pixel layout/precision. The next maintained decode must
disable autorotation. Separate FLAC streams' zero origins do not qualify AV
synchronization; gyro samples start20.75/27.52ms after the first video frame.
These remaining gates and the uncompiled lifecycle02 corrections keep item17
unfinished. The host interval was handed back; no build/install window was
implicitly reserved. These documentation updates make prepared compile184
source-stale; a fresh freeze is required.

### RAW-derived APV host integration, candidate27235

Configure30, native31 and package32 now qualified with actual caller/client/
service0, mandatory guards, matching emitted completion and independent full
retirement. Both actual native graphs select27235; all41 original declared
native outputs were built and all76 package tasks completed. Inspector37
returned raw command0 but failed its freeze call and remains unqualified.
The maintained terminal-only correction requires the existing independently
bound retirement proof after that exact failed call; it accepts no
unreadable-live snapshot, cached environment, wait/grace or generic failure.
All57 complete inspector-entrypoint cases passed. Fresh inspector38 qualified
within8.277seconds, with unchanged source/native baseline and complete
retirement. APK signature/manifest, both ABIs,15 exact native entries/source
proofs, ZIP CRC and exact notice bytes independently passed. Candidate27235
was packaged and inspected, not yet installed or camera/GPU accepted at that stage. Fresh
read-only handset/data checks retain installed27234 and all364 verified
user-data files; shared-handset conflict checks precede any update/capture.
The earlier failed stages and their baseline changes below remain historical.

The hidden canonical candidate now compiles and its new13 calibration/saver
regressions execute through the existing RAW saver and writer boundaries.
Fresh helper35 passed98 combined RAW/APV cases;36 ran all117 canonical app test
classes and reported JUnit `OK (986 tests)`, zero failures, with the original
descriptor assumptions retained. Both qualified with actual caller/service/
client0, matching finalization, source/input guards and full retirement;
36 completed within148.453seconds. No camera/GPU acceptance or new APK is
claimed from those host results.

Failed compiler19, stale-APK-output-guard20 and retirement-freeze21 remain
failed/unqualified. All retired independently, retained matching source/input
bookends and left native150files/119875833bytes unchanged. Correcting20's output
scope did not weaken process predicates or permit packaging during compilation.
The test windows independently pin their actual classpath bytes; they do not
retroactively qualify21.

Source selected27235 while both then-retained native Ninja graphs still contained
VERSION_BUILD27232; a file(READ) alone did not register the changing properties
file as a CMake dependency. The canonical CMake source now declares that
dependency explicitly. Fresh configure/native/version reconciliation and
packaging remain actionable unfinished work, before device acceptance.
Installed27234, settings, recordings and the364-file preservation are unchanged.
Configure-only22 was forced-stopped at the unadmitted `:app:preBuild`
prerequisite (client143/caller1). Full independent retirement and every
source/input/native hash passed, with the150-file baseline unchanged.
The exact retained native04 graph already proves the two normal
`preBuild`/`preManualPhotoBuild` prerequisites; a fresh distinct scope must bind
them alongside the two configure selectors.22 is not retried or rewritten.
Fresh23 then stopped on the exact NDK CXX `-print-resource-dir` query because
the integrated project-dispatch branch shadows the native query role.
Client255/caller1, owned stop/kill and complete independent retirement are
retained as failed/unqualified. Normal AGP removed the old arm64 configure
fingerprint and refreshed its configure/timing logs;149files/119873604bytes is
the new authoritative baseline, with all41 project object/shared hashes
unchanged. No manual invalidation, cleanup or old-tree restoration occurred.
The maintained controller now routes only the exact CXX query at the canonical
app cwd through its original native predicate before project dispatch; full
identity/environment/reread and project-compilation denial remain mandatory.
This correction still needs complete fake-I/O and fresh runtime qualification.
Configure24's67 full-entrypoint fake cases passed, including explicit query
flags/cwd/alias/UID/environment/reread negatives with all three simulated
processes in cgroup membership. Real24 instead stopped on the previously
unadmitted Java17 `jspawnhelper` before configuration; client255/caller1,
owned stop/kill, full independent retirement and unchanged149-file baseline
are retained. The next bounded alternative pins Java's supported Linux FORK
launch backend, not a permissive helper role; exact environment, original
process/launcher predicates and memory/CPU/deadline limits remain mandatory.
Native version reconciliation, packaging and actual camera acceptance remain
unfinished; installed27234 and user data are unchanged.
Fresh25 exercised the supported FORK alternative after70 full-entrypoint
fake cases. It failed on a live Java child carrying daemon argv and
`comm=Exec process`, which does not satisfy the exact single-daemon role.
Its future target is not established by that snapshot; no transient grace,
identity fallback or new helper/fork role was accepted. Client255/caller1,
owned stop/kill, matching source/input bookends and full independent retirement
within30.662seconds are retained. The generated tree is now91files/
110958845bytes:58 files disappeared during configuration, including16 old
arm64 objects and configure metadata; all25 remaining declared native outputs
are unchanged. No manual cleanup or restoration occurred.
This is a concrete host-observation blocker for the APV candidate's remaining
build/delivery, not a compiler error or a reason to reset the handset.
Both the default helper path and direct-FORK alternative have actual failure
evidence. A future design must bind any startup role without accepting an
unverifiable live identity, and model the new missing outputs explicitly.
No such role, subsequent runtime scope or automatic retry is currently ready.
That25-era boundary has since advanced through source-bound corrections:
89 complete cases cover an exact inherited-daemon-image role with independent
parent/child rereads and explicit missing-output bookends. Real26 reached
compiler ID but failed on project-dispatch shadowing;112 subsequent full cases
now exercise the unchanged native producer through configure-only dispatch,
including both-ABI C/CXX ID/ABI/working checks and project/source/rule negatives.
Real27 failed on the exact CMake uname shell query, not an unreadable identity.
Both26/27 fully retired with matching inputs.91files/110958972bytes is current.
The installed module proves Linux uname -m/-r; a narrow parent-bound role is
being integrated with pinned module/tool/alias bytes, not a generic shell
allowance. APV build and real application acceptance remain active unfinished
work. No new APK, handset action or whole-backlog completion is claimed.

### Installed27234: RAW Stop UI and launcher acceptance

Packaging18 and independent inspector20 qualified with actual caller/service/
client0, mandatory guards and full retirement. Original signer, UID10194,
permission grants and all360 preinstall data hashes were retained after only
`adb install -r`, before first launch. All15 native entries, ZIP CRC and notice
bytes match their sources. APK SHA256:
`4b5b51fa0dff555679443b3c828bc076ca39e90bf935a67166842aa781ab65e8`.
Packaging17 remains failed: systemd's actual optional invocation-ID suffix
was outside its exact normal-service format. The corrected format still
requires the singleton owned unit, exited0/SUCCESS, Finished success, integer
client0 and no interventions; process predicates were not broadened.

Actual normal RAW Stop has71/71 exact metadata matches, including the last
frame,4096x2304/rowStride8192,2.342317seconds/about29.885fps,20 stereo PCM chunks
and1021 gyro samples. Container boundaries/indexes/footer match. This is not
pixel decoding. The REC badge stays absent after Stop and after late stats.
Initial observer failures (date quoting before launch, panel-state assumption,
Android16 task-output spacing) remain recorded as failed observations.
Follow-up restored all seven preference-file hashes and independently verified
three ordinary starts reuse task454/one CameraActivity without configuration
failure. Only canonical camera and separate gallery entries remain.
All361 post-test files are preserved and verified; camera/microphone ownership
is released and the phone is Dozing at sampled thermal0.

### Final27234 RAW, regressions and sustained output

Qualified helper24 independently decoded1092 retained RAW frames; qualified25
decoded all65 frames of `VID_20261109_234557.mcraw`, with matching PCM/gyro indexes
and footer. Independent lifecycle-ended metadata is65/65 exact, including the
last frame. The original lifecycle observer failed on a non-UTF8 system-log byte;
the preserved-byte/metadata/decoder/retirement follow-up is separate evidence,
not a passing original receipt or universal race proof. Historical27232's
unmatched final frames remain historical failures.

Fresh helper28/controller96 qualified all115 canonical app test classes:
JUnit `OK (973 tests)`, zero failures, with existing descriptor-variant assumption
gates retained. Failed26/27 exposed offline SDK path selection; the final exact
map pins already-cached API26/28/33/35 jars without downloads, binary copies or
test omissions. Normal caller/service/client0, final guards, matching
completion and full retirement qualified within147.874seconds.

Current normal Stop produced a59.607344-second7680x4320 HEVC8-bit420 video and
59.669333-second stereo AAC audio recording. Full decode29/30 exceeded the
180-second service limit and remain failed with complete retirement. Distinct
qualified31/32/33 decoded1000/1000/941 video frames at exact source keyframe
boundaries; qualified34 decoded2797 AAC frames/2864128 samples per channel.
Their complete ordered decoded timestamp lists equal the source packet lists,
without missing or duplicate frames. Observed cadence49.339fps and maximum
gap0.040366seconds do not establish exact50fps or native sensor cadence.
Streamed recording SHA256 bookends matched throughout; no limit was weakened.

During the actual one-minute recording, thermal samples remained0, battery
27.8-27.9C and application PSS557776-575888KiB, falling to446952KiB after Home.
Six later launch/Fn/Home/sleep cycles released camera/audio every time and
sampled418257-420215KiB after Home. First Android launch596ms and later68-78ms
are Activity timings, not optical sharp-preview readiness. The refreshed final
preview remains featureless/dark with no usable optical target; its cause is
not inferred. Physical optical/rotation/motion/scene gates remain open.

All364 final data/media files are verified preserved in
`device-data-27234-release`; all seven original preference hashes match.
The phone is Dozing with camera/audio released. Final installed APK bytes match
the expected27234 hash. After use, exactly the deployed host APK and eight
consumed helper22/23 object/executable files were removed (72083030bytes), with
source/evidence and the150-file native generated baseline unchanged. No
recordings, preservation objects, settings or installed packages were deleted.
Removed host binaries require a fresh qualified rebuild before reuse.

Ten items are complete for their bounded demonstrated behavior; thirteen
remain genuinely gated. Nine require physical scene/rotation/motion/optical
timing references; two require verified vendor contracts; the remaining two
require comprehensive prebuilt provenance/licenses and explicit temporary-package
removal/migration confirmation. Item17 is reopened as active RAW-derived APV
camera-backend software, integration and real-output qualification work.
No safe actionable check from this release pass is being relabeled as a
blocker. The entire backlog is not complete.

### Next candidate27233: normal RAW Stop drain

Update:27233 is now installed in place with original signer, UID10194,
unchanged grants and359 preinstall data hashes. Actual normal Stop produced
`VID_20261109_223726.mcraw`:83/83 exact metadata matches including final frame,
4096x2304/rowStride8192,2.742695seconds/about29.9fps,24 PCM chunks/2.88seconds,
1184 gyro samples and matching item/index/footer structure. This is not pixel
decoding. All360 post-test files are preserved and verified; original private
preferences were restored byte-for-byte, with Video8K50/3x visible. Home/sleep
released camera/microphone, sampled thermal0 and left the phone Dozing.

The post-Stop XML retained a stale REC badge despite an idle shutter/retired
writer. Candidate27234 hides it on RAW Stop and rejects queued stats after
Stop/mode change/view retirement. Compilation16 and actual helper19 qualified;
85 combined RAW/UI cases passed, including four new shutter/status cases.
At that stage it was not yet packaged or deployed; current27234 evidence is
above. These results do not retroactively grant
pixel decoding or fresh full-suite acceptance.

The canonical controller now retains the exact RAW owner/session/sequence while
normal Stop drains producer results, drops additional images, and retires only
after matching sequence completion. A one-second missing-completion deadline
fails explicitly; pause/error still retires immediately. Stale sequence/session
callbacks cannot finish the current Stop. No metadata is invented for images
whose results never arrive.

Fresh canonical Java/test compilation and actual unit-test resources qualified
in native12. Exact offline JUnit execution qualified in helper17:63 tests passed,
including Stop completion, duplicate/stale completion, deadline and pause cases.
The first run's copied-spy listener fixture failed and was corrected to construct
callbacks on the tested controller. This is host regression evidence, not actual
Camera2/handset acceptance. Candidate27233 packaging15 and independent
signer/manifest inspection18 now qualified; it is not deployed.
The27232 ratios above remain the current real-recording evidence.

Packaging13 stopped its owned unit before APK creation when the exact resource
daemon predicate rejected an observation. All processes/cgroup retired and
source/native bookends matched. The failed receipt lacks that rejected argv/cwd,
so no particular mismatch or kernel cause is claimed. Next bounded diagnostics
must retain the already-read rejected snapshot without changing admission.
Distinct packaging14 retained the exact rejection: the frozen installed AAPT2
ran `[exactExecutable, "m"]` in the canonical project root, not the expected
`daemon` argv. Public AAPT2 `Main.cpp` explicitly defines `m` as its daemon
alias. The next stage replaces the single frozen expected argv with that exact
observed alias, not a prefix or arbitrary-flag allowance. Binary, cwd,
environment and immutable reread predicates remain unchanged.
Packaging15 then fully qualified with actual caller/service/client0, mandatory
final guards and full retirement within52.117seconds. Independent inspector18
qualified within5.959seconds and confirms the original signer, canonical
package, version27233 and both ABIs. Candidate SHA256 is
`fc496e3ad6e0bc0d955ba2aca663fc6c64bdb488217d8b20461be9aee5a09ee2`.
No new installation or camera operation has occurred.

Native09 and11 returned raw normal service/client0 but failed exact task closure:
the runtime classes jar selector was absent. Those stages remain unqualified.
Distinct10 and12 explicitly included that selector and fully qualified.
The150-file native baseline is unchanged; no failed stage was retroqualified.

### Qualified canonical27232 build and real RAW checks

The shared exact-owned freezer retains the literal stopped launcher and
immutable identity/environment validation. A positively proved retired payload
can finish its pending observer cycle while the client is still exiting;
an unreadable live identity remains denied. Helper14/controller36 qualified
that correction with46/46 actual cycles. Native04/controller40 then qualified
both native ABIs,423/423 cycles and41 valid ELF outputs, including13 shared
libraries, within28.119seconds. Java/resources05/controller42 qualified all39
expected tasks within19.732seconds.

Packaging06/controller43 remains failed: its exact strip predicate rejected
the installed `llvm-strip` alias resolving to `llvm-objcopy` in canonical
`app/` cwd. The distinct07/controller44 bound that exact comm/executable,
frozen full argv, inherited environment, merged-input hashes and immutable
reread. It qualified all76 tasks and349/349 frozen cycles within22.685seconds.
No generic classifier or previous process predicate was broadened.
These are observed-only samples, not exhaustive tracing.

Inspector15/controller45 independently qualified signature and manifest
inspection. ZIP CRC, all15 packaged native libraries and packaged limited-scope
notices were independently compared. Canonical APK70995598bytes/SHA256
`5f15940832b6948c3cc5ac5a25aeea8cb8a5ea2729569edf84cb57cc3ddc060d`
is package `com.particlesdevs.photoncamera`, version27232/0.97,
minSdk26/target35/compile36, with the original v2 signer. `:app:packageDebug`,
not auto-incrementing `assembleDebug`, produced it. All354 preinstall data
hashes, UID10194 and permission grants were retained after `adb install -r`
and before first launch.

Real27232 RAW recordings:

| Capture | Frames / exact metadata | Source timeline | Audio / gyro | Stop |
|---|---|---|---|---|
| `VID_20261109_210314.mcraw` |870 /869 |28.994369s,29.971fps |232 stereo PCM chunks,11691 gyro samples |Home lifecycle after accessibility-idle observation failed |
| `VID_20261109_210620.mcraw` |68 /67 |2.238386s,29.932fps |18 stereo PCM chunks,923 gyro samples |Normal shutter Stop, actual idle shutter restored |

Every item boundary, all three index classes, timestamps and final footers
match. The final frame of each recording alone has `metadataMatched=false`
and the logged `reason=retirement`; all other frames carry their own exact
sensor-result timestamps. Exposure/ISO/neutral values are present; the longer
recording has three distinct neutral vectors. Header/index inspection is not
pixel decoding of these938 frames. Previous0/856 metadata matches are
historical, not the27232 result. Complete final-frame metadata remains
unfinished; no all-frame accuracy claim is made.

The normal-stop check used live RAW-frame logs rather than requesting an idle
accessibility hierarchy during recording. Unconditional Home/sleep cleanup
released the camera, restored encoded Video8K50 and sampled thermal0.
All356 current settings/data/media files, including both new captures, were
preserved with verified device/hash bookends; originals remain intact.
No package removal, binary backup, commit or push occurred.

### Build and observation boundary

Native01 and02 each returned raw client143/caller1 after an owned stop:
one compiler observation had empty argv, and another disappeared during the
mandatory reread. Native03 added bounded pidfd/proc-directory instance binding,
poll-before-read terminal handling and descriptor closure. It exercised an
already-verified terminal instance, then denied a different process whose
anchored environment read returned EACCES without prior terminal proof.
Its status was R, UID/GID1000, but environment inode owner UID/GID0. The exact
kernel cause is not established; neither a file lock nor a required reboot
has been demonstrated. All owned units, clients, known cgroups/PIDs and
observation descriptors retired. Original resource and identity guards were
retained; no cached environment, permission change or privileged workaround
was used.

Helper04 compiled normally but its frozen compound verifier still expected
the configure-only output-guard name. It remains unqualified. The maintained
authorers now use the actual stage output guard in the complete verifier;
positive and negative pure-entrypoint cases cover the mismatch.
Helper05 then returned normal service/client/caller0 with exact completion,
all final guards, an independently verified handback and full retirement
within10.811seconds of admission. This qualifies only the diagnostic compile.

Helper06 attempted to compile additional image-layout error reporting. Before
any pidfd resume, the owned env process had an inaccessible environment and
the gate failed closed. Its raw client0 accompanies service killedTERM and
actual caller1; it is not success. No stopped identity was established.
The retained observations nevertheless identify the exact owned cgroup/PID,
whose absence and unit retirement were independently checked. That later
read-only audit is not an in-window handback or retroactive qualification.
The diagnostic source change was subsequently compiled by fresh helper07,
described below. Helper06 remains failed and is not retroactively qualified.

### Stopped-gate readiness correction and helper07

Retained helper06 evidence distinguishes two denied environment opens during
pre-gate stateD from the final incomplete-environment validation failure in
stateR. The old gate retried those denied reads; no kernel cause or unseen
ordering is inferred from that sequence.

The maintained authorers now share one source correction. Within the original
two-second readiness budget, only status hints R/S/D/I are polled before full
identity observation. They do not accept a process identity or read environment.
The original sole owned MainPID, live bound pidfd, unit and kernel controls are
checked around that readiness phase. After T/t, all original full identity
reads and a fresh exact reread are mandatory. Both snapshots must remain
stopped, membership is rechecked, and both environments pass the existing
shared validator. Any full-read error or non-release identity decision aborts
without retry. This does not change the post-release observer or accept an
unreadable live compiler.

The complete controller27, literal launcher, exact invocation argv and durable
paths were frozen together. Fifteen actual complete-entrypoint memory-I/O
cases cover normal/pending readiness, no-stop/death, unit/membership/PID races,
foreign UID/argv, denied/empty/extra environment and resumed rereads. All prior
nested function/class ASTs, including dispatch and gate predicates, match23.
The18 helper dispatch,12 compound-verifier and existing terminal-binding cases
also passed. These are source/model checks, not runtime qualification.

Fresh helper07 then completed normally with actual service/client/caller0,
one pidfd resume, all final guards, matching emitted completion and independent
qualified handback5.643seconds after original admission. Its actual trace
observed stateD with no environment read, followed by verified stopped Bash.
All owned processes/cgroup and observation descriptors retired; the native
baseline remained116files/84673806bytes. This qualifies the diagnostic compile
and bounded pre-gate correction, not the native build, camera backend or APK.

### Actual APV ingress and alternatives

The same diagnostic is now maintained at
[`tools/diagnostics/CodecCapabilitiesProbe.java`](../tools/diagnostics/CodecCapabilitiesProbe.java),
not copied into another app. Its new `--encode-rgb10` route requires a
recordable ES3 RGB10_A2 window configuration and verifies all1024 neutral
source levels by exact packed framebuffer readback. There is no8-bit fallback,
format relabeling, reflection or dumpability/permission change. The original
P210 path remains available and fail-closed.

Fresh helper08/controller28 compiled the EGL alternative and qualified with
actual service/client/caller0 and full retirement within5.879seconds.
Ingress04 produced30 APV frames normally. A second source revision adds
1024 flat neutral patches, avoiding an inference from a lossy decoded ramp.
It was moved, rather than duplicated, into the canonical repository.
Helper10/controller30 qualified that revision within5.755seconds, and fresh
ingress05 also produced30 frames normally. Both device probes verified exact
10/10/10/2 framebuffer components, retained the existing software-only720p30,
16MiB encoded cap and watchdog/CPU/file limits, retired fully and had sampled
thermal0. No camera app, sensor capture or package installation was involved.

Independent decoders09/controller29 and11/controller31 used the same complete
entrypoint, stopped launcher, identity/environment predicates and finalization
contract, with exact pinned FFprobe/FFmpeg argv and input hashes. They
qualified within4.751 and4.585seconds respectively. The stage-specific binary
output cap is4MiB per file for one decoded frame; compile-class limits remain
256KiB, and the original generated256MiB/text8MiB caps are unchanged.
All24 exact decoder-dispatch cases,12 compound-verifier cases and19
complete-entrypoint gate/output cases passed, including bad/missing/extra and
oversized outputs. These models supplement, not replace, the actual runs.

FFprobe identifies both real files as1280x720,30fps, APV,
`yuv422p10le`, BT.709 limited range. All60 packets are ordered intra frames;
every frame decoded with a recorded SHA256, and the separately decoded first
frame matched its full-decode hash. Alternating chroma remains present on
adjacent rows: the flat-patch trial's sampled Cb ranges are682-683 versus461-462.
Its1024 exact source patches yield351 distinct decoded center means, with
zero sampled intra-patch spread and limited-luma RMS error0.870 codes.
This is measured lossy behavior, not proof of lossless1024-level retention.
The independent report deliberately leaves exact encoded code-value
retention unqualified.

The synthetic MP4 hashes are
`e570347cba850e3a5694d5124f86ef34a87400b59030cc61450dbbaf4c6f7447`
(ingress04) and
`79ca2751a3c3e457b8f74e860e0e8b54f39098b158dfbcb047d19f5834291899`
(ingress05). Compile10's handback hash is
`57d5f3288c63903bedcae6467e59068b4351237f3bf8a9ffe4cf154dcb5d92df`;
decoder11's is
`94385f9ea4897b8086d03554311adb3ff0a25b6adc887f052c89ed58106903e5`.
Text receipts, metadata, all frame hashes and the independent numeric report
remain in session artifacts. The native partial baseline is still
116files/84673806bytes. Installed canonical27231 and user data were untouched.
This removes the synthetic-ingress obstacle, not the absent genuine422
camera route, canonical APK/native-build gate or whole-feature acceptance.

The original corrected helper keeps all-intra I-frame0 and exact software
`c2.android.apv.encoder`,720p30, thirty frames,16MiB encoded-data cap and its
30-second own-process watchdog. The initial32MiB-RLIMIT_FSIZE attempt produced
no output and lost its raw exit during the caller's missing-file stat error.
A separate identical-limit, no-encode query returned153/SIGXFSZ. That control
does not retroactively establish the initial attempt's exact exit or cause.
A bounded256MiB runtime-file limit allowed the same DEX's capability query
to return0. This adjusts the diagnostic's startup limit, not its16MiB
encoded-data cap or any native-build limit.

Ingress02 then passed MediaCodec configuration and dequeued an Image, but
failed `fillP210`'s exact format/width/height/three-plane predicate before
queueing a frame. Actual exit was137; the retained crash names
`ImageWriter did not return full-size P210`. Exact mismatching properties
were not recorded by that binary and must not be inferred. Its output was
zero bytes; no encode/decode or preserved422 acceptance exists.

Public ImageWriter.Builder width/height/format controls were reviewed as a
possible bounded alternative; at that stage the failing property was still unknown.
NDK/10-bit RGB ingress remains an investigation, not an implemented backend.
The host FFmpeg APV decoder is present, but there is no valid output to decode.
Owned probe processes retired, camera/microphone clients stayed absent and
thermal status stayed0 at sampled bookends. Only exact owned helper binaries
and its zero-byte exclusive synthetic output were removed after retirement;
source, textual receipts and the116-file native baseline remain.

Fresh ingress03 used the qualified helper07 DEX with the same caps and new
exclusive scratch paths. It recorded1280x720, dataSpace0 and image format0
(`UNKNOWN`), then `ImageUtils.getNumPlanesForFormat` threw
`UnsupportedOperationException: Invalid format specified 0`. No planes were
exposed, frames queued or encoded. Actual exit137, zero-byte output, complete
probe retirement and sampled final thermal0 are retained. This identifies
ingress03's exact failure, not ingress02's unrecorded properties.

Public AOSP `ImageWriter` source shows both the legacy format constructor and
Builder image-format path use the same public-to-HAL mapping, while
`WriterSurfaceImage.getFormat()` maps the native buffer back to a public format
before `getPlanes()`. The inspected upstream `libs/ui/PublicFormat.cpp` lacks
a P210 reverse-map case and defaults unknown formats to UNKNOWN.
That is a concrete compatible explanation, not proof that the handset has
that exact upstream binary. Merely changing dimensions or constructor is not
an evidenced fix. No reflection/private-field patch, format relabeling,
420 substitute or platform privilege change was attempted.
The inspected public sources are
[ImageWriter](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/ImageWriter.java),
[ImageUtils](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/ImageUtils.java)
and [PublicFormat.cpp](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/ui/PublicFormat.cpp).
Their upstream branches are not installed-binary provenance.

Helper07's complete artifact SHA256 is
`f00d2abcc17b3766bcd5c445530eaeaf345611f84fe144e98e7b623ad8139f85`;
its entrypoint SHA256 is
`a288611e2c61f8e9732ebabff4459778a6a61a45543c66d31af6005f482bc6e3`.
The matching qualified handback SHA256 is
`0c0b18030ac69bb45786843d6d8555b4d69a835cc59c8a3c415bb7645e13bb93`.
After ingress03 and independent retirement checks, only its exact staged
DEX, three host compile outputs and zero-byte synthetic MP4 were removed.
All source, text evidence, user data and116 native files were retained.
The canonical app remains27231, idle/asleep with no camera/microphone client
and sampled thermal0. No stage is queued for automatic retry.

The remaining host issue occurs after release, not during stopped-launcher
readiness. Event-controlled observation would require investigating and
requalifying a different owned-process launcher, outside the existing
qualified-launcher boundary. It is not assumed to fix every access denial:
dumpability/credential changes, unknown descendants, thread/exec races and
descriptor/retirement closure would still require fail-closed handling.
No tracing launcher, permission change or new native-build attempt has run.

The requested launcher-boundary decision could not be obtained while the user
was unavailable. The conservative decision is to retain that boundary rather
than infer authorization to replace it. A read-only
[Linux ptrace API review](https://man7.org/linux/man-pages/man2/ptrace.2.html)
also rules out treating tracing as a drop-in fix:

- Tracing is per thread. An exec stop does not freeze other threads sharing
  the address space; a full snapshot needs proven thread/descendant closure.
- Fork, vfork and clone events need distinct coverage. Nonleader exec can
  change the reported thread identity; PID-only event matching is insufficient.
- `PTRACE_INTERRUPT` only works with `PTRACE_SEIZE`, not a plain
  `PTRACE_TRACEME` child. An owned-parent design needs a new, explicit initial
  binding/stop protocol, not an attach to arbitrary existing host processes.
- An early `PTRACE_EVENT_EXIT` is not actual death. Final wait/retirement and
  existing process-instance terminal proof remain separate requirements.
- A stopped process can still have inaccessible identity under access-control
  rules. Tracing must deny that case; it is not permission to use cached
  environment, rewrite process memory or change dumpability/permissions.

Any later selected design must first cover these counterexamples with the
same complete entrypoint's fake I/O, then qualify only a bounded owned inert
payload before considering a compiler workload. Tracer/tracee descriptor,
wait-event and whole-unit retirement, original budget/resource limits and
exact argv/source/environment closure are still mandatory. No ptrace API,
new launcher or live kernel probe was executed for this review.

### Fresh application and data checks

The maintained canonical app launched through its real Splash/CameraActivity,
restored Video, and showed the expected A/Fn controls and continuous-video
focus label. Activity cold-launch time was594ms, not a sharp-preview metric.
Further real Fn checks selected RAW Video, Night, Motion and Unlimited.
Each retained its actual pipeline after Home/sleep, verified camera/microphone
release, idle-package process termination and a confirmed cold launch.
RAW/Night launches were556/558ms, also not sharp-preview metrics.
These are real mode-persistence/entry-point checks, not acceptance of each
mode's capture output. No shutter was pressed. The original encoded Video
pipeline and every saved preference/media hash were restored at the end.
Home/sleep in finally again released camera/microphone ownership; the screen
is Dozing and final sampled thermal status is0. No install, settings reset
or package removal occurred.

All354 canonical data files were preserved before launch. The subsequent
comparison found no additions/removals or settings/media changes: only
`files/profileInstalled` and the app's dated PhotonLog changed.
Both original and new versions are preserved, and all354 current files were
verified against the final post-mode-check manifest. The only two changed
paths remain the same log/profile files; there are no added/removed records.
The same maintained preservation helper
now supports the five exact legacy packages and rejects a mismatched
package/manifest. Its verified private-data counts are16 eightkconfig,
22 nighttest,54 videotest and0 for each instrumentation package; regenerated
cache/code-cache/DexMaker directories were excluded. These backups do not
authorize uninstalling or prove that legacy settings need no migration.

### Remaining provenance and final reconciliation

The ncnn headers declare1.0.20260817/BSD-3-Clause; HalideRuntime declares21.0.0.
The prebuilt import commits are `ca76fcea2a331645ee8e94c0194b1a5f70e59b4f`
and `fbc9aa064d1e911efdb4809996b9613051322444`. The inspected dependency
directories and imports provide binaries/headers, not matching complete
producer/license manifests for all thirteen archives, glslang and the
statically linked OpenMP runtime. Header versions and ELF architecture are
not proof of those binaries' complete source/license provenance. Do not
invent that linkage or call the four-header asset comprehensive.

A read-only follow-up on2026-11-10 checked the exact two import commits,
the dependency directories, `tools`/`.github` producer-recipe references,
their relevant local history and native-related paths in retained
untracked-source snapshot
`a6a0e9c3d2234416b9577ac9b1accee21d7c13b4`. The checked material supplies
prebuilt archives/headers but no complete matching producer recipe or
license manifest. The matched snapshot entries are alignflow archives/headers,
not their generator source. This bounded search does not resolve item21; no historical code was
executed, build input replaced, dependency acquired or installed app changed.

Items2,3,13 and19 are complete for their demonstrated real-app/build-delivery
behavior. The other eighteen retain specific scene, vendor-contract,
camera-input/provenance, final-frame metadata, current-release reconciliation
or canonical-acceptance/removal gates above. Intermediate27232 was delivered;
the previous host-observation build blocker is resolved. Unfinished software
and runtime work is not relabeled as blocked merely because it needs testing.
No entire-backlog completion, Git publication or data-destructive action is
claimed.
