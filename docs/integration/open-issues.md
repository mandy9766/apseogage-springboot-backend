# 외부 연동 미결정·차단 요인

> **2026-09-14 후속 · S15P21A308-240 / BE-009:** 날짜 없는 명세 저장·Import 완료의
> [사용자 승인 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md)을 작성했다.
> 별도 Financial 명세 행에 보관하고 Import 완료와 현금흐름 반영을 구분한다.
> multipart, nullable 기간, 저장/오류/중복 건수, 원자성·재시도·Financial Job 경로를 명시했다.
> 결정안 부재는 해소했고 V6·원본 저장·Financial Batch·Auth 내부 ID 매핑·공개 Gateway를 구현했다. 합성 파일의 실제 로컬 HTTP/Event/DB 통합을 확인했다. **실제 판매자 다운로드 파일 호환성·공유 환경 배포·팀 전체 READY는 남아 있다.** 프론트의 최신 검증은 CURRENT_STATE를 따른다.

> **2026-09-14 · S15P21A308-240 / BE-009 · FR-DATA-009:** 사용자가 쿠팡이츠를 대표 배달사로 지정했다.
> 이후 공식 이미지 구조를 가정 양식으로 채택해 구현하라고 명시했다. 입금일 없이 금액을
> 읽고 원본 행을 추적한다. 실제 다운로드 파일 호환 확인은 남지만 파서 구현의 선행 조건은
> 아니다. 플랫폼 정산과 은행 입금은 별도로 유지한다. [구현 기준](../specs/2026-09-14-coupang-settlement-import-be009.md).

> **2026-09-14 · S15P21A308-239 / BE-008 · FR-DATA-008:** 사용자가 카드 정산 파일 대신 POS·확인된 은행 정산 입금으로 가정을 추정하고 확인/수정/보류하는 흐름을 승인했다. OI-002의 카드 파일 부재는 기존 파일 어댑터의 제한으로 남지만 변경된 BE-008 내부 구현 착수를 막지 않는다. [Spec](../specs/2026-09-14-settlement-assumption-be008.md).
>
> 남은 통합 조건: POS/계좌 원장의 실제 적재와 정산 입금 분류 확인, AUTH-I01 공개 사업장·매장 ID → Financial 내부 숫자 ID 전달 계약, 신규 공개 Gateway 라우트·확인 UI, 승인 가정을 고정할 Twin 생성 소비자. AUTH-I01 자체는 이미 구현되어 있으며 `미작성`이라는 과거 기록과 구분한다. 파일을 확보하지 않았거나 근거가 부족하면 자동 추정값을 만들지 않는다. 내부 DB/HTTP 검증과 실제 POS·은행·브라우저 통합은 별개다.

> INF-001 · 기준일 2026-09-08
> 관련 문서 [capability-matrix.md](./capability-matrix.md) · [field-mapping.md](./field-mapping.md)

이 문서는 **아직 확정하지 못한 것**만 담는다. 확정된 것은 위 두 문서에 있다.
"모르는 것을 모른다고 적어 둔 목록" 이므로, 여기 있는 항목을 추측으로 메우고 구현을
시작하면 INF-001 이 실패한 것이다.

## 0. 명세 원문 취급

**SSAFY 금융망 API 명세 원문은 커밋하지 않으며 각자 로컬
`docs/integration/reference/` 에 배치한다.** 발급처 보안 정책상 비공개 문서이고
`.gitignore` 에 `docs/integration/reference/` 로 등록되어 있다.

- 산출물 문서에는 요청·응답 예시 JSON, 에러코드 전문, 원문 문단을 옮기지 않는다.
  매핑에 필요한 **필드명 수준**만 쓰고 근거는 `§2.4.12` 같은 섹션 참조로 남긴다.
- `git add .` / `git add docs/` 를 쓰지 않는다 — 무심코 스테이징되는 것을 막기 위해
  변경 파일을 명시해 커밋한다.
- 새로 합류하는 사람은 SSAFY 개발 센터에서 가이드를 받아 같은 경로에 두면 된다.
  파일 이름은 `ssafy-finance-api-spec.md` 로 맞춘다 (테스트·문서가 이 이름을 참조한다).

## 1. 차단 요인 (Blocking)

실제 파일 Mapping Profile에는 OI-002·OI-003의 샘플 확인이 필요하다. BE-008은 사용자가
별도 추정·확인 흐름을 승인했으므로 카드 파일 부재가 해당 내부 구현을 막지는 않는다.
BE-009은 쿠팡이츠 이미지와 같은 XLSX라는 사용자 승인 가정으로 구현한다. 실제 파일
호환 확인과 미확정 입금 시점/정산 기준은 별도로 남긴다.

### OI-025 · DS-01~06 은 Gateway 프록시가 없으면 외부에서 호출할 수 없다 (**별도 티켓 필요**)

| | |
| --- | --- |
| 결정권자 | Gateway 담당 (박재명 — 공통 Backend 기준) |
| 기한 | DS-01~06 을 프런트가 실제로 호출하기 전 |
| 영향 | FE-003 (데이터 연결 화면) · BE-003 완료 판정 |

**BE-003(S15P21A308-233)이 만든 것은 `financial-service` 의 `/internal` 컨트롤러까지다.**
`gateway-api` 는 이 티켓에서 건드리지 않았다 — 다른 담당 영역이고 2 SP 를 넘긴다.

공통규약 §13.1 이 "Nginx 는 `/api/v1` 만 Gateway 로 보낸다 · 내부 서비스는 공개 포트를 갖지
않는다" 를 강제하므로, **지금 상태로는 `ds.md` 가 정의한 공개 경로가 어디에도 존재하지 않는다.**

```
필요한 것: /api/v1/businesses/{businessId}/data-sources        → /internal/data-sources
           /api/v1/businesses/{businessId}/data-sources/{id}   → /internal/data-sources/{id}
           /api/v1/businesses/{businessId}/bank-accounts       → /internal/bank-accounts
           (Gateway 가 Ownership 판정 후 X-User-Id·X-Business-Id·X-Request-Id·
            X-Internal-Caller 를 붙인다 — §13.2)
```

함께 넘어가는 것 하나: **`BUSINESS_NOT_FOUND`(404)는 Gateway 가 낸다.** Financial 은
`core.business` 를 읽지 않으므로(ArchUnit `noCrossServiceDependency` · CLAUDE.md §6)
"사업장이 없다" 를 판정할 수단이 없다. 그래서 `financial` 의 `ErrorCode` 에는 이 코드가
**없고**, DS-01 은 소스 0건이면 `200` 빈 배열을 낸다 (0건과 사업장 없음을 구분할 수 없고,
0건을 404 로 만들면 정상 신규 사업장이 깨진다).

### OI-002 · 카드 정산 예정내역 엑셀 실제 샘플 (최우선)

| | |
| --- | --- |
| 상태 | 미확보 |
| 막히는 작업 | **BE-008** (카드 정산 Import), BE-010 (사전 검증), BE-012 (정산 대사) |
| 결정권자 | 팀 (어느 카드사 1종으로 할지) |
| 기한 | Sprint 1 BE-008 착수 전 |

**왜 막히는가** — `SettlementFileAdapter` 는 열 이름을 코드에 박지 않고
`apseogage.integration.settlement.profiles` 로 주입받는다. 실제 헤더 문자열을 모르면
프로파일을 만들 수 없고, 프로파일이 없으면 파서는 "이 채널의 정산 파일 형식이 아직
등록되지 않았다" 로 되돌린다 (그렇게 동작하는 것이 맞다 — 추측한 열 이름을 넣어 두면
헤더가 우연히 맞는 순간 잘못된 열을 금액으로 읽는다).

**필요한 것**

1. 실제 카드 가맹점 정산 예정내역 파일 1개 (개인정보 마스킹 후)
2. 그 파일의 **헤더 행 그대로**. 최소한 아래 5개에 대응하는 열 이름
   - 매출일자 / 매출금액 / 가맹점수수료(공제액) / 입금액 / 입금(예정)일
3. 파일 형식 — `.xlsx` 인지 `.csv` 인지 (OI-016 과 연결)

**확보되면 할 일**: `capability-matrix.md` §4 를 `ASSUMED` → `CONFIRMED` 로 올리고,
`field-mapping.md` §8 에 헤더 대응표를 추가하고, `application-local.yml` 에 프로파일을 넣는다.

### OI-003 · 배달 정산내역 엑셀 실제 샘플 (최우선)

| | |
| --- | --- |
| 상태 | 쿠팡이츠 이미지 기준 가정 양식 승인·파서 구현, 실제 파일 호환 미확인 (2026-09-14) |
| 막히는 작업 | 실제 파일 호환 검증과 정산 반영/대사. BE-009 금액 읽기 구현은 승인 가정으로 진행 |
| 결정권자 | 대표 배달사는 사용자 지정 완료. 파일 매핑은 BE-009 담당 박재명이 확인 |
| 기한 | 실제 다운로드 파일 연동 검증 전 |

실제 파일 검증 시 **중개·결제·배달 비용과 세금이 여러 열로 나뉘는 구조**를 확인한다.
기존 `deduction_amount` 는 BIGINT
단일 컬럼이라 합계만 저장하고 성분은 `cash_flow_event.event_metadata` 에 원본 열 이름
그대로 보존하기로 했는데, **실제 열이 몇 개이고 부가세가 별도 열인지 포함인지**를
실제 파일로 검증하지 않았다. 쿠팡이츠 파서는 비용 합계와 성분, 산정 전후를 별도로
읽으며 정산 예정 테이블에 자동 저장하지 않는다. 입금일 부재는 파일 읽기 오류가 아니다.

**추가로 확인해야 하는 것**: 건별 파일인지 기간(주·반달) 집계 파일인지.
`sales_date` 를 쓸지 `sales_period_start`/`end` 를 쓸지가 여기서 갈린다.

쿠팡이츠에 대한 최신 근거·금액/날짜 매핑의 미확정 사항은 [BE-009 구현 기준](../specs/2026-09-14-coupang-settlement-import-be009.md)에 있다.
공식 가이드만으로 모든 비용 열을 더하거나, 플랫폼의 출금 가능일을 계좌 입금일로
간주하지 않는다. 실제 샘플 확보와 대표 배달사 선택을 같은 완료 상태로 보고하지 않는다.

### OI-001 · Toss Place Open API 접근 자격

| | |
| --- | --- |
| 상태 | 미확보 (공개 문서는 확인함) |
| 막히는 작업 | **BE-007** (Toss POS 연동) 의 real 경로. 대체 경로는 열려 있다 |
| 결정권자 | 팀 (사업자 정보로 개발자센터 가입·앱 등록을 누가 할지) |
| 기한 | Sprint 1 BE-007 착수 전 |

**막히지 않는 것** — FR-DATA-005 는 "실제 연동이 불가해도 표준 파일로 전체 흐름을
수행할 수 있다" 를 요구하고, 그 경로(`StandardPosFileParser`, `POS_SALES`)는
이번에 확정·구현·테스트까지 마쳤다. Mock Adapter 도 있다. 즉 **BE-007 이 완전히
막히는 것은 아니고 real 경로만 막힌다.**

**필요한 절차** (capability-matrix §3.1)

1. [developers.tossplace.com](https://developers.tossplace.com/) 가입
2. "내 애플리케이션 → 애플리케이션 등록", 유형 `API` (앱 이름·ID·회사명)
3. Access Key / Access Secret 발급 — **Secret 은 최초 1회만 노출**되므로 즉시 `.env` 에 보관
4. "테스트 가맹점 관리" 에서 테스트 가맹점 생성·연결 → `merchantId` 확보
5. 해당 가맹점에 앱 활성화

문의처 `developer-support@tossplace.com`

**2026-09-09 정정** — [공식 설치 안내](https://docs.tossplace.com/guide/pos-integration/open-api/service-install.html)의 방향은 앱 서비스 코드 안내 → POS 입력이다. POS-05의 역방향 교환 초안은 사용하지 않는다. 남은 간극은 설치 이벤트 진위, `merchantId`와 로그인 사용자/사업장 소유 매칭 및 연결 시도 귀속이다. 자격 확보 후 증빙 방식을 확정해야 한다. [연결 검토](../api-spec/connection-flow-review.md).

### 2026-09-09 연결 화면 후속

- **김민서 / FE-003·004, BE-003·004·007·010:** 최대 36개월 제공 가능 범위 수집으로 변경됐다. 아래 기존 12개월 PoC·Seed 기록은 당시 검증 범위이며 36개월 조회 성공을 입증하지 않는다. 분할 조회·부분 실패·중복 제거·실제 확보 범위를 추가 검증한다.
- **보유 카드 지출·청구 계약 미정:** 화면의 보유 카드와 가맹점 매출의 CARD_SETTLEMENT는 별개다. 보유 카드 목록·연결·청구 조회 API, 소유 확인, 통장 청구 출금과 중복 대사를 확정하기 전 UI는 예시만 표시한다. 기존 CARD/IMP API로 임의 우회하지 않는다.
- **박재명 / FE-020·273:** 연결·요약·분석 화면 복귀 및 최대 3년 문구는 UI 작업이다. 실제 Job/HTTP adapter와 결과 참조 연결 검증은 별도 남아 있다.

## 2. 미결정 (Non-blocking, 그러나 착수 전에 정해야 함)

### OI-062 · TX-01 `twinVersion` 의미 결정 완료 (2026-09-17, S15P21A308-449)

- 결정 근거: 사용자(박재명)가 449 MR에서 권장안 확정을 명시적으로 요청했다. 다른 담당자의 별도 승인 회신을 기록한 것은 아니다.
- 결정: 요청 사업장·매장 범위에 정확히 일치하는 Twin에서 해당 거래가 **마지막으로 포함된 버전 번호**를 반환한다. 거래별 `MAX(version_no)`이며 사업장 전체 최신 버전으로 대체하지 않는다.
- 포함 이력이 없거나 해당 범위에 Twin이 없으면 `twinVersion: null`을 키와 함께 반환한다. 목록은 `200`이다. 공용/다른 매장 Twin으로 fallback하지 않는다.
- 현재 분류 변경이나 분석 제외의 반영 완료를 뜻하지 않는다. 재생성 전 과거 버전이 나올 수 있고, 제외를 반영한 새 Snapshot에 거래가 없어 과거 버전 또는 null이 유지될 수 있다.
- 표시: 숫자는 "마지막 포함 버전", null은 "해당 범위의 포함 이력 없음". null을 반영 대기/실패로 해석하지 않는다.
- 분석 반영 검증: 450에서 동일 범위의 실제 Snapshot과 분석 소비 결과에 변경된 분류/제외가 반영됐는지 확인한다. 번호 증가나 재생성 필요 신호만으로 완료를 판정하지 않는다.
- 추적: [TX 저장 계약 5-1절](../api-spec/endpoints/tx.md), S15P21A308-450 신규 구현 Spec/테스트.
- 이 의미 결정은 완료됐지만 TX-01 전체 상태는 `REVIEW`다. 이번 요청의 READY 전환 대상은 TX-02~05뿐이다.

---

### OI-063 · `sourceId` 를 공개 식별자로 전환하는 계약이 없다 (2026-09-17, S15P21A308-449)

| | |
| --- | --- |
| 성격 | 후속 계약 공백 |
| 막히는 작업 | 공개 ID 전환 자체는 현재 구현을 막지 않음. TX-01 전체 READY 승격은 별도 |
| 결정권자 | 박상은 (TX-01) + 김민서 (`financial` 스키마) + ERD 담당 |
| 발견 | OI-050 결정 중 분리 (2026-09-17) |

OI-050 은 `external_record_id` 를 그대로 내기로 했다. 나중에 `source_record.public_id` 로 옮기면
**값의 성격이 바뀐다** — 제공자가 준 식별자에서 우리가 발급한 식별자가 된다. 필드 타입·필수 여부는
그대로여도 같은 필드가 다른 것을 가리키므로 클라이언트 호환성을 보장할 수 없다. 저장된 값·행 식별·표시·추적 용도에 대한 영향 검토가 필요하다.

전환 계약에 담아야 할 것 — 마이그레이션과 기존 원본 행 백필, `PublicId.Prefix` 레지스트리
5개 서비스 복제본 갱신 (`common.md`), 전환 기간의 두 값 공존 여부, 클라이언트가 이전 값을
저장해 둔 경우의 처리. **ERD 변경이므로 `API_WORK_ASSIGNMENT.md` §4-4 에 따라 ERD 담당 확인이 필요하다.**

---

### OI-064 · `classification_evidence` 를 쓰는 코드가 없어 FR-NORM-011 의 "근거" 를 낼 수 없다 (2026-09-16, BE-014)

| | |
| --- | --- |
| 성격 | 요구사항 부분 미충족. 컬럼은 있고 값이 없다 |
| 막히는 작업 | 없음 — TX-10 은 신뢰도까지 낸다 |
| 결정권자 | 박상은 (AI-007) + API 계약 리뷰어 |
| 기한 | AI 분류를 켜기 전 |
| 영향 | `TX-10` 응답 · FR-NORM-011 · FR-NORM-013 |

FR-NORM-011 의 인수조건이 "AI 분류 사용 시 **신뢰도와 근거**를 표시하고 사용자 확인을
받아야 한다" 다. 둘 중 하나만 낼 수 있다.

| 축 | 컬럼 | 값이 있나 | TX-10 이 내나 |
| --- | --- | --- | --- |
| 신뢰도 | `cash_flow_event.classification_confidence` | 아직 없다 (AI-007 이 채운다) | 낸다 |
| 근거 | `cash_flow_event.classification_evidence` JSONB | 없다 | **내지 않는다** |

`classification_evidence` 는 V1 에 있고 주석이 "FR-NORM-011 / FR-NORM-013 분류 근거.
사용자가 거래별 근거를 보고 확인한다" 다. 그런데 **쓰는 코드가 하나도 없다.**

```
$ grep -rn 'classification_evidence\|classificationEvidence' .../financial --include=*.java
CashFlowEventEntity   : 필드 매핑만
CashFlowEventRepository: javadoc — "넣지 않는다"
(INSERT/UPDATE 0건)
```

**BE-014 가 TX-10 에서 이 값을 내지 않은 이유는 형태가 정해진 적이 없어서다.** JSONB 이고
안에 무엇이 들어갈지 아무도 쓰지 않았다. 지금 그대로 통과시키면 응답 형태를 정의하지 않은
채 계약에 올리는 것이 되고, 사용자 입력이나 거래처명이 섞여 나올 위험도 판단할 수 없다
(NFR-006).

정해야 할 것 둘이다.

1. **`classification_evidence` 의 형태.** AI-007 이 무엇을 담는지가 먼저다 — 규칙 이름인지,
   비교한 과거 거래 목록인지, 모델 출력 원문인지에 따라 마스킹 요구가 달라진다
2. **TX-10 이 그것을 그대로 낼지 요약할지.** 그대로 내면 AI 출력 형태가 공개 계약이 된다

BE-014 는 낼 자리만 비워 뒀다. 형태가 정해지면 `TX-10` 응답의 `classification` 아래에
키 하나를 더하면 된다 — 지금 구조를 바꾸지 않는다.

---

### OI-065 · 증분 수집을 누가 언제 거는지 정해지지 않았다 (2026-09-16, BE-005)

| | |
| --- | --- |
| 성격 | **기능이 있는데 부르는 주체가 없다.** 구현은 끝나 있다 |
| 결정권자 | 김민서 (수집) + 박재명 (배포 단위·스케줄러 배치) |
| 기한 | FE-003·FE-004 가 수집 화면을 붙이기 전. 늦어도 REAL 제공자 경로를 열기 전 |
| 영향 | FR-DATA-003 · `SYNC-01` · 외부 API 호출 빈도 · `data_source.collection_end_at` 신선도 |

증분 수집은 동작한다. 접수(`SyncJobIntake`)가 마지막 수집 지점부터 범위를 잡고, 워커가 그
구간을 가져오고, 겹치는 거래는 `source_record` 유니크가 흡수한다. BE-005 가 그 경로를
테스트로 고정했다 (`IncrementalSyncTest`).

**그런데 증분 Job 을 만드는 주체가 없다.** `QueuedSyncDispatchScheduler` 는 이미 `QUEUED` 인
Job 만 집어간다(`findDataSourceIdsWithQueued`). 누군가 `SYNC-01` 을 불러야 증분이 돈다.

```
$ grep -rn 'SyncType.INCREMENTAL' backend/*/src/main --include=*.java
SyncJobIntake.java:192   ← 접수 필터 한 곳뿐
```

**계약이 주체와 주기를 정하지 않았다.**

| 근거 | 무엇을 말하나 |
| --- | --- |
| FR-DATA-003 | "**시스템은** 마지막 성공 지점 이후의 신규 거래만 증분 수집해야 한다" — 주어는 시스템인데 주기가 없다 |
| FR-DATA-003 인수조건 | "같은 외부 거래가 재수집되어도 중복 저장되지 않는다" — 멱등만 말한다 |
| `sync.md` §1 | "이후에는 마지막 성공 지점 이후의 신규 거래만 증분 수집" — 시점·주체가 없다 |
| `ds.md` DS-04 | 응답 `nextAction` 이 **항상 `START_INCREMENTAL_SYNC`** — 호출자가 건다는 뜻이다 |
| 문서 전체 | "자동 수집" · "수집 주기" · "정기 동기화" 를 정한 문장이 없다 |

DS-04 의 `nextAction` 이 계약에 있는 유일한 트리거 규정이고, 그것은 클라이언트가 건다.

**BE-005 가 스케줄러를 만들지 않은 이유는 주기 값에 근거가 없어서다.** 임의로 고른 숫자
하나가 전 사업장의 외부 API 호출 빈도를 정하게 되고, SSAFY 호출 한도(OI-007 계열)와
`SYNC_ALREADY_RUNNING`(409) 정책까지 그 값에 딸려 온다. 2 SP 도 안 되는 티켓이 낼 판단이
아니다.

정해야 할 것 넷이다.

1. **주체** — 서버 스케줄러인가, FE 가 화면 진입 시 거는가, 둘 다인가
2. **주기** — 서버가 건다면 얼마마다인가. 사업장 수 × 소스 수 × 제공자 호출 한도로 정해야 한다
3. **겹침 정책** — 진행 중인 Job 이 있으면 건너뛰는가, 큐에 쌓는가. 지금 접수는 409 다
4. **배포 단위** — 켠다면 `application-batch.yml` 이다 (기본 꺼짐, OI-044 의 선례)

지금 상태로 두면 증분은 DS-04 재연결 직후에만 돈다. 그것이 의도라면 이 OI 를 그렇게 닫으면
된다 — 없는 기능이 아니라 **부르는 쪽이 정해지지 않은 기능**이라는 것이 요점이다.

### OI-066 · `sync.md` §3.1 은 upsert 를 적는데 구현은 INSERT 전용이다 (2026-09-16, BE-005)

| | |
| --- | --- |
| 성격 | **계약과 구현의 불일치.** 지금은 드러나지 않는다 — 갱신할 값 자체가 안 온다 |
| 결정권자 | 김민서 + API 계약 리뷰어 |
| 기한 | REAL 제공자 경로를 열기 전, 또는 취소·정정을 주는 제공자가 들어올 때 |
| 영향 | `sync.md` §3.1 · `source_record.record_status` · FR-DATA-011 |

계약은 이렇게 적는다.

> 동일 키를 upsert하고 새 거래 건수를 늘리지 않는다. **취소·정정 필드는 최신 제공자 버전으로
> 갱신한다.**

**구현은 INSERT 전용이다.** 중복이면 `SyncJobWorker.storeOneByOne` 이 `duplicate_count` 를
올리고 `backfill` 이 빠진 `cash_flow_event` 만 채운다. 기존 행의 필드를 갱신하지 않는다.

**갱신할 값이 없다.** 포트에도 제공자 응답에도 취소·정정 필드가 없다.

| 자리 | 취소·정정 필드 |
| --- | --- |
| `NormalizedTransaction` | 없다 — `externalRecordId` · `occurredAt` · `direction` · `amount` · `balanceAfter` · `description` · `counterpartyName` · `metadata` |
| `inquireTransactionHistoryList` 응답 (capability-matrix §2.3) | 없다 — `transactionUniqueNo` · 날짜 · 시각 · 유형 · 금액 · 잔액 · 적요 · 메모 |

그래서 지금 구현이 계약을 어기고 있다기보다 **계약이 아직 근거 없이 앞서 있다.**
지금 upsert 를 만들면 무엇을 갱신할지 정할 수 없고, 억지로 만들면 근거 없는 값이 된다.

**같은 자리에 두 번째 증상이 있다.** `source_record.record_status` 의 네 값이 어디서도 쓰이지
않는다.

```
$ grep -rn "'UPDATED'|'CANCELED'|'REVERSED'|'AMOUNT_MISMATCH'" backend/financial-service/src/main --include=*.java
(0건 — CoupangEatsStatementParser 의 오류 코드 문자열 하나를 빼면 없다)
```

V1 주석이 이 값들을 "기획서 §18 Reconciliation 판정" 으로 정의해 뒀다. 허용값은 있는데 쓰는
코드가 없는 상태이고, **BE-014 직전의 `FAILED` 와 같다** — 그쪽은 BE-014 가 실제로 쓰기
시작하면서 닫혔다 (OI-052).

**OI-052 와 다른 문제다.** 그쪽은 `RECEIVED`/`NORMALIZED` 가 경로마다 다른 뜻을 갖는 의미
불일치이고, 이쪽은 Reconciliation 판정 네 값이 아예 쓰이지 않는 것과 그 원인이 제공자 응답에
있다는 것이다. 먼저 OI-052 에 덧붙일 수 있는지 확인했고 담기지 않아 새로 등록한다.

정해야 할 것 셋이다.

1. **계약을 현실에 맞출 것인가, 현실을 계약에 맞출 것인가.** SSAFY 가 취소·정정을 주지 않는
   것이 확정이면 §3.1 의 그 문장에 "제공자가 줄 때" 라는 조건을 달아야 한다
2. **준다면 어느 필드인가.** 포트(`NormalizedTransaction`)에 필드를 더하는 일이고 그것은
   field-mapping §3 의 변경이다 — 변환 판(`mappingVersion`)을 올려야 한다
3. **Reconciliation 네 값을 누가 쓰는가.** 쓰는 티켓이 없으면 V1 주석의 그 문장이 계속 거짓이다

### OI-067 · 대사 규칙이 계약에 정의되지 않았다 (2026-09-17, BE-016)

| | |
| --- | --- |
| 성격 | 계약 공백. 구현이 임의 기본값을 쓴다 |
| 막히는 작업 | 없음 — BE-016 이 값을 정하고 돌고 있다 |
| 결정권자 | 기획 + API 계약 리뷰어 (`set.md` 담당 김민서) |
| 기한 | `SET-02` 를 화면에 붙이기 전 (BE-017 · FE-008) |
| 영향 | `settlement_match.confidence` · `match_status` · `SET-02` 응답 |

`set.md` 가 "허용 오차" 를 네 번 말하면서 숫자를 한 번도 주지 않는다. 점수 계산식도, 후보가
여럿일 때의 규칙도, 자동 확정 임계값도 없다. BE-016 이 정하지 않을 수 없어 정했고 그 값들이
`SettlementMatchRule` 에 상수로 있다.

**다섯 가지다. 앞 셋은 유도했고 뒤 둘이 임의 기본값이다.**

#### 1. 금액 허용 오차 — 유도했다

`round(gross_amount × 0.0025)` 다. 계수는 `SettlementEstimator.MAX_SPREAD` 와 같은 값이다.
BE-008 이 증거들의 공제율 편차가 그 폭 이하일 때만 "안정적 패턴" 으로 인정하므로, 이
코드베이스가 이미 "이 폭 안의 흔들림은 같은 공제율로 본다" 고 정해 뒀다. 그것을 금액으로
환산했다.

차이가 0원이면 `MATCHED`, 0원이 아니고 허용 오차 이내면 `AMOUNT_MISMATCH`(자동 확정 안 함),
넘으면 후보가 아니다. **0원을 기본으로 잡은 것은 예정액이 결정적 정수이기 때문이다** —
`SettlementEstimator.project` 가 `gross − HALF_UP(gross × rate)` 로 계산하고 반올림이 한
번뿐이라 승인 공제율이 맞으면 입금액과 정확히 같아야 한다.

**정해야 할 것** — `set.md` 가 숫자를 준다면 그쪽이 정본이 된다. 특히 제공자가 원 단위
절사를 하는 경우 0원 기본이 맞는지.

#### 2. 후보가 여럿일 때 — 유도했다

최고 점수가 유일하면 확정하고, 동점이면 아무것도 고르지 않는다. 한 입금이 여러 예정의 최고
후보가 되는 경우도 같다 — 그 예정들을 전부 미대사로 둔다.

새 규칙이 아니다. 이 코드베이스가 같은 것을 세 층에서 이미 쓴다 —
`SettlementEstimator.estimate` 의 `matches.size() != 1 → continue` 와
`proposals.size() > 1 → AMBIGUOUS`, `PendingSettlementExpectationReader` 의
`assumptionCount != 1`. BE-016 은 네 번째 층이다.

#### 3. 자동 확정 임계값 — 절반은 유도, 절반은 임의

`diff == 0` 그리고 `|lagDelta| ≤ 1` 일 때만 자동 확정한다. 앞은 1번에서 나오고 뒤가 아래
4번과 짝이다.

#### 4. 시차 폭 `LAG_WINDOW_DAYS = 3` — **임의 기본값이다**

계약이 준 유일한 날짜 크기가 FR-REC-007 과 `set.md` SET-02 의 "2~3일" 이라 그 크기를
빌려 왔다. **다만 축이 다르다** — 그 2~3일은 POS 발생 → 계좌 입금이고 승인 지연일이 이미
그것을 담고 있다. BE-016 이 보는 것은 예정일 기준 흔들림이다. 주말·공휴일로 입금이 하루
이틀 밀리는 것을 담으려면 이 정도가 필요하다고 봤을 뿐 근거가 없다.

**정해야 할 것** — 예정일 기준으로 며칠까지를 같은 정산으로 볼 것인가. 달력(휴일)을 반영할
것인가.

#### 5. 점수 계산식 — **임의 기본값이다**

`0.5 × 금액점수 + 0.5 × 시차점수` 다. 금액과 날짜 중 어느 쪽이 더 중요한지 정한 문서가
없어 같게 뒀다.

`set.md` SET-02 의 예시 `score: 0.92` 는 **재현하지 않는다.** 그 예시는 금액이 정확히 같아
어떤 식이든 금액 점수가 1.0 인데, 0.92 가 나오려면 시차 점수가 0.84 여야 하고 그 값을 낼
근거가 없다. 예시를 계약으로 삼지 않았다.

**점수는 판정에 쓰지 않는다.** 자동 확정은 금액과 시차가 직접 가르고 점수는 `SET-02` 가
후보를 정렬해 보여 줄 때 쓴다. 임의 기본값인 가중치가 돈의 판정 기준이 되면 안 된다.

**정해야 할 것** — 계산식과 가중치. 또는 점수를 계약에서 빼는 것.

#### 곁들여 나온 것 둘

**`match_status = 'UNMATCHED'` 는 이 스키마에서 쓸 수 없다.** `settlement_match` 의 FK
둘(`settlement_expectation_id` · `actual_cash_flow_event_id`)이 다 `NOT NULL` 이라 입금이
없는 행을 만들 수 없다. 미대사는 입금이 없는 상태이므로 그 테이블에 담기지 않는다.
BE-016 은 `settlement_expectation.settlement_status` 에 담는다. V1 주석이 FR-REC-005 를
인용하고 있어 계약 의도가 남아 있으므로 값을 지우지는 않았다.

**`PARTIAL`(분할 입금) 판정 규칙이 없다.** `set.md` SET-03 의 `reason` 예시가 "배달 정산
분할 입금" 이라 계약이 분할을 알고는 있는데 "어디까지가 한 정산인가" 를 정한 문장이 없다.

> **2026-09-17 S15P21A308-270 / BE-017 보완.** 수동 연결(`SET-03`)도 이 규칙이 없어 막았다.
> 한 예정에 둘째 입금을 붙이려 하면 `409 ALREADY_RECONCILED` 다. V22 의 입금 유니크는 한
> 입금이 여러 예정에 붙는 것을 막을 뿐 그 반대는 막지 않으므로 코드로 막는다.
> 규칙이 정해지면 그 검사를 풀면 된다 — 스키마는 이미 분할을 허용한다.
>
> 임의 기본값 둘(`LAG_WINDOW_DAYS = 3` · 점수 가중치)은 BE-017 이 그대로 썼다. 수동 경로가
> 다른 숫자를 쓰면 화면의 "허용 범위" 와 스윕의 "허용 범위" 가 갈린다.
BE-016 은 만들지 않는다. V21 의 유니크를
`(settlement_expectation_id, actual_cash_flow_event_id)` 로 잡아 뒀으므로 규칙이 정해지면
스키마를 바꾸지 않고 넣을 수 있다.

---

### OI-068 · `SET-02` 의 미대사 입금 쪽(`side = DEPOSIT`)을 낼 수 없다 (2026-09-17, BE-017)

| | |
| --- | --- |
| 성격 | 계약이 요구하는데 판별 근거가 없다 |
| 막히는 작업 | 없음 — 예정 쪽(`side = EXPECTED`)은 낸다 |
| 결정권자 | 기획 + API 계약 리뷰어 (`set.md` 담당 김민서) |
| 기한 | FE-008 이 대사 화면을 붙이기 전 |
| 영향 | `SET-02` 응답 · FR-REC-005 |

`set.md` SET-02 가 `side` 를 `EXPECTED | DEPOSIT` 으로 정의한다. 앞은 "정산 예정인데 붙을
입금이 없다" 이고 뒤는 "입금이 들어왔는데 붙을 예정이 없다" 다.

BE-017 은 앞만 낸다. 대사의 축이 `settlement_expectation` 이라 그 테이블을 훑으면 예정 쪽만
나온다.

뒤를 내려면 "어느 입금이 정산 입금인가" 를 예정 없이 판별해야 한다. 지금 그 기준은 BE-008 의
`SettlementEvidenceReader` 조회 조건인데, **그것이 특정 은행 소스와 승인 가정에 묶여 있다** —
`settlement_assumption` 의 `bank_source_id` 로 범위를 정한다. 승인 가정이 없는 사업장은
어떤 입금도 정산 입금으로 볼 근거가 없고, 있더라도 "그 소스의 모든 입금" 은 정산이 아닌
것(대출 실행·환불·이체)을 포함한다.

정해야 할 것 둘이다.

1. **미대사 입금의 정의.** 어느 조건까지를 "붙었어야 하는데 안 붙은 입금" 으로 볼 것인가.
   승인 가정이 있는 은행 소스의 `event_type = 'SETTLEMENT'` 입금 전부인지, 더 좁혀야 하는지
2. **그 목록의 쓸모.** 화면이 그것으로 무엇을 하는가. 수동 연결의 출발점이라면 `SET-03` 이
   이미 `depositEventId` 를 받으므로 목록 없이도 동작한다

계약에서 `DEPOSIT` 을 빼는 것도 답이 될 수 있다. 지금 구현은 `side` 를 `EXPECTED` 로만
낸다.

---

### OI-061 · 식별자 없는 대출은 재수집마다 행이 늘어난다 (2026-09-16, BE-006)

| | |
| --- | --- |
| 성격 | **잠재 데이터 오염.** V1 부터 있던 것이고 지금은 드러나지 않는다 |
| 결정권자 | 김민서 |
| 기한 | REAL 대출 경로를 열기 전 (OI-005 Q2 와 함께) |
| 영향 | `loan_account` 행 수 · `FIN-I01.debtBalance` 합계 · `debtSchedule` |

재수집 멱등을 막는 것은 V1 의 제약이다 (635행).

```sql
ALTER TABLE financial.loan_account
  ADD CONSTRAINT loan_account_external_loan_uq UNIQUE (data_source_id, external_loan_id);
```

**`external_loan_id` 가 NULL 인 대출은 이 제약이 막지 못한다.** PostgreSQL 이 유니크에서
NULL 을 서로 다른 값으로 보기 때문이다. 그래서 **같은 대출을 다시 수집할 때마다 행이
하나씩 는다.**

인덱스 형태의 문제가 아니라 NULL 의 의미다. 부분 유니크
(`WHERE external_loan_id IS NOT NULL`)로 바꿔도 강제 범위가 같아 결과가 달라지지 않는다.
2026-09-16 로컬 구동에서 실측했다 — 같은 `(data_source_id, NULL)` 로 두 번 INSERT 하면
둘 다 들어간다.

늘어난 행은 그대로 합계가 된다. `DebtBalanceReader` 가 `loan_account` 전 행의
`outstanding_balance` 를 더하므로 부채가 실제의 2배·3배로 보고되고, 그 값이 BR-031 이
"현금과 상계하지 말라" 고 한 숫자로 `FIN-I01` 에 실린다. 오류가 아니라 큰 숫자라 눈에
띄지 않는다.

**지금 드러나지 않는 이유는 두 어댑터가 다 값을 채우기 때문이다.**

| 어댑터 | `externalLoanId` |
| --- | --- |
| `SsafyFinancialAccountAdapter` | `accountTokens.tokenOf(SSAFY_FINANCE, loanAccountNo)` — 언제나 값이 있다 |
| `MockFinancialAccountAdapter` (Seed) | `seed-loan-01` — 언제나 값이 있다 |

**REAL 이 열리거나 제공자가 바뀌면 조용히 불어난다.** 식별자를 주지 않는 제공자가 하나만
들어와도 그 소스의 부채가 수집 횟수만큼 곱해진다.

정하지 않은 것 셋이다.

1. 식별자가 없는 대출을 **받을 것인가 거절할 것인가.** 거절하면 그 제공자의 부채가 아예
   안 보이고, 받으면 아래 2를 정해야 한다
2. 받는다면 **대체 키를 무엇으로 할 것인가.** 후보는 `(data_source_id, product_name,
   maturity_at)` 같은 자연키인데 셋 다 nullable 이라 유니크 축으로 쓰기 어렵다
3. 이미 늘어난 행을 **어떻게 되돌릴 것인가.** 중복 판정 기준이 2와 같은 문제다

BE-006 이 정하지 않은 이유는 REAL 경로를 열지 않아(OI-005 Q2) 지어낼 근거가 없어서다.
**실제로 식별자를 주지 않는 제공자를 보기 전에 대체 키를 정하면 그 키가 맞는지 확인할
방법이 없다.**

### OI-060 · `loan_account` 의 공개 식별자 접두어가 정해지지 않았다 (2026-09-16, BE-006)

| | |
| --- | --- |
| 결정권자 | API 계약 리뷰어 |
| 기한 | 없음. 지금 동작은 막히지 않는다 |
| 영향 | `FIN-I01.debtSchedule[].debtId` |

`loan_account` 에는 `public_id` 컬럼이 없다. V1 에서 `public_id VARCHAR(40) NOT NULL` 을
가진 테이블 11개 중에 이 테이블은 없다. `PublicId.Prefix` 에도 대출·부채 접두어가 없고,
그 enum javadoc 이 이렇게 적는다.

```
 * 여기 없는 리소스는 아직 접두어가 정해지지 않은 것이다.
 * 임의로 만들지 말고 팀에 확인한다.
```

**BE-006 은 접두어를 만들지 않았다.** `debtId` 에 `external_loan_id` 를 쓴다. 그 값은
`AccountTokens.tokenOf` 가 만든 결정적 토큰이라 계좌번호 원문이 아니고(NFR-006),
`SliceOutcome.externalAccountId` 가 `stage_progress` JSONB 에 같은 종류를 담는 전례가 있다.

접두어가 정해지면 `public_id` 컬럼을 더하고 `debtId` 를 그것으로 바꾼다. **그때 계약이
바뀐다** — 지금 값을 저장해 둔 소비자가 있으면 깨진다. 현재 `RestTwinSnapshotClient` 는
`debtSchedule` 을 읽지 않는다.

### OI-059 · 대출의 매장 귀속을 정한 문서가 없다 — NULL 이 임의 기본값이다 (2026-09-16, BE-006)

| | |
| --- | --- |
| 결정권자 | 김민서 + 기획 |
| 기한 | 매장이 둘 이상인 사업장을 다루기 전 |
| 영향 | `loan_account.store_id` · 매장 Twin 의 `debtBalance` |

찾아본 곳과 결과다.

| 문서 | 결과 |
| --- | --- |
| `요구사항 정의서.md` BE-006 | 언급 없음 |
| `ds.md` DS-02·DS-04 | `LOAN` 연결에 매장 파라미터가 없다 |
| V1 `loan_account.store_id` 컬럼 주석 | 없었다 (V15 에서 이 결정을 적었다) |
| `schema-ownership.md` | 언급 없음 |

**BE-006 이 NULL(사업자 공용)을 임의 기본값으로 정했다.** 근거 셋이다 — 같은 스키마의
`financial_account`·`data_source`·`source_record`·`cash_flow_event` 가 전부 `store_id`
NULL 을 "사업자 공용" 정상 상태로 두고, DS-02 가 `LOAN` 연결에서 매장을 받지 않으며,
대출은 보통 사업자 명의라 매장 귀속이 자연스럽지 않다.

DDL 주석에 그 판단을 남겼다.

```
COMMENT ON COLUMN financial.loan_account.store_id IS
  '논리 FK -> core.STORE. 대출의 매장 귀속을 정한 문서가 없어 BE-006 이 NULL(사업자 공용)을
   임의 기본값으로 둔다. DS-02 가 LOAN 연결에서 매장을 받지 않는다';
```

### OI-058 · 매장이 둘 이상이면 공용 부채가 중복 계상된다 (2026-09-16, BE-006)

| | |
| --- | --- |
| 결정권자 | 김민서 + 기획 |
| 기한 | 매장이 둘 이상인 사업장을 다루기 전 |
| 영향 | 매장 Twin 의 `debtBalance`·`debtSchedule` |

부채는 `store_id` 가 언제나 NULL(OI-059)이라 매장 Twin 도 사업장의 부채를 전부 센다.
매장이 둘이면 **같은 부채가 두 Twin 에 각각 잡힌다.** 두 매장 Twin 의 `debtBalance` 를
더하면 실제 부채의 2배다.

**BE-018 이 공용 계좌에 대해 남긴 것과 같은 한계다.** 그쪽 `CashBalanceReader` javadoc 도
"매장이 둘 이상이면 공용 계좌가 중복 계상된다 … 배분 규칙은 계약에 없으므로 만들지 않는다"
로 적는다. 임의로 나누면 어느 쪽 합계도 원본과 맞지 않는다.

`FIN-I01` 의 기존 문구가 이 경우를 이미 경고한다 — "공용 계좌 다매장 배분 정책은
미정이므로 여러 매장 Twin 잔액을 단순 합산하면 안 된다". 부채도 같다.

### OI-057 · SSAFY 대출의 `nextRepaymentAt` 인계를 BE-006 이 받지 않았다 (2026-09-16)

| | |
| --- | --- |
| 성격 | **인계 미완.** 코드 주석이 완료된 것처럼 읽힌다 |
| 결정권자 | 김민서 |
| 기한 | REAL 대출 경로를 열 때 (OI-005 Q2 와 함께) |

`SsafyFinancialAccountAdapter.toLoan` 마지막에 주석이 있다.

```java
        repaymentDay,
        repaymentAmount,
        // 상환일 규칙(개설일 다음날부터 매일 08:30 자동상환, §2.7.9)은 BE-006 이 계산한다.
        null,
        null);
```

> **이 주석이 BE-006 에 인계했지만 BE-006 은 받지 않았다. 인계가 완료된 것이 아니다.**
> 주석은 그대로 남아 있으므로 다음 사람이 "BE-006 이 이미 계산한다" 로 읽지 않도록
> 여기 적어 둔다.

받지 않은 이유 둘이다.

1. **REAL 경로를 이번에 열지 않았다.** OI-005 Q2(대출 OAuth 토큰 보관처)가 미결이라
   SSAFY 대출 수집이 돌지 않는다. 돌지 않는 경로의 계산을 만들면 검증할 방법이 없다
2. **"매일 08:30 자동상환" 은 SSAFY 샌드박스의 동작이지 실제 대출 상품의 상환 주기가
   아니다.** 그것으로 `next_repayment_at` 을 만들면 언제나 "내일" 이 나오고, 그 값이
   `FIN-I01.debtSchedule` 을 타고 BE-020 의 12개월 유출 계산에 그대로 흘러간다

MOCK/SEED 경로는 `SeedDataset.nextRepaymentAfter` 가 이미 채우므로 지금 비어 있지 않다.
REAL 을 열 때 이 둘을 같이 정한다.

### OI-056 · Seed 골든의 대출 잔액과 Mock 어댑터 반환값이 다르다 (2026-09-16, BE-006)

| | |
| --- | --- |
| 결정권자 | **최태선 (INF-003 Seed 소유자)** |
| 기한 | 골든 대조를 부채까지 넓히기 전 |
| 영향 | `infra/seed/1.0.0` 골든 검증 · 로컬 시연의 부채 숫자 |

값이 12,702,600원 어긋난다.

| 출처 | 값 |
| --- | --- |
| `SeedDataset.loanAccounts()` → `loan_account.outstanding_balance` | **28,400,000** |
| `infra/seed/1.0.0/golden/financial-twin.json` 의 `loanOutstanding` | **15,697,400** |

원인은 어댑터가 **기간 시작값**을 내기 때문이다. `SeedDataset` 이
`loan.openingOutstanding()` 을 그대로 `outstandingBalance` 에 넣는데, `accounts.json` 의
그 값은 역사 구간 시작(2025-09)의 잔액이다. 골든의 15,697,400 은 기준월(2026-09)의 잔액이고
`golden/calculation-notes.md` 가 상각식을 정의한다.

```
이자 = round100(잔액 x 485 // (10,000 x 12))    # 연 4.85%, 내림 후 100원 HALF_UP
원금 = 1,150,000 - 이자
첫 달: 잔액 28,400,000원 → 이자 114,800원 → 원금 1,035,200원
```

**BE-006 은 어댑터가 준 값을 그대로 적재한다.** "제공자가 준 값을 그대로 적재" 가 이
티켓의 계약이고, 상각 계산을 적재 코드에 넣으면 Seed 의 모델을 제품 규칙으로 승격시키는
셈이 된다. 그래서 로컬 구동에서 28,400,000 이 나오는 것이 **정상이고 골든과 다르다.**

선택지 둘이다.

1. `SeedDataset` 이 기준월 잔액을 상각식으로 계산해 낸다 — 규칙이 `calculation-notes.md`
   소유이므로 INF-003 범위다
2. 골든의 `loanOutstanding` 이 무엇을 뜻하는지 다시 정의한다 — 시작값인지 기준월값인지

### OI-042 · 토스 로그인 OAuth 규격 미확보 — 토스 버튼은 FE·BE 양쪽에서 비활성이다 (2026-09-14)

| | |
| --- | --- |
| 상태 | **미확보.** 누가 알아볼지 정해지지 않았다 |
| 막히는 작업 | 토스 로그인(AUTH-04 `provider=TOSS`)만. 카카오·자체 로그인은 열려 있다 |
| 결정권자 | 팀 — 토스 개발자센터 가입·앱 등록·규격 확인을 누가 할지 |
| 기한 | 없음. 정하지 않으면 토스 로그인은 켜지지 않는다 |
| 영향 | FR-AUTH-001("토스 로그인, 카카오 로그인, 자체 로그인") 중 토스 항목 |

**현상.** 토스 OAuth 의 authorize·token·user-info 엔드포인트와 응답 필드 경로를 아무도
확인하지 못했다. `application.yml` 의 `apseogage.social.providers.TOSS` 가 전부 빈 값이고
주석이 이유를 적어 두었다 — *"확인하지 못한 URL 을 기본값으로 박으면 그 값이 사실인 것처럼
남는다."* 카카오는 공개 문서 기준값이 있어 `client-id` 만 발급받으면 된다.

**현재 처리.** 값이 비면 그 제공자를 끄는 규칙을 FE·BE 양쪽에 뒀다.

- BE — `client-id` 가 비면 그 제공자로 로그인할 때만 `502 SOCIAL_PROVIDER_UNAVAILABLE`.
  기동은 막지 않는다 (S15P21A308-332)
- FE — 필수 설정이 비면 버튼이 **"준비 중" 사유와 함께 비활성**이다. 원본 디자인의 버튼
  자리는 남는다. 클릭해도 아무 요청이 나가지 않는다 (S15P21A308-335)

**토스를 코드로 특별 취급하지 않는다.** 양쪽 다 "설정이 비면 끈다"는 규칙 하나뿐이라,
규격이 확보되면 `.env` 를 채우는 것만으로 켜진다 — 코드 변경이 필요 없다.

**필요한 것**: `TOSS_TOKEN_URI` · `TOSS_USER_INFO_URI` · `TOSS_USER_ID_PATH` ·
`TOSS_EMAIL_PATH` · `TOSS_NICKNAME_PATH` · `TOSS_CLIENT_ID` / `_SECRET` (auth-service),
`VITE_TOSS_AUTHORIZE_URI` · `VITE_TOSS_CLIENT_ID` · `VITE_TOSS_REDIRECT_URI` (frontend).

> auth-service 의 `TOSS_CLIENT_*` 는 **OI-001 의 Toss Place POS 자격증명과 다른 것**이다.
> 이쪽은 로그인 OAuth, 저쪽은 POS 매출 조회다 (`.env.example` 주석과 같은 구분).

**반영 위치**: `docs/specs/2026-09-14-social-login-screens-fe001-2.md` §제외 범위 ·
`backend/auth-service/src/main/resources/application.yml` · `.env.example` · `frontend/.env.example`

### OI-041 · PortOne 테스트 채널의 CI 가 사람마다 다른지 **미검증** — 같은 휴대폰의 두 번째 가입만 확인됨 (2026-09-14 정정)

| | |
| --- | --- |
| 성격 | 외부 조건. 코드 결함이 아니다 |
| 결정권자 | 최주연 — 다른 팀원의 휴대폰으로 1회 가입해 보면 닫힌다 |
| 기한 | PortOne 운영(실) 채널 전환 전까지 |
| 영향 | AUTH-02 가입 · AUTH-10 계정 연결 · AUTH-12 재인증 · FR-AUTH-009 |
| 근거 | `docs/specs/2026-09-11-portone-identity-verification.md` §실 연동 확인 · `docs/specs/2026-09-13-identity-management-fe023.md` 2026-09-14 (3) |

**정정.** 처음 이 항목은 "테스트 채널(KG이니시스 통합인증 V2 공용 테스트 상점)이 **모든
사람에게 같은 CI 를 준다**"고 적었다. 근거는 한 사람이 **자기 휴대폰으로** 여러 이메일을
가입하려다 매번 `CI_ALREADY_REGISTERED` 를 받은 것뿐이다. 같은 사람이면 같은 CI 가 오는 것은
실채널과 동일한 정상 동작(FR-AUTH-009)이고, 427 Spec 실연동 표도 "같은 휴대폰·같은 PASS 로
두 번째 계정 → `linkable: true`" 만 확인했다. **다른 사람의 휴대폰으로 인증했을 때 CI 가
달라지는지는 아무도 확인하지 않았다.** PortOne 헬프센터·개발자 문서·이니시스 통합인증
매뉴얼에도 테스트 상점이 고정 CI 를 준다는 기술은 없다 (2026-09-14 조회).

**남은 확인.** 팀원 두 명이 각자 휴대폰으로 서로 다른 이메일을 가입한다.
- 둘 다 `201` → 항목을 닫는다. 테스트 채널도 사람마다 다른 CI 다.
- 두 번째가 `409 CI_ALREADY_REGISTERED` → 처음 주장이 맞다. 아래 우회를 켜고 이 항목을 다시 연다.

**우회 (필요할 때만).** `apseogage.auth.identity.shared-ci-test-mode` (env
`PORTONE_SHARED_CI_TEST_MODE`). 켜면 CI 보호값을 만들 때 원문에 경로별 scope 를 섞어
가입마다 다른 사람으로 본다. 본인인증 자체(PortOne 서버 조회 · `VERIFIED` 확인)는 그대로
강제하고, 완화 대상은 **CI 의 유일성뿐**이다. **어디서도 기본으로 켜지 않는다** — env 로만
켠다. prod profile 은 `application-prod.yml` 이 `false` 로 고정하고 `docker-compose.prod.yml`
은 env 를 전달하지 않는다 (S15P21A308-433). 한 사람이 자기 폰으로 테스트 계정을 여러 개
만들어야 할 때도 같은 우회를 쓴다.

**켜진 동안 성립하지 않는 것**

| | |
| --- | --- |
| `FR-AUTH-009` | 1 CI = 1 사람. 같은 사람이 계정을 여러 개 만들 수 있다 |
| `AUTH-10` | 연결 후보가 **절대 잡히지 않는다** — 남의 CI 가 존재할 수 없다. 계정 연결을 확인하려면 잠깐 꺼야 한다 |
| `AUTH-12` | 플래그를 끄면 이때 만든 계정의 CI 는 옛 scope 라 재인증에 쓸 수 없다 |

> [!WARNING]
> **실채널을 발급받으면 이 항목을 닫고 플래그와 `scope` 파라미터를 함께 지운다.**
> 테스트 모드로 만든 계정은 버린다 — CI 가 옛 scope 로 저장되어 있어 실채널의
> 같은 사람과 이어지지 않는다.


### OI-026 · DS-01 `analysisReadiness` 의 임계값이 계약에 없다 (BE-003 이 정하고 씀)

| | |
| --- | --- |
| 결정권자 | API 계약 리뷰어 · 기획 |
| 기한 | 화면이 이 값을 근거로 문구를 바꾸기 전 |
| 현재 처리 | **BE-003 이 아래 규칙으로 구현했다.** 계약이 다르게 정해지면 그 규칙만 갈아 끼운다 |

`ds.md` DS-01 은 `analysisReadiness.{ready, missing, confidenceLevel, reason}` 을 **필수(O)**
로 요구하면서 **예시만 주고 임계값을 어디에도 적지 않는다.** 저장할 컬럼도 없다 —
`financial_twin_version.confidence_level`·`data_coverage_days` 가 유사하지만 Twin 은 BE-013
범위이고 **연결 직후에는 존재하지 않는다.** 그래서 조회 시점에 계산한다.

| 값 | BE-003 이 쓴 규칙 | 근거 |
| --- | --- | --- |
| `confidenceLevel` | 수집 개월 ≥ 12 → `HIGH` · 3~11 → `MEDIUM` · < 3 → `LOW` | FR-TWIN-008 "3개월 미만 자료에서 확정 표현 금지" 와 경계를 맞췄다 |
| `ready` | 계좌 소스가 1개 이상 `CONNECTED` 또는 `PARTIAL` | 계좌 없이는 현금 잔액 기준선이 없다 |
| `missing` | 연결되지 않은 소스 유형의 화면 라벨 | |

**12/3 경계는 우리가 고른 값이지 계약이 준 값이 아니다.** 기획이 다른 경계를 원하면
`AnalysisReadiness` 한 곳만 고치면 된다.

### OI-027 · DS-05 데이터 보존 기간이 정해지지 않았다 (기획 결정 대기)

| | |
| --- | --- |
| 결정권자 | **기획** |
| 기한 | 해제 화면 문구를 확정하기 전 |
| 현재 처리 | **기간을 말하지 않는다** — 문구에서 숫자를 뺐다 |

`ds.md` DS-05 의 `dataRetention.policy` 예시가 "수집된 거래는 90일간 보존됩니다" 인데
**NFR-031 에 그 수치의 근거가 없다.** BE-003 은 90일을 쓰지 않았다 — 근거 없는 기간을
사용자에게 약속하면 나중에 그 약속을 지키거나 번복해야 한다.

현재 응답 문구는 기간 없이 "신규 수집만 중단되며 보존 정책은 별도 안내" 수준이다.
**기간이 확정되면 `ds.md` 예시와 응답 문구를 함께 고친다.**

### OI-028 · DS-05 는 `keepData=false` 를 무시한다 (MVP 이후 결정 필요)

| | |
| --- | --- |
| 결정권자 | 기획 · 김민서 |
| 기한 | MVP 이후 |
| 현재 처리 | **파라미터를 받되 물리 삭제하지 않고, 실제 보존 건수를 그대로 반환한다** |

`ds.md` DS-05 는 `keepData` (기본 `true`) 를 정의하지만, MVP 는 수집 거래를 물리 삭제하지
않는다. 그러면 `keepData=false` 요청에 `keptTransactions: 0` 을 돌려주는 것이 **거짓**이 된다.

두 선택지 중 **후자**를 골랐다.

1. `keepData=false` 를 `400` 으로 거부한다 — 계약에 있는 파라미터를 거부하게 되어 계약 파괴
2. **파라미터를 무시하고 실제 보존 건수를 반환한다** — 응답은 정직하지만 **요청한 대로
   동작하지 않는다**

즉 **지금 이 API 는 사용자가 요청한 것과 다르게 동작한다.** 그 사실을 여기 남긴다.
결정할 것: MVP 이후 물리 삭제를 구현할 것인가, 아니면 `keepData` 를 계약에서 뺄 것인가.

### OI-029 · `collectionGaps` 의 `NO_SOURCE_DATA` 는 BE-005 범위다 — **구현됨 (2026-09-16, BE-005 · V20)**

| | |
| --- | --- |
| 결정권자 | 김민서 — **확정 (2026-09-16)** |
| 기한 | BE-005 (수집) 착수 시 — 지켰다 |
| 영향 | DS-01·DS-03 응답의 `collectionGaps[].reason` 완전성 |

`ds.md` 는 `PROVIDER_LIMIT / CONNECTION_FAILED / NO_SOURCE_DATA` 세 사유를 정의하는데,
**`NO_SOURCE_DATA`(계좌 개설 전 구간)를 판정할 근거가 DB 에 없다.** `financial_account` 에
`opened_at` 컬럼이 없고, `NormalizedAccount.openedAt` 은 Adapter 가 주지만 저장할 자리가 없다.

BE-003 은 **마이그레이션을 만들지 않기로 했으므로** 두 사유만 낸다.

| 사유 | BE-003 이 유도하는 방법 |
| --- | --- |
| `PROVIDER_LIMIT` | `[36개월 하한, collection_start_at)` 구간 |
| `CONNECTION_FAILED` | 실패한 `sync_job` 의 `range_start_at ~ range_end_at` |
| `NO_SOURCE_DATA` | **내지 않는다** — 없는 근거로 사유를 붙이지 않는다 |

BE-005 가 `opened_at` 을 저장하기로 하면 그때 V2 마이그레이션과 함께 이 사유를 추가한다.

**저장하기로 했다 (2026-09-16 · S15P21A308-235 / BE-005).**

`V20__financial_account_opened_at.sql` 이 `financial_account.opened_at DATE` 를 더하고,
`insertMissing` 이 새 계좌에, `recordOpenedAt` 이 기존 계좌에 값을 넣는다. 값은 이미 들어오고
있었다 — `SsafyFinancialAccountAdapter` 의 `accountCreatedDate` 와 Seed fixture 가 둘 다
`NormalizedAccount.openedAt` 을 채우는데 저장할 자리가 없어 버려지고 있었다.

`ds.md` 는 고치지 않았다. 세 사유가 처음부터 계약에 있었고 구현이 그것을 따라간 것이다.

**닫기로 한 이유는 지금 상태가 틀린 값을 내고 있어서다.** `PROVIDER_LIMIT` 의 유도가
`[36개월 하한, collection_start_at)` 이라 **계좌가 아직 없던 기간까지 "제공자가 주지 않았다"
로 표시한다.** 사용자는 고칠 것이 없는 문제를 두고 제공자나 연결을 의심하게 된다.
두 사유를 나누는 값어치가 여기 있다 — 제공자 미제공은 다른 경로로 보완할 여지가 있고,
개설 전 구간은 아무도 할 수 있는 것이 없다.

| 사유 | BE-005 이후 유도 |
| --- | --- |
| `NO_SOURCE_DATA` | `[36개월 하한, opened_at)` — 개설일을 아는 소스에서만 |
| `PROVIDER_LIMIT` | `[max(36개월 하한, opened_at), collection_start_at)` |
| `CONNECTION_FAILED` | 그대로 |

**기존 행을 backfill 하지 않는다.** 마이그레이션이 채울 값이 DB 안에 없고, 마이그레이션에서
제공자를 부르지 않는다. 대신 다음 수집이 `opened_at IS NULL` 인 행에만 채운다. 그래서
`NO_SOURCE_DATA` 는 **해당 소스를 한 번 더 수집한 뒤부터** 나온다. 그 전까지의 gap 은
BE-003 시절과 같다 — 덜 정확할 뿐 틀린 값은 아니다. 확보하지 못한 구간이라는 사실은 참이고
이유를 아직 특정하지 못한 것이다.

**개설일을 모르는 계좌가 하나라도 섞인 소스는 이 사유를 내지 않는다.** 아는 계좌만 보고
경계를 잡으면 모르는 계좌가 더 오래된 경우 자료가 있을 수 있는 기간을 "계좌가 없었다" 로
단정하게 된다. V20 이전 행이 실제로 그 상태다.

### OI-030 · 계좌 소유 확인 공개 식별자 접두사는 `av_` 다 — **발급 구현됨 (2026-09-11, BE-004)**

| | |
| --- | --- |
| 결정권자 | 김민서 — **확정 (2026-09-10)** |
| 영향 | **BE-004 (DS-07·DS-08 발급 경로)** |

`ds.md` 예시는 `bav_`, DDL 주석(`account_verification.public_id`)은 `av_ULID` 로 서로 달랐다.
**DDL 을 따른다** — DB 계약이 정본이라는 팀 규칙(OI-004 를 처리한 방식)과 같게 간다.

- `PublicId.Prefix.ACCOUNT_VERIFICATION("av_")` 를 BE-003 이 추가했다
- `ds.md` 의 `bav_` 예시 10곳을 `av_` 로 고쳤다 (DS-07·DS-08 절 포함 — 같은 식별자를 두 이름으로
  두면 문서가 자기모순이 된다)

> [!WARNING]
> **BE-004 는 반드시 `av_` 로 발급해야 한다.** BE-003 의 DS-02·DS-04 가 이 접두사로
> `PublicId.parse` 를 하므로, 발급 쪽이 다른 값을 쓰면 **이미 배포된 연결 API 가 전부
> `400` 을 낸다.** 형식이 틀린 값은 404 가 아니라 400 이다.

#### 문서 정리 상태

| 문서 | 상태 | 비고 |
| --- | --- | --- |
| `ds.md` | ✅ `av_` (10곳) | DS-07·08 예시 포함 |
| `common.md` §5 접두어 표 | ✅ `av_` (1줄) | API 명세는 김민서 담당이라 이 브랜치에서 함께 고쳤다 |
| `PublicId.Prefix` | ✅ `ACCOUNT_VERIFICATION("av_")` | |
| **`docs/environment/API-공통규약.md`** | ❌ **`bav_` 로 남아 있다** | 아래 |

**`API-공통규약.md` 의 접두어 표는 의도적으로 건드리지 않았다.** 그 문서가 스스로 이
접두사들을 "계약 검토 중" 으로 표시해 별도 승인 절차를 전제하고 있고, 같은 표에 `pls_`·
`conv_` 등 아직 확정되지 않은 접두사가 함께 있어 **`bav_` 하나만 고치면 표의 일관성이
오히려 깨진다.**

| | |
| --- | --- |
| 남은 일 | `API-공통규약.md` 접두어 표를 소유자 승인 후 일괄 정리 (`av_` 반영 + 나머지 접두사 `READY` 판정) |
| 담당자 | **미지정** |

담당자가 정해지기 전까지 **`ds.md`·`common.md`·`PublicId.java` 세 곳이 정본**이다.

### OI-055 · 배달 정산 명세는 현금흐름으로 변환할 근거가 없다

> **BE-015 에서 풀리지 않았다 (2026-09-15, S15P21A308-257).** 기한이 "BE-015 착수 전" 으로
> 잡혀 있었으나 BE-015 의 범위는 **POS 매출 → 정산 예정 → 계좌 입금** 이라 배달을 다루지
> 않는다. BE-008 의 가정도 `(사업장, 매장, POS 소스, 은행 소스)` 키라 POS ↔ 은행이다.
> 아래 세 결핍 중 BE-015 가 정한 것은 없다 — POS 는 `sales_date + 승인 지연일` 로 예정일이
> 나오지만 배달은 `sales_period_start/end` 가 NULL 이고, 금액 기준도 `amounts` jsonb 의
> 다단 금액 선택 문제이며, 중복 식별은 배달 파서 쪽이다.
>
> BE-009 저장 계약을 바꿀 필요는 없었다. 계약 §5 가 "예정 현금흐름은 … 별도 유스케이스에서
> 만든다" 라고 적는데 BE-015 의 POS 경로가 그 별도 유스케이스의 하나이고, 배달 원본은
> 건드리지 않았다. **기한을 옮겨야 한다** — 결정권자가 기획 + BE-009 담당이고 배달 파서가
> 기간을 읽게 되는 시점이 선행이다.

| | |
| --- | --- |
| 성격 | 계약이 금지. 근거 데이터 부재 |
| 막히는 작업 | BE-013 완료 기준 — 배달 정산 소스 |
| 결정권자 | 기획 + BE-009 담당 |
| 발견 | BE-013 남은 소스 착수 조사 (2026-09-15) |
| 기한 | **재조정 필요.** "BE-015 착수 전" 은 성립하지 않는다 (위 註) |

> **2026-09-17 S15P21A308-266 / BE-016 에서도 풀리지 않았다.** BE-016 의 범위는 POS ↔ 은행
> 대사다. 배달 정산은 `settlement_expectation` 행이 아예 없어 매칭 대상이 될 수 없다 —
> 위에 적힌 세 결핍(`sales_period_start`/`end` 가 NULL · `amounts` jsonb 의 다단 금액 선택 ·
> 중복 식별이 배달 파서 쪽)이 그대로다. BE-009 저장 계약은 건드리지 않았다.
>
> **`set.md` SET-02 의 `"platform": "BAEMIN"` 이 계약과 구현이 어긋난 자리다.** 그 응답
> 예시가 배달 대사를 전제하는데 배달은 `cash_flow_event` 자체가 만들어지지 않는다. BE-017 이
> SET-02 를 구현할 때 이 필드에 넣을 값이 없다 — 이 OI 가 풀리기 전에는 계약 쪽에서
> 그 필드의 조건을 적거나 예시를 바꿔야 한다.

배달 정산 원본(`source_record.record_type = 'DELIVERY_SETTLEMENT'`)은 쌓이지만
`cash_flow_event` 를 만들지 않는다. **계약이 금지하고, 만들 근거도 없다.**

근거 문서는
[`docs/specs/2026-09-14-delivery-statement-storage-contract-be009.md`](../specs/2026-09-14-delivery-statement-storage-contract-be009.md)
이며 세 곳에서 막는다.

> (§2 저장 형태) 비용 성분을 `cash_flow_event.event_metadata`에 넣기 위해
> **가짜 현금흐름 행을 만들지 않는다.**

> (§3 Import 성공과 현금흐름 반영의 계약) `createdEvents`: 해당 Import 트랜잭션에서 실제
> 생성한 CashFlowEvent 수. **명세 저장 경로는 0이다.**
> `cashFlowStatus`: 명세 저장 경로는 **항상 `NOT_APPLIED`**.

> (§5 후속 현금흐름) **예정 현금흐름은 정산금액 기준·예정일·중복 식별 근거가 확인되는
> 별도 유스케이스에서 만든다.** 실제 은행 입금은 은행 거래의 OBSERVED 한 건을 사용하며
> 명세 매칭이 새 입금 한 건을 더 만들지 않는다.

없는 것이 셋이다.

| 필요한 것 | 현재 |
| --- | --- |
| 예정일 (`expected_at`) | `delivery_statement_row.sales_period_start/end` 는 현재 이미지 파서에서 둘 다 NULL. `created_at` 은 계약이 "매출일·입금일로 사용하지 않음" 이라고 못박는다 |
| 금액 하나 | `amounts` jsonb 는 산정 전/후 정산금액·서비스이용료·광고비·환급이 각각이다. 계약이 "전체를 더하거나 산정 전후 중 하나를 자동 선택하지 않는다" 고 적는다 |
| 중복 식별 | `CROSS_FILE_IDENTITY_UNVERIFIED` — 다른 파일의 동일 금액 행을 합치지 않는다. 안정된 원본 거래 ID 가 없다 |

`field-mapping §8.1` 이 정산 → `cash_flow_event` 매핑을 갖고 있지만 그것은
`settlement_expectation`(`expected_net_amount`·`expected_settlement_at` 둘 다 NOT NULL)을
전제한다. 그 테이블을 채우는 코드가 없고, 현재 명세로는 두 값을 만들 수 없다.

- 결정할 것: 정산금액 기준(산정 전/후 중 무엇), 예정일 산출 규칙, 파일 간 중복 식별 방법
- 기한: BE-015(POS 매출·정산 예정·실제 입금 분리) 착수 전
- 그때까지 BE-013 완료 기준의 "각 소스" 중 배달 정산은 미충족으로 남는다

### OI-054 · 원본 1건이 이벤트 N 건이 되는 소스가 생기면 유니크를 다시 설계해야 한다

> **닫힘 (2026-09-15, S15P21A308-257 / BE-015).** 예고한 경우가 실제로 왔고
> `V11__settlement_expectation_from_pos.sql` 이 유니크를 `(source_record_id, event_type)`
> 으로 바꿨다. 다만 **전제가 아래 적힌 것과 달랐다** — 정산 예정이 정산 파일 원본에서
> 온다고 봤는데, BE-008 이 승인받은 방식(field-mapping §9.1)은 파일 없이 POS 매출과
> 사용자 승인 가정으로 계산한다. 정산 예정 전용 원본이 없어 POS 원본 하나가
> `POS_SALE` 과 `SETTLEMENT` 둘을 갖는다. 처방(구분 컬럼을 유니크에 더한다)은 맞았다.
> [POS 파생 경로](field-mapping.md#811-pos-파생-경로--정산-파일이-없을-때-2026-09-15-s15p21a308-257--be-015).

| | |
| --- | --- |
| 성격 | 설계 가정. 지금은 문제가 아니다 |
| 막히는 작업 | 없음 |
| 결정권자 | BE-015 (POS·정산 분리 규칙) 담당 |
| 발견 | BE-013 `V9__cash_flow_event_normalization.sql` 설계 중 (2026-09-15) |

재처리 멱등을 `cash_flow_event_source_record_uq UNIQUE (source_record_id)` 로 막았다.
원본 1건이 이벤트 1건이라는 가정이 들어 있다.

계좌 거래는 그 가정이 맞다 — 입금·출금이 `direction` 한 값으로 표현되므로 쪼갤 이유가 없다.
BE-015 가 다루는 세 이벤트(POS 매출 · 정산 예정 · 실제 입금)도 서로 다른 원본에서 오므로
지금은 걸리지 않는다.

정산 원본 하나가 예정과 실제로 갈리는 설계가 나오면 이 유니크가 두 번째 INSERT 를 막는다.
그때는 구분 컬럼(`event_type` 등)을 유니크에 더해야 한다. **막히고 나서 알기보다 먼저
적어 둔다.**

### OI-053 · `counterparty_name_normalized` 정규화 규칙이 없어 반복 탐지가 빈다

> 2026-09-17 S15P21A308-450 / TX-01~05 후속: 사용자 승인으로 정규화 구현을 인수했다.
> Financial 공용 MerchantNameNormalizer를 신규 계좌 변환·TX 규칙 생성·탐지에 연결하고
> BANK_TRANSACTION mappingVersion을 2로 올렸다. 1.0.0/기존 행은 보존한다.
> 아래 발견 당시 설명은 역사이며 규칙 미정 상태는 해소됐다. 실제 HTTP·Twin 인수 완료 여부는 후속 검증 기록을 따른다.


| | |
| --- | --- |
| 성격 | 규칙 부재. **이미 구현된 기능이 동작하지 않는다** |
| 막히는 작업 | 반복 후보 탐지 (FR-NORM-004~007) 의 실질 동작 |
| 결정권자 | 박상은 (BE-012 분류 규칙) + 김민서 |
| 발견 | BE-013 `BankTransactionNormalizer` 구현 중 (2026-09-15) |
| **결정** | **최소 무손실 정규화 v1(NFKC · 앞뒤 공백 제거 · 연속 공백 축약)을 공용 유틸 한 곳에 두고, 변환·TX-02 규칙 생성·탐지가 같은 함수를 부른다. 소급 백필은 하지 않는다 (2026-09-17, S15P21A308-449).** 강한 규칙은 과결합이 `ux_classification_rule_active_merchant` 유니크 충돌로 나타나고 되돌리려면 저장된 규칙 문자열까지 고쳐야 한다. **규칙만으로는 일괄 적용이 살아나지 않는다** — 계좌 어댑터가 `counterparty_name` 자체를 `null` 로 준다 (FR-DATA-006). **MOCK 시드는 `counterpartyName` 을 채운 `seedVersion` 1.1.0 으로 진행하고 1.0.0 은 보존한다.** 실 금융망 경로는 적요 추출 여부에 달려 있어 범위 밖이다 |

`field-mapping §3.2` 는 이 컬럼의 정규화 규칙을 BE-013 범위로 적고 있었는데,
**규칙 자체가 어디에도 정의된 적이 없다.** 서비스 전체에 상대방명 정규화 함수가 없고,
`MerchantRule.matchesMerchant` 는 정규화된 이름을 받아 `contains` 로 볼 뿐이다.

임의 규칙을 지어 넣으면 `classification_rule.merchant_name_normalized` 와 매칭 기준이
어긋난다. 같은 문자열이 양쪽에서 나와야 하므로 사용자 규칙을 만드는 쪽이 정해야 한다.
그래서 이번 구현은 `null` 로 둔다.

**대가가 있다.** `pattern/` 의 `CashFlowSample.eligibleForDetection()` 이 상대방명 없는 행을
제외하므로, **계좌 거래만 있는 사업장은 반복 후보가 하나도 만들어지지 않는다.** 탐지 코드는
이미 구현돼 있고 테스트도 통과하는데, 입력이 전부 걸러져 결과가 빈다. 값 부재로 기능이
멈추는 것이라 "아직 안 만든 것" 과 구분해 적는다.

FR-NORM-005(임대료·급여·구독 후보 제시)와 그 위의 Twin 반복 흐름이 같이 비게 된다.

**소비자가 하나 더 있다 (2026-09-15 · BE-012 머지 후).**
BE-012 의 `ClassificationScopeReader` 가 "같은 거래처 일괄 적용" 대상을 이 컬럼으로 찾는다.

```sql
WHERE business_id = :businessId AND store_id = :storeId
  AND (:bulk = false AND cash_flow_event_id = :baseId
       OR :bulk = true
          AND counterparty_name_normalized = :counterparty
          AND direction = :direction)
```

```java
boolean bulk = scope.isBulk() && base.counterparty() != null && !base.counterparty().isBlank();
```

계좌 거래는 이 값이 `null` 이라 `bulk` 가 `false` 로 떨어지고 **단건만 바뀐다.**
예외도 오류도 나지 않는다 — TX-02 의 일괄 적용(FR-NORM-010)이 계좌 거래에서 조용히
동작하지 않을 뿐이다. BE-012 의 V8 이 만든
`ix_cash_flow_event_store_merchant (store_id, counterparty_name_normalized, direction)` 도
계좌 거래에 대해서는 비어 있는 축을 탄다.

**규칙 결정을 서두르지 않는다.** BE-012 가 `classification_rule.merchant_name_normalized` 를
어떻게 만드는지 보고 맞춰야 같은 문자열이 양쪽에서 나온다. 한쪽이 먼저 규칙을 정하면
두 값이 영영 어긋난다.

- 결정할 것: 정규화 규칙 (대소문자·공백·괄호·이체 접두 처리). 규칙이 정해지면 이미 쌓인
  이벤트의 소급 적용 여부도 함께 정해야 한다
- 기한: 반복 탐지를 화면에 붙이기 전

### OI-052 · `record_status = NORMALIZED` 의 뜻이 소스마다 다르다

| | |
| --- | --- |
| 성격 | 상태값 의미 불일치 |
| 막히는 작업 | 없음 — 각 경로는 정상 동작한다 |
| 결정권자 | 김민서 + POS·정산 Import 담당 |
| 발견 | BE-013 착수 조사 (2026-09-15) |

| 경로 | 삽입 시 `record_status` | `cash_flow_event` 생성 |
| --- | --- | --- |
| 계좌 (BE-013 이후) | `RECEIVED` → 변환 후 `NORMALIZED` | 만든다 |
| POS 파일 (BE-007) | 처음부터 `NORMALIZED` | 만들지 않는다 — `pos_daily_sales` 까지만 |
| 배달 정산 (BE-009) | 처음부터 `NORMALIZED` | 만들지 않는다 — `delivery_statement_row` 까지만 |

파일 경로의 `NORMALIZED` 는 "자기 소스 테이블로 파싱했다" 는 뜻이고, 계좌 경로의
`NORMALIZED` 는 "공통 이벤트로 변환했다" 는 뜻이다. 같은 값이 두 가지를 가리킨다.

**2026-09-15 정정 두 가지.**

1. 앞서 배달 정산이 `settlement_expectation` 에 쓴다고 적었는데 틀렸다. 그 테이블에
   INSERT 하는 코드는 서비스 전체에 없다. BE-009 가 쓰는 것은 `delivery_statement_row` 다.
2. `settlement_expectation.cash_flow_event_id` 는 NOT NULL 이라 정산 예정 1건마다
   `cash_flow_event` 를 먼저 만들어야 한다 (field-mapping §8.1). 즉 그 테이블은
   현금흐름 없이는 채울 수 없고, 현재 배달 명세로는 그 현금흐름을 만들 근거가 없다 (OI-055).

**판정 기준은 확정했다 (BE-013).** `record_status` 로 "변환됐는가" 를 판정하지 않는다.
`cash_flow_event` 존재 여부가 정본이고, POS 정규화 스윕이 그 기준으로 대상을 찾는다
(`PendingPosNormalizationReader`). BE-009 계약도 같은 말을 한다 —
"`record_status=NORMALIZED` 는 명세 형태로 해석해 저장했다는 의미다. 이 상태만 보고
현금흐름/Twin 입력으로 사용하면 안 된다."

남은 것은 **값의 의미를 통일할지**다. 파일 경로가 `RECEIVED` 로 시작하도록 바꾸면 세 경로가
같은 뜻을 쓰게 되지만, 이미 쌓인 행의 상태를 고쳐야 하고 BE-009 계약의 문장도 바뀐다.
판정에 쓰지 않기로 한 이상 급하지 않다.

**네 번째 값이 생겼다 (2026-09-16 · S15P21A308-265 / BE-014).**
변환기가 거부한 원본을 `record_status = 'FAILED'` 로 전이한다. 티켓의 처리·권한·예외가
"변환 실패 원본은 오류 상태로 보존한다" 인데 그때까지 그 값을 쓰는 코드가 서비스 전체에
없었다 — 실패 행은 `RECEIVED` 로 남고 사유는 로그에만 있었다.

| 경로 | 삽입 시 | 변환 성공 | 변환 거부 |
| --- | --- | --- | --- |
| 계좌 | `RECEIVED` | `NORMALIZED` | **`FAILED`** |
| POS 파일 | `NORMALIZED` | `NORMALIZED` (그대로) | **`FAILED`** |
| 배달 정산 | `NORMALIZED` | 변환 경로 없음 (OI-055) | 해당 없음 |

**이 값이 재시도를 멈추지 않는다.** 이 OI 가 이미 확정한 것 — 판정 기준은 `record_status` 가
아니라 `cash_flow_event` 부재다 — 가 그대로 적용된다. 스윕은 `FAILED` 행도 계속 집어가고,
다음에 성공하면 `NORMALIZED` 로 올라간다. `markNormalized` 의 조건이 그래서
`record_status IN ('RECEIVED','FAILED')` 다.

POS 파일 원본이 `NORMALIZED` → `FAILED` 로 내려가는 것이 이 OI 의 의미 불일치를 한 겹
늘린다. 그 경로에서 `NORMALIZED` 는 "명세 형태로 파싱했다" 는 뜻이고 그 사실은 여전히
참인데 값은 `FAILED` 가 된다. 그래도 그렇게 한 이유는 실제로 거부되는 경우가 그 경로에
있기 때문이다 — field-mapping §7.1 의 "순매출이 음수인 날". `RECEIVED` 만 허용하면 그
경우를 놓친다. 파싱 결과는 `pos_daily_sales` 행이 말한다.

**값의 의미를 통일할지는 여전히 미결이다.** BE-014 가 그것을 정하지 않았다. 통일한다면
`FAILED` 가 "변환 실패" 하나를 뜻하게 되므로 지금 쓰는 방식과 어긋나지 않는다.

사유는 담지 않았다. `source_record` 에 `failure_reason` 컬럼을 더하는 것은 사유 형식을
계약으로 만드는 일이고, 그 결정은 이 티켓 범위 밖이다 (field-mapping §0.3).

### OI-051 · `Direction` enum 이 세 곳에 흩어질 수 있다

| | |
| --- | --- |
| 성격 | 중복 정의 |
| 막히는 작업 | 없음 |
| 결정권자 | 김민서 |
| 발견 | BE-013 착수 조사 (2026-09-15) |

```
integration/domain/Direction   IN, OUT   — "cash_flow_event.direction"
pattern/domain/Direction       IN, OUT   — "financial.cash_flow_event.direction 과 같은 값"
```

둘 다 같은 컬럼을 가리키고 값이 같다. BE-013 은 세 번째를 만들지 않고
`integration/domain/Direction` 을 쓴다 — 변환 입력인 `NormalizedTransaction` 이 이미 그것을
들고 있어 변환이 없다.

합치는 것은 미뤘다. `pattern/domain` 은 JPA·프레임워크 의존 금지가 ArchUnit 으로 강제돼
있어(`ArchitectureRulesTest`), 옮길 때 그 규칙을 깨지 않는지 확인이 필요하다.

### OI-050 · TX-01 의 `sourceId` 를 무엇으로 낼지 정해지지 않았다

| | |
| --- | --- |
| 성격 | 계약 공백 |
| 막히는 작업 | TX-01 구현 |
| 결정권자 | 박상은 (TX-01) |
| 발견 | BE-013 착수 조사 (2026-09-15) |
| **결정** | **`source_record.external_record_id` 를 그대로 내고 `sourceId` 를 필수 `O` → `X` 로 내린다 (2026-09-17, S15P21A308-449).** `public_id` 신설은 마이그레이션·백필·`PublicId.Prefix` 5개 복제본 갱신을 부르고, 어느 안을 골라도 값이 항상 채워지지는 않는다 — `cash_flow_event.source_record_id` NULL 허용, 원본 없는 이벤트, `external_record_id` 가 빈 파일 원본. 형식 예외는 `common.md` 식별자 절에 적었다. **공개 식별자 전환은 의미 변경이라 OI-063 으로 분리한다** |

TX-01 의 `sourceId` 는 필수 응답 필드이고 예시가 `txn_88213` 인데,
`source_record` 에 `public_id` 컬럼이 없다.

| 후보 | 문제 |
| --- | --- |
| `external_record_id` | 제공자 거래 ID 가 그대로 나간다. 계좌번호는 아니지만 제공자 내부 식별자다 |
| `source_record_id` (내부 PK) | 공통 규약이 내부 PK 노출을 금지한다 |
| `source_record.public_id` 신설 | 마이그레이션. 다른 기능의 원본 행에도 영향 |

저장 쪽은 `cash_flow_event.source_record_id` FK 로 되짚어갈 수 있어 FR-NORM-001 완료 기준은
충족한다. 표현층 값만 미정이다.

### OI-049 · TX-01 응답 어휘와 `cash_flow_event` 저장 어휘가 다르다

| | |
| --- | --- |
| 성격 | 계약 ↔ DDL 불일치 |
| 막히는 작업 | TX-01 구현 (일부는 변환으로 해소 가능) |
| 결정권자 | 박상은 (TX-01) + DDL 소유자 |
| 발견 | BE-013 착수 조사 (2026-09-15) |
| **결정** | **응답 어휘에 `UNCLASSIFIED` 를 더하고, TX-01 조회 변환 한 곳이 저장 어휘 두 갈래를 모두 읽는다 (2026-09-17, S15P21A308-449).** 계좌 원본이 변환 직후 전부 미분류라 응답값이 없으면 목록 응답 자체가 성립하지 않는다. **저장 어휘 통일·`CHECK` 추가·엔티티 enum 복귀는 이 결정에 포함되지 않는다** — 그것만으로는 TX-01 이 풀리지 않아 분리했다 |

| 필드 | TX-01 | V1 DDL 주석 |
| --- | --- | --- |
| `eventType` | `SALES` `SETTLEMENT` `EXPENSE` `TRANSFER` | `BANK_TRANSACTION` `POS_SALE` `SETTLEMENT` `PAYROLL` `RENT` `UTILITY` `MATERIAL` `LOAN_REPAYMENT` `TAX` `EQUIPMENT` `INTERNAL_TRANSFER` `OWNER_INJECTION` `OWNER_WITHDRAWAL` `USER_PLANNED` |
| `sourceType` | `BANK_ACCOUNT` `POS` `CARD_SETTLEMENT` `DELIVERY_SETTLEMENT` `USER_INPUT` | `BANK` `POS` `SETTLEMENT_FILE` `LOAN` `USER` `SCENARIO` |
| `classificationSource` | `USER_INPUT` `MERCHANT_RULE` `AI_INTERPRETED` `FINANCIAL_DATA` | `USER` `RULE` `AI` `UNCLASSIFIED` |

앞의 둘은 다대일 변환으로 덮을 수 있다. BE-013 은 DDL 주석을 정본으로 저장하고
대응표를 [`tx.md` 저장 계약 §3](../api-spec/endpoints/tx.md)에 적었다.

**`classificationSource` 는 변환이 성립하지 않는다.** 저장의 `UNCLASSIFIED` 에 해당하는
응답값이 없는데, 계좌 원본은 변환 직후 전부 미분류다 (FR-NORM-009). 임의로 다른 값에
끼워 맞추지 않았다 — 분류하지 않은 것을 분류했다고 말하는 셈이 된다.

- 결정할 것: TX-01 에 미분류 값을 더할지, DDL 주석을 계약 어휘로 맞출지
- 기한: TX-01 착수 전

**이미 코드에 들어와 있다 (2026-09-15 확인).**
`SettlementAssumptionServiceTest` 의 픽스처가 `cash_flow_event` 에
`classification_source = 'USER_INPUT'`, `review_status = 'CONFIRMED'` 를 넣는다.
둘 다 DDL 주석의 허용값이 아니다 (`USER/RULE/AI/UNCLASSIFIED`,
`NONE/NEEDS_REVIEW/REVIEWED`). 저장에 계약 어휘를 쓴 것이다.

**아무도 막지 않는다.** 두 컬럼에는 CHECK 제약이 없다. `direction` 과 `amount` 에는 있지만
(`cash_flow_event_direction_ck`, `cash_flow_event_amount_ck`) 이 둘은 컬럼 주석만 있다.
그래서 어휘가 어긋난 값이 조용히 들어간다.

**운영 코드에서 실제로 갈렸다 (2026-09-15 · BE-012 머지 후).**
BE-012 의 `TransactionClassificationWriter` 가 분류 확정 시
`classification_source = 'USER_INPUT'` 을 `cash_flow_event` 에 UPDATE 한다. 계약 어휘다.
BE-013 의 변환은 같은 컬럼에 `UNCLASSIFIED` 를 쓴다. DDL 어휘다.
한 컬럼에 두 어휘가 섞이고, CHECK 제약이 없어 DB 도 막지 않는다.

**그래서 BE-013 의 엔티티 매핑을 임시로 바꿨다.**
`CashFlowEventEntity` 는 `classification_source` 와 `review_status` 를 원래
`@Enumerated(EnumType.STRING)` 으로 매핑했는데, 그러면 BE-012 가 분류한 행을 읽을 때
Hibernate 가 enum 변환에서 던진다 — 한 건이 아니라 그 행을 포함하는 조회 전체가 실패한다.
정상적으로 쓰인 행을 읽는 것이 터지는 것이라 두 컬럼만 `String` 으로 내렸다.
필드 주석에 임시 조치라고 적어 뒀다. 쓰기 쪽 검증(`NormalizedCashFlow`)은 그대로다.

- 함께 결정할 것 (셋을 같이 처리해야 한다)
  1. 어휘를 하나로 정한다 — 저장을 DDL 주석에 맞출지, DDL 주석을 계약에 맞출지
  2. 두 컬럼에 CHECK 제약을 더한다. 제약이 없으면 같은 일이 다음 기능에서 또 일어난다
  3. **`CashFlowEventEntity` 의 `String` 매핑을 enum 으로 되돌린다.** 위 둘이 끝나야
     안전하다. 되돌리지 않으면 임시 조치가 설계처럼 굳는다

**세 번째 쓰는 쪽이 생겼다 (2026-09-16 · S15P21A308-242 / BE-011).**
사용자 등록 예정 현금흐름(`TX-07`)이 `classification_source = 'USER_INPUT'` 을 넣는다.
계약 어휘 쪽을 골랐고, 근거는 **BE-019 의 입력 지문**이다 —
`TwinInputStateReader` 가 `WHERE e.classification_source = 'USER_INPUT'` 로 사용자 교정을
센다. DDL 어휘인 `USER` 로 넣으면 사용자가 등록한 예정이 Twin 변경 감지에서 빠진다.

이로써 한 컬럼에 어휘가 둘 섞인 상태에서 **쓰는 코드가 셋**이 됐다.

| 쓰는 곳 | 값 | 어휘 |
| --- | --- | --- |
| BE-013 변환 (`BankTransactionNormalizer` 등) | `UNCLASSIFIED` | DDL |
| BE-012 분류 확정 (`TransactionClassificationWriter`) | `USER_INPUT` | 계약 |
| **BE-011 예정 등록 (`PlannedCashFlowRepository`)** | **`USER_INPUT`** | **계약** |

`transaction/domain/ClassificationSource` 의 `USER`·`RULE`·`AI` 는 **어디서도 쓰이지
않는다.** enum 은 있는데 그 값으로 저장되는 행이 없다.

BE-011 이 이 OI 를 닫지 않은 이유는 위 세 결정이 함께 가야 하기 때문이다 — 어휘를 정하고,
CHECK 제약을 더하고, 엔티티 매핑을 되돌리는 것이 한 묶음이다. 그중 둘이 마이그레이션이라
2 SP 티켓이 낼 판단이 아니다. 대신 쓰는 쪽을 늘리면서 무엇을 왜 골랐는지 여기 적는다.

### OI-048 · Outbox 발행이 블록하면 수집 스윕·lease 회수가 같이 멈춘다 (**353 로컬 수정·장애 주입 검증, 배포 미검증**)

> **2026-09-17 S15P21A308-266 / BE-016 보완.** 353 이 풀을 다섯으로 나눴지만 **셋이 아직
> 기본 풀에 남아 있다.** 직접 세어 확인했다 — 전용 풀로 나간 것은
> `OutboxPublishScheduler`(`financialOutboxScheduler`) ·
> `QueuedSyncDispatchScheduler`(`financialSyncScheduler`) ·
> `SyncLeaseRecoveryScheduler`(`financialRecoveryScheduler`) ·
> `TwinRefreshScheduler`(`financialTwinScheduler`) 넷이고, 기본 풀(`taskScheduler`)에 남은
> 것이 `SettlementExpectationScheduler` · `CashFlowNormalizationScheduler` ·
> `TwinBuildRecoveryScheduler` 셋이다. 전부 `poolSize = 1` 이다.
>
> BE-016 의 `SettlementMatchScheduler` 가 **기본 풀의 네 번째**로 들어온다. 전용 풀을 만들지
> 않은 이유는 `SchedulingConfig` 가 공용 설정이고 353 이 정한 분리 기준이 "외부 수집·Kafka
> 대기가 복구·정규화를 점유하지 않게" 인데 정산 계열 스윕이 그 보호 대상이 아니어서다.
>
> **표현 정정.** `SettlementExpectationScheduler` javadoc 이 "세 번째 스윕이 같은 슬롯" 이라
> 적고 있었는데 353 이후로는 전체의 세 번째가 아니라 **기본 풀의 세 번째**다. 그 javadoc 을
> 같이 고쳤다.

2026-09-16 S15P21A308-353 / INF-006-1, NFR-015·016: Financial 내부의 Outbox 발행·금융 수집·lease 복구를 각각 전용 스케줄러로 분리하고 파일 정규화는 별도 기본 스케줄러를 쓴다.
실제 Spring 스케줄러에 Outbox/수집 대기를 주입한 2개 검사에서 복구·정규화·나머지 작업의 실행을 확인했다.
기존 프로파일 활성 조건·주기·서비스 경계는 유지한다. 아래는 최초 발견 기록이며 배포 환경 장애 검증은 별도로 필요하다.
[Spec](../specs/2026-09-16-external-failure-isolation-inf006-1.md) · [검증](../reviews/2026-09-16-external-failure-isolation-verification.md).

| | |
| --- | --- |
| 성격 | 운영 위험. BE-004-2 범위 밖이지만 그 스케줄러가 피해자다 |
| 막히는 작업 | 없음 — 정상 상태에서는 드러나지 않는다 |
| 결정권자 | 공용 설정(`application.yml`) 소유자 + Outbox 담당 |
| 발견 | BE-004-2 로컬 구동 확인 (2026-09-15) |

**증상** — `financial-batch` 가 살아 있는데 `QUEUED` Job 이 40초(스윕 주기의 4배) 동안
집히지 않았다. 스케줄러가 등록돼 있고 직전 Job 은 정상 처리한 상태에서다.

**원인 사슬**

```
Kafka 토픽이 없거나 브로커가 느리다
  → OutboxPublishScheduler 가 메타데이터를 60초 대기하며 블록
     TimeoutException: Topic FINANCIAL_SYNC_REQUESTED not present in metadata after 60000 ms
  → @Scheduled 기본 풀이 1스레드 (pool size 설정이 어디에도 없다)
  → QueuedSyncDispatchScheduler·SyncLeaseRecoveryScheduler 가 실행 슬롯을 못 얻는다
```

토픽을 만들자 즉시 해소됐다. **재현 조건은 "Outbox 발행이 오래 걸리는 것" 이지 토픽 부재가
아니다** — 브로커가 느리거나 죽어도 같은 일이 난다.

**왜 심각한가** — 수집이 늦어지는 것보다 **lease 회수가 멈추는 쪽**이 나쁘다.
죽은 워커가 잡은 소스는 `sync_job_one_running_per_source_uq` 때문에 다음 Job 을 못 잡는데,
회수 스케줄러가 굶으면 그 소스가 계속 막힌다. 수집 지연이 회수 지연을 낳고 회수 지연이
수집 정지를 낳는다.

**선택지**

| 안 | 내용 | 비용 |
| --- | --- | --- |
| A | `spring.task.scheduling.pool.size` 를 올린다 | 가장 작다. 다만 `application.yml` 이 4개 서비스 공용이라 값 결정에 합의가 필요하다 |
| B | 수집 스케줄러 둘에 전용 `TaskScheduler` 를 준다 | 격리가 확실하다. 스케줄러가 늘 때마다 같은 판단을 반복하게 된다 |
| C | Outbox 발행 타임아웃을 줄인다 | 근본에 가깝다. 기존 코드라 그쪽 담당의 판단이 필요하다 |

**BE-004-2 에서 고치지 않았다.** `application.yml` 은 공용이고 Outbox 타임아웃은 남의 코드다.

**테스트로는 못 잡는다** — 테스트는 스케줄러를 끄고(`apseogage.sync.scheduler.enabled` 미설정)
Kafka 도 띄우지 않는다. 1271건 통과 뒤 로컬 구동에서야 드러났다.

### OI-045 · "현재 현금 합계 = 계좌 잔액 합계" 를 갱신하는 코드가 아직 없다 (**BE-004-2 완료 기준**)

> **닫힘 (2026-09-15, S15P21A308-258 / BE-018).** 쓰는 코드가 생겼다.
> `twin/application/TwinVersionWriter` 가 `CashBalanceReader` 로 소유 확인된
> (`verification_status='VERIFIED'`) 현금성 계좌 잔액을 합산해
> `financial_twin_version.current_cash_balance` 에 넣는다. 합계와 계좌별 구성 내역을 같이
> 만들어 둘이 어긋날 수 없게 했다 (FR-DATA-019 인수조건).
>
> **BE-004-2 완료 기준은 이것으로 충족된다** — "현재 현금 합계가 계좌별 잔액 합계와 원
> 단위까지 일치" 하는 코드가 생겼고 `TwinVersionWriterTest` 가 고정한다. 다만 Twin 버전을
> *언제* 만들지(무엇이 새 버전을 촉발하는지)는 BE-019 범위라 지금은 명시적 호출뿐이고
> 스케줄러가 없다. 운영에서 값이 자동으로 최신화되려면 BE-019 가 필요하다.

| | |
| --- | --- |
| 성격 | 담당 공백. BE-004-2 범위 밖이지만 그 완료 기준이다 |
| 막히는 작업 | BE-004-2 완료 판정 |
| 결정권자 | 김민서 (TWIN-01~06 담당과 동일인) |
| 발견 | BE-004-2 4단계에서 완료 기준을 되짚다가 (2026-09-14) |

BE-004-2 완료 기준 중 "현재 현금 합계가 계좌별 잔액 합계와 원 단위까지 일치" 를
**어느 코드도 수행하지 않는다.**

| | |
| --- | --- |
| 합계가 사는 자리 | `financial_twin_version.current_cash_balance` |
| 읽는 코드 | `FinancialContextReader` · `TwinReadTool` · `MetricAssembler` — **읽기만 한다** |
| 쓰는 코드 | **없다.** `financial/twin/` 은 `.gitkeep` 뿐이다 |
| 담당 | TWIN-01~06 (BE-013 이후). 김민서 |
| 선행 장애물 | **OI-040** — `financial_twin.store_id` 가 `NOT NULL` 이라 매장 없는 계좌의 Twin 을 만들 수 없다 |

즉 SYNC-01(BE-004-2)이 만든 계좌 잔액은 정확한데, 그것을 합산해 Twin 버전에 넣는 쪽이
아직 없다. **BE-004-2 범위에서 이 기준을 충족시킬 수 없다** — 다른 기능의 테이블에 쓰게 되고
`twin/README.md` 가 선언한 소유 경계를 넘는다.

**부분 수집일 때 일치가 깨지는가 — 아니다.** 잔액은 거래 조회가 아니라 **계좌 목록 응답**에서
온다 (`NormalizedAccount.currentBalance`). 거래가 잘려도(`PARTIAL`) 잔액은 그 시점의 정확한
값이다.

**깨지는 경우는 따로 있다.**

- 계좌 목록 조회 자체가 실패하면 그 소스의 모든 계좌에 `recordBalance` 가 돌지 않아
  `financial_account.current_balance` 가 **직전 값으로 남는다**
- 저장된 계좌가 제공자 목록에서 사라지면 그 계좌만 갱신되지 않는다

두 경우 모두 `financial_account.last_synced_at` 이 멈춰 있어 **판별은 가능하다.**
합계를 만드는 쪽이 그 시각을 함께 봐야 "지금 일치" 인지 "과거 값들의 합" 인지 구분할 수 있다.

### OI-044 · 수집 스케줄러가 v53 표의 "Scheduler 는 api" 와 달리 batch 에 있다 (**되돌리지 말 것**)

| | |
| --- | --- |
| 성격 | 문서-코드 불일치 기록. 결정은 끝났다 |
| 결정권자 | 김민서 — **확정 2026-09-14** |
| 근거 | `application-batch.yml`, `QueuedSyncDispatchScheduler`, `SyncLeaseRecoveryScheduler` |

아키텍처 v53 은 배포 단위 책임을 이렇게 나눈다 (docker-compose 주석 · `application-{api,batch}.yml`).

| | 책임 |
| --- | --- |
| api | 조회 API · Sync Job 접수 · **Scheduler** · Flyway · `FINANCIAL_SYNC_REQUESTED` 발행 |
| batch | `FINANCIAL_SYNC_REQUESTED` 소비 · **수집**·정규화 · Twin 갱신 · Outbox 발행 |

**SYNC-01 의 수집 스윕과 리스 회수는 batch 에만 켠다.** 표의 "Scheduler 는 api" 와 어긋나 보인다.

**그렇게 한 이유** — 같은 표가 **수집을 batch 에 배정**했고, 스윕은 수집을 시작시키는 장치다.
api 에 두면 api 가 제공자를 직접 호출하게 되어 표의 실질(누가 외부를 호출하고 누가 오래 도는가)이
깨진다. 표의 "Scheduler" 항목은 Outbox 발행 스케줄러를 가리키는 것으로 읽히는데,
**실제로 그 스케줄러조차 batch 에 있다** — `application-api.yml` 이 api 쪽을 명시적으로 끈다.
즉 표의 그 칸은 이미 코드와 다르다.

**Kafka 를 쓰지 않는 것도 표와 다르다.** 표는 batch 가 `FINANCIAL_SYNC_REQUESTED` 를 소비한다고
적었지만 SYNC-01 은 `@Scheduled` 스윕만 쓴다 — 수집 Job 은 초 단위 반응이 필요 없고
Outbox→Kafka 경로를 하나 더 만들면 실패 모드가 는다. 이벤트는 발행하되 **알림용**이고
실행 신호가 아니다 (`sync/README.md`).

**다음 사람에게** — 이 불일치는 버그가 아니다. 되돌리기 전에 이 항목을 읽어라.
v53 표를 고칠 기회가 있으면 "Scheduler 는 api" 를 "HTTP 접수는 api · 주기 작업은 batch" 로
바꾸는 것이 실제와 맞는다.

### OI-043 · 부분 수집 Job 이 `SUCCEEDED` 라 화면에서 "완료" 로 읽힌다 (**4단계에서 결정**)

| | |
| --- | --- |
| 성격 | 표시 계약 공백 |
| 막히는 작업 | 없음 — 저장은 정확하다 |
| 결정권자 | 김민서 |
| 발견 | BE-004-2 `SyncJobWorker` 착수 승인 과정 (2026-09-14) |

불완전 수집은 `sync_job.status = SUCCEEDED` 로 끝난다. Job 이 할 수 있는 일은 끝냈고,
`FAILED` 로 두면 DS-01 의 `collectionGaps[CONNECTION_FAILED]` 가 실제로 받아온 구간까지
실패로 칠하기 때문이다 (BE-004-2 결정 2).

**그런데 화면은 `SUCCEEDED` 를 "완료" 로 읽는다.** 실제 상태는
`data_source.connection_status = PARTIAL` 과 `sync_job.stage_progress` 에 있고,
Job 상태만 보는 폴링 화면은 그것을 모른다.

형제 집계(`SyncJobStatus.aggregate`)도 같은 문제를 갖는다 — 형제 전부가 `SUCCEEDED` 면
집계도 `SUCCEEDED` 지만 그중 일부는 부분 수집일 수 있다.

**결정 (2026-09-14, 4단계) — 계약을 건드리지 않고 내부 뷰에 싣는다.**

`/internal/sync-jobs/{jobId}` 는 Financial 소유 내부 API 라 JOB-01 계약과 무관하다.
거기에 다음을 실었다.

- `partial` — 종료됐지만 일부만 확보한 형제가 있는가
- `sources[].partial` · `sources[].errorCode` · `sources[].retriable` — 소스별 내역

**공개 노출 여부는 JOB-01 소유자(최태선)가 정한다.** 필드는 이미 있으므로 gateway 가
매핑할지 말지 고르면 되고, 우리가 계약 변경을 요청할 필요가 없다.

**그리고 오늘 당장은 화면이 이미 답을 갖고 있다** — DS-01 이 `connection_status = PARTIAL` 과
`collectionGaps` 를 낸다. 폴링 화면이 DS-01 을 함께 읽으면 계약 변경 없이 해결된다.

**남은 약한 고리** — `partial` 판정이 `stage_progress` JSONB 파싱에 의존한다. 컬럼 하나를
더하면 깔끔하지만, 이 값을 실제로 쓰는 곳이 생기기 전에 스키마를 늘리지 않기로 했다.
공개 노출이 확정되면 그때 컬럼으로 올리는 것을 재검토한다.

### OI-047 · 거래 조회를 구간 분할하지 않는다 — **리스 TTL 하한을 규정한다**

| | |
| --- | --- |
| 성격 | Adapter 범위(INF-001). BE-004-2 는 막지 않는다 |
| 막히는 작업 | 없음. 단 리스 TTL 산정이 이 값에 걸린다 |
| 결정권자 | INF-001 담당 |
| 발견 | BE-004-2 `SyncJobWorker` 착수 전 확인 (2026-09-14) |

`SsafyFinancialAccountAdapter.fetchTransactions` 는 `startDate`~`endDate` 를 **한 번에**
호출한다. 즉 36개월 최초 수집도 계좌당 호출 1회다.

분할은 Adapter 책임이다 — 연결 기준 §1 이 "제공자별 조회 구간 제한은 **Adapter 에서
변환·분할**하고 경계 중복을 제거한다" 로 정해뒀다. capability-matrix §2.4 는 12개월 일괄
조회를 **10건 규모에서만** 확인했고 상한은 `UNKNOWN` 이다.

잘려서 오면 `TransactionSlice.partial` 이 잡고 워커가 `PARTIAL` 로 기록하므로 데이터가
조용히 틀어지지는 않는다. **다만 그 경우 36개월이 영원히 완전해지지 않는다** —
워터마크가 전진하지 않아 다음 증분도 같은 지점에서 같은 크기의 요청을 보낸다.

**리스 TTL 하한** — 분할되지 않은 단일 호출은 계좌 하나의 조회가 그만큼 오래 걸린다.
워커는 슬라이스(=계좌) 사이에서만 heartbeat 를 치므로, **한 계좌 조회가 리스 TTL 을 넘으면
살아 있는 워커가 회수당한다.**

버텨야 하는 구간은 **계좌 하나 처리 시간**이지 계좌 수를 곱한 값이 아니다
(2026-09-14 정정 — heartbeat 를 계좌마다 치기 때문이다).

```
TTL > max(계좌 목록 조회, 계좌 하나 처리) × 안전계수
```

현재 기본값은 **5분** (`apseogage.sync.lease-duration`). 계좌 하나 처리를 **60초로 추정**하고
안전계수 5 를 곱한 값이며 **실측이 아니다.**

**real 어댑터가 붙으면 36개월 단일 호출 소요를 실측해 TTL 을 다시 정한다.** 그때까지는
`SyncLeaseRecoveryScheduler` 가 남기는 `원인=LEASE_EXPIRED` 로그 빈도를 본다 —
그게 늘면 TTL 이 짧은 것이고, `원인=COLLECTION_FAILED` 가 늘면 제공자 쪽 문제다.
두 로그가 `attempt_no` 소모 원인을 갈라 주는 유일한 근거다.

### OI-046 · SYNC-01 이 조용히 제외한 소스를 응답이 말하지 않는다 (**presentation 단계에서 처리**)

| | |
| --- | --- |
| 성격 | 계약 공백. 구현은 SYNC-01 presentation 단계 |
| 막히는 작업 | 없음 — 접수·수집은 정상 동작한다 |
| 결정권자 | 김민서 |
| 발견 | BE-004-2 `SyncJobIntake` 구현 중 (2026-09-14) |

`SyncJobIntake` 는 두 종류의 소스를 대상에서 뺀다.

- `connection_status = DISCONNECTED` — `ConnectionStatus` 전이표에서 SYNC 사건 칸이 비어 있다
- `syncType = INCREMENTAL` 인데 `collection_end_at` 이 없는 소스 — 증분의 시작 지점이 없다.
  여기서 36개월을 대신 가져오면 사용자가 요청하지 않은 최초 수집이 조용히 돈다

**전부 제외되면 `422 NO_CONNECTED_DATA_SOURCE` 라 사용자가 안다. 문제는 일부만 제외될 때다** —
`202` 가 나가고 남은 소스만 수집되는데 응답 어디에도 빠진 소스가 없다. 사용자는 요청한 소스가
전부 수집된 줄 안다. DS-01 을 열어 `collectedTo` 를 하나씩 비교해야 알 수 있다.

`sync.md` 의 `202` 응답 Body 에는 `jobId`·`requestId`·`type`·`status`·`acceptedAt` 뿐이고
제외 목록을 담을 필드가 없다. 필드를 더할지(`skipped[]`), 아니면 제외가 하나라도 있으면
`422` 로 돌려보낼지 결정이 필요하다.

**후자는 쓰기 어렵다** — 계좌는 연결됐고 POS 는 아직 최초 수집 전인 사업장이 `INCREMENTAL` 을
부르면 아무것도 못 하게 된다. 그래서 현재 구현은 제외하고 진행하되 이 항목을 남긴다.

**부분 처리 (2026-09-14, presentation 단계)** — 제외 규칙 자체는 `sync.md §4.2` 에 명시했다.
이제 계약을 읽으면 무엇이 언제 빠지는지 알 수 있고, "몰랐다" 가 아니라 "알고 안 알린다" 가 됐다.

**응답 필드는 아직 없다.** 그건 공개 응답 본문을 바꾸는 일이라 Gateway·프런트와 함께 정해야
한다. 이 항목은 그때까지 열어 둔다.

### OI-040 · `financial_twin.store_id` 가 NOT NULL 인데 계좌는 매장이 없을 수 있다 — **BE-013 을 막는다**

> **닫힘 (2026-09-15, S15P21A308-258 / BE-018).**
> `V12__financial_twin_shared_store.sql` 이 `store_id` 를 NULL 허용으로 바꾸고 유니크를
> 부분 유니크 둘로 나눴다 — `store_id IS NOT NULL` 이면 `(store_id)`,
> `store_id IS NULL` 이면 `(business_id)`. 기획서 §77 "매장당 Twin 하나" 는 첫 인덱스가
> 그대로 지키고, 바뀐 것은 "매장이 없어도 된다" 뿐이다.
>
> **DDL 만 바꾸면 안 됐다.** 읽는 쪽 네 곳(`TwinVersionResolver`·`FinancialContextReader`·
> `TwinBasisReader`·`TwinReadTool`)의 조회 5개가 전부 `t.store_id = :storeId` 였다.
> PostgreSQL 에서 `NULL = NULL` 은 참이 아니라 공용 Twin 을 **조용히 못 찾는다** —
> 오류가 아니라 빈 결과라 눈에 띄지 않는다. 다섯 자리를
> `IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)` 로 함께 고쳤다.

| | |
| --- | --- |
| 성격 | **차단 요인.** BE-004 는 막지 않지만 Twin 버전 생성을 막는다 |
| 막히는 작업 | **BE-013 이후** (Financial Twin 생성·버전 관리) |
| 결정권자 | DDL 소유자 + Twin 담당 |
| 발견 | BE-004 완료 기준을 확인하다가 (2026-09-11) |

BE-004 의 완료 기준은 "현재 현금 합계가 계좌별 잔액 합계와 원 단위까지 일치" 다.
그 합계가 사는 자리는 `financial_twin_version.current_cash_balance` 이고, 그 행은
`financial_twin` 에 매달린다. 그런데

```
financial_twin.store_id   BIGINT NOT NULL     -- 매장이 반드시 있다
financial_account.store_id BIGINT NULL        -- "사업자 공용 계좌면 NULL" (컬럼 주석)
account_verification.store_id BIGINT NULL     -- 같은 주석
```

**사업자 공용 계좌만 연결한 사업장은 Twin 을 만들 수 없다.** `store_id` 에 넣을 값이 없다.

#### BE-004 에서는 어떻게 했나

Twin 버전 생성을 **범위 밖으로** 두고, 완료 기준은 `financial_account.current_balance` 합계로
검증한다 (2026-09-11 결정). BE-004 는 이 충돌에 닿지 않는다.

#### 정해야 하는 것

| 안 | 내용 |
| --- | --- |
| A | `financial_twin.store_id` 를 NULL 허용으로 (마이그레이션) |
| B | 사업장에 "기본 매장" 을 강제하고 공용 계좌를 거기 매단다 (Auth·Store 쪽 결정) |
| C | 공용 계좌만 있는 사업장은 Twin 을 만들지 않는다 (기능 제약을 받아들인다) |

어느 쪽이든 financial 밖 결정이 섞인다. **BE-013 착수 전에 정해야 한다.**

### OI-039 · DS-07 동시 시작은 계좌 단위 Redis 락으로 막는다 (**결정 2026-09-11, BE-004**)

| | |
| --- | --- |
| 성격 | 구현 결정 |
| 결정권자 | 김민서 — **확정** |
| 근거 | `datasource/application/VerificationStartLock.java`, `VerificationStartLockTest` |

`Idempotency-Key` 로는 막히지 않는다. 사용자가 새로고침하고 다시 누르면 키가 새로 만들어지고,
키가 다르면 `IdempotencyGuard` 는 서로 다른 요청으로 본다. **순차면 "유효한 PENDING 복원"
경로가 잡지만 동시면 둘 다 통과해 `openAccountAuth` 를 두 번 부른다.**

결과는 되돌릴 수 없다 — 사용자 계좌에 1원이 2건 남고 코드도 2개가 되어 어느 것을 넣어야
하는지 알 수 없게 된다. 취소 API 가 없다 (§2.9).

| 항목 | 값 | 근거 |
| --- | --- | --- |
| 키 | `av:start:{businessId}:{accountIdentityHash}` | 계좌 단위. 사업장을 넣어야 서로 다른 사업장이 같은 계좌를 확인할 때 서로 막지 않는다 |
| TTL | **30초** | `openAccountAuth` 호출이 겹치는 틈만 덮으면 된다. 10분으로 잡으면 제공자 오류로 실패한 사용자가 그동안 재시도하지 못한다 |
| 해제 | 성공·실패 무관 `finally`, Lua 조건부 삭제 | read timeout 60초가 TTL 30초를 넘길 수 있어, 단순 `DEL` 이면 남의 락을 지운다 |
| 충돌 응답 | **`409 BANK_ACCOUNT_VERIFICATION_IN_PROGRESS`** | `IDEMPOTENCY_KEY_REUSED` 재사용 안 함 — 그쪽은 "같은 키로 다른 내용", 여기는 "다른 키로 같은 계좌" 라 원인이 반대다 |
| Redis 장애 | **`503`** | DS-07 은 `Idempotency-Key` 필수라 이미 `IdempotencyGuard` 를 거친다. 새 SPOF 가 아니다 |

**락 획득 후 커밋 전 중단**은 순서를 뒤집어 없앴다 — `PENDING` 행을 **커밋한 뒤** 제공자를
부른다. 반대로 하면 1원이 나간 뒤 죽었을 때 그 사실을 아는 행이 없다.
남는 모호함(`provider_reference IS NULL`)은 복원 대상으로 삼는다 — 10분 대기가 1원 중복보다
싸기 때문이다 (`AccountVerificationAttemptTest$Restorable`).

### OI-038 · DS-08 재조회도 제공자 목록을 읽는다 — `bank_name` 컬럼을 두지 않기로 했다 (**결정 2026-09-11, BE-004**)

| | |
| --- | --- |
| 성격 | 구현 제약. 마이그레이션을 내지 않기로 한 판단 |
| 결정권자 | 김민서 — **확정** |
| 재검토 조건 | 아래 |

DS-08 응답의 `bankName` 이 계약상 필수인데 `account_verification` 에 은행 표시명 컬럼이 없다.
그래서 **이미 성공한 검증을 재조회할 때도** 제공자 목록을 읽는다. 계좌가 해지됐거나 제공자가
장애면 재조회가 실패한다.

#### 왜 컬럼을 추가하지 않았나

| 안 | 판단 |
| --- | --- |
| **현재** | 재조회 시 목록을 읽는다. 계좌가 사라졌으면 DS-02 도 어차피 실패하므로, 재조회만 성공시켜 봐야 다음 단계에서 막힌다 |
| `bank_name` 컬럼 추가(V3) | **Replay 경로만 이득이다.** 검증을 실제로 수행하는 경로는 `checkAuthCode` 에 계좌번호 원문이 필요해 어차피 목록을 읽어야 한다 (OI-037). 마이그레이션 값어치가 낮다 |

#### 대신 실패를 구분한다

원인마다 사용자가 할 행동이 다르다. 하나로 뭉치면 "인증은 됐는데 왜 안 되지" 만 보인다.

| 상황 | 응답 | 사용자 행동 |
| --- | --- | --- |
| 제공자 장애 | `502 EXTERNAL_PROVIDER_UNAVAILABLE` | 기다렸다 다시 |
| 계좌 소실 | `404 BANK_ACCOUNT_NO_LONGER_AVAILABLE` | 처음부터 다시 |
| 확인 ID 없음 | `404 RESOURCE_NOT_FOUND` | 잘못된 접근 |

`BANK_ACCOUNT_NO_LONGER_AVAILABLE` 은 이 결정 때문에 새로 만든 코드다.
`RESOURCE_NOT_FOUND` 를 재사용하지 않았다 — `ds.md` DS-08 에서 그 코드는 이미
"확인 ID가 없거나 타 사업장" 이라는 다른 뜻으로 쓰인다.

> [!NOTE]
> **재검토 조건** — Replay(이미 성공한 검증 재조회) 호출이 잦아지면 다시 본다.
> 화면이 새로고침마다 DS-08 을 부르는 구조가 되면 제공자 호출이 그만큼 늘고,
> 그때는 `bank_name` 컬럼 한 칸이 외부 호출을 없애는 값어치를 갖는다.
> 현재 설계에서 Replay 는 예외 경로(뒤로 가기·중복 제출)라 빈도가 낮다고 보았다.

### OI-037 · DS-07 은 직접 입력 계좌를 받지 않는다 — **결정 (2026-09-11, BE-004)**

| | |
| --- | --- |
| 성격 | 구현 결정. 계약 위반 아님 |
| 결정권자 | 김민서 — **확정** |
| 영향 | DS-07 요청 본문의 `bankCode` + `accountNumber` 경로 |

`checkAuthCode`(DS-08)가 **계좌번호 원문을 다시 요구한다.** `account_verification` 에는
원문 컬럼이 없고(NFR-006) `external_account_id` 는 HMAC 이라 되돌릴 수 없다.
원문을 Redis 나 DB 에 보관하면 새는 경로가 하나 늘어난다.

그래서 **저장하지 않고 DS-08 시점에 제공자 계좌 목록을 다시 읽어** 같은 규칙으로
`account_identity_hash` 를 재계산해 그 계좌를 찾는다 (`ProviderAccountLocator`).
목록 조회는 읽기 전용이라 1원 입금 같은 부작용이 없다.

**부작용** — 제공자가 목록에 주지 않는 계좌는 소유 확인을 끝낼 수 없다. 따라서 DS-07 의
직접 입력 경로를 받지 않는다. `ds.md` DS-07 이 "**계좌 목록을 제공하지 않는 Adapter만**
`bankCode + accountNumber` 직접 입력을 허용한다" 고 적었고 SSAFY·MOCK 둘 다 목록을 주므로
계약 위반이 아니다.

> [!IMPORTANT]
> **목록을 주지 않는 Adapter 가 생기면 이 판단을 다시 봐야 한다.** 그때는 원문 보관 방식
> (암호화 컬럼 또는 TTL 캐시)을 승인받아야 하고, 그것이 곧 NFR-006 의 예외를 만드는 일이다.

### OI-036 · `account_identity_hash` 는 SHA-256 이다 — DDL 주석과 글자가 다르다 (**알고 둔 간격**, 2026-09-11)

| | |
| --- | --- |
| 성격 | 구현과 DDL 주석의 표현 차이. 성질은 유지된다 |
| 결정권자 | 김민서 — **확정**. DDL 소유자 확인 필요 없음(컬럼·제약 변경 없음) |
| 근거 | `integration/domain/AccountIdentity.java`, `AccountIdentityHashTest` |

DDL 주석은 "정규화한 provider/은행/계좌 식별값의 **서버 HMAC**" 이라고 적는다.
구현은 바깥 한 겹이 SHA-256 이다.

```
real: externalAccountId = HMAC_k(provider | 계좌번호)      ← AccountTokens
      identityHash      = SHA-256(provider | 은행 | 위 값)
mock: externalAccountId = Seed 픽스처 토큰                  ← 보호할 실계좌가 없다
```

**성질은 그대로다** — HMAC 을 SHA-256 이 감싸는 형태라 real 에서 계좌번호를 되찾으려면
여전히 키가 필요하다. 계좌번호가 16자리 숫자라 전수 탐색이 가능하다는 것이 `AccountTokens`
가 단순 해시를 쓰지 않은 이유인데, 여기 입력은 이미 Base64URL 32자 토큰이라 그 문제가 없다.

#### 왜 원문을 입력으로 쓰지 않았나

원문을 쓰려면 `AccountTokens` 빈이 필요하고, 그 객체는 `ACCOUNT_TOKEN_SECRET` 없이는
만들어지지 않는다. 그 비밀은 **real 금융 Adapter 에서만** 요구되고 mock 환경·테스트는
비워 두고 뜬다(`AdapterSelectionConfig`). 그런데 DS-07 은 mock 에서도 이 해시가 필요하다.

| 안 | 왜 안 골랐나 |
| --- | --- |
| `ACCOUNT_TOKEN_SECRET` 을 항상 필수로 | `application.yml` 에 기본값을 주면 real 경로의 `requireFilled` 가드("키 없으면 기동 실패", BE-003)가 무력해진다. 기본값이 채워진 것을 설정된 것으로 읽는다 |
| mock 전용 고정 키 폴백 | 설정 누락이 조용히 통과한다 |

**선택한 안**은 입력을 `externalAccountId` 로 바꾸는 것이다. 설정·기동이 바뀌지 않고
mock·real 규칙이 한 벌이 된다.

> [!NOTE]
> DDL 주석을 고치지 않는다. 적용된 V1 은 수정하지 않는 것이 이 저장소의 규칙이고,
> 주석 한 줄을 위해 마이그레이션을 내는 것은 비용이 크다. **이 문서가 그 간격의 기록이다.**

### OI-035 · 필수 헤더 누락 공통 처리 — **해소됨 (2026-09-11)**

`MissingRequestHeaderException` 공통 핸들러 부재는 Develop `1b4e733` 에서 해소됐다.
BE-003 의 우회 코드는 제거함.

> BE-003 은 `Idempotency-Key` 를 `required = false` 로 받고 직접 검사해 `400` 을 냈다 —
> 당시 `GlobalExceptionHandler` 에 그 핸들러가 없어 `required = true` 면 `500` 이 됐기
> 때문이다. `1b4e733` 이 5개 서비스에 핸들러를 넣고 `common.md` §7·§8 에 정책을 명문화해
> 우회가 불필요해졌다. `required = true` 로 되돌리고 검사 메서드를 지웠다.
>
> **엔드포인트 테스트는 남겼다.** 공통 핸들러가 그 예외를 다룬다는 것과 우리 엔드포인트에서
> 실제로 그 결과가 나온다는 것은 다른 문제다 — 누가 헤더를 선택 값으로 바꾸면 공통 핸들러는
> 그대로여도 계약이 깨진다.

### OI-034 · Redis 장애 시 DS-02·DS-04 는 `503` 이다 — **확정 (2026-09-10)**

| | |
| --- | --- |
| 결정권자 | 김민서 — **확정** |
| 상태 | **확정.** 재검토는 아래 조건이 갖춰질 때만 |

Redis 를 쓸 수 없으면 DS-02·DS-04 를 **`503 SERVICE_UNAVAILABLE` 로 거부**한다.
통과시키지 않는다.

#### 영향 범위

| 대상 | Redis 장애 시 |
| --- | --- |
| DS-02 연결 · DS-04 재연결 | **`503`** (`Retry-After` 는 `GlobalExceptionHandler` 가 붙인다) |
| DS-01 · DS-03 · DS-05 · DS-06 | **영향 없음** — Redis 를 쓰지 않는다 |
| 기존 기능 (Twin · AI · 거래) | **영향 없음** |

즉 "Redis 가 죽으면 앱이 멈춘다" 가 아니라 **"새 소스를 연결할 수 없다"** 다.
기존 사용자는 영향이 없고 온보딩만 막힌다.

#### 통과 정책을 택할 수 없었던 이유

계좌 경로는 {@code account_verification.used_at} 의 조건부 소비가 중복 생성을 구조적으로
막는다. 그런데 **`DS-02` + `LOAN` 에는 그 방어가 없다.**

```
data_source_public_id_uq       UNIQUE (public_id)            -- 매번 새 ULID라 방어 안 됨
data_source_pos_identity_uq    ... WHERE source_type = 'POS' -- POS 전용
loan_account_external_loan_uq  UNIQUE (data_source_id, ...)  -- data_source_id 가 다르면 통과
```

대출은 소유 확인을 요구하지 않아 소비할 검증행도 없다. 멱등성이 사라지면 **대출 소스가
중복 생성되고 부채 합계가 조용히 2배**가 된다 (FR-DATA-020 · BR-031 이 별도 보관하라는
그 숫자다). `adapterMode=MOCK` 이어도 `data_source` 행은 생기므로 같다.

조용히 틀린 금액보다 정직한 실패가 낫다 — `application.yml` 이 `ddl-auto: validate` 를
고른 것과 같은 판단이다.

경로별 분기(계좌는 통과, 대출은 거부)도 검토했으나 배제했다. 같은 장애가 요청마다 다르게
동작하는 것을 화면과 운영자에게 설명하는 비용이, 얻는 것("장애 중에도 계좌 연결은 된다")
보다 크다.

#### 함께 고정한 것

- **기동 시점에 Redis 를 확인하지 않는다.** `RedisOptionalBootTest` 가 컨테이너 없이 기동을
  검증한다 — 확인하면 프런트 작업만 하려는 팀원도 Redis 를 띄워야 앱이 뜬다
- Redis 장애를 `IdempotencyGuard` 밖으로 흘리지 않는다. 정책이 두 곳에 있으면 언젠가 달라진다
- 새 `ErrorCode` 를 만들지 않았다. 공통 §8.2 의 `SERVICE_UNAVAILABLE` 을 쓴다
- `IdempotencyGuardRedisFailureTest` 가 **닿을 수 없는 포트를 주입해 실제 장애를 재현**한다.
  mock 으로 확인하지 않는다 — 실제로 Spring 이 어떤 예외를 어느 계층으로 던지는지가
  곧 `500` 과 `503` 의 차이다

#### 재검토 조건

`data_source` 에 `idempotency_key` + 유니크 인덱스를 넣으면 대출 경로에도 DB 방어가 생겨
통과 정책을 다시 검토할 수 있다. **다만 마이그레이션이 필요하다** — BE-003 은 D-1 에서
마이그레이션 0개로 정했으므로 그 결정도 함께 되돌려야 한다.

### OI-033 · 사업장별 userKey — 2026-09-18 승인 구현, 실환경 확인 별도

S15P21A308-234 / BE-004 [승인 설계](../specs/2026-09-18-business-provider-credentials-be004.md)에 따라 Gateway가 Auth 권한 결과의 X-Business-Public-Id를 전달하고 Financial V27에 불변 바인딩을 저장한다. BusinessProviderCredentialResolver는 `{businessPublicId}@apseogage.local` 계정과 `financial:ssafy:userkey:v1:{businessPublicId}` Redis 캐시(1시간)를 사용한다. 캐시 만료 후 같은 계정을 재획득하며 전역 fallback은 금지한다. SingleTenantCredentialResolver와 결함을 고정하던 테스트를 교체했다. 기존 REAL 소스는 새 소유 확인 전 수집을 차단하고 과거 자료를 보존한다.

DS-02·04·06·07·08, SYNC-01과 수집 전용 상태 GET의 공개 Gateway 경로를 추가했다. 로컬 스텁 검증 범위이며 실제 금융망 계정 생성/1원 입금·공유환경 배포는 별도다. 계약 REVIEW를 유지한다.

2026-09-18 후속 리뷰 보완: 기존 Worker가 제공자 전체 계좌를 소스 아래 생성하던 문제를 `VerifiedSourceAccounts`로 제한했다. REAL 계좌 소스는 같은 사업장·소스에 소비된 VERIFIED 증명의 fingerprint와 일치하는 계좌 1개만 신규 생성·수집하고, 일치 계좌가 없거나 여러 개면 중단한다. 과거 다른 계좌 행은 보존하되 새 수집에서 제외한다. MOCK의 기존 Seed 계좌 집합은 유지한다. 이미 저장된 과거 중복 자료를 정리한 것은 아니다.

#### 아래는 2026-09-10~11 당시 차단 사유·결정 이력 (현재 구현 아님)

| | |
| --- | --- |
| 성격 | **차단 요인.** BE-003 은 막지 않지만 **BE-004 를 직접 막는다** |
| 기한 | **BE-004 착수 전** |
| 영향 | BE-004(DS-07·DS-08) · DS-06 · DS-02 의 REAL 경로 · OI-005 Q1(D)의 실행 |

> [!CAUTION]
> **BE-004 는 이것이 해소되기 전에 착수할 수 없다.**
>
> BE-003 은 `data_source` 행만 만들고 제공자 호출이 DS-06 하나뿐이어서 폴백으로 버틴다.
> 그런데 BE-004 는 **1원 인증을 실제로 실행**한다 —
> `startOwnershipVerification` · `confirmOwnershipVerification` 이 전부 `userKey` 로 나간다.
> 사업장별로 갈리지 않으면 **두 번째 사업장의 소유 확인이 첫 번째 사업장 계정으로 나가고,
> 그 결과 두 번째 사업장이 첫 번째의 계좌를 연결하게 된다.** 계좌 소유 확인의 의미가
> 사라지는 것이므로 폴백으로 넘길 수 없다.

OI-005 Q1 은 D(저장하지 않고 Redis 캐시 + 계정 API 재획득), OI-018 은
`userId = {businessPublicId}@apseogage.local` 로 확정됐다. **그런데 그 주소를 Financial 이
만들 수 없다.** Gateway 가 `X-Business-Id` 로 넘기는 것은 **내부 숫자 ID** 이고,
`core.business` 는 Auth 소유라 우리가 읽지 않는다 (CLAUDE.md §6).

#### BE-004 진행 결정 (2026-09-11) — **차단 해제가 아니다**

> [!CAUTION]
> **이 항목은 해소되지 않았다.** BE-004 를 **사업장 1개 전제**로 진행하기로 결정했을 뿐이다.
> 위 `CAUTION` 의 근거는 그대로 유효하다 — 사업장이 2개가 되는 순간 두 번째 사업장이
> 첫 번째의 계좌를 본다.

결정한 것과 그에 따라 코드에 남긴 것:

| 남긴 것 | 무엇을 막는가 |
| --- | --- |
| `SingleTenantCredentialResolver` (구 `AdapterConfiguredCredentialResolver`) | 이름이 제약을 말한다. `singleTenant()` 로 사실을 값으로 노출하고 기동 시 `WARN` 을 남긴다 |
| `SingleTenantConstraintTest` | 지금 꽂힌 구현이 사업장을 구분하지 못함을 단언한다. 구현이 바뀌면 **컴파일 단계**에서 깨진다 |
| `MultiBusinessIsolationTest` | **현재 결함**을 단언한다 — 서로 다른 사업장이 같은 자격증명을 받는다. 해소되면 단언을 뒤집는다 |
| `ArchitectureRulesTest.dataSourceLayerGoesThroughTheCredentialResolver` | 호출부가 Adapter 구현을 직접 잡지 못하게 막는다. "resolver 하나만 갈아끼우면 된다" 는 전제를 지킨다 |
| `ProviderAccountLocator.credentialFor` | 자격증명 경유 지점을 하나로 모은다 |

해소 절차는 위 세 가지(① Gateway 헤더 ② `SsafyMemberClient` 빈 ③ Redis 캐시) 그대로이고,
해소한 사람은 `SingleTenantConstraintTest` 를 **삭제**하고 `MultiBusinessIsolationTest` 의
단언을 **뒤집으면** 된다. 두 파일 주석에 그 절차를 적어 두었다.

#### 현재 상태

`SingleTenantCredentialResolver` 가 `ProviderCredential.none()` 을 돌려준다.
빈 값이면 `SsafyHeaderFactory` 가 설정된 `SsafyUserKeyProvider` 로 폴백하므로 **동작은
지금까지와 정확히 같다** — 사용자 1명 전제(OI-005 안 A)다.

> [!WARNING]
> **다중 사업장이 되는 순간 두 번째 사업장이 첫 번째의 계좌를 본다.** 데이터 격리를
> `businessId` 로 코드에서 막아도, 제공자 호출 자체가 남의 계정으로 나간다.
> 그 전에 아래를 해결해야 한다.

#### 필요한 것 세 가지 — 누가 하는가

| # | 필요한 것 | 담당 | 판단 근거 |
| --- | --- | --- | --- |
| 1 | `businessId`(숫자) → `businessPublicId` 매핑 | **김민서 담당 아님.** Gateway 담당(박재명) 또는 Auth 담당 | 아래 참조 |
| 2 | `SsafyMemberClient` 를 빈으로 노출 | **김민서** (financial-service 안) | `AdapterSelectionConfig` 는 INF-001 산출물이고 financial 소유다 |
| 3 | Redis 캐시 `ssafy:userkey:{businessId}` | **김민서** (financial-service 안) | `AdapterConfiguredCredentialResolver` 를 갈아 끼우는 일이다 |

**1번이 김민서 담당이 아닌 이유.** 세 후보 모두 financial 밖에서 결정·구현해야 한다.

| 후보 | 누가 | 비고 |
| --- | --- | --- |
| ① Gateway 가 `X-Business-Public-Id` 헤더를 하나 더 넘긴다 | **Gateway 담당** | 공통규약 §13.2 의 헤더 목록을 고치는 일이다. **가장 싸다** — Gateway 는 이미 Ownership 판정에서 그 값을 들고 있다 |
| ② Internal REST 로 Auth 에 묻는다 | **Auth 담당** + 김민서 | Auth 에 새 내부 계약(`AUTH-Ixx`)이 필요하다. 호출이 매번 늘어난다 |
| ③ Financial 이 사본을 갖는다 | 김민서 | 이벤트로 동기화해야 하고 `core.business` 를 사실상 복제한다. **권하지 않는다** |

권장은 **①**이다. 헤더 한 칸을 늘리는 것이 새 내부 계약이나 데이터 복제보다 싸고,
Gateway 가 이미 그 값을 알고 있다. 다만 **공통규약 §13.2 를 고치는 결정이라 김민서가
단독으로 정할 수 없다** — 리뷰어가 Gateway·Auth 담당자에게 넘겨야 한다.

2·3번은 1번이 정해진 뒤 financial-service 안에서 끝난다.
`AdapterConfiguredCredentialResolver` 하나만 갈아 끼우면 되고 `FinancialAccountPort`
시그니처는 바뀌지 않는다 — 그것이 포트가 `ProviderCredential` 을 인자로 받는 이유다.

### OI-032 · `MANUAL` source_type 은 `ds.md` 의 `type` enum 에 없다

| | |
| --- | --- |
| 결정권자 | **API 계약 리뷰어** |
| 기한 | `MANUAL` 을 실제로 쓰기로 할 때 |
| 현재 처리 | **목록 제외 + `analysisReadiness.missing` 노출** (2026-09-10 결정) |

DDL 주석은 `data_source.source_type` 에 `BANK_ACCOUNT / POS / CARD_SETTLEMENT /
DELIVERY_SETTLEMENT / LOAN / **MANUAL**` 여섯 값을 허용하는데 `ds.md` DS-01 의 `type` enum
에는 앞의 다섯 개뿐이다. 즉 **`MANUAL` 행을 만들면 DS-01 이 그 `type` 을 표현할 수 없다.**
현재 `MANUAL` 을 만드는 코드 경로는 없다.

#### 처리 방식

| 상황 | 동작 |
| --- | --- |
| DS-01 목록 | 계약이 표현할 수 없는 `source_type` 행은 **제외**한다 |
| DS-03 상세 | **404** |
| DS-01 `analysisReadiness.missing` | **"표시할 수 없는 소스 N건" 항목을 넣는다** |

**세 번째 줄이 이 항목의 핵심이다.** 제외만 하고 WARN 로그만 남기면 — 로그는 아무도 보지
않는다. `MANUAL` 행이 실제로 생기는 날 **사용자는 소스가 사라진 것을 보고 우리는 원인을
모른다.** 그래서 사용자 눈에 보이는 자리에 사실을 남긴다.

계약에 **새 필드를 만들지 않았다.** `missing` 은 이미 "누락 데이터 안내" 용 배열이고
`ds.md` 가 필수(O)로 정의한다. 새 필드를 더하면 프런트 계약이 바뀐다.

`SourceKind.fromStorage` 가 `Optional` 을 돌려주는 것이 이 처리의 토대다 —
`@Enumerated` 로 매핑했다면 계약 밖 값 하나가 **DS-01 전체를 500 으로** 만들었을 것이다.

#### 결정할 것

`MANUAL` 을 실제로 쓸 것인가. 쓴다면 `ds.md` 의 `type` enum 을 확장해야 하고, 그때 이
제외 처리를 걷어낸다. 쓰지 않는다면 DDL 주석에서 `MANUAL` 을 빼는 편이 정직하다.

### OI-031 · DS-01 은 제공자를 호출하지 않는다 (부분 실패 계약을 구조로 보장하는 근거)

| | |
| --- | --- |
| 성격 | **설계 불변조건.** 결정 대기가 아니라 깨뜨리지 말아야 할 것 |
| 근거 | FR-DATA-014 · NFR-015 · `ds.md` DS-01 "일부 소스가 실패해도 200" |

BE-003 의 완료 기준에 "일부 계좌 연결 실패가 전체 사업장 조회 실패로 이어지지 않는다" 가 있다.
그것을 **코드 규율이 아니라 구조로** 보장했다.

- **DS-01 응답 전부가 DB 에서 나온다** — `data_source` · `financial_account` · `sync_job` ·
  `source_record`. 실패는 `last_error_code` · `last_error_message` 에 **이미 저장된 값**이다
- 따라서 **호출할 외부가 없고**, 소스 하나가 죽어서 전체가 `500` 이 될 경로 자체가 존재하지 않는다
- DS-01~06 중 외부를 실제로 부르는 것은 **DS-06(`fetchAccounts`) 하나뿐**이고, 거기만 `502` 를 낸다

> [!CAUTION]
> **DS-01 에 실시간 제공자 조회를 추가하지 마라.** "잔액을 최신으로 보여주자" 는 이유로 목록
> 조회에 `fetchAccounts` 나 `fetchTransactions` 를 넣는 순간, 소스 하나의 타임아웃이 사업장
> 전체 조회를 무너뜨린다 — 이 티켓이 막으려던 바로 그 실패다. 최신값이 필요하면
> `SYNC-01` 로 수집하고 DB 를 갱신한다.

### OI-004 · 표준 POS 파일 유형 이름 불일치

2026-09-15 · S15P21A308-241 / BE-010: 기존 공개 계약을 보존하는 2번 매핑을 구현한다.
HTTP `POS_STANDARD` → DB `POS_SALES`이며 새 enum/DDL 변경은 없다.
[BE-010 Spec](../specs/2026-09-15-import-validation-be010.md). 아래는 최초 발견 당시의 선택지이며
공개 계약 REVIEW를 팀 전체 READY로 바꾸는 근거로 사용하지 않는다.

| | |
| --- | --- |
| 지점 | DDL `import_file.file_type = POS_SALES` vs `imp.md` `importType = POS_STANDARD` |
| 현재 처리 | **DDL 을 따른다** (`POS_SALES`). DB 계약이 확정본이다 |
| 결정권자 | API 계약 리뷰어 |
| 기한 | BE-010 착수 전 |

두 가지 선택지가 있다.

1. `imp.md` 의 enum 을 `POS_SALES` 로 고친다 — 프론트 계약 변경 (Breaking Change)
2. API 계층에서 `POS_STANDARD` → `POS_SALES` 로 변환한다 — 이름이 둘 남는다

프론트가 아직 이 값을 쓰지 않는다면 1번이 낫다. 확인 필요.

### OI-005 · `userKey` 를 어디에 둘 것인가 — **Q1 결정됨 (2026-09-10) · Q2 는 BE-006 으로 분리**

| | |
| --- | --- |
| 결정권자 | 김민서 |
| 기한 | ~~BE-003 착수 전~~ → Q1 완료. **Q2 는 BE-006 착수 전** |
| 영향 | BE-003, BE-004, BE-005, BE-006 · `data_source.credential_ref` 사용 방식 · 마이그레이션 필요 여부 |

> [!IMPORTANT]
> **2026-09-10 — 이 항목은 질문 하나가 아니라 둘이었다.**
>
> 새 V1 의 `financial.external_credential` 을 반영해 다시 보니, 이 테이블은 `credential_ref`
> 주석이 "참조 키만 보관한다" 로 못박은 **참조 + 수명주기 이력** 테이블이고 값 저장소가 아니다.
> 그런데 `credential_type` 이 `OAUTH_REFRESH_TOKEN / API_KEY / CONNECTION_INFO` 를 구분하고
> `status·revoked_at` 을 갖는다 — **DS-05 의 `credentialRevoked` 응답은 이 테이블 없이 진실을
> 말할 수 없다.** 그리고 DS-02 의 `LOAN + authorizationCode` 교환 결과는 **파생 불가능한 진짜
> 토큰**이다. 따라서 질문이 갈라진다.
>
> | | 질문 | 대상 | 상태 |
> | --- | --- | --- | --- |
> | **Q1** | SSAFY `userKey` 를 어디 두나 | 계좌 경로 (DS-02·04·06) | **D 로 확정 (2026-09-10)** |
> | **Q2** | 대출 OAuth 토큰을 어디 두나 | 대출 경로 (DS-02·04·05) | **미결정 — BE-006 착수 전** |
>
> **D 안은 Q2 의 답이 될 수 없다.** `userKey` 는 파생 가능하지만 인가 코드 교환 결과는 아니다.
> 아래 선택지 분석은 Q1·Q2 양쪽에 그대로 유효하다.

#### 확정된 사실 (여기서 출발한다)

1. **`userKey` 는 발급받아 보관하는 값이 아니다.** `apiKey` + `userId`(이메일)로 계정
   API 에서 얻는다 — `POST /member/search`(§2.2.2), 없으면 `POST /member`(§2.2.1).
   즉 **언제든 다시 얻을 수 있고, 그 획득은 멱등이다.**
2. 사전에 확보해야 하는 비밀은 **`apiKey` 하나**다. 앱 전체가 공유하며 사용자마다 다르지 않다.
3. `userKey` 는 랜덤 UUID 다. 만료·갱신 규정은 명세에 없다 (그래서 "만료되면 다시 얻는다"
   같은 정책을 세울 근거도 없다).
4. 실서비스에서는 **사용자마다 다른 값**이 된다. 그래서 지금처럼 `.env` 한 칸에 두는 것은
   사용자 1명 전제에서만 성립한다.
5. `financial.data_source.credential_ref VARCHAR(255)` 가 이미 있고, 컬럼 주석이
   "자격증명 저장소 **참조 키만** 보관. 토스 Access Key/Secret Key, SSAFY 금융망 API Key
   원문은 저장하지 않는다 (NFR-008)" 라고 못박고 있다.

#### 관련 요구사항 (선택지를 좁히는 근거)

| 조항 | 내용 | 함의 |
| --- | --- | --- |
| NFR-008 | "외부 계정 비밀번호·API Key **원문을 저장하지 않고**, **영속 연결정보와 Refresh Token은 암호화 저장**하며 모든 Token 원문을 로그에 남기지 않아야 한다" | `userKey` 를 평문 컬럼에 두는 선택지는 배제된다. 암호화 저장은 명시적으로 허용된다 |
| NFR-019 | "Redis는 Session·인가 결과·**외부 API Access Token**·멱등성·단기 Job 상태·알림 Dedup/Cooldown 용도로 제한" | `userKey` 를 Redis 에 캐시하는 것은 허용 목록 **안**에 있다 |
| NFR-020 | "PostgreSQL을 System of Record 로 사용" | Redis 만 두고 원본이 없는 상태는 안 된다 — 단 `userKey` 는 재획득 가능하므로 "원본" 이 SSAFY 쪽에 있다고 볼 수 있다 |

#### 선택지

**A. `.env` 변수 유지 (현재 상태)**
- 장점: 지금 동작한다. 추가 작업 0
- 단점: **사용자 1명만 된다.** 사용자가 둘이 되는 순간 두 번째 사용자가 첫 번째 사용자의
  계좌를 보게 된다 — 데이터 격리(businessId)를 코드로 막아도 제공자 호출 자체가 남의
  계정으로 나간다
- 결론: **MVP 시연까지만 유효하다.** BE-003 이 다중 사업장을 다루는 순간 깨진다

**B. 외부 시크릿 저장소 + `credential_ref` (DDL 주석이 전제한 설계)**
- `data_source.credential_ref` = Secrets Manager / SSM Parameter Store 의 키. 값은 그쪽에
- 장점: DDL 주석·NFR-008 과 정확히 일치. Toss Place Access Secret 도 같은 자리에 들어가
  자격증명 보관이 한 방식으로 통일된다. 마이그레이션 불필요
- 단점: 로컬 개발에 시크릿 저장소 대체물이 필요하다 (LocalStack 또는 파일 기반 구현).
  INF-002(시크릿 구성)와 일정이 엮인다. 6주 MVP 에 인프라 한 겹이 늘어난다
- 비용: 중

**C. `financial` 스키마에 암호화 저장 + `credential_ref` 가 그 행을 가리킴**
- **2026-09-09 갱신 — 새 V1 에 `financial.external_credential` 테이블이 이미 있다.**
  `provider` `credential_type` `credential_ref` `scope` `status` `issued_at` `expires_at`
  `last_refreshed_at` `revoked_at` 컬럼을 갖고, `data_source.credential_ref` 주석도
  "상세 이력은 EXTERNAL_CREDENTIAL 에서 관리한다" 로 이 테이블을 가리킨다
- 장점: 인프라 추가 없음. 로컬·운영이 같은 방식. **마이그레이션도 이제 필요 없다**
- 단점: 이 테이블도 `credential_ref` 는 **참조 키**만 담는 구조다 — 값 자체를 어디 둘지는
  여전히 정해야 한다. 즉 C 는 B(외부 시크릿 저장소)를 대체하지 않고 그 앞단 이력 테이블이다.
  암호화해 넣으려면 컬럼을 추가해야 하고 그때는 마이그레이션이 생긴다
- 비용: 낮~중 (참조만 넣으면 낮음, 값을 넣으면 중)

**D. 저장하지 않는다 — 필요할 때 계정 API 로 다시 얻고 Redis 에만 캐시** *(권장)*
- `data_source` 에는 `userId` 를 가리키는 참조만 두고 `userKey` 는 영속화하지 않는다.
  캐시 키 `ssafy:userkey:{businessId}` (또는 userId 해시), miss 면 §2.2 로 재획득
- 장점
  - **저장하지 않는 자격증명은 유출될 수 없다.** NFR-008 을 가장 강하게 만족한다
  - Redis 용도가 NFR-019 허용 목록의 "외부 API Access Token" 에 그대로 해당한다
  - 마이그레이션 없음. 시크릿 저장소 추가 없음. 코드는 이미 `SsafyUserKeyProvider` 로
    "설정에 있으면 쓰고 없으면 얻는" 구조라 캐시 계층만 갈아 끼우면 된다
  - `userKey` 는 파생 가능한 값이다 — 파생 가능한 값을 저장하면 회전·정합성 문제만 생기고
    얻는 것이 없다
- 단점
  - 캐시 miss 마다 계정 API 호출 1회가 붙는다 (조회 1회, 비용은 낮지만 0은 아니다)
  - **`userId` 를 무엇으로 할지가 먼저 정해져야 한다 → OI-018**
  - SSAFY 계정 API 가 죽으면 캐시 만료 후 수집이 멈춘다 (B·C 는 저장된 키로 버틴다)
- 비용: 낮

#### 결정 (2026-09-10)

**Q1(계좌 `userKey`) = D 로 확정한다.** 근거는 "`userKey` 가 파생 가능한 값" 이라는 위 사실 1이다.
B·C 는 둘 다 *보관* 문제를 푸는 설계인데, 보관할 필요가 없는 값에 보관 설계를 붙이면
키 회전·정합성·유출 대응이라는 문제를 스스로 만들어 들이는 셈이 된다.
D 의 최대 단점(계정 API 의존)은 **어차피 존재한다** — B·C 로 가도 최초 획득은 계정 API 를
타야 한다.

D 의 전제였던 "재획득이 멱등하다" 는 **2026-09-10 실호출로 확인했다** (OI-018 참조) —
같은 `userId` 로 `/member/search` 를 두 번 부르면 같은 `userKey` 가 온다.

D 가 요구하던 OI-018(무엇을 `userId` 로 쓸 것인가)도 같은 날 확정됐다. **D 는 실행 가능하다.**

- 캐시 키: `ssafy:userkey:{businessId}` (NFR-019 의 "외부 API Access Token" 허용 용도)
- `data_source.credential_ref`: 계좌 경로는 값을 넣지 않는다 — 참조할 저장소가 없다
- `external_credential` 행: 계좌 경로는 만들지 않는다 — `issued_at·expires_at·revoked_at` 에
  채울 값이 없다. 억지로 만들면 빈 수명주기 이력만 쌓인다
- **마이그레이션 없음**

#### Q2 — 대출 OAuth 토큰 (BE-006 착수 전 결정)

| | |
| --- | --- |
| 결정권자 | 김민서 |
| 기한 | **BE-006 착수 전** (선행 BE-004) |
| 후보 | **B**(외부 시크릿 저장소) 또는 **C**(`external_credential` 암호문 컬럼 추가) |

이번 스프린트에 `LOAN` + `adapterMode=REAL` 실연동이 없어 BE-003 에서는 결정하지 않는다.
BE-003 은 대출 소스를 **읽고·해제할** 수는 있지만 REAL 자격 증명을 만들지 않는다.

현재 기울기는 **C** 다 — B 는 로컬 개발용 저장소 대체물(LocalStack 또는 파일 구현)이 필요해
INF-002 일정과 엮이는데, C 는 `external_credential` 에 암호문 컬럼 1~2개를 더하는
마이그레이션 하나로 끝나고 로컬·운영이 같은 방식이 된다. NFR-008 은 "암호화 저장" 을
명시적으로 허용한다. **다만 C 를 고르는 순간 마이그레이션이 생긴다** — BE-006 이 그것을 진다.

#### 무엇이 바뀌고 무엇이 안 바뀌는가

- **바뀌지 않는다**: `FinancialAccountPort` 시그니처. 모든 메서드가 이미
  `ProviderCredential` 을 받는다. Mock·계약 테스트도 그대로다
- **바뀐다**: `SsafyUserKeyProvider` 하나. 지금은 "설정값 또는 계정 API" 이고,
  선택에 따라 "저장소 조회" 또는 "Redis 캐시 + 계정 API" 가 된다

### OI-018 · SSAFY 금융망 `userId` 를 무엇으로 할 것인가 — **결정됨 (2026-09-10)**

| | |
| --- | --- |
| 결정권자 | 김민서 |
| 기한 | ~~OI-005 와 함께 (BE-003 착수 전)~~ → 완료 |
| 선행 관계 | OI-005 의 선택지 D 를 고르면 **필수**. B·C 를 골라도 최초 계정 생성에 필요하다 |

> [!IMPORTANT]
> **결정: 합성 주소 + 사업장 단위.**
>
> ```
> userId = {businessPublicId}@apseogage.local
> 예:      biz_01JAV8Q3M7XKPZ9WY2RTBCDEF@apseogage.local
> ```
>
> 캐시 키는 `ssafy:userkey:{businessId}`, `external_credential.user_id` 는 `NULL` 이다.
>
> **`biz-` 를 덧붙이지 않는다.** `businessPublicId` 가 이미 `biz_` 접두사를 갖고 있어 중복이고,
> 접두사 없이 두면 SSAFY 가 응답에 내려 주는 `userName` 이 우리 `public_id` 와 **글자 그대로
> 같아져** 장애 조사 때 대조가 된다 (제공자가 `@` 앞을 그대로 `userName` 으로 쓴다 — 아래 실측).

#### 실측 근거 (2026-09-10)

`ssafyPoc` 태스크는 돌리지 않았다 — 그것은 계정 외에 상품·계좌·입출금·1원 인증까지 만든다.
`SsafyMemberClient` 와 **같은 엔드포인트·같은 페이로드**로 계정 API 두 개만 직접 호출했다.

| 호출 | 결과 | 확인된 것 |
| --- | --- | --- |
| `POST /member/search` (생성 전) | `400` · `E4003` "존재하지 않는 ID입니다." | **주소 형식이 거부되지 않는다.** 형식 오류였다면 다른 코드가 났어야 한다 |
| `POST /member` | **`201`** · `userKey` 발급 | **`.local` 도메인·하이픈·언더스코어 로컬파트 모두 통과.** 실제 수신 가능성을 요구하지 않는다 |
| `POST /member/search` × 2 | 두 번 모두 **동일한** 36자 `userKey` | **재획득이 멱등하다** — OI-005 D 안의 전제 |
| `POST /member` 재호출 | `E4002` "이미 존재하는 ID입니다." | 중복 생성 경로 정상 |

응답의 `userName` 이 요청 `userId` 의 로컬파트를 그대로 받는다는 것도 여기서 확인했다.
그래서 위 결정에서 `biz-` 접두사를 뺐다.

`apiKey`·`userKey` 원문은 어떤 출력·문서·로그에도 남기지 않았다 (NFR-008).

#### 남은 흔적

probe 계정 **1건**이 SSAFY 앱에 영구히 남았다. 상세는
[`samples/README.md`](samples/README.md#probe-계정-oi-018-검증) 에 있다.

#### 선택지 (기록 — 위 결정의 근거)

**제약 (§2.2.2 원문 근거)** — 금융망에 등록된 계정 이메일은 **금융망 전체에서 유일**하다.
다른 교육생 앱이 이미 등록한 이메일로는 계정을 만들 수 없고(`E4002`), 우리 `apiKey` 로
조회해도 나오지 않는다(§2.2.2 는 "**앱에 등록된** 사용자의 정보를 조회" 라고 적는다).
즉 **사용자의 실제 이메일을 그대로 쓰면, 그 이메일이 이미 남에게 선점된 사용자는
연결 자체가 불가능해진다.**

선택지

1. **사용자 실제 이메일** — 직관적이지만 위 선점 문제에 그대로 노출된다.
   §2.2.2 도 "다른 email 을 사용하도록 안내하시기 바랍니다" 라고 적어 이 상황을 전제한다
2. **우리가 만드는 합성 주소** (예: `biz-{businessPublicId}@apseogage.local`) —
   선점 충돌이 사실상 없고 `businessId` 와 1:1 로 묶인다. 개인정보(실제 이메일)를
   외부 제공자에 넘기지 않는 부수 효과도 있다. 단 이메일 형식 검증만 통과하면 되고
   실제 수신 가능성은 필요 없는지 확인해야 한다 (명세는 "이메일 형식" 만 요구)
3. **사업장 단위 1계정** vs **사용자 단위 1계정** — 우리 도메인의 격리 단위는
   `businessId` 다. 계좌는 사업장에 붙으므로 사업장 단위가 자연스러워 보인다

채택: **2번 + 사업장 단위** (접두사 `biz-` 는 뺀 형태). 근거는 선점 충돌 회피와
`businessId` 격리 일치다. ~~합성 주소가 SSAFY 운영 정책상 문제가 없는지는 확인이 필요하다~~
→ **2026-09-10 실호출로 확인했다** (위 §실측 근거).

사업장 단위를 고른 추가 근거 하나 — 새 V1 의 `external_credential` 이
`business_id BIGINT NOT NULL` · `user_id BIGINT NULL` 구조다. **DDL 자체가 "사업장 필수 +
사용자 선택" 을 택하고 있다.** 사용자 단위였다면 DS-06 이 "사업장의 연결 가능 계좌" 를
돌려준다는 계약과 어긋나 **호출한 사용자에 따라 계좌 목록이 달라졌을 것**이다.

### OI-006 · 명세 내부 불일치 (길이 · 에러코드) — **해소됨 (2026-09-10)**

**길이** — `apiKey`·`userKey` 길이가 §2.2 (10 / 60) 와 §2.3.1 (40 / 40) 에서 다르다.
실제 값은 apiKey 32자 hex, userKey UUID 36자로 보인다.
**길이 검증을 코드에 넣지 않는다** — 넣으면 명세 어느 쪽을 믿어도 틀린다.

**에러코드** — §2.2.2 설명문이 `E4003` 을 두 번 쓰면서 서로 반대되는 뜻을 붙인다
("다른 서비스를 통해 이미 등록된 email" / "등록되지 않은 email"). 에러코드 표를 보면
`E4002` = 이미 존재, `E4003` = 존재하지 않음 이므로 **앞의 것이 `E4002` 오타**로 읽는다.
`userKey` 부트스트랩이 이 두 코드로 분기하므로 잘못 읽으면 계정 생성 흐름이 뒤집힌다.
현재 구현은 표를 따랐고 `SsafyUserKeyBootstrapTest` 가 양쪽 분기를 고정한다.

- 결정할 것: 없음 (표를 따르기로 확정). 실호출에서 표와 다르게 오면 그때 문서에 기록한다

> [!NOTE]
> **2026-09-10 실호출로 확인했다. 표가 맞고 설명문이 오타였다.**
>
> | 호출 | 응답 |
> | --- | --- |
> | 없는 `userId` 로 `POST /member/search` | `E4003` "존재하지 않는 ID입니다." |
> | 이미 있는 `userId` 로 `POST /member` | `E4002` "이미 존재하는 ID입니다." |
>
> 즉 `E4003` = 존재하지 않음, `E4002` = 이미 존재. **현재
> `IntegrationErrorType.MEMBER_NOT_FOUND` / `MEMBER_ALREADY_EXISTS` 분기와
> `SsafyMemberClient.issueOrFetchUserKey` 의 순서는 손댈 것이 없다.**
> `SsafyUserKeyBootstrapTest` 가 고정한 진리표도 그대로 유효하다.
>
> `userKey` 길이는 실측 **36자**로 UUID 추정이 맞았다. 길이 검증은 여전히 넣지 않는다.
>
> 검증 경로는 OI-018 §실측 근거와 같은 호출이다.

### OI-007 · 컨테이너 시계 동기화 전제

`transmissionTime` 이 서버 시각 기준 **±5분** 이어야 한다 (§2.3.1).
컨테이너 TZ 는 `TZ=Asia/Seoul` 로 고정했고 호스트 시계가 NTP 동기화되어 있다는 전제다.
시계가 밀리면 **전 API 가 `H1003` 으로 실패한다** — 자격증명 문제로 오진하기 쉽다.
- 할 일: EC2 배포 체크리스트에 `timedatectl status` 확인을 추가
- 결정권자: 인프라 담당
- 기한: 첫 EC2 배포 전

### OI-008 · 단건 API 와 일괄 API 의 채번 규칙이 다르다

단건 API 는 "매 요청 새 번호" 이고 중복이면 `H1007` 이다 (§2.3.1).
일괄 API(§2.22)는 반대로 "재시도 시 동일 값 사용" 이라고 적혀 있다.
같은 필드에 상반된 규칙이 붙어 있어 재시도 정책을 하나로 만들 수 없다.
- 현재 처리: 단건 API 만 쓰므로 "매 요청 새 채번" 으로 구현했다
- 결정할 것: 12개월 Seed 를 제공자 쪽에 올릴 때 일괄 API 를 쓸지 (쓰면 규칙이 갈린다)
- 기한: INF-003 (골든 데이터셋) 착수 시
- **2026-09-09 PoC 로 추가 확인** — 단건 API 의 `H1007` 재사용 거절은 실제로 그렇게 동작한다
  (`capability-matrix.md` §2.5 의 3.7). 그리고 `transactionUniqueNo` 는 **전역 채번**이라
  교육용 금융망을 공유하는 다른 사용자의 거래가 번호 사이에 끼어든다 (§2.5 의 3.2).
  더 큰 제약은 따로 있다 — **소급 거래를 만들 수단이 없어 이 제공자에는 12개월 실이력을
  올릴 수 없다.** 일괄 API 를 쓰든 안 쓰든 마찬가지다. INF-003 의 12개월 데이터는
  Seed(mock) 로만 만들 수 있다

### OI-009 · 정기예금·정기적금 수집 여부

`accountTypeCode` 가 `2`(정기예금) `3`(정기적금) 인 계좌를 현재 **수집하지 않는다**.
현금흐름 시뮬레이션에서 정기예금은 "묶인 돈" 이라 가용 현금과 성격이 다르고,
`financial_account.account_type` 에는 `SAVINGS` 값이 있어 넣을 자리는 있다.
- 결정할 것: MVP 에서 수집할지, 수집하면 가용 현금에 넣을지 별도 표시할지
- 결정권자: 기획 · FR-DATA-019 담당
- 기한: BE-018 (Twin 현금 조회) 착수 전

### OI-010 · SSAFY API Rate limit

명세에 호출 제한 규정이 없다. 12개월 초기 수집 때 계좌 여러 개를 연속으로 조회하면
막힐 수 있는데, 막힌 적이 없어서 임계값을 모른다.
- 현재 처리: 제한을 가정하지 않는다. 실패하면 `IntegrationErrorType.RATE_LIMITED` 로
  분류할 자리는 만들어 두었다
- 할 일: BE-004 초기 수집 부하 테스트 때 관측
- 기한: QA-006 (외부 장애·성능 검증)

### OI-011 · Toss Place 이력 제공 기간과 상품별 매출 필드

공개 문서에서 최대 조회 구간 규정을 찾지 못했다. `orderLineItems` 로 품목·수량이
제공될 가능성이 높으나 필드명과 타입을 확인하지 못했다 (FR-DATA-007 "제공 여부를
연결 화면에 표시한다" 에 직접 영향).
- 현재 처리: `PosPort.supportsItemLevelSales()` 가 `false` 를 돌려준다. 모르는 것을
  `true` 로 두면 화면이 "상품별 매출 제공" 이라고 잘못 안내한다
- 선행: OI-001

### OI-012 · `import_file` UNIQUE 제약과 컬럼 주석 불일치 — **해소됨 (2026-09-09)**

**2026-09-09 해소됐다.** Develop 의 `refactor!: Flyway 를 ERD 기준 서비스별 V1 하나로
재생성`(S15P21A308-413)에서 주석과 제약이 같아졌다.

- 제약: `import_file_file_uq UNIQUE (business_id, file_hash)` (이름이 `uq_import_file_hash`
  에서 바뀌었다)
- 주석: `'UNIQUE(business_id, file_hash) - FR-DATA-011 동일 파일 재업로드 차단'`

동작은 그대로다 — 같은 파일을 다른 DataSource 로 올려도 막힌다. 우리가 제안했던
마이그레이션(V4)은 필요 없어졌다.
- **남은 할 일: 없음.** BE-010 은 이 제약을 그대로 전제하면 된다

### OI-013 · 계좌 간 내부 이체 판정

`transactionTypeName` 이 `입금(이체)` / `출금(이체)` 인 건은 사업자 본인의 다른 계좌 간
이동일 수 있다. 양쪽 계좌를 모두 연결해야 알 수 있고, 판정하지 못하면
FR-DATA-019(복수 계좌 합산) 에서 **같은 돈이 두 번 계상**된다.
- 현재 처리: 판정하지 않고 `BANK_TRANSACTION` 으로 둔다.
  `cash_flow_event.event_type` 에 `INTERNAL_TRANSFER` 값은 있다
- 결정권자: BE-018 담당
- 기한: BE-018 착수 전

### OI-014 · 컬럼이 없어 버리는 제공자 필드

아래 값은 제공자가 주지만 대응 컬럼이 없어 저장하지 않는다.

| 제공자 필드 | 쓸 만한 용도 |
| --- | --- |
| 대출 `status` (개설/상환중/연체) | 연체 상태 알림 (FR-ALERT 계열) |
| 마이너스통장 `creditLimit` / `availableAmount` | 가용 한도 표시 |
| 마이너스통장 `accruedInterest` / `overdueDays` | 이자 부담·연체 경고 |

- 결정할 것: `loan_account` 에 컬럼을 늘릴지, `event_metadata` 같은 JSONB 를 추가할지,
  MVP 범위 밖으로 둘지
- 결정권자: 기획 · ERD 담당
- 기한: BE-006 (부채 계정 구현) 착수 전

### OI-015 · `ACCOUNT_TOKEN_SECRET` 값 고정 시점

계좌번호 → `external_account_id` 결정적 토큰의 Keyed Hash 키다.
**첫 배포 전에 정하고 이후 바꾸지 않는다** — 바꾸면 기존 토큰과 매칭되지 않아 모든
계좌가 새로 생긴 것처럼 보이고, 과거 거래가 붙어 있던 계좌와 분리된다.
- 할 일: 운영 값을 Jenkins Credentials 에 등록 (`openssl rand -base64 32`)
- 결정권자: 인프라 담당
- 기한: 첫 EC2 배포 전

### OI-016 · 정산 파일 `.xlsx` 파싱 — 쿠팡이츠 이미지 기준 구현 (2026-09-14)

사용자 승인으로 BE-009은 XLSX 이미지 양식부터 구현한다. Financial에 Apache POI
5.5.1 및 객체 로딩 전 압축/XML 제한을 추가했다. `CoupangEatsStatementParser`는 날짜
없는 금액 사실을 반환하며 기존 `SettlementFileAdapter`의 CSV 정산 예정 결과와 구분한다.
실제 다운로드 파일·공개 업로드/실행 연동 검증은 남는다. [지원 범위와 제한](../specs/2026-09-14-coupang-settlement-import-be009.md).

### OI-017 · 1원 인증 시도 제한·만료는 **우리가 구현해야 하는 요구사항**이다 (결정 대기)

| | |
| --- | --- |
| 성격 | **UNKNOWN 아님.** 제공자가 정해주지 않는 값이므로 우리가 정하고 우리가 막는다 |
| 막히는 작업 | **BE-004** (계좌 소유 확인) — 시도 카운터·만료 저장소 설계가 여기에 달렸다 |
| 결정권자 | 기획 (사용자가 거래내역을 확인할 시간) · 보안 리뷰어 (시도 제한 강도) · **DDL 소유자 (사업장 단위 카운터를 어디 둘지)** |
| 기한 | **BE-004 착수 전** |
| 근거 | `capability-matrix.md` §2.5 의 3.4, `samples/ssafy-poc-findings.md` §4 |

#### 왜 성격이 바뀌었나

2026-09-09 실호출에서 **틀린 인증코드를 6회 연속 보냈는데 6회 모두 `A1090` 이 돌아왔고
계좌가 잠기지 않았다.** 명세에 횟수 제한 규정이 없다는 것이 "규정을 못 찾았다" 가 아니라
**제공자에 브루트포스 방어가 없다**는 뜻이었다.

인증코드는 **4자리 숫자 = 경우의 수 10,000개**다. 제공자가 시도를 막지 않으므로,
우리가 막지 않으면 남의 계좌를 연결하는 데 필요한 것은 반복 호출뿐이다.
`openAccountAuth` 는 실제 1원 입금을 남기므로 공격 시도가 피해자 거래내역에도 쌓인다.

즉 이것은 미확인 사항이 아니라 **설계 요구사항**이다.

#### 우리가 구현해야 하는 것 (BE-004)

1. **시도 횟수 제한** — 계좌 단위 + 사업장 단위 **양쪽**에 건다.
   계좌 단위만 걸면 계좌를 바꿔가며 시도하는 것을 막지 못한다.
2. **코드 만료** — 제공자가 만료 시간 값을 주지 않으므로(`A1087` 코드만 있고 값이 없다)
   우리 만료가 유일한 만료다.
3. 초과·만료 응답은 `ds.md` DS-07/DS-08 계약대로 **429 시도초과 / 410 만료** 로 돌린다.

#### 정해야 하는 값 (제안, 확정 아님)

| 값 | 제안 | 근거 |
| --- | --- | --- |
| 코드 만료 | 10분 | 사용자가 은행 앱에서 거래내역을 확인하는 데 걸리는 시간 |
| 계좌당 시도 | 5회 | 10,000분의 5. 오타 여유는 주되 탐색은 막는다 |
| 사업장당 시도 | 별도 상한 필요 | 계좌를 바꿔가며 시도하는 경로를 막는다. **값·저장 위치 모두 미정** (아래 A/B/C) |
| 잠금 해제 | 재발급으로만 | 시간 경과로 자동 해제하면 느린 탐색이 통한다 |

**이 표의 값은 제안이고 확정이 아니다.** 기획·보안 리뷰어가 정하기 전에 코드에 박지 않는다.

#### 확정값 (2026-09-11, BE-004) — **보안 최종 확인은 MR 리뷰에서 받는다**

| 값 | 확정 | 설정 키 |
| --- | --- | --- |
| 코드 입력 시한 | **10분** | `apseogage.verification.code-entry-window` |
| 연결 완료 시한 | **10분** (검증 성공 시점부터) | `apseogage.verification.connection-window` |
| 계좌당 시도 | **5회** | `...max-attempts-per-verification` |
| 사업장당 실패 시도 | **20회 / 1시간** | `...max-failed-attempts-per-business`, `...business-window` |
| 사업장당 시작 요청 | **10회 / 1시간** → `429 RATE_LIMITED` | `...max-starts-per-business` |
| 잠금 해제 | **창 경과** | — |

**"잠금 해제는 재발급으로만" 을 바꿨다.** 사업장 단위에서는 성립하지 않는다 — 재발급도 같은
사업장 카운터를 쓰기 때문이다. 대신 창을 1시간으로 길게 잡아 느린 탐색의 이득을 없앴다.

**값을 코드에 박지 않았다.** 전부 설정값이고 비어 있으면 위 승인값으로 채운다 — 설정을
빠뜨렸을 때 제한이 *풀리는* 쪽으로 떨어지면 안 되기 때문이다.

#### `expires_at` 두 국면 — 마이그레이션 없이 해결했다

`used_at < expires_at` 제약 때문에 이 컬럼이 "연결 완료까지의 시한" 이라는 지적(아래)이
맞았다. 그런데 `ds.md` 자신이 DS-07 `expiresAt`(16:20)과 DS-08 `usableUntil`(16:23)을 다르게
적는다. 그래서 **같은 컬럼을 두 국면에서 다시 쓴다.**

```
DS-07 (PENDING)   expires_at = requested_at + 10분   → expiresAt
DS-08 (VERIFIED)  expires_at = verified_at  + 10분   → usableUntil
```

`expiry_ck`·`consumption_ck` 둘 다 계속 만족하며, 탐색 가능한 창은 앞의 10분뿐이다
(뒤 창에서는 인증이 이미 끝나 시도할 대상이 없다). `VerificationPolicyTest` 가 두 제약을
고정한다.

#### 저장 위치 — **A + C 채택**

판정은 DB 집계(`countStartsSince`·`sumAttemptsSince`), Redis 는 빠른 거절 캐시.
**Redis 가 죽으면 DB 로 폴백한다** — `IdempotencyGuard`·`VerificationStartLock` 이 같은 장애에
`503` 을 내는 것과 정책이 다르고, 그것이 의도다. 그쪽은 Redis 말고 근거가 없지만 여기는
DB 라는 더 강한 근거가 남는다. `VerificationQuotaRedisFailureTest` 가 세 정책을 한 컨텍스트에서
확인한다.

집계용 인덱스는 **V2** 로 냈다 (`account_verification_quota_idx (business_id, requested_at)`).
`VerificationQuotaQueryTest` 가 `EXPLAIN` 으로 두 컬럼이 모두 `Index Cond` 에 들어가는지 본다.

#### 구현 — 다섯 항목 전부

| 요구 | 어디에 |
| --- | --- |
| 요청 전 상한 검사 | `AccountVerificationStartService.requireStartAllowed` (제공자 호출 **앞**), `VerificationDecision.evaluateVerify` 6·7단계 |
| 원자적 증가 | `AccountVerificationRepository.recordAttempt` — `attempt_count < max_attempts` 를 WHERE 에 두어 `attempts_ck` 를 넘지 않는다 |
| 동시 요청 차단 | 같은 UPDATE 의 행 잠금 + `VerificationStartLock`(계좌 단위 Redis 락, OI-039) |
| **실패 시 롤백으로 카운터가 사라지지 않게** | `VerificationAttemptRecorder` — `REQUIRES_NEW` 별도 빈. `VerificationAttemptRollbackTest` 가 비교군과 함께 고정한다 |
| 재인증 우회 방지 | 사업장 단위 카운터가 이것을 막는다. 재발급은 새 행이라 계좌 단위 카운터로는 못 막는다 |

#### 여전히 UNKNOWN 인 것 (하나뿐)

제공자 쪽 `A1087` 만료 시간 값. 다만 **우리 만료가 더 짧으면 제공자 만료는 관측되지
않으므로 실무적으로 문제가 되지 않는다.** 우리 값을 정하는 데 이 값은 필요 없다.

#### 새 V1 DDL 이 이미 마련해 둔 것 (2026-09-09 확인)

`financial.account_verification` 을 실제로 읽어 보니 **저장 자리는 만료·시도 카운터가
둘 다 이미 있다.** 이 문서가 앞서 "카운터 자리가 없다" 고 적었던 것은 DDL 을 읽기 전의
추정이었고, 틀렸다.

| 컬럼 / 제약 | 내용 |
| --- | --- |
| `expires_at TIMESTAMPTZ NOT NULL` | 인증 만료 시각. `account_verification_expiry_ck CHECK (expires_at > requested_at)` |
| `attempt_count INT NOT NULL` | 주석: "FR-DATA-024 시도 횟수. 1원 인증 실패 시 시도 횟수 제한" |
| `max_attempts INT NOT NULL` | 상한을 **행마다** 저장한다 |
| `account_verification_attempts_ck` | `CHECK (attempt_count >= 0 AND max_attempts > 0 AND attempt_count <= max_attempts)` |
| `verification_code_hash` | 코드 원문을 저장하지 않는다 (NFR-008) |
| `account_identity_hash NOT NULL` | provider/은행/계좌 식별값의 서버 HMAC. **계좌 단위 집계 키로 쓸 수 있다** |

**DDL 에 카운터·만료 저장 공간은 준비되어 있다.** 그러나 저장 공간이 있다는 것과 제한이
동작한다는 것은 다르다. 아래는 전부 BE-004 에서 구현해야 한다.

- 요청 전 상한 검사
- 실패 횟수의 원자적 증가·저장
- 동시 요청 차단
- 실패 시 트랜잭션 롤백으로 카운터가 사라지지 않는 처리
- 재인증 요청 시 제한 우회 방지

특히 네 번째가 조용히 새기 쉽다 — 인증 실패를 예외로 던져 트랜잭션을 되돌리면
`attempt_count` 증가도 함께 사라져서, 틀린 코드를 무한히 시도할 수 있다.

#### 그래도 남는 공백 — 사업장 단위 상한

`attempt_count` 는 인증 행 하나(= 계좌 하나의 한 시도 묶음) 단위다. **계좌를 바꿔가며
시도하는 경로를 막지 못한다.** 사업장 단위 상한을 두려면 여러 행을 가로질러 세야 하는데
그 자리는 없다.

선택지 — **어디에 둘지가 결정 항목이다.**

| 안 | 방식 | 장점 | 단점 |
| --- | --- | --- | --- |
| A | `account_verification` 을 `business_id` + 기간으로 집계 쿼리 | 추가 스키마 없음. System of Record 가 하나 | 매 시도마다 집계. 만료된 행까지 세는 범위를 정해야 한다 |
| B | 별도 테이블 (예: `verification_attempt_quota`) | 명시적. 잠금 상태를 행으로 표현 | **마이그레이션이 필요하다** (컨벤션 §7.4 Breaking Change) |
| C | Redis 카운터 (`authz:` 계열과 같은 자리) | 빠르고 TTL 이 자연스럽다. NFR-019 의 허용 용도에 들어간다 | 휘발성 — Redis 가 비면 잠금이 풀린다. 느린 탐색에 취약 |

권장은 **A + C 조합**이다. 판정의 근거는 A(DB)에 두고 C 는 빠른 거절용 캐시로만 쓴다.
Redis 가 비어도 DB 집계로 다시 막힌다. 다만 이것은 제안이고 확정이 아니다.

**결정권자에 DDL 소유자를 포함한다** — B 를 고르면 마이그레이션이 생기고, A 를 골라도
집계 인덱스가 필요할 수 있다.

#### `account_verification_consumption_ck` 와 재발급 흐름 — 충돌하지 않는다

```
CHECK (used_at IS NULL OR (verification_status = 'VERIFIED'
       AND verified_at IS NOT NULL AND data_source_id IS NOT NULL
       AND used_at < expires_at))
```

읽는 법 — 소비(`used_at`) 는 **VERIFIED 이고, 연결 대상(`data_source_id`)이 정해졌고,
만료 전**일 때만 기록할 수 있다. 컬럼 주석도 "만료 전 VERIFIED ID 를 조건부 UPDATE 로
한 번 소비" 로 같은 말을 한다.

- **재발급과 충돌하지 않는다.** 재발급은 기존 행을 되살리는 것이 아니라 **새 행을 INSERT**
  하는 흐름이다. 이전 행은 `EXPIRED`/`FAILED` 로 남고 `used_at` 은 NULL 인 채 제약을
  만족한다. 잠금 해제를 "재발급으로만" 하기로 한 제안과도 맞는다
- **다만 만료 시간의 의미가 우리가 가정한 것보다 넓다.** `used_at < expires_at` 이므로
  `expires_at` 은 "코드 입력 시한" 이 아니라 **"연결 완료까지의 시한"** 이다. 사용자가
  거래내역에서 코드를 확인하고, 입력하고, 데이터 소스 연결까지 끝내야 한다.
  앞의 제안값 10분은 이 전제로 다시 봐야 한다 — 입력만 10분이면 짧지 않지만
  연결 완료까지 10분이면 빠듯할 수 있다
- DS-07/DS-08 계약에 만료를 노출할 때 이 의미 차이를 그대로 적는다

### OI-024 · 불완전한 거래 슬라이스의 저장 계약 (BE-005 가 구현해야 한다)

| | |
| --- | --- |
| 상태 | 계약 확정. 구현은 BE-005 |
| 근거 | MR 리뷰 P1-2, `domain/TransactionSlice.java` |
| 기한 | BE-005 착수 시 |

거래내역 API 에는 페이징 파라미터가 없고 12개월 조회 상한도 확인하지 못했다
(§2.4). 제공자가 선언한 `totalCount` 보다 적게 오면 잘렸다는 뜻일 수 있다.
그 경우 `TransactionSlice` 는 **불완전(partial)** 으로 반환된다.

**BE-005 가 지켜야 하는 것** — `complete() == false` 인 슬라이스를 저장할 때는
`sync_job` 을 `PARTIAL` 로 남기고 **수집 완료 지점(`data_source.collection_end_at`)을
전진시키지 않는다.** 전진시키면 빠진 거래를 다시 가져올 기회가 사라진다.

**이제 그 규칙을 어기면 타입이 막는다.** 예전에는 불일치를 로그로만 남기고 정상
결과를 돌려줬다 — 호출자가 구분할 수단이 없었고, 그 코드가 리뷰를 통과했다.
지금은 이렇게 갈린다.

| 부르는 메서드 | 완전할 때 | 불완전할 때 |
| --- | --- | --- |
| `transactions()` | 목록 | **`IllegalStateException`** |
| `totalAmount()` | 합계 | **`IllegalStateException`** |
| `transactionsAllowingPartial()` | 목록 | 목록 (받겠다고 명시한 것이다) |

즉 부분 데이터를 저장하려면 **`transactionsAllowingPartial()` 을 명시적으로 부르는
코드를 써야 하고**, 그 코드를 쓰는 사람은 위 계약을 마주하게 된다. 규율이 아니라
타입이 강제한다.

**부분 데이터를 버리지 않는 이유는 FR-DATA-002 다** — "실제 수집 기간·거래 건수·부족
기간과 분석 신뢰 수준" 을 표시하려면 부분이라도 있어야 한다. 전체 실패로 처리하면
12개월 초기 수집이 통째로 죽고 사용자는 계좌 연결 자체를 못 한다.

### OI-023 · `pos_daily_sales` 유니크에 `data_source_id` 가 들어 있다 (중복 계상 위험)

2026-09-15 · S15P21A308-241 / BE-010: 사용자가 재개한 공통 Import 작업에 앞서 제안한
보수적 저장 기준을 적용한다. 같은 사업장·매장·일자·결제수단은 소스 간에도 비교하고,
금액·취소·환불·순매출·주문 수·영업 여부가 같으면 제외, 다르면 행 오류로 기존 값을 보존한다.
검증 후 Batch에서 공유 사업장 잠금 아래 재확인하고 정상 행·계보·완료를 원자 저장한다.
DDL 유니크는 바꾸지 않는다. 기존 데이터 정리·미구현 실시간 POS 저장자·Twin의 소스 선택은
남은 범위다. 따라서 파일 Import의 방어선 구현과 이 이슈의 전체 해소를 구분한다.
[BE-010 Spec](../specs/2026-09-15-import-validation-be010.md). 아래는 최초 발견/결정 필요 기록이다.

| | |
| --- | --- |
| 상태 | 새 V1 확인으로 드러난 항목. 결정 필요 |
| 막히는 작업 | **BE-010** (사전 검증) · BE-018 (Twin 매출 합산) |
| 결정권자 | BE-010 담당 · DDL 소유자 |
| 기한 | BE-010 착수 전 |
| 근거 | 새 `V1__init_financial.sql` 의 `pos_daily_sales_daily_uq` |

```
pos_daily_sales_daily_uq UNIQUE (data_source_id, store_id, sales_date, payment_method)
```

`data_source_id` 가 키에 있으므로 **같은 매장·같은 날·같은 결제수단이어도 DataSource 가
다르면 두 행이 들어간다.** Toss Place 연동과 표준 POS 파일 Import 를 같은 매장에 함께
붙이면 같은 매출이 두 번 계상될 수 있고 **DB 는 막지 않는다.**

컬럼 주석이 그 책임을 명시적으로 넘긴다 — "여러 소스의 합산·중복 제외는 정규화 규칙으로
검증한다".

- 결정할 것: 한 매장에 POS 계열 DataSource 를 **하나만** 허용할지, 여럿을 허용하고
  집계 시점에 우선순위로 고를지
- FR-DATA-005 가 "실제 연동이 불가해도 표준 파일로" 를 요구하므로 연동 복구 후
  파일 소스를 어떻게 정리할지도 같이 정해야 한다

### OI-022 · 연동원 담당자 미지정 3건 (완료 기준 미달)

| | |
| --- | --- |
| 상태 | **미지정 3건** — Toss Place · 카드 정산 · 배달 정산 |
| 성격 | INF-001 완료 기준이 명시한 항목이다. 비어 있는 동안은 완료 기준 미달 |
| 결정권자 | 팀 (역할 분담) |
| 기한 | **BE-004 · BE-007 · BE-008 착수 전** |
| 근거 | `capability-matrix.md` §1 담당자 열 |

| 연동원 | 담당자 | 담당자가 해야 하는 일 | 막히는 작업 |
| --- | --- | --- | --- |
| SSAFY 금융망 API | **김민서** | 확보 완료. 실호출 PoC 까지 마쳤다 | — |
| Toss Place (POS) | **미지정** | 개발자센터 가입 · 앱 등록 · 테스트 가맹점 연결 (OI-001) | BE-007 real 경로 |
| 카드 정산 엑셀 | **미지정** | 실제 정산 파일 1건 확보 (마스킹 후) + 헤더 행 원문 (OI-002) | BE-008 |
| 배달 정산 엑셀 | **미지정** | 실제 정산 파일 1건 확보 (마스킹 후) + 헤더 행 원문 (OI-003) | BE-009 |
| 외부 상권 데이터 | **미지정** | 범위 판단이 먼저다 (OI-019). 담당자 지정은 그 다음 | AI-10~13 |

**이것은 문서 공백이 아니라 일정 위험이다.** OI-001·OI-002·OI-003 이 "누가 할지" 가
정해지지 않아 아무도 시작하지 않은 상태로 남아 있다. 담당자가 정해지면 그 세 항목의
`결정권자` 를 "팀" 에서 실명으로 바꾼다.

외부 상권 데이터는 범위 자체가 미정이라 3건에서 뺐다 — 담당자를 정해도 무엇을 할지가
정해지지 않는다.

### OI-021 · PoC 계좌 B 는 이력을 신뢰할 수 없다 (후행 작업 주의사항)

| | |
| --- | --- |
| 성격 | 주의사항. 결정할 것 없음 |
| 영향 | **BE-004 · BE-005** 개발 중 `SsafyFinancePoCTest` 를 반복 실행할 때 |
| 근거 | `capability-matrix.md` §2.5, `samples/README.md` |

`openAccountAuth`(1원 인증)는 **실제 1원 입금 거래를 남기고 되돌릴 수단이 없다.**
PoC 를 한 번 돌 때마다 인증 대상 계좌에 거래가 1건씩 영구히 쌓인다. 실제로 연속
4회 실행에서 12 → 13 → 14 → 15건으로 늘었다.

**계좌 B 건수는 실행마다 증가하므로 문서에 적힌 수치는 특정 시점 기준이며 정확한
값이 아니다.** 이 문서와 `capability-matrix.md` §2.5 의 B 건수·번호 범위는 갱신하지
않는다 — 테스트를 돌릴 때마다 문서를 고치는 것은 유지되지 않는다. 정확한 현재 값이
필요하면 `samples/ssafy-poc-findings.md` 를 본다. 계좌 A 의 수치는 불변이므로 그대로 쓴다.

그래서 PoC 계좌 2개의 역할을 나눠 놨다.

| 계좌 | 역할 | 규칙 |
| --- | --- | --- |
| **A** (계좌 목록 첫 번째) | 수집 멱등성·잔액 정합성·12개월 조회 | **1원 인증을 호출하지 않는다** |
| **B** (계좌 목록 두 번째) | 1원 인증 전용 | **이력 신뢰 불가.** 건수·합계를 근거로 쓰지 않는다 |

- **BE-004** 는 1원 인증을 다루므로 B 를 쓴다. B 의 거래가 늘어나는 것은 정상이다
- **BE-005** 의 수집 멱등성 검증은 **반드시 A 에서** 한다. B 로 하면 "두 번 수집했더니
  건수가 늘었다" 는 잘못된 결론이 난다 — 늘어난 원인은 수집이 아니라 인증이다
- 계좌 A 의 이력을 리셋할 수단도 없다. A 에 인증을 한 번이라도 걸면 그 계좌는
  멱등성 검증용으로 되돌릴 수 없다

### OI-020 · 자금 이동 API 의 `transactionBalance` 는 문자열이다 (명세표 오류, 실호출 확정)

| | |
| --- | --- |
| 상태 | **확정** — 2026-09-09 실호출로 확인. 결정할 것 없음 |
| 영향 | 테스트 거래 생성 하네스, INF-003(골든 데이터셋) 적재 |
| 근거 | `capability-matrix.md` §2.5 의 3.6, `samples/ssafy-poc-findings.md` §0-1 |

`updateDemandDepositAccountDeposit` · `updateDemandDepositAccountWithdrawal` 의 요청 명세표는
`transactionBalance` TYPE 을 `Long` 으로 적는다. **그대로 JSON 숫자로 보내면 `Q1001`
(요청 본문의 형식이 잘못되었습니다)로 거절된다.** 같은 절의 예시 JSON 처럼 문자열
(`"500000"`)로 보내야 `H0000` 이 온다. 숫자·문자열 두 요청을 같은 계좌에 연속으로 보내
확인했다.

- **우리 조회 경로는 영향 없다** — `SsafyFinancialAccountAdapter` 가 보내는 파라미터
  (`accountNo` `startDate` `endDate` `transactionType` `orderByType` `authText` `authCode`)는
  전부 문자열이다. 자금 이동 메서드는 포트에 없다 (FR-DATA-017)
- 영향받는 것은 `SsafyFinancePoCTest` 의 테스트 거래 생성부뿐이고, 문자열로 고쳤다
- **명세표의 TYPE 칸을 다른 API 에서도 그대로 믿지 않는다.** 금액 계열 필드는 실호출로
  확인하기 전까지 문자열을 먼저 시도한다

### OI-019 · 외부 상권 데이터 (FR-AI-017) — INF-001 범위 판단 필요

| | |
| --- | --- |
| 상태 | **미조사.** 이번 INF-001 에서 착수하지 않았다 |
| 우선순위 | Medium (`docs/environment/AI-경계-가이드.md` 기준) |
| 결정권자 | 기획 · AI 담당 |
| 기한 | AI 상권 분석 기능(AI-10~13) 착수 전 |

FR-AI-017 은 "사용자가 대화 생성 전에 허용한 경우에만 외부 상권 자료를 조회하고
기관·지역·기간·갱신 시점을 표시한다" 를 요구한다. 즉 **외부 데이터 제공원이 하나 더 있다.**

INF-001 의 상세 동작은 "SSAFY 금융 API, POS 연동, 카드·배달 정산 파일" 세 종류만 열거하고
있어 상권 데이터가 이 티켓 범위인지 불분명하다. 그래서 `capability-matrix.md` §1 에 **행만**
추가하고 `미조사 / INF-001 범위 판단 필요` 로 남겼다. 제공 필드·이력 기간·호출 제한·대체 경로
어느 칸도 채우지 않았다 — 조사하지 않은 것을 추측으로 채우지 않는다.

**정할 것 (조사 착수 전에 이것부터)**

1. 상권 데이터 연동을 INF-001 에 포함할 것인가, 별도 티켓(예: INF-00N)으로 뺄 것인가
2. 뺀다면 그 티켓을 언제 여는가 — AI 기능 일정에 맞춰야 한다
3. 포함한다면 INF-001 의 SP 를 재산정해야 한다 (현재 2 SP 는 금융·POS·정산 3종 기준이다)

**정해지기 전에 하지 않을 것**: 제공 기관 조사, 필드 매핑, Adapter 포트 추가.
범위가 확정되지 않은 연동에 코드를 먼저 쓰는 것은 이 티켓이 막으려던 바로 그 일이다.

## 3. INF-001 에서 선행 구현한 것 (후행 작업에서 재검토 필요)

INF-001 은 **2 SP 검증 작업**이다. 완료 기준은 "연동별 사용 가능 필드·제약·담당자·대체 입력
경로가 문서화되고 대표 샘플로 수집 PoC 가 재현된다" 이지, 파일 파서를 만드는 것이 아니다.

그런데 아래 3개 파일(618 LOC)은 **BE-007·BE-008·BE-009 범위를 당겨 구현한 것**이다.
지우지 않고 남기되, 해당 작업이 착수될 때 **그 티켓의 담당자가 재검토**해야 한다.
INF-001 에서 통과한 테스트는 "우리가 정한 스키마대로 판다" 를 확인한 것이지
"실제 파일이 이 형식이다" 를 확인한 것이 아니다.

| 파일 | LOC | 원래 티켓 | 무엇을 당겨 왔나 | 재검토 시 확인할 것 |
| --- | --- | --- | --- | --- |
| `infrastructure/posfile/StandardPosFileParser.java` | 294 | **BE-007** (대체 경로) · BE-010 (사전 검증) | 표준 POS 파일(`POS_SALES`) 9열 스키마 파싱·검증 | 열 이름·필수 여부가 `imp.md` 계약과 맞는가 (OI-004 의 `POS_SALES` vs `POS_STANDARD` 포함). 검증 오류 코드가 FR-DATA-010 계약과 맞는가 |
| `infrastructure/settlementfile/SettlementFileAdapter.java` | 267 | **BE-008** (카드) · **BE-009** (배달) | 정산 CSV 파싱·금액 검증·`SettlementImportResult` 생성 | UTF-8 CSV 전용이다 — 실제 샘플이 `.xlsx` 면 Apache POI 판단이 먼저다 (OI-016). 공제 성분 합산 규칙이 실제 열 구성과 맞는가 (OI-003) |
| `infrastructure/config/SettlementColumnProfile.java` | 57 | **BE-008 · BE-009** | 정산 엑셀 헤더 → 개념 항목 대응 레코드 | 필드 구성이 실제 헤더를 표현할 수 있는가. 현재 `profiles: []` 로 **비어 있고** Javadoc 예시의 열 이름은 추정값이다 (OI-002, OI-003) |

테스트도 같이 딸려 왔다 — `src/test/.../FileImportTest.java` (POS 8건 + 정산 6건).
같은 이유로 해당 티켓에서 재검토 대상이다.

**왜 이렇게 됐나** — FR-DATA-005("실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수
있다")를 INF-001 의 "대체 입력 경로" 로 읽고, 경로가 **동작하는지**까지 확인하려 한 결과다.
완료 기준이 요구한 것은 대체 경로의 **문서화**였고, 동작 확인까지는 요구하지 않았다.

**같이 봐야 할 것** — 아래 2개는 (A)/(B) 경계에 있다. 지금은 SSAFY Adapter 가 직접 쓰므로
INF-001 에 남기지만, BE-005 가 착수될 때 소유권을 다시 볼 필요가 있다.

| 파일 | LOC | 사유 |
| --- | --- | --- |
| `domain/AccountTokens.java` + `domain/MaskingRules.java` | 122 | 계좌번호 토큰화·마스킹은 NFR-006 이고 BE-005(정규화·멱등성)와 겹친다. PoC 덤프에 원문이 남지 않게 하려고 여기서 먼저 만들었다 |

## 4. MR 설명 초안 (컨벤션 §7.4 Breaking Change)

`docs/conventions/JIRA_GIT_CONVENTION.md` §7.4 는 **환경변수 추가 또는 이름 변경**을
Breaking Change 로 규정한다. 이번 변경이 여기 해당하므로 MR 설명에 아래를 넣는다.

```markdown
## Breaking Change

### 환경변수 추가 (13개)

`.env.example` 에 아래를 추가했다. **팀원은 각자 로컬 `.env` 를 갱신해야 하고,
EC2 `.env` 도 함께 갱신해야 한다.** 갱신하지 않으면 어떻게 되는지는 아래에 적었다.

| 변수 | 기본값 | 안 채우면 |
| --- | --- | --- |
| `ADAPTER_SETTLEMENT` | `mock` | 기본값이 있어 문제없다 |
| `SSAFY_FINANCE_BASE_URL` | 명세 URL | 기본값이 있어 문제없다 |
| `SSAFY_FINANCE_API_KEY` | (없음) | `ADAPTER_FINANCIAL=real` 일 때만 **기동 실패** |
| `SSAFY_FINANCE_USER_ID` | (없음) | `USER_KEY` 도 비어 있으면 **기동 실패**. `userKey` 를 얻을 수단이 없다 |
| `SSAFY_FINANCE_USER_KEY` | (없음) | 문제없다 — 비우면 `USER_ID` 로 계정 API(§2.2)에서 얻는다 |
| `SSAFY_FINANCE_INSTITUTION_CODE` | `00100` | 기본값이 있어 문제없다 |
| `SSAFY_FINANCE_FINTECH_APP_NO` | `001` | 기본값이 있어 문제없다 |
| `SSAFY_FINANCE_CONNECT_TIMEOUT_SECONDS` | `5` | 기본값이 있어 문제없다 |
| `SSAFY_FINANCE_READ_TIMEOUT_SECONDS` | `60` | 기본값이 있어 문제없다 |
| `ACCOUNT_TOKEN_SECRET` | (없음) | `ADAPTER_FINANCIAL=real` 일 때만 **기동 실패** |
| `TOSS_PLACE_BASE_URL` / `_CLIENT_ID` / `_CLIENT_SECRET` | (없음) | `ADAPTER_POS=real` 일 때만 **기동 실패** |

**기본값이 전부 `mock` 이므로 `.env` 를 갱신하지 않아도 로컬은 그대로 뜬다.**
`real` 로 바꿀 때만 값이 필요하고, 그때 비어 있으면 런타임에 조용히 mock 으로
떨어지지 않고 **기동 시점에 어떤 변수가 비었는지 말하며 실패한다** — 시연 데이터가
실데이터로 보이는 사고를 막기 위한 의도된 동작이다.

### compose 변경

`docker-compose.local.yml` · `docker-compose.prod.yml` 에
`x-financial-integration-env` 앵커를 추가하고 `financial-service` ·
`financial-batch` 두 서비스에만 병합했다 (`<<: [*jvm-env, *financial-integration-env]`).
gateway·auth·simulation·notification 컨테이너에는 Credential 을 주지 않는다 —
그 서비스들은 외부 금융 API 를 부르지 않는다.

### 적용 방법

1. `git pull` 후 `.env.example` 의 새 섹션을 자기 `.env` 로 복사한다 (값은 비워도 된다)
2. 로컬 개발은 추가 작업이 없다 — 기본값이 `mock` 이다
3. 실호출 PoC 를 돌리려면 `SSAFY_FINANCE_API_KEY` · `SSAFY_FINANCE_USER_ID` 를 채우고
   `./gradlew :financial-service:test --tests '*SsafyFinancePoCTest'`
   (없으면 이 테스트는 실패가 아니라 **건너뛴다**).
   `userKey` 는 따로 받아 넣지 않는다 — 하네스가 계정 API(§2.2)로 조회·생성해 얻는다
4. EC2 는 배포 전 `.env` 에 같은 섹션을 추가한다.
   `ACCOUNT_TOKEN_SECRET` 은 **첫 배포 전에 정하고 이후 바꾸지 않는다** (OI-015)

### DB Schema 변경

> [!IMPORTANT]
> **BE-004 (`S15P21A308-234`) 에서 V2 가 추가됐다** — 아래 INF-001 기준 설명과 다르다.
>
> ```sql
> -- V2__account_verification_quota_index.sql
> CREATE INDEX account_verification_quota_idx
>     ON financial.account_verification (business_id, requested_at);
> ```
>
> **왜 필요한가** — OI-017 의 사업장 단위 시도 상한은 여러 행을 가로질러 세야 하고,
> 그 집계가 DS-07·DS-08 의 **매 요청**마다 돈다. 인덱스가 없으면
> `account_verification` 이 쌓일수록 모든 소유 확인 요청이 함께 느려진다.
> Redis 캐시가 앞에 있지만 판정 근거는 DB 라 "캐시가 있으니 느려도 된다" 가 성립하지 않는다.
>
> **팀원 로컬 영향** — 인덱스 하나만 추가하는 마이그레이션이라 **V1 을 고치지 않았다.**
> checksum 충돌이 없고 볼륨을 지울 필요도 없다. 기동하면 Flyway 가 V2 를 자동 적용한다.
> `FlywayMigrationTest.v2CreatesTheQuotaIndex` 가 적용과 컬럼 순서를 확인한다.
>
> 컬럼·제약 변경은 없다. 계좌 소유 확인에 필요한 저장 자리는 V1 에 이미 다 있었다.

INF-001 기준으로는 스키마 변경이 없었다. 그 브랜치는 Develop 의 `dd40fa8`
(`refactor!: Flyway 를 ERD 기준 서비스별 V1 하나로 재생성`) 위에 rebase 됐고,
`534a13a` 에서 INF-001 문서 4개를 새 V1 기준으로 정정했다.

### API 계약 변경

INF-001 기준으로는 없었다. **BE-004 에서 `ds.md` DS-07·DS-08 을 고쳤다.**

| 위치 | 변경 | 이유 |
| --- | --- | --- |
| DS-07 `challengeHint` | 예시를 "3자리" → **"4자리"** + 표시명 포함 | 실호출 확인 결과 SSAFY 는 4자리다 (capability-matrix §2.9.1). 3자리로 안내하면 사용자가 틀리고 그 오입력이 시도를 소모한다 |
| DS-07 Status | `409 BANK_ACCOUNT_VERIFICATION_IN_PROGRESS` 추가 | 다른 멱등 키의 동시 요청. 없으면 1원이 두 번 나간다 (OI-039) |
| DS-08 Status | `404 BANK_ACCOUNT_NO_LONGER_AVAILABLE` 추가 | 계좌 소실과 제공자 장애를 구분한다 (OI-038) |
| DS-08 §2 | "재조회도 제공자 목록을 읽는다" 절 추가 | 구현 제약을 계약에 드러낸다 |

**기존 필드의 뜻을 바꾼 것은 없다.** 추가와 예시 정정뿐이라 프런트가 이미 구현한 분기가
깨지지 않는다 — 다만 3자리 입력 필드를 만들었다면 4자리로 고쳐야 한다.

### 범위 밖 선행 구현 (리뷰 시 확인)

INF-001 은 2 SP 검증 작업인데, 아래 3개 파일(618 LOC)은 **BE-007·BE-008·BE-009 범위를
당겨 구현한 것**이다. 지우지 않고 남기지만 **해당 티켓에서 재검토가 필요하다.**

| 파일 | LOC | 원래 티켓 |
| --- | --- | --- |
| `infrastructure/posfile/StandardPosFileParser.java` | 294 | BE-007 · BE-010 |
| `infrastructure/settlementfile/SettlementFileAdapter.java` | 267 | BE-008 · BE-009 |
| `infrastructure/config/SettlementColumnProfile.java` | 57 | BE-008 · BE-009 |

테스트 `FileImportTest.java` (14건)도 같은 범위다. 통과한 테스트는 "우리가 정한 스키마대로
판다" 를 확인한 것이지 "실제 파일이 이 형식이다" 를 확인한 것이 **아니다** — 카드·배달
정산 파일의 실제 샘플은 아직 0건이다 (OI-002, OI-003).

상세와 재검토 항목은 `docs/integration/open-issues.md` §3 에 있다.

### 아직 안 된 것 (완료 기준 미달 항목)

- **12개월 실이력은 이 제공자로 만들 수 없다** — 소급 거래 생성 수단이 없어 PoC 계좌의
  이력은 개설일 당일부터다. 12개월이 필요한 검증은 Seed(mock) 로만 가능하다 (OI-008)
- **12개월 조회 상한 미확인** — 실계좌 이력이 10건뿐이라 부하를 만들 수 없었다.
  페이징 파라미터가 없다는 사실은 그대로다 (OI-010 과 함께 QA-006 에서 본다)
- **외부 상권 데이터(FR-AI-017) 미조사** — 행만 추가하고 범위 판단을 OI-019 로 넘겼다

### 리뷰 전 알아둘 것 (rebase 후 바뀐 것)

**OI-012 해소** — `import_file` 의 컬럼 주석과 UNIQUE 제약이 어긋나던 문제가 새 V1 에서
사라졌다. 제약은 `import_file_file_uq UNIQUE (business_id, file_hash)` 이고 주석도 같아졌다.
제안했던 V4 마이그레이션은 필요 없다. 항목을 닫았다.

**OI-017 정정 — 이전 보고가 틀렸다.** "1원 인증 시도 횟수 카운터를 둘 자리가 없다" 고
적었으나, `financial.account_verification` 에 `attempt_count` · `max_attempts` 와
`account_verification_attempts_ck` 가 이미 있다. 계좌 단위 시도 제한은 값만 정하면
DDL 만으로 구현된다. 남은 공백은 **사업장 단위 상한** 하나다 — `attempt_count` 는 인증 행
단위라 계좌를 바꿔가며 시도하는 경로를 세지 못한다.

또 하나, `account_verification_consumption_ck` 가 `used_at < expires_at` 을 요구하므로
**`expires_at` 은 "코드 입력 시한" 이 아니라 "연결 완료까지의 시한"** 이다. 사용자가
거래내역 확인 → 코드 입력 → 데이터 소스 연결까지 끝내야 한다. **제안값 10분은 재검토가
필요하다.**

**OI-023 신설** — `pos_daily_sales_daily_uq` 가
`(data_source_id, store_id, sales_date, payment_method)` 라 `data_source_id` 가 키에 있다.
Toss Place 연동과 표준 파일 Import 를 같은 매장에 붙이면 **같은 매출이 두 행으로 들어갈 수
있고 DB 는 막지 않는다.** 컬럼 주석도 "여러 소스의 합산·중복 제외는 정규화 규칙으로
검증한다" 로 책임을 애플리케이션에 넘긴다. **BE-010 · BE-018 을 막는 항목이다.**

> 요구사항 대응 관계를 정확히 적는다. FR-REC-001 의 인수 조건은 "POS 매출이 **현금
> 유입으로** 중복 합산되지 않는다" 로, 이벤트 종류를 분리하라는 요구다(그쪽은
> `cash_flow_event` 분리로 이미 지킨다). OI-023 은 **같은 매출이 서로 다른 DataSource 로
> 두 번 적재되는** 다른 축의 중복이고, 더 가까운 조항은 FR-DATA-019(합산 시 중복 계상)다.
> 두 조항 모두 "중복 합산 금지" 를 요구하지만 막아야 하는 지점이 다르다.

**로컬 DB 볼륨** — 기존 볼륨(`s15p21a308_postgres-data`)에는 옛 V1·V2·V3 가 적용돼 있어
새 마이그레이션 세트와 맞지 않는다. **V1 체크섬 불일치 + V2·V3 미해결**로 앱 기동이
막힌다. 볼륨 초기화가 필요하고, 그러면 `core` · `notification` · `simulation` 스키마도 함께
사라진다. **테스트는 Testcontainers 로 빈 DB 를 띄우므로 영향받지 않는다** (233 tests 통과).

### 실호출 PoC 결과 (2026-09-09)

`SsafyFinancePoCTest` **8항목 전부 통과, 연속 2회 동일**. 증거는
`docs/integration/samples/` (마스킹 덤프 2개 + 테스트가 생성한 `ssafy-poc-findings.md`).
`capability-matrix.md` §2.5 에 옮겼다. 주요 결과:

- `transactionUniqueNo` 는 **전역 채번** (두 계좌 교차 생성, 교집합 0건)
- 제공자 응답의 반복 조회 안정성 확인 — 같은 구간 2회 조회 시 건수·합계·`external_record_id` 목록 동일. **FR-DATA-011 의 저장 멱등성은 확인하지 않았다** (DB 를 거치지 않았다 — BE-005 등 저장 경로의 통합 테스트로 남긴다)
- 잔액 정합성 확인 — `transactionAfterBalance` 누적 == `accountBalance`
- **명세표 오류 발견** — 입금·출금 API 의 `transactionBalance` 는 TYPE=`Long` 이라고
  적혀 있으나 실제로는 문자열만 받는다 (숫자 → `Q1001`). OI-020 참고
```

## 5. 다음 단계 (후행 작업이 이 문서를 어떻게 쓰는가)

| 작업 | 이 문서에서 먼저 해결해야 하는 것 |
| --- | --- |
| QA-001 | 없음 — capability-matrix 의 `CONFIRMED`/`ASSUMED`/`UNKNOWN` 구분을 그대로 검증 항목으로 쓴다 |
| 전 작업 공통 | **OI-022 (연동원 담당자 미지정 3건)** — 담당자가 없으면 OI-001·OI-002·OI-003 이 진행되지 않는다 |
| BE-001 | 없음 |
| BE-003 | ~~OI-005 · OI-018~~ **둘 다 해소됐다 (2026-09-10)** — OI-005 Q1 = D, OI-018 = 합성 주소 + 사업장 단위. 착수함 (`S15P21A308-233`). 남긴 것: **OI-025 (Gateway 프록시 없이는 외부 호출 불가)** · OI-026 · OI-027 · OI-028 · OI-029 · OI-030 · OI-031 · OI-032 · OI-033 · **OI-034 (Redis 장애 시 503 — 확정)** |
| BE-004 | **OI-033 (2026-09-18 승인 구현: 사업장별 자격증명·공개 Gateway 연결, 실제 제공자/공유환경 확인 별도)** · **OI-017 (1원 인증 시도 제한·만료 — 제공자가 막지 않으므로 우리가 구현한다)** · **OI-030 (`av_` 로 발급해야 한다 — 다른 값을 쓰면 배포된 DS-02·04 가 전부 400)** · OI-021 (계좌 B 사용). ~~OI-005 · OI-018~~ 해소됨 |
| DS-07 / DS-08 계약 | **OI-017** — 시도 제한·만료 파라미터가 API 계약에 드러나야 한다. 현재 `ds.md` 는 429 시도초과 / 410 만료 응답만 정의하고 **임계값·만료 시간을 어디에도 적지 않는다.** 값이 정해지면 계약 문서에 명시한다 |
| BE-005 | 없음 — H1007 제약과 `source_fingerprint` 규칙이 확정됐다. 단 **OI-024 (불완전 슬라이스 저장 계약)** 를 구현하고, §3 의 `AccountTokens`·`MaskingRules` 소유권과 **OI-021 (멱등성 검증은 계좌 A 에서)** 를 지킨다. **OI-029 (`opened_at` 을 저장할지 — 저장하면 `NO_SOURCE_DATA` 를 낼 수 있다)** 도 여기서 판단한다 |
| BE-006 | OI-014 (버리는 부채 필드) · **OI-005 Q2 (대출 OAuth 토큰을 어디 둘지 — 착수 전 결정. B 또는 C, 현재 기울기는 C)** |
| BE-007 | OI-001 (real 경로만. 표준 파일 경로는 열려 있다) · **§3 `StandardPosFileParser` 선행 구현 재검토** |
| BE-008 / BE-009 | **OI-002 / OI-003 (최우선)**, OI-016 · **§3 `SettlementFileAdapter`·`SettlementColumnProfile` 선행 구현 재검토** |
| BE-010 | OI-004, OI-012 · §3 `StandardPosFileParser` 검증 규칙 재검토 |
| BE-018 | OI-009, OI-013 · **Develop 에 새로 들어온 `financial/ai/toolgateway/` 의 `SourceType`·`ToolBasis` 가 `field-mapping.md` 의 `source_type`·근거 표시와 개념이 겹칠 수 있다. 착수 시 두 정의가 어긋나지 않는지 확인 필요** |
| AI-10~13 | **OI-019 (외부 상권 데이터가 INF-001 범위인지)** |
