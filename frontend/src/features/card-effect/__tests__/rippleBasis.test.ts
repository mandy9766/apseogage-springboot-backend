import { describe, expect, it } from 'vitest'
import {
	baselineRevenueManWon,
	basisAmount,
	readRippleBasis,
	resolveRipple,
	rippleAmount,
	roundHalfUp,
	type Baseline,
} from '../rippleBasis'

const MAN = 10_000

/** 매출 1,000만 · 대상 운영비 600만 — 계산 정책 §258 과 prototype-v6 §106 의 예시 값이다. */
function baseline(overrides: Partial<Baseline> = {}): Baseline {
	const monthly = Array.from({ length: 12 }, (_, i) => ({
		month: `2026-${String(9 + i > 12 ? 9 + i - 12 : 9 + i).padStart(2, '0')}`,
		revenue: 1000 * MAN,
		cost: 900 * MAN, // 총비용. 분모로 쓰면 안 된다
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
		costComponents: [{ componentId: 'cmp_rent', amount: 200 * MAN }],
		...overrides,
	} as Baseline
}

describe('분모를 기본 예상에서 읽는다', () => {
	it('매출 효과는 기본 예상 매출, 지출 효과는 대상 운영비를 쓴다', () => {
		const b = readRippleBasis(baseline())
		expect(basisAmount(b, 0, 'BASELINE_REVENUE')).toBe(1000 * MAN)
		expect(basisAmount(b, 0, 'BASELINE_OPERATING_EXPENSE')).toBe(600 * MAN)
	})

	it('지출 분모로 monthly.cost 를 쓰지 않는다 — 계약이 대체를 금지한다', () => {
		const b = readRippleBasis(baseline())
		expect(basisAmount(b, 0, 'BASELINE_OPERATING_EXPENSE')).not.toBe(900 * MAN)
	})

	it('상세 비용 항목을 고르면 그 항목만 분모다', () => {
		const b = readRippleBasis(baseline())
		expect(basisAmount(b, 0, 'BASELINE_OPERATING_EXPENSE', 'cmp_rent')).toBe(200 * MAN)
	})

	it('두 배열의 월 순서가 어긋나도 같은 달끼리 맞춘다', () => {
		const base = baseline()
		const reversed = [...(base.baselineOperatingExpenseMonthly ?? [])].reverse()
		const b = readRippleBasis({ ...base, baselineOperatingExpenseMonthly: reversed })
		expect(b?.months[0]?.month).toBe(base.monthly?.[0]?.month)
		expect(b?.months[0]?.operatingExpense).toBe(600 * MAN)
	})
})

describe('모르는 분모를 0 으로 대체하지 않는다', () => {
	it('amount 가 null 이면 null 이다', () => {
		const base = baseline()
		const b = readRippleBasis({
			...base,
			baselineOperatingExpenseMonthly: base.baselineOperatingExpenseMonthly!.map((m) => ({
				...m,
				amount: null,
			})),
		})
		expect(basisAmount(b, 0, 'BASELINE_OPERATING_EXPENSE')).toBeNull()
	})

	it('dataStatus 가 INCOMPLETE 면 금액이 있어도 쓰지 않는다', () => {
		const base = baseline()
		const b = readRippleBasis({
			...base,
			baselineOperatingExpenseMonthly: base.baselineOperatingExpenseMonthly!.map((m) => ({
				...m,
				dataStatus: 'INCOMPLETE',
			})),
		})
		expect(basisAmount(b, 0, 'BASELINE_OPERATING_EXPENSE')).toBeNull()
	})

	it('매출 dataStatus 가 INCOMPLETE 면 매출 분모도 null 이다', () => {
		const base = baseline()
		const b = readRippleBasis({
			...base,
			monthly: base.monthly!.map((m) => ({
				...m,
				dataStatus: { revenue: 'INCOMPLETE', cost: 'AVAILABLE', cash: 'AVAILABLE' },
			})),
		})
		expect(basisAmount(b, 0, 'BASELINE_REVENUE')).toBeNull()
	})

	it('12개월이 아니면 분모를 만들지 않는다 — 뒤쪽 달이 조용히 0 이 된다', () => {
		const base = baseline()
		expect(readRippleBasis({ ...base, monthly: base.monthly!.slice(0, 6) })).toBeNull()
	})

	it('기본 예상이 없으면 null 이다', () => {
		expect(readRippleBasis(undefined)).toBeNull()
		expect(readRippleBasis(null)).toBeNull()
	})

	it('분모를 모르면 금액도 null 이고 0 이 아니다', () => {
		expect(rippleAmount(null, 10)).toBeNull()
		expect(rippleAmount(600 * MAN, null)).toBeNull()
	})
})

describe('금액 계산', () => {
	it('대상 운영비 600만 · +10% 는 60만원이다 (계산 정책 §258)', () => {
		expect(rippleAmount(600 * MAN, 10)).toBe(60 * MAN)
	})

	it('매출 1,000만 기준으로 100만원이 나오지 않는다', () => {
		expect(rippleAmount(600 * MAN, 10)).not.toBe(100 * MAN)
	})

	it('비율 0 은 미입력과 달리 0 원으로 확정된다', () => {
		expect(rippleAmount(600 * MAN, 0)).toBe(0)
	})

	it('반올림은 마지막에 HALF_UP — 음수는 0 에서 먼 쪽이다', () => {
		expect(roundHalfUp(0.5)).toBe(1)
		expect(roundHalfUp(-0.5)).toBe(-1)
		expect(roundHalfUp(2.4)).toBe(2)
	})

	it('여러 달에 걸쳐도 분모를 재가산하지 않는다 — 복리가 아니다', () => {
		const b = readRippleBasis(baseline())
		const each = [0, 1, 2].map((m) =>
			rippleAmount(basisAmount(b, m, 'BASELINE_OPERATING_EXPENSE'), 10),
		)
		expect(each).toEqual([60 * MAN, 60 * MAN, 60 * MAN])
	})
})

describe('화면에 근거를 함께 준다', () => {
	it('분모·금액·Twin 버전을 한 번에 돌려준다', () => {
		const b = readRippleBasis(baseline())
		expect(resolveRipple(b, 0, 'BASELINE_OPERATING_EXPENSE', 10)).toEqual({
			rateBasis: 'BASELINE_OPERATING_EXPENSE',
			componentId: null,
			basisWon: 600 * MAN,
			amountWon: 60 * MAN,
			twinVersion: 18,
		})
	})

	it('분모를 모르면 금액과 분모가 모두 null 이고 버전은 남는다', () => {
		const base = baseline()
		const b = readRippleBasis({
			...base,
			baselineOperatingExpenseMonthly: base.baselineOperatingExpenseMonthly!.map((m) => ({
				...m,
				amount: null,
			})),
		})
		const r = resolveRipple(b, 0, 'BASELINE_OPERATING_EXPENSE', 10)
		expect(r.basisWon).toBeNull()
		expect(r.amountWon).toBeNull()
		expect(r.twinVersion).toBe(18)
	})
})

/**
 * 유형 정하기 화면의 '그 달 예상 매출' (`S15P21A308-459`).
 *
 * 이 값으로 평균·가장 적은 달·가장 많은 달을 말하므로, 일부만 확인된 상태에서 셋을 계산하면
 * 표본이 다른 값을 같은 이름으로 부르게 된다 (`FR-TWIN-008`).
 */
describe('기본 예상 매출을 만원으로 내준다 (FR-SCN-027 · BR-046)', () => {
	it('12개월이 모두 확인되면 만원 배열이다', () => {
		const manWon = baselineRevenueManWon(readRippleBasis(baseline()))
		expect(manWon).toHaveLength(12)
		expect(manWon!.every((v) => v === 1000)).toBe(true)
	})

	it('원 → 만원 환산 시 중간 반올림하지 않는다', () => {
		const monthly = Array.from({ length: 12 }, (_, i) => ({
			month: `2026-${String(i + 1).padStart(2, '0')}`,
			revenue: 12_345_000,
			cost: 0,
			dataStatus: { revenue: 'AVAILABLE', cost: 'AVAILABLE', cash: 'AVAILABLE' },
		}))
		expect(baselineRevenueManWon(readRippleBasis(baseline({ monthly } as never)))![0]).toBe(1234.5)
	})

	it('한 달이라도 확인되지 않으면 통째로 null 이다 — 0 으로 채우지 않는다', () => {
		const monthly = baseline().monthly!.map((row, i) =>
			i === 3 ? { ...row, dataStatus: { ...row.dataStatus, revenue: 'INCOMPLETE' } } : row,
		)
		expect(baselineRevenueManWon(readRippleBasis(baseline({ monthly } as never)))).toBeNull()
	})

	it('기준 자체가 없으면 null 이다', () => {
		expect(baselineRevenueManWon(null)).toBeNull()
		expect(baselineRevenueManWon(readRippleBasis(null))).toBeNull()
	})
})
