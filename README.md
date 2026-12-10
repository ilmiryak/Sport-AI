# SPORT MASTER AI

## Current status

The Android app has a Jetpack Compose dashboard with Events, Results, Analytics and Sources sections. It uses the deployed Cloudflare Worker as its primary normalized feed and ESPN as a fallback.

The production Worker collects:
- Football and NHL fixtures from SportAPI.ai.
- ATP/WTA matches from Live Tennis API.
- KHL fixtures from SportStatsAPI.
- BetBoom odds snapshots from API-Sport.ru when the provider returns a matching event and market.

The Worker refreshes feeds on a scheduled Cloudflare Cron trigger. Football and NHL are refreshed on the schedule; tennis requests alternate between live and upcoming to respect the provider quota; KHL is refreshed hourly; BetBoom odds refresh every two hours. Data is cached in Cloudflare KV. Provider credentials remain server-side.

The Android app stores events it has received in a local SQLite database. Refreshes merge new snapshots with saved records so a partial or regressed provider response does not erase previously known final scores, odds or tennis set scores. A previously completed result is not downgraded by a later scheduled/live snapshot. Its team-form screen reports descriptive results from up to 10 saved completed matches. BetBoom probabilities are bookmaker-implied values normalized to remove the proportional margin; they are not an independent model prediction. Stale or suspended odds may remain visible with a warning and must not be treated as a current offer.

A separate D1 database and read-only Excel-compatible export are configured. **Automatic D1 archive writing remains disabled.** The export includes only records already present in D1; it does not backfill history. Tennis archival is not enabled.

The project is still under development. The independent statistical estimate module is experimental and requires at least five earlier completed matches per team. The Android app includes a walk-forward backtest using only events already saved locally; it does not fetch a full historical archive, and results may be sparse or biased by provider coverage. The model still needs a larger independent evaluation and calibration before its outputs can be treated as reliable forecasts. Data-provider coverage and terms may change. The ESPN fallback uses public undocumented endpoints and is not guaranteed.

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
