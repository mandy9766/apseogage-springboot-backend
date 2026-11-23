# Demo seed connection diagnosis

Read-only production inspection on 2026-09-25, scoped to business 4 / store 3.

## Confirmed mismatch

- Financial API environment: ADAPTER_FINANCIAL=real, ADAPTER_POS=mock, ADAPTER_SETTLEMENT=mock, SEED_VERSION=1.1.0.
- The bank connection frontend uses SSAFY_FINANCE/REAL unless an isolated build explicitly opts into VITE_BANK_SEED_VERSION.
- Existing demo sources 24–29 use MOCK / 2.1.20260923 and are all DISCONNECTED (two bank accounts, POS, loan, two held cards).
- Both stored financial accounts are VERIFIED. There are 4,184 cash flow observations spanning 2024-09-01 through 2026-09-22, including POS observations. This count is not solely bank transactions.
- baseline_source_document contains zero rows for the target store.

Consequently, historical observations exist, but they are not selectable provider accounts in the currently configured real provider. The seed was applied directly rather than through a successful collection chain. Changing connection_status or simulationReady alone cannot fix the missing provenance and calculation inputs.

## Initial preparation (before authorized rollout)

Generated and verified the automatic-baseline fixture for analysis date 2026-09-25 under build/cafe-auto-repair-20260925 (11 files, observations through 2026-09-24). No production data, provider settings, account identities or connection statuses were modified.

The next implementation decision is whether to route only the explicit demo business to this fixture or deploy a separate demo environment. Do not switch the shared real adapter globally. The complete repair must include bank/card collection, POS and settlement import, source evidence capture, a fresh Twin and a successful 12-month automatic baseline, followed by preview/result verification. Preserve existing saved-version history and back up any explicitly replaced demo observations.

## Authorized rollout update

The user approved routing only business 4 / store 3 to the cafe fixture. Bank accounts (2), held cards (2), loan (1), POS (3,016 rows) and settlements (216 rows) were collected through normal application APIs. Previous demo records were backed up and replaced without altering other businesses. Two baseline source documents were captured by successful bank collection.

A subsequent automatic-baseline build hit the financial batch container memory limit: Docker recorded OOM and exit 137 at 2026-09-25 00:31 UTC. The batch limit was raised from 512 MiB to 1 GiB; job recovery remains fenced by its normal lease. Final calculation verification is recorded separately.
