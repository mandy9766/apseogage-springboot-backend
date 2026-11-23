import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import { CashFlowChart } from '../CashFlowChart'
import { demoDashboard } from '../sample'

afterEach(cleanup)

describe('순현금흐름 막대의 0원 경계', () => {
  // 소수 만원("177.3461")은 읽을 수 없어 만원 정수로 반올림한다 (2026-09-26 운영 화면 정리).
  // 원 단위 정확값은 월 버튼 상세와 "월별 수치를 표로 보기" 에 그대로 있다.
  it('점과 막대의 만원 라벨은 만원 정수로 반올림하고 정확한 금액은 표에 남긴다', async () => {
    const user = userEvent.setup()
    render(
      <CashFlowChart
        data={{
          ...demoDashboard,
          forecastMonthly: demoDashboard.forecastMonthly.map((month, index) => ({
            ...month,
            netCashFlow: [15_001, 1, -1][index] ?? month.netCashFlow,
          })),
          historicalMonthly: demoDashboard.historicalMonthly.map((month, index) => ({
            ...month,
            netCashFlow: index === 0 ? 25_001 : month.netCashFlow,
          })),
        }}
      />,
    )
    const labels = () =>
      Array.from(screen.getByRole('img').querySelectorAll('text')).map((el) => el.textContent)
    expect(labels()).toEqual(expect.arrayContaining(['2', '0', '3']))
    expect(labels().filter((text) => text?.includes('.'))).toEqual([])
    await user.click(screen.getByRole('button', { name: '전망 보기' }))
    expect(labels()).toEqual(expect.arrayContaining(['2', '0']))
    expect(labels().filter((text) => text?.includes('.'))).toEqual([])
    // 정확한 원 단위는 표에 남는다.
    expect(screen.getByText('+15,001원')).toBeInTheDocument()
  })

  it('예상 순현금흐름 최저 월을 월 버튼의 접근 가능한 이름으로 전달한다', () => {
    render(<CashFlowChart data={demoDashboard} />)
    expect(
      screen.getByRole('button', { name: '2026년 11월 상세 보기 · 예상 순현금흐름 최저 월' }),
    ).toBeInTheDocument()
  })

  it('아주 작은 양수·음수도 방향을 유지하고 0원은 기준선 중앙에 표시한다', async () => {
    const user = userEvent.setup()
    render(
      <CashFlowChart
        data={{
          ...demoDashboard,
          forecastMonthly: demoDashboard.forecastMonthly.map((month, index) => ({
            ...month,
            netCashFlow: [1, 0, -1][index] ?? 0,
          })),
        }}
      />,
    )
    await user.click(screen.getByRole('button', { name: '전망 보기' }))
    const chart = screen.getByRole('img', { name: /전망 보기/ })
    const baseline = Number(chart.querySelector('line[stroke="#8a857e"]')!.getAttribute('y1'))
    const bars = chart.querySelectorAll('rect[width="28"]')
    const top = (index: number) => Number(bars[index]!.getAttribute('y'))
    const height = (index: number) => Number(bars[index]!.getAttribute('height'))

    expect(bars).toHaveLength(12)
    expect(height(0)).toBeGreaterThanOrEqual(2)
    expect(top(0) + height(0)).toBeLessThanOrEqual(baseline)
    expect(top(1) + height(1) / 2).toBeCloseTo(baseline)
    expect(top(2)).toBeGreaterThanOrEqual(baseline)
    expect(height(2)).toBeGreaterThanOrEqual(2)
  })
})
