import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { PrototypeResultReport } from '../index'

// Spec 2026-09-25-result-analysis-latest-saved F-3
const older = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEF1'
const newer = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEF2'
const row = (scenarioId: string, resultId: string, savedAt: string, status = 'SAVED') => ({
  scenarioId,
  name: '저장 계획',
  status,
  scenarioVersion: 3,
  active: status === 'ACTIVE',
  savedAt,
  savedEvaluation: { resultId, twinVersion: 2, minimumMonthEndBalance: 100, firstCashGapMonth: null },
  latestReevaluation: null,
  stale: false,
  lastReevaluatedAt: null,
  cardTimeline: [],
})
const page = (content: unknown[]) => ({
  content,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: Math.ceil(content.length / 20) },
})
function stub(active: unknown[], saved: unknown[]) {
  const fetcher = vi.fn((input: RequestInfo | URL) => {
    const url = String(input)
    if (url.endsWith('/businesses'))
      return Promise.resolve(
        Response.json({
          content: [{ businessId: 'biz_real', primaryStoreId: 'str_real', name: '실제 가게', role: 'OWNER' }],
        }),
      )
    if (url.includes('/scenarios?status=ACTIVE')) return Promise.resolve(Response.json(page(active)))
    if (url.includes('/scenarios?status=SAVED')) return Promise.resolve(Response.json(page(saved)))
    return Promise.resolve(Response.json({ code: 'RESULT_NOT_FOUND' }, { status: 404 }))
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
const called = (fetcher: ReturnType<typeof stub>, part: string) =>
  fetcher.mock.calls.some(([input]) => String(input).includes(part))
function show(props: Parameters<typeof PrototypeResultReport>[0], search = '') {
  window.history.replaceState(null, '', `/scenarios/result${search}`)
  return render(
    <AppProviders>
      <PrototypeResultReport {...props} />
    </AppProviders>,
  )
}
beforeEach(() => {
  useSession.getState().signIn(
    { accessToken: 't', refreshToken: 'r', user: { userId: 'usr_result', email: null, nickname: '사장님' } },
    false,
  )
  useSelectedBusiness.getState().select('biz_real')
})
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  localStorage.clear()
  window.history.replaceState(null, '', '/')
})

it('live에서 주소에 결과가 없으면 savedAt이 가장 늦은 계획의 저장 당시 결과를 띄운다', async () => {
  // 서버 순서(updated_at)와 저장 순서가 다르다 — 활성 계획이 먼저 오지만 더 나중에 저장한 SAVED가 있다
  const fetcher = stub(
    [row('scn_01JAV8Q3M7XKPZ9WY2RTBCDEF1', older, '2026-09-20T00:00:00Z', 'ACTIVE')],
    [row('scn_01JAV8Q3M7XKPZ9WY2RTBCDEF2', newer, '2026-09-25T00:00:00Z')],
  )
  show({ live: true })
  await waitFor(() => expect(called(fetcher, `/simulation-results/${newer}`)).toBe(true))
  expect(called(fetcher, `/simulation-results/${older}`)).toBe(false)
  expect(screen.queryByText(/화면 확인용 예시/)).not.toBeInTheDocument()
})

it('주소에 결과가 있으면 그 결과를 쓰고 히스토리를 읽지 않는다', async () => {
  const fetcher = stub([], [row('scn_01JAV8Q3M7XKPZ9WY2RTBCDEF2', newer, '2026-09-25T00:00:00Z')])
  show({ live: true }, `?resultId=${older}`)
  await waitFor(() => expect(called(fetcher, `/simulation-results/${older}`)).toBe(true))
  expect(called(fetcher, '/scenarios?status=')).toBe(false)
})

it('저장한 계획이 없으면 onEmpty를 부르고 샘플을 그리지 않는다', async () => {
  stub([], [])
  const onEmpty = vi.fn()
  show({ live: true, onEmpty })
  await waitFor(() => expect(onEmpty).toHaveBeenCalled())
  expect(screen.queryByText(/화면 확인용 예시/)).not.toBeInTheDocument()
})

it('히스토리를 못 읽으면 샘플로 대신하지 않고 다시 불러오기를 준다', async () => {
  const fetcher = stub([], [])
  fetcher.mockImplementation((input: RequestInfo | URL) =>
    String(input).endsWith('/businesses')
      ? Promise.resolve(
          Response.json({
            content: [{ businessId: 'biz_real', primaryStoreId: 'str_real', name: '실제 가게', role: 'OWNER' }],
          }),
        )
      : Promise.resolve(Response.json({ code: 'INTERNAL_ERROR' }, { status: 500 })),
  )
  const onEmpty = vi.fn()
  show({ live: true, onEmpty })
  expect(await screen.findByRole('alert')).toHaveTextContent('최근 저장한 결과를 불러오지 못했어요.')
  expect(screen.getByRole('button', { name: '다시 불러오기' })).toBeEnabled()
  expect(onEmpty).not.toHaveBeenCalled()
  expect(screen.queryByText(/화면 확인용 예시/)).not.toBeInTheDocument()
})

it('live가 아니면(화면 미리보기) 샘플을 그대로 보여준다', () => {
  const fetcher = stub([], [])
  show({})
  expect(screen.getByText(/화면 확인용 예시이며, 실제로 계산한 결과가 아니에요/)).toBeInTheDocument()
  expect(called(fetcher, '/scenarios?status=')).toBe(false)
})
