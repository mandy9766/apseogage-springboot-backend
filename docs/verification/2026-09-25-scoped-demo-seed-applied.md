# Scoped demo seed repair — 2026-09-25

## Scope and diagnosis

User-authorized replacement of the test fixture for business 4 / store 3 (로컬카페 역삼점). Real-provider routing for other businesses is unchanged. Prior directly inserted observations did not have a successful provider collection chain or baseline source documents. A real-provider account-list request consequently returned no seed accounts.

## Implementation

- Explicit business allowlist routes bank verification/collection and held-card selection/collection to the pinned, hash-validated cafe directory. No fallback from a failed real provider.
- Gateway forwards validated synthetic source metadata; frontend uses it for subsequent verification/connection requests without reloading the account list.
- API and batch share the mounted fixture; successful collection captures its source documents.
- Financial batch memory default increased to 1 GiB after Docker recorded OOM / exit 137 under the previous 512 MiB limit during automatic analysis. Recovery used the normal expired-lease mechanism.

## Applied data

Private backup: `/home/ubuntu/backups/cafe-demo/store4-before-auto-20260925.json` (mode 0600). Old observations were excluded from new aggregation; old POS, held-card rows and replaced held-card sources were removed after rollback validation. Stored Twin and scenario history were retained.

Collected through application APIs:

- 2 bank accounts and 1 loan source
- 2 held cards
- 3,016 POS rows
- 216 settlement rows
- 2 bank baseline source documents

Fixture: cafe `2.2.20260925`, observation cutoff 2026-09-24. This shares a version label with a restaurant fixture; use the explicit cafe directory and manifest, never substitute the repository restaurant directory.

## Verification

- Financial targeted tests and architecture checks: 19 passed.
- Gateway targeted tests and architecture checks: 12 passed.
- Frontend: 142 files, 1,662 tests passed; TypeScript and Vite build passed.
- New Twin 6: automatic monthly/daily readiness true, saved store reserve 3,000,000 KRW.
- Simulation baseline HTTP 200: 12 monthly points and 30 daily points.
- Existing scenario `scn_01M3A4VVCPGCTG36BYDB4PG9HW`, version 9, was previewed without editing its cards: READY, 12 monthly points, Twin 6.
- Final job `job_01M3B07M1P2CWCFT2H9JD2BG13`: SUCCEEDED. Result `res_01M3B07MQERVWT7YVMP2B4PKMN`. Accepted 00:42:49.271 UTC; completed 00:42:49.957 UTC.
- Existing draft stays pinned to its original Twin; callers must select the latest analysis to use Twin 6. It was not silently rewritten.

## Deployment

Live compatible images and override are under `/home/ubuntu/demo-seed-release-20260925`; scoped seed and memory variables were saved to production `.env` after backup. Merge the repair branch before the next ordinary Jenkins deployment so its images and Compose retain the new routing. No credentials or complete environment files are committed.

Browser layout was not revalidated in this repair; API collection, baseline, preview and final-result paths were verified against the shared server.
