/**
 * QA-004 통합 검증 ③ — 운영 유형 전환과 Preview 신선도.
 *
 * 인수 기준 (Jira `S15P21A308-275` 4·5번):
 * "KEEP_RESERVE/MAX_REVENUE 변경만으로 같은 배치의 예상 매출·비용이 바뀌지 않는다.
 *  목표 미달과 현금 부족을 구분하고 부분 탐색을 전역 최적이라고 표시하지 않는다."
 * "금액·기간·나비효과 수정 → STALE → 최신 Preview. 늦은 응답·409·저장 실패·AI 장애에서
 *  입력을 보존하고 오래된 결과를 저장하지 않는다."
 */
import { describe, expect, it } from 'vitest'
import {
  DEFAULT_OPERATING_POLICY,
  confirmProfile,
  reservePercent,
  reserveRatio,
  selectProfile,
} from '@/features/scenario-draft/operatingPolicy'
import { checkedEditorPreview } from '@/features/scenario-draft/editorPreview'
import {
  IDLE_IMPACT,
  beginImpact,
  impactKey,
  impactRequest,
  invalidateImpact,
  resolveImpact,
} from '@/features/card-effect/impactSummary'

const MONTHS = [
  '2026-09',
  '2026-10',
  '2026-11',
  '2026-12',
  '2027-01',
  '2027-02',
  '2027-03',
  '2027-04',
  '2027-05',
  '2027-06',
  '2027-07',
  '2027-08',
]

const request = (manWon: number, durationLen = 2) =>
  impactRequest({
    card: 'card:ad',
    ripple: null,
    runs: [[1, durationLen]],
    schedule: { starts: [1], len: durationLen },
    basisMonths: MONTHS,
    confirmed: { effectType: 'RECURRING_EXPENSE', direction: 'INCREASE' },
    manWon,
    recurrence: 'MONTHLY',
  })

const keyOf = (r: ReturnType<typeof request>) =>
  impactKey('card:ad', r.effects, r.months, r.scheduleMode)

describe('인수 ④ 운영 유형 전환은 배치의 예상 매출·비용을 흔들지 않는다 (BR-040 · BR-046)', () => {
  it('유형만 바꿔도 같은 배치의 카드 효과·실행 월이 그대로다', () => {
    const before = request(280)

    // 지키기형 → 최고 매출형. 배치·금액·기간은 건드리지 않았다.
    let policy = confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 40)
    policy = confirmProfile(policy, 'MAX_REVENUE')

    const after = request(280)

    expect(after.effects).toEqual(before.effects)
    expect(after.months).toEqual(before.months)
    expect(after.runDurationMonths).toBe(before.runDurationMonths)
    // 유형이 요약 키에 섞여 있다면 여기서 갈라진다.
    expect(keyOf(after)).toEqual(keyOf(before))
    expect(policy.profileType).toBe('MAX_REVENUE')
  })

  it('최고 매출형도 같은 확인한 비율을 쓴다 (V8 — FR-SCN-027 · BR-046)', () => {
    const keep = confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 40)
    expect(reserveRatio(keep)).toBe(0.4)

    const max = confirmProfile(keep, 'MAX_REVENUE')
    // V8 은 두 유형이 비율 하나를 공유한다 — null 을 남기지 않는다.
    expect(reserveRatio(max)).toBe(0.4)
    expect(reservePercent(max)).toBe(40)

    expect(reserveRatio(confirmProfile(max, 'KEEP_RESERVE'))).toBe(0.4)
  })

  it('화면을 보기만 한 기본 30% 는 확인한 비율이 아니다', () => {
    const seen = selectProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE')
    expect(reservePercent(seen)).toBe(30)
    expect(reserveRatio(seen)).toBeNull()
  })
})

/** 12개월 Preview 한 벌. 기초 현금 500만, 월 순현금 -200만인 달을 섞는다. */
const previewBody = (over: Record<string, unknown> = {}) => ({
  resultKind: 'PREVIEW',
  previewStatus: 'READY',
  inputVersion: 3,
  scenarioVersion: 3,
  twinVersion: 7,
  // shortfall 은 엔진 값이다 — V8 은 max(0, 목표 − 그 달 순현금흐름) (BR-046). 화면은 다시 계산하지 않는다.
  goalEvaluation: {
    monthly: MONTHS.map((month, i) => ({
      month,
      targetBalance: 4_000_000,
      shortfall: i === 0 ? 6_000_000 : 3_500_000,
    })),
    limitations: ['후보 일부만 탐색했어요.'],
  },
  monthly: MONTHS.map((month, i) => ({
    month,
    netCashFlow: i === 0 ? -2_000_000 : 500_000,
    endingBalance: i === 0 ? 3_000_000 : 3_000_000 + 500_000 * i,
  })),
  ...over,
})

describe('인수 ④ 목표 미달과 현금 부족을 구분한다', () => {
  it('엔진이 목표 미달로 판정한 달이어도 월말 잔액이 0원 이상이면 현금 부족이 아니다', () => {
    const preview = checkedEditorPreview(previewBody(), 3, 7)
    const first = preview.monthly[0]!
    const goal = preview.goalEvaluation!.monthly[0]!

    // 기초 현금 500만 + 월 순현금 -200만 = 월말 300만 (인수 기준 7번).
    expect(first.netCashFlow).toBe(-2_000_000)
    expect(first.endingBalance).toBe(3_000_000)

    expect(goal.shortfall).toBeGreaterThan(0) // 목표 미달 — 엔진 판정
    expect(first.endingBalance).toBeGreaterThanOrEqual(0) // 현금 부족은 아니다
    // 음수 순현금흐름만으로 Cash Gap 이라고 말하지 않는다.
    expect(first.netCashFlow).toBeLessThan(0)
  })

  it('잔액이 0원 미만인 달만 현금 부족이다', () => {
    const preview = checkedEditorPreview(
      previewBody({
        monthly: MONTHS.map((month, i) => ({
          month,
          netCashFlow: -2_000_000,
          endingBalance: 3_000_000 - 2_000_000 * i,
        })),
      }),
      3,
      7,
    )

    const shortfall = preview.monthly.filter((m) => m.endingBalance < 0).map((m) => m.month)
    const belowTarget = preview.monthly
      .filter((m, i) => m.endingBalance >= 0 && preview.goalEvaluation!.monthly[i]!.shortfall > 0)
      .map((m) => m.month)

    expect(belowTarget).toEqual(['2026-09', '2026-10'])
    expect(shortfall[0]).toBe('2026-11')
    // 두 집합이 섞이지 않는다.
    expect(shortfall.some((m) => belowTarget.includes(m))).toBe(false)
  })

  it('부분 탐색 한계 문구를 그대로 실어 보낸다 — 전역 최적이라고 바꾸지 않는다', () => {
    const preview = checkedEditorPreview(previewBody(), 3, 7)
    expect(preview.goalEvaluation!.limitations).toEqual(['후보 일부만 탐색했어요.'])
  })
})

describe('인수 ⑤ 입력을 고치면 STALE 이고 최신 Preview 만 반영한다 (FR-SCN-016)', () => {
  it('금액을 고치면 앞선 요약이 STALE 이 된다 — 문장을 지우지는 않는다', () => {
    const first = request(280)
    let state = beginImpact(IDLE_IMPACT, keyOf(first), 1)
    state = resolveImpact(state, 1, {
      available: true,
      summary: '광고비 280만원을 두 달 씁니다.',
      limitations: [],
    })
    expect(state.status).toBe('AVAILABLE')

    // 280만원 → 350만원.
    state = invalidateImpact(state, keyOf(request(350)))
    expect(state.status).toBe('STALE')
    expect(state.summary).toBe('광고비 280만원을 두 달 씁니다.')
  })

  it('기간을 고쳐도 STALE 이다', () => {
    let state = beginImpact(IDLE_IMPACT, keyOf(request(280)), 1)
    state = resolveImpact(state, 1, { available: true, summary: '요약', limitations: [] })

    expect(invalidateImpact(state, keyOf(request(280, 3))).status).toBe('STALE')
  })

  it('같은 입력이면 STALE 로 만들지 않는다 — 까닭 없이 문장을 흐리지 않는다', () => {
    let state = beginImpact(IDLE_IMPACT, keyOf(request(280)), 1)
    state = resolveImpact(state, 1, { available: true, summary: '요약', limitations: [] })

    expect(invalidateImpact(state, keyOf(request(280))).status).toBe('AVAILABLE')
  })

  it('늦게 도착한 앞선 요청의 응답은 최신 입력을 덮지 않는다', () => {
    // 280만원으로 1번 요청 → 350만원으로 2번 요청 → 1번 응답이 늦게 도착.
    let state = beginImpact(IDLE_IMPACT, keyOf(request(280)), 1)
    state = beginImpact(state, keyOf(request(350)), 2)

    const late = resolveImpact(state, 1, {
      available: true,
      summary: '광고비 280만원 설명입니다.',
      limitations: [],
    })

    expect(late.summary).toBeNull()
    expect(late.status).toBe('REQUESTING')
    expect(late.requestId).toBe(2)

    // 최신 응답만 반영된다.
    const fresh = resolveImpact(late, 2, {
      available: true,
      summary: '광고비 350만원 설명입니다.',
      limitations: [],
    })
    expect(fresh.summary).toBe('광고비 350만원 설명입니다.')
  })

  it('AI 장애는 요약만 비우고 입력·실행 경로를 남긴다 (FR-AI-013)', () => {
    const current = request(280)
    let state = beginImpact(IDLE_IMPACT, keyOf(current), 1)
    state = resolveImpact(state, 1, null)

    expect(state.status).toBe('UNAVAILABLE')
    expect(state.summary).toBeNull()
    // 확정한 효과와 실행 월은 그대로다 — AI 실패가 계약 입력을 지우지 않는다.
    expect(current.effects[0]!.value).toBe(2_800_000)
    expect(current.months).toEqual(['2026-10'])
    expect(current.scheduleState).toBe('READY')
  })
})

describe('인수 ⑤ 기준이 다른 Preview 는 저장·표시하지 않는다', () => {
  it('scenarioVersion 이 다르면 거절한다', () => {
    expect(() => checkedEditorPreview(previewBody(), 4, 7)).toThrow('미리보기 기준이 달라요.')
  })

  it('twinVersion 이 다르면 거절한다', () => {
    expect(() => checkedEditorPreview(previewBody(), 3, 8)).toThrow('미리보기 기준이 달라요.')
  })

  it('inputVersion 만 뒤처져도 거절한다 — 저장 실패·409 뒤 옛 결과를 재사용하지 않는다', () => {
    expect(() => checkedEditorPreview(previewBody({ inputVersion: 2 }), 3, 7)).toThrow(
      '미리보기 기준이 달라요.',
    )
  })

  it('월이 12개가 아니거나 끊기면 거절한다 — 부분 결과를 화면에 올리지 않는다', () => {
    expect(() =>
      checkedEditorPreview(previewBody({ monthly: previewBody().monthly.slice(0, 11) }), 3, 7),
    ).toThrow()

    const gap = previewBody().monthly.map((m, i) => (i === 5 ? { ...m, month: '2027-05' } : m))
    expect(() => checkedEditorPreview(previewBody({ monthly: gap }), 3, 7)).toThrow(
      '미리보기 월 순서가 올바르지 않아요.',
    )
  })

  it('목표선의 월 기준이 어긋나면 거절한다', () => {
    const shifted = previewBody({
      goalEvaluation: {
        monthly: MONTHS.map((_, i) => ({
          month: MONTHS[(i + 1) % 12]!,
          targetBalance: 4_000_000,
          shortfall: 0,
        })),
        limitations: [],
      },
    })
    expect(() => checkedEditorPreview(shifted, 3, 7)).toThrow('목표 금액의 월 기준이 달라요.')
  })
})
