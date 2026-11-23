import React from 'react'
import './designReadiness.test-fixture'
import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { PrototypeV7App } from './PrototypeV7App'
import { confirmMergedRipples } from './renderPrototype'

// 로그인·회원가입 화면(FE-001-1)이 TanStack 뮤테이션을 쓰므로 앱과 같은 Provider 안에서 렌더한다.
const mount = () => render(
  <QueryClientProvider client={new QueryClient({ defaultOptions: { mutations: { retry: false } } })}>
    <PrototypeV7App editorLive={false} />
  </QueryClientProvider>,
)

const prototypeRoutes = [
  'intro',
  'login',
  'signup',
  'reset',
  'reset-sent',
  'reset-new',
  'guide',
  'connect',
  'connect-fin',
  'connect-bank',
  'connect-card',
  'connect-delivery',
  'connect-done',
  'sync',
  'twin',
  'twin-review',
  'transaction-review',
  'first',
  'first-flow',
  'first-anomaly',
  'month-detail',
  'sim-intro',
  'sim-pick',
  'sim-when',
  'sim-type',
  'sim-place',
  'sim-result',
  'sim-empty',
  'saved',
  'aichat',
  'dash-plan',
  'mypage',
] as const

beforeAll(() => {
  window.scrollTo = vi.fn()
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.unstubAllGlobals()
  window.location.hash = ''
})

describe('PrototypeV7App design interactions (readiness fixture; live HTTP gates tested separately)', () => {
  it('redirects the removed recurring review route to transaction classification', () => {
    window.history.replaceState(null, '', '/#twin-review')
    mount()
    expect(window.location.hash).toBe('#transaction-review')
    expect(screen.getByRole('region', { name: '거래 확인' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '선택 후보 확인' })).not.toBeInTheDocument()
    act(() => {
      window.location.hash = 'twin-review'
      window.dispatchEvent(new HashChangeEvent('hashchange'))
    })
    expect(window.location.hash).toBe('#transaction-review')
  })

  it.each(['ai', 'ask'])('예전 자연어 #%s 주소는 기존 카드 선택 흐름으로 복구한다', async (route) => {
    window.location.hash = route
    const user = userEvent.setup()
    mount()

    await user.click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
    expect(window.location.hash).toBe('#sim-pick')
    expect(screen.getByRole('button', { name: /2장으로 시작/ })).toBeInTheDocument()

    act(() => {
      window.location.hash = route
      window.dispatchEvent(new HashChangeEvent('hashchange'))
    })
    expect(window.location.hash).toBe('#sim-intro')
    expect(screen.getByRole('button', { name: /시뮬레이션 시작하기/ })).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('데이터 분석은 연결 전 가짜 진행이나 자동 완료를 표시하지 않는다', async () => {
    vi.useFakeTimers()
    window.location.hash = 'sync'
    mount()
    await act(async () => {
      await vi.advanceTimersByTimeAsync(12000)
    })
    expect(
      screen.getByRole('heading', { name: '저장된 가게 자료를 분석할 준비를 해요' }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
    expect(screen.queryByText(/초 남음|곧 이동합니다/)).not.toBeInTheDocument()
    expect(window.location.hash).toBe('#sync')
  })

  it('원본과 같은 React 18.3.1 런타임을 사용한다', () => {
    expect(React.version).toBe('18.3.1')
  })

  it.each(prototypeRoutes)('#%s 화면을 독립적으로 렌더링한다', (route) => {
    vi.useFakeTimers()
    window.location.hash = route

    const result = mount()

    expect(result.container.firstElementChild).toBeInTheDocument()
  })

  it('로그인에서 회원가입 화면으로 이동한다', async () => {
    window.location.hash = 'login'
    const user = userEvent.setup()
    mount()

    await user.click(screen.getByRole('link', { name: '회원가입' }))

    expect(screen.getByText('회원가입', { selector: 'span' })).toBeInTheDocument()
    // 약관 동의는 사용자가 눌러야 한다 (FE-001-1). 프로토타입의 기본 켜짐은 데모 값이었다.
    expect(screen.getByRole('button', { name: /가입하고 시작하기/ })).toBeDisabled()
    await user.click(screen.getByText(/서비스 이용약관과 개인정보 처리방침에 동의해요/))
    // 동의만으로는 열리지 않는다 — 본인인증이 가입의 선행 조건이다 (FE-023 · FR-AUTH-007).
    expect(screen.getByRole('button', { name: /가입하고 시작하기/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: '휴대폰 본인인증' })).toBeInTheDocument()
  })

  /** FE-001-1 — 로그인은 서버 판정을 거친다. 실패하면 연결 안내로 넘어가지 않는다 (가짜 성공 제거). */
  it('로그인이 거절되면 연결 안내 화면으로 넘어가지 않는다', async () => {
    window.location.hash = 'login'
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(
      { code: 'INVALID_CREDENTIALS', message: '이메일 또는 비밀번호가 올바르지 않습니다.', requestId: 'r' }, { status: 401 })))
    const user = userEvent.setup()
    mount()

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.type(screen.getByLabelText('비밀번호'), 'wrong')
    await user.click(screen.getByRole('button', { name: /^로그인/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('올바르지 않습니다')
    expect(screen.queryByRole('button', { name: /연결 시작하기/ })).not.toBeInTheDocument()
  })

  it('POS 연결 순서를 세 단계로 알려주고, 넣을 이미지가 없는 캡처 자리는 두지 않는다', () => {
    window.location.hash = 'connect'
    mount()

    expect(screen.getByText('설정 → 기타설정 → 서비스 연동')).toBeInTheDocument()
    expect(screen.getByText('[서비스 코드로 연결] 누르기')).toBeInTheDocument()
    expect(screen.getByText('서비스 코드 입력 후 매장 확인')).toBeInTheDocument()
    // 실제 연동 안내처럼 읽힌다. 서비스 코드와 복사 버튼은 남는다 (Spec 2026-09-26 §7).
    expect(screen.getByText('토스 POS를 연결해 주세요')).toBeInTheDocument()
    expect(screen.getByText('ASG-4821-K9')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '코드 복사' })).toBeInTheDocument()
    expect(screen.queryByText(/예시|실제 POS|실제 코드|실제 연결에서는/)).not.toBeInTheDocument()
    // 빈 상자 셋이 화면 높이의 3분의 1을 먹고 스크롤을 만들었다 (S15P21A308-466).
    expect(document.querySelectorAll('image-slot')).toHaveLength(0)
  })

  it('카드 선택부터 배치 확정 후 명시적인 결과 예시 보기까지 이어진다', async () => {
    window.location.hash = 'sim-pick'
    const user = userEvent.setup()
    mount()

    await user.click(screen.getByRole('button', { name: /2장으로 시작/ }))
    expect(screen.getByText('언제부터 몇 달 하실 건지 정해주세요')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.getByText('무엇을 먼저 챙길까요?')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(screen.getByText('카드를 옮기며 1년을 맞춰보세요')).toBeInTheDocument()

    // 합산된 나비효과 비율은 확인해야 적용된다 (BR-042).
    await confirmMergedRipples(user)

    await user.click(screen.getByRole('button', { name: /결과 보기/ }))
    expect(screen.getByText('이 배치로 결과를 볼까요?')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /이 배치로 확정/ }))
    expect(screen.getByText('아직 실제 계산에 연결되지 않았어요.')).toBeInTheDocument()
    expect(window.location.hash).toBe('#sim-place')
    await user.click(screen.getByRole('button', { name: '결과 예시 보기' }))
    expect(screen.getByText('시뮬레이션 예측 · 통장은 이렇게 흘러갈 것 같아요')).toBeInTheDocument()
  })

  it('해시 변경 시 해당 프로토타입 화면으로 이동한다', () => {
    window.location.hash = 'login'
    mount()

    act(() => {
      window.location.hash = 'sim-empty'
      window.dispatchEvent(new HashChangeEvent('hashchange'))
    })

    expect(screen.getByText('아직 분석할 결과가 없어요')).toBeInTheDocument()
  })

  it('결과 화면은 원본 구성을 유지하고 FE-009 그래프·표와 342 리포트를 함께 표시한다', async () => {
    window.location.hash = 'sim-result'
    const user = userEvent.setup()
    mount()

    expect(screen.getByText('시뮬레이션 예측 · 통장은 이렇게 흘러갈 것 같아요')).toBeInTheDocument()
    expect(screen.getByText('왜 이렇게 됐고, 어떻게 개선하면 좋을까?')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))

    const table = screen.getByRole('region', { name: '월별 숫자 표 스크롤' })
    expect(table).toHaveTextContent('월별 순현금흐름 비교 · 단위 원')
    expect(table).toHaveTextContent('현재 계획')
    expect(table).toHaveTextContent('계획을 안 할 때')
    expect(table).toHaveTextContent('계획으로 달라지는 돈')
    expect(table).toHaveTextContent('작년 같은 달')
    expect(screen.getByRole('button', { name: '표 접기' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /이 계획을 목표로 저장/ })).toBeEnabled()
    expect(screen.getByText(/방금 편집한 배치의 계산 결과가 아닙니다/)).toBeInTheDocument()
    expect(screen.getByText('11월 25일에는 420만원까지 내려가요')).toBeInTheDocument()
    expect(screen.getByText('직원 채용을 12월로 옮기면')).toBeInTheDocument()
    expect(
      screen.getByText(/화면 확인용 예시이며, 실제로 계산한 결과가 아니에요/),
    ).toBeInTheDocument()
    expect(screen.getByText('계산에 사용한 자료와 조건 보기')).toBeInTheDocument()
    await user.click(screen.getAllByRole('button', { name: /배치 다시 하기/ })[0]!)
    expect(screen.getByText('카드를 옮기며 1년을 맞춰보세요')).toBeInTheDocument()
  })
})
