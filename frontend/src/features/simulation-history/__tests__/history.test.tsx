import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { HistoryScreen } from '../HistoryScreen'
import { SavePlanDialog } from '../SavePlanDialog'
import { demoHistory } from '../sample'
import { validateHistory } from '../model'
import { PrototypeResultReport } from '../../result-comparison'

afterEach(cleanup)
const scope = { businessId: 'sample-business', storeId: 'sample-store' }
const fresh = () => ({ ...structuredClone(demoHistory), ...scope })

describe('FE-015 history', () => {
  it('filters the list by the original half-year controls without changing the selected plan', async () => {
    render(<HistoryScreen {...scope} load={async () => fresh()} />)
    await userEvent.click(await screen.findByRole('button', {name: '2026 상반기'}))
    expect(screen.getAllByRole('button', {name: /계획 선택/})).toHaveLength(1)
    expect(screen.getByRole('button', {name: /계획 선택: 봄/})).toBeInTheDocument()
    expect(within(screen.getByRole('region', {name: '선택한 계획'})).getByRole('heading', {name: '가을 채용과 장비 교체'})).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', {name: '전체'}))
    expect(screen.getAllByRole('button', {name: /계획 선택/})).toHaveLength(3)
  })

  it('keeps a full twelve-month axis and leaves gaps between nonconsecutive executions', async () => {
    const data = fresh()
    data.plans[0]!.cards = [
      {
        cardId: 'ad',
        title: '광고',
        amount: -100000,
        completed: null,
        executionMonths: ['2026-10', '2027-01'],
      },
    ]
    render(<HistoryScreen {...scope} load={async () => data} />)
    const schedule = await screen.findByRole('region', { name: '실행 일정' })
    const axis = within(schedule).getByRole('group', { name: '12개월 실행 축' })
    expect(axis.querySelectorAll('time')).toHaveLength(12)
    expect(within(schedule).getByRole('button', { name: /2026년 10월.*광고/ })).toHaveStyle({
      gridColumn: '2',
    })
    expect(within(schedule).getByRole('button', { name: /2027년 1월.*광고/ })).toHaveStyle({
      gridColumn: '5',
    })
    expect(
      within(schedule).queryByRole('button', { name: /2026년 11월.*광고/ }),
    ).not.toBeInTheDocument()
  })

  it('does not call incomplete saved history an empty history', async () => {
    render(
      <HistoryScreen
        {...scope}
        load={async () => ({ ...fresh(), plans: [], unavailablePlans: 1 })}
      />,
    )
    expect(await screen.findByText(/저장 근거를 확인할 수 없는 계획 1개/)).toBeInTheDocument()
    expect(screen.queryByText('아직 저장한 계획이 없어요')).not.toBeInTheDocument()
  })
  it('presents the active plan as a status badge, not a disabled change action', async () => {
    render(<HistoryScreen {...scope} load={async () => fresh()} />)
    const detail = await screen.findByRole('region', { name: '선택한 계획' })
    expect(within(detail).getByText('현재 적용 중')).toBeVisible()
    expect(within(detail).queryByRole('button', { name: '현재 목표 계획' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /계획 선택: 광고/ }))
    expect(screen.getByRole('button', { name: '이 계획을 목표로' })).toBeDisabled()
    expect(within(detail).queryByText('현재 적용 중')).not.toBeInTheDocument()
  })

  it('selects repeated occurrences by card ID with keyboard controls and resets on plan change', async () => {
    render(<HistoryScreen {...scope} load={async () => fresh()} />)
    await userEvent.click(await screen.findByRole('button', { name: /계획 선택: 광고/ }))
    const october = screen.getByRole('group', { name: '2026년 10월 실행' })
    const december = screen.getByRole('group', { name: '2026년 12월 실행' })
    const first = within(october).getByRole('button', { name: /광고비 집행/ })
    const second = within(december).getByRole('button', { name: /광고비 집행/ })
    first.focus()
    await userEvent.keyboard('{Enter}')
    expect(first).toHaveAttribute('aria-pressed', 'true')
    expect(second).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(second)
    expect(first).toHaveAttribute('aria-pressed', 'false')
    await userEvent.click(first)
    await userEvent.click(screen.getByRole('button', { name: /계획 선택: 봄/ }))
    await userEvent.click(screen.getByRole('button', { name: /계획 선택: 광고/ }))
    expect(
      within(screen.getByRole('group', { name: '2026년 10월 실행' })).getByRole('button', {
        name: /광고비 집행/,
      }),
    ).toHaveAttribute('aria-pressed', 'false')
  })

  it('groups cards into chronological execution months without inventing work in gap months', async () => {
    const data = fresh()
    data.plans[0]!.cards = [
      {
        cardId: 'recurring',
        title: '광고 집행',
        amount: -1000000,
        completed: false,
        executionMonths: ['2027-01', '2026-10'],
      },
      {
        cardId: 'hire',
        title: '직원 채용',
        amount: -2800000,
        completed: false,
        executionMonths: ['2026-10'],
      },
      {
        cardId: 'separate',
        title: '광고 집행',
        amount: -200000,
        completed: true,
        executionMonths: ['2027-01'],
      },
    ]
    render(<HistoryScreen {...scope} load={async () => data} />)
    const schedule = await screen.findByRole('region', { name: '실행 일정' })
    const months = within(schedule).getAllByRole('group', { name: /년.*월 실행/ })
    expect(months.map((m) => m.getAttribute('aria-label'))).toEqual([
      '2026년 10월 실행',
      '2027년 1월 실행',
    ])
    expect(within(months[0]!).getAllByRole('button')).toHaveLength(2)
    expect(within(months[1]!).getAllByRole('button')).toHaveLength(2)
    const recurring = within(months[0]!).getByRole('button', { name: /광고 집행/ })
    expect(recurring).toHaveTextContent('-100만원')
    expect(recurring).toHaveTextContent('1/2회')
    await userEvent.click(recurring)
    const nextOccurrences = within(months[1]!).getAllByRole('button', { name: /광고 집행/ })
    expect(nextOccurrences[0]).toHaveAttribute('aria-pressed', 'true')
    expect(nextOccurrences[0]).toHaveTextContent('2/2회')
    expect(nextOccurrences[1]).toHaveAttribute('aria-pressed', 'false')
    expect(nextOccurrences[1]).toHaveTextContent('실행함')
    expect(nextOccurrences[1]).toHaveTextContent('-20만원')
  })

  it('shows an empty schedule without fabricated cards when a plan has no placements', async () => {
    const data = fresh()
    data.plans[0]!.cards = []
    render(<HistoryScreen {...scope} load={async () => data} />)
    const schedule = await screen.findByRole('region', { name: '실행 일정' })
    expect(within(schedule).getByText('아직 배치된 카드가 없어요.')).toBeVisible()
    expect(within(schedule).queryAllByRole('button')).toHaveLength(0)
  })

  it.each([false, true])(
    'does not infer occurrence completion from a recurring card-wide flag (%s)',
    async (completed) => {
      const data = fresh()
      data.plans[0]!.cards = [
        {
          cardId: 'recurring',
          title: '광고 집행',
          amount: -1000000,
          completed,
          executionMonths: ['2026-10', '2026-12'],
        },
      ]
      render(<HistoryScreen {...scope} load={async () => data} />)
      const schedule = await screen.findByRole('region', { name: '실행 일정' })
      for (const card of within(schedule).getAllByRole('button')) {
        expect(card).toHaveTextContent('반복')
        expect(card).not.toHaveTextContent('실행함')
        expect(card).not.toHaveTextContent('예정')
      }
    },
  )

  it.each(['2026-09-08T10:00:00', '2026-09-08'])(
    'rejects an ambiguous saved instant before sorting: %s',
    (savedAt) => {
      const data = fresh()
      data.plans[0]!.savedAt = savedAt
      expect(() => validateHistory(data, scope)).toThrow()
    },
  )
  it('labels the ending balance with the evaluation period, not an edited plan period', async () => {
    const data = fresh()
    data.plans[0]!.baseMonth = '2026-10'
    render(<HistoryScreen {...scope} load={async () => data} />)
    const detail = await screen.findByRole('region', { name: '선택한 계획' })
    expect(within(detail).getByText('2027.08 · 저장 당시 예측')).toBeVisible()
  })

  it('offers a reload when activation succeeded but its confirmation reload failed', async () => {
    const initial = { ...fresh(), isSample: false }
    initial.plans[1]!.stale = false
    const next = structuredClone(initial)
    next.plans[0]!.status = 'SAVED'
    next.plans[1]!.status = 'ACTIVE'
    const load = vi
      .fn()
      .mockResolvedValueOnce(initial)
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(next)
    const activate = vi
      .fn()
      .mockResolvedValue({ scenarioId: initial.plans[1]!.scenarioId, status: 'ACTIVE' })
    render(<HistoryScreen {...scope} load={load} activate={activate} />)
    await userEvent.click(await screen.findByRole('button', { name: /계획 선택: 광고/ }))
    await userEvent.click(screen.getByRole('button', { name: '이 계획을 목표로' }))
    await userEvent.click(screen.getByRole('button', { name: '목표 계획으로 선택' }))
    expect(await screen.findByRole('alert')).toBeVisible()
    await userEvent.click(screen.getByRole('button', { name: '계획 목록 새로 불러오기' }))
    expect(await screen.findByRole('button', { name: /계획 선택: 광고.*목표 계획/ })).toBeVisible()
    expect(activate).toHaveBeenCalledOnce()
  })
  it('lists all periods newest-saved first without mutating the snapshot, retaining the active selection', async () => {
    const data = fresh()
    data.plans[0]!.savedAt = '2026-09-08T01:00:00Z'
    data.plans[1]!.savedAt = '2026-09-08T10:30:00+09:00'
    data.plans.reverse()
    const originalIds = data.plans.map((p) => p.scenarioId)
    render(<HistoryScreen {...scope} load={async () => data} />)
    const rows = await screen.findAllByRole('button', { name: /계획 선택/ })
    expect(rows.map((row) => row.getAttribute('aria-label'))).toEqual([
      '계획 선택: 광고부터 시작하는 계획 · 저장한 계획',
      '계획 선택: 가을 채용과 장비 교체 · 목표 계획',
      '계획 선택: 봄 신메뉴 출시 · 저장한 계획',
    ])
    expect(rows[0]).toHaveTextContent('2026.09 ~ 2027.08')
    expect(rows[0]).toHaveTextContent('카드 1장')
    expect(rows[1]).toHaveAttribute('aria-pressed', 'true')
    expect(rows[1]).toHaveTextContent('카드 6장')
    expect(rows[2]).toHaveTextContent('2026.03 ~ 2027.02')
    expect(data.plans.map((p) => p.scenarioId)).toEqual(originalIds)
    expect(screen.queryByRole('group', { name: '계획 기간' })).not.toBeInTheDocument()
  })

  it('opens the newest saved plan by default when no plan is active', async () => {
    const data = fresh()
    data.plans[0]!.status = 'SAVED'
    data.plans.reverse()
    render(<HistoryScreen {...scope} load={async () => data} />)
    const detail = await screen.findByRole('region', { name: '선택한 계획' })
    expect(within(detail).getByRole('heading', { name: '가을 채용과 장비 교체' })).toBeVisible()
  })

  it('requests the selected saved/latest result ID, not the current sample report', async () => {
    const loadResult = vi.fn().mockResolvedValue(null)
    render(<HistoryScreen {...scope} load={async () => fresh()} loadResult={loadResult} />)
    await userEvent.click(await screen.findByRole('button', { name: /계획 선택: 봄/ }))
    await userEvent.click(screen.getByRole('button', { name: '최근 결과 보기 ↗' }))
    expect(await screen.findByText('아직 분석할 결과가 없어요')).toBeVisible()
    expect(loadResult).toHaveBeenCalledWith(
      expect.objectContaining({ ...scope, resultId: 'sample-latest-3' }),
    )
    expect(screen.queryByText('11월 25일에는 420만원까지 내려가요')).not.toBeInTheDocument()
  })

  it('requires activation confirmation and waits for a fresh server snapshot', async () => {
    const initial = { ...fresh(), isSample: false }
    initial.plans[1]!.stale = false
    const next = structuredClone(initial)
    next.plans[0]!.status = 'SAVED'
    next.plans[1]!.status = 'ACTIVE'
    const load = vi.fn().mockResolvedValueOnce(initial).mockResolvedValueOnce(next)
    const activate = vi
      .fn()
      .mockResolvedValue({ scenarioId: initial.plans[1]!.scenarioId, status: 'ACTIVE' })
    render(<HistoryScreen {...scope} load={load} activate={activate} />)
    await userEvent.click(await screen.findByRole('button', { name: /계획 선택: 광고/ }))
    await userEvent.click(screen.getByRole('button', { name: '이 계획을 목표로' }))
    expect(activate).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: '목표 계획으로 선택' }))
    expect(await screen.findByRole('status')).toHaveTextContent('목표 계획을 변경했어요')
    expect(screen.getByRole('button', { name: /계획 선택: 광고/ })).toHaveTextContent('목표 계획')
    expect(load).toHaveBeenCalledTimes(2)
  })
  it('keeps saved/latest snapshots separate and selects duplicate names by ID', async () => {
    const data = fresh()
    data.plans[1]!.name = data.plans[0]!.name
    render(<HistoryScreen {...scope} load={async () => data} />)
    const rows = await screen.findAllByRole('button', { name: /계획 선택/ })
    await userEvent.click(rows[1]!)
    const detail = screen.getByRole('region', { name: '선택한 계획' })
    expect(within(detail).getByText('저장할 때 예측')).toBeVisible()
    expect(within(detail).getByText('아직 다시 계산하지 않았어요')).toBeVisible()
    expect(data.plans[1]!.latest).toBeNull()
  })

  it('never uses a sample fallback on error; retry and empty list work', async () => {
    const load = vi
      .fn()
      .mockRejectedValueOnce(new Error('private backend detail'))
      .mockResolvedValueOnce({ ...fresh(), plans: [] })
    render(<HistoryScreen {...scope} load={load} />)
    expect(await screen.findByRole('alert')).not.toHaveTextContent('private backend')
    await userEvent.click(screen.getByRole('button', { name: '다시 불러오기' }))
    expect(await screen.findByText('아직 저장한 계획이 없어요')).toBeVisible()
  })

  it('rejects another store, duplicate IDs, or two ACTIVE plans', () => {
    expect(() => validateHistory(fresh(), { ...scope, storeId: 'other' })).toThrow()
    const duplicate = fresh()
    duplicate.plans[1]!.scenarioId = duplicate.plans[0]!.scenarioId
    expect(() => validateHistory(duplicate, scope)).toThrow()
    const active = fresh()
    active.plans[1]!.status = 'ACTIVE'
    expect(() => validateHistory(active, scope)).toThrow()
  })

  it('ignores a late response after store changes', async () => {
    let resolve!: (value: ReturnType<typeof fresh>) => void
    const load = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise((r) => {
            resolve = r
          }),
      )
      .mockResolvedValueOnce({ ...fresh(), storeId: 'other', plans: [] })
    const view = render(<HistoryScreen {...scope} load={load} />)
    await act(async () => {})
    view.rerender(<HistoryScreen {...scope} storeId="other" load={load} />)
    expect(await screen.findByText('아직 저장한 계획이 없어요')).toBeVisible()
    await act(async () => resolve(fresh()))
    expect(screen.queryByRole('region', { name: '선택한 계획' })).not.toBeInTheDocument()
  })
})

const target = {
  ...scope,
  scenarioId: 'scenario-1',
  resultId: 'result-1',
  ifMatch: '"v1"',
  runType: 'FINAL' as const,
  isSample: false,
  stale: false,
}

describe('FE-015 save dialog', () => {
  it('focuses the name field first without losing the sample save restriction', async () => {
    render(<PrototypeResultReport />)
    await userEvent.click(screen.getByRole('button', { name: /이 계획을 목표로 저장/ }))
    expect(screen.getByRole('textbox', { name: '계획 이름' })).toHaveFocus()
    await userEvent.keyboard('가을 계획')
    expect(screen.getByRole('textbox', { name: '계획 이름' })).toHaveValue('가을 계획')
    expect(screen.getByRole('button', { name: '계획 저장' })).toBeDisabled()
  })
  it('returns focus to the report button when the save dialog closes', async () => {
    render(<PrototypeResultReport />)
    const trigger = screen.getByRole('button', { name: /이 계획을 목표로 저장/ })
    await userEvent.click(trigger)
    await userEvent.keyboard('{Escape}')
    await act(async () => {})
    expect(trigger).toHaveFocus()
  })
  it('opens the save form from the prototype report without pretending to save sample data', async () => {
    render(<PrototypeResultReport />)
    await userEvent.click(screen.getByRole('button', { name: /이 계획을 목표로 저장/ }))
    expect(screen.getByRole('dialog', { name: '시나리오 저장' })).toBeVisible()
    await userEvent.type(screen.getByRole('textbox', { name: '계획 이름' }), '샘플')
    expect(screen.getByRole('button', { name: '계획 저장' })).toBeDisabled()
  })

  it('rejects a mismatched save receipt', async () => {
    const onSaved = vi.fn()
    const save = vi
      .fn()
      .mockResolvedValue({ scenarioId: 'other', resultId: 'result-1', status: 'SAVED' })
    render(<SavePlanDialog open onClose={() => {}} target={target} save={save} onSaved={onSaved} />)
    await userEvent.type(screen.getByRole('textbox', { name: '계획 이름' }), '계획')
    await userEvent.click(screen.getByRole('button', { name: '계획 저장' }))
    expect(await screen.findByRole('alert')).toBeVisible()
    expect(onSaved).not.toHaveBeenCalled()
  })

  it('rejects names longer than 40 characters', async () => {
    render(<SavePlanDialog open onClose={() => {}} target={target} save={vi.fn()} />)
    await userEvent.type(screen.getByRole('textbox', { name: '계획 이름' }), '가'.repeat(41))
    expect(screen.getByRole('button', { name: '계획 저장' })).toBeDisabled()
  })
  it('blocks blank/long names, trims valid names and does not activate on save', async () => {
    const save = vi
      .fn()
      .mockResolvedValue({ scenarioId: 'scenario-1', resultId: 'result-1', status: 'SAVED' })
    const onSaved = vi.fn()
    render(<SavePlanDialog open onClose={() => {}} target={target} save={save} onSaved={onSaved} />)
    const input = screen.getByRole('textbox', { name: '계획 이름' })
    expect(screen.getByRole('button', { name: '계획 저장' })).toBeDisabled()
    await userEvent.type(input, '  채용 계획  ')
    await userEvent.click(screen.getByRole('button', { name: '계획 저장' }))
    expect(save).toHaveBeenCalledWith(
      expect.objectContaining({ name: '채용 계획', ifMatch: '"v1"' }),
    )
    expect(onSaved).toHaveBeenCalledOnce()
    expect(save.mock.calls[0]![0]).not.toHaveProperty('status', 'ACTIVE')
  })

  it('preserves input on failure and prevents duplicate submissions', async () => {
    let reject!: (error: Error) => void
    const save = vi.fn(
      () =>
        new Promise<never>((_, r) => {
          reject = r
        }),
    )
    render(<SavePlanDialog open onClose={() => {}} target={target} save={save} />)
    await userEvent.type(screen.getByRole('textbox', { name: '계획 이름' }), '광고 계획')
    await userEvent.dblClick(screen.getByRole('button', { name: '계획 저장' }))
    expect(save).toHaveBeenCalledOnce()
    await act(async () => reject(new Error('secret')))
    expect(screen.getByRole('textbox', { name: '계획 이름' })).toHaveValue('광고 계획')
    expect(screen.getByRole('alert')).not.toHaveTextContent('secret')
  })

  it.each([{ isSample: true }, { stale: true }, { runType: 'PREVIEW' as const }])(
    'blocks unsafe result %j',
    async (patch) => {
      const save = vi.fn()
      render(
        <SavePlanDialog open onClose={() => {}} target={{ ...target, ...patch }} save={save} />,
      )
      await userEvent.type(screen.getByRole('textbox', { name: '계획 이름' }), '계획')
      expect(screen.getByRole('button', { name: '계획 저장' })).toBeDisabled()
      expect(save).not.toHaveBeenCalled()
    },
  )
})
