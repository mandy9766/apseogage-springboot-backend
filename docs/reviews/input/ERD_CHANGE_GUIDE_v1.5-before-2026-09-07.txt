# ERD 변경 가이드 v1.5

> 작성일: 2026-09-02  
> 기준 자료: 2차 프로토타입 수정본 `(1)`, 요구사항 정의서 v1.5, 기존 ERD, API 명세 v1.5

현재 ERD는 기본 금융 데이터 구조는 잘 잡혀 있지만, 새 프로토타입을 반영하려면 카드·시뮬레이션 영역을 우선 수정해야 한다. 특히 현재 구조로는 **한 카드의 복수 효과**와 **연속되지 않은 실행 월**을 정확히 저장할 수 없다.

## 1. 카드와 효과 분리 — 가장 중요

현재 `SCENARIO_ACTION` 한 행에 카드와 효과가 섞여 있다.

- `effect_type`이 하나뿐이라 복수 효과를 저장할 수 없다.
- `amount`, `rate` 중 하나만 표현하기 쉽고 서로 다른 형태의 효과를 함께 관리하기 어렵다.
- 광고비 지출과 기대 매출 증가처럼 한 카드에 여러 효과가 있는 경우를 표현하기 어렵다.
- `start_at`, `end_at`만으로 9월·11월처럼 떨어진 실행 월을 저장할 수 없다.

다음처럼 세 개 테이블로 분리하는 것을 권장한다.

```text
SCENARIO
 └─ SCENARIO_VERSION
     └─ SCENARIO_CARD
         ├─ SCENARIO_CARD_EFFECT
         └─ SCENARIO_CARD_EXECUTION_MONTH
```

### 1.1 `SCENARIO_CARD`

기존 `SCENARIO_ACTION`에서 카드 자체의 정보만 관리한다.

```text
scenario_card_id
public_id
scenario_version_id
preset_id
kind                 // DECISION, SHOCK
action_type
title
status               // INCOMPLETE, READY, INACTIVE
source               // USER_INPUT, FINANCIAL_DATA
locked
enabled
user_confirmed
created_at
updated_at
```

### 1.2 `SCENARIO_CARD_EFFECT`

한 카드가 가진 긍정·부정 효과를 여러 행으로 저장한다.

```text
card_effect_id
scenario_card_id
name
direction             // IN, OUT
effect_type           // ONE_TIME, RECURRING, SALES_RATE 등
value_type            // AMOUNT, RATE, RANGE
amount
rate
minimum_value
maximum_value
recurrence
payment_terms          // JSONB
start_offset_month
duration_months
display_order
created_at
```

예를 들어 광고 카드는 다음처럼 저장할 수 있다.

```text
광고비 집행
 ├─ 광고비 지출: OUT, RECURRING, 월 50만원
 └─ 기대 매출 증가: IN, SALES_RATE, 5%
```

### 1.3 `SCENARIO_CARD_EXECUTION_MONTH`

카드를 실행할 월을 개별 저장한다.

```text
card_execution_month_id
scenario_card_id
execution_month        // 2026-09-01
selection_source       // USER_SELECTED, AUTO_PLACED
created_at
```

다음 제약조건을 적용한다.

```text
UNIQUE (scenario_card_id, execution_month)
```

이 구조를 사용하면 9월·11월·12월처럼 연속되지 않은 월도 저장할 수 있다.

## 2. 시뮬레이션 히스토리 구조 추가

새 프로토타입은 다음 두 값을 비교한다.

- 저장할 당시의 결과
- 최신 거래로 다시 계산한 결과

현재 `SIMULATION_RUN`과 `SIMULATION_RESULT`만으로도 계산 자체는 가능하지만, 어떤 결과가 저장 당시 결과이고 어떤 결과가 최신 재평가 결과인지 명확하게 찾기 어렵다.

### 2.1 `SCENARIO_EVALUATION` 추가

```text
scenario_evaluation_id
public_id
scenario_id
scenario_version_id
simulation_run_id
simulation_result_id
twin_version_id
evaluation_type        // SAVED_SNAPSHOT, LATEST_REEVALUATION
trigger_type           // USER_OPENED, USER_REQUESTED, AUTO_ACTIVE
is_current
evaluated_at
created_at
```

이 테이블을 사용하면 다음 화면 데이터를 직접 조회할 수 있다.

- 저장할 때 최저 잔액
- 지금 다시 계산한 최저 잔액
- 두 값의 차이
- 마지막 재계산 시각
- 재계산에 사용한 Financial Twin 버전

MVP에서는 신규 Twin 확정 시 `ACTIVE` 계획만 `AUTO_ACTIVE`로 자동 재평가한다. `SAVED` 계획은 전체를 매일 계산하지 않고 사용자가 히스토리를 열거나 재계산을 요청할 때만 평가 행과 Job을 생성한다. 같은 `scenario_id + twin_version_id + engine_version` 조합은 중복 생성하지 않는다.

### 2.2 `SCENARIO` 보완

다음 컬럼을 추가하는 것을 권장한다.

```text
current_version_id
activated_at
archived_at
```

매장별 활성 시나리오는 하나만 허용한다.

```sql
UNIQUE(store_id) WHERE status = 'ACTIVE'
```

## 3. 결과 분석과 개선안 저장

현재 `SIMULATION_RESULT`에는 요약값과 `cause_contributions`가 있지만, 새 결과 화면에 필요한 일부 정보가 부족하다.

### 3.1 `SIMULATION_RESULT` 보완

```text
profile_evaluation     // JSONB, 운영 유형 조건별 충족 여부
limitation_snapshot    // JSONB, 계산에 포함하지 않은 정보
comparison_summary     // JSONB, 저장 당시·기본 예상과의 차이
```

### 3.2 `SIMULATION_TIMELINE` 보완

```text
net_cash_flow
data_type              // ACTUAL, BASELINE, SCENARIO
```

`net_cash_flow`는 `cash_in - cash_out`으로 계산할 수 있지만, 결과 Snapshot 재현을 위해 저장할 수 있다.

과거 실제 데이터는 결과에 중복 복사하기보다 `SIMULATION_RUN.twin_version_id`가 가리키는 불변 Financial Twin 버전에서 조회하는 것이 좋다.

### 3.3 `SIMULATION_SUGGESTION` 추가

결과 화면의 “이 카드를 다른 달로 옮기면 최저 잔액이 올라가요”와 같은 개선안을 저장한다.

```text
simulation_suggestion_id
public_id
simulation_result_id
scenario_card_id
suggestion_type        // MOVE_CARD, CHANGE_PAYMENT, REMOVE_CARD
current_config         // JSONB
suggested_config       // JSONB
projected_minimum_balance
improvement_amount
reason
rank_no
created_at
```

사용자가 개선안 버튼을 누르면 `suggestionId`를 이용해 추천 배치를 편집기에 적용할 수 있다.

## 4. Optimization·AI CFO 테이블 추가

API 명세에는 `OPT-01`~`OPT-03`, `AI-08`~`AI-09`가 있지만 기존 ERD에는 해당 실행 결과를 보존할 핵심 테이블이 없다.

### 4.1 `OPTIMIZATION_RUN`

```text
optimization_run_id
public_id
simulation_job_id
scenario_version_id
twin_version_id
search_policy_id
status
engine_version
feasible
created_at
completed_at
```

### 4.2 `OPTIMIZATION_CANDIDATE`

```text
optimization_candidate_id
public_id
optimization_run_id
candidate_no
modified_conditions    // JSONB
simulation_result_id
constraint_violations  // JSONB
score
perspective             // STABILITY, SCHEDULE, GROWTH
rank_no
selected
created_at
```

### 4.3 `AI_CFO_RUN`

```text
ai_cfo_run_id
public_id
simulation_job_id
scenario_id
scenario_version_id
twin_version_id
status
feasible
selected_variables     // JSONB
excluded_variables     // JSONB
conflicts              // JSONB
explanation
created_at
completed_at
```

AI가 금융 숫자를 별도로 저장하지 않고 `simulation_result_id`를 참조하는 원칙은 그대로 유지한다.

## 5. 제외된 기능의 테이블 정리

### 5.1 `AI_STRUCTURING_SESSION`

자연어로 카드를 생성하는 기능은 현재 핵심 흐름에서 제외됐으므로 MVP ERD에서는 제외하는 것이 적절하다.

이미 DB 마이그레이션을 시작했다면 바로 삭제하지 않고 다음처럼 처리한다.

- ERD에서 `Deprecated`로 표시한다.
- 신규 코드에서 사용하지 않는다.
- 자연어 카드 입력을 다시 도입할 때 재검토한다.

`SIM-04`, `SIM-05` 한계 역산도 API에서 `DEPRECATED` 처리하고 관련 테이블은 추가하지 않는다.

## 6. API용 `public_id` 추가

API 공통 규약에는 내부 `BIGINT` PK를 노출하지 않고 `public_id`를 사용한다고 되어 있지만, 현재 ERD에는 `public_id`가 없다.

API에 노출되는 주요 테이블에는 다음 컬럼이 필요하다.

```text
public_id VARCHAR(40) NOT NULL UNIQUE
```

최소 적용 대상은 다음과 같다.

- `APP_USER`
- `BUSINESS`
- `STORE`
- `DATA_SOURCE`
- `SCENARIO`
- `SCENARIO_CARD`
- `SIMULATION_JOB`
- `SIMULATION_RESULT`
- `ALERT`
- `POS_LINK_SESSION`
- `IMPORT_FILE`
- `BACKTEST_RUN`
- `OPTIMIZATION_RUN`

`biz_`, `str_`, `scn_`, `card_`, `res_` 같은 접두사를 붙인 ULID 문자열을 사용할 수 있다.

## 7. FK·Unique·Index를 실제 제약조건으로 추가

현재는 `UNIQUE` 관계가 대부분 주석에만 있고 실제 제약조건과 FK가 거의 없다.

### 7.1 주요 Unique 제약

- `SOCIAL_ACCOUNT(provider, provider_user_id)`
- `SOCIAL_ACCOUNT(user_id, provider)`
- `LOCAL_CREDENTIAL(user_id)`
- `LOCAL_CREDENTIAL(login_id)`
- `USER_IDENTITY(identity_type, identity_hash)`
- `BUSINESS_MEMBER(business_id, user_id)`
- `FINANCIAL_TWIN(store_id)`
- `SCENARIO_VERSION(scenario_id, version_no)`
- `POS_DAILY_SALES(store_id, sales_date, payment_method)`
- `ALERT(business_id, dedup_key)`

모든 `*_id` 관계에는 실제 Foreign Key를 추가한다.

### 7.2 주요 조회 인덱스

- `SCENARIO(store_id, status)`
- `SIMULATION_RUN(scenario_version_id, completed_at)`
- `SIMULATION_TIMELINE(simulation_run_id, granularity, period_start)`
- `SCENARIO_EVALUATION(scenario_id, is_current)`
- `SCENARIO_CARD_EXECUTION_MONTH(scenario_card_id, execution_month)`
- `CASH_FLOW_EVENT(store_id, occurred_at)`
- `SIMULATION_JOB(store_id, status, requested_at)`

## 8. 비밀번호 재설정 테이블 추가

프로토타입과 요구사항에는 LOCAL 비밀번호 재설정 화면이 있지만 기존 ERD에는 재설정 토큰 테이블이 없다.

### `PASSWORD_RESET_TOKEN`

```text
password_reset_token_id
public_id
user_id
token_hash
expires_at
used_at
revoked_at
created_at
```

토큰 원문은 저장하지 않고 Hash만 저장한다.

## 9. PostgreSQL 문법 정리

현재 DDL은 `JSONB`를 사용하는 PostgreSQL 구조이면서 MySQL의 백틱 표기와 일부 문법이 섞여 있다.

실제 마이그레이션 파일을 만들 때는 다음 기준으로 통일한다.

- 테이블·컬럼은 소문자 `snake_case`로 작성한다.
- 백틱 대신 따옴표 없는 PostgreSQL 식별자를 사용한다.
- 시각 컬럼은 필요하면 `TIMESTAMPTZ`로 통일한다.
- PK 생성은 `GENERATED BY DEFAULT AS IDENTITY` 또는 팀 공통 방식을 사용한다.
- 주석으로만 적은 Unique·FK 규칙은 실제 제약조건으로 구현한다.

ERD Cloud 등 설계 도구에서만 사용하는 DDL이라면 표기 방식은 유지할 수 있지만, 해당 파일을 DB Migration SQL로 직접 사용하면 안 된다.

## 10. 수정 우선순위

지금 바로 수정해야 할 순서는 다음과 같다.

1. `SCENARIO_ACTION`을 카드·효과·실행 월 구조로 분리
2. `SCENARIO_EVALUATION`을 추가해 저장 당시 결과와 최신 재계산 결과 구분
3. `SIMULATION_SUGGESTION` 추가 및 결과 필드 보완
4. API 노출 테이블에 `public_id` 추가
5. FK·Unique·Index를 실제 제약조건으로 적용
6. `OPTIMIZATION_RUN`, `OPTIMIZATION_CANDIDATE`, `AI_CFO_RUN` 추가
7. 자연어 구조화 테이블을 MVP에서 제외
8. `PASSWORD_RESET_TOKEN` 추가
9. PostgreSQL 문법과 타입 통일

가장 중요한 것은 1번이다. 카드 구조를 먼저 확정해야 `CARD-02`, `CARD-03`, `CARD-06`, `CARD-07`, `SCN-03`, `SIM-02` API를 정확하게 수정할 수 있다.
