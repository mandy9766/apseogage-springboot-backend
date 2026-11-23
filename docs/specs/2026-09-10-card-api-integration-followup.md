# 카드 저장의 실제 프론트 연동 후속

관련: S15P21A308-276 / BE-028, 277 / BE-029, 285 / BE-038 · FR-SCN-007·020, BR-034.
인증 선행: S15P21A308-333 / BE-002-3, 410 / AUTH-I01, 418 / INF-008·NFR-011·024.

## 요청과 확인 결과

사용자는 API를 만들 때 대응 프론트가 있으면 같은 작업에서 실제 연결까지 수행하도록 요청했다.
276의 저장 Migration도 카드 API·기존 화면까지 이어서 연결하는 것이 목표다.

2026-09-10 fetch한 Develop `78d2db2`와 현재 원격 브랜치들을 확인했다. 작업 HEAD는
`e3ef1e7`이며 이력 병합이나 브랜치 이동은 하지 않았다.

- 최신 Develop의 Simulation `card/`, `scenario/`는 README와 빈 레이어 폴더뿐이다.
  276의 로컬 V7은 저장 구조이며 CARD-02~04·SCN-02~03 API가 아니다.
- Auth `business/`, Gateway `ownership/`도 구현이 없고 AUTH-I01의 경로·응답·캐시 계약은 미작성이다.
- Jira 333은 최주연 담당 To Do, 410은 미배정 To Do다. 이슈 설명·댓글에서 별도 합의 근거를 찾지 못했다.
  277·285는 `jaemyungp47` 담당 To Do이며 설명 안의 과거 담당자 문자열과 구분한다.
- 원격 302/FE-012 브랜치에는 카드 라이브러리 모델·금액 편집 작업이 있다.
  해당 README는 HTTP DTO와 FE 모델을 구분하며 CARD-10 분류 필드를 미승인 제안으로 명시한다.
  이를 다시 구현하거나 미승인 분류를 실제 요청에 넣지 않는다.
- CARD·SCN 공개 계약은 REVIEW다. `docs/api-spec/AGENT_RULES.md`의 신규 API 기준은
  READY이므로 미작성 계약·권한을 추정해 공개 경로를 만들지 않는다.
- GitLab MR 웹 조회는 로그인 화면으로 돌아와 확인하지 못했다. 확인 범위는 Git 원격 브랜치·코드와
  접근 가능한 Jira 이슈다. 팀원의 미푸시 로컬 작업까지 없다고 단정하지 않는다.

## 지금 독립적으로 보완하는 공통 통신

기존 `frontend/src/shared/api/client.ts`에는 `Headers` 객체를 spread하면 인증·If-Match 등이
누락되고, 204에도 JSON 파싱을 하며, 성공 응답의 ETag/Location을 버리는 문제가 있다.
공통 규약 §2·3·8의 기존 전송 계약을 따라 다음만 보완한다.

1. `HeadersInit`을 `Headers`로 복사해 Authorization·If-Match·Idempotency-Key를 보존한다.
2. 204는 본문 없이 성공 처리하고, 일반 JSON 성공과 구분한다.
3. `apiFetchResponse<T>`로 data/status/headers를 함께 제공한다. 기존 `apiFetch<T>`는 본문 반환을 유지한다.
4. 공통 오류의 code/message/requestId/details를 유지하고 HTML/잘못된 오류 응답에는 안전한 기본 오류와
   X-Request-Id를 사용한다. 네트워크 실패·취소는 성공으로 바꾸거나 쓰기를 자동 재시도하지 않는다.
5. URL은 기존 상대 `/api/v1`과 Gateway 프록시를 사용한다. 인증 세션·사업장 값을 생성하거나
   비활성 샘플을 실제 저장 상태로 전환하지 않는다.

TDD로 헤더 전달·204·ETag·409/422·HTML 오류·취소를 검증하고 FE 타입 검사·린트·빌드를 실행한다.
이 검증은 실제 카드 API 통신 완료가 아니다. 화면·고정 아키텍처·기존 Migration은 바꾸지 않는다.

## 실제 연결의 남은 완료 기준

- 333/410: 검증된 사용자에서 접근 가능한 사업장·매장과 내부 식별자를 구하는 계약·실제 Auth 구현.
- 276/277/285: 도메인 저장 adapter, 빈 DRAFT 생성·상세 복원, 카드 추가·수정·삭제,
  멱등성·ETag·INCOMPLETE 검증을 확정 계약으로 구현.
- 418: 인증·사업장 권한을 통과하는 공개 Gateway 경로에 위 API 연결.
- 기존 선택/편집 화면에 실제 응답을 주입해 1.5만원→15000원 저장·새 조회 복원,
  독립 효과 enabled/분모/기간 보존, 409/422/실패 시 편집값 보존을 실제 로컬/테스트 API로 확인.

별도 공개 계약 합의나 구현 브랜치는 이번 확인에서 발견하지 못했다. 공유 DB 적용·Git 발행·Jira 변경은 하지 않는다.

## 이번 직접 검증

- 새 공통 전송 테스트 12개에서 수정 전 7개 실패를 확인했다. 수정 후 12개 모두 통과했다.
- 전체 FE **29개 파일·360개 테스트**, `tsc -b`, Oxlint, Vite 빌드와 diff 검사를 통과했다.
  기존 500 kB 초과 청크 경고는 유지된다.
- 테스트는 Fetch 경계에 응답을 주입한 전송 검증이다. 실제 CARD/SCN/Gateway HTTP·브라우저 저장
  검증은 실행하지 못했으며 UI/도메인 API 구현 완료로 계산하지 않는다.
- 앞선 BE-028의 Backend 486개 테스트·JAR 기록은 이전 저장 기반 검증이다. 이번 전송 변경에서는
  Backend를 변경하거나 그 검증을 재실행하지 않았다.
- 기존 lockfile이 같은 원본 폴더의 node_modules를 로컬 Junction으로 재사용했다.
  의존성/lockfile 변경, 신규 패키지 설치, 커밋·푸시는 없다.

조회 근거: [333 / BE-002-3](https://ssafy.atlassian.net/browse/S15P21A308-333),
[410 / AUTH-I01](https://ssafy.atlassian.net/browse/S15P21A308-410),
[277 / BE-029](https://ssafy.atlassian.net/browse/S15P21A308-277),
[285 / BE-038](https://ssafy.atlassian.net/browse/S15P21A308-285).
향후 API 구현의 기존 프론트 연결까지 포함하는 지시는 공유 하네스와 기존 로컬 AGENTS에도 기록했다.

## 커밋·푸시 승인 — 2026-09-10

위 구현·확인 이후 사용자가 현재 276 저장 구조와 공통 통신 보완의 커밋·푸시를 별도로 승인했다.
원래 폴더의 418 작업, 무관한 ai.zip, 로컬 하네스는 발행 대상에 포함하지 않는다.
MR 생성·병합·Jira Done 변경과 공유 DB 적용은 포함하지 않는다.
커밋 준비에서 새로 fetch한 Develop은 `78d2db2`이며 작업 기준 `e3ef1e7` 이후 6개 커밋이 있다.
로컬 merge/rebase를 하지 않고 현재 작업 브랜치로 발행한다. 실제 SHA와 원격 검증은 Git 이력과
저장소 밖 MR 인계 파일을 따른다. 전체 인수조건이 남아 있으므로 Draft MR 제목을 사용한다.

이번 발행 준비에서 Simulation `test`·`bootJar`를 `--rerun-tasks`로 다시 실행해
**107개 suite·486개 테스트(실패/오류/건너뜀 0개), JAR 빌드 성공**을 확인했다.
FE도 전체 **29개 파일·360개 테스트**, 타입 검사(`--force`)·린트·Vite 빌드를 다시 통과했다.
앞선 구현 기록과 별도의 실행 결과다. 실제 HTTP·브라우저 통합은 이번에도 실행하지 않았으며
기존 청크 크기와 Java deprecated API 경고는 유지된다.
