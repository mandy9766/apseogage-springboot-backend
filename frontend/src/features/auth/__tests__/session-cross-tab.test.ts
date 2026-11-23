/// <reference types="node" />
import { afterEach, expect, it, vi } from 'vitest'
import { webcrypto } from 'node:crypto'

const storageKey = 'apseogage.session'
const user = { userId: 'A', email: null, nickname: 'A' }
afterEach(() => { localStorage.clear(); sessionStorage.clear(); vi.unstubAllGlobals(); vi.resetModules() })

async function tabs(keep = true) {
  let tail = Promise.resolve()
  vi.stubGlobal('crypto', webcrypto)
  vi.stubGlobal('navigator', { locks: { request: (_name: string, callback: () => Promise<boolean>) => {
    const next = tail.then(callback)
    tail = next.then(() => undefined, () => undefined)
    return next
  } } })
  vi.resetModules()
  const a = await import('../session')
  vi.resetModules()
  const b = await import('../session')
  a.useSession.getState().signIn({ accessToken: 'old', refreshToken: 'refresh-old', user }, keep)
  b.useSession.getState().signIn({ accessToken: 'old', refreshToken: 'refresh-old', user }, keep)
  return { a, b }
}

it('two independent tab instances cannot simultaneously submit the same refresh token', async () => {
  const { a, b } = await tabs()
  const seen = new Set<string>()
  let replay = false
  vi.stubGlobal('fetch', vi.fn(async (_url, init) => {
    const token = JSON.parse(init.body).refreshToken
    if (seen.has(token)) replay = true
    seen.add(token)
    await new Promise(resolve => setTimeout(resolve, 10))
    return Response.json({ accessToken: `access-${seen.size}`, refreshToken: `refresh-${seen.size}` })
  }))
  await Promise.all([a.refreshSession(), b.refreshSession()])
  expect(replay).toBe(false)
  expect(a.useSession.getState().accessToken).not.toBe('old')
  expect(b.useSession.getState().accessToken).not.toBe('old')
})

it('a copied non-persistent session fails locally before reusing a consumed token', async () => {
  const { a, b } = await tabs(false)
  // Independent copies: after A rotates, B still sees its original sessionStorage contents.
  const copied = sessionStorage.getItem(storageKey)!
  const fetchMock = vi.fn().mockResolvedValue(Response.json({ accessToken: 'new', refreshToken: 'rotated' }))
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(true)
  sessionStorage.setItem(storageKey, copied)
  expect(await b.refreshSession()).toBe(false)
  expect(fetchMock).toHaveBeenCalledTimes(1)
  expect(localStorage.getItem(storageKey)).toBeNull()
  expect(JSON.stringify(localStorage)).not.toContain('refresh-old')
  expect(JSON.stringify(localStorage)).not.toContain('rotated')
})

it('an ambiguous network failure does not retry a possibly consumed credential', async () => {
  const { a } = await tabs()
  const fetchMock = vi.fn().mockRejectedValue(new TypeError('network'))
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(false)
  expect(await a.refreshSession()).toBe(false)
  expect(fetchMock).toHaveBeenCalledTimes(1)
})

it.each(['logout', 'other-account'])('a rotation cannot overwrite another tab %s', async transition => {
  const { a } = await tabs()
  let resolve!: (response: Response) => void
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(done => { resolve = done })))
  const pending = a.refreshSession()
  while (!resolve) await new Promise(done => setTimeout(done, 1))
  if (transition === 'logout') localStorage.removeItem(storageKey)
  else localStorage.setItem(storageKey, JSON.stringify({ refreshToken: 'refresh-B', user: { ...user, userId: 'B' } }))
  const expected = localStorage.getItem(storageKey)
  resolve(Response.json({ accessToken: 'late-A', refreshToken: 'late-refresh-A' }))
  expect(await pending).toBe(false)
  expect(localStorage.getItem(storageKey)).toBe(expected)
  expect(a.useSession.getState().accessToken).not.toBe('late-A')
})

it('a stale tab does not refresh as a different account from shared storage', async () => {
  const { a } = await tabs()
  localStorage.setItem(storageKey, JSON.stringify({ refreshToken: 'refresh-B', user: { ...user, userId: 'B' } }))
  const fetchMock = vi.fn().mockImplementation(() => Promise.resolve(Response.json({ accessToken: 'B', refreshToken: 'B-new' })))
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(false)
  expect(fetchMock).not.toHaveBeenCalled()
})

it('a stale kept session cannot fall back to memory after shared logout', async () => {
  const { a } = await tabs()
  localStorage.removeItem(storageKey)
  const fetchMock = vi.fn().mockImplementation(() => Promise.resolve(Response.json({ accessToken: 'late', refreshToken: 'late-new' })))
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(false)
  expect(fetchMock).not.toHaveBeenCalled()
})

it('unsupported locks refuse rotation instead of falling back to a tab-local lock', async () => {
  const { a } = await tabs()
  vi.stubGlobal('navigator', {})
  const fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(false)
  expect(fetchMock).not.toHaveBeenCalled()
})

it('expired hash claims are pruned and recent claims contain no account or credential data', async () => {
  const { a } = await tabs()
  localStorage.setItem('apseogage.refreshClaims', JSON.stringify({ ['a'.repeat(64)]: Date.now() - 15 * 86400_000 }))
  vi.stubGlobal('fetch', vi.fn().mockImplementation(() => Promise.resolve(Response.json({ accessToken: 'new', refreshToken: 'new-refresh' }))))
  expect(await a.refreshSession()).toBe(true)
  const claims = JSON.parse(localStorage.getItem('apseogage.refreshClaims')!)
  expect(Object.keys(claims)).toHaveLength(1)
  expect(claims['a'.repeat(64)]).toBeUndefined()
  expect(Object.keys(claims)[0]).toMatch(/^[a-f0-9]{64}$/)
})

it('a full claim ledger fails locally without evicting live replay protection', async () => {
  const { a } = await tabs()
  localStorage.setItem('apseogage.refreshClaims', JSON.stringify(Object.fromEntries(Array.from({ length: 4096 }, (_, index) => [index.toString(16).padStart(64, '0'), Date.now()]))))
  const fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
  expect(await a.refreshSession()).toBe(false)
  expect(fetchMock).not.toHaveBeenCalled()
  expect(Object.keys(JSON.parse(localStorage.getItem('apseogage.refreshClaims')!))).toHaveLength(4096)
})
