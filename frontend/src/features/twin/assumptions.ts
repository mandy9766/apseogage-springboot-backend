import type { components } from '@/shared/api'
import { ExactDecimal, decimal, percent, percentageText } from './decimal'

type S = components['schemas']
export type ApprovedPayment = S['TwinApprovedPayment']
export type ApprovedAssumptions = Omit<
  S['TwinBaselineAssumptions'],
  'revenue' | 'costs' | 'receipts' | 'taxReserveAmount' | 'otherPayments'
> & {
  otherPayments: ApprovedPayment[]
  revenue: Omit<S['TwinApprovedRevenue'], 'monthlyGrowthRate' | 'seasonality'> & {
    monthlyGrowthRate?: ExactDecimal | null
    seasonality: Record<string, ExactDecimal>
  }
  costs: (Omit<S['TwinApprovedCost'], 'rate' | 'amount' | 'replacesRecurringPatternId'> & {
    rate?: ExactDecimal | null
    amount?: number | null
    replacesRecurringPatternId?: string | null
  })[]
  receipts: (Omit<S['TwinApprovedReceipt'], 'share' | 'feeRate'> & {
    share: ExactDecimal
    feeRate: ExactDecimal
  })[]
  taxReserveAmount?: number | null
}
/** Calculation values are not a user's consent; confirmations are intentionally absent. */
export type EstimatedAssumptions = Omit<ApprovedAssumptions, 'confirmations' | 'revenue'> & {
  revenue: Omit<
    ApprovedAssumptions['revenue'],
    'acceptedPartialHistory' | 'confirmedClosedDates'
  > & {
    closedDates: string[]
  }
}
export type CostDraft = Omit<
  ApprovedAssumptions['costs'][number],
  'amount' | 'rate' | 'paymentDay' | 'paymentMonthOffset'
> & {
  amount: string
  rate: string
  paymentDay: string
  paymentMonthOffset: string
}
export type ReceiptDraft = { id: string; share: string; delayDays: string; feeRate: string }
export type PaymentDraft = Omit<ApprovedPayment, 'amount'> & { amount: string }
export interface AssumptionDraft {
  effectiveFrom: string
  effectiveTo: string
  growth: string
  partial: boolean
  seasonality: Record<string, string>
  closedDates: string
  remainingRevenue: string
  currentDayDate: string
  costs: CostDraft[]
  receipts: ReceiptDraft[]
  payments: PaymentDraft[]
  confirmations: S['TwinApprovalConfirmations']
  taxReserve: string
}
const text = (v: number | null | undefined) => (v == null ? '' : String(v))

/**
 * 정산 근거 한 건 (REC-01 응답의 행).
 *
 * `settlement-review` 의 `Settlement` 이 이 모양을 그대로 만족한다. 그 타입을 직접 끌어오지
 * 않는 것은 제안 계산을 **순수 함수**로 두기 위해서다 — 네트워크·스토어 없이 테스트한다.
 */
export interface SettlementEvidence {
  platform: string
  grossSalesAmount: number
  feeAmount: number
  salesDate: string
  expectedSettlementDate: string
}

export interface ProposalSources {
  recurringOutflows?: S['Recurring'][] | null
  settlements?: SettlementEvidence[] | null
}

export interface DraftProposal {
  costs: CostDraft[]
  receipts: ReceiptDraft[]
}

/**
 * 비율을 부동소수로 계산하지 않는다.
 *
 * `30000 / 1200000` 을 `Number` 로 하면 `0.025` 가 `0.024999999999999998` 로 저장될 수 있다.
 * 금액은 원 단위 정수이므로 `BigInt` 로 자릿수를 밀어 나눈 뒤 십진 문자열로 되돌린다.
 * 나누어떨어지지 않는 비율은 이 자리에서 끊는다 — 제안값이고 사용자가 고칠 수 있다.
 */
const PLACES = 12
const SCALE = 10n ** BigInt(PLACES)

function fromScaled(scaled: bigint): string {
  const digits = scaled.toString().padStart(PLACES + 1, '0')
  const whole = digits.slice(0, digits.length - PLACES)
  const fraction = digits.slice(digits.length - PLACES).replace(/0+$/, '')
  return fraction ? `${whole}.${fraction}` : whole
}

const percentOf = (part: bigint, whole: bigint) => (part * 100n * SCALE) / whole

const dayGap = (from: string, to: string) =>
  Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000)

/** 가장 자주 나온 지연일. 같은 횟수면 짧은 쪽을 쓴다 — 결과가 입력 순서에 흔들리지 않게 한다. */
function mostFrequent(counts: Map<number, number>): number {
  let best = 0
  let seen = -1
  for (const [value, count] of [...counts].sort((a, b) => a[0] - b[0])) {
    if (count > seen) {
      best = value
      seen = count
    }
  }
  return best
}

/**
 * 확정된 반복 지출을 운영 비용 후보로 만든다 (FR-TWIN-009).
 *
 * `effectiveFrom` 은 패턴의 값이 아니라 **기준월 1일**이다. 패턴의 날짜는 수집 시작일이지
 * 비용 발생 시작일이 아니며, 승인 가정은 월 전체를 덮어야 한다 — 월 중간이면 Projector 가
 * `UNSUPPORTED_PARTIAL_COST_PERIOD` 로 막는다.
 */
function proposeCosts(
  baseDate: string,
  effectiveFrom: string,
  effectiveTo: string,
  rows: S['Recurring'][],
): CostDraft[] {
  const today = Number(baseDate.slice(8, 10))
  return rows.flatMap((row) => {
    const day = row.frequency?.dayOfMonth
    if (row.frequency?.type !== 'MONTHLY' || (row.frequency?.intervalValue ?? 1) !== 1) return []
    if (day == null || row.amount == null || !row.category) return []
    return [
      {
        id: crypto.randomUUID(),
        category: row.category,
        driver: 'FIXED' as const,
        amount: String(row.amount),
        rate: '',
        effectiveFrom,
        effectiveTo,
        paymentDay: String(day),
        paymentMonthOffset: '0',
        // 지급일이 아직 오지 않았으면 `PENDING` 이다. 기준일과 같은 날은 관측을 보지 않고
        // 단정하지 않는다 — 덜 지급된 쪽으로 두면 Projector 가 되묻는다.
        currentMonthPayment: day < today ? ('PAID' as const) : ('PENDING' as const),
        cashTreatment: 'SEPARATE_PAYMENT' as const,
        replacesRecurringPatternId: row.patternId ?? null,
      },
    ]
  })
}

/**
 * 관측된 정산에서 채널별 수수료율·입금 지연일·비중을 역산한다 (FR-REC-002 · FR-REC-004).
 *
 * 비중 합계는 정확히 100% 여야 한다 (`Receipt shares must sum to one`). 나누어떨어지지 않는
 * 자리는 **마지막 채널이 잔여를 흡수**한다.
 */
export function proposeSettlementTerms(rows: SettlementEvidence[]): ReceiptDraft[] {
  const channels = new Map<string, { gross: bigint; fee: bigint; lags: Map<number, number> }>()
  for (const row of rows) {
    // 매출이 0원이면 수수료율을 나눌 수 없다. 그 건만 버린다.
    if (!(row.grossSalesAmount > 0)) continue
    const channel = channels.get(row.platform) ?? { gross: 0n, fee: 0n, lags: new Map() }
    channel.gross += BigInt(row.grossSalesAmount)
    channel.fee += BigInt(row.feeAmount)
    const lag = dayGap(row.salesDate, row.expectedSettlementDate)
    if (Number.isFinite(lag) && lag >= 0) channel.lags.set(lag, (channel.lags.get(lag) ?? 0) + 1)
    channels.set(row.platform, channel)
  }
  const entries = [...channels.values()]
  if (entries.length === 0) return []
  const total = entries.reduce((sum, c) => sum + c.gross, 0n)
  let assigned = 0n
  return entries.map((channel, index) => {
    const last = index === entries.length - 1
    const share = last ? 100n * SCALE - assigned : percentOf(channel.gross, total)
    assigned += share
    return {
      id: crypto.randomUUID(),
      share: fromScaled(share),
      delayDays: String(mostFrequent(channel.lags)),
      feeRate: fromScaled(percentOf(channel.fee, channel.gross)),
    }
  })
}

/**
 * 시스템이 이미 관측·확정한 값을 확인 폼의 후보로 만든다.
 *
 * 폼이 빈칸으로 열리면 사용자가 관문을 통과시키려고 0을 넣는다 — 2026-09-22 운영에서
 * 정산 수수료 0% · 입금 0일이 그렇게 저장됐다 (실제 값은 2.5% · 2일).
 * **제안이지 승인이 아니다.** 확인 토글은 그대로 사용자가 누른다.
 */
export function proposeAssumptions(baseDate: string, sources: ProposalSources): DraftProposal {
  const { effectiveFrom, effectiveTo } = approvalPeriod(baseDate)
  return {
    costs: proposeCosts(baseDate, effectiveFrom, effectiveTo, sources.recurringOutflows ?? []),
    receipts: proposeSettlementTerms(sources.settlements ?? []),
  }
}

/** 승인 기간은 기준월 1일부터 12개월이다. Projector 가 그 범위를 요구한다. */
function approvalPeriod(baseDate: string): { effectiveFrom: string; effectiveTo: string } {
  const [year, month] = baseDate.split('-').map(Number)
  return {
    effectiveFrom: `${baseDate.slice(0, 7)}-01`,
    effectiveTo: new Date(Date.UTC(year!, month! + 11, 0)).toISOString().slice(0, 10),
  }
}

export function createDraft(
  baseDate: string,
  saved?: ApprovedAssumptions | null,
  proposal?: DraftProposal | null,
  estimated?: EstimatedAssumptions | null,
): AssumptionDraft {
  const { effectiveFrom, effectiveTo } = approvalPeriod(baseDate)
  const values = saved ?? estimated
  return {
    effectiveFrom: values?.effectiveFrom ?? effectiveFrom,
    effectiveTo: values?.effectiveTo ?? effectiveTo,
    growth: percentageText(values?.revenue.monthlyGrowthRate),
    partial: saved?.revenue.acceptedPartialHistory ?? false,
    seasonality: Object.fromEntries(
      Object.entries(values?.revenue.seasonality ?? {}).map(([k, v]) => [k, v.text]),
    ),
    closedDates:
      (saved ? saved.revenue.confirmedClosedDates : estimated?.revenue.closedDates)?.join(', ') ??
      '',
    remainingRevenue: text(values?.revenue.currentDay?.remainingRevenue),
    currentDayDate: values?.revenue.currentDay?.date ?? baseDate,
    // 저장된 값이 있으면 그것을 쓴다. 사용자가 고친 값을 제안이 덮으면 안 된다.
    costs:
      values?.costs.map((c) => ({
        ...c,
        amount: text(c.amount),
        rate: percentageText(c.rate),
        paymentDay: text(c.paymentDay),
        paymentMonthOffset: text(c.paymentMonthOffset),
      })) ??
      proposal?.costs ??
      [],
    receipts:
      values?.receipts.map((r) => ({
        ...r,
        share: percentageText(r.share),
        feeRate: percentageText(r.feeRate),
        delayDays: text(r.delayDays),
      })) ??
      proposal?.receipts ??
      [],
    payments: values?.otherPayments.map((p) => ({ ...p, amount: text(p.amount) })) ?? [],
    confirmations: saved
      ? { ...saved.confirmations }
      : {
          operatingCosts: 'UNKNOWN',
          receipts: 'UNKNOWN',
          debtPayments: 'UNKNOWN',
          taxPayments: 'UNKNOWN',
          otherPayments: 'UNKNOWN',
          cashScope: 'UNKNOWN',
          reconciliation: 'UNKNOWN',
        },
    taxReserve: text(values?.taxReserveAmount),
  }
}
/** Schema3 dated schedules cannot be converted to schema2 fixed delays implicitly. */
export function manualReplacementDraft(draft: AssumptionDraft): AssumptionDraft {
  return {
    ...draft,
    costs: draft.costs.map((cost) => ({
      ...cost,
      paymentDay: '',
      paymentMonthOffset: '',
      currentMonthPayment: 'UNKNOWN',
    })),
    receipts: [],
    payments: [],
    confirmations: {
      operatingCosts: 'UNKNOWN',
      receipts: 'UNKNOWN',
      debtPayments: 'UNKNOWN',
      taxPayments: 'UNKNOWN',
      otherPayments: 'UNKNOWN',
      cashScope: 'UNKNOWN',
      reconciliation: 'UNKNOWN',
    },
    partial: false,
  }
}
function integer(text: string, label: string, max = Number.MAX_SAFE_INTEGER, min = 0): number {
  if (
    !/^\d+$/.test(text) ||
    !Number.isSafeInteger(Number(text)) ||
    Number(text) < min ||
    Number(text) > max
  )
    throw new Error(`${label}: ${min}~${max} 범위의 원 단위 정수를 입력해 주세요.`)
  return Number(text)
}
function rate(text: string, label: string, growth = false) {
  const value = percent(text)
  // percent() returns normalized decimal text (no exponent or trailing zeroes).
  // [0,1] is exactly 0, 0.<digits> or 1; (-1,0) is -0.<digits>.
  // Number coercion would collapse values adjacent to the inclusive/exclusive bounds.
  const nonnegativeUnitRate = /^(?:0(?:\.\d+)?|1)$/.test(value.text)
  const negativeGrowth = growth && /^-0\.\d+$/.test(value.text)
  if (!nonnegativeUnitRate && !negativeGrowth)
    throw new Error(`${label}: 허용 범위를 확인해 주세요.`)
  return value
}
function date(text: string) {
  if (
    !/^\d{4}-\d{2}-\d{2}$/.test(text) ||
    !Number.isFinite(Date.parse(text)) ||
    new Date(text).toISOString().slice(0, 10) !== text
  )
    throw new Error('유효한 날짜를 입력해 주세요.')
  return text
}
export function draftPayload(d: AssumptionDraft): {
  userConfirmed: true
  baselineAssumptions: ApprovedAssumptions
} {
  for (const payment of d.payments) {
    if (!payment.heldCardEvidenceKey) continue
    if (!payment.heldCardPaymentTreatment)
      throw new Error('보유 카드 근거의 처리 방식을 명시해 주세요.')
    if (payment.category !== 'OTHER' || payment.state !== 'PENDING' || payment.replacesSourceKey)
      throw new Error('보유 카드 근거는 확인한 기타 미지급 일정에만 연결할 수 있어요.')
    if (
      payment.heldCardPaymentTreatment === 'REPLACES_COST_OCCURRENCE' &&
      !payment.replacesCostOccurrence
    )
      throw new Error('대체할 운영 비용과 발생 월을 선택해 주세요.')
    if (
      payment.heldCardPaymentTreatment === 'ADDITIONAL_OBLIGATION' &&
      payment.replacesCostOccurrence
    )
      throw new Error('추가 의무에는 운영 비용 대체 대상을 지정할 수 없어요.')
  }
  const assumptions: ApprovedAssumptions = {
    schemaVersion: 1,
    effectiveFrom: date(d.effectiveFrom),
    effectiveTo: date(d.effectiveTo),
    revenue: {
      sourceScope: 'POS_ONLY',
      acceptedPartialHistory: d.partial,
      monthlyGrowthRate: d.growth === '' ? null : rate(d.growth, '성장률', true),
      seasonality: Object.fromEntries(
        Object.entries(d.seasonality)
          .filter(([, v]) => v !== '')
          .map(([k, v]) => {
            if (!/^\d+(?:\.\d{1,36})?$/.test(v))
              throw new Error('계절 배수는 소수점 이하 36자리까지 입력해 주세요.')
            return [k, decimal(v)]
          }),
      ),
      confirmedClosedDates: d.closedDates
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean)
        .map(date),
      ...(d.remainingRevenue === ''
        ? {}
        : {
            currentDay: {
              date: date(d.currentDayDate),
              remainingRevenue: integer(d.remainingRevenue, '당일 남은 매출'),
            },
          }),
    },
    costs: d.costs.map((c) => ({
      ...c,
      amount: c.driver === 'FIXED' ? integer(c.amount, '월 고정 금액') : null,
      rate: c.driver === 'REVENUE' ? rate(c.rate, '매출 대비 비용률') : null,
      effectiveFrom: date(c.effectiveFrom),
      effectiveTo: date(c.effectiveTo),
      paymentDay: integer(c.paymentDay, '지급일', 31, 1),
      paymentMonthOffset: integer(c.paymentMonthOffset, '지급 월 지연', 12),
    })),
    receipts: d.receipts.map((r) => ({
      ...r,
      share: rate(r.share, '정산 비중'),
      feeRate: rate(r.feeRate, '정산 수수료율'),
      delayDays: integer(r.delayDays, '입금 지연일', 366),
    })),
    otherPayments: d.payments.map((p) => ({
      ...p,
      amount: integer(p.amount, '지급 금액'),
      dueDate: date(p.dueDate),
    })),
    confirmations: { ...d.confirmations },
    taxReserveAmount: d.taxReserve === '' ? null : integer(d.taxReserve, '세금 준비금'),
  }
  const counts = {
    operatingCosts: assumptions.costs.length,
    receipts: assumptions.receipts.length,
    debtPayments: assumptions.otherPayments.filter((p) => p.category === 'LOAN').length,
    taxPayments: assumptions.otherPayments.filter((p) => p.category === 'TAX').length,
    otherPayments: assumptions.otherPayments.filter((p) => p.category === 'OTHER').length,
  }
  for (const [key, count] of Object.entries(counts)) {
    const confirmation = assumptions.confirmations[key as keyof typeof counts]
    if ((confirmation === 'NONE' && count > 0) || (confirmation === 'CONFIRMED' && count === 0))
      throw new Error('항목 있음/없음 확인과 입력 목록이 일치해야 해요.')
  }
  return { userConfirmed: true, baselineAssumptions: assumptions }
}
