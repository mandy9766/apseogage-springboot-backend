import { parseManWonInput } from '@/shared/lib/money'
import type { EditorCard } from './scenarioEditorApi'

export const customApplications = {
  ONE_TIME_EXPENSE: '한 번 지출 · 일시불',
  RECURRING_EXPENSE: '매월 지출',
  ONE_TIME_INCOME: '한 번 수입',
  RECURRING_INCOME: '매월 수입',
} as const

export function customCardInput(name: string, amount: string, application: string) {
  const title = name.trim()
  const parsed = parseManWonInput(amount)
  if (!title || title.length > 100) throw Error('카드 이름을 1~100자로 입력해 주세요.')
  if (!Object.hasOwn(customApplications, application)) throw Error('적용 방식을 선택해 주세요.')
  if (parsed.status !== 'OK' || parsed.won > 1000000000000)
    throw Error('금액을 0 이상 1억 만원 이하로 입력해 주세요. 빈 값은 저장할 수 없어요.')
  return {
    kind: 'DECISION',
    actionType: 'CUSTOM',
    title,
    effects: [
      {
        effectRole: 'DIRECT',
        effectType: application,
        enabled: true,
        inputMode: 'DIRECT',
        value: parsed.won,
        valueUnit: 'KRW',
        direction: 'INCREASE',
        valueOperation: 'DELTA',
        rateBasis: null,
        scope: { type: 'STORE', referenceKey: null },
        changeCause: 'USER_ESTIMATE',
        costLink: null,
        periodAnchor: 'EACH_EXECUTION',
        startOffsetMonths: 0,
        durationMonths: null,
        recurrence: application.startsWith('RECURRING_') ? 'MONTHLY' : 'NONE',
        paymentTerms:
          application === 'ONE_TIME_EXPENSE'
            ? { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 }
            : null,
        source: 'USER_INPUT',
        confirmedByUser: true,
      },
    ],
    scheduleMode: 'USER_SELECTED',
    executionMonths: [] as string[],
    allowedMonths: [] as string[],
    runDurationMonths: null,
    locked: false,
  }
}

/** A stored custom card is editable only when its direct amount is unambiguous. */
export function customAmountDisplay(card: EditorCard | undefined) {
  if (!card || card.presetId || card.actionType !== 'CUSTOM') return null
  const direct = card.effects.filter((e) => e.effectRole === 'DIRECT')
  if (direct.length !== 1) return null
  const effect = direct[0]!
  if (
    !Object.hasOwn(customApplications, effect.effectType) ||
    effect.valueUnit !== 'KRW' ||
    effect.inputMode !== 'DIRECT'
  )
    return null
  return {
    editable: true,
    outflow: effect.effectType.endsWith('_EXPENSE')
      ? effect.direction === 'INCREASE'
      : effect.direction === 'DECREASE',
    unit: effect.effectType.startsWith('RECURRING_') ? '매월' : '한 번',
    placeholder: '—',
  }
}
