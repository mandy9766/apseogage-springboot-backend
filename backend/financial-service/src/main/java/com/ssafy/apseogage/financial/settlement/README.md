# settlement/ — 매출 · 정산 대사

| | |
|---|---|
| 서비스 | `financial-service` |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-006·008, FR-REC-001·002·003·005·006, BR-001~004·013·043 |

## 이 폴더가 책임지는 것

1. **POS 매출은 현금 유입이 아니다** (BR-001). 정산 입금이 들어와야 현금이다.
2. 정산 예정은 `EXPECTED` 다 (BR-002). 대사하면 기존 은행 `OBSERVED`와 연결하고 예상과 실제를 중복 합산하지 않는다. 별도 실제 입금을 복제하지 않는다.
3. 매칭 실패분을 조용히 버리지 않는다 — 미대사로 남긴다.

## 담당 테이블

- `POS_DAILY_SALES`
- `SETTLEMENT_EXPECTATION`
- `SETTLEMENT_MATCH`
- `SETTLEMENT_ASSUMPTION` / `SETTLEMENT_ASSUMPTION_REVISION` — BE-008 사용자 승인 가정 및 추정 원본 이력. 실제 입금·Twin 반영을 의미하지 않는다.

BE-015(S15P21A308-257)가 그 승인 가정을 POS 카드 매출에 적용해 정산 예정을 적재한다. 예정 이벤트와 `SETTLEMENT_EXPECTATION` 행이 한 트랜잭션이며 이벤트가 먼저다 — `cash_flow_event_id`가 `NOT NULL`이다. 같은 POS 원본이 매출(`POS_SALE`·현금 아님)과 예정(`SETTLEMENT`·현금) 두 이벤트를 가지므로 V11이 이벤트 유니크를 종류별로 바꿨다. 승인 가정이 없거나 둘 이상이거나, 카드가 아니거나, 매출일이 과거·당일이면 만들지 않는다 — 근거 없는 값을 지어내지 않는다. 대사는 여전히 BE-016 몫이고 이 경로는 `PENDING`까지만 적재한다.

BE-008은 확인된 정산 입금과 POS 자료를 읽어 유일한 안정적 패턴을 제안한다. 표본이 부족하면 직접 입력/보류하고, 숫자는 승인된 가정만 미래 EXPECTED 계산에 사용한다. 일수는 달력일이며 공휴일을 추측하지 않는다. 대사 및 Twin 생성은 각 소유 기능에서 연결한다. [S15P21A308-239 Spec](../../../../../../../../../../docs/specs/2026-09-14-settlement-assumption-be008.md).

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

정산 가정 설명은 기존 AI-I02를 사용한다(FR-AI-010·013·019·020). Financial이 수치와 미확정 상태를 제공하고 설명·확인 질문을 검증한다. AI는 승인·원장 쓰기를 하지 않는다. DB 조회가 끝난 뒤 별도 설명 요청에서만 AI를 호출하며, AI 장애가 원래 추정 조회·결정 저장을 막지 않는다.

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `domain/` | 업무 규칙과 상태. 프레임워크에 의존하지 않는 쪽을 지향한다. |
| `application/` | 유스케이스 조립 · 트랜잭션 경계. 여기서 `@Transactional` 을 건다. |
| `infrastructure/` | JPA Repository · 외부 API · Kafka Producer 등 바깥과 닿는 코드. |
| `presentation/` | Controller · Request/Response DTO. 도메인 객체를 그대로 노출하지 않는다. |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
여기에 적는 것은 *코드를 읽어도 알 수 없는 것* — 요구사항 ID, 업무 규칙, 소유 범위다.
