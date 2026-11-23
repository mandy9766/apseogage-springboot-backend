import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSelectedBusiness } from '../useBusiness'
import { useSession } from '@/features/auth'

/**
 * FE-001-3 사업장 등록·선택 화면이 BIZ-01·04 를 실제로 부르고 결과대로 움직이는가.
 * 서버는 fetch 스텁이다 — 판정은 서버가 하므로 "응답을 화면이 어떻게 다루는가"만 본다.
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  // `/#business` 는 로그인한 뒤 오는 화면이다. 세션이 없으면 앱이 로그인 화면으로 보낸다
  // (FR-AUTH-003 · Spec docs/specs/2026-09-22-assumption-form-prefill.md §B).
  // 계정을 직접 지정하는 테스트는 이 호출 전에 이미 설정해 두므로 덮지 않는다.
  if (useSession.getState().user == null) {
    useSession.setState({ user: { userId: 'user_a', email: null, nickname: 'A' }, accessToken: 'a' })
  }
  return render(<AppProviders><App /></AppProviders>)
}

function stubFetch(...responses: Array<Response | Error>) {
  const fetchMock = vi.fn()
  for (const r of responses) {
    if (r instanceof Error) fetchMock.mockRejectedValueOnce(r)
    else fetchMock.mockResolvedValueOnce(r)
  }
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

const empty = () => Response.json({
  content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false },
})

const twoBusinesses = () => Response.json({
  content: [
    { businessId: 'biz_01', name: '로컬카페 역삼점', role: 'OWNER', primaryStoreId: 'str_01' },
    { businessId: 'biz_02', name: '로컬카페 선릉점', role: 'MANAGER', primaryStoreId: null },
  ],
  page: { number: 0, size: 20, totalElements: 2, totalPages: 1, hasNext: false },
})

const createdBusiness = {
  businessId: 'biz_09', name: '로컬카페 역삼점', industry: 'BAKERY',
  minimumReserveAmount: 3000000, openedOn: '2020-03-02', twinVersion: null,
  createdAt: '2026-09-13T10:00:00+09:00',
}
const createdStore = {
  storeId: 'str_09', businessId: 'biz_09', name: '로컬카페 역삼점', address: null,
  status: 'ACTIVE', isPrimary: true, industry: 'BAKERY', minimumReserveAmount: 3000000,
  inheritedFields: ['industry', 'minimumReserveAmount'], openedAt: '2020-03-02',
  twinVersion: null, dataSourceCount: 0, createdAt: '2026-09-13T10:00:00+09:00',
}
const stores = (storeId: string | null) => Response.json({
  stores: storeId ? [{ storeId, name: '로컬카페 역삼점', address: null, status: 'ACTIVE',
    isPrimary: true, twinVersion: null, dataSourceCount: 0, posLinked: false, onboardingComplete: false }] : [],
  primaryStoreId: storeId, storeLimit: 1,
})
const registered = () => Response.json({
  content: [{ businessId: 'biz_09', name: '로컬카페 역삼점', role: 'OWNER', primaryStoreId: 'str_09' }],
  page: { number: 0, size: 20, totalElements: 1, totalPages: 1, hasNext: false },
})
/** 업종은 직접 그린 목록이다 — 눌러서 펼치고 고른다. */
async function pickIndustry(user: ReturnType<typeof userEvent.setup>, label: string) {
  await user.click(screen.getByRole('combobox', { name: /업종/ }))
  await user.click(screen.getByRole('option', { name: label }))
}

/** 목록이 있으면 입력란은 닫혀 있다 — 사용자가 하듯 먼저 연다. */
async function openForm(user: ReturnType<typeof userEvent.setup>) {
  const toggle = await screen.findByRole('button', { name: /새 가게 등록하기/ })
  if (toggle.getAttribute('aria-expanded') === 'false') await user.click(toggle)
}

async function fillNew(user: ReturnType<typeof userEvent.setup>) {
  await openForm(user)
  await screen.findByLabelText('가게 이름')
  await user.type(screen.getByLabelText('가게 이름'), '로컬카페 역삼점')
  await pickIndustry(user, '베이커리')
  await user.type(screen.getByLabelText('최소 유지 희망 잔액'), '3,000,000')
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSelectedBusiness.getState().clear()
  useSession.getState().clear()
  window.sessionStorage.clear()
  window.history.replaceState(null, '', '/')
})

describe('/#business', () => {
  it('계정이 바뀌면 이전 계정에서 입력한 등록 폼을 비운다', async () => {
    useSession.setState({ user: { userId: 'user_a', email: null, nickname: 'A' }, accessToken: 'a' })
    stubFetch(empty(), empty())
    const user = userEvent.setup()
    at('/#business')
    await fillNew(user)

    await act(async () => {
      useSession.setState({ user: { userId: 'user_b', email: null, nickname: 'B' }, accessToken: 'b' })
    })
    expect(await screen.findByLabelText('가게 이름')).toHaveValue('')
    expect(screen.getByLabelText('최소 유지 희망 잔액')).toHaveValue('')
  })

  it('사업장이 없으면 등록 폼과 빈 목록을 함께 보여준다', async () => {
    stubFetch(empty())
    at('/#business')

    // 고를 가게가 없으면 입력 모달을 처음부터 띄운다.
    expect(await screen.findByLabelText('가게 이름')).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: /업종/ })).toBeInTheDocument()
    expect(screen.getByLabelText('최소 유지 희망 잔액')).toBeInTheDocument()
    expect(screen.getByText(/아직 등록한 가게가 없어요/)).toBeInTheDocument()
  })

  it('가게를 고르는 것만으로는 넘어가지 않고 계속하기를 눌러야 자료 연결로 간다', async () => {
    stubFetch(twoBusinesses(), stores('str_02'), twoBusinesses())
    const user = userEvent.setup()
    at('/#business')

    await waitFor(() => expect(screen.getByText('로컬카페 역삼점')).toBeInTheDocument())
    // 역할이 그대로 보인다 — 남의 가게를 고르는 실수를 자리에서 막는다.
    expect(screen.getByText('사장님')).toBeInTheDocument()
    expect(screen.getByText('관리자')).toBeInTheDocument()
    // 고르기 전에는 다음으로 갈 수 없다.
    expect(screen.getByRole('button', { name: /이 가게로 계속하기/ })).toBeDisabled()

    await user.click(screen.getByRole('radio', { name: /로컬카페 선릉점/ }))
    // 고르기만으로는 서버를 부르지 않는다 — 목록 조회 1회뿐이다.
    expect(window.location.hash).toBe('#business')
    expect(useSelectedBusiness.getState().businessId).toBeNull()

    await user.click(screen.getByRole('button', { name: /이 가게로 계속하기/ }))

    expect(useSelectedBusiness.getState().businessId).toBe('biz_02')
    await waitFor(() => expect(window.location.hash).toBe('#connect'))
  })

  it('등록에 성공하면 BIZ-01 본문이 계약대로 나가고 화면을 넘기지 않은 채 목록에 더한다', async () => {
    const fetchMock = stubFetch(empty(), Response.json(createdBusiness, { status: 201 }),
      Response.json(createdStore, { status: 201 }), registered())
    const user = userEvent.setup()
    at('/#business')

    await waitFor(() => expect(screen.getByLabelText('가게 이름')).toBeInTheDocument())
    await user.type(screen.getByLabelText('가게 이름'), '로컬카페 역삼점')
    await pickIndustry(user, '베이커리')
    await user.type(screen.getByLabelText('최소 유지 희망 잔액'), '3,000,000')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    // 등록은 목록에 더할 뿐이다. 다음 단계는 '이 가게로 계속하기'가 연다.
    expect(await screen.findByRole('radio', { name: /로컬카페 역삼점/ })).toBeChecked()
    expect(window.location.hash).toBe('#business')
    // 성공하면 입력 모달은 닫힌다.
    expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument()
    const [url, init] = fetchMock.mock.calls[1]!
    expect(url).toBe('/api/v1/businesses')
    // 금액은 원 단위 정수다 — 화면의 구분자는 값에 섞이지 않는다.
    expect(JSON.parse((init as RequestInit).body as string))
      .toEqual({ name: '로컬카페 역삼점', industry: 'BAKERY', minimumReserveAmount: 3000000 })
    expect(new Headers((init as RequestInit).headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    expect(useSelectedBusiness.getState().businessId).toBe('biz_09')
    const [storeUrl, storeInit] = fetchMock.mock.calls[2]!
    expect(storeUrl).toBe('/api/v1/businesses/biz_09/stores')
    expect(JSON.parse((storeInit as RequestInit).body as string)).toEqual({ name: '로컬카페 역삼점' })
    expect(new Headers((storeInit as RequestInit).headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    expect(queryClient.getQueryData<{ content: Array<{ primaryStoreId: string }> }>(['businesses', 'user_a'])
      ?.content[0]?.primaryStoreId).toBe('str_09')
  })

  it('BIZ 성공 뒤 STORE 요청이 끝나기 전에는 등록을 끝난 것으로 보지 않는다', async () => {
    let finishStore!: (response: Response) => void
    const pendingStore = new Promise<Response>(resolve => { finishStore = resolve })
    const fetchMock = vi.fn().mockResolvedValueOnce(empty())
      .mockResolvedValueOnce(Response.json(createdBusiness, { status: 201 }))
      .mockReturnValueOnce(pendingStore).mockResolvedValueOnce(registered())
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    at('/#business')
    await fillNew(user)
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(3))
    expect(window.location.hash).toBe('#business')
    expect(screen.getByRole('button', { name: /등록하는 중/ })).toBeDisabled()
    finishStore(Response.json(createdStore, { status: 201 }))
    await waitFor(() => expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument())
    expect(await screen.findByRole('radio', { name: /로컬카페 역삼점/ })).toBeChecked()
    expect(window.location.hash).toBe('#business')
  })

  it('미래 개업 매장은 등록되어도 영업 시작 안내를 보여주고 데이터 연결로 이동하지 않는다', async () => {
    const fetchMock = stubFetch(empty(), Response.json(createdBusiness),
      Response.json({ ...createdStore, status: 'PREPARING', openedAt: '2099-01-01' }), registered())
    const user = userEvent.setup()
    at('/#business')
    await fillNew(user)
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('영업 시작 전 매장은 아직 데이터 연결을 진행할 수 없어요')
    expect(window.location.hash).toBe('#business')
    expect(useSelectedBusiness.getState().businessId).toBeNull()
    expect(fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')).toHaveLength(2)
  })

  it('기존 PREPARING 대표 매장을 고르면 다음 화면 대신 영업 시작 전 안내를 보여준다', async () => {
    stubFetch(twoBusinesses(), Response.json({
      stores: [{ storeId: 'str_02', name: '로컬카페 선릉점', address: null, status: 'PREPARING',
        isPrimary: true, twinVersion: null, dataSourceCount: 0, posLinked: false, onboardingComplete: false }],
      primaryStoreId: 'str_02', storeLimit: 1,
    }), twoBusinesses())
    const user = userEvent.setup()
    at('/#business')
    await user.click(await screen.findByRole('radio', { name: /로컬카페 선릉점/ }))
    await user.click(screen.getByRole('button', { name: /이 가게로 계속하기/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('영업 시작 전 매장은 아직 데이터 연결을 진행할 수 없어요')
    expect(window.location.hash).toBe('#business')
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })

  it('매장 생성 네트워크 실패 후 다시 누르면 사업장은 재생성하지 않고 같은 매장 키와 본문을 재전송한다', async () => {
    const fetchMock = stubFetch(empty(), Response.json(createdBusiness, { status: 201 }),
      new TypeError('Failed to fetch'), Response.json(createdStore), registered())
    const user = userEvent.setup()
    at('/#business')
    await fillNew(user)
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(window.location.hash).toBe('#business')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await waitFor(() => expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual([
      '/api/v1/businesses', '/api/v1/businesses/biz_09/stores', '/api/v1/businesses/biz_09/stores',
    ])
    expect(posts[1]![1].body).toBe(posts[2]![1].body)
    expect(JSON.parse(posts[1]![1].body as string)).toEqual({ name: '로컬카페 역삼점' })
    expect(new Headers(posts[1]![1].headers).get('Idempotency-Key'))
      .toBe(new Headers(posts[2]![1].headers).get('Idempotency-Key'))
  })

  it('매장 생성 실패 후 화면을 다시 열어도 기존 사업장과 매장 키로 재시도한다', async () => {
    const fetchMock = stubFetch(empty(), Response.json(createdBusiness, { status: 201 }),
      new TypeError('Failed to fetch'), registered(), Response.json(createdStore), registered())
    const user = userEvent.setup()
    const first = at('/#business')
    await fillNew(user)
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await screen.findByRole('alert')
    first.unmount()
    queryClient.clear()
    at('/#business')

    expect(await screen.findByLabelText('가게 이름')).toHaveValue('로컬카페 역삼점')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await waitFor(() => expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual([
      '/api/v1/businesses', '/api/v1/businesses/biz_09/stores', '/api/v1/businesses/biz_09/stores',
    ])
    expect(new Headers(posts[1]![1].headers).get('Idempotency-Key'))
      .toBe(new Headers(posts[2]![1].headers).get('Idempotency-Key'))
  })

  it('기존 사업장에 매장이 없으면 사업장 값을 채운 동일 폼에서 매장을 만들고 진행한다', async () => {
    const fetchMock = stubFetch(twoBusinesses(), stores(null), Response.json({ ...createdBusiness, businessId: 'biz_02' }),
      Response.json({ ...createdStore, businessId: 'biz_02' }), twoBusinesses())
    const user = userEvent.setup()
    at('/#business')
    await user.click(await screen.findByRole('radio', { name: /로컬카페 선릉점/ }))
    await user.click(screen.getByRole('button', { name: /이 가게로 계속하기/ }))

    expect(await screen.findByLabelText('가게 이름')).toHaveValue('로컬카페 역삼점')
    expect(screen.getByRole('combobox', { name: /업종/ })).toHaveTextContent('베이커리')
    expect(screen.getByLabelText('최소 유지 희망 잔액')).toHaveValue('3,000,000')
    expect(window.location.hash).toBe('#business')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await waitFor(() => expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual(['/api/v1/businesses/biz_02/stores'])
    expect(JSON.parse(posts[0]![1].body as string)).toEqual({ name: '로컬카페 역삼점' })
    expect(queryClient.getQueryData<{ content: Array<{ primaryStoreId: string }> }>(['businesses', 'user_a'])
      ?.content[1]?.primaryStoreId).toBe('str_09')
  })

  it('사업장 생성 응답을 잃은 뒤 다시 열어도 동일 사업장 키와 본문으로 복구한다', async () => {
    const fetchMock = stubFetch(empty(), new TypeError('Failed to fetch'), registered(),
      Response.json(createdBusiness), Response.json(createdStore), registered())
    const user = userEvent.setup()
    const first = at('/#business')
    await fillNew(user)
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await screen.findByRole('alert')
    first.unmount()
    queryClient.clear()
    at('/#business')

    expect(await screen.findByLabelText('가게 이름')).toHaveValue('로컬카페 역삼점')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))
    await waitFor(() => expect(screen.queryByRole('button', { name: /^등록하기$/ })).not.toBeInTheDocument())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual([
      '/api/v1/businesses', '/api/v1/businesses', '/api/v1/businesses/biz_09/stores',
    ])
    expect(posts[0]![1].body).toBe(posts[1]![1].body)
    expect(new Headers(posts[0]![1].headers).get('Idempotency-Key'))
      .toBe(new Headers(posts[1]![1].headers).get('Idempotency-Key'))
  })

  it('매장 목록 조회 실패를 빈 목록으로 취급하지 않고 같은 사업장 선택으로 재시도한다', async () => {
    const fetchMock = stubFetch(twoBusinesses(), new TypeError('Failed to fetch'), stores('str_02'), twoBusinesses())
    const user = userEvent.setup()
    at('/#business')
    await user.click(await screen.findByRole('radio', { name: /로컬카페 선릉점/ }))
    await user.click(screen.getByRole('button', { name: /이 가게로 계속하기/ }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(window.location.hash).toBe('#business')
    // 실패했다고 목록을 치우지 않는다 — 같은 가게를 그 자리에서 다시 고를 수 있어야 한다.
    expect(screen.getByRole('radiogroup', { name: '등록한 가게' })).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: /로컬카페 선릉점/ })).toBeChecked()
    await user.click(screen.getByRole('button', { name: /이 가게로 계속하기/ }))
    await waitFor(() => expect(window.location.hash).toBe('#connect'))
    expect(fetchMock.mock.calls.filter(([, init]) => (init as RequestInit)?.method === 'POST')).toHaveLength(0)
  })

  it('금액이 숫자가 아니면 서버로 보내지 않고 그 자리에 이유를 적는다', async () => {
    const fetchMock = stubFetch(empty())
    const user = userEvent.setup()
    at('/#business')

    await waitFor(() => expect(screen.getByLabelText('가게 이름')).toBeInTheDocument())
    await user.type(screen.getByLabelText('가게 이름'), '로컬카페 역삼점')
    await user.type(screen.getByLabelText('최소 유지 희망 잔액'), '삼백만')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('숫자로 적어주세요')
    // 목록 조회 한 번뿐 — 생성 요청은 나가지 않았다.
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(window.location.hash).toBe('#business')
  })

  it('서버가 필드 오류를 주면 해당 입력 아래에 그대로 보여준다', async () => {
    stubFetch(empty(), Response.json({
      code: 'VALIDATION_ERROR', message: '입력값을 확인해 주세요.', requestId: 'r',
      details: [{ field: 'name', reason: '1~50자로 적어주세요.' }],
    }, { status: 400 }))
    const user = userEvent.setup()
    at('/#business')

    await waitFor(() => expect(screen.getByLabelText('가게 이름')).toBeInTheDocument())
    await user.type(screen.getByLabelText('가게 이름'), 'x')
    await user.type(screen.getByLabelText('최소 유지 희망 잔액'), '3000000')
    await user.click(screen.getByRole('button', { name: /^등록하기$/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('1~50자로 적어주세요.')
    expect(window.location.hash).toBe('#business')
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })

  it('목록이 있으면 입력란은 접혀 있고 새 가게 등록하기를 눌러야 펼쳐진다', async () => {
    stubFetch(twoBusinesses())
    const user = userEvent.setup()
    at('/#business')

    await screen.findByRole('radio', { name: /로컬카페 역삼점/ })
    const list = within(screen.getByRole('radiogroup', { name: '등록한 가게' }))
    expect(list.getByRole('radio', { name: /로컬카페 역삼점/ })).toBeInTheDocument()

    const toggle = screen.getByRole('button', { name: /새 가게 등록하기/ })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    await user.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByLabelText('가게 이름')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^등록하기$/ })).toBeInTheDocument()
  })

  it('고를 가게가 없으면 입력란을 처음부터 펼쳐 둔다', async () => {
    stubFetch(empty())
    at('/#business')

    // 목록 응답이 비어 있다는 것을 안 뒤에 펼친다.
    await waitFor(() => expect(screen.getByRole('button', { name: /새 가게 등록하기/ }))
      .toHaveAttribute('aria-expanded', 'true'))
  })
})
