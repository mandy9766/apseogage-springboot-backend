# S15P21A308-290 / BE-045 — 예측 이탈 계산 준비 상태 보완

기준 Develop: `e724e22c`. 관련 요구사항: FR-ALERT-003, FR-ALERT-005.

## 원인과 수정

정상 가정 승인 결과는 `readiness.monthly=true`로 계산되더라도 과거 관측의 cashCoverage는
INCOMPLETE를 유지한다. 기존 탐지기는 과거 예상의 dataStatus.cash=AVAILABLE만 허용해
정상 승인 경로의 예상이 누락됐다. 예상의 계산 준비 상태와 실제 자료의 수집 완전성을 분리했다.

- 월 시작 전 저장한 schema 2 승인 예상의 동결 monthly readiness를 확인한다.
- 예상 월 cashIn/cashOut이 실제로 존재해야 하며, 원천 품질을 AVAILABLE로 바꾸지 않는다.
- 실제 월의 수집·분류·매장 격리 조건, 30% 기준, Outbox·중복 억제는 그대로 유지한다.
- 최신 적격 과거 예상이 준비되지 않았다면 오래된 준비 완료 예상으로 fallback하지 않는다.

## 직접 실행한 검증

Java 21, Gradle 8.14.4, Docker 29.8.0, Testcontainers의 격리 PostgreSQL·Redis를 사용했다.
Windows 한글 경로 때문에 첫 기본 실행은 ClassNotFoundException으로 테스트 실행 자체가 실패했다.
기존 로컬 UTF-8 컴파일 init과 `-Dfile.encoding=MS949`를 적용한 뒤 정상 실행했다.

1. 정상 승인→저장→다음 월 Twin 경로의 신규 회귀 4건 중 1건 실패를 먼저 확인했다.
   계산 가능한 과거 예상이 null로 반환되어 실패했다. 나머지 3건은 부적격 자료 보류다.
2. 수정 후 신규 회귀 4건과 기존 원천 소유권 회귀 2건, 합계 6건 통과했다.
   실제 탐지 Outbox 생성과 과거 예상 JSON 불변을 검증했다.
3. 최종 Financial 전체 **2,183건, 실패 0·건너뜀 0**, bootJar 성공(8분 52초).
   기존 deprecated/unchecked/JVM 클래스 공유 경고는 유지된다.
4. 독립 에이전트의 정적 재검토에서 추가 정확성·보안 회귀는 발견되지 않았다.

```text
gradlew -Dfile.encoding=MS949 -I <local>/utf8-compilation.gradle :financial-service:test
  --tests *ApprovedForecastDeviationTest --tests *AnomalyEvidenceReaderTest --max-workers=2
```

새 회귀는 forecast JSON/dataStatus를 임의 수정하지 않고 실제 TwinVersionWriter와
TwinAssumptionService를 사용한다. 기존 소유권 단독 테스트는 합성 forecast임을 그대로 구분한다.
외부 금융망·공유 배포·브라우저·Notification 수신 전체 E2E는 이번 변경에서 재실행하지 않았다.

## 문서와 호환성

FR-ALERT.md에 계산 준비와 관측 완전성 구분을 명시했다. 공개 API·Event payload·정책 버전·
DB schema·마이그레이션 변경은 없다. 고정 아키텍처·과거 승인 Spec·기존 검증 기록은 보존한다.
