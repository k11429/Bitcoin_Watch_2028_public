---
title: BTC Watch 2028
type: overview
status: active
owner: project
tags: [bitcoin, documentation]
related: [regime, indicator-dynamics]
updated: 2026-12-21
---

# BTC Watch 2028 by KIMHJ

**English** · [한국어](README_KO.md) · [Documentation](docs/README.md) · [Apache 2.0](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

BTC Watch 2028 uses public market data to monitor Bitcoin. You can inspect the evidence behind a change in market conditions, compare BTC with assets on your watchlist, and revisit what the system reported at a particular time.

The dashboard uses **Vue 3 and TypeScript**. The API runs on **Spring Boot 4 and Java 21**, with **PostgreSQL** for persistent storage. Most of the detailed guides are in Korean.

## What you can explore

- **Market conditions.** The composite *Regime* assessment summarizes the market environment. Open a [trend explanation (IR-04)](docs/30-features/market-analysis/trend-explanation-v21.md) to see which direction the evidence favors, how large the move was, and whether enough data was available. The 10-bar rate of change and slope relative to average true range (ATR) provide context. They add no risk points and do not estimate the probability of success.
- **Watchlists and research signals.** [Search and compare markets](docs/60-ui/watchlist-and-signal.md) quoted in USDT on Binance or KRW on Upbit. Each account can track up to 10 symbols. The *Signal* research view analyzes BTC and altcoins using completed four-hour candles. Its experimental scores leave the composite Regime unchanged. They have not been validated as trading recommendations. The application does not place orders.
- **Historical assessments.** Every five minutes, the system [records the assessment as it stood (IR-06)](docs/30-features/market-analysis/analysis-publications.md), including the Regime, changes, warnings, and supporting evidence. Looking up a past assessment returns the saved result, even if today's rules differ. This history is separate from personal read receipts and notifications and does not capture every live response.
- **Changes since your last visit.** [In-app updates (IR-07)](docs/30-features/market-analysis/market-updates.md) summarize what changed since you last checked.
- **Questions about a chart.** [Read-only AI explanations (12A)](docs/30-features/ai-explanation-chat.md) use a fixed snapshot of the technical indicators, trend, Regime, or Signal visible when you ask. Each question requires consent. The OpenAI key stays in private server configuration. The assistant cannot recalculate scores or place orders. Persistent conversations, personal portfolio tools, and backtesting are planned for later.

## Data quality and recovery

| Situation | What the system does |
| --- | --- |
| The server missed observations during downtime | [Automatic backfill](docs/30-features/market-analysis/history-recovery.md) recovers available indicator history. Data outside the provider's retention window and past market structure snapshots cannot be reconstructed. |
| An indicator changes direction | [Experimental rules](docs/30-features/market-analysis/indicator-path-v01.md) describe strength, persistence, and reversals in market environment and derivatives data. Meeting a threshold does not confirm a trend or establish trading performance. |
| A price crosses a zone or funding reaches an extreme | [Zone events and funding alerts](docs/30-features/market-analysis/risk-corrections-v11.md) track boundary crossings and independent funding warnings. When the funding interval is uncertain, the system withholds rate normalization and funding trend analysis while retaining valid price and open interest (OI) observations. These changes were applied with PostgreSQL schema migration V7. |

## Run locally

Start with the [local development guide](docs/70-operations/local-development.md) for setup, configuration, and build steps. Use PostgreSQL for development. The in-memory H2 profile is for disposable checks.

On a Windows PC with the database running and the application configured and built, run these commands from the repository root as needed.

| PowerShell command | Purpose |
| --- | --- |
| `.\start-app.cmd` | Start the frontend and backend on this PC. |
| `.\app-status.cmd` | Check their status. |
| `.\stop-app.cmd` | Stop both application processes and leave PostgreSQL running. |

[Open the dashboard](http://127.0.0.1:5173/) · [Check backend health](http://localhost:8080/actuator/health) · [Windows startup and shutdown guide](docs/70-operations/app-lifecycle.md)

## Implementation and roadmap

The baseline work for stages 1–8 includes the composite Regime, stored observations, and an initial explanation of changes in market conditions and derivatives. The watchlist and Signal research screens were built ahead of the main sequence. The plan is to accumulate history, refine and validate change analysis, strengthen the Regime assessment, and then develop Signal further.

See [current implementation status](docs/00-overview/current-status.md) for development server deployments, test results, and remaining checks. The [implementation plan](docs/00-overview/implementation-plan.md) describes the work by stage.

## Documentation

| Topic | Guides |
| --- | --- |
| Analysis | [Calculation rules](docs/30-features/market-analysis/index.md) · [Indicator history and change analysis](docs/30-features/market-analysis/indicator-dynamics.md) |
| Data and APIs | [Data collection and checks](docs/70-operations/data-collection.md) · [API index](docs/40-api/index.md) · [Database schema](docs/50-data/database-schema.md) |
| Design | [Requirements](docs/10-requirements/index.md) · [Architecture decisions](docs/80-decisions/index.md) |
| Troubleshooting | [Browser streaming and origin mismatches](docs/90-troubleshooting/browser-stream-origin.md) |
| Future work | [Whale movements, news, social media, and meme trends](docs/30-features/market-analysis/market-intelligence-backlog.md) |
| Earlier documentation | [Archive](docs/95-archive/index.md) · The `doc/` directory preserves pointers for older links. |

## Repository layout

```text
backend/      API, data collection, analysis, and database migrations
frontend/     Dashboard, charts, and explanation dialogs
docs/         Guides, implementation plans, and architecture decisions
doc/          Pointers from older documentation paths
scripts/      Local server management and documentation checks
compose.yaml  Local PostgreSQL service
```

Run `node scripts/check-docs.mjs` from the repository root to check documentation metadata and local links.

## License

Copyright © 2026 k11429 and the BTC Watch 2028 contributors.

The [Apache License 2.0](LICENSE) covers the original source code of BTC Watch 2028. You may use, modify, and distribute it, including commercially, subject to the license terms. When redistributing, include the license, retain applicable notices, and clearly mark modified files.

Market data, hosted APIs, and third-party software remain subject to their providers' terms and licenses. The project license grants no rights to redistribute third-party data.

## Third-party software

See [Third-party notices](THIRD_PARTY_NOTICES.md) for dependency versions, license texts, and attribution for the Noto Sans KR webfont and Maven Wrapper. Each notice applies to the component it names.
