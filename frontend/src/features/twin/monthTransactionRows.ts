import { categoryLabels } from '@/features/transaction-review/model'
import type { ObservedTransaction } from './cashflowData'

/* 프로토타입의 "N월 고정비 · N월 정산 입금" 카드 두 장. 선택한 달에 동결된 거래를 분류로 고른다.
   고정비: 매달 비슷하게 나가는 지출 분류. 정산 입금: 카드사·배달앱이 넣어 주는 매출성 입금.
   카드에는 금액이 큰 순으로 몇 건만 보이고, 건수와 합계는 해당 분류 전체 기준이다 (S15P21A308-492). */
export const FIXED_COST_CATEGORIES: readonly string[] = [
  'FIXED_OPEX',
  'PAYROLL',
  'DEBT_PRINCIPAL',
  'RENT',
  'FINANCE_COST',
]
export const SETTLEMENT_CATEGORIES: readonly string[] = ['SALES', 'OPERATING_INCOME']
export const CARD_ROW_LIMIT = 5

const labels: Record<string, string> = {
  ...categoryLabels,
  OPERATING_INCOME: '영업수입',
  RENT: '임대료',
}

export function pickCardRows(
  items: ObservedTransaction[],
  direction: 'IN' | 'OUT',
  categories: readonly string[],
) {
  return items
    .filter(
      (row) =>
        row.direction === direction && row.category != null && categories.includes(row.category),
    )
    .sort((a, b) => b.amount - a.amount || a.date.localeCompare(b.date))
}

export const cardCategoryLabel = (category: string | null) =>
  labels[category ?? ''] ?? '분류 확인 필요'
