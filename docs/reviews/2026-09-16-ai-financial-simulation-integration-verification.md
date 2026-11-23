# Sprint 4 고대영 AI 연계 검증 및 핸드오프

- 검증일: 2026-09-16 KST
- 기준: `origin/Develop` `e159b2e2` + `S15P21A308-444` 계약 정합성 보완
- 대상: 고대영 AI 기능, 김민서 Financial/POS/Twin, 최태선 Simulation 결과의 연결
- 원칙: 숫자는 Financial/Simulation이 확정하고 AI는 설명만 한다.

## 1. 현재 판정

| 구간 | 판정 | 현재 상태 |
|---|---|---|
| AI 안전 경계 | 통과 | Safe Context, Tool allowlist, 숫자·날짜 교차검증, `DISCARDED`/`UNAVAILABLE` fallback이 구현됨 |
| POS/계좌 → 정규화 | 통과 | 원천 데이터를 `cash_flow_event` 등 Financial 소유 데이터로 정규화함 |
| 정규화 → Twin 버전 | 조건부 통과 | `TwinVersionWriter`와 저장소는 구현됐지만 자동 생성 trigger와 `FINANCIAL_TWIN_UPDATED` 발행은 BE-019 대기 |
| Twin → 진단 요약(AI-15) | 조건부 통과 | Twin이 있으면 요약·검증이 동작함. POS 매출축/현금축 필터는 OQ-029가 남음 |
| Twin → Simulation | 부분 통과 | FIN-I01 provider/client와 `monthToDate`는 연결됨. 12개월 `monthlyBaseline`은 BE-020 대기라 production 실행은 fail-closed |
| Simulation 결과 → 설명(AI-06) | 통과 | 저장된 결과·원인·가정·개선 후보를 읽어 `when/howMuch/why/whatIf`를 설명하고 재검증함 |
| AI-005 Trade-off | 통과 | 탐색 완료 시 저장한 `tradeOff/actions`를 OPT-02와 SIM-02가 같은 값으로 사용함 |
| Gateway 공개 API | 통과 | AI-06/11/14는 Simulation, AI-15는 Financial로 공개 라우팅되며 이번 검증에서 오류·OpenAPI 계약을 보완함 |

결론은 **AI 소비자 경계는 정상이고, 실제 전체 E2E의 남은 병목은 Financial 생산 단계 두 곳**이다.
Twin을 자동으로 만드는 BE-019와 12개월 전망을 만드는 BE-020이 완료돼야 POS/계좌 데이터에서
Simulation까지 사람의 내부 호출 없이 이어진다.

## 2. 질문별 답변

### 2.1 POS+금융 데이터에서 Twin이 만들어지고 진단 요약으로 이어지는가

수동/internal 경로 기준으로는 이어지지만, **운영 자동 흐름은 아직 완결되지 않았다.**

1. POS/계좌 데이터는 Financial에서 정규화된다.
2. `TwinVersionWriter`가 `financial_twin`, `financial_twin_version`, cash-flow/pattern snapshot을 만든다.
3. FIN-I01 controller/reader가 고정 버전 Snapshot을 제공한다.
4. AI-15는 최신 확정 Twin 집계값만 Safe Context로 만들고, AI 문장을 원래 수치와 재대조한다.
5. 다만 현재 Twin writer를 부르는 production trigger와 갱신 이벤트 발행은 없다. 내부 POST로 만든
   Twin이 있거나 fixture가 있을 때만 다음 단계가 열린다.

또한 POS 매출은 매출 발생 정보이지 계좌 현금 유입이 아니므로 `affectsCashBalance=false`가 맞다.
현재 일부 진단 집계는 현금축 필터를 매출축에도 적용해 POS 매출이 빠질 수 있다(`OQ-029`).
이 규칙은 김민서 Financial이 소유하므로, 고대영 진단 요약이 POS를 현금으로 임의 보정하면 안 된다.

### 2.2 최태선 Simulation과 고대영 결과 요약이 이어지는가

**저장된 SimulationResult 이후는 연결된다.**

- Engine이 확정한 위험 시점·부족액·최저 잔액·원인 기여도·가정·개선 후보를 저장한다.
- 고대영의 `ResultExplanationReader`는 그 저장값만 읽어 Safe Context를 만든다.
- AI가 `when/howMuch/why/whatIf` 문장을 쓰더라도 Backend가 숫자와 날짜를 다시 대조한다.
- 불일치하면 문장을 폐기하고 Engine 수치만 남긴다.

상류의 production 실행은 아직 제한된다. FIN-I01은 구현됐지만 12개월 `monthlyBaseline`을 내지
않으며, Simulation client는 누락값을 0원으로 꾸미지 않고 `coverageThrough` 검증에서 거부한다.
이는 안전한 동작이지만 BE-020 완료 전에는 POS/계좌 → 12개월 Simulation E2E가 성립하지 않는다.

### 2.3 입출력 포맷 우선순위

의존하는 소비자가 생산자 계약을 따른다.

| 생산자 | 소비자 | 따라야 할 정본 |
|---|---|---|
| Financial | AI-15 | 확정 Twin 의미와 FIN-I02/03/04. POS/현금축 규칙은 Financial이 결정 |
| Financial | Simulation | FIN-I01의 고정 `twinVersion` Snapshot. Simulation의 Financial DB 직접 조회 금지 |
| Simulation Engine | AI-06 | 저장된 `simulation_result`, 원인·가정·개선 후보. AI의 재계산·추정 금지 |

권장 순서는 `BE-019 자동 Twin 생성/이벤트 → OQ-029 현금·매출축 분리 → BE-020 12개월
baseline → 생산자 fixture를 소비자 parser에 넣는 contract test`다.

### 2.4 두 요약은 쉽게 말해 어떻게 동작하는가

**내 가게 진단 요약**

```text
POS/계좌 원본
  → Financial이 거래를 표준화
  → Financial Twin 버전과 확정 집계 생성
  → AI에는 집계 숫자·기간·출처만 전달
  → AI가 읽기 쉬운 문장 작성
  → Backend가 문장 속 모든 숫자·기간을 Twin 값과 재대조
  → 일치하면 문장+수치, 불일치하면 문장 폐기+수치만 반환
```

**시뮬레이션 결과 요약**

```text
확정 Financial Twin Snapshot
  → Simulation Engine이 카드·가정·제약을 적용해 금액과 날짜 계산
  → 결과·원인·가정·개선 후보 저장
  → AI에는 저장된 확정 결과만 전달
  → AI가 언제/얼마나/왜/무엇을 바꾸면 되는지 설명
  → Backend가 Engine 결과와 재대조
  → 불일치하면 설명 폐기+Engine 수치만 반환
```

두 기능 모두 AI가 계좌 원문을 읽거나 금융 숫자를 계산하지 않는다.

## 3. 이번 444 보완 사항

- API별 오류 허용 목록을 분리했다.
- AI-11의 `VERSION_CONFLICT`, `QUESTION_OUT_OF_SCOPE`, `AI_CAPABILITY_UNAVAILABLE`,
  `AI_RATE_LIMITED`가 503으로 변환되던 문제를 고쳤다.
- `AI_RATE_LIMITED`(429)와 `AI_UNAVAILABLE`(503)에 `Retry-After: 5`를 제공한다.
- 공개 ID를 공통 `PublicId.parse`로 검증해 짧은 `res_`/`scn_` 값을 내부 호출 전에 차단한다.
- 런타임 `JsonNode` passthrough는 유지하면서 OpenAPI 전용 Schema를 연결했다. 생성된 프런트 타입은
  더 이상 `{ [key: string]: unknown }`이 아니다.

## 4. 남은 작업과 소유권

1. **김민서/Financial — BE-019:** 정규화·분류 정정 후 Twin 자동 생성, outbox 기반
   `FINANCIAL_TWIN_UPDATED` 발행.
2. **김민서/Financial — OQ-029:** 현금축과 매출축 집계 조건 분리. POS를 현금 유입으로 바꾸지 않는다.
3. **김민서/Financial — BE-020:** 고정 Twin 버전에 포함되는 12개월 `monthlyBaseline` 생성.
4. **최태선/Simulation:** BE-020 계약을 그대로 소비하는 FIN-I01 contract test와 실제 Job E2E.
5. **고대영/AI:** 위 생산자 계약이 확정된 뒤 adapter만 맞춘다. 임시 계산·0원 fallback을 넣지 않는다.
6. **프런트:** 갱신된 `schema.d.ts`로 AI-06/11/14/15를 연결하고 429/503 재시도를 구분한다.
7. **고대영/AI 별도 Jira:** AI-11 문서 계약에는 `basis.asOf/stale`, 외부 Source의
   `provider/dataset/region/period/updatedAt/retrievedAt/freshness/navigation`, warning의 `message`가
   있지만 현재 `ChatAnswerResponse`에는 없다. 443은 실제 wire DTO를 OpenAPI에 정확히 노출하는
   범위로 두고, 생산자 응답 확장은 별도 브랜치에서 API 명세와 함께 맞춘다.

## 5. 검증 결과

| 검증 | 결과 |
|---|---|
| Gateway AI 집중 테스트 + OpenAPI 계약 테스트 | 통과 |
| `:gateway-api:test` | 통과 |
| `test --rerun-tasks` | **BUILD SUCCESSFUL**, 24 tasks 실제 실행, 7분 22초 |
| Financial/Simulation AI 복제 parity | 46개 파일 일치 |
| Frontend `typecheck` | 통과 |
| Frontend `vitest` | **56 files, 637 tests 통과** |
| Frontend production build | 통과. 기존 500kB 초과 chunk 경고만 존재 |

실제 외부 LLM key를 사용하는 live 호출과 운영 인프라를 통한 완전한 배포 E2E는 수행하지 않았다.
코드 레벨·Spring 컨텍스트·DB/Kafka 통합 테스트는 모두 통과했다.

## 6. Git/Jira 핸드오프

- 작업 Jira: `S15P21A308-444`
- 작업 브랜치: `fix/be-ai-public-contract-alignment-S15P21A308-444`
- 커밋: `[S15P21A308-444] fix: AI 공개 라우팅 계약 정합성 보완`
- MR: `[S15P21A308-444][BE] fix: AI 공개 라우팅 계약 정합성 보완`, target `Develop`
- 병합된 `S15P21A308-443` Spec은 수정하지 않고 이 후속 Spec이 보완 범위를 소유한다.
- 원격이 사라지고 Develop에 동일 패치가 반영된 로컬 브랜치 2개만 삭제했다.
  - `docs/common-jira-automation-key-scan-S15P21A308-425`
  - `fix/ai-review-regressions-S15P21A308-429`
