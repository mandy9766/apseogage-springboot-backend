# Simulation layout and preview verification

## Changes

- Compact month labels and responsive schedule columns prevent the month picker and automatic scheduling option from overlapping. Narrow overview calendars scroll inside their own region.
- Explicit start months cannot overlap an existing execution period. Legacy overlapping drafts offer an explicit repair retaining the earliest start and duration.
- The placement timeline uses the available desktop width, with contained scrolling on smaller screens.
- The butterfly effect dialog is centered at its actual content width. Positive and negative effects retain separate sections; the apply action remains visible while scrolling.
- Preview requests use the saved draft's scenario and twin versions, independently of the current dashboard readiness flag. The backend remains authoritative. Missing baseline errors offer a data-check action, without reclassifying transactions or starting a Twin rebuild.

## Verification

- TypeScript build: passed.
- Vite production build: passed; existing large bundle warning remains.
- Full frontend suite: 142 files, 1,661 tests passed.
- git diff --check: passed.
- Browser layout checks at 1280px desktop and 390px mobile used a temporary isolated component harness. Synthetic preview values verified rendering only, not production calculation readiness. Temporary harness files were removed.

## Production limitation confirmed read-only

The deployed containers were on f438a5b5 during inspection. These changes have not been deployed.

For the affected demo store (business 4, store 3), analysis version 3 (Twin ID 36) has schema version 3, but estimatedBaseline readiness is false for both monthly and daily calculation. Reasons include unverified bank/card/settlement evidence, missing settlement terms, insufficient revenue/cost evidence, and missing supporting documents/calendar rules.

The live empty graph therefore has an underlying data readiness problem as well as the frontend gate/layout problems. This change does not populate source data, fabricate evidence, or force readiness. Actual production result calculation is not verified successful and still requires completing the supported source-ingestion/baseline preparation flow.
