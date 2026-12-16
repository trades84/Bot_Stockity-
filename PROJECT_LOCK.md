# BOT STOCKITY — PROJECT LOCK / UNLOCK

## Default state: LOCK ALL

As of the v0.1.475 visual test, the repository is in **LOCK ALL** mode.

No source, strategy, UI, detector, configuration, dependency, workflow, signing, or release change is authorized by default.

## Unlock protocol

A change may proceed only after the repository owner account `trades84` reviews and approves the exact pull-request head commit.

The owner's APPROVED review must include a scope marker, for example:

- `[UNLOCK: INTERNAL detector only]`
- `[UNLOCK: INTERNAL diagnostic UI only]`
- `[UNLOCK: documentation only]`

The review must describe the precise allowed files/behavior. A new commit changes the PR head and invalidates the approval; the owner must review the new exact revision again.

A title marker, an ordinary comment, a request from an assistant, or a green build is **not** permission to unlock.

## Lock commands used in project handoffs

- `LOCK ALL` — default; no changes permitted.
- `UNLOCK <exact scope>` — only after the owner has approved that exact PR revision using the review protocol above.
- `LOCK ALL` — restore immediately after the approved work and verification.

## Permanent invariants unless explicitly unlocked

- Strategy formulas, factor weights, BUY/SELL/WAIT decision logic.
- Default `CandleDetector.detect` behavior.
- External mode and `OverlayService.kt`.
- Previously accepted panel behavior and passing detector behavior.
- No merge, release, or production publication without separate explicit owner approval.

## Enforcement notes

- `.github/workflows/project-lock-guard.yml` fails pull-request checks unless an owner APPROVED review exists for the exact current head SHA and includes a non-empty `[UNLOCK: ...]` scope marker.
- `.github/CODEOWNERS` assigns every repository path to `@trades84`.
- Existing engine, factor, and UI lock guards remain in place.
- GitHub branch protection/ruleset must also be enabled on `main`: require pull requests, require the `Require explicit owner approval for every change` status check, require code-owner review, dismiss stale approvals, and restrict direct pushes. This API connection could not configure branch protection; it must be enabled in repository Settings by an administrator.

A passing workflow alone cannot stop an administrator from directly pushing to an unprotected branch. Until the branch protection settings are enabled, treat the repository lock as workflow-enforced for pull requests, not as an absolute server-side write lock.
