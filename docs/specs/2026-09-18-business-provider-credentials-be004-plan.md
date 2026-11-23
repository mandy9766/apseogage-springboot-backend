# BE-004 Implementation Plan

Goal: S15P21A308-234 / OI-033의 사업장별 금융망 계정 격리와 기존 계좌 화면 연결.
Spec: 2026-09-18-business-provider-credentials-be004.md (사용자 2026-09-18 승인).
Architecture: Gateway의 Auth 권한 결과 → Financial 제공자 식별 바인딩 → Redis userKey 캐시.
Tech stack: Spring Boot 4, PostgreSQL/Flyway, Redis, React/TypeScript.
Execution: subagent-driven-development로 Gateway/FE 작업을 분리하고 Financial 구현과 통합 검증은 주 작업에서 수행한다. 커밋/푸시는 하지 않는다.

- [x] Financial: ProviderBusinessBinding 저장소, BusinessProviderCredentialResolver, 캐시를 추가한다. `bind(long,String)`, `resolve(long,ProviderCode)`를 제공한다. 숫자 ID/공개 ID 충돌을 거절하고 SSAFY 계정 ID를 공개 ID에서 파생한다. 캐시 만료 후 같은 계정을 다시 조회한다.
- [x] RED/GREEN: 기존 공통 자격증명의 사업장 분리 실패를 먼저 재현하고, 누락 바인딩·캐시 소실·제공자 실패 테스트를 추가했다. Redis 인증 대기와 제공자 인증 오류 회귀도 실패 재현 후 보완했다. 기존 결함을 단언하던 MultiBusinessIsolationTest와 SingleTenantConstraintTest를 실제 격리 검증으로 교체한다.
- [x] Financial 안전 경계: 승인된 X-Business-Public-Id를 연결 경로에서 수신하고 영속 바인딩한다. V27로 기존 REAL 연결과 진행 중 인증을 재사용하지 못하게 한다. 소유 재확인 전 Worker 호출을 차단한다. 운영 REAL adapter의 공통 자격증명 fallback을 제거한다.
- [x] Gateway: DS-02/04/06/07/08 및 필요한 SYNC 공개 경로를 기존 내부 API에 연결한다. 사용자 제공 내부 헤더를 복사하지 않고 권한 결과로 재작성한다. 기존 DS 목록/상세/해제는 유지한다. 성공·오류·멱등·권한 경계 테스트를 추가한다.
- [x] FE: 기존 온보딩 계좌 선택 위치에 공개 계좌 조회·소유 확인·연결을 배선한다. 실제 연결 실패를 샘플 성공으로 대체하지 않는다. 기존 레이아웃과 명시적 시연을 보존한다. 사업장 변경 시 진행 상태를 폐기한다.
- [x] GREEN: Financial/Gateway 관련 회귀, FE 타입·lint·테스트 및 가능한 격리 HTTP 통합을 실행한다. 실제 금융망 계정 생성/1원 인증은 실행하지 않는다.
- [x] 전체 diff 리뷰: 권한 우회·전역 fallback·과거 연결 재사용·동시성·비밀 로그를 확인한다. 계약/common/ERD/schema/spec/current-state/verification을 정렬하고 실제 검증 범위만 기록한다.

Ruling: 기존 REAL 연결은 자동 계정 전환 없이 실패 상태로 보존하고 재인증을 요구한다. 새 바인딩은 비밀값이 아니지만 Financial의 제공자 계정 식별만 저장하며 Auth 권한 사본은 저장하지 않는다.
