/**
 * 운영 유형 초안 — 계약 값 `KEEP_RESERVE` / `MAX_REVENUE` 와 확인한 비율.
 *
 * <h2>왜 한글 라벨을 상태로 두지 않는가</h2>
 * 화면은 `지키기형` · `최고 매출형` 으로 말하지만 계약이 아는 값은 두 코드뿐이다
 * (`BR-040` · `FR-SCN-027` · `prototype-v6.md` §operatingPolicy). 라벨을 상태로 들면
 * 문구를 고치는 순간 유형 판정이 바뀐다. 그래서 **코드 → 라벨 한 방향**만 만들고
 * 되읽는 경로를 두지 않는다.
 *
 * <h2>비율은 "확인한" 것만 계약 값이다</h2>
 * `V8_20260924`(`BR-046`)에서 유보 목표는 기준 월 순현금흐름 × **확인한 비율**이고
 * **두 유형 모두** 같은 비율을 쓴다(`FR-SCN-027`). 화면 기본값 30% 는 표기일 뿐 사장님이
 * 정한 값이 아니다 — 확인 전이면 `reserveRatio` 는 유형과 무관하게 `null` 이고,
 * `0.30` 을 남겨두지 않는다 (Spec 2026-09-25 §핵심 설계 1).
 */

export type OperatingProfileType = 'KEEP_RESERVE' | 'MAX_REVENUE'

/** 계약이 아는 값은 이 둘뿐이다. 구형 STABLE/BALANCED/GROWTH 는 역사 조회 전용이다. */
export const OPERATING_PROFILE_TYPES = ['KEEP_RESERVE', 'MAX_REVENUE'] as const

const LABELS: Record<OperatingProfileType, string> = {
  KEEP_RESERVE: '지키기형',
  MAX_REVENUE: '최고 매출형',
}

/** 표시 전용. 판정에 쓰지 않는다. */
export const profileLabel = (profileType: OperatingProfileType): string => LABELS[profileType]

/** 계약 범위 0.10~0.70 을 화면 단위(%)로 옮긴 것이다 (`prototype-v6.md:26`). */
export const RESERVE_PERCENT_MIN = 10
export const RESERVE_PERCENT_MAX = 70
/** 표기 기본값이며 확정값이 아니다. */
export const RESERVE_PERCENT_DEFAULT = 30

export interface OperatingPolicyDraft {
  profileType: OperatingProfileType
  /** 화면이 다루는 퍼센트 10~70. **계약 값이 아니다** — 계약은 `reserveRatio()` 다. */
  reserveRatioPercent: number
  /** 사장님이 지키기형을 직접 고른 적이 있는가. `BR-046` 의 "확인한 비율". */
  reserveRatioConfirmed: boolean
}

export const DEFAULT_OPERATING_POLICY: OperatingPolicyDraft = {
  profileType: 'KEEP_RESERVE',
  reserveRatioPercent: RESERVE_PERCENT_DEFAULT,
  reserveRatioConfirmed: false,
}

const clampPercent = (percent: unknown): number =>
  typeof percent === 'number' && Number.isFinite(percent)
    ? Math.min(RESERVE_PERCENT_MAX, Math.max(RESERVE_PERCENT_MIN, Math.round(percent)))
    : RESERVE_PERCENT_DEFAULT

/** 화면에 보여줄 퍼센트. 유형과 무관하게 마지막 값을 유지해 되돌아왔을 때 복원한다. */
export const reservePercent = (policy: OperatingPolicyDraft): number =>
  clampPercent(policy.reserveRatioPercent)

/**
 * 계약에 실을 비율. 아직 확인하지 않았으면 `null` 이다.
 *
 * <p>`V8_20260924`(`BR-046` · `FR-SCN-027`)는 두 유형 모두 확인한 비율로 같은 목표를
 * 만든다 — 유형이 아니라 **확인 여부**만 본다.
 */
export const reserveRatio = (policy: OperatingPolicyDraft): number | null =>
  policy.reserveRatioConfirmed ? clampPercent(policy.reserveRatioPercent) / 100 : null

/**
 * 화면이 지금 고르고 있는 값을 옮긴다. **확인 사실은 건드리지 않는다.**
 *
 * <p>`SimType` 은 열리자마자 현재 값을 한 번 보고한다. 그것까지 확인으로 세면
 * 화면을 **보기만 해도** 기본 30% 가 "사장님이 정한 비율" 이 되고, 초안에 고친 적 없는
 * 변경 이력이 생긴다. 확인은 `confirmProfile` 한 곳에서만 일어난다 (`BR-046`).
 *
 * @param percent 화면이 함께 보고한 퍼센트. 없으면 지금 값을 유지한다.
 */
export function selectProfile(
  policy: OperatingPolicyDraft,
  profileType: OperatingProfileType,
  percent?: number,
): OperatingPolicyDraft {
  return {
    ...policy,
    profileType,
    reserveRatioPercent: clampPercent(percent ?? policy.reserveRatioPercent),
  }
}

/**
 * 사장님이 **어느 유형으로든** 다음 단계에 간다. 그때 비율이 확인된다.
 *
 * <p>V8 은 두 유형 모두 같은 비율을 쓰므로(`FR-SCN-027`), 최고 매출형으로 진행해도
 * 확인된다 — 유형을 바꿔도 확인 사실과 퍼센트가 남아 그대로 복원된다.
 */
export function confirmProfile(
  policy: OperatingPolicyDraft,
  profileType: OperatingProfileType,
  percent?: number,
): OperatingPolicyDraft {
  return { ...selectProfile(policy, profileType, percent), reserveRatioConfirmed: true }
}
