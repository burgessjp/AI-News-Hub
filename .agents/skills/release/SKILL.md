---
name: release
description: >-
  Standard release runbook for AI HubReader (Android). Use this skill when the
  user asks to release a new version, prepare a release, update the changelog
  for a release, or push a v* tag to trigger the GitHub Release APK workflow.
---

# AI HubReader Release Runbook

Use this procedure to ship a new `vX.Y.Z` release of AI HubReader. Pushing a `v*`
tag automatically triggers `.github/workflows/release.yml` to build the signed
release APK and publish the GitHub Release with release notes extracted from
`CHANGELOG.md`.

Reference docs:
- Full mechanism & troubleshooting: [docs/release.md](../../../docs/release.md)
- CI workflow: [.github/workflows/release.yml](../../../.github/workflows/release.yml)

## 1. Pre-flight Checks

1. **Confirm target version `X.Y.Z`** (SemVer). If the user did not specify the
   version number, ask before editing files.
   - Compute `versionCode = X * 10000 + Y * 100 + Z` (e.g. `2.1.0` -> `20100`).
   - `MINOR` and `PATCH` must each stay `<= 99`.
2. **Verify clean baseline on `main`**:
   ```bash
   git status
   git tag --sort=-v:refname | head -n 5
   ```
   - Ensure the working tree is clean, on `main`, and up to date with
     `origin/main`. If there are uncommitted changes or local divergence, pause
     and confirm with the user.
3. **Collect changes since the previous tag**:
   ```bash
   git log <last-tag>..HEAD --format="=== %h %s ===%n%b"
   ```

## 2. Update Release Files

### 2.1 Update `CHANGELOG.md`

`CHANGELOG.md` is the **single source of truth** for both:
- The in-app Changelog screen (copied into assets by `syncChangelogAssets` and
  parsed by `app/src/main/java/com/peng/ainewshub/ui/more/ChangelogData.kt`).
- The GitHub Release body (extracted by `awk` in `.github/workflows/release.yml`).

Steps:
1. Get the current CST date:
   ```bash
   TZ=Asia/Shanghai date "+%Y-%m-%d"
   ```
2. Insert a new section between `## [Unreleased]` and the previous version:
   ```markdown
   ## [X.Y.Z] - YYYY-MM-DD

   ### 新增

   - **功能名** -- 面向用户的简明说明

   ### 改进

   - **改进项** -- 面向用户的简明说明

   ### 修复

   - **修复项** -- 面向用户的简明说明
   ```
3. **Content rules**:
   - Keep **user-visible changes only**; omit pure refactors, test additions,
     CI/chore cleanups, and doc/promo updates.
   - Header format must strictly match `## [X.Y.Z] - YYYY-MM-DD` (exact brackets
     and spaces, required by both `awk` and `VERSION_HEADER_REGEX`).
   - Use `- **Title** -- description` (keep `**bold**` markers for in-app
     rendering, Chinese full-width punctuation, spaces between CJK and
     Latin/numbers, and `--` for dashes).

### 2.2 Sync Fallback Version Numbers

Update the fallback `versionCode` and `versionName` (and their inline comment)
in both files so local debug builds and PR builds reflect the new version:
1. `app/build.gradle.kts` (`android.defaultConfig`):
   ```kotlin
   // 版本号默认 X.Y.Z(<versionCode>),发版时同步此兜底值;release.yml 从 tag 经 -PversionName/-PversionCode 注入
   versionCode = (findProperty("versionCode") as? String)?.toIntOrNull() ?: <versionCode>
   versionName = findProperty("versionName") as? String ?: "X.Y.Z"
   ```
2. `docs/release.md`: update the matching code snippet showing the fallback
   values.

## 3. Local Validation (Required)

1. **Verify `release.yml` changelog extraction** produces the exact body
   expected for the GitHub Release:
   ```bash
   awk -v ver="X.Y.Z" '$0 ~ "^## \\[" ver "\\]" { found = 1; next } found && /^## / { exit } found { print }' CHANGELOG.md
   ```
2. **Run Android unit tests and debug build** (verifies compilation, unit tests,
   and `:app:syncChangelogAssets`):
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
3. If `scripts/` changed since the last tag and was not already tested, also run:
   ```bash
   scripts/.venv/bin/python -m pytest scripts
   ```

Do not proceed to commit/tag if any validation fails.

## 4. Commit, Tag, and Push

Commit messages in this repo use **English Conventional Commits**:

```bash
git add CHANGELOG.md app/build.gradle.kts docs/release.md
git commit -m "docs(release): prepare vX.Y.Z"
git tag vX.Y.Z
git push origin main vX.Y.Z
```

## 5. Verify Remote Release Trigger

Confirm `.github/workflows/release.yml` started for `vX.Y.Z` (typical run time
is ~4 minutes):

```bash
gh run list --workflow=release.yml --limit 3
```

Once finished, you can verify the published asset with:

```bash
gh api repos/burgessjp/AIHubReader/releases/tags/vX.Y.Z --jq '.assets[].name'
```

## Guardrails

- **Never commit signing secrets** (`*.jks`, `*.keystore`, `keystore.properties`);
  CI restores them from GitHub Secrets.
- **Keep the release commit clean**: only stage release-prep files; never fold
  unrelated refactors or untracked files into the release commit.
- **No manual GitHub Release edits** unless CI failed: `release.yml` creates the
  release, body, and `app-release.apk` automatically from the pushed tag.
