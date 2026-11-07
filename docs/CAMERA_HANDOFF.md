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

## Work still unresolved

All 235 dirty reviewer source files and 61 dirty Night source files have exact
private copies, tracked patches and hash-indexed merge candidates on the source
disk at `/mnt/code/copilot-preserved/PhotonCamera/consolidation-20261107`.
Thirty reviewer variants and six Night variants produced three-way conflicts.
They were preserved, not applied over newer canonical code. The corresponding
older release commits are not all ancestors of `dev`; this is not a claim that
every branch has been merged. Deliberately reconcile those variants before
calling consolidation complete or removing their worktrees.

Another 646 original authored experimental text files, totaling 7,050,724 bytes,
are preserved privately in `experimental-authored-source02` beneath that same
directory. This includes original unqualified operators and earlier Source
variants, not binaries, signing keys or copied media. Do not execute archived
operators or treat an archive's new file identity as historical qualification.

## Runtime and cleanup boundary

The last handset observation documented in the current README is canonical
27224's bounded ordinary capture/MCRAW campaign. Accepted 27225 source and its
subject controls are a separate source/candidate milestone. The actual current
installed build, writer activity, permissions and phone state were not freshly
inspected during consolidation and remain unknown.

No build, test, install, device operation, push, reset, git-clean, worktree
removal or session deletion was performed during consolidation. Build outputs
are disposable; media, settings, signing keys, data backups and unique source
are not. Session/artifact deletion is coordinator-owned and requires verified
preservation and the exact pending user confirmation.

For the next coding session: inspect clean/dirty state, review the conflict
inventory, reconcile actual unique camera deltas without reverting later
interval/27225 fixes, then run the combined canonical build and focused
regressions only after the disk-cleanup gate permits that workload. Handset
qualification and any separate host-bootstrap execution need their own
authorization. Do not fabricate a host qualification record, relax camera
ownership/retirement gates, infer O-Log2 from Main10/HDR, or promote advertised
sensor modes to demonstrated runtime support.
