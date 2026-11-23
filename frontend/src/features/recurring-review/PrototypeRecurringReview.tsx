import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useSession } from '@/features/auth'
import { businessApi, useSelectedBusiness } from '@/features/business'
import { recurringReviewApi } from './api'
import { RecurringReview } from './RecurringReview'
import { failureMessage } from './failure'

/** Resolve the selected business's real primary store. Never substitute a demo ID. */
export function PrototypeRecurringReview(props: { onBack?: () => void; onDash?: () => void }) {
  const userId = useSession((s) => s.user?.userId)
  const authenticated = useSession((s) => !!s.accessToken)
  const businessId = useSelectedBusiness((s) => s.businessId)
  const businesses = useQuery({
    queryKey: ['recurring-review-businesses', userId, businessId],
    queryFn: ({ signal }) => businessApi.listAll(signal),
    enabled: authenticated && !!userId && !!businessId,
    retry: false,
    staleTime: 0,
    refetchOnWindowFocus: false,
  })
  const storeId = businesses.data?.content?.find((b) => b.businessId === businessId)?.primaryStoreId
  const binding = useMemo(
    () =>
      authenticated &&
      userId &&
      businessId &&
      storeId &&
      !businesses.isFetching &&
      !businesses.error
        ? {
            scope: { businessId, storeId, contextKey: userId },
            api: recurringReviewApi,
          }
        : undefined,
    [authenticated, userId, businessId, storeId, businesses.isFetching, businesses.error],
  )
  return (
    <>
      {businesses.isFetching && <p role="status">선택한 가게의 매장 정보를 확인하고 있습니다.</p>}
      {businesses.error && (
        <div role="alert">
          {failureMessage(businesses.error)}{' '}
          <button onClick={() => void businesses.refetch()}>가게 정보 다시 확인</button>
        </div>
      )}
      <RecurringReview {...props} binding={binding} />
    </>
  )
}
