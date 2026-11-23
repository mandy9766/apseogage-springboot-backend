import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import './designReadiness.test-fixture'
import { render, screen, within } from '@testing-library/react'
import type userEvent from '@testing-library/user-event'
import type { ReactElement } from 'react'
import { PrototypeV7App } from './PrototypeV7App'

/**
 * 프로토타입 화면을 앱과 같은 Provider 안에서 렌더한다.
 *
 * 앱 셸이 BIZ-04 로 사업장을 읽고(FE-002), 로그인 화면이 뮤테이션을 쓰므로(FE-001-1)
 * `QueryClientProvider` 없이는 렌더되지 않는다 — 실제 앱은 `main.tsx` 가 항상 감싼다.
 * 테스트마다 새 `QueryClient` 를 만들어 캐시가 넘어가지 않게 한다.
 */
export function renderPrototype(ui: ReactElement = <PrototypeV7App editorLive={false} />) {
  return render(
    <QueryClientProvider
      client={new QueryClient({
        defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
      })}
    >
      {ui}
    </QueryClientProvider>,
  )
}

/**
 * 배치 화면에서 **합산된 나비효과 비율을 확정**한다.
 *
 * 같은 대상에 효과가 둘 이상 걸린 쪽은 합계를 그대로 적용하지 않고 비워 둔다 (BR-042).
 * 확정 전에는 켠 미완성 효과라 실행이 막히므로(FR-SCN-014), 결과까지 가는 테스트는
 * 사장님이 할 일을 그대로 밟는다 — 카드를 열고 합계를 넣고 적용한다.
 */
export async function confirmMergedRipples(user: ReturnType<typeof userEvent.setup>) {
  const count = screen.queryAllByTitle('눌러서 나비효과 고치기').length
  for (let i = 0; i < count; i++) {
    await user.click(screen.queryAllByTitle('눌러서 나비효과 고치기')[i]!)
    // 열린 모달의 버튼만 찾는다. 배경의 전체 타임라인까지 매번 역할·스타일을
    // 계산할 필요가 없으며, 사용자도 모달 밖의 버튼을 조작하지 않는다.
    const dialog = within(screen.getByRole('dialog'))
    for (const fill of dialog.queryAllByRole('button', { name: /합계 \d+% 넣기/ })) {
      await user.click(fill)
    }
    await user.click(dialog.getByRole('button', { name: /시뮬레이션에 적용하기/ }))
  }
}
