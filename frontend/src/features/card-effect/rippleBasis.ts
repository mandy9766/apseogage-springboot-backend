import type { components } from '@/shared/api'
import { WON_PER_MAN } from '@/shared/lib/money'

/**
 * 나비효과 비율의 **분모**를 기본 예상에서 읽는다.
 *
 * <h2>왜 이 모듈이 있는가</h2>
 * 화면이 쓰던 분모는 `simulation-result.tsx` 의 `SALES_M` 12칸 배열이었다. 그 값으로
 * 지출 효과까지 계산하면 **매출을 지출 분모로 쓰는 것**이라 `BR-034` 를 깬다 —
 * "지출 나비효과는 기본 예상 대상 운영비 기준이며 매출·카드 직접 지출을 분모에 넣지 않는다".
 *
 * <p>계약은 분모를 두 곳으로 나눠 준다 (`twin.md` TWIN-05).
 * 매출 효과는 `monthly[].revenue`, 지출 효과는 `baselineOperatingExpenseMonthly[].amount` 다.
 * 후자는 나비효과 분모 전용으로 만들어진 필드이고 `monthly[].cost` 와 다르다 —
 * 계약이 "은행 출금 합계나 카드 적용 후 비용으로 대체하지 않는다" 고 못박았다.
 *
 * <h2>없는 분모를 만들지 않는다</h2>
 * `amount` 가 `null` 이거나 `dataStatus` 가 `INCOMPLETE` 면 **분모를 모르는 것**이다.
 * 계약이 "0 으로 대체하지 않는다" 고 적었다. 이 모듈은 그때 `null` 을 돌려주고,
 * 화면은 금액 대신 미제공을 표시한다. `0` 으로 바꾸면 "영향이 없다" 는 다른 뜻이 된다.
 */

export type Baseline = components['schemas']['TwinBaselineResponse']

/** `presets.ts` 의 `rateBasis` 와 같은 어휘를 쓴다. */
export type RateBasis = 'BASELINE_REVENUE' | 'BASELINE_OPERATING_EXPENSE'

/** 한 달의 분모. 확인되지 않은 값은 `null` 이며 `0` 과 구분한다. */
export interface MonthBasis {
	month: string
	revenue: number | null
	operatingExpense: number | null
}

export interface RippleBasis {
	twinVersion: number
	/** 12개월. `baseline.monthly` 와 같은 순서다. */
	months: MonthBasis[]
	/** 상세 비용 항목을 고른 경우의 분모. `componentId` → 원 단위 금액 또는 `null`. */
	costItems: Record<string, number | null>
}

const MONTHS = 12

/** 계약이 `AVAILABLE` 이라고 말한 금액만 분모로 쓴다. */
function usableAmount(amount: number | null | undefined, dataStatus?: string | null): number | null {
	if (typeof amount !== 'number' || !Number.isFinite(amount)) return null
	if (dataStatus != null && dataStatus !== 'AVAILABLE') return null
	return amount
}

/**
 * 기본 예상 응답에서 분모만 추린다.
 *
 * @returns 12개월이 갖춰지지 않았으면 `null`. 부분 배열로 계산을 시작하면
 *          뒤쪽 달이 조용히 0 으로 빠진다.
 */
export function readRippleBasis(baseline: Pick<Baseline, 'twinVersion' | 'monthly' | 'baselineOperatingExpenseMonthly' | 'costComponents'> | undefined | null): RippleBasis | null {
	if (!baseline || typeof baseline.twinVersion !== 'number') return null
	const monthly = baseline.monthly
	if (!Array.isArray(monthly) || monthly.length !== MONTHS) return null

	const expense = Array.isArray(baseline.baselineOperatingExpenseMonthly)
		? baseline.baselineOperatingExpenseMonthly
		: []

	const months: MonthBasis[] = monthly.map((row, i) => {
		const month = typeof row?.month === 'string' ? row.month : ''
		// 계약상 두 배열은 같은 12개월 순서다. 그래도 월로 맞춰 본다 —
		// 순서가 어긋나면 다른 달의 운영비를 분모로 쓰게 된다.
		const exp = expense.find((e) => e?.month === month) ?? expense[i]
		return {
			month,
			revenue: usableAmount(row?.revenue, row?.dataStatus?.revenue),
			operatingExpense: usableAmount(exp?.amount, exp?.dataStatus),
		}
	})

	const costItems: Record<string, number | null> = {}
	for (const c of baseline.costComponents ?? []) {
		if (typeof c?.componentId === 'string') costItems[c.componentId] = usableAmount(c.amount)
	}

	return { twinVersion: baseline.twinVersion, months, costItems }
}

/**
 * `monthIndex` 달의 분모를 고른다.
 *
 * @param componentId 상세 비용 항목을 선택했을 때만. 그 경우 운영비 전체 대신 항목만 분모다
 *                    (`FINANCIAL_SIMULATION_POLICY.md` §165).
 * @returns 원 단위 정수. 분모를 모르면 `null`
 */
export function basisAmount(
	basis: RippleBasis | null,
	monthIndex: number,
	rateBasis: RateBasis,
	componentId?: string | null,
): number | null {
	if (!basis) return null
	const row = basis.months[monthIndex]
	if (!row) return null
	if (rateBasis === 'BASELINE_REVENUE') return row.revenue
	if (componentId) return basis.costItems[componentId] ?? null
	return row.operatingExpense
}

/** 금액 계산의 마지막 단계에서만 반올림한다. 0.5 는 0 에서 먼 쪽으로 (`HALF_UP`). */
export function roundHalfUp(value: number): number {
	return value < 0 ? -Math.round(-value) : Math.round(value)
}

/**
 * 한 달의 나비효과 금액.
 *
 * 분모에 비율을 **한 번** 곱한다. 이전 달 결과를 분모에 더하지 않는다 —
 * `FR-SCN-008` 이 "매월 복리·분모 재가산을 하지 않는다" 고 정했다.
 *
 * @returns 원 단위 정수. 분모나 비율을 모르면 `null` — `0` 을 돌려주지 않는다
 */
export function rippleAmount(basisWon: number | null, ratePercent: number | null): number | null {
	if (basisWon == null || ratePercent == null || !Number.isFinite(ratePercent)) return null
	return roundHalfUp((basisWon * ratePercent) / 100)
}

/** 화면이 분모 근거를 함께 보여줄 수 있게 한 번에 돌려준다 (`요구사항 정의서` v6 보완). */
export interface ResolvedBasis {
	rateBasis: RateBasis
	componentId: string | null
	basisWon: number | null
	amountWon: number | null
	twinVersion: number | null
}

export function resolveRipple(
	basis: RippleBasis | null,
	monthIndex: number,
	rateBasis: RateBasis,
	ratePercent: number | null,
	componentId?: string | null,
): ResolvedBasis {
	const basisWon = basisAmount(basis, monthIndex, rateBasis, componentId)
	return {
		rateBasis,
		componentId: componentId ?? null,
		basisWon,
		amountWon: rippleAmount(basisWon, ratePercent),
		twinVersion: basis?.twinVersion ?? null,
	}
}

/**
 * 기본 예상 12개월 매출을 **화면 단위(만원)** 로 바꾼다.
 *
 * <h2>왜 전부 아니면 아무것도 아닌가</h2>
 * 유형 정하기 화면은 이 값으로 평균·가장 적은 달·가장 많은 달을 말한다. 12개월 중 일부만
 * 확인된 상태에서 그 셋을 계산하면 **표본이 다른 값을 같은 이름으로 부르게 된다**
 * (`FR-TWIN-008`). `readRippleBasis` 가 이미 "12개월이 갖춰지지 않으면 `null`" 이라는 같은
 * 판단을 하므로 규칙을 하나로 유지한다.
 *
 * <p>원 → 만원 환산은 **여기 한 곳**에서만 한다. 화면에서 다시 나누면 1만배가 어긋난다.
 *
 * @returns 12개월이 모두 확인됐을 때만 만원 배열. 하나라도 모르면 `null` 이며 `0` 으로 채우지 않는다
 */
export function baselineRevenueManWon(basis: RippleBasis | null | undefined): number[] | null {
	if (!basis || basis.months.length !== MONTHS) return null
	const manWon: number[] = []
	for (const month of basis.months) {
		if (month.revenue == null) return null
		manWon.push(month.revenue / WON_PER_MAN)
	}
	return manWon
}
