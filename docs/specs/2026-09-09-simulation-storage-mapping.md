# Simulation v6 저장 매핑 · V2 Migration

- Jira: S15P21A308-224 / QA-010
- 상태: 사용자 합의 범위 구현·검증 완료 (2026-09-09). 구현 완료 후 사용자가 커밋·푸시를 별도로 승인했다. MR 생성·병합·배포는 승인 범위 밖이다.
- 기준: 원격 Develop `b70ba62`, S15P21A308-413의 서비스별 V1 재생성 이후에 V2 추가.
- 관련 Requirement: FR-SCN-030, FR-SIM-018, FR-SIM-022, BR-040, BR-046, BR-047, BR-048, NFR-011.
- 계약: [v6 API 보완](../api-spec/prototype-v6.md), [카드 효과](../api-spec/card-effect.md).
- 승인: 사용자가 양쪽 담당자의 방향 동의를 전달하고 V2 구현 및 검증 후 Jira 224 완료를 요청했다.

## 목표 / 범위

이미 확정된 실행 기간·효과 기준 시점·운영 정책·결과 목표 평가의 물리 저장 위치를 고정한다. 기존 문서 교정은 보존하며, 413의 V1 파일은 수정하지 않는다.

| 계약 필드 | 저장 위치 | 규칙 |
| --- | --- | --- |
| runDurationMonths | scenario_card.run_duration_months INT | NULL 또는 1~12. 기본값 없음. NULL은 미확정이며 1개월로 추정하지 않음 |
| periodAnchor | scenario_card_effect.period_anchor VARCHAR(20) | FIRST_EXECUTION / EACH_EXECUTION. 기존 행은 NULL 유지 후 사용자 재확인 |
| operatingPolicy | scenario_version.operating_policy JSONB | 버전별 확정 정책 Snapshot. 기존 reserve_policy_*·operation_mode는 과거 해석용으로 보존 |
| 결과 operatingPolicy | simulation_result.assumption_snapshot.operatingPolicy | 실행에 사용한 정책을 복사. 현재 매장 설정으로 과거 결과를 재해석하지 않음 |
| goalEvaluation | simulation_result.profile_evaluation JSONB | 기존 컬럼 재사용. 새 테이블/중복 컬럼 없음. 기존 JSON은 그대로 보존 |

위 테이블은 모두 Simulation Service 소유 `simulation` 스키마에 있다. 효과의 시작 지연·지속 기간은 기존 `start_offset_month`·`duration_months`를 재사용한다.

## 핵심 설계 / 예외

- KEEP_RESERVE: reserveRatio는 JSON 숫자 0.10~0.70. MAX_REVENUE: reserveRatio 키를 포함하고 값은 JSON null. 0과 혼동하지 않는다.
- basis=BASELINE_REVENUE, targetMetric=MONTH_END_CASH_BALANCE, policyVersion=V6_20260908. 필수 키 누락·잘못된 enum·문자열 비율·JSON null 객체는 DB 제약으로 거부한다. SQL NULL은 기존 행/초안 호환용으로 허용한다.
- 기존 행을 일괄 추정 보정하지 않는다. NULL 기간·anchor의 실행 가능 여부/422 재확인 응답은 후속 저장 API의 책임이다. Migration만으로 API 검증이 구현된 것은 아니다.
- 결과의 정책 Snapshot과 goalEvaluation을 같은 결과 저장 트랜잭션에 기록하고, 재계산은 새 run/result로 저장한다. BASELINE 또는 평가 근거 부족 시 API 계약에 따라 goalEvaluation=null을 허용하며 0으로 채우지 않는다.
- 기존 profile_evaluation의 옛 유형 JSON에 새 제약을 소급 적용하지 않는다. 새 형식은 결과 정책 Snapshot의 policyVersion으로 구분하고 옛 형식을 임의 변환하지 않는다.
- Timeline 12개월/30일 상세 겹침과 목표 미달·Cash Gap 구분에 관한 기존 ERD COMMENT 교정을 V2에도 반영한다.

## API / Event / DB 영향

- HTTP 필드·계산식·Event Payload 변경 없음. API의 REVIEW 상태를 일괄 READY로 변경하지 않는다.
- V2는 컬럼 3개·CHECK·COMMENT만 추가. 테이블 수 21개 유지. 스키마 소유·고정 아키텍처 불변.
- 다른 서비스의 V1, ERD 재생성 도구, 공용 DB/운영 DB는 수정·실행하지 않는다. 개발 DB의 down -v/clean도 실행하지 않는다.
- 전체 카드 CRUD, DTO/JPA, Simulation Engine/배치 알고리즘, FE-343, 요구사항 엑셀은 이번 범위 밖이다. 아직 없는 관련 Entity를 이 작업에서 신설하지 않는다.

## 테스트 기준 / 구현 순서

1. 기존 V1 Flyway 테스트를 확인한다.
2. 별도 PostgreSQL 17.11 Testcontainer에서 V1 데이터를 적재하고 V2 검증 테스트가 실패하는 것을 확인한다.
3. V2를 추가하고 신규 DB 전체 Migration 및 V1→V2 업그레이드/재실행을 검증한다.
4. 기존 데이터·V1 checksum·타 스키마 보존, 세 컬럼의 NULL/경계값/잘못된 값, JSON 정책·결과의 저장/조회와 버전별 보존을 검증한다.
5. Simulation 회귀 테스트·문서 검증·독립 리뷰 후 Jira 224에 범위와 근거를 남기고 완료 처리한다. 로컬 검증을 배포 완료로 표현하지 않는다.

## 검증 기록

- 기존 Flyway 5개 통과 → 새 업그레이드 테스트 RED(실행할 V2가 없어 migrationsExecuted 기대 1/실제 0) → V2 추가 후 신규 29개와 기존 5개 통과.
- 최종 V2 주석 교정 후 Simulation 전체 재실행: 177개 통과, 실패·오류·건너뜀 0. PostgreSQL 17.11 Testcontainer를 사용했다.
- 커밋 전 전체 백엔드 회귀 재실행: Auth 36·Financial 145·Gateway 87·Notification 39·Simulation 177, 합계 484개 통과. 실패·오류·건너뜀 0, BUILD SUCCESSFUL.
- 독립 읽기 전용 리뷰: Critical 0 / Important 0. start_offset_month의 옛 '각 실행 월' COMMENT 1건을 ERD·V2 모두 period_anchor 기준으로 교정했다.
- 문서 검사: 통합/분할 요구사항 292개 일치, API 124개(110 REVIEW/14 DEPRECATED), 업무 추적 오류 0. 동결 Spec의 과거 자연어 카드 요구사항 참조 경고 1개는 보존.
- V1·고정 아키텍처·엑셀 차이 없음, git diff --check 통과. 공용 DB 초기화/배포 없음. 커밋·푸시 승인 및 반영 이력은 작업 브랜치와 후속 인계에서 구분한다.
- Jira 최종 상태 및 기존 교정 이력은 [QA 대조 기록](../reviews/QA_222_224_ALIGNMENT_2026-09-09.md)에서 확인한다.

표준 검증 명령(Java 21 및 Docker 필요):

```sh
./gradlew :simulation-service:test --rerun-tasks --no-build-cache --console=plain
```

이번 Windows 환경은 시스템 Java 17 대신 이전 검증에서 준비한 로컬 Java 21과 UTF-8 컴파일 설정을 사용했다. 전역 설정은 바꾸지 않았다.

커밋 전에는 아래 명령의 `:simulation-service:test`를 `test --continue`로 바꾸어 전체 백엔드 테스트를 재실행했다.

```powershell
& '../.codex-tmp/be231-java21/jdk-21.0.12.1+1/bin/java.exe' -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :simulation-service:test --rerun-tasks --no-build-cache --console=plain '-Dorg.gradle.jvmargs=-Xmx1g -Duser.timezone=Asia/Seoul -Dfile.encoding=MS949' --init-script '../.codex-tmp/be231-java21/utf8-compilation.gradle'
```

표준 테스트 보고서는 `backend/simulation-service/build/reports/tests/test/index.html`이며 버전 관리 대상이 아니다. 이번 검증은 SQL 저장 계약 검증이지 없는 CRUD/Engine 구현을 대신하는 테스트가 아니다.
