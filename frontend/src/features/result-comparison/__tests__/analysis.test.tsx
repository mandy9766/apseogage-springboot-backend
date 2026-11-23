import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ResultReport, ResultReportContent } from '../ResultReport'
import { demoComparison } from '../sample'

afterEach(cleanup)
function fixture() {
  const data = structuredClone(demoComparison)
  return {
    ...data,
    analysis: {
      context: {
        businessId: data.businessId,
        storeId: data.storeId,
        resultId: data.plan.id,
        scenarioVersion: data.scenarioVersion,
        basis: { ...data.plan.basis },
        asOf: data.asOf,
        runType: data.runType,
      },
      cause: {
        status: 'ready' as const,
        data: {
          title: '지급 일정이 겹치는 11월',
          description: 'Engine 지급 일정 근거입니다.',
          rows: [{ label: '추가 운영비 영향', amount: -123_456 }],
          evidence: ['근거 거래 묶음 evidence-1'],
          explanation: { status: 'error' as const },
        },
      },
      improvements: {
        status: 'ready' as const,
        data: [
          {
            suggestionId: 'suggestion-1',
            candidateResultId: 'candidate-1',
            basis: { ...data.plan.basis },
            riskResolution: data.plan.summary.riskResolution,
            change: '직원 채용을 12월로 이동',
            minimumBalance: 5_100_000,
            minimumBalanceDelta: 900_000,
            tradeoffs: ['채용에 따른 운영 여유도 한 달 늦어집니다.'],
            evidence: ['허용 실행 월 범위 안에서 재계산'],
            limitations: ['매출 효과는 입력한 가정입니다.'],
          },
        ],
      },
      evidence: {
        status: 'ready' as const,
        data: {
          sources: [
            { label: 'POS 매출', period: '2025-09~2026-08', asOf: data.asOf, quality: '일부 누락' },
          ],
          assumptions: ['광고 효과 3개월 유지'],
          limitations: ['주변 매장의 대응은 미반영'],
          forecastModelVersion: 'forecast-v3',
        },
      },
    },
  }
}

describe('343 · 원인/개선안/근거 표시', () => {
  it('분석 재시도 중이거나 실패해도 같은 결과의 잔액·그래프·편집을 유지한다', async () => {
    const data = fixture()
    const failed = {
      ...data,
      analysis: { ...data.analysis, improvements: { status: 'error' as const } },
    }
    let rejectRetry!: (reason: Error) => void
    const load = vi
      .fn()
      .mockResolvedValueOnce(failed)
      .mockImplementationOnce(
        () =>
          new Promise((_, reject) => {
            rejectRetry = reject
          }),
      )
    render(
      <ResultReport
        businessId={data.businessId}
        storeId={data.storeId}
        resultId={data.plan.id}
        load={load}
        onEdit={() => {}}
      />,
    )
    await screen.findByText('개선안을 불러오지 못했어요.')
    await userEvent.click(screen.getByRole('button', { name: '분석 다시 불러오기' }))
    expect(screen.getByRole('region', { name: '잔액 세 장면' })).toBeInTheDocument()
    expect(
      screen.getByText('분석을 다시 불러오고 있어요. 기존 계산 결과는 유지돼요.'),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '분석 다시 불러오기' })).toBeDisabled()
    await act(async () => rejectRetry(new Error('private-server-details')))
    expect(screen.getByRole('region', { name: '잔액 세 장면' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '작년과 겹쳐 보기' })).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: /배치 다시 하기/ })[0]).toBeEnabled()
    expect(
      screen.getByText('분석을 다시 불러오지 못했어요. 기존 계산 결과를 표시하고 있어요.'),
    ).toBeInTheDocument()
    expect(screen.queryByText('private-server-details')).not.toBeInTheDocument()
  })
  it('원인과 근거를 표시하며 AI 설명 오류여도 Engine 결과를 유지한다', () => {
    render(<ResultReportContent data={fixture()} />)
    const cause = within(screen.getByRole('region', { name: '위험 원인' }))
    expect(cause.getByText('지급 일정이 겹치는 11월')).toBeInTheDocument()
    expect(cause.getByText('근거 거래 묶음 evidence-1')).toBeInTheDocument()
    expect(cause.getByText(/AI 설명을 불러오지 못했어요/)).toBeInTheDocument()
    expect(cause.getByText('-12.3456만원')).toBeInTheDocument()
    expect(
      within(screen.getByRole('region', { name: '잔액 세 장면' })).getByText('420만원'),
    ).toBeInTheDocument()
  })

  it('후보 행을 펼쳐 값/Trade-off/근거를 확인하며 원본을 변경하지 않는다', async () => {
    const user = userEvent.setup(),
      data = fixture(),
      original = structuredClone(data),
      edit = vi.fn()
    render(<ResultReportContent data={data} onEdit={edit} />)
    const toggle = screen.getByText('직원 채용을 12월로 이동').closest('summary')!
    // user-event 14 does not synthesize Enter activation for summary; checked in the real browser.
    await user.click(toggle)
    expect(toggle.parentElement).toHaveAttribute('open')
    const detail = within(toggle.parentElement!)
    expect(detail.getByText('510만원')).toBeVisible()
    expect(detail.getByText('이렇게 바꾸면 가장 적게 남을 돈')).toBeVisible()
    expect(detail.queryByText('candidate-1')).not.toBeInTheDocument()
    expect(detail.queryByText('재계산 결과 ID')).not.toBeInTheDocument()
    expect(detail.queryByText('Twin / Engine')).not.toBeInTheDocument()
    expect(detail.queryByText('계산 해상도')).not.toBeInTheDocument()
    expect(detail.getByRole('heading', { name: '함께 고려할 점' })).toBeVisible()
    expect(detail.getByText('채용에 따른 운영 여유도 한 달 늦어집니다.')).toBeVisible()
    expect(detail.getByText('허용 실행 월 범위 안에서 재계산')).toBeVisible()
    expect(detail.getByRole('button', { name: '이 방법 적용하기' })).toBeDisabled()
    expect(detail.getByRole('button', { name: '이 방법 적용하기' })).not.toHaveAttribute(
      'title',
      expect.stringMatching(/API|연동/),
    )
    expect(edit).not.toHaveBeenCalled()
    expect(data).toEqual(original)
    await user.click(toggle)
    expect(toggle.parentElement).not.toHaveAttribute('open')
  })

  it('기술 식별자·버전은 노출하지 않고 출처·기간·품질·가정은 표시한다', async () => {
    const data = fixture()
    render(<ResultReportContent data={data} />)
    await userEvent.click(screen.getByText('계산에 사용한 자료와 조건 보기'))
    expect(screen.getByText('POS 매출')).toBeVisible()
    expect(screen.getByText('일부 누락')).toBeVisible()
    expect(screen.getByText('2025-09~2026-08')).toBeVisible()
    expect(screen.getByText('계산한 시각')).toBeVisible()
    for (const internalValue of [
      'forecast-v3',
      'Result / Scenario',
      '예측 모델 버전',
      data.plan.id,
      data.baseline.id,
      data.scenarioVersion,
      data.plan.basis.twinVersion,
      data.plan.basis.engineVersion,
    ]) {
      expect(screen.queryByText(internalValue, { exact: false })).not.toBeInTheDocument()
    }
    expect(screen.queryByText(/Twin·Engine/)).not.toBeInTheDocument()
    expect(screen.getByText('광고 효과 3개월 유지')).toBeVisible()
    expect(screen.getByText('주변 매장의 대응은 미반영')).toBeVisible()
  })

  it('계산된 빈 후보를 가장 안전한 배치라고 단정하지 않는다', () => {
    const data = fixture()
    data.analysis.improvements.data = []
    render(<ResultReportContent data={data} />)
    expect(screen.getByText(/계산된 개선안이 없어요/)).toBeInTheDocument()
    expect(screen.queryByText(/지금 배치가 가장 안전/)).not.toBeInTheDocument()
  })

  it.each(['candidate-id', 'engine-version', 'risk-resolution', 'fractional-won', 'duplicate-id'])(
    '잘못된 후보(%s)는 숨기고 원본 결과는 유지한다',
    (mode) => {
      const data = fixture(),
        candidate = data.analysis.improvements.data[0]!
      if (mode === 'candidate-id') candidate.candidateResultId = ''
      if (mode === 'engine-version') candidate.basis.engineVersion = 'old-engine'
      if (mode === 'risk-resolution')
        candidate.riskResolution =
          data.plan.summary.riskResolution === 'DAILY' ? 'MONTHLY' : 'DAILY'
      if (mode === 'fractional-won') candidate.minimumBalance = 0.1
      if (mode === 'duplicate-id') data.analysis.improvements.data.push({ ...candidate })
      render(<ResultReportContent data={data} />)
      expect(screen.queryByText(candidate.change)).not.toBeInTheDocument()
      expect(screen.getByText(/개선안의 계산 기준을 확인할 수 없어요/)).toBeInTheDocument()
      expect(screen.getByRole('region', { name: '잔액 세 장면' })).toBeInTheDocument()
    },
  )

  it.each(['resultId', 'storeId', 'scenarioVersion', 'asOf'] as const)(
    '다른 %s의 분석을 원본 결과에 섞지 않는다',
    (field) => {
      const data = fixture()
      data.analysis.context[field] = 'different'
      render(<ResultReportContent data={data} />)
      expect(screen.queryByText('지급 일정이 겹치는 11월')).not.toBeInTheDocument()
      expect(screen.queryByText('POS 매출')).not.toBeInTheDocument()
      expect(screen.getAllByText(/현재 결과와 분석 기준이 달라/).length).toBeGreaterThan(0)
    },
  )

  it('0원 차이와 Trade-off 미제공을 구분한다', async () => {
    const data = fixture()
    data.analysis.improvements.data[0]!.minimumBalanceDelta = 0
    data.analysis.improvements.data[0]!.tradeoffs = null!
    render(<ResultReportContent data={data} />)
    await userEvent.click(screen.getByText('직원 채용을 12월로 이동'))
    expect(screen.getByText('남는 금액이 같아요')).toBeVisible()
    expect(screen.getByText(/불리한 영향에 대한 정보가 아직 없어요/)).toBeVisible()
  })

  it.each([
    [900_000, 5_100_000, '90만원 더 남아요'],
    [-900_000, 3_300_000, '90만원 덜 남아요'],
    [0, 4_200_000, '남는 금액이 같아요'],
  ] as const)('잔액 차이 %i원을 증가·감소·동일 문구로 구분한다', async (delta, balance, label) => {
    const data = fixture()
    data.analysis.improvements.data[0]!.minimumBalanceDelta = delta
    data.analysis.improvements.data[0]!.minimumBalance = balance
    render(<ResultReportContent data={data} />)
    const summary = screen.getByText('직원 채용을 12월로 이동').closest('summary')!
    expect(within(summary).getByText(label)).toBeVisible()
    expect(summary).toHaveTextContent('가장 빠듯할 때 남을 돈 · 기존 계획과 비교')
  })

  it('월말 자료의 후보를 월중까지 포함한 최저 금액처럼 안내하지 않는다', async () => {
    const data = fixture()
    data.plan.summary.riskResolution = 'MONTHLY'
    data.plan.summary.minimumBalanceAt = '2026-11'
    data.analysis.improvements.data[0]!.riskResolution = 'MONTHLY'
    render(<ResultReportContent data={data} />)
    await userEvent.click(screen.getByText('직원 채용을 12월로 이동'))
    expect(screen.getByText('이렇게 바꾸면 월말에 가장 적게 남을 돈')).toBeVisible()
    expect(screen.getByText('가장 빠듯한 월말의 잔액 · 기존 계획과 비교')).toBeVisible()
    expect(screen.queryByText('이렇게 바꾸면 가장 적게 남을 돈')).not.toBeInTheDocument()
  })

  it('후보가 실패하면 같은 읽기 loader를 재시도한다', async () => {
    const data = fixture()
    const failed = {
      ...data,
      analysis: { ...data.analysis, improvements: { status: 'error' as const } },
    }
    const load = vi.fn().mockResolvedValueOnce(failed).mockResolvedValueOnce(data)
    render(
      <ResultReport
        businessId={data.businessId}
        storeId={data.storeId}
        resultId={data.plan.id}
        load={load}
      />,
    )
    await screen.findByText('개선안을 불러오지 못했어요.')
    await userEvent.click(screen.getByRole('button', { name: '분석 다시 불러오기' }))
    await screen.findByText('직원 채용을 12월로 이동')
    expect(load).toHaveBeenCalledTimes(2)
    expect(load.mock.calls[1]![0]).toMatchObject({ resultId: data.plan.id, storeId: data.storeId })
  })

  it('대기는 빈 후보가 아니며 결과를 바꾸면 펼침 상태도 초기화한다', async () => {
    const data = fixture(),
      view = render(<ResultReportContent data={data} />)
    await userEvent.click(screen.getByText('직원 채용을 12월로 이동'))
    const next = fixture()
    next.plan.id = 'next'
    next.analysis.context.resultId = 'next'
    view.rerender(<ResultReportContent data={next} />)
    expect(screen.getByText('직원 채용을 12월로 이동').closest('details')).not.toHaveAttribute(
      'open',
    )
    view.rerender(
      <ResultReportContent
        data={{ ...next, analysis: { ...next.analysis, improvements: { status: 'loading' } } }}
      />,
    )
    expect(screen.getByText('개선안을 준비하고 있어요.')).toBeInTheDocument()
    expect(screen.queryByText(/계산된 개선안이 없어요/)).not.toBeInTheDocument()
  })
})
