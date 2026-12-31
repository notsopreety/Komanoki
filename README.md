# Komanoki

A Material 3 Expressive manga reader for Android 8.0 and up.

- `:app`: Compose UI, Room library, reader
- `:source`: sources and networking, adapted from Wammy (see `NOTICE`)
- `:baselineprofile`: startup profile, recorded with `baselineprofile/record.sh <serial>`

## Build

    ./gradlew :app:assembleRelease

Release builds are signed with the debug key. Set your own signing config before distributing.

## Check the sources

Sites change often. This runs every source from listing to image against the live sites:

    ./gradlew :source:assembleDebugAndroidTest
    adb -s <serial> install -r source/build/outputs/apk/androidTest/debug/source-debug-androidTest.apk

Then run `LiveSourcesTest` and read `adb logcat -s SOURCES`. Sources that fail it are switched off
by default in `BuiltinSourceManager` and can be turned on in Settings.
