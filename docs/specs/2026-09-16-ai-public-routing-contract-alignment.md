# AI 공개 라우팅 계약 정합성 보완

| 항목 | 내용 |
| --- | --- |
| Jira | `S15P21A308-444` |
| 담당자 | 고대영 |
| Sprint / Story Point | Sprint 4 / 3 |
| 작성일 | 2026-09-16 |
| 선행 Spec | `docs/specs/2026-09-16-ai-public-routing.md` (`S15P21A308-443`, 병합 완료) |
| 관련 요구사항 | `NFR-011` · `FR-AI-013` · `FR-AI-014` · `NFR-034` |
| 계약 | `docs/api-spec/endpoints/ai.md` `[AI-06]` `[AI-11]` `[AI-14]` `[AI-15]` |

## 1. 배경과 목표

`S15P21A308-443`으로 AI 기능 4종을 Gateway에 공개했다. 병합 후 계약 검증에서
일부 계약 오류가 `503`으로 변환되고, 짧은 공개 ID가 내부 서비스까지 전달되며,
OpenAPI의 `JsonNode` 응답이 프런트에서 자유 형식 맵으로 생성되는 문제를 확인했다.

런타임 응답은 하류의 `JsonNode`를 재가공하지 않고 그대로 전달한다. 이 Spec은
기존 wire 계약을 바꾸지 않고 Gateway의 검증·오류 매핑·OpenAPI 표현을 정본에 맞춘다.

## 2. 구현 범위

1. `AI-06`·`AI-11`·`AI-14`·`AI-15` 각 API에 별도 오류 허용 목록을 적용한다.
2. `AI-11`의 `VERSION_CONFLICT`, `QUESTION_OUT_OF_SCOPE`, `AI_CAPABILITY_UNAVAILABLE`,
   `AI_RATE_LIMITED`를 계약된 HTTP 상태와 코드로 전달한다.
3. `AI_RATE_LIMITED`(429)와 `AI_UNAVAILABLE`(503) 공개 응답에 `Retry-After: 5`를 제공한다.
4. `resultId`·`scenarioId`를 공통 `PublicId.parse`로 검증하고, 잘못된 값은 하류 호출 전 `400`으로 끊는다.
5. 런타임 `JsonNode` passthrough는 유지하고 `@Schema(implementation=...)`에만 사용하는
   OpenAPI 전용 계약 모델을 연결한다.
6. 생성된 `frontend/src/shared/api/schema.d.ts`를 갱신하고 Gateway 계약 테스트를 추가한다.

## 3. 오류 계약

| API | 통과하는 하류 코드 |
| --- | --- |
| `AI-06` | `RESULT_NOT_FOUND`(404) · `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW`(409) · `AI_UNAVAILABLE`(503) |
| `AI-11` | `VALIDATION_ERROR`(400) · `RESOURCE_NOT_FOUND`(404) · `VERSION_CONFLICT`(409) · `TWIN_NOT_READY`(409) · `QUESTION_OUT_OF_SCOPE`(422) · `AI_CAPABILITY_UNAVAILABLE`(422) · `AI_RATE_LIMITED`(429) · `AI_UNAVAILABLE`(503) |
| `AI-14` | `RESOURCE_NOT_FOUND`(404) · `TWIN_NOT_READY`(409) · `AI_UNAVAILABLE`(503) |
| `AI-15` | `VALIDATION_ERROR`(400) · `RESOURCE_NOT_FOUND`(404) · `TWIN_NOT_READY`(409) · `AI_RATE_LIMITED`(429) · `AI_UNAVAILABLE`(503) |

허용 목록에 없거나 이름과 HTTP 상태가 다른 하류 오류는 `SERVICE_UNAVAILABLE`로 마스킹한다.

## 4. 경계와 제외 범위

- Gateway는 Financial/Simulation 숫자를 계산·수정하지 않는다.
- Gateway는 하류 응답을 DTO로 옮겨 담거나 필드를 추가·제거하지 않는다.
- `BE-019`·`BE-020`, `OQ-029`의 Financial 생산자 작업은 제외한다.
- `AI-11` 응답의 `basis.asOf/stale`, 외부 Source 상세, warning `message` 추가는 제외한다.
- DB·Kafka·환경변수·서비스 경계는 변경하지 않는다.

## 5. 정합성 판정

- Requirement ID·API·Event 계약의 변경은 없다. 기존 계약 구현을 정렬하는 후속 Spec이다.
- 선행 `S15P21A308-443` Spec은 병합 이력으로 유지하고 이 문서에서 보완 범위를 소유한다.
- 생산자 계약은 Financial/Simulation을 따르며 AI/Gateway가 임의 포맷을 만들지 않는다.

## 6. 검증 기준

1. API별 허용 목록의 `409`·`422`·`429`·`503`이 계약 코드로 전달된다.
2. `429`·`503` 오류 응답에 `Retry-After: 5`가 있다.
3. 허용 목록 밖 하류 오류는 `SERVICE_UNAVAILABLE`로 마스킹된다.
4. 짧거나 접두어가 다른 공개 ID는 `400`이고 하류 호출이 없다.
5. OpenAPI의 네 응답과 `AI-11` 요청이 구체적인 공개 필드 타입을 제공한다.
6. Gateway 집중/전체 테스트, Backend 전체 테스트, Frontend 타입·테스트·빌드가 통과한다.
