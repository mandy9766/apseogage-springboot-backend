import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { CardRecommender } from '../model'
import type { EffectSuggestion, RecommendationResult } from '../recommendation'
import { useRecommendation } from '../useRecommendation'

const context = { businessId: 'biz_1', storeId: 'store_1', twinVersion: 14 }

const suggestion = (title: string): EffectSuggestion => ({
  suggestionId: `sug_${title}`,
  title,
  reason: '이유',
  effectType: 'REVENUE_RATE_CHANGE',
  direction: 'INCREASE',
  rateBasis: 'BASELINE_REVENUE',
  sourceRefs: [{ type: 'STORE', referenceId: 'HAS_SETTLEMENT_FLOW', label: null, asOf: null }],
  limitations: [],
})

const answer = (over: Partial<RecommendationResult> = {}): RecommendationResult => ({
  available: true,
  basis: { twinVersion: 14, dataAsOf: '2026-09-17' },
  suggestions: [suggestion('배달 매출이 생겨요')],
  limitations: [],
  ...over,
})

const render = (props: Partial<Parameters<typeof useRecommendation>[0]> = {}) =>
  renderHook((p: Parameters<typeof useRecommendation>[0]) => useRecommendation(p), {
    initialProps: { context, title: '배달앱 입점', directEffects: [], ...props },
  })

describe('문맥이 없으면 호출을 만들지 않는다', () => {
  it('businessId 가 비면 비가용이다 — 빈 경로를 서버에 묻지 않는다', () => {
    const { result } = render({ context: { businessId: '', storeId: 's', twinVersion: 1 } })
    expect(result.current.unavailable).toBe(true)
  })

  it('twinVersion 이 없으면 비가용이다', () => {
    const { result } = render({ context: { businessId: 'b', storeId: 's' } as never })
    expect(result.current.unavailable).toBe(true)
  })

  it('문맥이 갖춰지면 비가용이 아니다', () => {
    expect(render().result.current.unavailable).toBe(false)
  })

  it('어댑터를 직접 주면 문맥이 없어도 비가용이 아니다', () => {
    const recommender: CardRecommender = async () => answer()
    expect(render({ context: null, recommender }).result.current.unavailable).toBe(false)
  })
})

describe('응답을 상태로 옮긴다', () => {
  it('추천을 받으면 AVAILABLE 과 근거 시점을 채운다', async () => {
    const recommender: CardRecommender = async () => answer()
    const { result } = render({ recommender })
    await act(async () => { await result.current.request() })
    expect(result.current.state.status).toBe('AVAILABLE')
    expect(result.current.state.basis).toEqual({ twinVersion: 14, dataAsOf: '2026-09-17' })
  })

  it('기준은 확인됐고 AI 만 실패하면 UNAVAILABLE_AI 다', async () => {
    const recommender: CardRecommender = async () => answer({ available: false, suggestions: [] })
    const { result } = render({ recommender })
    await act(async () => { await result.current.request() })
    expect(result.current.state.status).toBe('UNAVAILABLE_AI')
  })

  it('기준 자체를 확인하지 못하면 UNAVAILABLE_BASIS 다', async () => {
    const recommender: CardRecommender = async () => null
    const { result } = render({ recommender })
    await act(async () => { await result.current.request() })
    expect(result.current.state.status).toBe('UNAVAILABLE_BASIS')
    expect(result.current.state.basis).toBeNull()
  })

  it('프리셋이면 presetId 로, 아니면 제목으로 묻는다', async () => {
    const recommender = vi.fn<CardRecommender>(async () => answer())
    const { result, rerender } = render({ recommender, presetId: 'preset_delivery' })
    await act(async () => { await result.current.request() })
    expect(recommender.mock.lastCall?.[0]).toMatchObject({ presetId: 'preset_delivery', customTitle: null })

    rerender({ context, recommender, title: '내가 만든 카드', directEffects: [], presetId: null })
    await act(async () => { await result.current.request() })
    expect(recommender.mock.lastCall?.[0]).toMatchObject({ presetId: null, customTitle: '내가 만든 카드' })
  })
})

describe('요청 컨텍스트가 바뀌면 이전 추천은 STALE 이다 (FR-SCN-016)', () => {
  it('twinVersion 이 바뀌면 STALE 로 내리고 추천은 남긴다', async () => {
    const recommender: CardRecommender = async () => answer()
    const { result, rerender } = render({ recommender })
    await act(async () => { await result.current.request() })
    expect(result.current.state.status).toBe('AVAILABLE')

    rerender({ context: { ...context, twinVersion: 15 }, recommender, title: '배달앱 입점', directEffects: [] })
    await waitFor(() => expect(result.current.state.status).toBe('STALE'))
    // 지우지 않는다 — 비면 무엇을 보고 있었는지 잃는다.
    expect(result.current.state.suggestions).toHaveLength(1)
  })

  it('같은 컨텍스트로 다시 그리면 STALE 이 되지 않는다', async () => {
    const recommender: CardRecommender = async () => answer()
    const { result, rerender } = render({ recommender })
    await act(async () => { await result.current.request() })
    rerender({ context: { ...context }, recommender, title: '배달앱 입점', directEffects: [] })
    expect(result.current.state.status).toBe('AVAILABLE')
  })
})

describe('늦은 응답을 버린다', () => {
  it('두 번째 요청이 끝난 뒤 도착한 첫 응답은 반영하지 않는다', async () => {
    let releaseFirst: (value: RecommendationResult) => void = () => {}
    const first = new Promise<RecommendationResult>((resolve) => { releaseFirst = resolve })
    const recommender = vi
      .fn<CardRecommender>()
      .mockImplementationOnce(() => first)
      .mockImplementationOnce(async () => answer({ suggestions: [suggestion('두 번째')] }))

    const { result } = render({ recommender })
    act(() => { void result.current.request() })
    await act(async () => { await result.current.request() })
    expect(result.current.state.suggestions.map((s) => s.title)).toEqual(['두 번째'])

    await act(async () => {
      releaseFirst(answer({ suggestions: [suggestion('첫 번째')] }))
      await first
    })
    expect(result.current.state.suggestions.map((s) => s.title)).toEqual(['두 번째'])
  })
})

describe('매장이 바뀌면 이전 결과는 내 것이 아니다', () => {
  it('다른 매장으로 바뀌면 추천을 비운다 — STALE 로 남기지 않는다', async () => {
    const recommender: CardRecommender = async () => answer()
    const { result, rerender } = render({ recommender })
    await act(async () => { await result.current.request() })
    expect(result.current.state.status).toBe('AVAILABLE')

    // 카드·효과·twinVersion 은 같고 매장만 다르다 — RecommendationKey 로는 구분되지 않는다.
    rerender({ context: { ...context, storeId: 'store_2' }, recommender, title: '배달앱 입점', directEffects: [] })
    await waitFor(() => expect(result.current.state.status).toBe('IDLE'))
    expect(result.current.state.suggestions).toEqual([])
  })

  it('사업장이 바뀌어도 비운다', async () => {
    const recommender: CardRecommender = async () => answer()
    const { result, rerender } = render({ recommender })
    await act(async () => { await result.current.request() })

    rerender({ context: { ...context, businessId: 'biz_2' }, recommender, title: '배달앱 입점', directEffects: [] })
    await waitFor(() => expect(result.current.state.status).toBe('IDLE'))
  })

  it('진행 중이던 이전 매장 요청은 끊어 반영하지 않는다', async () => {
    let release: (value: RecommendationResult) => void = () => {}
    const slow = new Promise<RecommendationResult>((resolve) => { release = resolve })
    const recommender = vi.fn<CardRecommender>().mockImplementation(() => slow)

    const { result, rerender } = render({ recommender })
    act(() => { void result.current.request() })
    expect(result.current.state.status).toBe('REQUESTING')

    rerender({ context: { ...context, storeId: 'store_2' }, recommender, title: '배달앱 입점', directEffects: [] })
    await waitFor(() => expect(result.current.state.status).toBe('IDLE'))

    await act(async () => { release(answer()); await slow })
    // 늦게 도착한 이전 매장 응답이 붙으면 안 된다.
    expect(result.current.state.status).toBe('IDLE')
    expect(result.current.state.suggestions).toEqual([])
  })
})
