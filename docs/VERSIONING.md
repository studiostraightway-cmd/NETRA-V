# NETRA-V Versioning

## Current baseline

- Version: v0.1.0
- Status: Baseline checkpoint (source snapshot)
- Created: 2026-12-27
- Baseline commit: c6c4afcb490cc0d42f97b431d6310c3fb01a21a5
- Checkpoint branch: checkpoint/v0.1.0-baseline-2026-12-27

## Rollback policy

This branch is a rollback point. Do not develop directly on this checkpoint branch.
For each implementation stage:
1. Create a dedicated feature branch from the latest accepted checkpoint.
2. Make one logically isolated change set.
3. Run build, unit tests, and relevant device/integration checks.
4. Record results and known limitations.
5. Merge only after acceptance; otherwise close/revert the stage branch and return to the last accepted checkpoint.

## Important

This is a Git source-code checkpoint only. It does not certify that an APK was built, tested, or released. Build artifacts must be attached to a release only after their checks pass.
