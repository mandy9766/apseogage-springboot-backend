# TX-01~05 공개 거래 연결 Implementation Plan

> For agentic workers: use superpowers:subagent-driven-development; independent Financial/FE tasks have disjoint files. Parent implements Gateway and reviews integration. No commit or push.

**Goal:** S15P21A308-450 / FR-NORM-001·002·008·009·010·011 / FR-DATA-013의 실제 거래 조회·분류·규칙 흐름.
**Architecture:** Auth-scoped Gateway → Financial. Existing classification writes reused. FE only public APIs. No schema migration.
**Tech Stack:** Java21 Spring/JdbcClient/PostgreSQL, React TypeScript/Zod/React Query.
**Spec:** docs/specs/2026-09-17-transaction-public-integration-450.md (user approved recommended design).

## Global Constraints
- Preserve prototype99%, frozen architecture, REC candidates and unrelated worktrees.
- TX01 eventType/sourceType use stored enum values per approved Spec; category12 unchanged.
- Explicit nullable JSON keys, no internalPK, scopeToken confirmation, current transaction versus frozenTwin distinction.
- Read-only implementation artifacts stay uncommitted; Seed1.1.0 absence is integration acceptance blocker, not excuse to skip unit/integration fixture tests.

### Task 1: Financial TX01 and nullable contracts
Own backend/financial-service only. Read Spec, tx.md, existing TransactionClassificationController and tests.
Create transaction/presentation/TransactionListController.java, TransactionListResponse.java; transaction/application/TransactionListService.java; transaction/infrastructure/TransactionListReader.java (may use focused query helper).
Consumes validated InternalContext and query. Produces GET /internal/stores/{storeId}/transactions using same query keys and public response shape as TX01.
List fields exactly tx.md; eventType/sourceType now domain enums. page includes number,size,totalElements,totalPages,hasNext as PageResponse. nullable keys always included. summary full filter, not page. Same scope latestincludedtwinVersion only.
Date inclusiveKST defaulttoday-3months→today, max24months; stable effective timestamp andID sort. UNKNOWN category includes nulllegacy. review needsReview derived stored reviewStatus; CONFIRMED=user_confirmed. exposed memo must follow existing privacy helpers and preserve user memo where available. Use parameterizedSQL, no query-stringSQL interpolation.
Tests first (realPostgres support): boundaries/24months, scopedquery, entirefiltertotals vs page, excluded inclusion, classification filters, rawLOAN/SCENARIO types, null sourceId/twinVersion keys, last included ownTwin only. Example assertion:
```java
assertThat(body.path("content").get(0).has("twinVersion")).isTrue();
assertThat(body.path("content").get(0).get("twinVersion").isNull()).isTrue();
```
- [x] Add failing endpoint/read tests; runRED.
- [x] Implement query/controller; annotate nullable existingTX02/03/05 record/nestedrecord fields withoutglobalconfigchanges.
- [x] Run focusedlist+classification regressionGREEN; report exactcommands/counts to parent. Do not runGradle concurrentlywithparent: ownbackend testslot until explicitrelease.

### Task 2: Gateway public TX01~05
Parent owns gateway/docs. New transaction package controller/client/typedresponses; add contract errorcodes, OpenAPI nullablecustomizerifneeded. ReuseGatewayUserContext, InternalRestSupport transport.
Public prefix /api/v1/businesses/{businessId}/stores/{storeId}; internal /internal/stores/{numericStoreId}. TX05 verify returnednumericstoreequal authenticatedscope thenreplacepublicID.
Allowlistresponsefields/types, explicitnull, requestfieldvalidation, limitedquery/page; no passthroughPKs/errors. Strict200 only, redirects/errors503, approved404/409codes+requestId. PublicID prefixes cfe_/rule_. No password/tokenrawerror.
- [x] RealHTTPfakeFinancial+MockMvc RED tests forrouting/scope/redaction/errors/null.
- [x] ImplementandGREEN; coordinateGradlelockafterTask1.
- [x] DocumentinternalTX01 path and publiccontract/schema; generateOpenAPIandFEtypes.

### Task 3: FE real transaction review
Own frontend/src features/transaction-review new files, relevant onBoarding/PrototypeV7App integration, tests and dedicatedCSS. Do not edit generatedschema.d.ts (parent).
Readoriginalprototype and currentRecurringReview/ClassifyModal. PublicfiveAPIs pertx.md+approvedrawevent/sourceenum. SharedapiClient Zoddecode, loginuser/business/storequeryscope, abortoldrequests andclear staleUI.
KeepRECroute intact. Introduceexplicittransactionreviewentry fromexistingTwinreview links usingoriginaltransactionlist/modalcomposition; do not turnrp_ into cfe_. BAREtwin-review may retainREC withexplicittransactions navigation; nofrozenmonth-detail edits.
THIS_ONLY submit, SAME_MERCHANT fetchscopeandshowaffected/sample beforeconfirm; useactualappliedScope. UIcategory12 (humanlabels), directtextasmemo notnewcategory. exclusionreasonmandatory. Ruleslist+revertwithfalse-disabledreason andskippedcount. Noartificialsuccess. HTTPuncertainreadback must notclaimbulkcompletefromonebase row. 409renewscope andrequestuserconfirmation. Afterwrite invalidate scopedlist/rules; sayanalysisneedsrefresh, notdone.
- [x] Adapter/UI RED tests forscope→patch→refresh, 409, networkuncertainty, scopechange, rulesfalse/null, RECnotchanged.
- [x] Implement usingexistingstyleposition99%; noKPInewdesign.
- [x] Focusedtests thenfullFE/tsc/lint/build; report counts. Use existingnode_modulesjunction if needed, no dependencyversionschanged.

### Task 4: Review and runtime evidence
Parent reviewsFinancial+FE separatelyandwholechange, sendsconcretefixes. Run finaldiffcheck, selectedbackend andFEchecks, explicitnullable/OpenAPIschema checks. ReadSeed1.1.0 remoteavailability; do not synthesizeitasreal. RunisolatedactualAuth/Gateway/FinancialHTTP ifavailable; no sharedcontainers mutated. Verifyclassification→newTwin exclusions onlywhenapprovedruntimefixturepermits, otherwisedocumentexactremainingcriterion.
- [x] Review/projectiontypes andprivacy.
- [x] LocalHTTP/browser andhistoryafterwrite; distinguishesfixturesfromSeed1.1acceptance.
- [x] UpdateCURRENT_STATE/API/Spec/verification withobservedresults; no externalwrites.


2026-09-17 실행 결과: Financial79 / Gateway21+OpenAPI1 / FE68파일803건, 최종집중53건 통과. 실제HTTP70 assertions 및 브라우저2건 일괄저장→되돌리기 통과. 격리합성fixture이며 Seed1.1.0/새Twin분석반영 인수는 미완료. 커밋·푸시 없음. 상세 docs/verification/2026-09-17-transaction-public-integration-450.md 참조.

2026-09-17 후속: Seed1.1.0 부재를 최신 원격에서 재확인했다. 사용자 승인에 따라 미완료를 명시하고 발행한다. Financial80 / FE803 재검증 및 새 Twin Snapshot·진단·부분 기본 예상 반영/이력 보존을 확인했다. 공개 비동기 E2E·Engine/AI 소비는 남는다.
