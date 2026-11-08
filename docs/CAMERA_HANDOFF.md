# Camera consolidation handoff

Continue in the canonical in-place checkout at `/mnt/code/sources/PhotonCamera`,
on `dev`. Read the repository instructions and current README first. Do not
create another app copy to continue completed feature work.

## Preserved development work

`5c877ee27cf0d07dd97a7d37c9a320f25a3b0951` preserves the combined camera
updates and foreground interval experiments: 64 existing source/documentation
paths, including the previously untracked interval and subject-focus classes and
regressions.

`8c7536358817baeb0c5a0d831a760a6e4e257983` preserves 87 portable inert
experimental source files plus their index and documentation under
`tools/experimental/host-watchdog`. These files are excluded from the Android
implementation by location and `.source` suffix, not runtime-qualified helpers.
Private path placeholders invalidate historical execution pins. Source104's
independent static review was interrupted by consolidation and was not run.

The canonical camera contains the combined manual-focus/infinity, autofocus,
Fn controls, preview/layout, RAW recording ownership, handheld Night/common-crop
and subject-AF source work. Later foreground interval work is also preserved in
that implementation. Their individual qualification limits remain in README;
preservation does not turn unstable or unbuilt features into accepted ones.

The checked camera source-text inventory from the frozen accepted 27225
snapshot has no authored files missing from the canonical checkout; generated
native-build headers and compiler-ID sources are not authored source and must
not be restored as features.

## Completed local history integration

All 235 reviewer and 61 Night dirty source files were committed before their
histories were integrated. The source worktrees became clean without overwriting
their files or deleting untracked source.

| Local commit | Purpose |
|---|---|
| `0c64282a65755a4fa8025c2c33463803b4570ce8` | Preserve the exact 235 reviewer source files |
| `2cbaa3f8dd3b144e33e6a2f9c604187eec078199` | Preserve the exact 61 Night source files |
| `dd93cf422442329be834e313cc04273ee3c948b7` | Actual two-parent reviewer integration |
| `9208e0a18b35b0c8aa00a0304fde80079abf928a` | Actual two-parent Night/manual/AF integration |

The second merge also makes `681766debc1748c511bbae16b1583a7c2fc82e32`
(manual PHOTO) and `2188fa09136e5ad5b48edee8d34b59b2a93271ed` (AF lifecycle)
reachable. The existing mode, performance and handheld-Night baseline
`b2eff821a858033515eb2700e7292befecc95225` was already an ancestor.

Actual merging exposed 31 reviewer conflict paths and 11 Night/release-parent
conflict paths. Two identical tuning resolutions reused by Git were independently
checked against canonical bytes; nine Night paths remained unresolved before
explicit reconciliation. This corrects the earlier informal 30/6 count: the
dirty-only inventory omitted release-parent overlaps and undercounted reviewer
paths. All conflicts are now resolved, with 51 older text variants and per-file
rationale in `tools/experimental/camera-history/{reviewer,night}-index.json`.
No blanket strategy-ours merge or older-tree replacement was used.

Inspection found no missing unique functional delta: existing infinity/manual
focus, one-shot/tagged AF, Night saver/result ownership, registration and common
crop already contain that work. The older alternatives would remove newer
subject/interval controls, RAW/gyro ownership, guarded UI transforms and tuning
repairs. Their exact bodies remain in inert `.source` history instead of
replacing current behavior. All active `app/` implementation, resource and
regression bytes remain identical to the newer pre-merge
`1ec1a30d968714d3c528a1f5e8d8e22766b915a2` tree; no retracted Fn clipping patch
was reapplied. This is source/history reconciliation, not new runtime acceptance.

Exact original private copies, patches, merge candidates and capture records
remain on the source disk at
`/mnt/code/copilot-preserved/PhotonCamera/consolidation-20261107`.

The remaining authored experiment-code recovery gap is closed in
`tools/experimental/host-watchdog/authored-history/code-index.json`. It maps
881 source/patch occurrences: all 646 original PF texts, 176 shallow cooperative
host/native antecedents, 43 Root ABI/host helpers and 16 reviewer native91/decoder
sources. After reusing existing and duplicate source bodies, 470 missing inert
portable bodies were added (7,823,380 bytes). This includes native91's six
C/header implementations and Root's ABI probe/worker/controller variants.
Imported SDK/dependency bodies, binaries, signing keys, media and raw execution
receipts were not collected.

The selected source/patch snapshots are now redundant for code recovery; Git
holds the portable logic and indexes its original hashes. Path normalization
invalidates old authority and execution bindings. This is not permission to
delete an entire mixed archive: unselected unique authored work, user data and
still-required provenance remain separate cleanup checks. Do not execute
archived operators or treat preserved source as runtime qualification.

## Runtime and cleanup boundary

The last handset observation documented in the current README is canonical
27224's bounded ordinary capture/MCRAW campaign. Accepted 27225 source and its
subject controls are a separate source/candidate milestone. The actual current
installed build, writer activity, permissions and phone state were not freshly
inspected during consolidation and remain unknown.

The coordinator's `/mnt/code/copilot-preserved/OPPO/HANDOFF.md` records a later
installed canonical 27225 with bounded rear-camera QA. Treat 27224 as the older
README observation, not the latest known installation. Neither historical
record establishes current phone state or qualifies the later interval source.

Continuation source inspection at `c261cb93` found an interval ownership leak
when manual still focus is rejected before submission. The canonical controller
now finishes that unsent interval ticket as failed; the real-controller
regression in `IntervalCaptureCallbackTest` covers PHOTO/NIGHT and subsequent
sequence admission. These source changes are committed locally, not a build/test
or handset pass. The unchanged-app-byte statement above describes consolidation,
before this follow-up. Build/test and device authorization gates remain in force.

No build, test, install, device operation, push, reset, git-clean, worktree
removal or session deletion was performed by this consolidation session. Build outputs
are disposable; media, settings, signing keys, data backups and unique source
are not. Session/artifact deletion is coordinator-owned and requires verified
preservation under the user's cleanup condition. This source task performs no
deletion; the coordinator retains removal ownership.

For the next coding session: inspect current clean/dirty state and confirm the
integrated ancestry before cleanup. The supplied local camera histories are now
integrated; do not replay old alternatives over later interval/27225 fixes.
Run the combined canonical build and focused regressions only after the
disk-cleanup gate permits that workload. Handset
qualification and any separate host-bootstrap execution need their own
authorization. Do not fabricate a host qualification record, relax camera
ownership/retirement gates, infer O-Log2 from Main10/HDR, or promote advertised
sensor modes to demonstrated runtime support.
