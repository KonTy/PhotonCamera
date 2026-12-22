# Recording integrity: APV and ordinary MP4 video

## Failure signatures

An MP4 can have a valid `moov`, a decodable first image, and two tracks, but still
be unusable. Three APV files had empty audio edits of 7,172–7,258 seconds. In a
fourth, 394 frames had a combined decode timeline of 39.4 ms. Earlier HEVC files
had empty **video** edits. Do not infer how much footage was recorded from a
player's total duration, or delete a file because a player shows black.

`ApvRecorder` used elapsed realtime (including suspend) to timestamp audio, while
video encoder surfaces can be in monotonic time (excluding suspend). Subtracting
the first packet's timestamp from both streams and clamping negatives to zero
explains both failure directions. A sensor's timestamp-source flag alone does
not establish what the encoder actually delivered. Compare AndroidX CameraX's
[VideoTimebaseConverter](https://github.com/androidx/androidx/blob/androidx-main/camera/camera-video/src/main/java/androidx/camera/video/internal/workaround/VideoTimebaseConverter.java).

## Capture and playback checks

* `RecordingTimeline` is local to one recording. It bridges the initial video
  timestamp to uptime, anchors audio using the audio capture clock (first-read
  fallback), and preserves the original spacing of subsequent valid samples.
  Repeated, backwards or grossly future APV timestamps advance by the nominal
  frame period instead. This assumes intra-only APV and AAC-LC, **not** HEVC
  with reordered frames. These corrections are counted, not hidden in tests.
* The microphone must start for a normal APV take. The APV probe explicitly
  requests video only. Keep a pending PCM block across input timeouts and hold
  the first encoded video buffer while the audio format arrives. A three-second
  lack of progress on either expected track alerts the user during recording.
  Encoded packets do not prove the microphone heard the intended sound.
* The finalization banner follows recorder stop, not a timer. After stop,
  `Mp4RecordingCheck` reads MP4 metadata on a background worker. It checks
  expected tracks, sample counts, start edits, track lengths, implied frame rate
  and movie versus elapsed duration. It seeks past the media payload even for
  files larger than 4 GiB. `MP4_TIMELINE_ERROR` prompts the user to retain the
  original; the check never edits, deletes or automatically retimes footage.
  It is not a full decode, a recovery service for interrupted writes or a
  lip-sync measurement. Time-remapped slow motion, hyperlapse, RAW sidecars
  and diagnostic output have separate semantics.
* Video presets now store APV selection separately. Older video presets restore
  their recorded HEVC/AVC choice instead of inheriting the previous live APV bit.
  A direct camera session uses digital zoom during capture. Logical cameras may
  route `CONTROL_ZOOM_RATIO` internally; a ratio does not prove a lens switch.

## Repeatable checks

Offline: use a local reference directory containing original `.mp4` files and
only known corrected counterparts with identical names under `Repaired/`. Never
commit private footage. From the project root:

```sh
javac -d "$CLASSES" app/src/main/java/com/particlesdevs/photoncamera/processing/encoder/Mp4RecordingCheck.java tools/video-lab/CheckArchivedTimelines.java
java -cp "$CLASSES" CheckArchivedTimelines "$ARCHIVE"
```

On an idle PMA110 in landscape, main lens, ordinary Video with HEVC Main10:

```sh
python scripts/verify-photoncamera.py --case integrity --rounds 2 --seconds 50
python scripts/verify-photoncamera.py --case zoom
```

The first case checks actual APV 4:2:2 10-bit video, AAC, per-track timestamps,
duration, an on-device successful timeline check, full host decode and return
to HEVC. The second records through a zoom transition at 4K60. These tests
leave clips on the phone. A 265-second APV test may require more than 32 GB
of temporary space on both devices; set `TMPDIR` to a disk with ample room.
Use an audible and visible synchronized stimulus for perceptual sync testing.

## Protections added 2026-12-21 (build 28943)

* Settings, gallery and Back are refused while a take is running. Theme, font,
  density and locale changes no longer recreate the camera activity.
* Ordinary and APV takes are watched for no camera frames (2 s), no new data
  (5 s), a silent microphone (5 s), low battery and heat; these warn. Storage
  below max(1 GiB, 30 s of the current rate), battery at 3% unplugged, or
  emergency heat stop **and save** the take.
* HEVC recorder errors are handled at every frame rate, not only exact ones.
* Non-empty private recordings are published or kept, never deleted on failure.
* `kill -9` during a take: the HEVC file stayed playable (11.6 s). The APV file
  had no `moov` and would not open. APV takes now keep an ADTS copy of the sound
  in `Android/data/<package>/files/unfinished/`, removed after a clean stop.
  Repair on a computer (input files are only read):

      python tools/video-lab/recover_apv.py take.mp4 repaired.mp4 --fps 60 --audio take.aac

  Verified on a killed 4K60 APV take: 669 pictures and sound. Pass the real
  frame rate and `--color`; picture times are assumed constant, so lip sync is
  approximate. Power loss was not tested; unflushed data can be lost.

### Endurance, 1× STEADY Off, HEVC Main10 SDR 100 Mbit/s, 300 s

| Take | Build | Encoded fps | Timing gaps |
|---|---|---|---|
| 7680×4320 30 | 28942 | 30.01 | 0 |
| 3840×2160 60 | 28942 | 60.03 | 5 |
| 3840×2160 60 | 28938 | 59.92 | 36 |

One file per take is the chosen behaviour (no automatic splitting).

Build 28945: the full-range HDR colour patch appends and syncs the new `moov`
before renaming the old one to `free`, so a crash or full disk keeps a valid
index. Covered by unit tests; no full-range HDR take was made on the phone.

Build 28948: screen-off takes are written directly to their gallery file
(188 s 4K60 verified with the screen off). A camera that never confirms closing
is bypassed after 3 s: the file is finalized and the camera restarted (verified
by freezing the camera provider). Sound may run a few seconds past the picture.

### Still open

Power loss or a dead battery can still lose an HEVC take (one unsegmented file).

EIS/auto-frame swap failures are only logged.
