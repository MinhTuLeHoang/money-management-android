# Project Rules (`money-management-android`)

## Versioning & `master` Merges
- **Always bump version before merging into `master`:** Every PR / branch merged into `master` must increment both `versionName` and `versionCode` in `app/build.gradle.kts`:
  - `versionName` using semantic versioning:
    - `patch` (`1.0.0` -> `1.0.1`) for bug fixes, UI tweaks, and refactors
    - `minor` (`1.0.0` -> `1.1.0`) for new features
    - `major` (`1.0.0` -> `2.0.0`) for breaking changes
  - `versionCode` incremented by `1` (`1` -> `2`) on every release so Android allows in-place upgrades.
- On every push/merge to `master`, GitHub Actions (`.github/workflows/build-apk.yml`) reads `versionName` from `app/build.gradle.kts`, builds `money-management-v<versionName>.apk`, publishes a GitHub Release tagged `v<versionName>`, and prunes older releases to keep only the 3 latest versions.
