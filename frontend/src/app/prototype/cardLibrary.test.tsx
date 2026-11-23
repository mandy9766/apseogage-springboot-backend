import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { renderPrototype } from './renderPrototype'
import { cardsFromLegacy } from '@/features/scenario-draft/cardDraft'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

beforeAll(() => {
  window.scrollTo = vi.fn()
})
afterEach(() => {
  cleanup()
  window.location.hash = ''
})

const openPick = () => {
  window.location.hash = 'sim-pick'
  renderPrototype()
  return userEvent.setup()
}
const amountInput = () => screen.getByRole('textbox', { name: '직원 채용 금액 (만원)' })

describe('S15P21A308-302 / FE-012 카드 라이브러리', () => {
  it('전체 탭이 있고, 매장 업종(카페) 카드가 공통 카드와 함께 보인다 (FR-SCN-025)', async () => {
    const user = openPick()
    await user.click(screen.getByRole('button', { name: /^전체/ }))
    expect(screen.getAllByText('직원 채용').length).toBeGreaterThan(0)
    expect(screen.getByText('원두 거래처 변경')).toBeInTheDocument()
    expect(screen.queryByText('오븐 교체')).not.toBeInTheDocument()
  })

  it('한 번에 나가는 돈은 "한 번", 매달은 "매월" 로 표시하고 절감은 양수다', async () => {
    const user = openPick()
    await user.click(screen.getByRole('button', { name: /^매장 · 설비/ }))
    expect(screen.getByRole('button', { name: /한 번.*-500만원/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /^자금 · 고정비/ }))
    expect(screen.getByRole('button', { name: /매월.*\+20만원/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /^인력/ }))
    expect(screen.getByRole('button', { name: /매월.*-280만원/ })).toBeInTheDocument()
  })

  it('금액 입력은 부호를 받지 않고, 빈 값은 — 로 남아 다시 고칠 수 있다 (완료 기준 1·3)', async () => {
    const user = openPick()
    await user.click(screen.getAllByTitle('금액 고치기')[0]!)
    await user.clear(amountInput())
    await user.type(amountInput(), '-280{Enter}')
    expect(screen.getByRole('alert')).toBeInTheDocument()
    expect(amountInput()).toBeInTheDocument()

    await user.clear(amountInput())
    await user.type(amountInput(), '{Enter}')
    expect(screen.queryByRole('textbox', { name: '직원 채용 금액 (만원)' })).not.toBeInTheDocument()
    const cleared = screen.getAllByTitle('금액 고치기')[0]!
    expect(cleared).toHaveTextContent('—')

    await user.click(cleared)
    await user.type(amountInput(), '1.5{Enter}')
    expect(screen.getByRole('button', { name: /-1.5만원/ })).toBeInTheDocument()
  })

  it('카드를 직접 만들면 분류 제안을 받고, AI 가 없으면 추정 분류로 표시하며 금액을 채우지 않는다', async () => {
    const user = openPick()
    await user.click(screen.getByRole('button', { name: /^직접 입력/ }))
    await user.type(
      screen.getByPlaceholderText('무엇을 하실 건가요? (예: 커피 트럭 운영)'),
      '인스타 광고{Enter}',
    )
    expect(await screen.findByText('추정 분류 · 판매 · 마케팅')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /매월.*—/ })).toBeInTheDocument()
    // 금액을 넣기 전에는 다음 단계로 가지 않는다 — 가정값(-150만원 폴백)으로 대체하지 않는다 (FR-SCN-004)
    const next = screen.getByRole('button', { name: /금액을 입력해주세요 \(1장\)/ })
    expect(next).toBeDisabled()
    await user.click(screen.getByTitle('금액 고치기'))
    await user.type(screen.getByRole('textbox', { name: '인스타 광고 금액 (만원)' }), '30{Enter}')
    expect(screen.getByRole('button', { name: /-30만원/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /3장으로 시작/ })).toBeEnabled()
  })

  it('검색은 한 카드를 한 번만 내놓는다 — 표시용 전체 탭이 검색 원본에 섞이지 않는다', async () => {
    // 전체 탭은 모든 프리셋을 한 벌 더 갖고 있다. 검색이 그 배열까지 훑으면 같은 카드가
    // 두 번 들어오고, key 가 이름이라 React 가 행을 정리하지 못해 검색어를 좁혀도 남는다.
    const user = openPick()
    await user.type(screen.getByPlaceholderText('카드 검색'), '직원 채용')

    expect(screen.getAllByTitle('금액 고치기')).toHaveLength(1)
  })

  it('검색어를 좁히면 이전 결과가 남지 않는다', async () => {
    const user = openPick()
    const box = screen.getByPlaceholderText('카드 검색')
    await user.type(box, '직원')
    const wide = screen.getAllByTitle('금액 고치기').length
    await user.type(box, ' 채용')

    expect(screen.getAllByTitle('금액 고치기').length).toBeLessThan(wide)
    expect(screen.getAllByTitle('금액 고치기')).toHaveLength(1)
  })

  it.each([
    ['0.0001', '-0.0001만원'],
    ['0.0009', '-0.0009만원'],
    ['0.001', '-0.001만원'],
    ['1.5', '-1.5만원'],
  ])('%s만원을 저장하면 화면도 그대로 보여준다 — 반올림해 0 으로 만들지 않는다 (FR-NORM-003)', async (typed, shown) => {
    // 입력은 만원 소수 넷째 자리까지 받는다. 표시가 기본 자릿수로 반올림하면
    // 1 원이 -0만원이 되어, 저장한 값과 화면이 어긋난다.
    const user = openPick()
    await user.click(screen.getAllByTitle('금액 고치기')[0]!)
    await user.clear(amountInput())
    await user.type(amountInput(), typed + '{Enter}')

    expect(screen.getAllByTitle('금액 고치기')[0]).toHaveTextContent(shown)
  })

  it('사용자 정의 카드의 일회성 분류가 초안까지 간다 (FR-AI-013)', async () => {
    // 화면은 분류 결과의 effectType 을 "한 번"/"매월" 단위 문자열로만 쓰고 버렸다.
    // 그래서 초안 어댑터가 모든 사용자 정의 카드를 반복 비용으로 고정했고,
    // 화면이 제시한 의미와 같은 카드의 초안 상태가 달라졌다.
    const user = userEvent.setup()
    const changes = vi.fn()
    const SimPick = prototypeWindow.SimPick
    render(<SimPick picked={[]} amounts={{}} onDraftChange={changes} />)
    await user.click(screen.getByRole('button', { name: /^직접 입력/ }))
    await user.type(
      screen.getByPlaceholderText('무엇을 하실 건가요? (예: 커피 트럭 운영)'),
      '냉장고 수리{Enter}',
    )
    await screen.findByText('추정 분류 · 매장 · 설비')

    const [picked, amounts, pickState] = changes.mock.lastCall!
    const cards = cardsFromLegacy({ picked, amounts, pickState, plans: null, autos: null })

    expect(cards['custom:냉장고 수리']?.effectType).toBe('ONE_TIME_EXPENSE')
    expect(cards['custom:냉장고 수리']?.source).toMatchObject({
      kind: 'CUSTOM',
      classification: 'UNAVAILABLE',
    })
  })
})
