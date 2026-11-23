import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'

const shops = [
  { businessId: 'biz_a', name: '망원점', role: 'OWNER', primaryStoreId: 'str_a' },
  { businessId: 'biz_b', name: '연남점', role: 'OWNER', primaryStoreId: 'str_b' },
]
const detail = (id: string, reserve = 3000000) => ({ businessId: id, name: id === 'biz_a' ? '망원점' : '연남점', industry: 'CAFE', minimumReserveAmount: reserve })

function mount(patch?: (id: string, init: RequestInit) => Promise<Response>) {
  const calls: { id: string; init: RequestInit }[] = []
  const versions = new Map([['biz_a', '"7"'], ['biz_b', '"3"']])
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = String(input)
    if (url.endsWith('/auth/identities')) return Response.json({ identities: [], identityVerified: true })
    if (url.endsWith('/notification-preferences')) return Response.json({ autoReevaluationEnabled: false, inAppAlertEnabled: false })
    if (url.endsWith('/businesses')) return Response.json({ content: shops })
    if (url.endsWith('/data-sources')) return Response.json({ sources: [] })
    const id = url.split('/').at(-1)!
    if (shops.some(shop => shop.businessId === id)) {
      if (init.method === 'PATCH') {
        calls.push({ id, init })
        return patch ? patch(id, init) : Response.json(detail(id, JSON.parse(String(init.body)).minimumReserveAmount), { headers: { ETag: '"8"' } })
      }
      return Response.json(detail(id), { headers: { ETag: versions.get(id)! } })
    }
    return Response.json({ code: 'NOT_FOUND', message: '미지원 경로' }, { status: 404 })
  }))
  useSession.getState().signIn({ accessToken: 'access-a', refreshToken: 'refresh-a', user: { userId: 'usr_a', email: 'owner@example.com', nickname: '사장님' } }, false)
  window.history.replaceState(null, '', '/#mypage')
  render(<AppProviders><App /></AppProviders>)
  return { calls, versions }
}

async function edit() {
  await screen.findByText('3,000,000원')
  const button = screen.getByRole('button', { name: '바꾸기' })
  expect(button).toBeEnabled()
  await userEvent.click(button)
  return screen.findByRole('textbox', { name: '최소 유지 잔액(원)' })
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  useSelectedBusiness.getState().clear()
  window.localStorage.clear()
  window.sessionStorage.clear()
  window.history.replaceState(null, '', '/')
})

describe('437 / FE-022-1 최소 유지 잔액 실제 연결', () => {
  it('조회 ETag와 인증 헤더로 PATCH하고 응답 금액을 표시한다', async () => {
    const { calls } = mount()
    const input = await edit()
    await userEvent.clear(input)
    await userEvent.type(input, '4200000')
    await userEvent.click(screen.getByRole('button', { name: '잔액 저장' }))
    await screen.findByText('4,200,000원')
    expect(calls).toHaveLength(1)
    expect(calls[0]!.id).toBe('biz_a')
    expect(JSON.parse(String(calls[0]!.init.body))).toEqual({ minimumReserveAmount: 4200000 })
    expect(new Headers(calls[0]!.init.headers).get('If-Match')).toBe('"7"')
    expect(new Headers(calls[0]!.init.headers).get('Authorization')).toBe('Bearer access-a')
    expect(screen.getByText(/다음 시뮬레이션/)).toBeInTheDocument()
  })

  it('빈 입력은 저장하지 않지만 명시적인 0원은 저장한다', async () => {
    const { calls } = mount()
    const input = await edit()
    await userEvent.clear(input)
    expect(screen.getByRole('button', { name: '잔액 저장' })).toBeDisabled()
    expect(calls).toHaveLength(0)
    await userEvent.type(input, '0')
    await userEvent.click(screen.getByRole('button', { name: '잔액 저장' }))
    await screen.findByText('0원')
    expect(JSON.parse(String(calls[0]!.init.body))).toEqual({ minimumReserveAmount: 0 })
  })

  it('취소하면 요청하지 않고 원래 금액을 유지한다', async () => {
    const { calls } = mount()
    const input = await edit()
    await userEvent.clear(input)
    await userEvent.type(input, '10')
    await userEvent.click(screen.getByRole('button', { name: '잔액 변경 취소' }))
    expect(screen.queryByRole('textbox', { name: '최소 유지 잔액(원)' })).not.toBeInTheDocument()
    expect(screen.getByText('3,000,000원')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })

  it('버전 충돌 후 입력을 보존하고 다시 조회한 ETag로 명시적으로 재저장한다', async () => {
    let attempts = 0
    const { calls, versions } = mount(async (id, init) => {
      attempts++
      if (attempts === 1) return Response.json({ code: 'VERSION_CONFLICT', message: '다른 변경이 있어요', requestId: 'req-conflict' }, { status: 409 })
      return Response.json(detail(id, JSON.parse(String(init.body)).minimumReserveAmount), { headers: { ETag: '"10"' } })
    })
    const input = await edit()
    await userEvent.clear(input)
    await userEvent.type(input, '4000000')
    await userEvent.click(screen.getByRole('button', { name: '잔액 저장' }))
    await screen.findByRole('alert')
    expect(input).toHaveValue('4000000')
    expect(calls).toHaveLength(1)
    versions.set('biz_a', '"9"')
    await userEvent.click(screen.getByRole('button', { name: '최신 잔액 다시 조회' }))
    await waitFor(() => expect(screen.getByRole('button', { name: '잔액 저장' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: '잔액 저장' }))
    await screen.findByText('4,000,000원')
    expect(new Headers(calls[1]!.init.headers).get('If-Match')).toBe('"9"')
  })

  it('저장 도중 사업장을 바꾸면 이전 사업장 응답을 새 화면에 표시하지 않는다', async () => {
    let resolve!: (response: Response) => void
    const { calls } = mount(() => new Promise<Response>(done => { resolve = done }))
    const input = await edit()
    await userEvent.clear(input)
    await userEvent.type(input, '9999999')
    await userEvent.click(screen.getByRole('button', { name: '잔액 저장' }))
    await waitFor(() => expect(calls).toHaveLength(1))
    await userEvent.click(within(screen.getByRole('group', { name: '지금 보고 있는 가게' })).getByRole('button', { name: '연남점' }))
    await act(async () => { resolve(Response.json(detail('biz_a', 9999999), { headers: { ETag: '"8"' } })) })
    expect(screen.queryByText('9,999,999원')).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: '최소 유지 잔액(원)' })).not.toBeInTheDocument()
    expect(useSelectedBusiness.getState().businessId).toBe('biz_b')
  })

  it('가게 추가 버튼은 기존 실제 사업장 생성 화면으로 이동한다', async () => {
    mount()
    await userEvent.click(await screen.findByRole('button', { name: '계정' }))
    const add = screen.getByRole('button', { name: '가게 추가' })
    expect(add).toBeEnabled()
    await userEvent.click(add)
    // 등록할 가게가 이미 있으면 입력란은 모달로 열린다 — 그 문이 있는지만 본다.
    expect(await screen.findByRole('button', { name: /새 가게 등록하기/ })).toBeInTheDocument()
  })
})
