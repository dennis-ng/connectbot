# Technology Stack

**Analysis Date:** 2026-04-15

## Languages

**Primary:**
- Kotlin 2.3.20 - All new application code (`app/src/main/java/org/connectbot/**/*.kt`)
- Java 17 (source/target compatibility) - Legacy embedded libraries (`de/mud/`, `org/keyczar/`, `org/apache/`, `com/google/ase/`)

**Secondary:**
- C/C++ (NDK via CMake) - Native build configured via `app/CMakeLists.txt` with abiFilters: x86, x86_64, armeabi-v7a, arm64-v8a

## Runtime

**Environment:**
- Android (minSdk 24, targetSdk 35, compileSdk 36)
- JVM Target: JVM 17

**Package Manager:**
- Gradle with Kotlin DSL (`build.gradle.kts`, `settings.gradle.kts`)
- Version catalog: `gradle/libs.versions.toml`
- Lockfile: Gradle wrapper (`gradlew`/`gradlew.bat`) — no dependency lock file

## Frameworks

**Core:**
- Android SDK 36 - Platform
- Jetpack Compose BOM 2026.03.01 - Declarative UI (`app/src/main/java/org/connectbot/ui/**`)
- Jetpack Compose Material3 1.5.0-alpha17 - Design system
- Hilt 2.59.2 (Dagger) - Dependency injection (`app/src/main/java/org/connectbot/di/`)
- Room 2.8.4 - SQLite ORM/persistence (`app/src/main/java/org/connectbot/data/`)
- Kotlin Coroutines 1.10.2 - Async/concurrency

**UI Navigation:**
- Navigation Compose 2.9.7 - Screen routing (`app/src/main/java/org/connectbot/ui/navigation/`)
- Lifecycle ViewModel Compose 2.10.0 - ViewModel integration

**Testing:**
- JUnit 4.13.2 - Unit test runner
- Robolectric 4.16.1 - Android unit tests without emulator
- Mockito 5.23.0 + mockito-kotlin 6.3.0 - Mocking
- AssertJ 3.27.7 - Fluent assertions
- Espresso 3.7.0 - UI instrumentation tests
- Compose UI Test (JUnit4) - Compose UI testing
- Android Test Orchestrator 1.6.1 - Test isolation

**Build/Dev:**
- Android Gradle Plugin 9.1.1
- KSP 2.3.6 (Kotlin Symbol Processing) - Code generation for Room/Hilt
- Spotless 8.4.0 + ktlint 1.8.0 - Code formatting/linting
- ErrorProne 2.49.0 - Static analysis for Java
- App Versioning 1.5.0 (git-tag based) - Automatic version code/name from git tags
- EasyLauncher 6.4.1 - Debug build icon overlays
- Jacoco 0.8.10 + jacoco-android 0.2.1 - Code coverage
- Coveralls 2.12.2 - Coverage reporting
- Ben-Manes Versions 0.53.0 - Dependency update checking

## Key Dependencies

**Critical:**
- `org.connectbot:sshlib` 2.2.45 - Trilead SSH2 library (ConnectBot fork); handles all SSH protocol, port forwarding, key exchange. Used extensively in `app/src/main/java/org/connectbot/transport/SSH.kt`
- `org.connectbot:termlib` 0.0.29 - Terminal emulation library; drives the console screen rendering
- `org.conscrypt:conscrypt-android` 2.5.3 (oss flavor) - Open-source TLS provider replacing default Android TLS
- `com.google.android.gms:play-services-basement` 18.10.0 (google flavor) - Google Play Services TLS provider (ProviderInstaller)

**Infrastructure:**
- `com.jakewharton.timber:timber` 5.0.1 - Logging facade; initialized via `app/src/main/java/org/connectbot/logging/TimberInitializer.kt`
- `androidx.biometric:biometric-ktx` 1.4.0-alpha02 - Biometric authentication for SSH key protection
- `androidx.core:core-ktx` 1.18.0 - Android KTX extensions
- `androidx.appcompat:appcompat` 1.7.1 - Backwards compatibility
- `androidx.recyclerview:recyclerview` 1.4.0 - Legacy list views (some screens still use RecyclerView)
- `androidx.preference:preference` 1.2.1 - Settings screen
- `com.google.android.material:material` 1.13.0 - Material Design components (legacy Views)
- `androidx.media3:media3-common-ktx` 1.10.0 - Media utilities (used for sound/bell)

## Configuration

**Environment:**
- No `.env` files; configuration is stored in Android SharedPreferences at runtime
- Signing config loaded from Gradle properties: `keystoreFile`, `keystorePassword`, `keystoreAlias` (not committed)
- Build flavor controls TLS provider: `oss` (Conscrypt open source) vs `google` (Play Services)
- Build flavor controls downloadable fonts: `google` flavor enables `HAS_DOWNLOADABLE_FONTS = true`

**Build:**
- `app/build.gradle.kts` - App module build config
- `gradle/libs.versions.toml` - Central version catalog
- `gradle.properties` - JVM args, AndroidX flags, configuration cache enabled
- `app/CMakeLists.txt` - NDK native build
- `app/proguard.cfg`, `app/proguard-debug.cfg`, `app/proguard-tests.cfg` - ProGuard rules
- `app/lint.xml` - Lint rule overrides
- Jacoco: `jacocoVersion=0.8.10` in `gradle.properties`

## Product Flavors

Two flavors on the `license` dimension:
- **oss** - Uses open-source Conscrypt TLS; no Google Play Services dependency; no downloadable fonts. Produces `app-oss-release-unsigned.apk`
- **google** - Uses Google Play Services for TLS (ProviderInstaller); enables Google Fonts API for downloadable terminal fonts. Produces `app-google-release-unsigned.apk` and `app-google-release.aab`

## Platform Requirements

**Development:**
- JDK 17 (Zulu distribution used in CI)
- Android SDK with cmdline-tools
- NDK for native build

**Production:**
- Android 7.0+ (API 24)
- Deployed to GitHub Releases (unsigned APK/AAB) and then Google Play (google flavor)

---

*Stack analysis: 2026-04-15*
