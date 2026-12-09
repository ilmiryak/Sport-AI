# Data provider evaluation

Checked: 2026-12-08. Re-check provider terms and quotas before production release.

## Current decision

Keep ESPN as an experimental fallback. Add a backend before integrating API-key providers. Provider credentials must never be embedded in the Android APK or committed to this repository.

## SportAPI.ai — football and ice hockey

- The current service covers football, basketball and ice hockey; it does not list tennis.
- Free tier: 1,000 requests/day and 7,000 requests/month, one key.
- API keys must remain secret and must not be placed in client-side code.
- The provider permits use in the developer's own apps and products, but prohibits reselling or redistributing raw responses as a competing data feed/API.
- Data may be delayed, incomplete or incorrect; the provider gives no accuracy or availability warranty.
- Integration rule: backend-only access; normalize the fields needed by SPORT MASTER AI and do not expose the provider's raw feed.

Official pages:
- https://sportapi.ai/terms
- https://sportapi.ai/pricing
- https://sportapi.ai/docs

## Live Tennis API — tennis

- Covers ATP, WTA, Challenger and ITF, with coverage depth varying by tour.
- Free tier: 100 requests/day and 30 requests/minute; live and upcoming matches, current scores, players and fixtures.
- Completed-match history is not part of the normal free tier. The provider documents a limited allowance of 20 history calls per calendar month for evaluation.
- Basic is listed at USD 9.99/month and adds completed-match history and point-by-point records.
- Terms require credentials to be kept confidential and server-side.
- The terms permit use of API responses in the developer's own application but prohibit republishing raw responses as a competing data feed or bulk dataset. They also restrict caching/storage to what is reasonably necessary.
- Integration rule: backend-only access; normalize required fields and keep provider attribution/source metadata visible in the app.

Official pages:
- https://livetennisapi.com/terms
- https://livetennisapi.com/pricing
- https://docs.livetennisapi.com/reference.html

## Architecture implications

1. A shared backend must fetch provider data and cache it; Android clients must not independently spend provider quota on every refresh.
2. Backend responses must be SPORT MASTER AI's normalized event format, not a transparent raw-data proxy.
3. Keep ESPN as a fallback while provider health and coverage are measured.
4. Store source name, provider event ID, fetch timestamp and data freshness for each normalized event.
5. The free tennis tier is suitable for validating live/upcoming ingestion, not for building a deep historical dataset. Historical model training needs a separately approved history source or budget.
6. Do not calculate or display model probabilities until historical coverage, result correctness and time-separated backtests have been validated.

## Not yet integrated

No provider API keys have been created or configured. No credentials are stored in this repository. Provider integration remains pending a secure backend deployment and real response validation.
