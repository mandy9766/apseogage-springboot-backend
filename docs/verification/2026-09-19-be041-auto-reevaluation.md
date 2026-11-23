# S15P21A308-289 / BE-041 자동 재평가 검증·운영 인수

기준: Develop `c81ea614`, 전용 `feature/be-auto-reevaluation-S15P21A308-289` 작업 폴더.
요구사항: FR-RES-021, FR-ALERT-001·002, BR-019·020·048, NFR-003·024.

## 변경

- 사용자 ID가 없는 영속 `REEVALUATION / TWIN_UPDATED`만 Financial 시스템 전용 내부 GET을 사용한다.
  전용 토큰·호출 서비스·requestId와 경로의 사업장/매장/고정 버전을 확인한다. 사용자 FIN-I01은 그대로다.
- 이벤트 claim·이전 같은 매장 QUEUED 취소·Job/Outbox 접수를 하나의 트랜잭션으로 저장한다.
  실패 시 claim/취소도 롤백한다. 같은 매장의 역순 이벤트는 ACTIVE 변경 후에도 과거 Job을 추가하지 않는다.
- opt-in=true인데 유효한 길이의 시스템 토큰이 없으면 Consumer 기동을 거절한다.
  기본 false, Financial/Simulation A·B 자격증명 주입 위치만 Compose에 추가했다.
- DB migration, UI, 공개 API, 고정 아키텍처는 변경하지 않았다.

## 이번에 관측한 검증

접수 장애/소수·비양수 버전/역순 버전 테스트가 수정 전 실패했고 수정 후 통과했다.
추가 리뷰에서 ACTIVE 변경 후 역순 버전 문제를 발견하여 실패 재현 후 사업장+매장 기준으로 고쳤다.
독립 재리뷰에서 추가 필수 수정 사항은 없었다.

첫 실제 Docker E2E에서 공개 로그인·가정 승인·카드 계산·저장·수동 재평가·활성화를 거쳐,
새 승인 Twin 3의 자동 Job과 결과를 생성했다. 원래 저장 결과를 그대로 보존하고 공개 알림 조회에서
`SCENARIO_RISK_CHANGED` 1건을 확인했다. PostgreSQL 17.11, Redis 7.4.11, Kafka 4.1.2 및 실제
Auth/Financial/Simulation/Notification/Gateway 프로세스를 사용했다. 외부 금융망/AI 호출은 하지 않았다.

Compose 문법: `docker compose --env-file .env.example -f docker-compose.prod.yml config --no-interpolate --quiet` 통과.
시스템 자격증명 불일치 E2E에서 재시도 Job이 `TWIN_UPDATED`를 잃어 사용자 없는 FIN-I01을 호출하는
실패를 실제로 재현했다. 원본이 사용자 없는 자동 REEVALUATION인 경우에만 자동 trigger를 보존하도록
수정했다. 수동 USER_OPENED의 명시적 재시도는 기존 USER_REQUESTED 우선순위를 유지한다.
두 경로의 회귀를 추가했다. 최종 단일 Gradle 실행의 Simulation 전체 1,917건(337 suites)은 모두 통과했다.

중간에 병렬 Gradle 실행이 같은 build 출력을 갱신하여 ClassNotFound가 난 실행은 검증 근거에서 제외했다.
중단·생성 출력 정리 후 `--no-parallel --max-workers=2 --no-daemon` 단일 실행으로 다시 검증했다.

### 최종 완료 기록 — 2026-09-19 17:52 KST

최종 단일 Gradle 실행은 14분 37초, `BUILD SUCCESSFUL`로 종료했다.
- Simulation 전체: 1,917건, 실패·오류·건너뜀 0.
- Financial 전체: 2,155건, 실패·오류·건너뜀 0.
- 실제 Docker core + automatic E2E: 통과. 고의 자격증명 불일치로 원본 Job 실패를 확인하고,
  자격증명을 복원한 뒤 JOB-03 재시도로 성공했다. 같은 재시도 키는 같은 Job을 반환했다.
- Twin 3, actor=SYSTEM, 알림 1건, 원래 저장 결과 보존, 사업장 격리 및 기존 카드/수동 경로 통과.

```text
AUTOMATIC_REEVALUATION_VERIFIED job=job_01M2WDTJRC42M5AA0G0QJ07TSY retry=job_01M2WDV0R34K2ZDQK2XV2TZDME result=res_01M2WDVA103RHYTF2EVPCXB5PY twin=3 actor=SYSTEM alerts=1 savedPreserved=true credentialFailureRecovered=true
```

운영 활성화·커밋·푸시는 실행하지 않았다.

## 재현 명령

Java 21, Docker Desktop, Gradle wrapper 사용. Windows 로컬 UTF-8 컴파일 init script와
`-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul`을 적용했다.

```text
./gradlew.bat :simulation-service:test :financial-service:test :financial-service:baselineE2e -PcoreE2e=true -PautomaticE2e=true --no-parallel --max-workers=2 --no-daemon --console=plain
```

E2E는 테스트 전용 DB·컨테이너·합성 계정·일회성 자격증명을 만들고 종료한다.
결과는 `backend/financial-service/build/baseline-e2e/` 및 각 서비스 `build/test-results/`에 남는다.
운영 .env, 실제 금융망 키, 운영 DB를 사용하지 않는다.

## 운영 활성화·복구 순서 (이번에 실행하지 않음)

1. 배포 승인 후 두 서비스에 같은 별도 무작위 32자 이상 `AUTOMATIC_REEVALUATION_SERVICE_TOKEN`을 비밀값으로 주입한다.
   사용자 JWT·제공자 API 키를 재사용하지 않는다. Financial API와 Simulation A/B에만 전달한다.
2. ACTIVE 계획과 승인 가정의 기간·일별/월별 입력 준비를 확인하고
   `AUTOMATIC_REEVALUATION_ENABLED=true`로 Consumer를 opt-in한다. 기존 false는 유지 가능하다.
   주기적 입력 감지까지 사용할 때만 Financial batch의 `APSEOGAGE_TWIN_REFRESH_ENABLED=true`를 별도 적용한다.
3. Financial Outbox→Kafka→Simulation Job→결과→Notification 알림을 동일 Twin과 requestId/eventId로 확인한다.
   의미 있는 위험 악화·수신 동의·쿨다운 조건을 충족해야 알림이 생긴다. 결과 생성과 알림 발행을 혼동하지 않는다.
4. 접수 장애는 트랜잭션 롤백 후 Kafka Retry/DLT로 남는다. 원인 수정 뒤 승인된 DLT redrive 절차로
   원본 eventId를 유지한다. 무작정 offset을 과거로 돌리거나 처리 이력을 일괄 삭제하지 않는다.
5. `FAILED + retryable=true`인 실행 실패는 자격증명/연결을 복구한 뒤 공개 JOB-03 재시도를 사용한다.
   같은 재시도 키는 같은 새 Job을 반환하고 원본 사용자 없는 시스템 권한과 고정 Twin을 보존한다.
   INCOMPLETE/INVALID_JOB_INPUT은 수치를 채워 성공시키지 않고 근거 보완·새 승인 Twin으로 진행한다.
6. 이전 구현에서 이미 claim만 저장된 이벤트는 이 변경만으로 자동 복원되지 않는다. Job/Outbox 존재 여부를
   대조해 해당 eventId만 운영 승인하에 복구한다. 현재 작업은 과거 운영 데이터/offset을 변경하지 않았다.
7. 중지할 때 Consumer opt-in과 batch refresh를 false로 바꾸고 재기동한다. 이미 RUNNING인 Job·저장 결과는
   보존한다. 자격증명 회전은 자동 소비를 잠시 중지하고 양 서비스에 함께 적용한다.

공유 배포에서의 활성화·실제 외부 거래 유입·DLT 운영 redrive·Kafka 장애 failover는 이번 인수와 별개다.

## 발행 준비

사용자의 별도 커밋·푸시 요청으로 origin을 다시 fetch했다. Develop은 검증 기준과 같은 `c81ea614`이며 추가 병합은 없다. 직전 전체 검증 후 실행 코드 변경은 없으므로 동일 테스트를 재실행하지 않았다. 검증 문서를 함께 발행하며 운영 활성화·MR 생성·병합은 하지 않는다.
