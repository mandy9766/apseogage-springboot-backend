# S15P21A308-289 / BE-041 시스템 자동 재평가 후속

사용자 승인 범위: 시스템 실행 권한 계약, 접수 실패 복구, 격리 Docker 자동 재평가 인수, 활성화 절차. 운영 활성화·배포·커밋·푸시는 제외한다.

## 기준
- FR-RES-021, FR-ALERT-001·002, BR-019·020·048, NFR-003·024.
- Develop c81ea614. 기존 Consumer·Worker·결과·알림을 재사용한다. 고정 아키텍처는 변경하지 않는다.
- ACTIVE만 자동 실행한다. 사용자 ID를 만들거나 계획 생성자를 실행자로 대입하지 않는다.

## 시스템 읽기 계약
Financial의 별도 내부 GET `/internal/system/twins/{businessId}/stores/{storeId}/versions/{twinVersion}`은 Simulation 전용 자격증명으로 고정 버전을 읽는다. 기존 FIN-I01 사용자 계약과 응답을 재사용하되 인증 경로만 분리한다. 공개 Gateway 라우팅은 만들지 않는다.

`Authorization: Bearer <AUTOMATIC_REEVALUATION_SERVICE_TOKEN>`과 `X-Internal-Caller: simulation-service`, 유효한 `X-Request-Id`를 요구한다. 서버 설정 토큰이 없거나 32자 미만이면 항상 거절한다. 토큰은 상수 시간 비교하며 로그·응답에 남기지 않는다. 양 서비스의 환경 변수로만 주입한다. 권한은 이 읽기 endpoint 하나뿐이며 사용자 API·Twin 생성 권한으로 재사용하지 않는다. 양수 business/store/version 경로로 Financial 소유 데이터의 범위를 검사하고 다른 범위는 404 처리한다.

Worker는 영속된 `REEVALUATION` + `TWIN_UPDATED` + 사용자 ID 없음인 Job에만 시스템 조회를 사용한다. 사용자 실행은 기존 인증을 유지한다. 입력에 시스템 실행 플래그를 받아 승격하지 않는다. 불완전한 전망은 성공으로 보정하지 않는다.

## 접수와 복구
이벤트 멱등 기록·기존 대기 Job 취소·새 Job/Outbox를 하나의 Simulation DB 트랜잭션에 둔다. 실패하면 모두 롤백하여 Kafka 재전달이 다시 접수할 수 있다. 사업장 단위 직렬화로 역순/동시 이벤트도 최신 매장 Twin 대기 Job 하나로 수렴한다. 다른 매장의 버전 번호를 비교하지 않는다. RUNNING·수동 Job은 취소하지 않는다. 입력 위반도 기록만 성공시키지 않으며 DLT와 운영 복구 대상으로 남긴다.

## 활성화

공개 JOB-03으로 실패한 시스템 Job을 재시도할 때 원본의 `REEVALUATION/TWIN_UPDATED` 및 사용자 없음,
고정 입력·Twin을 보존한다. 기존 사용자 재시도는 `USER_REQUESTED` 우선순위를 유지한다.
opt-in=true인데 시스템 자격증명이 누락/32자 미만이면 Consumer 기동을 거절한다.
기본값 false 유지. 서비스 자격증명·정상 자동 경로·실패 복구·중복/역순·알림 인수를 격리 환경에서 먼저 검증한다. 운영에서는 자격증명 주입 후 opt-in, 소비 지연/실패·DLT/Outbox/Job을 확인한다. 되돌릴 때 자동 Consumer와 배치 갱신을 중지하고 실행 중 Job 및 저장 결과는 보존한다. 자료가 INCOMPLETE이면 승인 가정/연결을 먼저 보완하고 새 Twin을 생성한다.
