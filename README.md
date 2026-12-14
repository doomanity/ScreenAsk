# ScreenAsk
Floating button that screenshots the display, sends it to the Claude API and shows the answer.

## Build
Android Studio: open this folder, let it sync, Run.
Command line (JDK 17, Android SDK platform 35, Gradle 8.9): `gradle :app:assembleDebug`
GitHub: push this folder to a repository, open Actions > build-apk, download the artifact.

APK: app/build/outputs/apk/debug/app-debug.apk

## Use
Open the app, paste the API key, tap Start overlay, grant both permissions.
Tap the bubble to ask; drag to move; Stop in the panel or notification to quit.
Apps that block screenshots (FLAG_SECURE) are captured as black.
