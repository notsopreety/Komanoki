# Contributing

Bug reports and pull requests are welcome. For a source that stopped working, say which title and
chapter you opened and what the app showed.

## Build

JDK 21 and the Android SDK (platform 37) are all you need.

    ./gradlew :app:assembleDebug          # installs next to a release build, as app.komanoki.debug
    ./gradlew :app:assembleRelease

Release builds use the debug key unless `local.properties` names a signing file:

    komanoki.signing=/path/outside/the/repo/signing.properties

with `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in it. Never commit either.

## Check sources against the live sites

    ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
    adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
    adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    adb -s <serial> shell am instrument -w -e class app.komanoki.ProbeTest \
      -e lang en -e shard 0 -e shards 4 \
      app.komanoki.debug.test/androidx.test.runner.AndroidJUnitRunner
    adb -s <serial> logcat -d -s Probe

`LiveSourcesTest` in `:source` does the same for the built-in sources, in more depth.

## Record the startup profile

    baselineprofile/record.sh <serial>

Use this script and not the Gradle task, which installs on every connected device.

## Draw the icons

The logo is computed in `art/make_logo.py`. Change it there and run it again; it writes every icon.

## Style

- Say why in comments, not what.
- Colours, shapes and motion come from `MaterialTheme`.
- Give every screen a loading, an empty and an error state, and try it at 200 % text size.
