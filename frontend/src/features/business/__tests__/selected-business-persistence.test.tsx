import { renderHook, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import type { BusinessSummary } from '../api'
import {
  SELECTED_BUSINESS_STORAGE_KEY,
  readStoredBusinessId,
  useRestoreSelectedBusiness,
  useSelectedBusiness,
} from '../useBusiness'

/** BIZ-04 목록 항목. 대조에 쓰는 businessId 만 의미가 있다. */
const shop = (businessId: string, name: string): BusinessSummary =>
  ({ businessId, name, industry: 'CAFE', role: 'OWNER' }) as BusinessSummary

const A = shop('biz_a', '망원점')
const B = shop('biz_b', '연남점')

/* 이전 테스트가 마운트해 둔 훅의 effect 가 늦게 한 번 더 돌 수 있다. 시작 시점에도 비운다. */
beforeEach(() => {
  vi.restoreAllMocks()
  window.localStorage.clear()
  useSelectedBusiness.setState({ businessId: null })
  useSession.setState({ accessToken: null, refreshToken: null, user: null })
})

afterEach(() => {
  // localStorage 를 throw 하게 만든 테스트가 있다 — 저장소를 건드리기 전에 먼저 되돌린다
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  window.localStorage.clear()
  useSelectedBusiness.setState({ businessId: null })
})

describe('선택 사업장 저장·복원 (FR-AUTH-005)', () => {
  it('고른 사업장을 저장소에 남긴다', () => {
    useSelectedBusiness.getState().select('biz_b')

    expect(window.localStorage.getItem(SELECTED_BUSINESS_STORAGE_KEY)).toBe('biz_b')
    expect(readStoredBusinessId()).toBe('biz_b')
  })

  it('새로고침(store 초기화) 뒤에도 직전에 고른 사업장이 선택된다', async () => {
    useSelectedBusiness.getState().select('biz_b')
    // 새로고침 재현 — 메모리는 날아가고 저장소만 남는다
    useSelectedBusiness.setState({ businessId: null })

    renderHook(() => useRestoreSelectedBusiness([A, B]))

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_b'))
  })

  it('선택을 지우면 저장소에서도 지운다', () => {
    useSelectedBusiness.getState().select('biz_a')
    useSelectedBusiness.getState().clear()

    expect(window.localStorage.getItem(SELECTED_BUSINESS_STORAGE_KEY)).toBeNull()
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })
})

describe('복원값 검증 (BR-033)', () => {
  it('저장된 businessId 가 현재 계정 목록에 없으면 쓰지 않고 첫 사업장을 고른다', async () => {
    // 다른 계정에서 보던 가게가 저장소에 남아 있는 상황
    window.localStorage.setItem(SELECTED_BUSINESS_STORAGE_KEY, 'biz_of_another_account')

    renderHook(() => useRestoreSelectedBusiness([A, B]))

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBe('biz_a'))
    // 남의 businessId 가 저장소에도 남아 있으면 다음 복원에서 또 후보가 된다
    expect(readStoredBusinessId()).toBe('biz_a')
  })

  it('목록이 아직 없으면(로딩·실패) 저장된 후보를 확정하지 않는다', () => {
    window.localStorage.setItem(SELECTED_BUSINESS_STORAGE_KEY, 'biz_b')

    renderHook(() => useRestoreSelectedBusiness(undefined))

    // 검증 전 businessId 가 새어 나가면 다른 화면이 그 값으로 API 를 부른다
    expect(useSelectedBusiness.getState().businessId).toBeNull()
  })

  it('사업장이 없으면 선택을 비운다', async () => {
    useSelectedBusiness.getState().select('biz_a')

    renderHook(() => useRestoreSelectedBusiness([]))

    await waitFor(() => expect(useSelectedBusiness.getState().businessId).toBeNull())
  })

  it('현재 선택이 목록에 있으면 그대로 둔다', () => {
    useSelectedBusiness.getState().select('biz_b')

    renderHook(() => useRestoreSelectedBusiness([A, B]))

    expect(useSelectedBusiness.getState().businessId).toBe('biz_b')
  })

  it('로그아웃하면 선택 사업장을 지운다', () => {
    useSession.setState({
      user: { userId: 'u1', email: 'a@b.com', nickname: '사장님' },
      accessToken: 'token',
    })
    useSelectedBusiness.getState().select('biz_a')

    useSession.getState().clear()

    expect(useSelectedBusiness.getState().businessId).toBeNull()
    expect(readStoredBusinessId()).toBeNull()
  })
})

describe('저장소를 쓸 수 없는 환경', () => {
  it('localStorage 접근이 throw 해도 선택이 동작한다', () => {
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
      throw new Error('access denied')
    })

    expect(() => useSelectedBusiness.getState().select('biz_a')).not.toThrow()
    expect(useSelectedBusiness.getState().businessId).toBe('biz_a')
    expect(readStoredBusinessId()).toBeNull()
  })
})
