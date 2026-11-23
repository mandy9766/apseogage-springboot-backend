import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { SELECTED_BUSINESS_STORAGE_KEY, useSelectedBusiness } from '@/features/business'

/**
 * FE-002 — 앱 셸이 보여주는 가게가 로그인한 계정의 것인가 (FR-AUTH-005 · BR-033),
 * 그리고 배포 화면에 프로토타입용 전체 화면 이동 바가 없는가 (NFR-033).
 *
 * 서버는 fetch 스텁이다. 판정은 서버가 하므로 "응답을 셸이 어떻게 다루는가"만 본다.
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

/** 계정·가게 표시는 계정 행에 있다. 질의를 그 행으로 한정한다. */
function accountRow() {
  const row = document.querySelector('.prototype-account-row')
  if (!row) throw new Error('앱 셸의 계정 행을 찾지 못했다')
  return within(row as HTMLElement)
}

/**
 * BIZ-04 목록과 BIZ-02 상세를 답한다. 나머지 호출은 빈 객체로 흘린다 —
 * 셸 밖 화면이 부르는 것까지 흉내내지 않는다.
 *
 * 둘을 가르는 이유: **업종은 목록에 없다.** `BusinessSummary` 는 businessId·name·role·
 * primaryStoreId 뿐이라, 셸은 선택한 사업장만 BIZ-02 로 따로 읽는다.
 */
function stubBusinesses(body: unknown, init?: ResponseInit, detail?: unknown) {
  const fetchMock = vi.fn((input: RequestInfo | URL) => {
    const url = String(typeof input === 'string' ? input : input instanceof URL ? input : input.url)
    if (/\/alerts\?/.test(url)) {
      return Promise.resolve(Response.json({ content: [], unreadCount: 0, page: { number: 0, size: 20, totalElements: 0, totalPages: 0 } }))
    }
    if (/\/businesses\/[^/]+$/.test(url)) {
      return Promise.resolve(Response.json(detail ?? {}, detail ? undefined : { status: 404 }))
    }
    if (url.includes('/businesses')) {
      return Promise.resolve(
        body instanceof Error ? Promise.reject(body) : Response.json(body, init),
      ) as Promise<Response>
    }
    return Promise.resolve(Response.json({}))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function signedIn() {
  useSession.getState().signIn(
    { accessToken: 'a', refreshToken: 'r', user: { userId: 'usr_1', email: 'owner@example.com', nickname: '박사장' } },
    true,
  )
}

const page = (content: unknown[]) => ({
  content,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: 1, hasNext: false },
})

const MANGWON = { businessId: 'biz_01', name: '망원점', role: 'OWNER', primaryStoreId: 'str_01' }
const YEONNAM = { businessId: 'biz_02', name: '연남점', role: 'OWNER', primaryStoreId: 'str_02' }

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  useSelectedBusiness.setState({ businessId: null })
  window.localStorage.clear()
  window.history.replaceState(null, '', '/')
})

describe('앱 셸의 사업장 표시 (FR-AUTH-005)', () => {
  it('로그인한 계정의 가게 이름을 보여준다 — 프로토타입 데모 값은 없다', async () => {
    stubBusinesses(page([MANGWON, YEONNAM]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('망원점')).toBeInTheDocument())
    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
  })

  it('업종은 목록이 아니라 BIZ-02 상세에서 읽어 보여준다', async () => {
    const fetchMock = stubBusinesses(page([MANGWON]), undefined, {
      businessId: 'biz_01', name: '망원점', industry: 'CAFE', minimumReserveAmount: 3000000,
    })
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('카페')).toBeInTheDocument())
    const urls = fetchMock.mock.calls.map(([input]) => String(input))
    expect(urls).toContain('/api/v1/businesses/biz_01')
  })

  it('상세를 아직 못 읽었으면 업종을 지어내지 않는다', async () => {
    // 상세 응답 없음 — 목록에는 업종이 없으므로 라벨이 뜰 근거가 없다
    stubBusinesses(page([MANGWON]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('망원점')).toBeInTheDocument())
    for (const label of ['카페', '음식점', '베이커리', '주점', '그 외']) {
      expect(accountRow().queryByText(label)).not.toBeInTheDocument()
    }
  })

  it('다른 가게를 고르면 선택이 바뀐다', async () => {
    stubBusinesses(page([MANGWON, YEONNAM]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_01'))

    await userEvent.click(screen.getByRole('button', { name: /망원점/ }))
    const list = await screen.findByRole('listbox', { name: '사업장 선택' })
    await userEvent.click(within(list).getByRole('option', { name: /연남점/ }))

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_02'))
    expect(window.localStorage.getItem(SELECTED_BUSINESS_STORAGE_KEY)).toBe('biz_02')
  })

  it('가게가 하나뿐이면 고를 것이 없으므로 드롭다운을 열지 않는다', async () => {
    stubBusinesses(page([MANGWON]))
    signedIn()
    at('/#first')

    const button = await screen.findByRole('button', { name: /망원점/ })
    await userEvent.click(button)

    expect(screen.queryByRole('listbox', { name: '사업장 선택' })).not.toBeInTheDocument()
  })

  it('가게가 없으면 사업장 영역을 감춘다 (온보딩 미완)', async () => {
    stubBusinesses(page([]))
    signedIn()
    at('/#first')

    // 알림·마이페이지는 그대로 있고 사업장 자리만 비어야 한다
    await waitFor(() => expect(accountRow().getByText('마이페이지')).toBeInTheDocument())
    expect(screen.queryByRole('listbox', { name: '사업장 선택' })).not.toBeInTheDocument()
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })

  it('목록 조회가 실패하면 사유를 보여주고 가짜 이름을 만들지 않는다', async () => {
    stubBusinesses({ code: 'INTERNAL_ERROR', message: '일시적인 오류' }, { status: 500 })
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('가게 정보를 불러오지 못했어요')).toBeInTheDocument())
    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })
})

describe('복원값 검증 (BR-033)', () => {
  it('저장된 businessId 가 이 계정 목록에 없으면 쓰지 않고 첫 가게를 보여준다', async () => {
    window.localStorage.setItem(SELECTED_BUSINESS_STORAGE_KEY, 'biz_of_another_account')
    stubBusinesses(page([MANGWON, YEONNAM]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_01'))
    expect(accountRow().getByText('망원점')).toBeInTheDocument()
  })

  it('저장된 가게가 목록에 있으면 그 가게로 되살린다', async () => {
    window.localStorage.setItem(SELECTED_BUSINESS_STORAGE_KEY, 'biz_02')
    stubBusinesses(page([MANGWON, YEONNAM]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('연남점')).toBeInTheDocument())
    expect(useSelectedBusiness.getState().businessId).toBe('biz_02')
  })
})

describe('맥락형 이동 (NFR-033)', () => {
  it('배포 화면에 프로토타입용 전체 화면 이동 바가 없다', async () => {
    stubBusinesses(page([MANGWON]))
    signedIn()
    at('/#first')

    await waitFor(() => expect(accountRow().getByText('망원점')).toBeInTheDocument())

    // 주 메뉴 3개는 맥락형 이동이라 남는다. 프로토타입 화면 목록을 통째로 늘어놓는 바는 없어야 한다
    expect(screen.getByRole('button', { name: '내 가게 진단' })).toBeInTheDocument()
    for (const label of ['시뮬레이션 결과', '연결 완료', '트윈 리포트', '온보딩']) {
      expect(screen.queryByRole('button', { name: label })).not.toBeInTheDocument()
    }
  })
})
