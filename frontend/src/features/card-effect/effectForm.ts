import {
	confirmRecommendationDraft,
	suggestionUnit,
	type ConfirmedRecommendationDraft,
	type EffectSuggestion,
	type RecommendationFormInput,
} from '@/features/card-library'
import type { RateBasis } from './rippleBasis'

/**
 * 나비효과 모달의 **입력 검증**. 445 가 만든 `confirmRecommendationDraft` 위에 얹는다.
 *
 * <h2>왜 새로 쓰지 않는가</h2>
 * 이 검증 규칙은 서버 검증기와 짝이다. 화면마다 따로 쓰면 한쪽만 느슨해지고, 느슨한 쪽으로
 * 들어온 값이 저장 단계에서 거절된다. `CardRecommendationPanel` 이 쓰는 검증기를 그대로 쓴다.
 *
 * <p>승격이 아니라 **두 번째 사용처**다. `features/card-library` 는 이미 `features` 레이어이고
 * 공개 API 로 검증기를 내보낸다. 이 모듈은 나비효과 모달의 입력 모양을 그 검증기의
 * `RecommendationFormInput` 으로 옮기기만 한다 (CLAUDE.md §8).
 *
 * <h2>미입력과 0 은 다른 상태다</h2>
 * `pct` 의 `null` 은 **아직 입력하지 않았다**는 뜻이고 `0` 은 **0 으로 확정했다**는 뜻이다
 * (FR-SCN-014). 켠 카드에 미입력 효과가 있으면 실행을 막고, 확정된 `0` 은 적용할 효과가
 * 없을 뿐이므로 막지 않는다.
 */

export type RippleSide = 'up' | 'down'

/**
 * 한 쪽 효과의 사용자 입력.
 *
 * @property pct  비율(%). `null` 은 미입력이며 `0` 과 구분한다
 * @property from 효과가 시작하는 달 index. 모르면 `null`
 * @property to   효과가 끝나는 달 index. 모르면 `null`
 * @property has  이 쪽에 효과가 정의돼 있는가. 없으면 입력할 것이 없어 막지 않는다
 * @property confirmed 사용자가 이 값·구간을 직접 확정했는가. 프리셋 기본값은 `false` 다
 */
export interface RippleSideInput {
	pct: number | null
	from: number | null
	to: number | null
	has: boolean
	confirmed?: boolean
}

/**
 * 확정 지문. 사용자가 확정한 **그때의 값과 적용 구간**을 담는다.
 *
 * <p>`ripConfig` 가 `on: true` 와 프리셋 비율을 자동으로 채우기 때문에 "값이 있다" 가
 * "사장님이 정했다" 를 뜻하지 않는다. 확정 시점의 지문을 저장해 두고 지금 값과 대조해야
 * 프리셋 기본값과 사용자 확정값을 가를 수 있다 (BR-035 · FR-AI-004).
 *
 * <p>`pct` 만으로 만들면 카드를 타임라인에서 옮겨 적용 구간이 달라져도 지문이 그대로라
 * 확정이 살아남는다. 그래서 해결된 구간까지 넣는다.
 *
 * <h2>왜 기준 실행 월까지 넣는가 (`S15P21A308-462`)</h2>
 * 구간만으로는 **사장님이 시작·종료 달을 직접 고른 경우**를 놓친다. 그때 `from`·`to` 는
 * 달력상의 절대 월에 고정되므로 카드를 옮겨도 그대로다 — 지문이 계속 맞아 확정이 살아남는다.
 * 그런데 계약의 `startOffsetMonths` 는 `from − 기준 실행 월`이라 카드가 움직인 만큼 **조용히
 * 달라진다**. 화면은 사장님이 고른 달을 그리는데 계약은 다른 상대 기간을 말하게 된다.
 *
 * <p>그래서 지문에 기준 실행 월을 함께 담는다. 카드를 옮기면 구간이 그대로여도 지문이 어긋나
 * 확정이 풀리고, 사장님이 바뀐 기간을 다시 확인할 때까지 효과가 계약에 실리지 않는다.
 * 새 상태를 만들지 않고 **이미 있던 자동 해제 장치의 구멍을 막는** 것이다 (선택안 B).
 * 되돌리기로 카드가 원래 자리에 오면 지문이 다시 맞아 확정이 되살아난다 — 값 비교라
 * 이동 이력과 무관하게 결정적이다.
 *
 * @param anchorMonth 기준 실행 월 index (첫 회차 시작). 확인하지 못했으면 `null`
 */
export const rippleFingerprint = (
	anchorMonth: number | null,
	pct: number | null,
	from: number | null,
	to: number | null,
): string => JSON.stringify([anchorMonth, pct, from, to])

/**
 * 저장된 지문이 지금 값·구간·기준 실행 월과 같은가.
 *
 * @param mark 확정 시점에 저장한 지문. 저장된 옛 초안에는 없으며 그때는 미확정이다
 */
export const isRippleConfirmed = (
	mark: string | null | undefined,
	anchorMonth: number | null,
	pct: number | null,
	from: number | null,
	to: number | null,
): boolean => !!mark && mark === rippleFingerprint(anchorMonth, pct, from, to)

export interface RippleCardInput {
	on: boolean
	up: RippleSideInput
	down: RippleSideInput
	/**
	 * 첫 실행 월 index. `from`·`to` 는 화면 전체 기준 절대 월이지만 계약의
	 * `startOffsetMonths` 는 **기준 실행 월부터** 세는 상대 월이다 (`card-effect.md` §효과 필드).
	 * 변환을 화면에 두면 계약 지식이 화면으로 샌다.
	 */
	anchorMonth?: number
}

/** 매출 쪽은 기본 예상 매출, 지출 쪽은 대상 운영비가 분모다 (BR-034). */
export const SIDE_RATE_BASIS: Record<RippleSide, RateBasis> = {
	up: 'BASELINE_REVENUE',
	down: 'BASELINE_OPERATING_EXPENSE',
}

const SIDE_EFFECT_TYPE: Record<RippleSide, EffectSuggestion['effectType']> = {
	up: 'REVENUE_RATE_CHANGE',
	down: 'EXPENSE_RATE_CHANGE',
}

export const RIPPLE_SIDES: readonly RippleSide[] = ['up', 'down']

/**
 * 나비효과 두 쪽이 **비율 효과**임을 검증기 어휘로 확인한다.
 *
 * 비율 효과일 때만 `rateBasis` 가 필수다. `SIDE_EFFECT_TYPE` 이 바뀌어 단위가 달라지면
 * 분모 요구가 조용히 사라지므로 한 곳에서 물어본다.
 */
export const rippleUnit = (side: RippleSide): ConfirmedRecommendationDraft['valueUnit'] =>
	suggestionUnit(SIDE_EFFECT_TYPE[side])

/**
 * 검증기가 요구하는 추천 한 건. 나비효과 모달에는 아직 CARD-10 추천이 없어 **로컬 자리**를 만든다.
 *
 * `suggestionId` 는 로컬 초안 식별자다 — 서버가 준 추천 ID 나 카드 ID 가 아니다.
 * MR 4 에서 CARD-10 `suggestions` 가 들어오면 이 자리를 실제 추천이 대신한다.
 */
const localSuggestion = (card: string, side: RippleSide): EffectSuggestion => ({
	suggestionId: `local:${card}:${side}`,
	title: '',
	reason: '',
	effectType: SIDE_EFFECT_TYPE[side],
	direction: 'INCREASE',
	rateBasis: SIDE_RATE_BASIS[side],
	sourceRefs: [],
	limitations: [],
})

/**
 * 모달 입력을 검증기의 폼 입력으로 옮긴다.
 *
 * 미입력은 **빈 문자열**로 넘긴다. 검증기가 숫자 형식으로 잡아내므로 여기서 따로 판정하지 않는다 —
 * 판정이 두 곳에 있으면 갈라진다.
 */
export function rippleFormInput(
	side: RippleSide,
	input: RippleSideInput,
	confirmed: boolean,
	anchorMonth = 0,
): RecommendationFormInput {
	const months = input.from != null && input.to != null ? input.to - input.from + 1 : null
	// 절대 월을 첫 실행 기준 상대 월로 옮긴다. 기간은 차이값이라 기준이 바뀌어도 같다.
	const offset = input.from == null ? null : input.from - anchorMonth
	return {
		value: input.pct == null ? '' : String(input.pct),
		direction: 'INCREASE',
		rateBasis: SIDE_RATE_BASIS[side],
		startOffsetMonths: offset == null ? '' : String(offset),
		durationMonths: months == null ? '' : String(months),
		confirmed,
	}
}

/** 한 쪽 효과를 확정 초안으로 바꾼다. 검증에 걸리면 `error` 다. */
export function confirmRippleSide(
	card: string,
	cfg: RippleCardInput,
	side: RippleSide,
): { draft: ConfirmedRecommendationDraft; error?: never } | { error: string; draft?: never } {
	return confirmRecommendationDraft(
		localSuggestion(card, side),
		rippleFormInput(side, cfg[side], cfg.on, cfg.anchorMonth ?? 0),
	)
}

export interface RippleBlocker {
	card: string
	side: RippleSide
	message: string
}

/**
 * 켠 카드에서 **미완성 효과**를 모은다. 하나라도 있으면 실행을 막는다 (FR-SCN-014).
 *
 * 막지 않는 경우가 둘이다.
 * <ul>
 *   <li>카드를 껐다 — 계산에서 빠지므로 입력이 비어 있어도 된다 (FR-SCN-020)</li>
 *   <li>그 쪽에 효과가 없다(`has=false`) 또는 `0` 으로 확정했다 — 적용할 효과가 없다</li>
 * </ul>
 */
export function rippleBlockers(cards: Record<string, RippleCardInput | null | undefined>): RippleBlocker[] {
	const out: RippleBlocker[] = []
	for (const [card, cfg] of Object.entries(cards)) {
		if (!cfg || !cfg.on) continue
		for (const side of RIPPLE_SIDES) {
			const input = cfg[side]
			// 0 은 확정된 0 이다 — 적용할 효과가 없으므로 기간을 묻지 않는다.
			if (!input || !input.has || input.pct === 0) continue
			const result = confirmRippleSide(card, cfg, side)
			if (result.error) out.push({ card, side, message: result.error })
		}
	}
	return out
}
