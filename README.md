# Kousmouli Launcher

A native home screen made of hexagons. Kotlin and Jetpack Compose, Android 8 or newer.

## Install on a phone

1. Get the newest APK from the [releases](https://github.com/Froggurto/KousmouliLauncher/releases) onto the phone and open it. Every merge to `main` makes one. The one "with-navigation" adds Kousmouli's own back, home and recents; Play Protect may refuse it when it comes from a browser.
2. If Android asks, allow installs from the app you opened it with, then tap Install.
3. Open Kousmouli, then tap the logo (top left) > Settings and switch on "Use as my home screen".

To go back, open the phone's Settings, search for "default home app" and pick the old one.

It installs over WorkspaceHub, its old name, and keeps everything you set up.

## Build

Every push is built and tested on GitHub. The APK is under Actions, and a short report with pictures of the screens that changed is on the branch `ci-reports`.

Open the folder in Android Studio, or with the Android SDK installed run:

    gradle :app:assembleRelease        # app file in app/build/outputs/apk/release
    gradle :app:testDebugUnitTest -Proborazzi.test.record=true   # tests, and pictures in app/build/outputs/roborazzi

It was built with Gradle 8.14 and JDK 21.

`app/signing/personal-test.jks` is a throwaway signing key, kept here so each build installs over the
last one. Make a private key before publishing the app anywhere.

## Credits

Most icons in the library come from [Tabler Icons](https://tabler.io/icons) (MIT). The built-in fonts come from
Google Fonts under the SIL Open Font License. Their licenses are in `app/src/main/assets/licenses`.
