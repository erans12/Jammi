# Rollback build of Jammi 0.10.1

This branch is **exactly the code of the signed release `v0.10.1-build16`** (commit e4b1e6d) with only the version raised:
`versionCode 30`, `versionName 0.10.1-rollback2` (the first rollback build had 28) (Android refuses to install a lower versionCode over a higher one, and
uninstalling would delete the projects).

Use: if a redesign test build (versionCode 27 or 29) is installed and must be undone, install this APK over it ("Update").
Same package `com.jammi.studio`, same signing key → Android keeps all projects, recordings and settings.
The redesign does not change the project JSON format, so projects saved by the redesign open here unchanged.

A later redesign build must use versionCode 31 or higher so it can again install over this rollback.
