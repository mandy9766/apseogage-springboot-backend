export const transactionCategories = [
  'SALES',
  'MATERIAL_COST',
  'PAYROLL',
  'FIXED_OPEX',
  'VARIABLE_OPEX',
  'FACILITY',
  'FINANCE_COST',
  'DEBT_PRINCIPAL',
  'FINANCE_INCOME',
  'TAX_ETC',
  'INTERNAL_TRANSFER',
  'OWNER_INJECTION',
  'OWNER_WITHDRAWAL',
  'UNKNOWN',
] as const
export type TransactionCategory = (typeof transactionCategories)[number]
export const categoryLabels: Record<TransactionCategory, string> = {
  SALES: '매출',
  MATERIAL_COST: '식자재비',
  PAYROLL: '인건비',
  FIXED_OPEX: '고정비',
  VARIABLE_OPEX: '변동비',
  FACILITY: '시설·장비',
  FINANCE_COST: '금융비용',
  DEBT_PRINCIPAL: '부채 원금상환',
  FINANCE_INCOME: '금융수익',
  TAX_ETC: '세금·기타',
  INTERNAL_TRANSFER: '내부이체',
  OWNER_INJECTION: '사장님 입금',
  OWNER_WITHDRAWAL: '사장님 출금',
  UNKNOWN: '미분류',
}
/* 서버는 POS 매출 적요를 `POS 매출 {결제수단 코드}` 로 만든다 (PosSaleNormalizer).
   코드만 한국어로 바꾼다. 모르는 코드는 그대로 둔다. */
const posPaymentMethods: Record<string, string> = {
  CARD: '카드',
  CASH: '현금',
  EASY_PAY: '간편결제',
  DELIVERY_APP: '배달앱',
  OTHER: '기타',
}
export const readablePosSale = (text: string) =>
  text.replace(/^POS 매출 ([A-Z_]+)$/, (whole, code: string) =>
    posPaymentMethods[code] ? `POS 매출 ${posPaymentMethods[code]}` : whole,
  )
export type Scope = { businessId: string; storeId: string; contextKey: string }
export type ListFilters = {
  eventId?: string
  from?: string
  to?: string
  direction?: 'IN' | 'OUT'
  category?: TransactionCategory[]
  status?: 'OBSERVED' | 'EXPECTED' | 'PLANNED' | 'SCENARIO'
  classification?: 'UNCLASSIFIED' | 'NEEDS_REVIEW' | 'CONFIRMED'
  excluded?: boolean
  keyword?: string
  page: number
  size: number
}
export type Transaction = {
  eventId: string
  eventType: string
  direction: 'IN' | 'OUT'
  amount: number
  status: string
  occurredAt: string | null
  expectedAt: string | null
  category: TransactionCategory
  counterparty: string | null
  memo: string | null
  /** 제공자 거래 적요. counterparty 가 비어도 이 값은 대부분 있다 (TX-01). */
  description?: string | null
  sourceType: string
  sourceId: string | null
  recurringPatternId: string | null
  confidence: number | null
  classificationSource: string
  needsReview: boolean
  excluded: boolean
  twinVersion: number | null
  oneTime: boolean
}
export type TransactionPage = {
  content: Transaction[]
  page: {
    number: number
    size: number
    totalElements: number
    totalPages: number
    hasNext: boolean
  }
  summary: { totalIn: number; totalOut: number; unclassifiedCount: number }
}
export type ClassificationScope = {
  appliedScope: 'THIS_ONLY' | 'SAME_MERCHANT'
  matchCondition: {
    counterparty: string | null
    direction: 'IN' | 'OUT'
    storeId: string
    periodFrom: string | null
    periodTo: string | null
  }
  affectedTransactionCount: number
  sample: {
    transactionId: string
    occurredAt: string | null
    amount: number
    category: TransactionCategory | null
  }[]
  scopeToken: string
}
export type UpdateInput = {
  category?: TransactionCategory
  excluded?: boolean
  excludeReason?: 'PERSONAL' | 'INTERNAL_TRANSFER' | 'OTHER'
  applyScope: 'THIS_ONLY' | 'SAME_MERCHANT'
  scopeToken?: string
  memo?: string
  oneTime?: boolean
}
export type UpdateResult = {
  transactionId: string
  category: TransactionCategory | null
  classificationSource: 'USER_INPUT'
  excluded: boolean
  appliedScope: 'THIS_ONLY' | 'SAME_MERCHANT'
  affectedTransactionCount: number
  createdRule: { ruleId: string; counterpartyPattern: string | null; revertible: boolean } | null
  memo: string | null
  twinRebuildRequired: boolean
  oneTime: boolean
}
export type ClassificationRule = {
  ruleId: string
  counterpartyPattern: string | null
  category: TransactionCategory | null
  excluded: boolean
  excludeReason: string | null
  appliedCount: number
  createdBy: string
  createdAt: string
  revertible: boolean
}
export type RulePage = {
  content: ClassificationRule[]
  page: {
    number: number
    size: number
    totalElements: number
    totalPages: number
    hasNext?: boolean
  }
}
export type RevertResult = {
  ruleId: string
  revertedCount: number
  skippedCount: number
  twinRebuildRequired: boolean
}
