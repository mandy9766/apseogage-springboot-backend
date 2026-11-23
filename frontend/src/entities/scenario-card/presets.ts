/**
 * 카드 프리셋 데이터 — 프로토타입 26장 + 카페·요식업 20장(2026-09-10 초안).
 *
 * 프로토타입 26장의 원본은 frontend/src/pages/ui/simulation.tsx 의 `PICK_CATS` 와 `RIPPLE` 이다.
 * 제목·아이콘·효과 문구는 원본 그대로다. 금액은 부호를 떼어 정수 원 절댓값으로 두고 방향은
 * `effectType` 이 정한다. 주기는 원본이 전부 `월` 이었으나, 같은 카드의 나비효과가 "한 번에
 * 나가요"·"원금 회수"·"첫 달만"·"1년에 평균 2회" 라고 말하는 카드는 그 설명을 따라
 * `ONE_TIME_*` 로 두었다. 같은 폴더의 v7 호환 목 `prototype-data.ts` 의 `LF_DATA.cardLibrary`
 * (이전 세대 16장)도 `월` 접두어 없는 금액을 일시금으로 쓴다. 어긋난 카드에는 `contractNote` 를 남겼다.
 *
 * 카페·요식업 20장은 검토용 초안이다. 외부 충격·가정 카드는 두지 않는다 (2026-09-10 결정 —
 * 외부 변화는 프로토타입 공통 4장만). 비용 절감은 수입이 아니라 `RECURRING_EXPENSE` + `DECREASE` 다 —
 * 숫자는 양수, 증감은 `direction` 이 정한다는 계약 규칙 그대로다.
 */
import type {
  CardCategory,
  CardCategoryCode,
  CardPreset,
  EffectDirection,
  EffectSchema,
  EffectType,
  Industry,
  ScheduleSchema,
  ValueUnit,
} from './model'

export const CARD_CATEGORIES: readonly CardCategory[] = [
  { code: 'STAFF', label: '인력', icon: 'people' },
  { code: 'FACILITY', label: '매장 · 설비', icon: 'store' },
  { code: 'MARKETING', label: '판매 · 마케팅', icon: 'megaphone' },
  { code: 'FINANCE', label: '자금 · 고정비', icon: 'money' },
  { code: 'OPERATION', label: '공급 · 운영', icon: 'box' },
  { code: 'EXTERNAL', label: '외부 변화', icon: 'bolt' },
]

/** CARD-01 예시와 같은 회차 범위. 비연속 시작 월은 SimWhen 이 이미 지원한다. */
const SCHEDULE: ScheduleSchema = {
  modes: ['USER_SELECTED', 'AUTO_PLACED'],
  nonContiguousAllowed: true,
  runDurationMonths: { min: 1, max: 12 },
}

/** 모든 프리셋이 받을 수 있는 나비효과 입력 Schema (CARD-01 예시와 같다). */
const BUTTERFLY: readonly EffectSchema[] = [
  {
    effectRole: 'BUTTERFLY',
    effectType: 'REVENUE_RATE_CHANGE',
    required: false,
    valueModes: ['DIRECT'],
    valueUnit: 'RATE',
    rateBasis: 'BASELINE_REVENUE',
  },
  {
    effectRole: 'BUTTERFLY',
    effectType: 'EXPENSE_RATE_CHANGE',
    required: false,
    valueModes: ['DIRECT'],
    valueUnit: 'RATE',
    rateBasis: 'BASELINE_OPERATING_EXPENSE',
  },
]

const MAX_KRW = 1_000_000_000_000

interface PresetSeed {
  id: string
  title: string
  icon: string
  category: CardCategoryCode
  effectType: EffectType
  /** 기본 INCREASE. 비용 절감은 RECURRING_EXPENSE + DECREASE 다. */
  direction?: EffectDirection
  /** KRW 는 정수 원 절댓값, DAY 는 일수. 없으면 금액을 요구하지 않는 카드다. */
  example: number | null
  effect: string
  unit?: ValueUnit
  industries?: readonly Industry[]
  related?: readonly string[]
  conflict?: readonly string[]
  note?: string
}

const preset = (s: PresetSeed): CardPreset => {
  const unit = s.unit ?? 'KRW'
  const required = s.example !== null
  return {
    presetId: s.id,
    title: s.title,
    icon: s.icon,
    category: s.category,
    kind: s.category === 'EXTERNAL' ? 'SHOCK' : 'DECISION',
    industries: s.industries ?? 'ALL',
    directInputSchema: {
      effectType: s.effectType,
      direction: s.direction ?? 'INCREASE',
      valueUnit: unit,
      amountBasis: 'PER_EXECUTION',
      required,
      min: 0,
      max: unit === 'KRW' ? MAX_KRW : 365,
      defaultValue: null,
      exampleValue: s.example,
    },
    effectSchemas: [
      {
        effectRole: 'DIRECT',
        effectType: s.effectType,
        required,
        valueModes: ['DIRECT'],
        valueUnit: unit,
        rateBasis: null,
      },
      ...BUTTERFLY,
    ],
    scheduleSchema: SCHEDULE,
    exampleEffectLabel: s.effect,
    relatedPresetIds: s.related ?? [],
    conflictPresetIds: s.conflict ?? [],
    contractNote: s.note ?? null,
  }
}

const ONE_TIME_NOTE =
  '프로토타입 카드는 월 로 표시하지만 같은 카드의 나비효과는 한 번에 나가는 돈으로 설명한다. 주기는 나비효과를 따랐다.'
const REDUCTION_NOTE =
  '프로토타입 카드는 -금액 으로 표시하지만 같은 카드의 나비효과는 기존 비용이 줄어드는 것으로 설명한다. RECURRING_EXPENSE + DECREASE 로 둔다.'
const INCOME_NOTE =
  'RECURRING_INCOME 은 card-effect.md 의 "등" 에 해당하는 프리셋 Schema 유형이다. 매출 비율(REVENUE_RATE_CHANGE)로 바꿀지 CARD-01 승인 때 확정한다.'

const PROTOTYPE: readonly CardPreset[] = [
  /* ── 인력 ─────────────────────────────────────────────── */
  preset({
    id: 'hire-staff',
    title: '직원 채용',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 2_800_000,
    effect: '매출 +8%',
    related: ['run-ads', 'launch-new-menu'],
    note: '원본 나비효과의 대안 "직원 1명 줄이기" 는 프리셋에 없어 conflict 에서 뺐다.',
  }),
  preset({
    id: 'hire-part-timer',
    title: '알바 채용',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 1_200_000,
    effect: '매출 +3%',
    related: ['run-ads'],
    conflict: ['hire-staff'],
  }),
  preset({
    id: 'raise-pay',
    title: '급여 인상 · 보너스',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 600_000,
    effect: '이직 위험 감소',
    related: ['hire-staff'],
  }),
  preset({
    id: 'change-work-hours',
    title: '근무시간 변경',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 400_000,
    effect: '피크타임 대응',
    related: ['hire-part-timer'],
  }),
  preset({
    id: 'use-outsourcing',
    title: '외주 활용',
    icon: 'people',
    category: 'STAFF',
    effectType: 'ONE_TIME_EXPENSE',
    example: 300_000,
    effect: '고정비 없음',
    conflict: ['hire-staff'],
    note: '"일이 있는 달에만" — 비연속 시작 월 여러 개를 고르는 일회 비용으로 둔다.',
  }),

  /* ── 매장 · 설비 ───────────────────────────────────────── */
  preset({
    id: 'buy-coffee-machine',
    title: '장비 구매',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 5_000_000,
    effect: '회전율 +12%',
    related: ['hire-staff'],
    conflict: ['rent-equipment'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'rent-equipment',
    title: '장비 렌탈',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'RECURRING_EXPENSE',
    example: 350_000,
    effect: '초기비용 없음',
    conflict: ['buy-coffee-machine'],
  }),
  preset({
    id: 'interior-renovation',
    title: '인테리어 공사',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 8_000_000,
    effect: '객단가 +6%',
    related: ['launch-new-menu'],
    conflict: ['expand-store'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'expand-store',
    title: '매장 확장 · 이전',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 20_000_000,
    effect: '좌석 +40%',
    related: ['hire-staff'],
    conflict: ['interior-renovation'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'maintenance',
    title: '리모델링 · 유지보수',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'RECURRING_EXPENSE',
    example: 3_000_000,
    effect: '고장 위험 감소',
  }),

  /* ── 판매 · 마케팅 ─────────────────────────────────────── */
  preset({
    id: 'run-ads',
    title: '광고비 집행',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 1_000_000,
    effect: '신규 고객 +15%',
    related: ['hire-staff', 'join-delivery-app'],
  }),
  preset({
    id: 'join-delivery-app',
    title: '배달앱 입점',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_INCOME',
    example: 1_800_000,
    effect: '매출 +18% · 수수료 12%',
    related: ['run-ads'],
    note: INCOME_NOTE,
  }),
  preset({
    id: 'launch-new-menu',
    title: '신메뉴 출시',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 800_000,
    effect: '매출 +7%',
    related: ['run-ads', 'raise-price'],
  }),
  preset({
    id: 'raise-price',
    title: '가격 인상',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_INCOME',
    example: 760_000,
    effect: '매출 +5%',
    related: ['launch-new-menu'],
    note: INCOME_NOTE,
  }),
  preset({
    id: 'membership-coupon',
    title: '멤버십 · 쿠폰',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 200_000,
    effect: '재방문 +9%',
    related: ['launch-new-menu'],
    conflict: ['raise-price'],
  }),

  /* ── 자금 · 고정비 ─────────────────────────────────────── */
  preset({
    id: 'repay-loan',
    title: '대출 상환',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'ONE_TIME_EXPENSE',
    example: 3_000_000,
    effect: '이자 부담 감소',
    conflict: ['take-loan'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'take-loan',
    title: '추가 대출',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'ONE_TIME_INCOME',
    example: 10_000_000,
    effect: '월 -45만원 상환',
    related: ['buy-coffee-machine'],
    conflict: ['repay-loan'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'renegotiate-rent',
    title: '임대료 재계약',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'RECURRING_EXPENSE',
    direction: 'DECREASE',
    example: 200_000,
    effect: '2년 고정',
    conflict: ['expand-store'],
    note: REDUCTION_NOTE,
  }),
  preset({
    id: 'tidy-insurance-tax',
    title: '보험 · 세금 정리',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'RECURRING_EXPENSE',
    direction: 'DECREASE',
    example: 120_000,
    effect: '연말 부담 감소',
    note: REDUCTION_NOTE,
  }),

  /* ── 공급 · 운영 ───────────────────────────────────────── */
  preset({
    id: 'change-supplier',
    title: '원재료 거래처 변경',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'ONE_TIME_EXPENSE',
    example: 450_000,
    effect: '원가 -8%',
    related: ['bulk-purchase'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'bulk-purchase',
    title: '대량 선구매',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'ONE_TIME_EXPENSE',
    example: 4_000_000,
    effect: '원가 -12%',
    related: ['change-supplier', 'improve-inventory'],
    note: ONE_TIME_NOTE,
  }),
  preset({
    id: 'improve-inventory',
    title: '재고 관리 개선',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'ONE_TIME_EXPENSE',
    example: 500_000,
    effect: '폐기 -30%',
    related: ['bulk-purchase'],
    note: ONE_TIME_NOTE,
  }),

  /* ── 외부 변화 ─────────────────────────────────────────── */
  preset({
    id: 'material-price-rise',
    title: '원재료비 상승',
    icon: 'megaphone',
    category: 'EXTERNAL',
    effectType: 'RECURRING_EXPENSE',
    example: 700_000,
    effect: '통제 불가',
    related: ['raise-price', 'change-supplier'],
  }),
  preset({
    id: 'settlement-delay',
    title: '정산 지연',
    icon: 'box',
    category: 'EXTERNAL',
    effectType: 'SETTLEMENT_DELAY',
    unit: 'DAY',
    example: 3,
    effect: '입금이 3일 늦어져요',
    note: 'SETTLEMENT_DELAY 는 card-effect.md 의 "등" 에 해당하는 프리셋 Schema 유형이다. 단위는 일수(DAY)다.',
  }),
  preset({
    id: 'revenue-drop',
    title: '매출 급감',
    icon: 'megaphone',
    category: 'EXTERNAL',
    effectType: 'RECURRING_EXPENSE',
    example: 2_300_000,
    effect: '비수기 · 경기',
  }),
  preset({
    id: 'sudden-expense',
    title: '돌발 지출',
    icon: 'bolt',
    category: 'EXTERNAL',
    effectType: 'ONE_TIME_EXPENSE',
    example: 1_000_000,
    effect: '수리 · 사고',
    related: ['maintenance'],
    note: '"한 번 · 1년에 평균 2회" — 비연속 시작 월 여러 개를 고르는 일회 비용으로 둔다.',
  }),
]

const FOOD: readonly Industry[] = ['CAFE', 'RESTAURANT', 'BAKERY', 'BAR']

/** 카페·요식업 초안 20장 (외부 변화를 뺀 5개 카테고리에 4장씩). 검토 후 조정한다. */
const CAFE_FOOD: readonly CardPreset[] = [
  /* ── 인력 ─────────────────────────────────────────────── */
  preset({
    id: 'barista-training',
    title: '바리스타 교육',
    icon: 'people',
    category: 'STAFF',
    effectType: 'ONE_TIME_EXPENSE',
    example: 300_000,
    effect: '음료 품질 · 이탈 감소',
    industries: ['CAFE', 'BAKERY'],
    related: ['hire-staff'],
  }),
  preset({
    id: 'hire-kitchen-staff',
    title: '주방 인력 채용',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 2_600_000,
    effect: '조리 속도 +',
    industries: ['RESTAURANT', 'BAR'],
    conflict: ['ready-made-ingredients'],
  }),
  preset({
    id: 'peak-shift-staff',
    title: '피크타임 단기 인력',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 500_000,
    effect: '대기 시간 감소',
    industries: FOOD,
    related: ['change-work-hours'],
  }),
  preset({
    id: 'staff-welfare',
    title: '직원 식사 · 복지',
    icon: 'people',
    category: 'STAFF',
    effectType: 'RECURRING_EXPENSE',
    example: 250_000,
    effect: '이직 위험 감소',
    industries: ['RESTAURANT', 'CAFE'],
    related: ['raise-pay'],
  }),

  /* ── 매장 · 설비 ───────────────────────────────────────── */
  preset({
    id: 'install-kiosk',
    title: '키오스크 도입',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 3_500_000,
    effect: '주문 대기 감소',
    industries: ['CAFE', 'RESTAURANT'],
    conflict: ['hire-part-timer'],
  }),
  preset({
    id: 'replace-oven',
    title: '오븐 교체',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 6_000_000,
    effect: '생산량 +20%',
    industries: ['BAKERY'],
    related: ['seasonal-menu'],
  }),
  preset({
    id: 'add-terrace-seats',
    title: '테라스 좌석 설치',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'ONE_TIME_EXPENSE',
    example: 4_000_000,
    effect: '좌석 +25%',
    industries: ['CAFE', 'BAR'],
    conflict: ['expand-store'],
  }),
  preset({
    id: 'rent-ice-machine',
    title: '제빙기 렌탈',
    icon: 'store',
    category: 'FACILITY',
    effectType: 'RECURRING_EXPENSE',
    example: 120_000,
    effect: '여름 매출 대응',
    industries: ['CAFE', 'BAR'],
  }),

  /* ── 판매 · 마케팅 ─────────────────────────────────────── */
  preset({
    id: 'seasonal-menu',
    title: '시즌 한정 메뉴',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 400_000,
    effect: '객단가 +5%',
    industries: ['CAFE', 'BAKERY'],
    related: ['launch-new-menu'],
  }),
  preset({
    id: 'delivery-promotion',
    title: '배달앱 프로모션',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 600_000,
    effect: '배달 주문 +12%',
    industries: ['RESTAURANT'],
    related: ['join-delivery-app'],
  }),
  preset({
    id: 'sns-ads',
    title: 'SNS 광고',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 300_000,
    effect: '신규 고객 +8%',
    industries: FOOD,
    related: ['run-ads'],
  }),
  preset({
    id: 'happy-hour',
    title: '해피아워 할인',
    icon: 'megaphone',
    category: 'MARKETING',
    effectType: 'RECURRING_EXPENSE',
    example: 200_000,
    effect: '비수기 방문 +10%',
    industries: ['BAR', 'CAFE'],
    conflict: ['raise-price'],
  }),

  /* ── 자금 · 고정비 ─────────────────────────────────────── */
  preset({
    id: 'renegotiate-card-fee',
    title: '카드 수수료 재협상',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'RECURRING_EXPENSE',
    direction: 'DECREASE',
    example: 150_000,
    effect: '수수료 -0.3%p',
    industries: FOOD,
  }),
  preset({
    id: 'policy-loan',
    title: '소상공인 정책자금 대출',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'ONE_TIME_INCOME',
    example: 20_000_000,
    effect: '월 -85만원 상환',
    industries: FOOD,
    conflict: ['take-loan'],
  }),
  preset({
    id: 'change-utility-plan',
    title: '전기 · 가스 요금제 변경',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'RECURRING_EXPENSE',
    direction: 'DECREASE',
    example: 80_000,
    effect: '고정비 절감',
    industries: FOOD,
  }),
  preset({
    id: 'buy-liability-insurance',
    title: '화재 · 배상 보험 가입',
    icon: 'money',
    category: 'FINANCE',
    effectType: 'RECURRING_EXPENSE',
    example: 60_000,
    effect: '사고 손실 방지',
    industries: FOOD,
    related: ['tidy-insurance-tax'],
  }),

  /* ── 공급 · 운영 ───────────────────────────────────────── */
  preset({
    id: 'change-bean-supplier',
    title: '원두 거래처 변경',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'ONE_TIME_EXPENSE',
    example: 300_000,
    effect: '원가 -6%',
    industries: ['CAFE'],
    related: ['change-supplier'],
  }),
  preset({
    id: 'ready-made-ingredients',
    title: '반조리 식자재 전환',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'RECURRING_EXPENSE',
    example: 350_000,
    effect: '조리 시간 -20%',
    industries: ['RESTAURANT'],
    conflict: ['hire-kitchen-staff'],
  }),
  preset({
    id: 'bulk-packaging',
    title: '포장재 대량 구매',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'ONE_TIME_EXPENSE',
    example: 800_000,
    effect: '포장 단가 -15%',
    industries: ['CAFE', 'BAKERY', 'RESTAURANT'],
    related: ['bulk-purchase'],
  }),
  preset({
    id: 'reduce-waste',
    title: '폐기 관리 · 수량 예측',
    icon: 'box',
    category: 'OPERATION',
    effectType: 'RECURRING_EXPENSE',
    example: 100_000,
    effect: '폐기 -25%',
    industries: ['BAKERY', 'CAFE'],
    related: ['improve-inventory'],
  }),
]

export const CARD_PRESETS: readonly CardPreset[] = [...PROTOTYPE, ...CAFE_FOOD]

const byId = new Map(CARD_PRESETS.map((p) => [p.presetId, p]))

/** 이름이 아니라 `presetId` 로 찾는다. 없으면 `undefined` 다. */
export const findCardPreset = (presetId: string): CardPreset | undefined => byId.get(presetId)

export interface PresetFilter {
  /** `null` 은 전체(CARD-01 의 `ALL`)다. */
  category: CardCategoryCode | null
  /** 매장 업종. `null` 이면 업종 정보가 없는 것이고 공통 카드만 보인다 (FR-SCN-025). */
  industry: Industry | null
}

const forIndustry = (p: CardPreset, industry: Industry | null): boolean =>
  p.industries === 'ALL' || (industry !== null && p.industries.includes(industry))

/** 카테고리·업종으로 거른 프리셋. 원본 배열을 노출하지 않는다. */
export const listCardPresets = ({ category, industry }: PresetFilter): CardPreset[] =>
  CARD_PRESETS.filter(
    (p) => (category === null || p.category === category) && forIndustry(p, industry),
  )
