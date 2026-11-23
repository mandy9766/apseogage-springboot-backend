import { useEffect, useRef } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { create } from 'zustand'
import { ApiError } from '@/shared/api'
import { useSession } from '@/features/auth'
import { businessApi, type BusinessCreateRequest, type BusinessResponse, type BusinessSummary } from './api'

/** 마지막으로 보던 사업장. 계좌·금액·토큰이 아니라 "어느 가게를 보고 있었나"라 민감값이 아니다. */
export const SELECTED_BUSINESS_STORAGE_KEY = 'apseogage.selectedBusiness'

/**
 * 프라이빗 창·사이트 데이터 차단 환경에서는 접근 자체가 throw 한다. 저장을 못 해도 셸은
 * 동작해야 하므로 삼킨다 — 그때는 새로고침 뒤 첫 사업장으로 떨어질 뿐이다.
 * `features/auth/session.ts` 의 `storageOrNull` 과 같은 방식이다.
 */
function storageOrNull(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/** 저장된 **후보**. 검증 전이므로 이 값을 그대로 선택으로 쓰지 않는다 — {@link useRestoreSelectedBusiness} */
export function readStoredBusinessId(): string | null {
  try {
    return storageOrNull()?.getItem(SELECTED_BUSINESS_STORAGE_KEY) ?? null
  } catch {
    return null
  }
}

function writeStoredBusinessId(businessId: string | null) {
  try {
    const storage = storageOrNull()
    if (!storage) return
    if (businessId === null) storage.removeItem(SELECTED_BUSINESS_STORAGE_KEY)
    else storage.setItem(SELECTED_BUSINESS_STORAGE_KEY, businessId)
  } catch {
    /* ignore */
  }
}

/**
 * 선택한 사업장 (FR-AUTH-005).
 *
 * `businessId` 는 **목록과 대조를 마친 값만** 담는다. 저장소에서 읽은 값은 후보일 뿐이고,
 * 확정은 {@link useRestoreSelectedBusiness} 가 한다 — 검증 전 값이 여기 들어가면 다른 화면이
 * 그 businessId 로 API 를 부른다 (BR-033).
 */
export const useSelectedBusiness = create<{
  businessId: string | null
  select: (businessId: string) => void
  clear: () => void
}>((set) => ({
  businessId: null,
  select: (businessId) => {
    writeStoredBusinessId(businessId)
    set({ businessId })
  },
  clear: () => {
    writeStoredBusinessId(null)
    set({ businessId: null })
  },
}))

/**
 * 로그아웃·계정 연결 등 사용자 주체가 바뀌면 선택도 지운다.
 *
 * 목록 대조가 이미 남의 businessId 를 걸러내지만, 그건 **목록이 도착한 뒤**다. B 계정으로
 * 로그인한 직후 목록을 기다리는 동안 A 의 businessId 가 메모리에 남아 있으면 그 사이에
 * 읽는 화면이 생긴다. 창을 여기서 닫는다 (BR-033).
 */
useSession.subscribe((state, previous) => {
  if (previous.user !== null && state.user?.userId !== previous.user.userId) useSelectedBusiness.getState().clear()
})

/**
 * 새로고침·로그인 뒤 선택 사업장을 확정한다 (FR-AUTH-005 · BR-033).
 *
 * ```
 * 목록이 아직 없다(로딩·실패) → 아무것도 확정하지 않는다
 * 현재 선택이 목록에 있다     → 그대로 둔다
 * 저장된 후보가 목록에 있다   → 그것을 고른다
 * 그 밖                       → 첫 사업장을 고른다 (목록이 비었으면 선택을 비운다)
 * ```
 *
 * 로딩 중에 후보를 확정하지 않는 것이 요점이다. 확정해 버리면 검증을 통과하지 않은
 * businessId 로 다른 화면이 API 를 부를 수 있다. 세션 복원이 끝나기 전에 보호 화면을 그리지
 * 않는 것과 같은 이유다 (`useSessionRestore`).
 */
export function useRestoreSelectedBusiness(businesses: BusinessSummary[] | undefined) {
  const businessId = useSelectedBusiness((s) => s.businessId)
  const select = useSelectedBusiness((s) => s.select)
  const clear = useSelectedBusiness((s) => s.clear)

  useEffect(() => {
    if (!businesses) return
    if (businesses.some((b) => b.businessId === businessId)) return

    const first = businesses[0]
    if (!first) {
      clear()
      return
    }
    const stored = readStoredBusinessId()
    const restored = businesses.find((b) => b.businessId === stored)
    select(restored?.businessId ?? first.businessId)
  }, [businesses, businessId, select, clear])
}

export const businessQueryKeys = {
  list: (userId: string | null) => ['businesses', userId] as const,
  detail: (userId: string | null, businessId: string | null) => ['business', userId, businessId] as const,
  stores: (userId: string | null, businessId: string) => ['stores', userId, businessId] as const,
}

/** BIZ-04 전체 목록. 계정별 키와 취소 신호로 다른 계정의 늦은 응답을 격리한다. */
export function useBusinesses() {
  const userId = useSession(s => s.user?.userId ?? null)
  return useQuery({
    queryKey: businessQueryKeys.list(userId),
    queryFn: ({ signal }) => businessApi.listAll(signal),
    // 온보딩 중에는 방금 만든 사업장이 곧바로 보여야 한다.
    staleTime: 0,
  })
}

/**
 * BIZ-02 상세. 업종·최소 유지 잔액은 **목록에 없다** — `BusinessSummary` 는 businessId·name·
 * role·primaryStoreId 뿐이다. 그 값을 보여줘야 하는 화면은 선택한 사업장 하나만 이걸로 읽는다.
 */
export function useBusinessDetail(businessId: string | null) {
  const userId = useSession(s => s.user?.userId ?? null)
  return useQuery({
    queryKey: businessQueryKeys.detail(userId, businessId),
    queryFn: () => businessApi.get(businessId as string),
    enabled: businessId !== null,
  })
}

export type BusinessCreateInput = BusinessCreateRequest

/**
 * 사업장 생성 (BIZ-01). `Idempotency-Key` 는 **한 시도가 끝날 때까지** 유지한다 —
 * 네트워크 실패 뒤 재시도가 같은 키여야 사업장이 둘 생기지 않는다. 성공하거나 서버가
 * 계약 오류(4xx)로 답하면 다음 시도는 새 키다. `useSignup` 과 같은 규칙이다.
 */
export function useCreateBusiness() {
  const select = useSelectedBusiness((s) => s.select)
  const key = useRef<string | null>(null)
  return useMutation({
    mutationFn: async (input: BusinessCreateInput): Promise<BusinessResponse> => {
      key.current ??= crypto.randomUUID()
      try {
        const created = await businessApi.create(input, key.current)
        key.current = null
        // 만든 사업장이 곧바로 선택된 사업장이다 — 온보딩이 이어진다.
        select(created.businessId)
        return created
      } catch (error) {
        if (error instanceof ApiError && error.status < 500) key.current = null
        throw error
      }
    },
  })
}

/**
 * 최소 유지 희망 잔액 입력을 계약 값(원 단위 정수)으로 바꾼다.
 *
 * 사장님은 천 단위 구분자를 넣어 적는다. 숫자가 아니면 `null` 을 돌려주고 **0 으로 대체하지
 * 않는다** — 0 은 "잔액이 없어도 된다"는 뜻이라 빈 입력과 의미가 다르다. 판정은 서버가 한다.
 */
export function parseReserveAmount(raw: string): number | null {
  const digits = raw.replace(/[\s,]/g, '')
  if (!digits || !/^\d+$/.test(digits)) return null
  const value = Number(digits)
  return Number.isSafeInteger(value) ? value : null
}

/** 입력 중에도 천 단위로 끊어 보여준다. 값 자체는 `parseReserveAmount` 가 정한다. */
export function formatReserveAmount(raw: string): string {
  const value = parseReserveAmount(raw)
  return value === null ? raw : value.toLocaleString('ko-KR')
}

/** 목록 항목의 역할 표시. 계약 밖 값이 와도 화면이 비지 않게 원문을 그대로 보여준다. */
export function roleLabel(role: BusinessSummary['role']): string {
  if (role === 'OWNER') return '사장님'
  if (role === 'MANAGER') return '관리자'
  if (role === 'STAFF') return '직원'
  return role
}
