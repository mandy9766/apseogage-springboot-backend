/**
 * 금액 표시·단위 환산 유틸.
 *
 * 모든 금액은 원 단위 정수다 (FR-NORM-003).
 * 프론트는 표시와 **단위 환산**만 담당하고 금액 연산을 하지 않는다 — 계산의
 * Single Source of Truth 는 Backend Simulation Engine 이다 (NFR-001, CLAUDE.md 7).
 * 환산은 사용자가 만원으로 입력하고 API 는 정수 원을 받기 때문에 필요한 표기 변환이며,
 * 공헌이익·잔액·나비효과 같은 계산이 아니다
 * (docs/api-spec/prototype-v6.md §7, docs/specs/2026-09-08-card-library-fe012.md §핵심 설계 2).
 */

/** UI 는 만원, 저장·전송은 정수 원. */
export const WON_PER_MAN = 10_000

/** 원 단위 정수를 한국 통화 표기로. 소수점을 만들지 않는다. */
export function formatWon(amount: number): string {
  if (!Number.isInteger(amount)) {
    throw new Error(`금액은 원 단위 정수여야 합니다: ${amount}`)
  }
  return `${new Intl.NumberFormat('ko-KR').format(amount)}원`
}

/** 부호를 명시해야 하는 증감 표시용. */
export function formatWonDelta(amount: number): string {
  if (!Number.isInteger(amount)) {
    throw new Error(`금액은 원 단위 정수여야 합니다: ${amount}`)
  }
  const sign = amount > 0 ? '+' : ''
  return `${sign}${new Intl.NumberFormat('ko-KR').format(amount)}원`
}

/** 정수 원을 만원 수치로. 2800000 → 280, 15000 → 1.5. */
export function wonToManWon(won: number): number {
  if (!Number.isInteger(won)) {
    throw new Error(`금액은 원 단위 정수여야 합니다: ${won}`)
  }
  return won / WON_PER_MAN
}

/** 정수 원을 만원 표기로. 2800000 → '280만원', 20000000 → '2,000만원'. */
export function formatManWon(won: number): string {
  const manWon = wonToManWon(won)
  return `${new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 4 }).format(manWon)}만원`
}

/**
 * 만원 입력의 판정 결과.
 *
 * `EMPTY` 는 미완성이며 `0` 이 아니다. `0` 은 프리셋이 허용할 때만 유효한 값이다.
 * `INVALID` 는 저장하지 않고 오류를 입력 옆에 표시한다 — 숫자만 추출해 다른 금액으로
 * 바꾸지 않는다.
 */
export type ManWonInput =
  { status: 'EMPTY' } | { status: 'INVALID'; reason: string } | { status: 'OK'; won: number }

/** 0 이상, 천단위 구분 허용, 소수 만원 허용. 부호는 받지 않는다 — 방향은 효과가 정한다. */
const MAN_WON_PATTERN = /^(?:\d{1,3}(?:,\d{3})*|\d+)(?:\.\d+)?$/

/** 만원 단위 입력 문자열을 정수 원으로. 유효하지 않으면 금액을 바꾸지 않는다. */
export function parseManWonInput(text: string): ManWonInput {
  const trimmed = text.trim()
  if (trimmed === '') return { status: 'EMPTY' }
  if (!MAN_WON_PATTERN.test(trimmed)) {
    return {
      status: 'INVALID',
      reason: '금액은 0 이상 숫자로 입력해주세요. 나가는 돈인지 들어오는 돈인지는 카드가 정해요.',
    }
  }
  const [whole = '', fraction = ''] = trimmed.replace(/,/g, '').split('.')
  if (fraction.length > 4) {
    return { status: 'INVALID', reason: '만원 단위 소수점은 4자리까지 입력할 수 있어요.' }
  }
  const won = Number(whole) * WON_PER_MAN + Number(fraction.padEnd(4, '0'))
  if (!Number.isSafeInteger(won)) {
    return { status: 'INVALID', reason: '입력할 수 있는 금액 범위를 넘었어요.' }
  }
  return { status: 'OK', won }
}
