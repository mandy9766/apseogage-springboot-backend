import { describe, expect, it } from 'vitest'
import { CARD_CATEGORIES, CARD_PRESETS, findCardPreset, listCardPresets } from '../presets'
import {
  LUMP_SUM,
  allowsInstallment,
  installmentTerms,
  isCashOutflow,
  isCostReduction,
  isOneTime,
  recurrenceOf,
  unitLabelOf,
} from '../rules'

const ids = new Set(CARD_PRESETS.map((p) => p.presetId))
const all = { category: null, industry: null } as const
const INDUSTRIES = ['CAFE', 'RESTAURANT', 'BAKERY', 'BAR', 'OTHER'] as const

describe('CARD_PRESETS — 프로토타입 26장 + 카페·요식업 20장', () => {
  it('공통 26장은 프로토타입 분포(5·5·5·4·3·4)를 유지하고, 업종 카드는 외부 변화를 뺀 카테고리당 4장이다', () => {
    const common = CARD_PRESETS.filter((p) => p.industries === 'ALL')
    expect(common).toHaveLength(26)
    expect(CARD_CATEGORIES.map((c) => common.filter((p) => p.category === c.code).length)).toEqual([
      5, 5, 5, 4, 3, 4,
    ])
    const scoped = CARD_PRESETS.filter((p) => p.industries !== 'ALL')
    expect(scoped).toHaveLength(20)
    for (const c of CARD_CATEGORIES) {
      expect(scoped.filter((p) => p.category === c.code)).toHaveLength(
        c.code === 'EXTERNAL' ? 0 : 4,
      )
    }
  })

  it('presetId 는 유일하고 카테고리·업종·kind 는 계약 Enum 만 쓴다', () => {
    expect(ids.size).toBe(CARD_PRESETS.length)
    const codes = new Set(CARD_CATEGORIES.map((c) => c.code))
    for (const p of CARD_PRESETS) {
      expect(codes.has(p.category)).toBe(true)
      expect(p.kind).toBe(p.category === 'EXTERNAL' ? 'SHOCK' : 'DECISION')
      if (p.industries !== 'ALL') {
        expect(p.industries.length).toBeGreaterThan(0)
        for (const i of p.industries) expect(INDUSTRIES).toContain(i)
      }
    }
  })

  it('CARD-01 검증 항목 — 모든 프리셋에 directInputSchema·scheduleSchema 와 1개 이상의 effectSchema', () => {
    for (const p of CARD_PRESETS) {
      expect(p.directInputSchema.amountBasis).toBe('PER_EXECUTION')
      expect(p.scheduleSchema.runDurationMonths).toEqual({ min: 1, max: 12 })
      expect(p.effectSchemas.length).toBeGreaterThan(0)
      const direct = p.effectSchemas.filter((e) => e.effectRole === 'DIRECT')
      expect(direct).toHaveLength(1)
      expect(direct[0]!.effectType).toBe(p.directInputSchema.effectType)
      for (const e of p.effectSchemas) {
        if (e.valueUnit === 'RATE') expect(e.rateBasis).not.toBeNull()
        else expect(e.rateBasis).toBeNull()
      }
    }
  })

  it('defaultValue 는 전부 null 이고 예시 값은 0 이상 정수다 — 부호는 effectType 이 정한다', () => {
    for (const p of CARD_PRESETS) {
      const d = p.directInputSchema
      expect(d.defaultValue).toBeNull()
      expect(d.required).toBe(d.exampleValue !== null)
      if (d.exampleValue !== null) {
        expect(Number.isInteger(d.exampleValue)).toBe(true)
        expect(d.exampleValue).toBeGreaterThanOrEqual(d.min)
        expect(d.exampleValue).toBeLessThanOrEqual(d.max)
      }
    }
  })

  it('related · conflict 는 실재하는 presetId 만 가리키고 자기 자신을 가리키지 않는다', () => {
    for (const p of CARD_PRESETS) {
      for (const ref of [...p.relatedPresetIds, ...p.conflictPresetIds]) {
        expect(ids.has(ref), `${p.presetId} → ${ref}`).toBe(true)
        expect(ref).not.toBe(p.presetId)
      }
    }
  })

  it('금액을 요구하지 않는 프리셋은 입력을 강요하지 않는다 — 정산 지연은 일수다', () => {
    const p = findCardPreset('settlement-delay')!
    expect(p.directInputSchema.valueUnit).toBe('DAY')
    expect(p.directInputSchema.exampleValue).toBe(3)
    expect(unitLabelOf(p)).toBe('일')
  })

  it('한 번에 나가는 돈을 매월로 표시하지 않는다 — 총액·매월·회차 구분', () => {
    for (const id of [
      'buy-coffee-machine',
      'interior-renovation',
      'expand-store',
      'bulk-purchase',
      'repay-loan',
      'sudden-expense',
    ]) {
      const p = findCardPreset(id)!
      expect(isOneTime(p.directInputSchema.effectType), id).toBe(true)
      expect(unitLabelOf(p), id).toBe('한 번')
    }
    const hire = findCardPreset('hire-staff')!
    expect(recurrenceOf(hire.directInputSchema.effectType)).toBe('MONTHLY')
    expect(unitLabelOf(hire)).toBe('매월')
  })

  it('프로토타입 표기와 계약이 어긋난 카드는 contractNote 로 남긴다', () => {
    for (const id of [
      'renegotiate-rent',
      'tidy-insurance-tax',
      'join-delivery-app',
      'settlement-delay',
    ]) {
      expect(findCardPreset(id)!.contractNote, id).not.toBeNull()
    }
  })
})

describe('결제 조건 — 일시불/할부 (2026-09-10 결정)', () => {
  it('분할은 일회 금액 유출만 허용한다 (card-effect.md)', () => {
    expect(allowsInstallment(findCardPreset('buy-coffee-machine')!)).toBe(true)
    expect(allowsInstallment(findCardPreset('take-loan')!)).toBe(false) // 유입
    expect(allowsInstallment(findCardPreset('hire-staff')!)).toBe(false) // 반복
    expect(allowsInstallment(findCardPreset('settlement-delay')!)).toBe(false) // 일수
  })

  it('일시불은 installmentMonths=1, 분할은 2 이상 정수만, upfrontRate 는 0 고정', () => {
    expect(LUMP_SUM).toEqual({ mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 })
    expect(installmentTerms(12)).toEqual({
      mode: 'INSTALLMENT',
      installmentMonths: 12,
      upfrontRate: 0,
    })
    expect(installmentTerms(1)).toBeNull()
    expect(installmentTerms(2.5)).toBeNull()
    expect(installmentTerms(0)).toBeNull()
  })

  it('현금 유출 여부는 표시에만 쓰고 부호를 저장하지 않는다', () => {
    expect(isCashOutflow({ effectType: 'ONE_TIME_EXPENSE', direction: 'INCREASE' })).toBe(true)
    expect(isCashOutflow({ effectType: 'RECURRING_INCOME', direction: 'INCREASE' })).toBe(false)
    expect(isCashOutflow({ effectType: 'SETTLEMENT_DELAY', direction: 'INCREASE' })).toBe(false)
  })

  it('비용 절감은 수입이 아니라 RECURRING_EXPENSE + DECREASE 다 (2026-09-10 결정)', () => {
    for (const id of [
      'renegotiate-card-fee',
      'change-utility-plan',
      'renegotiate-rent',
      'tidy-insurance-tax',
    ]) {
      const d = findCardPreset(id)!.directInputSchema
      expect(d.effectType, id).toBe('RECURRING_EXPENSE')
      expect(d.direction, id).toBe('DECREASE')
      expect(isCostReduction(d), id).toBe(true)
      expect(isCashOutflow(d), id).toBe(false)
    }
    const incomes = CARD_PRESETS.filter(
      (p) => p.directInputSchema.effectType === 'RECURRING_INCOME',
    )
    expect(incomes.map((p) => p.presetId)).toEqual(['join-delivery-app', 'raise-price'])
    expect(allowsInstallment(findCardPreset('renegotiate-rent')!)).toBe(false)
  })
})

describe('findCardPreset · listCardPresets', () => {
  it('이름이 아니라 presetId 로 찾는다', () => {
    expect(findCardPreset('hire-staff')?.title).toBe('직원 채용')
    expect(findCardPreset('직원 채용')).toBeUndefined()
  })

  it('업종이 없으면 공통 카드만, 업종이 있으면 공통 + 해당 업종 카드 (FR-SCN-025)', () => {
    expect(listCardPresets(all)).toHaveLength(26)
    const cafe = listCardPresets({ category: null, industry: 'CAFE' })
    expect(cafe.length).toBeGreaterThan(26)
    expect(cafe.every((p) => p.industries === 'ALL' || p.industries.includes('CAFE'))).toBe(true)
    expect(cafe.some((p) => p.presetId === 'change-bean-supplier')).toBe(true)
    expect(cafe.some((p) => p.presetId === 'replace-oven')).toBe(false)
    expect(listCardPresets({ category: null, industry: 'OTHER' })).toHaveLength(26)
  })

  it('카테고리 필터는 업종 필터와 함께 걸리고 원본을 노출하지 않는다', () => {
    const ops = listCardPresets({ category: 'OPERATION', industry: 'BAKERY' })
    expect(ops.every((p) => p.category === 'OPERATION')).toBe(true)
    expect(ops.map((p) => p.presetId)).toContain('bulk-packaging')
    expect(listCardPresets(all)).not.toBe(CARD_PRESETS)
  })
})
