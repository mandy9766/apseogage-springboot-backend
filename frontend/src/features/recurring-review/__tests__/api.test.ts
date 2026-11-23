import { afterEach, expect, it, vi } from 'vitest'
import { recurringReviewApi as api } from '../api'
import { setUnauthorizedRetry } from '@/shared/api/client'
const scope = { businessId: 'biz_1', storeId: 'str_2', contextKey: 'usr_1' }
afterEach(() => {
  vi.unstubAllGlobals()
  setUnauthorizedRetry(null)
})
it('공개 경로·상태·페이지와 AbortSignal을 사용한다', async () => {
  const fetcher = vi.fn().mockResolvedValue(Response.json({ content: [], page: { totalPages: 0 } }))
  vi.stubGlobal('fetch', fetcher)
  const signal = new AbortController().signal
  await api.list(scope, 2, 'EXCLUDED', signal)
  expect(fetcher).toHaveBeenCalledWith(
    '/api/v1/businesses/biz_1/stores/str_2/recurring-candidates?page=2&size=20&status=EXCLUDED',
    expect.objectContaining({ signal }),
  )
})
it('일괄 요청에 멱등키와 중복 제거한 후보만 전달한다', async () => {
  const fetcher = vi.fn().mockResolvedValue(Response.json({}))
  vi.stubGlobal('fetch', fetcher)
  await api.bulk(scope, ['rp_1', 'rp_1'], 'CONFIRMED', 'key')
  const init = fetcher.mock.calls[0]![1] as RequestInit
  expect(new Headers(init.headers).get('Idempotency-Key')).toBe('key')
  expect(JSON.parse(init.body as string)).toEqual({ candidateIds: ['rp_1'], status: 'CONFIRMED' })
})
it('일괄 0건·101건과 잘못된 식별자는 전송하지 않는다', async () => {
  const fetcher = vi.fn()
  vi.stubGlobal('fetch', fetcher)
  for (const ids of [[], Array.from({ length: 101 }, (_, i) => `rp_${i}`), ['wrong']])
    await expect(api.bulk(scope, ids, 'CONFIRMED', 'key')).rejects.toThrow()
  expect(fetcher).not.toHaveBeenCalled()
})
it('일괄 100건은 허용한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({})))
  await expect(
    api.bulk(
      scope,
      Array.from({ length: 100 }, (_, i) => `rp_${i}`),
      'CONFIRMED',
      'key',
    ),
  ).resolves.toEqual({})
})
it('변경 요청의 401을 자동 재전송하지 않는다', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValue(Response.json({ code: 'UNAUTHORIZED', message: 'login' }, { status: 401 }))
  const refresh = vi.fn().mockResolvedValue(true)
  setUnauthorizedRetry(refresh)
  vi.stubGlobal('fetch', fetcher)
  await expect(api.decide(scope, 'rp_1', { status: 'EXCLUDED' })).rejects.toThrow()
  expect(refresh).not.toHaveBeenCalled()
  expect(fetcher).toHaveBeenCalledTimes(1)
})
it('표현할 수 없는 금액을 반올림해서 화면에 내리지 않는다', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValue(
        Response.json({
          content: [
            {
              suggestedCategory: 'RENT',
              averageAmount: 9007199254740992,
              evidenceTransactions: [],
            },
          ],
          page: { totalPages: 1 },
        }),
      ),
  )
  await expect(api.list(scope, 0, '', new AbortController().signal)).rejects.toThrow('응답 형식')
})
const responseCandidate = {
  candidateId: 'rp_1',
  status: 'DETECTED',
  suggestedCategory: 'RENT',
  averageAmount: 12000,
  needsReview: true,
  frequency: { type: 'MONTHLY' },
  occurrenceCount: 3,
  evidenceTransactions: [],
}
it('서버의 0·null·누락 분류 신뢰도를 각각 그대로 보존한다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json({
        content: [
          {
            ...responseCandidate,
            candidateId: 'rp_1',
            classificationSource: 'AI_INTERPRETED',
            categoryConfidence: 0,
          },
          {
            ...responseCandidate,
            candidateId: 'rp_2',
            classificationSource: 'USER_INPUT',
            categoryConfidence: null,
          },
          { ...responseCandidate, candidateId: 'rp_3' },
        ],
        page: { totalPages: 1 },
      }),
    ),
  )
  const rows = (await api.list(scope, 0, '', new AbortController().signal)).content
  expect(rows[0]?.classificationSource).toBe('AI_INTERPRETED')
  expect(rows[0]?.categoryConfidence).toBe(0)
  expect(rows[1]?.categoryConfidence).toBeNull()
  expect(rows[2]).not.toHaveProperty('categoryConfidence')
})
it.each([
  { classificationSource: 'AI_INTERPRETED', categoryConfidence: -0.1 },
  { classificationSource: 'AI_INTERPRETED', categoryConfidence: 1.1 },
  { classificationSource: 'AI_INTERPRETED', categoryConfidence: '0.78' },
  { classificationSource: 'UNKNOWN', categoryConfidence: 0.78 },
])(
  '유효하지 않은 분류 메타데이터 $classificationSource/$categoryConfidence를 거부한다',
  async (metadata) => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        Response.json({
          content: [{ ...responseCandidate, ...metadata }],
          page: { totalPages: 1 },
        }),
      ),
    )
    await expect(api.list(scope, 0, '', new AbortController().signal)).rejects.toThrow('응답 형식')
  },
)
