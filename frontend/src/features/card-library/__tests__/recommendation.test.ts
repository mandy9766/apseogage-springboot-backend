import { describe, expect, it } from 'vitest'
import {
  IDLE_RECOMMENDATION,
  beginRecommendation,
  draftFromSuggestion,
  invalidateRecommendation,
  resolveRecommendation,
  sameKey,
  suggestionTone,
} from '../recommendation'
import type {
  EffectSuggestion,
  RecommendationKey,
  RecommendationResult,
} from '../recommendation'

const key = (over: Partial<RecommendationKey> = {}): RecommendationKey => ({
  card: 'hire-staff',
  effects: [],
  twinVersion: 14,
  ...over,
})

const suggestion = (over: Partial<EffectSuggestion> = {}): EffectSuggestion => ({
  suggestionId: 'suggestion_01',
  title: '업무 여력이 늘어요',
  reason: '주문을 처리할 사람이 늘어 대기 시간이 줄어들 수 있어요',
  effectType: 'REVENUE_RATE_CHANGE',
  direction: 'INCREASE',
  rateBasis: 'BASELINE_REVENUE',
  sourceRefs: [
    { type: 'PRESET', referenceId: null, label: '고른 카드의 일반적 가설', asOf: null },
  ],
  limitations: ['추정이며 보장이 아니에요'],
  ...over,
})

const available = (over: Partial<RecommendationResult> = {}): RecommendationResult => ({
  available: true,
  basis: { twinVersion: 14, dataAsOf: '2026-09-08T10:00:00+09:00' },
  suggestions: [suggestion()],
  limitations: ['입력 전 안내이며 금융 예측 결과가 아니에요'],
  ...over,
})

describe('요청 컨텍스트 — 카드·효과·twinVersion 셋이다', () => {
  it('셋이 모두 같아야 같은 컨텍스트다', () => {
    expect(sameKey(key(), key())).toBe(true)
    expect(sameKey(key(), key({ card: 'run-ads' }))).toBe(false)
    expect(sameKey(key(), key({ twinVersion: 15 }))).toBe(false)
    expect(sameKey(key(), key({ effects: ['RECURRING_EXPENSE:INCREASE'] }))).toBe(false)
  })

  it('효과는 순서까지 본다 — 순서가 달라도 추천 근거가 달라진다', () => {
    const a = key({ effects: ['A', 'B'] })
    const b = key({ effects: ['B', 'A'] })

    expect(sameKey(a, b)).toBe(false)
  })

  it('null 끼리는 같고, 한쪽만 null 이면 다르다', () => {
    expect(sameKey(null, null)).toBe(true)
    expect(sameKey(null, key())).toBe(false)
  })
})

describe('늦은 응답 폐기 (CARD-10 §4)', () => {
  it('진행 중인 요청의 응답만 반영한다', () => {
    const requesting = beginRecommendation(IDLE_RECOMMENDATION, key(), 1)
    const resolved = resolveRecommendation(requesting, 1, available())

    expect(resolved.status).toBe('AVAILABLE')
    expect(resolved.suggestions).toHaveLength(1)
  })

  it('다른 requestId 의 응답은 버린다', () => {
    const requesting = beginRecommendation(IDLE_RECOMMENDATION, key(), 2)
    const resolved = resolveRecommendation(requesting, 1, available())

    expect(resolved).toBe(requesting)
  })

  it('이미 끝난 상태에는 반영하지 않는다 — 두 번 도착해도 한 번만 쓴다', () => {
    const done = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      available(),
    )
    const again = resolveRecommendation(done, 1, available({ suggestions: [] }))

    expect(again).toBe(done)
  })

  it('컨텍스트가 바뀌면 STALE 이고 진행 중이던 응답은 버려진다', () => {
    const requesting = beginRecommendation(IDLE_RECOMMENDATION, key(), 1)
    const stale = invalidateRecommendation(requesting, key({ twinVersion: 15 }))

    expect(stale.status).toBe('STALE')
    expect(resolveRecommendation(stale, 1, available())).toBe(stale)
  })

  it('효과를 하나 더해도 STALE 이다 — 제목만 보지 않는다', () => {
    const requesting = beginRecommendation(IDLE_RECOMMENDATION, key(), 1)
    const stale = invalidateRecommendation(
      requesting,
      key({ effects: ['RECURRING_EXPENSE:INCREASE'] }),
    )

    expect(stale.status).toBe('STALE')
  })

  it('STALE 은 이전 추천을 흐리게 남긴다 — 화면이 갑자기 비지 않는다', () => {
    const done = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      available(),
    )
    const stale = invalidateRecommendation(done, key({ twinVersion: 15 }))

    expect(stale.status).toBe('STALE')
    expect(stale.suggestions).toHaveLength(1)
  })

  it('컨텍스트가 그대로면 STALE 로 만들지 않는다', () => {
    const requesting = beginRecommendation(IDLE_RECOMMENDATION, key(), 1)

    expect(invalidateRecommendation(requesting, key())).toBe(requesting)
  })

  it('IDLE 은 무효화 대상이 아니다', () => {
    expect(invalidateRecommendation(IDLE_RECOMMENDATION, key())).toBe(IDLE_RECOMMENDATION)
  })
})

describe('UNAVAILABLE 두 경우를 basis 가 가른다', () => {
  it('근거 시점이 있으면 AI 만 실패한 것이다', () => {
    const resolved = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      available({ available: false, suggestions: [] }),
    )

    expect(resolved.status).toBe('UNAVAILABLE_AI')
    expect(resolved.basis).not.toBeNull()
  })

  it('근거 시점이 없으면 매장 기준 자체를 확인하지 못한 것이다', () => {
    const resolved = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      available({ available: false, basis: null, suggestions: [] }),
    )

    expect(resolved.status).toBe('UNAVAILABLE_BASIS')
    expect(resolved.basis).toBeNull()
  })

  it('AVAILABLE 인데 추천이 비면 비가용으로 다룬다 — 빈 목록을 결과로 보여주지 않는다', () => {
    const resolved = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      available({ suggestions: [] }),
    )

    expect(resolved.status).toBe('UNAVAILABLE_AI')
  })

  it('호출 자체가 실패하면 기준 미확인이다 — 근거 시점을 알 수 없다', () => {
    const resolved = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key(), 1),
      1,
      null,
    )

    expect(resolved.status).toBe('UNAVAILABLE_BASIS')
    expect(resolved.basis).toBeNull()
  })

  it('요청의 twinVersion 을 근거 시점으로 채우지 않는다', () => {
    const resolved = resolveRecommendation(
      beginRecommendation(IDLE_RECOMMENDATION, key({ twinVersion: 14 }), 1),
      1,
      available({ available: false, basis: null, suggestions: [] }),
    )

    expect(resolved.basis).toBeNull()
  })
})

describe('추천을 고르면 값이 빈 효과 폼 초안이 된다', () => {
  const draft = draftFromSuggestion(suggestion())

  it('값과 기간은 비어 있다 — null 은 미입력이며 0 이 아니다 (FR-SCN-014)', () => {
    expect(draft.amountWon).toBeNull()
    expect(draft.durationMonths).toBeNull()
  })

  it('유형·방향·분모는 제안을 초안으로 싣는다', () => {
    expect(draft.effectType).toBe('REVENUE_RATE_CHANGE')
    expect(draft.direction).toBe('INCREASE')
    expect(draft.rateBasis).toBe('BASELINE_REVENUE')
  })

  it('고르는 것만으로 확정되지 않는다 (CARD-10 §4)', () => {
    expect(draft.confirmedByUser).toBe(false)
  })

  it('어느 추천에서 왔는지 남긴다 — 화면이 근거 문구를 다시 찾는다', () => {
    expect(draft.suggestionId).toBe('suggestion_01')
  })

  it('출처는 추천에 남아 있다 — 화면이 근거를 구분해 보여준다 (BR-042)', () => {
    expect(suggestion().sourceRefs).toEqual([
      { type: 'PRESET', referenceId: null, label: '고른 카드의 일반적 가설', asOf: null },
    ])
  })

  it('비율이 아닌 효과는 분모가 없다', () => {
    const lump = draftFromSuggestion(
      suggestion({ effectType: 'ONE_TIME_EXPENSE', rateBasis: null }),
    )

    expect(lump.rateBasis).toBeNull()
    expect(lump.amountWon).toBeNull()
  })
})

describe('추천 칩 부호 — 두 모달이 같은 식을 쓴다', () => {
  const tone = (effectType: string, direction: 'INCREASE' | 'DECREASE') =>
    suggestionTone({ effectType, direction } as Pick<EffectSuggestion, 'effectType' | 'direction'>)

  it('매출·수입이 늘면 좋은 쪽이다', () => {
    expect(tone('REVENUE_RATE_CHANGE', 'INCREASE')).toBe('up')
    expect(tone('RECURRING_INCOME', 'INCREASE')).toBe('up')
  })

  it('지출이 줄면 좋은 쪽이다 — 종류만 보면 주의로 잘못 보인다', () => {
    expect(tone('EXPENSE_RATE_CHANGE', 'DECREASE')).toBe('up')
  })

  it('지출이 늘거나 수입이 줄면 주의할 쪽이다', () => {
    expect(tone('RECURRING_EXPENSE', 'INCREASE')).toBe('down')
    expect(tone('RECURRING_INCOME', 'DECREASE')).toBe('down')
    expect(tone('REVENUE_RATE_CHANGE', 'DECREASE')).toBe('down')
  })
})
