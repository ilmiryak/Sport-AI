# SPORT MASTER AI

Android application for sports-event analysis. The initial scope is football, tennis and ice hockey. Planned markets: match result (win/draw/loss where applicable), totals and handicaps.

## Current status

This repository currently contains an Android Jetpack Compose starter screen and a GitHub Actions workflow for building a debug APK. It does **not** yet contain the complete data-ingestion service, sports-data provider integrations, prediction/analysis agents, backend, authentication or automated scheduling. Those components must be implemented and tested before the app can be considered operational.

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

1. Stabilize the Android build and project structure.
2. Define domain models and local persistence for fixtures, teams/players, odds and analysis results.
3. Implement independent adapters for documented, legally accessible sports-data APIs; keep provider keys out of source control.
4. Add backend/API and scheduled data refresh with caching, rate-limit handling and source attribution.
5. Implement and evaluate analysis modules for football, tennis and hockey. Treat outputs as probabilities/estimates, not guaranteed outcomes.
6. Build screens for events, markets, analysis, source health and settings.
7. Add automated tests, security checks and reproducible APK releases.

## Data-source policy

Prefer free tiers and public APIs with clear terms of use. Free access, quotas and API availability can change; verify each provider's current documentation before integration. Do not scrape sites or bypass access controls. Never commit API keys, passwords or private credentials.

## Disclaimer

SPORT MASTER AI is an informational sports-analysis project. Predictions are uncertain and are not guarantees of results. The app should not encourage users to stake money they cannot afford to lose.
