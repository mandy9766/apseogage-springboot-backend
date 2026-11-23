# 보유 카드 읽기 어댑터 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 실제 확인한 SSAFY 보유 카드·승인 거래·주별 청구를 사업장별로 조회하고 비밀 없는 도메인 값으로 변환한다.

**Architecture:** 기존 `SsafyFinanceClient`와 사업장 자격증명 resolver를 재사용한다. 카드번호/CVC는 어댑터 호출 안에서만 보유하고 외부로는 사업장별 HMAC 식별자와 마스킹만 반환한다. 이 단위는 DB·공개 API·화면을 구현하지 않으며 서비스 수집 완료로 표시하지 않는다.

**Tech Stack:** Java 21, Spring Boot, Jackson 3, JUnit 5, 기존 Gradle.

**Spec:** `docs/specs/2026-09-18-test-finance-collection-design.md` §5 및 `docs/verification/2026-09-18-test-finance-provider.md` 실제 응답 기록.

## Global Constraints

- 실제 금융망 쓰기·결제·발급 메서드를 서비스 포트에 추가하지 않는다.
- 기존 계좌 토큰과 마이그레이션·수집 Worker·API·UI는 변경하지 않는다.
- CVC·원문 카드번호·userKey를 DTO·DB·Redis·S3·로그·예외에 남기지 않는다.
- 전역 USER_KEY fallback, 실제 조회 실패 시 MOCK 응답 대체 금지.
- `CARD_SETTLEMENT`와 의사결정 `CARD-*` 계약을 재사용하지 않는다.
- 승인 거래·청구를 `cash_flow_event`나 Twin 입력으로 쓰지 않는다.
- 사업장 ID는 양수이고 조회 대상 토큰은 같은 사업장 제공자 목록에서 유일하게 확인되어야 한다.
- 커밋·푸시·배포 금지. 실제 제공자 호출은 controller만 한다.

## Task 1: 카드 포트·엄격한 읽기 어댑터

**Files:** 아래 Java 경로의 기준은 `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/`이다.

- Create `integration/domain/HeldCardPort.java`: 포트와 비밀 없는 Card/Transaction/WeeklyBill/TransactionPage 값.
- Create `integration/domain/CardTokens.java`: 기존 계좌 토큰과 구분되는 사업장별 HMAC 토큰.
- Create `integration/infrastructure/ssafy/SsafyHeldCardAdapter.java`: 목록 재조회·대상 선택·조회 요청.
- Create `integration/infrastructure/ssafy/SsafyHeldCardResponses.java`: 응답 검증·허용 필드 투영.
- Create `integration/infrastructure/config/HeldCardAdapterConfig.java`: real 금융 모드에만 읽기 포트 Bean 생성.
- Create `datasource/application/HeldCardQueryService.java`: `ProviderCredentialResolver.resolve`를 호출하는 사업장별 진입점. real 모드에만 활성화.
- Test `src/test/java/com/ssafy/apseogage/financial/integration/CardTokensTest.java`.
- Test `src/test/java/com/ssafy/apseogage/financial/integration/SsafyHeldCardAdapterTest.java`.
- Test `src/test/java/com/ssafy/apseogage/financial/datasource/application/HeldCardQueryServiceTest.java`.

**Interfaces:**

```java
public interface HeldCardPort {
    List<Card> list(long businessId, ProviderCredential credential);
    TransactionPage transactions(long businessId, ProviderCredential credential,
        String cardId, LocalDate from, LocalDate to);
    List<WeeklyBill> bills(long businessId, ProviderCredential credential,
        String cardId, YearMonth from, YearMonth to);
    record Card(String cardId, String issuerCode, String issuerName,
        String name, String numberMasked, String productId,
        String withdrawalAccountToken, int withdrawalWeekday) {}
    record Transaction(String providerTransactionId, String categoryId,
        String categoryName, String merchantId, String merchantName,
        LocalDate date, LocalTime time, long amount, String status,
        boolean billed, String paymentStatus) {}
    record TransactionPage(String cardId, long estimatedBalance,
        List<Transaction> transactions) {}
    record WeeklyBill(String cardId, YearMonth month, int week,
        LocalDate billingDate, long totalAmount, String status,
        LocalDate paymentDate, LocalTime paymentTime) {}
}
```

`HeldCardQueryService`는 위 세 메서드에서 `ProviderCredential` 인자를 제거한 동일 시그니처를 제공하고,
매 호출마다 전달받은 businessId로 `resolve(businessId, SSAFY_FINANCE)`를 호출한다.
포트는 기존 `FinancialAccountPort`와 동일하게 전달된 자격증명을 소비한다.

어댑터에는 `CardTokens`와 기존 `AccountTokens`를 **둘 다** 주입한다.
`withdrawalAccountToken`은 `AccountTokens.tokenOf(SSAFY_FINANCE, SecretText.of(withdrawalAccountNo))`로
계산하여 기존 은행 계좌 토큰과 정확히 일치시킨다. 이 토큰만으로 매칭이 확정되는 것은 아니며
같은 사업장에 연결된 계좌인지 후속 연결 단계에서 다시 확인한다. 카드 토큰 알고리즘으로 계좌를 토큰화하지 않는다.

사업장 ID, credential, cardId 및 날짜를 외부 호출 전에 검증한다. cardId는 43자의 Base64URL 형식이다.
거래 조회는 `from <= to`와 최대 31일(양 끝 포함), 청구 조회는 최대 12개월(양 끝 포함)로 제한한다.
이 제한은 서비스 호출 단위를 작게 유지하는 어댑터 정책이지 제공자 공식 한도라고 주장하지 않는다.
긴 이력 수집은 후속 Worker에서 분할한다. null/역전/과도 범위는 명확한 입력 오류로 거절한다.

- [x] **Step 1 — 토큰·파서·호출의 실패 테스트 작성.** `CardTokens`는 HmacSHA256에
  `HELD_CARD|<provider>|<businessId>|<cardNo>`를 넣고 Base64URL no-padding 43자를 반환한다.
  키는 `ACCOUNT_TOKEN_SECRET`을 사용하되 계좌 토큰 알고리즘을 바꾸지 않는다.

```java
@Test void cardTokenIsBusinessScoped() {
    CardTokens tokens = new CardTokens("unit-test-only-token-secret");
    SecretText number = SecretText.of("test-card-identifier");
    assertThat(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 1L, number))
        .isNotEqualTo(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 2L, number));
}
```

필수 회귀: 비양수 businessId 거절, 다른 사업장 토큰 선택 거절, 중복 카드 토큰 거절,
`REC {}` 빈 거래 허용과 `REC {"unexpected":1}` 거절, 비정수/음수/overflow 금액 거절,
거래 중복 ID 거절, 승인/취소와 미결제/결제완료 외 미지원 상태 거절,
주별 청구 두 건을 월 하나로 합치지 않기, raw 필드가 DTO/toString/JSON/예외에 남지 않기.
동일 출금 계좌 번호의 기존 AccountTokens 결과와 withdrawalAccountToken의 일치도 검증한다.

- [x] **Step 2 — red 확인.**

```powershell
.\gradlew.bat :financial-service:test --tests '*CardTokensTest' --tests '*SsafyHeldCardAdapterTest' --tests '*HeldCardQueryServiceTest'
```

- [x] **Step 3 — 최소 구현.** 세 경로는 실제 실호출로 확인한 `/edu/creditCard/` 아래
  `inquireSignUpCreditCardList`, `inquireCreditCardTransactionList`, `inquireBillingStatements`를 사용한다.
  거래/청구 조회 전에 목록을 다시 얻어 토큰이 같은 카드 하나의 번호·CVC만 인메모리로 사용한다.

```java
JsonNode response = client.call("/edu/creditCard/inquireCreditCardTransactionList",
    "inquireCreditCardTransactionList",
    Map.of("cardNo", selectedNumber.reveal(), "cvc", selectedCvc.reveal(),
           "startDate", from.format(DateTimeFormatter.BASIC_ISO_DATE),
           "endDate", to.format(DateTimeFormatter.BASIC_ISO_DATE)), credential);
```

실제 거래 금액은 `transactionBalance` 문자열이고 `paymentBalance`가 아니다.
`cardStatus`는 `승인`→`APPROVED`, `취소`→`CANCELLED`, 청구 여부는 `Y/N`만 허용한다.
결제 상태는 `미결제`→`UNPAID`, `결제완료`→`PAID`다. DTO 금액은 long 원 단위로 변환한다.
`transactionDate`/`transactionTime`은 엄격한 날짜/시각 해석, 잘못된 값은 정형 `IntegrationException`으로 거절한다.
비어 있지 않은 거래 응답은 `REC.cardNo`가 선택한 번호와 같은지 확인한 다음 투영한다.
조회 기간 밖 거래, 다른 카드의 응답, 중복 거래 ID를 정상 목록으로 반환하지 않는다.
청구는 `billingMonth`별 `billingList`의 `billingWeek`·`billingDate`·`totalBalance`를 읽는다.
청구 요청의 기간 키는 `startMonth`·`endMonth`이고 값은 `yyyyMM`이다. 거래 조회의
`startDate`·`endDate`와 구분하며 요청 본문 테스트로 확인한다.
명세 JSON 예시의 키는 `billingWeek`이며 `week`로 추정하지 않는다. 주차·지급일을 보존하고 미발행 빈 배열은 정상이다.
청구 미결제의 paymentDate/paymentTime이 없거나 명세 예시처럼 둘 다 빈 문자열이면 둘 다 null;
둘 중 하나만 있거나 잘못된 유효 날짜를 보정하지 않는다.
`estimatedBalance`가 없는 정상 빈 `REC {}`일 때만 금액 0·빈 목록을 반환한다.
한도·발급일처럼 소비하지 않는 원문 필드는 DTO에 복사하지 않는다.

- [x] **Step 4 — green·모드 경계 확인.** 같은 targeted tests 실행, real 설정의 새 Bean과 기존 금융 Bean 공존 확인.
  mock 설정에서 새 기능은 미지원이며 가짜 보유 카드를 만들지 않는다. 기존 real/mock 컨텍스트 테스트도 실행한다.
- [x] **Step 5 — 독립 리뷰.** 비밀 수명·사업장 토큰·엄격 파서·기존 API 무변경을 검토하고 원 구현자가 수정한다.
  보고서에 실호출과 테스트 대역을 구분한다. 이 어댑터만으로 서비스 수집/UI 완료라고 기록하지 않는다.

## 다음 구현 경계

2026-09-18 로컬 어댑터 관련 26건 통과, 독립 최종 리뷰 추가 지적 없음.
테스트는 로컬 제공자 대역이며 새 Java 어댑터의 실제 금융망 호출·공유 서버 인수는 미실행이다.
비어 있지 않은 청구 응답은 아직 외부에서 발생하지 않아 명세 예시로만 검증했다.

목록 후보 소유 확인·연결 및 재연결 → 별도 소스/거래/주별 청구 evidence 저장 → 수집 Job 분기 →
공개 계약과 기존 카드 선택 화면은 다음 단위다. DB 번호와 API 레지스트리는 해당 단위 착수 때 최신 Develop과 대조한다.
청구 발행·자동 출금·은행 대금 매칭이 확인되지 않은 현재는 카드 비용/현금흐름의 계산 완결성을 주장하지 않는다.
