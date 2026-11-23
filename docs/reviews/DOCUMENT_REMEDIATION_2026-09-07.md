# 문서 검증 지적 수정 결과

수정일: 2026-09-07. 브랜치: `docs/requirements-spec`. 사용자의 “수정할거 있으면 수정해줘” 요청에 따라 [최초 감사](DOCUMENT_VALIDATION_2026-09-07.md)의 충돌·누락을 수정했다. API와 ERD는 **REVIEW 검토본**이며 담당자 승인·Backend 구현 완료를 의미하지 않는다.

## 변경 결과

| 지적 | 반영한 수정 | 현재 상태 |
| --- | --- | --- |
| DOC-01 | FR-RES-018·FR-TWIN-014에서 월별 합계와 월중 위험 KPI 검증을 분리하고 통합 문서·SIM-02를 동기화 | 수정 |
| DOC-02 | BIZ-01의 사용자당 사업장 하나 제한 제거, 복수 사업장 목록 BIZ-04 추가 | REVIEW 계약 보완 |
| DOC-03 | SIM-02 예시를 기준월부터 시작하도록 맞추고 12개월 중 일부 생략임을 명시 | 수정 |
| DOC-04 | OPT-02·03의 startAt 변경안을 executionMonths 월 집합으로 교체. 효과 변경에는 effectId 사용 | REVIEW 계약 보완 |
| DOC-05 | [카드 효과 공통 계약](../api-spec/card-effect.md)에 반복·분할·상대 시작·기간·금액/비율 검증을 정의하고 CARD·OPT에서 참조 | REVIEW 계약 보완 |
| DOC-06 | 저장 전 직접 입력 효과의 AI 종합 영향 요약 CARD-09 추가. AI 장애 시 UNAVAILABLE 응답으로 편집 유지 | REVIEW 계약 보완 |
| DOC-07 | 공통 Job·JOB-01/02에 AI_CFO 유형·결과 참조·소유 서비스를 연결 | REVIEW 계약 보완 |
| DOC-08 | Event Contract 5절을 소유 서비스의 영속 접수·Job/Outbox 원자 저장·요청 해시 기준으로 수정. Redis는 캐시로 한정 | 계약 수정, Backend 적용 남음 |
| DOC-09 | RES-04의 ALREADY_LATEST 충돌 제거. 신규 202/재사용 200, 요청 해시 충돌 409, 실패 Job 재시도를 구분 | REVIEW 계약 보완 |
| DOC-10 | FE-015 선행 업무에 BE-038·039·043·042 및 FE-014 반영 | 그래프·분담표 검증 |
| DOC-11 | 루트 README의 호스트 실행에 local 프로필 override 명시 | 문서 수정, 앱 실행 미검증 |
| DOC-12 | 구형 공통규약 절 번호를 현재 heading 링크로 교체 | 링크 검사 |
| DOC-13 | AI-09의 완료·진행·실패·권한·후보 제한 검증 항목 추가 | 검증 계약 보완 |
| DOC-14 | 통합 범위에 High 절을 추가하고 내 가게 Q&A와 외부 데이터 Medium을 정본대로 구분. RES-05 정책 Enum STABLE로 통일 | 수정 |
| 후속 보완 | CARD-06은 저장하지 않는 후보 PREVIEW, CARD-07은 사용자 승인 후 정책·실행 월 원자 반영 | REVIEW 계약 보완 |
| 후속 보완 | 재평가 식별 기준에 scenarioVersion을 추가해 편집 전 결과의 잘못된 재사용 방지 | 정본·API·ERD 동기화 |

구현 업무 수·SP는 유지했다. 새 BIZ-04의 API 책임자는 같은 BIZ 영역의 최주연, CARD-09는 같은 CARD 영역의 박상은으로 기록했다. 이는 기존 영역 책임을 확장한 검토 초안이며 신규 실명 FE 배정은 수행하지 않았다.

## 현재 수량과 검사

| 검사 | 결과 |
| --- | --- |
| 요구사항 정본 ↔ 통합 | 291건, 행 전체 불일치 0 |
| 구현 업무 | 100건, 277 SP, 선행 관계 222개 |
| 업무 그래프·분담 | 미존재 선행 작업·순환·담당 불일치·누락·중복 0 |
| API 목록 ↔ 상세 | 121건, 활성 REVIEW 110건, DEPRECATED 11건, READY 0건 |
| 활성 API | 요청·응답·오류·검증 절 존재, ID·Method/Path 중복 0 |
| Markdown·JSON | 76개 Markdown, JSON 283개 검사. 링크·표 열·코드 블록·JSON 오류 0; 최신 집계는 evidence 참조 |
| SQL | [ERD 수정 결과](ERD_REMEDIATION_2026-09-07.md)의 실행·제약 검증 참조 |

검증 JSON은 실행할 때마다 최신 상태를 기록한다. [contracts-results](evidence/contracts-results.json), [work-items-results](evidence/work-items-results.json), [structural-results](evidence/structural-results.json)은 문서의 정적 정합성 근거이며 실제 API 응답·외부 연동·성능 통과를 뜻하지 않는다. 최초 감사의 119/108 API와 선행 관계 219개는 수정 전 수치다. 추가 API 2개와 FE-015의 순증 선행 관계 3개로 현재 수치가 바뀌었다.

월중 위험 반례는 월 시작 100만원에서 출금 150만원 후 입금 200만원인 경로와 그 반대 순서를 비교한다. 월말 150만원과 월 합계는 같지만 최저 잔액은 -50만원/100만원이다. 월별 합계만으로 위험 KPI를 대체하지 않는 검증 기준을 유지했다.

## 다시 실행하기

저장소 worktree 루트에서 실행한다.

```powershell
node docs/reviews/tools/validate-docs.cjs
node docs/reviews/tools/validate-contracts.cjs
node docs/reviews/tools/validate-work-items.cjs
node docs/reviews/tools/validate-erd.cjs
git diff --check
```

validate-erd는 두 보존 원문을 비교한다. 현재 PostgreSQL DDL 검사는 별도의 validate-postgres 도구를 사용한다. 생성기와 실행 방법은 [ERD 수정 결과](ERD_REMEDIATION_2026-09-07.md)에 있다.

## 남은 팀 작업

- 활성 API 110건의 FE·BE·AI·데이터 담당 계약 승인. BIZ-04·CARD-09, 배치 승인, 효과 JSON, 재평가·영속 접수 설계를 함께 검토한다.
- FE-009·013·014·015·020의 실명 담당 확정.
- Backend의 영속 Job 접수·권한 검사·Consumer·조회·재시도 및 운영 Migration 적용. 기존 Redis 선점 후 202 구현은 새 계약을 아직 충족하지 않는다.
- 목표 PostgreSQL 17.11에서 DDL·Migration·동시 요청/Redis 유실/Replay 통합 검증.
- Toss POS·금융·외부 상권의 실제 접근 범위 확인.

커밋·푸시·병합·Backend·운영 Migration 수정과 실제 DB 적용은 수행하지 않았다. 기존 Develop checkout의 작업 파일은 변경하지 않았다. 상위 privateDocs의 과거 118/107 요약은 이 worktree의 현재 정본 수량으로 해석하지 않는다.
