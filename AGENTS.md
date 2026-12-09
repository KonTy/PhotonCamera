# Agent rules for PhotonCamera

## Hard UI rules (all camera modes)

1. **Foreground is always fully opaque.** Text, icons, chips and mode labels are never alpha-faded; only backgrounds may blur or darken.
2. **Never disable, grey out or hide a menu option.** Every option stays selectable.
   When the user picks an option that conflicts with the current settings (for example
   240 fps slow-mo, 8K60, 8K 4:2:2), show a confirmation dialog that says the option is only
   supported with other settings and lists the exact changes.
   - Yes: apply the choice and set every conflicting setting to the highest value compatible with it
     (highest resolution, then bit depth/chroma, bitrate, ...), taken from `VideoCapabilityMatrix`.
   - No: keep the previous selection unchanged.
   Saved settings that are impossible on load are clamped to the nearest valid combination.
