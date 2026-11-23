import type { EditorCard, EditorEffect } from '@/features/scenario-draft/scenarioEditorApi'
import {
  confirmRecommendationDraft,
  type RecommendationFormInput,
} from '@/features/card-library/recommendationDraft'
import type { EffectSuggestion } from '@/features/card-library/recommendation'

export type StoredEffectInput = RecommendationFormInput & {
  enabled: boolean
  paymentMode: string
  installmentMonths: string
  upfrontPercent: string
}
export const isAmountExpense = (effect: EditorEffect) =>
  effect.valueUnit === 'KRW' &&
  ['ONE_TIME_EXPENSE', 'RECURRING_EXPENSE'].includes(effect.effectType)

function paymentFields(effect: EditorEffect) {
  const terms = effect.paymentTerms
  const saved = terms && typeof terms === 'object' ? (terms as Record<string, unknown>) : {}
  return {
    paymentMode: typeof saved.mode === 'string' ? saved.mode : '',
    installmentMonths:
      typeof saved.installmentMonths === 'number' ? String(saved.installmentMonths) : '',
    upfrontPercent:
      typeof saved.upfrontRate === 'number'
        ? String(Number((saved.upfrontRate * 100).toFixed(10)))
        : '',
  }
}
/**
 * 나비효과 띠. 첫 실행 월 기준 **상대** 오프셋이다 — 화면이 지금 카드 위치에 더해 그린다.
 * 카드를 옮기면 띠가 따라오고, 1년 밖 부분은 화면이 잘라 보인다 (BR-047 · OQ-062).
 */
export function storedEffectBands(card: EditorCard, months: string[]) {
  const first = Math.min(...card.executionMonths.map((month) => months.indexOf(month)))
  if (!Number.isFinite(first) || first < 0) return []
  return card.effects.flatMap((effect, index) => {
    if (
      effect.effectRole !== 'BUTTERFLY' ||
      !effect.enabled ||
      !effect.confirmedByUser ||
      effect.periodAnchor !== 'FIRST_EXECUTION' ||
      effect.value == null ||
      typeof effect.startOffsetMonths !== 'number' ||
      typeof effect.durationMonths !== 'number'
    )
      return []
    let from = effect.startOffsetMonths,
      to = from + effect.durationMonths - 1
    const oneTimeExpense = isAmountExpense(effect) && effect.effectType === 'ONE_TIME_EXPENSE'
    if (oneTimeExpense) {
      const payment = paymentFields(effect)
      if (payment.paymentMode === 'LUMP_SUM') to = from
      else if (payment.paymentMode === 'INSTALLMENT') {
        const count = Number(payment.installmentMonths)
        const upfront = Number(payment.upfrontPercent)
        if (
          !Number.isSafeInteger(count) ||
          count < 2 ||
          payment.upfrontPercent === '' ||
          upfront < 0 ||
          upfront >= 100
        )
          return []
        to = from + count - 1
        if (upfront === 0) from += 1
      } else return []
    }
    if (from < 0 || to < from) return []
    const value =
      effect.valueUnit === 'RATE'
        ? Number((effect.value * 100).toFixed(4)) + '%'
        : effect.value.toLocaleString('ko-KR') + (effect.valueUnit === 'KRW' ? '원' : '일')
    const type = effect.effectType.includes('EXPENSE')
      ? '지출'
      : effect.effectType === 'SETTLEMENT_DELAY'
        ? '입금 지연'
        : '매출'
    const label =
      type +
      ' ' +
      (oneTimeExpense ? '총 ' : '') +
      value +
      (effect.direction === 'DECREASE' ? ' 감소' : ' 증가')
    return [{ id: effect.effectId ?? String(index), startOffset: from, endOffset: to, label }]
  })
}
const types = [
  'ONE_TIME_EXPENSE',
  'RECURRING_EXPENSE',
  'ONE_TIME_INCOME',
  'RECURRING_INCOME',
  'REVENUE_RATE_CHANGE',
  'EXPENSE_RATE_CHANGE',
  'SETTLEMENT_DELAY',
]
export function editableEffect(effect: EditorEffect) {
  return (
    effect.effectRole === 'BUTTERFLY' &&
    effect.inputMode === 'DIRECT' &&
    effect.periodAnchor === 'FIRST_EXECUTION' &&
    types.includes(effect.effectType) &&
    ['KRW', 'RATE'].includes(effect.valueUnit) &&
    effect.rateBasis !== 'BASELINE_COST_ITEM'
  )
}
export function effectInputs(effects: EditorEffect[]): StoredEffectInput[] {
  return effects.map((effect) => ({
    ...paymentFields(effect),
    enabled: effect.enabled,
    value:
      effect.value == null
        ? ''
        : String(
            effect.valueUnit === 'RATE' ? Number((effect.value * 100).toFixed(8)) : effect.value,
          ),
    direction: effect.direction as StoredEffectInput['direction'],
    rateBasis: typeof effect.rateBasis === 'string' ? effect.rateBasis : '',
    startOffsetMonths: effect.startOffsetMonths == null ? '' : String(effect.startOffsetMonths),
    durationMonths: effect.durationMonths == null ? '' : String(effect.durationMonths),
    confirmed: effect.confirmedByUser,
  }))
}
/** CARD-03 replaces the array: retain IDs, direct effects and unsupported advanced settings. */
export function storedEffects(
  card: EditorCard,
  inputs: StoredEffectInput[],
  months: string[],
): EditorEffect[] {
  if (inputs.length !== card.effects.length) throw Error('효과 목록을 다시 확인해 주세요.')
  return card.effects.map((effect, index) => {
    // Resolved fields belong to responses, not user input.
    const { resolvedBasis: _basis, resolvedPeriod: _period, ...original } = effect
    if (!editableEffect(effect)) return original
    const input = inputs[index]!
    if (!input.enabled) return { ...original, enabled: false }
    const result = confirmRecommendationDraft(
      {
        suggestionId: String(index),
        title: '',
        reason: '',
        effectType: effect.effectType as EffectSuggestion['effectType'],
        direction: input.direction,
        rateBasis: input.rateBasis,
        sourceRefs: [],
        limitations: [],
      },
      input,
    )
    if (result.error) throw Error(result.error)
    const value = result.draft!
    if (effect.effectType === 'REVENUE_RATE_CHANGE' && input.rateBasis !== 'BASELINE_REVENUE')
      throw Error('매출 변화는 기본 예상 매출을 기준으로 입력해 주세요.')
    if (value.valueUnit === 'RATE' && !/^\d+(?:\.\d{1,4})?$/.test(input.value.trim()))
      throw Error('비율은 소수점 네 자리까지 입력해 주세요.')
    const starts = card.executionMonths.map((month) => months.indexOf(month))
    const first = Math.min(...starts)
    if (
      !starts.length ||
      starts.some((start) => start < 0) ||
      first + value.startOffsetMonths + value.durationMonths > months.length
    )
      throw Error('효과 기간은 첫 실행 월부터 예상 기간 안에 있어야 해요.')
    if (value.valueUnit === 'RATE' && value.value > 0.6)
      throw Error('비율은 0~60%로 입력해 주세요.')
    const { suggestionId: _id, ...fields } = value
    if (!isAmountExpense(effect)) return { ...original, ...fields, enabled: true }
    if (!['LUMP_SUM', 'INSTALLMENT'].includes(input.paymentMode))
      throw Error('결제 방식을 선택해 주세요.')
    if (input.paymentMode === 'LUMP_SUM')
      return {
        ...original,
        ...fields,
        enabled: true,
        paymentTerms: { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 },
      }
    if (effect.effectType !== 'ONE_TIME_EXPENSE')
      throw Error('반복 지출은 매월 일시불로 납부해 주세요.')
    const count = Number(input.installmentMonths)
    if (
      !/^\d+$/.test(input.installmentMonths.trim()) ||
      !Number.isSafeInteger(count) ||
      count < 2 ||
      first + value.startOffsetMonths + count > months.length
    )
      throw Error('납부 기간은 2개월 이상이며 예상 기간 안에 있어야 해요.')
    const upfront = Number(input.upfrontPercent)
    if (!/^\d+(?:\.\d{1,4})?$/.test(input.upfrontPercent.trim()) || upfront < 0 || upfront >= 100)
      throw Error('첫 달 납부 비율은 0% 이상 100% 미만, 소수점 네 자리까지 입력해 주세요.')
    return {
      ...original,
      ...fields,
      enabled: true,
      paymentTerms: { mode: 'INSTALLMENT', installmentMonths: count, upfrontRate: upfront / 100 },
    }
  })
}
