# S15P21A308-258 / BE-018 — Twin 미대사 정산 집계 보완

기준 Develop: `a1e3848d`.
브랜치: `fix/be-twin-unmatched-count-S15P21A308-258`.
요구사항: FR-TWIN-008, 과거 버전 보존 FR-TWIN-004, 사업장 격리 NFR-007.

## 원인과 수정

TwinCoverageReader는 PENDING만 집계했다. 자동 대사에서 후보를 찾지 못해 UNMATCHED로
바뀌거나, DELAYED·AMOUNT_MISMATCH로 미확정 연결된 경우 실제 미대사인데도 새 Twin에서는
0건으로 기록됐다. 수동 연결 해제로 UNMATCHED가 된 건도 같은 문제가 있었다.

기존 SET-01·02 및 SettlementQueryService와 동일하게 MATCHED만 집계에서 제외한다.
사업장·매장 및 공용 자료 포함 조건은 그대로 유지한다. 새 Twin 생성 시 기록되며,
기존 Twin의 숫자는 소급 변경하지 않는다.

## 직접 실행한 검증

Windows JDK 21, Docker 29.8.0, 실제 PostgreSQL 17.11 Testcontainers와 Redis를 사용했다.
한글 경로용 기존 UTF-8 compilation init script와 MS949 Gradle daemon 설정을 사용했다.

```text
./gradlew.bat -I <workspace>/.codex-tmp/be231-java21/utf8-compilation.gradle
  '-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul'
  :financial-service:test
  --tests '*TwinVersionWriterTest' --tests '*ReconciliationCommandServiceTest'
  --console=plain
```

- 수정 전: 39건 중 6건 실패. UNMATCHED·DELAYED·AMOUNT_MISMATCH, 범위 집계,
  자동 대사 실패 후 새 Twin, 실제 수동 해제 후 집계에서 누락을 재현했다.
- 수정 후: 위 두 클래스와 `*TwinSnapshotServiceTest`, `*TwinBasisReaderTest`를 함께 실행하고
  `:financial-service:bootJar`도 수행했다. JUnit XML 총 66건, 실패·오류·skip 모두 0.
  Test task는 실제 실행됐으며 compileTestJava 등 변경 없는 준비 작업은 UP-TO-DATE였다.
- Financial bootJar 성공. `git diff --check` 통과.
- PENDING·MATCHED 기존 동작, 사업장/타 매장 격리와 공용 자료 포함,
  새 버전의 1→0 변화 및 과거 버전의 1 유지도 검증했다.

## 기존 프론트 연결

DiagnosticSummary는 공개 진단 응답의 `coverage.unmatchedSettlementCount`를 이미 표시한다.
DTO·Gateway·화면 추가 변경 없이 새 Twin에 저장한 수정된 값이 기존 경로에 사용된다.
이번 테스트는 DB와 Spring 서비스 통합이며 실제 배포 서버나 브라우저 인수는 수행하지 않았다.
이 수정 자체가 Twin 자동 갱신을 활성화하지 않는다.

## 문서·범위

- 내부 Financial API 문서의 두 미대사 건수 필드 설명을 기존 SET 계약과 맞췄다.
- CURRENT_STATE에 이번 결과를 추가했다. 병합된 과거 Spec은 수정하지 않았다.
- HTTP 형식·요구사항 의미·계산 금액·DB 스키마·이벤트·고정 아키텍처·UI는 변경하지 않았다.
- 기존 동결 버전의 일괄 보정, 자동 재평가 활성화, 전체 FE/BE·원격 CI·배포 검증은 범위 밖이다.
- 독립 코드 리뷰에서 이번 집계·범위·동결 보존 수정의 추가 지적은 없었다.
- 후속 사용자 요청으로 수정과 검증 문서를 함께 발행한다. 발행 전 최신 Develop은 같은
  `a1e3848d`이며 추가 병합은 없다. MR 생성·배포는 수행하지 않았다.
