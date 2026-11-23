import type { EffectSuggestion } from './recommendation'

/** 사용자가 확인한 로컬 효과 초안. CARD-02/03 저장 응답이나 카드 ID가 아니다. */
export interface ConfirmedRecommendationDraft {
  suggestionId: string
  effectType: EffectSuggestion['effectType']
  direction: EffectSuggestion['direction']
  value: number
  valueUnit: 'KRW' | 'RATE' | 'DAY'
  rateBasis: string | null
  startOffsetMonths: number
  durationMonths: number
  confirmedByUser: true
}

export interface RecommendationFormInput {
  value: string
  direction: EffectSuggestion['direction']
  rateBasis: string
  startOffsetMonths: string
  durationMonths: string
  confirmed: boolean
}

export const suggestionUnit = (type: EffectSuggestion['effectType']): ConfirmedRecommendationDraft['valueUnit'] =>
  type.endsWith('_RATE_CHANGE') ? 'RATE' : type === 'SETTLEMENT_DELAY' ? 'DAY' : 'KRW'

export function confirmRecommendationDraft(suggestion: EffectSuggestion, input: RecommendationFormInput):
  { draft: ConfirmedRecommendationDraft; error?: never } | { error: string; draft?: never } {
  const unit = suggestionUnit(suggestion.effectType)
  const number = (raw: string) => /^\d+(?:\.\d+)?$/.test(raw.trim()) ? Number(raw) : NaN
  const value = number(input.value)
  const offset = number(input.startOffsetMonths)
  const duration = number(input.durationMonths)
  if (!Number.isFinite(value) || value < 0 || value > Number.MAX_SAFE_INTEGER
    || (unit !== 'RATE' && !Number.isSafeInteger(value))) return { error: '값을 입력해 주세요. 금액과 일수는 0 이상의 정수입니다.' }
  if (!Number.isSafeInteger(offset) || offset < 0 || !Number.isSafeInteger(duration) || duration < 1) {
    return { error: '시작은 0 이상의 개월, 기간은 1 이상의 개월로 입력해 주세요.' }
  }
  if (unit === 'RATE' && !['BASELINE_REVENUE', 'BASELINE_OPERATING_EXPENSE'].includes(input.rateBasis)) {
    return { error: '비율의 기준을 선택해 주세요. 개별 비용 항목은 대상 선택 연결 후 사용할 수 있어요.' }
  }
  if (suggestion.effectType === 'EXPENSE_RATE_CHANGE' && input.rateBasis === 'BASELINE_REVENUE') {
    return { error: '비용 변화는 운영비를 기준으로 입력해 주세요.' }
  }
  if (!input.confirmed) return { error: '값·방향·기준·기간을 확인해 주세요.' }
  return { draft: {
    suggestionId: suggestion.suggestionId, effectType: suggestion.effectType,
    direction: input.direction, value: unit === 'RATE' ? value / 100 : value,
    valueUnit: unit, rateBasis: unit === 'RATE' ? input.rateBasis : null,
    startOffsetMonths: offset, durationMonths: duration, confirmedByUser: true,
  } }
}
