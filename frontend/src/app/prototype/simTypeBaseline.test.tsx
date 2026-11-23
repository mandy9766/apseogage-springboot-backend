import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import '@/entities/prototype-data'
import '@/pages'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

/** Keep the V8 financial contract while restoring the v7 two-card layout.
 * One shared percentage is edited inside the left card; editing it must not
 * change the selected profile or fabricate forecast amounts.
 */

beforeEach(() => {
  window.scrollTo = vi.fn()
})
afterEach(cleanup)

const renderType = (props: Record<string, unknown> = {}) =>
  render(<prototypeWindow.SimType value="KEEP_RESERVE" pct={30} {...props} />)

const keepCard = () =>
  screen.getByRole('button', { name: '지키기형' }).closest('.simulation-type-card') as HTMLElement
const maxCard = () =>
  screen.getByRole('button', { name: '최고 매출형' }).closest('.simulation-type-card') as HTMLElement

describe('v7 카드 안의 단일 입력으로 V8 공유 비율을 조절한다', () => {
  it('남겨둘 비율 조절기가 왼쪽 카드에 하나뿐이다', () => {
    renderType()
    expect(screen.getAllByRole('button', { name: '남겨둘 비율 늘리기' })).toHaveLength(1)
    expect(
      within(keepCard()).getByRole('button', { name: '남겨둘 비율 늘리기' }),
    ).toBeInTheDocument()
    expect(
      within(maxCard()).queryByRole('button', { name: '남겨둘 비율 늘리기' }),
    ).not.toBeInTheDocument()
  })

  it('공통 영역 안내 문구가 기준 순현금흐름 × 비율 식을 말한다', () => {
    renderType({ pct: 35 })
    expect(
      screen.getByText(/들어온 돈에서 나간 돈을 뺀 기준 순현금흐름의 35%/),
    ).toBeInTheDocument()
    expect(
      screen.getByText(/두 유형 모두 같은 비율로 비교해요\./),
    ).toBeInTheDocument()
  })

  it('비율을 올려도 최고 매출형 선택은 그대로다 — 조절기가 유형을 바꾸지 않는다', async () => {
    const user = userEvent.setup()
    const onNext = vi.fn()
    renderType({ value: 'MAX_REVENUE', onNext })
    await user.click(screen.getByRole('button', { name: '최고 매출형' }))
    await user.click(screen.getByRole('button', { name: '남겨둘 비율 늘리기' }))
    expect(screen.getByRole('button', { name: '최고 매출형' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    expect(onNext).toHaveBeenCalledWith('MAX_REVENUE', 35)
  })

  it('조절기 하한에서 감소가 비활성이다', () => {
    renderType({ pct: 10 })
    expect(screen.getByRole('button', { name: '남겨둘 비율 줄이기' })).toBeDisabled()
  })

  it('조절기 상한에서 증가가 비활성이다', () => {
    renderType({ pct: 70 })
    expect(screen.getByRole('button', { name: '남겨둘 비율 늘리기' })).toBeDisabled()
  })
})

describe('두 유형 카드는 같은 구조다 (V8 — 금액은 4단계 Engine 값으로 넘긴다)', () => {
  it('부제가 두 기준을 함께 찾는다고 말한다', () => {
    renderType()
    expect(
      screen.getByText(/두 기준으로 모두 찾아보고, 고른 쪽을 먼저 추천해 드려요\./),
    ).toBeInTheDocument()
  })

  it('지키기형 카드는 "남길 돈"을, 최고 매출형 카드는 "매출"을 먼저 보여준다', () => {
    renderType()
    expect(within(keepCard()).getByText('남길 돈')).toBeInTheDocument()
    expect(within(maxCard()).getByText('매출')).toBeInTheDocument()
    expect(within(keepCard()).getByText(/달마다 남겨둘 비율 · 두 유형 공통/)).toBeInTheDocument()
    expect(within(maxCard()).getByText(/이 유형이 먼저 보는 것/)).toBeInTheDocument()
  })

  it('최고 매출형 본문이 남길 돈 미달도 함께 보여준다고 말한다', () => {
    renderType()
    expect(
      within(maxCard()).getByText(/남길 돈에 얼마나 모자라는지도 함께 보여드려요\./),
    ).toBeInTheDocument()
  })
})

describe('FE 가 계산한 금액을 더는 보여주지 않는다 (Spec 2026-09-25 §핵심 설계 2)', () => {
  it('만원·자료 부족·근거 대화상자·삭제한 문구가 화면 어디에도 없다', () => {
    const { container } = renderType()
    expect(screen.queryByText(/만원/)).not.toBeInTheDocument()
    expect(screen.queryByText('자료 부족')).not.toBeInTheDocument()
    expect(screen.queryByText('남길 돈은 정하지 않아요')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '이 금액은 어떻게 나왔나요?' })).not.toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    const text = container.textContent ?? ''
    expect(text).not.toMatch(/NaN|Infinity/)
  })

  it('두 카드의 예시 막대는 금액 없이 계획의 월을 표시하고 보조기기에는 숨긴다', () => {
    renderType()
    for (const card of [keepCard(), maxCard()]) {
      const chart = card.querySelector('span[style*="repeat(12, 1fr)"]')!
      expect(chart.children).toHaveLength(12)
      const figure = chart.closest('[aria-hidden="true"]')!
      expect(figure).toHaveTextContent('예시 그림')
      expect(figure.textContent).not.toMatch(/만원|원/)
    }
  })
})

it('uses the plan months in both illustrative charts', () => {
  const months = Array.from({length:12},(_,i)=>`2027-${String(i+1).padStart(2,'0')}`)
  const {container} = renderType({liveMonths:months})
  for (const rail of container.querySelectorAll('.simulation-type-months')) {
    expect([...rail.children].map(el=>el.textContent)).toEqual(Array.from({length:12},(_,i)=>String(i+1)))
  }
})
