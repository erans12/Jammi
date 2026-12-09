# Safety and rollback for the 0.11 UI redesign

| What | Where |
|---|---|
| Last working release (backup) | commit `e4b1e6d`, branch `claude/backup-0.10.1-working`, CI tag `v0.10.1-build16` (APK sha256 `ab27842398e1105f82b7184df86aa9b2e344d3e24edd25868c47beda88b9c2ca`, versionCode 26) |
| Redesign test build | branch `claude/redesign-minimal`, release `v0.11.0-design1-build18`, versionCode 27 (APK sha256 `bc153ceb7dd0bcc250adac19dcc8ca350a65f72abe508e150c72bb9d3c8cf1df`) |
| Rollback build | branch `claude/rollback-0.10.1` (= e4b1e6d, version raised only), release `v0.10.1-rollback-build17`, versionCode 28 (APK sha256 `826017d35256c2d889b6a49d1752da0be06cda46dc05c3265d1764449115b625`) |

All three are signed with the release key (certificate SHA-256 `C2C351FC…471877`, checked by `build-apk.yml`) and use the
package `com.jammi.studio`. A tag push is refused by this environment's git proxy, so the backup point is a branch plus
the existing CI tag; the owner can add a tag `backup-0.10.1` on `e4b1e6d` from GitHub if wanted.

## Why the rollback has a higher versionCode
Android refuses to install a lower versionCode over a higher one (`INSTALL_FAILED_VERSION_DOWNGRADE`). The only way
around it is to uninstall, which deletes every project and recording. So going back from 27 means installing 28,
which is the 0.10.1 code. Any later redesign build must use versionCode 29 or higher.

## Data compatibility
The redesign changes UI code only. The project JSON format is unchanged (no new or renamed keys); the redesign adds
only UI preferences (`mixCustom`, `tempoCustom`, `sceneCustom`, `exportCustom`, `takeCustom`), which 0.10.1 ignores.
Original recordings are never rewritten.

## Procedure on the phone
1. Do not uninstall Jammi.
2. Download `Jammi-0.10.1-rollback.apk` from the release `v0.10.1-rollback-build17` and open it → "Update".
3. Open Jammi: all projects are listed; open one and press Play.

## Verified
`qa/android/run-emulator.sh` part 3 installs the release-signed APKs 26 → 27 → 28 with `adb install -r` on the
emulator and checks that `firstInstallTime` is unchanged, that a 1 MB recording file keeps its md5, that the
project file remains, and that the app starts; it also confirms that installing 27 over 28 is refused.
