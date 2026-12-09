# Safety and rollback for the 0.11 UI redesign

| What | Where |
|---|---|
| Last working release (backup) | commit `e4b1e6d`, branch `claude/backup-0.10.1-working`, CI tag `v0.10.1-build16` (APK sha256 `ab27842398e1105f82b7184df86aa9b2e344d3e24edd25868c47beda88b9c2ca`, versionCode 26) |
| Redesign test build | branch `claude/redesign-minimal`, release `v0.11.0-design4-build23`, versionCode 33 (APK sha256 `1eb75b74ae10e4a49e95d4f6d9c5cb4a3121e1777c567276f294fec0c0b6b6e2`) |
| design3 (superseded) | release `v0.11.0-design3-build21`, versionCode 31: passes the design audit; its 360 dp / large-font screenshots showed clipped labels, fixed in design4 |
| design2 (superseded) | release `v0.11.0-design2-build19`, versionCode 29: works, but the emulator design audit found two touch targets under 48 dp and an unlabelled stage; fixed in design3 |
| ~~design1~~ (do not install) | release `v0.11.0-design1-build18`, versionCode 27: **crashes at launch** on Android 14 (emulator QA run 48365104043); replaced by design2 |
| Rollback build | branch `claude/rollback-0.10.1` (= e4b1e6d, version raised only), release `v0.10.1-rollback4-build24`, versionCode 34 (APK sha256 `30125c32ad21942792967d72ee824555bb3db24cf5fd621f79008bb6125edfdb`); the earlier rollback builds 28, 30 and 32 are identical code with lower versionCodes |

All three are signed with the release key (certificate SHA-256 `C2C351FC…471877`, checked by `build-apk.yml`) and use the
package `com.jammi.studio`. A tag push is refused by this environment's git proxy, so the backup point is a branch plus
the existing CI tag; the owner can add a tag `backup-0.10.1` on `e4b1e6d` from GitHub if wanted.

## Why the rollback has a higher versionCode
Android refuses to install a lower versionCode over a higher one (`INSTALL_FAILED_VERSION_DOWNGRADE`). The only way
around it is to uninstall, which deletes every project and recording. So going back from design4 (33) means installing rollback4 (34),
which is the 0.10.1 code. Any later redesign build must use versionCode 35 or higher, with a new rollback above it.

## Data compatibility
The redesign changes UI code only. The project JSON format is unchanged (no new or renamed keys); the redesign adds
only UI preferences (`mixCustom`, `tempoCustom`, `sceneCustom`, `exportCustom`, `takeCustom`), which 0.10.1 ignores.
Original recordings are never rewritten.

## Procedure on the phone
1. Do not uninstall Jammi.
2. Download `Jammi-0.10.1-rollback4.apk` from the release `v0.10.1-rollback4-build24` and open it → "Update".
3. Open Jammi: all projects are listed; open one and press Play.

## Verified
`qa/android/run-emulator.sh` part 3 installs the release-signed APKs 26 → 33 → 34 with `adb install -r` on the
emulator and checks that `firstInstallTime` is unchanged, that a 1 MB recording file keeps its md5, that the
project file remains, and that the app starts; it also confirms that installing 33 over 34 is refused.
