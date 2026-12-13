# Repository Guidelines

## Project Structure & Module Organization

Ghostlink is a Kotlin Multiplatform messaging app. `apps/android` contains the Android app and platform integration; `apps/ios` contains the shared iOS entry point and Swift/Xcode app. Reusable domain, data, crypto, platform, UI, and testing code lives in `core/*`; product screens and their ViewModels live in `feature/*`. Kotlin source sets such as `commonMain`, `androidMain`, and `iosMain` separate shared and platform code; tests sit alongside them in `commonTest` and `jvmTest`. Compose resources are under `core/ui/src/commonMain/composeResources`.

The Cloudflare Worker is in `worker/src`, with Node tests in `worker/test`. Firestore rules are in `firestore.rules` and their tests in `firebase/test`. Maestro flows live in `.maestro`; documentation is in `docs`.

## Build, Test, and Development Commands

For builds delivered to the user or installed on their devices, use the primary Firebase project `ghostlink-7ffc8` by default, unless the user explicitly requests another environment. On Android, use the `prod` flavor; on iOS, use a configuration that includes the primary `GoogleService-Info.plist` (normally `Release`). Verify the Firebase project ID in the built artifact before delivery or installation. Do not silently substitute the `dev` or `demo` backend. Tests and emulator builds may use their appropriate isolated configuration.

For builds delivered to the user or installed on their devices, default to the smaller, non-debuggable release build on both platforms: Android `prodRelease` and iOS `Release`. Build or install a debug version only when the user explicitly requests one. Verify the resulting build configuration before delivery or installation. Test and emulator builds may still use debug configurations when appropriate.

When using emulators or simulators, keep their windows visible so the user can see what is happening. Do not run them headless or hide their windows unless the user explicitly requests it.

- `./gradlew :apps:android:assembleDemoDebug` builds the Android demo without Firebase credentials.
- `./gradlew testDemoDebugUnitTest jvmTest` runs Android unit tests and shared JVM tests.
- `./gradlew spotlessCheck detekt` checks formatting and static analysis; use `spotlessApply` to format.
- `cd worker && npm test` runs Worker tests. Use `npm run dev` for the local Worker.
- `cd firebase && npm ci && npm test` runs Firestore rules tests against the emulator (Node 20+ and Java 21).
- `cd apps/ios/iosApp && xcodegen generate && open Ghostlink.xcodeproj` generates and opens the iOS project.
- `maestro test .maestro` runs device flows when a configured emulator or simulator is available. These jobs are currently disabled in GitHub Actions.

## Coding Style & Testing

Follow `.editorconfig`: UTF-8, LF, four spaces generally, and two spaces in YAML and JSON. Kotlin uses the official ktlint style, a 140-character line limit, and capitalized Compose function names. Keep platform-specific implementations in their corresponding source sets. Name Kotlin tests `*Test.kt` and Node tests `*.test.js`; use existing `kotlin.test`, coroutine test utilities, and Node's test runner. Add focused tests for behavior changes and Firestore rules. Kover reports coverage with `./gradlew :apps:android:koverHtmlReportCi`.

## Commits, Pull Requests & Configuration

Use Conventional Commit titles such as `feat(chat): add attachment picker` or `fix: handle reconnect`. Follow `.github/pull_request_template.md`: describe the change, link the issue when applicable, list checks and manual devices, and update documentation and rules tests when relevant. Include screenshots for visible UI changes.

Firebase configuration files and credentials are local secrets; do not commit them. The demo flavor works without Firebase configuration. The iOS project is generated from `apps/ios/iosApp/project.yml`, not maintained as a checked-in Xcode project.
