/** 예정 수입·지출 카드 표시용 순수 계산. 날짜는 모두 서울 기준 YYYY-MM-DD 문자열로 다룬다. */
import { categoryLabels, type TransactionCategory } from '@/features/transaction-review/model'
import type { ApprovedAssumptions } from './assumptions'
import type { Twin } from './model'

export type Scheduled = NonNullable<Twin['scheduledCashflows']>[number]
export type Recurring = NonNullable<Twin['recurringOutflows']>[number]
export type UpcomingEstimated = NonNullable<Twin['upcomingEstimatedCashflows']>[number]

/** 카드 한 행. 등록 예정과 반복 예상을 같은 모양으로 맞춘다. */
export type CardRow = {
  key: string
  direction: 'IN' | 'OUT'
  /** 서울 날짜 YYYY-MM-DD. 없으면 날짜 확인 전 */
  date?: string
  name: string
  subtitle?: string
  amount: number | null
  /** 분석이 잡은 반복 패턴에서 온 예상 행 */
  recurring: boolean
  /** 엔진 기본 예상의 예정 항목(대출·카드대금·세금·보험·정산). "예상" 표시를 붙인다 */
  estimated?: boolean
}

export const seoulDate = (iso: string) =>
  new Date(iso).toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })

/** 'YYYY-MM-DD' → '9.16' */
export const shortDate = (date: string) =>
  `${Number(date.slice(5, 7))}.${Number(date.slice(8, 10))}`

/** 두 날짜 사이 일수. target 이 base 보다 뒤면 양수. */
export function daysBetween(base: string, target: string) {
  const utc = (d: string) =>
    Date.UTC(Number(d.slice(0, 4)), Number(d.slice(5, 7)) - 1, Number(d.slice(8, 10)))
  return Math.round((utc(target) - utc(base)) / 86_400_000)
}

export const daysLeftLabel = (days: number) => (days <= 0 ? '오늘' : `${days}일 뒤`)

/* 부제 자리는 비워 두고, 정산 확인이 필요한 상태에만 표시를 남긴다 (S15P21A308-491). */
export const scheduledSubtitle = (status?: string) =>
  status === 'UNMATCHED' ? undefined : '정산 확인 필요'

const categoryName = (category?: string) =>
  categoryLabels[category as TransactionCategory] ?? '기타'

/* POS 매출에서 만든 정산 입금 예정의 결제 채널별 이름. 채널을 모르는(V40 이전) 버전은 카드라고
   단정하지 않고 "매출 정산" 으로 둔다. */
const settlementNames: Record<string, string> = {
  CARD: '카드 매출 정산',
  DELIVERY: '배달 매출 정산',
  EASY_PAY: '간편결제 정산',
}

/* 이름은 등록 설명 → 동결된 거래처 표시명 → 분류 라벨 순이다 (S15P21A308-492).
   POS 매출에서 만든 정산 입금 예정은 설명이 "정산 예정 CARD 날짜" 형식이고 저장 분류가
   항상 UNKNOWN 이라(SettlementExpectationNormalizer · BR-004) 결제 채널로 이름을 정한다. */
export function scheduledName(row: {
  source?: string
  direction?: string
  category?: string
  description?: string | null
  displayName?: string | null
  paymentChannel?: string | null
}) {
  if (row.source === 'POS' && row.direction === 'IN')
    return (row.paymentChannel && settlementNames[row.paymentChannel]) || '매출 정산'
  const text = (value?: string | null) => (value && value.trim() ? value.trim() : undefined)
  return text(row.description) ?? text(row.displayName) ?? categoryName(row.category)
}

export function scheduledRow(row: Scheduled, index: number): CardRow {
  return {
    key: row.scheduledCashflowId ?? `scheduled-${index}`,
    direction: row.direction === 'OUT' ? 'OUT' : 'IN',
    date: row.expectedAt ? seoulDate(row.expectedAt) : undefined,
    name: scheduledName(row),
    subtitle: scheduledSubtitle(row.reconciliationStatus),
    amount: row.amount ?? null,
    recurring: false,
  }
}

/** 가정 확인에서 "이 반복 패턴을 대체한다" 고 등록한 지급의 패턴 ID 들. 같은 임대료가 두 번 보이지 않게 한다. */
export function replacedPatternIds(assumptions?: ApprovedAssumptions | null) {
  return new Set(
    (assumptions?.costs ?? [])
      .map((cost) => cost.replacesRecurringPatternId)
      .filter((id): id is string => typeof id === 'string' && id.length > 0),
  )
}

/* 반복 지출 패턴 중 다음 발생일이 계산된 것만 나갈 돈 카드에 예상 행으로 올린다 (S15P21A308-492).
   금액은 분석이 잡은 최근 평균이라 등록 예정과 구분해 표시한다. 들어올 돈에는 넣지 않는다 —
   정산 예정이 이미 개별 입금 예정을 담고 있어 겹친다. */
export function recurringRows(
  patterns: Recurring[] | null | undefined,
  replaced: ReadonlySet<string>,
): CardRow[] {
  return (patterns ?? [])
    .filter(
      (pattern) =>
        pattern.nextExpectedAt && !(pattern.patternId && replaced.has(pattern.patternId)),
    )
    .map((pattern, index) => ({
      key: pattern.patternId ?? `recurring-${index}`,
      direction: 'OUT' as const,
      date: pattern.nextExpectedAt!,
      name: pattern.label?.trim() || categoryName(pattern.category),
      subtitle: '반복 지출 · 최근 평균',
      amount: pattern.amount ?? pattern.averageAmount ?? null,
      recurring: true,
    }))
}

/* 엔진 기본 예상이 아는 30일 예정 항목 (S15P21A308-493). 이름·금액은 서버 값 그대로다.
   등록 예정과 같은 날·같은 금액·같은 방향이면 이미 보이는 항목이라 뺀다. */
export function estimatedRows(
  items: UpcomingEstimated[] | null | undefined,
  registered: readonly CardRow[],
): CardRow[] {
  const shown = new Set(registered.map((row) => `${row.direction}|${row.date}|${row.amount}`))
  return (items ?? [])
    .filter((item) => !shown.has(`${item.direction}|${item.date}|${item.amount}`))
    .map((item, index) => ({
      key: `estimated-${index}`,
      direction: item.direction === 'IN' ? 'IN' : 'OUT',
      date: item.date,
      name: item.label,
      amount: item.amount,
      recurring: false,
      estimated: true,
    }))
}

/** 날짜순. 날짜 없는 행은 뒤로. */
export const byDate = (a: CardRow, b: CardRow) =>
  (a.date ?? '9999').localeCompare(b.date ?? '9999') || a.key.localeCompare(b.key)
