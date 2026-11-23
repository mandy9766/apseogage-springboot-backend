# Seed 1.1.0 버전 선택·거래처 정규화 검증

S15P21A308-450 / TX-01~05 · FR-DATA-021·022, FR-NORM-001·004·010, FR-DATA-013, BR-004.
기준 Develop dddb4fb1, 작업 브랜치 feature/infra-seed-version-selection-S15P21A308-450.

## 이번 실행 결과

- Java 21 / Gradle 8.14.4, Docker 29.8.0의 격리 PostgreSQL 17.11·Redis를 사용했다.
- Financial 관련 **389 tests, 0 failures, 0 errors, 0 skipped**. JUnit XML 합계를 확인했다.
- 실행 필터: Seed*Test, MerchantNameNormalizerTest, AdapterSelectionTest,
  BankTransactionNormalizerTest, CashFlowEventWriterTest, TransactionClassification*Test,
  ArchitectureRulesTest, pattern 패키지.
- 버전 설정 테스트 7건: 기본 1.0.0, 명시 1.1.0, 실제 application.yml 환경 연결,
  외부 디렉터리, 버전 불일치, 존재하지 않는 버전, 빈 버전 기동 거부.
- SeedMerchantIntegrationTest 4건: 두 계좌의 Seed 원본 226건을 test source_record로 넣고
  실제 BankTransactionNormalizer와 CashFlowEventWriter로 이벤트를 저장했다.
  정규화 이름을 SQL로 채워 통과시키지 않았다.
- 같은 거래처 23건 / 74,962,800원 일괄 분류, 제외 후 23건 복원,
  단건 변경 보존 후 22건 복원·1건 건너뜀, null 거래처 THIS_ONLY 확인.
- 표기 변형으로 규칙 생성 시 동일 규칙 ID를 재사용했다.
- 과거 판 1 행을 재수집해도 정규화 이름·mappingVersion을 덮어쓰지 않았다.
- local/prod Compose config를 빈 환경파일 및 --no-interpolate로 파싱해
  Financial API·batch 네 서비스 정의에 SEED_VERSION 전달을 확인했다.
- Seed --verify 17파일 일치, Python unittest 1건 통과.
- 기존 1.0.0·1.1.0 파일, 고정 아키텍처는 diff 없음.

## 실패 재현 및 수정

- 구현 전 버전 선택 6검사 중 4실패: 설정이 무시되거나 오류 버전이 기본값으로 대체되는 문제를 재현했다.
- 정규화 전 Seed 3검사 실패: 정규화 이름 null 및 표기별 탐지 그룹 분리를 재현했다.
- 검증 작성 중 공백 축약 기대값 1건과 주거래 222건/전체 226건 구분을 수정했다.
  최종 검증은 두 계좌를 모두 읽으며 389건이 통과했다.

## 검증 경계

- 실제 DB 및 서비스 호출 검증이다. 공개 Gateway HTTP·브라우저에서 Seed 1.1.0으로
  다시 실행하거나 새 Twin·Engine 분석 전체 결과를 대조한 것은 아니다.
- 전체 Financial 테스트, 원격 CI, 운영 배포·운영 DB 적용은 실행하지 않았다.
- API·Event·DB migration·UI·계산 규칙 변경 없음. 신규 계좌 매핑 버전만 2로 올렸다.
- 기본 Seed는 1.0.0이다. 실제 1.1.0 인수는 기존 자료 없는 격리 DB에서 명시 선택해야 한다.
- 후속 사용자 요청으로 구현·검증 문서를 커밋·푸시한다. MR 생성·병합·Jira 상태 변경은 포함하지 않는다.
- 발행 전 fetch 기준 origin/Develop은 f06d470b이며 현 기준보다 9커밋 앞이다.
  겹치는 경로는 CURRENT_STATE·open-issues 문서이며, 구현 파일은 겹치지 않는다.
  Develop 로컬 병합은 수행하지 않았으며 최신 Develop 통합 검증과 구분한다.

실행 로그: 작업 공간 .codex-tmp/seed110-followup-tests.log.
설계: [Spec](../specs/2026-09-17-seed-110-runtime-normalization.md).

발행 전 최종 코드 재검증도 Java 389건(실패·오류·skip 0), Python 1건 및 Seed 17파일 일치를 확인했다. 로그: `.codex-tmp/seed110-publish-tests.log`.

## 사용자 승인 Develop 병합·충돌 해결

- 최신 Develop f06d470b를 로컬 병합했다. CURRENT_STATE의 양쪽 기록을 모두 보존해 유일한 충돌을 해결했다.
- 원격 기본 예상·정산 매칭·AI 변경 및 migration을 그대로 보존했다. 제품 코드 수동 충돌 해결은 없었다.
- 통합 후 Docker PostgreSQL·Redis 포함 Java **622건, 실패·오류·skip 0**.
  앞선 검사에 Twin*Test·Baseline*Test·SettlementMatch*Test를 추가한 영향 검사다.
- Python 1건 및 Seed 17파일 재현성 통과. 고정 아키텍처·migration은 Develop과 diff 없음.
- 로그: `.codex-tmp/seed110-merge-tests.log`. 전체 서비스·공개 Gateway Seed 흐름·브라우저를 재검증한 것은 아니다.
- 사용자 요청으로 충돌 해결 및 검증 기록을 함께 커밋·푸시한다. 원격 MR 병합은 포함하지 않는다.
