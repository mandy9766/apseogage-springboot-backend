# run/ — Job 실행 · 결과

| | |
|---|---|
| 서비스 | `simulation-service` |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-JOB-001~006, FR-SIM-001, FR-SIM-003, FR-SIM-015 |

## 이 폴더가 책임지는 것

1. `SIMULATION_JOB_REQUESTED` 를 Consume 한다. Job 상태는 `QUEUED`/`RUNNING`/`SUCCEEDED`/`FAILED`/`CANCELLED`.
2. Consumer 멱등성 키는 `(event_id, processor, processor_version)` 다 (기획서 §49).
3. Run 은 사용한 `twinVersion` 과 `engineVersion` 을 반드시 기록한다 (재현 가능성).
4. 결과 종류는 `PREVIEW`/`FINAL`/`REEVALUATED`/`BACKTEST` 다.
5. 결과 생성 시 실행 정책을 `simulation_result.assumption_snapshot.operatingPolicy`에 복사하고 API `goalEvaluation` 객체를 기존 `profile_evaluation`에 같은 트랜잭션으로 저장한다. 상세는 `docs/api-spec/prototype-v6.md` §8을 따른다.
6. 과거 결과를 최신 설정으로 재해석하지 않는다. 재평가는 새 run/result로 만들며, BASELINE/평가 없음은 API null로 표현한다. 이 저장 유스케이스의 구현은 V2 Migration 자체와 별도다.

## 담당 테이블

- `SIMULATION_JOB`
- `SIMULATION_RUN`
- `SIMULATION_RESULT`
- `SIMULATION_TIMELINE`
- `PROCESSED_EVENT` — 멱등성 키 `(event_id, processor, processor_version)`

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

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
