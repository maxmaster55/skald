# Contributing to Skald

1. Open an issue first for anything bigger than a small fix.
2. Branch from `master` and keep one change per pull request.
3. Before you push, run:
   ```sh
   ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
   ```
4. Add a unit test for every bug fix (`app/src/test`).
5. Do not add proprietary dependencies (Play services, Firebase, closed AARs) or
   prebuilt native binaries. Skald aims for F-Droid; see `docs/fdroid.md`.
6. Do not commit API keys. Source credentials belong in user settings (`SourceKeys`).

By contributing you agree that your work is licensed under the GPL-3.0 (`LICENSE`).
