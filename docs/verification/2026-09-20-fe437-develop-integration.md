# S15P21A308-437 / FE-022-1 — 2026-09-20 Develop 통합 검증

## 범위

기존 `feature/fe-mypage-alert-types-S15P21A308-437`에 Develop `84198602`를 로컬 병합했다. 유형별 알림과 Develop의 290 이상 탐지 기능을 모두 보존했다. 원격 MR 병합·배포는 수행하지 않았다.

- 충돌 6개 파일을 해결하고 Notification V3 및 Financial V32를 모두 유지했다.
- E2E에서 유형 설정 검증과 이상 탐지 검증을 모두 호출한다.
- 기존 이상 탐지 테스트가 실제 `type_settings` 컬럼을 삭제하던 동작을 제거했다. 서비스의 설정 저장 경로로 유형 차단·허용을 검증하고, 잘못된 문자열 값은 DB 제약에서 거절되며 기존 설정이 유지되는지 확인한다.
- ALT·내부 Notification·FR-ALERT 문서에 두 기능의 통합 상태를 반영했다.

## 이번 실행 결과

- FE 관련 32개 테스트 통과, TypeScript/Vite 빌드 통과, lint 오류 0(기존 경고 5개).
- Notification 전체 88개 통과, 실패·스킵 0.
- Gateway 알림 및 OpenAPI 계약 83개 통과, 실패·스킵 0.
- Financial 테스트 소스 컴파일 통과.
- Docker 공개 HTTP·Kafka·DB 결합 E2E 통과(2분 5초). 유형 설정 부분 수정 보존, 비활성 시 신규 수신 없음, 재활성 시 신규 수신 생성, 기존 이력 보존, 잘못된 설정 400을 확인했다. LARGE_EXPENSE 이상 탐지 알림도 자동 재평가 동의 없이 전체 알림·유형 설정에 따라 수신되며 사업장 격리 검증이 통과했다.

## Docker 복구

Docker Desktop 프로세스가 존재해도 엔진 파이프가 없었다. 시작 로그에서 `sailor-ingest.sock`과 `engine.sock`의 접근 오류를 확인했다. 종료된 엔진의 임시 소켓 두 폴더를 백업 이름으로 보존하고 동시에 재생성한 뒤 Docker를 다시 시작했다. Docker 서버 `29.8.0` 응답과 실제 테스트 컨테이너 구동을 확인했다. 이미지·볼륨·DB 초기화는 하지 않았다.

## 명령

Java 21 및 UTF-8 컴파일 초기화 스크립트를 사용했다.

```text
:notification-service:test :gateway-api:test --tests '*Notification*Test' --tests '*OpenApiSpecTest'
:financial-service:baselineE2e -PcoreE2e=true -PalertTypesE2e=true -PanomalyE2e=true
```

실제 운영 자료·공유 배포 인수와 격리 합성 자료 기반 로컬 통합 검증은 구분한다. 과거 검증 수치는 이번 실행 수치에 포함하지 않았다.