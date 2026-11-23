# FR-REC — POS·정산·입금 대사

> ID 접두사: `FR-REC` · 요구사항 수: 8 · 기준 버전: v1.5

이 문서는 POS·정산·입금 대사 영역의 기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 4건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [BE-015](../요구사항%20정의서.md#work-be-015) | POS 매출·정산 예정·실제 입금 분리 규칙 구현 | 김민서 | Highest | FR-REC-001, FR-REC-002, FR-REC-003, FR-REC-004, FR-REC-005, FR-REC-006, FR-REC-007, FR-REC-008 |
| [BE-016](../요구사항%20정의서.md#work-be-016) | 정산 예정·계좌 입금 자동 매칭 구현 | 김민서 | High | FR-REC-001, FR-REC-002, FR-REC-003, FR-REC-004, FR-REC-005, FR-REC-006, FR-REC-007, FR-REC-008 |
| [BE-017](../요구사항%20정의서.md#work-be-017) | 정산 차이·시차 조회 및 수동 대사 보정 API 구현 | 김민서 | Medium | FR-REC-001, FR-REC-002, FR-REC-003, FR-REC-004, FR-REC-005, FR-REC-006, FR-REC-007, FR-REC-008 |
| [FE-007](../요구사항%20정의서.md#work-fe-007) | 매출·정산·입금 대사 현황 화면 구현 | 김민서 | Medium | FR-REC-001, FR-REC-002, FR-REC-003, FR-REC-004, FR-REC-005, FR-REC-006, FR-REC-007, FR-REC-008 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 요구사항 | 인수 조건 | 우선순위 |
| --- | --- | --- | --- |
| FR-REC-001 | POS 매출·정산 예정·실제 입금을 서로 다른 이벤트로 저장해야 한다. | POS 매출이 현금 유입으로 중복 합산되지 않는다. | Highest |
| FR-REC-002 | 매출에서 수수료·공제를 제외한 정산 예정액을 표시해야 한다. | 원본 정산 자료와 계산 결과가 일치한다. | Highest |
| FR-REC-003 | 정산 예정 건과 실제 입금 후보를 금액·날짜·입금처로 연결해야 한다. | 대표 자료의 대응 건이 연결된다. | Highest |
| FR-REC-004 | 매출액·정산액·정산 차이·정산 시차를 표시해야 한다. | 네 값을 한 흐름에서 확인한다. | Highest |
| FR-REC-005 | 매칭되지 않은 정산·입금은 미대사로 표시해야 한다. | 자동으로 일치 처리하지 않는다. | Highest |
| FR-REC-006 | 실제 입금이 확인되면 계좌 거래를 잔액 계산 기준으로 사용해야 한다. | 예정 정산과 실제 입금이 동시에 합산되지 않는다. | Highest |
| FR-REC-007 | POS 발생 시점과 계좌 입금 시점의 2~3일 차이를 허용해야 한다. | 허용 범위 내 후보를 연결하되 원본 시점은 보존한다. | Highest |
| FR-REC-008 | 사용자는 오매칭을 해제하거나 수동 연결할 수 있어야 한다. | 수정 후 새 Twin 버전으로 재계산할 수 있다. | Medium |
