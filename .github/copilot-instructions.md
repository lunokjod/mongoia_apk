# MongoIA — instructions for code changes

## Before every build: bump the version

`versionName` (`appVersionName` in `app/build.gradle`) is `X.Y.Z` (Major.Minor.Patch) and is bumped **on every real code change, before compiling**:

- **patch** — bug fix, tweak, small adjustment → `Z+1` (e.g. `1.0.0` → `1.0.1`)
- **minor** — new feature or noticeable change → `Y+1`, `Z=0` (e.g. `1.0.1` → `1.1.0`)
- **major** — big change or new subsystem → `X+1`, `Y=0`, `Z=0` (e.g. `1.1.0` → `2.0.0`)

`versionCode` is **derived** from it in `app/build.gradle` (`major * 10000 + minor * 100 + patch`, e.g. `2.2.2` → `20202`), so bumping `appVersionName` is the only edit needed — never set `versionCode` by hand.

That number is the app version (`PackageManager` / `BuildConfig.VERSION_NAME`) and the one the label at the bottom of the start screen shows: `MongoIA Android Assistant vX.Y.Z` (read from `BuildConfig.VERSION_NAME`, never hard-coded).

## Building

The Gradle wrapper is not in the repo and the system `gradle` (4.4.1) is too old. Build with a Gradle 8.x and **JDK 21**, otherwise the build script fails with `Unsupported class file major version 69`:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 gradle assembleDebug --offline
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`; `MongoIA-debug.apk` (repo root, git-ignored) is a copy of it.
