# SPORT MASTER AI

Android application for sports-event analysis. The initial scope is football, tennis and ice hockey. Planned markets: match result (win/draw/loss where applicable), totals and handicaps.

## Current status

The Android app now has a Jetpack Compose dashboard with Events, Analytics and Sources sections. It requests scoreboard data from public ESPN site endpoints for:
- Football: English Premier League, La Liga, Bundesliga, Serie A, Ligue 1 and UEFA Champions League.
- Tennis: ATP and WTA.
- Ice hockey: NHL.

The app shows event names, participants, available scores/status, source and update time. Responses are cached in memory for 60 seconds. Network failures and unavailable competitions are surfaced instead of being replaced with sample data.

**Important limitations:** ESPN's site endpoints are public but undocumented and are not a guaranteed or officially supported developer API. Availability, coverage and response formats can change. Coverage is not complete for every tournament. The app does not yet have a historical statistics database, odds feed, prediction engine, backend, authentication or automated server-side scheduler. The current build is an early prototype, not a finished betting-analysis product.

## Android project

- Language: Kotlin
- UI: Jetpack Compose + Material 3
- Minimum Android version: API 24 (Android 7.0)
- Compile/target SDK: 34
- Java target: 17

## Build a debug APK

The GitHub Actions workflow `.github/workflows/android-build.yml` builds the debug APK on pushes to `main` and can also be started manually from the Actions tab.

Expected artifact path: `app/build/outputs/apk/debug/app-debug.apk`.

To build locally with Gradle 8.7 and JDK 17:

```bash
gradle assembleDebug
```

The project enables AndroidX in the root `gradle.properties` file.

## Planned implementation stages

1. Stabilize the build and add automated tests for data parsing and network failure handling.
2. Define domain models and local persistence for fixtures, teams/players, odds and analysis results.
3. Evaluate independent, documented sports-data providers with clear redistribution and commercial-use terms. Keep provider keys out of source control.
4. Add a backend/API only where required, with scheduled refresh, caching, rate-limit handling and source health monitoring.
5. Build historical datasets and implement measurable analysis modules for football, tennis and hockey. Validate predictions against held-out results; do not present untested estimates as reliable forecasts.
6. Add markets (match result, totals, handicaps), odds comparison and clear explanations of available data.
7. Add security checks, privacy controls, documentation and reproducible APK releases.

## Data-source policy

Prefer free tiers and public APIs with clear terms of use. Free access, quotas and API availability can change; verify each provider's current documentation before integration. Do not scrape sites or bypass access controls. Never commit API keys, passwords or private credentials. Treat undocumented endpoints as experimental and do not rely on them as the sole source of truth.

## Disclaimer

SPORT MASTER AI is an informational sports-analysis project. Predictions are uncertain and are not guarantees of results. The app should not encourage users to stake money they cannot afford to lose.
