import { useSession } from '@/features/auth/session'
import { QueryClient } from '@tanstack/react-query'

// 비동기 Job 은 폴링으로 상태를 확인한다 (FR-JOB-003).
// jobId 는 URL 에 두어 새로고침 복원을 라우팅으로 해결한다 (FR-JOB-004, E2E-09).
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

// QueryClient outlives screens. Remove private results and cancel late writes at every account boundary.
useSession.subscribe((state, previous) => {
  if (state.user?.userId !== previous.user?.userId) queryClient.clear()
})