# Build, signing and CI

No secret values appear in this file or anywhere in the repository.

## Toolchain

The build uses the Android SDK directly, without Gradle:

1. `aapt2 compile` and `aapt2 link` against platform 35 `android.jar`. This generates `R.java`.
2. **ECJ 3.38.0**, in `-8` mode, compiles `src/com/jammi/studio/*.java`.
3. `d8 --min-api 31` produces `classes.dex`.
4. The dex is added to the APK, which is then put through `zipalign -f 4`.
5. `apksigner sign`, then `apksigner verify --print-certs`.
6. All `tests/test_*.py` run, followed by the numeric gate `qa/jvm/compare.sh src/com/jammi/studio v097`.
   The build fails on any `|FAIL|`.

The whole sequence lives in `build.sh`, which requires these environment variables:

| Variable | Meaning |
|---|---|
| `ANDROID_PLATFORM_JAR` | `$ANDROID_HOME/platforms/android-35/android.jar` |
| `ANDROID_BUILD_TOOLS` | `$ANDROID_HOME/build-tools/35.0.0` |
| `ECJ_JAR` | `ecj-3.38.0.jar` (Maven Central `org/eclipse/jdt/ecj/3.38.0`) |
| `JAMMI_KEYSTORE` | path to the release keystore file (never in the repo) |
| `JAMMI_KS_PASS` | keystore/key password (never in the repo) |

`build.sh` strips non-printable characters from the password. If the password does not open the
keystore, it also tries `android`, which keeps the original 0.9.5 key working.

## Signing identity (must never change)

- Application ID: `com.jammi.studio`
- Release certificate SHA-256:
  `C2C351FC60CCD37F4ADF19E6B3579AB7E72ABE38F9F2901040A5DB8685471877`

The key is the one that signed 0.9.5. If the key or the ID changes, Android refuses the update and the
owner would have to uninstall, which **deletes every project**. The release workflow checks both values
and fails the build if either differs.

## GitHub Actions

### `build-apk.yml` (release)

- **Runs on:** every push to `main`, tags `v*`, or a manual run.
- **Secrets** (repository → Settings → Secrets and variables → Actions):
  - `JAMMI_KEYSTORE_B64`: the keystore as base64. Whitespace is tolerated, and the expected length is
    about 3576 characters.
  - `JAMMI_KS_PASS`: the password.
- **Steps:**
  1. Install SDK 35 and download ECJ.
  2. Restore the keystore to `$RUNNER_TEMP`.
  3. Run `./build.sh`.
  4. Verify the certificate and package.
  5. Upload the artifact `Jammi-APK`.
  6. Create the GitHub Release `v<versionName>-build<run_number>` with the APK attached.
  7. Delete the keystore, even if an earlier step failed.
- The owner installs from **Releases** on the phone. Each push to `main` publishes a new release, so put
  `[skip ci]` in the commit message for docs-only commits.
- `gh` GraphQL may be blocked by some proxies; the REST call `gh api repos/erans12/jammi/releases` works.

### `qa-android.yml` (emulator QA)

- **Runs on:** pushes to `qa/**` branches, or a manual run.
- **Signing:** builds two **throw-away debug-signed** APKs with `qa/android/build-qa.sh`. These are the
  unmodified app and the harness `com.jammi.qa`. The release key is never used here.
- **Emulator:** API 34 `google_apis` x86_64 (pixel_6), KVM, `reactivecircus/android-emulator-runner@v2.30.1`,
  emulated front and back cameras. The `-noaudio` option is deliberately absent.
- **Script:** `qa/android/run-emulator.sh`. It runs:
  - the engine harness (`QaActivity`);
  - the real workflow modes `e2e1` (new project → record → Keep → overdub while the first take plays →
    preview → export), `e2e2` (after a force-stop: reopen, preview, export) and `legacy` (a project in
    0.9.6 format with distinguishable synthetic takes, identity and mirror export checks);
  - monkey and lifecycle stress tests.
- Results are the `QA|<id>|PASS|FAIL|INFO|…` lines in the log. The artifact is `qa-out` (screenshots,
  logs, device files), kept for 30 days.
- **Last full run for 0.9.8** (run 47096950569): 38 PASS, 0 FAIL.

## Branches and tags (2026-12-07)

| Ref | Meaning |
|---|---|
| `main` | Current development line. 0.9.8 code plus the handover docs. |
| `v0.9.8-build12` (tag) + `checkpoint/stable-0.9.8` (branch) | **Rollback checkpoint:** commit `c454b0d`, the exact code of the 0.9.8 release that recorded and exported on the Redmi. The release workflow created the tag, and its GitHub Release holds the APK. |
| `checkpoint/handover-2026-12-07` (branch) | Commit `ebc51f0`, which added CLAUDE.md, HANDOVER.md and `docs/` with no code change. |
| `v0.9.6-build10`, `v0.9.7-build11` | Earlier tags created by the release workflow; each GitHub Release holds its APK. |

The handover session could not push new tags, because the sandbox proxy blocks tag writes, so it pushed
the `checkpoint/*` branches instead. In a session that can push tags, optionally add annotated tags as
well. Their names must not start with `v`, so they don't trigger a release:
`git tag -a stable-0.9.8 c454b0d -m "Rollback checkpoint 0.9.8" && git push origin stable-0.9.8`.
Never delete or rewrite the `checkpoint/*` branches.
| `v0.9.9-build13` (tag) | 0.9.9 diagnostics build, commit `c6de648` on branch `claude/nifty-pasteur-jk3moj`, built by a manual run of `build-apk.yml` on that branch (`main` not updated yet). Certificate checked: C2C351FC…1877. |
| `v0.10.0-build15` (tag) | 0.10.0 (versionCode 25), commit `32f3ed9` on branch `claude/nifty-pasteur-jk3moj`, manual run of `build-apk.yml`; certificate checked C2C351FC…1877. Run #14 (commit `7e3bddf`) stayed queued without a runner for an hour and could not be cancelled; if it ever runs it publishes `v0.10.0-build14` from older code. |
| `dev/0.9.7`, `dev/0.9.8` | Old working branches, already merged. |
| `qa/0.9.7`, `qa/0.9.8` | Branches used to trigger emulator QA. |
| `qa/audit` | The independent 0.9.6 QA audit harness. Not merged; contains extra QA code. |
| `claude/audio1` + `checkpoint/stable-0.11.0-rc1` | 2026-12-21: active branch (0.11.0 sync1 → audio3) and the rollback checkpoint of the 0.11.0-rc1 release (versionCode 56), built by manual runs of `build-apk.yml` on the branch. Current refs and rollback path: `HANDOVER.md` §0 and `docs/ROLLBACK.md`. |

## Rolling back

To rebuild the known-good code without losing history:

```bash
git checkout -b rollback/0.9.8 v0.9.8-build12      # same commit as checkpoint/stable-0.9.8
# bump versionCode above the latest released one, then merge to main
```

Android refuses a downgrade over an installed build with a higher `versionCode`. A rollback release
must therefore carry the old code with a **new, higher** `versionCode`. The APK of `v0.9.8-build12` can
still be installed over 0.9.8 builds that use the same `versionCode`.
