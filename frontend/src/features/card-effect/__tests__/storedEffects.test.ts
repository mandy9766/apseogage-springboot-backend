import { expect, it } from 'vitest'
import { effectInputs, storedEffects, storedEffectBands } from '../storedEffects'
import type { EditorCard } from '@/features/scenario-draft/scenarioEditorApi'
const card = {
  executionMonths: ['2026-10'],
  effects: [
    {
      effectId: 'e1',
      effectRole: 'BUTTERFLY',
      effectType: 'EXPENSE_RATE_CHANGE',
      valueUnit: 'RATE',
      value: 0.1,
      enabled: true,
      inputMode: 'DIRECT',
      direction: 'INCREASE',
      rateBasis: 'BASELINE_OPERATING_EXPENSE',
      periodAnchor: 'FIRST_EXECUTION',
      startOffsetMonths: 0,
      durationMonths: 2,
      confirmedByUser: true,
      source: 'USER_INPUT',
      scope: { type: 'STORE', referenceKey: null },
      changeCause: 'COST_CHANGE',
    },
  ],
} as unknown as EditorCard
const months = ['2026-10', '2026-11', '2026-12']
const expenseCard = (type = 'ONE_TIME_EXPENSE'): EditorCard => ({
  ...card,
  effects: [
    {
      ...card.effects[0]!,
      effectType: type,
      valueUnit: 'KRW',
      value: 120000,
      rateBasis: null,
      durationMonths: 1,
      paymentTerms: null,
    },
  ],
})
it('shows one-time payment spans rather than the configured effect duration', () => {
  for (const [mode, duration, upfrontRate, startOffset, endOffset] of [
    ['LUMP_SUM', 3, 0, 0, 0],
    ['INSTALLMENT', 1, 0.2, 0, 2],
    ['INSTALLMENT', 1, 0, 1, 2],
  ] as const) {
    const expense = expenseCard()
    expense.effects[0] = {
      ...expense.effects[0]!,
      durationMonths: duration,
      paymentTerms: { mode, installmentMonths: mode === 'INSTALLMENT' ? 3 : 1, upfrontRate },
    }
    expect(storedEffectBands(expense, months)).toEqual([
      expect.objectContaining({ startOffset, endOffset, label: '지출 총 120,000원 증가' }),
    ])
  }
})
it('requires explicit payment selection for active cash expenses', () => {
  const expense = expenseCard()
  expect(() => storedEffects(expense, effectInputs(expense.effects), months)).toThrow(/결제/)
})
it('persists and restores installment fields without losing effect metadata', () => {
  const expense = expenseCard()
  const result = storedEffects(
    expense,
    [
      {
        ...effectInputs(expense.effects)[0]!,
        paymentMode: 'INSTALLMENT',
        installmentMonths: '3',
        upfrontPercent: '20',
      },
    ],
    months,
  )
  expect(result[0]).toMatchObject({
    effectId: 'e1',
    value: 120000,
    paymentTerms: { mode: 'INSTALLMENT', installmentMonths: 3, upfrontRate: 0.2 },
  })
  expect(effectInputs(result)[0]).toMatchObject({
    paymentMode: 'INSTALLMENT',
    installmentMonths: '3',
    upfrontPercent: '20',
  })
})
it('rejects invalid installments, recurring installments and out-of-horizon payments', () => {
  const expense = expenseCard()
  const valid = {
    ...effectInputs(expense.effects)[0]!,
    paymentMode: 'INSTALLMENT',
    installmentMonths: '3',
    upfrontPercent: '0',
  }
  for (const patch of [
    { installmentMonths: '' },
    { installmentMonths: '1' },
    { installmentMonths: '4' },
    { upfrontPercent: '' },
    { upfrontPercent: '100' },
    { upfrontPercent: '-1' },
    { upfrontPercent: '1.00001' },
  ]) {
    expect(() => storedEffects(expense, [{ ...valid, ...patch }], months)).toThrow()
  }
  expect(() => storedEffects(expenseCard('RECURRING_EXPENSE'), [valid], months)).toThrow()
})
it('writes canonical lump sum terms and leaves disabled expense inputs untouched', () => {
  const expense = expenseCard('RECURRING_EXPENSE')
  expect(
    storedEffects(
      expense,
      [{ ...effectInputs(expense.effects)[0]!, paymentMode: 'LUMP_SUM' }],
      months,
    )[0],
  ).toMatchObject({ paymentTerms: { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 } })
  expect(
    storedEffects(expense, [{ ...effectInputs(expense.effects)[0]!, enabled: false }], months)[0],
  ).toMatchObject({ paymentTerms: null, enabled: false })
})
it('round trips IDs, period, denominator and zero without dropping other metadata', () => {
  const inputs = effectInputs(card.effects)
  inputs[0] = { ...inputs[0]!, value: '0', confirmed: true }
  expect(storedEffects(card, inputs, months)[0]).toMatchObject({ ...card.effects[0], value: 0 })
})
it('rejects blank active inputs, unconfirmed edits and out of period values', () => {
  const inputs = effectInputs(card.effects)
  for (const patch of [
    { value: '' },
    { confirmed: false },
    { durationMonths: '4' },
    { value: '61' },
    { rateBasis: 'BASELINE_REVENUE' },
  ])
    expect(() => storedEffects(card, [{ ...inputs[0]!, ...patch }], months)).toThrow()
})
it('keeps disabled values and IDs rather than deleting the effect', () => {
  expect(
    storedEffects(card, [{ ...effectInputs(card.effects)[0]!, enabled: false }], months)[0],
  ).toMatchObject({ effectId: 'e1', enabled: false, value: 0.1 })
})

it('shows confirmed zero-rate periods but omits disabled effects', () => {
  expect(
    storedEffectBands({ ...card, effects: [{ ...card.effects[0]!, value: 0 }] }, months),
  ).toEqual([expect.objectContaining({ startOffset: 0, endOffset: 1, label: '지출 0% 증가' })])
  expect(
    storedEffectBands({ ...card, effects: [{ ...card.effects[0]!, enabled: false }] }, months),
  ).toEqual([])
})

it('returns bands relative to the first execution month and keeps ones past the horizon', () => {
  const later = { ...card, effects: [{ ...card.effects[0]!, startOffsetMonths: 3, durationMonths: 3 }] }
  const band = { id: 'e1', startOffset: 3, endOffset: 5, label: '지출 10% 증가' }
  // 같은 효과는 첫 실행 월이 어디든 같은 상대값이다 — 화면이 카드 위치에 더해 그린다 (OQ-062).
  expect(storedEffectBands(later, months)).toEqual([band])
  // 1년(여기서는 3칸) 밖으로 나가도 버리지 않는다 — 잘라 보이기는 화면이 한다 (BR-047).
  expect(storedEffectBands({ ...later, executionMonths: ['2026-12'] }, months)).toEqual([band])
  // 첫 실행 월을 모르면 그릴 기준이 없다.
  expect(storedEffectBands({ ...later, executionMonths: ['2027-05'] }, months)).toEqual([])
})
