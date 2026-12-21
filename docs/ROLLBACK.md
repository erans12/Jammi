# Safety and rollback for the 0.11 UI redesign

| What | Where |
|---|---|
| **Sprint release (0.11.0-rc1)** | branch `claude/audio1`, rollback checkpoint branch `checkpoint/stable-0.11.0-rc1` (= the release commit), release `v0.11.0-rc1-build47`, versionCode 56: the audio3 code with only the version raised (RELEASE_0.11.0-rc1.md) |
| Audio builds | branch `claude/audio1`: `v0.11.0-audio3-build46` (55, commit 3163547), `v0.11.0-audio2-build45` (54, 5ca6463), `v0.11.0-audio1-build43` (53, 675dece; build44 is the same commit rebuilt), probe `v0.11.0-audio1-probe-build42` (52, a497485) |
| Sync test build (0.11 sync1) | branch `claude/nifty-pasteur-jk3moj` (commit d1619d5), release `v0.11.0-sync1-build40`, versionCode 50 (APK sha256 `9391e48f22e34ce1a97066353a1c89726ebb57133d7cc307d6bbb3e836e6a4f4`): click1 plus the approved sync steps (RELEASE_0.11.0-sync1.md) |
| Rollback for sync1 → click1 | branch `claude/rollback-click1` (= e665e28 + version raised, commit fab9a00; app code = click1 2bd4686), release `v0.11.0-click1-rollback1-build41`, versionCode 51 (APK sha256 `047e0cdcc4878c0aab5d437c31dc0c700446b1632470c9f80c839e828a99d1e0`) |
| Click test build (0.11 click1) | release `v0.11.0-click1-build39`, versionCode 49 (commit 2bd4686, APK sha256 `7011ce7dd5d095fc74d83abeed194088395f01308b4a3ec98a58eea61b40e2b8`) |
| Sprint test build (0.11 sprint1) | branch `claude/nifty-pasteur-jk3moj`, release `v0.11.0-sprint1-build37`, versionCode 47 (APK sha256 `5949e7666dac436a067006ddb3467576f4382b1226dfababb3df923388f62da7`): camfix1 plus the engine sprint (RELEASE_0.11.0-sprint1.md) |
| Rollback for sprint1 → design8b | branch `claude/rollback-design8b-2` (= rollback1 65ccf9c + version raised, commit 5574eae; app code = design8b 5d71ca4), release `v0.11.0-design8b-rollback2-build38`, versionCode 48 (APK sha256 `eb0f447c211eac19921c71b0d62339d77e57d0824d8919f3d7c76bdcd828c364`) |
| Last working release (backup) | commit `e4b1e6d`, branch `claude/backup-0.10.1-working`, CI tag `v0.10.1-build16` (APK sha256 `ab27842398e1105f82b7184df86aa9b2e344d3e24edd25868c47beda88b9c2ca`, versionCode 26) |
| Camera-release fix test build (0.11 camfix) | branch `claude/camera-lifecycle`, release `v0.11.0-camfix1-build35`, versionCode 45 (APK sha256 `06327229e36d98d6f1eb206c96350153fd58e0f8bb2c5d60db351c973349ff7c`): design8b plus the camera released off the main thread (RELEASE_0.11.0-camfix1.md) |
| Rollback for camfix1 → design8b | branch `claude/rollback-design8b` (= checkpoint 5d71ca4, version raised only, commit 65ccf9c), release `v0.11.0-design8b-rollback1-build36`, versionCode 46 (APK sha256 `e0dc413ff6a3bb0a2e7eddf62d517355dbc0dcba689b696de793668b8952de8e`) |
| design8b checkpoint (untouched) | branch `claude/checkpoint-design8b` = 5d71ca4 |
| Redesign test build | branch `claude/redesign-minimal`, release `v0.11.0-design8b-build33`, versionCode 43 (APK sha256 `38829903a3042d16f6e840c4062aa9afbddc3303227d531c60c6c25ae8abbb57`, commit 5d71ca4): camera-first stage (full-width 9:16 camera, overlaid controls), 8 solid function colours, dark disabled keys over the camera |
| design8 (superseded by design8b) | release `v0.11.0-design8-build31`, versionCode 41 (commit 51e5ad7): same as design8b except that disabled keys over the camera turned light grey while recording |
| design7 (bold colours, checkpoint) | release `v0.11.0-design7-build29`, versionCode 39 (sha256 `c88fb2a1…d511a`); branch `claude/checkpoint-design7` (d8fc986) |
| design6 (pastel polish, checkpoint) | release `v0.11.0-design6-build27`, versionCode 37; branch `claude/checkpoint-design6` (1c662f5) |
| design4 (approved layout, checkpoint) | release `v0.11.0-design4-build23`, versionCode 33 (sha256 `1eb75b74…b6b6e2`); branch `claude/checkpoint-design4` (b8c8eb5) |
| design3 (superseded) | release `v0.11.0-design3-build21`, versionCode 31: passes the design audit; its 360 dp / large-font screenshots showed clipped labels, fixed in design4 |
| design2 (superseded) | release `v0.11.0-design2-build19`, versionCode 29: works, but the emulator design audit found two touch targets under 48 dp and an unlabelled stage; fixed in design3 |
| ~~design1~~ (do not install) | release `v0.11.0-design1-build18`, versionCode 27: **crashes at launch** on Android 14 (emulator QA run 48365104043); replaced by design2 |
| Rollback build | branch `claude/rollback-0.10.1` (= e4b1e6d, version raised only), release `v0.10.1-rollback9-build34`, versionCode 44 (APK sha256 `dac165b6b34dc893f535b1fef8ce42ae845b856fe7fa28c705c13fc468f20eea`); the earlier rollback builds 28 to 42 are identical code with lower versionCodes |

All three are signed with the release key (certificate SHA-256 `C2C351FC…471877`, checked by `build-apk.yml`) and use the
package `com.jammi.studio`. A tag push is refused by this environment's git proxy, so the backup point is a branch plus
the existing CI tag; the owner can add a tag `backup-0.10.1` on `e4b1e6d` from GitHub if wanted.

## Why the rollback has a higher versionCode
Android refuses to install a lower versionCode over a higher one (`INSTALL_FAILED_VERSION_DOWNGRADE`). The only way
around it is to uninstall, which deletes every project and recording. So going back from design8b (43) means installing rollback9 (44),
which is the 0.10.1 code. Any later redesign build must use versionCode 45 or higher, with a new rollback above it.
Going back from design8b to design7 the same way would need design7's code rebuilt with versionCode 45 (not built; the checkpoint
branch `claude/checkpoint-design7` holds it).

**After installing camfix1 (45):** going back to design8b means installing `v0.11.0-design8b-rollback1-build36` (46, design8b code).
rollback9 (44, 0.10.1 code) is then lower and would be refused; going back to 0.10.1 from 45/46 needs the 0.10.1 code rebuilt with
versionCode 47 or higher (not built; branch `claude/rollback-0.10.1` holds it). The next camfix/redesign build must use 47 or higher.

**After installing sprint1 (47):** going back means installing `v0.11.0-design8b-rollback2-build38` (48, design8b code). camfix1 (45)
and rollback1 (46) are then lower and would be refused. The next build must use versionCode 49 or higher. The sprint adds only
preferences (`captureQuality`, `devAudioSource` values, `devCameraHq`), which design8b ignores; the project JSON is unchanged.

**After installing sync1 (50):** going back means installing `v0.11.0-click1-rollback1-build41` (51, click1 code). click1 (49),
sprint1 (47) and rollback2 (48) are then lower and would be refused. The next build must use versionCode 52 or higher. sync1 adds five
per-take keys (`syncStream`, `syncRoute`, `syncCorrection`, `syncVerified`, `retimedFrames`, all read with `opt*` defaults); click1
ignores them and drops them on its next save. A take re-timed by sync1 keeps its re-timed `trimFrames` and `videoLeadMs` (existing
keys), so it plays the same in click1. Original recordings are never rewritten.

**After installing rc1 (56):** audio1 to audio3 (52-55) and every earlier build are lower and would be refused. rc1 is the audio3
code, so there is nothing to roll back to between them. Going back to the sync1 code (the owner's sync baseline, Raw recording) needs
`d1619d5` rebuilt with versionCode 57 or higher (not built: branch `claude/rollback-sync1` = d1619d5 + version raised, then run
`build-apk.yml` on it). Data: audio1 to audio3 add no project keys; sync1 keeps MIC takes playable (PCM and JSON unchanged) but does not see
the MIC-tagged calibrations (`#MIC`, `:MIC`), so it asks for a new Headphone sync. The next build must use versionCode 57 or higher.

## Data compatibility
The redesign changes UI code only. The project JSON format is unchanged (no new or renamed keys); the redesign adds
only UI preferences (`mixCustom`, `tempoCustom`, `sceneCustom`, `exportCustom`, `takeCustom`), which 0.10.1 ignores.
Original recordings are never rewritten.

## Procedure on the phone
From camfix1 (45) back to design8b: do not uninstall; download `Jammi-0.11.0-design8b-rollback1.apk` from the release
`v0.11.0-design8b-rollback1-build36`, open it → "Update"; open Jammi, open a project and press Play.

From design8b (43) back to 0.10.1:
1. Do not uninstall Jammi.
2. Download `Jammi-0.10.1-rollback9.apk` from the release `v0.10.1-rollback9-build34` and open it → "Update".
3. Open Jammi: all projects are listed; open one and press Play.

## Verified
camfix: `qa/android/upgrade-tags.txt` = 43 → 45 → 46 (design8b → camfix1 → design8b-rollback1), same checks as below (emulator runs listed
in RELEASE_0.11.0-camfix1.md). The CI build of each APK checks the certificate and the package; `git diff 5d71ca4 claude/rollback-design8b`
shows only the version strings.

design8b: `qa/android/run-emulator.sh` part 3 installs the release-signed APKs 39 → 43 → 44 (design7 → design8b → rollback9) with `adb install -r` on the
emulator and checks that `firstInstallTime` is unchanged, that a 1 MB recording file keeps its md5, that the
project file remains, and that the app starts; it also confirms that installing 43 over 44 is refused.
