import { cleanup, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { renderPrototype } from './renderPrototype'

/**
 * S15P21A308-306 / FE-013 — 5단계 진행 · 실행 월 · 운영 유형.
 *
 * 화면 자체는 프로토타입에서 이식되어 있었다. 여기서 고정하는 것은 **계약 값**이다 —
 * 두 운영 유형(`BR-040`), 뒤로 이동 시 입력 보존(`FR-SCN-026` · `NFR-021`),
 * 유형을 바꾸면 이전 목표선이 남지 않는 것.
 */

beforeAll(() => {
  window.scrollTo = vi.fn()
})
afterEach(() => {
  cleanup()
  window.location.hash = ''
})

const next = () => screen.getByRole('button', { name: /카드 배치하러 가기/ })
const back = () => screen.getByRole('button', { name: /이전/ })
const stepBar = () => screen.getByLabelText('시뮬레이션 진행 단계')
/** 기간 스테퍼가 보여주는 `N달`. 카드 순서대로다. */
const durations = () => screen.getAllByText(/^\d+달$/).map((el) => el.textContent)

describe('5단계로 진행한다 (NFR-021 · FR-SCN-026)', () => {
  it('다섯 단계 이름이 모두 보이고 지나온 단계가 표시된다', () => {
    window.location.hash = 'sim-type'
    renderPrototype()
    const bar = stepBar()
    for (const label of ['카드 고르기', '기간 정하기', '유형 정하기', '카드 배치하기', '결과 보기']) {
      expect(within(bar).getByText(label)).toBeInTheDocument()
    }
    // 유형 정하기는 세 번째다 — 앞의 두 단계가 완료 표시다.
    expect(within(bar).getAllByText('✓')).toHaveLength(2)
  })

  it('기간 → 유형 → 배치로 이어진다', async () => {
    window.location.hash = 'sim-when'
    const user = userEvent.setup()
    renderPrototype()
    expect(within(stepBar()).getAllByText('✓')).toHaveLength(1)
    await user.click(next())
    expect(within(stepBar()).getAllByText('✓')).toHaveLength(2)
    await user.click(next())
    expect(within(stepBar()).getAllByText('✓')).toHaveLength(3)
  })
})

describe('운영 유형은 두 가지다 (FR-SCN-027 · BR-040)', () => {
  it('지키기형과 최고 매출형만 고를 수 있다', () => {
    window.location.hash = 'sim-type'
    renderPrototype()
    expect(screen.getByRole('button', { name: '지키기형' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    expect(screen.getByRole('button', { name: '최고 매출형' })).toHaveAttribute(
      'aria-pressed',
      'false',
    )
    for (const gone of ['안정형', '균형형', '성장형']) {
      expect(screen.queryByRole('button', { name: gone })).not.toBeInTheDocument()
    }
  })

  it('고른 유형이 다음 단계의 목표선을 정한다 — 이전 유형의 목표선이 남지 않는다', async () => {
    window.location.hash = 'sim-type'
    const user = userEvent.setup()
    renderPrototype()

    await user.click(next())
    expect(screen.getByText('점선은 그 달에 남기려는 돈이에요.')).toBeInTheDocument()

    await user.click(back())
    await user.click(screen.getByRole('button', { name: '최고 매출형' }))
    await user.click(next())
    expect(screen.queryByText('점선은 그 달에 남기려는 돈이에요.')).not.toBeInTheDocument()
  })
})

describe('이전 단계로 돌아가도 입력이 남는다 (FR-SCN-026)', () => {
  it('기간과 유형이 왕복 후에도 그대로다', async () => {
    window.location.hash = 'sim-when'
    const user = userEvent.setup()
    renderPrototype()

    const before = durations()
    await user.click(screen.getAllByRole('button', { name: /기간 늘리기/ })[0]!)
    const changed = durations()
    expect(changed[0]).not.toBe(before[0])

    await user.click(next())
    await user.click(screen.getByRole('button', { name: '최고 매출형' }))
    await user.click(back())

    // 기간 단계로 돌아왔다 — 늘린 기간이 남아 있다.
    expect(durations()).toEqual(changed)

    await user.click(next())
    expect(screen.getByRole('button', { name: '최고 매출형' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
  })

  it('비율을 만진 뒤 최고 매출형에 갔다 돌아와도 그 비율이 남는다 (BR-046)', async () => {
    window.location.hash = 'sim-type'
    const user = userEvent.setup()
    renderPrototype()

    await user.click(screen.getByRole('button', { name: '남겨둘 비율 늘리기' }))
    expect(screen.getByText('35')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '최고 매출형' }))
    await user.click(back())
    await user.click(next())

    expect(screen.getByRole('button', { name: '최고 매출형' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    expect(screen.getByText('35')).toBeInTheDocument()
  })
})
