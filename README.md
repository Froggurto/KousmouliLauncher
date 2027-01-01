# Kousmouli Launcher

A native home screen made of hexagons. Kotlin and Jetpack Compose, Android 8 or newer.

## Install on a phone

1. Get [`Kousmouli-1.0.0.apk`](apk/Kousmouli-1.0.0.apk) onto the phone and open it.
2. If Android asks, allow installs from the app you opened it with, then tap Install.
3. Open Kousmouli, then tap the logo (top left) > Settings and switch on "Use as my home screen".

To go back, open the phone's Settings, search for "default home app" and pick the old one.

That file is version 1.0.0. Build 1.1.0 as below; it installs over 1.0.0 and keeps your setup.

It installs over WorkspaceHub, its old name, and keeps everything you set up.

## Build

Open the folder in Android Studio, or with the Android SDK installed run:

    gradle :app:assembleRelease        # app file in app/build/outputs/apk/release
    gradle :app:testDebugUnitTest -Proborazzi.test.record=true   # tests, and pictures in app/build/outputs/roborazzi

It was built with Gradle 8.14 and JDK 21.

`app/signing/personal-test.jks` is a throwaway signing key, kept here so each build installs over the
last one. Make a private key before publishing the app anywhere.

## Credits

Most icons in the library come from [Tabler Icons](https://tabler.io/icons) (MIT). The built-in fonts come from
Google Fonts under the SIL Open Font License. Their licenses are in `app/src/main/assets/licenses`.
