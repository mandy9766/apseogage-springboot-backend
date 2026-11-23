# 거래 분류 변경·분류 규칙·되돌리기 API (TX-02·TX-03·TX-04·TX-05)

작성일: 2026-09-11

Jira: S15P21A308-426 (Sprint 3). `BE-012` 잔여 범위이며 `S15P21A308-237` 후속이다.

근거 Requirement:
- `FR-NORM-008` — 사용자 확정 분류를 Rule·AI 추정보다 우선해야 한다. **재동기화 후에도 사용자 규칙이 유지된다.** (Highest)
- `FR-NORM-010` — 사용자는 분류 변경을 이번 거래 또는 같은 거래처의 일치 거래에 적용할 수 있어야 한다. **적용 범위를 확인하고 이후 되돌릴 수 있다.** (Highest)
- `FR-DATA-013` — 사용자는 개인 거래 또는 분석 제외 거래를 지정할 수 있어야 한다. **제외 거래는 Twin과 Simulation 계산에서 빠지며 감사 이력은 남는다.** (Highest)
- `BR-004` — 사용자 확정 분류는 Rule·AI 추정보다 우선한다.

관련 API:
- `TX-02` 거래 분류 변경·분석 제외 (`PATCH`)
- `TX-03` 분류 규칙 목록 조회 (`GET`)
- `TX-04` 분류 규칙 되돌리기 (`DELETE`)
- `TX-05` 분류 적용 대상 조회 (`GET`) — **신규 계약**

관련 Event:
- 없음. `docs/event-contract.md` §105 가 `TRANSACTION_CLASSIFICATION_CORRECTED` 를 만들지 않기로 했고, 분류 정정은 `FINANCIAL_TWIN_UPDATED` 의 `changeReason` 으로 표현한다. 이 작업은 아무 이벤트도 발행하지 않는다.

이전 Spec:
- `docs/specs/2026-09-10-recurring-candidate-storage-and-review-api.md` — 같은 `BE-012` 의 앞부분(`REC-01~03`). Internal REST·`InternalContextResolver`·소유권 검증 방식을 잇는다.

요구사항과 차이:
- `OQ-018` (`PROVISIONAL`) — 재동기화 보존 계약. `BE-013`(`256`) 담당 확인 필요. §미해결 1.

API 변경 여부:
- 있음 — `TX-05` 신설, `TX-02` 요청, `TX-04` 응답. §API 영향.

Event Contract 변경 여부:
- 없음

---

## 목표

사용자가 잘못 분류된 거래를 고치고, 개인 거래를 분석에서 빼고, 그 결정을 **같은 거래처의 거래에 함께 적용**하고, 나중에 **되돌릴 수 있게** 한다.

`237` 이 만든 것은 **반복 후보**에 대한 결정이었다. 이번은 **거래 자체**에 대한 결정이다. 후보를 제외하는 것과 거래를 분석에서 빼는 것을 같은 의미로 다루지 않는다.

### 이 작업으로 `BE-012` 가 끝나지 않는다

| `BE-012` 항목 | 어디서 |
| --- | --- |
| 반복 후보 확인·수정·제외 · 미분류 보존 | `237` (완료) |
| 거래 분류 변경 · 적용 범위 · 규칙 · 되돌리기 | **이 Spec** |
| 반복 / 일회성 구분 | **남는다.** `TX-02` 계약에 `isOneTime` 이 없고 `cash_flow_event.is_one_time` 을 쓰는 계약이 아직 없다 |
| 일회성 확정 → 다음 기간 기준선 제외 (`FR-TWIN-021`) | **남는다.** `BE-019`(`267`) · `BE-020`(`259`) |
| 재동기화 후 확정값 유지 (`FR-NORM-008`) | **남는다.** 이 Spec 은 자기 쪽 불변식만 보장한다 (§미해결 1) |

### 의존 관계

*"의존이 없다"* 가 아니다. **내부 API 를 독립적으로 구현·검증할 수 있다**는 뜻이다.

| 항목 | 의존 |
| --- | --- |
| 내부 API 구현 · 픽스처 검증 | 없음 |
| 공개 호출 | `S15P21A308-418` Gateway 공통 계층 |
| 실제 거래에 대한 동작 | `BE-013`(`256`) · `BE-004/005`(`234`/`235`) |
| 재동기화 보존 · 신규 거래 규칙 적용 | `BE-013`(`256`) — §미해결 1·2 |
| 기준선 반영 | `BE-019`(`267`) · `BE-020`(`259`) |

---

## 구현 범위

| 항목 | 내용 |
| --- | --- |
| `TX-05` | 적용 대상 조회 — 조건 · 건수 · 표본 · `scopeToken` |
| `TX-02` | 분류 변경 · 분석 제외 · 적용 범위(`THIS_ONLY` / `SAME_MERCHANT`) · 메모 |
| `TX-03` | 사용자 확정 분류 규칙 목록 조회 |
| `TX-04` | 규칙 되돌리기 — 규칙 폐기 + 그 규칙이 소유한 거래 복원 |
| `V8` | `classification_rule` 보강 · 변경 이력 테이블 · `cash_flow_event` 보강 · 컬럼 주석 |
| `ErrorCode` | `TRANSACTION_NOT_FOUND` · `RULE_NOT_FOUND` · `RULE_NOT_REVERTIBLE` · `CLASSIFICATION_SCOPE_CHANGED` |
| 계층 | `financial/transaction/{domain,application,infrastructure,presentation}` — 지금 빈 껍데기다 |

---

## 제외 범위

| 제외 | 이유 |
| --- | --- |
| 실제 거래 유입 | `BE-013`(`256`) · `BE-004/005`. 검증은 `237` 처럼 **픽스처**로 한다 |
| Twin 재생성 | `BE-019`·`BE-020`. `twinRebuildRequired` 는 신호일 뿐 반영 완료가 아니다 |
| `409 TRANSACTION_LOCKED` | 계약의 사유가 *"재계산 진행 중"* 인데 재계산 주체가 없어 **발생시킬 수 없다.** 아무도 던지지 않는 코드를 만들지 않는다 |
| Gateway 공개 경로 | `418`. 이번엔 `/internal` 까지 |
| `TX-01` 거래 목록 조회 | 별 건이다 |
| AI 추정 분류 | `AI-007`(`320`) |
| 교차 서비스 `AUDIT_LOG` 연동 | `core.audit_log` 는 **Auth 소유**이고 쓰기 API 가 아직 없다 (§미해결 3) |

---

## 핵심 설계

### 1. `SAME_MERCHANT` 의 대상은 서버가 정한다

요청은 **기준 거래 하나와 범위 문자열**뿐이다. 서버가 그 거래의 `counterparty_name_normalized` · `direction` · `store_id` 로 대상을 찾는다.

클라이언트가 거래 목록을 보내면 남의 매장 거래를 섞을 수 있다. 건당 소유권을 확인하더라도 **요청이 커질수록 누락 가능성이 커지는 구조**라 애초에 받지 않는다.

### 2. 적용 전에 대상을 확인시킨다

`FR-NORM-010` 은 *"**적용 범위를 확인하고** 이후 되돌릴 수 있다"* 다. 앞 문장이 사전 확인이고, 적용 후 건수를 알려주는 것은 확인이 아니라 통보다. 계약에 조회 API 가 없는 것은 **계약을 보완할 이유**이지 요구사항을 줄일 이유가 아니다 (`CLAUDE.md` §10).

**`TX-05`** 가 대상 **조건**과 **건수**와 **표본**을 내리고 `scopeToken` 을 함께 준다. 조건을 내리는 이유는 건수만으로 무엇이 바뀔지 알 수 없기 때문이다.

**`TX-02`** 는 `applyScope = SAME_MERCHANT` 일 때 `scopeToken` 을 **필수**로 받는다.

### 3. `scopeToken` — 현재 대상 집합 전체와 비교한다

```
scopeToken = SHA-256( applyScope, storeId, 대상조건,
                      정렬된 (publicId,
                              classification_version,
                              direction,
                              counterparty_name_normalized,
                              occurred_at) 전부 )
```

서버는 적용 시점에 **자기 질의로 대상을 다시 구해** 다이제스트를 재계산하고 비교한다. 다르면 `409 CLASSIFICATION_SCOPE_CHANGED` 이고 **아무것도 바꾸지 않는다.**

#### 고정 집합을 쓰지 않는 이유

*"확인한 ID 집합에만 적용한다"* 도 가능한 설계다. 그러려면 **서버가 그 집합을 알아야 한다.** 다이제스트는 단방향이라 해시에서 `[A, B]` 를 복원할 수 없다. 고정 집합을 쓰려면 확인 대상 ID·버전·범위를 **서버에 저장**하고 `scopeToken` 으로 조회해야 한다.

| 선택지 | 내용 | 평가 |
| --- | --- | --- |
| **채택 — 전체 집합 비교** | 적용 시점 대상 전체의 다이제스트를 비교. 신규 유입도 `409` | 저장소가 필요 없다. **확인한 상태와 적용하는 상태가 정확히 같을 때만** 적용된다 |
| 미채택 — 고정 집합 | 확인 대상을 서버에 저장하고 그 ID 로만 갱신 | 저장 테이블·TTL·정리가 필요하다. 신규 유입분을 따로 안내·재조정해야 한다 |

전체 집합 비교는 **신규 거래가 들어오면 재확인을 요구**한다. 불편하지만 되돌릴 수 있는 불편이고, 사용자가 보지 못한 거래에 적용되는 것보다 낫다.

#### 어떤 변경이 잡히는가

| 변경 | 잡히는 이유 |
| --- | --- |
| 대상이 늘거나 줄었다 | ID 집합이 달라진다 |
| 같은 건수로 교체됐다 (`[A,B]` → `[A,C]`) | ID 집합이 달라진다 |
| 다른 사용자가 분류·제외·메모를 고쳤다 | `classification_version` 이 오른다 |
| 거래처·방향·거래일이 바뀌어 조건을 벗어났다 | 집합에서 빠진다 |
| 조건 안에 있으면서 거래처·방향·거래일만 바뀌었다 | 그 값이 다이제스트 입력이다 |

마지막 줄이 필요한 이유 — 이 필드들은 **대상 조건이자 사용자의 판단 근거**인데 원천 소유라 `classification_version` 을 올리지 않는다 (§4). 다이제스트가 직접 본다.

#### 만료는 검증하지 않는다

다이제스트의 입력이 전부 클라이언트가 `TX-05` 응답으로 받아 본 값이므로, 발급 시각을 토큰에 넣어도 **클라이언트가 바꿔 재계산할 수 있다.** 서명이 없으면 발급 시각은 주장일 뿐이다.

| 검증 | 이 토큰 |
| --- | --- |
| *"지금 상태가 확인 시점과 같은가"* | **한다** |
| *"서버가 최근 발급한 토큰인가"* | **하지 않는다** |

**만료가 없어도 안전하다.** 토큰이 오래됐어도 상태가 같으면 그 사이 아무도 바꾸지 않았다는 뜻이므로 적용이 옳다. 누가 바꿨으면 `409` 다.

> 발급·만료 보장이 필요해지는 조건 — 확인 화면의 표본·문구가 일정 시간 내여야 한다는 정책이 생기거나, 토큰 재사용 자체를 감사해야 할 때. 그때는 서버측 발급 기록(`scope_confirmation` 테이블 또는 Redis TTL)이 필요하다. 지금 요구사항에는 없다.

**Secret 을 만들지 않는다** (`CLAUDE.md` §9). 대상 집합을 클라이언트가 정하지 않으므로(§1) 위조는 `409` 나 우연한 일치뿐이고, 우연한 일치는 상태가 실제로 같다는 뜻이다.

### 4. 변경 버전 — `classification_version`

`cash_flow_event` 에 `classification_version BIGINT NOT NULL DEFAULT 0` 을 둔다.

**`updated_at` 을 쓰지 않는다.** PostgreSQL 의 `now()` · `CURRENT_TIMESTAMP` 는 **트랜잭션 시작 시각**이라 서로 다른 변경이 같은 값을 가질 수 있다. 타임스탬프는 갱신된다는 사실만으로 변경 순번이 되지 않는다.

**실제 값이 달라질 때만 증가한다.** 같은 값을 다시 쓰는 것은 변경이 아니다 — 버전을 올리면 아무것도 바뀌지 않은 요청이 남의 토큰을 무효화한다.

| 변경 | 증가 |
| --- | --- |
| 분류(`category`)가 **달라짐** | O |
| 제외(`is_excluded` · `exclude_reason`)가 **달라짐** | O |
| 메모(`memo`)가 **달라짐** | O |
| 소유권(`owning_change_id`)이 **달라짐** | O |
| 되돌리기로 값이 **복원됨** | O |
| 같은 값을 다시 씀 | **X** |
| 정규화의 **원천 필드**(`amount` · `occurred_at` · `counterparty_name` 등) | X — 사용자 결정이 아니다. 조건 관련 필드는 다이제스트가 직접 본다 (§3) |
| 정규화의 **추정 분류**(`user_confirmed = false` 인 행) | O — 사용자가 본 분류가 바뀐다 |

증가는 갱신문 안에서 `classification_version = classification_version + 1` 로 한다. 읽고 더해 쓰면 경합에서 같은 값이 된다.

### 5. 제외는 분류가 아니다

`excluded` 와 `category` 는 **다른 축**이다. 제외한 거래도 분류를 가질 수 있고, 분류를 고쳤다고 제외가 풀리지 않는다. 계약이 `category·excluded 중 최소 하나 필수` 로 둔 이유다.

제외해도 **행을 지우지 않는다.** `is_excluded = true` 와 `exclude_reason` 을 남기고 과거 실적은 보존한다 (`FR-DATA-013`). 잔액 계산에서 빠지는 것은 그 값을 읽는 쪽(Twin)의 몫이다.

### 6. 변경 이력 — append-only 한 곳에 모은다

복원에 쓸 기준과 감사에 쓸 이력은 **다른 것**이다. 한 행으로 겸하면 복원 기준을 갱신할 때 감사가 사라진다.

**`transaction_classification_change`** 에 사용자 결정에 해당하는 **모든 변경**을 한 행씩 넣는다. `UPDATE` · `DELETE` 를 하지 않는다.

| `change_kind` | 언제 |
| --- | --- |
| `INDIVIDUAL_EDIT` | `THIS_ONLY` 로 한 건을 고쳤다 |
| `RULE_APPLY` | 규칙이 이 거래의 **소유를 가져갔다** (최초 또는 재적용) |
| `RULE_VALUE_CHANGE` | 이미 소유한 상태에서 규칙의 값이 바뀌어 거래도 바뀌었다 |
| `REVERT` | 되돌리기로 복원했다 |

각 행은 `before_*` / `after_*`(분류 · 제외 · 제외사유 · 메모 · 분류출처 · 확정여부), `actor_user_id`, `request_id`, `changed_at` 을 갖는다. 행위자와 요청 식별자가 있어야 *"누가 언제 무엇을 바꿨나"* 에 답할 수 있다.

`RULE_APPLY` 만 복원 기준이 된다. 나머지 셋은 감사 전용이다.

#### 무엇으로 `RULE_APPLY` 와 `RULE_VALUE_CHANGE` 를 가르는가

적용 직전의 **소유 포인터**다. 값이 아니라 소유가 기준이다.

```
이 규칙이 이미 소유하고 있나  (owning_change_id 가 이 규칙의 RULE_APPLY 를 가리키나)
 ├─ 아니다 → RULE_APPLY        : 새 행을 넣고 포인터를 그 행으로 옮긴다
 └─ 맞다   → RULE_VALUE_CHANGE : 행을 넣되 포인터는 그대로 둔다
```

두 번째가 없으면 규칙 값을 고칠 때마다 복원 기준이 **규칙 자신이 만든 값**으로 덮여, 되돌렸을 때 규칙의 이전 버전이 남는다.

### 7. 되돌리기 — 소유 판정으로 최신 결정을 보호한다

`TX-04` 는 `DELETE` 지만 행을 지우지 않는다. `rule_status` 를 `REVERTED` 로 바꾸고 **그 규칙이 지금 소유한 거래**를 복원한다.

#### 소유 포인터

`cash_flow_event.owning_change_id`(`NULL` 허용, FK → `transaction_classification_change`)가 **지금 이 거래의 분류를 누가 정했는지**를 가리킨다.

| 무엇이 바꿨나 | `owning_change_id` |
| --- | --- |
| 규칙이 소유를 가져감 | 그 `RULE_APPLY` 행 |
| 개별 수정 · 정규화 추정 · 되돌리기 | `NULL` |

**값이 같아도 소유는 바뀐다.** 규칙이 `PAYROLL` 로 만든 거래를 사용자가 `THIS_ONLY` 로 다시 `PAYROLL` 로 확정하면, 값은 그대로지만 결정 주체가 규칙에서 사용자로 넘어간다. 그때 소유를 끊지 않으면 되돌리기가 **사용자가 직접 내린 확정을 지운다.**

그래서 *"바꿀 것이 없다"* 판정은 값 비교만으로 하지 않는다 — 값이 같고 **소유도 그대로**일 때만 건너뛴다.

복원은 **그 포인터가 이 규칙의 `RULE_APPLY` 를 가리키는 거래만** 대상으로 한다.

#### 복원 기준 — 소유를 가져올 때의 값

같은 규칙이 소유를 여러 번 가져갈 수 있고 그때마다 `RULE_APPLY` 가 쌓인다. 복원 기준은 **포인터가 가리키는 행**의 `before_*` 다.

| 흐름 | `RULE_APPLY` | 포인터 | 복원 결과 |
| --- | --- | --- | --- |
| 적용 → **규칙 값 변경** → 되돌리기 | 1개 (`before = UNKNOWN`) | 그 행 | `UNKNOWN` — 규칙의 이전 버전이 남지 않는다 |
| 적용 → **개별 수정** → 재적용 → 되돌리기 | 2개 (`UNKNOWN`, `PAYROLL`) | **두 번째** | `PAYROLL` — 사용자 결정이 살아남는다 |

두 번째가 핵심이다. 개별 수정은 규칙이 만든 값이 아니라 **사용자의 별 결정**이고, 규칙을 없애는 것이 그 결정을 지우는 근거가 될 수 없다 (`BR-004`). 규칙 값 변경은 소유가 유지되므로 `RULE_APPLY` 를 만들지 않아 최초 값이 복원 기준으로 남는다.

#### 복원 범위와 건수

복원은 그 적용이 바꾼 **필드 전부**를 되돌린다 — `category` · `is_excluded` · `exclude_reason` · `memo` · `classification_source` · `user_confirmed`. 분류만 되돌리면 제외 사유나 메모가 남아 화면이 어긋난다.

건수는 **거래 단위 중복 제거 집합**으로 센다. 이력 행 수로 세면 한 거래에 `RULE_APPLY` 가 둘 쌓였을 때 정상 복원인데도 건너뜀으로 계산된다.

```
T = 이 규칙이 한 번이라도 소유했던 거래의 중복 제거 집합
R = 그중 지금도 이 규칙이 소유한 거래   → revertedCount = |R|
skippedCount = |T| - |R|
```

복원할 때마다 `REVERT` 행을 넣고 포인터를 `NULL` 로 만든다. **이력 테이블은 고치지 않는다.**

##### 감사 대상은 **실제로 복원된 행**이다

복원 전 상태를 읽고 → 복원하고 → 읽은 목록에 감사 기록을 남기면, 그 사이에 개별 수정이 커밋될 때 **되돌리지 않은 거래에 `REVERT` 가 생긴다.** 복원 `UPDATE` 는 소유 조건 때문에 그 거래를 건너뛰기 때문이다.

두 가지로 닫는다.

1. **복원 전 조회가 대상 행을 잠근다** (`FOR UPDATE OF e`) — 그 창에서 소유를 뺏기지 않는다
2. **복원 `UPDATE` 가 `RETURNING` 으로 갱신된 행을 돌려준다** — 감사 대상을 읽은 목록이 아니라 그 결과로 정한다

1 만으로는 잠금 획득 전에 커밋된 변경을 놓치고, 2 만으로는 잠금 없이 경합이 늘어난다. 둘 다 둔다.

##### `REVERT` 이력의 완료 조건

`REVERT` 행의 `before_*` 는 **되돌리기 직전 값**이다. 최초 `RULE_APPLY` 당시 값이 아니다 — 그 사이에 규칙 값이 바뀌었을 수 있고, 감사는 *"실제로 무엇에서 무엇으로 돌렸나"* 에 답해야 한다. `after_*` 는 복원된 값이다.

| 조건 | 내용 |
| --- | --- |
| 기록 범위 | **실제로 복원된 거래에만** `REVERT` 를 만든다. 따라서 `REVERT` 행 수 = `revertedCount` 다 |
| 건너뛴 거래 | 개별 수정과 경합해 소유가 끊긴 거래에는 **만들지 않는다.** 아무것도 바꾸지 않았으므로 남길 변경이 없다 |
| 값 | `before_*` = 복원 직전, `after_*` = 복원 직후. `actor_user_id` · `request_id` · `changed_at` 을 함께 남긴다 |
| 원자성 | **복원 · `classification_version` 증가 · `REVERT` 기록 · `rule_status = REVERTED` 가 같은 트랜잭션이다** |
| 실패 | 이력 저장이 실패하면 **복원도 롤백**한다. 되돌아갔는데 기록이 없는 상태를 만들지 않는다 |

| 상황 | 정책 |
| --- | --- |
| 이후 개별 수정된 거래 | 건너뛴다. 오류가 아니다 — 더 최신 사용자 결정이다 |
| 복원이 0건 | 규칙은 `REVERTED` 가 된다. 규칙을 없애는 것 자체는 성공했다 |
| 이미 `REVERTED` | `409 RULE_NOT_REVERTIBLE` |
| 내장 사전 규칙(`rule_type = MERCHANT_RULE`) | `409 RULE_NOT_REVERTIBLE` — 되돌릴 사용자 결정이 없다 |

`revertible` 은 저장하지 않고 `rule_status = ACTIVE` · **원래 저장값** `rule_type = USER_INPUT` · **매장 범위**일 때 참으로 파생한다. 생성 주체가 사용자라는 사실만으로는 충분하지 않다. V1 사용자 규칙은 복원 근거를 보장할 수 없고, 사업장 공통 규칙은 매장 경로의 권한 범위를 넘으므로 되돌리지 않는다.

### 7-1. 규칙은 분류만이 아니라 제외도 담는다

계약이 *"분류과 제외는 다른 축"* 이라고 정했는데(§핵심 설계 5) `classification_rule.category` 가 `NOT NULL` 이었다. **분류 없이 일괄 제외하는 정상 요청이 제약 위반으로 떨어진다.**

`V8` 에서 `category` 를 `NULL` 허용으로 내리고 `is_excluded` · `exclude_reason` 을 더했다. **임의의 분류를 채우지 않는다** — 사용자가 정하지 않은 분류가 저장되면 그것이 Twin 까지 간다 (`BR-013`).

| 제약 | 뜻 |
| --- | --- |
| `is_excluded OR exclude_reason IS NULL` | 제외 사유는 제외일 때만 있다 |
| `category IS NOT NULL OR is_excluded` | **빈 결정의 규칙을 만들지 않는다** — 재적용할 내용이 없다 |

#### 제외 해제만 하는 요청

`{ "excluded": false, "applyScope": "SAME_MERCHANT" }` 는 정상 요청이다. 거래에는 적용되지만 **규칙에는 담을 결정이 없다.**

| 상황 | 동작 |
| --- | --- |
| 규칙이 없다 | **만들지 않는다.** 재적용할 내용이 없는 규칙은 빈 규칙이다 |
| 기존 규칙이 분류도 갖고 있다 | 그 규칙의 `is_excluded` 만 내린다. 분류는 남는다 |
| 기존 규칙이 **제외만** 하던 것이다 | **규칙을 폐기한다**(`REVERTED`). 그 규칙의 유일한 일을 사용자가 취소했다 |

마지막 줄이 중요하다. 규칙을 남겨 두면 앞으로 들어올 거래를 **다시 제외한다** — 사용자가 방금 취소한 것을 되살리는 셈이다. 폐기하면서 그 규칙이 소유하던 거래의 포인터도 함께 끊는다. 폐기된 규칙이 거래를 소유한 채 남으면 되돌리기 상태와 어긋난다.

### 8. 트랜잭션 경계와 동시성

`TX-02` 는 한 트랜잭션이다 — 거래 갱신 + 규칙 생성·갱신 + 이력 기록이 함께 성공하거나 함께 실패한다.

#### 순서 — 잠금 → 검증 → 변경

```
1. 규칙 행 확보·잠금        (거래처 단위 직렬화)
2. 대상 거래 조회 + FOR UPDATE     → 여기서 나온 ID 목록을 L 이라 한다
3. scopeToken 재계산·비교    ← 잠근 뒤에 검증한다
4. L 로만 갱신 · 규칙 갱신 · 이력 기록
```

검증하고 나서 잠그면 그 사이에 대상이 바뀐다.

**갱신 대상은 이번 `TX-02` 에서 조회·잠금·다이제스트 검증을 완료한 행 ID 목록(`L`)으로 한정한다. 갱신 시 거래처 조건을 다시 조회해 대상을 확장하지 않는다.**

조건으로 다시 조회하면 **검증 이후 커밋된 신규 거래까지 갱신된다** — 사용자가 보지 못한 거래가 바뀐다. 2 에서 잠근 것과 4 에서 바꾸는 것이 같은 행이어야 검증이 의미를 갖는다.

> 이것은 §핵심 설계 3 에서 미채택한 *"고정 집합 저장"* 과 다르다. 저장하지 않는다 — **같은 트랜잭션 안에서 방금 잠근 목록**을 그대로 쓸 뿐이다.
>
> 검증 이후 유입되는 거래의 규칙 적용은 §미해결 2 의 후속 의존성이다.

**잠금이 보장하는 범위를 정확히 적는다.** `SELECT ... FOR UPDATE` 는 **조회된 행의 변경**만 막는다. 새 행 삽입은 막지 못한다 — 존재하지 않는 행을 잠글 수 없다. 커밋된 신규 유입을 잡는 것은 잠금이 아니라 **3단계의 다이제스트 비교**다. 아직 커밋되지 않은 것은 둘 다 잡지 못한다 (§미해결 2).

#### 무엇이 무엇을 보장하는가 — 역할을 분리한다

네 가지가 함께 작동한다. **하나가 전부를 보장하지 않는다.**

| 수단 | 무엇을 막는가 | 무엇을 막지 못하는가 |
| --- | --- | --- |
| **대상 행 `FOR UPDATE`** | **검증~변경 사이 그 행들의 변경** | 새 행 삽입 — 존재하지 않는 행은 잠글 수 없다 |
| **`scopeToken` 다이제스트** | 확인 시점 이후 **이미 일어난** 변경·삽입·교체 | **검증 이후**의 변경 — 시점 판정이다 |
| **트랜잭션 롤백** | 부분 적용. 실패하면 규칙·이력까지 되돌아간다 | 커밋된 뒤의 일 |
| **거래처 규칙 행 잠금** | (아래 관측 참조) | |

앞의 셋이 겹쳐야 *"사용자가 확인한 것만, 전부 또는 전무"* 가 성립한다. 다이제스트만으로는 검증 직후의 변경을 놓치고, 잠금만으로는 이미 바뀐 상태를 알아채지 못한다.

##### 거래처 규칙 행 잠금의 역할은 아직 확정하지 못했다

음성 검증으로 하나씩 꺼 보았다.

| 껐을 때 | 동시 일괄 두 건 테스트 |
| --- | --- |
| `scopeToken` 검증 | **깨진다** |
| 거래처 규칙 행 `FOR UPDATE` | **깨지지 않았다** |

**두 번째 줄을 "잠금이 불필요하다" 로 읽지 않는다.** 그 잠금을 빼도 **대상 행 `FOR UPDATE` · UPDATE 시 행 잠금 · 부분 유니크 충돌 대기**가 남아 있어, 무엇이 실패를 막았는지 이 실험으로는 가려지지 않는다.

정확히 말하면 — **이번 테스트에서는 거래처 규칙 행 잠금 제거에 따른 실패를 관측하지 못했다.** 역할을 확정하려면 대상 행 잠금·다이제스트·트랜잭션을 각각 분리해 검증해야 하며, 그 전까지 이 잠금을 근거로도, 불필요한 것으로도 취급하지 않는다.

남겨 두는 이유는 `ON CONFLICT DO NOTHING` 직후 같은 행을 읽어 갱신으로 잇는 흐름이 명확해지고(아래 가), 같은 거래처에 몰린 요청이 끝까지 일하고 버려지는 낭비가 줄기 때문이다.

#### 네 경로

**(가) 첫 규칙 생성 — 잠글 행이 아직 없다**

규칙 행을 **먼저 확보한 뒤 잠근다.**

```sql
INSERT INTO financial.classification_rule (...) VALUES (...)
  ON CONFLICT (store_id, merchant_name_normalized, direction)
  WHERE rule_status = 'ACTIVE' DO NOTHING;
SELECT ... FOR UPDATE;   -- 이긴 쪽이 만든 행을 양쪽이 함께 잠근다
```

진 쪽은 실패하지 않고 이긴 행을 잠근 뒤 갱신으로 이어간다.

**(나) `THIS_ONLY`**

거래 행만 잠근다. 규칙 잠금까지 요구하면 개별 수정이 전부 일괄 뒤로 줄을 선다.

| 순서 | 결과 |
| --- | --- |
| 일괄이 먼저 잠갔다 | `THIS_ONLY` 가 대기한다. 일괄이 끝난 뒤 덮는다 — 더 최신 결정이 이긴다 |
| `THIS_ONLY` 가 먼저 커밋됐다 | 일괄은 `classification_version` 이 올라 3단계에서 `409` |

후자가 핵심이다. 사용자가 확인한 상태가 아니게 됐으므로 **조용히 덮지 않고 거부**한다.

**(다) 되돌리기 — 판정과 복원을 한 문장으로**

같은 규칙 행을 잠근 뒤 단일 `UPDATE` 로 한다. 마지막 조건이 소유 판정이라 판정과 복원 사이에 틈이 없다.

```sql
UPDATE financial.cash_flow_event e
SET category = c.before_category, is_excluded = c.before_is_excluded, ...,
    owning_change_id = NULL,
    classification_version = e.classification_version + 1
FROM financial.transaction_classification_change c
WHERE c.classification_rule_id = :ruleId
  AND c.change_kind = 'RULE_APPLY'
  AND e.cash_flow_event_id = c.cash_flow_event_id
  AND e.owning_change_id = c.transaction_classification_change_id;
```

**(라) 정규화(`BE-013`)와의 경합**

정규화는 배치이고 규칙 잠금을 잡지 않는다. 사용자 요청을 기다리게 만들 수 없다.

| 정규화가 한 일 | 결과 |
| --- | --- |
| 기존 대상 행을 변경 | 버전이 올라 3단계에서 `409` |
| 같은 거래처에 새 행 삽입 (**커밋됨**) | 집합이 달라져 3단계에서 `409` |
| 같은 거래처에 새 행 삽입 (**미커밋**) | **잡히지 않는다** — §미해결 2 |
| 사용자 요청이 먼저 잠갔다 | 기존 행 갱신은 대기한다. 삽입은 대기하지 않는다 |

#### 규칙 중복 생성

부분 유니크 인덱스가 막는다. 애플리케이션 조건만으로 막으면 동시 요청 둘이 함께 *"없다"* 를 읽고 둘 다 만든다.

```sql
CREATE UNIQUE INDEX ... ON financial.classification_rule
  (store_id, merchant_name_normalized, direction)
  WHERE rule_status = 'ACTIVE';
```

`REVERTED` 를 제외하므로 되돌린 뒤 같은 거래처에 다시 만들 수 있다.

#### 만들고 잠그는 사이에 되돌리기가 끼어들면 — 다시 만든다

`ON CONFLICT DO NOTHING` 은 충돌한 기존 행을 **잠그지 않는다.** 그래서 INSERT 가 기존 `ACTIVE` 규칙과 충돌해 아무것도 하지 않은 뒤, `FOR UPDATE` 로 그 행을 잠그기 전에 다른 트랜잭션의 되돌리기가 커밋될 수 있다. 그 순간 잠글 `ACTIVE` 행이 없다. 잠금이 되돌리기 트랜잭션에 막혀 있다가 커밋 뒤 재평가돼 빈 결과가 되는 경로도 같다. 고치기 전에는 여기서 `IllegalStateException` — 500 — 이었다 (2차 코드 리뷰).

| 처리 | 이유 |
| --- | --- |
| INSERT → 잠금을 **최대 3회** 반복한다 | 되돌려진 행은 부분 유니크 인덱스 밖이라 두 번째 INSERT 가 새 `ACTIVE` 행을 만든다. 둘째 시도에서 거의 항상 끝난다 |
| 상한을 넘으면 `409 CLASSIFICATION_SCOPE_CHANGED` | 사용자가 확인한 상태가 이미 아니다. 500 은 "다시 확인하면 된다" 를 알려주지 못한다 |
| 재확보 뒤 **토큰 검증은 그대로 돈다** | 되돌리기가 이번 대상의 `classification_version` 을 올렸으면 여기서 `409`. 올리지 않았으면(그 규칙이 대상을 소유하지 않았음) 새 규칙으로 그대로 적용된다 |

판정은 인프라가 하지 않는다 — 저장소는 비어 있는 `Optional` 을 돌려주고, 애플리케이션이 업무 충돌로 바꾼다.

#### 확인한 범위가 줄어들어도 검증한다

토큰 검증의 기준은 실제 적용 범위(`effective`)가 아니라 **요청 범위**다. 사용자가 `SAME_MERCHANT` 로 2건을 확인한 뒤 기준 거래의 거래처가 비면 실제 범위는 `THIS_ONLY` 1건으로 줄어든다. `effective` 기준이면 여기서 검증을 건너뛰어 1건만 바꾸고 성공한다 — 확인한 대상과 다른 결과다 (3차 코드 리뷰). 요청이 일괄이면 항상 검증하고, 다이제스트에 범위 이름이 들어 있어 `409` 가 난다.

처음부터 거래처가 없던 거래는 다르다 — `TX-05` 가 `THIS_ONLY` 로 내린 토큰을 `TX-02` 가 같은 조건으로 재계산하므로 일치하고 단건으로 적용된다. 응답 `appliedScope` 가 그 사실을 밝힌다.

### 9. 반복 요청

`common.md` §3 이 `Idempotency-Key` 를 *"비동기 Job 접수(202)와 자원 생성 POST에 필수"* 로 한정하므로 이 API 의 필수 헤더가 아니다. `If-Match` 도 거래는 대상이 아니다. **그것이 중복 처리 설계가 필요 없다는 뜻은 아니다.**

| 연산 | 반복 요청에서 |
| --- | --- |
| 거래 필드 갱신 | 멱등하다 |
| 규칙 생성 | 멱등하지 않다 → 부분 유니크로 하나만 유지하고 두 번째부터는 갱신이다 |
| 이력 추가 | append-only 지만 **이미 소유 중이면 `RULE_APPLY` 를 넣지 않는다** |

#### 같은 `scopeToken` 재사용 — **변경이 있었는지에 달렸다**

`scopeToken` 은 **상태 비교 토큰**이지 일회용 요청 토큰이 아니다. 그래서 재사용 가능 여부는 토큰이 아니라 **버전이 올랐는지**가 정한다.

| 첫 요청 | 대상 버전 | 같은 토큰 재사용 |
| --- | --- | --- |
| 실제로 값을 바꿨다 | 오른다 | **`409`** — 상태가 달라졌으니 재확인이 맞다 |
| 바꿀 것이 없었다 (이미 그 값) | 그대로 | **다시 성공한다.** `affectedTransactionCount = 0` |

두 번째 줄이 중요하다. *"성공했으니 토큰은 무효"* 로 만들면 **아무것도 바꾸지 않은 요청이 정상 재시도를 막는다.** 네트워크 실패로 응답을 못 받은 클라이언트가 그대로 다시 보내는 것이 가장 흔한 경우다.

`affectedTransactionCount` 는 *"이번 호출이 실제로 바꾼 수"* 다. 불변이라고 가정하는 화면을 만들지 않는다.

### 10. `TransactionCategory`

값 집합의 정본은 `financial.cash_flow_event.category` 컬럼 주석(`V1__init_financial.sql`)이며 출처는 기획서 §21 이다. `docs/ERD.sql` 도 같다.

`tx.md` 에 있던 `LABOR_COST` · `FACILITY_EQUIPMENT` · `OWNER_CONTRIBUTION` 은 2026-09-11 에 `PAYROLL` · `FACILITY` · `OWNER_INJECTION` 으로 정정했다. 머지된 `FIN-I02` 집계가 스키마 쪽 이름을 쓰므로(`FinancialContextReader.java:187`) 옛 이름으로 저장하면 그 집계가 해당 행을 조용히 0 으로 센다.

**`V8` 에 `category` CHECK 를 두지 않는다.** 이 값은 아직 착수되지 않은 `256` 도 쓴다. 적용된 마이그레이션은 고칠 수 없으므로 `256` 을 내 목록에 미리 묶지 않는다. 검증은 API 경계에서 한다.

---

## API 영향

| API | 변경 |
| --- | --- |
| `TX-05` | **신규.** `GET .../transactions/{transactionId}/classification-scope?applyScope=` → 조건 · 건수 · 표본 · `scopeToken` |
| `TX-02` | 요청 Body 에 `scopeToken`(`SAME_MERCHANT` 필수). `409 CLASSIFICATION_SCOPE_CHANGED` 추가 |
| `TX-03` | 계약대로 |
| `TX-04` | 응답 `204 No Content` → **`200` + 본문**(`revertedCount` · `skippedCount`) |
| `financial.md` | `FIN-I16`(`TX-02`) · `FIN-I17`(`TX-03`) · `FIN-I18`(`TX-04`) · `FIN-I19`(`TX-05`). `origin/Develop` 이 `I01~I15` 점유 — `I08~I10` 은 `BE-008`, `I11~I15` 는 `BE-009` 가 뒤에 가져갔다 |

경로는 `ApiPaths.INTERNAL`(`/internal`) + `/stores/{storeId}/...` 이고 `businessId` 는 `X-Business-Id` 헤더에서 온다 (`common.md` §13.2 · `OQ-013` `RESOLVED`).

**`expectedAffectedCount` 를 두지 않는다.** 건수는 같은 건수의 대상 교체와 동시 수정을 감지하지 못한다. `scopeToken` 이 그 역할을 전부 한다.

### 승인 요청 — `tx.md` 계약 보완 3건

| # | 보완 | 근거 |
| --- | --- | --- |
| 1 | `TX-05` 신설 | `FR-NORM-010` 사전 확인 (§핵심 설계 2) |
| 2 | `TX-02` 에 `scopeToken` · `409` | 확인한 상태에만 적용 (§핵심 설계 3) |
| 3 | `TX-04` `204` → `200` + 본문 | 건너뛴 거래 통보 (§핵심 설계 7) |

3 은 소비자 쪽도 바뀐다 — `tx.md` `TX-04` §2·§3·§6, `financial.md` `FIN-I18`, 프런트(`247` 후속), 테스트. **프런트에 `204` 를 기대하는 코드가 아직 없어 지금이 가장 싸다.**

---

## DB 영향

`V8` 이 필요하다. `V1`~`V7` 은 `origin/Develop` 에 있어 고치지 않는다.

#### 번호 이력 — 세 번 옮겼다

| 시점 | 상황 |
| --- | --- |
| 착수 | `V4` 를 `account_verification_quota_index`(`BE-004`) 가 점유 → `V5` 를 잡았다 |
| 그 뒤 | `settlement_assumptions`(`S15P21A308-239` / `BE-008`) 가 `Develop` 에 먼저 머지되며 `V5` 를 가져갔다 → `V6` 으로 올렸다 |
| 다시 | `delivery_statement_import`(`S15P21A308-240` / `BE-009`) 가 `Develop` 에 먼저 머지되며 `V6` 을 가져갔다 → `V7` 로 올렸다 |
| 또 | `430`(`sync_job_worker_lease`) 이 미머지 브랜치에서 `V7` 을 들고 있었다 → 네 번째 충돌을 피해 `V8` 로 비켜 갔다. 09-15 저녁 `430` 이 `V7` 로 먼저 머지돼 **재배정 없이** 지나갔다 |

**번호만 바꿨다. 새 마이그레이션으로 쪼개지 않았다.** 적용된 마이그레이션이라면 그럴 수 없지만 이 파일은 아직 어디에도 적용되지 않았다.

| 확인 | 방법 | 결과 |
| --- | --- | --- |
| 공유·배포 DB | Jenkins 는 `Develop` 만 배포하고 이 파일이 `Develop` 에 올라간 적이 없다 | 미적용 |
| 작업자 로컬 DB | `docker volume ls` · `docker ps -a` 가 모두 비어 있다 | 로컬 DB 자체가 없다 |
| 테스트 DB | Testcontainers `postgres:17.11` — 실행마다 만들고 버린다 | 폐기 가능 |
| 팀원 로컬 DB | 이 커밋을 포함한 브랜치가 작업 브랜치뿐이고 MR 이 없다 | **직접 확인 불가** |

마지막 줄은 닫지 못한다. 다른 사람의 PC 를 여기서 볼 수 없다. 혹시 이 브랜치를 로컬에서 띄운 사람이 있으면 `docker compose -f docker-compose.local.yml down -v` 가 필요하다 — 그 DB 는 `V5` 나 `V6` 자리에 다른 파일의 checksum 을 기억하고 있다.

#### 겹치는 것은 번호뿐이다

| | 건드리는 테이블 |
| --- | --- |
| `Develop` 의 `V5` | `settlement_assumption` · `settlement_assumption_revision` **신설** |
| `Develop` 의 `V6` | `240` 배달 정산 명세 테이블 1개 **신설** |
| `Develop` 의 `V7` | `430` `sync_job` 컬럼·인덱스 — 테이블 없음 |
| 이 작업의 `V8` | `classification_rule` · `transaction_classification_change` · `cash_flow_event` |

겹치는 테이블이 없어 실행 순서에 의존하지 않는다.

#### 기준은 푸시가 아니라 **적용**이다

피처 브랜치에 커밋하거나 푸시하는 것만으로는 어디에도 적용되지 않는다. 고칠 수 없게 되는 시점은 **적용된 DB 가 생길 때**다.

| 경로 | 언제 적용되나 |
| --- | --- |
| 공유·배포 | `Develop` 에 머지되고 Jenkins 가 배포해 `api` 프로파일이 Flyway 를 돌릴 때 |
| 팀원 로컬 | 누군가 이 브랜치를 체크아웃해 로컬 DB 를 띄울 때 |

둘 중 하나라도 일어나면 그 DB 는 checksum 을 기억하므로, 그 뒤의 정정은 **새 마이그레이션**으로 한다. `S15P21A308-237` 에서 `V3` 를 세 번 고쳐 로컬 볼륨 초기화를 팀에 안내해야 했던 것이 두 번째 경로다.

### `classification_rule` — 보강

| 추가 | 이유 |
| --- | --- |
| `public_id` | `ruleId` 를 `rule_...` 로 내린다. 내부 PK 노출 금지 |
| `store_id` | 경로가 `/stores/{storeId}/...` 다. 현재는 `business_id` 만 있다 |
| 부분 유니크 인덱스 | 동시 생성 차단 (§핵심 설계 8) |
| `category` **`NULL` 허용으로 내림** | 분류 없이 제외만 하는 규칙을 담는다 (§핵심 설계 7-1) |
| `is_excluded` · `exclude_reason` | 규칙이 제외 결정을 담는다. 짝 CHECK 를 함께 둔다 |
| `category IS NOT NULL OR is_excluded` CHECK | 빈 결정의 규칙을 막는다 |

`rule_status` 는 이미 있다 — `ACTIVE` / `REVERTED` / `ARCHIVED`. `rule_type`의 저장값과 계약의 `createdBy`(`USER_INPUT` / `MERCHANT_RULE`)는 같은 개념이 아니다. V1의 `MERCHANT` / `DESCRIPTION` / `AMOUNT_RANGE`는 **사용자 규칙의 적용 대상**이고 생성 주체는 `USER_INPUT`이다. TX-02가 저장하는 `USER_INPUT`도 같은 생성 주체로 반환한다. `created_by_user_id`는 사람을 가리키는 별 컬럼이며 응답에 노출하지 않는다.

`revertible` · `appliedCount` 는 저장하지 않는다. 앞은 상태 + **원래 저장 형식** + 매장 범위에서, 뒤는 이력에서 파생한다. 저장소는 원래 `rule_type`을 보존한 채 생성 주체를 별도로 해석하므로, V1 규칙을 사용자 출처로 복원해도 되돌리기를 새로 허용하지 않는다.

V1~V8 마이그레이션은 이미 적용한 개발 DB의 checksum을 보존하기 위해 이번 출처 보완에서 변경하지 않는다. V8의 컬럼 주석에 남은 "V1 시스템 규칙"은 당시의 잘못된 해석이며 현재 계약은 위 설명을 따른다. DB 행의 기존 적용 대상·상태·매장 범위도 바꾸지 않는다.

### `transaction_classification_change` — 신규 (append-only)

§핵심 설계 6 · 7.

| 컬럼 | 뜻 |
| --- | --- |
| `transaction_classification_change_id` | 소유 포인터가 가리키는 식별자 |
| `cash_flow_event_id` | FK |
| `classification_rule_id` | FK, `NULL` 허용 — `INDIVIDUAL_EDIT` 은 규칙이 없다 |
| `change_kind` | `INDIVIDUAL_EDIT` · `RULE_APPLY` · `RULE_VALUE_CHANGE` · `REVERT` |
| `before_*` / `after_*` | 분류 · 제외 · 제외사유 · 메모 · 분류출처 · 확정여부 |
| `actor_user_id` · `request_id` · `changed_at` | 누가 · 어느 요청으로 · 언제 |

**유니크 제약을 두지 않는다.** 같은 규칙이 같은 거래의 소유를 여러 번 가져갈 수 있고 그때마다 행이 쌓이는 것이 의도다. 어느 행이 복원 기준인지는 `cash_flow_event.owning_change_id` 가 가리킨다.

**`UPDATE` · `DELETE` 를 하지 않는다.** `FR-DATA-013` 의 감사 이력 보존이 여기 걸려 있다. 되돌리기도 이 테이블을 고치지 않고 `REVERT` 행을 더한다.

인덱스: `(classification_rule_id, change_kind)` — 되돌리기 조회. `(cash_flow_event_id, changed_at)` — 거래별 이력 조회.

### `cash_flow_event` — 보강

| 추가 | 이유 |
| --- | --- |
| `exclude_reason` | `PERSONAL` / `INTERNAL_TRANSFER` / `OTHER`. `is_excluded = true` 일 때만 있도록 짝 CHECK |
| `memo` | 사용자가 쓴 글. `event_metadata` JSONB 에 섞지 않는다 — 길이·마스킹 규칙이 따로 걸린다. 상한을 둔다 |
| `owning_change_id` | 되돌리기 소유 판정 (FK, `NULL` 허용) |
| `classification_version` | `BIGINT NOT NULL DEFAULT 0`. `scopeToken` 의 변경 버전 축 (§핵심 설계 4) |

---

## Event 영향

없음. 새 Topic 을 만들지 않는다.

`docs/event-contract.md` §105 — *"`TRANSACTION_CLASSIFICATION_CORRECTED` 는 만들지 않는다. 분류 정정도 결국 Twin 을 바꾸므로 `FINANCIAL_TWIN_UPDATED` 의 `changeReason` 으로 표현한다."*

분류 변경으로 `FINANCIAL_TWIN_UPDATED` 를 직접 쏘면 같은 변화가 두 경로로 전파돼 `BR-019` 를 깬다. 응답의 `twinRebuildRequired` 로 신호하고, 실제 Twin 갱신이 끝났을 때 `BE-019`(`267`)가 발행한다.

---

## 예외 상황

| 상황 | 응답 |
| --- | --- |
| 거래 없음 · 타 사업장 거래 | `404 TRANSACTION_NOT_FOUND` (`403` 아님 — 존재를 알려준다) |
| `category`·`excluded` 둘 다 없음 | `400 VALIDATION_ERROR` |
| `excluded=true` 인데 `excludeReason` 없음 | `400 VALIDATION_ERROR` |
| `excluded` 가 참이 아닌데 `excludeReason` 있음 | `400 VALIDATION_ERROR` — 사유는 제외에 딸린 값이다. 조용히 지우지 않고 거부한다. 통과시키면 규칙 INSERT 의 `exclusion_reason_ck` 가 500 으로 터진다 |
| 정의되지 않은 `category` | `400 VALIDATION_ERROR` (API 경계 검증) |
| `memo` 길이 초과 | `400 VALIDATION_ERROR` — 자르지 않고 거부 |
| `SAME_MERCHANT` 인데 `scopeToken` 없음 | `400 VALIDATION_ERROR` |
| `scopeToken` 형식 오류 | `400 VALIDATION_ERROR` |
| 대상 집합·버전·조건 필드가 달라짐 | `409 CLASSIFICATION_SCOPE_CHANGED` — 아무것도 바꾸지 않는다 |
| 규칙 INSERT 와 잠금 사이에 같은 거래처 규칙의 되돌리기가 커밋됨 | 최대 3회 재확보 후 계속. 그래도 못 잡으면 `409 CLASSIFICATION_SCOPE_CHANGED` (§핵심 설계 8) |
| 요청은 `SAME_MERCHANT` 인데 확인 뒤 기준 거래의 거래처가 비어 `THIS_ONLY` 로 줄어듦 | `409 CLASSIFICATION_SCOPE_CHANGED` — 확인한 대상이 아니다. 처음부터 거래처가 없던 거래는 `TX-05` 의 `THIS_ONLY` 토큰으로 단건 적용 (§핵심 설계 8) |
| `TX-03` `size > 100` | 100 으로 **조회 전에** 클램프. 조회와 페이지 정보가 같은 값 |
| V1 시절 규칙 — `rule_type` `MERCHANT`/`DESCRIPTION`/`AMOUNT_RANGE` | 목록에 나온다. `createdBy = USER_INPUT` · `revertible = false`. `ACTIVE`·`ARCHIVED` 모두 출처를 보존하며 매장이 있어도 복원 근거 없이 되돌리지 않는다. 저장값은 바꾸지 않는다 (`BR-013`) |
| 규칙 없음 · 타 사업장 규칙 | `404 RULE_NOT_FOUND` |
| 내장 사전 규칙 · 이미 되돌린 규칙 | `409 RULE_NOT_REVERTIBLE` |
| `X-Business-Id` 없음·형식 오류 | `401` — `InternalContextResolver` fail-closed |
| `X-Request-Id` 없음 · 64자 초과 · 허용 외 문자 | 거부하지 않는다. `RequestIdFilter` 가 만들거나 정제한 값이 응답 헤더와 감사 이력 `request_id` 에 **같이** 들어간다. 컨트롤러는 헤더가 아니라 그 속성을 읽는다 |

---

## 테스트 기준

### 정상 흐름

- `TX-05` — 조건(거래처·방향·매장·기간) · 건수 · 표본 · `scopeToken` 이 내려온다
- `TX-05` 직후 `TX-02` — 적용된다
- `TX-02` `THIS_ONLY` — 기준 거래만 바뀌고 `affectedTransactionCount = 1`
- `TX-02` `SAME_MERCHANT` — 같은 거래처·방향 거래가 함께 바뀌고 **다른 거래처는 바뀌지 않는다**
- `TX-02` 성공 후 `classification_source = USER_INPUT` · `user_confirmed = true`
- `TX-02` 제외 지정 — `is_excluded = true` · `exclude_reason` 저장 · **행은 남는다**
- `TX-03` — 규칙 목록, `appliedCount` 가 실제 적용 수와 같다
- `TX-04` — 규칙이 `REVERTED` 가 되고 **지금 소유한 거래만** 복원된다
- `TX-04` 복원 범위 — `category` · `is_excluded` · `exclude_reason` · `memo` 가 함께 돌아온다

### `scopeToken`

- 대상이 늘어남 → `409`, 아무것도 바뀌지 않는다
- 대상이 줄어듦 → `409`
- **같은 건수로 교체** (`[A,B]` → `[A,C]`) → `409`
- **대상은 같고 다른 사용자가 분류를 고침** → `409`
- **거래처·방향·거래일이 바뀌어 조건을 벗어남** → `409`
- **조건 안에서 거래일만 바뀜** → `409` (조건 필드가 다이제스트 입력이다)
- 오래된 토큰인데 상태가 그대로 → **적용된다** (만료를 검증하지 않는다)
- 위조·변형된 토큰 → `409` 또는 `400`. 대상 집합이 바뀌지는 않는다
- **값을 바꾼 성공 직후 같은 토큰 재사용** → `409`. 버전이 올랐다
- **바꿀 것이 없던 성공 직후 같은 토큰 재사용** → **`200`**, `affectedTransactionCount = 0`. 버전이 그대로라 재사용된다 (§핵심 설계 9)
- 재조회 후 재시도 → `200`, `affectedTransactionCount = 0`

### 동시성

- **일괄 두 건 동시 실행** — 서로 다른 분류를 같은 거래처에. 거래처 직렬화로 섞이지 않는다. 뒤 요청은 `409` 이고 **절반씩 갈리지 않는다**
- **`THIS_ONLY` 가 먼저 커밋된 뒤 일괄** — `409`. 조용히 덮지 않는다
- **일괄이 먼저 잠근 뒤 `THIS_ONLY`** — 대기 후 덮고 소유가 `NULL` 이 된다
- **적용과 되돌리기** — 같은 규칙 행을 잠가 직렬화된다
- **같은 거래처 규칙 중복 생성** — 진 쪽이 실패하지 않고 기존 규칙 갱신으로 이어간다
- **잠금 전에 검증하지 않는다** — 대상 행을 잠근 뒤 외부 세션의 변경 시도가 **대기**해야 한다
- **검증 이후 커밋된 신규 거래는 갱신되지 않는다** — 갱신이 `L` 로만 실행되는지 확인한다. 조건 재조회로 대상을 넓히는 구현을 막는다
- **정규화가 기존 대상을 바꾼 뒤 적용** → `409`
- **정규화가 새 거래를 넣고 커밋한 뒤 적용** → `409` (집합이 달라진다)
- **규칙 INSERT 와 잠금 사이에 같은 거래처 규칙의 되돌리기 커밋** — 500 이 아니다. 그 규칙이 대상을 소유하지 않았으면 새 규칙으로 적용되고(잠금 2회), 소유했으면 재확보 뒤 토큰 검증이 `409` 로 막는다

### `classification_version`

- 분류 · 제외 · 메모 · 소유권 · 되돌리기가 각각 버전을 올린다
- 원천 필드 갱신은 올리지 않는다
- **같은 값을 다시 써도 올리지 않는다** — 변경 없는 요청이 남의 토큰을 무효화하지 않는다
- **같은 트랜잭션의 두 변경 → 버전이 2 증가한다** (`now()` 기반이면 구분되지 않던 사례)

### 되돌리기

- **적용 → 개별 수정 → 되돌리기** — 개별 수정이 살아 있다 (소유가 끊겨 건너뛴다)
- **적용 → 개별 수정 → 재적용 → 되돌리기** — **개별 수정 값으로 복원된다**
- **적용 → 규칙 값 변경 → 되돌리기** — 최초 값으로 복원된다. 규칙의 이전 버전이 남지 않는다
- **한 거래에 `RULE_APPLY` 가 둘 쌓인 뒤 정상 복원** — `skippedCount = 0`. 이력 행 수로 세면 `1` 이 나오던 사례
- 12건 중 3건이 개별 수정됨 → `revertedCount = 9` · `skippedCount = 3`
- 복원 0건이어도 규칙은 `REVERTED` 가 되고 `409` 가 아니다
- 두 번 되돌리기 → `409 RULE_NOT_REVERTIBLE`

### 감사 이력

- `THIS_ONLY` 변경이 `INDIVIDUAL_EDIT` 로 남는다
- 규칙이 소유를 가져가면 `RULE_APPLY` 가 남는다
- 이미 소유한 상태의 값 변경이 `RULE_VALUE_CHANGE` 로 남고 `RULE_APPLY` 는 늘지 않는다
- 되돌리기가 `REVERT` 로 남고 **기존 행을 고치지 않는다**
- **`REVERT` 의 `before_*` 가 되돌리기 직전 값이다** — 규칙 값이 중간에 바뀐 뒤 되돌리면 최초 `RULE_APPLY` 값이 아니라 직전 값이 기록된다
- **건너뛴 거래에는 `REVERT` 가 없다** — `REVERT` 행 수 = `revertedCount`
- **이력 저장이 실패하면 복원도 롤백된다** — 되돌아갔는데 기록이 없는 상태가 생기지 않는다
- **복원 · 버전 증가 · `REVERT` · `rule_status` 가 한 트랜잭션** — 중간 상태가 외부에 보이지 않는다
- 모든 행에 `actor_user_id` · `request_id` · `changed_at` 이 있다
- 제외한 거래의 이력이 남는다 (`FR-DATA-013`)
- **`request_id` 가 응답 헤더 `X-Request-Id` 와 같다** — 헤더가 없거나 64자를 넘어도 필터가 만들거나 정제한 값이 저장된다. 변경·되돌리기 모두

### 그 밖

- 제외와 분류를 함께 보냄 — 두 축이 독립으로 저장된다
- `SAME_MERCHANT` 인데 거래처명이 `NULL` — 대상을 넓히지 않고 `THIS_ONLY` 로 처리하며 응답에 실제 범위를 밝힌다
- 마이그레이션 승급 — `V1`→`V8` 에서 기존 행의 확정값·제외 상태가 보존된다 (`237` 의 `RecurringPatternStorageMigrationTest` 방식)
- 짝 CHECK — `is_excluded = false` 인데 `exclude_reason` 이 있으면 거부된다
- 그 모순 입력은 **API 경계가 먼저 `400` 으로 거부한다** — DB CHECK 까지 가서 500 이 되지 않는다. `THIS_ONLY` · `SAME_MERCHANT` 같은 답
- **확인 뒤 기준 거래의 거래처가 비어 범위가 줄어듦** → `409`, 아무것도 바뀌지 않는다. 처음부터 없던 거래는 `THIS_ONLY` 토큰으로 `200`
- **V1 주석 값의 규칙**(`MERCHANT`·`DESCRIPTION`·`AMOUNT_RANGE`)이 승급 뒤 저장소로 읽히고 `createdBy = USER_INPUT` · 되돌릴 수 없다. `store_id` 유무·`ACTIVE`/`ARCHIVED`와 별개로 사용자 출처를 보존하고 원래 저장값은 그대로다
- `createdRule.counterpartyPattern` · `TX-03` `counterpartyPattern` 이 `박○○` 마스킹이고 DB 원문은 그대로다
- `size=200` → `content` 100 · `page.size` 100 · `totalPages` 가 그 크기로 계산된다

### 실행 명령

```
./gradlew :financial-service:test
./gradlew test --continue
```

검증은 `237` 과 같이 Testcontainers `postgres:17.11` 실제 DB 로 한다. 거래 유입 경로가 없으므로 입력은 픽스처다 — 완료 보고에 그 사실을 명시하고 *"API 구현 완료"* 와 *"실제 사용자 흐름 완료"* 를 구분한다.

---

## 미해결 · 후속 의존성

**이 작업으로 닫지 못하는 것을 닫았다고 보고하지 않는다.**

### 1. `OQ-018` — 재동기화 보존 계약 (`PROVISIONAL`)

`BE-013`(`256`) 담당 확인이 필요하다. 세 가지다.

1. **원본 거래의 안정적 식별·중복 방지.** `cash_flow_event` 에 외부 거래 기준 유니크 키가 없다. 재동기화가 같은 거래를 같은 행으로 찾지 못하면 새 행이 생기고, 확정된 행 옆에 미분류 행이 남아 같은 거래가 두 번 계산된다. **식별 방식은 거래를 넣는 `256` 이 정한다** — 하류가 상류의 upsert 키를 정할 수 없다.
2. **필드 소유별 갱신 정책.** 사용자 소유(`category` 확정 시 · `is_excluded` · `exclude_reason` · `memo` · `classification_source` · `user_confirmed` · `owning_change_id` · `classification_version`)는 갱신하지 않는다. 원천 소유(`amount` · `occurred_at` · `counterparty_name` 등)는 갱신한다 — 은행의 정정이 반영돼야 한다. 행을 통째로 동결하면 틀린 금액이 영구히 남는다.
3. **새로 들어온 거래에 기존 규칙 적용.** `FR-NORM-008` 의 *"사용자 규칙이 유지된다"* 는 확정 행을 지키는 것만이 아니다. 규칙이 있는 거래처의 새 거래가 미분류로 들어오면 같은 거래처에 분류가 섞인다.

**이 Spec 이 보장하는 것은 자기 쪽 불변식뿐이다** — 확정 시 `user_confirmed = true` 와 `classification_source = USER_INPUT` 을 반드시 남겨, `256` 이 어떤 식별 방식을 고르든 **보존 판정의 근거가 존재하게** 한다.

### 2. 규칙 생성과 신규 거래 삽입의 경합 — **닫지 못한다**

`scopeToken` 은 **조회 시점에 보이는** 상태를 비교한다. 다음 순서는 어떤 검증으로도 잡히지 않는다.

```
1. TX-02 가 규칙을 만들지만 아직 커밋하지 않음
2. 정규화는 그 규칙을 보지 못한 채 신규 거래를 처리
3. TX-02 가 대상을 조회 — 정규화 거래는 미커밋이라 보이지 않음
4. 둘 다 커밋
→ 규칙이 적용되지 않은 거래가 남는다
```

행 잠금은 **존재하지 않는 행을 잠글 수 없고**, 다이제스트는 **보이지 않는 행을 볼 수 없다.** 이 창을 닫으려면 정규화와 규칙 생성이 **공통 직렬화 지점**을 갖거나, **영속적인 재조정 처리**(미적용 거래를 주기적으로 찾아 규칙을 적용)가 필요하다.

둘 다 `BE-013`(`256`)과 함께 설계할 일이며 §미해결 1 의 3 과 같은 자리다. **이 작업의 범위가 아니고, 이 Spec 은 그 구멍이 열려 있음을 밝힌다.**

### 3. 교차 서비스 감사 연동

`core.audit_log` 는 **Auth 소유**이고 쓰기 API 가 아직 없다 (`architecture-rules.md` 65·67행). `transaction_classification_change` 를 financial 쪽 원장으로 두고, 그 API 가 생기면 요약을 올리는 연동을 후속으로 잡는다. 지금 없는 API 를 전제하지 않는다.

---

## 개정 이력

착수 전 외부 리뷰 4 회를 거쳤다. 최종 설계만 본문에 두고, 무엇이 바뀌었는지는 여기에만 적는다.

| 회차 | 지적 | 최종 설계 |
| --- | --- | --- |
| 1 | 사전 확인을 사후 응답으로 대체 · 재동기화 보존 부족 · 되돌리기가 최신 결정을 덮음 · *"같은 값으로 수렴"* · *"PATCH 라 자연 멱등"* | §2 · §미해결 1 · §7 · §8 · §9 |
| 2 | 건수 검증으로는 대상 교체를 못 잡는다 · 동시성 네 경로 미정의 | `scopeToken` (§3) · 잠금 순서와 네 경로 (§8) |
| 3 | `FOR UPDATE` 는 삽입을 막지 않는다 · 서명 없는 만료 · `updated_at` 은 버전이 아니다 | 잠금 보장 범위 (§8) · 만료 미검증 (§3) · `classification_version` (§4) |
| 4 | 다이제스트로 확인 집합을 복원할 수 없다 · 감사 이력 누락 · `skippedCount` 계산 오류 · 조건 변경 누락 · 본문과 테스트 충돌 | **전체 집합 비교** (§3) · `transaction_classification_change` (§6) · 중복 제거 집합 기준 (§7) · 조건 필드를 다이제스트에 (§3) · 문서 재작성 |
| 코드 리뷰 1차 | 항상 `RULE_APPLY` · 같은 값 개별 확정이 소유를 풀지 않음 · 잠금 없는 `ownedStates` → 허위 `REVERT` · TX-02 입력 검증 누락 · `category NOT NULL` 이 제외 전용 일괄을 막음 · 폐기 규칙을 `revertible=true` 로 응답 | 소유 기준 kind 판정 · 값이 같아도 소유 이전 (§7) · 복원 전 잠금 + `RETURNING` (§7) · API 경계 검증 (§10) · `category` NULL 허용 · 제외 해제 시 폐기 · `createdRule=null` (§7-1) |
| 코드 리뷰 2차 | `Develop` 과 마이그레이션·내부 계약 번호 충돌 · 규칙 확보와 잠금 사이 되돌리기 → 500 · 제외 아닌데 사유 → DB CHECK 500 · 감사 이력이 원본 `X-Request-Id` 사용 | `V6` · `FIN-I11~14` (DB 영향) · 재확보 ≤3회, 소진 시 `409` (§8) · 모순 입력 `400` (예외 상황) · `RequestIdFilter.ATTRIBUTE` (예외 상황) |
| 코드 리뷰 3차 | 번호 재충돌(`240`) · V1 주석 값의 규칙을 `valueOf` 로 읽어 500 · 확인한 일괄 범위가 `THIS_ONLY` 로 줄어도 적용 · 응답 마스킹 누락 · `size` 클램프가 조회 뒤 | `V8`(`430` 의 `V7` 회피) · `FIN-I16~19` (DB 영향) · `fromColumn` 읽기 호환 (예외 상황) · 요청 범위 기준 토큰 검증 (§8) · TX-05 와 같은 마스킹 · 조회 전 클램프 (예외 상황) |
| 출처 보완 (2026-09-15) | V1 사용자 규칙의 적용 대상을 시스템 생성 주체로 오해 | 원래 저장값을 보존하면서 사용자 출처로 변환. 되돌리기는 TX-02 저장 형식·ACTIVE·매장 범위로 별도 판정. API·테스트 동시 보완 |

4 차에서 문서를 다시 썼다. 개정을 덧쓰다 보니 본문과 테스트가 서로 다른 동작을 요구하게 됐고, 구현자가 어느 쪽을 따를지 알 수 없는 상태였다. 지금 문서는 **하나의 정책**만 담는다.
