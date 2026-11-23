/**
 * 인라인 금액 편집 — 확정·취소·검증의 순수 상태 기계.
 *
 * `SimPick` 이 `amtOn`/`amtVal`/`amountError`/`cancelledAmount` 로 갖고 있던 동작을 옮겼다.
 * 유지한 것: Enter/유효한 blur 확정, Escape 복원, **취소·확정 직후 blur 가 다시 저장하지 않음**,
 * 오류를 입력 옆에 표시. 고친 것: 만원 문자열 → 정수 원, 빈 값은 `null`(미완성) 이며 `0` 이 아님,
 * 부호를 받지 않음 (방향은 카드가 정한다). 숫자만 뽑아내서 금액을 바꾸지 않는다.
 * 규칙: docs/api-spec/prototype-v6.md §7, FE-012 완료 기준 1~3.
 */
import type { DirectInputSchema } from '@/entities/scenario-card'
import { formatManWon, parseManWonInput, wonToManWon } from '@/shared/lib/money'

export interface AmountEditState {
  /** 편집 중인 카드. `null` 이면 닫혀 있다. */
  cardId: string | null
  /** 사용자가 입력 중인 만원 문자열. 저장된 값이 아니다. */
  text: string
  error: string | null
  /** 취소·확정 직후 blur 가 다시 저장하지 않게 막는다 (완료 기준 2). */
  settled: boolean
}

export const IDLE_AMOUNT_EDIT: AmountEditState = {
  cardId: null,
  text: '',
  error: null,
  settled: true,
}

/** 편집을 연다. 현재 값이 없으면 빈 칸이다 — 예시 금액을 채워 넣지 않는다. */
export const beginAmountEdit = (cardId: string, currentWon: number | null): AmountEditState => ({
  cardId,
  text: currentWon === null ? '' : String(wonToManWon(currentWon)),
  error: null,
  settled: false,
})

export const changeAmountText = (state: AmountEditState, text: string): AmountEditState =>
  state.cardId === null ? state : { ...state, text, error: null }

/** Escape/취소. 이전 값을 복원하는 것은 호출자가 아무것도 저장하지 않는 것으로 충분하다. */
export const cancelAmountEdit = (): AmountEditState => IDLE_AMOUNT_EDIT

export type AmountCommit =
  /** 정수 원 절댓값을 저장한다. */
  | { kind: 'SAVED'; cardId: string; won: number }
  /** 빈 값 — `null` 로 보존한다. `0` 이 아니다. */
  | { kind: 'CLEARED'; cardId: string }
  /** 저장하지 않고 편집을 유지한다. 오류는 `state.error` 에 있다. */
  | { kind: 'REJECTED'; reason: string }
  /** 취소·확정 직후의 blur 등. 아무것도 하지 않는다. */
  | { kind: 'IGNORED' }

type AmountSchema = Pick<DirectInputSchema, 'valueUnit' | 'min' | 'max'>

/** Enter 또는 blur. 유효하면 닫히고, 아니면 오류와 함께 열려 있다. */
export function commitAmountEdit(
  state: AmountEditState,
  schema: AmountSchema,
): { state: AmountEditState; commit: AmountCommit } {
  if (state.settled || state.cardId === null) return { state, commit: { kind: 'IGNORED' } }
  const reject = (reason: string) => ({
    state: { ...state, error: reason },
    commit: { kind: 'REJECTED', reason } as const,
  })
  if (schema.valueUnit !== 'KRW') return reject('이 카드는 금액을 입력하지 않아요.')

  const parsed = parseManWonInput(state.text)
  if (parsed.status === 'EMPTY') {
    return { state: IDLE_AMOUNT_EDIT, commit: { kind: 'CLEARED', cardId: state.cardId } }
  }
  if (parsed.status === 'INVALID') return reject(parsed.reason)
  if (parsed.won < schema.min || parsed.won > schema.max) {
    return reject(
      `${formatManWon(schema.min)} 이상 ${formatManWon(schema.max)} 이하로 입력해주세요.`,
    )
  }
  return {
    state: IDLE_AMOUNT_EDIT,
    commit: { kind: 'SAVED', cardId: state.cardId, won: parsed.won },
  }
}
