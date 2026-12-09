# SPORT MASTER AI

Android application for sports-event analysis. The initial scope is football, tennis and ice hockey. Planned markets: match result (win/draw/loss where applicable), totals and handicaps.

## Current status

The Android app has a Jetpack Compose dashboard with Events, Analytics and Sources sections. It requests scoreboard data from public ESPN site endpoints for:
- Football: English Premier League, La Liga, Bundesliga, Serie A, Ligue 1 and UEFA Champions League.
- Tennis: ATP and WTA.
- Ice hockey: NHL.

The app shows event names, participants, available scores/status, source and update time. Responses are cached in memory for 60 seconds. Network failures and unavailable competitions are surfaced instead of being replaced with sample data.

A local SQLite database stores received events on the device and can display previously stored events when a network request fails. A first descriptive-statistics module calculates a team's wins, draws and losses from completed events with numeric scores. Unit tests cover completed-match filtering, home/away result interpretation and empty samples. GitHub Actions runs unit tests before building the debug APK.

**Important limitations:** ESPN's site endpoints are public but undocumented and are not a guaranteed or officially supported developer API. Availability, coverage and response formats can change. Coverage is not complete for every tournament. The current ESPN scoreboard feed is not a reliable historical archive: the local database only accumulates events that the app has actually received. Statistics therefore remain descriptive and may have a small or incomplete sample. The Cloudflare Worker backend scaffold and Android backend client are implemented, but the backend is not deployed or configured yet. There is no odds feed or validated prediction engine. The current build is an early prototype, not a finished betting-analysis product.

## Android project

- Language: Kotlin
- UI: Jetpack Compose + Material 3
- Local storage: SQLite
- Minimum Android version: API 24 (Android 7.0)
- Compile/target SDK: 34
- Java target: 17

## Optional backend connection

The Android app keeps ESPN as a fallback. To enable the Cloudflare backend in a build, pass its deployed base URL as a Gradle project property (no trailing slash):

```bash
gradle assembleDebug -PSPORTS_BACKEND_URL=https://YOUR-WORKER.workers.dev
```

The URL is not a secret. Provider API keys remain server-side as Cloudflare Worker secrets and must never be added to Android configuration.

## Build a debug APK

The GitHub Actions workflow `.github/workflows/android-build.yml` runs unit tests and builds the debug APK on pushes to `main`; it can also be started manually from the Actions tab.

Expected artifact path: `app/build/outputs/apk/debug/app-debug.apk`.

To build locally with Gradle 8.7 and JDK 17:

```bash
gradle testDebugUnitTest
gradle assembleDebug
```

The project enables AndroidX in the root `gradle.properties` file.

## Next implementation stages

1. Stabilize the build and expand automated tests for data parsing, database persistence and network failure handling.
2. Evaluate independent, documented sports-data providers with clear historical coverage and redistribution/commercial-use terms. Keep provider keys out of source control and Android client code.
3. Add a secure backend/API only where required, with scheduled refresh, caching, rate-limit handling and source health monitoring.
4. Build verified historical datasets for football, tennis and hockey. Record provenance and distinguish missing results from draws or zero scores.
5. Implement and backtest statistical models using time-separated historical samples. Report sample size and uncertainty; do not present untested estimates as reliable forecasts.
6. Add markets (match result, totals, handicaps), odds comparison and clear explanations of available data.
7. Add security checks, privacy controls, documentation and reproducible APK releases.

## Data-source policy

Prefer documented APIs with clear terms of use. Free access, quotas and API availability can change; verify each provider's current documentation before integration. Do not scrape sites or bypass access controls. Never commit API keys, passwords or private credentials. Treat undocumented endpoints as experimental and do not rely on them as the sole source of truth.

## Disclaimer

SPORT MASTER AI is an informational sports-analysis project. Predictions are uncertain and are not guarantees of results. The app should not encourage users to stake money they cannot afford to lose.

Preview redeploy trigger — 09.12.2026
