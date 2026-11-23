import { useQuery } from '@tanstack/react-query'
import { useSession } from '@/features/auth'
import { businessApi, useRestoreSelectedBusiness, useSelectedBusiness } from '@/features/business'

/** Verify the selection against this user's list; local storage alone is not a request scope. */
export function useReadScope() {
  const userId = useSession((s) => s.user?.userId ?? null)
  const businessId = useSelectedBusiness((s) => s.businessId)
  const businesses = useQuery({
    queryKey: ['public-read-businesses', userId],
    queryFn: ({ signal }) => businessApi.listAll(signal),
    enabled: !!userId,
    retry: false,
    staleTime: 30_000,
  })
  const list = userId && !businesses.isError ? businesses.data?.content : undefined
  useRestoreSelectedBusiness(list)
  const selected = list?.find((b) => b.businessId === businessId)
  const scope =
    userId && selected?.primaryStoreId
      ? { userId, businessId: selected.businessId, storeId: selected.primaryStoreId }
      : null
  return {
    scope,
    key: [userId, scope?.businessId ?? null, scope?.storeId ?? null],
    reason: !userId
      ? '로그인한 뒤 확인해 주세요.'
      : businesses.isError
        ? '가게 정보를 불러오지 못했어요.'
        : !businesses.data
          ? '가게 정보를 확인하고 있어요.'
          : !selected
            ? '확인할 가게를 선택해 주세요.'
            : !selected.primaryStoreId
              ? '연결된 매장 정보를 확인할 수 없어요.'
              : null,
    retryScope: businesses.isError
      ? () => {
          void businesses.refetch()
        }
      : undefined,
  }
}
