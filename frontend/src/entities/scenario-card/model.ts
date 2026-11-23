/**
 * 시나리오 카드 프리셋의 FE 내부 표시 모델.
 *
 * HTTP DTO 가 아니다 — `CARD-01~03` 은 REVIEW 상태이고, 실제 연동 시 승인된 계약과
 * 어댑터에서 대응한다 (docs/specs/2026-09-08-card-library-fe012.md §핵심 설계 3).
 * 다만 **어휘는 계약 것을 그대로 쓴다** — docs/api-spec/card-effect.md 의 effectType ·
 * valueUnit · direction · recurrence · paymentTerms, docs/api-spec/endpoints/card.md 의
 * category · kind · scheduleSchema, docs/api-spec/endpoints/biz.md 의 industry.
 * 카드는 이름이 아니라 `presetId` 로 구분한다. 동일 이름 카드가 여럿일 수 있다.
 */

/** biz.md · store.md 의 업종 Enum. */
export type Industry = 'CAFE' | 'RESTAURANT' | 'BAKERY' | 'BAR' | 'OTHER'

/** CARD-01 Query `category` 의 Enum. `ALL` 은 필터 값이지 카드 값이 아니다. */
export type CardCategoryCode =
  'STAFF' | 'FACILITY' | 'MARKETING' | 'FINANCE' | 'OPERATION' | 'EXTERNAL'

export interface CardCategory {
  code: CardCategoryCode
  /** 화면 표시 이름. 프로토타입 6분류 이름을 그대로 쓴다. */
  label: string
  icon: string
}

/** CARD-02 `kind`. 외부 충격은 사용자의 결정이 아니다. */
export type CardKind = 'DECISION' | 'SHOCK'

/**
 * card-effect.md `effectType`. 계약은 "…등 프리셋 Schema 의 유형" 으로 열어 두었다.
 * `RECURRING_INCOME`(실제 매출 유입) · `SETTLEMENT_DELAY` 는 프로토타입 카드를 옮기는 데 필요해
 * 프리셋 Schema 로 정의한 값이며, CARD-01 승인 때 확정한다. 비용 절감은 여기 속하지 않는다.
 */
export type EffectType =
  | 'ONE_TIME_EXPENSE'
  | 'RECURRING_EXPENSE'
  | 'ONE_TIME_INCOME'
  | 'RECURRING_INCOME'
  | 'REVENUE_RATE_CHANGE'
  | 'EXPENSE_RATE_CHANGE'
  | 'SETTLEMENT_DELAY'

/** card-effect.md `valueUnit`. RATE_POINT 는 고급 계약이라 프리셋에 쓰지 않는다. */
export type ValueUnit = 'KRW' | 'RATE' | 'DAY'

/** card-effect.md `direction`. 숫자 자체는 양수이고 증감은 여기서 표현한다. */
export type EffectDirection = 'INCREASE' | 'DECREASE'

/** card-effect.md `recurrence`. WEEKLY 는 프리셋에 쓰지 않는다. */
export type Recurrence = 'NONE' | 'MONTHLY'

export type RateBasis = 'BASELINE_REVENUE' | 'BASELINE_OPERATING_EXPENSE'

/**
 * card-effect.md `paymentTerms`. 금액 유출만 쓴다.
 * 일시불은 `installmentMonths=1`, 분할은 `>=2`. `upfrontRate` 는 이번 UI 에서 0 고정이다
 * (2026-09-10 결정 — 개월 수만 받는다).
 */
export interface PaymentTerms {
  mode: 'LUMP_SUM' | 'INSTALLMENT'
  installmentMonths: number
  upfrontRate: 0
}

export interface DirectInputSchema {
  effectType: EffectType
  /**
   * 대상 값의 증감 (card-effect.md). 숫자 자체는 양수다.
   * 비용 절감은 수입이 아니라 **`RECURRING_EXPENSE` + `DECREASE`** 다 — 수입 증가와 비용 절감을
   * 섞지 않는다 (2026-09-10 결정).
   */
  direction: EffectDirection
  valueUnit: ValueUnit
  amountBasis: 'PER_EXECUTION'
  /** 금액을 요구하지 않는 프리셋은 false 다. */
  required: boolean
  min: number
  max: number
  /** 사용자가 넣기 전에는 값이 없다. `null` 이며 `0` 이 아니다 (CARD-01 구현 메모). */
  defaultValue: null
  /**
   * 표시용 예시. KRW 는 정수 원 절댓값, DAY 는 일수. **확인 없이 확정값으로 쓰지 않는다.**
   * 방향은 `effectType` 이 정한다 — 부호를 넣지 않는다.
   */
  exampleValue: number | null
}

/** CARD-01 `effectSchemas[]`. 사용자가 추가할 수 있는 효과의 입력 Schema 다. */
export interface EffectSchema {
  effectRole: 'DIRECT' | 'BUTTERFLY'
  effectType: EffectType
  required: boolean
  valueModes: readonly ['DIRECT']
  valueUnit: ValueUnit
  rateBasis: RateBasis | null
}

/** CARD-01 `scheduleSchema`. 실행 방식과 회차 길이 범위. */
export interface ScheduleSchema {
  modes: readonly ('USER_SELECTED' | 'AUTO_PLACED')[]
  nonContiguousAllowed: boolean
  runDurationMonths: { min: number; max: number }
}

export interface CardPreset {
  presetId: string
  title: string
  icon: string
  category: CardCategoryCode
  kind: CardKind
  /** 이 카드를 보여줄 업종. `ALL` 은 공통 카드다 (FR-SCN-025 — 업종이 없어도 공통 흐름은 동작). */
  industries: readonly Industry[] | 'ALL'
  directInputSchema: DirectInputSchema
  effectSchemas: readonly EffectSchema[]
  scheduleSchema: ScheduleSchema
  /** 프로토타입 카드의 효과 문구. 표시 전용이며 계산에 쓰지 않는다. */
  exampleEffectLabel: string
  relatedPresetIds: readonly string[]
  conflictPresetIds: readonly string[]
  /** 프로토타입 표기와 계약이 어긋나 CARD-01 승인 때 확인할 항목. */
  contractNote: string | null
}
