import { afterEach, describe, expect, it, vi } from 'vitest'
import { createCard10Classifier, createCard10Recommender } from '../api'

/**
 * CARD-10 추천 어댑터의 HTTP 경계.
 *
 * <p>여기서 고정하는 것은 둘이다 — <b>서버가 준 것을 버리지 않는가</b>,
 * <b>호출이 실패했을 때 흐름을 막지 않는가</b> (FR-AI-013). 둘 다 2026-09-16
 * 리뷰가 실제 실행으로 찾은 유실이라 테스트로 박는다.
 */
const context = { businessId: 'biz_1', storeId: 'str_1', twinVersion: 14 }

const suggestionBody = {
  status: 'AVAILABLE',
  context: { twinVersion: 14, dataAsOf: '2026-09-08T10:00:00+09:00' },
  suggestions: [
    {
      suggestionId: 'suggestion_01',
      title: '업무 여력이 늘어요',
      reason: '주문을 처리할 사람이 늘어요',
      effectType: 'REVENUE_RATE_CHANGE',
      direction: 'INCREASE',
      rateBasis: 'BASELINE_REVENUE',
      // 공개 응답 모양이다. AI 가 고르는 내부 키(STORE_TWIN:…)가 아니라
      // 서버 SourceRefs.of 가 바꿔 내보내는 PRESET / STORE / GENERAL 이다.
      sourceRefs: [
        { type: 'PRESET', referenceId: null, label: '고른 카드의 일반적 가설', asOf: null },
        {
          type: 'STORE',
          referenceId: 'HAS_SETTLEMENT_FLOW',
          label: '이 가게의 카드·배달 정산 흐름',
          asOf: '2026-09-08T10:00:00+09:00',
        },
      ],
      limitations: ['추정이며 보장이 아니에요'],
    },
  ],
  limitations: ['입력 전 안내예요'],
}

const call = () =>
  createCard10Recommender(context)({ presetId: 'hire-staff', directEffects: [], signal: new AbortController().signal })

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('서버가 준 것을 버리지 않는다', () => {
  it('승인된 suggestions에서 직접 카드의 효과 유형을 분류한다', async () => {
    const body = {
      ...suggestionBody,
      suggestions: [{ ...suggestionBody.suggestions[0], effectType: 'ONE_TIME_EXPENSE' }],
    }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(body)))

    const result = await createCard10Classifier(context)({
      title: '커피머신 교체',
      signal: new AbortController().signal,
    })

    expect(result).toMatchObject({ category: 'FACILITY', effectType: 'ONE_TIME_EXPENSE' })
  })

  it('수치 비율 제안은 금액 적용 방식으로 오인하지 않는다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(suggestionBody)))

    const result = await createCard10Classifier(context)({
      title: '광고 집행',
      signal: new AbortController().signal,
    })

    expect(result).toMatchObject({ category: 'MARKETING', effectType: 'RECURRING_EXPENSE' })
  })

  it('출처를 그대로 옮긴다 — 화면이 매장 근거와 일반 가설을 구분한다 (BR-042)', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(suggestionBody)))

    const result = await call()

    expect(result?.suggestions[0]?.sourceRefs).toEqual([
      { type: 'PRESET', referenceId: null, label: '고른 카드의 일반적 가설', asOf: null },
      {
        type: 'STORE',
        referenceId: 'HAS_SETTLEMENT_FLOW',
        label: '이 가게의 카드·배달 정산 흐름',
        asOf: '2026-09-08T10:00:00+09:00',
      },
    ])
  })

  it('출처가 없으면 빈 배열이다 — undefined 로 새지 않는다', async () => {
    const body = {
      ...suggestionBody,
      suggestions: [{ ...suggestionBody.suggestions[0], sourceRefs: undefined }],
    }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(body)))

    const result = await call()

    expect(result?.suggestions[0]?.sourceRefs).toEqual([])
  })

  it('매장 근거가 아니면 시점이 없다 — 일반 가설에 조회 시각을 붙이지 않는다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(suggestionBody)))

    const refs = (await call())?.suggestions[0]?.sourceRefs ?? []

    expect(refs.filter((r) => r.type !== 'STORE').map((r) => r.asOf)).toEqual([null])
  })

  it('근거 시점과 한계를 함께 옮긴다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(suggestionBody)))

    const result = await call()

    expect(result?.available).toBe(true)
    expect(result?.basis).toEqual({ twinVersion: 14, dataAsOf: '2026-09-08T10:00:00+09:00' })
    expect(result?.limitations).toEqual(['입력 전 안내예요'])
  })

  it('context 가 없으면 basis 는 null 이다 — 요청의 twinVersion 을 채우지 않는다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        Response.json({ status: 'UNAVAILABLE', suggestions: [], limitations: ['확인 못 했어요'] }),
      ),
    )

    const result = await call()

    expect(result?.available).toBe(false)
    expect(result?.basis).toBeNull()
  })
})

describe('호출이 실패해도 흐름을 막지 않는다 (FR-AI-013)', () => {
  it('네트워크 연결 실패는 null 이다 — fetch 는 TypeError 로 거부한다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))

    await expect(call()).resolves.toBeNull()
  })

  it('서버 오류 응답도 null 이다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        Response.json({ code: 'SERVICE_UNAVAILABLE', message: '일시 중단' }, { status: 503 }),
      ),
    )

    await expect(call()).resolves.toBeNull()
  })

  it('취소는 그대로 던진다 — 늦은 응답 폐기와 구분해야 한다', async () => {
    const abort = new DOMException('The operation was aborted.', 'AbortError')
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(abort))

    await expect(call()).rejects.toBe(abort)
  })

  it('우리 쪽 결함은 삼키지 않는다', async () => {
    const bug = new RangeError('경계를 벗어났다')
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(bug))

    await expect(call()).rejects.toBe(bug)
  })
})
