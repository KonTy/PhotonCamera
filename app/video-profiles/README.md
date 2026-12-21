# Video profiles (schema 1)

`default.json` is the menu and recording policy for an unknown phone. It has no
measured exceptions. Add a sibling JSON file with `schema`, `models` (exact
Build.MODEL names, case insensitive) and the fields that differ. Each field
replaces its default in full, including arrays and nested objects. Rebuild the
app; the profiles are packaged with the signed release. No preferences, user
media, network fetch or runtime JSON parsing is needed. Do not edit generated Java.

* `sizes` are landscape menu candidates, `labSizes` are additional accepted Lab
  input sizes. `wideFallback` is the fallback 16:9 size. Regular Camera2 recorder
  streams provide native aspect choices. Maximum-resolution still streams do not.
* `rates` (fps) and `bitrates` (Mbit/s) are ordered highest first. `colors` and
  `codecs` are ranked for conflict resolution. These candidate lists do **not**
  assert that their cross-product works. `frameLimits` caps individual sizes;
  `regularMax`, `steadyMax`, `apvMax` and `highSpeedMbps` limit specific paths.
  `eightK` describes fallback fixed rates by codec and the normal HEVC bitrate
  window. An exact measurement on the current firmware and lens may supersede a
  conservative rate or advertised minimum frame duration. It cannot enable a
  constrained high-speed session blocked by provider crash evidence.
* `firmware` is the exact Build.FINGERPRINT of the measured `evidence` rows.
  An example for a different phone (replace the identifiers with real measurements):

```json
{
  "schema": 1,
  "models": ["ExamplePhone"],
  "firmware": "example/fingerprint",
  "evidence": [
    {"result":"supported", "camera":["0"], "size":["3840x2160"], "fps":[30],
     "codec":"hevc", "color":["sdr8"], "route":"preview", "mbps":[100]}
  ]
}
```

Each array means **all** listed values in combination. Split rows for correlated
values. `mbps:"*"` explicitly matches any bitrate; use exact lists for new tests.
`failed` wins over `supported`, independent of order. No match means **unknown**;
the app still consults the runtime camera and encoder. `recordOnly` and `preview`
are separate routes. The initial OPPO wildcard rules preserve legacy routing,
not proof of every bitrate. See `docs/VIDEO_MODE_EVIDENCE.md` for measured clips.

APV rules accept `codec: "apv"` in the evidence list, with **explicit** bitrate
targets only. They are separate from the general HEVC/AVC fallback search: APV
uses a different recorder and can consume much more storage. `measuredRoute`
prefers a live preview over recorder-only and the current target over another
target. Never promote a bitrate to a guaranteed ceiling, or infer optical HDR
quality from a file's PQ transfer tag. The 200 Mbit/s 8K60 PQ trial actually
wrote over 1.3 Gbit/s. The APV recording badge counts muxed payload bytes.

`probes` defines the Quick test list and how its stored results map to menu
choices. Keep IDs stable only for identical tests. A `highSpeed` probe discovers
its dimensions from the constrained high-speed table. `brokenHighSpeed` and
`boardsWithBrokenHighSpeed` are provider crash guards; an advertised rate does
not supersede them. `allowUnlistedEightK` is a device exception for the normal
8K route. Do not infer it from a different model or a still capture.

Run `:app:generateVideoProfiles` to validate and compile the catalogue and
`VideoProfileTest`, `ProbeGateTest`, `VideoCapabilityMatrixTest` and the camera
UI tests after changes. Confirm actual encoded size, frame cadence, color and
audio on the target before adding evidence. A new codec implementation or a new
Android capture path still needs corresponding recorder support.
