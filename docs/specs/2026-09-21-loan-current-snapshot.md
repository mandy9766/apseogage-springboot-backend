# S15P21A308-238 / BE-006 — 대출 전체 목록 현재성 보완

2026-09-21 · 기준 Develop `1066907d` · FR-DATA-004·020 / BR-031.
사용자 승인 조사 항목 8 수정. 커밋·푸시·병합·배포는 별도다.

## 문제

대출 전체 조회 결과가 정상적으로 비어 있거나 일부 대출이 사라져도 기존 행은 계속
DebtBalanceReader 합계·새 Twin 부채 snapshot에 포함된다. 행별 갱신 시각만으로는
늦게 도착한 빈 목록이나 처음 보는 과거 대출 ID를 막을 수 없다.

## 변경 계획

Financial V34에서 data_source.loan_snapshot_fetched_at(조회 시작 시각)과
loan_account.is_current(현재 전체 목록 포함 여부)를 추가한다.
기존 행은 true로 유지하고 watermark는 기존 행의 최대 last_synced_at으로 초기화한다.
스키마 소유권은 Financial 그대로이며 기존 migration은 수정하지 않는다.

외부 제공자 전체 목록 조회는 DB 트랜잭션 밖에서 수행한다. 성공 목록만 짧은 트랜잭션에서
소스 watermark 단조 증가 조건으로 선점하고 upsert·누락 행 비활성화를 함께 수행한다.
0건은 현재 부채 0이며, 실패는 이전 현재 목록 보존이다. 원본 행과 과거 Twin은 삭제하지 않는다.
동일하거나 오래된 조회는 현재 목록을 바꾸지 않는다. 재등장한 대출은 같은 행을 활성화한다.

워커는 snapshot 변경과 Job completeSuccess의 worker/attempt 자격 확인을 같은 트랜잭션에 둔다.
이미 실행 자격을 잃었으면 snapshot과 watermark 변경을 함께 롤백한다.
현재 부채 합계·새 Twin 근거는 is_current=true만 읽는다. DS 표시명·재연결 식별자의 역사 조회는
잔액 합계가 아니며 기존 외부 대출 식별자 보존 계약을 위해 유지한다.

## 검증

- 정상 전체 목록 → 빈 목록 및 부분 누락 → 현재 합계에서 제외, 역사 행 보존.
- 재등장 시 같은 행 재사용, 늦은 빈/비어 있지 않은 응답으로 최신 목록 훼손 금지.
- 제공자 실패·중간 행 저장 실패 시 전체 이전 snapshot 보존.
- 조회 중 worker/attempt가 교체되면 적재·수집 성공시각 모두 반영하지 않는다.
- 기존 수집·부채 snapshot·Job 임대 및 Financial 전체 회귀, V34 신규 DB 적용.

공개 API DTO, Kafka Event, 고정 아키텍처, UI 및 자동 수집 활성화 정책은 변경하지 않는다.
[검증 기록](../verification/2026-09-21-be238-loan-snapshot.md)에 이번 실행과 한계를 남긴다.
