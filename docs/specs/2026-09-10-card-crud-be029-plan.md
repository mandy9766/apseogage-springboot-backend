# S15P21A308-277 / BE-029 내부 카드 저장 실행 계획

> 2026-09-11: 이 문서의 V8은 최초 구현 당시 번호다. 현재 카드 ID Migration은 V10이며,
> [충돌 해소 기록](2026-09-11-card-crud-merge-conflict-be029.md)에서 V9→V10 검증을 추가로 기록한다.

> 실행: subagent-driven-development의 독립 Migration 작업과 루트의 저장 서비스 작업을 통합한다.

**목표:** 공개 API 계약과 분리된 내부 카드 CRUD가 버전별 값을 보존하도록 구현한다.
**구조:** Simulation의 card 도메인 값 객체, application 트랜잭션 서비스,
JDBC 저장 adapter. 기존 의존성으로 PostgreSQL의 명시적 행 복사와 버전 잠금을 사용한다.
**기술:** Java 21, Spring transaction/JDBC, Flyway, PostgreSQL 17.11 Testcontainers, JUnit 5.
**Spec:** [승인 설계](2026-09-10-card-crud-be029.md). 사용자가 2026-09-10 “응 진행해줘”로 승인했다.

## 공통 제약

- 기존 승인 worktree/277 브랜치에서 구현하며 커밋·푸시·MR·공유 DB 적용은 하지 않는다.
- V1~V7 checksum, 과거 카드/효과/월/버전, Result·Job 참조를 보존한다.
- DB 저장 값 객체는 HTTP DTO가 아니다. REVIEW 효과 타입/프리셋 변환을 추론하지 않는다.
- 쓰기는 DRAFT만 내부 유스케이스에 허용한다. 다른 상태의 편집 정책 확정 전에는 거절한다.
- 사업장·매장 범위를 함께 확인한다. 사용자 접근 권한 자체는 Auth/Gateway의 선행 조건이다.
- 실제 공개 경로 미구현 상태에서 FE/HTTP 완료로 보고하지 않는다. 새 UI/패키지는 없다.

## 1. 버전별 식별자 제약

파일: `V8__version_scoped_card_identity.sql`, `CardIdentityMigrationTest.java`,
기존 `CardEffectStorageMigrationTest.java`·`SimulationStorageMigrationTest.java`, `docs/ERD.sql`.

- [x] 새 버전으로 같은 카드/효과 ID 복사 테스트를 먼저 작성한다.
- [x] V7에서 중복 제약으로 실패함을 직접 확인한다.
- [x] 새 V8에서 아래 제약만 변경하고 기존 행/PK/FK는 유지한다.

```sql
UNIQUE (scenario_version_id, public_id)
UNIQUE (scenario_card_id, public_id)
```

- [x] 같은 버전/부모 내 중복 거절, V7 checksum·행 보존, Migration 재실행 검증을 통과한다.
- [x] 기존 Migration 테스트의 누적 버전 기대값을 새 버전에 맞춘다.

## 2. 내부 카드 값과 편집 검증

파일: `card/domain/CardSnapshot.java`, `CardEffectSnapshot.java`, `CardPatch.java`,
`CardInputValidator.java`, `CardPaymentTerms.java`; `card/CardInputValidatorTest.java`.

입출력은 DB의 명시적 저장 코드와 값으로 구성한다. `CardSnapshot`은 카드 속성,
불변 effects/executionMonths/allowedMonths를 가진다. `CardPatch`는 `Change<T>`로
생략과 명시적 null을 구분한다. 기존 값은 `toBuilder()`로 수정하며 JSON 필드는 문자열로
저장 adapter까지 전달하되 PostgreSQL JSONB 검증을 통과해야 한다.

- [x] 음수 금액, 잘못된 기간·정수 원 소수, 필드 생략/null, null/0 구분 사례를 먼저 작성한다.
- [x] 미구현 상태에서 실패를 확인하고 검증을 구현한다.
- [x] 필수 입력 누락은 missingFields로 수집해 INCOMPLETE를 판정한다.
- [x] 효과·카드 비활성화는 값을 보존하며 실행 가능 판정과 구분한다.
- [x] 공개 effectType 변환/겹침 계산/고급 RANGE 대표값을 만들지 않는다.

## 3. 트랜잭션 CRUD와 Snapshot 조회

파일: `card/application/CardStorageService.java`, `card/infrastructure/JdbcCardSnapshotRepository.java`,
`scenario/infrastructure/JdbcScenarioVersionRepository.java`, `card/CardStorageServiceTest.java`.

서비스 인터페이스:

```java
Snapshot read(Scope scope, String scenarioId);
Snapshot readVersion(Scope scope, String scenarioId, long version);
Snapshot add(Scope scope, String scenarioId, long expectedVersion, CardSnapshot input);
Snapshot update(Scope scope, String scenarioId, long expectedVersion, String cardId, CardPatch patch);
Snapshot delete(Scope scope, String scenarioId, long expectedVersion, String cardId);
```

`Scope(userId,businessId,storeId)`는 내부에서 검증된 문맥이다. Snapshot은 scenarioVersion과
전체 카드를 반환하며 HTTP 응답으로 노출하지 않는다. 생성 ID는 기존 `PublicId` 생성기를 사용한다.

- [x] 실제 PostgreSQL에서 15000원/.10 저장·복원과 CRUD 후 과거 버전 보존 테스트를 작성한다.
- [x] 미구현 실패 확인 후 서비스/adapter를 구현한다.
- [x] 시나리오 `FOR UPDATE` → expectedVersion 확인 → 새 버전/모든 카드·효과·월 복사 →
  요청 변경 → current_version_id 갱신을 같은 트랜잭션에서 처리한다.
- [x] 새 카드/효과만 새 공개 ID를 발급한다. 전달된 기존 effectId는 원래 대상 카드 소속을 검사한다.
- [x] 카드 편집 응답에는 새 버전을 반환한다. 과거 입력의 AI 요약은 새 버전에서 무효화한다.
- [x] 동시 같은 버전 수정은 하나만 성공, 타 범위/잘못된 부모 ID는 미발견 처리한다.
- [x] 저장 도중 제약 실패를 주입해 새 버전/카드/current pointer가 모두 롤백되는지 확인한다.
- [x] DRAFT 외 상태는 내부 변경을 거절하고 해당 상태·Snapshot을 보존한다.

## 4. 통합 확인과 인계

- [x] 독립 코드 리뷰에서 Spec 충족과 데이터 손상·범위 검증·동시성 문제를 확인한다.
- [x] `:simulation-service:test :simulation-service:bootJar --rerun-tasks`를 실행하고 XML 결과를 집계한다.
- [x] ERD·저장 매핑·CURRENT_STATE·현재 Spec을 실제 결과와 동기화한다.
- [x] 공개 계약/권한/Gateway 구현 상태를 재확인하고 연결 가능 여부를 기록한다.
- [x] `git diff --check`, 미관련 418/ai.zip 보존과 변경 파일을 확인한다.

## 실행 기록

- 설계 승인 수신. 공개 API/인증 계약의 READY 승인으로 확대하지 않는다.
- Ruling: 저장 모델은 기존 DB 코드로 왕복하고 HTTP 변환을 노출하지 않는다 — REVIEW enum 추론 방지 — 공개 연결 시 명시적 adapter가 추가로 필요하다.
- Ruling: DRAFT 외 상태의 내부 변경을 거절한다 — 미확정 lifecycle로 과거 결과 손상을 방지 — 해당 상태 편집은 285/286 계약 확정 후 제공한다.

- 저장 오류는 기존 BusinessException/ErrorCode를 재사용하고 새 공개 오류 코드를 만들지 않았다.
- Ruling: 포인터 행 단독 잠금 후 버전을 새 SQL로 조회한다 — JOIN FOR UPDATE 경합에서 잘못된 미발견 오류가 재현됨 — 별도 조회 1회 추가.
- Migration 범위 리뷰와 내부 서비스 리뷰를 수행했고 발견한 확인 상태·단위·기간·반복·허용 월 누락을 회귀 테스트로 재현 후 수정했다.
- 최종 실행: Simulation 115 suite / 545 tests / failures 0 / errors 0 / skipped 0, bootJar 성공. 공개 FE/API 연결은 선행 계약 미완료로 차단 상태를 기록했다.
