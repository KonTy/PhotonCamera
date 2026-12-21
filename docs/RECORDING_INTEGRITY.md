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
