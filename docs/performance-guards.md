# Performance guards

Checks that keep the fixes from the 2026 performance and logic audit from
coming back. Each one runs without a device unless noted otherwise.

## In place

| Guard | Where | What it catches |
|---|---|---|
| StrictMode, debug builds only | `core/strict/DebugStrictMode.kt`, installed first thing in `Application.onCreate` | Disk reads, disk writes, network and custom slow calls on the main thread, plus leaked closeables and cursors. Log only (`adb logcat -s StrictMode`). Release builds skip it because `BuildConfig.DEBUG` is false. |
| No `allowMainThreadQueries()` in app code | `test/.../guard/SourceGuardTest.kt` | Room's main-thread check stays on. The default category is now inserted from `RoomDatabase.Callback.onOpen` (`DefaultCategoryCallback`), on Room's own thread. |
| `runBlocking` ratchet | `test/.../guard/SourceGuardTest.kt` | Each file's existing `runBlocking` count is frozen. Adding one fails the test. When you remove one, lower the number in the test. |
| Analysis pipeline invariants | `test/.../analysis/stages/AnalysisPipelineInvariantTest.kt` | Runs chapter detection and embedding on a fixture book against in-memory Room (Robolectric). Checks one embedding per chunk, no zero vectors, chunks in book order, and that re-analysis replaces rows instead of adding to them. |

All three tests run with `./gradlew testFdroidDebugUnitTest testFullDebugUnitTest`.

## Not done yet: Macrobenchmark and Baseline Profile

The audit also asks for a `:macrobenchmark` module plus a Baseline Profile. It
is not scaffolded yet, for these reasons:

- Generating a Baseline Profile (`BaselineProfileRule`) and running a
  Macrobenchmark (`MacrobenchmarkRule`) both need a connected device or a Gradle
  Managed Device. This build host and CI have neither, so an empty scaffold could
  compile but never produce a profile or a number.
- The app has two flavors (`full`, `fdroid`), a custom `release-debug` build
  type, and native code. A `com.android.test` module must mirror these with
  `matchingFallbacks`/`missingDimensionStrategy`, and it would put the
  `androidx.baselineprofile` plugin into every build. That cost isn't worth
  paying until something actually runs the module.

When a device or an emulator-capable CI runner exists:

1. Add `:macrobenchmark` (`com.android.test`, `targetProjectPath = ":app"`,
   `missingDimensionStrategy("version", "fdroid")`) with a `benchmark` build type
   that `initWith(release)`, is signed with the debug key, and uses
   `matchingFallbacks += "release"`.
2. Add `androidx.baselineprofile` to `:app` and `:macrobenchmark`, and add
   `androidx.profileinstaller` to `:app`.
3. Journeys: cold start to the Library list; open a book, scroll 20 pages; turn
   10 pages in paginated mode; open Book info, then the cover picker.
4. Run `./gradlew :app:generateFdroidReleaseBaselineProfile` on the device and
   commit `app/src/fdroidRelease/generated/baselineProfiles/baseline-prof.txt`.

Until then, measure cold start by hand with
`adb shell am start -W -n com.skald.debug/com.skald.presentation.main.MainActivity`
(`TotalTime`), and watch StrictMode logs for main-thread I/O.
