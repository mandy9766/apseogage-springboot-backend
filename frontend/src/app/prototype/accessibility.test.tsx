import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { PreviewBalanceTable } from '@/shared/ui/PreviewBalanceTable'
import { renderPrototype } from './renderPrototype'

beforeAll(() => {
  window.scrollTo = vi.fn()
})
afterEach(() => {
  cleanup()
  window.location.hash = ''
})

describe('S15P21A308-358 / FE-018-1 핵심 흐름 접근성', () => {
  it('잔액 0원 미만과 양수지만 목표 미달인 달을 문구로 구분한다', () => {
    render(
      <PreviewBalanceTable
        months={['9월', '10월', '11월']}
        balances={[-10, 10, 30]}
        targets={[20, 20, 20]}
        keepMode
      />,
    )
    const rows = screen.getAllByRole('row')
    expect(rows[1]).toHaveTextContent('0원 미만')
    expect(rows[2]).toHaveTextContent('목표 미달')
    expect(rows[3]).toHaveTextContent('목표 이상')
  })
  it('키보드로 카드를 고정하고 해제하며 나비효과 창을 열지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    const lock = screen.getAllByTitle('이 카드 고정')[0]!
    lock.focus()
    await user.keyboard('{Enter}')
    expect(screen.getByTitle('고정 해제')).toHaveAttribute('aria-pressed', 'true')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await user.keyboard(' ')
    expect(screen.queryByTitle('고정 해제')).not.toBeInTheDocument()
  })

  it('나비효과 모달은 포커스를 가두고 Escape 후 열었던 버튼으로 돌려준다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    const opener = screen.getAllByTitle('눌러서 나비효과 고치기')[0]!
    opener.focus()
    await user.keyboard('{Enter}')
    const dialog = screen.getByRole('dialog', { name: /직원 채용.*따라오는 일/ })
    expect(dialog).toContainElement(document.activeElement as HTMLElement)
    for (let i = 0; i < 18; i++) await user.tab()
    expect(dialog).toContainElement(document.activeElement as HTMLElement)
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(opener).toHaveFocus()
  })

  it('유형 비율을 키보드로 바꾸고 한계값에서 감소를 막는다', async () => {
    // V8_20260924 — 비율은 유형 카드 밖 공통 영역에 있다. 조절기는 선택된 유형을
    // 바꾸지 않는다 (Spec 2026-09-25 §구현 범위 1).
    window.location.hash = 'sim-type'
    const user = userEvent.setup()
    renderPrototype()
    const decrease = screen.getByRole('button', { name: '남겨둘 비율 줄이기' })
    decrease.focus()
    await user.keyboard('{Enter}{Enter}{Enter}{Enter}')
    expect(decrease).toBeDisabled()
    expect(screen.getByRole('button', { name: '지키기형' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('나비효과 비율을 연속 입력해도 같은 버튼에 포커스를 유지한다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
    // 매출 쪽은 기본 적용 행이 '매출이 올라요' 하나뿐이라 12% 에서 시작한다.
    const more = screen.getByRole('button', { name: '매출 효과 비율 늘리기' })
    more.focus()
    await user.keyboard('{Enter}{Enter}')
    expect(more).toHaveFocus()
    // 비율은 직접 입력 칸이다 (FR-SCN-014). 값이 text content 가 아니라 입력값으로 보인다.
    expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveDisplayValue('14')
  })

  it('배치를 방향키로 옮기고 되돌아오며 잠긴 카드는 이동하지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    const card = screen.getByRole('button', { name: /직원 채용.*배치.*11월/ })
    card.focus()
    await user.keyboard('{ArrowRight}')
    expect(card).toHaveAccessibleName(/12월/)
    await user.keyboard('{ArrowLeft}')
    expect(card).toHaveAccessibleName(/11월/)
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    card.focus()
    await user.keyboard('{ArrowRight}')
    expect(card).toHaveAccessibleName(/11월.*고정/)
  })

  it('줄이 달라지는 배치를 방향키로 연속 이동해도 해당 카드에 포커스가 남는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    screen.getByRole('button', { name: /직원 채용.*배치.*11월/ }).focus()
    await user.keyboard('{ArrowRight}{ArrowRight}{ArrowRight}')
    expect(screen.getByRole('button', { name: /직원 채용.*배치.*2월/ })).toHaveFocus()
  })

  it('배치 차트의 12개월 금액을 이름 붙은 스크롤 영역에서 읽는다 — 월별 금액 표는 화면에서 뺐다', () => {
    window.location.hash = 'sim-place'
    renderPrototype()
    const graph = screen.getByRole('region', { name: '월별 예상 잔액 그래프 스크롤' })
    expect(graph).toHaveAttribute('tabindex', '0')
    expect(within(graph).getAllByText(/^-?[\d,]+$/).length).toBeGreaterThanOrEqual(12)
    expect(screen.queryByText('월별 금액 표 보기')).not.toBeInTheDocument()
  })

  it('이동 한계에 도달한 뒤 다른 조작을 해도 포커스를 빼앗지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()
    screen.getByRole('button', { name: /직원 채용.*배치.*11월/ }).focus()
    await user.keyboard('{ArrowLeft}{ArrowLeft}{ArrowLeft}')
    const lock = screen.getAllByTitle('이 카드 고정')[0]!
    await user.click(lock)
    expect(lock).toHaveFocus()
  })
})

/**
 * S15P21A308-463 — 타임라인 나비효과 띠가 **어느 카드의 효과인지** 말한다.
 *
 * <p>띠 안의 글자는 `+12%` 뿐이라 접근 가능한 이름이 비율만 됐다. 카드명은 `title` 에만 있었는데,
 * 내용이 있는 버튼에서 `title` 은 이름으로 쓰이지 않는다. 가로로 밀린 타임라인에서는 색·위치라는
 * 시각 단서도 사라지므로 보조기기 사용자는 소속 카드를 알 수 없었다.
 */
describe('S15P21A308-463 나비효과 띠의 접근 가능한 이름', () => {
  /** 타임라인 안의 나비효과 띠 버튼. 배치 카드 버튼과 구분한다. */
  const bands = () =>
    within(screen.getByRole('region', { name: '1년 배치 스크롤' }))
      .getAllByRole('button')
      .filter((b) => (b.getAttribute('aria-label') ?? '').includes('나비효과'))

  it('카드명·효과·기간을 이름에 담는다 — 비율만 읽히지 않는다', () => {
    window.location.hash = 'sim-place'
    renderPrototype()

    const names = bands().map((b) => b.getAttribute('aria-label')!)

    expect(names.length).toBeGreaterThan(0)
    for (const name of names) {
      // 카드명 + 나비효과 + (효과 …) + 기간.
      expect(name).toMatch(/^.+ 나비효과, .*\d+월부터 \d+월까지$/)
      // 비율만 있는 이름은 없다.
      expect(name).not.toMatch(/^[+−]?\d+%$/)
    }
    expect(names).toContain('직원 채용 나비효과, 매출 12% 증가, 11월부터 8월까지')
  })

  it('효과 방향과 값이 함께 전달된다 — 두 쪽이 다 있으면 둘 다 읽힌다', () => {
    window.location.hash = 'sim-place'
    renderPrototype()

    const both = bands()
      .map((b) => b.getAttribute('aria-label')!)
      .find((name) => name.includes('지출'))!

    expect(both).toBe('광고비 집행 나비효과, 매출 10% 증가, 지출 3% 증가, 12월부터 5월까지')
    // 화면의 `−3%` 는 현금 유출이라는 뜻이고 가정은 지출 증가다. 숫자는 화면과 같다.
    expect(both).toContain('지출 3% 증가')
  })

  it('같은 화면의 여러 카드 효과가 서로 다른 이름을 갖는다', () => {
    window.location.hash = 'sim-place'
    renderPrototype()

    const names = bands().map((b) => b.getAttribute('aria-label')!)

    expect(names.length).toBeGreaterThan(1)
    expect(new Set(names).size).toBe(names.length)
    // 각 이름이 서로 다른 카드명으로 시작한다.
    const cards = names.map((n) => n.split(' 나비효과,')[0])
    expect(new Set(cards).size).toBe(cards.length)
  })

  it('보이는 값과 읽히는 값이 같다 — 0% 인 쪽은 배지도 이름도 없다', () => {
    window.location.hash = 'sim-place'
    renderPrototype()

    // 띠를 하나도 못 찾으면 아래 검사가 공회전한다 — 이름이 없어진 것도 실패로 잡는다.
    expect(bands().length).toBeGreaterThan(0)

    for (const band of bands()) {
      const name = band.getAttribute('aria-label')!
      const shown = (band.textContent ?? '').match(/\d+/g) ?? []
      // 배지에 보이는 숫자가 모두 이름 안에 있다.
      for (const value of shown) expect(name).toContain(value)
      // 배지가 매출만 있으면 이름에도 지출이 없다.
      if (!band.textContent?.includes('−')) expect(name).not.toContain('지출')
    }
  })

  it('키보드 초점과 클릭 동작이 그대로다 — 이름만 바꿨다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderPrototype()

    const band = bands()[0]!
    band.focus()
    expect(band).toHaveFocus()

    // 누르면 그 카드의 나비효과 창이 열린다.
    await user.click(band)
    expect(await screen.findByText(/따라오는 일/)).toBeInTheDocument()
  })
})
