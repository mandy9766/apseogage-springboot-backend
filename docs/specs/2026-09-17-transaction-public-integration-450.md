# S15P21A308-450 · TX-01~05 거래 검토 공개 연결

상태: 2026-09-17 사용자 권장 설계안 승인. TX-01은 저장된 거래·출처 종류를 그대로 공개한다. TX-02~05는 449 승인 계약을 유지한다.
요구사항: FR-NORM-001·002·008·009·010·011, FR-DATA-013, NFR-006·011.

## 1. 작업 기준과 보존

- Develop `45a9b88a`. 변경 없는 기존 `tx449-contract-final` 작업 폴더에
  `feature/be-fe-transaction-integration-S15P21A308-450` 브랜치를 생성했다.
- 기본 예상 259/448, 미커밋 303/306/311/437, 진행 중 301의 코드를 수정하지 않는다.
- 고정 아키텍처를 따른다: FE → Gateway → Financial, Auth 권한과 내부 ID 매핑 재사용.
- 현재 거래 수정은 과거 Twin 월별 근거 조회와 분리한다. 완료된 426 Spec을 수정하지 않는다.
- 커밋·푸시·MR·Jira 개발 상태 변경·운영 데이터 작업은 이 요청에 포함되지 않는다.

## 2. 확인한 구현

- `transaction/presentation/TransactionClassificationController.java`에 FIN-I16~19
  분류·규칙·되돌리기·범위 조회가 있다. 저장/동시성/되돌리기를 다시 만들지 않는다.
- Gateway에는 TX 공개 Controller가 없다. REC 권한 매핑과 InternalRestSupport를 재사용한다.
- Financial TX 응답은 전역 NON_NULL 설정 때문에 nullable 키 보존을 명시해야 한다.
- TX-05 내부 matchCondition.storeId는 숫자다. Gateway에서 요청한 공개 storeId로 변환하며
  하류 숫자가 검증된 매장과 일치하는지 먼저 확인한다.
- 현재 `twin-review`는 반복 후보 REC 화면이다. REC의 rp_와 거래 cfe_를 섞지 않는다.
- 프로토타입 ClassifyModal은 임의 문자열 입력과 닫기만 수행한다. 실제 분류 저장 API는
  고정 TransactionCategory만 받으므로 자유 문자열을 새로운 분류 코드로 보내지 않는다.

## 3. TX-01의 미확정 표현과 권장안

현재 TX-01은 eventType을 SALES/SETTLEMENT/EXPENSE/TRANSFER 네 값,
sourceType을 BANK_ACCOUNT/POS/CARD_SETTLEMENT/DELIVERY_SETTLEMENT/USER_INPUT으로 적는다.
저장된 BANK_TRANSACTION·LOAN·SCENARIO 및 출처가 명확하지 않은 정산을 모두 정확하게
이 다섯 값으로 변환하는 결정표가 없다. 일반 입금을 매출로, 대출을 일반 계좌로,
시나리오를 사용자 입력으로 단정하지 않는다.

**권장안 A: TX-01 eventType/sourceType은 기존 저장 도메인의 종류를 그대로 공개한다.**
내부 PK나 개인정보가 아닌 열거 코드다. 상세는 TX-10도 이미 같은 어휘를 사용한다.

- eventType: BANK_TRANSACTION/POS_SALE/SETTLEMENT/PAYROLL/RENT/UTILITY/MATERIAL/
  LOAN_REPAYMENT/TAX/EQUIPMENT/INTERNAL_TRANSFER/OWNER_INJECTION/OWNER_WITHDRAWAL/USER_PLANNED.
- sourceType: BANK/POS/SETTLEMENT_FILE/LOAN/USER/SCENARIO.
- UI는 기존 한글 출처/종류 표기를 사용한다. category의 12개 값은 변경하지 않는다.
- classificationSource는 449에서 결정한 USER_INPUT/MERCHANT_RULE/AI_INTERPRETED/
  FINANCIAL_DATA/UNCLASSIFIED와 양쪽 저장 어휘 호환을 유지한다.
- 대안 B: 기존 축약 어휘를 유지하고 각각에 UNKNOWN을 추가한 명시적 변환표를 승인한다.
  기존 소비자 호환에는 유리하지만 정보가 줄고 같은 거래의 감사 조회와 어휘가 달라진다.
- 기존 TX-01 공개 소비자가 없음을 확인했다. 승인 후 공개 명세와 DTO/OpenAPI/FE를 함께 맞춘다.

나머지 조회 정책안:

- KST from/to 양 끝 날짜 포함, 기본 최근 3개월, 최대 24개월. 종료일 다음날 미만 조회.
- page 0부터, size 기본20/최대100, 유효 일시 내림차순과 고유 ID로 안정 정렬.
- 발생 시각 또는 예정 시각으로 조회한다. 둘 다 없는 행을 임의 날짜로 채우지 않는다.
- excluded=false는 분석 제외 행 생략, true는 포함. 같은 필터를 목록/건수/합계에 적용한다.
- summary는 페이지가 아닌 전체 필터 결과. 여러 원천이 섞인 거래 금액 합계를 실제 계좌
  잔액이나 매출로 표시하지 않는다. 실제 입출금 설명은 BANK·OBSERVED 자료와 구분한다.
- UNCLASSIFIED는 category=UNKNOWN 또는 미분류 출처, NEEDS_REVIEW는 review_status,
  CONFIRMED는 저장된 사용자 확인 상태로 조회한다. 한 요청의 classification은 한 값이다.
- twinVersion은 449에서 확정한 동일 사업장·매장의 마지막 포함 버전 또는 null이다.
  현재 변경 반영 완료를 나타내지 않는다. 원본 없는 sourceId도 null 키를 보존한다.

## 4. 승인된 TX-02~05 연결 방식

- authenticated GatewayUserContext에서 사용자·사업장·매장 매핑을 검증한다.
- 공개 cfe_/rule_ 식별자를 검증하고 Financial에 검증된 내부 헤더만 전달한다.
- 요청 필드/enum/길이와 페이지를 검증한다. 외부 actor/내부 숫자 범위를 허용하지 않는다.
- timeout과 redirect/비정상 성공 응답은 안전한503. 공개 오류는 계약 코드와 HTTP가
  일치할 때만 통과시키고 내부 원문 메시지·추가 필드를 전달하지 않는다.
- TRANSACTION_NOT_FOUND/RULE_NOT_FOUND404, RULE_NOT_REVERTIBLE/
  CLASSIFICATION_SCOPE_CHANGED/TRANSACTION_LOCKED409를 보존한다.
- 공개 응답 DTO는 allowlist와 명시적인 nullable 키를 사용한다.
- 규칙 USER_INPUT+revertible=false는 정상이다. 되돌리기 가능하지 않은 규칙을 활성 버튼으로
  보여주거나 성공으로 바꾸지 않는다. 허용된 되돌리기의 skippedCount를 표시한다.

## 5. 기존 화면 연결

- 원본 거래 확인 목록·620px 분류 모달·버튼·간격을 유지한다. 신규 대시보드를 만들지 않는다.
- REC 후보 화면을 없애지 않는다. 거래와 반복 후보를 명확히 구분한 진입으로 연결한다.
- 분류는 기존 12개 category 선택. 프로토타입의 직접 입력은 기존 분류를 선택한 뒤 memo로
  보존하는 방식으로 제한하며 자유 문자열을 새 category로 만들지 않는다.
- 이번 거래만 변경은 THIS_ONLY. 모두 변경은 TX-05의 대상·표본·실제 범위를 먼저 표시하고
  사용자가 확인한 뒤 동일 scopeToken으로 PATCH한다. 거래처 없으면 THIS_ONLY를 안내한다.
- 409면 입력 유지/범위 재확인. 응답 유실은 자동 재전송하지 않고 저장 상태 재조회로 확인한다.
  기준 거래 한 건만 일치한다고 전체 일괄 성공으로 단정하지 않는다.
- 조회 캐시는 사용자/사업장/매장/필터별, scope 전환 시 모달·요청 취소·늦은 응답 폐기.
- 저장 후 실제 목록/규칙 재조회. twinRebuildRequired는 '분석 갱신 필요'로 안내한다.
  현재 변경을 반영한 새 Snapshot/소비 결과를 확인하기 전 분석 완료를 표시하지 않는다.
- 259 후속의 동결 월별 상세는 수정하지 않는다. 과거 Snapshot에서 현재 거래를 바꾸지 않는다.

## 6. 검증과 선행 조건

- Financial: 기간/필터/전체 합계/페이지/nullable/소유 범위/동일 범위 마지막 포함 버전.
- Gateway: 실제 로컬 하류 HTTP 서버를 통한 method/header/body, 숫자 storeId 역변환,
  redirect/비JSON/잘못된 성공 payload/404·409 코드/타임아웃 차단 테스트.
- FE: 실제 API adapter, 대상 확인→저장→재조회, 응답 유실·409·사업장 전환·규칙 되돌리기.
- 기존 REC 회귀, 타입·lint·build, OpenAPI required/nullable와 생성 타입 정합성.
- Jira450의 실제 통합 인수는 **격리 DB에 Seed1.1.0만 사용**하도록 지정돼 있다.
  현재 Develop에는 Seed1.0.0만 있다. 별도 정규화/Seed 담당 작업을 임의 생성하거나
  1.0.0/테스트 fixture를 1.1.0 인수 성공으로 보고하지 않는다.
- domain fixture 기반 테스트와 Seed1.1.0 실제HTTP·분석 반영 검증을 각각 기록한다.

## 7. 구현 순서

1. TX-01 표현·조회 정책 승인과 공개 계약 보완.
2. 기존 FIN-I16~19 nullable 및 Gateway TX-02~05 경계 테스트/구현.
3. Financial TX-01 읽기 전용 조회와 Gateway 목록, 스키마/타입 생성.
4. 원본 UI에 거래 목록·모달·규칙 연결. REC와 분리하고 저장/분석 상태 구분.
5. 관련 회귀·독립 코드 검토·실제 통합을 수행하고 미확인 조건을 남긴다.

이 문서는 구현 완료 기록이 아니다. 사용자 설계 승인에 따라 아래 계획으로 구현한다.
