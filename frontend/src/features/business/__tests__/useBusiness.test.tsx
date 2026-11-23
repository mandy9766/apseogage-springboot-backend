import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  formatReserveAmount, parseReserveAmount, roleLabel,
  useBusinesses, useCreateBusiness, useSelectedBusiness,
} from '../useBusiness'

afterEach(() => {
  vi.unstubAllGlobals()
  useSelectedBusiness.getState().clear()
})

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({
    defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
  })
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

const created = () => Response.json({
  businessId: 'biz_01', name: '로컬카페 역삼점', industry: 'CAFE',
  minimumReserveAmount: 3000000, twinVersion: null, createdAt: '2026-09-13T10:00:00+09:00',
}, { status: 201 })

const input = { name: '로컬카페 역삼점', industry: 'CAFE' as const, minimumReserveAmount: 3000000 }

describe('parseReserveAmount', () => {
  it('천 단위 구분자와 공백을 걷어내고 원 단위 정수로 읽는다', () => {
    expect(parseReserveAmount('3,000,000')).toBe(3000000)
    expect(parseReserveAmount(' 3000000 ')).toBe(3000000)
    expect(parseReserveAmount('0')).toBe(0)
  })

  it('숫자가 아니면 null 이다 — 0 으로 대체하지 않는다', () => {
    // 0 은 "잔액이 없어도 된다"는 뜻이라 빈 입력과 의미가 다르다.
    expect(parseReserveAmount('')).toBeNull()
    expect(parseReserveAmount('삼백만')).toBeNull()
    expect(parseReserveAmount('-1000')).toBeNull()
    expect(parseReserveAmount('3000.5')).toBeNull()
  })

  it('안전 정수 범위를 넘으면 null 이다', () => {
    expect(parseReserveAmount('9'.repeat(20))).toBeNull()
  })
})

describe('formatReserveAmount', () => {
  it('읽을 수 있는 값만 천 단위로 끊고 나머지는 원문을 남긴다', () => {
    expect(formatReserveAmount('3000000')).toBe('3,000,000')
    expect(formatReserveAmount('삼백만')).toBe('삼백만')
  })
})

describe('roleLabel', () => {
  it('계약 밖 값이 와도 화면이 비지 않게 원문을 보여준다', () => {
    expect(roleLabel('OWNER')).toBe('사장님')
    expect(roleLabel('UNKNOWN_ROLE')).toBe('UNKNOWN_ROLE')
  })
})

describe('useBusinesses', () => {
  it('사업장이 없으면 빈 content 다 — 그 상태가 온보딩의 시작점이다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({
      content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false },
    })))
    const { result } = renderHook(() => useBusinesses(), { wrapper })

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(result.current.data?.content).toEqual([])
  })
})

describe('useCreateBusiness Idempotency-Key', () => {
  it('네트워크 실패 뒤 재시도는 같은 키, 성공 뒤 다음 시도는 새 키다', async () => {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(created())
      .mockResolvedValueOnce(created())
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useCreateBusiness(), { wrapper })

    await act(async () => { await result.current.mutateAsync(input).catch(() => undefined) })
    await act(async () => { await result.current.mutateAsync(input) })
    await act(async () => { await result.current.mutateAsync(input) })

    const keys = fetchMock.mock.calls.map(([, init]) => new Headers((init as RequestInit).headers).get('Idempotency-Key'))
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(keys[1]).toBe(keys[0])
    expect(keys[2]).not.toBe(keys[0])
  })

  it('계약 오류(4xx) 뒤에는 새 키다 — 같은 키로 다른 본문을 보내지 않는다', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(Response.json(
        { code: 'VALIDATION_ERROR', message: '입력값을 확인해 주세요.', requestId: 'r' }, { status: 400 }))
      .mockResolvedValueOnce(created())
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useCreateBusiness(), { wrapper })

    await act(async () => { await result.current.mutateAsync(input).catch(() => undefined) })
    await act(async () => { await result.current.mutateAsync({ ...input, name: '다른 가게' }) })

    const keys = fetchMock.mock.calls.map(([, init]) => new Headers((init as RequestInit).headers).get('Idempotency-Key'))
    expect(keys[1]).not.toBe(keys[0])
  })

  it('만든 사업장이 곧바로 선택된 사업장이 된다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(created()))
    const { result } = renderHook(() => useCreateBusiness(), { wrapper })

    await act(async () => { await result.current.mutateAsync(input) })

    expect(useSelectedBusiness.getState().businessId).toBe('biz_01')
  })

  it('실패하면 선택된 사업장이 생기지 않는다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(
      { code: 'VALIDATION_ERROR', message: '입력값을 확인해 주세요.', requestId: 'r' }, { status: 400 })))
    const { result } = renderHook(() => useCreateBusiness(), { wrapper })

    await act(async () => { await result.current.mutateAsync(input).catch(() => undefined) })

    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })
})
