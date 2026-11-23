# 보유 카드 API

상태: REVIEW. 2026-09-18 사용자가 승인한 [상세 설계](../../specs/2026-09-18-held-card-storage-analysis-design.md)의 로컬 구현 계약이다. 팀 READY 승인·공유 환경 적용·실제 교육용 HTTP 인수는 별도다. 기존 CARD-*는 의사결정 카드이며 이 API와 무관하다.

| ID | Method | `/api/v1` 이하 경로 | 상태 |
| --- | --- | --- | --- |
| HC-01 | GET | /businesses/{businessId}/held-cards | REVIEW |
| HC-02 | POST | /businesses/{businessId}/held-card-connections | REVIEW |
| HC-03 | POST | /businesses/{businessId}/data-sources/{sourceId}/held-card-reconnection | REVIEW |
| HC-04 | GET | /businesses/{businessId}/data-sources/{sourceId}/held-card-transactions | REVIEW |
| HC-05 | GET | /businesses/{businessId}/data-sources/{sourceId}/held-card-bills | REVIEW |

모든 공개 호출은 Gateway 인증과 Auth 사업장 권한을 거친다. `X-Store-Id`는 공개 매장 ID이며 소속 매장만 허용한다. 생략하면 Auth의 기본 매장을 쓰고, 기본 매장이 없으면 400이다. Gateway가 숫자 내부 범위로 변환하여 Financial `/internal`의 같은 리소스 경로를 호출한다. 브라우저의 내부 숫자 헤더를 신뢰하지 않는다.

성공 HTTP 200, 본문은 DTO 자체다. 연결은 자동 수집·Twin 갱신·분석을 실행하지 않는다. 연결 결과의 source ID를 기존 SYNC-01 `syncType: INITIAL`에 전달한다. 해제는 DS-05이며 기존 거래·청구·revision을 보존한다.

```typescript
type HeldCardCandidate = {
  selectionToken: string; expiresAt: string; issuerName: string; cardName: string;
  numberMasked: string; withdrawalWeekday: number;
  connectedSourceId: string | null; connectionStatus: string | null;
};
type HeldCardOrigin =
  | { provenance: 'EDUCATIONAL_PROVIDER'; datasetVersion?: null; manifestHash?: null }
  | { provenance: 'TEST_FIXTURE'; datasetVersion: string; manifestHash: string };
type HeldCardCandidates = { cards: HeldCardCandidate[] } & HeldCardOrigin;
type HeldCardConnectRequest = { selectionToken: string };
type HeldCardConnection = { dataSourceId: string; type: 'HELD_CARD'; nextAction: 'INITIAL_SYNC' };
type HeldCardTransaction = {
  transactionId: string; date: string; time: string; merchantName: string | null;
  categoryName: string | null; amount: number; status: string; billed: boolean; paymentStatus: string;
};
type HeldCardBill = {
  month: string; week: number; billingDate: string; totalAmount: number; status: string;
  paymentDate: string | null; paymentTime: string | null;
};
type HeldCardPage<T> = {
  dataSourceId: string; items: T[]; page: number; size: number; totalElements: number;
  coverageStatus: 'UNKNOWN'; analysisApplied: false;
} & HeldCardOrigin;
```

HC-01은 32바이트 난수 base64url 선택 토큰을 발급한다. DB에는 SHA256만 저장하고 유효기간은 10분이다. 사용자·사업장·선택 매장과 REAL의 제공자 식별자 공개 ID/생성 시각 또는 MOCK의 Seed 버전/Manifest SHA256에 묶인다. 제공자 카드 HMAC·PAN·CVC·userKey는 공개 응답에 없다. REAL 장애는 오류이며 MOCK으로 바꾸지 않는다.

2026-09-22 확장: 명시적 MOCK + Seed `2.0.0`은 2024-09~2026-08 카드 2장의 승인·취소·청구·지급 상태를 제공한다. 외부 금융망 회원이나 자격증명을 만들지 않는다. `TEST_FIXTURE`에는 비어 있지 않은 `datasetVersion`과 소문자 64자리 SHA256 `manifestHash`가 필수다. 기존 REAL 응답은 두 필드를 생략하거나 null로 보낼 수 있다. 목록은 현재 설정, 저장 내역은 연결 당시 출처를 반환한다. 과거 소스 수집은 고정 버전/해시를 재검증하며, 모드가 바뀌거나 해당 버전을 해석할 수 없으면 실패한다.

36개월 INITIAL 요청 중 Seed에 없는 구간은 `SEED_RANGE_UNAVAILABLE` 부분 실패로 남기고 확보한 24개월만 저장한다. `PARTIAL`을 완전 수집으로 표시하지 않으며 무한 재시도로 부족한 기간을 만들어내지 않는다. 월 필터와 페이지 이동은 기존 HC-04/05 쿼리를 사용한다. [시연 절차](../../runbooks/cafe-seed-24months-demo.md).

Twin의 `forecastBasis.heldCardEvidence`에도 각 근거의 `provenance`·`datasetVersion`·`manifestHash`를 복사하고 Gateway가 그대로 투영한다. 합성 근거는 버전/해시 필수이며 기존 메타데이터 없는 교육용 근거는 호환한다. 서버의 현재 Seed 설정이나 재수집 결과로 이미 동결된 근거의 출처를 바꾸지 않는다.

HC-02/03은 `Idempotency-Key` 필수(빈 값 불가, 최대255자)다. 사용자·사업장·동작·키로 영수증을 찾고 매장/source/token hash가 같은 요청이면 만료 후에도 최초 결과를 재생한다. 다른 요청은409이다. 연결 때 현재 목록을 트랜잭션 밖에서 재조회한 뒤 후보와 바인딩을 다시 검사한다. 같은 사업장/제공자/카드는 해제 상태까지 한 source ID를 유지한다. 이미 연결된 동일 매장 카드의 다른 신규 후보는 같은 source를 돌려준다. 해제된 카드는 HC-03에 기존 source ID와 새 후보를 보내야 한다. 매장 이동은 지원하지 않는다.

HC-04는 선택적 `from`/`to` ISO 날짜, HC-05는 선택적 YYYY-MM이다(포함 경계). 생략하면 전체 저장 이력만 조회하며 제공자를 호출하지 않는다. page 기본0(음수 불가), size 기본20(1~100). 거래 정렬은 날짜 DESC·시간 DESC·제공자 거래 ID ASC, 청구는 월 DESC·주차 DESC다. 청구 주차는 제공자 계약의1~6이며 빈 목록은 청구액이나 지급일을 추정하지 않는다. 금액은 원 단위 비음수 정수다.

| 오류 | HTTP | 의미 |
| --- | --- | --- |
| VALIDATION_ERROR | 400 | 입력/범위/페이지/매장 미선택 |
| DATA_SOURCE_NOT_FOUND / RESOURCE_NOT_FOUND | 404 | 없는 자원 또는 다른 사용자·사업장·매장 |
| HELD_CARD_SELECTION_EXPIRED | 410 | 선택 토큰 만료 |
| HELD_CARD_SELECTION_USED | 409 | 이미 소비된 토큰 |
| IDEMPOTENCY_KEY_REUSED | 409 | 같은 키의 다른 요청 |
| DATA_SOURCE_ALREADY_CONNECTED / DATA_SOURCE_NOT_RECONNECTABLE | 409 | 명시적 재연결 필요·다른 대상/매장 |
| EXTERNAL_AUTH_FAILED | 401 | 제공자 바인딩 세대 변경·인증 실패 |
| SERVICE_UNAVAILABLE | 503 | 제공자/내부 서비스 장애 또는 모드 미설정(안전한 Gateway 오류) |

카드 승인·청구는 현금 출금도 CARD_SETTLEMENT도 아니다. REAL은 호출 방식, EDUCATIONAL_PROVIDER는 출처다. 요청한36개월과 확보 기간을 구분하고 coverageStatus UNKNOWN 및 analysisApplied false를 유지한다. 기존 현금·운영비·Twin에 자동 합산하지 않는다.
