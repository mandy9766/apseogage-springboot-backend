import { describe, expect, it } from 'vitest'
import type { RippleCardInput, RippleSideInput } from '../effectForm'
import type { CardImpactResult } from '../impactApi'
import {
  IDLE_IMPACT,
  beginImpact,
  impactEffects,
  impactKey,
  sameImpactKey,
  impactRequest,
  invalidateImpact,
  resolveImpact,
} from '../impactSummary'

const side = (o: Partial<RippleSideInput> = {}): RippleSideInput => ({
  pct: 10,
  from: 2,
  to: 7,
  has: true,
  // 기본 픽스처는 **사장님이 확정한** 쪽이다. 프리셋 기본값은 confirmed: false 로 따로 쓴다.
  confirmed: true,
  ...o,
})

const card = (o: Partial<RippleCardInput> = {}): RippleCardInput => ({
  on: true,
  up: side(),
  down: side({ pct: 4 }),
  ...o,
})

const direct = {
  confirmed: { effectType: 'ONE_TIME_EXPENSE', direction: 'INCREASE' },
  /** 화면은 부호 있는 만원으로 들고 있다 — 직원 채용은 -280 이다. */
  manWon: -280,
  recurrence: 'NONE',
  durationMonths: 2,
}

describe('직접 효과는 확정 기록이 있을 때만 (BR-035 · FR-AI-004)', () => {
  it('확정 기록이 있으면 원 단위 양수로 싣는다', () => {
    const effects = impactEffects('직원 채용', card(), direct)
    expect(effects).toHaveLength(3)
    expect(effects[0]).toMatchObject({
      effectRole: 'DIRECT', effectType: 'ONE_TIME_EXPENSE', direction: 'INCREASE',
      value: 2_800_000, valueUnit: 'KRW', startOffsetMonths: 0, durationMonths: 2,
    })
  })

  it('확정 기록이 없으면 금액이 있어도 싣지 않는다 — 예시값은 확정이 아니다', () => {
    const effects = impactEffects('직원 채용', card(), { ...direct, confirmed: null })
    expect(effects.every((e) => e.effectRole === 'BUTTERFLY')).toBe(true)
  })

  it('부호는 direction 이 지고 숫자는 양수다', () => {
    expect(impactEffects('직원 채용', card(), { ...direct, manWon: 280 })[0]!.value).toBe(2_800_000)
    expect(impactEffects('직원 채용', card(), { ...direct, manWon: -280 })[0]!.value).toBe(2_800_000)
  })

  it('금액이 없으면 직접 효과를 만들지 않는다', () => {
    const effects = impactEffects('직원 채용', card(), { ...direct, manWon: null })
    expect(effects.every((e) => e.effectRole === 'BUTTERFLY')).toBe(true)
  })

  it('확정한 것이 하나도 없으면 빈 목록이다 — 호출자가 부르지 않는다', () => {
    expect(impactEffects('직원 채용', card({ on: false }), { ...direct, confirmed: null })).toEqual([])
  })
})

describe('요청 조립 — executionMonths 는 회차 시작 월이다 (prototype-v6 §81)', () => {
  const basis = Array.from({ length: 12 }, (_, i) => `2026-${String(i + 1).padStart(2, '0')}`)
  const request = (over = {}) => impactRequest({
    card: '직원 채용', ripple: card(), runs: [[9, 11]], basisMonths: basis,
    confirmed: direct.confirmed, manWon: direct.manWon, recurrence: 'NONE', ...over,
  })

  it('10~12월 한 회차는 시작 월 하나로 나간다 — 세 회차가 아니다', () => {
    expect(request().months).toEqual(['2026-10'])
  })

  it('회차가 여럿이면 시작 월도 여럿이다', () => {
    expect(request({ runs: [[0, 2], [6, 8]] }).months).toEqual(['2026-01', '2026-07'])
  })

  it('실행 기간은 직접 효과의 durationMonths 가 진다', () => {
    expect(request().effects[0]).toMatchObject({ effectRole: 'DIRECT', durationMonths: 3 })
  })

  it('기본 예상 월을 모르면 빈 배열이다 — 월을 지어내지 않는다', () => {
    expect(request({ basisMonths: [] }).months).toEqual([])
    expect(request({ basisMonths: basis.slice(0, 6) }).months).toEqual([])
  })

  /* FE-013 — 일정 모드도 같은 파생기에서 나온다. 화면이 따로 계산하면 둘이 갈라진다 (BR-047). */
  it('직접 고른 카드는 USER_SELECTED 로 나간다', () => {
    expect(request().scheduleMode).toBe('USER_SELECTED')
  })

  it('맡긴 카드는 AUTO_PLACED 로 나간다 — 호출자가 여기서 차단 판단을 한다', () => {
    expect(request({ autoPlaced: true }).scheduleMode).toBe('AUTO_PLACED')
  })

  /* 배치가 없어도 고른 회차 자체가 1년에 들어가는지는 확인한다 — 복원된 초안·조립 경계. */
  it('배치가 없어도 12월부터 3개월짜리 회차는 막는다', () => {
    const over = request({ runs: [], schedule: { starts: [11], len: 3 } })
    expect(over.months).toEqual([])
    expect(over.scheduleState).toBe('OUT_OF_RANGE')
  })

  it('배치가 없고 회차가 딱 들어가면 막지 않는다', () => {
    const fits = request({ runs: [], schedule: { starts: [9], len: 3 } })
    expect(fits.months).toEqual(['2026-10'])
    expect(fits.scheduleState).toBe('READY')
  })

  it('회차 길이를 실행 월 개수와 따로 돌려준다 (FR-SCN-030)', () => {
    const one = request({ runs: [[0, 2], [6, 8]] })
    expect(one.months).toHaveLength(2)
    expect(one.runDurationMonths).toBe(3)
  })

  /* FE-013 재검토 — 회차 집합과 길이의 정본은 SimWhen 이다 (BR-047). */
  it('배치가 첫 회차만 그려도 고른 회차가 전부 나간다', () => {
    const many = request({ runs: [[1, 1]], schedule: { starts: [1, 3, 5], len: 1 } })
    expect(many.months).toEqual(['2026-02', '2026-04', '2026-06'])
    expect(many.scheduleState).toBe('READY')
  })

  it('세 회차 중 하나가 1년을 넘치면 두 개만 보내지 않는다 — 통째로 막는다', () => {
    const over = request({ runs: [[2, 4]], schedule: { starts: [0, 6, 9], len: 3 } })
    expect(over.months).toEqual([])
    expect(over.scheduleState).toBe('OUT_OF_RANGE')
  })

  it('시작 월을 하나도 고르지 않았으면 배치 위치를 실행 월로 보내지 않는다', () => {
    const none = request({ runs: [[2, 2]], schedule: { starts: [], len: 1 } })
    expect(none.months).toEqual([])
    // 회차를 옮길 수 없어 막힌 것이 아니다 — 아직 고르지 않은 것이다.
    expect(none.scheduleState).toBe('NO_START_MONTHS')
  })

  it('회차에 12칸 밖의 값이 섞이면 나머지만 보내지 않는다', () => {
    const broken = request({ runs: [[1, 1]], schedule: { starts: [1, 12], len: 1 } })
    expect(broken.months).toEqual([])
    expect(broken.scheduleState).toBe('OUT_OF_RANGE')
  })

  it('배치 run 이 비어도 고른 기간이 1개월로 줄지 않는다', () => {
    const empty = request({ runs: [], schedule: { starts: [1], len: 3 } })
    expect(empty.runDurationMonths).toBe(3)
    expect(empty.effects[0]).toMatchObject({ effectRole: 'DIRECT', durationMonths: 3 })
  })
})

const answer = (over: Partial<CardImpactResult> = {}): CardImpactResult => ({
  available: true,
  summary: '선택한 실행 월부터 6개월간 매출이 늘어나는 계획입니다.',
  limitations: ['직접 입력 효과 설명이며 금융 예측 결과가 아닙니다.'],
  ...over,
})

const key = impactKey('직원 채용', impactEffects('직원 채용', card()), ['2026-10'])

describe('상태 전이', () => {
  it('요청이 끝나면 문장과 한계를 담는다', () => {
    const done = resolveImpact(beginImpact(IDLE_IMPACT, key, 1), 1, answer())
    expect(done.status).toBe('AVAILABLE')
    expect(done.summary).toContain('6개월')
    expect(done.limitations).toHaveLength(1)
  })

  it('호출 실패도 서버 UNAVAILABLE 도 같게 다룬다 — 계약에 갈래가 하나다', () => {
    const begun = beginImpact(IDLE_IMPACT, key, 1)
    expect(resolveImpact(begun, 1, null).status).toBe('UNAVAILABLE')
    expect(resolveImpact(begun, 1, answer({ available: false })).status).toBe('UNAVAILABLE')
  })

  it('입력과 어긋나 문장을 버린 응답은 UNAVAILABLE 이다', () => {
    const begun = beginImpact(IDLE_IMPACT, key, 1)
    expect(resolveImpact(begun, 1, answer({ summary: null })).status).toBe('UNAVAILABLE')
  })

  it('다른 requestId 의 응답은 버린다', () => {
    const begun = beginImpact(IDLE_IMPACT, key, 2)
    expect(resolveImpact(begun, 1, answer())).toBe(begun)
  })

  it('요청 중이 아니면 반영하지 않는다', () => {
    const done = resolveImpact(beginImpact(IDLE_IMPACT, key, 1), 1, answer())
    expect(resolveImpact(done, 1, answer({ summary: '다른 문장' }))).toBe(done)
  })
})

describe('입력이 바뀌면 STALE 이다 (FR-SCN-016)', () => {
  it('문장을 지우지 않고 남긴다', () => {
    const done = resolveImpact(beginImpact(IDLE_IMPACT, key, 1), 1, answer())
    const stale = invalidateImpact(done, impactKey('직원 채용', [], ['2026-10']))
    expect(stale.status).toBe('STALE')
    expect(stale.summary).toBe(done.summary)
  })

  it('실행 월만 달라져도 STALE 이다', () => {
    const done = resolveImpact(beginImpact(IDLE_IMPACT, key, 1), 1, answer())
    const moved = impactKey('직원 채용', impactEffects('직원 채용', card()), ['2026-11'])
    expect(invalidateImpact(done, moved).status).toBe('STALE')
  })

  it('같은 입력이면 그대로 둔다', () => {
    const done = resolveImpact(beginImpact(IDLE_IMPACT, key, 1), 1, answer())
    const same = impactKey('직원 채용', impactEffects('직원 채용', card()), ['2026-10'])
    expect(invalidateImpact(done, same)).toBe(done)
  })

  it('한 번도 요청하지 않았으면 STALE 로 만들지 않는다', () => {
    expect(invalidateImpact(IDLE_IMPACT, key)).toBe(IDLE_IMPACT)
  })
})

describe('프리셋 기본값은 확정 입력이 아니다 (BR-035 · FR-AI-004)', () => {
  it('확정 지문이 없는 쪽은 싣지 않는다 — ripConfig 가 자동으로 채운 값이다', () => {
    const preset = card({ up: side({ confirmed: false }), down: side({ confirmed: false }) })
    expect(impactEffects('알바 채용', preset)).toEqual([])
  })

  it('카드가 켜져 있어도 확정이 아니면 싣지 않는다 — on:true 는 자동이다', () => {
    const preset = card({ on: true, up: side({ confirmed: false }), down: side({ confirmed: false }) })
    expect(impactEffects('알바 채용', preset)).toEqual([])
  })

  it('사장님이 만진 쪽만 싣는다 — 합산 여부와 무관하다', () => {
    const mixed = card({ down: side({ confirmed: false }) })
    expect(impactEffects('알바 채용', mixed).map((e) => e.effectType)).toEqual(['REVENUE_RATE_CHANGE'])
  })

  it('확정된 나비효과가 없으면 직접 효과만 남는다', () => {
    const preset = card({ up: side({ confirmed: false }), down: side({ confirmed: false }) })
    const effects = impactEffects('알바 채용', preset, direct)
    expect(effects.map((e) => e.effectRole)).toEqual(['DIRECT'])
  })
})

describe('금액은 원 단위 정수다 (FR-NORM-003)', () => {
  const won = (manWon: number) => impactEffects('직원 채용', card(), { ...direct, manWon })[0]!.value

  it.each([
    [0.0001, 1],
    [0.0003, 3],
    [1.2345, 12_345],
    [-1.2345, 12_345],
    [280, 2_800_000],
  ])('%s만원 → %s원', (manWon, expected) => {
    expect(won(manWon)).toBe(expected)
  })

  it('부동소수 오차를 남기지 않는다 — 0.0003 × 10000 은 2.9999… 다', () => {
    expect(Number.isInteger(won(0.0003))).toBe(true)
    expect(Number.isInteger(won(1.2345))).toBe(true)
  })
})

describe('일정 모드는 요청 컨텍스트의 일부다', () => {
  const effects = impactEffects('직원 채용', card())

  it('모드만 달라도 다른 키다', () => {
    const picked = impactKey('직원 채용', effects, ['2026-10'], 'USER_SELECTED')
    const auto = impactKey('직원 채용', effects, ['2026-10'], 'AUTO_PLACED')
    expect(sameImpactKey(picked, auto)).toBe(false)
  })

  it('모드까지 같아야 같은 키다', () => {
    const a = impactKey('직원 채용', effects, ['2026-10'], 'AUTO_PLACED')
    const b = impactKey('직원 채용', effects, ['2026-10'], 'AUTO_PLACED')
    expect(sameImpactKey(a, b)).toBe(true)
  })

  it('모드가 바뀌면 완료된 요약이 STALE 이 된다', () => {
    const picked = impactKey('직원 채용', effects, ['2026-10'], 'USER_SELECTED')
    const done = resolveImpact(beginImpact(IDLE_IMPACT, picked, 1), 1, answer())
    const auto = impactKey('직원 채용', effects, ['2026-10'], 'AUTO_PLACED')
    expect(invalidateImpact(done, auto).status).toBe('STALE')
  })
})
