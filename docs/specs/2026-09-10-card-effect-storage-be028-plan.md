# S15P21A308-276 / BE-028 구현 계획

> 실행: 같은 작업에서 TDD와 코드 리뷰로 순차 진행한다. 커밋·푸시는 별도 요청 시 수행한다.

**목표:** 기존 카드/효과 저장을 보존하면서 FR-SCN-020·BR-034의 누락 속성을 저장할 기반을 마련한다.
**구조:** Simulation V7만 추가하고 공개 Controller·다른 스키마는 변경하지 않는다.
**기술:** Java 21 / JUnit / Flyway / PostgreSQL 17 Testcontainers.
**Spec:** [저장 구조](2026-09-10-card-effect-storage-be028.md)

- [x] 사용자 승인 별도 worktree 생성, Jira 7개 배정 확인, 기존 Simulation 테스트 472개 검증.
- [x] `CardEffectStorageMigrationTest`: V6의 컬럼 누락과 미입력 시작 offset 저장 실패를 먼저 재현한다.
  - 구형 행의 JSONB 전체와 V1~V6 checksum을 업그레이드 전후 비교한다.
  - 서로 다른 역할의 효과에서 15000원/0.10 비율·개별 활성 상태·분모·기간이 독립적으로 유지되는지 확인한다.
  - SQL NULL과 명시적 0, 값 없는 새 effect, 비용 연동 JSON 객체와 잘못된 enum/JSON 모양을 검사한다.
  - 실행: `:simulation-service:test --tests '*CardEffectStorageMigrationTest'`.
- [x] `V7__card_effect_snapshot_metadata.sql`에 Spec의 9개 컬럼과 제약을 추가한다.
  - 시작 offset 변경은 아래 두 작업으로 제한하며 UPDATE/backfill을 하지 않는다.
    ```sql
    ALTER TABLE simulation.scenario_card_effect
      ALTER COLUMN start_offset_month DROP NOT NULL,
      ALTER COLUMN start_offset_month DROP DEFAULT;
    ```
  - 기존 V1~V6 파일은 그대로 두고 `SimulationStorageMigrationTest`의 신규 버전 개수만 6으로 갱신한다.
- [x] 검토 ERD의 같은 테이블/제약/주석, `prototype-v6.md`의 별도 리뷰 절, `card-effect.md` 및
  `schema-ownership.md`의 컬럼 수를 새 Spec과 맞춘다. 기존 V2 합의와 이번 리뷰안을 구분한다.
- [x] `:simulation-service:test :simulation-service:bootJar`로 전체 회귀 검증하고 읽기 전용 독립 리뷰를 받는다.
  - 파일 diff·구형 Migration/고정 아키텍처/원래 418 작업의 보존을 확인한다.
  - 최종 테스트 수와 미완료 인수 조건을 Spec·CURRENT_STATE에 기록한다.

완료 범위는 위 SQL 저장 기반 증분이며 BE-028 전체 완료가 아니다. 최종 실행은 107개 suite·486개
테스트, 실패/오류/건너뜀 0개 및 bootJar 성공이다. 상세 인수 경계는 연결된 Spec을 따른다.
