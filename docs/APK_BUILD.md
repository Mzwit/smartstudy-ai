# Building the APK

## Requirements
Android Studio Ladybug (2024.2) or newer (bundles JDK 17+). The first sync downloads Gradle 8.14.3, AGP 8.7.3, Kotlin 2.0.21 and libraries.

## Debug build
```bash
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

## Release build
1. Create a signing key once and keep it safe (losing it means you cannot update the app):
   ```bash
   keytool -genkeypair -v -keystore smartstudy-release.jks -alias smartstudy -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Create `keystore.properties` in the project root (it is git-ignored):
   ```
   storeFile=smartstudy-release.jks
   storePassword=...
   keyAlias=smartstudy
   keyPassword=...
   ```
3. Set the release `DEFAULT_API_URL` (and optionally `API_HOST` / `API_PIN`) in `app/build.gradle.kts`.
4. Build:
   ```bash
   ./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
   ./gradlew bundleRelease       # .aab for Google Play
   ```
R8 shrinking is on for release; keep rules are in `app/proguard-rules.pro`.

## First-compile notes
The Android sources were written without access to the Android SDK, so expect a few compile fixes on first sync (imports, small API signature differences). The pure-Kotlin engines under `domain/` already compile and pass 58 tests. If a library version is not found, update it in `gradle/libs.versions.toml`.

## Fonts (optional)
The designs use Space Grotesk (headings) and Inter (text), both under the SIL Open Font License. Put the `.ttf` files in `app/src/main/res/font/` and point `Heading` and `Body` in `ui/theme/Theme.kt` at them.
