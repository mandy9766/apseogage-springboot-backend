# NFR — 비기능 요구사항

> ID 접두사: `NFR` · 요구사항 수: 35 · 기준 버전: v1.5

이 문서는 성능·보안·신뢰성·운영성·사용성에 공통 적용되는 비기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 31건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [AI-006](../요구사항%20정의서.md#work-ai-006) | AI 요약·설명 장애 Fallback·금융 안전정책 구현 | 고대영 | Highest | NFR-034 |
| [AI-010](../요구사항%20정의서.md#work-ai-010) | 내 가게·계획·외부 상권 근거 기반 AI 질의응답 구현 | 고대영 | High | NFR-034 |
| [BE-037](../요구사항%20정의서.md#work-be-037) | AI 카드 요약·결과 설명·질의응답 Tool Gateway·감사 로그 구현 | 고대영 | Highest | NFR-034 |
| [BE-040](../요구사항%20정의서.md#work-be-040) | 복수 사업장 권한·개인정보 마스킹·감사 보안 하드닝 | 최주연 | Highest | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [BE-021](../요구사항%20정의서.md#work-be-021) | 30일 일 단위 현금흐름 계산 엔진 구현 | 최태선 | High | NFR-001, NFR-002, NFR-004, NFR-025, NFR-026 |
| [BE-022](../요구사항%20정의서.md#work-be-022) | 기준월 포함 향후 12개월 월 단위 시뮬레이션 구현 | 최태선 | Highest | NFR-001, NFR-002, NFR-004 |
| [BE-023](../요구사항%20정의서.md#work-be-023) | SimulationRun·Result 버전·화면 일관성 구현 | 최태선 | Highest | NFR-001, NFR-002 |
| [BE-024](../요구사항%20정의서.md#work-be-024) | 진단·Dashboard·운영 목표 핵심 지표 계산 구현 | 최태선 | Highest | NFR-001, NFR-002, NFR-035 |
| [BE-025](../요구사항%20정의서.md#work-be-025) | 기본 예상·계획 1개 비교와 원인 기여도 계산 구현 | 최태선 | Highest | NFR-001, NFR-002, NFR-004, NFR-035 |
| [BE-027](../요구사항%20정의서.md#work-be-027) | Simulation 입력 무결성·AI 숫자 차단 구현 | 최태선 | Highest | NFR-001, NFR-004, NFR-006, NFR-034 |
| [BE-046](../요구사항%20정의서.md#work-be-046) | PortOne CI 본인인증·AuthIdentity 계정 연결 API 구현 | 최주연 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [FE-002](../요구사항%20정의서.md#work-fe-002) | 반응형 앱 셸·사업장 선택·맥락형 이동 구조 구현 | 최주연 | High | NFR-033 |
| [FE-008](../요구사항%20정의서.md#work-fe-008) | 한 화면 대시보드·실제 12개월·적용 결과 전망 구현 | 박재명 | Highest | NFR-035 |
| [FE-009](../요구사항%20정의서.md#work-fe-009) | 전년도 실제·계획·기본 예상 결과 비교 화면 구현 | 박재명 | Highest | NFR-035 |
| [FE-018](../요구사항%20정의서.md#work-fe-018) | 반응형·접근성·맥락형 이동·로딩/빈/오류 UX 마감 | 박재명 | High | NFR-033 |
| [FE-024](../요구사항%20정의서.md#work-fe-024) | AI에게 물어보기·출처·근거·한계 화면 구현 | 고대영 | High | NFR-034 |
| [INF-002](../요구사항%20정의서.md#work-inf-002) | 개발·시연 환경, DB·파일 저장소·시크릿 구성 | 최태선 | Highest | NFR-008, NFR-020, NFR-027, NFR-028, NFR-029, NFR-032 |
| [INF-003](../요구사항%20정의서.md#work-inf-003) | 12개월 비식별 Seed·골든 정답 Fixture 구성 | 최태선 | Highest | NFR-001, NFR-002, NFR-004, NFR-006 |
| [INF-005](../요구사항%20정의서.md#work-inf-005) | 조회·Simulation·Import 성능·부하 검증 | 박재명 | Medium | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [INF-006](../요구사항%20정의서.md#work-inf-006) | 외부 실패 격리·재시도·관측성·복구 운영 구성 | 박재명 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [INF-007](../요구사항%20정의서.md#work-inf-007) | 모듈 경계·배포·백업·운영 문서 최종화 | 박재명 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [INF-008](../요구사항%20정의서.md#work-inf-008) | Public API Server/Gateway·Private 서비스 경계 구성 | 최주연 | Highest | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [INF-009](../요구사항%20정의서.md#work-inf-009) | Kafka Producer·Consumer·비동기 실행 구조 구성 | 최태선 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [INF-010](../요구사항%20정의서.md#work-inf-010) | Redis 인증·Token·멱등성·알림 Cache 구성 | 최주연 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |
| [QA-001](../요구사항%20정의서.md#work-qa-001) | v1.5 실행 월·결과 리포트·히스토리·재평가 정책 확정 | 박재명 | Highest | NFR-035 |
| [QA-003](../요구사항%20정의서.md#work-qa-003) | Simulation 골든 회귀·KPI·결과 계약 일관성 검증 | 최태선 | High | NFR-001, NFR-002, NFR-004, NFR-026, NFR-035 |
| [QA-005](../요구사항%20정의서.md#work-qa-005) | v1.3 핵심 E2E·5단계 사용성·브라우저 호환 검증 | 박재명 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032, NFR-033, NFR-035 |
| [QA-006](../요구사항%20정의서.md#work-qa-006) | 권한·민감정보·외부 장애·성능 통합 검증 | 최주연 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032, NFR-034 |
| [QA-007](../요구사항%20정의서.md#work-qa-007) | AI 카드 요약·결과 설명·근거 기반 질의응답 안전 평가 | 고대영 | High | NFR-034 |
| [QA-009](../요구사항%20정의서.md#work-qa-009) | 9→3 백테스트 실행 및 예측 오차 지표 검증 | 최태선 | High | NFR-001, NFR-004, NFR-020, NFR-021 |
| [QA-011](../요구사항%20정의서.md#work-qa-011) | 3종 인증·CI 계정 연결·Token 보안 통합 검증 | 최주연 | High | NFR-001, NFR-002, NFR-003, NFR-004, NFR-005, NFR-006, NFR-007, NFR-008, NFR-009, NFR-010, NFR-011, NFR-012, NFR-013, NFR-014, NFR-015, NFR-016, NFR-017, NFR-018, NFR-019, NFR-020, NFR-021, NFR-022, NFR-023, NFR-024, NFR-025, NFR-026, NFR-027, NFR-028, NFR-029, NFR-030, NFR-031, NFR-032 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 영역 | 요구사항 | 검증 기준 | 우선순위 |
| --- | --- | --- | --- | --- |
| NFR-001 | 정확성 | 동일 엔진 버전과 동일 입력은 동일 결과를 반환해야 한다. | 반복 결과 원 단위 동일 | Highest |
| NFR-002 | 정확성 | 골든 데이터의 결과는 수작업 정답과 일치해야 한다. | 자동 테스트 통과 | Highest |
| NFR-003 | 멱등성 | 외부 거래·파일 행·Job 요청이 중복 반영되지 않아야 한다. | 동일 요청 2회 후 합계·결과 불변 | Highest |
| NFR-004 | 추적성 | Simulation은 데이터 시점·기간·품질·Twin·입력·가정·예측 모델·엔진 버전과 비용 연동 근거를 추적해야 한다. | 같은 Snapshot 재현 및 결과 상세 근거 확인 | Highest |
| NFR-005 | AI 신뢰성 | AI 설명의 금융 숫자는 Engine 결과와 일치해야 한다. | 응답 교차검증 통과 | Highest |
| NFR-006 | 보안 | 계좌번호·개인정보를 화면·로그에서 마스킹해야 한다. 단, 인증·사업장 권한이 검증된 본인 월별 거래 상세(TWIN-07)의 거래처명은 캡처한 원명을 표시한다. 로그·AI·계좌번호 마스킹에는 예외를 적용하지 않는다. | 로그·화면 점검 | Highest |
| NFR-007 | 보안 | 타 사업장 데이터 접근을 차단해야 한다. | 권한 우회 테스트 차단 | Highest |
| NFR-008 | 보안 | 외부 계정 비밀번호·API Key 원문을 저장하지 않고, 영속 연결정보와 Refresh Token은 암호화 저장하며 모든 Token 원문을 로그에 남기지 않아야 한다. | 저장소·로그·암호화 설정 점검 | Highest |
| NFR-009 | 네트워크 | Public Endpoint는 Edge/API Server로 제한해야 한다. | 내부 서비스 직접 접근 차단 | Highest |
| NFR-010 | 네트워크 | 금융·Simulation·AI·Notification 서비스는 Private 영역에 배치해야 한다. | 네트워크 정책 확인 | Highest |
| NFR-011 | 인증 | Auth/Identity Service가 인증·계정 연결을 처리하고 API Server가 서비스 Token과 권한을 검증해 내부 요청에 사용자·사업장 문맥을 전달해야 한다. | 위변조 요청과 타 사용자 Identity 연결 차단 | Highest |
| NFR-012 | 성능 | 일반 조회 API는 P95 2초 이내를 목표로 한다. | 대표 부하 테스트 | Highest |
| NFR-013 | 성능 | 1,000개 이하 후보 Simulation은 10초 이내 완료를 목표로 한다. | 시연 환경 측정 | Highest |
| NFR-014 | 성능 | 10,000행 이하 Import는 30초 이내 완료를 목표로 한다. | 대표 파일 측정 | Highest |
| NFR-015 | 가용성 | 일부 외부 소스 실패가 전체 조회 실패로 이어지지 않아야 한다. | 장애 주입 후 기존 데이터 조회 | Highest |
| NFR-016 | 복구성 | 실패 시 마지막 성공 시각과 재시도 수단을 제공해야 한다. | 오류 화면에서 확인·재시도 | Highest |
| NFR-017 | 메시징 | Kafka Producer와 Consumer 책임을 분리해야 한다. | Topic별 생산·소비 주체 문서화 | Highest |
| NFR-018 | 메시징 | Kafka 메시지는 Consumer Service를 거쳐 DB에 반영해야 한다. | Kafka와 DB 직접 연결 없음 | Highest |
| NFR-019 | 캐시 | Redis는 Session·인가 결과·외부 API Access Token·멱등성·단기 Job 상태·알림 Dedup/Cooldown 용도로 제한해야 한다. | PostgreSQL·암호화 영속정보와 Cache 역할 구분 | Highest |
| NFR-020 | 저장소 | PostgreSQL을 사용자·업무·Snapshot·결과의 System of Record로 사용해야 한다. | 영속 데이터 복구 가능 | Highest |
| NFR-021 | 사용성 | 데이터 연결 후 `카드 선택 → 실행 월 선택 → 운영 유형 선택 → 카드 배치 → 결과`의 5개 주요 단계로 핵심 시뮬레이션을 완료해야 한다. | 단계 표시·뒤로 가기·입력 보존을 포함한 사용성 테스트 | Highest |
| NFR-022 | 반응형 | 데스크톱·모바일에서 핵심 정보를 확인해야 한다. | 대표 해상도 검증 | Highest |
| NFR-023 | 접근성 | 색상만으로 안전·위험을 구분하지 않아야 한다. | 텍스트·아이콘 병행 | Highest |
| NFR-024 | 관측성 | Sync·Import·Simulation·AI 영향 요약·결과 설명의 성공·실패를 추적해야 한다. | requestId로 로그 연결 | Highest |
| NFR-025 | 유지보수성 | 수집·Simulation·Optimization·AI 설명 모듈을 분리해야 한다. | 인터페이스·계약 테스트 존재 | Highest |
| NFR-026 | 테스트 | 핵심 계산·제약·카드 입력 검증·AI 설명 근거에 자동 테스트가 있어야 한다. | CI 통과 | Highest |
| NFR-027 | 개인정보 | 업로드 원본은 Private 저장소와 최소 권한을 사용해야 한다. | 접근 정책 점검 | Highest |
| NFR-028 | 배포 | 개발·시연 환경의 설정과 시크릿을 분리해야 한다. | 환경별 기동 재현 | Highest |
| NFR-029 | 복구 | PostgreSQL과 업로드 파일의 백업·복구 절차를 제공해야 한다. | 복원 리허설 성공 | Highest |
| NFR-030 | 운영 모니터링 | 운영자용 고급 모니터링 Dashboard와 분산 추적은 Highest 완료 후 적용할 수 있다. | 사용자 Financial Twin Dashboard와 구분하고 기본 로그·헬스체크를 먼저 확보 | Medium |
| NFR-031 | Token Cache | 외부 API Access Token은 제공자 만료 시각을 넘지 않는 TTL로 Redis에 저장하고 로그아웃·연결 해제·폐기 시 삭제해야 한다. | 만료·해제 후 Cache Token 재사용 차단 | Highest |
| NFR-032 | 개인정보 | CI는 계정 연결 비교에 필요한 보호된 값으로만 저장하고 화면·로그·일반 API 응답에 노출하지 않아야 한다. | 암호화 또는 Keyed Hash 적용과 노출 테스트 | Highest |
| NFR-033 | 사용성 | 사용자 화면 이동은 현재 맥락의 CTA와 연결 버튼으로 제공하고 프로토타입용 전체 화면 이동 바는 배포 화면에 노출하지 않아야 한다. | 주요 사용자 흐름별 이전·다음·상세 이동 경로 검증 | Highest |
| NFR-034 | AI 개인정보 | AI Tool은 질문에 필요한 마스킹·집계 데이터만 전달하고 원문 계좌번호·인증정보·개인식별정보를 전달하지 않아야 한다. | Prompt·Tool Payload·로그 민감정보 점검 | Highest |
| NFR-035 | 용어 일관성 | 현재 잔액·지금 사용 가능한 현금·순현금흐름·기본 예상·최소 유지 잔액·공헌이익·운영손익·최저 월말잔액을 서로 다른 개념으로 표시해야 한다. | 월중/월말 위험, 이익/현금 및 비교 기준을 화면·API·도움말에서 검수 | Highest |
