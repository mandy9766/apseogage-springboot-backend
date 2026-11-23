# 카드 프리셋·효과 상세·직접 입력 — BE-030

> 2026-09-11 검토 보완: 사용자 정의 효과 토글·빈 효과 입력 검증과 최신 발행 검증은
> [후속 Spec](2026-09-11-card-presets-validation-fix-be030.md)을 따른다. 아래는 최초 구현 이력이다.

상태: **2026-09-10 사용자 승인 범위의 내부 구현·전체 DB 테스트·독립 리뷰 완료**. 사용자 요청으로 로컬 Docker를 복구한 뒤 전체 533개 테스트와 JAR 빌드를 통과했다. 공개 API 계약 READY 승인과 구분한다. [실행 계획](2026-09-10-card-presets-be030-plan.md)을 따른다.

## 업무와 출발점

- 업무: [S15P21A308-278 / BE-030](https://ssafy.atlassian.net/browse/S15P21A308-278).
  Jira 제목은 `[BE-030] 카드 프리셋·효과 상세·직접 입력 구현`, 실제 Assignee는 `jaemyungp47`, 상태는 To Do로 확인했다. 설명/통합 정의서의 과거 최태선 표기와 실제 배정을 구분한다.
- 사용자 요청: 다음 인계 업무 진행. 기존 프론트가 있고 실제 공개 경로가 준비되면 같은 작업에서 연결한다.
- 기존 승인 worktree `.worktrees/be-card-scenario`를 재사용해 최신 Develop `0312796`에서
  `feature/be-card-presets-S15P21A308-278`을 만들었다. 새 worktree를 만들지 않았다.
- 선행 276 / BE-028은 병합됐다. 277 / BE-029 `adfaaa7`은 원격 브랜치에만 있고 Develop에는 아직 없다.
  첫 카탈로그 증분은 277 저장 코드에 의존하지 않는다. 다른 브랜치 병합/커밋 복사는 하지 않았다.
- 원래 폴더의 418 / INF-008·NFR-011·024 미커밋 변경과 무관한 `ai.zip`은 보존한다.

## 기준 문서

- [FR-SCN-003~017·021·029](../requirements/FR-SCN.md), [BR-034·042·047](../requirements/BR.md),
  [NFR-007·010·011·020·026](../requirements/NFR.md).
- [통합 정의서 BE-030](../요구사항%20정의서.md#work-be-030), [최종 프로토타입 기준](../PROTOTYPE_FINAL_ALIGNMENT.md),
  [v6 기준](../PROTOTYPE_V6_ALIGNMENT.md).
- [CARD-01~03·09·10](../api-spec/endpoints/card.md), [CardEffect](../api-spec/card-effect.md),
  [공통 규약](../api-spec/common.md), [API 구현 준비 기준](../api-spec/AGENT_RULES.md).
- [고정 아키텍처](../아키텍쳐_v2.html), [스키마 소유권](../schema-ownership.md),
  [ERD](../ERD.sql), [Event](../event-contract.md), [SDD 가이드](../SDD%20가이드.md).
- 로컬 최종 원본 `C:/Users/SSAFY/Downloads/앞서가게 프로토타입 (오프라인).html`의
  포함 HTML을 문자열로 해석해 `PICK_CATS`·`RIPPLE`을 대조했다. 데모 스크립트를 실행하거나 금융 숫자를 구현 규칙으로 복사하지 않았다.

## 확인한 기존 구현

최신 Develop에는 Simulation `card/`의 README·레이어 골격과 V7 저장 기반이 있다. 프리셋 카탈로그·CARD-01 Controller는 없다.

원격 `feature/fe-card-library-S15P21A308-302` `3fd9556`의 다음 파일을 읽었다.

- `frontend/src/entities/scenario-card/presets.ts`, `model.ts`: 공통 26개와 업종별 20개 검토 초안, 내부 표시 타입.
- `frontend/src/features/card-library/api.ts`: CARD-10 분류 제안용 adapter. CARD-01 실제 조회·카드 저장 연결이 아니다.
- `docs/specs/2026-09-08-card-library-fe012.md`: 프론트 모델은 HTTP DTO가 아니며 CARD-01~03 승인 후 adapter로 연결한다는 경계.

따라서 302의 선택·검색·금액 편집 UI를 다시 만들지 않는다. 향후 공개 조회 응답을 기존 표시 모델에 연결한다. 302에 기록된 406개 테스트 등은 이번 실행에서 재검증한 결과가 아니다.

## 접근 방법

| 방법 | 장점과 제한 |
| --- | --- |
| **권장: 기본 26개 내부 카탈로그·직접 입력 정의부터 구현** | 최신 Develop에서 독립 진행한다. 원본 ID/표시 정보와 값 확정 경계를 검증하고, 미합의 효과는 실행 변환을 막는다. CARD-01 확정 이후 공개 adapter를 연결한다. |
| 302의 46개 표시 모델을 그대로 서버 DTO로 사용 | 빠르게 일치시킬 수 있으나 업종 확장·임의 유형·단위 추론까지 미승인 계약으로 고정하게 된다. 채택하지 않는다. |
| 277·302·228 병합과 전체 공개 계약 합의까지 기다림 | 통합 검증은 수월하지만 독립 카탈로그 구현도 멈춘다. 이미 완료된 코드는 재사용하되 첫 증분 전체를 이에 묶지 않는다. |

사용자가 이 문서의 권장 범위를 확인하고 `ㅇㅇ`로 구현을 승인했다. 승인은 아래 내부 모델/검증에 한정하며 공개 API 전체의 READY 승격, 다른 브랜치 병합 또는 원격 발행을 포함하지 않는다.

## 승인된 첫 구현 범위

### 카탈로그

- Simulation `card/domain`에 불변 프리셋·입력 정의, `card/application`에 목록/선택 유스케이스,
  `card/infrastructure` 또는 서비스 리소스에 고정 카탈로그를 둔다. 이 정적 제품 정의를 위해 새 DB 테이블이나 Migration을 만들지 않는다.
- 최종 원본의 26개·6개 분류·순서·제목·아이콘을 유지한다. 연동 시 불필요한 ID 재발급을 피하도록 302의 26개 `presetId`를 재사용하는 내부 매핑을 제안한다. 공개 ID 계약 확정과는 구분한다.
- 기본 목록의 카테고리/검색은 안정적인 순서로 필터링한다. HTTP `page/size`·검색 파라미터 정책은 아래 OQ를 확정한 공개 adapter의 책임이다.
- 표시 예시와 사용자 입력값을 분리한다. 새 인스턴스의 금액·비율·기간은 비어 있으며 프리셋 예시나 AI 수치로 채우지 않는다. 수정은 선택한 인스턴스에만 적용하고 카탈로그·다른 인스턴스는 불변이다.

### 직접 입력과 효과 정의

- 정수 원(KRW)·비율(RATE)·일수(DAY), 일회 총액·매월·회차별 의미를 명시적으로 구분한다. `PER_EXECUTION` 하나로 월 급여와 장비 총액을 동일하게 취급하지 않는다.
- 입력의 null/0, DIRECT/BUTTERFLY 역할, 증감 방향, 단위·출처·사용자 확인, 분모·기간을 각각 보존한다.
- 매출 비율은 기본 예상 매출, 지출 나비효과는 기본 예상 운영비/선택 비용 항목 기준이다. 비용 감소를 수입 증가로 변환하지 않는다. 매출 감소를 비용 증가로 변환하지 않는다.
- 사용자 정의 입력은 명시적으로 선택한 공통 효과와 입력 의미를 사용한다. 제목/키워드/데모 문구에서 금액·방향·주기·분모를 확정하지 않는다.
- 입력 검증은 값과 단위의 정합성·미완성 표시까지다. 279 / BE-031의 Twin 참조·겹침·전체 실행 검증과 277의 영속 CRUD를 중복 구현하지 않는다.
- 미합의 유형/시간 의미는 내부 검토 상태로 보존하고 실행 가능한 CardEffect로 변환하지 않는다. 카드 이름에 대한 검토 상태를 조용히 숨기거나 가짜 성공으로 반환하지 않는다.
- RANGE는 고급 REVIEW 범위로 유지한다. CARD-09 요약이나 CARD-10 AI 추천은 이번 카탈로그에서 새로 구현하지 않는다.

### 기본 26개와 입력 매핑 검토

아래 식별자·분류는 기존 FE와의 재사용 대상이다. 오른쪽은 서버 변환 시 확인할 의미이며 모든 항목의 공개 effectType이 승인됐다는 뜻이 아니다.

| 분류 | presetId | 카드명 | 입력 의미/검토 사항 |
| --- | --- | --- | --- |
| STAFF | hire-staff | 직원 채용 | 월 급여 KRW |
| STAFF | hire-part-timer | 알바 채용 | 월 인건비 KRW |
| STAFF | raise-pay | 급여 인상 · 보너스 | 월 증액과 일회 보너스 구분 필요 |
| STAFF | change-work-hours | 근무시간 변경 | 대상 인건비와 증감 의미를 사용자 확인 |
| STAFF | use-outsourcing | 외주 활용 | 회차 비용 KRW; 월 고정비로 강제하지 않음 |
| FACILITY | buy-coffee-machine | 커피머신 구매 | 장비 총액 KRW |
| FACILITY | rent-equipment | 장비 렌탈 | 월 렌탈료 KRW |
| FACILITY | interior-renovation | 인테리어 공사 | 공사 총액 KRW; 휴업 손실 자동 입력 없음 |
| FACILITY | expand-store | 매장 확장 · 이전 | 직접 총액 KRW; 임대료/채용 효과 자동 입력 없음 |
| FACILITY | maintenance | 리모델링 · 유지보수 | 일회 수리비와 정기 유지비 구분 필요 |
| MARKETING | run-ads | 광고비 집행 | CARD-01 예시의 회차 광고비와 302의 월 반복비 차이 확인 |
| MARKETING | join-delivery-app | 배달앱 입점 | 고정 매출 증가/판매량 비율/수수료는 서로 다른 의미; 임의 변환 금지 |
| MARKETING | launch-new-menu | 신메뉴 출시 | 초기 준비비와 반복비 구분 필요 |
| MARKETING | raise-price | 가격 인상 | 가격 원인·대상·입력 단위 확인; 예시 매출 증가 KRW를 확정 수입으로 사용하지 않음 |
| MARKETING | membership-coupon | 멤버십 · 쿠폰 | 할인 비용/가격 감소의 대상과 기준 확인 |
| FINANCE | repay-loan | 대출 상환 | 상환 총액 KRW; 대출 대상/이자 감소는 별도 근거 |
| FINANCE | take-loan | 추가 대출 | 원금 유입 총액 KRW; 상환액/이자 자동 생성 없음 |
| FINANCE | renegotiate-rent | 임대료 재계약 | 기존 비용 증감 KRW; 수입으로 전환하지 않음 |
| FINANCE | tidy-insurance-tax | 보험 · 세금 정리 | 대상 비용 증감/주기 확인 |
| OPERATION | change-supplier | 원재료 거래처 변경 | 직접 전환 비용과 원가 변화 구분 |
| OPERATION | bulk-purchase | 대량 선구매 | 회차 총액 KRW; 기존 원가와 중복 차감하지 않음 |
| OPERATION | improve-inventory | 재고 관리 개선 | 도입 비용과 반복 사용료 구분 필요 |
| EXTERNAL | material-price-rise | 원재료비 상승 | 대상 원가/금액·비율·원인 확인; 데모 70만원 자동 적용 없음 |
| EXTERNAL | settlement-delay | 정산 지연 | DAY와 대상 정산 구분; 매출 손실·불필요한 KRW 입력으로 변환하지 않음 |
| EXTERNAL | revenue-drop | 매출 급감 | 매출 감소 방향; 302의 비용 증가 매핑 재사용 금지 |
| EXTERNAL | sudden-expense | 돌발 지출 | 일회 총액 KRW |

업종별 추가 20개는 302의 검토 초안으로 보존하며 첫 26개 기본 카탈로그에 자동 편입하지 않는다. FR-SCN-011·012의 세부 사례(임시 휴업·지급일 등)는 이 26개 명칭과 완전히 같지 않다. 관련 입력 변형/사용자 정의 효과 매핑을 확정하기 전 전체 요구사항 충족으로 보고하지 않는다.

## 공개 연결의 선행 조건과 미결정 항목

| 항목 | 현재 근거 | 이번 처리/후속 결정 |
| --- | --- | --- |
| CARD-01 준비 상태 | `endpoints/card.md` CARD-01은 REVIEW | 내부 카탈로그 구현과 구분한다. 공개 구현 전에 필수 계약 확인 |
| 조회 인증 | CARD-01은 전역 `/api/v1/card-presets`, Bearer 필수. 공통 규약도 전역으로 분류 | 조회 자체에 AUTH-I01 사업장 권한을 잘못 강제하지 않는다. JWT 검증·Nginx/Gateway→Simulation 공개 경로는 필요 |
| 실제 Gateway 경로 | Develop과 228 `7b7a27b`에 CARD-01 경로 없음 | 418/JWT 통합과 공개 조회 adapter를 함께 검증할 시점에 재확인 |
| 조회/검색/페이지 | Query는 category/page/size이나 FE 설명은 검색을 언급. 기본값/허용 크기/잘못된 page 오류가 불명확 | 검색의 서버/클라이언트 책임, 페이지 기본값·범위·오류를 공개 계약에서 명시해야 함 |
| catalog 범위 | Jira·최종 기준 26개/6분류, 302는 추가 20개·industry 미승인 제안 | 기본 26개 우선. 업종 확장/필터는 별도 합의 후 반영 |
| 효과 목록/단위 | 공통 계약의 effectType은 `등`으로 열려 있고 302에 RECURRING_INCOME·SETTLEMENT_DELAY 제안이 있음 | 이름·단위·시간 기준·물리 저장 매핑을 유한 목록으로 합의. 기존 코드를 승인 근거로 삼지 않음 |
| 광고비/매출 감소 | CARD-01 광고 예시는 ONE_TIME_EXPENSE/PER_EXECUTION, 302 run-ads는 RECURRING_EXPENSE. revenue-drop은 RECURRING_EXPENSE/INCREASE | 회차/월 의미와 매출 감소를 비용 증가로 취급하는 차이를 합의 없이 숨기지 않음 |
| 프론트 DTO 차이 | 302에는 exampleValue/industries/contractNote 등 FE 내부 필드가 존재 | 서버 내부 객체를 그대로 공개하거나 FE 내부 타입을 API로 고정하지 않음 |
| 카드 저장 | 277은 미병합, CARD-02~03·SCN-02~03 REVIEW, AUTH-I01 미작성 | 실제 저장/복원은 277·285 및 333/410/418 준비 후. 278 카탈로그 조회와 구분 |

카드 저장에는 사업장·매장 권한 확인이 필요하지만 전역 카탈로그 조회까지 같은 의존성으로 막지 않는다. 공개 계약과 실제 인증 경로가 준비되면 사용자 상시 지시에 따라 기존 FE에 공통 API 클라이언트로 연결하고 실제 HTTP를 검증한다. Private 직접 호출·샘플 성공 대체는 사용하지 않는다.

## 변경 파일과 검증 범위

- 구현: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/` 내부 카탈로그/입력 정의,
  해당 단위 테스트. 공개 adapter/FE 연결은 준비 조건 충족 시 범위를 갱신한다.
- 문서: 이 Spec, CURRENT_STATE, 구현 시 카드 도메인 README. 공개 합의가 이뤄지면 CARD-01·CardEffect 매핑 문서도 함께 수정한다.
- 새 DB/Event/Engine 계산 규칙 변경은 계획하지 않으며 고정 아키텍처·UI·V1~V7은 유지한다.
- 테스트: 기본 26개/6분류/ID·참조 무결성, 목록 필터, 인스턴스 수정 시 원본 불변,
  null/0·원/비율/일수·확인 전 값 보존, 비용 감소와 매출 감소 구분, 미합의/미완성 입력의 실행 변환 차단.
- 내부 증분 구현 후 Simulation 테스트·JAR 빌드를 실행한다. 공개 연결 시 FE 매핑·실패/재시도·실제 HTTP를 별도로 검증한다.

## 문서 정합성 범위

| 문서 | 이번 처리와 이유 |
| --- | --- |
| 이 Spec·실행 계획·CURRENT_STATE·card README | 승인된 내부 범위, 입력의 경계, 실제 검증과 공개 연결 선행 조건을 기록 |
| FR/NFR/BR·통합 요구사항 정의서 및 대응 Excel | 기존 요구사항 중 첫 내부 증분을 구현한다. 제품 의미나 인수 기준 변경이 없어 수정하지 않음. 전체 BE-030 완료로 표시하지 않음 |
| CARD-01·CardEffect·v6 API 매핑 | 공개 계약은 REVIEW 유지. 내부 enum/값 객체를 HTTP 계약으로 승격하지 않음 |
| ERD·스키마 소유권·Migration | 정적 카탈로그와 입력 검증은 영속 구조를 바꾸지 않음 |
| Event·고정 아키텍처 | 새로운 메시지·서비스 경계·Engine 경로 변경 없음. 고정 HTML은 수정하지 않음 |
| 최종 프로토타입·기존 FE·과거 병합 Spec | 표시 기준과 과거 이력을 보존. 아직 없는 공개 API를 샘플 성공으로 대체하지 않음 |

## 이번 수행 결과

실시간 Jira·원격 코드·계약·최종 원본을 확인한 뒤, 사용자 승인에 따라 내부 카탈로그와 입력 검증을 구현했다.
이번 구현 시 다시 fetch한 Develop `0312796`, 277 `adfaaa7`, 302 `3fd9556`, 228 `7b7a27b`는 조사 시점과 같다.
Develop/228에 실제 `card-presets` 공개 경로가 없고 CARD-01은 REVIEW이므로 FE 연결 조건은 충족되지 않았다.

- `CardPresetService`가 26개 불변 정의의 카테고리/제목 검색과 새 선택을 제공한다. 알 수 없는 ID는 기존 RESOURCE_NOT_FOUND 오류로 처리한다.
- 정의와 선택 입력을 분리하고 입력 수정 시 새 선택을 만든다. 금액/일수는 nullable Long, 비율은 BigDecimal로 보존하며 미입력과 0을 구분한다.
- 직접 입력은 명시적으로 공급한 의미만 사용한다. 미입력·잘못된 값·검토 사유를 구분하며 내부 검증 결과의 `resolved`는 Engine 실행 가능 여부가 아니다.
- 필수 직접 입력 비활성화는 검증 오류다. 카탈로그 ID로 원본 정의를 조회해 검토 사유를 유지하고, 호출자가 바꾼 정의와 수치만으로 검토 상태를 우회하지 못하게 한다.
- 안내는 수치 예시를 제외한 정성 문구다. 사용자 정의 효과는 단위·금액 의미·방향·분모의 지원 조합을 검사한다. 선택 비용 항목 분모는 별도 보존하며, 아직 지원하지 않는 비용 참조는 검토 상태로 남긴다.
- 생성·검증이 공통 의미 조합 규칙을 사용하므로 사용자 정의의 검토 플래그를 바꿔도 미지원 조합을 확정할 수 없다. 단위가 없으면 예외 대신 구조화된 미입력 결과를 반환한다.
- RATE는 소수점 6자리 정밀도를 검사한다. 활성 BUTTERFLY 비율은 기존 `card-effect.md`의 v6 입력 범위인 0~0.60을 따른다. 직접 비율까지 이 상한을 확장하거나 277의 별도 저장 규칙 전체를 새로 승인한 것이 아니다.
- 최종 리뷰 수정 후 신규 단위 테스트 **2개 suite·27개, 실패/오류 0개**를 통과했다. 미구현 상태와 각 회귀 결함의 실패를 확인한 뒤 구현·수정했다.

이번 전체 재실행 명령은 Java 21 Gradle의 `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue`다.
기존 워크스테이션 UTF-8 컴파일 init script를 사용했으며 빌드 설정·의존성을 바꾸지 않았다.

| 검증 | 이번 실제 결과 |
| --- | --- |
| 구현 전 전체 테스트 | 465개 중 112개 실패. Docker provider 초기화와 후속 Spring context 오류 |
| 최종 리뷰 수정 후, Docker 복구 전 전체 테스트 | **114개 suite·492개 중 112개 실패**, 오류/건너뜀 0. Docker provider 관련 초기 실패 6개와 후속 context threshold 실패 106개. 당시에는 전체 미통과 |
| 전체 실행에 포함된 신규 테스트 | 27개 모두 통과 |
| JAR | `bootJar` 실행 완료, `simulation-service-0.0.1-SNAPSHOT.jar` 생성 확인. 전체 명령은 test 실패 때문에 exit 1 |
| FE·실제 HTTP | 코드 변경·검증 없음. CARD-01 공개 경로가 준비되지 않아 실제 연동 미완료 |

복구 전 Docker Desktop은 Inference manager의 로컬 `dockerInference` 소켓 접근 오류로 시작하지 못했다.
당시 소켓 파일 자체를 백업 이름으로 바꾸는 시도도 같은 접근 오류로 실패했다. Docker 데이터/설정 삭제·초기화는 하지 않았다.
기존 deprecated API와 JVM bootstrap classpath 공유 경고는 남는다. 이전 277/302 검증은 위 결과에 포함하지 않았다.
작업별 리뷰와 전체 변경 리뷰의 결함을 회귀 테스트와 함께 수정했으며, 최종 수정 재검토에서 미해결 Critical/Important 항목이 없음을 확인했다.
커밋·푸시·MR·Jira 상태 변경은 하지 않았으며 원래 작업 폴더의 418 변경과 ai.zip을 보존했다.

## Docker 복구 후 재검증

2026-09-10 사용자가 반복되는 Docker 오류의 진단·수정을 요청했다. 이번 복구는 S15P21A308-278 / BE-030의 전체 검증을 막던 로컬 개발환경을 대상으로 한다.

- 직접 원인: Docker Desktop 4.83.0이 기존 `%LOCALAPPDATA%/Docker/run/dockerInference`를 제거하지 못해 Inference manager 초기화에서 종료됐다. 로그는 `The file cannot be accessed by the system`을 기록했다. 재실행해도 같은 런타임 경로를 다시 사용하므로 실패가 반복됐다.
- Windows 11 build 26200에서 동일한 실패와 폴더 이름 변경 우회가 [Docker 이슈 #554](https://github.com/docker/desktop-feedback/issues/554)에 보고돼 있다. 이 PC에서 최초 비정상 종료를 일으킨 사건이나 파일시스템 손상의 내부 원인까지 확정한 것은 아니다. `ReparsePoint` 속성만으로 고장을 판단하지 않는다.
- 정상 종료가 시간 초과돼 공식 `docker desktop stop --force --timeout 20`으로 오류 프로세스를 종료했다. 종료 확인 후 각 폴더가 알려진 0바이트 소켓만 포함하고 실제 디렉터리임을 검사했다.
- `%LOCALAPPDATA%/Docker/run` → `run.stale.be278-20260910`, `%LOCALAPPDATA%/docker-secrets-engine` → `docker-secrets-engine.stale.be278-20260910`으로 이름을 바꾸고 원래 경로를 새로 만들었다. 기존 백업은 보존하며 Docker 이미지·컨테이너·볼륨·WSL 디스크·설정은 삭제하거나 초기화하지 않았다.
- Docker를 다시 시작해 Linux Engine **29.6.2**의 `docker info` 정상 응답과 기존 PostgreSQL·Redis·Kafka·AI 컨테이너 4개의 healthy 상태를 확인했다. 실제 Testcontainers DB 생성·테스트·정리도 성공했다. 기존 서비스가 동작 중이므로 추가 종료/재시작 시험은 하지 않았으며, Docker 제품 자체의 재발 가능성을 제거한 패치는 아니다.

복구 후 동일한 Java 21/UTF-8 컴파일 환경에서 `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue --console=plain`을 실행했다. 23:43 KST 완료, **exit 0 / BUILD SUCCESSFUL (2분 17초)**다.

| 검증 | 복구 후 직접 확인한 결과 |
| --- | --- |
| 전체 Simulation 테스트 | **114개 suite·533개 테스트**, 실패 0·오류 0·건너뜀 0. 완료된 실행의 XML을 새로 집계 |
| 신규 프리셋 테스트 | CardPresetServiceTest 7개 + PresetInputValidatorTest 20개 모두 통과 |
| PostgreSQL 기반 검증 | Testcontainers 연결 및 기존 Migration·저장/Outbox/Job 테스트 포함 통과 |
| JAR | 97,022,149바이트 `simulation-service-0.0.1-SNAPSHOT.jar` 생성, 전체 빌드 성공 |
| FE·실제 공개 HTTP | 이번 복구에서 변경·실행하지 않음. 앞서 확인한 CARD-01 계약/공개 경로 미준비 상태를 연동 완료로 변경하지 않음 |

애플리케이션 구현·테스트·빌드 설정 수정 없이 통과했다. 위 복구 전 실패 기록은 과거 증거로 보존한다. 재발 시 로그와 서비스 상태를 먼저 확인하고 Docker를 정상 종료하는 방식으로 다루며, 볼륨 삭제나 factory reset을 일반 해결 절차로 사용하지 않는다.

## 커밋·푸시 인계 준비

2026-09-10 사용자가 현재 S15P21A308-278 / BE-030 변경의 커밋·푸시를 별도로 승인했다. 새로 fetch한 Develop은 작업 기준과 같은 `0312796`이며 추가 병합은 하지 않았다.
발행 전 같은 전체 명령을 다시 실행해 **23:54 KST, 114개 suite·533개 테스트, 실패/오류/건너뜀 0개, BUILD SUCCESSFUL (2분), exit 0**을 확인했다. 신규 27개와 ArchUnit 규칙 7개를 포함하며 JAR도 다시 생성했다.
공개 API·FE·CI 검증은 이번 실행에 포함하지 않는다. 구현 코드 7개·테스트 2개·문서 4개만 발행 대상으로 검토하며, 원래 폴더의 418 변경·ai.zip·로컬 하네스·빌드 결과·Docker 백업 폴더는 제외한다.
공개 계약/실제 경로 미완료를 표시하는 Draft MR 제목과 현재 템플릿 기반 본문을 저장소 밖에 준비한다. MR 생성·Reviewer 지정·승인·병합은 수행하지 않는다. 앞선 미커밋 표기는 해당 시점의 기록이며 발행 결과와 SHA는 Git 이력 및 MR 인계 파일을 따른다.
