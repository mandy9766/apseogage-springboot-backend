# Educational finance test-data provisioning

## Deterministic POS import fixture

`pos-fixture.mjs` is an offline software test-data generator; it never calls the provider, imports a file,
or writes the service DB. Its default prints only a summary and upload provenance:

```powershell
node scripts/test-finance/pos-fixture.mjs --as-of-date 2026-09-18 --version pos-v1 --seed 42
node --test scripts/test-finance/pos-fixture.test.mjs
```

Only an explicit `--output-dir <chosen-directory>` creates `pos-fixture.csv` and
`pos-fixture.manifest.json` there; existing output files are not overwritten. Dates are Seoul calendar
dates with the preceding twelve complete months plus elapsed current-month dates, including closed
days, CARD/CASH channels, deterministic seeded variation and mild monthly seasonality. Amounts are
integer won and net equals gross minus cancellations/refunds. This is not a validated financial model.
The eight standard Korean POS columns omit merchant/store code and unsupported transaction IDs.
The selected authorized store binds the upload. Stable version/date/channel row IDs stay in the manifest.
The manifest records TEST_FIXTURE, version, seed, schema, date range, timezone and CSV SHA-256.
The printed provenance manifestHash is SHA-256 of the exact UTF-8 manifest file including its final newline.
Use that JSON as the optional IMP-01 multipart `provenance` field, then the normal explicit import flow.
Uploading fixtures without this field declares USER_FILE and loses the intended label; always supply it.
The tool never claims educational provider transactions are real bank transactions or backdates them.

Developer-only CLI. It does not update the service database or issue through the normal UI. The default command makes no provider request and needs no secrets:

```powershell
node scripts/test-finance/provision.mjs --business-id biz_<26-character-ULID> --run-id local-test-1
```

Inspect reads only the exact business member and existing account/card products and merchants. It does not create a missing member. Even when the member does not exist, it lists the public catalogs so existing product and merchant IDs can be selected before apply. Catalog requests omit `userKey`. Set `SSAFY_FINANCE_API_KEY` in the process environment; do not paste it into a command, log, journal or repository. `E4004` from member search indicates an invalid provider API key and must be resolved before applying.

```powershell
node scripts/test-finance/provision.mjs --business-id biz_<26-character-ULID> --run-id local-test-1 --inspect
```

After reviewing the existing IDs and account/card terms, set a **separate** `SSAFY_FINANCE_JOURNAL_HMAC_KEY` environment value and invoke `--apply` with explicit selections:

```powershell
node scripts/test-finance/provision.mjs --business-id biz_<26-character-ULID> --run-id local-test-1 --apply --confirm-business-id biz_<26-character-ULID> --journal ./private-finance-run.json --account-product <existing-id> --card-product <existing-id> --merchant-id <existing-id> --withdrawal-day 2 --limit-amount 100000
```

For supervised provider validation, append `--through accounts` to stop after the two accounts, deposits, withdrawal and account transaction read-back. Resume the same command and journal with `--through card` to issue and verify the card but create no purchases. Finally use `--through purchases` (or omit `--through`) only after the purchase and transaction-list paths have been separately verified. `--through` is an advancement limit, not part of the immutable journal selection, so later runs can advance without repeating completed writes.

An ordinary pending purchase never retries. Only when an operator has separately authorized exactly one retry of the first ₩12,000 purchase, use the same confirmed apply command and journal with `--retry-pending-purchase1-once`. This special path requires `purchase1` as the sole pending stage, no `purchase2`, a matching card fingerprint, and an authenticated zero-transaction ledger read-back (`REC {}` or an empty transaction list). It saves a signed one-use recovery marker, including the original pending record, **before** retrying. If that attempt fails or its response is lost, the marker blocks another attempt. A successful retry stops after verifying purchase1; it does not create purchase2. Do not use this flag to recover any other pending stage or without explicit transaction-specific authorization.

Keep the journal outside Git, access-restricted, and retain the HMAC key for resumption. The journal contains stage names, actual provider transaction IDs, amounts, product selections and keyed fingerprints, but not raw account/card numbers, CVC, userKey, or either environment key. Two new accounts are opened, credited ₩1,000,000 each; ₩10,000 is withdrawn from the first. One card linked to the first is issued and charged ₩12,000 and ₩18,000 at the selected existing merchant. No product or merchant is created and no preexisting account is mutated. Weekly card billing may automatically debit the selected account on its selected withdrawal weekday; inspect the terms before apply. Provider transactions are current; the CLI never backdates or fabricates a year of history.

Every write first records a pending stage. Account/card creation is completed only after the returned identifier is found exactly once in a newly refreshed inventory and was absent before creation. An uncertain result remains pending and will **not** be retried automatically. `PENDING_RECONCILIATION` requires manual provider inventory/transaction reconciliation and explicit human review; do not edit the journal or blindly rerun with a new ID. Successful same-run reexecution matches exact inventory fingerprints and skips completed writes. The signed journal records the Seoul start date; account/card read-back queries from that date through the current Seoul date, including a cross-midnight replay. Different run IDs are not globally deduplicated and can create duplicate dedicated resources. An altered journal, lost HMAC key, ambiguous inventory match, or active lock blocks execution. The CLI does not automatically recover orphaned `.lock` files after a crash; inspect the process and journal before any manual recovery.

The provider host is fixed to `https://finopenapi.ssafy.io/ssafy/api/v1/`; requests have a timeout and reject redirects. Tests inject a transport double; the CLI has no host override. Run `node --test scripts/test-finance/provision.test.mjs` locally. Live provider execution requires a separately verified API key, explicit business confirmation, and operator supervision.

Provider HTTP failures are printed only as `UPSTREAM_HTTP_<status>[_<responseCode>]`, where the optional response code must be `E`, `H`, or `Q` plus four digits. Neither upstream messages nor payload fields are printed. A normal H0000 card transaction-list response with `REC {}` means zero history for the guarded retry check; it does not authorize fabricating a transaction.

The CREDIT_CARD_09 workbook request example encodes `merchantId` and `paymentBalance` as JSON strings even though its field table says Long. The CLI now sends strings for both fields (including its one-use retry path). This is an offline schema correction, not proof that a provider purchase will succeed. The live retry has already been consumed and must not be repeated through this journal.

Read-only route probes verified `/edu/creditCard/inquireSignUpCreditCardList`; the workbook's `/edu/inquireSignUpCreditCardList` returned 404. The workbook's unprefixed card transaction-list route also returned 404, but the prefixed transaction-list and purchase routes have not yet been authenticated-contract verified. The CLI uses the inferred `/edu/creditCard/` grouping for those routes; do not advance through purchases until they are checked under operator supervision.
