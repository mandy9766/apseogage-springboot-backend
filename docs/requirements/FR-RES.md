# FR-RES — 결과·비교·시나리오 생명주기

> ID 접두사: `FR-RES` · 요구사항 수: 21 · 기준 버전: v1.5

이 문서는 결과·비교·시나리오 생명주기 영역의 기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 24건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [BE-023](../요구사항%20정의서.md#work-be-023) | SimulationRun·Result 버전·화면 일관성 구현 | 최태선 | Highest | FR-RES-019 |
| [BE-021](../요구사항%20정의서.md#work-be-021) | 30일 일 단위 현금흐름 계산 엔진 구현 | 최태선 | High | FR-RES-014 |
| [BE-024](../요구사항%20정의서.md#work-be-024) | 진단·Dashboard·운영 목표 핵심 지표 계산 구현 | 최태선 | Highest | FR-RES-018 |
| [BE-025](../요구사항%20정의서.md#work-be-025) | 기본 예상·계획 1개 비교와 원인 기여도 계산 구현 | 최태선 | Highest | FR-RES-002, FR-RES-017, FR-RES-018 |
| [BE-035](../요구사항%20정의서.md#work-be-035) | Preference 점수·유사 후보 제거·추천 실행안 1개 선정 구현 | 최태선 | Highest | FR-RES-003 |
| [BE-038](../요구사항%20정의서.md#work-be-038) | 저장 시나리오 CRUD·버전 Snapshot 구현 | 박재명 | Highest | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016 |
| [BE-039](../요구사항%20정의서.md#work-be-039) | SAVED 히스토리 요청형 최신 재평가·변화 비교 구현 | 최태선 | High | FR-RES-012, FR-RES-019, FR-RES-020, FR-RES-021 |
| [BE-041](../요구사항%20정의서.md#work-be-041) | ACTIVE 전용 자동 재평가·Dashboard 변화 반영 구현 | 최태선 | High | FR-RES-021 |
| [BE-042](../요구사항%20정의서.md#work-be-042) | 공통 비동기 Job 상태·재시도·멱등성 API 구현 | 최태선 | High | FR-RES-012, FR-RES-021 |
| [BE-043](../요구사항%20정의서.md#work-be-043) | 시나리오 DRAFT·SAVED·ACTIVE·ARCHIVED 생명주기 구현 | 박재명 | Highest | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016 |
| [FE-008](../요구사항%20정의서.md#work-fe-008) | 한 화면 대시보드·실제 12개월·적용 결과 전망 구현 | 박재명 | Highest | FR-RES-019 |
| [FE-009](../요구사항%20정의서.md#work-fe-009) | 전년도 실제·계획·기본 예상 결과 비교 화면 구현 | 박재명 | Highest | FR-RES-017, FR-RES-018, FR-RES-019 |
| [FE-014](../요구사항%20정의서.md#work-fe-014) | 판정·12개월 흐름·원인·Engine 개선안 결과 리포트 구현 | 박재명 | Highest | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016, FR-RES-017, FR-RES-018, FR-RES-019 |
| [FE-015](../요구사항%20정의서.md#work-fe-015) | 시뮬레이션 히스토리·저장/최신 결과 비교 화면 구현 | 박재명 | Highest | FR-RES-001, FR-RES-002, FR-RES-003, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-012, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016, FR-RES-017, FR-RES-020, FR-RES-021 |
| [FE-016](../요구사항%20정의서.md#work-fe-016) | 저장된 미래 목록·복제·편집·삭제 화면 구현 | 박재명 | High | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016 |
| [FE-017](../요구사항%20정의서.md#work-fe-017) | 저장 시나리오 최신 Twin 재평가·변화 화면 구현 | 박재명 | Medium | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016 |
| [FE-020](../요구사항%20정의서.md#work-fe-020) | Initial Sync·Simulation·SAVED 재평가 Job 상태 UI 구현 | 박재명 | High | FR-RES-012, FR-RES-021 |
| [FE-021](../요구사항%20정의서.md#work-fe-021) | 계획 초안 1개·임시 저장·활성 선택 UX 구현 | 박재명 | Highest | FR-RES-001, FR-RES-002, FR-RES-004, FR-RES-005, FR-RES-006, FR-RES-007, FR-RES-008, FR-RES-009, FR-RES-010, FR-RES-011, FR-RES-013, FR-RES-014, FR-RES-015, FR-RES-016 |
| [QA-003](../요구사항%20정의서.md#work-qa-003) | Simulation 골든 회귀·KPI·결과 계약 일관성 검증 | 최태선 | High | FR-RES-017, FR-RES-018, FR-RES-019 |
| [QA-004](../요구사항%20정의서.md#work-qa-004) | Sprint 3 비연속 실행 월·계획 결과·저장 통합 검증 | 박상은 | High | FR-RES-017 |
| [QA-005](../요구사항%20정의서.md#work-qa-005) | v1.3 핵심 E2E·5단계 사용성·브라우저 호환 검증 | 박재명 | High | FR-RES-020, FR-RES-021 |
| [QA-010](../요구사항%20정의서.md#work-qa-010) | v1.5 요구사항·API·ERD 계약 정합성 검토 | 박재명 | High | FR-RES-020, FR-RES-021 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 요구사항 | 인수 조건 | 우선순위 |
| --- | --- | --- | --- |
| FR-RES-001 | 결과는 WHEN·HOW MUCH·WHY·WHAT IF 순서로 제공해야 한다. | 네 영역에 계산값 또는 근거 설명이 존재한다. | Highest |
| FR-RES-002 | 기본 예상과 사용자 계획을 동일 기간 축에서 비교해야 한다. | 그래프와 핵심 지표 차이를 확인한다. | Highest |
| FR-RES-003 | 최대 2개의 Rescue Plan을 동시에 비교할 수 있어야 한다. | 조건·최저 잔액·Cash Gap·안전마진·비용·지연을 비교한다. | Medium |
| FR-RES-004 | 실제·예정·가정·장기 가정을 구분해야 한다. | 결과의 출처를 추적한다. | Highest |
| FR-RES-005 | 시나리오 상태를 `DRAFT`, `SAVED`, `ACTIVE`, `ARCHIVED`로 관리해야 한다. | API·DB·화면이 같은 상태값을 사용한다. | Highest |
| FR-RES-006 | 사용자는 이름을 지정해 초안을 저장할 수 있어야 한다. | 저장 목록에 나타난다. | Highest |
| FR-RES-007 | 저장 시나리오를 조회·복제·수정·삭제할 수 있어야 한다. | 복제본 수정이 원본을 변경하지 않는다. | Highest |
| FR-RES-008 | 사업장당 하나의 시나리오만 ACTIVE로 선택할 수 있어야 한다. | 새 활성 선택 시 이전 활성 상태가 해제된다. | Highest |
| FR-RES-009 | 활성 계획은 Dashboard의 현재 적용 결과로 반영해야 하며 활성 계획이 없으면 최신 기본 예상을 적용해야 한다. | Dashboard의 두 그래프 보기는 같은 적용 결과 하나를 표현하며, 기본 예상과 사용자 계획의 직접 비교는 결과 화면에서 제공한다. | Highest |
| FR-RES-010 | 저장 당시 Twin·카드·제약·가정·결과 Snapshot을 보존해야 한다. | 직접 금액·효과 비율·비용 분모·기간 기준·회차 길이·켜짐·두 운영 유형/비율을 저장 당시 버전으로 복원한다. 구형 분모/3유형은 재확인 전 무단 변환하지 않는다. | Highest |
| FR-RES-011 | 불러오기가 편집 중 초안을 덮어쓸 경우 확인해야 한다. | 확인 전 기존 초안을 변경하지 않는다. | Highest |
| FR-RES-012 | SAVED 시나리오를 히스토리에서 열어 명시적으로 재평가를 접수하거나 사용자가 재계산을 요청하면 최신 Twin으로 재평가할 수 있어야 한다. | 상세 GET 자체는 Job을 만들지 않고 `RES-04` 호출로 `USER_OPENED` 또는 `USER_REQUESTED` Job을 만든다. 저장 당시 결과는 보존하고 최신 재평가 결과·기준 시각·변화량을 별도 이력으로 비교하며 SAVED를 자동 활성화하지 않는다. | Highest |
| FR-RES-013 | 재평가 시 판정 변화와 주요 원인을 표시해야 한다. | 최저 잔액·Cash Gap 변화 원인을 제공한다. | Highest |
| FR-RES-014 | 결과 화면의 ‘부족’ 용어는 Cash Gap과 최소 유지 잔액 위반 중 무엇인지 표시해야 한다. | 일 종료 잔액이 0원 미만일 때만 Cash Gap이고, 0원 이상이지만 `minimumReserveAmount` 미만이면 최소 유지 잔액 위반으로 표시한다. 두 위반과 회복 시점을 각각 구분한다. | Highest |
| FR-RES-015 | Result의 계산 상태·계산 기준 시각을 표시하고 식별자·버전은 내부 추적·검증에 유지해야 한다. | Preview·최종·과거 결과와 오래된 결과를 구분하되 Result/Scenario ID·Twin/Engine·예측 모델 버전은 사용자에게 표시하지 않는다. | Highest |
| FR-RES-016 | 사용자는 저장 시나리오를 보관 상태로 전환할 수 있어야 한다. | ARCHIVED는 기본 목록에서 분리된다. | Medium |
| FR-RES-017 | MVP 결과 비교는 사용자 화면의 `기본 예상`과 현재 실행한 계획 1개를 기본 단위로 해야 한다. | 두 결과가 같은 기준월·기간·Twin 버전으로 나란히 표시된다. | Highest |
| FR-RES-018 | 결과는 연간 누적 순현금흐름·월평균 순현금흐름·최저 잔액과 시점·순현금흐름 음수 월 수·Cash Gap·최소 유지 잔액 위반을 표시해야 한다. | 월별 유입·유출·순현금흐름은 같은 결과 배열로 검증한다. Cash Gap/최저 잔액은 원래 계산 해상도를 보존하며 v6 월별 보유 목표의 안전마진은 min(월말 잔액-해당 월 목표)로 계산한다. 월중 위험과 월말 목표 미달을 분리한다. | Highest |
| FR-RES-019 | 결과와 Dashboard의 기간 라벨은 동일 기준월에서 생성해야 한다. | 편집기·결과·Dashboard 사이에 월이 한 칸씩 어긋나지 않는다. | Highest |
| FR-RES-020 | 시뮬레이션 히스토리는 ACTIVE 계획과 SAVED 계획을 구분하고 카드별 실행 일정·저장 시각·저장 당시 요약·최신 재평가 요약·변화량·최종 재평가 시각을 제공해야 한다. | 최신 Twin과 저장 결과의 Twin 버전이 다르면 오래된 결과임을 표시하며 사용자가 상세 조회·편집·활성화를 선택할 수 있다. | Highest |
| FR-RES-021 | MVP에서는 ACTIVE 계획만 신규 확정 데이터 반영 시 자동 재평가하고 SAVED 계획은 일괄·일일 자동 재평가하지 않아야 한다. | ACTIVE 자동 재평가는 `TWIN_UPDATED`, SAVED 요청 재평가는 `USER_OPENED`·`USER_REQUESTED`로 구분한다. 실행 중 Job은 시작 Twin으로 완료하고, 이전 Twin의 대기 중 자동 재평가는 취소하여 최신 Twin 대기 Job 하나로 수렴한다. ACTIVE 해제 또는 더 최신 결과가 적용된 경우 완료 결과를 이력으로만 보존한다. | Highest |

## 2026-09-17 · RES 공개 저장 식별자 (311)

- FR-RES-006·010: 사용자 결정으로 저장 동작은 계산된 ScenarioVersion(예: 7)을 유지한다. 별도 `snp_` ID를 Simulation 소유 `scenario_saved_snapshot`에 생성하여 그 입력 버전·카드·정책과 정확한 성공 FINAL 결과를 연결한다. `eval_` ID로 대신하지 않는다.
- 저장 당시 시각은 저장 이벤트의 `created_at`/`saved_at`이며 결과 계산 시각과 구분한다. 기존 저장 행의 별도 Snapshot ID가 없으면 null로 표시한다.
- FR-RES-020: 실행 완료 여부의 생산자가 없는 카드에는 완료를 추정하지 않고 null/확인 불가를 표시한다. 월이 지났다는 사실은 실제 실행의 증거가 아니다.
- FR-RES-021: 목록 읽기는 Job을 생성하지 않는다. 명시적 재평가 접수는 원래 저장 결과를 유지하고, 같은 키 재시도는 당시 입력·원본 결과로 복원한다. 자동 재평가 동의는 Notification에서 읽은 사용자 설정이며 실행 보장을 뜻하지 않는다.
