import { describe, expect, expectTypeOf, it } from 'vitest'
import type { components } from '@/shared/api/schema'
import { decodeTwinResponse, decimal, percent, percentageText, stringifyExact } from './decimal'
import {
  createDraft,
  manualReplacementDraft,
  draftPayload,
  proposeAssumptions,
  type ApprovedAssumptions,
  type SettlementEvidence,
} from './assumptions'

describe('approved decimal transport', () => {
  it('requires new payment and receipt terms when replacing documented automatic schedules', () => {
    const draft = createDraft('2026-09-23')
    draft.receipts = [{ id: 'weekly-card', share: '100', feeRate: '0.22', delayDays: '0' }]
    draft.costs = [
      {
        id: 'materials',
        category: 'MATERIAL_COST',
        driver: 'REVENUE',
        amount: '',
        rate: '30',
        paymentDay: '12',
        paymentMonthOffset: '1',
        currentMonthPayment: 'PAID',
        effectiveFrom: '2026-09-01',
        effectiveTo: '2027-08-31',
        cashTreatment: 'SEPARATE_PAYMENT',
      },
    ]
    draft.payments = [
      { id: 'bill', category: 'OTHER', amount: '300000', dueDate: '2026-10-12', state: 'PENDING' },
    ]
    const replacement = manualReplacementDraft(draft)
    expect(replacement.receipts).toEqual([])
    expect(replacement.payments).toEqual([])
    expect(replacement.costs[0]).toMatchObject({
      rate: '30',
      paymentDay: '',
      paymentMonthOffset: '',
      currentMonthPayment: 'UNKNOWN',
    })
    expect(Object.values(replacement.confirmations)).toEqual(Array(7).fill('UNKNOWN'))
    expect(draft.receipts).toHaveLength(1)
    expect(draft.costs[0]?.paymentDay).toBe('12')
  })
  it('keeps estimated decimal values exact and does not turn the draft into user confirmation', async () => {
    const decoded = (await decodeTwinResponse(
      new Response(
        `{"estimatedAssumptions":{"schemaVersion":1,"effectiveFrom":"2026-09-01","effectiveTo":"2027-08-31","revenue":{"sourceScope":"POS_ONLY","monthlyGrowthRate":0.0100000000000000001,"seasonality":{"9":1.1000000000000000001},"closedDates":["2026-09-28"],"currentDay":{"date":"2026-09-23","remainingRevenue":15000}},"costs":[],"receipts":[{"id":"cash","share":1,"feeRate":0,"delayDays":0}],"otherPayments":[],"taxReserveAmount":null}}`,
      ),
    )) as { estimatedAssumptions: never }
    const draft = createDraft('2026-09-23', null, null, decoded.estimatedAssumptions)
    expect(draft.growth).toBe('1.00000000000000001')
    expect(draft.seasonality['9']).toBe('1.1000000000000000001')
    expect(draft.closedDates).toBe('2026-09-28')
    expect(draft.remainingRevenue).toBe('15000')
    expect(draft.receipts[0]?.share).toBe('100')
    expect(draft.taxReserve).toBe('')
    expect(draft.partial).toBe(false)
    expect(Object.values(draft.confirmations)).toEqual(Array(7).fill('UNKNOWN'))
  })
  it('requires explicit treatment and occurrence when frozen held-card evidence replaces a cost', () => {
    const draft = createDraft('2026-09-16')
    draft.payments = [
      {
        id: 'pay_1',
        category: 'OTHER',
        amount: '30000',
        dueDate: '2026-09-20',
        state: 'PENDING',
        heldCardEvidenceKey: 'hce_abc',
      },
    ]
    expect(() => draftPayload(draft)).toThrow(/처리 방식/)
    draft.payments[0]!.heldCardPaymentTreatment = 'REPLACES_COST_OCCURRENCE'
    expect(() => draftPayload(draft)).toThrow(/운영 비용/)
  })
  it('generated approval contract accepts explicit null without weakening required fields', () => {
    type Schemas = components['schemas']
    expectTypeOf<Schemas['TwinBaselineAssumptions']['taxReserveAmount']>().toEqualTypeOf<
      number | null | undefined
    >()
    expectTypeOf<Schemas['TwinApprovedRevenue']['monthlyGrowthRate']>().toEqualTypeOf<
      number | null | undefined
    >()
    expectTypeOf<Schemas['TwinApprovedRevenue']['currentDay']>().toEqualTypeOf<
      Schemas['TwinCurrentDayApproval'] | null | undefined
    >()
    expectTypeOf<Schemas['TwinApprovedCost']['amount']>().toEqualTypeOf<number | null | undefined>()
    expectTypeOf<Schemas['TwinApprovedCost']['rate']>().toEqualTypeOf<number | null | undefined>()
    expectTypeOf<Schemas['TwinApprovedCost']['replacesRecurringPatternId']>().toEqualTypeOf<
      string | null | undefined
    >()
    expectTypeOf<Schemas['TwinApprovedPayment']['replacesSourceKey']>().toEqualTypeOf<
      string | null | undefined
    >()
    expectTypeOf<Schemas['TwinBaselineAssumptions']['schemaVersion']>().toEqualTypeOf<number>()
    expectTypeOf<Schemas['TwinCurrentDayApproval']['remainingRevenue']>().toEqualTypeOf<number>()
    expectTypeOf<Schemas['TwinApprovedPayment']['amount']>().toEqualTypeOf<number>()
  })
  it.each([
    ['-99.99999999999999999', '-0.9999999999999999999'],
    ['100', '1'],
    ['0', '0'],
  ])('accepts growth boundary percent %s without binary-number rounding', (input, expected) => {
    const draft = createDraft('2026-09-16')
    draft.growth = input
    expect(stringifyExact(draftPayload(draft).baselineAssumptions.revenue.monthlyGrowthRate)).toBe(
      expected,
    )
  })
  it.each(['-100', '-100.00000000000000001', '100.00000000000000001'])(
    'rejects growth outside its exact open lower / closed upper bound: percent %s',
    (input) => {
      const draft = createDraft('2026-09-16')
      draft.growth = input
      expect(() => draftPayload(draft)).toThrow('허용 범위')
    },
  )
  it.each(['share', 'feeRate'] as const)(
    'rejects exact out-of-range receipt %s while accepting 0 and 100',
    (field) => {
      const draft = createDraft('2026-09-16')
      draft.receipts = [{ id: 'receipt', share: '100', feeRate: '0', delayDays: '0' }]
      for (const invalid of ['100.00000000000000001', '-0.00000000000000001']) {
        draft.receipts[0]![field] = invalid
        expect(() => draftPayload(draft)).toThrow('허용 범위')
      }
      for (const valid of ['0', '100']) {
        draft.receipts[0]![field] = valid
        expect(() => draftPayload(draft)).not.toThrow()
      }
    },
  )
  it('preserves a saved valid rate just above minus one through reopening and resaving', async () => {
    const saved = draftPayload(createDraft('2026-09-16')).baselineAssumptions
    const body = JSON.stringify({ assumptions: saved }).replace(
      '"monthlyGrowthRate":null',
      '"monthlyGrowthRate":-0.9999999999999999999',
    )
    const decoded = (await decodeTwinResponse(new Response(body))) as {
      assumptions: ApprovedAssumptions
    }
    const draft = createDraft('2026-09-16', decoded.assumptions)
    expect(draft.growth).toBe('-99.99999999999999999')
    expect(stringifyExact(draftPayload(draft))).toContain(
      '"monthlyGrowthRate":-0.9999999999999999999',
    )
  })
  it('shifts percent digits exactly and distinguishes empty from zero', () => {
    expect(stringifyExact({ rate: percent('12.3') })).toBe('{"rate":0.123}')
    expect(stringifyExact({ rate: percent('0') })).toBe('{"rate":0}')
    expect(() => percent('')).toThrow()
    expect(() => percent('1.123456789012345678901234567890123456789')).toThrow(/정밀도/)
  })
  it('round trips real HTTP numeric text through percent editing without precision loss', async () => {
    const decoded = (await decodeTwinResponse(
      new Response(
        '{"assumptions":{"revenue":{"monthlyGrowthRate":0.1234567890123456789,"seasonality":{"1":1.1234567890123456789}},"costs":[{"rate":0.123,"amount":2000}]},"twinVersion":19}',
      ),
    )) as any
    expect(decoded.twinVersion).toBe(19)
    expect(decoded.assumptions.costs[0].amount).toBe(2000)
    const text = percentageText(decoded.assumptions.revenue.monthlyGrowthRate)
    expect(text).toBe('12.34567890123456789')
    expect(
      stringifyExact({ rate: percent(text), season: decoded.assumptions.revenue.seasonality['1'] }),
    ).toBe('{"rate":0.1234567890123456789,"season":1.1234567890123456789}')
    expect(stringifyExact({ decimal: decimal('1e-19'), label: 'n0.123' })).toBe(
      '{"decimal":0.0000000000000000001,"label":"n0.123"}',
    )
  })
})

/**
 * 시스템 추정 제안 (FR-TWIN-009 · FR-REC-002 · FR-REC-004).
 *
 * 폼이 빈칸으로 열려서 2026-09-22 운영에 정산 수수료 0% · 입금 0일이 저장됐다.
 * 실제 값은 2.5% · 2일이고, 시스템이 이미 갖고 있었다 —
 * Spec `docs/specs/2026-09-22-assumption-form-prefill.md` §A.
 */
describe('가정 확인 폼 제안', () => {
  type Override = Partial<
    NonNullable<Parameters<typeof proposeAssumptions>[1]['recurringOutflows']>[number]
  >
  const pattern = (over: Override = {}) => ({
    patternId: 'rp_payroll',
    category: 'PAYROLL',
    amount: 6_900_000,
    frequency: { type: 'MONTHLY', dayOfMonth: 10, intervalValue: 1 },
    effectiveFrom: '2026-09-18',
    source: 'CONFIRMED_RECURRING',
    ...over,
  })
  const settlement = (over: Partial<SettlementEvidence> = {}): SettlementEvidence => ({
    platform: 'CARD',
    grossSalesAmount: 1_200_000,
    feeAmount: 30_000,
    salesDate: '2026-09-23',
    expectedSettlementDate: '2026-09-25',
    ...over,
  })

  it('확정된 반복 지출을 운영 비용 후보로 만들고 효력 시작을 기준월 1일로 올린다', () => {
    const { costs } = proposeAssumptions('2026-09-22', {
      recurringOutflows: [
        pattern(),
        pattern({
          patternId: 'rp_rent',
          category: 'RENT',
          amount: 2_900_000,
          frequency: { type: 'MONTHLY', dayOfMonth: 25, intervalValue: 1 },
        }),
      ],
    })

    expect(costs).toHaveLength(2)
    // 패턴의 2026-09-18 은 수집 시작일이다. 월 중간이면 Projector 가 막는다.
    expect(costs.map((c) => c.effectiveFrom)).toEqual(['2026-09-01', '2026-09-01'])
    expect(costs.map((c) => c.effectiveTo)).toEqual(['2027-08-31', '2027-08-31'])
    expect(costs[0]).toMatchObject({
      category: 'PAYROLL',
      driver: 'FIXED',
      amount: '6900000',
      paymentDay: '10',
      paymentMonthOffset: '0',
      cashTreatment: 'SEPARATE_PAYMENT',
      replacesRecurringPatternId: 'rp_payroll',
    })
    // 지급일 10일은 기준일(22일)보다 지났고, 25일은 아직 오지 않았다.
    expect(costs.map((c) => c.currentMonthPayment)).toEqual(['PAID', 'PENDING'])
  })

  it('기준일과 같은 날 지급은 지급 완료로 단정하지 않는다', () => {
    const { costs } = proposeAssumptions('2026-09-10', { recurringOutflows: [pattern()] })
    expect(costs[0]!.currentMonthPayment).toBe('PENDING')
  })

  const unusable: Array<[string, Override]> = [
    [
      '지급일이 없는 패턴',
      { frequency: { type: 'MONTHLY', dayOfMonth: undefined, intervalValue: 1 } },
    ],
    ['금액이 없는 패턴', { amount: null }],
    ['월 반복이 아닌 패턴', { frequency: { type: 'WEEKLY', dayOfMonth: 10, intervalValue: 1 } }],
    ['격월 패턴', { frequency: { type: 'MONTHLY', dayOfMonth: 10, intervalValue: 2 } }],
  ]
  it.each(unusable)('%s 은 제안하지 않는다', (_, over) => {
    expect(proposeAssumptions('2026-09-22', { recurringOutflows: [pattern(over)] }).costs).toEqual(
      [],
    )
  })

  it('관측된 정산에서 수수료율과 입금 지연일을 정확히 역산한다', () => {
    const { receipts } = proposeAssumptions('2026-09-22', {
      settlements: [
        settlement(),
        settlement({
          grossSalesAmount: 900_000,
          feeAmount: 22_500,
          salesDate: '2026-09-24',
          expectedSettlementDate: '2026-09-26',
        }),
        settlement({
          grossSalesAmount: 800_000,
          feeAmount: 20_000,
          salesDate: '2026-09-25',
          expectedSettlementDate: '2026-09-27',
        }),
      ],
    })

    expect(receipts).toHaveLength(1)
    // 부동소수로 나누면 0.025 가 0.024999999999999998 이 된다. 문자열이 정확해야 한다.
    expect(receipts[0]).toMatchObject({ share: '100', feeRate: '2.5', delayDays: '2' })
  })

  it('채널이 둘이면 비중 합계를 정확히 100 으로 맞춘다', () => {
    const { receipts } = proposeAssumptions('2026-09-22', {
      settlements: [
        settlement({ platform: 'CARD', grossSalesAmount: 1_000_000, feeAmount: 25_000 }),
        settlement({
          platform: 'DELIVERY',
          grossSalesAmount: 2_000_000,
          feeAmount: 200_000,
          salesDate: '2026-09-23',
          expectedSettlementDate: '2026-09-30',
        }),
      ],
    })

    expect(receipts).toHaveLength(2)
    expect(receipts.map((r) => r.feeRate)).toEqual(['2.5', '10'])
    expect(receipts.map((r) => r.delayDays)).toEqual(['2', '7'])
    // 3분의 1은 나누어떨어지지 않는다. 마지막 채널이 잔여를 흡수해 합계가 정확히 100 이다.
    const total = receipts.reduce((sum, r) => sum + Number(r.share), 0)
    expect(total).toBeCloseTo(100, 9)
    expect(receipts[1]!.share).toBe('66.666666666667')
  })

  it('매출이 0원인 정산 건은 역산에서 제외한다', () => {
    const { receipts } = proposeAssumptions('2026-09-22', {
      settlements: [settlement(), settlement({ grossSalesAmount: 0, feeAmount: 0 })],
    })
    expect(receipts[0]).toMatchObject({ feeRate: '2.5', share: '100' })
  })

  it('근거가 없으면 제안하지 않는다 — 빈칸을 0으로 채우지 않는다 (FR-TWIN-008)', () => {
    expect(proposeAssumptions('2026-09-22', {})).toEqual({ costs: [], receipts: [] })
    expect(
      proposeAssumptions('2026-09-22', { settlements: [settlement({ grossSalesAmount: 0 })] })
        .receipts,
    ).toEqual([])
  })

  it('저장된 가정이 있으면 제안을 적용하지 않는다', () => {
    const proposal = proposeAssumptions('2026-09-22', {
      recurringOutflows: [pattern()],
      settlements: [settlement()],
    })
    const saved = {
      ...draftPayload(createDraft('2026-09-22')).baselineAssumptions,
      costs: [],
      receipts: [],
    } as ApprovedAssumptions

    const draft = createDraft('2026-09-22', saved, proposal)

    expect(draft.costs).toEqual([])
    expect(draft.receipts).toEqual([])
  })

  it('제안을 받아도 7개 확인은 그대로 확인 전이다 — 승인은 사용자 행위다', () => {
    const draft = createDraft(
      '2026-09-22',
      null,
      proposeAssumptions('2026-09-22', {
        recurringOutflows: [pattern()],
        settlements: [settlement()],
      }),
    )

    expect(draft.costs).toHaveLength(1)
    expect(draft.receipts).toHaveLength(1)
    expect(Object.values(draft.confirmations)).toEqual(Array(7).fill('UNKNOWN'))
  })

  it('제안으로 만든 초안은 승인 가정 검증을 통과한다', () => {
    const draft = createDraft(
      '2026-09-22',
      null,
      proposeAssumptions('2026-09-22', {
        recurringOutflows: [pattern()],
        settlements: [settlement()],
      }),
    )
    draft.remainingRevenue = '0'
    draft.confirmations = {
      operatingCosts: 'CONFIRMED',
      receipts: 'CONFIRMED',
      debtPayments: 'NONE',
      taxPayments: 'NONE',
      otherPayments: 'NONE',
      cashScope: 'CONFIRMED',
      reconciliation: 'CONFIRMED',
    }

    const payload = draftPayload(draft)

    expect(payload.baselineAssumptions.costs[0]).toMatchObject({
      category: 'PAYROLL',
      amount: 6_900_000,
      paymentDay: 10,
    })
    expect(stringifyExact(payload.baselineAssumptions.receipts[0]!.feeRate)).toBe('0.025')
    expect(stringifyExact(payload.baselineAssumptions.receipts[0]!.share)).toBe('1')
  })
})
