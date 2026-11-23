# 배치1 — 자동 배치 탐색 E2E

CARD-06 접수부터 Kafka·Worker·Engine·DB 저장까지 **실제 스택에 대고** 확인한다.
탐색이 세 가지 결말로 제대로 갈리는지가 이 배치의 질문이다.

| 시나리오 | 상황 | 기대 결말 |
|---|---|---|
| A | 카드 2장 × 허용월 3개 (N=9) | `OPTIMAL` — 전수 탐색 완주, 축소 없음, 두 관점 추천안 |
| B | 카드 20장 × 허용월 12개 (12²⁰) | 접수 거절 없음 → 축소 발동 → `BEST_IN_REDUCED`, 두 번 돌려 같은 답 |
| C | 개시 잔액 500만 + 큰 지출 | `INFEASIBLE` — Job 은 `FAILED` 가 아니라 `SUCCEEDED` |

## 무엇이 진짜이고 무엇이 목인가

| 구간 | 배치1에서 |
|---|---|
| CARD-06 접수 → Outbox → Kafka → Worker 선점 → Engine → DB | **전부 실제** |
| Financial FIN-I01 (Twin 12개월 기준선) | **목** (`fin_mock.py`) |
| Gateway 인증·Ownership | **건너뜀** — Simulation 의 `/internal` 을 직접 부른다 |
| 시나리오·카드 생성 API | **건너뜀** — SQL 로 심는다 |

Financial 을 목으로 두는 이유는 12개월 기준선을 진짜로 만들려면 POS·계좌 수집부터
태워야 해서다. 그건 배치3(엔진 계산)과 시연 런북의 몫이고, 여기서 보려는 것은 탐색이다.
Gateway 를 건너뛰는 이유는 인증·Ownership 이 다른 담당자 범위라서다 — 대신 Simulation 이
Gateway 에게 받는 것과 같은 문맥 헤더(`X-User-Id`·`X-Business-Id`·`X-Store-Id`)를 직접 넣는다.

## 기준 데이터 — 계절 타는 카페

매출을 평평하게 두면 카드를 어느 달에 놓든 결과가 같아져서 순위 검증이 무의미해진다
(2026-09-21 실측에서 실제로 후보 10개가 전부 같은 숫자였다). 그래서 계절성을 깐다.

| 월 | 매출 | 지출 | 그 달 순현금 |
|---|---|---|---|
| 2026-09 | 1,450만 | 1,020만 | +430만 |
| 2026-10 | 1,620만 | 1,080만 | +540만 |
| 2026-11 | 1,380만 | 1,010만 | +370만 |
| 2026-12 | 1,710만 | 1,150만 | +560만 |
| 2027-01 | 1,050만 | 1,120만 | **−70만** |
| 2027-02 | 980만 | 1,060만 | **−80만** |
| 2027-03 | 1,340만 | 1,000만 | +340만 |
| 2027-04 | 1,560만 | 1,050만 | +510만 |
| 2027-05 | 1,880만 | 1,190만 | **+690만** |
| 2027-06 | 1,520만 | 1,090만 | +430만 |
| 2027-07 | 1,740만 | 1,180만 | +560만 |
| 2027-08 | 1,930만 | 1,260만 | +670만 |

`twinVersion` 번호로 개시 잔액만 바꾼다 — 101=2,000만(A·B), 102=500만(C), 103=2억(배치2 예비).

## 실행

### 1. 목 서버가 컨테이너에서 보이도록 스택을 띄운다

```sh
# Windows / macOS (Docker Desktop)
FINANCIAL_INTERNAL_BASE_URL=http://host.docker.internal:9099 \
  docker compose -f docker-compose.local.yml --profile all up -d

# Linux 는 host.docker.internal 이 없으므로 게이트웨이 IP 를 쓴다
FINANCIAL_INTERNAL_BASE_URL=http://172.17.0.1:9099 \
  docker compose -f docker-compose.local.yml --profile all up -d
```

`simulation-service` 가 healthy 가 될 때까지 기다린다:

```sh
docker compose -f docker-compose.local.yml ps simulation-service
```

### 2. 실행

```sh
python infra/e2e/batch1/run_batch1.py            # A·B·C 전부
python infra/e2e/batch1/run_batch1.py --only A   # 하나만
python infra/e2e/batch1/run_batch1.py --keep-data  # 이전 데이터 보존
```

스크립트가 목 서버를 스레드로 띄우므로 따로 실행할 필요가 없다. 목만 따로 보고 싶으면:

```sh
python infra/e2e/batch1/fin_mock.py 9099
```

### 3. 결과

각 확인 항목이 `PASS`/`FAIL` 로 찍히고 마지막에 합계가 나온다. 실패가 하나라도 있으면
종료 코드가 1 이다.

## 확인하는 것

**A — 정상 완주**
- `autoPlace=true` → 202 + jobId (조합 수와 무관)
- Kafka `SIMULATION_JOB_REQUESTED` 발행 → Worker 가 받아 SUCCEEDED
- `resultState=OPTIMAL`, `reductionRounds=0`, 생성 후보 9개
- 안정형·최고매출형 추천안이 **함께** 나온다
- `goal_evaluation` 12개월 + V7 필드(`baselineNetCashflow`·`netCashflow`) 저장
- **적자달(2027-01) 목표가 비율을 곱하지 않은 원값** — V7 의 핵심 규칙

**B — 축소 발동**
- 12²⁰ 도 `422 SEARCH_SPACE_TOO_LARGE` 없이 접수된다 (상한 거절 폐지 확인)
- `reductionRounds > 0` — 축소기가 실제로 슬롯을 뺐다
- `resultState` 가 `OPTIMAL` 이 아니다 — 줄인 공간이라고 정직하게 표시
- 같은 입력 두 번 → 배치가 완전히 동일 (NFR-002 결정론)

**C — 유효 후보 0건**
- Job 이 `FAILED` 가 아니라 `SUCCEEDED`
- `resultState=INFEASIBLE`, Cash Gap 으로 걸러진 후보가 실제로 존재

## 정리

```sh
docker compose -f docker-compose.local.yml --profile all down
```

데이터만 지우려면 스크립트를 `--only` 없이 다시 돌리면 된다 — 시작할 때 이전 실행분을
FK 역순으로 지운다(사업장 77, 이름 `e2e batch1` 범위만).
