# FE-009 결과 비교

- Jira: S15P21A308-272 · 담당자 박재명.
- 경로: `/scenarios/result`. 결과 ID가 없으면 기존 명시적 샘플을 표시한다. `?resultId=res_...`가 있으면 선택 사업장·매장을 확인해 AI-06 공개 설명만 조회한다.
- 기준: 최종 오프라인 프로토타입 SimReport 전체 화면 구성, [구현 Spec](../../../../docs/specs/2026-09-08-result-comparison-fe009.md). FE-009/014/015가 같은 화면을 공유하며 업무 분할을 이유로 구획을 제거하지 않는다.
- `model.ts`: FE 표시 모델/사업장·결과·월·버전 검증. `sample.ts`: 손작성 UI fixture.
- `ComparisonPage`: 주입식 로더·취소·오류/재시도 경계. 인증 연동 시 승인된 요청 맥락과 SIM-02 어댑터를 주입한다.
- `ComparisonContent`/`ComparisonChart`: 월별 순현금흐름과 원 단위 상세 표시. 서버의 차이/누적/평균/위험 값을 브라우저에서 재계산하지 않는다.
- 기본 예상과 계획은 같은 Twin/Engine/기준월. 전년도 실제와 차이가 나는 이유를 모두 계획 효과로 설명하지 않는다.
- `SimulationShell`은 결과 화면용 임시 셸이다. FE-002 공통 셸 연결 시 교체한다.

`ReportSections`는 판정·잔액 세 장면·유형 적합도·원인·기여도·근거·하단 액션을 원본 위치에 표시한다. 리포트 근거가 없으면 샘플로 채우지 않으며 개선안/저장 연동 전 버튼은 사유와 함께 비활성이다. 샘플 기여도는 손작성한 예제이지 계산 엔진이나 검증된 인과 추정이 아니다.

실제 SIM-02는 REVIEW. 외부 HTTP 호출은 Nginx/Gateway 경유로만 연결하고 UI 타입을 확정된 API DTO로 보지 않는다. 실제 연동 전에는 샘플 표시를 제거하지 않는다. 저장·Engine 개선안·리포트 데이터·Job 폴링의 실제 연결은 별도 작업이다.

`PublicResultReport`는 기존 리포트 구획·CSS를 재사용한다. 실제 결과 진입에서는 샘플 금액·월별 배열을 렌더링하지 않고 SIM-02 미제공 위치에 사유를 표시한다. AI-06의 설명·원인 금액·근거는 독립 조회하며 결과 ID 불일치, HTTP 실패, 잘못된 응답과 늦은 이전 범위 응답을 차단한다. VERIFIED 문장만 표시하고 DISCARDED/UNAVAILABLE에서도 Engine 원인 값은 유지한다. Simulation의 NON_NULL 직렬화가 생략하는 계약상 nullable 필드만 null로 정규화한다. 실제 결과 ID를 사용하는 서비스 HTTP 성공·브라우저 E2E는 이번 소비자 테스트로 입증되지 않는다.
