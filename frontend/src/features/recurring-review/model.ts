export const categories = [
  'RENT',
  'PAYROLL',
  'LOAN',
  'LEASE',
  'UTILITY',
  'SUBSCRIPTION',
  'SUPPLY',
  'OTHER',
  'UNCLASSIFIED',
] as const
export type Category = (typeof categories)[number]
export const categoryLabels: Record<Category, string> = {
  RENT: '임차료',
  PAYROLL: '급여성 지출',
  LOAN: '대출',
  LEASE: '리스',
  UTILITY: '공과금',
  SUBSCRIPTION: '구독료',
  SUPPLY: '매입',
  OTHER: '기타',
  UNCLASSIFIED: '미분류',
}
export type Status = 'DETECTED' | 'CONFIRMED' | 'MODIFIED' | 'EXCLUDED'
export const reviewReasonLabels: Record<string, string> = {
  UNCLASSIFIED: '아직 분류되지 않았습니다.',
  LOW_CONFIDENCE: '분류가 확실하지 않습니다.',
  MIXED_AMOUNTS: '금액 변동이 커 확인이 필요합니다.',
  PAYEE_COUNT_UNCERTAIN: '급여성 수취인 수를 확인해 주세요.',
  EVIDENCE_CHANGED: '이전 확정값과 근거는 과거 기록입니다. 최신 근거를 다시 확인해 주세요.',
}
export const statusLabels: Record<Status, string> = {
  DETECTED: '확인 필요',
  CONFIRMED: '확정',
  MODIFIED: '수정됨',
  EXCLUDED: '제외됨',
}
export type Decision = {
  status: Exclude<Status, 'DETECTED'>
  category?: Category
  amount?: number
  label?: string
}
export interface Scope {
  businessId: string
  storeId: string
  contextKey: string
}
export interface Candidate {
  candidateId: string
  status: Status
  suggestedCategory: Category
  confirmedCategory?: Category | null
  classificationSource?: 'USER_INPUT' | 'MERCHANT_RULE' | 'AI_INTERPRETED' | null
  categoryConfidence?: number | null
  averageAmount: number
  confirmedAmount?: number | null
  label?: string | null
  counterparty?: string | null
  needsReview: boolean
  reviewReason?: string | null
  categoryReason?: string | null
  note?: string | null
  frequency: { type: string; dayOfMonth?: number }
  occurrenceCount: number
  evidenceTransactions: { transactionId: string; occurredAt: string; amount: number }[]
}
export interface CandidatePage {
  content: Candidate[]
  page: { number: number; size: number; totalElements: number; totalPages: number }
}
export interface SaveResult {
  twinRebuildRequired: boolean
}
export interface BulkResult extends SaveResult {
  confirmedCount: number
  failedCount: number
  failures: { candidateId: string; reason: string }[]
}
export interface ReviewApi {
  list(scope: Scope, page: number, status: Status | '', signal: AbortSignal): Promise<CandidatePage>
  decide(scope: Scope, id: string, decision: Decision): Promise<SaveResult>
  bulk(
    scope: Scope,
    ids: string[],
    status: 'CONFIRMED' | 'EXCLUDED',
    key: string,
  ): Promise<BulkResult>
}
export interface ReviewBinding {
  scope: Scope
  api: ReviewApi
}
export function validScope(scope: Scope) {
  return (
    /^biz_[a-zA-Z0-9]+$/.test(scope.businessId) &&
    /^str_[a-zA-Z0-9]+$/.test(scope.storeId) &&
    !!scope.contextKey.trim()
  )
}
export function modifiedDecision(category: string, amount: string, label: string): Decision {
  if (!categories.includes(category as Category)) throw new Error('분류를 선택해 주세요.')
  if (!/^\d+$/.test(amount) || !Number.isSafeInteger(Number(amount)))
    throw new Error('금액은 0원 이상의 원 단위 정수로 입력해 주세요.')
  if (label.length > 100) throw new Error('명칭은 100자까지 입력해 주세요.')
  return { status: 'MODIFIED', category: category as Category, amount: Number(amount), label }
}
