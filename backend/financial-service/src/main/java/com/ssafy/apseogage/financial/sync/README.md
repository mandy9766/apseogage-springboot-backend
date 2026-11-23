# sync/ — 동기화 Job 접수·실행

| | |
|---|---|
| 서비스 | `financial-service` |
| 소유 스키마 | `financial` |
| API | `SYNC-01` (`POST /businesses/{businessId}/sync-jobs`) |
| 요구사항 | FR-DATA-002, FR-DATA-003, FR-DATA-011, FR-JOB-001, FR-JOB-009, NFR-003 |

## 이 폴더가 책임지는 것

1. 최초 수집(`INITIAL`)은 수집 기준일 이전 **최대 36개월**을 목표 범위로 한다.
   달력 기준 3년이며 365×3 이 아니다 (연결 기준 §1).
   확보하지 못한 기간을 임의 데이터로 채우지 않는다 (BR-045).
2. 접수는 비동기다. `202` + `jobId` 를 즉시 반환하고 실행은 워커가 한다.
3. **복수 소스 요청은 소스별 `sync_job` 1행이 된다.** `sync_job.data_source_id` 가
   단일 NOT NULL 이기 때문이다. 형제 행은 `(business_id, idempotency_key)` 로 되찾고,
   응답 `jobId` 는 `data_source_id` 오름차순 첫 행이다.
4. 불완전 슬라이스(`TransactionSlice.complete() == false`)를 저장할 때는
   **수집 완료 지점(`data_source.collection_end_at`)을 전진시키지 않는다** (OI-024).

## 담당 테이블

- `financial.sync_job` (쓰기)
- `financial.source_record` (쓰기)
- `financial.data_source` · `financial.financial_account` (수집 결과 반영)

> `cash_flow_event` 는 **이 폴더가 만들지 않는다.** `source_record.record_status` 의
> `RECEIVED → NORMALIZED` 전이가 정규화 단계이고 그것은 BE-013 이다.

## 왜 `datasource/` 에 얹지 않았는가

BE-003 이 그 패키지를 읽기 전용으로 선언했다 — `SyncJobRepository` javadoc 이
"쓰지 않는다 — Job 접수는 `SYNC-01`" 로 못박고 있다. 쓰기 경로를 그 안에 넣으면
그 선언이 거짓이 되고, 두 작업이 같은 파일을 두고 충돌한다.

## 왜 Kafka 를 쓰지 않는가 (simulation 과 다른 점)

simulation 은 Outbox→Kafka(`SIMULATION_JOB_REQUESTED`) + `@Scheduled` 스윕을 **둘 다** 쓴다.
여기서는 **스윕만** 쓴다.

- 수집 Job 은 초 단위 반응이 필요 없다. 사용자는 "수집 중" 화면을 보고 기다린다
- Outbox→Kafka 경로를 하나 더 만들면 실패 모드가 늘어난다 — 발행 실패·중복 소비·
  소비자 지연이 전부 수집 지연으로 나타나는데, 그 셋을 구분할 수단이 폴링보다 나을 게 없다
- 선점은 어차피 DB 조건부 UPDATE 와 부분 UNIQUE 가 심판이다. Kafka 는 "빨리 깨우는" 역할뿐이고
  그 역할의 가치가 여기서는 작다

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `domain/` | 수집 범위·Job 상태·멱등 키 규칙. 프레임워크에 의존하지 않는다 |
| `application/` | 접수·실행 오케스트레이션. `@Transactional` 경계 |
| `infrastructure/` | JPA Entity·Repository·`@Scheduled` 워커 |
| `presentation/` | Controller · Request/Response DTO |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
