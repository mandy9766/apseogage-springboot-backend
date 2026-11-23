# 최종 오프라인 프로토타입 문서·Jira 반영 결과

확인일: 2026-09-08 · 요구사항 v1.5 개정 · API REVIEW 유지

## 기준과 작업 범위

- 최신 참고본: `C:/Users/SSAFY/Downloads/앞서가게 프로토타입 (오프라인).html`
- 참고본 SHA-256: `5c9ad6734de9d10119f80750a5869ce4ef1ac1c8a2e1d795be96396ae5d16449`
- 오프라인 번들에서 템플릿·React 소스를 실행 없이 추출해 기존 LocalFlow-v6와 대조했다. 화면의 데모 숫자와 전역 상태를 서비스 정책으로 채택하지 않았다.
- 원격 Develop 읽기 전용 확인: `b8bb536577abf26611f4ba90affea7d7e80b886c`.
- 기존 `docs/requirements-spec` 작업 디렉터리의 미커밋 v6 변경을 보존하고 추가 수정했다. 로컬 Develop 전환·pull·merge·commit·push는 하지 않았다.
- 원본 HTML, 서비스 코드, ERD, Migration, Event Payload는 변경하지 않았다.

## 반영한 변경

1. 카드 선택 목록의 직접 금액 인라인 편집: 선택 토글과 편집 분리, 만원→정수 원, Enter/유효 blur 확정, Escape/취소, 저장 실패와 버전 충돌, 카드 인스턴스 간 격리.
2. 배치 화면의 예상 월말 잔액 막대·월별 목표선·고정 카드 목록·타임라인 내부 가로 스크롤. 대시보드 순현금흐름과 지표 분리.
3. undo/redo·버전 칩은 현재 편집 세션의 배치 메모로 정의. 영속 초안·최종 Result 저장·ACTIVE 변경과 분리하며 별도 서버 API를 추가하지 않음.
4. 금액·기간·나비효과 변경 시 STALE, 최신 Preview 재계산, 오래된 응답 폐기 및 성공한 최종 Job 결과만 저장.
5. v6의 단일값 입력·FIRST_EXECUTION·두 운영 유형·비용 분모 정책을 유지. 남은 구형 범위 입력 기본 제공·ReservePolicy 명칭·4개 고정 카드 노출 표현 정리.
6. API 등록 수, 문서 링크, 업무 담당자, Jira의 Sub-task 미사용 컨벤션을 정합화.

자세한 제품 기준은 [최종 반영 기준](../PROTOTYPE_FINAL_ALIGNMENT.md), [v6 제품 기준](../PROTOTYPE_V6_ALIGNMENT.md), [v6 API 공통 계약](../api-spec/prototype-v6.md)에 있다.

## 함께 맞춘 문서

- [기획서](../기획서.md), [계산 정책](../FINANCIAL_SIMULATION_POLICY.md)
- [통합 요구사항](../요구사항%20정의서.md), [분할 요구사항](../requirements/README.md), [업무 분담](../API_WORK_ASSIGNMENT.md)
- [카드 API](../api-spec/endpoints/card.md), SCN/SIM/RES 및 API 목록·커버리지
- [현재 개발 기준](../CURRENT_STATE.md), 문서/프로토타입 README, Jira·Git 컨벤션
- 요구사항 XLSX: `outputs/prototype-final-doc-sync-20260908/SSAFY 특화 프로젝트(핀테크)_요구사항 정의서_v1.5_최종프로토타입반영_20260908.xlsx` (프로젝트 작업 폴더 기준)

엑셀은 기존 16개 열과 3개 시트를 유지했다. 업무·요구사항 ID와 SP를 새로 만들거나 삭제하지 않았고 변경 이력을 추가했다.

## 담당자 정리

Jira의 실제 배정은 바꾸지 않고 문서의 미정/구형 담당자를 맞췄다.

| 업무 | 문서에 반영한 담당자 |
| --- | --- |
| FE-009·014·015·020 | 박재명 |
| FE-013 | 박상은 |
| BE-038·043·INF-002 | 최태선 |

구현 업무 100건의 담당자 집계: 박재명 20건/54 SP, 최주연 11건/30 SP, 최태선 29건/84 SP, 김민서 22건/59 SP, 박상은 10건/28 SP, 고대영 8건/22 SP. 이는 요구사항 구현 업무 집계이며 Jira 전체의 회의·회고·기존 독립 검증 Task까지 포함한 숫자가 아니다. API 명세 담당과 구현 담당도 별개다.

## Jira 반영

기존 15개 이슈의 설명·완료 기준을 수정하고, 구형 용어가 있는 3개 제목을 정리했다. 담당자·상태·우선순위·Story Point·스프린트·상위 Epic은 변경하지 않았다. 이슈 생성·삭제·유형 변환도 하지 않았다.

| Jira | 업무 | 주요 변경 |
| --- | --- | --- |
| [S15P21A308-262](https://ssafy.atlassian.net/browse/S15P21A308-262) | BE-024 | 잔액/순현금흐름/운영 목표 분리, 제목 정리 |
| [S15P21A308-275](https://ssafy.atlassian.net/browse/S15P21A308-275) | QA-004 | 금액·비용 분모·회차·STALE·저장 경계 7개 통합 테스트, 구형 Sub-task 브랜치 안내 정리 |
| [S15P21A308-276](https://ssafy.atlassian.net/browse/S15P21A308-276) | BE-028 | DIRECT 단일값·단위·분모·기간·카드별 저장 계약 |
| [S15P21A308-277](https://ssafy.atlassian.net/browse/S15P21A308-277) | BE-029 | 금액 CRUD, 미완성 초안, 버전·실패·복원 |
| [S15P21A308-278](https://ssafy.atlassian.net/browse/S15P21A308-278) | BE-030 | 프리셋·단일값 기본 입력, 추천 수치 자동 확정 금지, 제목 정리 |
| [S15P21A308-279](https://ssafy.atlassian.net/browse/S15P21A308-279) | BE-031 | 비용 %·중복 비용·미입력·회차·오류 검증 |
| [S15P21A308-280](https://ssafy.atlassian.net/browse/S15P21A308-280) | BE-032 | 두 운영 유형·실행 회차·운영 목표 Snapshot, 제목 정리 |
| [S15P21A308-281](https://ssafy.atlassian.net/browse/S15P21A308-281) | BE-033 | 두 유형별 평가·목표 미달/현금 부족·버전 승인 |
| [S15P21A308-287](https://ssafy.atlassian.net/browse/S15P21A308-287) | BE-044 | 월말 잔액 Preview·STALE·최종 저장 경계 |
| [S15P21A308-292](https://ssafy.atlassian.net/browse/S15P21A308-292) | AI-002 | CARD-10 정성 추천과 CARD-09 입력 요약 분리 |
| [S15P21A308-300](https://ssafy.atlassian.net/browse/S15P21A308-300) | FE-010 | 5단계 편집기·그래프·타임라인·배치 메모 |
| [S15P21A308-301](https://ssafy.atlassian.net/browse/S15P21A308-301) | FE-011 | 직접 단일값·나비효과 비용 분모·기간·요약 |
| [S15P21A308-302](https://ssafy.atlassian.net/browse/S15P21A308-302) | FE-012 | 4개 고정 조건 해제, 목록 금액 편집·오류·카드 격리 |
| [S15P21A308-305](https://ssafy.atlassian.net/browse/S15P21A308-305) | FE-021 | 로컬 배치 메모와 초안/Result/ACTIVE 분리 |
| [S15P21A308-306](https://ssafy.atlassian.net/browse/S15P21A308-306) | FE-013 | 5단계·두 유형·기간·그래프, 설명의 담당자 표기 수정 |

로그인된 Jira 화면에서 저장 후 설명을 확인하고, 검색을 새로 조회하여 15건 모두 2026-09-08 갱신 시각과 현재 제목·담당자·상태를 확인했다. 초기 저장 동작이 애매했던 276/277/278은 다시 열어 최종 인수 기준과 편집 종료 상태를 확인했다.

## 검증

- 요구사항 291개: 통합/분할 문서 행 일치, 중복 0.
- 구현 업무 100개·277 SP: 담당자·ID·참조·선행 관계 검사. 미정 FE 담당자 0.
- API 122개/활성 REVIEW 111개/DEPRECATED 11개: 요약·상세 ID/요청·응답·오류·검증 항목 대조.
- Markdown의 JSON 예시·표·링크·앵커 정적 검사. CARD-10으로 이어지는 잘못된 앵커 2곳 수정.
- 비용 분모·회차/FIRST_EXECUTION·운영 목표·SIM/DASH 동일 Snapshot 등 정적 계산 예제 10개 확인.
- XLSX 재열기 후 업무 100행·추적 요구사항 291행의 값 일치, 오류 셀 0. 변경된 업무·요구사항·이력 영역의 렌더 확인.
- `git diff --check` 확인. ERD/Schema 소유권/Event 문서 미변경 확인.

검증 근거와 추출 비교본은 작업 폴더의 `outputs/prototype-final-doc-sync-20260908/`에 보관한다. 이는 문서·예시 정합성 확인이지 서비스 코드·Engine·브라우저 E2E 통과 보고가 아니다.

## 남은 확인과 주의

- 최종 HTML에는 지출 나비효과를 여전히 매출 기준으로 계산하는 데모가 남았다. 기존 사용자 결정에 따라 문서/Jira는 비용 기준으로 유지했다. 원본 HTML 자체는 이번에 수정하지 않았다.
- 배치 메모는 현재 화면 세션에 한정하는 구현 기준이다. 브라우저를 닫아도 모든 메모를 유지하려면 별도 저장 범위 합의가 필요하다.
- 오프라인 HTML 파일이 있다는 사실은 서비스의 오프라인 지원 요구사항이 아니다.
- API 계약은 자동 READY 승격하지 않았다. 기존 코드/DTO/저장 구조와 소비자 검토 후 담당자가 승인한다.
- 기존 v6 작업과 이번 추가 변경 모두 커밋·푸시하지 않은 로컬 변경이다.
