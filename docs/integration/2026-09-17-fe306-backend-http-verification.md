# FE-013 / S15P21A308-306 backend verification — 2026-09-17

Branch: `feature/fe-scenario-execution-integration-S15P21A308-306` in `be257-review-fix`.
No commit, push, merge, shared database migration, provider call, or readiness override was performed.

## Automated checks

JDK 21.0.12.1, cached Gradle 8.14.4, offline dependencies, UTF-8 compilation init.
Latest relevant XML reports contain Gateway **51**, Simulation **60**, Financial **2** tests,
all with zero failures and zero skipped. The final Gateway/Simulation run plus both bootJars
completed successfully in 1m56s; Financial reference tests were unchanged and previously passed.
Auth/Financial/Simulation/Gateway bootJars were built for the HTTP check.

Coverage: SCN HTTP/ETag/projection; draft admission replay, scope and concurrent one-draft limit;
full Simulation Flyway including V26 on disposable PostgreSQL 17.11; existing draft read without
readiness; foreign-user CARD read/mutation rejection; exact Financial version metadata;
new SIM prerequisite failure creates no Job/Outbox; durable public replay before changed Store
policy and after SAVED status; same-key changed input and wrong requester denial;
canonical REEVALUATION shared only through exact persisted saved-plan business/store;
JOB service fallback, wrong-store denial, private fields and error text filtering; existing
IMPORT/TWIN Gateway regressions; canonical CARD01 actionType tests.

Command selections:

```text
:gateway-api:test --tests '*Scenario*Test' --tests '*SimulationJobRoutingTest'
  --tests '*DeliveryImportGatewayTest' --tests '*TwinGatewayTest'
:simulation-service:test --tests '*ScenarioDraft*Test' --tests '*RestDraftTwinClientTest'
  --tests '*InternalScenarioDraftControllerTest' --tests '*ScenarioSimulationExecutionTest'
  --tests '*SimulationJobIntakeTest' --tests '*InternalCardPresetControllerTest'
:financial-service:test --tests '*TwinVersionReferenceTest'
```

`git diff --check -- backend docs` passed. CRLF checkout notices are not test failures.

## Actual HTTP — final rebuilt runtime

At 2026-09-17 13:38:51 +09:00, real Auth → Gateway and Gateway → Financial/Simulation services
used task-only labeled PostgreSQL/Redis containers and localhost ports. The DB contained a
synthetic frozen Twin and two synthetic legacy DRAFT rows, one belonging to another user.
It did not contain fabricated transactions, successful simulation results or provider responses.

| Check | Observed |
| --- | --- |
| AUTH login | 200 |
| CARD01 with `hire-staff.actionType=EMPLOYEE_HIRING` | 200 |
| New draft, actual Financial readiness false | 409 `TWIN_NOT_READY` |
| Own DRAFT list | 200, exactly own row |
| Existing draft read despite readiness false | 200, public Twin version 1, ETag `"1"` |
| Foreign draft read and delete | 404 / 404 |
| Empty-card SIM01 | 422 `NO_ACTIVE_CARD`, no false acceptance |
| Discard / subsequent read | 204 / 404 |
| Unknown JOB through owner services | 404 |

Machine-readable final output and repeatable runtime scripts are in workspace
`.codex-tmp/fe306-public-integration/http-results.json`, `runtime.ps1`, `restart.ps1`,
`verify-scn.ps1`. Runtime state is separate from the 437 verification environment.

## Limits

All touched contracts remain REVIEW. Full real-data Simulation success requires the ongoing448
Financial baseline/readiness implementation; no code substitutes fixture values for that gate.
Public execution currently supports horizon12 and all cards. Nonempty includeCardIds is rejected
because the existing worker does not implement subsets. JOB02 restore-list is not added.
Worker's existing `reserveSource=BUSINESS_SETTING` wording still covers the captured store policy
amount; a separate STORE_SETTING enum was not invented. Numerical reserve comes from exact
Auth StoreView override/inheritance, and accepted requests retain their recorded value on replay.

Deployment ordering prerequisite: integrate/apply448 Simulation V25 before306 V26 and311 V27.
The default Flyway configuration does not apply a later-arriving V25 automatically after V26.
These isolated tests do not replace V25 integration checks. No shared DB outOfOrder/repair/history
mutation was performed or authorized by this verification.

Final review regression: actual JOB03 retry creation is tested against SIM01 public replay.
Retry rows have their own `simulation_job.idempotency_key` without an intake key mapping; the public
matcher reads the canonical mapping first, then the job-row key, and rejects non-null retryOfJobId.
The final Simulation-focused **60 tests passed** and bootJar built in57s. Gateway51/Financial2 remain
unchanged and passed. Total relevant automated checks: **113**, zero failures/skips.

A browser CARD02 timeout during verification was traced to rebuilding a jar while the JVM was using
that same archive: task-only Simulation stderr showed `ClassNotFoundException` for Logback
ThrowableProxy, and a non-mutating invalid-body HTTP request also hung with no database blockers.
The task runtime was restarted from immutable versioned artifact copies; repository build outputs
are no longer runtime classpath files. This environment failure is distinct from application behavior.

## Browser CARD02 and database readback

After switching to immutable runtime artifacts, the integration owner verified the actual browser
flow on port5436: select 직원 채용, enter280만원, submit, then navigate to `#sim-when`.
Read-only SQL against the task-labeled disposable database independently confirmed:

```text
scenarioId: scn_01JAV8K3M2Q8XZPWY4RTBCDEFG
scenarioVersion: 2
actionType: EMPLOYEE_HIRING
effect.amount: 2800000
effect.unit: AMOUNT
```

The UI input therefore became a persisted CARD02 effect rather than a client-only draft. The next
placement view cannot derive actual months while the448 baseline/readiness prerequisite is false;
no baseline period or amounts were invented to advance that step. The temporary environment is
cleaned up separately after the browser screenshot is complete.

Final browser reload/resume proof: the integration owner observed the persisted 직원 채용 name,
monthly -280만원, `✓ 담음`, and enabled `1장으로 시작`. Clicking it reached `#sim-when` while
real baseline unavailability remained explicit. Independent final SQL readback found latest
scenarioVersion **3**, exactly **1 current card**, and exactly **1 enabled card**. Resume did not
create a duplicate card. Owned runtime cleanup follows this completed browser verification.

Cleanup completed at2026-09-17 13:57 +09:00: verified four exact Java processes, Vite5436, and the two fe306-public labeled containers were removed. Post-cleanup checks found zero owned processes, runtime listeners, or task containers. Shared resources and evidence files were preserved.
