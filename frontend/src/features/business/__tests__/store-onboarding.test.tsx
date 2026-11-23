import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { useBusinessOnboarding } from '../useBusinessOnboarding'
import { useBusinesses, useSelectedBusiness } from '../useBusiness'

const input = { name: '테스트 가게', industry: 'CAFE' as const, minimumReserveAmount: 3000000 }
const business = { ...input, businessId: 'biz_one', openedOn: null, twinVersion: null, createdAt: '2026-09-16T12:00:00+09:00' }
const store = {
  storeId: 'str_one', businessId: 'biz_one', name: input.name, address: null, status: 'ACTIVE',
  isPrimary: true, industry: 'CAFE', minimumReserveAmount: 3000000,
  inheritedFields: ['industry', 'minimumReserveAmount'], openedAt: null, twinVersion: null,
  dataSourceCount: 0, createdAt: '2026-09-16T12:00:00+09:00',
}
const list = { content: [{ businessId: 'biz_one', name: input.name, role: 'OWNER', primaryStoreId: 'str_one' }],
  page: { number: 0, size: 20, totalElements: 1, totalPages: 1, hasNext: false } }

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  useSession.getState().clear()
  useSelectedBusiness.getState().clear()
  sessionStorage.clear()
})

describe('store onboarding recovery boundaries', () => {
  it('새 사업장이 두 번째 페이지에 있어도 실제 대표 매장으로 등록을 완료한다', async () => {
    const firstPage = { content: Array.from({ length: 20 }, (_, index) => ({
      businessId: `biz_old_${index}`, name: '기존 가게', role: 'OWNER', primaryStoreId: null,
    })), page: { number: 0, size: 20, totalElements: 21, totalPages: 2, hasNext: true } }
    const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(business))
      .mockResolvedValueOnce(Response.json(store)).mockResolvedValueOnce(Response.json(firstPage))
      .mockResolvedValueOnce(Response.json({ ...list, page: { number: 1, size: 20, totalElements: 21, totalPages: 2, hasNext: false } }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper })

    await act(async () => { await result.current.register.mutateAsync(input).catch(() => undefined) })

    expect(result.current.register.isSuccess).toBe(true)
    expect(useSelectedBusiness.getState().businessId).toBe('biz_one')
    expect(fetchMock.mock.calls[3]![0]).toBe('/api/v1/businesses?page=1&size=20')
  })

  it('계정 전환 중 도착한 이전 사업장 목록이 새 계정의 목록 캐시를 오염시키지 않는다', async () => {
    useSession.setState({ user: { userId: 'user_a', email: null, nickname: 'A' }, accessToken: 'a' })
    let finishList!: (response: Response) => void
    const pendingList = new Promise<Response>(resolve => { finishList = resolve })
    const fetchMock = vi.fn((url: string, init: RequestInit) => {
      if (init.method === 'POST') return Promise.resolve(Response.json(url.endsWith('/stores') ? store : business))
      if (new Headers(init.headers).get('Authorization') === 'Bearer a') return pendingList
      return Promise.resolve(Response.json({ ...list, content: [{ businessId: 'biz_b', name: 'B 가게', role: 'OWNER', primaryStoreId: 'str_b' }] }))
    })
    vi.stubGlobal('fetch', fetchMock)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
    const sharedWrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper: sharedWrapper })
    let pending!: Promise<unknown>
    await act(async () => { pending = result.current.register.mutateAsync(input).catch(() => undefined) })
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(3))
    await act(async () => { useSession.setState({ user: { userId: 'user_b', email: null, nickname: 'B' }, accessToken: 'b' }) })
    const nextAccount = renderHook(() => useBusinesses(), { wrapper: sharedWrapper })
    await act(async () => { finishList(Response.json(list)); await pending })

    await waitFor(() => expect(nextAccount.result.current.data?.content[0]?.businessId).toBe('biz_b'))
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })

  it('다른 탭이 먼저 매장을 만들었으면 STORE_LIMIT_EXCEEDED에서 실제 매장을 조회해 복구한다', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(business))
      .mockResolvedValueOnce(Response.json({ code: 'STORE_LIMIT_EXCEEDED', message: '매장은 하나만 만들 수 있어요.', requestId: 'r' }, { status: 409 }))
      .mockResolvedValueOnce(Response.json({
        stores: [{ storeId: 'str_one', name: input.name, address: null, status: 'ACTIVE', isPrimary: true,
          twinVersion: null, dataSourceCount: 0, posLinked: false, onboardingComplete: false }],
        primaryStoreId: 'str_one', storeLimit: 1,
      })).mockResolvedValueOnce(Response.json(list))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper })

    await act(async () => { await result.current.register.mutateAsync(input).catch(() => undefined) })

    expect(result.current.register.isSuccess).toBe(true)
    expect(useSelectedBusiness.getState().businessId).toBe('biz_one')
    expect(result.current.attempt).toBeNull()
    expect(fetchMock.mock.calls.filter(([url, init]) => url === '/api/v1/businesses' && init?.method === 'POST')).toHaveLength(1)
  })

  it('STORE 성공 뒤 사업장 캐시 갱신 오류는 매장 요청을 거절한 것으로 보지 않고 동일 키로 복구한다', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(business))
      .mockResolvedValueOnce(Response.json(store))
      .mockResolvedValueOnce(Response.json({ code: 'BAD_REQUEST', message: '목록 조회 실패', requestId: 'r' }, { status: 400 }))
      .mockResolvedValueOnce(Response.json(store)).mockResolvedValueOnce(Response.json(list))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper })

    await act(async () => { await result.current.register.mutateAsync(input).catch(() => undefined) })
    expect(useSelectedBusiness.getState().businessId).toBeNull()
    await act(async () => { await result.current.register.mutateAsync(input) })

    const storeRequests = fetchMock.mock.calls.filter(([url, init]) => url.endsWith('/stores') && init.method === 'POST')
    expect(storeRequests).toHaveLength(2)
    expect(new Headers(storeRequests[1]![1].headers).get('Idempotency-Key'))
      .toBe(new Headers(storeRequests[0]![1].headers).get('Idempotency-Key'))
    expect(useSelectedBusiness.getState().businessId).toBe('biz_one')
  })

  it('로그인 계정이 바뀌면 이전 계정의 부분 등록 사업장과 키를 재사용하지 않는다', async () => {
    useSession.setState({ user: { userId: 'user_a', email: null, nickname: 'A' }, accessToken: 'a' })
    const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(business))
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(Response.json(business)).mockResolvedValueOnce(Response.json(store))
      .mockResolvedValueOnce(Response.json(list))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper })
    await act(async () => { await result.current.register.mutateAsync(input).catch(() => undefined) })
    await act(async () => {
      useSession.setState({ user: { userId: 'user_b', email: null, nickname: 'B' }, accessToken: 'b' })
    })
    await act(async () => { await result.current.register.mutateAsync(input).catch(() => undefined) })

    expect(fetchMock.mock.calls[2]![0]).toBe('/api/v1/businesses')
    expect(new Headers(fetchMock.mock.calls[2]![1].headers).get('Idempotency-Key'))
      .not.toBe(new Headers(fetchMock.mock.calls[0]![1].headers).get('Idempotency-Key'))
  })

  it('이전 계정의 늦은 매장 오류가 새 계정의 복구 상태를 덮어쓰지 않는다', async () => {
    useSession.setState({ user: { userId: 'user_a', email: null, nickname: 'A' }, accessToken: 'a' })
    let rejectStore!: (response: Response) => void
    const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(business))
      .mockReturnValueOnce(new Promise<Response>(resolve => { rejectStore = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useBusinessOnboarding(), { wrapper })
    let pending!: Promise<unknown>
    await act(async () => { pending = result.current.register.mutateAsync(input).catch(() => undefined) })
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    await act(async () => {
      useSession.setState({ user: { userId: 'user_b', email: null, nickname: 'B' }, accessToken: 'b' })
    })
    await act(async () => {
      rejectStore(Response.json({ code: 'VALIDATION_ERROR', message: '입력 오류', requestId: 'r' }, { status: 400 }))
      await pending
    })

    expect(result.current.attempt).toBeNull()
    expect(sessionStorage.getItem('apseogage.store-onboarding.user_b')).toBeNull()
  })
})
