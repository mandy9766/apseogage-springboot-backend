# S15P21A308-290 / BE-045 · FR-ALERT-003 이상 알림 검증

기준: Develop `2009e858`, 로컬 `feature/be-anomaly-alerts-S15P21A308-290`.
사용자가 2026-09-19 승인한 [설계](../specs/2026-09-19-be290-anomaly-alerts.md)를 구현했다.
검증 후 사용자 요청으로 구현과 이 문서를 함께 커밋·푸시한다. 공유 배포·MR 생성/병합·Jira Done 변경은 하지 않는다.

## 구현

- Financial 정상 Twin 생성 트랜잭션에서 7종 결정론적 규칙을 평가한다. 탐지 근거·적용 정책·Outbox를 같은 트랜잭션에 저장한다.
- 매출/재료비/정산 지연/정산 금액 불일치/고정비/큰 지출/예측 이탈을 WARNING으로 발행한다. 미확정 분류·다른 매장·공용 귀속·불완전 기간은 비교에서 제외한다.
- Financial V32: 탐지 공개 ID·동결 payload·중복 인덱스·운영 정책 변경 이력. 기존 migration과 고정 아키텍처는 변경하지 않는다.
- Notification 실제 수신·중복 claim·24시간 Cooldown·인앱 동의·REPLAY 억제. 기존 SCENARIO_RISK_CHANGED는 유지한다.
- 기존 Gateway ALT 목록/상세와 FE 화면에 금액·비율·%p·일수·배수·표본 수를 전달한다. 화면 배치는 유지한다.

## 이번에 직접 실행한 검증

Java 21, UTF-8 compilation init, `--no-parallel --max-workers=2 --no-daemon` 사용.

| 검사 | 결과 |
| --- | --- |
| Notification 전체 테스트 | 81개 통과, 실패/오류/건너뜀 0 |
| Gateway 전체 테스트 | 595개 통과, 실패/오류/건너뜀 0 |
| Notification·Gateway bootJar | 통과 |
| Financial 전체 회귀 | 2,179개 실행: 2,177개 통과, 테이블 수 기대값 2건 실패 후 보완 |
| Financial 보완 재검증 | FlywayMigrationTest·RecurringPatternStorageMigrationTest 총 60개 통과, 실패/오류 0 |
| Docker 공개 HTTP/Kafka E2E | 최초 실행과 수신 완료 대기 보완 후 재실행 모두 통과 |
| FE alerts.test.tsx·anomaly-model.test.ts | 19개 통과 |
| FE 타입 검사·Vite build | 통과 |
| 변경 FE 파일 oxlint | 오류 0; 기존 AlertCards set-state-in-effect 경고 1건 |
| diff 공백 검사 | 통과 |

전체 실행에서 실패한 두 검사는 신규 정책 이력 테이블을 포함해 50→51개로 기대값을 보완했다. 이후 해당 두 클래스의 60개를 재실행했다. 전체 2,179개를 수정 후 다시 실행했다고 보고하지 않는다.

실행한 주요 명령:
```text
gradlew :notification-service:test :gateway-api:test :notification-service:bootJar :gateway-api:bootJar
gradlew :financial-service:test
gradlew :financial-service:test --tests *FlywayMigrationTest --tests *RecurringPatternStorageMigrationTest
gradlew :financial-service:baselineE2e -PcoreE2e=true -PanomalyE2e=true
node node_modules/vitest/vitest.mjs run src/features/alerts/__tests__/alerts.test.tsx src/features/alerts/__tests__/anomaly-model.test.ts
node node_modules/typescript/bin/tsc -b
node node_modules/vite/bin/vite.js build
```

## 실제 HTTP·Kafka 인수

격리 PostgreSQL 17.11·Redis 7.4.11·Kafka 4.1.2와 독립 Auth/Financial/Simulation/Notification/Gateway bootJar를 실행했다.
외부 금융망/운영 자료 대신 테스트 원천 거래를 격리 DB에 준비했다. 이벤트·알림을 직접 삽입하지 않았다.

1. 공개 알림 설정에서 인앱 동의 true, 자동 재평가 동의 false를 저장한다.
2. 동일 분류 과거 지출 10건(각 30,000원), 전일 지출 100,000원을 준비한다.
3. 인증된 공개 Twin 생성 API 및 Job 성공을 거쳐 탐지·Outbox·Kafka 수신을 실행한다.
4. 공개 ALT 목록/상세에서 LARGE_EXPENSE 1건, 실제 cfe 근거 ID, 기준 30,000원·현재 100,000원·Twin 버전·표본 수를 확인한다.
5. 다음 Twin에서도 같은 원인을 탐지하고 수신 처리 완료 후 Cooldown으로 게시가 1건임을 확인한다.

기존 초안·카드·실행·저장·수동 재평가·대시보드·다른 사업장 격리도 동일 E2E에서 통과했다.
전체 7종은 정책/서비스/수신 테스트로 검증했고, 실제 생산자부터 공개 HTTP까지 이어진 대표 인수는 LARGE_EXPENSE다.

## 리뷰 보완 및 제한

- UNKNOWN 지출끼리 통계 표본을 만드는 오탐을 차단했다.
- 월별로 서로 다른 POS 채널 집합을 비교하는 오탐을 차단했다.
- 공용 예정 거래/반복 항목이 포함된 과거 예상은 매장 전용 실적과 비교하지 않는다. 원천 삭제 시에도 보수적으로 제외한다.
- 정책 비활성 유지 및 변경 이력 보존을 DB 테스트로 확인했다.
- 437 / FE-022-1은 기준 Develop에 미병합이다. 유형 설정 컬럼/키 부재는 기존 전체 동의를 유지하고, 존재하는 명시적 false는 억제하는 호환 테스트를 했다. 437 브랜치 전체를 병합한 통합 실행은 하지 않았다.
- 월간 탐지는 완료 월 전체의 명시적 계좌 수집 구간과 확정 분류가 필요하다. 부족한 자료를 0으로 채우지 않으므로 알림이 없을 수 있다.
- 사용자 임계값 편집·Push·외부 POS 제공자·정산 지연 시뮬레이션 효과·운영 배포는 이번 범위가 아니다.
- 자동 Twin 갱신의 기존 기본 비활성 설정을 바꾸지 않았다. 정상 Twin 생성이 실행될 때 탐지한다.
- Vite의 기존 큰 번들 경고는 남아 있다. 운영·공유 환경 인수 및 실제 사용자 브라우저 수동 검증은 별도다.

최종 재검증(21:03 KST)은 정상 Twin 3 생성 후 다음 Twin 4의 이벤트까지 Notification LIVE 처리가 완료됐음을 확인했고, 공개 LARGE_EXPENSE 수신은 1건이었다. 마이그레이션 60개 + E2E 실행 명령은 종료 코드 0으로 완료했다.
