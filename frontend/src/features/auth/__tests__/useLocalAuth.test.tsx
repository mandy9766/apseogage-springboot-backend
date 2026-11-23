import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api'
import { authFailure, passwordRules, resetTokenFromLocation, useSignup } from '../useLocalAuth'
import { useSession } from '../session'

afterEach(() => {
  vi.unstubAllGlobals()
  useSession.getState().clear()
})

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

describe('authFailure', () => {
  it('서버 message 를 그대로 쓰고 무엇이 틀렸는지 구분해 주지 않는다', () => {
    const failure = authFailure(new ApiError(401, {
      code: 'INVALID_CREDENTIALS', message: '이메일 또는 비밀번호가 올바르지 않습니다.', requestId: 'r',
    }))
    expect(failure).toEqual({ message: '이메일 또는 비밀번호가 올바르지 않습니다.', fields: {} })
  })

  it('details 가 있으면 필드별로 나누고 폼 문구는 비운다', () => {
    const failure = authFailure(new ApiError(400, {
      code: 'VALIDATION_ERROR', message: '입력값을 확인해 주세요.', requestId: 'r',
      details: [{ field: 'password', reason: '영문·숫자·특수문자 중 2종 이상' }, { field: 'nickname', reason: '1~20자' }],
    }))
    expect(failure.message).toBe('')
    expect(failure.fields).toEqual({ password: '영문·숫자·특수문자 중 2종 이상', nickname: '1~20자' })
  })

  it('5xx·네트워크 실패는 재시도 안내 한 줄이다', () => {
    expect(authFailure(new TypeError('Failed to fetch')).message).toBe('잠시 후 다시 시도해 주세요.')
    expect(authFailure(new ApiError(503, { code: 'SERVICE_UNAVAILABLE', message: 'x', requestId: 'r' })).message)
      .toBe('잠시 후 다시 시도해 주세요.')
  })
})

describe('useSignup Idempotency-Key', () => {
  const body = { email: 'owner@example.com', password: 'Example!2026', nickname: '김사장', termsAgreed: true }
  const success = () => Response.json({
    accessToken: 'a', refreshToken: 'r', tokenType: 'Bearer', expiresIn: 1800, isNewUser: true,
    user: { userId: 'usr_1', email: body.email, nickname: '김사장' }, linkedProviders: ['LOCAL'],
  }, { status: 201 })

  it('네트워크 실패 뒤 재시도는 같은 키, 성공 뒤 다음 시도는 새 키다', async () => {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(success())
      .mockResolvedValueOnce(success())
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useSignup(), { wrapper })

    await act(async () => { await result.current.mutateAsync(body).catch(() => undefined) })
    await act(async () => { await result.current.mutateAsync(body) })
    await act(async () => { await result.current.mutateAsync(body) })

    const keys = fetchMock.mock.calls.map(([, init]) => new Headers((init as RequestInit).headers).get('Idempotency-Key'))
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(keys[1]).toBe(keys[0])
    expect(keys[2]).not.toBe(keys[0])
    await waitFor(() => expect(useSession.getState().accessToken).toBe('a'))
  })

  it('계약 오류(4xx) 뒤에는 새 키다 — 같은 키로 다른 본문을 보내지 않는다', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(Response.json({ code: 'EMAIL_ALREADY_EXISTS', message: '이미 가입', requestId: 'r' }, { status: 409 }))
      .mockResolvedValueOnce(success())
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useSignup(), { wrapper })

    await act(async () => { await result.current.mutateAsync(body).catch(() => undefined) })
    await act(async () => { await result.current.mutateAsync({ ...body, email: 'other@example.com' }) })

    const keys = fetchMock.mock.calls.map(([, init]) => new Headers((init as RequestInit).headers).get('Idempotency-Key'))
    expect(keys[1]).not.toBe(keys[0])
  })
})

describe('helpers', () => {
  it('재설정 토큰은 location.search 에서 읽는다', () => {
    expect(resetTokenFromLocation('?token=prt_abc')).toBe('prt_abc')
    expect(resetTokenFromLocation('?token=%20')).toBeNull()
    expect(resetTokenFromLocation('')).toBeNull()
  })

  it('비밀번호 규칙은 서버 정책(8~64자 · 2종 이상)을 안내한다', () => {
    expect(passwordRules('abcdefgh').map(([, ok]) => ok)).toEqual([true, false])
    expect(passwordRules('Example!2026', 'Example!2026').map(([, ok]) => ok)).toEqual([true, true, true])
    expect(passwordRules('Example!2026', 'other')[2]![1]).toBe(false)
  })
})
