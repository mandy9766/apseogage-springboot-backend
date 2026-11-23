# BE-017 정산 대사 리뷰 보완 검증

## 범위

- 기준: 작업 브랜치 `70116725`, 원격 Develop `47265a8f` 조회. Develop 추가 10개 커밋은 병합하지 않았다.
- 자동·수동 연결과 해제를 사업장별 DB 트랜잭션 잠금으로 직렬화한다. 자동 판정은 저장 전 기존 연결을 다시 확인한다.
- 미확정 자동 연결을 확정 대사로 표시하지 않고 UNMATCHED 조회와 미확정 건수에 포함한다.
- SET-03 필수 UUID 요청 키, 동일 요청 200 재전송, 다른 내용 409, 해제 후 재전송 시 중복 생성 방지를 구현한다.
- SET-01 확정 현금흐름은 실제 입금 상태를 사용하며 SET-02 후보 시각은 원본을 유지한다.
- V25 요청 영수증 테이블, API·내부 계약·ERD·스키마 소유 문서를 함께 보완했다.

## 실행 환경과 명령

Windows / JDK 21.0.12.1 / Gradle wrapper.
한글 경로에서 테스트 클래스 로딩 오류가 발생해 저장소 밖 init script로 빌드 출력만 ASCII 임시 경로로 분리했다.
저장소 빌드 설정·사용자 데이터·운영 설정은 변경하지 않았다.

```text
./gradlew.bat -I <로컬 출력 경로 지정 init script> :financial-service:test
  --tests '*ReconciliationControllerTest' --tests '*SettlementReviewQueryTest'
  --tests '*SettlementMatchRuleTest' :financial-service:bootJar --offline --console=plain
결과: 28건, 실패 0 / bootJar 성공

./gradlew.bat -I <동일 init script> :financial-service:test
  --tests '*ReconciliationCommandServiceTest' --tests '*FlywayMigrationTest'
  --offline --console=plain
결과: 30건, 실패 0 (명령 21 + migration 9)
```

DB 실행 로그에서 PostgreSQL 17.11·Redis 7.4.11 Testcontainers 기동을 확인했다.
동시 요청, 자동 판정의 오래된 후보, 현금흐름 상태, 원본 시각, 재전송/변경 요청/해제 후 재시도 검증을 포함한다.
초기 Docker 소켓 오류로 DB 검증이 불가능했지만 위 재시도에서는 실제 컨테이너 검증이 완료됐다.
Docker 전체 정상화의 원인을 이 변경의 성과로 단정하지 않는다.

최종 확대 검증:

```text
./gradlew.bat -I <동일 init script> :financial-service:test
  --tests '*settlement*' --tests '*FlywayMigrationTest'
  --tests '*RecurringPatternStorageMigrationTest'
  :financial-service:bootJar --offline --console=plain
결과: BUILD SUCCESSFUL (2m 53s)
JUnit XML: 224건 / 실패 0 / 오류 0 / 건너뜀 0
```

앞선 28·30건은 최종 검사에 포함되므로 합산하지 않는다. 정산 자동 매칭·잔액 반영·격리·수동 대사·마이그레이션 회귀를 포함하며 전 모듈 전체 테스트를 뜻하지 않는다.

## 계약·문서 경계

- FR-REC-003~008, NFR-007, BR-003의 기존 요구를 구현한 보완이며 요구사항 ID·업무 정책은 바꾸지 않았다.
- 고정 아키텍처와 이벤트 계약·ENGINE_VERSION은 변경하지 않았다. Financial 내부 소유 테이블만 추가했다.
- 기존 REVIEW 문서는 그대로 REVIEW다. 과거 병합 Spec/검증 이력은 수정하지 않았다.
- SET-03 호출자는 Idempotency-Key를 전달해야 한다. 연결/영수증/감사 이력은 하나의 트랜잭션이다.
- 요청 영수증은 연결 해제 후에도 남는다. 데이터 보존 기간과 운영 정리는 이번 수정 범위가 아니다.

## 남은 확인

- 공개 Gateway 경유 HTTP·브라우저·다른 서비스 전체 회귀 및 원격 CI는 미실행.
- 공유/운영 DB 적용 및 최신 Develop을 병합한 통합 실행은 미검증.
- 별도 리뷰 승인·MR 병합은 하지 않는다.
