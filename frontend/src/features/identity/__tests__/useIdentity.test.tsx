import { useSession } from '@/features/auth'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { IdentityItem } from '../api'
import { unlinkBlockedReason, useIdentities, useUnlinkIdentity, verificationLabel } from '../useIdentity'

afterEach(() => {
  useSession.getState().clear()
  vi.unstubAllGlobals()
})

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({
    defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
  })
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

const item = (provider: IdentityItem['provider'], id = `aid_${provider}`): IdentityItem => ({
  authIdentityId: id,
  provider,
  maskedIdentifier: provider === 'LOCAL' ? 'own***@example.com' : 'ka***카카오',
  status: 'ACTIVE',
} as IdentityItem)

describe('unlinkBlockedReason', () => {
  it('마지막 하나는 해제할 수 없다 — 들어올 방법이 없어진다', () => {
    expect(unlinkBlockedReason([item('LOCAL')])).toContain('마지막 로그인 수단')
  })

  it('비밀번호가 없는 계정은 비밀번호 재인증을 쓸 수 없다', () => {
    expect(unlinkBlockedReason([item('KAKAO'), item('TOSS')])).toContain('비밀번호 확인이 필요')
  })

  it('이메일이 있고 수단이 둘 이상이면 막지 않는다 — 판정은 서버가 한다', () => {
    expect(unlinkBlockedReason([item('LOCAL'), item('KAKAO')])).toBeNull()
  })
})

describe('verificationLabel', () => {
  it('인증 여부만 반영하고 날짜를 지어내지 않는다', () => {
    const done = verificationLabel({ identities: [], identityVerified: true })
    expect(done.value).toBe('확인됨')
    expect(done.note).not.toMatch(/\d{4}/)

    expect(verificationLabel({ identities: [], identityVerified: false }).value).toBe('미완료')
    expect(verificationLabel(undefined).value).toBe('')
  })
})

describe('useIdentities', () => {
  it('AUTH-11 을 부르고 목록과 인증 여부를 준다', async () => {
    useSession.getState().signIn({ accessToken: 'a', refreshToken: 'r', user: { userId: 'A', email: null, nickname: 'A' } }, false)
    const fetchMock = vi.fn().mockResolvedValue(Response.json({
      identities: [item('LOCAL'), item('KAKAO')], identityVerified: true,
    }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useIdentities(), { wrapper })

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(fetchMock.mock.calls[0]![0]).toBe('/api/v1/auth/identities')
    expect(result.current.data?.identities).toHaveLength(2)
  })
})

describe('useUnlinkIdentity', () => {
  it('DELETE 에 PASSWORD 재인증 본문을 싣는다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(Response.json({
      authIdentityId: 'aid_KAKAO', provider: 'KAKAO', status: 'UNLINKED', remainingIdentities: 1,
    }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useUnlinkIdentity(), { wrapper })

    await act(async () => {
      await result.current.mutateAsync({ authIdentityId: 'aid_KAKAO', password: 'Example!2026' })
    })

    const [url, init] = fetchMock.mock.calls[0]!
    expect(url).toBe('/api/v1/auth/identities/aid_KAKAO')
    expect((init as RequestInit).method).toBe('DELETE')
    expect(JSON.parse((init as RequestInit).body as string))
      .toEqual({ reauth: { type: 'PASSWORD', password: 'Example!2026' } })
  })

  it('식별자를 경로에 넣을 때 인코딩한다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(Response.json({
      authIdentityId: 'a/b', provider: 'KAKAO', status: 'UNLINKED', remainingIdentities: 1,
    }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useUnlinkIdentity(), { wrapper })

    await act(async () => {
      await result.current.mutateAsync({ authIdentityId: 'a/b', password: 'x' })
    })

    expect(fetchMock.mock.calls[0]![0]).toBe('/api/v1/auth/identities/a%2Fb')
  })
})
