import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business/useBusiness'
import { useIdentities, useLinkIdentity } from '../useIdentity'

const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 30_000 } } })
const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
const signIn = (id: string, keep = false) => useSession.getState().signIn({ accessToken: `access-${id}`, refreshToken: `refresh-${id}`, user: { userId: id, email: `${id}@example.com`, nickname: id } }, keep)
beforeEach(() => signIn('A'))
afterEach(() => { cleanup(); client.clear(); useSession.getState().clear(); vi.unstubAllGlobals() })

it('AUTH-10 replaces the subject, drops unavailable profile, preserves keep and resets business', async () => {
  useSelectedBusiness.getState().select('biz-A')
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ userId: 'B', accessToken: 'access-B', refreshToken: 'refresh-B', identities: [], linkedProvider: 'LOCAL', linkedAt: '2026-09-19T00:00:00Z' })))
  const { result } = renderHook(useLinkIdentity, { wrapper })
  await act(() => result.current.mutateAsync({ identityVerificationId: 'iv', targetUserId: 'B' }))
  expect(useSession.getState()).toMatchObject({ user: { userId: 'B', email: null, nickname: '' }, keep: false, accessToken: 'access-B' })
  expect(localStorage.getItem('apseogage.session')).toBeNull()
  expect(useSelectedBusiness.getState().businessId).toBeNull()
})

it('a fresh A identity cache is not displayed for B', async () => {
  vi.stubGlobal('fetch', vi.fn().mockImplementation(() => Promise.resolve(Response.json({ identities: [{ maskedIdentifier: useSession.getState().user?.userId }], identityVerified: true }))))
  const { result } = renderHook(useIdentities, { wrapper })
  await waitFor(() => expect(result.current.data?.identities[0]?.maskedIdentifier).toBe('A'))
  act(() => signIn('B'))
  expect(result.current.data?.identities[0]?.maskedIdentifier).not.toBe('A')
  await waitFor(() => expect(result.current.data?.identities[0]?.maskedIdentifier).toBe('B'))
})

it('a late A identity response is cancelled and removed at logout', async () => {
  let resolve!: (response: Response) => void
  let signal: AbortSignal | undefined
  vi.stubGlobal('fetch', vi.fn((_url, init) => { signal = init.signal; return new Promise<Response>(done => { resolve = done }) }))
  const { result } = renderHook(useIdentities, { wrapper })
  await waitFor(() => expect(result.current.isFetching).toBe(true))
  act(() => useSession.getState().clear())
  expect(signal?.aborted).toBe(true)
  await act(async () => { resolve(Response.json({ identities: [{ maskedIdentifier: 'A' }], identityVerified: true })); await Promise.resolve() })
  expect(client.getQueriesData({ queryKey: ['auth', 'identities', 'A'] })).toEqual([])
  expect(result.current.data).toBeUndefined()
})

it('a late linking result cannot overwrite a new login', async () => {
  let resolve!: (response: Response) => void
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(done => { resolve = done })))
  const { result } = renderHook(useLinkIdentity, { wrapper })
  let linking!: Promise<unknown>
  act(() => { linking = result.current.mutateAsync({ identityVerificationId: 'iv', targetUserId: 'B' }).catch(() => undefined) })
  await waitFor(() => expect(resolve).toBeDefined())
  act(() => signIn('C'))
  await act(async () => { resolve(Response.json({ userId: 'B', accessToken: 'access-B', refreshToken: 'refresh-B' })); await linking })
  expect(useSession.getState().user?.userId).toBe('C')
})

it('logout removes sensitive caches even when their screen is unmounted', async () => {
  const { queryClient } = await import('@/app/providers/query-client')
  queryClient.setQueryData(['auth', 'identities', 'A'], { email: 'private-A' })
  useSession.getState().clear()
  expect(queryClient.getQueryCache().getAll()).toHaveLength(0)
})

it('an access-token refresh during linking keeps the same account boundary', async () => {
  vi.stubGlobal('navigator', { locks: { request: (_name: string, callback: () => Promise<boolean>) => callback() } })
  const { webcrypto } = await import('node:crypto')
  vi.stubGlobal('crypto', webcrypto)
  let linkCalls = 0
  vi.stubGlobal('fetch', vi.fn((url: string) => {
    if (url.endsWith('/token/refresh')) return Promise.resolve(Response.json({ accessToken: 'renewed-A', refreshToken: 'renewed-refresh-A' }))
    if (++linkCalls === 1) return Promise.resolve(Response.json({ code: 'UNAUTHORIZED', message: 'expired' }, { status: 401 }))
    return Promise.resolve(Response.json({ userId: 'B', accessToken: 'access-B', refreshToken: 'refresh-B' }))
  }))
  const { result } = renderHook(useLinkIdentity, { wrapper })
  await act(() => result.current.mutateAsync({ identityVerificationId: 'iv', targetUserId: 'B' }))
  expect(useSession.getState().user?.userId).toBe('B')
})
