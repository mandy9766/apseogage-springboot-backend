import { describe, expect, it } from 'vitest'
import {
  cardsFromLegacy,
  customCardId,
  legacyFromCards,
  reconcileCards,
  type CardDraft,
  type LegacyCardFields,
} from './cardDraft'

const legacy = (over: Partial<LegacyCardFields> = {}): LegacyCardFields => ({
  picked: ['직원 채용', '커피머신 구매', '배달앱 입점', '정산 지연', '내 카드'],
  amounts: {
    '직원 채용': -280,
    '커피머신 구매': -500,
    '배달앱 입점': 180,
    '정산 지연': 0,
    '내 카드': -100,
  },
  pickState: {
    mine: [['내 카드', '월 -100만원', '효과 확인 중', 'pencil', '판매 · 마케팅']],
    chainEdit: {},
  },
  plans: { '직원 채용': { starts: [2, 5], len: 3 } },
  autos: { '커피머신 구매': true },
  ...over,
})

describe('cardsFromLegacy — 이름·만원 → presetId·정수 원', () => {
  const cards = cardsFromLegacy(legacy())

  it('프리셋 카드는 presetId 로 식별하고 금액은 정수 원 절댓값이다 (완료 기준 1)', () => {
    expect(cards['hire-staff']).toMatchObject({
      cardId: 'hire-staff',
      source: { kind: 'PRESET', presetId: 'hire-staff' },
      effectType: 'RECURRING_EXPENSE',
      amountWon: 2_800_000,
      paymentTerms: null,
      schedule: { starts: [2, 5], len: 3 },
      autoPlaced: false,
    })
    expect(cards['join-delivery-app']?.amountWon).toBe(1_800_000)
  })

  it('일회 금액 유출은 일시불 결제 조건을 기본으로 갖는다 (2026-09-10 결정)', () => {
    expect(cards['buy-coffee-machine']).toMatchObject({
      effectType: 'ONE_TIME_EXPENSE',
      amountWon: 5_000_000,
      paymentTerms: { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 },
      autoPlaced: true,
    })
  })

  it('일수 카드는 금액을 담지 않고, 소수 만원은 원 정수로 환산한다', () => {
    expect(cards['settlement-delay']?.amountWon).toBeNull()
    const { 'hire-staff': hire } = cardsFromLegacy(legacy({ amounts: { '직원 채용': -1.5 } }))
    expect(hire?.amountWon).toBe(15_000)
  })

  it('미입력 금액은 null 이며 0 이 아니다', () => {
    const { 'hire-staff': hire } = cardsFromLegacy(legacy({ amounts: {} }))
    expect(hire?.amountWon).toBeNull()
  })

  it('사용자 정의 카드는 CUSTOM 출처·IDLE 분류·pickState 의 분류 라벨을 갖는다', () => {
    expect(cards[customCardId('내 카드')]).toMatchObject({
      source: { kind: 'CUSTOM', title: '내 카드', category: 'MARKETING', classification: 'IDLE' },
      effectType: 'RECURRING_EXPENSE',
      amountWon: 1_000_000,
      paymentTerms: null,
    })
  })

  it('picked 가 null 이면 카드가 없다', () => {
    expect(cardsFromLegacy(legacy({ picked: null }))).toEqual({})
  })
})

describe('legacyFromCards — presetId·정수 원 → 이름·만원', () => {
  it('유출은 음수, 유입은 양수 만원으로 돌려주고 회차·자동 배치를 옮긴다', () => {
    const out = legacyFromCards(cardsFromLegacy(legacy()), { '정산 지연': 0 })
    // 예전 이름 '커피머신 구매' 로 저장된 초안은 새 이름 '장비 구매' 로 돌아온다 (2026-09-27).
    expect(out.picked).toEqual([
      '직원 채용',
      '장비 구매',
      '배달앱 입점',
      '정산 지연',
      '내 카드',
    ])
    expect(out.amounts).toEqual({
      '직원 채용': -280,
      '장비 구매': -500,
      '배달앱 입점': 180,
      '정산 지연': 0,
      '내 카드': -100,
    })
    expect(out.plans).toEqual({ '직원 채용': { starts: [2, 5], len: 3 } })
    expect(out.autos).toEqual({
      '직원 채용': false,
      '장비 구매': true,
      '배달앱 입점': false,
      '정산 지연': false,
      '내 카드': false,
    })
  })

  it('비용 절감 카드는 양수로 표시한다 — 프로토타입 -20 표기가 아니라 나비효과 방향이다', () => {
    const out = legacyFromCards(
      cardsFromLegacy(legacy({ picked: ['임대료 재계약'], amounts: { '임대료 재계약': -20 } })),
    )
    expect(out.amounts['임대료 재계약']).toBe(20)
  })

  it('금액이 없는 카드는 이전 만원 값을 유지하고 새로 만들지 않는다', () => {
    const card: CardDraft = {
      cardId: 'hire-staff',
      source: { kind: 'PRESET', presetId: 'hire-staff' },
      effectType: 'RECURRING_EXPENSE',
      amountWon: null,
      paymentTerms: null,
      schedule: null,
      autoPlaced: false,
    }
    expect(legacyFromCards({ 'hire-staff': card }, { '직원 채용': -280 }).amounts).toEqual({
      '직원 채용': -280,
    })
    expect(legacyFromCards({ 'hire-staff': card }).amounts).toEqual({})
  })
})

describe('reconcileCards — 패치 한 곳에서 두 형태를 맞춘다', () => {
  const state = { ...legacy(), cards: {} as Record<string, CardDraft>, profileType: 'KEEP_RESERVE' }

  it('레거시 패치는 레거시 값을 그대로 두고 cards 만 파생한다', () => {
    const next = reconcileCards(state, { amounts: { ...state.amounts, '직원 채용': -1.5 } })
    expect(next.amounts['직원 채용']).toBe(-1.5)
    expect(next.cards['hire-staff']?.amountWon).toBe(15_000)
    expect(next.profileType).toBe('KEEP_RESERVE')
  })

  it('cards 패치는 레거시 필드를 파생한다', () => {
    const cards = cardsFromLegacy(
      legacy({ picked: ['광고비 집행'], amounts: { '광고비 집행': -100 } }),
    )
    const next = reconcileCards(state, { cards })
    expect(next.picked).toEqual(['광고비 집행'])
    expect(next.amounts['광고비 집행']).toBe(-100)
    expect(next.cards).toBe(cards)
  })

  it('카드와 무관한 패치는 아무것도 파생하지 않는다', () => {
    const next = reconcileCards(state, { profileType: 'MAX_REVENUE' })
    expect(next.cards).toBe(state.cards)
    expect(next.profileType).toBe('MAX_REVENUE')
  })
})
