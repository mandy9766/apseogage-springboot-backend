import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { useSelectedBusiness } from '@/features/business'
import { useSession } from '@/features/auth'
import { PrototypeRecurringReview } from '../PrototypeRecurringReview'

afterEach(() => {
  cleanup()
  useSelectedBusiness.getState().clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
})
function open() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <PrototypeRecurringReview />
    </QueryClientProvider>,
  )
}
function signIn() {
  useSession
    .getState()
    .signIn(
      {
        accessToken: 'test-only-token',
        refreshToken: 'test-only-refresh',
        user: { userId: 'usr_1', email: null, nickname: 'tester' },
      },
      false,
    )
  useSelectedBusiness.getState().select('biz_1')
}
it('인증 문맥이 없으면 금융·사업장 API를 호출하지 않는다', () => {
  const fetcher = vi.fn()
  vi.stubGlobal('fetch', fetcher)
  open()
  expect(screen.getByText(/아직 실제 후보를 조회하거나 저장하지 않았습니다/)).toBeInTheDocument()
  expect(fetcher).not.toHaveBeenCalled()
})
it('선택한 사업장의 실제 기본 매장 ID로 공개 API를 호출한다', async () => {
  signIn()
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(
      Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_real' }] }),
    )
    .mockResolvedValueOnce(
      Response.json({
        content: [],
        page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      }),
    )
  vi.stubGlobal('fetch', fetcher)
  open()
  await screen.findByText('현재 조건에 해당하는 후보가 없습니다.')
  expect(fetcher).toHaveBeenLastCalledWith(
    '/api/v1/businesses/biz_1/stores/str_real/recurring-candidates?page=0&size=20&status=DETECTED',
    expect.anything(),
  )
})
it('두 번째 페이지의 선택 사업장도 실제 반복 후보를 조회한다', async () => {
  signIn()
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url === '/api/v1/businesses') return Response.json({ content: [{ businessId: 'biz_other', primaryStoreId: 'str_other' }], page: { number: 0, hasNext: true } })
    if (url === '/api/v1/businesses?page=1&size=20') return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_real' }], page: { number: 1, hasNext: false } })
    if (url.includes('/biz_1/stores/str_real/recurring-candidates')) return Response.json({ content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0 } })
    return Response.json({ code: 'RESOURCE_NOT_FOUND' }, { status: 404 })
  }))
  open()
  expect(await screen.findByText('현재 조건에 해당하는 후보가 없습니다.')).toBeVisible()
})
it('기본 매장이 없으면 데모 ID나 다른 사업장 ID를 대신 쓰지 않는다', async () => {
  signIn()
  const fetcher = vi.fn().mockResolvedValue(
    Response.json({
      content: [
        { businessId: 'biz_2', primaryStoreId: 'str_other' },
        { businessId: 'biz_1', primaryStoreId: null },
      ],
    }),
  )
  vi.stubGlobal('fetch', fetcher)
  open()
  await waitFor(() =>
    expect(
      screen.queryByText('선택한 가게의 매장 정보를 확인하고 있습니다.'),
    ).not.toBeInTheDocument(),
  )
  expect(fetcher).toHaveBeenCalledTimes(1)
  expect(screen.getByText(/아직 실제 후보를 조회하거나 저장하지 않았습니다/)).toBeInTheDocument()
})
