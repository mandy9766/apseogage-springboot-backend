import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import { ResultReport, ResultReportContent } from '../ResultReport'
import { demoComparison } from '../sample'
import type { ComparisonLoader, ComparisonSnapshot } from '../model'

afterEach(cleanup)
const fresh = () => structuredClone(demoComparison)
const context = {
  businessId: demoComparison.businessId,
  storeId: demoComparison.storeId,
  resultId: demoComparison.plan.id,
}

describe('FE-014-1 결과 리포트', () => {
  it('판정·잔액·기여도를 입력 결과에서 표시하고 343과 저장은 미연동으로 남긴다', () => {
    const data = fresh()
    data.report!.verdict.headline = '입력한 결과의 판정'
    data.report!.currentBalance = 7_654_321
    data.report!.contributions = [{ name: '다른 카드', amount: 123_456, note: '엔진 순효과' }]
    data.report!.contributionTotal = 123_456
    render(<ResultReportContent data={data} />)
    expect(screen.getByRole('heading', { name: '입력한 결과의 판정' })).toBeVisible()
    expect(
      within(screen.getByRole('region', { name: '잔액 세 장면' })).getByText('765.4321만원'),
    ).toBeVisible()
    expect(screen.getByText('다른 카드')).toBeVisible()
    expect(
      within(screen.getByRole('region', { name: '카드별 영향' })).getAllByText('+12.3456만원'),
    ).toHaveLength(2)
    expect(screen.getByText(/원인 분석을 아직 받지 못했어요/)).toBeVisible()
    expect(screen.getByText(/개선안을 아직 받지 못했어요/)).toBeVisible()
    expect(screen.queryByText(/FE-015/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /이 계획을 목표로 저장/ })).toBeDisabled()
    expect(screen.getByText(/방금 편집한 배치의 계산 결과가 아닙니다/)).toBeVisible()
  })

  it('엔진 일별 최저와 월말 값을 구분하고 그래프와 표는 동일한 월을 선택한다', async () => {
    const user = userEvent.setup()
    render(<ResultReportContent data={fresh()} />)
    const scenes = screen.getByRole('region', { name: '잔액 세 장면' })
    expect(within(scenes).getByText('420만원')).toBeVisible()
    expect(within(scenes).getByText(/2026-11-25/)).toBeVisible()
    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
    const monthButton = screen.getByRole('button', { name: '2027년 2월 선택' })
    const row = monthButton.closest('tr')!
    await user.click(monthButton)
    expect(screen.getByRole('button', { name: '2027년 2월 상세 보기' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    expect(within(row).getAllByText('0원')).toHaveLength(1)
    expect(screen.getByRole('region', { name: '선택 월 비교' })).toHaveTextContent(
      '이 계획대로 할 때 · 예측0만원',
    )
  })

  it('표는 전달된 결과를 사용하며 기본 샘플 수치를 섞지 않는다', async () => {
    const user = userEvent.setup()
    const data = fresh()
    data.plan.monthly[0]!.netCashFlow = 123_456
    render(<ResultReportContent data={data} />)
    await user.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
    expect(screen.getByRole('region', { name: '월별 숫자 표 스크롤' })).toHaveTextContent(
      '123,456원',
    )
  })

  it('적합도와 기여도 미제공을 충족이나 0원으로 대체하지 않는다', () => {
    const data = fresh()
    data.report!.goalChecks = []
    data.report!.contributions = null
    data.report!.contributionTotal = null
    render(<ResultReportContent data={data} />)
    expect(screen.getByText(/고른 운영 유형에 맞는지 아직 확인할 수 없어요/)).toBeVisible()
    const section = screen.getByRole('region', { name: '카드별 영향' })
    expect(section).toHaveTextContent('카드별로 얼마나 달라지는지 아직 확인할 수 없어요')
    expect(section).not.toHaveTextContent('0만원')
  })

  it('기여도 0원과 목표 미충족을 숨기지 않는다', () => {
    const data = fresh()
    data.report!.goalChecks = [{ label: '월말 목표', passed: false }]
    data.report!.contributions = [{ name: '효과 없는 카드', amount: 0, note: '순효과 없음' }]
    data.report!.contributionTotal = 0
    render(<ResultReportContent data={data} />)
    expect(screen.getByText('미충족 · 월말 목표')).toBeVisible()
    expect(
      within(screen.getByRole('region', { name: '운영 유형 적합도' })).getByText('0/1'),
    ).toHaveClass('df-negative')
    expect(
      within(screen.getByRole('region', { name: '카드별 영향' })).getAllByText('0만원'),
    ).toHaveLength(2)
  })

  it('월별 해상도와 현재 잔액의 관측 시각 미제공을 알린다', () => {
    const data = fresh()
    data.plan.summary.riskResolution = 'MONTHLY'
    data.plan.summary.minimumBalanceAt = '2026-11'
    render(<ResultReportContent data={data} />)
    expect(screen.getByText(/월중 자금 부족을 배제할 수 없어요/)).toBeVisible()
    expect(screen.getByText(/언제 확인한 잔액인지 알 수 없어/)).toBeVisible()
  })

  it('report 미제공 시 이전 판정 대신 미제공 영역을 표시한다', () => {
    const data = fresh()
    delete data.report
    render(<ResultReportContent data={data} />)
    expect(
      screen.getByRole('heading', { name: '이 계획이 괜찮은지 아직 확인할 수 없어요' }),
    ).toBeVisible()
    expect(screen.getByText(/고른 운영 유형에 맞는지 아직 확인할 수 없어요/)).toBeVisible()
    expect(screen.queryByText('지키기형에 맞았나요')).not.toBeInTheDocument()
  })

  it('조회 실패를 숨기지 않고 다시 불러오면 정상 결과를 표시한다', async () => {
    let calls = 0
    const load: ComparisonLoader = async () => {
      if (++calls === 1) throw new Error('offline')
      return fresh()
    }
    const user = userEvent.setup()
    render(<ResultReport {...context} load={load} />)
    expect(screen.getByRole('status')).toHaveTextContent('결과를 불러오고 있어요')
    expect(await screen.findByRole('alert')).toHaveTextContent('결과를 불러오지 못했어요')
    await user.click(screen.getByRole('button', { name: '다시 불러오기' }))
    expect(
      await screen.findByRole('heading', { name: demoComparison.report!.verdict.headline }),
    ).toBeVisible()
  })

  it('결과 없음과 다른 사업장의 응답을 구분한다', async () => {
    const none: ComparisonLoader = async () => null
    const wrong: ComparisonLoader = async () => ({ ...fresh(), storeId: 'other' })
    const { rerender } = render(<ResultReport {...context} load={none} />)
    expect(await screen.findByText('아직 분석할 결과가 없어요')).toBeVisible()
    rerender(<ResultReport {...context} load={wrong} />)
    expect(await screen.findByRole('alert')).toBeVisible()
    expect(screen.queryByText(demoComparison.report!.verdict.headline)).not.toBeInTheDocument()
  })

  it('결과 변경 즉시 이전 값을 숨기고 늦은 응답을 무시한다', async () => {
    let resolveOld!: (data: ComparisonSnapshot) => void
    let oldSignal!: AbortSignal
    const slow: ComparisonLoader = (request) => {
      oldSignal = request.signal
      return new Promise((resolve) => {
        resolveOld = resolve
      })
    }
    const newer = fresh()
    newer.plan.id = 'new-result'
    newer.report!.verdict.headline = '새 결과'
    const fast: ComparisonLoader = async () => newer
    const { rerender } = render(<ResultReport {...context} load={slow} />)
    await act(async () => {})
    rerender(<ResultReport {...context} resultId="new-result" load={fast} />)
    expect(oldSignal.aborted).toBe(true)
    expect(await screen.findByRole('heading', { name: '새 결과' })).toBeVisible()
    await act(async () => resolveOld(fresh()))
    expect(screen.queryByText(demoComparison.report!.verdict.headline)).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '새 결과' })).toBeVisible()
  })

  it('이미 표시된 결과도 다른 요청이 시작되는 첫 렌더부터 숨긴다', async () => {
    const loaded: ComparisonLoader = async () => fresh()
    const waiting: ComparisonLoader = () => new Promise(() => {})
    const { rerender } = render(<ResultReport {...context} load={loaded} />)
    expect(
      await screen.findByRole('heading', { name: demoComparison.report!.verdict.headline }),
    ).toBeVisible()
    rerender(<ResultReport {...context} resultId="pending-result" load={waiting} />)
    expect(screen.getByRole('status')).toBeVisible()
    expect(screen.queryByText(demoComparison.report!.verdict.headline)).not.toBeInTheDocument()
  })

  it('관측 시각은 조회 시각 대신 결과에 들어 있는 시각을 표시한다', () => {
    const data = fresh()
    data.report!.currentBalanceObservedAt = '2026-09-01T01:02:03+09:00'
    render(<ResultReportContent data={data} />)
    expect(screen.getByText('확인한 시각 2026-09-01T01:02:03+09:00')).toBeVisible()
    expect(screen.queryByText(/언제 확인한 잔액인지 알 수 없어/)).not.toBeInTheDocument()
  })

  it('잘못된 관측 시각을 정상 리포트로 표시하지 않는다', async () => {
    const data = fresh()
    data.report!.currentBalanceObservedAt = 'invalid date'
    const load: ComparisonLoader = async () => data
    render(<ResultReport {...context} load={load} />)
    expect(await screen.findByRole('alert')).toBeVisible()
    expect(screen.queryByText(data.report!.verdict.headline)).not.toBeInTheDocument()
  })
})
