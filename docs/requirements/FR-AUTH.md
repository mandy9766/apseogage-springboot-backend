# FR-AUTH — 인증·사업장

> ID 접두사: `FR-AUTH` · 요구사항 수: 12 · 기준 버전: v1.5

이 문서는 인증·사업장 영역의 기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

2026-09-21 BE-040 후속: 로그아웃은 사용자 잠금 뒤 아직 유효한 Refresh Token을 처음 폐기할 때만
세션 버전을 증가시킨다. 이미 폐기·회전·만료된 토큰이나 없는 토큰의 재요청은 상태 변경 없이
204를 반환하여 이후 정상 로그인한 세션을 보존한다. [Spec](../specs/2026-09-21-logout-replay-idempotence.md).

2026-09-16 S15P21A308-333 / BE-002-3 후속은 FR-AUTH-004·005·006의 기존 온보딩에
실제 매장 등록·목록(STORE-01·02)을 연결한다. 사업장 생성만 완료된 경우 다음 단계로
이동하지 않고 매장 등록을 이어서 재시도한다. 상속 중인 매장 설정만 이후 사업장 변경을
따르고, 과거 Twin은 보존한다. [Spec](../specs/2026-09-16-store-onboarding-be002-3.md).
기존 333의 완료된 사업장 권한 구현과 요구사항 ID는 유지한다.

2026-09-19 BE-040 승인 후속은 FR-AUTH-003의 무효화를 사용자 세션 버전으로 검증한다.
Refresh 재사용 감지 후에는 같은 초에 발급한 Access도 거절하고, 직후 정상 재로그인은 허용한다.
Gateway는 Redis 권한 캐시와 별도로 매 보호 요청에서 Auth의 현재 버전을 확인한다.
확인 장애는 접근 허용 대신 503이며, 커밋 전에 이미 인증을 통과한 진행 중 요청의 취소까지
보장하지는 않는다. [승인 설계·배포 순서](../specs/2026-09-19-session-version-revocation.md).

2026-09-19 FE-023 세션 경계 보완은 AUTH-10이 준 대상 `userId`와 기존 로그인 유지 선택을
함께 적용한다. 응답에 없는 프로필은 이전 계정에서 복사하지 않는다. 사용자 전환 시 민감
조회·선택 사업장을 제거하며, AUTH-05는 탭 간 잠금과 토큰 원문 없는 사용 기록으로
동시/복제 세션 재사용을 막는다. 지원 조건과 보수적인 재로그인 조건은
[검증 기록](../verification/2026-09-19-fe251-session-boundaries.md)을 따른다.
<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 7건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [BE-002](../요구사항%20정의서.md#work-be-002) | 3종 인증·비밀번호 재설정·복수 사업장 API 구현 | 최주연 | Highest | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011, FR-AUTH-012 |
| [BE-040](../요구사항%20정의서.md#work-be-040) | 복수 사업장 권한·개인정보 마스킹·감사 보안 하드닝 | 최주연 | Highest | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011 |
| [BE-046](../요구사항%20정의서.md#work-be-046) | PortOne CI 본인인증·AuthIdentity 계정 연결 API 구현 | 최주연 | High | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011 |
| [FE-001](../요구사항%20정의서.md#work-fe-001) | 3종 로그인·회원가입·비밀번호 재설정·사업장 온보딩 구현 | 최주연 | Highest | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011, FR-AUTH-012 |
| [FE-023](../요구사항%20정의서.md#work-fe-023) | PortOne 본인인증·로그인 수단 연결 관리 UX 구현 | 최주연 | High | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011 |
| [INF-010](../요구사항%20정의서.md#work-inf-010) | Redis 인증·Token·멱등성·알림 Cache 구성 | 최주연 | High | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011 |
| [QA-011](../요구사항%20정의서.md#work-qa-011) | 3종 인증·CI 계정 연결·Token 보안 통합 검증 | 최주연 | High | FR-AUTH-001, FR-AUTH-002, FR-AUTH-003, FR-AUTH-004, FR-AUTH-005, FR-AUTH-006, FR-AUTH-007, FR-AUTH-008, FR-AUTH-009, FR-AUTH-010, FR-AUTH-011, FR-AUTH-012 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 요구사항 | 인수 조건 | 우선순위 |
| --- | --- | --- | --- |
| FR-AUTH-001 | 시스템은 토스 로그인, 카카오 로그인, 서비스 자체 이메일·비밀번호 회원가입·로그인을 제공해야 한다. | 세 방식 중 하나로 인증하면 동일 형식의 서비스 Token이 발급되고 미인증 사용자는 사업 데이터에 접근할 수 없다. | Highest |
| FR-AUTH-002 | 자체 회원가입은 이메일 중복·비밀번호 정책을 검증하고 비밀번호 원문을 저장하지 않아야 한다. | 중복 이메일은 신규 계정을 만들지 않으며 비밀번호는 안전한 단방향 Hash로 저장된다. | Highest |
| FR-AUTH-003 | 시스템은 로그인 갱신·로그아웃·만료와 제공자 연결 해제를 처리해야 한다. | 만료·해지된 자격증명으로 민감 요청을 수행할 수 없고 최소 하나의 로그인 수단은 유지된다. | Highest |
| FR-AUTH-004 | 사용자는 사업장명과 업종을 입력해 하나 이상의 사업장을 생성할 수 있어야 한다. | 필수값 누락 시 저장하지 않고 누락 항목을 표시한다. | Highest |
| FR-AUTH-005 | 사용자는 복수 사업장 중 현재 분석할 사업장을 선택할 수 있어야 한다. | 사업장을 바꾸면 Dashboard·거래·Twin·시나리오·알림이 선택 사업장 기준으로 함께 변경된다. | Highest |
| FR-AUTH-006 | 사용자는 사업장별 최소 유지 희망 잔액을 설정하고 변경할 수 있어야 한다. | 변경값은 해당 사업장의 이후 Simulation과 재평가에 반영된다. | Highest |
| FR-AUTH-007 | 서로 다른 로그인 수단을 연결할 때 PortOne V2 본인인증을 수행하고 서버에서 `VERIFIED` 결과와 CI를 확인해야 한다. | Client 응답만 신뢰하지 않고 서버 조회 결과가 성공인 경우에만 연결 절차를 진행한다. | Highest |
| FR-AUTH-008 | 사용자와 인증 수단을 분리해 한 사용자에게 복수 `AuthIdentity`를 연결할 수 있어야 한다. | provider와 providerUserId 조합은 유일하고 연결 후 어떤 방식으로 로그인해도 같은 내부 사용자 ID를 반환한다. | Highest |
| FR-AUTH-009 | 기존 계정 연결은 CI 일치와 사용자의 명시적 동의를 모두 충족해야 한다. | 이메일·이름·전화번호 일치만으로 계정을 자동 병합하지 않는다. | Highest |
| FR-AUTH-010 | CI가 다르거나 본인인증이 실패·취소·만료된 경우 계정을 연결하지 않아야 한다. | 기존 계정과 로그인 상태를 유지하고 실패 이유와 재시도 경로를 안내한다. | Highest |
| FR-AUTH-011 | 사용자는 마이페이지에서 연결된 로그인 수단을 조회하고 안전하게 해제할 수 있어야 한다. | 마지막 로그인 수단 해제는 차단하고 재인증 후에만 연결 상태를 변경한다. | Highest |
| FR-AUTH-012 | LOCAL 계정 사용자는 이메일로 비밀번호 재설정 링크를 요청하고 새 비밀번호를 설정할 수 있어야 한다. | 재설정 Token은 일회용이며 발급 후 30분에 만료되고, 재발급 시 이전 Token은 사용할 수 없다. | Highest |
