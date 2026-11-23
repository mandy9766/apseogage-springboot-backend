/**
 * QA-004 통합 검증 ② — 비연속 실행 월과 나비효과 기간.
 *
 * 인수 기준 (Jira `S15P21A308-275` 3번):
 * "10월·1월 시작, 회차 2개월이면 반복비는 10·11·1·2월만 반영된다.
 *  FIRST_EXECUTION 1개월 뒤·3개월 나비효과는 11~1월 한 번이며 통째 이동 시 함께 이동한다."
 *
 * <h2>계약이 4개 월을 싣는다는 뜻이 아니다</h2>
 * `executionMonths` 는 **회차 시작 월**이고 기간은 `runDurationMonths` 가 진다 (`BR-047`).
 * 10·11·1·2월은 그 둘에서 파생되는 결과다. 그래서 이 파일은 계약 값과 **파생된 적용 월**을
 * 함께 대조한다 — 둘 중 하나만 보면 "10~1월 네 회차" 같은 오독을 잡지 못한다.
 *
 * 앱 화면에서 조립되는 같은 경로는 `src/app/prototype/card09Request.test.tsx` 가 본다.
 * 여기서는 그 위에 **인수 기준의 숫자**를 얹는다.
 */
import { describe, expect, it } from 'vitest'
import {
  MONTH_SLOTS,
  executionSchedule,
  executionStartIndexes,
} from '@/features/scenario-draft/executionSchedule'
import { impactEffects, impactRequest } from '@/features/card-effect/impactSummary'
import type { RippleCardInput } from '@/features/card-effect/effectForm'
import { isRippleConfirmed, rippleFingerprint } from '@/features/card-effect/effectForm'

/** 기본 예상 12개월. 화면의 `SIM_MONTHS` 와 같이 9월부터다. */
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

const OCT = 1
const JAN = 4

/** 시작 월 집합과 회차 길이에서 **실제로 돈이 나가는 달**을 편다. 계약 값이 아니라 파생값이다. */
const coveredMonths = (startIndexes: readonly number[], duration: number): string[] =>
  [
    ...new Set(
      startIndexes.flatMap((start) =>
        Array.from({ length: duration }, (_, i) => start + i).filter((m) => m < MONTH_SLOTS),
      ),
    ),
  ]
    .sort((a, b) => a - b)
    .map((i) => MONTHS[i]!)

const directCard = {
  confirmed: { effectType: 'RECURRING_EXPENSE', direction: 'INCREASE' } as const,
  manWon: 50,
  recurrence: 'MONTHLY',
}

describe('인수 ③ 10월·1월 시작 · 회차 2개월', () => {
  const schedule = { starts: [OCT, JAN], len: 2 }

  it('계약에는 시작 월 두 개와 회차 길이 2가 실린다 — 네 회차가 아니다', () => {
    const request = impactRequest({
      card: 'card:supply',
      ripple: null,
      runs: [[OCT, OCT + 1]],
      schedule,
      basisMonths: MONTHS,
      ...directCard,
    })

    expect(request.months).toEqual(['2026-10', '2027-01'])
    expect(request.runDurationMonths).toBe(2)
    expect(request.scheduleMode).toBe('USER_SELECTED')
    expect(request.scheduleState).toBe('READY')
  })

  it('반복비가 실제로 반영되는 달은 10·11·1·2월뿐이다 — 12월이 끼지 않는다', () => {
    const starts = executionStartIndexes(schedule, [[OCT, OCT + 1]])!
    const covered = coveredMonths(starts, 2)

    expect(covered).toEqual(['2026-10', '2026-11', '2027-01', '2027-02'])
    // 사용자가 고르지 않은 중간 월이 생기지 않는다 (QA-004 완료 기준).
    expect(covered).not.toContain('2026-12')
    expect(covered).not.toContain('2026-09')
  })

  it('직접 효과의 durationMonths 가 회차 길이를 진다 — 실행 월 개수와 섞이지 않는다', () => {
    const request = impactRequest({
      card: 'card:supply',
      ripple: null,
      runs: [[OCT, OCT + 1]],
      schedule,
      basisMonths: MONTHS,
      ...directCard,
    })

    expect(request.effects).toHaveLength(1)
    expect(request.effects[0]!.durationMonths).toBe(2)
    // 실행 월이 둘이라고 기간이 2가 된 것이 아니다 — 회차가 하나여도 길이는 2다.
    const single = impactRequest({
      card: 'card:supply',
      ripple: null,
      runs: [[OCT, OCT + 1]],
      schedule: { starts: [OCT], len: 2 },
      basisMonths: MONTHS,
      ...directCard,
    })
    expect(single.months).toEqual(['2026-10'])
    expect(single.effects[0]!.durationMonths).toBe(2)
  })

  it('회차가 겹치면 요청 월을 만들지 않는다 — 조용히 합치지 않는다', () => {
    // 10월 시작 2개월 회차 다음에 11월 시작을 더하면 11월이 두 번이다.
    const overlapping = impactRequest({
      card: 'card:supply',
      ripple: null,
      runs: [[OCT, OCT + 1]],
      schedule: { starts: [OCT, OCT + 1], len: 2 },
      basisMonths: MONTHS,
      ...directCard,
    })

    expect(overlapping.scheduleState).toBe('OVERLAPPING_RUNS')
    expect(overlapping.months).toEqual([])
  })
})

/**
 * 나비효과 기간은 **기준 실행 월부터의 상대 월**로 계약에 실린다
 * (`card-effect.md` §효과 필드 — `periodAnchor=FIRST_EXECUTION`, `startOffsetMonths`).
 *
 * 화면은 절대 월(`from`/`to`)로 고르고 `rippleFormInput` 이 `anchorMonth` 를 빼서 옮긴다.
 */
describe('인수 ③ FIRST_EXECUTION 1개월 뒤 · 3개월 나비효과', () => {
  /**
   * 10월 시작 카드에 11월~1월(절대 index 2~4) 지출 나비효과를 확정한 상태.
   *
   * @param mark 확정 시점에 찍힌 지문. 기본값은 지금 상태에서 방금 확정한 것이다.
   *             카드를 옮긴 뒤를 흉내 내려면 **확정 당시의 기준 월**로 찍은 지문을 넘긴다.
   */
  const rippleAt = (
    anchorMonth: number,
    from: number,
    to: number,
    mark: string = rippleFingerprint(anchorMonth, 10, from, to),
  ): RippleCardInput => ({
    on: true,
    anchorMonth,
    up: { has: false, pct: null, from: null, to: null, confirmed: false },
    down: {
      has: true,
      pct: 10,
      from,
      to,
      /* 화면(`simulation.tsx` `ripInputOf`)과 같이 **지문에서 확정을 계산한다.**
         하드코딩하면 배치 이동이 확정을 푸는 경로를 지나치게 된다. */
      confirmed: isRippleConfirmed(mark, anchorMonth, 10, from, to),
      confirmedAt: mark,
    },
  } as unknown as RippleCardInput)

  const butterflyOf = (card: RippleCardInput) =>
    impactEffects('card:supply', card, null).find((e) => e.effectRole === 'BUTTERFLY')

  it('11~1월 한 번은 offset 1 · 기간 3으로 나간다', () => {
    const effect = butterflyOf(rippleAt(OCT, OCT + 1, OCT + 3))

    expect(effect).toBeTruthy()
    expect(effect!.startOffsetMonths).toBe(1)
    expect(effect!.durationMonths).toBe(3)
    // 회차마다 반복하는 값이 아니다 — 카드의 가장 이른 시작 월부터 한 번이다.
    expect(effect!.recurrence).toBe('NONE')
    expect(effect!.effectType).toBe('EXPENSE_RATE_CHANGE')
    expect(effect!.rateBasis).toBe('BASELINE_OPERATING_EXPENSE')
  })

  it('적용 달은 11·12·1월이다 — 10월과 2월에는 걸리지 않는다', () => {
    const effect = butterflyOf(rippleAt(OCT, OCT + 1, OCT + 3))!
    const applied = Array.from(
      { length: effect.durationMonths! },
      (_, i) => MONTHS[OCT + effect.startOffsetMonths! + i]!,
    )

    expect(applied).toEqual(['2026-11', '2026-12', '2027-01'])
  })

  /**
   * 카드를 통째로 한 달 뒤로 옮기면 실행 월도 나비효과도 한 달씩 움직여야 한다.
   *
   * <p>여기서 **화면이 나비효과 구간을 함께 옮겨 준 경우**를 검증한다. 화면이 절대 월을
   * 그대로 두면 `anchorMonth` 만 움직여 offset 이 1에서 0으로 줄어드는데, 그 경우는
   * 아래 `통째 이동` 회귀 테스트가 따로 본다.
   */
  it('실행 월은 회차 전체가 함께 움직이고 간격이 보존된다', () => {
    const moved = executionStartIndexes({ starts: [OCT, JAN], len: 2 }, [[OCT + 1, OCT + 2]])

    expect(moved).toEqual([OCT + 1, JAN + 1])
    expect(
      executionSchedule({ startIndexes: moved, runDurationMonths: 2, basisMonths: MONTHS })
        .executionMonths,
    ).toEqual(['2026-11', '2027-02'])
  })

  it('나비효과 구간이 카드와 함께 움직이면 offset·기간이 그대로다', () => {
    const before = butterflyOf(rippleAt(OCT, OCT + 1, OCT + 3))!
    // 카드가 11월 시작으로 옮겨가고 구간도 12~2월로 함께 움직인 경우.
    const after = butterflyOf(rippleAt(OCT + 1, OCT + 2, OCT + 4))!

    expect(after.startOffsetMonths).toBe(before.startOffsetMonths)
    expect(after.durationMonths).toBe(before.durationMonths)
    expect(after.startOffsetMonths).toBe(1)
  })

  /**
   * `S15P21A308-462` 로 고친 동작. 예전에는 구간을 고정한 채 카드만 옮기면 확정이 살아남아
   * `startOffsetMonths` 가 1 → 0 으로 조용히 바뀐 채 계약에 실렸다.
   *
   * <p>이제 지문이 기준 실행 월까지 담으므로 확정이 풀리고 **효과가 아예 나가지 않는다.**
   * 사장님이 바뀐 기간을 다시 확인해야 실린다 (선택안 B).
   */
  it('구간을 고정한 채 카드만 옮기면 효과를 싣지 않는다 — 바뀐 상대 월을 확정으로 보내지 않는다', () => {
    // 10월 시작일 때 11~1월로 확정했다. 그 뒤 카드가 11월 시작으로 옮겨졌다.
    const confirmedAtOctober = rippleFingerprint(OCT, 10, OCT + 1, OCT + 3)
    const moved = rippleAt(OCT + 1, OCT + 1, OCT + 3, confirmedAtOctober)

    expect(butterflyOf(moved)).toBeUndefined()
  })

  it('옮긴 자리에서 다시 확인하면 그 자리의 상대 월로 실린다', () => {
    // 사장님이 11월 시작 카드에서 11~1월 구간을 다시 확인했다.
    const reconfirmed = butterflyOf(rippleAt(OCT + 1, OCT + 1, OCT + 3))!

    expect(reconfirmed.startOffsetMonths).toBe(0)
    expect(reconfirmed.durationMonths).toBe(3)
  })

  it('되돌리기로 카드가 제자리에 오면 확정이 되살아난다 (완료 기준 6)', () => {
    const confirmedAtOctober = rippleFingerprint(OCT, 10, OCT + 1, OCT + 3)

    // 옮긴 동안에는 빠진다.
    expect(butterflyOf(rippleAt(OCT + 1, OCT + 1, OCT + 3, confirmedAtOctober))).toBeUndefined()
    // 되돌린 뒤에는 원래 상대 월로 그대로 실린다 — 몇 번 오갔는지는 영향이 없다.
    const restored = butterflyOf(rippleAt(OCT, OCT + 1, OCT + 3, confirmedAtOctober))!
    expect(restored.startOffsetMonths).toBe(1)
    expect(restored.durationMonths).toBe(3)
  })

  /**
   * 확정 지문(`confirmedAt`)은 확정 시점의 **기준 실행 월과 해결된 구간**을 함께 담는다.
   * 두 갈래 모두에서 배치 이동이 확정을 푼다 — 완료 기준 7(각각 검증).
   */
  it('프리셋 구간: 배치를 따라 구간이 움직여 확정이 풀린다', () => {
    const mark = rippleFingerprint(OCT, 10, OCT + 1, OCT + 3)

    // 배치가 움직여 구간이 12~2월로 다시 해결됐다 — 기준 월과 구간이 모두 달라진다.
    expect(isRippleConfirmed(mark, OCT + 1, 10, OCT + 2, OCT + 4)).toBe(false)
    // 그대로면 확정이 유지된다.
    expect(isRippleConfirmed(mark, OCT, 10, OCT + 1, OCT + 3)).toBe(true)
  })

  it('직접 지정 구간: 구간이 그대로여도 기준 월이 달라져 확정이 풀린다 (QA004-B)', () => {
    const mark = rippleFingerprint(OCT, 10, OCT + 1, OCT + 3)

    // 카드는 한 달 뒤로 갔고 고정한 구간은 그대로다. 예전에는 여기서 확정이 살아남았다.
    expect(isRippleConfirmed(mark, OCT + 1, 10, OCT + 1, OCT + 3)).toBe(false)
  })

  it('확정 지문이 구간과 어긋나면 효과를 싣지 않는다 — 옛 확정을 새 구간에 재사용하지 않는다', () => {
    // 다른 구간에서 찍은 지문이다.
    const stale = rippleAt(OCT, OCT + 1, OCT + 3, rippleFingerprint(OCT, 10, OCT, OCT + 2))

    expect(butterflyOf(stale)).toBeUndefined()
  })
})
