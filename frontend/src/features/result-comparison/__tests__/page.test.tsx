import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ComparisonPage } from '../ComparisonPage'
import type { ComparisonLoader, ComparisonSnapshot } from '../model'
import { demoComparison } from '../sample'

afterEach(cleanup)
const ready: ComparisonLoader = async () => demoComparison
const props = { businessId: 'demo-business', storeId: 'demo-store', resultId: 'demo-result-01' }
const renderPage = (load: ComparisonLoader = ready) =>
  render(
    <MemoryRouter>
      <ComparisonPage {...props} load={load} />
    </MemoryRouter>,
  )

describe('FE-009 결과 비교 화면', () => {
  it('선택 월은 만원 요약만 먼저 보여주고 입출금 상세를 열고 닫는다', async () => {
    const user = userEvent.setup()
    renderPage()
    const detail = await screen.findByRole('region', { name: '선택 월 비교' })
    expect(within(detail).getByRole('heading', { name: '2026년 11월' })).toHaveTextContent('11월')
    expect(within(detail).getByText('150만원')).toBeInTheDocument()
    expect(within(detail).getByText('-320만원')).toBeInTheDocument()
    expect(within(detail).getByText('180만원')).toBeInTheDocument()
    expect(within(detail).getByText('-500만원')).toBeInTheDocument()
    const toggle = within(detail).getByRole('button', { name: '이달 입출금 자세히 보기' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(within(detail).queryByText('이달 들어올 돈')).not.toBeInTheDocument()
    await user.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(within(detail).getByText('19,800,000원')).toBeInTheDocument()
    expect(within(detail).getByText('23,000,000원')).toBeInTheDocument()
    expect(within(detail).getByText('14,100,000원')).toBeInTheDocument()
    await user.click(toggle)
    expect(within(detail).queryByText('이달 들어올 돈')).not.toBeInTheDocument()
  })

  it('만원 요약에서도 원 단위 끝자리와 차액의 양수 부호를 보존한다', async () => {
    const data = structuredClone(demoComparison)
    data.plan.monthly[2]!.netCashFlow = 123_456
    data.monthlyDeltas[2]!.netCashFlow = 12_345
    renderPage(async () => data)
    const detail = await screen.findByRole('region', { name: '선택 월 비교' })
    expect(within(detail).getByText('12.3456만원')).toBeInTheDocument()
    expect(within(detail).getByText('+1.2345만원')).toBeInTheDocument()
  })

  it('숫자 표에서 카드가 있는 행을 누르면 그래프와 상세가 같은 월로 바뀐다', async () => {
    const user = userEvent.setup()
    const data = structuredClone(demoComparison)
    data.report!.schedule.push({ month: '2026-09', label: '가격 인상' })
    renderPage(async () => data)
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
    const table = screen.getByRole('table')
    const row = within(table).getByRole('button', { name: '2026년 9월 선택' }).closest('tr')!
    await user.click(within(row).getByText('가격 인상'))
    expect(row).toHaveAttribute('aria-current', 'true')
    expect(
      within(screen.getByRole('region', { name: '선택 월 비교' })).getByRole('heading', {
        name: '2026년 9월',
      }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '2026년 9월 상세 보기' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
  })

  it('잔액 요약과 원인·대안 구획을 유지하고 미연동 액션으로 저장 성공을 가장하지 않는다', async () => {
    renderPage()
    const scenes = await screen.findByRole('region', { name: '잔액 세 장면' })
    expect(within(scenes).getByText('1,280만원')).toBeInTheDocument()
    expect(within(scenes).getByText('420만원')).toBeInTheDocument()
    expect(within(scenes).getByText('3,970만원')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: '운영 유형 적합도' })).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: '왜 이렇게 됐고, 어떻게 개선하면 좋을까?' }),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: '어느 카드 때문에 이렇게 됐나' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /이 계획을 목표로 저장/ })).toBeDisabled()
    expect(screen.getAllByRole('button', { name: /배치 다시 하기/ })).toHaveLength(2)
  })

  it('리포트 근거가 없어도 구획을 없애거나 샘플 판정으로 대체하지 않는다', async () => {
    const data = structuredClone(demoComparison)
    delete data.report
    renderPage(async () => data)
    await screen.findByRole('heading', { name: '어느 카드 때문에 이렇게 됐나' })
    expect(screen.getByText(/카드별로 얼마나 달라지는지 아직 확인할 수 없어요/)).toBeInTheDocument()
    expect(screen.getByText(/고른 운영 유형에 맞는지 아직 확인할 수 없어요/)).toBeInTheDocument()
    expect(screen.getByText('일정 정보가 아직 제공되지 않았어요.')).toBeInTheDocument()
    expect(screen.queryByText('계산 범위에서 자금 부족 없음')).not.toBeInTheDocument()
  })

  it('가장 적게 남는 월부터 상세를 열고 월별 표에 실행 카드를 함께 보여준다', async () => {
    const user = userEvent.setup()
    renderPage()
    const detail = await screen.findByRole('region', { name: '선택 월 비교' })
    expect(within(detail).getByRole('heading', { name: '2026년 11월' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
    const table = screen.getByRole('table')
    expect(
      within(table).getByRole('columnheader', { name: '이 달에 실행하는 카드' }),
    ).toBeInTheDocument()
    const row = within(table).getByRole('button', { name: '2026년 11월 선택' }).closest('tr')!
    expect(within(row).getByText('직원 채용')).toBeInTheDocument()
    expect(within(row).getByRole('button')).toHaveAccessibleDescription(
      '최저 잔액이 발생하는 달이에요. 순현금흐름이 가장 낮은 달과는 달라요.',
    )
  })
  it('월말 해상도에서는 월중 안전을 단정하지 않는다', async () => {
    const user = userEvent.setup()
    const data = structuredClone(demoComparison)
    data.plan.summary.riskResolution = 'MONTHLY'
    data.plan.summary.minimumBalanceAt = '2026-11'
    renderPage(async () => data)
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    await user.click(screen.getByText('돈이 부족해지는 시점과 상세 금액 보기'))
    expect(screen.getByText('2026-11 · 이달 말의 예상 잔액')).toBeInTheDocument()
    expect(
      screen.getByText(/월말 자료 기준이므로 월중 자금 부족 여부는 별도 확인/),
    ).toBeInTheDocument()
  })

  it('모든 그래프 값이 0이어도 유한한 좌표와 정확한 0원 상세를 표시한다', async () => {
    const data = structuredClone(demoComparison)
    data.historicalMonthly.forEach((m) => {
      m.netCashFlow = 0
    })
    data.plan.monthly.forEach((m) => {
      m.netCashFlow = 0
    })
    data.baseline.monthly.forEach((m) => {
      m.netCashFlow = 0
    })
    renderPage(async () => data)
    const graph = await screen.findByRole('img', { name: /월별 순현금흐름/ })
    expect(graph.innerHTML).not.toMatch(/NaN|Infinity/)
    expect(
      within(screen.getByRole('region', { name: '선택 월 비교' })).getAllByText('0만원'),
    ).toHaveLength(3)
  })

  it('다른 결과를 기다리는 첫 렌더부터 기존 매장명과 수치를 숨긴다', async () => {
    const load: ComparisonLoader = (request) =>
      request.resultId === 'demo-result-01'
        ? Promise.resolve(demoComparison)
        : new Promise(() => {})
    const view = renderPage(load)
    await screen.findByText(demoComparison.plan.label)
    view.rerender(
      <MemoryRouter>
        <ComparisonPage {...props} resultId="next" load={load} />
      </MemoryRouter>,
    )
    expect(screen.queryByText(demoComparison.plan.label)).not.toBeInTheDocument()
    expect(screen.queryByText(demoComparison.storeName)).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toBeInTheDocument()
  })

  it('전년도와 전망의 연도를 명시하고 기본 예상 표시를 전환한다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    expect(screen.getByText('2025.09–2026.08 · 실제 기록')).toBeInTheDocument()
    expect(screen.getByText('2026.09–2027.08 · 예측')).toBeInTheDocument()
    const checkbox = screen.getByRole('checkbox', { name: '계획을 안 할 때도 보기' })
    expect(checkbox).not.toBeChecked()
    await user.click(checkbox)
    expect(checkbox).toBeChecked()
    expect(
      screen
        .getByRole('img', { name: /월별 순현금흐름/ })
        .querySelector('[data-series="baseline"]'),
    ).toBeInTheDocument()
    await user.click(checkbox)
    expect(
      screen
        .getByRole('img', { name: /월별 순현금흐름/ })
        .querySelector('[data-series="baseline"]'),
    ).not.toBeInTheDocument()
  })
  it('월 버튼과 숫자 표가 같은 월 상세/유입/유출/차이를 보여준다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    await user.click(screen.getByRole('button', { name: /^2026년 11월 상세 보기/ }))
    const detail = screen.getByRole('region', { name: '선택 월 비교' })
    expect(within(detail).getByText('-320만원')).toBeInTheDocument()
    await user.click(within(detail).getByRole('button', { name: '이달 입출금 자세히 보기' }))
    expect(within(detail).getByText('19,800,000원')).toBeInTheDocument()
    expect(within(detail).getByText('23,000,000원')).toBeInTheDocument()
    expect(within(detail).getByText('-500만원')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
    const table = screen.getByRole('table', { name: '월별 순현금흐름 비교 · 단위 원' })
    expect(within(table).getAllByRole('row')).toHaveLength(13)
    await user.click(within(table).getByRole('button', { name: '2027년 2월 선택' }))
    expect(within(detail).getByRole('heading', { name: '2027년 2월' })).toBeInTheDocument()
    expect(within(detail).getByText('0만원')).toBeInTheDocument()
  })
  it('누락 실적은 자료 없음, 실제 0은 0원으로 남기며 그래프 선을 끊는다', async () => {
    const user = userEvent.setup()
    const data = structuredClone(demoComparison)
    data.historicalMonthly[1]!.netCashFlow = null
    data.historicalMonthly[2]!.netCashFlow = 0
    renderPage(async () => data)
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    await user.click(screen.getByRole('button', { name: /^2026년 10월 상세 보기/ }))
    expect(
      within(screen.getByRole('region', { name: '선택 월 비교' })).getByText('자료 없음'),
    ).toBeInTheDocument()
    const actualPath = screen
      .getByRole('img', { name: /월별 순현금흐름/ })
      .querySelector('[data-series="actual"]')
    expect(actualPath?.getAttribute('d')?.match(/M/g)).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: /^2026년 11월 상세 보기/ }))
    expect(
      within(screen.getByRole('region', { name: '선택 월 비교' })).getByText('0만원'),
    ).toBeInTheDocument()
  })
  it('로딩/빈 결과를 0원 수치나 임의 데이터로 채우지 않는다', async () => {
    const view = renderPage(() => new Promise(() => {}))
    expect(screen.getByRole('status')).toHaveTextContent('불러오고 있어요')
    view.unmount()
    renderPage(async () => null)
    await screen.findByRole('heading', { name: '아직 분석할 결과가 없어요' })
    expect(screen.getByRole('link', { name: '시뮬레이션 시작하기' })).toHaveAttribute(
      'href',
      '/scenarios/editor',
    )
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })
  it('실패 후 재시도하며 잘못된 결과를 노출하지 않는다', async () => {
    const user = userEvent.setup()
    const load = vi
      .fn<ComparisonLoader>()
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(demoComparison)
    renderPage(load)
    expect(await screen.findByRole('alert')).toHaveTextContent('결과를 불러오지 못했어요')
    expect(screen.queryByText(demoComparison.plan.label)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '다시 불러오기' }))
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
  })
  it('결과 ID 교체 시 기존 결과를 숨기고 늦은 응답을 무시한다', async () => {
    let resolveOld: (data: ComparisonSnapshot) => void = () => {}
    let oldSignal: AbortSignal | undefined
    const load: ComparisonLoader = ({ resultId, signal }) => {
      if (resultId === 'demo-result-01') {
        oldSignal = signal
        return new Promise((resolve) => {
          resolveOld = resolve
        })
      }
      return Promise.resolve({
        ...demoComparison,
        plan: { ...demoComparison.plan, id: resultId, label: '새 계획' },
      })
    }
    const view = renderPage(load)
    await act(async () => {})
    view.rerender(
      <MemoryRouter>
        <ComparisonPage {...props} resultId="new-result" load={load} />
      </MemoryRouter>,
    )
    await screen.findByText('새 계획')
    await act(async () => resolveOld(demoComparison))
    expect(oldSignal?.aborted).toBe(true)
    expect(screen.queryByText(demoComparison.plan.label)).not.toBeInTheDocument()
  })
  it('다른 매장·Twin 결과는 오류로 처리한다', async () => {
    renderPage(async () => ({ ...demoComparison, storeId: 'other' }))
    await screen.findByRole('alert')
    expect(screen.queryByText(demoComparison.storeName)).not.toBeInTheDocument()
  })
  it('월말 잔액과 월중 위험을 분리하며 엔진의 최저 잔액을 유지한다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByRole('heading', { name: '작년과 겹쳐 보기' })
    await user.click(screen.getByText('돈이 부족해지는 시점과 상세 금액 보기'))
    const region = screen.getByRole('region', { name: '위험 지표' })
    expect(within(region).getByText('4,200,000원')).toBeInTheDocument()
    expect(within(region).getByText('2026-11-25 · 이날의 예상 잔액')).toBeInTheDocument()
    expect(
      screen.getByText(/순현금흐름이 음수인 달과 잔액이 부족한 날은 다릅니다/),
    ).toBeInTheDocument()
  })
})
