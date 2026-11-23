import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'

/**
 * FE-022 — 마이페이지가 실제 사업장을 보여주는가 (FR-AUTH-005 · BR-033),
 * 그리고 계약이 없는 구획을 **미연동으로 정직하게** 표시하는가.
 *
 * 인수 기준: 데모 계산·예시 숫자·가짜 저장 성공은 복사하지 않는다
 * (`docs/FRONTEND_PROTOTYPE_CONTRACT.md` §10).
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

/** BIZ-04 목록 · BIZ-02 상세 · AUTH-11 로그인 수단을 답한다. */
function stubApi({ list, detail }: { list?: unknown; detail?: unknown } = {}) {
  const fetchMock = vi.fn((input: RequestInfo | URL) => {
    const url = String(typeof input === 'string' ? input : input instanceof URL ? input : input.url)
    if (url.includes('/notification-preferences')) return Promise.resolve(Response.json({ code: 'SERVICE_UNAVAILABLE', message: '설정 조회 실패' }, { status: 503 }))
    if (url.includes('/auth/identities')) {
      return Promise.resolve(Response.json({ identities: [], identityVerified: false }))
    }
    if (/\/businesses\/[^/]+$/.test(url)) {
      return Promise.resolve(Response.json(detail ?? {}, detail ? undefined : { status: 404 }))
    }
    if (url.endsWith('/data-sources')) return Promise.resolve(Response.json({ sources: [] }))
    if (url.includes('/businesses')) {
      return Promise.resolve(Response.json(list ?? page([])))
    }
    return Promise.resolve(Response.json({}))
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

const page = (content: unknown[]) => ({
  content,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: 1, hasNext: false },
})

const MANGWON = { businessId: 'biz_01', name: '망원점', role: 'OWNER', primaryStoreId: 'str_01' }
const YEONNAM = { businessId: 'biz_02', name: '연남점', role: 'MANAGER', primaryStoreId: null }
const DETAIL = { businessId: 'biz_01', name: '망원점', industry: 'CAFE', minimumReserveAmount: 3000000 }

function signedIn() {
  useSession.getState().signIn(
    { accessToken: 'a', refreshToken: 'r', user: { userId: 'usr_1', email: 'owner@example.com', nickname: '박사장' } },
    true,
  )
}

/** 탭을 고른다. 탭 버튼은 마이페이지 본문에 있다. */
async function openTab(name: string) {
  await userEvent.click(await screen.findByRole('button', { name }))
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  useSelectedBusiness.setState({ businessId: null })
  window.localStorage.clear()
  window.history.replaceState(null, '', '/')
})

describe('복수 사업장 (FR-AUTH-005 · BR-033)', () => {
  it('실제 사업장 목록과 역할을 보여준다 — 프로토타입 데모 가게는 없다', async () => {
    stubApi({ list: page([MANGWON, YEONNAM]), detail: DETAIL })
    signedIn()
    at('/#mypage')

    await waitFor(() => expect(screen.getByRole('group', { name: '지금 보고 있는 가게' })).toBeInTheDocument())
    const switcher = screen.getByRole('group', { name: '지금 보고 있는 가게' })
    expect(within(switcher).getByRole('button', { name: '망원점' })).toBeInTheDocument()
    expect(within(switcher).getByRole('button', { name: '연남점' })).toBeInTheDocument()

    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
    expect(screen.queryByText(/김철수/)).not.toBeInTheDocument()
  })

  it('가게를 바꾸면 앱 셸과 같은 store 가 바뀐다', async () => {
    stubApi({ list: page([MANGWON, YEONNAM]), detail: DETAIL })
    signedIn()
    at('/#mypage')

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_01'))

    const switcher = screen.getByRole('group', { name: '지금 보고 있는 가게' })
    await userEvent.click(within(switcher).getByRole('button', { name: '연남점' }))

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_02'))
  })

  it('계정 탭의 내 가게 목록도 같은 목록이고 역할을 보여준다', async () => {
    stubApi({ list: page([MANGWON, YEONNAM]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('계정')

    const list = await screen.findByRole('group', { name: '내 가게' })
    expect(within(list).getByText('망원점')).toBeInTheDocument()
    expect(within(list).getByText('사장님')).toBeInTheDocument()
    expect(within(list).getByText('연남점')).toBeInTheDocument()
    expect(within(list).getByText('관리자')).toBeInTheDocument()
  })

  it('최소 유지 잔액은 BIZ-02 가 준 값이다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')

    await waitFor(() => expect(screen.getByText('3,000,000원')).toBeInTheDocument())
  })

  it('상세를 못 읽으면 최소 유지 잔액을 지어내지 않는다', async () => {
    stubApi({ list: page([MANGWON]) })
    signedIn()
    at('/#mypage')

    await waitFor(() => expect(screen.getByText('최소 유지 잔액')).toBeInTheDocument())
    expect(screen.queryByText(/원$/)).not.toBeInTheDocument()
    expect(screen.queryByText('0원')).not.toBeInTheDocument()
  })

  it('목록 조회가 실패하면 사유를 보여주고 가짜 가게를 만들지 않는다', async () => {
    const fetchMock = vi.fn((input: RequestInfo | URL) => {
      const url = String(typeof input === 'string' ? input : input instanceof URL ? input : input.url)
      if (url.includes('/auth/identities')) {
        return Promise.resolve(Response.json({ identities: [], identityVerified: false }))
      }
      return Promise.resolve(Response.json({ code: 'INTERNAL_ERROR' }, { status: 500 }))
    })
    vi.stubGlobal('fetch', fetchMock)
    signedIn()
    at('/#mypage')

    await waitFor(() => expect(screen.getAllByText('가게 정보를 불러오지 못했어요').length).toBeGreaterThan(0))
    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })
})

describe('데이터 소스 조회와 미지원 변경', () => {
  it('구획은 원래 위치에 남기고 지어낸 계좌·시각을 보여주지 않는다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')

    // 구획 자체는 남는다
    await waitFor(() => expect(screen.getByText('카드 단말기')).toBeInTheDocument())
    expect(screen.getByText('계좌')).toBeInTheDocument()

    // 서버가 준 적 없는 값은 없다
    expect(screen.queryByText(/신한은행/)).not.toBeInTheDocument()
    expect(screen.queryByText(/국민은행/)).not.toBeInTheDocument()
    expect(screen.queryByText(/카카오뱅크/)).not.toBeInTheDocument()
    expect(screen.queryByText('오늘 14:03')).not.toBeInTheDocument()
    expect(screen.queryByText(/123-45-00000/)).not.toBeInTheDocument()
  })

  it('파일 직접 수집은 비활성이고 실제 계좌·카드 추가는 활성이다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')

    const sales = within(screen.getByRole('group', { name: '카드 단말기' }))
    expect(await sales.findByRole('button', { name: '지금 받기' })).toBeDisabled()
    expect(sales.getByText(/직접 수집은 계좌·보유 카드만 지원/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '계좌 추가' })).toBeEnabled()
    expect(await within(screen.getByRole('group', { name: '보유 카드' })).findByRole('button', { name: '카드 추가' })).toBeEnabled()
  })
})

describe('알림 동의 조회 실패와 미지원 기능', () => {
  it('설정을 받지 못한 유형별 토글은 비활성이다 (FR-ALERT-007)', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('알림')

    const toggle = await screen.findByRole('switch', { name: '현금이 부족해질 것 같을 때' })
    expect(toggle).toBeDisabled()
    expect(await screen.findByRole('alert')).toHaveTextContent('알림 설정을 불러오지 못했어요')
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeEnabled()
  })

  it('조회에 실패하면 누른다고 켜지지 않는다 — 가짜 저장 성공을 만들지 않는다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('알림')

    const toggle = await screen.findByRole('switch', { name: '활성 계획 재평가 알림' })
    expect(toggle).toBeDisabled()
    await userEvent.click(toggle)

    expect(toggle).toHaveAttribute('aria-checked', 'false')
  })

  it('미지원 채널과 채널 선택 구획은 표시하지 않는다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('알림')

    expect(screen.getByText('어떤 걸 알려드릴까요')).toBeInTheDocument()
    for (const name of ['앱 알림', '모바일 Push', '카카오 알림톡', '이메일']) {
      expect(screen.queryByRole('switch', { name })).not.toBeInTheDocument()
    }
    expect(screen.queryByText('어떻게 받을까요')).not.toBeInTheDocument()
    expect(screen.queryByText('Medium')).not.toBeInTheDocument()
  })

  it('데모 연락처를 보여주지 않는다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('알림')

    expect(screen.getByText('어떤 걸 알려드릴까요')).toBeInTheDocument()
    expect(screen.queryByText('010-1234-5678')).not.toBeInTheDocument()
    expect(screen.queryByText(/chulsoo\.kim/)).not.toBeInTheDocument()
  })
})

describe('계정 탭의 남은 데모 숫자', () => {
  it('받아온 적 없는 거래 건수·멤버를 지어내지 않는다', async () => {
    stubApi({ list: page([MANGWON]), detail: DETAIL })
    signedIn()
    at('/#mypage')
    await openTab('계정')

    await waitFor(() => expect(screen.getByText('쌓인 거래')).toBeInTheDocument())
    expect(screen.queryByText('3,182건')).not.toBeInTheDocument()
    expect(screen.queryByText('박OO')).not.toBeInTheDocument()
    expect(screen.queryByText(/2025\.09\.01/)).not.toBeInTheDocument()
    expect(screen.queryByText('자료 내려받기')).not.toBeInTheDocument()
    expect(screen.queryByText('들어온 기록')).not.toBeInTheDocument()
    expect(screen.queryByText('사람 초대')).not.toBeInTheDocument()
    expect(screen.queryByText('함께 쓰는 사람 초대')).not.toBeInTheDocument()
  })
})
