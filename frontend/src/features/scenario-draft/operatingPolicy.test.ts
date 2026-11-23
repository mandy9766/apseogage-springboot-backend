import { describe, expect, it } from 'vitest'
import {
  DEFAULT_OPERATING_POLICY,
  OPERATING_PROFILE_TYPES,
  RESERVE_PERCENT_MAX,
  RESERVE_PERCENT_MIN,
  confirmProfile,
  profileLabel,
  reservePercent,
  reserveRatio,
  selectProfile,
  type OperatingPolicyDraft,
} from './operatingPolicy'

const policy = (patch: Partial<OperatingPolicyDraft> = {}): OperatingPolicyDraft => ({
  ...DEFAULT_OPERATING_POLICY,
  ...patch,
})

describe('운영 유형은 계약 값 둘뿐이다 (FR-SCN-027 · BR-040)', () => {
  it('KEEP_RESERVE 와 MAX_REVENUE 만 있다 — 구형 세 유형은 고를 수 없다', () => {
    expect([...OPERATING_PROFILE_TYPES]).toEqual(['KEEP_RESERVE', 'MAX_REVENUE'])
  })

  it('라벨은 코드에서만 나온다 — 되읽는 경로가 없다', () => {
    expect(profileLabel('KEEP_RESERVE')).toBe('지키기형')
    expect(profileLabel('MAX_REVENUE')).toBe('최고 매출형')
  })

  it('초안 기본값은 지키기형이되 비율은 아직 확인 전이다', () => {
    expect(DEFAULT_OPERATING_POLICY.profileType).toBe('KEEP_RESERVE')
    expect(DEFAULT_OPERATING_POLICY.reserveRatioConfirmed).toBe(false)
  })
})

describe('계약 비율은 확인한 것만이다 (BR-046 · prototype-v6 §operatingPolicy)', () => {
  it('확인 전 기본 30% 는 계약 값이 아니다 — 0.30 을 지어내지 않는다', () => {
    expect(reserveRatio(DEFAULT_OPERATING_POLICY)).toBeNull()
    expect(reservePercent(DEFAULT_OPERATING_POLICY)).toBe(30)
  })

  it('화면을 열어 현재 값을 보고한 것만으로는 확인이 아니다', () => {
    // SimType 은 열리자마자 현재 값을 한 번 보고한다. 그것까지 확인으로 세면
    // 화면을 보기만 해도 기본 30% 가 사장님이 정한 비율이 된다.
    expect(reserveRatio(selectProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE'))).toBeNull()
  })

  it('보고만 한 것은 초안을 바꾸지 않는다 — 고친 적 없는 변경 이력을 만들지 않는다', () => {
    expect(selectProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 30)).toEqual(
      DEFAULT_OPERATING_POLICY,
    )
  })

  it('이 유형으로 다음 단계에 가면 그때 확인된다', () => {
    expect(reserveRatio(confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE'))).toBe(0.3)
  })

  it('최고 매출형으로 진행해도 비율이 확인된다 (V8 — FR-SCN-027)', () => {
    expect(confirmProfile(DEFAULT_OPERATING_POLICY, 'MAX_REVENUE').reserveRatioConfirmed).toBe(
      true,
    )
  })

  it('최고 매출형도 확인한 비율을 갖는다 — null 을 남기지 않는다 (V8)', () => {
    const chosen = confirmProfile(policy({ reserveRatioConfirmed: true }), 'MAX_REVENUE')
    expect(reserveRatio(chosen)).toBe(0.3)
    expect(reservePercent(chosen)).toBe(30)
  })

  it('최고 매출형에 갔다 돌아와도 같은 비율이 남는다 — 두 유형이 값 하나를 공유한다', () => {
    const kept = confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 45)
    const away = confirmProfile(kept, 'MAX_REVENUE')
    expect(reserveRatio(away)).toBe(0.45)
    expect(reserveRatio(confirmProfile(away, 'KEEP_RESERVE'))).toBe(0.45)
  })

  it('계약 범위 0.10~0.70 밖으로 나가지 않는다', () => {
    expect(reserveRatio(confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 5))).toBe(
      RESERVE_PERCENT_MIN / 100,
    )
    expect(reserveRatio(confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 120))).toBe(
      RESERVE_PERCENT_MAX / 100,
    )
  })

  it('퍼센트를 주지 않으면 지금 값을 유지한다', () => {
    const kept = confirmProfile(DEFAULT_OPERATING_POLICY, 'KEEP_RESERVE', 55)
    expect(reservePercent(confirmProfile(kept, 'MAX_REVENUE'))).toBe(55)
  })

  it('깨진 퍼센트는 표기 기본값으로 떨어진다 — NaN 을 계약에 싣지 않는다', () => {
    expect(reservePercent(policy({ reserveRatioPercent: Number.NaN }))).toBe(30)
  })
})
