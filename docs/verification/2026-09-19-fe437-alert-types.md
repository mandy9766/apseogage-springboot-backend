# S15P21A308-437 / FE-022-1 유형별 알림과 마이페이지 범위 정리

## 승인 범위와 구현

2026-09-19 사용자 승인: 유형별 알림은 유지하고 사용자 임계값·쿨다운 편집,
자료 내려받기, 접속 기록, 사람 초대 UI는 제외한다. 공통 운영 임계값과 서버 감사 기록은 보존한다.
기준 Develop은 `6fcf35f8`, 작업 브랜치는 `feature/fe-mypage-alert-types-S15P21A308-437`이다.

- 기존 마이페이지 토글에서 ALT-05/06 공개 Gateway API로 9종 `typeSettings`를 조회·저장한다.
- Notification V3에 사용자·사업장별 JSONB 설정을 저장한다. 생략 키는 기존 수신 동작을 유지하는 true이며 전체 동의 기본값 false는 유지한다.
- 부분 변경, 생략·빈 객체 보존, 알 수 없는 코드·null·비불리언 거절, 동일 값 감사 중복 방지 및 동시 변경 잠금을 검증한다.
- 기존 위험 알림은 전체 동의와 유형 동의를 모두 만족해야 신규 수신한다. 해제 전 이력은 보존하며 재활성화 시 과거 이벤트를 소급 발행하지 않는다.
- 요구사항·공개/내부 API·ERD·이벤트·프로토타입 정합 문서를 함께 보완한다. 고정 아키텍처는 수정하지 않는다.

## 이번 실행 결과

| 검증 | 결과 |
| --- | --- |
| Notification 전체 테스트 및 bootJar | 80개 통과 |
| Gateway 알림·공통 오류·저장 시나리오·OpenAPI 회귀 | 116개 통과 |
| Frontend 전체 Vitest | 122개 파일, 1,393개 테스트 통과 |
| TypeScript · oxlint · Vite build | 통과; 기존 lint 경고 5개와 번들 크기 경고 존재 |
| OpenAPI 타입 재생성 후 TypeScript | 통과 |
| 실제 Docker · 공개 HTTP · Kafka 통합 | 1개 E2E 통과, 2분 19초 |

Notification 및 Gateway의 새 계약 실패 테스트와 FE 토글 실패 테스트를 먼저 관찰한 뒤 구현했다.
Docker E2E 첫 실행의 테스트 컴파일 오류(Kafka 지역 변수 참조)는 인스턴스 접속 주소로 수정했다.
재실행에서 `ALERT_TYPES_PUBLIC_VERIFIED partialPatch=preserved disabled=noReceipt enabled=newReceipt history=preserved invalid=400`을 확인했다.
같은 실행의 기존 기본 예상·계산·저장·수동 재평가·사용자 카드·타 사업장 격리 검증도 통과했다.
증거는 `backend/financial-service/build/test-results/baselineE2e/`의 JUnit XML에 남는다.
최종 FE API·화면 및 Notification 설정 저장 경계의 독립 읽기 전용 리뷰에서 중요 결함이 보고되지 않았다.

## 재현 명령과 적용 순서

Java 21 및 UTF-8 컴파일 설정을 사용한다. Gradle 작업은 동시에 실행하지 않는다.

```text
:notification-service:test :notification-service:bootJar
:financial-service:baselineE2e -PcoreE2e=true -PalertTypesE2e=true
```

배포 시 Notification V3 및 서비스 → Gateway → FE 순서로 적용한다. 과거 Notification 응답에
`typeSettings`가 없으면 Gateway는 값을 만들지 않으며 FE는 유형 토글을 비활성화한다.

## 검증의 한계

- 현재 실제 수신 생성 구현은 `SCENARIO_RISK_CHANGED` 경로다. 다른 8종의 설정 저장은 구현했지만 새로운 탐지·발행기는 이번 범위가 아니다.
- Docker 알림 검증은 격리 자료와 합성 위험 이벤트를 사용한다. 실제 운영 매장의 자동 계산이 위험 변화를 생성했다는 증거가 아니다.
- 공유 배포, 외부 금융망, 브라우저 픽셀 비교, GitLab CI는 이번 검증에 포함하지 않는다.
- 커밋·푸시·MR 생성·원격 병합은 하지 않았다.

## 발행 전 통합 검증

사용자 승인으로 Develop 2009e858을 로컬 병합했다. CURRENT_STATE.md 양쪽 기록을 보존했고 코드·DB 충돌은 없었다.
통합 후 관련 FE 156개와 TypeScript 검사 통과. 서버 변경이 없어 앞서 통과한 196개 및 Docker E2E는 반복하지 않았다.
구현 커밋 815d6c11과 검증 문서를 함께 발행한다. 원격 MR 생성·병합·배포는 하지 않는다.
