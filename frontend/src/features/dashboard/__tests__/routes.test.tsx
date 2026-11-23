import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import { monthDetailHash, readMonthCursor } from '@/features/twin/monthSelection'
import { useSession } from '@/features/auth'

/**
 * 보호 화면은 로그인한 사장님을 전제로 한다 (FR-AUTH-003).
 *
 * 세션 없이 보호 화면을 열면 앱이 로그인 화면으로 보낸다 —
 * Spec `docs/specs/2026-09-22-assumption-form-prefill.md` §B.
 * 아래 라우팅 테스트들이 검증하는 것은 경로·해시 처리이므로 세션을 먼저 만들어 둔다.
 */
const signIn = () =>
  useSession.setState({ user: { userId: 'usr_1', email: null, nickname: 'owner' }, accessToken: 'a' })

afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  window.history.replaceState(null, '', '/')
})

const app = () => (
  <AppProviders>
    <App />
  </AppProviders>
)

/** 세션이 사라진 뒤 보호 화면을 그리면 모든 조회가 401 로 튕기며 화면이 "자료 부족" 으로 보인다. */
it.each(['#dash-plan', '#first', '#transaction-review', '#mypage', '#saved', '#sync'])(
  '세션이 없으면 보호 화면 %s 대신 로그인 화면으로 보낸다',
  (hash) => {
    window.history.replaceState(null, '', `/${hash}`)
    render(app())

    expect(window.location.hash).toBe('#login')
    expect(screen.getByLabelText('이메일')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '다른 계획 만들기' })).not.toBeInTheDocument()
  },
)

it.each(['#login', '#signup', '#reset', '#intro'])('세션이 없어도 공개 화면 %s 은 그대로 연다', (hash) => {
  window.history.replaceState(null, '', `/${hash}`)
  render(app())

  expect(window.location.hash).toBe(hash)
})

/**
 * 해시가 없으면 앱이 인트로를 그린다. 처음 온 사람을 로그인으로 밀지 않는다.
 * 소셜 콜백도 해시가 없다 — OAuth 리다이렉트 주소에는 `#fragment` 를 쓸 수 없다.
 */
it('세션이 없어도 해시 없는 주소는 로그인으로 가로채지 않는다', () => {
  window.history.replaceState(null, '', '/')
  render(app())

  expect(window.location.hash).toBe('')
})

it('보는 중 세션이 끊기면 로그인 화면으로 옮긴다', () => {
  signIn()
  window.history.replaceState(null, '', '/#dash-plan')
  render(app())
  expect(screen.getByRole('button', { name: '다른 계획 만들기' })).toBeInTheDocument()

  act(() => {
    useSession.getState().clear()
  })

  expect(window.location.hash).toBe('#login')
  expect(screen.getByLabelText('이메일')).toBeInTheDocument()
})

it('/#dash-plan은 현재 적용 결과가 없을 때 예시 계획으로 대체하지 않는다', () => {
  signIn()
  window.history.replaceState(null, '', '/#dash-plan')
  render(app())
  expect(screen.queryByLabelText('맞춤 계획 일정')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '계획 수정하기' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '다른 계획 만들기' })).toBeEnabled()
  expect(screen.queryByRole('img', { name: /비교 보기/ })).not.toBeInTheDocument()
})

it('상단 시뮬레이션 메뉴는 실제 적용 계획을 열고 하위 실행 메뉴는 편집 진입을 유지한다', async () => {
  signIn()
  window.history.replaceState(null, '', '/#first')
  render(app())
  await userEvent.click(screen.getByRole('button', { name: '시뮬레이션 대시보드' }))
  expect(window.location.hash).toBe('#dash-plan')
  expect(screen.getByRole('heading', { name: '현재 적용 계획' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '시뮬레이션 돌려보기' }))
  expect(window.location.hash).toBe('#sim-intro')
})

const detailHash = monthDetailHash({
  scope: { userId: 'usr_reload', businessId: 'biz_reload', storeId: 'str_reload' },
  version: 18,
  month: '2026-08',
})

it('진단 별칭 경로를 새로 마운트해도 유효한 동결 월·버전 상세 선택을 보존한다', () => {
  signIn()
  window.history.replaceState(null, '', `/diagnosis${detailHash}`)
  const first = render(app())
  expect(window.location.hash).toBe(detailHash)
  expect(screen.getByRole('heading', { name: '2026-08 거래 내역' })).toBeInTheDocument()
  first.unmount()
  render(app())
  expect(window.location.hash).toBe(detailHash)
  expect(readMonthCursor(window.location.hash)).toEqual({
    scope: { userId: 'usr_reload', businessId: 'biz_reload', storeId: 'str_reload' },
    version: 18,
    month: '2026-08',
  })
  expect(screen.getByRole('heading', { name: '2026-08 거래 내역' })).toBeInTheDocument()
})

it.each([
  ['/diagnosis', '#first'],
  ['/diagnosis#month-detail?version=18&month=2026-08', '#first'],
  [`/diagnosis${detailHash.replace('2026-08', '2026-13')}`, '#first'],
  [`/me${detailHash}`, '#mypage'],
])('별칭 %s의 기본 화면과 잘못된 상세 선택 처리를 유지한다', (url, hash) => {
  signIn()
  window.history.replaceState(null, '', url)
  render(app())
  expect(window.location.hash).toBe(hash)
})

it('기존 디자인 컴포넌트의 명시적인 예시 비교·전망 전환을 보존한다', async () => {
  const user = userEvent.setup()
  const Dashboard = prototypeWindow.Dashboard
  render(<Dashboard applied="예시 계획" />)
  expect(screen.getByRole('img', { name: /비교 보기/ })).toBeInTheDocument()
  expect(screen.getByText('월별 수치를 표로 보기')).toBeInTheDocument()
  expect(screen.getByText('상세 수치와 데이터 기준')).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: '전망 보기' }))
  expect(screen.getByRole('img', { name: /전망 보기/ })).toBeInTheDocument()
})
