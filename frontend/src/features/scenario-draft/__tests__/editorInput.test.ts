import { expect, it } from 'vitest'
import { cardCreateInput, timelineInput } from '../editorInput'
it('refuses absent amounts or unresolved action definitions rather than using example defaults', () => {
  expect(() =>
    cardCreateInput(
      {
        presetId: 'p',
        title: '고용',
        kind: 'DECISION',
        directInputSchema: {
          effectType: 'RECURRING_EXPENSE',
          valueUnit: 'KRW',
          direction: 'INCREASE',
        },
      } as never,
      undefined,
    ),
  ).toThrow()
})
it('uses exact confirmed dated months and preserves operating policy during timeline save', () => {
  const draft = {
    scenarioVersion: 4,
    cards: [{ cardId: 'card_1', locked: true }],
    operatingPolicy: {
      profileType: 'KEEP_RESERVE',
      reserveRatio: 0.25,
      basis: 'MONTHLY_OUTFLOW',
      targetMetric: 'ENDING_BALANCE',
      policyVersion: 'v1',
    },
  }
  const result = timelineInput(draft as never, ['2026-10', '2026-11'], {
    card_1: { starts: [1], len: 1 },
  })
  expect(result.moves).toEqual([
    {
      cardId: 'card_1',
      scheduleMode: 'USER_SELECTED',
      executionMonths: ['2026-11'],
      allowedMonths: [],
      runDurationMonths: 1,
    },
  ])
  expect(result.operatingPolicy).toEqual(draft.operatingPolicy)
  expect(() =>
    timelineInput(draft as never, ['10월'], { card_1: { starts: [0], len: 1 } }),
  ).toThrow()
})
it('uses the V8 shared-ratio policy for both profiles (FR-SCN-027 · BR-046)', async () => {
  const { operatingPolicyInput } = await import('../editorInput')
  expect(operatingPolicyInput('KEEP_RESERVE', 30)).toEqual({
    profileType: 'KEEP_RESERVE',
    reserveRatio: 0.3,
    basis: 'BASELINE_NET_CASHFLOW',
    targetMetric: 'MONTH_NET_CASHFLOW',
    policyVersion: 'V8_20260924',
  })
  // V8 은 최고 매출형도 비율을 받는다 — null 을 남기지 않는다.
  expect(operatingPolicyInput('MAX_REVENUE', 30)).toEqual({
    profileType: 'MAX_REVENUE',
    reserveRatio: 0.3,
    basis: 'BASELINE_NET_CASHFLOW',
    targetMetric: 'MONTH_NET_CASHFLOW',
    policyVersion: 'V8_20260924',
  })
  expect(() => operatingPolicyInput('KEEP_RESERVE', 95)).toThrow()
  expect(() => operatingPolicyInput('MAX_REVENUE', 95)).toThrow()
})

it('rejects display labels instead of silently selecting another policy', async () => {
  const { operatingPolicyInput } = await import('../editorInput')
  expect(() => operatingPolicyInput('지키기형', 30)).toThrow()
})

// BR-047 — 카드는 한 번 실행한다. 여러 시작 달은 후보, 맡기면 12개월 전부가 후보다.
const d = { scenarioVersion: 4, cards: [{ cardId: 'card_1', locked: false }], operatingPolicy: null }
const MONTHS = ['2026-09', '2026-10', '2026-11', '2026-12']

it('sends several start months as candidates of a single run, even when their periods overlap', () => {
  const r = timelineInput(d as never, MONTHS, { card_1: { starts: [2, 1], len: 3 } })
  expect(r.moves[0]).toEqual({
    cardId: 'card_1',
    scheduleMode: 'AUTO_PLACED',
    executionMonths: ['2026-10'],
    allowedMonths: ['2026-10', '2026-11'],
    runDurationMonths: 3,
  })
})

it('delegation makes every month a candidate and needs no start month', () => {
  const r = timelineInput(d as never, MONTHS, { card_1: { starts: [], len: 2 } }, { card_1: true })
  expect(r.moves[0]).toMatchObject({
    scheduleMode: 'AUTO_PLACED',
    executionMonths: ['2026-09'],
    allowedMonths: MONTHS,
  })
  const kept = timelineInput(d as never, MONTHS, { card_1: { starts: [2], len: 2 } }, { card_1: true })
  expect(kept.moves[0]).toMatchObject({ executionMonths: ['2026-11'], allowedMonths: MONTHS })
})

it('accepts a run that continues past the year and still rejects missing or invalid input', () => {
  const r = timelineInput(d as never, MONTHS, { card_1: { starts: [3], len: 3 } })
  expect(r.moves[0]).toMatchObject({
    scheduleMode: 'USER_SELECTED',
    executionMonths: ['2026-12'],
    allowedMonths: [],
    runDurationMonths: 3,
  })
  expect(() => timelineInput(d as never, MONTHS, { card_1: { starts: [], len: 1 } })).toThrow()
  expect(() => timelineInput(d as never, MONTHS, { card_1: { starts: [4], len: 1 } })).toThrow()
  expect(() => timelineInput(d as never, MONTHS, { card_1: { starts: [0], len: 13 } })).toThrow()
})

it('converts percent input to a ratio and keeps its denominator and direction', () => {
  const preset = {presetId: 'raise-price', title: '가격 인상', kind: 'DECISION', actionType: 'PRICE_CHANGE',
    directInputSchema: {effectType: 'REVENUE_RATE_CHANGE', valueUnit: 'RATE', amountBasis: 'MONTHLY',
      direction: 'INCREASE', rateBasis: 'BASELINE_REVENUE', min: 0, max: null}} as never
  expect(cardCreateInput(preset, 12.5).effects[0]).toMatchObject({value: .125, valueUnit: 'RATE',
    rateBasis: 'BASELINE_REVENUE', direction: 'INCREASE', recurrence: 'NONE', paymentTerms: null})
  expect(() => cardCreateInput(preset, undefined)).toThrow()
  expect(() => cardCreateInput(preset, Infinity)).toThrow()
})
