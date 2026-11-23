/**
 * QA-004 통합 검증 ① — 카드 금액 입력·복원과 나비효과 분모.
 *
 * <h2>왜 단위 테스트와 따로 두는가</h2>
 * `amountEdit`·`rippleBasis`·`impactSummary` 각각은 이미 단위 테스트가 있다. 이 파일은 그 모듈을
 * **화면이 이어 붙이는 순서대로** 통과시켜, 한 모듈이 맞아도 이어 붙이면 틀리는 경우를 잡는다.
 * 인수 기준은 Jira `S15P21A308-275` 의 1·2번 항목이며 정본은
 * `docs/PROTOTYPE_FINAL_ALIGNMENT.md` §2 · §5(카드·계산 공통 인수 기준 1·2·6)이다.
 *
 * <p>검증하지 않는 것: 실제 브라우저 렌더링, CARD-02/03 서버 응답. 여기서는 화면이 계약에 실을
 * 값까지만 본다. 서버 왕복은 `docs/verification/2026-09-18-qa004-sprint3-integration.md` 에
 * 미검증으로 남긴다.
 */
import { describe, expect, it } from 'vitest'
import {
  IDLE_AMOUNT_EDIT,
  beginAmountEdit,
  cancelAmountEdit,
  changeAmountText,
  commitAmountEdit,
  type AmountEditState,
} from '@/features/card-library/amountEdit'
import {
  basisAmount,
  readRippleBasis,
  resolveRipple,
  type Baseline,
} from '@/features/card-effect/rippleBasis'
import { impactEffects } from '@/features/card-effect/impactSummary'
import type { RippleCardInput } from '@/features/card-effect/effectForm'

const MAN = 10_000

/** 광고비 카드의 금액 칸. 0 을 허용하는 프리셋이다 (`DirectInputSchema`). */
const KRW_SCHEMA = { valueUnit: 'KRW', min: 0, max: 5_000 * MAN } as const

/**
 * 카드 목록의 초안. 화면이 `cardId → 확정된 원 단위 금액` 으로 들고 있는 것과 같다.
 * `null` 은 미입력(INCOMPLETE)이며 `0` 과 다르다.
 */
type Draft = Record<string, number | null>

/** 편집 한 번을 화면 순서대로 돌린다 — 열고, 치고, 확정한다. */
function editOnce(
  draft: Draft,
  cardId: string,
  text: string,
): { draft: Draft; state: AmountEditState } {
  const opened = beginAmountEdit(cardId, draft[cardId] ?? null)
  const typed = changeAmountText(opened, text)
  const { state, commit } = commitAmountEdit(typed, KRW_SCHEMA)
  const next = { ...draft }
  if (commit.kind === 'SAVED') next[commit.cardId] = commit.won
  if (commit.kind === 'CLEARED') next[commit.cardId] = null
  return { draft: next, state }
}

describe('인수 ① 카드 금액은 만원 입력을 원 단위 정수로 저장·복원한다', () => {
  it('280만원 → 2800000원, 1.5만원 → 15000원으로 저장한다', () => {
    let draft: Draft = { 'card:ad': null, 'card:hire': null }

    draft = editOnce(draft, 'card:ad', '280').draft
    expect(draft['card:ad']).toBe(2_800_000)

    draft = editOnce(draft, 'card:hire', '1.5').draft
    // 숫자 문자만 남겨 `15만원` 으로 읽으면 150000 이 된다. 그 해석을 금지한다.
    expect(draft['card:hire']).toBe(15_000)
    expect(draft['card:hire']).not.toBe(150_000)
  })

  it('저장한 값을 다시 열면 만원 표기로 복원한다 — 왕복이 값을 바꾸지 않는다', () => {
    expect(beginAmountEdit('card:ad', 2_800_000).text).toBe('280')
    expect(beginAmountEdit('card:hire', 15_000).text).toBe('1.5')
    // 미입력은 빈 칸이다. 예시 금액을 채워 넣지 않는다.
    expect(beginAmountEdit('card:new', null).text).toBe('')
  })

  it('빈 값은 null 로 비우고 0 은 저장한다 — 둘을 같게 다루지 않는다', () => {
    let draft: Draft = { 'card:ad': 2_800_000 }

    draft = editOnce(draft, 'card:ad', '0').draft
    expect(draft['card:ad']).toBe(0)

    draft = editOnce(draft, 'card:ad', '').draft
    expect(draft['card:ad']).toBeNull()
  })

  it('잘못된 음수·문자열은 저장하지 않고 오류와 함께 열려 있다', () => {
    const draft: Draft = { 'card:ad': 2_800_000 }

    for (const bad of ['-280', '이백팔십', '280만원', '1..5']) {
      const result = editOnce(draft, 'card:ad', bad)
      // 초안이 그대로다 — 잘못된 값으로 자동 저장하지 않는다.
      expect(result.draft['card:ad']).toBe(2_800_000)
      expect(result.state.cardId).toBe('card:ad')
      expect(result.state.error).toBeTruthy()
    }
  })

  it('취소 직후 blur 는 다시 저장하지 않는다', () => {
    const opened = beginAmountEdit('card:ad', 2_800_000)
    const typed = changeAmountText(opened, '999')
    const cancelled = cancelAmountEdit()
    expect(cancelled).toEqual(IDLE_AMOUNT_EDIT)

    // 취소 후 브라우저가 보내는 blur. 여기서 확정되면 999만원이 저장된다.
    const { commit } = commitAmountEdit(cancelled, KRW_SCHEMA)
    expect(commit.kind).toBe('IGNORED')
    // 입력 중이던 텍스트는 마지막 저장값과 분리돼 있다.
    expect(typed.text).toBe('999')
  })

  it('확정 직후 blur 도 같은 값을 두 번 저장하지 않는다', () => {
    const { state } = editOnce({ 'card:ad': null }, 'card:ad', '280')
    const again = commitAmountEdit(state, KRW_SCHEMA)
    expect(again.commit.kind).toBe('IGNORED')
  })

  it('한 카드의 금액 변경이 다른 cardId 와 초안 값에 전파되지 않는다', () => {
    let draft: Draft = { 'card:ad': 2_800_000, 'card:hire': 15_000, 'card:rent': null }
    const before = { ...draft }

    draft = editOnce(draft, 'card:ad', '350').draft

    expect(draft['card:ad']).toBe(3_500_000)
    expect(draft['card:hire']).toBe(before['card:hire'])
    expect(draft['card:rent']).toBe(before['card:rent'])
  })
})

/** 매출 1,000만 · 대상 운영비 600만. `PROTOTYPE_FINAL_ALIGNMENT.md` §4 의 예시 값이다. */
function baseline(): Baseline {
  const monthly = Array.from({ length: 12 }, (_, i) => ({
    month: `2026-${String(((9 + i - 1) % 12) + 1).padStart(2, '0')}`,
    revenue: 1_000 * MAN,
    // 총비용이다. 이것을 분모로 쓰면 900만 × 10% = 90만이 되어 인수 기준을 깬다.
    cost: 900 * MAN,
    dataStatus: { revenue: 'AVAILABLE', cost: 'AVAILABLE', cash: 'AVAILABLE' },
  }))
  return {
    twinVersion: 18,
    monthly,
    baselineOperatingExpenseMonthly: monthly.map((m) => ({
      month: m.month,
      amount: 600 * MAN,
      dataStatus: 'AVAILABLE',
      componentIds: [],
      excludedComponentIds: [],
    })),
    costComponents: [{ componentId: 'cmp_material', amount: 200 * MAN }],
  } as Baseline
}

describe('인수 ② 비용 나비효과의 분모는 기본 예상 운영비다 (BR-034)', () => {
  it('매출 1,000만·운영비 600만에서 비용 +10% 는 60만원이다', () => {
    const basis = readRippleBasis(baseline())
    const resolved = resolveRipple(basis, 0, 'BASELINE_OPERATING_EXPENSE', 10)

    expect(resolved.basisWon).toBe(600 * MAN)
    expect(resolved.amountWon).toBe(60 * MAN)
    // 매출을 분모로 썼다면 100만, 총비용을 썼다면 90만이다. 둘 다 아니다.
    expect(resolved.amountWon).not.toBe(100 * MAN)
    expect(resolved.amountWon).not.toBe(90 * MAN)
  })

  it('매출 효과는 매출을 분모로 쓴다 — 두 분모가 섞이지 않는다', () => {
    const basis = readRippleBasis(baseline())
    expect(resolveRipple(basis, 0, 'BASELINE_REVENUE', 10).amountWon).toBe(100 * MAN)
    expect(basisAmount(basis, 0, 'BASELINE_OPERATING_EXPENSE')).toBe(600 * MAN)
  })

  it('직접 광고비를 카드에 넣어도 분모가 커지지 않는다', () => {
    const basis = readRippleBasis(baseline())
    const before = resolveRipple(basis, 0, 'BASELINE_OPERATING_EXPENSE', 10).amountWon

    // 사장님이 같은 카드에 280만원 직접 광고비를 확정했다.
    const effects = impactEffects(
      'card:ad',
      { on: true, up: { has: false }, down: { has: false } } as unknown as RippleCardInput,
      {
        confirmed: { effectType: 'RECURRING_EXPENSE', direction: 'INCREASE' },
        manWon: 280,
        recurrence: 'MONTHLY',
        durationMonths: 1,
      },
    )
    expect(effects).toHaveLength(1)
    expect(effects[0]!.value).toBe(2_800_000)

    // 분모는 기본 예상에서만 읽는다. 카드 지출은 들어가지 않는다.
    const after = resolveRipple(basis, 0, 'BASELINE_OPERATING_EXPENSE', 10).amountWon
    expect(after).toBe(before)
    expect(after).toBe(60 * MAN)
  })

  it('상세 비용 항목을 고르면 그 항목만 분모다 — 운영비 전체와 중복되지 않는다', () => {
    const basis = readRippleBasis(baseline())
    const item = resolveRipple(basis, 0, 'BASELINE_OPERATING_EXPENSE', 10, 'cmp_material')

    expect(item.basisWon).toBe(200 * MAN)
    expect(item.amountWon).toBe(20 * MAN)
    // 항목을 고른 뒤에도 전체 운영비 분모가 함께 적용되면 60만 + 20만이 된다.
    expect(item.amountWon).not.toBe(60 * MAN + 20 * MAN)
  })

  it('분모를 확인하지 못하면 0 이 아니라 null 이다 — "영향 없음" 으로 읽히지 않는다', () => {
    const missing = baseline()
    missing.baselineOperatingExpenseMonthly![0]!.dataStatus = 'INCOMPLETE'

    const resolved = resolveRipple(readRippleBasis(missing), 0, 'BASELINE_OPERATING_EXPENSE', 10)
    expect(resolved.basisWon).toBeNull()
    expect(resolved.amountWon).toBeNull()
  })

  it('복리로 누적하지 않는다 — 12개월 모두 같은 분모의 한 번 곱이다', () => {
    const basis = readRippleBasis(baseline())
    const twelve = Array.from(
      { length: 12 },
      (_, i) => resolveRipple(basis, i, 'BASELINE_OPERATING_EXPENSE', 10).amountWon,
    )
    expect(new Set(twelve)).toEqual(new Set([60 * MAN]))
  })
})
