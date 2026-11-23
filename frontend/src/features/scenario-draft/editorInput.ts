import { publicPresetDisplay } from '@/features/card-library/publicCatalog'
import { parseManWonInput } from '@/shared/lib/money'
import type { PublicCardPreset } from '@/features/card-library/publicCatalog'
import type { EditorScenario } from './scenarioEditorApi'
export function cardCreateInput(preset: PublicCardPreset, amountMan: number | undefined) {
  const schema = preset.directInputSchema
  const value = directInputValue(schema.valueUnit, amountMan)
  if (!preset.actionType || !publicPresetDisplay(preset).editable || schema.min == null
    || value < schema.min || schema.max != null && value > schema.max)
    throw new Error('카드의 입력 기준과 직접 입력한 값을 확인해 주세요.')
  const recurring = schema.effectType.startsWith('RECURRING_')
  return {
    kind: preset.kind,
    actionType: preset.actionType,
    presetId: preset.presetId,
    title: preset.title,
    effects: [
      {
        effectRole: 'DIRECT',
        effectType: schema.effectType,
        enabled: true,
        inputMode: 'DIRECT',
        value,
        valueUnit: schema.valueUnit,
        direction: schema.direction,
        valueOperation: 'DELTA',
        rateBasis: schema.rateBasis,
        scope: { type: 'STORE', referenceKey: null },
        changeCause: 'USER_ESTIMATE',
        costLink: null,
        periodAnchor: 'EACH_EXECUTION',
        startOffsetMonths: 0,
        durationMonths: null,
        recurrence: recurring ? 'MONTHLY' : 'NONE',
        paymentTerms:
          schema.effectType === 'ONE_TIME_EXPENSE'
            ? { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 }
            : null,
        source: 'USER_INPUT',
        confirmedByUser: true,
      },
    ],
    scheduleMode: 'USER_SELECTED',
    executionMonths: [],
    allowedMonths: [],
    runDurationMonths: null,
    locked: false,
  }
}
export type DatedPlans = Record<string, { starts: number[]; len: number }>
/**
 * BR-047 — 카드는 한 번 실행한다. 시작 달이 여럿이면 그중 하나를 고를 후보이고, 맡기면 12개월 전부가
 * 후보다. 후보가 하나면 그 달로 고정하고, 둘 이상이면 가장 이른 후보를 실행 월로 두고 탐색에 맡긴다.
 */
export function timelineInput(draft: EditorScenario, months: string[], plans: DatedPlans, autos: Record<string, boolean> = {}) {
  if (!months.length || months.some((m) => !/^\d{4}-(0[1-9]|1[0-2])$/.test(m)))
    throw new Error('기준 연월을 확인해 주세요.')
  const moves = Object.entries(plans).map(([cardId, p]) => {
    const auto = !!autos[cardId]
    if (
      !draft.cards.some((c) => c.cardId === cardId) ||
      (!auto && !p.starts.length) ||
      !Number.isInteger(p.len) ||
      p.len < 1 ||
      p.len > 12 ||
      p.starts.some((i) => !Number.isInteger(i) || i < 0 || i >= months.length)
    )
      throw new Error('카드 시작 연월과 기간을 확인해 주세요.')
    const starts = [...new Set(p.starts)].sort((a, b) => a - b)
    const candidates = auto ? months.map((_, i) => i) : starts
    const single = candidates.length === 1
    return {
      cardId,
      scheduleMode: single ? 'USER_SELECTED' : 'AUTO_PLACED',
      executionMonths: [months[starts[0] ?? 0]!],
      allowedMonths: single ? [] : candidates.map((i) => months[i]!),
      runDurationMonths: p.len,
    }
  })
  return {
    expectedScenarioVersion: draft.scenarioVersion,
    operatingPolicy: draft.operatingPolicy,
    moves,
  }
}
/**
 * V8_20260924 — 유보 비율은 두 유형 모두 확인받는다 (FR-SCN-027 · BR-046).
 * `current` 는 더 이상 펼치지 않는다 — 예전 V6·V7 초안도 이 화면에서 다시 저장하면
 * 사용자가 비율을 다시 확인한 것이므로 V8 로 올라간다 (Spec 2026-09-25 §핵심 설계 3).
 */
export function operatingPolicyInput(type: string, percent: number) {
  if (type !== 'MAX_REVENUE' && type !== 'KEEP_RESERVE') throw Error('운영 유형을 확인해 주세요.')
  if (!Number.isFinite(percent) || percent < 10 || percent > 70)
    throw Error('남겨둘 비율을 확인해 주세요.')
  return {
    basis: 'BASELINE_NET_CASHFLOW' as const,
    targetMetric: 'MONTH_NET_CASHFLOW' as const,
    policyVersion: 'V8_20260924' as const,
    profileType: type === 'MAX_REVENUE' ? ('MAX_REVENUE' as const) : ('KEEP_RESERVE' as const),
    reserveRatio: percent / 100,
  }
}

/** UI uses 만원 for money and percent for rates; storage uses 원 and a ratio. */
export function directInputValue(unit: string, display: number | undefined) {
  if (display == null || !Number.isFinite(display)) throw Error('값을 입력해 주세요.')
  const parsed = parseManWonInput(String(Math.abs(display)))
  if (parsed.status !== 'OK') throw Error('소수 넷째 자리까지 입력해 주세요.')
  if (unit === 'KRW') return parsed.won
  if (unit === 'RATE') return parsed.won / 1000000
  throw Error('지원하지 않는 입력 단위예요.')
}
