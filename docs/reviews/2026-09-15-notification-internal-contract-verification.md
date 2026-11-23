# S15P21A308-411 / BE-045 — 알림 계약 문서 검증

- 일시: 2026-09-15 KST
- 브랜치: `docs/be-notification-internal-contract-S15P21A308-411`
- 최초 작성 기준: Develop `f1162d5`, BE-010 `cbb92cc` 포함. 최신 발행 기준과 결과는 아래 기록을 따른다.
- 요구사항: FR-ALERT-001~011, BR-005·006·016·019·033·048, NFR-009·010·011·019·020·024
- 대상: [내부 계약](../api-spec/internal/notification.md), [ALT](../api-spec/endpoints/alt.md),
  [검토 Spec](../specs/2026-09-15-notification-internal-contract.md), 공통/레지스트리/요구사항 정의서/OQ/현재 상태.

## 2026-09-15 15:13 KST · 승인 계약 단독 발행 검증

사용자가 411을 먼저 커밋·푸시하도록 요청했다. 최신 fetch의 Develop `ed61a16`를 기준으로
13개 계약·요구사항·검증 문서만 분리했다. 문서 브랜치에는 독자 커밋이 없음을 확인했고,
별도 Git 인덱스로 발행 내용을 구성하여 290/418 작업 폴더·HEAD·기존 인덱스·미커밋 파일을 보존한다.
현재 개발 작업 폴더에 있는 BE-045 코드·V2 migration·신규 테이블 DDL·프론트·OpenAPI 생성물·구현 검증 문서는 발행하지 않는다.
고정 아키텍처와 기존 migration·스키마 소유권 정의를 보존한다. ERD는 OQ-050 판정 값 주석 3개만 정정한다.

이번 문서 검증: JSON 예시 25개, 공개/내부 method/path 매핑 6개, 상대 파일 링크 241개 검사를 통과했다.
기존 OQ 설명용 괄호 1건은 링크가 아닌 원문 표현으로 보존했다. 최초 검증 스크립트가 이를 링크로 오인해 중단된 뒤,
기준 파일과 동일한 설명임을 확인하고 문서 본문은 건드리지 않은 채 검사 대상을 바로잡았다. ALT-01~06 READY/ALT-07 REVIEW,
ERD의 주석 외 DDL 동일, 발행 범위 13개 docs 경로 및 공백 검사를 확인했다.
418의 20개 및 290의 61개 미커밋 파일 해시·HEAD·브랜치·인덱스·status가 모두 유지됐고 ai.zip도 포함해 보존했다.
실제 Jira 411의 계약 작성 Task·담당 jaemyungp47·In Progress를 다시 확인했다.

이 단계에서는 애플리케이션 코드가 바뀌지 않으므로 backend/frontend 테스트·타입 검사·빌드·Docker·HTTP를 재실행하지 않았다.
BE-045에서 앞서 실행한 테스트·통합 검증을 이 문서 전용 커밋의 검증 결과로 재사용하지 않는다.
계약 사용자 승인은 완료됐고, 팀 리뷰·MR 병합·Pipeline은 별도다. MR 생성·병합이나 Jira Done 변경은 하지 않는다.

## 2026-09-15 13:14 KST 승인 후속

사용자가 Spec A/B/C를 승인했다. OQ-050·051 계약 결정을 해소하고 내부·공개 ALT-01~06을 READY로 정리했다.
기존 전역 설정은 자동 적용하지 않고 사업장별 명시적 동의부터 사용한다. 현재 Gateway 권한 모델을 유지하며
향후 멤버십 철회/재가입의 수신 자격 동기화는 별도다. 411은 문서 MR 리뷰·병합 전이므로 In Progress 유지 대상이다.
변경은 290 브랜치(기준 `66d14ab`)에서 보존해 구현과 함께 진행한다.
13:18 KST 기존 Jira 411 진행 댓글에 승인·MR 대기 조건을 추가하고 저장된 내용을 확인했다. 상태는 In Progress 그대로이며 다른 필드는 변경하지 않았다.
아래 검사 건수와 보호 문서 비교는 **12:53 초안 검증 당시 기록**이다. 이후 ERD/Event 승인 보완 및 BE-045 구현 검증은 별도 기록한다.

## 초안 시점 직접 실행·대조한 것

| 항목 | 결과 |
|---|---|
| Git 상태·diff | 작성 전 clean, 문서 전용 변경. `git diff --check` 통과 |
| 예시 JSON 구문 | Python `json.loads`로 ALT 및 내부 계약의 fenced JSON **25개** 파싱 성공 |
| 공개/내부 매핑 | NOTI-I01=ALT-01/02, I02=ALT-03/04, I03=ALT-05/06의 method/path **6개** 대조 |
| Alert 예시 필드 | 목록 2개+상세 1개에 alertId/type/severity/title/body/causeEventIds/dedupKey/read/createdAt 확인 |
| 쿨다운 예시 | ALT 설정 응답 두 예시의 cooldownMinutes=1440 확인 |
| 주요 파일 링크 | 내부 계약/Spec의 상대 경로 **13개**가 실제 파일로 연결됨. Markdown 렌더러의 anchor 이동은 별도 미검증 |
| 보호 문서/기존 migration | 고정 아키텍처·ERD·소유권·Event·Notification V1 **5개**를 HEAD와 줄바꿈 정규화 비교하여 동일 확인 |
| 기존 root 작업 | 418 HEAD/status 동일, 보존 스냅샷의 **20개** 파일 SHA256 동일 |
| 무관한 ai.zip | SHA256 `b623da78ebd70ff70b0d07a94c93ebc342244ccccf8ec5061270866b51cc287d` 유지 |

검사는 Git diff/미추적 경로를 수집해 변경이 docs/*.md에만 있는지 확인하고,
JSON 파싱·매핑 튜플·Alert 필수 필드·상대 경로·HEAD 파일 동일성을 각각 assertion으로 대조했다.
Git의 LF→CRLF 안내는 있었지만 공백 오류는 없었다. root Git 첫 조회는 safe.directory 신뢰 검사로 거절됐고,
확인한 root 경로에 한한 `git -c safe.directory=...`로 다시 읽어 성공했다. 전역 Git 설정은 변경하지 않았다.

## 문서 내용 검토

- 고정 아키텍처를 수정하지 않고 Notification의 이벤트 소비/자기 DB/Redis/내부 REST 경계를 유지했다.
- 공개 ALT의 잘못 연결된 번호 범위를 내부 6개 호출로 바로잡고 ALT-07을 Push Stretch로 구분했다.
- 읽음 PATCH 반복과 read-all cutoff/신규 알림 경합의 한계를 구분했다. 전체 응답 동일성을 보장한다고 쓰지 않았다.
- 실패는 공개 503 및 알림 영역의 오류/재시도로 표현한다. 빈 목록이나 성공을 조작하지 않는다.
- FR-ALERT-005·010의 24시간 및 다섯 운영값을 대조했다. 기존 -25% CRITICAL 예시는 확정 기본값으로 간주하지 않는다.
- OQ-048의 Simulation Job 계속 실행/Notification 동의 억제 결정을 유지했다. OQ-050은 OPEN 상태다.
- 사용자 범위 및 source/DTO/저장 불일치는 OQ-051·Spec A/C에 권장안과 대안을 기록했다.
- 기존 UI는 LF_DATA를 쓰는 AlertPanel/AlertCenter/AnomalyDetail을 확인했다. UI 또는 실제 API를 수정하지 않았다.

## Jira 기록

실제 S15P21A308-411은 notification.md 계약 작성 Task이며 담당 jaemyungp47, 2 SP, Sprint 4를 확인했다.
문서 초안/미해결 검토 근거로 **To Do → In Progress**로 전환하고 저장된 상태 및 진행 댓글을 UI에서 확인했다.
댓글에 기존 ALT 번호 매핑 정정·초안 경로·직접 검사·OQ-050/051 대기·실제 연동 미완료를 기록했다.
개발 이슈 290·담당자·SP·Sprint·Epic·우선순위는 변경하지 않았다.

## 초안 당시 남은 검토와 실행하지 않은 것 (과거 기록)

OQ-050·051 및 [Spec A/B/C](../specs/2026-09-15-notification-internal-contract.md) 승인,
멤버십 변경/기존 설정 이전 정책, 소비자/소유자 계약 검토가 남았다. **411 전체 완료/READY/BE-045 구현 완료가 아니다.**
승인 후 공개 ALT 및 신규 migration·내부 DTO·Gateway·프론트를 함께 구현하고 실제 호출로 검증해야 한다.

이번 변경은 문서이므로 backend/frontend 테스트·타입 검사·린트·빌드·Docker·HTTP·Kafka 통합 검증을 실행하지 않았다.
BE-010 등의 과거 실행 건수를 이번 결과로 재사용하지 않는다. 커밋·푸시·MR 생성·병합은 수행하지 않았다.
