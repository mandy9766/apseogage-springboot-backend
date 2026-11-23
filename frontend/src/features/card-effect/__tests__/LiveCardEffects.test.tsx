import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi, type MockInstance } from 'vitest'
import { LiveCardEffects } from '../LiveCardEffects'
import type { EditorCard, EditorEffect } from '@/features/scenario-draft/scenarioEditorApi'
import type { RippleBasis } from '../rippleBasis'
import * as api from '@/shared/api'

const months = [
  '2026-10', '2026-11', '2026-12', '2027-01', '2027-02', '2027-03',
  '2027-04', '2027-05', '2027-06', '2027-07', '2027-08', '2027-09',
]
const card = {
  cardId: 'card-1',
  title: '직원 채용',
  executionMonths: ['2026-11'],
  scheduleMode: 'USER_SELECTED',
  effects: [],
} as unknown as EditorCard
const revenue = (patch: Partial<EditorEffect> = {}): EditorEffect => ({
  effectId: 'e_rev',
  effectRole: 'BUTTERFLY',
  effectType: 'REVENUE_RATE_CHANGE',
  enabled: true,
  inputMode: 'DIRECT',
  value: 0.1,
  valueUnit: 'RATE',
  direction: 'INCREASE',
  rateBasis: 'BASELINE_REVENUE',
  periodAnchor: 'FIRST_EXECUTION',
  startOffsetMonths: 1,
  durationMonths: 2,
  confirmedByUser: true,
  ...patch,
})
const suggestion = (id: string, title: string, effectType: string, direction: string) => ({
  suggestionId: id,
  title,
  reason: title + ' 이유',
  effectType,
  direction,
  rateBasis: null,
  sourceRefs: [{ type: 'STORE', referenceId: 'HAS_SETTLEMENT_FLOW', label: '정산 흐름', asOf: '2026-09-19' }],
  limitations: ['한계 문구'],
})

let fetchSpy: MockInstance
beforeEach(() => {
  fetchSpy = vi.spyOn(api, 'apiFetch').mockResolvedValue({
    status: 'AVAILABLE',
    context: { twinVersion: 1, dataAsOf: '2026-09-19' },
    suggestions: [
      suggestion('s1', '매출이 올라요', 'REVENUE_RATE_CHANGE', 'INCREASE'),
      suggestion('s2', '손님이 줄 수 있어요', 'REVENUE_RATE_CHANGE', 'DECREASE'),
      suggestion('s3', '4대 보험료가 붙어요', 'RECURRING_EXPENSE', 'INCREASE'),
    ],
    limitations: [],
  })
})
afterEach(() => fetchSpy.mockRestore())

function open(props: Partial<Parameters<typeof LiveCardEffects>[0]> = {}) {
  const onSave = vi.fn().mockResolvedValue(true)
  const onClose = vi.fn()
  render(
    <LiveCardEffects
      card={card}
      months={months}
      scope={{ businessId: 'b', storeId: 's' }}
      twinVersion={1}
      busy={false}
      onSave={onSave}
      onClose={onClose}
      {...props}
    />,
  )
  return { onSave: (props.onSave as typeof onSave) ?? onSave, onClose }
}

it('asks CARD-10 on open and shows signed chips without source labels', async () => {
  open()
  expect(await screen.findByText('매출이 올라요')).toBeInTheDocument()
  expect(fetchSpy).toHaveBeenCalledTimes(1)
  const chip = (title: string) => screen.getByText(title).closest('li')!
  expect(chip('매출이 올라요')).toHaveTextContent('+')
  expect(chip('손님이 줄 수 있어요')).toHaveTextContent('−')
  expect(chip('4대 보험료가 붙어요')).toHaveTextContent('−')
  expect(chip('매출이 올라요')).toHaveAttribute('title', '매출이 올라요 이유')
  expect(screen.queryByText(/내 가게 데이터|프리셋 가설|일반 가설|정산 흐름|한계 문구/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'AI 추천 확인' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /직접 추가/ })).not.toBeInTheDocument()
  expect(screen.queryByText('종합 영향 요약')).not.toBeInTheDocument()
})

it('starts both rates empty and saves a confirmed revenue butterfly effect', async () => {
  const user = userEvent.setup()
  const { onSave, onClose } = open()
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveValue('')
  expect(screen.getByLabelText('지출 효과 비율 (%)')).toHaveValue('')
  expect(screen.getByText('적용 안 함')).toBeInTheDocument()
  const apply = screen.getByRole('button', { name: '시뮬레이션에 적용하기' })
  expect(apply).toBeDisabled()
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '15')
  await user.selectOptions(screen.getByLabelText('매출 효과 기간'), '4')
  await user.click(apply)
  expect(onSave).toHaveBeenCalledWith([
    expect.objectContaining({
      effectRole: 'BUTTERFLY',
      effectType: 'REVENUE_RATE_CHANGE',
      direction: 'INCREASE',
      valueUnit: 'RATE',
      rateBasis: 'BASELINE_REVENUE',
      periodAnchor: 'FIRST_EXECUTION',
      value: 0.15,
      startOffsetMonths: 0,
      durationMonths: 4,
      enabled: true,
      confirmedByUser: true,
    }),
  ])
  await waitFor(() => expect(onClose).toHaveBeenCalled())
})

it('saves 0% as a value, not as an empty side', async () => {
  const user = userEvent.setup()
  const { onSave } = open()
  await user.type(screen.getByLabelText('지출 효과 비율 (%)'), '0')
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  expect(onSave).toHaveBeenCalledWith([
    expect.objectContaining({
      effectType: 'EXPENSE_RATE_CHANGE',
      rateBasis: 'BASELINE_OPERATING_EXPENSE',
      value: 0,
    }),
  ])
})

it('shows the one-year total from the baseline and a dash when the basis is unknown', async () => {
  const user = userEvent.setup()
  const basis: RippleBasis = {
    twinVersion: 1,
    months: months.map((month) => ({ month, revenue: 1_000_000, operatingExpense: 500_000 })),
    costItems: {},
  }
  open({ basis })
  expect(screen.getByLabelText('매출 1년 합계')).toHaveTextContent('—')
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '10')
  // 2026-11 ~ 2027-09 (11개월) × 1,000,000 × 10%
  expect(screen.getByLabelText('매출 1년 합계')).toHaveTextContent('+110만원')
  await user.type(screen.getByLabelText('지출 효과 비율 (%)'), '20')
  expect(screen.getByLabelText('지출 1년 합계')).toHaveTextContent('-110만원')
})

it('shows a dash for the total when no basis is given', async () => {
  const user = userEvent.setup()
  open()
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '10')
  expect(screen.getByLabelText('매출 1년 합계')).toHaveTextContent('—')
})

it('asks the period relative to the card start, not as calendar months', () => {
  open()
  const start = screen.getByLabelText('매출 효과 시작')
  expect(start).toHaveValue('0')
  expect(start.querySelectorAll('option')).toHaveLength(12)
  expect(start.querySelector('option')).toHaveTextContent('시작한 달부터')
  // 새 칸 기본 기간은 첫 실행 달부터 마지막 달까지의 길이다 (2026-11 ~ 2027-09).
  expect(screen.getByLabelText('매출 효과 기간')).toHaveValue('11')
  expect(screen.getAllByText('지금 배치로는 11월~9월')).toHaveLength(2)
})

it('saves the chosen offset and length as startOffsetMonths and durationMonths', async () => {
  const user = userEvent.setup()
  const { onSave } = open()
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '12')
  await user.selectOptions(screen.getByLabelText('매출 효과 시작'), '2')
  await user.selectOptions(screen.getByLabelText('매출 효과 기간'), '4')
  expect(screen.getByText('지금 배치로는 1월~4월')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  expect(onSave).toHaveBeenCalledWith([
    expect.objectContaining({ startOffsetMonths: 2, durationMonths: 4, confirmedByUser: true }),
  ])
})

it('does not block effects that leave the one-year window and says what is left out', async () => {
  const user = userEvent.setup()
  const basis: RippleBasis = {
    twinVersion: 1,
    months: months.map((month) => ({ month, revenue: 1_000_000, operatingExpense: 500_000 })),
    costItems: {},
  }
  const { onSave } = open({ basis, card: { ...card, executionMonths: ['2027-08'] } })
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '10')
  await user.selectOptions(screen.getByLabelText('매출 효과 기간'), '3')
  expect(screen.getByText('지금 배치로는 8월~9월까지 계산돼요 · 이후는 1년 밖이라 빠져요')).toBeInTheDocument()
  // 기간 안 두 달만 더한다.
  expect(screen.getByLabelText('매출 1년 합계')).toHaveTextContent('+20만원')
  await user.selectOptions(screen.getByLabelText('매출 효과 시작'), '3')
  expect(screen.getByText('지금 배치로는 1년 밖에서 시작해 이번 계산에서 빠져요')).toBeInTheDocument()
  expect(screen.getByLabelText('매출 1년 합계')).toHaveTextContent('—')
  const apply = screen.getByRole('button', { name: '시뮬레이션에 적용하기' })
  expect(apply).toBeEnabled()
  await user.click(apply)
  expect(onSave).toHaveBeenCalledWith([
    expect.objectContaining({ startOffsetMonths: 3, durationMonths: 3 }),
  ])
})

it('keeps a saved period that reaches past the window instead of shortening it', async () => {
  const user = userEvent.setup()
  const { onSave } = open({
    card: { ...card, executionMonths: ['2027-08'], effects: [revenue({ startOffsetMonths: 14, durationMonths: 15 })] },
  })
  expect(screen.getByLabelText('매출 효과 시작')).toHaveValue('14')
  expect(screen.getByLabelText('매출 효과 기간')).toHaveValue('15')
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  expect(onSave).toHaveBeenCalledWith([
    expect.objectContaining({ startOffsetMonths: 14, durationMonths: 15 }),
  ])
})

it('restores saved rates and keeps other butterfly effects untouched', async () => {
  const user = userEvent.setup()
  const direct = { effectId: 'd1', effectRole: 'DIRECT', effectType: 'ONE_TIME_EXPENSE', enabled: true, inputMode: 'DIRECT', value: 3_000_000, valueUnit: 'KRW', direction: 'INCREASE', confirmedByUser: true }
  const second = revenue({ effectId: 'e_rev2', value: 0.05 })
  const expense = { effectId: 'e_cash', effectRole: 'BUTTERFLY', effectType: 'ONE_TIME_EXPENSE', enabled: true, inputMode: 'DIRECT', value: 300_000, valueUnit: 'KRW', direction: 'INCREASE', periodAnchor: 'FIRST_EXECUTION', startOffsetMonths: 0, durationMonths: 1, confirmedByUser: true, paymentTerms: { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 } }
  const effects = [direct, revenue({ resolvedBasis: { x: 1 } }), second, expense] as EditorEffect[]
  const { onSave } = open({ card: { ...card, effects } })
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveValue('10')
  expect(screen.getByLabelText('매출 효과 시작')).toHaveValue('1')
  expect(screen.getByLabelText('매출 효과 기간')).toHaveValue('2')
  expect(screen.getByText('적용 중')).toBeInTheDocument()
  expect(screen.getByText('다른 나비효과 2개는 그대로 유지돼요.')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: '매출 효과 비율 늘리기' }))
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  const saved = onSave.mock.calls[0]![0] as EditorEffect[]
  expect(saved).toHaveLength(4)
  expect(saved[0]).toEqual(direct)
  expect(saved[1]).toMatchObject({ effectId: 'e_rev', value: 0.11, startOffsetMonths: 1, durationMonths: 2 })
  expect(saved[1]).not.toHaveProperty('resolvedBasis')
  expect(saved[2]).toEqual(second)
  expect(saved[3]).toEqual(expense)
})

it('turns the matching effects off with 적용 안 하기', async () => {
  const user = userEvent.setup()
  const { onSave } = open({ card: { ...card, effects: [revenue()] } })
  await user.click(screen.getByRole('button', { name: '적용 안 하기' }))
  expect(onSave).toHaveBeenCalledWith([expect.objectContaining({ effectId: 'e_rev', enabled: false })])
})

it('closes without saving when there is nothing to turn off', async () => {
  const user = userEvent.setup()
  const { onSave, onClose } = open()
  await user.click(screen.getByRole('button', { name: '적용 안 하기' }))
  expect(onSave).not.toHaveBeenCalled()
  expect(onClose).toHaveBeenCalled()
})

it('keeps input and the dialog open when saving fails', async () => {
  const user = userEvent.setup()
  const onSave = vi.fn().mockResolvedValue(false)
  const onClose = vi.fn()
  open({ onSave, onClose })
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '12')
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('저장하지 못했어요')
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toHaveValue('12')
  expect(onClose).not.toHaveBeenCalled()
})

it('does not call CARD-10 without a store context and still allows input', async () => {
  const user = userEvent.setup()
  const { onSave } = open({ scope: { businessId: '', storeId: '' } })
  expect(screen.getByText(/매장 기준 정보를 확인할 수 없어요/)).toBeInTheDocument()
  expect(fetchSpy).not.toHaveBeenCalled()
  await user.type(screen.getByLabelText('매출 효과 비율 (%)'), '5')
  await user.click(screen.getByRole('button', { name: '시뮬레이션에 적용하기' }))
  expect(onSave).toHaveBeenCalled()
})

it('shows placeholder chips while CARD-10 is pending and removes them after', async () => {
  let answer: (value: unknown) => void = () => {}
  fetchSpy.mockReturnValue(new Promise((resolve) => (answer = resolve)))
  open()
  expect(await screen.findByText('추천을 확인하고 있어요.')).toBeInTheDocument()
  expect(document.querySelectorAll('.recommendation-placeholder')).toHaveLength(2)

  answer({
    status: 'AVAILABLE',
    context: { twinVersion: 1, dataAsOf: '2026-09-19' },
    suggestions: [suggestion('s1', '매출이 올라요', 'REVENUE_RATE_CHANGE', 'INCREASE')],
    limitations: [],
  })
  expect(await screen.findByText('매출이 올라요')).toBeInTheDocument()
  expect(document.querySelectorAll('.recommendation-placeholder')).toHaveLength(0)
  expect(screen.queryByText('추천을 확인하고 있어요.')).not.toBeInTheDocument()
})

it('offers a retry when the AI fails', async () => {
  fetchSpy.mockResolvedValue({
    status: 'UNAVAILABLE',
    context: { twinVersion: 1, dataAsOf: '2026-09-19' },
    suggestions: [],
    limitations: [],
  })
  const user = userEvent.setup()
  open()
  await user.click(await screen.findByRole('button', { name: '다시 시도' }))
  expect(fetchSpy).toHaveBeenCalledTimes(2)
})

it('blocks editing until the execution month is known', () => {
  open({ card: { ...card, executionMonths: [] } })
  expect(screen.getByText('실행 월을 먼저 정해 주세요.')).toBeInTheDocument()
  expect(screen.getByLabelText('매출 효과 비율 (%)')).toBeDisabled()
  expect(screen.getByRole('button', { name: '시뮬레이션에 적용하기' })).toBeDisabled()
})
