/**
 * 카드 나비효과 정성 추천 — 요청 컨텍스트와 늦은 응답 폐기를 가진 순수 상태 기계.
 *
 * `classification.ts` 와 같은 모양이지만 다루는 것이 다르다. 저쪽은 사용자 정의 카드의
 * **분류**(CARD-10 `classification`, 2026-09-10 제안·미승인)를 추정하고, 이쪽은 계약이
 * 승인한 **`suggestions`** 를 다룬다. 서버가 실제로 내는 것은 이쪽이다.
 *
 * `IDLE → REQUESTING → AVAILABLE | UNAVAILABLE_AI | UNAVAILABLE_BASIS`,
 * 요청 컨텍스트가 바뀌면 `STALE`.
 *
 * CARD-10 §4 가 "결과가 도착하기 전에 카드 입력이 바뀌면 요청 컨텍스트가 다른 응답을
 * 폐기한다" 고 요구한다. **여기서 컨텍스트는 카드·효과·`twinVersion` 셋이다** — 제목만
 * 보는 `classification` 과 다르다. 효과를 하나 추가하면 추천 근거가 달라지고,
 * `twinVersion` 이 바뀌면 근거 시점이 달라진다.
 *
 * AI 가 없어도 흐름은 멈추지 않는다 (FR-AI-013). 추천이 없으면 사용자가 직접 카드를
 * 고르고 값을 입력하는 경로가 그대로 남는다.
 */
import type { EffectDirection, EffectType } from '@/entities/scenario-card'

/**
 * 추천 하나. **수치 필드가 없다** — 값·기간은 사용자가 효과 폼에서 입력한다 (FR-SCN-014).
 *
 * `effectType`·`direction`·`rateBasis` 는 확정이 아니라 <b>후보</b>다.
 */
export interface EffectSuggestion {
  suggestionId: string
  title: string
  reason: string
  effectType: EffectType
  direction: EffectDirection
  /** 비율 효과의 분모 후보. 비율이 아닌 효과는 `null`. */
  rateBasis: string | null
  /**
   * 이 추천이 무엇에 기댔는지. **서버가 조립한다** (`BR-042`) — AI 는 키를 고르기만 한다.
   *
   * <p>화면이 프리셋 가설·매장 데이터·일반 가설을 구분해 보여주는 근거다. 버리면
   * "우리 가게 데이터를 봤다" 와 "일반적으로 그렇다" 가 같아 보인다.
   */
  sourceRefs: readonly SourceRef[]
  limitations: readonly string[]
}

/**
 * 공개 출처 종류. **AI 가 고르는 내부 키가 아니다.**
 *
 * <p>모델은 `PRESET` · `GENERAL_HYPOTHESIS` · `STORE_TWIN:<관찰 사실>` 중에서 고르지만,
 * 그것은 서버 안에서만 쓰는 키다. 서버가 그 키를 여기 세 값으로 바꿔 내보낸다 —
 * `SourceRefs.of` 가 그 변환이고 세 값 외에는 나오지 않는다.
 *
 * <p>둘을 혼동하면 화면이 출처별 분기를 내부 키로 써서 어느 갈래에도 걸리지 않는다.
 * 갈라지면 `SourceRefTypeContractTest` 가 잡는다 (2026-09-16 리뷰).
 */
export type SourceRefType = 'PRESET' | 'STORE' | 'GENERAL'

/**
 * 출처 종류의 화면 표기.
 *
 * 카드 추천 패널과 나비효과 모달이 **같은 말**을 써야 한다. 화면마다 다르게 부르면
 * "우리 가게 데이터를 봤다" 와 "일반적으로 그렇다" 의 구분이 화면마다 달라진다 (BR-042).
 */
export const SOURCE_LABELS: Record<SourceRefType, string> = {
  PRESET: '프리셋 가설',
  STORE: '내 가게 데이터',
  GENERAL: '일반 가설',
}

/**
 * 추천의 출처 하나. **서버가 조립한다** (`BR-042`).
 *
 * <p>`referenceId` 는 `STORE` 일 때만 있고, 값은 관찰 사실 키다
 * (`HAS_SETTLEMENT_FLOW` 등 — `STORE_TWIN:` 접두어는 서버 안에서 떨어진다).
 *
 * <p>`asOf` 도 `STORE` 일 때만 있다. 프리셋과 일반 가설은 Twin 시점과 무관하고,
 * 거기 조회 시각을 붙이면 관찰된 사실처럼 보인다.
 */
export interface SourceRef {
  type: SourceRefType
  referenceId: string | null
  label: string | null
  asOf: string | null
}

/** 응답 근거 시점. 매장 Twin 을 확인하지 못했으면 응답에 없다. */
export interface RecommendationBasis {
  twinVersion: number
  dataAsOf: string
}

/**
 * 요청 컨텍스트.
 *
 * <p>`card` 는 프리셋이면 `presetId`, 직접 입력이면 제목이다. `effects` 는 확인된 직접
 * 효과의 뜻을 순서대로 적은 것이며, 순서가 달라도 근거가 달라지므로 그대로 비교한다.
 */
export interface RecommendationKey {
  card: string
  effects: readonly string[]
  twinVersion: number
}

export type RecommendationStatus =
  | 'IDLE'
  | 'REQUESTING'
  | 'AVAILABLE'
  /** 매장 기준은 확인됐고 AI 만 실패했다. "잠시 후 다시" 를 안내할 수 있다. */
  | 'UNAVAILABLE_AI'
  /** 매장 기준 자체를 확인하지 못했다. "매장 연결을 확인하세요" 다. */
  | 'UNAVAILABLE_BASIS'
  | 'STALE'

export interface RecommendationState {
  status: RecommendationStatus
  /** 이 상태가 가리키는 요청 컨텍스트. */
  key: RecommendationKey | null
  /** 진행 중이거나 마지막으로 끝난 요청. `0` 은 요청한 적 없음. */
  requestId: number
  suggestions: readonly EffectSuggestion[]
  /** 확인된 근거 시점. 확인하지 못했으면 `null` — 요청의 `twinVersion` 을 대신 넣지 않는다. */
  basis: RecommendationBasis | null
  limitations: readonly string[]
}

export const IDLE_RECOMMENDATION: RecommendationState = {
  status: 'IDLE',
  key: null,
  requestId: 0,
  suggestions: [],
  basis: null,
  limitations: [],
}

/** 서버 응답 중 이 상태 기계가 읽는 부분. */
export interface RecommendationResult {
  available: boolean
  basis: RecommendationBasis | null
  suggestions: readonly EffectSuggestion[]
  limitations: readonly string[]
}

/**
 * 추천 칩이 좋은 쪽(`up`, +)인지 주의할 쪽(`down`, −)인지.
 *
 * <p>매출·수입이 늘거나 지출이 줄면 좋은 쪽이다. 문장이 아니라 종류와 방향으로 정한다.
 * 저장 초안 모달과 미리보기 모달이 **같은 식**을 쓴다 — 두 벌이면 같은 추천이 화면마다
 * 다른 부호로 보인다 (Spec 2026-09-27 butterfly-recommendation-stability).
 */
export const suggestionTone = (
  suggestion: Pick<EffectSuggestion, 'effectType' | 'direction'>,
): 'up' | 'down' =>
  (suggestion.effectType === 'REVENUE_RATE_CHANGE' || suggestion.effectType.endsWith('_INCOME')) ===
  (suggestion.direction === 'INCREASE')
    ? 'up'
    : 'down'

export const sameKey = (a: RecommendationKey | null, b: RecommendationKey | null): boolean => {
  if (a === null || b === null) return a === b
  return (
    a.card === b.card &&
    a.twinVersion === b.twinVersion &&
    a.effects.length === b.effects.length &&
    a.effects.every((effect, i) => effect === b.effects[i])
  )
}

/** 요청을 시작한다. `requestId` 는 호출자가 단조 증가로 발급한다. */
export const beginRecommendation = (
  state: RecommendationState,
  key: RecommendationKey,
  requestId: number,
): RecommendationState => ({ ...state, status: 'REQUESTING', key, requestId })

/**
 * 응답을 반영한다. 요청 컨텍스트가 다르면(다른 `requestId`, 이미 끝났거나 `STALE`) 버린다.
 *
 * <p>`available: false` 의 두 경우를 `basis` 로 가른다 — 있으면 매장 기준은 확인됐고 AI 만
 * 실패한 것이고, `null` 이면 기준 자체를 확인하지 못한 것이다. 화면은 둘에 다른 안내를 낸다.
 */
export function resolveRecommendation(
  state: RecommendationState,
  requestId: number,
  result: RecommendationResult | null,
): RecommendationState {
  if (state.status !== 'REQUESTING' || state.requestId !== requestId) return state

  // 호출 자체가 실패했다. 근거 시점을 알 수 없으므로 기준 미확인으로 다룬다.
  if (result === null) {
    return { ...state, status: 'UNAVAILABLE_BASIS', suggestions: [], basis: null }
  }

  if (!result.available || result.suggestions.length === 0) {
    return {
      ...state,
      status: result.basis ? 'UNAVAILABLE_AI' : 'UNAVAILABLE_BASIS',
      suggestions: [],
      basis: result.basis,
      limitations: result.limitations,
    }
  }

  return {
    ...state,
    status: 'AVAILABLE',
    suggestions: result.suggestions,
    basis: result.basis,
    limitations: result.limitations,
  }
}

/**
 * 요청 컨텍스트가 바뀌면 이전 추천은 `STALE` 이다. 진행 중이던 요청의 응답은 이제 버려진다.
 *
 * <p>추천을 지우지 않고 흐리게 남긴다 — 사용자가 효과를 하나 더한 순간 화면이 비면
 * 무엇을 보고 있었는지 잃는다.
 */
export function invalidateRecommendation(
  state: RecommendationState,
  key: RecommendationKey,
): RecommendationState {
  if (state.status === 'IDLE' || sameKey(state.key, key)) return state
  return { ...state, status: 'STALE', key }
}

/**
 * 고른 추천으로 효과 폼 초안을 만든다.
 *
 * <p><b>값과 기간은 비운다.</b> `amountWon`·`durationMonths` 가 `null` 인 것은 미입력이며
 * `0` 이 아니다. 추천은 입력 <b>전</b> 안내라 서버가 수치를 만들지 않았고, 여기서 채우면
 * 사용자가 확인하지 않은 값이 확정값이 된다.
 *
 * <p><b>`confirmedByUser` 는 `false` 다.</b> CARD-10 §4 — "추천 클릭만으로
 * `confirmedByUser=true` 를 만들지 않는다". 유형·방향·분모는 제안을 초안으로 싣되 사용자가
 * 폼에서 확인해야 CARD-02/03 으로 저장된다.
 */
export interface EffectFormDraft {
  effectType: EffectType
  direction: EffectDirection
  rateBasis: string | null
  /** 정수 원 절댓값. `null` 은 미입력이며 `0` 이 아니다. */
  amountWon: number | null
  durationMonths: number | null
  confirmedByUser: false
  /** 이 초안이 어느 추천에서 왔는지. 화면이 근거 문구를 다시 찾을 때 쓴다. */
  suggestionId: string
}

export const draftFromSuggestion = (suggestion: EffectSuggestion): EffectFormDraft => ({
  effectType: suggestion.effectType,
  direction: suggestion.direction,
  rateBasis: suggestion.rateBasis,
  amountWon: null,
  durationMonths: null,
  confirmedByUser: false,
  suggestionId: suggestion.suggestionId,
})
